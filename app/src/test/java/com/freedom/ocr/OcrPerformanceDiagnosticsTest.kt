package com.freedom.ocr

import org.autojs.plugin.paddle.ocr.api.OcrPerformanceDiagnostics
import org.autojs.plugin.paddle.ocr.api.OcrPluginDiagnosticWire
import org.autojs.plugin.paddle.ocr.api.OcrPluginContract
import org.autojs.plugin.paddle.ocr.api.OcrSlowCallObservation
import com.freedom.core.logging.RunLogLevel
import org.junit.Assert.*
import org.junit.Test

class OcrPerformanceDiagnosticsTest {
    @Test fun diagnosticPipeFramesAreBoundedAndDoNotExportExceptionMessages() {
        val bytes = OcrPluginDiagnosticWire.encode("ERROR", 42L,
            "OCR_STAGE stage=INFERENCE_FAILED;type=IllegalStateException;message=private text\nsecond line")!!
        val record = OcrPluginDiagnosticWire.decode(bytes.toString(Charsets.UTF_8).trimEnd())!!
        assertEquals("ERROR", record.level)
        assertEquals(42L, record.elapsedMs)
        assertEquals("OCR_STAGE stage=INFERENCE_FAILED;type=IllegalStateException", record.message)
        assertNull(OcrPluginDiagnosticWire.encode("INFO", 0, "OCR_STAGE " + "x".repeat(2048)))
        assertNull(OcrPluginDiagnosticWire.decode("INFO|0|unrelated text"))
        assertNull(OcrPluginDiagnosticWire.decode("INFO|0|OCR_STAGE;message=private"))
    }

    @Test fun terminalDiagnosticFrameEndsDrainWithoutWaitingForEof() {
        val records = mutableListOf<Pair<RunLogLevel, String>>()
        val drain = OcrPluginDiagnosticDrain { level, message -> records.add(level to message) }
        drain.read(sequence {
            yield("INFO|10|OCR_STAGE stage=REQUEST_SUCCESS")
            yield("INFO|11|OCR_PLUGIN_DIAGNOSTIC_END dropped=0")
            error("Reader must not wait for EOF after a terminal frame")
        })
        drain.finish(interrupted = false)
        assertEquals(2, drain.received)
        assertEquals(RunLogLevel.INFO to
            "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_END status=PLUGIN_END;received=2;rejected=0;pluginEndSeen=true",
            records.last())
    }

    @Test fun diagnosticDrainStillReportsMissingEndInterruptionAndRejectedFrames() {
        fun result(lines: Sequence<String>, interrupted: Boolean = false): Pair<RunLogLevel, String> {
            val records = mutableListOf<Pair<RunLogLevel, String>>()
            val drain = OcrPluginDiagnosticDrain { level, message -> records.add(level to message) }
            try {
                drain.read(lines)
            } catch (_: IllegalStateException) {
                drain.finish(interrupted = true)
                return records.last()
            }
            drain.finish(interrupted)
            return records.last()
        }
        val missing = result(sequenceOf("INFO|10|OCR_STAGE stage=REQUEST_SUCCESS"))
        assertEquals(RunLogLevel.WARN, missing.first)
        assertTrue(missing.second.contains("status=EOF_WITHOUT_PLUGIN_END"))
        val invalidEnd = result(sequenceOf("INFO|10|OCR_PLUGIN_DIAGNOSTIC_END dropped=invalid"))
        assertEquals(RunLogLevel.WARN, invalidEnd.first)
        assertTrue(invalidEnd.second.contains("pluginEndSeen=false"))
        val interrupted = result(sequence {
            yield("INFO|10|OCR_STAGE stage=REQUEST_RECEIVED")
            error("pipe interrupted")
        })
        assertEquals(RunLogLevel.WARN, interrupted.first)
        assertTrue(interrupted.second.contains("status=READ_INTERRUPTED"))
        val rejected = result(sequenceOf("invalid frame", "INFO|11|OCR_PLUGIN_DIAGNOSTIC_END dropped=0"))
        assertEquals(RunLogLevel.WARN, rejected.first)
        assertTrue(rejected.second.contains("rejected=1;pluginEndSeen=true"))
    }

    @Test fun pluginDroppedEvidenceWarningIsPreservedEvenWithValidTerminalFrame() {
        val records = mutableListOf<Pair<RunLogLevel, String>>()
        val drain = OcrPluginDiagnosticDrain { level, message -> records.add(level to message) }
        drain.read(sequenceOf("WARN|11|OCR_PLUGIN_DIAGNOSTIC_END dropped=3"))
        drain.finish(interrupted = false)
        assertEquals(RunLogLevel.WARN to "pluginElapsedMs=11;OCR_PLUGIN_DIAGNOSTIC_END dropped=3", records.first())
        assertTrue(records.last().second.contains("status=PLUGIN_END"))
    }

    @Test fun missingMetricsAreNotZeroAndOldPluginStillWorks() {
        val text = OcrPerformanceDiagnostics.formatFields(
            { key -> if (key == OcrPluginContract.EXTRA_TOTAL_TIME_MS) 172L else null },
            { null }
        )
        assertTrue(text.contains("engineTotalMs=172"))
        assertTrue(text.contains("recInferenceMs=UNAVAILABLE"))
        assertTrue(text.contains("recInputShapes=UNAVAILABLE"))
    }

    @Test fun metricsPreserveZeroAndSeparateRecognitionStages() {
        val values = mapOf(
            OcrPluginContract.EXTRA_REC_PREPROCESS_MS to 0L,
            OcrPluginContract.EXTRA_REC_INFERENCE_MS to 17095L,
            OcrPluginContract.EXTRA_REC_POSTPROCESS_MS to 3L
        )
        val text = OcrPerformanceDiagnostics.formatFields(values::get) { "[1,3,48,320]" }
        assertTrue(text.contains("recPreprocessMs=0"))
        assertTrue(text.contains("recInferenceMs=17095"))
        assertTrue(text.contains("recPostprocessMs=3"))
        assertTrue(text.contains("recInputShapes=[1,3,48,320]"))
    }

    @Test fun seriesAreBoundedAndArbitraryPluginTextIsNotLogged() {
        assertEquals("[1,3,48,320]", OcrPerformanceDiagnostics.formatShape(listOf(1,3,48,320)))
        assertEquals("UNAVAILABLE", OcrPerformanceDiagnostics.formatLineTimes(emptyList()))
        assertTrue(OcrPerformanceDiagnostics.formatLineTimes(List(100) { 1L }).endsWith("(+84)"))
        val text = OcrPerformanceDiagnostics.formatFields({ null }, { "private message" })
        assertFalse(text.contains("private message"))
        assertTrue(text.contains("detInputShape=UNAVAILABLE"))
    }

    @Test fun slowWarningIsSingleShotAndNeverReopensAfterFinish() {
        val call = OcrSlowCallObservation(100L)
        assertNull(call.claimSlowWarning(1099L))
        assertEquals(1000L, call.claimSlowWarning(1100L))
        assertNull(call.claimSlowWarning(5000L))
        call.finish()
        assertNull(call.claimSlowWarning(6000L))
    }

    @Test fun fastCompletionAndOldAttemptCannotWarnForNextAttempt() {
        val old = OcrSlowCallObservation(0L)
        old.finish()
        val next = OcrSlowCallObservation(2000L)
        assertNull(old.claimSlowWarning(3000L))
        assertEquals(1000L, next.claimSlowWarning(3000L))
    }
}
