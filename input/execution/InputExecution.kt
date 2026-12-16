package com.freedom.input.execution

import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.input.api.InputResult
import com.freedom.input.api.InputFactNature
import com.freedom.input.api.InputStatus
import java.text.BreakIterator
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.regex.Pattern
import kotlin.random.Random

/** Single bounded input invocation. Only this tool writes and checks its own segments. */
internal class InputExecution(
    private val dwellMillis: () -> Long = { Random.nextLong(500L, 901L) },
    private val pause: (Long) -> Unit = { Thread.sleep(it) },
    private val chooseChunk: (List<Int>) -> Int = { it.random() }
) {
    private val busy = AtomicBoolean(false)

    private fun cancelled(isCancelled: () -> Boolean): Boolean =
        Thread.currentThread().isInterrupted || try {
            isCancelled()
        } catch (_: RuntimeException) {
            true
        }

    /** Refresh only the selected native editor. Check real identity and active window;
     * no page snapshot, node search, version, retry, or connection state. */
    @Suppress("DEPRECATION")
    private fun editorStatus(target: AccessibilityNodeInfo): InputStatus? {
        val pkg = target.packageName?.toString() ?: return InputStatus.TARGET_LOST
        val windowId = target.windowId
        val viewId = target.viewIdResourceName
        val className = target.className?.toString()
        if (!target.refresh()) return InputStatus.READ_UNAVAILABLE
        if (target.packageName?.toString() != pkg || target.windowId != windowId ||
            target.viewIdResourceName != viewId || target.className?.toString() != className ||
            !target.isVisibleToUser || !target.isEnabled || !target.isEditable || target.isPassword
        ) return InputStatus.TARGET_LOST
        val window = target.window ?: return InputStatus.READ_UNAVAILABLE
        try {
            if (!window.isActive || window.id != windowId) return InputStatus.TARGET_LOST
            // The existing password/nested-editor boundary is real data safety,
            // not a second conversation selector. Only inspect this editor's ancestors.
            val root = window.root ?: return InputStatus.READ_UNAVAILABLE
            try {
                if (root.packageName?.toString() != pkg || root.windowId != windowId)
                    return InputStatus.TARGET_LOST
                if (target == root) return null
                var parent = target.parent
                var depth = 0
                while (parent != null) {
                    val node = parent
                    try {
                        if (++depth > 32) return InputStatus.READ_UNAVAILABLE
                        if (node.packageName?.toString() != pkg || node.windowId != windowId ||
                            node.isPassword || node.isEditable
                        ) return InputStatus.TARGET_LOST
                        if (node == root) return null
                        parent = node.parent
                    } finally {
                        node.recycle()
                    }
                }
                return InputStatus.READ_UNAVAILABLE
            } finally {
                root.recycle()
            }
        } finally {
            window.recycle()
        }
    }

    private fun actualText(target: AccessibilityNodeInfo): String? =
        if (target.isShowingHintText) "" else target.text?.toString()?.takeIf { it.length <= 2000 }

    fun matches(target: AccessibilityNodeInfo, expected: String, isCancelled: () -> Boolean): Boolean {
        if (cancelled(isCancelled)) return false
        return try {
            editorStatus(target) == null && actualText(target) == expected && !cancelled(isCancelled)
        } catch (_: RuntimeException) {
            false
        }
    }

    fun enter(
        target: AccessibilityNodeInfo,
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
                explicitFault: Boolean = status == InputStatus.UNKNOWN && unverified
            ): InputResult {
                val nature = when {
                    explicitFault -> InputFactNature.FAULT
                    status == InputStatus.PARTIAL || status == InputStatus.CONTENT_CONFLICT && unverified -> InputFactNature.FAULT
                    else -> InputFactNature.NORMAL
                }
                return InputResult(status, confirmed, attempted, unverified, nature)
            }

            fun verify(value: String): InputResult? {
                if (cancelled(isCancelled)) return result(InputStatus.CANCELLED)
                val observed = try {
                    editorStatus(target)?.let { status ->
                        return result(if (unverified && status == InputStatus.READ_UNAVAILABLE)
                            InputStatus.UNKNOWN else status)
                    }
                    actualText(target)
                } catch (_: RuntimeException) {
                    null
                }
                if (cancelled(isCancelled)) return result(InputStatus.CANCELLED)
                if (observed == null) return result(if (unverified) InputStatus.UNKNOWN else InputStatus.READ_UNAVAILABLE)
                if (observed != value) return result(InputStatus.CONTENT_CONFLICT)
                confirmed = value.length
                unverified = false
                return null
            }

            onStarted?.let { runCatching { it() } }
            verify(expected)?.let { return it }
            for (segment in segments) {
                if (cancelled(isCancelled)) return result(InputStatus.CANCELLED)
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
                if (cancelled(isCancelled)) return result(InputStatus.CANCELLED)
                attempted++
                // User edits and conversation changes can occur after the last readback.
                // Compare the actual draft immediately before each native write.
                verify(expected)?.let { return it }
                if (cancelled(isCancelled)) return result(InputStatus.CANCELLED)
                val arguments = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, next)
                }
                unverified = true
                val accepted = try {
                    target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
                } catch (_: RuntimeException) {
                    return result(InputStatus.UNKNOWN)
                }
                if (!accepted) return result(InputStatus.UNKNOWN)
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
                // Report the existing readback; never perform an extra read for observation.
                onSegmentConfirmed?.let { runCatching { it(confirmed, attempted) } }
            }
            return result(if (cancelled(isCancelled)) InputStatus.CANCELLED else InputStatus.COMPLETE)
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
