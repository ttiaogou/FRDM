"""A04: page recognition, observation and fresh evidence boundaries.

Migrated active tests from the frozen PP-DEV baseline.
Original tests remain active until the verified cutover.
"""
import re
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import verify_boundaries as guard  # noqa: E402
from tools.architecture.verify_boundaries import kotlin_sources, mask_kotlin_non_code

ROOT = Path(__file__).resolve().parents[2]

MEMORY = "app/src/main/java/com/freedom/adapters/social/momo/MomoReceivedGreetingsEntryPositionMemory.kt"
SEARCH = "app/src/main/java/com/freedom/adapters/social/momo/MomoReceivedGreetingsEntrySearchController.kt"
ADAPTER = "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt"
AI = "business/src/main/kotlin/com/freedom/features/aireply/"
RUNTIME = AI + "AiReplyObservationRuntime.kt"
OWNER = AI + "MomoPageObservationCoordinator.kt"
RETIRED = re.compile(r"\b(?:regionRefreshTask|cancelLegacyRegionRefreshHandle|clearLegacyRegionRefreshHandle)\b")
MODULES = ("app", "business", "core", "gesture/gesture-api", "gesture/gesture-core",
           "gesture/gesture-runtime", "gesture/gesture-android", "ocr-plugin-api", "ocr-plugin")


class EntryPositionEvidenceTest(unittest.TestCase):
    def test_directional_hint_is_not_current_visibility_or_tap_authority(self):
        memory = (ROOT / MEMORY).read_text(encoding="utf-8")
        adapter = (ROOT / ADAPTER).read_text(encoding="utf-8")
        search = (ROOT / SEARCH).read_text(encoding="utf-8")
        self.assertIn("if (position != MomoReceivedGreetingsEntryPosition.UNKNOWN) position else lastSearchSide", memory)
        self.assertIn("MomoReceivedGreetingsEntryPosition.UNKNOWN -> Unit", memory)
        self.assertIn("lastSearchSide = position", memory)
        self.assertIn("receivedGreetingsEntryPositionMemory.searchPosition()", adapter)
        self.assertIn("initialPosition == MomoReceivedGreetingsEntryPosition.UNKNOWN) {", search)
        self.assertIn("if (!receivedGreetingsEntrySearchController.start(entryPosition))", adapter)
        self.assertIn("if (!reversed)", search)
        self.assertIn("edgeConfirmation.observe(currentFingerprint, nowMs)", search)

class RegionRefreshObservationTest(unittest.TestCase):
    def test_no_retired_symbol_in_production_tests_or_resource_references(self):
        issues = []
        for module in MODULES:
            directory = ROOT / module
            candidates = list((directory / "src").rglob("*"))
            candidates += list(directory.glob("*.pro"))
            candidates += list(directory.glob("*.gradle.kts"))
            for path in candidates:
                if path.is_file() and path.suffix in {".kt", ".java", ".xml", ".aidl", ".pro", ".kts", ".json", ".properties"}:
                    if RETIRED.search(path.read_text(encoding="utf-8")):
                        issues.append(str(path.relative_to(ROOT)))
        self.assertEqual([], issues)

    def test_live_region_refresh_channel_guards(self):
        runtime = (ROOT / RUNTIME).read_text(encoding="utf-8")
        owner = (ROOT / OWNER).read_text(encoding="utf-8")
        self.assertNotRegex(runtime, RETIRED)
        self.assertNotRegex(owner, RETIRED)
        self.assertIn("regionRefreshChannel.requestSnapshot()", owner)
        self.assertIn("regionRefreshChannel.cancel()", owner)
        self.assertIn("token != fullInspectionCallbackToken || pageInspectionTask == null", owner)

class PageObservationVerifierTest(unittest.TestCase):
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

    def test_p2_observation_ownership_accepts_injected_production_paths(self):
        self.assertEqual(guard.unified_page_observation_violations(self.recovery_code), [])

    def test_p2_observation_guard_rejects_local_fallback_construction(self):
        changed = dict(self.recovery_code)
        momo = "business/src/main/kotlin/com/freedom/features/aireply/MomoPageObservationCoordinator.kt"
        changed[momo] += "\nval local = PageObservationCoordinator(scheduler)\n"
        self.assertTrue(any("bypasses common scheduler" in item
                            for item in guard.unified_page_observation_violations(changed)))
        self.assertTrue(any("construction drift" in item
                            for item in guard.architecture_authority_violations(changed)))

    def test_p2_observation_guard_rejects_direct_greetings_task_start(self):
        changed = dict(self.recovery_code)
        momo = "business/src/main/kotlin/com/freedom/features/aireply/MomoPageObservationCoordinator.kt"
        changed[momo] += "\nonReceivedGreetingsConfirmed = ::startReceivedGreetingsTaskFromConfirmedPage\n"
        self.assertTrue(any("bypasses common scheduler" in item
                            for item in guard.unified_page_observation_violations(changed)))

    def test_p2_observation_guard_rejects_legacy_timers_and_missing_runtime_wiring(self):
        changed = dict(self.recovery_code)
        runtime = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        momo = "business/src/main/kotlin/com/freedom/features/aireply/MomoPageObservationCoordinator.kt"
        changed[momo] = changed[momo].replace(
            "pageInspectionTask = observationCoordinator.scheduleReadOnlyObservation",
            "pageInspectionTask = scheduler.schedule"
        )
        self.assertTrue(any("bypasses common scheduler" in item
                            for item in guard.unified_page_observation_violations(changed)))

        changed = dict(self.recovery_code)
        browse = "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt"
        changed[browse] = changed[browse].replace(
            "accountBrowseRuntime.onCoalescedPageObservation(",
            "accountBrowseRuntime.scheduleStep("
        )
        self.assertTrue(any("missing required wiring" in item or "directly schedules a business step" in item
                            for item in guard.unified_page_observation_violations(changed)))

    def test_p2_observation_guard_rejects_disabled_mode_isolation(self):
        changed = dict(self.recovery_code)
        momo = "business/src/main/kotlin/com/freedom/features/aireply/MomoPageObservationCoordinator.kt"
        changed[momo] = changed[momo].replace(
            "isEnabled = isObservationActive",
            "isEnabled = { true }"
        )
        self.assertTrue(any("missing required wiring" in item
                            for item in guard.unified_page_observation_violations(changed)))

