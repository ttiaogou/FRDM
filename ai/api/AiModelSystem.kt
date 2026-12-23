package com.freedom.ai.api

import android.content.Context
import com.freedom.ai.config.*
import com.freedom.ai.generation.*
import com.freedom.runtimelog.RuntimeLog

/** Reply generation is the only AI capability granted to message transactions. */
fun interface AiReplyGenerator {
    fun generate(request: AiRequest): AiResult
}

/** User-owned settings; no generation or internal storage access. */
interface AiConfiguration {
    fun settings(): AiSettings
    fun saveModel(model: ModelSettings, keyChange: KeyChange = KeyChange.Keep): AiSettings
    fun savePersonalization(value: Personalization): AiSettings
    fun saveFallbackReply(value: String): AiSettings
}

/** Independent AI boundary. Configuration calls and generation run on the caller's worker. */
class AiModelSystem internal constructor(
    private val repository: AiSettingsRepository,
    private val transport: AiTransport,
    private val delay: (Long) -> Unit
) : AiReplyGenerator, AiConfiguration {
    private constructor(context: Context) :
        this(AiSettingsStore(context.applicationContext), AiHttp(), { Thread.sleep(it) })

    companion object {
        private var processOwner: AiModelSystem? = null
        @Synchronized
        fun forProcess(context: Context): AiModelSystem =
            processOwner ?: AiModelSystem(context).also { processOwner = it }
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
                        next, key, previous.personalization, previous.fallbackReply
                    )
                }.publicSettings()
        }

    override fun savePersonalization(value: Personalization): AiSettings =
        synchronized(lock) {
            repository
                .update { previous ->
                    StoredSettings(
                        previous.model, previous.key, value, previous.fallbackReply
                    )
                }.publicSettings()
        }

    override fun saveFallbackReply(value: String): AiSettings =
        synchronized(lock) {
            repository.update { previous ->
                StoredSettings(previous.model, previous.key, previous.personalization, value)
            }.publicSettings()
        }

    private fun ready(value: StoredSettings) =
        value.key.isNotBlank() &&
            value.model.address.isNotBlank() &&
            value.model.model.isNotBlank()

    override fun generate(request: AiRequest): AiResult {
        val messages = request.messages

        fun active() = !Thread.currentThread().isInterrupted
        if (!active()) return AiResult.Failure(AiError.CANCELLED)
        if (messages.isEmpty() ||
            request.replyTargetIndices.isEmpty() ||
            request.replyTargetIndices.any { it !in messages.indices }
        )
            return AiResult.Failure(AiError.INVALID_CONTEXT)
        val validated = messages.map { message ->
            val text = AiProtocol.safeText(message.text) ?: return AiResult.Failure(AiError.INVALID_CONTEXT)
            val preceding = message.precedingText?.let {
                AiProtocol.safeText(it) ?: return AiResult.Failure(AiError.INVALID_CONTEXT)
            }
            AiMessage(message.role, text, preceding, message.timeLabel?.let(AiProtocol::safeText))
        }
        val blocked = validated.mapIndexed { index, message ->
            val adjacent = validated.getOrNull(index - 1)?.text
            val preceding = message.precedingText ?: adjacent
            AiProtocol.blockedContextRow(message.text, preceding) ||
                adjacent != preceding && AiProtocol.blockedContextRow(message.text, adjacent)
        }
        val blockedTargets = request.replyTargetIndices.filterTo(HashSet()) { blocked[it] }
        if (blockedTargets.isNotEmpty()) return AiResult.Failure(AiError.SAFETY_BLOCKED,
            blockedTargetIndices = blockedTargets)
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
            return AiResult.Failure(AiError.CONFIG_STORAGE_FAILED)
        }
        if (!ready(snapshot)) return AiResult.Failure(AiError.NOT_CONFIGURED)

        val payloadFor = AiProtocol.preparePayloads(snapshot.model, snapshot.personalization, safeContext, safeTargets)
        for (attempt in 1..2) {
            if (!active()) return AiResult.Failure(AiError.CANCELLED, attempt - 1)
            val mode = if (attempt == 1) Mode.STRICT_JSON else Mode.NATIVE_TEXT
            fun failure(code: AiError, detail: String? = null) {
                val fact = "attempt=$attempt; mode=$mode; code=$code" + (detail?.let { "; $it" } ?: "")
                if (code == AiError.CANCELLED || code == AiError.SAFETY_BLOCKED)
                    RuntimeLog.normal("AI", "请求结果", fact)
                else RuntimeLog.fault("AI", "请求结果", fact)
            }
            val payload = payloadFor(mode)
            // Test-only: record time facts from the outgoing payload, not chat bodies.
            val systemPrompt = payload.getJSONArray("messages").getJSONObject(0).getString("content")
            val timeFacts = systemPrompt.substringAfter("【时间语境】", "").substringBefore("\n\n")
                .lineSequence().mapNotNull { Regex("""^(当前设备时间：\d{4}-\d{2}-\d{2} \d{2}:\d{2}(?: [A-Za-z0-9+:/_-]+)?|第\d+条前显示：\d{2}-\d{2} \d{2}:\d{2})""").find(it)?.value }
                .joinToString("; ")
            RuntimeLog.normal("AI", "时间语境核验", "attempt=$attempt; mode=$mode; rows=${safeContext.size}; targets=${safeTargets.map { it + 1 }}; $timeFacts")
            val response = try {
                transport.call(snapshot, payload)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                failure(AiError.CANCELLED, "TRANSPORT_INTERRUPTED")
                return AiResult.Failure(AiError.CANCELLED, attempt)
            } catch (error: Exception) {
                WireResult.Error(AiError.TRANSPORT, "exception=${error.javaClass.simpleName}")
            }
            if (!active()) {
                if (response is WireResult.Error && response.code != AiError.CANCELLED)
                    failure(response.code, response.detail)
                failure(AiError.CANCELLED, "AFTER_TRANSPORT")
                return AiResult.Failure(AiError.CANCELLED, attempt)
            }
            val remoteError = when (response) {
                is WireResult.Error -> {
                    failure(response.code, response.detail)
                    if (response.code in setOf(
                            AiError.CANCELLED, AiError.SAFETY_BLOCKED, AiError.INVALID_CONTEXT,
                            AiError.CONFIG_STORAGE_FAILED, AiError.NOT_CONFIGURED
                        )
                    )
                        return AiResult.Failure(response.code, attempt)
                    response.code
                }
                is WireResult.Body -> {
                    when (val parsed = AiProtocol.parseReply(response.text, mode)) {
                        is ParsedReply.Reply -> {
                            if (AiProtocol.blockedDraft(parsed.draft)) {
                                failure(AiError.SAFETY_BLOCKED, "REMOTE_DRAFT")
                                return AiResult.Failure(AiError.SAFETY_BLOCKED, attempt)
                            }
                            return AiResult.Decision(parsed.draft, attempt)
                        }
                        ParsedReply.NoReply -> return AiResult.NoReply(attempt)
                        is ParsedReply.Invalid -> {
                            failure(AiError.INVALID_PROTOCOL, parsed.reason)
                            AiError.INVALID_PROTOCOL
                        }
                    }
                }
            }
            if (attempt == 2) {
                if (!active()) return AiResult.Failure(AiError.CANCELLED, attempt)
                val candidates = snapshot.fallbackReply.lines()
                    .map(String::trim).filter(String::isNotEmpty)
                val selected = candidates.indices.randomOrNull()
                if (selected == null) {
                    RuntimeLog.fault("AI", "本地兜底选择", "candidateCount=0; selected=none; outcome=NO_CANDIDATE")
                    return AiResult.Failure(remoteError, attempt)
                }
                val fallback = candidates[selected]
                val fact = "candidateCount=${candidates.size}; selected=${selected + 1}; " +
                    "distinctCount=${candidates.distinct().size}; selectedLength=${fallback.length}"
                if (AiProtocol.blockedDraft(fallback)) {
                    RuntimeLog.normal("AI", "本地兜底选择", "$fact; outcome=SAFETY_BLOCKED")
                    return AiResult.Failure(AiError.SAFETY_BLOCKED, attempt)
                }
                RuntimeLog.normal("AI", "本地兜底选择", "$fact; outcome=SELECTED")
                return AiResult.Decision(fallback, attempt, localFallback = true)
            }
            try {
                delay(2500L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                failure(AiError.CANCELLED, "RETRY_DELAY_INTERRUPTED")
                return AiResult.Failure(AiError.CANCELLED, attempt)
            }
        }
        error("UNREACHABLE")
    }

}
