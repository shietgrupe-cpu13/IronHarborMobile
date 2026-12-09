# IronHarborMobile B101 progress

Started 2026-12-09 from the verified B100 baseline. B100 is preserved at
`recovery/b100-baseline-20261209`; this branch is `feature/b101-rendering-compat`.

## Evidence read

Latest Google Drive diagnostics (`gdrive:IRONHARBOR/IHLOGS`, rclone):
`ironharbor-diagnostics-1796798001621-578919670746428-0.4.8.zip`, generated
2026-12-09T06:33Z from a Poco X7 Pro (`Xiaomi 2412DPC0AG`, Mali-G720 MC7,
Vulkan, Android 16/API 36) running Mental Omega-adjacent Red Resurrection with
Ares on.

- Current session `20261209-062907-game-p17052`, package
  `org.ironharbor.mobile.debug`, data root
  `/storage/emulated/0/Documents/RA2Harbor/Diagnostics`.
- `map-picture.log`: `mappic.lock` cannot be locked: "Function not implemented
  (os error 38)" on the shared `/sdcard` data root. Ice Age's HD preview took
  35.0s and wrote its 1152x582 PNG, but the menus had already declared failure.
- `crash/except.txt`: `ndk_context::initialize_android_context` panicked at
  `assertion failed: previous.is_none()` from
  `Java_org_vera20k_MapPictureService_nativeRun`: a second start intent
  initialized the same `:mappic` process again.
- `manifest.json`: `perf_csv_included=false` while
  `sessions/.../performance-001.csv` is listed; `logs/launcher-preflight-latest.txt`
  and `logs/ra2.log` are listed twice.
- Startup stages total 8.7s (rules and map catalog 3.3s, renderer pipelines
  1.5s, rules sources 1.4s). Catalog maps=229 modes=3 in this session.
- Performance CSV `performance-001.csv` (2,806 frames, verified by reading the
  CSV): average frame 6.77 ms, average GPU 5.79 ms (GPU-bound), GPU P95 9.21 ms,
  frame P95 9.34 ms, P99 11.36 ms, simulation average 2.90 ms (P95 7.39 ms),
  world render average 1.43 ms, peak working set 2,460.9 MiB (2.40 GiB). This is
  a small session, not a large-battle benchmark.

## Implemented

- `:mappic` initializes `ndk_context` once per process (`std::sync::Once`) and
  refuses a duplicate concurrent `nativeRun` with a running guard, instead of
  aborting.
- The helper lock lives in the app-private files directory, which supports file
  locks, shared by the game and helper through
  `platform_dir::set_app_files_dir`. The shared FUSE root remains the fallback.
- When locking is unsupported, helper ownership follows the request file
  instead of assuming the helper ended, preventing the premature failure.
- Diagnostics manifest: file entries are de-duplicated in order, and
  `perf_csv_included` is true when a session performance CSV is in the archive.

## Remaining

- Share-sheet/history UI work (Share Again, Delete, Save Only, progress) and a
  FileProvider decision are not yet done; the existing export already uses a
  read-only content provider and async background work.
- Opaque white cloaked/submerged units need the opt-in Android GPU pixel oracle
  and real Mali device evidence.
- Mod catalog rejection counts (MO 504, Red Resurrection 240) need the catalog
  diagnostics from a new export.
- Performance claims need controlled same-scene benchmarks; the B100 sample
  (2,806 samples, 6.77ms average frame, 5.79ms GPU, P95 9.34ms, P99 11.36ms)
  is a small session, not a large-battle benchmark.

## Validation

- Labeled `cargo check --offline -p vera20k --lib` passed on commit
  `15114258db` for the Rust-side fixes (helper lifecycle, lock path, catalog
  filtering). Gradle/Kotlin compilation, Android ARM64 builds and APK packaging
  are still to run on GitHub Actions.
- No real-device validation of these changes yet. Heavy compilation stays on
  GitHub Actions.
