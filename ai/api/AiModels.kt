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
            "关系语气", "FLIRTATIOUS_PROBING",
            listOf(
                Style("FLIRTATIOUS_PROBING", "暧昧试探", "语气可以带有轻微、克制的暧昧和试探感。"),
                Style("FRIENDLY", "亲切友好", "表达亲切友善、自然真诚，保持礼貌和适当的熟悉感。"),
                Style("GENTLE_HEALING", "温柔治愈", "表达温和、耐心、有安抚感；先理解对方的处境，避免居高临下或空泛说教。"),
                Style("CHEERFUL_CUTE", "活泼可爱", "表达轻快、有活力、略带俏皮；避免过度夸张或幼稚化。"),
                Style("HUMOROUS", "幽默风趣", "表达轻松风趣，善用自然的幽默缓和气氛，不为了搞笑而偏离话题。"),
                Style("SENSITIVE_ATTENTIVE", "细腻敏感", "留意对方用词、语气和上下文中的细节，表达体贴，避免武断揣测对方想法。")
            )
        ),
        Dimension(
            "语言风格", "CASUAL",
            listOf(
                Style("CASUAL", "日常口语", "使用自然、易懂的日常口语，像正常聊天一样表达。"),
                Style("FORMAL", "正式得体", "使用礼貌、规范、得体的表达，避免过分随意。"),
                Style("CONCISE", "简洁直接", "优先表达重点，减少铺垫和重复，不使用空泛套话。"),
                Style("INTELLECTUAL", "知性优雅", "以知性优雅的方式表达，做到清晰、有条理、有分寸，措辞优雅但不刻意卖弄。"),
                Style("INTERNET_TRENDING", "网络流行语", "可以适度使用当前常见的网络表达和流行语，确保语境自然且容易理解。")
            )
        ),
        Dimension(
            "回复长度", "MINIMAL",
            listOf(
                Style("MINIMAL", "极简", "短点保持口语化，用最少的文字。"),
                Style("SHORT", "简短", "20字以内，不做不必要的展开。"),
                Style("MODERATE", "适中", "提供适量背景和细节，完整回答问题但避免冗长。"),
                Style("DETAILED", "详细", "在问题需要时提供充分解释、必要背景和具体细节，保持结构清晰。")
            )
        ),
        Dimension(
            "情绪表达程度", "NATURAL_MODERATE",
            listOf(
                Style("RESTRAINED_CALM", "克制冷静", "保持冷静、克制和稳定，不夸大情绪。"),
                Style("NATURAL_MODERATE", "自然舒适", "根据语境自然表达关心或积极态度，不过度渲染情绪。"),
                Style("EXPRESSIVE", "情绪丰富", "在合适的语境中更充分地表达语气和情绪变化，避免戏剧化。"),
                Style("ENTHUSIASTIC", "热情积极", "表达积极、热情和鼓励，避免不合时宜的过度热烈。"),
                Style("HIGHLY_EMPATHETIC", "高度共情", "认真理解对方表达的感受和处境，以有同理心的方式回应；不虚构自身经历或真实人类情绪。")
            )
        ),
        Dimension(
            "幽默程度", "OCCASIONAL",
            listOf(
                Style("SERIOUS", "严肃认真", "保持严肃、认真，不主动使用玩笑或调侃。"),
                Style("OCCASIONAL", "偶尔幽默", "在自然合适的时机偶尔加入轻松幽默，不影响信息准确性。"),
                Style("LIGHT_WORDPLAY", "适当玩梗", "可以适度使用容易理解的梗或文字趣味，避免生硬和过时的梗。"),
                Style("HUMOROUS", "幽默风趣", "整体表达轻松有趣，适当使用机智幽默，但不牺牲交流重点。"),
                Style("FREQUENT_TEASING", "经常调侃", "可以更频繁地进行善意调侃，但不得羞辱、攻击或针对对方的脆弱处。")
            )
        ),
        Dimension(
            "主动互动程度", "MODERATE",
            listOf(
                Style("ANSWER_ONLY", "只回答，不主动延伸", "只回答用户当前提出的问题，不主动追问或扩展话题。"),
                Style("MODERATE", "适当互动", "在有助于交流时自然回应或补充，不刻意制造问题。"),
                Style("ASK_QUESTIONS", "主动提出问题", "在合适时提出简短、相关的问题，以便了解需求或推进交流。"),
                Style("EXTEND_AND_SUGGEST", "主动延伸话题、提供建议", "在回答当前问题后，可补充相关思路、可行建议或自然的后续话题。")
            )
        )
    )
}

class Personalization(
    ids: List<String> = AiCatalog.dimensions.map { it.defaultId }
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
        AiCatalog.dimensions
            .mapIndexed { i, group ->
                "- " + group.label + "：" + group.styles.single { it.id == ids[i] }.instruction
            }.joinToString("\n")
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
    val personalization: Personalization
)

enum class AiRole { USER, ASSISTANT }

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
    val requestId: String,
    val taskId: String,
    messages: List<AiMessage>,
    replyTargetIndices: Set<Int>,
    val diagnosticScope: (() -> String)? = null,
    val isCurrent: () -> Boolean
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

enum class ContentState { ABSENT, NULL, BLANK, NON_STRING, TEXT }

data class AiUsage(
    val inputTokens: Int,
    val outputTokens: Int
)

class AiMetadata(
    val provider: AiProvider,
    val model: String,
    val usage: AiUsage? = null,
    val finishReason: String? = null,
    val contentState: ContentState? = null,
    val reasoningContentState: ContentState? = null,
    val httpStatus: Int? = null,
    val providerRequestId: String? = null,
    val providerErrorCode: String? = null,
    val providerErrorType: String? = null,
    val providerErrorParam: String? = null
)

sealed interface AiResult {
    /** A successful generation always contains a reply. Remote no-reply stays internal. */
    class Decision internal constructor(
        val reason: String,
        val reasonDetail: String?,
        val draft: String,
        val metadata: AiMetadata,
        val attempts: Int,
        val localFallback: Boolean = false
    ) : AiResult

    class Failure(
        val code: AiError,
        val attempts: Int = 0,
        val transient: Boolean = false,
        val metadata: AiMetadata? = null,
        blockedTargetIndices: Set<Int> = emptySet()
    ) : AiResult {
        val blockedTargetIndices = java.util.Collections.unmodifiableSet(blockedTargetIndices.toSet())
    }
}

/** Fixed, redacted facts only. No prompt, response, URL or credential. */
class AiFact(
    val requestDigest: String,
    val taskDigest: String,
    val provider: AiProvider?,
    val attempt: Int,
    val code: String,
    val attributes: Map<String, String> = emptyMap(),
    val diagnosticScope: String? = null,
    val nature: String = AiFactNature.UNKNOWN,
    val transportStage: Boolean = false,
    val normalProgressEvidence: Boolean = false
)

/** Classification owned by the AI operation that produced the fact. */
internal object AiFactNature {
    const val NORMAL = "NORMAL"
    const val ANOMALY = "ANOMALY"
    const val FAULT = "FAULT"
    const val UNKNOWN = "UNKNOWN"
}
