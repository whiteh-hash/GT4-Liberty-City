# Plan Técnico — Bridge tipado y versionado Liberty IV ↔ LibertyDroid

Complementa `INTEGRATION_FEASIBILITY.md`. Rama `gta4-android-arm64` (base: PR #1, `cleanup/liberty-launcher-core`).
Principios de la especificación aplicados: reglas de verdad (§2), contrato por pantalla (§3), bridge tipado y versionado (§9), 60 FPS meta / 45 mínimo sin degradar imagen (§7), diseño visual intacto (referencias A/B de la página 2, ya inspeccionadas).

## 1. Arquitectura objetivo

```
[Compose UI — 9 pantallas, diseño visual intacto]
        │  LauncherViewModel (existente)
        ▼
[Gta4Engine.kt — fachada Kotlin TIPADA, ABI v1, handshake de versión]
        │  JNI RegisterNatives → com.example.engine.Gta4Engine
        ▼
[libgta4bridge.so — C++ propio: validación, versionado, dlsym, hilo de telemetría]
        │  símbolos JNIEXPORT de libgta4iv.so (sin modificar el motor)
        ▼
[libgta4iv.so — LibertyDroid: runtime + rexglue + Vulkan]
        │  switches calientes (re-leídos cada 1 s)      ← SwitchWriter (junto a GTA4_SAVE_DIR)
        │  cvars + env GTA4_* (cadena NAME=value)        ← EngineOptions
        ▼
[SurfaceView de juego] + [GTA4_SAVE_DIR = save_gta4/ del launcher]
```

Comunicación **bidireccional**:
- Kotlin → C++: `start`, opciones, pad, focus, background, shutdown.
- C++ → Kotlin: telemetría estructurada (polling cada 500 ms con ventana móvil de frames), callback de error/crash en hilo dedicado, estado `nativeStatus` on-demand. Sin polling, nada se muestra; sin callback, los errores se pierden: ambos caminos son obligatorios.

## 2. Módulos nuevos (sin tocar el diseño visual)

| Módulo | Ubicación | Contenido |
|---|---|---|
| `engine-bridge` (C++) | `bridge/` + `externalNativeBuild` en Gradle | `gta4_bridge.h/.cpp` (ABI v1), `gta4_bridge_jni.cpp` (`RegisterNatives`), `dlsym` a `libgta4iv.so`; compila en CI sin ISO |
| `Gta4Engine.kt` | `com.example.engine` | fachada tipada, handshake ABI, carga de librería por `selected_game`, callbacks de error |
| `EngineAbi.kt` | `com.example.engine` | `BRIDGE_ABI_VERSION = 1`, códigos de error tipados |
| `EngineOptions.kt` | `com.example.engine` | mapeo `EngineConfig` → claves del motor (tabla §4), serialización `NAME=value` |
| `XContentReader.kt` | `com.example.data.engine` | parser de saves reales (`.xcontent`: nombre UTF-16BE, episodio, fecha; thumbnail) |
| `SwitchWriter.kt` | `com.example.data.engine` | escritura atómica (tmp+rename+fsync) de switches junto a `GTA4_SAVE_DIR` |
| `GameHost.kt` | `com.example.ui.game` | `AndroidView(SurfaceView)`, ciclo de vida, overlay táctil con presets |
| Tests | `app/src/test/java/com/example/engine/` | `BridgeContractTest`, `OptionsMappingTest`, `XContentParserTest` |

## 3. Contrato del bridge — ABI v1 (tipado y versionado)

**Versionado:** `BRIDGE_ABI_VERSION = 1` constante en C++ y Kotlin; el handshake lo verifica antes de cualquier otra llamada; discrepancia = error explícito en UI (nunca silencioso). Se mantienen `EngineConfig.schemaVersion` (v1) y el esquema versionado de presets ya existentes.

**Códigos de error tipados:** `GTA4B_OK`, `GTA4B_ERR_ABI`, `GTA4B_ERR_NOT_LOADED`, `GTA4B_ERR_INVALID`, `GTA4B_ERR_IO`, `GTA4B_ERR_ENGINE`. Toda llamada queda registrada en el audit log existente (`AuditEvent`).

| Función (`extern "C"`) | Firma resumida | Semántica real | Verificación del resultado |
|---|---|---|---|
| `gta4b_abi_version` | `uint32_t (void)` | versión de ABI | igualdad estricta con Kotlin |
| `gta4b_handshake` | `int (HandshakeInfo* out)` | `{abi, engineBuild[32], gameLibLoaded, gameLibName[32]}` | cadena + `nativeStatus()` coherente |
| `gta4b_start` | `int (const char* gameDir, const char* saveDir, const char* optionsKv[], int count)` | `setenv` + hilo guest (`Gta4Main`, stack 64 MB) | `nativeStatus()` describe kernel montado; código 0/err |
| `gta4b_set_option` | `int (const char* key, const char* value)` | aplica por tabla §4: env / switch caliente / cvar | lectura de vuelta del archivo o del cvar + efecto medible |
| `gta4b_get_frame_stats` | `int (FrameStats* out)` | `{fps, avgMs, worstMs, p50, p95, p99, swapCount, timestampMs}` desde `nativeFrameCounter` + swap count | unidades ms; coherencia con contador de sistema |
| `gta4b_set_pad` | `void (uint16_t buttons, uint8_t lt, rt, int16_t lx, ly, rx, ry)` | estado XInput → `os::touch_pad::Set` (`android_app.cpp:189-203`) | eco en logs/estado; acción en juego (dispositivo) |
| `gta4b_set_surface` | `void (jobject surface)` | presentador Vulkan sobre `ANativeWindow` | swapchain creado: stats fluyen + log del renderer |
| `gta4b_set_focus` / `gta4b_set_background` | `void (bool)` | pausa por foco / congelación segura | menú de pausa visible al perder foco; reanudación limpia |
| `gta4b_shutdown` | `int (int reason)` | secuencia C-4 (B4) | salida sin tombstone; reentrada limpia; saves intactos |
| `gta4b_last_error` | `int (char* buf, size_t n)` | último error legible (crash.txt, estado) | superficie de errores en UI |

## 4. Mapeo por opción — contrato por pantalla (§9 de la spec)

| Opción UI (`EngineConfig`) | Clave real del motor | Canal | Verificación exigida |
|---|---|---|---|
| `fpsLimit` 30 | `gta4_frame_limit` | switch `frame_limit` (caliente) | frametime medido ≈ 33,3 ms |
| `fpsLimit` 45 | idem — **requiere B2** (parche `IsSupportedLimit`) | idem | frametime ≈ 22,2 ms; PENDIENTE hasta decidir |
| `fpsLimit` 60 | idem (default del motor en Android es 30: el bridge lo sobreescribe al inicio) | idem | frametime ≈ 16,7 ms |
| `selectedDisplayModeId` | modo panel real | `preferredDisplayModeId` (ya real en launcher) | lectura de `display.mode` tras aplicar |
| Resolución interna | `GTA4_RES` (máx 1280×720) + `GTA4_SURFACE_SCALE` (buffers 0..1) | env en start | log `ApplyRenderResolution` + stats de swapchain |
| `borderlessFullscreen` | insets/cutout | ya real (`WindowInsetsController`, `layoutInDisplayCutoutMode`) + coordinación de insets al juego | captura + prueba salida/reentrada (UI-11) |
| `vulkanBackend` auto/stock/turnip | `vk_driver` (`system` / `turnip` / custom) | switch + `gpu_probe` | diagnóstico exportado con GPU/driver detectados |
| `renderQuality` Baja/Media/Alta/Ultra | `gta4_resolution_quality` (string: `rendimiento`/`equilibrada`/`alta`/`nativa`) | switch `quality` (caliente) | stats de escalena + captura comparativa |
| `shadows` | `shadows`, `shadow_cascades`, `shadow_size`, `shadow_range` | switches (caliente) | cambio medible de frametime/captura |
| `drawDistance` | `draw_distance`, `fog` | switches (caliente) | idem |
| `visualEffects` | `density` (población) + `reuse_lighting` + reflejos (`GTA4_LAUNCHER_CVARS`) | switches + env | idem |
| `textures` | **sin clave hoy** (no existe como cvar) | — | deshabilitada honesta hasta B6 |
| Automáticos de degradación | `draw_distance_auto`, `thermal_ceiling`, `fps_guard` | switches | **0 por defecto** (§7); activación solo con consentimiento |
| Idioma | `GTA4_LANGUAGE` (1/3/4/5/6) | env | texto en juego (dispositivo) |
| Controles: opacidad/tamaño | overlay del launcher (ya persistido, coordenadas normalizadas) | local | posición→pad→acción real en juego |
| Vibración | `Vibrator` del overlay (el `GTA4_TOUCH_HAPTIC` del motor solo aplica a su pad propio, silenciado) | local | prueba háptica |
| Presets táctiles | coordenadas normalizadas → posiciones overlay → `nativeSetPad` | local + pad | Anexo D, pasos 1-8 completos |

## 5. Etapas y gates (alineadas con §11 de la spec)

| Etapa | Trabajo | Gate de salida |
|---|---|---|
| **C-0** (esta entrega) | Rama, prueba de viabilidad, plan, reporte actualizado | Documentos en rama; `main` intacto; PR #1 sin fusionar |
| **C-1** | `libgta4bridge.so` + `Gta4Engine.kt` + `EngineOptions`/`SwitchWriter`/`XContentReader` + ABI v1 | CI verde (build + tests de contrato); ABI congelada; sin motor real todavía |
| **C-2** | `GameHost` (SurfaceView + ciclo de vida + carga por `selected_game` + `crash.txt` surfaced) | Pruebas de máquina de estados con fake engine; runtime real PENDIENTE DE VALIDACIÓN (motor arm64, sin emulación local) |
| **C-3** | Conexión real pantalla por pantalla (orden del usuario): Continuar (saves xcontent reales), Nueva Partida (validación ISO: Title/Media ID), Configuración (tabla §4), Rendimiento (FPS del juego separado del del launcher), Controles (overlay→pad + Anexo D), Administrar Datos (backups reales del motor) | Checklist UI-02..UI-07 con evidencia; lo que exija dispositivo queda PENDIENTE DE VALIDACIÓN explícito |
| **C-4** | Cierre limpio + recuperación de errores (B4): secuencia shutdown, watchdog, reintento, superficie de errores | Salida/reentrada sin corrupción de saves (UI-09); sin tombstone |
| **C-5** | Build D: ensamblado con motor real (requiere `.so` del usuario), hash APK, instalación | Log limpio + hash (ENG-01) — PENDIENTE sin ISO |
| **C-6** | E Estabilidad + F Rendimiento: 60 min × 3, p50/p95/p99, termales, stock vs Turnip | ENG-03/ENG-04 — REQUIERE DISPOSITIVO (PENDIENTE) |

## 6. Decisiones que necesito del usuario antes de C-1

1. **45 FPS**: ¿parcheo `IsSupportedLimit` del motor (parche mínimo documentado, con prueba en dispositivo posterior) o limito la UI a 30/40/60 marcando 45 como «No disponible» hasta el parche?
2. **Táctil**: ¿confirma el overlay del launcher como Etapa 1 (entrada real inmediata, presets y diseño intactos, pad del motor silenciado con `GTA4_TOUCH=2`) y dejo el sistema rico del motor (`rexglue_glue/eflc/input`) como ampliación opcional C-3.5?
3. **minSdk 29**: ¿autorizado?
4. **Materiales**: ¿podrá aportar `libgta4iv.so` compilado (o la ISO para generarlo) y el Galaxy S20 FE para validación? Sin ellos, C-5/C-6 quedan PENDIENTES DE VALIDACIÓN y se dice expresamente en cada entrega.

## 7. Riesgos y mitigaciones

| Riesgo | Impacto | Mitigación |
|---|---|---|
| El limitador con 45 puede requerir ajuste fino de pacing | FPS inestable a 45 | Medición con `gta4b_get_frame_stats` + `frame_limit` en caliente; fallback 40 documentado |
| Doble capa táctil (pad del motor + overlay del launcher) | Botones duplicados | `GTA4_TOUCH=2` (nunca) al arrancar: el overlay del launcher es la única capa visible |
| APK grande con ambos motores + Turnip | Instalación/peso | Empaquetar solo GTA IV en C-5 (EFLC diferido); Play Asset Delivery si hiciera falta |
| Sin dispositivo, nada de runtime es certificable | Sobredeclaración | Vocabulario del reporte (`BLOCKED` / PENDIENTE DE VALIDACIÓN) aplicado sin excepción |
| Cambio de ABI del motor upstream | Bridge roto | Handshake + CI que compila el bridge contra cabeceras fijadas por commit; `nativeStatus` como sonda |
| Falta de red para `fetch-deps.sh` en builds futuros | Build del motor bloqueado | Documentar prerequisitos; el bridge y el launcher compilan sin ellas en CI |
