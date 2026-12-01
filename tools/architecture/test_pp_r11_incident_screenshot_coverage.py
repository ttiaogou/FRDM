"""R11: every admitted incident must attempt and export a trigger screenshot."""
import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]
STORE = ROOT / "app/src/main/java/com/freedom/data/RunIncidentEvidenceStore.kt"
MANAGER = ROOT / "app/src/main/java/com/freedom/data/RunDiagnosticsManager.kt"
COMPOSITION = ROOT / "app/src/main/java/com/freedom/app/AppCompositionRoot.kt"
EXPORT = ROOT / "app/src/main/java/com/freedom/data/RunIncidentAiExport.kt"


class PpR11IncidentScreenshotCoverageTest(unittest.TestCase):
    def test_incident_creation_has_one_central_screenshot_attempt(self):
        source = STORE.read_text(encoding="utf-8")
        self.assertIn("private val captureScreenshot: ((RunDiagnosticEvent) -> ByteArray?)?", source)
        self.assertIn("writeIncidentScreenshot(directory, event)", source)
        self.assertIn('private const val SCREENSHOT = "screenshot.png"', source)
        self.assertIn('private const val SCREENSHOT_STATUS = "screenshot_status.json"', source)
        self.assertIn('"CAPTURE_NOT_REGISTERED"', source)
        self.assertIn('"CAPTURE_FAILED"', source)
        self.assertIn('"WRITE_FAILED"', source)
        self.assertIn('"INCIDENT_TRIGGER_CAPTURED"', source)
        self.assertLess(
            source.index("writeIncidentScreenshot(directory, event)"),
            source.index("stats = stats.copy(captured = stats.captured + 1"),
        )

    def test_android_capture_is_registered_once_at_composition_root(self):
        manager = MANAGER.read_text(encoding="utf-8")
        composition = COMPOSITION.read_text(encoding="utf-8")
        self.assertIn("registerIncidentScreenshotCapture", manager)
        self.assertIn("RunIncidentEvidenceStore(", manager)
        self.assertIn("incidentScreenshotCapture?.invoke(event)", manager)
        self.assertEqual(1, composition.count("RunDiagnosticsManager.get(root.appContext).registerIncidentScreenshotCapture"))
        self.assertIn("captureActiveDisplay(expectedPackage, expectedActivity)", composition)
        self.assertIn("Bitmap.CompressFormat.PNG", composition)
        self.assertIn("CountDownLatch(1)", composition)
        self.assertIn("latch.await(25_000L, TimeUnit.MILLISECONDS)", composition)
        # Preserve the bounded platform wait but require isolation from the writer.
        self.assertIn("submitScreenshot(Runnable {", STORE.read_text(encoding="utf-8"))
        self.assertIn("screenshotWorker.execute(task)", manager)
        self.assertIn("SynchronousQueue<Runnable>()", manager)
        self.assertIn("drainScreenshot(sealing = true)", STORE.read_text(encoding="utf-8"))
        self.assertIn("scheduleScreenshotCommit(runId)", manager)

    def test_ai_export_references_canonical_incident_screenshot(self):
        source = EXPORT.read_text(encoding="utf-8")
        self.assertIn('File(incident, "screenshot.png")', source)
        self.assertIn('File(incident, "screenshot_status.json")', source)
        self.assertIn('"INCIDENT_TRIGGER"', source)
        self.assertIn('"INCIDENT_DIRECTORY"', source)
        self.assertIn('"INCIDENT_TRIGGER_CAPTURE"', source)


if __name__ == "__main__":
    unittest.main()
