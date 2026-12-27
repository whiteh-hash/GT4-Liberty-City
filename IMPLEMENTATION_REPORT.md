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
