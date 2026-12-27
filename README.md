<div align="center">

<img src="docs/assets/liberty-iv-wordmark.svg" alt="Liberty IV — Android port project" width="760"/>

### An independent Android porting project for Grand Theft Auto IV

![Android](docs/assets/android-platform.svg) ![ARM64](docs/assets/arm64-architecture.svg) ![Vulkan](docs/assets/vulkan-graphics.svg) ![Development status](docs/assets/project-status.svg)

</div>

<p align="center"><em>Project identity and visual references are maintained as repository assets; the README does not depend on third-party image hosts.</em></p>

<p align="center"><em>Bringing Liberty City to Android through a native ARM64 porting effort.</em></p>

---

## About

**Liberty IV** is an independent, unofficial Android launcher and porting project focused on running *Grand Theft Auto IV* on ARM64 Android devices.

The project combines an Android launcher with the native game-porting work required to run the engine on supported mobile hardware. The long-term goal is a reliable, configurable experience that scales across different Android performance tiers without compromising the integrity of the original game.

This repository is a work in progress. Documentation, interface work, and integration milestones must not be mistaken for a completed or device-validated port.

## Visual reference assets

The original project UI references are preserved in the repository's technical specification. Open the PDF and inspect **page 2** for both visual references: the main launcher screen (Reference A) and the interior menu screens (Reference B).

<p align="center">
  <a href="docs/Especificacion_Tecnica_GTA_IV_Android_Adreno_Samsung_v3_73963768.pdf"><strong>Open the Liberty IV technical specification (PDF)</strong></a>
</p>

These are design references, not proof of a running game build or real performance measurements. The PDF is stored in this repository; no third-party image host is required.

## Project status

| Area | Current status |
|---|---|
| Android launcher | Under development |
| Native engine integration | In progress |
| ARM64 build and JNI bridge | Under development / verification required |
| Vulkan renderer on Android devices | Hardware validation pending |
| Touch controls and editor | Integration and in-game validation pending |
| Save-game integration | Validation pending |
| Performance profiles | Planned; requires device testing |
| End-to-end gameplay | Not yet certified |

Only features verified against the actual engine and a real device should be marked complete. A successful compile, mock, stub, or contract test is not proof of working gameplay.

## Engineering documentation

The native integration work is documented in the repository and kept up to date per delivery:

- [`INTEGRATION_FEASIBILITY.md`](INTEGRATION_FEASIBILITY.md) — feasibility study for embedding the LibertyDroid engine inside the Liberty IV APK (verdict: viable with conditions, verified against real code).
- [`INTEGRATION_PLAN.md`](INTEGRATION_PLAN.md) — typed, versioned bridge design (ABI v1), per-option mapping table and stage gates C-0…C-6.
- [`IMPLEMENTATION_REPORT.md`](IMPLEMENTATION_REPORT.md) — honest per-delivery status, evidence and remaining blockers.
- `.github/workflows/android-ci.yml` — CI that runs the bridge host contract tests (78 checks), the JVM unit suite and assembles the arm64-v8a debug APK on every push.

## Technical direction

- **Target platform:** Android on ARM64.
- **Native engine:** LibertyDroid-based porting work.
- **Graphics direction:** Vulkan, subject to GPU and driver compatibility.
- **Android application:** Kotlin and Jetpack Compose.
- **Native boundary:** JNI with a versioned, testable bridge between the Android application and native runtime.
- **Device strategy:** validate on a reference device first, then expand compatibility through measured hardware profiles.

### Performance and scalability

The Samsung Galaxy S20 FE 5G (Snapdragon 865 / Adreno 650) is the current reference device for physical testing.

The performance target is 60 FPS, with 45 FPS sustained as the minimum acceptance target on that reference device. These are engineering goals, not claims of achieved performance or universal compatibility.

Lower-tier devices will require measured, quality-conscious profiles for memory use, world streaming, draw distance, and workload scheduling. Higher-tier devices must also be tested individually; a stronger specification alone does not certify stability.

## Development principles

1. **Evidence over assumptions.** Report what builds, what runs, and what has been tested separately.
2. **Preserve the original game experience.** Do not remove campaign content or arbitrarily reduce visual quality as a shortcut.
3. **Stream resources intelligently.** Load what is needed, anticipate nearby content, and release resources that are no longer needed.
4. **Keep the native engine honest.** UI toggles must affect real engine behavior or remain unavailable.
5. **Measure on hardware.** Track frame times, stutters, memory, thermal behavior, crashes, and long-session stability.
6. **Keep experimental work isolated.** Baseline engine behavior must remain available for controlled comparisons.

## Repository layout

The repository is organized around the Android application, native integration work, technical documentation, and validation assets. Visual reference artwork is stored under `docs/assets/` so the project presentation does not rely on external image hosts.

## Requirements and game data

This project does **not** include, host, or distribute the original game executable, ISO images, proprietary game assets, or copyrighted data files.

A legitimate copy of the game and any required user-provided files must be supplied and prepared by the user in accordance with applicable law and the game's terms. Never commit game images, extracted proprietary assets, credentials, signing keys, or private configuration files to this repository.

Build prerequisites and exact setup steps will be documented once the integration pipeline is stable and reproducible.

## Contributing

Contributions should be focused, reviewable, and backed by evidence. Before proposing a change:

- identify the affected branch and current commit;
- describe the intended behavior and the engine API it relies on;
- include build or test output;
- distinguish mocked tests from native-engine and on-device tests;
- avoid reporting a feature as implemented until its real behavior has been verified.

Do not merge experimental integration work into the default branch without review.

## Legal notice and attribution

*Grand Theft Auto IV*, its characters, artwork, trademarks, and related intellectual property are owned by **Rockstar Games / Take-Two Interactive** and their respective rights holders. Any franchise-related visual references remain the property of their respective copyright holders.

**Liberty IV is an unofficial, independent community project. It is not affiliated with, endorsed by, sponsored by, or connected to Rockstar Games or Take-Two Interactive.** This repository does not claim ownership of the Grand Theft Auto franchise and does not distribute the original game.

---

<div align="center">

**Liberty IV · Android ARM64 porting project**

*Built carefully. Tested honestly.*

</div>
