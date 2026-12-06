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
