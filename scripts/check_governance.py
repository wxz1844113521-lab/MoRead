"""Project-local, dependency-free source size and entry-point checks."""
from pathlib import Path
import argparse
import json
import re
import sys

ROOT = Path(__file__).resolve().parents[1]
CONFIG = ROOT / "scripts/governance.json"
SOURCE_SUFFIXES = {".kt", ".kts", ".java", ".py", ".ps1", ".ts", ".tsx", ".js", ".mjs", ".mts", ".css"}


def sources(config):
    for folder in config["source_roots"]:
        for path in sorted((ROOT / folder).rglob("*")):
            if path.is_file() and path.suffix in SOURCE_SUFFIXES:
                if not {"build", "node_modules", "__pycache__"}.intersection(path.relative_to(ROOT).parts):
                    yield path


def line_count(path):
    return len(path.read_text(encoding="utf-8-sig").splitlines())


def check(config):
    errors = []
    baseline = config["baseline"]
    for path in sources(config):
        relative = path.relative_to(ROOT).as_posix()
        count = line_count(path)
        limit = baseline.get(relative, config["file_limit"])
        if count > limit:
            errors.append(f"{relative}: {count} lines exceeds {limit}; split the file or reduce it")
    for relative in config["required_paths"]:
        if not (ROOT / relative).exists():
            errors.append(f"missing required path: {relative}")
    for folder, package in config.get("test_packages", {}).items():
        for path in (ROOT / folder).rglob("*.kt"):
            text = path.read_text(encoding="utf-8-sig")
            if not re.search(r"^package " + re.escape(package) + r"(?:\.|\s)", text, re.M):
                errors.append(f"{path.relative_to(ROOT)}: test belongs to another project")
    for folder, allowed in config.get("test_tiers", {}).items():
        for path in (ROOT / folder).rglob("*.test.ts"):
            tier = path.relative_to(ROOT / folder).parts[0]
            if tier not in allowed:
                errors.append(f"{path.relative_to(ROOT)}: test is outside a declared tier")
    return errors


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ratchet", action="store_true", help="lower existing limits to current sizes; never raise a limit")
    args = parser.parse_args()
    config = json.loads(CONFIG.read_text(encoding="utf-8"))
    errors = check(config)
    if errors:
        print("\n".join(errors), file=sys.stderr)
        return 1
    if args.ratchet:
        sizes = {p.relative_to(ROOT).as_posix(): line_count(p) for p in sources(config)}
        config["baseline"] = {p: sizes[p] for p in sorted(config["baseline"]) if sizes.get(p, 0) > config["file_limit"]}
        CONFIG.write_text(json.dumps(config, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"PASS: {ROOT.name} governance ({sum(1 for _ in sources(config))} source files)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
