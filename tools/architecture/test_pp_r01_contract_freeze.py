"""R01 protects the existing evidence and records business freeze contracts.

R00 remains the source-content gate. R01 adds no runtime or replay framework.
New regression tests are allowed; existing evidence may not silently be changed.
"""
import json
import re
import tempfile
import unittest
from pathlib import Path

from tools.architecture.test_pp_r00_freeze import git_blob

ROOT = Path(__file__).resolve().parents[2]
MANIFEST = Path(__file__).with_name("pp_r01_contracts.json")
R00_MANIFEST = Path(__file__).with_name("pp_r00_freeze.json")
R00_COMMIT = "099b5ee0ca528cdf2608efe22d88ed23896a3d37"
R00_MANIFEST_BLOB = "4510f804078288427e8f8b61f2ec69e8a210bab7"
R01_MANIFEST_BLOB = "033bb92c5bc369ba7d7e315ac11fd3bfc9b513a7"
CONTRACT_IDS = (
    "entry", "gesture", "ownership", "private", "greetings", "browse",
    "identity", "ocr", "reply", "media", "recovery", "storage",
)
EVIDENCE_COUNTS = {
    "protected_test_files": 254,
    "protected_gate_files": 15,
    "protected_rule_files": 11,
}


def evidence_violations(root, expected):
    """Verify actual checkout content; additions outside expected are permitted."""
    issues = []
    for relative, digest in sorted(expected.items()):
        path = root / relative
        if path.is_symlink():
            issues.append(f"Protected evidence replaced by symlink: {relative}")
        elif not path.is_file():
            issues.append(f"Protected evidence missing: {relative}")
        elif git_blob(path.read_bytes()) != digest:
            issues.append(f"Protected evidence changed: {relative}")
    return issues


def contract_violations(contracts, source_paths, evidence_paths):
    issues = []
    if tuple(c["id"] for c in contracts) != CONTRACT_IDS:
        issues.append("Required business contract IDs/order changed")
    for contract in contracts:
        label = contract["id"]
        for field in ("title", "owner", "behavior"):
            if not isinstance(contract.get(field), str) or not contract[field].strip():
                issues.append(f"{label}: missing {field}")
        for field, known in (("source_paths", source_paths), ("regression_paths", evidence_paths)):
            paths = contract.get(field, [])
            if not paths or len(paths) != len(set(paths)):
                issues.append(f"{label}: empty or duplicate {field}")
            for path in paths:
                if path not in known:
                    issues.append(f"{label}: unmapped {field}: {path}")
    return issues



def governance_record_violations(root):
    """Validate mutable governance records, without freezing their evolving contents."""
    issues = []
    records = {}
    for name in ("RESPONSIBILITY_MAP", "AUDIT_REGISTER", "AUDIT_CHECKPOINT"):
        path = root / "docs/audits" / (name + ".md")
        if path.is_symlink() or not path.is_file():
            issues.append("Missing or symlink governance record: " + name)
            continue
        try:
            source = path.read_text(encoding="utf-8")
        except UnicodeError:
            issues.append("Non-UTF-8 governance record: " + name)
            continue
        if not source.strip():
            issues.append("Empty governance record: " + name)
        records[name] = source

    own = records.get("RESPONSIBILITY_MAP", "")
    own_ids = re.findall(r"^\|\s*(OWN-\d+)\s*\|", own, re.M)
    if len(own_ids) != len(set(own_ids)):
        issues.append("Duplicate responsibility ID")
    if not {"OWN-%02d" % i for i in range(1, 33)}.issubset(own_ids):
        issues.append("Missing initial responsibility ID")
    for line in own.splitlines():
        if re.match(r"^\|\s*OWN-\d+\s*\|", line):
            cells = re.split(r"(?<!\\)\|", line)[1:-1]
            if len(cells) < 6 or any(not cell.strip() for cell in cells):
                issues.append("Incomplete responsibility record: " + cells[0].strip())

    ledger = records.get("AUDIT_REGISTER", "")
    issue_ids = []
    statuses = {"CANDIDATE", "OPEN", "RETAINED", "LIMITATION", "DEFERRED",
                "IN_PROGRESS", "VERIFY_PENDING", "CLOSED", "REOPENED"}
    for line in ledger.splitlines():
        match = re.match(r"^\|\s*([A-Z][A-Z0-9-]*-\d+|R09G-G\d+)\s*\|", line)
        if not match:
            continue
        issue_id = match.group(1)
        issue_ids.append(issue_id)
        cells = re.split(r"(?<!\\)\|", line)[1:-1]
        if len(cells) < 5 or any(not cell.strip() for cell in cells):
            issues.append("Incomplete audit record: " + issue_id)
        elif cells[3].strip() not in statuses:
            issues.append("Invalid audit status: " + issue_id)
    if len(issue_ids) != len(set(issue_ids)):
        issues.append("Duplicate audit ID")
    initial_ids = ({"R09G-G%02d" % i for i in range(1, 10)}
                   | {"DOC-%03d" % i for i in range(1, 9)} | {"GOV-001"})
    if not initial_ids.issubset(issue_ids):
        issues.append("Missing initial audit ID")

    checkpoint = records.get("AUDIT_CHECKPOINT", "")
    fields = {}
    for line in checkpoint.splitlines():
        match = re.match(r"^\|\s*(repository / branch|reviewedHead|reviewedTree|当前任务|当前状态|设备验收|下一阶段)\s*\|\s*([^|]+)\|$", line)
        if match:
            name, value = match.groups()
            if name in fields:
                issues.append("Duplicate checkpoint field: " + name)
            fields[name] = value.strip()
    for name in ("repository / branch", "reviewedHead", "reviewedTree",
                 "当前任务", "当前状态", "设备验收", "下一阶段"):
        if not fields.get(name):
            issues.append("Missing checkpoint field: " + name)
    if fields.get("repository / branch") != "ttiaogou/FRDM / PP":
        issues.append("Invalid checkpoint repository/branch")
    for name in ("reviewedHead", "reviewedTree"):
        if not re.fullmatch(r"[0-9a-f]{40}", fields.get(name, "")):
            issues.append("Invalid checkpoint SHA: " + name)
    return issues


class PpR01ContractFreezeTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        raw = MANIFEST.read_bytes()
        if git_blob(raw) != R01_MANIFEST_BLOB:
            raise AssertionError("R01 contract/evidence manifest changed without reviewed migration")
        cls.manifest = json.loads(raw)
        source_raw = R00_MANIFEST.read_bytes()
        if git_blob(source_raw) != R00_MANIFEST_BLOB:
            raise AssertionError("R00 source baseline changed")
        cls.source_manifest = json.loads(source_raw)

    def historical_pinned_baseline_and_evidence_inventory(self):
        m = self.manifest
        self.assertEqual(1, m["schema"])
        self.assertEqual("ttiaogou/FRDM", m["repository"])
        self.assertEqual("PP", m["branch"])
        self.assertEqual(R00_COMMIT, m["r00_commit"])
        self.assertEqual(46050312939, m["r00_ci"])
        self.assertEqual(R00_MANIFEST_BLOB, m["r00_manifest_blob"])
        seen = set()
        for field, count in EVIDENCE_COUNTS.items():
            paths = m[field]
            self.assertEqual(count, len(paths), field)
            self.assertFalse(seen.intersection(paths), field)
            seen.update(paths)
            for digest in paths.values():
                self.assertRegex(digest, re.compile(r"^[0-9a-f]{40}$"))
        self.assertEqual(280, len(seen))
        self.assertIn(".github/workflows/android-build.yml", m["protected_gate_files"])
        self.assertIn("tools/architecture/test_pp_r00_freeze.py", m["protected_gate_files"])
        self.assertIn("tools/architecture/test_m04_media_click_freeze.py", m["protected_gate_files"])
        self.assertIn("tools/architecture/m04_media_click_freeze.json", m["protected_gate_files"])

    def historical_existing_tests_rules_and_ci_gates_are_unchanged(self):
        issues = []
        for field in EVIDENCE_COUNTS:
            expected = dict(self.manifest[field])
            if field == "protected_gate_files":
                # R09-F: keep independent OCR test/build and pair delivery APKs on one runner.
                path = ".github/workflows/android-build.yml"
                self.assertEqual("89791661110e58988564a17fcb219ecc35f7ebc8", expected[path])
                expected[path] = "85129fe78eb39ebd36e3c042a397c1b01a7316f4"
                # R03 reviewed exact R00 gate update; keep every historical assertion
                # and protect the revised gate by its exact blob, not an exemption.
                path = "tools/architecture/test_pp_r00_freeze.py"
                self.assertEqual("1524f5031c0391d615fbf016d8ae9867d8086c78", expected[path])
                # R04 also pins the reviewed relocation; R03 remains in the R00 gate.
                expected[path] = "f3b31960b6a7240c1dac532d3a9d4ec618d86532"
                # R06-F appends the exact reviewed R00 source/owner pins.
                self.assertEqual("f3b31960b6a7240c1dac532d3a9d4ec618d86532", expected[path])
                expected[path] = "e693f9d3f699bc2d973500484327ab964d54eac1"
                # R07-B reviewed relocation to the existing observation owner.
                self.assertEqual("e693f9d3f699bc2d973500484327ab964d54eac1", expected[path])
                expected[path] = "69fed894d80b28862f552d5584500b25553c543a"
                # R07-C exact reviewed private visit relocation.
                self.assertEqual("69fed894d80b28862f552d5584500b25553c543a", expected[path])
                expected[path] = "5aa6a516787c9bb4503c36dac3ed130b8fc36cc7"
                # R07-C compile-only repair retains the prior exact pin.
                self.assertEqual("5aa6a516787c9bb4503c36dac3ed130b8fc36cc7", expected[path])
                expected[path] = "853a4a0e1662fee09328331d8b1bd5bdfe17f449"
                # R07-D exact reviewed greeting visit relocation.
                self.assertEqual("853a4a0e1662fee09328331d8b1bd5bdfe17f449", expected[path])
                expected[path] = "d42cc0350c728b036395c6980a52cbbef2dede6c"
                # R07-E exact reviewed read lifecycle relocation.
                self.assertEqual("d42cc0350c728b036395c6980a52cbbef2dede6c", expected[path])
                expected[path] = "41c70c7a33d37b233318eef9fc04c6a3417b5de5"
                # R07-E compile-only repair retains prior exact pin.
                self.assertEqual("41c70c7a33d37b233318eef9fc04c6a3417b5de5", expected[path])
                expected[path] = "0baa28ac95b8645e1528e7cb41bb8fd4bdf19869"
                # R07-F exact reviewed send and child binding relocation.
                self.assertEqual("0baa28ac95b8645e1528e7cb41bb8fd4bdf19869", expected[path])
                expected[path] = "f251ece52a0d39a2a450f9ea46d5d15c9154535f"
                # R07-G exact reviewed paired lifecycle relocation.
                self.assertEqual("f251ece52a0d39a2a450f9ea46d5d15c9154535f", expected[path])
                expected[path] = "331c0e421a41e17f1dd36a01d7c048784f560d03"
                # R07-H exact recovery observation relocation.
                self.assertEqual("331c0e421a41e17f1dd36a01d7c048784f560d03", expected[path])
                expected[path] = "6bc4ccf5b5b2e810227fb5f40027618fdd1ea6dd"
                # R08-A exact reviewed diagnostic lifecycle relocation.
                self.assertEqual("6bc4ccf5b5b2e810227fb5f40027618fdd1ea6dd", expected[path])
                expected[path] = "be349c8ace2514cb4e75597f513048d493c320f2"
                # R08-B exact reviewed browse evidence relocation.
                self.assertEqual("be349c8ace2514cb4e75597f513048d493c320f2", expected[path])
                expected[path] = "67fce22dc06c5840f164aa58f76bd10e9741805c"
                # R08-C exact reviewed private viewport policy relocation.
                self.assertEqual("67fce22dc06c5840f164aa58f76bd10e9741805c", expected[path])
                expected[path] = "2b233aeab2e7c5183d9c47c633276bb141ddd165"
                # R08-D exact reviewed export presentation relocation.
                self.assertEqual("2b233aeab2e7c5183d9c47c633276bb141ddd165", expected[path])
                expected[path] = "e90afbdd451822838d2889adb3023ba755814983"
                # R08-E exact reviewed diagnostic serialization relocation.
                self.assertEqual("e90afbdd451822838d2889adb3023ba755814983", expected[path])
                expected[path] = "76a60f7086f827234d58ddc5ea32817c92503761"
                # R08-F exact reviewed runtime-local preload relocation.
                self.assertEqual("76a60f7086f827234d58ddc5ea32817c92503761", expected[path])
                expected[path] = "99bdc00f6d7c1f2828c96f6e5aa8e1842bd501aa"
                # R08-G exact reviewed evidence-model extraction.
                self.assertEqual("99bdc00f6d7c1f2828c96f6e5aa8e1842bd501aa", expected[path])
                expected[path] = "b1f1ff7d6322412d1b129c74509e4fd21128300a"
                # R08-H exact reviewed node-read fallback convergence.
                self.assertEqual("b1f1ff7d6322412d1b129c74509e4fd21128300a", expected[path])
                expected[path] = "88822eb6021711bc55ee6396bd7e536f33838f78"
                # R09-B exact retired-handle cleanup; original manifest and S0 unchanged.
                self.assertEqual("88822eb6021711bc55ee6396bd7e536f33838f78", expected[path])
                expected[path] = "009a91302db56eb8faa4767e9835c65b321c05d8"
                # R09-B1/B2/B3 exact approved production changes.
                self.assertEqual("009a91302db56eb8faa4767e9835c65b321c05d8", expected[path])
                expected[path] = "ecd3b1ce0ea3dec8ccd5cb787434a397974ce15a"
                # R09-B1 CI rollback preserves original overlay contract.
                self.assertEqual("ecd3b1ce0ea3dec8ccd5cb787434a397974ce15a", expected[path])
                expected[path] = "8233890fe4ad1f273070e1f10e95ce7c625ffc12"
                # R09-D exact verified-contact preload isolation.
                self.assertEqual("8233890fe4ad1f273070e1f10e95ce7c625ffc12", expected[path])
                expected[path] = "2cdc86e6aea3926b836a937c9e608bc1fdb15e6f"
                # D01-B: exact reviewed S1 node ZIP retirement; all S0 pins remain.
                self.assertEqual("2cdc86e6aea3926b836a937c9e608bc1fdb15e6f", expected[path])
                expected[path] = "82f2d6f342a6dd3e4f89fc385d1958f236700aa3"
                # D01-C exact approved export-range changes.
                self.assertEqual("82f2d6f342a6dd3e4f89fc385d1958f236700aa3", expected[path])
                expected[path] = "35228cb4bc9cd4a72b81bfb014550b9891070d05"
                # D01-D1 exact retirement; all live source and S0 guards remain.
                self.assertEqual("35228cb4bc9cd4a72b81bfb014550b9891070d05", expected[path])
                expected[path] = "cd45c1be998ee7de2a217db2ad00e1688bd55a06"
                # D01-D2: exact S1 retirement; S0 and the original manifest stay unchanged.
                self.assertEqual("cd45c1be998ee7de2a217db2ad00e1688bd55a06", expected[path])
                expected[path] = "aed81c353771212cff21424a8c9e3d3ad75dd6ab"
                # D01-D3: one exact authorized S0 node-only migration; original manifest preserved.
                self.assertEqual("aed81c353771212cff21424a8c9e3d3ad75dd6ab", expected[path])
                expected[path] = "6f80d78495bb6d21fcc7bfb095795248e68d64c7"
                # R10-A preserves the original manifests and registers the exact source change.
                self.assertEqual("6f80d78495bb6d21fcc7bfb095795248e68d64c7", expected[path])
                expected[path] = "b8a440786d9809c732a98dbf4d111781a80ec0a3"
                # R10-B exact authorized anomaly-only evidence changes.
                self.assertEqual("b8a440786d9809c732a98dbf4d111781a80ec0a3", expected[path])
                expected[path] = "c5c84784588d6c93800afd4e97e226104de6e0f6"
                self.assertEqual("c5c84784588d6c93800afd4e97e226104de6e0f6", expected[path])
                expected[path] = "55139eefd2169ac3fff645814d90e8c04b9eec81"
                self.assertEqual("55139eefd2169ac3fff645814d90e8c04b9eec81", expected[path])
                expected[path] = "aa89673d39d93a02b573d0edc6ad788a77c26990"
                self.assertEqual("aa89673d39d93a02b573d0edc6ad788a77c26990", expected[path])
                expected[path] = "ec2f239a14fdac7c5dc033b66c933290286d63b0"
                # D01-F: precise single-entry retirement on top of R11-B.
                self.assertEqual("ec2f239a14fdac7c5dc033b66c933290286d63b0", expected[path])
                expected[path] = "3dcfc3c2158aea0d4115a60eff5f6e48e2ed6466"
                self.assertEqual("3dcfc3c2158aea0d4115a60eff5f6e48e2ed6466", expected[path])
                expected[path] = "08924d4e4e5f53e5bf92cbe4491d8f86140a6a83"
                self.assertEqual("08924d4e4e5f53e5bf92cbe4491d8f86140a6a83", expected[path])
                expected[path] = "a7b0c1814dd63d7068648491c8f8b5433fbcdad2"
                # M01-A: pin the exact reviewed R00 gate, including the previous diagnostic registration.
                self.assertEqual("a7b0c1814dd63d7068648491c8f8b5433fbcdad2", expected[path])
                expected[path] = "da007be71e0690977d4cafb45309856bc6ede80a"
                # M01-B: preserve all original source pins and add exact sequence migration.
                self.assertEqual("da007be71e0690977d4cafb45309856bc6ede80a", expected[path])
                expected[path] = "4aaddc3a795d9dcbe08c777e13ada929d68b5719"
                # M01-C: exact new source pins with every historical assertion retained.
                self.assertEqual("4aaddc3a795d9dcbe08c777e13ada929d68b5719", expected[path])
                expected[path] = "77885690640607670baa6c2c26e3f1dbd45c8f5a"
                # M02: register exact identity reuse blobs; original source inventory retained.
                self.assertEqual("77885690640607670baa6c2c26e3f1dbd45c8f5a", expected[path])
                expected[path] = "d422fe6bdf37180a49ab54f1feb31dec80bfb97e"
                # M01-D: retain the original inventory and exact reviewed classifier pin.
                self.assertEqual("d422fe6bdf37180a49ab54f1feb31dec80bfb97e", expected[path])
                expected[path] = "18001bb0aac4d57c1be2df57a001960aeff3e7b7"
                # M01-D2-A: exact ownership/payload admission changes only.
                self.assertEqual("18001bb0aac4d57c1be2df57a001960aeff3e7b7", expected[path])
                expected[path] = "7df8058d27f92a1d24cf3cb98267f1e0dc5bd50c"
                # M01-D2-B: exact sequence contract change without altering physical send proof.
                self.assertEqual("7df8058d27f92a1d24cf3cb98267f1e0dc5bd50c", expected[path])
                expected[path] = "6bd3738ced95cdbb1452e178cd0b1c1273a4a3f8"
                # M01-D2-C: exact source pins; original safety inventory unchanged.
                self.assertEqual("6bd3738ced95cdbb1452e178cd0b1c1273a4a3f8", expected[path])
                expected[path] = "e04c4ea54b8566c0b53911ce7bf6ef4351e519b1"
                # M01-E: retain all earlier exact inventory assertions.
                self.assertEqual("e04c4ea54b8566c0b53911ce7bf6ef4351e519b1", expected[path])
                expected[path] = "27f3ffefecde76f13e784d96af56615918f689a5"
                # M01-F: exact reviewed diagnostic classification, all prior checks retained.
                self.assertEqual("27f3ffefecde76f13e784d96af56615918f689a5", expected[path])
                expected[path] = "ac07c0c0d1c2dfa9d58d19ab741a5ad53846123f"
                self.assertEqual("ac07c0c0d1c2dfa9d58d19ab741a5ad53846123f", expected[path])
                expected[path] = "79c69439ccf206a8eb4501534531a9ee2b1143d2"
                # M01-E2: authorized exact source pin update, no inventory exemptions.
                self.assertEqual("79c69439ccf206a8eb4501534531a9ee2b1143d2", expected[path])
                expected[path] = "c45f82562a6c34ab6aadd84759cd42f6538800fe"
                self.assertEqual("c45f82562a6c34ab6aadd84759cd42f6538800fe", expected[path])
                expected[path] = "ba59ee7ba8084abba32bf024dd2f024bf2d12da4"
                self.assertEqual("ba59ee7ba8084abba32bf024dd2f024bf2d12da4", expected[path])
                expected[path] = "cfd3ae63d61c6068d2104a0df93bdfba87a48e33"
                # OCR binding repair: exact R00 append-only pin, no historical gate removed.
                self.assertEqual("cfd3ae63d61c6068d2104a0df93bdfba87a48e33", expected[path])
                expected[path] = "63f99bc27dd754e52d22d85ef064d812534671a0"
                # L10-A: exact reviewed private traversal source change; keep every prior pin.
                self.assertEqual("63f99bc27dd754e52d22d85ef064d812534671a0", expected[path])
                expected[path] = "c44de266dd0328da71d9387557a305ff1bf5b110"
                # L10-B: exact R00 append-only pin, preserve previous source freeze.
                self.assertEqual("c44de266dd0328da71d9387557a305ff1bf5b110", expected[path])
                expected[path] = "0e17e6d5b8e18d49535b4d9ca48334acd5ca94d1"
                # L10-C: exact R00 paired-cycle continuation; preserve all historical pins.
                self.assertEqual("0e17e6d5b8e18d49535b4d9ca48334acd5ca94d1", expected[path])
                expected[path] = "355ff5ffd1d7b1a45dd67a2e3927440eae0eefe7"
                # AI-OBS D01-B1: keep the entire R00 gate chain and pin the
                # exact successor registering both unchanged-history schema files.
                self.assertEqual("355ff5ffd1d7b1a45dd67a2e3927440eae0eefe7", expected[path])
                expected[path] = "cc2ae4828af052b16074fbd0fddfc280da92ede3"
                # AI-OBS D01-B2: retain B1 source pin and register exact
                # successor for the shared typed ingress conversion.
                self.assertEqual("cc2ae4828af052b16074fbd0fddfc280da92ede3", expected[path])
                expected[path] = "e6f2abfd586cfdf243ee9e38d4e069a50ac485cb"
                # D02: preserve B2's frozen guard and pin the reviewed evidence-only successor.
                self.assertEqual("e6f2abfd586cfdf243ee9e38d4e069a50ac485cb", expected[path])
                expected[path] = "6f333fda0f683c866b5659a2943a6b3c494485c8"
                # D02-R1..R6: preserve the D02 gate and add the exact reviewed successor.
                self.assertEqual("6f333fda0f683c866b5659a2943a6b3c494485c8", expected[path])
                expected[path] = "f61db7245471d2f710dd9923bac58f1e45c3edf0"
                # D02-R follow-up: exact append-only successor, original R00 and S0 proofs preserved.
                self.assertEqual("f61db7245471d2f710dd9923bac58f1e45c3edf0", expected[path])
                expected[path] = "a54afda3e18075b9855a69300667ed84470b7989"
                self.assertEqual("a54afda3e18075b9855a69300667ed84470b7989", expected[path])
                expected[path] = "ed761f12edc925c67b7bbdda5854716cbd7363fb"
                self.assertEqual("ed761f12edc925c67b7bbdda5854716cbd7363fb", expected[path])
                expected[path] = "0109076558975d197c3a1ff0b37880968706d32e"
                self.assertEqual("0109076558975d197c3a1ff0b37880968706d32e", expected[path])
                expected[path] = "94224a56029a68c844c9b2fb522ee3c921ba11c1"
                self.assertEqual("94224a56029a68c844c9b2fb522ee3c921ba11c1", expected[path])
                expected[path] = "7cd8f5442d1a17f32434e12d2885caa7b16e97c4"
                self.assertEqual("7cd8f5442d1a17f32434e12d2885caa7b16e97c4", expected[path])
                expected[path] = "b24edf581866318bbcb845d00d6d3ca7530de45e"
                # R05-E relocates the image order check to the actual image owner;
                # the original M04 manifest and every frozen action assertion remain pinned.
                path = "tools/architecture/test_m04_media_click_freeze.py"
                self.assertEqual("8e0e9acbc33eb5b0c41d57f99e2ac4e02e82088a", expected[path])
                expected[path] = "f459ec8dd8dfe0d93c6822a4990c3181dc67ec30"
                # R05-G moves the existing L07 gate to the actual shared owner
                # and adds owner/recovery/delegation mutation checks.
                path = "tools/architecture/verify_boundaries.py"
                self.assertEqual("713a0cfc1ed4617a37a31c66e1a0b056f42db1a3", expected[path])
                expected[path] = "f625a28a50f90ee07d6d32587a776c4a39fdc66a"
                # R07-B reviewed relocation to the existing observation owner.
                self.assertEqual("f625a28a50f90ee07d6d32587a776c4a39fdc66a", expected[path])
                expected[path] = "d38ca403c504f37db495383cbfd8c5ee60d8d942"
                # R07-E exact reviewed read lifecycle relocation.
                self.assertEqual("d38ca403c504f37db495383cbfd8c5ee60d8d942", expected[path])
                expected[path] = "89f4d091c964ff88d59a52d79aadd2721f883a4d"
                # R07-F exact reviewed send and child binding relocation.
                self.assertEqual("89f4d091c964ff88d59a52d79aadd2721f883a4d", expected[path])
                expected[path] = "f8c5b40f2dbf9ed8feac6985df441532998b7ef5"
                # R07-G exact reviewed paired lifecycle relocation.
                self.assertEqual("f8c5b40f2dbf9ed8feac6985df441532998b7ef5", expected[path])
                expected[path] = "8970502be84b80b5dcfab25cde196cbee26392fe"
                path = "tools/architecture/test_verify_boundaries.py"
                self.assertEqual("bec2d575a43477763c2309a04a9e6014ad39967a", expected[path])
                expected[path] = "06485947b2fda4007b4ef09d1371c06b2f745fb2"
                # R07-B reviewed relocation to the existing observation owner.
                self.assertEqual("06485947b2fda4007b4ef09d1371c06b2f745fb2", expected[path])
                expected[path] = "92633e6fdc095e6780325ec923712a249821194b"
            if field == "protected_test_files":
                # R11-B extends the existing legacy severity and incident admission tests.
                path = "core/src/test/kotlin/com/freedom/core/logging/RunLogBudgetPolicyTest.kt"
                self.assertEqual("b8decb728682de10decf67103ec03c024c4c8fde", expected[path])
                expected[path] = "851f840a31195a7b9c468783e25917ccecc505c4"
                self.assertEqual("851f840a31195a7b9c468783e25917ccecc505c4", expected[path])
                expected[path] = "f04e2799da2692d1a3a6a754915cb04914e84684"
                self.assertEqual("f04e2799da2692d1a3a6a754915cb04914e84684", expected[path])
                expected[path] = "8037c1a237bd0ca8ac14962497656bf6fcf830fb"
                # Prior diagnostic fix only added tests; keep the exact predecessor and replacement.
                self.assertEqual("8037c1a237bd0ca8ac14962497656bf6fcf830fb", expected[path])
                expected[path] = "ba4e51ba175f49ede147183ec4814a731afd1492"
                path = "app/src/test/java/com/freedom/ocr/OcrPerformanceDiagnosticsTest.kt"
                self.assertEqual("31a85b6d8a8ea69ac157a75c14d1f1d4c0f6133c", expected[path])
                expected[path] = "9746039d29c2f414d61435ed612c9094bc3f1db6"
            if field == "protected_test_files":
                # R11-A retains all prior tests and adds the device-observed system label case.
                path = "app/src/test/java/com/freedom/adapters/social/momo/MomoChatListSessionPolicyTest.kt"
                self.assertEqual("e2ffffc1ccc11b2d32e3c1d1e2fe675bd3544d93", expected[path])
                expected[path] = "bc6cbe8d17b26658565caa954ffbd88152bdc786"
                self.assertEqual("bc6cbe8d17b26658565caa954ffbd88152bdc786", expected[path])
                expected[path] = "24f00e8cbc0040b01ba8c4d8769d7d5253ec9497"
            if field == "protected_test_files":
                # R10-B CI adds assertions without removing existing recovery coverage.
                path = "app/src/test/java/com/freedom/application/runtime/RunSessionCoordinatorTest.kt"
                self.assertEqual("3aa98fc11bca6bfe5f838997a3da627e88ba915d", expected[path])
                expected[path] = "46864941e760c33e76cd06c8396bfa05ecab27eb"
            if field == "protected_test_files":
                # R10-A explicitly changes only the confirmed-row/unknown-status behavior.
                path = "app/src/test/java/com/freedom/adapters/social/momo/MomoInterceptionRecoveryPolicyTest.kt"
                self.assertEqual("cceade363e6d5f10a245154fccc3cbe09cdbc111", expected[path])
                expected[path] = "8f5ce67a1ca6715f0364ce394bc22cbc49ce54f9"
            if field == "protected_test_files":
                # R09-F CI: relocate the OCR artifact assertion to its verified delivery job.
                path = "app/src/test/java/com/freedom/architecture/ArchitectureBoundaryTest.kt"
                self.assertEqual("f7158e8658aafc9c58efd9d4fc6322fbc0178b1a", expected[path])
                expected[path] = "5de62c7a40ea101eb4a99291264fac0b617f0b1a"
            if field == "protected_test_files":
                # Reflection targets follow the actual owner; original regressions remain.
                for path, (previous, replacement) in {
                    "business/src/test/kotlin/com/freedom/features/aireply/AiReplyObservationRuntimeTest.kt": ("ebca85f52082cb8954bba1ce780e815f2f46a2e4", "2ac15e03b5ecc30548dc492f0c0a01ea9403d077"),
                    "business/src/test/kotlin/com/freedom/features/aireply/MomoPageObservationCoordinatorTest.kt": ("2ce47f253365ea3841b53eff4e0d30a073eca23a", "690d0330efb0dfce042ebae573f6b6fc41a186c9"),
                }.items():
                    self.assertEqual(previous, expected[path])
                    expected[path] = replacement
            if field == "protected_test_files":
                # R07-C keeps existing tests; binding fixtures target the true owner.
                for path, (previous, replacement) in {
                    "business/src/test/kotlin/com/freedom/features/aireply/AiReplyObservationRuntimeTest.kt": ("2ac15e03b5ecc30548dc492f0c0a01ea9403d077", "8751283ecb1586a67c4cd106387118f136019259"),
                    "business/src/test/kotlin/com/freedom/features/aireply/PrivateMessagesTraversalTaskExecutorTest.kt": ("1e274631f878868e244326214bacf091e289f4cf", "1434666f844bcbc6226cab2a44e439da68c59ed2"),
                }.items():
                    self.assertEqual(previous, expected[path])
                    expected[path] = replacement
            if field == "protected_test_files":
                # R07-D keeps existing regressions, moves binding fixture and adds owner tests.
                for path, (previous, replacement) in {
                    "business/src/test/kotlin/com/freedom/features/aireply/AiReplyObservationRuntimeTest.kt": ("8751283ecb1586a67c4cd106387118f136019259", "26bb2a5e7c6c89de865189270761b2986c2e7475"),
                    "business/src/test/kotlin/com/freedom/features/aireply/ReceivedGreetingsTaskFlowControllerTest.kt": ("d99439f0d216087371040251ab727b258df58f97", "3cd7cc0f0d195e4b011800e172b64db92b409811"),
                }.items():
                    self.assertEqual(previous, expected[path])
                    expected[path] = replacement
            if field == "protected_test_files":
                # R07-E retains existing assertions and adds same-window stale callback and cleanup coverage.
                for path, (previous, replacement) in {
                    "business/src/test/kotlin/com/freedom/features/aireply/AiReplyObservationRuntimeTest.kt": ("26bb2a5e7c6c89de865189270761b2986c2e7475", "e42a0caa2871b9661ace38bef5019bfd32397fe5"),
                    "business/src/test/kotlin/com/freedom/features/aireply/ChatMessageReadCoordinatorTest.kt": ("57ddd2f422245ec764ffede6e9ec347bcad1bcd8", "8c979b47f8638e8579b17dff8633434209665b98"),
                }.items():
                    self.assertEqual(previous, expected[path])
                    expected[path] = replacement
            if field == "protected_test_files":
                # R07-F adds receipt/child retirement and send-proof retry isolation tests.
                for path, (previous, replacement) in {
                    "business/src/test/kotlin/com/freedom/features/aireply/PrivateMessagesTraversalTaskExecutorTest.kt": ("1434666f844bcbc6226cab2a44e439da68c59ed2", "b65455085622625628eca5015ab53fbb0a5836ac"),
                    "business/src/test/kotlin/com/freedom/features/aireply/ChatMessageReadCoordinatorTest.kt": ("8c979b47f8638e8579b17dff8633434209665b98", "e89d9b105fbbd516a8346b639cf3e0eb6ad82ec5"),
                }.items():
                    self.assertEqual(previous, expected[path])
                    expected[path] = replacement
            if field == "protected_test_files":
                # R07-G: existing reflection fixture follows the real paired state owner.
                path = "business/src/test/kotlin/com/freedom/features/aireply/AiReplyObservationRuntimeTest.kt"
                self.assertEqual("e42a0caa2871b9661ace38bef5019bfd32397fe5", expected[path])
                expected[path] = "141287073659ea627d52443d2f8c9310c065dd21"
                self.assertEqual("141287073659ea627d52443d2f8c9310c065dd21", expected[path])
                expected[path] = "7e8de26954ace0052989e53c2661fcbb343f5810"
                # M01-E2 retains prior checks and tests structural-only recovery search.
                self.assertEqual("7e8de26954ace0052989e53c2661fcbb343f5810", expected[path])
                expected[path] = "26999857b0c9354839d198f07568399dcfbfbdd4"
                self.assertEqual("26999857b0c9354839d198f07568399dcfbfbdd4", expected[path])
                expected[path] = "72ebbb13b8d73846466dad0dc545b872944a740e"
                # L10-B: append card-route fixtures, preserve all existing runtime assertions.
                self.assertEqual("72ebbb13b8d73846466dad0dc545b872944a740e", expected[path])
                expected[path] = "4eeff8c7b75035efd15bc897fdb127708dc91ce0"
                # L10-C: append quota, safe return, and cycle regression assertions.
                self.assertEqual("4eeff8c7b75035efd15bc897fdb127708dc91ce0", expected[path])
                expected[path] = "0f8dfb8b79550e8bb80b241861eb68a4e874c7d9"
                # L10-C CI: exact window-consistent fixture correction, keep original quota assertions.
                self.assertEqual("0f8dfb8b79550e8bb80b241861eb68a4e874c7d9", expected[path])
                expected[path] = "96eb243dbbfd05dfd3120b691790ead66f5d31d4"
                # L10-C CI: execute existing startup stability callbacks, retain exact fixture history.
                self.assertEqual("96eb243dbbfd05dfd3120b691790ead66f5d31d4", expected[path])
                expected[path] = "0fc9017280d4536e6e4b5548a56517a7efd3337f"
                # User-accepted 2026-11-29 device behavior: preserve all earlier tests.
                self.assertEqual("0fc9017280d4536e6e4b5548a56517a7efd3337f", expected[path])
                expected[path] = "a69d2390da7cfd8fc02fcd2418c90bd5b64f9775"
                # L09: retain live safety tests; migrate authorized initial direction assertions.
                for path, (previous, current) in {
                    "app/src/test/java/com/freedom/adapters/social/momo/MomoReceivedGreetingsEntryPositionMemoryTest.kt": ("5636a462bb4efaa0cee3a1a397189cc9df5736d6", "67ada213cb9eb02b091fcfb1aac71161cd393b5c"),
                    "app/src/test/java/com/freedom/adapters/social/momo/MomoReceivedGreetingsEntrySearchControllerTest.kt": ("9059e0331d3196c3733df780317e5cc1e8929a97", "0c3544202c7b105384f2434a3790e4ada620b8b0"),
                }.items():
                    self.assertEqual(previous, expected[path])
                    expected[path] = current
            if field == "protected_test_files":
                # R08-B: source assertions follow the actual Feature owner; all platform gates remain.
                path = "app/src/test/java/com/freedom/architecture/AccountBrowseManualHandoffBoundaryTest.kt"
                self.assertEqual("3ae02f95b291a0bf127794d4ffdb1f9fd9d57f84", expected[path])
                expected[path] = "3b0f76367242cf64aa4f4e498e17b4252971e61d"
            if field == "protected_test_files":
                # R09-B adds live region refresh reset/cancel regression without deleting any test.
                path = "business/src/test/kotlin/com/freedom/features/aireply/MomoPageObservationCoordinatorTest.kt"
                self.assertEqual("690d0330efb0dfce042ebae573f6b6fc41a186c9", expected[path])
                expected[path] = "2196239ec6feb94c51eb6bc6a70e87e2c51b977b"
            if field == "protected_test_files":
                # D01-B CI: the authorized retired ZIP must be absent, not present.
                path = "app/src/test/java/com/freedom/architecture/FloatingWindowLifecycleBoundaryTest.kt"
                self.assertEqual("b7e725a22c349128aa720bf32fa8e13f95336ca9", expected[path])
                expected[path] = "9dc38c8285e88d2d30f033f414f46b7111e6eab2"
                # D01-C: preserve historical floating checks and update only authorized menu expectations.
                self.assertEqual("9dc38c8285e88d2d30f033f414f46b7111e6eab2", expected[path])
                expected[path] = "0d3ac1e093e9a90f10290a2d11c463a94bcfe160"
            if field == "protected_test_files":
                # D01-D1: move legacy batch regression to the actual unified packager.
                path = "app/src/test/java/com/freedom/ui/logs/SessionSampleArchiveManagerTest.kt"
                self.assertEqual("755a8f1aa7c51037e3c1036223ea9e733d313423", expected[path])
                expected[path] = "efbc15dfc2c46e3c976caa10270e07c34aa2fa25"
            if field == "protected_test_files":
                # D01-D2: migrate the retired Activity presentation checks to the live overlays.
                path = "app/src/test/java/com/freedom/architecture/AccessibilityInspectorPipelineBoundaryTest.kt"
                self.assertEqual("14aa980f91bd9478b45b95790593439bd27167aa", expected[path])
                expected[path] = "8acfe58fc2d9d9f6f6d6e0958a794c8b4b0e8bbb"
            if field == "protected_test_files":
                # D01-D3: exact migration of obsolete manual/legacy highlight assertions.
                for path, (previous, current) in {
                    "app/src/test/java/com/freedom/application/monitor/AccessibilityTreePreviewUseCaseTest.kt": ("417e63bb7d8e5c608211a9e3e099f9dce7c995a1", "2a5e14313b881369cf894e2f5cbe3545402b0e92"),
                    "app/src/test/java/com/freedom/architecture/AccessibilityInspectorPipelineBoundaryTest.kt": ("8acfe58fc2d9d9f6f6d6e0958a794c8b4b0e8bbb", "36011d6f7db2726e0b056c0ad9a8e72c54dbe258"),
                    "app/src/test/java/com/freedom/application/monitor/GlobalNodeLayoutVisualizationUseCaseTest.kt": ("9534769443d7ca8376b72829b2da0fe5d3b9a5eb", "906ff57e562b332da26a31e2c4c3a42363fe90e9"),
                }.items():
                    self.assertEqual(previous, expected[path])
                    expected[path] = current
            if field == "protected_test_files":
                # D01-F: migrate only the superseded independent export UI contracts.
                for path, (previous, current) in {
                    "app/src/test/java/com/freedom/architecture/FloatingWindowLifecycleBoundaryTest.kt": ("0d3ac1e093e9a90f10290a2d11c463a94bcfe160", "8d4163a5a7394a238e917bbc787403fc47f6698a"),
                    "app/src/test/java/com/freedom/architecture/FloatingActionEntryPointBoundaryTest.kt": ("27416bcc19dae641b198dd575cea612ad668d5d2", "5546d264f456e81737a5d43718866171626a3625"),
                }.items():
                    self.assertEqual(previous, expected[path])
                    expected[path] = current
            if field == "protected_rule_files":
                # G01-E: only the explicitly approved append-only AGENTS governance navigation.
                # Preserve the original manifest pin and verify the exact new full blob.
                path = "AGENTS.md"
                self.assertEqual("e0879a754be35699d0cc8741caa4e31cccd1aa1b", expected[path])
                expected[path] = "edb31ea66ae4ff5f6fd8aea0dd3b347c7cf8352f"
                # BGP-01: authorized append-only policy entry; retain G01-E prefix.
                self.assertEqual("edb31ea66ae4ff5f6fd8aea0dd3b347c7cf8352f", expected[path])
                expected[path] = "7f6ab1cfbc5f5b54de2c8c4e0e2dd1638774bcdd"
                # BGP-02: append-only scope clarification; historical evidence remains pinned.
                self.assertEqual("7f6ab1cfbc5f5b54de2c8c4e0e2dd1638774bcdd", expected[path])
                expected[path] = "fe501386c5401f260cf407d86ab71fda95990762"
            if field == "protected_test_files":
                # M01-D2-C: append confirmed-row index regression; retain historical tests.
                path = "business/src/test/kotlin/com/freedom/features/aireply/domain/message/ChatMessageObservationIndexTest.kt"
                self.assertEqual("11f70a6154b4a1bb5bee6de70d5ef14342b90c25", expected[path])
                expected[path] = "55f730721f135061e30871922fb77a8ebf9f7a9d"
            issues.extend(evidence_violations(ROOT, expected))
        # New R04 regression evidence is pinned independently of the historical inventory.
        issues.extend(evidence_violations(ROOT, {
            "app/src/test/java/com/freedom/adapters/social/momo/R04MomoReadOnlyMigrationTest.kt":
                "08cbddbca8ff6c96e484a6e823e69af95dd4f6cd",
        }))
        issues.extend(evidence_violations(ROOT, {
            "tools/architecture/test_pp_r04_node_read_migration.py": "1917bd9733e5b0f568479dd037ae78421b13d5bb",
        }))
        issues.extend(evidence_violations(ROOT, {
            "tools/architecture/test_pp_r04_greeting_message_migration.py": "c45b6c2b48bd097176ab561fe745c552d6d78dda",
        }))
        issues.extend(evidence_violations(ROOT, {
            "tools/architecture/test_pp_r04_helper_convergence.py": "4ccda56f57cdc0ba5800eea0f89a6a658872d815",
            "app/src/test/java/com/freedom/adapters/social/momo/R04HelperConvergenceTest.kt": "6f77d80b80e821eb0d8a2896f25410ec741e5d3d",
        }))
        issues.extend(evidence_violations(ROOT, {
            "tools/architecture/test_pp_r05_inbox_identity_migration.py": "df493ddb2d84b33685aa4eeb4e0d745dcff1f18f",
            "app/src/test/java/com/freedom/adapters/social/momo/R05InboxIdentityStateTest.kt": "8980b617f388e0c6db11ffe13ce85d86d81ad4fa",
        }))
        r05_greetings_evidence = {
            "tools/architecture/test_pp_r05_greetings_state_migration.py": "88c59b0c367dd8fa211c038755c81dbf9e77b6bd",
            "app/src/test/java/com/freedom/adapters/social/momo/R05GreetingsStateTest.kt": "0668e9b39fa6add20b716eb4493c9f0e05726b2d",
        }
        path = "tools/architecture/test_pp_r05_greetings_state_migration.py"
        self.assertEqual("88c59b0c367dd8fa211c038755c81dbf9e77b6bd", r05_greetings_evidence[path])
        r05_greetings_evidence[path] = "fbc05d78d20c0197d6da3af339ac2a63f06b7ef7"
        self.assertEqual("fbc05d78d20c0197d6da3af339ac2a63f06b7ef7", r05_greetings_evidence[path])
        r05_greetings_evidence[path] = "8a61eccef7788539cb0b0f6630020b3eba7e5928"
        issues.extend(evidence_violations(ROOT, r05_greetings_evidence))
        # M02 CI: reconstruct the exact previous owner before the original R05-C checks.
        r05_avatar_evidence = {
            "tools/architecture/test_pp_r05_avatar_transaction_migration.py": "bc2f436b5719fdf40b0c78b13d04c8f87823266b",
            "app/src/test/java/com/freedom/adapters/social/momo/R05AvatarTransactionMigrationTest.kt": "79598dad5eb51d53187a91dbf97d48dc89b0d8fa",
        }
        path = "tools/architecture/test_pp_r05_avatar_transaction_migration.py"
        self.assertEqual("bc2f436b5719fdf40b0c78b13d04c8f87823266b", r05_avatar_evidence[path])
        r05_avatar_evidence[path] = "d6e7ebd1a89ebca991a440b30617d9c4c9d49437"
        issues.extend(evidence_violations(ROOT, r05_avatar_evidence))
        # R05-D adds an exact inverse reconstruction of the prior R05-C source.
        reviewed_migration_evidence = {
            "tools/architecture/test_pp_r05_draft_transaction_migration.py": "624e2df6d11189e26cbde371e413a12287cdb096",
            "tools/architecture/test_pp_r05_image_transaction_migration.py": "b6c9382900c53b460de1bd403f98373dffde004b",
            "tools/architecture/test_pp_r05_interception_transaction_migration.py": "983a9908e70616b0298e48a532c0b8cadb1414d8",
            "tools/architecture/test_pp_r05_follow_up_boundary_migration.py": "6d1103b2b8a7c7e4bdafd0e56d56436f4da5a573",
            "tools/architecture/test_pp_r05_facade_convergence.py": "5422e057795e4b30d6dde17123f7301d8a98fe46",
            "tools/architecture/test_pp_r05_integration_acceptance.py": "cb2537f571b13e7114f0ba4ecc8aba79785c43d8",
            "tools/architecture/test_pp_r06_page_evidence_migration.py": "75bb710a68fffd979258b4b7f453694cc86cfa40",
            "tools/architecture/test_pp_r06_private_candidate_migration.py": "4c75d9113449ceea34488255cc96471e0c194a1c",
            "tools/architecture/test_pp_r06_greeting_evidence_migration.py": "00f7dec146b9c7ce7eced4b146c94fe7443c7d0b",
            "tools/architecture/test_pp_r06_message_read_evidence_migration.py": "8f650cc1b7ffe73c9ed03f3d848ae97c97821a16",
            "business/src/test/kotlin/com/freedom/features/aireply/ReceivedGreetingsChatEvidenceTest.kt": "f2621a1c7cd67e765b593b417bdba550e082e78d",
        }
        # R06-F prepends the exact inverse to R06-E; retain its historical pin.
        path = "tools/architecture/test_pp_r06_message_read_evidence_migration.py"
        self.assertEqual("8f650cc1b7ffe73c9ed03f3d848ae97c97821a16", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "182f702579c5d26c5b592935e3abf5660da6882d"
        path = "tools/architecture/test_pp_r06_diagnostics_migration.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "b8aa9ab9b90a3b9549efcf69545977b129a8cf29"
        # R06-G protects the integrated ownership and reconstruction gate.
        path = "tools/architecture/test_pp_r06_integration_acceptance.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "9b37f8e5acbdeff306fba0ac78a1dac50c7cd735"
        # R07-B preserves the R06 inverse chain and moves the state owner assertion.
        for path, (previous, replacement) in {
            "tools/architecture/test_pp_r06_diagnostics_migration.py": ("b8aa9ab9b90a3b9549efcf69545977b129a8cf29", "d6c8f93abc902986c7e70cb6f5b7f2b7b284e276"),
            "tools/architecture/test_pp_r06_integration_acceptance.py": ("9b37f8e5acbdeff306fba0ac78a1dac50c7cd735", "9b6be1181f0d057c56037853c004b5bd6f32c6fa"),
        }.items():
            self.assertEqual(previous, reviewed_migration_evidence[path])
            reviewed_migration_evidence[path] = replacement
        path = "tools/architecture/test_pp_r07_page_observation_migration.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "f2620e02c77dea679f3a44f8ab71215d5d67be51"
        # R07-C preserves the complete historical inverse chain and true state ownership.
        for path, (previous, replacement) in {
            "tools/architecture/test_pp_r07_page_observation_migration.py": ("f2620e02c77dea679f3a44f8ab71215d5d67be51", "7926398e95b7f7ededa760b3d0ba93b2e9222e9f"),
            "tools/architecture/test_pp_r06_integration_acceptance.py": ("9b6be1181f0d057c56037853c004b5bd6f32c6fa", "0c1322687be5cb454b8d65d0a98a1113611abd25"),
        }.items():
            self.assertEqual(previous, reviewed_migration_evidence[path])
            reviewed_migration_evidence[path] = replacement
        path = "tools/architecture/test_pp_r07_private_visit_migration.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "b8f63983f68c2949c2145234c2225ac8e4bfbfe6"
        # R07-C CI fix: preserve R06-B mutation coverage at its relocated live binding owner.
        path = "tools/architecture/test_pp_r06_page_evidence_migration.py"
        self.assertEqual("75bb710a68fffd979258b4b7f453694cc86cfa40", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "1505d976cf8940d96a936b1bdda5d05ef216199d"
        # R07-C compile-only repair extends the inverse and rejected-call mutation coverage.
        path = "tools/architecture/test_pp_r07_private_visit_migration.py"
        self.assertEqual("b8f63983f68c2949c2145234c2225ac8e4bfbfe6", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "eaf74669222604021c1b940c371a7db516a8cda6"
        # R07-D preserves the earlier inverse chain and moves the live binding owner.
        for path, (previous, replacement) in {
            "tools/architecture/test_pp_r07_private_visit_migration.py": ("eaf74669222604021c1b940c371a7db516a8cda6", "c5064427432b478d91fc4d0a90e4a3c029e251bd"),
            "tools/architecture/test_pp_r06_integration_acceptance.py": ("0c1322687be5cb454b8d65d0a98a1113611abd25", "1539db80216a866c908b27d2d6061964dc32862e"),
        }.items():
            self.assertEqual(previous, reviewed_migration_evidence[path])
            reviewed_migration_evidence[path] = replacement
        path = "tools/architecture/test_pp_r07_greeting_visit_migration.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "8666cfb7f9d66e2c3e9eafc429349bec775fc507"
        # R07-E preserves the historical inverse chain and live owner checks.
        for path, (previous, replacement) in {
            "tools/architecture/test_pp_r07_greeting_visit_migration.py": ("8666cfb7f9d66e2c3e9eafc429349bec775fc507", "53334ae767ecedd73b214e7696d27ea67ecda9fa"),
            "tools/architecture/test_pp_r06_integration_acceptance.py": ("1539db80216a866c908b27d2d6061964dc32862e", "0b49878a13d91daa5141dd19ff71b3a9d1f57e0a"),
        }.items():
            self.assertEqual(previous, reviewed_migration_evidence[path])
            reviewed_migration_evidence[path] = replacement
        path = "tools/architecture/test_pp_r07_message_read_lifecycle_migration.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "7c1c21b4643d7e32b1b5a4b622c9bd0bfda0bc6d"
        # R07-E compile-only repair extends exact inverse and explicit type protection.
        path = "tools/architecture/test_pp_r07_message_read_lifecycle_migration.py"
        self.assertEqual("7c1c21b4643d7e32b1b5a4b622c9bd0bfda0bc6d", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "019f92291a5d403f4f13cc5c11c6933dbf265628"
        # R07-F exact inverse of Runtime and both existing owners preserves all prior gates.
        for path, (previous, replacement) in {
            "tools/architecture/test_pp_r07_message_read_lifecycle_migration.py": ("019f92291a5d403f4f13cc5c11c6933dbf265628", "8786781e3e7e012d97fbe2185bebc6e524fe5568"),
            "tools/architecture/test_pp_r07_private_visit_migration.py": ("c5064427432b478d91fc4d0a90e4a3c029e251bd", "84960e17041e918580fbf9720343d236e72c3e00"),
            "tools/architecture/test_pp_r06_integration_acceptance.py": ("0b49878a13d91daa5141dd19ff71b3a9d1f57e0a", "cb56d2aa25ddcf787ce349a217936534a6b45fa0"),
        }.items():
            self.assertEqual(previous, reviewed_migration_evidence[path])
            reviewed_migration_evidence[path] = replacement
        path = "tools/architecture/test_pp_r07_send_follow_up_lifecycle_migration.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "9e4dc213fa52a4e7a7d5747523ba7922562e7aa8"
        # R07-G extends the exact inverse chain; historical assertions remain.
        path = "tools/architecture/test_pp_r07_send_follow_up_lifecycle_migration.py"
        self.assertEqual("9e4dc213fa52a4e7a7d5747523ba7922562e7aa8", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "edbd28d0d71fd21cb159de419b64c345af7076ce"
        path = "tools/architecture/test_pp_r07_paired_task_lifecycle_migration.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "d9b311939034c99a543e35cd1ff0a2942e327a7d"
        # R07-H extends the historical inverse chain without changing prior assertions.
        path = "tools/architecture/test_pp_r07_paired_task_lifecycle_migration.py"
        self.assertEqual("d9b311939034c99a543e35cd1ff0a2942e327a7d", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "aec54c7b4d1f670d3266991ecbc4eaae1b9da9ac"
        # L10-C: R07-G keeps its original owner inverse behind the exact quota change.
        self.assertEqual("aec54c7b4d1f670d3266991ecbc4eaae1b9da9ac", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "6275a56f518eaf3f29b64328480221f4932e94e1"
        path = "tools/architecture/test_pp_r07_recovery_lifecycle_migration.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "c0e59b4d2737c36fd5b565a21078d9a9e3950e52"
        # R07-I integrated acceptance: preserve all historical evidence and pin the new test.
        path = "tools/architecture/test_pp_r07_integration_acceptance.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "b3afef44df7cc76510d23862e4849d0db93a6697"
        # R08-A preserves all existing evidence and pins the exact inverse.
        path = "tools/architecture/test_pp_r08_draft_diagnostics_migration.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "630af8b38c711dfc3660d350296ef28447e7c5ba"
        # R08-B preserves prior evidence and pins exact migration of source assertions.
        path = "tools/architecture/test_pp_r08_browse_runtime_migration.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "e618aa641cc85c401cba9656b1ca29c70e0b8481"
        # R08-C preserves all historical inverse checks and pins the new direct tests.
        path = "tools/architecture/test_pp_r07_send_follow_up_lifecycle_migration.py"
        self.assertEqual("edbd28d0d71fd21cb159de419b64c345af7076ce", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "9aeb3c8b2a21a49276e1d330dec8faf102fd5e7e"
        for path, replacement in {
            "tools/architecture/test_pp_r08_private_viewport_policy_migration.py": "5fbe0ee152b30e1f05e67d3bb07c6e21f8ed1347",
            "business/src/test/kotlin/com/freedom/features/aireply/ports/R08PrivateViewportPolicyTest.kt": "7782eff5c10d273eaa61706da7c5c5b9d585d961",
        }.items():
            self.assertNotIn(path, reviewed_migration_evidence)
            reviewed_migration_evidence[path] = replacement
        # R08-C test-only correction: existing decoder retains its marker prefix.
        path = "business/src/test/kotlin/com/freedom/features/aireply/ports/R08PrivateViewportPolicyTest.kt"
        self.assertEqual("7782eff5c10d273eaa61706da7c5c5b9d585d961", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "b2749e4b4739c6f6c9f8c155751117d8d29789cd"
        # R08-D preserves historical evidence and pins exact presentation migration.
        path = "tools/architecture/test_pp_r08_activity_export_presentation_migration.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "d17659994930f521942b574fd0e7dec3b8f5acd8"
        # R08-E preserves historical evidence and pins the exact inverse.
        path = "tools/architecture/test_pp_r08_diagnostic_serialization_migration.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "f34263967f041f6f9e0734fc4388e2dbe58909d2"
        # R08-F retains all historical evidence and pins direct behavior and exact inverse.
        for path, replacement in {
            "tools/architecture/test_pp_r08_composition_history_migration.py": "bed8d6302c2a573fa318bdd3a130a368436b77ec",
            "business/src/test/kotlin/com/freedom/features/conversation/domain/contact/R08DraftHistoryPreloadTest.kt": "74da3cfefa90d189fa1541786cf7f8211e691b6b",
        }.items():
            self.assertNotIn(path, reviewed_migration_evidence)
            reviewed_migration_evidence[path] = replacement
        # R08-G exact evidence and interface contract reconstruction.
        path = "tools/architecture/test_pp_r08_chat_page_contract_migration.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "45252af931dc11bcff7f934e36d111abb857dae1"
        # R08-H exact inverse and direct read fallback tests.
        for path, replacement in {
            "tools/architecture/test_pp_r08_momo_read_fallback_convergence.py": "4cb01a2609b86c0d3d6ab4bc4ae310b49dd7ca5b",
            "app/src/test/java/com/freedom/adapters/social/momo/R08MomoNodeReadFallbacksTest.kt": "86e2878392bc9cfe751c6e5f090669b8c14c0e55",
        }.items():
            self.assertNotIn(path, reviewed_migration_evidence)
            reviewed_migration_evidence[path] = replacement
        # M01-A: preserve R08-H's original inverse and add the exact reader migration inverse.
        path = "tools/architecture/test_pp_r08_momo_read_fallback_convergence.py"
        self.assertEqual("4cb01a2609b86c0d3d6ab4bc4ae310b49dd7ca5b", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "277f2406b4f4cbb6ed6615d275e1ad5e9f050b1c"
        # M01-B: add the exact inverse to reconstruct M01-A before R08-H.
        self.assertEqual("277f2406b4f4cbb6ed6615d275e1ad5e9f050b1c", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "3c0500fd34eb3a3821b1641f10e54d3a3bcfa9fe"
        # R09-A: additional whole-checkout coverage and domain ownership evidence.
        path = "tools/architecture/test_pp_r09a_repository_acceptance.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "3976325d97ac6c1ee70da31a39f5c5fb3f5f6d9a"
        # R09-A CI audit: pin the exact known excluded, declaration-free history placeholder.
        self.assertEqual("3976325d97ac6c1ee70da31a39f5c5fb3f5f6d9a", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "ca9b2b6b5d84ef0c2b8d447bfd3a280a66a03f69"
        # R09-B extends historical reconstruction by one exact inverse and prohibits the retired field.
        for path, (previous, replacement) in {
            "tools/architecture/test_pp_r07_page_observation_migration.py": ("7926398e95b7f7ededa760b3d0ba93b2e9222e9f", "26bf86bf75b6038197b7c25daa6dc6b3c4933bfe"),
            "tools/architecture/test_pp_r07_integration_acceptance.py": ("b3afef44df7cc76510d23862e4849d0db93a6697", "49cef760108aa85a1f5cdc9950ea6a45a87282b9"),
            "tools/architecture/test_pp_r06_integration_acceptance.py": ("cb56d2aa25ddcf787ce349a217936534a6b45fa0", "2229644b6a27918cf80832353cf0b9427b9c2b95"),
            "tools/architecture/test_pp_r07_recovery_lifecycle_migration.py": ("c0e59b4d2737c36fd5b565a21078d9a9e3950e52", "bfd4780e475a99c717e595d6c9f3d6855f9cb2ed"),
        }.items():
            self.assertEqual(previous, reviewed_migration_evidence[path])
            reviewed_migration_evidence[path] = replacement
        path = "tools/architecture/test_pp_r09b_legacy_cleanup.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "4822d269aa6e799b72111f6ac386858e853c5ae5"
        # M01-C: original R09-B inverse still reconstructs the exact prior runtime.
        self.assertEqual("4822d269aa6e799b72111f6ac386858e853c5ae5", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "99e0fd5d1484a35ef5e3fe86283c1e6da1562f6d"
        path = "tools/architecture/test_pp_r09b_legacy_inventory.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "3e5c5d0e7f913113749e72133e101cb28091ccea"
        # R09-B1/B2/B3 exact inverse and direct HTTP regression evidence.
        for path, replacement in {
            "tools/architecture/test_pp_r09b_followup_cleanup.py": "1a07053392e4699bc752edf40ddc47c0ad81090d",
            "app/src/test/java/com/freedom/adapters/ai/AiHttpTransportSupportTest.kt": "3fd5846c0af9bbc31d00f0cb08add604f40bb9d8",
        }.items():
            self.assertNotIn(path, reviewed_migration_evidence)
            reviewed_migration_evidence[path] = replacement
        # R09-B1 CI: retain exact historical patch evidence and enforce restored live contract.
        path = "tools/architecture/test_pp_r09b_followup_cleanup.py"
        self.assertEqual("1a07053392e4699bc752edf40ddc47c0ad81090d", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "3838580c5e544cd360a2503f78113f423008443a"
        # R09-C additional whole-source and combined runtime authority regression evidence.
        for path, replacement in {
            "tools/architecture/test_pp_r09c_authority_acceptance.py": "33bba22ec8750c58b7005ef2c86d18c09f8f8bfa",
            "app/src/test/java/com/freedom/application/runtime/R09cPageWriteAuthorityTest.kt": "0b18cc0940e3a65e09d46b503ebd59d462718141",
        }.items():
            self.assertNotIn(path, reviewed_migration_evidence)
            reviewed_migration_evidence[path] = replacement
        # R09-D exact historical inverse and new async/recovery test evidence.
        path = "tools/architecture/test_pp_r08_composition_history_migration.py"
        self.assertEqual("bed8d6302c2a573fa318bdd3a130a368436b77ec", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "83b0e32117415b1d924c9c418b2a77e956d51fcd"
        for path, replacement in {
            "tools/architecture/test_pp_r09d_recovery_acceptance.py": "f348c1c15287c55740e4bb425355e9a97a07791c",
            "business/src/test/kotlin/com/freedom/features/recovery/R09dRecoveryIsolationTest.kt": "6be49782b3a36b78b384def1b50549287510271e",
            "business/src/test/kotlin/com/freedom/features/conversation/domain/contact/R09dDraftHistoryIsolationTest.kt": "6cf04b6a45b5bfbd6465246bfe45b1e484383083",
        }.items():
            self.assertNotIn(path, reviewed_migration_evidence)
            reviewed_migration_evidence[path] = replacement
        # R09-F: exact additional APK delivery guard evidence.
        path = "tools/architecture/test_pp_r09f_apk_delivery.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "0e5244a48297dee14ba617b4c916d5961ab62df0"
        # D01-B: retain R08-D inverse and pin the exact retirement regression.
        path = "tools/architecture/test_pp_r08_activity_export_presentation_migration.py"
        self.assertEqual("d17659994930f521942b574fd0e7dec3b8f5acd8", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "4e9b6e41c6368cc2719b20600ff4a58389a57d17"
        path = "tools/architecture/test_pp_d01b_node_zip_retirement.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "3fdc82bc0c55b47f47ae544f8fa08c29b9feaa31"
        # D01-C preserves the D01-B inverse, extending it by an exact reviewed change.
        self.assertEqual("3fdc82bc0c55b47f47ae544f8fa08c29b9feaa31", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "37b9ed6d70d625b1412b6496e3ca89920ec93db2"
        for path, replacement in {
            "tools/architecture/test_pp_d01c_combined_export_migration.py": "57e04ae8b0de0f182ee7c31417c1e76b7404875f",
            "app/src/test/java/com/freedom/ui/logs/D01cCombinedExportTest.kt": "73bd68e842bf5c010f56aa0b0047d1bd34cf3db1",
        }.items():
            self.assertNotIn(path, reviewed_migration_evidence)
            reviewed_migration_evidence[path] = replacement
        # D01-D1: keep the D01-C inverse and extend it with exact old-writer retirement.
        path = "tools/architecture/test_pp_d01c_combined_export_migration.py"
        self.assertEqual("57e04ae8b0de0f182ee7c31417c1e76b7404875f", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "311ad0b9c0537385fbe7c5b53087cf89c9942d30"
        path = "tools/architecture/test_pp_d01d1_batch_packager_retirement.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "80a7acc2c6f867ad14d153266434c362d39f5589"
        # D01-D2: preserve historical inspector tests and require retired symbols absent.
        path = "tools/architecture/test_pp_d01d2_legacy_inspector_retirement.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "121afa08950dfa3caad75e9b5d07ed4239be6d51"
        # D01-D3: retain exact historical proofs through the authorized inverse.
        for path, (previous, current) in {
            "tools/architecture/test_pp_d01b_node_zip_retirement.py": ("37b9ed6d70d625b1412b6496e3ca89920ec93db2", "f0ed49a254ff293e198ac44eb15ae19b64e3c8c3"),
            "tools/architecture/test_pp_d01d2_legacy_inspector_retirement.py": ("121afa08950dfa3caad75e9b5d07ed4239be6d51", "1d7fde2b059b8d742cc74962fa7fd7c0997756e7"),
            "tools/architecture/test_pp_r05_facade_convergence.py": ("5422e057795e4b30d6dde17123f7301d8a98fe46", "70b530adc1f034b2d17ac801aec67d614d52cb14"),
            "tools/architecture/test_pp_r08_composition_history_migration.py": ("83b0e32117415b1d924c9c418b2a77e956d51fcd", "c22692bc7c38cfb81af3fedde4ebd4eed69342e9"),
        }.items():
            self.assertEqual(previous, reviewed_migration_evidence[path])
            reviewed_migration_evidence[path] = current
        path = "tools/architecture/test_pp_d01d3_legacy_node_cache_retirement.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "fed2bc5b09ee2e2afceb9f8c5a425ce5687bbe62"
        # D01-D4: add independent repository reference and integration regression evidence.
        path = "tools/architecture/test_pp_d01d4_node_export_reference_regression.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "d069e1b60408b2cb4789286d4b62be93bc091cc2"
        # R10-A exact inverse chain; no exemptions from prior proofs.
        path = "tools/architecture/test_pp_d01d3_legacy_node_cache_retirement.py"
        self.assertEqual("fed2bc5b09ee2e2afceb9f8c5a425ce5687bbe62", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "01dba43f13ccde5ac9dc4cbe1329a3b64c8ebfc4"
        path = "tools/architecture/test_pp_r05_interception_transaction_migration.py"
        self.assertEqual("983a9908e70616b0298e48a532c0b8cadb1414d8", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "99c84268d3aabfe5e2d0f706a04e190069df42b8"
        path = "tools/architecture/test_pp_r10a_child_component_evidence.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "b7d7dbdcfcc577811a7afebac7ffb4848c41fe08"
        # R10-B retains exact R05/R08/D01/R10-A evidence through the new inverse.
        for path, (previous, current) in {
            "tools/architecture/test_pp_d01d3_legacy_node_cache_retirement.py": ("01dba43f13ccde5ac9dc4cbe1329a3b64c8ebfc4", "858fc5406a128aa2382c8fb7f075748eaa48b439"),
            "tools/architecture/test_pp_r05_follow_up_boundary_migration.py": ("6d1103b2b8a7c7e4bdafd0e56d56436f4da5a573", "90ed4837b5490d63052955d1f7044be414415db6"),
            "tools/architecture/test_pp_r08_diagnostic_serialization_migration.py": ("f34263967f041f6f9e0734fc4388e2dbe58909d2", "32c7240b5e60dd0a14cce4c0195334e87129adbc"),
            "tools/architecture/test_pp_r10a_child_component_evidence.py": ("b7d7dbdcfcc577811a7afebac7ffb4848c41fe08", "fc0f64ee9a4d1fdfb32dd51ab21cd7603d084e1d"),
        }.items():
            self.assertEqual(previous, reviewed_migration_evidence[path])
            reviewed_migration_evidence[path] = current
        for path, current in {
            "tools/architecture/test_pp_r10b_anomaly_node_evidence.py": "2553cece41e3f6c65d9ccc36e20701d1d2ec5c48",
            "app/src/test/java/com/freedom/data/R10bAnomalyNodeEvidenceTest.kt": "a290b0452bd0269a90ca7d9aad2c5419041a7fd8",
        }.items():
            self.assertNotIn(path, reviewed_migration_evidence)
            reviewed_migration_evidence[path] = current
        # R10-B CI correction preserves the prior source through exact inverse evidence.
        path = "tools/architecture/test_pp_r10b_anomaly_node_evidence.py"
        self.assertEqual("2553cece41e3f6c65d9ccc36e20701d1d2ec5c48", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "c1ddb6fc807b820a262664c9be3723099e5b04f3"
        # D01-F keeps historical exact inverse checks and adds the single live entry regression.
        for path, (previous, current) in {
            "tools/architecture/test_pp_d01c_combined_export_migration.py": ("311ad0b9c0537385fbe7c5b53087cf89c9942d30", "ced936c57ed9f9c19a787147cd2dafc4257bb049"),
            "tools/architecture/test_pp_d01b_node_zip_retirement.py": ("f0ed49a254ff293e198ac44eb15ae19b64e3c8c3", "b1b3a2158beb780fdd140d97fc43c3bfbcc5a59d"),
            "tools/architecture/test_pp_r08_activity_export_presentation_migration.py": ("4e9b6e41c6368cc2719b20600ff4a58389a57d17", "48e1e72f0f354ff28369745df37df4652a7bfa7b"),
            "tools/architecture/test_pp_d01d4_node_export_reference_regression.py": ("d069e1b60408b2cb4789286d4b62be93bc091cc2", "acb11817e0b5f5970e1eafc3c7342a572a4b447a"),
        }.items():
            self.assertEqual(previous, reviewed_migration_evidence[path])
            reviewed_migration_evidence[path] = current
        path = "tools/architecture/test_pp_d01f_single_export_entry.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "a2f7262125273c3deaa42f363d026bda256852c7"
        # M02: all original inverse gates remain pinned through the exact new adapter hunk.
        for path, (previous, current) in {
            "tools/architecture/test_pp_r10b_anomaly_node_evidence.py": ("c1ddb6fc807b820a262664c9be3723099e5b04f3", "125043feebc3a1077f5129e18d4feee6633f62de"),
            "tools/architecture/test_pp_r10a_child_component_evidence.py": ("fc0f64ee9a4d1fdfb32dd51ab21cd7603d084e1d", "daf5d4fc0697429497bca076c1b459ad1f7d849f"),
            "tools/architecture/test_pp_d01d3_legacy_node_cache_retirement.py": ("858fc5406a128aa2382c8fb7f075748eaa48b439", "4ab47ad8261fe1f25bee19b7c8cc7a7c4a1ed973"),
        }.items():
            self.assertEqual(previous, reviewed_migration_evidence[path])
            reviewed_migration_evidence[path] = current
        for path, current in {
            "tools/architecture/test_pp_m02_private_identity_reuse.py": "0f1dc070b187c21a74820a402ee262ef27a75074",
            "business/src/test/kotlin/com/freedom/features/conversation/M02PrivateInboxIdentityReuseTest.kt": "2c0d9592ec4f5243c2ef1ce48008632e6418ae65",
        }.items():
            self.assertNotIn(path, reviewed_migration_evidence)
            reviewed_migration_evidence[path] = current
        # M02 CI: pin the additional exact identity-owner inverse and mutation test.
        path = "tools/architecture/test_pp_m02_private_identity_reuse.py"
        self.assertEqual("0f1dc070b187c21a74820a402ee262ef27a75074", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "237eec5763e1e1169bfc2241af185e47dd98db63"
        # M01-D: pin the redacted real-device row projection and regression assertions.
        path = "app/src/test/java/com/freedom/adapters/social/momo/M01DDynamicAuxiliaryCardTest.kt"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "e7a360fbfa247d9644492781b77e4e05f4af029a"
        # M01-D2-A: retain historical inverse and pin revised auxiliary ownership assertions.
        for path, (previous, current) in {
            "app/src/test/java/com/freedom/adapters/social/momo/M01DDynamicAuxiliaryCardTest.kt": ("e7a360fbfa247d9644492781b77e4e05f4af029a", "9215e22cf11352802431d1ada39e3ddeccb30f9e"),
            "tools/architecture/test_pp_r08_momo_read_fallback_convergence.py": ("3c0500fd34eb3a3821b1641f10e54d3a3bcfa9fe", "ae95b66303f5dce65caabdfcceca85af3dd998ac"),
        }.items():
            self.assertEqual(previous, reviewed_migration_evidence[path])
            reviewed_migration_evidence[path] = current
        for path, current in {
            "app/src/test/java/com/freedom/adapters/social/momo/MomoChatRowClassificationTest.kt": "fd83701cc541f75ac8c8e00699b7619b81b857b7",
            "app/src/test/java/com/freedom/adapters/social/momo/M01D2APositiveMessageOwnershipTest.kt": "7c24f139ec527e0750ba61fc7b276379e50079c4",
        }.items():
            self.assertNotIn(path, reviewed_migration_evidence)
            reviewed_migration_evidence[path] = current
        # M01-D2-B: pin the sequence regression tests and retain previous evidence inventory.
        path = "business/src/test/kotlin/com/freedom/features/aireply/ai/EffectiveChatMessageSequenceTest.kt"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "78b7d3334caf7d40ea7eec3bc4e4112d5fe68b10"
        # M01-D2-C: retain every migrated test, replace only retired subtype fixtures.
        for path, (previous, current) in {
            "app/src/test/java/com/freedom/adapters/social/momo/M01DDynamicAuxiliaryCardTest.kt": ("9215e22cf11352802431d1ada39e3ddeccb30f9e", "67ab24abff18247517568cdb411332a8fa361641"),
            "app/src/test/java/com/freedom/adapters/social/momo/MomoChatRowClassificationTest.kt": ("fd83701cc541f75ac8c8e00699b7619b81b857b7", "d377bcbac99d1247c6e8c2e09e919357b577998b"),
            "business/src/test/kotlin/com/freedom/features/aireply/ai/EffectiveChatMessageSequenceTest.kt": ("78b7d3334caf7d40ea7eec3bc4e4112d5fe68b10", "e8ddfdd2787314f592202173ad32b6f77eae7579"),
            "tools/architecture/test_pp_m02_private_identity_reuse.py": ("237eec5763e1e1169bfc2241af185e47dd98db63", "21cb01f4d72775c09339220e20be5e0d5e9edb44"),
        }.items():
            self.assertEqual(previous, reviewed_migration_evidence[path])
            reviewed_migration_evidence[path] = current
        for path, current in {
            "business/src/test/kotlin/com/freedom/features/aireply/ai/M01CDraftRecoveryTest.kt": "3ca28399724314fb0aa3f728ae43dd51ae896c47",
            "business/src/test/kotlin/com/freedom/features/aireply/domain/message/ChatMessageObservationIndexTest.kt": "55f730721f135061e30871922fb77a8ebf9f7a9d",
            "tools/architecture/test_pp_m01d2c_positive_message_boundary.py": "743abaac0f02baace1fda61efc53abe221fb9254",
        }.items():
            self.assertNotIn(path, reviewed_migration_evidence)
            reviewed_migration_evidence[path] = current
        # M01-E: exact inverse bridges preserve all earlier migration proofs.
        for path, (previous, current) in {
            "tools/architecture/test_pp_r09b_legacy_cleanup.py": ("99e0fd5d1484a35ef5e3fe86283c1e6da1562f6d", "b2e29437d7a2eea9b3b9fc7a2fa63b9438eaeb4d"),
            "tools/architecture/test_pp_r07_send_follow_up_lifecycle_migration.py": ("9aeb3c8b2a21a49276e1d330dec8faf102fd5e7e", "7d138834ad3645626fb4224d8449868f98079aac"),
            "tools/architecture/test_pp_m02_private_identity_reuse.py": ("21cb01f4d72775c09339220e20be5e0d5e9edb44", "5d10f3f6afc480208034208591278616c0d30a69"),
        }.items():
            self.assertEqual(previous, reviewed_migration_evidence[path])
            reviewed_migration_evidence[path] = current
        for path, current in {
            "business/src/test/kotlin/com/freedom/features/aireply/M01EPrivateDetailMessageSearchTest.kt": "22603587c80faab79abb277a7d108275607d44d8",
            "tools/architecture/test_pp_m01e_private_detail_message_search.py": "343f30cc8862010e6660c54aed7299a55fb0697b",
        }.items():
            self.assertNotIn(path, reviewed_migration_evidence)
            reviewed_migration_evidence[path] = current
        path = "tools/architecture/test_pp_m01e_private_detail_message_search.py"
        self.assertEqual("343f30cc8862010e6660c54aed7299a55fb0697b", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "ff3f138b77a69be3b528b71edde64d77ec534d9b"
        self.assertEqual("ff3f138b77a69be3b528b71edde64d77ec534d9b", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "141a8c4ef1c861154b366f9f11952a16196392e5"
        # L09 CI: retain the exact M02 adapter proof after the reviewed L09 inverse.
        path = "tools/architecture/test_pp_m02_private_identity_reuse.py"
        self.assertEqual("5d10f3f6afc480208034208591278616c0d30a69", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "bc43f61d11e3bb6a589d5ae7e72d214e0b4490c8"
        path = "tools/architecture/test_pp_l09_entry_position_repair.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "6f363b601051dd411e39433f9ecb835447199c7e"
        path = "tools/architecture/test_pp_m01e2_recovered_detail_search.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "ffc2d1583e8b8fe0dfcd86af8312ab46b500ef5c"
        # L09-B exact inverses feed all predecessor checks, with live entry contract tests.
        for path, (previous, current) in {
            "tools/architecture/test_pp_l09_entry_position_repair.py": ("6f363b601051dd411e39433f9ecb835447199c7e", "2cb32c6c5b8708abd1448a9b72aef1fd3de5869b"),
            "tools/architecture/test_pp_m01e2_recovered_detail_search.py": ("ffc2d1583e8b8fe0dfcd86af8312ab46b500ef5c", "6753fee531efde49654d8eb9b9c24808da921955"),
            "tools/architecture/test_pp_r08_chat_page_contract_migration.py": ("45252af931dc11bcff7f934e36d111abb857dae1", "184b96832093269a64a7cb6ffb753439fab4f9ad"),
        }.items():
            self.assertEqual(previous, reviewed_migration_evidence[path])
            reviewed_migration_evidence[path] = current
        path = "tools/architecture/test_pp_l09b_entry_navigation.py"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "fa203f66637628bd38480602a17e926d8c6b25e8"
        # L10-B: feed exact predecessor evidence to every L09-B historical gate.
        self.assertEqual("fa203f66637628bd38480602a17e926d8c6b25e8", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "76576502cd628599ecdb56fdbf2023ff1a6b076e"
        # L10-C: feed exact prior card-route source to all historical inverses.
        self.assertEqual("76576502cd628599ecdb56fdbf2023ff1a6b076e", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "92481fdf8e979af3d4de574c92d373c799103cfa"
        self.assertEqual("92481fdf8e979af3d4de574c92d373c799103cfa", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "6b2233cd971cd98bb14c0d64fe35dc21844d9420"
        self.assertEqual("6b2233cd971cd98bb14c0d64fe35dc21844d9420", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "6aa4c2631057fce454574703086084fd6fb293f0"
        self.assertEqual("6aa4c2631057fce454574703086084fd6fb293f0", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "4022b028a3b5d12f9e22906dc2e77b55f7aa721b"
        # L10-B: retain historic method counts and explicitly register the new read-only proof.
        path = "tools/architecture/test_pp_r08_chat_page_contract_migration.py"
        self.assertEqual("184b96832093269a64a7cb6ffb753439fab4f9ad", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "3de848da2f90478461bb5568780560b6258cda39"
        # Protect the new OCR binding lifecycle regression against future removal.
        path = "app/src/test/java/com/freedom/ocr/OcrBindingRegistrationTest.kt"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "00e00cf803b9539ae38d1994f0e090cd8fa14bea"
        # L10-A: preserve the complete R08-C historical inverse and add live regressions.
        path = "tools/architecture/test_pp_r08_private_viewport_policy_migration.py"
        self.assertEqual("5fbe0ee152b30e1f05e67d3bb07c6e21f8ed1347", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "7fba5b07777614ed5104427ea9844c73dc1e4bb1"
        path = "business/src/test/kotlin/com/freedom/features/aireply/PrivateMessagesUnreadBoundaryCoverageTest.kt"
        self.assertNotIn(path, reviewed_migration_evidence)
        reviewed_migration_evidence[path] = "43114333e73ac1f0f7b697a52b85a0e2890e8fa5"
        # User-accepted device behavior contract and executable interception trace.
        for path, blob in {
            "app/src/test/java/com/freedom/adapters/social/momo/DeviceAcceptedInterceptionTraceTest.kt": "9cd84e8764d39dac209fbea198a6de752b2d2fa1",
            "docs/audits/DEVICE-ACCEPTED-BEHAVIOR-20261129.md": "ecfe12414c5ba1e6eb2ba34a83ef877b37d001a0",
        }.items():
            self.assertNotIn(path, reviewed_migration_evidence)
            reviewed_migration_evidence[path] = blob
        # AI-OBS D01-B1: exact successor of the reviewed R08-E diagnostic
        # inverse test. Historical R08-E and R10-B pins above remain intact.
        path = "tools/architecture/test_pp_r08_diagnostic_serialization_migration.py"
        self.assertEqual("32c7240b5e60dd0a14cce4c0195334e87129adbc", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "726941aa360e75f5721b83b5e668dae2092a955a"
        # AI-OBS D01-B2/B5: R10-B historical inverse now reverses the exact
        # approved B2 hunk first. R08-E, M02 and all prior test pins remain.
        path = "tools/architecture/test_pp_r10b_anomaly_node_evidence.py"
        self.assertEqual("125043feebc3a1077f5129e18d4feee6633f62de", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "10e34ba533787e783e73ba21696bc12adac34440"
        for path, successor in {
            "tools/architecture/test_pp_d01b2_typed_ingress_migration.py": "d74442d0c6f5fd7613decfa76862c6b85b1b3518",
            "core/src/test/kotlin/com/freedom/core/logging/RunDiagnosticTypedIngressCompatibilityTest.kt": "dc2eec22f6479a520abaa17c7ef11a810bf4bcc5",
        }.items():
            self.assertNotIn(path, reviewed_migration_evidence)
            reviewed_migration_evidence[path] = successor
        # D02: retain all prior R10-B and B2 exact inverse checks, pin their
        # reviewed extension, and register the new permanent evidence regressions.
        for path, previous, successor in (
            ("tools/architecture/test_pp_r10b_anomaly_node_evidence.py",
             "10e34ba533787e783e73ba21696bc12adac34440",
             "44c237129fc9aa81e15b32622252c38c51ad3ad8"),
            ("tools/architecture/test_pp_d01b2_typed_ingress_migration.py",
             "d74442d0c6f5fd7613decfa76862c6b85b1b3518",
             "940f05be0e6260b690f5464e2ee014a14120cab3"),
        ):
            self.assertEqual(previous, reviewed_migration_evidence[path])
            reviewed_migration_evidence[path] = successor
        for path, digest in {
            "tools/architecture/test_pp_d02_incident_evidence_migration.py":
                "34243fef62ab13116b8a26fd00516fe80ab064d2",
            "core/src/test/kotlin/com/freedom/core/logging/RunIncidentClassificationPolicyTest.kt":
                "104f7096dacf52420cce263403c236aca4ba1b50",
            "app/src/test/java/com/freedom/data/RunIncidentAiExportSelectionTest.kt":
                "e2f3b292e61177212df6301d2523c3019967ea2a",
        }.items():
            self.assertNotIn(path, reviewed_migration_evidence)
            reviewed_migration_evidence[path] = digest
        # D02 CI fixture correction: keep the original exact test pin,
        # then require the literal escaped-wire-key assertions as successor.
        path = "tools/architecture/test_pp_d02_incident_evidence_migration.py"
        self.assertEqual("34243fef62ab13116b8a26fd00516fe80ab064d2", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "3bcc1bb238b92bd841b3eac610213a9aa5bf3625"
        # D02 second fixture correction: require missing-attachment markers in
        # their actual node owner while preserving all prior protected test pins.
        path = "tools/architecture/test_pp_d02_incident_evidence_migration.py"
        self.assertEqual("3bcc1bb238b92bd841b3eac610213a9aa5bf3625", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "204d40c1df38386de50c0e904d4d348517787bf5"
        # D02-R permanent regression: exact newer test source pins, preserve
        # every prior revision and register no architecture exemptions.
        for path, predecessor, successor in [["tools/architecture/test_pp_d02_incident_evidence_migration.py","204d40c1df38386de50c0e904d4d348517787bf5","66bdd1783fbba1cf67ca65a2746ea7e8030bf412"],["tools/architecture/test_pp_d01b2_typed_ingress_migration.py","940f05be0e6260b690f5464e2ee014a14120cab3","bfc1655d88431458d19ca7db64223841c53531ed"],["tools/architecture/test_pp_r10b_anomaly_node_evidence.py","44c237129fc9aa81e15b32622252c38c51ad3ad8","e3a5dc1e77e2a0582a041361f58c0d5a20047cf5"]]:
            self.assertEqual(predecessor, reviewed_migration_evidence[path])
            reviewed_migration_evidence[path] = successor
        for path, sha in [["tools/architecture/test_pp_d02r_full_contract_migration.py","a60a692fecfce960739dd7cd10755daff1392b26"],["core/src/test/kotlin/com/freedom/core/logging/D02RClassificationPriorityTest.kt","58bc4fd57118e22f74a1e7ce73a9620f5330e2b8"],["app/src/test/java/com/freedom/data/D02RIncidentLifecycleTest.kt","0b2f20f4035706cb292dc4156194ad9ce91ae890"],["app/src/test/java/com/freedom/data/D02RIncidentExportTest.kt","ffe880cecd5c3651b498eeeda1e3d5246a08da0d"]]:
            self.assertNotIn(path, reviewed_migration_evidence)
            reviewed_migration_evidence[path] = sha
        # D02-R: strict prior revision pins for historical inverse repairs and
        # codec-bounded producer evidence. Nothing is exempted or deleted.
        for path, predecessor, successor in [["tools/architecture/test_pp_l09b_entry_navigation.py","4022b028a3b5d12f9e22906dc2e77b55f7aa721b","cd4a508a7ff7aa2b31fd41c4cda275c289c293a5"],["tools/architecture/test_pp_m02_private_identity_reuse.py","bc43f61d11e3bb6a589d5ae7e72d214e0b4490c8","7eef490168f7a066c960555ca794c4a91c301f13"],["tools/architecture/test_pp_d02_incident_evidence_migration.py","66bdd1783fbba1cf67ca65a2746ea7e8030bf412","efbcce2bcd013786065688f7136c1e81c19bceb1"],["tools/architecture/test_pp_d02r_full_contract_migration.py","a60a692fecfce960739dd7cd10755daff1392b26","e07023238d1eed6d786edda4f27c3ebac4a6eb66"],["app/src/test/java/com/freedom/data/D02RIncidentExportTest.kt","ffe880cecd5c3651b498eeeda1e3d5246a08da0d","c3cd387ca9b602ec78a4263c2cb28fbed9d337ac"]]:
            self.assertEqual(predecessor, reviewed_migration_evidence[path])
            reviewed_migration_evidence[path] = successor
        # D02-R historical nested inverse order: keep the exact previous pins
        # and require the guarded direct L10 fixture/R10-B restoration.
        for path, predecessor, successor in [["tools/architecture/test_pp_l09b_entry_navigation.py","cd4a508a7ff7aa2b31fd41c4cda275c289c293a5","a651495f535ced85a371d60f7da96f67670e6203"],["tools/architecture/test_pp_r10b_anomaly_node_evidence.py","e3a5dc1e77e2a0582a041361f58c0d5a20047cf5","fcad4e0dfd4fef23a269c4fb61ed576224e026ca"]]:
            self.assertEqual(predecessor, reviewed_migration_evidence[path])
            reviewed_migration_evidence[path] = successor
        # D02-R6 adds a combined-filter regression, retaining all earlier assertions.
        path = "app/src/test/java/com/freedom/data/D02RIncidentExportTest.kt"
        self.assertEqual("c3cd387ca9b602ec78a4263c2cb28fbed9d337ac", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "dfad005b2a443c55e8ef6baa03a8a4f0c0c220db"
        for path, previous, current in (
            ("app/src/test/java/com/freedom/data/D02RIncidentExportTest.kt",
             "dfad005b2a443c55e8ef6baa03a8a4f0c0c220db", "6685765a35a176d4438eb0519d9b657255562431"),
            ("tools/architecture/test_pp_d02r_full_contract_migration.py",
             "e07023238d1eed6d786edda4f27c3ebac4a6eb66", "a1b4dc235d44c7190d2b2fcd31b24b26c0cb334d"),
        ):
            self.assertEqual(previous, reviewed_migration_evidence[path])
            reviewed_migration_evidence[path] = current
        path = "tools/architecture/test_pp_d02r_full_contract_migration.py"
        self.assertEqual("a1b4dc235d44c7190d2b2fcd31b24b26c0cb334d", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "5f1e37f7f98ad9fd7fc505d904dbd70a1573c8c7"
        path = "tools/architecture/test_pp_r10b_anomaly_node_evidence.py"
        self.assertEqual("fcad4e0dfd4fef23a269c4fb61ed576224e026ca", reviewed_migration_evidence[path])
        reviewed_migration_evidence[path] = "6e381a91855629e01c6baaa77c4c887eaa442c41"
        for path, previous, current in (
            ("app/src/test/java/com/freedom/data/D02RIncidentExportTest.kt",
             "6685765a35a176d4438eb0519d9b657255562431", "0a95e15d4652c5e73f1f105df8128362ea12fdf0"),
            ("tools/architecture/test_pp_d02r_full_contract_migration.py",
             "5f1e37f7f98ad9fd7fc505d904dbd70a1573c8c7", "5b2bef77f7dc3cd3a5bc1de5fc001cd22f2c8463"),
        ):
            self.assertEqual(previous, reviewed_migration_evidence[path])
            reviewed_migration_evidence[path] = current
        for path, previous, current in (
            ("app/src/test/java/com/freedom/data/D02RIncidentLifecycleTest.kt", "0b2f20f4035706cb292dc4156194ad9ce91ae890", "96f7618bd4ec71b66b030f882d117c7c0e81f357"),
            ("tools/architecture/test_pp_d02r_full_contract_migration.py", "5b2bef77f7dc3cd3a5bc1de5fc001cd22f2c8463", "49f81db822d20e6bc7ff1f0b527879722387dde3"),
        ):
            self.assertEqual(previous, reviewed_migration_evidence[path])
            reviewed_migration_evidence[path] = current
        issues.extend(evidence_violations(ROOT, reviewed_migration_evidence))
        self.assertEqual([], issues)

    def historical_d01b_floating_export_contract_exact_migration(self):
        path = ROOT / "app/src/test/java/com/freedom/architecture/FloatingWindowLifecycleBoundaryTest.kt"
        source = path.read_text(encoding="utf-8")
        from tools.architecture.test_pp_d01c_combined_export_migration import FLOATING_TEST, restore_d01c_source
        source = restore_d01c_source(FLOATING_TEST, source)
        self.assertEqual("9dc38c8285e88d2d30f033f414f46b7111e6eab2", git_blob(source.encode("utf-8")))
        for current, previous in [["            .substringBefore(\"private fun confirmSessionSampleExport(\")\n","            .substringBefore(\"private fun launchNodeDumpExport(\")\n"],["        assertFalse(recordsEntry.contains(\"launchNodeDumpExport()\"))\n        assertFalse(activity.contains(\"private fun launchNodeDumpExport(\"))\n","        assertTrue(recordsEntry.contains(\"launchNodeDumpExport()\"))\n"]]:
            self.assertEqual(1, source.count(current))
            source = source.replace(current, previous, 1)
        self.assertEqual("b7e725a22c349128aa720bf32fa8e13f95336ca9", git_blob(source.encode("utf-8")))

    def historical_g01e_agents_exact_append_only_migration(self):
        path = ROOT / "AGENTS.md"
        self.assertFalse(path.is_symlink())
        actual = path.read_bytes()
        self.assertEqual("e0879a754be35699d0cc8741caa4e31cccd1aa1b",
                         self.manifest["protected_rule_files"]["AGENTS.md"])
        self.assertEqual(11418, len(actual))
        self.assertEqual("7f6ab1cfbc5f5b54de2c8c4e0e2dd1638774bcdd", git_blob(actual[:10337]))
        self.assertEqual("edb31ea66ae4ff5f6fd8aea0dd3b347c7cf8352f", git_blob(actual[:9563]))
        self.assertEqual("e0879a754be35699d0cc8741caa4e31cccd1aa1b",
                         git_blob(actual[:7238]))
        self.assertEqual("fe501386c5401f260cf407d86ab71fda95990762", git_blob(actual))
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            entry = root / "AGENTS.md"
            expected = {"AGENTS.md": "fe501386c5401f260cf407d86ab71fda95990762"}
            entry.write_bytes(actual)
            self.assertEqual([], evidence_violations(root, expected))
            for changed in (actual[:7238], actual[:9563], actual[:10337], b"!" + actual[1:], actual + b"\n"):
                with self.subTest(length=len(changed)):
                    entry.write_bytes(changed)
                    self.assertEqual(["Protected evidence changed: AGENTS.md"],
                                     evidence_violations(root, expected))

    def historical_g01e_governance_records_are_structurally_valid(self):
        self.assertEqual([], governance_record_violations(ROOT))

    def historical_g01e_governance_records_reject_loss_duplicates_and_invalid_status(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            audits = root / "docs/audits"
            audits.mkdir(parents=True)
            for name in ("RESPONSIBILITY_MAP.md", "AUDIT_REGISTER.md", "AUDIT_CHECKPOINT.md"):
                (audits / name).write_bytes((ROOT / "docs/audits" / name).read_bytes())
            self.assertEqual([], governance_record_violations(root))
            own = audits / "RESPONSIBILITY_MAP.md"
            original = own.read_text(encoding="utf-8")
            row = next(line for line in original.splitlines() if line.startswith("| OWN-01 |"))
            own.write_text(original + "\n" + row + "\n", encoding="utf-8")
            self.assertIn("Duplicate responsibility ID", governance_record_violations(root))
            own.write_text(original.replace(row, "", 1), encoding="utf-8")
            self.assertIn("Missing initial responsibility ID", governance_record_violations(root))
            own.write_text(original, encoding="utf-8")
            ledger = audits / "AUDIT_REGISTER.md"
            original = ledger.read_text(encoding="utf-8")
            row = next(line for line in original.splitlines() if line.startswith("| R09G-G01 |"))
            ledger.write_text(original + "\n" + row + "\n", encoding="utf-8")
            self.assertIn("Duplicate audit ID", governance_record_violations(root))
            cells = re.split(r"(?<!\\)\|", row)[1:-1]
            cells[3] = " INVALID_STATUS "
            ledger.write_text(original.replace(row, "|" + "|".join(cells) + "|", 1), encoding="utf-8")
            self.assertIn("Invalid audit status: R09G-G01", governance_record_violations(root))
            ledger.write_text(original, encoding="utf-8")
            # Mutable records may grow; the gate must not require the original count or blob.
            ledger.write_text(original + "\n| GOV-999 | test | evidence | CANDIDATE | review |\n",
                              encoding="utf-8")
            self.assertEqual([], governance_record_violations(root))
            checkpoint = audits / "AUDIT_CHECKPOINT.md"
            checkpoint.unlink()
            self.assertIn("Missing or symlink governance record: AUDIT_CHECKPOINT",
                          governance_record_violations(root))

    def historical_contracts_map_to_real_frozen_sources_and_existing_regressions(self):
        source_paths = set(self.source_manifest["permanent_s0"]) | set(
            self.source_manifest["pre_migration_s1"])
        evidence_paths = set(self.manifest["protected_test_files"]) | set(
            self.manifest["protected_gate_files"])
        contracts = self.manifest["contracts"]
        self.assertEqual(12, len(contracts))
        self.assertEqual(57, len({p for c in contracts for p in c["source_paths"]}))
        self.assertEqual(45, len({p for c in contracts for p in c["regression_paths"]}))
        self.assertEqual([], contract_violations(contracts, source_paths, evidence_paths))

    def historical_evidence_changes_and_deletion_rejected_but_new_tests_allowed(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "old.kt").write_bytes(b"original assertion")
            expected = {"old.kt": git_blob(b"original assertion")}
            self.assertEqual([], evidence_violations(root, expected))
            (root / "new.kt").write_bytes(b"new regression")
            self.assertEqual([], evidence_violations(root, expected))
            (root / "old.kt").write_bytes(b"weakened assertion")
            self.assertEqual(["Protected evidence changed: old.kt"], evidence_violations(root, expected))
            (root / "old.kt").unlink()
            self.assertEqual(["Protected evidence missing: old.kt"], evidence_violations(root, expected))
            (root / "old.kt").symlink_to(root / "new.kt")
            self.assertEqual(["Protected evidence replaced by symlink: old.kt"],
                             evidence_violations(root, expected))

    def historical_unmapped_contract_or_missing_owner_rejected(self):
        contracts = [dict(c) for c in self.manifest["contracts"]]
        sources = {p for c in contracts for p in c["source_paths"]}
        evidence = {p for c in contracts for p in c["regression_paths"]}
        contracts[0]["owner"] = ""
        contracts[0]["regression_paths"] = ["not-a-test.kt"]
        issues = contract_violations(contracts, sources, evidence)
        self.assertIn("entry: missing owner", issues)
        self.assertIn("entry: unmapped regression_paths: not-a-test.kt", issues)
        self.assertIn("Required business contract IDs/order changed",
                      contract_violations(contracts[1:], sources, evidence))
