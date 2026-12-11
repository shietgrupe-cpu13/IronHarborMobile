# IronHarborMobile B100 progress (B98 baseline recovery)

Started 2026-12-09. This branch recovers from the owner-verified B98 source
revision instead of continuing B99. Upstream synchronization is frozen: no
VERA20K revision is merged into this branch while it is being validated.

## Branches and preservation

- B98 baseline: `2e3a80ba6cedd574e9dfad60748577f055beebfb` (owner-verified).
- B100 recovery branch: `feature/b100-b98-recovery`, started exactly at B98 in
  worktree `E:\Temp\IH-b100-b98-recovery`.
- Complete B99 line, including the four local B99 commits from 2026-12-09,
  preserved unchanged on `recovery/b99-pre-b100-20261209`
  (`e846dfce7`). Nothing was deleted or force-pushed.
- The B99 source branch `feature/android-upstream-native` and its worktree
  `E:\VERA20K-ANDROID` are untouched.

## Verified B98 baseline

- GitHub repository `shietgrupe-cpu13/IronHarborMobile`.
- Source `2e3a80ba6`; CI run `48084672007` (Android sync/validation/APK).
- APK artifact `16191977527` (`IronHarborMobile B98-UPSTREAM-NATIVE.debug.apk`,
  253,431,981 bytes). The workflow uploads it with `archive: false`, so the raw
  artifact is the APK itself; kept at
  `E:\Temp\b98\IronHarborMobile-B98-UPSTREAM-NATIVE.debug.apk`.
- Metadata read back from that APK: package `org.ironharbor.mobile.debug`,
  versionCode `305`, versionName `0.4.8`, minSdk `26`, targetSdk `36`,
  arm64-v8a. APK SHA-256
  `1e5a6c9bc1232e15c0c63a56d42ec9c31141255c3a80fd47962e158d99b543d0`.
- Signer certificate SHA-256
  `7440ad6a732f410f570b55b8d7e0138b0a9ab318ce5553afc02e8e0527ce1711`
  (same identity as the documented B58/B59 releases). B100 keeps this package
  ID and signing identity.

## B100 build identity

- versionCode `308`: higher than every distributed APK (the newest rolling
  nightly is B99 at `307`; the newest stable Android release is B93 at `300`).
- Build label `B100-UPSTREAM-NATIVE`.
- No stable release and no nightly replacement from this branch until CI and a
  real Android device validation pass.

## Semantic B98 -> B99 comparison

Every net source change of the B99 line was reviewed as a whole diff
(`2e3a80ba6..e846dfce7`), not by commit hash. Restored on B100:

| Change | Why it is kept |
| --- | --- |
| Nightly publish hardening (monotonic guard, upload-before-prune, changelog, read-back verification, asset-name matching, serialized publish) | Explicitly requested; it only changes release automation, not the game. |
| Device diagnostics (packed snapshot pass log, skirmish flag names and atlas misses, client map without native GameMode, map-picture failure names, PCX decode error text) | Explicitly requested; logging only. |
| Skirmish chrome identity includes the Ares country flag set (`same_country_flag_files`) | Investigated against B98: B98 checks only style/wide and computes the flag list after the cache check, so an atlas built before mod Rules are retained can stay vanilla-only. The bug exists in B98; the fix and its regression test are restored. |
| Unknown-country flag fallback (`rani.pcx`) instead of a blank slot | Presentation fix; no hot path. |
| Loading screens: PCX/SHP same-stem fallback, trimmed country file names, and a campaign with missing mod art renders a blank loading frame instead of aborting the load | Custom mod loading screens are a standing priority; the original DrawLoading skips a missing background rather than failing the campaign. Regression tests restored. |
| Mod menu theme fallback when a mod's `INTRO` is silent | Previously validated fork fix (`b0e9ee724`) with its regression test; it only runs at catalog initialization. |

Not restored as B99 state:

- `android/B99_PROGRESS.md` claims are superseded by this document.
- versionCode 306/307 and the B99 build label are replaced by B100/308.
- Nothing else differs: the remaining B99 source changes were diagnostics or
  the above fixes.

The separate packed snapshot pass is **not** a B99 regression: B98 already
contains `separate_packed_snapshot_pass` and the Android separate-pass
selection. B99 only added a log line. On the desktop AMD Vulkan adapter the
packed translucency oracle passes with the separate pass forced, while the 4K
dispatch oracle fails in the ordinary merged path too, so it is pre-existing
and not evidence about the Android split. Real Android device evidence is still
required for the white cloak/submerge symptom.

## Behavior baseline status

| Area | Established now | Needs device |
| --- | --- | --- |
| APK identity, package, signing | B98 APK read back and verified | B100 APK after CI |
| Startup time / FPS | Only from B98/B99 device logs previously collected; no new measurement | Yes, same device, same map/mod |
| Faction flags | B98 stale-atlas defect confirmed in source; fix restored with test | Yes, custom mod flag visible |
| Mod catalogs | B98 logic retained; client catalog diagnostics restored | Yes, MO/Red Resurrection catalog |
| Map previews | B98 code retained; helper failure logging restored | Yes, HD preview on device |
| Cloaking / submerging | B98 packed path retained; desktop oracle evidence above | Yes, Mali device capture |
| Loading screens | B98 code plus graceful missing-art fallback | Yes, mod campaign screen |

## Dual rolling releases (permanent policy)

- `testing` (fixed tag, fixed asset `IronHarborMobile.testing.apk`) receives
  every verified release-eligible development APK automatically.
- `nightly` (fixed tag, fixed asset `IronHarborMobile.nightly.apk`) only
  receives the exact `testing` APK promoted by the owner after real-device
  validation, through `.github/workflows/promote-android-rolling.yml`; it is
  never rebuilt.
- Both publish paths share the `rolling-publish-<repo>` concurrency group,
  keep the monotonic versionCode/source-date guards, verified safety copy,
  upload-before-prune, SHA-256 and metadata read-back, and keep one APK per
  release.
- Applied immediately without recompilation: the verified B100 APK artifact
  `16250043831` (SHA-256 `e79ef8e3...`) was first published as `testing` at
  `https://github.com/shietgrupe-cpu13/IronHarborMobile/releases/tag/testing`;
  the first automated `testing` run then replaced it with the freshly built
  `0005bf54...` APK from `fe0bdf160`.
  `nightly` still holds the device-validated B99/307 build
  (`IronHarborMobile.B99-UPSTREAM-NATIVE.debug.apk`); its fixed-name asset
  appears at the first approved promotion.
- Policy documented in `AGENTS.md` and in AndroidDevSkill
  `docs/ROLLING_NIGHTLY_RELEASE_POLICY.md` with the updated
  `templates/ROLLING_NIGHTLY_PUBLISH_STEP.yml` and the new
  `templates/ROLLING_PROMOTE_TO_NIGHTLY.yml`.

## Validation

- No heavy local build was run for B100. GitHub Actions is the build owner.
- CI run `48226617853` on `81d546bd8` (workflow_dispatch, no upstream merge):
  all native preflights, launcher JVM tests, every Rust regression group and
  both ARM64 native components (game, mappic) passed. The package job assembled,
  signed, identity/alignment-checked and uploaded the B100 APK
  (`versionCode 308`, artifact `16249511964`,
  `IronHarborMobile B100-UPSTREAM-NATIVE.debug.apk`). The run failed only in
  the automatic nightly step.
- Incident: the nightly step's safety-copy upload used `gh release upload
  "$apk#$pending_name"`, but that rename syntax is only supported by
  `gh release create`. The APK was uploaded under its canonical name, the
  digest lookup for the pending name came back empty, and the step failed
  before replacing the manifest, notes or the declared APK. The public
  `nightly` briefly held an extra, unreferenced B100 APK next to the B99 one;
  that stray asset was removed and the release is back to its exact verified
  B99 state (`versionCode 307`, APK
  `sha256:6d9c2cec306ad3a264157245b78f00af41c6e609766a1d73ad937b53938d34a8`,
  manifest and SHA256SUMS unchanged). The B100 APK from the run remains
  available as the CI artifact above for device testing; no B100 APK is
  published.
- Workflow fixes on this branch: the safety copy and the canonical replacement
  are uploaded from local files with their exact final names, and a new
  `publish_nightly` dispatch input (default false) gates the nightly step for
  manual runs. Push and scheduled runs on the primary branches still publish
  automatically, preserving the rolling-nightly policy.
- Rerun `48230437413` on the workflow fix `5c4d8dfe4`: **success**. Every
  regression group, launcher test, preflight and both ARM64 native components
  passed (the native components restored their exact component caches), the
  package job assembled/signed/verified the APK, and the nightly publish step
  was skipped by the new gate. Verified B100 APK artifact
  `16250043831` (`IronHarborMobile B100-UPSTREAM-NATIVE.debug.apk`,
  `versionCode 308`, SHA-256
  `e79ef8e31d69ce5c425a70cc287e85e4ee4719a1ed9ce8ea08b1410ab3343f8f`); build
  metadata artifact `16250188492` (`source_sha=5c4d8dfe4`, `version_code=308`).
  The public `nightly` is still the verified B99/307 release.
- Run `48239945632` on `d70ea02c5` (first run of the dual policy): every
  validation group and both native components passed, but the automatic
  `testing` publish refused with "The testing manifest has no numeric version
  code". Root cause: the B100 manifest published by hand had CRLF endings, so
  `sed` returned `308\r`. Fixed by stripping `\r` in every rolling manifest
  reader (both workflows and the AndroidDevSkill templates) and re-uploading
  LF metadata. That run replaced no `testing` asset (the guard runs before any
  upload).
- Run `48242579585` on `fe0bdf160`: **success**, including the new automatic
  `testing` publication. `testing` now holds the freshly built B100 APK
  (`IronHarborMobile.testing.apk`, SHA-256
  `0005bf54efce1cdc364f197eade774324b6f7d27055e75d29161f6c2b00c9305`,
  `versionCode 308`, `source_sha=fe0bdf160`), verified from the release asset
  digest and `build-manifest.txt`. `nightly` was not touched (B99/307). The
  release checksum file now names the permanent asset; that naming fix rides
  the next validation run (the digest itself was already verified).
- A real Android device validation (FPS, startup, flags, catalog, previews,
  cloak/submerge, loading screens) of that APK is the remaining gate. After it
  passes, dispatch with `publish_nightly=true` (or publish the validated APK)
  to replace the nightly with B100.
