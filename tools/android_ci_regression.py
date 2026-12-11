"""Compile each focused Android regression configuration once and reuse its test binary."""

from __future__ import annotations

from collections import Counter
from difflib import get_close_matches
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import time


def test_names_from_list(discovered: str) -> list[str]:
    """Parse libtest's ``path::to::test: test`` rows without truncating ``::``."""
    suffix = ": test"
    return [line[:-len(suffix)] for line in discovered.splitlines() if line.endswith(suffix)]


def missing_ignored_tests(ignored_filters: list[str], test_names: list[str]) -> list[str]:
    """Ignored filters are exact libtest names so no unrelated GPU test runs."""
    known = set(test_names)
    return [filter_text for filter_text in ignored_filters if filter_text not in known]


def test_result_summaries(output: str) -> list[str]:
    """Return libtest summary lines, excluding summaries embedded in our markers."""
    return [line.strip() for line in output.splitlines() if line.strip().startswith("test result:")]


def main() -> int:
    log_path = Path("build-logs/regression-group.log")
    log_path.parent.mkdir(parents=True, exist_ok=True)
    filters = json.loads(os.environ["FILTERS"])
    ignored_filters = json.loads(os.environ.get("IGNORED_FILTERS", "[]"))
    package = os.environ["PACKAGE"]
    features = os.environ["TEST_FEATURES"]
    label = "reg-" + hashlib.sha256((package + features + os.environ["FILTERS"]).encode()).hexdigest()[:24]
    compile_features = ",".join(["test-focus", *filter(None, features.split(","))])
    command = [
        sys.executable, "-m", "tools.cargo_run", "--label", label, "--", "test", "--locked",
        "-p", package, "--lib", "--features", compile_features, "--no-run",
    ]
    started = time.monotonic()
    compiled = subprocess.run(command, text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    log = [f"COMPILE_WALL_SECONDS {time.monotonic() - started:.3f}\n", compiled.stdout]
    if compiled.returncode:
        log.append("\nCOMPILE_FAILED; filters were not retried.\n")
        log_path.write_text("".join(log), encoding="utf-8")
        clean = re.sub(r"\x1b\[[0-?]*[ -/]*[@-~]", "", compiled.stdout)
        lines = clean.splitlines()
        diagnostics: Counter[str] = Counter()
        for index, line in enumerate(lines):
            if not re.search(r"\berror(?:\[[A-Z0-9]+\])?:", line):
                continue
            location = next((candidate.strip().removeprefix("--> ") for candidate in lines[index + 1:index + 4]
                             if candidate.lstrip().startswith("--> ")), "location unavailable")
            diagnostics[f"{line.strip()} [{location}]"] += 1
        report = Path("build-logs/compiler-errors.txt")
        report.write_text("\n".join(f"{message} (repeated {count} times)" if count > 1 else message
                                     for message, count in diagnostics.items()) + "\n", encoding="utf-8")
        print("Compilation failed; regression filters were not run.", file=sys.stderr)
        for message, count in diagnostics.most_common(24):
            suffix = f" (repeated {count} times)" if count > 1 else ""
            print(f"{message}{suffix}", file=sys.stderr)
        if not diagnostics:
            print("No Rust compiler error lines were found; inspect the uploaded grouped log.", file=sys.stderr)
        return compiled.returncode

    common = Path(subprocess.check_output(
        ["git", "rev-parse", "--path-format=absolute", "--git-common-dir"], text=True
    ).strip())
    manifest_path = common / "owned-builds" / "artifacts" / label / "manifest.json"
    if not manifest_path.is_file():
        raise RuntimeError(f"Cargo artifact manifest is missing: {manifest_path}")
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    library = os.environ["MATRIX_LIBRARY"]
    executables = [Path(item["source"]) for item in manifest["artifacts"]
                   if Path(item["source"]).name.startswith(library + "-")]
    if len(executables) != 1 or not executables[0].is_file():
        raise RuntimeError(f"expected one compiled test executable for {library}, found {executables}")
    executable = executables[0]
    discovered = subprocess.run(
        [str(executable), "--list"], text=True, stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT, check=True,
    ).stdout
    test_names = test_names_from_list(discovered)
    missing_ignored = missing_ignored_tests(ignored_filters, test_names)
    if missing_ignored:
        failures = [f"ignored filter matched no exact test: {item}" for item in missing_ignored]
        log.append("\n=== Ignored test discovery diagnostics ===\n")
        log.extend(f"MISSING_IGNORED_TEST {item}\n" for item in missing_ignored)
    else:
        failures = []
    unmatched = []
    for index, filter_text in enumerate(filters, 1):
        if not any(filter_text in name for name in test_names):
            failures.append(f"filter matched no discovered test: {filter_text}")
            unmatched.append(filter_text)
            continue
        log.append(f"\n=== Regression filter {index}/{len(filters)}: {filter_text} ===\n")
        started = time.monotonic()
        result = subprocess.run(
            [str(executable), filter_text], text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
        )
        log.append(result.stdout)
        log.append(f"FILTER_WALL_SECONDS {filter_text} {time.monotonic() - started:.3f}\n")
        if result.returncode:
            failures.append(filter_text)
    for filter_text in ignored_filters:
        if filter_text in missing_ignored:
            continue
        log.append(f"\n=== Ignored exact filter: {filter_text} ===\n")
        started = time.monotonic()
        # GPU-only exact filters exercise the Android/WebGL split packed-snapshot
        # path on lavapipe, not the host adapter's ordinary merged path.
        test_env = os.environ.copy()
        test_env["VERA20K_TEST_WEBGL_FALLBACK"] = "1"
        result = subprocess.run(
            [str(executable), filter_text, "--ignored", "--exact"],
            text=True,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            env=test_env,
        )
        log.append(result.stdout)
        log.append(f"IGNORED_FILTER_WALL_SECONDS {filter_text} {time.monotonic() - started:.3f}\n")
        summaries = test_result_summaries(result.stdout)
        summary = summaries[-1] if summaries else "missing test result summary"
        log.append(f"IGNORED_FILTER_RESULT {filter_text} | {summary}\n")
        if result.returncode or len(summaries) != 1 or not re.search(
            r"test result: ok\.\s+1 passed;\s+0 failed;\s+0 ignored", summary
        ):
            failures.append(f"ignored: {filter_text}")
    complete = "".join(log)
    if unmatched:
        complete += "\n=== Test discovery diagnostics ===\n"
        complete += f"TEST_DISCOVERY_COUNT {len(test_names)}\n"
        for filter_text in unmatched:
            closest = get_close_matches(filter_text, test_names, n=3, cutoff=0.18)
            complete += f"UNMATCHED_FILTER {filter_text}; nearest discovered tests: {closest or 'none'}\n"
    log_path.write_text(complete, encoding="utf-8")
    results = re.findall(
        r"^test result: ok\.\s+([0-9]+) passed;\s+([0-9]+) failed;\s+([0-9]+) ignored",
        complete,
        re.M,
    )
    if len(results) != len(filters) + len(ignored_filters):
        failures.append(
            f"expected {len(filters) + len(ignored_filters)} result summaries, found {len(results)}"
        )
    if any(int(failed) or int(passed) + int(ignored) == 0 for passed, failed, ignored in results):
        failures.append("failed or empty test discovery")
    if "SKIPPED" in complete:
        failures.append("retail test skip")
    if failures:
        print("\n".join(
            line for line in complete.splitlines()
            if line.startswith(("=== Regression", "=== Ignored", "test result:",
                                "FILTER_WALL_SECONDS", "IGNORED_FILTER_"))
        ))
        print(f"TEST_DISCOVERY_COUNT {len(test_names)}", file=sys.stderr)
        for filter_text in unmatched:
            closest = get_close_matches(filter_text, test_names, n=3, cutoff=0.18)
            print(f"UNMATCHED_FILTER {filter_text}; nearest discovered tests: {closest or 'none'}",
                  file=sys.stderr)
        print("Failed filters: " + ", ".join(failures), file=sys.stderr)
        return 1
    print(
        f"Compiled {package} once and passed {len(filters)} filters plus "
        f"{len(ignored_filters)} exact ignored tests using one test executable."
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
