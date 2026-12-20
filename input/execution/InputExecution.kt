package com.freedom.input.execution

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.input.api.InputResult
import com.freedom.input.api.InputStatus
import com.freedom.input.api.InputWriteFailure
import java.text.BreakIterator
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicBoolean
import java.util.regex.Pattern
import kotlin.random.Random

/** PP-DEV technical comparison: one main-looper continuation per actual input step.
 * The business still consumes one final result; no other business is submitted. */
@Suppress("DEPRECATION")
internal class InputExecution(
    private val chooseChunk: (List<Int>) -> Int = { it.random() }
) {
    private val main = Handler(Looper.getMainLooper())
    private data class Completion(
        val result: InputResult,
        val failedEditor: AccessibilityNodeInfo? = null,
        val failure: InputWriteFailure? = null
    )

    private fun actualText(target: AccessibilityNodeInfo): String? =
        if (target.isShowingHintText) "" else target.text?.toString()

    fun enter(
        acquireEditor: () -> AccessibilityNodeInfo?,
        text: String,
        onProgress: (String) -> Unit = {},
        onSetTextFalse: (AccessibilityNodeInfo, InputWriteFailure) -> Unit = { _, _ -> }
    ): InputResult {
        check(Looper.myLooper() != main.looper) { "INPUT_REQUIRES_WORKER" }
        if (Thread.currentThread().isInterrupted) return InputResult(InputStatus.CANCELLED)
        val completion = CompletableFuture<Completion>()
        // Local ownership boundary only: interruption cannot release a running native action.
        val boundary = Any()
        val cancelled = AtomicBoolean()
        var terminal: Completion? = null
        var confirmed = 0
        var expected = ""
        var segments: List<String>? = null
        var index = 0
        var dwellStart = 0L
        var dwellStartUptime = 0L
        var attempted = 0

        fun finish(status: InputStatus, detail: String? = null,
                   editor: AccessibilityNodeInfo? = null, failure: InputWriteFailure? = null) {
            terminal = Completion(InputResult(status, confirmed, detail), editor, failure)
        }

        fun progress(point: String, elapsed: Long, detail: String) {
            try {
                onProgress("$point; chunk=${index + 1}/${segments?.size ?: 0}; " +
                    "elapsedMs=$elapsed; prefix=${expected.length}; attempted=$attempted; " +
                    "draftLength=${text.length}; $detail")
            } catch (_: RuntimeException) { /* Diagnostic submission cannot change input outcome. */ }
        }

        val step = object : Runnable {
            override fun run(): Unit = synchronized(boundary) {
                if (completion.isDone) return@synchronized
                var editor: AccessibilityNodeInfo? = null
                var transferred = false
                try {
                    if (cancelled.get()) {
                        finish(InputStatus.CANCELLED)
                        return@synchronized
                    }
                    if (dwellStart != 0L) {
                        val end = SystemClock.elapsedRealtime()
                        val uptime = SystemClock.uptimeMillis()
                        progress("P04", end, "completed=true; dwellDurationMs=${end - dwellStart}; " +
                            "dwellStartUptimeMs=$dwellStartUptime; uptimeMs=$uptime; " +
                            "dwellUptimeMs=${uptime - dwellStartUptime}; mode=main_callback")
                        index++
                        dwellStart = 0L
                    }
                    editor = acquireEditor()
                    val node = editor
                    if (node == null) {
                        finish(InputStatus.TARGET_LOST, "INPUT_CONTROL_UNAVAILABLE")
                        return@synchronized
                    }
                    if (segments == null) {
                        if (!node.refresh()) {
                            finish(InputStatus.READ_UNAVAILABLE, "REFRESH_FALSE")
                            return@synchronized
                        }
                        if (!node.isEnabled || !node.isEditable || node.isPassword) {
                            finish(InputStatus.TARGET_LOST, "EDITOR_UNAVAILABLE")
                            return@synchronized
                        }
                        val observed = actualText(node)
                        if (observed == null) {
                            finish(InputStatus.READ_UNAVAILABLE, "TEXT_NULL")
                            return@synchronized
                        }
                        if (!text.startsWith(observed)) {
                            finish(InputStatus.CONTENT_CONFLICT)
                            return@synchronized
                        }
                        expected = observed
                        confirmed = observed.length
                        segments = InputSegments.remaining(text, observed, chooseChunk)
                        if (segments == null) {
                            finish(InputStatus.INVALID_REQUEST)
                            return@synchronized
                        }
                    }
                    val chunks = checkNotNull(segments)
                    if (index == chunks.size) {
                        if (chunks.isNotEmpty()) {
                            if (!node.refresh()) {
                                finish(InputStatus.UNKNOWN, "REFRESH_FALSE")
                                return@synchronized
                            }
                            val observed = actualText(node)
                            if (observed == null) {
                                finish(InputStatus.UNKNOWN, "TEXT_NULL")
                                return@synchronized
                            }
                            if (observed != text) {
                                finish(InputStatus.CONTENT_CONFLICT)
                                return@synchronized
                            }
                            confirmed = observed.length
                        }
                        finish(InputStatus.COMPLETE)
                        return@synchronized
                    }
                    val next = expected + chunks[index]
                    attempted = next.length
                    val arguments = Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, next)
                    }
                    if (cancelled.get()) {
                        finish(InputStatus.CANCELLED)
                        return@synchronized
                    }
                    progress("P01", SystemClock.elapsedRealtime(), "ACTION_SET_TEXT; actionThread=main")
                    val start = SystemClock.elapsedRealtime()
                    val accepted = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
                    val end = SystemClock.elapsedRealtime()
                    progress("P02", end, "accepted=$accepted; actionThread=main; actionDurationMs=${end - start}")
                    if (!accepted) {
                        val fact = InputWriteFailure(index + 1, chunks.size, expected.length, next.length,
                            text.length, confirmed, start, end)
                        transferred = true
                        finish(InputStatus.UNKNOWN, "SET_TEXT_FALSE", node, fact)
                        return@synchronized
                    }
                    // No native node is retained during the delayed continuation.
                    editor = null
                    node.recycle()
                    val delay = Random.nextLong(500L, 901L)
                    progress("P03", SystemClock.elapsedRealtime(), "plannedDwellMs=$delay; mode=main_callback")
                    expected = next
                    dwellStart = SystemClock.elapsedRealtime()
                    dwellStartUptime = SystemClock.uptimeMillis()
                    if (!main.postDelayed(this, delay)) finish(InputStatus.UNKNOWN, "MAIN_DWELL_POST_REJECTED")
                } catch (e: RuntimeException) {
                    finish(if (segments == null) InputStatus.READ_UNAVAILABLE else InputStatus.UNKNOWN,
                        "INPUT_EXCEPTION:${e.javaClass.simpleName}")
                } finally {
                    try {
                        if (!transferred) editor?.recycle()
                    } finally {
                        terminal?.let { completion.complete(it) }
                    }
                }
                Unit
            }
        }
        if (!main.post(step)) return InputResult(InputStatus.UNKNOWN, detail = "MAIN_INPUT_POST_REJECTED")
        var interrupted = false
        val done = try {
            completion.get()
        } catch (_: InterruptedException) {
            interrupted = true
            cancelled.set(true)
            synchronized(boundary) {
                main.removeCallbacks(step)
                if (!completion.isDone) completion.complete(Completion(InputResult(InputStatus.CANCELLED, confirmed)))
            }
            completion.join()
        }
        try {
            val failedEditor = done.failedEditor
            val failure = done.failure
            if (failedEditor != null && failure != null) {
                try { onSetTextFalse(failedEditor, failure) }
                catch (_: RuntimeException) { /* Original physical result remains authoritative. */ }
                finally { failedEditor.recycle() }
            }
            return if (interrupted && done.result.status == InputStatus.COMPLETE)
                InputResult(InputStatus.CANCELLED, done.result.confirmedUtf16Length)
            else done.result
        } finally {
            if (interrupted) Thread.currentThread().interrupt()
        }
    }
}

/** Unicode extended graphemes, 1–3 per write; no whole multi-grapheme fill. */
internal object InputSegments {
    private val grapheme = Pattern.compile("\\X")
    private const val MAX_UTF16 = 2_000

    fun remaining(
        text: String,
        prefix: String,
        choose: (List<Int>) -> Int = { it.random() }
    ): List<String>? {
        if (text.isBlank() || text.length > MAX_UTF16 || !text.startsWith(prefix) || !validUtf16(text)) return null
        val matcher = grapheme.matcher(text)
        val boundaries = mutableListOf(0)
        while (matcher.find()) boundaries += matcher.end()
        if (boundaries.last() != text.length || prefix.length !in boundaries) return null
        var index = boundaries.indexOf(prefix.length)
        val count = boundaries.lastIndex
        val words = BreakIterator.getWordInstance(Locale.ROOT).apply { setText(text) }
        val segments = ArrayList<String>()
        while (index < count) {
            val left = count - index
            val max = minOf(3, if (index == 0 && left > 1) left - 1 else left)
            val candidates = (1..max).toList()
            val marks = candidates.filter {
                Character.getType(text.codePointBefore(boundaries[index + it])) in punctuation
            }
            val wordsAtBoundary = candidates.filter {
                val end = boundaries[index + it]
                val cp = text.codePointBefore(end)
                Character.isWhitespace(cp) ||
                    Character.isSpaceChar(cp) ||
                    end < text.length &&
                    words.isBoundary(end)
            }
            val choices = marks.ifEmpty { wordsAtBoundary.ifEmpty { candidates } }
            val take = if (choices.size == 1) choices.single() else choose(choices)
            if (take !in choices) return null
            segments += text.substring(boundaries[index], boundaries[index + take])
            index += take
        }
        return segments
    }

    private fun validUtf16(value: String): Boolean {
        var i = 0
        while (i < value.length) {
            val c = value[i++]
            if (Character.isHighSurrogate(c)) {
                if (i == value.length || !Character.isLowSurrogate(value[i++])) return false
            } else if (Character.isLowSurrogate(c)) return false
        }
        return true
    }

    private val punctuation = setOf(
        Character.CONNECTOR_PUNCTUATION.toInt(),
        Character.DASH_PUNCTUATION.toInt(), Character.START_PUNCTUATION.toInt(),
        Character.END_PUNCTUATION.toInt(), Character.INITIAL_QUOTE_PUNCTUATION.toInt(),
        Character.FINAL_QUOTE_PUNCTUATION.toInt(), Character.OTHER_PUNCTUATION.toInt()
    )
}
