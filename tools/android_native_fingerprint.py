"""Hash only the tracked inputs that can change one Android native library."""

from __future__ import annotations

import argparse
import hashlib
import subprocess
from pathlib import Path


COMMON_PATHS = (
    "Cargo.toml",
    "Cargo.lock",
    "build.rs",
    "rust-toolchain.toml",
    ".cargo/config",
    ".cargo/config.toml",
    "src",
    "gui",
    "wasm-ext",
    "services/relay-protocol",
    ".github/release",
)


def fingerprint(root: Path, component: str, identity: list[str]) -> str:
    paths = component_paths(component)
    entries = subprocess.check_output(
        ["git", "ls-tree", "-r", "-z", "HEAD", "--", *paths], cwd=root
    ).split(b"\0")
    digest = hashlib.sha256()
    for entry in sorted(item for item in entries if item):
        digest.update(entry)
        digest.update(b"\0")
    digest.update("\0".join([component, *identity]).encode())
    return digest.hexdigest()


def component_paths(component: str) -> list[str]:
    package = "android/lib_main" if component == "game" else "android/lib_mappic"
    return [*COMMON_PATHS, package]


def source_commit(root: Path, component: str) -> str:
    return subprocess.check_output(
        ["git", "log", "-1", "--format=%H", "HEAD", "--", *component_paths(component)],
        cwd=root,
        text=True,
    ).strip()


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("component", choices=("game", "mappic"))
    parser.add_argument("--source-commit", action="store_true")
    parser.add_argument("identity", nargs="*")
    args = parser.parse_args()
    if args.source_commit:
        print(source_commit(Path.cwd(), args.component))
    else:
        print(fingerprint(Path.cwd(), args.component, args.identity))
