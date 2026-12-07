"""A07: AI decisions, business policies and message admission boundaries.

Migrated active tests from the frozen PP-DEV baseline.
Original tests remain active until the verified cutover.
"""
import re
import subprocess
import unittest
from pathlib import Path

from tools.architecture.verify_boundaries import mask_kotlin_non_code

ROOT = Path(__file__).resolve().parents[2]

def code(path: str) -> str:
    source = (ROOT / path).read_text(encoding="utf-8")
    return re.sub(r"/\*[\s\S]*?\*/|//[^\n]*|\"(?:\\.|[^\"\\])*\"", "", source)



AI = "business/src/main/kotlin/com/freedom/features/aireply/ai/AiDecisionGateway.kt"
POLICY = "business/src/main/kotlin/com/freedom/features/aireply/policy/TaskPolicy.kt"
REGISTRY = "business/src/main/kotlin/com/freedom/features/aireply/policy/PolicyRegistry.kt"


def code_only(text: str) -> str:
    return re.sub(r"/\*[\s\S]*?\*/|//[^\n]*|\"(?:\\.|[^\"\\])*\"",
                  "", text)



POLICY_ROOT = "business/src/main/kotlin/com/freedom/features/aireply/policy/"
GREETING_POLICY = "business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/policy/ReceivedGreetingsPolicy.kt"
APP = "app/src/main/java/com/freedom/app/AppCompositionRoot.kt"

def strip_noncode(text: str) -> str:
    return re.sub(r'"""[\s\S]*?"""|/\*[\s\S]*?\*/|//[^\n]*|"(?:\\.|[^"\\])*"', "", text)


BUSINESS = "business/src/main/kotlin/com/freedom/features/aireply/"

def noncode_removed(text: str) -> str:
    return re.sub(r'"""[\s\S]*?"""|/\*[\s\S]*?\*/|//[^\n]*|"(?:\\.|[^"\\])*"', "", text)


DRAFT_AI_ROOT = ROOT / "business/src/main/kotlin/com/freedom/features/aireply"


ADAPTER = ROOT / "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt"
MODEL = ROOT / "business/src/main/kotlin/com/freedom/features/aireply/domain/message/ChatMessage.kt"
ROW_CANDIDATE_POLICY = ROOT / "app/src/main/java/com/freedom/adapters/social/momo/MomoChatRowCandidatePolicy.kt"
INDEX = ROOT / "business/src/main/kotlin/com/freedom/features/aireply/domain/message/ChatMessageObservationIndex.kt"

RETIRED = re.compile(r"ChatMessageRowKind\s*\.\s*(SYSTEM_NOTICE|SYSTEM_CARD|TIME_SEPARATOR)\b|"
                     r"ChatMessageRowReason\s*\.\s*(NOTICE_LAYOUT|SYSTEM_CARD_LAYOUT|TIMESTAMP_LAYOUT)\b|"
                     r"\bisObservedAuxiliaryFeedCard\s*\(")

class AiDecisionGatewayWiringTest(unittest.TestCase):
    def test_draft_coordinator_depends_on_gateway_not_engine_or_transport(self):
        source = code("business/src/main/kotlin/com/freedom/features/aireply/shared/reply/AiReplyDraftCoordinator.kt")
        self.assertIn("private val createGateway:", source)
        self.assertIn("createGatewayForOrigin(configuration, cycleOrigin).decide(", source)
        self.assertIn("{ configuration, _ -> createGateway(configuration) }", source)
        self.assertIn("requestTrace.beginLocked(requestId, policy.taskId, requestGeneration, cycleOrigin)", source)
        self.assertIn("ModelDecisionRequest(", source)
        self.assertNotIn("AiReplyDecisionEngine(", source)
        self.assertNotIn("createProvider(", source)
        self.assertNotIn("AiModelTransport(", source)

    def test_application_uses_one_gateway_factory_and_distinct_business_identities(self):
        source = code("app/src/main/java/com/freedom/app/AppCompositionRoot.kt")
        self.assertEqual(1, len(re.findall(r"createGateway\s*=", source)))
        self.assertIn("EngineBackedAiDecisionGateway(", source)
        self.assertIn("policyRegistry = root.aiReplyPolicyRegistry", source)
        self.assertIn("taskId = privatePolicy.taskId", source)
        self.assertIn("taskId = greetingPolicy.taskId", source)

    def test_gateway_does_not_gain_ui_or_second_provider_implementation(self):
        source = code("business/src/main/kotlin/com/freedom/features/aireply/ai/EngineBackedAiDecisionGateway.kt")
        self.assertIn("AiReplyDecisionEngine(", source)
        self.assertIn("return engine.decide(", source)
        self.assertNotRegex(source, r"\b(?:sendDraft|dispatchGesture|navigateBack|readRecentMessages|"
                                    r"writeDraft|performAction)\s*\(")
        self.assertNotIn("AiModelTransport(", source)

class AiDecisionPolicyContractsBoundaryTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.sources = {}
        for path in (AI, POLICY, REGISTRY):
            cls.sources[path] = (ROOT / path).read_text(encoding="utf-8")

    def test_contracts_remain_in_business_and_never_depend_on_platform_adapters(self):
        forbidden = (
            r"\bimport\s+android(?:x)?\.",
            r"\bimport\s+com\.freedom\.(?:adapters|data|application|accessibility|ui)\.",
            r"\b(?:dispatchGesture|executeGesture|performAction|navigateBackToSessionList|"
            r"sendDraft|persistChatSample|setText|onAccessibilityEvent)\s*\(",
            r"\b(?:AccessibilityService|AccessibilityNodeInfo|ChatPageSnapshot|"
            r"GestureApi|TaskCoordinator|UnifiedRecoveryTransactionManager)\b",
        )
        for path, source in self.sources.items():
            with self.subTest(path=path):
                code = code_only(source)
                for rule in forbidden:
                    self.assertNotRegex(code, rule)

    def test_gateway_reuses_existing_model_outcome_without_second_transport(self):
        gateway = code_only(self.sources[AI])
        self.assertRegex(gateway, r"\binterface\s+AiDecisionGateway\b")
        self.assertRegex(gateway, r"\bfun\s+decide\s*\(")
        self.assertIn("typealias ModelDecisionOutcome = AiReplyEvaluation", gateway)
        self.assertNotRegex(gateway, r"\b(?:interface|class)\s+AiModelTransport\b")
        self.assertNotRegex(gateway, r"\b(?:DeepSeekAiModelTransport|OpenAiCompatibleAiModelTransport)\b")

    def test_policy_is_declarative_and_registry_returns_nullable_unknown(self):
        policy = code_only(self.sources[POLICY])
        registry = code_only(self.sources[REGISTRY])
        for declaration in ("TaskPolicy", "ContextPolicy"):
            self.assertIn(declaration, policy)
        for declaration in ("TaskTriggerEvidence", "TaskPerceptionConfig", "TaskFailure",
                            "TaskRecoveryDirective"):
            self.assertNotIn(declaration, policy)
        for function in ("contextPolicy", "modelContract"):
            self.assertRegex(policy, r"\bfun\s+" + function + r"\s*\(")
        for function in ("evaluateTrigger", "perceptionConfig", "recoveryDirective"):
            self.assertNotRegex(policy, r"\bfun\s+" + function + r"\s*\(")
        self.assertRegex(registry, r"\binterface\s+PolicyRegistry\b")
        self.assertRegex(registry, r"\bfun\s+resolve\(taskId:\s*String\):\s*TaskPolicy\?")

class AiReplyBusinessPoliciesBoundaryTest(unittest.TestCase):
    def test_separate_policies_declare_distinct_history_scope_but_same_model_contract(self):
        greetings = (ROOT / GREETING_POLICY).read_text(encoding="utf-8")
        private = (ROOT / (POLICY_ROOT + "PrivateMessagesPolicy.kt")).read_text(encoding="utf-8")
        defaults = (ROOT / (POLICY_ROOT + "AiReplyTaskPolicyDefaults.kt")).read_text(encoding="utf-8")
        self.assertIn("ContextPolicy(ModelContextScope.CURRENT_WINDOW_ONLY)", defaults)
        self.assertIn("ContextPolicy(ModelContextScope.VERIFIED_HISTORY_WITH_CURRENT_WINDOW)", defaults)
        self.assertIn("AiReplyTaskPolicyDefaults.receivedGreetingsContext", greetings)
        self.assertIn("AiReplyTaskPolicyDefaults.privateMessagesContext", private)
        for source in (greetings, private):
            self.assertIn(": TaskPolicy", source)
            self.assertIn("AiReplyModelContracts.currentOutput()", source)

    def test_composition_uses_strategies_for_private_identity_and_draft_history(self):
        app = (ROOT / APP).read_text(encoding="utf-8")
        preload = app.split("prepareDraftHistory = { identity, snapshot, context ->", 1)[1].split(
            "onDraftConversationObserved = {", 1)[0]
        private = app.split("onDraftConversationObserved = {", 1)[1].split(
            "onGreetingDraftConversationObserved = {", 1)[0]
        greeting = app.split("onGreetingDraftConversationObserved = {", 1)[1].split(
            "verifyGreetingPreSendModelFailure = {", 1)[0]
        self.assertIn("root.aiReplyPolicyRegistry.resolve(AiDecisionTaskIds.PRIVATE_MESSAGES)", preload)
        self.assertIn("root.aiReplyPolicyRegistry.resolve(AiDecisionTaskIds.PRIVATE_MESSAGES)", private)
        self.assertIn("privatePolicy.contextPolicy().verifiedHistoryIdentity(identity)", preload)
        self.assertIn("privatePolicy.contextPolicy().verifiedHistoryIdentity(identity)", private)
        self.assertIn("draftHistoryPreload.prepare(verifiedIdentity, snapshot.chatTitleText, context)", preload)
        self.assertIn("privatePolicy.contextPolicy().selectHistory(history)", private)
        for token in ("visitToken = visitToken",
                      "runGeneration = runSessionCoordinator.currentRunGeneration()",
                      "taskId = privatePolicy.taskId",
                      "windowSessionKey = batch.windowSessionKey"):
            self.assertIn(token, private)
        self.assertIn("root.aiReplyPolicyRegistry.resolve(AiDecisionTaskIds.RECEIVED_GREETINGS)", greeting)
        self.assertIn("greetingPolicy.contextPolicy().selectHistory(null)", greeting)
        self.assertNotIn("loadDraftHistory(", greeting)
        self.assertNotIn("ContactHistoryResolver(", greeting)
        self.assertIn("taskId = privatePolicy.taskId", private)
        self.assertIn("taskId = greetingPolicy.taskId", greeting)

    def test_policies_cannot_take_over_page_read_ocr_gestures_or_send(self):
        for path in (GREETING_POLICY, POLICY_ROOT + "PrivateMessagesPolicy.kt", POLICY_ROOT + "AiReplyTaskPolicyDefaults.kt"):
            source = strip_noncode((ROOT / path).read_text(encoding="utf-8"))
            name = Path(path).name
            with self.subTest(name=name):
                self.assertNotRegex(source, r"\bimport\s+(?:android|androidx|com\.freedom\.adapters|com\.freedom\.data)\.")
                self.assertNotRegex(source, r"\b(?:dispatchGesture|performAction|sendDraft|writeDraft|"
                                            r"readRecentMessages|persistChatSample|schedule|claimOwnership)\s*\(")
                self.assertNotRegex(source, r"\b(?:ChatPagePort|ChatMessagePort|GestureApi|"
                                            r"TaskCoordinator|UnifiedRecoveryTransactionManager)\b")

class AiReplyPolicyRegistryWiringTest(unittest.TestCase):
    def test_registry_is_closed_to_unknown_task_ids(self):
        registry = (ROOT / (BUSINESS + "policy/AiReplyPolicyRegistry.kt")).read_text(encoding="utf-8")
        self.assertIn("object AiReplyPolicyRegistry : PolicyRegistry", registry)
        self.assertIn("ReceivedGreetingsPolicy.taskId -> ReceivedGreetingsPolicy", registry)
        self.assertIn("PrivateMessagesPolicy.taskId -> PrivateMessagesPolicy", registry)
        self.assertIn("else -> null", registry)
        self.assertNotRegex(noncode_removed(registry), r"\b(?:claimOwnership|sendDraft|dispatchGesture|readRecentMessages)\s*\(")

    def test_root_shares_one_registry_with_both_callbacks_and_model_path(self):
        root = (ROOT / APP).read_text(encoding="utf-8")
        self.assertIn("val aiReplyPolicyRegistry: PolicyRegistry = AiReplyPolicyRegistry", root)
        self.assertIn("policyRegistry = root.aiReplyPolicyRegistry", root)
        registry_calls = mask_kotlin_non_code(root)
        resolve = r"\broot\s*\.\s*aiReplyPolicyRegistry\s*\.\s*resolve\s*\(\s*AiDecisionTaskIds\s*\.\s*"
        self.assertEqual(2, len(re.findall(resolve + r"PRIVATE_MESSAGES\s*\)", registry_calls)))
        self.assertEqual(1, len(re.findall(resolve + r"RECEIVED_GREETINGS\s*\)", registry_calls)))
        self.assertNotIn("PrivateMessagesPolicy.contextPolicy()", root)
        self.assertNotIn("ReceivedGreetingsPolicy.contextPolicy()", root)
        self.assertIn("onDraftConversationObserved = {", root)
        self.assertIn("onGreetingDraftConversationObserved = {", root)

    def test_draft_requests_are_admitted_by_registry_and_retry_keeps_source_policy(self):
        coordinator = (ROOT / (BUSINESS + "shared/reply/AiReplyDraftCoordinator.kt")).read_text(encoding="utf-8")
        self.assertGreaterEqual(coordinator.count("policyRegistry.resolve(taskId)?.takeIf { it.taskId == taskId }"), 2)
        self.assertIn("policy.contextPolicy().selectHistory(history)", coordinator)
        self.assertIn("outputContract = policy.modelContract()", coordinator)
        self.assertIn("taskId = policy.taskId", coordinator)
        self.assertIn("policy, contextScope, emptyRetryAttempt + 1", coordinator)
        self.assertNotIn("AiReplyDecisionEngine(", coordinator)
        self.assertNotIn("outputContract = AiReplyModelContracts.currentOutput()", coordinator)

class ReplyOriginPolicyBoundaryTest(unittest.TestCase):
    def test_reply_origin_policy_routes_existing_evidence_sources(self):
        private_policy = code("business/src/main/kotlin/com/freedom/features/aireply/policy/PrivateMessagesPolicy.kt")
        greeting_policy = code(GREETING_POLICY)
        task_policy = code("business/src/main/kotlin/com/freedom/features/aireply/policy/TaskPolicy.kt")
        reply_origin = code("business/src/main/kotlin/com/freedom/features/aireply/shared/reply/ReplyOriginPolicy.kt")
        coordinator = code("business/src/main/kotlin/com/freedom/features/aireply/shared/reply/AiReplyDraftCoordinator.kt")
        root = code("app/src/main/java/com/freedom/app/AppCompositionRoot.kt")
        self.assertIn("ReplyOriginPolicy.ORIGINAL_VISIT_LINK", private_policy)
        self.assertIn("ReplyOriginPolicy.BOUND_SOURCE_HASH", greeting_policy)
        self.assertIn("enum class ReplyOriginPolicy", reply_origin)
        self.assertIn("import com.freedom.features.aireply.shared.reply.ReplyOriginPolicy", task_policy)
        self.assertIn("policyRegistry.resolve(it)?.takeIf { policy -> policy.taskId == it }?.replyOriginPolicy", coordinator)
        self.assertIn("capturePreSendOutgoingKeys = { originPolicy, target ->", root)
        self.assertIn("captureGreetingPreSendOutgoingKeys(target.windowSessionKey)", root)
        self.assertIn("capturePrivatePreSendOutgoingKeys(target.windowSessionKey)", root)
        self.assertNotIn("captureGreetingPreSendOutgoingKeys: (ChatDraftInputTarget)", coordinator)
        self.assertNotIn("capturePrivatePreSendOutgoingKeys: (ChatDraftInputTarget)", coordinator)
        self.assertNotIn("receivedgreetings.GreetingReplySource", coordinator)
        self.assertIn("ReplySourceEvidence?", coordinator)
        evidence = code("business/src/main/kotlin/com/freedom/features/aireply/shared/reply/ReplySourceEvidence.kt")
        greeting_source = code("business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/GreetingReplySource.kt")
        self.assertIn("data class ReplySourceEvidence(val sourceHash: String)", evidence)
        self.assertIn("ReplySourceEvidence.greetingHash(rowKeyHash, platformContactId)", greeting_source)
        self.assertIn("source?.sourceHash", coordinator)
        history = coordinator.split("private fun historicalOwnerMatches(", 1)[1].split("private fun holdHistoricalRead(", 1)[0]
        self.assertIn("policyRegistry.resolve(id)", history)
        self.assertNotIn("when (taskId)", history)


class DraftReadBoundaryTest(unittest.TestCase):
    def test_draft_consumes_effective_sequence_not_platform_classification(self):
        source = (DRAFT_AI_ROOT / "ai/VisibleDraftContext.kt").read_text(encoding="utf-8")
        for token in ("batch.effectiveMessagesBottomToTop", "batch.isLatestEffectiveMessage(",
                      "batch.areConsecutiveEffectiveMessages(", "batch.hasCompleteEffectiveMessageSequence()",
                      "AiSafeConversationText.visible(", "AiSafeConversationText.diagnosticRejectionReason("):
            self.assertIn(token, source)
        for token in ("AccessibilityNodeInfo", "android.view", "MomoChat", "message_root",
                      "message_tv_", "ChatMessageRowKind.", "ChatMessageRowReason.", "dispatchGesture("):
            self.assertNotIn(token, source)

    def test_recovery_proof_is_not_send_or_return_authority(self):
        source = (DRAFT_AI_ROOT / "ai/VisibleDraftContext.kt").read_text(encoding="utf-8")
        coordinator = (DRAFT_AI_ROOT / "PrivateMessagesTraversalTaskExecutor.kt").read_text(encoding="utf-8")
        runtime = (DRAFT_AI_ROOT / "AiReplyObservationRuntime.kt").read_text(encoding="utf-8")
        self.assertIn("observedBatch === batch", source)
        self.assertIn("val key = VisibleDraftContext.stableVisualDeferralKey(batch, admission)", coordinator)
        self.assertIn("old.observationId == batch.effectiveObservationBatchId", coordinator)
        self.assertIn("batch.capturedAtMillis <= old.capturedAtMillis", coordinator)
        self.assertIn("if (stableVisual && tryDeferUnreadableVisualVisit(snapshot, batch, greetingDetail)) return", runtime)
        begin = runtime.index("    private fun tryDeferUnreadableVisualVisit(")
        end = runtime.index("    private fun schedulePrivatePreSendReadRetry(", begin)
        region = runtime[begin:end]
        for token in ("unreadableVisualReturnIdle()", "hasSameWindowSession(snapshot, fresh)",
                      "AndroidRecoveryExecutionGate.assess",
                      "val greetingFlow = receivedGreetingsTaskFlow ?: return false",
                      "if (greetingFlow.greetingBindingRejectReason(fresh, greetingFlow.currentVisitEvidence, currentGreetingAdmissionContext()) != null) return false",
                      "privateReadDeferralPageReady(fresh)", "repository.save(traversal.checkpoint())",
                      "禁止 BACK"):
            self.assertIn(token, region)
        self.assertLess(region.index("if (greetingFlow.greetingBindingRejectReason("),
                        region.index("greetingFlow.submitDetailReturn("))
        flow = (DRAFT_AI_ROOT / "receivedgreetings/ReceivedGreetingsTaskFlowController.kt").read_text(encoding="utf-8")
        self.assertIn("greetingBindingRejectReason(snapshot, expected as? GreetingChatBinding, admissionContext(facts))", flow)
        self.assertLess(region.index("repository.save(traversal.checkpoint())"),
                        region.index("scheduleReturnToSessionList(fresh)"))
        self.assertIn('else if (greetingDetail) {\n                // No terminal outcome or UI permit:', runtime)
        self.assertIn("nextAction=${draftAdmission.recoveryAction}", runtime)

class PositiveMessageBoundaryTest(unittest.TestCase):
    def test_retired_classification_cannot_return_to_tracked_kotlin(self):
        tracked = subprocess.check_output(["git", "ls-files", "-z", "--", "*.kt"], cwd=ROOT)
        paths = [path for path in tracked.decode("utf-8").split("\0") if path]
        self.assertTrue(paths)
        violations = [path for path in paths if RETIRED.search((ROOT / path).read_text(encoding="utf-8"))]
        self.assertEqual([], violations)
        model = MODEL.read_text(encoding="utf-8")
        self.assertIn("enum class ChatMessageRowKind {\n    CHAT_MESSAGE, NON_MESSAGE, UNKNOWN\n}", model)
        policy = ROW_CANDIDATE_POLICY.read_text(encoding="utf-8")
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


class HistoricalAdapterA07BoundaryTest(unittest.TestCase):
    # ArchitectureBoundaryTest#aiReplyMessageReadingRespectsFeatureAdapterBoundaryAndRedactsMessageBodies
    def test_aiReplyMessageReadingRespectsFeatureAdapterBoundaryAndRedactsMessageBodies(self):
        messageFeatureFiles = sorted((ROOT / "business/src/main/kotlin/com/freedom/features/aireply").rglob("*.kt"))
        self.assertTrue(messageFeatureFiles)
        violations = [str(file.relative_to(ROOT)) for file in messageFeatureFiles if any(item in file.read_text(encoding="utf-8") for item in ["import android.", "import androidx.", "com.freedom.adapters.social.momo", "com.immomo.momo", "AccessibilityNodeInfo"])]
        self.assertTrue(not violations, "AI Reply message feature must remain platform/app neutral:")
        messageModel = (ROOT / "business/src/main/kotlin/com/freedom/features/aireply/domain/message/ChatMessage.kt").read_text(encoding="utf-8")
        self.assertTrue(("content=[REDACTED]" in messageModel), "Message content must be redacted from diagnostic toString")
        self.assertTrue(("currently visible messages" in messageModel), "Visible-message batches must be explicitly bounded/in-memory")
        messagePort = (ROOT / "business/src/main/kotlin/com/freedom/features/aireply/ports/ChatMessagePort.kt").read_text(encoding="utf-8")
        self.assertTrue(("interface ChatMessagePort" in messagePort), "Feature message reading must use a narrow port")
        self.assertFalse(("AccessibilityNodeInfo" in messagePort), "Message port must not expose Android nodes")
        momoAdapter = (ROOT / "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt").read_text(encoding="utf-8")
        self.assertTrue(("ChatMessagePort" in momoAdapter), "Momo social adapter must implement the message port")
        self.assertTrue(("messageComponents.reader.readRecentMessages" in momoAdapter), "Momo reader must be called through the adapter's extracted message component")
        self.assertTrue(("chatMessagePort = momoSocialAdapter" in (ROOT / "app/src/main/java/com/freedom/app/AppCompositionRoot.kt").read_text(encoding="utf-8")), "Runtime must receive the message port through application composition")

    # ArchitectureBoundaryTest#aiReplyObservationReadsMessagesOnlyForKnownChatDetailsAndNeverLogsBodies
    def test_aiReplyObservationReadsMessagesOnlyForKnownChatDetailsAndNeverLogsBodies(self):
        runtime = (ROOT / "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt").read_text(encoding="utf-8")
        self.assertTrue(("ChatPageKind.CHAT_DETAIL_CANDIDATE ->" in runtime), "Message reading must be limited to chat detail candidates")
        self.assertTrue(("MAX_VISIBLE_MESSAGES = 20" in runtime), "Message reading must have a fixed upper bound")
        self.assertTrue(("batch.summary()" in runtime), "Runtime logs must use redacted batch summaries")
        self.assertTrue(not ("message.content" in runtime), "Runtime must not log message content")
        self.assertTrue(not ("saveMessage" in runtime) and not ("persistMessage" in runtime), "Runtime must not persist message content")

    # ArchitectureBoundaryTest#greetingFilterDoesNotEnterPrivateMessagesOrSharedDraftRuntime
    def test_greetingFilterDoesNotEnterPrivateMessagesOrSharedDraftRuntime(self):
        adapter = (ROOT / "app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsWorkflow.kt").read_text(encoding="utf-8")
        processing = adapter.split("private fun processReceivedGreetingRows(", 1)[-1].split("private fun readSayHiFilterSettings(", 1)[0]
        listFilter = adapter.split("private fun passesSayHiListFilter(", 1)[-1].split("private fun logSayHiFilterDecision(", 1)[0]
        self.assertEqual(2, len(re.findall("ConversationFilterPolicy\\.evaluate\\(", adapter)))
        self.assertTrue(("ConversationFilterPolicy.evaluate(settings, evidence)" in processing))
        self.assertTrue(("ConversationFilterPolicy.evaluate(settings, evidence)" in listFilter))
        self.assertTrue(("isFilterSkipped(rowKey, evidence)" in listFilter))
        runtimePaths = [ "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt", "business/src/main/kotlin/com/freedom/features/aireply/PrivateMessagesTraversalTaskExecutor.kt", "business/src/main/kotlin/com/freedom/features/aireply/shared/reply/AiReplyDraftCoordinator.kt" ]
        for path in runtimePaths:
            source = (ROOT / path).read_text(encoding="utf-8")
            self.assertNotIn("ConversationFilterPolicy", source, "Greeting filter must not enter " + path)
            self.assertNotIn("MomoSayHiTraversalState", source, "Greeting filter state must not enter " + path)
