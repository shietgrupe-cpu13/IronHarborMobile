# IronHarborMobile — Selective Vera20k upstream integration

Status: approved implementation handoff, 55 selected items (06–60); no implementation or performance claims yet.
Repositories: `shietgrupe-cpu13/IronHarborMobile` (fork), `YuriPlanet/vera20k` (upstream).
Reviewed references: upstream `75db7bc4e446b5e8a269861a46689863230a5d9e`; fork `052949d91111e1a72aa4c6f9102a9e06c9fb7123`; successful B75 development CI run [46908275555](https://github.com/shietgrupe-cpu13/IronHarborMobile/actions/runs/46908275555). Refresh references before implementation.

## 1. Investigation and integration strategy

- Read AGENTS.md, inspect all fork branches, recent commits, workflows, releases, docs, and prior upstream conflict resolutions. Compare upstream changes against actual source, not just Git ancestry; detect equivalent or superseded patches.
- Verify the newest appropriate android-new baseline; create a recoverable backup and a separate integration branch. Do not modify the stable branch until validation.
- Build a dependency graph for the approved items. Integrate coherent small batches with focused regressions. Architectural dependencies may require reordering the phases below. Do not blindly merge upstream/main or silently add unrelated features.
- Treat refactors as refactors, not necessarily behavioral fixes or speedups. Check actual diffs, prerequisite commits and upstream tests; the supplied references are anchors, not an exhaustive commit manifest.
- Read the resolution/upscaling handoff on feature/android-render-resolution-upscaling. Preserve future compatibility; do not implement unrelated upscaling as part of this task.

## 2. Approved scope — all 55 items

### A. Android platform

- [ ] 06. Stylus input improvements.
- [ ] 07. Android lifecycle improvements.
- [ ] 08. Android map picture service.

Preserve touch controls, gestures, camera movement, launcher, game and configuration paths, and current map previews. Avoid duplicate lifecycle callbacks and competing input handlers. Review upstream map-picture JNI/Cargo dependencies and fork-specific caches.

### B. Engine and gameplay

- [ ] 09. Projectile duplicate ID crash fix (50e0ffc2; PR #5539).
- [ ] 10. Bridge demolition navigation fix (75db7bc4 / d7daacc4; PR #5562).
- [ ] 11. Death-weapon blast handling.
- [ ] 12. Superweapon aircraft handling.
- [ ] 13. Cargo destruction handling.
- [ ] 14. MCV deployment corrections.
- [ ] 15. Building firing corrections.
- [ ] 16. Harvester mission processing refactor.
- [ ] 17. EMP cannon firing corrections.
- [ ] 18. Ares tunnel handling corrections.

Relevant anchors: PRs #5547, #5554 (f259cf76), #5560 (98940d84, e332653e), #5527 (9acb39e3). Confirm exact scope and dependencies. Preserve RNG and event order, stable IDs, simulation determinism, native behavior, navigation caching, overlay finalization and multiplayer synchronization. Ensure bridge notifications do not reintroduce redundant rebuilds. Add fail-first regression tests.

### C. NPatch/NPExt compatibility

Review PR #5551 (eb5589f0) and associated commits, including:

- [ ] 19. Sensor array detection corrections (784ea77d).
- [ ] 20. Aircraft parasite ejection fix (724bab03).
- [ ] 21. Secondary weapon radiation beam fix (562282a3).
- [ ] 22. War factory vehicle exit fix (a1e24652).
- [ ] 23. Mind-controlled building capture fix (3c746153, 2caf53d5).
- [ ] 24. Infantry radiation death fix (6e64370b).
- [ ] 25. Weapon burst parity fix (4d5af600).
- [ ] 26. Submerged unit targeting fix (1159ebcd).
- [ ] 27. Garrison kill bounty fix (0f5663d2).
- [ ] 28. Crashing aircraft targeting and firing fix (a6556312).
- [ ] 29. Non-primary suicide weapon fix (30385c28).
- [ ] 30. Industrial plant organic vehicle fix (b97817b6).
- [ ] 31. Spawned aircraft selection fix (048e6a51).
- [ ] 32. Target immunity and attack cursor fix (f70baff0).
- [ ] 33. Infantry pip frame corrections (8d9f7b27).

Preserve NPatch/NPExt, Ares and Phobos feature gates. Keep vanilla behavior unchanged except verified stock corrections. Validate mod rules, state hashes and snapshot migrations; preserve old-save fixtures.

### D. Graphics and rendering

- [ ] 34. Ares disappearing Firestorm wall fix (d4e65024).
- [ ] 35. Ares trench sprite rendering fix (32147fdd).
- [ ] 36. Building construction animation frame fix (ddb05e9c).
- [ ] 37. HD art sidebar smoothing changes (1fb03319).
- [ ] 38. Fullscreen startup splash centering (c9ed1608).
- [ ] 39. Renderer ownership refactor (PR #5550, 65768878; 95 files in reviewed merge).

Preserve atlas worker decoding, texture caching, GPU resource reuse, batching, render order, transparency, shadows, Android frame pacing and future custom resolution/FSR 1/SGSR compatibility. Audit memory overhead of additional sprite frames. Do not replace the renderer wholesale.

### E. Architecture, performance and diagnostics

- [ ] 40. Simulation thread CPU measurement (0b46b2d3).
- [ ] 41. Performance overlay improvements.
- [ ] 42. Diagnostics ownership refactor (PR #5542, 844f8b8b).
- [ ] 43. Simulation ownership refactors.
- [ ] 44. Removal of unnecessary global state (including PRs #5553, #5559).
- [ ] 45. Rust compiler cache disk management (04005fe7).

Map ownership dependencies, including client startup, platform, renderer, diagnostics, audio, strings and simulation. Preserve the fork's architecture guards where applicable. Examine allocations, clones, lock contention, cache invalidation, GPU uploads, per-frame work and CPU instrumentation overhead. No unsupported FPS claims.

### F. Audio and interface

- [ ] 46. Audio ownership refactor (PR #5548, 2a8931ce).
- [ ] 47. Interface sound handling refactor (9d86bbee; PR #5544).
- [ ] 48. Audio startup and restore mute handling (12c19dd8).
- [ ] 49. Keyboard description text wrapping (0724252f).
- [ ] 50. String table ownership refactor (2a0ea5d1; PR #5552).

Preserve custom music selector, imported tracks, playback controls, Mental Omega soundtrack handling, audio configuration, SFX and lifecycle. Investigate existing distortion and playback problems, but mark untested fixes as unverified.

### G. Additional features and compatibility

- [ ] 51. Concurrent Lightning Storms (6f43409f; optional INI LightningStormMaxConcurrent=1..20, default 1).
- [ ] 52. Required save-game migration updates.
- [ ] 53. Save compression changes.
- [ ] 54. Replay video recording.
- [ ] 55. Campaign movie subtitles.
- [ ] 56. Campaign briefing diagnostics (f74895ff).
- [ ] 57. Vera Online direct login (a24bcf17).
- [ ] 58. Browser gateway WebSocket security update (94c355f4, ws 8.23.0 in reviewed revision; verify current advisories and dependency constraints).
- [ ] 59. Relay panic prevention (f1c87a2e).
- [ ] 60. Upstream v0.4.5 version synchronization (fe4fbf20; PR #5557).

Identify exact commits for unpinned items using upstream history and source diffs. Keep optional recording disabled by default, with no needless overhead when off; investigate Android encoder support, memory/storage bounds and capability fallback. Preserve save migration, compression, replay determinism and network compatibility. Keep IronHarborMobile branding, independent build labels, persistent signing and increasing Android versionCode; track upstream version separately if necessary. Do not deploy external gateway or relay infrastructure without authorization.

## 3. Explicit exclusions (01–05)

- Android ZIP game import.
- ZIP import progress by bytes.
- ZIP import cancellation improvements.
- ZIP import abandoned-directory cleanup.
- Upstream mobile touch HUD replacement.

If approved changes depend on excluded code, isolate the smallest necessary shared dependency without exposing excluded functionality. Document the dependency and rationale. Never replace existing controls.

## 4. Mandatory preservation requirements

Preserve existing touch controls and camera gestures, launcher and branding, Mental Omega and other supported mods, custom music, map previews, game-directory and config structure, B75 performance optimizations, atlas worker decoding, asset-loading improvements, sparse engine storage, overlay finalization coalescing, navigation and pathfinding improvements, AI automation/scheduling, low-end Android support, vanilla YR fidelity, campaigns/skirmish/LAN/multiplayer, save compatibility and Android signing/update compatibility.

Inspect both implementations during conflicts; never indiscriminately take upstream or fork versions. Preserve attribution and applicable license obligations.

## 5. GitHub Actions only for builds and tests

Local operations are limited to necessary file retrieval, source inspection, editing, Git operations and non-build preparation. Use GitHub Actions exclusively for compilation, automated regression tests, native ARM64 builds, APK packaging and CI verification.

Inspect and adapt .github/workflows/sync-upstream-android.yml. Existing scheduled sync attempts a full merge; prevent candidate jobs from silently merging upstream or promoting an unverified candidate. Use the existing perf/no-auto-merge path as appropriate, verifying branch and publish behavior. Freeze source SHAs and preserve a recoverable baseline.

Use optimized ARM64 shipping profiles, pinned tools, compiler caches, focused fail-first regression tests for every batch, full relevant regressions before promotion, APK signer/alignment/hash verification, downloadable diagnostic artifacts and clear CI summaries. Keep existing build secrets private. Inspect actual failures, fix them and rerun relevant jobs. Never weaken tests to obtain green CI. Preserve signed update compatibility and increment versionCode appropriately.

## 6. Performance and functional validation

Compare candidate against exact B75 baseline using identical device, maps, mods, AI counts, settings and scenarios. Capture average FPS, 1% lows, p95/p99 frame times, simulation TPS/tick duration, main/simulation CPU, GPU time, peak/sustained memory, atlas allocation/upload stalls, navigation rebuild count/duration, asset/mod load times, audio underruns, APK size, startup time, and battery/thermal measurements where available.

Exercise vanilla YR, Mental Omega, large maps, heavy battles, multiple AI opponents, extended sessions, campaigns, save migration, LAN/network determinism, map previews, music, touch/stylus, pause/resume and Android lifecycle. Compare against baseline for correctness and regressions. Do not equate host tests or compilation with Android performance. If device testing is unavailable, explicitly mark it pending and produce a user verification checklist. Do not promote changes with unresolved critical regressions.

## 7. Integration tracker

Create a separate Markdown tracker in the repository with all 55 approved IDs, upstream SHA/PR, dependencies, existing equivalents, affected files, conflict decisions, status, test/CI evidence, performance implications and remaining verification. Statuses: pending, investigating, already implemented, integrated, adapted, blocked, CI verified, device verified. Track evidence separately from implementation status; record exact blockers and continue independent work. Do not silently drop approved items or present untested behavior as verified.

## 8. Execution and deliverables

This is an actual implementation task, not merely research or documentation. Proceed autonomously in dependency order through all selected changes; commit coherent batches with recoverable checkpoints. Deliver:

1. Updated 55-item tracker.
2. Actual source implementations and regression tests.
3. GitHub Actions validation and run links.
4. Installable ARM64 diagnostic APK and hashes.
5. Updated build label/versionCode with signing compatibility.
6. Detailed changelog and exact integrated SHAs.
7. Performance comparison report, with measurements or explicit pending status.
8. Known issues and blockers.
9. Numbered on-device user verification checklist.
10. Final counts of implemented, already-present, blocked and pending-verification items.

Primary objective: modernize IronHarborMobile with the approved Vera20k changes while preserving the fork's Android identity, controls, gameplay fidelity, optimizations and performance. Do not stop after creating the plan.
