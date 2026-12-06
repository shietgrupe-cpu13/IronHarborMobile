# IronHarbor Android nightly releases

## Default candidate distribution

When an IronHarbor Android candidate has passed its applicable GitHub Actions
validation, publish it as a GitHub prerelease so it is available for owner device
testing. Attach the exact CI APK, its SHA-256 file, and the build manifest. Keep
device-test status distinct from CI results in the release notes. This default
does not authorize a stable release, a merge into `android-new`, or bypassing an
explicit release-blocking requirement.

## B91 — Mod Map Discovery

- Release: [IronHarborMobile B91 — Mod Map Discovery](https://github.com/shietgrupe-cpu13/IronHarborMobile/releases/tag/android-b91-map-discovery-298)
- Direct APK: [IronHarborMobile-B91-MAP-DISCOVERY.apk](https://github.com/shietgrupe-cpu13/IronHarborMobile/releases/download/android-b91-map-discovery-298/IronHarborMobile-B91-MAP-DISCOVERY.apk)
- Version: 0.4.6, version code 298, ARM64
- Source commit: `cf5149fee5682f53c58b5dc973f7552009d43d0e`
- Validation workflow: [47619446210](https://github.com/shietgrupe-cpu13/IronHarborMobile/actions/runs/47619446210)
- Regression workflow: [47618298422](https://github.com/shietgrupe-cpu13/IronHarborMobile/actions/runs/47618298422)
- APK SHA-256: `1199ab945768b649d4d7b39e548afab9f1dede124f072a8cbc9968bb795469ee`
- CI and regression validation passed; device testing is pending.

## B91 follow-up — Mental Omega Skirmish load failure

The 2026-12-06 08:18 UTC device log showed `MPModesMD.ini` and fallback
`MPModes.ini` both producing no usable Skirmish modes. The client-install path
was treating CnCNet `GameModes` labels as native `MPModes` map filters and
returned before the Mental Omega nested catalog could supply scenario rows.
The next candidate routes Mental Omega through its selected native map catalog
and does not cross-filter its native roster with client-only labels. Regression
coverage now uses intentionally different client and native mode labels.
The B92 candidate subsequently passed its CI and regression gates; device retry is pending.

## B92 — Mental Omega Skirmish Fix

- Release channel: public, non-prerelease GitHub release (latest), promoted at the owner's request.

- Release: [IronHarborMobile B92 — Mental Omega Skirmish Fix](https://github.com/shietgrupe-cpu13/IronHarborMobile/releases/tag/android-b92-mo-skirmish-load-299)
- Direct APK: [IronHarborMobile-B92-MO-SKIRMISH-LOAD.apk](https://github.com/shietgrupe-cpu13/IronHarborMobile/releases/download/android-b92-mo-skirmish-load-299/IronHarborMobile-B92-MO-SKIRMISH-LOAD.apk)
- Version: 0.4.6, version code 299, ARM64
- Source commit: `f25290ccc5cdeeba16419d32a96fab31cfad69ca`
- CI workflow: [47628030960](https://github.com/shietgrupe-cpu13/IronHarborMobile/actions/runs/47628030960)
- APK SHA-256: `a6f7a9e765b871f66ae3d0aac5d19e9b54a0a067f5b4eee7c4039f8687454a88`
- Launcher tests, native preflights, regression matrix, ARM64 build, signing, package identity, ABI, native library, and ZIP alignment checks passed. Device testing of Mental Omega Skirmish is pending.

## B92 follow-up — general client mod catalog routing

The newest IHLOGS archive (`10bOuoJIgVZZOsaNTjenFbiH1JTZy-o-T`, 2026-12-06
09:51 UTC) is from RA2XX v1.0.8. It shows the Android client catalog parsed,
then both native mode-roster attempts logged no usable rows; startup also logged
that it could not list Skirmish scenario records. The game exited cleanly before
any scenario load, so these logs do not demonstrate a playable match.

B92's code compared CnCNet client `GameModes` category labels directly with
native `MPModes` filters, and special-cased Mental Omega to bypass that mismatch.
The general follow-up removes the cross-catalog comparison for all client mods
and uses each map's native `[Basic] GameMode` when building scenario records.
Its regression fixture uses unrelated client and native labels. The change
passed on source commit `1edbaf38fc37a1f6305185f86e981968a9ab24c3` in [workflow
47636687998](https://github.com/shietgrupe-cpu13/IronHarborMobile/actions/runs/47636687998):
all 68 filters across 30 package/feature groups passed. The map catalog group
ran 10 tests, including the mismatched-label regression. This validation-only
run did not compile an APK; device retest is pending, and B92 remains the public
release.

## B93 candidate — General client mod catalogs

- Build label: `B93-GENERAL-MOD-CATALOG`; version code 300; ARM64 release profile.
- Version name: 0.4.6.
- Source commit: `24e8eb5e2f4167fdee8407aaad44418ded8409b6`.
- CI workflow: [47639170767](https://github.com/shietgrupe-cpu13/IronHarborMobile/actions/runs/47639170767).
- APK artifact: [IronHarborMobile B93-GENERAL-MOD-CATALOG.apk](https://github.com/shietgrupe-cpu13/IronHarborMobile/actions/runs/47639170767/artifacts/15983044919).
- APK SHA-256: `48b5e625fc395a53df01d049987203bf36218b18b5821a88f58d6912bfb74882`.
- Validation passed: 30 regression groups, five native preflights, launcher JVM tests, both ARM64 native libraries, APK signing, package identity, ABI and ZIP alignment. The downloaded APK hash matches CI metadata.
- Release publication is disabled. Device testing is pending; B92 remains the public release.
