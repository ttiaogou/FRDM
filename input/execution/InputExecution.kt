package com.freedom.input.execution

import com.freedom.accessibility.api.EditorOperation
import com.freedom.accessibility.api.EditorOutcome
import com.freedom.input.api.InputResult
import com.freedom.input.api.InputFactNature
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
    private val pause: (Long) -> Unit = { Thread.sleep(it) },
    private val chooseChunk: (List<Int>) -> Int = { it.random() }
) {
    private val busy = AtomicBoolean(false)

    fun enter(
        target: T,
        expectedPrefix: String,
        text: String,
        seed: Long? = null,
        onStarted: (() -> Unit)? = null,
        onSegmentConfirmed: ((Int, Int) -> Unit)? = null,
        isCancelled: () -> Boolean = { false }
    ): InputResult {
        if (!busy.compareAndSet(false, true)) return InputResult(InputStatus.BUSY, nature = InputFactNature.NORMAL)
        try {
            val segments = (
                if (seed == null) InputSegments.remaining(text, expectedPrefix, chooseChunk)
                else InputSegments.seededRemaining(text, expectedPrefix, seed)
            )
                ?: return InputResult(InputStatus.INVALID_REQUEST, nature = InputFactNature.NORMAL)
            var confirmed = 0
            var attempted = 0
            var unverified = false
            var expected = expectedPrefix

            fun result(
                status: InputStatus,
                explicitFault: Boolean = status == InputStatus.UNKNOWN && unverified,
                rejected: EditorOutcome.Rejected? = null
            ): InputResult {
                val nature = when {
                    explicitFault -> InputFactNature.FAULT
                    status == InputStatus.PARTIAL || status == InputStatus.CONTENT_CONFLICT -> InputFactNature.ANOMALY
                    else -> InputFactNature.NORMAL
                }
                return InputResult(status, confirmed, attempted, unverified, nature,
                    rejected?.readReason, rejected?.queryStage)
            }

            fun cancelled() =
                Thread.currentThread().isInterrupted ||
                    try {
                        isCancelled()
                    } catch (_: RuntimeException) {
                        true
                    }

            fun rejection(reason: EditorOutcome.Reason): InputStatus =
                when (reason) {
                    EditorOutcome.Reason.CANCELLED -> InputStatus.CANCELLED
                    EditorOutcome.Reason.TARGET_LOST -> InputStatus.TARGET_LOST
                    EditorOutcome.Reason.CONTENT_CONFLICT -> InputStatus.CONTENT_CONFLICT
                    EditorOutcome.Reason.BUSY -> if (unverified) InputStatus.UNKNOWN else InputStatus.BUSY
                    EditorOutcome.Reason.UNAVAILABLE -> if (unverified) InputStatus.UNKNOWN else InputStatus.READ_UNAVAILABLE
                    EditorOutcome.Reason.NOT_WRITTEN -> if (unverified) InputStatus.UNKNOWN
                    else if (confirmed > 0) InputStatus.PARTIAL else InputStatus.NOT_WRITTEN
                }

            fun verify(value: String): InputResult? {
                if (cancelled()) return result(InputStatus.CANCELLED)
                val observed = try {
                    access(target, EditorOperation.Read)
                } catch (
                    _: RuntimeException
                ) {
                    return result(if (unverified) InputStatus.UNKNOWN else InputStatus.READ_UNAVAILABLE)
                }
                if (cancelled()) return result(InputStatus.CANCELLED)
                return when (observed) {
                    is EditorOutcome.Text -> if (observed.value == value) {
                        confirmed = value.length
                        unverified = false
                        null
                    } else result(InputStatus.CONTENT_CONFLICT)
                    is EditorOutcome.Rejected -> result(rejection(observed.reason), rejected = observed)
                    else -> result(InputStatus.UNKNOWN)
                }
            }
            onStarted?.let { runCatching { it() } }
            verify(expected)?.let { return it }
            for (segment in segments) {
                if (cancelled()) return result(InputStatus.CANCELLED)
                val next = expected + segment
                val delay = try {
                    dwellMillis()
                } catch (_: RuntimeException) {
                    return result(if (confirmed > 0) InputStatus.PARTIAL else InputStatus.NOT_WRITTEN,
                        explicitFault = true)
                }
                if (delay !in 500L..900L)
                    return result(if (confirmed > 0) InputStatus.PARTIAL else InputStatus.NOT_WRITTEN,
                        explicitFault = true)
                if (cancelled()) return result(InputStatus.CANCELLED)
                attempted++
                unverified = true
                val write = try {
                    access(target, EditorOperation.Replace(expected, next))
                } catch (
                    _: RuntimeException
                ) {
                    return result(InputStatus.UNKNOWN)
                }
                when (write) {
                    EditorOutcome.Accepted -> Unit
                    EditorOutcome.Unknown -> return result(InputStatus.UNKNOWN)
                    is EditorOutcome.Rejected -> {
                        unverified = false
                        return result(rejection(write.reason), rejected = write)
                    }
                    is EditorOutcome.Text -> return result(InputStatus.UNKNOWN)
                }
                try {
                    pause(delay)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return result(InputStatus.CANCELLED)
                } catch (_: RuntimeException) {
                    return result(InputStatus.UNKNOWN)
                }
                verify(next)?.let { return it }
                expected = next
                // Publish the result of the existing readback, never perform an extra read.
                onSegmentConfirmed?.let { runCatching { it(confirmed, attempted) } }
            }
            return result(if (cancelled()) InputStatus.CANCELLED else InputStatus.COMPLETE)
        } finally {
            busy.set(false)
        }
    }
}

/** Unicode extended graphemes, 1–3 per checked write; no whole multi-grapheme fill. */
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

    /** The same saved random seed reconstructs the original plan, not a new suffix plan. */
    fun seededRemaining(
        text: String,
        prefix: String,
        seed: Long
    ): List<String>? {
        if (!text.startsWith(prefix)) return null
        val random = Random(seed)
        val plan = remaining(text, "") { choices -> choices[random.nextInt(choices.size)] } ?: return null
        val boundary = plan.runningFold(0) { length, chunk -> length + chunk.length }.indexOf(prefix.length)
        return if (boundary < 0) null else plan.drop(boundary)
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
