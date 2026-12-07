"""A05: task lifecycle, checkpoint verification and exception recovery.

Migrated active tests from the frozen PP-DEV baseline.
Original tests remain active until the verified cutover.
"""
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from tools.architecture import verify_boundaries as guard  # noqa: E402

ROOT = Path(__file__).resolve().parents[2]

RUNTIME = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
READ_OWNER = "business/src/main/kotlin/com/freedom/features/aireply/shared/read/ChatMessageReadCoordinator.kt"

REQUIRED = {
  "business/src/main/kotlin/com/freedom/features/conversation/domain/contact/ContactHistoryResolver.kt": [
    "data class Context(",
    "val visitToken: String,",
    "val runGeneration: Long,",
    "val taskId: String,",
    "val windowSessionKey: String?",
    "private data class PreparedHistory(",
    "prepared.contactId == verifiedIdentity.contactId",
    "prepared.history.contactId == verifiedIdentity.contactId",
    "prepared.context == context",
    "context.isComplete()",
    "clear()\n                    addLog(\"AI 草稿历史读取：预加载联系人或 visit/run/task/window 已变化；丢弃旧历史并重新查询\")",
    "loadHistory(verifiedIdentity, chatTitle)"
  ],
  "business/src/main/kotlin/com/freedom/features/recovery/RecoveryScheduler.kt": [
    "current !== schedule || current.callbackToken != token",
    "current.callbackToken++",
    "it.checkpointId == identity.checkpointId",
    "current.matchesTransaction(identity)"
  ],
  "business/src/main/kotlin/com/freedom/features/recovery/UnifiedRecoveryTransactionManager.kt": [
    "identity.runGeneration != generation",
    "identity.observationGeneration < old.observationGeneration",
    "old.checkpointId == identity.checkpointId"
  ],
  "business/src/main/kotlin/com/freedom/features/recovery/RecoveryCheckpointVerificationCoordinator.kt": [
    "evidence.observationGeneration <= lastObservationGeneration",
    "evidence.runGeneration == checkpoint.runGeneration",
    "evidence.targetIdentityFingerprint == checkpoint.targetIdentityFingerprint",
    "RecoveryCheckpointVerificationResult.ResumeReady(activeCheckpoint.executionPhase)",
    "scheduler.completeRecovery(identity)"
  ],
  "business/src/main/kotlin/com/freedom/features/aireply/shared/read/ChatMessageReadCoordinator.kt": [
    "expectedGeneration != requestGeneration || !requestInFlight",
    "requestGeneration += 1L",
    "messagePort.invalidateOcrRecognitionReuse()",
    "isResultCurrent(requestedSnapshot, batch, activeSnapshot)"
  ],
  "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt": [
    "ocrVisit != messageReadCoordinator.draftVisitToken",
    "ocrRun != currentRunGeneration()",
    "!isMessageReadResultCurrent(ocrSnapshot, ocrBatch, fresh)",
    "ocrGreetingEvidence.rejectFresh(fresh)",
    "taskCoordinator.withCurrentLease(lease, invokeDraft)",
    "messageReadCoordinator.renewVisit()",
    "invalidateMessageReadTransaction()",
    "(isConversationDraftPending() || isSendConfirmationPending()) &&\n                !isSendControlRecoveryPending()",
    "收到招呼恢复[OLD_CHAT_DRAFT_RETIRED]"
  ],
  "business/src/main/kotlin/com/freedom/features/aireply/shared/reply/AiReplyDraftCoordinator.kt": [
    "!isCurrentGeneration(requestGeneration) || !isAiReplyActive()",
    "taskLease = captureTaskLease()",
    "AI_REPLY_STATE_CHANGED_BEFORE_INPUT",
    "schedulePendingSendControlRetry()",
    "SEND_CONTROL_NOT_READY",
    "SEND_PRECHECKPOINT_NOT_DURABLE",
    "ReplyTaskStatus.SENT_UNCONFIRMED"
  ],
  "business/src/main/kotlin/com/freedom/features/accountbrowse/DynamicPageRecovery.kt": [
    "checkpoint.runGeneration != currentRunGeneration()",
    "plan.runGeneration == currentRunGeneration()",
    "checkpointDispatcher.reset()",
    "requireNotNull(checkpointVerifier).completeResume()"
  ],
  "business/src/main/kotlin/com/freedom/features/aireply/PrivateMessagesTraversalTaskExecutor.kt": [
    "resumeSessionKey = checkpoint.resumeSessionKey",
    "checkpointNextCursorKey = checkpoint.nextCursorKey",
    "checkpointTraversalDirection = checkpoint.traversalDirection",
    "var checkpointRunGeneration: Long = 0L\n        private set",
    "var checkpointLastSuccessfulTaskId: String? = null\n        private set",
    "var checkpointNextCursorKey: String? = null\n        private set",
    "var checkpointTraversalDirection: String = \"BOTTOM_TO_TOP\"\n        private set"
  ],
  "business/src/main/kotlin/com/freedom/features/aireply/privatemessages/recovery/MessageListCheckpointVerification.kt": [
    "observationGeneration <= lastObservationGeneration",
    "runGeneration = currentRunGeneration()",
    "schedule?.suspendForServiceDisconnect()"
  ],
  "business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/recovery/ReceivedGreetingsCheckpointVerification.kt": [
    "observationGeneration <= lastObservationGeneration",
    "runGeneration = currentRunGeneration()",
    "schedule?.suspendForServiceDisconnect()"
  ]
}

def violations(sources):
    return [path + ": " + token for path, tokens in REQUIRED.items()
            for token in tokens if token not in sources.get(path, "")]


class RecoveredDetailSearchTest(unittest.TestCase):
    def test_recovery_search_precedes_identity_and_is_not_business_admission(self):
        runtime = (ROOT / RUNTIME).read_text(encoding="utf-8")
        reader = (ROOT / READ_OWNER).read_text(encoding="utf-8")
        observed = runtime[runtime.index("    private fun handleObservedPrivateDetail("):
                           runtime.index("    private fun claimTaskOwnership(")]
        self.assertLess(observed.index("trySearchUnreadPrivateDetail(null, snapshot)"),
                        observed.index("observeContactIdentityCapture(target)"))
        self.assertIn("if (isPrivateDetailSearchInFlight()) return true", observed)
        message_handler = runtime[runtime.index("    private fun handleMessageReadBatch("):
                                  runtime.index("    private fun logTemporaryOcrResults(")]
        self.assertIn("isSelectedUnreadSearchVisit(snapshot) && trySearchUnreadPrivateDetail(batch, snapshot)",
                      message_handler)
        self.assertLess(message_handler.index("isSelectedUnreadSearchVisit(snapshot)"),
                        message_handler.index("val privateDetail ="))
        self.assertIn("candidate.unreadStatus == ChatUnreadStatus.UNREAD", runtime)
        self.assertIn("expected.sourceWindowKey == sourceKey", runtime)
        search = runtime[runtime.index("    private fun trySearchUnreadPrivateDetail("):
                         runtime.index("    private fun handleMessageReadBatch(")]
        for token in ("messageListCheckpointVerifier.recoveryReasonAfterObservedDetail == null",
                      "traversal.recoveringUnfinishedSession", "entry?.replyRequestKey != null",
                      "it.conversationKey == conversation && it.replyRequestKey != null",
                      "unreadableVisualReturnIdle()", "hasPendingIdentityReturnReinspectionRequest()",
                      "hasPendingObservedPrivateChatIdentityCapture(target)",
                      "hasObservedPrivateChatIdentityReturn(target)",
                      "observedPrivateSourceMatches(snapshot, binding)", "binding.chatWindowKey != searchWindowKey",
                      "target.sourceWindow() == snapshot.messageListTarget?.window",
                      "privateDetailSearchReady(active)",
                      "matchesMessageReadSearchWindowEvidence", "::isPrivateDetailSearchResultCurrent",
                      "PrivateDetailMessageSearchPolicy.hasNoVisibleMessage(initial)",
                      "gesturePolicy.execute(request, object : GestureExecutionListener", "privateDetailSearchAttemptVisit == visit"):
            self.assertIn(token, search)
        search_ready_start = runtime.index("    private fun privateDetailSearchReady(")
        search_ready_end = runtime.index("    /** Search-only admission for the selected unread row", search_ready_start)
        search_ready = runtime[search_ready_start:search_ready_end]
        self.assertNotIn("AndroidRecoveryExecutionGate.assess", search_ready)
        self.assertNotIn("collectChatWindowEvidence(snapshot)", search_ready)
        self.assertNotIn("isVerifiedRecoveredPrivateDetail(snapshot)", search_ready)
        self.assertIn("snapshot.nodeTreeProbeWalkIncomplete", search_ready)
        self.assertIn("matchesBoundSelectedPrivateSource(snapshot)", search_ready)
        self.assertIn("inspection.inputFieldTarget == null && matchesBoundSelectedPrivateSource(inspection)", runtime)
        selected_source = search_ready.split("private fun matchesBoundSelectedPrivateSource(", 1)[1]
        for token in ("hasBoundPrivateDetailRecoverySession()", "currentSessionHeaderMatchMode(snapshot) != null",
                      "currentSessionWindowKey == searchWindowKey", "binding.chatWindowKey == searchWindowKey"):
            self.assertIn(token, selected_source)
        local_source = runtime.split("    private fun observedPrivateSourceMatches(", 1)[1].split(
            "    private fun observedPrivateBindingMatches(", 1)[0]
        for token in ("observedTaskLeaseCurrent(binding)", "target.runGeneration == currentRunGeneration()",
                      "ownsTask(PRIVATE_MESSAGES_TASK_ID)", "original.packageName == current.packageName",
                      "original.windowId == current.windowId", "snapshot.conversationIdentityKey() == target.snapshot.conversationIdentityKey()",
                      "searchChatWindowEvidence(snapshot)", "!snapshot.nodeTreeProbeWalkIncomplete"):
            self.assertIn(token, local_source)
        self.assertNotIn("AndroidRecoveryExecutionGate.assess", observed)
        self.assertIn("binding.chatWindowKey != windowKey && !returned", observed)
        self.assertIn("binding.chatSurfaceKey.isEmpty() && surfaceKey.isNotEmpty()", observed)
        startup = runtime.split("    private fun handlePrivateStartupDetailOwnership(", 1)[1].split(
            "    private fun prepareUnboundPrivateDetailRecovery(", 1)[0]
        self.assertIn("if (pendingListRecovery && verified) AndroidRecoveryExecutionGate.assess(", startup)
        self.assertIn("pendingListRecovery && (!AndroidRecoveryExecutionGate.assess(", startup)
        self.assertIn("(!pendingListRecovery && !ownsTask(PRIVATE_MESSAGES_TASK_ID))", startup)
        self.assertIn("completeUnboundPrivateDetailRecovery(observation.observationGeneration)", startup)
        self.assertNotIn("snapshot.editableInputCount > 0", startup)
        adapter = (ROOT / "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt").read_text(encoding="utf-8")
        gesture_readiness = (ROOT / "app/src/main/java/com/freedom/adapters/social/momo/MomoGesturePageReadinessInspector.kt").read_text(encoding="utf-8")
        self.assertIn("privateSearchCommandOwner(commandId, window)", adapter)
        viewport = adapter.split("override fun resolveChatDetailSearchSwipeViewport(", 1)[1].split(
            "override fun resolveSessionListSwipeViewport(", 1)[0]
        self.assertIn("snapshot.inputFieldTarget?.window?.let { it != expectedWindow } == true", viewport)
        self.assertIn("snapshot.nodeTreeProbeWalkIncomplete", viewport)
        self.assertIn("sameMomoWindowGeneration(window, expectedWindow)", viewport)
        self.assertIn("extractChatPeerName(inspection.chatTitleText) != expectedPeer", viewport)
        self.assertNotIn("snapshot.inputFieldTarget?.window != expectedWindow", viewport)
        self.assertNotIn("isPrivateDetailSearchCommand(commandId)", adapter)
        self.assertNotIn("privateDetailSearchCommandConfirmed", gesture_readiness)
        self.assertIn("activeSessionGestureRequestId != commandId", runtime)
        self.assertIn("privateDetailSearchAttemptVisit != messageReadCoordinator.draftVisitToken", runtime)
        self.assertIn("fresh.messageListTarget?.window == window && privateDetailSearchReady(fresh, commandId)", runtime)
        self.assertIn("confirmsPrivateDetailSearchCommand(commandId, sourceWindow)", search)
        self.assertIn(".withConfirmedBoundChild(boundChildOwnerConfirmed &&", gesture_readiness)
        self.assertIn("inspection.pageType == MomoChatPageType.CHAT_DETAIL_CANDIDATE", gesture_readiness)
        self.assertIn("!AndroidRecoveryExecutionGate.assess(fresh, targetPackage()", runtime)
        for forbidden in ("onDraftConversationObserved", "prepareDraftHistory(", "onSendTransaction(", "dispatchGesture("):
            self.assertNotIn(forbidden, search)
        probe = reader[reader.index("    fun readFreshStructureForSearch("):reader.index("    fun requestOcr(")]
        self.assertIn("!validateSearchResult(snapshot, batch, active)", probe)
        self.assertIn("!isReadRequestAllowed() || requestInFlight", probe)
        self.assertIn("generation != requestGeneration", probe)
        self.assertNotIn("onValidatedResult(", probe)
        self.assertNotIn("requestOcr(", probe)
        ordinary = runtime[runtime.index("    private fun isMessageReadResultCurrent("):
                           runtime.index("    private fun sendConfirmationReadDeferredReason(")]
        self.assertIn("observedPrivateDetailVerified(snapshot) && observedPrivateDetailVerified(active)", ordinary)
        self.assertIn("(windowSessionKey(snapshot) == null || windowSessionKey(active) == null)", ordinary)

class RecoveryAdmissionTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.sources = {path: (ROOT / path).read_text(encoding="utf-8") for path in REQUIRED}

    def test_recovery_checkpoint_and_async_admission_edges(self):
        self.assertEqual([], violations(self.sources))

    def test_missing_recovery_or_callback_gate_is_detected(self):
        for path, tokens in REQUIRED.items():
            for token in tokens:
                changed = dict(self.sources)
                changed[path] = changed[path].replace(token, "R09D_REMOVED_GATE")
                with self.subTest(path=path, token=token):
                    self.assertIn(path + ": " + token, violations(changed))

    def test_greeting_notification_interruption_preserves_unsubmitted_draft(self):
        source = self.sources["business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"]
        self.assertIn(
            "(isConversationDraftPending() || isSendConfirmationPending()) &&\n                !isSendControlRecoveryPending()",
            source,
        )
        self.assertIn("schedulePendingSendControlRetry()", self.sources.get(
            "business/src/main/kotlin/com/freedom/features/aireply/shared/reply/AiReplyDraftCoordinator.kt", ""
        ))

class LifecycleRecoveryVerifierTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        # Share only immutable checkout content, never a detector verdict.
        cls.recovery_code = dict(guard.kotlin_test_baseline())

    def test_automatic_recovery_hard_guards_accept_current_production_graph(self):
        self.assertEqual(
            guard.automatic_recovery_hard_boundary_violations(self.recovery_code), []
        )

    def test_paired_ai_task_boundary_accepts_current_production_graph(self):
        self.assertEqual(guard.paired_ai_task_boundary_violations(self.recovery_code), [])

    def test_paired_ai_task_boundary_rejects_completion_gates_and_missing_checkpoint(self):
        runtime = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        adapter = "app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsWorkflow.kt"
        for path, old, new in (
            (runtime, "val executor = privateMessagesTraversalTaskExecutor\n        if (!canPerformPrivateMessagesUiAction()",
             "val executor = privateMessagesTraversalTaskExecutor\n        if (!executor.atTop || !canPerformPrivateMessagesUiAction()"),
            (runtime, "repository?.save(executor.checkpoint())", "Unit"),
            (adapter, "persistSayHiTraversalCheckpoint()", "Unit"),
            (adapter, "current() && mayWrite() && idleSource() && freshListWindow() == sourceWindow", "true"),
            (adapter, "if (!current()) return@submitPageReturn", "Unit"),
            (adapter, "completionBackRetryGate.onSubmitted(SystemClock.uptimeMillis())", "Unit"),
            (adapter, "sayHiTraversalState.suspendTraversal(preserveTraversal)", "sayHiTraversalState.clear()"),
            (runtime, "RecoveryScheduler.readOnlyRetryDelayMs(retryAttempt)", "500L"),
            (runtime, "scheduleFullInspectionAfter(500L)\n            return\n        }\n        val interception =", "Unit\n            return\n        }\n        val interception ="),
        ):
            with self.subTest(path=path, old=old):
                code = dict(self.recovery_code)
                self.assertIn(old, code[path])
                code[path] = code[path].replace(old, new)
                self.assertTrue(guard.paired_ai_task_boundary_violations(code))

    def test_l07_guard_rejects_child_and_recovery_lifecycle_bypasses(self):
        runtime = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        traversal = "business/src/main/kotlin/com/freedom/features/aireply/PrivateMessagesTraversalTaskExecutor.kt"
        adapter = "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt"
        for path, old, new in (
            (runtime, "checkpoint.reconciliationRequired || checkpoint.revision != 0L || sendId == null",
             "false"),
            (runtime, "val fresh = privateFollowUpReturnedSnapshot(child) ?: run {",
             "val fresh = inspectFreshPageSnapshot() ?: run {"),
            (runtime, "if (!checkpointWritten) {", "if (false) {"),
            (runtime, "if (isPrivateFollowUpActive() || pendingPrivateFollowUpEnabled(verifiedPrivateLedgerContactKey())) {",
             "if (false) {"),
            (traversal, "if (scanContinuityRecoveryPending && !cleanReadViewport) {",
             "if (scanContinuityRecoveryPending) {"),
            (traversal, "unreadBoundaryStabilityCount < UNREAD_BOUNDARY_STABILITY_CONFIRMATIONS",
             "false"),
            ("app/src/main/java/com/freedom/adapters/social/momo/MomoPrivateFollowUpController.kt", "if (!persistPrivateFollowUpStep(child, previous)) {",
             "if (false) {"),
            ("app/src/main/java/com/freedom/adapters/social/momo/MomoPrivateFollowUpController.kt", "!isBoundAiReplyUiOperationOwned(child.target.taskLease)", "false"),
            ("app/src/main/java/com/freedom/adapters/social/momo/MomoPrivateFollowUpController.kt", "if (child.inFlight)", "if (false)"),
            (adapter, "privateFollowUpController.submitPrivateFollowUpStep(child, next)", "uncheckedSubmission(child, next)"),
            (adapter, "submitPrivateFollowUpStep = privateFollowUpController::submitPrivateFollowUpStep", "submitPrivateFollowUpStep = unchecked"),
            (adapter, "followUpCurrent = privateFollowUpController::followUpCurrent", "followUpCurrent = unchecked"),
            (adapter, "privateFollowUpController.submitPrivateFollowUpStep(child, PrivateFollowUpStage.WAIT_SEND_RESULT)", "uncheckedSubmission(child, PrivateFollowUpStage.WAIT_SEND_RESULT)"),
        ):
            with self.subTest(path=path, old=old):
                code = dict(self.recovery_code)
                self.assertIn(old, code[path])
                code[path] = code[path].replace(old, new)
                self.assertTrue(guard.paired_ai_task_boundary_violations(code))

    def test_l09_guard_rejects_position_lifecycle_and_search_gate_bypasses(self):
        momo = "app/src/main/java/com/freedom/adapters/social/momo/"
        adapter = momo + "MomoSocialAdapter.kt"
        workflow = momo + "receivedgreetings/MomoReceivedGreetingsWorkflow.kt"
        search = momo + "receivedgreetings/MomoReceivedGreetingsEntrySearchController.kt"
        memory = momo + "receivedgreetings/MomoReceivedGreetingsEntryPositionMemory.kt"
        runtime = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        policy = "business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ReceivedGreetingsEntryBoundaryPolicy.kt"
        for path, old, new in (
            (adapter, "taskPlatformHooks()?.observeChatPage(result)", "Unit"),
            (workflow, "receivedGreetingsEntryPositionMemory.observe(snapshot)", "receivedGreetingsEntryPositionMemory.position"),
            (adapter, "if (task == null) resetMomoNavigationEvidence() else task.resetRunState(reason)", "Unit"),
            (workflow, "override fun resetRunState(reason: String) = resetReceivedGreetingsRunState(reason)", "override fun resetRunState(reason: String) = Unit"),
            (workflow, "override fun beginReceivedGreetingsNavigationTask() {",
             "override fun beginReceivedGreetingsNavigationTask() {\n        receivedGreetingsEntryPositionMemory.endRun()"),
            (workflow, "receivedGreetingsEntrySearchController.start(entryPosition)", "receivedGreetingsEntrySearchController.start()"),
            (workflow, "readiness?.isReadyForWindow(expectedWindow, RunMode.AI_REPLY)", "true"),
            (workflow, "ReceivedGreetingsEntryBoundaryPolicy.greetingSearchBoundaryEvidence(", "unverifiedBoundary("),
            (workflow, "receivedGreetingsEntrySearchController.mayDispatch(", "uncheckedDispatch("),
            (workflow, "receivedGreetingsEntrySearchController.tryBeginGesture(", "uncheckedBegin("),
            (search, "retryAttempt > 0 && !retryAdmitted", "false"),
            (search, "holdForObservation(nowMs)", "Unit"),
            (search, "nowMs < retryNotBeforeMs", "false"),
            (search, "edgeConfirmation.observe(currentFingerprint, nowMs)", "true"),
            (policy, "if (canScroll == true) return false", "if (canScroll == true) return true"),
            (runtime, "privateMessagesTraversalTaskExecutor.resumeAfterReturnedInbox()", "privateMessagesTraversalTaskExecutor.reset()"),
        ):
            with self.subTest(path=path, old=old):
                code = dict(self.recovery_code)
                self.assertIn(old, code[path])
                code[path] = code[path].replace(old, new)
                self.assertTrue(guard.paired_ai_task_boundary_violations(code))

        for path, addition in (
            (workflow, "\nval duplicate = MomoReceivedGreetingsEntryPositionMemory()\n"),
            (memory, "\nval forbiddenScheduler: TaskScheduler? = null\n"),
        ):
            with self.subTest(path=path, addition=addition):
                code = dict(self.recovery_code)
                code[path] += addition
                self.assertTrue(guard.paired_ai_task_boundary_violations(code))

    def test_l10_ocr_recovery_guard_accepts_current_graph(self):
        self.assertEqual(guard.ocr_recovery_boundary_violations(self.recovery_code), [])

        # Preserve the PP-DEV equivalence contract without reintroducing the retired fixed deadline.
        plugin = "ocr-plugin/src/main/java/"
        code = dict(self.recovery_code)
        for path, old, equivalent in (
            (plugin + "com/paddle/ocr/engine/OcrInferenceDeadline.kt",
             "retired || terminationClaimed || nowMs() - startedAtMs < budgetMs",
             "terminationClaimed || retired || nowMs() - startedAtMs < budgetMs"),
            (plugin + "com/freedom/ocr/plugin/runtime/OcrEngineRecoveryGuard.kt",
             "finished || escalated", "escalated || finished"),
            (plugin + "com/freedom/ocr/plugin/runtime/OcrEngineRecoveryGuard.kt",
             "!finished && !escalated", "!escalated && !finished"),
        ):
            self.assertIn(old, code[path])
            code[path] = code[path].replace(old, equivalent)
        self.assertEqual(guard.ocr_recovery_boundary_violations(code), [])

    def test_l10_ocr_recovery_guard_rejects_unsafe_bypasses(self):
        plugin = "ocr-plugin/src/main/java/"
        host = "app/src/main/java/com/freedom/"
        business = "business/src/main/kotlin/com/freedom/features/aireply/"
        ort = plugin + "com/paddle/ocr/engine/ORTSessionManager.kt"
        service = plugin + "com/freedom/ocr/plugin/OcrPluginService.kt"
        holder = plugin + "com/freedom/ocr/plugin/runtime/OcrEngineHolder.kt"
        processor = host + "adapters/social/momo/shared/read/MomoChatMessageOcrProcessor.kt"
        manager = host + "ocr/OcrManager.kt"
        runtime = business + "AiReplyObservationRuntime.kt"
        greeting_flow = business + "receivedgreetings/ReceivedGreetingsTaskFlowController.kt"
        coordinator = business + "shared/read/ChatMessageReadCoordinator.kt"
        for path, old, new in (
            (ort, "options.setTerminate(true)", "Unit"),
            (ort, "scheduleElapsedDeadlineWatchdog(", "unsafeScheduler("),
            (plugin + "com/paddle/ocr/engine/OcrInferenceDeadline.kt", "terminationExited.await()", "Unit"),
            (plugin + "com/paddle/ocr/engine/OcrInferenceDeadline.kt", "if (nowMs() >= dueAtMs) onDue()", "onDue()"),
            (plugin + "com/paddle/ocr/engine/OcrInferenceDeadline.kt", "terminationClaimed = true", "terminationClaimed = false"),
            (plugin + "com/paddle/ocr/engine/OcrInferenceDeadline.kt", "timeoutKind ?: OcrInferenceTimeoutKind.NO_PROGRESS", "OcrInferenceTimeoutKind.TOTAL_BUDGET"),
            (service, "requestId, inferenceStartedAt, OcrEngineRecoveryGuard.Phase.INFERENCE", "requestId, inferenceStartedAt, OcrEngineRecoveryGuard.Phase.COLD_LOAD"),
            (service, "recovery.escalateReleaseFailure()", "Unit"),
            (service, "RECOVERY_WATCHDOG, SystemClock::elapsedRealtime, dueAt", "OTHER_WATCHDOG, SystemClock::elapsedRealtime, dueAt"),
            (ort, "session.run(mapOf(inputName to tensor), scope.options)", "session.run(mapOf(inputName to tensor))"),
            (ort, "deadline.complete()", "Unit"),
            (service, "android.os.Process.killProcess(android.os.Process.myPid())", "android.os.Process.killProcess(1)"),
            (service, "engineHolder.isolateAfterTimeout(acquisition)", "true"),
            (service, "if (!released) recovery.escalateReleaseFailure()", "Unit"),
            (service, "if (!safeExit) throw IllegalStateException(recoveryFailureSignal(recovery.failureReason()))", "Unit"),
            (service, "val acquisition = withColdLoadRecovery(requestId)", "val acquisition = run"),
            (service, "OcrEngineRecoveryGuard.Phase.COLD_LOAD", "OcrEngineRecoveryGuard.Phase.INFERENCE"),
            (service, "if (!safeExit) throw IllegalStateException(recoveryFailureSignal(recovery.failureReason()))", "Unit"),
            (manager, "ocrPluginFailureKindFromSignal(this)", "null"),
            (plugin + "com/freedom/ocr/plugin/runtime/OcrEngineRecoveryGuard.kt",
             "reason?.let(escalate)", "Unit"),
            (plugin + "com/freedom/ocr/plugin/runtime/OcrEngineRecoveryGuard.kt",
             "        escalate(reason)\n        return true", "        synchronized(lock) { escalate(reason) }\n        return true"),
            (plugin + "com/freedom/ocr/plugin/runtime/OcrEngineRecoveryGuard.kt",
             "if (!deadline.isHardExitDue()) return null", "if (true) return null"),
            (holder, "cachedEngine === acquisition.engine && engineCreateCount == acquisition.creationCount", "true"),
            (manager, "typed.failureKind.requiresFreshOcrObservation()", "false"),
            (processor, "timeoutRunnable = Runnable {", "timeoutRunnable = Runnable {\\n                    batchLease.close()"),
            (processor, "OcrRecoveryAction.REACQUIRE_FRESH_OBSERVATION", "OcrRecoveryAction.FAIL_CURRENT_INPUT"),
            (coordinator, "else if (onRejectedResult())", "else if (false)"),
            (runtime, "if (batch.status == MessageReadStatus.WINDOW_STALE) return false", "Unit"),
            (runtime, "if (hasProtectedSendInspection()) return", "Unit"),
            (runtime, "receivedGreetingsTaskActive && greetingReadEvidence.rejectFresh(fresh) == null &&", "receivedGreetingsTaskActive &&"),
            (runtime, "ownsTask(greetingReadEvidence.taskId)", "true"),
            (greeting_flow, "persistConfirmedSend(confirmed.confirmationId)", "true"),
            (greeting_flow, "completeDetailInspection(true, owner, source, result)", "true"),
            (greeting_flow, "pagePort?.persistReceivedGreetingConfirmedSend(confirmationId) == true", "true"),
            (greeting_flow, "rejectFresh = { fresh -> greetingBindingRejectReason(fresh, binding, admissionContext(context())) }", "rejectFresh = { _ -> null }"),
            (greeting_flow, "if (ownerCurrent(binding)) onResult(result)", "onResult(result)"),
            (greeting_flow, "if (!callbackReceived.compareAndSet(false, true)) return", "Unit"),
            (greeting_flow, "confirmedGreetingSend != null", "false"),
            (greeting_flow, "failure.taskLease != binding.taskLease", "false"),
            (greeting_flow, "!verifyPreSendModelFailure(failure, fresh)", "false"),
            (greeting_flow, "if (!failure.readyToDefer)", "if (failure.readyToDefer)"),
            (runtime, "countUpdate.status == ContactSendRecordStatus.PERSISTENCE_FAILED", "false"),
            (business + "PrivateMessagesTraversalTaskExecutor.kt",
             "checkpointNextCursorKey = currentSessionKey", "checkpointNextCursorKey = null"),
            (runtime, "if (!completePrivateBusinessObservation(", "if (completePrivateBusinessObservation("),
            (runtime, "traversal.markCurrentUnfinishedReturnPending", "traversal.unprotectedTerminal"),
            (runtime, "traversal.retireTerminalReturns", "traversal.unprotectedRetirement"),
            (business + "PrivateMessagesTraversalTaskExecutor.kt",
             "persist(before.copy(unfinishedSessions = before.unfinishedSessions.map {",
             "skipSave(before.copy(unfinishedSessions = before.unfinishedSessions.map {"),
            (business + "PrivateMessagesTraversalTaskExecutor.kt",
             "persist(before.copy(unfinishedSessions = before.unfinishedSessions.filterNot { it.sourceKey in keys },",
             "skipSave(before.copy(unfinishedSessions = before.unfinishedSessions.filterNot { it.sourceKey in keys },"),
            (runtime, "taskOwnership.markPrivateQuotaReturnReady(sendConfirmationId)",
             "taskOwnership.clearPrivateQuotaReceipt()"),
        ):
            with self.subTest(path=path, old=old):
                code = dict(self.recovery_code)
                self.assertIn(old, code[path])
                code[path] = code[path].replace(old, new)
                self.assertTrue(guard.ocr_recovery_boundary_violations(code))

        # Each completion gate must independently reject late success.
        signal = "if (!safeExit) throw IllegalStateException(recoveryFailureSignal(recovery.failureReason()))"
        for start, end in (
            ("fun recognizeBitmap(", "fun <T> withColdLoadRecovery("),
            ("fun <T> withColdLoadRecovery(", "fun armRecoveryWatchdog("),
        ):
            with self.subTest(phase=start):
                code = dict(self.recovery_code)
                source = code[service]
                a = source.index(start)
                b = source.index(end, a + len(start))
                body = source[a:b]
                self.assertIn(signal, body)
                code[service] = source[:a] + body.replace(signal, "Unit", 1) + source[b:]
                self.assertTrue(guard.ocr_recovery_boundary_violations(code))

        hard = plugin + "com/freedom/ocr/plugin/runtime/OcrEngineRecoveryGuard.kt"
        code = dict(self.recovery_code)
        source = code[hard]
        start = source.index("fun finish(")
        end = source.index("companion object", start)
        body = source[start:end]
        self.assertIn("reason = dueReasonLocked()", body)
        code[hard] = source[:start] + body.replace("reason = dueReasonLocked()", "reason = null", 1) + source[end:]
        self.assertIn(
            f"L10 fun finish() lost ordered gate reason = dueReasonLocked(): {hard}",
            guard.ocr_recovery_boundary_violations(code),
        )

    def test_automatic_recovery_hard_guards_reject_old_handoff_interfaces_and_files(self):
        runtime = "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt"
        for token in (
            "allowManualResume",
            "cancelManualTouchResume()",
            "scheduleManualTouchResume()",
            "manualRecoveryLock",
            "recoveryRetryExhausted",
        ):
            with self.subTest(symbol=token):
                code = dict(self.recovery_code)
                code[runtime] += "\nval reintroduced = " + token + "\n"
                self.assertTrue(any(
                    "Legacy manual recovery is forbidden" in issue
                    for issue in guard.automatic_recovery_hard_boundary_violations(code)
                ))

        code = dict(self.recovery_code)
        code["core/src/main/kotlin/com/freedom/core/runtime/TieredManualHandoffQuietPeriod.kt"] = (
            "class TieredManualHandoffQuietPeriod {}\n"
        )
        self.assertTrue(any(
            "Legacy manual recovery is forbidden" in issue
            for issue in guard.automatic_recovery_hard_boundary_violations(code)
        ))

        # A test fixture's history and human-readable diagnostics are not production logic.
        code = dict(self.recovery_code)
        code["core/src/test/kotlin/com/freedom/core/runtime/ManualHistoryTest.kt"] = (
            "val policy = TieredManualHandoffQuietPeriod()\n"
        )
        code[runtime] += guard.mask_kotlin_non_code(
            '\n// allowManualResume is historical\nval description = "scheduleManualTouchResume()"\n'
        )
        self.assertEqual(
            guard.automatic_recovery_hard_boundary_violations(code), []
        )

    def test_automatic_recovery_hard_guards_reject_regressed_backoff_and_terminal_retry(self):
        scheduler = "business/src/main/kotlin/com/freedom/features/recovery/RecoveryScheduler.kt"
        src = self.recovery_code[scheduler]
        mutations = (
            ("30_000L)", "60_000L)", "bounded non-terminal backoff"),
            ("current.callbackToken != token", "current.callbackToken == token",
             "stale callback token check"),
            ("fun stopByUser(", "fun stopAfterManualReview(", "explicit user stop"),
            ("scheduleNext(current, INITIAL_BACKOFF_STAGE)",
             "scheduleNext(current, LONG_WAIT_BACKOFF_STAGE)", "fast retry after touch"),
            ("TOUCH_ACTIVE_OBSERVATION_DELAY_MS = 30_000L",
             "TOUCH_ACTIVE_OBSERVATION_DELAY_MS = 60_000L",
             "touch observation must remain bounded"),
        )
        for old, new, expected in mutations:
            with self.subTest(regression=expected):
                self.assertIn(old, src)
                code = dict(self.recovery_code)
                code[scheduler] = src.replace(old, new, 1)
                self.assertTrue(any(
                    expected in issue
                    for issue in guard.automatic_recovery_hard_boundary_violations(code)
                ))

    def test_automatic_recovery_hard_guards_require_two_fresh_snapshots_and_completion(self):
        verifier = (
            "business/src/main/kotlin/com/freedom/features/recovery/"
            "RecoveryCheckpointVerificationCoordinator.kt"
        )
        src = self.recovery_code[verifier]
        mutations = (
            ("stableVerificationSamples < UnifiedRecoveryTransactionStateMachine.REQUIRED_STABLE_SAMPLES",
             "stableVerificationSamples < 1", "two stable snapshots"),
            ("evidence.observationGeneration <= lastObservationGeneration",
             "evidence.observationGeneration > lastObservationGeneration",
             "stale observation generation"),
            ("scheduler.completeRecovery(", "scheduler.stopByUser(",
             "verified scheduler completion"),
        )
        for old, new, expected in mutations:
            with self.subTest(regression=expected):
                self.assertIn(old, src)
                code = dict(self.recovery_code)
                code[verifier] = src.replace(old, new, 1)
                self.assertTrue(any(
                    expected in issue
                    for issue in guard.automatic_recovery_hard_boundary_violations(code)
                ))

    def test_automatic_recovery_hard_guards_require_all_three_checkpoint_routes(self):
        browse = "business/src/main/kotlin/com/freedom/features/accountbrowse/DynamicPageRecovery.kt"
        message = "business/src/main/kotlin/com/freedom/features/aireply/privatemessages/recovery/MessageListCheckpointVerification.kt"
        greetings = "business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/recovery/ReceivedGreetingsCheckpointVerification.kt"
        ai = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        regressions = (
            (browse, "RecoveryCheckpointVerificationCoordinator(", "LocalVerifier(",
             "shared browse verifier"),
            (message, "PrivateMessagesRecoveryCheckpointAdapter()", "LocalCheckpointParser()",
             "message checkpoint adapter"),
            (message, "requireNotNull(verifier).observe(", "requireNotNull(verifier).skipObserve(",
             "fresh message evidence"),
            (greetings, "RecoveryCheckpointVerificationCoordinator(", "LocalVerifier(",
             "shared greetings verifier"),
            (greetings, "active.completeResume(", "active.forceResume(",
             "greetings resume completion"),
            (ai, "receivedGreetingsTaskFlow?.synchronizeRecoveryConfirmation(",
             "receivedGreetingsTaskFlow?.trustLastSnapshot(",
             "greetings adapter confirmation"),
        )
        for path, old, new, expected in regressions:
            with self.subTest(path=path, regression=expected):
                self.assertIn(old, self.recovery_code[path])
                code = dict(self.recovery_code)
                code[path] = code[path].replace(old, new, 1)
                self.assertTrue(any(
                    expected in issue
                    for issue in guard.automatic_recovery_hard_boundary_violations(code)
                ))

        code = dict(self.recovery_code)
        del code[greetings]
        self.assertTrue(any(
            "Shared checkpoint route source is missing" in issue and greetings in issue
            for issue in guard.automatic_recovery_hard_boundary_violations(code)
        ))

    def test_automatic_recovery_hard_guards_require_checkpoint_repositories_and_identity(self):
        composition = "app/src/main/java/com/freedom/app/AppCompositionRoot.kt"
        scheduler = "business/src/main/kotlin/com/freedom/features/recovery/RecoveryScheduler.kt"
        verifier = (
            "business/src/main/kotlin/com/freedom/features/recovery/"
            "RecoveryCheckpointVerificationCoordinator.kt"
        )
        regressions = (
            (composition,
             "pagePort = receivedGreetingsWorkflow,\n                checkpointRepository = root.sayHiTraversalCheckpointRepository",
             "pagePort = receivedGreetingsWorkflow,\n                checkpointRepository = null",
             "greetings checkpoint repository injection (runtime)"),
            (composition,
             "platform = momoSocialAdapter,\n            checkpointRepository = root.sayHiTraversalCheckpointRepository",
             "platform = momoSocialAdapter,\n            checkpointRepository = null",
             "greetings checkpoint repository injection (platform)"),
            (scheduler, "identity.runGeneration == other.runGeneration",
             "identity.runGeneration != other.runGeneration", "run generation identity"),
            (scheduler, "identity.checkpointId == other.checkpointId",
             "identity.checkpointId != other.checkpointId", "checkpoint identity"),
            (verifier, "evidence.pageFingerprint == checkpoint.pageFingerprint",
             "evidence.pageFingerprint != checkpoint.pageFingerprint",
             "page fingerprint evidence"),
            (verifier, "evidence.runGeneration == checkpoint.runGeneration",
             "evidence.runGeneration != checkpoint.runGeneration",
             "run generation evidence"),
        )
        for path, old, new, expected in regressions:
            with self.subTest(path=path, regression=expected):
                self.assertIn(old, self.recovery_code[path])
                code = dict(self.recovery_code)
                code[path] = code[path].replace(old, new, 1)
                self.assertTrue(any(
                    expected in issue
                    for issue in guard.automatic_recovery_hard_boundary_violations(code)
                ))

    def test_automatic_recovery_hard_guards_require_both_ai_resume_proofs(self):
        ai = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        src = self.recovery_code[ai]
        self.assertEqual(src.count("recoveryContext.acknowledgeVerifiedCheckpoint("), 2)
        code = dict(self.recovery_code)
        code[ai] = src.replace(
            "recoveryContext.acknowledgeVerifiedCheckpoint(",
            "recoveryContext.acceptUncheckedCheckpoint(", 1
        )
        self.assertTrue(any(
            "must both acknowledge shared proof" in issue
            for issue in guard.automatic_recovery_hard_boundary_violations(code)
        ))

    def test_final_boundaries_reject_platform_and_terminal_unknown_bypasses(self):
        code = {
            "business/src/main/kotlin/com/freedom/features/bad/BadFeature.kt":
                "val node: AccessibilityNodeInfo? = null\n",
            "app/src/main/java/com/freedom/adapters/bad/BadAdapter.kt":
                "val machine = AccountBrowseStateMachine()\n",
            "business/src/main/kotlin/com/freedom/features/aireply/ai/ReplyTaskRepository.kt":
                "ReplyTaskStatus.UNKNOWN to setOf(ReplyTaskStatus.FAILED_FINAL)\n",
        }
        violations = guard.final_architecture_boundary_violations(code)
        self.assertTrue(any("Feature directly accesses" in item for item in violations))
        self.assertTrue(any("Adapter instantiates" in item for item in violations))
        self.assertTrue(any("UNKNOWN may transition" in item for item in violations))

    def test_final_boundaries_reject_retryable_permanent_cache_write(self):
        code = {
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt":
                "failedInboxIdentityCaptureKeys += FAILED_RETRYABLE\n",
        }
        violations = guard.final_architecture_boundary_violations(code)
        self.assertTrue(any("RETRYABLE result" in item for item in violations))

    def test_p3_shared_task_lifecycle_accepts_current_production_graph(self):
        self.assertEqual(guard.unified_task_lifecycle_violations(self.recovery_code), [])

    def test_p3_rejects_missing_generation_to_task_slot_revoke(self):
        changed = dict(self.recovery_code)
        session = "app/src/main/java/com/freedom/application/runtime/RunSessionCoordinator.kt"
        changed[session] = changed[session].replace(
            "taskCoordinator?.advanceRunGeneration(newGeneration)",
            "Unit"
        )
        self.assertTrue(any("P3 task lifecycle unified wiring missing" in item
                            for item in guard.unified_task_lifecycle_violations(changed)))

    def test_p3_rejects_unshared_root_task_coordinator(self):
        changed = dict(self.recovery_code)
        root = "app/src/main/java/com/freedom/app/AppCompositionRoot.kt"
        changed[root] = changed[root].replace(
            "taskCoordinator = root.taskCoordinator",
            "taskCoordinator = null",
            1
        )
        self.assertTrue(any("all five production consumers" in item
                            for item in guard.unified_task_lifecycle_violations(changed)))

    def test_p3_rejects_stale_active_task_visibility_and_extra_execution_owner(self):
        changed = dict(self.recovery_code)
        task = "core/src/main/kotlin/com/freedom/core/runtime/TaskCoordinator.kt"
        changed[task] = changed[task].replace(
            "fun activeTaskId(): String? = currentLease()?.taskId",
            "fun activeTaskId(): String? = activeLease?.taskId"
        )
        self.assertTrue(any("P3 task lifecycle unified wiring missing" in item
                            for item in guard.unified_task_lifecycle_violations(changed)))

        changed = dict(self.recovery_code)
        changed["business/src/main/kotlin/com/freedom/features/bad/OtherOwner.kt"] = (
            "val independent = TaskExecutionController(coordinator, generation)\n"
        )
        self.assertTrue(any("construction drift" in item
                            for item in guard.unified_task_lifecycle_violations(changed)))

    def test_p3_rejects_business_owned_generation_advance(self):
        changed = dict(self.recovery_code)
        extra = "business/src/main/kotlin/com/freedom/features/bad/OtherOwner.kt"
        changed[extra] = "fun bypass() = coordinator.advanceRunGeneration(42L)\n"
        self.assertTrue(any("generation must advance only" in item
                            for item in guard.unified_task_lifecycle_violations(changed)))

    def test_p5_recovery_adapter_registry_accepts_all_existing_business_routes(self):
        self.assertEqual(
            guard.unified_recovery_adapter_registration_violations(self.recovery_code), []
        )

    def test_p5_rejects_business_raw_route_registration_or_local_fallback(self):
        ai = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        changed = dict(self.recovery_code)
        changed[ai] = changed[ai].replace(
            "registerRecoveryAdapter(messageListRecoveryRoute)",
            "registerFingerprintRoute(messageListRecoveryRoute.asRoute())"
        )
        self.assertTrue(any("P5" in issue
                            for issue in guard.unified_recovery_adapter_registration_violations(changed)))
        changed = dict(self.recovery_code)
        changed[ai] += "\nval matching = listOf(messageListRecoveryRoute, chatDetailRecoveryRoute)\n"
        self.assertTrue(any("business routes must use shared" in issue
                            for issue in guard.unified_recovery_adapter_registration_violations(changed)))

    def test_p5_rejects_browse_bypassing_mode_scoped_recovery_matching(self):
        path = "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt"
        changed = dict(self.recovery_code)
        changed[path] = changed[path].replace(
            "allowedTaskIds = setOf(dynamicFeedRecoveryRoute.taskId)",
            "allowedTaskIds = emptySet()"
        )
        self.assertTrue(any("P5 shared recovery adapter registration missing" in issue
                            for issue in guard.unified_recovery_adapter_registration_violations(changed)))

    def test_p5_rejects_missing_secondary_task_ownership_and_new_registry(self):
        chat = "business/src/main/kotlin/com/freedom/features/aireply/privatemessages/recovery/ChatDetailRecoveryRouteAdapter.kt"
        changed = dict(self.recovery_code)
        changed[chat] = changed[chat].replace(
            "override val primaryForTask: Boolean = false",
            "override val primaryForTask: Boolean = true"
        )
        self.assertTrue(any("P5 shared recovery adapter registration missing" in issue
                            for issue in guard.unified_recovery_adapter_registration_violations(changed)))

        changed = dict(self.recovery_code)
        changed["app/src/main/java/com/freedom/app/OtherRegistry.kt"] = (
            "val registry = PageRecoveryAdapterRegistry()\n"
        )
        self.assertTrue(any("construction drift" in issue
                            for issue in guard.unified_recovery_adapter_registration_violations(changed)))

    def test_p5_rejects_unsafe_unscoped_match_or_loss_of_typed_checkpoint_adapter(self):
        router = "core/src/main/kotlin/com/freedom/core/runtime/PageFingerprintRouter.kt"
        changed = dict(self.recovery_code)
        changed[router] = changed[router].replace(
            "it.taskId in allowedTaskIds && it.matches(fingerprint)",
            "it.matches(fingerprint)"
        )
        self.assertTrue(any("P5 shared recovery adapter registration missing" in issue
                            for issue in guard.unified_recovery_adapter_registration_violations(changed)))

        checkpoint = "business/src/main/kotlin/com/freedom/features/recovery/RecoveryCheckpointAdapter.kt"
        changed = dict(self.recovery_code)
        changed[checkpoint] = changed[checkpoint].replace(
            "interface RecoveryCheckpointAdapter<T>",
            "interface LegacyCheckpointMapper<T>"
        )
        self.assertTrue(any("typed checkpoint mapper interface" in issue
                            for issue in guard.unified_recovery_adapter_registration_violations(changed)))

    def test_p6_unified_recovery_manager_accepts_production_wiring(self):
        self.assertEqual(guard.unified_recovery_transaction_manager_violations(self.recovery_code), [])

    def test_p6_rejects_missing_process_manager_injection_and_extra_manager_owner(self):
        app = "app/src/main/java/com/freedom/app/AppCompositionRoot.kt"
        changed = dict(self.recovery_code)
        changed[app] = changed[app].replace(
            "recoveryTransactionManager = root.recoveryTransactionManager",
            "recoveryTransactionManager = null"
        )
        self.assertTrue(any("P6 unified recovery transaction manager wiring missing" in issue
                            for issue in guard.unified_recovery_transaction_manager_violations(changed)))
        changed = dict(self.recovery_code)
        changed["app/src/main/java/com/freedom/app/OtherManager.kt"] = (
            "val manager = UnifiedRecoveryTransactionManager({ 0L })\n"
        )
        self.assertTrue(any("constructed only by AppCompositionRoot" in issue
                            for issue in guard.unified_recovery_transaction_manager_violations(changed)))

    def test_p6_rejects_unchecked_old_generation_and_missing_verified_completion(self):
        manager = "business/src/main/kotlin/com/freedom/features/recovery/UnifiedRecoveryTransactionManager.kt"
        changed = dict(self.recovery_code)
        changed[manager] = changed[manager].replace(
            "identity.runGeneration != generation",
            "identity.runGeneration == generation"
        )
        self.assertTrue(any("P6 unified recovery transaction manager wiring missing" in issue
                            for issue in guard.unified_recovery_transaction_manager_violations(changed)))
        ai = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        changed = dict(self.recovery_code)
        changed[ai] = changed[ai].replace(
            "recoveryTransactionManager?.completeVerified(it)",
            "Unit"
        )
        self.assertTrue(any("P6 unified recovery transaction manager wiring missing" in issue
                            for issue in guard.unified_recovery_transaction_manager_violations(changed)))

    def test_p6_rejects_unknown_retryable_pause_without_shared_checkpoint_entry(self):
        ai = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        changed = dict(self.recovery_code)
        changed[ai] = changed[ai].replace(
            "requestUnifiedPauseAndCheckpoint(activeTask,",
            "run { false } //"
        )
        self.assertTrue(any("P6 unified recovery transaction manager wiring missing" in issue
                            for issue in guard.unified_recovery_transaction_manager_violations(changed)))
        changed = dict(self.recovery_code)
        changed[ai] = changed[ai].replace(
            "recoverRetryablePrivateList(",
            "unmanagedRetryable(",
        )
        self.assertTrue(any("P6" in issue
                            for issue in guard.unified_recovery_transaction_manager_violations(changed)))

    def test_p7_legacy_bypass_guards_accept_migrated_production_graph(self):
        self.assertEqual(guard.legacy_architecture_bypass_violations(self.recovery_code), [])

    def test_p7_rejects_old_business_callbacks_and_nullable_event_fallback(self):
        pipeline = "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityEventPipeline.kt"
        changed = dict(self.recovery_code)
        changed[pipeline] += "\nval dispatchTargetApplicationEvent = {}\n"
        self.assertTrue(any("legacy business callback" in issue
                            for issue in guard.legacy_architecture_bypass_violations(changed)))
        changed = dict(self.recovery_code)
        changed[pipeline] = changed[pipeline].replace(
            "private val unifiedAccessibilityEntry: UnifiedAccessibilityEntry,",
            "private val unifiedAccessibilityEntry: UnifiedAccessibilityEntry? = null,"
        )
        self.assertTrue(any("P7 bypass migration missing" in issue
                            for issue in guard.legacy_architecture_bypass_violations(changed)))
        changed = dict(self.recovery_code)
        changed[pipeline] += "\nif (unifiedAccessibilityEntry != null) fallback()\n"
        self.assertTrue(any("nullable unified-entry fallback" in issue
                            for issue in guard.legacy_architecture_bypass_violations(changed)))

    def test_p7_rejects_double_recovery_route_registration_and_raw_eviction(self):
        coordinator = "core/src/main/kotlin/com/freedom/core/runtime/PageObservationCoordinator.kt"
        changed = dict(self.recovery_code)
        changed[coordinator] += "\nfingerprintRouter.register(adapter.asRoute())\n"
        self.assertTrue(any("duplicate recovery route registration" in issue
                            for issue in guard.legacy_architecture_bypass_violations(changed)))
        changed = dict(self.recovery_code)
        changed[coordinator] += "\nrecoveryAdapterRegistry.unregister(route.routeId)\n"
        self.assertTrue(any("raw route can evict" in issue
                            for issue in guard.legacy_architecture_bypass_violations(changed)))

    def test_p7_rejects_unidentified_recovery_dispatch_and_fingerprint_bypass(self):
        dispatcher = "business/src/main/kotlin/com/freedom/features/recovery/RecoveryEventDispatcher.kt"
        changed = dict(self.recovery_code)
        changed[dispatcher] = changed[dispatcher].replace(
            "if (sharedManager != null) {",
            "if (sharedManager == null) {",
            1
        )
        self.assertTrue(any("unbound recovery event can bypass" in issue
                            for issue in guard.legacy_architecture_bypass_violations(changed)))
        changed = dict(self.recovery_code)
        changed[dispatcher] = changed[dispatcher].replace(
            "manager.dispatch(identity, event, transaction.state, managerLaneId)",
            "transaction.observeFingerprint(fingerprint)"
        )
        self.assertTrue(any("P7 bypass migration missing" in issue
                            for issue in guard.legacy_architecture_bypass_violations(changed)))

    def test_p7_browse_checkpoint_state_must_surface_the_active_verification_lane(self):
        browse = "business/src/main/kotlin/com/freedom/features/accountbrowse/DynamicPageRecovery.kt"
        changed = dict(self.recovery_code)
        changed[browse] = changed[browse].replace(
            "if (checkpointVerifier != null) checkpointDispatcher.state else dispatcher.state",
            "dispatcher.state"
        )
        self.assertTrue(any("P7 bypass migration missing" in issue
                            for issue in guard.legacy_architecture_bypass_violations(changed)))

    def test_p7_rejects_reused_browse_verifier_lane_and_duplicate_send_identity(self):
        browse = "business/src/main/kotlin/com/freedom/features/accountbrowse/DynamicPageRecovery.kt"
        changed = dict(self.recovery_code)
        changed[browse] = changed[browse].replace(
            "transaction = checkpointDispatcher",
            "transaction = dispatcher"
        )
        self.assertTrue(any("checkpoint and UNKNOWN reuse one reducer lane" in issue
                            for issue in guard.legacy_architecture_bypass_violations(changed)))
        ai = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        changed = dict(self.recovery_code)
        idx = changed[ai].index("private fun requestSendConfirmationRecovery")
        changed[ai] = changed[ai][:idx] + changed[ai][idx:].replace(
            "chatDetailRecoveryRoute.saveCheckpoint()",
            "chatDetailRecoveryRoute.saveCheckpoint()\nval duplicate = RecoveryEventIdentity(",
            1
        )
        self.assertTrue(any("duplicate recovery identity logic" in issue
                            for issue in guard.legacy_architecture_bypass_violations(changed)))

    def test_checkpoint_restore_requires_read_only_verification_gate(self):
        valid = {
            "business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseRuntime.kt":
                "checkpointRepository?.load()?.let { stateMachine.transitionTo(AccountBrowsePhase.PAUSED); "
                "dynamicPageRecovery.restoreFromCheckpoint(1) }\n"
                "fun beginCheckpointVerification() {}\n"
                "fun observeDynamicFeedFingerprint(value: String) = true\n",
            "business/src/main/kotlin/com/freedom/features/accountbrowse/DynamicPageRecovery.kt":
                "CheckpointLoaded VerificationStarted ResumeRequested ResumeCompleted\n",
            "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt":
                "hasPendingCheckpointVerification beginCheckpointVerification observeDynamicFeedFingerprint\n",
        }
        self.assertEqual(guard.checkpoint_recovery_boundary_violations(valid), [])

        invalid = dict(valid)
        invalid["business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseRuntime.kt"] = \
            "checkpointRepository?.load()?.let { stateMachine.transitionTo(AccountBrowsePhase.FIRST_SWIPE_COUNTDOWN) }\n"
        violations = guard.checkpoint_recovery_boundary_violations(invalid)
        self.assertTrue(any("must enter PAUSED" in item for item in violations))
        self.assertTrue(any("must activate DynamicPageRecovery" in item for item in violations))

    def test_unified_recovery_state_machine_rejects_business_page_dependencies(self):
        code = {
            "app/src/main/java/com/freedom/features/recovery/UnifiedRecoveryTransactionStateMachine.kt":
                "import com.freedom.adapters.social.momo.MomoSocialAdapter\n"
                "class UnifiedRecoveryTransactionStateMachine { val page = ChatPageSnapshot() }"
        }
        violations = guard.recovery_transaction_boundary_violations(code)
        self.assertTrue(any("imports adapter" in item for item in violations))
        self.assertTrue(any("business-specific" in item for item in violations))

    def test_business_recovery_owners_are_not_misclassified_as_the_shared_state_machine(self):
        code = {
            "business/src/main/kotlin/com/freedom/features/aireply/privatemessages/recovery/MessageListCheckpointVerification.kt":
                "class MessageListCheckpointVerification { val page = ChatPageSnapshot() }",
            "business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/recovery/ReceivedGreetingsCheckpointVerification.kt":
                "class ReceivedGreetingsCheckpointVerification { val page = ChatPageSnapshot() }",
        }
        self.assertEqual([], guard.recovery_transaction_boundary_violations(code))

    def test_adapter_cannot_instantiate_or_force_resume_recovery_machine(self):
        code = {
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt":
                "private val recovery = UnifiedRecoveryTransactionStateMachine()\n"
        }
        violations = guard.recovery_transaction_boundary_violations(code)
        self.assertEqual(len(violations), 1)
        self.assertIn("bypasses", violations[0])


class FloatingWindowLifecycleBoundaryTest(unittest.TestCase):
    """Preserve historical floating window contracts from 19ab986."""
    # FloatingWindowLifecycleBoundaryTest#activityLifecycleChangesVisibilityInsteadOfDestroyingTheWindow
    def test_activityLifecycleChangesVisibilityInsteadOfDestroyingTheWindow(self):
        activity = (ROOT / "app/src/main/java/com/freedom/MainActivity.kt").read_text(encoding="utf-8")
        overlay = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/MonitorOverlay.kt").read_text(encoding="utf-8")
        lifecycle = activity.split("override fun onResume()", 1)[-1].split("override fun onNewIntent", 1)[0]
        self.assertTrue(("MonitorOverlay.setHostActivityVisible(this, true)" in lifecycle))
        self.assertTrue(("visible = false" in lifecycle))
        self.assertTrue(("suppressFloatingButton = !shouldShowFloatingButton" in lifecycle))
        self.assertFalse(("MonitorOverlay.hide()" in lifecycle))
        self.assertFalse(("MonitorOverlay.show(this)" in lifecycle))
        self.assertTrue(("private var hostActivityForeground = false" in overlay))
        self.assertTrue(("private var systemSettingsSuppressed = false" in overlay))
        self.assertTrue(("suppressFloatingButton: Boolean = false" in overlay))
        self.assertFalse(("enabled && permitted && !hostActivityForeground" in overlay))
        self.assertTrue(("enabled && permitted && !systemSettingsSuppressed" in overlay))

    # FloatingWindowLifecycleBoundaryTest#launcherAndFloatingActionsAreSeparateWindowManagerWindows
    def test_launcherAndFloatingActionsAreSeparateWindowManagerWindows(self):
        overlay = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/MonitorOverlay.kt").read_text(encoding="utf-8")
        self.assertTrue(("private var launcherView: ImageView?" in overlay))
        self.assertTrue(("private var menuView: FrameLayout?" in overlay))
        self.assertTrue(("manager.addView(launcher, params)" in overlay))
        self.assertTrue(("manager.addView(menu, menuWindowParams)" in overlay))
        self.assertTrue(("private fun expandMenu(context: Context)" in overlay))
        self.assertTrue(("private fun collapseMenu()" in overlay))
        self.assertFalse(("☰" in overlay))
        self.assertFalse(("actionTile(" in overlay))

    # FloatingWindowLifecycleBoundaryTest#actualViewAttachmentAndWindowManagerValidationDriveAutomaticRecovery
    def test_actualViewAttachmentAndWindowManagerValidationDriveAutomaticRecovery(self):
        overlay = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/MonitorOverlay.kt").read_text(encoding="utf-8")
        self.assertTrue(("view?.isAttachedToWindow == true" in overlay))
        self.assertTrue(("manager.updateViewLayout(view, params)" in overlay))
        self.assertTrue(("WINDOW_HEALTH_CHECK_MS = 2_000L" in overlay))
        self.assertTrue(("private fun checkAndRecoverWindow()" in overlay))
        self.assertTrue(("private fun recoverDetachedWindow(context: Context, reason: String)" in overlay))
        self.assertTrue(("scheduleHealthCheck()" in overlay))

    # FloatingWindowLifecycleBoundaryTest#positionIsPersistedAsEdgeAndScreenRelativeVerticalFraction
    def test_positionIsPersistedAsEdgeAndScreenRelativeVerticalFraction(self):
        placement = (ROOT / "core/src/main/kotlin/com/freedom/core/accessibility/overlay/FloatingButtonPlacement.kt").read_text(encoding="utf-8")
        store = (ROOT / "app/src/main/java/com/freedom/data/MonitorStore.kt").read_text(encoding="utf-8")
        repository = (ROOT / "app/src/main/java/com/freedom/data/MonitorStoreRepository.kt").read_text(encoding="utf-8")
        self.assertTrue(("HIDDEN_WIDTH_RATIO = 0.25f" in placement))
        self.assertTrue(("persistedPosition" in placement))
        self.assertTrue(("KEY_FLOATING_BUTTON_RIGHT_EDGE" in store))
        self.assertTrue(("KEY_FLOATING_BUTTON_Y_FRACTION" in store))
        self.assertTrue(("setFloatingButtonPosition(position: FloatingButtonPosition)" in repository))

    # FloatingWindowLifecycleBoundaryTest#floatingActionWindowIsAttachedBeforeLauncherAndReusedAcrossExpandCollapse
    def test_floatingActionWindowIsAttachedBeforeLauncherAndReusedAcrossExpandCollapse(self):
        overlay = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/MonitorOverlay.kt").read_text(encoding="utf-8")
        attachMenu = overlay.find("manager.addView(menu, menuWindowParams)")
        attachLauncher = overlay.find("manager.addView(launcher, params)")
        self.assertTrue(((attachMenu >= 0) and (attachLauncher > attachMenu)))
        expand = overlay.split("private fun expandMenu(context: Context)", 1)[-1].split("private fun collapseMenu()", 1)[0]
        collapse = overlay.split("private fun collapseMenu()", 1)[-1].split("private fun removeMenuWindow", 1)[0]
        self.assertTrue(("manager.updateViewLayout(view, params)" in expand))
        self.assertTrue(("view.visibility = View.VISIBLE" in expand))
        self.assertTrue(("FLAG_WATCH_OUTSIDE_TOUCH" in expand))
        self.assertTrue(("view.visibility = View.INVISIBLE" in collapse))
        self.assertTrue(("FLAG_NOT_TOUCHABLE" in collapse))
        menuFactory = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/MonitorOverlayMenuViewFactory.kt").read_text(encoding="utf-8")
        self.assertTrue(("event.actionMasked == MotionEvent.ACTION_OUTSIDE" in menuFactory))
        self.assertFalse(("manager.addView(" in expand))
        self.assertFalse(("removeViewImmediate(" in collapse))

    # FloatingWindowLifecycleBoundaryTest#watchdogValidatesBothWindowsAndRebuildsThePairTogether
    def test_watchdogValidatesBothWindowsAndRebuildsThePairTogether(self):
        overlay = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/MonitorOverlay.kt").read_text(encoding="utf-8")
        health = overlay.split("private fun checkAndRecoverWindow()", 1)[-1].split("private fun recoverDetachedWindow", 1)[0]
        recovery = overlay.split("private fun recoverDetachedWindow(context: Context, reason: String)", 1)[-1].split("private fun scheduleHealthCheck", 1)[0]
        self.assertTrue(("validateLauncherWindow(manager, view)" in health))
        self.assertTrue(("validateMenuWindow(manager, menu)" in health))
        self.assertTrue(("removeMenuWindow(manager)" in recovery))
        self.assertTrue(("ensureLauncherAttached(context)" in recovery))

    # FloatingWindowLifecycleBoundaryTest#dedicatedHostServiceOwnsWindowLifetimeAndRequestsStickyRecreation
    def test_dedicatedHostServiceOwnsWindowLifetimeAndRequestsStickyRecreation(self):
        service = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/FloatingWindowHostService.kt").read_text(encoding="utf-8")
        manifest = (ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
        self.assertTrue(("class FloatingWindowHostService : Service()" in service))
        self.assertTrue(("return START_STICKY" in service))
        self.assertTrue(("MonitorOverlay.onHostServiceReady(applicationContext)" in service))
        self.assertTrue(("MonitorOverlay.onHostServiceDestroyed()" in service))
        self.assertTrue((".adapters.accessibility.android.FloatingWindowHostService" in manifest))
        self.assertTrue(("android:stopWithTask=\"false\"" in manifest))

    # FloatingWindowLifecycleBoundaryTest#unexpectedHostServiceDestructionKeepsWindowRecoveryActiveWhenFeatureRemainsEnabled
    def test_unexpectedHostServiceDestructionKeepsWindowRecoveryActiveWhenFeatureRemainsEnabled(self):
        overlay = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/MonitorOverlay.kt").read_text(encoding="utf-8")
        destroyed = overlay.split("fun onHostServiceDestroyed()", 1)[-1].split("/**\n     * MainActivity is only a visibility input", 1)[0]
        self.assertTrue(("stillEnabled" in destroyed))
        self.assertTrue(("scheduleHealthCheck()" in destroyed))
        self.assertTrue(("postDelayed" in destroyed))
        self.assertTrue(("FloatingWindowHostService.ensureStarted(current)" in destroyed))
        enabledRecovery = destroyed.split("} else {", 1)[-1]
        self.assertFalse(("hideOnMainThread(resetTouchPassthrough = false)" in enabledRecovery))

    # FloatingWindowLifecycleBoundaryTest#floatingActionsFollowSemiCircularGeometryOnTheOpenSide
    def test_floatingActionsFollowSemiCircularGeometryOnTheOpenSide(self):
        overlay = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/MonitorOverlay.kt").read_text(encoding="utf-8")
        menuFactory = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/MonitorOverlayMenuViewFactory.kt").read_text(encoding="utf-8")
        self.assertTrue(("fun position(menu: FrameLayout, onRightEdge: Boolean, anchorCenterY: Float)" in menuFactory))
        self.assertTrue(("RadialMenuGeometry.fanPositions(" in menuFactory))
        self.assertTrue(("anglesDegrees = actionAngles" in menuFactory))
        self.assertTrue(("MENU_ACTION_ANGLES = listOf(-45f, 45f)" in overlay))
        self.assertTrue(("FloatingButtonPlacement.menuOrigin(" in overlay))
        self.assertTrue(("event.actionMasked == MotionEvent.ACTION_OUTSIDE" in menuFactory))
        self.assertTrue(("MENU_ACTION_SIZE_DP = 60" in overlay))

    # FloatingWindowLifecycleBoundaryTest#floatingLauncherStaysVisibleOverFreedomAndUsesSemiHiddenRestingAlpha
    def test_floatingLauncherStaysVisibleOverFreedomAndUsesSemiHiddenRestingAlpha(self):
        overlay = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/MonitorOverlay.kt").read_text(encoding="utf-8")
        visibility = overlay.split("private fun applyCurrentVisibility(", 1)[-1].split("fun touchStateDescription()", 1)[0]
        self.assertTrue(("!systemSettingsSuppressed" in visibility))
        self.assertFalse(("!hostActivityForeground" in visibility))
        self.assertTrue(("private const val RESTING_ALPHA = 0.34f" in overlay))
        self.assertTrue(("alpha = RESTING_ALPHA" in overlay))
        self.assertTrue(("HapticFeedbackConstants.LONG_PRESS" in overlay))

    # FloatingWindowLifecycleBoundaryTest#failedPassthroughRestorationRequiresValidatedReconstructionOrReturnsFailure
    def test_failedPassthroughRestorationRequiresValidatedReconstructionOrReturnsFailure(self):
        overlay = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/MonitorOverlay.kt").read_text(encoding="utf-8")
        restore = overlay.split("fun setTouchPassthrough(enabled: Boolean)", 1)[-1].split("fun acquireObservationVisibility(", 1)[0]
        self.assertTrue(("if (!enabled && app != null" in restore))
        self.assertTrue(("hasOverlayPermission(app) && ensureLauncherAttached(app)" in restore))
        self.assertTrue(("isAttached() && applyCurrentVisibility(app)" in restore))
        self.assertTrue(("touchPassthrough = previous" in restore))
        self.assertTrue(("return false" in restore))
        workflow = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt").read_text(encoding="utf-8")
        self.assertTrue(("check(restoreMonitorOverlayTouchPassthrough())" in workflow))

    # FloatingWindowLifecycleBoundaryTest#doubleTapRequestsStopAndReturnsToMainConfiguration
    def test_doubleTapRequestsStopAndReturnsToMainConfiguration(self):
        overlay = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/MonitorOverlay.kt").read_text(encoding="utf-8")
        main = (ROOT / "app/src/main/java/com/freedom/MainActivity.kt").read_text(encoding="utf-8")
        actions = (ROOT / "app/src/main/java/com/freedom/adapters/android/MonitorActions.kt").read_text(encoding="utf-8")
        self.assertTrue(("ViewConfiguration.getDoubleTapTimeout()" in overlay))
        self.assertTrue(("RunSessionCommandUseCase(state, onDiagnostic = state::addLog).requestStop()" in overlay))
        self.assertTrue(("view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)" in overlay))
        self.assertTrue(("MonitorActions.ACTION_RETURN_TO_CONFIGURATION" in overlay))
        self.assertTrue(("Intent.FLAG_ACTIVITY_NEW_TASK" in overlay))
        self.assertTrue(("MonitorActions.ACTION_RETURN_TO_CONFIGURATION -> showConfigurationPage()" in main))
        self.assertTrue(("const val ACTION_RETURN_TO_CONFIGURATION" in actions))


class BrowseRecoveryBoundaryTest(unittest.TestCase):
    """Browse protection preserved from 19ab986."""

    def test_reselected_safe_card_enters_dispatch_phase_and_deferral_rescans(self):
        path = ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt"
        source = path.read_text(encoding="utf-8")
        body = source.split("private fun openVisibleFeedCard() {", 1)[-1].split(
            "private fun resumeFeedReturnIfConfirmed(", 1)[0]

        def has_dispatch_transition(text):
            if "if (tap == null) {" not in text:
                return False
            if "if (accountBrowsePhase == AccountBrowsePhase.WAIT_FOR_SAFE_CARD) {\n            accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_CARD_OPEN\n        }" not in text:
                return False
            transition = "if (accountBrowsePhase == AccountBrowsePhase.WAIT_FOR_SAFE_CARD) {\n            accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_CARD_OPEN\n        }"
            return text.index("if (tap == null) {") < text.index(transition) < text.index(
                "gesturePolicy.execute(tap.request")

        self.assertTrue(has_dispatch_transition(body),
                        "Fresh safe command must enter the existing dispatch phase before execute")
        callback = body.split("override fun onResult(result: GestureExecutionResult)", 1)[-1].split(
            "})\n        }.getOrDefault(GestureSubmission.REJECTED)", 1)[0]
        deferred = callback.split("if (result.status == GestureExecutionStatus.DEFERRED) {", 1)[-1].split(
            "if (result.status != GestureExecutionStatus.COMPLETED)", 1)[0]
        self.assertIn("clearCardEntryEvidence()", callback)
        for token in ("sourceFingerprint = \"\"", "sourceSnapshot = \"\"",
                      "WAIT_FOR_SAFE_CARD", "scheduleAccountBrowseStep("):
            self.assertIn(token, deferred)

        # A representative return to the old self-invalidating state must fail this guard.
        degraded = body.replace("accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_CARD_OPEN",
                                "accountBrowsePhase = AccountBrowsePhase.WAIT_FOR_SAFE_CARD", 1)
        self.assertFalse(has_dispatch_transition(degraded))

    def test_missing_browse_window_enters_checkpointed_unified_recovery(self):
        path = ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt"
        source = path.read_text(encoding="utf-8")
        body = source.split("private fun obtainTargetPageOrPause(", 1)[-1].split(
            "/** Temporarily remove the live monitor window", 1)[0]
        unavailable = body.split("if (!page.windowAvailable)", 1)[-1].split(
            "if (!socialBrowsePort.supportsTargetPackage", 1)[0]

        def has_unified_recovery(text):
            return ("if (pauseWhenUnavailable)" in text and
                    'pauseAccountBrowse("当前窗口不可读取；保存检查点并交由统一只读恢复观察")' in text and
                    "scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)" not in text)

        self.assertTrue(has_unified_recovery(unavailable))
        degraded = unavailable.replace(
            'pauseAccountBrowse("当前窗口不可读取；保存检查点并交由统一只读恢复观察")',
            "scheduleAccountBrowseStep(PAGE_STATE_POLL_MS)")
        self.assertFalse(has_unified_recovery(degraded),
                         "Window absence must not fall back to ordinary step polling")

    def test_private_follow_up_observation_exceptions_use_shared_bounded_backoff(self):
        path = ROOT / "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        source = path.read_text(encoding="utf-8")
        body = source.split("private fun runPrivateFollowUpObservation()", 1)[-1].split(
            "private fun continueConfirmedPrivateCompletion", 1)[0]
        failure = body.split("if (observed.isFailure)", 1)[-1].split(
            "if (privateMessagesTraversalTaskExecutor.activePrivateFollowUp !== child)", 1)[0]
        active = body.split("if (port.progress() == PrivateChatFollowUpProgress.ACTIVE)", 1)[-1].split(
            "val interception =", 1)[0]

        def has_bounded_exception_backoff(text):
            return all(token in text for token in (
                "child.recordObservationFailure()",
                "RecoveryScheduler.readOnlyRetryDelayMs(retryAttempt)",
                "count=${child.observationCount}", "delayMs=$retryDelayMs",
                "scheduleFullInspectionAfter(retryDelayMs)"))

        self.assertIn("child.clearObservationFailures()", body)

        self.assertTrue(has_bounded_exception_backoff(failure))
        self.assertIn("scheduleFullInspectionAfter(500L)", active,
                      "Healthy ACTIVE confirmation keeps its existing fast cadence")
        degraded = failure.replace("scheduleFullInspectionAfter(retryDelayMs)",
                                   "scheduleFullInspectionAfter(500L)")
        self.assertFalse(has_bounded_exception_backoff(degraded),
                         "Persistent observation exceptions must not poll forever at 500ms")

    def test_private_detail_search_settle_rejection_releases_only_its_request_and_recovers(self):
        path = ROOT / "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        source = path.read_text(encoding="utf-8")
        body = source.split("private fun trySearchUnreadPrivateDetail(", 1)[-1].split(
            "private fun privateDetailSearchEligible(", 1)[0]
        listener_start = "gesturePolicy.execute(request, object : GestureExecutionListener {"
        callback_start = "override fun onResult(result: GestureExecutionResult) {"
        callback_end = "}.getOrDefault(GestureSubmission.REJECTED)"
        self.assertEqual(1, body.count(listener_start))
        listener = body.split(listener_start, 1)[1]
        self.assertEqual(1, listener.count(callback_start))
        callback = listener.split(callback_start, 1)[1]
        self.assertIn(callback_end, callback)
        callback = callback.split(callback_end, 1)[0]

        def has_rejection_handoff(text):
            return all(token in text for token in (
                "val settleScheduled = runCatching", "if (settleScheduled.isFailure)",
                "activeSessionGestureRequestId = null",
                "result.status == GestureExecutionStatus.DEFERRED",
                "privateDetailSearchAttemptVisit = null",
                'recoverTransientPrivateGesture("PRIVATE_DETAIL_SEARCH_SETTLE_SCHEDULE_REJECTED")'))

        self.assertTrue(has_rejection_handoff(callback),
                        "Rejected callback scheduling must release the request and hand off recovery")
        degraded = callback.replace(
            'recoverTransientPrivateGesture("PRIVATE_DETAIL_SEARCH_SETTLE_SCHEDULE_REJECTED")',
            'onLog("rejected")')
        self.assertFalse(has_rejection_handoff(degraded),
                         "Removing recovery handoff must be caught by this independent boundary")
    def test_dynamic_recovery_fast_wake_requires_a_fresh_verified_fingerprint(self):
        path = ROOT / "business/src/main/kotlin/com/freedom/features/accountbrowse/DynamicPageRecovery.kt"
        source = path.read_text(encoding="utf-8")
        body = source.split("fun observeFingerprint(fingerprint: String): Boolean {", 1)[-1].split(
            "fun state(): RecoveryTransactionState", 1)[0]
        wake = "recoveryScheduler.onFreshPageVerificationSample(eventIdentity)"

        def has_fast_wake(text):
            return wake in text and text.index("if (fingerprint.isNotBlank())") < text.index(wake)

        self.assertTrue(has_fast_wake(body))
        self.assertIn("recoveryScheduler.begin(eventIdentity)", body)
        degraded = body.replace(wake, "Unit")
        self.assertFalse(has_fast_wake(degraded),
                         "Removing the valid-sample fast wake must be detected")

        runtime = (ROOT / "business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseRuntime.kt").read_text(encoding="utf-8")
        observe = runtime.split("fun observeDynamicFeedFingerprintReadOnly(", 1)[-1].split(
            "fun observeDetailFingerprintReadOnly(", 1)[0]
        freshness = ("!isTouchActive()", "routeVerified", "page.pageKind == BrowsePageKind.DYNAMIC_FEED",
                     "page.packageName == targetPackage()", "page.confidence >= 80",
                     "page.windowAvailable", "page.fingerprint.isNotBlank()",
                     'val freshFingerprint = if (confirmed) fingerprint else ""',
                     "observeDynamicFeedFingerprint(freshFingerprint, page, confirmed)")

        def preserves_fresh_page_gate(text):
            return all(token in text for token in freshness)

        self.assertTrue(preserves_fresh_page_gate(observe))
        degraded_observe = observe.replace('val freshFingerprint = if (confirmed) fingerprint else ""',
                                           'val freshFingerprint = fingerprint')
        self.assertFalse(preserves_fresh_page_gate(degraded_observe),
                         "Allowing an unverified fingerprint into recovery must be detected")

    # AccountBrowseManualHandoffBoundaryTest#obsoleteManualHandoffPolicyAndCoordinatorRemainAbsent
    def test_obsoleteManualHandoffPolicyAndCoordinatorRemainAbsent(self):
        self.assertFalse((ROOT / "core/src/main/kotlin/com/freedom/core/runtime/TieredManualHandoffQuietPeriod.kt").exists())
        self.assertFalse((ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AccountBrowseManualHandoffCoordinator.kt").exists())

    # AccountBrowseManualHandoffBoundaryTest#confirmedFeedReturnReconcilesPhaseWithoutDispatchingBackOrSkippingPositionVerification
    def test_confirmedFeedReturnReconcilesPhaseWithoutDispatchingBackOrSkippingPositionVerification(self):
        workflow = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt").read_text(encoding="utf-8")
        reconcile = workflow.split("private fun resumeFeedReturnIfConfirmed(", 1)[-1].split("private fun awaitContentPageEvidence(", 1)[0]
        self.assertTrue(("canResumeFeedReturn(page, matchDynamicFeedRoute(page))" in reconcile))
        self.assertTrue(("AccountBrowsePhase.WAIT_FOR_LIST_RETURN" in reconcile))
        self.assertTrue(("socialBrowsePort.inspectPopup() != null" in reconcile))
        self.assertFalse(("performGlobalAction(" in reconcile))
        self.assertFalse(("sourceSnapshot =" in reconcile))
        self.assertFalse(("AccountBrowsePhase.WAIT_FOR_LIST_SCROLL" in reconcile))
        load = workflow.split("private fun checkDetailPageLoaded() {", 1)[-1].split("private fun returnFromDetailPage()", 1)[0]
        self.assertTrue((load.find("resumeFeedReturnIfConfirmed(page)") in range(0, load.find("System.currentTimeMillis() >= accountBrowseSession.deadlineAt"))))
        recovery = workflow.split("private fun observeAccountBrowseRecoveryReadOnly() {", 1)[-1].split("private fun onCoalescedPageObservationRequested()", 1)[0]
        self.assertTrue(("if (recovered && resumeFeedReturnIfConfirmed(page)) return" in recovery))
        verify = workflow.split("private fun checkFeedListReturned() {", 1)[-1]
        self.assertTrue(("scrollExecutor.isFeedPositionRestored(accountBrowseSession.sourceSnapshot, currentSnapshot)" in verify))
        self.assertTrue(("accountBrowseRuntime.observeFeedReturn(" in verify))
        runtime = (ROOT / "business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseRuntime.kt").read_text(encoding="utf-8")
        returnOwner = runtime.split("fun observeFeedReturn(", 1)[-1].split("fun interactionContext(", 1)[0]
        self.assertTrue(("FeedReturnStability.update(" in returnOwner))
        self.assertTrue(("session.lastReturnedSnapshot = stability.lastSnapshot" in returnOwner))
        self.assertTrue(("session.returnedStableSamples = stability.stableSamples" in returnOwner))
        self.assertTrue(("return FeedReturnVerificationPolicy.decide(" in returnOwner))
        self.assertTrue(("FeedReturnVerificationPolicy.Decision.RESTORED" in verify))
        self.assertTrue(("lateContentArrival" in verify))
        self.assertTrue(("AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD" in verify))
        imageReturn = workflow.split("private fun waitForImageBrowserReturn() {", 1)[-1].split("private fun waitForDetailRestabilize()", 1)[0]
        self.assertIn("currentObservedContentWindow(page)", imageReturn)
        observed = workflow.split("private fun currentObservedContentWindow(", 1)[1].split("private fun advanceDetailReading(", 1)[0]
        self.assertIn("page.pageKind.isDynamicContent", observed)
        self.assertIn("accessibilityGateway.isWindowCurrent(it)", observed)
        self.assertTrue(("AccountBrowsePhase.WAIT_FOR_DETAIL_RESTABILIZE" in imageReturn))
        self.assertFalse(("performGlobalAction(" in imageReturn))

    # AccountBrowseManualHandoffBoundaryTest#unattributedScrollRecoveryDoesNotSynthesizeTouchEndOrRepeatPreparation
    def test_unattributedScrollRecoveryDoesNotSynthesizeTouchEndOrRepeatPreparation(self):
        workflow = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt").read_text(encoding="utf-8")
        fallback = workflow.split("internal fun handleManualInteractionFallback(", 1)[-1].split("private fun checkFeedListReturned()", 1)[0]
        classifier = (ROOT / "business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseInteractionEventClassifier.kt").read_text(encoding="utf-8")
        tracked = classifier.split("fun isTrackedInteractionEvent(", 1)[-1].split("fun isVerifiedSelfClick(", 1)[0]
        hint = classifier.split("fun isUnattributedObservationHint(", 1)[-1].split("fun classifyOrigin(", 1)[0]
        self.assertIn("eventType == AccessibilityEventType.VIEW_SCROLLED", tracked)
        self.assertIn("val eventType = event.type", fallback)
        self.assertIn("if (!isTrackedInteractionEvent(eventType)) return", fallback)
        self.assertIn("!evidence.hasIndependentTouchEvidence", hint)
        self.assertIn("!touchActive", hint)
        self.assertIn("AccountBrowseInteractionKind.UNATTRIBUTED_TARGET_SCROLL", hint)
        self.assertIn("!evidence.hasTouchOverlap", hint)
        self.assertNotIn("evidence.category", hint)
        self.assertNotIn("programmaticActionLabel.contains(", classifier)
        self.assertIn("requiresInteractionRecheck(event, now, interactionContext)", fallback)
        self.assertIn("!requiresRecheck && interactionEventClassifier.isProgrammaticInteractionEvent(", fallback)
        # R3 regressed when the producer still classified clicks only. Check
        # the actual producer -> fallback contract, not the display label.
        pipeline = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityEventPipeline.kt").read_text(encoding="utf-8")

        def has_classified_browse_feedback(source):
            start = "val browseInteractionEvent = if"
            end = "val appLabel ="
            if source.count(start) != 1 or end not in source.split(start, 1)[1]:
                return False
            producer, consumer = source.split(start, 1)[1].split(end, 1)
            return all(token in producer for token in (
                "RunMode.ACCOUNT_BROWSE", "AccessibilityEventType.VIEW_CLICKED",
                "AccessibilityEventType.VIEW_SCROLLED",
                "inputOriginDecision = inputOriginClassifier.classify(",
                "event = normalizedEvent")) and (
                "handleManualInteractionFallback(browseInteractionEvent)" in consumer
                and "handleManualInteractionFallback(normalizedEvent)" not in consumer)

        self.assertTrue(has_classified_browse_feedback(pipeline))
        click_only = pipeline.replace(
            "normalizedEvent.type in setOf(AccessibilityEventType.VIEW_CLICKED,\n                AccessibilityEventType.VIEW_SCROLLED)",
            "normalizedEvent.type == AccessibilityEventType.VIEW_CLICKED")
        self.assertNotEqual(pipeline, click_only)
        self.assertFalse(has_classified_browse_feedback(click_only))
        raw_feedback = pipeline.replace("handleManualInteractionFallback(browseInteractionEvent)",
                                        "handleManualInteractionFallback(normalizedEvent)")
        self.assertNotEqual(pipeline, raw_feedback)
        self.assertFalse(has_classified_browse_feedback(raw_feedback))
        for origin in ("InputOrigin.PHYSICAL_USER", "InputOrigin.EXTERNAL_INJECTED", "InputOrigin.SELF_INJECTED"):
            self.assertIn(origin, hint)
        self.assertIn("event.inputOriginDecision?.origin !in setOf(", hint)
        self.assertRegex(fallback, r"val observationHint = interactionEventClassifier\.isUnattributedObservationHint\(\s*event, evidence, accountBrowseSession\.touchActive\s*\)")
        self.assertIn('pauseAccountBrowse("$reason；停止危险操作并交由统一恢复观察", observationHint)', fallback)
        self.assertFalse(("onUserInteractionEnded()" in fallback))
        runtime = (ROOT / "business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseRuntime.kt").read_text(encoding="utf-8")
        request = runtime.split("fun requestRecovery(", 1)[-1].split("fun beginNavigationRecovery(", 1)[0]
        self.assertTrue(("preparedRecoveryGeneration == generation" in request))
        self.assertTrue(("alreadyPrepared && observationHint && !isTouchActive()" in request))
        self.assertTrue(("if (!alreadyPrepared)" in request))
        self.assertTrue(("dynamicPageRecovery.invalidateRestoredCheckpointEvidence()" in request))
        self.assertTrue(("dynamicPageRecovery.observePage(" in request))

    # AccountBrowseManualHandoffBoundaryTest#overlayWatchdogTimeoutEntersUnifiedRecoveryInsteadOfManualHold
    def test_overlayWatchdogTimeoutEntersUnifiedRecoveryInsteadOfManualHold(self):
        workflow = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt").read_text(encoding="utf-8")
        watchdog = workflow.split("private fun scheduleOverlayPassthroughWatchdog(delayMs: Long) {", 1)[-1].split("private fun cancelOverlayPassthroughWatchdog()", 1)[0]
        self.assertTrue(("restoreMonitorOverlayTouchPassthrough()" in watchdog), "Overlay watchdog must restore monitor touch state")
        self.assertTrue(("pauseAccountBrowse(" in watchdog), "Watchdog must route timeout through browse recovery")
        pause = workflow.split("internal fun pauseAccountBrowse(reason: String) {", 1)[-1].split("internal fun performAccountBrowseStep()", 1)[0]
        self.assertTrue(("accountBrowseRuntime.requestRecovery(" in pause), "Browse pause must request the shared recovery transaction")
        self.assertFalse(("MANUAL_RECOVERY_NAVIGATION_TIMEOUT_MS" in workflow))
        self.assertFalse(("pauseAfterWatchdog" in workflow))
        self.assertFalse(("onResumeManualTouch" in workflow))

    # AccountBrowseManualHandoffBoundaryTest#cleanupCancelsWatchdogAndPreservesRealUserInteractionSafety
    def test_cleanupCancelsWatchdogAndPreservesRealUserInteractionSafety(self):
        workflow = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt").read_text(encoding="utf-8")
        cleanup = workflow.split("internal fun cleanup() {", 1)[-1].split("private fun restoreMonitorOverlayTouchPassthrough(", 1)[0]
        self.assertTrue(("cancelOverlayPassthroughWatchdog()" in cleanup), "Cleanup must cancel any pending overlay watchdog")
        self.assertTrue(("internal fun handleManualInteractionFallback(event: AccessibilityEventEnvelope)" in workflow), "Touch fallback remains a safety boundary, not manual handoff")


class FloatingMenuWindowBoundaryTest(unittest.TestCase):
    """Floating entry protection preserved from 19ab986."""
    # FloatingActionEntryPointBoundaryTest#twoFloatingActionsUseDistinctIconsAndSemiCircularGeometry
    def test_twoFloatingActionsUseDistinctIconsAndSemiCircularGeometry(self):
        overlay = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/MonitorOverlay.kt").read_text(encoding="utf-8")
        menuFactory = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/MonitorOverlayMenuViewFactory.kt").read_text(encoding="utf-8")
        createMenu = menuFactory.split("fun create(context: Context): FrameLayout", 1)[-1].split("/** Places the two icon-only actions", 1)[0]
        self.assertTrue(("icon = R.drawable.ic_floating_visualizer" in createMenu))
        self.assertTrue(("requestNodeBounds(context)" in createMenu))
        self.assertTrue(("icon = R.drawable.ic_floating_export" in createMenu))
        self.assertTrue(("openCollectionExport(context)" in createMenu))
        self.assertFalse(("ic_floating_logs" in createMenu))
        self.assertFalse(("showRunLog" in createMenu))
        self.assertFalse(("FloatingRunLogWindow" in overlay), "The former window must not be reachable from the overlay")
        self.assertTrue(((len(createMenu.split("menu.addView(")) - 1) == 2), "Exactly two real entries should be attached")
        self.assertTrue(("MENU_ACTION_ANGLES = listOf(-45f, 45f)" in overlay))
        self.assertTrue(("actionAngles = MENU_ACTION_ANGLES" in overlay))
        self.assertTrue(("RadialMenuGeometry.fanPositions(" in menuFactory))
        self.assertTrue(("MENU_ACTION_SIZE_DP = 60" in overlay))
        self.assertFalse(("ic_floating_hierarchy" in createMenu))
        self.assertFalse(("ic_floating_clear" in createMenu))
        self.assertFalse(("ic_floating_close" in createMenu))
        self.assertFalse(("ic_floating_more" in createMenu))


class FloatingLauncherOwnerBoundaryTest(unittest.TestCase):
    # FloatingActionEntryPointBoundaryTest#floatingLauncherStillOwnsItsWindowAndTouchLifecycle
    def test_floatingLauncherStillOwnsItsWindowAndTouchLifecycle(self):
        overlay = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/MonitorOverlay.kt").read_text(encoding="utf-8")
        config = (ROOT / "app/src/main/java/com/freedom/ui/config/ConfigPanel.kt").read_text(encoding="utf-8")
        self.assertTrue("浮动按钮" in config)
        self.assertTrue("R.drawable.ic_floating_launcher" in overlay)
        self.assertTrue("setOnClickListener { handleLauncherClick(context, it) }" in overlay)
        self.assertTrue("ViewConfiguration.getDoubleTapTimeout()" in overlay)
        self.assertTrue("stopRunFromFloatingButton(context)" in overlay)
        self.assertTrue("returnToMainConfiguration(app)" in overlay)
        self.assertTrue("private fun handleLauncherTouch(context: Context, view: View, event: MotionEvent)" in overlay)
        self.assertTrue("private fun snapToNearestEdge(context: Context)" in overlay)
        self.assertTrue("RunSessionCommandUseCase(state, onDiagnostic = state::addLog).requestStop()" in overlay)
        self.assertTrue("FloatingButtonPlacement.menuOrigin" in overlay)
        self.assertTrue("Failed to show radial action menu" in overlay)
        self.assertTrue("WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS" in overlay)
        self.assertTrue("view.animate()" in overlay)


class HistoricalArchitectureA05BoundaryTest(unittest.TestCase):
    # ArchitectureBoundaryTest#pageSelectedBrowseStartupDoesNotPublishPreparationWhileWorkflowIsIdle
    def test_pageSelectedBrowseStartupDoesNotPublishPreparationWhileWorkflowIsIdle(self):
        source = (ROOT / "app/src/main/java/com/freedom/adapters/runtime/android/AccountBrowseModeRuntimeAdapter.kt").read_text(encoding="utf-8")
        start = source.split("override fun onRunStarted(taskId: String, retry: Boolean): Boolean", 1)[-1].split("override fun saveProgressBeforeExit(", 1)[0]
        retry = start.split("if (retry) {", 1)[-1].split("taskExecutionController.beginRun(", 1)[0]
        self.assertTrue(("require(taskId == TASK_ID)" in start))
        self.assertTrue(("ensureTaskOwnership(" in retry))
        self.assertTrue(("if (workflow().phase == AccountBrowsePhase.IDLE) workflow().startIfIdle()" in retry))
        self.assertTrue(("return workflow().phase != AccountBrowsePhase.IDLE" in retry))
        self.assertFalse(("restoreRecoveryAfterServiceReconnect()" in retry))
        self.assertFalse(("beginRun(" in retry))
        self.assertTrue(("return workflow().phase != AccountBrowsePhase.IDLE" in start.split("taskExecutionController.beginRun(", 1)[-1]))
        self.assertFalse(("override fun onPageRuntimeStarted(" in source))
        self.assertFalse(("override fun onPageRuntimePreparationRetry(" in source))

    # ArchitectureBoundaryTest#ordinaryPagePauseDoesNotInvokeServiceInterruptionOrUserStop
    def test_ordinaryPagePauseDoesNotInvokeServiceInterruptionOrUserStop(self):
        browse = (ROOT / "app/src/main/java/com/freedom/adapters/runtime/android/AccountBrowseModeRuntimeAdapter.kt").read_text(encoding="utf-8")
        ai = (ROOT / "app/src/main/java/com/freedom/adapters/runtime/android/AiReplyModeRuntimeAdapter.kt").read_text(encoding="utf-8")
        for source in [browse, ai]:
            pause = source.split("override fun onRunPaused(", 1)[-1].split("override fun onRunStopped(", 1)[0]
            self.assertFalse(("onAccessibilityServiceDisconnected(" in pause))
            self.assertFalse(("persistCheckpointBeforeServiceInterruption(" in pause))
            self.assertFalse(("clearRecoverySchedulesAfterRunStop(" in pause))
            self.assertTrue(("awaitingServiceReconnect = false" in pause))
        self.assertTrue(("workflow().suspendForPageExit()" in browse.split("override fun onRunPaused(", 1)[-1].split("override fun onRunStopped(", 1)[0]))
        self.assertTrue(("preservePendingRecovery = false" in ai.split("override fun onRunPaused(", 1)[-1].split("override fun onRunStopped(", 1)[0]))


class HistoricalAdapterA05BoundaryTest(unittest.TestCase):
    def test_profile_scroll_callbacks_preserve_both_transaction_owners_before_settlement(self):
        # A05 structural wiring check, not an Android gesture execution test.
        adapter = (ROOT / "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt").read_text(encoding="utf-8") + "\n" + (ROOT / "app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsWorkflow.kt").read_text(encoding="utf-8")
        transaction = (ROOT / "app/src/main/java/com/freedom/adapters/social/momo/shared/profile/MomoIdentityProfileTransaction.kt").read_text(encoding="utf-8")
        def body(start, end):
            self.assertIn(start, adapter)
            masked = guard.mask_kotlin_non_code(adapter)
            start_at = masked.index(start) + len(start)
            opening = masked.index("{", start_at)
            depth = 1
            for index in range(opening + 1, len(masked)):
                if masked[index] == "{":
                    depth += 1
                elif masked[index] == "}":
                    depth -= 1
                    if depth == 0:
                        if end is not None:
                            self.assertGreater(adapter.find(end, index), index)
                        return adapter[opening + 1:index]
            self.fail("Unclosed function body for " + start)
        greeting = body("internal fun inspectPendingSayHiAvatarProfile(", "internal fun returnFromSayHiIdentityProfile(")
        self.assertIn("sayHiRunGenerationGuard.capture()", greeting)
        self.assertIn("sayHiRunGenerationGuard.isCurrent(callbackGeneration)", greeting)
        self.assertIn("sayHiSelectedGreeting?.rowKey == selected.rowKey", greeting)
        self.assertIn("advanceIdentityProfileCapture(", greeting)
        self.assertIn("capture = greetingProfile", greeting)
        self.assertIn("isScrollCurrent = { visitCurrent() && sayHiReadOnlyStage == SayHiReadOnlyStage.PROFILE_SCROLL_PENDING }", greeting)
        private = body("private fun inspectPendingInboxIdentityCapture(", "private fun submitInboxIdentityProfileBack(")
        self.assertIn("sessionComponents.inboxIdentity.pendingInboxIdentityCapture === pending", private)
        self.assertIn("pending.stage == InboxIdentityCaptureStage.WAITING_PROFILE", private)
        self.assertIn("advanceIdentityProfileCapture(", private)
        self.assertIn("capture = pending", private)
        self.assertIn("isScrollCurrent = ::visitCurrent", private)
        self.assertIn("identityChildCurrent(pending.anchor)", private)
        shared = transaction.split("fun advanceIdentityProfileCapture(", 1)[1].split("fun isIdentityProfileActionWindow(", 1)[0]
        self.assertLess(shared.index("capture.reserveProfileScroll(request.id, tree.window"), shared.index("executeIdentityProfileScroll("))
        self.assertIn("executeIdentityProfileScroll(taskId, request, capture, isScrollCurrent, onScrollSettled)", shared)
        self.assertEqual(0, adapter.count("private fun advanceIdentityProfileCapture("))
        self.assertEqual(1, transaction.count("fun advanceIdentityProfileCapture("))
        self.assertNotIn("private fun dispatchSayHiProfileIdentityScroll(", adapter)
        self.assertNotIn("private fun dispatchInboxProfileIdentityScroll(", adapter)
        settle = transaction.split("fun executeIdentityProfileScroll(", 1)[1].split("fun executeIdentityGesture(", 1)[0]
        self.assertLess(settle.index("isVisitCurrent() && capture.profileScrollRequestId == request.id"),
                        settle.index("if (!isVisitCurrent() || !capture.settleProfileScroll("))
        self.assertLess(settle.index("capture.settleProfileScroll("), settle.index("if (isVisitCurrent()) onSettled()"))
        terminal = transaction.split("fun executeIdentityGesture(", 1)[1].split("fun recordIdentityAvatarResult(", 1)[0]
        self.assertLess(terminal.index("if (!isCurrent() || !terminal.compareAndSet(false, true) || !isCurrent()) return"),
                        terminal.index("onOutcome(outcome, reason, dispatchObserved.get(), deferred)"))
        self.assertIn("if (result.commandId != request.id) return", terminal)
        reset = body("internal fun resetReceivedGreetingsRunState(", None)
        self.assertLess(reset.index("sayHiRunGenerationGuard.invalidatePreviousRun()"), reset.index("clearSayHiSelectedGreeting()"))
        clear = body("internal fun clearSayHiSelectedGreeting(", "internal fun returnFromUnverifiedSayHiDetailNavigation(")
        self.assertIn("greetingProfile.resetProfileCapture()", clear)
        components = (ROOT / "app/src/main/java/com/freedom/adapters/social/momo/shared/profile/MomoProfileCapture.kt").read_text(encoding="utf-8")
        profile_reset = components.split("fun resetProfileCapture() {", 1)[1].split("\n    }", 1)[0]
        self.assertIn("activeScroll = null", profile_reset)
        self.assertIn("scrollOutcome = null", profile_reset)
        self.assertIn("profileDeferredRetryGate.reset()", profile_reset)
        self.assertIn("profileBackRetryGate.reset()", profile_reset)
        inbox_owner = (ROOT / "app/src/main/java/com/freedom/adapters/social/momo/shared/profile/MomoInboxIdentityCaptureState.kt").read_text(encoding="utf-8")
        inbox_reset = inbox_owner.split("fun resetForRun() {", 1)[1].split("\n    }", 1)[0]
        self.assertIn("pendingInboxIdentityCapture = null", inbox_reset)

    # ArchitectureBoundaryTest#serviceDelegatesConnectionRecoveryAndReceiverRegistrationLifecycle
    def test_serviceDelegatesConnectionRecoveryAndReceiverRegistrationLifecycle(self):
        service = (ROOT / "app/src/main/java/com/freedom/accessibility/FreedomAccessibilityService.kt").read_text(encoding="utf-8")
        recovery = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityServiceRecoveryCoordinator.kt")
        receiverRegistry = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidServiceReceiverRegistry.kt")
        self.assertTrue(recovery.is_file(), "A dedicated service recovery coordinator is required")
        self.assertTrue(receiverRegistry.is_file(), "A dedicated Service receiver registry is required")
        self.assertTrue(("serviceRecoveryCoordinator.onServiceConnected()" in service), "Service must invoke recovery from the system connection callback")
        self.assertTrue(("serviceReceiverRegistry.register(\n            targetChangedReceiver" in service), "Service must register its target receiver through the registry")
        self.assertTrue(("serviceReceiverRegistry.register(gestureCalibrationController.receiver" in service), "Service must register calibration receiver through the registry")
        self.assertTrue(("serviceReceiverRegistry.unregisterAll()" in service), "Service must unregister all owned receivers during destruction")
        self.assertFalse(any(item in service for item in [ "targetReceiverRegistered", "refreshReceiverRegistered", "gestureCalibrationReceiverRegistered" ]), "Per-receiver registration booleans must be removed")
        self.assertFalse(("postDelayed({" in service), "Service must not retain the 500ms recovery callback implementation")
        recoverySource = recovery.read_text(encoding="utf-8")
        self.assertTrue(("KEEP_ALIVE_START_DELAY_MS = 500L" in recoverySource), "Recovery delay must remain 500ms")
        self.assertTrue(("fun onServiceDestroyed()" in recoverySource) and ("cancelPendingKeepAliveStart()" in recoverySource), "Recovery must cancel pending work on Service destruction")
        self.assertTrue(("host.isRunRequested() && host.isKeepAliveEnabled()" in recoverySource), "Delayed recovery must recheck the run request")
        self.assertTrue(("host.isOverlayEnabled() && host.isFloatingLogEnabled() && host.canDrawOverlays()" in recoverySource), "Overlay permission must guard only the optional overlay display")
        self.assertFalse(("host.isFloatingLogEnabled() &&\n                host.canDrawOverlays()" in recoverySource), "Delayed keep-alive must not depend on optional overlay permission")
        registrySource = receiverRegistry.read_text(encoding="utf-8")
        self.assertTrue(("it === receiver" in registrySource), "Registry must prevent duplicate receiver registration by identity")
        self.assertTrue(("runCatching { unregisterReceiver(receiver) }" in registrySource), "Registry must isolate unregister failures")

class PageDrivenRunAuthorizationBoundaryTest(unittest.TestCase):
    # ArchitectureBoundaryTest#pageDrivenRuntimeNeverReadsOrWritesLegacyModePreferences
    def test_pageDrivenRuntimeNeverReadsOrWritesLegacyModePreferences(self):
        base = ROOT / "app/src/main/java/com/freedom"
        command = (base / "application/runtime/RunSessionCommandUseCase.kt").read_text(encoding="utf-8")
        coordinator = (base / "application/runtime/RunSessionCoordinator.kt").read_text(encoding="utf-8")
        repository = (base / "data/MonitorStoreRepository.kt").read_text(encoding="utf-8")
        store = (base / "data/MonitorStore.kt").read_text(encoding="utf-8")
        migration = (base / "data/RunModePreferences.kt").read_text(encoding="utf-8")
        runState = (ROOT / "core/src/main/kotlin/com/freedom/core/runtime/RunStatePorts.kt").read_text(encoding="utf-8")
        recovery = (base / "adapters/accessibility/android/AndroidAccessibilityServiceRecoveryCoordinator.kt").read_text(encoding="utf-8")
        self.assertTrue("fun requestStart(): Boolean" in command and "return state.setRunRequested(true)" in command)
        self.assertFalse(any(x in runState for x in ("activeMode(", "setActiveMode(", "RunModeSelectionSource")))
        self.assertFalse(any(x in coordinator for x in ("state.activeMode(", "observedMode", "pageRoutedMode", "resolveActiveModeForRestore", "onObserveCurrentPage == null")))
        self.assertNotIn("fun markPageRuntimeReady(runGeneration: Long)", coordinator)
        self.assertFalse(any(x in recovery for x in ("resolveActiveModeForRestore", "pageDriven: Boolean", "restoredRunMode")))
        self.assertTrue("LegacyRunModeMigration.removeObsoleteSelection(appContext)" in repository and "MonitorStore.removeObsoleteRunMode(appContext)" in repository)
        self.assertTrue('.remove("keep_account_mode_enabled")' in migration and '.remove("ai_reply_mode_enabled")' in migration)
        self.assertFalse(".getBoolean(" in migration or ".putBoolean(" in migration)
        self.assertTrue(".remove(LEGACY_ACTIVE_RUN_MODE)" in store and "getString(LEGACY_ACTIVE_RUN_MODE" not in store and "putString(LEGACY_ACTIVE_RUN_MODE" not in store)
        self.assertTrue('KEY_RUNNING = "monitor_running"' in store and "putBoolean(KEY_RUNNING, running)" in store)


class SchedulerRejectionBoundaryTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.recovery_code = dict(guard.kotlin_test_baseline())

    def test_android_handler_rejection_is_explicit_and_existing_owners_clear_handles(self):
        handler = (ROOT / "app/src/main/java/com/freedom/adapters/runtime/android/HandlerTaskScheduler.kt").read_text(encoding="utf-8")
        browse = (ROOT / "business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseScheduler.kt").read_text(encoding="utf-8")
        preview = (ROOT / "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidMonitorPreviewScheduler.kt").read_text(encoding="utf-8")
        debouncer = (ROOT / "core/src/main/kotlin/com/freedom/core/runtime/EventAssistedDebouncer.kt").read_text(encoding="utf-8")
        reader = (ROOT / READ_OWNER).read_text(encoding="utf-8")
        self.assertIn("if (!handler.postDelayed(", handler)
        self.assertIn("throw RejectedExecutionException(", handler)
        rejection = browse.split('trace("SCHEDULE_REJECTED", "SCHEDULER_EXCEPTION")', 1)[1].split("throw error", 1)[0]
        for token in ("activeTrace = null", "activeToken = null", "scheduledTask = null", "pending = false"):
            self.assertIn(token, rejection)
        self.assertLess(preview.index("pendingTask?.cancel()"), preview.index("pendingTask = null"))
        self.assertIn("catch (error: Throwable)", debouncer)
        self.assertIn("firstSignalAtMillis = null", debouncer)
        self.assertIn('trace("SCHEDULE_REJECTED", "READ_TIMEOUT_NOT_ARMED")', reader)
        self.assertIn('trace("SCHEDULE_REJECTED", "CALLBACK_DELIVERY_NOT_QUEUED")', reader)
        self.assertIn("messagePort.invalidateOcrRecognitionReuse()", reader)

    def test_rejected_read_schedule_cleanup_is_an_independent_guard(self):
        coordinator_path = READ_OWNER
        source = self.recovery_code[coordinator_path]
        code = dict(self.recovery_code)
        before, schedule = source.split("val scheduledTimeout = try", 1)
        schedule, after = schedule.split("timeoutTask = scheduledTimeout", 1)
        accepted, rejected = schedule.split("} catch (_: Throwable) {", 1)
        rejected = rejected.replace("requestGeneration += 1L", "requestGeneration = requestGeneration", 1)
        code[coordinator_path] = before + "val scheduledTimeout = try" + accepted + \
            "} catch (_: Throwable) {" + rejected + "timeoutTask = scheduledTimeout" + after
        self.assertTrue(any("rejected timeout" in issue
                            for issue in guard.ocr_recovery_boundary_violations(code)))


class NearbyOwnershipAndTouchBoundaryTest(unittest.TestCase):
    def test_touch_pauses_actions_without_revoking_owned_child_route(self):
        source = (ROOT / "app/src/main/java/com/freedom/adapters/runtime/android/NearbyBrowseModeRuntimeAdapter.kt").read_text(encoding="utf-8")
        child = source.split("fun ownsChild(", 1)[1].split("fun permitsCommand(", 1)[0]
        child_owner, recovery_owner = child.split("fun ownsRecoveryWindow(", 1)
        self.assertIn("execution.owns(NEARBY_BROWSE_TASK) && runtime.ownsChild(snapshot)", child_owner)
        self.assertIn("execution.owns(NEARBY_BROWSE_TASK) && runtime.ownsRecoveryWindow(window)", recovery_owner)
        self.assertNotIn("isTouchActive()", child)
        self.assertIn("private fun canWrite() = execution.owns(NEARBY_BROWSE_TASK) && isReady() && !isTouchActive()", source)
        self.assertIn("if (!canWrite() || !accessibilityGateway.isWindowCurrent(action.window))", source)
        self.assertIn("current() && canWrite() && accessibilityGateway.isWindowCurrent(action.window)", source)


class ModeRuntimeReconnectOwnershipTest(unittest.TestCase):
    def test_run_session_is_the_only_service_connect_entry_and_page_restart_keeps_recovery(self):
        root = (ROOT / "app/src/main/java/com/freedom/app/AppCompositionRoot.kt").read_text(encoding="utf-8")
        coordinator = (ROOT / "app/src/main/java/com/freedom/application/runtime/RunSessionCoordinator.kt").read_text(encoding="utf-8")
        port = (ROOT / "core/src/main/kotlin/com/freedom/core/runtime/ModeRuntimePort.kt").read_text(encoding="utf-8")
        adapters = [
            ROOT / "app/src/main/java/com/freedom/adapters/runtime/android/AiReplyModeRuntimeAdapter.kt",
            ROOT / "app/src/main/java/com/freedom/adapters/runtime/android/AccountBrowseModeRuntimeAdapter.kt",
            ROOT / "app/src/main/java/com/freedom/adapters/runtime/android/NearbyBrowseModeRuntimeAdapter.kt",
        ]
        self.assertIn("override fun connectRuntime() = runSessionCoordinator.onAccessibilityServiceConnected()", root)
        self.assertNotIn("fun onAccessibilityServiceConnected()", port)
        self.assertIn("fun onAccessibilityServiceDisconnected()", port)
        for path in adapters:
            self.assertNotIn("override fun onAccessibilityServiceConnected()", path.read_text(encoding="utf-8"))
        connect = coordinator.split("fun onAccessibilityServiceConnected()", 1)[1].split(
            "fun onAccessibilityServiceDisconnected()", 1
        )[0]
        self.assertIn("synchronizeRunRequest()", connect)
        self.assertIn("onObserveCurrentPage.invoke()", connect)
        self.assertNotIn("onAccessibilityServiceConnected()", connect)
        disconnect = coordinator.split("fun onAccessibilityServiceDisconnected()", 1)[1].split(
            "fun routePageTask(", 1
        )[0]
        self.assertIn("it.onAccessibilityServiceDisconnected()", disconnect)
        ai = adapters[0].read_text(encoding="utf-8")
        account = adapters[1].read_text(encoding="utf-8")
        self.assertIn("runtime().preparePageSelectedStartup(taskId, resumeInterruptedRun)", ai)
        self.assertIn("workflow().restoreRecoveryAfterServiceReconnect()", account)
