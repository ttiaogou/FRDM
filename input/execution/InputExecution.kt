package com.freedom.input.execution

import com.freedom.accessibility.api.EditorOperation
import com.freedom.accessibility.api.EditorOutcome
import com.freedom.input.api.InputResult
import com.freedom.input.api.InputStatus
import java.text.BreakIterator
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.regex.Pattern
import kotlin.random.Random

/** Single bounded input invocation. No sending, retries, business state, or new write authority. */
internal class InputExecution<T>(
    private val access: (T, EditorOperation) -> EditorOutcome,
    private val dwellMillis: () -> Long = { Random.nextLong(500L, 901L) },
    private val pause: (Long) -> Unit = { Thread.sleep(it) }
) {
    private val busy = AtomicBoolean(false)

    fun enter(target: T, expectedPrefix: String, text: String,
              isCancelled: () -> Boolean = { false }): InputResult {
        if (!busy.compareAndSet(false, true)) return InputResult(InputStatus.BUSY)
        try {
            val segments = InputSegments.remaining(text, expectedPrefix)
                ?: return InputResult(InputStatus.INVALID_REQUEST)
            var confirmed = 0
            var attempted = 0
            var unverified = false
            var expected = expectedPrefix
            fun result(status: InputStatus) = InputResult(status, confirmed, attempted, unverified)
            fun cancelled() = Thread.currentThread().isInterrupted || try { isCancelled() }
                catch (_: RuntimeException) { true }
            fun rejection(reason: EditorOutcome.Reason): InputStatus = when (reason) {
                EditorOutcome.Reason.CANCELLED -> InputStatus.CANCELLED
                EditorOutcome.Reason.TARGET_LOST -> InputStatus.TARGET_LOST
                EditorOutcome.Reason.CONTENT_CONFLICT -> InputStatus.CONTENT_CONFLICT
                EditorOutcome.Reason.BUSY -> if (unverified) InputStatus.UNKNOWN else InputStatus.BUSY
                EditorOutcome.Reason.UNAVAILABLE -> if (unverified) InputStatus.UNKNOWN else InputStatus.READ_UNAVAILABLE
                EditorOutcome.Reason.NOT_WRITTEN -> if (unverified) InputStatus.UNKNOWN
                    else if (confirmed > 0) InputStatus.PARTIAL else InputStatus.NOT_WRITTEN
            }
            fun verify(value: String): InputStatus? {
                if (cancelled()) return InputStatus.CANCELLED
                val observed = try { access(target, EditorOperation.Read) }
                    catch (_: RuntimeException) { return if (unverified) InputStatus.UNKNOWN else InputStatus.READ_UNAVAILABLE }
                if (cancelled()) return InputStatus.CANCELLED
                return when (observed) {
                    is EditorOutcome.Text -> if (observed.value == value) {
                        confirmed = value.length
                        unverified = false
                        null
                    } else InputStatus.CONTENT_CONFLICT
                    is EditorOutcome.Rejected -> rejection(observed.reason)
                    else -> InputStatus.UNKNOWN
                }
            }
            verify(expected)?.let { return result(it) }
            for ((index, segment) in segments.withIndex()) {
                if (cancelled()) return result(InputStatus.CANCELLED)
                if (index > 0) verify(expected)?.let { return result(it) }
                val next = expected + segment
                val delay = try { dwellMillis() } catch (_: RuntimeException) {
                    return result(if (confirmed > 0) InputStatus.PARTIAL else InputStatus.NOT_WRITTEN)
                }
                if (delay !in 500L..900L)
                    return result(if (confirmed > 0) InputStatus.PARTIAL else InputStatus.NOT_WRITTEN)
                if (cancelled()) return result(InputStatus.CANCELLED)
                attempted++
                unverified = true
                val write = try { access(target, EditorOperation.Replace(expected, next)) }
                    catch (_: RuntimeException) { return result(InputStatus.UNKNOWN) }
                when (write) {
                    EditorOutcome.Accepted -> Unit
                    EditorOutcome.Unknown -> return result(InputStatus.UNKNOWN)
                    is EditorOutcome.Rejected -> {
                        unverified = false
                        return result(rejection(write.reason))
                    }
                    is EditorOutcome.Text -> return result(InputStatus.UNKNOWN)
                }
                try { pause(delay) }
                catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return result(InputStatus.CANCELLED)
                } catch (_: RuntimeException) { return result(InputStatus.UNKNOWN) }
                verify(next)?.let { return result(it) }
                expected = next
            }
            return result(if (cancelled()) InputStatus.CANCELLED else InputStatus.COMPLETE)
        } finally { busy.set(false) }
    }
}

/** Unicode extended graphemes and feasible 2–3 packing, independent of UI. */
internal object InputSegments {
    private val grapheme = Pattern.compile("\\X")
    private const val MAX_UTF16 = 2_000

    fun remaining(text: String, prefix: String): List<String>? {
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
            val take = when (left) {
                1, 2, 3 -> left
                4 -> 2
                else -> (2..3).filter { left - it != 1 }.maxWithOrNull(
                    compareBy<Int> { size ->
                        val end = boundaries[index + size]
                        val cp = text.codePointBefore(end)
                        when {
                            Character.getType(cp) in punctuation || Character.isWhitespace(cp) -> 2
                            words.isBoundary(end) -> 1
                            else -> 0
                        }
                    }.thenBy { it }
                ) ?: return null
            }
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

    private val punctuation = setOf(Character.CONNECTOR_PUNCTUATION.toInt(),
        Character.DASH_PUNCTUATION.toInt(), Character.START_PUNCTUATION.toInt(),
        Character.END_PUNCTUATION.toInt(), Character.INITIAL_QUOTE_PUNCTUATION.toInt(),
        Character.FINAL_QUOTE_PUNCTUATION.toInt(), Character.OTHER_PUNCTUATION.toInt())
}
