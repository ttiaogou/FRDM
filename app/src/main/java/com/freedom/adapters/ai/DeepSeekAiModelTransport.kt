package com.freedom.adapters.ai

import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.core.logging.RunLogCategory
import com.freedom.core.logging.RunLogLevel
import com.freedom.features.aireply.ai.AiModelCallStage
import com.freedom.features.aireply.ai.AiModelConfiguration
import com.freedom.features.aireply.ai.AiModelMessage
import com.freedom.features.aireply.ai.AiModelRequest
import com.freedom.features.aireply.ai.AiModelResponseFormat
import com.freedom.features.aireply.ai.AiModelResult
import com.freedom.features.aireply.ai.AiModelServiceProvider
import com.freedom.features.aireply.ai.AiModelTransport
import com.freedom.features.aireply.ai.TokenUsage
import java.net.HttpURLConnection
import java.nio.charset.StandardCharsets

/** DeepSeek 专用的 Chat Completions 适配器，不暴露服务商响应正文。 */
class DeepSeekAiModelTransport(
    private val configuration: AiModelConfiguration,
    private val connectionFactory: AiHttpConnectionFactory = AiHttpConnectionFactory { url ->
        url.openConnection() as HttpURLConnection
    }
) : AiModelTransport {

    internal var diagnosticLog: (RunDiagnosticInput) -> Unit = {}
    internal var wireDiagnostic: ((String) -> Unit)? = null
    internal var wireDiagnosticLog: (RunDiagnosticInput) -> Unit = {}

    override fun execute(request: AiModelRequest): Result<AiModelResult> = AiModelHttpCallTrace().capture { trace ->
        val config = configuration.normalized()
        require(config.provider == AiModelServiceProvider.DEEPSEEK) { "AI_MODEL_PROVIDER_MISMATCH" }
        require(config.isReadyForCloudProvider) { "AI_MODEL_NOT_CONFIGURED" }
        val wire = AiContextWireDiagnostics(request, "DEEPSEEK", config.apiKey, wireDiagnostic, wireDiagnosticLog)
        trace.stage = AiModelCallStage.ENDPOINT
        val endpoint = AiHttpTransportSupport.chatCompletionsEndpoint(config.apiBaseUrl, CHAT_COMPLETIONS_PATH)
        AiHttpTransportSupport.execute(
            endpoint, connectionFactory, config, trace, wire, MAX_RESPONSE_BYTES,
            encodeBody = {
                trace.stage = AiModelCallStage.REQUEST_ENCODING
                buildRequestPayload(config.modelName, request).toByteArray(StandardCharsets.UTF_8)
            }
        ) { response, connection ->
            parseResponse(response, config.modelName, request, connection.getHeaderField("x-request-id"))
        }
    }

    private fun buildRequestPayload(modelName: String, request: AiModelRequest): String {
        val systemInstruction = when (val format = request.responseFormat) {
            AiModelResponseFormat.PlainText -> request.systemInstruction
            is AiModelResponseFormat.JsonSchema -> buildString {
                append(request.systemInstruction)
                append("\n\n")
                append("请严格只返回一个有效的 JSON 对象，不要使用 Markdown 代码块，也不要添加任何说明文字。")
                append("请严格匹配以下 JSON Schema：\n")
                append(format.schema)
            }
        }
        val schema = (request.responseFormat as? AiModelResponseFormat.JsonSchema)?.schema
        // DeepSeek JSON mode returned only whitespace with mixed USER/ASSISTANT arrays
        // in two controlled samples (6/6 failures). Role-labelled USER transcripts
        // retained all dialogue and returned valid JSON (6/6 successes).
        // Keep all-USER and plain-text requests unchanged; this is wire formatting only.
        val flatten = schema != null &&
            request.conversation.any { it.role == AiModelMessage.Role.USER } &&
            request.conversation.any { it.role == AiModelMessage.Role.ASSISTANT }
        val conversation = if (flatten) {
            listOf(AiModelMessage(
                AiModelMessage.Role.USER,
                request.conversation.joinToString("\n") { message ->
                    val label = if (message.role == AiModelMessage.Role.USER) "对方(USER)" else "己方(ASSISTANT)"
                    "$label：${message.content}"
                }
            ))
        } else request.conversation
        val messages = ArrayList<Map<String, Any?>>(conversation.size + 1)
        val copies = schema?.let { systemInstruction.windowedSequence(it.length).count { part -> part == it } } ?: 0
        diagnosticLog(transportDiagnostic(request, "AI_TRANSPORT_REQUEST_METADATA", RunLogLevel.INFO,
            "REQUEST_ENCODING", "ENCODED_METADATA", "DeepSeek REQUEST requestId=${request.requestId} attemptIndex=${request.attemptIndex} " +
            "responseFormat=${if (schema == null) "absent" else "json_object"} thinking=disabled " +
            "maxTokens=${request.maxOutputTokens} systemChars=${systemInstruction.length} schemaCopies=$copies " +
            "conversationMessages=${conversation.size} templateVersion=context-select-v1 " +
            "originalConversationMessages=${request.conversation.size} contextEncoding=${if (flatten) "ROLE_LABELED_SINGLE_USER" else "ROLE_ARRAY"}"))
        messages += mapOf("role" to "system", "content" to systemInstruction)
        conversation.forEach { message ->
            messages += mapOf(
                "role" to when (message.role) {
                    AiModelMessage.Role.USER -> "user"
                    AiModelMessage.Role.ASSISTANT -> "assistant"
                },
                "content" to message.content
            )
        }
        val payload = linkedMapOf<String, Any?>(
            "model" to modelName,
            "messages" to messages,
            "temperature" to request.temperature,
            "max_tokens" to request.maxOutputTokens,
            // DeepSeek 默认使用思考模式；本流程只需要生成回复，因此明确关闭思考模式，
            // 使 temperature 参数保持文档规定的行为，同时不返回推理过程。
            "thinking" to mapOf("type" to "disabled"),
            "stream" to false
        )
        when (request.responseFormat) {
            AiModelResponseFormat.PlainText -> Unit
            is AiModelResponseFormat.JsonSchema -> {
                // DeepSeek 对话接口使用 JSON 输出；完整 Schema 已放入中文系统提示词，并由本地再次校验。
                payload["response_format"] = mapOf("type" to "json_object")
            }
        }
        return MiniJson.stringify(payload)
    }

    private fun parseResponse(body: String, configuredModel: String, request: AiModelRequest, providerId: String?): AiModelResult {
        val root = MiniJson.parse(body) as? Map<*, *>
            ?: throw AiModelHttpException("HTTP_RESPONSE_INVALID")
        val choices = root["choices"] as? List<*>
            ?: throw AiModelHttpException("HTTP_RESPONSE_MISSING_CHOICES")
        val firstChoice = choices.firstOrNull() as? Map<*, *>
            ?: throw AiModelHttpException("HTTP_RESPONSE_EMPTY_CHOICES")
        val message = firstChoice["message"] as? Map<*, *>
            ?: throw AiModelHttpException("HTTP_RESPONSE_MISSING_MESSAGE")
        val contentValue = message["content"]
        val content = contentValue as? String
        fun state(key: String): String = when (val value = message[key]) {
            null -> if (key in message) "NULL" else "ABSENT"
            is String -> if (value.isBlank()) "BLANK" else "PRESENT"
            else -> "NON_STRING"
        }
        val reasoningState = state("reasoning_content")
        val usageMap = root["usage"] as? Map<*, *>
        val usage = usageMap?.let {
            val input = (it["prompt_tokens"] as? Number)?.toInt()
            val output = (it["completion_tokens"] as? Number)?.toInt()
            if (input != null && output != null && input >= 0 && output >= 0) {
                TokenUsage(input, output)
            } else null
        }
        val finishReason = firstChoice["finish_reason"] as? String
        val safeProviderId = providerId?.takeIf { it.matches(Regex("[a-zA-Z0-9_-]{1,100}")) }
        diagnosticLog(transportDiagnostic(request, "AI_TRANSPORT_RESPONSE_METADATA", RunLogLevel.INFO,
            "RESPONSE_PARSE", state("content"), "DeepSeek RESPONSE requestId=${request.requestId} attemptIndex=${request.attemptIndex} " +
            "providerRequestId=${safeProviderId ?: "UNKNOWN"} contentState=${state("content")} " +
            "contentChars=${content?.length} spaces=${content?.count { it == ' ' }} " +
            "lineFeeds=${content?.count { it == '\n' }} reasoningContentState=$reasoningState " +
            "finishReason=${com.freedom.features.aireply.ai.AiModelCallDiagnostics.safeFinishReason(finishReason)} " +
            "inputTokens=${usage?.inputTokens} outputTokens=${usage?.outputTokens}"))
        if (content.isNullOrBlank()) {
            val state = when {
                !message.containsKey("content") -> "ABSENT"
                contentValue == null -> "NULL"
                contentValue !is String -> "NON_STRING"
                else -> "BLANK"
            }
            throw AiModelHttpException(
                "EMPTY_MODEL_OUTPUT",
                retryable = state != "NON_STRING" && (finishReason == null || finishReason == "stop"),
                responseContentState = state,
                responseFinishReason = finishReason,
                responseInputTokens = usage?.inputTokens,
                responseOutputTokens = usage?.outputTokens,
                responseReasoningContentState = reasoningState
            )
        }
        return AiModelResult(
            text = content,
            provider = PROVIDER_NAME,
            model = (root["model"] as? String)?.takeIf(String::isNotBlank) ?: configuredModel,
            usage = usage,
            finishReason = finishReason
        )
    }

    /** Metadata is an observed transport fact, not the authoritative model outcome. */
    private fun transportDiagnostic(request: AiModelRequest, type: String, level: RunLogLevel,
                                    stage: String, result: String, message: String) = RunDiagnosticInput(
        eventType = type, level = level, category = RunLogCategory.TASK,
        component = "DeepSeekAiModelTransport", message = message,
        traceId = request.requestId, requestId = request.requestId,
        currentState = stage, result = result, reason = "ATTEMPT_${request.attemptIndex}"
    )

    companion object {
        const val PROVIDER_NAME = "deepseek"
        const val CHAT_COMPLETIONS_PATH = "/chat/completions"
        const val MAX_RESPONSE_BYTES = 1_048_576
    }
}
