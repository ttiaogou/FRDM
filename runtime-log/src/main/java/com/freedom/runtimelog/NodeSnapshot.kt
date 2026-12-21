package com.freedom.runtimelog

import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject

internal class NodeSnapshot(
    val timestamp: Long,
    val finished: Long,
    private val data: JSONObject
) {
    fun json(): JSONObject = data

    companion object {
        @Suppress("DEPRECATION")
        fun capture(root: AccessibilityNodeInfo, event: AccessibilityEvent, received: Long): NodeSnapshot {
            val timestamp = System.currentTimeMillis()
            val started = SystemClock.elapsedRealtime()
            val nodes = JSONArray()
            val pending = java.util.ArrayDeque<Pair<AccessibilityNodeInfo, String>>()
            pending.add(AccessibilityNodeInfo.obtain(root) to "0")
            var missing = 0
            try {
                while (pending.isNotEmpty()) {
                    val (node, path) = pending.removeLast()
                    try {
                        val bounds = Rect()
                        node.getBoundsInScreen(bounds)
                        nodes.put(JSONObject()
                            .put("path", path)
                            .put("packageName", node.packageName?.toString() ?: JSONObject.NULL)
                            .put("className", node.className?.toString() ?: JSONObject.NULL)
                            .put("viewIdResourceName", node.viewIdResourceName ?: JSONObject.NULL)
                            .put("text", if (node.isPassword) JSONObject.NULL else node.text?.toString() ?: JSONObject.NULL)
                            .put("contentDescription", if (node.isPassword) JSONObject.NULL else node.contentDescription?.toString() ?: JSONObject.NULL)
                            .put("password", node.isPassword)
                            .put("boundsInScreen", JSONArray(listOf(bounds.left, bounds.top, bounds.right, bounds.bottom)))
                            .put("clickable", node.isClickable)
                            .put("longClickable", node.isLongClickable)
                            .put("scrollable", node.isScrollable)
                            .put("enabled", node.isEnabled)
                            .put("visibleToUser", node.isVisibleToUser)
                            .put("editable", node.isEditable)
                            .put("focused", node.isFocused)
                            .put("focusable", node.isFocusable)
                            .put("selected", node.isSelected)
                            .put("checkable", node.isCheckable)
                            .put("checked", node.isChecked)
                            .put("actions", JSONArray(node.actionList.map { it.id }))
                            .put("childCount", node.childCount))
                        for (i in node.childCount - 1 downTo 0) {
                            val child = node.getChild(i)
                            if (child == null) missing++ else pending.add(child to "$path/$i")
                        }
                    } finally {
                        node.recycle()
                    }
                }
            } finally {
                while (pending.isNotEmpty()) pending.removeLast().first.recycle()
            }
            val finished = SystemClock.elapsedRealtime()
            return NodeSnapshot(timestamp, finished, JSONObject()
                .put("timestamp", timestamp)
                .put("eventTime", event.eventTime)
                .put("eventType", event.eventType)
                .put("eventWindowId", event.windowId)
                .put("rootWindowId", root.windowId)
                .put("packageName", root.packageName?.toString())
                .put("eventDelayMs", android.os.SystemClock.uptimeMillis() - event.eventTime)
                .put("callbackToCaptureMs", started - received)
                .put("captureMs", finished - started)
                .put("nodeCount", nodes.length())
                .put("missingChildren", missing)
                .put("nodes", nodes))
        }
    }
}
