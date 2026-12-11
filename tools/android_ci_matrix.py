"""Emit the Android regression matrix from the audited filter inventory."""

from __future__ import annotations

import json
import sys
from collections import OrderedDict
from pathlib import Path

from tools.group_tests import load


def regression_matrix(root: Path) -> list[dict[str, object]]:
    records = json.loads((root / "ci/android-regression-filters.json").read_text())
    if len(records) != 74:
        raise ValueError(f"expected all 74 audited regression filters, found {len(records)}")
    crates = load(root)
    grouped: OrderedDict[tuple[str, str, tuple[str, ...]], list[str]] = OrderedDict()
    for record in records:
        package = record["package"]
        features = record.get("features", "")
        filter_text = record["filter"]
        groups = tuple(crates[package].groups_for_filter(filter_text))
        if not groups:
            raise ValueError(f"filter does not resolve to a test group: {filter_text}")
        grouped.setdefault((package, features, groups), []).append(filter_text)
    return [
        {
            "name": f"{package}-{features or 'default'}-{'+'.join(groups)}",
            "package": package,
            "features": features,
            "filters": filters,
        }
        for (package, features, groups), filters in grouped.items()
    ]


if __name__ == "__main__":
    if len(sys.argv) != 2 or sys.argv[1] != "regression-matrix":
        raise SystemExit("usage: python -m tools.android_ci_matrix regression-matrix")
    print(json.dumps(regression_matrix(Path.cwd()), separators=(",", ":")))
