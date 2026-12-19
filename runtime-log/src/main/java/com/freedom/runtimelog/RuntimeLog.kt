package com.freedom.runtimelog

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.util.Log
import android.net.Uri
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.UUID

object RuntimeLog {
    private const val TAG = "RuntimeLog"
    private const val FAULT_SAVE_LIMIT_MS = 8_000L
    private val writer = Executors.newSingleThreadExecutor()
    // Capture must not queue behind historical disk writes or export.
    private val capture = Executors.newSingleThreadExecutor()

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

    fun fault(source: String, action: String, result: String, service: AccessibilityService? = null) =
        submitFault(source, action, result, service, waitForSave = true)

    /** A real non-terminal diagnostic or late fact must not delay the next physical action. */
    fun faultAsync(source: String, action: String, result: String, service: AccessibilityService? = null) =
        submitFault(source, action, result, service, waitForSave = false)

    private fun submitFault(source: String, action: String, result: String,
                            service: AccessibilityService?, waitForSave: Boolean) = isolate {
        val target = storage
        if (target == null) {
            Log.e(TAG, "Runtime log not initialized")
            return@isolate
        }
        val record = LogRecord(System.currentTimeMillis(), source, action, result, true,
            "faults/" + UUID.randomUUID())
        val deadline = android.os.SystemClock.elapsedRealtime() + FAULT_SAVE_LIMIT_MS
        fun remaining() = (deadline - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        val evidence = capture.submit<FaultEvidence.Snapshot> {
            FaultEvidence.capture(service, deadline)
        }
        val saved = try {
            writer.submit {
                // This writer still owns every disk mutation, including export and clearing.
                val snapshot = try {
                    evidence.get(remaining(), TimeUnit.MILLISECONDS)
                } catch (failure: Exception) {
                    evidence.cancel(true)
                    if (failure is InterruptedException) Thread.currentThread().interrupt()
                    FaultEvidence.Snapshot.unavailable("Fault capture unavailable: $failure")
                }
                try {
                    target.prepareEvidence(requireNotNull(record.evidence))
                } catch (failure: Exception) {
                    Log.e(TAG, "Fault evidence directory unavailable", failure)
                }
                target.append(record)
                try {
                    FaultEvidence.save(snapshot, target, requireNotNull(record.evidence))
                } finally {
                    target.trim()
                }
            }
        } catch (failure: Exception) {
            evidence.cancel(true)
            throw failure
        }
        if (!waitForSave) return@isolate
        try {
            saved.get(remaining(), TimeUnit.MILLISECONDS)
        } catch (failure: TimeoutException) {
            // Do not cancel accepted disk writes. Never acquire a new scene after delivery.
            if (!evidence.isDone) evidence.cancel(true)
            Log.e(TAG, "Fault save deadline reached; original result remains unchanged", failure)
        } catch (interrupted: InterruptedException) {
            if (!evidence.isDone) evidence.cancel(true)
            Thread.currentThread().interrupt()
            Log.e(TAG, "Fault save wait interrupted", interrupted)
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
