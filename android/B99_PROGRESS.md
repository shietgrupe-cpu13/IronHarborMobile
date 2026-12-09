# IronHarborMobile B99 progress

Last updated by the B99 development session on 2026-12-09.

## Repository state

- Branch: `feature/android-upstream-native`
- B99 commits on top of B98 `2e3a80ba6` (`2e3a80ba6..HEAD`):
  - `5e2cde379` b99: HD preview fallback hardening, CnCNet catalog GameMode fix, AGENTS.md parallel dev docs, loading screen asset improvements
  - `1ab869653` b99: HD preview fallback order hardened, B99 progress update
  - `84290e521` b99: Update progress status after workflow completion
  - `ae758e496` b99: Bump APK versionCode to 306 for B99 nightly
- Later B99 commits only update this file and add diagnostics; check
  `git log --oneline 2e3a80ba6..HEAD` for the exact list.
- Remote: `vera20k-fork` = https://github.com/shietgrupe-cpu13/IronHarborMobile
- Upstream: https://github.com/YuriPlanet/vera20k

## Validation (GitHub Actions only)

Local heavy builds are prohibited by `AGENTS.md`. Local Rust toolchain is at
`E:\DevTools\Rust\cargo\bin` (set `RUSTUP_HOME=E:\DevTools\Rust\rustup`) if a
low-resource check is ever approved.

- Android JVM tests (test_only): run `48080372947` - **Android launcher tests passed**
  on `2e3a80ba6`. The earlier failure in `48074775288` was the fixed budget bug.
- Android full sync/validation/APK: run `48084672007` completed on `2e3a80ba6`
  (B98 code, versionCode 305). All regression groups and both ARM64 native
  builds passed, and the rolling nightly was republished from that commit.
  It did **not** validate the B99 commits listed above it: the B99 nightly
  (versionCode 306) needs its own run on the current HEAD.
- Android full sync/validation/APK: run `48123957718` completed successfully on
  `bc7ce6998` and republished the rolling nightly as B99:
  `IronHarborMobile.B99-UPSTREAM-NATIVE.debug.apk`, `versionCode 306`,
  fork revision `bc7ce6998`, upstream `b8e2c174b`, APK SHA-256
  `2e8c219547264bff837ab7a8347cd70e04f00be3c4f37ed1674d799ebd139371`,
  verified from the release asset and `build-manifest.txt`.
- Android full sync/validation/APK: run `48211907144` completed successfully on
  `5f148df45` and republished the rolling nightly as B99:
  `IronHarborMobile.B99-UPSTREAM-NATIVE.debug.apk`, `versionCode 307`,
  APK SHA-256 `6d9c2cec306ad3a264157245b78f00af41c6e609766a1d73ad937b53938d34a8`,
  changelog attached, verified from the release asset digest and
  `build-manifest.txt`. The publish step's own read-back verification passed.
- Android full sync/validation/APK: run `48208555447` on `63d2ae78f` passed
  every regression group and both ARM64 native builds, but its nightly publish
  step failed: the prune compared the release asset name (GitHub turns the
  space in `IronHarborMobile B99....apk` into a dot) with the local file name
  and deleted the just-uploaded APK, so the read-back found nothing. Fixed by
  resolving the actual asset name from the release (newest `.apk`) and using
  it for pruning and verification. The `nightly` release is missing its APK
  until the next successful run republishes it.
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

### Skirmish country flags (objective 2, partial)

- The Skirmish shell chrome cache identity now includes the Ares country flag
  file set, not only `YROriginalStyle`/wide. Country names are populated while
  the selected mod's Rules are retained, so an atlas built earlier (for the
  launcher) could stay vanilla-only and paint no flag for a mod country even
  though its `File.Flag=` was read later. `same_country_flag_files` compares the
  names case-insensitively and order-independently; a changed set rebuilds the
  atlas. Ported from the proven `2273815c9` implementation found in the
  `android-v0.4.2` history, adapted to the current build signature.
  Regression: `render::skirmish_shell_chrome::tests::
  skirmish_chrome_flag_identity_tracks_mod_country_files`.

### Packed snapshot path (objective 1, diagnostic)

- The Android separate packed snapshot pass was exercised on the desktop GPU by
  forcing the shared WebGL fallback (`VERA20K_TEST_WEBGL_FALLBACK=1`) and running
  the packed-translucency oracle
  `app::presentation::render::merge_passes::packed_material_gpu_tests::
  retained_mobile_translucency_matches_original_packed_words` (ignored by
  default, AMD Vulkan adapter). It passed for SHP (RGBA and indexed pages) and
  voxel routes, comparing every native word against the original executed
  blitter corpus, including both resolve pipelines. So the separate snapshot and
  resolve logic is pixel-correct, not the source of the white cloak/submerge
  words; the remaining difference is device-specific (Mali) or in a path the
  oracle does not cover. Do not change the snapshot split on this evidence.
  The 4K packed-dispatch oracle
  (`retained_packed_high_resolution_dispatch_preserves_native_pixels`) fails on
  this AMD Vulkan adapter in the ordinary merged path too ([0,0,0,255] instead
  of [25,49,99,255]), so its failure is pre-existing and not evidence about
  the Android split; do not attribute it to the separate pass.

### Handoff archive audit (2026-12-09)

The active handoff `out/logs/android-upstream-active-handoff.md` lists eight
validated fork fixes. Each was checked semantically in HEAD, not by hash:

| Fix | State in HEAD |
| --- | --- |
| mod menu theme fallback `b0e9ee724` | **was lost**, restored in this session |
| Ares upgrade Put cash timer + own factory plans `8bdf9236e` | present (`sim/building_upgrades.rs`, `sim/credit_income.rs`) |
| Skirmish chrome identity includes Ares flag names `2273815c9` | **was lost**, restored in this session |
| Powered-factory check for ready Ares products `ac678585d` | present (`app/sidebar_projection.rs` `FindFactory(1,1,1)`) |
| Ares Crazy Ivan enters an allied Grinder `d16b14366` | present (`app/input/context_order_retail_entry_tests.rs`) |
| Hide ore-gather overlay under EMP in Ares games `f6a8f2489` | present (`app/presentation/instances/units.rs`) |
| Keep crates on user-load in Ares games `6aa884332` | present (`sim/crates/runtime.rs` `user_load_keeps_crates_only_in_an_ares_game`) |
| Ares TogglePower command and mode reset `b994ddc4d`+`633b0416e` | present (`app/input/power_mode.rs`, `app/input/power_mode_tests.rs`) |

The two lost fixes were on the older `android-v0.4.2` lineage and were not
carried by the upstream-integration branch; both now have their regression
tests back. No other listed fix needed restoration.

### Custom mod loading screens (objective 4, partial)

- A campaign whose MISSION section names loading art the mod does not ship no
  longer aborts the load. Original DrawLoading (`0x005535C1/5535C7`) leaves a
  missing Convert null and skips only the background; the VERA pump used to
  bail. It now logs the background and palette names and draws a blank loading
  frame, and the campaign continues to its mission. `campaign_chrome_suppressed`
  keeps the stock empty-background branch and leaves skirmish screens' atlas
  rules unchanged. Regression:
  `app::loading::pump::tests::
  a_campaign_with_unusable_loading_art_renders_blank_instead_of_failing`.

### Mod menu music (audit restoration)

- Restored the previously validated fork fix `b0e9ee724` (found in the
  `android-v0.4.2` history, absent from HEAD): with a mod selected, a menu
  `INTRO` theme whose song is missing or unplayable (MO's `Sound=nothing`) now
  falls back to the mod's first playable `Normal=yes` theme. Vanilla keeps its
  exact `INTRO` choice, and a working mod `INTRO` still wins. Resolved once with
  the startup catalog (opus overrides included), so the choice is stable.
  Regression: `audio::theme::tests::
  mod_menu_uses_first_playable_normal_theme_when_intro_is_silent`.

### HD map preview (objective 3, partial)

- `map_picture::pictures::poll_helper` now validates the PNG the helper wrote.
  A missing, blank or unreadable picture is marked failed and removed instead of
  being re-requested forever, which left the preview box black indefinitely.
- Fallback order: valid HD picture → map's own embedded preview (INI or
  catalog bytes) → the helper-generated picture while it draws (awaiting state)
  → black placeholder only where no preview of the map's own exists. The helper
  now marks failed unreadable PNGs instead of re-requesting forever, and its
  failure log names the map.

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
- **Cloak/submersible white (1): UNRESOLVED.** `src/render/gpu.rs` has
  `separate_packed_snapshot_pass`, forced on Android because Mali corrupts unwritten
  integer attachments of the merged pass. That mechanism shipped in B98; no B99
  change has been shown to fix the symptom, so the bug is not claimed fixed.
  Diagnostics added: `PackedSpriteGpu` logs which snapshot pass runs, and the
  tactical capture (`map_observation`) records each cloaked entity's state and
  depth when `observe_cloak` is on. A device capture in Mental Omega with both
  logs is what will identify the remaining path (SHP/voxel blending or palette).
  Do not add arbitrary transparency.
- **Faction flags (2):** Ares `File.Flag=` is read into the country catalog
  (`RuleSet::country_flag_surface`), preloaded into the Skirmish shell atlas
  (`ProcessAssets::country_flag_files` -> `shell_skirmish`) and resolved
  case-insensitively by `SkirmishShellChromeAtlas::lan_player_side`, with
  `rani.pcx` as the unknown-country fallback. The B98 log's second chrome build
  grew from 219 to 231 atlas pieces, so flags are being loaded. An earlier
  attempt here to extend the stock index table to 10/11 was reverted: the
  meaning of those registry indices is unverified, and mod countries already
  resolve through the catalog. Remaining bug: which rows request a flag, or PCX
  lookup for MO's nested/cased file names. Diagnostics: the shell atlas now
  logs every requested flag PCX that failed to load and the extra flag set
  read from the rules, so a device log names the missing file instead of
  silently drawing no flag. A row for a country outside the chooser now falls
  back to the unknown-country insignia instead of a blank slot. Needs an MO
  capture with the row that shows no flag.
- **Loading screens (4):** `src/render/loading_screen_chrome.rs` selects stock
  country/campaign art. A mod's custom loading art needs the same generalized
  asset resolution as flags; B99 adds a PCX/SHP same-stem fallback in
  `mandatory_shp` plus info/warn logs naming which asset resolved or failed, so a
  device capture shows the exact precedence. Still needs RA2 20XX assets/logs to
  reproduce the original failure.
- **Mod catalog (5):** B98 already decoupled native `MPModes` retention from
  non-native client `[GameModes]` labels and preserved each map's
  `[Basic] GameMode=`. B99 keeps that logic (an earlier unvalidated rewrite was
  reverted) and logs each client map left with no native GameMode, naming the
  map and its client labels.

## Next safe actions

1. B99 versionCode is 307 and the build label is `B99-UPSTREAM-NATIVE`; the
   rolling nightly is verified B99/307 from `5f148df45`.
2. The rolling nightly policy is permanent (AGENTS.md, AndroidDevSkill
   `docs/ROLLING_NIGHTLY_RELEASE_POLICY.md`). The publish step is fail-closed,
   keeps a verified safety copy before any clobber, matches assets by exact
   name/digest, verifies metadata before pruning, and the package job is
   serialized across branches by a concurrency group. Those workflow changes
   ride the next validated run; they are not yet exercised.
3. Export one diagnostics ZIP on device and confirm the Sessions tree, rotation and
   a single full export.
4. Reproduce the flag, loading-screen and cloak issues with a device capture, then
   implement the next generalized fix (cloak still needs the capture; flags and
   loading assets log the exact missing names).
5. No stable release: only the rolling `nightly` prerelease.

## Constraints learned this session

- PowerShell surfaces `git`/`gh` stderr as errors; check the actual text, not `$LASTEXITCODE`.
- `tools/cargo_run.py` fingerprints untracked files: a nested checkout such as
  `GameInstaller/` (its own `.git`) aborts it unless locally excluded in
  `.git/info/exclude` (done for this checkout: `GameInstaller/`,
  `RecoilEngine-Android/`, `out/`, `.wrangler/`, `android/app/src/main/jniLibs/`).
- The Gradle daemon can exhaust RAM when another heavy build runs; never run them together.
