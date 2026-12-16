package com.freedom.ai.api

import com.freedom.observation.api.Observation
import com.freedom.observation.event.*

import android.content.Context
import com.freedom.ai.config.*
import com.freedom.ai.generation.*
import java.security.MessageDigest

/** Reply generation is the only AI capability granted to message transactions. */
fun interface AiReplyGenerator {
    fun generate(request: AiRequest): AiResult
}

/** User-owned settings; no generation or internal storage access. */
interface AiConfiguration {
    fun settings(): AiSettings
    fun saveModel(model: ModelSettings, keyChange: KeyChange = KeyChange.Keep): AiSettings
    fun savePersonalization(value: Personalization): AiSettings
}

/** Independent AI boundary. Configuration calls and generation run on the caller's worker. */
class AiModelSystem internal constructor(
    private val repository: AiSettingsRepository,
    private val transport: AiTransport,
    private val delay: (Long) -> Unit,
    private val now: () -> Long,
    private val uiSink: ((AiFact) -> Unit)?,
    private val observation: Observation?
) : AiReplyGenerator, AiConfiguration {
    private constructor(context: Context, uiSink: ((AiFact) -> Unit)?, observation: Observation?) :
        this(AiSettingsStore(context.applicationContext), AiHttp(), { Thread.sleep(it) },
            System::currentTimeMillis, uiSink, observation)

    companion object {
        private var processOwner: AiModelSystem? = null
        private val AI_TRANSPORT_STAGES = setOf(
            "HTTP_CALL_STARTED", "HTTP_OUTPUT_STREAM_REQUESTED", "HTTP_OUTPUT_STREAM_READY",
            "HTTP_REQUEST_BODY_WRITTEN", "HTTP_RESPONSE_HEADERS_REQUESTED", "HTTP_RESPONSE_HEADERS_RECEIVED",
            "HTTP_RESPONSE_BODY_READING", "HTTP_RESPONSE_BODY_READ"
        )
        private val AI_NORMAL_FACTS = setOf(
            "ATTEMPT", "REPLY", "LOCAL_FALLBACK", "WAIT", "DO_NOT_REPLY", "CANCELLED",
            "SAFETY_BLOCKED", "INVALID_CONTEXT", "NOT_CONFIGURED"
        )
        private val AI_NORMAL_PROGRESS_EVIDENCE = setOf(
            "REPLY", "LOCAL_FALLBACK", "DO_NOT_REPLY", "HTTP_OUTPUT_STREAM_READY", "HTTP_REQUEST_BODY_WRITTEN",
            "HTTP_RESPONSE_HEADERS_RECEIVED", "HTTP_RESPONSE_BODY_READ"
        )
        private val AI_FAILURE_FACTS = setOf(
            "HTTP_401", "HTTP_403", "HTTP_404", "HTTP_408", "HTTP_413", "HTTP_429", "HTTP_5XX", "HTTP_OTHER",
            "TIMEOUT", "TRANSPORT", "RESPONSE_TOO_LARGE", "EMPTY_OUTPUT", "INVALID_PROTOCOL"
        )

        @Synchronized
        fun forProcess(
            context: Context,
            uiSink: ((AiFact) -> Unit)? = null,
            observation: Observation? = null
        ): AiModelSystem =
            processOwner ?: AiModelSystem(context, uiSink, observation).also { processOwner = it }
    }

    private val lock = Any()

    override fun settings(): AiSettings = synchronized(lock) { repository.load().publicSettings() }

    override fun saveModel(
        model: ModelSettings,
        keyChange: KeyChange
    ): AiSettings =
        synchronized(lock) {
            repository
                .update { previous ->
                    val next = model.normalized()
                    val sameEndpoint = previous.model.sameEndpoint(next)
                    val key = when (keyChange) {
                        KeyChange.Keep -> if (sameEndpoint) previous.key else ""
                        KeyChange.Clear -> ""
                        is KeyChange.Replace ->
                            keyChange.value
                                .also {
                                    require(it.length <= 8192 && it.none { c -> Character.isISOControl(c) }) { "INVALID_KEY" }
                                }.trim()
                    }
                    StoredSettings(
                        next, key, previous.personalization, previous.revision + 1
                    )
                }.publicSettings()
        }

    override fun savePersonalization(value: Personalization): AiSettings =
        synchronized(lock) {
            repository
                .update { previous ->
                    StoredSettings(
                        previous.model, previous.key, value, previous.revision + 1
                    )
                }.publicSettings()
        }

    private fun ready(value: StoredSettings) =
        value.key.isNotBlank() &&
            value.model.address.isNotBlank() &&
            value.model.model.isNotBlank()

    private fun digest(value: String): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun publish(fact: AiFact) {
        runCatching { uiSink?.invoke(fact) }
        observation?.let { archive -> runCatching {
            val record = ObservationRecord.fromAi(
                code = fact.code, provider = fact.provider?.name, attempt = fact.attempt,
                elapsedMs = fact.attributes["elapsedMs"],
                correlation = ObservationCorrelation(taskId = fact.taskDigest, actionId = fact.requestDigest),
                nature = if (fact.nature == AiFactNature.FAULT) ObservationNature.FAULT else ObservationNature.NORMAL,
                transportStage = fact.transportStage
            ).withRoundOrigin(parseRoundScope(fact.diagnosticScope))
            ObservationRecord.groupedObservationFields(record,
                fact.attributes.entries.map { ObservationRecord.diagnosticKey(it.key) to it.value })
                .forEach { archive.submit(it) }
        } }
    }

    override fun generate(request: AiRequest): AiResult {
        val messages = request.messages

        fun earlyFailure(result: AiResult.Failure): AiResult.Failure {
            observation?.let { archive -> runCatching {
                val record = ObservationRecord.fromAi(
                    code = result.code.name, provider = null, attempt = 0, elapsedMs = null,
                    correlation = ObservationCorrelation(taskId = digest(request.taskId), actionId = digest(request.requestId)),
                    nature = ObservationNature.NORMAL, transportStage = false
                ).withRoundOrigin(parseRoundScope(runCatching { request.diagnosticScope?.invoke() }.getOrNull()))
                archive.submit(record)
            } }
            return result
        }

        fun active() = !Thread.currentThread().isInterrupted && runCatching(request.isCurrent).getOrDefault(false)
        if (!active()) return earlyFailure(AiResult.Failure(AiError.CANCELLED))
        if (request.requestId.isBlank() ||
            request.requestId.length > 256 ||
            request.taskId.isBlank() ||
            request.taskId.length > 256 ||
            messages.isEmpty() ||
            messages.size > 30 ||
            request.replyTargetIndices.isEmpty() ||
            request.replyTargetIndices.any { messages.getOrNull(it)?.role != AiRole.USER }
        )
            return earlyFailure(AiResult.Failure(AiError.INVALID_CONTEXT))
        val validated = messages.map { message ->
            val text = AiProtocol.safeText(message.text) ?: return earlyFailure(AiResult.Failure(AiError.INVALID_CONTEXT))
            val preceding = message.precedingText?.let {
                AiProtocol.safeText(it) ?: return earlyFailure(AiResult.Failure(AiError.INVALID_CONTEXT))
            }
            AiMessage(message.role, text, preceding)
        }
        val blocked = validated.mapIndexed { index, message ->
            val adjacent = validated.getOrNull(index - 1)?.text
            val preceding = message.precedingText ?: adjacent
            AiProtocol.blockedContextRow(message.text, preceding) ||
                adjacent != preceding && AiProtocol.blockedContextRow(message.text, adjacent)
        }
        val blockedTargets = request.replyTargetIndices.filterTo(HashSet()) { blocked[it] }
        if (blockedTargets.isNotEmpty()) return earlyFailure(AiResult.Failure(AiError.SAFETY_BLOCKED,
            blockedTargetIndices = blockedTargets))
        // Historical risks are omitted locally; never block a safe current message merely
        // because an unrelated historical row contains a credential or unsafe request.
        val safeIndices = validated.indices.filterNot { blocked[it] }
        val safeContext = safeIndices.map { validated[it] }
        val safeTargets = safeIndices.mapIndexedNotNull { index, original ->
            index.takeIf { original in request.replyTargetIndices }
        }
        val snapshot = try {
            synchronized(lock) { repository.load() }
        } catch (
            _: Exception
        ) {
            // No model provider has been read successfully. Report the storage
            // fault without guessing a provider or recording configuration contents.
            if (uiSink != null || observation != null) runCatching {
                publish(AiFact(digest(request.requestId), digest(request.taskId), null, 0,
                    AiError.CONFIG_STORAGE_FAILED.name, diagnosticScope = runCatching { request.diagnosticScope?.invoke() }.getOrNull(),
                    nature = AiFactNature.FAULT))
            }
            return AiResult.Failure(AiError.CONFIG_STORAGE_FAILED)
        }
        if (!ready(snapshot)) return earlyFailure(AiResult.Failure(AiError.NOT_CONFIGURED))

        var cancellationSource: String? = null
        fun validity(): AiError? {
            if (!active()) {
                if (observation != null) {
                    cancellationSource = if (Thread.currentThread().isInterrupted) "THREAD_INTERRUPTED" else "CALLER_INVALID"
                }
                return AiError.CANCELLED
            }
            val live = try {
                synchronized(lock) { repository.load() }
            } catch (_: Exception) {
                return AiError.CONFIG_STORAGE_FAILED
            }
            if (!ready(live)) return AiError.NOT_CONFIGURED
            if (!live.model.same(snapshot.model) || live.key != snapshot.key || live.revision != snapshot.revision) {
                if (observation != null) cancellationSource = "CONFIGURATION_CHANGED"
                return AiError.CANCELLED
            }
            return null
        }
        val report = if (uiSink != null || observation != null) {
            val requestDigest = digest(request.requestId)
            val taskDigest = digest(request.taskId)
            val diagnosticScope = runCatching { request.diagnosticScope?.invoke() }.getOrNull()
            fun emit(attempt: Int, code: String, attributes: Map<String, String>) {
                runCatching {
                    val transportStage = code in AI_TRANSPORT_STAGES
                    val nature = when {
                        code == AiError.CONFIG_STORAGE_FAILED.name -> AiFactNature.FAULT
                        transportStage || code in AI_NORMAL_FACTS -> AiFactNature.NORMAL
                        code in AI_FAILURE_FACTS -> AiFactNature.FAULT
                        else -> AiFactNature.NORMAL
                    }
                    publish(AiFact(requestDigest, taskDigest, snapshot.model.provider, attempt, code, attributes,
                        diagnosticScope,
                        nature = nature, transportStage = transportStage,
                        normalProgressEvidence = code in AI_NORMAL_PROGRESS_EVIDENCE))
                }
            }
            ::emit
        } else null

        fun fact(attempt: Int, code: String, attributes: () -> Map<String, String> = { emptyMap() }) {
            report?.invoke(attempt, code, if (observation != null) attributes() else emptyMap())
        }
        val payloadFor = AiProtocol.preparePayloads(snapshot.model, snapshot.personalization, safeContext, safeTargets)
        for (attempt in 1..3) {
            validity()?.let {
                fact(attempt - 1, it.name)
                return AiResult.Failure(it, attempt - 1)
            }
            // Retain the proven strict-to-simple protocol; the third submission uses
            // the same simple contract, never treats unvalidated prose as a draft.
            val mode = if (attempt == 1) Mode.STRICT_JSON else Mode.SIMPLE_JSON
            val payload = payloadFor(mode)
            fact(attempt, "ATTEMPT") {
                mapOf(
                    "mode" to mode.name,
                    // Socket connect/read limits are not an end-to-end request deadline.
                    "connectTimeoutMs" to snapshot.model.timeoutMillis.toString(),
                    "readTimeoutMs" to snapshot.model.timeoutMillis.toString(),
                    "wireDigest" to digest(payload.toString()), "contextCount" to safeContext.size.toString(),
                    "wireMessageCount" to payload.getJSONArray("messages").length().toString()
                )
            }
            val started = if (observation != null) now() else 0L
            var lastTransportStage: String? = null
            val response = try {
                transport.call(snapshot, payload, { validity() == null }, observation != null,
                    report?.let { emit -> { stage: String, attributes: Map<String, String> ->
                        if (observation != null) lastTransportStage = stage
                        emit(attempt, stage, if (observation != null) attributes else emptyMap())
                    } })
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                fact(attempt, AiError.CANCELLED.name) {
                    buildMap {
                        put("elapsedMs", (now() - started).coerceAtLeast(0).toString())
                        put("cancellationSource", "THREAD_INTERRUPTED")
                        lastTransportStage?.let { put("lastTransportStage", it) }
                    }
                }
                return AiResult.Failure(AiError.CANCELLED, attempt)
            } catch (_: Exception) {
                WireResult.Error(AiError.TRANSPORT, true)
            }
            val invalidAfterTransport = validity()
            val metadata = when (response) {
                is WireResult.Body -> response.metadata
                is WireResult.Error -> response.metadata
            }
            val fields = if (observation != null) buildMap {
                put("mode", mode.name)
                put("elapsedMs", (now() - started).coerceAtLeast(0).toString())
                lastTransportStage?.let { put("lastTransportStage", it) }
                metadata?.let {
                    it.httpStatus?.let { v -> put("httpStatus", v.toString()) }
                    it.finishReason?.let { v -> put("finishReason", v) }
                    it.contentState?.let { v -> put("contentState", v.name) }
                    it.reasoningContentState?.let { v -> put("reasoningContentState", v.name) }
                    it.providerRequestId?.let { v -> put("providerRequestId", v) }
                    it.providerErrorCode?.let { v -> put("providerErrorCode", v) }
                    it.providerErrorType?.let { v -> put("providerErrorType", v) }
                    it.providerErrorParam?.let { v -> put("providerErrorParam", v) }
                    it.usage?.let { u ->
                        put("inputTokens", u.inputTokens.toString());
                        put("outputTokens", u.outputTokens.toString())
                    }
                }
            } else emptyMap()
            if (invalidAfterTransport != null) {
                fact(attempt, invalidAfterTransport.name) {
                    fields + buildMap {
                        put("transportOutcome", when (response) {
                            is WireResult.Body -> "BODY_RECEIVED"
                            is WireResult.Error -> response.code.name
                        })
                        cancellationSource?.let { put("cancellationSource", it) }
                    }
                }
                return AiResult.Failure(invalidAfterTransport, attempt)
            }
            when (response) {
                is WireResult.Error -> {
                    fact(attempt, response.code.name) {
                        fields + buildMap {
                            put("transient", response.transient.toString())
                            if (response.code == AiError.CANCELLED)
                                cancellationSource?.let { put("cancellationSource", it) }
                        }
                    }
                    if (response.code in setOf(
                            AiError.CANCELLED, AiError.SAFETY_BLOCKED, AiError.INVALID_CONTEXT,
                            AiError.CONFIG_STORAGE_FAILED, AiError.NOT_CONFIGURED
                        )
                    )
                        return AiResult.Failure(response.code, attempt, response.transient, metadata)
                }
                is WireResult.Body -> {
                    val parsed = AiProtocol.parseDetailed(response.text, mode)
                    val decision = parsed.decision
                    if (decision == null) {
                        fact(attempt, AiError.INVALID_PROTOCOL.name) {
                            fields + ("invalidReason" to checkNotNull(parsed.invalid).name)
                        }
                    } else {
                        if (decision.draft != null && AiProtocol.blockedDraft(decision.draft)) {
                            fact(attempt, "SAFETY_BLOCKED") { fields }
                            return AiResult.Failure(AiError.SAFETY_BLOCKED, attempt, metadata = response.metadata)
                        }
                        fact(attempt, decision.action.name) { fields }
                        if (decision.action == AiAction.REPLY && !decision.draft.isNullOrBlank())
                            return AiResult.Decision(
                                decision.reason, decision.detail,
                                decision.draft, response.metadata, attempt
                            )
                    }
                }
            }
            if (attempt == 3) {
                validity()?.let {
                    fact(attempt, it.name)
                    return AiResult.Failure(it, attempt)
                }
                fact(attempt, "LOCAL_FALLBACK")
                // Local text policy, not another provider or a successful remote response.
                return AiResult.Decision(
                    "LOCAL_FALLBACK", null, "？？？",
                    AiMetadata(snapshot.model.provider, snapshot.model.model), attempt, localFallback = true
                )
            }
            // Reuse the existing retry interval for both retry opportunities.
            try {
                delay(2500L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                fact(attempt, AiError.CANCELLED.name)
                return AiResult.Failure(AiError.CANCELLED, attempt)
            }
        }
        error("UNREACHABLE")
    }

}
