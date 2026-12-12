package com.freedom.ai.generation

import com.freedom.ai.api.*
import com.freedom.ai.config.StoredSettings
import org.json.JSONObject
import org.json.JSONArray
import java.net.URL
import java.net.SocketTimeoutException
import java.io.ByteArrayOutputStream
import javax.net.ssl.HttpsURLConnection

internal sealed interface WireResult {
    class Body(
        val text: String,
        val metadata: AiMetadata
    ) : WireResult

    class Error(
        val code: AiError,
        val transient: Boolean = false,
        val metadata: AiMetadata? = null
    ) : WireResult
}

internal fun interface AiTransport {
    fun call(
        settings: StoredSettings,
        payload: JSONObject,
        current: () -> Boolean,
        includeObservationFields: Boolean,
        observe: ((String, Map<String, String>) -> Unit)?
    ): WireResult
}

internal class AiHttp(
    private val openConnection: (URL) -> HttpsURLConnection = { it.openConnection() as HttpsURLConnection }
) : AiTransport {
    override fun call(
        settings: StoredSettings,
        payload: JSONObject,
        current: () -> Boolean,
        includeObservationFields: Boolean,
        observe: ((String, Map<String, String>) -> Unit)?
    ): WireResult {
        val started = if (observe != null && includeObservationFields) System.nanoTime() else 0L
        fun stage(code: String, fields: () -> Map<String, String> = { emptyMap() }) {
            runCatching {
                observe?.invoke(code, if (includeObservationFields) {
                    fields() + ("transportElapsedMs" to
                        ((System.nanoTime() - started).coerceAtLeast(0L) / 1_000_000L).toString())
                } else emptyMap())
            }
        }
        stage("HTTP_CALL_STARTED")
        val model = settings.model
        if (!current()) return WireResult.Error(AiError.CANCELLED)
        val connection = try {
            openConnection(URL(model.endpoint()))
        } catch (
            _: Exception
        ) {
            return WireResult.Error(AiError.TRANSPORT, true)
        }
        try {
            connection.requestMethod = "POST"
            connection.instanceFollowRedirects = false
            connection.connectTimeout = model.timeoutMillis
            connection.readTimeout = model.timeoutMillis
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer " + settings.key)
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("Accept", "application/json")
            val bytes = payload.toString().toByteArray(Charsets.UTF_8)
            if (bytes.size > LIMIT) return WireResult.Error(AiError.HTTP_413)
            connection.setFixedLengthStreamingMode(bytes.size)
            if (!current()) return WireResult.Error(AiError.CANCELLED)
            stage("HTTP_OUTPUT_STREAM_REQUESTED")
            connection.outputStream.use { out ->
                stage("HTTP_OUTPUT_STREAM_READY")
                if (!current()) return WireResult.Error(AiError.CANCELLED)
                out.write(bytes)
            }
            // Local stream completion is not proof of server receipt.
            stage("HTTP_REQUEST_BODY_WRITTEN")
            if (!current()) return WireResult.Error(AiError.CANCELLED)
            stage("HTTP_RESPONSE_HEADERS_REQUESTED")
            val status = connection.responseCode
            val providerId = if (model.provider == AiProvider.DEEPSEEK)
                connection.getHeaderField("x-request-id")?.takeIf {
                    it.matches(Regex("[A-Za-z0-9_-]{1,100}")) &&
                        !it.contains(settings.key) &&
                        AiProtocol.redact(it) == it
                } else null
            stage("HTTP_RESPONSE_HEADERS_RECEIVED") {
                buildMap {
                    put("httpStatus", status.toString())
                    providerId?.let { put("providerRequestId", it) }
                }
            }
            if (status !in 200..299) {
                val errorBody = try {
                    connection.errorStream?.use {
                        stage("HTTP_RESPONSE_BODY_READING")
                        readBounded(it, model.timeoutMillis, current)
                    }
                } catch (
                    _: Exception
                ) {
                    null
                }
                if (errorBody != null) stage("HTTP_RESPONSE_BODY_READ")
                if (!current()) return WireResult.Error(AiError.CANCELLED)
                return httpError(status, errorMetadata(model, status, errorBody, providerId))
            }
            stage("HTTP_RESPONSE_BODY_READING")
            val body = connection.inputStream.use { readBounded(it, model.timeoutMillis, current) }
                ?: return WireResult.Error(if (current()) AiError.RESPONSE_TOO_LARGE else AiError.CANCELLED)
            stage("HTTP_RESPONSE_BODY_READ")
            return if (current()) decode(model, body, status, providerId) else WireResult.Error(AiError.CANCELLED)
        } catch (_: SocketTimeoutException) {
            return WireResult.Error(AiError.TIMEOUT, true)
        } catch (_: Exception) {
            return WireResult.Error(if (current()) AiError.TRANSPORT else AiError.CANCELLED, current())
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        const val LIMIT = 1_048_576

        private fun readBounded(
            input: java.io.InputStream,
            timeout: Int,
            current: () -> Boolean
        ): String? {
            val result = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            val start = System.nanoTime()
            while (true) {
                if (!current()) return null
                if ((System.nanoTime() - start) / 1_000_000 > timeout) throw SocketTimeoutException()
                val n = input.read(buffer)
                if (n < 0) break
                if (result.size() + n > LIMIT) return null
                result.write(buffer, 0, n)
            }
            return result.toString("UTF-8")
        }

        // Technical vocabulary only. A provider may echo credentials or user text in any field.
        private val errorCodes = setOf(
            "invalid_api_key", "authentication_error", "permission_denied",
            "permission_error", "invalid_request_error", "invalid_request", "invalid_parameter",
            "unsupported_parameter", "unsupported_value", "model_not_found", "context_length_exceeded",
            "insufficient_quota", "rate_limit_exceeded", "rate_limit_error", "server_error",
            "internal_error", "api_error", "service_unavailable", "invalid_response_format",
            "invalid_json_schema", "billing_hard_limit_reached"
        )
        private val errorParams = setOf(
            "model", "temperature", "max_tokens", "max_completion_tokens",
            "response_format", "response_format.type", "response_format.json_schema", "messages", "stream", "thinking"
        )

        internal fun errorMetadata(
            model: ModelSettings,
            status: Int,
            body: String?,
            requestId: String? = null
        ): AiMetadata {
            val error = body?.let { runCatching { JSONObject(it).optJSONObject("error") }.getOrNull() }

            fun safe(
                key: String,
                allowed: Set<String>
            ): String? {
                if (error == null || !error.has(key) || error.isNull(key)) return null
                val value = error.opt(key) as? String
                return if (value in allowed) value else "REDACTED"
            }
            return AiMetadata(
                model.provider, model.model, httpStatus = status, providerRequestId = requestId,
                providerErrorCode = safe("code", errorCodes), providerErrorType = safe("type", errorCodes),
                providerErrorParam = safe("param", errorParams)
            )
        }

        fun httpError(
            status: Int,
            metadata: AiMetadata? = null
        ): WireResult.Error =
            WireResult.Error(
                when (status) {
                    401 -> AiError.HTTP_401;
                    403 -> AiError.HTTP_403;
                    404 -> AiError.HTTP_404
                    408 -> AiError.HTTP_408;
                    413 -> AiError.HTTP_413;
                    429 -> AiError.HTTP_429
                    in 500..599 -> AiError.HTTP_5XX
                    else -> AiError.HTTP_OTHER
                },
                status == 408 || status == 429 || status in 500..599, metadata
            )

        fun decode(
            model: ModelSettings,
            raw: String,
            status: Int = 200,
            requestId: String? = null
        ): WireResult {
            val fallback = AiMetadata(model.provider, model.model, httpStatus = status, providerRequestId = requestId)
            return try {
                val root = JSONObject(raw)
                val first = root.getJSONArray("choices").getJSONObject(0)
                val message = first.getJSONObject("message")
                val finishRaw = first.opt("finish_reason") as? String
                val finish = finishRaw?.takeIf {
                    it in
                        setOf("stop", "length", "content_filter", "tool_calls", "function_call", "insufficient_system_resource")
                }
                val usage = root.optJSONObject("usage")?.let { u ->
                    fun tokens(
                        key: String,
                        alternate: String
                    ): Int? = ((u.opt(key) ?: u.opt(alternate)) as? Number)?.toLong()?.takeIf { it in 0..Int.MAX_VALUE.toLong() }?.toInt()
                    val input = tokens("prompt_tokens", "input_tokens");
                    val output = tokens("completion_tokens", "output_tokens")
                    if (input != null && output != null) AiUsage(input, output) else null
                }
                val content = message.opt("content")
                val text = when {
                    content is String -> content
                    model.provider != AiProvider.DEEPSEEK && content is JSONArray -> {
                        (0 until content.length())
                            .mapNotNull { i ->
                                val part = content.optJSONObject(i)
                                part?.opt("text") as? String
                            }.joinToString("")
                    }
                    else -> null
                }
                val state = when {
                    !message.has("content") -> ContentState.ABSENT
                    content == null || content == JSONObject.NULL -> ContentState.NULL
                    text == null -> ContentState.NON_STRING
                    text.isBlank() -> ContentState.BLANK
                    else -> ContentState.TEXT
                }
                val reportedModel = (root.opt("model") as? String)?.takeIf {
                    it.isNotBlank() && it.length <= 256 && it.none { c -> Character.isISOControl(c) }
                } ?: model.model
                val reasoning = message.opt("reasoning_content")
                val reasoningState = when {
                    !message.has("reasoning_content") -> ContentState.ABSENT
                    reasoning == null || reasoning == JSONObject.NULL -> ContentState.NULL
                    reasoning !is String -> ContentState.NON_STRING
                    reasoning.isBlank() -> ContentState.BLANK
                    else -> ContentState.TEXT
                }
                val metadata = AiMetadata(
                    model.provider, reportedModel, usage, finish, state, reasoningState,
                    httpStatus = status, providerRequestId = requestId
                )
                if (text.isNullOrBlank())
                    WireResult.Error(AiError.EMPTY_OUTPUT, metadata = metadata)
                else if (finishRaw != null && finishRaw != "stop")
                    WireResult.Error(AiError.INVALID_PROTOCOL, metadata = metadata)
                else WireResult.Body(text, metadata)
            } catch (_: Exception) {
                WireResult.Error(AiError.INVALID_PROTOCOL, metadata = fallback)
            }
        }
    }
}
