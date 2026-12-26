package com.freedom.ai.api

import java.net.URI

enum class AiProvider(
    val label: String,
    val defaultAddress: String,
    val defaultModel: String
) {
    OPENAI("OpenAI", "https://api.openai.com/v1", "gpt-6.1-sol"),
    DEEPSEEK("DeepSeek", "https://api.deepseek.com", "deepseek-flash"),
    CUSTOM("自定义兼容接口（高级）", "", "")
}

data class ModelPreset(
    val id: String,
    val label: String
)

object AiCatalog {
    fun models(provider: AiProvider): List<ModelPreset> =
        when (provider) {
            AiProvider.OPENAI -> listOf(
                ModelPreset("gpt-6.1-sol", "GPT-6.1 Sol · 综合推荐"),
                ModelPreset("gpt-6.1-terra", "GPT-6.1 Terra · 快速助手"),
                ModelPreset("gpt-6-luna", "GPT-6 Luna · 轻量快速"),
                ModelPreset("gpt-6-astra", "GPT-6 Astra · 高能力")
            )
            AiProvider.DEEPSEEK -> listOf(
                ModelPreset("deepseek-flash", "DeepSeek Flash · 日常推荐"),
                ModelPreset("deepseek-v4-pro", "DeepSeek V4 Pro · 高能力")
            )
            AiProvider.CUSTOM -> emptyList()
        }

    data class Style(
        val id: String,
        val label: String,
        val instruction: String
    )

    data class Dimension(
        val label: String,
        val defaultId: String,
        val styles: List<Style>
    )

    val dimensions: List<Dimension> get() = listOf(
        Dimension(
            "相处风格", "FLIRTATIOUS_PROBING",
            listOf(
                Style("NATURAL_RELATING", "自然相处", "与人聊天比较自然随意。"),
                Style("SLOW_WARMING", "慢热含蓄", "刚认识时话比较少，熟悉之后会逐渐放开。"),
                Style("FRIENDLY", "亲切友好", "与人聊天时比较亲切友善。"),
                Style("GENTLE_HEALING", "温柔体贴", "与人交流时比较细心，表达温柔体贴。"),
                Style("FLIRTATIOUS_PROBING", "暧昧试探", "聊天时比较含蓄，偶尔会带一点试探性的暧昧。"),
                Style("DIRECT_WARMTH", "坦率热情", "与人交流时比较热情，表达亲近感的方式比较直接。")
            )
        ),
        Dimension(
            "语言风格", "CASUAL",
            listOf(
                Style("CASUAL", "日常口语", "平时说话比较口语化，用词自然。"),
                Style("FORMAL", "正式得体", "说话比较讲究措辞，礼貌得体。"),
                Style("CONCISE", "直接坦率", "喜欢直接表达自己的意思，不太拐弯抹角。"),
                Style("INTELLECTUAL", "知性优雅", "表达比较有条理，措辞文雅。"),
                Style("INTERNET_TRENDING", "网络流行语", "聊天时喜欢用一些自然的网络流行表达。")
            )
        ),
        Dimension(
            "回复长度", "MINIMAL",
            listOf(
                Style("MINIMAL", "极简", "平时回复很短，单条消息通常在10字以内。"),
                Style("SHORT", "简短", "平时回复比较简短，单条消息通常在20字以内。"),
                Style("MODERATE", "适中", "通常会用一两句话把自己的意思说清楚。"),
                Style("DETAILED", "详细", "平时喜欢多说几句，比较愿意展开表达自己的想法。")
            )
        ),
        Dimension(
            "性格气质", "NATURAL_MODERATE",
            listOf(
                Style("INTROVERTED_QUIET", "内向安静", "性格偏内向，平时比较安静。"),
                Style("RESTRAINED_CALM", "冷静沉稳", "性格沉稳，情绪不太外露。"),
                Style("NATURAL_MODERATE", "自然随和", "性格随和，情绪表达比较自然。"),
                Style("SENSITIVE_EMOTIONAL", "细腻感性", "感情比较细腻，容易被一些细节触动。"),
                Style("CHEERFUL_OUTGOING", "活泼开朗", "性格开朗，情绪比较容易流露出来。")
            )
        ),
        Dimension(
            "幽默倾向", "OCCASIONAL",
            listOf(
                Style("SERIOUS", "严肃认真", "平时聊天比较认真，很少开玩笑。"),
                Style("OCCASIONAL", "偶尔幽默", "有合适的机会时，偶尔会开个玩笑。"),
                Style("LIGHT_WORDPLAY", "适当玩梗", "聊天时比较喜欢接梗和玩梗。"),
                Style("HUMOROUS", "幽默风趣", "比较有幽默感，常能发现话题中有趣的地方。"),
                Style("FREQUENT_TEASING", "喜欢调侃", "与熟悉的人聊天时，比较喜欢善意地调侃。")
            )
        ),
        Dimension(
            "互动倾向", "MODERATE",
            listOf(
                Style("ANSWER_ONLY", "被动接话", "比较习惯接话，不太会主动延伸话题。"),
                Style("MODERATE", "自然互动", "聊天有来有往，偶尔也会主动聊一些内容。"),
                Style("ASK_QUESTIONS", "主动交流", "聊天时比较主动，喜欢分享自己的想法，也愿意了解对方。"),
                Style("EXTEND_AND_SUGGEST", "善于带动", "比较善于寻找话题，让聊天自然地延续下去。")
            )
        )
    )
}

enum class PersonalizationMode { PRESET, CUSTOM }

class Personalization(
    ids: List<String> = AiCatalog.dimensions.map { it.defaultId },
    val mode: PersonalizationMode = PersonalizationMode.PRESET,
    val customDescription: String = ""
) {
    val ids = java.util.Collections.unmodifiableList(ids.toList())

    init {
        val dimensions = AiCatalog.dimensions
        require(
            this.ids.size == dimensions.size &&
                dimensions.indices.all { i ->
                    dimensions[i].styles.any { it.id == this.ids[i] }
                }
        ) { "INVALID_STYLE" }
    }

    internal fun instructions(): String =
        if (mode == PersonalizationMode.CUSTOM) {
            if (customDescription.isBlank()) "" else customDescription
        } else {
            val descriptions = AiCatalog.dimensions.mapIndexed { i, group ->
                group.styles.single { it.id == ids[i] }.instruction
            }
            listOf(
                descriptions[3] + descriptions[0],
                descriptions[1] + descriptions[2],
                descriptions[4] + descriptions[5],
                "这些是平时的交流习惯，具体表达可以随实际聊天语境自然变化。"
            ).joinToString("\n\n")
        }
}

class ModelSettings(
    val provider: AiProvider = AiProvider.DEEPSEEK,
    val address: String = provider.defaultAddress,
    val model: String = provider.defaultModel,
    val timeoutMillis: Int = 30_000
) {
    init {
        require(
            address.length <= 2048 &&
                model.length <= 256 &&
                !model.any { Character.isISOControl(it) } &&
                timeoutMillis in 1000..180000
        ) { "INVALID_MODEL_CONFIG" }
        if (address.isNotBlank()) {
            val uri = runCatching { URI(address.trim()) }.getOrNull()
            require(
                uri != null &&
                    uri.isAbsolute &&
                    uri.scheme.equals("https", true) &&
                    !uri.host.isNullOrBlank() &&
                    uri.rawUserInfo == null &&
                    uri.rawQuery == null &&
                    uri.rawFragment == null &&
                    uri.port in -1..65535 &&
                    uri.port != 0
            ) { "HTTPS_ENDPOINT_REQUIRED" }
        }
    }

    internal fun normalized() =
        ModelSettings(
            provider, address.trim().trimEnd('/'), model.trim(),
            timeoutMillis
        )

    internal fun endpoint() = if (address.endsWith("/chat/completions")) address else address + "/chat/completions"

    internal fun sameEndpoint(other: ModelSettings) = provider == other.provider && address == other.address

    internal fun same(other: ModelSettings) =
        sameEndpoint(other) &&
            model == other.model &&
            timeoutMillis == other.timeoutMillis
}

sealed interface KeyChange {
    object Keep : KeyChange

    object Clear : KeyChange

    class Replace(
        val value: String
    ) : KeyChange
}

class AiSettings(
    val model: ModelSettings,
    val keyLength: Int,
    val personalization: Personalization,
    val fallbackReply: String = "",
    val filterKeywords: String = ""
)

enum class AiRole { USER, ASSISTANT, TIME }

class AiMessage(
    val role: AiRole,
    val text: String,
    /** Local-only evidence for adjacent credential checks, not provider context. */
    val precedingText: String? = null
)

/** Caller supplies parser-admitted, ordered, text-only projections; no raw OCR rows or session ownership.
 * Reply targets are explicit indices into that ordered context, not inferred from its last role.
 * AI validates format and privacy, not message recognition or projection coverage. */
class AiRequest(
    messages: List<AiMessage>,
    replyTargetIndices: Set<Int>
) {
    val messages = java.util.Collections.unmodifiableList(messages.toList())
    val replyTargetIndices = java.util.Collections.unmodifiableSet(replyTargetIndices.toSet())
}

enum class AiError {
    INVALID_CONTEXT,
    CANCELLED,
    CONFIG_STORAGE_FAILED,
    NOT_CONFIGURED,
    SAFETY_BLOCKED,
    HTTP_401,
    HTTP_403,
    HTTP_404,
    HTTP_408,
    HTTP_413,
    HTTP_429,
    HTTP_5XX,
    HTTP_OTHER,
    TIMEOUT,
    TRANSPORT,
    RESPONSE_TOO_LARGE,
    EMPTY_OUTPUT,
    INVALID_PROTOCOL
}

sealed interface AiResult {
    /** A successful generation always contains a reply. Remote no-reply stays internal. */
    class Decision internal constructor(
        val draft: String,
        val attempts: Int,
        val localFallback: Boolean = false
    ) : AiResult

    class NoReply(val attempts: Int) : AiResult

    class Failure(
        val code: AiError,
        val attempts: Int = 0,
        blockedTargetIndices: Set<Int> = emptySet()
    ) : AiResult {
        val blockedTargetIndices = java.util.Collections.unmodifiableSet(blockedTargetIndices.toSet())
    }
}
