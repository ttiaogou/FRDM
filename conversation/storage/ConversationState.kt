package com.freedom.conversation.storage

import com.freedom.conversation.api.*

internal const val RETENTION_DAYS = 30
internal const val RETENTION_MS = RETENTION_DAYS * 86_400_000L
internal const val MAX_CONVERSATIONS = 512
internal const val MAX_MESSAGES = 2000
internal const val MAX_TASKS = 1024
internal const val MAX_VISITS = 512
internal const val MAX_ROUNDS = 32
internal const val MAX_SEGMENTS = 30
internal const val MAX_BYTES = 8 * 1024 * 1024

internal class History(
    val scope: ConversationScope,
    val firstRecordedAtMillis: Long,
    val rows: List<MessageEvidence>,
    // First row of the most recent sequence connected by proven overlap.
    val latestChainStart: String? = null
)

internal data class State(
    val histories: List<History> = emptyList(),
    val tasks: List<ReplyTask> = emptyList(),
    val visits: List<VisitCheckpoint> = emptyList(),
    val rounds: List<VisitRoundCheckpoint> = emptyList()
)

internal interface ConversationStorage {
    fun load(): State

    fun save(state: State)
}
