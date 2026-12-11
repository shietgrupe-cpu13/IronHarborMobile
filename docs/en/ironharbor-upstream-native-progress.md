# IronHarborMobile — Upstream-Native Android Progress (`feature/android-upstream-native`)

## 1. Branch & Baseline

- **Branch:** `feature/android-upstream-native` (remote: `vera20k-fork` / `shietgrupe-cpu13/IronHarborMobile`)
- **Upstream Base SHA (`origin/main`):** `9cab16e2a889bd313387c27e29c2aa1d38609d08` (`Let mods change single texts with strings.ini (#5843)`)
- **CI Frozen Upstream Merge SHA:** `5860d29cd833d1d1b4bf14b2745b690c27944bbd` (merged by CI `Resolve and freeze Android source` during run `47967273428`)
- **Android Packaging Identity:**
  - `applicationId`: `org.ironharbor.mobile`
  - `versionName`: `0.4.8`
  - `versionCode`: `303`
  - Build label: `B96-UPSTREAM-NATIVE`
  - Architecture: Single-process `VeraActivity` (no separate IronHarbor launcher UI / Fleet Command Hub; app opens directly into native VERA20K).

## 2. Commit History on `feature/android-upstream-native`

| Order | Commit SHA | Summary |
| --- | --- | --- |
| 1 | `ec4cbce50` | Phase 1: Single-process `VeraActivity` packaging (`org.ironharbor.mobile`, `versionCode = 303`, `B96-UPSTREAM-NATIVE`), two-root storage & JNI (`IronHarborBridge.kt`, `ironharbor_jni.rs`, `SharedDataStorage.kt`, `LauncherDataRootPointer.kt`), Rust storage/catalog/compat (`android_launcher_settings.rs`, `options_profile.rs`, `mods.rs` ENOSYS fallback, `config.rs`, `ini_roots.rs`, `case_insensitive_path.rs`, `client_install.rs`) |
| 2 | `91e7ffa68` | Phase 2: IronHarbor swipe gestures & HUD queue (`src/app/input/{touch.rs,android_hud.rs,dispatch.rs,mod.rs,android_stylus.rs}`, `src/app/handler.rs`, `android/lib_main/src/touch_hud.rs`) and editable floating HUD (`GameHud.kt`, `VeraActivity.kt`, `IronHarborHudFactory.kt`, `TouchHudOverlay.kt` with manual `KB` button, `TouchHudLayout.kt`, `TouchHudLayoutEditor.kt`, `TouchHudSettings.kt`, `TouchHudKeyLatch.kt`, unit tests) |
| 3 | `7407e2de3` | Phase 3: `src/util/ironharbor_settings.rs`, `LauncherButton::IronHarborSettings` under `Experimental` and in-game `GameControls`, decoupled hooks in `VeraActivity.kt`, unified `IronHarborSettingsDialog.kt` (9 sections), `RendererCrashGuard.kt`, `ResolutionSettings.kt`, `ImmersiveFullscreenSettings.kt`, `PerformanceCsvSettings.kt` |
| 4 | `aad669b37` | Phase 4–5: `AndroidStartupTimer` & `RendererParts::new` OpenGL ES fallback (`src/app/initialize.rs`, `android/lib_main/src/lib.rs`), `SurfaceTouchTransform.kt` & unit tests, `VeraActivity.kt` reduced-resolution touch transform + `reapplySurfaceResolutionScaling()`, `StartupDiagnostics.java`, `SessionDiagnostics.java` (`"game"` role + genuine crash tracking), `DiagnosticLogArchive.java` (`createZip` / `createZipAndSave`, `manifest.json`, rotated `ra2.log*`, secret redaction, retail asset exclusions), `CrashRecoveryDialog.kt`, `IronHarborApplication.java`, and ported Android unit test suites |
| 5 | `3f8c9aa4c` | Phase 6: CI workflow `.github/workflows/sync-upstream-android.yml`, `.github/scripts/gradle-with-network-retry.sh`, `ci/android-regression-filters.json`, `tools/android_ci_matrix.py`, `tools/android_native_fingerprint.py`, and `IronHarborBridge_*` / `VeraActivity_*` JNI export verification |
| 6 | `bd1c213c8` | CI Fix #1: Rust/Kotlin compile fixes (`shell.rs`, `handler.rs`, `IronHarborBridge.kt`, `IronHarborSettingsDialog.kt`) |
| 7 | `6c117851b` | CI Fix #2: `@JvmField` on `VeraActivity` companion hooks and `perf = ["vera20k/perf"]` feature in `android/lib_main/Cargo.toml` |
| 8 | `74b257539` | CI Fix #3: Public `SurfaceTouchTransform` / `TargetSurfaceSize`, `vera20k::app::input::android_hud` path in `touch_hud.rs`, `pub GameConfig::parse_from`, updated regression filter count (`69`) |
| 9 | `fe8f4d2c0` | CI Fix #4: Robolectric `IronHarborApplication.java` init guard, `manifest.json` UTC second precision & `DiagnosticLogArchiveTest.java` rotated log test, `pub mod input;` in `src/app/mod.rs`, `should_profile_simulation_frame` in `src/app/diagnostics/state.rs`, regression tests in `options_profile.rs` and `mods.rs` |

## 3. Implemented Architecture

1. **Direct Upstream-Native Entry (No Separate Launcher UI):**
   - `VeraActivity` is the sole launcher and game activity in a single Android process (`org.ironharbor.mobile`), removing the separate Fleet Command Hub UI while preserving IronHarbor's Android capabilities.
2. **Preserved IronHarbor Touch Gestures & Editable Floating HUD:**
   - Single-finger quick swipe-pan (`<250ms`), hold-then-drag selection box (`>=250ms`), stationary 2-finger tap right-click (`<=300ms`), and pinch-zoom.
   - `IronHarborHudFactory` / `TouchHudOverlay` replaces upstream `TouchHud` (`usesEngineTouchHud() = false`) with live layout editing, real-time key bindings, and a manual floating `KB` keyboard button.
3. **Single Upstream-Aligned Settings Entry:**
   - All upstream `Category::Experimental` and `Extensions` controls remain intact.
   - One entry (`IronHarbor Settings`) under `Experimental` and in-game `Game Controls` opens the unified `IronHarborSettingsDialog` (9 sections: storage/game root, renderer & crash guard, resolution & immersive fullscreen, floating HUD & editor, performance CSV, diagnostics, etc.).
4. **Two Independent Storage Roots (Zero Base-Game Copy):**
   - `SharedDataRoot` (`Documents/RA2Harbor/`) holds logs, diagnostics ZIPs, mods, maps, saves, profiles, and settings.
   - `GameRoot` reads the user-selected RA2/YR installation folder directly in place with zero copy/import wizard.
   - `mods.rs` handles Android `ENOSYS` file-lock errors gracefully.
5. **Renderer Safety & Fixed Reduced-Resolution Touch Alignment:**
   - `RendererCrashGuard` + `RendererParts::new` in-process OpenGL ES fallback + `RENDERER_SELECTION` telemetry record requested, initialized, and active renderer without silent misreporting.
   - `SurfaceTouchTransform` maps touch coordinates cleanly between window space and scaled fixed-resolution surfaces in `VeraActivity`.
6. **Unified Diagnostics ZIP & Next-Launch Crash Recovery:**
   - Save Full Diagnostics ZIP (`Documents/RA2Harbor/Diagnostics/`) and Share Full Diagnostics ZIP share one collector (`manifest.json`, rotated `ra2.log*`, secret redaction, perf CSV, retail asset exclusions).
   - Genuine native/JVM crash detection triggers `CrashRecoveryDialog` on next launch even if `GameRoot` SAF permission is unavailable or revoked.

## 4. CI Verification & APK Artifacts

- **Green CI Run:** [`47967273428`](https://github.com/shietgrupe-cpu13/IronHarborMobile/actions/runs/47967273428) (`sync-upstream-android.yml`, `build_type=debug`, source SHA `fe8f4d2c0ed04d50bd34e39c9e081a45fed95ac3`)
- **Job Outcomes:** 38/38 active jobs passed (with `Audit prior regression results and all filters` skipped as expected on `workflow_dispatch`):
  - `Resolve and freeze Android source` — Passed
  - `Android launcher tests` (Kotlin compile + Robolectric/JVM unit tests) — Passed
  - `ARM64 native (game)` & `ARM64 native (mappic)` (shipping ARM64 builds, JNI export checks, alignment & SHA256 verification) — Passed
  - All 6 `Native compile preflight` jobs (`host-standard`, `host-perf`, `arm64-mappic`, `arm64-game-standard`, `arm64-game-perf`) — Passed
  - All 27 `Regression` test groups — Passed
  - `Package, verify, and publish Android APK` — Passed
- **Verified APK Artifact:**
  - Artifact name: `IronHarborMobile B96-UPSTREAM-NATIVE.debug.apk`
  - Metadata artifact: `IronHarborMobile-build-metadata-fe8f4d2c0ed04d50bd34e39c9e081a45fed95ac3-1`
  - `build-manifest.txt`: `source_sha=fe8f4d2c0ed04d50bd34e39c9e081a45fed95ac3`, `upstream_sha=5860d29cd833d1d1b4bf14b2745b690c27944bbd`, `build_type=debug`, `version_name=0.4.8`, `version_code=303`
  - `SHA256SUMS.txt`: `904e197dcd5dedc0464843875bc8f0e1be88536e7551b777e2703cc234f6232a  dist/IronHarborMobile B96-UPSTREAM-NATIVE.debug.apk`

## 5. Verification Scope & Remaining Physical-Device Checks

- **Verified in CI & Unit Tests:**
  - Rust workspace & Android crate compilation (host & `aarch64-linux-android` standard/perf/mappic), all 27 Rust regression test groups, Android Kotlin/Java compilation, Robolectric JVM unit tests (`SurfaceTouchTransformTest`, `DiagnosticLogArchiveTest`, HUD/layout/settings tests), JNI export verification (`IronHarborBridge_*` and `VeraActivity_*`), and signed/aligned ARM64 APK packaging.
- **Pending Physical-Device Validation (not runnable in headless CI / no local `adb` device attached):**
  - End-to-end install & launch on target hardware: **Infinix X6871 (Mali MT6895)**, **Xiaomi 2412DPC0AG**, and additional Adreno devices.
  - On-device Vulkan initialization vs. `RendererCrashGuard` in-process OpenGL ES fallback and shader compilation stability.
  - Live touch-gesture feel, `SurfaceTouchTransform` accuracy at reduced resolution presets, `TouchHudOverlay` layout editor persistence, and `KB` IME toggle.
  - Live SAF `GameRoot` selection, `Documents/RA2Harbor/` persistence, in-game `Experimental -> IronHarbor Settings` dialog interaction, and `CrashRecoveryDialog` next-launch recovery flow.

---

## 6. B97 Corrective Engineering Update (`B97-UPSTREAM-NATIVE`, `versionCode = 304`)

### Root Causes Diagnosed & Fixed

1. **Storage & Startup Lifecycle (`863f74628`):**
   - **Native app-private fallback:** `VeraActivity.ironHarborStartupHook` only published `LauncherDataRootPointer` when `RendererCrashGuard` or `IronHarborSettingsDialog` ran, and `IronHarborBridge.sharedDataRoot` wrote `context.filesDir` into `launcher-data-root.txt` if `MANAGE_EXTERNAL_STORAGE` wasn't yet granted. Fixed by unconditionally resolving `sharedDataRoot(activity)` and syncing `PerformanceCsvSettings` in `ironHarborStartupHook` (and refreshing in `ironHarborResumeHook`), calling `LauncherDataRootPointer.clear` when shared storage is unavailable, and rejecting `canonical == internal_dir` in `android_user_data_root`.
   - **Vanilla stale Mental Omega INI profile:** Global `[ini] profile = "mo"` in `Config/config.toml` leaked into Vanilla (`mods.active == None`) and failed looking for `rulesmo.ini`/`artmo.ini`/`aimo.ini`. Added `sanitize_vanilla_ini` in `src/app/mods.rs` (plus `nativeSetGameRoot` reset when `rulesmo.ini` is absent) and regression test `vanilla_ignores_stale_mo_profile_without_rulesmo`.
   - **False `"ready"` startup reporting:** `src/app/initialize.rs` unconditionally logged `engine_initialization|ok|...|ready` and `rules_and_map_catalog_loading|ok` even on error screens. Fixed to gate `ok` on `main_menu_shell_error.is_none() && shell_rules.rules().is_some()` and surface failed stages in `StartupStageDigest.formatSummary()`.

2. **Experimental -> IronHarbor Settings & 7-Section Dashboard (`1ff56ab9a`, `2e40c9c16`, `7b73a9985`, `9df663e31`):**
   - **Button overlap:** `IronHarborSettings` shared `RectPx::new(right, top + 105, 140, 24)` with `CheckForUpdates` in `launcher_pages.rs`. Extracted `experimental_controls` tracking `occupied_bottom` and placed `IronHarborSettings` on its own dedicated row at `RectPx::new(x, occupied_bottom + 16, 180, 24)`.
   - **Multi-resolution & activation regression tests:** Added `experimental_page_has_non_overlapping_ironharbor_settings_across_resolutions` and `experimental_ironharbor_settings_button_activates_and_opens_settings` in `src/ui/main_menu_dialogs/options/shell.rs` (added to `ci/android-regression-filters.json`, 70 filters total).
   - **7-Section Dashboard & Broken Controls:** Reorganized `IronHarborSettingsDialog.kt` into the 7 required sections (*Touch Gestures*, *Floating HUD Editor*, *Keyboard and Key Bindings*, *Android Graphics*, *Content Management*, *Diagnostics*, *About and Build Information*), added a live key-binding picker (`key_<id>` in `TouchHudSettings.PREFS`), fixed stale `val` renderer/INI spinners, and wired `ImmersiveFullscreenSettings` to `VeraActivity.immersiveFullscreenProvider` + `applyImmersiveMode()`.

3. **Gameplay-Only HUD Visibility, Unified Touch Transform & Diagnostics Cleanup (`0ce9f34db`, `e2ddefad0`, `9df663e31`):**
   - **Gameplay-only HUD:** Exposed `nativeExternalHudVisible()` backed by `android_hud::gestures` (`GameScreen::InGame && !in_game_menu.is_open()`), started `TouchHudOverlay` `View.GONE`, and fixed `HUD_ENABLED` toggling + `"kb"` position persistence (`TouchHudSettings.HUD_KB`). Updated `VeraActivity.toggleManualKeyboard()` to use `WindowInsets.Type.ime()` on API 30+.
   - **Authoritative `SurfaceTouchTransform`:** Used `surfaceView.getLocationInWindow` in `onTouchEvent`, routed hardware mouse and `StylusInput` through `SurfaceTouchTransform.mapCoordinateX/Y`, scaled `displayInsetLeft()`/`displayInsetTop()` for scaled surfaces, and delegated `ResolutionSettings.resolveTargetSize` to `SurfaceTouchTransform`.
   - **Single-ZIP Diagnostics:** Removed `SharedLogMirror` (`Documents/IronHarborLogs/`) calls from `SessionDiagnostics.java`, removed `Downloads/IronHarborMobile-startup-diagnostics.txt` writing / `shareLatest()` / duplicate `UncaughtExceptionHandler` from `StartupDiagnostics.java`, added `ClipData` + cache pruning (keep 5) in `DiagnosticLogArchive.java`, and unified `CrashRecoveryDialog` on `IronHarborSettingsDialog` helpers.

### B97 Commits & Verified CI / Nightly Release

- **B97 Commits on `feature/android-upstream-native`:** `3b912165c` (rolling `nightly` CI step), `863f74628`, `1ff56ab9a`, `0ce9f34db`, `e2ddefad0`, `2e40c9c16`, `7b73a9985`, `9df663e31`
- **Green CI Run:** [`47994028801`](https://github.com/shietgrupe-cpu13/IronHarborMobile/actions/runs/47994028801) — 38/38 active jobs passed (70 audited Rust regression filter suites, Kotlin/Robolectric JVM tests, `ARM64 native (game)` + `ARM64 native (mappic)`, and `Package, verify, and publish Android APK`).
- **Rolling `nightly` Pre-Release:** https://github.com/shietgrupe-cpu13/IronHarborMobile/releases/tag/nightly (`IronHarbor Nightly (B97-UPSTREAM-NATIVE debug)`, `versionName = 0.4.8`, `versionCode = 304`)
- **Verified APK Artifact:** `IronHarborMobile.B97-UPSTREAM-NATIVE.debug.apk` (`source_sha=9df663e31b9af98de3c0d2a8d860fcdcea58d484`, `upstream_sha=3d756c67358520691750e0e6cce64c70fbe740c0`)
- **SHA256:** `63d8dfffe396c76eca1b1792e34d2f70c0274dcc7db0a794e7d5aed1cc8ac72c`

---

## 7. B98 Native Mod Map Catalog, Perf CSV, Cameo & Music Update (`B98-UPSTREAM-NATIVE`, `versionCode = 305`)

### Root Causes Diagnosed & Fixed

1. **Native Mod Map & Game-Mode Catalog Compatibility (`6cda5972f`, `5198c1a6f`, `921a4563c`, `9e0dad171`):**
   - **Cross-catalog filtering (`src/skirmish_modes.rs` & `src/map/scenario_sources.rs`):** When `Resources/ClientDefinitions.ini` was present, `skirmish_modes_from_selected_ini` filtered native `MPModesMD.ini` rows (`standard`, `meatgrind`, etc.) against CnCNet `MPMaps.ini` `[GameModes]` launcher category names (e.g. `Default`, `RA2XX`, `RedResurrection`), emptying `modes` with `EmptyRoster` and cascading to `maps=0 modes=0` while `scenario_sources.rs` skipped `list_available_maps` fallback. Decoupled native `MPModes` retention when a client catalog uses non-native category labels, removed the `skirmish_modes_from_assets?` prerequisite and mode cross-filter in `scenario_sources.rs`, preserved each map's `[Basic] GameMode=`, and kept `client.maps` isolated from vanilla/imported maps.
   - **Launch-time mode guard (`src/app/mod_additions.rs`):** `MapAdditions::client_mode` previously aborted Skirmish launch when a client catalog used launcher category names instead of native `mode.map_filter`. Updated it to skip client map-code injection (`Ok(None)`) when the client catalog uses non-native mode labels while still enforcing per-map mode support when native filters are used.
   - **Strict `ClientInstall` filtering & diagnostics (`src/assets/client_install.rs`):** Added compatibility fallback for `[GameModes]` carrying launcher metadata (`Credits`, `UnitCount`, `Bases`, `DisallowedPlayerSides`, `ForcedOptions`), `.yrm`/`.mpr` fallback extension probing, and structured `log::info!` catalog acceptance/rejection counts.

2. **Opt-In Performance CSV Recording (`fb5588a3a`):**
   - **Compiled out of standard builds:** `android/lib_main/Cargo.toml` previously omitted `"perf"` from `vera20k` dependencies, compiling out `PerfRecorder` in `debug` and `release` ARM64 builds. Enabled `"perf"` for Android while gating `sim.set_frame_profiling` (`src/app/match_runtime/sim_tick.rs`) and GPU timer activation (`src/app/diagnostics/performance_overlay.rs` + `src/app/frame.rs`) on `perf_recorder.is_enabled()` so overhead stays zero when disabled.
   - **Flush & ZIP fallback:** Lowered `FLUSH_EVERY` from `120` to `30` frames (`src/app/diagnostics/perf_recorder.rs`), checked fallback `context.getFilesDir()/perf` in `DiagnosticLogArchive.java`, and added a `"Applies on next launch"` Toast in `IronHarborSettingsDialog.kt`.

3. **Independent Cameos & Mod Music Fixes (`fb5588a3a`, `13958e571`, `9e0dad171`, `845b13b46`):**
   - **24-bit RGB PCX cameos & folder-mod Ares:** Removed the dead `#[cfg(not(feature = "phobos"))]` rejection in `render_native_pcx` (`src/render/sidebar_cameo_atlas.rs`) and checked `ares.dll` + `ares.dll.inj` for all selected mods in `mod_resources_for_media` (`src/assets/asset_manager.rs`).
   - **Nested & `.aud` mod music:** Ported lazy `nested_mod_music_files` indexing (`get_music_shared`, `has_nested_mod_music_asset` in `src/assets/asset_manager.rs` & `src/audio/theme.rs`) and `.aud` availability scanning (`src/rules/theme_ini.rs`) without copying/staging files.

### B98 Commits & Verified CI / Nightly Release

- **Preserved B97 Touch Improvements:** Zero modifications to `SurfaceTouchTransform.kt`, `TouchHudOverlay.kt`, `TouchHudLayout.kt`, `VeraActivity.kt` touch/scaling code, or `src/app/input/touch.rs`.
- **B98 Commits on `feature/android-upstream-native`:** `6cda5972f`, `fb5588a3a`, `13958e571`, `5198c1a6f`, `921a4563c`, `9e0dad171`, `845b13b46`
- **Green CI Run:** [`48018405972`](https://github.com/shietgrupe-cpu13/IronHarborMobile/actions/runs/48018405972) — **41/41 active jobs passed** (all 73 audited Rust regression filter suites, Kotlin/Robolectric JVM tests, `ARM64 native (game)` + `ARM64 native (mappic)`, and `Package, verify, and publish Android APK`).
- **Rolling `nightly` Pre-Release:** https://github.com/shietgrupe-cpu13/IronHarborMobile/releases/tag/nightly (`IronHarbor Nightly (B98-UPSTREAM-NATIVE debug)`, `versionName = 0.4.8`, `versionCode = 305`)
- **Verified APK Artifact:** `IronHarborMobile.B98-UPSTREAM-NATIVE.debug.apk` (`source_sha=845b13b46c899460af4657656fe60ff26343c3d7`, `upstream_sha=b9d6e1d19371b3d4fa2b011012b99576bf87e52c`)
- **SHA256:** `842e1f19c168a1a0ab312f93598ab0efd47b170eab9e4a3b1c1bfe92e0001135`


