package com.freedom.runtimelog

import android.content.Context
import android.util.Log
import android.net.Uri
import java.io.File
import java.util.concurrent.Executors

object RuntimeLog {
    private const val TAG = "RuntimeLog"
    private val writer = Executors.newSingleThreadExecutor()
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
