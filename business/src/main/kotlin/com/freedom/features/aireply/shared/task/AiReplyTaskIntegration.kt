package com.freedom.features.aireply.shared.task

import com.freedom.core.runtime.PageObservationCoordinator
import com.freedom.core.runtime.PageRecoveryRouteAdapter
import com.freedom.core.runtime.TaskScheduler
import com.freedom.core.runtime.ScheduledTask
import com.freedom.core.runtime.TaskLease
import com.freedom.features.aireply.ObservationStatus
import com.freedom.features.aireply.shared.read.AiReplyPageReadPurpose
import com.freedom.features.aireply.domain.message.ChatMessageBatch
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.conversation.domain.contact.ContactRowIdentity
import com.freedom.features.aireply.shared.reply.AiReplyPreSendModelFailure
import com.freedom.features.aireply.shared.reply.ReplySendTransactionOutcome
import com.freedom.features.recovery.RecoveryScheduleRepository
import com.freedom.features.recovery.RecoveryCheckpointRestoreSource
import com.freedom.features.recovery.RecoveryCheckpointVerificationResult
import com.freedom.features.recovery.UnifiedRecoveryTransactionManager

/** Opaque optional composition of the existing AI task integrations. */
public class AiReplyTaskIntegration internal constructor(
    internal val loadTaskRecoveryCheckpoint: () -> TaskRecoveryCheckpointEvidence?,
    internal val recoveryRoute: PageRecoveryRouteAdapter,
    internal val deferGreetingSendForManualReturn: () -> Boolean,
    internal val onGreetingDraftConversationObserved:
        (ChatMessageBatch, ChatPageSnapshot, ContactRowIdentity?, String, String, String) -> Boolean,
    internal val verifyGreetingPreSendModelFailure: (AiReplyPreSendModelFailure, ChatPageSnapshot) -> Boolean,
    internal val onGreetingModelFailureDeferred: (AiReplyPreSendModelFailure) -> Unit,
    internal val greetingNoReplyCompleted: (String, String) -> Boolean,
    internal val onVerifiedGreetingEntryRouteRecheck: () -> Boolean,
    internal val onRecoveredGreetingSendTransaction:
        (ChatMessageBatch, ChatPageSnapshot, String, String) -> ReplySendTransactionOutcome,
    private val receivedGreetingsFlowFactory: (
        AiReplyTaskLeasePort,
        TaskScheduler,
        PageObservationCoordinator,
        () -> Boolean,
        () -> Unit,
        () -> Unit,
        () -> Long
    ) -> AiReplyTaskFlow,
    private val receivedGreetingsVerifierFactory: (
        TaskScheduler,
        () -> String,
        () -> Long,
        () -> Boolean,
        (Long) -> Unit,
        (String) -> Unit,
        RecoveryScheduleRepository?,
        UnifiedRecoveryTransactionManager?
    ) -> AiReplyTaskCheckpointVerification
) {
    internal fun buildReceivedGreetingsFlow(
        ownership: AiReplyTaskLeasePort,
        scheduler: TaskScheduler,
        pageObservationCoordinator: PageObservationCoordinator,
        sessionRunStarted: () -> Boolean,
        requestFallbackCheck: () -> Unit,
        requestSnapshot: () -> Unit,
        fallbackDelayMs: () -> Long
    ): AiReplyTaskFlow = receivedGreetingsFlowFactory(
        ownership,
        scheduler,
        pageObservationCoordinator,
        sessionRunStarted,
        requestFallbackCheck,
        requestSnapshot,
        fallbackDelayMs
    )

    internal fun buildReceivedGreetingsCheckpointVerifier(
        scheduler: TaskScheduler,
        targetPackage: () -> String,
        currentRunGeneration: () -> Long,
        shouldObserveReadOnly: () -> Boolean,
        scheduleFullInspection: (Long) -> Unit,
        onLog: (String) -> Unit,
        scheduleRepository: RecoveryScheduleRepository?,
        recoveryTransactionManager: UnifiedRecoveryTransactionManager?
    ): AiReplyTaskCheckpointVerification = receivedGreetingsVerifierFactory(
        scheduler,
        targetPackage,
        currentRunGeneration,
        shouldObserveReadOnly,
        scheduleFullInspection,
        onLog,
        scheduleRepository,
        recoveryTransactionManager
    )
}

/** Task-owned durable record metadata; the original record never leaves its owner. */
internal interface TaskRecoveryCheckpointEvidence {
    val savedAtEpochMs: Long
}

/** Verification boundary; the registered task owns all mutable verification state. */
internal interface AiReplyTaskCheckpointVerification {
    var taskCheckpoint: TaskRecoveryCheckpointEvidence?
    var taskCheckpointRestoreSource: RecoveryCheckpointRestoreSource
    var recoveryVerificationPending: Boolean
    var recoveryVerifiedForNextSnapshot: Boolean
    var taskRecoveryRetryAttempt: Int
    fun retainGreetingResumeProof()
    fun clearGreetingResumeProof()
    fun observe(
        checkpoint: TaskRecoveryCheckpointEvidence,
        checkpointId: String,
        recoveryReason: String,
        restoreSource: RecoveryCheckpointRestoreSource,
        snapshot: ChatPageSnapshot,
        pageFingerprint: String,
        routeVerified: Boolean,
        executionPhase: String,
        observationGeneration: Long
    ): RecoveryCheckpointVerificationResult
    fun reject(observationGeneration: Long): RecoveryCheckpointVerificationResult
    fun deferResume()
    fun completeResume(): Boolean
    fun hasActiveVerification(): Boolean
    fun reset()
}

/** Fresh host facts supplied to the task; business-specific row and page evidence stays in its owner. */
internal data class TaskAdmissionFacts(
    val sessionRunStarted: Boolean,
    val aiReplyActive: Boolean,
    val taskActive: Boolean,
    val taskOwned: Boolean,
    val recoveryPending: Boolean,
    val recoverySourceTaskId: String?,
    val recoveryRunGeneration: Long,
    val runGeneration: Long,
    val visitToken: String,
    val targetPackage: () -> String,
    val currentTaskLease: () -> TaskLease?,
    val hasTaskCoordinator: Boolean
)

/** Evidence-only projection of one task page observation, never an operation permit. */
internal data class TaskArrivalEvidence(
    val confirmed: Boolean,
    val transitionPending: Boolean,
    val ordinaryRouteEligible: Boolean,
    val canReleaseOwnershipRecheck: Boolean,
    val diagnosticCode: String
)

/** Outcome of one attempted task admission, with a redacted diagnostic reason. */
internal data class TaskStartOutcome(val started: Boolean, val reason: String)

/** Operations consumed by the common runtime. Implementations retain all business state,
 * page ports, concrete binding objects and verification decisions in their task owner. */
internal interface AiReplyTaskFlow {
    val isActive: Boolean

    val awaitingNormalInboxAfterReturn: Boolean

    val hasPageAdapter: Boolean

    val currentVisitEvidence: TaskVisitEvidence?

    val hasConfirmedSendHold: Boolean

    fun recordModelFailure(failure: AiReplyPreSendModelFailure)

    fun scheduleGreetingModelFailureRecovery(
        delayMs: Long,
        scheduler: TaskScheduler,
        context: () -> TaskAdmissionFacts,
        readFreshPage: () -> ChatPageSnapshot?,
        sendConfirmationPending: () -> Boolean,
        sendControlRecoveryPending: () -> Boolean,
        conversationDraftPending: () -> Boolean,
        verifyPreSendModelFailure: (AiReplyPreSendModelFailure, ChatPageSnapshot) -> Boolean,
        readVisibleMessages: (ChatPageSnapshot) -> Unit,
        scheduleRecovery: (Long) -> Unit,
        ownerCurrent: (TaskVisitEvidence) -> Boolean,
        sourceCurrent: (TaskVisitEvidence) -> Boolean,
        onModelFailureDeferred: (AiReplyPreSendModelFailure) -> Unit,
        invalidateMessageRead: () -> Unit,
        scheduleFullInspection: (Long) -> Unit,
        returnInspectionDelayMs: Long,
        safeRecheckDelayMs: Long,
        onLog: (String) -> Unit
    ): Boolean

    fun ownsTask(): Boolean

    fun supportsWorkflow(): Boolean

    fun recoveryFingerprint(): String?

    fun hasPendingIdentityNavigation(): Boolean

    fun currentDisplayName(): String?

    fun isNavigationAwaitingPageEvidence(snapshot: ChatPageSnapshot): Boolean

    fun capturePreSendOutgoingKeys(
        expectedWindowSessionKey: String,
        sessionRunStarted: Boolean,
        recoveryPending: Boolean
    ): Set<String>?

    fun resetPageArrivalWatch(): Unit?

    fun observeTaskPageArrival(watch: Boolean): TaskArrivalEvidence

    fun currentEntryCardEvidence(
        snapshot: ChatPageSnapshot, observationStatus: ObservationStatus, activeTaskId: String?,
        publishedRunGeneration: Long, currentRunGeneration: Long, targetPackage: String,
        sessionRunStarted: Boolean, userInteractionActive: Boolean, awaitingNormalInboxAfterReturn: Boolean,
        sendConfirmationPending: Boolean, conversationDraftPending: Boolean, sendControlRecoveryPending: Boolean,
        recoveryPending: Boolean, recoverySourceTaskId: String?, recoveryRouteId: String?, taskRouteId: String
    ): String?

    fun isNavigationPending(): Boolean

    fun isIdentityProfileNavigationActive(snapshot: ChatPageSnapshot): Boolean

    fun hasOffscreenLocators(snapshot: ChatPageSnapshot): Boolean

    fun isDetailIdentityRecheckVerified(snapshot: ChatPageSnapshot): Boolean

    fun canAdmitDetail(snapshot: ChatPageSnapshot, facts: TaskAdmissionFacts): Boolean

    fun greetingBoundReadPreparationRejectReason(
        snapshot: ChatPageSnapshot, expected: TaskVisitEvidence?, facts: TaskAdmissionFacts
    ): String?

    fun isDetailIdentityRecheckReady(snapshot: ChatPageSnapshot): Boolean

    fun isUnverifiedDetailReturnReady(snapshot: ChatPageSnapshot): Boolean

    fun isDetailReturnNavigationActive(source: ChatPageSnapshot): Boolean

    fun isEntryNavigationPending(): Boolean

    fun isVerifiedRecoveredGreetingDetail(
        snapshot: ChatPageSnapshot, facts: TaskAdmissionFacts, userInteractionActive: Boolean
    ): Boolean

    val isConfirmedSendJournalUnblocked: Boolean

    fun synchronizeRecoveryConfirmation(): Boolean

    fun rebindRecoveredGreetingVisit(visitToken: String): Boolean

    fun clearGreetingVisit()

    fun markStarted(): Unit

    fun greetingBindingRejectReason(
        snapshot: ChatPageSnapshot, expected: TaskVisitEvidence?, facts: TaskAdmissionFacts
    ): String?

    fun handleActivePage(
        observationStatus: ObservationStatus,
        inspection: ChatPageSnapshot,
        greetingDetailIdentityRecheckTransition: Boolean,
        unverifiedGreetingDetailReturnTransition: Boolean,
        verifiedEntryCardTransition: Boolean,
        verifiedEntrySource: Boolean,
        targetPackage: () -> String,
        ordinaryInboxRouteMatches: () -> Boolean,
        ensureAndroidRecoveryReady: (ChatPageSnapshot, String) -> Boolean,
        quotaBoundary: () -> Boolean,
        requestVerifiedEntryRouteRecheck: () -> Boolean,
        requestReturn: () -> Unit,
        continueList: () -> Unit,
        scheduleFullInspectionAfter: (Long) -> Unit,
        recoveryRetry: (String, AiReplyPageReadPurpose) -> Unit,
        navigationRecheckDelayMs: Long,
        recheckDelayMs: Long,
        returnInspectionDelayMs: Long,
        onLog: (String) -> Unit
    ): Boolean

    fun confirmCompletionReturn(): Boolean

    val returnReason: AiReplyTaskYieldReason?

    fun deferReceivedGreetingAfterManualReturn(): Boolean

    fun onDetailArrival(
        inspection: ChatPageSnapshot, previous: ChatPageSnapshot?,
        verifiedDetailTransition: Boolean,
        retainReadOnlySource: (ChatPageSnapshot) -> Unit,
        clearRegionRefresh: () -> Unit,
        readVisibleMessages: (ChatPageSnapshot) -> Unit
    )

    fun advanceUnknownPage(
        checkpointVerifier: AiReplyTaskCheckpointVerification?,
        requestCheckpoint: () -> Unit,
        resetRecoveryGate: () -> Unit,
        scheduleReceivedGreetingsRecoveryRetry: (String) -> Unit,
        continueList: () -> Unit,
        requestReturn: () -> Unit,
        onLog: (String) -> Unit
    )

    fun finishVerifiedHandoff(): Boolean

    fun persistCheckpointBeforeExit(): Boolean

    fun reset()

    fun claimOwnership(reason: String): Boolean

    fun suspendForRecovery(): Unit

    fun releaseOwnership(reason: String): Boolean

    val greetingModelFailureRecoveryTask: ScheduledTask?

    val greetingModelFailureRecovery: AiReplyPreSendModelFailure?

    fun reloadCheckpointAfterReconnect(): Boolean

    fun hasRestorableCheckpoint(): Boolean

    fun onReceivedGreetingsPageChangeEvent(): Unit?

    fun prepareRead(
        snapshot: ChatPageSnapshot,
        context: () -> TaskAdmissionFacts,
        conversationDraftPending: () -> Boolean,
        hasSendReadObligation: () -> Boolean,
        sendControlRecoveryPending: () -> Boolean,
        invalidatePendingMessageRead: () -> Unit,
        scheduleRecoveryRetry: (String) -> Unit,
        onLog: (String) -> Unit
    ): Boolean

    fun acceptReadResultBinding(
        active: ChatPageSnapshot, context: () -> TaskAdmissionFacts, onLog: (String) -> Unit
    ): Boolean

    fun captureReadEvidence(context: () -> TaskAdmissionFacts): CapturedTaskReadEvidence?

    fun resolveGreetingBoundSendRead(
        batch: ChatMessageBatch, snapshot: ChatPageSnapshot, fresh: ChatPageSnapshot,
        context: () -> TaskAdmissionFacts, isMessageReadResultCurrent: () -> Boolean,
        hasSendReadObligation: () -> Boolean,
        scheduleDeferredSendProofRecheck: (String) -> Unit, scheduleOcrReadRecheck: (String) -> Unit,
        recoveredSend: ((ChatMessageBatch, ChatPageSnapshot, String, String) -> ReplySendTransactionOutcome)?
    ): ReplySendTransactionOutcome?

    fun retainConfirmedSend(confirmationId: String?, onLog: (String) -> Unit): Boolean

    fun completeConfirmedGreetingSend(
        scheduler: TaskScheduler,
        batch: ChatMessageBatch,
        snapshot: ChatPageSnapshot,
        facts: TaskAdmissionFacts,
        ownerCurrent: (TaskVisitEvidence) -> Boolean,
        sourceCurrent: (TaskVisitEvidence) -> Boolean,
        persistSendFact: (String) -> Boolean,
        persistFinalSample: (ChatPageSnapshot, ChatMessageBatch, String?, ContactRowIdentity?) -> Int,
        scheduleRecoveryRetry: (String) -> Unit,
        requestReturn: (() -> Boolean, () -> Boolean, (Boolean) -> Unit) -> Boolean,
        invalidateMessageRead: () -> Unit,
        scheduleFullInspection: (Long) -> Unit,
        returnInspectionDelayMs: Long,
        onLog: (String) -> Unit
    )

    fun persistConfirmedSend(confirmationId: String): Boolean

    fun completeDetailInspection(
        success: Boolean, ownerCurrent: () -> Boolean, sourceCurrent: () -> Boolean, onResult: (Boolean) -> Unit
    ): Boolean

    fun observeUnknownSend(
        runActive: () -> Boolean, runStarted: () -> Boolean, recoveryPending: () -> Boolean,
        ownsTask: () -> Boolean, hasSendReadObligation: () -> Boolean,
        scheduleDeferredSendProofRecheck: (String) -> Unit, scheduleFullInspection: (Long) -> Unit,
        delayMs: Long, onLog: (String) -> Unit
    )

    fun acceptGreetingReadBatch(
        snapshot: ChatPageSnapshot, batch: ChatMessageBatch, context: () -> TaskAdmissionFacts,
        scheduleOcrReadRecheck: (String) -> Unit, onLog: (String) -> Unit
    ): Boolean

    fun currentContactIdentity(): ContactRowIdentity?

    fun invokeBoundGreetingDraft(
        batch: ChatMessageBatch, snapshot: ChatPageSnapshot, identity: ContactRowIdentity?,
        context: () -> TaskAdmissionFacts, visitToken: () -> String,
        draft: ((ChatMessageBatch, ChatPageSnapshot, ContactRowIdentity?, String, String, String) -> Boolean)?
    ): Boolean

    fun currentBoundLease(): TaskLease?

    fun finishGreetingReadOutcome(
        batch: ChatMessageBatch, snapshot: ChatPageSnapshot, identity: ContactRowIdentity?,
        draftAccepted: Boolean, draftHoldsPage: Boolean,
        visitToken: () -> String, noReplyCompleted: ((String, String) -> Boolean)?,
        sendConfirmationPending: () -> Boolean, sendControlRecoveryPending: () -> Boolean,
        conversationDraftPending: () -> Boolean,
        scheduler: TaskScheduler, ownerCurrent: (TaskVisitEvidence) -> Boolean,
        sourceCurrent: (TaskVisitEvidence) -> Boolean,
        logTemporaryOcrResults: (ChatMessageBatch) -> Unit,
        persistChatSample: (ChatPageSnapshot, ChatMessageBatch, String?, ContactRowIdentity?) -> Int,
        scheduleFullInspection: (Long) -> Unit, returnInspectionDelayMs: Long,
        scheduleRecoveryRetry: (String) -> Unit, onLog: (String) -> Unit
    )

    fun isQuotaBoundary(): Boolean

    fun consumeVerifiedReturnReceipts(): List<String>

    fun requestSafeHandoffReturn(
        reason: AiReplyTaskYieldReason = AiReplyTaskYieldReason.SAFE_SESSION_BOUNDARY
    ): Boolean

    fun isWaitingForSafeTargetEvidence(): Boolean

    fun performInitialIdleStep(): Boolean

    fun unsupportedCapabilityDiagnostic(): String?

    fun completionReturnSourceFingerprint(): String?

    fun invalidateCompletionReturnEvidence()

    fun requestExhaustedReturn(): Boolean

    fun requestPriorityReturn(
        scheduler: TaskScheduler, ownerCurrent: () -> Boolean, sourceCurrent: () -> Boolean,
        scheduleFullInspection: (Long) -> Unit, returnInspectionDelayMs: Long,
        scheduleRecoveryRetry: (String) -> Unit, holdCompletionReturn: (String) -> Unit,
        onLog: (String) -> Unit
    )

    fun scheduleRecoveryRetry(
        reason: String,
        purpose: AiReplyPageReadPurpose,
        activeRun: Boolean,
        nextRetryAttempt: () -> Int,
        dispatchOwnedRetry: (String, Long) -> Unit,
        scheduleFullInspection: (Long, AiReplyPageReadPurpose) -> Unit,
        onLog: (String) -> Unit
    )

    fun submitDetailReturn(
        scheduler: TaskScheduler,
        ownerCurrent: (TaskVisitEvidence) -> Boolean,
        sourceCurrent: (TaskVisitEvidence) -> Boolean,
        request: (() -> Boolean, () -> Boolean, (Boolean) -> Unit) -> Boolean,
        onResult: (Boolean) -> Unit
    ): Boolean

    fun deferAfterUnreadableContent(
        ownerCurrent: () -> Boolean, sourceCurrent: () -> Boolean, onResult: (Boolean) -> Unit
    ): Boolean

    fun clearModelFailureRetry()

    fun currentExecutionPhase(): String

    fun startNavigation(): TaskStartOutcome

    fun startFromConfirmedList(): TaskStartOutcome
}

/** Immutable evidence for one asynchronous read. Revalidation and publication retain the
 * exact original business binding; neither operation can choose a different owner. */
internal class CapturedTaskReadEvidence(
    val taskId: String,
    val windowSessionKey: String,
    val visitToken: String,
    val runGeneration: Long,
    val rejectFresh: (ChatPageSnapshot) -> String?,
    val publishValidatedBatch: (ChatMessageBatch) -> Unit
)

/** Read-only common view of an existing visit binding; identity of the object is retained. */
internal interface TaskVisitEvidence {
    val chatTitleKey: String
    val windowSessionKey: String
    val runGeneration: Long
    val visitToken: String
    val taskLease: TaskLease?
}
