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
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

internal object FaultEvidence {
    fun capture(
        service: AccessibilityService?,
        storage: LogStorage,
        directory: String,
        nodesOnly: Boolean = false
    ): Boolean {
        fun failure(name: String, reason: String) {
            try {
                val file = storage.evidenceFile(directory, name)
                    ?: error("Fault evidence directory unavailable")
                file.writeText(reason)
            } catch (e: Exception) {
                Log.e("RuntimeLog", "Cannot save $name: $reason", e)
            }
        }
        if (service == null) {
            failure("nodes-error.txt", "Accessibility service unavailable")
            if (!nodesOnly) failure("screenshot-error.txt", "Accessibility service unavailable")
            return false
        }
        // The native tree is captured and written before requesting any screenshot.
        val nodes = ArrayList<Map<String, Any?>>()
        var nodesSaved = false
        try {
            val root = service.rootInActiveWindow ?: error("Active window root unavailable")
            readNodes(root, nodes)
        } catch (e: Exception) {
            failure("nodes-error.txt", e.toString())
        }
        if (nodes.isNotEmpty()) {
            try {
                val file = storage.evidenceFile(directory, "nodes.txt")
                    ?: error("Fault evidence directory unavailable")
                file.bufferedWriter(Charsets.UTF_8).use { writer ->
                    for (node in nodes) {
                        val json = JSONObject()
                        for ((key, value) in node) json.put(key, value)
                        writer.write(json.toString())
                        writer.newLine()
                    }
                }
                nodesSaved = true
            } catch (e: Exception) {
                failure("nodes-error.txt", e.toString())
            }
        }
        if (nodesOnly) return nodesSaved
        if (Build.VERSION.SDK_INT < 30) {
            failure("screenshot-error.txt", "Screenshot requires Android 11")
            return nodesSaved
        }

        val future = CompletableFuture<AccessibilityService.ScreenshotResult>()
        try {
            service.takeScreenshot(Display.DEFAULT_DISPLAY, Executor { it.run() },
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                        if (!future.complete(result)) result.hardwareBuffer.close()
                    }

                    override fun onFailure(errorCode: Int) {
                        future.completeExceptionally(IllegalStateException("Android screenshot error: $errorCode"))
                    }
                })
        } catch (e: Exception) {
            if (!future.cancel(false)) runCatching { future.getNow(null)?.hardwareBuffer?.close() }
            failure("screenshot-error.txt", e.toString())
            return nodesSaved
        }
        val shot = try {
            // Native screenshot receipt bound, matching the existing 2-second capture budget.
            future.get(2_000L, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            if (!future.cancel(false)) runCatching { future.getNow(null)?.hardwareBuffer?.close() }
            failure("screenshot-error.txt", e.toString())
            if (e is InterruptedException) Thread.currentThread().interrupt()
            return nodesSaved
        }
        val buffer = shot.hardwareBuffer
        try {
            val bitmap = Bitmap.wrapHardwareBuffer(buffer, shot.colorSpace)
                ?: error("Cannot wrap screenshot buffer")
            try {
                val image = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                    ?: error("Cannot copy screenshot")
                try {
                    val file = storage.evidenceFile(directory, "screenshot.png")
                        ?: error("Fault evidence directory unavailable")
                    file.outputStream().use {
                        check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
                    }
                } finally {
                    image.recycle()
                }
            } finally {
                bitmap.recycle()
            }
        } catch (e: Exception) {
            storage.evidenceFile(directory, "screenshot.png")?.delete()
            failure("screenshot-error.txt", e.toString())
        } finally {
            buffer.close()
        }
        return nodesSaved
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
