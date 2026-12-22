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

    fun snapshot(service: android.accessibilityservice.AccessibilityService, targetPackage: String, event: android.view.accessibility.AccessibilityEvent, received: Long) = isolate {
        if (storage == null) return@isolate
        val eventTime = event.eventTime
        val eventType = event.eventType
        val eventWindowId = event.windowId
        if (eventType == android.view.accessibility.AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            isolate { recordScroll(event, received) }
        }
        synchronized(snapshotLock) {
            // Keep only the latest event while a capture is queued or running.
            pendingSnapshot = capture@{
                val root = service.rootInActiveWindow ?: return@capture null
                try {
                    if (root.packageName?.toString() != targetPackage) return@capture null
                    NodeSnapshot.capture(root, eventTime, eventType, eventWindowId, received)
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
