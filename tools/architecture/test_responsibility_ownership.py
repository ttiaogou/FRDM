"""A02: component responsibility, state ownership and authority construction.

Migrated active tests from the frozen PP-DEV baseline.
Original tests remain active until the verified cutover.
"""
import fnmatch
import re
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from tools.architecture import verify_boundaries as guard  # noqa: E402
from tools.architecture.verify_boundaries import (
    ALLOWED_PROJECT_DEPENDENCIES, EXPECTED_MODULES, kotlin_sources,
    mask_kotlin_non_code, project_dependencies, strip_gradle_comments,
)

ROOT = Path(__file__).resolve().parents[2]

DOMAIN_OWNERS = {
  "FreedomApplication": "app/src/main/java/com/freedom/app/FreedomApplication.kt",
  "AppCompositionRoot": "app/src/main/java/com/freedom/app/AppCompositionRoot.kt",
  "RunGenerationClock": "app/src/main/java/com/freedom/application/runtime/RunSessionCoordinator.kt",
  "RunSessionCoordinator": "app/src/main/java/com/freedom/application/runtime/RunSessionCoordinator.kt",
  "TaskExecutionController": "core/src/main/kotlin/com/freedom/core/runtime/TaskExecutionController.kt",
  "UnifiedRecoveryTransactionManager": "business/src/main/kotlin/com/freedom/features/recovery/UnifiedRecoveryTransactionManager.kt",
  "RecoveryContext": "business/src/main/kotlin/com/freedom/features/recovery/RecoveryContext.kt",
  "PrivateMessagesTraversalTaskExecutor": "business/src/main/kotlin/com/freedom/features/aireply/PrivateMessagesTraversalTaskExecutor.kt",
  "ReceivedGreetingsTaskFlowController": "business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ReceivedGreetingsTaskFlowController.kt",
  "MomoSayHiTraversalState": "app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiTraversalState.kt",
  "ChatMessageReadCoordinator": "business/src/main/kotlin/com/freedom/features/aireply/shared/read/ChatMessageReadCoordinator.kt",
  "AiReplyTaskOwnership": "business/src/main/kotlin/com/freedom/features/aireply/integration/paired/AiReplyTaskOwnership.kt",
  "AiReplyTaskLeaseOwner": "business/src/main/kotlin/com/freedom/features/aireply/shared/task/AiReplyTaskLeaseOwner.kt",
  "AccountBrowseSessionStateOwner": "business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseSessionState.kt",
  "AccountBrowseRuntime": "business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseRuntime.kt",
  "AiReplyDraftCoordinator": "business/src/main/kotlin/com/freedom/features/aireply/shared/reply/AiReplyDraftCoordinator.kt",
  "LocalConversationRepository": "app/src/main/java/com/freedom/data/database/LocalConversationRepository.kt",
  "LocalReplyTaskRepository": "app/src/main/java/com/freedom/data/database/LocalReplyTaskRepository.kt",
  "RunDiagnosticsManager": "app/src/main/java/com/freedom/data/RunDiagnosticsManager.kt",
  "OcrManager": "app/src/main/java/com/freedom/ocr/OcrManager.kt",
  "GestureExecutionCoordinator": "gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/GestureExecutionCoordinator.kt"
}
EDGES = {
  "app/src/main/java/com/freedom/app/FreedomApplication.kt": [
    "compositionRoot = AppCompositionRoot(this)"
  ],
  "app/src/main/java/com/freedom/app/AppCompositionRoot.kt": [
    "TaskCoordinator(uiOperationOwnershipCoordinator)",
    "currentRunGeneration = runGenerationClock::current",
    "generationClock = root.runGenerationClock",
    "taskCoordinator = root.taskCoordinator",
    "recoveryTransactionManager = root.recoveryTransactionManager",
    "RunMode.ACCOUNT_BROWSE to accountBrowseRuntimeAdapter",
    "RunMode.AI_REPLY to AiReplyModeRuntimeAdapter(",
    "runSessionCoordinator.dispatchTargetApplicationEvent(notification.event)",
    "runSessionCoordinator.dispatchGlobalTouchEvent(notification.event)",
    "runSessionCoordinator.dispatchActivityTransition(notification.activityClass)",
    "replyTaskRepository = root.replyTaskRepository",
    "replySegmentTaskRepository = root.replySegmentTaskRepository",
    "policyRegistry = root.aiReplyPolicyRegistry"
  ],
  "app/src/main/java/com/freedom/accessibility/FreedomAccessibilityService.kt": [
    "accessibilityEventForwarder.accept(event)"
  ],
  "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityEventForwarder.kt": [
    "if (runMode == null) pipeline.processWithoutRuntime(event)",
    "else pipeline.process(event, runMode)"
  ],
  "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityEventPipeline.kt": [
    "unifiedAccessibilityEntry.accept(UnifiedAccessibilityEvent.TargetApplication(normalizedEvent))",
    "unifiedAccessibilityEntry.accept(UnifiedAccessibilityEvent.GlobalTouch(routedTouchEvent))"
  ],
  "app/src/main/java/com/freedom/application/runtime/RunSessionCoordinator.kt": [
    "private var generation = 0L",
    "private var pageRuntime: PageRuntimeSessionState? = null",
    "route.lifecycle != PageRuntimeLifecycle.READY",
    "route.runGeneration != generationClock.current()",
    "lease.taskId != route.taskId || lease.runGeneration != route.runGeneration",
    "tasks.withOwnershipBarrier(action)",
    "mode?.let { runtimes[it]?.onTargetApplicationEvent(event) }"
  ],
  "core/src/main/kotlin/com/freedom/core/runtime/TaskCoordinator.kt": [
    "private var activeLease: TaskLease? = null",
    "uiOperationOwnership.tryAcquire(taskId, runGeneration)",
    "uiOperationOwnership.transfer(current.uiOperationLease, nextTaskId)",
    "uiOperationOwnership.isCurrent(lease.uiOperationLease)"
  ],
  "core/src/main/kotlin/com/freedom/core/runtime/UiOperationOwnershipCoordinator.kt": [
    "private var activeLease: UiOperationLease? = null"
  ],
  "core/src/main/kotlin/com/freedom/core/runtime/TaskExecutionController.kt": [
    "private var lease: TaskLease? = null",
    "taskCoordinator.tryAcquire(taskId, generation)",
    "taskCoordinator.transfer(current, taskId)"
  ],
  "app/src/main/java/com/freedom/adapters/runtime/android/AiReplyModeRuntimeAdapter.kt": [
    "override fun onTargetApplicationEvent(event: AccessibilityEventEnvelope) = runtime().schedule(event)"
  ],
  "app/src/main/java/com/freedom/adapters/runtime/android/AccountBrowseModeRuntimeAdapter.kt": [
    "private val taskExecutionController = TaskExecutionController(",
    "workflow().onTargetAppEvent(platformType, event.eventTimeMillis)"
  ],
  "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt": [
    "private val accountBrowseRuntime by lazy(LazyThreadSafetyMode.NONE)",
    "AccountBrowseRuntime("
  ],
  "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt": [
    "private val taskLeaseOwner = AiReplyTaskLeaseOwner(",
    "private val taskOwnership = AiReplyTaskOwnership()",
    "private val receivedGreetingsTaskFlow: AiReplyTaskFlow? =",
    "private val privateMessagesTraversalTaskExecutor = PrivateMessagesTraversalTaskExecutor()",
    "inspectPage = { chatPagePort.inspectChatPage() }",
    "sharedManager = recoveryTransactionManager"
  ],
  "business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseRuntime.kt": [
    "private val sessionStateOwner = AccountBrowseSessionStateOwner()",
    "val session: AccountBrowseSessionStatePort = sessionStateOwner.port",
    "private val stateMachine = AccountBrowseStateMachine()"
  ],
  "business/src/main/kotlin/com/freedom/features/aireply/PrivateMessagesTraversalTaskExecutor.kt": [
    "var currentSessionBinding: CurrentSessionBinding? = null",
    "var currentSessionSendConfirmed = false"
  ],
  "business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ReceivedGreetingsTaskFlowController.kt": [
    "var greetingChatBinding: GreetingChatBinding? = null",
    "var confirmedGreetingSend: ConfirmedGreetingSend? = null"
  ],
  "app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoSayHiTraversalState.kt": [
    "private val processedRowKeys = LinkedHashSet<String>()",
    "private val deferredRowKeys = LinkedHashSet<String>()"
  ],
  "business/src/main/kotlin/com/freedom/features/aireply/shared/read/ChatMessageReadCoordinator.kt": [
    "private var requestGeneration = 0L",
    "var draftVisitToken = java.util.UUID.randomUUID().toString()"
  ],
  "business/src/main/kotlin/com/freedom/features/aireply/shared/task/AiReplyTaskLeaseOwner.kt": [
    "private val delegate = TaskExecutionController(",
    "coordinator = coordinator"
  ],
  "business/src/main/kotlin/com/freedom/features/aireply/integration/paired/AiReplyTaskOwnership.kt": [
    "private val privateSliceQuota = AiReplyTaskSliceQuota()",
    "private val greetingSliceQuota = AiReplyTaskSliceQuota()"
  ],
  "business/src/main/kotlin/com/freedom/features/recovery/UnifiedRecoveryTransactionManager.kt": [
    "private val transactions = LinkedHashMap<LaneKey, TransactionSnapshot>()"
  ],
  "business/src/main/kotlin/com/freedom/features/recovery/RecoveryEventDispatcher.kt": [
    "sharedManager?.dispatch(",
    "manager.onUnboundEvent(RecoveryTransactionEvent.VerificationSample(stable = false))"
  ],
  "business/src/main/kotlin/com/freedom/features/aireply/shared/reply/AiReplyDraftCoordinator.kt": [
    "private val pending = AtomicBoolean(false)",
    "private val generation = AtomicLong(0L)",
    "createGatewayForOrigin(configuration, cycleOrigin).decide(",
    "{ configuration, _ -> createGateway(configuration) }"
  ],
  "business/src/main/kotlin/com/freedom/features/aireply/ai/EngineBackedAiDecisionGateway.kt": [
    "private val engine = AiReplyDecisionEngine(",
    "return engine.decide("
  ],
  "business/src/main/kotlin/com/freedom/features/aireply/ai/AiReplyDecisionEngine.kt": [
    "modelProvider.generate(request)"
  ],
  "app/src/main/java/com/freedom/data/database/LocalConversationRepository.kt": [
    "private var contacts = loadContacts()",
    "private var messages = loadMessages()"
  ],
  "app/src/main/java/com/freedom/data/database/LocalReplyTaskRepository.kt": [
    "private val processLock = Any()",
    "override fun tryClaim("
  ],
  "app/src/main/java/com/freedom/data/RunDiagnosticsManager.kt": [
    "private var activeRun: ActiveRun? = null",
    "private var finalizingRun: ActiveRun? = null",
    "private var finalizationPending: Boolean = false"
  ],
  "app/src/main/java/com/freedom/ocr/OcrManager.kt": [
    "private val activeRequestLock = Any()",
    "private var activeRequestId: String? = null",
    "private var activePlugin: BoundOcrPlugin? = null"
  ],
  "gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/GesturePolicyPipeline.kt": [
    "commandCompiler.compile(validatedRequest, policyDecision)",
    "validator.validateAndApprove(command)",
    "return executor.execute(approvedCommand, listener)"
  ],
  "gesture/gesture-runtime/src/main/kotlin/com/freedom/application/gesture/GestureExecutionCoordinator.kt": [
    "private val pendingExecutions = ArrayDeque<ActiveExecution>()",
    "taskCoordinator?.withCurrentLease(taskLease, submitToPlatform)",
    "dispatcher.dispatchGesture(command.gesture,"
  ],
  "gesture/gesture-android/src/main/kotlin/com/freedom/adapters/accessibility/android/AndroidGestureDispatcher.kt": [
    "service.dispatchGesture(description, object : AccessibilityService.GestureResultCallback() {"
  ]
}

def owner_violations(sources):
    issues = []
    masked = {path: mask_kotlin_non_code(code) for path, code in sources.items()}
    for name, owner in DOMAIN_OWNERS.items():
        pattern = r"\b(?:class|object|interface)\s+" + re.escape(name) + r"\b"
        found = sorted(path for path, code in masked.items() if name in code
                       for _ in range(guard.source_match_count(pattern, code)))
        if found != [owner]:
            issues.append(name + ": expected " + owner + ", found " + str(found))
    return issues

def edge_violations(sources):
    issues = []
    for path, tokens in EDGES.items():
        code = sources.get(path, "")
        for token in tokens:
            if token not in code:
                issues.append(path + ": missing live boundary " + token)
    return issues

class DomainOwnershipTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.sources = {p.relative_to(ROOT).as_posix(): p.read_text(encoding="utf-8")
                       for p in kotlin_sources(ROOT)}

    def test_additional_domain_owner_declarations_and_live_integration_edges(self):
        self.assertEqual([], owner_violations(self.sources))
        self.assertEqual([], edge_violations(self.sources))

    def test_greetings_flow_and_verifier_are_created_only_by_optional_registration(self):
        runtime = self.sources["business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"]
        factory = self.sources["business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ReceivedGreetingsTaskIntegrationFactory.kt"]
        integration = self.sources["business/src/main/kotlin/com/freedom/features/aireply/shared/task/AiReplyTaskIntegration.kt"]
        self.assertIn("private val receivedGreetingsTaskIntegration: AiReplyTaskIntegration? = null", runtime)
        self.assertIn("receivedGreetingsTaskIntegration?.buildReceivedGreetingsFlow(", runtime)
        self.assertIn("receivedGreetingsTaskIntegration?.buildReceivedGreetingsCheckpointVerifier(", runtime)
        self.assertNotIn("ReceivedGreetingsTaskFlowController(", runtime)
        self.assertNotIn("ReceivedGreetingsCheckpointVerification(", runtime)
        for common in (runtime, integration):
            self.assertNotIn("com.freedom.features.aireply.receivedgreetings.", common)
        self.assertIn("): AiReplyTaskFlow = receivedGreetingsFlowFactory(", integration)
        self.assertIn("): AiReplyTaskCheckpointVerification = receivedGreetingsVerifierFactory(", integration)
        flow = self.sources["business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ReceivedGreetingsTaskFlowController.kt"]
        self.assertIn(") : AiReplyTaskFlow {", flow)
        self.assertIn("retainConfirmedGreetingSend(", flow)
        self.assertIn("maxStabilityRetries = 8", factory)
        self.assertIn("retryDelayMs = 350L", factory)
        self.assertIn("internal fun buildReceivedGreetingsFlow(", integration)
        self.assertIn("internal fun buildReceivedGreetingsCheckpointVerifier(", integration)

    def test_greeting_callbacks_are_owned_only_by_explicit_optional_registration(self):
        runtime = self.sources["business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"]
        factory = self.sources["business/src/main/kotlin/com/freedom/features/aireply/receivedgreetings/ReceivedGreetingsTaskIntegrationFactory.kt"]
        integration = self.sources["business/src/main/kotlin/com/freedom/features/aireply/shared/task/AiReplyTaskIntegration.kt"]
        composition = self.sources["app/src/main/java/com/freedom/app/AppCompositionRoot.kt"]
        callbacks = (
            "deferGreetingSendForManualReturn",
            "onGreetingDraftConversationObserved",
            "verifyGreetingPreSendModelFailure",
            "onGreetingModelFailureDeferred",
            "greetingNoReplyCompleted",
            "onVerifiedGreetingEntryRouteRecheck",
            "onRecoveredGreetingSendTransaction",
        )
        for callback in callbacks:
            with self.subTest(callback=callback):
                self.assertNotIn("private val " + callback, runtime)
                self.assertIn(callback, integration)
                self.assertIn(callback + " =", composition)
        registration_signature = factory.split("): AiReplyTaskIntegration", 1)[0]
        self.assertNotIn("= {", registration_signature)
        self.assertNotIn("GreetingReplySource", runtime)
        self.assertNotIn("GreetingReplySource", integration)
        self.assertEqual(2, factory.count("GreetingReplySource(rowKeyHash, contactId)"))

    def test_source_export_selects_migrated_greetings_owners(self):
        workflow = (ROOT / ".github/workflows/export-pp-source-txt.yml").read_text(encoding="utf-8")
        for migrated_source in (
            "ReceivedGreetingsTaskFlowController",
            "ReceivedGreetingsTaskIntegrationFactory",
            "AiReplyTaskIntegration",
            "AiReplyTaskYieldReason",
            "MomoReceivedGreetingsWorkflowHost",
            "MomoAiPlatformOperations",
            "MomoReceivedGreetingsWorkflowSettings",
            "MomoSampleStorePort",
            "MomoNavigationEvidenceLabels",
        ):
            with self.subTest(source=migrated_source):
                self.assertIn("'" + migrated_source + "'", workflow)

    def test_missing_or_duplicate_authority_and_disconnected_edge_are_rejected(self):
        for name, path in DOMAIN_OWNERS.items():
            # Use tiny source fixtures here; the production check above spans the entire checkout.
            original = {p: "class " + n + "\n" for n, p in DOMAIN_OWNERS.items()}
            original[path] = "class " + name
            changed = dict(original)
            changed["unexpected/src/main/kotlin/Duplicate.kt"] = "class " + name
            self.assertTrue(any(issue.startswith(name + ":") for issue in owner_violations(changed)), name)
            del changed[path]
            del changed["unexpected/src/main/kotlin/Duplicate.kt"]
            self.assertTrue(any(issue.startswith(name + ":") for issue in owner_violations(changed)), name)
        for path, tokens in EDGES.items():
            # Retain the original first-edge probe, and independently protect the
            # migrated model gateway call and its default injected factory.
            checked = tokens if path == DOMAIN_OWNERS["AiReplyDraftCoordinator"] else tokens[:1]
            for token in checked:
                self.assertIn(token, self.sources[path])
                changed = dict(self.sources)
                changed[path] = changed[path].replace(token, "R09A_REMOVED_EDGE")
                self.assertTrue(any(token in issue for issue in edge_violations(changed)), path)

MOMO = "app/src/main/java/com/freedom/adapters/social/momo/"
RULES = {
    "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt": [
        ["private val taskPlatformHooks: () -> MomoAiTaskPlatformHooks? = { null }",1],
        ["MomoReceivedGreetingsWorkflow",0],
        [".receivedgreetings.",0],
        ["taskPlatformHooks()?.observeChatPage(result)",1],
        ["anchor.taskId != \"AI_REPLY_RECEIVED_GREETINGS\" || taskPlatformHooks()?.identityChildCurrent(anchor) == true",1],
        ["if (task == null) resetMomoNavigationEvidence() else task.resetRunState(reason)",1],
        ["taskPlatformHooks()?.inspectCardEvidence(currentActivity, root.windowId, window, commandId)",1],
        ["val cardCommandConfirmed = card?.commandConfirmed == true",1],
        ["private val draftTransaction = MomoDraftTransactionController(",1],
        ["private val privateFollowUpController = MomoPrivateFollowUpController(",1],
        ["private val imageTransaction = MomoImageSendTransactionController(",1],
        ["private val interceptionTransaction = MomoInterceptionTransactionController(",1],
        ["private var privateFollowUp: PrivateFollowUpTransaction?",0],
        ["private val inboxIdentityCaptureLock",0],
        ["submitPrivateFollowUpStep = privateFollowUpController::submitPrivateFollowUpStep",1],
        ["privateFollowUpController.submitPrivateFollowUpStep(child, PrivateFollowUpStage.WAIT_SEND_RESULT)",2],
        ["privateFollowUpController.submitPrivateFollowUpStep(child, next)",1],
        ["isBoundAiReplyUiOperationOwned = isBoundAiReplyUiOperationOwned,",2],
        ["private fun submitPrivateFollowUpStep(",0],
        ["private fun persistPrivateFollowUpStep(",0],
        ["reconcileInterception = interceptionTransaction::reconcileInterception",1],
        ["observeImage = imageTransaction::observe",1],
        ["observeInterception = interceptionTransaction::observe",1],
    ],
    "app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsWorkflowHost.kt": [
        ["internal fun createMomoReceivedGreetingsWorkflow(",1],
        ["MomoAiPlatformOperations by platform",1],
    ],
    "app/src/main/java/com/freedom/adapters/social/momo/shared/MomoAiPlatformOperations.kt": [
        ["internal interface MomoAiPlatformOperations",1],
        ["internal interface MomoAiTaskPlatformHooks",1],
        [".receivedgreetings.",0],
    ],
    "app/src/main/java/com/freedom/adapters/social/momo/receivedgreetings/MomoReceivedGreetingsWorkflow.kt": [
        ["internal val sayHiTraversalState = MomoSayHiTraversalState(",1],
        ["internal val sayHiNavigationFlowController = MomoSayHiNavigationFlowController()",1],
        ["internal val receivedGreetingsEntrySearchController = MomoReceivedGreetingsEntrySearchController()",1],
    ],
    "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapterComponents.kt": [
        ["val inboxIdentity = MomoInboxIdentityCaptureState(contactIdentityManager)",1],
    ],
    "app/src/main/java/com/freedom/adapters/social/momo/shared/profile/MomoInboxIdentityCaptureState.kt": [
        ["internal class MomoInboxIdentityCaptureState(",1],
    ],
    "app/src/main/java/com/freedom/adapters/social/momo/MomoPrivateFollowUpController.kt": [
        ["@Volatile private var privateFollowUp: PrivateFollowUpTransaction? = null",1],
        ["val image = MomoImageSendState()",1],
        ["val interceptionState = MomoInterceptionState()",1],
        ["!isBoundAiReplyUiOperationOwned(child.target.taskLease)",1],
        ["if (!persistPrivateFollowUpStep(child, previous))",1],
        ["if (child.inFlight)",1],
    ],
    "app/src/main/java/com/freedom/adapters/social/momo/MomoImageSendTransactionController.kt": [
        ["internal class MomoImageSendTransactionController(",1],
        ["internal class PrivateFollowUpTransaction(",0],
        ["private var privateFollowUp:",0],
    ],
    "app/src/main/java/com/freedom/adapters/social/momo/MomoInterceptionTransactionController.kt": [
        ["internal class MomoInterceptionTransactionController(",1],
        ["private var privateFollowUp:",0],
    ],
    "app/src/main/java/com/freedom/app/AppCompositionRoot.kt": [
        ["MomoSocialAdapter(",1],
        ["taskPlatformHooks = { receivedGreetingsWorkflow }",1],
        ["private val receivedGreetingsWorkflow by lazy",1],
        ["createMomoReceivedGreetingsWorkflow(",1],
        ["pagePort = receivedGreetingsWorkflow,",1],
        ["inputPort = momoSocialAdapter,",1],
        ["sendPort = momoSocialAdapter,",1],
        ["privateChatFollowUpPort = momoSocialAdapter,",1],
        ["aiReplyObservationRuntime.isPrivateFollowUpWriteBlocked()",1],
        ["inspectObservedChildPageReadiness = { root, activity, mode ->",1],
        ["momoSocialAdapter.inspectObservedPrivateFollowUpReadiness(root, activity, mode)",1],
    ],
    "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt": [
        ["ownsTransaction = { ownsPrivateFollowUp(child) }",1],
        ["val observed = runCatching { port.observe() }",1],
        ["if (!port.privateFollowUpSucceeded())",1],
    ],
}

def platform_ownership_violations(sources):
    issues = []
    for path, rules in RULES.items():
        source = sources.get(path)
        if source is None:
            issues.append("Missing integration owner: " + path)
            continue
        for token, expected in rules:
            actual = source.count(token)
            if actual != expected:
                issues.append(f"{path}: {token}: expected {expected}, got {actual}")
    greeting_host = MOMO + "receivedgreetings/MomoReceivedGreetingsWorkflowHost.kt"
    if greeting_host in sources:
        # Count the concrete constructor, not its name as a suffix of the factory.
        count = len(re.findall(r"\bMomoReceivedGreetingsWorkflow\s*\(", sources[greeting_host]))
        if count != 1:
            issues.append(f"{greeting_host}: concrete workflow constructor: expected 1, got {count}")
    return issues


GREETING_TRANSIENT_STATE = {
    "sayHiDeferredSafeEvidenceOnlyWait": "@Volatile internal var sayHiDeferredSafeEvidenceOnlyWait = false",
    "sayHiFilterSettingsUnavailableLogged": "internal var sayHiFilterSettingsUnavailableLogged = false",
    "sayHiPendingVerifiedReturnRow": "internal var sayHiPendingVerifiedReturnRow: String? = null",
}


def greeting_transient_state_violations(sources):
    workflow_path = MOMO + "receivedgreetings/MomoReceivedGreetingsWorkflow.kt"
    ledger_path = MOMO + "receivedgreetings/MomoSayHiTraversalState.kt"
    adapter = sources.get(workflow_path, "")
    ledger = sources.get(ledger_path, "")
    issues = []
    if not adapter:
        issues.append("Missing MomoReceivedGreetingsWorkflow state owner")
    if not ledger:
        issues.append("Missing MomoSayHiTraversalState traversal ledger")
    for name, declaration in GREETING_TRANSIENT_STATE.items():
        if adapter.count(declaration) != 1:
            issues.append("MomoReceivedGreetingsWorkflow must own " + name)
        if re.search(r"\bsayHiTraversalState\s*\.\s*" + re.escape(name) + r"\b", adapter):
            issues.append("Momo traversal ledger must not own transient " + name)
        if re.search(r"\b(?:var|val)\s+" + re.escape(name) + r"\b", ledger):
            issues.append("MomoSayHiTraversalState contains transient " + name)
    return issues


class PlatformComponentOwnershipTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.sources = {path: (ROOT / path).read_text(encoding="utf-8") for path in RULES}

    def test_reviewed_single_owners_and_live_wiring(self):
        self.assertEqual([], platform_ownership_violations(self.sources))

    def test_missing_owner_duplicate_state_and_disconnected_ports_fail_closed(self):
        adapter = MOMO + "MomoSocialAdapter.kt"
        shared = MOMO + "MomoPrivateFollowUpController.kt"
        root = "app/src/main/java/com/freedom/app/AppCompositionRoot.kt"
        for path, old, new in (
            (adapter, "observeImage = imageTransaction::observe", "observeImage = unchecked"),
            (adapter, "observeInterception = interceptionTransaction::observe", "observeInterception = unchecked"),
            (adapter, "submitPrivateFollowUpStep = privateFollowUpController::submitPrivateFollowUpStep", "submitPrivateFollowUpStep = unchecked"),
            (adapter, "private val privateFollowUpController = MomoPrivateFollowUpController(", "private var privateFollowUp: PrivateFollowUpTransaction? = null"),
            (shared, "if (!persistPrivateFollowUpStep(child, previous))", "if (false)"),
            (root, "privateChatFollowUpPort = momoSocialAdapter,", "privateChatFollowUpPort = other,"),
            (root, "aiReplyObservationRuntime.isPrivateFollowUpWriteBlocked()", "false"),
            (root, "taskPlatformHooks = { receivedGreetingsWorkflow }", "taskPlatformHooks = { null }"),
            (adapter, "taskPlatformHooks()?.observeChatPage(result)", "Unit"),
            (adapter, 'anchor.taskId != "AI_REPLY_RECEIVED_GREETINGS" || taskPlatformHooks()?.identityChildCurrent(anchor) == true', "true"),
            (adapter, "val cardCommandConfirmed = card?.commandConfirmed == true", "val cardCommandConfirmed = true"),
        ):
            with self.subTest(path=path, token=old):
                self.assertIn(old, self.sources[path])
                changed = dict(self.sources)
                changed[path] = changed[path].replace(old, new, 1)
                self.assertTrue(platform_ownership_violations(changed))
        greeting_host = MOMO + "receivedgreetings/MomoReceivedGreetingsWorkflowHost.kt"
        for count, replacement in ((0, "otherFactory("), (2, "MomoReceivedGreetingsWorkflow(MomoReceivedGreetingsWorkflow(")):
            with self.subTest(concrete_workflow_constructors=count):
                changed = dict(self.sources)
                changed[greeting_host] = changed[greeting_host].replace(
                    "= MomoReceivedGreetingsWorkflow(", "= " + replacement, 1)
                self.assertTrue(any("concrete workflow constructor" in issue
                                    for issue in platform_ownership_violations(changed)))
        for path in RULES:
            with self.subTest(missing=path):
                changed = dict(self.sources)
                del changed[path]
                self.assertTrue(platform_ownership_violations(changed))

    def test_greeting_page_transaction_markers_stay_with_workflow(self):
        state_path = MOMO + "receivedgreetings/MomoSayHiTraversalState.kt"
        workflow_path = MOMO + "receivedgreetings/MomoReceivedGreetingsWorkflow.kt"
        sources = dict(self.sources)
        sources[state_path] = (ROOT / state_path).read_text(encoding="utf-8")
        sources[workflow_path] = (ROOT / workflow_path).read_text(encoding="utf-8")
        self.assertEqual([], greeting_transient_state_violations(sources))

        changed = dict(sources)
        changed[state_path] += "\nprivate var sayHiPendingVerifiedReturnRow: String? = null\n"
        self.assertTrue(greeting_transient_state_violations(changed))

        changed = dict(sources)
        changed[workflow_path] = changed[workflow_path].replace(
            GREETING_TRANSIENT_STATE["sayHiPendingVerifiedReturnRow"], ""
        )
        self.assertTrue(greeting_transient_state_violations(changed))

    def test_greeting_workflow_consumes_its_narrow_host_and_settings_owner(self):
        workflow_path = MOMO + "receivedgreetings/MomoReceivedGreetingsWorkflow.kt"
        adapter_path = MOMO + "MomoSocialAdapter.kt"
        host_path = MOMO + "receivedgreetings/MomoReceivedGreetingsWorkflowHost.kt"
        settings_path = MOMO + "receivedgreetings/MomoReceivedGreetingsWorkflowSettings.kt"
        workflow = (ROOT / workflow_path).read_text(encoding="utf-8")
        adapter = (ROOT / adapter_path).read_text(encoding="utf-8")
        host = (ROOT / host_path).read_text(encoding="utf-8")
        settings = (ROOT / settings_path).read_text(encoding="utf-8")
        self.assertIn("internal class MomoReceivedGreetingsWorkflow(private val host: MomoReceivedGreetingsWorkflowHost)", workflow)
        self.assertNotIn("MomoSocialAdapter(", workflow)
        self.assertNotIn("MomoSocialAdapter.", workflow)
        for forbidden_host in ("host.sessionComponents", "host.profileTransaction", "host.chatComponents", "host.pageNavigation"):
            self.assertNotIn(forbidden_host, workflow)
        self.assertIn("internal interface MomoReceivedGreetingsWorkflowHost", host)
        for forbidden_container in ("val sessionComponents:", "val profileTransaction:", "val chatComponents:", "val pageNavigation:"):
            self.assertNotIn(forbidden_container, host)
        self.assertNotIn("MomoReceivedGreetingsWorkflowHost", adapter)
        self.assertNotIn(".receivedgreetings.", adapter)
        operations = (ROOT / (MOMO + "shared/MomoAiPlatformOperations.kt")).read_text(encoding="utf-8")
        self.assertIn("MomoAiPlatformOperations {", adapter)
        self.assertIn("MomoReceivedGreetingsWorkflowHost : MomoAiPlatformOperations", host)
        self.assertIn("MomoAiPlatformOperations by platform", host)
        self.assertNotIn(".receivedgreetings.", operations)
        for forbidden_container in ("val sessionComponents:", "val profileTransaction:", "val chatComponents:", "val pageNavigation:"):
            self.assertNotIn(forbidden_container, operations)
        for forbidden_type in ("MomoSayHiTraversalCheckpointRepository", "ReceivedGreetingsSendReturnRepository", "MomoReceivedGreetingsWorkflow"):
            self.assertNotIn(forbidden_type, operations)
        self.assertIn("isReceivedGreetingsListStructureVisible(): Boolean =", adapter)
        self.assertIn("MomoReceivedGreetingsSurfaceFingerprint.isCurrentList(", adapter)
        self.assertIn("MomoReceivedGreetingsSurfaceFingerprint.isCurrentList(", workflow)
        self.assertIn("internal object MomoReceivedGreetingsWorkflowSettings", settings)
        self.assertIn("const val SAYHI_DETAIL_BACK_TIMEOUT_MS = 8_000L", settings)
        shared_settings = (ROOT / (MOMO + "shared/MomoSocialAdapterSettings.kt")).read_text(encoding="utf-8")
        shared_sample_port = (ROOT / (MOMO + "shared/sample/MomoSampleStorePort.kt")).read_text(encoding="utf-8")
        sample_store = (ROOT / (MOMO + "MomoChatSessionSampleStore.kt")).read_text(encoding="utf-8")
        for declaration in (
            "const val GESTURE_TERMINAL_TIMEOUT_MS = 12_000L",
            "const val NAVIGATION_TAP_DURATION_MS = 90L",
            "const val NAVIGATION_EVIDENCE_MAX_NODES = 1_200",
        ):
            self.assertIn(declaration, shared_settings)
        self.assertNotIn("MomoReceivedGreetingsWorkflowSettings.", adapter)
        self.assertIn("internal interface MomoSampleStorePort", shared_sample_port)
        self.assertIn(") : MomoSampleStorePort {", sample_store)
        self.assertNotIn("receivedgreetings.sample.MomoReceivedGreetingsSampleStorePort", sample_store)
        self.assertFalse((ROOT / (MOMO + "receivedgreetings/sample/MomoReceivedGreetingsSampleStorePort.kt")).exists())

    def test_navigation_evidence_state_and_scanner_remain_shared(self):
        adapter = (ROOT / (MOMO + "MomoSocialAdapter.kt")).read_text(encoding="utf-8")
        workflow = (ROOT / (MOMO + "receivedgreetings/MomoReceivedGreetingsWorkflow.kt")).read_text(encoding="utf-8")
        host = (ROOT / (MOMO + "receivedgreetings/MomoReceivedGreetingsWorkflowHost.kt")).read_text(encoding="utf-8")
        labels = (ROOT / (MOMO + "shared/navigation/MomoNavigationEvidenceLabels.kt")).read_text(encoding="utf-8")
        for token in ("private var lastNavigationEvidenceSignature", "private var lastMomoNavigationEvidenceAtMs",
                      "override fun recordMomoNavigationEvidence(", "override fun resetMomoNavigationEvidence()",
                      "override val navigationEvidenceInspector = MomoNavigationEvidenceInspector("):
            self.assertIn(token, adapter)
        for token in ("lastNavigationEvidenceSignature", "lastSayHiNavigationEvidenceSignature",
                      "lastMomoNavigationEvidenceAtMs", "fun recordMomoNavigationEvidence(",
                      "= MomoNavigationEvidenceInspector("):
            self.assertNotIn(token, workflow)
        self.assertIn("get() = host.navigationEvidenceInspector", workflow)
        self.assertIn("host.recordMomoNavigationEvidence(tree)", workflow)
        self.assertIn("host.resetMomoNavigationEvidence()", workflow)
        operations = (ROOT / (MOMO + "shared/MomoAiPlatformOperations.kt")).read_text(encoding="utf-8")
        self.assertIn("fun resetMomoNavigationEvidence()", operations)
        self.assertIn("if (task == null) resetMomoNavigationEvidence() else task.resetRunState(reason)", adapter)
        self.assertIn('setOf("收到的招呼")', labels)
        self.assertIn('setOf("列表", "list")', labels)
        self.assertFalse((ROOT / (MOMO + "receivedgreetings/MomoReceivedGreetingsNavigationEvidencePolicy.kt")).exists())

AI = "business/src/main/kotlin/com/freedom/features/aireply/"
RUNTIME = AI + "AiReplyObservationRuntime.kt"
PAGE_OWNER = AI + "shared/read/MomoPageObservationCoordinator.kt"
PRIVATE_OWNER = AI + "PrivateMessagesTraversalTaskExecutor.kt"
GREETING_OWNER = AI + "receivedgreetings/ReceivedGreetingsTaskFlowController.kt"
READ_OWNER = AI + "shared/read/ChatMessageReadCoordinator.kt"
PAGE_STATE = {"pageInspectionTask", "fullInspectionCallbackToken", "pendingPageReadPurpose",
              "regionRefreshTask", "lastPageInspection", "lastConfirmedChatListInspection", "lastRegionFingerprint"}
EVIDENCE_OWNERS = {
    "AiReplyPageEvidence.kt": (
        "recoveryStructuralKey", "isMessageViewportPositionedAgainstTab",
        "hasRelevantMessageStructureDelta", "pageIdentityChanged",
        "selfNavigationMatchesInspection", "chatSurfaceKey",
    ),
    "shared/session/ChatWindowEvidence.kt": (
        "hasSameWindowSession", "windowSessionKey",
    ),
    "PrivateMessageCandidateEvidence.kt": (
        "countEligiblePrivateRows", "countAffectedEligibleRows", "hasOnlyVerifiedEligiblePrivateRows",
        "formatUnreadAudit",
    ),
    "receivedgreetings/ReceivedGreetingsChatEvidence.kt": (
        "hasOffscreenGreetingChatLocators",
    ),
    "shared/read/ChatMessageReadEvidence.kt": (
        "matchesMessageReadWindowEvidence", "matchesPrivateMessageReadPageEvidence",
        "sendConfirmationPageEvidenceRejectionReason", "sendConfirmationBatchEvidenceRejectionReason",
        "countMergedOcrTargets", "createOcrDebugFingerprint", "escapeOcrDebugText",
    ),
    "AiReplyPageDiagnostics.kt": (
        "summarize", "formatChatListSessionSummary", "formatNodeTreeProbeSummary", "formatNodeEvidence",
    ),
}
STATE = (
    "receivedGreetingsTaskFlow", "pageInspectionTask", "fullInspectionCallbackToken",
    "pendingPageReadPurpose", "regionRefreshTask", "lastPageInspection",
    "lastConfirmedChatListInspection", "lastRegionFingerprint", "lastMessageFingerprint",
    "loggedOcrDebugFingerprints", "contactMessageLedger", "ocrDebugBatchLimitLogged",
    "messageReadCoordinator", "recoveryContext", "privateMessagesTraversalTaskExecutor",
    "pageReadCoordinator", "greetingChatBinding", "currentSessionBinding", "activePrivateFollowUp",
)
FORBIDDEN = (
    "TaskCoordinator", "TaskLease", "TaskScheduler", "RecoveryContext", "ChatPagePort",
    "ChatMessagePort", "GestureApi", "AccessibilityNodeInfo", "android.accessibilityservice",
    "inspectChatPage(", "dispatchGesture(", "onLog(", "onDiagnosticLog(",
)
ENTRY = "app/src/main/java/com/freedom/accessibility/FreedomAccessibilityService.kt"
PIPELINE = "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccessibilityEventPipeline.kt"
COMPOSITION = "app/src/main/java/com/freedom/app/AppCompositionRoot.kt"
SESSION = "app/src/main/java/com/freedom/application/runtime/RunSessionCoordinator.kt"
WIRING = {
    ENTRY: ("accessibilityEventForwarder.accept(event)",),
    PIPELINE: ("unifiedAccessibilityEntry.accept(UnifiedAccessibilityEvent.TargetApplication(normalizedEvent))",),
    COMPOSITION: ("runSessionCoordinator.dispatchTargetApplicationEvent(notification.event)",
                  "AiReplyObservationRuntime("),
    SESSION: ("mode?.let { runtimes[it]?.onTargetApplicationEvent(event) }",),
    RUNTIME: (
        "ChatMessageReadCoordinator(", "AiReplyPageReadCoordinator(",
        "inspectPage = { chatPagePort.inspectChatPage() }", "isResultCurrent = ::isMessageReadResultCurrent",
        "handleMessageReadBatch(batch, requestedSnapshot)",
        "if (batch.status == MessageReadStatus.WINDOW_STALE) return false",
        "matchesMessageReadWindowEvidence(snapshot, batch, active, expectedWindowSessionKey)",
        "privateMessagesTraversalTaskExecutor.ambiguousSessionIdentityKeys,",
        "privateMessagesTraversalTaskExecutor.attemptedSessionKeys",
        "summarize(inspection)", "logStructureEvidence(inspection)", ".map(::formatNodeEvidence)",
        "MAX_LOGGED_STRUCTURE_EVIDENCE = 256", "MAX_STRUCTURE_LOG_LINE_CHARS = 3_500",
    ),
    GREETING_OWNER: (
        "verifyChatWindowEvidence(", "fun greetingBindingRejectReason(",
        "fun greetingBoundReadPreparationRejectReason(",
    ),
}


def evidence_ownership_violations(sources):
    issues = []
    runtime = sources.get(RUNTIME, "")
    helper_sources = {name: sources.get(AI + name, "") for name in EVIDENCE_OWNERS}
    for name, methods in EVIDENCE_OWNERS.items():
        source = helper_sources[name]
        for method in methods:
            declaration = r"\bfun\s+" + re.escape(method) + r"\s*\("
            if guard.source_match_count(declaration, source) != 1:
                issues.append(name + ": missing or duplicate owner for " + method)
            if guard.source_match_count(declaration, runtime) or any(
                guard.source_match_count(declaration, other)
                for other_name, other in helper_sources.items()
                if other_name != name and method in other
            ):
                issues.append(name + ": duplicate owner outside helper for " + method)
        for token in FORBIDDEN:
            if token in source:
                issues.append(name + ": forbidden dependency " + token)
    for state in STATE:
        declaration = r"\b(?:val|var)\s+" + re.escape(state) + r"\b"
        if state == "regionRefreshTask":
            if any(state in source and guard.source_match_count(declaration, source)
                   for source in sources.values()):
                issues.append("Retired region refresh handle reintroduced")
        elif state in PAGE_STATE:
            owner = sources.get(PAGE_OWNER, "")
            if guard.source_match_count(declaration, runtime) or guard.source_match_count(declaration, owner) != 1:
                issues.append("Page observation state ownership changed: " + state)
        elif state == "lastMessageFingerprint":
            owner = sources.get(READ_OWNER, "")
            if guard.source_match_count(declaration, runtime) or guard.source_match_count(declaration, owner) != 1:
                issues.append("Message read state ownership changed: " + state)
        elif state == "greetingChatBinding":
            owner = sources.get(GREETING_OWNER, "")
            if guard.source_match_count(declaration, runtime) or guard.source_match_count(declaration, owner) != 1:
                issues.append("Greeting visit binding state ownership changed: " + state)
        elif state in {"currentSessionBinding", "activePrivateFollowUp"}:
            owner = sources.get(PRIVATE_OWNER, "")
            if guard.source_match_count(declaration, runtime) or guard.source_match_count(declaration, owner) != 1:
                issues.append("Private visit binding state ownership changed: " + state)
        elif guard.source_match_count(r"\bprivate\s+(?:val|var)\s+" + re.escape(state) + r"\b", runtime) != 1:
            issues.append("Runtime state declaration changed: " + state)
        if any(state in source and guard.source_match_count(declaration, source)
               for source in helper_sources.values()):
            issues.append("Runtime state duplicated in helper: " + state)
    for path, tokens in WIRING.items():
        for token in tokens:
            if token not in sources.get(path, ""):
                issues.append(path + ": disconnected boundary " + token)
    return issues


class ReadOnlyEvidenceOwnershipTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        paths = set(WIRING) | {AI + name for name in EVIDENCE_OWNERS} | {PAGE_OWNER, PRIVATE_OWNER, GREETING_OWNER, READ_OWNER}
        cls.sources = {path: (ROOT / path).read_text(encoding="utf-8") for path in paths}

    def test_integrated_single_owners_state_and_entry_wiring(self):
        self.assertEqual([], evidence_ownership_violations(self.sources))

    def test_duplicate_owner_state_or_disconnected_boundary_fails_closed(self):
        for path in self.sources:
            with self.subTest(missing=path):
                changed = dict(self.sources)
                del changed[path]
                self.assertTrue(evidence_ownership_violations(changed))
        for path, fragment in (
            (RUNTIME, "\nprivate fun summarize() = \"duplicate\"\n"),
            (AI + "AiReplyPageEvidence.kt", "\nprivate var lastPageInspection = null\n"),
            (AI + "shared/read/ChatMessageReadEvidence.kt", "\nprivate fun bypass() = dispatchGesture()\n"),
            (AI + "AiReplyPageDiagnostics.kt", "\nprivate fun write() = onLog(\"raw\")\n"),
        ):
            with self.subTest(path=path, fragment=fragment):
                changed = dict(self.sources)
                changed[path] += fragment
                self.assertTrue(evidence_ownership_violations(changed))
        for path, token in (
            (ENTRY, "accessibilityEventForwarder.accept(event)"),
            (COMPOSITION, "runSessionCoordinator.dispatchTargetApplicationEvent(notification.event)"),
            (RUNTIME, "isResultCurrent = ::isMessageReadResultCurrent"),
            (RUNTIME, "if (batch.status == MessageReadStatus.WINDOW_STALE) return false"),
        ):
            with self.subTest(path=path, token=token):
                self.assertIn(token, self.sources[path])
                changed = dict(self.sources)
                changed[path] = changed[path].replace(token, "Unit", 1)
                self.assertTrue(evidence_ownership_violations(changed))

STATE_RUNTIME = "AiReplyObservationRuntime.kt"
ADAPTER = "app/src/main/java/com/freedom/adapters/runtime/android/AiReplyModeRuntimeAdapter.kt"
FIELDS = {
  "shared/read/MomoPageObservationCoordinator.kt": [
    "deferredSendProofRetryAttempt",
    "pageInspectionTask",
    "fullInspectionCallbackToken",
    "pendingPageReadPurpose",
    "regionRefreshTask",
    "lastPageInspection",
    "lastConfirmedChatListInspection",
    "lastRegionFingerprint",
    "lastRecoveryAndroidReadinessWait"
  ],
  "PrivateMessagesTraversalTaskExecutor.kt": [
    "latestPrivateMessageBatch",
    "draftReadRetries",
    "draftRetryTask",
    "stableVisualReadFailure",
    "deferredPrivateReadReturnVisit",
    "privateOcrRecoveryAttempt",
    "privateModelFailureRecovery",
    "privateModelFailureRecoveryTask",
    "privateModelRetryAwaitingDraft",
    "currentSessionBinding",
    "expectedPrivateSessionDetailNavigation",
    "incompleteUnreadRelocationWait",
    "identityCaptureSessionKey",
    "identityCaptureStartedAtMs",
    "identityCaptureRetryCount",
    "identityCaptureTerminalSessionKey",
    "identityCaptureTimeoutTask",
    "missedPrivateSessionTapKey",
    "missedPrivateSessionTapCount",
    "confirmedPrivateReturnBackRetryCount",
    "confirmedPrivateReturnAwaitingRecovery",
    "sessionSafeViewportRetryTask",
    "sessionSafeViewportRetryCount",
    "sessionSafeViewportRetryGeneration",
    "activePrivateFollowUp",
    "currentSessionSendConfirmed",
    "confirmedPrivateCompletionReceipt"
  ],
  "receivedgreetings/ReceivedGreetingsTaskFlowController.kt": [
    "latestGreetingMessageBatch",
    "greetingModelFailureRecovery",
    "greetingModelFailureRecoveryTask",
    "greetingChatBinding",
    "confirmedGreetingSend"
  ],
  "shared/read/ChatMessageReadCoordinator.kt": [
    "messageReadRetryTask",
    "messageReadRetryCount",
    "lastMessageFingerprint",
    "draftVisitToken",
    "ocrAdmissionRetryTask",
    "ocrAdmissionRetryAttempt",
    "ocrAdmissionRetryGeneration"
  ],
  "integration/paired/AiReplyTaskOwnership.kt": [
    "privateToGreetingsHandoff",
    "privateSliceQuota",
    "greetingSliceQuota",
    "pendingPrivateQuotaReceipt",
    "privateQuotaReturnReady",
    "pairWake",
    "privateRelocationRetryOwed",
    "crossTaskGreetingsHandoffRetryGate",
    "crossTaskGreetingsHandoffRetryTask",
    "suspendedPrivateRecovery",
    "greetingsPageProbePending",
    "greetingsOwnershipRecheckPending",
    "greetingsProbeOrdinaryInboxConfirmed",
    "greetingsProbePrivateRouteWon"
  ],
  "AiReplySessionTraversalCoordinator.kt": [
    "snapshotRecoveryStartedAtMs"
  ],
  "shared/recovery/PageRecoveryVerificationGate.kt": [
    "routeStates"
  ],
  "privatemessages/recovery/MessageListCheckpointVerification.kt": [
    "messageRecoveryRetryAttempt",
    "checkpointRestored",
    "checkpointForUnified",
    "checkpointRestoreSource",
    "recoveryReasonAfterObservedDetail",
    "messageRecoveryVerificationPending"
  ],
  "receivedgreetings/recovery/ReceivedGreetingsCheckpointVerification.kt": [
    "receivedGreetingsRecoveryRetryAttempt",
    "receivedGreetingsCheckpointForUnified",
    "receivedGreetingsCheckpointRestoreSource",
    "recoveryVerificationPending",
    "recoveryVerifiedForNextSnapshot"
  ],
  "receivedgreetings/observation/ReceivedGreetingsPageArrivalWatcher.kt": [
    "retryTask",
    "fallbackTask",
    "watchGeneration",
    "fallbackGeneration",
    "stabilityRetryCount"
  ],
  "shared/task/AiReplyTaskLeaseOwner.kt": [
    "delegate"
  ]
}
RUNTIME_ORDER = {
  "reset": [
    "sessionActionGeneration += 1L",
    "pageObservationCoordinator.cancelExplicitInspectionHandle()",
    "taskOwnership.resetCrossTaskGreetingsHandoffRetry()",
    "sessionTransitionTask?.cancel()",
    "recoveryTransaction.reset()",
    "messageListCheckpointVerifier.reset()",
    "receivedGreetingsCheckpointVerifier?.reset()",
    "if (!preservePendingRecovery || !recoveryContext.pending) recoveryContext.clear()",
    "invalidatePendingMessageRead()",
    "resetPairWake()",
    "taskOwnership.resetPairedRun()",
    "sessionManagerState = SessionManagerState.STOPPED",
    "taskLeaseOwner.reset(",
    "privateMessagesTraversalTaskExecutor.reset()",
    "receivedGreetingsTaskFlow?.reset()"
  ],
  "invalidatePendingMessageRead": [
    "receivedGreetingsTaskFlow?.clearModelFailureRetry()",
    "messageReadCoordinator.renewVisit()",
    "receivedGreetingsTaskFlow?.clearGreetingVisit()",
    "privateMessagesTraversalTaskExecutor.clearPrivateReadAndModelRetry()",
    "invalidateMessageReadTransaction()",
    "cancelMessageReadRetry()"
  ]
}
ADAPTER_ORDER = {
  "onAccessibilityServiceDisconnected": [
    "activeRuntime.persistCheckpointBeforeServiceInterruption(\"SERVICE_DISCONNECTED\")",
    "activeRuntime.reset("
  ],
  "onAccessibilityServiceInterrupted": [
    "activeRuntime.persistCheckpointBeforeServiceInterruption(\"SERVICE_INTERRUPTED\")",
    "activeRuntime.reset("
  ],
  "onServiceDestroyed": [
    "activeRuntime.persistCheckpointBeforeServiceInterruption(\"SERVICE_DESTROYED\")",
    "activeRuntime.reset("
  ],
  "onRunStopped": [
    "activeRuntime.reset(",
    "finally",
    "activeRuntime.clearRecoverySchedulesAfterRunStop()"
  ]
}
STATE_WIRING = [
  "sharedPageObservationCoordinator.registerRecoveryAdapter(messageListRecoveryRoute)",
  "sharedPageObservationCoordinator.registerRecoveryAdapter(receivedGreetingsRecoveryRoute)",
  "sharedPageObservationCoordinator.registerRecoveryAdapter(chatDetailRecoveryRoute)",
  "sharedManager = recoveryTransactionManager",
  "recoveryContext.recordPauseState(value == SessionManagerState.PAUSED)",
  "pageObservationCoordinator.scheduleExplicitFullInspection(delayMs, purpose, ::runFullInspection)",
  "messageListCheckpointVerifier.hasRetainedObservationPlan()",
  "taskOwnership.markPrivateQuotaReturnReady(sendConfirmationId)",
  "greetingFlow.retainConfirmedSend(",
  "privateMessagesTraversalTaskExecutor.beginPrivateFollowUpBinding(",
  "messageReadCoordinator.draftVisitToken",
  "recoveryContext.acknowledgeVerifiedCheckpoint(targetRoute, sharedProof)"
]

def ownership_violations(sources):
    issues = []
    for owner, fields in FIELDS.items():
        for field in fields:
            declaration = r"\b(?:var|val)\s+" + re.escape(field) + r"\b"
            locations = [
                name for name, source in sources.items() if field in source
                for _ in range(guard.source_match_count(declaration, source))
            ]
            if field == "regionRefreshTask":
                if locations:
                    issues.append(f"{field}: retired declaration reintroduced in {locations}")
                continue
            if locations != [owner]:
                issues.append(f"{field}: expected one declaration in {owner}, found {locations}")
    return issues

def model_failure_retry_lifecycle_violations(runtime, private_owner, greeting_owner):
    issues = []
    expected = (
        (private_owner, "private", ("recordModelFailure", "scheduleModelFailureRetry", "completeModelFailureRetry")),
        (greeting_owner, "greeting", ("recordModelFailure", "scheduleModelFailureRetry", "completeModelFailureRetry", "clearModelFailureRetry")),
    )
    for owner, lane, methods in expected:
        for method in methods:
            if guard.source_match_count(r"\bfun\s+" + re.escape(method) + r"\s*\(", owner) != 1:
                issues.append(f"missing {lane} business-owner retry transition {method}")
        for token in ("val generation = ++modelFailureLane.generation", "if (generation != modelFailureLane.generation) return@schedule",
                      "if (modelFailureLane.failure !== failure) return@schedule", "modelFailureLane.task?.cancel()"):
            if token not in owner:
                issues.append(f"{lane} owner missing retry lifetime guard " + token)
    for field in ("modelFailure", "modelFailureTask", "modelRetryAwaitingDraft"):
        if re.search(r"messageReadCoordinator\." + field + r"\s*=(?!=)", runtime):
            issues.append("runtime writes shared-read retry state " + field)
    for token in ("privateMessagesTraversalTaskExecutor.recordModelFailure(failure)",
                  "receivedGreetingsTaskFlow?.recordModelFailure(failure)",
                  "privateMessagesTraversalTaskExecutor.completeModelFailureRetry(failure",
                  "receivedGreetingsTaskFlow?.scheduleGreetingModelFailureRecovery("):
        if token not in runtime:
            issues.append("runtime is disconnected from business retry owner " + token)
    if "completeModelFailureRetry(failure)" not in greeting_owner:
        issues.append("greeting owner lost its retry completion transition")
    return issues

def method_body(source, name):
    # The checked methods are existing class-level block-bodied functions.
    lines = source.splitlines()
    pattern = r"^    (?:(?:private|override|internal) )?fun " + re.escape(name) + r"\("
    start = next((i for i, line in enumerate(lines) if re.match(pattern, line)), -1)
    if start < 0:
        return ""
    end = next((i for i in range(start + 1, len(lines)) if lines[i] == "    }"), -1)
    return "\n".join(lines[start:end + 1]) if end >= 0 else ""

def lifecycle_violations(runtime, adapter):
    issues = []
    for token in STATE_WIRING:
        if token not in runtime:
            issues.append("missing live wiring: " + token)
    for source, sequences in ((runtime, RUNTIME_ORDER), (adapter, ADAPTER_ORDER)):
        for name, tokens in sequences.items():
            body = method_body(source, name)
            cursor = -1
            for token in tokens:
                cursor = body.find(token, cursor + 1)
                if cursor < 0:
                    issues.append(name + ": missing ordered boundary " + token)
                    break
    if "override fun onTargetApplicationEvent(event: AccessibilityEventEnvelope) = runtime().schedule(event)" not in adapter:
        issues.append("mode adapter entry disconnected")
    return issues

def task_state_encapsulation_violations(sources):
    ownership_path = AI + "integration/paired/AiReplyTaskOwnership.kt"
    traversal_path = AI + "PrivateMessagesTraversalTaskExecutor.kt"
    ownership = sources.get(ownership_path, "")
    traversal = sources.get(traversal_path, "")
    issues = []
    for field in ("privateSliceQuota", "greetingSliceQuota"):
        if not re.search(r"\bprivate\s+val\s+" + field + r"\s*=\s*AiReplyTaskSliceQuota\s*\(\s*\)", ownership):
            issues.append("quota object is not private: " + field)
    for field, type_name, default in (
        ("checkpointRunGeneration", "Long", "0L"),
        ("checkpointLastSuccessfulTaskId", "String?", "null"),
        ("checkpointNextCursorKey", "String?", "null"),
        ("checkpointTraversalDirection", "String", '"BOTTOM_TO_TOP"'),
    ):
        declaration = (
            r"\bvar\s+" + field + r"\s*:\s*" + re.escape(type_name) +
            r"\s*=\s*" + re.escape(default) + r"\s*\n\s*private\s+set\b"
        )
        if not re.search(declaration, traversal):
            issues.append("checkpoint field is missing private setter: " + field)

    for path, source in sources.items():
        code = mask_kotlin_non_code(source)
        if path != ownership_path:
            for field in ("privateSliceQuota", "greetingSliceQuota"):
                if re.search(r"\b" + field + r"\b", code):
                    issues.append(path + ": external quota object access " + field)
        if path != traversal_path:
            for field in (
                "checkpointRunGeneration", "checkpointLastSuccessfulTaskId",
                "checkpointNextCursorKey", "checkpointTraversalDirection",
            ):
                if re.search(r"\b" + field + r"\s*=", code):
                    issues.append(path + ": external checkpoint write " + field)
    return issues


class CrossOwnerStateTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.sources = {name: (ROOT / AI / name).read_text(encoding="utf-8")
                       for name in (STATE_RUNTIME, *FIELDS) if name != "receivedgreetings/ReceivedGreetingsTaskFlowController.kt"}
        cls.sources["receivedgreetings/ReceivedGreetingsTaskFlowController.kt"] = (
            ROOT / AI / "receivedgreetings/ReceivedGreetingsTaskFlowController.kt"
        ).read_text(encoding="utf-8")
        cls.adapter = (ROOT / ADAPTER).read_text(encoding="utf-8")

    def test_integrated_63_migrated_declarations_have_nine_unique_owners(self):
        self.assertEqual(11, len(FIELDS))
        self.assertEqual(81, sum(len(fields) for fields in FIELDS.values()))
        self.assertEqual([], ownership_violations(self.sources))
        # The original 63-field inventory includes 62 live fields and one retired field.
        for name in self.sources:
            changed = dict(self.sources)
            changed[name] += "\nprivate var regionRefreshTask = null\n"
            self.assertTrue(ownership_violations(changed), name)

    def test_cross_owner_reset_reconnect_and_live_wiring(self):
        self.assertEqual([], lifecycle_violations(self.sources[STATE_RUNTIME], self.adapter))

    def test_model_failure_retry_lifecycle_stays_inside_read_coordinator(self):
        runtime = self.sources[STATE_RUNTIME]
        private_owner = self.sources["PrivateMessagesTraversalTaskExecutor.kt"]
        greeting_owner = self.sources["receivedgreetings/ReceivedGreetingsTaskFlowController.kt"]
        self.assertEqual([], model_failure_retry_lifecycle_violations(runtime, private_owner, greeting_owner))

        changed = dict(self.sources)
        changed[STATE_RUNTIME] = runtime + "\nmessageReadCoordinator.modelFailure = null\n"
        self.assertTrue(model_failure_retry_lifecycle_violations(changed[STATE_RUNTIME], private_owner, greeting_owner))

    def test_cross_owner_duplicate_missing_and_lifetime_mutations_rejected(self):
        for owner, fields in FIELDS.items():
            field = fields[0]
            changed = dict(self.sources)
            changed[STATE_RUNTIME] += "\nprivate var " + field + " = null\n"
            self.assertTrue(ownership_violations(changed), field)
            changed = dict(self.sources)
            del changed[owner]
            self.assertTrue(ownership_violations(changed), owner)
        for token in ("recoveryContext.recordPauseState(value == SessionManagerState.PAUSED)",
                      "taskOwnership.markPrivateQuotaReturnReady(sendConfirmationId)",
                      "if (!preservePendingRecovery || !recoveryContext.pending) recoveryContext.clear()",
                      "taskOwnership.resetPairedRun()"):
            self.assertIn(token, self.sources[STATE_RUNTIME])
            # Replacing every occurrence avoids accepting another branch's unrelated call.
            self.assertTrue(lifecycle_violations(self.sources[STATE_RUNTIME].replace(token, "Unit"), self.adapter), token)
        for token in ("activeRuntime.persistCheckpointBeforeServiceInterruption(\"SERVICE_DISCONNECTED\")",
                      "activeRuntime.clearRecoverySchedulesAfterRunStop()"):
            self.assertIn(token, self.adapter)
            self.assertTrue(lifecycle_violations(self.sources[STATE_RUNTIME], self.adapter.replace(token, "Unit")), token)

    def test_quota_objects_and_private_checkpoint_writes_are_encapsulated(self):
        ownership_path = AI + "integration/paired/AiReplyTaskOwnership.kt"
        traversal_path = AI + "PrivateMessagesTraversalTaskExecutor.kt"
        sources = {
            path.relative_to(ROOT).as_posix(): path.read_text(encoding="utf-8")
            for root in (ROOT / "business/src", ROOT / "app/src")
            for path in root.rglob("*.kt")
        }
        self.assertEqual([], task_state_encapsulation_violations(sources))

        changed = dict(sources)
        changed[ownership_path] = changed[ownership_path].replace(
            "private val privateSliceQuota =", "val privateSliceQuota =", 1
        )
        self.assertTrue(task_state_encapsulation_violations(changed))

        changed = dict(sources)
        changed[traversal_path] = changed[traversal_path].replace(
            "var checkpointRunGeneration: Long = 0L\n        private set",
            "var checkpointRunGeneration: Long = 0L", 1
        )
        self.assertTrue(task_state_encapsulation_violations(changed))

        changed = dict(sources)
        changed[AI + "AiReplyObservationRuntime.kt"] += "\nexecutor.checkpointNextCursorKey = null\n"
        self.assertTrue(task_state_encapsulation_violations(changed))

        changed = dict(sources)
        changed[AI + "AiReplyObservationRuntime.kt"] += "\ntaskOwnership.privateSliceQuota.resetRun()\n"
        self.assertTrue(task_state_encapsulation_violations(changed))

class ResponsibilityOwnershipVerifierTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        # Share only immutable checkout content, never a detector verdict.
        cls.recovery_code = dict(guard.kotlin_test_baseline())

    def test_pp_reduction_guard_accepts_current_production_graph(self):
        self.assertEqual(guard.runtime_architecture_reduction_violations(self.recovery_code), [])

    def test_pp_reduction_guard_rejects_new_runtime_file_even_with_unrelated_name(self):
        changed = dict(self.recovery_code)
        changed["core/src/main/kotlin/com/freedom/core/runtime/Extra.kt"] = "class Extra"
        self.assertTrue(any("unreviewed core/runtime source" in item
                            for item in guard.runtime_architecture_reduction_violations(changed)))

    def test_pp_reduction_guard_rejects_new_or_duplicate_declaration_in_existing_runtime(self):
        owner = "core/src/main/kotlin/com/freedom/core/runtime/PageFingerprintRouter.kt"
        for declaration in ("class AlternatePageResolver", "class PageFingerprintRouter"):
            with self.subTest(declaration=declaration):
                changed = dict(self.recovery_code)
                changed[owner] += "\n" + declaration + "\n"
                self.assertTrue(any("unreviewed core/runtime declarations" in item
                                    for item in guard.runtime_architecture_reduction_violations(changed)))

    def test_pp_reduction_guard_rejects_additional_readiness_declarations_after_diagnostic_review(self):
        owner = "core/src/main/kotlin/com/freedom/core/runtime/TargetAppReadiness.kt"
        self.assertEqual(guard.runtime_architecture_reduction_violations(self.recovery_code), [])
        for declaration in ("private enum class DiagnosticReason { EXTRA }",
                            "private class AlternateReadinessCoordinator"):
            with self.subTest(declaration=declaration):
                changed = dict(self.recovery_code)
                changed[owner] += "\n" + declaration + "\n"
                self.assertTrue(any("unreviewed core/runtime declarations" in item and owner in item
                                    for item in guard.runtime_architecture_reduction_violations(changed)))

    def test_pp_reduction_guard_rejects_new_observation_channel_in_existing_or_external_owner(self):
        root = "app/src/main/java/com/freedom/app/AppCompositionRoot.kt"
        for owner in (root, "business/src/main/kotlin/com/freedom/features/bad/Extra.kt"):
            with self.subTest(owner=owner):
                changed = dict(self.recovery_code)
                changed[owner] = changed.get(owner, "") + "\nval extra = observer.registerChannel()\n"
                self.assertTrue(any("control surface expanded" in item and "registerChannel" in item
                                    for item in guard.runtime_architecture_reduction_violations(changed)))

    def test_pp_reduction_guard_rejects_duplicate_control_reference_and_new_consumer(self):
        root = "app/src/main/java/com/freedom/app/AppCompositionRoot.kt"
        for owner in (root, "business/src/main/kotlin/com/freedom/features/bad/Extra.kt"):
            with self.subTest(owner=owner):
                changed = dict(self.recovery_code)
                changed[owner] = changed.get(owner, "") + "\nval extra = UnifiedPageObservationBus()\n"
                self.assertTrue(any("control surface expanded" in item and "UnifiedPageObservationBus" in item
                                    for item in guard.runtime_architecture_reduction_violations(changed)))

    def test_pp_reduction_guard_rejects_retired_page_control_symbols_anywhere(self):
        owner = "business/src/main/kotlin/com/freedom/features/bad/Extra.kt"
        for name in sorted(guard.RETIRED_PAGE_CONTROL_SYMBOLS):
            with self.subTest(name=name):
                changed = dict(self.recovery_code)
                changed[owner] = "val extra = " + name + "()"
                self.assertTrue(any("control surface expanded" in item and name in item
                                    for item in guard.runtime_architecture_reduction_violations(changed)))

    def test_pp_reduction_guard_rejects_retired_shared_observation_reset_alias(self):
        owner = "core/src/main/kotlin/com/freedom/core/runtime/PageObservationCoordinator.kt"
        changed = dict(self.recovery_code)
        changed[owner] += "\nfun reset() = resetAll()\n"
        self.assertTrue(any("retired shared observation reset alias" in item
                            for item in guard.runtime_architecture_reduction_violations(changed)))
        # A feature-local reset remains valid and is not a retired global entry.
        feature = "business/src/main/kotlin/com/freedom/features/aireply/shared/read/MomoPageObservationCoordinator.kt"
        changed = dict(self.recovery_code)
        changed[feature] += "\nfun reset() = Unit\n"
        self.assertEqual(guard.runtime_architecture_reduction_violations(changed), [])

    def test_pp_reduction_guard_permits_retiring_debt_and_ignores_comments(self):
        changed = dict(self.recovery_code)
        root = "app/src/main/java/com/freedom/app/AppCompositionRoot.kt"
        changed[root] = changed[root].replace("UnifiedPageObservationBus", "")
        changed.pop("app/src/main/java/com/freedom/application/runtime/EntryPageObservationRetry.kt")
        changed[root] += guard.mask_kotlin_non_code(
            '\n// UnifiedPageObservationBus() observer.registerChannel()\n'
            'val diagnostic = "PageRuntimeSessionState"\n'
        )
        self.assertEqual(guard.runtime_architecture_reduction_violations(changed), [])

    def test_p0_authority_guard_accepts_current_production_graph(self):
        self.assertEqual(guard.architecture_authority_violations(self.recovery_code), [])

    def test_p0_authority_guard_rejects_duplicate_or_missing_declarations(self):
        changed = dict(self.recovery_code)
        changed["business/src/main/kotlin/com/freedom/features/bad/BadCoordinator.kt"] = \
            "class TaskCoordinator()\n"
        self.assertTrue(any("declared exactly once" in item and "TaskCoordinator" in item
                            for item in guard.architecture_authority_violations(changed)))

        changed = dict(self.recovery_code)
        owner = guard.P0_AUTHORITY_DECLARATIONS["TaskCoordinator"]
        changed.pop(owner)
        self.assertTrue(any("declared exactly once" in item and "TaskCoordinator" in item
                            for item in guard.architecture_authority_violations(changed)))

    def test_p0_authority_guard_rejects_new_construction_and_extra_owner_instance(self):
        changed = dict(self.recovery_code)
        changed["business/src/main/kotlin/com/freedom/features/bad/NewTask.kt"] = \
            "val unapproved = TaskCoordinator(ownership)\n"
        self.assertTrue(any("construction drift" in item and "TaskCoordinator" in item
                            for item in guard.architecture_authority_violations(changed)))

        changed = dict(self.recovery_code)
        owner = "app/src/main/java/com/freedom/app/AppCompositionRoot.kt"
        changed[owner] += "\nval unintended = UiOperationOwnershipCoordinator()\n"
        self.assertTrue(any("construction drift" in item and "UiOperationOwnershipCoordinator" in item
                            for item in guard.architecture_authority_violations(changed)))

    def test_p0_authority_guard_freezes_per_route_recovery_owners(self):
        changed = dict(self.recovery_code)
        changed["business/src/main/kotlin/com/freedom/features/bad/OtherRecovery.kt"] = \
            "val unapproved = UnifiedRecoveryTransactionStateMachine()\n"
        self.assertTrue(any("construction drift" in item and "UnifiedRecoveryTransactionStateMachine" in item
                            for item in guard.architecture_authority_violations(changed)))

    def test_p0_authority_guard_limits_existing_transition_factories(self):
        changed = dict(self.recovery_code)
        browse = "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt"
        changed[browse] += "\nval unintended = PageObservationCoordinator(taskScheduler)\n"
        self.assertTrue(any("construction drift" in item and "PageObservationCoordinator" in item
                            for item in guard.architecture_authority_violations(changed)))

        changed = dict(self.recovery_code)
        wiring = "business/src/main/kotlin/com/freedom/features/aireply/shared/recovery/CheckpointVerificationWiring.kt"
        changed[wiring] += "\nval unintended = RecoveryEventDispatcher(UnifiedRecoveryTransactionStateMachine())\n"
        violations = guard.architecture_authority_violations(changed)
        self.assertTrue(any("construction drift" in item and "RecoveryEventDispatcher" in item
                            for item in violations))
        self.assertTrue(any("construction drift" in item and "UnifiedRecoveryTransactionStateMachine" in item
                            for item in violations))

    def test_p0_authority_guard_rejects_alias_and_typealias_bypasses(self):
        changed = dict(self.recovery_code)
        changed["business/src/main/kotlin/com/freedom/features/bad/OtherObserver.kt"] = (
            "import com.freedom.core.runtime.PageObservationCoordinator as Observer\n"
            "val local = Observer(scheduler)\n"
        )
        self.assertTrue(any("alias bypass" in item
                            for item in guard.architecture_authority_violations(changed)))

        changed = dict(self.recovery_code)
        changed["business/src/main/kotlin/com/freedom/features/bad/OtherObserver.kt"] = \
            "typealias Shadow = com.freedom.core.runtime.TaskCoordinator\n"
        self.assertTrue(any("typealias bypass" in item
                            for item in guard.architecture_authority_violations(changed)))

    def test_p0_authority_guard_ignores_comments_and_literals(self):
        changed = dict(self.recovery_code)
        changed["business/src/main/kotlin/com/freedom/features/bad/Documentation.kt"] = \
            guard.mask_kotlin_non_code(
                '// TaskCoordinator() is documentation\n'
                'val help = "UiOperationOwnershipCoordinator()"\n'
                '/* class RecoveryScheduler() */\n'
            )
        self.assertEqual(guard.architecture_authority_violations(changed), [])

    def test_account_browse_runtime_owns_immutable_session_snapshot(self):
        state_path = "business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseSessionState.kt"
        runtime_path = "business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseRuntime.kt"
        adapter_path = "app/src/main/java/com/freedom/adapters/accessibility/android/Workflow.kt"
        state_code = """
            internal class AccountBrowseSessionStateOwner {
                data class AccountBrowseSessionSnapshot(val pauseReason: String = "")
            }
        """
        runtime_code = """
            private val sessionStateOwner = AccountBrowseSessionStateOwner()
            val session: AccountBrowseSessionStatePort = sessionStateOwner.port
        """
        base = {state_path: state_code, runtime_path: runtime_code}
        self.assertEqual(guard.account_browse_state_ownership_leaks(base, state_code), [])

        leaking_adapter = dict(base)
        leaking_adapter[adapter_path] = "private val owner = AccountBrowseSessionStateOwner()"
        self.assertEqual(
            guard.account_browse_state_ownership_leaks(leaking_adapter, state_code),
            [adapter_path],
        )

        mutable_snapshot = state_code.replace("val pauseReason", "var pauseReason")
        self.assertEqual(
            guard.account_browse_state_ownership_leaks(base, mutable_snapshot),
            [state_path],
        )

    def test_account_browse_session_owner_cannot_be_constructed_outside_runtime(self):
        state_path = "business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseSessionState.kt"
        runtime_path = "business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseRuntime.kt"
        other_path = "business/src/test/kotlin/com/freedom/features/accountbrowse/RuntimeTest.kt"
        state_code = "internal class AccountBrowseSessionStateOwner { data class AccountBrowseSessionSnapshot(val pauseReason: String = "") }"
        code = {
            state_path: state_code,
            runtime_path: "private val sessionStateOwner = AccountBrowseSessionStateOwner()\nval session: AccountBrowseSessionStatePort = sessionStateOwner.port",
            other_path: "val owner = AccountBrowseSessionStateOwner()",
        }
        self.assertEqual(guard.account_browse_state_ownership_leaks(code, state_code), [other_path])


class ConfigurationOwnershipBoundaryTest(unittest.TestCase):
    """Configuration ownership contracts from 19ab986."""
    # FloatingActionEntryPointBoundaryTest#configurationSectionsUseTheFinalShortLabels
    def test_configurationSectionsUseTheFinalShortLabels(self):
        config = (ROOT / "app/src/main/java/com/freedom/ui/config/ConfigPanel.kt").read_text(encoding="utf-8")
        self.assertTrue(("addSectionTitle(body, \"配置\")" in config))
        self.assertTrue(("addSectionTitle(body, \"权限\", top = 24)" in config))
        self.assertFalse(("脚本配置" in config))
        self.assertFalse(("权限设置" in config))

    # FloatingActionEntryPointBoundaryTest#modalEditorsSharePresentationButKeepFieldSpecificValidation
    def test_modalEditorsSharePresentationButKeepFieldSpecificValidation(self):
        ui = (ROOT / "app/src/main/java/com/freedom/ui/theme/FreedomUi.kt").read_text(encoding="utf-8")
        home = (ROOT / "app/src/main/java/com/freedom/ui/config/ConfigurationHome.kt").read_text(encoding="utf-8")
        personalization = (ROOT / "app/src/main/java/com/freedom/ui/config/PersonalizationScreen.kt").read_text(encoding="utf-8")
        model = (ROOT / "app/src/main/java/com/freedom/ui/config/AiModelConfigurationScreen.kt").read_text(encoding="utf-8")
        target = (ROOT / "app/src/main/java/com/freedom/ui/config/TargetAppEditor.kt").read_text(encoding="utf-8")
        main = (ROOT / "app/src/main/java/com/freedom/MainActivity.kt").read_text(encoding="utf-8")
        for it in [home, model, target, main]:
            self.assertTrue(("FreedomUi.editorInput(" in it))
            self.assertTrue(("FreedomUi.createEditorDialog(" in it))
            self.assertTrue(("FreedomUi.showEditorDialog(" in it))
        self.assertTrue(("SOFT_INPUT_ADJUST_RESIZE" in ui))
        self.assertTrue((".setPositiveButton(positiveLabel, null)" in ui))
        self.assertTrue(((len(home.split("FreedomUi.parseEditorInteger(")) - 1) == 3))
        self.assertFalse(("FreedomUi.parseEditorInteger(" in personalization))
        self.assertTrue(("imageSendThresholdValidationError(parsed)" in home))
        self.assertTrue(("parameters.imageSendThreshold > parsed" in home))
        self.assertTrue(("apiKey = input.text.toString().trim()" in model))
        self.assertTrue(("isSaveEnabled = false" in model))
        self.assertTrue(("View.IMPORTANT_FOR_AUTOFILL_NO" in model))
        self.assertTrue(("模型名称不能为空" in model))
        self.assertTrue(("packagePattern.matches(value)" in target))
        self.assertTrue(("multiline = true" in main))
        self.assertFalse(("parseEditorInteger(" in model))
        self.assertFalse(("parseEditorInteger(" in target))

    # FloatingActionEntryPointBoundaryTest#filterPanelPersistsActivityTimeAlongsideDistanceAndAgePreferences
    def test_filterPanelPersistsActivityTimeAlongsideDistanceAndAgePreferences(self):
        home = (ROOT / "app/src/main/java/com/freedom/ui/config/ConfigurationHome.kt").read_text(encoding="utf-8")
        model = (ROOT / "app/src/main/java/com/freedom/application/TaskLaunchParameters.kt").read_text(encoding="utf-8")
        store = (ROOT / "app/src/main/java/com/freedom/data/TaskLaunchParametersStore.kt").read_text(encoding="utf-8")
        policy = (ROOT / "business/src/main/kotlin/com/freedom/features/aireply/policy/ConversationFilterPolicy.kt").read_text(encoding="utf-8")
        self.assertTrue(("筛选条件" in home))
        self.assertTrue(("text = \"活跃时间\"" in home))
        self.assertTrue(("text = \"分钟（0为不限）\"" in home))
        activeRow = home.split("val activeTimeRow =", 1)[-1].split("val distanceRow =", 1)[0]
        self.assertTrue(("setOnClickListener" in activeRow))
        self.assertTrue(("showNumberEditor(" in activeRow))
        self.assertTrue(("title = \"活跃时间\"" in activeRow))
        self.assertTrue(("value = parameters.maxLastActiveMinutes" in activeRow))
        self.assertTrue(("suffix = \"分钟\"" in activeRow))
        self.assertTrue(("value < 0" in activeRow))
        self.assertTrue(("saveParameters(parameters.copy(maxLastActiveMinutes = value))" in activeRow))
        self.assertTrue(("activeTimeValue?.apply" in home))
        self.assertTrue(("text = updated.maxLastActiveMinutes.toString()" in home))
        self.assertTrue(("callbacks.onTaskParametersChanged(updated)" in home))
        self.assertTrue(("private fun showNumberEditor(" in home))
        self.assertTrue(("FreedomUi.createEditorDialog(activity, title, content)" in home))
        self.assertTrue(("FreedomUi.showEditorDialog(dialog, activity, ::dp, input)" in home))
        self.assertTrue(("FreedomUi.parseEditorInteger(input.text.toString())" in home))
        self.assertTrue(("onSave(parsed)" in home))
        self.assertTrue(("val maxLastActiveMinutes: Int = ConversationFilterSettings.DEFAULT_MAX_LAST_ACTIVE_MINUTES" in model))
        self.assertTrue(("const val DEFAULT_MAX_LAST_ACTIVE_MINUTES = 0" in policy))
        self.assertTrue(("KEY_MAX_LAST_ACTIVE_MINUTES = \"max_last_active_minutes\"" in store))
        self.assertTrue(("maxLastActiveMinutes = readMaxLastActiveMinutes()" in store))
        self.assertTrue(("val default = ConversationFilterSettings.DEFAULT_MAX_LAST_ACTIVE_MINUTES" in store))
        self.assertTrue(("if (!preferences.contains(KEY_MAX_LAST_ACTIVE_MINUTES))" in store))
        migration = store.split("if (!preferences.contains(KEY_MAX_LAST_ACTIVE_MINUTES))", 1)[-1].split("return preferences.getInt", 1)[0]
        self.assertTrue(("putInt(KEY_MAX_LAST_ACTIVE_MINUTES, default)" in migration))
        self.assertTrue((".remove(LEGACY_KEY_ONLINE_ONLY).apply()" in migration))
        self.assertTrue(("getInt(KEY_MAX_LAST_ACTIVE_MINUTES, default).coerceAtLeast(0)" in store))
        self.assertTrue(("putInt(KEY_MAX_LAST_ACTIVE_MINUTES, parameters.maxLastActiveMinutes.coerceAtLeast(0))" in store))
        self.assertTrue(("LEGACY_KEY_ONLINE_ONLY = \"online_only\"" in store))
        self.assertFalse(("在线状态" in home))
        self.assertFalse(("filterChip(\"不限\"" in home))
        self.assertFalse(("filterChip(\"仅在线\"" in home))
        self.assertFalse(("onlineOnly" in home))
        self.assertFalse(("onlineOnly" in model))
        self.assertFalse(("getBoolean(KEY_ONLINE_ONLY" in store))
        self.assertFalse(("getBoolean(LEGACY_KEY_ONLINE_ONLY" in store))
        self.assertFalse(("putBoolean(KEY_ONLINE_ONLY" in store))
        self.assertFalse(("putBoolean(LEGACY_KEY_ONLINE_ONLY" in store))
        self.assertTrue(("title = \"最大距离\"" in home))
        self.assertTrue(("title = \"最低年龄\"" in home))
        self.assertTrue(("title = \"最高年龄\"" in home))
        self.assertTrue(("saveParameters(parameters.copy(maxDistanceKm = value))" in home))
        self.assertTrue(("saveParameters(parameters.copy(minAge = value))" in home))
        self.assertTrue(("saveParameters(parameters.copy(maxAge = value))" in home))
        self.assertTrue(("val maxDistanceKm: Int = 0" in model))
        self.assertTrue(("val minAge: Int = 0" in model))
        self.assertTrue(("val maxAge: Int = 0" in model))
        self.assertTrue(("getInt(KEY_MAX_DISTANCE_KM, 0).coerceAtLeast(0)" in store))
        self.assertTrue(("getInt(KEY_MIN_AGE, 0).coerceIn(0, 120)" in store))
        self.assertTrue(("getInt(KEY_MAX_AGE, 0).coerceIn(0, 120)" in store))
        self.assertTrue(("putInt(KEY_MAX_DISTANCE_KM, parameters.maxDistanceKm.coerceAtLeast(0))" in store))
        self.assertTrue(("putInt(KEY_MIN_AGE, parameters.minAge.coerceIn(0, 120))" in store))
        self.assertTrue(("putInt(KEY_MAX_AGE, parameters.maxAge.coerceIn(0, 120))" in store))


class LauncherConfigurationBoundaryTest(unittest.TestCase):
    # FloatingActionEntryPointBoundaryTest#imageAndInterceptionThresholdsLiveInLauncherAndPersistAsPreferences
    def test_imageAndInterceptionThresholdsLiveInLauncherAndPersistAsPreferences(self):
        home = (ROOT / "app/src/main/java/com/freedom/ui/config/ConfigurationHome.kt").read_text(encoding="utf-8")
        homeOnly = home
        personalization = (ROOT / "app/src/main/java/com/freedom/ui/config/PersonalizationScreen.kt").read_text(encoding="utf-8")
        model = (ROOT / "app/src/main/java/com/freedom/application/TaskLaunchParameters.kt").read_text(encoding="utf-8")
        store = (ROOT / "app/src/main/java/com/freedom/data/TaskLaunchParametersStore.kt").read_text(encoding="utf-8")
        self.assertFalse("回复数量限制" in homeOnly)
        self.assertTrue("messageInterceptionPreferenceRow()" in home)
        self.assertTrue("图片预回复" in home)
        self.assertFalse("messageInterceptionPreferenceRow()" in personalization)
        self.assertFalse("图片预回复" in personalization)
        self.assertFalse("回复行为设置" in personalization)
        layout = home.split("fun create(): View", 1)[-1].split("private fun installLeftEdgeGesture", 1)[0]
        order = ["content.addView(buildTargetSection()","content.addView(buildPersonalizationRow(), spaced(18))","content.addView(messageInterceptionPreferenceRow()","content.addView(imagePreReplyPreferenceRow()","content.addView(buildFilterPanel()","root.addView(buildRunFooter()"]
        self.assertTrue(all(item in layout for item in order))
        self.assertTrue(all(layout.find(a) < layout.find(b) for a, b in zip(order, order[1:])))
        self.assertTrue("isFillViewport = true" in layout)
        self.assertTrue("content.addView(View(activity), LinearLayout.LayoutParams(-1, 0, 1f))" in layout)
        footer = home.split("private fun buildRunFooter()", 1)[-1].split("private fun buildTargetSection()", 1)[0]
        self.assertTrue("R.drawable.ic_run_start" in footer)
        self.assertTrue("LinearLayout.LayoutParams(dp(68), dp(68))" in footer)
        self.assertTrue("callbacks.onRunClick()" in footer)
        main = (ROOT / "app/src/main/java/com/freedom/MainActivity.kt").read_text(encoding="utf-8")
        self.assertTrue("onImageResourceImportRequested = ::launchImageResourceImport" in main)
        self.assertTrue("onImageResourceClearRequested = ::clearImportedImageResources" in main)
        self.assertTrue(len(main.split("configurationHome?.refreshTaskParameters()")) - 1 == 2)
        self.assertTrue("messageInterceptionThreshold" in model)
        self.assertTrue("imageSendThreshold" in model)
        self.assertTrue("imageResourceUris" in model)
        self.assertTrue("KEY_MESSAGE_INTERCEPTION_THRESHOLD" in store)
        self.assertTrue("KEY_IMAGE_SEND_THRESHOLD" in store)
        self.assertTrue("KEY_IMAGE_RESOURCE_URIS" in store)
        self.assertTrue("回复消息满足后发送图片 / 0 不开启" in home)
        self.assertTrue("callbacks.onImageResourceImportRequested()" in home)
        self.assertTrue("callbacks.onImageResourceClearRequested()" in home)

    # FloatingActionEntryPointBoundaryTest#chatPersonalizationUsesProviderNeutralDropdownsAndModelSettingsLiveInConfigMenu
    def test_chatPersonalizationUsesProviderNeutralDropdownsAndModelSettingsLiveInConfigMenu(self):
        personalization = (ROOT / "app/src/main/java/com/freedom/ui/config/PersonalizationScreen.kt").read_text(encoding="utf-8")
        preferences = (ROOT / "business/src/main/kotlin/com/freedom/features/aireply/ai/AiReplyPersonalization.kt").read_text(encoding="utf-8")
        configMenu = (ROOT / "app/src/main/java/com/freedom/ui/config/ConfigPanel.kt").read_text(encoding="utf-8")
        modelScreen = (ROOT / "app/src/main/java/com/freedom/ui/config/AiModelConfigurationScreen.kt").read_text(encoding="utf-8")
        activity = (ROOT / "app/src/main/java/com/freedom/MainActivity.kt").read_text(encoding="utf-8")
        for label in ["性格风格","语言风格","回复长度","情绪表达程度","幽默程度","主动互动程度"]:
            self.assertIn('label = "' + label + '"', personalization)
        self.assertTrue("Spinner.MODE_DROPDOWN" in personalization)
        self.assertTrue("InputFilter.LengthFilter" in personalization)
        self.assertTrue("systemPromptInstructions()" in preferences)
        self.assertTrue("MAX_CUSTOM_INSTRUCTION_LENGTH = 500" in preferences)
        self.assertTrue("AI 模型配置" in configMenu)
        self.assertTrue("callbacks.onAiModelConfiguration()" in configMenu)
        self.assertTrue("onAiModelConfiguration = ::showAiModelConfigurationPage" in activity)
        self.assertFalse("private fun cloudConsentPreferenceRow()" in modelScreen)
        self.assertFalse("private fun confirmClearApiKey()" in modelScreen)
        self.assertFalse("private val cloudConsentGranted:" in modelScreen)
        self.assertFalse("private val onClearApiKey:" in modelScreen)
        self.assertTrue("onCloudConsentChanged(next.apiKey.isNotBlank())" in modelScreen)
        self.assertTrue("apiKey = input.text.toString().trim()" in modelScreen)
        self.assertTrue("val saved = runCatching { onSave(next).getOrThrow() }" in modelScreen)
        self.assertTrue("if (saved.isSuccess && updateConsent)" in modelScreen)
        self.assertTrue("saved.onSuccess {" in modelScreen)
        self.assertTrue("}.onFailure { failure ->" in modelScreen)
        self.assertTrue("val worker = Thread({" in modelScreen)
        self.assertTrue("activity.runOnUiThread {" in modelScreen)
        self.assertTrue("onSaved(consentFailure)" in modelScreen)
        self.assertTrue("input.error = failure.message" in modelScreen)
        self.assertTrue(modelScreen.find("val worker = Thread({") < modelScreen.find("val saved = runCatching { onSave(next).getOrThrow() }") < modelScreen.find("if (saved.isSuccess && updateConsent)") < modelScreen.find("onCloudConsentChanged(next.apiKey.isNotBlank())"))
        self.assertTrue("onCloudConsentChanged = aiModelCloudConsent::setGranted" in activity)
        self.assertFalse("onClearApiKey =" in activity)
        self.assertFalse("cloudConsentGranted =" in activity)
        self.assertFalse("modelConfigurationPreferenceRow()" in personalization)
        self.assertFalse("cloudConsentPreferenceRow()" in personalization)

class DataAdapterAccessBoundaryTest(unittest.TestCase):
    def app_files_outside_data(self):
        root = ROOT / "app/src/main/java/com/freedom"
        data = root / "data"
        files = sorted(path for path in root.rglob("*.kt") if path.is_file() and data not in path.parents)
        self.assertTrue(files, "App source scope must not be empty")
        return files

    # ArchitectureBoundaryTest#monitorStoreImplementationIsConfinedToDataAdapters
    def test_monitorStoreImplementationIsConfinedToDataAdapters(self):
        violations = [str(file.relative_to(ROOT)) for file in self.app_files_outside_data()
                      if re.search(r"\bMonitorStore\s*\.\s*[A-Za-z_]", file.read_text(encoding="utf-8"))]
        self.assertFalse(violations, "MonitorStore must be accessed only inside Data:\n" + "\n".join(violations))

    # ArchitectureBoundaryTest#sharedPreferencesAccessIsConfinedToDataAdapters
    def test_sharedPreferencesAccessIsConfinedToDataAdapters(self):
        violations = [str(file.relative_to(ROOT)) for file in self.app_files_outside_data()
                      if any(token in file.read_text(encoding="utf-8") for token in
                             ("getSharedPreferences(", "SharedPreferences.Editor", "android.content.SharedPreferences"))]
        self.assertFalse(violations, "SharedPreferences access must be confined to Data:\n" + "\n".join(violations))


class HistoricalAdapterA02BoundaryTest(unittest.TestCase):
    # ArchitectureBoundaryTest#momoPageConfigurationIsOwnedByTheMomoSocialAdapter
    def test_momoPageConfigurationIsOwnedByTheMomoSocialAdapter(self):
        service = (ROOT / "app/src/main/java/com/freedom/accessibility/FreedomAccessibilityService.kt")
        serviceSource = service.read_text(encoding="utf-8")
        forbiddenServiceSymbols = [ "MomoSocialAdapter.Config", "MomoPageInspector.Config", "MomoNavigationController.Config", "MomoFeedGestureController.Config", "MOMO_HOME_NAV_LABELS", "MOMO_DYNAMIC_TAB_LABEL", "PAGE_FINGERPRINT_MAX_NODES", "MIN_DETAIL_NODE_COUNT" ]
        leakedSymbols = [item for item in forbiddenServiceSymbols if item in serviceSource]
        self.assertTrue(not leakedSymbols, "Momo page configuration must not be assembled by FreedomAccessibilityService:")
        adapter = (ROOT / "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt")
        adapterSource = adapter.read_text(encoding="utf-8")
        self.assertTrue(("createDefaultConfig()" in adapterSource), "Momo adapter must own its default page configuration")
        self.assertTrue(("private val config: Config = createDefaultConfig()" in adapterSource), "Momo adapter must retain an instance config initialized from its default factory")
        self.assertTrue(("MOMO_DYNAMIC_TAB_LABEL = \"动态\"" in adapterSource), "Momo adapter must own the dynamic-tab labels")

class RetiredDuplicateBoundaryTest(unittest.TestCase):
    # ArchitectureBoundaryTest#removedLegacyDuplicateImplementationsStayAbsent
    def test_removedLegacyDuplicateImplementationsStayAbsent(self):
        removed_paths = [
            "app/src/main/java/com/freedom/accessibility/chat/momo/MomoChatPageInspector.kt",
            "app/src/main/java/com/freedom/accessibility/chat/momo/MomoChatPageModels.kt",
            "app/src/main/java/com/freedom/data/MonitorActions.kt",
            "app/src/main/java/com/freedom/core/accessibility/AccessibilityEventRouter.kt",
            "app/src/main/java/com/freedom/core/runtime/RunCoordinator.kt",
            "business/src/main/kotlin/com/freedom/features/aireply/AiReplyMessageObservationCoordinator.kt",
            "business/src/main/kotlin/com/freedom/features/aireply/AiReplyReceivedGreetingsCoordinator.kt",
            "business/src/main/kotlin/com/freedom/features/aireply/ReceivedGreetingsPageArrivalListener.kt",
            "business/src/main/kotlin/com/freedom/features/aireply/ReceivedGreetingsRetrySchedule.kt",
            "app/src/test/java/com/freedom/accessibility/chat/momo/MomoChatPageClassifierTest.kt",
            "app/src/test/java/com/freedom/runtime/RunModeTest.kt",
            "app/src/test/java/com/freedom/core/accessibility/AccessibilityEventRouterTest.kt",
            "app/src/test/java/com/freedom/core/runtime/RunCoordinatorTest.kt",
        ]
        roots = ("core/src/main/kotlin", "business/src/main/kotlin",
                 "gesture/gesture-api/src/main/kotlin", "gesture/gesture-core/src/main/kotlin",
                 "gesture/gesture-runtime/src/main/kotlin", "gesture/gesture-android/src/main/kotlin")
        candidates = set(removed_paths)
        for path in removed_paths:
            if path.startswith("app/src/main/java/"):
                candidates.update(root + "/" + path.removeprefix("app/src/main/java/") for root in roots)
        self.assertFalse([p for p in sorted(candidates) if (ROOT / p).exists()],
                         "Legacy duplicate implementations must remain absent")
        base = ROOT / "business/src/main/kotlin/com/freedom/features/aireply"
        lifecycle = (base / "receivedgreetings/ReceivedGreetingsTaskController.kt").read_text(encoding="utf-8")
        flow = (base / "receivedgreetings/ReceivedGreetingsTaskFlowController.kt").read_text(encoding="utf-8")
        self.assertNotIn("recoveryRetryCount", lifecycle)
        self.assertNotIn("nextRecoveryRetryPlan", flow)
        self.assertNotIn("ReceivedGreetingsRetrySchedule", flow)
