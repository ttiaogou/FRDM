package com.freedom.ai.api

import android.content.Context
import com.freedom.ai.config.*
import com.freedom.ai.generation.*
import java.security.MessageDigest

/** Independent AI boundary. Configuration calls and generation run on the caller's worker. */
class AiModelSystem internal constructor(private val repository: AiSettingsRepository,
    private val transport: AiTransport, private val delay: (Long) -> Unit,
    private val now: () -> Long, private val observation: (AiFact) -> Unit) {

    constructor(context: Context, observation: (AiFact) -> Unit = {}) :
        this(AiSettingsStore(context.applicationContext), AiHttp(), { Thread.sleep(it) }, System::currentTimeMillis, observation)

    private val lock = Any()
    fun settings(): AiSettings = synchronized(lock) { repository.load().publicSettings() }

    fun saveModel(model: ModelSettings, keyChange: KeyChange = KeyChange.Keep): AiSettings = synchronized(lock) {
        val previous = repository.load()
        val next = model.normalized()
        val sameEndpoint = previous.model.sameEndpoint(next)
        val key = when (keyChange) {
            KeyChange.Keep -> if (sameEndpoint) previous.key else ""
            KeyChange.Clear -> ""
            is KeyChange.Replace -> keyChange.value.also {
                require(it.length <= 8192 && it.none { c -> Character.isISOControl(c) }) { "INVALID_KEY" }
            }.trim()
        }
        val retainConsent = previous.granted && sameEndpoint && key == previous.key
        val changed = StoredSettings(next, key, previous.personalization,
            if (retainConsent) previous.consentVersion else 0, if (retainConsent) previous.consentAt else 0,
            previous.revision + 1)
        repository.save(changed)
        repository.load().publicSettings()
    }

    fun savePersonalization(value: Personalization): AiSettings = synchronized(lock) {
        val previous = repository.load()
        repository.save(StoredSettings(previous.model, previous.key, value, previous.consentVersion,
            previous.consentAt, previous.revision + 1))
        repository.load().publicSettings()
    }

    fun setCloudConsent(granted: Boolean): AiSettings = synchronized(lock) {
        val previous = repository.load()
        require(!granted || ready(previous)) { "NOT_CONFIGURED" }
        repository.save(StoredSettings(previous.model, previous.key, previous.personalization,
            if (granted) CONSENT_VERSION else 0, if (granted) now().coerceAtLeast(1) else 0,
            previous.revision + 1))
        repository.load().publicSettings()
    }

    private fun ready(value: StoredSettings) = value.key.isNotBlank() &&
        value.model.address.isNotBlank() && value.model.model.isNotBlank()
    private fun digest(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    fun generate(request: AiRequest): AiResult {
        val messages = request.messages
        fun active() = !Thread.currentThread().isInterrupted && runCatching(request.isCurrent).getOrDefault(false)
        if (!active()) return AiResult.Failure(AiError.CANCELLED)
        if (request.requestId.isBlank() || request.requestId.length > 256 || request.taskId.isBlank() ||
            request.taskId.length > 256 || messages.isEmpty() || messages.size > 30 ||
            messages.last().role != AiRole.USER)
            return AiResult.Failure(AiError.INVALID_CONTEXT)
        val safeContext = messages.map { message ->
            val text = AiProtocol.safeText(message.text) ?: return AiResult.Failure(AiError.INVALID_CONTEXT)
            AiMessage(message.role, text)
        }
        if (AiProtocol.blockedIncoming(safeContext.last().text)) return AiResult.Failure(AiError.SAFETY_BLOCKED)
        val snapshot = try { synchronized(lock) { repository.load() } }
            catch (_: Exception) { return AiResult.Failure(AiError.CONFIG_STORAGE_FAILED) }
        if (!ready(snapshot)) return AiResult.Failure(AiError.NOT_CONFIGURED)
        if (!snapshot.granted) return AiResult.Failure(AiError.CLOUD_NOT_AUTHORIZED)
        fun validity(): AiError? {
            if (!active()) return AiError.CANCELLED
            val live = try { synchronized(lock) { repository.load() } }
                catch (_: Exception) { return AiError.CONFIG_STORAGE_FAILED }
            if (!live.granted || live.consentAt != snapshot.consentAt) return AiError.CLOUD_NOT_AUTHORIZED
            if (!live.model.same(snapshot.model) || live.key != snapshot.key || live.revision != snapshot.revision)
                return AiError.CANCELLED
            return null
        }
        val requestDigest = digest(request.requestId); val taskDigest = digest(request.taskId)
        fun fact(attempt: Int, code: String) {
            runCatching { observation(AiFact(requestDigest, taskDigest, snapshot.model.provider, attempt, code)) }
        }
        for (attempt in 1..2) {
            validity()?.let { return AiResult.Failure(it, attempt - 1) }
            val mode = if (attempt == 1) Mode.STRICT_JSON else Mode.SIMPLE_JSON
            val payload = AiProtocol.payload(snapshot.model, snapshot.personalization, safeContext, mode)
            fact(attempt, "ATTEMPT")
            val response = try { transport.call(snapshot, payload) { validity() == null } }
                catch (_: Exception) { WireResult.Error(AiError.TRANSPORT, true) }
            validity()?.let { fact(attempt, it.name); return AiResult.Failure(it, attempt) }
            val failure = when (response) {
                is WireResult.Error -> response
                is WireResult.Body -> {
                    val decision = AiProtocol.parse(response.text, mode)
                    if (decision != null) {
                        if (decision.draft != null && AiProtocol.blockedDraft(decision.draft)) {
                            fact(attempt, "SAFETY_BLOCKED")
                            return AiResult.Failure(AiError.SAFETY_BLOCKED, attempt, metadata = response.metadata)
                        }
                        fact(attempt, decision.action.name)
                        return AiResult.Decision(decision.action, decision.reason, decision.detail,
                            decision.draft, response.metadata, attempt)
                    }
                    WireResult.Error(AiError.INVALID_PROTOCOL, retryFormat = true, metadata = response.metadata)
                }
            }
            fact(attempt, failure.code.name)
            if (attempt == 2 || !failure.retryFormat) return AiResult.Failure(failure.code, attempt,
                failure.transient, failure.metadata)
            try { delay(2500L) } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return AiResult.Failure(AiError.CANCELLED, attempt)
            }
        }
        error("UNREACHABLE")
    }
}
