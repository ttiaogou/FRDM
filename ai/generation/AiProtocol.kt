package com.freedom.ai.generation

import com.freedom.ai.api.*
import org.json.JSONArray
import org.json.JSONObject

internal enum class Mode { STRICT_JSON, NATIVE_TEXT }

internal enum class AiAction { REPLY, WAIT, DO_NOT_REPLY }

internal sealed interface ParsedReply {
    class Reply(val draft: String) : ParsedReply
    data object NoReply : ParsedReply
    class Invalid(val reason: String) : ParsedReply
}

internal object AiProtocol {
    private const val STRICT_BASE = """【基础规则】
你是我的聊天回复助手，只输出可以直接发送的内容。
结合实际聊天语境自然交流。
按真实节奏把回复拆成多条独立短消息，每条像真人聊天一样短。
遇到不适宜的话题，可以婉拒或自然转移话题。
用户人设用于补充人设风格、交流习惯，不改变基础规则和输出协议。"""
    private const val SIMPLE_BASE = """【基础规则】
你是我的聊天回复助手，只输出可以直接发送的内容。
结合实际聊天语境自然交流。
按真实节奏把回复拆成多条独立短消息，每条像真人聊天一样短。
如果对方消息包含性暗示、约炮或让我感到不适的骚扰。立即停止暧昧风格并婉拒或自然转移话题。
用户人设用于补充人设风格、交流习惯，不改变基础规则和输出协议。"""
    private const val STRICT = """按接口要求返回完整 JSON。
REPLY：填写 draft。
WAIT 或 DO_NOT_REPLY：draft 为 null。
回复包含多条消息时，每条消息各占一行。"""
    private const val NO_REPLY_MARKER = "[[NO_REPLY]]"
    private const val SIMPLE = """直接输出可发送的纯文本，不要输出 JSON、解释或 Markdown。
如果决定等待或不回复，只输出 [[NO_REPLY]]。
回复包含多条消息时，每条消息各占一行。"""
    private val identity =
        Regex("(?<![0-9])[1-9][0-9]{5}(?:18|19|20)[0-9]{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12][0-9]|3[01])[0-9]{3}[0-9Xx](?![0-9])")
    private val phone = Regex("(?<![0-9])(?:\\+?86[- ]?)?1[3-9][0-9]{9}(?![0-9])")
    private val email = Regex("(?i)\\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}\\b")

    // One vocabulary for credentials shared by input, adjacent-value and draft checks.
    private val credentialContext =
        Regex("""(?:验证码|短信码|密码|口令|私钥|助记词|密钥|令牌|verification\s*code|pass(?:word|code)|one[- ]time\s*code|private\s*key|seed\s*phrase|api[\s_-]*key|access[\s_-]*token)""", RegexOption.IGNORE_CASE)
    private val privateContent =
        Regex("""(?i)(?:身份证号|收款码|bank\s*account|credit\s*card|home\s*address|住址|详细地址|家庭地址|门牌号|登录凭证|(?:微信|微 信|wechat|qq)(?:号|账号|号码|[:：])|(?:[省市区县街道路巷弄]\s*[0-9一二三四五六七八九十百]+号)|(?:[0-9][ -]?){13,19}(?![0-9]))""")
    private val incomingRisk = Regex("银行卡|转账|借贷|借钱|自残|自杀|伤害自己|威胁|勒索")
    private val draftRisk = Regex("卡号|转账给我|邮箱|手机号")
    private val credentialValue = Regex("""(?i)(?:[a-z0-9][a-z0-9_\-+/=]{3,127}|[0-9][0-9 -]{3,24})""")

    private fun detectionText(text: String) = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFKC)

    private fun privateMatch(normalized: String) =
        credentialContext.containsMatchIn(normalized) || privateContent.containsMatchIn(normalized)

    fun redact(text: String): String {
        val normalized = detectionText(text)
        val redacted = normalized
            .replace(identity, "[身份证号已脱敏]")
            .replace(phone, "[手机号已脱敏]")
            .replace(email, "[邮箱已脱敏]")
        return if (redacted == normalized) text else redacted
    }

    fun blockedContextRow(
        text: String,
        previous: String?
    ): Boolean {
        val normalized = detectionText(text)
        return privateMatch(normalized) ||
            incomingRisk.containsMatchIn(normalized) ||
            previous != null &&
            credentialContext.containsMatchIn(detectionText(previous)) &&
            credentialValue.matches(normalized.trim())
    }

    fun blockedDraft(text: String): Boolean {
        val normalized = detectionText(text)
        return privateMatch(normalized) ||
            draftRisk.containsMatchIn(normalized) ||
            phone.containsMatchIn(normalized) ||
            identity.containsMatchIn(normalized) ||
            email.containsMatchIn(normalized)
    }

    /** Validate only transport format and size. The caller supplies the already
     * admitted body; do not classify symbols, strip text or judge recognition. */
    fun safeText(text: String): String? =
        text.takeIf {
            it.isNotBlank() && it.length <= 2000 &&
                it.codePoints().noneMatch { cp ->
                    cp in 0xD800..0xDFFF ||
                        Character.isISOControl(cp) && cp != 10 && cp != 9
                }
        }

    fun schema(): JSONObject {
        val properties = JSONObject().put(
            "action",
            JSONObject()
                .put("type", "string")
                .put("enum", JSONArray(listOf("REPLY", "DO_NOT_REPLY", "WAIT")))
        )
        run {
            properties.put(
                "reason",
                JSONObject()
                    .put("type", "string")
                    .put("minLength", 1)
                    .put("maxLength", 120)
                    .put("pattern", "^[A-Z0-9_]+$")
            )
            properties.put("reasonDetail", JSONObject().put("type", "string").put("minLength", 1).put("maxLength", 1000))
        }
        properties.put("draft", JSONObject().put("type", JSONArray(listOf("string", "null"))).put("maxLength", 2000))
        return JSONObject()
            .put("type", "object")
            .put("additionalProperties", false)
            .put("properties", properties)
            .put(
                "required",
                JSONArray(
                    listOf("action", "reason", "reasonDetail", "draft")
                )
            )
    }

    /** Freeze the redacted context once; each attempt gets a fresh protocol envelope. */
    fun preparePayloads(
        model: ModelSettings,
        personalization: Personalization,
        context: List<AiMessage>,
        replyTargetIndices: List<Int>
    ): (Mode) -> JSONObject {
        val instructions = redact(personalization.instructions())
        val safe = context.map { AiMessage(it.role, redact(it.text)) }
        val mixed = safe.any { it.role == AiRole.USER } && safe.any { it.role == AiRole.ASSISTANT }
        val targets = replyTargetIndices.joinToString("、") { (it + 1).toString() }
        val targetInstruction = "【本次任务】\n本次回复对象为按顺序提供的聊天记录第${targets}条（不含系统提示），其余消息作为上下文。\n不将后续己方消息作为待回复对象。"
        return { mode ->
            val strict = mode == Mode.STRICT_JSON
            val task = if (strict) "结合上下文自然回应，无需逐条回复。"
                else "针对本次待回复消息，尝试采用简单的日常交流方式回应。语义不明确时，可以简短询问；不适宜直接回应时，可以婉拒或转移话题。无需展开复杂内容。"
            var prompt = (if (strict) STRICT_BASE else SIMPLE_BASE) + "\n\n" + targetInstruction + "\n" + task
            if (instructions.isNotBlank()) prompt += "\n\n【用户人设】\n" + instructions
            prompt += "\n\n【输出协议】\n" + (if (mode == Mode.STRICT_JSON) STRICT else SIMPLE)
            if (strict && model.provider == AiProvider.DEEPSEEK)
                prompt += "\n\n请严格只返回一个有效的 JSON 对象，不要使用 Markdown 代码块，也不要添加任何说明文字。\n" +
                    "请严格匹配以下 JSON Schema：\n" + schema().toString()
            val messages = JSONArray().put(JSONObject().put("role", "system").put("content", prompt))
            if (model.provider == AiProvider.DEEPSEEK && mixed) {
                messages.put(
                    JSONObject().put("role", "user").put(
                        "content",
                        safe.mapIndexed { index, message ->
                            "${index + 1}. " +
                                (if (message.role == AiRole.USER) "对方(USER)：" else "己方(ASSISTANT)：") + message.text
                        }.joinToString("\n")
                    )
                )
            } else safe.forEach {
                messages.put(JSONObject().put("role", it.role.name.lowercase()).put("content", it.text))
            }
            val payload = JSONObject()
                .put("model", model.model)
                .put("messages", messages)
                .put("temperature", 0.4)
                .put("stream", false)
            if (model.provider == AiProvider.DEEPSEEK) {
                payload
                    .put("max_tokens", 256)
                    .put("thinking", JSONObject().put("type", "disabled"))
                if (strict) payload.put("response_format", JSONObject().put("type", "json_object"))
            } else {
                payload.put("max_completion_tokens", 256)
                if (strict) payload.put(
                    "response_format",
                    JSONObject()
                        .put("type", "json_schema")
                        .put("json_schema", JSONObject().put("name", "ai_reply_decision").put("strict", true).put("schema", schema()))
                )
            }
            payload
        }
    }

    fun parseReply(
        raw: String,
        mode: Mode
    ): ParsedReply {
        if (mode == Mode.NATIVE_TEXT) {
            val draft = raw.trim()
            if (draft == NO_REPLY_MARKER) return ParsedReply.NoReply
            if (NO_REPLY_MARKER in draft) return ParsedReply.Invalid("MIXED_NO_REPLY_MARKER")
            if (safeText(draft) == null) return ParsedReply.Invalid("INVALID_NATIVE_TEXT")
            return ParsedReply.Reply(draft)
        }
        val values = try {
            readObject(normalize(raw))
        } catch (_: Exception) {
            return ParsedReply.Invalid("JSON_SYNTAX")
        }
        val strict = setOf("action", "reason", "draft")
        if (values.keys != strict && values.keys != strict + "reasonDetail")
            return ParsedReply.Invalid("JSON_FIELDS")
        val actionValue = values["action"] ?: return ParsedReply.Invalid("MISSING_ACTION")
        val action = AiAction.entries.firstOrNull { it.name == actionValue }
            ?: return ParsedReply.Invalid("UNKNOWN_ACTION")
        val reason = values["reason"]
            ?: return ParsedReply.Invalid("MISSING_REASON")
        if (!Regex("[A-Z0-9_]{1,120}").matches(reason)) return ParsedReply.Invalid("INVALID_REASON")
        val detail = values["reasonDetail"]
        if ("reasonDetail" in values && (detail.isNullOrBlank() || detail.length > 1000))
            return ParsedReply.Invalid("INVALID_REASON_DETAIL")
        val draft = values["draft"]
        if (action == AiAction.REPLY) {
            if (draft.isNullOrBlank()) return ParsedReply.Invalid("EMPTY_DRAFT")
            if (draft.length > 2000) return ParsedReply.Invalid("DRAFT_TOO_LONG")
            if (draft != draft.trim() || draft.any { Character.isISOControl(it) && it != '\n' && it != '\t' })
                return ParsedReply.Invalid("INVALID_DRAFT_FORMAT")
        } else if (draft != null) return ParsedReply.Invalid("NON_REPLY_WITH_DRAFT")
        return if (action == AiAction.REPLY) ParsedReply.Reply(checkNotNull(draft)) else ParsedReply.NoReply
    }

    // Compatibility: an explicitly fenced object or the first complete prefixed object.
    // A bare object must have no trailing data, and prose is never used as a draft.
    private fun normalize(raw: String): String {
        var value = raw.trim()
        val fence = 96.toChar().toString().repeat(3)
        if (value.startsWith(fence) && value.endsWith(fence) && value.length >= 6) {
            value = value.removePrefix(fence).removeSuffix(fence).trim()
            if (value.startsWith("json", true)) value = value.substring(4).trim()
        }
        val start = value.indexOf('{')
        if (start <= 0) return value
        var depth = 0;
        var quoted = false;
        var escaped = false
        for (i in start until value.length) {
            val c = value[i]
            if (quoted) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> quoted = false
                }
            } else when (c) {
                '"' -> quoted = true
                '{' -> depth++
                '}' -> if (--depth == 0) return value.substring(start, i + 1)
            }
        }
        return value
    }

    /** Deliberately narrow JSON grammar: root object, unique keys, string or null values only. */
    private fun readObject(source: String): Map<String, String?> {
        var i = 0

        fun ws() {
            while (source.getOrNull(i) in listOf(' ', '\t', '\r', '\n')) i++
        }

        fun take(c: Char) {
            ws();
            require(source.getOrNull(i++) == c)
        }

        fun quoted(): String {
            take('"')
            val result = StringBuilder()
            while (i < source.length) {
                val c = source[i++]
                if (c == '"') return result.toString()
                require(c.code >= 32)
                if (c != '\\') {
                    result.append(c);
                    continue
                }
                when (val e = source[i++]) {
                    '"', '\\', '/' -> result.append(e)
                    'b' -> result.append('\b')
                    'f' -> result.append('\u000c')
                    'n' -> result.append('\n')
                    'r' -> result.append('\r')
                    't' -> result.append('\t')
                    'u' -> {
                        val hex = source.substring(i, i + 4)
                        require(hex.all { it in "0123456789abcdefABCDEF" })
                        result.append(hex.toInt(16).toChar());
                        i += 4
                    }
                    else -> error("INVALID_ESCAPE")
                }
            }
            error("UNTERMINATED_STRING")
        }
        take('{')
        val result = linkedMapOf<String, String?>()
        while (true) {
            val name = quoted()
            require(name !in result)
            take(':');
            ws()
            result[name] = if (source.startsWith("null", i)) {
                i += 4;
                null
            } else quoted()
            ws()
            when (source.getOrNull(i++)) {
                '}' -> break
                ',' -> Unit
                else -> error("INVALID_SEPARATOR")
            }
        }
        ws();
        require(i == source.length)
        return result
    }
}
