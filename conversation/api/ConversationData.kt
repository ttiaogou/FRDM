package com.freedom.conversation.api

import android.content.Context
import com.freedom.conversation.storage.*
import java.util.UUID

/** Process-owned data boundary, synchronous worker-thread calls.
 * No autonomous scheduler, page access, model request, or authorization of sending. */
class ConversationData internal constructor(private val storage: ConversationStorage,
    private val clock: () -> Long, private val observation: (DataFact) -> Unit = {}) {

    constructor(context: Context, observation: (DataFact) -> Unit = {}) :
        this(EncryptedConversationStorage(context.applicationContext), System::currentTimeMillis, observation)

    companion object { const val HISTORY_RETENTION_DAYS = RETENTION_DAYS }
    private val lock = Any()
    private var loaded: State? = null

    private fun fact(value: DataFactKind, task: ReplyTask? = null) {
        runCatching { observation(DataFact(value, task?.request?.taskId?.let(::hashText))) }
    }
    private fun fail(code: DataError): Nothing = throw ConversationDataException(code)
    private fun now() = clock().also { require(it > 0) }
    private fun elapsed(now: Long, then: Long) = now >= then && now - then >= RETENTION_MS

    private fun persist(next: State) {
        if (next.histories.size > MAX_CONVERSATIONS || next.histories.sumOf { it.rows.size } > MAX_MESSAGES ||
            next.tasks.size > MAX_TASKS) {
            fact(DataFactKind.CAPACITY_REACHED); fail(DataError.CAPACITY)
        }
        try { storage.save(next) }
        catch (e: ConversationDataException) {
            loaded = null
            fact(if (e.code == DataError.CAPACITY) DataFactKind.CAPACITY_REACHED else DataFactKind.STORAGE_FAILED)
            throw e
        } catch (_: Exception) {
            loaded = null // outcome may be unknown; reload actual disk on next access
            fact(DataFactKind.STORAGE_FAILED); fail(DataError.STORAGE_FAILED)
        }
        loaded = next
    }
    private fun state(at: Long): State {
        val existing = loaded ?: run {
            val restored = try { storage.load() }
            catch (_: Exception) { fact(DataFactKind.STORAGE_FAILED); fail(DataError.STORAGE_FAILED) }
            // A crash after a write-ahead reservation leaves SEND_UNKNOWN intact. Only proven
            // non-dispatched executing tasks become FAILED; there is no automatic replay.
            val recovered = restored.tasks.map { t ->
                if (t.state == TaskState.EXECUTING) change(t, TaskState.FAILED, at) else t
            }
            if (recovered.zip(restored.tasks).any { (a, b) -> a !== b })
                persist(State(restored.histories, recovered))
            else loaded = restored
            checkNotNull(loaded)
        }
        val histories = existing.histories.filterNot { elapsed(at, it.firstRecordedAtMillis) }
        // Unresolved sends and unfinished partially sent tasks must outlive history expiry.
        val tasks = existing.tasks.filterNot { t ->
            (t.state == TaskState.COMPLETED || t.state == TaskState.PENDING || t.state == TaskState.FAILED &&
                t.segments.none { it.state == SegmentState.CONFIRMED }) && elapsed(at, t.updatedAtMillis)
        }
        if (histories.size != existing.histories.size || tasks.size != existing.tasks.size) {
            persist(State(histories, tasks)); fact(DataFactKind.HISTORY_EXPIRED)
        }
        return checkNotNull(loaded)
    }

    /** Reconcile a caller-verified latest direct-chat observation. The caller supplies no row IDs.
     * Ordered overlap is required for reuse; a same-text hash is not a message ID.
     * The optional unread count is actual entry evidence, never a guessed message count. */
    fun reconcileLatest(scope: ConversationScope, evidence: List<MessageEvidence>,
                        unreadCount: Int? = null): LatestObservation? = synchronized(lock) {
        val s = state(now())
        validateObservation(evidence)
        if (evidence.any { it.stableMessageId != null || it.direction == Direction.UNKNOWN } ||
            unreadCount != null && unreadCount !in 1..evidence.size) return@synchronized null
        val current = evidence.sortedBy { it.rowIndex }
        val savedHistory = s.histories.singleOrNull { it.scope == scope }
        val history = savedHistory?.rows.orEmpty()
        if (current.isEmpty()) return@synchronized if (history.isEmpty())
            LatestObservation(emptyList(), emptyList(), false) else null
        val newest = history.maxOfOrNull { it.observedAtMillis }
        val latestBatch = history.filter { it.observedAtMillis == newest }.lastOrNull()?.observationId
        val previous = history.filter { it.observationId == latestBatch && it.stableMessageId != null }
            .sortedBy { it.rowIndex }
        fun exact(a: MessageEvidence, b: MessageEvidence) =
            a.direction == b.direction && a.kind == b.kind && a.contentRevision == b.contentRevision
        fun anchor(a: MessageEvidence, b: MessageEvidence): Boolean =
            exact(a, b) && a.rawText?.isNotBlank() == true &&
                a.kind in setOf(Kind.TEXT, Kind.EMOJI) &&
                (a.quality == Quality.VERIFIED && b.quality == Quality.VERIFIED ||
                    a.qualifiedText()?.let { it == b.qualifiedText() } == true)
        // Align a suffix of the previous latest view with a contiguous current prefix
        // (older unproven rows before that prefix need not prevent a new unread).
        val candidates = mutableListOf<Triple<Int, Int, Int>>()
        for (oldStart in previous.indices) for (newStart in current.indices) {
            if (oldStart != 0 && newStart != 0) continue
            val count = previous.size - oldStart
            if (count > current.size - newStart) continue
            val pairs = (0 until count).map { previous[oldStart + it] to current[newStart + it] }
            val compatible = pairs.indices.all { index ->
                val (old, fresh) = pairs[index]
                exact(old, fresh) || index > 0 && index + 1 < count &&
                    old.direction == fresh.direction && old.kind == Kind.TEXT && fresh.kind == Kind.TEXT &&
                    anchor(pairs[index - 1].first, pairs[index - 1].second) &&
                    anchor(pairs[index + 1].first, pairs[index + 1].second)
            }
            if (compatible && pairs.any { (old, fresh) -> anchor(old, fresh) }) {
                candidates += Triple(oldStart, newStart, count)
            }
        }
        val overlap = candidates.singleOrNull()
        val mapped = when {
            overlap != null -> {
                val (oldStart, newStart, count) = overlap
                // New unread must be fully represented, even when earlier history is not.
                if (unreadCount != null && current.size - newStart < unreadCount) return@synchronized null
                current.drop(newStart).mapIndexed { index, row ->
                    row.withLocalIdentity(if (index < count) checkNotNull(previous[oldStart + index].stableMessageId)
                        else "local-" + UUID.randomUUID())
                }
            }
            candidates.isNotEmpty() -> return@synchronized null // repeated or competing alignments
            history.isEmpty() -> current.map { it.withLocalIdentity("local-" + UUID.randomUUID()) }
            unreadCount != null -> {
                val unread = current.takeLast(unreadCount)
                // No overlap: only positively identified new unread with no matching saved
                // content can be allocated. Keep old history, but do not invent chronology.
                if (unread.any { row -> row.direction != Direction.INCOMING ||
                        history.any { old -> exact(old, row) } }) return@synchronized null
                unread.map { it.withLocalIdentity("local-" + UUID.randomUUID()) }
            }
            else -> return@synchronized null
        }
        val context = mergeContext(s, scope, mapped)
        // An unchanged read is already represented by the authoritative data snapshot.
        val unchanged = previous.size == mapped.size && previous.zip(mapped).all { (a, b) ->
            a.stableMessageId == b.stableMessageId && a.contentRevision == b.contentRevision &&
                a.qualifiedText() == b.qualifiedText() && a.projectionCoverage == b.projectionCoverage &&
                a.quality == b.quality
        }
        val chainStart = if (overlap != null) savedHistory?.latestChainStart
            else mapped.first().stableMessageId
        if (!unchanged) saveObservation(s, scope, mapped, now(), chainStart)
        LatestObservation(mapped, context, history.isNotEmpty())
    }

    /** Retains the evidence of a current observation, including unqualified rows. Caller verifies
     * identity and freshness. Cross-viewport equality is accepted only with stableMessageId. */
    fun record(scope: ConversationScope, evidence: List<MessageEvidence>): List<ContextMessage> = synchronized(lock) {
        val at = now()
        val s = state(at)
        validateObservation(evidence)
        if (evidence.isEmpty()) return@synchronized emptyList()
        val context = mergeContext(s, scope, evidence)
        // Arbitrary observations do not establish a new connected latest chain.
        saveObservation(s, scope, evidence, at, null)
        context
    }

    private fun saveObservation(s: State, scope: ConversationScope, evidence: List<MessageEvidence>,
                                at: Long, latestChainStart: String?) {
        val old = s.histories.singleOrNull { it.scope == scope }
        val rows = old?.rows?.toMutableList() ?: mutableListOf()
        for (m in evidence.sortedBy { it.rowIndex }) {
            val same = rows.withIndex().filter { (_, v) ->
                v.sameObservation(m) || m.stableMessageId != null && m.stableMessageId == v.stableMessageId
            }
            if (same.size > 1) fail(DataError.CONFLICT)
            val found = same.singleOrNull()
            if (found == null) rows += m
            else {
                val before = found.value
                if (before.stableMessageId != null && m.stableMessageId != null &&
                    before.stableMessageId != m.stableMessageId ||
                    before.sameObservation(m) && before.visualIdentity != m.visualIdentity ||
                    before.direction != Direction.UNKNOWN && m.direction != Direction.UNKNOWN &&
                    before.direction != m.direction) fail(DataError.CONFLICT)
                if (m.observedAtMillis < before.observedAtMillis) fail(DataError.INVALID_EVIDENCE)
                if (before.stableMessageId != null && m.stableMessageId == null) fail(DataError.INVALID_EVIDENCE)
                rows[found.index] = m
            }
        }
        val next = History(scope, old?.firstRecordedAtMillis ?: at, rows, latestChainStart)
        persist(State(s.histories.filterNot { it.scope == scope } + next, s.tasks))
        fact(DataFactKind.OBSERVATION_SAVED)
    }

    private fun validateObservation(rows: List<MessageEvidence>) {
        if (rows.size > 48 || rows.map { it.observationId }.distinct().size > 1 ||
            rows.map { it.rowIndex }.distinct().size != rows.size ||
            rows.mapNotNull { it.stableMessageId }.let { it.distinct().size != it.size })
            fail(DataError.INVALID_EVIDENCE)
    }

    /** Current rows are authoritative; historical rows precede them only with a verified stable
     * anchor or verified message timestamp. Unanchored observations never become permanent IDs. */
    fun context(scope: ConversationScope, current: List<MessageEvidence>): List<ContextMessage> = synchronized(lock) {
        val s = state(now())
        validateObservation(current)
        mergeContext(s, scope, current)
    }

    private fun mergeContext(s: State, scope: ConversationScope, current: List<MessageEvidence>): List<ContextMessage> {
        val savedHistory = s.histories.singleOrNull { it.scope == scope }
        val history = savedHistory?.rows.orEmpty()
        val ordered = current.sortedBy { it.rowIndex }
        if (ordered.isEmpty()) return emptyList()
        val ids = ordered.mapNotNull { it.stableMessageId }.toSet()
        val first = ordered.first()
        val anchor = first.stableMessageId?.let { id -> history.indexOfFirst { it.stableMessageId == id } } ?: -1
        // Never treat insertion order as chat chronology (a later scroll can reveal older rows).
        val savedAnchor = history.getOrNull(anchor)
        val firstTime = first.messageAtMillis ?: savedAnchor?.messageAtMillis
        val chainStart = savedHistory?.latestChainStart?.let { id ->
            history.indexOfFirst { it.stableMessageId == id }
        } ?: -1
        val anchored = if (chainStart >= 0 && anchor >= chainStart) history.subList(chainStart, anchor)
            .filter { firstTime == null || it.messageAtMillis == null || it.messageAtMillis < firstTime }
        else savedAnchor?.let { a -> history.filter { row ->
            row.observationId == a.observationId && row.rowIndex < a.rowIndex &&
                (firstTime == null || row.messageAtMillis == null || row.messageAtMillis < firstTime)
        }.sortedBy { it.rowIndex } }.orEmpty()
        val timed = if (firstTime != null) history.filter { row ->
            row.messageAtMillis != null && row.messageAtMillis < firstTime
        }.sortedBy { it.messageAtMillis } else emptyList()
        // Without timestamps for every combined row, prefer the single proven batch order.
        val preceding = if (anchored.any { it.messageAtMillis == null }) anchored
            else if (timed.isNotEmpty()) timed else anchored
        val past = preceding.filter { it.stableMessageId != null && it.stableMessageId !in ids }
            .mapNotNull { row -> row.qualifiedText()?.let { ContextMessage(row.direction, it,
                row.stableMessageId, row.contentRevision, false) } }
        val visible = ordered.mapNotNull { row -> row.qualifiedText()?.let { ContextMessage(row.direction,
            it, row.stableMessageId, row.contentRevision, true) } }
        return immutable((past + visible).takeLast(30))
    }

    /** Explicitly scoped evidence query; not a model context or permission to reply. */
    fun history(scope: ConversationScope): List<MessageEvidence> = synchronized(lock) {
        immutable(state(now()).histories.singleOrNull { it.scope == scope }?.rows.orEmpty())
    }

    /** New task and trigger uniqueness are persisted together. A new task ID cannot bypass an
     * existing claim for the same message, including an OCR content revision. */
    fun enqueue(request: ReplyRequest): ReplyTask = synchronized(lock) {
        val at = now(); val s = state(at)
        val matches = s.tasks.filter { t -> t.request.scope == request.scope &&
            (t.request.taskId == request.taskId || request.triggerMessageId != null &&
                t.request.triggerMessageId == request.triggerMessageId) }
        if (matches.size > 1) fail(DataError.CONFLICT)
        matches.singleOrNull()?.let { existing ->
            if (existing.request.taskId == request.taskId &&
                existing.request.triggerMessageId != request.triggerMessageId) fail(DataError.CONFLICT)
            return@synchronized existing
        }
        verifyTrigger(s, request)
        val task = ReplyTask(request, TaskState.PENDING, null, 0, at, at, 0, emptyList())
        persist(State(s.histories, s.tasks + task)); task
    }

    fun task(scope: ConversationScope, taskId: String): ReplyTask? = synchronized(lock) {
        state(now()).tasks.singleOrNull { it.request.scope == scope && it.request.taskId == taskId }
    }

    /** Same-conversation unresolved reservations, not a scheduler or replay queue. */
    fun unknownTasks(scope: ConversationScope): List<ReplyTask> = synchronized(lock) {
        immutable(state(now()).tasks.filter { it.request.scope == scope && it.state == TaskState.SEND_UNKNOWN })
    }

    /** Scoped short-term memory lookup. Same text is evidence, never by itself a duplicate task. */
    fun matchingReplyTasks(scope: ConversationScope, text: String, sinceMillis: Long): List<ReplyTask> =
        synchronized(lock) {
            require(text.isNotBlank() && text.length <= 2000 && sinceMillis >= 0)
            val hash = hashText(text)
            immutable(state(now()).tasks.filter { task -> task.request.scope == scope &&
                task.updatedAtMillis >= sinceMillis && task.segments.any { it.textHash == hash } })
        }

    /** Only one caller wins the durable claim. An explicit resume is separate; no timed retry. */
    fun claim(scope: ConversationScope, taskId: String): ClaimResult = synchronized(lock) {
        val at = now(); val s = state(at); val t = find(s, scope, taskId)
        if (t.state != TaskState.PENDING) return@synchronized ClaimResult(t, false)
        if (at < t.cooldownUntilMillis) fail(DataError.COOLDOWN)
        verifyTrigger(s, t.request)
        val next = change(t, TaskState.EXECUTING, at, UUID.randomUUID().toString(), t.attempt + 1)
        replace(s, t, next); fact(DataFactKind.TASK_CLAIMED, next); ClaimResult(next, true)
    }

    /** Only an explicitly revalidated, known-not-dispatched failure can be resumed. The caller
     * must not use this to repeat a model failure. Existing confirmed segments are never reset. */
    fun resumeKnownFailure(scope: ConversationScope, taskId: String, previousClaimId: String): ClaimResult =
        synchronized(lock) {
            val at = now(); val s = state(at); val t = find(s, scope, taskId)
            if (t.state != TaskState.FAILED || t.claimId != previousClaimId || t.segments.isEmpty() ||
                t.segments.none { it.state == SegmentState.PREPARED } ||
                t.segments.any { it.state == SegmentState.PREPARED && it.originalText == null } ||
                t.attempt == Int.MAX_VALUE)
                return@synchronized ClaimResult(t, false)
            if (at < t.cooldownUntilMillis) fail(DataError.COOLDOWN)
            verifyTrigger(s, t.request)
            val next = change(t, TaskState.EXECUTING, at, UUID.randomUUID().toString(), t.attempt + 1)
            replace(s, t, next); fact(DataFactKind.TASK_CLAIMED, next); ClaimResult(next, true)
        }

    fun prepare(scope: ConversationScope, taskId: String, claimId: String, segments: List<String>,
                baseline: SendBaseline? = null, projection: String? = null): ReplyTask =
        synchronized(lock) {
            val at = now(); val s = state(at); val t = owned(s, scope, taskId, claimId, TaskState.EXECUTING)
            if (segments.isEmpty() || segments.size > MAX_SEGMENTS ||
                segments.any { it.isBlank() || it.length > 2000 }) fail(DataError.INVALID_EVIDENCE)
            require((baseline == null) == (projection == null))
            projection?.let(::requireHash)
            val hashes = segments.map(::hashText)
            if (t.segments.isNotEmpty()) {
                if (t.segments.map { it.textHash } != hashes) fail(DataError.CONFLICT)
                return@synchronized t
            }
            val next = change(t, t.state, at, segments = hashes.mapIndexed { i, h ->
                ReplySegment(i, h, SegmentState.PREPARED, originalText = segments[i],
                    inputSeed = kotlin.random.Random.nextLong())
            }, baseline = baseline, projection = projection)
            replace(s, t, next); next
        }

    /** Records only historical input readback; the transaction must recheck the exact editor
     * and continuation checkpoint before using this prefix. Never a write authorization. */
    fun recordInputProgress(scope: ConversationScope, taskId: String, claimId: String,
                            index: Int, confirmedPrefix: Int): ReplyTask = synchronized(lock) {
        val at = now(); val s = state(at); val t = owned(s, scope, taskId, claimId, TaskState.EXECUTING)
        val segment = t.segments.firstOrNull { it.state != SegmentState.CONFIRMED } ?: fail(DataError.INVALID_STATE)
        val original = segment.originalText ?: fail(DataError.INVALID_EVIDENCE)
        if (segment.index != index || segment.state != SegmentState.PREPARED || confirmedPrefix !in 0..original.length)
            fail(DataError.INVALID_EVIDENCE)
        if (segment.verifiedInputPrefix == confirmedPrefix) return@synchronized t
        val next = change(t, t.state, at, segments = t.segments.map {
            if (it.index == index) ReplySegment(index, it.textHash, SegmentState.PREPARED,
                originalText = original, inputSeed = it.inputSeed, verifiedInputPrefix = confirmedPrefix) else it
        })
        replace(s, t, next); next
    }

    /** Persist SEND_UNKNOWN BEFORE any possible platform dispatch. The returned ticket is only
     * data evidence; caller still needs actual runtime authorization and fresh page checks. */
    fun reserveDispatch(scope: ConversationScope, taskId: String, claimId: String,
                        index: Int, text: String, dispatchId: String, baseline: SendBaseline? = null): DispatchTicket = synchronized(lock) {
        requireId(dispatchId)
        val at = now(); val s = state(at); val t = owned(s, scope, taskId, claimId, TaskState.EXECUTING)
        val segment = t.segments.firstOrNull { it.state != SegmentState.CONFIRMED } ?: fail(DataError.INVALID_STATE)
        if (segment.index != index || segment.state != SegmentState.PREPARED || segment.textHash != hashText(text))
            fail(DataError.INVALID_EVIDENCE)
        if (s.tasks.any { it.request.scope == scope && it.segments.any { x -> x.dispatchId == dispatchId } })
            fail(DataError.CONFLICT)
        val next = change(t, TaskState.SEND_UNKNOWN, at, segments = t.segments.map {
            if (it.index == index) ReplySegment(index, it.textHash, SegmentState.SEND_UNKNOWN, dispatchId, baseline = baseline,
                originalText = it.originalText, inputSeed = it.inputSeed,
                verifiedInputPrefix = it.originalText?.length ?: 0) else it
        })
        replace(s, t, next); fact(DataFactKind.DISPATCH_RESERVED, next)
        DispatchTicket(scope, taskId, claimId, index, segment.textHash, dispatchId, baseline)
    }

    /** Only a fresh, independently confirmed receipt supplied by the transaction can resolve
     * an unknown send; gesture completion alone is not a receipt. Exact repeat is idempotent. */
    fun confirm(ticket: DispatchTicket, receipt: SendReceipt,
                continuation: SendBaseline? = null, projection: String? = null): ReplyTask = synchronized(lock) {
        val at = now(); val s = state(at); val t = find(s, ticket.scope, ticket.taskId)
        val segment = ticketSegment(t, ticket)
        require((continuation == null) == (projection == null))
        projection?.let(::requireHash)
        if (continuation != null && continuation.rows.lastOrNull() !=
                BaselineRow(receipt.observedMessageId, receipt.observedRevision)) fail(DataError.INVALID_EVIDENCE)
        if (hashText(receipt.confirmedText) != ticket.textHash ||
            segment.baseline?.rows?.any { it.messageId == receipt.observedMessageId } == true)
            fail(DataError.INVALID_EVIDENCE)
        if (segment.state == SegmentState.CONFIRMED && segment.receiptId == receipt.receiptId &&
            segment.confirmedMessageId == receipt.observedMessageId &&
            segment.confirmedRevision == receipt.observedRevision) return@synchronized t
        if (s.tasks.any { it.request.scope == ticket.scope && it.segments.any { x ->
                x.receiptId == receipt.receiptId || x.confirmedMessageId == receipt.observedMessageId
            } }) fail(DataError.CONFLICT)
        if (t.state != TaskState.SEND_UNKNOWN || segment.state != SegmentState.SEND_UNKNOWN)
            fail(DataError.INVALID_STATE)
        val updated = t.segments.map { if (it.index == ticket.index)
            ReplySegment(it.index, it.textHash, SegmentState.CONFIRMED, it.dispatchId, receipt.receiptId,
                receipt.observedMessageId, receipt.observedRevision, it.baseline) else it }
        val status = if (updated.all { it.state == SegmentState.CONFIRMED }) TaskState.COMPLETED else TaskState.EXECUTING
        val next = change(t, status, at, segments = updated,
            baseline = if (status == TaskState.COMPLETED) null else continuation,
            projection = if (status == TaskState.COMPLETED) null else projection)
        replace(s, t, next); fact(DataFactKind.SEND_CONFIRMED, next)
        if (status == TaskState.COMPLETED) fact(DataFactKind.TASK_COMPLETED, next)
        next
    }

    /** Recovery can retrieve the unresolved reservation for read-only confirmation, never
     * use it as permission to repeat the action. */
    fun unresolvedDispatch(scope: ConversationScope, taskId: String): DispatchTicket? = synchronized(lock) {
        val t = find(state(now()), scope, taskId)
        val seg = t.segments.singleOrNull { it.state == SegmentState.SEND_UNKNOWN } ?: return@synchronized null
        DispatchTicket(scope, taskId, checkNotNull(t.claimId), seg.index, seg.textHash, checkNotNull(seg.dispatchId), seg.baseline)
    }

    /** Only explicit platform evidence proving no dispatch is allowed here. An exception,
     * timeout, missing message or absent callback is not such proof. */
    fun confirmNotDispatched(ticket: DispatchTicket, cooldownUntilMillis: Long = 0): ReplyTask = synchronized(lock) {
        val at = now(); val s = state(at); val t = owned(s, ticket.scope, ticket.taskId, ticket.claimId, TaskState.SEND_UNKNOWN)
        val seg = ticketSegment(t, ticket)
        if (seg.state != SegmentState.SEND_UNKNOWN) fail(DataError.INVALID_STATE)
        val next = change(t, TaskState.FAILED, at, cooldown = cooldownUntilMillis, segments = t.segments.map {
            if (it.index == ticket.index) ReplySegment(it.index, it.textHash, SegmentState.PREPARED, originalText = it.originalText,
                inputSeed = it.inputSeed, verifiedInputPrefix = it.verifiedInputPrefix) else it
        })
        replace(s, t, next); fact(DataFactKind.TASK_FAILED, next); next
    }

    fun failBeforeDispatch(scope: ConversationScope, taskId: String, claimId: String,
                           cooldownUntilMillis: Long = 0): ReplyTask = synchronized(lock) {
        val at = now(); val s = state(at); val t = owned(s, scope, taskId, claimId, TaskState.EXECUTING)
        val next = change(t, TaskState.FAILED, at, cooldown = cooldownUntilMillis)
        replace(s, t, next); fact(DataFactKind.TASK_FAILED, next); next
    }

    /** Legitimate WAIT/DO_NOT_REPLY completes the task without creating a send receipt. */
    fun completeWithoutSend(scope: ConversationScope, taskId: String, claimId: String): ReplyTask =
        synchronized(lock) {
            val at = now(); val s = state(at); val t = owned(s, scope, taskId, claimId, TaskState.EXECUTING)
            if (t.segments.isNotEmpty()) fail(DataError.INVALID_STATE)
            val next = change(t, TaskState.COMPLETED, at)
            replace(s, t, next); fact(DataFactKind.TASK_COMPLETED, next); next
        }

    private fun verifyTrigger(s: State, request: ReplyRequest) {
        if (request.triggerMessageId == null) return
        val trigger = s.histories.singleOrNull { it.scope == request.scope }?.rows?.singleOrNull {
            it.stableMessageId == request.triggerMessageId
        } ?: fail(DataError.INVALID_EVIDENCE)
        if (trigger.direction != Direction.INCOMING || trigger.qualifiedText() == null ||
            trigger.contentRevision != request.triggerRevision) fail(DataError.INVALID_EVIDENCE)
    }
    private fun find(s: State, scope: ConversationScope, id: String) =
        s.tasks.singleOrNull { it.request.scope == scope && it.request.taskId == id } ?: fail(DataError.NOT_FOUND)
    private fun owned(s: State, scope: ConversationScope, id: String, claim: String, status: TaskState): ReplyTask =
        find(s, scope, id).also { if (it.claimId != claim || it.state != status) fail(DataError.INVALID_STATE) }
    private fun ticketSegment(t: ReplyTask, ticket: DispatchTicket): ReplySegment {
        val seg = t.segments.getOrNull(ticket.index) ?: fail(DataError.INVALID_EVIDENCE)
        if (t.claimId != ticket.claimId || seg.dispatchId != ticket.dispatchId || seg.textHash != ticket.textHash ||
            seg.baseline?.rows != ticket.baseline?.rows)
            fail(DataError.INVALID_EVIDENCE)
        return seg
    }
    private fun change(t: ReplyTask, status: TaskState, at: Long, claim: String? = t.claimId,
                       attempt: Int = t.attempt, cooldown: Long = t.cooldownUntilMillis,
                       segments: List<ReplySegment> = t.segments,
                       baseline: SendBaseline? = t.continuationBaseline,
                       projection: String? = t.continuationProjection): ReplyTask {
        require(cooldown >= 0)
        return ReplyTask(t.request, status, claim, attempt, t.createdAtMillis, maxOf(at, t.updatedAtMillis), cooldown,
            segments, baseline, projection)
    }
    private fun replace(s: State, old: ReplyTask, next: ReplyTask) =
        persist(State(s.histories, s.tasks.map { if (it === old) next else it }))
}
