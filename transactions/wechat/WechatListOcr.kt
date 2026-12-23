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

/** Research: acquire OCR facts and deliver the same image and coordinates to the text parser. */
internal object WechatListOcr {
    fun recognize(context: Context, screenshot: Bitmap, screenBounds: Rect, listBounds: Rect?,
                  sessionId: String, eventId: String, listFacts: WechatScreenshot.ListFacts?, active: () -> Boolean): WechatTextParser.Result? {
        val facts = JSONObject().put("captureSessionId", sessionId).put("eventId", eventId)
        fun report(status: String) {
            RuntimeLog.normal("微信OCR", "消息列表识别", facts.put("status", status).toString())
        }
        if (!active()) return null
        if (listBounds == null) {
            report("LIST_BOUNDS_UNAVAILABLE")
            return null
        }
        val region = Rect(listBounds)
        if (!region.intersect(screenBounds)) {
            report("INVALID_REGION")
            return null
        }
        // Research candidate: exclude the outer 15% on each side of the native list.
        val fullRegion = Rect(region)
        val inset = (listBounds.width() * 0.15).toInt()
        val body = Rect(listBounds.left + inset, listBounds.top, listBounds.right - inset, listBounds.bottom)
        facts.put("ocrVariant", "CENTER_70_PERCENT")
            .put("fullListBounds", region.flattenToString())
        if (!region.intersect(body)) {
            report("INVALID_BODY_REGION")
            return null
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
            return null
        }
        val fullPixels = Rect(
            floor((fullRegion.left - screenBounds.left) * sx).toInt().coerceIn(0, screenshot.width),
            floor((fullRegion.top - screenBounds.top) * sy).toInt().coerceIn(0, screenshot.height),
            ceil((fullRegion.right - screenBounds.left) * sx).toInt().coerceIn(0, screenshot.width),
            ceil((fullRegion.bottom - screenBounds.top) * sy).toInt().coerceIn(0, screenshot.height))
        val started = SystemClock.elapsedRealtime()
        facts.put("ocrStartedElapsedRealtime", started)
        try {
            val input = Bitmap.createBitmap(screenshot, pixels.left, pixels.top, pixels.width(), pixels.height())
            try {
                val lines = OcrManager.shared(context).recognize(input)
                val result = JSONArray()
                val parserLines = ArrayList<WechatTextParser.Line>()
                for (line in lines) {
                    val raw = JSONArray()
                    val mapped = JSONArray()
                    for ((x, y) in line.points) {
                        raw.put(JSONArray().put(x.toDouble()).put(y.toDouble()))
                        mapped.put(JSONArray()
                            .put(screenBounds.left + (pixels.left + x.toDouble()) / sx)
                            .put(screenBounds.top + (pixels.top + y.toDouble()) / sy))
                    }
                    if (line.points.isNotEmpty()) {
                        parserLines.add(WechatTextParser.Line(line.text, WechatTextParser.Box(
                            floor(line.points.minOf { it.first }.toDouble() + pixels.left - fullPixels.left).toInt(),
                            floor(line.points.minOf { it.second }.toDouble() + pixels.top - fullPixels.top).toInt(),
                            ceil(line.points.maxOf { it.first }.toDouble() + pixels.left - fullPixels.left).toInt(),
                            ceil(line.points.maxOf { it.second }.toDouble() + pixels.top - fullPixels.top).toInt())))
                    }
                    result.put(JSONObject().put("text", line.text).put("confidence", line.confidence.toDouble())
                        .put("cropPoints", raw).put("screenPoints", mapped))
                }
                facts.put("lines", result).put("lineCount", lines.size)
                    .put("ocrElapsedMs", SystemClock.elapsedRealtime() - started)
                report(if (lines.isEmpty()) "EMPTY_RESULT" else "RESULT")
                if (!active()) return null
                val colors = IntArray(fullPixels.width() * fullPixels.height())
                screenshot.getPixels(colors, 0, fullPixels.width(), fullPixels.left, fullPixels.top,
                    fullPixels.width(), fullPixels.height())
                val parsed = try {
                    WechatTextParser.parse(colors, fullPixels.width(), fullPixels.height(), parserLines)
                } catch (failure: Exception) {
                    RuntimeLog.normal("微信文本解析", "解析失败", JSONObject()
                        .put("eventId", eventId).put("errorType", failure.javaClass.name).toString())
                    return null
                }
                val messages = JSONArray()
                for (message in parsed.messages) {
                    val box = message.box
                    messages.put(JSONObject().put("direction", message.direction.name).put("text", message.text)
                        .put("box", JSONArray().put(box.left).put(box.top).put(box.right).put(box.bottom)))
                }
                RuntimeLog.normal("微信文本解析", "解析结果", JSONObject()
                    .put("captureSessionId", sessionId).put("eventId", eventId)
                    .put("listPixelBounds", fullPixels.flattenToString()).put("messages", messages)
                    .put("listFacts", listFacts?.let { JSONObject().put("eventType", it.eventType)
                        .put("contentChangeTypes", it.contentChangeTypes).put("itemCount", it.itemCount)
                        .put("fromIndex", it.fromIndex).put("toIndex", it.toIndex) } ?: JSONObject.NULL)
                    .put("unassociatedCount", parsed.unassociated.size).toString())
                return parsed
            } finally { if (input !== screenshot) input.recycle() }
        } catch (failure: Exception) {
            facts.put("errorType", failure.javaClass.name)
                .put("ocrElapsedMs", SystemClock.elapsedRealtime() - started)
            report("FAILED")
            return null
        }
    }
}
