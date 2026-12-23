package com.freedom.runtimelog

import android.graphics.Rect
import android.os.SystemClock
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
        fun capture(root: AccessibilityNodeInfo, eventTime: Long, eventType: Int, eventWindowId: Int, received: Long, eventId: String? = null): NodeSnapshot {
            val timestamp = System.currentTimeMillis()
            val started = SystemClock.elapsedRealtime()
            val nodes = JSONArray()
            val pending = java.util.ArrayDeque<Pair<AccessibilityNodeInfo, String>>()
            pending.add(AccessibilityNodeInfo.obtain(root) to "0")
            val bounds = Rect()
            var missing = 0
            try {
                while (pending.isNotEmpty()) {
                    val (node, path) = pending.removeLast()
                    try {
                        node.getBoundsInScreen(bounds)
                        val password = node.isPassword
                        val childCount = node.childCount
                        val actions = JSONArray()
                        for (action in node.actionList) actions.put(action.id)
                        nodes.put(JSONObject()
                            .put("path", path)
                            .put("packageName", node.packageName?.toString() ?: JSONObject.NULL)
                            .put("className", node.className?.toString() ?: JSONObject.NULL)
                            .put("viewIdResourceName", node.viewIdResourceName ?: JSONObject.NULL)
                            .put("text", if (password) JSONObject.NULL else node.text?.toString() ?: JSONObject.NULL)
                            .put("contentDescription", if (password) JSONObject.NULL else node.contentDescription?.toString() ?: JSONObject.NULL)
                            .put("password", password)
                            .put("boundsInScreen", JSONArray().put(bounds.left).put(bounds.top).put(bounds.right).put(bounds.bottom))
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
                            .put("actions", actions)
                            .put("childCount", childCount))
                        for (i in childCount - 1 downTo 0) {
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
                .put("eventTime", eventTime)
                .put("eventType", eventType)
                .put("eventWindowId", eventWindowId)
                .put("rootWindowId", root.windowId)
                .put("packageName", root.packageName?.toString())
                .put("eventDelayMs", android.os.SystemClock.uptimeMillis() - eventTime)
                .put("callbackToCaptureMs", started - received)
                .put("captureMs", finished - started)
                .put("nodeCount", nodes.length())
                .put("missingChildren", missing)
                .put("nodes", nodes)
                .apply { if (eventId != null) put("eventId", eventId) })
        }
    }
}
