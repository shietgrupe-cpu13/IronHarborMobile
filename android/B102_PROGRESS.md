# B102 first-launch setup

Small scope: first-launch game-folder selection only. No launcher UI,
deployment profiles, themes or music manager is restored.

## Implemented from `ac118f2130`

- Canonical config owner in `util::android_storage`: `Config/config.toml` first,
  then legacy root/files configs, migrated without overwriting.
- Profile-aware RA2/YR archive validation (`ra2.mix`, `ra2md.mix`).
- Reuse of completed `ra2-import-*` installations.
- Discovery validates a configured path instead of hiding a valid installation.
- Direct filesystem use only when the path is actually readable; otherwise the
  upstream transactional SAF importer runs.
- Nested tree discovery (two levels, 64 folders) before accepting a SAF folder.
- A copied SAF tree points config at the nested folder that holds the archives.
- All files access is optional; no permission is required for the import path.

## minSdk decision

Current `minSdk` stays 26. Nothing in the B100/B101 diagnostics shows a crash
below Android 10, and the code paths used here are guarded by API checks or
exist in API 26. Raising to 29 would drop working devices without evidence.
Revisit only with a real pre-29 crash report.

## Validation

- Host regression: `cargo test -p vera20k-util --lib android_storage` (9 tests)
  passed.
- Android CI and a real-device first-launch/relaunch test are required before
  claiming the setup works.
