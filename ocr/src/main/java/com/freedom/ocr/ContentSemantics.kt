package com.freedom.ocr

import java.text.Normalizer
import java.util.Collections
import java.util.regex.Pattern

/**
 * Shared interpretation of detached recognized/native characters.
 * Recognition scores are engine facts, not proof of textual correctness.
 * A graphic without positive identity stays GRAPHIC; this is not a sticker recognizer.
 *
 * TODO(real OCR evidence): verify actual emitted emoji/text-label characters,
 * empty results and misreads on image/sticker crops using future collected data.
 * The Unicode properties below describe returned characters only, not the
 * model's output repertoire, an image's identity or recognition accuracy.
 */
object ContentSemantics {
    enum class Kind { TEXT, TEXT_LABEL, EMOJI, GRAPHIC }

    class Token internal constructor(
        val kind: Kind,
        val value: String,
        val body: String?
    )

    // Legacy reserved markers from the existing parser/data/provider contract.
    // No active OCR producer was found; keep compatibility, do not synthesize them.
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

    // Unicode 15.1 UCD emoji-data.txt, Emoji_Presentation and Emoji properties.
    // Exact property ranges, merged only when contiguous; not whole Unicode blocks.
    // © 2023 Unicode, Inc. Terms: https://www.unicode.org/terms_of_use.html
    // https://www.unicode.org/Public/15.1.0/ucd/emoji/emoji-data.txt
    private val emojiPresentation = Pattern.compile(
        "[" +
            "\\x{231A}-\\x{231B}\\x{23E9}-\\x{23EC}\\x{23F0}\\x{23F3}\\x{25FD}-\\x{25FE}\\x{2614}-\\x{2615}" +
            "\\x{2648}-\\x{2653}\\x{267F}\\x{2693}\\x{26A1}\\x{26AA}-\\x{26AB}\\x{26BD}-\\x{26BE}" +
            "\\x{26C4}-\\x{26C5}\\x{26CE}\\x{26D4}\\x{26EA}\\x{26F2}-\\x{26F3}\\x{26F5}\\x{26FA}\\x{26FD}" +
            "\\x{2705}\\x{270A}-\\x{270B}\\x{2728}\\x{274C}\\x{274E}\\x{2753}-\\x{2755}\\x{2757}" +
            "\\x{2795}-\\x{2797}\\x{27B0}\\x{27BF}\\x{2B1B}-\\x{2B1C}\\x{2B50}\\x{2B55}\\x{1F004}\\x{1F0CF}" +
            "\\x{1F18E}\\x{1F191}-\\x{1F19A}\\x{1F1E6}-\\x{1F1FF}\\x{1F201}\\x{1F21A}\\x{1F22F}" +
            "\\x{1F232}-\\x{1F236}\\x{1F238}-\\x{1F23A}\\x{1F250}-\\x{1F251}\\x{1F300}-\\x{1F320}" +
            "\\x{1F32D}-\\x{1F335}\\x{1F337}-\\x{1F37C}\\x{1F37E}-\\x{1F393}\\x{1F3A0}-\\x{1F3CA}" +
            "\\x{1F3CF}-\\x{1F3D3}\\x{1F3E0}-\\x{1F3F0}\\x{1F3F4}\\x{1F3F8}-\\x{1F43E}\\x{1F440}" +
            "\\x{1F442}-\\x{1F4FC}\\x{1F4FF}-\\x{1F53D}\\x{1F54B}-\\x{1F54E}\\x{1F550}-\\x{1F567}\\x{1F57A}" +
            "\\x{1F595}-\\x{1F596}\\x{1F5A4}\\x{1F5FB}-\\x{1F64F}\\x{1F680}-\\x{1F6C5}\\x{1F6CC}" +
            "\\x{1F6D0}-\\x{1F6D2}\\x{1F6D5}-\\x{1F6D7}\\x{1F6DC}-\\x{1F6DF}\\x{1F6EB}-\\x{1F6EC}" +
            "\\x{1F6F4}-\\x{1F6FC}\\x{1F7E0}-\\x{1F7EB}\\x{1F7F0}\\x{1F90C}-\\x{1F93A}\\x{1F93C}-\\x{1F945}" +
            "\\x{1F947}-\\x{1F9FF}\\x{1FA70}-\\x{1FA7C}\\x{1FA80}-\\x{1FA88}\\x{1FA90}-\\x{1FABD}" +
            "\\x{1FABF}-\\x{1FAC5}\\x{1FACE}-\\x{1FADB}\\x{1FAE0}-\\x{1FAE8}\\x{1FAF0}-\\x{1FAF8}" +
            "]"
    )
    private val emojiCharacter = Pattern.compile(
        "[" +
            "\\x{23}\\x{2A}\\x{30}-\\x{39}\\x{A9}\\x{AE}\\x{203C}\\x{2049}\\x{2122}\\x{2139}\\x{2194}-\\x{2199}" +
            "\\x{21A9}-\\x{21AA}\\x{231A}-\\x{231B}\\x{2328}\\x{23CF}\\x{23E9}-\\x{23F3}\\x{23F8}-\\x{23FA}" +
            "\\x{24C2}\\x{25AA}-\\x{25AB}\\x{25B6}\\x{25C0}\\x{25FB}-\\x{25FE}\\x{2600}-\\x{2604}\\x{260E}" +
            "\\x{2611}\\x{2614}-\\x{2615}\\x{2618}\\x{261D}\\x{2620}\\x{2622}-\\x{2623}\\x{2626}\\x{262A}" +
            "\\x{262E}-\\x{262F}\\x{2638}-\\x{263A}\\x{2640}\\x{2642}\\x{2648}-\\x{2653}\\x{265F}-\\x{2660}" +
            "\\x{2663}\\x{2665}-\\x{2666}\\x{2668}\\x{267B}\\x{267E}-\\x{267F}\\x{2692}-\\x{2697}\\x{2699}" +
            "\\x{269B}-\\x{269C}\\x{26A0}-\\x{26A1}\\x{26A7}\\x{26AA}-\\x{26AB}\\x{26B0}-\\x{26B1}" +
            "\\x{26BD}-\\x{26BE}\\x{26C4}-\\x{26C5}\\x{26C8}\\x{26CE}-\\x{26CF}\\x{26D1}\\x{26D3}-\\x{26D4}" +
            "\\x{26E9}-\\x{26EA}\\x{26F0}-\\x{26F5}\\x{26F7}-\\x{26FA}\\x{26FD}\\x{2702}\\x{2705}" +
            "\\x{2708}-\\x{270D}\\x{270F}\\x{2712}\\x{2714}\\x{2716}\\x{271D}\\x{2721}\\x{2728}" +
            "\\x{2733}-\\x{2734}\\x{2744}\\x{2747}\\x{274C}\\x{274E}\\x{2753}-\\x{2755}\\x{2757}" +
            "\\x{2763}-\\x{2764}\\x{2795}-\\x{2797}\\x{27A1}\\x{27B0}\\x{27BF}\\x{2934}-\\x{2935}" +
            "\\x{2B05}-\\x{2B07}\\x{2B1B}-\\x{2B1C}\\x{2B50}\\x{2B55}\\x{3030}\\x{303D}\\x{3297}\\x{3299}" +
            "\\x{1F004}\\x{1F0CF}\\x{1F170}-\\x{1F171}\\x{1F17E}-\\x{1F17F}\\x{1F18E}\\x{1F191}-\\x{1F19A}" +
            "\\x{1F1E6}-\\x{1F1FF}\\x{1F201}-\\x{1F202}\\x{1F21A}\\x{1F22F}\\x{1F232}-\\x{1F23A}" +
            "\\x{1F250}-\\x{1F251}\\x{1F300}-\\x{1F321}\\x{1F324}-\\x{1F393}\\x{1F396}-\\x{1F397}" +
            "\\x{1F399}-\\x{1F39B}\\x{1F39E}-\\x{1F3F0}\\x{1F3F3}-\\x{1F3F5}\\x{1F3F7}-\\x{1F4FD}" +
            "\\x{1F4FF}-\\x{1F53D}\\x{1F549}-\\x{1F54E}\\x{1F550}-\\x{1F567}\\x{1F56F}-\\x{1F570}" +
            "\\x{1F573}-\\x{1F57A}\\x{1F587}\\x{1F58A}-\\x{1F58D}\\x{1F590}\\x{1F595}-\\x{1F596}" +
            "\\x{1F5A4}-\\x{1F5A5}\\x{1F5A8}\\x{1F5B1}-\\x{1F5B2}\\x{1F5BC}\\x{1F5C2}-\\x{1F5C4}" +
            "\\x{1F5D1}-\\x{1F5D3}\\x{1F5DC}-\\x{1F5DE}\\x{1F5E1}\\x{1F5E3}\\x{1F5E8}\\x{1F5EF}\\x{1F5F3}" +
            "\\x{1F5FA}-\\x{1F64F}\\x{1F680}-\\x{1F6C5}\\x{1F6CB}-\\x{1F6D2}\\x{1F6D5}-\\x{1F6D7}" +
            "\\x{1F6DC}-\\x{1F6E5}\\x{1F6E9}\\x{1F6EB}-\\x{1F6EC}\\x{1F6F0}\\x{1F6F3}-\\x{1F6FC}" +
            "\\x{1F7E0}-\\x{1F7EB}\\x{1F7F0}\\x{1F90C}-\\x{1F93A}\\x{1F93C}-\\x{1F945}\\x{1F947}-\\x{1F9FF}" +
            "\\x{1FA70}-\\x{1FA7C}\\x{1FA80}-\\x{1FA88}\\x{1FA90}-\\x{1FABD}\\x{1FABF}-\\x{1FAC5}" +
            "\\x{1FACE}-\\x{1FADB}\\x{1FAE0}-\\x{1FAE8}\\x{1FAF0}-\\x{1FAF8}" +
            "]"
    )

    private fun emojiPresented(cluster: String, cps: IntArray): Boolean =
        0xFE0E !in cps && (emojiPresentation.matcher(cluster).find() ||
            (0xFE0F in cps && emojiCharacter.matcher(cluster).find()))

    fun split(value: String): List<Token> {
        val matcher = graphemes.matcher(value)
        val tokens = ArrayList<Token>()
        while (matcher.find()) {
            val cluster = matcher.group()
            val cps = cluster.codePoints().toArray()
            val hasEmojiPresentation = emojiPresented(cluster, cps)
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
                keycap || hasEmojiPresentation -> Kind.EMOJI
                cps.any {
                    it == 0x20E3 || it == 0xFE0F ||
                        Character.getType(it) == Character.FORMAT.toInt()
                } -> Kind.GRAPHIC
                else -> Kind.TEXT
            }
            tokens += Token(kind, cluster, when (kind) {
                Kind.TEXT -> cluster.replace("\uFE0E", "")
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
