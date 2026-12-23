package com.freedom.runtimelog

import android.content.Context
import android.util.Log
import android.net.Uri
import java.io.File
import java.util.concurrent.Executors

object RuntimeLog {
    private const val TAG = "RuntimeLog"
    private val writer = Executors.newSingleThreadExecutor()
    private val collector = Executors.newSingleThreadExecutor()
    private val snapshotLock = Any()
    private var pendingSnapshot: (() -> NodeSnapshot?)? = null
    private var snapshotScheduled = false

    private const val MAX_PENDING_IMAGE_BYTES = 32_000_000L
    private var pendingImageBytes = 0L

    @Synchronized
    private fun reserveImage(bytes: Long): Boolean {
        if (bytes > MAX_PENDING_IMAGE_BYTES - pendingImageBytes) return false
        pendingImageBytes += bytes
        return true
    }

    @Synchronized
    private fun releaseImage(bytes: Long) {
        pendingImageBytes -= bytes
    }

    @Volatile
    private var storage: LogStorage? = null

    @Synchronized
    fun initialize(context: Context) {
        if (storage == null) {
            storage = LogStorage(File(context.applicationContext.filesDir, "runtime-log"))
        }
    }

    fun export(context: Context, destination: Uri, completed: (ExportResult) -> Unit) {
        val target = storage
        if (target == null) {
            completed(ExportResult(false, false, "Runtime log not initialized"))
            return
        }
        val resolver = context.applicationContext.contentResolver
        enqueue {
            completed(LogExport.save(target, resolver, destination))
        }
    }

    fun normal(source: String, action: String, result: String) =
        isolate { record(source, action, result, false) }

    fun fault(source: String, action: String, result: String) =
        isolate { record(source, action, result, true) }

    /**
     * Persist one already-detached native callback fact per invocation.
     * The caller owns authorization and must extract event attributes before returning
     * from onAccessibilityEvent; this layer never retains an AccessibilityEvent.
     * Native-event logging is not coupled to the coalesced node-snapshot collector.
     */
    fun nativeEvent(result: String) = isolate {
        record("原生事件", "callback", result, false)
    }

    /** The producer must not modify the encoded bytes after submission. */
    fun image(source: String, action: String, result: String, fault: Boolean,
              bytes: ByteArray, length: Int) = isolate {
        image(source, action, fault, bytes, length) { result }
    }

    /** Serialize result facts on the existing writer, not on the recognition caller. */
    fun image(source: String, action: String, fault: Boolean,
              bytes: ByteArray, length: Int, result: () -> String) = isolate {
        val target = storage ?: return@isolate
        val timestamp = System.currentTimeMillis()
        val size = bytes.size.toLong()
        if (!reserveImage(size)) {
            enqueue { target.append(LogRecord(timestamp, source, action, result(), fault,
                attachmentError = "pending image capacity exceeded")) }
            return@isolate
        }
        try {
            enqueue {
                try {
                    target.appendImage(LogRecord(timestamp, source, action, result(), fault), bytes, length)
                } finally { releaseImage(size) }
            }
        } catch (failure: Exception) {
            releaseImage(size)
            throw failure
        }
    }

    /** True transfers the independent software bitmap to the serial writer. */
    fun ownedImage(source: String, action: String, result: String,
                   bitmap: android.graphics.Bitmap): Boolean {
        val target = storage ?: return false
        val record = LogRecord(System.currentTimeMillis(), source, action, result, true)
        val size = bitmap.allocationByteCount.toLong()
        if (!reserveImage(size)) {
            isolate { enqueue { target.append(record.copy(attachmentError = "pending image capacity exceeded")) } }
            return false
        }
        return try {
            enqueue {
                try {
                    target.appendImage(record) { output ->
                        check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, output))
                    }
                } finally {
                    try { bitmap.recycle() } finally { releaseImage(size) }
                }
            }
            true
        } catch (failure: Exception) {
            releaseImage(size)
            Log.e(TAG, "Runtime log image submission failed", failure)
            isolate { enqueue { target.append(record.copy(attachmentError = failure.javaClass.simpleName)) } }
            false
        }
    }

    fun snapshot(service: android.accessibilityservice.AccessibilityService, targetPackage: String, event: android.view.accessibility.AccessibilityEvent, received: Long, eventId: String? = null) = isolate {
        if (storage == null) return@isolate
        val eventTime = event.eventTime
        val eventType = event.eventType
        val eventWindowId = event.windowId
        // A correlated research event already owns the scroll and source facts.
        if (eventId == null && eventType == android.view.accessibility.AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            isolate { recordScroll(event, received) }
        }
        synchronized(snapshotLock) {
            // Keep only the latest event while a capture is queued or running.
            pendingSnapshot = capture@{
                val root = service.rootInActiveWindow ?: return@capture null
                try {
                    if (root.packageName?.toString() != targetPackage) return@capture null
                    NodeSnapshot.capture(root, eventTime, eventType, eventWindowId, received, eventId)
                } finally {
                    @Suppress("DEPRECATION")
                    root.recycle()
                }
            }
            if (!snapshotScheduled) scheduleSnapshot()
        }
    }

    @Suppress("DEPRECATION")
    private fun recordScroll(event: android.view.accessibility.AccessibilityEvent, received: Long) {
        val data = org.json.JSONObject()
            .put("eventTime", event.eventTime)
            .put("receivedElapsedRealtime", received)
            .put("eventWindowId", event.windowId)
            .put("packageName", event.packageName?.toString() ?: org.json.JSONObject.NULL)
            .put("className", event.className?.toString() ?: org.json.JSONObject.NULL)
            .put("scrollX", event.scrollX)
            .put("scrollY", event.scrollY)
            .put("maxScrollX", event.maxScrollX)
            .put("maxScrollY", event.maxScrollY)
            .put("fromIndex", event.fromIndex)
            .put("toIndex", event.toIndex)
            .put("itemCount", event.itemCount)
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            data.put("scrollDeltaX", event.scrollDeltaX)
            data.put("scrollDeltaY", event.scrollDeltaY)
        }
        val source = event.source
        try {
            if (source != null) {
                val bounds = android.graphics.Rect()
                source.getBoundsInScreen(bounds)
                data.put("source", org.json.JSONObject()
                    .put("viewIdResourceName", source.viewIdResourceName ?: org.json.JSONObject.NULL)
                    .put("className", source.className?.toString() ?: org.json.JSONObject.NULL)
                    .put("windowId", source.windowId)
                    .put("scrollable", source.isScrollable)
                    .put("boundsInScreen", org.json.JSONArray().put(bounds.left).put(bounds.top).put(bounds.right).put(bounds.bottom)))
            } else data.put("source", org.json.JSONObject.NULL)
        } finally {
            source?.recycle()
        }
        record("原生滚动", "TYPE_VIEW_SCROLLED", data.toString(), false)
    }

    // Called with snapshotLock held. Keep one capture in flight through persistence.
    private fun scheduleSnapshot() {
        snapshotScheduled = true
        try {
            collector.execute {
                var handedOff = false
                try {
                    val capture = synchronized(snapshotLock) {
                        pendingSnapshot.also { pendingSnapshot = null }
                    }
                    val snapshot = capture?.invoke()
                    val target = storage
                    if (snapshot != null && target != null) {
                        enqueue {
                            try {
                                target.appendSnapshot(snapshot)
                            } finally {
                                finishSnapshot()
                            }
                        }
                        handedOff = true
                    }
                } catch (failure: Exception) {
                    Log.e(TAG, "Node snapshot capture failed", failure)
                } finally {
                    if (!handedOff) finishSnapshot()
                }
            }
        } catch (failure: Exception) {
            snapshotScheduled = false
            throw failure
        }
    }

    private fun finishSnapshot() {
        synchronized(snapshotLock) {
            snapshotScheduled = false
            if (pendingSnapshot != null) isolate { scheduleSnapshot() }
        }
    }

    private fun record(source: String, action: String, result: String, fault: Boolean) {
        val target = storage
        if (target == null) {
            Log.e(TAG, "Runtime log not initialized")
            return
        }
        val record = LogRecord(System.currentTimeMillis(), source, action, result, fault)
        enqueue { target.append(record) }
    }

    private inline fun isolate(work: () -> Unit) {
        try {
            work()
        } catch (failure: Exception) {
            Log.e(TAG, "Runtime log submission failed", failure)
        }
    }

    private fun enqueue(work: () -> Unit) {
        writer.execute {
            try {
                work()
            } catch (failure: Exception) {
                Log.e(TAG, "Runtime log write failed", failure)
            }
        }
    }
}
