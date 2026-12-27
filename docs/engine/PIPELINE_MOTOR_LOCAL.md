# Pipeline del motor — de la ISO local del usuario a `libgta4iv.so` (100 % local)

**Rama:** `gta4-android-arm64` · **Revisión 2 (28-dic-2026).** Resuelto contra el código fuente real de LibertyDroid `c069598` (clon local del commit exacto fijado por `INTEGRATION_FEASIBILITY.md`), no contra resúmenes. **Estado del artefacto: `libgta4iv.so` NO EXISTE.** La regla de verdad se mantiene: no se marca «generado» hasta que exista el ELF ARM64 y se haya verificado (§7).

## 1. Resolución definitiva: ¿XEX base, TU8 o ambos?

**Respuesta cerrada con file:line del motor:**

| Flujo | Material exigido | Evidencia (LibertyDroid `c069598`) |
|---|---|---|
| **COMPILAR** `libgta4iv.so` (codegen XenonRecomp) | **Solo el XEX base** (GTA IV USA retail 1.00, XEX version 5). **SIN TU8/default.xexp** | `config/gta4iv.toml:1` «…XEX version 5, **no TU**»; `[main] file_path = "../private/gta4/default.xex"` **sin** `patch_file_path` (`:2-5`); `tools/recompile-iv.bat:7` ejecuta XenonRecomp con esa config |
| **INSTALAR/EJECUTAR** (staging en dispositivo) | XEX base retail 1.00 **+ TU v8 obligatorio** (`default.xexp` hermano o paquete STFS con él) | `gta4_installer.cpp:958` «The supported retail 1.00 source requires the GTA IV v8 title update»; `:874-877` «The required sibling default.xexp is missing»; `ValidatePatch` `:330-358` |

El TU no invalida la extracción del disco: es un **material adicional** que el instalador del motor exige para completar el staging.

## 2. Cadena de validación EXACTA del motor (replicada por nuestro verificador)

El instalador del motor no acepta «un XEX parecido»: aplica esta cadena en orden exacto
(`gta4_source_inspector.cpp:443-506`, `gta4_installer.cpp:252-358`; structs de
`third_party/rexglue/include/rex/system/util/xex2_info.h`):

1. Magic `XEX2` y cabecera acotada (`ParseGameXex:271-290`); tabla de headers opcionales de **8 bytes** (clave + valor/offset) — `xex2_header:542-551`.
2. `module_flags == XEX_MODULE_TITLE (0x1)` (`:456`).
3. `title_id == 0x545407F2` (`:459`).
4. `media_id == 0x6AC07221` (`:463`).
5. `region == 0x000000FF` **exacta** (NTSC-U; un dump region-free es rechazado) (`:468`, `xex2_info.h:108`).
6. `xex_version == 0x00000005` y `base_version == 0x00000005` (retail 1.00; formato major:4|minor:4|build:16|qfe:8 → «0.0.0.5») (`:474-475`).
7. `SHA-1(firma RSA 0x100) == 192b3f567c59360c6ce211820d776f6b25251a89` (`:481-484`, pin `:49-52`).
8. `XXH3-64(archivo completo) == 2823947441600373906` (`InspectGameXex:499`, pin `:46`).
9. Para el TU (`ValidatePatch:330-358`): flags `0x10|0x40` + delta descriptor; `target == 0x00000805` («0.0.8.5» = v8); `source == 5`; **SHA-256 completo del XEXP == `480aee5e…48fd3`** (`:345-348`); `SHA-1(firma RSA del base) == digest_source` del delta (`:350-357`).
10. Vía rápida: un staging cuyo `default.xex` ya está a versión objetivo con `SHA-256 == 8268fdc9…1ff21` pasa sin XEXP (`ValidateInstalledPair:865-867`).

`scripts/engine/xex_inspect.py` replica esta cadena 1:1 (parseo estructural, no búsqueda de bytes) y `verify_game_files.py` la aplica a la carpeta.

## 3. Requisitos exactos, por fase

### 3a. COMPILAR el motor (produce `libgta4iv.so`)

Entorno (README.md:171-187): **Windows + Git Bash + Python 3 + Node.js**; Android SDK (build-tools 36.0.0, plataforma 34, CMake 3.31.6) y **NDK 27.2.12479018** (`tools/build-android.sh:9`); JDK y VS Build Tools 2022.

| # | Paso | Comando real |
|---|---|---|
| C-1 | Clonar LibertyDroid y dependencias clavadas | `git clone https://github.com/Jauidev/LibertyDroid` + `bash tools/fetch-deps.sh` (xenia-canary `e6cd2e4`, XenonRecomp `ddd128b`, simde, volk, zstd, etc. con parches) |
| C-2 | Turnip | Descargar de AdrenoToolsDrivers → `third_party/turnip/v26.0.0-R8/` |
| C-3 | LibertyRecompLib | Copiar de LibertyRecompAndroid a `third_party/rexglue/` + cachés de shaders con `tools/gta4_shader_override_compiler.py` |
| C-4 | XEX base | Extraer `default.xex` de la ISO USA → `private/gta4/default.xex` (validar antes con `xex_inspect.py`) |
| C-5 | Codegen | `build-xenonrecomp.bat` + `tools\recompile-iv.bat` (→ `ppc_iv/`) |
| C-6 | Build ARM64 | `bash tools/build-android.sh iv gta4app` (árbol `build/arm64-iv`, `GTA4_IV=ON`, API 29) |
| C-7 | Artefacto | `tools/build-apk.sh` → strip de `build/arm64-iv/libgta4.so` (target CMake `gta4app`, `OUTPUT_NAME gta4`) → **`lib/arm64-v8a/libgta4iv.so`** (`build-apk.sh:54`) |

**Limitación RESUELTA (28-dic-2026):** el repo público de LibertyDroid NO define
`GTA4_RPF_AES_KEY_SOURCE` (`#error` en `gta4_installer.cpp:37-39`) ni su build la pasa —
pero la clave **no es un secreto del usuario**: está **tracked en el proyecto upstream**
LibertyRecomp/LibertyRecompAndroid como `LibertyRecompLib/aes_key.bin` (32 bytes exactos,
verificado en ambos clones; el CMake upstream `gta4-recomp/CMakeLists.txt:85-97` la pasa
como `GTA4_RPF_AES_KEY_SOURCE` y como recurso). La copia C-3 (LibertyRecompLib →
`third_party/rexglue/`) la trae. Al compilar LibertyDroid hay que pasarla explícitamente:
`-DGTA4_RPF_AES_KEY_SOURCE=<ruta>/LibertyRecompLib/aes_key.bin`. **No se sube nunca a
este repositorio.** Se usa para INSTALAR (descifrar el TOC RPF2 en el staging,
`FindRpfAesKey:416-429` exige 32 bytes exactos), NO para el codegen (ya ejecutado, §5c).

### 3b. INSTALAR/EJECUTAR en el dispositivo (Galaxy S20 FE 5G SM-G781U, Adreno 650)

**Fuente (tu extracción del disco — la carpeta actual, sin re-extraer):**

| # | Elemento | Papel en el motor |
|---|---|---|
| R-1 | `default.xex` | Exactamente uno en la raíz (`gta4_installer.cpp:611-613`); retail 1.00 validado por digest |
| R-2 | `common.rpf` | Extraído por el motor → `common/` (`gta4_rpf_extractor.cpp:565`) |
| R-3 | `xbox360.rpf` | Extraído → `xbox360/` (`:566`) |
| R-4 | `audio.rpf` | Extraído → `audio/` (`:567`); faltante = error «The GTA IV source is missing …» (`:573-575`) |
| R-5 | `common/` | Directorios sueltos del GDFX, copiados por `CopyTree` (`:1044`) |
| R-6 | `xbox360/` | ídem |

**Adicional (fuera del disco, exigido por el instalador):** TU v8 = `default.xexp`
(crudo o dentro del paquete STFS; el payload del paquete pasa a `update/` — `:1057-1066`).
El motor extrae los RPF con su clave AES integrada, escribe `aes_key.bin` (`:1078`) y el
manifiesto `.install-manifest` (`WriteManifest:731-766`). La VFS del runtime resuelve las
rutas guest (`game:\common.rpf`, `d:\…`) sobre lo extraído (`runtime/kernel/io/nt_file.cpp:5`).

**Destino en el dispositivo:** `GTA4_GAME_DIR` = `Android/data/com.aistudio.libertyiv.qvxrmk/files/gta4/`
(`LauncherViewModel.kt:92-94`) + `save_gta4/` para saves (ya cableado en el launcher).

**Situación REAL del material del usuario (registrada 28-dic-2026, sin supuestos):**
carpeta `/storage/emulated/0/Download/Grand Theft Auto IV/` con directorios
`$SystemUpdate`, `common`, `xbox360` y archivos `audio.rpf` (764 KB), `common.rpf`
(16.42 MB), `default.xex` (11.29 MB — el validado, supported), `xbox360.rpf` (57.52 MB).
`$SystemUpdate` es la partición de actualización de consola del XGD2; el motor solo exige
«exactamente un default.xex» en la fuente (`gta4_installer.cpp:611-613`), que está en la
raíz. **NO tiene** TU8/default.xexp ni paquete de actualización (§5d: cómo obtenerlo).
Los tamaños RPF reportados se comprueban objetivamente con la validación RPF2 del
verificador (magic + TOC declarado vs tamaño real, §5): si el TOC declarado excede el
archivo, la extracción está truncada y hay que re-extraer el disco.

### 3c. Lo que NUNCA se pide ni se sube

ISO, `default.xex`, `default.xexp`, RPFs, clave AES, saves: todo permanece en tu
almacenamiento local. El repositorio solo recibe código, scripts y documentos.

## 4. ¿ISO completa o carpeta extraída?

Ambas aceptadas por el motor (`MountSource`: ISO GDFX, carpeta host o STFS/SVOD —
`gta4_source_inspector.cpp:115-185`). **Tu carpeta de seis elementos es una fuente válida;
no hace falta re-extraer.** Herramienta local de extracción si hiciera falta:
`extract_iso.py` (360tools, MIT; XGD2 soportado).

## 5. Herramientas de verificación local (este repo)

```bash
# Inspección estructural profunda de un XEX/XEXP (Title, Media, versiones, región,
# firma RSA, secciones, cifrado; empareja el TU con --base):
python3 scripts/engine/xex_inspect.py  <default.xex>
python3 scripts/engine/xex_inspect.py  <default.xexp> --base <default.xex>
python3 scripts/engine/xex_inspect.py  --selftest     # 13 casos de la cadena del motor

# Carpeta completa: seis elementos + XEX + TU + tamaños + veredicto:
python3 scripts/engine/verify_game_files.py --game-dir <carpeta>
```

Códigos de salida: `0` válido/aceptado, `2` inválido o incompleto — **un XEX inválido nunca
es una inspección exitosa**. Sin el módulo `xxhash`, el estado es
`supported-pending-digest` (los metadatos pasan; el digest completo lo aplica el motor
igualmente). Resultados reales de la sesión (fixture sintético): selftest 13/13 OK;
carpeta completa con XEX sintético → `wrong-signature` exit 2 (correcto: no es el retail
real); carpeta incompleta → exit 2; XEX con magic corrupto → `corrupt-image` exit 2;
XEXP de prueba con pin real → rechazado con el mensaje exacto del motor. Cross-check con
`xex_info.py` de 360tools (implementación independiente): concordancia total en flags,
header count, security offset e image size.

### 5b. Resultados REALES sobre el `default.xex` del usuario (28-dic-2026)

El usuario subió su `default.xex` (SHA-256 `586f29cd…0ac37`) y se inspeccionó con
`xex_inspect.py` (con módulo `xxhash` instalado → digest completo activo):

| Campo | Valor real | Pin del motor | Resultado |
|---|---|---|---|
| Tamaño | 11.841.536 bytes | — | — |
| Module flags | 0x00000001 (TITLE) | 0x00000001 | OK |
| Media ID | `6AC07221` | `6AC07221` | OK |
| Title ID | `545407F2` | `545407F2` | OK |
| Versión XEX / base | 0.0.0.5 / 0.0.0.5 | 0x00000005 / 0x00000005 | OK (retail 1.00, sin TU aplicado) |
| Región | USA `0x000000FF` exacta | `0x000000FF` | OK |
| SHA-1(firma RSA) | `192b3f56…51a89` | `192b3f56…51a89` | OK |
| XXH3-64 completo | `2823947441600373906` | `2823947441600373906` | **OK — archivo entero idéntico al retail** |
| Formato | cifrado=normal (1), compresión=basic (1), info_size=0x20 | — | coherente con retail |
| Secciones | code=144 data=115 ro=28 páginas; load 0x82000000; imagen 0x11F0000 | — | — |

**Veredicto: `supported` · exit 0** (selftest 13/13 en la misma sesión). El XEX del
usuario ES el retail USA 1.00 que el motor exige, verificado byte a byte por el digest
del archivo completo — no solo metadatos. Cross-check con `xex_info.py` de 360tools:
coincide en los campos duros (file size, module flags 0x1, security 0x90, header count
15, image size 0x11F0000, execution info en 0x1CFC-adjacente). Nota honesta: 360tools
usa una convención de etiquetas distinta al enum del motor (`xex2_info.h:283-314`) —
p. ej. llama «DELTA_PATCH_DESCRIPTOR» a la entrada que en el motor es
`XEX_HEADER_TLS_INFO (0x00020104)`; nuestro inspector sigue EL ENUM DEL MOTOR, que es el
árbitro del veredicto. Dato estructural confirmado en el volcado real de la tabla de 15
headers: el XEX base de disco NO lleva `XEX_HEADER_DELTA_PATCH_DESCRIPTOR (0x000005FF)` —
el delta lo lleva el XEXP del TU8, como exige `ValidatePatch` (`gta4_installer.cpp:333`).

## 5c. Etapa C-5 (codegen) EJECUTADA de verdad — 28-dic-2026

Reproducible con `scripts/engine/build_codegen_linux.sh <default.xex> [dir_salida]`
(_documento de código, no sube material derivado_). Resultado real de esta sesión:

| Paso | Resultado |
|---|---|
| XenonRecomp `ddd128b` + `patches/XenonRecomp.patch` del motor | Compilado en Linux (CMake + g++). 2 fixes cosméticos para g++ (agregados anónimos con `be<>` en `xbox.h`/`xdbf.h`, código muerto sin uso — MSVC los tolera, g++ no) |
| Codegen sobre el **XEX base real del usuario** | **exit 0 · 222 archivos · 170 MB de C++ · ~56.000 funciones · 0 avisos** (cero instrucciones no reconocidas, cero switch tables faltantes — la config shipped del motor cubre el juego completo) |
| `tools/ppc_hand_edits.js` (3 guardas anti-null-pool, `sub_827EE370`) | **3/3 aplicados** con validación estricta de línea única — prueba de compatibilidad línea a línea con el pipeline del motor |

La salida `ppc_iv/` es **material derivado del juego del usuario: se queda local, NUNCA
se sube al repositorio** (igual que el XEX). No requiere TU8 ni clave AES
(`config/gta4iv.toml:1` «no TU»). Lo que sigue (C-6/C-7: compilar `ppc_iv/` + runtime con
NDK → `libgta4iv.so`) corre en la máquina del usuario con el NDK — `libgta4iv.so` sigue
**NO EXISTE**.

## 5d. TU8: qué acepta el motor, cómo conseguirlo (legal) y cómo verificarlo

**Formato aceptado (cerrado con file:line):** `PrepareUpdateSource`
(`gta4_installer.cpp:642-669`) acepta **(a)** un `default.xexp` crudo junto al base, o
**(b)** cualquier paquete que `MountSource` monte (ISO/carpeta/STFS) que contenga
**exactamente un `default.xexp`** y cuyo Title ID de paquete sea `545407F2`
(`:655-663`). `ValidatePatch` (`:330-358`) exige: flags `0x10|0x40` + delta descriptor,
target `0.0.8.5` (v8), source `0.0.0.5` (el retail del usuario ✓), **SHA-256 completo del
XEXP == `480aee5e…48fd3`** y `SHA-1(firma RSA del base) == digest_source` del delta.
Vía rápida sin XEXP: un staging cuyo `default.xex` ya está a v8 con
SHA-256 `8268fdc9…1ff21` (`ValidateInstalledPair:865-867`).

**Paquete oficial USA (referencia conocida-buena publicada por el upstream
LibertyRecomp, README "Game files required"):**

| Campo | Valor |
|---|---|
| Nombre | `TU_1A581VI_000000K000000.0000000000205` (Media ID 6AC07221 = tu disco) |
| Tamaño | 3.715.072 bytes |
| MD5 / SHA-1 | `f041b5f6721d7ee578560bac21668826` / `88d1c438814298b6da987b3ad5edc7e48a769ac9` |

**Fuentes (con honestidad):** el upstream **no publica enlaces** — dice que venga de
«tu propia copia». Vías, en orden de preferencia:
1. **Tu propia Xbox 360 + tu disco + Xbox Live**: el juego descarga el TU oficial de
   Microsoft. En consola con homebrew (RGH/JTAG) el paquete queda copiable desde la
   caché del HDD; en consola retail no hay acceso a archivos para sacarlo.
2. **CDN oficial de Xbox Live** (el mismo endpoint que usa la consola; herramientas
   conocidas de la scene lo descargan por Title ID). No se ha podido confirmar en esta
   sesión que el endpoint siga activo — **se dice explícitamente: sin confirmación**.
3. **Espejos comunitarios** (p. ej. el hilo del TU8 en Digiex, índice con Title/Media
   IDs). Terceros — la autenticidad NO se confía al espejo sino a la cadena de hashes
   de abajo, que es lo que el propio motor exige.

**Cadena de verificación (cualquier fuente es segura si pasa TODO esto):**
1. `sha256sum`/`certutil -hashfile` del paquete → tamaño 3.715.072 + MD5/SHA-1 de la
   tabla anterior (identifica el paquete oficial).
2. El verificador de este repo extrae el `default.xexp` del paquete (360tools
   `extract_stfs.py`) y aplica `ValidatePatch` réplica con los pines reales: **SHA-256
   del XEXP == `480aee5e…48fd3`** + metadatos (target 0.0.8.5, digest de firma del base).
   Un archivo alterado o malicioso no puede pasar esta cadena.
3. El motor repite la validación en el staging (`ValidatePatch` real) — sin TU8 válido
   el staging no completa y no se finge lo contrario.

## 6. Limitaciones encontradas (reales, no inventadas)

1. **Clave RPF AES — RESUELTA (§3a)**: viene tracked en el upstream
   (`LibertyRecompLib/aes_key.bin`, 32 bytes); hay que pasar
   `-DGTA4_RPF_AES_KEY_SOURCE=…` al compilar LibertyDroid (su build público no lo define).
2. **Build Windows-céntrico**: scripts `.bat`, `py -3`, Node.js y Git Bash (README:173); `build-android.sh` corre en Git Bash sobre Windows (`LOCALAPPDATA`, `tools/build-android.sh:8`). Linux no está cubierto por los scripts oficiales — el codegen (C-5) ya quedó probado en Linux (§5c); el build ARM64 (C-6) sigue en la máquina del usuario.
3. **Región exacta 0x000000FF**: dumps region-free/multi-región se rechazan aunque el juego sea USA.
4. **Digest completo XXH3**: exige `xxhash` en nuestro verificador; el motor lo aplica siempre (pin `:46`).
5. **TU v8 obligatorio para instalar**: sin `default.xexp` válido el staging no completa (`:958`). **El usuario NO lo tiene aún** (§5d: vías de adquisición y cadena de verificación). No bloquea el codegen ni el build del `.so`.
6. **Integración C-5**: el gate de arranque del launcher exige que `GTA4_GAME_DIR` satisfaga `VerifyInstall`/`IsInstallReady` (`gta4_installer.cpp:890-920`) — el staging (extracción RPF + TU + manifiesto) debe ejecutarse por la vía del motor o replicarse; no se finge estado.
7. **Tamaños RPF reportados por el usuario** (audio 764 KB, common 16.42 MB, xbox360 57.52 MB): se validan objetivamente con la comprobación RPF2 del verificador; si el TOC declarado excede el archivo, la extracción del disco está truncada y debe re-extraerse. El disco completo USA son 7.835.492.352 bytes (referencia upstream).

## 7. Puerta de certificación para «libgta4iv.so generado»

Solo se marca como generado cuando TODAS estas condiciones tengan evidencia:

1. `tools/build-android.sh iv gta4app` produce `build/arm64-iv/libgta4.so` (>0 bytes) y `build-apk.sh` genera `lib/arm64-v8a/libgta4iv.so`.
2. `file libgta4iv.so` → «ELF 64-bit LSB shared object, ARM aarch64».
3. Los símbolos JNIEXPORT del motor presentes (`nm`/`readelf`).
4. En dispositivo: handshake del bridge ABI v1 con `symbols_found_mask = 0x7F` y `game_lib_loaded = 1`.
5. Arranque real en el S20 FE con telemetría del motor activa (etapa C-5 de `INTEGRATION_PLAN.md`).

Precondición ya automatizable: `xex_inspect.py` sobre tu `default.xex` debe terminar en
«supported» (todos los pines del §2) antes de gastar horas de codegen/build.
**CUMPLIDA (28-dic-2026): el archivo real terminó en `supported` con digest completo
(§5b) — la precondición del codegen ya está validada con TU material.**

## 8. Estado

| Componente | Estado |
|---|---|
| Launcher (diseño no negociable, intacto) | Compilable en CI, tests Robolectric; sin cambios en `main` |
| `libgta4bridge.so` (ABI v1) | Implementado + host contract tests; compilable SIN ISO |
| Verificador local (`verify_game_files.py` + `xex_inspect.py`) | v3: selftest 5/5, sanity RPF2, TU8 (XEXP crudo + paquete STFS) |
| `default.xex` del usuario (real) | **VALIDADO 28-dic-2026 — `supported`, digest completo OK (§5b)** |
| **Codegen C-5 con el XEX real** | **EJECUTADO 28-dic-2026 — 222 archivos/170 MB/56k funciones/0 avisos + hand edits 3/3 (§5c)**; `ppc_iv/` solo local |
| Host contract tests del bridge (ABI v1, stubs) | **82/82 PASS** (28-dic-2026, ejecutados en esta sesión) |
| Resolución XEX base vs TU8 | **CERRADA** (§1, con file:line) |
| Adquisición legal TU8 + verificación | **DOCUMENTADA** (§5d) — el usuario aún NO tiene el TU8 |
| Clave AES RPF | **RESUELTA** — tracked upstream (`LibertyRecompLib/aes_key.bin`); acción del usuario: ninguna |
| `libgta4iv.so` | **NO EXISTE** — requiere C-6/C-7 (NDK) en la máquina del usuario |
| Validación en dispositivo (ENG-01..05, 60 FPS) | **PENDIENTE DE VALIDACIÓN** (hardware + material del usuario) |
