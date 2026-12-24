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
        if (android.os.Build.VERSION.SDK_INT < 30 || !current()) return null
        val window = windowBounds(service, page) ?: return null
        fun valid() = current() && !Thread.currentThread().isInterrupted && windowBounds(service, page) == window
        return captureNative<List<WechatMessageParser.Message>?>(service, page.windowId, window, ::valid, { 2000L },
            { _, _ -> null }, { null }, { _ -> null }) { bitmap, source, _ ->
            if (bitmap.width != source.width() || bitmap.height != source.height() ||
                !source.contains(page.bounds) || !valid()) return@captureNative null
            val pixels = bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return@captureNative null
            try {
                val crop = Bitmap.createBitmap(pixels, page.bounds.left - source.left,
                    page.bounds.top - source.top, page.bounds.width(), page.bounds.height())
                try {
                    val lines = ocr.recognize(crop)
                    if (valid()) WechatMessageParser.parse(crop, lines).takeIf { valid() }?.also { messages ->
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
                    } else null
                } finally { if (crop !== pixels) crop.recycle() }
            } finally { pixels.recycle() }
        }.also { if (it == null && current()) RuntimeLog.fault("微信消息事务", "截图及OCR", "未取得有效结果") }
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
