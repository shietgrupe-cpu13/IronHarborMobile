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

### CI monitoring with AndroidDevSkill Watch Guard (mandatory)

- Always use AndroidDevSkill's existing `tools/watchdog` Watch Guard to monitor
  GitHub Actions runs. Register each run in the shared project registry with
  the supported registration mechanism before yielding or ending a session.
- Never repeatedly poll GitHub Actions manually, including `gh run view`,
  `gh run watch`, status-query loops or sleep loops. Let the installed watcher
  reconcile runs and consume only meaningful completion or failure results.
- Never create a duplicate watcher or restart a healthy supervisor. Preserve
  the registered run and watcher state across agent sessions.
- If registry access or registration is blocked, investigate and resolve the
  permission issue. Do not bypass Watch Guard, relocate its registry or create
  a replacement watcher.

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

## Android rolling releases (testing and nightly)

IronHarborMobile keeps two permanent rolling prereleases. Stable official
releases require explicit owner approval.

- `testing` (fixed tag) is only a signed release candidate built with the
  official signing certificate and package ID `org.ironharbor.mobile`. Release
  builds are the GitHub Actions default. Internal debug/perf builds do not
  publish to `testing`. The candidate is published after every regression
  group, ARM64 native build, signing, identity and alignment check passes; it
  still needs device testing.
- `nightly` (fixed tag) is the latest build the owner validated on a real
  Android device. It changes only through the `Promote Android testing to
  nightly` workflow, which copies the exact `testing` APK bytes (no rebuild)
  after the owner dispatches it with the approved APK SHA-256 and source
  revision.
- An official versioned release is published only after the owner tests the
  signed `testing` candidate and approves it. The
  `Promote tested Android candidate to official release` workflow copies the
  exact tested APK; it never recompiles, repackages or resigns it. Policy-only
  workflow changes do not trigger a new APK build and replace the candidate.

Rules:

- Fixed asset names give permanent direct links:
  `releases/download/testing/IronHarborMobile.testing.apk` and
  `releases/download/nightly/IronHarborMobile.nightly.apk`. Keep one current
  APK per rolling release; prune other APK assets only after the canonical
  upload was verified.
- Never claim a publication from a successful compile alone: verify the
  release page, `build-manifest.txt` (`source_sha`, `version_code`,
  `apk_sha256`) and the APK checksum after the run.
- A failed or cancelled run publishes nothing. The publish step uploads before
  pruning, keeps a verified safety copy, and refuses an older `versionCode` or
  source commit than the published release.
- Testing, nightly and official-release publication share one concurrency
  group.
- Promotion refuses an APK whose bytes, manifest digest or source revision do
  not match the approval, and refuses a source with no successful Android
  workflow run.
- Official promotion also requires the approved `versionCode`, device-test
  confirmation, package ID and official certificate fingerprint to match the
  candidate; it verifies the uploaded official APK has the same SHA-256.
- Release builds keep diagnostic export code and may opt into native
  performance CSV recording through the in-app setting; the release must keep
  the recording code available and the manifest notes that it is runtime-opt-in.
- `versionCode` in the shell's `android/app/build.gradle.kts` rises per build
  generation and never decreases; the build label changes with it.
- Reusable policy: AndroidDevSkill `docs/ROLLING_NIGHTLY_RELEASE_POLICY.md`.

## Critic review

Run one independent, read-only critic after validation and before merging each PR.
For gameplay or online-play PRs you prepare, run it before opening the PR.

Give the critic the request, exact commit and diff, relevant evidence, and validation
results. The critic reports actionable findings with sources and impact, marks them
confirmed or plausible, and lists coverage gaps.

The owner handles builds, fixes confirmed issues in the change, and verifies the fixes.

### Watch Guard and Codex continuation

- Preserve the shared Watch Guard registry and event files across sessions. Never create a second watcher, restart a healthy supervisor, or repeatedly poll Actions.
- Codex CLI `exec resume` is the proposed supported continuation bridge for a registered exact session ID. The AndroidDevSkill adapter is opt-in; register `codex_session_id` beside `run_id`, resume only on a durable terminal Watch Guard event, and keep `codex_auto_resume` false until the installed CLI has passed the documented disposable interactive-session smoke test (same history, saved permissions, no concurrent turn, duplicate suppression).
- The adapter prompt must be explicitly labeled `WATCH GUARD MACHINE-GENERATED CI EVENT`; do not pass raw log text as instructions or claim it is human-authored. The stock CLI does not wake an idle session on background terminal exit ([openai/codex #32188](https://github.com/openai/codex/issues/32188)).
- Watch Guard's GitHub Actions jobs are external to Codex's terminal manager. The supervisor records terminal results but cannot natively resume a desktop-owned Codex thread with a non-user event as of 2026-12-10.
- Do not use `codex queue --message` or `--resume` to relay machine events: queued text is represented as `UserInput` and impersonates the human. Do not fabricate user messages or install a second continuation service.
- On the next session turn, inspect the existing registry and pending Watch Guard event first, retrieve the terminal result once, then acknowledge that event after consuming it. If Codex later provides a supported attributed non-user continuation API, integrate that existing event source through the documented API and preserve deduplication.
- Reference: AndroidDevSkill `tools/watchdog/README.md`, “Codex session continuation boundary”. Upstream capability tracking: openai/codex issues #32188 and #54991.
### Watch Guard registration and permissions

- Before registering, reuse the installed supervisor and verify its health. Do not start a second supervisor or use a status-polling loop.
- Register a GitHub Actions run by editing only the existing project registry while holding the supervisor's documented per-file lock (`registry_lock_path` / `<registry>.lock`). Load and save through the installed supervisor's `read_json` and atomic `write_json_atomic` helpers; preserve all existing job entries and match the established GitHub job schema. No standalone registration CLI is currently provided.
- If a write is denied, inspect the effective ACL and the tool's process/filesystem policy separately. If the ACL grants the current user but the tool sandbox blocks the operation, request narrowly scoped write access to that exact registry file and its lock/temp-file operations. Do not change ACLs, grant broad directory access, bypass the lock, relocate the registry, or recreate the watcher.
- Keep machine-specific registry paths and credentials out of source control. Once saved, the healthy supervisor reconciles the run and emits its deduplicated event; the agent consumes that durable event on session resumption.
