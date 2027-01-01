# Iron Harbor Mobile

**Unofficial Android adaptation of [VERA20K](https://github.com/YuriPlanet/vera20k).**

Iron Harbor Mobile is an independently maintained, modified Android fork by Gamerbry. It is not an official VERA20K build and is not affiliated with, endorsed by, or officially supported by the upstream development team. Full credit remains with the original authors and contributors for their work.

## Project scope

This fork adapts the Rust engine for Android devices, including mobile input, Android integration and device-specific rendering and performance work. The upstream project remains the authoritative source for its official releases and support.

## Downloads and source

See this repository's [releases](https://github.com/shietgrupe-cpu13/IronHarborMobile/releases) for any published builds. Players must supply their own lawfully obtained Red Alert 2: Yuri's Revenge game files.

The project's source is available in this repository under GPLv3 and the applicable additional terms. APK distributions must identify the exact corresponding source revision and provide access to the complete corresponding source, including applicable build scripts and configuration, under GPLv3 section 6. This policy applies to test builds distributed outside GitHub as well. A link to the moving main branch alone does not establish that a particular APK matches its source.

The current Android source is on the [android-development branch](https://github.com/shietgrupe-cpu13/IronHarborMobile/tree/android-development). See the [release source index](docs/ANDROID_RELEASE_SOURCES.md) for published build revisions and the [release compliance procedure](docs/ANDROID_RELEASE_COMPLIANCE.md).

## Development and support

Android-specific source and integration files are in [android/](android/). See the [Android build guide](docs/android.md). The Rust engine is in [src/](src/). Report issues specific to this fork through this repository's [issue tracker](https://github.com/shietgrupe-cpu13/IronHarborMobile/issues). For official upstream documentation and releases, visit [YuriPlanet/vera20k](https://github.com/YuriPlanet/vera20k).

## Upstream support

The original project accepts voluntary contributions through its [official repository](https://github.com/YuriPlanet/vera20k). Its contribution ledger is maintained [here](https://github.com/YuriPlanet/tibtre-ledger). This fork is independent and does not represent upstream fundraising or support.

## Reporting a problem

For a crash, freeze or rendering fault, attach `logs/ra2.log`, `logs/session.json`, and the latest `logs/crashes/<run>/report.txt` with its `system.txt`. You can run `vera20k --export-diagnostics` locally to build a redacted ZIP package at `logs/diagnostics-<UTC>.zip` (one JSON summary line on stdout; the package is never uploaded automatically). See [logs and crash diagnostics](docs/en/logging.md#exporting-a-diagnostics-package) for details and the `--include-replay` option.

## Media

<p>
  <img src="docs/images/cnc-vietnam.webp" width="64" height="64" align="left" alt="Command &amp; Conquer Vietnam (YouTube)">
  VERA20K is featured on Command &amp; Conquer Vietnam.<br>
  <a href="https://www.youtube.com/watch?v=njpQRCTZ_MY">1 vs 29 Brutal AI on Arctic Circle 30</a>&nbsp;·
  <a href="https://www.youtube.com/watch?v=7r_z_7w0InA&amp;t=1440s">Survival Fortress 5.0</a>&nbsp;·
  <a href="https://www.youtube.com/watch?v=wHDX_ixacF0&amp;t=329s">FlyingZ Elite Survival Map</a><br clear="all">
</p>

<p>
  <img src="docs/images/haojun0823.webp" width="64" height="64" align="left" alt="HaoJun0823">
  VERA20K is featured on HaoJun0823.<br>
  <a href="https://www.youtube.com/watch?v=ucz-EiMeW88">Red Alert 2 in VERA20K 0.41</a>&nbsp;·
  <a href="https://www.youtube.com/watch?v=VSY0hmheC1Y">Download and installation guide &amp; FAQ</a><br clear="all">
</p>

## Map editors

<p>
  <a href="https://github.com/996666925/ra2-map-editor"><img src="https://ra2.diy/favicon.svg" width="64" height="64" align="left" alt="YR Map Editor"></a>
  <a href="https://github.com/996666925/ra2-map-editor">YR Map Editor</a><br>
  Create Yuri’s Revenge maps and playtest them in VERA20K.<br clear="all">
</p>

<p>
  <a href="https://play.thaira2.com/fa2/"><img src="https://play.thaira2.com/fa2/assets/fa2/logo.png" width="64" height="64" align="left" alt="RA2:YR web map editor"></a>
  <a href="https://play.thaira2.com/fa2/">RA2:YR web map editor</a> by THAI RA2 LOVERS<br>
  Make Yuri’s Revenge maps in your browser with your own game files.<br clear="all">
</p>

<p>
  <a href="https://github.com/handama/FA2sp/releases"><img src="https://avatars.githubusercontent.com/u/55939089?s=128" width="64" height="64" align="left" alt="handama"></a>
  <a href="https://github.com/handama/FA2sp/releases">FA2sp HDM Edition</a> by handama<br>
  Make Yuri’s Revenge maps on Windows, with many extra tools and fixes.<br clear="all">
</p>

## Credits and legal

Thanks to OpenRA, XCC Mixer, the ModEnc wiki, Project Perfect Mod, EA's GPL source release of
Command & Conquer and Red Alert, World-Altering Editor, Final Alert, YRpp, Ares, Phobos and
many others.

Copyright © 2026 Halvor Nikolai Rusten and VERA20K contributors.
Licensed under the [GPLv3](LICENSE-GPL) with [additional terms](LEGAL.md#additional-terms).
Red Alert 2 and Yuri’s Revenge retail game files are not licensed under GPLv3 and must be supplied separately by players from their own lawful copies. Command & Conquer and Red Alert are trademarks of Electronic Arts Inc. Neither this fork nor upstream is affiliated with or endorsed by Electronic Arts.

This product includes software developed by the [Ares Contributors](LICENSES/Ares.txt).
This product includes software developed by the [Phobos Developers](docs/phobos.md#original-project-and-authors).

**Read the [legal notice](LEGAL.md) before redistributing this fork or upstream code.**


The Android launcher also uses [Material Design icons](LICENSES/MATERIAL_DESIGN_ICONS_ATTRIBUTION.md). Modified vendored libraries retain their own notices.

## Documentation

- [Documentation Atlas](https://yuriplanet.github.io/vera20k/atlas/): browse all documentation in the browser by topic — gameplay, extensions, build, rules, interface and multiplayer.
- [Repository Statistics](https://yuriplanet.github.io/vera20k/stats/): lines of Rust over 150 days, test counts, unsafe footprint and subsystem refactoring targets.
- [WebAssembly preview](docs/en/wasm.md): an opt-in browser build with single-player and optional online play (can join desktop rooms on the same build).
- [Modding guide](docs/en/modding.md): what mods can and can't do, and how VERA20K differs from the original game.
- [INI profiles](docs/en/ini-roots.md): choosing rules, art and AI files.
- [Ares](docs/en/ares.md), [Phobos](docs/en/phobos.md), [Kratos](docs/en/kratos.md)
  and [NPatch](docs/en/npatch.md): extension support and limitations.
- [Engine overview](docs/en/index.md): code layout and how the engine fits together.
- [Developer tools](tools/README.md): builds, tests and asset inspection.
- [Map testing](tools/map_observation.md): scripted scenarios, screenshots and match observations.
- [Native comparisons](tools/native_oracle.md): comparing behavior with the original game.

<a href="https://yuriplanet.github.io/vera20k/stats/"><img src="https://yuriplanet.github.io/vera20k/stats/repo-stats.svg" alt="VERA20K repository statistics: lines of Rust over 150 days, automated tests, workspace crates, safe Rust and technical debt counters" width="100%"></a>
