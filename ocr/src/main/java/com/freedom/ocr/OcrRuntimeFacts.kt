package com.freedom.ocr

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
    operationActive: Boolean,
    recoveryActive: Boolean,
    hasBinding: Boolean,
    bindingHealthy: Boolean,
    connectionFailed: Boolean,
): OcrConnectionStatus {
    if (closed) return OcrConnectionStatus.NOT_CONNECTED
    if (recoveryActive) return OcrConnectionStatus.RECOVERING
    if (operationActive) return OcrConnectionStatus.CONNECTING
    if (hasBinding && bindingHealthy) return OcrConnectionStatus.CONNECTED
    return if (hasBinding || connectionFailed) OcrConnectionStatus.UNAVAILABLE else OcrConnectionStatus.NOT_CONNECTED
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

/** Failures that describe a connection/bind boundary, not OCR/model execution. */
internal fun OcrPluginFailureKind.isRetryableOcrConnectionBindFailure(): Boolean = when (this) {
    OcrPluginFailureKind.BIND_REJECTED,
    OcrPluginFailureKind.BIND_TIMEOUT,
    OcrPluginFailureKind.SERVICE_DISCONNECTED,
    OcrPluginFailureKind.BINDER_DIED,
    OcrPluginFailureKind.REMOTE_CALL_FAILED -> true
    else -> false
}

internal class OcrRequestCancelledException : java.util.concurrent.CancellationException("OCR_REQUEST_CANCELLED")

internal class OcrRequestInvalidatedException : java.util.concurrent.CancellationException("OCR_REQUEST_INVALIDATED")

internal fun OcrPluginFailureKind.isOcrTimeoutKind(): Boolean = when (this) {
    OcrPluginFailureKind.OCR_TIMEOUT,
    OcrPluginFailureKind.OCR_TOTAL_BUDGET_EXHAUSTED,
    OcrPluginFailureKind.OCR_NO_PROGRESS,
    OcrPluginFailureKind.OCR_NATIVE_EXIT_TIMEOUT,
    OcrPluginFailureKind.OCR_CLEANUP_FAILED,
    OcrPluginFailureKind.OCR_COLD_LOAD_TIMEOUT,
    OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT,
    OcrPluginFailureKind.OCR_WATCHDOG_FAILED -> true
    else -> false
}
