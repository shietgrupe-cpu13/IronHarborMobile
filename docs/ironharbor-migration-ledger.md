# Iron Harbor upstream migration ledger

> **B95 status update (2026-12-07):** Branch `feature/b95-upstream-perf-redesign` integrates
> upstream `origin/main` (`6b0c584b4`, `0.4.8`, including `wgpu 31.0.1` and `#5780` Android picture
> budgets) onto `vera20k-fork/feature/b94-session-diagnostics`, restores B70's catalog directory
> index, adds Mali `RendererCrashGuard` + in-process OpenGL ES fallback + `ResolutionSettings`,
> and implements the dynamic vertical launcher redesign. See
> [ironharbor-b95-report.md](en/ironharbor-b95-report.md) for full details.

> **B88 status update (2026-12-05):** This section is the authoritative status for
> `feature/b88-engine-restore`. The integration ledger below is a historical snapshot
> from the earlier upstream-migration attempt and does not describe this B88 candidate.

## B88-ENGINE-RESTORE candidate

The owner's later B88 instruction supersedes the earlier request to move this candidate
onto upstream `main`: B88 must use the exact B81 engine and port only the modern launcher.
Accordingly, this candidate intentionally does **not** complete the broader upstream
engine migration in the handoff below. No upstream gameplay, renderer, simulation, AI,
pathfinding, or dependency changes were merged into B88.

| Item | Evidence / result |
|---|---|
| Base | `4e5b53739570afddd73799d249528924a97c7270` (B81); isolated branch `feature/b88-engine-restore`. |
| APK candidate source | `daa881090fc48af7a3cec4cf30c4d2f2d6c6f765`; the later ledger-only commit does not change APK inputs. Android branch `android-new` was not changed. |
| Upstream observed by CI | `cd1cb6f9c46fe00dc1135b8e72fd79be7ec3c98b`; fetched for provenance only, not merged. |
| Engine delta from B81 | Only `android/lib_main/src/launcher_jni.rs`: export the existing two-argument `LauncherActivity.nativeConfigForImport` bridge with `#[unsafe(no_mangle)]`. B81's compiled Android library lacked this symbol, so the exact old binary could not support the launcher import flow. No simulation or gameplay source changed. |
| Launcher scope | Fleet Command V5 activity, deployment profiles, five themes, approved artwork, app icon assets, and launcher tests. The expandable hub now places eight circular actions around the central Home action. Existing B81 touch/HUD implementation and app identity remain. |
| Build metadata | `org.ironharbor.mobile`, version `0.4.5`, build label `B88-ENGINE-RESTORE`, `versionCode=295`, shipping/release profile. |
| CI | [Run 47507976518](https://github.com/shietgrupe-cpu13/IronHarborMobile/actions/runs/47507976518), success. Launcher JVM suite: 83 passed, 0 failed, including radial hub reachability, 48 dp touch targets, and square orbit layout. Run 47501403334 ran the B88 Rust regression gate (59 filters, 420 passed, 0 failed) and all nine independent regression jobs passed; run 47507976518 audited and reused those results after confirming Rust sources were unchanged. |
| Native provenance | Run 47505764131 reused the hash-verified B88 ARM64 native artifact from run 47501403334. APK libraries match it byte-for-byte: `libvera20k_android.so` SHA-256 `155c088e9f1fed716e70bc1c9a8b975a75a9597e9112f2e0853857ab464b20b3`; `libvera20k_mappic.so` SHA-256 `796596fddc2482f3d3fb56b4f1d791482b44925b1c6cd5515fc41a8077f475ee`. Both passed JNI-export checks; all ELF LOAD segments use 16 KB alignment. |
| APK | CI artifact `IronHarborMobile B88-ENGINE-RESTORE.apk`; SHA-256 `727a89af18b945c6648b0f4fa52c562e013f7a5573937db297fcab41139b7603`. APK verification passed for package/version, ARM64 ABI, persistent signer (`7440ad6a732f410f570b55b8d7e0138b0a9ab318ce5553afc02e8e0527ce1711`), and 16 KB ZIP alignment. Published as prerelease `android-b88-engine-restore-295` at https://github.com/shietgrupe-cpu13/IronHarborMobile/releases/tag/android-b88-engine-restore-295. |
| Screenshots | Test artifact from run 47507976518 contains five Robolectric captures: home, circular hub, deployments, settings, and diagnostics. These are host-rendered UI checks, not device screenshots. |
| Device validation | IHLOGS 2026-12-05 archive confirms an 87-second B88 Vulkan gameplay session and clean shutdown on Xiaomi 2412DPC0AG. Its CSV is reused from an earlier session; no B81 comparison or FPS improvement is claimed. |

## B89-SESSION-DIAGNOSTICS fix in progress

- Keep the B88 prerelease/tag intact. The candidate patch increments the app to version `0.4.6`, `versionCode=296` and adds an opt-in CSV switch, default off on Android.
- Diagnostic archives follow `perf/current-session.txt` written by the active recorder, include only `ra2.log` (not rotations), and omit unmarked CSV files. Disabling recording clears the export pointer without deleting the user's historical CSV files.
- Disabled recording returns before per-frame process sampling, row formatting, file writes, or the destructive GPU timer read. Desktop perf builds retain their existing default-on behavior.
- Candidate CI, launcher tests, and ARM64 artifact validation are pending. No B89 release is published.

For owner testing, install as an in-place update without clearing app data. Verify launcher startup and saved settings, each profile's independent mod/INI/Ares values and CRUD/pin actions, theme persistence, storage access, mod and map/music flows, then start and exit a vanilla YR match and a supported mod match. Check one-finger camera movement, two-finger pan/pinch, selection/long-press behavior, HUD layout and button visibility/position persistence, and review exported diagnostics. If comparing B81 and B88 performance, use the same device, renderer, map, AI setup, resolution, zoom, thermal state and cache state; report repeated frame-time samples separately from CI results.

## Historical upstream-migration snapshot

Candidate branch: `integration/upstream-android-refresh` in `E:\Temp\IH-upstream-android-refresh`.
The protected checkout `E:\VERA20K-ANDROID` remains untouched.

## Frozen inputs

| Input | Full SHA | Finding |
|---|---|---|
| Upstream `origin/main` | `738c7c723fc7353350156892d4c249c43c16e938` | Latest fetched upstream main; merged into the isolated candidate worktree, merge commit pending. |
| Fork `vera20k-fork/android-new` | `490c4e149c2d10ec97962ec14d42ea9a55895b73` | Protected source snapshot; B80, versionCode 287. |
| Merge base | `750360cfbc2828d3de0756deea613afe56ad29ba` | Shared history. |
| Fork initial worktree | `052949d91111e1a72aa4c6f9102a9e06c9fb7123` | Dirty and containing untracked local data; left unchanged. |
| Candidate HEAD | `d5a4cc12b` merges upstream `738c7c7` into candidate `a5ff4d52af252c13fc01d71e94db4f9a18b7be30` and includes the current HUD/test/workflow changes | Local integration commit; publication remains on `integration/upstream-android-refresh`; `android-new` has not been changed. |

Fetched divergence is 510 upstream-only and 215 fork-only ancestry commits; cherry-mark identifies 26 patch-equivalent commits. These counts include merges, documentation and bookkeeping and are not feature counts.

## Reading completed

- Read all of `docs/IRONHARBOR_UPSTREAM_MIGRATION_HANDOFF.md` from the fetched fork snapshot, beginning to end, including all ten sections and tables.
- Read the supplied project `AGENTS.md`, upstream `AGENTS.md`, upstream `README.md`, full `docs/en/android.md`, `.github/workflows/build-android-apk.yml`, and both full fork Android workflow bodies. Reviewed Android module Gradle files/manifests, Rust module boundaries and the production launcher/HUD/touch/native entry points used by this migration.
- Inspected fork history, patch-equivalence marks, current workflow/run state, launcher/HUD/test source and the affected renderer, storage, mod and input owners. No retail files or signing material were accessed or added.
- At first inspection there were no active Android Actions runs; latest observed fork run was `47181130759` (B80-era source `498ea572cc97e30f7380f80eab0450bb25f4b19a`, success). Its perf variant is not a clean shipping benchmark.
- `adb` is unavailable in the workspace. No device, frame-time, memory, loading or gameplay result is claimed.

## Fork-only reconciliation

| Fork change group (representative exact commits) | Disposition on pinned upstream | Evidence / remaining work |
|---|---|---|
| Android launcher, shared storage, install/mod/map/music catalogs, import/export, diagnostics, branding and tests (`d51793bae`, `a1926d0dc`, `dd2662d99`, `4933e78d0`, `a902cd2c7`, `d555f8d50`, `c16a988e5`) | Ported into the thin `:app`; native launcher entry points were moved into `android/lib_main/src/launcher_jni.rs`. The current engine removed launcher-facing config parsing/profile helpers and the manifest's Mental Omega identity hint, so those contracts are being restored through the config and mod-definition owners. | Run `47265410442` passed launcher JVM tests and exposed the missing APIs in the ARM64 library build. The source-level fixes are pending a fresh Actions run; device SAF/import flows remain to validate on hardware. |
| Persistent external data root and app/game process separation (`a1926d0dc`, `d51793bae`) | Adapted to the current `:app` + `:vera-activity` modules; the app persists its chosen shared root and game process resolves it with a private-data fallback. | Candidate compile and install checks pending. Exercise install/upgrade/storage migration on device. |
| Movable configurable floating HUD and key latch (`302be2b45`, `2e19b4453`, layout/settings/editor tests) | Ported as a single `GameHudFactory` overlay. It declares that it does not implement the engine's replacement touch HUD, so the upstream app retains the game layout. Factory failure reports an error and never silently swaps to the stock HUD. | Kotlin/JVM checks pending. Button gestures, visual placement and lifecycle still need physical-device checks. |
| Touch gestures, control groups, camera and stylus (`touch.rs`, `camera.rs`, `dispatch.rs`, `android_hud.rs`, `android_stylus.rs`) | Selective port into current input owners. Preserves 250 ms quick one-finger pan vs select drag, 400 ms long press, two-finger pan/pinch and stationary two-finger right-click; group actions enter the existing dispatch owner. | Added focused regression cases for the threshold, incremental pan and context tap. CI and physical gestures pending. Stylus remains upstream's current owner; compare against fork behavior on hardware. |
| NPatch/Ares gameplay and compatibility fixes | Upstream retains the current engine behavior; reviewed representative current owners rather than copying fork files across the architectural migration. | Full commit-family audit and relevant mod regression run still pending; do not claim every historical fork fix equivalent until each remaining group is checked. |
| Android memory, atlas and overlay optimizations (`26e9edb28`, `72a8666db`, `17bb10975`, `7a8967a08`, `a89f8a8a2`, `edee609ce`, `0956cbd53`, `bf05b36e2`) | Reuse upstream's reviewed modular/atlas implementation where present; current upstream Android integration includes bounded atlas page composition and a separate map-picture library. | The exact surviving fork-only changes still need per-path equivalence checks and matched-device profiling. No performance claim. |
| Whole-zoom terrain reuse (`cb36d3354`) | Equivalent upstream patch `c21b62959`; retained from upstream. | Confirmed patch-equivalent history. |
| INI/MIX name hashing (`c6ef01be3`, `6b5f61261`) | Equivalent upstream patch `c3efffb14`; retained from upstream. | Confirmed patch-equivalent history. |
| Ares entity category filtering (`b3ee17964`) | Upstream has the corresponding category-indexed existence-scan optimization (`4950c36d4`); retained from upstream. | Source-level semantic equivalence; include focused Ares test in CI. |
| Perf CSV first-frame open (`d1648f4df`) | Current upstream carries the corresponding first-recorded-frame behavior (`e422eebbb`); retained from upstream. | Source/test confirmation still pending in the candidate test run. |
| Follow-up buffer reuse and inline voxel recoil (`182010283`, `e1eebae07`) | Not copied blindly; upstream owner layouts differ. Current code contains the follow-up and recoil owners, but equivalence and residual allocation costs remain to audit. | CI filters include their focused tests. Preserve any unresolved performance gap in final report. |
| Earlier B76/B71 workflow, artifact receipts, release notes and checkpoints | Do not migrate stale receipts or historical evidence. Retain the active sync workflow, adapt its module paths and packaging, and add a manual candidate-only workflow. | No auto-trigger from `integration/**`; candidate workflow is workflow_dispatch only, read-only permission and artifact-only output. Future promotion remains gated. |

This is the current reconciliation state, not a claim that all 215 fork-only commits have been individually behavior-verified. The gameplay-fix and performance groups remain open until source-family review and focused validation close them.

## Candidate implementation state

- Restored the Iron Harbor app source, artwork, launcher services and JVM tests to `android/app`, retaining application ID `org.ironharbor.mobile`, persistent release signing configuration, versionCode 288 and migration label `B81-MIGRATION`.
- Integrated upstream `:vera-activity`, its `:mappic` service and JNI contracts. Added Iron Harbor launcher JNI in the modular native library and routed custom HUD actions through the existing input dispatch path.
- The candidate workflow freezes the candidate SHA and pinned upstream SHA, runs focused engine tests and app/library JVM tests, builds both ARM64 libraries with upstream's separate package commands, and assembles a persistently signed release candidate. It does not merge, push, tag or publish.
- Latest upstream adds Android Credential Manager, virtual Autofill and IME composition. The candidate includes its Rust/JNI/Kotlin integration and upstream JVM coverage. The activity now retains a HUD-owned hardware-pointer stream through terminal UP/CANCEL; added JVM coverage for the capture owner and restored four fork stylus regressions. Latest upstream merge and these changes still need Actions validation.
- The sync workflow was dispatched for validation on the integration branch with `publish_release=false`. Run `47265410442` froze source `5cd40120f` and upstream `3e48710a`; launcher JVM tests passed, engine tests stopped on a stale test path, and ARM64 compilation found launcher-facing APIs missing from the current upstream owners.
- Audited the original 63 engine regression filters and their feature groups against the prior pinned upstream tree in one batch. Run `47294114903` recorded 412 passing executions and no failed assertions; it exposed one zero-discovery filter. Corrected its required `perf,tests-app` features, then validated the previously unresolved four filters independently in run `47303206823` (terrain-picture 1 passed, perf-recorder 1 passed, animation-class 22 passed/1 ignored, follow-ups 1 passed). Twelve tests were ignored in that run; ignored coverage is not claimed as executed. No filters were removed.
- Latest upstream `738c7c7` adds WOL credential and virtual Autofill/IME pathways. The workflow now retains the original 63 in order, adds five owning-module regression filters with `tests-app`, `tests-ui` and `tests-util`, and runs the final nine filters as independent matrix jobs. A source-level check confirmed all five new test modules and their owning feature gates; current-source Actions discovery and results are pending.
- Confirmed the launcher publishes shared settings at `files/Config/config.toml`, while upstream engine discovery previously checked only the working and executable directories for lowercase `config.toml`. Updated the config owner so a prepared run's local file wins, followed by shared `Config/config.toml`, the legacy shared root file and executable directory. Its production-owner regression test asserts shared and run-local precedence; Actions validation is pending.
- The candidate restores config snapshot parsing, profile-preserving edits and Mental Omega identity suggestions on their owning modules, and resolves the pinned-mod root from the engine's selected data-root owner. These changes have not yet been compiled.
- `git diff --check` passed on the current edits. Local Rust/Gradle compilation is unavailable and prohibited by the project workflow; validation is via GitHub Actions.

## Validation, artifacts and gates

| Gate | State | Evidence needed |
|---|---|---|
| Candidate commit/push | In progress | `d5a4cc12b` will be pushed only to `integration/upstream-android-refresh`; `android-new` remains untouched. |
| Prior signed B81 artifact | Stale for latest upstream | Run `47300761850`, source `d4628c0b3436c67295764cd876cceb663fb5f458`, upstream `3e48710a...`; versionCode 288, debug-suffixed app ID, APK SHA-256 `f0479b4ac96da640d788720e1b363ae0c2bc6d2137f6845f0ce40505928c9280`. It predates upstream Autofill/IME integration and is not current-source validation. |
| Focused engine + launcher/library tests | Pending current-source Actions run | Historical 63-filter evidence and run `47303206823` are recorded above; latest upstream adds five filters and changes WOL/Android code, so those results do not validate current source. |
| ARM64 release libraries/APK | Pending current-source Actions run | Rust source and upstream inputs changed, so prior native artifacts cannot be reused. Candidate push is configured for an internal signed release APK; promotion/publication remains false on the integration branch. Record both `.so` checksums and 16 KB LOAD alignments, merged manifest, JNI exports, package/version/signing identity, APK ZIP alignment and checksum after success. |
| Installable candidate artifact | Pending current-source Actions run | Download workflow artifact and verify its SHA-256 and metadata. Never publish a GitHub release. |
| Performance/gameplay regression matrix | Pending | Matched clean B80, upstream shipping and candidate builds, same assets/maps/settings/device; repeated frame-time, RSS/PSS, load and gameplay measurements. CI alone is not a benchmark. |
| Device behavior | Pending | Run the checklist on owner Poco X7 Pro and at least one available low-end device: upgrade/install, storage/import, vanilla/mod, launch/exit, floating HUD customization/lifecycle, gestures/pinch/stylus, audio, LAN/online, save/load, map preview/re-entry and log/OOM/ANR review. |
| Promotion or release | Not authorized | Stop at the candidate artifact. Owner approval and device gates are required before PR merge/promotion/publication. |

No benchmark, device test, candidate APK, passing Actions result or production readiness is claimed until its evidence is recorded here.
