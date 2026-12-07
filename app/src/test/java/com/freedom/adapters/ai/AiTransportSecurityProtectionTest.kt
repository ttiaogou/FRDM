package com.freedom.adapters.ai

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.core.logging.RunLogCategory
import com.freedom.core.logging.RunLogLevel
import com.freedom.features.aireply.ai.AiModelCallStage
import com.freedom.features.aireply.ai.AiModelConfiguration
import com.freedom.features.aireply.ai.AiModelMessage
import com.freedom.features.aireply.ai.AiModelRequest
import com.freedom.features.aireply.ai.AiModelResponseFormat
import com.freedom.features.aireply.ai.AiModelServiceProvider
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.nio.charset.StandardCharsets

private class FakeConnection(
    url: URL,
    private val status: Int,
    private val responseBody: String,
    private val writeFailure: Exception? = null
) : HttpURLConnection(url) {
    val requestBody = ByteArrayOutputStream()
    val requestProperties = linkedMapOf<String, String>()

    override fun connect() = Unit
    var disconnectCount = 0
        private set

    override fun disconnect() {
        disconnectCount++
    }
    override fun usingProxy(): Boolean = false
    override fun getOutputStream() = writeFailure?.let { throw it } ?: requestBody
    override fun getInputStream() = ByteArrayInputStream(responseBody.toByteArray(StandardCharsets.UTF_8))
    override fun getErrorStream() = ByteArrayInputStream(responseBody.toByteArray(StandardCharsets.UTF_8))
    override fun getResponseCode(): Int = status
    override fun setRequestProperty(key: String, value: String) {
        requestProperties[key] = value
    }
}

class AiHttpTransportSupportTest {
    @Test
    fun endpointKeepsProviderPathAndRejectsNonHttps() {
        val path = "/chat/completions"
        assertEquals("https://api.example.com/v1/chat/completions",
            AiHttpTransportSupport.chatCompletionsEndpoint(" https://api.example.com/v1/// ", path))
        assertEquals("HTTPS://api.example.com/CHAT/COMPLETIONS",
            AiHttpTransportSupport.chatCompletionsEndpoint("HTTPS://api.example.com/CHAT/COMPLETIONS/", path))
        assertEquals("https://api.example.com/chat/completions",
            AiHttpTransportSupport.chatCompletionsEndpoint("https://api.example.com", path))
        try {
            AiHttpTransportSupport.chatCompletionsEndpoint("http://api.example.com", path)
            fail("HTTP endpoint must not be accepted")
        } catch (expected: IllegalArgumentException) {
            assertEquals("HTTPS_REQUIRED", expected.message)
        }
    }

    @Test
    fun boundedReadPreservesBytesAndExactLimitAndRejectsOverflow() {
        val payload = ByteArray(8193) { (it % 251).toByte() }
        assertArrayEquals(ByteArray(0),
            AiHttpTransportSupport.readBounded(ByteArrayInputStream(ByteArray(0)), 0))
        assertArrayEquals(payload,
            AiHttpTransportSupport.readBounded(ByteArrayInputStream(payload), payload.size))
        try {
            AiHttpTransportSupport.readBounded(ByteArrayInputStream(payload), payload.size - 1)
            fail("Oversized response must be rejected")
        } catch (expected: AiModelHttpException) {
            assertEquals("HTTP_RESPONSE_TOO_LARGE", expected.safeCode)
            assertFalse(expected.retryable)
        }
    }

    @Test
    fun errorCodesAndRetryFlagsRemainIdentical() {
        val expected = mapOf(
            401 to ("HTTP_401_UNAUTHORIZED" to false),
            403 to ("HTTP_403_FORBIDDEN" to false),
            404 to ("HTTP_404_NOT_FOUND" to false),
            408 to ("HTTP_408_TIMEOUT" to true),
            413 to ("HTTP_413_REQUEST_TOO_LARGE" to false),
            429 to ("HTTP_429_RATE_LIMITED" to true),
            500 to ("HTTP_5XX_SERVER_ERROR" to true),
            599 to ("HTTP_5XX_SERVER_ERROR" to true),
            418 to ("HTTP_418" to false),
            600 to ("HTTP_600" to false)
        )
        for ((status, pair) in expected) {
            val error = AiHttpTransportSupport.httpFailure(status)
            assertEquals(pair.first, error.safeCode)
            assertEquals(pair.second, error.retryable)
        }
        assertTrue(AiHttpTransportSupport.httpFailure(503).retryable)
    }
}

class DeepSeekAiModelTransportTest {
    @Test
    fun encodingFailureAfterConnectionSetupReleasesConnection() {
        val connection = FakeConnection(URL("https://api.deepseek.com/chat/completions"), 200, "")
        val transport = DeepSeekAiModelTransport(configuration()) { connection }
        transport.diagnosticLog = {
            assertEquals("POST", connection.requestMethod)
            assertFalse(connection.instanceFollowRedirects)
            throw IllegalStateException("Encoding interrupted")
        }
        val failure = transport.execute(request()).exceptionOrNull() as AiModelHttpException
        assertEquals(AiModelCallStage.REQUEST_ENCODING, failure.stage)
        assertEquals("HTTP_TRANSPORT_FAILED", failure.safeCode)
        assertEquals(0, connection.requestBody.size())
        assertEquals(1, connection.disconnectCount)
    }

    @Test
    fun postsDeepSeekSpecificTokenAndJsonModeParameters() {
        val connection = FakeConnection(
            URL("https://api.deepseek.com/chat/completions"),
            200,
            """{"model":"deepseek-flash","choices":[{"message":{"content":"{\"action\":\"REPLY\",\"reason\":\"READY\",\"draft\":\"你好\"}"},"finish_reason":"stop"}],"usage":{"prompt_tokens":18,"completion_tokens":9}}"""
        )
        val transport = DeepSeekAiModelTransport(configuration()) { connection }
        val logs = mutableListOf<String>()
        val typed = mutableListOf<RunDiagnosticInput>()
        transport.diagnosticLog = { typed.add(it); logs.add(it.message) }
        val result = transport.execute(request().copy(attemptIndex = 1)).getOrThrow()
        assertEquals(listOf("AI_TRANSPORT_REQUEST_METADATA", "AI_TRANSPORT_RESPONSE_METADATA"), typed.map { it.eventType })
        assertEquals(listOf("REQUEST_ENCODING", "RESPONSE_PARSE"), typed.map { it.currentState })
        assertEquals("PRESENT", typed.last().result)
        assertTrue(typed.all { it.level == RunLogLevel.INFO && it.category == RunLogCategory.TASK &&
            it.requestId == request().requestId && it.traceId == it.requestId && it.reason == "ATTEMPT_1" })
        assertTrue(logs.single { it.contains("DeepSeek REQUEST") }.contains("schemaCopies=1"))
        assertTrue(logs.single { it.contains("DeepSeek RESPONSE") }.contains("contentState=PRESENT"))
        assertTrue(logs.all { it.contains("attemptIndex=1") && !it.contains("你好") })

        assertEquals("{\"action\":\"REPLY\",\"reason\":\"READY\",\"draft\":\"你好\"}", result.text)
        assertEquals("deepseek-flash", result.model)
        assertEquals(18, result.usage?.inputTokens)
        assertEquals(9, result.usage?.outputTokens)
        assertEquals("POST", connection.requestMethod)
        assertFalse(connection.instanceFollowRedirects)
        assertEquals(5_000, connection.connectTimeout)
        assertEquals(5_000, connection.readTimeout)
        assertEquals(1, connection.disconnectCount)
        assertEquals("Bearer deepseek-secret-key", connection.requestProperties["Authorization"])
        val body = connection.requestBody.toString(StandardCharsets.UTF_8.name())
        assertTrue(body.contains("\"model\":\"deepseek-flash\""))
        assertTrue(body.contains("\"max_tokens\":256"))
        assertFalse(body.contains("max_completion_tokens"))
        assertTrue(body.contains("\"type\":\"json_object\""))
        assertTrue(body.contains("\"thinking\":{\"type\":\"disabled\"}"))
        assertTrue(body.contains("请严格只返回一个有效的 JSON 对象"))
        assertTrue(body.contains("请严格匹配以下 JSON Schema"))
        assertTrue(body.contains("\"role\":\"system\""))
        assertTrue(body.contains("\"role\":\"user\""))
        assertFalse(body.contains("deepseek-secret-key"))
    }

    @Test
    fun wireDiagnosticsCaptureActualFlattenedMessagesWithoutHeadersOrSystemPrompt() {
        val connection = FakeConnection(URL("https://api.deepseek.com/chat/completions"), 200,
            """{"choices":[{"message":{"content":"ok"}}]}""")
        val transport = DeepSeekAiModelTransport(configuration()) { connection }
        val records = mutableListOf<String>()
        val logs = mutableListOf<String>()
        transport.wireDiagnostic = { records.add(it) }
        transport.diagnosticLog = { logs.add(it.message) }
        val wireEvents = mutableListOf<RunDiagnosticInput>()
        transport.wireDiagnosticLog = { wireEvents.add(it); logs.add(it.message) }
        val input = request().copy(attemptIndex = 1, conversation = listOf(
            AiModelMessage(AiModelMessage.Role.ASSISTANT, "还没睡"),
            AiModelMessage(AiModelMessage.Role.USER, "出来吃烧烤吗"),
            AiModelMessage(AiModelMessage.Role.USER, "我请你"),
            AiModelMessage(AiModelMessage.Role.USER, "怎么说")))
        transport.execute(input).getOrThrow()
        val decoded = records.map { MiniJson.parse(it) as Map<*, *> }
        assertEquals(listOf("REQUEST_PREPARED", "REQUEST_WRITTEN", "HTTP_RESPONSE"), decoded.map { it["stage"] })
        assertEquals(listOf("AI_TRANSPORT_WIRE_REQUEST_PREPARED", "AI_TRANSPORT_WIRE_REQUEST_WRITTEN",
            "AI_TRANSPORT_WIRE_HTTP_RESPONSE"), wireEvents.map { it.eventType })
        assertTrue(wireEvents.all { it.level == RunLogLevel.INFO && it.requestId == input.requestId && it.traceId == input.requestId })
        assertEquals("HTTP_200", wireEvents.last().reason)
        val prepared = decoded.first()
        val actual = wireMessages(requestPayload(connection)).drop(1)
        val captured = prepared["messages"] as List<*>
        assertEquals(actual, captured.map { entry ->
            val item = entry as Map<*, *>
            mapOf("role" to item["role"], "content" to item["content"])
        })
        assertEquals(4, (prepared["logicalConversationMessages"] as Number).toInt())
        assertEquals(1, (prepared["wireConversationMessages"] as Number).toInt())
        assertEquals(200, (decoded.last()["httpStatus"] as Number).toInt())
        assertTrue(decoded.all { it["requestId"] == input.requestId && (it["attemptIndex"] as Number).toInt() == 1 })
        assertTrue(records.none { it.contains("deepseek-secret-key") || it.contains(input.systemInstruction) })
        assertTrue(logs.none { it.contains("我请你") || it.contains("出来吃烧烤吗") })
        // A diagnostic exception cannot prevent the actual request from being sent.
        transport.wireDiagnostic = { error("diagnostic unavailable") }
        assertEquals("ok", transport.execute(input).getOrThrow().text)
        val captureFailure = wireEvents.single { it.eventType == "AI_TRANSPORT_WIRE_CAPTURE_FAILED" }
        assertEquals(RunLogLevel.WARN, captureFailure.level)
        assertEquals(RunLogCategory.DATA_QUALITY, captureFailure.category)
        assertEquals(input.requestId, captureFailure.requestId)
    }

    @Test
    fun mixedRoleJsonRequestsPreserveAllTextAndOrderInOneUserMessage() {
        val role = AiModelMessage.Role.USER
        val assistant = AiModelMessage.Role.ASSISTANT
        val samples = listOf(
            listOf(AiModelMessage(role, "今天忙吗"), AiModelMessage(assistant, "刚休息"), AiModelMessage(role, "那就好")),
            listOf(AiModelMessage(assistant, "还在看书"), AiModelMessage(role, "天气冷"),
                AiModelMessage(role, "记得加衣"), AiModelMessage(role, "在吗"),
                AiModelMessage(assistant, "谢谢提醒\n多穿点实在"), AiModelMessage(role, "忙吗"),
                AiModelMessage(role, "睡了吗"))
        )
        val formats = listOf(
            AiModelResponseFormat.JsonSchema("reply", """{"type":"object","properties":{"action":{"type":"string"},"reason":{"type":"string"},"draft":{"type":"string"}}}"""),
            AiModelResponseFormat.JsonSchema("reply", """{"type":"object","properties":{"action":{"type":"string"},"draft":{"type":"string"}}}""")
        )
        for (sample in samples) {
            for ((attempt, format) in formats.withIndex()) {
                val connection = FakeConnection(URL("https://api.deepseek.com/chat/completions"),
                    200, """{"choices":[{"message":{"content":"{\"action\":\"REPLY\",\"draft\":\"收到\"}"},"finish_reason":"stop"}]}""")
                val transport = DeepSeekAiModelTransport(configuration()) { connection }
                val logs = mutableListOf<String>()
                transport.diagnosticLog = { logs.add(it.message) }
                val input = request(format).copy(conversation = sample, attemptIndex = attempt)
                transport.execute(input).getOrThrow()
                val payload = requestPayload(connection)
                val wire = wireMessages(payload)
                assertEquals(2, wire.size)
                assertEquals("system", wire[0]["role"])
                assertEquals(input.systemInstruction + "\n\n" +
                    "请严格只返回一个有效的 JSON 对象，不要使用 Markdown 代码块，也不要添加任何说明文字。" +
                    "请严格匹配以下 JSON Schema：\n" + format.schema, wire[0]["content"])
                assertEquals("user", wire[1]["role"])
                val expected = if (sample.size == 3) {
                    "对方(USER)：今天忙吗\n己方(ASSISTANT)：刚休息\n对方(USER)：那就好"
                } else {
                    "己方(ASSISTANT)：还在看书\n对方(USER)：天气冷\n对方(USER)：记得加衣\n对方(USER)：在吗\n" +
                        "己方(ASSISTANT)：谢谢提醒\n多穿点实在\n对方(USER)：忙吗\n对方(USER)：睡了吗"
                }
                assertEquals(expected, wire[1]["content"])
                assertEquals(sample, input.conversation)
                assertEquals(mapOf("type" to "json_object"), payload["response_format"])
                assertEquals(256, (payload["max_tokens"] as Number).toInt())
                assertEquals(0.4, (payload["temperature"] as Number).toDouble(), 0.0)
                val requestLog = logs.single { it.contains("DeepSeek REQUEST") }
                assertTrue(requestLog.contains("conversationMessages=1 "))
                assertTrue(requestLog.contains("originalConversationMessages=${sample.size} "))
                assertTrue(requestLog.contains("contextEncoding=ROLE_LABELED_SINGLE_USER"))
                assertTrue(requestLog.contains("schemaCopies=1"))
                assertTrue(logs.none { it.contains("刚休息") || it.contains("谢谢提醒") || it.contains("收到") })
            }
        }
    }

    @Test
    fun allUserJsonAndMixedRolePlainTextKeepOriginalRoleArrays() {
        val allUser = listOf(AiModelMessage(AiModelMessage.Role.USER, "你好"),
            AiModelMessage(AiModelMessage.Role.USER, "你好"),
            AiModelMessage(AiModelMessage.Role.USER, "在吗"))
        val mixed = listOf(AiModelMessage(AiModelMessage.Role.USER, "你好"),
            AiModelMessage(AiModelMessage.Role.ASSISTANT, "刚休息"),
            AiModelMessage(AiModelMessage.Role.USER, "在吗"))
        for (input in listOf(request().copy(conversation = allUser),
            request(AiModelResponseFormat.PlainText).copy(conversation = mixed, attemptIndex = 2))) {
            val connection = FakeConnection(URL("https://api.deepseek.com/chat/completions"),
                200, """{"choices":[{"message":{"content":"ok"}}]}""")
            val transport = DeepSeekAiModelTransport(configuration()) { connection }
            val logs = mutableListOf<String>()
            transport.diagnosticLog = { logs.add(it.message) }
            transport.execute(input).getOrThrow()
            val payload = requestPayload(connection)
            val wire = wireMessages(payload)
            assertEquals(4, wire.size)
            assertEquals(input.conversation.map { mapOf(
                "role" to if (it.role == AiModelMessage.Role.USER) "user" else "assistant",
                "content" to it.content
            ) }, wire.drop(1))
            assertEquals(input.responseFormat is AiModelResponseFormat.JsonSchema, payload.containsKey("response_format"))
            if (input.responseFormat == AiModelResponseFormat.PlainText) {
                assertEquals(input.systemInstruction, wire.first()["content"])
            }
            assertTrue(logs.single { it.contains("DeepSeek REQUEST") }.contains("contextEncoding=ROLE_ARRAY"))
        }
    }

    @Test
    fun blankMixedRoleJsonResponseStillFailsWithExistingRetryClassification() {
        val connection = FakeConnection(URL("https://api.deepseek.com/chat/completions"),
            200, """{"choices":[{"message":{"content":"   "},"finish_reason":"stop"}]}""")
        val transport = DeepSeekAiModelTransport(configuration()) { connection }
        val input = request().copy(conversation = listOf(
            AiModelMessage(AiModelMessage.Role.ASSISTANT, "刚休息"),
            AiModelMessage(AiModelMessage.Role.USER, "在吗")
        ))
        val failure = transport.execute(input).exceptionOrNull() as AiModelHttpException
        assertEquals("EMPTY_MODEL_OUTPUT", failure.safeCode)
        assertEquals("BLANK", failure.responseContentState)
        assertTrue(failure.retryable)
        assertEquals(2, wireMessages(requestPayload(connection)).size)
    }

    private fun requestPayload(connection: FakeConnection): Map<*, *> =
        MiniJson.parse(connection.requestBody.toString(StandardCharsets.UTF_8.name())) as Map<*, *>

    private fun wireMessages(payload: Map<*, *>): List<Map<*, *>> =
        (payload["messages"] as List<*>).map { it as Map<*, *> }

    @Test
    fun promptOnlyJsonRecoveryOmitsForcedJsonMode() {
        val connection = FakeConnection(
            URL("https://api.deepseek.com/chat/completions"),
            200,
            """{"choices":[{"message":{"content":"{\"action\":\"REPLY\",\"reason\":\"READY\",\"draft\":\"你好\"}"}}]}"""
        )
        val transport = DeepSeekAiModelTransport(configuration()) { connection }
        transport.execute(request(AiModelResponseFormat.PlainText)).getOrThrow()
        val body = connection.requestBody.toString(StandardCharsets.UTF_8.name())
        assertFalse(body.contains("\"response_format\""))
        assertTrue(body.contains("\"thinking\":{\"type\":\"disabled\"}"))
        assertTrue(body.contains("\"stream\":false"))
    }

    @Test
    fun appendsDeepSeekChatCompletionsPathWithoutAddingV1() {
        var openedUrl: URL? = null
        val transport = DeepSeekAiModelTransport(configuration()) { url ->
            openedUrl = url
            FakeConnection(url, 200, """{"choices":[{"message":{"content":"ok"}}]}""")
        }
        transport.execute(request(AiModelResponseFormat.PlainText)).getOrThrow()
        assertEquals("https://api.deepseek.com/chat/completions", openedUrl?.toString())
    }

    @Test
    fun rejectsConfigurationForAnotherProvider() {
        val config = configuration().copy(provider = AiModelServiceProvider.OPENAI)
        val failure = DeepSeekAiModelTransport(config)
            .execute(request(AiModelResponseFormat.PlainText)).exceptionOrNull()
        assertEquals("AI_MODEL_PROVIDER_MISMATCH", failure?.message)
    }

    @Test
    fun unauthorizedResponseIsSafeAndDoesNotExposeProviderBody() {
        val connection = FakeConnection(
            URL("https://api.deepseek.com/chat/completions"),
            401,
            "provider secret diagnostic"
        )
        val failure = DeepSeekAiModelTransport(configuration()) { connection }
            .execute(request(AiModelResponseFormat.PlainText)).exceptionOrNull()
        assertTrue(failure is AiModelHttpException)
        assertEquals("HTTP_401_UNAUTHORIZED", (failure as AiModelHttpException).safeCode)
        assertFalse(failure.message.orEmpty().contains("provider secret diagnostic"))
    }

    private fun configuration() = AiModelConfiguration(
        provider = AiModelServiceProvider.DEEPSEEK,
        apiBaseUrl = "https://api.deepseek.com",
        modelName = "deepseek-flash",
        apiKey = "deepseek-secret-key",
        requestTimeoutMillis = 5_000L
    )

    private fun request(format: AiModelResponseFormat = AiModelResponseFormat.JsonSchema(
        name = "reply",
        schema = """{"type":"object","properties":{"draft":{"type":"string"}},"required":["draft"]}"""
    )) = AiModelRequest(
        systemInstruction = "Return one JSON object only.",
        conversation = listOf(AiModelMessage(AiModelMessage.Role.USER, "你好")),
        temperature = 0.4,
        maxOutputTokens = 256,
        requestId = "deepseek-request-1",
        responseFormat = format
    )

    
}

class OpenAiCompatibleAiModelTransportTest {
    @Test
    fun postsChatCompletionsWithConfiguredModelAndPersonalizationParameters() {
        val connection = FakeConnection(
            URL("https://api.example.com/v1/chat/completions"),
            200,
            """{"model":"test-model","choices":[{"message":{"content":"{\"action\":\"REPLY\",\"reason\":\"READY\",\"draft\":\"你好\"}"},"finish_reason":"stop"}],"usage":{"prompt_tokens":18,"completion_tokens":9}}"""
        )
        val transport = OpenAiCompatibleAiModelTransport(configuration()) { connection }
        val result = transport.execute(request()).getOrThrow()

        assertEquals("你好".let { "{\"action\":\"REPLY\",\"reason\":\"READY\",\"draft\":\"$it\"}" }, result.text)
        assertEquals("test-model", result.model)
        assertEquals(18, result.usage?.inputTokens)
        assertEquals(9, result.usage?.outputTokens)
        assertEquals("POST", connection.requestMethod)
        assertEquals("Bearer test-secret-key", connection.requestProperties["Authorization"])
        assertEquals("application/json; charset=utf-8", connection.requestProperties["Content-Type"])
        val body = connection.requestBody.toString(StandardCharsets.UTF_8.name())
        assertTrue(body.contains("\"model\":\"test-model\""))
        assertTrue(body.contains("\"temperature\":0.7"))
        assertTrue(body.contains("\"max_completion_tokens\":256"))
        assertTrue(body.contains("\"type\":\"json_schema\""))
        assertTrue(body.contains("\"role\":\"system\""))
        assertTrue(body.contains("\"role\":\"user\""))
        assertFalse(body.contains("test-secret-key"))
    }

    @Test
    fun wireDiagnosticsCaptureRoleArrayAndProtectCredentialInDiagnosticOnly() {
        val connection = FakeConnection(URL("https://api.example.com/v1/chat/completions"), 200,
            """{"choices":[{"message":{"content":"ok"}}]}""")
        val transport = OpenAiCompatibleAiModelTransport(configuration()) { connection }
        val records = mutableListOf<String>()
        transport.wireDiagnostic = { records.add(it) }
        val input = request().copy(attemptIndex = 2, conversation = listOf(
            AiModelMessage(AiModelMessage.Role.USER, "早上好"),
            AiModelMessage(AiModelMessage.Role.ASSISTANT, "你好"),
            AiModelMessage(AiModelMessage.Role.USER, "test-secret-key")))
        transport.execute(input).getOrThrow()
        val decoded = records.map { MiniJson.parse(it) as Map<*, *> }
        assertEquals(listOf("REQUEST_PREPARED", "REQUEST_WRITTEN", "HTTP_RESPONSE"), decoded.map { it["stage"] })
        val prepared = decoded.first()
        val actualPayload = MiniJson.parse(connection.requestBody.toString(StandardCharsets.UTF_8.name())) as Map<*, *>
        val actual = actualPayload["messages"] as List<*>
        val captured = (prepared["messages"] as List<*>).map { it as Map<*, *> }
        assertEquals(listOf("user", "assistant", "user"), captured.map { it["role"] })
        assertEquals(listOf("早上好", "你好", "[API_KEY_REDACTED]"), captured.map { it["content"] })
        assertEquals(true, prepared["additionalDiagnosticRedaction"])
        assertEquals("test-secret-key", (actual.last() as Map<*, *>)["content"])
        assertTrue(records.none { it.contains("test-secret-key") })
        assertEquals(200, (decoded.last()["httpStatus"] as Number).toInt())
    }

    @Test
    fun appendsChatCompletionsPathToBaseUrl() {
        var openedUrl: URL? = null
        val transport = OpenAiCompatibleAiModelTransport(configuration()) { url ->
            openedUrl = url
            FakeConnection(url, 200, """{"choices":[{"message":{"content":"ok"}}]}""")
        }
        transport.execute(request(format = AiModelResponseFormat.PlainText)).getOrThrow()
        assertEquals("https://api.example.com/v1/chat/completions", openedUrl?.toString())
    }

    @Test
    fun doesNotAppendDuplicateChatCompletionsPath() {
        var openedUrl: URL? = null
        val config = configuration().copy(apiBaseUrl = "https://api.example.com/v1/chat/completions")
        val transport = OpenAiCompatibleAiModelTransport(config) { url ->
            openedUrl = url
            FakeConnection(url, 200, """{"choices":[{"message":{"content":"ok"}}]}""")
        }
        transport.execute(request(format = AiModelResponseFormat.PlainText)).getOrThrow()
        assertEquals("https://api.example.com/v1/chat/completions", openedUrl?.toString())
    }

    @Test
    fun convertsUnauthorizedResponseToSafeFailureWithoutProviderBody() {
        val connection = FakeConnection(URL("https://api.example.com/v1/chat/completions"), 401, "secret provider diagnostics")
        val failure = OpenAiCompatibleAiModelTransport(configuration()) { connection }
            .execute(request(format = AiModelResponseFormat.PlainText)).exceptionOrNull()

        assertTrue(failure is AiModelHttpException)
        assertEquals("HTTP_401_UNAUTHORIZED", (failure as AiModelHttpException).safeCode)
        assertFalse(failure.message.orEmpty().contains("secret provider diagnostics"))
    }

    @Test
    fun rateLimitIsMarkedRetryable() {
        val connection = FakeConnection(URL("https://api.example.com/v1/chat/completions"), 429, "ignored")
        val failure = OpenAiCompatibleAiModelTransport(configuration()) { connection }
            .execute(request(format = AiModelResponseFormat.PlainText)).exceptionOrNull()
        assertTrue(failure is AiModelHttpException)
        assertTrue((failure as AiModelHttpException).retryable)
        assertEquals(AiModelCallStage.RESPONSE_STATUS, failure.stage)
        assertEquals(1, connection.disconnectCount)
    }

    @Test
    fun invalidSchemaFailsBeforeOpeningConnection() {
        var factoryCalls = 0
        val transport = OpenAiCompatibleAiModelTransport(configuration()) {
            factoryCalls++
            error("Invalid schema must fail before opening a connection")
        }
        val failure = transport.execute(request(AiModelResponseFormat.JsonSchema(
            name = "reply", schema = "{"
        ))).exceptionOrNull() as AiModelHttpException
        assertEquals(0, factoryCalls)
        assertEquals(AiModelCallStage.REQUEST_ENCODING, failure.stage)
        assertEquals("HTTP_PREPARATION_FAILED", failure.safeCode)
    }

    @Test
    fun failuresDuringWriteReadAndParseReleaseConnection() {
        val url = URL("https://api.example.com/v1/chat/completions")
        val timeout = FakeConnection(url, 200, "", SocketTimeoutException())
        val oversized = FakeConnection(url, 200, "x".repeat(OpenAiCompatibleAiModelTransport.MAX_RESPONSE_BYTES + 1))
        val malformed = FakeConnection(url, 200, "{}")
        for ((connection, stage, code) in listOf(
            Triple(timeout, AiModelCallStage.REQUEST_WRITE, "HTTP_TIMEOUT"),
            Triple(oversized, AiModelCallStage.RESPONSE_READ, "HTTP_RESPONSE_TOO_LARGE"),
            Triple(malformed, AiModelCallStage.RESPONSE_PARSE, "HTTP_RESPONSE_MISSING_CHOICES")
        )) {
            val failure = OpenAiCompatibleAiModelTransport(configuration()) { connection }
                .execute(request(AiModelResponseFormat.PlainText)).exceptionOrNull() as AiModelHttpException
            assertEquals(stage, failure.stage)
            assertEquals(code, failure.safeCode)
            assertEquals(connection === timeout, failure.retryable)
            assertEquals(1, connection.disconnectCount)
        }
    }

    private fun configuration() = AiModelConfiguration(
        apiBaseUrl = "https://api.example.com/v1",
        modelName = "test-model",
        apiKey = "test-secret-key",
        requestTimeoutMillis = 5_000L
    )

    private fun request(format: AiModelResponseFormat = AiModelResponseFormat.JsonSchema(
        name = "reply",
        schema = """{"type":"object","properties":{"draft":{"type":"string"}},"required":["draft"]}"""
    )) = AiModelRequest(
        systemInstruction = "Be helpful.",
        conversation = listOf(
            AiModelMessage(AiModelMessage.Role.USER, "你好"),
            AiModelMessage(AiModelMessage.Role.ASSISTANT, "你好，有什么可以帮你？"),
            AiModelMessage(AiModelMessage.Role.USER, "今天天气怎么样？")
        ),
        temperature = 0.7,
        maxOutputTokens = 256,
        requestId = "request-1",
        responseFormat = format
    )

    
}
