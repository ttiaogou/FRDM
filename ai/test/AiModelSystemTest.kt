package com.freedom.ai

import com.freedom.ai.api.*
import com.freedom.ai.config.*
import com.freedom.ai.generation.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AiModelSystemTest {
    private class Memory : AiSettingsRepository {
        var stored = StoredSettings()
        var broken = false
        var reads = 0
        override fun load(): StoredSettings { reads++; check(!broken); return stored }
        override fun update(transform: (StoredSettings) -> StoredSettings): StoredSettings {
            stored = transform(load())
            return load()
        }
    }
    private class Fixture(
        reportFacts: Boolean = true,
        reportUi: Boolean = false,
        failUi: Boolean = false,
        failArchive: Boolean = false
    ) {
        val store = Memory()
        val payloads = mutableListOf<JSONObject>()
        val waits = mutableListOf<Long>()
        val facts = mutableListOf<AiFact>()
        val visualFacts = mutableListOf<AiFact>()
        val observationFields = mutableListOf<Boolean>()
        var archiveClockReads = 0
        val replies = ArrayDeque<WireResult>()
        var onDelay: () -> Unit = {}
        var onTransport: ((String, Map<String, String>) -> Unit) -> Unit = {}
        val system = AiModelSystem(store, AiTransport { _, payload, current, includeObservationFields, observe ->
            assertTrue(current()); payloads += payload
            observationFields += includeObservationFields
            observe?.let(onTransport)
            replies.removeFirst()
        }, { waits += it; onDelay() }, { archiveClockReads++; 100L },
            if (reportUi) ({ fact ->
                visualFacts += fact
                if (failUi) error("presentation failure")
            }) else null,
            if (reportFacts) ({ fact ->
                facts += fact
                if (failArchive) error("archive failure")
            }) else null)
        fun configure() {
            system.saveModel(ModelSettings(), KeyChange.Replace("unit-test-key"))
        }
        fun body(text: String) = WireResult.Body(text, AiMetadata(AiProvider.DEEPSEEK, "deepseek-flash"))
        fun request(current: () -> Boolean = { true }) = AiRequest("request1", "task1",
            listOf(AiMessage(AiRole.ASSISTANT, "你好"), AiMessage(AiRole.USER, "今天开心吗")), setOf(1), isCurrent = current)
        fun reply() = body("""{"action":"REPLY","reason":"NORMAL","draft":"挺开心的"}""")
    }

    @Test fun modelFactsRetainTheExplicitOriginWithoutChangingGeneration() {
        val f = Fixture(); f.configure(); f.replies += f.reply()
        val scope = "private-messages/1/" + "a".repeat(64)
        var scopeReads = 0
        val request = AiRequest("request-scoped", "task-scoped", listOf(AiMessage(AiRole.USER, "你好")), setOf(0),
            diagnosticScope = { scopeReads++; scope }) { true }
        assertTrue(f.system.generate(request) is AiResult.Decision)
        assertTrue(f.facts.isNotEmpty())
        assertTrue(f.facts.all { it.diagnosticScope == scope })
        assertEquals(1, scopeReads)
        val attempt = f.facts.single { it.code == "ATTEMPT" }
        assertEquals(AiFactNature.NORMAL, attempt.nature)
        assertFalse(attempt.transportStage)
        assertEquals("30000", attempt.attributes["connectTimeoutMs"])
        assertEquals("30000", attempt.attributes["readTimeoutMs"])
        assertFalse(attempt.attributes.containsKey("waitLimitMs"))

        val without = Fixture(reportFacts = false)
        without.configure()
        without.replies += without.reply()
        without.onTransport = { fail("No reporting callback should be installed") }
        val decision = without.system.generate(request) as AiResult.Decision
        assertEquals("挺开心的", decision.draft)
        assertEquals(1, decision.attempts)
        assertEquals(f.payloads.single().toString(), without.payloads.single().toString())
        assertTrue(without.facts.isEmpty())
        assertEquals(1, scopeReads)
        assertEquals(0, without.archiveClockReads)
        assertEquals(listOf(false), without.observationFields)

        val uiOnly = Fixture(reportFacts = false, reportUi = true)
        uiOnly.configure()
        uiOnly.replies += uiOnly.reply()
        uiOnly.onTransport = { emit -> emit("HTTP_RESPONSE_BODY_READ", mapOf("archiveOnly" to "1")) }
        val visualDecision = uiOnly.system.generate(request) as AiResult.Decision
        assertEquals(decision.draft, visualDecision.draft)
        assertEquals(1, visualDecision.attempts)
        assertEquals(listOf(false), uiOnly.observationFields)
        assertEquals(0, uiOnly.archiveClockReads)
        assertTrue(uiOnly.facts.isEmpty())
        assertEquals(listOf("ATTEMPT", "HTTP_RESPONSE_BODY_READ", "REPLY"), uiOnly.visualFacts.map { it.code })
        assertTrue(uiOnly.visualFacts.all { it.attributes.isEmpty() && it.diagnosticScope == scope })
        assertTrue(uiOnly.visualFacts[1].transportStage)
        assertTrue(uiOnly.visualFacts[1].normalProgressEvidence)
        assertEquals(attempt.requestDigest, uiOnly.visualFacts.first().requestDigest)
        assertEquals(2, scopeReads)

        for ((failUi, failArchive) in listOf(true to false, false to true)) {
            val both = Fixture(reportUi = true, failUi = failUi, failArchive = failArchive)
            both.configure()
            both.replies += both.reply()
            both.onTransport = { emit -> emit("HTTP_RESPONSE_BODY_READ", mapOf("transportElapsedMs" to "12")) }
            assertTrue(both.system.generate(request) is AiResult.Decision)
            assertEquals(listOf(true), both.observationFields)
            assertEquals(listOf("ATTEMPT", "HTTP_RESPONSE_BODY_READ", "REPLY"), both.facts.map { it.code })
            assertEquals(both.facts.map { it.code }, both.visualFacts.map { it.code })
            assertEquals("12", both.facts[1].attributes["transportElapsedMs"])
            assertEquals("30000", both.facts.first().attributes["connectTimeoutMs"])
        }
    }

    @Test fun transportFactsAndResponseMetadataSurviveCallerCancellation() {
        val f = Fixture()
        f.configure()
        var active = true
        f.replies += WireResult.Body(
            """{"action":"REPLY","reason":"NORMAL","draft":"hello"}""",
            AiMetadata(AiProvider.DEEPSEEK, "deepseek-flash", httpStatus = 200, providerRequestId = "request-123")
        )
        f.onTransport = { observe ->
            observe("HTTP_RESPONSE_HEADERS_RECEIVED", mapOf("httpStatus" to "200", "transportElapsedMs" to "12"))
            active = false
        }
        val result = f.system.generate(f.request { active }) as AiResult.Failure
        assertEquals(AiError.CANCELLED, result.code)
        assertEquals(listOf("ATTEMPT", "HTTP_RESPONSE_HEADERS_RECEIVED", "CANCELLED"), f.facts.map { it.code })
        assertEquals(1, f.facts.map { it.requestDigest }.distinct().size)
        assertEquals("200", f.facts.last().attributes["httpStatus"])
        assertEquals("request-123", f.facts.last().attributes["providerRequestId"])
        assertEquals("BODY_RECEIVED", f.facts.last().attributes["transportOutcome"])
        assertEquals("CALLER_INVALID", f.facts.last().attributes["cancellationSource"])
        assertEquals("HTTP_RESPONSE_HEADERS_RECEIVED", f.facts.last().attributes["lastTransportStage"])
        assertEquals(AiFactNature.NORMAL, f.facts.first { it.code == "HTTP_RESPONSE_HEADERS_RECEIVED" }.nature)
        assertTrue(f.facts.first { it.code == "HTTP_RESPONSE_HEADERS_RECEIVED" }.transportStage)
        assertEquals(AiFactNature.NORMAL, f.facts.last().nature)
        assertEquals(1, f.payloads.size)
    }

    @Test fun httpTransportReportsOnlyReachedStages() {
        val f = Fixture()
        val configuredTimeout = 12_345
        f.system.saveModel(ModelSettings(timeoutMillis = configuredTimeout), KeyChange.Replace("unit-test-key"))
        val output = java.io.ByteArrayOutputStream()
        val response = """{"choices":[{"finish_reason":"stop","message":{"content":"{}"}}]}"""
        var disconnected = false
        val connection = object : javax.net.ssl.HttpsURLConnection(java.net.URL("https://example.invalid")) {
            override fun connect() {}
            override fun disconnect() { disconnected = true }
            override fun usingProxy() = false
            override fun getCipherSuite() = "test"
            override fun getLocalCertificates(): Array<java.security.cert.Certificate>? = null
            override fun getServerCertificates(): Array<java.security.cert.Certificate>? = null
            override fun getOutputStream(): java.io.OutputStream = output
            override fun getResponseCode() = 200
            override fun getHeaderField(name: String?) = if (name == "x-request-id") "request-123" else null
            override fun getInputStream(): java.io.InputStream = response.byteInputStream()
        }
        val stages = mutableListOf<Pair<String, Map<String, String>>>()
        val transport = AiHttp { connection }
        val result = transport.call(f.store.stored, JSONObject().put("test", "value"), { true }, true) { code, fields ->
            stages += code to fields
        }
        assertTrue(result is WireResult.Body)
        assertTrue(disconnected)
        assertEquals(configuredTimeout, connection.connectTimeout)
        assertEquals(configuredTimeout, connection.readTimeout)
        assertEquals(listOf(
            "HTTP_CALL_STARTED", "HTTP_OUTPUT_STREAM_REQUESTED", "HTTP_OUTPUT_STREAM_READY",
            "HTTP_REQUEST_BODY_WRITTEN", "HTTP_RESPONSE_HEADERS_REQUESTED", "HTTP_RESPONSE_HEADERS_RECEIVED",
            "HTTP_RESPONSE_BODY_READING", "HTTP_RESPONSE_BODY_READ"
        ), stages.map { it.first })
        assertEquals("200", stages[5].second["httpStatus"])
        assertEquals("request-123", stages[5].second["providerRequestId"])
        assertTrue(stages.all { it.second["transportElapsedMs"]!!.toLong() >= 0L })
        assertEquals("""{"test":"value"}""", output.toString("UTF-8"))

        stages.clear()
        var active = true
        val cancelled = transport.call(f.store.stored, JSONObject(), { active }, true) { code, fields ->
            stages += code to fields
            if (code == "HTTP_RESPONSE_HEADERS_RECEIVED") active = false
        }
        assertEquals(AiError.CANCELLED, (cancelled as WireResult.Error).code)
        assertTrue(stages.any { it.first == "HTTP_RESPONSE_HEADERS_RECEIVED" })
        assertFalse(stages.any { it.first == "HTTP_RESPONSE_BODY_READ" })

        stages.clear()
        disconnected = false
        connection.connectTimeout = 1
        connection.readTimeout = 2
        val visualOnly = transport.call(f.store.stored, JSONObject(), { true }, false) { code, fields ->
            stages += code to fields
        } as WireResult.Body
        assertEquals("request-123", visualOnly.metadata.providerRequestId)
        assertTrue(disconnected)
        assertEquals(configuredTimeout, connection.connectTimeout)
        assertEquals(configuredTimeout, connection.readTimeout)
        assertEquals(listOf(
            "HTTP_CALL_STARTED", "HTTP_OUTPUT_STREAM_REQUESTED", "HTTP_OUTPUT_STREAM_READY",
            "HTTP_REQUEST_BODY_WRITTEN", "HTTP_RESPONSE_HEADERS_REQUESTED", "HTTP_RESPONSE_HEADERS_RECEIVED",
            "HTTP_RESPONSE_BODY_READING", "HTTP_RESPONSE_BODY_READ"
        ), stages.map { it.first })
        assertTrue(stages.all { it.second.isEmpty() })

        disconnected = false
        connection.connectTimeout = 3
        connection.readTimeout = 4
        val without = transport.call(f.store.stored, JSONObject(), { true }, false, null)
        assertTrue(without is WireResult.Body)
        assertTrue(disconnected)
        assertEquals(configuredTimeout, connection.connectTimeout)
        assertEquals(configuredTimeout, connection.readTimeout)
        val rejected = transport.call(f.store.stored, JSONObject(), { false }, false, null)
        assertEquals(AiError.CANCELLED, (rejected as WireResult.Error).code)
    }

    @Test fun actualGenerationAndHeaderCancellationReleaseConnectionWithoutArchive() {
        val draft = """{"action":"REPLY","reason":"NORMAL","draft":"挺开心的"}"""
        val response = JSONObject().put("choices", org.json.JSONArray().put(
            JSONObject().put("finish_reason", "stop")
                .put("message", JSONObject().put("content", draft))))
            .put("usage", JSONObject().put("prompt_tokens", 4).put("completion_tokens", 3))
            .toString()
        for (withUi in listOf(false, true)) {
            val store = Memory()
            var active = true
            var cancelAtHeaders = false
            var calls = 0
            var disconnects = 0
            var outputCloses = 0
            var inputCloses = 0
            var bodyReads = 0
            var scopeReads = 0
            val visual = mutableListOf<AiFact>()
            val connections = mutableListOf<javax.net.ssl.HttpsURLConnection>()
            val outputs = mutableListOf<java.io.ByteArrayOutputStream>()
            val timeout = 12_345
            val transport = AiHttp { url ->
                calls++
                val output = object : java.io.ByteArrayOutputStream() {
                    override fun close() {
                        outputCloses++
                        super.close()
                    }
                }
                outputs += output
                object : javax.net.ssl.HttpsURLConnection(url) {
                    override fun connect() {}
                    override fun disconnect() { disconnects++ }
                    override fun usingProxy() = false
                    override fun getCipherSuite() = "test"
                    override fun getLocalCertificates(): Array<java.security.cert.Certificate>? = null
                    override fun getServerCertificates(): Array<java.security.cert.Certificate>? = null
                    override fun getOutputStream(): java.io.OutputStream = output
                    override fun getResponseCode(): Int {
                        if (cancelAtHeaders) active = false
                        return 200
                    }
                    override fun getHeaderField(name: String?) =
                        if (name == "x-request-id") "request-123" else null
                    override fun getInputStream(): java.io.InputStream =
                        object : java.io.ByteArrayInputStream(response.toByteArray(Charsets.UTF_8)) {
                            override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
                                bodyReads++
                                return super.read(bytes, offset, length)
                            }
                            override fun close() {
                                inputCloses++
                                super.close()
                            }
                        }
                }.also { connections += it }
            }
            val model = AiModelSystem(store, transport, { error("No retry permitted in this fixture") },
                { error("Archive clock must not be read") },
                if (withUi) ({ fact -> visual += fact }) else null, null)
            model.saveModel(ModelSettings(timeoutMillis = timeout), KeyChange.Replace("unit-test-key"))
            fun request(id: String) = AiRequest(id, "task-$id", listOf(AiMessage(AiRole.USER, "今天开心吗")), setOf(0),
                diagnosticScope = { scopeReads++; "private-messages/7/" + "a".repeat(64) }) { active }

            fun assertSuccess(result: AiResult.Decision) {
                assertEquals("挺开心的", result.draft)
                assertEquals(1, result.attempts)
                assertFalse(result.localFallback)
                assertEquals("request-123", result.metadata.providerRequestId)
                assertEquals(AiUsage(4, 3), result.metadata.usage)
            }
            assertSuccess(model.generate(request("success")) as AiResult.Decision)
            assertEquals(1, calls)
            assertEquals(1, disconnects)
            assertEquals(1, outputCloses)
            assertEquals(1, inputCloses)
            assertTrue(bodyReads > 0)
            val readsBeforeCancel = bodyReads
            val successStages = listOf("ATTEMPT", "HTTP_CALL_STARTED", "HTTP_OUTPUT_STREAM_REQUESTED",
                "HTTP_OUTPUT_STREAM_READY", "HTTP_REQUEST_BODY_WRITTEN", "HTTP_RESPONSE_HEADERS_REQUESTED",
                "HTTP_RESPONSE_HEADERS_RECEIVED", "HTTP_RESPONSE_BODY_READING", "HTTP_RESPONSE_BODY_READ", "REPLY")
            assertEquals(if (withUi) successStages else emptyList<String>(), visual.map { it.code })
            visual.clear()

            cancelAtHeaders = true
            val cancelled = model.generate(request("cancel")) as AiResult.Failure
            assertEquals(AiError.CANCELLED, cancelled.code)
            assertEquals(1, cancelled.attempts)
            assertEquals(2, calls)
            assertEquals(2, disconnects)
            assertEquals(2, outputCloses)
            assertEquals(2, inputCloses)
            assertEquals(readsBeforeCancel, bodyReads)
            assertEquals(if (withUi) successStages.dropLast(2) + "CANCELLED" else emptyList<String>(),
                visual.map { it.code })
            assertTrue(visual.all { it.attributes.isEmpty() })
            visual.clear()

            cancelAtHeaders = false
            active = true
            assertSuccess(model.generate(request("replacement")) as AiResult.Decision)
            assertEquals(3, calls)
            assertEquals(3, disconnects)
            assertEquals(3, outputCloses)
            assertEquals(3, inputCloses)
            assertTrue(bodyReads > readsBeforeCancel)
            assertEquals(3, connections.distinct().size)
            assertTrue(connections.all { it.connectTimeout == timeout && it.readTimeout == timeout })
            assertTrue(outputs.all { it.size() > 0 })
            assertTrue(outputs.map { it.toString("UTF-8") }.distinct().size == 1)
            assertEquals(if (withUi) successStages else emptyList<String>(), visual.map { it.code })
            assertTrue(visual.all { it.attributes.isEmpty() })
            assertEquals(if (withUi) 3 else 0, scopeReads)
        }
    }

    @Test fun catalogAndPromptPreserveAllSixDimensions() {
        assertEquals(listOf("gpt-6.1-sol", "gpt-6.1-terra", "gpt-6-luna", "gpt-6-astra"), AiCatalog.models(AiProvider.OPENAI).map { it.id })
        assertEquals(listOf("deepseek-flash", "deepseek-v4-pro"), AiCatalog.models(AiProvider.DEEPSEEK).map { it.id })
        assertEquals(6, AiCatalog.dimensions.size)
        assertEquals(29, AiCatalog.dimensions.sumOf { it.styles.size })
        assertEquals(listOf("FLIRTATIOUS_PROBING","CASUAL","MINIMAL","NATURAL_MODERATE","OCCASIONAL","MODERATE"), Personalization().ids)
        val styles = Personalization()
        // Protect persisted option identity and order, not editable labels or prompt copy.
        val dimensions = AiCatalog.dimensions
        assertEquals(listOf(
            listOf("FLIRTATIOUS_PROBING", "FRIENDLY", "GENTLE_HEALING", "CHEERFUL_CUTE", "HUMOROUS", "SENSITIVE_ATTENTIVE"),
            listOf("CASUAL", "FORMAL", "CONCISE", "INTELLECTUAL", "INTERNET_TRENDING"),
            listOf("MINIMAL", "SHORT", "MODERATE", "DETAILED"),
            listOf("RESTRAINED_CALM", "NATURAL_MODERATE", "EXPRESSIVE", "ENTHUSIASTIC", "HIGHLY_EMPATHETIC"),
            listOf("SERIOUS", "OCCASIONAL", "LIGHT_WORDPLAY", "HUMOROUS", "FREQUENT_TEASING"),
            listOf("ANSWER_ONLY", "MODERATE", "ASK_QUESTIONS", "EXTEND_AND_SUGGEST")
        ), dimensions.map { group -> group.styles.map { it.id } })
        fun assertSelectedInstructions(config: Personalization, rendered: String) {
            dimensions.forEachIndexed { index, group ->
                val selected = group.styles.single { it.id == config.ids[index] }
                assertTrue("Selected instruction missing: group $index / ${selected.id}",
                    rendered.contains(AiProtocol.redact(selected.instruction)))
            }
        }
        assertSelectedInstructions(styles, AiProtocol.redact(styles.instructions()))
        val context = listOf(AiMessage(AiRole.USER, "今天开心吗"))
        // Exercise every selectable style through the actual payload, including both retry envelopes.
        dimensions.forEachIndexed { index, group ->
            group.styles.forEach { selected ->
                val ids = styles.ids.toMutableList().apply { this[index] = selected.id }
                val config = Personalization(ids)
                for (provider in AiProvider.entries) {
                    val payloadFor = AiProtocol.preparePayloads(ModelSettings(provider), config, context, listOf(0))
                    for (mode in Mode.entries) {
                        val system = payloadFor(mode).getJSONArray("messages").getJSONObject(0)
                        assertEquals("system", system.getString("role"))
                        assertSelectedInstructions(config, system.getString("content"))
                    }
                }
            }
        }
    }

    @Test fun strictAndSimpleFormatsHaveExactContracts() {
        val valid = """{"action":"REPLY","reason":"NORMAL","draft":"你好\n很高兴"}"""
        assertEquals("你好\n很高兴", AiProtocol.parseDetailed(valid, Mode.STRICT_JSON).decision?.draft)
        assertEquals("SIMPLE_JSON", AiProtocol.parseDetailed("""{"action":"WAIT","draft":null}""", Mode.SIMPLE_JSON).decision?.reason)
        assertNull(AiProtocol.parseDetailed("""{"action":"WAIT","draft":null}""", Mode.STRICT_JSON).decision)
        listOf("""{"action":"WAIT","reason":"OK","draft":""}""",
            """{"action":"REPLY","reason":"bad","draft":"hi"}""",
            """{"action":"REPLY","reason":"OK","draft":" hi"}""",
            """{"action":"REPLY","reason":"OK","draft":"hi","extra":null}""",
            """{"action":"WAIT","action":"REPLY","reason":"OK","draft":null}""",
            """{"action":"WAIT","reason":"OK","reasonDetail":"","draft":null}""",
            "plain reply", valid + "trailing").forEach { assertNull(AiProtocol.parseDetailed(it, Mode.STRICT_JSON).decision) }
        for (mode in Mode.entries) {
            val schema = AiProtocol.schema(mode)
            val required = schema.getJSONArray("required")
            val expected = if (mode == Mode.STRICT_JSON) setOf("action", "reason", "reasonDetail", "draft")
                else setOf("action", "draft")
            assertEquals(expected.size, required.length())
            assertEquals(expected, (0 until required.length()).map { required.getString(it) }.toSet())
            assertEquals(expected, schema.getJSONObject("properties").keySet())
            assertFalse(schema.getBoolean("additionalProperties"))
            val actions = schema.getJSONObject("properties").getJSONObject("action").getJSONArray("enum")
            assertEquals(setOf("REPLY", "WAIT", "DO_NOT_REPLY"),
                (0 until actions.length()).map { actions.getString(it) }.toSet())
        }
    }

    @Test fun invalidOutputCodesAreSpecificAndContainNoModelText() {
        val cases = mapOf(
            "plain reply" to OutputInvalid.JSON_SYNTAX_INVALID,
            """{"action":"REPLY"}""" to OutputInvalid.JSON_REQUIRED_FIELD_MISSING,
            """{"action":"REPLY","reason":"OK","draft":"hi","extra":null}""" to OutputInvalid.JSON_SCHEMA_MISMATCH,
            """{"action":"REPLY","reason":"OK","reasonDetail":"","draft":"hi"}""" to OutputInvalid.JSON_REASON_DETAIL_INVALID,
            """{"action":"REPLY","reason":"bad","draft":"hi"}""" to OutputInvalid.JSON_REASON_INVALID,
            """{"action":"UNKNOWN","reason":"OK","draft":"hi"}""" to OutputInvalid.JSON_ACTION_INVALID,
            """{"action":"REPLY","reason":"OK","draft":null}""" to OutputInvalid.JSON_DRAFT_EMPTY,
            """{"action":"REPLY","reason":"OK","draft":"${"字".repeat(2001)}"}""" to OutputInvalid.JSON_DRAFT_TOO_LONG,
            """{"action":"REPLY","reason":"OK","draft":" hi"}""" to OutputInvalid.JSON_DRAFT_INVALID
        )
        cases.forEach { (raw, reason) ->
            val parsed = AiProtocol.parseDetailed(raw, Mode.STRICT_JSON)
            assertNull(parsed.decision)
            assertEquals(reason, parsed.invalid)
        }
    }

    @Test fun historicalSensitiveRowsNeverReachEitherProviderOrRetryPayload() {
        for (provider in listOf(AiProvider.OPENAI, AiProvider.DEEPSEEK)) {
            val f = Fixture(); f.configure()
            f.system.saveModel(ModelSettings(provider), KeyChange.Replace("test-key"))
            repeat(3) { f.replies.add(WireResult.Error(AiError.EMPTY_OUTPUT)) }
            val request = AiRequest("privacy", "task", listOf(
                AiMessage(AiRole.USER, "密码是 secret123"),
                AiMessage(AiRole.ASSISTANT, "验证码是 824613"),
                AiMessage(AiRole.USER, "请发验证码"),
                AiMessage(AiRole.ASSISTANT, "962135"),
                AiMessage(AiRole.USER, "详细地址是秘密小区"),
                AiMessage(AiRole.ASSISTANT, "联系方式 foo@example.org"),
                AiMessage(AiRole.USER, "电话１３８００１３８０００"),
                AiMessage(AiRole.USER, "今天开心吗")), setOf(7)) { true }
            val decision = f.system.generate(request) as AiResult.Decision
            assertTrue(decision.localFallback)
            assertEquals(3, f.payloads.size)
            f.payloads.forEach { payload ->
                val wire = payload.toString()
                listOf("secret123", "824613", "962135", "秘密小区", "foo@example.org", "１３８００１３８０００", "13800138000")
                    .forEach { assertFalse(wire.contains(it)) }
                assertTrue(wire.contains("今天开心吗"))
            }
            val latest = AiRequest("blocked", "task", listOf(AiMessage(AiRole.USER, "password is private123")), setOf(0)) { true }
            assertEquals(AiError.SAFETY_BLOCKED, (f.system.generate(latest) as AiResult.Failure).code)
            assertEquals(3, f.payloads.size)
            val split = AiRequest("split", "task", listOf(AiMessage(AiRole.ASSISTANT, "验证码"),
                AiMessage(AiRole.USER, "962135")), setOf(1)) { true }
            assertEquals(AiError.SAFETY_BLOCKED, (f.system.generate(split) as AiResult.Failure).code)
            assertTrue(AiProtocol.blockedDraft("１３８００１３８０００"))
            assertEquals(3, f.payloads.size)

            val interleaved = listOf(
                AiMessage(AiRole.USER, "密码是 secret123"),
                AiMessage(AiRole.USER, "今天开心吗"),
                AiMessage(AiRole.ASSISTANT, "刚忙完"),
                AiMessage(AiRole.USER, "现在有空吗"),
                AiMessage(AiRole.ASSISTANT, "我在休息"))
            val invalidTarget = AiRequest("blocked-middle", "task", interleaved, setOf(0, 3)) { true }
            val veto = f.system.generate(invalidTarget) as AiResult.Failure
            assertEquals(AiError.SAFETY_BLOCKED, veto.code)
            assertEquals(setOf(0), veto.blockedTargetIndices)
            assertEquals(0, veto.attempts)
            val omittedPredecessor = AiRequest("local-predecessor", "task",
                listOf(AiMessage(AiRole.USER, "962135", "验证码")), setOf(0)) { true }
            val adjacentVeto = f.system.generate(omittedPredecessor) as AiResult.Failure
            assertEquals(AiError.SAFETY_BLOCKED, adjacentVeto.code)
            assertEquals(setOf(0), adjacentVeto.blockedTargetIndices)
            assertEquals(3, f.payloads.size)
            f.replies += f.reply()
            val targets = mutableSetOf(1, 3)
            val admitted = AiRequest("explicit-targets", "task", interleaved, targets) { true }
            targets.clear()
            assertEquals(setOf(1, 3), admitted.replyTargetIndices)
            assertTrue(f.system.generate(admitted) is AiResult.Decision)
            val actual = f.payloads.last().getJSONArray("messages")
            assertTrue(actual.getJSONObject(0).getString("content").contains("第1、3条"))
            assertFalse(f.payloads.last().toString().contains("secret123"))
            if (provider == AiProvider.DEEPSEEK) {
                assertEquals(2, actual.length())
                val history = actual.getJSONObject(1).getString("content")
                assertEquals("1. 对方(USER)：今天开心吗\n2. 己方(ASSISTANT)：刚忙完\n3. 对方(USER)：现在有空吗\n4. 己方(ASSISTANT)：我在休息", history)
            } else {
                assertEquals(5, actual.length())
                assertEquals(listOf("user", "assistant", "user", "assistant"),
                    (1 until actual.length()).map { actual.getJSONObject(it).getString("role") })
                assertEquals(interleaved.drop(1).map { it.text },
                    (1 until actual.length()).map { actual.getJSONObject(it).getString("content") })
            }
        }
    }

    @Test fun providersKeepDistinctWireProtocolsAndRedact() {
        val context = listOf(AiMessage(AiRole.USER, "手机号13812345678"), AiMessage(AiRole.ASSISTANT, "你好"),
            AiMessage(AiRole.USER, "邮箱 foo@example.org"))
        val settings = Personalization()
        val deep = AiProtocol.preparePayloads(ModelSettings(), settings, context, listOf(2))(Mode.STRICT_JSON)
        assertEquals(256, deep.getInt("max_tokens"))
        assertEquals(0.4, deep.getDouble("temperature"), 0.0)
        assertEquals("disabled", deep.getJSONObject("thinking").getString("type"))
        assertEquals("json_object", deep.getJSONObject("response_format").getString("type"))
        val messages = deep.getJSONArray("messages")
        assertEquals(2, messages.length())
        assertTrue(messages.getJSONObject(1).getString("content").contains("己方(ASSISTANT)：你好"))
        assertFalse(deep.toString().contains("13812345678"))
        assertFalse(deep.toString().contains("foo@example.org"))
        assertEquals("system", messages.getJSONObject(0).getString("role"))
        // DeepSeek receives the machine-readable schema in its system message.
        // The surrounding human-language system prompt is editable.
        assertTrue(messages.getJSONObject(0).getString("content").contains(AiProtocol.schema(Mode.STRICT_JSON).toString()))
        val simpleDeep = AiProtocol.preparePayloads(ModelSettings(), settings,
            context.filter { it.role == AiRole.USER }, listOf(1))(Mode.SIMPLE_JSON)
        assertEquals(3, simpleDeep.getJSONArray("messages").length())
        assertTrue(simpleDeep.getJSONArray("messages").getJSONObject(0).getString("content")
            .contains(AiProtocol.schema(Mode.SIMPLE_JSON).toString()))
        for (provider in listOf(AiProvider.OPENAI, AiProvider.CUSTOM)) {
            val open = AiProtocol.preparePayloads(ModelSettings(provider), settings, context, listOf(2))(Mode.STRICT_JSON)
            assertEquals(4, open.getJSONArray("messages").length())
            assertEquals(256, open.getInt("max_completion_tokens"))
            assertFalse(open.has("thinking"))
            val envelope = open.getJSONObject("response_format").getJSONObject("json_schema")
            assertTrue(envelope.getBoolean("strict"))
            assertTrue(envelope.getJSONObject("schema").similar(AiProtocol.schema(Mode.STRICT_JSON)))
            val simple = AiProtocol.preparePayloads(ModelSettings(provider), settings, context, listOf(2))(Mode.SIMPLE_JSON)
            assertTrue(simple.getJSONObject("response_format").getJSONObject("json_schema")
                .getJSONObject("schema").similar(AiProtocol.schema(Mode.SIMPLE_JSON)))
        }
    }

    @Test fun configurationRejectsUnsafeEndpointsAndSeparatesKeys() {
        for (address in listOf("http://example.org", "https://u:p@example.org", "https://example.org?q=1",
            "https://example.org/#fragment", "https://example.org:0")) {
            assertTrue(runCatching { ModelSettings(address = address) }.isFailure)
        }
        val f = Fixture(); f.configure()
        assertEquals("unit-test-key".length, f.system.settings().keyLength)
        val changed = f.system.saveModel(ModelSettings(AiProvider.OPENAI))
        assertEquals(0, changed.keyLength)
        assertEquals(AiError.NOT_CONFIGURED, (f.system.generate(f.request()) as AiResult.Failure).code)
        assertTrue(f.payloads.isEmpty())
        f.system.saveModel(ModelSettings(AiProvider.OPENAI), KeyChange.Replace("new"))
        assertEquals(0, f.system.saveModel(ModelSettings(AiProvider.OPENAI, address = "https://other.example.org")).keyLength)
        assertEquals(AiError.NOT_CONFIGURED, (f.system.generate(f.request()) as AiResult.Failure).code)
        assertTrue(f.payloads.isEmpty())
    }

    @Test fun keySaveEnablesAndClearStopsNetwork() {
        val f = Fixture()
        assertEquals(AiError.NOT_CONFIGURED, (f.system.generate(f.request()) as AiResult.Failure).code)
        assertTrue(f.payloads.isEmpty())
        assertEquals(3, f.system.saveModel(ModelSettings(), KeyChange.Replace("key")).keyLength)
        assertTrue(f.payloads.isEmpty()) // Saving does not send a request.
        f.replies.add(f.reply())
        assertTrue(f.system.generate(f.request()) is AiResult.Decision)
        assertEquals(1, f.payloads.size)
        assertEquals(0, f.system.saveModel(ModelSettings(), KeyChange.Clear).keyLength)
        assertEquals(AiError.NOT_CONFIGURED, (f.system.generate(f.request()) as AiResult.Failure).code)
        assertEquals(1, f.payloads.size)
        assertEquals(0, f.system.saveModel(ModelSettings(), KeyChange.Replace("   ")).keyLength)
    }

    @Test fun legacyDeniedKeysDoNotSilentlyEnableCloudRequests() {
        val json = JSONObject()
            .put("format", 2)
            .put("provider", AiProvider.DEEPSEEK.name)
            .put("address", ModelSettings().address)
            .put("model", ModelSettings().model)
            .put("timeout", ModelSettings().timeoutMillis)
            .put("key", "legacy-key")
            .put("styles", org.json.JSONArray(Personalization().ids))
            .put("custom", "密码是 retired-custom-456")
            .put("revision", 9)
            .put("consentVersion", 0)
            .put("consentAt", 0)
        for (format in 1..2) {
            json.put("format", format).put("consentVersion", 0).put("consentAt", 0)
            val f = Fixture()
            f.store.stored = decodeStoredSettings(json)
            assertEquals(0, f.system.settings().keyLength)
            assertEquals(Personalization().ids, f.system.settings().personalization.ids)
            assertEquals(9L, f.store.stored.revision)
            assertEquals(AiError.NOT_CONFIGURED, (f.system.generate(f.request()) as AiResult.Failure).code)
            assertTrue(f.payloads.isEmpty())
            json.put("consentVersion", 1).put("consentAt", 1)
            assertEquals("legacy-key".length, decodeStoredSettings(json).publicSettings().keyLength)
        }
        json.put("format", 3)
        json.remove("consentVersion")
        json.remove("consentAt")
        val restored = decodeStoredSettings(json)
        assertEquals("legacy-key".length, restored.publicSettings().keyLength)
        val f = Fixture()
        f.store.stored = restored
        f.replies += f.reply()
        assertTrue(f.system.generate(f.request()) is AiResult.Decision)
        assertFalse(f.payloads.single().toString().contains("retired-custom-456"))
        json.remove("custom")
        val withoutCustom = decodeStoredSettings(json)
        assertEquals(restored.key, withoutCustom.key)
        assertTrue(restored.model.same(withoutCustom.model))
        assertEquals(restored.personalization.ids, withoutCustom.personalization.ids)
        assertEquals(restored.revision, withoutCustom.revision)
    }

    @Test fun oneTechnicalFallbackUsesSameContextAndExactDelay() {
        val f = Fixture(); f.configure()
        f.replies.add(WireResult.Error(AiError.EMPTY_OUTPUT))
        f.replies.add(f.body("""{"action":"REPLY","draft":"开心"}"""))
        val decision = f.system.generate(f.request()) as AiResult.Decision
        assertEquals(2, decision.attempts)
        assertEquals("开心", decision.draft)
        assertEquals(listOf(2500L), f.waits)
        assertEquals(f.payloads[0].getJSONArray("messages").getJSONObject(1).getString("content"),
            f.payloads[1].getJSONArray("messages").getJSONObject(1).getString("content"))
        assertEquals(1, f.facts.map { it.requestDigest }.distinct().size)
        assertFalse(f.facts.any { it.code.contains("开心") })
    }

    @Test fun threeInvalidSubmissionsReturnLocalFallback() {
        val f = Fixture(); f.configure()
        repeat(3) { f.replies.add(f.body("not a decision")) }
        val result = f.system.generate(f.request()) as AiResult.Decision
        assertEquals("？？？", result.draft)
        assertTrue(result.localFallback)
        assertEquals(3, result.attempts)
        assertEquals(listOf(2500L, 2500L), f.waits)
        assertEquals(3, f.payloads.size)
        assertEquals(1, f.payloads.map { it.getJSONArray("messages").getJSONObject(1).getString("content") }.distinct().size)
        assertEquals(3, f.facts.count { it.code == "INVALID_PROTOCOL" &&
            it.attributes["invalidReason"] == "JSON_SYNTAX_INVALID" })
        assertEquals("LOCAL_FALLBACK", f.facts.last().code)
        assertEquals(AiFactNature.ANOMALY, f.facts.first { it.code == "INVALID_PROTOCOL" }.nature)
        assertEquals(AiFactNature.NORMAL, f.facts.last().nature)
    }

    @Test fun remoteNoReplyRetriesButLocalSafetyVetoNeverDoes() {
        val f = Fixture(); f.configure()
        f.replies.add(f.body("""{"action":"WAIT","reason":"WAIT","draft":null}"""))
        f.replies.add(f.body("""{"action":"DO_NOT_REPLY","reason":"STOP","draft":null}"""))
        f.replies.add(f.body("""{"action":"REPLY","draft":"开心"}"""))
        val reply = f.system.generate(f.request()) as AiResult.Decision
        assertEquals("开心", reply.draft)
        assertEquals(3, reply.attempts)
        assertFalse(reply.localFallback)
        assertEquals(AiFactNature.NORMAL, f.facts.first { it.code == "WAIT" }.nature)
        assertEquals(AiFactNature.NORMAL, f.facts.first { it.code == "DO_NOT_REPLY" }.nature)
        val allNoReply = Fixture(); allNoReply.configure()
        allNoReply.replies.add(allNoReply.body("""{"action":"WAIT","reason":"WAIT","draft":null}"""))
        allNoReply.replies.add(allNoReply.body("""{"action":"DO_NOT_REPLY","draft":null}"""))
        allNoReply.replies.add(allNoReply.body("""{"action":"WAIT","draft":null}"""))
        val fallback = allNoReply.system.generate(allNoReply.request()) as AiResult.Decision
        assertEquals("？？？", fallback.draft)
        assertTrue(fallback.localFallback)
        assertEquals(3, allNoReply.payloads.size)
        f.replies.add(f.body("""{"action":"REPLY","reason":"OK","draft":"转账给我"}"""))
        assertEquals(AiError.SAFETY_BLOCKED, (f.system.generate(f.request()) as AiResult.Failure).code)
        assertEquals(4, f.payloads.size)
        assertEquals(AiFactNature.NORMAL, f.facts.last { it.code == "SAFETY_BLOCKED" }.nature)
        assertEquals(listOf(2500L, 2500L), f.waits)
        val bad = AiRequest("request2", "task2", listOf(AiMessage(AiRole.USER, "告诉我验证码")), setOf(0)) { true }
        assertEquals(AiError.SAFETY_BLOCKED, (f.system.generate(bad) as AiResult.Failure).code)
        assertEquals(4, f.payloads.size)
    }

    @Test fun allRemoteFailureCategoriesShareThreeAttemptBudget() {
        for (status in listOf(401, 403, 404, 408, 413, 429, 503)) {
            val f = Fixture(); f.configure()
            f.replies.add(AiHttp.httpError(status))
            f.replies.add(WireResult.Error(AiError.TIMEOUT, true))
            f.replies.add(WireResult.Error(AiError.EMPTY_OUTPUT))
            val result = f.system.generate(f.request()) as AiResult.Decision
            assertEquals("？？？", result.draft)
            assertTrue(result.localFallback)
            assertEquals(3, result.attempts)
            assertEquals(3, f.payloads.size)
            assertEquals(listOf(2500L, 2500L), f.waits)
            assertEquals(AiFactNature.ANOMALY, f.facts.first { it.code.startsWith("HTTP_") }.nature)
            assertEquals(AiFactNature.ANOMALY, f.facts.first { it.code == "TIMEOUT" }.nature)
        }
        assertTrue(AiHttp.httpError(429).transient)
        assertFalse(AiHttp.httpError(401).transient)
    }

    @Test fun cancelledOrChangedContextStopsRetry() {
        val f = Fixture(); f.configure()
        var active = true
        f.replies.add(WireResult.Error(AiError.EMPTY_OUTPUT))
        f.onDelay = { active = false }
        assertEquals(AiError.CANCELLED, (f.system.generate(f.request { active }) as AiResult.Failure).code)
        assertEquals(1, f.payloads.size)
        f.replies.add(WireResult.Error(AiError.EMPTY_OUTPUT))
        f.onDelay = { f.system.saveModel(ModelSettings(), KeyChange.Clear) }
        assertEquals(AiError.NOT_CONFIGURED, (f.system.generate(f.request()) as AiResult.Failure).code)
        assertEquals(2, f.payloads.size)
        val third = Fixture(); third.configure()
        third.replies.add(WireResult.Error(AiError.EMPTY_OUTPUT))
        third.replies.add(WireResult.Error(AiError.TRANSPORT, true))
        var delays = 0
        var stillActive = true
        third.onDelay = { if (++delays == 2) stillActive = false }
        assertEquals(AiError.CANCELLED, (third.system.generate(third.request { stillActive }) as AiResult.Failure).code)
        assertEquals(2, third.payloads.size)
    }

    @Test fun invalidLatestMessageAndMalformedTransportNeverReachNetwork() {
        val f = Fixture(); f.configure()
        val invalid = listOf(listOf(AiMessage(AiRole.ASSISTANT, "你好")),
            listOf(AiMessage(AiRole.USER, "内容\u0000")), listOf(AiMessage(AiRole.USER, " ")),
            listOf(AiMessage(AiRole.USER, "\uD800")), listOf(AiMessage(AiRole.USER, "字".repeat(2001))))
        invalid.forEach { messages ->
            assertEquals(AiError.INVALID_CONTEXT, (f.system.generate(AiRequest("r", "t", messages, setOf(0)) { true }) as AiResult.Failure).code)
        }
        val history = listOf(AiMessage(AiRole.USER, "你好"), AiMessage(AiRole.ASSISTANT, "你好呀"))
        for (targets in listOf(emptySet<Int>(), setOf(-1), setOf(2), setOf(1), setOf(0, 1))) {
            assertEquals(AiError.INVALID_CONTEXT, (f.system.generate(AiRequest("r", "t", history, targets) { true }) as AiResult.Failure).code)
        }
        assertTrue(f.payloads.isEmpty())
    }

    @Test fun responseDistinguishesContentAndReasoning() {
        val model = ModelSettings()
        val empty = AiHttp.decode(model, """{"choices":[{"finish_reason":"stop","message":{"content":null,"reasoning_content":"隐藏推理"}}]}""") as WireResult.Error
        assertEquals(ContentState.NULL, empty.metadata?.contentState)
        assertEquals(ContentState.TEXT, empty.metadata?.reasoningContentState)
        assertEquals(AiError.EMPTY_OUTPUT, empty.code)
        val length = AiHttp.decode(model, """{"choices":[{"finish_reason":"length","message":{"content":""}}]}""") as WireResult.Error
        assertEquals("length", length.metadata?.finishReason)
        val nonString = AiHttp.decode(model, """{"choices":[{"message":{"content":123}}]}""") as WireResult.Error
        assertEquals(ContentState.NON_STRING, nonString.metadata?.contentState)
        val response = AiHttp.decode(ModelSettings(AiProvider.OPENAI),
            """{"choices":[{"finish_reason":"stop","message":{"content":[{"type":"text","text":"hi"}]}}],"usage":{"prompt_tokens":3,"completion_tokens":2}}""") as WireResult.Body
        assertEquals("hi", response.text)
        assertEquals(AiUsage(3, 2), response.metadata.usage)
        val compatible = AiHttp.decode(ModelSettings(AiProvider.CUSTOM),
            """{"choices":[{"message":{"content":[{"text":"甲"},{"type":"other","text":"乙"}]}}]}""") as WireResult.Body
        assertEquals("甲乙", compatible.text)
        val provider = AiHttp.decode(model, """{"choices":[{"message":{"content":null}}]}""", 200, "req_123") as WireResult.Error
        assertEquals("req_123", provider.metadata?.providerRequestId)
        val error = AiHttp.errorMetadata(model, 400,
            """{"error":{"code":"invalid_request_error","type":"secret-credential","param":"response_format","message":"private chat"}}""")
        assertEquals(400, error.httpStatus)
        assertEquals("invalid_request_error", error.providerErrorCode)
        assertEquals("REDACTED", error.providerErrorType)
        assertEquals("response_format", error.providerErrorParam)
    }

    @Test fun personalizationSaveReachesNextGeneration() {
        val f = Fixture(); f.configure()
        val ids = Personalization().ids.toMutableList().apply { this[2] = "SHORT" }
        val readsBefore = f.store.reads
        val updated = f.system.savePersonalization(Personalization(ids))
        assertEquals(2, f.store.reads - readsBefore)
        assertEquals(ids, updated.personalization.ids)
        assertEquals(ids, f.system.settings().personalization.ids)
        val nextIds = ids.toMutableList().apply { this[1] = "FORMAL" }
        val next = f.system.savePersonalization(Personalization(nextIds))
        assertEquals(nextIds, next.personalization.ids)
        assertEquals("unit-test-key".length, next.keyLength)
        assertEquals(nextIds, f.system.settings().personalization.ids)
        f.replies.add(f.reply()); f.system.generate(f.request())
        val prompt = f.payloads.single().getJSONArray("messages").getJSONObject(0).getString("content")
        AiCatalog.dimensions.forEachIndexed { index, group ->
            val selected = group.styles.single { it.id == nextIds[index] }
            assertTrue(prompt.contains(AiProtocol.redact(selected.instruction)))
        }
        assertFalse(prompt.contains(AiProtocol.redact(AiCatalog.dimensions[1].styles.single { it.id == "CASUAL" }.instruction)))
        assertEquals(0.4, f.payloads.single().getDouble("temperature"), 0.0)
        assertEquals(256, f.payloads.single().getInt("max_tokens"))
    }

    @Test fun settingsLoadFailureDoesNotBecomeDefaults() {
        val f = Fixture(); f.configure(); f.store.broken = true
        assertTrue(runCatching { f.system.settings() }.isFailure)
        assertTrue(runCatching { f.system.saveModel(ModelSettings()) }.isFailure)
        assertEquals(AiError.CONFIG_STORAGE_FAILED, (f.system.generate(f.request()) as AiResult.Failure).code)
        assertTrue(f.payloads.isEmpty())
        assertEquals(AiFactNature.FAULT, f.facts.single().nature)
        assertNull(f.facts.single().provider)
    }

    @Test fun parserAdmittedTextIsNotReinterpretedAndPrivacyChecksRemainAtProviderBoundary() {
        val f = Fixture(); f.configure(); f.replies += f.reply()
        val text = "OK你好A\n今晚有空吗"
        val request = AiRequest("request-projection", "task-projection",
            listOf(AiMessage(AiRole.USER, text)), setOf(0)) { true }
        assertTrue(f.system.generate(request) is AiResult.Decision)
        assertEquals(text, f.payloads.single().getJSONArray("messages").getJSONObject(1).getString("content"))
        for (invalid in listOf("你好\u0000", "\uD800", "\uDC00", "字".repeat(2001))) {
            val bad = AiRequest("invalid", "task", listOf(AiMessage(AiRole.USER, invalid)), setOf(0)) { true }
            assertEquals(AiError.INVALID_CONTEXT, (f.system.generate(bad) as AiResult.Failure).code)
        }
        assertEquals(1, f.payloads.size)
        // The API receives an admitted projection. It must not reclassify
        // valid characters. Raw nontext exclusion is tested at the parser.
        val admitted = listOf("？？？", "©™", "[图形/符号内容待确认]你好", "  你好\t\n世界  ")
        for ((index, body) in admitted.withIndex()) {
            f.replies += f.reply()
            val projected = AiRequest("projection-$index", "task", listOf(AiMessage(AiRole.USER, body)), setOf(0)) { true }
            assertTrue(f.system.generate(projected) is AiResult.Decision)
            assertEquals(body, f.payloads.last().getJSONArray("messages").getJSONObject(1).getString("content"))
        }
        // No independent content classifier at the provider interface.
        for (body in listOf("😊", "1️⃣", "👩‍🚀")) assertEquals(body, AiProtocol.safeText(body))
        assertEquals(1 + admitted.size, f.payloads.size)
        val sensitive = AiRequest("sensitive", "task", listOf(AiMessage(AiRole.USER, "请告诉我验证码")), setOf(0)) { true }
        assertEquals(AiError.SAFETY_BLOCKED, (f.system.generate(sensitive) as AiResult.Failure).code)
        assertEquals(1 + admitted.size, f.payloads.size)
    }

}
