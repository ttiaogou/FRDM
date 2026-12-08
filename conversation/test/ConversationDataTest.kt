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
        override fun load(): State {
            check(!broken)
            return encoded?.let(ConversationCodec::decode) ?: State()
        }
        override fun save(state: State) {
            check(!failSave)
            encoded = ConversationCodec.encode(state)
            check(!failAfterSave)
        }
    }
    private class Fixture {
        val disk = Memory()
        var time = 1000L
        val facts = mutableListOf<DataFact>()
        fun restart() = ConversationData(disk, { time }, { facts += it })
        val data = restart()
        val scope = ConversationScope("momo", "account", "contact", "conversation")
        fun row(id: String?, text: String, index: Int = 0, batch: String = "batch-1",
                quality: Quality = Quality.VERIFIED, direction: Direction = Direction.INCOMING,
                kind: Kind = Kind.TEXT, timestamp: Long? = null) =
            MessageEvidence(batch, index, "visual-$index", hashText(text), id, direction,
                "verified-direction", kind, quality, text, text, time, timestamp)
        fun claim(id: String = "task", trigger: MessageEvidence? = null): ReplyTask {
            data.enqueue(ReplyRequest(scope, id, trigger?.stableMessageId, trigger?.contentRevision))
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

    @Test fun scopesAreIsolatedAndUnprovenRowsAreNotPermanentAnchors() {
        val f = Fixture()
        val first = f.row("id1", "消息")
        f.data.record(f.scope, listOf(first, f.row(null, "消息", 1)))
        assertEquals(2, f.data.history(f.scope).size)
        val other = ConversationScope("momo", "other", "contact", "conversation")
        assertTrue(f.data.history(other).isEmpty())
        f.time++
        val next = f.row(null, "消息", batch = "batch-2")
        assertEquals(1, f.data.record(f.scope, listOf(next)).size)
        assertEquals(3, f.data.history(f.scope).size)
        assertNull(f.data.history(f.scope).last().stableMessageId)
    }

    @Test fun latestLocalIdentityUsesOrderedOverlapAndRejectsAmbiguousRepeatedContent() {
        val f = Fixture()
        fun rows(batch: String, vararg values: String) =
            values.mapIndexed { i, text -> f.row(null, text, i, batch) }
        val first = f.data.reconcileLatest(f.scope, rows("first", "甲", "一样", "一样"), 3)!!
        assertFalse(first.existingContact)
        assertEquals(3, first.rows.map { it.stableMessageId }.distinct().size)
        f.time++
        val repeated = f.restart().reconcileLatest(f.scope, rows("second", "甲", "一样", "一样"))!!
        assertEquals(first.rows.map { it.stableMessageId }, repeated.rows.map { it.stableMessageId })
        val appended = f.restart().reconcileLatest(f.scope, rows("third", "甲", "一样", "一样", "新消息"))!!
        assertEquals(first.rows.map { it.stableMessageId }, appended.rows.dropLast(1).map { it.stableMessageId })
        assertFalse(first.rows.any { it.stableMessageId == appended.rows.last().stableMessageId })
        val ambiguous = f.restart().reconcileLatest(f.scope, rows("ambiguous", "一样", "一样"))
        assertNull(ambiguous)
        f.time++
        val shifted = f.restart().reconcileLatest(f.scope, rows("shifted", "一样", "新消息", "后一条"))!!
        assertEquals(listOf("甲", "一样", "一样", "新消息", "后一条"), shifted.context.map { it.text })
        f.time++
        val shiftedAgain = f.restart().reconcileLatest(f.scope, rows("shifted-again", "新消息", "后一条", "最后"))!!
        assertEquals(listOf("甲", "一样", "一样", "新消息", "后一条", "最后"), shiftedAgain.context.map { it.text })
        f.time++
        val detached = f.restart().reconcileLatest(f.scope, rows("detached", "未见过的最新未读"), 1)!!
        assertEquals(listOf("未见过的最新未读"), detached.context.map { it.text })
        assertTrue(detached.existingContact)
        assertNull(f.restart().reconcileLatest(f.scope, rows("stale", "一样"), 1))
        val other = ConversationScope("momo", "other", "contact", "conversation")
        val isolated = f.restart().reconcileLatest(other, rows("isolated", "甲"), 1)!!
        assertFalse(isolated.existingContact)
        assertNotEquals(first.rows.first().stableMessageId, isolated.rows.first().stableMessageId)
    }

    @Test fun repeatedObservationAndOcrRevisionAreNotNewMessagesButSameTextCanBeDistinct() {
        val f = Fixture()
        val first = f.row("m1", "一样", 0)
        val second = f.row("m2", "一样", 1)
        f.data.record(f.scope, listOf(first, second))
        f.data.record(f.scope, listOf(first, second))
        assertEquals(2, f.data.history(f.scope).size)
        f.time++
        val revised = f.row("m1", "修正", batch = "batch-2")
        f.data.record(f.scope, listOf(revised))
        assertEquals(2, f.data.history(f.scope).size)
        assertEquals("修正", f.data.history(f.scope).first().rawText)
        assertEquals("一样", f.data.history(f.scope).last().rawText)
    }

    @Test fun currentRowsWinAndHistoryRequiresChronologicalEvidence() {
        val f = Fixture()
        f.data.record(f.scope, listOf(f.row("m1", "早", 0), f.row("m2", "中", 1)))
        f.time++
        val current = listOf(f.row("m2", "中修正", 0, "batch-2"), f.row("m3", "晚", 1, "batch-2"))
        val context = f.data.record(f.scope, current)
        assertEquals(listOf("早", "中修正", "晚"), context.map { it.text })
        assertEquals(listOf(false, true, true), context.map { it.current })
        assertEquals(listOf("无锚点"), f.data.context(f.scope, listOf(f.row("m4", "无锚点", batch = "batch-3"))).map { it.text })
        f.time++
        f.data.record(f.scope, listOf(f.row("older", "有时间", batch = "batch-4", timestamp = 20)))
        assertEquals(listOf("有时间", "当前"), f.data.context(f.scope,
            listOf(f.row("new", "当前", batch = "batch-5", timestamp = 30))).map { it.text })
    }

    @Test fun contextKeepsThirtyQualifiedTextsAndNeverPromotesPartialOrSystemRows() {
        val f = Fixture()
        val rows = (0..34).map { f.row("m$it", "字".repeat(2200), it) } +
            listOf(f.row("p", "部分", 35, quality = Quality.PARTIAL),
                f.row("s", "通知", 36, kind = Kind.SYSTEM),
                f.row("u", "未知", 37, direction = Direction.UNKNOWN),
                f.row("e", "文字\uFFFC", 38))
        val context = f.data.record(f.scope, rows)
        assertEquals(30, context.size)
        assertEquals("m5", context.first().stableMessageId)
        assertTrue(context.all { it.text.length == 2000 })
        assertEquals(39, f.data.history(f.scope).size)
        assertNull(f.row("bad", "你好\u200d", batch = "next").qualifiedText())
        assertNull(f.row("punct", "？？？", batch = "next").qualifiedText())
    }

    @Test fun taskClaimsAreAtomicAndContentRevisionCannotCreateSecondTask() {
        val f = Fixture()
        val row = f.row("m1", "你好")
        f.data.record(f.scope, listOf(row))
        f.data.enqueue(ReplyRequest(f.scope, "task", "m1", row.contentRevision))
        val start = CountDownLatch(1)
        val wins = AtomicInteger()
        val threads = List(8) { thread {
            start.await()
            if (f.data.claim(f.scope, "task").acquired) wins.incrementAndGet()
        } }
        start.countDown(); threads.forEach { it.join() }
        assertEquals(1, wins.get())
        f.time++
        val correction = f.row("m1", "修正", batch = "batch-2")
        f.data.record(f.scope, listOf(correction))
        val duplicate = f.data.enqueue(ReplyRequest(f.scope, "another", "m1", correction.contentRevision))
        assertEquals("task", duplicate.request.taskId)
        assertFalse(f.data.claim(f.scope, "task").acquired)
    }

    @Test fun claimRejectsStaleOrUnqualifiedTriggerAndAllowsNewSameTextMessage() {
        val f = Fixture()
        val first = f.row("one", "同文")
        val second = f.row("two", "同文", 1)
        f.data.record(f.scope, listOf(first, second))
        f.data.enqueue(ReplyRequest(f.scope, "first", "one", first.contentRevision))
        f.time++
        f.data.record(f.scope, listOf(f.row("one", "改变", batch = "batch-2")))
        fails(DataError.INVALID_EVIDENCE) { f.data.claim(f.scope, "first") }
        assertEquals(TaskState.EXECUTING, f.claim("second", second).state)
        fails(DataError.INVALID_EVIDENCE) {
            f.data.enqueue(ReplyRequest(f.scope, "invalid", "missing", hashText("内容")))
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

    @Test fun receiptIsExactIdempotentAndCannotConfirmAnotherTaskOrChangedRevision() {
        val f = Fixture()
        val t = f.prepared()
        val ticket = f.data.reserveDispatch(f.scope, "task", t.claimId!!, 0, "回复", "dispatch1")
        fails(DataError.INVALID_EVIDENCE) { f.data.confirm(ticket, f.receipt(text = "错误")) }
        val receipt = f.receipt()
        assertEquals(TaskState.COMPLETED, f.data.confirm(ticket, receipt).state)
        assertEquals(TaskState.COMPLETED, f.data.confirm(ticket, receipt).state)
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
        fails(DataError.STORAGE_FAILED) { f.restart().history(f.scope) }
        assertNotNull(f.disk.encoded)
    }

    @Test fun historyExpiresFromFirstRecordButUnknownSendIsNeverEvicted() {
        val f = Fixture()
        f.data.record(f.scope, listOf(f.row("m1", "历史")))
        val task = f.prepared()
        f.data.reserveDispatch(f.scope, "task", task.claimId!!, 0, "回复", "d")
        f.time += RETENTION_MS - 1
        f.data.record(f.scope, listOf(f.row("m2", "新", batch = "batch-2")))
        assertEquals(2, f.data.history(f.scope).size)
        f.time++
        assertTrue(f.restart().history(f.scope).isEmpty())
        assertEquals(TaskState.SEND_UNKNOWN, f.restart().task(f.scope, "task")!!.state)
    }

    @Test fun codecRoundTripRetainsEvidenceAndRejectsTruncatedTrailingOrOversizedData() {
        val f = Fixture()
        f.data.record(f.scope, listOf(f.row("m1", "内容")))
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

    @Test fun capacityRefusesNewWorkWithoutEvictingUnknownAndHashLookupIsScoped() {
        val f = Fixture()
        val task = f.prepared()
        f.data.reserveDispatch(f.scope, "task", task.claimId!!, 0, "回复", "dispatch")
        val stored = f.disk.load()
        f.disk.save(State(stored.histories, stored.tasks + List(MAX_TASKS - 1) { i ->
            ReplyTask(ReplyRequest(f.scope, "pending-$i", null, null), TaskState.PENDING, null,
                0, f.time, f.time, 0, emptyList())
        }))
        val restored = f.restart()
        fails(DataError.CAPACITY) { restored.enqueue(ReplyRequest(f.scope, "overflow", null, null)) }
        val matches = restored.matchingReplyTasks(f.scope, "回复", 0)
        assertEquals(listOf("task"), matches.map { it.request.taskId })
        assertEquals(TaskState.SEND_UNKNOWN, matches.single().state)
        assertTrue(restored.matchingReplyTasks(ConversationScope("momo", "other", "contact", "conversation"), "回复", 0).isEmpty())
        assertNotNull(restored.unresolvedDispatch(f.scope, "task"))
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
    }


    @Test fun admittedPartialProjectionSurvivesRestartWithoutPromotingRawQuality() {
        val f = Fixture()
        val raw = "e你好"
        val evidence = MessageEvidence("batch-1", 0, "visual", hashText(raw), "m1", Direction.INCOMING,
            "verified-direction", Kind.TEXT, Quality.PARTIAL, raw, "你好", f.time, 100L,
            ProjectionCoverage.PARTIAL, 0.85f)
        val context = f.data.record(f.scope, listOf(evidence))
        assertEquals(listOf("你好"), context.map { it.text })
        val restored = f.restart()
        val saved = restored.history(f.scope).single()
        assertEquals(raw, saved.rawText)
        assertEquals(Quality.PARTIAL, saved.quality)
        assertEquals(ProjectionCoverage.PARTIAL, saved.projectionCoverage)
        assertEquals(0.85f, saved.projectionConfidence!!, 0f)
        assertEquals("你好", saved.qualifiedText())
        val current = f.row("m2", "新的", batch = "batch-2", timestamp = 200L)
        assertEquals(listOf("你好", "新的"), restored.context(f.scope, listOf(current)).map { it.text })
        restored.enqueue(ReplyRequest(f.scope, "task", "m1", saved.contentRevision))
        assertTrue(restored.claim(f.scope, "task").acquired)
    }

    @Test fun partialCoverageDoesNotAuthorizeUnknownDirectionMediaOrMissingProof() {
        val f = Fixture()
        fun evidence(quality: Quality, coverage: ProjectionCoverage, score: Float?,
                     kind: Kind = Kind.TEXT, direction: Direction = Direction.INCOMING,
                     text: String = "你好") =
            MessageEvidence("batch", 0, "visual", hashText("原始"), "m1", direction, "verified-direction",
                kind, quality, "原始", text, f.time, null, coverage, score)
        assertNull(evidence(Quality.PARTIAL, ProjectionCoverage.NONE, null).qualifiedText())
        assertNull(evidence(Quality.PARTIAL, ProjectionCoverage.PARTIAL, null).qualifiedText())
        assertNull(evidence(Quality.PARTIAL, ProjectionCoverage.COMPLETE, 0.9f).qualifiedText())
        assertNull(evidence(Quality.UNRESOLVED, ProjectionCoverage.PARTIAL, 0.9f).qualifiedText())
        assertNull(evidence(Quality.PARTIAL, ProjectionCoverage.PARTIAL, 0.9f, Kind.IMAGE).qualifiedText())
        assertNull(evidence(Quality.PARTIAL, ProjectionCoverage.PARTIAL, 0.9f,
            direction = Direction.UNKNOWN).qualifiedText())
        assertNull(evidence(Quality.PARTIAL, ProjectionCoverage.PARTIAL, 0.9f,
            text = "你好[表情/图形未识别]").qualifiedText())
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

}
