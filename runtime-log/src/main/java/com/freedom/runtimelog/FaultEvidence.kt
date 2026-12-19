package com.freedom.runtimelog

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.ArrayDeque
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

internal object FaultEvidence {
    internal data class Snapshot(
        val nodes: List<Map<String, Any?>>,
        val nodeError: String?,
        val screenshot: ByteArray?,
        val screenshotError: String?
    ) {
        companion object {
            fun unavailable(reason: String) = Snapshot(emptyList(), reason, null, reason)
        }
    }

    private fun remaining(deadline: Long) = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L)

    private fun requireCaptureTime(deadline: Long) {
        if (Thread.currentThread().isInterrupted || remaining(deadline) == 0L)
            throw java.util.concurrent.TimeoutException("Fault capture deadline reached")
    }

    /** Acquire the actual scene independently of disk writes. Native nodes never escape here. */
    fun capture(service: AccessibilityService?, deadline: Long): Snapshot {
        if (service == null) return Snapshot.unavailable("Accessibility service unavailable")
        val nodes = ArrayList<Map<String, Any?>>()
        val nodeError = try {
            requireCaptureTime(deadline)
            val root = service.rootInActiveWindow ?: error("Active window root unavailable")
            readNodes(root, nodes, deadline)
            null
        } catch (e: Exception) {
            e.toString()
        }
        val screenshot = try {
            requireCaptureTime(deadline)
            captureScreenshot(service, deadline)
        } catch (e: Exception) {
            if (e is InterruptedException) Thread.currentThread().interrupt()
            return Snapshot(nodes, nodeError, null, e.toString())
        }
        return Snapshot(nodes, nodeError, screenshot, null)
    }

    private fun captureScreenshot(service: AccessibilityService, deadline: Long): ByteArray {
        check(Build.VERSION.SDK_INT >= 30) { "Screenshot requires Android 11" }
        val future = CompletableFuture<AccessibilityService.ScreenshotResult>()
        val shot = try {
            requireCaptureTime(deadline)
            service.takeScreenshot(Display.DEFAULT_DISPLAY, Executor { it.run() },
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                        if (!future.complete(result)) result.hardwareBuffer.close()
                    }

                    override fun onFailure(errorCode: Int) {
                        future.completeExceptionally(IllegalStateException("Android screenshot error: $errorCode"))
                    }
                })
            future.get(minOf(2_000L, remaining(deadline)), TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            if (!future.cancel(false)) runCatching { future.getNow(null)?.hardwareBuffer?.close() }
            throw e
        }
        val buffer = shot.hardwareBuffer
        try {
            requireCaptureTime(deadline)
            val bitmap = Bitmap.wrapHardwareBuffer(buffer, shot.colorSpace)
                ?: error("Cannot wrap screenshot buffer")
            try {
                val image = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                    ?: error("Cannot copy screenshot")
                try {
                    return ByteArrayOutputStream().use {
                        check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
                        it.toByteArray()
                    }
                } finally {
                    image.recycle()
                }
            } finally {
                bitmap.recycle()
            }
        } finally {
            buffer.close()
        }
    }

    /** Only the serial writer persists evidence; nodes always precede screenshot files. */
    fun save(snapshot: Snapshot, storage: LogStorage, directory: String) {
        fun failure(name: String, reason: String) {
            try {
                val file = storage.evidenceFile(directory, name)
                    ?: error("Fault evidence directory unavailable")
                file.writeText(reason)
            } catch (e: Exception) {
                Log.e("RuntimeLog", "Cannot save $name: $reason", e)
            }
        }
        snapshot.nodeError?.let { failure("nodes-error.txt", it) }
        if (snapshot.nodes.isNotEmpty()) {
            try {
                val file = storage.evidenceFile(directory, "nodes.txt")
                    ?: error("Fault evidence directory unavailable")
                file.bufferedWriter(Charsets.UTF_8).use { writer ->
                    for (node in snapshot.nodes) {
                        val json = JSONObject()
                        for ((key, value) in node) json.put(key, value)
                        writer.write(json.toString())
                        writer.newLine()
                    }
                }
            } catch (e: Exception) {
                failure("nodes-error.txt", e.toString())
            }
        }
        snapshot.screenshotError?.let { failure("screenshot-error.txt", it) }
        snapshot.screenshot?.let { bytes ->
            try {
                val file = storage.evidenceFile(directory, "screenshot.png")
                    ?: error("Fault evidence directory unavailable")
                file.writeBytes(bytes)
            } catch (e: Exception) {
                storage.evidenceFile(directory, "screenshot.png")?.delete()
                failure("screenshot-error.txt", e.toString())
            }
        }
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
    private fun readNodes(root: AccessibilityNodeInfo, output: MutableList<Map<String, Any?>>, deadline: Long) {
        val pending = ArrayDeque<Pair<AccessibilityNodeInfo, String>>()
        pending.addLast(root to "0")
        try {
            while (pending.isNotEmpty()) {
                requireCaptureTime(deadline)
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
                        requireCaptureTime(deadline)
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
