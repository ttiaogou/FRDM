package com.freedom.conversation.api

import android.content.Context
import com.freedom.conversation.storage.*
import com.freedom.observation.api.Observation
import com.freedom.observation.event.ObservationCorrelation
import com.freedom.observation.event.ObservationRecord
import com.freedom.observation.event.ObservationResult
import java.util.UUID

/** Main business consumes visit and contact-identity data, not reply task state or dispatch receipts. */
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

    fun clearVisit(visit: VisitCheckpoint, completed: Boolean = false): Boolean

    /** Exact nickname lookup; missing or multiple IDs do not identify a contact. */
    fun lookupContactId(platform: String, nickname: String): String?

    /** Record only a newly captured platform ID, not an inferred nickname match. */
    fun rememberIdentity(platform: String, nickname: String, contactId: String)
}

/** Optional durable round progress for a caller of the existing visit data owner.
 * The caller owns the payload and completion policy. Storage only supplies CAS and atomic visit retirement. */
interface VisitRounds : ConversationVisits {
    fun roundCheckpoint(owner: String, platform: String): VisitRoundCheckpoint?

    fun commitRound(
        expected: VisitRoundCheckpoint?,
        next: VisitRoundCheckpoint?,
        completedVisit: VisitCheckpoint? = null
    ): Boolean
}

/** Compatibility digest for checkpoints written before target-basis separation. */
internal fun legacyContinuationProjection(rows: List<MessageEvidence>): String =
    hashText(rows.joinToString("|") {
        val text = it.qualifiedText()
        listOf(hashText(it.stableMessageId.orEmpty()), it.contentRevision, it.direction.name,
            text?.let(::hashText) ?: "-", if (text == null) "-" else it.projectionCoverage.name).joinToString(":")
    })

internal fun draftTargetProjection(rows: List<MessageEvidence>): String =
    hashText("draft-targets-v1|" + legacyContinuationProjection(rows))

/** Message transaction owns reply and receipt operations, not list traversal checkpoints. */
interface ConversationReplies {
    fun reconcileLatest(
        scope: ConversationScope,
        evidence: List<MessageEvidence>,
        replyRowIndices: Set<Int>? = null,
        replyRequested: Boolean = false,
        admitted: LatestObservation? = null,
        replyTaskId: String? = null
    ): LatestObservation?

    fun enqueue(request: ReplyRequest, continuedTaskId: String? = null): ReplyTask

    fun hasPendingReply(scope: ConversationScope, taskId: String): Boolean

    /** Revalidate the frozen draft against the owner's ordered admitted history.
     * This is evidence only; it conveys no page or send permission. */
    fun draftBasis(scope: ConversationScope, taskId: String, boundary: SendBaseline): String?

    fun task(
        scope: ConversationScope,
        taskId: String
    ): ReplyTask?

    fun unknownTasks(scope: ConversationScope): List<ReplyTask>

    fun claim(
        scope: ConversationScope,
        taskId: String
    ): ClaimResult

    fun resumeKnownFailure(
        scope: ConversationScope,
        taskId: String,
        previousClaimId: String
    ): ClaimResult

    fun prepare(
        scope: ConversationScope,
        taskId: String,
        claimId: String,
        segments: List<String>,
        baseline: SendBaseline? = null,
        projection: String? = null,
        generation: ReplyTask.Generation? = null
    ): ReplyTask

    fun rejectGeneration(
        scope: ConversationScope,
        taskId: String,
        claimId: String,
        generation: ReplyTask.Generation,
        rejectedTargetIds: List<String>
    ): ReplyTask

    fun recordInputProgress(
        scope: ConversationScope,
        taskId: String,
        claimId: String,
        index: Int,
        confirmedPrefix: Int
    ): ReplyTask

    fun reserveDispatch(
        scope: ConversationScope,
        taskId: String,
        claimId: String,
        index: Int,
        text: String,
        dispatchId: String,
        baseline: SendBaseline? = null
    ): DispatchTicket

    fun confirm(
        ticket: DispatchTicket,
        receipt: SendReceipt,
        continuation: SendBaseline? = null,
        projection: String? = null
    ): ReplyTask

    fun unresolvedDispatch(
        scope: ConversationScope,
        taskId: String
    ): DispatchTicket?

    fun confirmNotDispatched(
        ticket: DispatchTicket,
        cooldownUntilMillis: Long = 0
    ): ReplyTask

    fun failBeforeDispatch(
        scope: ConversationScope,
        taskId: String,
        claimId: String,
        cooldownUntilMillis: Long = 0
    ): ReplyTask
}

/** Passive, contact-scoped data used only by the direct conversation parent.
 * It never decides thresholds, page actions, recovery scheduling or operation authority. */
interface PrivateReplyFollowUps {
    enum class Status { NOT_DUE, PENDING, COMPLETED }
    data class Progress(
        val count: Int = 0,
        val image: Status = Status.NOT_DUE,
        val interception: Status = Status.NOT_DUE,
        val imageAttempt: String? = null,
        // Only durable unknown private text sends require post-termination read-only recovery.
        val unresolvedTextTaskIds: Set<String> = emptySet()
    )

    fun privateReplyProgress(scope: ConversationScope): Progress
    fun armPrivateFollowUps(scope: ConversationScope, imageDue: Boolean, interceptionDue: Boolean): Progress
    /** Withdraw only requested pending work. Never erase a possible image dispatch. */
    fun withdrawPrivateFollowUps(scope: ConversationScope, image: Boolean, interception: Boolean): Progress
    fun reservePrivateImage(scope: ConversationScope, checkpoint: String): Boolean
    fun releasePrivateImage(scope: ConversationScope, checkpoint: String): Boolean
    fun completePrivateFollowUp(scope: ConversationScope, image: Boolean, checkpoint: String? = null): Boolean
}

/** Process-owned data boundary, synchronous worker-thread calls.
 * No autonomous scheduler, page access, model request, or authorization of sending. */
class ConversationData internal constructor(
    private val storage: ConversationStorage,
    private val clock: () -> Long,
    private val observation: Observation? = null
) : VisitRounds, ConversationReplies, PrivateReplyFollowUps {
    private constructor(context: Context, observation: Observation?) :
        this(EncryptedConversationStorage(context.applicationContext), System::currentTimeMillis, observation)

    companion object {
        private var processOwner: ConversationData? = null

        @Synchronized
        fun forProcess(context: Context, observation: Observation? = null): ConversationData =
            processOwner ?: ConversationData(context, observation).also { processOwner = it }
    }

    private val lock = Any()
    private var loaded: State? = null
    private fun fact(
        value: DataFactKind,
        taskId: String? = null,
        dispatchId: String? = null
    ) {
        observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromStorage(
                kind = value.name,
                correlation = ObservationCorrelation(taskId = taskId?.let(::hashText), actionId = dispatchId?.let(::hashText)),
                faultConfirmed = value == DataFactKind.STORAGE_FAILED
            ), occurredAtNanos = System.nanoTime())
        } }
    }

    private fun fail(code: DataError): Nothing = throw ConversationDataException(code)

    private fun now() = clock().also { require(it > 0) }

    private fun elapsed(
        now: Long,
        then: Long
    ) = now >= then && now - then >= RETENTION_MS

    private fun persist(next: State, taskId: String? = null) {
        if (next.histories.size > MAX_CONVERSATIONS ||
            next.histories.sumOf { it.rows.size } > MAX_MESSAGES ||
            next.tasks.size > MAX_TASKS ||
            next.visits.size > MAX_VISITS || next.rounds.size > MAX_ROUNDS ||
            next.identities.size > MAX_IDENTITIES || next.privateReplies.size > MAX_IDENTITIES
        ) {
            fact(DataFactKind.CAPACITY_REACHED, taskId);
            fail(DataError.CAPACITY)
        }
        try {
            storage.save(next)
        } catch (e: ConversationDataException) {
            loaded = null
            fact(if (e.code == DataError.CAPACITY) DataFactKind.CAPACITY_REACHED else DataFactKind.STORAGE_FAILED, taskId)
            throw e
        } catch (_: Exception) {
            loaded = null // outcome may be unknown; reload actual disk on next access
            fact(DataFactKind.STORAGE_FAILED, taskId);
            fail(DataError.STORAGE_FAILED)
        }
        loaded = next
    }

    private fun state(at: Long): State {
        val existing = loaded ?: run {
            val restored = try {
                storage.load()
            } catch (_: Exception) {
                fact(DataFactKind.STORAGE_FAILED);
                fail(DataError.STORAGE_FAILED)
            }
            // A crash after a write-ahead reservation leaves SEND_UNKNOWN intact. Only proven
            // non-dispatched executing tasks become FAILED; there is no automatic replay.
            val recovered = restored.tasks.map { t ->
                if (t.state == TaskState.EXECUTING) change(t, TaskState.FAILED, at) else t
            }
            if (recovered.zip(restored.tasks).any { (a, b) -> a !== b }) {
                persist(restored.copy(tasks = recovered))
                observation?.let { archive -> runCatching {
                    recovered.zip(restored.tasks).forEach { (next, prior) ->
                        if (next !== prior) archive.submit(ObservationRecord.fromStorage("TASK_FAILED",
                            ObservationCorrelation(taskId = hashText(next.request.taskId)), false).copy(
                            eventType = "RECOVERY_RESULT", result = ObservationResult.SUCCESS,
                            reason = "PERSISTED_EXECUTION_RECONCILED", stage = "STORAGE_RELOAD",
                            attributes = mapOf("original_stage" to prior.state.name, "recovery_target" to "DURABLE_CHECKPOINT",
                                "checkpoint_state" to next.state.name, "recovery_outcome" to "STATE_RECONCILED")),
                            occurredAtNanos = System.nanoTime())
                    }
                } }
            } else loaded = restored
            checkNotNull(loaded)
        }
        val histories = existing.histories.filterNot { elapsed(at, it.firstRecordedAtMillis) }
        // Unresolved sends and unfinished partially sent tasks must outlive history expiry.
        val tasks = existing.tasks.filterNot { t ->
            (
                t.state == TaskState.COMPLETED || t.state == TaskState.INTERCEPTED ||
                    t.state == TaskState.PENDING ||
                    t.state == TaskState.FAILED &&
                    t.segments.none { it.state == SegmentState.CONFIRMED }
            ) &&
                elapsed(at, t.updatedAtMillis) &&
                existing.visits.none { visit ->
                    visit.platform == t.request.scope.platform && visit.contactId == t.request.scope.contactId &&
                        t.request.scope.accountId == ConversationScope.LOCAL_PARTITION &&
                        (visit.replyTaskId ?: visit.taskId) == t.request.taskId
                }
        }
        if (histories.size != existing.histories.size || tasks.size != existing.tasks.size) {
            persist(existing.copy(histories = histories, tasks = tasks));
            fact(DataFactKind.HISTORY_EXPIRED)
            val expired = existing.histories.filter { it !in histories && it.pendingReplyIds.isNotEmpty() }
            existing.visits.filter { visit -> expired.any {
                visit.contactId != null && it.scope == ConversationScope(visit.platform, visit.contactId)
            } }.forEach { fact(DataFactKind.HISTORY_EXPIRED, it.taskId) }
        }
        return checkNotNull(loaded)
    }

    /** The data owner stores opaque visit evidence; the caller alone decides traversal/recovery.
     * No visit expires merely because the program restarts or history is cleaned. */
    override fun pendingVisits(
        owner: String,
        platform: String
    ): List<VisitCheckpoint> =
        synchronized(lock) {
            listOf(owner, platform).forEach(::requireId)
            immutable(state(now()).visits.filter { it.owner == owner && it.platform == platform })
        }

    /** Commit the intent before a caller authorizes navigation. Idempotent on the exact checkpoint. */
    override fun rememberVisit(visit: VisitCheckpoint): VisitCheckpoint =
        synchronized(lock) {
            val s = state(now())
            val old = s.visits.singleOrNull { it.sameKey(visit) }
            if (old != null) {
                if (old != visit) fail(DataError.CONFLICT)
                return@synchronized old
            }
            if (visit.contactId != null || visit.replyTaskId != null) fail(DataError.INVALID_EVIDENCE)
            persist(s.copy(visits = s.visits + visit), visit.taskId)
            visit
        }

    /** A previously verified binding cannot be replaced by another person's profile. */
    override fun bindVisit(
        visit: VisitCheckpoint,
        contactId: String
    ): VisitCheckpoint =
        synchronized(lock) {
            requireId(contactId)
            val s = state(now())
            val old = s.visits.singleOrNull { it.sameKey(visit) } ?: fail(DataError.NOT_FOUND)
            if (old.copy(contactId = visit.contactId, replyTaskId = visit.replyTaskId,
                ownsContinuedReply = visit.ownsContinuedReply) != visit ||
                old.contactId != null &&
                old.contactId != contactId
            ) fail(DataError.CONFLICT)
            if (old.contactId == contactId) return@synchronized old
            val next = old.copy(contactId = contactId)
            persist(s.copy(visits = s.visits.map { if (it === old) next else it }), visit.taskId)
            next
        }

    /** A completed batch may retain the visit for the next batch. An absent
     * locator cannot retire a visit that still owns proved unclaimed replies.
     * Report that retirement as deferred; ordinary empty locator cleanup is unchanged. */
    override fun clearVisit(visit: VisitCheckpoint, completed: Boolean): Boolean =
        synchronized(lock) {
            val s = state(now())
            val old = s.visits.singleOrNull { it.sameKey(visit) } ?: return@synchronized true
            if (old != visit) return@synchronized false
            val scope = old.contactId?.let { ConversationScope(old.platform, it) }
            if (old.owner == "private-messages" && scope != null &&
                s.privateReplies.any { it.scope == scope && it.interception == PrivateReplyFollowUps.Status.COMPLETED }) {
                val closed = retireInterceptedPrivateWork(s, scope, now())
                if (closed != s) persist(closed, visit.taskId)
                return@synchronized closed.visits.none { it.sameKey(old) }
            }
            // A missing list locator is not proof that a write-ahead send
            // or an admitted saved draft has ceased to belong to this visit.
            val task = scope?.let { actualScope -> s.tasks.singleOrNull {
                it.request.scope == actualScope && it.request.taskId == (old.replyTaskId ?: old.taskId)
            } }
            if (task != null && (task.state == TaskState.SEND_UNKNOWN || recoverableDraft(s, task)))
                return@synchronized false
            if (pendingFor(s, old)) return@synchronized completed
            persist(s.copy(visits = s.visits.filterNot { it === old }), visit.taskId)
            true
        }

    override fun lookupContactId(platform: String, nickname: String): String? =
        synchronized(lock) {
            requireId(platform)
            requireId(nickname)
            state(now()).identities.singleOrNull {
                it.platform == platform && it.nickname == nickname
            }?.contactId
        }

    override fun rememberIdentity(platform: String, nickname: String, contactId: String) {
        synchronized(lock) {
            val identity = ContactIdentity(platform, contactId, nickname)
            val s = state(now())
            val old = s.identities.singleOrNull { it.platform == platform && it.contactId == contactId }
            if (old == identity) return
            // One current nickname per verified ID; distinct IDs may share a nickname.
            // This record is independent of history expiry and visit cleanup.
            persist(s.copy(identities = s.identities.filterNot { it === old } + identity))
        }
    }

    override fun roundCheckpoint(owner: String, platform: String): VisitRoundCheckpoint? =
        synchronized(lock) {
            listOf(owner, platform).forEach(::requireId)
            state(now()).rounds.singleOrNull { it.owner == owner && it.platform == platform }
        }

    /** A reply result and its round accounting are committed before the obligation disappears.
     * A lost acknowledgement can retry the same exact write without duplicating a count.
     * No business phase, filter or count policy is interpreted here. */
    override fun commitRound(
        expected: VisitRoundCheckpoint?,
        next: VisitRoundCheckpoint?,
        completedVisit: VisitCheckpoint?
    ): Boolean = synchronized(lock) {
        val scope = expected ?: next ?: return@synchronized false
        if (next != null && (!next.sameScope(scope) || next.roundId != scope.roundId)) return@synchronized false
        if (completedVisit != null && (expected == null || next == null ||
                completedVisit.owner != scope.owner || completedVisit.platform != scope.platform))
            return@synchronized false
        val s = state(now())
        val old = s.rounds.singleOrNull { it.sameScope(scope) }
        val visit = completedVisit?.let { requested -> s.visits.singleOrNull { it.sameKey(requested) } }
        if (old == next && (completedVisit == null || visit == null)) return@synchronized true
        if (old != expected && old != next) return@synchronized false
        if (completedVisit != null) {
            if (visit != completedVisit) return@synchronized false
            val contact = visit?.contactId ?: return@synchronized false
            val task = s.tasks.singleOrNull {
                it.request.scope == ConversationScope(scope.platform, contact) &&
                    it.request.taskId == (visit.replyTaskId ?: visit.taskId)
            } ?: return@synchronized false
            if (task.state != TaskState.COMPLETED) return@synchronized false
        }
        val keepVisit = visit != null && pendingFor(s, visit)
        if (old == next && keepVisit) return@synchronized true
        persist(s.copy(
            rounds = s.rounds.filterNot { it.sameScope(scope) } + listOfNotNull(next),
            visits = if (visit == null || keepVisit) s.visits else s.visits.filterNot { it === visit }
        ), completedVisit?.taskId)
        true
    }

    /** Sole message intake. Match only within the verified latest conversation;
     * caller supplies observed rows, never permanent message IDs or guessed time order. */
    override fun reconcileLatest(
        scope: ConversationScope,
        evidence: List<MessageEvidence>,
        replyRowIndices: Set<Int>?,
        replyRequested: Boolean,
        admitted: LatestObservation?,
        replyTaskId: String?
    ): LatestObservation? =
        synchronized(lock) {
            val at = now();
            val s = state(at)
            if (evidence.size > MAX_MESSAGES) fail(DataError.CAPACITY)
            if (evidence.map { it.observationId }.distinct().size > 1 ||
                evidence.map { it.rowIndex }.distinct().size != evidence.size
            ) fail(DataError.INVALID_EVIDENCE)
            if (evidence.any { it.stableMessageId != null || it.direction == Direction.UNKNOWN })
                return@synchronized null
            val current = evidence.sortedBy { it.rowIndex }
            val requested = current.filter { it.rowIndex in replyRowIndices.orEmpty() }
            if (replyRowIndices != null && (!replyRequested || requested.size != replyRowIndices.size ||
                    requested.any { it.direction != Direction.INCOMING || it.kind == Kind.SYSTEM }))
                return@synchronized null
            val saved = s.histories.singleOrNull { it.scope == scope }
            val history = saved?.rows.orEmpty()
            val scopedTasks = s.tasks.filter { it.request.scope == scope }
            val reserved = scopedTasks.flatMap { it.reservedTargets }
            val reservedIds = reserved.mapTo(HashSet()) { it.messageId }
            val pending = saved?.pendingReplyIds.orEmpty()
            val liveTask = scopedTasks.any {
                it.state in setOf(TaskState.PENDING, TaskState.EXECUTING, TaskState.SEND_UNKNOWN) ||
                    it.state == TaskState.FAILED && it.segments.any { segment -> segment.state == SegmentState.PREPARED }
            }
            // A read-only current fact does not require durable occurrence identities.
            // Null range remains unknown; it is never proof of no reply.
            val currentOnly = replyRequested && pending.isEmpty() && !liveTask &&
                (replyRowIndices == null || requested.all { it.nonReplyMedia })
            if (current.isEmpty()) return@synchronized if (currentOnly || history.isEmpty() && !replyRequested)
                LatestObservation(emptyList(), lazyOf(emptyList()), history.isNotEmpty()) else null

            val chain = saved
                ?.latestChainStart
                ?.let { id ->
                    history.drop(history.indexOfFirst { it.stableMessageId == id }.also { check(it >= 0) })
                }.orEmpty()
            // Legacy snapshots have no chain: only the latest independently ordered batch is usable.
            // Observation time selects a legacy batch, never a message's send order.
            val batch = chain.lastOrNull()?.observationId ?: history.maxOfOrNull { it.observedAtMillis }?.let { newest ->
                history
                    .filter { it.observedAtMillis == newest }
                    .map { it.observationId }
                    .distinct()
                    .singleOrNull()
            }
            val previous = (chain.ifEmpty { history })
                .filter { it.observationId == batch && it.stableMessageId != null }
                .sortedBy { it.rowIndex }
            val orderedHistory = chain.ifEmpty { previous }

            fun exact(
                a: MessageEvidence,
                b: MessageEvidence
            ) = a.direction == b.direction && a.kind == b.kind && a.contentRevision == b.contentRevision

            fun anchor(
                a: MessageEvidence,
                b: MessageEvidence
            ) = exact(a, b) &&
                a.rawText?.isNotBlank() == true &&
                a.kind in setOf(Kind.TEXT, Kind.EMOJI) &&
                (
                    a.quality == Quality.VERIFIED &&
                        b.quality == Quality.VERIFIED ||
                        a.kind == Kind.EMOJI &&
                        a.quality == Quality.NOT_TEXT && b.quality == Quality.NOT_TEXT ||
                        a.qualifiedText()?.let { it == b.qualifiedText() } == true
                )

            // A continuation may consume its already admitted data only when the
            // stored latest chain and the actual fresh ordered evidence agree.
            // With equal lengths, a different full-tail alignment must end at
            // an earlier occurrence of the last row. A unique exact last row
            // and an actual anchor therefore prove the original alignment
            // without enumerating historical offsets or assigning any new IDs.
            if (admitted != null && !replyRequested && chain.isNotEmpty() &&
                previous.size == current.size && admitted.rows.size == current.size &&
                previous.zip(admitted.rows).all { (stored, accepted) ->
                    stored.stableMessageId != null && stored.stableMessageId == accepted.stableMessageId &&
                        exact(stored, accepted) && stored.rawText == accepted.rawText &&
                        stored.textProjection == accepted.textProjection &&
                        stored.quality == accepted.quality && stored.projectionCoverage == accepted.projectionCoverage &&
                        stored.projectionConfidence == accepted.projectionConfidence
                } &&
                admitted.rows.zip(current).all { (accepted, fresh) ->
                    exact(accepted, fresh) &&
                        accepted.directionEvidence == fresh.directionEvidence &&
                        accepted.rawText == fresh.rawText && !fresh.rawText.isNullOrBlank() &&
                        accepted.textProjection == fresh.textProjection &&
                        accepted.quality == fresh.quality &&
                        accepted.projectionCoverage == fresh.projectionCoverage &&
                        accepted.projectionConfidence == fresh.projectionConfidence &&
                        (fresh.kind == Kind.TEXT && fresh.qualifiedText() != null ||
                            fresh.kind == Kind.EMOJI && fresh.quality == Quality.NOT_TEXT)
                } &&
                current.dropLast(1).none { exact(previous.last(), it) } &&
                previous.zip(current).any { (stored, fresh) -> anchor(stored, fresh) }
            ) {
                // Row indexes are observation-local, not durable identity. If
                // an unrelated prefix shifts the slots, preserve the original
                // identities but return the current row metadata to the caller.
                val rows = admitted.rows.zip(current).map { (accepted, fresh) ->
                    if (accepted.rowIndex == fresh.rowIndex) accepted
                    else fresh.withLocalIdentity(checkNotNull(accepted.stableMessageId))
                }
                return@synchronized LatestObservation(rows, admitted.contextProjection, true, reused = true)
            }

            // The caller selects the fresh range from the current authorized snapshot.
            val rangeStart = current.indexOfFirst { it.rowIndex in replyRowIndices.orEmpty() }
                .takeIf { it >= 0 } ?: current.size
            // Each offset represents one alignment, not a separate match per pair of rows.
            // The previous latest tail must be present in the fresh latest view.
            val matches = mutableListOf<Triple<Int, Int, Int>>()
            for (offset in -previous.lastIndex..current.lastIndex) {
                val old = maxOf(0, -offset);
                val fresh = maxOf(0, offset)
                val count = previous.size - old
                if (count <= 0 || count > current.size - fresh) continue

                fun anchored(i: Int) = anchor(previous[old + i], current[fresh + i])
                if ((0 until count).any(::anchored) &&
                    (0 until count).all { i ->
                        val a = previous[old + i];
                        val b = current[fresh + i]
                        exact(a, b) ||
                            i > 0 &&
                            i + 1 < count &&
                            a.direction == b.direction &&
                            (
                                a.kind == Kind.TEXT && b.kind == Kind.TEXT ||
                                    a.kind == Kind.TEXT && b.kind == Kind.UNKNOWN && b.qualifiedText() == null ||
                                    b.kind == Kind.TEXT && a.kind == Kind.UNKNOWN && a.qualifiedText() == null
                            ) &&
                            anchored(i - 1) &&
                            anchored(i + 1)
                    }
                ) matches += Triple(old, fresh, count)
            }
            // Alignment reuses identities; it never selects the fresh reply range.
            val overlap = matches.filter { (_, fresh, _) -> fresh <= rangeStart }.singleOrNull()?.takeUnless { (old, fresh, _) ->
                // Pure memory may have missed an insertion before the matched tail.
                // When no task owns these identities, the visible order takes precedence.
                replyRequested && reserved.isEmpty() && pending.isEmpty() && !liveTask && fresh > 0 &&
                    orderedHistory.takeWhile { it.stableMessageId != previous[old].stableMessageId }
                        .takeLast(fresh).let { prefix ->
                            prefix.size != fresh || !prefix.zip(current.take(fresh)).all { (a, b) -> exact(a, b) }
                        }
            }
            val mapped = when {
                overlap != null -> {
                    val (old, fresh, count) = overlap
                    current.drop(fresh).mapIndexed { i, row ->
                        row.withLocalIdentity(
                            if (i < count) checkNotNull(previous[old + i].stableMessageId)
                            else "local-" + UUID.randomUUID()
                        )
                    }
                }
                history.isEmpty() && (!replyRequested || scopedTasks.isEmpty()) ->
                    current.map { it.withLocalIdentity("local-" + UUID.randomUUID()) }
                replyRequested && pending.isEmpty() && !liveTask -> {
                    // Reuse the detached-chain path when chat memory cannot align.
                    // Matching a reserved revision is ambiguity, not proof of the same occurrence.
                    // Do not create a new identity while that actual task association is unproved.
                    val conflict = current.indexOfLast { row ->
                        history.any { it.stableMessageId in reservedIds && exact(it, row) } ||
                            row.direction == Direction.INCOMING && reserved.any { it.revision == row.contentRevision }
                    }
                    val detached = current.drop(conflict + 1)
                    if (conflict >= rangeStart || detached.isEmpty()) {
                        // Accept current facts even when a durable task association is ambiguous.
                        // No new IDs, pending obligations or send baseline may be invented.
                        return@synchronized LatestObservation(current, lazyOf(emptyList()), history.isNotEmpty())
                    }
                    detached.map { it.withLocalIdentity("local-" + UUID.randomUUID()) }
                }
                else -> return@synchronized null
            }
            val past = if (overlap != null) orderedHistory.takeWhile { it.stableMessageId != mapped.first().stableMessageId }
            else emptyList()
            val linked = past + mapped
            val trackNew = scopedTasks.any {
                it.request.replyTargets.isNotEmpty() &&
                    (it.state in setOf(TaskState.EXECUTING, TaskState.SEND_UNKNOWN) ||
                        replyRequested && it.request.taskId == replyTaskId && it.state == TaskState.PENDING ||
                        it.state == TaskState.FAILED && it.segments.any { segment -> segment.state == SegmentState.PREPARED })
            }
            val selected = when {
                replyRowIndices != null -> requested
                trackNew && overlap != null && overlap.second + overlap.third < current.size ->
                    current.drop(overlap.second + overlap.third).filter {
                        it.direction == Direction.INCOMING && it.kind != Kind.SYSTEM
                    }
                else -> emptyList()
            }
            val selectedIndices = selected.mapTo(HashSet()) { it.rowIndex }
            val selectedRows = mapped.filter { it.rowIndex in selectedIndices }
            val mediaIds = linked.filter { it.nonReplyMedia }.mapNotNullTo(HashSet()) { it.stableMessageId }
            val pendingIds = (saved?.pendingReplyIds.orEmpty() + selectedRows.mapNotNull { it.stableMessageId })
                .distinct().filterNot { it in reservedIds || it in mediaIds }
            val candidates = if (!replyRequested) emptyList() else {
                val pendingSet = pendingIds.toHashSet()
                val available = linked.filter { it.stableMessageId in pendingSet }
                val own = scopedTasks.singleOrNull { it.request.taskId == replyTaskId && it.state == TaskState.PENDING }
                val selectedIds = selectedRows.mapNotNullTo(HashSet()) { it.stableMessageId }
                val alias = scopedTasks.filter { task -> task.reservedTargets.any { it.messageId in selectedIds } }
                    .singleOrNull()
                when {
                    own != null -> linked.filter { row -> own.request.replyTargets.any { it.messageId == row.stableMessageId } }
                    available.any { it.qualifiedText() != null } -> linked.filter {
                        it.stableMessageId in pendingSet || it.stableMessageId in selectedIds && it.nonReplyMedia
                    }
                    alias != null && alias.reservedTargets.isNotEmpty() && alias.reservedTargets.all { target ->
                        linked.any { it.stableMessageId == target.messageId && it.qualifiedText() != null }
                    } -> linked.filter { row -> alias.reservedTargets.any { it.messageId == row.stableMessageId } }
                    else -> linked.filter { it.stableMessageId in pendingSet || it.stableMessageId in selectedIds && it.nonReplyMedia }
                }
            }
            val targetIds = candidates.filter { it.qualifiedText() != null }.take(30)
                .mapNotNullTo(HashSet()) { it.stableMessageId }
            val replyRows = candidates.filter { it.qualifiedText() == null || it.stableMessageId in targetIds }
            val settled = if (!replyRequested || pendingIds.isNotEmpty()) false else {
                val settledIds = scopedTasks.filter { it.state == TaskState.COMPLETED || it.safetyTerminal }
                    .flatMap { it.reservedTargets }.mapTo(HashSet()) { it.messageId }
                selectedRows.any { it.stableMessageId in settledIds } &&
                    selectedRows.all { it.nonReplyMedia || it.stableMessageId in settledIds }
            }
            // The immutable linked snapshot is also the context source.
            // Only a caller consuming context needs this projection, never a
            // pre-input, pre-send or receipt frame merely aligning identities.
            val context = lazy {
                var precedingText: String? = null
                val allContext = linked.mapIndexedNotNull { i, row ->
                    row.qualifiedText()?.let { text ->
                        ContextMessage(row.direction, text, row.stableMessageId, row.contentRevision,
                            i >= past.size, precedingText).also { precedingText = text }
                    }
                }
                val backgroundIds = allContext.filterNot { it.stableMessageId in targetIds }
                    .takeLast(30 - targetIds.size).mapNotNullTo(HashSet()) { it.stableMessageId }
                immutable(allContext.filter { it.stableMessageId in targetIds || it.stableMessageId in backgroundIds })
            }

            val unchanged = chain.isNotEmpty() &&
                previous.size == mapped.size &&
                previous.zip(mapped).all { (a, b) ->
                    a.stableMessageId == b.stableMessageId &&
                        a.contentRevision == b.contentRevision &&
                        a.qualifiedText() == b.qualifiedText() &&
                        a.projectionCoverage == b.projectionCoverage &&
                        a.projectionConfidence == b.projectionConfidence &&
                        a.quality == b.quality
                }
            if (!unchanged || pendingIds != saved?.pendingReplyIds.orEmpty()) {
                // Preserve disconnected historical records, but never include them in the model context.
                val linkedIds = linked.mapNotNull { it.stableMessageId }.toSet()
                val rows = history.filterNot { it.stableMessageId in linkedIds } + linked
                val next = History(scope, saved?.firstRecordedAtMillis ?: at, rows, linked.first().stableMessageId, pendingIds)
                persist(s.copy(histories = s.histories.filterNot { it.scope == scope } + next))
                fact(DataFactKind.OBSERVATION_SAVED)
            }
            LatestObservation(mapped, context, history.isNotEmpty(), replyRows, replySettled = settled)
        }

    private fun pendingFor(s: State, visit: VisitCheckpoint): Boolean =
        visit.contactId?.let { contact ->
            s.histories.any { it.scope == ConversationScope(visit.platform, contact) && it.pendingReplyIds.isNotEmpty() }
        } == true

    private fun boundVisits(s: State, scope: ConversationScope, taskId: String): List<VisitCheckpoint> =
        s.visits.filter {
            scope.accountId == ConversationScope.LOCAL_PARTITION && it.platform == scope.platform &&
                it.contactId == scope.contactId && (it.replyTaskId ?: it.taskId) == taskId
        }

    override fun hasPendingReply(scope: ConversationScope, taskId: String): Boolean =
        synchronized(lock) {
            val s = state(now())
            boundVisits(s, scope, taskId).any { pendingFor(s, it) }
        }

    /** Transfer unclaimed obligations and their batch association atomically. */
    override fun enqueue(request: ReplyRequest, continuedTaskId: String?): ReplyTask =
        synchronized(lock) {
            val at = now()
            val s = state(at)
            val targetIds = request.replyTargets.mapTo(HashSet()) { it.messageId }
            val history = s.histories.singleOrNull { it.scope == request.scope }
            val visit = if (continuedTaskId != null) {
                val prior = find(s, request.scope, continuedTaskId)
                if (!(prior.state == TaskState.COMPLETED || prior.safetyTerminal) ||
                    targetIds.isEmpty() || history == null || !history.pendingReplyIds.containsAll(targetIds))
                    fail(DataError.INVALID_EVIDENCE)
                boundVisits(s, request.scope, continuedTaskId).singleOrNull() ?: fail(DataError.CONFLICT)
            } else null
            val matches = s.tasks.filter { t ->
                t.request.scope == request.scope &&
                    (t.request.taskId == request.taskId || t.reservedTargets.any { it.messageId in targetIds })
            }
            if (matches.size > 1) fail(DataError.CONFLICT)
            matches.singleOrNull()?.let { existing ->
                if (existing.reservedTargets.mapTo(HashSet()) { it.messageId } != targetIds)
                    fail(DataError.CONFLICT)
                if (existing.request.taskId != request.taskId) {
                    val pending = visit?.let { listOf(it) } ?: boundVisits(s, request.scope, request.taskId)
                    if (pending.size > 1) fail(DataError.CONFLICT)
                    pending.singleOrNull()?.let { actual ->
                        if (continuedTaskId == null && actual.replyTaskId != null &&
                            actual.replyTaskId != existing.request.taskId) fail(DataError.CONFLICT)
                        if (actual.replyTaskId != existing.request.taskId) persist(s.copy(
                            visits = s.visits.map { if (it === actual) it.copy(replyTaskId = existing.request.taskId, ownsContinuedReply = false) else it }
                        ), actual.taskId)
                    }
                }
                return@synchronized existing
            }
            verifyTargets(s, request)
            val task = ReplyTask(request, TaskState.PENDING, null, 0, at, at, 0, emptyList())
            persist(s.copy(
                tasks = s.tasks + task,
                histories = s.histories.map {
                    if (it === history) it.copy(pendingReplyIds = it.pendingReplyIds.filterNot { id -> id in targetIds })
                    else it
                },
                visits = s.visits.map {
                    if (it === visit) it.copy(replyTaskId = request.taskId, ownsContinuedReply = true) else it
                }
            ), request.taskId)
            task
        }

    override fun draftBasis(
        scope: ConversationScope,
        taskId: String,
        boundary: SendBaseline
    ): String? = synchronized(lock) {
        val s = state(now())
        draftBasis(s, find(s, scope, taskId), boundary)
    }

    /** The existing continuation proof also determines whether a missing
     * locator still owns a resumable saved draft. No new page or replay authority. */
    private fun recoverableDraft(s: State, task: ReplyTask): Boolean {
        if (task.state !in setOf(TaskState.FAILED, TaskState.EXECUTING) ||
            task.segments.none { it.state == SegmentState.PREPARED } ||
            task.segments.any { it.state == SegmentState.PREPARED && it.originalText == null } ||
            task.continuationProjection == null ||
            s.histories.none { it.scope == task.request.scope }) return false
        val boundary = task.continuationBaseline ?: return false
        return draftBasis(s, task, boundary) != null
    }

    private fun draftBasis(s: State, task: ReplyTask, boundary: SendBaseline): String? {
        val history = s.histories.singleOrNull { it.scope == task.request.scope }
        val chain = history?.let { h ->
            h.latestChainStart?.let { start -> h.rows.dropWhile { it.stableMessageId != start } }
        }.orEmpty()
        val tail = boundary.rows.lastOrNull()
        val after = if (tail == null) chain else {
            val at = chain.indexOfFirst { it.stableMessageId == tail.messageId && it.contentRevision == tail.revision }
            if (at < 0) return null
            chain.drop(at + 1)
        }
        if (after.any { it.direction != Direction.INCOMING }) return null
        val byId = chain.associateBy { it.stableMessageId }
        val targets = task.request.replyTargets.map { target ->
            val row = byId[target.messageId] ?: return null
            if (row.direction != Direction.INCOMING || row.contentRevision != target.revision ||
                row.qualifiedText() == null) return null
            row
        }
        val current = draftTargetProjection(targets)
        val saved = task.continuationProjection
        if (saved == null || saved == current) return current
        // Revalidate legacy checkpoints using their exact original digest.
        val checkpoint = task.continuationBaseline ?: return null
        val previous = checkpoint.rows.map { item ->
            byId[item.messageId]?.takeIf { it.contentRevision == item.revision }
                ?: return null
        }
        return if (legacyContinuationProjection(previous) == saved) current else null
    }

    override fun task(
        scope: ConversationScope,
        taskId: String
    ): ReplyTask? =
        synchronized(lock) {
            state(now()).tasks.singleOrNull { it.request.scope == scope && it.request.taskId == taskId }
        }

    /** A durable count and independent completion facts, not a second reply-task owner. */
    override fun privateReplyProgress(scope: ConversationScope): PrivateReplyFollowUps.Progress = synchronized(lock) {
        val s = state(now())
        val saved = s.privateReplies.singleOrNull { it.scope == scope }?.progress()
            ?: return@synchronized PrivateReplyFollowUps.Progress()
        if (saved.interception != PrivateReplyFollowUps.Status.COMPLETED) return@synchronized saved
        val unresolved = s.tasks.filter { t ->
            t.request.scope == scope && t.state == TaskState.SEND_UNKNOWN &&
                boundVisits(s, scope, t.request.taskId).any { it.owner == "private-messages" }
        }.mapTo(HashSet()) { it.request.taskId }
        saved.copy(unresolvedTextTaskIds = unresolved)
    }

    override fun armPrivateFollowUps(scope: ConversationScope, imageDue: Boolean, interceptionDue: Boolean):
        PrivateReplyFollowUps.Progress = synchronized(lock) {
        val s = state(now())
        val old = s.privateReplies.singleOrNull { it.scope == scope }
            ?: return@synchronized PrivateReplyFollowUps.Progress()
        val next = old.copy(
            image = if (imageDue && old.image == PrivateReplyFollowUps.Status.NOT_DUE &&
                old.interception != PrivateReplyFollowUps.Status.COMPLETED)
                PrivateReplyFollowUps.Status.PENDING else old.image,
            interception = if (interceptionDue && old.interception == PrivateReplyFollowUps.Status.NOT_DUE)
                PrivateReplyFollowUps.Status.PENDING else old.interception
        )
        if (next != old) replacePrivateReply(s, old, next)
        next.progress()
    }

    override fun withdrawPrivateFollowUps(scope: ConversationScope, image: Boolean, interception: Boolean):
        PrivateReplyFollowUps.Progress = synchronized(lock) {
        val s = state(now())
        val old = s.privateReplies.singleOrNull { it.scope == scope }
            ?: return@synchronized PrivateReplyFollowUps.Progress()
        val next = old.copy(
            image = if (image && old.image == PrivateReplyFollowUps.Status.PENDING && old.imageAttempt == null)
                PrivateReplyFollowUps.Status.NOT_DUE else old.image,
            interception = if (interception && old.interception == PrivateReplyFollowUps.Status.PENDING)
                PrivateReplyFollowUps.Status.NOT_DUE else old.interception
        )
        if (next != old) replacePrivateReply(s, old, next)
        next.progress()
    }

    override fun reservePrivateImage(scope: ConversationScope, checkpoint: String): Boolean = synchronized(lock) {
        require(checkpoint.isNotBlank() && checkpoint.length <= 512)
        val s = state(now())
        val old = s.privateReplies.singleOrNull { it.scope == scope } ?: return@synchronized false
        if (old.image != PrivateReplyFollowUps.Status.PENDING) return@synchronized false
        if (old.imageAttempt != null) return@synchronized old.imageAttempt == checkpoint
        replacePrivateReply(s, old, old.copy(imageAttempt = checkpoint))
        true
    }

    override fun releasePrivateImage(scope: ConversationScope, checkpoint: String): Boolean = synchronized(lock) {
        val s = state(now())
        val old = s.privateReplies.singleOrNull { it.scope == scope } ?: return@synchronized false
        if (old.image != PrivateReplyFollowUps.Status.PENDING) return@synchronized false
        if (old.imageAttempt == null) return@synchronized true // Exact non-dispatch release may have lost its acknowledgement.
        if (old.imageAttempt != checkpoint) return@synchronized false
        replacePrivateReply(s, old, old.copy(imageAttempt = null))
        true
    }

    override fun completePrivateFollowUp(scope: ConversationScope, image: Boolean, checkpoint: String?): Boolean =
        synchronized(lock) {
            val s = state(now())
            val old = s.privateReplies.singleOrNull { it.scope == scope } ?: return@synchronized false
            val status = if (image) old.image else old.interception
            if (status == PrivateReplyFollowUps.Status.COMPLETED) {
                if (!image) {
                    val closed = retireInterceptedPrivateWork(s, scope, now())
                    if (closed != s) persist(closed)
                }
                return@synchronized true
            }
            if (status != PrivateReplyFollowUps.Status.PENDING) return@synchronized false
            val next = if (image) {
                if (checkpoint == null || old.imageAttempt != checkpoint) return@synchronized false
                old.copy(image = PrivateReplyFollowUps.Status.COMPLETED, imageAttempt = null)
            } else {
                if (checkpoint != null || old.image == PrivateReplyFollowUps.Status.PENDING)
                    return@synchronized false
                old.copy(interception = PrivateReplyFollowUps.Status.COMPLETED)
            }
            if (image) replacePrivateReply(s, old, next)
            else {
                val completed = s.copy(privateReplies = s.privateReplies.map { if (it === old) next else it })
                // The actual interception receipt terminates private work in the
                // same durable write. It never fabricates a text receipt.
                persist(retireInterceptedPrivateWork(completed, scope, now()))
            }
            true
        }

    private fun retireInterceptedPrivateWork(s: State, scope: ConversationScope, at: Long): State {
        val visits = s.visits.filter {
            scope.accountId == ConversationScope.LOCAL_PARTITION &&
                it.platform == scope.platform && it.contactId == scope.contactId
        }
        val privateVisits = visits.filter { it.owner == "private-messages" }
        val otherVisits = visits.filter { it.owner != "private-messages" }
        val privateTaskIds = privateVisits.mapTo(HashSet()) { it.replyTaskId ?: it.taskId }
        val otherTaskIds = otherVisits.mapTo(HashSet()) { it.replyTaskId ?: it.taskId }
        val unknownIds = s.tasks.filter {
            it.request.scope == scope && it.state == TaskState.SEND_UNKNOWN
        }.mapTo(HashSet()) { it.request.taskId }
        val tasks = s.tasks.map { task ->
            if (task.request.scope == scope && task.request.taskId in privateTaskIds &&
                task.request.taskId !in otherTaskIds && !task.safetyTerminal &&
                task.state in setOf(TaskState.PENDING, TaskState.EXECUTING, TaskState.FAILED)) {
                change(task, TaskState.INTERCEPTED, at,
                    segments = task.segments.map { segment ->
                        if (segment.state == SegmentState.PREPARED)
                            ReplySegment(segment.index, segment.textHash, SegmentState.PREPARED)
                        else segment
                    }, baseline = null, projection = null)
            } else task
        }
        return s.copy(
            tasks = tasks,
            // The shared history has no per-owner pending identity. Do not
            // erase an independent admitted greeting's obligations.
            histories = if (otherVisits.isEmpty()) s.histories.map {
                if (it.scope == scope && it.pendingReplyIds.isNotEmpty()) it.copy(pendingReplyIds = emptyList()) else it
            } else s.histories,
            // A possible dispatch keeps its exact visit association for read-only
            // resolution and for the original authoritative count if confirmed.
            visits = s.visits.filterNot {
                it in privateVisits && (it.replyTaskId ?: it.taskId) !in unknownIds
            }
        )
    }

    private fun replacePrivateReply(s: State, old: PrivateReplyLedger, next: PrivateReplyLedger) =
        persist(s.copy(privateReplies = s.privateReplies.map { if (it === old) next else it }))

    /** Same-conversation unresolved reservations, not a scheduler or replay queue. */
    override fun unknownTasks(scope: ConversationScope): List<ReplyTask> =
        synchronized(lock) {
            immutable(state(now()).tasks.filter { it.request.scope == scope && it.state == TaskState.SEND_UNKNOWN })
        }

    /** Only one caller wins the durable claim. An explicit resume is separate; no timed retry. */
    override fun claim(
        scope: ConversationScope,
        taskId: String
    ): ClaimResult =
        synchronized(lock) {
            val at = now();
            val s = state(at);
            val t = find(s, scope, taskId)
            if (t.state != TaskState.PENDING) return@synchronized ClaimResult(t, false)
            acquire(s, t, at)
        }

    /** Only an explicitly revalidated, known-not-dispatched failure can be resumed. The caller
     * must not use this to repeat a model failure. Existing confirmed segments are never reset. */
    override fun resumeKnownFailure(
        scope: ConversationScope,
        taskId: String,
        previousClaimId: String
    ): ClaimResult =
        synchronized(lock) {
            val at = now();
            val s = state(at);
            val t = find(s, scope, taskId)
            if (t.state != TaskState.FAILED ||
                t.claimId != previousClaimId ||
                t.segments.isEmpty() ||
                t.segments.none { it.state == SegmentState.PREPARED } ||
                t.segments.any { it.state == SegmentState.PREPARED && it.originalText == null } ||
                t.attempt == Int.MAX_VALUE
            )
                return@synchronized ClaimResult(t, false)
            acquire(s, t, at)
        }

    private fun acquire(
        s: State,
        t: ReplyTask,
        at: Long
    ): ClaimResult {
        if (at < t.cooldownUntilMillis) fail(DataError.COOLDOWN)
        verifyTargets(s, t.request)
        val next = change(t, TaskState.EXECUTING, at, UUID.randomUUID().toString(), t.attempt + 1)
        replace(s, t, next);
        fact(DataFactKind.TASK_CLAIMED, next.request.taskId)
        return ClaimResult(next, true)
    }

    override fun prepare(
        scope: ConversationScope,
        taskId: String,
        claimId: String,
        segments: List<String>,
        baseline: SendBaseline?,
        projection: String?,
        generation: ReplyTask.Generation?
    ): ReplyTask =
        synchronized(lock) {
            val at = now();
            val s = state(at);
            val t = owned(s, scope, taskId, claimId, TaskState.EXECUTING)
            if (t.request.replyTargets.isEmpty() && generation != null ||
                t.request.replyTargets.isNotEmpty() && generation !in
                    setOf(ReplyTask.Generation.REMOTE, ReplyTask.Generation.LOCAL_FALLBACK))
                fail(DataError.INVALID_EVIDENCE)
            if (segments.isEmpty() ||
                segments.size > MAX_SEGMENTS ||
                segments.any { it.isBlank() || it.length > 2000 }
            ) fail(DataError.INVALID_EVIDENCE)
            require((baseline == null) == (projection == null))
            projection?.let(::requireHash)
            val hashes = segments.map(::hashText)
            if (t.segments.isNotEmpty()) {
                if (t.segments.map { it.textHash } != hashes || t.generation != generation) fail(DataError.CONFLICT)
                return@synchronized t
            }
            val next = change(
                t, t.state, at,
                segments = hashes.mapIndexed { i, h ->
                    ReplySegment(
                        i, h, SegmentState.PREPARED, originalText = segments[i],
                        inputSeed = kotlin.random.Random.nextLong()
                    )
                },
                baseline = baseline, projection = projection, generation = generation
            )
            replace(s, t, next)
            fact(DataFactKind.DRAFT_PREPARED, next.request.taskId)
            next
        }

    override fun rejectGeneration(
        scope: ConversationScope,
        taskId: String,
        claimId: String,
        generation: ReplyTask.Generation,
        rejectedTargetIds: List<String>
    ): ReplyTask = synchronized(lock) {
        val at = now()
        val s = state(at)
        val t = owned(s, scope, taskId, claimId, TaskState.EXECUTING)
        val targets = t.request.replyTargets.map { it.messageId }
        if (t.segments.isNotEmpty() || rejectedTargetIds.isEmpty() ||
            rejectedTargetIds.distinct().size != rejectedTargetIds.size ||
            !targets.containsAll(rejectedTargetIds) ||
            generation !in setOf(ReplyTask.Generation.INPUT_REJECTED, ReplyTask.Generation.SAFETY_REJECTED) ||
            generation == ReplyTask.Generation.SAFETY_REJECTED && rejectedTargetIds.toSet() != targets.toSet())
            fail(DataError.INVALID_EVIDENCE)
        val released = targets.filterNot { it in rejectedTargetIds }
        val history = s.histories.singleOrNull { it.scope == scope }
        if (released.isNotEmpty() && (history == null ||
                !history.rows.mapNotNull { it.stableMessageId }.containsAll(released))) fail(DataError.INVALID_EVIDENCE)
        val next = change(t, TaskState.FAILED, at, generation = generation, rejectedTargetIds = rejectedTargetIds)
        persist(s.copy(
            tasks = s.tasks.map { if (it === t) next else it },
            histories = s.histories.map {
                if (it === history) it.copy(pendingReplyIds = (it.pendingReplyIds + released).distinct()) else it
            }
        ), taskId)
        fact(DataFactKind.TASK_FAILED, taskId)
        next
    }

    /** Records only historical input readback; the transaction must recheck the exact editor
     * and continuation checkpoint before using this prefix. Never a write authorization. */
    override fun recordInputProgress(
        scope: ConversationScope,
        taskId: String,
        claimId: String,
        index: Int,
        confirmedPrefix: Int
    ): ReplyTask =
        synchronized(lock) {
            val at = now();
            val s = state(at);
            val t = owned(s, scope, taskId, claimId, TaskState.EXECUTING)
            val segment = t.segments.firstOrNull { it.state != SegmentState.CONFIRMED } ?: fail(DataError.INVALID_STATE)
            val original = segment.originalText ?: fail(DataError.INVALID_EVIDENCE)
            if (segment.index != index || segment.state != SegmentState.PREPARED || confirmedPrefix !in 0..original.length)
                fail(DataError.INVALID_EVIDENCE)
            if (segment.verifiedInputPrefix == confirmedPrefix) return@synchronized t
            val next = change(
                t, t.state, at,
                segments = t.segments.map {
                    if (it.index == index) ReplySegment(
                        index, it.textHash, SegmentState.PREPARED,
                        originalText = original, inputSeed = it.inputSeed, verifiedInputPrefix = confirmedPrefix
                    ) else it
                }
            )
            replace(s, t, next);
            next
        }

    /** Persist SEND_UNKNOWN BEFORE any possible platform dispatch. The returned ticket is only
     * data evidence; caller still needs actual runtime authorization and fresh page checks. */
    override fun reserveDispatch(
        scope: ConversationScope,
        taskId: String,
        claimId: String,
        index: Int,
        text: String,
        dispatchId: String,
        baseline: SendBaseline?
    ): DispatchTicket =
        synchronized(lock) {
            requireId(dispatchId)
            val at = now();
            val s = state(at);
            val t = owned(s, scope, taskId, claimId, TaskState.EXECUTING)
            val segment = t.segments.firstOrNull { it.state != SegmentState.CONFIRMED } ?: fail(DataError.INVALID_STATE)
            if (segment.index != index || segment.state != SegmentState.PREPARED || segment.textHash != hashText(text))
                fail(DataError.INVALID_EVIDENCE)
            if (s.tasks.any { it.request.scope == scope && it.segments.any { x -> x.dispatchId == dispatchId } })
                fail(DataError.CONFLICT)
            val next = change(
                t, TaskState.SEND_UNKNOWN, at,
                segments = t.segments.map {
                    if (it.index == index) ReplySegment(
                        index, it.textHash, SegmentState.SEND_UNKNOWN, dispatchId, baseline = baseline,
                        originalText = it.originalText, inputSeed = it.inputSeed,
                        verifiedInputPrefix = it.originalText?.length ?: 0
                    ) else it
                }
            )
            replace(s, t, next);
            fact(DataFactKind.DISPATCH_RESERVED, next.request.taskId, dispatchId)
            DispatchTicket(scope, taskId, claimId, index, segment.textHash, dispatchId, baseline)
        }

    /** Only a fresh, independently confirmed receipt supplied by the transaction can resolve
     * an unknown send; gesture completion alone is not a receipt. Exact repeat is idempotent. */
    override fun confirm(
        ticket: DispatchTicket,
        receipt: SendReceipt,
        continuation: SendBaseline?,
        projection: String?
    ): ReplyTask =
        synchronized(lock) {
            val at = now();
            val s = state(at);
            val t = find(s, ticket.scope, ticket.taskId)
            val segment = ticketSegment(t, ticket)
            require((continuation == null) == (projection == null))
            projection?.let(::requireHash)
            if (continuation != null) {
                val index = continuation.rows.indexOf(BaselineRow(receipt.observedMessageId, receipt.observedRevision))
                if (index < 0) fail(DataError.INVALID_EVIDENCE)
                if (index != continuation.rows.lastIndex) {
                    val history = s.histories.singleOrNull { it.scope == ticket.scope }
                        ?: fail(DataError.INVALID_EVIDENCE)
                    val chainStart = history.latestChainStart ?: fail(DataError.INVALID_EVIDENCE)
                    val chain = history.rows.dropWhile { it.stableMessageId != chainStart }
                    val actual = chain.takeLast(continuation.rows.size)
                    if (segment.baseline?.rows.isNullOrEmpty() ||
                        actual.size != continuation.rows.size ||
                        actual.zip(continuation.rows).any { (row, ref) ->
                            row.stableMessageId != ref.messageId || row.contentRevision != ref.revision
                        } || actual[index].direction != Direction.OUTGOING ||
                        actual.drop(index + 1).any { it.direction != Direction.INCOMING }
                    ) fail(DataError.INVALID_EVIDENCE)
                }
            }
            if (hashText(receipt.confirmedText) != ticket.textHash ||
                segment.baseline?.rows?.any { it.messageId == receipt.observedMessageId } == true
            )
                fail(DataError.INVALID_EVIDENCE)
            if (segment.state == SegmentState.CONFIRMED &&
                segment.receiptId == receipt.receiptId &&
                segment.confirmedMessageId == receipt.observedMessageId &&
                segment.confirmedRevision == receipt.observedRevision
            ) return@synchronized t
            if (s.tasks.any {
                    it.request.scope == ticket.scope &&
                        it.segments.any { x ->
                            x.receiptId == receipt.receiptId || x.confirmedMessageId == receipt.observedMessageId
                        }
                }
            ) fail(DataError.CONFLICT)
            if (t.state != TaskState.SEND_UNKNOWN || segment.state != SegmentState.SEND_UNKNOWN)
                fail(DataError.INVALID_STATE)
            val updated = t.segments.map {
                if (it.index == ticket.index)
                    ReplySegment(
                        it.index, it.textHash, SegmentState.CONFIRMED, it.dispatchId, receipt.receiptId,
                        receipt.observedMessageId, receipt.observedRevision, it.baseline
                    ) else it
            }
            val status = if (updated.all { it.state == SegmentState.CONFIRMED }) TaskState.COMPLETED else TaskState.EXECUTING
            val next = change(
                t, status, at, segments = updated,
                baseline = if (status == TaskState.COMPLETED) null else continuation,
                projection = if (status == TaskState.COMPLETED) null else projection
            )
            // The existing durable visit binds the send to its actual main business.
            // A greeting or fixed reply must not contribute to the private-chat threshold.
            val privateVisit = status == TaskState.COMPLETED &&
                ticket.scope.accountId == ConversationScope.LOCAL_PARTITION &&
                s.visits.any { visit ->
                    visit.owner == "private-messages" && visit.platform == ticket.scope.platform &&
                        visit.contactId == ticket.scope.contactId &&
                        (visit.replyTaskId ?: visit.taskId) == ticket.taskId
                }
            val previous = s.privateReplies.singleOrNull { it.scope == ticket.scope }
            // Exactly one authoritative SEND_UNKNOWN -> COMPLETED transition per task.
            // Both production receipt callers bind receiptId to the dispatch ticket; an
            // old ticket cannot confirm a different claim, nor an expired missing task.
            // Do not keep a second permanent receipt index alongside the task owner.
            val ledgers = if (privateVisit) {
                val old = previous ?: PrivateReplyLedger(ticket.scope, 0)
                // The configuration's maximum threshold is Int.MAX_VALUE. Once reached,
                // saturate instead of wrapping or rejecting an otherwise valid text receipt.
                val updatedLedger = old.copy(count = if (old.count == Int.MAX_VALUE) old.count else old.count + 1)
                s.privateReplies.filterNot { it.scope == ticket.scope } + updatedLedger
            } else s.privateReplies
            // Publish count and authoritative send receipt in the same encrypted atomic write.
            persist(s.copy(tasks = s.tasks.map { if (it === t) next else it }, privateReplies = ledgers),
                next.request.taskId)
            fact(DataFactKind.SEND_CONFIRMED, next.request.taskId, ticket.dispatchId)
            if (status == TaskState.COMPLETED) fact(DataFactKind.TASK_COMPLETED, next.request.taskId)
            next
        }

    /** Recovery can retrieve the unresolved reservation for read-only confirmation, never
     * use it as permission to repeat the action. */
    override fun unresolvedDispatch(
        scope: ConversationScope,
        taskId: String
    ): DispatchTicket? =
        synchronized(lock) {
            val t = find(state(now()), scope, taskId)
            val seg = t.segments.singleOrNull { it.state == SegmentState.SEND_UNKNOWN } ?: return@synchronized null
            DispatchTicket(scope, taskId, checkNotNull(t.claimId), seg.index, seg.textHash, checkNotNull(seg.dispatchId), seg.baseline)
        }

    /** Only explicit platform evidence proving no dispatch is allowed here. An exception,
     * timeout, missing message or absent callback is not such proof. */
    override fun confirmNotDispatched(
        ticket: DispatchTicket,
        cooldownUntilMillis: Long
    ): ReplyTask =
        synchronized(lock) {
            val at = now();
            val s = state(at);
            val t = owned(s, ticket.scope, ticket.taskId, ticket.claimId, TaskState.SEND_UNKNOWN)
            val seg = ticketSegment(t, ticket)
            if (seg.state != SegmentState.SEND_UNKNOWN) fail(DataError.INVALID_STATE)
            markFailed(
                s, t, at, cooldownUntilMillis,
                t.segments.map {
                    if (it.index == ticket.index) ReplySegment(
                        it.index, it.textHash, SegmentState.PREPARED, originalText = it.originalText,
                        inputSeed = it.inputSeed, verifiedInputPrefix = it.verifiedInputPrefix
                    ) else it
                }
            )
        }

    override fun failBeforeDispatch(
        scope: ConversationScope,
        taskId: String,
        claimId: String,
        cooldownUntilMillis: Long
    ): ReplyTask =
        synchronized(lock) {
            val at = now();
            val s = state(at);
            val t = owned(s, scope, taskId, claimId, TaskState.EXECUTING)
            markFailed(s, t, at, cooldownUntilMillis)
        }

    private fun markFailed(
        s: State,
        t: ReplyTask,
        at: Long,
        cooldown: Long,
        segments: List<ReplySegment> = t.segments
    ): ReplyTask {
        val next = change(t, TaskState.FAILED, at, cooldown = cooldown, segments = segments)
        replace(s, t, next);
        fact(DataFactKind.TASK_FAILED, next.request.taskId)
        return next
    }

    private fun verifyTargets(
        s: State,
        request: ReplyRequest
    ) {
        if (request.replyTargets.isEmpty()) return
        val history = s.histories.singleOrNull { it.scope == request.scope }?.rows
            ?: fail(DataError.INVALID_EVIDENCE)
        for (target in request.replyTargets) {
            val row = history.singleOrNull { it.stableMessageId == target.messageId }
                ?: fail(DataError.INVALID_EVIDENCE)
            if (row.direction != Direction.INCOMING || row.qualifiedText() == null ||
                row.contentRevision != target.revision
            ) fail(DataError.INVALID_EVIDENCE)
        }
    }

    private fun find(
        s: State,
        scope: ConversationScope,
        id: String
    ) = s.tasks.singleOrNull { it.request.scope == scope && it.request.taskId == id } ?: fail(DataError.NOT_FOUND)

    private fun owned(
        s: State,
        scope: ConversationScope,
        id: String,
        claim: String,
        status: TaskState
    ): ReplyTask = find(s, scope, id).also { if (it.claimId != claim || it.state != status) fail(DataError.INVALID_STATE) }

    private fun ticketSegment(
        t: ReplyTask,
        ticket: DispatchTicket
    ): ReplySegment {
        val seg = t.segments.getOrNull(ticket.index) ?: fail(DataError.INVALID_EVIDENCE)
        if (t.claimId != ticket.claimId ||
            seg.dispatchId != ticket.dispatchId ||
            seg.textHash != ticket.textHash ||
            seg.baseline?.rows != ticket.baseline?.rows
        )
            fail(DataError.INVALID_EVIDENCE)
        return seg
    }

    private fun change(
        t: ReplyTask,
        status: TaskState,
        at: Long,
        claim: String? = t.claimId,
        attempt: Int = t.attempt,
        cooldown: Long = t.cooldownUntilMillis,
        segments: List<ReplySegment> = t.segments,
        baseline: SendBaseline? = t.continuationBaseline,
        projection: String? = t.continuationProjection,
        generation: ReplyTask.Generation? = t.generation,
        rejectedTargetIds: List<String> = t.rejectedTargetIds
    ): ReplyTask {
        require(cooldown >= 0)
        return ReplyTask(
            t.request, status, claim, attempt, t.createdAtMillis, maxOf(at, t.updatedAtMillis), cooldown,
            segments, baseline, projection, generation, rejectedTargetIds
        )
    }

    private fun replace(
        s: State,
        old: ReplyTask,
        next: ReplyTask
    ) = persist(s.copy(tasks = s.tasks.map { if (it === old) next else it }), next.request.taskId)
}
