# Goal: B105 — Upstream Synchronization, Cloak Rendering & Diagnostic Reliability

## 0. Preserve B104 and finalize publication

B104 signed candidate: version 0.4.8, versionCode 313, source `e6521445160994feb419f72b435024da2c05dd4f`, CI run [48725308113](https://github.com/shietgrupe-cpu13/IronHarborMobile/actions/runs/48725308113), package `org.ironharbor.mobile`. Candidate was published to testing and its signature and checksum were verified by the development agent. Device diagnostic sharing remains unreliable.

Development toward B105 is authorized. Preserve B104 as a recovery baseline. Finalize official B104 publication using the exact verified signed APK only if explicit release approval has been provided; otherwise leave official releases unchanged and continue B105 development. No rebuild for promotion. Keep a verified copy of B104 before replacing the testing asset.

Resolve outstanding conflicts in IronHarborMobile PR #6 without discarding working changes; preserve the permanent release policy. Read AGENTS.md and latest AndroidDevSkill instructions. This document is a task specification, not the development branch: work on the active integration branch or an appropriate new B105 branch based on the verified baseline.

## 1. Latest upstream synchronization

- Fetch VERA20K release tags and current main, identify newest stable engine revision and subsequent relevant fixes.
- Audit all missing commits, previously cherry-picked changes and duplicated implementations.
- Integrate the latest upstream engine comprehensively, adapting to the new workspace crate architecture rather than reverting it.
- Freeze and record the exact upstream target SHA; document changes not integrated and reasons.
- Preserve native upstream interface, direct game-folder access without automatic duplication, RA2Harbor directories, mod discovery and compatibility, Vulkan and supported fallback backends, touch controls, Android lifecycle, diagnostics, performance recording, existing Android optimizations, application identity and signing.
- Do not silently replace working Android functionality with desktop assumptions.

## 2. Cloaked and submerged unit rendering

The user reports the Mental Omega Epsilon Ghost Miner as a pale grey translucent silhouette; submersible units exhibit the same issue. Use the supplied screenshot when available locally. This is a shared rendering hypothesis, not a confirmed mod-specific or GPU-specific root cause. Compare against original gameplay before deciding what is incorrect.

Investigate existing source owners (adapt paths after upstream refactors):

- `src/render/draw_state.rs`
- `src/render/sprite_voxel_shader.wgsl`
- `src/render/terrain_packed.wgsl`
- `src/render/terrain_packed.rs`
- `src/render/terrain_packed_voxel.wgsl`
- `src/app/presentation/render/draw_plan_lowering.rs`
- `src/app/presentation/render/merge_passes.rs`
- `src/app/presentation/render/packed_material_gpu_tests.rs`

Research upstream PRs [#6056](https://github.com/YuriPlanet/vera20k/pull/6056), [#5823](https://github.com/YuriPlanet/vera20k/pull/5823), [#5747](https://github.com/YuriPlanet/vera20k/pull/5747) and [native voxel cloak ripple implementation](https://github.com/YuriPlanet/vera20k/commit/3e3fa25d43295029558ea09532b83a79a9259d4e). These are leads, not proven fixes for the reported symptom.

Use original Yuri's Revenge as authoritative visual reference. Consult:
- `tools/procedural_drawing_oracle/translucent_blitter_a.md`
- `tools/procedural_drawing_oracle/translucent_blitter_a.json`

Trace the complete pipeline: cloak runtime state, observer-specific visibility, native visual character, translucency selector, palette lookup, voxel/SHP material selection, RGB565 composition, destination/background sampling and warp displacement, depth testing, hull/turret/barrel composition and final GPU pixels.

Determine whether the issue originates in shared engine behavior, mod palette handling, packed rendering transactions or Android-specific GPU behavior. Use headless IDA Pro/Ghidra and Capstone against local retail executable when additional native evidence is required. Do not invent effects, implement arbitrary transparency or hardcode individual unit names.

## 3. Repair diagnostic export and sharing

B104 signed candidate can initiate sharing, but Google Drive reports "Can't upload this file"; the attempted upload subsequently disappears from history and no fresh archive arrives in IHLOGS. The cause is not confirmed. Investigate the full Android export lifecycle and distinguish sender faults from receiver/network failures.

Inspect DiagnosticLogArchive.java, IronHarborBridge.kt, IronHarborSettingsDialog.kt, SharedDataStorage.kt, AndroidManifest.xml, FileProvider configuration, native JNI integration, temporary archive storage and cleanup.

Verify:
- ZIP completion before sharing, central directory, CRC integrity, nonzero size, correct filename/extension and application/zip MIME.
- Readable content:// URI, FileProvider paths, FLAG_GRANT_READ_URI_PERMISSION, ClipData and ACTION_SEND compatibility.
- ContentResolver access by external receivers; OpenableColumns.DISPLAY_NAME and SIZE.
- Archive lifetime during activity pause, backgrounding, recreation, process death and asynchronous uploads.
- Whether cleanup, replacement or access revocation occurs before the receiver finishes reading.

Implement two independent export options:

**A. Share diagnostics:** native share sheet, independently readable archive, Google Drive/Quick Share/standard receivers. Do not prematurely delete temporary shared files. Use bounded retention with safe cleanup.

**B. Save diagnostics ZIP:** use system document picker for persistent user-accessible output; display actual filename, location and size; allow manual upload via file manager if sharing fails. Handle cancellation and errors correctly.

Distinguish successful archive creation, share dispatch and confirmed delivery; never claim an external upload succeeded without evidence. Maintain session-specific evidence and distinguish historical crashes from current failures.

Add tests for ZIP integrity, URI permissions, file lifetime, repeat sharing, save/cancellation and receiver read access; perform a real device test using both export paths when available.

## 4. Additional IHLOGS investigation

Use the latest available B104 diagnostics as an evidence baseline. Investigate map-picture helper termination under memory pressure, unknown Ares armor warnings, terrain resolution warnings, unrenderable sprite keys, and Mental Omega startup catalog/rules overhead. Check upstream fixes before duplicating implementations. Distinguish intentional helper self-termination from crashes and Android memory-pressure kills. Prioritize confirmed functional failures over speculative optimization.

## 5. Required rendering and device validation

Test:
- Mental Omega Ghost Miner and Shadow Tank (verify actual unit identifiers from the installed mod).
- Vanilla Yuri's Revenge submarines and Boomers.
- Cloaked SHP infantry and voxel vehicles.
- Cloaking and decloaking transitions.
- Friendly, allied, enemy and sensor-detected visibility.
- Multiple zoom levels, resolutions, land and water backgrounds.
- Vulkan and supported OpenGL compatibility paths.

Compare equivalent original gameplay screenshots and rendered pixels. Explicitly execute relevant ignored GPU regression tests using suitable Vulkan or software GPU environment; report any skips honestly. Validate Android on Poco X7 Pro when available. Preserve targeting, sensors, radar, selection, simulation determinism and multiplayer behavior. Do not change simulation to fix presentation.

## 6. Performance requirements

Avoid per-unit full-screen framebuffer copies, blocking GPU readbacks in ordinary gameplay, unnecessary synchronization, allocations, duplicate asset loading and extra passes. Reuse packed rendering infrastructure.

Benchmark ordinary gameplay, large battles, many cloaked units, submarine-heavy naval battles, Mental Omega startup, CPU/GPU frame times, memory and map-picture generation against B104 under equivalent settings. Investigate regressions with measured evidence.

## 7. Available local tools

Use existing IDA Pro headless, Ghidra, Capstone, Android SDK/ADB, rclone, Python and GitHub CLI. Discover exact paths from the local agent/tool inventory; keep development workspaces and temporary development outputs on E: as previously instructed. Do not publish proprietary retail executables, game assets, private research documents, credentials, signing keys, device logs containing private information or local tool inventory.

## 8. CI execution and monitoring

Use GitHub Actions for heavy compilation and validation.
- Maximize independent runner utilization and parallelize Rust regression groups, JVM tests, native preflight and independent compile targets.
- Preserve SCCache and exact-result caching; reuse artifacts only for matching source/configuration/toolchain identity; fall back to fresh validation when evidence is invalid.
- Avoid redundant builds and unnecessary serialization; minimize AI token waste, not runner utilization.

Use existing Watch Guard. Monitor queued AND running jobs. If registry stale, inconsistent or incomplete, query GitHub directly and reconcile. A healthy heartbeat is not proof of fresh workflow status. Retain the corrected watchdog policy in AndroidDevSkill. Do not spend this cycle redesigning the orchestrator or assume interactive continuation works.

## 9. Permanent release policy

**BUILD ONCE. TEST ONCE. PROMOTE IDENTICAL BYTES.**

- Default testing candidates are signed release APKs, not debug APKs.
- Preserve `org.ironharbor.mobile`, official signing certificate and runtime-selectable diagnostics.
- Build B105 with versionCode 314, or next available code if already used.
- Automatically publish the validated signed candidate to testing.
- Download and independently verify APK signature, package, versionCode, ABI, embedded source revision and SHA-256; match release asset digest and manifest.
- Keep nightly and official releases unchanged until physical-device approval.
- After approval promote identical bytes without recompilation, repackaging or resigning.
- Never dispatch another compilation workflow solely to publish a validated candidate.

## 10. Autonomous execution

Maintain persistent B105 progress record: upstream SHA, branch, resolved conflicts, outstanding issues, native evidence, test results, active CI IDs, published artifacts, APK verification and next actionable task.

Continue through research, implementation, tests, CI and testing publication. Do not stop at workflow dispatch or claim completion from compilation alone. If interactive continuation is unavailable, preserve an actionable checkpoint. Only request intervention for genuine blockers, required physical-device actions or official approval.

## Definition of done

- [ ] Latest targeted upstream engine integrated; omitted changes documented.
- [ ] Android-specific functionality intact.
- [ ] Cloak/submerged rendering verified against native behavior.
- [ ] Valid diagnostic archives generated and accessible.
- [ ] Diagnostic sharing lifecycle addressed and persistent manual export available.
- [ ] Required regression and GPU tests pass (report limitations explicitly).
- [ ] Performance regressions investigated.
- [ ] Signed B105 candidate published to testing.
- [ ] Published APK identity and integrity independently verified.
- [ ] Promotion requires no rebuild; official publication awaits approval.

Proceed with evidence-driven development and complete every achievable requirement. Do not confuse CI-complete candidate status with physical-device validation or release approval.


## 11. Native mobile shortcut rail (user-requested B105 UX addition)

Implement an optional Eendor-style, vertically scrollable shortcut-key rail inside
IronHarborMobile. This is a native Android HUD feature, not a WebView, HTML
runtime, separate launcher or replacement for the existing floating HUD.

### User-facing behavior

- A narrow rail labelled \`SKEYS\` appears at the screen edge during gameplay.
- Each tile displays only the compact shortcut token, with no explanatory
  description, subtitle, group name or second line. Examples: \`C1\` through
  \`C10\`, \`Q\`, \`W\`, \`E\`, \`R\`, \`T\`, \`FATTACK\`, \`HOLD\`, \`STOP\`,
  \`GUARD\`, \`DEPLOY\`, \`BASE\`.
- The list scrolls vertically. Users can choose which registered commands
  appear and reorder them. Do not impose an arbitrary small pin limit; the
  limit is the actual supported command catalog.
- A small edge tab collapses and restores the entire rail. Hiding the rail must
  not clear its command selection, order, appearance or zoom preferences.
- Do not put the old \`HUD\`, \`SET 1\` or \`SET 2\` controls inside this drawer.
  Preserve their existing behavior elsewhere in the current HUD unless a
  separate approved change is required.
- C1-C10 remain the existing control-group actions, not newly invented
  shortcuts. Other rail entries must route to their actual registered engine
  action/key/modifier behavior. In particular, Force Fire must preserve the
  existing held-modifier/target-tap interaction rather than sending an
  isolated Ctrl keystroke.

### Existing in-game settings integration

The existing \`IronHarborSettingsDialog\` is already documented in
\`IronHarborSettingsDialog.kt\` as reachable through both
\`Experimental -> IronHarbor Settings\` and in-game
\`Game Controls -> IronHarbor Settings\`. Extend this existing settings surface;
do not create a duplicate settings activity or a parallel options page.

Under its existing Floating HUD section, add:

- \`Enable Scrollable Shortcut Rail\` toggle (default OFF to preserve the
  current HUD for existing users).
- Shortcut selection and ordering editor.
- Rail placement/edge selection only if it can be integrated without
  overlapping existing HUD placement controls.
- Style settings: panel, header, tile, key text/accent, text and border colors.
- Rail opacity.
- \`Shortcut Key Zoom\` control.

### Zoom semantics — important

Zoom changes only the shortcut tile's visual scale (tile height and key glyph
size). It must NOT change the rail's configured width, viewport height,
screen anchor, or overall footprint. At normal zoom more keys are visible; at
higher zoom each tile is larger and fewer keys fit in the same fixed viewport.
The remainder stays accessible by scrolling. Persist the zoom value.

### Architecture and compatibility

- Extend the existing Android shell components:
  \`TouchHudSettings.kt\`, \`TouchHudOverlay.kt\`,
  \`TouchHudLayoutEditor.kt\`, and \`IronHarborSettingsDialog.kt\`.
  Follow the existing overlay attachment/lifecycle and game input bridge.
- Reuse the existing \`iron_harbor_controls\` preferences and
  \`IronHarborHudCommands\` / existing native command queue. Do not create a
  second dispatcher or bypass the existing frame dispatcher.
- Keep the current free-position floating HUD available. The shortcut rail is
  an additional optional presentation mode and must not break existing
  layouts, control sets, key mappings, touch gestures, or per-button settings.
- Persist enabled state, visible command IDs, ordering, appearance colors,
  opacity, zoom and collapsed state. Include these fields in the existing
  layout backup with a forward format-version update and backward-compatible
  import of versions 1-5.
- The rail must not intercept gameplay touches outside its own bounds. Scroll
  gestures inside the rail must not pan the battlefield. Handle multi-touch,
  system bars, cutouts, orientation changes and lifecycle loss safely; release
  held modifiers when the rail is hidden or the activity loses focus.
- Add tests for command catalog filtering/order, toggle state, zoom geometry
  with invariant rail bounds, appearance persistence, backup migration,
  collapse/restore, scroll hit testing, command dispatch and held-input cleanup.
- Validate with GitHub Actions: focused Android JVM tests, launcher/app-input
  regressions, ARM64 compile preflight, then the appropriate signed testing
  candidate only after the full required validation. Perform physical-device
  verification on the Poco X7 Pro when available.
- Do not mark this item complete from an HTML prototype or screenshot. The
  reference prototype is
  [docs/ironharbor-shortcut-rail.html](https://github.com/shietgrupe-cpu13/IronHarborMobile/blob/feature/b105-upstream-cloak-diagnostics/docs/ironharbor-shortcut-rail.html).

### Definition of done additions

- [ ] Native SKEYS shortcut rail is available as an optional in-game HUD mode.
- [ ] The existing IronHarbor Settings entry in Game Controls exposes its
      enable/disable toggle and shortcut/style controls.
- [ ] Shortcut tiles show only compact key tokens; the rail has no HUD/SET
      selector buttons or descriptions.
- [ ] Fixed rail bounds with independently adjustable key zoom; larger zoom
      reduces the number of visible keys without removing scroll access.
- [ ] Colors and opacity are user-adjustable and persistent.
- [ ] Existing HUD controls, C1-C10 behavior, SET1/SET2, bindings, touch
      gestures and older layout backups remain compatible.
- [ ] Native automated tests and Android device validation pass.
