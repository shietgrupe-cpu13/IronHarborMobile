# Android CI build optimization

## Baseline

The B89 validation build was run on GitHub Actions from source `f12cae6280c2fa982a04ee94406c24ceb28c1298` (workflow run [47524154484](https://github.com/shietgrupe-cpu13/IronHarborMobile/actions/runs/47524154484)). The combined ARM64 job took 29m09s: `vera20k-android` compiled for 14m06s, then `vera20k-mappic` for 13m15s. Those Cargo builds ran sequentially. The focused regression job took 31m28s. The initial package step failed on the perf application ID; that was fixed without touching the engine.

The follow-up B89 validation ([47527854664](https://github.com/shietgrupe-cpu13/IronHarborMobile/actions/runs/47527854664)) completed successfully in about 5m11s by reusing the exact successful native artifacts and packaging the perf APK. This is evidence that safe reuse avoids a rebuild; it is not an apples-to-apples timing for the new parallel workflow.

## Changes

- `native-preflight` checks host standard and perf builds, ARM64 game standard and perf builds, and the ARM64 map preview. Shipping component jobs depend on every preflight matrix entry succeeding.
- `arm64-native` is a two-entry matrix. The game and map preview compile, verify, cache, and upload independently, so one successful component remains available if its sibling fails.
- `tools/android_native_fingerprint.py` hashes the shared Rust inputs plus only the selected Android crate. The cache identity also contains the component source commit, embedded Cargo version, build profile, feature selection, Rust toolchain, NDK/cargo-ndk versions, ABI/API, runner image, Rust flags and strip setting. Cache manifests and library checksums are verified before reuse. `docs/`, launcher Kotlin/resources, Gradle packaging, workflows and other unrelated files do not invalidate either native library.
- The release compile still uses the repository's `shipping` profile, fat LTO, one codegen unit, ARM64 target, API 26, NDK 28.2, and symbol stripping. No gameplay code, feature flags or shipping compiler optimization was changed.
- The 68 regression filters now live in `ci/android-regression-filters.json`. `tools/android_ci_matrix.py` validates that each resolves to a current project test group and groups filters by package, explicit feature set and focused test group. The resulting 30 independent jobs run with `fail-fast: false`, up to eight at once. Filters in a group use the same Cargo test configuration, so Cargo reuses that test executable; each filter still executes independently, and zero-match filters remain failures through `tools.cargo_run`. Successful per-group results are keyed by the exact Rust/test input tree (excluding documentation, workflows and launcher resources), toolchain, runner image, package/features and filter set; the cached log is audited before reuse.
- Cargo target caches are retained per regression focus and per native component/profile. sccache remains enabled with `CARGO_INCREMENTAL=0`; the B89 run's sccache report showed only a small number of cacheable Rust requests for the `cdylib` build, so sccache alone cannot replace Cargo's restored target artifacts. The native `.so` cache is separately content-addressed and only accepts exact verified manifests.
- Nextest is compatible with Rust libtest filters and has explicit no-tests failure controls ([running tests](https://nexte.st/docs/running/), [filtersets](https://nexte.st/docs/filtersets/)). It is not introduced here: the existing `cargo_run` owns focused feature selection, build locking, executable tracking and zero-test rejection, and grouped Cargo invocations remove redundant binary builds without adding another runner or changing test process semantics.
- Workflow concurrency now cancels superseded runs on the same ref. A final job reports per-job and relevant per-step wall times. Native Cargo timing HTML and grouped regression logs are uploaded for inspection. Cargo's timing report shows crate/unit scheduling and durations ([Cargo timing reference](https://doc.rust-lang.org/cargo/reference/timings.html)); the stable Cargo report includes the final `cdylib` link in its crate unit and does not expose a separate linker-only duration.

## Results

The corrected full run [47533233239](https://github.com/shietgrupe-cpu13/IronHarborMobile/actions/runs/47533233239) succeeded for source `e1cd27b71b33007acb181f33d765ff8fed778a26` in 18m08s. The first trial found that host `alsa-sys` checks needed `libasound2-dev`; the preflight now installs that dependency, and the corrected run passed every preflight.

| Stage | Before | After |
|---|---:|---:|
| ARM64 native job wall time | 29m09s, both libraries serial | 10m59s longest parallel lane |
| Game library build | 14m06s in the serial job | 9m20s Cargo build; 10m59s job |
| Map preview build | 13m15s in the serial job | 8m35s Cargo build; 10m03s job |
| Regression gate wall time | 31m28s in one job | 10m58s across 30 parallel groups |
| Launcher Kotlin compile / JVM tests | 1m36s combined | 13s / 24s |
| APK assemble / signing / verification | 2m44s failed package attempt | 1m38s / 2s / 3s; package job 2m47s |
| Complete workflow | about 35m on the prior attempt | 18m08s |

All five preflights passed: host standard 3m33s, host perf 3m14s, ARM64 game standard 1m26s, ARM64 game perf 1m22s, and ARM64 mappic 1m27s. All 30 regression groups passed, covering all 68 filters. The matrix wall span was 10m58s; its longest single group job was 3m14s. The launcher JVM tests passed.

The existing 514 MB ARM64 Cargo target cache restored successfully. Host sccache reported 74.66% Rust hits in the standard preflight. Each shipping native build emitted a Cargo timing HTML report; those two reports are attached to the workflow run. The game and mappic native artifacts each passed the checksum, JNI/alignment (game JNI exports and 16 KB LOAD alignment), source/profile/feature/version/ABI/API/NDK manifest checks. The signed B89 perf APK (`IronHarborMobile B89-SESSION-DIAGNOSTICS.perf.apk`, 151,274,617 bytes) passed package identity, signing, ABI, native checksum and ZIP alignment checks. It remains a workflow artifact; this feature-branch run did not publish a release or update `android-new`.

The result cache is exact to Rust/test inputs, toolchain, runner image and filter configuration. Native `.so` cache keys are separate for game and mappic and exclude launcher, documentation and workflow files. This first run populated both component caches; subsequent launcher-only cache reuse follows from the verified fingerprint and manifest but was not separately benchmarked. CI results do not establish device FPS or gameplay performance.
