package com.freedom.conversation.storage

import com.freedom.conversation.api.*

internal const val RETENTION_DAYS = 30
internal const val RETENTION_MS = RETENTION_DAYS * 86_400_000L
internal const val MAX_CONVERSATIONS = 512
internal const val MAX_TASKS = 1024
internal const val MAX_VISITS = 512
internal const val MAX_IDENTITIES = 8192
internal const val MAX_ROUNDS = 32
internal const val MAX_SEGMENTS = 30
internal const val MAX_BYTES = 8 * 1024 * 1024

internal data class History(
    val scope: ConversationScope,
    val firstRecordedAtMillis: Long,
    val rows: List<MessageEvidence>,
    // First row of the most recent sequence connected by proven overlap.
    val latestChainStart: String? = null,
    // Proven actionable identities not yet reserved by a reply task. No second copy of the body.
    val pendingReplyIds: List<String> = emptyList()
)

internal data class ContactIdentity(
    val platform: String,
    val contactId: String,
    val nickname: String
) {
    init {
        requireId(platform)
        requireId(nickname)
        require(contactId.matches(Regex("[A-Za-z0-9_-]{4,32}")))
    }
}

/** Confirmed complete private-chat reply facts outlive the transient reply-task/history retention.
 * Scope includes the existing platform/account/contact partition. No raw message or receipt is stored. */
internal data class PrivateReplyLedger(
    val scope: ConversationScope,
    val count: Int,
    val image: PrivateReplyFollowUps.Status = PrivateReplyFollowUps.Status.NOT_DUE,
    val interception: PrivateReplyFollowUps.Status = PrivateReplyFollowUps.Status.NOT_DUE,
    val imageAttempt: String? = null
) {
    fun progress() = PrivateReplyFollowUps.Progress(count, image, interception, imageAttempt)
}

internal data class State(
    val histories: List<History> = emptyList(),
    val tasks: List<ReplyTask> = emptyList(),
    val visits: List<VisitCheckpoint> = emptyList(),
    val identities: List<ContactIdentity> = emptyList(),
    val rounds: List<VisitRoundCheckpoint> = emptyList(),
    val privateReplies: List<PrivateReplyLedger> = emptyList()
)

internal interface ConversationStorage {
    fun load(): State

    fun save(state: State)
}
