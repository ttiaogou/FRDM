package com.freedom.features.aireply.ai

import java.text.BreakIterator
import java.util.Locale
import java.util.regex.Pattern

/** 按扩展字素簇随机切分；标点/词界优先，绝不在字素簇内部切割。 */
internal object DraftSegments {
    private val grapheme = Pattern.compile("\\X")
    private const val TARGET_MIN = 1
    private const val TARGET_MAX = 3

    /** Choose once per message; the caller retains these exact chunks during recovery. */
    fun split(text: String, chooseRandomInt: (Int, Int) -> Int): List<String> {
        val matcher = grapheme.matcher(text)
        val ends = mutableListOf<Int>()
        while (matcher.find()) ends.add(matcher.end())
        if (ends.size <= 1) return listOf(text)

        val words = BreakIterator.getWordInstance(Locale.ROOT).apply { setText(text) }
        val result = mutableListOf<String>()
        var start = 0
        while (start < ends.size) {
            val remaining = ends.size - start
            // A single grapheme is the only nonempty message that cannot be split.
            // Do not turn a short multi-grapheme message into a whole-draft write.
            val maximum = minOf(TARGET_MAX, if (start == 0) remaining - 1 else remaining)
            val candidates = (TARGET_MIN..maximum).toList()
            fun lastUnit(count: Int): String {
                val boundary = ends[start + count - 1]
                val previousBoundary = if (start + count == 1) 0 else ends[start + count - 2]
                return text.substring(previousBoundary, boundary)
            }
            // Prefer keeping punctuation attached to the preceding phrase, rather
            // than cutting at the word boundary immediately before it.
            val punctuation = candidates.filter { isPunctuation(lastUnit(it)) }
            val wordBoundaries = candidates.filter { count ->
                val boundary = ends[start + count - 1]
                val codePoint = lastUnit(count).codePointAt(0)
                Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint) ||
                    (boundary < text.length && words.isBoundary(boundary))
            }
            val eligible = punctuation.ifEmpty { wordBoundaries.ifEmpty { candidates } }
            val count = if (eligible.size == 1) eligible.single()
                else eligible[chooseRandomInt(0, eligible.lastIndex)]
            val from = if (start == 0) 0 else ends[start - 1]
            result.add(text.substring(from, ends[start + count - 1]))
            start += count
        }
        return result
    }

    private fun isPunctuation(unit: String): Boolean {
        val codePoint = unit.codePointAt(0)
        return Character.getType(codePoint) in setOf(
                Character.CONNECTOR_PUNCTUATION.toInt(), Character.DASH_PUNCTUATION.toInt(),
                Character.START_PUNCTUATION.toInt(), Character.END_PUNCTUATION.toInt(),
                Character.INITIAL_QUOTE_PUNCTUATION.toInt(), Character.FINAL_QUOTE_PUNCTUATION.toInt(),
                Character.OTHER_PUNCTUATION.toInt()
            )
    }
}
