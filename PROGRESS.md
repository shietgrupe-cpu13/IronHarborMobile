# IronHarborMobile — Project Progress

Last updated: 2026-12-07 (Asia/Manila)
Repository: https://github.com/shietgrupe-cpu13/IronHarborMobile
Visibility: Public (no private counterpart identified in the connected repository list)
Active handoff branch: `feature/b94-session-diagnostics`
Related upstream: Vera20k; verify exact upstream repository, branch and commit before comparison.

## Objective
Maintain a stable, low-end-friendly Android Red Alert 2 / Yuri's Revenge port with mod compatibility, reliable launcher/profile handling, touch controls, rendering/audio fidelity and multiplayer regression coverage. Preserve known-good builds as baselines.

## Latest known work
- B94 session diagnostics, startup stage timings, regression tests and CI preflight parallelization were reported committed on this branch. Reported commit prefix: `bde4d3ef90836407629786e`; refresh full SHA and current branch head.
- Runs `47752851822` and `47757071918` were discussed as the initial and focused follow-up CI runs. Their final results and artifact publication state must be checked directly in Actions.
- Device diagnostics for build B94 / versionCode 301 / source SHA `157476c126f031ef8b2bdf6e4c0898a31c4aff3e` recorded successful preflight, mod initialization, Vulkan GPU initialization, renderer pipelines, asset/archive mounting, rules/startup sources, map catalog (885 maps, 9 modes), audio initialization and engine-ready.
- That session ran approximately 165.6 seconds and ended with native exit status 0. It proves engine runtime activity, not a completed skirmish, visual correctness or measured FPS.
- Captured device: Xiaomi 2412DPC0AG (rodin), Android 16/API 36, arm64-v8a. Selected mod: `ra20xx_v1-0-8-rar-1`, Ares enabled. No performance CSV was available for that session.
- User's latest UI direction: redesign the launcher with a Red Alert visual direction while preserving existing functionality. This is a new task; do not describe it as implemented until code and screenshots/tests verify it.

## Current session — launcher redesign / storage / engine stability (2026-12-07)
- Task under work: `TotalAnnihilationAndroid — Launcher Redesign, Storage Handling and Engine Stability` (fork `shietgrupe-cpu13/TotalAnnihilationAndroid`, upstream `open-annihilation/open-annihilation`, launcher reference `blackorange-sketch/RA3-Native`).
- Branch state: detached HEAD at `878a55866ee4d2ba747c213f157c791f2d789c2a` (worktree `.../801c4a/glowing-rocket`), started from the `feature/b95-upstream-perf-redesign` line; working tree clean before the focused launcher-stability change set.
- Change set applied in this session (commit pending): `LauncherActivity.kt` no longer loads `libvera20k_android.so` eagerly from the `LauncherActivity` companion `init`; acquisition moved into `ensureNativeEngineLibrary()` (idempotent, `@Volatile`, Robolectric-skipped) and is invoked before every native JNI bridge call site that the launcher shell reaches (home renderer read, settings renderer read/write, maps directory read, diagnostics renderer read, diagnostics share, asset/mod discovery Ares read, mod selection handoff, persisted-mod map sync, map import, game folder import preflight). The safe-mode renderer write now also runs only after the launch gate admits a real launch, and the library is acquired before the gate in `launchGame`.
- Architectural effect: merely opening/rotating/resuming the launcher no longer acquires the native engine library; the SDL3/winit game loop still only starts through the PLAY handoff into `:game` (`VeraActivity`), which keeps native crash isolation away from launcher UI state.
- Not yet done in this session: full minimal-interface (three-button) launcher UI rewrite, per the separate user-requested redesign task; existing rich pages, tests and screenshots were preserved on purpose.
- Local validation status: `./android/gradlew -p android :app:compileDebugKotlin --offline` fails locally because the only JDK installed is Temurin 25, which the pinned Kotlin Gradle plugin cannot parse (`IllegalArgumentException: 25.0.5` in `JavaVersion.parse`). CI installs JDK 17 for the ARM64 APK workflow. Local compile verification is therefore outstanding; the change set is intentionally minimal and syntax-conservative, and CI is the authoritative compile gate.

## Current known concerns
- User reports FPS drops in newer builds compared with older builds.
- User reports missing mod cameos in a newer build; exact build, mod package and content set must be identified before root-cause analysis.
- B70 is a historical known-good comparison point, not proof that every feature works in the current environment. Preserve B70 and other known-good APKs.
- Earlier device diagnostics had a missing `joyeuse` theme/system-color JSON value warning. Verify whether it remains relevant to the current launcher before changing it.
- Historical LAN out-of-sync and mod compatibility issues remain unverified unless retested on a fixed scenario.

## Required workflow
1. Read this repository's `AGENTS.md` and any referenced active regression/master checklist.
2. Verify branch, full HEAD SHA, working tree, open PRs and latest Actions before changing code.
3. Preserve launcher behavior: game selection, mod/profile management, quick launch, resolution presets/custom resolution, touch/floating HUD, diagnostics and existing settings.
4. For performance or cameo regressions, record exact build/SHA, device, Android version, game data/mod version, map, settings and reproduction.
5. Compare B70/current candidate under matched conditions. Do not infer FPS from logs without performance measurements.
6. Keep all game data, proprietary assets, private diagnostics and secrets out of this public repository.

## NEXT SESSION
- Primary task: verify current B94 branch/CI/artifact, then scope the Red Alert-style launcher redesign against a feature-preservation checklist.
- Branch: `feature/b94-session-diagnostics`; reported commit prefix `bde4d3e`; refresh full SHA.
- Highest verified gate: B94 device session reached engine-ready and clean exit after ~165.6 seconds. Full skirmish, visual correctness and benchmarked performance are not proven.
- Evidence: Actions runs https://github.com/shietgrupe-cpu13/IronHarborMobile/actions/runs/47752851822 and https://github.com/shietgrupe-cpu13/IronHarborMobile/actions/runs/47757071918; diagnostics archive https://drive.google.com/file/d/1lM-TIOaayqn6OwFSgA9wtTWC-V51URIi/view
- First test: inspect current launcher code and enumerate all existing interactions before UI changes; validate build and regression tests.
- Approval boundary: no public release; do not delete known-good artifacts/logs or trigger expensive builds without approval.
