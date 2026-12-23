package com.freedom.transactions.wechat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import com.freedom.ocr.OcrManager
import com.freedom.runtimelog.RuntimeLog
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.floor
import kotlin.math.ceil

/** Research: preserve OCR lines and coordinates without inferring message roles or grouping. */
internal object WechatListOcr {
    fun recognize(context: Context, screenshot: Bitmap, screenBounds: Rect, listBounds: Rect?,
                  sessionId: String, eventId: String, active: () -> Boolean) {
        val facts = JSONObject().put("captureSessionId", sessionId).put("eventId", eventId)
        fun report(status: String) {
            RuntimeLog.normal("微信OCR", "消息列表识别", facts.put("status", status).toString())
        }
        if (!active()) return
        if (listBounds == null) {
            report("LIST_BOUNDS_UNAVAILABLE")
            return
        }
        val region = Rect(listBounds)
        if (!region.intersect(screenBounds)) {
            report("INVALID_REGION")
            return
        }
        // Research candidate: exclude the outer 15% on each side of the native list.
        val inset = (listBounds.width() * 0.15).toInt()
        val body = Rect(listBounds.left + inset, listBounds.top, listBounds.right - inset, listBounds.bottom)
        facts.put("ocrVariant", "CENTER_70_PERCENT")
            .put("fullListBounds", region.flattenToString())
        if (!region.intersect(body)) {
            report("INVALID_BODY_REGION")
            return
        }
        facts.put("bodyBounds", region.flattenToString())
        val sx = screenshot.width.toDouble() / screenBounds.width()
        val sy = screenshot.height.toDouble() / screenBounds.height()
        val pixels = Rect(
            floor((region.left - screenBounds.left) * sx).toInt().coerceIn(0, screenshot.width),
            floor((region.top - screenBounds.top) * sy).toInt().coerceIn(0, screenshot.height),
            ceil((region.right - screenBounds.left) * sx).toInt().coerceIn(0, screenshot.width),
            ceil((region.bottom - screenBounds.top) * sy).toInt().coerceIn(0, screenshot.height))
        facts.put("listBounds", listBounds.flattenToString())
            .put("screenBounds", screenBounds.flattenToString())
            .put("cropPixels", pixels.flattenToString())
            .put("cropWidth", pixels.width()).put("cropHeight", pixels.height())
            .put("cropPixelCount", pixels.width().toLong() * pixels.height())
        if (pixels.isEmpty) {
            report("INVALID_PIXELS")
            return
        }
        val started = SystemClock.elapsedRealtime()
        facts.put("ocrStartedElapsedRealtime", started)
        try {
            val input = Bitmap.createBitmap(screenshot, pixels.left, pixels.top, pixels.width(), pixels.height())
            try {
                val lines = OcrManager.shared(context).recognize(input)
                val result = JSONArray()
                for (line in lines) {
                    val raw = JSONArray()
                    val mapped = JSONArray()
                    for ((x, y) in line.points) {
                        raw.put(JSONArray().put(x.toDouble()).put(y.toDouble()))
                        mapped.put(JSONArray()
                            .put(screenBounds.left + (pixels.left + x.toDouble()) / sx)
                            .put(screenBounds.top + (pixels.top + y.toDouble()) / sy))
                    }
                    result.put(JSONObject().put("text", line.text).put("confidence", line.confidence.toDouble())
                        .put("cropPoints", raw).put("screenPoints", mapped))
                }
                facts.put("lines", result).put("lineCount", lines.size)
                    .put("ocrElapsedMs", SystemClock.elapsedRealtime() - started)
                report(if (lines.isEmpty()) "EMPTY_RESULT" else "RESULT")
            } finally { if (input !== screenshot) input.recycle() }
        } catch (failure: Exception) {
            facts.put("errorType", failure.javaClass.name)
                .put("ocrElapsedMs", SystemClock.elapsedRealtime() - started)
            report("FAILED")
        }
    }
}
