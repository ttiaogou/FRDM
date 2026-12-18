package com.freedom.runtimelog

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONObject
import java.util.ArrayDeque
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger

internal object FaultEvidence {
    fun capture(
        service: AccessibilityService?,
        storage: LogStorage,
        directory: String,
        enqueue: (() -> Unit) -> Unit,
        completed: () -> Unit
    ) {
        val remaining = AtomicInteger(2)
        fun done() { if (remaining.decrementAndGet() == 0) completed() }
        fun failure(name: String, reason: String) {
            enqueue {
                try {
                    storage.evidenceFile(directory, name)?.writeText(reason)
                } finally {
                    storage.trim()
                }
            }
        }
        if (service == null) {
            failure("screenshot-error.txt", "Accessibility service unavailable")
            failure("nodes-error.txt", "Accessibility service unavailable")
            done()
            done()
            return
        }
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                service.takeScreenshot(Display.DEFAULT_DISPLAY, Executor { it.run() },
                    object : AccessibilityService.TakeScreenshotCallback {
                        override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                            val buffer = result.hardwareBuffer
                            var copy: Bitmap? = null
                            try {
                                val bitmap = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                                    ?: error("Cannot wrap screenshot buffer")
                                try {
                                    copy = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                                        ?: error("Cannot copy screenshot")
                                } finally {
                                    bitmap.recycle()
                                }
                                val image = requireNotNull(copy)
                                enqueue {
                                    try {
                                        val file = storage.evidenceFile(directory, "screenshot.png")
                                        if (file != null) file.outputStream().use {
                                            check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
                                        }
                                    } catch (e: Exception) {
                                        storage.evidenceFile(directory, "screenshot.png")?.delete()
                                        storage.evidenceFile(directory, "screenshot-error.txt")?.writeText(e.toString())
                                    } finally {
                                        image.recycle()
                                        storage.trim()
                                    }
                                }
                                copy = null
                            } catch (e: Exception) {
                                failure("screenshot-error.txt", e.toString())
                            } finally {
                                try {
                                    copy?.recycle()
                                } finally {
                                    try { buffer.close() } finally { done() }
                                }
                            }
                        }

                        override fun onFailure(errorCode: Int) {
                            try { failure("screenshot-error.txt", "Android screenshot error: $errorCode") } finally { done() }
                        }
                    })
            } catch (e: Exception) {
                try { failure("screenshot-error.txt", e.toString()) } finally { done() }
            }
        } else {
            try { failure("screenshot-error.txt", "Screenshot requires Android 11") } finally { done() }
        }
        try {
        val nodes = ArrayList<Map<String, Any?>>()
        try {
            val root = service.rootInActiveWindow ?: error("Active window root unavailable")
            readNodes(root, nodes)
        } catch (e: Exception) {
            failure("nodes-error.txt", e.toString())
        }
        if (nodes.isNotEmpty()) {
            enqueue {
                try {
                    storage.evidenceFile(directory, "nodes.txt")?.bufferedWriter(Charsets.UTF_8)?.use { writer ->
                        for (node in nodes) {
                            val json = JSONObject()
                            for ((key, value) in node) json.put(key, value)
                            writer.write(json.toString())
                            writer.newLine()
                        }
                    }
                } finally {
                    storage.trim()
                }
            }
        }
        } finally { done() }
    }

    @Suppress("DEPRECATION")
    private fun release(node: AccessibilityNodeInfo) {
        try {
            node.recycle()
        } catch (failure: Exception) {
            Log.e("RuntimeLog", "Fault evidence node release failed", failure)
        }
    }

    @Suppress("DEPRECATION")
    private fun readNodes(root: AccessibilityNodeInfo, output: MutableList<Map<String, Any?>>) {
        val pending = ArrayDeque<Pair<AccessibilityNodeInfo, String>>()
        pending.addLast(root to "0")
        try {
            while (pending.isNotEmpty()) {
                val (node, path) = pending.removeLast()
                try {
                    val bounds = Rect().also { node.getBoundsInScreen(it) }
                    output.add(linkedMapOf(
                        "path" to path,
                        "packageName" to node.packageName?.toString(),
                        "className" to node.className?.toString(),
                        "viewIdResourceName" to node.viewIdResourceName,
                        "text" to node.text?.toString(),
                        "contentDescription" to node.contentDescription?.toString(),
                        "boundsInScreen" to bounds.toShortString(),
                        "clickable" to node.isClickable,
                        "scrollable" to node.isScrollable,
                        "enabled" to node.isEnabled,
                        "visibleToUser" to node.isVisibleToUser,
                        "childCount" to node.childCount
                    ))
                    for (index in node.childCount - 1 downTo 0) {
                        try {
                            node.getChild(index)?.let { pending.addLast(it to "$path/$index") }
                        } catch (e: Exception) {
                            output.add(mapOf("path" to "$path/$index", "error" to e.toString()))
                        }
                    }
                } catch (e: Exception) {
                    output.add(mapOf("path" to path, "error" to e.toString()))
                } finally {
                    release(node)
                }
            }
        } finally {
            while (pending.isNotEmpty()) release(pending.removeLast().first)
        }
    }
}
