package com.freedom.ocr

import java.text.Normalizer
import java.util.Collections
import java.util.regex.Pattern

/**
 * Shared interpretation of detached recognized/native characters.
 * Recognition scores are engine facts, not proof of textual correctness.
 * A graphic without positive identity stays GRAPHIC; this is not a sticker recognizer.
 */
object ContentSemantics {
    enum class Kind { TEXT, TEXT_LABEL, EMOJI, GRAPHIC }

    class Token internal constructor(
        val kind: Kind,
        val value: String,
        val body: String?
    )

    private val uncertaintyMarkers = listOf("[表情/图形未识别]", "[标点/符号待确认]", "[图形/符号内容待确认]")
    private val graphemes = Pattern.compile(uncertaintyMarkers.joinToString("|") { Pattern.quote(it) } + "|\\X")

    /** Standard text-bearing enclosed symbols only, never a label guessed from pixel color. */
    fun textLabel(cluster: String): String? {
        val cps = cluster.codePoints().toArray()
        if (cps.size !in 1..2 || cps.size == 2 && cps[1] !in 0xFE0E..0xFE0F) return null
        val cp = cps[0]
        return when (cp) {
            0x1F170 -> "A";
            0x1F171 -> "B";
            0x1F17E -> "O";
            0x1F17F -> "P";
            0x1F18E -> "AB"
            0x1F21A -> "无"
            in 0x1F191..0x1F19A -> listOf("CL", "COOL", "FREE", "ID", "NEW", "NG", "OK", "SOS", "UP", "VS")[cp - 0x1F191]
            in 0x1F100..0x1F2FF -> {
                val raw = String(Character.toChars(cp))
                Normalizer.normalize(raw, Normalizer.Form.NFKC).takeIf {
                    it != raw &&
                        it.isNotEmpty() &&
                        it.codePoints().allMatch { n -> Character.isLetterOrDigit(n) }
                }
            }
            else -> null
        }
    }

    private fun pictograph(cp: Int) =
        cp in 0x1F000..0x1FAFF ||
            cp in 0x2600..0x27BF ||
            cp in 0x2300..0x23FF ||
            cp in setOf(
                0x00A9, 0x00AE, 0x203C, 0x2049, 0x2122, 0x2139,
                0x2934, 0x2935, 0x2B05, 0x2B06, 0x2B07, 0x2B1B, 0x2B1C, 0x2B50, 0x2B55
            )

    fun split(value: String): List<Token> {
        val matcher = graphemes.matcher(value)
        val tokens = ArrayList<Token>()
        while (matcher.find()) {
            val cluster = matcher.group()
            val cps = cluster.codePoints().toArray()
            val hasPictograph = cps.any(::pictograph)
            val keycap = cps.lastOrNull() == 0x20E3 &&
                cps.firstOrNull()?.let {
                    it in 0x30..0x39 || it == 0x23 || it == 0x2A
                } == true
            val uncertain = cluster in uncertaintyMarkers ||
                cps.any {
                    it == 0xFFFD ||
                        it == 0xFFFC ||
                        it in 0xD800..0xDFFF ||
                        Character.getType(it) == Character.PRIVATE_USE.toInt() ||
                        (Character.isISOControl(it) && it != 9 && it != 10)
                }
            val label = if (uncertain) null else textLabel(cluster)
            val kind = when {
                uncertain -> Kind.GRAPHIC
                label != null -> Kind.TEXT_LABEL
                keycap || hasPictograph -> Kind.EMOJI
                cps.any {
                    it == 0x20E3 || it in 0xFE0E..0xFE0F ||
                        Character.getType(it) == Character.FORMAT.toInt()
                } -> Kind.GRAPHIC
                else -> Kind.TEXT
            }
            tokens += Token(kind, cluster, when (kind) {
                Kind.TEXT -> cluster
                Kind.TEXT_LABEL -> checkNotNull(label)
                else -> null
            })
        }
        return Collections.unmodifiableList(tokens.takeIf { it.joinToString("") { t -> t.value } == value }.orEmpty())
    }

    /** Keep the original order of ordinary text and encoded text labels. */
    fun text(value: String): String =
        split(value).joinToString("") { it.body.orEmpty() }
}
