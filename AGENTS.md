# VERA20k — Project contract

VERA20k is a cross-platform Rust reimplementation of the Command & Conquer:
Yuri's Revenge engine, using original retail rules and assets.

The goal is a reliable game that plays like the original by default, with easy
online play and optional extensions.

## Git

Check actual Git, worktree and process state before mutating, and verify current source
before trusting past conclusions. Never alter another task's files, refs or processes;
find the cause of a failure in a file you didn't touch.

Start `feature/<topic>` from fetched `origin/main` in a checkout of its own and commit
validated increments; never commit or push to `main`. Publishing needs user or goal
authority; PRs target `main`. Remove a worktree or branch only once its work is merged
or saved, with `git worktree remove` and `git branch -d`, never forced.

After each fetch, fast-forward the main checkout (`merge --ff-only origin/main`) when it
is on `main` with no tracked changes and no Cargo run from it: sessions load this
contract from it. Its `ini/`, config and `LOCAL.md` are machine-local.

## Tests and builds

- **Build discipline.** All checkouts share one build lock. Batch edits, then run
  one focused test run per change set. Start CI or Release workflows only when
  asked.

Before opening a PR, run only focused tests that cover the change. Do not pass
`--profile fast` or `--release` to `cargo test`, `cargo check`, or
`cargo clippy` (unless explicitly requested): the default `test`/`dev` profiles
compile much faster (`[profile.test]` uses `opt-level = 0` with `debug_assert!`
active, whereas `fast` inherits `release` `opt-level = 3` and splits the cache).
Use `--profile fast` only for runnable targets (`cargo build`/`run --profile fast`,
or Wasm/Android `cdylib` iteration builds), and `--release` only for
timing/benchmark builds or when explicitly requested.

Run Cargo builds and tests through `python -m tools.cargo_run -- <cargo arguments>`
so worktrees share the compile lock.

Before a large build, run
`python -m tools.cargo_run --trim-cache --dry-run --if-low-space`. This checks
free space immediately and previews cleanup if the reserve is short.
Keep `CARGO_TARGET_DIR` unset or shared and rely on the runner's
[free-space retention](tools/README.md#cargo-ownership-and-labeled-builds).

## Gameplay changes

Give shared state one owner and keep simulation deterministic. Handle invalid
external data gracefully and switch optional gameplay features on at runtime.

Match `gamemd.exe` on player-visible rules, mechanics, and feel — not its
execution strategy or exact intra-tick object (`LogicVector`) order. Prefer
data-oriented, system-by-system parallel phases with deterministic deferred
commits over preserving single-tick object interleaving; intra-pass reordering
and one-tick cross-object visibility shifts are acceptable when player-visible
rules and lifecycle invariants hold. Determinism means identical state across
peers, platforms, and thread counts on the same build, not an unchanged state
hash across refactors.

Finish one player-visible gameplay chain per PR. Maintain a concise
[checkpoint](.agents/skills/_shared/handoff.md) for sustained work.

## Platforms and shells

This repository is the engine. For each platform it keeps only the Rust entry
point and the native half of the bridge to the platform (Android:
`android/lib_main`, `android/lib_mappic`, `src/util/android_*`). Platform
projects, the platform-language half of a bridge (Kotlin, Swift, ArkTS, ...),
icons, splash art and other app assets, packaging, signing and app releases
belong to a shell, not here: official apps in
[YuriPlanet/vera20k-shell](https://github.com/YuriPlanet/vera20k-shell); other
apps that embed the engine, such as the launcher, keep their own. Desktop
installers and `integrations/launcher` stay here until they are moved.

A bridge is a contract of package, class, method and symbol names. Change the
engine side first, keep it compatible or name in the PR the shells that must
follow, then update every shell that carries the other half. Never put
material under a platform holder's NDA, such as Nintendo's Switch SDK, in a
public repository.

## Critic review

Run one independent, read-only critic after validation and before merging each PR.
For gameplay or online-play PRs you prepare, run it before opening the PR.

Give the critic the request, exact commit and diff, relevant evidence, and validation
results. The critic reports actionable findings with sources and impact, marks them
confirmed or plausible, and lists coverage gaps.

Performance work: find waste by reading the code, starting where existing profiles
point, and fix it. Measure once per chain, at the end: one `--release` before/after,
with sim-bench's final state hash unchanged for a simulation change. No timing per
step.

A check counts only if it ran: the test filter matched tests, no retail test printed
`SKIPPED`, each build printed `Finished`, and an empty search counts only after the
same search finds a known use.

Avoid tests that merely mirror the implementation. See each new test fail without the
fix: write it first, or run it once with the fix reverted, and say so in the PR.

Skip `cargo check` when a planned test answers the same question. A test run does not
show that the game builds, though: tests switch on core's `test-support` code. When
production code touches anything behind `test-support` or `#[cfg(test)]`, also run
`python -m tools.cargo_run -- check -p vera20k --lib --bins`; for a file holding a
browser switch (`feature = "wasm"` or `target_arch = "wasm32"`), the wasm check in the
[Wasm guide](docs/wasm.md#checks). No pull request builds the browser package.

- Working Rust: start with focused
  `python -m tools.cargo_run -- test -p <crate> --lib <module_path>::`, where `<crate>`
  is the module's crate from the split above (`vera20k-core` or `vera20k`). Write the
  module path from the crate root (`sim::combat::`, not a bare test name): the runner
  then compiles only that [test group](tools/README.md#test-groups), and a rebuild
  after an edit takes about half the time. A run in which no test matched fails.
  `python -m tools.group_tests tag` gives a new test module its group.
- Rust PR readiness: after any critic fixes, focused tests for the modules the change
  touches and their direct consumers, with retail `ini/`, `RA2_DIR` set,
  `VERA20K_REQUIRE_RETAIL_INI=1` and `VERA20K_REQUIRE_RETAIL_ASSETS=1`; no baseline
  runs. The full suite (`test --workspace --lib`) is not required; run it only when
  asked. Tests tagged `#[ignore = "slow; …"]` run (`-- --ignored`) only when your
  change touches what they cover. Don't dispatch the manual platform workflows unless
  asked.
- Clippy: not per PR; once a month on `main`, with its fixes in one PR.
- Asset binding, loader or rules-closure changes: a `--profile fast` retail map load
  before merge; the lib suite never runs the app loader against retail assets.
- Docs/Markdown-only skills: check content, links/examples and relevant tooling
  (skill sync when applicable); no Cargo or full Python suite.
- Python tools/skill scripts: run `python -m tools.run_tests` once on the final
  candidate with `tools/requirements-test.txt` installed. Failures are regressions;
  the suite passes on `main`.

Run Cargo through `python -m tools.cargo_run -- <cargo arguments>` from the checkout.
It waits for other builds and serializes cooperating worktrees; do not compete with or
kill a compile. Each compile blocks every other session's Cargo until it finishes, so
batch edits and run the narrowest command that answers your question.
Build captures and play-tests with `--profile fast`, timing and performance numbers with
`--release`. Default to unlabelled builds; saved builds, their retirement and low free
space follow the [Cargo ownership procedure](tools/README.md#cargo-ownership-and-labeled-builds).
Run `python -m tools.prepare_checkout` in a new worktree or clone.
Format edited leaf files only (`rustfmt --edition 2024 <file>`), never crate-wide
or recursive `mod.rs`. Coordinate rebaselines; exclude others' WIP.

Run your heavy jobs one at a time: a build, a test run, a sim-bench battle or a
retail-asset scan. Never run a long battle on a `test-support` build; its test-only
recorders grow until the OS kills the run.

Don't poll: each check re-reads the whole session context. Don't look for other builds
before Cargo; the runner waits for them. Wait for a long command or CI
through one blocking call or the host's completion notice, not `sleep`/`until` loops
or repeated status queries. When merging is authorized, merge the validated PR
(`gh pr merge <number> --merge`) and move on; add `--auto` only when the PR lists
pending required checks, and `main` requires none today. Confirm it merged before
publishing your next PR.

## Knowledge and guidance

Keep current contracts, focused implementation rationale and reproducible native
evidence close to their code or tools. Update the current owner rather than
maintaining chains of superseded reports. Retention is not proof of correctness.

Internet documentation lookup is allowed without routine approval. Resolve uncertain
technical behavior using authoritative references, specifications and upstream source;
match library/API documentation to the version in use. Cite consequential findings
near the implementation or review. CPU-only tests do not show what the GPU draws; when
the picture is the question, look at a capture or GPU readback.

Resolve `<main-checkout>` with `git worktree list`; its `ini/`, config and `LOCAL.md`
are machine-local. Use `asset`/`asset-browser`; a successful parse or plausible
render is not correctness proof.

Tools follow the same one-owner rule as code. Before writing a helper, look for an
existing tool in `tools/` and `src/bin/`, and extend it instead of copying it. Put
tools and fixtures another session would need in the repo; one-off scripts and run
artifacts stay in scratch.

Check compatibility before dependency changes; document non-obvious decisions near
their owner. Edit skills in `.agents/skills/`; generate Claude copies with
`python tools/skill_sync.py --write`, verify with `--check`. Keep conditional detail
where needed; remove superseded rules.

## Codex notes

Use Codex task tools for cross-session context; verify current source/Git before
treating past conclusions as current.

## Claude Code notes

Memory holds durable preferences, not progress claims.

## Iron Harbor Android build routing

For this Android fork, heavy Rust ARM64 compilation and APK packaging run on the
standard free `ubuntu-latest` GitHub-hosted runner through
`.github/workflows/android-arm64.yml`. Do not start local `cargo ndk`, full Android
Rust builds, or Gradle APK builds unless the user explicitly requests a local
fallback. Source inspection, formatting, YAML lint, and metadata-only commands may run locally; run Rust tests, JNI/native builds, and APK packaging through GitHub Actions by default. Keep
local project files, caches, logs and downloaded artifacts on E: as configured by
this workspace. CI must keep the existing Android NativeActivity, Rust engine,
launcher, and `Documents/RA2Harbor` behavior; do not bundle game installation files
or use paid runners/services. Use the optimized `fast` profile for debug/test APKs
and preserve the existing `shipping` profile for signed releases. Debug builds use
the `.debug` application ID suffix. Release signing credentials are repository
secrets only and never belong in source, workflow logs, or artifacts. Use Cargo and
Gradle caches with profile/target/feature separation; retain build logs and cache
hit statistics. `ccache` is not part of the current Android pipeline because it
has no C/C++ compilation step. Never report a successful Android gameplay or device
test from a hosted compile alone.