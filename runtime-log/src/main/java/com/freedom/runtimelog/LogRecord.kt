package com.freedom.runtimelog

import org.json.JSONObject

internal data class LogRecord(
    val timestamp: Long,
    val source: String,
    val action: String,
    val result: String,
    val fault: Boolean,
    val attachment: String? = null,
    val attachmentError: String? = null
) {
    fun jsonLine(): String = JSONObject()
        .put("timestamp", timestamp)
        .put("source", source)
        .put("action", action)
        .put("result", result)
        .put("fault", fault)
        .put("attachment", attachment)
        .put("attachmentError", attachmentError)
        .toString()
}
