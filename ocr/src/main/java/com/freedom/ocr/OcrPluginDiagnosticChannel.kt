package com.freedom.ocr

import android.os.Handler
import android.os.ParcelFileDescriptor
import com.freedom.ocr.api.OcrPluginDiagnosticWire
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Drains the bounded plugin pipe during the synchronous Binder request. */
internal class OcrPluginDiagnosticChannel private constructor(
    private val readEnd: ParcelFileDescriptor,
    val writeEnd: ParcelFileDescriptor,
    private val record: (OcrDiagnosticEvent) -> Unit,
    requestStartedAtMs: Long,
) {
    private val drain = OcrPluginDiagnosticDrain(requestStartedAtMs, record)
    private val reader = thread(isDaemon = true, name = "Freedom-OCR-DiagnosticPipe") {
        var interrupted = false
        try {
            ParcelFileDescriptor.AutoCloseInputStream(readEnd).bufferedReader(Charsets.UTF_8).useLines(drain::read)
        } catch (_: Exception) {
            interrupted = true
        } finally {
            try { drain.finish(interrupted) } finally { readerInUse.set(false) }
        }
    }

    /** Close the sender now; let the existing reader drain independently of recognition. */
    fun finishAsync(handler: Handler) {
        runCatching { writeEnd.close() }
        val finish = Runnable {
            if (reader.isAlive) {
                runCatching { readEnd.close() }
                record(
                    ocrDiagnosticEventFromMessage(
                        "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_DRAIN_INCOMPLETE received=${drain.received}",
                        levelOverride = "WARN",
                        receivedRecordsOverride = drain.received,
                    )
                )
            }
        }
        if (!handler.postDelayed(finish, 150L)) {
            runCatching { readEnd.close() }
        }
    }

    companion object {
        private val readerInUse = AtomicBoolean(false)

        fun open(
            supported: Boolean,
            requestStartedAtMs: Long,
            record: (OcrDiagnosticEvent) -> Unit
        ): OcrPluginDiagnosticChannel? {
            if (!supported) {
                record(ocrDiagnosticEventFromMessage("OCR_PLUGIN_DIAGNOSTIC_CHANNEL_UNSUPPORTED"))
                return null
            }
            if (!readerInUse.compareAndSet(false, true)) {
                record(ocrDiagnosticEventFromMessage("OCR_PLUGIN_DIAGNOSTIC_CHANNEL_BUSY", levelOverride = "WARN"))
                return null
            }
            val pipe = runCatching { ParcelFileDescriptor.createPipe() }.getOrElse {
                readerInUse.set(false)
                record(
                    ocrDiagnosticEventFromMessage(
                        "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_OPEN_FAILED",
                        levelOverride = "WARN",
                    )
                )
                return null
            }
            return try {
                OcrPluginDiagnosticChannel(pipe[0], pipe[1], record, requestStartedAtMs)
            } catch (_: Exception) {
                pipe.forEach { runCatching { it.close() } }
                readerInUse.set(false)
                record(
                    ocrDiagnosticEventFromMessage(
                        "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_OPEN_FAILED",
                        levelOverride = "WARN",
                    )
                )
                null
            }
        }
    }
}

/** A valid terminal frame ends the stream even when a Binder FD copy delays EOF. */
internal class OcrPluginDiagnosticDrain(
    private val requestStartedAtMs: Long,
    private val record: (OcrDiagnosticEvent) -> Unit
) {
    private val count = AtomicInteger()
    val received: Int get() = count.get()
    private var rejected = 0
    private var pluginEndSeen = false
    private var pluginDropped = 0

    fun read(lines: Sequence<String>) {
        for (line in lines) {
            val wire = OcrPluginDiagnosticWire.decode(line)
            if (wire == null || received >= OcrPluginDiagnosticWire.MAX_RECORDS + 1) {
                rejected++
                continue
            }
            count.incrementAndGet()
            val endPrefix = "OCR_PLUGIN_DIAGNOSTIC_END dropped="
            val endDropped = if (wire.message.startsWith(endPrefix)) {
                wire.message
                    .substring(endPrefix.length)
                    .toIntOrNull()
                    ?.takeIf { it >= 0 }
            } else null
            val terminal = endDropped != null
            if (endDropped != null) {
                pluginEndSeen = true
                pluginDropped = endDropped
            }
            record(
                ocrDiagnosticEventFromMessage(
                    wire.message,
                    levelOverride = wire.level,
                    receivedRecordsOverride = if (terminal) received else null,
                ).copy(
                    // v1 wire carries the shared device monotonic clock, not a stage duration.
                    pluginRequestOffsetMs = wire.elapsedMs.takeIf { it >= requestStartedAtMs }
                        ?.minus(requestStartedAtMs),
                )
            )
            if (terminal) return
        }
    }

    fun finish(interrupted: Boolean) {
        val status = when {
            interrupted -> "READ_INTERRUPTED"
            pluginEndSeen -> "PLUGIN_END"
            else -> "EOF_WITHOUT_PLUGIN_END"
        }
        val totalDropped = (rejected.toLong() + pluginDropped).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        record(
            ocrDiagnosticEventFromMessage(
                "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_END status=$status;received=$received;rejected=$rejected;pluginEndSeen=$pluginEndSeen",
                levelOverride = if (status == "PLUGIN_END" && received > 0 && totalDropped == 0) "INFO" else "WARN",
                receivedRecordsOverride = received,
                droppedRecordsOverride = totalDropped,
            )
        )
    }
}
