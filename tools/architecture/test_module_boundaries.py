"""A01: independent module-boundary regression tests for Main's only gate."""
from pathlib import Path
import tempfile
import unittest

import verify


class ModuleBoundariesTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.gesture = self.root / "gesture"
        self.sources = []
        for name in ("api", "algorithm", "execution", "android"):
            path = self.gesture / name / "Example.kt"
            path.parent.mkdir(parents=True)
            path.write_text("package com.freedom.gesture.api\n", encoding="utf-8")
            self.sources.append(path)
        self.build = self.gesture / "build.gradle.kts"
        self.build.write_text("dependencies { }", encoding="utf-8")

    def test_current_physical_boundaries_are_accepted(self):
        verify.module_boundaries(self.root, verify.gesture_sources(self.root))

    def test_missing_physical_boundary_is_rejected(self):
        self.sources[1].unlink()
        with self.assertRaisesRegex(AssertionError, "Missing gesture source boundary"):
            verify.gesture_sources(self.root)

    def test_external_dependency_and_algorithm_android_import_are_rejected(self):
        for source in ("import com.freedom.ui.UiHost", "import android.graphics.Path",
                       "class Example(val lease: TaskLease)"):
            with self.subTest(source=source):
                self.sources[1].write_text(source, encoding="utf-8")
                with self.assertRaises(AssertionError):
                    verify.module_boundaries(self.root, self.sources)

    def test_project_dependency_is_rejected(self):
        self.build.write_text('dependencies { api (project (":app")) }', encoding="utf-8")
        with self.assertRaisesRegex(AssertionError, "External project dependency"):
            verify.module_boundaries(self.root, self.sources)

    def test_accessibility_service_contract_is_registered_once(self):
        verify.architecture(Path(__file__).resolve().parents[2])
