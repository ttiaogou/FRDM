package com.freedom.features.aireply.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiReplyDecisionEngineTest {
    private class FakeProvider(private val output: String) : AiModelProvider {
        var callCount = 0
        var lastRequest: AiModelRequest? = null

        override fun generate(request: AiModelRequest): AiModelResult {
            callCount++
            lastRequest = request
            return AiModelResult(output, "fake", "test")
        }
    }

    private val grantedConsent = AiModelCloudConsent { true }

    private fun context(content: String = "你好") = ConversationContext(
        contactId = "c1", conversationId = "v1",
        messages = listOf(AiModelMessage(AiModelMessage.Role.USER, content)),
        insertedCount = 1, duplicateCount = 0, rejectedCount = 0, hasVerifiedIncoming = true
    )

    @Test fun unverifiedIdentityRequiresHumanReview() {
        val provider = FakeProvider(replyJson("你好"))
        val engine = AiReplyDecisionEngine(provider, grantedConsent)
        val result = engine.decide(AiReplyDecisionInput(context(), contactIdentityVerified = false, requestId = "r1"))
        assertEquals(AiReplyExecutionStatus.IDENTITY_RETRYABLE, execution(result).status)
        assertEquals(0, provider.callCount)
    }

    @Test fun cloudProcessingIsDeniedUntilUserConsentIsGranted() {
        val provider = FakeProvider(replyJson("你好"))
        val engine = AiReplyDecisionEngine(provider)
        val result = engine.decide(AiReplyDecisionInput(context(), contactIdentityVerified = true, requestId = "r2"))
        assertEquals(AiReplyExecutionStatus.CLOUD_CONSENT_REQUIRED, execution(result).status)
        assertEquals("CLOUD_PROCESSING_CONSENT_REQUIRED", execution(result).status.reasonCode)
        assertEquals(0, provider.callCount)
    }

    @Test fun strictJsonReplyProducesDraftAndRequestsJsonSchema() {
        val provider = FakeProvider(replyJson("你好，很高兴认识你"))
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
        val provider = FakeProvider(replyJson("你好"))
        val result = AiReplyDecisionEngine(provider, grantedConsent).decide(
            AiReplyDecisionInput(context(), contactIdentityVerified = true, requestId = "prompt-only",
                promptOnlyJsonSchema = true)
        )
        assertEquals(AiReplyAction.REPLY, model(result).action)
        val request = provider.lastRequest!!
        assertEquals(AiModelResponseFormat.PlainText, request.responseFormat)
        assertTrue(request.systemInstruction.contains("请只返回一个有效的 JSON 对象"))
        assertTrue(request.systemInstruction.contains("\"reasonDetail\""))
        assertTrue(request.systemInstruction.contains("additionalProperties"))
        assertTrue(request.systemInstruction.contains("性暗示、低俗内容优先转移话题，禁止不回应"))
    }

    @Test fun simpleJsonDelegatesSchemaToProviderTransportOnlyOnce() {
        val provider = FakeProvider(replyJson("你好"))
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
        val provider = FakeProvider("你好")
        val result = AiReplyDecisionEngine(provider, grantedConsent).decide(
            AiReplyDecisionInput(context(), contactIdentityVerified = true, requestId = "prompt-only-bad",
                promptOnlyJsonSchema = true)
        )
        assertEquals(AiReplyExecutionStatus.MODEL_OUTPUT_INVALID, execution(result).status)
        assertEquals(AiModelResponseFormat.PlainText, provider.lastRequest?.responseFormat)
    }

    @Test fun localSafetyBlocksSensitiveDraftWithoutBlockingOrdinaryDigits() {
        val safe = AiReplyDecisionEngine(FakeProvider(replyJson("123456")), grantedConsent).decide(
            AiReplyDecisionInput(context(), true, requestId = "safe-digits")
        )
        assertEquals(AiReplyAction.REPLY, model(safe).action)

        val blocked = AiReplyDecisionEngine(FakeProvider(replyJson("请把验证码发给我")), grantedConsent).decide(
            AiReplyDecisionInput(context(), true, requestId = "unsafe-draft")
        )
        assertEquals(AiReplyAction.WAIT, model(blocked).action)
        assertEquals("LOCAL_SAFETY_BLOCK", model(blocked).reason)
    }

    @Test fun defaultPersonalizationUsesDailyChatGenerationPresets() {
        val provider = FakeProvider(replyJson("收到"))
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
        val provider = FakeProvider(replyJson("收到"))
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
        val provider = FakeProvider("""{"action":"REPLY","reason":"GREETING","draft":"第一条\n第二条"}""")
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
        val provider = FakeProvider(replyJson("收到"))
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
        val provider = FakeProvider("Sure, I can help.")
        val result = AiReplyDecisionEngine(provider, grantedConsent).decide(
            AiReplyDecisionInput(context(), contactIdentityVerified = true, requestId = "r5")
        )
        assertEquals(AiReplyExecutionStatus.MODEL_OUTPUT_INVALID, execution(result).status)
        assertEquals("MODEL_OUTPUT_SCHEMA_INVALID", execution(result).status.reasonCode)
    }

    @Test fun unknownOrDuplicateJsonPropertiesAreRejected() {
        val unknown = """{"action":"REPLY","reason":"OK","draft":"hi","extra":true}"""
        val duplicate = """{"action":"REPLY","action":"WAIT","reason":"OK","draft":null}"""
        listOf(unknown, duplicate).forEachIndexed { index, output ->
            val result = AiReplyDecisionEngine(FakeProvider(output), grantedConsent).decide(
                AiReplyDecisionInput(context(), contactIdentityVerified = true, requestId = "r6-$index")
            )
            assertEquals(AiReplyExecutionStatus.MODEL_OUTPUT_INVALID, execution(result).status)
            assertEquals("MODEL_OUTPUT_SCHEMA_INVALID", execution(result).status.reasonCode)
        }
    }

    @Test fun nonReplyActionMustHaveNullDraft() {
