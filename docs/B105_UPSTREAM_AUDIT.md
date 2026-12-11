# B105 upstream audit

Audited 2026-12-11 against the authenticated YuriPlanet/vera20k GitHub API.

## Frozen B105 baseline

- Latest stable upstream release: `v0.4.8` (published 2026-12-10).
- B105 upstream integration checkpoint: 51d785d0c14c85cabe0ea613a2fd5dbe03efab8f (merge commit c98a5f93e65a165eed28e6e079e04b816ad7e6ef). The branch ancestry check confirms the checkpoint is present.
- Upstream comparison `v0.4.8...51d785`: 268 ahead, 0 behind. All commits through the checkpoint are integrated; none in this range were omitted from B105.

## Commits after the B105 upstream cutoff

Upstream main had advanced to 672afc4f3fd022f407029830249894a12b3c0c1c with 40 commits after the B105 checkpoint. These are explicitly outside the frozen B105 scope. Their changed paths were audited: none touch cloak/submerged compositing, diagnostics export, Android storage, or HUD controls. The renderer-related updates concern the Phobos superweapon column, separate from the packed-sprite regression addressed here.

Every post-cut commit, with its upstream subject:

- 3ab12b5b03ab0f856cecb3660fb37e54a1480bb3 â€” feat(phobos): port custom water wakes (post-cut; not part of the B105 source revision).
- e0df77b40ac8f753848013c4de62cc43847b0f56 â€” docs(phobos): correct custom wake source and scope (post-cut; not part of the B105 source revision).
- bc3831f090ba1c8d71f5f94a677e4dc879d0fb5e â€” test(phobos): cover victim Wake.Grapple (post-cut; not part of the B105 source revision).
- dce2ab087dc9c3f8f06b932b15a7154f47321a4c â€” Merge remote-tracking branch 'upstream/main' into feature/phobos-custom-wake (post-cut; not part of the B105 source revision).
- 475887e57c45d1515cd1463b63966b726edcbeb8 â€” Merge pull request #6108 from 1372704087/feature/phobos-custom-wake (post-cut; not part of the B105 source revision).
- 3a4144a5c8e4b39cd31a326ab611af59f39dffcf â€” refactor(launcher): split oversized Rust backend modules and use toml_edit for config.toml (#6084) (post-cut; not part of the B105 source revision).
- 3566ce2d9b299b6c5b897d9e9f3c0ff2913eec50 â€” Keep passive Wasm module triggers from changing the match (#6099) (post-cut; not part of the B105 source revision).
- ce39898d6a595c95be71157f0a3bf0882009e6df â€” Add optional digit grouping for sidebar credits (#6077) (post-cut; not part of the B105 source revision).
- 0adc714af1a5dc9c0fbeb73b09fdd904207d9566 â€” Draw the Phobos superweapon column on screen (#6103) (post-cut; not part of the B105 source revision).
- ffb8d2309ca5ae00deb59171c2567d40750aa92b â€” feat(phobos): enable InfantryAutoDeploy from rules (#6097) (post-cut; not part of the B105 source revision).
- 8d3dc36931ffe687007651ffbc19121ce2334eaf â€” fix(launcher): remove prototype demo fallbacks, Season 4 strings, and fake stats from live Tauri UI (post-cut; not part of the B105 source revision).
- 267549eeda7fe56145f02c8f4ed5990fd9f967db â€” [UI] Left support powers bar: the follow-ups from #5952 (#6083) (post-cut; not part of the B105 source revision).
- b982c69277465bd2077faed53c0762bc29ef9423 â€” fix(architecture): clear the baseline gates (post-cut; not part of the B105 source revision).
- 2b8f80246a6f29886fc4f13177155112be3b6282 â€” Merge remote-tracking branch 'upstream/main' into fix/phobos-veins-weeds-gates (post-cut; not part of the B105 source revision).
- c3b18622ef005c2e23a8641ffeab0fb658822bcc â€” Merge pull request #6109 from YuriPlanet/feature/launcher-remove-hardcoded-ui (post-cut; not part of the B105 source revision).
- 93d055c9319e7df31e9d3dce161050143b3355cd â€” refactor(launcher): unify spawn.ini builder, type Rust-TS IPC, and split regression tests (#6111) (post-cut; not part of the B105 source revision).
- 23abd784f987ca2d0318683188a3a84279a02f02 â€” Merge remote-tracking branch 'upstream/main' into fix/phobos-veins-weeds-gates (post-cut; not part of the B105 source revision).
- 5f200e70e9c952c0bff13bb5050d0fcafcae8d5a â€” feat(phobos): consider techno types as team members (post-cut; not part of the B105 source revision).
- c645cf1433849a2fde464fc47cb6a7e9c4c7b633 â€” feat(phobos): honor DamagedSpeed for Drive and Ship (post-cut; not part of the B105 source revision).
- 1a488333b58004703878fd93758d09feecfe2600 â€” feat(phobos): custom Tunnel travel height and speed (post-cut; not part of the B105 source revision).
- a66abb24c488a89491cd4d04249384cc14272634 â€” Merge pull request #6110 from 1372704087/feature/phobos-damaged-speed (post-cut; not part of the B105 source revision).
- 2691badda372663f4452a569f6f986e32dc29fec â€” Implement Phobos custom explosion behavior (post-cut; not part of the B105 source revision).
- f86cfc8f19db2d795db2ad02b6f62a4f80c97e82 â€” Merge pull request #6115 from 1372704087/feature/phobos-explodes-customization (post-cut; not part of the B105 source revision).
- 87e264334d7fd9d87a829a61a3663e1814323986 â€” feat(launcher): use localized flag-patch VERA Online cover art (post-cut; not part of the B105 source revision).
- 68abc655db101328914cc46ed92a8743c7b844e8 â€” fix(ci,ui): restore main guards/tests, fix Phobos SW column compositing, and apply follow-ups (#6117) (post-cut; not part of the B105 source revision).
- f5b7ea80407ac1a52b4eb1624cba7a38c6f202e9 â€” Merge remote-tracking branch 'upstream/main' into fix/phobos-veins-weeds-gates (post-cut; not part of the B105 source revision).
- be1eb7f77655ac6f0ae6c28c5055432e8607046d â€” Merge pull request #6119 from YuriPlanet/feature/launcher-online-cover-flags (post-cut; not part of the B105 source revision).
- 4c519d0e2f6f768dc994db4361b1c6eabd7cddee â€” test(saves): freeze the considered-as team writer (post-cut; not part of the B105 source revision).
- 75f02487e8b89e3b1d9e1d36df5af7f31ca972a4 â€” feat(phobos): custom paradrop missions (post-cut; not part of the B105 source revision).
- 433727078364b84abd24388208fc5af460794147 â€” docs(phobos): record paradrop residuals (post-cut; not part of the B105 source revision).
- bfc78e1f474ba7f625926c65ca5ca1a8a50e00b5 â€” feat(launcher): auto-detect first-run locale and add all 13 engine languages (#6120) (post-cut; not part of the B105 source revision).
- 10c6cae9248b0116d273557a1adf2e65a9a356d9 â€” feat(cheats): add Superweapons on Demand tab and Instant SW Recharge (#6121) (post-cut; not part of the B105 source revision).
- 01bf4a4a3930a85fe8cf3eb5eedccbcef28a80fb â€” Merge pull request #6114 from 1372704087/fix/phobos-veins-weeds-gates (post-cut; not part of the B105 source revision).
- 9162f586865bb558dd7351a71d804123615707fe â€” Merge upstream/main into feature/phobos-subterranean-travel (post-cut; not part of the B105 source revision).
- 9026421fa541741b8e18b7f7433263b0d879100e â€” Merge pull request #6113 from 1372704087/feature/phobos-paradrop-mission (post-cut; not part of the B105 source revision).
- c18a5646d888bf994548e3f142bcbba1f70fad87 â€” feat(phobos): enable TimerBlinkColorScheme at runtime (post-cut; not part of the B105 source revision).
- 88e5cda1c89a80155f65316f4fe5634d397c0443 â€” test(phobos): cover second timer blink color entry (post-cut; not part of the B105 source revision).
- eecd193e118cada10850e566f7e4b6073f639a16 â€” Merge pull request #6116 from 1372704087/feature/phobos-subterranean-travel (post-cut; not part of the B105 source revision).
- 29319b3a759c2a12f472aabae6a0529cc789f7d8 â€” fix(saves): convert the timer blink colour layout (post-cut; not part of the B105 source revision).
- 672afc4f3fd022f407029830249894a12b3c0c1c â€” Merge pull request #6102 from 1372704087/feature/phobos-timer-blink-color (post-cut; not part of the B105 source revision).


## Current-main delta checked 2026-12-12

Upstream main has advanced to `d8cb0c6eaa3d2e3a09f27ad949e3b44b1a1f8f41`: 76
commits ahead of the B105 checkpoint, 0 behind. The GitHub compare reports 300
changed paths. It does not add a direct Android storage, IHLOGS export, floating
HUD, or cloak-selector/fade fix.

One renderer change is relevant to submerged-unit review and remains outside
the frozen B105 branch: `85ad71301818d69ee56a7d10e15e3c0e55d1d750`
(`fix(render,presentation): align Z-depth callchains for sinking ships, OREGATH,
voxels, and fogged building anims`). It intersects sinking-ship voxel depth with
the retained waterline and adds an ignored GPU occlusion comparison for ordinary
and packed translucent voxel draws. This addresses waterline-clipped depth and
occlusion; it does not change the cloak selector, cloak opacity, or Android
packed snapshot selection. The five later commits through `d8cb0c6e` add planning
destination lines and unrelated Phobos power behavior. They remain outside the
frozen B105 source checkpoint unless a separately reviewed integration updates
that checkpoint and reruns full release validation.

The Android workflow's `workflow_dispatch` path validates a selected feature
branch without merging upstream main or promoting to `android-new`. A B105
testing candidate therefore reflects the exact feature-branch source SHA; the
upstream main SHA is recorded separately by the workflow. Official and nightly
channels remain unchanged.
