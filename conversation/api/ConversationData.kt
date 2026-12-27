package com.freedom.conversation.api

import android.content.Context

/** Main business consumes visit data, not reply task state or dispatch receipts. */
interface ConversationVisits {
    fun pendingVisits(
        owner: String,
        platform: String
    ): List<VisitCheckpoint>

    fun rememberVisit(visit: VisitCheckpoint): VisitCheckpoint

    fun bindVisit(
        visit: VisitCheckpoint,
        contactId: String
    ): VisitCheckpoint

    fun clearVisit(visit: VisitCheckpoint): Boolean


}

/** Message transaction owns reply and receipt operations, not list traversal checkpoints. */
interface ConversationReplies {
    /** Preserve observed appended facts without declaring a cross-session identity match. */
    fun recordAppended(scope: ConversationScope, evidence: List<MessageEvidence>)

    fun enqueue(scope: ConversationScope, taskId: String, evidence: List<MessageEvidence>, current: List<MessageEvidence>, visitId: String = taskId): Pair<ReplyTask, List<ContextMessage>>

    fun taskContext(scope: ConversationScope, taskId: String): List<ContextMessage>

    fun replyFacts(scope: ConversationScope, taskId: String): ReplyTask?

    fun unresolvedVisitReply(scope: ConversationScope, visitId: String): ReplyTask?

    fun prepare(
        scope: ConversationScope,
        taskId: String,
        segments: List<String>,
        generation: ReplyTask.Generation? = null
    ): ReplyTask

    fun rejectGeneration(
        scope: ConversationScope,
        taskId: String,
        generation: ReplyTask.Generation,
        rejectedTargetIds: List<String>
    ): ReplyTask

    fun recordSent(scope: ConversationScope, taskId: String, index: Int, dispatchId: String)

    fun recordSendUnknown(scope: ConversationScope, taskId: String, index: Int, dispatchId: String)

    fun recordNotSent(scope: ConversationScope, taskId: String, index: Int, dispatchId: String)

}

/** Passive, contact-scoped data used only by the direct conversation parent.
 * It never decides thresholds, page actions, recovery scheduling or operation authority. */
interface PrivateReplyFollowUps {
    data class Progress(
        val count: Int = 0,
        val imageSent: Boolean = false,
        val interceptionEnabled: Boolean = false,
        val imageAttempt: String? = null
    )

    fun privateReplyProgress(scope: ConversationScope): Progress
    fun savePrivateImageEvidence(scope: ConversationScope, checkpoint: String): Boolean
    fun clearPrivateImageEvidence(scope: ConversationScope, checkpoint: String): Boolean
    fun completePrivateFollowUp(scope: ConversationScope, image: Boolean, checkpoint: String? = null): Boolean
}

/** Process-owned data boundary. Incremental persistence is supplied by subsequent RT01 units. */
class ConversationData private constructor(context: Context) :
    ConversationVisits, ConversationReplies, PrivateReplyFollowUps {
    companion object {
        private var processOwner: ConversationData? = null

        @Synchronized
        fun forProcess(context: Context): ConversationData =
            processOwner ?: ConversationData(context.applicationContext).also { processOwner = it }
    }

    private fun fail(code: DataError): Nothing = throw ConversationDataException(code)

    private fun contextOf(
        past: List<MessageEvidence>,
        current: List<MessageEvidence>,
        targetIds: Set<String>
    ): List<ContextMessage> {
        var precedingText: String? = null
        var previous: MessageEvidence? = null
        val allContext = (past + current).mapIndexedNotNull { i, row ->
            // Stored background does not establish adjacency to the current window.
            if (i == past.size || previous?.observationId != row.observationId ||
                previous?.rowIndex != row.rowIndex - 1) precedingText = null
            previous = row
            row.qualifiedText()?.takeIf { row.direction != Direction.UNKNOWN }?.let { body ->
                val text = body.take(2000).let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }
                ContextMessage(row.direction, text, row.stableMessageId, precedingText).also { if (row.direction != Direction.TIME) precedingText = text }
            } ?: run { precedingText = null; null }
        }
        val background = allContext.indices.filterNot { allContext[it].stableMessageId in targetIds }
            .takeLast(30 - targetIds.size).toSet()
        return immutable(allContext.filterIndexed { i, row -> row.stableMessageId in targetIds || i in background })
    }

}
