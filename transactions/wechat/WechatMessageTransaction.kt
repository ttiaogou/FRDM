package com.freedom.transactions.wechat

import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent

/** Positive admission from a native message-list event, without retaining nodes. */
class WechatMessageTransaction {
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
