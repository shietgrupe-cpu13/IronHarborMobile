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
  one focused test run per change set. Heavy compilation belongs on CI.

### Build execution (mandatory)

These are permanent development constraints for every AI agent, not temporary
suggestions:

- Use GitHub Actions for heavy compilation, Rust regression suites, Gradle
  builds, ARM64 compilation and APK validation.
- Local development is limited to source editing, lightweight analysis and
  low-resource checks.
- Never run concurrent heavy local builds.
- Do not retry local builds after out-of-memory failures.
- Use the E: drive exclusively for development and temporary files.
- Preserve existing build caches unless cleanup is explicitly authorized.
- Heavy local compilation requires explicit user approval.

### CI caching and build efficiency

- Keep CI caches enabled and warm: `Swatinem/rust-cache`, `sccache` with the
  GitHub Actions backend, and `gradle/actions/setup-gradle` for the Gradle home
  and build cache. Never remove or bypass an existing cache without measured
  evidence and explicit approval.
- Never change cache keys, target directories, profiles or feature sets without
  checking the effect on reuse; a new key starts from a cold cache.
- Validate targeted checks first (JVM launcher tests, a focused Rust group, a
  compile preflight) and only then start the full ARM64 native build and APK
  packaging.
- Every workflow summary reports cache hits, misses and restore time, plus the
  compile and test times, so a change that makes CI slower is visible.
- A rerun of unchanged work must not recompile it: up-to-date tasks, restored
  target directories and sccache hits are the expected outcome.
- Preserve the machine's build caches on E: unless cleanup is explicitly
  authorized.

### Autonomous parallel development

- While a GitHub Actions workflow run is active (queued/running), agents may
  continue independent development on separate B99 objectives in parallel,
  **provided**: (a) no files touched overlap with the workflow's change set,
  (b) no heavy local compilation is performed, and (c) the background watcher
  is active and its registry entry is current. This enables maximum development
  velocity without blocking on CI, consistent with the constraint that local
  heavy builds require explicit user approval.
- Track the exact commit SHA validated by each workflow run (`headSha` from
  `gh run view`). Batch related changes together; avoid spreading a single
  logical fix across multiple commits when the workflow is active.
- Reconcile CI results on wake (`<background-result>`): verify the run's
  `status/conclusion`, update the job registry, and only then integrate any
  related fixes. Do not speculate on CI outcomes during active runs.
- Never dispatch duplicate workflows or dispatch a workflow while an identical
  one is already active for the same commit/SHA. Check `gh run list` and the
  job registry before dispatching.
- Only become idle when all actionable tasks are complete or genuinely blocked
  by a pending CI result. Do not idle prematurely if independent development
  tasks remain.

Before opening a PR, validate only focused tests that cover the change on CI.
Do not pass
`--profile fast` or `--release` to `cargo test`, `cargo check`, or
`cargo clippy` (unless explicitly requested): the default `test`/`dev` profiles
compile much faster (`[profile.test]` uses `opt-level = 0` with `debug_assert!`
active, whereas `fast` inherits `release` `opt-level = 3` and splits the cache).
Use `--profile fast` only for runnable targets (`cargo build`/`run --profile fast`,
or Wasm/Android `cdylib` iteration builds), and `--release` only for
timing/benchmark builds or when explicitly requested.

Run Cargo builds and tests through `python -m tools.cargo_run -- <cargo arguments>`
so worktrees share the compile lock.

Preview Cargo cache cleanup before a large build with
`python -m tools.cargo_run --trim-cache --dry-run`. Keep `CARGO_TARGET_DIR` unset
or shared and rely on the runner's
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

## Android nightly releases

The rolling `nightly` prerelease (fixed tag `nightly`, so its download URLs are
permanent) is the default artifact of every validated build. A successful
release-eligible Android run (debug or perf) publishes or updates it
automatically; no repeated owner approval. Stable `release` builds still need
explicit owner approval.

- Never claim a nightly publication from a successful compile alone: verify
  the release page, `build-manifest.txt` (`source_sha`, `version_code`) and the
  APK checksum after the run.
- A failed or cancelled run never replaces the last nightly; the publish step
  uploads before pruning and refuses an older `versionCode` or source commit
  than the published nightly.
- `versionCode` in `android/app/build.gradle.kts` rises per build generation
  and never decreases; the build label changes with it.
- Reusable policy: AndroidDevSkill `docs/ROLLING_NIGHTLY_RELEASE_POLICY.md`.

## Critic review

Run one independent, read-only critic after validation and before merging each PR.
For gameplay or online-play PRs you prepare, run it before opening the PR.

Give the critic the request, exact commit and diff, relevant evidence, and validation
results. The critic reports actionable findings with sources and impact, marks them
confirmed or plausible, and lists coverage gaps.

The owner handles builds, fixes confirmed issues in the change, and verifies the fixes.
