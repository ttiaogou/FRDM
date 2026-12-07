package com.freedom.features.aireply.ai
import com.freedom.features.aireply.receivedgreetings.ReceivedGreetingsTaskController
import com.freedom.features.aireply.receivedgreetings.policy.ReceivedGreetingsPolicy

import com.freedom.features.aireply.PrivateMessagesTraversalTaskExecutor

import com.freedom.features.aireply.shared.read.*
import com.freedom.features.aireply.shared.reply.*
import com.freedom.features.aireply.shared.session.*

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test
import kotlin.test.assertFailsWith
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.features.aireply.domain.message.*
import org.junit.Assert.*
import com.freedom.features.aireply.domain.message.ChatMessage
import com.freedom.features.aireply.domain.message.ChatMessageBatch
import com.freedom.features.aireply.domain.message.ChatMessageDirection
import com.freedom.features.aireply.domain.message.ChatMessageType
import com.freedom.features.aireply.domain.message.DirectionEvidence
import com.freedom.features.aireply.domain.message.MessageContentQuality
import com.freedom.features.aireply.domain.message.MessageReadStatus
import com.freedom.features.conversation.domain.contact.ContactProfile
import com.freedom.features.conversation.domain.message.ConversationMessageInput
import com.freedom.features.conversation.domain.message.MessageStoreResult
import com.freedom.features.conversation.domain.message.StoredConversationMessage
import com.freedom.features.conversation.ports.ConversationRepository
import com.freedom.core.accessibility.api.*
import com.freedom.core.runtime.*
import com.freedom.features.aireply.ports.*
import com.freedom.features.aireply.PrivateMessagesTaskController
import com.freedom.core.runtime.ScheduledTask
import com.freedom.core.runtime.TaskScheduler
import com.freedom.features.aireply.ports.ChatMessagePort
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.aireply.policy.AiReplyPolicyRegistry
import com.freedom.features.aireply.policy.PolicyRegistry
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException

private class Scheduler : TaskScheduler {
    val tasks = mutableListOf<() -> Unit>()
    val delays = mutableListOf<Long>()
    override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
        delays.add(delayMillis); tasks.add(task)
        return ScheduledTask { tasks.remove(task) }
    }
    fun next() = tasks.removeAt(0).invoke()
}

private class Input : ChatDraftInputPort {
    var text = ""
    var failure: ChatDraftInputStatus? = null
    val writes = mutableListOf<Pair<String, String>>()
    val reads = mutableListOf<String>()
    override fun writeDraft(target: ChatDraftInputTarget, expectedText: String, text: String): ChatDraftInputResult {
        if (failure != null) return ChatDraftInputResult(failure!!)
        if (this.text != expectedText) return ChatDraftInputResult(ChatDraftInputStatus.INPUT_NOT_EMPTY)
        writes.add(expectedText to text); this.text = text
        return ChatDraftInputResult(ChatDraftInputStatus.WRITTEN)
    }
    override fun verifyDraft(target: ChatDraftInputTarget, text: String): ChatDraftInputResult {
        reads.add(text)
        return ChatDraftInputResult(failure ?: if (this.text == text) ChatDraftInputStatus.VERIFIED else ChatDraftInputStatus.TEXT_MISMATCH)
    }
}

private class Send : ChatDraftSendPort {
    var calls = 0
    override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
        calls++
        return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
    }
}

class AiDecisionGatewayContractTest {
    private val context = ConversationContext(
        contactId = "verified-contact",
        conversationId = "conversation",
        messages = listOf(AiModelMessage(AiModelMessage.Role.USER, "private test message")),
        insertedCount = 0,
        duplicateCount = 0,
        rejectedCount = 0,
        hasVerifiedIncoming = true,
        currentWindowDraft = true
    )

    private fun request(
        taskId: String = "AI_REPLY_RECEIVED_GREETINGS",
        requestId: String = "request-1"
    ) = ModelDecisionRequest(
        taskId = taskId,
        requestId = requestId,
        context = context,
        constraints = ModelDecisionConstraints(
            contextScope = ModelContextScope.CURRENT_WINDOW_ONLY,
            contactIdentityVerified = true,
            cooldownActive = false
        ),
        outputContract = ModelOutputContract(
            name = "ai_reply_decision",
            jsonSchema = """{"type":"object"}"""
        )
    )

    @Test fun rejectsMissingTaskAndRequestIdentity() {
        assertFailsWith<IllegalArgumentException> { request(taskId = "") }
        assertFailsWith<IllegalArgumentException> { request(requestId = "  ".trim()) }
    }

    @Test fun keepsProviderResponseModeSeparateFromStrictLocalSchema() {
        val recovered = request().copy(responseMode = ModelResponseMode.PROMPT_ONLY_JSON)
        assertEquals(ModelResponseMode.PROMPT_ONLY_JSON, recovered.responseMode)
        assertEquals("ai_reply_decision", recovered.outputContract.name)
        assertEquals(true, recovered.outputContract.strict)
        assertFailsWith<IllegalArgumentException> {
            ModelOutputContract("ai_reply_decision", """{"type":"object"}""", strict = false)
        }
    }

    @Test fun doesNotExposeChatTextOrIdentifiersViaDebugFormatting() {
        val formatted = request().toString()
        assertFalse(formatted.contains("private test message"))
        assertFalse(formatted.contains("request-1"))
        assertFalse(formatted.contains("verified-contact"))
        assertFalse(formatted.contains("AI_REPLY_RECEIVED_GREETINGS"))
    }

    @Test fun reusesExistingSeparatedDecisionAndExecutionOutcomes() {
        val reply = AiReplyEvaluation.Model(AiReplyDecision(AiReplyAction.REPLY, "SAFE", "你好"))
        val technicalFailure = AiReplyEvaluation.Execution(AiReplyExecutionStatus.MODEL_CALL_FAILED)
        val gateway = object : AiDecisionGateway {
            override fun decide(request: ModelDecisionRequest): ModelDecisionOutcome =
                if (request.responseMode == ModelResponseMode.STRICT_JSON) reply else technicalFailure
        }
        assertSame(reply, gateway.decide(request()))
        assertSame(
            technicalFailure,
            gateway.decide(request().copy(responseMode = ModelResponseMode.PROMPT_ONLY_JSON))
        )
    }
}

class AiModelConfigurationTest {
    @Test fun defaultConfigurationUsesRequestContractDefaultsAndDeepSeekPresets() {
        val configuration = AiModelConfiguration()
        assertEquals(AiModelServiceProvider.DEEPSEEK, configuration.provider)
        assertEquals("https://api.deepseek.com", configuration.apiBaseUrl)
        assertEquals("deepseek-flash", configuration.modelName)
        assertEquals(0.3, configuration.temperature, 0.0)
        assertEquals(256, configuration.maxOutputTokens)
        assertEquals(30_000L, configuration.requestTimeoutMillis)
        assertFalse(configuration.isReadyForCloudProvider)
    }

    @Test fun completeHttpsConfigurationIsReady() {
        val configuration = AiModelConfiguration(
            apiBaseUrl = "https://api.example.com/v1/",
            modelName = "example-model",
            apiKey = "secret-key"
        )
        assertTrue(configuration.isReadyForCloudProvider)
        assertEquals("https://api.example.com/v1", configuration.normalized().apiBaseUrl)
    }

    @Test fun nonHttpsEndpointIsRejected() {
        val configuration = AiModelConfiguration(
            apiBaseUrl = "http://api.example.com/v1",
            modelName = "example-model",
            apiKey = "secret-key"
        )
        assertTrue(configuration.validationError()?.contains("HTTPS") == true)
        assertFalse(configuration.isReadyForCloudProvider)
    }

    @Test fun endpointWithEmbeddedCredentialsOrQueryIsRejected() {
        val userInfo = AiModelConfiguration(apiBaseUrl = "https://user:pass@example.com/v1")
        val query = AiModelConfiguration(apiBaseUrl = "https://example.com/v1?token=secret")
        assertTrue(userInfo.validationError() != null)
        assertTrue(query.validationError() != null)
    }

    @Test fun rejectsOutOfRangeGenerationParameters() {
        assertThrows(IllegalArgumentException::class.java) { AiModelConfiguration(temperature = 2.1) }
        assertThrows(IllegalArgumentException::class.java) { AiModelConfiguration(maxOutputTokens = 0) }
        assertThrows(IllegalArgumentException::class.java) { AiModelConfiguration(requestTimeoutMillis = 500L) }
    }

    @Test fun apiKeyIsRedactedFromToString() {
        val configuration = AiModelConfiguration(apiKey = "highly-sensitive-api-key")
        assertFalse(configuration.toString().contains("highly-sensitive-api-key"))
        assertTrue(configuration.toString().contains("[REDACTED]"))
    }
    @Test fun configurationToStringNeverRevealsCustomModelNameOrCredentials() {
        val secretModel = "custom-model_internal-customer-credential_12345"
        val apiKey = "secret-api-key-for-configuration-test"
        val endpoint = "https://private-gateway.example.org/v1"
        val configuration = AiModelConfiguration(
            provider = AiModelServiceProvider.CUSTOM_OPENAI_COMPAT,
            apiBaseUrl = endpoint,
            modelName = secretModel,
            apiKey = apiKey
        )

        val log = configuration.toString()
        assertFalse(log.contains(secretModel))
        assertFalse(log.contains(apiKey))
        assertFalse(log.contains(endpoint))
        assertTrue(log.contains("modelName=[CONFIGURED]"))
        assertTrue(log.contains("apiBaseUrl=[CONFIGURED]"))
        assertTrue(log.contains("apiKey=[REDACTED]"))
        assertEquals(secretModel, configuration.modelName)
        assertEquals(apiKey, configuration.apiKey)
        assertTrue(configuration.isReadyForCloudProvider)
        assertEquals(secretModel, configuration.normalized().modelName)
        assertEquals(apiKey, configuration.normalized().apiKey)
    }

    @Test fun emptyModelConfigurationToStringStatesAreAccurate() {
        val configuration = AiModelConfiguration(
            provider = AiModelServiceProvider.CUSTOM_OPENAI_COMPAT,
            apiBaseUrl = "",
            modelName = "",
            apiKey = ""
        )
        val log = configuration.toString()
        assertTrue(log.contains("modelName=[EMPTY]"))
        assertTrue(log.contains("apiBaseUrl=[EMPTY]"))
        assertTrue(log.contains("apiKey=[REDACTED]"))
        assertFalse(configuration.isReadyForCloudProvider)
    }

    @Test fun providerCatalogContainsSelectableOpenAiAndDeepSeekModels() {
        assertTrue(AiModelServiceProvider.OPENAI.modelOptions.any { it.id == "gpt-6.1-sol" })
        assertTrue(AiModelServiceProvider.OPENAI.modelOptions.any { it.id == "gpt-6.1-terra" })
        assertTrue(AiModelServiceProvider.DEEPSEEK.modelOptions.any { it.id == "deepseek-flash" })
        assertTrue(AiModelServiceProvider.DEEPSEEK.modelOptions.any { it.id == "deepseek-v4-pro" })
    }

    @Test fun legacyEndpointDetectionPreservesCustomOpenAiCompatibleProviders() {
        assertEquals(
            AiModelServiceProvider.DEEPSEEK,
            AiModelServiceProvider.fromLegacyBaseUrl("https://api.deepseek.com")
        )
        assertEquals(
            AiModelServiceProvider.CUSTOM_OPENAI_COMPAT,
            AiModelServiceProvider.fromLegacyBaseUrl("https://gateway.example.com/v1")
        )
    }

}

class AiModelProviderTest {
    private val grantedConsent = AiModelCloudConsent { true }
    private val deniedConsent = AiModelCloudConsent { false }

    @Test fun transportProviderAnnotatesProviderAndModel() {
        val provider = TransportBackedAiModelProvider("test-provider", "test-model", object : AiModelTransport {
            override fun execute(request: AiModelRequest) = Result.success(
                AiModelResult("{\"action\":\"WAIT\",\"reason\":\"TEST\",\"draft\":null}", "transport", "transport-model")
            )
        }, grantedConsent)
        val result = provider.generate(AiModelRequest("instruction", listOf(AiModelMessage(AiModelMessage.Role.USER, "hello")), requestId = "r"))
        assertEquals("test-provider", result.provider)
        assertEquals("test-model", result.model)
    }

    @Test fun outboundTransportIsBlockedWithoutConsent() {
        var transportCalled = false
        val provider = TransportBackedAiModelProvider("p", "m", object : AiModelTransport {
            override fun execute(request: AiModelRequest): Result<AiModelResult> {
                transportCalled = true
                return Result.success(AiModelResult("{}", "p", "m"))
            }
        }, deniedConsent)
        assertThrows(IllegalStateException::class.java) {
            provider.generate(AiModelRequest("instruction", listOf(AiModelMessage(AiModelMessage.Role.USER, "hello")), requestId = "r"))
        }
        assertEquals(false, transportCalled)
    }

    @Test fun transportReceivesRedactedConversationContent() {
        var outboundText = ""
        val provider = TransportBackedAiModelProvider("p", "m", object : AiModelTransport {
            override fun execute(request: AiModelRequest): Result<AiModelResult> {
                outboundText = request.conversation.single().content
                return Result.success(AiModelResult("{}", "p", "m"))
            }
        }, grantedConsent)
        provider.generate(
            AiModelRequest("instruction", listOf(AiModelMessage(AiModelMessage.Role.USER, "联系电话 13800138000")), requestId = "r")
        )
        assertEquals(false, outboundText.contains("13800138000"))
        assertEquals(true, outboundText.contains("[手机号已脱敏]"))
    }

    @Test fun emptyModelOutputIsRejected() {
        val provider = TransportBackedAiModelProvider("p", "m", object : AiModelTransport {
            override fun execute(request: AiModelRequest) = Result.success(AiModelResult(" ", "p", "m"))
        }, grantedConsent)
        val failure = assertThrows(IllegalArgumentException::class.java) {
            provider.generate(AiModelRequest("instruction", listOf(AiModelMessage(AiModelMessage.Role.USER, "hello")), requestId = "r"))
        }
        val diagnostic = AiModelCallDiagnostics.from(failure)
        assertEquals("EMPTY_MODEL_OUTPUT", diagnostic.safeCode)
        assertEquals("BLANK", diagnostic.responseContentState)
        assertTrue(diagnostic.retryable == true)
    }
}

class AiReplyDecisionEngineTest {

    private val grantedConsent = AiModelCloudConsent { true }

    private fun context(content: String = "你好") = ConversationContext(
        contactId = "c1", conversationId = "v1",
        messages = listOf(AiModelMessage(AiModelMessage.Role.USER, content)),
        insertedCount = 1, duplicateCount = 0, rejectedCount = 0, hasVerifiedIncoming = true
    )

    @Test fun unverifiedIdentityRequiresHumanReview() {
        val provider = SharedDecisionTestProvider(replyJson("你好"))
        val engine = AiReplyDecisionEngine(provider, grantedConsent)
        val result = engine.decide(AiReplyDecisionInput(context(), contactIdentityVerified = false, requestId = "r1"))
        assertEquals(AiReplyExecutionStatus.IDENTITY_RETRYABLE, execution(result).status)
        assertEquals(0, provider.callCount)
    }



    @Test fun strictJsonReplyProducesDraftAndRequestsJsonSchema() {
        val provider = SharedDecisionTestProvider(replyJson("你好，很高兴认识你"))
        val engine = AiReplyDecisionEngine(provider, grantedConsent)
        val result = engine.decide(AiReplyDecisionInput(context(), contactIdentityVerified = true, requestId = "r3"))
        assertEquals(AiReplyAction.REPLY, model(result).action)
        assertEquals("你好，很高兴认识你", model(result).draft)
        val responseFormat = provider.lastRequest?.responseFormat as AiModelResponseFormat.JsonSchema
        assertTrue(responseFormat.strict)
        assertTrue(responseFormat.schema.contains("additionalProperties"))
        assertTrue(responseFormat.schema.contains("REPLY"))
    }

    @Test fun promptOnlyJsonRecoveryPreservesSchemaAndStrictLocalParsing() {
        val provider = SharedDecisionTestProvider(replyJson("你好"))
        val result = AiReplyDecisionEngine(provider, grantedConsent).decide(
            AiReplyDecisionInput(context(), contactIdentityVerified = true, requestId = "prompt-only",
                promptOnlyJsonSchema = true)
        )
        assertEquals(AiReplyAction.REPLY, model(result).action)
        val request = provider.lastRequest!!
        assertEquals(AiModelResponseFormat.PlainText, request.responseFormat)
        assertTrue(request.systemInstruction.contains("只返回一个有效的 JSON 对象"))
        assertTrue(request.systemInstruction.contains("\"reasonDetail\""))
        assertTrue(request.systemInstruction.contains("additionalProperties"))
        assertTrue(request.systemInstruction.contains("性暗示、低俗内容优先转移话题，禁止不回应"))
    }

    @Test fun simpleJsonDelegatesSchemaToProviderTransportOnlyOnce() {
        val provider = SharedDecisionTestProvider(replyJson("你好"))
        AiReplyDecisionEngine(provider, grantedConsent).decide(
            AiReplyDecisionInput(
                context(), contactIdentityVerified = true, requestId = "simple-json",
                responseMode = ModelResponseMode.SIMPLE_JSON
            )
        )
        val request = provider.lastRequest!!
        val schema = (request.responseFormat as AiModelResponseFormat.JsonSchema).schema
        assertFalse(request.systemInstruction.contains(schema))
    }

    @Test fun promptOnlyJsonRecoveryRejectsNonJsonAndDoesNotTurnItIntoDraft() {
        val provider = SharedDecisionTestProvider("你好")
        val result = AiReplyDecisionEngine(provider, grantedConsent).decide(
            AiReplyDecisionInput(context(), contactIdentityVerified = true, requestId = "prompt-only-bad",
                promptOnlyJsonSchema = true)
        )
        assertEquals(AiReplyExecutionStatus.MODEL_OUTPUT_INVALID, execution(result).status)
        assertEquals(AiModelResponseFormat.PlainText, provider.lastRequest?.responseFormat)
    }

    @Test fun localSafetyBlocksSensitiveDraftWithoutBlockingOrdinaryDigits() {
        val safe = AiReplyDecisionEngine(SharedDecisionTestProvider(replyJson("123456")), grantedConsent).decide(
            AiReplyDecisionInput(context(), true, requestId = "safe-digits")
        )
        assertEquals(AiReplyAction.REPLY, model(safe).action)

        val blocked = AiReplyDecisionEngine(SharedDecisionTestProvider(replyJson("请把验证码发给我")), grantedConsent).decide(
            AiReplyDecisionInput(context(), true, requestId = "unsafe-draft")
        )
        assertEquals(AiReplyAction.WAIT, model(blocked).action)
        assertEquals("LOCAL_SAFETY_BLOCK", model(blocked).reason)
    }

    @Test fun defaultPersonalizationUsesDailyChatGenerationPresets() {
        val provider = SharedDecisionTestProvider(replyJson("收到"))
        AiReplyDecisionEngine(provider, grantedConsent).decide(
            AiReplyDecisionInput(context(), contactIdentityVerified = true, requestId = "r-default-personalization")
        )

        val request = provider.lastRequest!!
        assertEquals(0.4, request.temperature, 0.0)
        assertEquals(256, request.maxOutputTokens)
        assertTrue(request.systemInstruction.contains("轻微、克制的暧昧和试探感"))
        assertTrue(request.systemInstruction.contains("回复长度：短点保持口语化，尽量用最少的文字。"))
        assertTrue(request.systemInstruction.contains("根据语境自然表达关心或积极态度"))
        assertTrue(request.systemInstruction.contains("偶尔加入轻松幽默"))
    }

    @Test fun personalizationChangesProviderNeutralInstructionsWithoutChangingGenerationParameters() {
        val provider = SharedDecisionTestProvider(replyJson("收到"))
        val personalization = AiReplyPersonalization(
            personalityStyle = PersonalityStyle.GENTLE_HEALING,
            languageStyle = LanguageStyle.CONCISE,
            replyLength = ReplyLength.DETAILED,
            emotionExpression = EmotionExpression.HIGHLY_EMPATHETIC,
            humorLevel = HumorLevel.SERIOUS,
            interactionLevel = InteractionLevel.ASK_QUESTIONS,
            customInstructions = "不要刻意讨好我。"
        )

        AiReplyDecisionEngine(provider, grantedConsent).decide(
            AiReplyDecisionInput(
                context = context(),
                contactIdentityVerified = true,
                requestId = "r-personalization",
                personalization = personalization
            )
        )

        val request = provider.lastRequest!!
        assertEquals(AiReplyDecisionEngine.DEFAULT_TEMPERATURE, request.temperature, 0.0)
        assertEquals(AiReplyDecisionEngine.DEFAULT_MAX_OUTPUT_TOKENS, request.maxOutputTokens)
        assertTrue(request.systemInstruction.contains("表达温和、耐心、有安抚感"))
        assertTrue(request.systemInstruction.contains("减少铺垫和重复"))
        assertTrue(request.systemInstruction.contains("充分解释"))
        assertTrue(request.systemInstruction.contains("以有同理心的方式回应"))
        assertTrue(request.systemInstruction.contains("保持严肃、认真"))
        assertTrue(request.systemInstruction.contains("提出简短、相关的问题"))
        assertTrue(request.systemInstruction.contains("不要刻意讨好我。"))
    }

    @Test fun baseInstructionDoesNotCarryStructuredOutputRules() {
        val instruction = AiReplyDecisionEngine.DEFAULT_SYSTEM_INSTRUCTION
        assertFalse(instruction.contains("reasonDetail"))
        assertFalse(instruction.contains("JSON Schema"))
        assertFalse(instruction.contains("\\n"))
    }

    @Test fun jsonEscapedNewlineParsesIntoSeparateMessages() {
        val provider = SharedDecisionTestProvider("""{"action":"REPLY","reason":"GREETING","draft":"第一条\n第二条"}""")
        val result = AiReplyDecisionEngine(provider, grantedConsent).decide(
            AiReplyDecisionInput(context(), contactIdentityVerified = true, requestId = "r-newline")
        )
        assertEquals(AiReplyAction.REPLY, model(result).action)
        assertEquals("第一条\n第二条", model(result).draft)
        assertEquals(listOf("第一条", "第二条"), ReplyMessageSegments.split(model(result).draft!!))
    }

    @Test fun systemInstructionDoesNotRequireFalseClaimsAboutAiIdentity() {
        val instruction = AiReplyDecisionEngine.DEFAULT_SYSTEM_INSTRUCTION
        assertTrue(instruction.contains("如果对方询问你是否为人工智能，必须如实回答"))
    }

    @Test fun personalIdentifiersAreRedactedBeforeProviderCall() {
        val provider = SharedDecisionTestProvider(replyJson("收到"))
        val engine = AiReplyDecisionEngine(provider, grantedConsent)
        engine.decide(
            AiReplyDecisionInput(
                context("电话 13800138000，邮箱 test@example.com，证件 11010519491231002X"),
                contactIdentityVerified = true,
                requestId = "r4"
            )
        )
        val sentContent = provider.lastRequest!!.conversation.single().content
        assertFalse(sentContent.contains("13800138000"))
        assertFalse(sentContent.contains("test@example.com"))
        assertFalse(sentContent.contains("11010519491231002X"))
        assertTrue(sentContent.contains("[手机号已脱敏]"))
        assertTrue(sentContent.contains("[邮箱已脱敏]"))
        assertTrue(sentContent.contains("[身份证号已脱敏]"))
    }

    @Test fun invalidModelProtocolRequiresHumanReview() {
        val provider = SharedDecisionTestProvider("Sure, I can help.")
        val result = AiReplyDecisionEngine(provider, grantedConsent).decide(
            AiReplyDecisionInput(context(), contactIdentityVerified = true, requestId = "r5")
        )
        assertEquals(AiReplyExecutionStatus.MODEL_OUTPUT_INVALID, execution(result).status)
        assertEquals("MODEL_OUTPUT_SCHEMA_INVALID", execution(result).status.reasonCode)
    }



    @Test fun nonReplyActionMustHaveNullDraft() {
        val output = """{"action":"WAIT","reason":"NOT_READY","draft":"please wait"}"""
        val result = AiReplyDecisionEngine(SharedDecisionTestProvider(output), grantedConsent).decide(
            AiReplyDecisionInput(context(), contactIdentityVerified = true, requestId = "r7")
        )
        assertEquals(AiReplyExecutionStatus.MODEL_OUTPUT_INVALID, execution(result).status)
    }

    @Test fun replyDraftOverConfiguredLimitIsRejectedRatherThanTruncated() {
        val provider = SharedDecisionTestProvider(replyJson("12345"))
        val result = AiReplyDecisionEngine(provider, grantedConsent, maxDraftChars = 4).decide(
            AiReplyDecisionInput(context(), contactIdentityVerified = true, requestId = "r8")
        )
        assertEquals(AiReplyExecutionStatus.MODEL_OUTPUT_INVALID, execution(result).status)
        assertTrue(result is AiReplyEvaluation.Execution)
    }

    @Test fun removedReviewGateDoesNotOverrideModel() {
        val provider = SharedDecisionTestProvider(replyJson("hi"))
        val result = AiReplyDecisionEngine(provider, grantedConsent).decide(
            AiReplyDecisionInput(context(), true, requestId = "r9")
        )
        assertEquals(AiReplyAction.REPLY, model(result).action)
        assertEquals("hi", model(result).draft)
        assertEquals(1, provider.callCount)
    }

    @Test fun highConsequenceWaitPreservesDetailedModelExplanationAndMetadata() {
        val provider = object : AiModelProvider {
            override fun generate(request: AiModelRequest) = AiModelResult(
                """{"action":"WAIT","reason":"FINANCIAL_TRANSACTION_REVIEW","reasonDetail":"涉及转账或借贷等高后果事项，停止自动发送。","draft":null}""",
                "fake", "test", TokenUsage(40, 30), "stop")
        }
        val result = AiReplyDecisionEngine(provider, grantedConsent).decide(
            AiReplyDecisionInput(context(), true, requestId = "detailed"))
        assertEquals(AiReplyAction.WAIT, model(result).action)
        assertTrue(model(result).reasonDetail!!.contains("涉及转账或借贷等高后果事项"))
        assertEquals("stop", model(result).finishReason)
        assertEquals(30, model(result).usage?.outputTokens)
        assertNull(model(result).draft)
    }

    @Test fun explanationIsRequiredBySchemaAndMalformedExplanationIsRejected() {
        val provider = SharedDecisionTestProvider(replyJson("你好"))
        AiReplyDecisionEngine(provider, grantedConsent).decide(AiReplyDecisionInput(context(), true, requestId = "schema-detail"))
        val schema = (provider.lastRequest!!.responseFormat as AiModelResponseFormat.JsonSchema).schema
        assertTrue(schema.contains("\"required\": [\"action\", \"reason\", \"reasonDetail\", \"draft\"]"))
        for (detail in listOf("null", "\"\"", "\"${"x".repeat(1001)}\"")) {
            val output = """{"action":"WAIT","reason":"AMBIGUOUS","reasonDetail":$detail,"draft":null}"""
            val result = AiReplyDecisionEngine(SharedDecisionTestProvider(output), grantedConsent).decide(
                AiReplyDecisionInput(context(), true, requestId = "bad-detail"))
            assertEquals("MODEL_OUTPUT_SCHEMA_INVALID", execution(result).status.reasonCode)
        }
    }


    @Test fun safeAmbiguousInputCanYieldLowCommitmentClarification() {
        val provider = SharedDecisionTestProvider(replyJson("你说的是哪件事呀？"))
        val outcome = AiReplyDecisionEngine(provider, grantedConsent).decide(
            AiReplyDecisionInput(context("这个"), true, requestId = "safe-ambiguous")
        )
        assertEquals(AiReplyAction.REPLY, model(outcome).action)
        assertEquals("你说的是哪件事呀？", model(outcome).draft)
        assertTrue(provider.lastRequest!!.systemInstruction.contains("根据上下文选择最值得回应的内容"))
    }

    @Test fun parserDiagnosticReasonsDoNotChangeValidationOrDraft() {
        val cases = listOf(
            "not-json" to AiReplyOutputInvalidReason.JSON_SYNTAX_INVALID,
            """{"action":"REPLY","reason":"OK"}""" to AiReplyOutputInvalidReason.JSON_REQUIRED_FIELD_MISSING,
            """{"action":"REPLY","reason":"OK","draft":"hi","extra":"value"}""" to AiReplyOutputInvalidReason.JSON_SCHEMA_MISMATCH,
            """{"action":"UNKNOWN","reason":"OK","draft":"hi"}""" to AiReplyOutputInvalidReason.JSON_ACTION_INVALID,
            """{"action":"REPLY","reason":"invalid reason","draft":"hi"}""" to AiReplyOutputInvalidReason.JSON_REASON_INVALID,
            """{"action":"REPLY","reason":"OK","draft":null}""" to AiReplyOutputInvalidReason.JSON_DRAFT_EMPTY,
            """{"action":"REPLY","reason":"OK","draft":" hello "}""" to AiReplyOutputInvalidReason.JSON_DRAFT_INVALID,
            """{"action":"WAIT","reason":"OK","reasonDetail":"","draft":null}""" to AiReplyOutputInvalidReason.JSON_REASON_DETAIL_INVALID
        )
        for ((output, expected) in cases) {
            val rejected = execution(AiReplyDecisionEngine(SharedDecisionTestProvider(output), grantedConsent).decide(
                AiReplyDecisionInput(context(), true, requestId = "invalid-output")))
            assertEquals(AiReplyExecutionStatus.MODEL_OUTPUT_INVALID, rejected.status)
            assertEquals(expected, rejected.outputInvalidReason)
            assertEquals("PRESENT", rejected.outputContentState)
        }
        val tooLong = AiReplyDecisionEngine(SharedDecisionTestProvider(replyJson("12345")), grantedConsent, maxDraftChars = 4)
            .decide(AiReplyDecisionInput(context(), true, requestId = "too-long"))
        assertEquals(AiReplyOutputInvalidReason.JSON_DRAFT_TOO_LONG, execution(tooLong).outputInvalidReason)

        // Preserve existing compatibility: reasonDetail may be absent in locally accepted responses.
        val accepted = AiReplyDecisionEngine(SharedDecisionTestProvider(replyJson("你好")), grantedConsent).decide(
            AiReplyDecisionInput(context(), true, requestId = "legacy-detail"))
        assertEquals(AiReplyAction.REPLY, model(accepted).action)
        assertNull(model(accepted).reasonDetail)
    }

    @Test fun directProviderBlankOutputRetainsEmptyStatusAndAddsContentState() {
        val rejected = execution(AiReplyDecisionEngine(SharedDecisionTestProvider("  "), grantedConsent).decide(
            AiReplyDecisionInput(context(), true, requestId = "direct-empty")))
        assertEquals(AiReplyExecutionStatus.MODEL_EMPTY_OUTPUT, rejected.status)
        assertEquals("BLANK", rejected.outputContentState)
    }

    private fun model(result: AiReplyEvaluation): AiReplyDecision =
        (result as AiReplyEvaluation.Model).decision

    private fun execution(result: AiReplyEvaluation): AiReplyEvaluation.Execution =
        result as AiReplyEvaluation.Execution

    @Test fun programFailureNeverMasqueradesAsModelWait() {
        val provider = object : AiModelProvider {
            override fun generate(request: AiModelRequest): AiModelResult =
                error("temporary transport failure")
        }
        val outcome = AiReplyDecisionEngine(provider, grantedConsent).decide(
            AiReplyDecisionInput(context(), true, requestId = "technical")
        )
        val technical = execution(outcome)
        assertEquals(AiReplyExecutionStatus.MODEL_CALL_FAILED, technical.status)
        assertNotNull(technical.callDiagnostics)
    }

    @Test fun modelWaitReasonCannotSelectProgramFailureStatus() {
        val provider = SharedDecisionTestProvider(
            """{"action":"WAIT","reason":"MODEL_CALL_FAILED","reasonDetail":"涉及资金转账，需要人工确认。","draft":null}"""
        )
        val outcome = AiReplyDecisionEngine(provider, grantedConsent).decide(
            AiReplyDecisionInput(context(), true, requestId = "model-wait")
        )
        assertEquals(AiReplyAction.WAIT, model(outcome).action)
        assertEquals("MODEL_CALL_FAILED", model(outcome).reason)
        assertEquals(1, provider.callCount)
    }

    @Test fun consentRevokedDuringProviderCallIsProgramConsentStatus() {
        val provider = object : AiModelProvider {
            override fun generate(request: AiModelRequest): AiModelResult =
                error("Cloud model processing consent has not been granted")
        }
        val outcome = AiReplyDecisionEngine(provider, grantedConsent).decide(
            AiReplyDecisionInput(context(), true, requestId = "revoked")
        )
        assertEquals(AiReplyExecutionStatus.CLOUD_CONSENT_REQUIRED, execution(outcome).status)
    }

    private fun replyJson(draft: String) =
        """{"action":"REPLY","reason":"GREETING","draft":"${draft.replace("\\", "\\\\").replace("\"", "\\\"")}"}"""

    @Test fun finalOutboundGateSanitizesDirectMixedContextsBeforeModelCall() {
        val provider = SharedDecisionTestProvider(replyJson("你好"))
        val context = context().copy(messages = listOf(
            AiModelMessage(AiModelMessage.Role.USER, "早上好😊"),
            AiModelMessage(AiModelMessage.Role.ASSISTANT, "昨天见"),
            AiModelMessage(AiModelMessage.Role.USER, "在吗[表情/图形未识别]"),
            AiModelMessage(AiModelMessage.Role.USER, "今晚有空吗")
        ))
        AiReplyDecisionEngine(provider, grantedConsent).decide(
            AiReplyDecisionInput(context, true, requestId = "p3-final-safe")
        )
        assertEquals(1, provider.callCount)
        assertEquals(listOf("早上好", "昨天见", "今晚有空吗"),
            provider.lastRequest!!.conversation.map { it.content })
    }



    @Test fun finalOutboundGateRejectsOnlyOutgoingHistoryAfterFiltering() {
        val provider = SharedDecisionTestProvider(replyJson("你好"))
        val context = context().copy(messages = listOf(
            AiModelMessage(AiModelMessage.Role.USER, "😊"),
            AiModelMessage(AiModelMessage.Role.ASSISTANT, "你好呀")
        ))
        val result = AiReplyDecisionEngine(provider, grantedConsent).decide(
            AiReplyDecisionInput(context, true, requestId = "p3-no-user")
        )
        assertEquals(AiReplyExecutionStatus.MESSAGE_EVIDENCE_UNAVAILABLE, execution(result).status)
        assertEquals(0, provider.callCount)
    }


}

class AiReplyPersonalizationTest {
    @Test
    fun dailyChatDefaultsUseTheNewProviderNeutralPreferences() {
        val preferences = AiReplyPersonalization()

        assertEquals(PersonalityStyle.FLIRTATIOUS_PROBING, preferences.personalityStyle)
        assertEquals(LanguageStyle.CASUAL, preferences.languageStyle)
        assertEquals(ReplyLength.MINIMAL, preferences.replyLength)
        assertEquals(EmotionExpression.NATURAL_MODERATE, preferences.emotionExpression)
        assertEquals(HumorLevel.OCCASIONAL, preferences.humorLevel)
        assertEquals(InteractionLevel.MODERATE, preferences.interactionLevel)
        assertEquals("", preferences.customInstructions)
    }

    @Test
    fun availableLabelsMatchAllRequestedChoices() {
        assertEquals(
            listOf("暧昧试探", "亲切友好", "温柔治愈", "活泼可爱", "幽默风趣", "细腻敏感"),
            enumValues<PersonalityStyle>().map { it.displayName }
        )
        assertEquals(
            listOf("日常口语", "正式得体", "简洁直接", "知性优雅", "网络流行语"),
            enumValues<LanguageStyle>().map { it.displayName }
        )
        assertEquals(
            listOf("极简", "简短", "适中", "详细"),
            enumValues<ReplyLength>().map { it.displayName }
        )
        assertEquals(
            listOf("克制冷静", "自然舒适", "情绪丰富", "热情积极", "高度共情"),
            enumValues<EmotionExpression>().map { it.displayName }
        )
        assertEquals(
            listOf("严肃认真", "偶尔幽默", "适当玩梗", "幽默风趣", "经常调侃"),
            enumValues<HumorLevel>().map { it.displayName }
        )
        assertEquals(
            listOf("只回答，不主动延伸", "适当互动", "主动提出问题", "主动延伸话题、提供建议"),
            enumValues<InteractionLevel>().map { it.displayName }
        )
    }

    @Test
    fun allPreferencesBecomePlainLanguageInstructionsForAnyProviderAdapter() {
        val prompt = AiReplyPersonalization(
            personalityStyle = PersonalityStyle.FLIRTATIOUS_PROBING,
            languageStyle = LanguageStyle.INTELLECTUAL,
            replyLength = ReplyLength.DETAILED,
            emotionExpression = EmotionExpression.HIGHLY_EMPATHETIC,
            humorLevel = HumorLevel.LIGHT_WORDPLAY,
            interactionLevel = InteractionLevel.EXTEND_AND_SUGGEST,
            customInstructions = "不要频繁使用表情符号。\n不要每次回答都反问我。"
        ).systemPromptInstructions()

        assertTrue(prompt.contains("暧昧和试探感"))
        assertTrue(prompt.contains("知性优雅"))
        assertTrue(prompt.contains("充分解释"))
        assertTrue(prompt.contains("有同理心"))
        assertTrue(prompt.contains("文字趣味"))
        assertTrue(prompt.contains("可行建议"))
        assertTrue(prompt.contains("不要频繁使用表情符号。"))
        assertTrue(prompt.contains("不得覆盖任务要求、事实准确性或安全规则"))
        assertFalse(prompt.contains("temperature"))
        assertFalse(prompt.contains("maxOutputTokens"))
    }

    @Test
    fun customInstructionsAreNormalizedAndLengthValidated() {
        val normalized = AiReplyPersonalization(
            customInstructions = "  不要刻意讨好我。\u0000\n可以偶尔开玩笑。  "
        ).normalized()
        assertEquals("不要刻意讨好我。\n可以偶尔开玩笑。", normalized.customInstructions)
        assertNull(normalized.validationError())

        val tooLong = AiReplyPersonalization(
            customInstructions = "x".repeat(AiReplyPersonalization.MAX_CUSTOM_INSTRUCTION_LENGTH + 1)
        )
        assertNotNull(tooLong.validationError())
    }
}

class AiSafeConversationTextTest {
    private val line = OcrContentRect(1, 2, 80, 25)

    @Test fun oldVisualMarkersAreNeverWashedIntoVerifiedHistory() {
        OcrUncertaintyMarkers.all.forEach { marker ->
            assertNull(AiSafeConversationText.legacy("你好${marker}还没睡吗"))
            assertNull(AiSafeConversationText.legacy("${marker} 在吗a"))
        }
    }

    @Test fun unicodeEmojiIsRemovedWithoutDiscardingIndependentText() {
        assertEquals("你好还没睡吗", AiSafeConversationText.legacy("你好😊还没睡吗"))
        assertEquals("明天见", AiSafeConversationText.legacy("明天见👩‍💻"))
        assertEquals("8点见", AiSafeConversationText.legacy("8点见1️⃣"))
        assertEquals("睡不着鸭", AiSafeConversationText.legacy("睡不着鸭"))
    }

    @Test fun pureEmojiSymbolsAndStrayJoinersDoNotBecomeSafeText() {
        for (text in listOf("😊", "❤️", "1️⃣", ")(", "?!", "👩‍💻", "😂👍", " \u200D你好")) {
            assertNull(text, AiSafeConversationText.legacy(text))
        }
    }

    @Test fun outboundSanitizesEveryMessageAndRetainsRolesAndOrder() {
        val messages = listOf(
            AiModelMessage(AiModelMessage.Role.USER, "早上好😊"),
            AiModelMessage(AiModelMessage.Role.ASSISTANT, "你好呀"),
            AiModelMessage(AiModelMessage.Role.USER, "在吗${OcrUncertaintyMarkers.UNKNOWN_VISUAL_SYMBOL}"),
            AiModelMessage(AiModelMessage.Role.USER, "👩‍💻"),
            AiModelMessage(AiModelMessage.Role.USER, "明天见")
        )
        val safe = AiSafeConversationText.outbound(messages)
        assertEquals(listOf("早上好", "你好呀", "明天见"), safe.map { it.content })
        assertEquals(listOf(AiModelMessage.Role.USER, AiModelMessage.Role.ASSISTANT,
            AiModelMessage.Role.USER), safe.map { it.role })
    }

    private fun msg(raw: String, quality: MessageContentQuality, row: Int = 3): ChatMessage = ChatMessage(
        id = "same-logical-id", direction = ChatMessageDirection.INCOMING, type = ChatMessageType.TEXT,
        content = raw, bounds = ScreenRect(0, 10, 100, 30),
        directionEvidence = DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
        contentQuality = quality, logicalMessageId = "same-logical-id",
        observationRowIndex = row
    )

    private fun sample(raw: String, tokens: List<OcrContentToken>, projection: OcrTextProjection,
        quality: MessageContentQuality = MessageContentQuality.AMBIGUOUS
    ): Pair<ChatMessageBatch, ChatMessage> {
        val message = msg(raw, quality)
        val batch = ChatMessageBatch(MessageReadStatus.SUCCESS, "same-window", listOf(message),
            1, 1, false, 1L,
            ocrTokensByRowIndex = mapOf(3 to tokens),
            ocrTextProjectionsByRowIndex = mapOf(3 to projection))
        return batch to message
    }

    @Test fun independentlyAdmittedLineSurvivesASeparateUnknownVisualLine() {
        val marker = OcrUncertaintyMarkers.UNCERTAIN_SYMBOL_ONLY
        val raw = "今晚有空吗\n${marker} 在吗a"
        val tokens = listOf(
            OcrContentToken(OcrContentKind.TEXT, OcrTokenStatus.RECOGNIZED, "今晚有空吗",
                OcrTokenSource.OCR_LINE, 0, line),
            OcrContentToken(OcrContentKind.PLACEHOLDER, OcrTokenStatus.UNVERIFIED, marker,
                OcrTokenSource.VISUAL_GUARD, 1, OcrContentRect(1, 40, 80, 60)),
            OcrContentToken(OcrContentKind.TEXT, OcrTokenStatus.AMBIGUOUS, " 在吗a",
                OcrTokenSource.OCR_LINE, 1, OcrContentRect(1, 40, 80, 60))
        )
        val projection = OcrTextProjection("今晚有空吗", OcrTextProjectionStatus.PARTIAL,
            listOf(0), listOf(1))
        val (batch, message) = sample(raw, tokens, projection)
        assertFalse(message.isAiInputEligible)
        assertEquals("今晚有空吗", AiSafeConversationText.visible(batch, message))
        assertEquals(raw, message.content)
        assertEquals("same-logical-id", message.stableLogicalMessageId)
        assertEquals("今晚有空吗", VisibleDraftContext.build(batch)!!.messages.single().content)
    }

    @Test fun tamperedProjectionCannotBeUsedAsAShortcutAroundOcrEvidence() {
        val raw = "你好😊还没睡"
        val tokens = listOf(
            OcrContentToken(OcrContentKind.TEXT, OcrTokenStatus.RECOGNIZED, "你好",
                OcrTokenSource.OCR_LINE, 0, line),
            OcrContentToken(OcrContentKind.EMOJI, OcrTokenStatus.UNVERIFIED, "😊",
                OcrTokenSource.UNICODE_EMOJI, 0, line),
            OcrContentToken(OcrContentKind.TEXT, OcrTokenStatus.RECOGNIZED, "还没睡",
                OcrTokenSource.OCR_LINE, 0, line)
        )
        val projection = OcrTextProjection("你好还没睡", OcrTextProjectionStatus.PARTIAL,
            listOf(0), emptyList())
        val (batch, message) = sample(raw, tokens, projection, MessageContentQuality.VERIFIED)
        assertEquals("你好还没睡", AiSafeConversationText.visible(batch, message))
        assertNull(AiSafeConversationText.visible(batch.copy(
            ocrTextProjectionsByRowIndex = mapOf(3 to projection.copy(text = "不可信"))
        ), message))
        assertNull(AiSafeConversationText.visible(batch.copy(
            ocrTokensByRowIndex = mapOf(3 to tokens.reversed())
        ), message))
        assertNull(AiSafeConversationText.visible(batch, message.copy(observationRowIndex = 4)))
        assertNull(AiSafeConversationText.visible(batch, message.copy(content = "不是这条消息")))
        assertNull(AiSafeConversationText.visible(batch.copy(
            ocrTextProjectionsByRowIndex = emptyMap()
        ), message))
    }

    @Test fun sharedProjectionRuleRejectsSameLineUncertaintyEvenWithPermissiveTextPolicy() {
        val marker = OcrUncertaintyMarkers.UNCERTAIN_SYMBOL_ONLY
        val tokens = listOf(
            OcrContentToken(OcrContentKind.PLACEHOLDER, OcrTokenStatus.UNVERIFIED, marker,
                OcrTokenSource.VISUAL_GUARD, 0, line, OcrContentRect(70, 2, 80, 25)),
            OcrContentToken(OcrContentKind.TEXT, OcrTokenStatus.AMBIGUOUS, " 哈哈，我也是，牛马生活",
                OcrTokenSource.OCR_LINE, 0, line)
        )
        val raw = tokens.joinToString("") { it.text }
        assertNull(OcrTextProjection.derive(raw, tokens, { it }, { it }))
        // Even a forged RECOGNIZED flag cannot replace missing independent evidence.
        val changed = tokens.map { it.copy(status = if (it.kind == OcrContentKind.TEXT)
            OcrTokenStatus.RECOGNIZED else it.status) }
        assertNull(OcrTextProjection.derive(raw, changed, { it }, { it }))
    }

    @Test fun sharedProjectionStillEnforcesLineGeometryAndTokenOrder() {
        val tokens = listOf(
            OcrContentToken(OcrContentKind.TEXT, OcrTokenStatus.RECOGNIZED, "你好",
                OcrTokenSource.OCR_LINE, 0, line),
            OcrContentToken(OcrContentKind.EMOJI, OcrTokenStatus.UNVERIFIED, "😊",
                OcrTokenSource.UNICODE_EMOJI, 0, line)
        )
        val expected = OcrTextProjection("你好", OcrTextProjectionStatus.PARTIAL, listOf(0), emptyList())
        assertEquals(expected, OcrTextProjection.derive("你好😊", tokens, { it }, { it.takeIf(String::isNotBlank) }))
        assertNull(OcrTextProjection.derive("你好😊", tokens.reversed(), { it }, { it }))
        assertNull(OcrTextProjection.derive("你好😊", tokens.map { it.copy(lineBounds = null) }, { it }, { it }))
    }

    @Test fun isolatedEdgeEvidenceAdmitsOnlyMatchingIndependentTextAndPreservesRawQuality() {
        val marker = OcrUncertaintyMarkers.UNCERTAIN_SYMBOL_ONLY
        val lineBounds = OcrContentRect(0, 0, 392, 59)
        val region = OcrContentRect(355, 14, 391, 48)
        val proof = OcrIsolatedTextEvidence(OcrContentRect(0, 0, 353, 59),
            OcrContentRect(1, 16, 350, 47), "哈哈，我也是，牛马生活", 0.95f)
        val tokens = listOf(
            OcrContentToken(OcrContentKind.PLACEHOLDER, OcrTokenStatus.UNVERIFIED, marker,
                OcrTokenSource.VISUAL_GUARD, 0, lineBounds, region),
            OcrContentToken(OcrContentKind.TEXT, OcrTokenStatus.AMBIGUOUS, " 哈哈，我也是，牛马生活",
                OcrTokenSource.OCR_LINE, 0, lineBounds, isolatedTextEvidence = proof)
        )
        val raw = tokens.joinToString("") { it.text }
        val projection = OcrTextProjection("哈哈，我也是，牛马生活", OcrTextProjectionStatus.PARTIAL,
            listOf(0), emptyList())
        val (batch, message) = sample(raw, tokens, projection)
        assertEquals(projection.text, AiSafeConversationText.visible(batch, message))
        assertEquals(projection.text, VisibleDraftContext.build(batch)!!.messages.single().content)
        assertEquals(MessageContentQuality.AMBIGUOUS, message.contentQuality)
        assertFalse(message.isAiInputEligible)
        assertEquals(raw, message.content)
        assertNull(AiSafeConversationText.legacy(raw))
        for (invalid in listOf(
            proof.copy(recognizedText = "错误文字"),
            proof.copy(confidence = 0.5f),
            proof.copy(cropBounds = OcrContentRect(0, 0, 390, 59)),
            proof.copy(recognizedBounds = OcrContentRect(1, 16, 355, 47))
        )) {
            val bad = tokens.map { if (it.kind == OcrContentKind.TEXT)
                it.copy(isolatedTextEvidence = invalid) else it }
            assertNull(AiSafeConversationText.visible(batch.copy(ocrTokensByRowIndex = mapOf(3 to bad)), message))
        }
        assertNull(AiSafeConversationText.visible(batch.copy(ocrTokensByRowIndex = mapOf(3 to
            tokens.map { it.copy(isolatedTextEvidence = null) })), message))
        assertNull(AiSafeConversationText.visible(batch, message.copy(direction = ChatMessageDirection.UNKNOWN)))
        assertFalse(proof.toString().contains(proof.recognizedText))
    }

    @Test fun edgeEmojiWithIndependentProofAdmitsOnlyVerifiedTextToDraft() {
        val lineBounds = OcrContentRect(0, 0, 145, 59)
        val region = OcrContentRect(108, 15, 142, 47)
        val proof = OcrIsolatedTextEvidence(OcrContentRect(0, 0, 106, 59),
            OcrContentRect(1, 16, 94, 46), "怎么说", 0.95f)
        val tokens = listOf(
            OcrContentToken(OcrContentKind.PLACEHOLDER, OcrTokenStatus.UNVERIFIED,
                OcrUncertaintyMarkers.UNCERTAIN_SYMBOL_ONLY, OcrTokenSource.VISUAL_GUARD, 0, lineBounds, region),
            OcrContentToken(OcrContentKind.TEXT, OcrTokenStatus.AMBIGUOUS, " 怎么说",
                OcrTokenSource.OCR_LINE, 0, lineBounds, isolatedTextEvidence = proof),
            OcrContentToken(OcrContentKind.EMOJI, OcrTokenStatus.UNVERIFIED, "😌",
                OcrTokenSource.UNICODE_EMOJI, 0, lineBounds)
        )
        val projection = OcrTextProjection("怎么说", OcrTextProjectionStatus.PARTIAL,
            listOf(0), emptyList())
        val raw = tokens.joinToString("") { it.text }
        val (batch, message) = sample(raw, tokens, projection)
        assertEquals("怎么说", AiSafeConversationText.visible(batch, message))
        assertEquals("怎么说", VisibleDraftContext.build(batch)!!.messages.single().content)
        assertEquals(raw, message.content)
        assertEquals(MessageContentQuality.AMBIGUOUS, message.contentQuality)
        assertFalse(message.isAiInputEligible)
        assertNull(AiSafeConversationText.legacy(raw))

        val marker = tokens[0]
        val text = tokens[1]
        val emoji = tokens[2]
        val rejected = listOf(
            listOf(marker, text.copy(isolatedTextEvidence = null), emoji),
            listOf(marker, text.copy(isolatedTextEvidence = proof.copy(recognizedText = "错误")), emoji),
            listOf(marker, text.copy(isolatedTextEvidence = proof.copy(confidence = 0.79f)), emoji),
            listOf(marker, text.copy(isolatedTextEvidence = proof.copy(cropBounds = lineBounds)), emoji),
            listOf(marker, text, emoji.copy(status = OcrTokenStatus.RECOGNIZED)),
            listOf(marker, text, emoji.copy(lineBounds = region)),
            listOf(marker, text, emoji.copy(isolatedTextEvidence = proof)),
            listOf(marker, emoji, text),
            listOf(marker, text, emoji, emoji),
            listOf(marker.copy(symbolBounds = OcrContentRect(55, 15, 89, 47)), text, emoji)
        )
        rejected.forEach { bad ->
            val badRaw = bad.joinToString("") { it.text }
            val (badBatch, badMessage) = sample(badRaw, bad, projection)
            assertNull(AiSafeConversationText.visible(badBatch, badMessage))
            assertNull(VisibleDraftContext.build(badBatch))
        }
    }

    @Test fun groupedEdgeEvidenceKeepsAllThreeIncomingMessagesInOrder() {
        val lineBounds = OcrContentRect(0, 0, 176, 59)
        val regions = listOf(OcrContentRect(3, 14, 37, 49), OcrContentRect(43, 14, 77, 49))
        val union = OcrContentRect(3, 14, 77, 49)
        val proof = OcrIsolatedTextEvidence(OcrContentRect(79, 0, 176, 59),
            OcrContentRect(81, 16, 173, 47), "我请你", 0.95f)
        val marker = OcrContentToken(OcrContentKind.PLACEHOLDER, OcrTokenStatus.UNVERIFIED,
            OcrUncertaintyMarkers.UNCERTAIN_SYMBOL_ONLY, OcrTokenSource.VISUAL_GUARD,
            0, lineBounds, union, visualRegions = regions)
        val text = OcrContentToken(OcrContentKind.TEXT, OcrTokenStatus.AMBIGUOUS,
            " 我请你", OcrTokenSource.OCR_LINE, 0, lineBounds, isolatedTextEvidence = proof)
        val tokens = listOf(marker, text)
        val raw = tokens.joinToString("") { it.text }
        val projection = OcrTextProjection("我请你", OcrTextProjectionStatus.PARTIAL, listOf(0), emptyList())
        val (batch, message) = sample(raw, tokens, projection)
        assertEquals("我请你", AiSafeConversationText.visible(batch, message))
        assertEquals(MessageContentQuality.AMBIGUOUS, message.contentQuality)
        assertFalse(message.isAiInputEligible)
        assertEquals(raw, message.content)
        val lastLine = OcrContentRect(0, 0, 145, 59)
        val lastTokens = listOf(
            marker.copy(lineBounds = lastLine, symbolBounds = OcrContentRect(108, 15, 142, 47),
                visualRegions = emptyList()),
            text.copy(text = " 怎么说", lineBounds = lastLine, isolatedTextEvidence =
                OcrIsolatedTextEvidence(OcrContentRect(0, 0, 106, 59),
                    OcrContentRect(1, 16, 94, 46), "怎么说", 0.95f)),
            OcrContentToken(OcrContentKind.EMOJI, OcrTokenStatus.UNVERIFIED, "😌",
                OcrTokenSource.UNICODE_EMOJI, 0, lastLine))
        val first = msg("出来吃烧烤吗", MessageContentQuality.VERIFIED, 2).copy(
            id = "first", logicalMessageId = "first", bounds = ScreenRect(0, 0, 100, 9))
        val last = msg(lastTokens.joinToString("") { it.text }, MessageContentQuality.AMBIGUOUS, 4)
            .copy(id = "last", logicalMessageId = "last", bounds = ScreenRect(0, 31, 100, 60))
        // A real OCR batch also includes row-bound evidence for the pure-text message.
        // Do not bypass the mixed-batch safety gate by relying on its VERIFIED flag alone.
        val firstTokens = listOf(OcrContentToken(OcrContentKind.TEXT, OcrTokenStatus.RECOGNIZED,
            "出来吃烧烤吗", OcrTokenSource.OCR_LINE, 0, OcrContentRect(0, 0, 192, 59)))
        val firstProjection = OcrTextProjection("出来吃烧烤吗", OcrTextProjectionStatus.COMPLETE,
            listOf(0), emptyList())
        val all = batch.copy(messages = listOf(first, message, last),
            scannedRowCount = 3, candidateRowCount = 3,
            ocrTokensByRowIndex = mapOf(2 to firstTokens, 3 to tokens, 4 to lastTokens),
            ocrTextProjectionsByRowIndex = mapOf(2 to firstProjection, 3 to projection,
                4 to OcrTextProjection("怎么说", OcrTextProjectionStatus.PARTIAL, listOf(0), emptyList())))
        assertEquals(listOf("出来吃烧烤吗", "我请你", "怎么说"),
            VisibleDraftContext.build(all)!!.messages.map { it.content })
        assertNull(AiSafeConversationText.visible(all.copy(
            ocrTokensByRowIndex = all.ocrTokensByRowIndex - 2), first))
        assertNull(AiSafeConversationText.visible(all.copy(
            ocrTextProjectionsByRowIndex = all.ocrTextProjectionsByRowIndex - 2), first))
        val rejected = listOf(
            listOf(marker, text.copy(isolatedTextEvidence = null)),
            listOf(marker, text.copy(isolatedTextEvidence = proof.copy(confidence = 0.79f))),
            listOf(marker, text.copy(isolatedTextEvidence = proof.copy(recognizedText = "错误"))),
            listOf(marker, text.copy(isolatedTextEvidence = proof.copy(cropBounds = OcrContentRect(50, 0, 176, 59)))),
            listOf(marker.copy(symbolBounds = regions.first()), text),
            listOf(marker.copy(visualRegions = listOf(regions.first(), OcrContentRect(139, 14, 173, 49))), text),
            listOf(marker.copy(visualRegions = listOf(regions.first(), regions.first())), text),
            listOf(marker, text.copy(visualRegions = regions))
        )
        rejected.forEach { bad ->
            assertNull(AiSafeConversationText.visible(batch.copy(ocrTokensByRowIndex = mapOf(3 to bad)), message))
        }
    }

    @Test fun l08bGraphicTailDoesNotPoisonIndependentRowProjections() {
        val first = msg("今晚有空吗", MessageContentQuality.VERIFIED, 3)
        val graphic = msg("", MessageContentQuality.AMBIGUOUS, 4).copy(id = "graphic",
            logicalMessageId = "graphic", type = ChatMessageType.IMAGE, content = null,
            bounds = ScreenRect(0, 40, 100, 70))
        val textTokens = listOf(OcrContentToken(OcrContentKind.TEXT, OcrTokenStatus.RECOGNIZED,
            "今晚有空吗", OcrTokenSource.OCR_LINE, 0, line))
        val graphicTokens = listOf(
            OcrContentToken(OcrContentKind.PLACEHOLDER, OcrTokenStatus.UNVERIFIED,
                OcrUncertaintyMarkers.UNCERTAIN_SYMBOL_ONLY, OcrTokenSource.VISUAL_GUARD, 0, line),
            OcrContentToken(OcrContentKind.TEXT, OcrTokenStatus.AMBIGUOUS, " 安",
                OcrTokenSource.OCR_LINE, 0, line))
        val batch = ChatMessageBatch(MessageReadStatus.SUCCESS, "window", listOf(first, graphic),
            2, 2, false, 1L, completeTailRowBounds = graphic.bounds,
            ocrTokensByRowIndex = mapOf(3 to textTokens, 4 to graphicTokens),
            ocrTextProjectionsByRowIndex = mapOf(3 to OcrTextProjection("今晚有空吗",
                OcrTextProjectionStatus.COMPLETE, listOf(0), emptyList())))
        assertEquals(first, VisibleDraftContext.replyTarget(batch))
        assertNull(VisibleDraftContext.replyTarget(batch.copy(messages = listOf(first, graphic.copy(type = ChatMessageType.UNKNOWN)))))
        assertEquals(listOf("今晚有空吗"), VisibleDraftContext.build(batch)!!.messages.map { it.content })
        assertNull(VisibleDraftContext.build(batch.copy(ocrTextProjectionsByRowIndex = emptyMap())))
        assertNull(VisibleDraftContext.build(batch.copy(ocrTokensByRowIndex = mapOf(4 to graphicTokens))))
    }

    @Test fun missingProjectionNeverUpgradesAmbiguousContent() {
        val marker = OcrUncertaintyMarkers.UNKNOWN_VISUAL_SYMBOL
        val raw = "你好${marker}"
        val message = msg(raw, MessageContentQuality.AMBIGUOUS)
        val batch = ChatMessageBatch(MessageReadStatus.SUCCESS, "window", listOf(message), 1, 1, false, 1L)
        assertNull(AiSafeConversationText.visible(batch, message))
    }

    @Test fun aVerifiedTextWithNoOcrEvidenceUsesSafeLegacyPolicy() {
        val message = msg("你好😊", MessageContentQuality.VERIFIED)
        val batch = ChatMessageBatch(MessageReadStatus.SUCCESS, "window", listOf(message), 1, 1, false, 1L)
        assertEquals("你好", AiSafeConversationText.visible(batch, message))
    }
}

class ConversationContextManagerTest {
    @Test
    fun recordAndLoadMergesVerifiedIncomingAndOutgoingMessagesInChronologicalOrder() {
        val repository = FakeConversationRepository(
            mutableListOf(
                stored("other-contact", "momo-direct-other-contact", "other", "别人的记录", 1L, 10),
                stored("contact-1", "another-conversation", "wrong-conversation", "其他会话", 1L, 20),
                stored("contact-1", "momo-direct-contact-1", "old-in", "之前对方说", 10L, 10),
                stored("contact-1", "momo-direct-contact-1", "old-out", "之前我说", 10L, 30, direction = "OUTGOING"),
                stored("contact-1", "momo-direct-contact-1", "unverified", "未验证内容", 11L, 40, quality = "UNVERIFIED"),
                stored("contact-1", "momo-direct-contact-1", "image", "", 11L, 50, type = "IMAGE")
            )
        )
        val manager = ConversationContextManager(repository)
        val batch = batch(
            capturedAtMillis = 12L,
            messages = listOf(
                message("latest-in", ChatMessageDirection.INCOMING, "最新收到", top = 80),
                message("latest-out", ChatMessageDirection.OUTGOING, "最新发出", top = 100)
            )
        )

        val context = manager.recordAndLoad(
            contactId = "contact-1",
            conversationId = "momo-direct-contact-1",
            identityConfidence = "PLATFORM_ID_VERIFIED",
            batch = batch
        )

        assertEquals(2, context.insertedCount)
        assertEquals(
            listOf(
                AiModelMessage(AiModelMessage.Role.USER, "之前对方说"),
                AiModelMessage(AiModelMessage.Role.ASSISTANT, "之前我说"),
                AiModelMessage(AiModelMessage.Role.USER, "最新收到"),
                AiModelMessage(AiModelMessage.Role.ASSISTANT, "最新发出")
            ),
            context.messages
        )
        assertTrue(context.hasVerifiedIncoming)
        assertEquals("momo-direct-contact-1", context.conversationId)

        val repeated = manager.recordAndLoad(
            contactId = "contact-1",
            conversationId = "momo-direct-contact-1",
            identityConfidence = "PLATFORM_ID_VERIFIED",
            batch = batch
        )
        assertEquals(0, repeated.insertedCount)
        assertEquals(6, repository.messages.count { it.conversationId == "momo-direct-contact-1" })
    }

    @Test
    fun unverifiedIdentityCannotLoadOrPersistConversationContext() {
        val repository = FakeConversationRepository()
        val manager = ConversationContextManager(repository)

        assertThrows(IllegalArgumentException::class.java) {
            manager.recordAndLoad(
                contactId = "temporary-contact",
                conversationId = "momo-direct-temporary-contact",
                identityConfidence = "DISPLAY_NAME_PROVISIONAL",
                batch = batch(1L, listOf(message("m", ChatMessageDirection.INCOMING, "你好")))
            )
        }
        assertTrue(repository.messages.isEmpty())
    }

    @Test
    fun emptyHistoryDoesNotClaimAVerifiedIncomingMessage() {
        val context = ConversationContextManager(FakeConversationRepository()).loadForConversation(
            contactId = "contact-1",
            conversationId = "momo-direct-contact-1",
            identityConfidence = "PLATFORM_ID_VERIFIED"
        )

        assertTrue(context.messages.isEmpty())
        assertFalse(context.hasVerifiedIncoming)
    }

    private class FakeConversationRepository(
        val messages: MutableList<StoredConversationMessage> = mutableListOf()
    ) : ConversationRepository {
        override fun findContactsByIdentityKeyHash(identityKeyHash: String): List<ContactProfile> = emptyList()
        override fun upsertContact(profile: ContactProfile) = Unit

        override fun persistMessages(
            contactId: String,
            conversationId: String,
            identityConfidence: String,
            capturedAtMillis: Long,
            messages: List<ConversationMessageInput>
        ): MessageStoreResult {
            var inserted = 0
            messages.forEach { input ->
                val id = "$contactId:$conversationId:${input.messageFingerprint}"
                if (this.messages.none { it.recordId == id }) {
                    this.messages += StoredConversationMessage(
                        recordId = id,
                        contactId = contactId,
                        conversationId = conversationId,
                        messageFingerprint = input.messageFingerprint,
                        direction = input.direction,
                        type = input.type,
                        content = input.content,
                        contentQuality = input.contentQuality,
                        directionEvidence = input.directionEvidence,
                        bounds = input.bounds,
                        identityConfidence = identityConfidence,
                        firstObservedAtMillis = capturedAtMillis,
                        lastObservedAtMillis = capturedAtMillis,
                        observationCount = 1
                    )
                    inserted++
                }
            }
            return MessageStoreResult(insertedCount = inserted)
        }

        override fun messagesForContact(contactId: String): List<StoredConversationMessage> =
            messages.filter { it.contactId == contactId }
    }

    private fun batch(capturedAtMillis: Long, messages: List<ChatMessage>) = ChatMessageBatch(
        status = MessageReadStatus.SUCCESS,
        windowSessionKey = "window-session",
        messages = messages,
        scannedRowCount = messages.size,
        candidateRowCount = messages.size,
        truncated = false,
        capturedAtMillis = capturedAtMillis
    )

    private fun message(
        id: String,
        direction: ChatMessageDirection,
        content: String,
        top: Int = 10
    ) = ChatMessage(
        id = id,
        direction = direction,
        type = ChatMessageType.TEXT,
        content = content,
        bounds = ScreenRect(0, top, 100, top + 20),
        directionEvidence = DirectionEvidence.EXPLICIT_LAYOUT_HINT,
        contentQuality = MessageContentQuality.VERIFIED
    )

    private fun stored(
        contactId: String,
        conversationId: String,
        id: String,
        content: String,
        observedAt: Long,
        top: Int,
        direction: String = "INCOMING",
        quality: String = "VERIFIED",
        type: String = "TEXT"
    ) = StoredConversationMessage(
        recordId = id,
        contactId = contactId,
        conversationId = conversationId,
        messageFingerprint = id,
        direction = direction,
        type = type,
        content = content,
        contentQuality = quality,
        directionEvidence = "EXPLICIT_LAYOUT_HINT",
        bounds = ScreenRect(0, top, 100, top + 20),
        identityConfidence = "PLATFORM_ID_VERIFIED",
        firstObservedAtMillis = observedAt,
        lastObservedAtMillis = observedAt,
        observationCount = 1
    )

    @Test
    fun legacyVerifiedHistoryIsFilteredBeforeItEntersModelContext() {
        val repo = FakeConversationRepository(mutableListOf(
            stored("contact-1", "momo-direct-contact-1", "safe", "晚上好😊", 1L, 10),
            stored("contact-1", "momo-direct-contact-1", "bad-marker",
                "在吗[表情/图形未识别]", 2L, 20),
            stored("contact-1", "momo-direct-contact-1", "bad-symbol", ")(", 3L, 30),
            stored("contact-1", "momo-direct-contact-1", "good", "明天见", 4L, 40)
        ))
        val result = ConversationContextManager(repo).loadForConversation(
            "contact-1", "momo-direct-contact-1", "PLATFORM_ID_VERIFIED"
        )
        assertEquals(listOf("晚上好", "明天见"), result.messages.map { it.content })
        assertTrue(result.hasVerifiedIncoming)
        assertEquals("晚上好😊", repo.messages.first().content)
        assertEquals("在吗[表情/图形未识别]", repo.messages[1].content)
    }

    @Test
    fun currentUnsafeContentIsNotNewlyPersistedAsVerifiedHistory() {
        val repo = FakeConversationRepository()
        val batch = batch(1L, listOf(
            message("safe", ChatMessageDirection.INCOMING, "你好😊"),
            message("bad", ChatMessageDirection.INCOMING, "在吗[表情/图形未识别]", top = 60)
        ))
        val context = ConversationContextManager(repo).recordAndLoad(
            "contact-1", "momo-direct-contact-1", "PLATFORM_ID_VERIFIED", batch
        )
        assertEquals(listOf("你好"), context.messages.map { it.content })
        assertEquals(1, repo.messages.size)
        assertEquals("你好😊", repo.messages.single().content)
    }


}

class DraftHistoryMergerTest {
    private val visible = ConversationContext(
        "window|visit=v", "window|visit=v",
        listOf(AiModelMessage(AiModelMessage.Role.USER, "最新")), 0, 0, 0, true, true)

    private fun stored(id: String, text: String, direction: String, time: Long) = StoredConversationMessage(
        recordId = id, contactId = "c1", conversationId = "momo-direct-c1", messageFingerprint = id,
        direction = direction, type = "TEXT", content = text, contentQuality = "VERIFIED",
        directionEvidence = "BUBBLE_GEOMETRY", bounds = ScreenRect(0, time.toInt(), 10, time.toInt() + 1),
        identityConfidence = "PLATFORM_ID_VERIFIED", firstObservedAtMillis = time,
        lastObservedAtMillis = time, observationCount = 1)

    @Test fun missingAccountEvidenceDoesNotAddHistory() {
        val result = DraftHistoryMerger.merge(visible, emptyBatch(), null)
        assertEquals(visible.messages, result.messages)
    }

    @Test fun historyIsAddedOnlyBeforeCurrentVisibleAnchor() {
        val batch = emptyBatch().copy(messages = listOf(
            ChatMessage("new", ChatMessageDirection.INCOMING, ChatMessageType.TEXT, "最新",
                ScreenRect(0, 20, 10, 21), DirectionEvidence.BUBBLE_GEOMETRY, MessageContentQuality.VERIFIED)))
        val history = VerifiedDraftHistory("account-1", "c1", "momo-direct-c1", listOf(
            stored("old", "旧消息", "INCOMING", 1), stored("new", "最新", "INCOMING", 2)))
        val result = DraftHistoryMerger.merge(visible, batch, history)
        assertEquals(listOf("旧消息", "最新"), result.messages.map { it.content })
    }

    @Test fun unanchoredHistoryIsRejectedToAvoidCrossSessionMerge() {
        val history = VerifiedDraftHistory("account-1", "c1", "momo-direct-c1", listOf(stored("other", "别的会话", "INCOMING", 1)))
        val result = DraftHistoryMerger.merge(visible, emptyBatch(), history)
        assertEquals(visible.messages, result.messages)
    }

    @Test fun laterVisibleRowCanAnchorWhenTheFirstVisibleRowIsNew() {
        val batch = emptyBatch().copy(messages = listOf(
            ChatMessage("new-row", ChatMessageDirection.INCOMING, ChatMessageType.TEXT, "刚出现",
                ScreenRect(0, 10, 10, 11), DirectionEvidence.BUBBLE_GEOMETRY, MessageContentQuality.VERIFIED),
            ChatMessage("anchor-row", ChatMessageDirection.INCOMING, ChatMessageType.TEXT, "已有锚点",
                ScreenRect(0, 20, 10, 21), DirectionEvidence.BUBBLE_GEOMETRY, MessageContentQuality.VERIFIED)
        ))
        val history = VerifiedDraftHistory("account-1", "c1", "momo-direct-c1", listOf(
            stored("old", "更早消息", "INCOMING", 1),
            stored("anchor-row", "已有锚点", "INCOMING", 2)
        ))

        val result = DraftHistoryMerger.merge(visible, batch, history)

        assertEquals(listOf("更早消息", "最新"), result.messages.map { it.content })
    }

    @Test fun ocrCorrectionKeepsTheSameLogicalHistoryAnchor() {
        val corrected = ChatMessage(
            id = "logical-1",
            direction = ChatMessageDirection.INCOMING,
            type = ChatMessageType.TEXT,
            content = "修正后的文字",
            bounds = ScreenRect(0, 20, 10, 21),
            directionEvidence = DirectionEvidence.BUBBLE_GEOMETRY,
            contentQuality = MessageContentQuality.VERIFIED,
            logicalMessageId = "logical-1"
        )
        val history = VerifiedDraftHistory("account-1", "c1", "momo-direct-c1", listOf(
            stored("old", "更早消息", "INCOMING", 1),
            stored("logical-1", "初次 OCR 文字", "INCOMING", 2)
        ))

        val result = DraftHistoryMerger.merge(visible, emptyBatch().copy(messages = listOf(corrected)), history)

        assertEquals(listOf("更早消息", "最新"), result.messages.map { it.content })
    }

    @Test fun resolvedLocalContactHistoryLoadsWithoutVisibleOverlap() {
        val history = VerifiedDraftHistory("", "c1", "momo-direct-c1", listOf(
            stored("old", "更早消息", "INCOMING", 1),
            stored("future", "稍后消息", "INCOMING", 20)), lookupSource = "LOCAL_PLATFORM_CONTACT")
        val result = DraftHistoryMerger.merge(visible, emptyBatch().copy(capturedAtMillis = 10), history)
        assertEquals(listOf("更早消息", "最新"), result.messages.map { it.content })
    }

    @Test fun resolvedHistoryDoesNotImportOtherContactsOrUnverifiedMessages() {
        val wrongContact = stored("other", "其他联系人", "INCOMING", 1).copy(contactId = "c2")
        val unverified = stored("uncertain", "不可信文字", "INCOMING", 2).copy(contentQuality = "UNVERIFIED")
        val history = VerifiedDraftHistory("", "c1", "momo-direct-c1", listOf(wrongContact, unverified),
            lookupSource = "LOCAL_PLATFORM_CONTACT")
        assertEquals(visible.messages, DraftHistoryMerger.merge(visible, emptyBatch().copy(capturedAtMillis = 10), history).messages)
    }

    private fun emptyBatch() = ChatMessageBatch(
        MessageReadStatus.SUCCESS, "window", emptyList(), 0, 0, false, 1L)

    @Test fun legacyHistoryWithUnknownVisualOrSymbolNoiseIsExcludedButUnicodeEmojiIsSanitized() {
        val records = listOf(
            stored("with-emoji", "昨天好😊", "INCOMING", 1),
            stored("unknown-visual", "早上好[表情/图形未识别]", "INCOMING", 2),
            stored("symbol-only", ")(", "INCOMING", 3),
            stored("ordinary", "明天见", "OUTGOING", 4)
        )
        val history = VerifiedDraftHistory(
            "", "c1", "momo-direct-c1", records, lookupSource = "LOCAL_PLATFORM_CONTACT"
        )
        val result = DraftHistoryMerger.merge(visible,
            emptyBatch().copy(capturedAtMillis = 10), history)
        assertEquals(listOf("昨天好", "明天见", "最新"), result.messages.map { it.content })
        assertEquals("昨天好😊", records.first().content)
    }


}

// Start through the real model admission path; only model transport and UI ports are fakes.
// Retain the original two-chunk/dwell trace without seeding private owner state.
private fun startAdmittedDraftInput(input: Input, scheduler: Scheduler): AiReplyDraftCoordinator {
    val window = WindowRef("pkg", "activity", 7, 21)
    val snapshot = ChatPageSnapshot("pkg", "activity", ChatPageKind.CHAT_DETAIL_CANDIDATE,
        10, 1, 1, 1, 1, false, NodeTarget(window, NodePath(listOf(1))),
        NodeTarget(window, NodePath(listOf(2))), chatTitleText = "与测试对话", windowGeneration = 7)
    val batch = ChatMessageBatch(MessageReadStatus.SUCCESS,
        "pkg|21|7|conversation=${snapshot.conversationIdentityKey()}",
        listOf(ChatMessage("id", ChatMessageDirection.INCOMING, ChatMessageType.TEXT, "你好",
            ScreenRect(0, 10, 100, 30), DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
            MessageContentQuality.VERIFIED)), 1, 1, false, 1L,
        completeTailRowBounds = ScreenRect(0, 10, 100, 30))
    val coordinator = AiReplyDraftCoordinator(
        configurationRepository = object : AiModelConfigurationRepository {
            override fun load() = AiModelConfiguration(apiBaseUrl = "https://example.com/v1",
                modelName = "test", apiKey = "test", provider = AiModelServiceProvider.DEEPSEEK)
            override fun save(configuration: AiModelConfiguration) = Unit
            override fun clearApiKey() = Unit
        },
        cloudConsent = AiModelCloudConsent { true },
        personalizationRepository = object : AiReplyPersonalizationRepository {
            override fun load() = AiReplyPersonalization()
            override fun save(personalization: AiReplyPersonalization) = Unit
        },
        inputPort = input, scheduler = scheduler, isAiReplyActive = { true }, onLog = {},
        createGateway = { EngineBackedAiDecisionGateway(object : AiModelProvider {
            override fun generate(request: AiModelRequest) = AiModelResult(
                """{"action":"REPLY","reason":"OK","draft":"abcdef"}""",
                "fake", "fake", TokenUsage(10, 20), "stop")
        }, AiModelCloudConsent { true }) },
        backgroundExecutor = Executor { it.run() },
        chooseRandomInt = { min, max -> if (min >= 500) min else max }
    )
    assertTrue(coordinator.generateVisibleDraft(batch, snapshot))
    repeat(20) {
        if (input.writes.isNotEmpty()) return coordinator
        assertTrue("Draft admission must schedule a first write", scheduler.tasks.isNotEmpty())
        scheduler.delays.clear() // Exclude model-admission scheduling from the input-dwell trace.
        scheduler.next()
    }
    error("No first draft write after admitted model response")
}

class DraftInputFlowTest {
    private val window = WindowRef("pkg", "activity", 1, 1)
    private val target = ChatDraftInputTarget("pkg", "activity", "w", "c", "s", NodeTarget(window, NodePath(emptyList())))

    @Test fun stageTwoDoesNotSendWithoutAnActiveRequestOwner() {
        val input = Input(); val scheduler = Scheduler(); val send = Send()
        val coordinator = AiReplyDraftCoordinator(
            object : AiModelConfigurationRepository {
                override fun load(): AiModelConfiguration = error("unused")
                override fun save(configuration: AiModelConfiguration) = Unit
                override fun clearApiKey() = Unit
            }, AiModelCloudConsent { true }, object : AiReplyPersonalizationRepository {
                override fun load(): AiReplyPersonalization = error("unused")
                override fun save(personalization: AiReplyPersonalization) = Unit
            }, input, scheduler, { true }, {}, { error("unused") },
            chooseRandomInt = { _, _ -> 500 }, sendPort = send
        )
        // Deliberately invoke the current internal write boundary without an admitted owner.
        AiReplyDraftCoordinator::class.java.getDeclaredMethod("writeMessageChunk",
            ChatDraftInputTarget::class.java, Int::class.javaPrimitiveType!!, List::class.java,
            Int::class.javaPrimitiveType!!, String::class.java, Long::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!).apply { isAccessible = true }
            .invoke(coordinator, target, 0, listOf("abc", "def"), 0, "", 0L, 1)
        assertTrue(input.writes.isEmpty())
        assertTrue(scheduler.tasks.isEmpty())
        // Directly invoking writeNext bypasses the normal model-request admission
        // that establishes requestId/message ownership. The send gate must reject
        // this unsafe path instead of producing an uncorrelated click.
        assertEquals(0, send.calls)
    }

    @Test fun writesAndVerifiesEachPrefixThenRequiresUser() {
        val input = Input(); val scheduler = Scheduler(); val coordinator = startAdmittedDraftInput(input, scheduler)
        assertEquals(listOf("" to "abc"), input.writes)
        scheduler.next(); scheduler.next()
        assertEquals(listOf("" to "abc", "abc" to "abcdef"), input.writes)
        assertEquals(listOf("", "abc", "abcdef", "abcdef", "abcdef"), input.reads)
        assertEquals(listOf(500L, 500L), scheduler.delays)
    }

    @Test fun editsAndFailuresStopWithoutOverwriting() {
        for (status in listOf(null, ChatDraftInputStatus.STALE_CHAT, ChatDraftInputStatus.INPUT_NOT_FOUND, ChatDraftInputStatus.TEXT_MISMATCH)) {
            val input = Input(); val scheduler = Scheduler(); val coordinator = startAdmittedDraftInput(input, scheduler)
            if (status == null) input.text = "user edit" else input.failure = status
            scheduler.next()
            assertEquals(1, input.writes.size)
            if (status == ChatDraftInputStatus.STALE_CHAT || status == ChatDraftInputStatus.INPUT_NOT_FOUND) {
                assertEquals(1, scheduler.tasks.size)
                scheduler.next()
                assertEquals(1, input.writes.size)
                assertEquals("abc", input.text)
                assertEquals(1, scheduler.tasks.size)
                input.failure = null
                scheduler.next()
                assertEquals(1, input.writes.size)
                scheduler.next()
                assertEquals(listOf("" to "abc", "abc" to "abcdef"), input.writes)
                scheduler.next()
                assertTrue(scheduler.tasks.isEmpty())
            } else {
                assertTrue(scheduler.tasks.isEmpty())
                if (status == null) assertEquals("user edit", input.text)
                else assertEquals("abc", input.text)
            }
        }
    }

    @Test fun resetInvalidatesScheduledCallback() {
        val input = Input(); val scheduler = Scheduler(); val coordinator = startAdmittedDraftInput(input, scheduler)
        coordinator.resetForRuntimeReset(); scheduler.next()
        assertEquals(1, input.writes.size)
        assertEquals(listOf(""), input.reads)
    }
}

class EffectiveChatMessageSequenceTest {
    private val viewport = ScreenRect(0, 0, 720, 1400)
    private fun bounds(index: Int) = ScreenRect(0, index * 100, 720, index * 100 + 100)
    private fun row(index: Int, kind: ChatMessageRowKind, reason: ChatMessageRowReason) =
        ChatMessageRowClassification(index, bounds(index), kind, reason)
    private fun chat(index: Int) = row(index, ChatMessageRowKind.CHAT_MESSAGE, ChatMessageRowReason.FORMAL_MESSAGE_BODY)
    private fun auxiliary(index: Int) = row(index, ChatMessageRowKind.NON_MESSAGE, ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP)
    private fun unknown(index: Int) = row(index, ChatMessageRowKind.UNKNOWN, ChatMessageRowReason.UNRECOGNIZED_STRUCTURE)
    private fun text(index: Int) = ChatMessage("m$index", ChatMessageDirection.INCOMING, ChatMessageType.TEXT,
        "你好", bounds(index), DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, observationRowIndex = index)
    private fun visual(index: Int) = text(index).copy(type = ChatMessageType.EMOJI, content = null,
        contentQuality = MessageContentQuality.AMBIGUOUS)
    // The synthetic visual payload is positively typed by the independent row observation.
    private val observedRows = listOf(auxiliary(0), chat(1), auxiliary(2), chat(3),
        chat(4).copy(contentType = ChatMessageType.EMOJI), auxiliary(5), auxiliary(6))
    private val textTailRows = observedRows.map { if (it.rowIndex == 4) chat(4).copy(contentType = ChatMessageType.TEXT) else it }
    private fun resolve(rows: List<ChatMessageRowClassification>, complete: Map<Int, ScreenRect> = mapOf(4 to bounds(4)),
        reliable: Boolean = true, last: Int = 6) =
        ChatMessageBatch.resolveCompleteEffectiveTail(rows, last, complete, viewport, reliable)
    private fun batch(rows: List<ChatMessageRowClassification> = observedRows,
        messages: List<ChatMessage> = listOf(text(1), text(3), visual(4))) =
        ChatMessageBatch(MessageReadStatus.SUCCESS, "window", messages, rows.size, messages.size,
            false, 1L, coordinateListBounds = viewport, rowClassifications = rows,
            completeEffectiveTailRowBounds = resolve(rows))

    @Test fun capturedNoticeAndCardSuffixDoesNotObscureEffectiveTail() {
        val value = batch()
        assertEquals(bounds(4), value.effectiveTailRowBounds)
        assertNull(value.completeTailRowBounds) // never repurpose physical send proof
        assertEquals(listOf(1, 3, 4), value.effectiveRows.map { it.rowIndex })
        assertEquals(listOf(4, 3, 1), value.effectiveMessagesBottomToTop.map { it.observationRowIndex })
        assertTrue(value.areConsecutiveEffectiveMessages(text(3), text(1)))
        assertTrue(value.areConsecutiveEffectiveMessages(visual(4), text(3)))
        assertEquals(text(3), VisibleDraftContext.replyTarget(value))
        assertEquals("INCOMING_TEXT_BEFORE_ISOLATED_VISUAL", VisibleDraftContext.assess(value).reason)
        assertEquals(2, VisibleDraftContext.build(value)!!.messages.size)
    }

    @Test fun recordedPage026BoundsProveVisualTailWithoutChangingPhysicalProof() {
        val raw = listOf(
            ScreenRect(0, 293, 720, 322), ScreenRect(0, 322, 720, 512),
            ScreenRect(0, 512, 720, 583), ScreenRect(0, 583, 720, 703),
            ScreenRect(0, 703, 720, 919), ScreenRect(0, 919, 720, 990),
            ScreenRect(0, 990, 720, 1359))
        val rows = observedRows.map { it.copy(rowBounds = raw[it.rowIndex]) }
        val payloads = listOf(text(1), text(3), visual(4)).map {
            it.copy(bounds = raw[it.observationRowIndex!!])
        }
        val list = ScreenRect(0, 293, 720, 1359)
        val effectiveTail = ChatMessageBatch.resolveCompleteEffectiveTail(rows, 6, mapOf(4 to raw[4]), list, true)
        val value = batch(rows, payloads).copy(coordinateListBounds = list,
            completeEffectiveTailRowBounds = effectiveTail)
        assertEquals(raw[4], value.effectiveTailRowBounds)
        assertNull(value.completeTailRowBounds)
        assertEquals(payloads[1], VisibleDraftContext.replyTarget(value))
    }

    @Test fun tailProofRequiresRealMessageGeometryAndCompleteObservationNotAuxiliaryGeometry() {
        assertNull(resolve(observedRows.map { if (it.rowIndex == 6) unknown(6) else it }))
        assertNull(resolve(observedRows.filterNot { it.rowIndex == 5 }))
        assertNull(resolve(observedRows + auxiliary(6)))
        // Auxiliary UI geometry is not part of message order or tail proof.
        assertEquals(bounds(4), resolve(observedRows.map { if (it.rowIndex == 6) auxiliary(6).copy(rowBounds =
            ScreenRect(0, 600, 720, 1500)) else it }))
        assertEquals(bounds(4), resolve(observedRows.map { if (it.rowIndex == 5) auxiliary(5).copy(rowBounds =
            ScreenRect(0, 450, 720, 600)) else it }))
        assertNull(resolve(observedRows.map { if (it.rowIndex == 4) chat(4).copy(rowBounds =
            ScreenRect(0, 400, 720, 1500)) else it }, mapOf(4 to ScreenRect(0, 400, 720, 1500))))
        assertNull(resolve(observedRows, emptyMap()))
        assertNull(resolve(observedRows, reliable = false))
        assertNull(resolve(observedRows, last = 7))
        assertNull(resolve(listOf(auxiliary(0), auxiliary(1)), last = 1))
    }

    @Test fun unknownMissingAndUnreadRealRowsAreNotRemovedFromContinuityProof() {
        for (replacement in listOf(unknown(2), chat(2), auxiliary(2).copy(reason = ChatMessageRowReason.UNRECOGNIZED_STRUCTURE))) {
            val value = batch(observedRows.map { if (it.rowIndex == 2) replacement else it })
            assertFalse(value.areConsecutiveEffectiveMessages(text(3), text(1)))
            assertEquals(replacement.kind == ChatMessageRowKind.CHAT_MESSAGE,
                value.effectiveRows.any { it.rowIndex == 2 })
        }
        assertFalse(batch(observedRows.filterNot { it.rowIndex == 2 }).areConsecutiveEffectiveMessages(text(3), text(1)))
        val gap = batch(observedRows.map { if (it.rowIndex == 3) unknown(3) else it })
        assertNull(VisibleDraftContext.replyTarget(gap))
        assertNull(AiSafeConversationText.visible(gap, text(3)))
        val unread = batch(messages = listOf(text(1), visual(4)))
        assertNull(VisibleDraftContext.replyTarget(unread))
        assertFalse(unread.hasCompleteEffectiveMessageSequence())
    }

    @Test fun structuralTailProofDoesNotDependOnOcrPayloadAndDoesNotGrantDraftAdmission() {
        val structure = batch(messages = emptyList()).copy(ocrAttempted = false)
        assertTrue(structure.hasResolvedEffectiveTailOwnership())
        assertFalse(VisibleDraftContext.assess(structure).accepted)
        assertFalse(structure.copy(rowClassifications = observedRows.map {
            if (it.rowIndex == 6) unknown(6) else it
        }).hasResolvedEffectiveTailOwnership())
        assertFalse(structure.copy(rowClassifications = observedRows.filterNot { it.rowIndex == 5 })
            .hasResolvedEffectiveTailOwnership())
        assertFalse(structure.copy(rowClassifications = observedRows + auxiliary(6))
            .hasResolvedEffectiveTailOwnership())
        val complete = batch(rows = textTailRows, messages = listOf(text(1).copy(direction = ChatMessageDirection.OUTGOING),
            text(3), text(4)))
        assertTrue(VisibleDraftContext.assess(complete).accepted)
        assertEquals(text(4), VisibleDraftContext.replyTarget(complete))
    }

    @Test fun latestUnknownOrUnreadRowCannotPromoteOlderVerifiedText() {
        val unknownTail = batch(textTailRows.map { if (it.rowIndex == 6) unknown(6) else it },
            listOf(text(1), text(3), text(4)))
        assertNull(VisibleDraftContext.replyTarget(unknownTail))
        val missingPayload = batch(messages = listOf(text(1), text(3)))
        assertNull(VisibleDraftContext.replyTarget(missingPayload))
        assertNull(VisibleDraftContext.replyTarget(batch(messages = listOf(text(1),
            text(3).copy(direction = ChatMessageDirection.OUTGOING), visual(4)))))
    }

    @Test fun stableVisualDeferralUsesSameEffectiveSequenceAndRetainsOtherSafetyGates() {
        val value = batch(messages = listOf(text(1), text(3).copy(direction = ChatMessageDirection.OUTGOING), visual(4)))
        fun key(b: ChatMessageBatch) = VisibleDraftContext.stableVisualDeferralKey(b, VisibleDraftContext.assess(b))
        assertNotNull(key(value))
        assertNull(key(value.copy(rowClassifications = observedRows.map {
            if (it.rowIndex == 4) it.copy(contentType = ChatMessageType.UNKNOWN) else it
        })))
        assertNull(key(value.copy(ocrFailedTargetCount = 1)))
        assertNull(key(value.copy(truncated = true)))
        assertNull(key(value.copy(ocrAdmissionDeferred = true)))
        assertNull(key(value.copy(completeEffectiveTailRowBounds = null)))
        assertNull(key(value.copy(rowClassifications = observedRows.map { if (it.rowIndex == 2) unknown(2) else it })))
    }

    @Test fun conflictingOcrDirectionOrDuplicatePayloadCannotEnterEffectiveSequence() {
        val latest = text(4)
        val target = ChatMessageOcrTarget(4, bounds(4), bounds(4), null, null)
        val classified = observedRows.map {
            if (it.rowIndex == 4) it.copy(direction = ChatMessageDirection.UNKNOWN,
                contentType = ChatMessageType.TEXT) else it
        }
        val conflict = batch(classified, listOf(text(1), text(3), latest)).copy(
            ocrTargets = listOf(target), ocrAttempted = true)
        assertFalse(conflict.hasConfirmedChatRow(latest))
        assertNull(VisibleDraftContext.replyTarget(conflict))
        assertNull(AiSafeConversationText.visible(conflict, latest))
        val duplicate = batch(rows = textTailRows, messages = listOf(text(1), text(3), latest, latest.copy(id = "duplicate")))
        assertFalse(duplicate.hasConfirmedChatRow(latest))
        assertNull(VisibleDraftContext.replyTarget(duplicate))
    }

    @Test fun genericAuxiliaryRowsDoNotParticipateInMessageSequenceOrDraftAdmission() {
        val auxiliary = (0..8).map { index ->
            row(index, ChatMessageRowKind.NON_MESSAGE, ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP)
                .copy(rowBounds = ScreenRect(0, 0, 720, 1500))
        }
        val rows = auxiliary.map { if (it.rowIndex == 1 || it.rowIndex == 4) chat(it.rowIndex) else it }
        val messages = listOf(text(1), text(4))
        val tail = resolve(rows, last = 8)
        val value = batch(rows, messages).copy(completeEffectiveTailRowBounds = tail)
        assertEquals(listOf(1, 4), value.effectiveRows.map { it.rowIndex })
        assertEquals(listOf(4, 1), value.effectiveMessagesBottomToTop.map { it.observationRowIndex })
        assertTrue(value.areConsecutiveEffectiveMessages(messages[1], messages[0]))
        assertTrue(value.hasCompleteEffectiveMessageSequence())
        assertTrue(value.isLatestEffectiveMessage(messages[1]))
        assertEquals(bounds(4), tail)
        assertEquals(messages[1], VisibleDraftContext.replyTarget(value))
        assertEquals(2, VisibleDraftContext.build(value)!!.messages.size)
        assertNull(value.completeTailRowBounds)
        // Auxiliary content cannot be promoted into the genuine sequence.
        val fake = text(8)
        val injected = value.copy(messages = messages + fake)
        assertFalse(injected.hasConfirmedChatRow(fake))
        assertEquals(messages[1], VisibleDraftContext.replyTarget(injected))
        assertNull(AiSafeConversationText.visible(injected, fake))
    }

    @Test fun observationFailureIsNotAnAuxiliaryRowAndUnreadRealMessageIsNotSkipped() {
        val generic = row(6, ChatMessageRowKind.NON_MESSAGE, ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP)
        val rows = textTailRows.dropLast(1) + generic
        val value = batch(rows, listOf(text(1), text(3), text(4)))
        assertEquals(text(4), VisibleDraftContext.replyTarget(value))
        for (reason in listOf(ChatMessageRowReason.ROW_UNAVAILABLE, ChatMessageRowReason.ROW_NOT_VISIBLE,
            ChatMessageRowReason.INCOMPLETE_STRUCTURE, ChatMessageRowReason.UNRECOGNIZED_STRUCTURE)) {
            val unresolved = generic.copy(kind = ChatMessageRowKind.UNKNOWN, reason = reason)
            val failed = value.copy(rowClassifications = rows.dropLast(1) + unresolved)
            assertEquals(value.effectiveRows, failed.effectiveRows)
            assertFalse(failed.isLatestEffectiveMessage(text(4)))
            assertFalse(failed.hasCompleteEffectiveMessageSequence())
            assertNull(VisibleDraftContext.replyTarget(failed))
        }
        val unread = value.copy(rowClassifications = rows.dropLast(1) + chat(6))
        assertFalse(unread.isLatestEffectiveMessage(text(4)))
        assertNull(VisibleDraftContext.replyTarget(unread))
        val outgoing = value.copy(messages = listOf(text(1), text(3),
            text(4).copy(direction = ChatMessageDirection.OUTGOING)))
        assertEquals("LATEST_MESSAGE_OUTGOING", VisibleDraftContext.assess(outgoing).reason)
    }

    @Test fun rawIndicesAndOcrEvidenceAreNotRenumberedOrUpgraded() {
        val value = batch()
        assertEquals(3, value.effectiveMessagesBottomToTop[1].observationRowIndex)
        assertNull(AiSafeConversationText.visible(value, text(2)))
        assertNull(AiSafeConversationText.visible(value, text(3).copy(bounds = bounds(2))))
        val legacy = value.copy(rowClassifications = emptyList(), completeTailRowBounds = bounds(4))
        assertEquals(bounds(4), legacy.effectiveTailRowBounds)
        assertFalse(legacy.areConsecutiveEffectiveMessages(text(3), text(1)))
    }
}

class EngineBackedAiDecisionGatewayTest {
    private val context = ConversationContext(
        "contact", "conversation", listOf(AiModelMessage(AiModelMessage.Role.USER, "你好")),
        0, 0, 0, true, currentWindowDraft = true
    )
    private val json = """{"action":"REPLY","reason":"OK","draft":"你好呀"}"""

    private fun request(mode: ModelResponseMode = ModelResponseMode.STRICT_JSON) =
        ModelDecisionRequest(
            AiDecisionTaskIds.RECEIVED_GREETINGS, "request-1", context,
            ModelDecisionConstraints(ModelContextScope.CURRENT_WINDOW_ONLY, false, false),
            AiReplyModelContracts.currentOutput(), mode
        )

    @Test fun usesTheSameSchemaTemperatureTokensAndDecisionAsExistingEngine() {
        val observed = mutableListOf<AiModelRequest>()
        val provider = object : AiModelProvider {
            override fun generate(request: AiModelRequest): AiModelResult {
                observed += request
                return AiModelResult(json, "fake", "fake")
            }
        }
        val consent = AiModelCloudConsent { true }
        val gateway = EngineBackedAiDecisionGateway(provider, consent)
        val strictResult = gateway.decide(request()) as AiReplyEvaluation.Model
        assertEquals(AiReplyAction.REPLY, strictResult.decision.action)
        assertEquals("你好呀", strictResult.decision.draft)
        assertEquals(AiReplyDecisionEngine.DEFAULT_TEMPERATURE, observed.single().temperature, 0.0)
        assertEquals(AiReplyDecisionEngine.DEFAULT_MAX_OUTPUT_TOKENS, observed.single().maxOutputTokens)
        assertEquals(AiReplyModelContracts.currentOutput().jsonSchema,
            (observed.single().responseFormat as AiModelResponseFormat.JsonSchema).schema)
        assertEquals("ai_reply_decision",
            (observed.single().responseFormat as AiModelResponseFormat.JsonSchema).name)

        val relaxedTransportResult = gateway.decide(request(ModelResponseMode.PROMPT_ONLY_JSON))
        assertTrue(relaxedTransportResult is AiReplyEvaluation.Model)
        assertEquals(AiModelResponseFormat.PlainText, observed.last().responseFormat)
        assertTrue(observed.last().systemInstruction.contains(AiReplyModelContracts.currentOutput().jsonSchema))
    }

    @Test fun programFailureRemainsDistinctFromModelDecision() {
        val gateway = EngineBackedAiDecisionGateway(object : AiModelProvider {
            override fun generate(request: AiModelRequest): AiModelResult = error("fake failure")
        }, AiModelCloudConsent { true })
        val failure = gateway.decide(request()) as AiReplyEvaluation.Execution
        assertEquals(AiReplyExecutionStatus.MODEL_CALL_FAILED, failure.status)
        assertNotNull(failure.callDiagnostics)
    }

    @Test fun mismatchedSchemaIsRejectedBeforeModelCall() {
        var calls = 0
        val gateway = EngineBackedAiDecisionGateway(object : AiModelProvider {
            override fun generate(request: AiModelRequest): AiModelResult {
                calls++
                return AiModelResult(json, "fake", "fake")
            }
        }, AiModelCloudConsent { true })
        assertFailsWith<IllegalArgumentException> {
            gateway.decide(request().copy(
                outputContract = ModelOutputContract("other_schema", """{"type":"object"}""")
            ))
        }
        assertEquals(0, calls)
    }

    @Test fun declaredTaskIdsRemainEqualToTheRealBusinessOwnerIds() {
        assertEquals(ReceivedGreetingsTaskController.TASK_ID, AiDecisionTaskIds.RECEIVED_GREETINGS)
        assertEquals(PrivateMessagesTaskController.TASK_ID, AiDecisionTaskIds.PRIVATE_MESSAGES)
    }
}

class M01CDraftRecoveryTest {
    private val raw = listOf(
        ScreenRect(0, 293, 720, 322), ScreenRect(0, 322, 720, 512),
        ScreenRect(0, 512, 720, 583), ScreenRect(0, 583, 720, 703),
        ScreenRect(0, 703, 720, 919), ScreenRect(0, 919, 720, 990),
        ScreenRect(0, 990, 720, 1359))
    private fun row(i: Int, kind: ChatMessageRowKind, reason: ChatMessageRowReason) =
        ChatMessageRowClassification(i, raw[i], kind, reason)
    private val rows = listOf(
        row(0, ChatMessageRowKind.NON_MESSAGE, ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP),
        row(1, ChatMessageRowKind.CHAT_MESSAGE, ChatMessageRowReason.FORMAL_MESSAGE_BODY),
        row(2, ChatMessageRowKind.NON_MESSAGE, ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP),
        row(3, ChatMessageRowKind.CHAT_MESSAGE, ChatMessageRowReason.FORMAL_MESSAGE_BODY),
        row(4, ChatMessageRowKind.CHAT_MESSAGE, ChatMessageRowReason.FORMAL_MESSAGE_BODY)
            .copy(contentType = ChatMessageType.EMOJI),
        row(5, ChatMessageRowKind.NON_MESSAGE, ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP),
        row(6, ChatMessageRowKind.NON_MESSAGE, ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP))
    private fun text(i: Int, direction: ChatMessageDirection = ChatMessageDirection.INCOMING) =
        ChatMessage("m$i", direction, ChatMessageType.TEXT, "你好", raw[i],
            DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, observationRowIndex = i)
    private fun visual() = text(4).copy(type = ChatMessageType.EMOJI, content = null,
        contentQuality = MessageContentQuality.AMBIGUOUS)
    private fun batch(messages: List<ChatMessage> = listOf(text(1), text(3), visual()),
        observedRows: List<ChatMessageRowClassification> = rows) =
        ChatMessageBatch(MessageReadStatus.SUCCESS, "window", messages, rows.size, messages.size,
            false, 1L, rowClassifications = observedRows, completeEffectiveTailRowBounds = raw[4],
            observationBatchId = "batch-1")
    private fun deferredBatch() = batch(listOf(text(1), text(3, ChatMessageDirection.OUTGOING), visual()))

    @Test fun capturedSystemSuffixAdmitsOnlyVerifiedTextWithoutRetryOrDeferral() {
        val value = batch()
        val admission = VisibleDraftContext.assess(value)
        assertTrue(admission.accepted)
        assertEquals(VisibleDraftContext.RecoveryAction.NONE, admission.recoveryAction)
        assertEquals("INCOMING_TEXT_BEFORE_ISOLATED_VISUAL", admission.reason)
        assertEquals(text(3), admission.replyTarget)
        assertEquals(2, VisibleDraftContext.build(value)!!.messages.size)
        assertNull(VisibleDraftContext.stableVisualDeferralKey(value, admission))
        assertNull(value.completeTailRowBounds)
    }

    @Test fun missingTailAndUnknownIntermediateRowsHaveSpecificReadOnlyReasons() {
        val missingTail = batch().copy(completeEffectiveTailRowBounds = null)
        val missingText = batch(listOf(text(1), visual()))
        val unknown = batch().copy(rowClassifications = rows.map {
            if (it.rowIndex == 3) it.copy(kind = ChatMessageRowKind.UNKNOWN,
                reason = ChatMessageRowReason.UNRECOGNIZED_STRUCTURE) else it
        })
        val cases = listOf(missingTail to "VISUAL_TAIL_GEOMETRY_UNCONFIRMED",
            missingText to "VISUAL_PREDECESSOR_GAP", unknown to "VISUAL_PREDECESSOR_GAP")
        for ((value, detail) in cases) {
            val result = VisibleDraftContext.assess(value)
            assertFalse(result.accepted)
            assertTrue(result.retryable)
            assertEquals(detail, result.detail)
            assertEquals(VisibleDraftContext.RecoveryAction.READ_ONLY_RECHECK, result.recoveryAction)
            assertNull(VisibleDraftContext.stableVisualDeferralKey(value, result))
        }
    }

    @Test fun failedOrUnverifiedContentNeverGrantsStableVisualDeferralOrLocalCompletion() {
        val failedVisual = batch(listOf(visual().copy(contentQuality = MessageContentQuality.FAILED)))
        val ambiguousPredecessor = batch(listOf(text(1), text(3).copy(
            contentQuality = MessageContentQuality.UNVERIFIED), visual()))
        val wrongDirection = batch(listOf(text(1), text(3).copy(
            direction = ChatMessageDirection.UNKNOWN), visual()))
        val invalid = listOf(failedVisual, ambiguousPredecessor, wrongDirection,
            deferredBatch().copy(ocrFailedTargetCount = 1),
            deferredBatch().copy(ocrAdmissionDeferred = true),
            deferredBatch().copy(status = MessageReadStatus.OCR_PARTIAL))
        for (value in invalid) {
            val result = VisibleDraftContext.assess(value)
            assertFalse(result.accepted)
            assertTrue(result.retryable)
            assertEquals(VisibleDraftContext.RecoveryAction.READ_ONLY_RECHECK, result.recoveryAction)
            assertNull(VisibleDraftContext.stableVisualDeferralKey(value, result))
            assertNull(VisibleDraftContext.build(value))
        }
    }

    @Test fun stableVisualProofIsBoundToOneObservationAndDoesNotAuthorizeSend() {
        val value = deferredBatch()
        val result = VisibleDraftContext.assess(value)
        assertFalse(result.accepted)
        assertTrue(result.retryable)
        assertEquals("VISUAL_TAIL_NO_REPLYABLE_TEXT", result.detail)
        assertEquals(VisibleDraftContext.RecoveryAction.VERIFY_STABLE_VISUAL, result.recoveryAction)
        assertNotNull(VisibleDraftContext.stableVisualDeferralKey(value, result))
        val unresolved = value.copy(rowClassifications = rows.map {
            if (it.rowIndex == 4) it.copy(contentType = ChatMessageType.UNKNOWN) else it
        })
        assertEquals(VisibleDraftContext.RecoveryAction.READ_ONLY_RECHECK, VisibleDraftContext.assess(unresolved).recoveryAction)
        assertNull(VisibleDraftContext.stableVisualDeferralKey(unresolved, VisibleDraftContext.assess(unresolved)))
        assertNull(VisibleDraftContext.stableVisualDeferralKey(value.copy(), result))
        assertNull(VisibleDraftContext.build(value))
        assertFalse(result.toString().contains("window"))
        assertNull(VisibleDraftContext.stableVisualDeferralKey(value,
            VisibleDraftContext.Admission(false, true, "CLASSIFIED_VISUAL_PENDING_CONTEXT")))
    }

    @Test fun stabilityRequiresTwoFreshMatchingObservationsWithinOneVisit() {
        val scheduler = object : TaskScheduler {
            override fun schedule(delayMs: Long, task: () -> Unit): ScheduledTask = ScheduledTask {}
        }
        val port = object : ChatMessagePort {
            override fun readRecentMessages(page: ChatPageSnapshot, limit: Int): ChatMessageBatch =
                error("pure stability test must not read or operate UI")

            override fun readRecentMessagesStructureAsync(
                page: ChatPageSnapshot, limit: Int, onResult: (ChatMessageBatch) -> Unit
            ) = onResult(readRecentMessages(page, limit))

            override fun readRecentMessagesAsync(
                page: ChatPageSnapshot, limit: Int, isRequestCurrent: () -> Boolean,
                onResult: (ChatMessageBatch) -> Unit
            ) {
                if (isRequestCurrent()) onResult(readRecentMessages(page, limit))
            }

            override fun readRecentMessagesForSendConfirmationAsync(
                page: ChatPageSnapshot, limit: Int, isRequestCurrent: () -> Boolean,
                confirmedBaselineObservationId: String?, onResult: (ChatMessageBatch) -> Unit
            ) {
                if (isRequestCurrent()) onResult(readRecentMessages(page, limit))
            }
        }
        val privateOwner = PrivateMessagesTraversalTaskExecutor()
        fun observe(value: ChatMessageBatch) =
            privateOwner.observeStableVisualReadFailure(value, VisibleDraftContext.assess(value), "visit")
        val first = deferredBatch()
        val second = first.copy(observationBatchId = "batch-2", capturedAtMillis = 2L)
        assertFalse(observe(first))
        assertFalse(observe(first.copy()))
        assertFalse(observe(first.copy(observationBatchId = "batch-2")))
        assertTrue(observe(second))
        privateOwner.clearPrivateReadAndModelRetry()
        assertFalse(observe(second))
        assertFalse(observe(second.copy(ocrFailedTargetCount = 1)))
        assertFalse(observe(second.copy(observationBatchId = "batch-3", capturedAtMillis = 3L)))
        assertTrue(observe(second.copy(observationBatchId = "batch-4", capturedAtMillis = 4L)))
    }

    @Test fun textRejectionUsesSharedSafeTextEvidenceWithoutRawPayloadInDiagnostics() {
        val bad = text(4).copy(content = "[表情/图形未识别]")
        val value = batch(listOf(text(1), text(3), bad), rows.map {
            if (it.rowIndex == 4) it.copy(contentType = ChatMessageType.TEXT) else it
        })
        val result = VisibleDraftContext.assess(value)
        assertEquals("LATEST_TEXT_OR_DIRECTION_UNVERIFIED", result.reason)
        assertEquals("LEGACY_TEXT_REJECTED", result.detail)
        assertEquals(VisibleDraftContext.RecoveryAction.READ_ONLY_RECHECK, result.recoveryAction)
        assertFalse(result.toString().contains(bad.content!!))
    }
}

class R02DraftInputTraceTest {
    @Test
    fun orderedWritesReadsAndFixedDwellRemainUnchanged() {
        val input = Input()
        val scheduler = Scheduler()
        val coordinator = startAdmittedDraftInput(input, scheduler)
        val trace = mutableListOf<String>()
        fun sample() {
            trace += "writes:${input.writes.joinToString("|") { "${it.first}>${it.second}" }}"
            trace += "reads:${input.reads.joinToString("|")}"
            trace += "delays:${scheduler.delays.joinToString("|")}"
        }
        // Existing flow guarantees the first write and final exact verification order.
        assertEquals(listOf("" to "abc"), input.writes)
        scheduler.next()
        scheduler.next()
        sample()
        assertEquals(listOf("writes:>abc|abc>abcdef", "reads:|abc|abcdef|abcdef|abcdef", "delays:500|500"), trace)
        val edited = Input()
        val other = Scheduler()
        startAdmittedDraftInput(edited, other)
        edited.text = "user edit"
        other.next()
        assertEquals(listOf("" to "abc"), edited.writes)
        assertEquals("user edit", edited.text)
        assertTrue(other.tasks.isEmpty())
    }

    private val window = WindowRef("pkg", "activity", 1, 1)
    private val target = ChatDraftInputTarget("pkg", "activity", "w", "c", "s", NodeTarget(window, NodePath(emptyList())))
}

class VisibleDraftContextTest {
    private fun message(top: Int = 10, quality: MessageContentQuality = MessageContentQuality.VERIFIED) = ChatMessage("m$top", ChatMessageDirection.INCOMING,
        ChatMessageType.TEXT, "你好", ScreenRect(0, top, 100, top + 10),
        DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, quality)
    private fun batch(vararg messages: ChatMessage) = ChatMessageBatch(
        MessageReadStatus.SUCCESS, "window-chat", messages.toList(), messages.size, messages.size, false, 1L)

    @Test fun independentlyVerifiedTextNeedsNoPreapproval() {
        val message = message()
        val context = VisibleDraftContext.build(batch(message).copy(completeTailRowBounds = message.bounds))!!
        assertTrue(context.currentWindowDraft)
        assertTrue(context.hasVerifiedIncoming)
        assertTrue(message.isAiInputEligible)
        assertEquals("你好", context.messages.single().content)
        var calls = 0
        val engine = AiReplyDecisionEngine(object : AiModelProvider {
            override fun generate(request: AiModelRequest): AiModelResult {
                calls++
                return AiModelResult("""{"action":"REPLY","reason":"OK","draft":"你好呀"}""", "fake", "fake")
            }
        }, AiModelCloudConsent { true })
        val decision = engine.decide(AiReplyDecisionInput(context, false, false, "request"))
        assertEquals(1, calls)
        assertTrue(decision is AiReplyEvaluation.Model)
        assertEquals(AiReplyAction.REPLY, (decision as AiReplyEvaluation.Model).decision.action)
    }

    @Test fun structurallyAdmittedOcrTextEntersDraftContext() {
        val message = message(quality = MessageContentQuality.VERIFIED)
        val result = VisibleDraftContext.assess(batch(message).copy(completeTailRowBounds = message.bounds))
        assertTrue(result.accepted)
        assertFalse(result.retryable)
        assertNotNull(VisibleDraftContext.build(batch(message).copy(completeTailRowBounds = message.bounds)))
    }

    @Test fun latestUnsupportedMessageMustNotExposeOlderIncomingForReply() {
        val latest = message(100)
        val variants = listOf(
            latest.copy(direction = ChatMessageDirection.OUTGOING),
            latest.copy(direction = ChatMessageDirection.UNKNOWN),
            latest.copy(type = ChatMessageType.IMAGE),
            latest.copy(contentQuality = MessageContentQuality.AMBIGUOUS),
            latest.copy(contentQuality = MessageContentQuality.FAILED),
            latest.copy(directionEvidence = DirectionEvidence.AMBIGUOUS))
        variants.forEach { assertNull(VisibleDraftContext.build(batch(message()).copy(messages = listOf(message(), it), completeTailRowBounds = it.bounds))) }
    }

    @Test fun l08aClassifiedGraphicCannotFinalizeAnUnansweredTextVisit() {
        val earlier = message()
        val visual = message(100).copy(type = ChatMessageType.UNKNOWN, content = null,
            contentQuality = MessageContentQuality.AMBIGUOUS)
        for (type in listOf(ChatMessageType.UNKNOWN, ChatMessageType.EMOJI, ChatMessageType.IMAGE)) {
            val classified = batch(earlier, visual.copy(type = type))
            val result = VisibleDraftContext.assess(classified)
            assertFalse(result.accepted)
            assertTrue(result.retryable)
            assertNull(VisibleDraftContext.build(classified))
        }
    }

    @Test fun l08bConsecutiveIncomingVisualTailAllowsOnlyCurrentVerifiedText() {
        val earlier = message(10).copy(observationRowIndex = 0, content = "今晚有空吗")
        val later = message(30).copy(observationRowIndex = 1, content = "一起吃饭")
        val visual = message(50).copy(observationRowIndex = 2, type = ChatMessageType.IMAGE,
            content = null, contentQuality = MessageContentQuality.AMBIGUOUS)
        val sticker = message(70).copy(observationRowIndex = 3, type = ChatMessageType.EMOJI,
            content = null, contentQuality = MessageContentQuality.UNVERIFIED)
        val complete = batch(earlier, later, visual, sticker).copy(completeTailRowBounds = sticker.bounds)
        assertEquals(later, VisibleDraftContext.replyTarget(complete))
        assertEquals("INCOMING_TEXT_BEFORE_ISOLATED_VISUAL", VisibleDraftContext.assess(complete).reason)
        assertEquals(listOf("今晚有空吗", "一起吃饭"),
            VisibleDraftContext.build(complete)!!.messages.map { it.content })
        // Every barrier keeps older text from being promoted into a new request.
        for (barrier in listOf(later.copy(direction = ChatMessageDirection.OUTGOING),
            later.copy(direction = ChatMessageDirection.UNKNOWN),
            later.copy(directionEvidence = DirectionEvidence.AMBIGUOUS),
            later.copy(contentQuality = MessageContentQuality.AMBIGUOUS))) {
            assertNull(VisibleDraftContext.build(complete.copy(messages = listOf(earlier, barrier, visual, sticker))))
        }
        assertNull(VisibleDraftContext.build(complete.copy(messages = listOf(earlier, visual, sticker))))
        assertNull(VisibleDraftContext.build(complete.copy(completeTailRowBounds = null)))
        assertNull(VisibleDraftContext.build(complete.copy(truncated = true)))
        assertNull(VisibleDraftContext.build(complete.copy(ocrAdmissionDeferred = true)))
        assertNull(VisibleDraftContext.build(complete.copy(messages = listOf(visual, sticker))))
        assertNull(VisibleDraftContext.build(complete.copy(messages = listOf(earlier, later, visual,
            sticker.copy(direction = ChatMessageDirection.OUTGOING)))))
    }

    @Test fun l08cStableVisualDeferralRequiresCompleteClassifiedTailNotAnOcrFailure() {
        val visual = message(30).copy(observationRowIndex = 1, type = ChatMessageType.IMAGE,
            content = null, contentQuality = MessageContentQuality.AMBIGUOUS)
        val earlier = message(10).copy(observationRowIndex = 0, direction = ChatMessageDirection.OUTGOING)
        val complete = batch(earlier, visual).copy(completeTailRowBounds = visual.bounds)
        fun key(value: ChatMessageBatch) = VisibleDraftContext.stableVisualDeferralKey(value,
            VisibleDraftContext.assess(value))
        val original = requireNotNull(key(complete))
        assertNull(key(complete.copy(messages = listOf(earlier, visual.copy(type = ChatMessageType.UNKNOWN)))))
        assertEquals(original, key(complete.copy(ocrSampleTextByRowIndex = mapOf(1 to "安"))))
        assertEquals(original, key(complete.copy(ocrSampleTextByRowIndex = mapOf(1 to "方"))))
        assertNull(key(complete.copy(status = MessageReadStatus.OCR_FAILED)))
        assertNull(key(complete.copy(ocrFailedTargetCount = 1)))
        assertNull(key(complete.copy(truncated = true)))
        assertNull(key(complete.copy(completeTailRowBounds = null)))
        assertNull(key(complete.copy(ocrAdmissionDeferred = true)))
        assertNull(key(complete.copy(messages = listOf(earlier.copy(observationRowIndex = -1), visual))))
        assertNull(key(complete.copy(messages = listOf(earlier, visual.copy(direction = ChatMessageDirection.UNKNOWN)))))
        assertNull(key(complete.copy(messages = listOf(earlier.copy(direction = ChatMessageDirection.INCOMING), visual))))
    }

    @Test fun partialAndStaleBatchesAreRejected() {
        val batch = batch(message()).copy(completeTailRowBounds = message().bounds)
        val partial = batch.copy(status = MessageReadStatus.OCR_PARTIAL, ocrFailedTargetCount = 1, unrecognizedRowCount = 1)
        assertNotNull(VisibleDraftContext.build(partial))
        assertNull(VisibleDraftContext.build(batch.copy(status = MessageReadStatus.WINDOW_STALE)))
        assertNull(VisibleDraftContext.build(batch.copy(truncated = true)))
        assertNull(VisibleDraftContext.build(batch.copy(windowSessionKey = null)))
    }

    @Test fun unrecognizedDynamicCardDoesNotBlockVerifiedLatestIncoming() {
        val latest = message(100)
        val partial = batch(latest).copy(
            status = MessageReadStatus.OCR_PARTIAL,
            ocrFailedTargetCount = 1,
            unrecognizedRowCount = 1,
            completeTailRowBounds = null
        )

        val admission = VisibleDraftContext.assess(partial)

        assertTrue(admission.accepted)
        assertEquals("LATEST_INCOMING_VERIFIED", admission.reason)
    }

    @Test fun contextIsBoundedAndChronologicalWithoutHistoryLookup() {
        val latest = message(800)
        val context = VisibleDraftContext.build(batch(*(1..40).reversed().map { message(it * 20) }.toTypedArray()).copy(completeTailRowBounds = latest.bounds))!!
        assertEquals(30, context.messages.size)
        assertEquals("window-chat", context.conversationId)
        assertEquals("window-chat", context.contactId)
    }

    @Test fun latestUnsafeOcrDoesNotFallBackToAnOlderVerifiedMessage() {
        val older = message(10)
        val latest = message(100).copy(
            content = "[表情/图形未识别]",
            contentQuality = MessageContentQuality.VERIFIED
        )
        val snapshot = batch(older, latest)
        assertFalse(VisibleDraftContext.assess(snapshot).accepted)
        assertNull(VisibleDraftContext.build(snapshot))
    }


}

class VisibleDraftFlowTest {
    private fun submittedSendPort(onSubmitted: () -> Unit = {}): ChatDraftSendPort =
        object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                onSubmitted()
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
            }
        }

    private class Fixture(
        private val sendPort: ChatDraftSendPort? = null,
        private val segmentRepository: ReplySegmentTaskRepository? = null,
        private val taskRepository: ReplyTaskRepository? = null,
        private val policyRegistry: PolicyRegistry = AiReplyPolicyRegistry,
        private val backgroundExecutor: Executor = Executor { it.run() }
    ) {
        val tasks = mutableListOf<() -> Unit>()
        val scheduledDelays = mutableListOf<Long>()
        val requests = mutableListOf<AiModelRequest>()
        val decisionRequests = mutableListOf<ModelDecisionRequest>()
        var configuredProvider = AiModelServiceProvider.DEEPSEEK
        var active = true
        var consent = true
        var text = ""
        val inputWriteTargets = mutableListOf<ChatDraftInputTarget>()
        val logs = mutableListOf<String>()
        val preSendFailures = mutableListOf<AiReplyPreSendModelFailure>()
        val noSendTerminals = mutableListOf<AiReplyModelNoSendTerminal>()
        var completionObservationRequests = 0
        var capturedPrivateOutgoingKeys: Set<String>? = null
        var configuredModelName = "test"
        var modelOutput = """{"action":"REPLY","reason":"OK","draft":"你好呀"}"""
        var calls = 0
        var fail = false
        var focusRejectionsRemaining = 0
        var emptyFailuresRemaining = 0
        var emptyFinishReason: String? = "stop"
        var now = 0L
        private val historyTaskOwner = TaskCoordinator(UiOperationOwnershipCoordinator())
        private var historyLease: TaskLease? = null
        fun activatePrivateHistory() {
            historyLease = requireNotNull(historyTaskOwner.tryAcquire(AiDecisionTaskIds.PRIVATE_MESSAGES, 1L))
        }
        val window = WindowRef("pkg", "activity", 7, 21)
        val snapshot = ChatPageSnapshot("pkg", "activity", ChatPageKind.CHAT_DETAIL_CANDIDATE,
            10, 1, 1, 1, 1, false, NodeTarget(window, NodePath(listOf(1))),
            NodeTarget(window, NodePath(listOf(2))), chatTitleText = "与测试对话", windowGeneration = 7)
        val batch = ChatMessageBatch(MessageReadStatus.SUCCESS,
            "pkg|21|7|conversation=${snapshot.conversationIdentityKey()}",
            listOf(ChatMessage("id", ChatMessageDirection.INCOMING, ChatMessageType.TEXT, "你好",
                ScreenRect(0, 10, 100, 30), DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
                MessageContentQuality.VERIFIED)), 1, 1, false, 1L,
            completeTailRowBounds = ScreenRect(0, 10, 100, 30))
        val coordinator = AiReplyDraftCoordinator(
            configurationRepository = object : AiModelConfigurationRepository {
                override fun load() = AiModelConfiguration(apiBaseUrl = "https://example.com/v1", modelName = configuredModelName,
                    apiKey = "test", provider = configuredProvider)
                override fun save(configuration: AiModelConfiguration) = Unit
                override fun clearApiKey() = Unit
            },
            cloudConsent = AiModelCloudConsent { consent },
            personalizationRepository = object : AiReplyPersonalizationRepository {
                override fun load() = AiReplyPersonalization()
                override fun save(personalization: AiReplyPersonalization) = Unit
            },
            inputPort = object : ChatDraftInputPort {
                override fun writeDraft(target: ChatDraftInputTarget, expectedText: String, text: String): ChatDraftInputResult {
                    if (this@Fixture.text != expectedText) return ChatDraftInputResult(ChatDraftInputStatus.INPUT_NOT_EMPTY)
                    if (focusRejectionsRemaining > 0) {
                        focusRejectionsRemaining--
                        return ChatDraftInputResult(ChatDraftInputStatus.ACTION_REJECTED, "INPUT_FOCUS_REJECTED")
                    }
                    this@Fixture.inputWriteTargets.add(target)
                    this@Fixture.text = text
                    return ChatDraftInputResult(ChatDraftInputStatus.WRITTEN)
                }
                override fun verifyDraft(target: ChatDraftInputTarget, text: String) = ChatDraftInputResult(
                    if (this@Fixture.text == text) ChatDraftInputStatus.VERIFIED else ChatDraftInputStatus.TEXT_MISMATCH)
            },
            scheduler = object : TaskScheduler {
                override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
                    scheduledDelays.add(delayMillis)
                    tasks.add(task)
                    return ScheduledTask { tasks.remove(task) }
                }
            },
            isAiReplyActive = { active }, onLog = { logs.add(it) },
            createGateway = { EngineBackedAiDecisionGateway(object : AiModelProvider {
                override fun generate(request: AiModelRequest): AiModelResult {
                    calls++
                    requests.add(request)
                    if (fail) error("simulated transport failure")
                    if (emptyFailuresRemaining > 0) {
                        emptyFailuresRemaining--
                        throw AiModelEmptyOutputException("BLANK", emptyFinishReason, 10, 0)
                    }
                    return AiModelResult(modelOutput, "fake", "fake", TokenUsage(10, 20), "stop")
                }
            }, AiModelCloudConsent { consent }).let { gateway ->
                object : AiDecisionGateway {
                    override fun decide(request: ModelDecisionRequest): ModelDecisionOutcome {
                        decisionRequests.add(request)
                        return gateway.decide(request)
                    }
                }
            } }, backgroundExecutor = backgroundExecutor, nowMillis = { now }, chooseRandomInt = { min, _ -> min },
            sendPort = sendPort,
            replySegmentTaskRepository = segmentRepository,
            replyTaskRepository = taskRepository,
            captureTaskLease = { historyLease },
            onPreSendModelFailure = { preSendFailures.add(it) },
            onModelNoSendTerminal = { noSendTerminals.add(it) },
            policyRegistry = policyRegistry,
            onSendConfirmationObservationRequested = { completionObservationRequests++ },
            capturePreSendOutgoingKeys = { origin, _ -> if (origin == ReplyOriginPolicy.ORIGINAL_VISIT_LINK) capturedPrivateOutgoingKeys else null })
        fun drain() { while (tasks.isNotEmpty()) tasks.removeAt(0).invoke() }
        fun step() { assertTrue("Expected a scheduled task", tasks.isNotEmpty()); tasks.removeAt(0).invoke() }
    }

    private class SegmentLedger : ReplySegmentTaskRepository {
        val records = linkedMapOf<String, ReplySegmentTaskRecord>()
        var failUnknownUpdate = false
        var rejectSentUpdate = false
        val attemptedSentReceipts = mutableListOf<String?>()
        override fun find(taskId: String) = records[taskId]
        override fun findByRequest(requestId: String) = records.values.filter { it.requestId == requestId }
        override fun findByConversation(conversationKey: String) = records.values.filter { it.conversationKey == conversationKey }
        override fun save(record: ReplySegmentTaskRecord) { records[record.taskId] = record }
        override fun update(record: ReplySegmentTaskRecord): Boolean {
            if (failUnknownUpdate && record.status == ReplySegmentTaskStatus.UNKNOWN) error("journal temporarily unavailable")
            if (record.status == ReplySegmentTaskStatus.SENT) {
                attemptedSentReceipts += record.confirmationId
                if (rejectSentUpdate) return false
            }
            val before = records[record.taskId] ?: return false
            if (!ReplySegmentTaskTransitions.isAllowed(before.status, record.status)) return false
            records[record.taskId] = record
            return true
        }
    }

    private class TaskLedger : ReplyTaskRepository {
        val records = linkedMapOf<String, ReplyTaskRecord>()
        override fun find(requestKey: String) = records[requestKey]
        override fun save(record: ReplyTaskRecord) { records[record.requestKey] = record }
        override fun tryClaim(record: ReplyTaskRecord, requestTimeoutMillis: Long): Boolean {
            val previous = records[record.requestKey]
            if (previous != null && previous.status != ReplyTaskStatus.FAILED_RETRYABLE) return false
            records[record.requestKey] = record
            return true
        }
        override fun updateStatus(requestKey: String, requestId: String, status: ReplyTaskStatus, updatedAtMillis: Long): Boolean {
            val before = records[requestKey] ?: return false
            if (before.requestId != requestId || !ReplyTaskStatusTransitions.isAllowed(before.status, status)) return false
            records[requestKey] = before.copy(status = status, updatedAtMillis = updatedAtMillis)
            return true
        }
    }

    @Test fun policyRegistryRejectsUnknownAndMismatchedTaskBeforeModelOrInput() {
        val unknown = Fixture()
        assertFalse(unknown.coordinator.generateVisibleDraft(
            unknown.batch, unknown.snapshot, taskId = "UNREGISTERED_TASK"
        ))
        assertEquals(0, unknown.calls)
        assertEquals("", unknown.text)
        assertTrue(unknown.decisionRequests.isEmpty())

        val misregistered = Fixture(policyRegistry = object : PolicyRegistry {
            override fun resolve(taskId: String) = com.freedom.features.aireply.receivedgreetings.policy.ReceivedGreetingsPolicy
        })
        assertFalse(misregistered.coordinator.generateVisibleDraft(
            misregistered.batch, misregistered.snapshot, taskId = AiDecisionTaskIds.PRIVATE_MESSAGES
        ))
        assertEquals(0, misregistered.calls)
        assertEquals("", misregistered.text)
        assertTrue(misregistered.decisionRequests.isEmpty())
    }

    @Test fun registryForbidsGreetingHistoryAndPreservesVerifiedPrivateHistory() {
        val history = VerifiedDraftHistory(
            accountKey = "",
            contactId = "contact-verified",
            conversationId = "momo-direct-contact-verified",
            lookupSource = "LOCAL_PLATFORM_CONTACT",
            messages = listOf(
                StoredConversationMessage(
                    recordId = "historical-row",
                    contactId = "contact-verified",
                    conversationId = "momo-direct-contact-verified",
                    messageFingerprint = "historical-logical-id",
                    direction = "INCOMING",
                    type = "TEXT",
                    content = "昨日的历史消息",
                    contentQuality = "VERIFIED",
                    directionEvidence = "LAYOUT_ID_AND_HIERARCHY",
                    bounds = ScreenRect(0, 20, 100, 40),
                    identityConfidence = "PLATFORM_ID_VERIFIED",
                    firstObservedAtMillis = 0L,
                    lastObservedAtMillis = 0L,
                    observationCount = 1
                )
            )
        )
        val greeting = Fixture()
        assertTrue(greeting.coordinator.generateVisibleDraft(
            greeting.batch, greeting.snapshot, history = history,
            taskId = AiDecisionTaskIds.RECEIVED_GREETINGS
        ))
        assertEquals(listOf("你好"), greeting.requests.single().conversation.map { it.content })
        assertEquals(ModelContextScope.CURRENT_WINDOW_ONLY,
            greeting.decisionRequests.single().constraints.contextScope)

        val privateMessage = Fixture()
        assertTrue(privateMessage.coordinator.generateVisibleDraft(
            privateMessage.batch, privateMessage.snapshot, history = history,
            taskId = AiDecisionTaskIds.PRIVATE_MESSAGES
        ))
        assertEquals(listOf("昨日的历史消息", "你好"),
            privateMessage.requests.single().conversation.map { it.content })
        assertEquals(ModelContextScope.VERIFIED_HISTORY_WITH_CURRENT_WINDOW,
            privateMessage.decisionRequests.single().constraints.contextScope)
        assertTrue(greeting.logs.single { it.startsWith("AI_CONTEXT_MERGED") }.contains("history=0;current=1;total=1"))
        assertTrue(privateMessage.logs.single { it.startsWith("AI_CONTEXT_MERGED") }.contains("history=1;current=1;total=2"))
        assertTrue(privateMessage.logs.filter { it.startsWith("AI_CONTEXT_") }.none { it.contains("昨日的历史消息") })
        assertEquals(greeting.decisionRequests.single().outputContract,
            privateMessage.decisionRequests.single().outputContract)
    }

    @Test fun l08bVisualTailUsesSameReplyKeyAndDoesNotDuplicateDraftForEitherTask() {
        for (taskId in listOf(AiDecisionTaskIds.PRIVATE_MESSAGES, AiDecisionTaskIds.RECEIVED_GREETINGS)) {
            val f = Fixture()
            val incoming = f.batch.messages.single().copy(observationRowIndex = 0)
            val graphic = incoming.copy(id = "graphic", type = ChatMessageType.IMAGE,
                content = null, contentQuality = MessageContentQuality.AMBIGUOUS,
                observationRowIndex = 1, bounds = ScreenRect(0, 40, 100, 70))
            val original = f.batch.copy(messages = listOf(incoming), completeTailRowBounds = incoming.bounds)
            val batch = original.copy(messages = listOf(incoming, graphic), scannedRowCount = 2,
                candidateRowCount = 2, completeTailRowBounds = graphic.bounds)
            assertEquals(f.coordinator.privateVisibleReplyRequestKey(original, f.snapshot),
                f.coordinator.privateVisibleReplyRequestKey(batch, f.snapshot))
            assertTrue(f.coordinator.generateVisibleDraft(batch, f.snapshot, taskId = taskId))
            assertEquals(listOf("你好"), f.requests.single().conversation.map { it.content })
            assertFalse(f.coordinator.generateVisibleDraft(original, f.snapshot, taskId = taskId))
            f.drain()
            assertEquals(1, f.calls)
            assertFalse(f.coordinator.generateVisibleDraft(batch, f.snapshot, taskId = taskId))
            assertTrue(f.logs.any { it.startsWith("AI_CONTEXT_ADMISSION ") &&
                it.contains("type=IMAGE;") && it.contains("accepted=false;reason=UNSUPPORTED_MESSAGE_TYPE") })
        }
    }

    @Test fun contextDiagnosticsExplainRejectedRowsWithoutChangingModelInput() {
        val f = Fixture()
        val latest = f.batch.messages.single().copy(observationRowIndex = 2,
            bounds = ScreenRect(0, 60, 100, 80))
        val earlier = latest.copy(id = "earlier", content = "独立上下文文字",
            bounds = ScreenRect(0, 0, 100, 20), observationRowIndex = 0)
        val rejected = latest.copy(id = "rejected", content = "不应提交的文字",
            bounds = ScreenRect(0, 30, 100, 50), observationRowIndex = 1,
            contentQuality = MessageContentQuality.AMBIGUOUS)
        val batch = f.batch.copy(messages = listOf(earlier, rejected, latest),
            scannedRowCount = 3, candidateRowCount = 3, completeTailRowBounds = latest.bounds)
        assertTrue(f.coordinator.generateVisibleDraft(batch, f.snapshot))
        assertEquals(listOf("独立上下文文字", "你好"), f.requests.single().conversation.map { it.content })
        val requestId = f.requests.single().requestId
        val logs = f.logs.filter { it.startsWith("AI_CONTEXT_") }
        val rows = logs.filter { it.startsWith("AI_CONTEXT_ADMISSION ") }
        assertEquals(3, rows.size)
        assertTrue(rows[0].contains("row=0;") && rows[0].contains("accepted=true;reason=ACCEPTED"))
        assertTrue(rows[1].contains("row=1;") && rows[1].contains("accepted=false;reason=CONTENT_QUALITY_UNVERIFIED"))
        assertTrue(rows[2].contains("row=2;") && rows[2].contains("accepted=true;reason=ACCEPTED"))
        assertTrue(logs.all { it.contains("requestId=$requestId;") })
        assertTrue(logs.none { it.contains("独立上下文文字") || it.contains("不应提交的文字") || it.contains("你好") })
        assertTrue(logs.single { it.startsWith("AI_CONTEXT_MERGED") }.contains("history=0;current=2;total=2;roles=USER,USER"))
    }

    private fun traceField(log: String, field: String): String =
        log.substringAfter("$field=").substringBefore("；")

    private fun traceKeys(log: String): Set<String> =
        log.substringAfter("：").split("；").map { it.substringBefore("=") }.toSet()

    @Test fun bothBusinessesShareTraceContractAndCorrelateModelToConfirmedSend() {
        for (taskId in listOf(AiDecisionTaskIds.PRIVATE_MESSAGES, AiDecisionTaskIds.RECEIVED_GREETINGS)) {
            var sent = 0
            val f = Fixture(object : ChatDraftSendPort {
                override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                    sent++
                    return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
                }
            })
            assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot, taskId = taskId))
            f.drain()
            val model = f.logs.single { it.startsWith("AI 模型生命周期：") &&
                traceField(it, "eventType") == "MODEL_REQUEST_FINISHED" }
            val submitted = f.logs.single { it.startsWith("AI 消息发送链路：") &&
                traceField(it, "eventType") == "MESSAGE_SEND_SUBMITTED" }
            assertEquals(traceKeys(model), traceKeys(submitted))
            assertEquals(taskId, traceField(model, "taskId"))
            assertEquals(taskId, traceField(submitted, "taskId"))
            assertEquals(traceField(model, "requestId"), traceField(submitted, "requestId"))
            assertEquals(traceField(model, "generation"), traceField(submitted, "generation"))
            assertEquals("SUCCEEDED", traceField(model, "finalState"))
            assertEquals("0", traceField(submitted, "segmentIndex"))
            assertEquals("1", traceField(submitted, "segmentCount"))
            assertEquals("SENT_UNCONFIRMED", traceField(submitted, "sendStatus"))
            assertEquals("ORIGINAL", traceField(submitted, "sendAttemptOrigin"))
            assertTrue(traceField(submitted, "sendAttemptId") != "UNKNOWN")
            assertEquals(1, sent)
            assertFalse(f.logs.any { it.contains("eventType=MESSAGE_SEND_COMPLETED") })
            val bubble = ChatMessage("confirmed-outgoing", ChatMessageDirection.OUTGOING,
                ChatMessageType.TEXT, "你好呀", ScreenRect(0, 10, 100, 30),
                DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, MessageContentQuality.VERIFIED)
            val after = f.batch.copy(messages = listOf(bubble), capturedAtMillis = 2L)
            assertEquals(SendConfirmationResult.CONFIRMED,
                f.coordinator.confirmSendResult(after, f.snapshot))
            val sendEvents = f.logs.filter { it.startsWith("AI 消息发送链路：") }
            assertEquals(listOf("MESSAGE_SEND_SUBMITTED", "MESSAGE_SEND_CONFIRMED",
                "MESSAGE_SEND_COMPLETED"), sendEvents.map { traceField(it, "eventType") })
            assertTrue(sendEvents.all { traceField(it, "taskId") == taskId })
            assertTrue(sendEvents.all { traceField(it, "requestId") == traceField(model, "requestId") })
            assertEquals(traceField(submitted, "sendAttemptId"),
                traceField(sendEvents[1], "sendAttemptId"))
            assertEquals(traceField(sendEvents[1], "sendConfirmationId"),
                traceField(sendEvents[2], "sendConfirmationId"))
            assertTrue(traceField(sendEvents[2], "sendConfirmationId") != "UNKNOWN")
            assertEquals(SendConfirmationResult.NOT_PENDING,
                f.coordinator.confirmSendResult(after.copy(capturedAtMillis = 3L), f.snapshot))
            assertEquals(3, f.logs.count { it.startsWith("AI 消息发送链路：") })
        }
    }





    @Test fun validNoSendModelDecisionUsesConservativeReplyForBothBusinesses() {
        for (taskId in listOf(AiDecisionTaskIds.PRIVATE_MESSAGES, AiDecisionTaskIds.RECEIVED_GREETINGS)) {
            for (action in listOf("WAIT", "DO_NOT_REPLY")) {
                val f = Fixture()
                fun assertNoDraftOrSendPending() {
                    assertTrue(f.inputWriteTargets.isEmpty())
                    assertEquals("", f.text)
                    assertFalse(f.coordinator.isSendConfirmationPending)
                }
                val visit = "original-visit"
                f.modelOutput = """{"action":"$action","reason":"BUSINESS_DECISION","draft":null}"""
                assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot, visitToken = visit, taskId = taskId))
                assertEquals(1, f.calls)
                assertNoDraftOrSendPending()
                assertNull(f.coordinator.consumeConfirmedSendId())
                assertEquals(listOf(2_500L), f.scheduledDelays)
                f.step()
                assertEquals(2, f.calls)
                assertNoDraftOrSendPending()
                f.drain()
                assertEquals(2, f.calls)
                assertEquals(1, f.decisionRequests.map { it.requestId }.distinct().size)
                assertTrue(f.decisionRequests.all { it.taskId == taskId })
                val retry = lifecycleEvents(f).single { lifecycleField(it, "eventType") == "MODEL_RETRY_SCHEDULED" }
                assertEquals("VALID_NO_SEND_DECISION", lifecycleField(retry, "reasonCode"))
                val classifications = f.logs.filter { it.startsWith("AI 模型结果分类：") }
                assertEquals(2, classifications.size)
                assertTrue(classifications.all { it.contains("outcomeCategory=VALID_DECISION") && it.contains("action=$action") })
                assertFalse(f.logs.any { it.startsWith("AI 模型调用失败：") || it.contains("AI 模型空输出有限恢复") })
                assertTrue(f.noSendTerminals.isEmpty())
                assertFalse(f.coordinator.isPrivateNoReplyCompleted(visit, f.batch.windowSessionKey!!))
                assertFalse(f.coordinator.isGreetingNoReplyCompleted(visit, f.batch.windowSessionKey!!))
                assertEquals("？？？", f.text)
                assertTrue(f.preSendFailures.isEmpty())
                assertTrue(f.logs.any { it.contains("AI 本地保守策略") })
                f.coordinator.resetForRuntimeReset()
                assertFalse(f.coordinator.isGreetingNoReplyCompleted(visit, f.batch.windowSessionKey!!))
            }
        }
    }

    @Test fun technicalModelFailureDoesNotProduceBusinessNoSendTerminal() {
        for (taskId in listOf(AiDecisionTaskIds.PRIVATE_MESSAGES, AiDecisionTaskIds.RECEIVED_GREETINGS)) {
            val f = Fixture()
            f.fail = true
            assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot, taskId = taskId))
            f.drain()
            assertTrue(f.noSendTerminals.isEmpty())
            assertFalse(f.coordinator.isGreetingNoReplyCompleted(f.batch.windowSessionKey!!, f.batch.windowSessionKey!!))
            assertEquals("？？？", f.text)
            assertTrue(f.logs.any { it.contains("AI 本地保守策略") })
        }
    }

    @Test fun modelWaitHasNoSendTraceEvents() {
        val f = Fixture()
        f.modelOutput = """{"action":"WAIT","reason":"SAFE_SKIP","draft":null}"""
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        assertTrue(f.logs.any { it.contains("eventType=MODEL_REQUEST_FINISHED") })
        assertTrue(f.logs.any { it.startsWith("AI 消息发送链路：") })
        assertEquals("？？？", f.text)
    }

    @Test fun p3LogsNeverExposeFreeModelReasonModelNameOrConversationIdentity() {
        for (taskId in listOf(AiDecisionTaskIds.PRIVATE_MESSAGES, AiDecisionTaskIds.RECEIVED_GREETINGS)) {
            // Segment-creation diagnostics are emitted only when a segment repository is configured.
            val f = Fixture(segmentRepository = SegmentLedger())
            val modelSecret = "CUSTOM_MODEL_PRIVATE_KEY_987654321"
            val privateReason = "13800138000"
            val privateDetail = "user.private@example.org sk-private-secret"
            f.configuredModelName = modelSecret
            f.modelOutput = """{"action":"REPLY","reason":"$privateReason","reasonDetail":"$privateDetail","draft":"普通回复"}"""
            assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot, taskId = taskId))
            f.drain()
            val logs = f.logs.joinToString("\n")
            assertFalse(logs.contains(modelSecret))
            assertFalse(logs.contains(privateReason))
            assertFalse(logs.contains(privateDetail))
            assertFalse(logs.contains("sk-private-secret"))
            assertFalse(logs.contains(f.snapshot.conversationIdentityKey().orEmpty()))
            assertTrue(f.logs.any { it.startsWith("AI 模型调用开始：") && it.contains("modelHash=") })
            assertTrue(f.logs.any { it.startsWith("AI 模型调用完成：") && it.contains("reasonHash=") })
            assertTrue(f.logs.any { it.startsWith("AI 消息段任务已建立：") &&
                it.contains("conversationKeyHash=") })
            assertEquals("普通回复", f.text)
            assertEquals(1, f.calls)
        }
    }

    @Test fun p3InvalidModelProtocolNeverLeaksDraftOrStartsSend() {
        val f = Fixture()
        val secret = "raw_private_draft_payload"
        f.modelOutput = """{"action":"REPLY","reason":"OK","draft":"$secret","extra":"private"}"""
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        assertEquals(1, f.calls)
        assertTrue(f.inputWriteTargets.isEmpty())
        assertEquals(listOf(2_500L), f.scheduledDelays)
        f.drain()
        assertFalse(f.logs.joinToString("\n").contains(secret))
        assertTrue(f.logs.any { it.contains("outcomeCategory=MODEL_OUTPUT_INVALID") &&
            it.contains("safeCode=JSON_SCHEMA_MISMATCH") })
        assertTrue(f.logs.any { it.startsWith("AI 消息发送链路：") })
        assertEquals("？？？", f.text)
        assertEquals(2, f.calls)
        assertEquals(2, f.logs.count { it.contains("outcomeCategory=MODEL_OUTPUT_INVALID") && it.startsWith("AI 模型结果分类：") })
        assertTrue(f.logs.none { it.startsWith("AI 模型决策详情：") })
        assertEquals(1, f.decisionRequests.map { it.requestId }.distinct().size)
        assertFalse(f.scheduledDelays.contains(6_000L))
        assertFalse(f.text.contains(secret))
    }

    @Test fun mixedModelOutcomesKeepOneSharedRetryBudgetAndNeverAdmitInvalidPayload() {
        val invalidPayload = "invalid_private_payload"
        val invalid = """{"action":"REPLY","reason":"OK","draft":"$invalidPayload","extra":"private"}"""
        fun Fixture.prepareOutcome(outcome: String) {
            emptyFailuresRemaining = if (outcome == "EMPTY_MODEL_OUTPUT") 1 else 0
            modelOutput = when (outcome) {
                "MODEL_OUTPUT_INVALID" -> invalid
                "EMPTY_MODEL_OUTPUT" -> ""
                else -> """{"action":"$outcome","reason":"BUSINESS_DECISION","draft":null}"""
            }
        }
        val technical = listOf("EMPTY_MODEL_OUTPUT", "MODEL_OUTPUT_INVALID")
        val mixed = listOf(technical[0] to technical[1], technical[1] to technical[0]) +
            technical.flatMap { failure ->
                listOf("WAIT", "DO_NOT_REPLY").flatMap { decision ->
                    listOf(failure to decision, decision to failure)
                }
            }
        fun category(outcome: String) = if (outcome in technical) outcome else "VALID_DECISION"
        for (taskId in listOf(AiDecisionTaskIds.PRIVATE_MESSAGES, AiDecisionTaskIds.RECEIVED_GREETINGS)) {
            for ((first, second) in mixed) {
                val f = Fixture()
                f.prepareOutcome(first)
                assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot, taskId = taskId))
                assertEquals(1, f.calls)
                assertTrue(f.inputWriteTargets.isEmpty())
                assertFalse(f.coordinator.isSendConfirmationPending)
                assertNull(f.coordinator.consumeConfirmedSendId())
                assertEquals(listOf(2_500L), f.scheduledDelays)
                f.prepareOutcome(second)
                f.step()
                assertEquals(2, f.calls)
                assertTrue(f.inputWriteTargets.isEmpty())
                assertFalse(f.coordinator.isSendConfirmationPending)
                f.drain()
                assertEquals(2, f.calls)
                assertEquals(1, f.decisionRequests.map { it.requestId }.distinct().size)
                assertTrue(f.decisionRequests.all { it.taskId == taskId })
                assertFalse(f.scheduledDelays.contains(6_000L))
                val logs = f.logs.filter { it.startsWith("AI 模型结果分类：") }
                assertEquals(2, logs.size)
                assertTrue(logs[0].contains("outcomeCategory=${category(first)}"))
                assertTrue(logs[1].contains("outcomeCategory=${category(second)}"))
                val retry = lifecycleEvents(f).single { lifecycleField(it, "eventType") == "MODEL_RETRY_SCHEDULED" }
                assertEquals(first !in technical, lifecycleField(retry, "reasonCode") == "VALID_NO_SEND_DECISION")
                assertFalse(f.logs.joinToString("\n").contains(invalidPayload))
                assertFalse(f.text.contains(invalidPayload))
                if (first in technical && second in technical) {
                    assertEquals("？？？", f.text)
                }
                // Mixed legal/technical exhaustion remains a separately documented contract
                // decision; this test protects classification, bounded calls and invalid data
                // isolation without silently authorizing a new business outcome.
                assertNull(f.coordinator.consumeConfirmedSendId())
                assertFalse(f.coordinator.isSendConfirmationPending)
            }
        }
    }

    @Test fun p3StructuredTraceRejectsMultilineIdentifiersAndKeepsBoundedSize() {
        val secret = "private@example.org\nAPI_KEY=sk-example-secret"
        val log = AiReplyTraceContract.format(
            component = "SEND", requestId = secret,
            taskId = AiDecisionTaskIds.PRIVATE_MESSAGES, generation = 11,
            eventType = "MESSAGE_SEND_UNCERTAIN", reasonCode = secret,
            sendAttemptId = secret, sendConfirmationId = secret, sendStatus = "UNKNOWN"
        ).message
        assertFalse(log.contains(secret))
        assertFalse(log.contains("sk-example-secret"))
        assertFalse(log.contains("\n"))
        assertEquals("UNKNOWN", traceField(log, "requestId"))
        assertEquals("UNKNOWN", traceField(log, "reasonCode"))
        assertTrue(log.length < 1024)
    }

    @Test fun l11bTraceUsesBusinessOutcomeInsteadOfUnknownOptionalFields() {
        fun event(type: String, outcome: String? = null, final: String? = null, send: String? = null) =
            AiReplyTraceContract.format(
                component = if (type.startsWith("MODEL_")) "MODEL" else "SEND",
                requestId = "request-1", taskId = AiDecisionTaskIds.PRIVATE_MESSAGES,
                generation = 11, eventType = type, outcomeCategory = outcome,
                finalState = final, sendStatus = send
            )
        for (item in listOf(
            event("MODEL_ATTEMPT_FINISHED", "VALID_DECISION"),
            event("MODEL_REQUEST_FINISHED", final = "SUCCEEDED"),
            event("MESSAGE_SEND_CONFIRMED", send = "CONFIRMED"),
            event("MESSAGE_SEND_COMPLETED", send = "CONFIRMED")
        )) {
            assertEquals(com.freedom.core.logging.RunLogLevel.INFO, item.level)
            assertTrue(item.message.contains("UNKNOWN"))
            assertEquals("request-1", item.traceId)
            assertEquals(11L, item.requestGeneration)
        }
        assertEquals(com.freedom.core.logging.RunLogLevel.WARN,
            event("MODEL_ATTEMPT_FINISHED", "EMPTY_MODEL_OUTPUT").level)
        assertEquals(com.freedom.core.logging.RunLogLevel.ERROR,
            event("MODEL_REQUEST_FINISHED", final = "FAILED").level)
        assertEquals(com.freedom.core.logging.RunLogLevel.WARN,
            event("MESSAGE_SEND_UNCERTAIN", send = "UNKNOWN").level)
    }

    @Test fun registeredTasksOnlyReleaseSendGateAfterConfirmedBubbleWithoutDuplicateReceipt() {
        for (taskId in listOf(AiDecisionTaskIds.RECEIVED_GREETINGS, AiDecisionTaskIds.PRIVATE_MESSAGES)) {
            var sent = 0
            val f = Fixture(object : ChatDraftSendPort {
                override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                    sent++
                    return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
                }
            })
            assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot, taskId = taskId))
            f.drain()
            assertEquals(1, f.calls)
            assertEquals(1, sent)
            assertTrue(f.coordinator.isConversationReturnBlocked)
            val bubble = ChatMessage(
                "confirmed-outgoing", ChatMessageDirection.OUTGOING, ChatMessageType.TEXT,
                "你好呀", ScreenRect(0, 10, 100, 30),
                DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, MessageContentQuality.VERIFIED
            )
            val afterSend = f.batch.copy(messages = listOf(bubble), capturedAtMillis = 2L)
            assertEquals(SendConfirmationResult.CONFIRMED,
                f.coordinator.confirmSendResult(afterSend, f.snapshot))
            assertFalse(f.coordinator.isConversationReturnBlocked)
            assertEquals(SendConfirmationResult.NOT_PENDING,
                f.coordinator.confirmSendResult(afterSend.copy(capturedAtMillis = 3L), f.snapshot))
            assertEquals(1, sent)
        }
    }



    @Test fun greetingAndPrivateUseTheSameGatewayWithDistinctTaskIdentities() {
        val greeting = Fixture()
        assertTrue(greeting.coordinator.generateVisibleDraft(
            greeting.batch, greeting.snapshot, taskId = AiDecisionTaskIds.RECEIVED_GREETINGS
        ))
        assertEquals(1, greeting.decisionRequests.size)
        assertEquals(AiDecisionTaskIds.RECEIVED_GREETINGS, greeting.decisionRequests.single().taskId)
        assertEquals(ModelContextScope.CURRENT_WINDOW_ONLY,
            greeting.decisionRequests.single().constraints.contextScope)

        val privateReply = Fixture()
        assertTrue(privateReply.coordinator.generateVisibleDraft(
            privateReply.batch, privateReply.snapshot, taskId = AiDecisionTaskIds.PRIVATE_MESSAGES
        ))
        assertEquals(1, privateReply.decisionRequests.size)
        assertEquals(AiDecisionTaskIds.PRIVATE_MESSAGES, privateReply.decisionRequests.single().taskId)
        assertEquals(ModelContextScope.CURRENT_WINDOW_ONLY,
            privateReply.decisionRequests.single().constraints.contextScope)
        assertEquals(greeting.decisionRequests.single().outputContract,
            privateReply.decisionRequests.single().outputContract)
    }

    @Test fun deepSeekEmptyOutputRetryKeepsTheOriginalTaskIdentityAndStrictParsing() {
        assertEmptyOutputRecoveryContract(AiModelServiceProvider.DEEPSEEK)
    }

    @Test fun openAiEmptyOutputRetryKeepsTheOriginalTaskIdentityAndStrictParsing() {
        assertEmptyOutputRecoveryContract(AiModelServiceProvider.OPENAI)
    }

    private fun assertEmptyOutputRecoveryContract(provider: AiModelServiceProvider) {
        for (taskId in listOf(AiDecisionTaskIds.PRIVATE_MESSAGES, AiDecisionTaskIds.RECEIVED_GREETINGS)) {
            val f = Fixture().apply { configuredProvider = provider }
            f.emptyFailuresRemaining = 3
            assertTrue(f.coordinator.generateVisibleDraft(
                f.batch, f.snapshot, taskId = taskId
            ))
            assertEquals(1, f.calls)
            assertTrue(f.inputWriteTargets.isEmpty())
            assertEquals(listOf(2_500L), f.scheduledDelays)
            f.drain()
            assertEquals(2, f.calls)
            assertEquals(2, f.decisionRequests.size)
            assertEquals(1, f.decisionRequests.map { it.requestId }.distinct().size)
            assertEquals(1, f.emptyFailuresRemaining)
            assertFalse(f.scheduledDelays.contains(6_000L))
            assertTrue(f.decisionRequests.all { it.taskId == taskId })
            assertEquals(
                listOf(ModelResponseMode.STRICT_JSON, ModelResponseMode.SIMPLE_JSON),
                f.decisionRequests.map { it.responseMode }
            )
            assertTrue(f.decisionRequests.all { it.outputContract == AiReplyModelContracts.currentOutput() })
            assertEquals("？？？", f.text)
            val lifecycle = lifecycleEvents(f)
            assertEquals(2, lifecycle.count { lifecycleField(it, "eventType") == "MODEL_ATTEMPT_STARTED" })
            assertEquals(1, lifecycle.count { lifecycleField(it, "eventType") == "MODEL_RETRY_SCHEDULED" })
            val terminal = lifecycle.single { lifecycleField(it, "eventType") == "MODEL_REQUEST_FINISHED" }
            assertEquals("FAILED", lifecycleField(terminal, "finalState"))
            assertEquals("EXHAUSTED", lifecycleField(terminal, "retryState"))
            assertEquals(1, lifecycle.map { lifecycleField(it, "requestId") }.distinct().size)
            assertFalse(f.coordinator.isPending)
            assertFalse(f.coordinator.isConversationReturnBlocked)
            assertFalse(f.coordinator.isSendConfirmationPending)
            assertNull(f.coordinator.consumeConfirmedSendId())
        }
    }

    @Test fun ocrRecognitionToInputWithoutPlatformIdentityOrPreapproval() {
        val f = Fixture()
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        assertFalse(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        assertEquals(1, f.calls)
        assertEquals("你好呀", f.text)
        assertFalse(f.coordinator.isPending)
        assertFalse(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
    }

    @Test fun nonReplyDecisionLogsExplanationWithoutWritingOrLeakingPhoneNumber() {
        val f = Fixture()
        f.modelOutput = """{"action":"WAIT","reason":"FINANCIAL_TRANSACTION_REVIEW","reasonDetail":"涉及转账等高后果事项；停止自动发送。","draft":null}"""
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        val details = f.logs.filter { it.startsWith("AI 模型决策详情：") }
        // Each actual model attempt must produce exactly one decision detail.
        // Validate every attempt, not only the first or last decision.
        assertTrue(details.isNotEmpty())
        assertEquals(f.calls, details.size)
        assertEquals(f.requests.map { it.requestId }, details.map { lifecycleField(it, "requestId") })
        for (log in details) {
            assertTrue(log.contains("action=WAIT"))
            assertTrue(log.contains("reasonHash="))
            assertFalse(log.contains("reason=FINANCIAL_TRANSACTION_REVIEW"))
            assertTrue(log.contains("reasonDetailPresent=true"))
            assertFalse(log.contains("涉及转账等高后果事项"))
            assertTrue(log.contains("provider=fake"))
            assertTrue(log.contains("finishReason=stop"))
            assertTrue(log.contains("outputTokens=20"))
            assertFalse(log.contains("13800138000"))
        }
        val allLogs = f.logs.joinToString("\n")
        assertFalse(allLogs.contains("FINANCIAL_TRANSACTION_REVIEW"))
        assertFalse(allLogs.contains("涉及转账等高后果事项"))
        assertFalse(allLogs.contains("13800138000"))
        assertEquals("？？？", f.text)
    }

    @Test fun modelOutputCategoriesCoverValidAndInvalidDecisionsWithoutRawExplanation() {
        for ((output, category, action) in listOf(
            Triple("""{"action":"REPLY","reason":"OK","reasonDetail":"私人解释13800138000","draft":"你好呀"}""",
                "VALID_DECISION", "REPLY"),
            Triple("""{"action":"WAIT","reason":"OK","reasonDetail":"私人解释13800138000","draft":null}""",
                "VALID_DECISION", "WAIT"),
            Triple("""{"action":"DO_NOT_REPLY","reason":"OK","reasonDetail":"私人解释13800138000","draft":null}""",
                "VALID_DECISION", "DO_NOT_REPLY"),
            Triple("""{"action":"WAIT","reason":"OK","draft":"bad"}""",
                "MODEL_OUTPUT_INVALID", "")
        )) {
            val f = Fixture()
            f.modelOutput = output
            assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
            f.drain()
            val classifications = f.logs.filter { it.startsWith("AI 模型结果分类：") }
            val details = f.logs.filter { it.startsWith("AI 模型决策详情：") }
            assertTrue(classifications.isNotEmpty())
            assertEquals(f.calls, classifications.size)
            assertEquals(f.requests.map { it.requestId }, classifications.map { lifecycleField(it, "requestId") })
            for (classification in classifications) {
                assertTrue(classification.contains("outcomeCategory=$category"))
                assertTrue(classification.contains("taskId=${AiDecisionTaskIds.PRIVATE_MESSAGES}"))
                assertTrue(classification.contains("requestId="))
                if (action.isNotEmpty()) {
                    assertTrue(classification.contains("action=$action"))
                } else assertTrue(classification.contains("safeCode=JSON_DRAFT_INVALID"))
            }
            if (action.isNotEmpty()) {
                assertEquals(f.calls, details.size)
                assertEquals(f.requests.map { it.requestId }, details.map { lifecycleField(it, "requestId") })
                for (detail in details) assertTrue(detail.contains("action=$action"))
            } else assertTrue(details.isEmpty())
            assertFalse(f.logs.joinToString("\n").contains("私人解释"))
            assertFalse(f.logs.joinToString("\n").contains("13800138000"))
        }
    }

    @Test fun emptyTransportOutputIsClassifiedWithoutChangingRetry() {
        val f = Fixture()
        f.emptyFailuresRemaining = 1
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        val categories = f.logs.filter { it.startsWith("AI 模型结果分类：") }
        assertEquals(2, categories.size)
        assertTrue(categories.first().contains("outcomeCategory=EMPTY_MODEL_OUTPUT"))
        assertTrue(categories.last().contains("outcomeCategory=VALID_DECISION"))
        assertEquals(2, f.calls)
    }

    private fun lifecycleEvents(f: Fixture): List<String> =
        f.logs.filter { it.startsWith("AI 模型生命周期：") }

    private fun lifecycleField(log: String, field: String): String =
        log.substringAfter("$field=").substringBefore("；")

    @Test fun modelLifecycleFirstTrySuccessHasOneTerminalAndNoRetry() {
        val f = Fixture()
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        val logs = lifecycleEvents(f)
        assertEquals(listOf("MODEL_ATTEMPT_STARTED", "MODEL_ATTEMPT_FINISHED", "MODEL_REQUEST_FINISHED"),
            logs.map { lifecycleField(it, "eventType") })
        assertTrue(logs.all { lifecycleField(it, "attemptIndex") == "0" })
        assertEquals("SUCCEEDED", lifecycleField(logs.last(), "finalState"))
        assertEquals("SUCCEEDED", lifecycleField(logs.last(), "retryState"))
        assertEquals(1, f.calls)
    }



    @Test fun modelLifecycleRecoverySuccessReusesRequestIdAndHasSingleSuccessTerminal() {
        val f = Fixture()
        f.emptyFailuresRemaining = 1
        assertTrue(f.coordinator.generateVisibleDraft(
            f.batch, f.snapshot, taskId = AiDecisionTaskIds.RECEIVED_GREETINGS))
        f.drain()
        val logs = lifecycleEvents(f)
        assertEquals(1, logs.count { lifecycleField(it, "eventType") == "MODEL_REQUEST_FINISHED" })
        assertEquals("SUCCEEDED", lifecycleField(logs.last(), "finalState"))
        assertEquals("AI_REPLY_RECEIVED_GREETINGS", lifecycleField(logs.last(), "taskId"))
        assertEquals(1, logs.map { lifecycleField(it, "requestId") }.distinct().size)
        assertEquals(2, f.calls)
        assertEquals("你好呀", f.text)
    }

    @Test fun modelLifecycleComposerChangeCancelsWithoutAdditionalModelCall() {
        val f = Fixture()
        f.emptyFailuresRemaining = 1
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.text = "人工输入"
        f.drain()
        val logs = lifecycleEvents(f)
        assertEquals(1, logs.count { lifecycleField(it, "eventType") == "MODEL_RETRY_CANCELLED" })
        assertEquals("CANCELLED_CONTEXT_CHANGED", lifecycleField(logs.last(), "retryState"))
        assertEquals("CANCELLED", lifecycleField(logs.last(), "finalState"))
        assertEquals(1, f.calls)
        assertEquals("人工输入", f.text)
    }

    @Test fun modelLifecycleRuntimeResetCancelsPendingRetryOnce() {
        val f = Fixture()
        f.emptyFailuresRemaining = 2
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        // Reset while the sole retry is scheduled, not after it has run.
        assertEquals(1, f.calls)
        assertEquals(listOf(2_500L), f.scheduledDelays)
        assertEquals(1, lifecycleEvents(f).count { lifecycleField(it, "eventType") == "MODEL_RETRY_SCHEDULED" })
        f.coordinator.resetForRuntimeReset()
        f.drain() // stale retry must not run
        val logs = lifecycleEvents(f)
        assertEquals(1, logs.count { lifecycleField(it, "eventType") == "MODEL_RETRY_CANCELLED" })
        assertEquals(1, logs.count { lifecycleField(it, "eventType") == "MODEL_REQUEST_FINISHED" })
        assertEquals("CANCELLED_GENERATION_CHANGED", lifecycleField(logs.last(), "retryState"))
        assertEquals("CANCELLED", lifecycleField(logs.last(), "finalState"))
        assertEquals(1, f.calls)
        assertTrue(f.inputWriteTargets.isEmpty())
        assertEquals("", f.text)
        assertFalse(f.coordinator.isPending)
    }

    @Test fun resetBeforeBackgroundLedgerAdmissionCannotClaimOrStartModel() {
        val tasks = TaskLedger()
        val queued = mutableListOf<Runnable>()
        val f = Fixture(taskRepository = tasks, backgroundExecutor = Executor { queued += it })

        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        assertEquals(1, queued.size)
        assertTrue(f.coordinator.isPending)
        f.coordinator.resetForRuntimeReset()
        queued.removeAt(0).run()
        f.drain()

        assertTrue(tasks.records.isEmpty())
        assertEquals(0, f.calls)
        assertTrue(f.inputWriteTargets.isEmpty())
        assertFalse(f.coordinator.isPending)
    }

    @Test fun changedComposerAfterBackgroundClaimPreventsModelStartAndReleasesClaim() {
        val tasks = TaskLedger()
        val queued = mutableListOf<Runnable>()
        val f = Fixture(taskRepository = tasks, backgroundExecutor = Executor { queued += it })

        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        val admission = queued.removeAt(0)
        Thread(admission).apply { start(); join() }
        f.text = "手动编辑"
        f.drain()
        while (queued.isNotEmpty()) queued.removeAt(0).run()

        assertEquals(0, f.calls)
        assertTrue(f.inputWriteTargets.isEmpty())
        assertEquals(ReplyTaskStatus.FAILED_RETRYABLE, tasks.records.values.single().status)
        assertFalse(f.coordinator.isPending)
    }

    @Test fun modelLifecycleInactiveRuntimeIsCancelledWithoutRetryOrNewInput() {
        val f = Fixture()
        f.emptyFailuresRemaining = 1
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.active = false
        f.drain()
        val logs = lifecycleEvents(f)
        assertEquals("CANCELLED_RUNTIME_INACTIVE", lifecycleField(logs.last(), "retryState"))
        assertEquals("CANCELLED", lifecycleField(logs.last(), "finalState"))
        assertEquals(1, f.calls)
        assertEquals("", f.text)
    }

    @Test fun modelLifecycleNonRetryableEmptyAndNetworkFailureDoNotScheduleRetries() {
        for (transportFailure in listOf(false, true)) {
            val f = Fixture()
            if (transportFailure) f.fail = true else {
                f.emptyFailuresRemaining = 1
                f.emptyFinishReason = "length"
            }
            assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
            f.drain()
            val logs = lifecycleEvents(f)
            assertEquals(1, logs.count { lifecycleField(it, "eventType") == "MODEL_ATTEMPT_STARTED" })
            assertEquals(0, logs.count { lifecycleField(it, "eventType") == "MODEL_RETRY_SCHEDULED" })
            assertEquals(1, logs.count { lifecycleField(it, "eventType") == "MODEL_REQUEST_FINISHED" })
            assertEquals("FAILED", lifecycleField(logs.last(), "finalState"))
            assertEquals("NONE", lifecycleField(logs.last(), "retryState"))
            assertEquals(1, f.calls)
        }
    }

    @Test fun modelWaitWithTechnicalLookingReasonNeverSchedulesTechnicalRetry() {
        val f = Fixture()
        f.modelOutput = """{"action":"WAIT","reason":"MODEL_CALL_FAILED","reasonDetail":"涉及转账，不自动回复。","draft":null}"""
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        assertEquals(1, f.calls)
        assertTrue(f.inputWriteTargets.isEmpty())
        assertEquals(listOf(2_500L), f.scheduledDelays)
        f.drain()
        assertEquals(2, f.calls)
        val retry = lifecycleEvents(f).filter { lifecycleField(it, "eventType") == "MODEL_RETRY_SCHEDULED" }
        assertEquals(1, retry.size)
        assertTrue(retry.single().contains("reasonCode=VALID_NO_SEND_DECISION"))
        assertEquals(1, f.decisionRequests.map { it.requestId }.distinct().size)
        assertEquals(listOf(ModelResponseMode.STRICT_JSON, ModelResponseMode.SIMPLE_JSON), f.decisionRequests.map { it.responseMode })
        assertFalse(f.scheduledDelays.contains(6_000L))
        assertEquals("？？？", f.text)
        assertTrue(f.logs.any { it.contains("action=WAIT") && it.contains("reasonHash=") })
        assertFalse(f.logs.any { it.contains("reason=MODEL_CALL_FAILED") })
        assertFalse(f.logs.any { it.contains("AI 模型空输出有限恢复") })
        assertTrue(f.logs.any { it.contains("AI 本地保守策略") })
    }















    @Test fun nonRetryableFinishReasonsNeverScheduleRecoveryOrHoldReturnGate() {
        for (finishReason in listOf("length", "content_filter", "tool_calls")) {
            val ledger = TaskLedger()
            val f = Fixture(taskRepository = ledger)
            f.emptyFailuresRemaining = 1
            f.emptyFinishReason = finishReason
            assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
            f.drain()
            assertEquals(1, f.calls)
            assertEquals("？？？", f.text)
            assertFalse(f.scheduledDelays.contains(2_500L))
            assertFalse(f.scheduledDelays.contains(6_000L))
            assertFalse(f.coordinator.isConversationReturnBlocked)
            assertEquals(ReplyTaskStatus.FAILED_RETRYABLE, ledger.records.values.single().status)
            assertFalse(f.logs.any { it.contains("AI 模型空输出有限恢复") })
        }
    }







    @Test fun recoveredUnconfirmedOrUnknownSendNeverRewritesAfterRuntimeRecreation() {
        for (expectUnknown in listOf(false, true)) {
            val segments = SegmentLedger()
            val tasks = TaskLedger()
            var initialSends = 0
            val first = Fixture(object : ChatDraftSendPort {
                override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                    initialSends++
                    return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
                }
            }, segments, tasks)
            first.emptyFailuresRemaining = 2
            assertTrue(first.coordinator.generateVisibleDraft(first.batch, first.snapshot))
            assertEquals(1, first.calls)
            assertEquals(0, initialSends)
            first.drain()
            assertEquals(2, first.calls)
            assertEquals(1, first.decisionRequests.map { it.requestId }.distinct().size)
            assertFalse(first.scheduledDelays.contains(6_000L))
            assertTrue(first.logs.any { it.startsWith("AI 本地保守策略：") })
            assertEquals(1, initialSends)
            if (expectUnknown) {
                val noOutgoing = first.batch.copy(capturedAtMillis = 2L)
                assertEquals(SendConfirmationResult.WAITING, first.coordinator.confirmSendResult(noOutgoing, first.snapshot))
                assertEquals(SendConfirmationResult.UNKNOWN, first.coordinator.confirmSendResult(noOutgoing, first.snapshot))
            }
            assertEquals(if (expectUnknown) ReplySegmentTaskStatus.UNKNOWN else ReplySegmentTaskStatus.SENT_UNCONFIRMED,
                segments.records.values.single().status)

            var repeatedSends = 0
            val restored = Fixture(object : ChatDraftSendPort {
                override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                    repeatedSends++
                    return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
                }
            }, segments, tasks)
            assertFalse(restored.coordinator.generateVisibleDraft(restored.batch, restored.snapshot))
            restored.drain()
            assertEquals(0, restored.calls)
            assertEquals(0, repeatedSends)
            assertEquals(1, initialSends)
            assertTrue(restored.logs.any { it.contains("RECOVERY_UNCERTAIN_SEND_REQUIRES_READ_ONLY_CONFIRMATION") })
        }
    }

    @Test fun invalidModelOutputRemainsReclaimableWithoutAFalseSendGate() {
        val ledger = TaskLedger()
        val f = Fixture(taskRepository = ledger)
        f.modelOutput = "not-json"
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        assertEquals("？？？", f.text)
        assertFalse(f.coordinator.isConversationReturnBlocked)
        assertEquals(ReplyTaskStatus.FAILED_RETRYABLE, ledger.records.values.single().status)
    }

    @Test fun modelWaitHasCompletedDecisionButDoesNotHoldSendGate() {
        val ledger = TaskLedger()
        val f = Fixture(taskRepository = ledger)
        f.modelOutput = """{"action":"WAIT","reason":"FINANCIAL_TRANSACTION_REVIEW","draft":null}"""
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        assertEquals("？？？", f.text)
        assertFalse(f.coordinator.isConversationReturnBlocked)
        assertEquals(ReplyTaskStatus.FAILED_RETRYABLE, ledger.records.values.single().status)
        assertFalse(f.coordinator.isPrivateNoReplyCompleted(f.batch.windowSessionKey!!, f.batch.windowSessionKey!!))
        assertFalse(f.coordinator.isPrivateNoReplyCompleted("different-visit", f.batch.windowSessionKey!!))
        f.coordinator.resetForRuntimeReset()
        assertFalse(f.coordinator.isPrivateNoReplyCompleted(f.batch.windowSessionKey!!, f.batch.windowSessionKey!!))
    }

    @Test fun r03PartialSendWithoutUncertainSegmentCannotStartNewReplyOrCountAsCompleted() {
        val segments = SegmentLedger()
        val tasks = TaskLedger()
        val f = Fixture(segmentRepository = segments, taskRepository = tasks)
        val conversation = f.snapshot.conversationIdentityKey()!!
        val records = ReplySegmentTaskFactory.create("interrupted", conversation, listOf("first", "second"), 100L)
        segments.save(records[0].copy(status = ReplySegmentTaskStatus.SENT, confirmationId = "first-receipt"))
        segments.save(records[1])
        val outcome = f.coordinator.confirmSendTransaction(f.batch, f.snapshot, 50L)
        assertEquals(SendConfirmationResult.UNKNOWN, outcome.status)
        assertNull(outcome.finalSendConfirmationId)
        assertTrue(f.coordinator.isConversationReturnBlocked)
        assertEquals(listOf(ReplySegmentTaskStatus.SENT, ReplySegmentTaskStatus.CREATED), segments.records.values.map { it.status })
        assertEquals(0, f.calls)
        assertTrue(f.inputWriteTargets.isEmpty())
    }

    @Test fun r03aDeferralKeepsDurableRecordAndInvalidatesLateSendCompletion() {
        val segments = SegmentLedger()
        val tasks = TaskLedger()
        var completed: (() -> Unit)? = null
        var submitted = 0
        val f = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String,
                                   onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                submitted++
                completed = { onGestureResult(com.freedom.core.accessibility.gesture.GestureExecutionResult(
                    "test-send-gesture", com.freedom.core.accessibility.gesture.GestureExecutionStatus.COMPLETED)) }
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
            }
        }, segments, tasks)
        f.now = 100L
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        val record = segments.records.values.single()
        val owner = tasks.records.values.single()
        val writes = f.inputWriteTargets.size
        assertEquals(ReplySegmentTaskStatus.SENT_UNCONFIRMED, record.status)
        assertTrue(f.coordinator.isSendConfirmationPending)
        assertTrue(f.coordinator.deferPrivateUnconfirmedSendForManualReturn())
        assertFalse(f.coordinator.isSendConfirmationPending)
        assertFalse(f.coordinator.isConversationReturnBlocked)
        assertEquals(record, segments.records.values.single())
        assertEquals(owner, tasks.records.values.single())
        requireNotNull(completed).invoke()
        f.drain()
        assertEquals(0, f.completionObservationRequests)
        assertEquals(1, submitted)
        assertEquals(writes, f.inputWriteTargets.size)
        assertFalse(f.coordinator.deferPrivateUnconfirmedSendForManualReturn())
    }

    @Test fun r03aMissingDurableEvidenceCannotReleaseOriginalSendHold() {
        val segments = SegmentLedger()
        val tasks = TaskLedger()
        val f = Fixture(submittedSendPort(), segments, tasks)
        f.now = 100L
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        val record = segments.records.values.single()
        segments.save(record.copy(sendAttemptStartedAt = null))
        val owner = tasks.records.values.single()
        assertFalse(f.coordinator.deferPrivateUnconfirmedSendForManualReturn())
        assertTrue(f.coordinator.isSendConfirmationPending)
        assertTrue(f.coordinator.isConversationReturnBlocked)
        assertEquals(ReplySegmentTaskStatus.SENT_UNCONFIRMED, segments.records.values.single().status)
        assertEquals(owner, tasks.records.values.single())
        assertTrue(f.logs.any { it.contains("DEFER_JOURNAL_NOT_VERIFIED") })
    }

    @Test fun r03UnprovableHistoricalSendRetainsUnknownInsteadOfArchivingSuccess() {
        val segments = SegmentLedger()
        val tasks = TaskLedger()
        val f = Fixture(submittedSendPort(), segments, tasks)
        f.now = 100L
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        assertTrue(f.coordinator.deferPrivateUnconfirmedSendForManualReturn())
        f.activatePrivateHistory()
        val originalKey = tasks.records.values.single().requestKey
        val record = segments.records.values.single()
        segments.save(record.copy(sendAttemptStartedAt = null))
        val result = f.coordinator.confirmSendTransaction(f.batch, f.snapshot, 50L, originalKey)
        assertEquals(SendConfirmationResult.UNKNOWN, result.status)
        assertNull(result.finalSendConfirmationId)
        assertEquals(record.status, segments.records.values.single().status)
        assertEquals(1, f.calls)
    }

    @Test fun r03cLegacyUncertainArchiveCannotProduceSuccessfulVisitReceipt() {
        val segments = SegmentLedger()
        val tasks = TaskLedger()
        val f = Fixture(segmentRepository = segments, taskRepository = tasks)
        f.activatePrivateHistory()
        val ownerKey = "a".repeat(64)
        val conversation = f.snapshot.conversationIdentityKey()!!
        val record = ReplySegmentTaskFactory.create("legacy-archive", conversation, listOf("sent"), 100L).single()
        val archiveId = java.security.MessageDigest.getInstance("SHA-256")
            .digest("legacy-archive|$conversation|UNCERTAIN_ARCHIVED".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        segments.save(record.copy(status = ReplySegmentTaskStatus.SENT, sentAt = 110L, confirmationId = archiveId, sendRequestKey = ownerKey))
        tasks.save(ReplyTaskRecord(ownerKey, conversation, "original-logical-message", "revision",
            ReplyTaskStatus.SENT, "legacy-archive", 110L))
        val result = f.coordinator.confirmSendTransaction(f.batch, f.snapshot, 50L, ownerKey)
        assertEquals(SendConfirmationResult.UNKNOWN, result.status)
        assertNull(result.finalSendConfirmationId)
        assertEquals(archiveId, segments.records.values.single().confirmationId)
        assertEquals(0, f.calls)
        assertTrue(f.inputWriteTargets.isEmpty())
    }

    @Test fun r03cDeferredPrivateSendRegistersOnlyAfterTwoFreshMatchingReads() {
        val segments = SegmentLedger()
        val tasks = TaskLedger()
        var submitted = 0
        val f = Fixture(submittedSendPort { submitted++ }, segments, tasks)
        f.now = 100L
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        assertTrue(f.coordinator.deferPrivateUnconfirmedSendForManualReturn())
        f.activatePrivateHistory()
        val originalKey = tasks.records.values.single().requestKey
        val outgoing = ChatMessage("historical-new-outgoing", ChatMessageDirection.OUTGOING,
            ChatMessageType.TEXT, "你好呀", ScreenRect(0, 10, 100, 30),
            DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, MessageContentQuality.VERIFIED)
        val after = f.batch.copy(messages = listOf(outgoing), capturedAtMillis = 101L)
        assertEquals(SendConfirmationResult.WAITING,
            f.coordinator.confirmSendTransaction(after, f.snapshot, 50L, originalKey).status)
        assertEquals(SendConfirmationResult.WAITING,
            f.coordinator.confirmSendTransaction(after.copy(capturedAtMillis = 102L), f.snapshot, 50L, originalKey).status)
        assertEquals(ReplySegmentTaskStatus.SENT_UNCONFIRMED, segments.records.values.single().status)
        val confirmed = f.coordinator.confirmSendTransaction(after.copy(capturedAtMillis = 103L), f.snapshot, 50L, originalKey)
        assertEquals(SendConfirmationResult.CONFIRMED, confirmed.status)
        assertTrue(confirmed.finalSendConfirmationId?.isNotBlank() == true)
        assertEquals(ReplySegmentTaskStatus.SENT, segments.records.values.single().status)
        assertEquals(ReplyTaskStatus.SENT, tasks.records.values.single().status)
        assertEquals(1, submitted)
        assertEquals(1, f.calls)
    }

    @Test fun r03eOriginalPrivateSendWithVisitScopeUsesLiveDiffAndKeepsSegmentOrder() {
        val segments = SegmentLedger()
        val tasks = TaskLedger()
        val submitted = mutableListOf<String>()
        lateinit var f: Fixture
        f = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                submitted += expectedText
                f.text = ""
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
            }
        }, segments, tasks)
        f.now = 100L
        f.modelOutput = """{"action":"REPLY","reason":"OK","draft":"第一条消息\n第二条消息"}"""
        val old = ChatMessage("old-own", ChatMessageDirection.OUTGOING, ChatMessageType.TEXT,
            "第一条消息", ScreenRect(0, 0, 100, 8),
            DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, MessageContentQuality.VERIFIED)
        val before = f.batch.copy(messages = listOf(old) + f.batch.messages)
        assertTrue(f.coordinator.generateVisibleDraft(before, f.snapshot))
        f.drain()
        assertEquals(listOf("第一条消息"), submitted)
        val afterOldOnly = before.copy(capturedAtMillis = 101L)
        // The manual-visit scope must not authorize an old outgoing bubble or replay.
        assertEquals(SendConfirmationResult.WAITING,
            f.coordinator.confirmSendTransaction(afterOldOnly, f.snapshot, 50L).status)
        assertEquals(ReplySegmentTaskStatus.SENT_UNCONFIRMED, segments.records.values.first().status)
        assertEquals(ReplySegmentTaskStatus.CREATED, segments.records.values.last().status)
        val first = old.copy(id = "new-own-first", content = "第一条\n消息",
            bounds = ScreenRect(0, 40, 100, 80))
        val afterFirst = before.copy(messages = before.messages + first, capturedAtMillis = 102L)
        val partial = f.coordinator.confirmSendTransaction(afterFirst, f.snapshot, 50L)
        assertEquals(SendConfirmationResult.WAITING, partial.status)
        assertNull(partial.finalSendConfirmationId)
        assertEquals(ReplySegmentTaskStatus.SENT, segments.records.values.first().status)
        assertEquals(ReplySegmentTaskStatus.CREATED, segments.records.values.last().status)
        assertEquals(afterFirst.effectiveObservationBatchId, f.coordinator.nextSegmentConfirmedObservationId)
        assertEquals(listOf("第一条消息"), submitted)
        assertEquals(SendConfirmationResult.WAITING,
            f.coordinator.confirmSendTransaction(afterFirst.copy(capturedAtMillis = 103L), f.snapshot, 50L).status)
        f.drain()
        assertEquals(listOf("第一条消息", "第二条消息"), submitted)
        val second = first.copy(id = "new-own-second", content = "第二条\n消息",
            bounds = ScreenRect(0, 90, 100, 130))
        val completed = f.coordinator.confirmSendTransaction(
            afterFirst.copy(messages = afterFirst.messages + second, capturedAtMillis = 104L), f.snapshot, 50L)
        assertEquals(SendConfirmationResult.CONFIRMED, completed.status)
        assertTrue(completed.finalSendConfirmationId?.isNotBlank() == true)
        assertEquals(listOf(ReplySegmentTaskStatus.SENT, ReplySegmentTaskStatus.SENT),
            segments.records.values.map { it.status })
        assertEquals(ReplyTaskStatus.SENT, tasks.records.values.single().status)
        assertEquals(1, f.calls)
        assertEquals(2, submitted.size)
    }

    @Test fun r03eRehydratedPrivateSendWithVisitScopeStillNeedsExactContentAndTwoReads() {
        val segments = SegmentLedger()
        val tasks = TaskLedger()
        var submitted = 0
        val f = Fixture(submittedSendPort { submitted++ }, segments, tasks)
        f.now = 100L
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        assertTrue(f.coordinator.deferPrivateUnconfirmedSendForManualReturn())
        f.activatePrivateHistory()
        val originalKey = tasks.records.values.single().requestKey
        val outgoing = ChatMessage("historical-new-outgoing", ChatMessageDirection.OUTGOING,
            ChatMessageType.TEXT, "你好\n呀", ScreenRect(0, 10, 100, 30),
            DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, MessageContentQuality.VERIFIED)
        val after = f.batch.copy(messages = listOf(outgoing), capturedAtMillis = 101L)
        // Rehydrate the journal, then reject the non-exact OCR text.
        assertEquals(SendConfirmationResult.WAITING,
            f.coordinator.confirmSendTransaction(after, f.snapshot, 50L, originalKey).status)
        assertEquals(SendConfirmationResult.WAITING,
            f.coordinator.confirmSendTransaction(after.copy(capturedAtMillis = 102L), f.snapshot, 50L, originalKey).status)
        assertEquals(ReplySegmentTaskStatus.SENT_UNCONFIRMED, segments.records.values.single().status)
        val exact = after.copy(messages = listOf(outgoing.copy(content = "你好呀")), capturedAtMillis = 103L)
        assertEquals(SendConfirmationResult.WAITING,
            f.coordinator.confirmSendTransaction(exact, f.snapshot, 50L, originalKey).status)
        assertEquals(ReplySegmentTaskStatus.SENT_UNCONFIRMED, segments.records.values.single().status)
        val confirmed = f.coordinator.confirmSendTransaction(exact.copy(capturedAtMillis = 104L), f.snapshot, 50L, originalKey)
        assertEquals(SendConfirmationResult.CONFIRMED, confirmed.status)
        assertTrue(confirmed.finalSendConfirmationId?.isNotBlank() == true)
        assertEquals(ReplySegmentTaskStatus.SENT, segments.records.values.single().status)
        assertEquals(ReplyTaskStatus.SENT, tasks.records.values.single().status)
        assertEquals(1, submitted)
        assertEquals(1, f.calls)
    }

    private fun wrappedSendBatch(
        f: Fixture, message: ChatMessage, at: Long, first: String = "你好", second: String = "呀"
    ): ChatMessageBatch {
        val row = requireNotNull(message.observationRowIndex)
        val raw = "$first\n$second"
        val tokens = listOf(
            OcrContentToken(OcrContentKind.TEXT, OcrTokenStatus.RECOGNIZED, first,
                OcrTokenSource.OCR_LINE, 0, OcrContentRect(3, 5, 65, 25)),
            OcrContentToken(OcrContentKind.TEXT, OcrTokenStatus.RECOGNIZED, second,
                OcrTokenSource.OCR_LINE, 1, OcrContentRect(3, 30, 35, 50))
        )
        return f.batch.copy(messages = listOf(message), capturedAtMillis = at,
            coordinateListBounds = ScreenRect(0, 0, 300, 300),
            completeTailRowBounds = message.bounds,
            ocrTargets = listOf(ChatMessageOcrTarget(row, message.bounds, message.bounds, message.bounds, null,
                explicitDirectionHint = ChatMessageDirection.OUTGOING,
                identityDirectionHint = ChatMessageDirection.OUTGOING)),
            ocrAttempted = true, ocrAttemptedTargetCount = 1, ocrRecognizedTargetCount = 1,
            ocrSampleTextByRowIndex = mapOf(row to raw),
            ocrLineCountByRowIndex = mapOf(row to 2),
            ocrTokensByRowIndex = mapOf(row to tokens),
            ocrTextProjectionsByRowIndex = mapOf(row to OcrTextProjection(raw,
                OcrTextProjectionStatus.COMPLETE, listOf(0, 1), emptyList())))
    }

    @Test fun r03e2WrapEvidenceRequiresExactSingleLineDraftAndCompleteOrderedRow() {
        val f = Fixture()
        val message = ChatMessage("new-row", ChatMessageDirection.OUTGOING, ChatMessageType.TEXT,
            "你好\n呀", ScreenRect(0, 40, 100, 100),
            DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, MessageContentQuality.VERIFIED, observationRowIndex = 3)
        val batch = wrappedSendBatch(f, message, 101L)
        val hash = ReplySegmentTaskFactory.create("request", "conversation", listOf("你好呀"), 1L).single().segmentContentHash
        fun matches(current: ChatMessageBatch = batch, candidate: ChatMessage = message,
                    expected: String = "你好呀", expectedHash: String = hash) =
            f.coordinator.matchesWrappedSendText(current, candidate, expected, expectedHash)
        assertTrue(matches())
        assertFalse(matches(expected = "你好 呀"))
        assertFalse(matches(expected = "你好呀！"))
        assertFalse(matches(expected = "你好\n呀"))
        assertFalse(matches(expectedHash = "wrong"))
        assertFalse(matches(batch.copy(ocrAttempted = false)))
        assertFalse(matches(batch.copy(ocrFailedTargetCount = 1)))
        assertFalse(matches(batch.copy(truncated = true)))
        assertFalse(matches(batch.copy(coordinateSpaceReliable = false)))
        assertFalse(matches(batch.copy(ocrSampleTextByRowIndex = emptyMap())))
        assertFalse(matches(batch.copy(ocrLineCountByRowIndex = mapOf(3 to 1))))
        assertFalse(matches(batch.copy(ocrTextProjectionsByRowIndex = emptyMap())))
        assertFalse(matches(batch.copy(ocrTargets = emptyList())))
        val tokens = batch.ocrTokensByRowIndex.getValue(3)
        assertFalse(matches(batch.copy(ocrTokensByRowIndex = mapOf(3 to tokens.reversed()))))
        assertFalse(matches(batch.copy(ocrTokensByRowIndex = mapOf(3 to listOf(tokens[0],
            tokens[1].copy(lineBounds = OcrContentRect(3, 10, 35, 30)))))))
        assertFalse(matches(batch.copy(ocrTokensByRowIndex = mapOf(3 to listOf(tokens[0],
            tokens[1].copy(status = OcrTokenStatus.AMBIGUOUS))))))
        assertFalse(matches(batch.copy(messages = listOf(message, message.copy(id = "duplicate")))))
        assertFalse(matches(batch.copy(ocrTargets = batch.ocrTargets.map {
            it.copy(identityDirectionHint = ChatMessageDirection.INCOMING)
        })))
        val altered = message.copy(content = "你好\n 呀")
        assertFalse(matches(wrappedSendBatch(f, altered, 101L, second = " 呀"), altered))
        val punctuated = message.copy(content = "你好\n呀！")
        assertFalse(matches(wrappedSendBatch(f, punctuated, 101L, second = "呀！"), punctuated))
    }

    @Test fun r03e2RecoveredWrapNeedsNewLogicalRowAndTwoFreshMatchingObservations() {
        val segments = SegmentLedger()
        val tasks = TaskLedger()
        var submitted = 0
        val f = Fixture(submittedSendPort { submitted++ }, segments, tasks)
        f.now = 100L
        val old = ChatMessage("old-row", ChatMessageDirection.OUTGOING, ChatMessageType.TEXT,
            "你好呀", ScreenRect(0, 0, 100, 8), DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
            MessageContentQuality.VERIFIED)
        f.capturedPrivateOutgoingKeys = setOf("${old.stableLogicalMessageId}|${old.effectiveContentRevision}")
        assertTrue(f.coordinator.generateVisibleDraft(f.batch.copy(messages = listOf(old) + f.batch.messages), f.snapshot))
        f.drain()
        assertTrue(f.coordinator.deferPrivateUnconfirmedSendForManualReturn())
        f.activatePrivateHistory()
        val originalKey = tasks.records.values.single().requestKey
        val oldWrapped = old.copy(content = "你好\n呀", bounds = ScreenRect(0, 40, 100, 100), observationRowIndex = 3)
        val oldObservation = wrappedSendBatch(f, oldWrapped, 101L)
        assertEquals(SendConfirmationResult.WAITING,
            f.coordinator.confirmSendTransaction(oldObservation, f.snapshot, 50L, originalKey).status)
        assertEquals(SendConfirmationResult.WAITING,
            f.coordinator.confirmSendTransaction(oldObservation.copy(capturedAtMillis = 102L), f.snapshot, 50L, originalKey).status)
        assertEquals(ReplySegmentTaskStatus.SENT_UNCONFIRMED, segments.records.values.single().status)
        val fresh = wrappedSendBatch(f, oldWrapped.copy(id = "new-row"), 103L)
        assertEquals(SendConfirmationResult.WAITING,
            f.coordinator.confirmSendTransaction(fresh, f.snapshot, 50L, originalKey).status)
        assertEquals(ReplySegmentTaskStatus.SENT_UNCONFIRMED, segments.records.values.single().status)
        val confirmed = f.coordinator.confirmSendTransaction(fresh.copy(capturedAtMillis = 104L), f.snapshot, 50L, originalKey)
        assertEquals(SendConfirmationResult.CONFIRMED, confirmed.status)
        assertTrue(confirmed.finalSendConfirmationId?.isNotBlank() == true)
        assertEquals(ReplySegmentTaskStatus.SENT, segments.records.values.single().status)
        assertEquals(1, submitted)
        assertEquals(1, f.calls)
    }

    @Test fun r03e2LegacyJournalWithoutLogicalBaselineStillRequiresExactText() {
        val segments = SegmentLedger()
        val tasks = TaskLedger()
        var submitted = 0
        val f = Fixture(submittedSendPort { submitted++ }, segments, tasks)
        f.now = 100L
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        assertTrue(f.coordinator.deferPrivateUnconfirmedSendForManualReturn())
        f.activatePrivateHistory()
        val originalKey = tasks.records.values.single().requestKey
        val record = segments.records.values.single()
        segments.save(record.copy(preSendOutgoingKeyHashes = emptySet()))
        val outgoing = ChatMessage("new-row", ChatMessageDirection.OUTGOING, ChatMessageType.TEXT,
            "你好\n呀", ScreenRect(0, 40, 100, 100), DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
            MessageContentQuality.VERIFIED, observationRowIndex = 3)
        val wrapped = wrappedSendBatch(f, outgoing, 101L)
        assertEquals(SendConfirmationResult.WAITING, f.coordinator.confirmSendTransaction(wrapped, f.snapshot, 50L, originalKey).status)
        assertEquals(SendConfirmationResult.WAITING,
            f.coordinator.confirmSendTransaction(wrapped.copy(capturedAtMillis = 102L), f.snapshot, 50L, originalKey).status)
        assertEquals(ReplySegmentTaskStatus.SENT_UNCONFIRMED, segments.records.values.single().status)
        val exact = wrapped.copy(messages = listOf(outgoing.copy(content = "你好呀")), capturedAtMillis = 103L)
        assertEquals(SendConfirmationResult.WAITING, f.coordinator.confirmSendTransaction(exact, f.snapshot, 50L, originalKey).status)
        assertEquals(SendConfirmationResult.CONFIRMED,
            f.coordinator.confirmSendTransaction(exact.copy(capturedAtMillis = 104L), f.snapshot, 50L, originalKey).status)
        assertEquals(1, submitted)
    }

    @Test fun r03e2WrappedExistingBubbleBlocksPendingComposerRestore() {
        val segments = SegmentLedger()
        val tasks = TaskLedger()
        val first = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit) =
                ChatDraftInputResult(ChatDraftInputStatus.SEND_CONTROL_NOT_FOUND, "SEND_CONTROL_NOT_READY")
        }, segments, tasks)
        assertTrue(first.coordinator.generateVisibleDraft(first.batch, first.snapshot))
        repeat(8) { if (segments.records.values.none { it.status == ReplySegmentTaskStatus.PENDING_SEND }) first.step() }
        assertEquals(ReplySegmentTaskStatus.PENDING_SEND, segments.records.values.single().status)
        first.coordinator.resetForRuntimeReset()
        var replayed = 0
        val restored = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                replayed++
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
            }
        }, segments, tasks)
        restored.text = "你好呀"
        val old = ChatMessage("existing-wrapped", ChatMessageDirection.OUTGOING, ChatMessageType.TEXT,
            "你好\n呀", ScreenRect(0, 0, 100, 60), DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
            MessageContentQuality.VERIFIED, observationRowIndex = 0)
        val incoming = restored.batch.messages.single().copy(bounds = ScreenRect(0, 80, 100, 110))
        // Include valid current-window evidence for the latest incoming as well, so
        // draft admission cannot reject the test before it reaches the restore guard.
        val incomingToken = OcrContentToken(OcrContentKind.TEXT, OcrTokenStatus.RECOGNIZED, "你好",
            OcrTokenSource.OCR_LINE, 0, OcrContentRect(3, 5, 65, 25))
        val wrapped = wrappedSendBatch(restored, old, 101L)
        val before = wrapped.copy(
            messages = listOf(old, incoming.copy(observationRowIndex = 1)),
            completeTailRowBounds = incoming.bounds,
            ocrTokensByRowIndex = wrapped.ocrTokensByRowIndex + (1 to listOf(incomingToken)),
            ocrTextProjectionsByRowIndex = wrapped.ocrTextProjectionsByRowIndex +
                (1 to OcrTextProjection("你好", OcrTextProjectionStatus.COMPLETE, listOf(0), emptyList())))
        val key = requireNotNull(restored.coordinator.privateVisibleReplyRequestKey(before, restored.snapshot))
        assertTrue(tasks.records.containsKey(key))
        assertFalse(restored.coordinator.generateVisibleDraft(before, restored.snapshot, recoveredPrivateRequestKey = key))
        assertTrue(restored.logs.any { it.contains("PRIVATE_PENDING_RESTORE_QUEUE_NOT_VERIFIED") })
        assertFalse(restored.coordinator.isSendControlRecoveryPending)
        assertEquals(ReplySegmentTaskStatus.PENDING_SEND, segments.records.values.single().status)
        assertEquals(0, replayed)
        assertEquals(0, restored.calls)
        assertTrue(restored.inputWriteTargets.isEmpty())
    }

    @Test fun r04cObservedJournalRequiresExactLinkedRequestEvenWithSameTitleAndTime() {
        val segments = SegmentLedger()
        val tasks = TaskLedger()
        val f = Fixture(submittedSendPort(), segments, tasks)
        f.now = 100L
        val key = requireNotNull(f.coordinator.privateVisibleReplyRequestKey(f.batch, f.snapshot))
        assertTrue(f.coordinator.observedPrivateJournalAdmitted(f.batch, f.snapshot, 50L, null))
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        assertTrue(f.coordinator.deferPrivateUnconfirmedSendForManualReturn())
        assertFalse(f.coordinator.observedPrivateJournalAdmitted(f.batch, f.snapshot, 50L, null))
        assertFalse(f.coordinator.observedPrivateJournalAdmitted(f.batch, f.snapshot, 50L, "b".repeat(64)))
        assertFalse(f.coordinator.observedPrivateJournalAdmitted(f.batch, f.snapshot, 150L, key))
        assertTrue(f.coordinator.observedPrivateJournalAdmitted(f.batch, f.snapshot, 50L, key))
        val conversation = f.snapshot.conversationIdentityKey()!!
        val other = ReplySegmentTaskFactory.create("different-contact", conversation, listOf("sent"), 110L).single()
        segments.save(other.copy(status = ReplySegmentTaskStatus.SENT, confirmationId = "other-receipt",
            sendRequestKey = "other-owner"))
        tasks.save(ReplyTaskRecord("other-owner", conversation, "other-message", "revision",
            ReplyTaskStatus.SENT, "different-contact", 111L))
        assertFalse(f.coordinator.observedPrivateJournalAdmitted(f.batch, f.snapshot, 50L, key))
        assertEquals(1, f.calls)
    }

    @Test fun r04cLinkedPendingRestoreNeverFallsThroughToNewModelWithoutExactOwner() {
        val segments = SegmentLedger()
        val tasks = TaskLedger()
        val f = Fixture(segmentRepository = segments, taskRepository = tasks)
        val wrongKey = "c".repeat(64)
        assertFalse(f.coordinator.generateVisibleDraft(f.batch, f.snapshot, recoveredPrivateRequestKey = wrongKey))
        f.drain()
        assertEquals(0, f.calls)
        assertTrue(f.inputWriteTargets.isEmpty())
        assertTrue(segments.records.isEmpty())
    }

    @Test fun r03CompleteDurableSendReceiptCanCloseInterruptedVisitWithoutNewModelOrSend() {
        val segments = SegmentLedger()
        val tasks = TaskLedger()
        val f = Fixture(segmentRepository = segments, taskRepository = tasks)
        f.activatePrivateHistory()
        val ownerKey = "a".repeat(64)
        val conversation = f.snapshot.conversationIdentityKey()!!
        val record = ReplySegmentTaskFactory.create("original-request", conversation, listOf("sent"), 100L).single()
        segments.save(record.copy(status = ReplySegmentTaskStatus.SENT, sentAt = 110L, confirmationId = "actual-final-receipt", sendRequestKey = ownerKey))
        tasks.save(ReplyTaskRecord(ownerKey, conversation, "original-logical-message", "revision",
            ReplyTaskStatus.SENT, "original-request", 110L))
        val result = f.coordinator.confirmSendTransaction(f.batch, f.snapshot, 50L, ownerKey)
        assertEquals(SendConfirmationResult.CONFIRMED, result.status)
        assertEquals("actual-final-receipt", result.finalSendConfirmationId)
        assertEquals(0, f.calls)
        assertTrue(f.inputWriteTargets.isEmpty())
    }

    @Test fun emptyOutputWithLengthFinishReasonDoesNotRetry() {
        val f = Fixture()
        f.emptyFailuresRemaining = 1
        f.emptyFinishReason = "length"
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        assertEquals(1, f.calls)
        assertFalse(f.coordinator.isPending)
        assertEquals("？？？", f.text)
    }





    @Test fun transientModelFailureRetriesOnceAfterCooldown() {
        val f = Fixture(); f.fail = true
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        assertFalse(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.now = 30_000L
        f.text = ""
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        f.now = 60_000L
        assertFalse(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        assertEquals(2, f.calls)
        assertEquals("？？？", f.text)
        assertTrue(f.logs.any { it.startsWith("AI 程序执行状态：") && it.contains("executionState=MODEL_CALL_FAILED") })
        assertFalse(f.logs.any { it.contains("action=WAIT") })
    }


    @Test fun verifiedFirstFocusFailureRetriesOnlyAfterFreshObservationAndSendsOnce() {
        var sends = 0
        val tasks = TaskLedger()
        val f = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                sends++
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
            }
        }, taskRepository = tasks)
        f.focusRejectionsRemaining = 1
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        assertEquals("", f.text)
        assertEquals(0, sends)
        assertEquals(ReplyTaskStatus.FAILED_RETRYABLE, tasks.records.values.single().status)
        assertTrue(f.logs.any { it.contains("DRAFT_INPUT_CONFIRMED_EMPTY_RETRYABLE") })

        f.now = 30_001L
        assertFalse(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        assertEquals(1, f.calls)
        val refreshed = f.batch.copy(capturedAtMillis = 2L)
        assertTrue(f.coordinator.generateVisibleDraft(refreshed, f.snapshot))
        f.drain()
        assertEquals(2, f.calls)
        assertEquals("你好呀", f.text)
        assertEquals(1, sends)
        // Never turn the same confirmed request into a second send.
        assertFalse(f.coordinator.generateVisibleDraft(refreshed.copy(capturedAtMillis = 3L), f.snapshot))
        assertEquals(1, sends)
    }

    @Test fun firstFocusRetryRejectsUserEditsAndNewOutgoingMessages() {
        val f = Fixture(taskRepository = TaskLedger())
        f.focusRejectionsRemaining = 1
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        f.now = 30_001L
        f.text = "人工输入"
        assertFalse(f.coordinator.generateVisibleDraft(f.batch.copy(capturedAtMillis = 2L), f.snapshot))
        assertEquals("人工输入", f.text)
        f.text = ""
        val outgoing = ChatMessage("new-outgoing", ChatMessageDirection.OUTGOING, ChatMessageType.TEXT,
            "已发送", ScreenRect(0, 0, 100, 9), DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
            MessageContentQuality.VERIFIED)
        assertFalse(f.coordinator.generateVisibleDraft(f.batch.copy(
            messages = f.batch.messages + outgoing, capturedAtMillis = 3L
        ), f.snapshot))
        assertEquals(1, f.calls)
        assertTrue(f.logs.any { it.contains("DRAFT_INPUT_RETRY_REQUIRES_FRESH_EMPTY_UNCHANGED_CHAT") })
    }

    @Test fun repeatedVerifiedFocusRejectionNeverLoopsOrResends() {
        var sends = 0
        val f = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                sends++
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
            }
        }, taskRepository = TaskLedger())
        f.focusRejectionsRemaining = 3
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        f.now = 30_001L
        assertTrue(f.coordinator.generateVisibleDraft(f.batch.copy(capturedAtMillis = 2L), f.snapshot))
        f.drain()
        f.now = 60_002L
        assertFalse(f.coordinator.generateVisibleDraft(f.batch.copy(capturedAtMillis = 3L), f.snapshot))
        assertEquals(2, f.calls)
        assertEquals(0, sends)
        assertEquals("", f.text)
    }



    @Test fun existingInputIsPreserved() {
        val f = Fixture(); f.text = "人工输入"
        f.coordinator.generateVisibleDraft(f.batch, f.snapshot); f.drain()
        assertEquals("人工输入", f.text)
    }

    @Test fun stoppedOrResetRequestsCannotFillInput() {
        for (reset in listOf(false, true)) {
            val f = Fixture()
            f.coordinator.generateVisibleDraft(f.batch, f.snapshot)
            if (reset) f.coordinator.resetForRuntimeReset() else f.active = false
            f.drain()
            assertEquals("", f.text)
        }
    }

    @Test fun staleWindowAndMissingCloudConfigurationConsentDoNotCallModel() {
        val f = Fixture()
        assertFalse(f.coordinator.generateVisibleDraft(f.batch.copy(windowSessionKey = "old"), f.snapshot))
        f.consent = false
        assertFalse(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        assertEquals(0, f.calls)
    }

    @Test fun buttonNotReadyKeepsOriginalMessageAndRecoversWithoutAnotherModelCall() {
        var attempts = 0
        var buttonReady = false
        val segments = SegmentLedger()
        val tasks = TaskLedger()
        val f = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                attempts++
                return if (!buttonReady) ChatDraftInputResult(ChatDraftInputStatus.SEND_CONTROL_NOT_FOUND, "SEND_CONTROL_NOT_READY")
                else ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
            }
        }, segments, tasks)
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        repeat(8) { if (attempts == 0) f.step() }
        assertEquals(1, attempts)
        assertEquals(1, f.calls)
        assertEquals("你好呀", f.text)
        assertTrue(f.coordinator.isSendControlRecoveryPending)
        assertTrue(f.coordinator.isConversationReturnBlocked)
        assertTrue(f.coordinator.isPending)
        assertEquals(ReplySegmentTaskStatus.PENDING_SEND, segments.records.values.single().status)
        assertEquals(ReplyTaskStatus.PENDING_SEND, tasks.records.values.single().status)

        // A new verified observation rebinds the pending segment, without regenerating the model.
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        assertEquals(1, f.calls)
        buttonReady = true
        f.step()
        assertEquals(2, attempts)
        assertFalse(f.coordinator.isSendControlRecoveryPending)
        assertFalse(f.coordinator.isPending)
        assertEquals(ReplySegmentTaskStatus.SENT_UNCONFIRMED, segments.records.values.single().status)
        assertTrue(f.coordinator.isConversationReturnBlocked)
        assertEquals("你好呀", f.text)
    }

    @Test fun changedComposerIsNeverOverwrittenOrSentDuringPendingRecovery() {
        var attempts = 0
        val f = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                attempts++
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_CONTROL_NOT_FOUND, "SEND_CONTROL_NOT_READY")
            }
        })
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        repeat(8) { if (attempts == 0) f.step() }
        assertEquals(1, attempts)
        f.text = "人工修改"
        f.step()
        assertEquals(1, attempts)
        assertEquals("人工修改", f.text)
        assertTrue(f.coordinator.isSendControlRecoveryPending)
        assertTrue(f.coordinator.isConversationReturnBlocked)
        f.coordinator.resetForRuntimeReset()
        f.step()
        assertEquals(1, attempts)
        assertFalse(f.coordinator.isConversationReturnBlocked)
    }

    @Test fun persistentPendingSendRestoresExactDraftWithoutModelRegeneration() {
        var firstAttempts = 0
        val segments = SegmentLedger()
        val tasks = TaskLedger()
        val first = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                firstAttempts++
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_CONTROL_NOT_FOUND, "SEND_CONTROL_NOT_READY")
            }
        }, segments, tasks)
        assertTrue(first.coordinator.generateVisibleDraft(first.batch, first.snapshot))
        repeat(8) { if (firstAttempts == 0) first.step() }
        assertEquals(1, firstAttempts)
        assertEquals(ReplySegmentTaskStatus.PENDING_SEND, segments.records.values.single().status)
        first.coordinator.resetForRuntimeReset()

        var resumedAttempts = 0
        val second = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                resumedAttempts++
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
            }
        }, segments, tasks)
        second.text = "你好呀"
        assertTrue(second.coordinator.generateVisibleDraft(second.batch, second.snapshot))
        assertEquals(0, second.calls)
        assertTrue(second.coordinator.isSendControlRecoveryPending)
        second.step()
        assertEquals(1, resumedAttempts)
        assertEquals(ReplySegmentTaskStatus.SENT_UNCONFIRMED, segments.records.values.single().status)
        assertTrue(second.coordinator.isConversationReturnBlocked)
    }

    @Test fun secondMessageButtonPendingNeverReplaysTheFirstConfirmedMessage() {
        val segments = SegmentLedger()
        val tasks = TaskLedger()
        val sentTexts = mutableListOf<String>()
        var secondReady = false
        lateinit var f: Fixture
        f = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                if (expectedText == "第二" && !secondReady) {
                    return ChatDraftInputResult(ChatDraftInputStatus.SEND_CONTROL_NOT_FOUND, "SEND_CONTROL_NOT_READY")
                }
                sentTexts += expectedText
                f.text = ""
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
            }
        }, segments, tasks)
        f.modelOutput = """{"action":"REPLY","reason":"OK","draft":"第一\n第二"}"""
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        repeat(8) { if (sentTexts.isEmpty()) f.step() }
        assertEquals(listOf("第一"), sentTexts)
        val firstOutgoing = ChatMessage("own-first", ChatMessageDirection.OUTGOING, ChatMessageType.TEXT,
            "第一", ScreenRect(0, 10, 100, 30),
            DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, MessageContentQuality.VERIFIED)
        val afterFirst = f.batch.copy(messages = listOf(firstOutgoing), capturedAtMillis = f.now + 1L)
        assertEquals(SendConfirmationResult.WAITING,
            f.coordinator.confirmSendResult(afterFirst, f.snapshot))
        assertEquals(listOf("第一"), sentTexts)
        assertTrue(f.coordinator.isSendConfirmationPending)
        assertEquals(ReplySegmentTaskStatus.CREATED, segments.records.values.last().status)
        // The original confirmation batch must never authorize another input.
        assertEquals(SendConfirmationResult.WAITING,
            f.coordinator.confirmSendResult(afterFirst, f.snapshot))
        assertTrue(f.tasks.isEmpty())
        val fresh = f.snapshot.copy(inputFieldTarget = NodeTarget(f.window, NodePath(listOf(88))))
        assertEquals(SendConfirmationResult.WAITING,
            f.coordinator.confirmSendResult(afterFirst.copy(capturedAtMillis = f.now + 2L), fresh))
        repeat(8) { if (!f.coordinator.isSendControlRecoveryPending) f.step() }
        assertTrue(f.coordinator.isSendControlRecoveryPending)
        assertEquals(listOf("第一"), sentTexts)
        assertEquals(ReplySegmentTaskStatus.SENT, segments.records.values.first().status)
        assertEquals(ReplySegmentTaskStatus.PENDING_SEND, segments.records.values.last().status)
        assertEquals(fresh.inputFieldTarget, f.inputWriteTargets.last().nodeTarget)
        secondReady = true
        f.step()
        assertEquals(listOf("第一", "第二"), sentTexts)
    }

    @Test fun multiMessageTransactionHandoffYieldsReceiptOnlyAfterFinalConfirmedSegment() {
        val segments = SegmentLedger()
        val sentTexts = mutableListOf<String>()
        lateinit var f: Fixture
        f = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                sentTexts += expectedText
                f.text = ""
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
            }
        }, segments, TaskLedger())
        f.modelOutput = """{"action":"REPLY","reason":"OK","draft":"第一\n第二"}"""
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        assertEquals(listOf("第一"), sentTexts)
        val first = ChatMessage("first-message", ChatMessageDirection.OUTGOING, ChatMessageType.TEXT,
            "第一", ScreenRect(0, 10, 100, 30),
            DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, MessageContentQuality.VERIFIED)
        val afterFirst = f.batch.copy(messages = listOf(first), capturedAtMillis = 2L)
        assertNull(f.coordinator.nextSegmentConfirmedObservationId)
        val partial = f.coordinator.confirmSendTransaction(afterFirst, f.snapshot)
        assertEquals(afterFirst.effectiveObservationBatchId, f.coordinator.nextSegmentConfirmedObservationId)
        assertEquals(SendConfirmationResult.WAITING, partial.status)
        assertNull(partial.finalSendConfirmationId)
        assertTrue(f.coordinator.isConversationReturnBlocked)
        assertEquals(listOf(ReplySegmentTaskStatus.SENT, ReplySegmentTaskStatus.CREATED),
            segments.records.values.map { it.status })
        assertNull(f.coordinator.consumeConfirmedSendId())

        val sameSnapshot = f.coordinator.confirmSendTransaction(afterFirst, f.snapshot)
        assertEquals(SendConfirmationResult.WAITING, sameSnapshot.status)
        assertNull(sameSnapshot.finalSendConfirmationId)
        assertEquals(listOf("第一"), sentTexts)
        val fresh = afterFirst.copy(capturedAtMillis = 3L)
        val advancing = f.coordinator.confirmSendTransaction(fresh, f.snapshot)
        assertNull(f.coordinator.nextSegmentConfirmedObservationId)
        assertEquals(SendConfirmationResult.WAITING, advancing.status)
        assertNull(advancing.finalSendConfirmationId)
        f.drain()
        assertEquals(listOf("第一", "第二"), sentTexts)
        val second = first.copy(id = "second-message", content = "第二")
        val finalBatch = f.batch.copy(messages = listOf(first, second), capturedAtMillis = 4L)
        val completed = f.coordinator.confirmSendTransaction(finalBatch, f.snapshot)
        assertNull(f.coordinator.nextSegmentConfirmedObservationId)
        assertEquals(SendConfirmationResult.CONFIRMED, completed.status)
        assertFalse(completed.finalSendConfirmationId.isNullOrBlank())
        assertEquals(listOf(ReplySegmentTaskStatus.SENT, ReplySegmentTaskStatus.SENT),
            segments.records.values.map { it.status })
        assertFalse(f.coordinator.isConversationReturnBlocked)
        assertNull("Final receipt must not be consumed twice", f.coordinator.consumeConfirmedSendId())
        val duplicate = f.coordinator.confirmSendTransaction(finalBatch, f.snapshot)
        assertEquals(SendConfirmationResult.NOT_PENDING, duplicate.status)
        assertNull(duplicate.finalSendConfirmationId)
    }

    @Test fun partialOrUnknownSendTransactionCannotCarryFinalReceipt() {
        assertTrue(runCatching {
            ReplySendTransactionOutcome(SendConfirmationResult.WAITING, "must-not-be-final")
        }.isFailure)
        assertTrue(runCatching {
            ReplySendTransactionOutcome(SendConfirmationResult.UNKNOWN, "must-not-be-final")
        }.isFailure)
        assertTrue(runCatching {
            ReplySendTransactionOutcome(SendConfirmationResult.NOT_PENDING, "must-not-be-final")
        }.isFailure)
    }

    @Test fun identicalMessageSegmentsNeedTwoDistinctConfirmedOutgoingBubbles() {
        val segments = SegmentLedger()
        val tasks = TaskLedger()
        val sentTexts = mutableListOf<String>()
        lateinit var f: Fixture
        f = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                sentTexts += expectedText
                f.text = ""
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
            }
        }, segments, tasks)
        f.modelOutput = """{"action":"REPLY","reason":"OK","draft":"一样\n一样"}"""
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        assertEquals(listOf("一样"), sentTexts)
        val first = ChatMessage("own-one", ChatMessageDirection.OUTGOING, ChatMessageType.TEXT,
            "一样", ScreenRect(0, 10, 100, 30),
            DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, MessageContentQuality.VERIFIED)
        val afterFirst = f.batch.copy(messages = listOf(first), capturedAtMillis = 2L)
        assertEquals(SendConfirmationResult.WAITING, f.coordinator.confirmSendResult(afterFirst, f.snapshot))
        assertTrue(f.coordinator.isConversationReturnBlocked)
        assertEquals(ReplySegmentTaskStatus.CREATED, segments.records.values.last().status)
        assertEquals(SendConfirmationResult.WAITING,
            f.coordinator.confirmSendResult(afterFirst.copy(capturedAtMillis = 3L), f.snapshot))
        f.drain()
        assertEquals(listOf("一样", "一样"), sentTexts)
        assertEquals(ReplySegmentTaskStatus.SENT_UNCONFIRMED, segments.records.values.last().status)
        // The first bubble is already in the sent-message baseline, even with identical text.
        assertEquals(SendConfirmationResult.WAITING,
            f.coordinator.confirmSendResult(afterFirst.copy(capturedAtMillis = 4L), f.snapshot))
        assertTrue(f.coordinator.isConversationReturnBlocked)
        val second = first.copy(id = "own-two")
        assertEquals(SendConfirmationResult.CONFIRMED,
            f.coordinator.confirmSendResult(afterFirst.copy(messages = listOf(first, second), capturedAtMillis = 5L), f.snapshot))
        assertEquals(listOf(ReplySegmentTaskStatus.SENT, ReplySegmentTaskStatus.SENT),
            segments.records.values.map { it.status })
        assertFalse(f.coordinator.isConversationReturnBlocked)
        assertEquals(1, f.calls)
    }

    @Test fun nextMessageWaitsForVerifiedEmptyComposerAndCorrectChatAndResetCancelsIt() {
        val segments = SegmentLedger()
        lateinit var f: Fixture
        val sentTexts = mutableListOf<String>()
        f = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                sentTexts += expectedText
                f.text = ""
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
            }
        }, segments, TaskLedger())
        f.modelOutput = """{"action":"REPLY","reason":"OK","draft":"一号\n二号"}"""
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        val first = ChatMessage("first", ChatMessageDirection.OUTGOING, ChatMessageType.TEXT,
            "一号", ScreenRect(0, 10, 100, 30),
            DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, MessageContentQuality.VERIFIED)
        val afterFirst = f.batch.copy(messages = listOf(first), capturedAtMillis = 2L)
        assertEquals(SendConfirmationResult.WAITING, f.coordinator.confirmSendResult(afterFirst, f.snapshot))
        f.text = "人工草稿"
        assertEquals(SendConfirmationResult.WAITING,
            f.coordinator.confirmSendResult(afterFirst.copy(capturedAtMillis = 3L), f.snapshot))
        assertEquals(listOf("一号"), sentTexts)
        f.text = ""
        assertEquals(SendConfirmationResult.WAITING,
            f.coordinator.confirmSendResult(afterFirst.copy(capturedAtMillis = 4L),
                f.snapshot.copy(chatTitleText = "另一个聊天")))
        assertEquals(listOf("一号"), sentTexts)
        assertEquals(SendConfirmationResult.WAITING,
            f.coordinator.confirmSendResult(afterFirst.copy(capturedAtMillis = 5L), f.snapshot))
        f.coordinator.resetForRuntimeReset()
        f.drain()
        assertEquals(listOf("一号"), sentTexts)
        assertEquals(ReplySegmentTaskStatus.CREATED, segments.records.values.last().status)
    }

    @Test fun unknownFirstMessageCannotStartLaterSegments() {
        val sentTexts = mutableListOf<String>()
        lateinit var f: Fixture
        f = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                sentTexts += expectedText
                f.text = ""
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
            }
        }, SegmentLedger(), TaskLedger())
        f.modelOutput = """{"action":"REPLY","reason":"OK","draft":"先发\n再发"}"""
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        val after = f.batch.copy(capturedAtMillis = 2L)
        assertEquals(SendConfirmationResult.WAITING, f.coordinator.confirmSendResult(after, f.snapshot))
        assertEquals(SendConfirmationResult.UNKNOWN, f.coordinator.confirmSendResult(after, f.snapshot))
        assertTrue(f.coordinator.isSendConfirmationPending)
        assertEquals(listOf("先发"), sentTexts)
        assertEquals(1, f.calls)
    }

    @Test fun rejectedSegmentPersistenceNeverAdvancesNextMessage() {
        var rejectSent = true
        val receiptAttempts = mutableListOf<String?>()
        val ledger = object : ReplySegmentTaskRepository {
            private val records = linkedMapOf<String, ReplySegmentTaskRecord>()
            override fun find(taskId: String) = records[taskId]
            override fun findByRequest(requestId: String) = records.values.filter { it.requestId == requestId }
            override fun findByConversation(conversationKey: String) = records.values.filter { it.conversationKey == conversationKey }
            override fun save(record: ReplySegmentTaskRecord) { records[record.taskId] = record }
            override fun update(record: ReplySegmentTaskRecord): Boolean {
                if (record.status == ReplySegmentTaskStatus.SENT) {
                    receiptAttempts += record.confirmationId
                    if (rejectSent) return false
                }
                val current = records[record.taskId] ?: return false
                if (!ReplySegmentTaskTransitions.isAllowed(current.status, record.status)) return false
                records[record.taskId] = record
                return true
            }
        }
        val sentTexts = mutableListOf<String>()
        lateinit var f: Fixture
        f = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                sentTexts += expectedText
                f.text = ""
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
            }
        }, ledger, TaskLedger())
        f.modelOutput = """{"action":"REPLY","reason":"OK","draft":"第一\n第二"}"""
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        val outgoing = ChatMessage("own", ChatMessageDirection.OUTGOING, ChatMessageType.TEXT,
            "第一", ScreenRect(0, 10, 100, 30),
            DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, MessageContentQuality.VERIFIED)
        val observed = f.batch.copy(messages = listOf(outgoing), capturedAtMillis = 2L)
        val writesBefore = f.inputWriteTargets.size
        assertEquals(SendConfirmationResult.WAITING,
            f.coordinator.confirmSendResult(observed, f.snapshot))
        f.drain()
        assertEquals(listOf("第一"), sentTexts)
        assertTrue(f.coordinator.isConversationReturnBlocked)
        assertTrue(f.coordinator.isSendConfirmationPending)
        assertEquals(writesBefore, f.inputWriteTargets.size)
        assertEquals(SendConfirmationResult.WAITING,
            f.coordinator.confirmSendResult(observed.copy(capturedAtMillis = 3L), f.snapshot))
        f.drain()
        assertEquals(listOf("第一"), sentTexts)
        assertEquals(writesBefore, f.inputWriteTargets.size)
        assertTrue(f.coordinator.isConversationReturnBlocked)
        assertTrue(f.coordinator.isSendConfirmationPending)
        assertTrue(f.logs.any { it.contains("SEGMENT_RECEIPT_NOT_CONFIRMED") })
        assertNull(f.coordinator.consumeConfirmedSendId())
        assertEquals(2, receiptAttempts.size)
        val originalReceipt = requireNotNull(receiptAttempts.first())
        assertEquals(listOf(originalReceipt, originalReceipt), receiptAttempts)

        // Recovery must persist that exact original receipt, then wait for a new
        // verified composer observation before writing or sending the second segment.
        rejectSent = false
        assertEquals(SendConfirmationResult.WAITING,
            f.coordinator.confirmSendResult(observed.copy(capturedAtMillis = 4L), f.snapshot))
        f.drain()
        assertEquals(listOf(originalReceipt, originalReceipt, originalReceipt), receiptAttempts)
        val records = ledger.findByRequest(f.decisionRequests.single().requestId).sortedBy { it.segmentIndex }
        assertEquals(ReplySegmentTaskStatus.SENT, records.first().status)
        assertEquals(originalReceipt, records.first().confirmationId)
        assertEquals(ReplySegmentTaskStatus.CREATED, records.last().status)
        assertEquals(writesBefore, f.inputWriteTargets.size)
        assertEquals(listOf("第一"), sentTexts)
        assertTrue(f.coordinator.isConversationReturnBlocked)
        assertNull(f.coordinator.consumeConfirmedSendId())
        assertEquals(SendConfirmationResult.WAITING,
            f.coordinator.confirmSendResult(observed.copy(capturedAtMillis = 5L), f.snapshot))
        f.drain()
        assertEquals(listOf("第一", "第二"), sentTexts)
        val second = outgoing.copy(id = "own-second", content = "第二")
        assertEquals(SendConfirmationResult.CONFIRMED,
            f.coordinator.confirmSendResult(observed.copy(messages = listOf(outgoing, second), capturedAtMillis = 6L), f.snapshot))
        val finalRecords = ledger.findByRequest(f.decisionRequests.single().requestId).sortedBy { it.segmentIndex }
        assertEquals(listOf(ReplySegmentTaskStatus.SENT, ReplySegmentTaskStatus.SENT), finalRecords.map { it.status })
        assertEquals(originalReceipt, finalRecords.first().confirmationId)
        assertNotEquals(originalReceipt, finalRecords.last().confirmationId)
        assertEquals(finalRecords.last().confirmationId, f.coordinator.consumeConfirmedSendId())
        assertNull(f.coordinator.consumeConfirmedSendId())
        assertFalse(f.coordinator.isConversationReturnBlocked)
        assertEquals(1, f.calls)
    }

    @Test fun unknownSendOutcomeIsNeverResubmittedByPendingRecovery() {
        val segments = SegmentLedger()
        val tasks = TaskLedger()
        var firstAttempts = 0
        val first = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                firstAttempts++
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_CONTROL_NOT_FOUND, "SEND_CONTROL_NOT_READY")
            }
        }, segments, tasks)
        assertTrue(first.coordinator.generateVisibleDraft(first.batch, first.snapshot))
        repeat(8) { if (firstAttempts == 0) first.step() }
        val record = segments.records.values.single()
        assertTrue(segments.update(record.copy(status = ReplySegmentTaskStatus.SENDING)))
        first.coordinator.resetForRuntimeReset()

        var attempted = false
        val second = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                attempted = true
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
            }
        }, segments, tasks)
        second.text = "你好呀"
        second.coordinator.generateVisibleDraft(second.batch, second.snapshot)
        assertFalse(second.coordinator.isSendControlRecoveryPending)
        assertFalse(attempted)
    }

    @Test fun returnGateReleasesAfterModelFailureAndResetsOnRuntimeReset() {
        val f = Fixture()
        f.fail = true
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        assertEquals("？？？", f.text)
        assertFalse(f.coordinator.isPending)
        assertFalse(f.coordinator.isConversationReturnBlocked)
        f.coordinator.resetForRuntimeReset()
        assertFalse(f.coordinator.isConversationReturnBlocked)
    }

    @Test fun returnGateStaysClosedAfterDraftInputButSendIsUnavailable() {
        val f = Fixture()
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        assertFalse(f.coordinator.isPending)
        assertTrue(f.coordinator.isConversationReturnBlocked)
        assertTrue(f.logs.any { it.contains("DRAFT_SEND_SEND_PORT_UNAVAILABLE") })
    }

    @Test fun platformCompletionRequestsOneReadOnlyObservationWithoutConfirmingOrResending() {
        var sends = 0
        lateinit var completed: () -> Unit
        val ledger = SegmentLedger()
        val f = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String,
                onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                sends++
                completed = { onGestureResult(com.freedom.core.accessibility.gesture.GestureExecutionResult(
                    "test-send-gesture", com.freedom.core.accessibility.gesture.GestureExecutionStatus.COMPLETED)) }
                // Exercise a platform callback delivered before the submission returns.
                completed()
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
            }
        }, ledger, TaskLedger())
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        assertEquals(1, sends)
        assertEquals(1, f.completionObservationRequests)
        assertTrue(f.coordinator.isSendConfirmationPending)
        assertTrue(f.coordinator.isConversationReturnBlocked)
        assertEquals(ReplySegmentTaskStatus.SENT_UNCONFIRMED, ledger.records.values.single().status)
        completed()
        f.drain()
        assertEquals(1, f.completionObservationRequests)
        val outgoing = ChatMessage("new-outgoing", ChatMessageDirection.OUTGOING,
            ChatMessageType.TEXT, "你好呀", ScreenRect(0, 10, 100, 30),
            DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, MessageContentQuality.VERIFIED)
        assertEquals(SendConfirmationResult.CONFIRMED, f.coordinator.confirmSendResult(
            f.batch.copy(messages = listOf(outgoing), capturedAtMillis = f.now + 1L), f.snapshot))
        assertEquals(1, sends)
        assertEquals(ReplySegmentTaskStatus.SENT, ledger.records.values.single().status)
    }

    @Test fun platformCompletionAfterRuntimeResetCannotRequestObservation() {
        lateinit var completed: () -> Unit
        val f = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String,
                onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                completed = { onGestureResult(com.freedom.core.accessibility.gesture.GestureExecutionResult(
                    "test-send-gesture", com.freedom.core.accessibility.gesture.GestureExecutionStatus.COMPLETED)) }
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
            }
        }, SegmentLedger(), TaskLedger())
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        assertTrue(f.coordinator.isSendConfirmationPending)
        assertEquals(0, f.completionObservationRequests)
        f.coordinator.resetForRuntimeReset()
        completed()
        f.drain()
        assertEquals(0, f.completionObservationRequests)
    }

    @Test fun returnGateOpensOnlyAfterNewOutgoingBubbleConfirmsSend() {
        val f = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit) =
                ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
        })
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        assertFalse(f.coordinator.isPending)
        assertTrue(f.coordinator.isConversationReturnBlocked)
        val outgoing = ChatMessage("new-outgoing", ChatMessageDirection.OUTGOING,
            ChatMessageType.TEXT, "你好呀", ScreenRect(0, 10, 100, 30),
            DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, MessageContentQuality.VERIFIED)
        val afterSend = f.batch.copy(messages = listOf(outgoing), capturedAtMillis = f.now + 1L)
        assertEquals(SendConfirmationResult.CONFIRMED, f.coordinator.confirmSendResult(afterSend, f.snapshot))
        assertFalse(f.coordinator.isConversationReturnBlocked)
    }


    @Test fun taskIsolationStillRevokesPendingCallbacksWhenUnknownJournalUpdateThrows() {
        val segments = SegmentLedger()
        val tasks = TaskLedger()
        var submitted = 0
        lateinit var completed: () -> Unit
        val first = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String,
                onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                submitted++
                completed = { onGestureResult(com.freedom.core.accessibility.gesture.GestureExecutionResult(
                    "test-send-gesture", com.freedom.core.accessibility.gesture.GestureExecutionStatus.COMPLETED)) }
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
            }
        }, segments, tasks)
        assertTrue(first.coordinator.generateVisibleDraft(first.batch, first.snapshot))
        first.drain()
        assertEquals(1, submitted)
        assertTrue(first.coordinator.isSendConfirmationPending)
        val durable = segments.records.values.single()
        assertEquals(ReplySegmentTaskStatus.SENT_UNCONFIRMED, durable.status)
        segments.failUnknownUpdate = true
        first.coordinator.resetForRuntimeReset()
        completed()
        first.drain()
        assertFalse(first.coordinator.isSendConfirmationPending)
        assertEquals(0, first.completionObservationRequests)
        assertEquals(durable, segments.records.values.single())
        assertEquals(1, submitted)
        assertTrue(first.logs.any { it.contains("UNKNOWN_JOURNAL_UPDATE_UNCONFIRMED") })
        // The original conversation still has its non-replayable send proof, even
        // though the in-memory pending flag no longer globally blocks another task.
        first.text = ""
        first.coordinator.generateVisibleDraft(first.batch, first.snapshot)
        first.drain()
        assertEquals(1, submitted)
    }

    @Test fun restoredUnknownSendRequiresTwoFreshMatchingObservationsAndNeverResends() {
        val segments = SegmentLedger()
        val tasks = TaskLedger()
        var submitted = 0
        val first = Fixture(submittedSendPort { submitted++ }, segments, tasks)
        first.now = 1L
        assertTrue(first.coordinator.generateVisibleDraft(first.batch, first.snapshot))
        first.drain()
        assertEquals(1, submitted)
        assertTrue(segments.records.values.single().sendRequestKey?.isNotBlank() == true)
        assertTrue(segments.records.values.single().sendWindowSessionKey?.isNotBlank() == true)
        first.coordinator.resetForRuntimeReset()
        assertEquals(ReplySegmentTaskStatus.UNKNOWN, segments.records.values.single().status)

        var replayed = 0
        val restored = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                replayed++
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
            }
        }, segments, tasks)
        restored.activatePrivateHistory()
        restored.now = 1L
        val originalKey = tasks.records.values.single().requestKey
        val outgoing = ChatMessage("new-outgoing", ChatMessageDirection.OUTGOING,
            ChatMessageType.TEXT, "你好呀", ScreenRect(0, 10, 100, 30),
            DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, MessageContentQuality.VERIFIED)
        val afterSend = restored.batch.copy(messages = listOf(outgoing), capturedAtMillis = 2L)
        assertEquals(SendConfirmationResult.WAITING, restored.coordinator.confirmSendTransaction(afterSend, restored.snapshot, 1L, originalKey).status)
        assertEquals(SendConfirmationResult.WAITING, restored.coordinator.confirmSendTransaction(
            afterSend.copy(capturedAtMillis = 3L), restored.snapshot, 1L, originalKey).status)
        val terminal = restored.coordinator.confirmSendTransaction(
            afterSend.copy(capturedAtMillis = 4L), restored.snapshot, 1L, originalKey)
        assertEquals(SendConfirmationResult.CONFIRMED, terminal.status)
        assertTrue(terminal.finalSendConfirmationId?.isNotBlank() == true)
        assertEquals(ReplySegmentTaskStatus.SENT, segments.records.values.single().status)
        assertEquals(ReplyTaskStatus.SENT, tasks.records.values.single().status)
        assertEquals(1, submitted)
        assertEquals(0, replayed)
        assertEquals(0, restored.calls)
        val recoveryEvents = restored.logs.filter { it.startsWith("AI 消息发送链路：") }
        val recovered = recoveryEvents.single { traceField(it, "eventType") == "MESSAGE_SEND_REHYDRATED" }
        assertEquals(AiDecisionTaskIds.PRIVATE_MESSAGES, traceField(recovered, "taskId"))
        assertEquals("RECOVERED_SYNTHETIC", traceField(recovered, "sendAttemptOrigin"))
        assertEquals("READ_ONLY_RECOVERY", traceField(recovered, "reasonCode"))
        assertEquals(1, recoveryEvents.count { traceField(it, "eventType") == "MESSAGE_SEND_COMPLETED" })
        assertTrue(recoveryEvents.all { traceField(it, "requestId") == segments.records.values.single().requestId })
    }

    @Test fun rejectedReceiptWriteSurvivesCoordinatorRecreationWithoutResending() {
        for (orderlyReset in listOf(false, true)) {
            val segments = SegmentLedger().apply { rejectSentUpdate = true }
            val tasks = TaskLedger()
            var submitted = 0
            val first = Fixture(object : ChatDraftSendPort {
                override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                    submitted++
                    return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
                }
            }, segments, tasks)
            first.now = 1L
            assertTrue(first.coordinator.generateVisibleDraft(first.batch, first.snapshot))
            first.drain()
            assertEquals(1, submitted)
            val outgoing = ChatMessage("original-receipt-bubble", ChatMessageDirection.OUTGOING,
                ChatMessageType.TEXT, "你好呀", ScreenRect(0, 10, 100, 30),
                DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, MessageContentQuality.VERIFIED)
            val original = first.batch.copy(messages = listOf(outgoing), capturedAtMillis = 2L)
            val refused = first.coordinator.confirmSendTransaction(original, first.snapshot)
            assertEquals(SendConfirmationResult.WAITING, refused.status)
            assertNull(refused.finalSendConfirmationId)
            assertTrue(first.coordinator.isConversationReturnBlocked)
            val originalReceipt = requireNotNull(segments.attemptedSentReceipts.single())
            assertEquals(ReplySegmentTaskStatus.SENT_UNCONFIRMED, segments.records.values.single().status)
            assertNull(segments.records.values.single().confirmationId)
            if (orderlyReset) first.coordinator.resetForRuntimeReset()

            var replayed = 0
            val restored = Fixture(object : ChatDraftSendPort {
                override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                    replayed++
                    return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
                }
            }, segments, tasks)
            restored.activatePrivateHistory()
            restored.now = 1L
            val originalKey = tasks.records.values.single().requestKey
            for (time in 3L..5L) {
                val waiting = restored.coordinator.confirmSendTransaction(
                    restored.batch.copy(messages = listOf(outgoing), capturedAtMillis = time), restored.snapshot, 1L, originalKey)
                assertEquals(SendConfirmationResult.WAITING, waiting.status)
                assertNull(waiting.finalSendConfirmationId)
                assertTrue(restored.coordinator.isConversationReturnBlocked)
                assertEquals(0, restored.calls)
                assertTrue(restored.inputWriteTargets.isEmpty())
                assertEquals(0, replayed)
            }
            assertTrue(segments.attemptedSentReceipts.size >= 2)
            assertTrue(segments.attemptedSentReceipts.all { it == originalReceipt })
            segments.rejectSentUpdate = false
            val terminal = restored.coordinator.confirmSendTransaction(
                restored.batch.copy(messages = listOf(outgoing), capturedAtMillis = 6L), restored.snapshot, 1L, originalKey)
            assertEquals(SendConfirmationResult.CONFIRMED, terminal.status)
            assertEquals(originalReceipt, terminal.finalSendConfirmationId)
            assertEquals(originalReceipt, segments.records.values.single().confirmationId)
            assertEquals(ReplySegmentTaskStatus.SENT, segments.records.values.single().status)
            assertEquals(ReplyTaskStatus.SENT, tasks.records.values.single().status)
            assertNull(restored.coordinator.consumeConfirmedSendId())
            assertFalse(restored.coordinator.isConversationReturnBlocked)
            assertEquals(1, submitted)
            assertEquals(0, replayed)
            assertEquals(0, restored.calls)
            assertTrue(restored.inputWriteTargets.isEmpty())
        }
    }

    @Test fun recoveredUnknownCannotConfirmIdenticalOutgoingPresentBeforeOriginalSend() {
        val segments = SegmentLedger()
        val tasks = TaskLedger()
        // The reader orders by vertical position, not insertion order. Keep the
        // historical outgoing bubble above the latest incoming row.
        val old = ChatMessage("historical", ChatMessageDirection.OUTGOING,
            ChatMessageType.TEXT, "你好呀", ScreenRect(0, 0, 100, 9),
            DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, MessageContentQuality.VERIFIED)
        val first = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit) =
                ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
        }, segments, tasks)
        val initial = first.batch.copy(messages = first.batch.messages + listOf(old))
        first.now = 1L
        assertTrue(first.coordinator.generateVisibleDraft(initial, first.snapshot))
        first.drain()
        assertTrue(segments.records.values.single().preSendOutgoingKeyHashes.isNotEmpty())
        first.coordinator.resetForRuntimeReset()

        var repeated = 0
        val restored = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                repeated++
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
            }
        }, segments, tasks)
        restored.activatePrivateHistory()
        restored.now = 1L
        val originalKey = tasks.records.values.single().requestKey
        val current = restored.batch.copy(messages = listOf(old), capturedAtMillis = 2L)
        assertEquals(SendConfirmationResult.WAITING, restored.coordinator.confirmSendTransaction(current, restored.snapshot, 1L, originalKey).status)
        assertEquals(SendConfirmationResult.WAITING, restored.coordinator.confirmSendTransaction(
            current.copy(capturedAtMillis = 3L), restored.snapshot, 1L, originalKey).status)
        assertEquals(SendConfirmationResult.UNKNOWN, restored.coordinator.confirmSendTransaction(
            current.copy(capturedAtMillis = 4L), restored.snapshot, 1L, originalKey).status)
        assertEquals(ReplySegmentTaskStatus.UNKNOWN, segments.records.values.single().status)
        assertEquals(0, repeated)
        assertFalse(restored.coordinator.generateVisibleDraft(restored.batch, restored.snapshot))
    }

    @Test fun legacyUnknownWithoutDurableSendProofCannotBeConfirmedByMatchingText() {
        val segments = SegmentLedger()
        val tasks = TaskLedger()
        val first = Fixture(submittedSendPort(), segments, tasks)
        first.now = 1L
        assertTrue(first.coordinator.generateVisibleDraft(first.batch, first.snapshot))
        first.drain()
        first.coordinator.resetForRuntimeReset()
        val old = segments.records.values.single()
        segments.records[old.taskId] = old.copy(
            sendAttemptStartedAt = null, sendWindowSessionKey = null,
            sendChatTitleHash = null, sendRequestKey = null
        )
        val restored = Fixture(segmentRepository = segments, taskRepository = tasks)
        restored.activatePrivateHistory()
        restored.now = 1L
        val originalKey = tasks.records.values.single().requestKey
        val outgoing = ChatMessage("new-outgoing", ChatMessageDirection.OUTGOING,
            ChatMessageType.TEXT, "你好呀", ScreenRect(0, 10, 100, 30),
            DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, MessageContentQuality.VERIFIED)
        assertEquals(SendConfirmationResult.UNKNOWN, restored.coordinator.confirmSendTransaction(
            restored.batch.copy(messages = listOf(outgoing), capturedAtMillis = 2L),
            restored.snapshot, 1L, originalKey).status)
        assertEquals(ReplySegmentTaskStatus.UNKNOWN, segments.records.values.single().status)
        assertTrue(restored.logs.any { it.contains("UNRESOLVED_EVIDENCE") })
    }

    @Test fun recoveredFirstMessageConfirmsThenResumesNextSegmentWithFreshComposer() {
        val segments = SegmentLedger()
        val tasks = TaskLedger()
        val sends = mutableListOf<String>()
        val first = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                sends.add(expectedText)
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
            }
        }, segments, tasks)
        first.modelOutput = """{"action":"REPLY","reason":"OK","draft":"第一\n第二"}"""
        first.now = 1L
        assertTrue(first.coordinator.generateVisibleDraft(first.batch, first.snapshot))
        first.drain()
        assertEquals(listOf("第一"), sends)
        first.coordinator.resetForRuntimeReset()

        val restored = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                sends.add(expectedText)
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
            }
        }, segments, tasks)
        restored.activatePrivateHistory()
        restored.now = 1L
        val originalKey = tasks.records.values.single().requestKey
        val firstOutgoing = ChatMessage("first-out", ChatMessageDirection.OUTGOING,
            ChatMessageType.TEXT, "第一", ScreenRect(0, 10, 100, 30),
            DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, MessageContentQuality.VERIFIED)
        val firstBatch = restored.batch.copy(messages = listOf(firstOutgoing), capturedAtMillis = 2L)
        assertEquals(SendConfirmationResult.WAITING, restored.coordinator.confirmSendResult(firstBatch, restored.snapshot, 1L, originalKey))
        assertEquals(SendConfirmationResult.WAITING, restored.coordinator.confirmSendResult(
            firstBatch.copy(capturedAtMillis = 3L), restored.snapshot, 1L, originalKey))
        assertEquals(SendConfirmationResult.WAITING, restored.coordinator.confirmSendResult(
            firstBatch.copy(capturedAtMillis = 4L), restored.snapshot, 1L, originalKey))
        assertEquals(listOf("第一"), sends)
        assertEquals(listOf(ReplySegmentTaskStatus.SENT, ReplySegmentTaskStatus.CREATED),
            segments.records.values.map { it.status })
        assertEquals(SendConfirmationResult.WAITING, restored.coordinator.confirmSendResult(
            firstBatch.copy(capturedAtMillis = 5L), restored.snapshot, 1L, originalKey))
        restored.drain()
        assertEquals(listOf("第一", "第二"), sends)
        val secondOutgoing = ChatMessage("second-out", ChatMessageDirection.OUTGOING,
            ChatMessageType.TEXT, "第二", ScreenRect(0, 30, 100, 50),
            DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, MessageContentQuality.VERIFIED)
        val last = restored.coordinator.confirmSendTransaction(
            firstBatch.copy(messages = listOf(firstOutgoing, secondOutgoing), capturedAtMillis = 6L),
            restored.snapshot, 1L, originalKey)
        assertEquals(SendConfirmationResult.CONFIRMED, last.status)
        assertTrue(last.finalSendConfirmationId?.isNotBlank() == true)
        assertEquals(listOf(ReplySegmentTaskStatus.SENT, ReplySegmentTaskStatus.SENT),
            segments.records.values.map { it.status })
    }

    @Test fun failedDurablePreSendEvidenceNeverDispatchesSendGesture() {
        val stored = SegmentLedger()
        val rejectEvidence = object : ReplySegmentTaskRepository by stored {
            override fun update(record: ReplySegmentTaskRecord): Boolean {
                if (record.status == ReplySegmentTaskStatus.SENDING &&
                    record.sendAttemptStartedAt != null) return false
                return stored.update(record)
            }
            override fun updateAndReadBack(expected: ReplySegmentTaskRecord, updated: ReplySegmentTaskRecord): Boolean {
                if (updated.status == ReplySegmentTaskStatus.SENDING &&
                    updated.sendAttemptStartedAt != null) return false
                return stored.updateAndReadBack(expected, updated)
            }
        }
        var sends = 0
        val f = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                sends++
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
            }
        }, rejectEvidence, TaskLedger())
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        assertEquals(0, sends)
        assertEquals(ReplySegmentTaskStatus.PENDING_SEND, stored.records.values.single().status)
        assertTrue(f.logs.any { it.contains("SEND_PRECHECKPOINT_NOT_DURABLE") || it.contains("NOT_DURABLE") })
    }

    @Test fun technicalPreSendFailureEmitsOnlyUnsentFailureAndDefersAfterTwoAttempts() {
        val segments = SegmentLedger()
        val tasks = TaskLedger()
        var submissions = 0
        val f = Fixture(
            segmentRepository = segments,
            taskRepository = tasks,
            backgroundExecutor = Executor {
                if (++submissions % 3 == 2) throw RejectedExecutionException("test model executor rejection")
                it.run()
            }
        )
        assertFalse(f.coordinator.generateVisibleDraft(f.batch, f.snapshot, visitToken = "greeting-visit"))
        assertEquals(1, f.preSendFailures.size)
        val first = f.preSendFailures.single()
        assertEquals("greeting-visit", first.visitToken)
        assertEquals(1, first.attempts)
        assertFalse(first.readyToDefer)
        assertEquals(30_000L, first.retryDelayMs)
        assertEquals(ReplyTaskStatus.FAILED_RETRYABLE, tasks.records.values.single().status)
        assertTrue(segments.records.isEmpty())
        assertTrue(f.coordinator.verifyGreetingPreSendFailure(first, f.snapshot))
        assertFalse(f.coordinator.isConversationReturnBlocked)

        f.now = 30_001L
        assertFalse(f.coordinator.generateVisibleDraft(
            f.batch.copy(capturedAtMillis = 2L), f.snapshot, visitToken = "greeting-visit"
        ))
        assertEquals(2, f.preSendFailures.size)
        val second = f.preSendFailures.last()
        assertEquals(2, second.attempts)
        assertTrue(second.readyToDefer)
        assertEquals(ReplyTaskStatus.FAILED_RETRYABLE, tasks.records.values.single().status)
        assertTrue(f.coordinator.verifyGreetingPreSendFailure(second, f.snapshot))
        f.text = "用户正在输入"
        assertFalse(f.coordinator.verifyGreetingPreSendFailure(second, f.snapshot))
        f.text = ""
        assertFalse(f.coordinator.generateVisibleDraft(
            f.batch.copy(capturedAtMillis = 3L), f.snapshot, visitToken = "greeting-visit"
        ))
        f.coordinator.releaseDeferredGreetingModelFailure(second)
        assertFalse(f.coordinator.generateVisibleDraft(
            f.batch.copy(capturedAtMillis = 4L), f.snapshot, visitToken = "greeting-visit"
        ))
        assertEquals(1, f.preSendFailures.last().attempts)
    }

    @Test fun modelWaitAndSubmittedSendNeverProducePreSendFailureEvent() {
        val f = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult =
                ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
        }, SegmentLedger(), TaskLedger())
        f.modelOutput = """{"action":"WAIT","reason":"SAFETY","draft":null}"""
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        assertEquals(0, f.preSendFailures.size)
        // A distinct request is used for the sending example.
        val sending = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult =
                ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
        }, SegmentLedger(), TaskLedger())
        assertTrue(sending.coordinator.generateVisibleDraft(sending.batch, sending.snapshot))
        sending.drain()
        assertTrue(sending.coordinator.isSendConfirmationPending)
        assertEquals(0, sending.preSendFailures.size)
        sending.coordinator.confirmSendResult(sending.batch.copy(capturedAtMillis = 2L), sending.snapshot)
        sending.coordinator.confirmSendResult(sending.batch.copy(capturedAtMillis = 3L), sending.snapshot)
        assertEquals(0, sending.preSendFailures.size)
    }

    @Test fun restoredUnknownNeedsConsecutiveFreshProofAfterOcrMissAndWrongWindow() {
        val segments = SegmentLedger()
        val tasks = TaskLedger()
        var originalSends = 0
        val first = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                originalSends++
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
            }
        }, segments, tasks)
        first.now = 1L
        assertTrue(first.coordinator.generateVisibleDraft(first.batch, first.snapshot))
        first.drain()
        assertEquals(1, originalSends)
        first.coordinator.resetForRuntimeReset()
        assertEquals(ReplySegmentTaskStatus.UNKNOWN, segments.records.values.single().status)

        var replayed = 0
        val restored = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                replayed++
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
            }
        }, segments, tasks)
        restored.activatePrivateHistory()
        restored.now = 1L
        val originalKey = tasks.records.values.single().requestKey
        val outgoing = ChatMessage("new-outgoing", ChatMessageDirection.OUTGOING,
            ChatMessageType.TEXT, "你好呀", ScreenRect(0, 10, 100, 30),
            DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, MessageContentQuality.VERIFIED)
        val after = restored.batch.copy(messages = listOf(outgoing), capturedAtMillis = 2L)
        fun confirm(batch: ChatMessageBatch): SendConfirmationResult =
            restored.coordinator.confirmSendTransaction(batch, restored.snapshot, 1L, originalKey).status

        assertEquals(SendConfirmationResult.WAITING, confirm(after)) // Rehydrate only.
        assertEquals(SendConfirmationResult.WAITING, confirm(after.copy(capturedAtMillis = 3L)))
        // OCR missed the outgoing bubble. Its absence is not proof of a failed send.
        assertEquals(SendConfirmationResult.WAITING, confirm(
            after.copy(messages = emptyList(), capturedAtMillis = 4L)))
        assertEquals(SendConfirmationResult.WAITING, confirm(after.copy(capturedAtMillis = 5L)))
        assertEquals(ReplySegmentTaskStatus.UNKNOWN, segments.records.values.single().status)
        assertEquals(0, replayed)
        assertEquals(SendConfirmationResult.CONFIRMED, confirm(after.copy(capturedAtMillis = 6L)))
        assertEquals(ReplySegmentTaskStatus.SENT, segments.records.values.single().status)

        // A receipt is single-use; an old OCR callback cannot report completion twice.
        val duplicate = restored.coordinator.confirmSendTransaction(
            after.copy(capturedAtMillis = 7L), restored.snapshot)
        assertEquals(SendConfirmationResult.NOT_PENDING, duplicate.status)
        assertNull(duplicate.finalSendConfirmationId)
        assertEquals(1, originalSends)
        assertEquals(0, replayed)
    }

    @Test fun recoveredUnknownWindowMismatchBreaksConsecutiveProofWithoutReplaying() {
        val segments = SegmentLedger()
        val tasks = TaskLedger()
        val first = Fixture(submittedSendPort(), segments, tasks)
        first.now = 1L
        assertTrue(first.coordinator.generateVisibleDraft(first.batch, first.snapshot))
        first.drain()
        first.coordinator.resetForRuntimeReset()
        var resent = 0
        val restored = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                resent++
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
            }
        }, segments, tasks)
        restored.activatePrivateHistory()
        restored.now = 1L
        val originalKey = tasks.records.values.single().requestKey
        val bubble = ChatMessage("bubble", ChatMessageDirection.OUTGOING,
            ChatMessageType.TEXT, "你好呀", ScreenRect(0, 10, 100, 30),
            DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, MessageContentQuality.VERIFIED)
        val valid = restored.batch.copy(messages = listOf(bubble), capturedAtMillis = 2L)
        assertEquals(SendConfirmationResult.WAITING, restored.coordinator.confirmSendResult(valid, restored.snapshot, 1L, originalKey))
        assertEquals(SendConfirmationResult.WAITING, restored.coordinator.confirmSendResult(
            valid.copy(capturedAtMillis = 3L), restored.snapshot, 1L, originalKey))
        // Unrelated page generation must invalidate the pending proof, not complete the send.
        assertEquals(SendConfirmationResult.WAITING, restored.coordinator.confirmSendResult(
            valid.copy(windowSessionKey = "pkg|99|99|conversation=unrelated", capturedAtMillis = 4L),
            restored.snapshot, 1L, originalKey))
        assertEquals(SendConfirmationResult.WAITING, restored.coordinator.confirmSendResult(
            valid.copy(capturedAtMillis = 5L), restored.snapshot, 1L, originalKey))
        assertEquals(SendConfirmationResult.CONFIRMED, restored.coordinator.confirmSendResult(
            valid.copy(capturedAtMillis = 6L), restored.snapshot, 1L, originalKey))
        assertEquals(0, resent)
    }

    @Test fun modelFailureDeferralProofRejectsNewOwnerOrAnyUnconfirmedSegment() {
        val segments = SegmentLedger()
        val tasks = TaskLedger()
        var submissions = 0
        val f = Fixture(
            segmentRepository = segments,
            taskRepository = tasks,
            backgroundExecutor = Executor {
                if (++submissions % 3 == 2) throw RejectedExecutionException("test model executor rejection")
                it.run()
            }
        )
        assertFalse(f.coordinator.generateVisibleDraft(f.batch, f.snapshot, visitToken = "greeting-visit"))

        val failure = f.preSendFailures.single()
        assertTrue(f.coordinator.verifyGreetingPreSendFailure(failure, f.snapshot))
        val originalOwner = tasks.records.getValue(failure.requestKey)
        val replacementOwners = listOf(
            originalOwner.copy(requestId = "replacement-request"),
            originalOwner.copy(conversationKey = "replacement-conversation")
        )
        replacementOwners.forEach { replacement ->
            tasks.records[failure.requestKey] = replacement
            assertFalse(f.coordinator.verifyGreetingPreSendFailure(failure, f.snapshot))
        }
        tasks.records[failure.requestKey] = originalOwner

        listOf(
            ReplySegmentTaskStatus.CREATED,
            ReplySegmentTaskStatus.DRAFT_APPLIED,
            ReplySegmentTaskStatus.PENDING_SEND,
            ReplySegmentTaskStatus.SENDING,
            ReplySegmentTaskStatus.SENT_UNCONFIRMED,
            ReplySegmentTaskStatus.UNKNOWN,
            ReplySegmentTaskStatus.FAILED_RETRYABLE,
            ReplySegmentTaskStatus.FAILED_FINAL
        ).forEach { status ->
            segments.records.clear()
            val segment = ReplySegmentTaskFactory.create(
                requestId = failure.requestId,
                conversationKey = failure.conversationKey,
                messages = listOf("segment"),
                createdAtMillis = 0L
            ).single().copy(status = status)
            segments.save(segment)
            assertFalse(
                "Existing $status segment must block model-failure deferral",
                f.coordinator.verifyGreetingPreSendFailure(failure, f.snapshot)
            )
        }

        assertTrue(segments.records.isNotEmpty())
        assertEquals("", f.text)
        assertTrue(f.inputWriteTargets.isEmpty())
    }


    @Test fun partialOcrProjectionReachesModelWithoutChangingRawMessageOrDedupeIdentity() {
        val f = Fixture()
        val marker = OcrUncertaintyMarkers.UNCERTAIN_SYMBOL_ONLY
        val raw = "今晚有空吗\n${marker} 在吗a"
        val first = OcrContentRect(0, 0, 100, 23)
        val second = OcrContentRect(0, 30, 100, 53)
        val tokens = listOf(
            OcrContentToken(OcrContentKind.TEXT, OcrTokenStatus.RECOGNIZED, "今晚有空吗",
                OcrTokenSource.OCR_LINE, 0, first),
            OcrContentToken(OcrContentKind.PLACEHOLDER, OcrTokenStatus.UNVERIFIED, marker,
                OcrTokenSource.VISUAL_GUARD, 1, second),
            OcrContentToken(OcrContentKind.TEXT, OcrTokenStatus.AMBIGUOUS, " 在吗a",
                OcrTokenSource.OCR_LINE, 1, second)
        )
        val projection = OcrTextProjection("今晚有空吗", OcrTextProjectionStatus.PARTIAL,
            listOf(0), listOf(1))
        val original = f.batch.messages.single()
        val current = original.copy(
            content = raw, contentQuality = MessageContentQuality.AMBIGUOUS,
            observationRowIndex = 0
        )
        val batch = f.batch.copy(
            messages = listOf(current),
            ocrTokensByRowIndex = mapOf(0 to tokens),
            ocrTextProjectionsByRowIndex = mapOf(0 to projection)
        )
        assertTrue(f.coordinator.generateVisibleDraft(batch, f.snapshot))
        assertEquals(1, f.calls)
        assertEquals(listOf("今晚有空吗"), f.requests.single().conversation.map { it.content })
        assertEquals(raw, batch.messages.single().content)
        assertEquals(original.id, batch.messages.single().id)
    }

    @Test fun conservativeFallbackOnlyCreatesSendPendingAfterPlatformAcceptsSend() {
        var acceptedSends = 0
        val f = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                acceptedSends++
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_SUBMITTED)
            }
        }, SegmentLedger(), TaskLedger())
        f.modelOutput = """{"action":"WAIT","reason":"SAFE_SKIP","draft":null}"""
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        assertEquals("？？？", f.text)
        assertEquals(1, acceptedSends)
        assertTrue(f.coordinator.isSendConfirmationPending)
        assertTrue(f.coordinator.isConversationReturnBlocked)
    }

    @Test fun conservativeFallbackSendRejectionDoesNotCreateConfirmedReplyFact() {
        var attemptedSends = 0
        val f = Fixture(object : ChatDraftSendPort {
            override fun sendDraft(target: ChatDraftInputTarget, expectedText: String, @Suppress("UNUSED_PARAMETER") onGestureResult: (com.freedom.core.accessibility.gesture.GestureExecutionResult) -> Unit): ChatDraftInputResult {
                attemptedSends++
                return ChatDraftInputResult(ChatDraftInputStatus.SEND_PRECONDITION_FAILED, "TEST_REJECTED")
            }
        }, SegmentLedger(), TaskLedger())
        f.modelOutput = """{"action":"DO_NOT_REPLY","reason":"SAFE_SKIP","draft":null}"""
        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        assertEquals("？？？", f.text)
        assertEquals(1, attemptedSends)
        assertFalse(f.coordinator.isSendConfirmationPending)
        assertFalse(f.logs.any { it.contains("MESSAGE_SEND_CONFIRMED") })
    }

    @Test fun conservativeFallbackUsesExistingFailureCapBeforeRejectingCurrentUser() {
        val ledger = TaskLedger()
        val f = Fixture(taskRepository = ledger)
        f.modelOutput = """{"action":"WAIT","reason":"SAFE_SKIP","draft":null}"""
        f.focusRejectionsRemaining = 2

        assertTrue(f.coordinator.generateVisibleDraft(f.batch, f.snapshot))
        f.drain()
        assertEquals(ReplyTaskStatus.FAILED_RETRYABLE, ledger.records.values.single().status)

        f.now = 30_000L
        assertTrue(f.coordinator.generateVisibleDraft(f.batch.copy(capturedAtMillis = 2L), f.snapshot))
        f.drain()
        assertEquals(ReplyTaskStatus.FAILED_RETRYABLE, ledger.records.values.single().status)

        assertFalse(f.coordinator.generateVisibleDraft(f.batch.copy(capturedAtMillis = 3L), f.snapshot))
        assertTrue(f.logs.any { it.contains("DRAFT_FAILURE_COOLDOWN_OR_RETRY_LIMIT") })
        assertFalse(f.logs.any { it.contains("MESSAGE_SEND_CONFIRMED") })
    }


}


class DraftSegmentsTest {
    @Test
    fun keepsEveryNonSingletonSegmentBetweenTwoAndThreeGraphemes() {
        for (length in listOf(1, 2, 3, 4, 8)) {
            val parts = DraftSegments.split("字".repeat(length)) { _, max -> max }
            assertEquals(length, parts.sumOf { it.codePointCount(0, it.length) })
            assertTrue(parts.all { it.codePointCount(0, it.length) == 1 || it.codePointCount(0, it.length) in 2..3 })
        }
    }

    @Test
    fun preservesEmojiAndCombiningGraphemes() {
        val text = "A👩‍🚀e\u0301。B"
        val parts = DraftSegments.split(text) { _, max -> max }
        assertEquals(text, parts.joinToString(""))
        assertTrue(parts.none { it == "👩" || it == "‍" || it == "🚀" || it == "e" })
    }

    @Test
    fun messageBoundariesComeOnlyFromNewlines() {
        assertEquals(listOf("第一条", "第二条"), ReplyMessageSegments.split("第一条\n第二条"))
        assertEquals(listOf("第一条", "第二条"), ReplyMessageSegments.split("第一条\r\n第二条"))
        assertEquals(listOf("第一条", "第二条"), ReplyMessageSegments.split("第一条\r第二条"))
        assertEquals(listOf("第一条", "第二条"), ReplyMessageSegments.split("第一条\n\n第二条"))
        assertEquals(listOf("第一条<MSG>第二条"), ReplyMessageSegments.split("第一条<MSG>第二条"))
        assertEquals(listOf("第一条。第二条"), ReplyMessageSegments.split("第一条。第二条"))
    }

    @Test
    fun exposesSafeParseMetadataWithoutMessage正文() {
        val parsed = ReplyMessageSegments.parse("第一条\n第二条")
        assertEquals(1, parsed.lineBreakCount)
        assertEquals(2, parsed.messages.size)
        assertEquals(listOf(3, 3), parsed.messages.map { it.codePointCount(0, it.length) })
        assertTrue(!parsed.fallbackToSingleMessage)

        val single = ReplyMessageSegments.parse("第一条<MSG>第二条")
        assertEquals(1, single.messages.size)
        assertTrue(single.fallbackToSingleMessage)
    }
}

internal class SharedDecisionTestProvider(private val output: String) : AiModelProvider {
    var callCount = 0
    var lastRequest: AiModelRequest? = null

    override fun generate(request: AiModelRequest): AiModelResult {
        callCount++
        lastRequest = request
        return AiModelResult(output, "fake", "test")
    }
}
