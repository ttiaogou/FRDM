package com.freedom.ai.generation

import com.freedom.ai.api.*
import org.json.JSONArray
import org.json.JSONObject

internal enum class Mode { STRICT_JSON, SIMPLE_JSON }

internal enum class AiAction { REPLY, WAIT, DO_NOT_REPLY }

internal class ParsedDecision(
    val action: AiAction,
    val reason: String,
    val detail: String?,
    val draft: String?
)

internal enum class OutputInvalid {
    JSON_SYNTAX_INVALID,
    JSON_REQUIRED_FIELD_MISSING,
    JSON_SCHEMA_MISMATCH,
    JSON_REASON_DETAIL_INVALID,
    JSON_REASON_INVALID,
    JSON_ACTION_INVALID,
    JSON_DRAFT_EMPTY,
    JSON_DRAFT_TOO_LONG,
    JSON_DRAFT_INVALID
}

internal class ParseOutcome(
    val decision: ParsedDecision? = null,
    val invalid: OutputInvalid? = null
)

internal object AiProtocol {
    private const val BASE = """1.你是说话自然的聊天助手，只能根据提供的聊天记录回复。
2.不得声称已经执行任何操作。
3.根据上下文选择最值得回应的内容，无需逐条回应。
4.性暗示、低俗内容优先转移话题，禁止不回应。
5.回复拆开发，每条消息各占一行。
6.不主动暴露身份，但如果对方询问你是否为人工智能，必须如实回答。"""
    private const val STRICT = """根据聊天内容做出回复并返回接口要求的完整 JSON。
回复时使用 REPLY 并填写 draft；
否则使用 WAIT 或 DO_NOT_REPLY，draft 为空。"""
    private const val SIMPLE = """必须生成自然、可继续对话的回复，优先做简短澄清或emoji表情。
如果话题不合适可以转移话题。
只返回 action 和 draft 两个字段；
正常回复时 action 为 REPLY，否则为 WAIT 且 draft 为空。"""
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
    // Legacy reserved input-format markers, not OCR result categories.
    private val markers = listOf("[表情/图形未识别]", "[标点/符号待确认]", "[图形/符号内容待确认]")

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

    fun blockedIncoming(text: String) = blockedContextRow(text, null)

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

    /** Validate the upstream text contract and normalize transport whitespace only.
     * Message classification, Unicode labels and graphic removal belong to the parser.
     * Invalid format is rejected, never silently repaired by a second parser. */
    fun safeText(text: String): String? {
        if (text.isBlank() || text.length > 2000 || markers.any(text::contains)) return null
        if (text.codePoints().anyMatch { cp ->
                (Character.isISOControl(cp) && cp != 10 && cp != 9) ||
                    cp in 0xD800..0xDFFF ||
                    cp == 0xFFFC ||
                    cp == 0xFFFD ||
                    Character.getType(cp) in setOf(Character.PRIVATE_USE.toInt(), Character.FORMAT.toInt()) ||
                    cp in 0xFE0E..0xFE0F ||
                    cp == 0x20E3
            }
        ) return null
        val safe = text
            .replace('\u00A0', ' ')
            .replace(Regex("[\\t ]+"), " ")
            .replace(Regex(" *\\n *"), "\n")
            .trim()
        // Keep the provider input contract against nontext-only payloads,
        // but ordinary punctuation is valid conversational text, not a missing body.
        return safe.takeIf { value ->
            value.codePoints().anyMatch { cp ->
                Character.isLetterOrDigit(cp) || Character.getType(cp) in setOf(
                    Character.CONNECTOR_PUNCTUATION.toInt(), Character.DASH_PUNCTUATION.toInt(),
                    Character.START_PUNCTUATION.toInt(), Character.END_PUNCTUATION.toInt(),
                    Character.INITIAL_QUOTE_PUNCTUATION.toInt(), Character.FINAL_QUOTE_PUNCTUATION.toInt(),
                    Character.OTHER_PUNCTUATION.toInt(), Character.MATH_SYMBOL.toInt(),
                    Character.CURRENCY_SYMBOL.toInt()
                )
            }
        }
    }

    fun schema(mode: Mode): JSONObject {
        val properties = JSONObject().put(
            "action",
            JSONObject()
                .put("type", "string")
                .put("enum", JSONArray(listOf("REPLY", "DO_NOT_REPLY", "WAIT")))
        )
        if (mode == Mode.STRICT_JSON) {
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
                    if (mode == Mode.STRICT_JSON) listOf("action", "reason", "reasonDetail", "draft") else listOf("action", "draft")
                )
            )
    }

    /** Freeze the redacted context once; each attempt gets a fresh protocol envelope. */
    fun preparePayloads(
        model: ModelSettings,
        personalization: Personalization,
        context: List<AiMessage>
    ): (Mode) -> JSONObject {
        val instructions = redact(personalization.instructions())
        val safe = context.map { AiMessage(it.role, redact(it.text)) }
        val mixed = safe.any { it.role == AiRole.USER } && safe.any { it.role == AiRole.ASSISTANT }
        return { mode ->
            val schema = schema(mode)
            var prompt = BASE + "\n\n" + instructions + "\n\n" +
                if (mode == Mode.STRICT_JSON) STRICT else SIMPLE
            if (model.provider == AiProvider.DEEPSEEK)
                prompt += "\n\n请严格只返回一个有效的 JSON 对象，不要使用 Markdown 代码块，也不要添加任何说明文字。\n" +
                    "请严格匹配以下 JSON Schema：\n" + schema.toString()
            val messages = JSONArray().put(JSONObject().put("role", "system").put("content", prompt))
            if (model.provider == AiProvider.DEEPSEEK && mixed) {
                messages.put(
                    JSONObject().put("role", "user").put(
                        "content",
                        safe.joinToString("\n") {
                            (if (it.role == AiRole.USER) "对方(USER)：" else "己方(ASSISTANT)：") + it.text
                        }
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
                    .put("response_format", JSONObject().put("type", "json_object"))
            } else {
                payload.put("max_completion_tokens", 256).put(
                    "response_format",
                    JSONObject()
                        .put("type", "json_schema")
                        .put("json_schema", JSONObject().put("name", "ai_reply_decision").put("strict", true).put("schema", schema))
                )
            }
            payload
        }
    }

    fun parseDetailed(
        raw: String,
        mode: Mode
    ): ParseOutcome {
        fun invalid(code: OutputInvalid) = ParseOutcome(invalid = code)
        val values = try {
            readObject(normalize(raw))
        } catch (_: Exception) {
            return invalid(OutputInvalid.JSON_SYNTAX_INVALID)
        }
        val strict = setOf("action", "reason", "draft")
        val simple = mode == Mode.SIMPLE_JSON && values.keys == setOf("action", "draft")
        if (!simple && values.keys != strict && values.keys != strict + "reasonDetail")
            return invalid(
                if (!values.keys.containsAll(strict)) OutputInvalid.JSON_REQUIRED_FIELD_MISSING
                else OutputInvalid.JSON_SCHEMA_MISMATCH
            )
        val actionValue = values["action"] ?: return invalid(OutputInvalid.JSON_REQUIRED_FIELD_MISSING)
        val action = AiAction.entries.firstOrNull { it.name == actionValue }
            ?: return invalid(OutputInvalid.JSON_ACTION_INVALID)
        val reason = if (simple) "SIMPLE_JSON" else values["reason"]
            ?: return invalid(OutputInvalid.JSON_REQUIRED_FIELD_MISSING)
        if (!Regex("[A-Z0-9_]{1,120}").matches(reason)) return invalid(OutputInvalid.JSON_REASON_INVALID)
        val detail = values["reasonDetail"]
        if ("reasonDetail" in values && (detail.isNullOrBlank() || detail.length > 1000))
            return invalid(OutputInvalid.JSON_REASON_DETAIL_INVALID)
        val draft = values["draft"]
        if (action == AiAction.REPLY) {
            if (draft.isNullOrBlank()) return invalid(OutputInvalid.JSON_DRAFT_EMPTY)
            if (draft.length > 2000) return invalid(OutputInvalid.JSON_DRAFT_TOO_LONG)
            if (draft != draft.trim() || draft.any { Character.isISOControl(it) && it != '\n' && it != '\t' })
                return invalid(OutputInvalid.JSON_DRAFT_INVALID)
        } else if (draft != null) return invalid(OutputInvalid.JSON_DRAFT_INVALID)
        return ParseOutcome(ParsedDecision(action, reason, detail, draft))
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
