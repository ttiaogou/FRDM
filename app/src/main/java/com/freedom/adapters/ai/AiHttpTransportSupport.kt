package com.freedom.adapters.ai

import com.freedom.features.aireply.ai.AiModelCallStage
import com.freedom.features.aireply.ai.AiModelConfiguration
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.nio.charset.StandardCharsets

/** Stateless HTTP primitives shared by the existing independent model transports. */
internal object AiHttpTransportSupport {
    fun <T> execute(
        endpoint: String,
        connectionFactory: AiHttpConnectionFactory,
        config: AiModelConfiguration,
        trace: AiModelHttpCallTrace,
        wire: AiContextWireDiagnostics,
        maxResponseBytes: Int,
        encodeBody: () -> ByteArray,
        parseResponse: (String, HttpURLConnection) -> T
    ): T {
        trace.stage = AiModelCallStage.CONNECTION_OPEN
        val connection = connectionFactory.open(URL(endpoint))
        try {
            trace.stage = AiModelCallStage.CONNECTION_SETUP
            connection.requestMethod = "POST"
            val timeoutMillis = config.requestTimeoutMillis.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            connection.connectTimeout = timeoutMillis
            connection.readTimeout = timeoutMillis
            connection.doOutput = true
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Authorization", "Bearer ${config.apiKey}")
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("Accept", "application/json")
            val bodyBytes = encodeBody()
            connection.setFixedLengthStreamingMode(bodyBytes.size)
            wire.prepared(bodyBytes)
            trace.stage = AiModelCallStage.REQUEST_WRITE
            connection.outputStream.use { it.write(bodyBytes) }
            wire.event(AiContextWireDiagnostics.Stage.REQUEST_WRITTEN)

            trace.stage = AiModelCallStage.RESPONSE_STATUS
            val status = connection.responseCode
            trace.httpStatus = status
            wire.event(AiContextWireDiagnostics.Stage.HTTP_RESPONSE, status)
            if (status !in 200..299) {
                runCatching {
                    connection.errorStream?.use {
                        trace.captureProviderError(String(readBounded(it, maxResponseBytes), StandardCharsets.UTF_8))
                    }
                }
                throw httpFailure(status)
            }
            trace.stage = AiModelCallStage.RESPONSE_READ
            val responseText = connection.inputStream.use {
                String(readBounded(it, maxResponseBytes), StandardCharsets.UTF_8)
            }
            trace.stage = AiModelCallStage.RESPONSE_PARSE
            return parseResponse(responseText, connection)
        } catch (timeout: SocketTimeoutException) {
            wire.event(AiContextWireDiagnostics.Stage.TRANSPORT_FAILED, trace.httpStatus)
            throw AiModelHttpException("HTTP_TIMEOUT", retryable = true, cause = timeout)
        } catch (failure: AiModelHttpException) {
            wire.event(AiContextWireDiagnostics.Stage.TRANSPORT_FAILED, trace.httpStatus)
            throw failure
        } catch (failure: Exception) {
            wire.event(AiContextWireDiagnostics.Stage.TRANSPORT_FAILED, trace.httpStatus)
            throw AiModelHttpException("HTTP_TRANSPORT_FAILED", retryable = true, cause = failure)
        } finally {
            connection.disconnect()
        }
    }

    fun chatCompletionsEndpoint(baseUrl: String, completionsPath: String): String {
        val normalized = baseUrl.trim().trimEnd('/')
        require(normalized.startsWith("https://", ignoreCase = true)) { "HTTPS_REQUIRED" }
        return if (normalized.endsWith(completionsPath, ignoreCase = true)) {
            normalized
        } else {
            "$normalized$completionsPath"
        }
    }

    fun httpFailure(status: Int): AiModelHttpException = when (status) {
        401 -> AiModelHttpException("HTTP_401_UNAUTHORIZED")
        403 -> AiModelHttpException("HTTP_403_FORBIDDEN")
        404 -> AiModelHttpException("HTTP_404_NOT_FOUND")
        408 -> AiModelHttpException("HTTP_408_TIMEOUT", retryable = true)
        413 -> AiModelHttpException("HTTP_413_REQUEST_TOO_LARGE")
        429 -> AiModelHttpException("HTTP_429_RATE_LIMITED", retryable = true)
        in 500..599 -> AiModelHttpException("HTTP_5XX_SERVER_ERROR", retryable = true)
        else -> AiModelHttpException("HTTP_$status")
    }

    fun readBounded(input: java.io.InputStream, maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream(minOf(maxBytes, 8_192))
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > maxBytes) throw AiModelHttpException("HTTP_RESPONSE_TOO_LARGE")
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }
}
