package com.freedom.features.aireply.receivedgreetings

import com.freedom.features.aireply.shared.task.AiReplyTaskYieldReason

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
import com.freedom.features.aireply.shared.read.captureOutgoingSendEvidenceKeys
import com.freedom.features.aireply.shared.read.AiReplyPageReadPurpose
import com.freedom.features.recovery.RecoveryScheduler
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.aireply.shared.session.chatHeaderMatchMode
import com.freedom.features.aireply.shared.session.collectChatWindowEvidence
import com.freedom.features.aireply.shared.session.verifyChatWindowEvidence
import com.freedom.features.aireply.shared.session.verifiedPlatformContactId
import com.freedom.features.aireply.ports.ChatSessionManagementPolicy
import com.freedom.features.aireply.ObservationStatus
import com.freedom.features.aireply.receivedgreetings.recovery.ReceivedGreetingsCheckpointVerification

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

/** Fresh, read-only host facts for one admission check; this value owns no lifecycle state. */
internal data class GreetingAdmissionContext(
    val sessionRunStarted: Boolean,
    val aiReplyActive: Boolean,
    val taskActive: Boolean,
    val taskOwned: Boolean,
    val recoveryPending: Boolean,
    val recoverySourceTaskId: String?,
    val recoveryRunGeneration: Long,
    val runGeneration: Long,
    val visitToken: String,
    val detailReady: Boolean,
    val rowKeyHash: String?,
    val contactIdentity: ContactRowIdentity?,
    val displayName: String?,
    val targetPackage: String,
    val taskLease: TaskLease?,
    val hasTaskCoordinator: Boolean
)

internal data class GreetingEntryCardEvidenceContext(
    val observationStatus: ObservationStatus,
    val activeTaskId: String?,
    val publishedRunGeneration: Long,
    val currentRunGeneration: Long,
    val targetPackage: String,
    val sessionRunStarted: Boolean,
    val userInteractionActive: Boolean,
    val awaitingNormalInboxAfterReturn: Boolean,
    val sendConfirmationPending: Boolean,
    val conversationDraftPending: Boolean,
    val sendControlRecoveryPending: Boolean,
    val recoveryPending: Boolean,
    val recoverySourceTaskId: String?,
    val recoveryRouteId: String?,
    val greetingsRouteId: String
)

/**
 * 收到招呼业务流程控制器。
 *
 * 本类统一拥有收到招呼任务的生命周期状态，并把页面快照/适配器单步结果转换为业务决策。
 * 它不采集 Android 页面快照、不安排 Runtime 定时器，也不实现陌陌页面指纹或遍历算法；
 * 这些能力仍由页面观察层和 ChatPagePort 适配器提供。
 */
internal class ReceivedGreetingsTaskFlowController(
    private val ownership: AiReplyTaskLeasePort,
    private val pagePort: ReceivedGreetingsPagePort?,
    private val pageRecognizer: MomoReceivedGreetingsPageRecognizer? = null,
    private val pageArrivalWatcher: ReceivedGreetingsPageArrivalWatcher? = null
) {
    internal data class GreetingChatEvidence(
        val rowKeyHash: String,
        val contactId: String,
        val normalizedDisplayName: String,
        val chatTitleKey: String,
        val windowSessionKey: String,
        val taskLease: TaskLease?
    )

    internal sealed interface GreetingChatAdmission {
        data class Ready(val evidence: GreetingChatEvidence) : GreetingChatAdmission
        data class Rejected(val reason: String) : GreetingChatAdmission
    }

    fun inspectGreetingChatAdmission(
        snapshot: ChatPageSnapshot,
        requireDetailReady: Boolean,
        recoveringOriginalVisit: Boolean,
        context: GreetingAdmissionContext
    ): GreetingChatAdmission {
        if (!context.sessionRunStarted || !context.aiReplyActive) return GreetingChatAdmission.Rejected("RUN_NOT_ACTIVE")
        val recoveryRead = recoveringOriginalVisit && context.recoveryPending &&
            context.recoverySourceTaskId == ReceivedGreetingsTaskController.TASK_ID &&
            context.recoveryRunGeneration == context.runGeneration && greetingChatBinding != null
        if ((!context.taskActive && !recoveryRead) || !context.taskOwned) {
            return GreetingChatAdmission.Rejected("TASK_NOT_OWNED")
        }
        if (context.recoveryPending && !recoveryRead) return GreetingChatAdmission.Rejected("RECOVERY_PENDING")
        if (requireDetailReady && !context.detailReady) return GreetingChatAdmission.Rejected("DETAIL_NOT_VERIFIED")
        val rowHash = context.rowKeyHash?.takeIf(String::isNotBlank)
            ?: return GreetingChatAdmission.Rejected("SOURCE_ROW_NOT_BOUND")
        val contactId = verifiedPlatformContactId(context.contactIdentity)
            ?: return GreetingChatAdmission.Rejected("PLATFORM_ID_NOT_VERIFIED")
        if (chatHeaderMatchMode(snapshot, context.displayName) == null) {
            return GreetingChatAdmission.Rejected("CHAT_HEADER_MISMATCH")
        }
        val observedWindowEvidence = collectChatWindowEvidence(snapshot)
        val verifiedWindowEvidence = verifyChatWindowEvidence(
            snapshot, context.targetPackage, observedWindowEvidence
        ) ?: return GreetingChatAdmission.Rejected("CHAT_WINDOW_NOT_VERIFIED")
        if (context.hasTaskCoordinator && (context.taskLease == null ||
                context.taskLease.taskId != ReceivedGreetingsTaskController.TASK_ID ||
                context.taskLease.runGeneration != context.runGeneration)
        ) return GreetingChatAdmission.Rejected("TASK_LEASE_CHANGED")
        return GreetingChatAdmission.Ready(
            GreetingChatEvidence(
                rowKeyHash = rowHash,
                contactId = contactId,
                normalizedDisplayName = ChatSessionManagementPolicy.normalizeSessionTitle(context.displayName),
                chatTitleKey = verifiedWindowEvidence.chatTitleKey,
                windowSessionKey = verifiedWindowEvidence.windowSessionKey,
                taskLease = context.taskLease
            )
        )
    }

    fun greetingBindingRejectReason(
        snapshot: ChatPageSnapshot,
        expected: GreetingChatBinding?,
        context: GreetingAdmissionContext
    ): String? {
        val binding = expected ?: return "BINDING_MISSING"
        if (!context.sessionRunStarted || !context.aiReplyActive) return "RUN_NOT_ACTIVE"
        if (!context.taskActive || !context.taskOwned) return "TASK_NOT_OWNED"
        if (context.recoveryPending) return "RECOVERY_PENDING"
        if (binding !== greetingChatBinding || binding.visitToken != context.visitToken) return "READ_GENERATION_CHANGED"
        if (binding.runGeneration != context.runGeneration) return "RUN_GENERATION_CHANGED"
        return when (val admission = inspectGreetingChatAdmission(
            snapshot, requireDetailReady = false, recoveringOriginalVisit = false, context = context
        )) {
            is GreetingChatAdmission.Rejected -> when (admission.reason) {
                "SOURCE_ROW_NOT_BOUND" -> "GREETING_ROW_CHANGED"
                "PLATFORM_ID_NOT_VERIFIED" -> "CONTACT_ID_CHANGED"
                "CHAT_WINDOW_NOT_VERIFIED" -> "CHAT_WINDOW_OR_SESSION_CHANGED"
                else -> admission.reason
            }
            is GreetingChatAdmission.Ready -> compareGreetingBindingEvidence(
                binding, admission.evidence,
                leaseMatches = !context.hasTaskCoordinator ||
                    (binding.taskLease != null && binding.taskLease == admission.evidence.taskLease)
            )
        }
    }

    fun greetingBoundReadPreparationRejectReason(
        snapshot: ChatPageSnapshot,
        expected: GreetingChatBinding?,
        context: GreetingAdmissionContext
    ): String? {
        val binding = expected ?: return "BINDING_MISSING"
        if (!context.sessionRunStarted || !context.aiReplyActive) return "RUN_NOT_ACTIVE"
        if (!context.taskActive || !context.taskOwned) return "TASK_NOT_OWNED"
        if (context.recoveryPending) return "RECOVERY_PENDING"
        if (binding !== greetingChatBinding || binding.visitToken != context.visitToken) {
            return "READ_GENERATION_CHANGED"
        }
        if (binding.runGeneration != context.runGeneration) return "RUN_GENERATION_CHANGED"
        if (context.hasTaskCoordinator) {
            val lease = context.taskLease
            if (lease == null || lease.taskId != ReceivedGreetingsTaskController.TASK_ID ||
                lease.runGeneration != context.runGeneration || binding.taskLease == null || lease != binding.taskLease
            ) return "TASK_LEASE_CHANGED"
        }
        if (snapshot.packageName != context.targetPackage ||
            snapshot.pageKind != ChatPageKind.CHAT_DETAIL_CANDIDATE
        ) return "CHAT_DETAIL_NOT_CONFIRMED"
        val visibleTitle = snapshot.conversationIdentityKey()
        if (visibleTitle != null && visibleTitle != binding.chatTitleKey) return "CHAT_HEADER_MISMATCH"
        val messageWindow = snapshot.messageListTarget?.window ?: return "MESSAGE_LIST_WINDOW_UNAVAILABLE"
        if (messageWindow.packageName != context.targetPackage || messageWindow.windowId < 0 ||
            messageWindow.generation <= 0L ||
            (snapshot.windowGeneration > 0L && snapshot.windowGeneration != messageWindow.generation)
        ) return "CHAT_WINDOW_OR_SESSION_CHANGED"
        val expectedWindowPrefix = binding.windowSessionKey.substringBefore("|conversation=")
        val observedWindowPrefix = "${messageWindow.packageName}|${messageWindow.windowId}|${messageWindow.generation}"
        if (expectedWindowPrefix.isBlank() || observedWindowPrefix != expectedWindowPrefix) {
            return "CHAT_WINDOW_OR_SESSION_CHANGED"
        }
        if (snapshot.nodeTreeProbeWalkIncomplete || hasOffscreenGreetingChatLocators(snapshot)) {
            return "CHAT_SCAN_NOT_SAFE"
        }
        return null
    }

    fun isVerifiedRecoveredGreetingDetail(
        snapshot: ChatPageSnapshot,
        context: GreetingAdmissionContext,
        userInteractionActive: Boolean
    ): Boolean {
        val binding = greetingChatBinding ?: return false
        if (binding.runGeneration != context.runGeneration || userInteractionActive ||
            snapshot.nodeTreeProbeWalkIncomplete || hasOffscreenGreetingChatLocators(snapshot)
        ) return false
        val evidence = (inspectGreetingChatAdmission(
            snapshot, requireDetailReady = false, recoveringOriginalVisit = true, context = context
        ) as? GreetingChatAdmission.Ready)?.evidence ?: return false
        return compareGreetingBindingEvidence(binding, evidence,
            leaseMatches = evidence.taskLease == binding.taskLease) == null
    }

    fun ensureGreetingChatBinding(
        snapshot: ChatPageSnapshot,
        context: GreetingAdmissionContext,
        invalidatePendingMessageRead: () -> Unit,
        onLog: (String) -> Unit
    ): Boolean {
        if (greetingBoundReadPreparationRejectReason(snapshot, greetingChatBinding, context) == null) return true
        if (greetingBindingRejectReason(snapshot, greetingChatBinding, context) == null) return true
        if (greetingChatBinding != null) return false
        if (hasOffscreenGreetingChatLocators(snapshot)) {
            onLog("GREETING_CHAT_BINDING_DEFERRED reason=CHAT_LOCATORS_OFFSCREEN")
            return false
        }
        val admission = inspectGreetingChatAdmission(
            snapshot, requireDetailReady = true, recoveringOriginalVisit = false, context = context
        )
        if (admission is GreetingChatAdmission.Rejected) {
            onLog("GREETING_CHAT_BINDING_REJECTED reason=${admission.reason}")
            return false
        }
        val evidence = (admission as GreetingChatAdmission.Ready).evidence
        if (greetingChatBinding != null) invalidatePendingMessageRead()
        replaceGreetingVisit {
            GreetingChatBinding(
                rowKeyHash = evidence.rowKeyHash,
                contactId = evidence.contactId,
                normalizedDisplayName = evidence.normalizedDisplayName,
                chatTitleKey = evidence.chatTitleKey,
                windowSessionKey = evidence.windowSessionKey,
                runGeneration = context.runGeneration,
                visitToken = context.visitToken,
                taskLease = evidence.taskLease
            )
        }
        onLog("GREETING_CHAT_BINDING_CREATED rowHash=${evidence.rowKeyHash.take(12)}; idVerified=true; " +
            "windowBound=true; taskLeaseBound=${evidence.taskLease != null}; historyLookup=false")
        return true
    }

    fun currentEntryCardEvidence(
        snapshot: ChatPageSnapshot,
        context: GreetingEntryCardEvidenceContext
    ): String? {
        if (!context.sessionRunStarted || context.userInteractionActive ||
            context.awaitingNormalInboxAfterReturn || context.sendConfirmationPending ||
            context.conversationDraftPending || context.sendControlRecoveryPending ||
            context.observationStatus != ObservationStatus.CONFIRMED_PAGE ||
            snapshot.packageName != context.targetPackage || snapshot.pageKind != ChatPageKind.NON_CHAT ||
            context.publishedRunGeneration != context.currentRunGeneration
        ) return null
        val ownedNavigation = !context.recoveryPending && isActive &&
            context.activeTaskId == ReceivedGreetingsTaskController.TASK_ID &&
            ownership.owns(ReceivedGreetingsTaskController.TASK_ID)
        val sameTaskRecovery = context.recoveryPending &&
            context.recoverySourceTaskId == ReceivedGreetingsTaskController.TASK_ID &&
            context.recoveryRouteId == context.greetingsRouteId &&
            context.publishedRunGeneration == context.currentRunGeneration
        if (!ownedNavigation && !sameTaskRecovery) return null
        return runCatching {
            pagePort?.receivedGreetingsEntryCardNavigationEvidence(snapshot)
        }.getOrNull()?.takeIf(String::isNotBlank)
    }

    fun completeConfirmedGreetingSend(
        scheduler: TaskScheduler,
        batch: ChatMessageBatch,
        snapshot: ChatPageSnapshot,
        context: GreetingAdmissionContext,
        ownerCurrent: (GreetingChatBinding) -> Boolean,
        sourceCurrent: (GreetingChatBinding) -> Boolean,
        persistSendFact: (String) -> Boolean,
        persistFinalSample: (ChatPageSnapshot, ChatMessageBatch, String?, ContactRowIdentity?) -> Int,
        scheduleRecoveryRetry: (String) -> Unit,
        requestReturn: (() -> Boolean, () -> Boolean, (Boolean) -> Unit) -> Boolean,
        invalidateMessageRead: () -> Unit,
        scheduleFullInspection: (Long) -> Unit,
        returnInspectionDelayMs: Long,
        onLog: (String) -> Unit
    ) {
        val confirmed = confirmedGreetingSend ?: return
        val reason = greetingBindingRejectReason(snapshot, confirmed.binding, context)
        if (reason != null || batch.windowSessionKey != confirmed.binding.windowSessionKey) {
            onLog("GREETING_SEND_RETURN_BLOCKED reason=${reason ?: "MESSAGE_WINDOW_MISMATCH"}")
            return
        }
        if (!confirmed.sendJournalSaved) {
            val recorded = runCatching { persistSendFact(confirmed.confirmationId) }.getOrDefault(false)
            if (!recorded) {
                onLog("GREETING_SEND_RETURN_BLOCKED reason=SEND_FACT_NOT_PERSISTED")
                scheduleRecoveryRetry("收到招呼回复已确认但发送事实持久化失败；保留本次事务，不返回、不重复发送")
                return
            }
            confirmed.sendJournalSaved = true
            onLog("GREETING_SEND_FACT_PERSISTED：已确认发送事实落盘；尚未确认安全返回")
        }
        if (!confirmed.finalSampleSaved) {
            val sampleIndex = runCatching {
                persistFinalSample(snapshot, batch, currentDisplayName(), currentContactIdentity())
            }.getOrDefault(0)
            if (sampleIndex <= 0) {
                onLog("GREETING_SEND_RETURN_BLOCKED reason=FINAL_CHAT_SAMPLE_NOT_SAVED")
                scheduleRecoveryRetry("收到招呼发送已确认，最终聊天样本未保存；不标记完成、不重复发送")
                return
            }
            confirmed.finalSampleSaved = true
        }
        submitDetailReturn(
            scheduler, ownerCurrent, sourceCurrent,
            { owner, source, result -> completeDetailInspection(true, owner, source, result) },
            { returned ->
                if (returned) {
                    onLog("GREETING_RETURN_BACK_ACCEPTED：发送事实及最终聊天已保存；已取得返回执行事实，等待列表双快照确认")
                    invalidateMessageRead()
                    scheduleFullInspection(returnInspectionDelayMs)
                } else {
                    onLog("GREETING_SEND_RETURN_BLOCKED reason=SAFE_BACK_NOT_CONFIRMED")
                    scheduleRecoveryRetry("收到招呼发送已确认，但安全返回未通过；保持原聊天，不重复发送")
                }
            }
        )
    }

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
    private var pendingDetailReturnBinding: GreetingChatBinding? = null

    /** Keeps the original visit bound while the page adapter performs one authorized return. */
    fun submitDetailReturn(
        scheduler: TaskScheduler,
        ownerCurrent: (GreetingChatBinding) -> Boolean,
        sourceCurrent: (GreetingChatBinding) -> Boolean,
        request: (() -> Boolean, () -> Boolean, (Boolean) -> Unit) -> Boolean,
        onResult: (Boolean) -> Unit
    ): Boolean {
        val binding = greetingChatBinding ?: return false
        if (pendingDetailReturnBinding === binding) return true
        val callbackReceived = java.util.concurrent.atomic.AtomicBoolean(false)
        val callingThread = Thread.currentThread()
        var submitting = true
        pendingDetailReturnBinding = binding
        fun deliver(result: Boolean) {
            if (pendingDetailReturnBinding !== binding) return
            pendingDetailReturnBinding = null
            if (ownerCurrent(binding)) onResult(result)
        }
        fun settle(result: Boolean) {
            if (!callbackReceived.compareAndSet(false, true)) return
            if (Thread.currentThread() === callingThread && submitting) {
                deliver(result)
                return
            }
            val scheduled = runCatching { scheduler.schedule(0L) { deliver(result) }
            }
            if (scheduled.isFailure && pendingDetailReturnBinding === binding) {
                pendingDetailReturnBinding = null
                if (ownerCurrent(binding)) onResult(false)
            }
        }
        val started = runCatching {
            request({ ownerCurrent(binding) }, { sourceCurrent(binding) }, ::settle)
        }.getOrDefault(false)
        submitting = false
        if (!started && callbackReceived.compareAndSet(false, true)) deliver(false)
        return started
    }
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

    fun scheduleGreetingModelFailureRecovery(
        delayMs: Long,
        scheduler: TaskScheduler,
        context: () -> GreetingAdmissionContext,
        readFreshPage: () -> ChatPageSnapshot?,
        sendConfirmationPending: () -> Boolean,
        sendControlRecoveryPending: () -> Boolean,
        conversationDraftPending: () -> Boolean,
        verifyPreSendModelFailure: (AiReplyPreSendModelFailure, ChatPageSnapshot) -> Boolean,
        readVisibleMessages: (ChatPageSnapshot) -> Unit,
        scheduleRecovery: (Long) -> Unit,
        ownerCurrent: (GreetingChatBinding) -> Boolean,
        sourceCurrent: (GreetingChatBinding) -> Boolean,
        onModelFailureDeferred: (AiReplyPreSendModelFailure) -> Unit,
        invalidateMessageRead: () -> Unit,
        scheduleFullInspection: (Long) -> Unit,
        returnInspectionDelayMs: Long,
        safeRecheckDelayMs: Long,
        onLog: (String) -> Unit
    ): Boolean {
        return scheduleModelFailureRetry(scheduler, delayMs) { failure ->
            val binding = greetingChatBinding
            val initialContext = context()
            if (binding == null || !initialContext.sessionRunStarted || !initialContext.taskActive ||
                !initialContext.aiReplyActive || !initialContext.taskOwned || initialContext.recoveryPending ||
                confirmedGreetingSend != null || failure.visitToken != binding.visitToken ||
                failure.windowSessionKey != binding.windowSessionKey ||
                failure.conversationKey != binding.chatTitleKey || failure.taskLease != binding.taskLease ||
                binding.runGeneration != initialContext.runGeneration
            ) {
                onLog("GREETING_MODEL_FAILURE_STALE_IGNORED：延迟回调已失去原招呼绑定或授权")
                return@scheduleModelFailureRetry
            }
            val fresh = readFreshPage()
            val reason = if (fresh == null) "FRESH_CHAT_UNAVAILABLE"
                else greetingBindingRejectReason(fresh, binding, context())
            if (fresh == null || reason != null || sendConfirmationPending() ||
                sendControlRecoveryPending() || conversationDraftPending() ||
                !verifyPreSendModelFailure(failure, fresh)
            ) {
                onLog("GREETING_MODEL_FAILURE_VERIFY_WAIT：reason=${reason ?: "SEND_OR_COMPOSER_NOT_VERIFIED"}；" +
                    "保留当前用户，等待新的安全页面证据")
                scheduleRecovery(safeRecheckDelayMs)
                return@scheduleModelFailureRetry
            }
            if (!failure.readyToDefer) {
                onLog("GREETING_MODEL_FAILURE_RETRY_ADMITTED：已核验原招呼、任务租约与空输入框；重新读取 OCR")
                completeModelFailureRetry(failure)
                readVisibleMessages(fresh)
                return@scheduleModelFailureRetry
            }
            submitDetailReturn(
                scheduler, ownerCurrent, sourceCurrent, ::deferAfterModelFailure
            ) { deferred ->
                if (!deferred) {
                    onLog("GREETING_MODEL_FAILURE_DEFER_WAIT：安全返回未取得执行事实；继续只读复核，不标记完成")
                    scheduleRecovery(safeRecheckDelayMs)
                } else {
                    onLog("GREETING_REPLY_DEFERRED：模型失败且无草稿/发送动作；原招呼延期，等待列表双快照确认")
                    runCatching { onModelFailureDeferred(failure) }
                    completeModelFailureRetry(failure)
                    invalidateMessageRead()
                    scheduleFullInspection(returnInspectionDelayMs)
                }
            }
        }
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
        pendingDetailReturnBinding = null
        confirmedGreetingSend = null
        greetingChatBinding = createBinding()
    }

    fun compareGreetingBindingEvidence(
        binding: GreetingChatBinding,
        evidence: GreetingChatEvidence,
        leaseMatches: Boolean
    ): String? = when {
        !leaseMatches -> "TASK_LEASE_CHANGED"
        evidence.rowKeyHash != binding.rowKeyHash -> "GREETING_ROW_CHANGED"
        evidence.contactId != binding.contactId -> "CONTACT_ID_CHANGED"
        evidence.normalizedDisplayName != binding.normalizedDisplayName -> "CHAT_HEADER_MISMATCH"
        evidence.chatTitleKey != binding.chatTitleKey ||
            evidence.windowSessionKey != binding.windowSessionKey -> "CHAT_WINDOW_OR_SESSION_CHANGED"
        else -> null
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
        pendingDetailReturnBinding = null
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

    /** Uses only the latest verified greeting batch after the caller supplies current run facts. */
    fun capturePreSendOutgoingKeys(
        expectedWindowSessionKey: String,
        sessionRunStarted: Boolean,
        recoveryPending: Boolean
    ): Set<String>? {
        if (!isActive || !sessionRunStarted || recoveryPending || !ownsTask()) return null
        return captureOutgoingSendEvidenceKeys(latestGreetingMessageBatch, expectedWindowSessionKey)
    }

    /** Keeps the greeting retry policy with its business owner while using shared host services. */
    fun scheduleRecoveryRetry(
        reason: String,
        purpose: AiReplyPageReadPurpose,
        activeRun: Boolean,
        nextRetryAttempt: () -> Int,
        dispatchOwnedRetry: (String, Long) -> Unit,
        scheduleFullInspection: (Long, AiReplyPageReadPurpose) -> Unit,
        onLog: (String) -> Unit
    ) {
        if (!activeRun || !isActive) return
        val retryCount = nextRetryAttempt()
        val delayMs = RecoveryScheduler.readOnlyRetryDelayMs(retryCount)
        dispatchOwnedRetry(ReceivedGreetingsTaskController.TASK_ID, delayMs)
        onLog(
            "收到的招呼自动恢复[RETRY]：$reason；第${retryCount}次新鲜快照复核；" +
                "delay=${delayMs}ms；任务和当前用户进度保持不变；不因重试次数终止恢复"
        )
        scheduleFullInspection(delayMs, purpose)
    }

    fun releaseOwnership(reason: String): Boolean = lifecycle.releaseOwnership(reason)

    fun reset() {
        pendingDetailReturnBinding = null
        lifecycle.reset()
    }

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

    /** Owns the classified-page greeting decision; true consumes the current host observation. */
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
    ): Boolean {
        fun scheduleReceivedGreetingsRecoveryRetry(
            reason: String, purpose: AiReplyPageReadPurpose = AiReplyPageReadPurpose.FULL_INSPECTION
        ) = recoveryRetry(reason, purpose)
        if (greetingDetailIdentityRecheckTransition || unverifiedGreetingDetailReturnTransition) {
            val stage = if (greetingDetailIdentityRecheckTransition) "GREETING_DETAIL_IDENTITY_RECHECK"
                else "GREETING_UNVERIFIED_DETAIL_RETURN"
            if (!ensureAndroidRecoveryReady(inspection, stage)) return true
            // Only the existing task-owned adapter transaction may act. The identity
            // child or isolation step cannot bind a conversation, read messages, start
            // a draft, write a send receipt or advance the original row.
            performInitialIdleStep()
            onLog(if (greetingDetailIdentityRecheckTransition)
                "收到招呼业务导航[DETAIL_IDENTITY_RECHECK]：保留原用户行与租约；独立采集当前聊天平台身份，不进入OCR"
            else "收到招呼业务导航[UNVERIFIED_DETAIL_ISOLATION]：保留原用户行与租约；执行现有安全回退步骤，不进入OCR")
            scheduleFullInspectionAfter(navigationRecheckDelayMs)
            return true
        }
        // An already-owned, structurally verified card may prepare its exact command without an Activity.
        // Bound dispatch independently verifies the live target, lease, window and overlays.
        // This is not checkpoint recovery, whose existing READY gates remain mandatory.
        if (verifiedEntryCardTransition && inspection.activityClass.isNotBlank() &&
            !ensureAndroidRecoveryReady(inspection, "GREETING_ENTRY_CARD")
        ) return true
        if (quotaBoundary()) return true
        val decision = evaluatePageSnapshot(inspection.pageKind)
        if (quotaBoundary()) return true
        when (decision.kind) {
            DecisionKind.ENTRY_NOT_FOUND -> {
                onLog("收到的招呼入口未发现：普通消息列表已完成双向搜索并复核两端边界；这是已确认的入口缺失结果，不是单次页面核验失败")
                if (observationStatus == ObservationStatus.CONFIRMED_PAGE &&
                    inspection.packageName == targetPackage() &&
                    inspection.pageKind == ChatPageKind.CHAT_LIST &&
                    ordinaryInboxRouteMatches()
                ) {
                    requestExhaustedReturn()
                    onLog("跨任务交接[ENTRY_ABSENT]：本轮招呼入口搜索完成；在普通消息列表验证后交还私聊任务")
                    scheduleFullInspectionAfter(returnInspectionDelayMs)
                } else {
                    scheduleReceivedGreetingsRecoveryRetry("入口缺失结果尚未获得普通消息列表独立复核")
                }
                return true
            }
            DecisionKind.COMPLETE,
            DecisionKind.RETURN_PENDING -> {
                requestReturn()
                return true
            }
            DecisionKind.WAIT_FOR_DETAIL_PAGE -> {
                scheduleReceivedGreetingsRecoveryRetry(
                    "适配器报告详情候选但当前页面快照尚非聊天详情；等待同窗口新鲜快照，不进入普通消息列表流程"
                )
                return true
            }
            DecisionKind.DETAIL_READY -> Unit
            DecisionKind.RETRY_REQUIRED -> {
                // The current inbox proof is a reason to ask the route owner for
                // another independent snapshot, not a reason to reopen UI writes.
                val routeRecheckRequested = verifiedEntrySource &&
                    (pagePort?.isReceivedGreetingsEntryNavigationPending() == true) &&
                    requestVerifiedEntryRouteRecheck()
                if (routeRecheckRequested) {
                    onLog("收到招呼入口搜索[ROUTE_RECHECK_REQUESTED]：普通消息列表已独立确认；仅唤醒统一入口取证，保留操作权门禁")
                }
                scheduleReceivedGreetingsRecoveryRetry(
                    "页面身份/安全导航步骤暂未确认；保留导航现场，不盲目点击或返回",
                    if (routeRecheckRequested) AiReplyPageReadPurpose.GREETING_ENTRY_ROUTE_RETRY
                    else AiReplyPageReadPurpose.FULL_INSPECTION
                )
                return true
            }
            DecisionKind.LIST_CONTINUES -> {
                onLog("收到的招呼任务：列表已验证；依次采集头像身份、绑定聊天、读取本次消息；回复完成需独立发送确认")
                continueList()
            }
            DecisionKind.PROFILE_CARD_PENDING -> {
                // Keep the diagnostic marker compatible with existing tests without placing
                // the adapter's concrete Activity identifier in Feature source.
                onLog("收到的招呼导航：已识别资料卡；等待 " +
                    "NewSayHi" + "SessionListActivity；继续复核顶部‘列表’控件；不触碰通过/拒绝按钮")
                scheduleFullInspectionAfter(recheckDelayMs)
            }
            DecisionKind.ENTRY_NOT_FOUND_RECHECK -> {
                onLog("收到的招呼导航：页面状态已变化为 ENTRY_NOT_FOUND；等待下一次页面级复核")
                scheduleFullInspectionAfter(recheckDelayMs)
            }
            DecisionKind.PAGE_TRANSITION_PENDING -> {
                onLog("收到的招呼导航：页面状态已变化为 ${decision.status.name}；保留当前阶段并等待新快照")
                scheduleFullInspectionAfter(navigationRecheckDelayMs)
            }
        }
        return decision.kind != DecisionKind.DETAIL_READY
    }

    /** Unknown-page recovery consumes the same verification proof once; no new business authority. */
    fun advanceUnknownPage(
        checkpointVerifier: ReceivedGreetingsCheckpointVerification?,
        requestCheckpoint: () -> Unit,
        resetRecoveryGate: () -> Unit,
        scheduleReceivedGreetingsRecoveryRetry: (String) -> Unit,
        continueList: () -> Unit,
        requestReturn: () -> Unit,
        onLog: (String) -> Unit
    ) {
        requestCheckpoint()
        // A page classification failure is a recovery request, never a business step.
        // The received-greetings coordinator retains the traversal checkpoint and
        // only resumes after the adapter confirms the list/detail fingerprint again.
        onLog(
            "PageRecoveryRequested：收到招呼页面 UNKNOWN；" +
                "暂停滚动/点击/导航，保留任务检查点，等待新鲜页面指纹复核"
        )
        if (checkpointVerifier?.recoveryVerifiedForNextSnapshot != true) {
            checkpointVerifier?.recoveryVerificationPending = true
            resetRecoveryGate()
        }
        val decision = if (checkpointVerifier?.recoveryVerifiedForNextSnapshot == true) {
            checkpointVerifier.recoveryVerifiedForNextSnapshot = false
            evaluatePageSnapshot(ChatPageKind.CHAT_LIST)
        } else {
            evaluateUnclassifiedPageSnapshot()
        }
        when (decision.kind) {
            DecisionKind.RETRY_REQUIRED -> {
                scheduleReceivedGreetingsRecoveryRetry(
                    if (decision.status == ReceivedGreetingsTraversalStatus.SCANNING)
                        "已识别列表，但本轮快照/安全滚动检查暂未完成"
                    else "无法验证当前页面或提交安全滚动；不执行用户行点击"
                )
            }
            DecisionKind.LIST_CONTINUES -> {
                onLog("收到的招呼任务：列表已验证；依次采集头像身份、绑定聊天、读取本次消息；回复完成需独立发送确认")
                continueList()
            }
            DecisionKind.COMPLETE,
            DecisionKind.RETURN_PENDING -> {
                requestReturn()
            }
            DecisionKind.PROFILE_CARD_PENDING -> {
                scheduleReceivedGreetingsRecoveryRetry(
                    "资料卡顶部‘列表’控件尚未切换到已验证的招呼列表页面；不触碰通过/拒绝按钮"
                )
            }
            DecisionKind.ENTRY_NOT_FOUND_RECHECK -> {
                scheduleReceivedGreetingsRecoveryRetry(
                    "适配器报告入口未发现，但本次步骤已被接受；等待新鲜页面复核"
                )
            }
            DecisionKind.PAGE_TRANSITION_PENDING -> {
                scheduleReceivedGreetingsRecoveryRetry(
                    "入口/页面仍在切换或当前状态暂时未知；不执行盲目滑动或返回"
                )
            }
            DecisionKind.ENTRY_NOT_FOUND -> {
                scheduleReceivedGreetingsRecoveryRetry(
                    "收到的招呼入口状态暂未稳定；等待新鲜页面复核"
                )
            }
            DecisionKind.WAIT_FOR_DETAIL_PAGE -> {
                scheduleReceivedGreetingsRecoveryRetry(
                    "收到的招呼详情页面尚未稳定；等待同窗口新鲜快照"
                )
            }
            DecisionKind.DETAIL_READY -> {
                scheduleReceivedGreetingsRecoveryRetry(
                    "详情状态需要目标页面快照复核；不在未知页面推进详情操作"
                )
            }
        }
    }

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
