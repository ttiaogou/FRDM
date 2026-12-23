package com.freedom.transactions.wechat

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import com.freedom.runtimelog.RuntimeLog
import com.freedom.transactions.screenshot.captureNative
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Research only: one native screenshot in flight, no event or node retained. */
class WechatScreenshot(private val service: AccessibilityService) {
    /** Original event attributes, not a message count or a new-message decision. */
    data class ListFacts(val eventType: Int, val contentChangeTypes: Int,
                         val itemCount: Int, val fromIndex: Int, val toIndex: Int)

    internal data class TextFacts(val eventId: String, val listFacts: ListFacts?,
                                  val listPixels: Rect, val parsed: WechatTextParser.Result)

    private fun parseText(crop: Bitmap, region: Rect, listBounds: Rect?, sessionId: String,
                          eventId: String, listFacts: ListFacts?, active: () -> Boolean): TextFacts? {
        val ocr = WechatListOcr.recognize(service, crop, region, listBounds, sessionId, eventId, active)
            ?: return null
        if (!active()) return null
        val parsed = try {
            val p = ocr.pixels
            val colors = IntArray(p.width() * p.height())
            crop.getPixels(colors, 0, p.width(), p.left, p.top, p.width(), p.height())
            WechatTextParser.parse(colors, p.width(), p.height(), ocr.lines.map { line ->
                val b = line.bounds
                WechatTextParser.Line(line.text, WechatTextParser.Box(b.left, b.top, b.right, b.bottom))
            })
        } catch (failure: Exception) {
            RuntimeLog.normal("微信文本解析", "解析失败", JSONObject()
                .put("eventId", eventId).put("errorType", failure.javaClass.name).toString())
            return null
        }
        return TextFacts(eventId, listFacts, ocr.pixels, parsed)
    }

    private fun recordText(sessionId: String, result: TextFacts) {
        val messages = org.json.JSONArray()
        for (message in result.parsed.messages) {
            val box = message.box
            messages.put(JSONObject().put("direction", message.direction.name).put("text", message.text)
                .put("box", org.json.JSONArray().put(box.left).put(box.top).put(box.right).put(box.bottom)))
        }
        RuntimeLog.normal("微信文本解析", "解析结果", JSONObject()
            .put("captureSessionId", sessionId).put("eventId", result.eventId)
            .put("listPixelBounds", result.listPixels.flattenToString()).put("messages", messages)
            .put("unassociatedCount", result.parsed.unassociated.size).toString())
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val busy = AtomicBoolean(false)

    @Suppress("DEPRECATION")
    private fun activeBounds(windowId: Int): Rect? {
        val root = service.rootInActiveWindow ?: return null
        try {
            if (root.packageName?.toString() != "com.tencent.mm" || root.windowId != windowId) return null
            val window = root.window ?: return null
            try {
                return Rect().also { window.getBoundsInScreen(it) }.takeUnless { it.isEmpty }
            } finally { window.recycle() }
        } finally { root.recycle() }
    }

    fun capture(sessionId: String, eventId: String, windowId: Int, received: Long, listBounds: Rect?, listFacts: ListFacts?, active: () -> Boolean) {
        val facts = JSONObject().put("captureSessionId", sessionId).put("eventId", eventId)
            .put("windowId", windowId).put("receivedElapsedRealtime", received)
            .put("listFacts", listFacts?.let { JSONObject().put("eventType", it.eventType)
                .put("contentChangeTypes", it.contentChangeTypes).put("itemCount", it.itemCount)
                .put("fromIndex", it.fromIndex).put("toIndex", it.toIndex) } ?: JSONObject.NULL)
        fun report(status: String) {
            RuntimeLog.normal("微信截图", "原生采集", facts.put("status", status).toString())
        }
        if (!busy.compareAndSet(false, true)) {
            report("BUSY")
            return
        }
        try {
            worker.execute {
                try {
                    if (!active()) return@execute
                    if (Build.VERSION.SDK_INT < 30) {
                        report("UNSUPPORTED_API")
                        return@execute
                    }
                    val bounds = activeBounds(windowId)
                    if (bounds == null) {
                        report("WINDOW_UNAVAILABLE")
                        return@execute
                    }
                    facts.put("windowBounds", bounds.flattenToString())
                        .put("requestElapsedRealtime", SystemClock.elapsedRealtime())
                    captureNative(service, windowId, bounds,
                        contentMatches = { active() && activeBounds(windowId) == bounds },
                        waitMillis = { 2000L },
                        unavailable = { _, _ -> report("UNAVAILABLE") },
                        invalid = { report("INVALID") },
                        platformFailure = { isolated ->
                            facts.put("isolated", isolated)
                            report("PLATFORM_FAILURE")
                        },
                        consume = { bitmap, source, isolated ->
                            facts.put("captureReturnedElapsedRealtime", SystemClock.elapsedRealtime())
                                .put("isolated", isolated)
                                .put("sourceBounds", source.flattenToString())
                                .put("width", bitmap.width).put("height", bitmap.height)
                            val software = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                            if (software == null) {
                                report("COPY_FAILED")
                            } else {
                                try {
                                    // Display capture is cropped to the authorized window before persistence.
                                    val region = Rect(bounds)
                                    if (!region.intersect(source)) {
                                        report("INVALID_REGION")
                                    } else {
                                        val crop = if (isolated) software else Bitmap.createBitmap(software,
                                            region.left - source.left, region.top - source.top,
                                            region.width(), region.height())
                                        try {
                                            if (!active() || activeBounds(windowId) != bounds) {
                                                report("WINDOW_INVALID")
                                            } else {
                                                // Evidence is best effort, never a prerequisite for OCR.
                                                try {
                                                    val bytes = ByteArrayOutputStream()
                                                    if (crop.compress(Bitmap.CompressFormat.PNG, 100, bytes)) {
                                                        val encoded = bytes.toByteArray()
                                                        facts.put("savedBounds", region.flattenToString())
                                                            .put("savedWidth", crop.width).put("savedHeight", crop.height)
                                                            .put("status", "CAPTURED")
                                                        RuntimeLog.image("微信截图", "原生采集", facts.toString(), false,
                                                            encoded, encoded.size)
                                                    } else report("ENCODE_FAILED")
                                                } catch (failure: Exception) {
                                                    facts.put("evidenceErrorType", failure.javaClass.name)
                                                    report("EVIDENCE_FAILED")
                                                }
                                                if (active() && activeBounds(windowId) == bounds) {
                                                    val result = parseText(crop, region, listBounds, sessionId, eventId,
                                                        listFacts, active)
                                                    if (result != null && active()) recordText(sessionId, result)
                                                }
                                            }
                                        } finally { if (crop !== software) crop.recycle() }
                                    }
                                } finally { software.recycle() }
                            }
                        })
                } catch (failure: Exception) {
                    facts.put("errorType", failure.javaClass.name)
                    report("FAILED")
                } finally { busy.set(false) }
            }
        } catch (failure: RuntimeException) {
            busy.set(false)
            report("SUBMISSION_FAILED")
        }
    }

    fun close() { worker.shutdownNow() }
}
