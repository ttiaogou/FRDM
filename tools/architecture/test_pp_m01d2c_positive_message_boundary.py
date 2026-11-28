"""D2-C: auxiliary subtypes are retired; business consumers reuse exact row ownership."""
import re
import subprocess
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ADAPTER = ROOT / "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt"
MODEL = ROOT / "business/src/main/kotlin/com/freedom/features/aireply/domain/message/ChatMessage.kt"
POLICY = ROOT / "app/src/main/java/com/freedom/adapters/social/momo/MomoChatRowCandidatePolicy.kt"
INDEX = ROOT / "business/src/main/kotlin/com/freedom/features/aireply/domain/message/ChatMessageObservationIndex.kt"

RETIRED = re.compile(r"ChatMessageRowKind\s*\.\s*(SYSTEM_NOTICE|SYSTEM_CARD|TIME_SEPARATOR)\b|"
                     r"ChatMessageRowReason\s*\.\s*(NOTICE_LAYOUT|SYSTEM_CARD_LAYOUT|TIMESTAMP_LAYOUT)\b|"
                     r"\bisObservedAuxiliaryFeedCard\s*\(")

class M01D2CPositiveMessageBoundaryTest(unittest.TestCase):
    def test_retired_classification_cannot_return_to_tracked_kotlin(self):
        tracked = subprocess.check_output(["git", "ls-files", "-z", "--", "*.kt"], cwd=ROOT)
        paths = [path for path in tracked.decode("utf-8").split("\0") if path]
        self.assertTrue(paths)
        violations = [path for path in paths if RETIRED.search((ROOT / path).read_text(encoding="utf-8"))]
        self.assertEqual([], violations)
        model = MODEL.read_text(encoding="utf-8")
        self.assertIn("enum class ChatMessageRowKind {\n    CHAT_MESSAGE, NON_MESSAGE, UNKNOWN\n}", model)
        policy = POLICY.read_text(encoding="utf-8")
        for token in ("hasCompleteRowHierarchy(rowNodes)", "ChatMessageRowKind.NON_MESSAGE",
                      "ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP", "ChatMessageRowKind.UNKNOWN",
                      "ChatMessageRowKind.CHAT_MESSAGE"):
            self.assertIn(token, policy)

    def test_history_and_dedup_use_existing_confirmed_row_contract(self):
        adapter = ADAPTER.read_text(encoding="utf-8")
        start = adapter.index("    private fun persistConversationMessagesIfVerified(")
        end = adapter.index("    override fun persistChatHeaderValidationDiagnostic(", start)
        persist = adapter[start:end]
        self.assertIn("val confirmedMessages = batch.messages.filter(batch::hasConfirmedChatRow)", persist)
        self.assertIn("if (confirmedMessages.isEmpty()) return", persist)
        self.assertIn("val inputs = confirmedMessages.map", persist)
        self.assertNotIn("val inputs = batch.messages.map", persist)
        self.assertIn("identity.confidence != ContactIdentityConfidence.PLATFORM_ID_VERIFIED", persist)
        index = INDEX.read_text(encoding="utf-8")
        self.assertIn("val confirmedMessages = batch.messages.filter(batch::hasConfirmedChatRow)", index)
        self.assertIn("confirmedMessages.forEach", index)
        self.assertNotIn("batch.messages.forEach", index)
        model = MODEL.read_text(encoding="utf-8")
        self.assertIn("rows.filter { it.kind == ChatMessageRowKind.CHAT_MESSAGE }", model)
        self.assertIn("fun hasConfirmedChatRow(", model)
