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
        val text: String
    ) : WireResult

    class Error(
        val code: AiError,
        val detail: String? = null
    ) : WireResult
}

internal fun interface AiTransport {
    fun call(
        settings: StoredSettings,
        payload: JSONObject
    ): WireResult
}

internal class AiHttp(
    private val openConnection: (URL) -> HttpsURLConnection = { it.openConnection() as HttpsURLConnection }
) : AiTransport {
    override fun call(
        settings: StoredSettings,
        payload: JSONObject
    ): WireResult {
        val model = settings.model
        if (Thread.currentThread().isInterrupted) return WireResult.Error(AiError.CANCELLED)
        val connection = try {
            openConnection(URL(model.endpoint()))
        } catch (error: Exception) {
            return WireResult.Error(AiError.TRANSPORT, "stage=OPEN_CONNECTION; exception=${error.javaClass.simpleName}")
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
            if (bytes.size > LIMIT) return WireResult.Error(AiError.HTTP_413, "LOCAL_REQUEST_SIZE_LIMIT")
            connection.setFixedLengthStreamingMode(bytes.size)
            if (Thread.currentThread().isInterrupted) return WireResult.Error(AiError.CANCELLED)
            connection.outputStream.use { out ->
                if (Thread.currentThread().isInterrupted) return WireResult.Error(AiError.CANCELLED)
                out.write(bytes)
            }
            if (Thread.currentThread().isInterrupted) return WireResult.Error(AiError.CANCELLED)
            val status = connection.responseCode
            if (status !in 200..299) {
                if (Thread.currentThread().isInterrupted) return WireResult.Error(AiError.CANCELLED)
                return httpError(status)
            }
            val body = connection.inputStream.use { readBounded(it, model.timeoutMillis) }
                ?: return WireResult.Error(if (!Thread.currentThread().isInterrupted) AiError.RESPONSE_TOO_LARGE else AiError.CANCELLED)
            return if (!Thread.currentThread().isInterrupted) decode(model, body) else WireResult.Error(AiError.CANCELLED)
        } catch (error: SocketTimeoutException) {
            return WireResult.Error(AiError.TIMEOUT, "exception=${error.javaClass.simpleName}")
        } catch (error: Exception) {
            val interrupted = Thread.currentThread().isInterrupted
            return WireResult.Error(if (interrupted) AiError.CANCELLED else AiError.TRANSPORT,
                "exception=${error.javaClass.simpleName}")
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        const val LIMIT = 1_048_576

        private fun readBounded(
            input: java.io.InputStream,
            timeout: Int
        ): String? {
            val result = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            val start = System.nanoTime()
            while (true) {
                if (Thread.currentThread().isInterrupted) return null
                if ((System.nanoTime() - start) / 1_000_000 > timeout) throw SocketTimeoutException()
                val n = input.read(buffer)
                if (n < 0) break
                if (result.size() + n > LIMIT) return null
                result.write(buffer, 0, n)
            }
            return result.toString("UTF-8")
        }

        fun httpError(
            status: Int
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
                }, "httpStatus=$status"
            )

        fun decode(
            model: ModelSettings,
            raw: String
        ): WireResult {
            return try {
                val root = JSONObject(raw)
                val first = root.getJSONArray("choices").getJSONObject(0)
                val message = first.getJSONObject("message")
                val finishRaw = first.opt("finish_reason") as? String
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
                val finishDetail = when (finishRaw) {
                    null -> "missing"
                    "stop", "length", "content_filter", "tool_calls", "function_call", "insufficient_system_resource" -> finishRaw
                    else -> "other"
                }
                if (text.isNullOrBlank())
                    WireResult.Error(AiError.EMPTY_OUTPUT, "finishReason=$finishDetail")
                else if (finishRaw != null && finishRaw != "stop")
                    WireResult.Error(AiError.INVALID_PROTOCOL, "finishReason=$finishDetail")
                else WireResult.Body(text)
            } catch (_: Exception) {
                WireResult.Error(AiError.INVALID_PROTOCOL, "RESPONSE_ENVELOPE_INVALID")
            }
        }
    }
}
