"""Project-local, dependency-free source size, spacing ratchet, and entry-point checks."""
from pathlib import Path
import argparse
import json
import re
import sys

ROOT = Path(__file__).resolve().parents[1]
CONFIG = ROOT / "scripts/governance.json"
SOURCE_SUFFIXES = {".kt", ".kts", ".java", ".py", ".ps1", ".ts", ".tsx", ".js", ".mjs", ".mts", ".css"}
SPACING_CALL_RE = re.compile(r"\b(?:padding|PaddingValues|spacedBy|Spacer)\s*\(")
DP_LITERAL_RE = re.compile(r"\b(\d+(?:\.\d+)?)\.dp\b")
LAYOUT_EXCEPTION_MARKER = "layout-exception"


def sources(config):
    for folder in config["source_roots"]:
        for path in sorted((ROOT / folder).rglob("*")):
            if path.is_file() and path.suffix in SOURCE_SUFFIXES:
                if not {"build", "node_modules", "__pycache__"}.intersection(path.relative_to(ROOT).parts):
                    yield path


def line_count(path):
    return len(path.read_text(encoding="utf-8-sig").splitlines())


def spacing_sources(ratchet_cfg):
    for folder in ratchet_cfg.get("roots", []):
        base = ROOT / folder
        if not base.exists():
            continue
        for path in sorted(base.rglob("*.kt")):
            if path.is_file():
                yield path


def find_off_scale_spacing(path, allowed_dp, max_checked_dp):
    raw_lines = path.read_text(encoding="utf-8-sig").splitlines()
    exception_lines = {idx + 1 for idx, line in enumerate(raw_lines) if LAYOUT_EXCEPTION_MARKER in line}
    stripped_lines = [re.sub(r"//.*$", "", line) for line in raw_lines]
    text = "\n".join(stripped_lines)
    text = re.sub(r"/\*[\s\S]*?\*/", lambda m: "\n" * m.group(0).count("\n"), text)
    hits = []
    seen_spans = set()
    for match in SPACING_CALL_RE.finditer(text):
        start = match.end() - 1
        depth = 0
        end = start
        for idx in range(start, len(text)):
            ch = text[idx]
            if ch == "(":
                depth += 1
            elif ch == ")":
                depth -= 1
                if depth == 0:
                    end = idx + 1
                    break
        if end <= start:
            continue
        segment = text[start:end]
        for dp_match in DP_LITERAL_RE.finditer(segment):
            abs_pos = start + dp_match.start()
            if abs_pos in seen_spans:
                continue
            seen_spans.add(abs_pos)
            value = float(dp_match.group(1))
            if value > max_checked_dp or value in allowed_dp:
                continue
            line_no = text.count("\n", 0, abs_pos) + 1
            if line_no in exception_lines:
                continue
            hits.append((line_no, dp_match.group(0)))
    return hits


def check_spacing_ratchet(config):
    ratchet_cfg = config.get("spacing_ratchet")
    if not ratchet_cfg:
        return []
    allowed_dp = {float(v) for v in ratchet_cfg["allowed_dp"]}
    max_checked_dp = float(ratchet_cfg.get("max_checked_dp", 96))
    baseline = ratchet_cfg.get("baseline", {})
    errors = []
    for path in spacing_sources(ratchet_cfg):
        relative = path.relative_to(ROOT).as_posix()
        hits = find_off_scale_spacing(path, allowed_dp, max_checked_dp)
        limit = baseline.get(relative, 0)
        if len(hits) > limit:
            sample = ", ".join(f"L{ln}:{val}" for ln, val in hits[:5])
            if len(hits) > 5:
                sample += ", ..."
            errors.append(
                f"{relative}: {len(hits)} off-scale spacing literal(s) exceeds limit {limit} ({sample}); "
                f"use MoReadSpacing or standard 4/8dp scale (or add // {LAYOUT_EXCEPTION_MARKER})"
            )
    return errors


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
    errors.extend(check_spacing_ratchet(config))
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
        ratchet_cfg = config.get("spacing_ratchet")
        if ratchet_cfg:
            allowed_dp = {float(v) for v in ratchet_cfg["allowed_dp"]}
            max_checked_dp = float(ratchet_cfg.get("max_checked_dp", 96))
            current = {}
            for path in spacing_sources(ratchet_cfg):
                relative = path.relative_to(ROOT).as_posix()
                count = len(find_off_scale_spacing(path, allowed_dp, max_checked_dp))
                if count > 0 and relative in ratchet_cfg.get("baseline", {}):
                    current[relative] = min(count, ratchet_cfg["baseline"][relative])
            ratchet_cfg["baseline"] = dict(sorted(current.items()))
        CONFIG.write_text(json.dumps(config, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"PASS: {ROOT.name} governance ({sum(1 for _ in sources(config))} source files)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
