package com.freedom.ocr

/** OCR 插件连接与单次识别的可观测生命周期状态。 */
enum class OcrLifecycleState {
    IDLE,
    DISCOVERING,
    PLUGIN_NOT_INSTALLED,
    SERVICE_NOT_DISCOVERED,
    PLUGIN_DISABLED,
    PLATFORM_UNSUPPORTED,
    PERMISSION_DENIED,
    PROTOCOL_INCOMPATIBLE,
    BINDING,
    BIND_FAILED,
    SERVICE_READY,
    OCR_RUNNING,
    OCR_SUCCESS,
    OCR_EMPTY_RESULT,
    OCR_CALL_FAILED,
    OCR_IMAGE_TRANSFER_FAILED,
    OCR_TIMEOUT,
}

/** Live connection fact derived by the sole OcrManager owner, independent of request outcome. */
enum class OcrConnectionStatus {
    NOT_CONNECTED,
    CONNECTING,
    CONNECTED,
    RECOVERING,
    UNAVAILABLE,
}

/** Projects the existing connection owner's live facts without treating request outcomes as connection authority. */
internal fun ocrConnectionStatusFromFacts(
    closed: Boolean,
    recoveryActive: Boolean,
    hasBinding: Boolean,
    bindingHealthy: Boolean,
    lifecycle: OcrLifecycleState,
): OcrConnectionStatus {
    if (closed) return OcrConnectionStatus.NOT_CONNECTED
    if (recoveryActive) return OcrConnectionStatus.RECOVERING
    if (hasBinding) return if (bindingHealthy) OcrConnectionStatus.CONNECTED else OcrConnectionStatus.UNAVAILABLE
    return when (lifecycle) {
        OcrLifecycleState.DISCOVERING,
        OcrLifecycleState.BINDING -> OcrConnectionStatus.CONNECTING
        OcrLifecycleState.BIND_FAILED,
        OcrLifecycleState.PLUGIN_NOT_INSTALLED,
        OcrLifecycleState.SERVICE_NOT_DISCOVERED,
        OcrLifecycleState.PLUGIN_DISABLED,
        OcrLifecycleState.PLATFORM_UNSUPPORTED,
        OcrLifecycleState.PERMISSION_DENIED,
        OcrLifecycleState.PROTOCOL_INCOMPATIBLE,
        OcrLifecycleState.OCR_CALL_FAILED,
        OcrLifecycleState.OCR_IMAGE_TRANSFER_FAILED,
        OcrLifecycleState.OCR_TIMEOUT -> OcrConnectionStatus.UNAVAILABLE
        else -> OcrConnectionStatus.NOT_CONNECTED
    }
}

/** 插件连接/调用失败的稳定分类；UI 和日志不再依赖自由文本猜测原因。 */
enum class OcrPluginFailureKind {
    PLUGIN_NOT_INSTALLED,
    SERVICE_NOT_DISCOVERED,
    PLUGIN_DISABLED,
    UNSUPPORTED_PLATFORM,
    PERMISSION_DENIED,
    PROTOCOL_INCOMPATIBLE,
    BIND_REJECTED,
    BIND_TIMEOUT,
    SERVICE_DISCONNECTED,
    BINDER_DIED,
    REMOTE_CALL_FAILED,
    IMAGE_TRANSFER_FAILED,
    OCR_TIMEOUT,
    OCR_TOTAL_BUDGET_EXHAUSTED,
    OCR_NO_PROGRESS,
    OCR_NATIVE_EXIT_TIMEOUT,
    OCR_CLEANUP_FAILED,
    OCR_COLD_LOAD_TIMEOUT,
    OCR_HOST_BATCH_TIMEOUT,
    OCR_WATCHDOG_FAILED,
    OCR_INPUT_INVALID,
    REQUEST_CANCELLED,
    REQUEST_INVALIDATED,
    BUSY_DEFERRED,
    UNKNOWN,
}

internal data class OcrLifecycleTransition(
    val previous: OcrLifecycleState,
    val current: OcrLifecycleState,
    val requestId: String,
    val attempt: Int,
    val packageName: String?,
    val reason: String,
    val atElapsedRealtimeMs: Long,
    val sequence: Long,
)

/**
 * 纯 Kotlin OCR 状态机。状态只由 OcrManager 持有；时钟和诊断回调可注入，便于 JVM 测试。
 * 状态机不保存图片、消息正文、用户 ID 或任何 OCR 识别文本。
 */
internal class OcrLifecycleStateMachine(
    private val nowElapsedRealtimeMs: () -> Long = System::currentTimeMillis,
    private val onTransition: ((OcrLifecycleTransition) -> Unit)? = null,
) {
    private val lock = Any()
    private var currentState = OcrLifecycleState.IDLE
    private var sequence = 0L

    fun current(): OcrLifecycleState = synchronized(lock) { currentState }

    fun transition(
        next: OcrLifecycleState,
        requestId: String,
        attempt: Int = 1,
        packageName: String? = null,
        reason: String,
        report: ((OcrLifecycleTransition) -> Unit)? = onTransition,
    ): Boolean {
        val transition = synchronized(lock) {
            val previous = currentState
            if (previous == next) return true
            if (next !in ALLOWED_TRANSITIONS.getValue(previous)) return false
            currentState = next
            val currentSequence = ++sequence
            if (report == null) return true
            OcrLifecycleTransition(
                previous = previous,
                current = next,
                requestId = requestId,
                attempt = attempt,
                packageName = packageName,
                reason = reason,
                atElapsedRealtimeMs = nowElapsedRealtimeMs(),
                sequence = currentSequence,
            )
        }
        report?.invoke(transition)
        return true
    }

    companion object {
        private val RECOVERABLE_TERMINAL_STATES = setOf(
            OcrLifecycleState.DISCOVERING,
            OcrLifecycleState.BINDING,
            OcrLifecycleState.IDLE,
        )
        private val OCR_RESULT_STATES = setOf(
            OcrLifecycleState.OCR_SUCCESS,
            OcrLifecycleState.OCR_EMPTY_RESULT,
            OcrLifecycleState.OCR_CALL_FAILED,
            OcrLifecycleState.OCR_IMAGE_TRANSFER_FAILED,
            OcrLifecycleState.OCR_TIMEOUT,
        )
        private val PLUGIN_DISCOVERY_FAILURES = setOf(
            OcrLifecycleState.PLUGIN_NOT_INSTALLED,
            OcrLifecycleState.SERVICE_NOT_DISCOVERED,
            OcrLifecycleState.PLUGIN_DISABLED,
            OcrLifecycleState.PLATFORM_UNSUPPORTED,
            OcrLifecycleState.PERMISSION_DENIED,
            OcrLifecycleState.PROTOCOL_INCOMPATIBLE,
        )
        private val ALLOWED_TRANSITIONS: Map<OcrLifecycleState, Set<OcrLifecycleState>> = buildMap {
            put(OcrLifecycleState.IDLE, setOf(OcrLifecycleState.DISCOVERING, OcrLifecycleState.IDLE))
            val discoveryTargets = RECOVERABLE_TERMINAL_STATES + PLUGIN_DISCOVERY_FAILURES + setOf(
                OcrLifecycleState.BIND_FAILED,
                OcrLifecycleState.SERVICE_READY,
                OcrLifecycleState.OCR_TIMEOUT,
            )
            put(OcrLifecycleState.DISCOVERING, discoveryTargets)
            put(OcrLifecycleState.BINDING, discoveryTargets)
            put(
                OcrLifecycleState.BIND_FAILED,
                RECOVERABLE_TERMINAL_STATES + setOf(OcrLifecycleState.SERVICE_READY) + PLUGIN_DISCOVERY_FAILURES
            )
            put(
                OcrLifecycleState.SERVICE_READY,
                setOf(
                    OcrLifecycleState.OCR_RUNNING,
                    OcrLifecycleState.DISCOVERING,
                    OcrLifecycleState.OCR_TIMEOUT,
                    OcrLifecycleState.IDLE,
                    OcrLifecycleState.BIND_FAILED,
                )
            )
            put(
                OcrLifecycleState.OCR_RUNNING,
                OCR_RESULT_STATES + setOf(
                    OcrLifecycleState.SERVICE_READY,
                    OcrLifecycleState.BIND_FAILED,
                    OcrLifecycleState.IDLE,
                )
            )
            OCR_RESULT_STATES.filter { it != OcrLifecycleState.OCR_TIMEOUT }.forEach { state ->
                put(
                    state,
                    setOf(
                        OcrLifecycleState.OCR_RUNNING,
                        OcrLifecycleState.SERVICE_READY,
                        OcrLifecycleState.DISCOVERING,
                        OcrLifecycleState.IDLE,
                        OcrLifecycleState.BIND_FAILED,
                    )
                )
            }
            // A timed-out request may only be reset for a new discovery cycle; late callbacks
            // from the expired bind/detect request must never promote it back to READY or SUCCESS.
            put(OcrLifecycleState.OCR_TIMEOUT, setOf(OcrLifecycleState.DISCOVERING, OcrLifecycleState.IDLE))
            PLUGIN_DISCOVERY_FAILURES.forEach { state ->
                put(state, RECOVERABLE_TERMINAL_STATES)
            }
        }
    }
}

internal enum class OcrRecoveryAction {
    REACQUIRE_FRESH_OBSERVATION,
    FAIL_CURRENT_INPUT,
    CANCELLED,
    INVALIDATED,
    DEFER_BUSY,
}

/** Host recovery classification; callers receive the typed failure, not a business recovery decision. */
internal fun OcrPluginFailureKind.recoveryAction(): OcrRecoveryAction =
    when (this) {
        OcrPluginFailureKind.BIND_REJECTED,
        OcrPluginFailureKind.BIND_TIMEOUT,
        OcrPluginFailureKind.SERVICE_DISCONNECTED,
        OcrPluginFailureKind.BINDER_DIED,
        OcrPluginFailureKind.OCR_TIMEOUT,
        OcrPluginFailureKind.OCR_TOTAL_BUDGET_EXHAUSTED,
        OcrPluginFailureKind.OCR_NO_PROGRESS,
        OcrPluginFailureKind.OCR_NATIVE_EXIT_TIMEOUT,
        OcrPluginFailureKind.OCR_CLEANUP_FAILED,
        OcrPluginFailureKind.OCR_COLD_LOAD_TIMEOUT,
        OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT,
        OcrPluginFailureKind.OCR_WATCHDOG_FAILED,
        OcrPluginFailureKind.UNKNOWN,
        OcrPluginFailureKind.IMAGE_TRANSFER_FAILED -> OcrRecoveryAction.REACQUIRE_FRESH_OBSERVATION
        OcrPluginFailureKind.REMOTE_CALL_FAILED -> OcrRecoveryAction.REACQUIRE_FRESH_OBSERVATION
        OcrPluginFailureKind.OCR_INPUT_INVALID,
        OcrPluginFailureKind.PLUGIN_NOT_INSTALLED,
        OcrPluginFailureKind.SERVICE_NOT_DISCOVERED,
        OcrPluginFailureKind.PLUGIN_DISABLED,
        OcrPluginFailureKind.PERMISSION_DENIED,
        OcrPluginFailureKind.PROTOCOL_INCOMPATIBLE,
        OcrPluginFailureKind.UNSUPPORTED_PLATFORM -> OcrRecoveryAction.FAIL_CURRENT_INPUT
        OcrPluginFailureKind.REQUEST_CANCELLED -> OcrRecoveryAction.CANCELLED
        OcrPluginFailureKind.REQUEST_INVALIDATED -> OcrRecoveryAction.INVALIDATED
        OcrPluginFailureKind.BUSY_DEFERRED -> OcrRecoveryAction.DEFER_BUSY
    }

internal fun OcrPluginFailureKind.toLifecycleState(): OcrLifecycleState =
    when (this) {
        OcrPluginFailureKind.PLUGIN_NOT_INSTALLED -> OcrLifecycleState.PLUGIN_NOT_INSTALLED
        OcrPluginFailureKind.SERVICE_NOT_DISCOVERED -> OcrLifecycleState.SERVICE_NOT_DISCOVERED
        OcrPluginFailureKind.PLUGIN_DISABLED -> OcrLifecycleState.PLUGIN_DISABLED
        OcrPluginFailureKind.UNSUPPORTED_PLATFORM -> OcrLifecycleState.PLATFORM_UNSUPPORTED
        OcrPluginFailureKind.PERMISSION_DENIED -> OcrLifecycleState.PERMISSION_DENIED
        OcrPluginFailureKind.PROTOCOL_INCOMPATIBLE -> OcrLifecycleState.PROTOCOL_INCOMPATIBLE
        OcrPluginFailureKind.BIND_REJECTED,
        OcrPluginFailureKind.BIND_TIMEOUT,
        OcrPluginFailureKind.SERVICE_DISCONNECTED,
        OcrPluginFailureKind.BINDER_DIED -> OcrLifecycleState.BIND_FAILED
        OcrPluginFailureKind.REMOTE_CALL_FAILED,
        OcrPluginFailureKind.UNKNOWN,
        OcrPluginFailureKind.REQUEST_CANCELLED,
        OcrPluginFailureKind.REQUEST_INVALIDATED,
        OcrPluginFailureKind.BUSY_DEFERRED -> OcrLifecycleState.OCR_CALL_FAILED
        OcrPluginFailureKind.IMAGE_TRANSFER_FAILED,
        OcrPluginFailureKind.OCR_INPUT_INVALID -> OcrLifecycleState.OCR_IMAGE_TRANSFER_FAILED
        OcrPluginFailureKind.OCR_TIMEOUT,
        OcrPluginFailureKind.OCR_TOTAL_BUDGET_EXHAUSTED,
        OcrPluginFailureKind.OCR_NO_PROGRESS,
        OcrPluginFailureKind.OCR_NATIVE_EXIT_TIMEOUT,
        OcrPluginFailureKind.OCR_CLEANUP_FAILED,
        OcrPluginFailureKind.OCR_COLD_LOAD_TIMEOUT,
        OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT,
        OcrPluginFailureKind.OCR_WATCHDOG_FAILED -> OcrLifecycleState.OCR_TIMEOUT
    }

internal fun OcrPluginFailureKind.isRetryable(): Boolean =
    recoveryAction() == OcrRecoveryAction.REACQUIRE_FRESH_OBSERVATION

/** Failures that describe a connection/bind boundary, not OCR/model execution. */
internal fun OcrPluginFailureKind.isRetryableOcrConnectionBindFailure(): Boolean = this in setOf(
    OcrPluginFailureKind.BIND_REJECTED,
    OcrPluginFailureKind.BIND_TIMEOUT,
    OcrPluginFailureKind.SERVICE_DISCONNECTED,
    OcrPluginFailureKind.BINDER_DIED,
    OcrPluginFailureKind.REMOTE_CALL_FAILED,
)

/** These failures retire the captured OCR frame, not the business task or send journal. */
internal fun OcrPluginFailureKind.requiresFreshOcrObservation(): Boolean = recoveryAction() == OcrRecoveryAction.REACQUIRE_FRESH_OBSERVATION

internal class OcrRequestCancelledException : java.util.concurrent.CancellationException("OCR_REQUEST_CANCELLED")

internal class OcrRequestInvalidatedException : java.util.concurrent.CancellationException("OCR_REQUEST_INVALIDATED")

internal fun OcrPluginFailureKind.isOcrTimeoutKind(): Boolean = toLifecycleState() == OcrLifecycleState.OCR_TIMEOUT
