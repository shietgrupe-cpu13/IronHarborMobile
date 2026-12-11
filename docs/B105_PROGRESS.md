# B105 development checkpoint

Updated: 2026-12-12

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
- The upstream audit records stable tag `v0.4.8`, the 268-commit comparison
  through the B105 checkpoint, and all 40 post-cut upstream commits explicitly
  excluded from this release's frozen scope in
  [B105_UPSTREAM_AUDIT.md](B105_UPSTREAM_AUDIT.md).

## Current implementation and evidence

- User data remains rooted at `Documents/RA2Harbor`; game assets remain
  zero-copy under the separately selected GameRoot.
- Diagnostic export has separate share and Save ZIP flows, retained shared
  archives, and coverage for logs, startup evidence, crash-recovery reports and
  opt-in performance CSVs. The chooser now carries the read grant and ClipData
  both on the payload and chooser. Run 48810335316 caught invalid Java method
  chaining because `Intent.setClipData` returns `void`; commit `f627501410`
  fixes it. Focused JVM run 48812212425 is registered; device verification of
  share and Save ZIP remains outstanding.
- Android keeps the separate packed-sprite snapshot pass. Cloak, palette,
  packed-material, depth and GPU readback coverage exists in the renderer and
  original-game oracle tree. This does not yet prove the reported Ghost Miner,
  Shadow Tank or submarine pixels on device; no comparison screenshot has been
  supplied in this worktree.
- The ignored GPU replay test
  `retained_mobile_translucency_matches_original_packed_words` is an exact
  ignored-test entry in the Android regression inventory. The 488081 run passed
  it on lavapipe using the host merged path. Commit `b48e31c55a` makes the
  ignored-test runner force the Android split snapshot path. Run 48809383354
  passed against source `437ee5a30fc599c98ba8c99e54ca105477cf7212`; its
  success requires the exact ignored test to pass under the forced fallback.
  The actual Poco render remains to be checked.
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
  ignored test across 33 configurations). Exact app-leaf and frontend filters
  were reassigned to their owning upstream workspace crates; this inventory
  Run 48806246930 confirmed the startup-splash tests belong to app-leaf and
  proved the ignored GPU replay passes on lavapipe, while exposing a summary
  counter bug. Commit `7055b83246` fixed ownership and parsing; run 48808132381
  passed the corrected app-leaf/frontend/render groups. Its GPU replay used the
  host merged path. Commit `b48e31c55a` forces the Android split snapshot path
  for the exact GPU test; run 48809383354 is validating that route.
- Next: consume the Watch Guard result for 48812212425. If the share-intent JVM
  regression passes, dispatch the full signed B105 candidate workflow. Publish
  to `testing` only; verify APK identity,
  certificate, versionCode 314, source SHA, ABI and SHA-256 independently.
  Install that exact APK on the Poco for launch, existing-file access, HUD,
  renderer and diagnostics share/save checks. Leave nightly and official
  releases unchanged pending physical-device approval.
- Focused Android JVM run 48810335316 validates the chooser URI, MIME type,
  ClipData and read grants for the diagnostics share flow; it is registered with
  Watch Guard against commit `4ec6697a54`.

## Device feedback and corrective candidate

- Signed candidate 314 was published to the `testing` prerelease from source
  `32e5fe5c5a29caa8eeaeee18a4db730e929c8ebb` by run `48813264175`. Its
  downloaded APK was independently checked against the manifest, including
  package `org.ironharbor.mobile`, version `0.4.9` / code 314, official signing
  certificate and SHA-256 `91e7fd90a2bb65e29b040816dae1e20277bfa968d129f00bfa315a85377ba775`.
  It was installed on the Poco X7 Pro. The map rendered and the floating `EDIT`
  / `HUD` controls were visible; this does not establish that the older swipe
  and two-finger cancel gestures remained intact.
- Source comparison against the pre-upstream B104 branch found the regression:
  upstream touch refactoring removed the quick in-game one-finger swipe pan and
  the stationary two-finger right-click action. Those gestures are restored in
  the current working changes, with pinch zoom retained and focused mapper tests
  added.
- Loose map discovery only scanned top-level files from each game folder. It
  now also scans each folder's `Maps/` directory, preserves relative map paths,
  and lets a selected mod's same-path map override the game-folder copy. A
  focused scenario discovery regression test covers this case.
- Corrective candidate is set to versionCode 315 (`B105-TOUCH-MAP-RESTORE`).
  Focused GitHub Actions validation for `vera20k-app-input` and `vera20k-map`
  must pass before the signed candidate workflow is dispatched. Publish only to
  `testing`; keep official and nightly releases unchanged. Physical-device
  validation of swipe, two-finger cancel, mod map load, and diagnostic export
  remains outstanding.

## Focused touch regression correction

- Run `48823078211` failed three touch tests because an immediate first
  movement was classified as a camera pan before UI/select dragging could begin.
  The same run confirmed the map discovery tests and the remaining input tests
  passed.
- Commit `db7457e059ea96e70413cac0acf9c4cc70d18a3c` gives a threshold-crossing
  movement the normal drag behavior immediately, while preserving the existing
  short one-finger swipe pan after 50 ms and before the held-drag timeout. It
  also preserves the original two-finger gesture origin if one finger lifts
  before the survivor moves. A stationary two-finger tap still synthesizes a
  right-click for the game's cancel/context action.
- Focused validation run `48825013900` passed at the exact commit above:
  Android launcher JVM tests, both app-input regression groups, and host/ARM64
  standard and performance native preflights. The map regression passed on the
  preceding run `48823078211`; it is unchanged by the follow-up touch-only
  commit.
- Watch Guard emitted the completion event but left its authoritative status
  at `queued`. GitHub's terminal result was queried once, confirmed successful,
  then reconciled into the locked registry and acknowledged.
- `adb devices -l` reports no connected device. The 315 candidate has not yet
  been built or published; the next build must be the full signed release
  candidate workflow, published to `testing` only.
