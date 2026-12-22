package com.freedom.runtimelog

import android.content.Context
import android.util.Log
import android.net.Uri
import java.io.File
import java.util.concurrent.Executors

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

    fun fault(source: String, action: String, result: String) =
        isolate { record(source, action, result, true) }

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
        enqueue {
            target.appendImage(LogRecord(timestamp, source, action, result(), fault), bytes, length)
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
