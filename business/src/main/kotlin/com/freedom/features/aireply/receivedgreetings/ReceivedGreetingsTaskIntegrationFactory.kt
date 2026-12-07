package com.freedom.features.aireply.receivedgreetings

import com.freedom.features.aireply.receivedgreetings.observation.MomoReceivedGreetingsPageRecognizer
import com.freedom.features.aireply.receivedgreetings.observation.ReceivedGreetingsPageArrivalWatcher
import com.freedom.features.aireply.receivedgreetings.ports.MomoSayHiTraversalCheckpointRepository
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsPageArrivalStatus
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsPagePort
import com.freedom.features.aireply.shared.task.AiReplyTaskIntegration
import com.freedom.features.aireply.receivedgreetings.recovery.ReceivedGreetingsCheckpointVerification
import com.freedom.features.aireply.receivedgreetings.recovery.ReceivedGreetingsCheckpointEvidence
import com.freedom.features.aireply.receivedgreetings.recovery.ReceivedGreetingsRecoveryRouteAdapter
import com.freedom.features.recovery.RecoveryScheduleRepository
import com.freedom.features.recovery.UnifiedRecoveryTransactionManager
import com.freedom.features.aireply.receivedgreetings.GreetingReplySource
import com.freedom.features.aireply.domain.message.ChatMessageBatch
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.conversation.domain.contact.ContactRowIdentity
import com.freedom.features.aireply.shared.reply.AiReplyPreSendModelFailure
import com.freedom.features.aireply.shared.reply.ReplySendTransactionOutcome

/** Creates the received-greetings integration without exposing its internal flow/controller types. */
public fun createReceivedGreetingsTaskIntegration(
    pagePort: ReceivedGreetingsPagePort?,
    checkpointRepository: MomoSayHiTraversalCheckpointRepository?,
    deferGreetingSendForManualReturn: () -> Boolean,
    onGreetingDraftConversationObserved:
        (ChatMessageBatch, ChatPageSnapshot, ContactRowIdentity?, String, GreetingReplySource) -> Boolean,
    verifyGreetingPreSendModelFailure: (AiReplyPreSendModelFailure, ChatPageSnapshot) -> Boolean,
    onGreetingModelFailureDeferred: (AiReplyPreSendModelFailure) -> Unit,
    greetingNoReplyCompleted: (String, String) -> Boolean,
    onVerifiedGreetingEntryRouteRecheck: () -> Boolean,
    onRecoveredGreetingSendTransaction:
        (ChatMessageBatch, ChatPageSnapshot, GreetingReplySource) -> ReplySendTransactionOutcome
): AiReplyTaskIntegration = AiReplyTaskIntegration(
    loadTaskRecoveryCheckpoint = { checkpointRepository?.load()?.let(::ReceivedGreetingsCheckpointEvidence) },
    recoveryRoute = ReceivedGreetingsRecoveryRouteAdapter { pagePort?.persistReceivedGreetingsCheckpoint() },
    deferGreetingSendForManualReturn = deferGreetingSendForManualReturn,
    onGreetingDraftConversationObserved = { batch, snapshot, identity, visitToken, rowKeyHash, contactId ->
        onGreetingDraftConversationObserved(batch, snapshot, identity, visitToken, GreetingReplySource(rowKeyHash, contactId))
    },
    verifyGreetingPreSendModelFailure = verifyGreetingPreSendModelFailure,
    onGreetingModelFailureDeferred = onGreetingModelFailureDeferred,
    greetingNoReplyCompleted = greetingNoReplyCompleted,
    onVerifiedGreetingEntryRouteRecheck = onVerifiedGreetingEntryRouteRecheck,
    onRecoveredGreetingSendTransaction = { batch, snapshot, rowKeyHash, contactId ->
        onRecoveredGreetingSendTransaction(batch, snapshot, GreetingReplySource(rowKeyHash, contactId))
    },
    receivedGreetingsVerifierFactory = { scheduler, targetPackage, currentRunGeneration,
                                         shouldObserveReadOnly, scheduleFullInspection, onLog,
                                         scheduleRepository, recoveryTransactionManager ->
        lateinit var verifier: ReceivedGreetingsCheckpointVerification
        verifier = ReceivedGreetingsCheckpointVerification(
            scheduler = scheduler,
            targetPackage = targetPackage,
            currentRunGeneration = currentRunGeneration,
            onReadOnlyObservation = {
                if (shouldObserveReadOnly() && verifier.taskCheckpoint != null) {
                    scheduleFullInspection(0L)
                }
            },
            onLog = onLog,
            scheduleRepository = scheduleRepository,
            recoveryTransactionManager = recoveryTransactionManager
        )
        verifier
    },
    receivedGreetingsFlowFactory = { ownership, scheduler, pageObservationCoordinator, sessionRunStarted,
     requestFallbackCheck, requestSnapshot, fallbackDelayMs ->
    lateinit var flow: ReceivedGreetingsTaskFlowController
    flow = ReceivedGreetingsTaskFlowController(
        ownership = ownership,
        pagePort = pagePort,
        pageRecognizer = MomoReceivedGreetingsPageRecognizer {
            if (!sessionRunStarted() || !flow.supportsWorkflow()) {
                ReceivedGreetingsPageArrivalStatus.WAITING_FOR_USER_NAVIGATION
            } else {
                flow.observeManuallyOpenedPage()
            }
        },
        pageArrivalWatcher = ReceivedGreetingsPageArrivalWatcher(
            scheduleReadOnlyObservation = pageObservationCoordinator::scheduleReadOnlyObservation,
            onFallbackCheckRequested = requestFallbackCheck,
            onSnapshotRequested = requestSnapshot,
            retryDelayMs = 350L,
            maxStabilityRetries = 8,
            fallbackDelayMs = fallbackDelayMs
        )
    )
    flow
    }
)
