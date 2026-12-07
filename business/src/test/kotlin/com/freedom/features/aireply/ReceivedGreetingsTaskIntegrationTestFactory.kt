package com.freedom.features.aireply

import com.freedom.features.aireply.domain.message.ChatMessageBatch
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.aireply.receivedgreetings.GreetingReplySource
import com.freedom.features.aireply.receivedgreetings.ports.MomoSayHiTraversalCheckpointRepository
import com.freedom.features.aireply.receivedgreetings.ports.ReceivedGreetingsPagePort
import com.freedom.features.aireply.receivedgreetings.createReceivedGreetingsTaskIntegration
import com.freedom.features.aireply.shared.reply.AiReplyPreSendModelFailure
import com.freedom.features.aireply.shared.reply.ReplySendTransactionOutcome
import com.freedom.features.aireply.shared.reply.SendConfirmationResult
import com.freedom.features.conversation.domain.contact.ContactRowIdentity

/** Explicit fail-closed callbacks for tests that exercise the task flow without callback behavior. */
internal fun createTestReceivedGreetingsTaskIntegration(
    pagePort: ReceivedGreetingsPagePort?,
    checkpointRepository: MomoSayHiTraversalCheckpointRepository?,
    deferGreetingSendForManualReturn: () -> Boolean = { false },
    onGreetingDraftConversationObserved:
        (ChatMessageBatch, ChatPageSnapshot, ContactRowIdentity?, String, GreetingReplySource) -> Boolean =
        { _, _, _, _, _ -> false },
    verifyGreetingPreSendModelFailure: (AiReplyPreSendModelFailure, ChatPageSnapshot) -> Boolean = { _, _ -> false },
    onGreetingModelFailureDeferred: (AiReplyPreSendModelFailure) -> Unit = {},
    greetingNoReplyCompleted: (String, String) -> Boolean = { _, _ -> false },
    onVerifiedGreetingEntryRouteRecheck: () -> Boolean = { false },
    onRecoveredGreetingSendTransaction:
        (ChatMessageBatch, ChatPageSnapshot, GreetingReplySource) -> ReplySendTransactionOutcome =
        { _, _, _ -> ReplySendTransactionOutcome(SendConfirmationResult.NOT_PENDING) }
) = createReceivedGreetingsTaskIntegration(
    pagePort = pagePort,
    checkpointRepository = checkpointRepository,
    deferGreetingSendForManualReturn = deferGreetingSendForManualReturn,
    onGreetingDraftConversationObserved = onGreetingDraftConversationObserved,
    verifyGreetingPreSendModelFailure = verifyGreetingPreSendModelFailure,
    onGreetingModelFailureDeferred = onGreetingModelFailureDeferred,
    greetingNoReplyCompleted = greetingNoReplyCompleted,
    onVerifiedGreetingEntryRouteRecheck = onVerifiedGreetingEntryRouteRecheck,
    onRecoveredGreetingSendTransaction = onRecoveredGreetingSendTransaction
)
