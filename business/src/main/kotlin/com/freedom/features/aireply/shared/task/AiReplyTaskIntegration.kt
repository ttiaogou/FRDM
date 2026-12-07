package com.freedom.features.aireply.shared.task

import com.freedom.core.runtime.PageObservationCoordinator
import com.freedom.core.runtime.ScheduledTask
import com.freedom.core.runtime.TaskScheduler
import com.freedom.features.aireply.receivedgreetings.ReceivedGreetingsTaskFlowController
import com.freedom.features.aireply.receivedgreetings.ports.MomoSayHiTraversalCheckpointRepository
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsPagePort
import com.freedom.features.aireply.receivedgreetings.GreetingReplySource
import com.freedom.features.aireply.domain.message.ChatMessageBatch
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.conversation.domain.contact.ContactRowIdentity
import com.freedom.features.aireply.shared.reply.AiReplyPreSendModelFailure
import com.freedom.features.aireply.shared.reply.ReplySendTransactionOutcome
import com.freedom.features.aireply.receivedgreetings.recovery.ReceivedGreetingsCheckpointVerification
import com.freedom.features.recovery.RecoveryScheduleRepository
import com.freedom.features.recovery.UnifiedRecoveryTransactionManager

/** Opaque optional composition of the existing AI task integrations. */
public class AiReplyTaskIntegration internal constructor(
    internal val receivedGreetingsPagePort: ReceivedGreetingsPagePort?,
    internal val receivedGreetingsCheckpointRepository: MomoSayHiTraversalCheckpointRepository?,
    internal val deferGreetingSendForManualReturn: () -> Boolean,
    internal val onGreetingDraftConversationObserved:
        (ChatMessageBatch, ChatPageSnapshot, ContactRowIdentity?, String, GreetingReplySource) -> Boolean,
    internal val verifyGreetingPreSendModelFailure: (AiReplyPreSendModelFailure, ChatPageSnapshot) -> Boolean,
    internal val onGreetingModelFailureDeferred: (AiReplyPreSendModelFailure) -> Unit,
    internal val greetingNoReplyCompleted: (String, String) -> Boolean,
    internal val onVerifiedGreetingEntryRouteRecheck: () -> Boolean,
    internal val onRecoveredGreetingSendTransaction:
        (ChatMessageBatch, ChatPageSnapshot, GreetingReplySource) -> ReplySendTransactionOutcome,
    private val receivedGreetingsFlowFactory: (
        AiReplyTaskLeasePort,
        TaskScheduler,
        PageObservationCoordinator,
        () -> Boolean,
        () -> Unit,
        () -> Unit,
        () -> Long
    ) -> ReceivedGreetingsTaskFlowController,
    private val receivedGreetingsVerifierFactory: (
        TaskScheduler,
        () -> String,
        () -> Long,
        () -> Boolean,
        (Long) -> Unit,
        (String) -> Unit,
        RecoveryScheduleRepository?,
        UnifiedRecoveryTransactionManager?
    ) -> ReceivedGreetingsCheckpointVerification
) {
    internal fun buildReceivedGreetingsFlow(
        ownership: AiReplyTaskLeasePort,
        scheduler: TaskScheduler,
        pageObservationCoordinator: PageObservationCoordinator,
        sessionRunStarted: () -> Boolean,
        requestFallbackCheck: () -> Unit,
        requestSnapshot: () -> Unit,
        fallbackDelayMs: () -> Long
    ): ReceivedGreetingsTaskFlowController = receivedGreetingsFlowFactory(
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
    ): ReceivedGreetingsCheckpointVerification = receivedGreetingsVerifierFactory(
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
