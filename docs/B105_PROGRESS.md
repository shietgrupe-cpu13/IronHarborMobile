# B105 Progress

## Baseline and branch

- Active B105 branch: `feature/b105-upstream-cloak-diagnostics` in `E:\Temp\IH-B105`.
- Verified B104 baseline: source `e6521445160994feb419f72b435024da2c05dd4f`, CI run 48725308113, version 0.4.8 / versionCode 313, official tag `android-b104-storage-diagnostics-313`.
- Kept a verified B104 APK copy at `E:\Temp\IH-B105-progress\baseline-B104\IronHarborMobile-B104-STORAGE-DIAGNOSTICS.apk`; SHA-256 `edf805293519cef8c4d40a75b06dd6e66db18d93c75ae44d239bf70d58b96a0a`.
- B104 remains latest official at goal start. Do not replace testing until B105 verification succeeds. Nightly remains unchanged.
- The active development worktree `E:\VERA20K-ANDROID` remains on `feature/android-upstream-native` at `e846dfce7f9bbad265151b0fd891532715caf0b5`; its untracked `aomee_fixture.ppm` is preserved. That file is a 256x256 color gradient, not the cloak screenshot.
- IronHarborMobile PR #6 merge conflicts were resolved in commit `e57cf3a13266dba7a2dcd2298c4309e601955e6c`: retained the product README at root, preserved the upstream VERA20K README separately, and restored translated READMEs from the base branch. GitHub reports the PR mergeable; do not merge the 4,830-file PR without review.
- B105 baseline also incorporates the 13 unique commits from the active Android upstream-native branch via merge commit `5ddf1c3599`.

## Upstream target

- Latest stable upstream release: `v0.4.8`.
- Latest fetched upstream main: `55e2272b4c5990e6027d9a3bf515f8e7d912ff4d` (2026-12-11).
- B104 manifest records `upstream_sha=ed5df40ea7eae9464f229995efb8ecd150ad942c`; this is a manifest sync target and must be checked against actual ancestry before reuse.
- Relevant upstream leads #6056, #5823 and #5747 are merged; audit their current equivalents and all post-target commits.

## Current status

- No B105 CI run is active or dispatched.
- B105 version target: versionCode 314, unless already used.
- Next: integrate `origin/main` at `55e2272b4c...`, resolve architecture conflicts without losing B104 Android functionality, then audit rendering and diagnostics pipelines.
- Watch Guard source now reconciles queued/running jobs and its instructions require a direct GitHub status query when registry evidence is stale. Use the existing watcher; no duplicate service.

## Completion ledger

- [ ] Latest upstream integration and omissions documented.
- [ ] Cloak/submerged rendering behavior traced and compared to original.
- [ ] Diagnostics sharing repaired; persistent ZIP export added.
- [ ] Focused Kotlin/Rust/GPU regression tests pass.
- [ ] Performance comparison against B104 documented.
- [ ] Signed B105 candidate (versionCode 314) published to testing and independently verified.
- [ ] Official promotion remains byte-identical and waits for user/device approval.
