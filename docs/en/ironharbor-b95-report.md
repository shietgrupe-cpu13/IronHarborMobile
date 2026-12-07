# IronHarborMobile B95 — IHLOGS Analysis, Upstream Sync & Launcher Redesign Report

**Branch:** `feature/b95-upstream-perf-redesign`  
**Baseline:** `vera20k-fork/feature/b94-session-diagnostics` (`b54503a79`, 72 commits ahead of merge-base `738c7c723`)  
**Upstream Integrated:** `origin/main` (`6b0c584b4ca7269e71dc732ef2916f8ae7bd8c69`, `0.4.8`)  
**Build Metadata:** `org.ironharbor.mobile`, `versionName = 0.4.8`, `versionCode = 302`, `veraBuildLabel = B95-UPSTREAM-PERF-REDESIGN`

---

## 1. IHLOGS Investigation Summary (All 15 Files in `E:\Tools\ironharbor-logs`)

### 5 Full-Diagnostics Archives (Xiaomi `2412DPC0AG`, MediaTek MT6899, Mali-G720 MC7, Android 16 API 36, 2712×1220)
1. **`20261206-112740_full-diagnostics_5`** (`0.4.6 B90-MOD-COMPAT`, code 297): Vanilla YR 30-player skirmish (*Arctic Circle 16*), Vulkan (`Mali-G720 MC7`). Initial SHP atlas: 44,238 sprites / 3 pages / 129 MiB in 2,857.1 ms (`VmHWM` 1,812 MiB, `VmRSS` 1,703 MiB); grew to 67,548 sprites / 4 pages with 10.5–61.0 ms growth stalls; 14–21 render passes/frame; clean exit after 82 s.
2. **`20261206-161806_full-diagnostics_4`** (`0.4.6 B91-MAP-DISCOVERY`, code 298): `mentalomega330mod` (`Mo` profile), Vulkan. **`Android mod client catalog parsed in 51,635 ms`** (51.7 s stall); `MPModesMD.ini` yielded zero usable mode rows; menu-only clean exit.
3. **`20261206-175157_full-diagnostics_3`** (`0.4.6 B92-MO-SKIRMISH-LOAD`, code 299): `ra20xx_v1-0-8-rar-1` (`Yr`), Vulkan. Client catalog parsed in 2,125 ms (~10 s total startup); `MPModesMD.ini` still failed to load mode rows; clean exit.
4. **`20261207-143203_full-diagnostics_2`** (`0.4.6 B94-SESSION-DIAGNOSTICS`, code 301): `ra20xx_v1-0-8-rar-1` (`Yr`, Ares On), 8-player skirmish (*MO: Journey of Egypt*), Vulkan. Startup: `mod_initialization 3,102 ms` (catalog 3,008 ms), `gpu_init 110 ms`, `renderer_pipelines 1,684 ms`, `rules_and_map_catalog_loading 9,527 ms` (885 maps, 9 modes), total **18,665 ms**. Initial SHP atlas: **88,916 sprites / 11 pages / 677 MiB** in 9,997.1 ms; overlay atlas 118.3 MB; **`VmHWM` 3,578 MiB / `VmRSS` 3,331 MiB**; grew to 117,855 sprites / 13 pages (~805 MiB) with up to 66.0 ms main-thread growth stalls; render passes climbed from 11 to **111 render passes in 14 submissions** (Frame 2673).
5. **`20261207-144430_full-diagnostics_1`**: Contains two back-to-back sessions on `ra20xx` (*Journey of Egypt*), Vulkan:
   - Session A (`0.4.6 B94`): `mod_initialization 2,301 ms`, `renderer_pipelines 1,454 ms`, `map_catalog 9,083 ms`, total **16,674 ms**.
   - Session B (`0.4.4 B70`, code 277): Mod resource resolution **78 ms** (catalog 57 ms across 9 unique directories), total **~15 s**; SHP atlas 677 MiB -> 129,165 sprites / 13 pages; up to 78 render passes / 10 submissions; sim thread healthy (`0 of 1024 ticks taken back early`).

### 10 Session Log Snapshots (`20261207-153252_session-*.txt`)
Progressive mirror snapshots of 4 unique `0.4.6 B94` (code 301) sessions on Xiaomi `2412DPC0AG` (Mali-G720 MC7, Vulkan):
- Launcher `p14014` (4 snapshots, init `212 ms`, handoffs at `+3.9 s` and `+203.4 s`).
- Game `p13466` (3 snapshots, full 165.6 s clean exit matching bundle #2).
- Game `p18788` (2 snapshots, second `ra20xx` Vulkan launch ending mid-`renderer_pipelines` at `+2,668 ms`).
- Launcher `p19538` (1 snapshot, header only).

### Infinix X6871 Incident (`scan-results.txt` lines 1–19)
- **Device:** `Infinix/X6871-OP/Infinix-X6871:16/BP2A.250605.031.A3/301550059:user/release-keys` (MediaTek **MT6895**, Mali-G610 MC6, `/vendor/lib64/egl/mt6895/libGLES_mali.so` BuildId `e211b92d170e3a2c3888a904d298596451178b2d`).
- **Symptom:** 6 consecutive deterministic `SIGSEGV` (`SEGV_MAPERR`, `fault addr 0x40`) crashes on `android_main` (`#06 cmpbe_v2_compile_multiple_shaders+2964` in `libGLES_mali.so`, called from `base.apk` pipeline/shader creation).
- **Root-cause vs workaround:** `libGLES_mali.so` is Mali's unified Vulkan+GLES driver DSO; `RendererParts::new(&gpu)` previously ran outside the backend fallback loop, and native `SIGSEGV`s killed `:game` before any Rust error fallback could run. Local `scan-results.txt` lacks the Infinix `ra2.log` renderer lines, so the user's Vulkan -> OpenGL workaround is treated as a successful workaround, not proof of whether `cmpbe_v2_compile_multiple_shaders` was triggered exclusively by SPIR-V/Vulkan.

---

## 2. Confirmed Bottlenecks vs. Hypotheses

### Confirmed
- **30×–40× Mod Client Catalog Regression in `0.4.6` vs `0.4.4 B70`:** `ra20xx` went from `78 ms` (B70) to `2,125–3,102 ms` (B92/B94), and `mentalomega330mod` hit `51,635 ms` (B91), because B70's `case_insensitive_path::Index` was absent after modular migration. **Fixed in B95.**
- **Extreme SHP Atlas Memory on Large Mods:** `ra20xx` allocated 677–805 MiB SHP atlas (`VmHWM 3,578 MiB`) and 118.3 MB overlay atlas. **Mitigated in B95 via upstream `#5780` (512 MiB Android sprite-atlas budget + `mapped_loose`), `#5781` (voxel pose reuse + ground atlas freeing), and `#5779` (`mmap` loose files).**
- **Render Pass & Submission Explosion:** Up to 111 render passes / 14 submissions per frame on `ra20xx` and 66 ms main-thread `entity_atlas_growth` stalls.
- **Mali MT6895 Shader Compiler Crash:** Deterministic `SIGSEGV` at `0x40` in `cmpbe_v2_compile_multiple_shaders`. **Mitigated in B95 via in-process `RendererParts::new` OpenGL ES fallback + cross-launch `RendererCrashGuard` + honest `RENDERER_SELECTION` telemetry.**
- **`mod-start.txt` `os error 38` (`ENOSYS`):** Failed on Android FUSE shared storage. **Fixed in B95 `src/app/mods.rs`.**

### Hypotheses / Pending Device Verification
- Sustained FPS / 1% low / GPU p95 curves (no perf CSVs were included in the 5 diagnostic ZIPs).
- Adreno vs Mali comparison (zero Adreno logs in `E:\Tools\ironharbor-logs`).
- Multi-minute/hour OOM stability on 6–8 GB devices with `#5780` active.

---

## 3. Upstream Sync (`origin/main` `6b0c584b4`) & Conflict Resolution
- Integrated 313+ upstream commits including `wgpu 31.0.1` (`#5715`, `#5727`), `#5780` (Android 512 MiB picture memory budgets), `#5781` (voxel/ground atlas reuse & freeing), `#5779` (`mmap` loose files), `#5770` (fresh-install `app_process` fix), `#5772` (touch pinch zoom on load), `#5685` (task removal on finished match), `#5777`/`#5776` (`libwebp`/AV1), and ~16 ECS parallelization PRs.
- Resolved 9 merge conflicts while preserving 100% of Iron Harbor's Android launcher, Touch HUD overlay, Deployment Profiles, Mod/Map catalogs, Session Diagnostics, and ARM64 build configuration:
  - `Cargo.toml`, `Cargo.lock`, `src/Cargo.toml`, `android/lib_main/Cargo.toml`, `android/lib_mappic/Cargo.toml` (`0.4.8`)
  - `src/app/diagnostics/perf_recorder.rs` & `src/app/frame.rs` (kept B94 opt-in CSV gating + upstream `RenderPerfStats`)
  - `src/app/initialize.rs` (kept `AndroidStartupTimer` + upstream `PhobosSetting` + added `RendererParts` fallback loop)
  - `src/util/config.rs` (kept `Config/config.toml` lookup + upstream `#5770` Android `app_process` guard)

---

## 4. Launcher Redesign & Visual Comparison Notes
- Implemented the **IronHarbor Dynamic Vertical Launcher** from `E:\Downloads\IronHarbor_Launcher_Redesign_Pack.zip` in `LauncherActivity.kt` + `DeploymentProfiles.kt` + `android/app/src/main/res/`:
  - Imported all `mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher_ironharbor.png`, adaptive foreground `ic_launcher_ironharbor_fg.png`, `#101113` background, `ic_ironharbor_emblem.png`, and compressed `launcher_hero_default.jpg` (142 KB).
  - Sticky top bar (`IRONHARBOR` + live green/amber `COMMAND SYSTEM` / `SETUP NEEDED` status dot + version badge + Fleet Command Hub trigger).
  - 4-tab bottom navigation (`Command`, `Library`, `Profiles`, `Settings`) with crimson active top indicator bar.
  - `Command` tab: Hero banner with artwork/scrim/tag/title/description/renderer & readiness line, crimson gradient `▶ DEPLOY SELECTED PROFILE` CTA, `Game library` (`Yuri's Revenge`, `Red Alert 2`), `Mod profiles`, and 2×2 `Command tools` grid.
  - `Library` tab: 1-tap sub-nav (`Files`, `Mods`, `Maps`, `Music`) preserving all existing SAF/import/Ares/staging functionality.
  - `Profiles` tab: Full `Artwork & Metadata / Selected Profile` editor with SAF image upload, Image URL fetch, `Auto`/`Square`/`Circle` shape swatches, live preview, and persistent `DeploymentProfiles` storage.
  - `Settings` tab: `ResolutionSettings` presets (`Native 100%`, `Performance 85%`, `Balanced 75%`, `Battery 60%`, `Custom W×H`) wired to `VeraActivity` surface scaling + touch coordinate scaling; `Graphics & Renderer` with `RendererCrashGuard` notice and honest requested-vs-actual renderer telemetry; Touch HUD, Diagnostics, and About links.
- **Documented differences vs HTML concept:**
  - Wikimedia online metadata search was omitted to avoid unrequested external network calls on offline mobile launches (local SAF upload and explicit user Image URL are supported).
  - Native Android `Spinner` / `AlertDialog` / `GradientDrawable` replace CSS `backdrop-filter: blur(14px)` and web `<select>` controls for `minSdk 26` programmatic View compatibility.
