"""R08-C exact relocation of pure private-list viewport evidence, with historical R07 inverse."""
import unittest
from pathlib import Path
from tools.architecture.test_pp_r00_freeze import git_blob

ROOT = Path(__file__).resolve().parents[2]
EXECUTOR = "business/src/main/kotlin/com/freedom/features/aireply/PrivateMessagesTraversalTaskExecutor.kt"
POLICY = "business/src/main/kotlin/com/freedom/features/aireply/ports/ChatSessionManagementPolicy.kt"
EXECUTOR_PREVIOUS = "1d12a483673719255862b5c512c8db9fd9219fad"
POLICY_PREVIOUS = "fb8d97a3a33e6c576cc636f7eb95b00f838d6167"
POLICY_BLOCK = "    internal const val COLLECTION_POSITION_PREFIX = \"collection-position:\"\n\n    internal fun visibleSessionKeys(snapshot: ChatPageSnapshot): List<String> =\n        ChatSessionManagementPolicy.orderBottomToTop(\n            snapshot.chatListCandidates.filter {\n                ChatSessionManagementPolicy.isCompleteBoundaryEvidence(it, snapshot.chatListViewport)\n            }\n        ).mapNotNull { candidate ->\n            val identityKey = ChatSessionManagementPolicy.stableSessionKey(candidate)\n            if (identityKey.isBlank()) return@mapNotNull null\n            // Keep exact geometry for boundary, identity-return and checkpoint proof.\n            // Position continuity is evaluated separately; row indexes are not identities.\n            \"$identityKey@${candidate.rowBounds.left},${candidate.rowBounds.top},\" +\n                \"${candidate.rowBounds.right},${candidate.rowBounds.bottom}\"\n        }\n\n    private fun collectionPositionKey(snapshot: ChatPageSnapshot): String? =\n        validatedCollectionRows(snapshot)?.let { rows ->\n            \"$COLLECTION_POSITION_PREFIX${snapshot.windowIdentityKey()}:${rows.first()}:${rows.last()}\"\n        }\n\n    internal fun collectionPositionFromKey(key: String?): Pair<String, IntRange>? {\n        if (key == null || !key.startsWith(COLLECTION_POSITION_PREFIX)) return null\n        val last = key.substringAfterLast(':').toIntOrNull() ?: return null\n        val prefix = key.substringBeforeLast(':')\n        val first = prefix.substringAfterLast(':').toIntOrNull() ?: return null\n        if (first < 0 || last < first) return null\n        return prefix.substringBeforeLast(':') to (first..last)\n    }\n\n    internal fun orderedIdentityKeys(keys: List<String>): List<String> =\n        keys.filterNot { it.startsWith(COLLECTION_POSITION_PREFIX) }\n            .map { it.substringBefore('@') }.filter(String::isNotBlank)\n\n    /** Transient scroll baseline: compare row range first; retain old evidence as fallback. */\n    internal fun scrollPositionKeys(snapshot: ChatPageSnapshot): List<String> {\n        val legacy = visibleSessionKeys(snapshot)\n        if (legacy.isEmpty()) return legacy\n        return collectionPositionKey(snapshot)?.let { listOf(it) + legacy } ?: legacy\n    }\n\n    /** Keep the independent, complete-row boundary stability check; never downgrade a\n     * collection-proven boundary to an identity-only observation when evidence disappears. */\n    internal fun boundaryConfirmationKeys(snapshot: ChatPageSnapshot): List<String> {\n        val legacy = visibleSessionKeys(snapshot)\n        if (legacy.isEmpty()) return legacy\n        val position = collectionPositionKey(snapshot) ?: return legacy\n        return listOf(\"$position:${snapshot.chatListCollectionRowCount}:\" +\n            \"${snapshot.chatListCanScrollForward}:${snapshot.chatListCanScrollBackward}\") + legacy\n    }\n\n"
POLICY_ANCHOR = "object ChatSessionManagementPolicy {\n"
EXECUTOR_INVERSE = [
  [
    "    /** Keep the independent, complete-row boundary stability check; never downgrade a\n     * collection-proven boundary to an identity-only observation when evidence disappears. */\n    fun boundaryConfirmationKeys(snapshot: ChatPageSnapshot): List<String> =\n        ChatSessionManagementPolicy.boundaryConfirmationKeys(snapshot)\n",
    "    /** Keep the independent, complete-row boundary stability check; never downgrade a\n     * collection-proven boundary to an identity-only observation when evidence disappears. */\n    fun boundaryConfirmationKeys(snapshot: ChatPageSnapshot): List<String> {\n        val legacy = visibleSessionKeys(snapshot)\n        if (legacy.isEmpty()) return legacy\n        val position = collectionPositionKey(snapshot) ?: return legacy\n        return listOf(\"$position:${snapshot.chatListCollectionRowCount}:\" +\n            \"${snapshot.chatListCanScrollForward}:${snapshot.chatListCanScrollBackward}\") + legacy\n    }\n",
    1
  ],
  [
    "    /** Transient scroll baseline: compare row range first; retain old evidence as fallback. */\n    fun scrollPositionKeys(snapshot: ChatPageSnapshot): List<String> =\n        ChatSessionManagementPolicy.scrollPositionKeys(snapshot)\n",
    "    /** Transient scroll baseline: compare row range first; retain old evidence as fallback. */\n    fun scrollPositionKeys(snapshot: ChatPageSnapshot): List<String> {\n        val legacy = visibleSessionKeys(snapshot)\n        if (legacy.isEmpty()) return legacy\n        return collectionPositionKey(snapshot)?.let { listOf(it) + legacy } ?: legacy\n    }\n",
    1
  ],
  [
    "    private fun orderedIdentityKeys(keys: List<String>): List<String> =\n        ChatSessionManagementPolicy.orderedIdentityKeys(keys)\n",
    "    private fun orderedIdentityKeys(keys: List<String>): List<String> =\n        keys.filterNot { it.startsWith(COLLECTION_POSITION_PREFIX) }\n            .map { it.substringBefore('@') }.filter(String::isNotBlank)\n",
    1
  ],
  [
    "    private fun collectionPositionFromKey(key: String?): Pair<String, IntRange>? =\n        ChatSessionManagementPolicy.collectionPositionFromKey(key)\n",
    "    private fun collectionPositionFromKey(key: String?): Pair<String, IntRange>? {\n        if (key == null || !key.startsWith(COLLECTION_POSITION_PREFIX)) return null\n        val last = key.substringAfterLast(':').toIntOrNull() ?: return null\n        val prefix = key.substringBeforeLast(':')\n        val first = prefix.substringAfterLast(':').toIntOrNull() ?: return null\n        if (first < 0 || last < first) return null\n        return prefix.substringBeforeLast(':') to (first..last)\n    }\n",
    1
  ],
  [
    "    /** Record only an independently observed list, never a stale coordinate or row target. */\n",
    "    private fun collectionPositionKey(snapshot: ChatPageSnapshot): String? =\n        collectionRows(snapshot)?.let { rows ->\n            \"$COLLECTION_POSITION_PREFIX${snapshot.windowIdentityKey()}:${rows.first()}:${rows.last()}\"\n        }\n\n    /** Record only an independently observed list, never a stale coordinate or row target. */\n",
    1
  ],
  [
    "    fun visibleSessionKeys(snapshot: ChatPageSnapshot): List<String> =\n        ChatSessionManagementPolicy.visibleSessionKeys(snapshot)\n",
    "    fun visibleSessionKeys(snapshot: ChatPageSnapshot): List<String> =\n        ChatSessionManagementPolicy.orderBottomToTop(\n            snapshot.chatListCandidates.filter {\n                ChatSessionManagementPolicy.isCompleteBoundaryEvidence(it, snapshot.chatListViewport)\n            }\n        ).mapNotNull { candidate ->\n            val identityKey = ChatSessionManagementPolicy.stableSessionKey(candidate)\n            if (identityKey.isBlank()) return@mapNotNull null\n            // Keep exact geometry for boundary, identity-return and checkpoint proof.\n            // Position continuity is evaluated separately; row indexes are not identities.\n            \"$identityKey@${candidate.rowBounds.left},${candidate.rowBounds.top},\" +\n                \"${candidate.rowBounds.right},${candidate.rowBounds.bottom}\"\n        }\n",
    1
  ],
  [
    "private const val UNREAD_BOUNDARY_STABILITY_CONFIRMATIONS = 2\n",
    "private const val UNREAD_BOUNDARY_STABILITY_CONFIRMATIONS = 2\nprivate const val COLLECTION_POSITION_PREFIX = \"collection-position:\"\n",
    1
  ],
  [
    "import com.freedom.features.aireply.ports.ChatSessionManagementPolicy\nimport com.freedom.features.aireply.ports.ChatSessionManagementPolicy.COLLECTION_POSITION_PREFIX\n",
    "import com.freedom.features.aireply.ports.ChatSessionManagementPolicy\n",
    1
  ]
]

# L10-A: exact inverse of the approved empty-top scan evidence repair.
L10_EXECUTOR_PREVIOUS = "a1fd5cff7c8ea79204658ea942b2e8e2a5048cb4"
L10_EXECUTOR_CURRENT = "a28a33cd55188a5bcd9eec719ca173c5ce57d9d2"
L10_EXECUTOR_INVERSE = [
  [
    "        cancelledScrollRecoveryCount = 0\n        unreadBoundarySignature = \"\"\n        unreadBoundaryStabilityCount = 0\n        emptyTopScanEvidence = EmptyTopScanEvidence.UNVERIFIED\n        capturedSessionListFingerprints.clear()\n        pendingBoundaryConfirmationKeys = null\n        pendingBoundaryConfirmationToTop = false\n",
    "        cancelledScrollRecoveryCount = 0\n        unreadBoundarySignature = \"\"\n        unreadBoundaryStabilityCount = 0\n        capturedSessionListFingerprints.clear()\n        pendingBoundaryConfirmationKeys = null\n        pendingBoundaryConfirmationToTop = false\n"
  ],
  [
    "    /** Same round; require a newly verified READ boundary or physical end, not old coordinates. */\n    fun beginScanContinuityRecovery() {\n        scanContinuityRecoveryPending = true\n        if (emptyTopScanEvidence == EmptyTopScanEvidence.VERIFIED) {\n            emptyTopScanEvidence = EmptyTopScanEvidence.UNVERIFIED\n        }\n        phase = SessionListTraversalPhase.POSITIONING_AT_BOTTOM\n        atTop = false\n        incompleteUnreadRelocationActive = false\n",
    "    /** Same round; require a newly verified READ boundary or physical end, not old coordinates. */\n    fun beginScanContinuityRecovery() {\n        scanContinuityRecoveryPending = true\n        phase = SessionListTraversalPhase.POSITIONING_AT_BOTTOM\n        atTop = false\n        incompleteUnreadRelocationActive = false\n"
  ],
  [
    "        private set\n    private var unreadBoundarySignature: String = \"\"\n    private var unreadBoundaryStabilityCount: Int = 0\n    // A known partial top with no unread prefix is not a proven READ suffix.\n    // This observation-only proof is never restored from a durable checkpoint.\n    private enum class EmptyTopScanEvidence { UNVERIFIED, SEARCHING_LOWER, VERIFIED }\n    private var emptyTopScanEvidence = EmptyTopScanEvidence.UNVERIFIED\n\n    var normalInboxHadUnread: Boolean = false\n    var normalInboxUnreadStateUnknown: Boolean = false\n",
    "        private set\n    private var unreadBoundarySignature: String = \"\"\n    private var unreadBoundaryStabilityCount: Int = 0\n\n    var normalInboxHadUnread: Boolean = false\n    var normalInboxUnreadStateUnknown: Boolean = false\n"
  ],
  [
    "    }\n\n    fun confirmPhysicalEndForReturnTraversal() {\n        emptyTopScanEvidence = EmptyTopScanEvidence.VERIFIED\n        scanContinuityRecoveryPending = false\n        phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP\n        atTop = false\n",
    "    }\n\n    fun confirmPhysicalEndForReturnTraversal() {\n        scanContinuityRecoveryPending = false\n        phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP\n        atTop = false\n"
  ],
  [
    "        unreadBoundaryStabilityCount = 0\n    }\n\n    /** Negative evidence only: a known top cannot stand in for the unseen lower list. */\n    private fun topHasUnprovenLowerRange(snapshot: ChatPageSnapshot): Boolean {\n        val rows = collectionRows(snapshot)\n        val knownTop = rows?.firstOrNull() == 0 || (rows == null &&\n            snapshot.chatListCanScrollForward == true &&\n            (atTop || snapshot.chatListCanScrollBackward == false))\n        return knownTop && collectionBoundaryEvidence(snapshot, toTop = false) != true\n    }\n\n    /** Same complete, visible row evidence for admission and stability. System badges\n     * are READ for this task only; clipped holders never supply positive boundary proof. */\n    private fun completeUnreadBoundaryRows(snapshot: ChatPageSnapshot): List<ChatListCandidateSnapshot> =\n",
    "        unreadBoundaryStabilityCount = 0\n    }\n\n    /** Same complete, visible row evidence for admission and stability. System badges\n     * are READ for this task only; clipped holders never supply positive boundary proof. */\n    private fun completeUnreadBoundaryRows(snapshot: ChatPageSnapshot): List<ChatListCandidateSnapshot> =\n"
  ],
  [
    "                snapshot = snapshot\n            )\n        }\n        // A restored/legacy empty scan may carry a finalized flag without lower-list proof.\n        // Reuse same-round positioning only when no live unread work would be displaced.\n        if (!viewportPositionInvalidated && !wasWaitingForUnread && !hadPendingScrollBaseline &&\n            phase == SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP && lockedUnreadSetFinalized &&\n            !normalInboxHadUnread && !hasPendingRoundWork() && !unreadEvidence(snapshot).hasUnread &&\n            emptyTopScanEvidence != EmptyTopScanEvidence.VERIFIED && topHasUnprovenLowerRange(snapshot)\n        ) {\n            beginScanContinuityRecovery()\n            emptyTopScanEvidence = EmptyTopScanEvidence.SEARCHING_LOWER\n        }\n        // Do not supersede an existing viewport recovery decision. Reuse the independent\n        // boundary verifier only within the current valid traversal.\n        val scrollDecision = if (allowCollectionTopConfirmation && !viewportPositionInvalidated &&\n",
    "                snapshot = snapshot\n            )\n        }\n        // Do not supersede an existing viewport recovery decision. Reuse the independent\n        // boundary verifier only within the current valid traversal.\n        val scrollDecision = if (allowCollectionTopConfirmation && !viewportPositionInvalidated &&\n"
  ],
  [
    "                (it.unreadStatus == ChatUnreadStatus.UNREAD || it.statusNewNodePresent ||\n                    it.unreadNodeEvidence.isNotEmpty())\n        }\n        val physicalEndVerified = collectionBoundaryEvidence(snapshot, toTop = false) == true\n        val topHasUnverifiedTail = topHasUnprovenLowerRange(snapshot)\n        if (topHasUnverifiedTail && !normalInboxHadUnread) {\n            emptyTopScanEvidence = EmptyTopScanEvidence.SEARCHING_LOWER\n        }\n        val lowerSearchRequired = topHasUnverifiedTail ||\n            (emptyTopScanEvidence == EmptyTopScanEvidence.SEARCHING_LOWER &&\n                !normalInboxHadUnread && !physicalEndVerified)\n        val cleanReadViewport = hasReadAnchor && !lowerSearchRequired && !snapshot.chatListExtractionTruncated &&\n            snapshot.chatListInvalidRowBoundsCount == 0 && !unresolvedUnclassifiedBadge &&\n            completeRows.all {\n                ChatSessionManagementPolicy.privateBoundaryReadStatus(it) == ChatUnreadStatus.READ\n",
    "                (it.unreadStatus == ChatUnreadStatus.UNREAD || it.statusNewNodePresent ||\n                    it.unreadNodeEvidence.isNotEmpty())\n        }\n        val cleanReadViewport = hasReadAnchor && !snapshot.chatListExtractionTruncated &&\n            snapshot.chatListInvalidRowBoundsCount == 0 && !unresolvedUnclassifiedBadge &&\n            completeRows.all {\n                ChatSessionManagementPolicy.privateBoundaryReadStatus(it) == ChatUnreadStatus.READ\n"
  ],
  [
    "            phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP\n            lockedUnreadSetFinalized = true\n        }\n        // A repaired READ origin is not necessarily a physical end. In the empty case,\n        // do not let a later top observation turn it into proof of the unseen tail.\n        emptyTopScanEvidence = if (physicalEndVerified) EmptyTopScanEvidence.VERIFIED\n            else EmptyTopScanEvidence.UNVERIFIED\n        resetUnreadBoundaryObservation()\n        // A no-work handoff is possible only at the independently verified top.\n        // A READ suffix in the middle is a scan origin, never exhaustion.\n        if (atTop && collectionBoundaryEvidence(snapshot, toTop = true) != false &&\n            lockedUnreadSessionKeys.isEmpty() && !normalInboxHadUnread &&\n            !hasPendingRoundWork() && snapshot.chatListCandidates.none { canRecoverInterruptedRow(snapshot, it) }\n        ) return PrivateMessagesUnreadAdmissionDecision.NO_UNREAD\n        return PrivateMessagesUnreadAdmissionDecision.UNREAD_BOUNDARY_CONFIRMED\n",
    "            phase = SessionListTraversalPhase.SCANNING_BOTTOM_TO_TOP\n            lockedUnreadSetFinalized = true\n        }\n        resetUnreadBoundaryObservation()\n        // A no-work handoff is possible only at the independently verified top.\n        // A READ suffix in the middle is a scan origin, never exhaustion.\n        if (atTop && lockedUnreadSessionKeys.isEmpty() && !normalInboxHadUnread &&\n            !hasPendingRoundWork() && snapshot.chatListCandidates.none { canRecoverInterruptedRow(snapshot, it) }\n        ) return PrivateMessagesUnreadAdmissionDecision.NO_UNREAD\n        return PrivateMessagesUnreadAdmissionDecision.UNREAD_BOUNDARY_CONFIRMED\n"
  ],
  [
    "        lockedUnreadSetFinalized = false\n        incompleteUnreadRelocationActive = false\n        scanContinuityRecoveryPending = false\n        emptyTopScanEvidence = EmptyTopScanEvidence.UNVERIFIED\n        resetUnreadBoundaryObservation()\n        normalInboxHadUnread = false\n        normalInboxUnreadStateUnknown = false\n",
    "        lockedUnreadSetFinalized = false\n        incompleteUnreadRelocationActive = false\n        scanContinuityRecoveryPending = false\n        resetUnreadBoundaryObservation()\n        normalInboxHadUnread = false\n        normalInboxUnreadStateUnknown = false\n"
  ],
  [
    "        lockedUnreadSetFinalized = false\n        incompleteUnreadRelocationActive = false\n        scanContinuityRecoveryPending = false\n        emptyTopScanEvidence = EmptyTopScanEvidence.UNVERIFIED\n        resetUnreadBoundaryObservation()\n        attemptedSessionKeys.clear()\n        initialInboxPositionCheckCompleted = true\n",
    "        lockedUnreadSetFinalized = false\n        incompleteUnreadRelocationActive = false\n        scanContinuityRecoveryPending = false\n        resetUnreadBoundaryObservation()\n        attemptedSessionKeys.clear()\n        initialInboxPositionCheckCompleted = true\n"
  ]
]

def restore_l10_private_owner(executor):
    for current, previous in L10_EXECUTOR_INVERSE:
        if executor.count(current) != 1:
            raise AssertionError("L10-A exact unread boundary hunk changed")
        executor = executor.replace(current, previous, 1)
    if git_blob(executor.encode("utf-8")) != L10_EXECUTOR_PREVIOUS:
        raise AssertionError("L10-A prior private traversal owner did not reconstruct")
    return executor

def restore_r08b_private_owner(executor, policy=None):
    executor = restore_l10_private_owner(executor)
    if policy is None:
        policy = (ROOT / POLICY).read_text(encoding="utf-8")
    anchor = POLICY_ANCHOR + POLICY_BLOCK
    if policy.count(anchor) != 1:
        raise AssertionError("R08-C policy migration anchor changed")
    restored_policy = policy.replace(anchor, POLICY_ANCHOR, 1)
    if git_blob(restored_policy.encode("utf-8")) != POLICY_PREVIOUS:
        raise AssertionError("R08-C prior policy did not reconstruct")
    for current, prior, count in EXECUTOR_INVERSE:
        if executor.count(current) != count:
            raise AssertionError("R08-C executor inverse anchor changed: " + current[:100])
        executor = executor.replace(current, prior)
    if git_blob(executor.encode("utf-8")) != EXECUTOR_PREVIOUS:
        raise AssertionError("R08-C prior traversal owner did not reconstruct")
    return executor

class PpR08PrivateViewportPolicyMigrationTest(unittest.TestCase):
    def setUp(self):
        self.executor = (ROOT / EXECUTOR).read_text(encoding="utf-8")
        self.policy = (ROOT / POLICY).read_text(encoding="utf-8")

    def historical_exact_inverse_and_pure_policy_delegation(self):
        self.assertEqual(EXECUTOR_PREVIOUS,
            git_blob(restore_r08b_private_owner(self.executor, self.policy).encode("utf-8")))
        for name in ("visibleSessionKeys", "collectionPositionFromKey",
                     "orderedIdentityKeys", "scrollPositionKeys", "boundaryConfirmationKeys"):
            self.assertEqual(1, self.executor.count("ChatSessionManagementPolicy." + name + "("))
            self.assertEqual(1, self.policy.count("fun " + name + "("))
        self.assertEqual(1, self.policy.count('const val COLLECTION_POSITION_PREFIX = "collection-position:"'))
        self.assertNotIn("const val COLLECTION_POSITION_PREFIX", self.executor)
        for token in ("var ", "ScheduledTask", "TaskLease", "GestureApi", "Repository", "import android."):
            self.assertNotIn(token, POLICY_BLOCK)
        for token in ("if (scanContinuityRecoveryPending || keys.isEmpty() || snapshot.chatListExtractionTruncated) return",
                      "lastStableSessionListVisibleKeys = keys",
                      "lastObservedViewportPosition = window to collectionRows(snapshot)",
                      "fun resumeAfterReturnedInbox()", "fun renewExhaustedPrivateSelection()"):
            self.assertIn(token, self.executor)

    def historical_l10_exact_inverse_and_empty_top_evidence_mutations(self):
        self.assertEqual(L10_EXECUTOR_CURRENT, git_blob(self.executor.encode("utf-8")))
        self.assertEqual(L10_EXECUTOR_PREVIOUS,
            git_blob(restore_l10_private_owner(self.executor).encode("utf-8")))
        for old, new in (
            ("!lowerSearchRequired && ", ""),
            ("emptyTopScanEvidence != EmptyTopScanEvidence.VERIFIED && ", ""),
            ("emptyTopScanEvidence = EmptyTopScanEvidence.SEARCHING_LOWER", "Unit"),
        ):
            self.assertIn(old, self.executor)
            with self.subTest(old=old), self.assertRaises(AssertionError):
                restore_l10_private_owner(self.executor.replace(old, new, 1))

    def historical_mutations_reject_downgraded_viewport_evidence_and_state_loss(self):
        for old, new in (
            ("ChatSessionManagementPolicy.isCompleteBoundaryEvidence(it, snapshot.chatListViewport)", "true"),
            ("if (first < 0 || last < first) return null", "Unit"),
            ("if (legacy.isEmpty()) return legacy", "Unit"),
            ("validatedCollectionRows(snapshot)?.let { rows ->", "listOf(0).let { rows ->"),
        ):
            self.assertIn(old, self.policy)
            with self.subTest(old=old), self.assertRaises(AssertionError):
                restore_r08b_private_owner(self.executor, self.policy.replace(old, new, 1))
        for old, new in (
            ("ChatSessionManagementPolicy.scrollPositionKeys(snapshot)", "visibleSessionKeys(snapshot)"),
            ("lastStableSessionListVisibleKeys = keys", "Unit"),
            ("clearRecoveryViewportEvidence()", "Unit"),
        ):
            self.assertIn(old, self.executor)
            with self.subTest(old=old), self.assertRaises(AssertionError):
                restore_r08b_private_owner(self.executor.replace(old, new, 1), self.policy)
