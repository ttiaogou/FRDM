package com.freedom.input

import com.freedom.accessibility.api.EditorOperation
import com.freedom.accessibility.api.EditorOutcome
import com.freedom.accessibility.api.EditorOutcome.Reason
import com.freedom.accessibility.api.ReadRejection
import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.AccessibilityClient
import com.freedom.accessibility.api.AccessibilityAuthorization
import com.freedom.accessibility.api.AccessibilityStatus
import com.freedom.accessibility.api.AccessibilityTarget
import com.freedom.accessibility.api.EditorDispatchGuard
import com.freedom.accessibility.api.EditorTarget
import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.PageSnapshot
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.accessibility.api.WindowSnapshot
import java.lang.reflect.Proxy
import com.freedom.input.api.*
import com.freedom.input.execution.InputExecution
import com.freedom.input.execution.InputSegments
import org.junit.Assert.*
import org.junit.Test
import java.util.regex.Pattern

class TextInputTest {
    private class Editor(var content: String = "") {
        val writes = mutableListOf<String>()
        var available = true
        var result: EditorOutcome = EditorOutcome.Accepted
        var apply = true
        var beforeWrite: (() -> Unit)? = null
        var reads = 0
        fun access(target: String, operation: EditorOperation): EditorOutcome {
            if (operation is EditorOperation.Replace) beforeWrite?.invoke()
            if (!available || target != "editor") return EditorOutcome.Rejected(Reason.TARGET_LOST)
            return when (operation) {
                EditorOperation.Read -> { reads++; EditorOutcome.Text(content) }
                is EditorOperation.Replace -> {
                    if (content != operation.expected) return EditorOutcome.Rejected(Reason.CONTENT_CONFLICT)
                    writes += operation.replacement
                    if (result == EditorOutcome.Accepted && apply) content = operation.replacement
                    result
                }
            }
        }
    }
    private fun input(e: Editor, delay: Long = 700, wait: (Long) -> Unit = {}) =
        InputExecution(e::access, { delay }, wait, { it.last() })
    private fun status(expected: InputStatus, result: InputResult) = assertEquals(expected, result.status)

    @Test fun inputRefreshPreservesSourceFailureWithoutInventingTargetLoss() {
        var failure = AccessibilityReadResult.Rejected(ReadRejection.STALE, queryStage = "PAGE_DELIVERY_CONTENT_CHANGED")
        var refreshes = 0
        val platform = Proxy.newProxyInstance(AccessibilityClient::class.java.classLoader,
            arrayOf(AccessibilityClient::class.java)) { _, method, args ->
            when (method.name) {
                "readPage" -> { assertEquals(true, args[0]); refreshes++; failure }
                else -> throw AssertionError("Failed read must not select or operate editor: " + method.name)
            }
        } as AccessibilityClient
        val input = TextInput(platform)
        val cases = listOf(
            Triple(ReadRejection.STALE, "PAGE_DELIVERY_CONTENT_CHANGED", InputStatus.READ_UNAVAILABLE),
            Triple(ReadRejection.NODE_UNAVAILABLE, "ROOT_IDENTITY", InputStatus.READ_UNAVAILABLE),
            Triple(ReadRejection.BUDGET_TIME, "WAIT_DEADLINE", InputStatus.READ_UNAVAILABLE),
            Triple(ReadRejection.BUSY, "ADMISSION", InputStatus.BUSY),
            Triple(ReadRejection.NO_WINDOW, "WINDOW_SELECTION", InputStatus.TARGET_LOST),
            Triple(ReadRejection.NOT_TARGET, "ROOT_IDENTITY", InputStatus.TARGET_LOST),
            Triple(ReadRejection.AUTHORIZATION_UNKNOWN, "ADMISSION", InputStatus.CANCELLED),
            Triple(ReadRejection.STALE, "WAIT_INTERRUPTED", InputStatus.CANCELLED)
        )
        for ((reason, stage, expected) in cases) {
            failure = AccessibilityReadResult.Rejected(reason, queryStage = stage)
            val result = input.enter("你好", diagnosticScope = "test", isCancelled = { false }) { throw AssertionError("Must not select on failed read") }
            assertEquals(expected, result.status)
            assertEquals(reason, result.readReason)
            assertEquals(stage, result.queryStage)
            assertEquals(0, result.attemptedSegments)
            assertFalse(result.lastWriteUnverified)
            assertEquals(InputFactNature.NORMAL, result.nature)
        }
        assertEquals(cases.size, refreshes)
    }

    @Test fun directEditorReturnsRealReadbackAndRejectsCancelledOrStaleDispatch() {
        val bounds = ScreenBounds(0, 0, 100, 100)
        val window = WindowSnapshot(1, "com.example.target", 1, bounds, true, true)
        val original = AccessibilityStatus(AccessibilityAuthorization.GRANTED, true, true, 0,
            AccessibilityTarget(window.packageName), 1, 1, true)
        var status = original
        var cancelled = false
        var invalidateBeforeDispatch = false
        var cancelBeforeDispatch = false
        var text = ""
        var version = 0L
        var reads = 0
        var writes = 0
        val target = EditorTarget("editor", "EditText", bounds)
        val nodes = NodeSnapshot("EditText", "editor", null, null, bounds, true, false, emptyList(),
            false, editable = true, enabled = true)
        val platform = Proxy.newProxyInstance(AccessibilityClient::class.java.classLoader,
            arrayOf(AccessibilityClient::class.java)) { _, method, args ->
            when (method.name) {
                "status" -> status
                "readPage" -> {
                    assertEquals(true, args[0])
                    AccessibilityReadResult.Success(PageSnapshot(window, nodes, ++version, version, status, status))
                }
                "accessEditor" -> {
                    assertEquals(window, args[0])
                    assertEquals(target, args[1])
                    val operation = args[2] as EditorOperation
                    if (invalidateBeforeDispatch) status = status.copy(windowRevision = status.windowRevision + 1)
                    if (cancelBeforeDispatch) cancelled = true
                    (args[3] as EditorDispatchGuard).execute {
                        when (operation) {
                            EditorOperation.Read -> { reads++; EditorOutcome.Text(text) }
                            is EditorOperation.Replace -> {
                                assertEquals(text, operation.expected)
                                writes++
                                text = operation.replacement
                                EditorOutcome.Accepted
                            }
                        }
                    }
                }
                else -> throw AssertionError(method.name)
            }
        } as AccessibilityClient
        val input = TextInput(platform)
        val result = input.enter("字", diagnosticScope = "test", isCancelled = { cancelled }) { target }
        assertEquals(InputStatus.COMPLETE, result.status)
        assertEquals(1, result.confirmedUtf16Length)
        assertEquals(1, writes)
        assertEquals(2, reads)
        assertEquals(2L, version)
        val page = PageSnapshot(window, nodes, ++version, version, status, status)
        assertTrue(input.matches(page, target, "字") { cancelled })
        val priorReads = reads
        invalidateBeforeDispatch = true
        assertFalse(input.matches(page, target, "字") { cancelled })
        assertEquals(priorReads, reads)
        invalidateBeforeDispatch = false
        cancelBeforeDispatch = true
        val current = PageSnapshot(window, nodes, ++version, version, status, status)
        assertFalse(input.matches(current, target, "字") { cancelled })
        assertEquals(priorReads, reads)
        assertEquals(1, writes)
    }

    @Test fun packsOneToThreeGraphemesWithoutWholeMultiCharacterWrite() {
        for (length in 1..200) {
            val text = "字".repeat(length)
            for (choose in listOf<(List<Int>) -> Int>({ it.first() }, { it.last() })) {
                val parts = checkNotNull(InputSegments.remaining(text, "", choose))
                assertEquals(text, parts.joinToString(""))
                assertTrue(parts.all { it.length in 1..3 })
                if (length > 1) assertTrue(parts.size > 1)
            }
        }
        assertEquals("你好，", InputSegments.remaining("你好，朋友呀", "") { it.last() }!!.first())
    }
    @Test fun preservesExtendedGraphemeClusters() {
        val text = "A👩🏽‍🚀e\u0301🇨🇳1️⃣。B"
        val parts = checkNotNull(InputSegments.remaining(text, ""))
        val pattern = Pattern.compile("\\X")
        fun clusters(s: String): List<String> { val m = pattern.matcher(s); return buildList { while (m.find()) add(m.group()) } }
        assertEquals(clusters(text), parts.flatMap(::clusters))
        assertTrue(parts.all { clusters(it).size in 1..3 })
        assertNull(InputSegments.remaining("e\u0301你好", "e"))
        assertNull(InputSegments.remaining("\uD800", ""))
    }
    @Test fun confirmsEveryCumulativeWriteAndFinalText() {
        val e = Editor(); val waits = mutableListOf<Long>()
        val confirmed = mutableListOf<Pair<Int, Int>>()
        var started = 0
        val r = input(e, 500) { waits += it }.enter("editor", "", "你好，朋友呀",
            onStarted = { assertEquals(0, e.reads); assertTrue(e.writes.isEmpty()); started++ },
            onSegmentConfirmed = { length, attempted -> confirmed += length to attempted })
        assertEquals(1, started)
        status(InputStatus.COMPLETE, r)
        val parts = InputSegments.remaining("你好，朋友呀", "") { it.last() }!!
        assertEquals(parts.runningFold("") { prefix, part -> prefix + part }.drop(1), e.writes)
        assertEquals(List(parts.size) { 500L }, waits)
        assertEquals(e.writes.mapIndexed { index, value -> value.length to index + 1 }, confirmed)
        assertEquals(e.content.length, r.confirmedUtf16Length)
        assertFalse(r.lastWriteUnverified); assertEquals(InputFactNature.NORMAL, r.nature)
        assertEquals(parts.size + 1, e.reads)

        for (withProgress in listOf(false, true)) {
            val editor = Editor()
            val observed = mutableListOf<Pair<Int, Int>>()
            val delays = mutableListOf<Long>()
            val execution = input(editor, 500) { delays += it }
            val withoutStart = execution.enter(
                "editor", "", "你好，朋友呀",
                onStarted = null,
                onSegmentConfirmed = if (withProgress) ({ length, attempt ->
                    observed += length to attempt
                    error("Optional progress consumer failed")
                }) else null
            )
            assertEquals(r, withoutStart)
            assertEquals(e.writes, editor.writes)
            assertEquals(e.reads, editor.reads)
            assertEquals(waits, delays)
            assertEquals(if (withProgress) confirmed else emptyList<Pair<Int, Int>>(), observed)

            // The same execution owner must release its busy flag, even without
            // a report consumer or after a failing optional progress callback.
            val writesBefore = editor.writes.toList()
            val readsBefore = editor.reads
            val waitsBefore = delays.toList()
            val again = execution.enter("editor", "你好，朋友呀", "你好，朋友呀")
            status(InputStatus.COMPLETE, again)
            assertEquals("你好，朋友呀".length, again.confirmedUtf16Length)
            assertEquals(0, again.attemptedSegments)
            assertFalse(again.lastWriteUnverified)
            assertEquals(writesBefore, editor.writes)
            assertEquals(readsBefore + 1, editor.reads)
            assertEquals(waitsBefore, delays)
            assertEquals(if (withProgress) confirmed else emptyList<Pair<Int, Int>>(), observed)
        }
    }
    @Test fun oneGraphemeStillWaitsAndReads() {
        val e = Editor(); var waits = 0
        status(InputStatus.COMPLETE, input(e, 900) { assertEquals(900L, it); waits++ }.enter("editor", "", "👩‍🚀"))
        assertEquals(1, waits); assertEquals(2, e.reads); assertEquals(1, e.writes.size)
    }
    @Test fun refusesUnownedDraftAndInvalidRequests() {
        val e = Editor("用户草稿"); val i = input(e)
        status(InputStatus.CONTENT_CONFLICT, i.enter("editor", "", "你好"))
        assertTrue(e.writes.isEmpty())
        status(InputStatus.INVALID_REQUEST, i.enter("editor", "x", "你好"))
        status(InputStatus.INVALID_REQUEST, i.enter("editor", "", "字".repeat(2001)))
        status(InputStatus.INVALID_REQUEST, i.enter("editor", "", " "))
        assertEquals("用户草稿", e.content)
    }
    @Test fun requiresActualReadbackEvenWhenWriteAccepted() {
        val e = Editor(); e.apply = false
        val confirmed = mutableListOf<Int>()
        val r = input(e).enter("editor", "", "你好朋友",
            onSegmentConfirmed = { length, _ -> confirmed += length })
        status(InputStatus.CONTENT_CONFLICT, r); assertTrue(r.lastWriteUnverified); assertEquals(1, e.writes.size)
        assertTrue(confirmed.isEmpty())
        // A changed editor alone cannot distinguish an external edit from an unsuccessful write.
        assertEquals(InputFactNature.ANOMALY, r.nature)
    }
    @Test fun detectsUserEditAtFinalCompareAndDuringDwell() {
        val e = Editor(); e.beforeWrite = { e.content = "用户编辑" }
        status(InputStatus.CONTENT_CONFLICT, input(e).enter("editor", "", "你好朋友"))
        assertTrue(e.writes.isEmpty())
        val e2 = Editor(); val r = input(e2) { e2.content = "用户编辑" }.enter("editor", "", "你好朋友")
        status(InputStatus.CONTENT_CONFLICT, r)
        assertEquals(1, e2.writes.size); assertEquals("用户编辑", e2.content)
    }
    @Test fun stopsOnRevocationBeforeOrAfterWrite() {
        val e = Editor(); status(InputStatus.CANCELLED, input(e).enter("editor", "", "你好") { true })
        assertTrue(e.writes.isEmpty())
        var stopped = false; val e2 = Editor()
        val r = input(e2) { stopped = true }.enter("editor", "", "你好朋友") { stopped }
        status(InputStatus.CANCELLED, r); assertTrue(r.lastWriteUnverified); assertEquals(1, e2.writes.size)
        assertEquals(InputFactNature.NORMAL, r.nature)
    }
    @Test fun targetLossAndUnknownWriteNeverTriggerAnotherWrite() {
        val e = Editor(); val r = input(e) { e.available = false }.enter("editor", "", "你好朋友")
        status(InputStatus.TARGET_LOST, r); assertTrue(r.lastWriteUnverified); assertEquals(1, e.writes.size)
        assertEquals(InputFactNature.NORMAL, r.nature)
        val e2 = Editor(); e2.result = EditorOutcome.Unknown
        val r2 = input(e2).enter("editor", "", "你好朋友")
        status(InputStatus.UNKNOWN, r2); assertTrue(r2.lastWriteUnverified); assertEquals(1, e2.writes.size)
        assertEquals(InputFactNature.FAULT, r2.nature)
        val unknown = InputExecution<String>({ _, operation ->
            if (operation == EditorOperation.Read) EditorOutcome.Unknown else error("No write without a read")
        }).enter("editor", "", "你好朋友")
        status(InputStatus.UNKNOWN, unknown)
        assertFalse(unknown.lastWriteUnverified)
        assertEquals(InputFactNature.NORMAL, unknown.nature)
    }
    @Test fun unknownReadAfterAcceptedWriteDeclaresFaultButInitialUnavailableDoesNot() {
        val e = Editor()
        var unavailable = false
        val input = InputExecution<String>({ target, operation ->
            if (unavailable && operation is EditorOperation.Read) EditorOutcome.Rejected(Reason.UNAVAILABLE,
                readReason = ReadRejection.BUDGET_TIME, queryStage = "EDITOR_REFRESH")
            else e.access(target, operation)
        }, { 500L }, { unavailable = true }, { it.last() })
        val result = input.enter("editor", "", "你好朋友")
        status(InputStatus.UNKNOWN, result)
        assertEquals(InputFactNature.FAULT, result.nature)
        assertTrue(result.lastWriteUnverified)
        assertEquals(1, result.attemptedSegments)
        assertEquals(1, e.writes.size)
        assertEquals(ReadRejection.BUDGET_TIME, result.readReason)
        assertEquals("EDITOR_REFRESH", result.queryStage)
        val initial = input.enter("editor", "", "你好朋友")
        status(InputStatus.READ_UNAVAILABLE, initial)
        assertEquals(InputFactNature.NORMAL, initial.nature)
        assertEquals(0, initial.attemptedSegments)
        assertEquals(1, e.writes.size)
        assertEquals(ReadRejection.BUDGET_TIME, initial.readReason)
        assertEquals("EDITOR_REFRESH", initial.queryStage)
    }
    @Test fun distinguishesKnownPartialAndSupportsExactExplicitResume() {
        val e = Editor(); val r = input(e) { e.result = EditorOutcome.Rejected(Reason.NOT_WRITTEN) }
            .enter("editor", "", "你好朋友")
        status(InputStatus.PARTIAL, r)
        assertEquals(e.content.length, r.confirmedUtf16Length); assertFalse(r.lastWriteUnverified)
        val prefix = e.content
        assertTrue(prefix.isNotEmpty() && prefix.length < "你好朋友".length)
        e.result = EditorOutcome.Accepted
        status(InputStatus.COMPLETE, input(e).enter("editor", prefix, "你好朋友"))
        assertEquals("你好朋友", e.content)
        val text = "你好，朋友👩‍🚀今天开心吗"
        val plan = InputSegments.seededRemaining(text, "", 71L)!!
        assertEquals(text, plan.joinToString(""))
        for (index in 0..plan.size) {
            val prefix = plan.take(index).joinToString("")
            assertEquals(plan.drop(index), InputSegments.seededRemaining(text, prefix, 71L))
        }
        assertNull(InputSegments.seededRemaining(text, "不是原文", 71L))
    }
    @Test fun observationCallbackCannotChangeVerifiedInputResult() {
        val e = Editor()
        val confirmed = mutableListOf<Pair<Int, Int>>()
        val r = input(e).enter("editor", "", "你好朋友",
            onSegmentConfirmed = { length, attempt ->
                confirmed += length to attempt
                error("diagnostic sink failed")
            })
        status(InputStatus.COMPLETE, r)
        assertEquals("你好朋友", e.content)
        assertEquals(e.writes.size, r.attemptedSegments)
        assertEquals(e.writes.size + 1, e.reads)
        assertEquals(e.writes.mapIndexed { index, text -> text.length to (index + 1) }, confirmed)
        assertEquals(e.content.length, r.confirmedUtf16Length)
        assertFalse(r.lastWriteUnverified)
        assertEquals(InputFactNature.NORMAL, r.nature)
    }
    @Test fun invalidDwellDoesNotWriteAndConcurrentEntryIsRejected() {
        val e = Editor()
        val invalidDwell = input(e, 499).enter("editor", "", "你好")
        status(InputStatus.NOT_WRITTEN, invalidDwell)
        assertEquals(InputFactNature.FAULT, invalidDwell.nature)
        assertTrue(e.writes.isEmpty())
        lateinit var i: InputExecution<String>
        i = input(e) { status(InputStatus.BUSY, i.enter("editor", "", "别写")) }
        status(InputStatus.COMPLETE, i.enter("editor", "", "你好"))
        assertEquals(listOf("你", "你好"), e.writes)
    }

    @Test fun nextWriteStillRejectsUserEditAfterPreviousReadback() {
        val editor = Editor()
        var attempts = 0
        editor.beforeWrite = {
            if (++attempts == 2) editor.content = "用户编辑"
        }
        val result = input(editor).enter("editor", "", "你好朋友")
        status(InputStatus.CONTENT_CONFLICT, result)
        assertEquals(2, attempts)
        assertEquals(1, editor.writes.size)
        assertEquals(editor.writes.single().length, result.confirmedUtf16Length)
        assertEquals("用户编辑", editor.content)
        assertFalse(result.lastWriteUnverified)
    }

    @Test fun postWriteBusyStopsInputWithoutAnotherWrite() {
        var writes = 0
        var draft = ""
        val execution = InputExecution<String>({ _, operation ->
            when (operation) {
                is EditorOperation.Replace -> {
                    assertEquals(draft, operation.expected)
                    draft = operation.replacement
                    writes++
                    EditorOutcome.Accepted
                }
                EditorOperation.Read -> if (writes == 0) EditorOutcome.Text(draft)
                    else EditorOutcome.Rejected(Reason.BUSY)
            }
        }, { 700L }, {}, { it.first() })
        val result = execution.enter("editor", "", "ABCD")
        status(InputStatus.UNKNOWN, result)
        assertEquals(1, writes)
        assertEquals(1, result.attemptedSegments)
        assertEquals(0, result.confirmedUtf16Length)
        assertTrue(result.lastWriteUnverified)
    }

}
