package com.freedom.transactions.page

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.gesture.api.GestureApi
import com.freedom.gesture.api.GestureStatus
import com.freedom.gesture.api.edgeBack
import com.freedom.gesture.api.tap

@Suppress("DEPRECATION")
fun GestureApi.unexpectedRecovery(
    service: AccessibilityService,
    page: AccessibilityNodeInfo,
    description: String
): GestureStatus {
    val status = edgeBack(service, page, description)
    if (Thread.currentThread().isInterrupted) return status
    val root = service.rootInActiveWindow ?: return status
    try {
        PageTree.read(root)?.use { tree ->
            val target = tree.walk(Entry(root, emptyList())).firstOrNull {
                it.node.isClickable && tree.usable(it) &&
                    (it.node.text?.contains("退出") == true ||
                        it.node.viewIdResourceName?.contains("close") == true ||
                        it.node.text?.toString() == "取消")
            }
            if (target != null)
                tap(service, root, target.node.bounds, description = "$description-close")
        }
    } catch (_: NodeUnavailable) {
        // The current native tree is unavailable; do not retry.
    } finally {
        root.recycle()
    }
    return status
}
