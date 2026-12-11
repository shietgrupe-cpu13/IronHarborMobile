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
- The share-intent JVM fix was followed by signed candidate 314 publication in
  run `48813264175`; the candidate's identity and checksum are recorded below.
  The remaining device share/save, HUD, touch, map and renderer checks still
  require an available Android device. The B105 release workflow publishes to
  `testing` only; nightly and official remain unchanged pending owner approval.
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
- Corrective candidate is versionCode 316 (`B105-HUD-COMMAND-MAP`). Publish
  only to `testing`; keep official and nightly releases unchanged.
  Physical-device validation of swipe, two-finger cancel, mod map load, and
  diagnostic export remains outstanding.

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
- Workflow `48826432530` was the first signed versionCode 315 candidate run; it
  failed at Linux audio-header installation and published no APK.
- Full signed release workflow `48826432530` has now been dispatched from
  source `3909328d9346c02d0898d3a86f22706207470430` and registered with Watch
  Guard. It is the first B105 versionCode 315 candidate workflow; nightly and
  official release channels remain untouched.
- The `blitter_a` native reference generator had extra fields after its JSON
  corpus was deliberately compacted; translucent cases also emitted redundant
  `prior_colors` and replay-leaf addresses. The generator now matches the
  committed projection, and both `blitter_a --check` and
  `blitter_a --translucent --check` pass against `E:\RA2 PORT\orig\gamemd.exe`.
  Both checks report native outputs match and write no files; the corpus's
  pixel/depth values were not regenerated. Sidecar hashes now match the exact
  compact JSON payloads.

## Floating HUD command routing

- Watch Guard reported candidate run `48826432530` failed only because the
  Ubuntu audio-header setup ran `apt-get update` against a blocked Microsoft
  package feed (HTTP 403). The required Ubuntu packages were available; the
  workflow now updates only Ubuntu's own apt source list.
- The IronHarborMobile custom floating HUD had been marked as external, which
  intentionally disables VERA's built-in HUD queue. Its buttons therefore
  reached either raw PC key events or no command. They now pass VERA touch-HUD
  command JSON through a bounded JNI queue and the existing frame dispatcher,
  without enabling the built-in HUD layout or changing gameplay touch gestures.
- VERA now resolves PSI Wave, Psychic Reveal, Psychic Dominator and Genetic
  Mutator against the active sidebar's actual special-power sections. Mission
  briefing, selection, orders, base/event, menu and build confirmation use
  engine-owned actions. Focused Kotlin and Rust regressions were added; CI
  validation and the versionCode 316 signed candidate remain pending.

## HUD host-test ownership correction

- Run `48835209059` compiled `vera20k-app-presentation` test-support on Linux
  after the Android-only `mobile_hud` module had been enabled under `cfg(test)`.
  It failed because that module depends on Android/root-only presentation APIs.
  Commit `e03757db1d` restored the Android/wasm module gate while retaining the
  root crate's host-testable external command queue.
- Run `48836764448` confirmed launcher JVM tests and app-input regressions passed
  and the presentation code compiled, but the inventory still requested the
  now-unavailable `mobile_hud` host test. Its pure special-power matcher now
  lives in the host-supported shared HUD transport module, with the focused
  test inventory assigned to `vera20k-app-leaf` (`b9207d597a`). This preserves
  the exact matcher coverage without compiling the Android presentation module
  on Linux.
- `python -m tools.group_tests check` and the targeted Android CI matrix
  validation pass for the corrected inventory. Focused GitHub Actions run
  `48838223986` completed successfully for the app-leaf and presentation groups
  at `b9207d597a`. The full signed versionCode 316 release workflow
  `48840778797` is registered with Watch Guard; its validation and testing-only
  publication are pending. `adb devices -l` currently reports no connected
  device, so physical checks must wait until one is available.
