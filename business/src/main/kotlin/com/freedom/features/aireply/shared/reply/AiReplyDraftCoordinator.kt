package com.freedom.features.aireply.shared.reply

import com.freedom.features.aireply.ai.AiDecisionGateway
import com.freedom.features.aireply.ai.AiDecisionTaskIds
import com.freedom.features.aireply.ai.AiModelCloudConsent
import com.freedom.features.aireply.ai.AiModelCallDiagnostics
import com.freedom.features.aireply.ai.AiModelConfiguration
import com.freedom.features.aireply.ai.AiModelConfigurationRepository
import com.freedom.features.aireply.ai.AiModelDataRedactor
import com.freedom.features.aireply.ai.AiModelMessage
import com.freedom.features.aireply.ai.AiModelOutputCategory
import com.freedom.features.aireply.ai.AiModelServiceProvider
import com.freedom.features.aireply.ai.AiReplyAction
import com.freedom.features.aireply.ai.AiReplyEvaluation
import com.freedom.features.aireply.ai.AiReplyExecutionStatus
import com.freedom.features.aireply.ai.AiReplyPersonalizationRepository
import com.freedom.features.aireply.ai.AiReplyRequestTrace
import com.freedom.features.aireply.ai.AiSafeConversationText
import com.freedom.features.aireply.ai.ConversationContext
import com.freedom.features.aireply.ai.DraftHistoryMerger
import com.freedom.features.aireply.ai.DraftSegments
import com.freedom.features.aireply.receivedgreetings.GreetingReplySource
import com.freedom.features.aireply.ai.ModelContextScope
import com.freedom.features.aireply.ai.ModelDecisionConstraints
import com.freedom.features.aireply.ai.ModelDecisionRequest
import com.freedom.features.aireply.ai.ModelResponseMode
import com.freedom.features.aireply.ai.ReplyLedgerStorageException
import com.freedom.features.aireply.ai.ReplyMessageSegments
import com.freedom.features.aireply.ai.ReplySegmentTaskFactory
import com.freedom.features.aireply.ai.ReplySegmentTaskRecord
import com.freedom.features.aireply.ai.ReplySegmentTaskRepository
import com.freedom.features.aireply.ai.ReplySegmentTaskStatus
import com.freedom.features.aireply.ai.ReplyTaskRecord
import com.freedom.features.aireply.ai.ReplyTaskRepository
import com.freedom.features.aireply.ai.ReplyTaskStatus
import com.freedom.features.aireply.ai.VerifiedDraftHistory
import com.freedom.features.aireply.ai.VisibleDraftContext
import com.freedom.features.aireply.shared.read.outgoingSendEvidenceKeys
import com.freedom.features.aireply.shared.read.sendMessageEvidenceKey

import com.freedom.core.accessibility.api.ActionDispatchFact
import com.freedom.core.accessibility.gesture.GestureExecutionResult
import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.core.logging.BusinessCycleOrigin
import com.freedom.core.logging.RunLogLevel
import com.freedom.core.logging.RunLogCategory
import com.freedom.features.aireply.domain.message.ChatMessage
import com.freedom.features.aireply.domain.message.ChatMessageBatch
import com.freedom.features.aireply.domain.message.ChatMessageDirection
import com.freedom.features.aireply.domain.message.ChatMessageType
import com.freedom.features.aireply.domain.message.DirectionEvidence
import com.freedom.features.aireply.domain.message.MessageContentQuality
import com.freedom.features.aireply.domain.message.MessageReadStatus
import com.freedom.features.aireply.domain.message.OcrContentKind
import com.freedom.features.aireply.domain.message.OcrTokenStatus
import com.freedom.features.aireply.domain.message.OcrTokenSource
import com.freedom.features.aireply.domain.message.OcrTextProjectionStatus
import com.freedom.features.aireply.ports.ChatDraftInputPort
import com.freedom.features.aireply.ports.ChatDraftSendPort
import com.freedom.features.aireply.ports.ChatDraftInputResult
import com.freedom.features.aireply.ports.ChatDraftInputStatus
import com.freedom.features.aireply.ports.ChatDraftInputTarget
import com.freedom.features.aireply.ports.ChatPageKind
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.aireply.ports.UnfinishedPrivateSession
import com.freedom.features.aireply.policy.AiReplyPolicyRegistry
import com.freedom.features.aireply.policy.PolicyRegistry
import com.freedom.features.aireply.policy.TaskPolicy
import com.freedom.features.conversation.domain.contact.ContactIdentityConfidence
import com.freedom.features.conversation.domain.contact.ContactRowIdentity
import com.freedom.core.runtime.TaskScheduler
import com.freedom.core.runtime.TaskLease
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.LinkedHashSet
import java.util.UUID
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

enum class SendConfirmationResult {
    NOT_PENDING,
    WAITING,
    CONFIRMED,
    UNKNOWN
}

/**
 * Single business handoff for a multi-message send transaction. WAITING covers both a
 * segment awaiting OCR confirmation and an already confirmed segment awaiting a freshly
 * verified empty composer. Only the final fully confirmed message queue supplies a receipt.
 * The existing per-segment matcher, delays and safety gates are deliberately unchanged.
 */
/** Technical model failure before any input/send. This is not a model WAIT or a sent result. */
data class AiReplyPreSendModelFailure(
    val requestId: String,
    val requestKey: String,
    val conversationKey: String,
    val windowSessionKey: String,
    val visitToken: String,
    val taskLease: TaskLease?,
    val reasonCode: String,
    val attempts: Int,
    val retryDelayMs: Long,
    val readyToDefer: Boolean
)

/** Immutable handoff of a valid no-send model decision; not a send receipt or UI permit. */
data class AiReplyModelNoSendTerminal(
    val taskId: String,
    val requestId: String,
    val visitToken: String,
    val windowSessionKey: String,
    val taskLease: TaskLease?,
    val reasonCode: String
)

data class ReplySendTransactionOutcome(
    val status: SendConfirmationResult,
    val finalSendConfirmationId: String? = null
) {
    init {
        require(status == SendConfirmationResult.CONFIRMED || finalSendConfirmationId == null) {
            "A partial or unknown send must not carry a final confirmation ID"
        }
    }
}

/**
 * 调用已配置的远端模型并填写已验证的输入框。发送操作在本阶段之外，
 * 后续阶段可继续处理已持久化的 PENDING_SEND 状态。
 */
class AiReplyDraftCoordinator(
    private val configurationRepository: AiModelConfigurationRepository,
    private val cloudConsent: AiModelCloudConsent,
    private val personalizationRepository: AiReplyPersonalizationRepository,
    private val inputPort: ChatDraftInputPort,
    private val scheduler: TaskScheduler,
    private val isAiReplyActive: () -> Boolean,
    private val onLog: (String) -> Unit,
    private val createGateway: (AiModelConfiguration) -> AiDecisionGateway,
    private val backgroundExecutor: Executor = newDraftExecutor(),
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val chooseRandomInt: (Int, Int) -> Int = { min, max ->
        java.util.concurrent.ThreadLocalRandom.current().nextInt(min, max + 1)
    },
    private val replyTaskRepository: ReplyTaskRepository? = null,
    private val sendPort: ChatDraftSendPort? = null,
    private val replySegmentTaskRepository: ReplySegmentTaskRepository? = null,
    private val captureTaskLease: () -> TaskLease? = { null },
    /** Delivered after a durable, no-send technical failure to the task-specific runtime. */
    private val onPreSendModelFailure: (AiReplyPreSendModelFailure) -> Unit = {},
    /** For a valid no-send model outcome; never authorizes navigation or a send. */
    private val onModelNoSendTerminal: (AiReplyModelNoSendTerminal) -> Unit = {},
    /** Same immutable registry used by the composition root; never grants UI ownership. */
    private val policyRegistry: PolicyRegistry = AiReplyPolicyRegistry,
    /** Requests the existing read-only page observer after a correlated platform completion. */
    private val onSendConfirmationObservationRequested: () -> Unit = {},
    /** Greeting flow can provide the last verified message observation immediately before send. */
    /** The registered task policy selects the existing business-owned evidence source. */
    private val capturePreSendOutgoingKeys: (ReplyOriginPolicy, ChatDraftInputTarget) -> Set<String>? = { _, _ -> null },
    private val requestIdFactory: () -> UUID = UUID::randomUUID,
    private val onDiagnosticLog: (RunDiagnosticInput) -> Unit = { onLog(it.message) },
    private val captureCycleOrigin: (String?, Long?) -> BusinessCycleOrigin? = { _, _ -> null },
    private val onCycleDiagnostic: (RunDiagnosticInput) -> Unit = { onLog(it.message) },
    private val createGatewayForOrigin: (AiModelConfiguration, BusinessCycleOrigin?) -> AiDecisionGateway =
        { configuration, _ -> createGateway(configuration) }
) {
    private val pending = AtomicBoolean(false)
    private val awaitingUserSend = AtomicBoolean(false)
    private val generation = AtomicLong(0L)
    private val lock = Any()
    private val processedMessageKeys = LinkedHashSet<String>()
    private val failedRequests = linkedMapOf<String, Pair<Int, Long>>()
    /** Only a first-chunk focus rejection with a freshly re-read empty composer can be retried. */
    private val verifiedEmptyInputRetries = linkedMapOf<String, VerifiedEmptyInputRetry>()

    /** Diagnostic-only state uses the existing transaction lock; it has no business authority. */
    private val requestTrace = AiReplyRequestTrace(lock, onDiagnosticLog, MAX_PROCESSED_KEYS, MAX_EMPTY_MODEL_RETRIES)
    private var activeInputObservationAtMillis = 0L
    private var activeMessageKey: String? = null
    private var activeRequestId: String? = null
    private var activeDraftTarget: ChatDraftInputTarget? = null
    private var activeDraftVisitToken: String? = null
    private var activeExistingOutgoingKeys: Set<String> = emptySet()
    private var activeTaskId: String? = null
    /** True only while the deterministic local conservative draft is being delivered. */
    private var activeLocalConservativeFallback = false
    private val completedNoReplyVisits = LinkedHashMap<String, Pair<String, String>>()

    fun isPrivateNoReplyCompleted(visitToken: String, windowSessionKey: String): Boolean =
        isNoReplyCompleted(AiDecisionTaskIds.PRIVATE_MESSAGES, visitToken, windowSessionKey)

    fun isGreetingNoReplyCompleted(visitToken: String, windowSessionKey: String): Boolean =
        isNoReplyCompleted(AiDecisionTaskIds.RECEIVED_GREETINGS, visitToken, windowSessionKey)

    private fun isNoReplyCompleted(taskId: String, visitToken: String, windowSessionKey: String): Boolean =
        if (visitToken.isBlank() || windowSessionKey.isBlank()) false
        else synchronized(lock) { completedNoReplyVisits[taskId] == (visitToken to windowSessionKey) }
    private var pendingSendConfirmation: PendingSendConfirmation? = null
    /** A confirmed segment must obtain a fresh chat/composer observation before the next one starts. */
    private var pendingNextMessageSegment: PendingNextMessageSegment? = null
    // 回复尝试应保留当前聊天页，直到新发出的消息得到确认。
    // 清除模型或输入的 pending 标志不代表消息发送成功。
    private var replyAwaitingConfirmedSend = false
    /** Read-only scope for an obligation that has not yet been rehydrated. Never a send permit. */
    private data class HistoricalReadScope(
        val conversationKey: String,
        val observationTaskId: String?,
        val knownObligation: Boolean
    )
    private var historicalReadScope: HistoricalReadScope? = null
    private var sendConfirmationChecks = 0
    private var lastConfirmedSendId: String? = null
    private var activeMessageSegments: List<String> = emptyList()
    /** 观察到发送按钮缺失时，说明未提交手势；必须原样保留当前消息段。 */
    private var pendingSendControl: PendingSendControl? = null
    private var sendControlRetryScheduled = false
    private var sendControlRetryTicket = 0L

    private data class PendingSendControl(
        val messageKey: String,
        val requestId: String,
        val segmentIndex: Int,
        val message: String,
        val target: ChatDraftInputTarget,
        val requestGeneration: Long,
        val observations: Int = 0
    )

    private data class PendingNextMessageSegment(
        val requestId: String,
        val segmentIndex: Int,
        val requestGeneration: Long,
        val confirmedObservationAtMillis: Long,
        val confirmedObservationBatchId: String,
        val previousTarget: ChatDraftInputTarget,
        val recoveredFromLedger: Boolean = false
    )

    private data class PendingSendConfirmation(
        val sendAttemptId: String,
        val requestId: String,
        val conversationKey: String,
        val segmentIndex: Int,
        val segmentCount: Int,
        val segmentContentHash: String,
        val submittedAt: Long,
        val confirmationDeadline: Long,
        val requestGeneration: Long,
        val target: ChatDraftInputTarget,
        val draft: String,
        val existingOutgoingKeys: Set<String>,
        /** Hashed identities of outgoing bubbles visible before the original send. */
        val previousOutgoingKeyHashes: Set<String> = emptySet(),
        val recoveredFromLedger: Boolean = false,
        /** The port did not establish whether a send was dispatched. Never use live diff alone. */
        val dispatchUncertain: Boolean = false,
        /** Retained after OCR identifies a bubble so persistence retries never resend. */
        val confirmedMessageKey: String? = null,
        val confirmationId: String? = null,
        /** An accepted queue entry must settle its dispatch fact before message verification. */
        val awaitsTerminalGestureResult: Boolean = false
    )

    /**
     * One event contract across private messages and received greetings.
     * An unpersisted or recovered business origin is UNKNOWN, never guessed.
     */
    private fun recordSendTrace(
        eventType: String,
        requestId: String,
        requestGeneration: Long,
        segmentIndex: Int?,
        segmentCount: Int?,
        sendAttemptId: String? = null,
        sendConfirmationId: String? = null,
        sendStatus: String = "UNKNOWN",
        reasonCode: String = "NONE",
        recoveredFromLedger: Boolean = false
    ) = requestTrace.recordSendTrace(
        eventType, requestId, requestGeneration, segmentIndex, segmentCount,
        sendAttemptId, sendConfirmationId, sendStatus, reasonCode, recoveredFromLedger
    )

    private fun recordSendTrace(
        eventType: String,
        pending: PendingSendConfirmation,
        sendStatus: String,
        reasonCode: String = "NONE",
        sendConfirmationId: String? = null
    ) = recordSendTrace(
        eventType, pending.requestId, pending.requestGeneration,
        pending.segmentIndex, pending.segmentCount,
        pending.sendAttemptId, sendConfirmationId,
        sendStatus, reasonCode, pending.recoveredFromLedger
    )

    private data class ReadOnlyRecoveredMatch(
        val requestId: String,
        val segmentIndex: Int,
        val messageKey: String,
        val observedAtMillis: Long
    )

    private var readOnlyRecoveredMatch: ReadOnlyRecoveredMatch? = null

    private data class VerifiedEmptyInputRetry(
        val windowSessionKey: String,
        val outgoingMessageKeys: Set<String>,
        val observationAtMillis: Long
    )

    private sealed interface VisibleLedgerAdmission {
        data class Claimed(val recoveredOwner: ReplyTaskRecord?) : VisibleLedgerAdmission
        data class Pending(val queue: List<ReplySegmentTaskRecord>) : VisibleLedgerAdmission
        data class Uncertain(val record: ReplySegmentTaskRecord) : VisibleLedgerAdmission
        data class Rejected(val reason: String) : VisibleLedgerAdmission
    }

    val isPending: Boolean get() = pending.get()
    val isAwaitingUserSend: Boolean get() = awaitingUserSend.get()
    /** 对现有页面返回门禁而言，等待尚未提交的发送按钮不等于任务完成。 */
    val isSendControlRecoveryPending: Boolean get() = synchronized(lock) { pendingSendControl != null }
    /** A submitted send requires fresh read-only confirmation; draft generation alone does not. */
    val isSendConfirmationPending: Boolean get() = synchronized(lock) {
        pendingSendConfirmation != null || pendingNextMessageSegment != null
    }
    /**
     * Distinct from isSendConfirmationPending: an unresolved journal needs observations
     * before any executable transaction exists. The task identifies the current read
     * route, not the historical business owner. Runtime still verifies the live binding.
     */
    fun needsHistoricalSendRead(snapshot: ChatPageSnapshot? = null): Boolean {
        val taskId = captureTaskLease()?.taskId
        return synchronized(lock) {
            val scope = historicalReadScope ?: return@synchronized false
            replyAwaitingConfirmedSend && pendingSendConfirmation == null &&
                pendingNextMessageSegment == null && pendingSendControl == null &&
                !pending.get() && !awaitingUserSend.get() && scope.observationTaskId == taskId &&
                (snapshot == null || (snapshot.pageKind == ChatPageKind.CHAT_DETAIL_CANDIDATE &&
                    snapshot.conversationIdentityKey() == scope.conversationKey))
        }
    }

    /** Only a durably confirmed preceding segment may authorize cached outgoing baseline evidence. */
    val nextSegmentConfirmedObservationId: String? get() = synchronized(lock) {
        pendingNextMessageSegment?.takeIf {
            pendingSendConfirmation == null && !it.recoveredFromLedger &&
                isCurrentGeneration(it.requestGeneration) && activeRequestId == it.requestId
        }?.confirmedObservationBatchId
    }
    val isConversationReturnBlocked: Boolean get() = synchronized(lock) {
        pending.get() || awaitingUserSend.get() ||
            pendingSendConfirmation != null || replyAwaitingConfirmedSend
    }

    /**
     * Releases the in-memory chat hold after the user manually returned to the greeting list.
     * The durable SENT_UNCONFIRMED segment is deliberately retained for read-only recovery on
     * the next visit to the same conversation; this method never retries or marks it successful.
     */
    fun deferUnconfirmedSendForManualReturn(): Boolean = synchronized(lock) {
        if (activeTaskId != AiDecisionTaskIds.RECEIVED_GREETINGS ||
            pendingSendConfirmation == null
        ) return false
        pendingSendConfirmation = null
        pendingNextMessageSegment = null
        pendingSendControl = null
        pending.set(false)
        awaitingUserSend.set(false)
        historicalReadScope = null
        replyAwaitingConfirmedSend = false
        sendConfirmationChecks = 0
        onLog("收到招呼未确认发送[MANUAL_RETURN_DEFERRED]：保留SENT_UNCONFIRMED记录；释放当前聊天页，不重发")
        true
    }

    /** Release only a submitted private send backed by the existing durable journal. */
    fun deferPrivateUnconfirmedSendForManualReturn(): Boolean {
        val candidate = synchronized(lock) {
            val confirmation = pendingSendConfirmation ?: return@synchronized null
            val requestKey = activeMessageKey ?: return@synchronized null
            if ((activeTaskId != AiDecisionTaskIds.PRIVATE_MESSAGES &&
                    !(activeTaskId == null && confirmation.recoveredFromLedger)) ||
                pendingSendControl != null || pendingNextMessageSegment != null ||
                !isCurrentGeneration(confirmation.requestGeneration) || activeRequestId != confirmation.requestId
            ) return@synchronized null
            confirmation to requestKey
        } ?: return false
        val (confirmation, requestKey) = candidate
        val durable = runCatching {
            val record = replySegmentTaskRepository?.find(
                "${confirmation.requestId}:segment:${confirmation.segmentIndex}"
            ) ?: return@runCatching false
            val owner = replyTaskRepository?.find(requestKey) ?: return@runCatching false
            record.requestId == confirmation.requestId &&
                record.conversationKey == confirmation.conversationKey &&
                record.segmentIndex == confirmation.segmentIndex &&
                record.segmentCount == confirmation.segmentCount &&
                record.segmentContentHash == confirmation.segmentContentHash &&
                record.status.requiresReadOnlySendVerification &&
                record.sendAttemptStartedAt != null &&
                record.sendWindowSessionKey?.endsWith("|conversation=${confirmation.conversationKey}") == true &&
                !record.sendChatTitleHash.isNullOrBlank() && record.sendRequestKey == requestKey &&
                owner.requestId == confirmation.requestId &&
                owner.conversationKey == confirmation.conversationKey &&
                owner.status in setOf(ReplyTaskStatus.PENDING_SEND, ReplyTaskStatus.SENDING,
                    ReplyTaskStatus.SENT_UNCONFIRMED, ReplyTaskStatus.UNKNOWN)
        }.getOrDefault(false)
        if (!durable) {
            onLog("私聊未确认发送[DEFER_JOURNAL_NOT_VERIFIED]：原发送持久化证据未复核；保留当前只读核验")
            return false
        }
        val retired = synchronized(lock) {
            if (pendingSendConfirmation != confirmation || activeMessageKey != requestKey ||
                activeRequestId != confirmation.requestId || pendingSendControl != null ||
                pendingNextMessageSegment != null || !isCurrentGeneration(confirmation.requestGeneration)
            ) false else {
                pendingSendConfirmation = null
                true
            }
        }
        if (!retired) return false
        // Retire the live hold first so reset does not rewrite a durable
        // SENT_UNCONFIRMED as UNKNOWN. The existing reset invalidates generations,
        // queued model/input/send callbacks and all old in-memory locators.
        resetForRuntimeReset()
        onLog("私聊未确认发送[MANUAL_RETURN_DEFERRED]：保留原发送记录；释放当前聊天页，不重发")
        return true
    }

    /** AI 回复运行环境停止或重建时，使迟到的回调失效。 */
    fun resetForRuntimeReset() {
        data class ResetLedgerCleanup(
            val confirmation: PendingSendConfirmation?,
            val requestKey: String?,
            val requestId: String?,
            val mayReclaimUnsubmittedRequest: Boolean
        )
        var cancelledModelLogs: List<RunDiagnosticInput>
        val cleanup: ResetLedgerCleanup
        synchronized(lock) {
            val confirmation = pendingSendConfirmation
            val requestKey = activeMessageKey
            val requestId = activeRequestId
            val mayReclaim = activeTaskId == AiDecisionTaskIds.PRIVATE_MESSAGES &&
                requestKey != null && requestId != null && activeMessageSegments.isEmpty() &&
                confirmation == null && pendingNextMessageSegment == null && pendingSendControl == null &&
                !awaitingUserSend.get()
            // Invalidate callbacks before scheduling best-effort ledger cleanup. A durable
            // pre-submit SENDING record remains non-replayable if that cleanup is delayed.
            generation.incrementAndGet()
            cancelledModelLogs = requestTrace.resetLocked()
            cleanup = ResetLedgerCleanup(confirmation, requestKey, requestId, mayReclaim)
            pending.set(false)
            awaitingUserSend.set(false)
            processedMessageKeys.clear()
            failedRequests.clear()
            verifiedEmptyInputRetries.clear()
            activeInputObservationAtMillis = 0L
            activeMessageKey = null
            activeRequestId = null
            activeDraftTarget = null
            activeDraftVisitToken = null
            activeExistingOutgoingKeys = emptySet()
            activeTaskId = null
            activeLocalConservativeFallback = false
            completedNoReplyVisits.clear()
            pendingSendConfirmation = null
            pendingNextMessageSegment = null
            readOnlyRecoveredMatch = null
            historicalReadScope = null
            replyAwaitingConfirmedSend = false
            sendConfirmationChecks = 0
            lastConfirmedSendId = null
            activeMessageSegments = emptyList()
            pendingSendControl = null
            sendControlRetryScheduled = false
            sendControlRetryTicket++
        }
        cancelledModelLogs.forEach { runCatching { onDiagnosticLog(it) } }
        if (cleanup.confirmation == null && !cleanup.mayReclaimUnsubmittedRequest) return
        val accepted = runCatching {
            backgroundExecutor.execute {
                val confirmation = cleanup.confirmation
                var uncertainRecordRetained = false
                if (confirmation != null && !cleanup.requestId.isNullOrBlank()) {
                    uncertainRecordRetained = !runCatching {
                        val repository = replySegmentTaskRepository ?: return@runCatching false
                        val record = repository.find(
                            "${cleanup.requestId}:segment:${confirmation.segmentIndex}"
                        ) ?: return@runCatching false
                        if (record.status == ReplySegmentTaskStatus.SENT ||
                            record.status == ReplySegmentTaskStatus.UNKNOWN) true
                        else if (record.status in setOf(ReplySegmentTaskStatus.SENDING,
                                ReplySegmentTaskStatus.SENT_UNCONFIRMED)) {
                            repository.updateAndReadBack(record, record.copy(status = ReplySegmentTaskStatus.UNKNOWN))
                        } else false
                    }.getOrDefault(false)
                }
                if (cleanup.mayReclaimUnsubmittedRequest) runCatching {
                    val key = cleanup.requestKey ?: return@runCatching
                    val requestId = cleanup.requestId ?: return@runCatching
                    val journal = replyTaskRepository ?: return@runCatching
                    val record = journal.find(key)
                    if (record?.requestId == requestId &&
                        record.status in setOf(ReplyTaskStatus.REQUESTED, ReplyTaskStatus.MODEL_COMPLETED) &&
                        replySegmentTaskRepository?.findByRequest(requestId)?.isEmpty() == true
                    ) journal.updateStatusAndReadBack(record, ReplyTaskStatus.FAILED_RETRYABLE, nowMillis())
                }
                if (uncertainRecordRetained) runCatching {
                    onLog("AI 任务隔离[UNKNOWN_JOURNAL_UPDATE_UNCONFIRMED]：保留原有发送持久化证据；仅允许后续原会话只读核验，不重发")
                }
            }
        }.isSuccess
        if (!accepted) runCatching {
            onLog("AI 运行重置[LEDGER_CLEANUP_DEFERRED]：旧代次已失效；保留原账本，后续按只读恢复校验")
        }
    }

    fun startupFailure(): String? {
        if (!cloudConsent.isGranted()) return "CLOUD_PROCESSING_CONSENT_REQUIRED"
        val configuration = runCatching { configurationRepository.load().normalized() }.getOrNull()
            ?: return "MODEL_CONFIGURATION_LOAD_FAILED"
        return if (configuration.isReadyForCloudProvider) null else "MODEL_CONFIGURATION_NOT_READY"
    }

    /** 无生成前确认；合并已解析联系人历史与当前窗口消息。 */
    private fun replyRequestKey(contactId: String, conversation: String, incoming: ChatMessage): String =
        fingerprint("$contactId|$conversation|${incoming.stableLogicalMessageId}|${incoming.effectiveContentRevision}")

    /** Same key used by the shared visible-draft entry, with no side effects or model call. */
    fun privateVisibleReplyRequestKey(batch: ChatMessageBatch, snapshot: ChatPageSnapshot): String? {
        val conversation = snapshot.conversationIdentityKey() ?: return null
        val contact = batch.windowSessionKey ?: return null
        val incoming = VisibleDraftContext.replyTarget(batch) ?: return null
        return replyRequestKey(contact, conversation, incoming)
    }

    fun generateVisibleDraft(batch: ChatMessageBatch, snapshot: ChatPageSnapshot,
                             visitToken: String = batch.windowSessionKey.orEmpty(),
                             history: VerifiedDraftHistory? = null,
                             taskId: String = AiDecisionTaskIds.PRIVATE_MESSAGES,
                             recoveredPrivateRequestKey: String? = null,
                             greetingSource: GreetingReplySource? = null): Boolean {
        val policy = policyRegistry.resolve(taskId)?.takeIf { it.taskId == taskId }
            ?: return reject("AI_TASK_POLICY_NOT_REGISTERED")
        val visible = VisibleDraftContext.build(batch, visitToken) ?: run {
            runCatching {
                val admission = VisibleDraftContext.assess(batch)
                onLog("AI_CONTEXT_SOURCE batchAccepted=false;observation=${diagnosticHash(batch.effectiveObservationBatchId)};" +
                    "sourceMessages=${batch.messages.size};reason=${if (visitToken.isBlank()) "VISIT_TOKEN_MISSING" else admission.reason}")
            }
            return reject("VISIBLE_DRAFT_CONTEXT_UNAVAILABLE")
        }
        val context = DraftHistoryMerger.merge(visible, batch, policy.contextPolicy().selectHistory(history))
        val contextScope = if (context.messages.size > visible.messages.size) {
            ModelContextScope.VERIFIED_HISTORY_WITH_CURRENT_WINDOW
        } else {
            ModelContextScope.CURRENT_WINDOW_ONLY
        }
        return generateAndFill(batch, null, snapshot, context, visitToken, taskId, contextScope,
            recoveredPrivateRequestKey, greetingSource)
    }

    /** 仅在平台身份和当前聊天标题均已验证后调用。 */
    fun generateAndFill(
        batch: ChatMessageBatch,
        identity: ContactRowIdentity?,
        snapshot: ChatPageSnapshot,
        context: ConversationContext,
        visitToken: String = batch.windowSessionKey.orEmpty(),
        taskId: String = AiDecisionTaskIds.PRIVATE_MESSAGES,
        contextScope: ModelContextScope = if (context.currentWindowDraft) {
            ModelContextScope.CURRENT_WINDOW_ONLY
        } else {
            ModelContextScope.VERIFIED_HISTORY_WITH_CURRENT_WINDOW
        },
        recoveredPrivateRequestKey: String? = null,
        greetingSource: GreetingReplySource? = null
    ): Boolean {
        if (synchronized(lock) { historicalReadScope != null })
            return reject("HISTORY_SEND_READ_REQUIRED")
        val policy = policyRegistry.resolve(taskId)?.takeIf { it.taskId == taskId }
            ?: return reject("AI_TASK_POLICY_NOT_REGISTERED")
        // A greeting must remain current-window-only even if a caller supplies history
        // directly through generateAndFill instead of generateVisibleDraft.
        if (policy.contextPolicy().scope == ModelContextScope.CURRENT_WINDOW_ONLY) {
            if (contextScope != ModelContextScope.CURRENT_WINDOW_ONLY || !context.currentWindowDraft ||
                context.messages != VisibleDraftContext.build(batch, visitToken)?.messages
            ) return reject("AI_TASK_POLICY_CONTEXT_MISMATCH")
        }
        val localDraft = context.currentWindowDraft
        val contactId = if (localDraft) VisibleDraftContext.build(batch, visitToken)?.contactId ?: return reject("CHAT_WINDOW_UNAVAILABLE")
            else identity?.contactId?.takeIf(String::isNotBlank) ?: return reject("CONTACT_ID_MISSING")
        if (!localDraft && identity?.confidence != ContactIdentityConfidence.PLATFORM_ID_VERIFIED) {
            return reject("CONTACT_IDENTITY_UNVERIFIED")
        }
        if (context.contactId != contactId || (!localDraft && context.identityConversationMismatch())) {
            return reject("CONVERSATION_CONTEXT_MISMATCH")
        }
        if (snapshot.pageKind != ChatPageKind.CHAT_DETAIL_CANDIDATE ||
            snapshot.packageName.isBlank() || snapshot.conversationIdentityKey() == null
        ) return reject("CHAT_PAGE_NOT_CONFIRMED")
        val windowIdentity = snapshot.windowIdentityKey() ?: return reject("CHAT_WINDOW_UNAVAILABLE")
        val conversationIdentity = snapshot.conversationIdentityKey() ?: return reject("CHAT_IDENTITY_UNAVAILABLE")
        val inputTarget = snapshot.inputFieldTarget ?: return reject("CHAT_INPUT_NOT_FOUND")
        val window = inputTarget.window
        val expectedWindowSessionKey =
            "${window.packageName}|${window.windowId}|${window.generation}|conversation=$conversationIdentity"
        if (batch.windowSessionKey != expectedWindowSessionKey) {
            return reject("MESSAGE_WINDOW_MISMATCH")
        }
        val visible = if (localDraft) VisibleDraftContext.build(batch, visitToken) else null
        if (localDraft && (visible == null || context.conversationId != visible.conversationId ||
                context.messages.takeLast(visible.messages.size) != visible.messages)) return reject("VISIBLE_CONTEXT_MISMATCH")
        val latestIncoming = (if (localDraft) VisibleDraftContext.replyTarget(batch)
            else batch.messagesBottomToTop.firstOrNull {
                it.isAiInputEligible && AiSafeConversationText.legacy(it.content) != null &&
                    it.direction == ChatMessageDirection.INCOMING
            }) ?: return reject("NO_VERIFIED_INCOMING_MESSAGE")
        val latestSafeText = if (localDraft) {
            AiSafeConversationText.visible(batch, latestIncoming)
        } else {
            AiSafeConversationText.legacy(latestIncoming.content)
        } ?: return reject("LATEST_CONTEXT_MESSAGE_NOT_INCOMING")
        if (context.messages.isEmpty() || context.messages.last().role != AiModelMessage.Role.USER ||
            context.messages.last().content != latestSafeText.take(2_000)
        ) return reject("LATEST_CONTEXT_MESSAGE_NOT_INCOMING")
        if (!localDraft && !context.hasVerifiedIncoming) return reject("NO_VERIFIED_INCOMING_CONTEXT")
        if (!isAiReplyActive()) return reject("AI_REPLY_NOT_ACTIVE")
        if (!cloudConsent.isGranted()) return reject("CLOUD_PROCESSING_CONSENT_REQUIRED")

        val configuration = runCatching { configurationRepository.load().normalized() }.getOrElse {
            return reject("MODEL_CONFIGURATION_LOAD_FAILED")
        }
        if (!configuration.isReadyForCloudProvider) return reject("MODEL_CONFIGURATION_NOT_READY")
        val target = ChatDraftInputTarget(
            packageName = snapshot.packageName,
            activityClass = snapshot.activityClass,
            windowIdentityKey = windowIdentity,
            conversationIdentityKey = conversationIdentity,
            windowSessionKey = expectedWindowSessionKey,
            nodeTarget = inputTarget,
            expectedChatTitle = snapshot.chatTitleText,
            taskLease = captureTaskLease()
        )
        // 窗口代次用于防止旧回调继续执行，不代表新的模型任务身份。
        val sourceHash = greetingSourceHash(greetingSource)
        if (taskId == AiDecisionTaskIds.RECEIVED_GREETINGS && replyTaskRepository != null &&
            (sourceHash == null || target.taskLease?.taskId != taskId)
        ) return reject("GREETING_REPLY_SOURCE_UNVERIFIED")
        val dedupeConversationKey = conversationIdentity
        val currentDedupeKey = replyRequestKey(contactId, dedupeConversationKey, latestIncoming)
        val dedupeKey = if (recoveredPrivateRequestKey == null) currentDedupeKey else {
            if (taskId != AiDecisionTaskIds.PRIVATE_MESSAGES || !localDraft) return reject("PRIVATE_PENDING_RESTORE_SCOPE_MISMATCH")
            recoveredPrivateRequestKey
        }
        // 新的已验证聊天观察可以将尚未提交的待发送动作重新绑定到新的
        // 窗口代次；不得重新生成模型回复，也不得重写输入框内容。
        val awaitingControl = synchronized(lock) { pendingSendControl }
        if (awaitingControl != null) {
            if (awaitingControl.messageKey != dedupeKey) return reject("SEND_CONTROL_PENDING_OTHER_CONVERSATION")
            val verified = runCatching { inputPort.verifyDraft(target, awaitingControl.message) }
                .getOrNull()?.status == ChatDraftInputStatus.VERIFIED
            if (verified) {
                synchronized(lock) {
                    if (pendingSendControl?.requestId == awaitingControl.requestId) {
                        pendingSendControl = pendingSendControl?.copy(target = target)
                    }
                }
                onLog("AI 待发送节点观察：原草稿仍在当前会话；更新窗口证据，等待安全重定位发送按钮")
                schedulePendingSendControlRetry()
            } else {
                onLog("AI 待发送节点观察：当前草稿未确认；保留原消息段，不覆盖输入、不执行发送")
            }
            return true
        }
        // A failed first focus action never submitted a send gesture. Even so, do not retry
        // until a later message observation confirms the same chat, unchanged outgoing
        // messages and an empty, freshly located composer.
        val verifiedRetry = synchronized(lock) { verifiedEmptyInputRetries[dedupeKey] }
        if (verifiedRetry != null) {
            val outgoingNow = outgoingSendEvidenceKeys(batch)
            if (verifiedRetry.windowSessionKey != batch.windowSessionKey ||
                batch.capturedAtMillis <= verifiedRetry.observationAtMillis ||
                outgoingNow != verifiedRetry.outgoingMessageKeys ||
                runCatching { inputPort.verifyDraft(target, "") }.getOrNull()?.status != ChatDraftInputStatus.VERIFIED
            ) return reject("DRAFT_INPUT_RETRY_REQUIRES_FRESH_EMPTY_UNCHANGED_CHAT")
        }
        val requestId = requestIdFactory().toString()
        val taskRecord = ReplyTaskRecord(
            requestKey = dedupeKey,
            conversationKey = dedupeConversationKey,
            logicalMessageId = latestIncoming.stableLogicalMessageId,
            contentRevision = latestIncoming.effectiveContentRevision,
            status = ReplyTaskStatus.REQUESTED,
            requestId = requestId,
            updatedAtMillis = nowMillis(),
            userId = contactId,
            originTaskId = taskId,
            greetingSourceHash = if (taskId == AiDecisionTaskIds.RECEIVED_GREETINGS) sourceHash.orEmpty() else ""
        )
        // Diagnostic snapshot uses the original admitted target lease, not the
        // draft-local generation or whichever lease exists at callback time.
        val cycleOrigin = runCatching {
            target.taskLease?.takeIf { it.taskId == policy.taskId }?.let {
                captureCycleOrigin(it.taskId, it.runGeneration)
            } ?: captureCycleOrigin(null, null)
        }.getOrNull()
        val requestGeneration = synchronized(lock) {
            if (historicalReadScope != null) return reject("HISTORY_SEND_READ_REQUIRED")
            if (awaitingUserSend.get()) return reject("DRAFT_AWAITING_USER_SEND")
            if (pending.get()) return reject("DRAFT_REQUEST_ALREADY_PENDING")
            if (dedupeKey in processedMessageKeys) return reject("DUPLICATE_INCOMING_MESSAGE")
            val failure = failedRequests[dedupeKey]
            if (failure != null && (failure.first >= 2 || nowMillis() < failure.second)) {
                return reject("DRAFT_FAILURE_COOLDOWN_OR_RETRY_LIMIT")
            }
            activeMessageKey = dedupeKey
            replyAwaitingConfirmedSend = true
            activeRequestId = requestId
            activeDraftTarget = target
            activeDraftVisitToken = visitToken
            activeTaskId = taskId
            // Old successful requests may have retained their in-memory segment list.
            // Starting a new model request must not inherit that prior queue.
            activeMessageSegments = emptyList()
            activeInputObservationAtMillis = batch.capturedAtMillis
            verifiedEmptyInputRetries.remove(dedupeKey)
            activeExistingOutgoingKeys = outgoingSendEvidenceKeys(batch)
            pending.set(true)
            generation.get()
        }
        var synchronousAdmissionResult: Boolean? = null
        val accepted = runCatching {
            val admissionCallerThread = Thread.currentThread()
            backgroundExecutor.execute {
                val admission = inspectAndClaimVisibleDraft(
                    taskRecord, taskId, dedupeKey, dedupeConversationKey, latestIncoming,
                    batch, greetingSource, recoveredPrivateRequestKey, requestGeneration
                )
                val continueAdmission = {
                        completeVisibleDraftAdmission(
                            admission, batch, visible, context, target, configuration,
                            requestId, requestGeneration, policy, contextScope, cycleOrigin,
                            taskRecord, greetingSource
                        )
                    }
                if (Thread.currentThread() === admissionCallerThread) {
                    synchronousAdmissionResult = runCatching { continueAdmission() }.getOrDefault(false)
                } else {
                    val scheduled = runCatching {
                        scheduler.schedule(0L) { continueAdmission(); Unit }
                    }.isSuccess
                    if (!scheduled) {
                    if (admission is VisibleLedgerAdmission.Claimed) cleanupUnsubmittedClaim(taskRecord)
                    retireVisibleDraftAdmission(dedupeKey, requestId, requestGeneration)
                    runCatching { onLog("AI 回复账本准入[SCHEDULER_REJECTED]：保留原持久化记录；等待新鲜观察重试") }
                    }
                }
            }
        }.isSuccess
        if (!accepted) {
            retireVisibleDraftAdmission(dedupeKey, requestId, requestGeneration)
            return reject("BACKGROUND_EXECUTOR_REJECTED")
        }
        cycleDiagnostic(cycleOrigin, requestId, requestGeneration, taskId, "AI_LEDGER_ADMISSION_SUBMITTED",
            RunLogLevel.INFO, RunLogCategory.TASK, "SUBMITTED",
            "AI 回复账本准入：已提交后台核验；账本认领完成前不会请求模型")
        return synchronousAdmissionResult ?: true
    }

    /** All durable admission reads and the request claim run on the existing executor. */
    private fun inspectAndClaimVisibleDraft(
        taskRecord: ReplyTaskRecord,
        taskId: String,
        requestKey: String,
        conversationKey: String,
        latestIncoming: ChatMessage,
        batch: ChatMessageBatch,
        greetingSource: GreetingReplySource?,
        recoveredPrivateRequestKey: String?,
        requestGeneration: Long
    ): VisibleLedgerAdmission {
        return try {
        if (!isCurrentGeneration(requestGeneration))
            return VisibleLedgerAdmission.Rejected("STALE_REQUEST_GENERATION")
        val recoveredOwner = if (recoveredPrivateRequestKey == null) null else {
            val owner = replyTaskRepository?.find(recoveredPrivateRequestKey)
            if (owner == null || owner.conversationKey != conversationKey ||
                owner.logicalMessageId != latestIncoming.stableLogicalMessageId ||
                owner.contentRevision != latestIncoming.effectiveContentRevision ||
                owner.status != ReplyTaskStatus.PENDING_SEND ||
                !historicalOwnerMatches(owner, taskId, recoveredPrivateRequestKey, greetingSource)
            ) return VisibleLedgerAdmission.Rejected("PRIVATE_PENDING_RESTORE_REQUEST_MISMATCH")
            owner
        }
        val conversationSegments = replySegmentTaskRepository?.findByConversation(conversationKey)
        if (conversationSegments != null) {
            val savedPendingOwner = recoveredOwner ?: if (conversationSegments.any {
                    it.status == ReplySegmentTaskStatus.PENDING_SEND
                }) replyTaskRepository?.find(requestKey) else null
            val savedPending = conversationSegments.groupBy { it.requestId }.values.mapNotNull { records ->
                val sorted = records.sortedBy { it.segmentIndex }
                val pendingRecords = sorted.filter { it.status == ReplySegmentTaskStatus.PENDING_SEND }
                val pendingRecord = pendingRecords.singleOrNull() ?: return@mapNotNull null
                if (classifyHistoricalQueue(sorted, pendingRecord.requestId, conversationKey) !=
                    HistoricalQueueKind.PENDING_SEND
                ) return@mapNotNull null
                val owner = savedPendingOwner
                if (owner?.requestId != pendingRecord.requestId ||
                    !historicalOwnerMatches(owner, taskId, requestKey, greetingSource)
                ) return@mapNotNull null
                if (pendingRecord.segmentIndex == 0 && owner.status != ReplyTaskStatus.PENDING_SEND)
                    return@mapNotNull null
                if (batch.messages.any {
                        it.direction == ChatMessageDirection.OUTGOING &&
                            it.contentQuality == MessageContentQuality.VERIFIED &&
                            (fingerprint(it.content.orEmpty()) == pendingRecord.segmentContentHash ||
                                matchesWrappedSendText(batch, it, pendingRecord.segmentContent,
                                    pendingRecord.segmentContentHash))
                    }
                ) return@mapNotNull null
                sorted
            }.maxByOrNull { it.first().createdAt }
            if (savedPending != null) return VisibleLedgerAdmission.Pending(savedPending)
            if (recoveredPrivateRequestKey != null)
                return VisibleLedgerAdmission.Rejected("PRIVATE_PENDING_RESTORE_QUEUE_NOT_VERIFIED")
            conversationSegments.firstOrNull { it.status.requiresReadOnlySendVerification }?.let {
                return VisibleLedgerAdmission.Uncertain(it)
            }
        } else if (recoveredPrivateRequestKey != null) {
            return VisibleLedgerAdmission.Rejected("PRIVATE_PENDING_RESTORE_QUEUE_NOT_VERIFIED")
        }
        val repository = replyTaskRepository
        if (repository != null && !repository.tryClaim(taskRecord, REPLY_TASK_REQUEST_TIMEOUT_MILLIS)) {
            val status = repository.find(requestKey)?.status?.name ?: "CLAIM_FAILED"
            return VisibleLedgerAdmission.Rejected("PERSISTED_REPLY_TASK_$status")
        }
        VisibleLedgerAdmission.Claimed(recoveredOwner)
        } catch (_: Throwable) {
            VisibleLedgerAdmission.Rejected("REPLY_LEDGER_UNAVAILABLE")
        }
    }

    /** Recheck the immutable request owner, current task lease and live composer before model work. */
    private fun completeVisibleDraftAdmission(
        admission: VisibleLedgerAdmission,
        batch: ChatMessageBatch,
        visible: ConversationContext?,
        context: ConversationContext,
        target: ChatDraftInputTarget,
        configuration: AiModelConfiguration,
        requestId: String,
        requestGeneration: Long,
        policy: TaskPolicy,
        contextScope: ModelContextScope,
        cycleOrigin: BusinessCycleOrigin?,
        taskRecord: ReplyTaskRecord,
        greetingSource: GreetingReplySource?
    ): Boolean {
        val current = synchronized(lock) {
            isCurrentGeneration(requestGeneration) && activeMessageKey == taskRecord.requestKey &&
                activeRequestId == requestId && activeDraftTarget == target && pending.get()
        }
        if (!current || (target.taskLease != null && captureTaskLease() != target.taskLease) ||
            !isAiReplyActive()
        ) {
            if (admission is VisibleLedgerAdmission.Claimed) cleanupUnsubmittedClaim(taskRecord)
            retireVisibleDraftAdmission(taskRecord.requestKey, requestId, requestGeneration)
            return false
        }
        when (admission) {
            is VisibleLedgerAdmission.Rejected -> {
                retireVisibleDraftAdmission(taskRecord.requestKey, requestId, requestGeneration)
                runCatching { onLog("AI 回复账本准入[REJECTED]：reason=${admission.reason}；不请求模型、不输入、不发送") }
                return false
            }
            is VisibleLedgerAdmission.Uncertain -> {
                retireVisibleDraftAdmission(taskRecord.requestKey, requestId, requestGeneration)
                runCatching {
                    onLog("RECOVERY_UNCERTAIN_SEND_REQUIRES_READ_ONLY_CONFIRMATION")
                    onLog("AI 段任务恢复[READ_ONLY_REQUIRED]：requestId=${admission.record.requestId.take(12)}；" +
                        "segmentIndex=${admission.record.segmentIndex}；status=${admission.record.status.name}；禁止重新输入或发送")
                }
                return false
            }
            is VisibleLedgerAdmission.Pending -> {
                val queue = admission.queue
                val pendingRecord = queue.singleOrNull { it.status == ReplySegmentTaskStatus.PENDING_SEND }
                    ?.takeIf { record ->
                        runCatching { inputPort.verifyDraft(target, record.segmentContent) }
                            .getOrNull()?.status == ChatDraftInputStatus.VERIFIED
                    }
                if (pendingRecord == null) {
                    retireVisibleDraftAdmission(taskRecord.requestKey, requestId, requestGeneration)
                    runCatching { onLog("AI 待发送恢复[COMPOSER_NOT_VERIFIED]：保留原分段账本，不请求模型、不输入、不发送") }
                    return false
                }
                val restored = synchronized(lock) {
                    if (!isCurrentGeneration(requestGeneration) || activeMessageKey != taskRecord.requestKey ||
                        activeRequestId != requestId || !pending.get() || pendingSendConfirmation != null ||
                        historicalReadScope != null
                    ) false else {
                        activeRequestId = pendingRecord.requestId
                        activeDraftTarget = target
                        activeExistingOutgoingKeys = outgoingSendEvidenceKeys(batch)
                        activeMessageSegments = queue.map { it.segmentContent }
                        replyAwaitingConfirmedSend = true
                        pendingSendControl = PendingSendControl(
                            taskRecord.requestKey, pendingRecord.requestId, pendingRecord.segmentIndex,
                            pendingRecord.segmentContent, target, requestGeneration
                        )
                        true
                    }
                }
                if (!restored) return false
                runCatching {
                    onLog("AI 待发送事务恢复[PENDING_SEND]：requestId=${pendingRecord.requestId.take(12)}；" +
                        "segmentIndex=${pendingRecord.segmentIndex}；草稿已复核；不生成新草稿、不重发已确认段")
                }
                schedulePendingSendControlRetry()
                return true
            }
            is VisibleLedgerAdmission.Claimed -> {
                // A fresh live composer check also proves that the delayed ledger callback
                // still belongs to the same chat window before the model request is started.
                val pageStillCurrent = runCatching { inputPort.verifyDraft(target, "") }
                    .getOrNull()?.status == ChatDraftInputStatus.VERIFIED
                if (!pageStillCurrent) {
                    cleanupUnsubmittedClaim(taskRecord)
                    retireVisibleDraftAdmission(taskRecord.requestKey, requestId, requestGeneration)
                    runCatching { onLog("AI 回复账本准入[PAGE_REVALIDATION_REQUIRED]：当前聊天或空输入框未复核；不请求模型") }
                    return false
                }
                val admitted = synchronized(lock) {
                    if (!isCurrentGeneration(requestGeneration) || activeMessageKey != taskRecord.requestKey ||
                        activeRequestId != requestId || activeDraftTarget != target || !pending.get()
                    ) false else {
                        processedMessageKeys += taskRecord.requestKey
                        while (processedMessageKeys.size > MAX_PROCESSED_KEYS) {
                            processedMessageKeys.remove(processedMessageKeys.first())
                        }
                        requestTrace.beginLocked(requestId, policy.taskId, requestGeneration, cycleOrigin)
                        true
                    }
                }
                if (!admitted) {
                    cleanupUnsubmittedClaim(taskRecord)
                    retireVisibleDraftAdmission(taskRecord.requestKey, requestId, requestGeneration)
                    return false
                }
                runCatching { logContextDiagnostics(batch, visible, context, requestId, contextScope, cycleOrigin, requestGeneration, policy.taskId) }
                val accepted = runCatching {
                    backgroundExecutor.execute {
                        try {
                            generateOnBackground(configuration, context, target, requestGeneration,
                                requestId, policy, contextScope, cycleOrigin = cycleOrigin)
                        } catch (error: Throwable) {
                            cycleDiagnostic(cycleOrigin, requestId, requestGeneration, policy.taskId,
                                "AI_DRAFT_GENERATION_FAILURE", RunLogLevel.ERROR, RunLogCategory.TASK,
                                "DRAFT_GENERATION_FAILED", "AI 回复草稿生成失败：[DRAFT_GENERATION_FAILED]；requestId=$requestId；" +
                                    "taskId=${policy.taskId}；exceptionType=${error.javaClass.simpleName}",
                                errorType = error.javaClass.simpleName)
                            finish("DRAFT_GENERATION_FAILED", requestGeneration)
                        }
                    }
                }.isSuccess
                if (!accepted) {
                    val failureHandled = runCatching {
                        backgroundExecutor.execute { finish("BACKGROUND_EXECUTOR_REJECTED", requestGeneration) }
                    }.isSuccess
                    if (!failureHandled) {
                        retireVisibleDraftAdmission(taskRecord.requestKey, requestId, requestGeneration)
                        runCatching { onLog("AI 回复草稿[BACKGROUND_EXECUTOR_REJECTED]：原 REQUESTED 记录保留并由超时核验分类；不输入、不发送") }
                    }
                    return false
                } else runCatching {
                    cycleDiagnostic(cycleOrigin, requestId, requestGeneration, policy.taskId,
                        "AI_DRAFT_MODEL_SUBMITTED", RunLogLevel.INFO, RunLogCategory.TASK, "SUBMITTED",
                        "AI 回复草稿：已提交后台模型请求；不会自动发送")
                }
                return accepted
            }
        }
    }

    /** Retire an in-memory reservation without touching a newer transaction. */
    private fun retireVisibleDraftAdmission(requestKey: String, requestId: String, requestGeneration: Long) {
        synchronized(lock) {
            if (!isCurrentGeneration(requestGeneration) || activeMessageKey != requestKey ||
                activeRequestId != requestId
            ) return
            pending.set(false)
            replyAwaitingConfirmedSend = false
            processedMessageKeys.remove(requestKey)
            activeMessageKey = null
            activeRequestId = null
            activeDraftTarget = null
            activeDraftVisitToken = null
            activeExistingOutgoingKeys = emptySet()
            activeTaskId = null
            activeMessageSegments = emptyList()
        }
    }

    /** A stale request may be reclaimed only while its exact REQUESTED owner has no segment rows. */
    private fun cleanupUnsubmittedClaim(taskRecord: ReplyTaskRecord) {
        val cleanup: () -> Unit = {
            runCatching {
                val repository = replyTaskRepository ?: return@runCatching
                val owner = repository.find(taskRecord.requestKey) ?: return@runCatching
                if (owner != taskRecord || owner.status != ReplyTaskStatus.REQUESTED) return@runCatching
                val segments = replySegmentTaskRepository
                if (segments != null && segments.findByRequest(taskRecord.requestId).isNotEmpty())
                    return@runCatching
                repository.updateStatusAndReadBack(owner, ReplyTaskStatus.FAILED_RETRYABLE, nowMillis())
            }
            Unit
        }
        runCatching { backgroundExecutor.execute(cleanup) }.onFailure {
            runCatching { onLog("AI 回复账本认领[RELEASE_DEFERRED]：旧请求未开始模型或发送；由原 REQUESTED 超时核验处理") }
        }
    }

    /** Emit source facts, not a second model/ledger lifecycle. Retain the exact original
     * request and cycle provenance, even when callbacks arrive after a later cycle opens. */
    private fun cycleDiagnostic(origin: BusinessCycleOrigin?, requestId: String,
                                requestGeneration: Long?, taskId: String?, type: String,
                                level: RunLogLevel, category: RunLogCategory, result: String,
                                message: String, reason: String? = null, errorType: String? = null,
                                observationId: String? = null) {
        runCatching { onCycleDiagnostic(RunDiagnosticInput(
            eventType = type, level = level, category = category, component = "AiReplyDraftCoordinator",
            message = message, taskId = taskId, traceId = requestId, requestId = requestId,
            requestGeneration = requestGeneration, result = result, reason = reason,
            errorType = errorType, observationId = observationId, cycleOrigin = origin
        )) }
    }

    private fun logContextDiagnostics(
        batch: ChatMessageBatch, visible: ConversationContext?, context: ConversationContext,
        requestId: String, scope: ModelContextScope, cycleOrigin: BusinessCycleOrigin?,
        requestGeneration: Long, taskId: String
    ) {
        val observation = diagnosticHash(batch.effectiveObservationBatchId)
        fun log(type: String, result: String, message: String, reason: String? = null) {
            cycleDiagnostic(cycleOrigin, requestId, requestGeneration, taskId,
                type, RunLogLevel.INFO, RunLogCategory.DATA_QUALITY, result, message, reason,
                observationId = observation)
        }
        val rows = batch.messagesBottomToTop.asReversed()
        log("AI_CONTEXT_SOURCE", batch.status.name, "AI_CONTEXT_SOURCE requestId=$requestId;observation=$observation;sourceMessages=${rows.size};" +
            "batchStatus=${batch.status};truncated=${batch.truncated};scope=$scope")
        if (visible != null) {
            val evaluated = rows.map { it to AiSafeConversationText.visible(batch, it) }
            // Use the size and actual text lengths of the selected context rather than
            // duplicating the context limit or modifying its admission policy.
            val selected = evaluated.indices.filter { evaluated[it].second != null }
                .takeLast(visible.messages.size).withIndex().associate { it.value to it.index }
            for ((index, pair) in evaluated.withIndex()) {
                val (message, safeText) = pair
                val row = message.observationRowIndex
                val projection = row?.let { batch.ocrTextProjectionsByRowIndex[it] }
                val included = index in selected
                val contextChars = selected[index]?.let { visible.messages[it].content.length } ?: 0
                val visualRegions = row?.let { batch.ocrTokensByRowIndex[it] }.orEmpty().sumOf { token ->
                    if (token.visualRegions.isNotEmpty()) token.visualRegions.size
                    else if (token.symbolBounds != null) 1 else 0
                }
                val reason = when {
                    safeText == null -> AiSafeConversationText.diagnosticRejectionReason(batch, message)
                    !included -> "VISIBLE_CONTEXT_LIMIT"
                    else -> "ACCEPTED"
                }
                log("AI_CONTEXT_ADMISSION", if (included) "ACCEPTED" else "EXCLUDED", "AI_CONTEXT_ADMISSION requestId=$requestId;sourceIndex=$index;row=${row ?: -1};" +
                    "direction=${message.direction};type=${message.type};quality=${message.contentQuality};" +
                    "projection=${projection?.status ?: "NONE"};visualRegions=$visualRegions;accepted=$included;reason=$reason;" +
                    "sourceChars=${message.content?.length ?: 0};contextChars=$contextChars", reason)
            }
            log("AI_CONTEXT_ADMISSION_SUMMARY", "EVALUATED", "AI_CONTEXT_ADMISSION_SUMMARY requestId=$requestId;accepted=${selected.size};" +
                "rejected=${rows.size - selected.size}")
        }
        val roles = context.messages.joinToString(",") { it.role.name }
        val counts = if (visible != null) "history=${context.messages.size - visible.messages.size};current=${visible.messages.size}"
            else "history=UNKNOWN;current=UNKNOWN"
        log("AI_CONTEXT_MERGED", "MERGED", "AI_CONTEXT_MERGED requestId=$requestId;$counts;total=${context.messages.size};roles=$roles;scope=$scope")
    }

    private fun generateOnBackground(
        configuration: AiModelConfiguration,
        context: ConversationContext,
        target: ChatDraftInputTarget,
        requestGeneration: Long,
        requestId: String,
        policy: TaskPolicy,
        contextScope: ModelContextScope,
        emptyRetryAttempt: Int = 0,
        validNoSendRetryAttempt: Boolean = false,
        cycleOrigin: BusinessCycleOrigin? = requestTrace.originFor(requestId, requestGeneration, policy.taskId)
    ) {
        fun log(type: String, level: RunLogLevel, result: String, message: String, reason: String? = null,
                errorType: String? = null) {
            cycleDiagnostic(cycleOrigin, requestId, requestGeneration, policy.taskId, type, level,
                RunLogCategory.TASK, result, message, reason, errorType)
        }
        if (!isCurrentGeneration(requestGeneration) || !isAiReplyActive()) {
            finishInterruptedModel(target, requestGeneration, requestId, "AI_REPLY_STATE_CHANGED_BEFORE_REQUEST")
            return
        }
        val callStartedAt = nowMillis()
        // Each empty-output retry changes the protocol before the final plain-text fallback.
        val modelResponseMode = when {
            emptyRetryAttempt == 1 -> ModelResponseMode.SIMPLE_JSON
            configuration.provider == AiModelServiceProvider.DEEPSEEK &&
                emptyRetryAttempt >= MAX_EMPTY_MODEL_RETRIES -> ModelResponseMode.PLAIN_TEXT
            else -> ModelResponseMode.STRICT_JSON
        }
        val responseMode = modelResponseMode.name
        requestTrace.recordModelLifecycle(
            requestId, requestGeneration, "MODEL_ATTEMPT_STARTED", emptyRetryAttempt,
            responseMode = responseMode
        )
        log("AI_MODEL_CALL_OBSERVED", RunLogLevel.INFO, "ATTEMPT_STARTED",
            "AI 模型调用开始：requestId=$requestId；" +
                "provider=${configuration.provider.name}；" +
                "modelHash=${diagnosticHash(configuration.modelName)}；" +
                "contextMessages=${context.messages.size}；" +
                "emptyRetryAttempt=$emptyRetryAttempt；responseMode=$responseMode"
        )
        val evaluation = try {
            createGatewayForOrigin(configuration, cycleOrigin).decide(
                ModelDecisionRequest(
                    taskId = policy.taskId,
                    requestId = requestId,
                    context = context,
                    constraints = ModelDecisionConstraints(
                        contextScope = contextScope,
                        contactIdentityVerified = !context.currentWindowDraft,
                        cooldownActive = false,
                        personalization = personalizationRepository.load()
                    ),
                    outputContract = policy.modelContract(),
                    responseMode = modelResponseMode,
                    attemptIndex = emptyRetryAttempt
                )
            )
        } catch (error: Throwable) {
            requestTrace.recordModelLifecycle(
                requestId, requestGeneration, "MODEL_ATTEMPT_FINISHED", emptyRetryAttempt,
                reasonCode = "DECIDE_EXCEPTION", responseMode = responseMode,
                outcomeCategory = "MODEL_CALL_FAILED"
            )
            log("AI_MODEL_CALL_EXCEPTION", RunLogLevel.ERROR, "DECIDE_EXCEPTION",
                "AI 模型调用异常：requestId=$requestId；" +
                    "stage=DECIDE；" +
                    "exception=${error.javaClass.simpleName}；" +
                    "elapsedMs=${(nowMillis() - callStartedAt).coerceAtLeast(0L)}",
                reason = "DECIDE_EXCEPTION", errorType = error.javaClass.simpleName
            )
            throw error
        }
        if (!isCurrentGeneration(requestGeneration) ||
            synchronized(lock) { activeRequestId != requestId }) return
        if (!isAiReplyActive()) {
            finishInterruptedModel(target, requestGeneration, requestId, "AI_REPLY_STATE_CHANGED_AFTER_REQUEST")
            return
        }
        fun safeLog(value: String?): String = AiModelDataRedactor.redact(value.orEmpty())
            .replace(Regex("[\\r\\n\\t\\p{Cntrl}]"), " ").take(1_000)
        if (evaluation is AiReplyEvaluation.Execution) {
            val outcomeCategory = when {
                evaluation.status == AiReplyExecutionStatus.MODEL_EMPTY_OUTPUT ||
                    evaluation.callDiagnostics?.safeCode == "EMPTY_MODEL_OUTPUT" ->
                    AiModelOutputCategory.EMPTY_MODEL_OUTPUT
                evaluation.status == AiReplyExecutionStatus.MODEL_OUTPUT_INVALID ->
                    AiModelOutputCategory.MODEL_OUTPUT_INVALID
                evaluation.status == AiReplyExecutionStatus.MODEL_CALL_FAILED ->
                    AiModelOutputCategory.MODEL_CALL_FAILED
                else -> AiModelOutputCategory.LOCAL_PRECHECK_BLOCKED
            }
            val safeCode = evaluation.outputInvalidReason?.name
                ?: evaluation.callDiagnostics?.safeCode ?: evaluation.status.reasonCode
            val contentState = evaluation.outputContentState
                ?: evaluation.callDiagnostics?.responseContentState ?: "UNKNOWN"
            requestTrace.recordModelLifecycle(
                requestId, requestGeneration, "MODEL_ATTEMPT_FINISHED", emptyRetryAttempt,
                reasonCode = outcomeCategory.name, responseMode = responseMode,
                outcomeCategory = outcomeCategory.name
            )
            requestTrace.recordModelEvidence("MODEL_RESULT_CLASSIFIED",
                if (outcomeCategory == AiModelOutputCategory.LOCAL_PRECHECK_BLOCKED) RunLogLevel.INFO else RunLogLevel.WARN,
                policy.taskId, requestId, requestGeneration, outcomeCategory.name,
                "AI 模型结果分类：requestId=$requestId；taskId=${policy.taskId}；" +
                "generation=$requestGeneration；outcomeCategory=${outcomeCategory.name}；" +
                "safeCode=${safeLog(safeCode)}；contentState=${safeLog(contentState)}；" +
                "executionState=${evaluation.status.name}；" +
                "provider=${safeLog(evaluation.provider ?: configuration.provider.name)}；" +
                "modelHash=${diagnosticHash(evaluation.model ?: configuration.modelName)}；" +
                "elapsedMs=${(nowMillis() - callStartedAt).coerceAtLeast(0L)}；draftPresent=false", cycleOrigin = cycleOrigin)
            // A local gate, transport failure or invalid protocol is never a model WAIT.
            log("AI_MODEL_EXECUTION_STATE",
                if (outcomeCategory == AiModelOutputCategory.LOCAL_PRECHECK_BLOCKED) RunLogLevel.INFO
                else if (outcomeCategory == AiModelOutputCategory.MODEL_CALL_FAILED) RunLogLevel.ERROR else RunLogLevel.WARN,
                evaluation.status.name, "AI 程序执行状态：requestId=$requestId；executionState=${evaluation.status.name}；" +
                    "reason=${evaluation.status.reasonCode}；draftPresent=false", reason = evaluation.status.reasonCode
            )
            evaluation.callDiagnostics?.let { diagnostics ->
                log("AI_MODEL_FAILURE_METADATA", RunLogLevel.ERROR, evaluation.status.name, "AI 模型调用失败：requestId=$requestId；" +
                    "provider=${safeLog(configuration.provider.name)}；modelHash=${diagnosticHash(configuration.modelName)}；" +
                    "elapsedMs=${(nowMillis() - callStartedAt).coerceAtLeast(0L)}；${diagnostics.logFields()}",
                    reason = diagnostics.safeCode)
            }
            if (evaluation.status in setOf(
                    AiReplyExecutionStatus.MODEL_CALL_FAILED,
                    AiReplyExecutionStatus.MODEL_EMPTY_OUTPUT,
                    AiReplyExecutionStatus.MODEL_OUTPUT_INVALID
                )) {
                val diagnostics = evaluation.callDiagnostics
                val retryableNoContent = evaluation.status in setOf(
                    AiReplyExecutionStatus.MODEL_EMPTY_OUTPUT,
                    AiReplyExecutionStatus.MODEL_OUTPUT_INVALID
                ) || (evaluation.status == AiReplyExecutionStatus.MODEL_CALL_FAILED &&
                    diagnostics?.safeCode == "EMPTY_MODEL_OUTPUT" && diagnostics.retryable == true)
                if (retryableNoContent && !validNoSendRetryAttempt &&
                    emptyRetryAttempt < MAX_EMPTY_MODEL_RETRIES &&
                    isCurrentGeneration(requestGeneration) && isAiReplyActive()
                ) {
                    val retryDelayMs = if (emptyRetryAttempt == 0) FIRST_EMPTY_MODEL_RETRY_DELAY_MS
                        else SECOND_EMPTY_MODEL_RETRY_DELAY_MS
                    val nextMode = when (emptyRetryAttempt + 1) {
                        1 -> ModelResponseMode.SIMPLE_JSON.name
                        else -> if (configuration.provider == AiModelServiceProvider.DEEPSEEK) {
                            ModelResponseMode.PLAIN_TEXT.name
                        } else {
                            ModelResponseMode.STRICT_JSON.name
                        }
                    }
                    log("AI_MODEL_EMPTY_RECOVERY", RunLogLevel.INFO, "RETRY_PLANNED", "AI 模型空输出有限恢复：requestId=$requestId；" +
                        "attempt=${emptyRetryAttempt + 1}/$MAX_EMPTY_MODEL_RETRIES；" +
                        "reason=${diagnostics?.safeCode ?: evaluation.status.reasonCode}；delayMs=$retryDelayMs；responseMode=$nextMode；不写草稿、不执行发送")
                    val scheduled = runCatching {
                        scheduler.schedule(retryDelayMs) {
                            if (!isCurrentGeneration(requestGeneration) || !isAiReplyActive()) {
                                val retryState = if (!isCurrentGeneration(requestGeneration)) {
                                    "CANCELLED_GENERATION_CHANGED"
                                } else "CANCELLED_RUNTIME_INACTIVE"
                                requestTrace.recordModelLifecycle(
                                    requestId, requestGeneration, "MODEL_RETRY_CANCELLED",
                                    emptyRetryAttempt + 1, retryState, "RETRY_GATE_CHANGED",
                                    responseMode = nextMode
                                )
                                requestTrace.completeModelLifecycle(
                                    requestId, requestGeneration, "CANCELLED", "RETRY_GATE_CHANGED", retryState
                                )
                                finishInterruptedModel(target, requestGeneration, requestId, "AI_REPLY_STATE_CHANGED_BEFORE_REQUEST")
                                return@schedule
                            }
                            // 等待期间用户可能切换了会话或自行输入文字。
                            // 再次发送模型请求前，必须重新验证当前真实输入框。
                            val composerReady = runCatching { inputPort.verifyDraft(target, "") }
                                .getOrNull()?.status == ChatDraftInputStatus.VERIFIED
                            if (!composerReady) {
                                requestTrace.recordModelLifecycle(
                                    requestId, requestGeneration, "MODEL_RETRY_CANCELLED",
                                    emptyRetryAttempt + 1, "CANCELLED_CONTEXT_CHANGED",
                                    "COMPOSER_NOT_VERIFIED", responseMode = nextMode
                                )
                                log("AI_MODEL_EMPTY_RECOVERY_CANCELLED", RunLogLevel.INFO, "CANCELLED_CONTEXT_CHANGED", "AI 模型空输出恢复取消：原会话或空输入框已变化；不重试、不发送")
                                finish("MODEL_EMPTY_RETRY_CONTEXT_CHANGED", requestGeneration)
                                return@schedule
                            }
                            requestTrace.recordModelLifecycle(
                                requestId, requestGeneration, "MODEL_RETRY_EXECUTING",
                                emptyRetryAttempt + 1, "EXECUTING", "COMPOSER_VERIFIED",
                                responseMode = nextMode
                            )
                            val accepted = runCatching {
                                backgroundExecutor.execute {
                                    try {
                                        generateOnBackground(
                                            configuration, context, target, requestGeneration, requestId,
                                            policy, contextScope, emptyRetryAttempt + 1, cycleOrigin = cycleOrigin
                                        )
                                    } catch (_: Throwable) {
                                        finish("DRAFT_GENERATION_FAILED", requestGeneration)
                                    }
                                }
                            }.isSuccess
                            if (!accepted) finish("BACKGROUND_EXECUTOR_REJECTED", requestGeneration)
                        }
                    }.isSuccess
                    if (scheduled) {
                        requestTrace.recordModelLifecycle(
                            requestId, requestGeneration, "MODEL_RETRY_SCHEDULED",
                            emptyRetryAttempt + 1, "SCHEDULED", diagnostics?.safeCode ?: evaluation.status.reasonCode,
                            retryDelayMs, nextMode
                        )
                        return
                    }
                    requestTrace.recordModelLifecycle(
                        requestId, requestGeneration, "MODEL_RETRY_SCHEDULE_FAILED",
                        emptyRetryAttempt + 1, reasonCode = "SCHEDULER_UNAVAILABLE",
                        responseMode = nextMode
                    )
                }
                startLocalConservativeReply(
                    target = target,
                    requestGeneration = requestGeneration,
                    requestId = requestId,
                    trigger = diagnostics?.safeCode ?: "MODEL_CALL_FAILED"
                )
                return
            }
            val finishCode = when (evaluation.status) {
                AiReplyExecutionStatus.MODEL_CALL_FAILED,
                AiReplyExecutionStatus.MODEL_EMPTY_OUTPUT,
                AiReplyExecutionStatus.MODEL_OUTPUT_INVALID ->
                    "MODEL_DECISION_${evaluation.status.reasonCode}"
                else -> "EXECUTION_${evaluation.status.reasonCode}"
            }
            // The conservative fallback is strictly the second-submission outcome.
            // A first-attempt local gate or a retry scheduling failure must not send it.
            if (!validNoSendRetryAttempt && emptyRetryAttempt < MAX_EMPTY_MODEL_RETRIES) {
                log("AI_MODEL_NO_USABLE_DECISION", RunLogLevel.WARN, "NO_USABLE_DECISION", "AI 模型本次未获得可用决策：尚未完成第二次提交；不使用三问号兜底")
                finish(finishCode, requestGeneration)
                return
            }
            startLocalConservativeReply(
                target = target,
                requestGeneration = requestGeneration,
                requestId = requestId,
                trigger = "SECOND_MODEL_SUBMISSION_NO_USABLE_CONTENT"
            )
            return
        }
        val decision = (evaluation as AiReplyEvaluation.Model).decision
        requestTrace.recordModelLifecycle(
            requestId, requestGeneration, "MODEL_ATTEMPT_FINISHED", emptyRetryAttempt,
            reasonCode = "VALID_DECISION", responseMode = responseMode,
            outcomeCategory = "VALID_DECISION"
        )
        val draftPresent = !decision.draft.isNullOrBlank()
        val draftLength = decision.draft?.codePointCount(0, decision.draft.length) ?: 0
        val messageCount = if (draftPresent) ReplyMessageSegments.parse(decision.draft!!).messages.size else 0
        requestTrace.recordModelEvidence("MODEL_RESULT_CLASSIFIED", RunLogLevel.INFO,
            policy.taskId, requestId, requestGeneration, "VALID_DECISION",
            "AI 模型结果分类：requestId=$requestId；taskId=${policy.taskId}；" +
            "generation=$requestGeneration；outcomeCategory=VALID_DECISION；" +
            "safeCode=MODEL_DECISION_${decision.action.name}；contentState=PRESENT；" +
            "action=${decision.action.name}；reasonHash=${diagnosticHash(decision.reason)}；" +
            "provider=${safeLog(decision.provider)}；modelHash=${diagnosticHash(decision.model)}；" +
            "finishReason=${AiModelCallDiagnostics.safeFinishReason(decision.finishReason)}；" +
            "elapsedMs=${(nowMillis() - callStartedAt).coerceAtLeast(0L)}；" +
            "inputTokens=${decision.usage?.inputTokens ?: "UNKNOWN"}；" +
            "outputTokens=${decision.usage?.outputTokens ?: "UNKNOWN"}；" +
            "draftPresent=$draftPresent；draftLength=$draftLength；messageCount=$messageCount；" +
            "reasonDetailPresent=${!decision.reasonDetail.isNullOrBlank()}；" +
            "reasonDetailLength=${decision.reasonDetail?.length ?: 0}", cycleOrigin = cycleOrigin)
        log("AI_MODEL_CALL_OBSERVED", RunLogLevel.INFO, "ATTEMPT_FINISHED",
            "AI 模型调用完成：requestId=$requestId；" +
                "elapsedMs=${(nowMillis() - callStartedAt).coerceAtLeast(0L)}；" +
                "action=${decision.action.name}；" +
                "reasonHash=${diagnosticHash(decision.reason)}；" +
                "draftPresent=${!decision.draft.isNullOrBlank()}"
        )
        requestTrace.recordModelEvidence("MODEL_DECISION_DETAIL", RunLogLevel.DEBUG,
            policy.taskId, requestId, requestGeneration, "VALID_DECISION",
            "AI 模型决策详情：requestId=$requestId；action=${decision.action.name}；" +
            "reasonHash=${diagnosticHash(decision.reason)}；" +
            "reasonDetailPresent=${!decision.reasonDetail.isNullOrBlank()}；" +
            "reasonDetailLength=${decision.reasonDetail?.length ?: 0}；" +
            "provider=${safeLog(decision.provider)}；modelHash=${diagnosticHash(decision.model)}；" +
            "finishReason=${AiModelCallDiagnostics.safeFinishReason(decision.finishReason)}；" +
            "contextMessages=${context.messages.size}；" +
            "inputTokens=${decision.usage?.inputTokens ?: "UNKNOWN"}；" +
            "outputTokens=${decision.usage?.outputTokens ?: "UNKNOWN"}；" +
            "draftPresent=$draftPresent；draftLength=$draftLength；messageCount=$messageCount", cycleOrigin = cycleOrigin)
        if (decision.action != AiReplyAction.REPLY || decision.draft.isNullOrBlank()) {
            val noUsableDraft = decision.draft.isNullOrBlank()
            val noSendReason = "MODEL_BUSINESS_${decision.action.name}"
            log("AI_MODEL_VALID_NO_SEND", RunLogLevel.INFO, decision.action.name,
                "AI 模型有效无发送决策：requestId=$requestId；action=${decision.action.name}；" +
                    "reasonHash=${diagnosticHash(decision.reason)}；" +
                    "reasonDetailPresent=${!decision.reasonDetail.isNullOrBlank()}；" +
                    "reasonDetailLength=${decision.reasonDetail?.length ?: 0}；" +
                    "draftPresent=${!decision.draft.isNullOrBlank()}；attempt=$emptyRetryAttempt"
            )
            if (!validNoSendRetryAttempt && emptyRetryAttempt == 0 &&
                (decision.action in setOf(AiReplyAction.WAIT, AiReplyAction.DO_NOT_REPLY) || noUsableDraft)
            ) {
                if (scheduleValidNoSendRetry(
                    configuration, context, target, requestGeneration, requestId, policy,
                    contextScope, emptyRetryAttempt, decision.action, cycleOrigin
                )) return
                log("AI_MODEL_SECOND_SUBMISSION_UNSCHEDULED", RunLogLevel.WARN, "NOT_SCHEDULED", "AI 有效决策二次提交未排定：requestId=$requestId；action=${decision.action.name}；不使用三问号兜底")
            }
            requestTrace.completeModelLifecycle(
                requestId, requestGeneration, "SUCCEEDED", "MODEL_DECISION_${decision.action.name}"
            )
            if (validNoSendRetryAttempt && noUsableDraft) {
                log("AI_MODEL_SECOND_SUBMISSION_NO_DRAFT", RunLogLevel.INFO, "NO_USABLE_DRAFT", "AI 第二次提交未返回可用草稿：requestId=$requestId；reasonHash=${diagnosticHash(decision.reason)}；触发既有三问号兜底")
                startLocalConservativeReply(
                    target = target,
                    requestGeneration = requestGeneration,
                    requestId = requestId,
                    trigger = "SECOND_MODEL_SUBMISSION_NO_USABLE_CONTENT"
                )
                return
            }
            // A valid WAIT/DO_NOT_REPLY remains a no-send outcome after the one required retry.
            finish(noSendReason, requestGeneration)
            return
        }
        requestTrace.completeModelLifecycle(
            requestId, requestGeneration, "SUCCEEDED", "MODEL_DECISION_${decision.action.name}"
        )
        if (!isCurrentGeneration(requestGeneration) || !isAiReplyActive()) {
            finishInterruptedModel(target, requestGeneration, requestId, "AI_REPLY_STATE_CHANGED_AFTER_REQUEST")
            return
        }
        updateTaskStatus(ReplyTaskStatus.MODEL_COMPLETED, requestGeneration)
        scheduler.schedule(0L) {
            if (!isCurrentGeneration(requestGeneration) || !isAiReplyActive()) {
                finishInterruptedModel(target, requestGeneration, requestId, "AI_REPLY_STATE_CHANGED_BEFORE_INPUT")
                return@schedule
            }
            // 消息边界由模型决定；现有输入节奏仍负责将每条消息按
            // 1～3 个字素簇随机分段写入。第一阶段在完整草稿验证后停止，
            // 不得在该阶段提交发送手势。
            val parsedMessages = ReplyMessageSegments.parse(decision.draft)
            log("AI_MODEL_DRAFT_PARSED", RunLogLevel.INFO, "PARSED",
                "AI 回复解析诊断：requestId=$requestId；" +
                    "lineBreakCount=${parsedMessages.lineBreakCount}；" +
                    "messageCount=${parsedMessages.messages.size}；" +
                    "messageLengths=${parsedMessages.messages.joinToString(",", prefix="[", postfix="]") { it.codePointCount(0, it.length).toString() }}；" +
                    "fallbackToSingleMessage=${parsedMessages.fallbackToSingleMessage}"
            )
            if (!persistMessageSegmentTasks(
                    requestId = requestId,
                    conversationKey = target.conversationIdentityKey,
                    messages = parsedMessages.messages,
                    requestGeneration = requestGeneration
                )
            ) {
                finish("SEGMENT_QUEUE_NOT_DURABLE", requestGeneration)
                return@schedule
            }
            synchronized(lock) {
                if (!isCurrentGeneration(requestGeneration) || activeRequestId != requestId) return@schedule
                activeMessageSegments = parsedMessages.messages.map(String::trim).filter(String::isNotEmpty)
            }
            writeMessageSegment(target, 0, requestGeneration)
        }
    }

    private fun scheduleValidNoSendRetry(
        configuration: AiModelConfiguration,
        context: ConversationContext,
        target: ChatDraftInputTarget,
        requestGeneration: Long,
        requestId: String,
        policy: TaskPolicy,
        contextScope: ModelContextScope,
        currentAttempt: Int,
        action: AiReplyAction,
        cycleOrigin: BusinessCycleOrigin?
    ): Boolean {
        fun log(type: String, level: RunLogLevel, result: String, message: String, reason: String? = null,
                errorType: String? = null) {
            cycleDiagnostic(cycleOrigin, requestId, requestGeneration, policy.taskId, type, level,
                RunLogCategory.TASK, result, message, reason, errorType)
        }
        val retryAttempt = currentAttempt + 1
        val responseMode = if (retryAttempt == 1) ModelResponseMode.SIMPLE_JSON.name
            else ModelResponseMode.STRICT_JSON.name
        val delayMs = FIRST_EMPTY_MODEL_RETRY_DELAY_MS
        val scheduled = runCatching {
            scheduler.schedule(delayMs) {
                if (!isCurrentGeneration(requestGeneration) || !isAiReplyActive()) {
                    finishInterruptedModel(target, requestGeneration, requestId, "AI_REPLY_STATE_CHANGED_BEFORE_REQUEST")
                    return@schedule
                }
                val composerReady = runCatching { inputPort.verifyDraft(target, "") }
                    .getOrNull()?.status == ChatDraftInputStatus.VERIFIED
                if (!composerReady) {
                    log("AI_MODEL_SECOND_SUBMISSION_CANCELLED", RunLogLevel.INFO, "CANCELLED_CONTEXT_CHANGED", "AI 有效无发送决策二次提交取消：原会话或空输入框未通过复核；不发送、不兜底")
                    finish("MODEL_BUSINESS_${action.name}", requestGeneration)
                    return@schedule
                }
                requestTrace.recordModelLifecycle(
                    requestId, requestGeneration, "MODEL_RETRY_EXECUTING", retryAttempt,
                    "EXECUTING", "VALID_NO_SEND_DECISION", responseMode = responseMode
                )
                val accepted = runCatching {
                    backgroundExecutor.execute {
                        try {
                            generateOnBackground(
                                configuration, context, target, requestGeneration, requestId,
                                policy, contextScope, retryAttempt, validNoSendRetryAttempt = true, cycleOrigin = cycleOrigin
                            )
                        } catch (_: Throwable) {
                            finish("DRAFT_GENERATION_FAILED", requestGeneration)
                        }
                    }
                }.isSuccess
                if (!accepted) {
                    log("AI_MODEL_SECOND_SUBMISSION_REJECTED", RunLogLevel.ERROR, "EXECUTOR_REJECTED", "AI 有效无发送决策二次提交失败：后台执行器拒绝；不使用三问号兜底")
                    finish("MODEL_BUSINESS_${action.name}", requestGeneration)
                }
            }
        }.isSuccess
        if (scheduled) {
            requestTrace.recordModelLifecycle(
                requestId, requestGeneration, "MODEL_RETRY_SCHEDULED", retryAttempt,
                "SCHEDULED", "VALID_NO_SEND_DECISION", delayMs, responseMode
            )
            log("AI_MODEL_SECOND_SUBMISSION_SCHEDULED", RunLogLevel.INFO, "SCHEDULED", "AI 有效无发送决策二次提交已排定：requestId=$requestId；action=${action.name}；" +
                "attempt=$retryAttempt；delayMs=$delayMs；responseMode=$responseMode")
        } else {
            requestTrace.recordModelLifecycle(
                requestId, requestGeneration, "MODEL_RETRY_SCHEDULE_FAILED", retryAttempt,
                reasonCode = "SCHEDULER_UNAVAILABLE", responseMode = responseMode
            )
        }
        return scheduled
    }

    /**
     * Existing local fallback policy. This is deliberately not a second model or
     * transport: the project currently has no local model provider. The bounded
     * conservative text is handed to the same verified input/send/confirmation
     * pipeline used by a normal model draft, for both private and greeting tasks.
     */
    private fun startLocalConservativeReply(
        target: ChatDraftInputTarget,
        requestGeneration: Long,
        requestId: String,
        trigger: String
    ) {
        if (!isCurrentGeneration(requestGeneration) || !isAiReplyActive()) {
            finishInterruptedModel(target, requestGeneration, requestId, "LOCAL_CONSERVATIVE_REPLY_CONTEXT_CHANGED")
            return
        }
        val conservativeDraft = "？？？"
        synchronized(lock) {
            if (!isCurrentGeneration(requestGeneration)) return
            activeLocalConservativeFallback = true
        }
        onLog("AI 本地保守策略：trigger=${safeDiagnosticToken(trigger)}；" +
            "draftLength=${conservativeDraft.length}；继续既有输入、发送确认与配额链路")
        val parsedMessages = ReplyMessageSegments.parse(conservativeDraft).messages
        if (parsedMessages.isEmpty()) {
            finish("LOCAL_CONSERVATIVE_REPLY_EMPTY", requestGeneration)
            return
        }
        // A local fallback is a usable draft, not a successful remote model result.
        // Its original request must reach the same durable draft-ready state before any input.
        val ledgerReady = runCatching {
            updateTaskStatus(ReplyTaskStatus.MODEL_COMPLETED, requestGeneration)
        }.getOrDefault(false)
        if (!ledgerReady) {
            onLog("AI 本地保守策略[LEDGER_NOT_READY]：回复任务状态未持久化；禁止写入和发送")
            finish("LOCAL_CONSERVATIVE_REPLY_LEDGER_NOT_READY", requestGeneration)
            return
        }
        if (!persistMessageSegmentTasks(
                requestId = requestId,
                conversationKey = target.conversationIdentityKey,
                messages = parsedMessages,
                requestGeneration = requestGeneration
            )
        ) {
            finish("SEGMENT_QUEUE_NOT_DURABLE", requestGeneration)
            return
        }
        synchronized(lock) {
            if (!isCurrentGeneration(requestGeneration) || activeRequestId != requestId) return
            activeMessageSegments = parsedMessages
        }
        scheduler.schedule(0L) {
            if (!isCurrentGeneration(requestGeneration) ||
                synchronized(lock) { activeRequestId != requestId }) return@schedule
            writeMessageSegment(target, 0, requestGeneration)
        }
    }

    private fun safeDiagnosticToken(value: String): String =
        value.replace(Regex("[^A-Za-z0-9_\\-]"), "_").take(80)

    private fun persistMessageSegmentTasks(
        requestId: String,
        conversationKey: String,
        messages: List<String>,
        requestGeneration: Long
    ): Boolean {
        if (!isCurrentGeneration(requestGeneration) || synchronized(lock) { activeRequestId != requestId }) return false
        val repository = replySegmentTaskRepository ?: return true
        val records = ReplySegmentTaskFactory.create(requestId, conversationKey, messages, nowMillis())
        val durable = runCatching {
            // A previously saved record is never overwritten. Incomplete writes remain evidence,
            // but no composer write or send is permitted until the entire original queue reads back.
            val saved = repository.saveAllIfAbsentAndReadBack(records)?.sortedBy { it.segmentIndex }
                ?: return@runCatching false
            completeSegmentQueue(saved, requestId, conversationKey) &&
                saved.size == records.size && saved.zip(records).all { (actual, expected) ->
                    actual.status == ReplySegmentTaskStatus.CREATED &&
                        actual.segmentContent == expected.segmentContent &&
                        actual.segmentContentHash == expected.segmentContentHash &&
                        actual.sentAt == null && actual.confirmationId == null &&
                        actual.sendAttemptStartedAt == null && actual.sendRequestKey == null
                }
        }.getOrDefault(false)
        if (durable) {
            onLog("AI 消息段任务已建立：requestId=${requestId.take(12)}；conversationKeyHash=${diagnosticHash(conversationKey)}；segmentCount=${records.size}；queueReadback=VERIFIED")
        } else {
            onLog("AI 消息段任务[QUEUE_NOT_DURABLE]：requestId=${requestId.take(12)}；segmentCount=${records.size}；保留账本；禁止输入和发送")
        }
        return durable && isCurrentGeneration(requestGeneration) &&
            synchronized(lock) { activeRequestId == requestId }
    }

    private fun writeMessageSegment(target: ChatDraftInputTarget, segmentIndex: Int, requestGeneration: Long) {
        val message = activeMessageSegments.getOrNull(segmentIndex).orEmpty()
        if (message.isBlank()) { finish("DRAFT_SEGMENT_EMPTY", requestGeneration); return }
        writeMessageChunk(target, segmentIndex, DraftSegments.split(message, chooseRandomInt), 0, "", requestGeneration)
    }

    private fun writeMessageChunk(target: ChatDraftInputTarget, segmentIndex: Int, chunks: List<String>,
                                  chunkIndex: Int, confirmed: String, requestGeneration: Long,
                                  recoveryAttempt: Int = 1) {
        if (!isCurrentGeneration(requestGeneration) || !hasActiveTaskOwner()) return
        if (!isAiReplyActive()) {
            if (retainedDraftLease(target, requestGeneration))
                recoverMessageChunk(target, segmentIndex, chunks, chunkIndex, confirmed, requestGeneration,
                    writeUnconfirmed = true, attempt = recoveryAttempt)
            return
        }
        val expected = confirmed + chunks[chunkIndex]
        val result = runCatching { inputPort.writeDraft(target, confirmed, expected) }
            .getOrElse { ChatDraftInputResult(ChatDraftInputStatus.ACTION_REJECTED) }
        if (!result.succeeded) {
            // First chunk, first message: a rejected FOCUS never performed SET_TEXT
            // and no send path has run. A blank composer re-read is the final proof.
            val safeBeforeAnyWrite = segmentIndex == 0 && chunkIndex == 0 &&
                confirmed.isEmpty() && result.status == ChatDraftInputStatus.ACTION_REJECTED &&
                result.reasonCode == "INPUT_FOCUS_REJECTED" &&
                runCatching { inputPort.verifyDraft(target, "") }.getOrNull()?.status == ChatDraftInputStatus.VERIFIED &&
                synchronized(lock) { pendingSendConfirmation == null && !awaitingUserSend.get() &&
                    activeMessageKey != null && activeRequestId != null } &&
                updateTaskStatus(ReplyTaskStatus.FAILED_RETRYABLE, requestGeneration)
            if (safeBeforeAnyWrite) {
                synchronized(lock) {
                    if (!isCurrentGeneration(requestGeneration)) return
                    val key = activeMessageKey ?: return
                    verifiedEmptyInputRetries[key] = VerifiedEmptyInputRetry(
                        target.windowSessionKey, activeExistingOutgoingKeys.toSet(), activeInputObservationAtMillis
                    )
                    while (verifiedEmptyInputRetries.size > MAX_PROCESSED_KEYS) {
                        verifiedEmptyInputRetries.remove(verifiedEmptyInputRetries.keys.first())
                    }
                    replyAwaitingConfirmedSend = false
                }
                onLog("AI 草稿首次输入恢复：FOCUS_REJECTED；已确认原会话空输入框、未写入且未开始发送；" +
                    "等待新鲜消息观察复核，有限重试，不复用旧节点")
                finish("DRAFT_INPUT_CONFIRMED_EMPTY_RETRYABLE", requestGeneration)
                return
            }
            if (isRecoverableChunkEvidence(result)) {
                recoverMessageChunk(target, segmentIndex, chunks, chunkIndex, confirmed, requestGeneration,
                    writeUnconfirmed = true, attempt = recoveryAttempt)
            } else finish("DRAFT_INPUT_${result.reasonCode}", requestGeneration)
            return
        }
        scheduleChunkDwell(target, segmentIndex, chunks, chunkIndex, confirmed, requestGeneration)
    }

    private fun isRecoverableChunkEvidence(result: ChatDraftInputResult): Boolean =
        result.status in setOf(ChatDraftInputStatus.STALE_CHAT, ChatDraftInputStatus.INPUT_NOT_FOUND,
            ChatDraftInputStatus.INPUT_NOT_EDITABLE, ChatDraftInputStatus.VERIFICATION_FAILED) ||
            (result.status == ChatDraftInputStatus.ACTION_REJECTED && result.reasonCode != "DRAFT_TEXT_INVALID")

    private fun readChunkEvidence(target: ChatDraftInputTarget, text: String): ChatDraftInputResult =
        runCatching { inputPort.verifyDraft(target, text) }
            .getOrElse { ChatDraftInputResult(ChatDraftInputStatus.VERIFICATION_FAILED) }

    private fun scheduleChunkDwell(
        target: ChatDraftInputTarget, segmentIndex: Int, chunks: List<String>,
        chunkIndex: Int, confirmed: String, requestGeneration: Long
    ) {
        val requestId = synchronized(lock) { activeRequestId } ?: return
        scheduler.schedule(chooseRandomInt(MIN_VERIFY_DWELL_DELAY_MS, MAX_VERIFY_DWELL_DELAY_MS).toLong()) {
            if (synchronized(lock) { activeRequestId != requestId }) return@schedule
            verifyMessageChunk(target, segmentIndex, chunks, chunkIndex, confirmed, requestGeneration)
        }
    }

    private fun verifyMessageChunk(
        target: ChatDraftInputTarget, segmentIndex: Int, chunks: List<String>,
        chunkIndex: Int, confirmed: String, requestGeneration: Long
    ) {
        if (!isCurrentGeneration(requestGeneration) || !hasActiveTaskOwner()) return
        if (!isAiReplyActive()) {
            if (retainedDraftLease(target, requestGeneration))
                recoverMessageChunk(target, segmentIndex, chunks, chunkIndex, confirmed, requestGeneration,
                    writeUnconfirmed = false, attempt = 1)
            return
        }
        val expected = confirmed + chunks[chunkIndex]
        val checked = readChunkEvidence(target, expected)
        if (checked.status != ChatDraftInputStatus.VERIFIED) {
            if (isRecoverableChunkEvidence(checked)) {
                recoverMessageChunk(target, segmentIndex, chunks, chunkIndex, confirmed, requestGeneration,
                    writeUnconfirmed = false, attempt = 1)
            } else finish("DRAFT_VERIFY_${checked.reasonCode}", requestGeneration)
            return
        }
        if (chunkIndex + 1 < chunks.size) {
            writeMessageChunk(target, segmentIndex, chunks, chunkIndex + 1, expected, requestGeneration)
            return
        }
        val message = activeMessageSegments.getOrNull(segmentIndex) ?: return
        val finalCheck = readChunkEvidence(target, message)
        if (finalCheck.status != ChatDraftInputStatus.VERIFIED) {
            if (isRecoverableChunkEvidence(finalCheck)) {
                recoverMessageChunk(target, segmentIndex, chunks, chunkIndex, confirmed, requestGeneration,
                    writeUnconfirmed = false, attempt = 1)
            } else finish("DRAFT_VERIFY_${finalCheck.reasonCode}", requestGeneration)
            return
        }
        // The durable draft-applied and pre-send barriers are committed on the existing
        // worker before dispatch. This callback can run on the main scheduler thread.
        sendMessageSegment(target, message, segmentIndex, requestGeneration, verifiedChunks = chunks)
    }

    /** The original request owns one continuation. Re-read the exact composer via the
     * existing port, never replay an old node, skip a chunk, or overwrite conflicting input.
     * Only an unconfirmed write may be retried, after the prior prefix is proven intact. */
    private fun recoverMessageChunk(
        target: ChatDraftInputTarget, segmentIndex: Int, chunks: List<String>,
        chunkIndex: Int, confirmed: String, requestGeneration: Long,
        writeUnconfirmed: Boolean, attempt: Int
    ) {
        val requestId = synchronized(lock) { activeRequestId } ?: return
        val delay = com.freedom.features.recovery.RecoveryScheduler.readOnlyRetryDelayMs(attempt)
        onLog("DRAFT_CHUNK_RECOVERY_WAIT segment=$segmentIndex;chunk=$chunkIndex;attempt=$attempt;delayMs=$delay;writeUnconfirmed=$writeUnconfirmed")
        scheduler.schedule(delay) {
            if (!isCurrentGeneration(requestGeneration) ||
                synchronized(lock) { activeRequestId != requestId || pendingSendConfirmation != null ||
                    pendingSendControl != null }) return@schedule
            if (target.taskLease != null && captureTaskLease() != target.taskLease) return@schedule
            if (!isAiReplyActive()) {
                if (retainedDraftLease(target, requestGeneration))
                    recoverMessageChunk(target, segmentIndex, chunks, chunkIndex, confirmed, requestGeneration,
                        writeUnconfirmed, (attempt + 1).coerceAtMost(com.freedom.features.recovery.RecoveryScheduler.fastRetryCount + 1))
                return@schedule
            }
            val expected = confirmed + chunks[chunkIndex]
            val current = readChunkEvidence(target, expected)
            if (current.status == ChatDraftInputStatus.VERIFIED) {
                // Even an unconfirmed write that actually succeeded earns a full dwell.
                onLog("DRAFT_CHUNK_RECOVERY_RESUMED segment=$segmentIndex;chunk=$chunkIndex;prefixVerified=true;rewrite=false")
                scheduleChunkDwell(target, segmentIndex, chunks, chunkIndex, confirmed, requestGeneration)
                return@schedule
            }
            if (writeUnconfirmed && current.status == ChatDraftInputStatus.TEXT_MISMATCH) {
                val previous = readChunkEvidence(target, confirmed)
                if (previous.status == ChatDraftInputStatus.VERIFIED) {
                    onLog("DRAFT_CHUNK_RECOVERY_RESUMED segment=$segmentIndex;chunk=$chunkIndex;prefixVerified=true;rewrite=true")
                    // A fresh exact-prefix read, not the old failed result, permits this write.
                    writeMessageChunk(target, segmentIndex, chunks, chunkIndex, confirmed, requestGeneration,
                        (attempt + 1).coerceAtMost(com.freedom.features.recovery.RecoveryScheduler.fastRetryCount + 1))
                    return@schedule
                }
                if (!isRecoverableChunkEvidence(previous)) {
                    finish("DRAFT_VERIFY_${previous.reasonCode}", requestGeneration)
                    return@schedule
                }
            } else if (!isRecoverableChunkEvidence(current)) {
                finish("DRAFT_VERIFY_${current.reasonCode}", requestGeneration)
                return@schedule
            }
            recoverMessageChunk(target, segmentIndex, chunks, chunkIndex, confirmed, requestGeneration,
                writeUnconfirmed, (attempt + 1).coerceAtMost(com.freedom.features.recovery.RecoveryScheduler.fastRetryCount + 1))
        }
    }

    /** Both reply lanes refresh the same diff baseline immediately before the durable
     * send attempt. Their source callbacks retain their own task/window admission. */
    private fun refreshPreSendOutgoingBaseline(target: ChatDraftInputTarget, segmentIndex: Int): Boolean {
        val taskId = synchronized(lock) { activeTaskId }
        val originPolicy = taskId?.let { policyRegistry.resolve(it)?.takeIf { policy -> policy.taskId == it }?.replyOriginPolicy }
            ?: return false
        val keys = capturePreSendOutgoingKeys(originPolicy, target) ?: return false
        synchronized(lock) {
            activeExistingOutgoingKeys = if (segmentIndex == 0) keys.toSet()
                else activeExistingOutgoingKeys + keys
        }
        val label = if (originPolicy == ReplyOriginPolicy.BOUND_SOURCE_HASH) "收到招呼" else "私聊"
        onLog("${label}发送前快照[BASELINE_CAPTURED]：己方消息=${keys.size}；发送前重新建立差分基线")
        return true
    }

    private fun sendMessageSegment(target: ChatDraftInputTarget, message: String, segmentIndex: Int,
                                   requestGeneration: Long, verifiedChunks: List<String>? = null) {
        if (!isCurrentGeneration(requestGeneration) || !hasActiveTaskOwner()) return
        if (synchronized(lock) { pendingSendConfirmation != null }) return
        if (!isAiReplyActive()) {
            if (retainedDraftLease(target, requestGeneration)) {
                if (synchronized(lock) { pendingSendControl != null }) schedulePendingSendControlRetry()
                else if (!verifiedChunks.isNullOrEmpty()) {
                    // The just-verified write transaction already owns its random boundaries.
                    // A restored PENDING_SEND is read-only and uses its existing retry path;
                    // neither case may create a second random chunk plan for the same draft.
                    recoverMessageChunk(target, segmentIndex, verifiedChunks, verifiedChunks.lastIndex,
                        verifiedChunks.dropLast(1).joinToString(""), requestGeneration,
                        writeUnconfirmed = false, attempt = 1)
                }
            }
            return
        }
        val capturedOutgoingBaseline = refreshPreSendOutgoingBaseline(target, segmentIndex)
        val owner = synchronized(lock) { activeRequestId to activeMessageKey }
        val requestId = owner.first.orEmpty()
        val requestKey = owner.second.orEmpty()
        if (requestId.isBlank() || requestKey.isBlank()) return
        val callerThread = Thread.currentThread()
        val accepted = runCatching {
            backgroundExecutor.execute {
                val evidence = persistPreSendEvidence(
                    target, segmentIndex, requestGeneration, requestId, requestKey,
                    capturedOutgoingBaseline
                )
                if (!evidence.durable) {
                    val report = {
                        if (isCurrentGeneration(requestGeneration) &&
                            synchronized(lock) { activeRequestId == requestId && activeMessageKey == requestKey }
                        ) {
                            onLog("AI 发送前检查点[NOT_DURABLE]：无法确认证据已持久化；禁止提交发送")
                            finish("SEND_PRECHECKPOINT_NOT_DURABLE", requestGeneration)
                        }
                        Unit
                    }
                    if (Thread.currentThread() === callerThread) report()
                    else runCatching { scheduler.schedule(0L, report) }
                    return@execute
                }
                if (segmentIndex == 0) updateTaskStatus(ReplyTaskStatus.SENDING, requestGeneration)
                val dispatch = {
                    if (!isCurrentGeneration(requestGeneration) ||
                        synchronized(lock) { activeRequestId != requestId || activeMessageKey != requestKey } ||
                        (target.taskLease != null && captureTaskLease() != target.taskLease) ||
                        !isAiReplyActive()
                    ) {
                        restorePreSendCheckpoint(evidence.record, requestKey, requestGeneration)
                        if (isCurrentGeneration(requestGeneration) &&
                            synchronized(lock) { activeRequestId == requestId && activeMessageKey == requestKey }
                        ) retainPreSendDraftControl(target, message, segmentIndex, requestGeneration)
                    } else if (runCatching { inputPort.verifyDraft(target, message) }
                            .getOrNull()?.status != ChatDraftInputStatus.VERIFIED
                    ) {
                        restorePreSendCheckpoint(evidence.record, requestKey, requestGeneration)
                        retainPreSendDraftControl(target, message, segmentIndex, requestGeneration)
                    } else {
                        dispatchMessageSegment(target, message, segmentIndex, requestGeneration,
                            capturedOutgoingBaseline)
                    }
                    Unit
                }
                if (Thread.currentThread() === callerThread) dispatch()
                else {
                    val scheduled = runCatching { scheduler.schedule(0L, dispatch) }.isSuccess
                    if (!scheduled) {
                        restorePreSendCheckpoint(evidence.record, requestKey, requestGeneration)
                        if (isCurrentGeneration(requestGeneration))
                            retainPreSendDraftControl(target, message, segmentIndex, requestGeneration)
                    }
                }
            }
        }.isSuccess
        if (!accepted) {
            onLog("AI 发送前检查点[BACKGROUND_EXECUTOR_REJECTED]：保留原草稿；禁止提交发送")
            finish("SEND_PRECHECKPOINT_NOT_DURABLE", requestGeneration)
        }
    }

    private data class DurablePreSendEvidence(
        val durable: Boolean,
        val record: ReplySegmentTaskRecord?
    )

    /** The file lock, decrypt, transition and readback all stay outside the coordinator lock. */
    private fun persistPreSendEvidence(
        target: ChatDraftInputTarget,
        segmentIndex: Int,
        requestGeneration: Long,
        requestId: String,
        requestKey: String,
        capturedOutgoingBaseline: Boolean
    ): DurablePreSendEvidence {
        if (!isCurrentGeneration(requestGeneration)) return DurablePreSendEvidence(false, null)
        val repository = replySegmentTaskRepository ?: return DurablePreSendEvidence(true, null)
        return runCatching {
            val taskId = "$requestId:segment:$segmentIndex"
            var existing = repository.find(taskId) ?: return@runCatching DurablePreSendEvidence(false, null)
            if (existing.requestId != requestId || existing.segmentIndex != segmentIndex)
                return@runCatching DurablePreSendEvidence(false, null)
            if (existing.status == ReplySegmentTaskStatus.CREATED) {
                val draftApplied = existing.copy(status = ReplySegmentTaskStatus.DRAFT_APPLIED)
                if (!repository.updateAndReadBack(existing, draftApplied))
                    return@runCatching DurablePreSendEvidence(false, null)
                existing = draftApplied
            }
            if (existing.status == ReplySegmentTaskStatus.DRAFT_APPLIED) {
                if (segmentIndex == 0 && !updateTaskStatus(ReplyTaskStatus.DRAFT_APPLIED, requestGeneration))
                    return@runCatching DurablePreSendEvidence(false, null)
                val pending = existing.copy(status = ReplySegmentTaskStatus.PENDING_SEND)
                if (!repository.updateAndReadBack(existing, pending))
                    return@runCatching DurablePreSendEvidence(false, null)
                existing = pending
            }
            if (existing.status != ReplySegmentTaskStatus.PENDING_SEND)
                return@runCatching DurablePreSendEvidence(false, null)
            if (segmentIndex == 0 &&
                !updateTaskStatus(ReplyTaskStatus.PENDING_SEND, requestGeneration)
            ) return@runCatching DurablePreSendEvidence(false, null)
            if (!isCurrentGeneration(requestGeneration))
                return@runCatching DurablePreSendEvidence(false, null)
            val activeKeys = synchronized(lock) {
                if (activeRequestId == requestId && activeMessageKey == requestKey)
                    activeExistingOutgoingKeys else null
            } ?: return@runCatching DurablePreSendEvidence(false, null)
            val evidence = existing.copy(
                status = ReplySegmentTaskStatus.SENDING,
                sendAttemptStartedAt = nowMillis(),
                sendWindowSessionKey = target.windowSessionKey,
                sendChatTitleHash = fingerprint(normalizeTitle(target.expectedChatTitle)),
                preSendOutgoingKeyHashes = durableOutgoingBaselineHashes(activeKeys, capturedOutgoingBaseline),
                sendRequestKey = requestKey
            )
            val durable = repository.updateAndReadBack(existing, evidence)
            DurablePreSendEvidence(durable, evidence.takeIf { durable })
        }.getOrDefault(DurablePreSendEvidence(false, null))
    }

    /** No gesture has run before this rollback, so the exact checkpoint can safely return to PENDING_SEND. */
    private fun restorePreSendCheckpoint(
        evidence: ReplySegmentTaskRecord?, requestKey: String, requestGeneration: Long
    ) {
        if (evidence == null) return
        runCatching {
            val repository = replySegmentTaskRepository ?: return@runCatching
            val pending = evidence.copy(
                status = ReplySegmentTaskStatus.PENDING_SEND,
                sendAttemptStartedAt = null,
                sendWindowSessionKey = null,
                sendChatTitleHash = null,
                preSendOutgoingKeyHashes = emptySet(),
                sendRequestKey = null
            )
            repository.updateAndReadBack(evidence, pending)
        }
        if (isCurrentGeneration(requestGeneration)) updateTaskStatus(ReplyTaskStatus.PENDING_SEND, requestGeneration)
    }

    private fun retainPreSendDraftControl(
        target: ChatDraftInputTarget, message: String, segmentIndex: Int, requestGeneration: Long
    ) {
        synchronized(lock) {
            val key = activeMessageKey ?: return
            val requestId = activeRequestId ?: return
            if (!isCurrentGeneration(requestGeneration)) return
            pendingSendControl = PendingSendControl(key, requestId, segmentIndex, message, target,
                requestGeneration, (pendingSendControl?.observations ?: 0) + 1)
            pending.set(false)
        }
        runCatching { onLog("AI 待发送事务[PAGE_REVALIDATION_REQUIRED]：草稿保留；等待新鲜页面观察，不提交发送") }
        runCatching { onSendConfirmationObservationRequested() }
    }

    private fun dispatchMessageSegment(
        target: ChatDraftInputTarget,
        message: String,
        segmentIndex: Int,
        requestGeneration: Long,
        capturedOutgoingBaseline: Boolean
    ) {
        val sendAttemptId = UUID.randomUUID().toString()
        val attemptStartedAt = nowMillis()
        val completion = sendCompletionObservation(sendAttemptId, requestGeneration)
        val sent = runCatching { sendPort?.sendDraft(target, message, completion) ?: ChatDraftInputResult(ChatDraftInputStatus.SEND_PRECONDITION_FAILED, "SEND_PORT_UNAVAILABLE") }
            .getOrElse { ChatDraftInputResult(ChatDraftInputStatus.SEND_PRECONDITION_FAILED, "SEND_PORT_EXCEPTION") }
        val definitelyUnsubmitted = (sent.status == ChatDraftInputStatus.SEND_CONTROL_NOT_FOUND &&
            sent.reasonCode in setOf("SEND_CONTROL_NOT_READY", "SEND_CONTROL_BOUNDS_INVALID")) ||
            (sent.status == ChatDraftInputStatus.SEND_PRECONDITION_FAILED && sent.reasonCode in setOf(
                "TASK_OWNERSHIP_LOST", "CHAT_IDENTITY_CONFLICT", "CHAT_CONTEXT_CHANGED",
                "INPUT_IDENTITY_CHANGED", "CHAT_WINDOW_NOT_CURRENT", "CHAT_WINDOW_GENERATION_CHANGED",
                "ACTIVE_WINDOW_UNAVAILABLE"
            )) || (sent.status == ChatDraftInputStatus.SEND_GESTURE_REJECTED &&
                sent.reasonCode == "DEFERRED_NOT_READY")
        if (definitelyUnsubmitted) {
            retainKnownUnsubmittedSend(target, message, segmentIndex, requestGeneration,
                sendAttemptId, sent.reasonCode)
            return
        }
        val uncertainDispatch = sent.reasonCode in setOf("SEND_PORT_EXCEPTION", "SEND_PRECONDITION_EXCEPTION") ||
            sent.status == ChatDraftInputStatus.SEND_GESTURE_REJECTED
        if (uncertainDispatch) {
            // No positive dispatch result: retain the pre-attempt baseline and the
            // existing uncertain-send verifier; neither retry nor count is allowed.
            synchronized(lock) {
                pendingSendControl = null
                pendingSendConfirmation = PendingSendConfirmation(
                    sendAttemptId, activeRequestId.orEmpty(), target.conversationIdentityKey,
                    segmentIndex, activeMessageSegments.size, fingerprint(message),
                    attemptStartedAt, attemptStartedAt + SEND_CONFIRMATION_TIMEOUT_MILLIS,
                    requestGeneration, target, message, activeExistingOutgoingKeys,
                    previousOutgoingKeyHashes = durableOutgoingBaselineHashes(activeExistingOutgoingKeys, capturedOutgoingBaseline),
                    dispatchUncertain = true
                )
                sendConfirmationChecks = 0
                readOnlyRecoveredMatch = null
            }
            updateSegmentStatus(requestGeneration, segmentIndex, ReplySegmentTaskStatus.UNKNOWN)
            updateTaskStatus(ReplyTaskStatus.UNKNOWN, requestGeneration)
            pending.set(false)
            synchronized(lock) { pendingSendConfirmation }?.let {
                recordSendTrace("MESSAGE_SEND_UNCERTAIN", it, "UNKNOWN", sent.reasonCode)
            }
            onLog("AI 发送结果核验[DISPATCH_UNCERTAIN]：保留原发送证据；禁止重发；仅核验新鲜消息")
            onSendConfirmationObservationRequested()
            return
        }
        if (sent.status != ChatDraftInputStatus.SEND_SUBMITTED) {
            recordSendTrace(
                "MESSAGE_SEND_REJECTED", synchronized(lock) { activeRequestId }.orEmpty(),
                requestGeneration, segmentIndex, activeMessageSegments.size,
                sendStatus = "NOT_SUBMITTED", reasonCode = sent.status.name
            )
            updateSegmentStatus(requestGeneration, segmentIndex, ReplySegmentTaskStatus.FAILED_RETRYABLE)
            updateTaskStatus(ReplyTaskStatus.FAILED_RETRYABLE, requestGeneration)
            finish("DRAFT_SEND_${sent.reasonCode}", requestGeneration)
            return
        }
        synchronized(lock) { pendingSendControl = null }
        val submittedAt = nowMillis()
        synchronized(lock) {
            pendingSendConfirmation = PendingSendConfirmation(sendAttemptId, activeRequestId.orEmpty(), target.conversationIdentityKey, segmentIndex, activeMessageSegments.size, fingerprint(message), submittedAt, submittedAt + SEND_CONFIRMATION_TIMEOUT_MILLIS, requestGeneration, target, message, activeExistingOutgoingKeys,
                awaitsTerminalGestureResult = sent.awaitsTerminalGestureResult)
            sendConfirmationChecks = 0
        }
        // The durable SENDING checkpoint remains non-replayable until actual terminal evidence.
        // A legacy non-callback port still follows its existing uncertain-send verification path.
        if (!sent.awaitsTerminalGestureResult) {
            updateSegmentStatus(requestGeneration, segmentIndex, ReplySegmentTaskStatus.SENT_UNCONFIRMED)
            if (segmentIndex == 0) updateTaskStatus(ReplyTaskStatus.SENT_UNCONFIRMED, requestGeneration)
        }
        pending.set(false)
        synchronized(lock) { pendingSendConfirmation }?.let {
            if (it.awaitsTerminalGestureResult)
                recordSendTrace("MESSAGE_SEND_QUEUED", it, "SENDING", "AWAITING_GESTURE_TERMINAL")
            else recordSendTrace("MESSAGE_SEND_SUBMITTED", it, "SENT_UNCONFIRMED")
        }
    }

    /** Both synchronous refusal and exact asynchronous NOT_DISPATCHED retain the same draft. */
    private fun retainKnownUnsubmittedSend(
        target: ChatDraftInputTarget, message: String, segmentIndex: Int,
        requestGeneration: Long, sendAttemptId: String, reasonCode: String,
        expectedConfirmation: PendingSendConfirmation? = null
    ) {
        val control = synchronized(lock) {
            val key = activeMessageKey ?: return
            val requestId = activeRequestId ?: return
            if (!isCurrentGeneration(requestGeneration) ||
                (target.taskLease != null && target.taskLease != captureTaskLease()) ||
                pendingSendConfirmation != expectedConfirmation ||
                (expectedConfirmation != null && expectedConfirmation.requestId != requestId)
            ) return
            val old = pendingSendControl?.takeIf {
                it.requestId == requestId && it.segmentIndex == segmentIndex
            }
            PendingSendControl(key, requestId, segmentIndex, message, target,
                requestGeneration, (old?.observations ?: 0) + 1).also {
                pendingSendConfirmation = null
                pendingSendControl = it
                readOnlyRecoveredMatch = null
                sendConfirmationChecks = 0
                pending.set(true)
            }
        }
        val durable = persistKnownUnsubmittedSend(control)
        recordSendTrace("MESSAGE_SEND_DEFERRED", control.requestId, requestGeneration,
            segmentIndex, activeMessageSegments.size, sendAttemptId = sendAttemptId,
            sendStatus = "NOT_SUBMITTED", reasonCode = reasonCode)
        onLog("AI 待发送事务[NOT_DISPATCHED]：segmentIndex=$segmentIndex；reason=$reasonCode；" +
            "checkpointVerified=$durable；保留原草稿；等待新鲜页面与发送按钮")
        schedulePendingSendControlRetry()
    }

    /** No broad rollback from SENT_UNCONFIRMED or UNKNOWN. Only the original SENDING
     * checkpoint with positive non-dispatch proof may become PENDING_SEND. A partial
     * journal failure leaves the retry blocked until both required records read back. */
    private fun persistKnownUnsubmittedSend(control: PendingSendControl): Boolean {
        val current = synchronized(lock) {
            isCurrentGeneration(control.requestGeneration) && pendingSendControl == control &&
                activeRequestId == control.requestId && activeMessageKey == control.messageKey
        }
        if (!current) return false
        return runCatching {
            if (control.segmentIndex == 0) replyTaskRepository?.let { repo ->
                val owner = repo.find(control.messageKey) ?: return@runCatching false
                if (owner.requestId != control.requestId ||
                    owner.conversationKey != control.target.conversationIdentityKey ||
                    owner.status !in setOf(ReplyTaskStatus.SENDING, ReplyTaskStatus.PENDING_SEND)
                ) return@runCatching false
                if (owner.status != ReplyTaskStatus.PENDING_SEND) {
                    if (!repo.updateStatusAndReadBack(owner, ReplyTaskStatus.PENDING_SEND, nowMillis()))
                        return@runCatching false
                }
            }
            replySegmentTaskRepository?.let { repo ->
                val id = "${control.requestId}:segment:${control.segmentIndex}"
                val record = repo.find(id) ?: return@runCatching false
                if (record.requestId != control.requestId || record.segmentIndex != control.segmentIndex ||
                    record.conversationKey != control.target.conversationIdentityKey ||
                    record.segmentContentHash != fingerprint(control.message) ||
                    record.confirmationId != null || record.status !in setOf(
                        ReplySegmentTaskStatus.SENDING, ReplySegmentTaskStatus.PENDING_SEND)
                ) return@runCatching false
                val saved = record.copy(status = ReplySegmentTaskStatus.PENDING_SEND)
                if (record != saved && !repo.updateAndReadBack(record, saved)) return@runCatching false
            }
            true
        }.getOrDefault(false)
    }

    /**
     * The adapter may call back before sendDraft returns. Queue the notification on
     * the existing runtime scheduler, where SEND_SUBMITTED has installed its pending
     * record. A duplicate/old completion cannot settle a different send attempt.
     * Terminal facts are not message receipts or UI permission.
     */
    private fun sendCompletionObservation(sendAttemptId: String, requestGeneration: Long): (GestureExecutionResult) -> Unit {
        val delivered = AtomicBoolean(false)
        return { result ->
            if (delivered.compareAndSet(false, true)) {
                runCatching {
                    scheduler.schedule(0L) {
                        if (!isCurrentGeneration(requestGeneration)) return@schedule
                        val current = synchronized(lock) {
                            pendingSendConfirmation?.takeIf {
                                it.sendAttemptId == sendAttemptId && it.requestGeneration == requestGeneration &&
                                    activeRequestId == it.requestId &&
                                    (it.target.taskLease == null || it.target.taskLease == captureTaskLease())
                            }
                        } ?: return@schedule
                        if (current.awaitsTerminalGestureResult &&
                            result.dispatchFact == ActionDispatchFact.NOT_DISPATCHED) {
                            retainKnownUnsubmittedSend(current.target, current.draft, current.segmentIndex,
                                requestGeneration, sendAttemptId, "GESTURE_NOT_DISPATCHED", current)
                            return@schedule
                        }
                        if (current.awaitsTerminalGestureResult) {
                            val settled = synchronized(lock) {
                                if (pendingSendConfirmation != current || !isCurrentGeneration(requestGeneration))
                                    return@synchronized null
                                val uncertain = result.dispatchFact != ActionDispatchFact.COMPLETED
                                val settledAt = nowMillis()
                                val updated = current.copy(
                                    awaitsTerminalGestureResult = false,
                                    dispatchUncertain = uncertain,
                                    submittedAt = settledAt,
                                    confirmationDeadline = settledAt + SEND_CONFIRMATION_TIMEOUT_MILLIS
                                )
                                pendingSendConfirmation = updated
                                sendConfirmationChecks = 0
                                updated
                            } ?: return@schedule
                            persistGestureOutcomeStatus(settled)
                            if (settled.dispatchUncertain)
                                recordSendTrace("MESSAGE_SEND_UNCERTAIN", settled, "UNKNOWN", "GESTURE_DISPATCH_UNKNOWN")
                            else recordSendTrace("MESSAGE_SEND_SUBMITTED", settled, "SENT_UNCONFIRMED", result.dispatchFact.name)
                        }
                        val tag = if (result.status == com.freedom.core.accessibility.gesture.GestureExecutionStatus.COMPLETED)
                            "GESTURE_COMPLETED_RECHECK" else "GESTURE_TERMINAL_RECHECK"
                        onLog("AI 发送确认[$tag]：sendAttemptId=${sendAttemptId.take(12)}；fact=${result.dispatchFact}；主动请求新鲜只读观察；不标记发送成功")
                        onSendConfirmationObservationRequested()
                    }
                }.onFailure {
                    onLog("AI 发送确认[COMPLETION_OBSERVATION_UNAVAILABLE]：保留待确认发送；不重发")
                }
            }
        }
    }

    /** Best-effort status refinement stays off the scheduler thread; durable SENDING is
     * already the conservative non-replayable checkpoint if this queue cannot accept it. */
    private fun persistGestureOutcomeStatus(pending: PendingSendConfirmation) {
        val status = if (pending.dispatchUncertain) ReplySegmentTaskStatus.UNKNOWN
            else ReplySegmentTaskStatus.SENT_UNCONFIRMED
        val accepted = runCatching {
            backgroundExecutor.execute {
                if (!isCurrentGeneration(pending.requestGeneration) || synchronized(lock) {
                        activeRequestId != pending.requestId ||
                            pendingSendConfirmation?.sendAttemptId != pending.sendAttemptId
                    }
                ) return@execute
                updateSegmentStatus(pending.requestGeneration, pending.segmentIndex, status)
                val taskStatusPersisted = pending.segmentIndex != 0 || runCatching {
                    updateTaskStatus(
                        if (pending.dispatchUncertain) ReplyTaskStatus.UNKNOWN
                        else ReplyTaskStatus.SENT_UNCONFIRMED,
                        pending.requestGeneration
                    )
                }.getOrDefault(false)
                if (!taskStatusPersisted) runCatching {
                    onLog("AI 发送终态检查点[NOT_VERIFIED]：保留持久 SENDING 记录；只读核验、不重发")
                }
            }
        }.isSuccess
        if (!accepted) runCatching {
            onLog("AI 发送终态检查点[DEFERRED]：保留持久 SENDING 记录；继续只读核验，不重发")
        }
    }

    private fun schedulePendingSendControlRetry() {
        val scheduled = synchronized(lock) {
            if (sendControlRetryScheduled || pendingSendControl == null) null
            else {
                sendControlRetryScheduled = true
                pendingSendControl!! to ++sendControlRetryTicket
            }
        } ?: return
        val (current, ticket) = scheduled
        // 仅限制检查频率，不设置终止性重试次数上限；界面就绪可能延迟。
        val delayMs = when {
            current.observations <= 2 -> 1_000L
            current.observations <= 4 -> 2_000L
            current.observations <= 8 -> 5_000L
            else -> 30_000L
        }
        val accepted = runCatching {
            scheduler.schedule(delayMs) {
                val pendingControl = synchronized(lock) {
                    if (ticket != sendControlRetryTicket) null
                    else {
                        sendControlRetryScheduled = false
                        pendingSendControl
                    }
                } ?: return@schedule
                if (!isCurrentGeneration(pendingControl.requestGeneration)) return@schedule
                if (synchronized(lock) {
                        pendingSendConfirmation != null || activeRequestId != pendingControl.requestId
                    }
                ) return@schedule
                if (pendingControl.target.taskLease != null && captureTaskLease() != pendingControl.target.taskLease)
                    return@schedule
                if (!persistKnownUnsubmittedSend(pendingControl)) {
                    synchronized(lock) {
                        if (pendingSendControl == pendingControl)
                            pendingSendControl = pendingControl.copy(observations = pendingControl.observations + 1)
                    }
                    onLog("AI 待发送事务[NOT_DISPATCHED_CHECKPOINT_PENDING]：账本未复核；不执行发送")
                    schedulePendingSendControlRetry()
                    return@schedule
                }
                if (!isAiReplyActive()) {
                    if (retainedDraftLease(pendingControl.target, pendingControl.requestGeneration)) {
                        synchronized(lock) {
                            if (pendingSendControl == pendingControl)
                                pendingSendControl = pendingControl.copy(observations = pendingControl.observations + 1)
                        }
                        schedulePendingSendControlRetry()
                    }
                    return@schedule
                }
                val verified = runCatching { inputPort.verifyDraft(pendingControl.target, pendingControl.message) }
                    .getOrNull()?.status == ChatDraftInputStatus.VERIFIED
                if (!verified) {
                    synchronized(lock) {
                        if (pendingSendControl?.requestId == pendingControl.requestId) {
                            pendingSendControl = pendingControl.copy(observations = pendingControl.observations + 1)
                        }
                    }
                    onLog("AI 待发送事务[COMPOSER_NOT_READY]：草稿或窗口尚未再次确认；保留当前段，不覆盖、不发送")
                    schedulePendingSendControlRetry()
                    return@schedule
                }
                sendMessageSegment(
                    pendingControl.target, pendingControl.message, pendingControl.segmentIndex,
                    pendingControl.requestGeneration
                )
            }
        }.isSuccess
        if (!accepted) {
            synchronized(lock) {
                if (ticket == sendControlRetryTicket) sendControlRetryScheduled = false
            }
            onLog("AI 待发送事务[SCHEDULER_UNAVAILABLE]：保留 PENDING_SEND，等待下一次聊天观察")
        }
    }

    private fun updateSegmentStatus(requestGeneration: Long, segmentIndex: Int, status: ReplySegmentTaskStatus, sentAt: Long? = null, confirmationId: String? = null) {
        if (!isCurrentGeneration(requestGeneration)) return
        val owner = synchronized(lock) { activeRequestId to replySegmentTaskRepository }
        val requestId = owner.first ?: return
        val repo = owner.second ?: return
        val record = runCatching { repo.find("$requestId:segment:$segmentIndex") }.getOrNull() ?: return
        if (record.requestId != requestId || record.segmentIndex != segmentIndex || !isCurrentGeneration(requestGeneration)) return
        if (record.status != status) {
            val updated = record.copy(status = status, sentAt = sentAt ?: record.sentAt,
                confirmationId = confirmationId ?: record.confirmationId)
            if (!runCatching { repo.updateAndReadBack(record, updated) }.getOrDefault(false)) {
                onLog("AI 消息段状态持久化[NOT_VERIFIED]：requestId=${requestId.take(12)}；segmentIndex=$segmentIndex；status=${status.name}")
            }
        }
    }

    private fun isCurrentGeneration(requestGeneration: Long): Boolean =
        generation.get() == requestGeneration

    private fun retainedDraftLease(target: ChatDraftInputTarget, requestGeneration: Long): Boolean =
        isCurrentGeneration(requestGeneration) && target.taskLease != null &&
            captureTaskLease() == target.taskLease && hasActiveTaskOwner()

    private fun finishInterruptedModel(
        target: ChatDraftInputTarget, requestGeneration: Long, requestId: String, reason: String
    ) {
        if (!isCurrentGeneration(requestGeneration) ||
            synchronized(lock) { activeRequestId != requestId }) return
        finish(if (retainedDraftLease(target, requestGeneration)) "MODEL_PAGE_REVALIDATION_REQUIRED"
            else reason, requestGeneration)
    }

    private fun hasActiveTaskOwner(): Boolean = synchronized(lock) {
        activeMessageKey != null && activeRequestId != null
    }

    /**
     * Rehydrate only an uncertain, already-attempted send. Never recreate input chunks
     * or invoke the send port during recovery. Legacy records without a pre-send
     * baseline remain unresolved rather than accepting a same-text historical bubble.
     */
    /**
     * A manually observed detail has already matched its platform-ID visit ledger.
     * Refuse title-indexed obligations outside that visit, or an old unsent draft
     * that the existing exact composer/dedupe restore path cannot safely own.
     * This is read-only and never creates a receipt or a new send.
     */
    fun observedPrivateJournalAdmitted(
        batch: ChatMessageBatch, snapshot: ChatPageSnapshot, openedAtMillis: Long,
        visitRequestKey: String?
    ): Boolean {
        val conversation = snapshot.conversationIdentityKey() ?: return false
        if (openedAtMillis <= 0L || batch.windowSessionKey.isNullOrBlank()) return false
        val repository = replySegmentTaskRepository ?: return false
        val groups = runCatching { repository.findByConversation(conversation).groupBy { it.requestId }.values }
            .getOrNull() ?: return false
        val latest = VisibleDraftContext.replyTarget(batch)
        val ownerSnapshot = HashMap<String, ReplyTaskRecord?>()
        fun owner(requestKey: String): ReplyTaskRecord? {
            if (!ownerSnapshot.containsKey(requestKey))
                ownerSnapshot[requestKey] = replyTaskRepository?.find(requestKey)
            return ownerSnapshot[requestKey]
        }
        val linkedOwner = visitRequestKey?.let(::owner)
        for (group in groups) {
            val started = group.any { it.status.hasStartedSend }
            val unsent = group.any { it.status in setOf(
                ReplySegmentTaskStatus.CREATED, ReplySegmentTaskStatus.DRAFT_APPLIED,
                ReplySegmentTaskStatus.PENDING_SEND
            ) }
            if (!started && !unsent) continue
            val fullyConfirmed = group.sortedBy { it.segmentIndex }.let { records ->
                val last = records.last()
                records.size == last.segmentCount && records.indices.all { index ->
                    records[index].segmentIndex == index && records[index].segmentCount == records.size &&
                        hasConfirmedSendReceipt(records[index])
                } && last.sendRequestKey?.let { key ->
                    owner(key)?.let { it.requestId == last.requestId &&
                        it.conversationKey == conversation && it.status == ReplyTaskStatus.SENT }
                } == true
            }
            val old = group.any { it.createdAt < openedAtMillis }
            if (fullyConfirmed && group.all { it.createdAt < openedAtMillis }) {
                // A previously confirmed identical incoming revision must not be sent
                // again just because this visit has a different window generation.
                val previous = group.last().sendRequestKey?.let(::owner)
                if (latest != null && previous != null &&
                    previous.logicalMessageId == latest.stableLogicalMessageId &&
                    previous.contentRevision == latest.effectiveContentRevision) return false
                continue
            }
            // No title-only association, including a complete receipt from a different
            // visit created after this visit opened. Old unlinked obligations stay held.
            if (old || visitRequestKey.isNullOrBlank() || linkedOwner == null ||
                linkedOwner.requestId != group.first().requestId || linkedOwner.conversationKey != conversation ||
                linkedOwner.requestKey != visitRequestKey ||
                !historicalOwnerMatches(linkedOwner, AiDecisionTaskIds.PRIVATE_MESSAGES, visitRequestKey, null) ||
                group.any { it.sendRequestKey != null && it.sendRequestKey != visitRequestKey } ||
                group.any { it.status.hasStartedSend && it.sendRequestKey != visitRequestKey }
            ) return false
            if (fullyConfirmed) continue
            if (!started && unsent) {
                val live = synchronized(lock) { activeRequestId == group.first().requestId &&
                    activeMessageKey == visitRequestKey && (pending.get() || pendingSendControl != null) }
                if (!live) {
                    val pending = group.singleOrNull { it.status == ReplySegmentTaskStatus.PENDING_SEND }
                    if (pending == null || latest == null ||
                        linkedOwner.logicalMessageId != latest.stableLogicalMessageId ||
                        linkedOwner.contentRevision != latest.effectiveContentRevision ||
                        linkedOwner.status != ReplyTaskStatus.PENDING_SEND) return false
                }
            }
        }
        return true
    }

    private fun greetingSourceHash(source: GreetingReplySource?): String? =
        source?.takeIf { it.rowKeyHash.isNotBlank() && it.platformContactId.isNotBlank() }?.let {
            ReplySourceEvidence.greetingHash(it.rowKeyHash, it.platformContactId)
        }

    /** The journal owner is not inferred from the current page route. Legacy private rows
     * require the independently verified original visit request link; legacy greeting rows
     * have no source proof and cannot be promoted to a greeting transaction. */
    private fun historicalOwnerMatches(
        owner: ReplyTaskRecord?, taskId: String?, linkedRequestKey: String?, greetingSource: GreetingReplySource?
    ): Boolean {
        if (owner == null) return false
        val originPolicy = taskId?.let { id ->
            policyRegistry.resolve(id)?.takeIf { it.taskId == id }?.replyOriginPolicy
        } ?: return false
        return when (originPolicy) {
            ReplyOriginPolicy.ORIGINAL_VISIT_LINK ->
                owner.greetingSourceHash.isBlank() &&
                    (owner.originTaskId == taskId ||
                        (owner.originTaskId.isBlank() && linkedRequestKey == owner.requestKey)) &&
                    (linkedRequestKey == null || linkedRequestKey == owner.requestKey)
            ReplyOriginPolicy.BOUND_SOURCE_HASH ->
                owner.originTaskId == taskId && owner.greetingSourceHash.isNotBlank() &&
                    owner.greetingSourceHash == greetingSourceHash(greetingSource) &&
                    (linkedRequestKey == null || linkedRequestKey == owner.requestKey)
        }
    }

    private fun holdHistoricalRead(scope: HistoricalReadScope, observationGeneration: Long): Boolean =
        synchronized(lock) {
            if (!isCurrentGeneration(observationGeneration)) return@synchronized false
            val previous = historicalReadScope
            if (previous != null && (previous.conversationKey != scope.conversationKey ||
                    previous.observationTaskId != scope.observationTaskId)) return@synchronized false
            // Never replace a live model/input/control/confirmation transaction with a read intent.
            if (!pending.get() && !awaitingUserSend.get() && pendingSendControl == null &&
                pendingSendConfirmation == null && pendingNextMessageSegment == null
            ) historicalReadScope = scope.copy(knownObligation = scope.knownObligation ||
                previous?.knownObligation == true)
            replyAwaitingConfirmedSend = true
            true
        }

    /**
     * History observations use the same AiSend producer and existing incident/export
     * pipeline. The live read route is not proof of the original business owner.
     * A window is recorded only when the current snapshot and batch agree.
     */
    private fun recordHistoricalSendObservation(
        eventType: String, reason: String, status: String,
        batch: ChatMessageBatch, snapshot: ChatPageSnapshot,
        observationGeneration: Long, record: ReplySegmentTaskRecord?,
        linkedOwner: ReplyTaskRecord? = null, originalRequestKey: String? = null,
        finalReceipt: String? = null, sendAttemptId: String? = null,
        greetingSource: GreetingReplySource? = null
    ) {
        runCatching {
            if (!isCurrentGeneration(observationGeneration)) return@runCatching
            val route = captureTaskLease()?.taskId?.takeIf {
                it == AiDecisionTaskIds.PRIVATE_MESSAGES || it == AiDecisionTaskIds.RECEIVED_GREETINGS
            }
            val conversation = snapshot.conversationIdentityKey()
            val node = snapshot.inputFieldTarget
            val window = node?.window?.takeIf {
                snapshot.pageKind == ChatPageKind.CHAT_DETAIL_CANDIDATE &&
                    snapshot.windowIdentityKey() != null &&
                    snapshot.packageName == it.packageName &&
                    snapshot.activityClass == it.activityClass &&
                    snapshot.messageListTarget?.window == it &&
                    conversation != null && batch.status != MessageReadStatus.WINDOW_STALE &&
                    batch.windowSessionKey ==
                        "${it.packageName}|${it.windowId}|${it.generation}|conversation=$conversation"
            }
            val verifiedTask = route?.takeIf {
                linkedOwner != null && linkedOwner.requestId == record?.requestId &&
                    linkedOwner.conversationKey == conversation &&
                    (it == AiDecisionTaskIds.RECEIVED_GREETINGS || originalRequestKey != null) &&
                    historicalOwnerMatches(linkedOwner, it, originalRequestKey, greetingSource)
            }
            requestTrace.recordSendTrace(
                eventType, record?.requestId ?: "UNKNOWN", observationGeneration,
                record?.segmentIndex, record?.segmentCount, sendAttemptId = sendAttemptId,
                sendConfirmationId = finalReceipt, sendStatus = status, reasonCode = reason,
                recoveredFromLedger = true, verifiedRecoveryTaskId = verifiedTask,
                observedWindow = window, readRouteTaskId = route ?: "UNKNOWN"
            )
        }
    }

    private fun restoreUncertainSendConfirmation(
        batch: ChatMessageBatch, snapshot: ChatPageSnapshot,
        recoveredPrivateOpenedAtMillis: Long? = null,
        recoveredPrivateRequestKey: String? = null,
        greetingSource: GreetingReplySource? = null
    ): SendConfirmationResult {
        val observationGeneration = generation.get()
        val previousScope = synchronized(lock) { historicalReadScope }
        val conversationKey = snapshot.conversationIdentityKey()
            ?: return if (previousScope != null) SendConfirmationResult.UNKNOWN else SendConfirmationResult.NOT_PENDING
        val scope = HistoricalReadScope(conversationKey, captureTaskLease()?.taskId, knownObligation = false)
        if (previousScope != null && (previousScope.conversationKey != scope.conversationKey ||
                previousScope.observationTaskId != scope.observationTaskId)) {
            onLog("AI 历史事务读取[ORIGINAL_SCOPE_WAIT]：原会话或读取业务未复核；不读取其他事务、不重发")
            return SendConfirmationResult.UNKNOWN
        }
        val repository = replySegmentTaskRepository ?: return if (previousScope != null)
            SendConfirmationResult.UNKNOWN else SendConfirmationResult.NOT_PENDING
        val all = runCatching { repository.findByConversation(conversationKey) }.getOrNull()
        if (all == null) {
            if (holdHistoricalRead(scope, observationGeneration)) {
                onLog("AI 历史事务读取[LEDGER_UNAVAILABLE]：账本不可用并非无任务；等待只读复核")
                recordHistoricalSendObservation("MESSAGE_SEND_HISTORY_HELD", "LEDGER_UNAVAILABLE", "UNKNOWN",
                    batch, snapshot, observationGeneration, null)
            }
            return SendConfirmationResult.UNKNOWN
        }
        if (!isCurrentGeneration(observationGeneration)) return SendConfirmationResult.UNKNOWN
        val ownerSnapshot = HashMap<String, ReplyTaskRecord?>()
        fun ownerFor(requestKey: String): ReplyTaskRecord? {
            if (!ownerSnapshot.containsKey(requestKey))
                ownerSnapshot[requestKey] = replyTaskRepository?.find(requestKey)
            return ownerSnapshot[requestKey]
        }
        val uncertain = all.filter { it.status.requiresReadOnlySendVerification }
        if (uncertain.isEmpty()) {
            val greetingRoute = scope.observationTaskId == AiDecisionTaskIds.RECEIVED_GREETINGS
            if (recoveredPrivateOpenedAtMillis != null || greetingRoute) {
                val originalGroups = all.filter {
                    greetingRoute || (recoveredPrivateOpenedAtMillis != null && it.createdAt >= recoveredPrivateOpenedAtMillis)
                }.groupBy { it.requestId }.values
                val startedGroups = originalGroups.filter { group ->
                    if (group.none { it.status == ReplySegmentTaskStatus.SENT }) false
                    else if (!greetingRoute) true
                    else {
                        val sorted = group.sortedBy { it.segmentIndex }
                        val last = sorted.last()
                        val key = sorted.firstNotNullOfOrNull { it.sendRequestKey }
                        val owner = key?.let(::ownerFor)
                        historicalOwnerMatches(owner, scope.observationTaskId, key, greetingSource) ||
                            owner == null || owner.status != ReplyTaskStatus.SENT ||
                            last.confirmationId.isNullOrBlank() ||
                            !verifiedGroupReceipts(sorted, owner.requestId, conversationKey,
                                last.segmentCount, owner.requestKey, last.confirmationId)
                    }
                }
                if (startedGroups.isNotEmpty()) {
                    if (!holdHistoricalRead(scope.copy(knownObligation = true), observationGeneration))
                        return SendConfirmationResult.UNKNOWN
                    val group = startedGroups.singleOrNull()?.sortedBy { it.segmentIndex }
                    val last = group?.lastOrNull()
                    val receipt = last?.confirmationId
                    val originalRequestKey = if (greetingRoute) group?.firstNotNullOfOrNull { it.sendRequestKey }
                        else recoveredPrivateRequestKey
                    val owner = last?.sendRequestKey?.let(::ownerFor)
                    if (group != null && last != null && owner != null && !receipt.isNullOrBlank() &&
                        owner.requestId == last.requestId && owner.conversationKey == conversationKey &&
                        historicalOwnerMatches(owner, scope.observationTaskId, originalRequestKey, greetingSource) &&
                        verifiedGroupReceipts(group, owner.requestId, conversationKey, last.segmentCount,
                            owner.requestKey, receipt)
                    ) {
                        // A complete, already settled legacy visit keeps its existing read-only
                        // receipt handoff. A NEW settlement requires the exact original request
                        // link and a fresh, independently verified private visit.
                        val settled = if (owner.status == ReplyTaskStatus.SENT) true else
                            recoverGroupSettlement(batch, snapshot, group, owner,
                                originalRequestKey, observationGeneration, greetingSource)
                        if (settled) {
                            synchronized(lock) {
                                if (!isCurrentGeneration(observationGeneration)) return SendConfirmationResult.UNKNOWN
                                lastConfirmedSendId = receipt
                                historicalReadScope = null
                                replyAwaitingConfirmedSend = false
                            }
                            recordHistoricalSendObservation("MESSAGE_SEND_COMPLETED", "HISTORICAL_ALL_SEGMENTS_CONFIRMED",
                                "CONFIRMED", batch, snapshot, observationGeneration, last, owner,
                                originalRequestKey, receipt, greetingSource = greetingSource)
                            onLog("AI 历史整组结算[RECEIPT_READY]：requestId=${owner.requestId.take(12)}；" +
                                "segmentCount=${group.size}；复用原最终收据，不输入、不发送")
                            return SendConfirmationResult.CONFIRMED
                        }
                        recordHistoricalSendObservation("MESSAGE_SEND_HISTORY_HELD", "GROUP_SETTLEMENT_UNVERIFIED",
                            "UNKNOWN", batch, snapshot, observationGeneration, last, owner, originalRequestKey,
                            greetingSource = greetingSource)
                        onLog("AI 历史整组结算[WAIT]：原请求关联、收据回读或整组落盘未确认；不计数、不重发")
                        return SendConfirmationResult.UNKNOWN
                    }
                    val linkedOwner = originalRequestKey?.let(::ownerFor)
                    val kind = if (group != null && last != null)
                        classifyHistoricalQueue(group, last.requestId, conversationKey)
                    else HistoricalQueueKind.LEDGER_INCONSISTENT
                    onLog("AI 历史消息段分类：requestId=${last?.requestId?.take(12) ?: "UNKNOWN"}；" +
                        "kind=${kind.name}；linked=${linkedOwner != null}；segmentCount=${group?.size ?: 0}")
                    // Only the already-verified original private visit may reconstruct a write-capable
                    // continuation. A title-derived conversation key and timestamp alone are not proof.
                    if (kind == HistoricalQueueKind.PARTIAL_CONFIRMED && group != null && linkedOwner != null &&
                        rebuildConfirmedPrefix(batch, snapshot, group, linkedOwner, originalRequestKey,
                            observationGeneration, greetingSource)
                    ) {
                        recordHistoricalSendObservation("MESSAGE_SEND_REHYDRATED", "HISTORICAL_PREFIX_REBUILT",
                            "WAITING", batch, snapshot, observationGeneration,
                            group.firstOrNull { !hasConfirmedSendReceipt(it) }, linkedOwner, originalRequestKey,
                            greetingSource = greetingSource)
                        return SendConfirmationResult.WAITING
                    }
                    val holdReason = if (linkedOwner != null &&
                        !historicalOwnerMatches(linkedOwner, scope.observationTaskId, originalRequestKey, greetingSource)
                    ) "HISTORICAL_ORIGIN_UNVERIFIED" else "HISTORICAL_QUEUE_${kind.name}"
                    recordHistoricalSendObservation("MESSAGE_SEND_HISTORY_HELD", holdReason,
                        "UNKNOWN", batch, snapshot, observationGeneration, last, linkedOwner, originalRequestKey,
                        greetingSource = greetingSource)
                    // A partial queue is not permission to start a different model reply.
                    onLog("AI 历史事务[PARTIAL_SEND_HELD]：原消息段队列未取得完整发送收据；" +
                        "reason=${kind.name}；nextAction=READ_ONLY_HISTORY_RECHECK；不生成新草稿、不重发")
                    return SendConfirmationResult.UNKNOWN
                }
            }
            synchronized(lock) {
                if (!isCurrentGeneration(observationGeneration)) return SendConfirmationResult.UNKNOWN
                // A successful read can release a transient lookup failure, but missing
                // records cannot discharge a previously established historical obligation.
                val waiting = historicalReadScope
                if (waiting?.knownObligation == true) return SendConfirmationResult.UNKNOWN
                if (waiting != null) {
                    historicalReadScope = null
                    replyAwaitingConfirmedSend = false
                    onLog("AI 历史事务读取[LEDGER_AVAILABLE]：账本复核成功，未发现待确认历史发送")
                }
            }
            return SendConfirmationResult.NOT_PENDING
        }
        if (!holdHistoricalRead(scope.copy(knownObligation = true), observationGeneration))
            return SendConfirmationResult.UNKNOWN
        if (previousScope != null && scope.observationTaskId == AiDecisionTaskIds.PRIVATE_MESSAGES &&
            recoveredPrivateOpenedAtMillis == null
        ) {
            onLog("AI 历史事务读取[ORIGINAL_PRIVATE_VISIT_REQUIRED]：保留原发送义务；未确认原访问，不重建、不发送")
            return SendConfirmationResult.UNKNOWN
        }
        val candidate = uncertain.singleOrNull()
        val segments = candidate?.let { current ->
            all.filter { it.requestId == current.requestId }.sortedBy { it.segmentIndex }
        }
        val startedAt = candidate?.sendAttemptStartedAt
        val requestKey = candidate?.sendRequestKey
        val linkedOwner = requestKey?.let(::ownerFor)
        val originalRequestKey = if (scope.observationTaskId == AiDecisionTaskIds.RECEIVED_GREETINGS)
            requestKey else recoveredPrivateRequestKey
        val targetNode = snapshot.inputFieldTarget
        val windowIdentity = snapshot.windowIdentityKey()
        val session = targetNode?.window
        val currentWindowKey = if (session == null) null
            else "${session.packageName}|${session.windowId}|${session.generation}|conversation=$conversationKey"
        val valid = candidate != null && segments != null && startedAt != null &&
            (recoveredPrivateOpenedAtMillis == null || candidate.createdAt >= recoveredPrivateOpenedAtMillis) &&
            !requestKey.isNullOrBlank() && candidate.sendChatTitleHash != null &&
            candidate.sendWindowSessionKey?.endsWith("|conversation=$conversationKey") == true &&
            snapshot.pageKind == ChatPageKind.CHAT_DETAIL_CANDIDATE &&
            snapshot.packageName.isNotBlank() && targetNode != null &&
            windowIdentity != null && batch.windowSessionKey == currentWindowKey &&
            batch.capturedAtMillis > startedAt &&
            fingerprint(normalizeTitle(snapshot.chatTitleText)) == candidate.sendChatTitleHash &&
            classifyHistoricalQueue(segments, candidate.requestId, conversationKey) ==
                HistoricalQueueKind.SEND_UNCERTAIN &&
            segments.size == candidate.segmentCount &&
            segments.indices.all { index ->
                val record = segments[index]
                record.segmentIndex == index && record.segmentCount == candidate.segmentCount &&
                    record.segmentContent.isNotBlank() && fingerprint(record.segmentContent) == record.segmentContentHash &&
                    (when {
                        index < candidate.segmentIndex -> hasConfirmedSendReceipt(record)
                        index == candidate.segmentIndex -> record.status == candidate.status
                        else -> record.status == ReplySegmentTaskStatus.CREATED
                    })
            } &&
            linkedOwner?.let {
                it.requestId == candidate.requestId && it.conversationKey == conversationKey &&
                    historicalOwnerMatches(it, scope.observationTaskId, originalRequestKey, greetingSource) &&
                    it.status in setOf(
                        ReplyTaskStatus.PENDING_SEND, ReplyTaskStatus.SENDING,
                        ReplyTaskStatus.SENT_UNCONFIRMED, ReplyTaskStatus.UNKNOWN
                    )
            } == true &&
            isAiReplyActive()
        if (!valid || candidate == null || segments == null || targetNode == null ||
            windowIdentity == null || currentWindowKey == null || requestKey == null || startedAt == null
        ) {
            // Insufficient proof never manufactures a success receipt. Keep the
            // original journal untouched and non-replayable for a later observation.
            val reason = if (linkedOwner != null &&
                !historicalOwnerMatches(linkedOwner, scope.observationTaskId, originalRequestKey, greetingSource)
            ) "HISTORICAL_ORIGIN_UNVERIFIED" else "RECOVERY_EVIDENCE_INSUFFICIENT"
            recordHistoricalSendObservation("MESSAGE_SEND_UNCERTAIN", reason,
                "UNKNOWN", batch, snapshot, observationGeneration, candidate, linkedOwner, originalRequestKey,
                greetingSource = greetingSource)
            onLog("AI 发送只读恢复[UNRESOLVED_EVIDENCE]：原发送基线、身份、持久化队列或新鲜页面证据不足；禁止重发")
            return SendConfirmationResult.UNKNOWN
        }
        val target = ChatDraftInputTarget(
            packageName = snapshot.packageName,
            activityClass = snapshot.activityClass,
            windowIdentityKey = windowIdentity,
            conversationIdentityKey = conversationKey,
            windowSessionKey = currentWindowKey,
            nodeTarget = targetNode,
            expectedChatTitle = snapshot.chatTitleText,
            taskLease = captureTaskLease()
        )
        synchronized(lock) {
            if (!isCurrentGeneration(observationGeneration)) return SendConfirmationResult.UNKNOWN
            if (pendingSendConfirmation != null || pendingNextMessageSegment != null ||
                pending.get() || awaitingUserSend.get()
            ) return SendConfirmationResult.WAITING
            activeRequestId = candidate.requestId
            activeMessageKey = requestKey
            activeTaskId = target.taskLease?.taskId
            activeDraftTarget = target
            if (activeTaskId == AiDecisionTaskIds.RECEIVED_GREETINGS || originalRequestKey != null) {
                activeTaskId?.let { requestTrace.bindRecoveredSendOriginLocked(candidate.requestId, it, observationGeneration) }
            }
            activeMessageSegments = segments.map { it.segmentContent }
            activeExistingOutgoingKeys = emptySet()
            historicalReadScope = null
            replyAwaitingConfirmedSend = true
            readOnlyRecoveredMatch = null
            pendingSendConfirmation = PendingSendConfirmation(
                sendAttemptId = fingerprint("${candidate.requestId}|${candidate.segmentIndex}|READ_ONLY"),
                requestId = candidate.requestId,
                conversationKey = conversationKey,
                segmentIndex = candidate.segmentIndex,
                segmentCount = candidate.segmentCount,
                segmentContentHash = candidate.segmentContentHash,
                submittedAt = startedAt,
                confirmationDeadline = nowMillis() + SEND_CONFIRMATION_TIMEOUT_MILLIS,
                requestGeneration = generation.get(),
                target = target,
                draft = candidate.segmentContent,
                existingOutgoingKeys = emptySet(),
                previousOutgoingKeyHashes = candidate.preSendOutgoingKeyHashes,
                recoveredFromLedger = true
            )
            sendConfirmationChecks = 0
        }
        synchronized(lock) { pendingSendConfirmation }?.takeIf { it.requestId == candidate.requestId }?.let {
            recordHistoricalSendObservation("MESSAGE_SEND_REHYDRATED", "READ_ONLY_RECOVERY",
                "WAITING", batch, snapshot, observationGeneration, candidate, linkedOwner, originalRequestKey,
                sendAttemptId = it.sendAttemptId, greetingSource = greetingSource)
        }
        onLog("AI 发送只读恢复[REHYDRATED]：requestId=${candidate.requestId.take(12)}；" +
            "segmentIndex=${candidate.segmentIndex}；仅核验新鲜己方气泡，不重新输入或发送")
        return SendConfirmationResult.WAITING
    }

    /**
     * Restore only the existing next-segment transaction. The original visit supplies the
     * durable request key or original greeting source; the caller has reverified its binding.
     * This method performs no input, send, settlement or navigation.
     */
    private fun rebuildConfirmedPrefix(
        batch: ChatMessageBatch,
        snapshot: ChatPageSnapshot,
        records: List<ReplySegmentTaskRecord>,
        owner: ReplyTaskRecord,
        linkedRequestKey: String?,
        observationGeneration: Long,
        greetingSource: GreetingReplySource?
    ): Boolean {
        val first = records.first()
        val nextIndex = records.takeWhile(::hasConfirmedSendReceipt).size
        val previous = records.getOrNull(nextIndex - 1) ?: return false
        val sentAt = previous.sentAt ?: return false
        if (linkedRequestKey.isNullOrBlank() || owner.requestKey != linkedRequestKey ||
            owner.requestId != first.requestId || owner.conversationKey != first.conversationKey ||
            owner.status !in setOf(ReplyTaskStatus.PENDING_SEND, ReplyTaskStatus.SENDING,
                ReplyTaskStatus.SENT_UNCONFIRMED, ReplyTaskStatus.UNKNOWN) ||
            records.take(nextIndex).any { it.sendRequestKey != linkedRequestKey } ||
            records.drop(nextIndex).any { it.sendRequestKey != null } ||
            nextIndex !in 1 until records.size
        ) return false
        val repo = replySegmentTaskRepository ?: return false
        if (repo.findByRequest(first.requestId).sortedBy { it.segmentIndex } != records ||
            replyTaskRepository?.find(linkedRequestKey) != owner
        ) return false
        val node = snapshot.inputFieldTarget ?: return false
        val window = node.window
        val windowIdentity = snapshot.windowIdentityKey() ?: return false
        val windowKey = "${window.packageName}|${window.windowId}|${window.generation}|conversation=${first.conversationKey}"
        val lease = captureTaskLease() ?: return false
        if (!historicalOwnerMatches(owner, lease.taskId, linkedRequestKey, greetingSource) || !isAiReplyActive() ||
            snapshot.pageKind != ChatPageKind.CHAT_DETAIL_CANDIDATE ||
            snapshot.conversationIdentityKey() != first.conversationKey ||
            snapshot.packageName != window.packageName ||
            previous.sendChatTitleHash != fingerprint(normalizeTitle(snapshot.chatTitleText)) ||
            batch.windowSessionKey != windowKey || batch.capturedAtMillis <= sentAt ||
            batch.status == MessageReadStatus.WINDOW_STALE
        ) return false
        // This is reconstruction only. Even a structural message batch can establish
        // the current observation boundary; it cannot authorize the next composer write.
        // A later complete, independently fresh OCR batch establishes the new baseline.
        val target = ChatDraftInputTarget(
            packageName = snapshot.packageName,
            activityClass = snapshot.activityClass,
            windowIdentityKey = windowIdentity,
            conversationIdentityKey = first.conversationKey,
            windowSessionKey = windowKey,
            nodeTarget = node,
            expectedChatTitle = snapshot.chatTitleText,
            taskLease = lease
        )
        val rebuilt = synchronized(lock) {
            if (!isCurrentGeneration(observationGeneration) || captureTaskLease() != lease || !isAiReplyActive() ||
                pending.get() || awaitingUserSend.get() || pendingSendControl != null ||
                pendingSendConfirmation != null || pendingNextMessageSegment != null ||
                (activeRequestId != null && activeRequestId != owner.requestId)
            ) false else {
                activeRequestId = owner.requestId
                activeMessageKey = owner.requestKey
                activeMessageSegments = records.map { it.segmentContent }
                activeTaskId = lease.taskId
                requestTrace.bindRecoveredSendOriginLocked(owner.requestId, lease.taskId, observationGeneration)
                activeDraftTarget = target
                activeDraftVisitToken = null // A new live visit is not the historical visit token.
                activeInputObservationAtMillis = batch.capturedAtMillis
                activeExistingOutgoingKeys = emptySet() // No old or structural OCR baseline is reused.
                activeLocalConservativeFallback = false
                readOnlyRecoveredMatch = null
                lastConfirmedSendId = null
                historicalReadScope = null
                replyAwaitingConfirmedSend = true
                pendingNextMessageSegment = PendingNextMessageSegment(
                    owner.requestId, nextIndex, observationGeneration, batch.capturedAtMillis,
                    batch.effectiveObservationBatchId, target, recoveredFromLedger = true
                )
                true
            }
        }
        if (rebuilt) onLog("AI 历史事务重建[PARTIAL_CONFIRMED]：requestId=${owner.requestId.take(12)}；" +
            "taskId=${lease.taskId}；nextIndex=$nextIndex；" +
            "segmentCount=${records.size}；等待下一次新鲜消息及空输入框核验")
        return rebuilt
    }

    /**
     * All segment receipts are already durable. Only the verified original business
     * visit or greeting source may repair the group journal. No composer, gesture, OCR match or count
     * operation is performed here. The caller owns business completion.
     */
    private fun recoverGroupSettlement(
        batch: ChatMessageBatch, snapshot: ChatPageSnapshot,
        records: List<ReplySegmentTaskRecord>, owner: ReplyTaskRecord,
        linkedRequestKey: String?, observationGeneration: Long,
        greetingSource: GreetingReplySource?
    ): Boolean {
        if (linkedRequestKey.isNullOrBlank() || linkedRequestKey != owner.requestKey ||
            owner.status !in setOf(ReplyTaskStatus.SENDING, ReplyTaskStatus.SENT_UNCONFIRMED, ReplyTaskStatus.UNKNOWN)
        ) return false
        val lease = captureTaskLease() ?: return false
        val node = snapshot.inputFieldTarget ?: return false
        val window = node.window
        val windowKey = "${window.packageName}|${window.windowId}|${window.generation}|conversation=${owner.conversationKey}"
        val lastSentAt = records.mapNotNull { it.sentAt }.maxOrNull() ?: return false
        if (!historicalOwnerMatches(owner, lease.taskId, linkedRequestKey, greetingSource) || !isAiReplyActive() ||
            snapshot.pageKind != ChatPageKind.CHAT_DETAIL_CANDIDATE ||
            snapshot.conversationIdentityKey() != owner.conversationKey ||
            snapshot.packageName != window.packageName || snapshot.windowIdentityKey() == null ||
            batch.windowSessionKey != windowKey || batch.capturedAtMillis <= lastSentAt ||
            batch.status == MessageReadStatus.WINDOW_STALE ||
            records.any { it.sendChatTitleHash != fingerprint(normalizeTitle(snapshot.chatTitleText)) }
        ) return false
        val repo = replySegmentTaskRepository ?: return false
        val taskRepo = replyTaskRepository ?: return false
        val currentOwner = synchronized(lock) {
            if (!isCurrentGeneration(observationGeneration) || captureTaskLease() != lease ||
                !isAiReplyActive() || pending.get() || awaitingUserSend.get() ||
                pendingSendControl != null || pendingSendConfirmation != null || pendingNextMessageSegment != null ||
                (activeRequestId != null && activeRequestId != owner.requestId)
            ) return@synchronized false
            true
        }
        if (!currentOwner) return false
        val readback = runCatching { repo.findByRequest(owner.requestId).sortedBy { it.segmentIndex } }.getOrNull()
        if (readback != records || runCatching { taskRepo.find(owner.requestKey) }.getOrNull() != owner)
            return false
        val receipt = records.last().confirmationId ?: return false
        if (!verifiedGroupReceipts(records, owner.requestId, owner.conversationKey,
                records.size, owner.requestKey, receipt)) return false
        val stillCurrent = synchronized(lock) {
            isCurrentGeneration(observationGeneration) && captureTaskLease() == lease &&
                isAiReplyActive() && !pending.get() && !awaitingUserSend.get() &&
                pendingSendControl == null && pendingSendConfirmation == null &&
                pendingNextMessageSegment == null &&
                (activeRequestId == null || activeRequestId == owner.requestId)
        }
        if (!stillCurrent) return false
        return persistConfirmedTaskSent(owner.requestKey, owner.requestId, owner.conversationKey)
    }

    /** The queue is evidence, not a new state owner or an authorization to send. */
    private fun completeSegmentQueue(
        records: List<ReplySegmentTaskRecord>,
        requestId: String,
        conversationKey: String
    ): Boolean = records.isNotEmpty() && records.indices.all { index ->
        val record = records[index]
        record.requestId == requestId && record.conversationKey == conversationKey &&
            record.taskId == "${requestId}:segment:$index" &&
            record.segmentIndex == index && record.segmentCount == records.size &&
            record.segmentContent.isNotBlank() &&
            fingerprint(record.segmentContent) == record.segmentContentHash
    }

    private enum class HistoricalQueueKind {
        UNSTARTED, DRAFT_APPLIED, PENDING_SEND, SEND_UNCERTAIN, PARTIAL_CONFIRMED,
        ALL_SEGMENTS_CONFIRMED, RETRYABLE_FAILURE, FINAL_FAILURE, EVIDENCE_INSUFFICIENT,
        LEDGER_INCONSISTENT
    }

    private fun classifyHistoricalQueue(
        records: List<ReplySegmentTaskRecord>, requestId: String, conversationKey: String
    ): HistoricalQueueKind {
        if (!completeSegmentQueue(records, requestId, conversationKey)) return HistoricalQueueKind.LEDGER_INCONSISTENT
        if (records.any { it.status == ReplySegmentTaskStatus.SENT && !hasConfirmedSendReceipt(it) })
            return HistoricalQueueKind.EVIDENCE_INSUFFICIENT
        val prefix = records.takeWhile(::hasConfirmedSendReceipt).size
        if (prefix == records.size) return HistoricalQueueKind.ALL_SEGMENTS_CONFIRMED
        val current = records[prefix]
        if (records.drop(prefix + 1).any { it.status != ReplySegmentTaskStatus.CREATED ||
                it.sendAttemptStartedAt != null || it.confirmationId != null || it.sentAt != null })
            return HistoricalQueueKind.LEDGER_INCONSISTENT
        return when (current.status) {
            ReplySegmentTaskStatus.CREATED -> if (current.sendAttemptStartedAt != null ||
                current.confirmationId != null || current.sentAt != null)
                HistoricalQueueKind.EVIDENCE_INSUFFICIENT
                else if (prefix == 0) HistoricalQueueKind.UNSTARTED else HistoricalQueueKind.PARTIAL_CONFIRMED
            ReplySegmentTaskStatus.DRAFT_APPLIED -> HistoricalQueueKind.DRAFT_APPLIED
            ReplySegmentTaskStatus.PENDING_SEND -> HistoricalQueueKind.PENDING_SEND
            ReplySegmentTaskStatus.SENDING, ReplySegmentTaskStatus.SENT_UNCONFIRMED,
            ReplySegmentTaskStatus.UNKNOWN -> HistoricalQueueKind.SEND_UNCERTAIN
            ReplySegmentTaskStatus.FAILED_RETRYABLE -> HistoricalQueueKind.RETRYABLE_FAILURE
            ReplySegmentTaskStatus.FAILED_FINAL -> HistoricalQueueKind.FINAL_FAILURE
            ReplySegmentTaskStatus.SENT -> HistoricalQueueKind.EVIDENCE_INSUFFICIENT
        }
    }

    /** Legacy UNCERTAIN_ARCHIVED was stored as SENT only to suppress replay, not as proof. */
    private fun hasConfirmedSendReceipt(record: ReplySegmentTaskRecord): Boolean =
        record.status == ReplySegmentTaskStatus.SENT &&
            !record.confirmationId.isNullOrBlank() &&
            record.confirmationId != fingerprint("${record.requestId}|${record.conversationKey}|UNCERTAIN_ARCHIVED")

    fun confirmSendResult(batch: ChatMessageBatch, snapshot: ChatPageSnapshot,
                          recoveredPrivateOpenedAtMillis: Long? = null,
        recoveredPrivateRequestKey: String? = null,
        greetingSource: GreetingReplySource? = null): SendConfirmationResult {
        val pending = synchronized(lock) { pendingSendConfirmation }
        if (pending == null) {
            val next = synchronized(lock) { pendingNextMessageSegment }
            if (next != null) return resumeConfirmedNextMessageSegment(batch, snapshot, next,
                recoveredPrivateRequestKey, greetingSource)
            return restoreUncertainSendConfirmation(batch, snapshot, recoveredPrivateOpenedAtMillis,
                recoveredPrivateRequestKey, greetingSource)
        }
        if (pending.target.taskLease != null && captureTaskLease() != pending.target.taskLease) {
            return SendConfirmationResult.WAITING
        }
        if (pending.recoveredFromLedger) {
            val key = synchronized(lock) { activeMessageKey } ?: return SendConfirmationResult.UNKNOWN
            val owner = replyTaskRepository?.find(key)
            val route = pending.target.taskLease?.taskId
            val link = if (route == AiDecisionTaskIds.RECEIVED_GREETINGS) key else recoveredPrivateRequestKey
            if (owner?.requestId != pending.requestId || owner.conversationKey != pending.conversationKey ||
                !historicalOwnerMatches(owner, route, link, greetingSource)
            ) return SendConfirmationResult.UNKNOWN
        }
        // Queue acceptance alone cannot authorize a receipt, an UNKNOWN timeout, or a replay.
        if (pending.awaitsTerminalGestureResult) return SendConfirmationResult.WAITING
        val strictReadOnlyProof = pending.recoveredFromLedger || pending.dispatchUncertain
        if (generation.get() != pending.requestGeneration) {
            recordSendTrace(
                "MESSAGE_SEND_UNCERTAIN", pending, "UNKNOWN", "GENERATION_CHANGED"
            )
            onLog("AI 发送结果核验：UNKNOWN；运行代次已失效；禁止重发")
            updateTaskStatus(ReplyTaskStatus.UNKNOWN, pending.requestGeneration)
            updateSegmentStatus(pending.requestGeneration, pending.segmentIndex, ReplySegmentTaskStatus.UNKNOWN)
            return SendConfirmationResult.UNKNOWN
        }
        val observationMatches = batch.windowSessionKey == pending.target.windowSessionKey &&
            snapshot.packageName == pending.target.packageName &&
            snapshot.conversationIdentityKey() == pending.target.conversationIdentityKey &&
            normalizeTitle(snapshot.chatTitleText) == normalizeTitle(pending.target.expectedChatTitle) &&
            batch.capturedAtMillis >= pending.submittedAt
        if (!observationMatches) {
            // A reconstructed send requires consecutive, independently fresh proof.
            // A wrong page/window observation invalidates the first proof candidate.
            if (strictReadOnlyProof) synchronized(lock) { readOnlyRecoveredMatch = null }
            val checks = synchronized(lock) { ++sendConfirmationChecks }
            if (checks >= SEND_CONFIRMATION_MAX_CHECKS) {
                recordSendTrace(
                    "MESSAGE_SEND_UNCERTAIN", pending, "UNKNOWN", "CHAT_OBSERVATION_MISMATCH"
                )
                onLog("AI 发送结果核验：UNKNOWN；窗口、会话标题或时间条件连续不匹配；禁止重发")
                updateTaskStatus(ReplyTaskStatus.UNKNOWN, pending.requestGeneration)
                updateSegmentStatus(pending.requestGeneration, pending.segmentIndex, ReplySegmentTaskStatus.UNKNOWN)
                return SendConfirmationResult.UNKNOWN
            }
            onLog("AI 发送结果核验：WAITING；当前批次不属于发送后的稳定聊天观察；检查次数=$checks")
            return SendConfirmationResult.WAITING
        }
        // The visit timestamp scopes durable journal lookup only. An admitted
        // detail-origin visit can submit a new send through that same entry point.
        // Select the existing live diff policy by the pending transaction's origin,
        // never by how the chat was entered. Rehydrated sends retain strict proof.
        val liveDiffTransaction = !strictReadOnlyProof && synchronized(lock) {
            activeTaskId == AiDecisionTaskIds.RECEIVED_GREETINGS ||
                activeTaskId == AiDecisionTaskIds.PRIVATE_MESSAGES
        }
        val eligibleMatches = if (pending.dispatchUncertain &&
            logicalBaselineMarker() !in pending.previousOutgoingKeyHashes) emptyList()
        else batch.messages.filter { message ->
            batch.hasConfirmedChatRow(message) && message.direction == ChatMessageDirection.OUTGOING &&
                sendMessageEvidenceKey(message.stableLogicalMessageId, message.effectiveContentRevision) !in pending.existingOutgoingKeys &&
                fingerprint(sendMessageEvidenceKey(message.stableLogicalMessageId, message.effectiveContentRevision)) !in pending.previousOutgoingKeyHashes
                && (liveDiffTransaction || matchesStrictSendEvidence(batch, message, pending))
        }
        // A reconstructed transaction needs a single, stable bubble on two fresh reads;
        // a matching string on one OCR pass is never sufficient proof.
        val matched = pending.confirmedMessageKey?.let { confirmedKey ->
            eligibleMatches.firstOrNull {
                sendMessageEvidenceKey(it.stableLogicalMessageId, it.effectiveContentRevision) == confirmedKey
            }
        } ?: if (strictReadOnlyProof) eligibleMatches.singleOrNull() else eligibleMatches.firstOrNull()
        if (matched != null) {
            if (!liveDiffTransaction && fingerprint(matched.content.orEmpty()) != pending.segmentContentHash) {
                onLog("AI 发送结果核验[OCR_LINE_WRAP_MATCHED]：同一完整己方消息行；原正文Hash一致；继续原发送核验门禁")
            }
            if (strictReadOnlyProof) {
                val matchKey = sendMessageEvidenceKey(matched.stableLogicalMessageId, matched.effectiveContentRevision)
                val prior = synchronized(lock) { readOnlyRecoveredMatch }
                if (prior == null || prior.requestId != pending.requestId ||
                    prior.segmentIndex != pending.segmentIndex ||
                    prior.messageKey != matchKey || batch.capturedAtMillis <= prior.observedAtMillis
                ) {
                    synchronized(lock) {
                        readOnlyRecoveredMatch = ReadOnlyRecoveredMatch(
                            pending.requestId, pending.segmentIndex, matchKey, batch.capturedAtMillis
                        )
                    }
                    onLog("AI 发送只读恢复[CANDIDATE_SEEN]：等待第二次新鲜同一消息确认；禁止重发")
                    return SendConfirmationResult.WAITING
                }
            }
            val confirmationId = pending.confirmationId ?: fingerprint(
                "${pending.requestId}|${pending.segmentIndex}|${pending.segmentContentHash}|${matched.stableLogicalMessageId}|${matched.effectiveContentRevision}"
            )
            val matchedKey = sendMessageEvidenceKey(matched.stableLogicalMessageId, matched.effectiveContentRevision)
            val receiptPending = pending.copy(confirmedMessageKey = matchedKey, confirmationId = confirmationId)
            synchronized(lock) {
                if (pendingSendConfirmation?.sendAttemptId == pending.sendAttemptId) {
                    pendingSendConfirmation = receiptPending
                }
            }
            if (updateSegmentStatusAndContinue(receiptPending, confirmationId)) {
                val nextIndex = pending.segmentIndex + 1
                if (nextIndex == pending.segmentCount) {
                    val allSegmentsSent = verifyAllSegmentReceipts(receiptPending)
                    if (!allSegmentsSent) {
                        onLog("AI 发送持久化重试[ALL_RECEIPTS_NOT_CONFIRMED]：保留confirmationId=${confirmationId.take(12)}；" +
                            "等待下一次新鲜消息观察重试；禁止输入、发送或返回")
                        return SendConfirmationResult.WAITING
                    }
                    if (!persistConfirmedTaskSent(receiptPending)) {
                        onLog("AI 发送持久化重试[TASK_SENT_NOT_CONFIRMED]：保留confirmationId=${confirmationId.take(12)}；" +
                            "等待下一次新鲜消息观察重试；禁止输入、发送或返回")
                        return SendConfirmationResult.WAITING
                    }
                }
                recordSendTrace(
                    "MESSAGE_SEND_CONFIRMED", pending, "CONFIRMED",
                    sendConfirmationId = confirmationId
                )
                onLog("AI 发送结果核验：SENT；sendConfirmationId=${confirmationId.take(12)}；" +
                    "sendAttemptId=${pending.sendAttemptId.take(12)}")
                synchronized(lock) {
                    pendingSendConfirmation = null
                    awaitingUserSend.set(false)
                    // A later segment with identical text must never match this earlier bubble.
                    activeExistingOutgoingKeys = if (strictReadOnlyProof) {
                        outgoingSendEvidenceKeys(batch)
                    } else activeExistingOutgoingKeys +
                        sendMessageEvidenceKey(matched.stableLogicalMessageId, matched.effectiveContentRevision)
                    readOnlyRecoveredMatch = null
                    if (nextIndex < activeMessageSegments.size) {
                        pendingNextMessageSegment = PendingNextMessageSegment(
                            pending.requestId, nextIndex, pending.requestGeneration,
                            batch.capturedAtMillis, batch.effectiveObservationBatchId, pending.target,
                            recoveredFromLedger = pending.recoveredFromLedger
                        )
                    }
                }
                if (nextIndex < activeMessageSegments.size) {
                    onLog("AI 消息段顺序推进[AWAITING_FRESH_CHAT]：segmentIndex=${pending.segmentIndex} 已确认；" +
                        "等待新鲜聊天与空输入框复核后启动 segmentIndex=$nextIndex")
                    return SendConfirmationResult.WAITING
                }
                lastConfirmedSendId = confirmationId
                recordSendTrace(
                    "MESSAGE_SEND_COMPLETED", pending, "CONFIRMED",
                    reasonCode = "ALL_SEGMENTS_CONFIRMED", sendConfirmationId = confirmationId
                )
                synchronized(lock) {
                    activeMessageKey = null
                    activeRequestId = null
                    activeExistingOutgoingKeys = emptySet()
                    replyAwaitingConfirmedSend = false
                }
                return SendConfirmationResult.CONFIRMED
            }
            onLog("AI 发送持久化重试[SEGMENT_RECEIPT_NOT_CONFIRMED]：保留消息锚点与confirmationId=${pending.confirmationId?.take(12) ?: "UNKNOWN"}；" +
                "等待下一次新鲜消息观察重试；禁止输入、发送或返回")
            return SendConfirmationResult.WAITING
        }
        // An OCR miss, ambiguous match or changed bubble breaks the consecutive-read
        // chain. It is not a failed send and must never reopen the send port.
        if (strictReadOnlyProof) synchronized(lock) { readOnlyRecoveredMatch = null }
        val checks = synchronized(lock) { ++sendConfirmationChecks }
        if (checks >= SEND_CONFIRMATION_MAX_CHECKS || nowMillis() >= pending.confirmationDeadline) {
            updateTaskStatus(ReplyTaskStatus.UNKNOWN, pending.requestGeneration)
            updateSegmentStatus(pending.requestGeneration, pending.segmentIndex, ReplySegmentTaskStatus.UNKNOWN)
            recordSendTrace(
                "MESSAGE_SEND_UNCERTAIN", pending, "UNKNOWN", "CONFIRMATION_EVIDENCE_UNAVAILABLE"
            )
            onLog("AI 发送结果核验：UNKNOWN；检查次数=$checks；未发现新的己方消息；禁止立即重发")
            return SendConfirmationResult.UNKNOWN
        }
        onLog("AI 发送结果核验：WAITING；检查次数=$checks；等待下一次当前聊天消息观察")
        return SendConfirmationResult.WAITING
    }

    /**
     * A previous SENT confirmation authorizes only a read-only look for the next composer.
     * No old input node or scheduled gesture is reused across independently sent messages.
     */
    private fun resumeConfirmedNextMessageSegment(
        batch: ChatMessageBatch,
        snapshot: ChatPageSnapshot,
        next: PendingNextMessageSegment,
        recoveredPrivateRequestKey: String?,
        greetingSource: GreetingReplySource?
    ): SendConfirmationResult {
        if (!isCurrentGeneration(next.requestGeneration) || !isAiReplyActive() ||
            !hasActiveTaskOwner() || synchronized(lock) { activeRequestId != next.requestId }
        ) {
            onLog("AI 消息段推进[STALE_REQUEST]：发送任务或运行代次已变化；不提交后续消息")
            return SendConfirmationResult.UNKNOWN
        }
        // A current window and empty composer do not make a failed OCR observation
        // a usable pre-send baseline. Keep the confirmed receipt and unstarted segment.
        if (batch.ocrAdmissionDeferred || batch.ocrRetryableFailure ||
            batch.status != MessageReadStatus.SUCCESS || batch.ocrFailedTargetCount != 0 ||
            batch.messages.isEmpty() ||
            (next.recoveredFromLedger && (batch.truncated || !batch.coordinateSpaceReliable ||
                (batch.ocrTargets.isNotEmpty() && !batch.ocrAttempted)))
        ) {
            onLog("AI 消息段推进[BASELINE_RETRY_REQUIRED]：status=${batch.status};" +
                "retryable=${batch.ocrRetryableFailure};failedTargets=${batch.ocrFailedTargetCount}；" +
                "保留已确认收据和未提交段，仅等待新鲜消息观察")
            return SendConfirmationResult.WAITING
        }
        val targetBefore = next.previousTarget
        val currentInput = snapshot.inputFieldTarget
        val currentWindowIdentity = snapshot.windowIdentityKey()
        val sameChat = snapshot.pageKind == ChatPageKind.CHAT_DETAIL_CANDIDATE &&
            snapshot.packageName == targetBefore.packageName &&
            snapshot.activityClass == targetBefore.activityClass &&
            snapshot.conversationIdentityKey() == targetBefore.conversationIdentityKey &&
            normalizeTitle(snapshot.chatTitleText) == normalizeTitle(targetBefore.expectedChatTitle) &&
            currentWindowIdentity == targetBefore.windowIdentityKey &&
            batch.windowSessionKey == targetBefore.windowSessionKey &&
            batch.capturedAtMillis > next.confirmedObservationAtMillis &&
            currentInput != null &&
            currentInput.window == targetBefore.nodeTarget.window
        if (!sameChat || currentInput == null || currentWindowIdentity == null) {
            onLog("AI 消息段推进[CHAT_REVALIDATION_WAIT]：尚无发送确认后的同窗口新鲜聊天与输入框证据；不发送")
            return SendConfirmationResult.WAITING
        }
        val target = targetBefore.copy(windowIdentityKey = currentWindowIdentity, nodeTarget = currentInput)
        if (next.recoveredFromLedger &&
            (target.taskLease == null || captureTaskLease() != target.taskLease)
        ) return SendConfirmationResult.WAITING
        if (next.recoveredFromLedger) {
            val key = synchronized(lock) { activeMessageKey } ?: return SendConfirmationResult.UNKNOWN
            val owner = replyTaskRepository?.find(key)
            val route = target.taskLease?.taskId
            val link = if (route == AiDecisionTaskIds.RECEIVED_GREETINGS) key else recoveredPrivateRequestKey
            if (owner == null || owner.requestId != next.requestId ||
                owner.conversationKey != target.conversationIdentityKey ||
                link != key || !historicalOwnerMatches(owner, route, link, greetingSource) ||
                owner.status !in setOf(ReplyTaskStatus.PENDING_SEND, ReplyTaskStatus.SENDING,
                    ReplyTaskStatus.SENT_UNCONFIRMED, ReplyTaskStatus.UNKNOWN)
            ) {
                onLog("AI 历史事务重建[OWNER_REVALIDATION_FAILED]：保留原收据和剩余段，禁止输入发送")
                return SendConfirmationResult.UNKNOWN
            }
        }
        val repo = replySegmentTaskRepository
        if (repo != null) {
            val records = repo.findByRequest(next.requestId).sortedBy { it.segmentIndex }
            val segment = records.getOrNull(next.segmentIndex)
            val valid = records.size == activeMessageSegments.size &&
                completeSegmentQueue(records, next.requestId, target.conversationIdentityKey) &&
                records.take(next.segmentIndex).all(::hasConfirmedSendReceipt) &&
                segment?.status == ReplySegmentTaskStatus.CREATED &&
                segment?.segmentContentHash == activeMessageSegments.getOrNull(next.segmentIndex)?.let(::fingerprint) &&
                (!next.recoveredFromLedger ||
                    (classifyHistoricalQueue(records, next.requestId, target.conversationIdentityKey) ==
                        HistoricalQueueKind.PARTIAL_CONFIRMED &&
                        records.map { it.segmentContent } == activeMessageSegments &&
                        records.take(next.segmentIndex).all { it.sendRequestKey == activeMessageKey } &&
                        records.drop(next.segmentIndex).all { it.sendRequestKey == null }))
            if (!valid) {
                onLog("AI 消息段推进[CHECKPOINT_CONFLICT]：持久化队列与待发送段不一致；禁止下一条发送")
                return SendConfirmationResult.UNKNOWN
            }
        }
        if (runCatching { inputPort.verifyDraft(target, "") }.getOrNull()?.status != ChatDraftInputStatus.VERIFIED) {
            onLog("AI 消息段推进[COMPOSER_NOT_READY]：新输入框不为空或无法确认；不覆盖、不发送")
            return SendConfirmationResult.WAITING
        }
        val reserved = synchronized(lock) {
            if (pendingNextMessageSegment != next || pendingSendConfirmation != null ||
                activeRequestId != next.requestId || !isCurrentGeneration(next.requestGeneration)) false
            else {
                // Preserve all previously confirmed outgoing keys, including the just-confirmed
                // segment, and augment them with the fresh pre-next-segment observation.
                activeExistingOutgoingKeys = activeExistingOutgoingKeys + outgoingSendEvidenceKeys(batch)
                pendingNextMessageSegment = null
                pending.set(true)
                true
            }
        }
        if (!reserved) return SendConfirmationResult.WAITING
        val scheduled = runCatching {
            scheduler.schedule(0L) {
                if (!isCurrentGeneration(next.requestGeneration) ||
                    synchronized(lock) { activeRequestId != next.requestId } ||
                    !hasActiveTaskOwner()) return@schedule
                if (target.taskLease != null && captureTaskLease() != target.taskLease) return@schedule
                if (!isAiReplyActive()) {
                    if (retainedDraftLease(target, next.requestGeneration)) {
                        synchronized(lock) {
                            if (activeRequestId == next.requestId && pendingNextMessageSegment == null &&
                                pendingSendConfirmation == null && isCurrentGeneration(next.requestGeneration)) {
                                pendingNextMessageSegment = next
                                pending.set(false)
                            }
                        }
                        onLog("AI 消息段推进[PAGE_REVALIDATION_REQUIRED]：保留已确认收据和未开始段，等待新鲜聊天观察")
                        onSendConfirmationObservationRequested()
                    }
                    return@schedule
                }
                writeMessageSegment(target, next.segmentIndex, next.requestGeneration)
            }
        }.isSuccess
        if (!scheduled) {
            synchronized(lock) {
                if (activeRequestId == next.requestId && isCurrentGeneration(next.requestGeneration)) {
                    pendingNextMessageSegment = next
                    pending.set(false)
                }
            }
            onLog("AI 消息段推进[SCHEDULER_UNAVAILABLE]：保留未发送段，等待后续聊天观察")
            return SendConfirmationResult.WAITING
        }
        onLog("AI 消息段推进[NEXT_SEGMENT_STARTED]：segmentIndex=${next.segmentIndex}；" +
            "新鲜页面和空输入框已验证，按既有 DraftSegments 节奏输入")
        return SendConfirmationResult.WAITING
    }

    /** Segment receipt write and readback are separately observable and idempotently retryable. */
    private fun updateSegmentStatusAndContinue(pending: PendingSendConfirmation, confirmationId: String): Boolean {
        if (!isCurrentGeneration(pending.requestGeneration)) {
            onLog("SEND_RECEIPT_SEGMENT_WRITE result=REJECTED;reason=GENERATION_CHANGED")
            onLog("SEND_RECEIPT_SEGMENT_READBACK result=NOT_RUN;reason=GENERATION_CHANGED")
            return false
        }
        val repo = replySegmentTaskRepository
        if (repo == null) {
            onLog("SEND_RECEIPT_SEGMENT_WRITE result=SKIPPED;reason=REPOSITORY_NOT_CONFIGURED")
            onLog("SEND_RECEIPT_SEGMENT_READBACK result=SKIPPED;reason=REPOSITORY_NOT_CONFIGURED")
            return true
        }
        val taskId = "${pending.requestId}:segment:${pending.segmentIndex}"
        val record = runCatching { repo.find(taskId) }.getOrNull()
        if (record == null || record.requestId != pending.requestId ||
            record.segmentIndex != pending.segmentIndex ||
            record.segmentContentHash != pending.segmentContentHash
        ) {
            onLog("SEND_RECEIPT_SEGMENT_WRITE result=NOT_RUN;reason=RECORD_MISSING_OR_IDENTITY_MISMATCH")
            onLog("SEND_RECEIPT_SEGMENT_READBACK result=FAILED;reason=RECORD_MISSING_OR_IDENTITY_MISMATCH")
            return false
        }
        var saved: ReplySegmentTaskRecord? = null
        if (record.status == ReplySegmentTaskStatus.SENT &&
            record.confirmationId == confirmationId
        ) {
            onLog("SEND_RECEIPT_SEGMENT_WRITE result=ALREADY_APPLIED;reason=IDEMPOTENT_RETRY")
            saved = record
        } else {
            if (!record.status.requiresReadOnlySendVerification) {
                onLog("SEND_RECEIPT_SEGMENT_WRITE result=REJECTED;reason=STATUS_${record.status.name}")
                onLog("SEND_RECEIPT_SEGMENT_READBACK result=NOT_RUN;reason=SEGMENT_STATUS_NOT_WRITABLE")
                return false
            }
            val updated = record.copy(status = ReplySegmentTaskStatus.SENT,
                sentAt = nowMillis(), confirmationId = confirmationId)
            val writeResult = runCatching {
                repo.updateAndReadBack(record, updated)
            }.getOrDefault(false)
            if (writeResult) saved = updated
            onLog("SEND_RECEIPT_SEGMENT_WRITE result=${if (writeResult) "ACCEPTED" else "REJECTED"};" +
                "requestId=${pending.requestId.take(12)};segmentIndex=${pending.segmentIndex};" +
                "confirmationId=${confirmationId.take(12)}")
        }
        val readbackMatches = saved?.requestId == pending.requestId &&
            saved.segmentIndex == pending.segmentIndex &&
            saved.status == ReplySegmentTaskStatus.SENT &&
            saved.confirmationId == confirmationId
        onLog("SEND_RECEIPT_SEGMENT_READBACK result=${if (readbackMatches) "VERIFIED" else "FAILED"};" +
            "status=${saved?.status?.name ?: "MISSING"};confirmationIdMatches=${saved?.confirmationId == confirmationId};" +
            "requestId=${pending.requestId.take(12)};segmentIndex=${pending.segmentIndex}")
        return readbackMatches
    }

    /**
     * A list return may retire an old visit only by matching its exact linked, settled
     * reply journal and original final receipt. This lookup is read-only: it cannot
     * settle, send, count, claim a lease or recover a title-only visit.
     * Repository failures propagate so the caller can retain the checkpoint.
     */
    fun matchesSettledPrivateVisitReceipt(visit: UnfinishedPrivateSession, receipt: String): Boolean {
        if (visit.verifiedKey.isNullOrBlank() || receipt.isBlank() || visit.openedAtMillis <= 0L) return false
        val key = visit.replyRequestKey?.takeIf { it.matches(Regex("[0-9a-f]{64}")) } ?: return false
        val owner = replyTaskRepository?.find(key) ?: return false
        if (owner.requestKey != key || owner.conversationKey != visit.conversationKey ||
            !historicalOwnerMatches(owner, AiDecisionTaskIds.PRIVATE_MESSAGES, key, null) ||
            owner.status != ReplyTaskStatus.SENT) return false
        val records = replySegmentTaskRepository?.findByRequest(owner.requestId)
            ?.sortedBy { it.segmentIndex } ?: return false
        val expected = records.firstOrNull()?.segmentCount ?: return false
        return records.all { it.createdAt >= visit.openedAtMillis } &&
            verifiedGroupReceipts(records, owner.requestId, visit.conversationKey, expected, key, receipt)
    }

    /** The normal and historical settlement paths use the same complete receipt facts. */
    private fun verifiedGroupReceipts(
        records: List<ReplySegmentTaskRecord>, requestId: String, conversationKey: String,
        expectedCount: Int, requestKey: String, finalReceipt: String
    ): Boolean = requestKey.isNotBlank() && finalReceipt.isNotBlank() &&
        records.size == expectedCount && completeSegmentQueue(records, requestId, conversationKey) &&
        records.all { record ->
            hasConfirmedSendReceipt(record) && record.sentAt != null &&
                record.sendRequestKey == requestKey
        } && records.map { it.confirmationId }.toSet().size == records.size &&
        records.lastOrNull()?.confirmationId == finalReceipt

    private fun verifyAllSegmentReceipts(pending: PendingSendConfirmation): Boolean {
        val repo = replySegmentTaskRepository ?: run {
            onLog("SEND_RECEIPTS_ALL_VERIFY result=SKIPPED;reason=REPOSITORY_NOT_CONFIGURED")
            return true
        }
        val records = runCatching { repo.findByRequest(pending.requestId).sortedBy { it.segmentIndex } }.getOrNull()
        val requestKey = synchronized(lock) {
            if (isCurrentGeneration(pending.requestGeneration) && activeRequestId == pending.requestId)
                activeMessageKey else null
        }
        val verified = records != null && requestKey != null && pending.confirmationId != null &&
            verifiedGroupReceipts(records, pending.requestId, pending.conversationKey, pending.segmentCount,
                requestKey, pending.confirmationId)
        val reason = when {
            records == null -> "READ_FAILED"
            records.size != pending.segmentCount -> "COUNT_MISMATCH"
            records.any { !hasConfirmedSendReceipt(it) } -> "UNCONFIRMED_SEGMENT_RECEIPT"
            !verified -> "GROUP_RECEIPT_FACT_MISMATCH"
            else -> "NONE"
        }
        onLog("SEND_RECEIPTS_ALL_VERIFY result=${if (verified) "VERIFIED" else "FAILED"};" +
            "expected=${pending.segmentCount};actual=${records?.size ?: -1};reason=$reason;" +
            "requestId=${pending.requestId.take(12)}")
        return verified
    }

    private fun persistConfirmedTaskSent(pending: PendingSendConfirmation): Boolean {
        if (!isCurrentGeneration(pending.requestGeneration)) return false
        if (replyTaskRepository == null) {
            onLog("SEND_TASK_SENT_WRITE result=SKIPPED;reason=REPOSITORY_NOT_CONFIGURED")
            onLog("SEND_TASK_SENT_READBACK result=SKIPPED;reason=REPOSITORY_NOT_CONFIGURED")
            return true
        }
        val owner = synchronized(lock) {
            if (activeRequestId == pending.requestId) activeMessageKey else null
        }
        if (owner.isNullOrBlank()) {
            onLog("SEND_TASK_SENT_WRITE result=FAILED;reason=ACTIVE_OWNER_MISSING")
            onLog("SEND_TASK_SENT_READBACK result=NOT_RUN;reason=ACTIVE_OWNER_MISSING")
            return false
        }
        return persistConfirmedTaskSent(owner, pending.requestId, pending.conversationKey)
    }

    /** The complete segment receipt queue is verified before the request owner is committed. */
    private fun persistConfirmedTaskSent(owner: String, requestId: String, conversationKey: String): Boolean {
        val repo = replyTaskRepository ?: return false
        val before = runCatching { repo.find(owner) }.getOrNull()
        if (before?.requestKey != owner || before.requestId != requestId || before.conversationKey != conversationKey) {
            onLog("SEND_TASK_SENT_WRITE result=NOT_RUN;reason=TASK_OWNER_MISMATCH")
            onLog("SEND_TASK_SENT_READBACK result=FAILED;reason=TASK_OWNER_MISMATCH")
            return false
        }
        val updatedAt = nowMillis()
        val writeResult = if (before.status == ReplyTaskStatus.SENT) true else runCatching {
            repo.updateStatusAndReadBack(before, ReplyTaskStatus.SENT, updatedAt)
        }.getOrDefault(false)
        val writeState = when {
            before.status == ReplyTaskStatus.SENT -> "ALREADY_APPLIED"
            writeResult -> "ACCEPTED"
            else -> "REJECTED"
        }
        onLog("SEND_TASK_SENT_WRITE result=$writeState;requestId=${requestId.take(12)}")
        val readback = if (writeResult && before.status == ReplyTaskStatus.SENT) before
            else if (writeResult) before.copy(status = ReplyTaskStatus.SENT, updatedAtMillis = updatedAt)
            else runCatching { repo.find(owner) }.getOrNull()
        val verified = readback?.requestKey == owner && readback.requestId == requestId &&
            readback.conversationKey == conversationKey &&
            readback.status == ReplyTaskStatus.SENT
        onLog("SEND_TASK_SENT_READBACK result=${if (verified) "VERIFIED" else "FAILED"};" +
            "status=${readback?.status?.name ?: "MISSING"};requestIdMatches=${readback?.requestId == requestId}")
        return verified
    }

    /**
     * The only outward-facing business send result: internal queue progress remains WAITING,
     * while the final confirmed segment yields one consumable transaction receipt. The
     * receipt is delivered alongside the final outcome, never as a separate later callback.
     */
    fun confirmSendTransaction(batch: ChatMessageBatch, snapshot: ChatPageSnapshot,
                               recoveredPrivateOpenedAtMillis: Long? = null,
        recoveredPrivateRequestKey: String? = null,
        greetingSource: GreetingReplySource? = null): ReplySendTransactionOutcome {
        val result = try {
            confirmSendResult(batch, snapshot, recoveredPrivateOpenedAtMillis, recoveredPrivateRequestKey, greetingSource)
        } catch (failure: ReplyLedgerStorageException) {
            onLog("AI 发送只读核验[REPLY_LEDGER_UNAVAILABLE]：reason=${failure.reasonCode}；保留原事务；不确认、不重发")
            SendConfirmationResult.UNKNOWN
        }
        return ReplySendTransactionOutcome(
            status = result,
            finalSendConfirmationId = if (result == SendConfirmationResult.CONFIRMED) {
                consumeConfirmedSendId()
            } else null
        )
    }

    fun consumeConfirmedSendId(): String? = synchronized(lock) {
        lastConfirmedSendId.also { lastConfirmedSendId = null }
    }

    private fun finish(reasonCode: String, requestGeneration: Long) {
        var terminalLog: RunDiagnosticInput? = null
        var noSendTerminal: AiReplyModelNoSendTerminal? = null
        val localFallbackFailure = synchronized(lock) {
            activeLocalConservativeFallback &&
                (reasonCode.startsWith("DRAFT_INPUT_") ||
                    reasonCode.startsWith("DRAFT_VERIFY_") ||
                    reasonCode.startsWith("DRAFT_SEND_") ||
                    reasonCode == "LOCAL_CONSERVATIVE_REPLY_EMPTY" ||
                    reasonCode == "LOCAL_CONSERVATIVE_REPLY_CONTEXT_CHANGED" ||
                    reasonCode == "LOCAL_CONSERVATIVE_REPLY_LEDGER_NOT_READY")
        }
        val technicalPreSendFailure = reasonCode in setOf(
            "DRAFT_GENERATION_FAILED", "BACKGROUND_EXECUTOR_REJECTED",
            "MODEL_DECISION_MODEL_CALL_FAILED", "MODEL_DECISION_EMPTY_MODEL_OUTPUT",
            "MODEL_DECISION_MODEL_OUTPUT_SCHEMA_INVALID"
        ) || localFallbackFailure
        val pageRevalidationRequired = reasonCode == "MODEL_PAGE_REVALIDATION_REQUIRED"
        val reclaimableFailure = technicalPreSendFailure || pageRevalidationRequired ||
            reasonCode == "MODEL_EMPTY_RETRY_CONTEXT_CHANGED"
        val durableFailureRecorded = if (reclaimableFailure) {
            // An uncertain send is never reclaimed by a model-only failure.
            try {
                updateTaskStatus(ReplyTaskStatus.FAILED_RETRYABLE, requestGeneration)
            } catch (failure: ReplyLedgerStorageException) {
                onLog("AI 回复任务持久化失败[REPLY_LEDGER_UNAVAILABLE]：reason=${failure.reasonCode}；禁止无持久化凭据的恢复交接")
                false
            }
        } else false
        val event = synchronized(lock) {
            if (!isCurrentGeneration(requestGeneration)) return
            val preSend = activeMessageSegments.isEmpty() &&
                pendingSendConfirmation == null && pendingNextMessageSegment == null &&
                pendingSendControl == null && !awaitingUserSend.get()
            if (preSend || localFallbackFailure) replyAwaitingConfirmedSend = false
            pending.set(false)
            pendingSendControl = null
            sendControlRetryScheduled = false
            sendControlRetryTicket++
            val key = activeMessageKey
            val id = activeRequestId
            val originalTarget = activeDraftTarget
            val visitToken = activeDraftVisitToken
            activeMessageKey = null
            activeRequestId = null
            activeDraftTarget = null
            activeDraftVisitToken = null
            activeLocalConservativeFallback = false
            if (preSend && reasonCode in setOf("MODEL_BUSINESS_WAIT", "MODEL_BUSINESS_DO_NOT_REPLY") &&
                visitToken != null && originalTarget != null && id != null
            ) {
                if (activeTaskId in setOf(AiDecisionTaskIds.PRIVATE_MESSAGES, AiDecisionTaskIds.RECEIVED_GREETINGS)) {
                    completedNoReplyVisits[activeTaskId!!] = visitToken to originalTarget.windowSessionKey
                    noSendTerminal = AiReplyModelNoSendTerminal(
                        taskId = activeTaskId!!, requestId = id, visitToken = visitToken,
                        windowSessionKey = originalTarget.windowSessionKey,
                        taskLease = originalTarget.taskLease, reasonCode = reasonCode
                    )
                }
            }
            var attempts = 0
            if (key != null && (technicalPreSendFailure || pageRevalidationRequired ||
                    reasonCode == "DRAFT_INPUT_CONFIRMED_EMPTY_RETRYABLE")) {
                attempts = (failedRequests[key]?.first ?: 0) + if (pageRevalidationRequired) 0 else 1
                failedRequests[key] = attempts to (nowMillis() + MODEL_FAILURE_RETRY_DELAY_MS)
                while (failedRequests.size > MAX_PROCESSED_KEYS) failedRequests.remove(failedRequests.keys.first())
                processedMessageKeys.remove(key)
            }
            terminalLog = requestTrace.finishLocked(requestGeneration, reasonCode)
            if ((technicalPreSendFailure || pageRevalidationRequired) && preSend && durableFailureRecorded &&
                key != null && id != null && originalTarget != null && visitToken != null
            ) AiReplyPreSendModelFailure(
                requestId = id,
                requestKey = key,
                conversationKey = originalTarget.conversationIdentityKey,
                windowSessionKey = originalTarget.windowSessionKey,
                visitToken = visitToken,
                taskLease = originalTarget.taskLease,
                reasonCode = reasonCode,
                attempts = attempts,
                retryDelayMs = MODEL_FAILURE_RETRY_DELAY_MS,
                readyToDefer = !pageRevalidationRequired && attempts >= MODEL_FAILURE_MAX_ATTEMPTS
            ) else null
        }
        terminalLog?.let { runCatching { onDiagnosticLog(it) } }
        onLog("AI 回复草稿处理结束：$reasonCode")
        noSendTerminal?.let { terminal ->
            onLog("MODEL_NO_SEND_TERMINAL_DELIVERED taskId=${terminal.taskId};reason=${terminal.reasonCode};sendConfirmed=false")
            runCatching { onModelNoSendTerminal(terminal) }.onFailure {
                onLog("MODEL_NO_SEND_TERMINAL_DELIVERY_FAILED：保留原会话结果；等待下一次页面观察")
            }
        }
        if (event != null) {
            onLog("AI 模型失败交接[PRE_SEND_NO_GESTURE]：reason=${event.reasonCode}；" +
                "attempt=${event.attempts}/$MODEL_FAILURE_MAX_ATTEMPTS；defer=${event.readyToDefer}")
            runCatching { onPreSendModelFailure(event) }.onFailure {
                onLog("AI 模型失败交接[CALLBACK_REJECTED]：不执行页面操作")
            }
        }
    }

    /**
     * A greeting can be deferred only after the original request is durably retryable,
     * no segment was created, the request/lease still match, and the *fresh* composer is empty.
     * This verification does not read or write a draft or submit a gesture.
     */
    fun verifyGreetingPreSendFailure(
        failure: AiReplyPreSendModelFailure, snapshot: ChatPageSnapshot
    ): Boolean {
        if (!isAiReplyActive() || isConversationReturnBlocked || isSendConfirmationPending ||
            isSendControlRecoveryPending
        ) return false
        if (snapshot.pageKind != ChatPageKind.CHAT_DETAIL_CANDIDATE ||
            snapshot.conversationIdentityKey() != failure.conversationKey ||
            snapshot.windowIdentityKey() == null ||
            snapshot.inputFieldTarget == null ||
            snapshot.packageName != failure.windowSessionKey.substringBefore('|')
        ) return false
        val window = snapshot.inputFieldTarget.window
        val sessionKey = "${window.packageName}|${window.windowId}|${window.generation}|conversation=${failure.conversationKey}"
        if (sessionKey != failure.windowSessionKey || captureTaskLease() != failure.taskLease) return false
        val owner = replyTaskRepository?.find(failure.requestKey) ?: return false
        if (owner.requestId != failure.requestId || owner.conversationKey != failure.conversationKey ||
            owner.status != ReplyTaskStatus.FAILED_RETRYABLE
        ) return false
        if (replySegmentTaskRepository?.findByRequest(failure.requestId)?.isNotEmpty() == true) return false
        val input = ChatDraftInputTarget(
            packageName = snapshot.packageName, activityClass = snapshot.activityClass,
            windowIdentityKey = snapshot.windowIdentityKey() ?: return false,
            conversationIdentityKey = failure.conversationKey,
            windowSessionKey = sessionKey,
            nodeTarget = snapshot.inputFieldTarget,
            expectedChatTitle = snapshot.chatTitleText,
            taskLease = failure.taskLease
        )
        return runCatching { inputPort.verifyDraft(input, "") }.getOrNull()?.status == ChatDraftInputStatus.VERIFIED
    }

    /**
     * Re-arm only a private technical, no-send failure after the existing cooldown.
     * The same durable FAILED_RETRYABLE owner, original lease, exact chat window and
     * a newly checked empty composer must pass the existing pre-send verifier.
     * This method never writes text, requests a model, or submits a send gesture.
     */
    fun rearmVerifiedPrivatePreSendFailure(
        failure: AiReplyPreSendModelFailure,
        snapshot: ChatPageSnapshot
    ): Boolean {
        if (!verifyGreetingPreSendFailure(failure, snapshot)) return false
        return synchronized(lock) {
            val previous = failedRequests[failure.requestKey] ?: return@synchronized false
            if (nowMillis() < previous.second || activeMessageKey != null ||
                pending.get() || awaitingUserSend.get() ||
                pendingSendConfirmation != null || pendingNextMessageSegment != null ||
                pendingSendControl != null
            ) return@synchronized false
            failedRequests.remove(failure.requestKey)
            processedMessageKeys.remove(failure.requestKey)
            onLog("AI 私聊模型失败[VERIFIED_REARM]：原失败任务与空输入框已复核；允许新鲜 OCR 再次申请模型")
            true
        }
    }

    /** Called only after a lease-gated safe BACK accepts an unprocessed greeting deferral. */
    fun releaseDeferredGreetingModelFailure(failure: AiReplyPreSendModelFailure) {
        synchronized(lock) {
            if (activeMessageKey == failure.requestKey || pending.get() ||
                pendingSendConfirmation != null || pendingNextMessageSegment != null
            ) return
            failedRequests.remove(failure.requestKey)
            processedMessageKeys.remove(failure.requestKey)
        }
    }

    private fun updateTaskStatus(status: ReplyTaskStatus, requestGeneration: Long): Boolean {
        if (!isCurrentGeneration(requestGeneration)) return false
        val owner = synchronized(lock) { activeMessageKey to activeRequestId }
        val key = owner.first ?: return false
        val requestId = owner.second ?: return false
        val repository = replyTaskRepository ?: return true
        val record = repository.find(key) ?: return false
        if (record.requestId != requestId) return false
        if (record.status == status) return true
        return repository.updateStatusAndReadBack(record, status, nowMillis())
    }

    private fun reject(reasonCode: String): Boolean {
        onLog("AI 回复草稿未启动：$reasonCode")
        return false
    }

    /** Logging-only stable correlation label; never expose raw model free text or chat identity. */
    private fun diagnosticHash(value: String?): String =
        value?.takeIf(String::isNotBlank)?.let { fingerprint(it).take(12) } ?: "UNKNOWN"

    private fun fingerprint(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(StandardCharsets.UTF_8))
        .joinToString("") { byte -> "%02x".format(byte) }

    // Keep the existing content/version hashes and add domain-separated logical-row hashes
    // in the same durable evidence set. Older records lack the marker and cannot use wrap
    // fallback: their baseline cannot exclude an old row whose OCR line breaks changed.
    private fun logicalBaselineMarker(): String = fingerprint("SEND_BASELINE_LOGICAL_V1")

    private fun logicalBaselineHash(logicalId: String): String =
        fingerprint("SEND_BASELINE_LOGICAL_V1|$logicalId")

    private fun durableOutgoingBaselineHashes(keys: Set<String>, capturedBaseline: Boolean): Set<String> =
        keys.mapTo(LinkedHashSet()) { fingerprint(it) }.apply {
            if (capturedBaseline && keys.all { it.lastIndexOf('|') > 0 && it.substringAfterLast('|').isNotBlank() }) {
                add(logicalBaselineMarker())
                keys.forEach { add(logicalBaselineHash(it.substringBeforeLast('|'))) }
            }
        }

    private fun matchesStrictSendEvidence(
        batch: ChatMessageBatch, message: ChatMessage, pending: PendingSendConfirmation
    ): Boolean {
        if (message.contentQuality != MessageContentQuality.VERIFIED) return false
        val hasLogicalBaseline = logicalBaselineMarker() in pending.previousOutgoingKeyHashes
        if ((pending.recoveredFromLedger || pending.dispatchUncertain) && hasLogicalBaseline &&
            logicalBaselineHash(message.stableLogicalMessageId) in pending.previousOutgoingKeyHashes
        ) return false
        // Preserve the original exact-content path, including legacy journal records.
        if (fingerprint(message.content.orEmpty()) == pending.segmentContentHash) return true
        // Only a new, complete effective tail may use the conservative wrap proof.
        // A non-target presentation below it is not send evidence or a new message.
        if (!batch.hasCompleteEffectiveTail(message) ||
            ((pending.recoveredFromLedger || pending.dispatchUncertain) && !hasLogicalBaseline) ||
            pending.existingOutgoingKeys.any { it.substringBeforeLast('|') == message.stableLogicalMessageId }
        ) return false
        return matchesWrappedSendText(batch, message, pending.draft, pending.segmentContentHash)
    }

    /**
     * Send-only equality for a single-line draft displayed in several OCR line boxes.
     * This cannot distinguish a real line break from a visual one in the source app.
     * Consequently it requires exact original characters, full verified row evidence,
     * and the surrounding send transaction's independent new-row/identity/time gates.
     * No normalized text is stored or used as a message identity.
     */
    internal fun matchesWrappedSendText(
        batch: ChatMessageBatch, message: ChatMessage, expected: String, expectedHash: String
    ): Boolean {
        val raw = message.content ?: return false
        if (expected.isBlank() || expected.any { it == '\n' || it == '\r' || it == '\u2028' || it == '\u2029' } ||
            fingerprint(expected) != expectedHash ||
            message.direction != ChatMessageDirection.OUTGOING || message.type != ChatMessageType.TEXT ||
            message.directionEvidence == DirectionEvidence.AMBIGUOUS ||
            message.contentQuality != MessageContentQuality.VERIFIED ||
            batch.status != MessageReadStatus.SUCCESS || !batch.coordinateSpaceReliable || batch.truncated ||
            batch.windowSessionKey.isNullOrBlank() || batch.ocrAdmissionDeferred || !batch.ocrAttempted ||
            batch.ocrFailedTargetCount != 0 || batch.ocrAttemptedTargetCount != batch.ocrTargets.size
        ) return false
        val row = message.observationRowIndex ?: return false
        if (batch.messages.count { it.observationRowIndex == row } != 1 || message !in batch.messages ||
            !batch.hasConfirmedChatRow(message)) return false
        val target = batch.ocrTargets.singleOrNull { it.rowIndex == row } ?: return false
        val list = batch.coordinateListBounds ?: return false
        if (!target.isMessageTextTarget || target.rowBounds != message.bounds ||
            target.explicitDirectionHint != ChatMessageDirection.OUTGOING ||
            target.identityDirectionHint != ChatMessageDirection.OUTGOING ||
            message.bounds.isEmpty || list.isEmpty ||
            message.bounds.left < list.left || message.bounds.top < list.top ||
            message.bounds.right > list.right || message.bounds.bottom > list.bottom ||
            batch.ocrSampleTextByRowIndex[row] != raw
        ) return false
        val lines = batch.ocrTokensByRowIndex[row] ?: return false
        if (lines.size < 2 || batch.ocrLineCountByRowIndex[row] != lines.size) return false
        val projection = batch.ocrTextProjectionsByRowIndex[row] ?: return false
        if (projection.status != OcrTextProjectionStatus.COMPLETE || projection.text != raw ||
            projection.includedLineIndices != lines.indices.toList() || projection.excludedLineIndices.isNotEmpty()
        ) return false
        for ((index, token) in lines.withIndex()) {
            val bounds = token.lineBounds ?: return false
            if (token.lineIndex != index || token.kind != OcrContentKind.TEXT ||
                token.status != OcrTokenStatus.RECOGNIZED || token.source != OcrTokenSource.OCR_LINE ||
                token.symbolBounds != null || token.isolatedTextEvidence != null ||
                token.text.isBlank() || token.text.any { it == '\n' || it == '\r' || it == '\u2028' || it == '\u2029' } ||
                bounds.left < 0 || bounds.top < 0 || bounds.right <= bounds.left || bounds.bottom <= bounds.top ||
                (index > 0 && (lines[index - 1].lineBounds?.bottom ?: return false) > bounds.top)
            ) return false
        }
        if (lines.joinToString("\n") { it.text } != raw) return false
        // Remove only separators introduced between the independently observed line boxes.
        val joined = lines.joinToString("") { it.text }
        return joined == expected && fingerprint(joined) == expectedHash
    }

    private fun normalizeTitle(value: String?): String = value.orEmpty().trim().replace(Regex("\\s+"), " ")

    private fun ConversationContext.identityConversationMismatch(): Boolean =
        contactId.isBlank() || conversationId != "momo-direct-$contactId"

    companion object {
        private const val MAX_PROCESSED_KEYS = 256
        private const val MODEL_FAILURE_MAX_ATTEMPTS = 2
        private const val MODEL_FAILURE_RETRY_DELAY_MS = 30_000L
        private const val MIN_VERIFY_DWELL_DELAY_MS = 500
        private const val MAX_VERIFY_DWELL_DELAY_MS = 900
        private const val REPLY_TASK_REQUEST_TIMEOUT_MILLIS = 120_000L
        private const val SEND_CONFIRMATION_TIMEOUT_MILLIS = 8_000L
        private const val SEND_CONFIRMATION_MAX_CHECKS = 2
        private const val MAX_EMPTY_MODEL_RETRIES = 1
        private const val FIRST_EMPTY_MODEL_RETRY_DELAY_MS = 2_500L
        private const val SECOND_EMPTY_MODEL_RETRY_DELAY_MS = 6_000L

        private fun newDraftExecutor() = Executors.newSingleThreadExecutor(ThreadFactory { runnable ->
            Thread(runnable, "frdm-ai-model-request").apply { isDaemon = true }
        })
    }
}
