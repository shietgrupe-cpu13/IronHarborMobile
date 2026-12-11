# B101 upstream-architecture migration

Started 2026-12-09 from the verified B100 baseline. This is a staged migration,
not a finished port.

## Recoverable checkpoints

- B100 baseline: `recovery/b100-baseline-20261209` (`cc6050dfe`), pushed.
- B101 pre-migration branch: `feature/b101-rendering-compat` (`cc6050dfe`),
  pushed.
- Migration branch: `feature/upstream-architecture-migration`, merge commit
  `54b61502b2`.

## Upstream identities

- Engine: YuriPlanet/vera20k `main` `b90d2db765` (357 commits ahead of B100),
  merged into this branch. It includes the modular workspace split
  (`vera20k-util`, `-assets`, `-rules`, `-map`, `-core`, `-i18n`, `-ui`,
  `-audio`, `-render`, `-asset-tools`), automatic regression-group discovery
  and the bot-seat work.
- Shell: YuriPlanet/vera20k-shell `172bfd1` (read for the architecture). The
  engine now keeps only `android/lib_main`, `android/lib_mappic` and
  `src/util/android_*`; Gradle, Kotlin, packaging, signing and app assets belong
  to the shell.

## What the merge preserved

Upstream's crate architecture is adopted. IronHarbor's Android shell
(`android/app`, `android/vera-activity`, Gradle wrapper/settings) is retained in
tree for now so the existing APK pipeline keeps working; it is a staging
arrangement, not the final architecture. JNI libraries stay at the upstream
locations.

Conflict resolutions were semantic, not "ours" wholesale:

- `.gitignore`: kept the IronHarbor shell resource exceptions.
- `AGENTS.md`: kept both upstream's platforms/shells contract and IronHarbor's
  dual rolling-release policy.
- `src/util/mod.rs`: kept `ironharbor_settings`/`ra2_launch` and upstream's
  `kratos_launch`/`lan_network`/`launch_ticket`.
- `src/render/gpu.rs`: kept IronHarbor's separate packed snapshot pass beside
  upstream's current fallback code.
- `src/render/chrome_atlas.rs`: kept the IronHarbor PCX error-detail split,
  exposed across the new crate boundary.
- `src/assets/client_install.rs`: kept IronHarbor's directory-indexed client
  catalog reader, exposed across the new crate boundary.
- `src/map/scenario_sources.rs`: kept both IronHarbor's isolated-map test and
  upstream's official PKT-map tests.
- `src/app/initialize.rs`: kept Android stage timing and upstream's RA2 edition
  comment.
- Options pages: kept IronHarbor Settings and upstream's in-game Experimental
  link; Experimental rows now live in one `experimental_controls` owner with
  the IronHarbor button placed below them.

## IronHarbor customization inventory

| Customization | Current home | Migration state |
| --- | --- | --- |
| Launcher and touch controls | `android/app`, `android/vera-activity`, `android/lib_main` | Shell retained in tree; not yet rebased onto vera20k-shell |
| Android Vulkan compatibility | `src/render`, `android/lib_main` | Preserved through merge; device validation required |
| Session diagnostics and sharing | `src/app/diagnostics`, `android/vera-activity` | Preserved in shell; direct-share improvements still pending |
| Mod discovery/compatibility | `src/assets/client_install.rs`, `src/map/scenario_sources.rs`, `src/app/mods.rs` | Preserved; catalog rejection work still pending |
| Faction flags and loading screens | `src/rules`, `src/render`, `src/app/loading` | Preserved |
| HD map previews | `src/app/map_picture`, `android/lib_mappic` | Preserved; native-context crash still pending |
| Performance optimizations | `src/render`, `src/sim`, shell | Preserved through merge; benchmarks pending |
| Package/signing identity | `android/app/build.gradle.kts`, CI secrets | Preserved |
| Testing/nightly policy | `.github/workflows`, `AGENTS.md` | Preserved; `testing` is automatic, `nightly` promotion-only |

## Post-merge repairs (2026-12-09)

- Crate-boundary visibility: `has_nested_mod_music_asset` and
  `same_country_flag_files` are public only across the crate edges that call
  them; the duplicated `ra2_launch` declaration was removed.
- The regression inventory was re-derived from the split workspace metadata:
  each filter's owning crate and test-group feature, nested `sim` crates
  resolved by owned directory. All 73 filters resolve into 27 groups and
  `tools.group_tests check` passes.
- `overlay_grid` tests are compiled by `vera20k-sim-bridge` (its `sim-bridge`
  group), not `vera20k-sim`; that filter now runs against the right package.
- `util::mod_definition` moved to the assets crate; its callers and filter were
  updated. Audio tests import `vera20k_map`/`vera20k_assets` directly.
- Touch controls are preserved from B100: the merge only added read-only query
  helpers in `touch.rs`. The new upstream lifecycle test was adapted to
  B100's documented quick-swipe camera pan (it expected a drag at zero
  elapsed time); no gesture, HUD, camera, selection, drag or sensitivity logic
  changed. The focused test passes locally.

## Known gaps

- The shell has not yet been fully moved to a vera20k-shell-based project; the
  in-tree shell is a compatibility stage.
- The JNI contract must be reconciled against the shell repository's current
  Kotlin classes.
- The regression filter list and CI matrix must be re-derived from upstream's
  automatic discovery.
- No real-device validation of this merged tree exists.

## Validation

- Upstream builds are validated by upstream CI; this merged tree is not.- A local `cargo check --offline -p vera20k --lib` passed after resolving three
  crate-boundary issues (a duplicated `ra2_launch` module, the
  `has_nested_mod_music_asset` and `same_country_flag_files` helpers now public
  across their real crate edges) and one conflict-resolution brace error.
- Android CI run `48281724105` on `bdd999b0fc`: every regression group,
  launcher JVM test, native preflight and both ARM64 components passed. The
  package job assembled, signed, identity/alignment-verified and uploaded APK
  artifact `16272912479` (`B101-ARCH-MIGRATION`, `versionCode 309`, SHA-256
  `ea6b7ad94f52173f8c417bf1f62f7f2534c4192612c052d3965f9919a38d6ec3`).
  The automatic `testing` publish failed on an unbound `manifest` shell
  variable; that is fixed in the workflow, and the verified APK was applied to
  `testing` manually with the same safety-copy, read-back and prune sequence.
  `nightly` was not touched.
- Final Android CI run `48287450354` on `11c9f66493`: **success**, including
  the automatic `testing` publication. `testing` now holds the verified build
  from that source (`versionCode 309`, APK SHA-256
  `5c70eeb305d30ccc422ab10a5ed50974c59d655fe5cf6635536bd67f00e42002`,
  one APK asset). `nightly` remains B99/307.
- Owner device validation (2026-12-09): passed the checked areas. Cloaked and
  submerged white rendering was explicitly deferred and is **not** claimed
  fixed.
- Promotion: the exact tested `testing` APK
  (`5c70eeb305d30ccc422ab10a5ed50974c59d655fe5cf6635536bd67f00e42002`,
  `versionCode 309`, source `11c9f66493`) was copied to `nightly` under the
  permanent `IronHarborMobile.nightly.apk` name and the tag was moved to the
  source. The manual sequence was used because GitHub only dispatches
  `workflow_dispatch` workflows that exist on the default branch; the
  promotion workflow stays ready for when this branch lands there.
- A release-signed B101 candidate build (run `48290389382`) completed:
  `org.ironharbor.mobile`, `versionCode 309`, APK SHA-256
  `b4c697017811e4ebb007e9f25105e1cf7ba2b8ce6d238970c0467a3172b633ac`, signer
  `7440ad6a732f410f570b55b8d7e0138b0a9ab318ce5553afc02e8e0527ce1711`, kept at
  `E:\Temp\release-b101\IronHarborMobile.release.apk` and CI artifact
  `16278839586`. It is **not** published as a GitHub release yet: test this
  exact release-signed APK on device first.
- Device validation remains the gate for claiming any rendering fix.
