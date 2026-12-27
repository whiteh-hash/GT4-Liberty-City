# Liberty IV Launcher — Implementation and Cleanup Report

**Scope:** Android launcher cleanup only. The existing visual design, Compose screens, layout hierarchy, theme, typography, illustrations, launcher icons, and other visual resources are intentionally preserved.

## Cleanup completed on this branch

- Removed unused Firebase AI / App Check, Google Services, Secrets Gradle plugin, Room, Retrofit, OkHttp logging, Moshi, and KSP dependencies and plugin declarations.
- Removed their unused version-catalog entries and unused placeholder integrations (CameraX, Navigation Compose, Accompanist permissions, DataStore, Google sign-in, and location).
- Deleted the unused `.env.example` template. The repository does not contain a Gemini/Firebase runtime integration that requires it.
- Deleted generic generated example tests; retained the real repository persistence test suite.
- Removed unused BuildConfig generation and the obsolete instrumentation-runner configuration.
- Preserved the existing signing configuration and ignored local keystore conventions. No signing key or release identity was fabricated or replaced.
- Preserved the technical PDF byte-for-byte and moved it from the AI Studio assets folder to `docs/Especificacion_Tecnica_GTA_IV_Android_Adreno_Samsung_v3_73963768.pdf`. All application images, fonts, icons, themes, and screen components remain untouched.

## Runtime truthfulness corrections

| Area | Actual state after cleanup |
|---|---|
| Native LibertyDroid engine | **NOT IMPLEMENTED / BLOCKED.** No verified JNI/native engine bridge or packaged game runtime is present in this launcher repository. |
| Continue / load game | **DISABLED** until a real native engine boot/load integration exists. Local save metadata verification is not a game load. |
| New game | Creates a local launcher save-slot record only. UI text and feedback now describe it as a local slot, not a started GTA IV campaign. |
| Save manager | Local JSON metadata, SHA-256 integrity checks, backup/restore, import/export. These are launcher records, not LibertyDroid game save states. |
| Graphics settings | Settings are persisted. Fullscreen/display mode/refresh preference are applied to the Android launcher window. Quality, shadows, textures, effects, draw distance, and Vulkan backend are **not yet wired to the game engine**. |
| Touch controls | Presets and editor positions/styles are persisted by the launcher. They are **not yet injected as input into the game engine**. |
| Performance FPS / frametime | Measures the launcher UI's Choreographer frame callbacks, not GTA IV rendering. UI label now says “FPS del Launcher”. |
| CPU | Measures the launcher process CPU time, not the game process. UI label now says “CPU del Launcher”. |
| RAM | Android system-wide memory reading. |
| Native heap | Launcher process native heap. |
| GPU utilization | Not available through the current non-root Android APIs used here. |
| Temperature | Battery temperature sensor, not SoC junction temperature. Thermal status is Android PowerManager status. |

## Intentionally not changed

- `applicationId = com.aistudio.libertyiv.qvxrmk` and `namespace = com.example`: changing the application ID can break update/install continuity and requires an explicit final package identity. A full package/namespace migration also needs a coordinated source, test, manifest, and resource-reference migration. This is not silently guessed during dependency cleanup.
- Existing signing configuration: no release keystore is present in the tracked tree, so release signing cannot be validated here.
- All UI screen files and visual assets.

## Required work for the engine integration agent

1. Add and verify the native LibertyDroid runtime and JNI bridge for the target ARM64 ABI.
2. Replace the hard-coded unavailable state with a real native library/runtime capability check.
3. Implement real game boot, campaign start, save-state load/write, and error propagation.
4. Wire persisted graphics settings to actual engine configuration and verify each setting changes the running renderer.
5. Inject touch controls into the engine input layer; verify preset positions survive restart and match in-game positions.
6. Separate launcher telemetry from engine telemetry. Add engine frame timing, game-process CPU/memory, GPU/thermal diagnostics where supported.
7. Add integration tests and device validation, including lifecycle, restart, corrupted data, and native crash recovery.

## Verification status

- Repository branch and write access: verified.
- Dependency declarations and Gradle version catalog: cleaned.
- UI design/assets: not intentionally changed.
- Native engine integration: not present in this repository snapshot.
- Gradle build and tests: **NOT YET RUN** by this editing session. Do not treat this branch as build-verified until CI completes.
- Device installation, gameplay, frame-rate targets, and release signing: **NOT TESTED**.

Status vocabulary: `IMPLEMENTED AND TESTED`, `IMPLEMENTED NOT VERIFIED`, `PARTIAL`, `BLOCKED`, `NOT IMPLEMENTED`.

---

# Integración del motor — rama `gta4-android-arm64` (Fase C-0)

**Fecha:** 28 de diciembre de 2026 · **Base:** `cleanup/liberty-launcher-core` @ `5a329cc` (cabecera del PR #1). `main` no fue modificado ni fusionado; el PR #1 permanece abierto sin fusionar y su contenido se conserva íntegro, incluido todo lo anterior de este reporte.

## Añadido en esta rama

- `INTEGRATION_FEASIBILITY.md` — prueba de viabilidad de la Opción B (LibertyDroid como motor nativo dentro del APK de Liberty IV), verificada contra código real con citación `ruta:línea` (restricciones R1-R13, brechas B1-B6). Veredicto: **VIABLE CON CONDICIONES**.
- `INTEGRATION_PLAN.md` — diseño del bridge tipado y versionado (ABI v1), tabla de mapeo por opción, etapas C-0…C-6 alineadas con §11 de la especificación, matriz de evidencia, decisiones abiertas y riesgos.

## Estado del checklist (spec v2.0 + anexo v3.0)

Ningún ID cambia de estado en esta entrega: no se ha compilado ni ejecutado nada en hardware más allá de lo que el PR #1 documenta. Todos los IDs mantienen su estado actual. Las etapas C-5/C-6 (build real con motor, rendimiento 45/60 FPS) quedan **PENDIENTES DE VALIDACIÓN** hasta que el usuario aporte el `.so` del motor/ISO y el dispositivo de referencia (Galaxy S20 FE 5G, SM-G781U).

## Próximo paso

Etapa C-1: bridge nativo (`libgta4bridge.so`) + fachada Kotlin tipada + tests de contrato, compilable en CI sin material del usuario. Las decisiones abiertas del plan §6 (45 FPS, táctil, minSdk 29, materiales) condicionan detalles de C-1 y se solicitan expresamente al usuario.

---

# Etapa C-1 — Bridge tipado y versionado (ABI v1)

**Fecha:** 28 de diciembre de 2026 · **Rama:** `gta4-android-arm64` · **Base:** `5d281ec` (C-0). `main` sin modificar; PR #1 sigue abierto y sin fusionar.

## Decisiones del usuario aplicadas (de la autorización de C-1)

1. **FPS**: NO se parcheó `IsSupportedLimit`. El selector ofrece exactamente los límites nativos del motor — 0 (Sin límite), 30, 40, 60, 120 (`rexglue_glue/eflc/gta4_frame_limiter.h:10-13`) — y el 45 desaparece de las opciones (`FpsLimitOption` en `EngineModels.kt`). El 45 sigue siendo el MÍNIMO DE RENDIMIENTO sostenido y así permanece dibujado como línea de referencia en `FrametimeChart.kt` (no es una opción del selector). Un `fpsLimit=45` guardado por builds anteriores cae a 60 vía `fromValue` (cubierto por prueba). Efecto documentado del cambio de enum en `cyclePrev/cycleNext` de `SettingsScreen`: misma fila, nuevos valores; diseño visual intacto.
2. **Controles táctiles**: el overlay del launcher es la PRIMERA implementación de entrada (decisión C-1) y su lógica ya está IMPLEMENTADA y probada en JVM: `PadOverlayController` (multitáctil real con refcount por control; bits compartidos JUMP/SPRINT→A que solo se limpian con el último control que los sostiene; zona muerta radial + sensibilidad + inversión de Y al contrato del motor; deduplicación estricta de emisiones; `releaseAll` sin botones atascados) y `GamepadOverlay` (Compose, listo para engancharse), que emiten por el único canal real `Gta4Engine.setPad` → `gta4b_set_pad` → `nativeSetPad` → `os::touch_pad::Set`. Firmas verificadas hoy en código: declaración `android/src/com/gta4port/MainActivity.java:56-58`, implementación `runtime/os/android_app.cpp:173-203` (botones u16 XAMINPUT_GAMEPAD_*, triggers 0..255, sticks i16 con Y arriba), canal `os::touch_pad` (`runtime/os/touch_pad.h`; `XamInputGetState` lo reporta como pad 0). **Sin duplicados, demostrado por construcción**: el pad táctil propio del motor (`TouchControls.java` y su lógica de `GTA4_TOUCH`, MainActivity.java:731-738) es **código Java del APK del motor, no de la .so** — en la integración no se empaqueta, y el ImGui launcher se salta porque no se llama a `nativeLauncherStart` (las devoluciones de llamada nativo→Java viven SOLO en `runtime/os/launcher.cpp:639-656`; verificado con grep de `FindClass/CallStaticVoid` en todo `runtime/` y `rexglue_glue/`). El preset touch del launcher persiste con coordenadas normalizadas (`touch_presets.json`, schema v1). Queda para C-3: enganchar `GamepadOverlay` en la pantalla de juego (`GameHost`); la entrada real en el juego se valida en dispositivo (fase E/F, PENDIENTE DE VALIDACIÓN).
3. **minSdk 24 conservado.** Análisis exigido y realizado sobre código real:
   - El manifest del motor declara `minSdkVersion=29` (`android/AndroidManifest.xml:9`), pero es la elección del APK propio del motor, **no** un requisito demostrado de la librería.
   - Requisito real de CARGA: `runtime/apu/output.cpp:9` incluye `<aaudio/AAudio.h>` y la .so enlaza `aaudio` directamente (R10); libaaudio existe desde API **26**. En API 24-25 el linker no puede cargar `libgta4iv.so` (símbolos de libaaudio ausentes). **No existe alternativa compatible sin modificar el motor** (dlopen débil + fallback OpenSL ES sería un parche del motor, fuera de alcance autorizado).
   - Los demás usos >24 del motor están guardados en tiempo de ejecución: `SDK_INT >= 30` (`setPreferMinimalPostProcessing`, MainActivity.java:129) y `>= 28` (cutout, MainActivity.java:134). No hay `ASharedMemory`, `AImageReader` ni `__ANDROID_API__` en `runtime/`/`rexglue_glue/`.
   - Consecuencias documentadas: el launcher se instala y funciona (menús, saves, ajustes) en API 24-25; el arranque del juego queda bloqueado con mensaje explícito por la compuerta `ENGINE_MIN_API = 26` de `Gta4Engine.load()` (nunca falla silenciosamente). Subir a 29 excluiría dispositivos API 24-28 de la instalación sin necesidad. El dispositivo objetivo (Galaxy S20 FE 5G, API 29+) supera ambos pisos. Si en C-2+ aparece una dependencia dura de 28/29 en el camino del juego, se documentará con el mismo método antes de tocar Gradle.
4. **Materiales**: C-1 compilado y probado SIN ISO ni `.so` del motor. Las pruebas de contrato del bridge usan una **librería de prueba** (`bridge/tests/stub_engine_lib.cpp`, `libgta4iv_test.so`) que implementa los mismos 7 símbolos; están etiquetadas como tales y son distintos de las pruebas contra el motor real, que siguen **PENDIENTES DE VALIDACIÓN** (requieren el `.so` arm64 que produce `tools/build-android.sh` con la ISO).

## Implementación (archivos nuevos y modificados)

**C++ — bridge (nuevo, `bridge/`):**
- `gta4_bridge.h` — ABI v1 pública: structs congelados (`static_assert` 64/48 bytes), códigos de error, máscara de símbolos.
- `gta4_bridge.cpp` — implementación completa: dlopen/dlsym de `libgta4iv.so` (RTLD_NOW|RTLD_LOCAL), validación de opciones y switches según el parser real del motor, escritura atómica tmp+fsync+rename, ventana de estadísticas de 240 muestras con percentiles, last_error por hilo, mutex de estado.
- `gta4_bridge_jni.cpp` — adaptador Android: `JNI_OnLoad` con `RegisterNatives` sobre `com.example.engine.JniEngineNative` (12 métodos; desajuste de firma = `JNI_ERR` en carga, no fallo tardío).
- `CMakeLists.txt` — `libgta4bridge.so` arm64-v8a; NO compila el motor (se resuelve con dlopen en ejecución), así que CI compila sin ISO.
- `tests/stub_engine_lib.cpp`, `tests/host_contract_test.cpp`, `tests/run_host_tests.sh` — prueba de contrato en host sin Android SDK.

**Kotlin (nuevo):**
- `engine/EngineAbi.kt` — espejo tipado de la ABI (versión, errores, máscara, lectores ByteBuffer little-endian con offsets congelados, `AbiCheck`, `ENGINE_MIN_API = 26` con su justificación citada).
- `engine/EngineNative.kt` — interfaz + `JniEngineNative` (`external`, nombres idénticos al registro JNI).
- `engine/Gta4Engine.kt` — fachada: carga con compuerta de API + handshake + verificación de ABI/símbolos, start, setOption, telemetría (`pollFrameStats`), pad, superficie, foco/fondo, shutdown, status/lastError, sink de auditoría (`AuditEvent`).
- `engine/EngineOptions.kt` — mapeo `EngineConfig` → claves reales (§4 del plan): switches calientes + `vk_driver` de arranque; degradación automática SIEMPRE a 0 (`draw_distance_auto`, `thermal_ceiling`, `fps_guard`, §7 de la spec); texturas y Vulkan=disabled declarados sin clave real (nunca inventados).
- `data/engine/SwitchWriter.kt` — validación (23 switches calientes + `vk_driver`; charset del parser del motor; `frame_limit` restringido a 0/30/40/60/120 porque otro valor sería SIN LÍMITE dentro del motor) + escritura atómica con `.bak` vía `AtomicFileStore`.
- `data/engine/XContentReader.kt` — parser del formato real `XCONTENT_DATA` (308 bytes BE, offsets 0/4/8/264 según `rex/system/xam/content_manager.h:44-77`; UTF-16BE en 8; nombre "EPISODIO - MISIÓN - MM/DD/YY HH:MM:SS" según `runtime/os/launcher_ui.cpp:387-412`).
- `ui/overlay/PadOverlayLogic.kt` — lógica PURA del pad táctil (sin clases Android): `PadBits` (valores literales de `TouchControls.java:25-28`, fijados por prueba), `PadAction` (botón/trigger/stick), `PadBindings.DEFAULT` (mapeo ControlId→acción real del pad), `PadState` (contrato EXACTO de `nativeSetPad`) y `PadOverlayController` (pulsar/soltar multitáctil con refcount por control; el bit compartido JUMP/SPRINT→A sobrevive a la liberación parcial — defecto detectado y corregido por la propia suite; sticks con zona muerta radial, sensibilidad 0.5..1.5 y Y de pantalla invertida al contrato del motor; deduplicación estricta; `releaseAll` a cero con una sola emisión).
- `ui/overlay/GamepadOverlay.kt` — Composable del overlay (joystick + botones) alimentado por `PadOverlaySnapshot`; el enganche en la pantalla de juego (`GameHost`) es C-3.
- `app/src/test/java/com/example/ui/overlay/PadOverlayLogicTest.kt` — 16 pruebas del pad: bits literales del motor, bindings completos, trigger a escala 255, bit compartido que sobrevive, dos dedos en el mismo botón, zona muerta/reescalado/Y-flip/sensibilidad, canales de stick independientes, deduplicación, `releaseAll`, y el canal completo overlay→fachada con sustituto tipado de `EngineNative`.

**Modificados:** `app/build.gradle.kts` (`externalNativeBuild` → `bridge/CMakeLists.txt`, `ndkVersion 27.2.12479018`, `abiFilters arm64-v8a`; **minSdk 24 sin cambios**), `data/model/EngineModels.kt` (`FpsLimitOption` a límites nativos), `app/src/test/java/com/example/PersistenceRepositoriesTest.kt` (adaptado + prueba de caída 45→60), `.github/workflows/android-ci.yml` (instala NDK 27.2 + CMake 3.22.1; dispara también en push a `gta4-android-arm64`).

## Documentación ABI (entrada / salida / errores / prueba)

| Función | Entrada | Salida | Errores | Prueba | Estado |
|---|---|---|---|---|---|
| `gta4b_abi_version` | — | u32 constante | — | host: igualdad con 1 | Verificado en host |
| `gta4b_set_game_lib_name` | nombre de .so | void | texto en last_error | host: handshake con nombre pedido | Verificado en host |
| `gta4b_handshake` | `Gta4bHandshakeInfo*` (64 B) | struct {abi, mask, loaded, name} | INVALID (NULL), NOT_LOADED (dlopen), ABI (máscara incompleta) | host: OK / NOT_LOADED / INVALID / máscara 0x7F | Verificado en host; carga real de la .so del motor PENDIENTE DE VALIDACIÓN |
| `gta4b_start` | dirs + 0..64 opciones `NAME=value` | código | INVALID por opción, NOT_LOADED sin motor, ENGINE sin JNIEnv | host: 9 aserciones de validación + unión exacta | Lógica verificada en host; arranque del hilo guest real PENDIENTE DE VALIDACIÓN (motor+ISO) |
| `gta4b_set_option` | key+value de switch | código | INVALID (clave/valor/límite), NOT_LOADED (sin start), IO (fs) | host: 12 casos + contenido de archivos | Escritura verificada en host; aplicación en el motor en caliente PENDIENTE DE VALIDACIÓN (dispositivo) |
| `gta4b_get_frame_stats` | `Gta4bFrameStats*` (48 B) | stats con percentiles | INVALID, NOT_LOADED | host: math exacta + tope 240 | Ventana verificada en host; valores reales del juego PENDIENTES DE VALIDACIÓN |
| `gta4b_set_pad` | 7 enteros (contrato u16/u8/i16) | void | texto en last_error | host: anchos de tipo intactos | Reenvío verificado; acción en juego PENDIENTE (C-3, dispositivo) |
| `gta4b_set_surface` | Surface (jobject) o NULL | void | texto en last_error | host: NULL + puntero | Reenvío verificado; swapchain Vulkan PENDIENTE (dispositivo) |
| `gta4b_set_focus` / `gta4b_set_background` | bool | void | texto en last_error | host: flags | Reenvío verificado; START por foco PENDIENTE (dispositivo) |
| `gta4b_shutdown` | reason 1..15 | código | INVALID, NOT_LOADED, ENGINE (secuencia completa C-4) | host: rangos + secuencia parcial | Parcial verificado; cierre completo B4/C-4 PENDIENTE |
| `gta4b_status` | buffer + n | texto de `Describe()` | INVALID, NOT_LOADED | host: texto | Verificado en host |
| `gta4b_last_error` | buffer + n | longitud + texto | — | host: por-hilo | Verificado en host |

## Pruebas ejecutadas (evidencia)

1. **Contrato de host (bridge real contra librería de prueba):** `bridge/tests/run_host_tests.sh` — `g++ -std=c++17 -Wall -Wextra -Werror`, 78 comprobaciones, **0 fallos** (`CONTRATO DE HOST: OK`). Cubre: resolución dlopen/dlsym de los 7 símbolos, probe honesto sin motor, 9 validaciones de `start` (incluido valor con `=` interno), 12 validaciones de `set_option` (incluidos frame_limit 45/20 y vk_driver en caliente), matemática exacta de la ventana de stats, reenvío de pad/surface/fondo con anchos de tipo, status, y la secuencia parcial de shutdown que devuelve `ENGINE` (nunca OK) mientras la secuencia completa sea C-4.
2. **Unidad JVM (fachada, datos y pad táctil, sin Android):** 46 pruebas — `PadOverlayLogicTest` (16), `EngineOptionsMappingTest` (8), `BridgeContractTest` (9), `SwitchWriterTest` (6), `XContentReaderTest` (6) y el canal overlay→fachada (incluido en las 16). Ejecutadas localmente con Kotlin 2.1.20 + JUnit 4.13.2 (stubs JVM de `android.os.Build` y jar `org.json` de Maven Central; mismo código que compila el CI): **OK (46 tests)**. En CI corren vía `testDebugUnitTest` junto a `PersistenceRepositoriesTest` (Robolectric).
3. **CI (GitHub Actions):** el workflow «Android launcher validation» compila `libgta4bridge.so` (NDK 27.2 + CMake 3.22.1), ejecuta el contrato de host del bridge y toda la suite JVM; su resultado queda registrado en la pestaña Actions del repositorio para cada push de `gta4-android-arm64`.

## Estado del checklist (sin cambios de estado salvo lo indicado)

- **C-1 (nuevo):** IMPLEMENTED AND TESTED en sus términos verificables sin motor (host 78/78 + JVM 46/46, incluido el pad táctil del launcher); ABI v1 congelada. Todo lo dependiente del motor real queda PENDIENTE DE VALIDACIÓN y está marcado fila por fila en la tabla anterior.
- ENG/UI/VIS: sin cambios respecto a C-0 (la pantalla a pantalla llega en C-3).

## Bloqueadores restantes

1. `libgta4iv.so` arm64 del motor — requiere ISO del usuario + `tools/build-android.sh` (C-5). Sin él: sin arranque real, sin telemetría de juego, sin validación de switches en caliente.
2. Dispositivo (Galaxy S20 FE 5G / SM-G781U) para UI-02..UI-13, ENG-03/04 y rendimiento 45/60 FPS.
3. Cierre limpio completo (B4) — secuencia C-4 pendiente de diseño+prueba; el bridge ya declara honestamente su estado parcial (`ENGINE`).
4. `swapCount` no expuesto por JNI del motor: se derivará del texto de `nativeStatus` en C-3 (o se solicitará al motor como mejora).

## Actualización 2026-12-28 — CI en verde (evidencia verificada)

El workflow «Android launcher validation» pasó COMPLETO en `gta4-android-arm64` @ `9b605a3` (run visible en la pestaña Actions): contrato de host del bridge **78/78 PASS**, suite JVM **47 tests OK** (incluida `PersistenceRepositoriesTest` vía Robolectric) y `assembleDebug` arm64-v8a con `libgta4bridge.so` compilado por CMake/NDK 27.2. **El gate de salida de C-1 queda CUMPLIDO.**

Correcciones aplicadas tras la última sesión del agente (un commit y un push por avance, para que nada se pierda):

1. `fix(ci)`: usar el valor de retorno de `fgets` en `host_contract_test.cpp` (CI compila con `-Werror=unused-result`).
2. `fix(build)`: ruta de CMake fuera del repositorio — `file("../../bridge/...")` resolvía contra el directorio del módulo y salía del árbol del proyecto (CXX1400); ahora `file("$rootDir/bridge/CMakeLists.txt")`.
3. `fix(build)`: `PointerInputChange.isPressed` no existe en la API actual de Compose; se usa la propiedad miembro `pressed` en `GamepadOverlay.kt` (lógica idéntica).
4. `fix(bridge)`: `(void)env` en `AbiVersion` de `gta4_bridge_jni.cpp` (`-Wunused-parameter` con `-Werror`).
5. `fix(ci)`: `debug.keystore` está en `.gitignore` por convención local; el runner lo genera con las credenciales exactas que espera el `signingConfig` debug (android / androiddebugkey).
6. `fix(ci)`/`fix(test)`: `repo.maven.apache.org` responde **HTTP 429** a los runners de GitHub Actions y la descarga del runtime nativo de Robolectric fallaba de forma intermitente. Se añadió el espejo oficial de Google de Maven Central: para el grupo `org.robolectric` en los repositorios de Gradle (`settings.gradle.kts`) y para el fetcher propio de Robolectric vía `robolectric.dependency.repo.url` en las tareas de test.

Estado tras estas correcciones: sin cambios funcionales de código — solo compilación/CI. C-1 sigue siendo la última etapa implementada; **C-2 (GameHost) NO IMPLEMENTADO**, igual que las etapas C-3…C-6 y los bloqueadores listados arriba.

---

# Etapa C-2 — GameHost: máquina de estados de sesión + anfitrión del juego

**Fecha:** 28 de diciembre de 2026 · **Rama:** `gta4-android-arm64` · **Base:** `d629754` (C-1 + merge de main). Commits `8602f55`…`36c393c`.

## Implementación

- **`engine/GameSessionController.kt`** (nuevo) — máquina de estados pura (sin tipos Android, superficie como `Any?`): `Idle → Preparing → Ready(bootable) / Blocked → Starting → Active(RUNNING/PAUSED/BACKGROUNDED) → Failed / ShuttingDown → Terminated`. Escritura de switches de arranque ANTES de `start` (la primera lectura del motor ocurre antes del primer frame; `vk_driver` es solo de arranque). Detección honesta de parada: `sample_count=0` SOLO con superficie acoplada y fase RUNNING, umbral 240 sondeos × 500 ms = 120 s (carga de GTA IV puede tardar minutos; configurable). Shutdown que nunca finge éxito: `ENGINE` → `Terminated(cleanExit=false)` con el detalle del bridge.
- **`ui/game/GameHost.kt`** (nuevo) — SurfaceView (attach/detach por `SurfaceHolder`), ON_RESUME/ON_PAUSE → foco/fondo (el motor pulsa START 200 ms al perder foco, android_app.cpp:212-223), sondeo 500 ms, diálogos honestos Blocked/Failed, salida al menú SOLO tras `Terminated`.
- **Wiring**: `AppScreen.GAME`; `LauncherViewModel` posee `Gta4Engine(JniEngineNative())` + controlador, gate REAL `gameBootReady` (map del estado: Ready && bootable); `canBootNative` de «Continuar» pasó de hardcodeado `false` a computado — sin motor empaquetado el botón sigue deshabilitado, ahora por verificación real.

## Pruebas (evidencia)

- **`GameSessionControllerTest`** — 19 pruebas JVM con sustituto tipado de `EngineNative`: compuerta de API ANTES de cargar (loader no invocado con API 25), Ready bootable/no-bootable, re-armado desde Terminated, switches exactos en el padre del save dir (frame_limit/quality/shadows/draw_distance/fog/density + autos a 0, vk_driver solo si el selector lo pide), no-ops honestos (sin motor, desde Idle), fallo IO de switches sin llamar a start, fallo tipado de start, superficie reenviada fiel, foco/fondo, stats reales del bridge, pausa nunca declara parada, umbral solo con superficie, reinicio del contador con frames, shutdown parcial ABI v1, shutdown OK futuro, cierre trivial desde Idle, no-op repetido, cierre desde Failed. **CI: pendiente del run de `36c393c`; en C-1 la suite completa fue verde (47 tests) y estas 19 se añaden al mismo runner.**

## Estado del checklist

- **UI-09 (Navegación y salida): Pendiente → PARCIAL.** Ciclo de vida de sesión real probado en JVM (foco/fondo/superficie/cierre/re-armado); salida/reentrada sin corrupción de saves (gate del plan) queda PENDIENTE DE VALIDACIÓN en dispositivo.
- ENG-02 sigue BLOCKED para ejecución (sin `.so` real) pero el camino C-0…C-4 está implementado y probado en sus términos verificables.

---

# Etapa C-3 (a–e) — conexión pantalla por pantalla (sin tocar el diseño)

## a) Continuar: saves REALES del motor (R12) — commit `97457af`

- **`data/engine/MotorSaveRepository.kt`** (nuevo): lee `<slot>.xcontent` (XCONTENT_DATA 308 bytes BE, rex/system/xam/content_manager.h:44-77) hermano de la carpeta en `<filesDir>/save_gta4` (GTA4_SAVE_DIR). Registro ilegible o sin carpeta NO aparece; tipo ≠ SAVEDATA o nombre ≠ carpeta aparecen CORRUPT (como el motor los marca). Proyección de solo lectura a `SaveSlot` con origen `Motor (xcontent)`, SHA-256 real del registro, campos no inventados (progreso 0, ubicación «—»). «Administrar Datos» sigue solo con ranuras JSON del launcher.
- 7 pruebas JVM (registros construidos byte a byte). **UI-02: Parcial** (listado real R12 implementado; «save real cargado» en juego → dispositivo).

## b) Nueva Partida: inspección real de GTA4_GAME_DIR — commit `35e36f6`

- **`data/engine/GameContentValidator.kt`** (nuevo): hechos observables (carpeta, elementos, `default.xex` presente/tamaño — único marcador documentado, FEASIBILITY:51). NO declara suficiencia (C-5). «Crear Ranura Inicial» arranca solo con contenido Y gate abierto; si no, toast con la cadena exacta de razones. 4 pruebas JVM. **UI-03: Parcial** (validación real; inicio de campaña verificado → C-5 + dispositivo).

## c) Configuración en caliente — commit `b5c230b`

- `applyConfig` con sesión Active reescribe los switches calientes junto al save dir; el motor los re-lee cada 1 s (graphics.cpp:209-267). `vk_driver` nunca en caliente (vk_driver.cpp:12-13). El texto «los ajustes gráficos aún no están conectados al motor» ya no era verdad y se retiró. **UI-04: Parcial** (canal real; aplicación efectiva en el renderer → dispositivo).

## d) Rendimiento: FPS del juego separado — commit `b5c230b`

- PerformanceScreen añade «FPS del Juego (motor)»: ventana real del bridge (p50/p99, muestras, peor frame, texto de `nativeStatus`), mismos componentes del diseño; sin sesión → «sin motor activo». R11 aplicado. **UI-05: Parcial** (telemetría de juego real por bridge; validación en dispositivo pendiente).

## e) Controles: overlay → pad real — commit `a0d6166`

- `GameHostScreen` monta `GamepadOverlay` (C-1) con el preset activo y ajustes persistidos SOLO con sesión Active; canal único `PadState` → `Gta4Engine.setPad` → `gta4b_set_pad` → `nativeSetPad` → `os::touch_pad` (contrato u16/u8/i16 Y-arriba). **UI-06: Parcial** (canal completo implementado y probado en JVM desde C-1; entrada real en el juego → dispositivo).

---

# Etapa C-4 — cierre B4 con verificación de quiescencia (commit `36c393c`)

- **`gta4b_shutdown`**: congelar (`nativeSetBackground(1)`) + desacoplar superficie + sondeos acotados del frame counter NATIVO (primer sondeo reinicia la ventana del motor y se descarta; 4 × 100 ms deben ser cero), sin retener el mutex durante los sondeos.
- Dos desenlaces con evidencia en `last_error`, ambos honestamente `ENGINE` porque los hilos guest persisten (`XamLoaderTerminateTitle` es stub, imports.cpp:466; parchear el motor está fuera de alcance): «cierre congelado y verificado (N sondeos sin frames)» vs «cierre con anomalía real — el motor produjo frames tras congelar». **Nunca OK fingido.**
- El estado del bridge se reinicializa: `start` tras shutdown vuelve a ser posible (re-armado de sesión), probado en host.
- **Evidencia ejecutada localmente:** `bridge/tests/run_host_tests.sh` — `g++ -std=c++17 -Wall -Wextra -Werror`, **82/82 PASS** (`CONTRATO DE HOST: OK`), incluidas las secciones nuevas: quiescencia verificada, cita del stub B4, anomalía diferenciada y reinicio tras shutdown.
- **UI-09** sigue Parcial hasta la prueba de salida/reentrada en dispositivo (UI-09 gate del plan).

## Estado del checklist tras C-2…C-4 (sin motor empaquetado)

| ID | Estado anterior | Ahora | Fundamento |
|---|---|---|---|
| UI-02 | Pendiente | **Parcial** | Saves reales del motor listados (R12) + arranque honesto; «save real cargado» → dispositivo |
| UI-03 | Pendiente | **Parcial** | Validación real de contenido + arranque honesto; inicio verificado → C-5 |
| UI-04 | Pendiente | **Parcial** | Switches calientes escritos en arranque y en vivo; efecto en renderer → dispositivo |
| UI-05 | Pendiente | **Parcial** | FPS del juego por bridge (ventana nativa) separado del launcher; captura → dispositivo |
| UI-06 | Pendiente | **Parcial** | Canal overlay→pad completo; entrada en juego → dispositivo |
| UI-09 | Pendiente | **Parcial** | Ciclo de vida y cierre C-4 probados en JVM/host; salida/reentrada → dispositivo |
| ENG-02 | BLOCKED | **Parcial** | C-0…C-4 implementados con contrato real; «prueba de ejecución» → C-5/C-6 |
| UI-01/07/08/10/11/12/13, VIS-01 | sin cambio | sin cambio | El diseño visual no fue tocado; editor/presets ya estaban (C-1); device gates pendientes |
| ENG-01 | sin cambio | sin cambio | El CI compila launcher+bridge arm64; build D con motor y hash de APK → C-5 |
| ENG-03/ENG-04 | sin cambio | sin cambio | REQUIEREN DISPOSITIVO (Galaxy S20 FE 5G, SM-G781U) — PENDIENTE DE VALIDACIÓN |

## Bloqueadores restantes (inmutados)

1. `libgta4iv.so` arm64 del motor — requiere ISO del usuario + `tools/build-android.sh` (C-5). Sin él: sin arranque real, sin telemetría de juego, sin validación de switches en caliente.
2. Dispositivo de referencia (Galaxy S20 FE 5G / SM-G781U) para UI-02…UI-13, ENG-03/04 y 45/60 FPS.
3. C-3f: backups reales de saves del motor en «Administrar Datos» (hoy el gestor opera solo JSON del launcher — honesto).
