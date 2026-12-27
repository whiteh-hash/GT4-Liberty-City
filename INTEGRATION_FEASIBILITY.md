# Prueba de Viabilidad — Opción B: LibertyDroid como motor nativo dentro del APK de Liberty IV

**Rama:** `gta4-android-arm64` (creada sobre `cleanup/liberty-launcher-core` @ `5a329cc`, cabecera del PR #1; `main` sin modificar ni fusionar)
**Fecha:** 28 de diciembre de 2026
**Motor:** Jauidev/LibertyDroid @ `c069598` (GPL-3.0) · **Launcher:** `com.aistudio.libertyiv.qvxrmk` / namespace `com.example`

## 1. Alcance y método

Análisis por lectura directa del código real de ambos proyectos, con citación `ruta:línea` de cada afirmación. Este documento no declara nada implementado: evalúa integrabilidad. Las referencias visuales A/B de la página 2 del PDF (`docs/Especificacion_Tecnica_GTA_IV_Android_Adreno_Samsung_v3_73963768.pdf`) fueron inspeccionadas y delimitan lo que NO se tocará: composición, jerarquía, tipografía y temas del launcher permanecen intactos. Toda prueba que exija hardware o ISO queda marcada **PENDIENTE DE VALIDACIÓN** (regla de verdad, §2 de la especificación).

## 2. Restricciones estructurales verificadas

| # | Restricción | Evidencia en el código | Consecuencia de diseño |
|---|---|---|---|
| R1 | Un solo motor por proceso: `libgta4iv.so` (GTA IV) y `libgta4.so` (EFLC) no pueden convivir en un proceso | `android/src/com/gta4port/MainActivity.java:43-49` (comentario + `loadGameLibrary`, decide por `files/selected_game`); cambio de juego vía `launcherRestart()` (`MainActivity.java:269`) con salida controlada del proceso | El APK integra ambas librerías pero carga una según `selected_game`; cambiar de juego = reinicio controlado de proceso (patrón ya usado por el propio motor) |
| R2 | Los JNI del motor están atados por nombre a `com.gta4port.MainActivity` | 7 funciones de juego: `nativeStart` (`runtime/os/android_app.cpp:41`), `nativeStatus` (`:154`), `nativeFrameCounter` (`:161`), `nativeSetSurface` (`:173`), `nativeSetPad` (`:189`), `nativeSetFocus` (`:212`), `nativeSetBackground` (`:225`); 9 de launcher en `runtime/os/launcher.cpp:639-740` | Tres vías: (a) clase contenedora `com.gta4port.MainActivity` en el APK del launcher (cero cambios de motor); (b) bridge `.so` con `RegisterNatives` que resuelve los símbolos `JNIEXPORT` por `dlsym`; (c) parche del motor. Elección: **(b)**, con (a) como fallback. Contrato completo en `INTEGRATION_PLAN.md` §3 |
| R3 | ¿Rutas hardcodeadas del package? **NO** | `MainActivity.java:49,233,245-246,663,711,801` pasan `getExternalFilesDir(null)`, `getFilesDir()`, `nativeLibraryDir` y assets como parámetros; `android_app.cpp:48-53` los convierte en `GTA4_GAME_DIR`, `GTA4_SAVE_DIR`, `XDG_DATA_HOME` | El motor funciona dentro de otro package **sin modificación**: recibe las carpetas del launcher |
| R4 | El juego necesita una `Surface` propia para Vulkan | `nativeSetSurface(Surface)` (`android_app.cpp:173`); el flujo actual crea un segundo `SurfaceView` al jugar (`MainActivity.java:606-761`) | La Activity Compose hospeda un `SurfaceView` de juego y reenvía el `Surface`; el presentador Vulkan se monta sobre esa `ANativeWindow` |
| R5 | Ciclo de vida ya resuelto por el motor | `nativeSetFocus(false)` pulsa START 200 ms salvo menú de pausa abierto, flag `0x82C30C14` (`android_app.cpp:212-220`); `nativeSetBackground(true)` congela hilos de render/audio/vblank en puntos seguros (`android_app.cpp:225-239`, `runtime/os/background.*`) | Reenvío directo desde `onPause/onResume/onStop/onStart/onWindowFocusChanged` de la Activity Compose |
| R6 | El launcher ImGui del motor es opcional | Extra de intent `GTA4_LAUNCHER=0` salta el launcher ImGui y arranca el juego directamente (`MainActivity.java:160`; documentado en `:33-40`) | El launcher Kotlin toma el control total; ImGui queda inutilizado en la integración |
| R7 | Los switches de rendimiento se re-leen en caliente cada 1 s | Tabla de 22 switches (`rexglue_glue/graphics.cpp:215-237`): `frame_limit`, `pacing_mode`, `density`, `draw_distance`, `fog`, `draw_distance_auto`, `shadow_*`, `fps_guard`, `thermal_ceiling`, `reuse_lighting`, `quality`, …; se leen «junto a los saves» (`graphics.cpp:180`, ruta = padre de `GTA4_SAVE_DIR`, `graphics.cpp:390-392,416`) | Configuración gráfica aplicable sin reiniciar: el bridge escribe los archivos junto al save dir del launcher |
| R8 | Opciones de arranque por cadena `NAME=value` → `setenv` | Parseo en `android_app.cpp:130-141`; opciones que el launcherImGui compone en `GameOptions()` (`runtime/os/launcher_ui.cpp:994-1010`): `GTA4_LANGUAGE`, `GTA4_FPS`, `GTA4_TOUCH`, `GTA4_TOUCH_ALPHA/_SCALE/_HAPTIC`, `GTA4_LAUNCHER_CVARS` | El bridge compone esta cadena de forma tipada desde `EngineConfig` |
| R9 | ABI y niveles de SDK | Motor: solo `arm64-v8a`, NDK 27.2, `minSdkVersion=29 targetSdkVersion=34` (`android/AndroidManifest.xml:9`); launcher: `minSdk 24`, compileSdk 37 (`app/build.gradle.kts`) | Subir `minSdk` del launcher a 29 (S20 FE = Android 10+). Alineación 16 KB: NDK r27 alinea por defecto; verificar `zipalign` en la etapa de build |
| R10 | Dependencias nativas a empaquetar | `tools/build-apk.sh:45-70` + `CMakeLists.txt:130-164`: `libgta4iv.so` (motor), opcional `libgta4.so` (EFLC), `libvulkan_turnip.so` (v26.0.0-R8), hooks de libadrenotools (`libhook_impl`, `libmain_hook`, `libfile_redirect_hook`, `libgsl_alloc_hook`); enlaza `log`, `aaudio`, `adrenotools`, `EGL`, `GLESv3`, `android` | Se empaquetan en `jniLibs/arm64-v8a`; el motor abre su propio loader Vulkan (`gta4port_open_vulkan_loader`), no depende del `libvulkan` del sistema |
| R11 | Telemetría real del juego existe | `nativeFrameCounter` (`android_app.cpp:161`, array float: FPS, ms medio, ms peor, contador atómico del hilo de render); `nativeStatus()` (`android_app.cpp:154`) → `Describe()` (`runtime/os/status.cpp`): FPS por `GetGpuSwapCount`, hilos guest, disco, errores; CPU/RAM/batería del proceso ya medidas por el launcher | La pantalla Rendimiento separará «FPS del Launcher» (Choreographer, ya etiquetado en PR #1) de «FPS del Juego» (bridge) |
| R12 | Saves reales legibles sin ejecutar el juego | `runtime/kernel/xam.cpp:402+` (`XamRegisterSaves`, `ContentRecordPath`): carpeta por slot + registro `<slot>.xcontent` hermano (nombre de misión UTF-16BE, episodio, fecha; `runtime/os/launcher_ui.cpp:385-410`) + `<slot>.thumbnail` | «Continuar partida» lista datos reales leyendo `GTA4_SAVE_DIR`; el juego enumera los saves registrados al arrancar |
| R13 | Requisitos Vulkan | Vulkan 1.2 + depthClamp, sampleRateShading, independentBlend, descriptor indexing, bufferDeviceAddress, dynamic rendering; Adreno sin requisitos → Turnip incluido (README del motor; `runtime/os/gpu_probe.cpp` y `vk_driver.cpp:134-201` según auditoría) | El diagnóstico del launcher (probe EGL + PackageManager, ya real) se amplía con el probe del bridge |

## 3. Brechas identificadas y su camino de solución

| # | Brecha | Camino propuesto |
|---|---|---|
| B1 | `minSdk` 24 (launcher) vs 29 (motor) | Subir a 29 en `app/build.gradle.kts`, documentado en el reporte |
| B2 | `IsSupportedLimit` admite 0/30/40/60/120 y **45 no está en la lista** (`rexglue_glue/eflc/gta4_frame_limiter.h:10-13`); el cvar `gta4_frame_limit` permite 0/20/30/40/60/120 con default 30 en Android (`rexglue_glue/native_options.cpp:36-40`). El limitador aritmético ya usa corrección fraccional (`kNanosecondsPerSecond % fps`), por lo que 45 es viable si se autoriza el parche | Parche mínimo y documentado al motor: añadir 45 a `IsSupportedLimit`. Alternativa sin parche: UI con 30/40/60 y 45 marcado «No disponible» hasta el parche. Decisión pendiente del usuario (plan §6) |
| B3 | El editor táctil rico del motor (`rexglue_glue/eflc/input/`, ~6.500 líneas con persistencia `touch-controls.ini`) **no se compila** en el APK del motor (`cmake/rexglue.cmake:204-232`); el APK trae `TouchControls.java` con layout fijo (`android/src/com/gta4port/TouchControls.java:96-113`, posiciones hard-coded) | Etapa 1: overlay táctil del launcher (presets ya persistidos con coordenadas normalizadas) que alimenta `nativeSetPad` (`android_app.cpp:189-203`: botones u16, triggers u8, thumbs i16) — entrada real verificable en el motor. El pad propio del motor se silencia con `GTA4_TOUCH=2` (nunca). Etapa opcional C-3.5: compilar el sistema rico y mapear presets→`touch-controls.ini` |
| B4 | Cierre limpio inexistente: `XamLoaderTerminateTitle` es stub (`runtime/kernel/imports.cpp:466`); la salida actual es `finish()`/`Runtime.exit(0)` | Secuencia de shutdown propia del bridge (etapa C-4): `nativeSetBackground(true)` (congelación probada) → teardown de surface → flush → fin controlado del proceso; diseño y prueba dedicados antes de declarar estable |
| B5 | El motor no compila sin material del usuario (`ppc/`/`ppc_iv/` los genera XenonRecomp desde la ISO; `tools/fetch-deps.sh` descarga terceros en commits clavados) | Los `.so` del motor se producen con `tools/build-android.sh` en el entorno del usuario o en CI con sus artefactos. Este repo compila todo lo demás (launcher, bridge, tests) sin ISO |
| B6 | Opciones de UI sin clave directa hoy: «Texturas» y «Efectos visuales» LOW..ULTRA no existen como cvars individuales; el motor expone preset 0-5 + 7 niveles personalizados (sombras, distancia de visión, detalle, población, reflejos, AA de reflejos, luces) + `gta4_resolution_quality` | Contrato de mapeo exacto (plan §4). Opciones sin clave real se deshabilitan/«No disponible en motor» hasta existir — nunca falsas (regla de verdad). Se exige decisión mínima de etiquetado sin alterar el diseño |

Además, para cumplir la §7 de la especificación (prohibido degradar imagen automáticamente): los mecanismos automáticos de degradación del motor quedan **desactivados por defecto** en la integración (`draw_distance_auto=0`, `thermal_ceiling=0`), documentándose que solo se activan con consentimiento explícito del usuario. El default del motor en Android (`gta4_frame_limit=30`) se sustituye por el valor de `EngineConfig` (60 por defecto).

## 4. Compilable y probado SIN material del usuario (este repo)

- Launcher Kotlin completo (la CI añadida en el PR #1 ya ejecuta build + tests unitarios).
- `libgta4bridge.so`: código propio enlazado por `dlsym` en tiempo de ejecución; **no requiere** fuentes `ppc/` ni ISO → compilable con `externalNativeBuild` en Gradle dentro de la CI.
- Tests unitarios del contrato: versionado ABI, mapeo `EngineConfig` → claves del motor, serialización de presets → eventos de pad, parser de `.xcontent` sobre muestras sintéticas documentadas.
- Máquina de estados de ciclo de vida (focus/background/surface) probada con doble de prueba (fake engine) hasta tener motor real.

## 5. PENDIENTE DE VALIDACIÓN (requiere material externo)

- `libgta4iv.so` real: ISO USA de GTA IV (`default.xex` v5, Media ID `6AC07221`) aportada legalmente por el usuario; nunca se sube al repositorio.
- Hardware Galaxy S20 FE 5G **SM-G781U** (Adreno 650): arranque, 45/60 FPS, termales, pantalla completa sin bordes en One UI, editor táctil dentro del juego, persistencia tras reinicio del dispositivo.
- Drivers: Adreno stock vs Turnip.
- Sesiones de 60 minutos × 3 con p50/p95/p99 (ENG-04).

## 6. Veredicto

**VIABLE CON CONDICIONES.** No se ha encontrado ninguna barrera estructural: rutas 100 % inyectables (R3), JNI vinculable sin tocar el motor (R2), ciclo de vida ya implementado en el motor (R5), un-motor-por-proceso resuelto por el propio motor (R1), telemetría de juego disponible (R11), saves reales legibles (R12), switches calientes para configuración en vivo (R7). Las brechas B1-B6 tienen camino concreto en `INTEGRATION_PLAN.md`.

La viabilidad queda **demostrada a nivel de código**; la validación funcional exige hardware e ISO y **no se declara probada** (vocabulario de estado del `IMPLEMENTATION_REPORT.md` existente, que se conserva íntegro).
