package com.freedom.runtimelog

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.util.Log
import android.net.Uri
import java.io.File
import java.util.concurrent.Executors
import java.util.UUID

object RuntimeLog {
    private const val TAG = "RuntimeLog"
    private val writer = Executors.newSingleThreadExecutor()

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
        // One writer owns the entire fault record and evidence, including export ordering.
        val saved = writer.submit {
            try {
                target.prepareEvidence(requireNotNull(record.evidence))
            } catch (failure: Exception) {
                Log.e(TAG, "Fault evidence directory unavailable", failure)
            }
            target.append(record)
            try {
                FaultEvidence.capture(service, target, requireNotNull(record.evidence))
            } finally {
                target.trim()
            }
        }
        if (!waitForSave) return@isolate
        try {
            saved.get()
        } catch (interrupted: InterruptedException) {
            // Stop must remain interruptible; the accepted writer work is not discarded.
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
