"""A01: module boundaries, dependency direction and scan coverage.

Migrated active tests from the frozen PP-DEV baseline.
Original tests remain active until the verified cutover.
"""
import fnmatch
import re
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import verify_boundaries as guard  # noqa: E402
from tools.architecture.verify_boundaries import (
    ALLOWED_PROJECT_DEPENDENCIES, EXPECTED_MODULES, kotlin_sources,
    mask_kotlin_non_code, project_dependencies, strip_gradle_comments,
)

ROOT = Path(__file__).resolve().parents[2]

MODULES = {
  ":app": "app",
  ":business": "business",
  ":core": "core",
  ":gesture-api": "gesture/gesture-api",
  ":gesture-core": "gesture/gesture-core",
  ":gesture-runtime": "gesture/gesture-runtime",
  ":gesture-android": "gesture/gesture-android",
  ":ocr-plugin-api": "ocr-plugin-api",
  ":ocr-plugin": "ocr-plugin"
}
# The first R09-A CI exposed one intentional source-history placeholder.
# Excluded files must contain no executable or declarative Kotlin code.
# A historical placeholder may be edited or removed without an approval fingerprint.
def excluded_inventory_violations(actual):
    issues = []
    for path, source in actual.items():
        code = mask_kotlin_non_code(source).strip()
        if code and not re.fullmatch(r"package\s+[\w.]+\s*;?", code):
            issues.append("production code excluded by Gradle: " + path)
    return issues

def coverage_violations(root):
    issues = []
    physical = set()
    explicitly_excluded = {}
    for module, directory in MODULES.items():
        main = root / directory / "src/main"
        if not main.is_dir() or main.is_symlink():
            issues.append("missing or redirected module root: " + module)
            continue
        files = {p for p in main.rglob("*.kt") if p.is_file()}
        java = {p for p in main.rglob("*.java") if p.is_file()}
        if java:
            issues.append("Java production files require explicit scan support: " + module)
        if not files:
            issues.append("empty module: " + module)
        physical.update(files)
        build = strip_gradle_comments((root / directory / "build.gradle.kts").read_text(encoding="utf-8"))
        if module in (":core", ":business", ":gesture-api", ":gesture-core",
                      ":gesture-runtime", ":gesture-android"):
            # These six existing modules explicitly select Kotlin sources from their own root.
            # Exclude the separate test source-set block before reading the literal patterns.
            production = build.split("val test by getting", 1)[0]
            if 'kotlin.srcDir("src/main/kotlin")' not in production or "app/src/main" in production:
                issues.append("non-local source selection: " + module)
            include, exclude = [], []
            for kind, args in re.findall(r"kotlin\.(include|exclude)\s*\(([^)]*)\)", production, re.S):
                (include if kind == "include" else exclude).extend(re.findall(r'"([^"]+)"', args))
            source_root = main / "kotlin"
            if not include:
                issues.append("missing source selection: " + module)
            for file in sorted(files):
                if not file.is_relative_to(source_root):
                    issues.append("non-local Kotlin source: " + str(file.relative_to(root)))
                    continue
                relative = file.relative_to(source_root).as_posix()
                if not any(fnmatch.fnmatchcase(relative, pattern) for pattern in include):
                    issues.append("physical source outside declared main inclusion: " + str(file.relative_to(root)))
                if any(fnmatch.fnmatchcase(relative, pattern) for pattern in exclude):
                    explicitly_excluded[file.relative_to(root).as_posix()] = file.read_text(encoding="utf-8")
    issues.extend(excluded_inventory_violations(explicitly_excluded))
    scanned = set(kotlin_sources(root))
    for path in sorted(physical - scanned):
        issues.append("production source omitted by existing scanner: " + str(path.relative_to(root)))
    for path in sorted(scanned - physical):
        issues.append("scanner source outside module main roots: " + str(path.relative_to(root)))
    return issues

def graph_violations(graph):
    issues = []
    if set(graph) != set(EXPECTED_MODULES):
        issues.append("module inventory differs")
    for module, edges in graph.items():
        if edges != ALLOWED_PROJECT_DEPENDENCIES.get(module, set()):
            issues.append("module dependency differs: " + module)
    def visit(module, path):
        if module in path:
            issues.append("cyclic module dependency: " + " -> ".join((*path, module)))
            return
        for target in sorted(graph.get(module, set())):
            visit(target, (*path, module))
    for module in sorted(graph):
        visit(module, ())
    return issues

class ModuleCoverageTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.sources = {p.relative_to(ROOT).as_posix(): p.read_text(encoding="utf-8")
                       for p in kotlin_sources(ROOT)}

    def test_all_physical_main_sources_are_in_existing_scan_and_module_selection(self):
        self.assertEqual([], coverage_violations(ROOT))

    def test_excluded_placeholder_cannot_hide_production_code(self):
        self.assertEqual([], excluded_inventory_violations({}))
        self.assertEqual([], excluded_inventory_violations({"moved.kt": "package sample\n// history\n"}))
        for code in ("class Hidden", "fun bypass() = Unit", "val hidden = 1"):
            with self.subTest(code=code):
                self.assertTrue(excluded_inventory_violations({"unexpected.kt": "package sample\n" + code}))

    def test_actual_project_dependency_graph_is_acyclic_and_matches_existing_contract(self):
        graph = {module: project_dependencies(ROOT / directory / "build.gradle.kts")
                 for module, directory in MODULES.items()}
        self.assertEqual([], graph_violations(graph))
        graph[":core"] = {":app"}
        self.assertTrue(graph_violations(graph))

class ModuleBoundaryVerifierTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        # Read the actual P1 production graph, not hand-written fragments that could miss
        # renamed sources or detached verifier calls.
        root = Path(__file__).resolve().parents[2]
        cls.recovery_code = {
            source.relative_to(root).as_posix(): guard.mask_kotlin_non_code(
                source.read_text(encoding="utf-8")
            )
            for source in guard.kotlin_sources(root)
        }

    def test_p0_authority_guard_protects_core_dependency_direction(self):
        changed = dict(self.recovery_code)
        changed["core/src/main/kotlin/com/freedom/core/runtime/Bad.kt"] = \
            "import com.freedom.features.aireply.AiReplyObservationRuntime\n"
        self.assertTrue(any("core cannot import" in item
                            for item in guard.architecture_authority_violations(changed)))

    def test_kotlin_scanner_ignores_comments_and_string_literals(self):
        source = '''
            // service.dispatchGesture(description)
            val text = "GestureCommand( is documentation only"
            /* GestureSpec( in a comment */
            actual.dispatchGesture(command)
        '''
        masked = guard.mask_kotlin_non_code(source)
        self.assertNotIn("service.dispatchGesture", masked)
        self.assertNotIn("GestureCommand(", masked)
        self.assertNotIn("GestureSpec(", masked)
        self.assertIn("actual.dispatchGesture(command)", masked)

    def test_gradle_dependency_parser_ignores_comments(self):
        import tempfile

        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "build.gradle.kts"
            path.write_text('''
                dependencies {
                    api(project(":core"))
                    // implementation(project(":gesture-runtime"))
                }
            ''', encoding="utf-8")
            self.assertEqual(guard.project_dependencies(path), {":core"})

    def test_runtime_dependency_policy_does_not_export_geometry_module(self):
        self.assertIn(":gesture-core", guard.ALLOWED_PROJECT_DEPENDENCIES[":gesture-runtime"])
        # The build-file-specific API/implementation rule is enforced by inspect_project.
        self.assertNotIn(":gesture-core", guard.ALLOWED_PROJECT_DEPENDENCIES[":business"])

    def test_business_module_cannot_add_runtime_dependency(self):
        actual = {":core", ":gesture-api", ":gesture-runtime"}
        allowed = guard.ALLOWED_PROJECT_DEPENDENCIES[":business"]
        self.assertEqual(actual - allowed, {":gesture-runtime"})

    def test_ocr_plugin_is_not_a_host_gradle_dependency(self):
        self.assertIn(":ocr-plugin", guard.EXPECTED_MODULES)
        self.assertIn(":ocr-plugin-api", guard.EXPECTED_MODULES)
        self.assertEqual(guard.ALLOWED_PROJECT_DEPENDENCIES[":ocr-plugin-api"], set())
        self.assertEqual(guard.ALLOWED_PROJECT_DEPENDENCIES[":ocr-plugin"], {":ocr-plugin-api"})
        self.assertIn(":ocr-plugin-api", guard.ALLOWED_PROJECT_DEPENDENCIES[":app"])
        self.assertNotIn(":ocr-plugin", guard.ALLOWED_PROJECT_DEPENDENCIES[":app"])

    def test_core_test_source_cannot_import_app_implementation(self):
        import tempfile

        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            bad = root / "core/src/test/kotlin/com/freedom/core/runtime/BadBoundaryTest.kt"
            bad.parent.mkdir(parents=True, exist_ok=True)
            bad.write_text(
                "package com.freedom.core.runtime\n"
                "import com.freedom.application.runtime.RunSessionCoordinator\n",
                encoding="utf-8",
            )
            self.assertEqual(
                guard.core_test_application_dependencies(root),
                ["core/src/test/kotlin/com/freedom/core/runtime/BadBoundaryTest.kt"],
            )

# Kotlin package roots mirror the historical TestSourceResolver.resolveAll order.
# The nonempty assertion prevents a module move from silently vacating a guard.
class PackageDependencyBoundaryTest(unittest.TestCase):
    _source_roots = (
        "core/src/main/kotlin", "business/src/main/kotlin",
        "gesture/gesture-api/src/main/kotlin", "gesture/gesture-core/src/main/kotlin",
        "gesture/gesture-runtime/src/main/kotlin", "gesture/gesture-android/src/main/kotlin",
        "app/src/main/java",
    )

    def package_files(self, relative):
        files = sorted({path for base in self._source_roots
                        for path in (ROOT / base / "com/freedom" / relative).rglob("*.kt")
                        if path.is_file()})
        self.assertTrue(files, "Missing package source scope: " + relative)
        return files

    def forbidden_imports(self, files, patterns):
        return [f"{path.relative_to(ROOT)}: {line.strip()}" for path in files
                for line in path.read_text(encoding="utf-8").splitlines()
                if line.strip().startswith("import ")
                and any(re.search(pattern, line.strip()) for pattern in patterns)]

    # ArchitectureBoundaryTest#coreHasNoPlatformOrOuterLayerDependencies
    def test_coreHasNoPlatformOrOuterLayerDependencies(self):
        forbidden = self.forbidden_imports(self.package_files("core"), (
            r"android\.", r"androidx\.",
            r"com\.freedom\.(features|adapters|data|application|accessibility|overlay|ui|stability)\.",
        ))
        self.assertFalse(forbidden, "Core dependency violations:\n" + "\n".join(forbidden))

    # ArchitectureBoundaryTest#featureCodeIsPlatformFreeAndDependsOnlyOnCoreOrItsOwnDomain
    def test_featureCodeIsPlatformFreeAndDependsOnlyOnCoreOrItsOwnDomain(self):
        forbidden = self.forbidden_imports(self.package_files("features"), (
            r"android\.", r"androidx\.",
            r"com\.freedom\.(adapters|data|application|accessibility|overlay|ui|stability)\.",
        ))
        self.assertFalse(forbidden, "Feature dependency violations:\n" + "\n".join(forbidden))

    # ArchitectureBoundaryTest#featureCodeDoesNotEmbedMomoPackageOrActivityIdentifiers
    def test_featureCodeDoesNotEmbedMomoPackageOrActivityIdentifiers(self):
        violations = []
        for file in self.package_files("features"):
            source = file.read_text(encoding="utf-8")
            if (any(token in source for token in ("com.immomo.momo", "MaintabActivity",
                    "LuaViewActivity", "androidx.recyclerview.widget.RecyclerView"))
                    or re.search(r"\bMOMO_[A-Z0-9_]+\b", source)):
                violations.append(str(file.relative_to(ROOT)))
        self.assertFalse(violations, "Feature code must consume adapter-derived semantic evidence, not Momo identifiers:\n" + "\n".join(violations))

    # ArchitectureBoundaryTest#productionMomoIdentityLiteralsAreCentralizedInTheSocialAdapterDescriptor
    def test_productionMomoIdentityLiteralsAreCentralizedInTheSocialAdapterDescriptor(self):
        descriptor = ROOT / "app/src/main/java/com/freedom/adapters/social/momo/MomoAppDescriptor.kt"
        self.assertTrue(descriptor.is_file(), "Momo descriptor is required")
        boundary_files = self.package_files("features") + [
            ROOT / "app/src/main/java/com/freedom/accessibility/FreedomAccessibilityService.kt",
            ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt",
        ]
        violations = []
        for file in boundary_files:
            self.assertTrue(file.is_file(), str(file))
            source = file.read_text(encoding="utf-8")
            if re.search(r"com\.immomo\.momo", source) or "MaintabActivity" in source or "LuaViewActivity" in source:
                violations.append(str(file.relative_to(ROOT)))
        self.assertFalse(violations, "Application and feature boundaries must obtain Momo identifiers from the social adapter descriptor: " + ", ".join(violations))

    # ArchitectureBoundaryTest#applicationLayerHasNoAndroidOrConcreteAdapterDataDependencies
    def test_applicationLayerHasNoAndroidOrConcreteAdapterDataDependencies(self):
        forbidden = self.forbidden_imports(self.package_files("application"), (
            r"android\.", r"androidx\.",
            r"com\.freedom\.(adapters|data|accessibility|overlay|ui|stability)\.",
        ))
        self.assertFalse(forbidden, "Application dependency violations:\n" + "\n".join(forbidden))

    # ArchitectureBoundaryTest#presentationAndBusinessFeaturesDependOnRepositoryPortsRatherThanDataImplementation
    def test_presentationAndBusinessFeaturesDependOnRepositoryPortsRatherThanDataImplementation(self):
        forbidden = self.forbidden_imports(self.package_files("ui") + self.package_files("features"), (
            r"com\.freedom\.data\.",
        ))
        self.assertFalse(forbidden, "UI/Feature must not depend on concrete Data classes:\n" + "\n".join(forbidden))

    # ArchitectureBoundaryTest#presentationUiDependsOnPortsAndCallbacksNotConcreteAdaptersOrData
    def test_presentationUiDependsOnPortsAndCallbacksNotConcreteAdaptersOrData(self):
        forbidden = self.forbidden_imports(self.package_files("ui"), (
            r"com\.freedom\.(adapters|data|accessibility|stability)\.",
        ))
        self.assertFalse(forbidden, "UI must use application ports/callbacks rather than concrete platform or data adapters:\n" + "\n".join(forbidden))

    # ArchitectureBoundaryTest#platformImplementationsAreNotStoredUnderCoreOrFeaturePackages
    def test_platformImplementationsAreNotStoredUnderCoreOrFeaturePackages(self):
        old_paths = (
            "core/accessibility/android/AndroidAccessibilityGateway.kt",
            "core/accessibility/android/AndroidAccessibilityEventNormalizer.kt",
            "core/runtime/android/HandlerTaskScheduler.kt",
            "features/accountbrowse/android/AndroidAccountBrowseWorkflow.kt",
        )
        present = [str(path.relative_to(ROOT)) for base in self._source_roots for relative in old_paths
                   if (path := ROOT / base / "com/freedom" / relative).exists()]
        self.assertFalse(present, "Android implementations remain inside Core/Feature: " + ", ".join(present))
