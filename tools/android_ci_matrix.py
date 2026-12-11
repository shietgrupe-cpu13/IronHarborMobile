"""Validate and emit the audited Android regression inventory."""

from __future__ import annotations

import argparse
import json
from collections import OrderedDict
from pathlib import Path

from tools.group_tests import load


def regression_matrix(root: Path, packages: set[str] | None = None) -> list[dict[str, object]]:
    records = json.loads((root / "ci/android-regression-filters.json").read_text(encoding="utf-8"))
    crates = load(root)
    if packages and packages - crates.keys():
        raise ValueError(f"unknown packages requested for regression validation: {sorted(packages - crates.keys())}")
    seen: set[tuple[str, tuple[str, ...], str]] = set()
    seen_ignored: set[tuple[str, tuple[str, ...], str]] = set()
    grouped: OrderedDict[
        tuple[str, tuple[str, ...], tuple[str, ...]], dict[str, list[str]]
    ] = OrderedDict()
    for index, record in enumerate(records, 1):
        package = record.get("package")
        if package not in crates:
            raise ValueError(f"inventory row {index}: unknown workspace test package {package!r}")
        crate = crates[package]
        features = tuple(sorted(set(filter(None, record.get("features", "").split(",")))))
        unknown = set(features) - crate.features
        if unknown:
            raise ValueError(f"inventory row {index}: {package} declares no features {sorted(unknown)}")
        filter_text = record.get("filter", "")
        if not filter_text.strip():
            raise ValueError(f"inventory row {index}: empty libtest filter")
        key = (package, features, filter_text)
        if key in seen:
            raise ValueError(f"duplicate regression filter: {package} {features} {filter_text}")
        seen.add(key)
        groups = tuple(crate.groups_for_filter(filter_text))
        if not groups:
            raise ValueError(f"inventory row {index}: {package} filter resolves to no test group: {filter_text}")
        if not any(feature.startswith("tests-") for feature in features):
            raise ValueError(f"inventory row {index}: no test-group feature enables {filter_text}")
        ignored_filters = record.get("ignored_filters", [])
        if not isinstance(ignored_filters, list) or any(
            not isinstance(item, str) or not item.strip() for item in ignored_filters
        ):
            raise ValueError(f"inventory row {index}: ignored_filters must be a list of non-empty strings")
        for ignored in ignored_filters:
            ignored_key = (package, features, ignored)
            if ignored_key in seen_ignored:
                raise ValueError(f"duplicate ignored regression filter: {package} {features} {ignored}")
            seen_ignored.add(ignored_key)
            ignored_groups = tuple(crate.groups_for_filter(ignored))
            if not ignored_groups or ignored_groups != groups:
                raise ValueError(
                    f"inventory row {index}: ignored filter resolves to {ignored_groups}, expected {groups}: {ignored}"
                )
        if packages is None or package in packages:
            config = grouped.setdefault(
                (package, features, groups), {"filters": [], "ignored_filters": []}
            )
            config["filters"].append(filter_text)
            config["ignored_filters"].extend(ignored_filters)
    matrix = [
        {
            "name": f"{package}-{','.join(features) or 'default'}-{'-'.join(groups)}",
            "package": package,
            "library": crates[package].library,
            "features": ",".join(features),
            "groups": list(groups),
            "filters": config["filters"],
            "ignored_filters": config["ignored_filters"],
        }
        for (package, features, groups), config in grouped.items()
    ]
    if not matrix:
        raise ValueError("regression package selection produced no configurations")
    return matrix


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("command", choices=("regression-matrix", "validate"))
    parser.add_argument("--packages", help="comma-separated package allowlist for a targeted validation run")
    args = parser.parse_args()
    packages = set(args.packages.split(",")) if args.packages else None
    matrix = regression_matrix(Path.cwd(), packages)
    if args.command == "validate":
        normal = sum(len(job["filters"]) for job in matrix)
        ignored = sum(len(job["ignored_filters"]) for job in matrix)
        print(
            f"Validated {normal} unique filters and {ignored} exact ignored tests in "
            f"{len(matrix)} package/feature/group configurations."
        )
    else:
        print(json.dumps(matrix, separators=(",", ":")))


if __name__ == "__main__":
    main()
