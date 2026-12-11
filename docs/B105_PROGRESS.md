# B105 development checkpoint

Updated: 2026-12-11

## Release and source baseline

- Working branch: `feature/b105-upstream-cloak-diagnostics`.
- B104 recovery baseline: official tag `android-b104-storage-diagnostics-313`,
  source `e6521445160994feb419f72b435024da2c05dd4f`, APK SHA-256
  `edf805293519cef8c4d40a75b06dd6e66db18d93c75ae44d239bf70d58b96a0a`.
- Integrated upstream main: `51d785d0c14c85cabe0ea613a2fd5dbe03efab8f`, via
  merge commit `c98a5f93e65a165eed28e6e079e04b816ad7e6ef`.
- The current branch includes the extracted app workspace crates. Recent
  Android compatibility fixes preserve the existing touch HUD, control-group
  actions and touch chat. Commit `cc427dee5e` restored JNI access to the existing
  Android touch HUD. Run 48805020384 passed launcher JVM tests and ARM64
  standard/performance preflight against that commit.
- IronHarborMobile PR #6 is open and currently reported mergeable; no merge
  conflict is reported. B104 is already the latest official release. No B105
  artifact has been published.
- No B105 upstream commits have been intentionally omitted yet. The newest
  stable release tag audit and an explicit commit-by-commit omission list still
  need to be recorded before candidate publication.

## Current implementation and evidence

- User data remains rooted at `Documents/RA2Harbor`; game assets remain
  zero-copy under the separately selected GameRoot.
- Diagnostic export has separate share and Save ZIP flows, retained shared
  archives, and coverage for logs, startup evidence, crash-recovery reports and
  opt-in performance CSVs. B105 still needs complete candidate CI and device
  verification of both export paths.
- Android keeps the separate packed-sprite snapshot pass. Cloak, palette,
  packed-material, depth and GPU readback coverage exists in the renderer and
  original-game oracle tree. This does not yet prove the reported Ghost Miner,
  Shadow Tank or submarine pixels on device; no comparison screenshot has been
  supplied in this worktree.
- The ignored GPU replay test
  `retained_mobile_translucency_matches_original_packed_words` is an exact
  ignored-test entry in the Android regression inventory. The 488081 run passed
  it on lavapipe using the host merged path. Commit `b48e31c55a` makes the
  ignored-test runner force the Android split snapshot path; run 48809383354 is
  validating that route. The actual Poco render remains to be checked.
- The connected test device is a Poco X7 Pro (`2412DPC0AG`, Android 17). It
  currently has the B104 APK installed and has not yet been used to validate a
  B105 build.

## CI and Watch Guard

- Failed targeted runs 48792999635 and 48799258881 exposed, respectively,
  stale app-layer APIs and Android input integration errors (`E0502`, `E0277`,
  `E0308`). The corresponding fixes are in commits `1bb38fbef0049ae64f59410c98e07d4ccbab6282`
  and `3b67eb5dc037e9467e0d8e75b0a434b30f5cb8d5`.
- Run 48800878764 failed on private input-module access from Android JNI and stale
  test filters after upstream crate moves. Commit `cc427dee5e` adds the public
  Android touch HUD facade. Run 48805020384 passed those native compilation gates.
- Lightweight checks passed before the current run:
  `python -m tools.group_tests check`,
  `python -m tools.android_ci_matrix validate`, and `git diff --check`.
- Current lightweight CI checks pass for the inventory expansion:
  `python -m unittest tools.test_android_ci_regression` (3 tests),
  `python -m tools.group_tests check`, and
  `python -m tools.android_ci_matrix validate` (78 unique filters + 1 exact
  ignored test across 34 configurations). Exact app-leaf and frontend filters
  were reassigned to their owning upstream workspace crates; this inventory
  Run 48806246930 found the startup-splash tests were owned by app-leaf, not
  app-frontend. Its lavapipe GPU replay passed, but the wrapper double-counted
  the summary embedded in its marker. Commit `7055b83246` fixes ownership and
  summary parsing; run 48808132381 is registered with Watch Guard to revalidate.
- Next: consume the Watch Guard result for 48809383354. If the Android split
  pass and focused configurations pass, dispatch the full signed B105 candidate
  workflow. Publish to `testing` only; verify APK identity,
  certificate, versionCode 314, source SHA, ABI and SHA-256 independently.
  Install that exact APK on the Poco for launch, existing-file access, HUD,
  renderer and diagnostics share/save checks. Leave nightly and official
  releases unchanged pending physical-device approval.
