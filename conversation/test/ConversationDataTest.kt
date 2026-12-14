package com.freedom.conversation

import com.freedom.conversation.api.*
import com.freedom.conversation.storage.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class ConversationDataTest {
    private class Memory : ConversationStorage {
        var encoded: ByteArray? = null
        var broken = false
        var failSave = false
        var failAfterSave = false
        var successfulWrites = 0
        override fun load(): State {
            check(!broken)
            return encoded?.let(ConversationCodec::decode) ?: State()
        }
        override fun save(state: State) {
            check(!failSave)
            encoded = ConversationCodec.encode(state)
            successfulWrites++
            check(!failAfterSave)
        }
    }
    private class Fixture(private val reportFacts: Boolean = true) {
        val disk = Memory()
        var time = 1000L
        val facts = mutableListOf<DataFact>()
        fun restart() = ConversationData(disk, { time }, if (reportFacts) ({ fact -> facts += fact }) else null)
        val data = restart()
        val scope = ConversationScope("momo", "account", "contact", "conversation")
        fun row(id: String?, text: String, index: Int = 0, batch: String = "batch-1",
                quality: Quality = Quality.VERIFIED, direction: Direction = Direction.INCOMING,
                kind: Kind = Kind.TEXT, timestamp: Long? = null) =
            MessageEvidence(batch, index, "visual-$index", hashText(text), id, direction,
                "verified-direction", kind, quality, text, text, time, timestamp)
        fun observe(vararg rows: MessageEvidence, replyRowIndices: Set<Int>? = null): LatestObservation =
            checkNotNull(data.reconcileLatest(scope, rows.toList(), replyRowIndices, replyRequested = replyRowIndices != null))
        fun saved(target: ConversationScope = scope) =
            disk.load().histories.singleOrNull { it.scope == target }?.rows.orEmpty()
        fun claim(id: String = "task", trigger: MessageEvidence? = null): ReplyTask {
            data.enqueue(ReplyRequest(scope, id, trigger?.let {
                listOf(BaselineRow(checkNotNull(it.stableMessageId), it.contentRevision))
            }.orEmpty()))
            return data.claim(scope, id).also { assertTrue(it.acquired) }.task
        }
        fun prepared(id: String = "task", texts: List<String> = listOf("回复")): ReplyTask {
            val t = claim(id)
            return data.prepare(scope, id, t.claimId!!, texts)
        }
        fun receipt(id: String = "receipt", observed: String = "sent1", text: String = "回复") =
            SendReceipt(id, observed, hashText(text), text)
    }

    private fun fails(expected: DataError, block: () -> Unit) {
        try { block(); fail("Expected " + expected.name) }
        catch (e: ConversationDataException) { assertEquals(expected, e.code) }
    }

    @Test fun roundCheckpointAndCompletedVisitCommitAtomicallyAcrossRestartAndLostAcknowledgement() {
        val f = Fixture()
        val owner = "business"
        val scope = ConversationScope("momo", "contact")
        val round = VisitRoundCheckpoint(owner, scope.platform, "round-1", "caller-state-0")
        val next = round.copy(payload = "caller-state-1")
        assertTrue(f.data.commitRound(null, round))
        val other = VisitRoundCheckpoint("other-business", scope.platform, "other-round", "opaque")
        assertTrue(f.data.commitRound(null, other))
        val original = f.data.rememberVisit(VisitCheckpoint(owner, scope.platform, "visit",
            hashText("name"), hashText("row")))
        val visit = f.data.bindVisit(original, scope.contactId)
        f.data.enqueue(ReplyRequest(scope, visit.taskId, emptyList()))
        val claim = f.data.claim(scope, visit.taskId).task
        f.data.prepare(scope, visit.taskId, claim.claimId!!, listOf("回复"))
        val ticket = f.data.reserveDispatch(scope, visit.taskId, claim.claimId!!, 0, "回复", "dispatch-round")
        assertFalse(f.restart().commitRound(round, next, visit))
        assertEquals(round, f.restart().roundCheckpoint(owner, scope.platform))
        assertEquals(listOf(visit), f.restart().pendingVisits(owner, scope.platform))
        val recovering = f.restart()
        recovering.confirm(ticket, f.receipt("round-receipt", "round-message"))
        f.disk.failSave = true
        fails(DataError.STORAGE_FAILED) { recovering.commitRound(round, next, visit) }
        f.disk.failSave = false
        assertEquals(round, f.restart().roundCheckpoint(owner, scope.platform))
        assertEquals(listOf(visit), f.restart().pendingVisits(owner, scope.platform))
        f.disk.failAfterSave = true
        fails(DataError.STORAGE_FAILED) { recovering.commitRound(round, next, visit) }
        f.disk.failAfterSave = false
        val restarted = f.restart()
        assertEquals(next, restarted.roundCheckpoint(owner, scope.platform))
        assertTrue(restarted.pendingVisits(owner, scope.platform).isEmpty())
        assertTrue(restarted.commitRound(round, next, visit))
        assertEquals(other, restarted.roundCheckpoint("other-business", scope.platform))
        assertEquals(TaskState.COMPLETED, restarted.task(scope, visit.taskId)?.state)
        assertFalse(restarted.commitRound(round, null))
        assertTrue(restarted.commitRound(next, null))
        assertNull(f.restart().roundCheckpoint(owner, scope.platform))
        assertEquals(other, f.restart().roundCheckpoint("other-business", scope.platform))
    }

    @Test fun roundCodecReadsLegacyV7AndProtectsReferencedCompletedTaskUntilVisitRetired() {
        val legacy = java.io.ByteArrayOutputStream()
        java.io.DataOutputStream(legacy).use { d ->
            d.writeInt(7); d.writeInt(0); d.writeInt(0); d.writeInt(0)
        }
        assertTrue(ConversationCodec.decode(legacy.toByteArray()).rounds.isEmpty())
        val f = Fixture()
        val scope = ConversationScope("momo", "contact")
        val visit = f.data.bindVisit(f.data.rememberVisit(VisitCheckpoint("business", "momo", "visit",
            hashText("name"), hashText("row"))), scope.contactId)
        val checkpoint = VisitRoundCheckpoint("business", "momo", "round", "state")
        assertTrue(f.data.commitRound(null, checkpoint))
        f.data.enqueue(ReplyRequest(scope, visit.taskId, emptyList()))
        val claim = f.data.claim(scope, visit.taskId).task
        f.data.prepare(scope, visit.taskId, claim.claimId!!, listOf("回复"))
        val ticket = f.data.reserveDispatch(scope, visit.taskId, claim.claimId!!, 0, "回复", "dispatch")
        f.data.confirm(ticket, f.receipt())
        f.time += RETENTION_MS + 1
        val restored = f.restart()
        assertEquals(TaskState.COMPLETED, restored.task(scope, visit.taskId)?.state)
        assertEquals(checkpoint, restored.roundCheckpoint("business", "momo"))
        assertTrue(restored.commitRound(checkpoint, checkpoint.copy(payload = "counted"), visit))
        assertNull(f.restart().task(scope, visit.taskId))
        assertTrue(f.restart().pendingVisits("business", "momo").isEmpty())
    }

    @Test fun storageFactsUseActualTaskAndDispatchIdentityWithoutCallerScope() {
        val f = Fixture()
        val task = f.prepared("scoped-task")
        val ticket = f.data.reserveDispatch(f.scope, task.request.taskId, task.claimId!!, 0, "回复", "dispatch-one")
        val reserved = f.facts.last { it.kind == DataFactKind.DISPATCH_RESERVED }
        assertEquals(hashText("scoped-task"), reserved.taskDigest)
        assertEquals(hashText("dispatch-one"), reserved.dispatchDigest)
        f.data.confirm(ticket, f.receipt())
        val confirmed = f.facts.last { it.kind == DataFactKind.SEND_CONFIRMED }
        assertEquals(reserved.taskDigest, confirmed.taskDigest)
        assertEquals(reserved.dispatchDigest, confirmed.dispatchDigest)
        f.disk.failSave = true
        fails(DataError.STORAGE_FAILED) { f.claim("failed-task") }
        assertEquals(hashText("failed-task"), f.facts.last().taskDigest)
        assertTrue(f.facts.last().faultConfirmed)
        assertFalse(reserved.faultConfirmed)
        assertFalse(confirmed.faultConfirmed)
        f.disk.failSave = false
        f.claim("independent-task")
        assertEquals(hashText("independent-task"), f.facts.last().taskDigest)
        assertNull(f.facts.last().dispatchDigest)

        val without = Fixture(reportFacts = false)
        val prepared = without.prepared("scoped-task")
        val reservedWithout = without.data.reserveDispatch(without.scope, prepared.request.taskId,
            prepared.claimId!!, 0, "回复", "dispatch-one")
        assertEquals(TaskState.COMPLETED, without.data.confirm(reservedWithout, without.receipt()).state)
        assertEquals(TaskState.COMPLETED, without.restart().task(without.scope, "scoped-task")?.state)
        without.disk.failSave = true
        fails(DataError.STORAGE_FAILED) { without.claim("failed-task") }
        assertTrue(without.facts.isEmpty())
    }

    @Test fun visitIntentSurvivesRestartBindsOnceAndClearsWithoutDeletingMessageState() {
        val f = Fixture()
        val scope = ConversationScope(f.scope.platform, f.scope.contactId)
        val v = VisitCheckpoint("business", scope.platform, "visit-1",
            hashText("nickname"), hashText("row"))
        assertEquals(v, f.data.rememberVisit(v))
        assertEquals(v, f.data.rememberVisit(v))
        val restarted = f.restart()
        assertEquals(listOf(v), restarted.pendingVisits("business", scope.platform))
        assertTrue(restarted.pendingVisits("other-business", scope.platform).isEmpty())
        val bound = restarted.bindVisit(v, f.scope.contactId)
        assertEquals(f.scope.contactId, bound.contactId)
        fails(DataError.CONFLICT) { restarted.bindVisit(v, "another-contact") }
        assertFalse(restarted.clearVisit(v))
        restarted.enqueue(ReplyRequest(scope, v.taskId, emptyList()))
        val reopened = f.restart()
        assertEquals(listOf(bound), reopened.pendingVisits("business", scope.platform))
        assertTrue(reopened.clearVisit(bound))
        assertTrue(f.restart().pendingVisits("business", scope.platform).isEmpty())
        assertNotNull(f.restart().task(scope, v.taskId))
    }

    @Test fun identityRecordSurvivesVisitCleanupHistoryExpiryAndRestart() {
        val f = Fixture()
        val platform = f.scope.platform
        val id = "12345678"
        val v = VisitCheckpoint("business", platform, "visit-id", hashText("新用户"), hashText("row"))
        assertNull(f.data.lookupContactId(platform, "新用户"))
        f.data.rememberVisit(v)
        val bound = f.data.bindVisit(v, id)
        f.data.rememberIdentity(platform, "新用户", id)
        assertTrue(f.disk.load().histories.isEmpty())
        assertEquals(id, f.restart().lookupContactId(platform, "新用户"))
        f.observe(f.row(null, "历史"))
        assertTrue(f.data.clearVisit(bound))
        f.time += RETENTION_MS
        val reopened = f.restart()
        assertEquals(id, reopened.lookupContactId(platform, "新用户"))
        assertTrue(reopened.pendingVisits("business", platform).isEmpty())
        assertTrue(f.disk.load().histories.isEmpty())
    }

    @Test fun identityLookupPreservesSameNameAmbiguityAndUpdatesById() {
        val f = Fixture()
        f.data.rememberIdentity("momo", "同名", "12345678")
        f.data.rememberIdentity("momo", "同名", "87654321")
        f.data.rememberIdentity("other", "同名", "12345678")
        assertNull(f.data.lookupContactId("momo", "同名"))
        assertEquals("12345678", f.data.lookupContactId("other", "同名"))
        f.data.rememberIdentity("momo", "新昵称", "12345678")
        val reopened = f.restart()
        assertEquals("12345678", reopened.lookupContactId("momo", "新昵称"))
        assertEquals("87654321", reopened.lookupContactId("momo", "同名"))
        reopened.rememberIdentity("momo", "新昵称", "12345678")
        assertEquals(3, f.disk.load().identities.size)
        assertNull(reopened.lookupContactId("momo", "从未见过"))
    }

    @Test fun identityCodecReadsVersionSevenAndDoesNotPublishFailedWrites() {
        val f = Fixture()
        val old = java.io.ByteArrayOutputStream()
        java.io.DataOutputStream(old).use { d ->
            d.writeInt(7)
            d.writeInt(0)
            d.writeInt(0)
            d.writeInt(0)
        }
        f.disk.encoded = old.toByteArray()
        assertNull(f.data.lookupContactId("momo", "新用户"))
        f.disk.failSave = true
        fails(DataError.STORAGE_FAILED) { f.data.rememberIdentity("momo", "新用户", "12345678") }
        f.disk.failSave = false
        assertNull(f.restart().lookupContactId("momo", "新用户"))
        f.data.rememberIdentity("momo", "新用户", "12345678")
        assertEquals("12345678", f.restart().lookupContactId("momo", "新用户"))
        val identity = f.disk.load().identities.single()
        assertTrue(runCatching { ConversationCodec.encode(State(identities = listOf(identity, identity))) }.isFailure)
        f.disk.broken = true
        fails(DataError.STORAGE_FAILED) { f.restart().lookupContactId("momo", "新用户") }
    }

    @Test fun retiredVisitCountIsDiscardedWithoutLosingIdentityOrTaskBinding() {
        val f = Fixture()
        val original = VisitCheckpoint("business", "momo", "visit", hashText("name"), hashText("row"))
        val second = original.copy(taskId = "second")
        f.data.rememberVisit(original)
        f.data.rememberVisit(second)
        assertEquals(setOf(original, second), f.restart().pendingVisits("business", "momo").toSet())
        val visit = original.copy(contactId = "12345678", replyTaskId = "continued-task")
        val continued = visit.copy(taskId = "second", ownsContinuedReply = true)

        fun fixture(version: Int, firstCount: Int?, secondCount: Int?): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            java.io.DataOutputStream(out).use { d ->
                d.writeInt(version)
                d.writeInt(0) // histories
                d.writeInt(0) // tasks
                d.writeInt(2)
                listOf(visit to firstCount, continued to secondCount).forEach { (v, count) ->
                    listOf(v.owner, v.platform, v.taskId, v.nameKey, v.rowKey).forEach(d::writeUTF)
                    if (version == 6) d.writeInt(checkNotNull(count))
                    else if (version < 15) {
                        d.writeBoolean(count != null)
                        count?.let(d::writeInt)
                    }
                    d.writeBoolean(true); d.writeUTF(checkNotNull(v.contactId))
                    d.writeBoolean(true); d.writeUTF(checkNotNull(v.replyTaskId))
                    if (version >= 14) d.writeBoolean(v.ownsContinuedReply)
                }
                if (version >= 14) repeat(3) { d.writeInt(0) } // identities, rounds, ledger
            }
            return out.toByteArray()
        }

        val expectedLegacy = listOf(visit, continued.copy(ownsContinuedReply = false))
        assertEquals(expectedLegacy, ConversationCodec.decode(fixture(6, 2, 49)).visits)
        assertEquals(expectedLegacy, ConversationCodec.decode(fixture(7, null, 49)).visits)
        val migrated = ConversationCodec.decode(fixture(14, 49, null))
        assertEquals(listOf(visit, continued), migrated.visits)
        val encoded = ConversationCodec.encode(migrated)
        assertArrayEquals(fixture(15, null, null), encoded)
        assertEquals(migrated.visits, ConversationCodec.decode(encoded).visits)
        assertTrue(runCatching { ConversationCodec.decode(fixture(6, 0, 49)) }.isFailure)
        assertTrue(runCatching { ConversationCodec.decode(fixture(14, -1, null)) }.isFailure)
        assertTrue(runCatching { ConversationCodec.decode(encoded.copyOf(encoded.size - 1)) }.isFailure)
    }

    @Test fun currentSnapshotRangeWinsOverMissingHistoricalInsertion() {
        val f = Fixture()
        f.observe(f.row(null, "你好", 0),
            f.row(null, "哈喽", 1, direction = Direction.OUTGOING),
            f.row(null, "在干嘛", 2))
        f.time++
        val fresh = listOf(f.row(null, "你好", 0, "fresh"),
            f.row(null, "哈喽", 1, "fresh", direction = Direction.OUTGOING),
            f.row(null, "哈哈", 2, "fresh", direction = Direction.OUTGOING),
            f.row(null, "在干嘛", 3, "fresh"),
            f.row(null, "怎么不说话", 4, "fresh"))
        assertNull(f.data.reconcileLatest(f.scope, fresh, setOf(5), true))
        assertNull(f.data.reconcileLatest(f.scope, fresh, setOf(2), true))
        assertNull(f.data.reconcileLatest(f.scope, fresh, setOf(3)))
        val actual = checkNotNull(f.data.reconcileLatest(f.scope, fresh, setOf(3, 4), true))
        assertEquals(listOf("在干嘛", "怎么不说话"), actual.replyRows.map { it.rawText })
        assertEquals(fresh.map { it.rawText }, actual.context.map { it.text })
        assertEquals(fresh.map { it.rawText }, f.saved().takeLast(fresh.size).map { it.rawText })
        val same = checkNotNull(f.restart().reconcileLatest(f.scope, fresh, setOf(3, 4), true))
        assertEquals(actual.replyRows.map { it.stableMessageId }, same.replyRows.map { it.stableMessageId })
    }

    @Test fun emptyAndNontextCurrentRangesDoNotRequireHistoricalAlignment() {
        val f = Fixture()
        f.observe(f.row(null, "旧记忆"))
        f.time++
        val fresh = listOf(f.row(null, "已发", 0, "fresh", direction = Direction.OUTGOING),
            f.row(null, "😊", 1, "fresh", quality = Quality.NOT_TEXT, kind = Kind.EMOJI))
        val nontext = checkNotNull(f.data.reconcileLatest(f.scope, fresh, setOf(1), true))
        assertEquals(Kind.EMOJI, nontext.replyRows.single().kind)
        assertTrue(f.disk.load().histories.single().pendingReplyIds.isEmpty())
        assertEquals(listOf("已发"), nontext.context.map { it.text })
        val replay = checkNotNull(f.restart().reconcileLatest(f.scope, fresh, setOf(1), true))
        assertEquals(nontext.replyRows.single().stableMessageId, replay.replyRows.single().stableMessageId)
        val before = f.saved().map { it.stableMessageId }
        val empty = checkNotNull(f.restart().reconcileLatest(f.scope, emptyList(), emptySet(), true))
        assertTrue(empty.replyRows.isEmpty())
        assertEquals(before, f.saved().map { it.stableMessageId })
    }

    @Test fun clockRollbackDoesNotGiveChatMemoryAVetoOverCurrentFacts() {
        val f = Fixture()
        f.observe(f.row(null, "旧记忆"))
        f.time--
        val noText = checkNotNull(f.data.reconcileLatest(f.scope, listOf(
            f.row(null, "当前出站", 0, "rollback", direction = Direction.OUTGOING),
            f.row(null, "😊", 1, "rollback", quality = Quality.NOT_TEXT, kind = Kind.EMOJI)
        ), setOf(1), true))
        assertTrue(noText.replyRows.single().nonReplyMedia)
        assertTrue(f.disk.load().histories.single().pendingReplyIds.isEmpty())
        f.time--
        val newText = checkNotNull(f.restart().reconcileLatest(f.scope, listOf(
            f.row(null, "当前出站", 0, "new", direction = Direction.OUTGOING),
            f.row(null, "现在的正文", 1, "new")
        ), setOf(1), true))
        assertEquals("现在的正文", newText.replyRows.single().qualifiedText())
        assertNotNull(newText.replyRows.single().stableMessageId)

        // Clock order is not occurrence identity. Keep the original pending
        // identity under rollback, and accept a genuinely appended occurrence.
        val pending = Fixture()
        val first = pending.observe(pending.row(null, "待处理"), replyRowIndices = setOf(0))
        val firstId = checkNotNull(first.rows.single().stableMessageId)
        pending.time--
        val restored = pending.restart()
        val repeated = checkNotNull(restored.reconcileLatest(pending.scope,
            listOf(pending.row(null, "待处理", batch = "rollback")), setOf(0), true))
        assertEquals(firstId, repeated.replyRows.single().stableMessageId)
        assertEquals(listOf(firstId), pending.disk.load().histories.single().pendingReplyIds)
        val appended = checkNotNull(restored.reconcileLatest(pending.scope, listOf(
            pending.row(null, "待处理", 0, "appended"),
            pending.row(null, "新增", 1, "appended")
        ), setOf(0, 1), true))
        assertEquals(firstId, appended.replyRows.first().stableMessageId)
        assertNotEquals(firstId, appended.replyRows.last().stableMessageId)
        val ids = appended.replyRows.map { checkNotNull(it.stableMessageId) }
        assertEquals(ids, pending.disk.load().histories.single().pendingReplyIds)
        // The real pending identity still cannot be silently replaced by an
        // unaligned observation, regardless of its wall-clock time.
        assertNull(restored.reconcileLatest(pending.scope,
            listOf(pending.row(null, "无独立锚点", batch = "unbound")), setOf(0), true))
        assertEquals(ids, pending.disk.load().histories.single().pendingReplyIds)
    }

    @Test fun clockRollbackDoesNotReplaceUnknownSendIdentityOrReceipt() {
        val f = Fixture()
        val before = f.observe(
            f.row(null, "回复", 0, direction = Direction.OUTGOING),
            f.row(null, "当前来信", 1)
        )
        val baseline = SendBaseline(before.rows.map {
            BaselineRow(checkNotNull(it.stableMessageId), it.contentRevision)
        })
        val task = f.claim(trigger = before.rows.last())
        val claim = checkNotNull(task.claimId)
        val basis = checkNotNull(f.data.draftBasis(f.scope, task.request.taskId, baseline))
        f.data.prepare(f.scope, task.request.taskId, claim, listOf("回复"), baseline,
            basis, ReplyTask.Generation.REMOTE)
        val ticket = f.data.reserveDispatch(f.scope, task.request.taskId, claim, 0,
            "回复", "rollback-dispatch", baseline)
        f.time--
        val restored = f.restart()
        val recovered = checkNotNull(restored.unresolvedDispatch(f.scope, task.request.taskId))
        assertEquals(ticket.dispatchId, recovered.dispatchId)
        assertEquals(baseline.rows, recovered.baseline!!.rows)
        assertFalse(restored.claim(f.scope, task.request.taskId).acquired)
        val after = checkNotNull(restored.reconcileLatest(f.scope, listOf(
            f.row(null, "回复", 0, "rollback", direction = Direction.OUTGOING),
            f.row(null, "当前来信", 1, "rollback"),
            f.row(null, "回复", 2, "rollback", direction = Direction.OUTGOING)
        )))
        assertEquals(baseline.rows.map { it.messageId }, after.rows.take(2).map { it.stableMessageId })
        val sent = after.rows.last()
        val sentId = checkNotNull(sent.stableMessageId)
        assertFalse(baseline.rows.any { it.messageId == sentId })
        fails(DataError.INVALID_EVIDENCE) {
            restored.confirm(recovered, f.receipt(observed = baseline.rows.first().messageId))
        }
        assertEquals(TaskState.SEND_UNKNOWN, restored.task(f.scope, task.request.taskId)!!.state)
        val receipt = SendReceipt("new-receipt", sentId, sent.contentRevision, "回复")
        val done = restored.confirm(recovered, receipt)
        assertEquals(TaskState.COMPLETED, done.state)
        assertEquals(sentId, done.segments.single().confirmedMessageId)
        assertEquals(TaskState.COMPLETED, f.restart().confirm(recovered, receipt).state)
    }

    @Test fun ambiguousReservedRevisionAcceptsCurrentFactsWithoutInventingIdentity() {
        val f = Fixture()
        val old = f.observe(f.row(null, "同文", 0),
            f.row(null, "旧尾", 1, direction = Direction.OUTGOING))
        val target = old.rows.first()
        val id = checkNotNull(target.stableMessageId)
        val task = f.claim(trigger = target)
        f.data.rejectGeneration(f.scope, task.request.taskId, checkNotNull(task.claimId),
            ReplyTask.Generation.SAFETY_REJECTED, listOf(id))
        f.time++
        val fresh = listOf(f.row(null, "当前出站", 0, "fresh", direction = Direction.OUTGOING),
            f.row(null, "同文", 1, "fresh"))
        val before = f.saved().map { it.stableMessageId }
        val actual = checkNotNull(f.restart().reconcileLatest(f.scope, fresh, setOf(1), true))
        assertEquals("同文", actual.rows.last().qualifiedText())
        assertTrue(actual.rows.all { it.stableMessageId == null })
        assertTrue(actual.replyRows.isEmpty())
        assertFalse(actual.replySettled)
        assertTrue(f.disk.load().histories.single().pendingReplyIds.isEmpty())
        assertEquals(before, f.saved().map { it.stableMessageId })
        assertTrue(checkNotNull(f.restart().task(f.scope, task.request.taskId)).safetyTerminal)

        // Independent ordered evidence proves a distinct occurrence despite the same revision.
        f.time++
        val separated = checkNotNull(f.restart().reconcileLatest(f.scope, listOf(
            f.row(null, "同文", 0, "separated"),
            f.row(null, "旧尾", 1, "separated", direction = Direction.OUTGOING),
            f.row(null, "同文", 2, "separated")
        ), setOf(2), true))
        val distinct = separated.replyRows.single()
        assertEquals(target.contentRevision, distinct.contentRevision)
        assertNotNull(distinct.stableMessageId)
        assertNotEquals(id, distinct.stableMessageId)
        assertEquals(id, separated.rows.first().stableMessageId)
        assertTrue(checkNotNull(f.restart().task(f.scope, task.request.taskId)).safetyTerminal)
    }

    @Test fun visitRetainsCanonicalReplyTaskWhenExistingTriggerDeduplicates() {
        val f = Fixture()
        val scope = ConversationScope(f.scope.platform, f.scope.contactId)
        val observed = checkNotNull(f.data.reconcileLatest(scope, listOf(f.row(null, "消息")), setOf(0), true)).rows.single()
        val trigger = checkNotNull(observed.stableMessageId)
        val original = f.data.enqueue(ReplyRequest(scope, "original", listOf(BaselineRow(trigger, observed.contentRevision))))
        val v = f.data.rememberVisit(VisitCheckpoint("business", scope.platform,
            "visit-alias", hashText("name"), hashText("row")))
        f.data.bindVisit(v, f.scope.contactId)
        val duplicate = f.data.enqueue(ReplyRequest(scope, v.taskId, listOf(BaselineRow(trigger, observed.contentRevision))))
        assertEquals(original.request.taskId, duplicate.request.taskId)
        val restart = f.restart()
        val saved = restart.pendingVisits("business", scope.platform).single()
        assertEquals("original", saved.replyTaskId)
        assertFalse(saved.ownsContinuedReply)
        assertFalse(saved.ownsReplyTask)
        assertNotNull(restart.task(scope, checkNotNull(saved.replyTaskId)))
        assertNull(restart.task(scope, v.taskId))
        assertTrue(restart.clearVisit(saved))
        assertNotNull(f.restart().task(scope, "original"))
    }

    @Test fun directConversationUsesPeerIdentityWithoutLoginAndPreservesLegacyPartition() {
        val f = Fixture()
        val scope = ConversationScope("momo", "contact")
        assertEquals(scope, ConversationScope("momo", "contact"))
        assertNotEquals(scope, ConversationScope("momo", "other"))
        assertNotEquals(scope, ConversationScope("other-platform", "contact"))
        assertNotEquals(scope, f.scope)
        f.observe(f.row(null, "旧分区"))
        val current = checkNotNull(f.restart().reconcileLatest(scope, listOf(f.row(null, "新消息")), setOf(0), true))
        assertFalse(current.existingContact)
        assertEquals(listOf("新消息"), current.context.map { it.text })
        assertEquals(listOf("旧分区"), f.saved().map { it.rawText })
    }

    @Test fun visitWriteFailureDoesNotAuthorizeAnUnpersistedIntent() {
        val f = Fixture()
        val v = VisitCheckpoint("business", "momo", "visit", hashText("name"), hashText("row"))
        f.disk.failSave = true
        fails(DataError.STORAGE_FAILED) { f.data.rememberVisit(v) }
        f.disk.failSave = false
        assertTrue(f.restart().pendingVisits("business", "momo").isEmpty())
        assertEquals(v, f.data.rememberVisit(v))
    }

    @Test fun scopesAreIsolatedAndUnprovenRowsAreNotPermanentAnchors() {
        val f = Fixture()
        assertNull(f.data.reconcileLatest(f.scope, listOf(f.row("caller-id", "消息"))))
        assertTrue(f.saved().isEmpty())
        val first = f.observe(f.row(null, "前"), f.row(null, "消息", 1), f.row(null, "消息", 2))
        assertEquals(3, f.saved().size)
        val other = ConversationScope("momo", "other", "contact", "conversation")
        assertTrue(f.saved(other).isEmpty())
        f.time++
        val ambiguous = listOf(f.row(null, "消息", 0, "batch-2"), f.row(null, "消息", 1, "batch-2"))
        assertNull(f.data.reconcileLatest(f.scope, ambiguous))
        assertEquals(first.rows.map { it.stableMessageId }, f.saved().map { it.stableMessageId })
        val isolated = f.data.reconcileLatest(other, listOf(f.row(null, "消息")), setOf(0), true)!!
        assertFalse(isolated.existingContact)
        assertTrue(isolated.rows.none { row -> first.rows.any { it.stableMessageId == row.stableMessageId } })
    }

    @Test fun latestLocalIdentityUsesOrderedOverlapAndRejectsAmbiguousRepeatedContent() {
        val f = Fixture()
        fun rows(batch: String, vararg values: String) =
            values.mapIndexed { i, text -> f.row(null, text, i, batch) }
        val first = f.data.reconcileLatest(f.scope, rows("first", "甲", "一样", "一样"))!!
        assertFalse(first.existingContact)
        assertEquals(3, first.rows.map { it.stableMessageId }.distinct().size)
        f.time++
        val repeated = f.restart().reconcileLatest(f.scope, rows("second", "甲", "一样", "一样"),
            admitted = first)!!
        assertFalse(repeated.reused) // repeated last content must use the original alignment rule
        assertEquals(first.rows.map { it.stableMessageId }, repeated.rows.map { it.stableMessageId })
        val appended = f.restart().reconcileLatest(f.scope, rows("third", "甲", "一样", "一样", "新消息"),
            admitted = repeated)!!
        assertFalse(appended.reused)
        assertEquals(first.rows.map { it.stableMessageId }, appended.rows.dropLast(1).map { it.stableMessageId })
        assertFalse(first.rows.any { it.stableMessageId == appended.rows.last().stableMessageId })
        val ambiguous = f.restart().reconcileLatest(f.scope, rows("ambiguous", "一样", "一样"), admitted = appended)
        assertNull(ambiguous)
        f.time++
        val shifted = f.restart().reconcileLatest(f.scope, rows("shifted", "一样", "新消息", "后一条"))!!
        assertEquals(listOf("甲", "一样", "一样", "新消息", "后一条"), shifted.context.map { it.text })
        f.time++
        val shiftedAgain = f.restart().reconcileLatest(f.scope, rows("shifted-again", "新消息", "后一条", "最后"))!!
        assertEquals(listOf("甲", "一样", "一样", "新消息", "后一条", "最后"), shiftedAgain.context.map { it.text })
        f.time++
        val detached = f.restart().reconcileLatest(f.scope, rows("detached", "未见过的最新未读"), setOf(0), true)!!
        assertEquals(listOf("未见过的最新未读"), detached.context.map { it.text })
        assertTrue(detached.existingContact)
        assertNull(f.restart().reconcileLatest(f.scope, rows("stale", "一样"), setOf(0), true))
        val other = ConversationScope("momo", "other", "contact", "conversation")
        val isolated = f.restart().reconcileLatest(other, rows("isolated", "甲"), setOf(0), true)!!
        assertFalse(isolated.existingContact)
        assertNotEquals(first.rows.first().stableMessageId, isolated.rows.first().stableMessageId)
        f.time++
        // Use the reloaded owner, never the old pre-restart in-memory snapshot.
        // Same text and row count in another scope still cannot transfer identity.
        val reloaded = f.restart()
        val third = ConversationScope("momo", "third", "contact", "conversation")
        val separate = reloaded.reconcileLatest(third, rows("separate", "甲"), setOf(0), true)!!
        assertNotEquals(isolated.rows.single().stableMessageId, separate.rows.single().stableMessageId)
        val wrongScope = reloaded.reconcileLatest(other, rows("wrong-scope", "甲"), admitted = separate)!!
        assertFalse(wrongScope.reused)
        assertEquals(isolated.rows.single().stableMessageId, wrongScope.rows.single().stableMessageId)
        val repeatedOnly = Fixture()
        fun repeatedRows(batch: String, vararg texts: String) =
            texts.mapIndexed { i, text -> repeatedOnly.row(null, text, i, batch) }
        val old = repeatedOnly.data.reconcileLatest(repeatedOnly.scope, repeatedRows("old", "一样", "一样"))!!
        repeatedOnly.time++
        val fresh = repeatedOnly.data.reconcileLatest(repeatedOnly.scope,
            repeatedRows("new", "一样", "一样", "独立未读"), setOf(2), true)!!
        assertEquals(listOf("独立未读"), fresh.replyRows.map { it.rawText })
        assertEquals(listOf("一样", "一样", "独立未读"), fresh.context.map { it.text })
        assertTrue(old.rows.none { it.stableMessageId == fresh.replyRows.single().stableMessageId })
        val again = repeatedOnly.restart().reconcileLatest(repeatedOnly.scope,
            repeatedRows("again", "一样", "一样", "独立未读"))!!
        assertEquals(fresh.rows.map { it.stableMessageId }, again.rows.map { it.stableMessageId })
        assertEquals(5, repeatedOnly.saved().size)
        // A live task protects actual identities even when the current range is known.
        val late = Fixture()
        val prior = late.observe(late.row(null, "已有"))
        late.claim(trigger = prior.rows.single())
        late.time++
        val tooLate = listOf(late.row(null, "未知前文", 0, "late"),
            late.row(null, "已有", 1, "late"))
        assertNull(late.data.reconcileLatest(late.scope, tooLate, setOf(0, 1), true))
        assertEquals(prior.rows.single().stableMessageId, late.saved().single().stableMessageId)
    }

    @Test fun firstContactUsesOnlyTheCurrentSelectedRange() {
        val f = Fixture()
        val actual = f.observe(
            f.row(null, "旧入站", 0),
            f.row(null, "自己发送", 1, direction = Direction.OUTGOING),
            f.row(null, "新入站一", 2),
            f.row(null, "新入站二", 3),
            replyRowIndices = setOf(2, 3)
        )
        assertFalse(actual.existingContact)
        assertEquals(4, actual.rows.size)
        assertEquals(listOf("新入站一", "新入站二"), actual.replyRows.map { it.rawText })
        assertEquals(actual.rows.drop(2).map { it.stableMessageId }, actual.replyRows.map { it.stableMessageId })
        // Mixed incoming content keeps its original classification; only the
        // existing ordinary projection enters AI context. An unavailable OCR
        // row is not invented as an emoji or a text projection.
        val mixed = Fixture()
        val batch = "mixed"
        val recognized = MessageEvidence(batch, 1, "visual-1", hashText("本🈷️有空吗"), null,
            Direction.INCOMING, "verified-direction", Kind.TEXT, Quality.VERIFIED,
            "本🈷️有空吗", "本月有空吗", mixed.time, null, ProjectionCoverage.COMPLETE, 0.5f)
        val noText = MessageEvidence(batch, 2, "visual-2", hashText("😊"), null,
            Direction.INCOMING, "verified-direction", Kind.EMOJI, Quality.NOT_TEXT, "😊", null, mixed.time)
        val unavailable = MessageEvidence(batch, 3, "visual-3", hashText(""), null,
            Direction.INCOMING, "verified-direction", Kind.UNKNOWN, Quality.UNRESOLVED, null, null, mixed.time)
        val observed = checkNotNull(mixed.data.reconcileLatest(mixed.scope,
            listOf(mixed.row(null, "旧回复", 0, batch, direction = Direction.OUTGOING),
                recognized, noText, unavailable), setOf(1, 2, 3), true))
        assertEquals(listOf(Kind.TEXT, Kind.EMOJI, Kind.UNKNOWN), observed.replyRows.map { it.kind })
        assertEquals(listOf("旧回复", "本月有空吗"), observed.context.map { it.text })
        assertEquals(listOf("本月有空吗"), observed.replyRows.mapNotNull { it.qualifiedText() })
        val trigger = observed.replyRows.first()
        val task = mixed.data.enqueue(ReplyRequest(mixed.scope, "mixed-task", listOf(BaselineRow(checkNotNull(trigger.stableMessageId), trigger.contentRevision))))
        assertTrue(mixed.data.claim(mixed.scope, task.request.taskId).acquired)

        val noTrigger = Fixture()
        val noReply = checkNotNull(noTrigger.data.reconcileLatest(noTrigger.scope,
            listOf(noTrigger.row(null, "自己发送", direction = Direction.OUTGOING)), emptySet(), true))
        assertTrue(noReply.replyRows.isEmpty())
        assertEquals("自己发送", noTrigger.saved().single().rawText)
    }

    @Test fun currentSelectedOccurrencesReuseIdentityWithoutReSelectingHistory() {
        val f = Fixture()
        val first = f.observe(
            f.row(null, "前文", 0),
            f.row(null, "一样", 1),
            f.row(null, "已回复", 2, direction = Direction.OUTGOING)
        )
        f.time++
        val fresh = listOf(
            f.row(null, "前文", 0, "new"),
            f.row(null, "一样", 1, "new"),
            f.row(null, "已回复", 2, "new", direction = Direction.OUTGOING),
            f.row(null, "一样", 3, "new"),
            f.row(null, "新消息", 4, "new")
        )
        val actual = checkNotNull(f.data.reconcileLatest(f.scope, fresh, setOf(3, 4), true))
        assertTrue(actual.existingContact)
        assertEquals(listOf("一样", "新消息"), actual.replyRows.map { it.rawText })
        assertNotEquals(first.rows[1].stableMessageId, actual.replyRows.first().stableMessageId)
        assertEquals(first.rows.map { it.stableMessageId }, actual.rows.take(3).map { it.stableMessageId })
        val trigger = actual.replyRows.last()
        val task = f.data.enqueue(ReplyRequest(f.scope, "task", listOf(BaselineRow(checkNotNull(trigger.stableMessageId), trigger.contentRevision))))
        val replay = checkNotNull(f.restart().reconcileLatest(f.scope, fresh, setOf(3, 4), true))
        // The unclaimed first arrival remains actionable after the last one was reserved.
        assertEquals(actual.replyRows.first().stableMessageId, replay.replyRows.single().stableMessageId)
        assertEquals(task.request.taskId, f.restart().enqueue(ReplyRequest(f.scope, "replay",
            listOf(BaselineRow(checkNotNull(trigger.stableMessageId), trigger.contentRevision)))).request.taskId)
        f.time++
        val later = fresh.mapIndexed { index, row ->
            f.row(null, checkNotNull(row.rawText), index, "later", direction = row.direction)
        } + f.row(null, "另一个新消息", 5, "later")
        val laterIntake = checkNotNull(f.restart().reconcileLatest(f.scope, later, setOf(3, 4, 5), true))
        assertEquals(listOf("一样", "另一个新消息"), laterIntake.replyRows.map { it.rawText })
        val unknown = Fixture()
        val unknownRange = checkNotNull(unknown.data.reconcileLatest(unknown.scope,
            listOf(unknown.row(null, "当前范围未知")), replyRequested = true))
        assertTrue(unknownRange.replyRows.isEmpty())
        assertTrue(unknown.disk.load().histories.single().pendingReplyIds.isEmpty())
    }

    @Test fun repeatedObservationAndOcrRevisionAreNotNewMessagesButSameTextCanBeDistinct() {
        val f = Fixture()
        fun rows(batch: String, middle: String) = listOf("前", middle, "锚", "一样")
            .mapIndexed { i, text -> f.row(null, text, i, batch) }
        val initial = f.data.reconcileLatest(f.scope, rows("first", "一样"))!!
        assertEquals(4, initial.rows.map { it.stableMessageId }.distinct().size)
        f.time++
        val again = f.data.reconcileLatest(f.scope, rows("again", "一样"))!!
        assertEquals(initial.rows.map { it.stableMessageId }, again.rows.map { it.stableMessageId })
        f.time++
        val revised = f.restart().reconcileLatest(f.scope, rows("revised", "修正"))!!
        assertEquals(initial.rows.map { it.stableMessageId }, revised.rows.map { it.stableMessageId })
        assertEquals(4, f.saved().size)
        assertEquals("修正", f.saved()[1].rawText)
        assertEquals("一样", f.saved().last().rawText)

        // A failed OCR row bracketed by unchanged independent anchors must
        // not prevent reconciliation of a new incoming text.
        f.time++
        val failed = MessageEvidence("failure", 1, "visual-1", hashText(""), null,
            Direction.INCOMING, "verified-direction", Kind.UNKNOWN, Quality.UNRESOLVED, null, null, f.time)
        val fresh = listOf(f.row(null, "前", 0, "failure"), failed,
            f.row(null, "锚", 2, "failure"), f.row(null, "一样", 3, "failure"),
            f.row(null, "新正文", 4, "failure"))
        val recovered = checkNotNull(f.restart().reconcileLatest(f.scope, fresh, setOf(4), true))
        assertEquals(initial.rows.map { it.stableMessageId }, recovered.rows.take(4).map { it.stableMessageId })
        assertEquals(listOf("新正文"), recovered.replyRows.map { it.qualifiedText() })
        assertNull(recovered.rows[1].qualifiedText())
        f.time++
        val restored = rows("restored", "修正") + f.row(null, "新正文", 4, "restored")
        val restoredResult = checkNotNull(f.restart().reconcileLatest(f.scope, restored))
        assertEquals(recovered.rows.map { it.stableMessageId }, restoredResult.rows.map { it.stableMessageId })
    }

    @Test fun currentRowsWinAndHistoryRequiresChronologicalEvidence() {
        val f = Fixture()
        f.observe(f.row(null, "早"), f.row(null, "中", 1), f.row(null, "锚", 2))
        f.time++
        val current = f.observe(f.row(null, "中", 0, "batch-2"), f.row(null, "锚", 1, "batch-2"),
            f.row(null, "晚", 2, "batch-2"))
        assertEquals(listOf("早", "中", "锚", "晚"), current.context.map { it.text })
        assertEquals(listOf(false, true, true, true), current.context.map { it.current })
        f.time++
        val detached = checkNotNull(f.data.reconcileLatest(f.scope, listOf(f.row(null, "无锚点", batch = "batch-3", timestamp = 20)), replyRequested = true))
        assertEquals(listOf("无锚点"), detached.context.map { it.text })
        f.time++
        val next = checkNotNull(f.data.reconcileLatest(f.scope, listOf(f.row(null, "当前", batch = "batch-4", timestamp = 30)), replyRequested = true))
        assertEquals(listOf("当前"), next.context.map { it.text })
        assertEquals(6, f.saved().size)
        assertEquals(20L, f.saved().first { it.rawText == "无锚点" }.messageAtMillis)
    }

    @Test fun contextKeepsThirtyQualifiedTextsAndNeverPromotesPartialOrSystemRows() {
        val f = Fixture()
        val unknown = f.row(null, "未知", direction = Direction.UNKNOWN)
        assertNull(unknown.qualifiedText())
        assertNull(f.data.reconcileLatest(f.scope, listOf(unknown)))
        val rows = (0..34).map { f.row(null, "字".repeat(2200), it) } +
            listOf(f.row(null, "部分", 35, quality = Quality.PARTIAL),
                f.row(null, "通知", 36, kind = Kind.SYSTEM),
                f.row(null, "文字\u0000", 37))
        val observed = f.data.reconcileLatest(f.scope, rows)!!
        val context = observed.context
        assertEquals(30, context.size)
        assertEquals(observed.rows[5].stableMessageId, context.first().stableMessageId)
        assertTrue(context.all { it.text.length == 2000 })
        assertEquals(38, f.saved().size)
        // More than 30 proven targets cannot be silently displaced by later history.
        val many = Fixture()
        val intake = many.observe(*List(35) { many.row(null, "消息$it", it) }.toTypedArray(), replyRowIndices = (0..34).toSet())
        val chosen = intake.replyRows.mapNotNull { it.stableMessageId }
        assertEquals(30, chosen.size)
        assertEquals(intake.rows.take(30).map { it.stableMessageId }, chosen)
        assertEquals(chosen, intake.context.map { it.stableMessageId })
        assertEquals(35, many.disk.load().histories.single().pendingReplyIds.size)
        assertEquals("消息28", intake.context.last().precedingText)
        assertNull(f.row(null, "你好\u0000", batch = "next").qualifiedText())
        assertEquals("？？？", f.row(null, "？？？", batch = "next").qualifiedText())
    }

    @Test fun taskClaimsAreAtomicAndContentRevisionCannotCreateSecondTask() {
        val f = Fixture()
        val row = f.observe(f.row(null, "前"), f.row(null, "你好", 1), f.row(null, "后", 2)).rows[1]
        f.data.enqueue(ReplyRequest(f.scope, "task", listOf(BaselineRow(checkNotNull(row.stableMessageId), row.contentRevision))))
        val start = CountDownLatch(1)
        val wins = AtomicInteger()
        val threads = List(8) { thread {
            start.await()
            if (f.data.claim(f.scope, "task").acquired) wins.incrementAndGet()
        } }
        start.countDown(); threads.forEach { it.join() }
        assertEquals(1, wins.get())
        f.time++
        val correction = f.observe(f.row(null, "前", 0, "batch-2"), f.row(null, "修正", 1, "batch-2"),
            f.row(null, "后", 2, "batch-2")).rows[1]
        assertEquals(row.stableMessageId, correction.stableMessageId)
        val duplicate = f.data.enqueue(ReplyRequest(f.scope, "another", listOf(BaselineRow(checkNotNull(correction.stableMessageId), correction.contentRevision))))
        assertEquals("task", duplicate.request.taskId)
        assertFalse(f.data.claim(f.scope, "task").acquired)

        val batch = Fixture()
        val incoming = batch.observe(batch.row(null, "甲"), batch.row(null, "乙", 1),
            batch.row(null, "丙", 2)).rows.map {
            BaselineRow(checkNotNull(it.stableMessageId), it.contentRevision)
        }
        val mutable = incoming.take(2).toMutableList()
        val request = ReplyRequest(batch.scope, "batch", mutable)
        mutable.clear()
        assertEquals(incoming.take(2), request.replyTargets)
        batch.data.enqueue(request)
        assertEquals(request.replyTargets, batch.restart().task(batch.scope, "batch")!!.request.replyTargets)
        assertEquals("batch", batch.data.enqueue(ReplyRequest(batch.scope, "alias",
            incoming.take(2).reversed())).request.taskId)
        fails(DataError.CONFLICT) {
            batch.data.enqueue(ReplyRequest(batch.scope, "overlap", incoming.drop(1)))
        }
        fails(DataError.CONFLICT) {
            batch.data.enqueue(ReplyRequest(batch.scope, "batch", incoming))
        }
        fails(DataError.CONFLICT) {
            batch.data.enqueue(ReplyRequest(batch.scope, "subset", incoming.take(1)))
        }
        val disjointTask = batch.data.enqueue(ReplyRequest(batch.scope, "next", incoming.drop(2)))
        assertEquals("next", disjointTask.request.taskId)
        assertTrue(batch.data.claim(batch.scope, "batch").acquired)
        assertFalse(batch.data.claim(batch.scope, "batch").acquired)
        assertEquals(incoming.take(2), batch.restart().task(batch.scope, "batch")!!.request.replyTargets)
        val malformed = listOf(listOf(incoming[0], incoming[0]),
            List(31) { BaselineRow("target-$it", hashText("x")) })
        malformed.forEach { assertTrue(runCatching { ReplyRequest(batch.scope, "bad", it) }.isFailure) }

        val mixed = Fixture()
        val scope = ConversationScope("momo", "contact")
        val v = mixed.data.bindVisit(mixed.data.rememberVisit(VisitCheckpoint("parent", scope.platform, "visit",
            hashText("name"), hashText("row"))), scope.contactId)
        val raw = listOf(mixed.row(null, "甲"), mixed.row(null, "密码", 1),
            mixed.row(null, "丙", 2), mixed.row(null, "己方", 3, direction = Direction.OUTGOING))
        val admitted = mixed.data.reconcileLatest(scope, raw, setOf(0, 1, 2), true)!!
        val targets = admitted.replyRows.map { BaselineRow(checkNotNull(it.stableMessageId), it.contentRevision) }
        assertEquals(3, targets.size)
        assertEquals(Direction.OUTGOING, admitted.context.last().direction)
        mixed.data.enqueue(ReplyRequest(scope, v.taskId, targets))
        val owner = mixed.data.claim(scope, v.taskId).task.claimId!!
        val rejected = mixed.data.rejectGeneration(scope, v.taskId, owner, ReplyTask.Generation.INPUT_REJECTED,
            listOf(targets[1].messageId))
        assertTrue(rejected.safetyTerminal)
        assertTrue(rejected.completedReplyTargets.isEmpty())
        assertEquals(listOf(targets[1].messageId), rejected.rejectedTargetIds)
        assertTrue(mixed.data.clearVisit(v, completed = true))
        val restored = mixed.restart()
        assertEquals(v, restored.pendingVisits("parent", scope.platform).single())
        assertTrue(restored.hasPendingReply(scope, v.taskId))
        // A fully scanned list lacking the original locator must not discard
        // the actual unclaimed obligations. Unrelated absent locators still retire.
        assertFalse(restored.clearVisit(v))
        val absent = restored.rememberVisit(VisitCheckpoint("parent", scope.platform, "other-absent",
            hashText("other-name"), hashText("other-row")))
        assertTrue(restored.clearVisit(absent))
        assertEquals(listOf(v), mixed.restart().pendingVisits("parent", scope.platform))
        assertTrue(mixed.restart().hasPendingReply(scope, v.taskId))
        val pending = restored.reconcileLatest(scope, raw, replyRequested = true)!!
        assertEquals(listOf(targets[0].messageId, targets[2].messageId), pending.replyRows.map { it.stableMessageId })
        val next = restored.enqueue(ReplyRequest(scope, "next-batch", listOf(targets[0], targets[2])), v.taskId)
        assertEquals("next-batch", restored.pendingVisits("parent", scope.platform).single().replyTaskId)
        assertTrue(mixed.restart().pendingVisits("parent", scope.platform).single().ownsContinuedReply)
        assertFalse(restored.hasPendingReply(scope, "next-batch"))
        val nextOwner = restored.claim(scope, next.request.taskId).task.claimId!!
        restored.prepare(scope, next.request.taskId, nextOwner, listOf("回复一", "回复二"),
            generation = ReplyTask.Generation.LOCAL_FALLBACK)
        assertTrue(restored.task(scope, next.request.taskId)!!.completedReplyTargets.isEmpty())
        val first = restored.reserveDispatch(scope, next.request.taskId, nextOwner, 0, "回复一", "d-first")
        restored.confirm(first, mixed.receipt("r-first", "s-first", "回复一"))
        assertTrue(restored.task(scope, next.request.taskId)!!.completedReplyTargets.isEmpty())
        val last = restored.reserveDispatch(scope, next.request.taskId, nextOwner, 1, "回复二", "d-last")
        mixed.time++
        val after = listOf(mixed.row(null, "甲", 0, "after"), mixed.row(null, "密码", 1, "after"),
            mixed.row(null, "丙", 2, "after"), mixed.row(null, "己方", 3, "after", direction = Direction.OUTGOING),
            mixed.row(null, "新来信", 4, "after"), mixed.row(null, "回复二", 5, "after", direction = Direction.OUTGOING))
        val duringSend = restored.reconcileLatest(scope, after)!!
        val newTarget = duringSend.rows[4].let { BaselineRow(checkNotNull(it.stableMessageId), it.contentRevision) }
        assertTrue(duringSend.replyRows.isEmpty())
        assertEquals(listOf(newTarget.messageId), mixed.disk.load().histories.single().pendingReplyIds)
        val durable = mixed.restart()
        assertEquals(ReplyTask.Generation.LOCAL_FALLBACK, durable.task(scope, next.request.taskId)!!.generation)
        assertTrue(durable.task(scope, next.request.taskId)!!.completedReplyTargets.isEmpty())
        val done = durable.confirm(last, mixed.receipt("r-last", "s-last", "回复二"))
        assertEquals(listOf(targets[0], targets[2]), done.completedReplyTargets)
        assertEquals(ReplyTask.Generation.LOCAL_FALLBACK, mixed.restart().task(scope, next.request.taskId)!!.generation)
        val savedVisit = durable.pendingVisits("parent", scope.platform).single()
        val round = VisitRoundCheckpoint("parent", scope.platform, "round", "before")
        val counted = round.copy(payload = "counted")
        assertTrue(durable.commitRound(null, round))
        assertTrue(durable.commitRound(round, counted, savedVisit))
        assertTrue(durable.commitRound(round, counted, savedVisit)) // lost acknowledgement
        assertEquals(savedVisit, durable.pendingVisits("parent", scope.platform).single())
        assertTrue(durable.hasPendingReply(scope, next.request.taskId))
        assertFalse(durable.clearVisit(savedVisit))
        assertEquals(savedVisit, mixed.restart().pendingVisits("parent", scope.platform).single())
        val nextIntake = durable.reconcileLatest(scope, after, replyRequested = true)!!
        assertEquals(listOf(newTarget.messageId), nextIntake.replyRows.map { it.stableMessageId })
        val finalTask = durable.enqueue(ReplyRequest(scope, "final-batch", listOf(newTarget)), next.request.taskId)
        val finalOwner = durable.claim(scope, finalTask.request.taskId).task.claimId!!
        durable.prepare(scope, finalTask.request.taskId, finalOwner, listOf("新回复"),
            generation = ReplyTask.Generation.REMOTE)
        val finalTicket = durable.reserveDispatch(scope, finalTask.request.taskId, finalOwner, 0, "新回复", "d-final")
        val finalDone = durable.confirm(finalTicket, mixed.receipt("r-final", "s-final", "新回复"))
        assertEquals(listOf(newTarget), finalDone.completedReplyTargets)
        assertEquals(ReplyTask.Generation.REMOTE, finalDone.generation)
        val finalVisit = durable.pendingVisits("parent", scope.platform).single()
        assertEquals("final-batch", finalVisit.replyTaskId)
        assertTrue(mixed.restart().pendingVisits("parent", scope.platform).single().ownsReplyTask)
        assertTrue(durable.commitRound(counted, counted, finalVisit))
        assertTrue(mixed.restart().pendingVisits("parent", scope.platform).isEmpty())
    }

    @Test fun claimRejectsStaleOrUnqualifiedTriggerAndAllowsNewSameTextMessage() {
        val f = Fixture()
        val rows = f.observe(f.row(null, "前"), f.row(null, "同文", 1), f.row(null, "锚", 2),
            f.row(null, "同文", 3)).rows
        val first = rows[1]; val second = rows[3]
        f.data.enqueue(ReplyRequest(f.scope, "first", listOf(BaselineRow(checkNotNull(first.stableMessageId), first.contentRevision))))
        f.time++
        val revised = f.observe(f.row(null, "前", 0, "batch-2"), f.row(null, "改变", 1, "batch-2"),
            f.row(null, "锚", 2, "batch-2"), f.row(null, "同文", 3, "batch-2"))
        assertEquals(first.stableMessageId, revised.rows[1].stableMessageId)
        fails(DataError.INVALID_EVIDENCE) { f.data.claim(f.scope, "first") }
        assertEquals(TaskState.EXECUTING, f.claim("second", second).state)
        fails(DataError.INVALID_EVIDENCE) {
            f.data.enqueue(ReplyRequest(f.scope, "invalid", listOf(BaselineRow("missing", hashText("内容")))))
        }
    }

    @Test fun reservationPersistsBeforeDispatchAndUnknownSurvivesRestart() {
        val f = Fixture()
        val t = f.prepared()
        val ticket = f.data.reserveDispatch(f.scope, "task", t.claimId!!, 0, "回复", "dispatch")
        val restored = f.restart()
        assertEquals(TaskState.SEND_UNKNOWN, restored.task(f.scope, "task")!!.state)
        assertFalse(restored.claim(f.scope, "task").acquired)
        assertFalse(restored.resumeKnownFailure(f.scope, "task", t.claimId!!).acquired)
        assertEquals(ticket.dispatchId, restored.unresolvedDispatch(f.scope, "task")!!.dispatchId)
        fails(DataError.INVALID_STATE) {
            restored.reserveDispatch(f.scope, "task", t.claimId!!, 0, "回复", "second")
        }
    }

    @Test fun storageCommitAndReceiptPreserveDurableStateWithoutReporter() {
        val f = Fixture(reportFacts = false)
        val claimed = f.claim("storage-test")
        val claim = checkNotNull(claimed.claimId)
        val before = f.disk.successfulWrites
        val draft = f.data.prepare(f.scope, "storage-test", claim, listOf("回复"))
        assertEquals(TaskState.EXECUTING, draft.state)
        assertEquals(1, draft.segments.size)
        assertEquals(before + 1, f.disk.successfulWrites)
        val ticket = f.data.reserveDispatch(f.scope, "storage-test", claim, 0, "回复", "dispatch-test")
        assertEquals("storage-test", ticket.taskId)
        assertEquals("dispatch-test", ticket.dispatchId)
        assertEquals(TaskState.SEND_UNKNOWN, f.data.task(f.scope, ticket.taskId)?.state)
        assertEquals(ticket.dispatchId, f.restart().unresolvedDispatch(f.scope, ticket.taskId)?.dispatchId)
        assertEquals(before + 2, f.disk.successfulWrites)
        val receipt = f.receipt()
        assertEquals(TaskState.COMPLETED, f.data.confirm(ticket, receipt).state)
        assertEquals(TaskState.COMPLETED, f.restart().task(f.scope, ticket.taskId)?.state)
        assertEquals(before + 3, f.disk.successfulWrites)
        assertEquals(TaskState.COMPLETED, f.data.confirm(ticket, receipt).state)
        assertEquals(before + 3, f.disk.successfulWrites)

        val failing = f.claim("failed-storage")
        val beforeFailure = f.disk.successfulWrites
        val persisted = checkNotNull(f.disk.encoded).copyOf()
        f.disk.failSave = true
        try {
            fails(DataError.STORAGE_FAILED) {
                f.data.prepare(f.scope, "failed-storage", checkNotNull(failing.claimId), listOf("not-saved"))
            }
            assertEquals(beforeFailure, f.disk.successfulWrites)
            assertArrayEquals(persisted, checkNotNull(f.disk.encoded))
        } finally {
            f.disk.failSave = false
        }
        val restored = f.restart()
        val failed = checkNotNull(restored.task(f.scope, "failed-storage"))
        assertEquals(TaskState.FAILED, failed.state)
        assertTrue(failed.segments.isEmpty())
        assertNull(restored.unresolvedDispatch(f.scope, "failed-storage"))
        assertEquals(TaskState.COMPLETED, restored.task(f.scope, ticket.taskId)?.state)
        assertTrue(f.facts.isEmpty())
    }

    @Test fun receiptIsExactIdempotentAndCannotConfirmAnotherTaskOrChangedRevision() {
        val f = Fixture()
        val t = f.prepared()
        val ticket = f.data.reserveDispatch(f.scope, "task", t.claimId!!, 0, "回复", "dispatch1")
        fails(DataError.INVALID_EVIDENCE) { f.data.confirm(ticket, f.receipt(text = "错误")) }
        val receipt = f.receipt()
        assertEquals(TaskState.COMPLETED, f.data.confirm(ticket, receipt).state)
        val confirmedWrites = f.disk.successfulWrites
        assertEquals(TaskState.COMPLETED, f.data.confirm(ticket, receipt).state)
        assertEquals(confirmedWrites, f.disk.successfulWrites)
        assertEquals(1, f.facts.count { it.kind == DataFactKind.SEND_CONFIRMED })
        val next = f.prepared("task2")
        val other = f.data.reserveDispatch(f.scope, "task2", next.claimId!!, 0, "回复", "dispatch2")
        fails(DataError.CONFLICT) { f.data.confirm(other, f.receipt(id = "receipt2")) }
        fails(DataError.CONFLICT) {
            f.data.confirm(other, SendReceipt("receipt3", "sent1", hashText("修订"), "回复"))
        }
        assertEquals(TaskState.COMPLETED, f.data.confirm(other, f.receipt("new-receipt", "new-sent")).state)
    }

    @Test fun orderedSegmentsDoNotAdvanceUntilConfirmedAndKnownFailureResumesOnlyRemainder() {
        val f = Fixture()
        val t = f.prepared(texts = listOf("第一", "第二"))
        val claim = t.claimId!!
        fails(DataError.INVALID_EVIDENCE) { f.data.reserveDispatch(f.scope, "task", claim, 1, "第二", "bad") }
        val first = f.data.reserveDispatch(f.scope, "task", claim, 0, "第一", "d1")
        fails(DataError.INVALID_STATE) { f.data.reserveDispatch(f.scope, "task", claim, 1, "第二", "d2") }
        assertEquals(TaskState.EXECUTING, f.data.confirm(first, f.receipt("r1", "s1", "第一")).state)
        val second = f.data.reserveDispatch(f.scope, "task", claim, 1, "第二", "d2")
        f.data.confirmNotDispatched(second, f.time + 10)
        fails(DataError.COOLDOWN) { f.data.resumeKnownFailure(f.scope, "task", claim) }
        f.time += 10
        val resumed = f.data.resumeKnownFailure(f.scope, "task", claim).task
        assertEquals(SegmentState.CONFIRMED, resumed.segments[0].state)
        assertNull(resumed.segments[0].originalText)
        assertEquals("第二", resumed.segments[1].originalText)
        assertNotEquals(claim, resumed.claimId)
        fails(DataError.INVALID_STATE) { f.data.reserveDispatch(f.scope, "task", claim, 1, "第二", "d3") }
        val last = f.data.reserveDispatch(f.scope, "task", resumed.claimId!!, 1, "第二", "d3")
        assertEquals(TaskState.COMPLETED, f.data.confirm(last, f.receipt("r2", "s2", "第二")).state)
    }

    @Test fun encryptedCodecRetainsOnlyUnconfirmedOriginalsAndContinuationAcrossRestart() {
        val f = Fixture()
        val t = f.claim()
        val start = SendBaseline(listOf(BaselineRow("old", hashText("前文"))))
        val original = f.data.prepare(f.scope, "task", t.claimId!!, listOf("第一", "第二"), start, hashText("projection"))
        f.data.recordInputProgress(f.scope, "task", t.claimId!!, 0, 1)
        assertEquals(1, f.data.task(f.scope, "task")!!.segments[0].verifiedInputPrefix)
        val ticket = f.data.reserveDispatch(f.scope, "task", t.claimId!!, 0, "第一", "d1", start)
        val restored = f.restart()
        val storedFirst = restored.task(f.scope, "task")!!.segments[0]
        assertEquals("第一", storedFirst.originalText)
        assertEquals(original.segments[0].inputSeed, storedFirst.inputSeed)
        assertEquals(2, storedFirst.verifiedInputPrefix)
        val after = SendBaseline(start.rows + BaselineRow("s1", hashText("第一")))
        val verified = restored.confirm(ticket, f.receipt("r1", "s1", "第一"), after, hashText("after"))
        assertNull(verified.segments[0].originalText)
        assertNull(verified.segments[0].inputSeed)
        assertEquals(0, verified.segments[0].verifiedInputPrefix)
        assertEquals("第二", verified.segments[1].originalText)
        assertEquals(original.segments[1].inputSeed, verified.segments[1].inputSeed)
        val restarted = f.restart()
        val failed = restarted.task(f.scope, "task")!!
        assertEquals(TaskState.FAILED, failed.state)
        assertEquals(after.rows, failed.continuationBaseline!!.rows)
        assertEquals(hashText("after"), failed.continuationProjection)
        val resumed = restarted.resumeKnownFailure(f.scope, "task", original.claimId!!).task
        assertEquals("第二", resumed.segments[1].originalText)
        val next = restarted.reserveDispatch(f.scope, "task", resumed.claimId!!, 1, "第二", "d2", after)
        val done = restarted.confirm(next, f.receipt("r2", "s2", "第二"))
        assertTrue(done.segments.all { it.originalText == null })
        assertNull(done.continuationBaseline)
    }

    @Test fun contextProjectionIsOnlyMaterializedByItsConsumerAndRetainsTheOriginalSnapshot() {
        val f = Fixture()
        val original = checkNotNull(f.data.reconcileLatest(f.scope, listOf(f.row(null, "旧来信")), setOf(0), true))
        assertFalse(original.contextProjection.isInitialized())
        f.time++
        val same = checkNotNull(f.data.reconcileLatest(f.scope,
            listOf(f.row(null, "旧来信", batch = "same")), admitted = original))
        assertTrue(same.reused)
        assertSame(original.contextProjection, same.contextProjection)
        assertFalse(same.contextProjection.isInitialized())
        f.time++
        val later = checkNotNull(f.data.reconcileLatest(f.scope,
            listOf(f.row(null, "旧来信", batch = "later"), f.row(null, "新来信", 1, "later"))))
        assertFalse(later.contextProjection.isInitialized())
        assertFalse(original.contextProjection.isInitialized())
        assertEquals(listOf("旧来信"), same.context.map { it.text })
        assertTrue(original.contextProjection.isInitialized())
        assertSame(original.context, same.context)
        assertEquals(listOf("旧来信", "新来信"), later.context.map { it.text })
        assertEquals("旧来信", later.context.last().precedingText)
    }

    @Test fun draftBasisUsesFrozenTargetsAndOrderedHistoryAcrossRestart() {
        val f = Fixture()
        fun baseline(rows: List<MessageEvidence>) =
            SendBaseline(rows.map { BaselineRow(checkNotNull(it.stableMessageId), it.contentRevision) })
        val initial = f.observe(f.row(null, "前文"), f.row(null, "目标", 1),
            f.row(null, "尾锚", 2), replyRowIndices = setOf(1, 2))
        val old = baseline(initial.rows)
        val t = f.claim(trigger = initial.rows[1])
        val basis = checkNotNull(f.data.draftBasis(f.scope, "task", old))
        f.data.prepare(f.scope, "task", t.claimId!!, listOf("回复", "继续"), old, basis, ReplyTask.Generation.REMOTE)
        f.time++
        val appended = f.observe(f.row(null, "尾锚", 0, "next"), f.row(null, "新信", 1, "next"))
        assertEquals(basis, f.data.draftBasis(f.scope, "task", old))
        f.data.failBeforeDispatch(f.scope, "task", t.claimId!!)
        val restarted = f.restart()
        assertEquals(basis, restarted.draftBasis(f.scope, "task", old))
        val resumed = restarted.resumeKnownFailure(f.scope, "task", t.claimId!!).task
        val ticket = restarted.reserveDispatch(f.scope, "task", resumed.claimId!!, 0, "回复", "dispatch", baseline(appended.rows))
        f.time++
        val after = checkNotNull(restarted.reconcileLatest(f.scope, listOf(
            f.row(null, "新信", 0, "sent"), f.row(null, "插入来信", 1, "sent"),
            f.row(null, "回复", 2, "sent", direction = Direction.OUTGOING),
            f.row(null, "秒回", 3, "sent"))))
        val sent = after.rows[2]
        val receipt = SendReceipt("receipt", checkNotNull(sent.stableMessageId), sent.contentRevision, "回复")
        val actual = baseline(after.rows)
        val wrong = SendBaseline(actual.rows.dropLast(1) + BaselineRow("not-observed", hashText("x")))
        fails(DataError.INVALID_EVIDENCE) { restarted.confirm(ticket, receipt, wrong, basis) }
        val confirmed = restarted.confirm(ticket, receipt, actual, basis)
        assertEquals(SegmentState.CONFIRMED, confirmed.segments[0].state)
        assertEquals(actual.rows, confirmed.continuationBaseline!!.rows)
        val recovered = f.restart()
        assertEquals(basis, recovered.draftBasis(f.scope, "task", actual))
        assertEquals("继续", recovered.task(f.scope, "task")!!.segments[1].originalText)
        f.time++
        recovered.reconcileLatest(f.scope, listOf(f.row(null, "秒回", 0, "external"),
            f.row(null, "外部发送", 1, "external", direction = Direction.OUTGOING)))
        assertNull(recovered.draftBasis(f.scope, "task", actual))

        // Revalidate both original full-view checkpoints and new target checkpoints.
        for (useLegacy in listOf(false, true)) {
            val g = Fixture()
            fun projection(batch: String, text: String) = MessageEvidence(batch, 1, "target",
                hashText("e你好"), null, Direction.INCOMING, "verified-direction", Kind.TEXT,
                Quality.PARTIAL, "e你好", text, g.time, null, ProjectionCoverage.PARTIAL, 0.91f)
            val before = g.observe(g.row(null, "前"), projection("batch-1", "你好"),
                g.row(null, "后", 2), replyRowIndices = setOf(1, 2))
            val checkpoint = baseline(before.rows)
            val originalTarget = before.rows[1]
            val claimed = g.claim(trigger = originalTarget)
            val legacy = legacyContinuationProjection(before.rows)
            val targetDigest = draftTargetProjection(listOf(originalTarget))
            fun variant(id: String = checkNotNull(originalTarget.stableMessageId), raw: String = "e你好",
                        text: String = "你好", direction: Direction = Direction.INCOMING,
                        coverage: ProjectionCoverage = ProjectionCoverage.PARTIAL) =
                MessageEvidence("variant", 1, "target", hashText(raw), id, direction,
                    "verified-direction", Kind.TEXT, Quality.PARTIAL, raw, text, g.time, null, coverage)
            assertEquals(targetDigest, draftTargetProjection(listOf(variant())))
            assertNotEquals(targetDigest, draftTargetProjection(listOf(variant(text = "你号"))))
            assertNotEquals(targetDigest, draftTargetProjection(listOf(variant(coverage = ProjectionCoverage.NONE))))
            assertNotEquals(targetDigest, draftTargetProjection(listOf(variant(id = "different"))))
            assertNotEquals(targetDigest, draftTargetProjection(listOf(variant(raw = "x你好"))))
            assertNotEquals(targetDigest, draftTargetProjection(listOf(variant(direction = Direction.OUTGOING))))
            assertNotEquals(draftTargetProjection(before.rows.take(2)), draftTargetProjection(before.rows.take(2).reversed()))
            val originalBasis = checkNotNull(g.data.draftBasis(g.scope, "task", checkpoint))
            assertNotEquals(originalBasis, legacy)
            g.data.prepare(g.scope, "task", claimed.claimId!!, listOf("回复"), checkpoint,
                if (useLegacy) legacy else originalBasis, ReplyTask.Generation.REMOTE)
            assertEquals(originalBasis, g.data.draftBasis(g.scope, "task", checkpoint))
            g.time++
            g.observe(g.row(null, "前", 0, "changed"), projection("changed", "你号"), g.row(null, "后", 2, "changed"))
            assertNull(g.data.draftBasis(g.scope, "task", checkpoint))
        }
    }

    @Test fun preparedDraftSurvivesKnownPageFailureAndRestartWithoutAnotherGeneration() {
        val f = Fixture()
        val admitted = f.observe(f.row(null, "来信"), replyRowIndices = setOf(0))
        val incoming = admitted.rows.single()
        val claimed = f.claim(trigger = incoming)
        val claim = checkNotNull(claimed.claimId)
        val baseline = SendBaseline(listOf(BaselineRow(checkNotNull(incoming.stableMessageId), incoming.contentRevision)))
        val projection = hashText("verified projection")
        val draft = listOf("第一", "第二")
        val prepared = f.data.prepare(f.scope, "task", claim, draft, baseline, projection, ReplyTask.Generation.REMOTE)
        assertEquals(TaskState.EXECUTING, prepared.state)
        assertEquals(draft, prepared.segments.map { it.originalText })
        assertEquals(hashText("task"), f.facts.single { it.kind == DataFactKind.DRAFT_PREPARED }.taskDigest)
        assertEquals(draft, f.data.prepare(f.scope, "task", claim, draft, baseline, projection,
            ReplyTask.Generation.REMOTE).segments.map { it.originalText })
        assertEquals(1, f.facts.count { it.kind == DataFactKind.DRAFT_PREPARED })

        // A fresh, independently matching observation after the draft does not
        // manufacture a new message ID or store another history batch.
        f.time++
        val same = checkNotNull(f.data.reconcileLatest(f.scope,
            listOf(f.row(null, "来信", batch = "same-after-page-change")), admitted = admitted))
        assertTrue(same.reused)
        assertSame(incoming, same.rows.single())
        assertTrue(same.replyRows.isEmpty())
        assertEquals(incoming.stableMessageId, same.rows.single().stableMessageId)
        assertEquals(1, f.facts.count { it.kind == DataFactKind.OBSERVATION_SAVED })
        // The same ordered, uniquely anchored message can move to a new
        // observation-local slot without rerunning full historical alignment.
        f.time++
        val shifted = checkNotNull(f.data.reconcileLatest(f.scope,
            listOf(f.row(null, "来信", index = 2, batch = "shifted-slot")), admitted = same))
        assertTrue(shifted.reused)
        assertEquals(2, shifted.rows.single().rowIndex)
        assertEquals(incoming.stableMessageId, shifted.rows.single().stableMessageId)
        assertEquals(same.context.map { it.stableMessageId }, shifted.context.map { it.stableMessageId })
        assertEquals(1, f.facts.count { it.kind == DataFactKind.OBSERVATION_SAVED })
        // The same admitted result is not authority for a new unread intake.
        val intake = checkNotNull(f.data.reconcileLatest(f.scope,
            listOf(f.row(null, "来信", batch = "new-intake")), setOf(0), true, admitted = same))
        assertFalse(intake.reused)
        assertEquals(listOf(incoming.stableMessageId), intake.replyRows.map { it.stableMessageId })
        val savedBeforeRejection = checkNotNull(f.disk.encoded).copyOf()
        // Without a usable historical anchor the actual data owner rejects the
        // new projection. This is not a device reproduction or proof of new content.
        f.time++
        assertNull(f.data.reconcileLatest(f.scope,
            listOf(f.row(null, "无法对齐", batch = "unproven-after-page-change")), admitted = same))
        assertArrayEquals(savedBeforeRejection, checkNotNull(f.disk.encoded))
        assertEquals(TaskState.EXECUTING, f.data.task(f.scope, "task")!!.state)
        assertEquals(draft, f.data.task(f.scope, "task")!!.segments.map { it.originalText })
        assertEquals(1, f.facts.count { it.kind == DataFactKind.DRAFT_PREPARED })

        f.data.failBeforeDispatch(f.scope, "task", claim)
        val restored = f.restart()
        val failed = checkNotNull(restored.task(f.scope, "task"))
        assertEquals(TaskState.FAILED, failed.state)
        assertEquals(draft, failed.segments.map { it.originalText })
        assertEquals(baseline.rows, failed.continuationBaseline?.rows)
        assertEquals(projection, failed.continuationProjection)
        assertEquals(prepared.segments.map { it.inputSeed }, failed.segments.map { it.inputSeed })
        assertNull(restored.unresolvedDispatch(f.scope, "task"))
        assertFalse(restored.claim(f.scope, "task").acquired)

        val resumed = restored.resumeKnownFailure(f.scope, "task", claim)
        assertTrue(resumed.acquired)
        assertNotEquals(claim, resumed.task.claimId)
        assertEquals(draft, resumed.task.segments.map { it.originalText })
        assertEquals(1, f.facts.count { it.kind == DataFactKind.DRAFT_PREPARED })
        assertEquals(0, f.facts.count { it.kind == DataFactKind.SEND_CONFIRMED || it.kind == DataFactKind.TASK_COMPLETED })
    }

    @Test fun failedDraftWriteDoesNotReportPreparedOrPermitUnstoredDispatch() {
        val f = Fixture()
        val claimed = f.claim()
        val claim = checkNotNull(claimed.claimId)
        f.disk.failSave = true
        fails(DataError.STORAGE_FAILED) { f.data.prepare(f.scope, "task", claim, listOf("回复")) }
        assertEquals(0, f.facts.count { it.kind == DataFactKind.DRAFT_PREPARED })
        assertTrue(f.facts.last().faultConfirmed)
        f.disk.failSave = false
        val restored = f.restart()
        val failed = checkNotNull(restored.task(f.scope, "task"))
        assertEquals(TaskState.FAILED, failed.state)
        assertTrue(failed.segments.isEmpty())
        assertFalse(restored.resumeKnownFailure(f.scope, "task", claim).acquired)
        fails(DataError.INVALID_STATE) { restored.reserveDispatch(f.scope, "task", claim, 0, "回复", "d1") }
    }

    @Test fun preDispatchFailureDoesNotRestartModelOrCompleteWithoutReceipt() {
        val f = Fixture()
        val t = f.claim()
        f.data.failBeforeDispatch(f.scope, "task", t.claimId!!)
        assertFalse(f.data.resumeKnownFailure(f.scope, "task", t.claimId!!).acquired)
        assertEquals(TaskState.FAILED, f.data.task(f.scope, "task")!!.state)
        assertTrue(f.data.task(f.scope, "task")!!.segments.isEmpty())
        assertEquals(0, f.facts.count { it.kind == DataFactKind.TASK_COMPLETED })
        assertEquals(0, f.facts.count { it.kind == DataFactKind.SEND_CONFIRMED })
    }

    @Test fun writeFailureDoesNotPublishAndCorruptionDoesNotBecomeEmptyHistory() {
        val f = Fixture()
        val t = f.prepared()
        f.disk.failSave = true
        fails(DataError.STORAGE_FAILED) { f.data.reserveDispatch(f.scope, "task", t.claimId!!, 0, "回复", "d1") }
        f.disk.failSave = false
        val restored = f.restart()
        assertEquals(TaskState.FAILED, restored.task(f.scope, "task")!!.state)
        assertNull(restored.unresolvedDispatch(f.scope, "task"))
        f.disk.broken = true
        fails(DataError.STORAGE_FAILED) { f.restart().task(f.scope, "task") }
        assertNotNull(f.disk.encoded)
    }

    @Test fun historyExpiresFromFirstRecordButUnknownSendIsNeverEvicted() {
        val f = Fixture()
        f.observe(f.row(null, "历史"))
        val task = f.prepared()
        f.data.reserveDispatch(f.scope, "task", task.claimId!!, 0, "回复", "d")
        f.time += RETENTION_MS - 1
        f.observe(f.row(null, "历史", 0, "batch-2"), f.row(null, "新", 1, "batch-2"))
        assertEquals(2, f.saved().size)
        f.time++
        assertEquals(TaskState.SEND_UNKNOWN, f.restart().task(f.scope, "task")!!.state)
        assertTrue(f.saved().isEmpty())
    }

    @Test fun codecRoundTripRetainsEvidenceAndRejectsTruncatedTrailingOrOversizedData() {
        val f = Fixture()
        f.observe(f.row(null, "内容"))
        val bytes = f.disk.encoded!!
        val decoded = ConversationCodec.decode(bytes)
        assertArrayEquals(bytes, ConversationCodec.encode(decoded))
        assertEquals("内容", decoded.histories.single().rows.single().rawText)
        for (bad in listOf(bytes.copyOf(bytes.size - 1), bytes + byteArrayOf(0), ByteArray(MAX_BYTES + 1))) {
            assertTrue(runCatching { ConversationCodec.decode(bad) }.isFailure)
        }
    }

    @Test fun uncertainCommitIsReloadedWithoutReplayingPotentialDispatch() {
        val f = Fixture()
        val t = f.prepared()
        f.disk.failAfterSave = true
        fails(DataError.STORAGE_FAILED) {
            f.data.reserveDispatch(f.scope, "task", t.claimId!!, 0, "回复", "dispatch")
        }
        f.disk.failAfterSave = false
        assertEquals(TaskState.SEND_UNKNOWN, f.data.task(f.scope, "task")!!.state)
        assertFalse(f.data.claim(f.scope, "task").acquired)
        assertNotNull(f.data.unresolvedDispatch(f.scope, "task"))
    }

    @Test fun capacityRefusesNewWorkWithoutEvictingUnknownAndReceiptHashIsScoped() {
        val f = Fixture()
        val task = f.prepared()
        f.data.reserveDispatch(f.scope, "task", task.claimId!!, 0, "回复", "dispatch")
        val stored = f.disk.load()
        f.disk.save(State(stored.histories, stored.tasks + List(MAX_TASKS - 1) { i ->
            ReplyTask(ReplyRequest(f.scope, "pending-$i", emptyList()), TaskState.PENDING, null,
                0, f.time, f.time, 0, emptyList())
        }))
        val restored = f.restart()
        fails(DataError.CAPACITY) { restored.enqueue(ReplyRequest(f.scope, "overflow", emptyList())) }
        val matches = restored.unknownTasks(f.scope)
        assertEquals(listOf("task"), matches.map { it.request.taskId })
        assertEquals(TaskState.SEND_UNKNOWN, matches.single().state)
        val other = ConversationScope("momo", "other", "contact", "conversation")
        assertTrue(restored.unknownTasks(other).isEmpty())
        assertNull(restored.task(other, "task"))
        assertEquals(hashText("回复"), restored.unresolvedDispatch(f.scope, "task")!!.textHash)
    }

    @Test fun dispatchBaselineSurvivesRestartAndCannotConfirmAnOldMessage() {
        val f = Fixture()
        val task = f.prepared()
        val baseline = SendBaseline(listOf(BaselineRow("old", hashText("回复"))))
        val ticket = f.data.reserveDispatch(f.scope, "task", task.claimId!!, 0, "回复", "dispatch", baseline)
        val restored = f.restart()
        val recovered = restored.unresolvedDispatch(f.scope, "task")!!
        assertEquals(ticket.baseline!!.rows, recovered.baseline!!.rows)
        fails(DataError.INVALID_EVIDENCE) { restored.confirm(recovered, f.receipt(observed = "old")) }
        assertEquals(TaskState.SEND_UNKNOWN, restored.unknownTasks(f.scope).single().state)
        assertEquals(TaskState.COMPLETED, restored.confirm(recovered, f.receipt(observed = "new")).state)
        assertTrue(restored.unknownTasks(f.scope).isEmpty())
    }

    @Test fun largeVerifiedBatchAndSendBaselinesSurviveRestartWithoutDroppingRows() {
        val f = Fixture()
        val initial = List(50) { i -> f.row(null, "消息" + i, i) }
        val admitted = f.observe(*initial.toTypedArray(), replyRowIndices = setOf(49))
        assertEquals(50, admitted.rows.size)
        assertEquals(50, admitted.rows.map { it.stableMessageId }.distinct().size)
        assertEquals(30, admitted.context.size) // Model context limit is independent.
        assertEquals(admitted.rows.last().stableMessageId, admitted.replyRows.single().stableMessageId)
        val baseline = SendBaseline(admitted.rows.map { BaselineRow(checkNotNull(it.stableMessageId), it.contentRevision) })
        val claimed = f.claim(trigger = admitted.rows.last())
        val claim = checkNotNull(claimed.claimId)
        val projection = hashText("projection")
        f.data.prepare(f.scope, "task", claim, listOf("回复", "继续"), baseline, projection,
            ReplyTask.Generation.LOCAL_FALLBACK)
        f.data.reserveDispatch(f.scope, "task", claim, 0, "回复", "large-dispatch", baseline)

        val restored = f.restart()
        val recovered = checkNotNull(restored.unresolvedDispatch(f.scope, "task"))
        assertEquals(baseline.rows, recovered.baseline!!.rows)
        assertEquals(baseline.rows, restored.task(f.scope, "task")!!.continuationBaseline!!.rows)
        assertEquals(baseline.rows.map { it.messageId }, f.saved().map { it.stableMessageId })
        fails(DataError.INVALID_EVIDENCE) {
            restored.confirm(recovered, f.receipt(observed = baseline.rows[48].messageId))
        }
        assertEquals(TaskState.SEND_UNKNOWN, restored.task(f.scope, "task")!!.state)

        f.time++
        // A proved suffix can start at a later observation-local index. Index
        // magnitude is not a row count and does not allocate a sparse list.
        val nextRows = List(50) { i -> f.row(null, "消息" + i, 600 + i, "batch-2") } +
            f.row(null, "回复", 650, "batch-2", direction = Direction.OUTGOING)
        val aligned = checkNotNull(restored.reconcileLatest(f.scope, nextRows))
        assertEquals(51, aligned.rows.size)
        assertEquals((600..650).toList(), aligned.rows.map { it.rowIndex })
        assertEquals(baseline.rows.map { it.messageId }, aligned.rows.dropLast(1).map { it.stableMessageId })
        val sent = aligned.rows.last()
        val after = SendBaseline(aligned.rows.map { BaselineRow(checkNotNull(it.stableMessageId), it.contentRevision) })
        restored.confirm(recovered, f.receipt(observed = checkNotNull(sent.stableMessageId)), after, hashText("after"))
        val restarted = f.restart()
        val pending = checkNotNull(restarted.task(f.scope, "task"))
        assertEquals(after.rows, pending.continuationBaseline!!.rows)
        assertEquals(hashText("after"), pending.continuationProjection)
        assertEquals("继续", pending.segments[1].originalText)
        assertEquals((600..650).toList(), f.saved().map { it.rowIndex })

        // The actual retained history capacity still bounds intake; no data or
        // unresolved work can be evicted to accept an oversized observation.
        val saved = checkNotNull(f.disk.encoded).clone()
        fails(DataError.CAPACITY) {
            restarted.reconcileLatest(f.scope,
                List(MAX_MESSAGES + 1) { i -> f.row(null, "超限" + i, i, "overflow") })
        }
        assertArrayEquals(saved, f.disk.encoded)
        try {
            SendBaseline(List(MAX_MESSAGES + 1) { i -> BaselineRow("message-" + i, hashText("x")) })
            fail("Expected bounded baseline")
        } catch (_: IllegalArgumentException) {
            // The same data-owner capacity applies to the write and decode boundaries.
        }
    }

    @Test fun versionOneUnknownReservationDoesNotInventABaseline() {
        val bytes = java.io.ByteArrayOutputStream()
        java.io.DataOutputStream(bytes).use { d ->
            d.writeInt(1); d.writeInt(0); d.writeInt(1)
            listOf("momo", "account", "contact", "conversation", "task").forEach { d.writeUTF(it) }
            d.writeBoolean(false); d.writeBoolean(false)
            d.writeUTF("SEND_UNKNOWN"); d.writeBoolean(true); d.writeUTF("claim")
            d.writeInt(1); d.writeLong(1000); d.writeLong(1000); d.writeLong(0)
            d.writeInt(1); d.writeInt(0); d.writeUTF(hashText("回复")); d.writeUTF("SEND_UNKNOWN")
            d.writeBoolean(true); d.writeUTF("dispatch")
            repeat(3) { d.writeBoolean(false) }
        }
        val decoded = ConversationCodec.decode(bytes.toByteArray())
        assertEquals(TaskState.SEND_UNKNOWN, decoded.tasks.single().state)
        assertNull(decoded.tasks.single().segments.single().baseline)
        assertNull(ConversationCodec.decode(ConversationCodec.encode(decoded)).tasks.single().segments.single().baseline)
        assertTrue(decoded.tasks.single().request.replyTargets.isEmpty())

        // Exact legacy v9 task layout: migrate only the recorded trigger, not guessed history.
        val v9 = java.io.ByteArrayOutputStream()
        java.io.DataOutputStream(v9).use { d ->
            d.writeInt(9); d.writeInt(0); d.writeInt(1)
            listOf("momo", "account", "contact", "conversation", "legacy").forEach(d::writeUTF)
            d.writeBoolean(true); d.writeUTF("old-trigger")
            d.writeBoolean(true); d.writeUTF(hashText("旧正文"))
            d.writeUTF("PENDING"); d.writeBoolean(false)
            d.writeInt(0); d.writeLong(1000); d.writeLong(1000); d.writeLong(0)
            d.writeInt(0); d.writeBoolean(false); d.writeBoolean(false)
            repeat(3) { d.writeInt(0) }
        }
        val legacy = ConversationCodec.decode(v9.toByteArray())
        val expected = listOf(BaselineRow("old-trigger", hashText("旧正文")))
        assertEquals(expected, legacy.tasks.single().request.replyTargets)
        val migrated = ConversationCodec.encode(legacy)
        assertEquals(15, java.io.DataInputStream(java.io.ByteArrayInputStream(migrated)).readInt())
        assertEquals(expected, ConversationCodec.decode(migrated).tasks.single().request.replyTargets)
        assertNull(ConversationCodec.decode(migrated).tasks.single().generation)
        assertTrue(ConversationCodec.decode(migrated).tasks.single().completedReplyTargets.isEmpty())
    }


    @Test fun admittedPartialProjectionSurvivesRestartWithoutPromotingRawQuality() {
        val f = Fixture()
        val raw = "e你好"
        val evidence = MessageEvidence("batch-1", 0, "visual", hashText(raw), null, Direction.INCOMING,
            "verified-direction", Kind.TEXT, Quality.PARTIAL, raw, "你好", f.time, 100L,
            ProjectionCoverage.PARTIAL, 0.85f)
        val admitted = f.observe(evidence)
        assertEquals(listOf("你好"), admitted.context.map { it.text })
        val restored = f.restart()
        val saved = f.saved().single()
        assertEquals(raw, saved.rawText)
        assertEquals(Quality.PARTIAL, saved.quality)
        assertEquals(ProjectionCoverage.PARTIAL, saved.projectionCoverage)
        assertEquals(0.85f, saved.projectionConfidence!!, 0f)
        assertEquals("你好", saved.qualifiedText())
        f.time++
        val repeated = MessageEvidence("batch-2", 0, "visual", hashText(raw), null, Direction.INCOMING,
            "verified-direction", Kind.TEXT, Quality.PARTIAL, raw, "你好", f.time, 100L,
            ProjectionCoverage.PARTIAL, 0.85f)
        val same = restored.reconcileLatest(f.scope, listOf(repeated), admitted = admitted)!!
        assertTrue(same.reused)
        assertSame(admitted.rows.single(), same.rows.single())
        assertEquals(ProjectionCoverage.PARTIAL, same.rows.single().projectionCoverage)
        assertEquals(Quality.PARTIAL, same.rows.single().quality)
        assertEquals(1, f.facts.count { it.kind == DataFactKind.OBSERVATION_SAVED })
        val current = f.row(null, "新的", 1, "batch-2", timestamp = 200L)
        val combined = restored.reconcileLatest(f.scope, listOf(repeated, current), admitted = same)!!
        assertFalse(combined.reused)
        assertEquals(listOf("你好", "新的"), combined.context.map { it.text })
        assertEquals(saved.stableMessageId, combined.rows.first().stableMessageId)
        restored.enqueue(ReplyRequest(f.scope, "task", listOf(BaselineRow(checkNotNull(saved.stableMessageId), saved.contentRevision))))
        assertTrue(restored.claim(f.scope, "task").acquired)
    }

    @Test fun admittedProjectionDoesNotRejudgeQualityConfidenceOrCharacters() {
        val f = Fixture()
        fun evidence(quality: Quality, coverage: ProjectionCoverage, score: Float?,
                     kind: Kind = Kind.TEXT, direction: Direction = Direction.INCOMING,
                     text: String = "你好") =
            MessageEvidence("batch", 0, "visual", hashText("原始"), "m1", direction, "verified-direction",
                kind, quality, "原始", text, f.time, null, coverage, score)
        assertNull(evidence(Quality.PARTIAL, ProjectionCoverage.NONE, null).qualifiedText())
        assertEquals("你好", evidence(Quality.PARTIAL, ProjectionCoverage.PARTIAL, null).qualifiedText())
        assertEquals("你好", evidence(Quality.PARTIAL, ProjectionCoverage.COMPLETE, 0.9f).qualifiedText())
        assertEquals("你好", evidence(Quality.UNRESOLVED, ProjectionCoverage.PARTIAL, 0.9f).qualifiedText())
        assertEquals("你好", evidence(Quality.PARTIAL, ProjectionCoverage.PARTIAL, 0f).qualifiedText())
        assertNull(evidence(Quality.PARTIAL, ProjectionCoverage.PARTIAL, 0.9f, Kind.IMAGE).qualifiedText())
        assertNull(evidence(Quality.PARTIAL, ProjectionCoverage.PARTIAL, 0.9f,
            direction = Direction.UNKNOWN).qualifiedText())
        assertEquals("你好[表情/图形未识别]", evidence(Quality.PARTIAL, ProjectionCoverage.PARTIAL, 0.9f,
            text = "你好[表情/图形未识别]").qualifiedText())
        assertEquals("©™", evidence(Quality.PARTIAL, ProjectionCoverage.PARTIAL, null,
            text = "©™").qualifiedText())
        assertNull(evidence(Quality.PARTIAL, ProjectionCoverage.PARTIAL, null,
            text = "你好\u0000").qualifiedText())
        assertNull(evidence(Quality.PARTIAL, ProjectionCoverage.PARTIAL, null,
            text = "\uD800").qualifiedText())
    }

    @Test fun legacyHistoryRetainsRawAndProjectionButRequiresFreshAdmission() {
        for (version in 1..2) {
            val bytes = java.io.ByteArrayOutputStream()
            java.io.DataOutputStream(bytes).use { d ->
                d.writeInt(version); d.writeInt(1)
                listOf("momo", "account", "contact", "conversation").forEach(d::writeUTF)
                d.writeLong(1000L); d.writeInt(1)
                d.writeUTF("batch"); d.writeInt(0); d.writeUTF("visual"); d.writeUTF(hashText("原始"))
                d.writeBoolean(true); d.writeUTF("m1")
                d.writeUTF("INCOMING"); d.writeUTF("verified-direction"); d.writeUTF("TEXT"); d.writeUTF("VERIFIED")
                d.writeBoolean(true); d.writeUTF("原始")
                d.writeBoolean(true); d.writeUTF("旧文字")
                d.writeLong(1000L); d.writeLong(0L); d.writeInt(0)
            }
            val decoded = ConversationCodec.decode(bytes.toByteArray())
            val row = decoded.histories.single().rows.single()
            assertEquals("原始", row.rawText)
            assertEquals("旧文字", row.textProjection)
            assertEquals(Quality.VERIFIED, row.quality)
            assertEquals(ProjectionCoverage.NONE, row.projectionCoverage)
            assertNull(row.qualifiedText())
            assertNull(ConversationCodec.decode(ConversationCodec.encode(decoded)).histories.single().rows.single().qualifiedText())
        }
    }


    @Test fun mergedCodecPreservesBothLegacyV8LayoutsAndCombinedV9Records() {
        fun legacy(write: (java.io.DataOutputStream) -> Unit): ByteArray {
            val output = java.io.ByteArrayOutputStream()
            java.io.DataOutputStream(output).use { d ->
                d.writeInt(8); d.writeInt(0); d.writeInt(0); d.writeInt(0)
                d.writeInt(1); write(d)
            }
            return output.toByteArray()
        }
        val identity = ContactIdentity("momo", "12345678", "昵称")
        val round = VisitRoundCheckpoint("received-greetings", "momo", "round-1", "0,0,0,0,5\n-")
        val pm = ConversationCodec.decode(legacy { d ->
            d.writeUTF(identity.platform); d.writeUTF(identity.contactId); d.writeUTF(identity.nickname)
        })
        val rg = ConversationCodec.decode(legacy { d ->
            d.writeUTF(round.owner); d.writeUTF(round.platform); d.writeUTF(round.roundId)
            val bytes = round.payload.toByteArray(Charsets.UTF_8)
            d.writeInt(bytes.size); d.write(bytes)
        })
        assertEquals(listOf(identity), pm.identities)
        assertTrue(pm.rounds.isEmpty())
        assertEquals(listOf(round), rg.rounds)
        assertTrue(rg.identities.isEmpty())
        val combined = ConversationCodec.decode(ConversationCodec.encode(pm.copy(rounds = rg.rounds)))
        assertEquals(listOf(identity), combined.identities)
        assertEquals(listOf(round), combined.rounds)
    }
    @Test fun absentVisitRetainsUnknownReservationAndOriginalPrivateCountAcrossRestart() {
        val f = Fixture()
        val scope = ConversationScope("momo", "12345678")
        val visit = f.data.bindVisit(f.data.rememberVisit(VisitCheckpoint("private-messages", scope.platform,
            "original", hashText("name"), hashText("row"))), scope.contactId)
        val admitted = checkNotNull(f.data.reconcileLatest(scope, listOf(f.row(null, "来信")), setOf(0), true))
        val target = admitted.rows.single().let { BaselineRow(checkNotNull(it.stableMessageId), it.contentRevision) }
        val baseline = SendBaseline(listOf(target))
        f.data.enqueue(ReplyRequest(scope, visit.taskId, listOf(target)))
        val claim = f.data.claim(scope, visit.taskId).task.claimId!!
        val projection = checkNotNull(f.data.draftBasis(scope, visit.taskId, baseline))
        f.data.prepare(scope, visit.taskId, claim, listOf("回复"), baseline, projection, ReplyTask.Generation.REMOTE)
        val ticket = f.data.reserveDispatch(scope, visit.taskId, claim, 0, "回复", "dispatch", baseline)
        assertTrue(f.disk.load().histories.single().pendingReplyIds.isEmpty())
        val restored = f.restart()
        val before = f.disk.successfulWrites
        assertFalse(restored.clearVisit(visit))
        assertFalse(restored.clearVisit(visit, completed = true))
        assertEquals(before, f.disk.successfulWrites)
        assertEquals(listOf(visit), restored.pendingVisits("private-messages", scope.platform))
        val other = restored.rememberVisit(VisitCheckpoint("private-messages", scope.platform,
            "absent", hashText("other"), hashText("other-row")))
        assertTrue(restored.clearVisit(other))
        val newcomer = restored.bindVisit(restored.rememberVisit(VisitCheckpoint("received-greetings",
            scope.platform, "new-visit", hashText("name"), hashText("new-row"))), scope.contactId)
        val receipt = f.receipt("private-receipt", "private-message")
        f.time += RETENTION_MS + 1
        val expired = f.restart()
        assertFalse(expired.clearVisit(visit))
        assertEquals(ticket.dispatchId, expired.unresolvedDispatch(scope, visit.taskId)!!.dispatchId)
        assertEquals(0, expired.privateReplyProgress(scope).count)
        f.disk.failSave = true
        fails(DataError.STORAGE_FAILED) { expired.confirm(ticket, receipt) }
        f.disk.failSave = false
        assertEquals(0, f.restart().privateReplyProgress(scope).count)
        f.disk.failAfterSave = true
        fails(DataError.STORAGE_FAILED) { f.restart().confirm(ticket, receipt) }
        f.disk.failAfterSave = false
        val final = f.restart()
        assertEquals(TaskState.COMPLETED, final.task(scope, visit.taskId)!!.state)
        assertEquals(listOf(target), final.task(scope, visit.taskId)!!.completedReplyTargets)
        assertEquals(1, final.privateReplyProgress(scope).count)
        final.confirm(ticket, receipt)
        assertEquals(1, final.privateReplyProgress(scope).count)
        val progress = final.armPrivateFollowUps(scope, true, true)
        assertEquals(PrivateReplyFollowUps.Status.PENDING, progress.image)
        assertEquals(PrivateReplyFollowUps.Status.PENDING, progress.interception)
        assertTrue(final.clearVisit(visit, completed = true))
        assertTrue(final.pendingVisits("private-messages", scope.platform).isEmpty())
        assertEquals(listOf(newcomer), final.pendingVisits("received-greetings", scope.platform))
        assertEquals(1, f.restart().privateReplyProgress(scope).count)
    }

    @Test fun absentVisitRetainsOnlyResumableSavedDraftAndKeepsOrdinaryRetirement() {
        val f = Fixture()
        val scope = ConversationScope("momo", "12345678")
        val visit = f.data.bindVisit(f.data.rememberVisit(VisitCheckpoint("private-messages", scope.platform,
            "visit", hashText("name"), hashText("row"))), scope.contactId)
        val admitted = checkNotNull(f.data.reconcileLatest(scope, listOf(f.row(null, "来信")), setOf(0), true))
        val target = admitted.rows.single().let { BaselineRow(checkNotNull(it.stableMessageId), it.contentRevision) }
        val baseline = SendBaseline(listOf(target))
        f.data.enqueue(ReplyRequest(scope, visit.taskId, listOf(target)))
        val claim = f.data.claim(scope, visit.taskId).task.claimId!!
        val projection = checkNotNull(f.data.draftBasis(scope, visit.taskId, baseline))
        f.data.prepare(scope, visit.taskId, claim, listOf("第一段", "第二段"), baseline,
            projection, ReplyTask.Generation.REMOTE)
        val ticket = f.data.reserveDispatch(scope, visit.taskId, claim, 0, "第一段", "first", baseline)
        f.time++
        val after = checkNotNull(f.data.reconcileLatest(scope, listOf(
            f.row(null, "来信", batch = "after"),
            f.row(null, "第一段", 1, "after", direction = Direction.OUTGOING))))
        val continuation = SendBaseline(after.rows.map { BaselineRow(checkNotNull(it.stableMessageId), it.contentRevision) })
        val sent = after.rows.last()
        f.data.confirm(ticket, SendReceipt("first-receipt", checkNotNull(sent.stableMessageId),
            sent.contentRevision, "第一段"), continuation, projection)
        f.data.failBeforeDispatch(scope, visit.taskId, claim)
        val restored = f.restart()
        assertFalse(restored.clearVisit(visit))
        assertEquals(listOf(visit), restored.pendingVisits("private-messages", scope.platform))
        assertEquals(SegmentState.CONFIRMED, restored.task(scope, visit.taskId)!!.segments.first().state)
        assertEquals("第二段", restored.task(scope, visit.taskId)!!.segments.last().originalText)
        assertEquals(0, restored.privateReplyProgress(scope).count)
        val empty = restored.bindVisit(restored.rememberVisit(VisitCheckpoint("private-messages", scope.platform,
            "empty", hashText("empty-name"), hashText("empty-row"))), "87654321")
        assertTrue(restored.clearVisit(empty))
        // Once the original history retention boundary expires the saved draft
        // no longer has the evidence required for safe continuation.
        f.time += RETENTION_MS + 1
        val expired = f.restart()
        assertTrue(expired.clearVisit(visit))
        assertTrue(expired.pendingVisits("private-messages", scope.platform).isEmpty())
        val task = checkNotNull(expired.task(scope, visit.taskId))
        assertEquals(TaskState.FAILED, task.state)
        assertEquals("first-receipt", task.segments.first().receiptId)
        assertEquals(0, expired.privateReplyProgress(scope).count)
    }

    @Test fun privateReplyCountIsAtomicDeduplicatedAndIndependentOfGreetingsAndExpiry() {
        val f = Fixture()
        val scope = ConversationScope("momo", "12345678")
        fun prepare(owner: String, id: String): Pair<VisitCheckpoint, DispatchTicket> {
            val original = f.data.rememberVisit(VisitCheckpoint(owner, scope.platform, id,
                hashText("name"), hashText("row-" + id)))
            val visit = f.data.bindVisit(original, scope.contactId)
            f.data.enqueue(ReplyRequest(scope, id, emptyList()))
            val task = f.data.claim(scope, id).task
            f.data.prepare(scope, id, task.claimId!!, listOf("回复"))
            return visit to f.data.reserveDispatch(scope, id, task.claimId!!, 0, "回复", "dispatch-" + id)
        }
        val (greeting, greetingTicket) = prepare("received-greetings", "greeting")
        f.data.confirm(greetingTicket, f.receipt("greeting-receipt", "greeting-message"))
        assertEquals(0, f.data.privateReplyProgress(scope).count)
        assertTrue(f.data.clearVisit(greeting))
        val (visit, ticket) = prepare("private-messages", "private")
        val receipt = f.receipt("private-receipt", "private-message")
        f.disk.failSave = true
        fails(DataError.STORAGE_FAILED) { f.data.confirm(ticket, receipt) }
        f.disk.failSave = false
        assertEquals(0, f.restart().privateReplyProgress(scope).count)
        f.disk.failAfterSave = true
        fails(DataError.STORAGE_FAILED) { f.data.confirm(ticket, receipt) }
        f.disk.failAfterSave = false
        val recovered = f.restart()
        assertEquals(1, recovered.privateReplyProgress(scope).count)
        // Crash after the final text receipt but before the parent arms follow-ups.
        // Reconcile from the durable count; no second text dispatch or count increment.
        val pendingAfterRestart = recovered.armPrivateFollowUps(scope, true, true)
        assertEquals(1, pendingAfterRestart.count)
        assertEquals(PrivateReplyFollowUps.Status.PENDING, pendingAfterRestart.image)
        assertEquals(PrivateReplyFollowUps.Status.PENDING, pendingAfterRestart.interception)
        assertEquals(pendingAfterRestart, f.restart().privateReplyProgress(scope))
        recovered.confirm(ticket, receipt)
        assertEquals(1, recovered.privateReplyProgress(scope).count)
        assertTrue(recovered.clearVisit(visit))
        f.time += RETENTION_MS + 1
        val expired = f.restart()
        assertNull(expired.task(scope, "private"))
        fails(DataError.NOT_FOUND) { expired.confirm(ticket, receipt) }
        assertEquals(1, expired.privateReplyProgress(scope).count)
        assertEquals(0, expired.privateReplyProgress(ConversationScope("momo", "87654321")).count)
        val current = f.restart()
        val next = current.rememberVisit(VisitCheckpoint("private-messages", scope.platform, "multi",
            hashText("name"), hashText("row-multi")))
        current.bindVisit(next, scope.contactId)
        current.enqueue(ReplyRequest(scope, "multi", emptyList()))
        val claim = current.claim(scope, "multi").task.claimId!!
        current.prepare(scope, "multi", claim, listOf("第一段", "第二段"))
        val first = current.reserveDispatch(scope, "multi", claim, 0, "第一段", "multi-1")
        assertEquals(TaskState.EXECUTING, current.confirm(first, f.receipt("multi-r1", "multi-s1", "第一段")).state)
        assertEquals(1, current.privateReplyProgress(scope).count)
        val second = current.reserveDispatch(scope, "multi", claim, 1, "第二段", "multi-2")
        assertEquals(TaskState.COMPLETED, current.confirm(second, f.receipt("multi-r2", "multi-s2", "第二段")).state)
        assertEquals(2, f.restart().privateReplyProgress(scope).count)

    }

    @Test fun privateFollowUpCompletionRequiresExactImageAttemptAndPreservesOrderAcrossRestart() {
        val f = Fixture()
        val scope = ConversationScope("momo", "12345678")
        val visit = f.data.rememberVisit(VisitCheckpoint("private-messages", scope.platform, "follow-up",
            hashText("name"), hashText("row")))
        f.data.bindVisit(visit, scope.contactId)
        assertEquals(PrivateReplyFollowUps.Progress(), f.data.armPrivateFollowUps(scope, true, true))
        f.data.enqueue(ReplyRequest(scope, "follow-up", emptyList()))
        val claim = f.data.claim(scope, "follow-up").task.claimId!!
        f.data.prepare(scope, "follow-up", claim, listOf("回复"))
        val ticket = f.data.reserveDispatch(scope, "follow-up", claim, 0, "回复", "follow-up-dispatch")
        f.data.confirm(ticket, f.receipt("follow-up-receipt", "follow-up-message"))
        val due = f.data.armPrivateFollowUps(scope, true, true)
        assertEquals(1, due.count)
        assertEquals(PrivateReplyFollowUps.Status.PENDING, due.image)
        assertEquals(PrivateReplyFollowUps.Status.PENDING, due.interception)
        assertFalse(f.data.completePrivateFollowUp(scope, false))
        assertFalse(f.data.completePrivateFollowUp(scope, true, "absent"))
        assertTrue(f.data.reservePrivateImage(scope, "exact-attempt"))
        assertFalse(f.data.reservePrivateImage(scope, "other-attempt"))
        val restored = f.restart()
        assertEquals("exact-attempt", restored.privateReplyProgress(scope).imageAttempt)
        val withdrawn = restored.withdrawPrivateFollowUps(scope, image = true, interception = true)
        assertEquals(PrivateReplyFollowUps.Status.PENDING, withdrawn.image)
        assertEquals("exact-attempt", withdrawn.imageAttempt)
        assertEquals(PrivateReplyFollowUps.Status.NOT_DUE, withdrawn.interception)
        assertEquals(withdrawn, f.restart().privateReplyProgress(scope))
        assertEquals(withdrawn, restored.withdrawPrivateFollowUps(scope, true, true))
        assertFalse(restored.completePrivateFollowUp(scope, false))
        assertEquals(PrivateReplyFollowUps.Progress(),
            restored.privateReplyProgress(ConversationScope("momo", "87654321")))
        assertFalse(restored.releasePrivateImage(scope, "other-attempt"))
        assertFalse(restored.completePrivateFollowUp(scope, true, "other-attempt"))
        f.disk.failAfterSave = true
        fails(DataError.STORAGE_FAILED) { restored.releasePrivateImage(scope, "exact-attempt") }
        f.disk.failAfterSave = false
        val released = f.restart()
        assertNull(released.privateReplyProgress(scope).imageAttempt)
        assertTrue(released.releasePrivateImage(scope, "exact-attempt"))
        val disabled = released.withdrawPrivateFollowUps(scope, image = true, interception = false)
        assertEquals(PrivateReplyFollowUps.Status.NOT_DUE, disabled.image)
        assertNull(disabled.imageAttempt)
        assertEquals(disabled, f.restart().privateReplyProgress(scope))
        assertEquals(PrivateReplyFollowUps.Status.PENDING,
            released.armPrivateFollowUps(scope, true, false).image)
        assertTrue(released.reservePrivateImage(scope, "exact-attempt"))
        f.disk.failSave = true
        fails(DataError.STORAGE_FAILED) { restored.completePrivateFollowUp(scope, true, "exact-attempt") }
        f.disk.failSave = false
        val recovered = f.restart()
        assertEquals(PrivateReplyFollowUps.Status.PENDING, recovered.privateReplyProgress(scope).image)
        assertTrue(recovered.completePrivateFollowUp(scope, true, "exact-attempt"))
        assertEquals(PrivateReplyFollowUps.Status.NOT_DUE, recovered.privateReplyProgress(scope).interception)
        assertFalse(recovered.completePrivateFollowUp(scope, false))
        assertEquals(PrivateReplyFollowUps.Status.PENDING,
            recovered.armPrivateFollowUps(scope, false, true).interception)
        assertTrue(recovered.completePrivateFollowUp(scope, false))
        val completed = f.restart().armPrivateFollowUps(scope, true, true)
        assertEquals(PrivateReplyFollowUps.Status.COMPLETED, completed.image)
        assertEquals(PrivateReplyFollowUps.Status.COMPLETED, completed.interception)
        assertNull(completed.imageAttempt)
        assertEquals(completed, f.restart().withdrawPrivateFollowUps(scope, true, true))
    }

    @Test fun integratedCodecAndPrivateBatchCountPreserveBothContracts() {
        val f = Fixture()
        val scope = ConversationScope("momo", "12345678")
        val visit = f.data.bindVisit(f.data.rememberVisit(VisitCheckpoint("private-messages",
            scope.platform, "visit", hashText("name"), hashText("row"))), scope.contactId)
        val raw = listOf(f.row(null, "甲"), f.row(null, "乙", 1))
        val admitted = checkNotNull(f.data.reconcileLatest(scope, raw, setOf(0, 1), true))
        val targets = admitted.replyRows.map { BaselineRow(checkNotNull(it.stableMessageId), it.contentRevision) }
        assertEquals(2, targets.size)
        f.data.enqueue(ReplyRequest(scope, visit.taskId, targets))
        val claim = f.data.claim(scope, visit.taskId).task.claimId!!
        f.data.prepare(scope, visit.taskId, claim, listOf("回复", "续"),
            generation = ReplyTask.Generation.REMOTE)
        val first = f.data.reserveDispatch(scope, visit.taskId, claim, 0, "回复", "first")
        f.data.confirm(first, f.receipt("first-r", "first-s"))
        assertEquals(0, f.data.privateReplyProgress(scope).count)
        val second = f.data.reserveDispatch(scope, visit.taskId, claim, 1, "续", "second")
        f.time++
        val current = listOf(f.row(null, "甲", 0, "next"), f.row(null, "乙", 1, "next"),
            f.row(null, "新来信", 2, "next"))
        val next = checkNotNull(f.data.reconcileLatest(scope, current))
        val pendingId = checkNotNull(next.rows.last().stableMessageId)
        val receipt = f.receipt("second-r", "second-s", "续")
        val completed = f.data.confirm(second, receipt)
        assertEquals(targets, completed.completedReplyTargets)
        assertEquals(1, f.data.privateReplyProgress(scope).count)
        f.data.confirm(second, receipt)
        assertEquals(1, f.data.privateReplyProgress(scope).count)
        f.data.armPrivateFollowUps(scope, true, true)
        assertTrue(f.data.reservePrivateImage(scope, "image-attempt"))
        assertTrue(f.data.clearVisit(visit, completed = true))
        val state = f.disk.load()
        assertEquals(listOf(pendingId), state.histories.single().pendingReplyIds)
        val ledger = state.privateReplies.single()
        assertEquals("image-attempt", ledger.imageAttempt)

        // Build exact historical visit layouts from the new count-free record.
        // Insert the retired count in v14; remove ownership for v13 and v11.
        // Remove the empty private-ledger section for message candidate v11.
        val messageOnly = ConversationCodec.encode(state.copy(privateReplies = emptyList()))
        val visitBytes = java.io.ByteArrayOutputStream().also { out ->
            java.io.DataOutputStream(out).use { d ->
                listOf(visit.owner, visit.platform, visit.taskId, visit.nameKey, visit.rowKey).forEach(d::writeUTF)
                d.writeBoolean(visit.contactId != null)
                visit.contactId?.let(d::writeUTF)
                d.writeBoolean(visit.replyTaskId != null)
                visit.replyTaskId?.let(d::writeUTF)
            }
        }.toByteArray()
        val offset = messageOnly.indices.single { i ->
            i + visitBytes.size < messageOnly.size &&
                visitBytes.indices.all { j -> messageOnly[i + j] == visitBytes[j] }
        } + visitBytes.size
        assertEquals(0, messageOnly[offset].toInt())
        val countOffset = offset - visitBytes.size + java.io.ByteArrayOutputStream().also { out ->
            java.io.DataOutputStream(out).use { d ->
                listOf(visit.owner, visit.platform, visit.taskId, visit.nameKey, visit.rowKey).forEach(d::writeUTF)
            }
        }.size()
        val oldCount = byteArrayOf(1, 0, 0, 0, 49)
        val v14 = messageOnly.copyOfRange(0, countOffset) + oldCount + messageOnly.copyOfRange(countOffset, messageOnly.size)
        java.nio.ByteBuffer.wrap(v14).putInt(14)
        assertEquals(visit, ConversationCodec.decode(v14).visits.single())
        val ownershipOffset = offset + oldCount.size
        val v13 = v14.copyOfRange(0, ownershipOffset) + v14.copyOfRange(ownershipOffset + 1, v14.size)
        java.nio.ByteBuffer.wrap(v13).putInt(13)
        assertEquals(visit, ConversationCodec.decode(v13).visits.single())
        val v11 = v13.copyOf(v13.size - 4)
        java.nio.ByteBuffer.wrap(v11).putInt(11)
        val legacy = ConversationCodec.decode(v11)
        assertTrue(legacy.privateReplies.isEmpty())
        assertEquals(listOf(pendingId), legacy.histories.single().pendingReplyIds)
        assertEquals(targets, legacy.tasks.single().completedReplyTargets)
        assertEquals(ReplyTask.Generation.REMOTE, legacy.tasks.single().generation)
        assertEquals(visit, legacy.visits.single())

        // v10 message candidate: targets, no pending or generation fields.
        val bytes = java.io.ByteArrayOutputStream()
        java.io.DataOutputStream(bytes).use { d ->
            d.writeInt(10); d.writeInt(0); d.writeInt(1)
            listOf("momo", "account", "contact", "conversation", "old").forEach(d::writeUTF)
            d.writeInt(2)
            targets.forEach { d.writeUTF(it.messageId); d.writeUTF(it.revision) }
            d.writeUTF("PENDING"); d.writeBoolean(false)
            d.writeInt(0); d.writeLong(1000); d.writeLong(1000); d.writeLong(0)
            d.writeInt(0); d.writeBoolean(false); d.writeBoolean(false)
            repeat(3) { d.writeInt(0) }
        }
        val v10 = ConversationCodec.decode(bytes.toByteArray())
        assertEquals(targets, v10.tasks.single().request.replyTargets)
        assertNull(v10.tasks.single().generation)
        assertTrue(v10.privateReplies.isEmpty())

        val restored = f.restart()
        assertEquals(ledger.progress(), restored.privateReplyProgress(scope))
        assertTrue(restored.hasPendingReply(scope, visit.taskId))
        assertFalse(restored.completePrivateFollowUp(scope, false))
        assertTrue(restored.completePrivateFollowUp(scope, true, "image-attempt"))
        // Failed terminal write cannot lose the original obligation.
        f.disk.failSave = true
        fails(DataError.STORAGE_FAILED) { restored.completePrivateFollowUp(scope, false) }
        f.disk.failSave = false
        val retry = f.restart()
        assertEquals(PrivateReplyFollowUps.Status.PENDING, retry.privateReplyProgress(scope).interception)
        assertTrue(retry.hasPendingReply(scope, visit.taskId))
        f.disk.failAfterSave = true
        fails(DataError.STORAGE_FAILED) { retry.completePrivateFollowUp(scope, false) }
        f.disk.failAfterSave = false
        val final = f.restart()
        assertEquals(1, final.privateReplyProgress(scope).count)
        assertEquals(PrivateReplyFollowUps.Status.COMPLETED, final.privateReplyProgress(scope).interception)
        assertFalse(final.hasPendingReply(scope, visit.taskId))
        assertTrue(final.pendingVisits("private-messages", scope.platform).isEmpty())
        assertTrue(f.disk.load().histories.single().pendingReplyIds.isEmpty())
        assertEquals(state.histories.single().rows.map { it.stableMessageId },
            f.disk.load().histories.single().rows.map { it.stableMessageId })
        assertEquals(targets, final.task(scope, visit.taskId)!!.completedReplyTargets)
        val writes = f.disk.successfulWrites
        assertTrue(final.completePrivateFollowUp(scope, false))
        assertEquals(writes, f.disk.successfulWrites)
    }

    @Test fun interceptionTerminatesUnsentPrivateTasksWithoutErasingReceiptsOrUnknownReservations() {
        val f = Fixture()
        val scope = ConversationScope("momo", "12345678")
        fun visit(id: String, owner: String = "private-messages", contact: String = scope.contactId) =
            f.data.bindVisit(f.data.rememberVisit(VisitCheckpoint(owner, scope.platform, id,
                hashText("name-" + id), hashText("row-" + id))), contact)
        fun draft(id: String, segments: List<String>): ReplyTask {
            f.data.enqueue(ReplyRequest(scope, id, emptyList()))
            val task = f.data.claim(scope, id).task
            return f.data.prepare(scope, id, task.claimId!!, segments)
        }
        val completedVisit = visit("completed")
        val completed = draft(completedVisit.taskId, listOf("回复"))
        val first = f.data.reserveDispatch(scope, completedVisit.taskId, completed.claimId!!, 0, "回复", "complete")
        f.data.confirm(first, f.receipt("r-complete", "s-complete"))
        val waiting = visit("waiting")
        f.data.enqueue(ReplyRequest(scope, waiting.taskId, emptyList()))
        val partialVisit = visit("partial")
        val partial = draft(partialVisit.taskId, listOf("已发", "未发"))
        val partialTicket = f.data.reserveDispatch(scope, partialVisit.taskId, partial.claimId!!, 0, "已发", "partial")
        f.data.confirm(partialTicket, f.receipt("r-partial", "s-partial", "已发"))
        f.data.failBeforeDispatch(scope, partialVisit.taskId, partial.claimId!!)
        val unknownVisit = visit("unknown")
        val unknown = draft(unknownVisit.taskId, listOf("待核验", "不能续发"))
        val unknownTicket = f.data.reserveDispatch(scope, unknownVisit.taskId, unknown.claimId!!, 0, "待核验", "unknown")
        val greeting = visit("greeting", "received-greetings")
        f.data.enqueue(ReplyRequest(scope, greeting.taskId, emptyList()))
        val other = visit("other", contact = "87654321")
        val otherScope = ConversationScope(scope.platform, "87654321")
        f.data.enqueue(ReplyRequest(otherScope, other.taskId, emptyList()))
        f.data.armPrivateFollowUps(scope, false, true)
        assertTrue(f.data.completePrivateFollowUp(scope, false))
        val restored = f.restart()
        assertEquals(1, restored.privateReplyProgress(scope).count)
        assertEquals(setOf(unknownVisit.taskId), restored.privateReplyProgress(scope).unresolvedTextTaskIds)
        assertEquals(TaskState.COMPLETED, restored.task(scope, completedVisit.taskId)!!.state)
        assertEquals(TaskState.INTERCEPTED, restored.task(scope, waiting.taskId)!!.state)
        assertFalse(restored.claim(scope, waiting.taskId).acquired)
        val retired = restored.task(scope, partialVisit.taskId)!!
        assertEquals(TaskState.INTERCEPTED, retired.state)
        assertEquals("r-partial", retired.segments.first().receiptId)
        assertNull(retired.segments.last().originalText)
        assertTrue(retired.completedReplyTargets.isEmpty())
        assertFalse(restored.resumeKnownFailure(scope, partialVisit.taskId, partial.claimId!!).acquired)
        assertEquals(TaskState.SEND_UNKNOWN, restored.task(scope, unknownVisit.taskId)!!.state)
        assertEquals(unknownTicket.dispatchId, restored.unresolvedDispatch(scope, unknownVisit.taskId)!!.dispatchId)
        assertFalse(restored.clearVisit(unknownVisit, completed = true))
        assertEquals(setOf(unknownVisit, other), restored.pendingVisits("private-messages", scope.platform).toSet())
        assertEquals(listOf(greeting), restored.pendingVisits("received-greetings", scope.platform))
        assertEquals(TaskState.PENDING, restored.task(scope, greeting.taskId)!!.state)
        assertEquals(TaskState.PENDING, restored.task(otherScope, other.taskId)!!.state)

        // A real read-only receipt may settle the unknown prefix, but the
        // remainder terminates without replaying or increasing the batch count.
        val resolved = restored.confirm(unknownTicket, f.receipt("r-unknown", "s-unknown", "待核验"))
        restored.failBeforeDispatch(scope, unknownVisit.taskId, resolved.claimId!!)
        assertTrue(restored.clearVisit(unknownVisit, completed = true))
        val final = f.restart()
        assertEquals(TaskState.INTERCEPTED, final.task(scope, unknownVisit.taskId)!!.state)
        assertEquals("r-unknown", final.task(scope, unknownVisit.taskId)!!.segments.first().receiptId)
        assertNull(final.task(scope, unknownVisit.taskId)!!.segments.last().originalText)
        assertTrue(final.privateReplyProgress(scope).unresolvedTextTaskIds.isEmpty())
        assertEquals(1, final.privateReplyProgress(scope).count)
        assertEquals(listOf(other), final.pendingVisits("private-messages", scope.platform))
    }

    @Test fun privateReplyCountCompactsLegacyReceiptsWithoutLosingProgressOrBlockingNewReplies() {
        val scope = ConversationScope("momo", "12345678")
        fun legacy(version: Int): ByteArray {
            val bytes = java.io.ByteArrayOutputStream()
            java.io.DataOutputStream(bytes).use { out ->
                out.writeInt(version)
                repeat(5) { out.writeInt(0) } // history, tasks, visits, identities, rounds
                out.writeInt(1)
                listOf(scope.platform, scope.accountId, scope.contactId, scope.conversationId).forEach(out::writeUTF)
                out.writeInt(2)
                if (version < 12) {
                    out.writeUTF(hashText("old-receipt-1")); out.writeUTF(hashText("old-receipt-2"))
                }
                if (version >= 11) {
                    out.writeUTF("PENDING"); out.writeUTF("NOT_DUE")
                    out.writeBoolean(true); out.writeUTF("exact-image-attempt")
                }
            }
            return bytes.toByteArray()
        }
        for (version in 10..12) {
            val state = ConversationCodec.decode(legacy(version))
            val progress = state.privateReplies.single().progress()
            assertEquals(2, progress.count)
            assertEquals(if (version >= 11) "exact-image-attempt" else null, progress.imageAttempt)
            val roundTrip = ConversationCodec.decode(ConversationCodec.encode(state))
            assertEquals(progress, roundTrip.privateReplies.single().progress())
        }
        // The former 65,536 lifetime-receipt cap would reject any further confirm.
        val f = Fixture()
        val small = ConversationCodec.encode(State(privateReplies = listOf(PrivateReplyLedger(scope, 1))))
        f.disk.encoded = ConversationCodec.encode(State(privateReplies = listOf(PrivateReplyLedger(scope, 65536))))
        assertEquals(small.size, f.disk.encoded!!.size)
        val data = f.restart()
        val visit = data.rememberVisit(VisitCheckpoint("private-messages", scope.platform, "after-cap",
            hashText("name"), hashText("row")))
        data.bindVisit(visit, scope.contactId)
        data.enqueue(ReplyRequest(scope, visit.taskId, emptyList()))
        val claim = data.claim(scope, visit.taskId).task.claimId!!
        data.prepare(scope, visit.taskId, claim, listOf("回复"))
        val ticket = data.reserveDispatch(scope, visit.taskId, claim, 0, "回复", "after-cap-dispatch")
        val receipt = f.receipt(ticket.dispatchId, "after-cap-message")
        data.confirm(ticket, receipt)
        assertEquals(65537, f.restart().privateReplyProgress(scope).count)
        data.confirm(ticket, receipt)
        assertEquals(65537, f.restart().privateReplyProgress(scope).count)
    }

}
