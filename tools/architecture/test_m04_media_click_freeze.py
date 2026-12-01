"""M04 D-08: prevent the retired manual media test entry from returning.

Historical click hashes and source-order freezes are no longer executable.
The independent retired-entry boundary check remains active.
"""
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


class M04MediaClickFreezeTest(unittest.TestCase):
    def test_retired_manual_media_entry_is_absent(self):
        paths = [
            "app/src/main/java/com/freedom/ui/config/ConfigurationHome.kt",
            "app/src/main/java/com/freedom/application/TaskLaunchParameters.kt",
            "app/src/main/java/com/freedom/application/ports/TaskLaunchParametersRepository.kt",
            "app/src/main/java/com/freedom/data/TaskLaunchParametersStore.kt",
            "app/src/main/java/com/freedom/app/AppCompositionRoot.kt",
            "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt",
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt",
        ]
        for path in paths:
            source = (ROOT / path).read_text(encoding="utf-8")
            for marker in ("imageSendTestRequestId", "isImageSendTestRequestAvailable",
                           "claimImageSendTestRequest", "isImageSendTestRun",
                           "buildImageSendTestRow", "ChatImageSendTestPort",
                           "SEND_TAP_COMPLETED_DELIVERY_NOT_VERIFIED",
                           "SWITCH_TAPPED_ONCE_AND_CHAT_RETURNED_STATE_NOT_READ"):
                with self.subTest(path=path, marker=marker):
                    self.assertNotIn(marker, source)
        self.assertFalse((ROOT / "business/src/main/kotlin/com/freedom/features/aireply/ports/ChatImageSendTestPort.kt").exists())
