package com.freedom.ocr

import android.os.ParcelFileDescriptor
import com.freedom.core.logging.RunLogLevel
import com.freedom.data.RunDiagnosticsManager
import org.autojs.plugin.paddle.ocr.api.OcrPluginDiagnosticWire
import java.io.Closeable
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** Reads plugin evidence while the synchronous OCR call is still in flight, including before process death. */
internal class OcrPluginDiagnosticChannel private constructor(
    private val readEnd: ParcelFileDescriptor,
    val writeEnd: ParcelFileDescriptor,
    private val record: (RunLogLevel, String) -> Unit
) : Closeable {
    private val drain = OcrPluginDiagnosticDrain(record)
    private val reader = thread(isDaemon = true, name = "Freedom-OCR-DiagnosticPipe") {
        var interrupted = false
        try {
            ParcelFileDescriptor.AutoCloseInputStream(readEnd).bufferedReader(Charsets.UTF_8).useLines(drain::read)
        } catch (_: Exception) {
            interrupted = true
        } finally {
            drain.finish(interrupted)
        }
    }

    override fun close() {
        // The remote descriptor is closed on normal exit or by the kernel on plugin process death.
        runCatching { writeEnd.close() }
        try {
            reader.join(150L)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            if (reader.isAlive) {
                runCatching { readEnd.close() }
                record(RunLogLevel.WARN, "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_DRAIN_INCOMPLETE received=${drain.received}")
            }
        }
    }

    companion object {
        fun open(
            diagnostics: RunDiagnosticsManager,
            runId: String,
            requestId: String,
            attempt: Int,
            supported: Boolean,
            source: com.freedom.core.logging.OcrObservationContext? = null
        ): OcrPluginDiagnosticChannel? {
            val record = { level: RunLogLevel, message: String ->
                runCatching { diagnostics.recordOcrPluginDiagnostic(runId, requestId, attempt, level, message, source) }
                Unit
            }
            return open(supported, record)
        }

        /** Standalone OCR test uses the same bounded wire/drain without inventing a run ID. */
        fun open(
            supported: Boolean,
            record: (RunLogLevel, String) -> Unit
        ): OcrPluginDiagnosticChannel? {
            if (!supported) {
                record(RunLogLevel.INFO, "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_UNSUPPORTED")
                return null
            }
            val pipe = runCatching { ParcelFileDescriptor.createPipe() }.getOrElse {
                record(RunLogLevel.WARN, "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_OPEN_FAILED type=${it.javaClass.simpleName}")
                return null
            }
            return try {
                OcrPluginDiagnosticChannel(pipe[0], pipe[1], record)
            } catch (failure: Exception) {
                pipe.forEach { runCatching { it.close() } }
                record(RunLogLevel.WARN, "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_OPEN_FAILED type=${failure.javaClass.simpleName}")
                null
            }
        }
    }
}

/** A valid plugin terminal frame is the protocol boundary, even if a Binder FD copy delays EOF. */
internal class OcrPluginDiagnosticDrain(private val record: (RunLogLevel, String) -> Unit) {
    private val count = AtomicInteger()
    val received: Int get() = count.get()
    private var rejected = 0
    private var pluginEndSeen = false

    fun read(lines: Sequence<String>) {
        for (line in lines) {
            val event = OcrPluginDiagnosticWire.decode(line)
            if (event == null || received >= OcrPluginDiagnosticWire.MAX_RECORDS + 1) {
                rejected++
                continue
            }
            count.incrementAndGet()
            val endPrefix = "OCR_PLUGIN_DIAGNOSTIC_END dropped="
            val terminal = event.message.startsWith(endPrefix) &&
                event.message.substring(endPrefix.length).toIntOrNull()?.let { it >= 0 } == true
            if (terminal) pluginEndSeen = true
            record(RunLogLevel.valueOf(event.level), "pluginElapsedMs=${event.elapsedMs};${event.message}")
            if (terminal) return
        }
    }

    fun finish(interrupted: Boolean) {
        val status = when {
            interrupted -> "READ_INTERRUPTED"
            pluginEndSeen -> "PLUGIN_END"
            else -> "EOF_WITHOUT_PLUGIN_END"
        }
        record(
            if (status == "PLUGIN_END" && received > 0 && rejected == 0) RunLogLevel.INFO else RunLogLevel.WARN,
            "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_END status=$status;received=$received;rejected=$rejected;pluginEndSeen=$pluginEndSeen"
        )
    }
}
