# Build ARM64 del motor — de `ppc_iv/` a `libgta4iv.so` y al APK (CI)

**Rama:** `gta4-android-arm64` · **28-dic-2026.** Esta etapa produce las piezas ejecutables:
`libgta4iv.so` (motor real LibertyDroid + código recompilado del juego), `libgta4bridge.so`
(puente ABI v1, ya implementado), el APK del launcher con ambas integradas, y los comandos
de importación del juego al teléfono. **El TU8 sigue sin estar en poder del usuario y NO se
simula**: sin él, el staging del instalador del motor no completa en el dispositivo (§TU8).

## 0. Decisión de build: GitHub Actions, no sandbox (28-dic-2026)

El sandbox de trabajo tiene 4 GB de RAM: la unidad
`rexglue/src/graphics/gta4_native/graphics_system.cpp` (39.849 líneas + LUT constexpr de
434 KB) consume >3.4 GB en el FRONTEND de clang y muere por OOM incluso con `-O0 -g0`.
El build completo corre pues en **GitHub Actions** (runner `ubuntu-latest`, 16 GB):

- Repo privado del build: `whiteh-hash/gt4-build-private` (rama `gta4-android-arm64`).
- El XEX entra como **asset de una release privada** de ese repo — nunca como commit;
  el runner lo valida contra los pines del motor antes de usarlo y el material se
  destruye al terminar el job (el runner es efímero).
- Workflow: `android-ci.yml` → job `engine-and-apk` (solo en `workflow_dispatch`).
- Artefactos por run (7 días): `app-debug.apk`, `libgta4iv.so`, `libvulkan_turnip.so`.
- El repo público (`whiteh-hash/GT4-Liberty-City`) no lleva material — igual que antes.

## 1. Cadena real ejecutada (C-6/C-7 en Linux)

| Paso | Qué se ejecutó | Resultado |
|---|---|---|
| Deps | clones shallow con commits clavados de `tools/fetch-deps.sh` (xenia-canary `e6cd2e4` + patch, XenonRecomp `ddd128b` + patch, o1heap, unordered_dense, libadrenotools + `lib/linkernsbypass`, 11 deps de rexglue) | completos |
| `LibertyRecompLib` | copiado del upstream `vaduur/LibertyRecompAndroid` a `third_party/rexglue/` | trae `aes_key.bin` (32 bytes, SHA-256 `41c72ce6…7ec`) — **clave AES RPF integrada en el build, acción del usuario: ninguna** |
| Shaders xenia | `tools/build-xenia-shaders.py` con las shader-tools del NDK (glslc/spirv-opt/spirv-dis linux-x86_64) | 125 shaders compilados |
| Cache overrides | `tools/gta4_shader_override_compiler.py` con **DXC oficial v1.10.2611 Linux** (el `dxc-linux` de renderbag segfaulta con `-spirv`) + glslangValidator 16.7.0 + spirv-val del NDK | `rexglue_glue/shader_override_cache.cpp` (98 MB) |
| Configure | CMake Ninja, toolchain NDK 27.2.12479018, `-DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-29 -DANDROID_STL=c++_static -DCMAKE_BUILD_TYPE=Release -DGTA4_SNAPDRAGON=OFF -DGTA4_IV=ON` | exit 0; `gen_iv_sources.py` generó `iv_src/` (241 archivos, 24 funciones sin equivalente → stubs de log) |
| Build | `cmake --build build/arm64-iv --target gta4app` (741 pasos) | ver §3 |
| Artefacto | `llvm-strip --strip-debug build/arm64-iv/libgta4.so` → **`libgta4iv.so`** | ver §3 |

Stubs: el upstream no publica `analysis/runtime-imports.txt` (input de `gen_stubs.py`), pero
`runtime/kernel/stubs_generated.cpp` ya viene commiteado por el autor — se usa tal cual; el
link del `gta4app` verifica que ninguna referencia `__imp__` quede sin definir.

### 1.1. Depuración CI hasta el verde (28-dic-2026, tres runs)

| Run (gt4-build-private) | Resultado | Causa / Fix (commit) |
|---|---|---|
| 52193943250 | Fallo en Codegen ppc_iv | `switch_table_file_path` concatenaba `directoryPath` con ruta absoluta del TOML → fix `06d0e7f` (ruta relativa) |
| 52200679534 | Fallo en Build ARM64 (arranque del paso) | `build-xenia-shaders.py:19`: el default de `os.environ.get("ANDROID_NDK", os.path.join(os.environ["LOCALAPPDATA"],…))` se evalúa SIEMPRE (KeyError en Linux aunque ANDROID_NDK esté definida) + `GLSLANG_VALIDATOR` sin valor por defecto → fix `c199900` |
| 52205012316 | **ÉXITO** — artefacto `gta4-android-build` certificado (APK 133.7 MB + libgta4iv.so 115 MB + Turnip a6xx) | antes de este run se arregló también `rex/hook.h:135/169` (`is_precise_v` sin declarar) con fix `34e4f41` |

Detalle del fix `34e4f41`: las unidades de `iv_src` que incluyen `<rex/hook.h>` sin incluir
antes `runtime/kernel/function.h` no ven `is_precise_v` (el runtime la define GLOBAL en
`runtime/kernel/function.h:17-18`). La plantilla se define ahora en el overlay
`scripts/engine/overlays/rex_ppc/function.h` dentro de `namespace rex::ppc` (mismo ámbito que
`ImportFunction`; la búsqueda no calificada la encuentra y no choca con la global). Validación
local antes de gastar el ciclo de CI: target `rex_gta4hooks` completo, 19/19 unidades OK.

## 2. APK del launcher (C-8)

- Proyecto: este repo (`app/` + `bridge/`), Gradle 9.3.1 + AGP 9.1.1 + Kotlin 2.4.21,
  JDK 21, NDK 27.2 (el bridge se compila con `externalNativeBuild`).
- `./gradlew assembleDebug` → `app/build/outputs/apk/debug/app-debug.apk` (firma debug
  local, `debug.keystore` gitignored, credenciales android/androiddebugkey).
- Bibliotecas empaquetadas en `lib/arm64-v8a/`: `libgta4bridge.so` (Gradle), `libgta4iv.so`,
  `libhook_impl.so`, `libmain_hook.so`, `libfile_redirect_hook.so`, `libgsl_alloc_hook.so`
  (adrenotools, construidas por el árbol del motor) y `libvulkan_turnip.so`
  (**Turnip v24.1.0-R18 variante a6xx** — la última build a6xx publicada por
  AdrenoToolsDrivers; Mesa retiró a6xx de sus builds nuevas y la v26.0.0-R8 del upstream es
  solo a7xx). El Adreno 650 del S20 FE es a6xx. Por defecto el motor usa el driver del
  teléfono; Turnip se activa escribiendo `turnip` en el switch `files/vk_driver`.
- `libgta4iv.so` y `jniLibs/` **nunca se commitean**: son material derivado del juego.

## 3. Puerta de certificación de `libgta4iv.so` (§7 del pipeline, evidencia aquí)

1. ELF: `file libgta4iv.so` → «ELF 64-bit LSB shared object, ARM aarch64» — **VERIFICADO (run 52205012316: NDK r27c, Android 29, 115 MB)**.
2. Símbolos: `nm -D libgta4iv.so | grep Java_com_gta4port_MainActivity_native` → los 7
   símbolos que el bridge exige (máscara 0x7F: start/status/frame_counter/set_surface/
   set_pad/set_focus/set_background) — **VERIFICADO: 15 símbolos `MainActivity` presentes, los 7 exigidos incluidos**.
3. APK: `unzip -l app-debug.apk` → las 7 .so en `lib/arm64-v8a/` — **VERIFICADO: libgta4iv.so 101 MB + libgta4bridge.so + 4 hooks adrenotools + libvulkan_turnip.so (8.4 MB); firma debug verificada con apksigner (CN=Android Debug)**.
4. Handshake en dispositivo (`symbols_found_mask == 0x7F`, `game_lib_loaded == 1`): **pendiente** — requiere el S20 FE.
5. Arranque real del juego: **pendiente** — requiere el S20 FE (TU8 ya obtenido y validado: §4) + staging completo.

## 4. TU8: dependencia concreta, no simulada

**Estado: OBTENIDO Y VALIDADO (28-dic-2026).** El propietario aportó `default.xexp`
(2.582.528 bytes, commit `a9a0a00` en el repo privado de build); la réplica de
`ValidatePatch` lo valida **5/5** contra el `default.xex` del usuario: SHA-256 del archivo
completo `480aee5e…48fd3` (= pin del motor), target `0.0.8.5`, source `0.0.0.5`, digest de
la firma RSA del base. El instalador del motor lo exige para completar el staging
(`gta4_installer.cpp:958`): XEX base 1.00 **+ TU v8** (`default.xexp` crudo hermano del base,
o paquete STFS que lo contenga, Title ID `545407F2`). Sin él: el launcher instala/arranca el
motor, el staging aborta con el mensaje del propio motor («The supported retail 1.00 source
requires the GTA IV v8 title update») y **el juego no arranca**. Nada se finge: el APK y el
`.so` son reales; la puerta de ejecución queda cerrada hasta tener el TU8.

- Paquete oficial USA de referencia (upstream LibertyRecomp, README):
  `TU_1A581VI_000000K000000.0000000000205`, 3.715.072 bytes,
  MD5 `f041b5f6721d7ee578560bac21668826`, SHA-1 `88d1c438814298b6da987b3ad5edc7e48a769ac9`.
- Vías (§5d del pipeline): consola propia con disco y Xbox Live (RGH permite copiar el
  paquete de la caché; retail no da acceso a archivos), endpoint CDN de Xbox Live (sin
  confirmar que siga activo), espejos comunitarios (la autenticidad NO se confía al espejo).
- **Verificación obligatoria antes de usarlo** (cualquier fuente):
  `python3 scripts/engine/verify_game_files.py --game-dir <carpeta-con-xexp>` — extrae y
  aplica `ValidatePatch` réplica: SHA-256 del XEXP `480aee5e…48fd3`, target `0.0.8.5`,
  source `0.0.0.5`, digest de firma del base. El motor repite la validación en el staging.

## 5. Importación al teléfono (estructura preservada)

Destino exacto (`LauncherViewModel.kt:92-94`):
`/storage/emulated/0/Android/data/com.aistudio.libertyiv.qvxrmk/files/gta4/`

La carpeta del usuario (`Download/Grand Theft Auto IV/`) se copia ENTERA, con sus nombres
exactos: `default.xex`, `common.rpf`, `xbox360.rpf`, `audio.rpf` y los directorios `common/`,
`xbox360/` (y `$SystemUpdate`, que el motor ignora al haber un único `default.xex` en la
raíz). El verificador v3 (`scripts/engine/verify_game_files.py`) es la misma comprobación
que hace el motor; ejecútalo en el PC contra la carpeta ANTES de empujar, y en el teléfono
el launcher muestra el conteo de elementos y la presencia del XEX.

```bash
# 1) Verificar la carpeta en el PC (XEX retail + sanity RPF2 + tu8 crudo/paquete):
python3 scripts/engine/verify_game_files.py --game-dir "/ruta/Grand Theft Auto IV"

# 2) Instalar el APK:
adb install -r app-debug.apk

# 3) Importar el juego (estructura preservada; crea el árbol completo):
adb shell mkdir -p /storage/emulated/0/Android/data/com.aistudio.libertyiv.qvxrmk/files/gta4
adb push "/ruta/Grand Theft Auto IV/." \
  /storage/emulated/0/Android/data/com.aistudio.libertyiv.qvxrmk/files/gta4/

# 4) Verificar en el teléfono:
adb shell ls -la /storage/emulated/0/Android/data/com.aistudio.libertyiv.qvxrmk/files/gta4/
adb shell md5sum /storage/emulated/0/Android/data/com.aistudio.libertyiv.qvxrmk/files/gta4/default.xex
```

El `.` final en `adb push` copia el CONTENIDO de la carpeta (la raíz del juego queda en
`gta4/`), preservando los directorios `common/` y `xbox360/` tal como exige
`MountSource`/`CopyTree` del motor. Si One UI bloquea `adb push` dentro de `Android/data`,
alternativa en dos pasos con el APK debuggable: `adb push` a `/sdcard/Download/` y mover con
`adb shell run-as com.aistudio.libertyiv.qvxrmk cp …` (el APK debug lo permite).

## 6. Estados finales (verdad por componente)

| Componente | Estado | Evidencia |
|---|---|---|
| `default.xex` del usuario | Disponible y comprobado | §5b del pipeline: `supported`, digest XXH3 completo |
| Carpeta extraída del disco | Disponible (en el teléfono) | 6 elementos registrados 28-dic |
| Clave AES RPF | Disponible y comprobado (integrada) | `aes_key.bin` 32 bytes upstream, pasa `-DGTA4_RPF_AES_KEY_SOURCE` vía CMake del motor |
| Codegen `ppc_iv/` | Disponible y comprobado | C-5: 222 archivos/170 MB/0 avisos, hand edits 3/3 |
| `libgta4iv.so` | **Generado en CI (run 52205012316) y verificado** — ELF ARM64 NDK r27c, 115 MB, símbolos JNI completos | §3 de este documento |
| `libgta4bridge.so` | Disponible y comprobado | en el APK; 82/82 tests de contrato host |
| APK launcher | **Generado en CI (run 52205012316) con el motor dentro** — 133.7 MB, firma debug verificada, 7 .so en lib/arm64-v8a | §3 de este documento |
| Importación | Puede comprobarse automáticamente | verificador v3 + comandos §5 |
| TU8 `default.xexp` | **Obtenido por el propietario y VALIDADO 5/5** — 2.582.528 bytes, SHA-256 = pin `480aee5e…`; réplica `ValidatePatch` en verde | §4 |
| Staging en dispositivo | Requiere una acción mía (TU8 + S20 FE) | `gta4_installer.cpp:958` |
| Arranque real 60 FPS | Pendiente de validación (hardware) | ENG-01..05 |
