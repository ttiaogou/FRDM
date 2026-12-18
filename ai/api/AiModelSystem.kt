package com.freedom.ai.api

import android.content.Context
import com.freedom.ai.config.*
import com.freedom.ai.generation.*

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

    override fun generate(request: AiRequest): AiResult {
        val messages = request.messages

        fun active() = !Thread.currentThread().isInterrupted
        if (!active()) return AiResult.Failure(AiError.CANCELLED)
        if (request.requestId.isBlank() ||
            request.requestId.length > 256 ||
            request.taskId.isBlank() ||
            request.taskId.length > 256 ||
            messages.isEmpty() ||
            messages.size > 30 ||
            request.replyTargetIndices.isEmpty() ||
            request.replyTargetIndices.any { messages.getOrNull(it)?.role != AiRole.USER }
        )
            return AiResult.Failure(AiError.INVALID_CONTEXT)
        val validated = messages.map { message ->
            val text = AiProtocol.safeText(message.text) ?: return AiResult.Failure(AiError.INVALID_CONTEXT)
            val preceding = message.precedingText?.let {
                AiProtocol.safeText(it) ?: return AiResult.Failure(AiError.INVALID_CONTEXT)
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

        fun validity(): AiError? {
            if (!active()) return AiError.CANCELLED
            val live = try {
                synchronized(lock) { repository.load() }
            } catch (_: Exception) {
                return AiError.CONFIG_STORAGE_FAILED
            }
            if (!ready(live)) return AiError.NOT_CONFIGURED
            if (!live.model.same(snapshot.model) || live.key != snapshot.key || live.revision != snapshot.revision)
                return AiError.CANCELLED
            return null
        }
        val payloadFor = AiProtocol.preparePayloads(snapshot.model, snapshot.personalization, safeContext, safeTargets)
        for (attempt in 1..3) {
            validity()?.let {
                return AiResult.Failure(it, attempt - 1)
            }
            // Retain the proven strict-to-simple protocol; the third submission uses
            // the same simple contract, never treats unvalidated prose as a draft.
            val mode = if (attempt == 1) Mode.STRICT_JSON else Mode.SIMPLE_JSON
            val payload = payloadFor(mode)
            val response = try {
                transport.call(snapshot, payload) { validity() == null }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return AiResult.Failure(AiError.CANCELLED, attempt)
            } catch (_: Exception) {
                WireResult.Error(AiError.TRANSPORT, true)
            }
            val invalidAfterTransport = validity()
            val metadata = when (response) {
                is WireResult.Body -> response.metadata
                is WireResult.Error -> response.metadata
            }
            if (invalidAfterTransport != null) {
                return AiResult.Failure(invalidAfterTransport, attempt)
            }
            when (response) {
                is WireResult.Error -> {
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
                    if (decision != null) {
                        if (decision.draft != null && AiProtocol.blockedDraft(decision.draft)) {
                            return AiResult.Failure(AiError.SAFETY_BLOCKED, attempt, metadata = response.metadata)
                        }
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
                    return AiResult.Failure(it, attempt)
                }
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
                return AiResult.Failure(AiError.CANCELLED, attempt)
            }
        }
        error("UNREACHABLE")
    }

}
