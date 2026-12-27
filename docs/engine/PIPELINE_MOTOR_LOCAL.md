# Pipeline del motor — de la ISO local del usuario a `libgta4iv.so` (100 % local)

**Rama:** `gta4-android-arm64` · **Fecha:** 28-dic-2026 · **Estado del artefacto: `libgta4iv.so` NO EXISTE (0 %).** Este documento no declara nada generado: describe la cadena verificada que lo producirá y qué material exacto exige. La regla de verdad es innegociable: no se marca «generado» hasta que exista el archivo ARM64 real y se haya verificado su compilación (§7).

## 1. Fuentes verificadas (leídas, no supuestas)

| Fuente | Dato que aporta |
|---|---|
| Jauidev/LibertyDroid (GPL-3.0) — README, `tools/build-android.sh`, `tools/fetch-deps.sh` | Motor fijado por `INTEGRATION_FEASIBILITY.md` @ `c069598`. Genera `libgta4iv.so` y `ppc_iv/`; exige ISO USA **sin actualizaciones**; `default.xex` (GTA IV) va en `private/gta4/default.xex`; Title ID `545407F2`, Media ID `6AC07221`, versión del XEX 5; EFLC: Media ID `06759F9C`, versión 10 → `libgta4.so` |
| hedge-dev/XenonRecomp — README | Convierte el ejecutable Xbox 360 (XEX2) en C++ recompilable; soporta XEXP; análisis de límites de función (`.pdata` + XenonAnalyse) y jump tables; ARM64 vía SIMD Everywhere; **no trae runtime** («Making the game work is your responsibility»); MMIO sin implementar; excepciones no soportadas |
| luisxl15/GTA-IV-RECOMP-XBOX-360 — `docs/SETUP.md` | Estructura del disco GTA IV X360 extraído: `default.xex` + `common.rpf` + `xbox360.rpf` + `audio.rpf` + directorios `common/` y `xbox360/` (~6,5 GB); disco XGD2 |
| OZORDI/LibertyRecomp — `docs/INSTALLATION_ARCHITECTURE.md` | Valida XEX2 + Title ID `545407F2`; TU = paquete STFS con `default.xexp`; staging extrae los tres RPF; clave AES RPF de 32 bytes (GTA IV) para TOCs cifrados RPF2 — ya viene con el runtime, el usuario NO la aporta |
| vaduur/LibertyRecompAndroid — `docs/android/INSTALL.md` | Prueba de viabilidad en Android: port nativo funcionando en Adreno 6xx/7xx, Android 10+, ~15 GB libres; inputs del usuario: ISO + TU |
| sp00nznet/360tools (MIT) | `extract_iso.py` (XDVDFS XGD1/XGD2), `extract_stfs.py`, `xex_info.py`, `extract_pe.py` — herramientas de extracción/inspección ejecutadas localmente |

## 2. Cadena real de generación (qué produce cada etapa)

```
ISO USA GTA IV (XGD2, propiedad del usuario, LOCAL)
   │  extract_iso.py / extract-xiso          <- PC del usuario, sin red
   ▼
default.xex  (v5 - Title 545407F2 - Media 6AC07221)
   │  LibertyDroid: copiar a private/gta4/default.xex
   ▼
XenonRecomp + ReXGlue codegen -> ppc_iv/ (C++ recompilado del PPC64 Xenon)
   │  tools/fetch-deps.sh  (descarga SOLO dependencias open-source en commits clavados)
   ▼
Android NDK r27.2 + CMake  (arm64-v8a, alineación 16 KB)
   │  bash tools/build-android.sh iv gta4app
   ▼
libgta4iv.so  (código recompilado + runtime: Vulkan/XMA/RAGE-VFS/HLE del kernel 360)
   ▼
APK del launcher (com.aistudio.libertyiv.qvxrmk) -> libgta4bridge.so hace dlopen("libgta4iv.so")
y resuelve los 7 símbolos JNIEXPORT (bridge/gta4_bridge.h, ABI v1, máscara 0x7F)
```

Punto clave: **el único material del juego que toca la compilación es `default.xex`** (unos MB). Los ~6,6 GB de datos (`common.rpf`, `xbox360.rpf`, `audio.rpf`, `common/`, `xbox360/`) se usan SOLO en tiempo de ejecución, sobre el dispositivo, y nunca salen del usuario.

## 3. Requisitos exactos, por fase

### 3a. COMPILAR el motor (PC del usuario: Linux, NDK r27.2, ~30 GB libres para el entorno)

| # | Requisito | ¿Red? | Verificación |
|---|---|---|---|
| C-1 | `default.xex` de la ISO USA original (v5, Title `545407F2`, Media `6AC07221`) | NO | `python3 scripts/engine/verify_game_files.py --game-dir <tu carpeta>` |
| C-2 | Repo LibertyDroid clonado localmente | Sí (código, no juego) | `git clone` del repo GPL |
| C-3 | `default.xex` copiado a `private/gta4/default.xex` | NO | ruta existe |
| C-4 | `bash tools/fetch-deps.sh` (dependencias open-source clavadas + parches) | Sí (solo código) | script termina sin error |
| C-5 | `bash tools/build-android.sh iv gta4app` | NO | produce `libgta4iv.so` (arm64-v8a) — **sin artefacto no se declara nada** |

### 3b. EJECUTAR en el dispositivo (Samsung Galaxy S20 FE 5G SM-G781U, Adreno 650)

| # | Requisito | Destino exacto |
|---|---|---|
| R-1 | `default.xex` | `Android/data/com.aistudio.libertyiv.qvxrmk/files/gta4/default.xex` |
| R-2 | `common.rpf` | `.../files/gta4/common.rpf` |
| R-3 | `xbox360.rpf` | `.../files/gta4/xbox360.rpf` |
| R-4 | `audio.rpf` | `.../files/gta4/audio.rpf` |
| R-5 | directorio `common/` | `.../files/gta4/common/` |
| R-6 | directorio `xbox360/` | `.../files/gta4/xbox360/` |
| R-7 | Espacio libre | ~6,6 GB de datos del juego (LibertyDroid) + espacio del APK |
| R-8 | Android 10+ (minSdk del motor 29) | S20 FE cumple |

Opcional (EFLC, «Episodes from Liberty City»): ISO propia → `libgta4.so` (Media `06759F9C`, XEX v10); el bridge la selecciona con `gta4b_set_game_lib_name("libgta4.so")`.

### 3c. Lo que NUNCA se pide ni se sube

- La ISO completa, `default.xex`, los `.rpf`, saves o cualquier dato del juego: **no se suben a GitHub, Google Drive ni a ningún servicio**. El repositorio solo contiene código, scripts y documentos (`INTEGRATION_FEASIBILITY.md` §5 ya lo fija: «aportada legalmente por el usuario; nunca se sube al repositorio»).
- La clave AES RPF de 32 bytes la incorpora el propio runtime (LibertyRecomp/LibertyDroid la «bundled»); el usuario no la aporta.

## 4. ¿ISO completa o carpeta extraída?

Basta la **carpeta extraída** si conserva la estructura GDFX íntegra (los 6 elementos de R-1..R-6). Herramientas de extracción locales: `extract_iso.py` (360tools, MIT) o `extract-xiso`; el disco GTA IV USA es XGD2. Si la carpeta actual no tiene los tres `.rpf`, la extracción fue parcial: re-extraer desde la ISO. La ISO completa también sirve (los instaladores de los ports la aceptan), pero no es obligatoria.

## 5. Riesgos verificados (no inventados)

1. **Versión del disco**: el motor exige el XEX base v5 (ISO original USA, «sin actualizaciones»). Un disco «Classics»/reimpresión o un XEX ya actualizado puede no validar. Comprobable con `xex_info.py` (360tools) antes de empezar.
2. **Extracción parcial**: carpetas generadas por conversores GOD/SVOD pueden omitir archivos; el verificador de `scripts/engine/` lo detecta.
3. **XenonRecomp genérico ≠ port terminado**: por sí solo emite C++ sin runtime; para GTA IV el runtime ya existe en LibertyDroid (GPL-3.0). No se rehará ese trabajo: se usa el motor fijado y no negociable.
4. **Compile-time**: `ppc_iv/` puede ser grande (cientos de MB de C++); la compilación es larga pero lineal y sin intervención.

## 6. Qué está listo en ESTE repo y qué falta

| Componente | Estado |
|---|---|
| Launcher (diseño no negociable, intacto) | Compilable en CI, tests Robolectric |
| `libgta4bridge.so` (ABI v1, dlopen + dlsym, switches calientes, telemetría, shutdown C-4) | Implementado + host contract tests; compilable SIN ISO |
| `GameContentValidator` (inspección honesta de `GTA4_GAME_DIR`) | Implementado (marca presencia de `default.xex`, no suficiencia) |
| Verificador local de la carpeta del juego (`scripts/engine/verify_game_files.py`) | Añadido en este commit |
| `libgta4iv.so` | **NO EXISTE** — requiere C-1..C-5 en la máquina del usuario |
| Validación en dispositivo (gate de arranque real, ENG-01..05, 60 FPS) | **PENDIENTE DE VALIDACIÓN** (exige hardware + material del usuario) |

## 7. Puerta de certificación para «libgta4iv.so generado»

Solo se marcará como generado cuando TODAS estas condiciones se verifiquen con evidencia:

1. El archivo existe en la salida de `tools/build-android.sh iv gta4app` con tamaño > 0.
2. `file libgta4iv.so` → «ELF 64-bit LSB shared object, ARM aarch64».
3. `readelf`/`nm` muestra los 7 símbolos `Java_..._native*` (o los JNIEXPORT del motor).
4. En dispositivo: handshake del bridge ABI v1 con `symbols_found_mask = 0x7F` y `game_lib_loaded = 1`.
5. Arranque real del juego en el S20 FE con telemetría del motor activa (etapa C-5, checklist de la especificación).
