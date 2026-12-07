package com.freedom.features.aireply.receivedgreetings

import com.freedom.features.aireply.integration.paired.AiReplyTaskYieldReason

import com.freedom.features.aireply.shared.task.AiReplyTaskLeasePort
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsPagePort
import com.freedom.features.aireply.receivedgreetings.observation.MomoReceivedGreetingsPageRecognizer
import com.freedom.features.aireply.receivedgreetings.observation.ReceivedGreetingsPageArrivalWatcher

import com.freedom.core.runtime.TaskLease
import com.freedom.features.aireply.ports.ChatPageKind
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsPageArrivalStatus
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsBackResult
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsTraversalStatus
import com.freedom.features.conversation.domain.contact.ContactRowIdentity
import com.freedom.core.runtime.ScheduledTask
import com.freedom.core.runtime.TaskScheduler
import com.freedom.features.aireply.domain.message.ChatMessageBatch
import com.freedom.features.aireply.shared.reply.AiReplyPreSendModelFailure

/**
 * Source-anchored greeting chat binding. This is evidence, not a UI-operation lease:
 * every OCR callback must still revalidate its live window and the exact task lease.
 * Contact IDs and titles remain ephemeral and must never be written to diagnostics.
 */
internal data class GreetingChatBinding(
    val rowKeyHash: String,
    val contactId: String,
    val normalizedDisplayName: String,
    val chatTitleKey: String,
    val windowSessionKey: String,
    val runGeneration: Long,
    val visitToken: String,
    val taskLease: TaskLease?
)

/** A complete greeting send is not a completed row until its final chat sample and safe BACK. */
internal data class ConfirmedGreetingSend(
    val binding: GreetingChatBinding,
    val confirmationId: String,
    var finalSampleSaved: Boolean = false,
    var sendJournalSaved: Boolean = false
)

/**
 * 收到招呼业务流程控制器。
 *
 * 本类统一拥有收到招呼任务的生命周期状态，并把页面快照/适配器单步结果转换为业务决策。
 * 它不采集 Android 页面快照、不安排 Runtime 定时器，也不实现陌陌页面指纹或遍历算法；
 * 这些能力仍由页面观察层和 ChatPagePort 适配器提供。
 */
internal class ReceivedGreetingsTaskFlowController(
    ownership: AiReplyTaskLeasePort,
    pagePort: ReceivedGreetingsPagePort?,
    private val pageRecognizer: MomoReceivedGreetingsPageRecognizer? = null,
    private val pageArrivalWatcher: ReceivedGreetingsPageArrivalWatcher? = null
) {
    enum class StartResult { STARTED, NOT_SUPPORTED, OWNERSHIP_REJECTED, START_FAILED }
    enum class DecisionKind {
        ENTRY_NOT_FOUND,
        COMPLETE,
        RETURN_PENDING,
        WAIT_FOR_DETAIL_PAGE,
        DETAIL_READY,
        RETRY_REQUIRED,
        LIST_CONTINUES,
        PROFILE_CARD_PENDING,
        ENTRY_NOT_FOUND_RECHECK,
        PAGE_TRANSITION_PENDING
    }

    enum class DecisionOrigin {
        PAGE_PROGRESS,
        ADAPTER_STEP
    }

    data class Decision(
        val kind: DecisionKind,
        val status: ReceivedGreetingsTraversalStatus,
        val origin: DecisionOrigin
    )

    private val lifecycle = ReceivedGreetingsTaskController(ownership)
    private val executor = ReceivedGreetingsTaskExecutor(pagePort) { lifecycle.ownsTask() }
    var latestGreetingMessageBatch: ChatMessageBatch? = null
    private class ModelFailureLane { var failure: AiReplyPreSendModelFailure? = null; var task: ScheduledTask? = null; var generation = 0L }
    private val modelFailureLane = ModelFailureLane()
    val greetingModelFailureRecovery: AiReplyPreSendModelFailure? get() = modelFailureLane.failure
    val greetingModelFailureRecoveryTask: ScheduledTask? get() = modelFailureLane.task
    fun recordModelFailure(failure: AiReplyPreSendModelFailure) { modelFailureLane.failure = failure }
    fun scheduleModelFailureRetry(scheduler: TaskScheduler, delayMs: Long, onRetry: (AiReplyPreSendModelFailure) -> Unit): Boolean {
        val failure = modelFailureLane.failure ?: return false
        modelFailureLane.task?.cancel(); modelFailureLane.task = null
        val generation = ++modelFailureLane.generation
        modelFailureLane.task = scheduler.schedule(delayMs) {
            if (generation != modelFailureLane.generation) return@schedule
            modelFailureLane.task = null
            if (modelFailureLane.failure !== failure) return@schedule
            onRetry(failure)
        }
        return true
    }
    fun completeModelFailureRetry(failure: AiReplyPreSendModelFailure): Boolean {
        if (modelFailureLane.failure !== failure) return false
        modelFailureLane.generation++; modelFailureLane.task?.cancel(); modelFailureLane.task = null; modelFailureLane.failure = null
        return true
    }
    fun clearModelFailureRetry() {
        modelFailureLane.generation++; modelFailureLane.task?.cancel(); modelFailureLane.task = null; modelFailureLane.failure = null
    }


    // The Runtime supplies freshly verified evidence; this owner holds only the visit and
    // its send receipt. The existing shared invalidation boundary controls when to clear them.
    var greetingChatBinding: GreetingChatBinding? = null
        private set
    var confirmedGreetingSend: ConfirmedGreetingSend? = null
        private set

    fun replaceGreetingVisit(createBinding: () -> GreetingChatBinding) {
        confirmedGreetingSend = null
        greetingChatBinding = createBinding()
    }

    fun retainConfirmedGreetingSend(binding: GreetingChatBinding, confirmationId: String) {
        confirmedGreetingSend = ConfirmedGreetingSend(binding, confirmationId)
    }

    /** Called only after the Runtime independently verifies the original visit and lease. */
    fun rebindRecoveredGreetingVisit(visitToken: String): Boolean {
        val original = greetingChatBinding ?: return false
        if (visitToken.isBlank()) return false
        val receipt = confirmedGreetingSend
        if (receipt != null && receipt.binding !== original) return false
        val rebound = original.copy(visitToken = visitToken)
        greetingChatBinding = rebound
        confirmedGreetingSend = receipt?.copy(binding = rebound)
        return true
    }

    fun clearGreetingVisit() {
        greetingChatBinding = null
        confirmedGreetingSend = null
    }

    val isActive: Boolean
        get() = lifecycle.isActive
    val awaitingNormalInboxAfterReturn: Boolean
        get() = lifecycle.awaitingNormalInboxAfterReturn
    val returnRequested: Boolean
        get() = lifecycle.returnRequested
    val returnReason: AiReplyTaskYieldReason?
        get() = lifecycle.returnReason

    fun claimOwnership(reason: String): Boolean = lifecycle.claimOwnership(reason)

    fun ownsTask(): Boolean = lifecycle.ownsTask()

    fun releaseOwnership(reason: String): Boolean = lifecycle.releaseOwnership(reason)

    fun reset() = lifecycle.reset()

    fun supportsWorkflow(): Boolean = executor.supportsWorkflow()

    fun workflowCapabilities(): ReceivedGreetingsTaskExecutor.WorkflowCapabilities =
        executor.workflowCapabilities()

    fun observeManuallyOpenedPage(): ReceivedGreetingsPageArrivalStatus =
        executor.observeManuallyOpenedPage()

    fun observeReceivedGreetingsPageForUnifiedValidation(): ReceivedGreetingsPageArrivalStatus =
        pageRecognizer?.recognize() ?: ReceivedGreetingsPageArrivalStatus.UNKNOWN

    fun onReceivedGreetingsPageSnapshot(status: ReceivedGreetingsPageArrivalStatus): ReceivedGreetingsPageArrivalStatus =
        pageArrivalWatcher?.onPageSnapshotAvailable(status) ?: status

    fun resetPageArrivalWatch() = pageArrivalWatcher?.reset()

    fun onReceivedGreetingsPageChangeEvent() = pageArrivalWatcher?.onPageChangeEvent()

    fun observePageReadOnly(): Boolean = executor.observePageReadOnly()

    fun traversalStatus(): ReceivedGreetingsTraversalStatus = executor.traversalStatus()

    fun isWaitingForSafeTargetEvidence(): Boolean = executor.isWaitingForSafeTargetEvidence()

    fun currentDisplayName(): String? = executor.currentDisplayName()

    fun currentRowKeyHash(): String? = executor.currentRowKeyHash()

    fun currentContactIdentity(): ContactRowIdentity? = executor.currentContactIdentity()

    /**
     * Starts the existing adapter-owned navigation flow. The adapter reset remains bounded and
     * best-effort exactly as before; lifecycle ownership moves to this controller.
     */
    fun beginNavigationTask(): StartResult {
        if (lifecycle.isActive) {
            return if (lifecycle.ownsTask()) StartResult.STARTED else StartResult.START_FAILED
        }
        return when (executor.beginNavigationTask()) {
        ReceivedGreetingsTaskExecutor.StartResult.STARTED -> {
            lifecycle.markStarted()
            StartResult.STARTED
        }
        ReceivedGreetingsTaskExecutor.StartResult.NOT_SUPPORTED -> StartResult.NOT_SUPPORTED
        ReceivedGreetingsTaskExecutor.StartResult.START_FAILED -> StartResult.START_FAILED
        }
    }

    /** Begins only from a page already confirmed by the dedicated page recognizer. */
    fun beginFromConfirmedList(): StartResult {
        if (lifecycle.isActive) {
            return if (lifecycle.ownsTask()) StartResult.STARTED else StartResult.START_FAILED
        }
        return when (executor.beginFromConfirmedList()) {
        ReceivedGreetingsTaskExecutor.StartResult.STARTED -> {
            lifecycle.markStarted()
            StartResult.STARTED
        }
        ReceivedGreetingsTaskExecutor.StartResult.NOT_SUPPORTED -> StartResult.NOT_SUPPORTED
        ReceivedGreetingsTaskExecutor.StartResult.START_FAILED -> StartResult.START_FAILED
        }
    }

    fun synchronizeRecoveryConfirmation(): Boolean = executor.synchronizeRecoveryConfirmation()

    fun markStarted() = lifecycle.markStarted()

    fun performInitialIdleStep(): Boolean =
        lifecycle.isActive && !lifecycle.awaitingNormalInboxAfterReturn && executor.performIdleStep()

    fun returnForPriorityCheck(): ReceivedGreetingsBackResult = when {
        !lifecycle.ownsTask() -> ReceivedGreetingsBackResult.OWNERSHIP_REJECTED
        !lifecycle.awaitingNormalInboxAfterReturn -> ReceivedGreetingsBackResult.SOURCE_UNVERIFIED
        lifecycle.inboxConfirmed -> ReceivedGreetingsBackResult.WAITING_FOR_PAGE_CONFIRMATION
        else -> executor.returnForPriorityCheck()
    }

    fun returnForPriorityCheck(
        ownerCurrent: () -> Boolean, sourceCurrent: () -> Boolean,
        onTerminal: (ReceivedGreetingsBackResult) -> Unit
    ): ReceivedGreetingsBackResult = when {
        !lifecycle.ownsTask() || !ownerCurrent() -> ReceivedGreetingsBackResult.OWNERSHIP_REJECTED
        !lifecycle.awaitingNormalInboxAfterReturn -> ReceivedGreetingsBackResult.SOURCE_UNVERIFIED
        lifecycle.inboxConfirmed -> ReceivedGreetingsBackResult.WAITING_FOR_PAGE_CONFIRMATION
        else -> executor.returnForPriorityCheck(
            { lifecycle.awaitingNormalInboxAfterReturn && !lifecycle.inboxConfirmed && ownerCurrent() },
            sourceCurrent, onTerminal
        )
    }

    fun confirmCompletionReturn(): Boolean {
        if (!lifecycle.awaitingNormalInboxAfterReturn || !lifecycle.ownsTask()) return false
        if (lifecycle.inboxConfirmed) return true
        val preserveTraversal = lifecycle.returnReason != AiReplyTaskYieldReason.TRAVERSAL_EXHAUSTED
        if (!executor.confirmCompletionReturn(preserveTraversal)) return false
        lifecycle.markInboxConfirmed()
        return true
    }

    fun completeDetailInspection(
        success: Boolean, ownerCurrent: () -> Boolean, sourceCurrent: () -> Boolean, onResult: (Boolean) -> Unit
    ): Boolean = executor.completeDetailInspection(success, ownerCurrent, sourceCurrent, onResult)

    fun completeDetailInspection(success: Boolean): Boolean =
        executor.completeDetailInspection(success)

    fun completeNoSendDetailInspection(
        ownerCurrent: () -> Boolean, sourceCurrent: () -> Boolean, onResult: (Boolean) -> Unit
    ): Boolean = executor.completeNoSendDetailInspection(ownerCurrent, sourceCurrent, onResult)

    fun completeNoSendDetailInspection(): Boolean =
        executor.completeNoSendDetailInspection()

    fun deferAfterModelFailure(
        ownerCurrent: () -> Boolean, sourceCurrent: () -> Boolean, onResult: (Boolean) -> Unit
    ): Boolean = executor.deferAfterModelFailure(ownerCurrent, sourceCurrent, onResult)

    fun deferAfterModelFailure(): Boolean = executor.deferAfterModelFailure()

    fun deferAfterUnreadableContent(
        ownerCurrent: () -> Boolean, sourceCurrent: () -> Boolean, onResult: (Boolean) -> Unit
    ): Boolean = executor.deferAfterUnreadableContent(ownerCurrent, sourceCurrent, onResult)

    fun deferAfterUnreadableContent(): Boolean =
        lifecycle.isActive && lifecycle.ownsTask() && executor.deferAfterUnreadableContent()

    fun deferReceivedGreetingAfterManualReturn(): Boolean =
        executor.deferReceivedGreetingAfterManualReturn()

    fun requestExhaustedReturn() = lifecycle.requestExhaustedReturn()

    /** A safe list boundary yields without declaring exhaustion. */
    fun requestSafeHandoffReturn(
        reason: AiReplyTaskYieldReason = AiReplyTaskYieldReason.SAFE_SESSION_BOUNDARY
    ): Boolean {
        if (reason == AiReplyTaskYieldReason.TRAVERSAL_EXHAUSTED ||
            !lifecycle.ownsTask() || !lifecycle.isActive
        ) return false
        if (lifecycle.awaitingNormalInboxAfterReturn) {
            return lifecycle.returnReason == reason
        }
        if (executor.traversalStatus() !in setOf(
                ReceivedGreetingsTraversalStatus.SCANNING, ReceivedGreetingsTraversalStatus.COMPLETE
            )
        ) return false
        return lifecycle.requestReturn(reason)
    }

    fun markReturnRequested() = lifecycle.markReturnRequested()

    fun finishVerifiedHandoff() = lifecycle.finishVerifiedHandoff()

    fun suspendForRecovery() = lifecycle.suspendForRecovery()

    /**
     * Converts a fresh classified page snapshot into one stable task decision. A classified
     * ordinary inbox that still reports ENTRY_NOT_FOUND is treated as the confirmed missing-entry
     * condition, matching the existing admission branch.
     */
    fun evaluatePageSnapshot(pageKind: ChatPageKind): Decision {
        if (lifecycle.awaitingNormalInboxAfterReturn) {
            return Decision(DecisionKind.RETURN_PENDING, executor.traversalStatus(), DecisionOrigin.PAGE_PROGRESS)
        }
        // A retained lease during recovery is not permission to advance a suspended
        // or not-yet-admitted task. Old callbacks must not restart list navigation.
        if (!lifecycle.isActive || !lifecycle.ownsTask()) {
            return Decision(DecisionKind.RETRY_REQUIRED, executor.traversalStatus(), DecisionOrigin.PAGE_PROGRESS)
        }
        val progress = executor.evaluatePageProgress(pageKind)
        return when (progress.decision) {
            ReceivedGreetingsTaskExecutor.PageDecision.ENTRY_NOT_FOUND ->
                Decision(DecisionKind.ENTRY_NOT_FOUND, progress.status, DecisionOrigin.PAGE_PROGRESS)
            ReceivedGreetingsTaskExecutor.PageDecision.COMPLETE ->
                Decision(DecisionKind.COMPLETE, progress.status, DecisionOrigin.PAGE_PROGRESS)
            ReceivedGreetingsTaskExecutor.PageDecision.WAIT_FOR_DETAIL_PAGE ->
                Decision(DecisionKind.WAIT_FOR_DETAIL_PAGE, progress.status, DecisionOrigin.PAGE_PROGRESS)
            ReceivedGreetingsTaskExecutor.PageDecision.DETAIL_READY ->
                Decision(DecisionKind.DETAIL_READY, progress.status, DecisionOrigin.PAGE_PROGRESS)
            ReceivedGreetingsTaskExecutor.PageDecision.ADVANCE_REQUIRED ->
                evaluateClassifiedAdapterStep()
        }
    }

    /** Unknown/non-chat snapshots never authorize a business step; the coordinator must recover. */
    fun evaluateUnclassifiedPageSnapshot(): Decision =
        Decision(DecisionKind.RETRY_REQUIRED, executor.traversalStatus(), DecisionOrigin.PAGE_PROGRESS)

    private fun evaluateClassifiedAdapterStep(): Decision {
        val observation = executor.performIdleStepAndInspect()
        if (!observation.accepted) {
            if (observation.status == ReceivedGreetingsTraversalStatus.ENTRY_NOT_FOUND) {
                return Decision(DecisionKind.ENTRY_NOT_FOUND, observation.status, DecisionOrigin.ADAPTER_STEP)
            }
            return Decision(DecisionKind.RETRY_REQUIRED, observation.status, DecisionOrigin.ADAPTER_STEP)
        }

        val kind = when (observation.decision) {
            ReceivedGreetingsTaskExecutor.StepDecision.RETRY_REQUIRED -> DecisionKind.RETRY_REQUIRED
            ReceivedGreetingsTaskExecutor.StepDecision.ENTRY_NOT_FOUND_RECHECK -> DecisionKind.ENTRY_NOT_FOUND_RECHECK
            ReceivedGreetingsTaskExecutor.StepDecision.COMPLETE -> DecisionKind.COMPLETE
            ReceivedGreetingsTaskExecutor.StepDecision.LIST_CONTINUES -> DecisionKind.LIST_CONTINUES
            ReceivedGreetingsTaskExecutor.StepDecision.PROFILE_CARD_PENDING -> DecisionKind.PROFILE_CARD_PENDING
            ReceivedGreetingsTaskExecutor.StepDecision.PAGE_TRANSITION_PENDING -> DecisionKind.PAGE_TRANSITION_PENDING
        }
        return Decision(kind, observation.status, DecisionOrigin.ADAPTER_STEP)
    }
}
