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
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.LockSupport
import java.util.regex.Pattern
import kotlin.random.Random

/** Single bounded input invocation. Only this tool writes segments and confirms the final text. */
internal class InputExecution(
    private val pause: (Long) -> Unit = { delay ->
        // Diagnostic A/B: retain the synchronous caller and the original dwell;
        // use timed parking rather than Thread.sleep. Spurious returns cannot shorten it.
        val deadline = System.nanoTime() + delay * 1_000_000L
        while (true) {
            if (Thread.interrupted()) throw InterruptedException()
            val remaining = deadline - System.nanoTime()
            if (remaining <= 0L) break
            LockSupport.parkNanos(remaining)
        }
    },
    private val chooseChunk: (List<Int>) -> Int = { it.random() }
) {

    private val main = Handler(Looper.getMainLooper())

    private data class WriteReceipt(val accepted: Boolean, val start: Long, val end: Long)

    /** Diagnostic A/B: only the physical SET_TEXT call runs on main.
     * Keep the caller's node owned until the actual action returns. */
    private fun writeOnMain(target: AccessibilityNodeInfo, arguments: Bundle): WriteReceipt {
        check(Looper.myLooper() != main.looper) { "INPUT_REQUIRES_WORKER" }
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        val task = FutureTask {
            val start = SystemClock.elapsedRealtime()
            val accepted = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
            WriteReceipt(accepted, start, SystemClock.elapsedRealtime())
        }
        // One local handoff: cancellation can withdraw only a not-yet-claimed action.
        val claimed = AtomicBoolean()
        val dispatch = Runnable { if (claimed.compareAndSet(false, true)) task.run() }
        check(main.post(dispatch)) { "MAIN_WRITE_POST_REJECTED" }
        var interrupted = false
        try {
            while (true) {
                try {
                    return task.get()
                } catch (e: InterruptedException) {
                    interrupted = true
                    if (claimed.compareAndSet(false, true)) {
                        main.removeCallbacks(dispatch)
                        throw e
                    }
                    // Already executing: receive its real result before releasing the node.
                } catch (e: ExecutionException) {
                    when (val cause = e.cause) {
                        is RuntimeException -> throw cause
                        is Error -> throw cause
                        else -> throw IllegalStateException("MAIN_WRITE_FAILED", cause)
                    }
                }
            }
        } finally {
            if (interrupted) Thread.currentThread().interrupt()
        }
    }

    /** Refresh the editor and check its own attributes at entry. */
    private fun editorStatus(target: AccessibilityNodeInfo, initial: Boolean): Pair<InputStatus, String>? {
        if (!target.refresh()) return InputStatus.READ_UNAVAILABLE to "REFRESH_FALSE"
        if (initial && (!target.isEnabled || !target.isEditable || target.isPassword))
            return InputStatus.TARGET_LOST to "EDITOR_UNAVAILABLE"
        return null
    }

    private fun actualText(target: AccessibilityNodeInfo): String? =
        if (target.isShowingHintText) "" else target.text?.toString()

    fun enter(
        target: AccessibilityNodeInfo,
        text: String,
        onProgress: (String) -> Unit = {},
        onSetTextFalse: (InputWriteFailure) -> Unit = {}
    ): InputResult {
        var confirmed = 0
        var unverified = false
        var expected = ""

        fun result(status: InputStatus, detail: String? = null): InputResult = InputResult(status, confirmed, detail)

        fun verify(value: String, initial: Boolean = false): InputResult? {
            if (Thread.currentThread().isInterrupted) return result(InputStatus.CANCELLED)
            var readFailure: String? = null
            val observed = try {
                editorStatus(target, initial)?.let { (status, detail) ->
                    return result(if (unverified && status == InputStatus.READ_UNAVAILABLE)
                        InputStatus.UNKNOWN else status, detail)
                }
                actualText(target)
            } catch (e: RuntimeException) {
                readFailure = "READ_EXCEPTION:${e.javaClass.simpleName}"
                null
            }
            if (Thread.currentThread().isInterrupted) return result(InputStatus.CANCELLED)
            if (observed == null) return result(if (unverified) InputStatus.UNKNOWN else InputStatus.READ_UNAVAILABLE, readFailure ?: "TEXT_NULL")
            if (initial) {
                if (!text.startsWith(observed)) return result(InputStatus.CONTENT_CONFLICT)
                expected = observed
            } else if (observed != value) return result(InputStatus.CONTENT_CONFLICT)
            confirmed = observed.length
            unverified = false
            return null
        }

        verify(expected, initial = true)?.let { return it }
        val segments = InputSegments.remaining(text, expected, chooseChunk)
            ?: return InputResult(InputStatus.INVALID_REQUEST)
        for ((index, segment) in segments.withIndex()) {
            if (Thread.currentThread().isInterrupted) return result(InputStatus.CANCELLED)
            val next = expected + segment
            val delay = Random.nextLong(500L, 901L)
            val arguments = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, next)
            }
            fun progress(point: String, elapsed: Long, detail: String = "") {
                try {
                    onProgress("$point; chunk=${index + 1}/${segments.size}; " +
                        "elapsedMs=$elapsed; prefix=${expected.length}; attempted=${next.length}; " +
                        "draftLength=${text.length}; $detail")
                } catch (_: RuntimeException) { /* Diagnostic submission cannot change input outcome. */ }
            }
            unverified = true
            progress("P01", SystemClock.elapsedRealtime(), "ACTION_SET_TEXT; actionThread=main")
            val submitted = SystemClock.elapsedRealtime()
            val receipt = try {
                writeOnMain(target, arguments)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                progress("P02", SystemClock.elapsedRealtime(), "interrupted=true; beforeWrite=true")
                return result(InputStatus.CANCELLED)
            } catch (e: RuntimeException) {
                val returned = SystemClock.elapsedRealtime()
                progress("P02", returned,
                    "exception=${e.javaClass.simpleName}; handoffDurationMs=${returned - submitted}")
                return result(InputStatus.UNKNOWN, "SET_TEXT_EXCEPTION:${e.javaClass.simpleName}")
            }
            val returned = SystemClock.elapsedRealtime()
            val actionStart = receipt.start
            val actionReturn = receipt.end
            val accepted = receipt.accepted
            progress("P02", returned, "accepted=$accepted; actionThread=main; " +
                "actionDurationMs=${actionReturn - actionStart}; mainQueueMs=${actionStart - submitted}; " +
                "workerResumeMs=${returned - actionReturn}")
            if (!accepted) {
                val fact = InputWriteFailure(index + 1, segments.size, expected.length, next.length,
                    text.length, confirmed, actionStart, actionReturn)
                // The caller already owns the editor and the native service.
                // Deliver the physical failure synchronously, before releasing either.
                try { onSetTextFalse(fact) }
                catch (_: RuntimeException) { /* Caller retains the original failure result. */ }
                return result(InputStatus.UNKNOWN, "SET_TEXT_FALSE")
            }
            progress("P03", SystemClock.elapsedRealtime(),
                "plannedDwellMs=$delay; uptimeMs=${SystemClock.uptimeMillis()}")
            val dwellStart = SystemClock.elapsedRealtime()
            val dwellStartUptime = SystemClock.uptimeMillis()
            try {
                pause(delay)
            } catch (_: InterruptedException) {
                val dwellEnd = SystemClock.elapsedRealtime()
                val dwellEndUptime = SystemClock.uptimeMillis()
                Thread.currentThread().interrupt()
                progress("P04", dwellEnd, "interrupted=true; dwellDurationMs=${dwellEnd - dwellStart}; " +
                    "dwellStartUptimeMs=$dwellStartUptime; uptimeMs=$dwellEndUptime; " +
                    "dwellUptimeMs=${dwellEndUptime - dwellStartUptime}")
                return result(InputStatus.CANCELLED)
            } catch (e: RuntimeException) {
                val dwellEnd = SystemClock.elapsedRealtime()
                val dwellEndUptime = SystemClock.uptimeMillis()
                progress("P04", dwellEnd,
                    "exception=${e.javaClass.simpleName}; dwellDurationMs=${dwellEnd - dwellStart}; " +
                    "dwellStartUptimeMs=$dwellStartUptime; uptimeMs=$dwellEndUptime; " +
                    "dwellUptimeMs=${dwellEndUptime - dwellStartUptime}")
                return result(InputStatus.UNKNOWN, "DWELL_EXCEPTION:${e.javaClass.simpleName}")
            }
            val dwellEnd = SystemClock.elapsedRealtime()
            val dwellEndUptime = SystemClock.uptimeMillis()
            progress("P04", dwellEnd, "completed=true; dwellDurationMs=${dwellEnd - dwellStart}; " +
                "dwellStartUptimeMs=$dwellStartUptime; uptimeMs=$dwellEndUptime; " +
                "dwellUptimeMs=${dwellEndUptime - dwellStartUptime}")
            expected = next
        }
        if (segments.isNotEmpty()) verify(text)?.let { return it }
        return result(if (Thread.currentThread().isInterrupted) InputStatus.CANCELLED else InputStatus.COMPLETE)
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
