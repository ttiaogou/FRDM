"""A06: independent failure boundaries of the physical dispatch gate."""
from pathlib import Path
import tempfile
import unittest

import verify


class GestureSafetyTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.owner = self.root / "gesture/android/AndroidGestureDispatcher.kt"
        self.other = self.root / "gesture/execution/Example.kt"
        self.behavior = self.root / "gesture/test/GestureStandaloneTest.kt"
        for path in (self.owner, self.other, self.behavior):
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text("", encoding="utf-8")
        self.owner.write_text("service.dispatchGesture(description, callback, handler)", encoding="utf-8")
        self.sources = [self.owner, self.other]

    def test_only_physical_owner_can_dispatch(self):
        verify.gesture_safety(self.root, self.sources)
        self.other.write_text("service.dispatchGesture(description, callback, handler)", encoding="utf-8")
        with self.assertRaises(AssertionError):
            verify.gesture_safety(self.root, self.sources)

    def test_node_and_global_action_fallbacks_are_rejected(self):
        for token in ("ACTION_CLICK", "ACTION_LONG_CLICK", "ACTION_SCROLL_FORWARD",
                      "ACTION_SCROLL_BACKWARD", "GLOBAL_ACTION_BACK"):
            with self.subTest(token=token):
                self.other.write_text(token, encoding="utf-8")
                with self.assertRaises(AssertionError):
                    verify.gesture_safety(self.root, self.sources)

    def test_missing_dispatch_owner_or_behavior_file_is_rejected(self):
        with self.assertRaisesRegex(AssertionError, "Missing physical dispatch owner"):
            verify.gesture_safety(self.root, [self.other])
        self.behavior.unlink()
        with self.assertRaisesRegex(AssertionError, "Missing B04 tests"):
            verify.gesture_safety(self.root, self.sources)
