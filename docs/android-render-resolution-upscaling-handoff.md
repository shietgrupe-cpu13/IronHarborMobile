# Android render resolution, spatial upscaling and frame pacing — implementation handoff

Status: implementation in progress. The current candidate adds an opt-in fixed tactical raster scale (50–100% in 5% steps), persisted in the engine-owned VERA.INI, plus Original/Nearest/Bilinear selection. Original is the default and retains the native raster path. CI/device validation is pending; this is not evidence of an FPS gain. Custom dimensions, SGSR 1, FSR 1, adaptive scaling and an FPS cap are not implemented or exposed.
Target: IronHarborMobile Android, with desktop/browser builds preserved.
Base reviewed: IronHarborMobile `android-new` at `052949d91111e1a72aa4c6f9102a9e06c9fb7123`; re-check latest refs before writing code. This feature branch intentionally starts from the Android integration line, not upstream/main. Read AGENTS.md and follow its architecture, ownership, validation and attribution rules. The user's Android-specific branch and GitHub Actions requirements take precedence over generic workflow defaults. Do not touch unrelated worktrees or branches.

## 1. Goal and non-goals

Improve actual rendered FPS, frame-time consistency, thermal efficiency and low-end Android compatibility. Give users working resolution presets and custom dimensions, plus optional mobile-friendly spatial upscalers. Preserve vanilla YR gameplay and appearance when disabled, existing controls (do not redesign them), camera behavior, mods, campaigns, audio, LAN, saves, multiplayer determinism, existing optimizations and native rendering defaults. No wholesale renderer rewrite, new standalone Vulkan renderer, engine replacement, or forced upstream merge. Presentation settings must never alter simulation speed, RNG, rules digest, replay semantics or network state. Never advertise generated FPS as real FPS.

## 2. Research evidence and reference implementations

- [RA3-Native revision d9d2280](https://github.com/blackorange-sketch/RA3-Native/tree/d9d2280abac6bcbc948f25fb60ea64a67ff5ade0): [runtime/upscale.h](https://github.com/blackorange-sketch/RA3-Native/blob/d9d2280/runtime/upscale.h) includes GLSL ports of Qualcomm SGSR 1 (one pass, BSD-3-Clause) and AMD FSR 1 (EASU + RCAS, two passes, MIT). [runtime/d3d9_vk.cpp](https://github.com/blackorange-sketch/RA3-Native/blob/d9d2280/runtime/d3d9_vk.cpp) has enterUiPhase(), scaled scene targets, full-size UI composition and bilinear fallback; see around lines 926, 1575, 1648, 1808 and 3085. [LauncherActivity.java](https://github.com/blackorange-sketch/RA3-Native/blob/d9d2280/android/app/src/main/java/org/ra3native/LauncherActivity.java) exposes 100/85/75/67/50% and bilinear/SGSR/FSR. Adapt the architecture, not its D3D9 translation layer or raw Vulkan device ownership. Actual speed on IronHarbor is untested.
- [Vera20k revision eb5589f](https://github.com/YuriPlanet/vera20k/tree/eb5589f033ab13020097218180e9e00189d57c97): [UpscalePass](https://github.com/YuriPlanet/vera20k/blob/eb5589f/src/render/upscale_pass.rs) documents one-pass zoom and match composition at window pixels. IronHarbor has the same fundamental behavior. Existing UpscalePass::present copies pixels; replacing only the shell scaling shader cannot reduce tactical GPU work.
- [AMD FSR 1 reference](https://github.com/GPUOpen-Effects/FidelityFX-FSR): spatial, no motion vectors, no frame history, no ML hardware; EASU reconstructs edges and RCAS sharpens. Preserve license and use correct color domain, boundary handling and reference equations.
- [Qualcomm Snapdragon GSR reference](https://github.com/SnapdragonGameStudios/snapdragon-gsr): benchmark SGSR 1 single-pass spatial path first, on Adreno AND Mali; do not assume Qualcomm branding means Mali is unsupported or that it performs better. SGSR 2 is temporal and not the initial target.
- [AMD FSR 3](https://gpuopen.com/fidelityfx-super-resolution-3/): temporal/frame-generation integration is much more invasive; requires separate feasibility study. Do not ship it in this phase.
- Research limitations: source files were inspected on the cited heads; branch lists and selected alternate branch file trees were checked, not every historical branch's full implementation. No physical-device FPS, thermal, or GPU-compatibility measurements were made.

## 3. Inspect actual ownership and recent development before editing

Compare current `android-new`, `android-development`, `main`, `codex/fps-atlas-worker-decode`, `feature/android-touch-hud`, current Vera20k main, relevant sync branches and CI/release history. Identify newer changes and already implemented features; do not revert or blindly merge them. Check existing performance logs when available. Read AGENTS.md and docs/android.md, docs/zoom-one-pass.md if present.

Likely production entry points (verify active call chains):
- `Cargo.toml`: Rust wgpu 30.0.1 at reviewed revision.
- `src/render/upscale_pass.rs`: ZoomGeometry, shell scaling, composition depth, copy/letterbox; do not confuse shell scaling with tactical render scale.
- `src/render/scaled_copy.rs`, `scaled_copy.wgsl`, `gpu.rs`, `gpu_timer.rs`, `frame_handoff.rs`, `screen_presentation.rs`: reusable scaling, capabilities, timings, surface lifecycle, queue ordering and screen-shake behavior.
- `src/app/frame.rs`, `renderer_state.rs`, `src/app/presentation/render/mod.rs`, `draw_passes.rs`, `merge_passes.rs`, `sidebar_surface.rs`, `tactical_composite.rs`, `render_pose.rs` (verify current paths): trace color/depth, tactical overlays, native packing, shroud, retained composition, cursor, radar and UI layers.
- `src/app/persistence/options_profile.rs`: existing ScreenWidth/ScreenHeight and graphics API owner; 800x600 default. Follow actual profile precedence and Android startup sizing rather than assuming the desktop keys already govern Android render targets.
- `src/app/android_launcher_settings.rs`, `android/src/lib.rs`, `android/app/src/main/java/org/vera20k/LauncherActivity.kt`: existing JNI/persistence bridge. At reviewed head launcher lines 795–797 explicitly say internal scale/FPS/adaptive resolution are not exposed because engine does not consume them.
- `src/app/match_runtime/frame_pacer.rs`, redraw gate, input coordinate conversion tests, Android lifecycle and existing diagnostic facilities: preserve ownership.

## 4. Launcher: Graphics & Performance

Add a dedicated category to the existing launcher using its established styling and localization conventions. No separate app. Settings are applied on next game launch initially; live apply only if lifecycle and safety are demonstrated. Existing installations retain their exact current behavior by default. Expose only settings that really work; stage unfinished items behind developer diagnostics, not inert public UI.

### Resolution dropdown

Device native / Current default; 800x600 (lowest selectable); 960x600; 1024x600; 1024x768; 1066x600; 1280x600; 1280x720; 1280x800; 1366x768; 1600x900; 1920x864; 1920x1080; 2340x1080; 2400x1080; 2560x1440; Custom resolution… .

Custom selection reveals width and height numeric inputs with Apply/Save and Reset; remember last valid custom pair. Reject invalid, zero, negative, noninteger, overflow, below 800x600 and unsupported dimensions. A proposed UI ceiling of 4096x4096 is not a guarantee: enforce GPU limits, checked pixel/byte arithmetic, format capabilities, memory budget and layout constraints; hide or disable unsupported presets. Handle portrait/transient surface sizes safely; do not change Android's system resolution, require root or adb. Use last known good configuration and clearly report fallback. No arbitrary stretched aspect ratio; preserve fit/letterbox by default. If offering device-aspect mode, show resolved dimensions and explain how visible battlefield coverage changes. Preserve camera zoom as its own setting.

### Other controls (enable in stages)

| Setting | Choices |
| --- | --- |
| Upscaler | Original / Off; nearest (pixel-perfect); bilinear; SGSR 1; AMD FSR 1 |
| Internal render scale | 100, 85, 77, 75, 67, 59, 50%; clamp effective source to minimum supported size (target 800x600) and show actual dimensions |
| Sharpening | Optional 0–100 UI mapped to algorithm-specific valid range; only expose if implemented, conservative default; RCAS semantics are not a simple percentage |
| FPS cap | Existing/default or display refresh; 30, 45, 60, 90, 120 where supported; do not change game speed; integrate existing frame pacer |
| Adaptive resolution | Off by default; opt-in after static scaling is verified |
| Frame generation | Not a shipping setting initially |
| Profiles | Compatibility, Performance, Balanced, Quality; custom changes remain visible and editable |

Show physical output, logical game/viewport size, effective tactical render size, algorithm and estimated source pixel reduction separately. Distinguish reducing viewport/FOV from reducing pixel density at constant FOV. Example: 800x600 has 18.5% of the pixels of 2400x1080, not a promise of FPS improvement. Profiles are starting points, not device benchmarks: Compatibility 800x600/nearest/30; Performance 1280x600/SGSR/60; Balanced 1280x720/SGSR/60; Quality device-native/FSR only when scaling is active/appropriate FPS cap. Preserve defaults and provide one-tap reset. Avoid claiming FSR upscales at 1:1; bypass unnecessary passes.

Persist through the existing INI owner/JNI bridge with a single authoritative config; validate both Kotlin and Rust boundaries, ensure unrelated settings survive, and round-trip options. Prefer presentation-only VERA keys for new settings; document actual names and precedence. No gameplay/network changes.

## 5. Rendering implementation

1. Preserve original path as exact bypass when new options are off. Add explicit geometry distinguishing physical surface, logical viewport, source raster extent and destination tactical rect. Reuse inverse transforms for touch coordinates, mouse/cursor, selection, minimap and camera; do not change control gestures.
2. Implement a real lower-resolution tactical color/depth target (not merely a final copy of a full-resolution frame). Keep world camera coverage unchanged in render-scale mode. Maintain depth tests, native color/palette conversions, alpha semantics, voxel ordering, fog/shroud, screen shake and retained composition. Trace existing layer boundaries; if a full native HUD split needs more work, use a clearly labeled bounded intermediate mode rather than silently breaking draw order.
3. Upscale tactical final color (not palette indices or raw depth) into destination at output size; draw native-resolution appropriate UI/selection/text/sidebar/cursor after upscaling when safe. Keep gameplay overlays and hit testing aligned. Menus, movies, loading, pause, screenshots and readbacks must still work. Do not alter unrelated original scaling paths.
4. Implement nearest and bilinear first; retain original pixel appearance where requested. Implement SGSR 1 and FSR 1 EASU + RCAS as optional WGSL render passes (prefer portable shader paths supported by wgpu Vulkan and GLES; no assumption of compute, FP16, or storage formats). Validate math against licensed upstream reference including color space, texel coordinates, edge clamps, alpha handling, flat colors and odd sizes. Retain third-party attribution and licenses in source/distribution. Avoid copying RA3-Native code without verifying its repo-level license.
5. Cache pipelines, bind groups and textures; allocate/reallocate only when geometry/device changes. FSR intermediate must be bounded and reused. No per-frame allocation, readback or blocking GPU synchronization. Preserve frame_handoff order, redraw gate, retained frame lifecycle and suspend/resume/surface loss handling. Use existing wgpu device rather than a second GPU backend.
6. On unsupported features, shader/pipeline failure, allocation failure or invalid config, log reason and fall back to compatible original/bilinear path; avoid repeated retries every frame. No panic on untrusted configuration. Ensure settings OFF incurs no new GPU passes or persistent full-size intermediates.
7. Once static modes are measured, consider adaptive scale: GPU-time-based controller, EWMA/hysteresis, cooldown, bounded scale tiers, slow recovery, no oscillation or reallocating every frame. Freeze during menus/transitions/loading, and do not lower resolution to fix CPU-only bottlenecks. Respect minimum and user's fixed limits.
8. Research frame generation separately. Existing PresentationFrame/RenderPose/tactical cadence/redraw gate may support lightweight visual interpolation, with stable object identity, teleport/death/spawn/camera resets, immutable snapshots and native discrete animation behavior. Never interpolate authoritative gameplay or reveal fogged information. Keep cursor/HUD responsive and independent. Measure latency and artifacts. FSR 2/3, SGSR 2, optical flow and external driver frame-generation are not drop-in solutions. Do not advertise synthetic frames unless implemented, separately counted and physically tested.

## 6. CI, measurement and acceptance

Use GitHub Actions for compilation, focused regression tests, shader validation and ARM64 Android APK build; respect current workflows, signing and artifact privacy. Check existing Android workflow inputs and versionCode logic; bump versionCode for install-over updates. Do not run heavy builds locally unless explicitly authorized; local checkout/file inspection is fine. Follow project test groups and AGENTS.md, including tests that fail before fixes and one release-mode before/after comparison per completed performance chain. Do not start unrelated CI jobs. Preserve desktop and browser compilation according to existing policy. CI success does not prove physical Android rendering, FPS, thermal performance or input behavior.

Compare unchanged baseline, nearest, bilinear, SGSR and FSR with identical map, seed, camera coverage, mods, game speed, backend and test duration. Separate GPU-bound from CPU-bound large battles. Measure real rendered FPS, presented FPS (including repeat/generated counts separately), simulation rate, frame-time p50/p95/p99 and 1% lows, CPU/GPU frame times, upscaler overhead, texture allocation/bytes, uploads, queue stalls, redraw skips and sustained thermal/battery data when physical-device tools support it. GPU timing availability is backend dependent; report unavailable metrics rather than inventing. Include Adreno and Mali, low-end and higher-end Android, Vulkan/GLES where supported. No fixed performance guarantee.

Regression coverage: settings round-trip and invalid fallback; 800x600/custom/native and aspect geometry; inverse input mapping including letterbox; scale-off identical baseline; shader reference/flat color/edge tests; correct palette, terrain, voxels, shadows, fog, selection, radar, HUD and cursor; no stale targets on resize/suspend/resume/device loss; no simulation hash changes; campaigns/mods/LAN unaffected. Avoid unnecessary full suites per project contract.

User verification checklist:
- Existing touch gestures and controls unchanged; touch mapping correct at each tested size.
- Presets and custom settings persist and apply; 800x600 usable; invalid resolution rejected; reset restores original.
- SGSR and FSR render correctly on supported devices; unsupported mode falls back gracefully.
- HUD, radar, text, cursor, selection, fog, shadows and effects correct; no clipping/stretching.
- Real FPS and frame pacing improve where GPU-bound, no unacceptable regressions on CPU-bound battles; log pass costs.
- Mental Omega and other mods, campaigns, LAN, minimize/resume and install-over update still work.

## 7. Delivery order

A. Inspect/reconcile relevant branches without overwriting work; identify actual owners and establish baseline evidence.
B. Functional validated resolution settings + original bypass + low-resolution target geometry and safe coordinate mappings.
C. Nearest/bilinear fallback, then native UI layer separation where safe.
D. SGSR 1 and FSR 1 individually benchmarked, licensed and optional; keep cheaper choice available.
E. FPS cap and adaptive scaling only after measured baseline and static paths; investigate visual interpolation as a separate research/implementation gate.
F. Focused regression tests, CI, signed/versioned APK using existing release policy, concise diagnostics and user checklist.

Use small independently testable commits in this isolated Android feature branch. Do not merge into android-new or upstream automatically. Report exact commits, changed files, CI links, test results, unresolved risks, and physical-device tests still needed. Implement working code, not another planning-only handoff. If a feature proves harmful, retain safe defaults and report evidence before expanding scope.
