"""A10: engineering standards, source inventories and delivery gates.

Migrated active tests from the frozen PP-DEV baseline.
Original tests remain active until the verified cutover.
"""
import collections
import os
import posixpath
import re
import subprocess
import sys
import tempfile
import unittest
from collections import defaultdict
from pathlib import Path
from urllib.parse import unquote

sys.path.insert(0, str(Path(__file__).resolve().parent))
from tools.architecture import verify_boundaries as guard  # noqa: E402
from normalize_agent_parts import PARTS, normalize
from tools.architecture.verify_business_results import CONTRACT_IDS, violations as business_result_violations

ROOT = Path(__file__).resolve().parents[2]

LINK = re.compile(r"\]\(\s*(?:<([^>\n]+)>|([^\s)]+))")
DEFINITION = re.compile(r"^\s*\[[^\]]+\]:\s*(?:<([^>\n]+)>|([^\s]+))")
DOC_HINT = re.compile(r"""docs/|docs\\|["']docs["']|AGENTS\.md""")


def tracked_paths(root):
    raw = subprocess.check_output(["git", "ls-files", "-z"], cwd=root)
    return sorted({os.fsdecode(p) for p in raw.split(b"\0") if p})


def is_document(path):
    return path.endswith(".md") or path.startswith("docs/")


def local_target(source, raw, paths):
    if raw.startswith(("#", "//")) or re.match(r"^[a-zA-Z][a-zA-Z0-9+.-]*:", raw):
        return None
    target = unquote(raw.split("#", 1)[0].split("?", 1)[0])
    if not target:
        return None
    relative = posixpath.normpath(posixpath.join(posixpath.dirname(source), target))
    if relative in paths:
        return None
    if target.lstrip("/") in paths:
        return ("ROOT_STYLE", target)
    return ("MISSING_CANDIDATE", target)


def document_inventory(root):
    paths = tracked_paths(root)
    # Include directory targets as well as tracked files.
    link_paths = set(paths)
    for p in paths:
        link_paths.update(parent.as_posix() for parent in Path(p).parents)
    docs = [p for p in paths if is_document(p)]
    names = defaultdict(list)
    for p in docs:
        names[posixpath.basename(p)].append(p)
    pattern = re.compile(
        r"(?<![A-Za-z0-9_.-])(?:"
        + "|".join(re.escape(n) for n in sorted(names, key=lambda s: (-len(s), s)))
        + r")(?![A-Za-z0-9_.-])"
    ) if names else None
    incoming = defaultdict(lambda: defaultdict(list))
    hints = defaultdict(list)
    link_issues = []
    binaries = []
    text_count = 0
    for source in paths:
        data = (root / source).read_bytes()
        if data.startswith(b"\x89PNG\r\n\x1a\n") or b"\0" in data:
            binaries.append(source)
            continue
        try:
            content = data.decode("utf-8")
        except UnicodeDecodeError:
            binaries.append(source)
            continue
        text_count += 1
        for line_no, line in enumerate(content.splitlines(), 1):
            decoded = unquote(line) if "%" in line else line
            if pattern:
                for name in sorted({m.group() for m in pattern.finditer(decoded)}):
                    for target in names[name]:
                        if target != source:
                            incoming[target][source].append(line_no)
            if not is_document(source) and DOC_HINT.search(decoded):
                hints[source].append(line_no)
            if source.endswith(".md"):
                for match in list(LINK.finditer(line)) + list(DEFINITION.finditer(line)):
                    finding = local_target(source, match.group(1) or match.group(2), link_paths)
                    if finding:
                        link_issues.append((source, line_no, *finding))
    return paths, docs, text_count, binaries, incoming, hints, link_issues


def line_summary(lines):
    return ",".join(map(str, lines[:10])) + (f",+{len(lines)-10}" if len(lines) > 10 else "")



MODULES = ("app", "business", "core", "gesture/gesture-api", "gesture/gesture-core",
           "gesture/gesture-runtime", "gesture/gesture-android", "ocr-plugin-api", "ocr-plugin")


IDENT = re.compile(r"[A-Za-z_][A-Za-z0-9_]*")
TOKEN = re.compile(r'//[^\n]*|/\*|"""[\s\S]*?"""|"(?:\\.|[^"\\])*"|'
                   r"'(?:\\.|[^'\\])*'|[A-Za-z_][A-Za-z0-9_]*|[^\s]")
MODIFIERS = {"public", "private", "protected", "internal", "override", "open", "final",
             "abstract", "suspend", "inline", "tailrec", "operator", "infix", "external"}

def tokenize(source):
    """Preserve strings and punctuation; skip whitespace, line and nested block comments."""
    tokens = []
    pos = 0
    line = 1
    while True:
        match = TOKEN.search(source, pos)
        if match is None:
            return tokens
        line += source.count("\n", pos, match.start())
        value = match.group()
        end = match.end()
        if value == "/*":
            depth = 1
            while depth and end < len(source):
                opening = source.find("/*", end)
                closing = source.find("*/", end)
                if closing < 0:
                    end = len(source)
                    break
                if 0 <= opening < closing:
                    end = opening + 2
                    depth += 1
                else:
                    end = closing + 2
                    depth -= 1
        elif not value.startswith("//"):
            tokens.append((value, line))
        line += source.count("\n", match.start(), end)
        pos = end

def matching(tokens, start, opening, closing):
    depth = 0
    for i in range(start, len(tokens)):
        if tokens[i][0] == opening:
            depth += 1
        elif tokens[i][0] == closing:
            depth -= 1
            if depth == 0:
                return i
    return None

def simple_declarations(path, source):
    """Named Kotlin functions with simple direct signatures, and named interface types."""
    tokens = tokenize(source)
    methods, interfaces = [], []
    for i, (value, line) in enumerate(tokens):
        if i + 1 >= len(tokens) or not IDENT.fullmatch(tokens[i + 1][0]):
            continue
        name = tokens[i + 1][0]
        location = f"{path}:{line}:{name}"
        if value == "interface":
            interfaces.append((name, location))
        if value != "fun" or i + 2 >= len(tokens) or tokens[i + 2][0] != "(":
            continue
        cursor = i - 1
        modifiers = set()
        while cursor >= 0 and tokens[cursor][0] in MODIFIERS:
            modifiers.add(tokens[cursor][0])
            cursor -= 1
        end = matching(tokens, i + 2, "(", ")")
        body = ()
        if end is not None and end + 1 < len(tokens):
            cursor = end + 1
            if tokens[cursor][0] == ":":
                cursor += 1
                # Only a simple single-line return type; skip complex signatures rather than
                # accidentally absorbing a later declaration's body.
                while cursor < len(tokens) and tokens[cursor][1] == tokens[end][1]:
                    part = tokens[cursor][0]
                    if part in {"{", "="} or part in {"fun", "val", "var", "class", "interface", "where"}:
                        break
                    if not (IDENT.fullmatch(part) or part in {".", "<", ">", "?", ",", "*"}):
                        break
                    cursor += 1
            if cursor < len(tokens) and tokens[cursor][0] == "{":
                stop = matching(tokens, cursor, "{", "}")
                if stop is not None:
                    body = tuple(token for token, _ in tokens[cursor + 1:stop])
        methods.append((name, location, "private" in modifiers, body))
    return methods, interfaces

def source_inventory(production, reference_texts):
    # Count even comments/string literals, tests and configuration conservatively.
    refs = collections.Counter()
    for source in reference_texts:
        refs.update(IDENT.findall(source))
    duplicates = collections.defaultdict(list)
    private_candidates, interface_candidates = [], []
    method_count = interface_count = 0
    for path, source in production.items():
        methods, interfaces = simple_declarations(path, source)
        method_count += len(methods)
        interface_count += len(interfaces)
        for name, location, private, body in methods:
            if private and refs[name] == 1:
                private_candidates.append(location)
            # Ignore trivial getters, stubs and empty blocks.
            if len(body) >= 12:
                duplicates[body].append(location)
        for name, location in interfaces:
            if refs[name] == 1:
                interface_candidates.append(location)
    return (method_count, interface_count, sorted(private_candidates), sorted(interface_candidates),
            sorted(sorted(group) for group in duplicates.values() if len(group) > 1))


WORKFLOW = ROOT / ".github/workflows/android-build.yml"
SIGNING = ROOT / "tools/ci/development-signing.sh"
TRUSTED = "${{ github.event_name != 'pull_request' && (github.ref == 'refs/heads/PP' || (github.ref == 'refs/heads/PP-DEV' && (github.event_name == 'push' || github.event_name == 'workflow_dispatch'))) }}"
CODEQL_RELEASE_SCOPE = "${{ (github.event_name == 'push' && (github.ref == 'refs/heads/main' || github.ref == 'refs/heads/PP' || startsWith(github.ref, 'refs/tags/'))) || github.event_name == 'release' }}"
PUBLISH_SCOPE = "${{ github.event_name == 'push' && github.ref == 'refs/heads/PP' }}"


def apk_delivery_violations(source):
    issues = []
    parts = re.split(r"(?m)^  ([a-zA-Z0-9_-]+):[ \t]*$", source.split("jobs:\n", 1)[-1])
    jobs = dict(zip(parts[1::2], parts[2::2]))
    expected_needs = {
        "test": [],
        "build-freedom-apk": ["arch-guard"],
        "build-ocr-plugin-apk": ["arch-guard"],
        "codeql": ["arch-guard"],
    }
    for job, expected in expected_needs.items():
        if re.findall(r"^    needs: (.+)$", jobs.get(job, ""), re.M) != expected:
            issues.append("job must converge on required checks: " + job)
    if re.search(r"^\s*continue-on-error:", source, re.M):
        issues.append("workflow must not mask failed checks")
    for job, task, artifact, apk in (
        ("build-freedom-apk", ":app:assembleDebug", "Freedom-debug-apk-candidate",
         "app/build/outputs/apk/debug/app-debug.apk"),
        ("build-ocr-plugin-apk", ":ocr-plugin:assembleDebug", "Freedom-OCR-plugin-debug-apk-candidate",
         "ocr-plugin/build/outputs/apk/debug/ocr-plugin-debug.apk"),
    ):
        body = jobs.get(job, "")
        ordered = (
            "- name: Restore optional development signing key",
            TRUSTED,
            "FREEDOM_DEV_KEYSTORE_BASE64: ${{ secrets.FREEDOM_DEV_KEYSTORE_BASE64 }}",
            "run: bash tools/ci/development-signing.sh restore",
            task,
            "- name: Verify APK signature (fixed certificate when configured)",
            TRUSTED,
            "run: bash tools/ci/development-signing.sh verify " + apk,
            "- name: Upload ",
            TRUSTED,
            "uses: actions/upload-artifact@v4",
            "name: " + artifact,
            "path: " + apk,
            "if-no-files-found: error",
            "- name: Remove temporary development keystore",
            'rm -f "$RUNNER_TEMP/freedom-dev.keystore"',
        )
        cursor = 0
        for token in ordered:
            pos = body.find(token, cursor)
            if pos < 0:
                issues.append("missing/reordered build, signing or upload: " + job + ": " + token)
            else:
                cursor = pos + len(token)
        if body.count("uses: actions/upload-artifact@v4") != 1:
            issues.append("only the job's own APK may be uploaded: " + job)
        if len(re.findall(r"^\s+name: " + re.escape(artifact) + r"$", body, re.M)) != 1:
            issues.append("APK artifact must be unique: " + artifact)
        if body.count(task) != 1 or source.count(task) != 1:
            issues.append("APK must be built exactly once: " + task)
        conditions = re.findall(r"^\s*if: (.+)$", body, re.M)
        expected = [TRUSTED] * 3 + ["${{ always() }}"]
        if conditions != expected:
            issues.append("unexpected condition could skip checks or bypass signing: " + job)
    test_job = jobs.get("test", "")
    required_tests = (
        ":business:test", ":core:test", ":gesture-core:test", ":gesture-runtime:test",
        ":app:testDebugUnitTest", ":ocr-plugin:testDebugUnitTest",
    )
    for task in required_tests:
        exact_task = re.escape(task) + r"(?![A-Za-z])"
        if len(re.findall(exact_task, test_job)) != 1 or len(re.findall(exact_task, source)) != 1:
            issues.append("required module test must run exactly once in the shared Gradle invocation: " + task)
    if test_job.count("gradle --no-daemon --build-cache --stacktrace --info --continue") != 1:
        issues.append("all module tests must share one failure-reporting Gradle invocation")
    if test_job.count("verify_gesture_behavior_results.py") != 1:
        issues.append("Group 2 must block when Gesture Core behavior tests are absent or skipped")
    if test_job.count("verify_business_results.py") != 1:
        issues.append("Group 3 must require all three executed business closures")

    group_labels = (
        "Group 1 — Architecture boundaries",
        "Groups 1–2 — Enforce architecture and action-safety boundaries",
        "Groups 2–3 — Action safety and business closures",
        "Group 2 — Require executed Gesture Core behavior tests",
        "Group 3 — Require executed business capability regressions",
        "Group 4 — Publish verified APKs",
    )
    for label in group_labels:
        if label not in source:
            issues.append("CI entry is missing its four-group responsibility label: " + label)
    # Security analysis must be release-scoped without weakening publication.
    events = source.split("jobs:\n", 1)[0]
    if not re.search(r'(?m)^  push:\n    branches:\n      - "\*\*"\n    tags:\n      - "\*\*"$', events):
        issues.append("release CodeQL must be reachable on tag pushes")
    if not re.search(r"(?m)^  release:\n    types: \[published\]$", events):
        issues.append("release CodeQL must be reachable on published releases")
    if re.findall(r"^    if: (.+)$", jobs.get("codeql", ""), re.M) != [CODEQL_RELEASE_SCOPE]:
        issues.append("CodeQL must run on main, PP delivery pushes, tags and published releases only")
    publish = jobs.get("publish-apks", "")
    if re.findall(r"^    if: (.+)$", publish, re.M) != [PUBLISH_SCOPE]:
        issues.append("verified APK publication must run only on the CodeQL-gated PP push")
    if re.findall(r"^    needs: (.+)$", publish, re.M) != ["[test, build-freedom-apk, build-ocr-plugin-apk, codeql]"]:
        issues.append("final APK publication must wait for tests, both builds and CodeQL")
    for required in ("actions/download-artifact@v4", "Freedom-debug-apk-candidate",
                     "Freedom-OCR-plugin-debug-apk-candidate", "Freedom-verified-apks"):
        if required not in publish and required != "actions/download-artifact@v4":
            issues.append("final APK publication missing: " + required)
    if publish.count("uses: actions/download-artifact@v4") != 2:
        issues.append("final APK publication must download both candidate APKs")
    for obsolete in ("freedomShrinkDebug", "Freedom-slim-debug-apk", "freedom-slim-debug.apk",
                     "freedom-apk-candidate"):
        if obsolete in source:
            issues.append("unnecessary APK build or transfer: " + obsolete)
    return issues



class BusinessResultsTest(unittest.TestCase):
    def setUp(self):
        self.manifest = {
            "schema": 1,
            "capabilities": {key: ["Trace"] for key in CONTRACT_IDS},
            "trace_suites": ["Trace"],
            "accepted_cases": {"Trace": ["normal", "recovery"]},
            "component_cases": {"Trace": ["normal"]},
            "golden_closures": {
                "private": {"suite": "PrivateTrace", "case": "private"},
                "greetings": {"suite": "GreetingsTrace", "case": "greetings"},
                "browse": {"suite": "BrowseTrace", "case": "browse"},
            },
        }

    def check(self, xml):
        with tempfile.TemporaryDirectory() as directory:
            report = Path(directory) / "TEST-Trace.xml"
            report.write_text(xml, encoding="utf-8")
            return business_result_violations(self.manifest, [report])

    def test_passed_scenarios_not_file_contents_are_required(self):
        self.assertEqual([], self.check(
            '<testsuite><testcase classname="new.package.Trace" name="normal"/>'
            '<testcase classname="new.package.Trace" name="recovery"/>'
            '<testcase classname="new.package.PrivateTrace" name="private"/>'
            '<testcase classname="new.package.GreetingsTrace" name="greetings"/>'
            '<testcase classname="new.package.BrowseTrace" name="browse"/></testsuite>'))

    def test_missing_skipped_and_failed_scenarios_block(self):
        for body in ("", '<testcase classname="Trace" name="recovery"><skipped/></testcase>',
                     '<testcase classname="Trace" name="recovery"><failure/></testcase>'):
            with self.subTest(body=body):
                self.assertTrue(self.check(
                    '<testsuite><testcase classname="Trace" name="normal"/>'
                    '<testcase classname="PrivateTrace" name="private"/>'
                    '<testcase classname="GreetingsTrace" name="greetings"/>'
                    '<testcase classname="BrowseTrace" name="browse"/>' + body + '</testsuite>'))

    def test_missing_contract_and_reports_block(self):
        del self.manifest["capabilities"]["media"]
        issues = business_result_violations(self.manifest, [])
        self.assertIn("Missing or unexpected capability IDs", issues)
        self.assertIn("Required business suite not executed: Trace", issues)

    def test_fault_injection_each_golden_closure_blocks_delivery(self):
        base = (
            '<testcase classname="Trace" name="normal"/>'
            '<testcase classname="Trace" name="recovery"/>'
            '<testcase classname="PrivateTrace" name="private"/>'
            '<testcase classname="GreetingsTrace" name="greetings"/>'
            '<testcase classname="BrowseTrace" name="browse"/>'
        )
        for suite, method in (("PrivateTrace", "private"),
                              ("GreetingsTrace", "greetings"),
                              ("BrowseTrace", "browse")):
            with self.subTest(suite=suite):
                mutated = base.replace(
                    f'<testcase classname="{suite}" name="{method}"/>',
                    f'<testcase classname="{suite}" name="{method}"><failure/></testcase>',
                )
                self.assertTrue(self.check(f"<testsuite>{mutated}</testsuite>"))

    def test_fault_injection_cannot_alias_three_closures_to_one_test(self):
        self.manifest["golden_closures"]["greetings"] = self.manifest["golden_closures"]["private"]
        self.assertIn(
            "Golden closures must have one distinct suite/case entry per closure",
            self.check('<testsuite><testcase classname="Trace" name="normal"/></testsuite>'),
        )


    def test_component_evidence_must_execute_and_cannot_replace_golden_closures(self):
        self.manifest["component_cases"] = {"OcrPluginRuntimeProtectionTest": ["deadline", "release"]}
        base = (
            '<testcase classname="Trace" name="normal"/>'
            '<testcase classname="Trace" name="recovery"/>'
            '<testcase classname="PrivateTrace" name="private"/>'
            '<testcase classname="GreetingsTrace" name="greetings"/>'
            '<testcase classname="BrowseTrace" name="browse"/>'
            '<testcase classname="OcrPluginRuntimeProtectionTest" name="deadline"/>'
        )
        self.assertIn("Required component scenario not passed: OcrPluginRuntimeProtectionTest.release",
                      self.check(f"<testsuite>{base}</testsuite>"))
        for state in ("<skipped/>", "<failure/>", "<error/>"):
            with self.subTest(state=state):
                case = ('<testcase classname="OcrPluginRuntimeProtectionTest" name="release">'
                        + state + '</testcase>')
                self.assertTrue(self.check(f"<testsuite>{base}{case}</testsuite>"))
        complete = base + '<testcase classname="OcrPluginRuntimeProtectionTest" name="release"/>'
        self.assertEqual([], self.check(f"<testsuite>{complete}</testsuite>"))
        del self.manifest["component_cases"]
        self.assertIn("No component behavior scenarios mapped",
                      self.check(f"<testsuite>{complete}</testsuite>"))

class NormalizeAgentPartsTest(unittest.TestCase):
    def make_root(self, fragments: list[bytes]) -> Path:
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        root = Path(temporary.name)
        parts_dir = root / "docs/agent/parts"
        parts_dir.mkdir(parents=True)
        (root / "docs/agent/source").mkdir(parents=True)
        (root / "docs/agent/source/AGENTS.original.md").write_bytes(b"".join(fragments))
        for (escaped_name, _), content in zip(PARTS, fragments):
            (parts_dir / escaped_name).write_bytes(content)
        return root

    def test_normalizes_only_after_full_archive_match(self):
        fragments = [f"fragment-{index}\n".encode() for index in range(8)]
        root = self.make_root(fragments)
        parts_dir = root / "docs/agent/parts"
        for _, canonical_name in PARTS:
            (parts_dir / canonical_name).write_text("stale duplicate", encoding="utf-8")

        normalize(root)

        final_parts = sorted(parts_dir.glob("*.md"))
        self.assertEqual([name for _, name in PARTS], [path.name for path in final_parts])
        self.assertEqual(b"".join(path.read_bytes() for path in final_parts), b"".join(fragments))

    def test_refuses_corrupt_source_without_mutating_files(self):
        fragments = [f"fragment-{index}\n".encode() for index in range(8)]
        root = self.make_root(fragments)
        parts_dir = root / "docs/agent/parts"
        escaped = parts_dir / PARTS[3][0]
        escaped.write_bytes(b"corrupted")
        canonical = parts_dir / PARTS[3][1]
        canonical.write_bytes(b"existing")

        with self.assertRaises(ValueError):
            normalize(root)

        self.assertTrue(escaped.is_file())
        self.assertEqual(canonical.read_bytes(), b"existing")

class DocumentReferenceInventoryTest(unittest.TestCase):
    def test_repository_document_reference_inventory(self):
        paths, docs, texts, binaries, incoming, hints, issues = document_inventory(ROOT)
        self.assertTrue(paths, "git ls-files returned no tracked paths")
        self.assertTrue(docs, "no document inventory targets")
        self.assertEqual(len(paths), texts + len(binaries))
        print(f"G01A_SCAN tracked={len(paths)} documents={len(docs)} text={texts} "
              f"binary_or_non_utf8={len(binaries)} link_candidates={len(issues)}")
        for path in binaries:
            print(f"G01A_SKIPPED_BINARY {path}")
        for target in docs:
            sources = incoming.get(target, {})
            print(f"G01A_DOC {target} incoming_files={len(sources)}")
            for source, lines in sorted(sources.items()):
                print(f"G01A_REF {target} <- {source}:{line_summary(lines)}")
        for source, lines in sorted(hints.items()):
            print(f"G01A_PATH_HINT {source}:{line_summary(lines)}")
        for source, line_no, status, target in issues:
            print(f"G01A_LINK {status} {source}:{line_no} -> {target}")
        # Candidate link issues and mentions are reported, never silently deleted
        # or promoted to architecture violations. Existing integrity gates remain
        # authoritative; external URLs, fragments and computed paths need review.

    def test_local_target_classification(self):
        paths = {"docs/a.md", "docs/sub/b.md", "docs/c.md"}
        self.assertIsNone(local_target("docs/sub/b.md", "../a.md#section", paths))
        self.assertIsNone(local_target("docs/sub/b.md", "https://example.org/a.md", paths))
        self.assertEqual(("ROOT_STYLE", "docs/c.md"),
                         local_target("docs/sub/b.md", "docs/c.md", paths))
        self.assertEqual(("MISSING_CANDIDATE", "../absent.md"),
                         local_target("docs/sub/b.md", "../absent.md", paths))

class RetiredComponentEntryTest(unittest.TestCase):
    def test_retired_symbols_and_live_overlay_entry(self):
        retired = re.compile(r"\bMonitorSettingsRepository\b")
        issues = []
        for module in MODULES:
            directory = ROOT / module
            for path in list((directory / "src").rglob("*")) + list(directory.glob("*.pro")) + list(directory.glob("*.gradle.kts")):
                if path.is_file() and path.suffix in {".kt", ".java", ".xml", ".aidl", ".pro", ".kts", ".json", ".properties"}:
                    if retired.search(path.read_text(encoding="utf-8")):
                        issues.append(str(path.relative_to(ROOT)))
        self.assertEqual([], issues)
        overlay = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/MonitorOverlay.kt").read_text(encoding="utf-8")
        for token in ("PopupMenu(context, anchor)", "private fun showNodeMoreMenu(",
                      "private fun requestGlobalNodeHierarchy(", "private fun clearGlobalNodeLayoutBounds(",
                      "ACTION_SHOW_GLOBAL_NODE_HIERARCHY", "ACTION_CLEAR_GLOBAL_NODE_LAYOUT_BOUNDS",
                      'menu.add("查看节点层级")'):
            self.assertIn(token, overlay)
        self.assertIn("requestNodeBounds = ::requestGlobalNodeLayoutBounds", overlay)
        self.assertIn("ACTION_SHOW_GLOBAL_NODE_LAYOUT_BOUNDS", overlay)
        ports = (ROOT / "app/src/main/java/com/freedom/application/ports/MonitorDataPorts.kt").read_text(encoding="utf-8")
        self.assertIn("data class MonitorPresentationSnapshot", ports)
        self.assertIn("interface MonitorSnapshotRepository", ports)

class SourceInventoryAdvisoryTest(unittest.TestCase):
    def test_inventory_distinguishes_bodies_literals_and_references(self):
        source = """
private fun unused() { val x = 1; val y = 2; return x + y }
private fun a() { val x = 1; val y = 2; return x + y }
private fun b() { val x = 1; val y = 2; return x + y }
private fun c() { val x = 3; val y = 2; return x + y }
interface Lonely
interface Used
"""
        result = source_inventory({"x.kt": source}, [source, 'a(); b(); c(); val x: Used; /* "a" */'])
        self.assertEqual(4, result[0])
        self.assertEqual(2, result[1])
        self.assertEqual(["x.kt:2:unused"], result[2])
        self.assertEqual(["x.kt:6:Lonely"], result[3])
        self.assertEqual([["x.kt:2:unused", "x.kt:3:a", "x.kt:4:b"]], result[4])

    def test_whole_module_inventory_advisory(self):
        production, references = {}, []
        for module in MODULES:
            directory = ROOT / module
            self.assertTrue((directory / "src").is_dir(), module)
            candidates = list((directory / "src").rglob("*"))
            candidates += list(directory.glob("*.pro")) + list(directory.glob("*.gradle.kts"))
            for path in candidates:
                if not path.is_file() or path.suffix not in {".kt", ".java", ".xml", ".aidl", ".pro", ".kts", ".json", ".properties"}:
                    continue
                content = path.read_text(encoding="utf-8")
                references.append(content)
                if path.suffix == ".kt" and path.is_relative_to(directory / "src/main"):
                    production[path.relative_to(ROOT).as_posix()] = content
        self.assertTrue(any(path.endswith("/AiReplyObservationRuntime.kt") for path in production))
        self.assertTrue(any(path.endswith("/ChatPagePort.kt") for path in production))
        method_count, interface_count, private, interfaces, groups = source_inventory(production, references)
        print(f"R09B_INVENTORY files={len(production)} simple_functions={method_count} "
              f"interface_types={interface_count} single_reference_private={len(private)} "
              f"single_reference_interfaces={len(interfaces)} exact_nontrivial_body_groups={len(groups)}")
        for candidate in private:
            print("R09B_PRIVATE_CANDIDATE", candidate)
        for candidate in interfaces:
            print("R09B_INTERFACE_CANDIDATE", candidate)
        for group in groups:
            print("R09B_DUPLICATE_BODY_CANDIDATE", " | ".join(group))
        # No assertion that candidates are dead; no automatic deletion, no business policy changes.
        self.assertGreater(method_count, 0)
        self.assertGreater(interface_count, 0)

class ApkDeliveryTest(unittest.TestCase):
    def test_independent_runners_and_apk_signature_verification(self):
        self.assertEqual([], apk_delivery_violations(WORKFLOW.read_text(encoding="utf-8")))

    def test_rejects_removed_signer_check_or_duplicate_ocr_delivery(self):
        source = WORKFLOW.read_text(encoding="utf-8")
        for old, new in (
            ("run: bash tools/ci/development-signing.sh verify", "run: echo"),
            (":ocr-plugin:testDebugUnitTest", ":ocr-plugin:assembleDebug"),
            ("    name: Freedom-verified-apks\n", "    name: Freedom-debug-apk-candidate\n"),
            (TRUSTED, "${{ always() }}"),
            (TRUSTED, "${{ github.event_name != 'pull_request' && github.ref == 'refs/heads/PP' }}"),
            (TRUSTED, TRUSTED.replace("refs/heads/PP-DEV", "refs/heads/untrusted")),
            (TRUSTED, TRUSTED.replace("github.event_name != 'pull_request' && ", "")),
            ("FREEDOM_DEV_KEYSTORE_BASE64: ${{ secrets.FREEDOM_DEV_KEYSTORE_BASE64 }}", "FREEDOM_DEV_KEYSTORE_BASE64: invalid"),
        ):
            self.assertIn(old, source)
            with self.subTest(old=old):
                self.assertTrue(apk_delivery_violations(source.replace(old, new, 1)))

    def test_rejects_serial_build_or_upload_and_failure_masking(self):
        source = WORKFLOW.read_text(encoding="utf-8")
        for old, new in (
            ("  build-freedom-apk:\n    name: \"Group 4 — Build Freedom debug APK\"\n    needs: arch-guard",
             "  build-freedom-apk:\n    name: \"Group 4 — Build Freedom debug APK\"\n    needs: [arch-guard, test]"),
            ("    name: \"Groups 2–3 — Action safety and business closures\"",
             "    name: \"Groups 2–3 — Action safety and business closures\"\n    continue-on-error: true"),
            ("path: app/build/outputs/apk/debug/app-debug.apk", "path: arbitrary.apk"),
            ("${{ always() }}", "success()"),
            ("    needs: [test, build-freedom-apk, build-ocr-plugin-apk, codeql]",
             "    needs: [test]"),
        ):
            self.assertIn(old, source)
            with self.subTest(old=old):
                self.assertTrue(apk_delivery_violations(source.replace(old, new, 1)))

        for old, new in (
            (CODEQL_RELEASE_SCOPE, "${{ always() }}"),
            (CODEQL_RELEASE_SCOPE, "${{ false }}"),
            (PUBLISH_SCOPE, "${{ always() }}"),
            ('    tags:\n      - "**"\n', ""),
            ("  release:\n    types: [published]\n", ""),
        ):
            self.assertIn(old, source)
            with self.subTest(old=old):
                self.assertTrue(apk_delivery_violations(source.replace(old, new, 1)))

    def test_rejects_duplicate_assembly_or_comparison_build(self):
        source = WORKFLOW.read_text(encoding="utf-8")
        for extra in (":ocr-plugin:assembleDebug", ":app:assembleDebug", "-PfreedomShrinkDebug=true"):
            with self.subTest(extra=extra):
                self.assertTrue(apk_delivery_violations(source + "\n" + extra + "\n"))

    def test_development_signing_does_not_replace_release_or_signature_permission(self):
        for module in ("app", "ocr-plugin"):
            gradle = (ROOT / module / "build.gradle.kts").read_text(encoding="utf-8")
            self.assertIn('providers.gradleProperty("freedomDevStoreFile")', gradle)
            self.assertIn('getByName("debug")', gradle)
            self.assertIn('keyAlias = "androiddebugkey"', gradle)
            self.assertIn('signingConfig = signingConfigs.getByName("freedomRelease")', gradle)
        manifest = (ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
        self.assertIn('android:protectionLevel="signature"', manifest)
        plugin = (ROOT / "ocr-plugin/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
        self.assertIn('android:permission="com.freedom.permission.BIND_OCR_PLUGIN"', plugin)

    def test_optional_development_signer_and_default_debug_apk(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            env = dict(os.environ)
            for key in ("FREEDOM_DEV_KEYSTORE_BASE64", "FREEDOM_DEV_SIGNER_SHA256",
                        "ORG_GRADLE_PROJECT_freedomDevStoreFile"):
                env.pop(key, None)
            env.update(RUNNER_TEMP=str(root), GITHUB_ENV=str(root / "github-env"),
                       ANDROID_SDK_ROOT=str(root / "sdk"))
            # Mock apksigner isolates the script policy from the Android SDK.
            signer = root / "sdk/build-tools/35.0.0/apksigner"
            signer.parent.mkdir(parents=True)
            signer.write_text(
                '#!/bin/bash\n'
                '[[ "$1" == verify && "$2" == --verbose && "$3" == --print-certs ]] || exit 2\n'
                '[[ "$MOCK_INVALID_APK" != 1 ]] || exit 1\n'
                'printf "Signer #1 certificate SHA-256 digest: %s\\n" "$MOCK_SIGNER"\n',
                encoding="utf-8")
            signer.chmod(0o700)
            digest = "a" * 64
            env.update(MOCK_SIGNER=digest, MOCK_INVALID_APK="0")

            def run(*args, **extra):
                return subprocess.run(["bash", str(SIGNING), *args],
                                      env={**env, **extra}, capture_output=True, text=True)

            restored = run("restore")
            self.assertEqual(0, restored.returncode, restored.stderr)
            self.assertFalse((root / "freedom-dev.keystore").exists())
            self.assertFalse((root / "github-env").exists())
            default = run("verify", "debug.apk")
            self.assertEqual(0, default.returncode, default.stderr)
            self.assertIn("FREEDOM_DEFAULT_DEBUG_APK_VERIFIED", default.stdout)
            self.assertNotIn("FREEDOM_DEV_APK_SIGNING_VERIFIED", default.stdout)
            fixed = run("verify", "debug.apk", FREEDOM_DEV_SIGNER_SHA256=digest)
            self.assertEqual(0, fixed.returncode, fixed.stderr)
            self.assertIn("FREEDOM_DEV_APK_SIGNING_VERIFIED", fixed.stdout)
            self.assertNotEqual(0, run("verify", "debug.apk",
                                      FREEDOM_DEV_SIGNER_SHA256="b" * 64).returncode)
            self.assertNotEqual(0, run("verify", "debug.apk", MOCK_INVALID_APK="1").returncode)
            self.assertNotEqual(0, run("verify", "debug.apk", MOCK_SIGNER="invalid").returncode)
            self.assertNotEqual(0, run("restore", FREEDOM_DEV_KEYSTORE_BASE64="%%%").returncode)

class EngineeringVerifierTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        # Share only immutable checkout content, never a detector verdict.
        cls.recovery_code = dict(guard.kotlin_test_baseline())

    def test_large_classes_are_advisories_not_automatic_violations(self):
        import tempfile

        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            source = root / "app/src/main/java/com/freedom/features/sample/LargeRuntime.kt"
            source.parent.mkdir(parents=True, exist_ok=True)
            source.write_text("\n".join(["class LargeRuntime {"] + ["    fun step() {}" for _ in range(1100)] + ["}"]), encoding="utf-8")
            advisories = guard.architecture_advisories(root)
            self.assertEqual(len(advisories), 1)
            self.assertIn("LargeRuntime.kt", advisories[0])

    def test_current_agents_manifest_and_parts_pass_integrity_check(self):
        root = Path(__file__).resolve().parents[2]
        self.assertEqual(guard.agents_integrity_violations(root), [])

    def test_agents_integrity_rejects_modified_or_missing_content(self):
        import shutil
        import tempfile

        with tempfile.TemporaryDirectory() as tmp:
            repository = Path(__file__).resolve().parents[2]
            root = Path(tmp)
            shutil.copytree(repository / "docs/agent", root / "docs/agent")
            shutil.copyfile(repository / "AGENTS.md", root / "AGENTS.md")

            self.assertEqual(guard.agents_integrity_violations(root), [])
            global_constraint = root / "docs/agent/parts/00-架构冻结与强制约束.md"
            original_global_constraint = global_constraint.read_bytes()
            global_constraint.write_bytes(original_global_constraint + b"corrupted")
            self.assertTrue(any("SHA-256 mismatch: docs/agent/parts/00-" in item for item in
                                guard.agents_integrity_violations(root)))
            global_constraint.write_bytes(original_global_constraint)
            global_constraint.unlink()
            self.assertTrue(any("missing global constraints" in item for item in
                                guard.agents_integrity_violations(root)))
            global_constraint.write_bytes(original_global_constraint)

            fragment = next((root / "docs/agent/parts").glob("01-*.md"))
            original = fragment.read_bytes()
            fragment.write_bytes(original + b"corrupted")
            self.assertTrue(any("SHA-256 mismatch" in item for item in
                                guard.agents_integrity_violations(root)))
            fragment.write_bytes(original)

            fragment.unlink()
            self.assertTrue(any("missing part" in item for item in
                                guard.agents_integrity_violations(root)))
            fragment.write_bytes(original)

            archive = root / "docs/agent/source/Android_无障碍落地开发手册.original.md"
            archive_content = archive.read_bytes()
            archive.write_bytes(archive_content + b"corrupted")
            self.assertTrue(any("SHA-256 mismatch" in item for item in
                                guard.agents_integrity_violations(root)))
            archive.write_bytes(archive_content)

            new_fragment = next((root / "docs/agent/parts").glob("14-*.md"))
            new_content = new_fragment.read_bytes()
            new_fragment.write_bytes(new_content + b"corrupted")
            self.assertTrue(any("SHA-256 mismatch" in item for item in
                                guard.agents_integrity_violations(root)))
            new_fragment.unlink()
            self.assertTrue(any("missing part" in item for item in
                                guard.agents_integrity_violations(root)))
            new_fragment.write_bytes(new_content)

            entry = root / "AGENTS.md"
            entry_text = entry.read_text(encoding="utf-8")
            global_path = "docs/agent/parts/00-架构冻结与强制约束.md"
            self.assertIn(global_path, entry_text)
            entry.write_text(entry_text.replace(global_path, "unindexed-global-constraints.md"), encoding="utf-8")
            self.assertTrue(any("task index" in item for item in
                                guard.agents_integrity_violations(root)))
            entry.write_text(entry_text, encoding="utf-8")
            new_path = new_fragment.relative_to(root).as_posix()
            self.assertIn(new_path, entry_text)
            entry.write_text(entry_text.replace(new_path, "unindexed.md"), encoding="utf-8")
            self.assertTrue(any("task index" in item for item in
                                guard.agents_integrity_violations(root)))
            entry.write_text(entry_text, encoding="utf-8")
            self.assertEqual(guard.agents_integrity_violations(root), [])

    def test_agents_integrity_rejects_manifest_mismatch(self):
        import json
        import shutil
        import tempfile

        with tempfile.TemporaryDirectory() as tmp:
            repository = Path(__file__).resolve().parents[2]
            root = Path(tmp)
            shutil.copytree(repository / "docs/agent", root / "docs/agent")
            shutil.copyfile(repository / "AGENTS.md", root / "AGENTS.md")
            manifest_path = root / "docs/agent/INTEGRITY.json"
            manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
            original_part_sha = manifest["parts"][0]["sha256"]
            manifest["parts"][0]["sha256"] = "0" * 64
            manifest_path.write_text(json.dumps(manifest, ensure_ascii=False), encoding="utf-8")
            self.assertTrue(any("SHA-256 mismatch" in item for item in
                                guard.agents_integrity_violations(root)))
            manifest["parts"][0]["sha256"] = original_part_sha
            manifest.pop("global_constraints")
            manifest_path.write_text(json.dumps(manifest, ensure_ascii=False), encoding="utf-8")
            self.assertTrue(any("global constraints" in item for item in
                                guard.agents_integrity_violations(root)))


class TestGovernanceAdmissionTest(unittest.TestCase):
    def test_registered_source_inventory_matches_current_tree(self):
        self.assertEqual([], guard.test_source_inventory_violations(guard.test_source_inventory(ROOT)))

    def test_unregistered_retired_or_missing_test_sources_are_rejected(self):
        registered = {path for paths in guard.TEST_SOURCE_REGISTRY.values() for path in paths}
        self.assertEqual([], guard.test_source_inventory_violations(registered))
        for path in (
            "tools/architecture/test_pp_r00_freeze.py",
            "tools/architecture/test_data_security.py",
            "tools/architecture/renamed_legacy.py",
            "business/src/test/kotlin/UnexpectedTest.kt",
            "app/src/androidTest/java/Unexpected.java",
            "tools/other/test_unregistered.py",
        ):
            with self.subTest(path=path):
                self.assertIn("Test governance: unregistered source: " + path,
                              guard.test_source_inventory_violations(registered | {path}))
        for path in (
            "tools/architecture/test_lifecycle_recovery.py",
            "business/src/test/kotlin/com/freedom/features/aireply/PrivateMessagesGoldenClosureTest.kt",
            "app/src/test/java/com/freedom/architecture/TestSourceResolver.kt",
        ):
            with self.subTest(path=path):
                self.assertIn("Test governance: required source missing: " + path,
                              guard.test_source_inventory_violations(registered - {path}))
        self.assertEqual([], guard.test_source_inventory_violations(
            registered | {"app/src/main/java/Normal.kt", "app/src/test/resources/device.txt"}))

    def test_existing_execution_entries_reject_filters_and_conditional_skips(self):
        source = WORKFLOW.read_text(encoding="utf-8")
        self.assertEqual([], guard.test_execution_entry_violations(source))
        for old, new in (
            ("-p 'test_*.py'", "-p 'test_ai_*.py'"),
            ("        run: python3 tools/architecture/verify_boundaries.py",
             "        if: false\n        run: python3 tools/architecture/verify_boundaries.py"),
            ("--stacktrace --info --continue", "--stacktrace --info --continue --tests OnlyOneTest"),
            (":business:test --rerun \\", ":business:test -x :core:test \\"),
            ("        run: python3 tools/architecture/verify_business_results.py",
             "        if: false\n        run: python3 tools/architecture/verify_business_results.py"),
        ):
            self.assertIn(old, source)
            with self.subTest(old=old):
                self.assertTrue(guard.test_execution_entry_violations(source.replace(old, new, 1)))
        for task in (":business:test", ":core:test", ":gesture-core:test",
                     ":gesture-runtime:test", ":app:testDebugUnitTest",
                     ":ocr-plugin:testDebugUnitTest"):
            fresh = task + " --rerun"
            self.assertIn(fresh, source)
            with self.subTest(cached_test=task):
                self.assertIn("Test governance: required fresh Gradle test task: " + task,
                              guard.test_execution_entry_violations(
                                  source.replace(fresh, task, 1)))

class HistoricalWorkflowDeliveryBoundaryTest(unittest.TestCase):
    # ArchitectureBoundaryTest#ciRunsTheArchitectureGateBeforeAndroidBuild
    def test_ciRunsTheArchitectureGateBeforeAndroidBuild(self):
        workflow = (ROOT / ".github/workflows/android-build.yml").read_text(encoding="utf-8")
        self.assertIn("jobs:", workflow)
        jobs_section = workflow.split("jobs:", 1)[1]
        self.assertTrue(jobs_section.strip())
        markers = list(re.finditer(r"(?m)^  ([A-Za-z0-9_-]+):\s*$", jobs_section))
        ids = ["arch-guard", "test", "build-freedom-apk", "build-ocr-plugin-apk", "codeql", "publish-apks"]
        self.assertEqual(ids, [marker.group(1) for marker in markers])
        jobs = {marker.group(1): jobs_section[marker.end():markers[i+1].start() if i+1 < len(markers) else len(jobs_section)]
                for i, marker in enumerate(markers)}

        def dependencies(body):
            match = re.search(r"(?m)^    needs:[ \t]*(.+)$", body)
            return {part.strip() for part in (match.group(1).strip().strip("[]").split(",") if match else []) if part.strip()}

        arch = jobs["arch-guard"]
        unit = arch.find("python3 -m unittest discover -s tools/architecture")
        gate = arch.find("python3 tools/architecture/verify_boundaries.py")
        self.assertGreaterEqual(unit, 0)
        self.assertGreaterEqual(gate, 0)
        self.assertLess(unit, gate)
        self.assertNotIn("gradle --no-daemon", arch)
        self.assertIn("ET.parse(path)", arch)
        for job_id in ("test", "build-freedom-apk", "build-ocr-plugin-apk"):
            body = jobs[job_id]
            if job_id != "test":
                self.assertIn("arch-guard", dependencies(body))
            self.assertIn("gradle --no-daemon", body)

        test = jobs["test"]
        for task in (":core:test", ":business:test", ":gesture-core:test", ":gesture-runtime:test",
                     ":app:testDebugUnitTest", ":ocr-plugin:testDebugUnitTest"):
            self.assertIn(task, test)
        self.assertIn("if: always()", test)
        self.assertIn("python3 tools/architecture/verify_business_results.py", test)
        freedom, ocr = jobs["build-freedom-apk"], jobs["build-ocr-plugin-apk"]
        self.assertEqual({"arch-guard"}, dependencies(freedom))
        self.assertEqual({"arch-guard"}, dependencies(ocr))
        self.assertIn(":app:assembleDebug", freedom)
        self.assertIn(":ocr-plugin:assembleDebug", ocr)
        for task in (":app:assembleDebug", ":ocr-plugin:assembleDebug", ":ocr-plugin:testDebugUnitTest"):
            self.assertEqual(1, len(re.findall(re.escape(task), workflow)), task)
        self.assertNotIn("freedomShrinkDebug", workflow)
        self.assertNotIn("Freedom-slim-debug-apk", workflow)
        for body, upload, artifact in (
            (freedom, "Upload Freedom candidate APK", "Freedom-debug-apk-candidate"),
            (ocr, "Upload OCR plugin candidate APK", "Freedom-OCR-plugin-debug-apk-candidate"),
        ):
            key = body.find("- name: Restore optional development signing key")
            signature = body.find("- name: Verify APK signature (fixed certificate when configured)")
            upload_index = body.find("- name: " + upload)
            self.assertGreaterEqual(key, 0)
            self.assertIn("secrets.FREEDOM_DEV_KEYSTORE_BASE64", body)
            self.assertTrue(key < signature < upload_index)
            self.assertIn("tools/ci/development-signing.sh verify", body)
            self.assertIn(artifact, body)
        self.assertNotIn("- name: Run OCR plugin unit tests", ocr)
        publish = jobs["publish-apks"]
        self.assertEqual({"test", "build-freedom-apk", "build-ocr-plugin-apk", "codeql"}, dependencies(publish))
        self.assertEqual(2, publish.count("actions/download-artifact@v4"))
        self.assertIn("Freedom-verified-apks", publish)
        self.assertIsNone(re.search(r"(?m)^\s*continue-on-error:", workflow))
        codeql = jobs["codeql"]
        self.assertIsNotNone(re.search(r"(?m)^    needs: arch-guard\s*$", codeql))
        for token in ("languages: java-kotlin", "build-mode: manual", "security-extended,security-and-quality",
                      ":app:compileDebugKotlin", ":app:compileDebugJavaWithJavac", ":ocr-plugin:compileDebugKotlin",
                      ":ocr-plugin:compileDebugJavaWithJavac", ":app:compileDebugUnitTestKotlin",
                      ":app:compileDebugUnitTestJavaWithJavac", ":core:testClasses", ":business:testClasses",
                      ":gesture-core:testClasses", ":gesture-runtime:testClasses"):
            self.assertIn(token, codeql)
        self.assertNotIn(":app:assembleDebug", codeql)
        self.assertNotIn(":ocr-plugin:assembleDebug", codeql)
