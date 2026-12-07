#!/usr/bin/env python3
"""Read-only structural verifier for the OBS-AUDIT evidence tables."""
from pathlib import Path
import csv, hashlib, subprocess, sys

ROOT = Path(__file__).resolve().parents[4]
BASE = ROOT / "docs/tasks/active/observation-physical-isolation"
SHA = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip()

def rows(name):
    with (BASE / name).open(encoding="utf-8", newline="") as f:
        return list(csv.DictReader(f, delimiter="\t"))

tree = subprocess.check_output(["git", "ls-tree", "-r", "--full-tree", SHA], cwd=ROOT, text=True)
tracked = {}
for line in tree.splitlines():
    meta, path = line.split("\t", 1)
    mode, typ, blob = meta.split()
    tracked[path] = blob
baseline = rows("01-baseline.tsv")
coverage = rows("02-coverage.tsv")
errors = []
if len({r["path"] for r in baseline}) != len(baseline): errors.append("baseline duplicate paths")
if set(r["path"] for r in baseline) != set(tracked): errors.append("baseline path set != git tree")
for r in baseline:
    if tracked.get(r["path"]) != r["blob_sha"]: errors.append(f"baseline blob mismatch: {r['path']}")
if len({r["path"] for r in coverage}) != len(coverage): errors.append("coverage duplicate paths")
prod = {r["path"] for r in baseline if r["scope"] in {"PRODUCTION_SOURCE", "PRODUCTION_CONFIG", "GENERATED_RULE"}}
if {r["path"] for r in coverage} != prod: errors.append("coverage path set != production scope")
for r in rows("03-components.tsv"):
    p = ROOT / r["path"]
    try:
        line = int(r["line_start"])
        end = int(r["line_end"])
    except ValueError:
        errors.append(f"invalid component line: {r['component_id']}")
        continue
    if not p.exists() or line < 1 or end < line or end > len(p.read_text(encoding="utf-8", errors="replace").splitlines()):
        errors.append(f"invalid component anchor: {r['component_id']}")
for name, required in [("03-components.tsv", ["component_id"]), ("04-dependencies.tsv", ["edge_id"]), ("05-state-ownership.tsv", ["state_id"]), ("06-candidates.tsv", ["issue_id"])]:
    rs = rows(name)
    key = required[0]
    if len({r[key] for r in rs}) != len(rs): errors.append(f"{name} duplicate {key}")
print(f"HEAD={SHA}")
print(f"TRACKED={len(tracked)} BASELINE={len(baseline)} PRODUCTION={len(prod)}")
print(f"COMPONENTS={len(rows('03-components.tsv'))} EDGES={len(rows('04-dependencies.tsv'))} STATES={len(rows('05-state-ownership.tsv'))} CANDIDATES={len(rows('06-candidates.tsv'))}")
if errors:
    print("FAIL")
    print("\n".join(errors))
    sys.exit(1)
print("PASS")
