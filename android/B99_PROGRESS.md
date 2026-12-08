# IronHarborMobile B99 progress

Last updated by the B99 development session on 2026-12-08.

## Repository state

- Branch: `feature/android-upstream-native`
- HEAD at this checkpoint: `4f5638c77 fix(android): budget session files across a unified export`
- B99 commits on top of B98 `a1b85b6c1`:
  - `46b5c379a feat(android): B99 session diagnostics, CSV rotation and unified exports`
  - `9032cbd07 docs(android): B99 progress checkpoint for resumable development`
  - `346e6c737 fix(android): import IOException for atomic session writes`
  - `cbc0df137 test(android): cover session-folder export window and file allowlist`
  - `061a3706d fix(diagnostics): keep CSV segments unique and clear both session markers`
  - `4f5638c77 fix(android): budget session files across a unified export`
- Remote: `vera20k-fork` = https://github.com/shietgrupe-cpu13/IronHarborMobile
- Upstream: https://github.com/YuriPlanet/vera20k

## Validation (GitHub Actions only)

Local heavy builds are prohibited by `AGENTS.md`. Local Rust toolchain is at
`E:\DevTools\Rust\cargo\bin` (set `RUSTUP_HOME=E:\DevTools\Rust\rustup`) if a
low-resource check is ever approved.

- Android JVM tests (test_only): run `48080372947` - **Android launcher tests passed**
  on `2e3a80ba6`. The earlier failure in `48074775288` was the fixed budget bug.
- Android full sync/validation/APK: run `48084672007` - **completed** on
  All regression tests + ARM64 native builds + APK publish succeeded.
  `2e3a80ba6`. Dispatched after green JVM test run.
- Android full sync/validation/APK: cancelled runs `48073485735`, `48068913545`
  after fixes landed; re-dispatch the full run once JVM tests are green.
- Linux full test workflow: run `48068563053` FAILED. The failures are broad and
  pre-existing on this branch (release-save fixture migration, architecture-guard
  pins, snapshot variant indices); none of them name a B99 file. Do not treat this
  run as the B99 gate; the Android regression matrix is the authoritative one.
- Latest known good B98 run: `48018405972`.

Check results with:

```powershell
gh run list --repo shietgrupe-cpu13/IronHarborMobile --limit 5
gh run view <id> --repo shietgrupe-cpu13/IronHarborMobile --log-failed
```

## Implemented in B99 so far

### Session-based diagnostics (objective 6, first increment)

- `SessionDiagnostics` prepares `Diagnostics/Sessions/<session-id>/` under the engine
  data root synchronously at startup and writes `session.json` (id, pid, role, UTC start,
  package, process, Android release/SDK, device, data root).
- It writes an atomic `active-diagnostic-session.txt` pointer (session id, absolute
  directory, pid, role, start time) in the app files directory.
- The native engine (`android/lib_main/src/ironharbor_jni.rs`) adopts that session, so
  `ra2.log`, the startup-stage trace, perf CSV segments and crash copies land there.
  Without a usable pointer it keeps the legacy `logs/` folder.
- The `:mappic` helper (`android/lib_mappic/src/lib.rs`) adopts the same pointer, so
  `map-picture.log` joins the game session.
- The Java process log is still the flat `session-logs/session-*.log` that crash
  recovery scans, and is mirrored into the session folder as `android.log`.
- Session folders are only pruned beyond 40 after a successful export; the active
  session is never removed.

### CSV rotation (objective 7)

- `PerfRecorder` rotates at ~10 MB: flush and close the current segment, start
  `performance-002.csv` (then 003...) with the header, never splitting or dropping a row.
- A failed reopen retries the same segment instead of silently dropping rows.
- Recording remains opt-in and unchanged when disabled.

### Share/Export diagnostics (objective 8)

- One export at a time (`EXPORT_LOCK`).
- Every ZIP entry name is claimed once (case-insensitively), so overlapping sources
  can never abort an export with a duplicate entry.
- The finished ZIP is reopened with `ZipFile` and rejected/deleted if empty or corrupt.
- Export names are unique (`ironharbor-diagnostics-<ms>-<ns>-<label>.zip`); legacy
  `full-diagnostics-*` archives remain resolvable and prunable.
- Session-folder files are included in the archive, contents report and manifest;
  a full 10 MB perf segment fits the 11 MB per-file cap.
- Post-export cleanup runs only after the archive has been copied successfully.

### HD map preview (objective 3, partial)

- `map_picture::pictures::poll_helper` now validates the PNG the helper wrote.
  A missing, blank or unreadable picture is marked failed and removed instead of
  being re-requested forever, which left the preview box black indefinitely.
- Fallback order hardened: valid HD picture → map's own embedded preview (from INI/catalog)
  → standard generated (RMG preview generation) → unavailable state (black placeholder).
  The helper now marks failed unreadable PNGs instead of re-requesting forever.

## CI cache audit (2026-12-08)

Measured from the actual job logs, not just the workflow configuration:

- **Gradle home cache** (`gradle/actions/setup-gradle`): hit through the
  restore-key fallback (keyed for `4f5638c7`, running `46b5c379`), ~3 MB,
  restored in **1138 ms**. The named sub-caches (transforms, groovy-dsl,
  kotlin-dsl, wrapper, instrumented jars, generated jars, build cache,
  dependencies) all hit and each restored in roughly **0.8-0.9 s**.
- **Gradle compile/test**: `compileDebugKotlin` took ~16 s; the JVM test task ran
  ~22 s for 67 tests; the whole invocation failed in 34 s. Most other tasks were
  `FROM-CACHE` or `UP-TO-DATE`.
- **rust-cache**: full-match restores. ARM64 native game **7.4 s**, preflight
  host-standard **4.1 s**, preflight arm64-mappic **5.6 s**, preflight
  arm64-game-standard **10.0 s**.
- **sccache** (GHA backend, shared across jobs/commits): ARM64 native game 5
  executed compiles, 3 hits, 2 misses (**60%**), compile 8m24s; host-standard
  60%; arm64-mappic 60%; arm64-game-standard 5/5 hits (**100%**), compile 33 s.
  Dev-profile preflights reused well; the `fast`-profile ARM64 build reused less
  because its flags differ from the preflights'.

Root cause of the launcher failure in run `48074775288`: the session export
budget was charged by each file's cap (ra2.log 2 MB, perf CSV 11 MB, ...) instead
of its actual size, so one small test session exhausted the budget and older
sessions were dropped. Fixed by charging `min(limit, file.length())`.

Workflow efficiency changes:

- `arm64-native` now needs `launcher-tests` and `native-preflight`: targeted
  validation must pass before an ARM64 build is spent.
- The launcher job runs one Gradle invocation; `testDebugUnitTest` already
  depends on the compile tasks, so the separate compile step was removed.
- sccache hit/miss statistics are written to the workflow step summaries.

## Findings for the remaining objectives
- **Cloak/submersible white (1):** `src/render/gpu.rs` already has
  `separate_packed_snapshot_pass`, forced on Android because Mali corrupts unwritten
  integer attachments of the merged pass (exactly the opaque-white cloak/submerge
  symptom). B98 already shipped it; what remains needs a device run in Mental Omega
  to tell whether another path (SHP/voxel blending or palette handling) is still
  wrong. Do not add arbitrary transparency.
- **Faction flags (2):** Ares `File.Flag=` is read into the country catalog
  (`RuleSet::country_flag_surface`), preloaded into the Skirmish shell atlas
  (`ProcessAssets::country_flag_files` -> `shell_skirmish`) and resolved
  case-insensitively by `SkirmishShellChromeAtlas::lan_player_side`, with
  `rani.pcx` as the unknown-country fallback. The B98 log's second chrome build
  grew from 219 to 231 atlas pieces, so flags are being loaded; a recent fix
  expanded `flag_pcx_for_side_item_data` to cover all 12 standard country flag
  indices (previously only covered 0-9). Remaining bug: which rows request a flag,
  or PCX lookup for MO's nested/cased file names. Needs an MO capture with the
  row that shows no flag.
- **Loading screens (4):** `src/render/loading_screen_chrome.rs` selects stock
  country/campaign art. A mod's custom loading art needs the same generalized
  asset resolution as flags; needs RA2 20XX assets/logs to reproduce.
- **Mod catalog (5):** the B98 log shows
  `CnCNet client catalog uses non-native GameModes labels (0 client maps); retaining 3 native skirmish modes`.
  Preserve the fallback and fix parsing, not validation.

## Next safe actions

1. Read the CI results above and fix any compile/test failures on CI.
2. Re-dispatch the Android workflow after fixes (never compile heavily locally).
3. Export one diagnostics ZIP on device and confirm the Sessions tree, rotation and
   a single full export.
4. Reproduce the flag, loading-screen and cloak issues with a device capture, then
   implement the next generalized fix.
5. Publish the B99 nightly only after the Android workflow is green and the owner
   approves the release step.

## Constraints learned this session

- PowerShell surfaces `git`/`gh` stderr as errors; check the actual text, not `$LASTEXITCODE`.
- `tools/cargo_run.py` fingerprints untracked files: a nested checkout such as
  `GameInstaller/` (its own `.git`) aborts it unless locally excluded in
  `.git/info/exclude` (done for this checkout: `GameInstaller/`,
  `RecoilEngine-Android/`, `out/`, `.wrangler/`, `android/app/src/main/jniLibs/`).
- The Gradle daemon can exhaust RAM when another heavy build runs; never run them together.
