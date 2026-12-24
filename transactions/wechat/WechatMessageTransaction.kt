package com.freedom.transactions.wechat

import android.graphics.Rect
import android.graphics.Bitmap
import android.accessibilityservice.AccessibilityService
import com.freedom.ocr.OcrRecognition
import com.freedom.transactions.screenshot.captureNative
import com.freedom.runtimelog.RuntimeLog
import android.view.accessibility.AccessibilityEvent

/** Positive admission from a native message-list event, without retaining nodes. */
class WechatMessageTransaction {
    data class Page(val windowId: Int, val bounds: Rect)

    @Suppress("DEPRECATION")
    private fun windowBounds(service: AccessibilityService, page: Page): Rect? {
        val root = service.rootInActiveWindow ?: return null
        try {
            if (root.packageName?.toString() != "com.tencent.mm" || root.windowId != page.windowId) return null
            val window = root.window ?: return null
            try {
                val bounds = Rect()
                window.getBoundsInScreen(bounds)
                return bounds.takeIf { it.contains(page.bounds) }
            } finally { window.recycle() }
        } finally { root.recycle() }
    }

    fun read(service: AccessibilityService, ocr: OcrRecognition, page: Page, current: () -> Boolean): List<WechatMessageParser.Message>? {
        fun fail(reason: String): Nothing? {
            RuntimeLog.fault("微信消息事务", "截图及OCR", reason)
            return null
        }
        if (android.os.Build.VERSION.SDK_INT < 30) return fail("SCREENSHOT_API_UNAVAILABLE")
        if (!current()) return fail("WINDOW_OR_RUN_INACTIVE")
        val window = windowBounds(service, page) ?: return fail("NATIVE_WINDOW_BOUNDS_UNAVAILABLE")
        fun valid() = current() && !Thread.currentThread().isInterrupted && windowBounds(service, page) == window
        return captureNative<List<WechatMessageParser.Message>?>(service, page.windowId, window, ::valid, { 2000L },
            { _, _ -> null }, { null }, { _ -> null }, failureReason = { fail(it) }) { bitmap, source, _ ->
            if (bitmap.width != source.width() || bitmap.height != source.height()) return@captureNative fail("SOURCE_BITMAP_SIZE_MISMATCH")
            if (!source.contains(page.bounds)) return@captureNative fail("LIST_OUTSIDE_SOURCE")
            if (!valid()) return@captureNative fail("WINDOW_CHANGED_BEFORE_CROP")
            val pixels = bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return@captureNative fail("BITMAP_COPY_FAILED")
            try {
                val crop = Bitmap.createBitmap(pixels, page.bounds.left - source.left,
                    page.bounds.top - source.top, page.bounds.width(), page.bounds.height())
                try {
                    val lines = try { ocr.recognize(crop) } catch (failure: Exception) {
                        if (failure is InterruptedException) Thread.currentThread().interrupt()
                        return@captureNative fail("OCR: ${failure.javaClass.simpleName}: ${failure.message}")
                    }
                    if (valid()) WechatMessageParser.parse(crop, lines).takeIf { valid() || run { fail("WINDOW_CHANGED_AFTER_PARSE"); false } }?.also { messages ->
                        // Temporary device-test evidence; remove before final delivery.
                        val facts = org.json.JSONArray()
                        messages.forEachIndexed { index, message ->
                            facts.put(org.json.JSONObject()
                                .put("index", index)
                                .put("direction", message.direction.name)
                                .put("text", message.text)
                                .put("bounds", org.json.JSONArray(listOf(message.box.left,
                                    message.box.top, message.box.right, message.box.bottom))))
                        }
                        RuntimeLog.normal("微信消息事务", "临时解析取证", org.json.JSONObject()
                            .put("windowId", page.windowId)
                            .put("listBounds", page.bounds.toShortString())
                            .put("messages", facts).toString())
                    } else fail("WINDOW_CHANGED_AFTER_OCR")
                } finally { if (crop !== pixels) crop.recycle() }
            } finally { pixels.recycle() }
        }
    }

    fun recognize(event: AccessibilityEvent, activePackage: String?, activeWindowId: Int): Rect? {
        if (activePackage != "com.tencent.mm" ||
            event.packageName?.toString() != activePackage ||
            event.windowId != activeWindowId) return null
        val source = event.source ?: return null
        try {
            if (source.packageName?.toString() != activePackage ||
                source.windowId != activeWindowId ||
                source.className?.toString() != "androidx.recyclerview.widget.RecyclerView" ||
                source.viewIdResourceName != "com.tencent.mm:id/bp0") return null
            val bounds = Rect()
            source.getBoundsInScreen(bounds)
            return bounds.takeUnless { it.isEmpty }
        } finally {
            @Suppress("DEPRECATION")
            source.recycle()
        }
    }
}
