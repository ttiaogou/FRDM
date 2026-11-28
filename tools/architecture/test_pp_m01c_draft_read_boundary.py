"""M01-C: classified evidence is consumed by one read-only draft admission owner."""
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
AI = ROOT / "business/src/main/kotlin/com/freedom/features/aireply"

class M01CDraftReadBoundaryTest(unittest.TestCase):
    def test_draft_consumes_effective_sequence_not_platform_classification(self):
        source = (AI / "ai/VisibleDraftContext.kt").read_text(encoding="utf-8")
        for token in ("batch.effectiveMessagesBottomToTop", "batch.isLatestEffectiveMessage(",
                      "batch.areConsecutiveEffectiveMessages(", "batch.hasCompleteEffectiveMessageSequence()",
                      "AiSafeConversationText.visible(", "AiSafeConversationText.diagnosticRejectionReason("):
            self.assertIn(token, source)
        for token in ("AccessibilityNodeInfo", "android.view", "MomoChat", "message_root",
                      "message_tv_", "ChatMessageRowKind.", "ChatMessageRowReason.", "dispatchGesture("):
            self.assertNotIn(token, source)

    def test_recovery_proof_is_not_send_or_return_authority(self):
        source = (AI / "ai/VisibleDraftContext.kt").read_text(encoding="utf-8")
        coordinator = (AI / "ChatMessageReadCoordinator.kt").read_text(encoding="utf-8")
        runtime = (AI / "AiReplyObservationRuntime.kt").read_text(encoding="utf-8")
        self.assertIn("observedBatch === batch", source)
        self.assertIn("val key = VisibleDraftContext.stableVisualDeferralKey(batch, admission)", coordinator)
        self.assertIn("old.observationId == batch.effectiveObservationBatchId", coordinator)
        self.assertIn("batch.capturedAtMillis <= old.capturedAtMillis", coordinator)
        self.assertIn("if (stableVisual && tryDeferUnreadableVisualVisit(snapshot, batch, greetingDetail)) return", runtime)
        begin = runtime.index("    private fun tryDeferUnreadableVisualVisit(")
        end = runtime.index("    private fun schedulePrivatePreSendReadRetry(", begin)
        region = runtime[begin:end]
        for token in ("unreadableVisualReturnIdle()", "hasSameWindowSession(snapshot, fresh)",
                      "AndroidRecoveryExecutionGate.assess", "greetingBindingRejectReason(fresh)",
                      "privateReadDeferralPageReady(fresh)", "repository.save(traversal.checkpoint())",
                      "禁止 BACK"):
            self.assertIn(token, region)
        self.assertLess(region.index("repository.save(traversal.checkpoint())"),
                        region.index("scheduleReturnToSessionList(fresh)"))
        self.assertIn('else if (greetingDetail) {\n                // No terminal outcome or UI permit:', runtime)
        self.assertIn("nextAction=${draftAdmission.recoveryAction}", runtime)
