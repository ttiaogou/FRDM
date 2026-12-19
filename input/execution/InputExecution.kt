package com.freedom.input.execution

import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.input.api.InputResult
import com.freedom.input.api.InputStatus
import java.text.BreakIterator
import java.util.Locale
import java.util.regex.Pattern
import kotlin.random.Random

/** Single bounded input invocation. Only this tool writes and checks its own segments. */
internal class InputExecution(
    private val pause: (Long) -> Unit = { Thread.sleep(it) },
    private val chooseChunk: (List<Int>) -> Int = { it.random() }
) {

    /** Read the selected native editor; retain physical availability and protected-field checks. */
    @Suppress("DEPRECATION")
    private fun editorStatus(target: AccessibilityNodeInfo, checkAncestry: Boolean): Pair<InputStatus, String>? {
        if (!target.refresh()) return InputStatus.READ_UNAVAILABLE to "REFRESH_FALSE"
        if (!target.isEnabled || !target.isEditable || target.isPassword)
            return InputStatus.TARGET_LOST to "EDITOR_UNAVAILABLE"
        val window = target.window ?: return InputStatus.READ_UNAVAILABLE to "WINDOW_NULL"
        try {
            if (!window.isActive) return InputStatus.TARGET_LOST to "WINDOW_INACTIVE"
        } finally {
            window.recycle()
        }
        if (checkAncestry) {
            // Preserve protected ancestor checks without re-proving page identity.
            var parent = target.parent
            while (parent != null) {
                val node = parent
                try {
                    if (node.isPassword || node.isEditable) return InputStatus.TARGET_LOST to "PROTECTED_ANCESTOR"
                    parent = node.parent
                } finally {
                    node.recycle()
                }
            }
        }
        return null
    }

    private fun actualText(target: AccessibilityNodeInfo): String? =
        if (target.isShowingHintText) "" else target.text?.toString()

    fun enter(
        target: AccessibilityNodeInfo,
        text: String,
        matchesTarget: () -> Boolean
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
            if (!initial && !matchesTarget()) return result(
                if (Thread.currentThread().isInterrupted) InputStatus.CANCELLED else InputStatus.TARGET_LOST,
                "CONVERSATION_CHANGED"
            )
            if (Thread.currentThread().isInterrupted) return result(InputStatus.CANCELLED)
            return null
        }

        verify(expected, initial = true)?.let { return it }
        val segments = InputSegments.remaining(text, expected, chooseChunk)
            ?: return InputResult(InputStatus.INVALID_REQUEST)
        for (segment in segments) {
            if (Thread.currentThread().isInterrupted) return result(InputStatus.CANCELLED)
            val next = expected + segment
            val delay = Random.nextLong(500L, 901L)
            verify(expected)?.let { return it }
            if (Thread.currentThread().isInterrupted) return result(InputStatus.CANCELLED)
            val arguments = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, next)
            }
            unverified = true
            val accepted = try {
                target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
            } catch (e: RuntimeException) {
                return result(InputStatus.UNKNOWN, "SET_TEXT_EXCEPTION:${e.javaClass.simpleName}")
            }
            if (!accepted) return result(InputStatus.UNKNOWN, "SET_TEXT_FALSE")
            try {
                pause(delay)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return result(InputStatus.CANCELLED)
            } catch (e: RuntimeException) {
                return result(InputStatus.UNKNOWN, "DWELL_EXCEPTION:${e.javaClass.simpleName}")
            }
            verify(next)?.let { return it }
            expected = next
            // Reuse the existing readback; never perform an extra platform read.
        }
        return result(if (Thread.currentThread().isInterrupted) InputStatus.CANCELLED else InputStatus.COMPLETE)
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
