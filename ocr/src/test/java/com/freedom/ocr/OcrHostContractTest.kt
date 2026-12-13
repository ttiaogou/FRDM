package com.freedom.ocr

import android.content.pm.PackageManager
import com.freedom.ocr.api.OcrPluginContract
import com.freedom.ocr.api.OcrPluginDiagnosticWire
import com.freedom.ocr.api.OcrPerformanceDiagnostics
import com.freedom.ocr.api.PaddleOcrPluginCapabilityKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Assert.assertThrows
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicReference

class OcrHostContractTest {
    @Test
    fun releaseConnectionDisconnectsOnConnectResponseAndHttpFailure() {
        val url = URL("https://github.com/ttiaogou/FRDM/releases/download/v1/plugin.apk")
        for (stage in listOf("connect", "response", "http")) {
            val connection = ReleaseConnectionProbe(url, 503, failureStage = stage)
            if (stage == "http") {
                assertThrows(IllegalArgumentException::class.java) {
                    openOcrReleaseConnection(url.toString()) { connection }
                }
            } else {
                assertThrows(IOException::class.java) {
                    openOcrReleaseConnection(url.toString()) { connection }
                }
            }
            assertEquals(stage, 1, connection.disconnectCount)
        }
    }

    @Test
    fun releaseRedirectClosesOldConnectionAndOnlyTransfersAcceptedResponse() {
        val url = URL("https://github.com/ttiaogou/FRDM/releases/download/v1/plugin.apk")
        val target = URL("https://github.com/ttiaogou/FRDM/releases/download/v2/plugin.apk")
        val redirect = ReleaseConnectionProbe(url, 302, target.toString())
        val success = ReleaseConnectionProbe(target, 200)
        val returned = openOcrReleaseConnection(url.toString()) { requested ->
            when (requested.toString()) {
                url.toString() -> redirect
                target.toString() -> success
                else -> error("Unexpected target")
            }
        }
        assertSame(success, returned)
        assertEquals(1, redirect.disconnectCount)
        assertEquals(0, success.disconnectCount)
        returned.disconnect()
        assertEquals(1, success.disconnectCount)

        val rejected = ReleaseConnectionProbe(url, 302, "http://example.com/plugin.apk")
        var requests = 0
        assertThrows(IllegalArgumentException::class.java) {
            openOcrReleaseConnection(url.toString()) { requests++; rejected }
        }
        assertEquals(1, requests)
        assertEquals(1, rejected.disconnectCount)
    }

    private class ReleaseConnectionProbe(
        url: URL,
        private val status: Int,
        private val location: String? = null,
        private val failureStage: String? = null,
    ) : HttpURLConnection(url) {
        var disconnectCount = 0
        override fun connect() {
            if (failureStage == "connect") throw IOException("connect failed")
        }
        override fun getResponseCode(): Int {
            if (failureStage == "response") throw IOException("response failed")
            return status
        }
        override fun getHeaderField(name: String?): String? = if (name == "Location") location else null
        override fun usingProxy(): Boolean = false
        override fun disconnect() { disconnectCount++ }
    }

    @Test
    fun pluginReleaseMetadataAcceptsOnlyTheFixedLatestFreedomOcrIdentity() {
        val metadata = parseOcrPluginReleaseMetadata(
            """{"schemaVersion":1,"plugins":[{"packageName":"com.freedom.ocr.plugin","pluginId":"freedom-paddle-ocr-pp-ocrv6-small","versionName":"1.2.3","versionCode":123,"apkUrl":"https://github.com/ttiaogou/FRDM/releases/download/ocr-v1.2.3/ocr-plugin.apk","sha256":"${"a".repeat(64)}"}]}"""
        )
        assertEquals(1, metadata.size)
        assertEquals(123L, metadata.single().versionCode)
        assertEquals("Freedom OCR", metadata.single().title)
        assertTrue(isTrustedOcrReleaseUrl(metadata.single().apkUrl))
        assertFalse(isTrustedOcrReleaseUrl("https://example.com/ocr.apk"))
        assertFalse(isTrustedOcrReleaseUrl("http://github.com/ocr.apk"))
    }

    @Test
    fun pluginReleaseMetadataCannotUseCachedOrMissingLatestFieldsAsARelease() {
        assertThrows(IllegalArgumentException::class.java) {
            parseOcrPluginReleaseMetadata("""{"schemaVersion":1,"plugins":[]}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseOcrPluginReleaseMetadata("""{"schemaVersion":1,"plugins":[{"packageName":"com.freedom.ocr.plugin","pluginId":"freedom-paddle-ocr-pp-ocrv6-small","versionName":"1.0","versionCode":1,"apkUrl":"","sha256":"${"a".repeat(64)}"}]}""")
        }
    }

    @Test
    fun pluginReleaseMetadataRejectsUnknownIdentityAndHistoricalOrAbiCatalogs() {
        val identity = "\"packageName\":\"com.freedom.ocr.plugin\",\"pluginId\":\"freedom-paddle-ocr-pp-ocrv6-small\""
        val version = "\"versionName\":\"1.0\",\"versionCode\":1,\"apkUrl\":\"https://github.com/ttiaogou/FRDM/releases/download/v1/plugin.apk\",\"sha256\":\"${"b".repeat(64)}\""
        assertThrows(IllegalArgumentException::class.java) {
            parseOcrPluginReleaseMetadata("""{"schemaVersion":1,"plugins":[{"packageName":"other","pluginId":"unknown",$version}]}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseOcrPluginReleaseMetadata("""{"schemaVersion":1,"plugins":[{$identity,"releases":[{$version}]}]}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseOcrPluginReleaseMetadata("""{"schemaVersion":1,"plugins":[{$identity,$version},{$identity,$version}]}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseOcrPluginReleaseMetadata("""{"schemaVersion":1,"plugins":[{$identity,"versionName":"1.0","versionCode":1,"apkUrl":"https://github.com/a.apk","sha256":"bad"}]}""")
        }
    }

    @Test
    fun trustedInstalledPluginCanBeUninstalledWithoutCompatibleService() {
        val p = "com.freedom.ocr.plugin"
        assertTrue(canManageOcrUninstall(p, "com.freedom", true, true))
        assertFalse(canManageOcrUninstall(p, "com.freedom", true, false))
        assertFalse(canManageOcrUninstall(p, "com.freedom", false, true))
        assertFalse(canManageOcrUninstall("com.freedom", "com.freedom", true, true))
        assertFalse(canManageOcrUninstall("other", "com.freedom", true, true))
    }

    @Test
    fun actualUniversalApkFitsBoundedDownloadAndVersionsCannotDowngrade() {
        assertTrue(isOcrPluginDownloadSizeAllowed(235_220_000L))
        assertTrue(isOcrPluginDownloadSizeAllowed(MAX_PLUGIN_APK_BYTES))
        assertFalse(isOcrPluginDownloadSizeAllowed(MAX_PLUGIN_APK_BYTES + 1))
        assertFalse(isOcrPluginDownloadSizeAllowed(-1))
        assertTrue(isOcrPluginVersionInstallable(null, 1))
        assertTrue(isOcrPluginVersionInstallable(2, 2))
        assertTrue(isOcrPluginVersionInstallable(2, 3))
        assertFalse(isOcrPluginVersionInstallable(2, 1))
        assertFalse(isOcrPluginVersionInstallable(null, 0))
    }

    @Test
    fun diagnosticOutcomesRetainEmptyFailureTimeoutAndCancellationSemantics() {
        assertEquals("EMPTY", ocrDiagnosticOutcome("EMPTY_RESULT"))
        assertEquals("FAILURE", ocrDiagnosticOutcome("FAILED"))
        assertEquals("FAILURE", ocrDiagnosticOutcome("BINDER_DIED"))
        assertEquals("TIMEOUT", ocrDiagnosticOutcome("OCR_HOST_BATCH_TIMEOUT"))
        assertEquals("CANCELLED", ocrDiagnosticOutcome("REQUEST_CANCELLED"))
        assertEquals("INVALIDATED", ocrDiagnosticOutcome("REQUEST_INVALIDATED"))
        val failure = ocrDiagnosticEventFromMessage("OCR_CLIENT_REQUEST_FINISHED requestId=r;outcome=BINDER_DIED")
        assertEquals("FAILURE", failure.result)
        assertEquals(OcrPluginFailureKind.BINDER_DIED, failure.failureKind)

        val terminal = failure.copy(nature = "FAULT")
        val visual = mutableListOf<OcrDiagnosticEvent>()
        val archived = mutableListOf<OcrDiagnosticEvent>()
        var constructed = 0
        dispatchOcrSourceFact("OCR_HOST_PHASE", { visual += it }, null) {
            constructed++
            error("An archive-only factory must not execute for UI")
        }
        assertEquals(0, constructed)
        dispatchOcrSourceFact("OCR_CLIENT_PHYSICAL_REQUEST_FINISHED", { visual += it }, null) {
            constructed++
            error("Physical completion must not settle caller presentation")
        }
        assertEquals(0, constructed)
        dispatchOcrSourceFact(terminal.code, { visual += it }, null) { constructed++; terminal }
        assertEquals(1, constructed)
        assertEquals(listOf(terminal), visual)
        dispatchOcrSourceFact(terminal.code, { error("presentation failure") }, { archived += it }) {
            constructed++; terminal
        }
        assertEquals(listOf(terminal), archived)
        dispatchOcrSourceFact(terminal.code, { visual += it }, { error("archive failure") }) {
            constructed++; terminal
        }
        assertEquals(listOf(terminal, terminal), visual)
        dispatchOcrSourceFact("OCR_HOST_PHASE", { visual += it }, { archived += it }) {
            constructed++; terminal.copy(code = "OCR_HOST_PHASE")
        }
        assertEquals(2, visual.size)
        assertEquals("OCR_HOST_PHASE", archived.last().code)
        assertEquals(4, constructed)
        val physical = terminal.copy(code = "OCR_CLIENT_PHYSICAL_REQUEST_FINISHED", result = "SUCCESS",
            failureKind = null, nature = "NORMAL")
        dispatchOcrSourceFact(physical.code, { visual += it }, { archived += it }) {
            constructed++
            physical
        }
        assertEquals(5, constructed)
        assertEquals(listOf(terminal, terminal), visual)
        assertSame(physical, archived.last())

        // The same caller outcome must reach UI regardless of the presence of
        // the archive. A later physical completion is never a second UI result.
        for ((outcome, kind) in listOf(
            "EMPTY" to null,
            "SUCCESS" to null,
            "FAILURE" to OcrPluginFailureKind.BINDER_DIED,
            "TIMEOUT" to OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT,
            "CANCELLED" to OcrPluginFailureKind.REQUEST_CANCELLED,
            "INVALIDATED" to OcrPluginFailureKind.REQUEST_INVALIDATED
        )) {
            val caller = terminal.copy(requestId = "caller-$outcome", result = outcome, failureKind = kind)
            val late = physical.copy(requestId = caller.requestId)
            val next = terminal.copy(requestId = "next-$outcome", result = "SUCCESS", failureKind = null)
            for (withArchive in listOf(false, true)) {
                val ui = mutableListOf<OcrDiagnosticEvent>()
                val archive = mutableListOf<OcrDiagnosticEvent>()
                val sink: ((OcrDiagnosticEvent) -> Unit)? = if (withArchive) ({ archive += it }) else null
                var factories = 0
                dispatchOcrSourceFact(caller.code, null, null) { error("No consumer") }
                dispatchOcrSourceFact(caller.code, { ui += it }, sink) { factories++; caller }
                dispatchOcrSourceFact(late.code, { ui += it }, sink) { factories++; late }
                dispatchOcrSourceFact(next.code, { ui += it }, sink) { factories++; next }
                assertEquals(listOf(caller, next), ui)
                assertSame(caller, ui.first())
                assertEquals(if (withArchive) listOf(caller, late, next) else emptyList<OcrDiagnosticEvent>(), archive)
                assertEquals(if (withArchive) 3 else 2, factories)
            }
        }
    }

    @Test
    fun diagnosticNatureIsProducedWithTheOcrFactAndDoesNotPromoteOtherFailures() {
        assertEquals("ANOMALY", ocrDiagnosticEventFromMessage(
            "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_DRAIN_INCOMPLETE received=2").nature)
        assertEquals("ANOMALY", ocrDiagnosticEventFromMessage(
            "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_END status=PLUGIN_END;received=2;dropped=1").nature)
        assertEquals("NORMAL", ocrDiagnosticEventFromMessage(
            "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_END status=PLUGIN_END;received=2;dropped=0").nature)
        assertEquals("ANOMALY", ocrDiagnosticEventFromMessage(
            "OCR_CLIENT_REQUEST_FINISHED failureKind=BIND_REJECTED").nature)
        assertEquals("ANOMALY", ocrDiagnosticEventFromMessage(
            "OCR_CLIENT_REQUEST_FINISHED failureKind=OCR_CLEANUP_FAILED").nature)
        assertEquals("ANOMALY", ocrDiagnosticEventFromMessage(
            "OCR_CLIENT_REQUEST_FINISHED failureKind=OCR_WATCHDOG_FAILED").nature)
        assertEquals("NORMAL", ocrDiagnosticEventFromMessage(
            "OCR_CLIENT_REQUEST_FINISHED failureKind=BIND_TIMEOUT").nature)
        assertEquals("FAULT", ocrDiagnosticNature("OCR_CLIENT_REQUEST_FINISHED",
            OcrPluginFailureKind.OCR_WATCHDOG_FAILED, null, faultConfirmed = true))
    }

    @Test
    fun pluginPipeIdentityCannotOverrideOriginalHostRequestOrAttempt() {
        val wire = ocrDiagnosticEventFromMessage("OCR_STAGE stage=REQUEST_SUCCESS;requestId=wrong;attempt=9")
        val fact = wire.forRequest("ocr-1", 2, "original")
        assertEquals("ocr-1", fact.requestId)
        assertEquals(2, fact.attempt)
        assertEquals("original", fact.correlationId)
        assertEquals("SUCCESS", fact.result)
        assertEquals("ocr-1", fact.requestId)
    }

    @Test
    fun emptyResultWirePreservesBoundedStageMetricsWithoutRawContent() {
        val wire = ocrDiagnosticEventFromMessage(
            "OCR_STAGE stage=REQUEST_PERFORMANCE;requestId=r;decodeMs=0;detectionMs=7;recognitionMs=12;" +
                "recInputShapes=[[48,320]];perLineRecMs=/private/path;unrelated=not-a-metric"
        )
        assertEquals("0", wire.performanceFields["decodeMs"])
        assertEquals("7", wire.performanceFields["detectionMs"])
        assertEquals("12", wire.performanceFields["recognitionMs"])
        assertEquals("UNAVAILABLE", wire.performanceFields["modelPrepareMs"])
        assertEquals("[[48,320]]", wire.performanceFields["recInputShapes"])
        assertEquals("UNAVAILABLE", wire.performanceFields["perLineRecMs"])
        assertEquals("DIAGNOSTIC_PIPE", wire.performanceFields["metricsCarrier"])
        assertFalse(wire.toString().contains("/private/path"))
        assertFalse(wire.performanceFields.containsKey("unrelated"))
    }

    @Test
    fun pluginDeadlineWirePreservesActualClocksWithoutRawContent() {
        val events = mutableListOf<OcrDiagnosticEvent>()
        val drain = OcrPluginDiagnosticDrain(123456789L, events::add)
        val message = "OCR_INFERENCE_DEADLINE requestId=plugin;phase=TERMINATION_SIGNAL;" +
            "softDueElapsedMs=123461789;hardDueElapsedMs=123463789;" +
            "signalStartedElapsedMs=123510000;signalStartedUptimeMs=123400000;" +
            "signalExitedElapsedMs=123510005;signalExitedUptimeMs=123400005;" +
            "signalDurationMs=5;lateMs=48211;armedElapsedMs=123456789;" +
            "armedUptimeMs=123346789;accepted=true;unrelated=private"
        val frame = checkNotNull(OcrPluginDiagnosticWire.encode("WARN", 123510005L, message))
        drain.read(sequenceOf(frame.decodeToString().trim()))
        val event = events.single().forRequest("ocr-5", 1, "dynamic-1-24")
        assertEquals("ocr-5", event.requestId)
        assertEquals("ms123461789", event.performanceFields["softDueElapsedMs"])
        assertEquals("ms123463789", event.performanceFields["hardDueElapsedMs"])
        assertEquals("ms123510000", event.performanceFields["signalStartedElapsedMs"])
        assertEquals("ms123510005", event.performanceFields["signalExitedElapsedMs"])
        assertEquals("ms123400000", event.performanceFields["signalStartedUptimeMs"])
        assertEquals("ms5", event.performanceFields["signalDurationMs"])
        assertEquals("ms48211", event.performanceFields["lateMs"])
        assertEquals("true", event.performanceFields["accepted"])
        assertFalse(event.performanceFields.containsKey("unrelated"))
        assertFalse(event.toString().contains("private"))
        val malformed = ocrDiagnosticEventFromMessage(
            "OCR_INFERENCE_DEADLINE phase=TERMINATION_SIGNAL;lateMs=-1;accepted=unknown;" +
                "softDueElapsedMs=99999999999999999999999"
        )
        assertTrue(malformed.performanceFields.isEmpty())
        val unrelated = ocrDiagnosticEventFromMessage("OCR_STAGE stage=REQUEST_RECEIVED;lateMs=1")
        assertTrue(unrelated.performanceFields.isEmpty())
        val recovery = ocrDiagnosticEventFromMessage(
            "OCR_ENGINE_RECOVERY phase=ENGINE_ISOLATED;guardPhase=INFERENCE;" +
                "dueElapsedMs=123463789;actualElapsedMs=123510005;actualUptimeMs=123400005"
        )
        assertEquals("INFERENCE", recovery.performanceFields["guardPhase"])
        assertEquals("ms123510005", recovery.performanceFields["actualElapsedMs"])
        assertEquals("ms123400005", recovery.performanceFields["actualUptimeMs"])
    }

    @Test
    fun terminationStartWireIsEvidenceEvenWithoutNativeSignalReturn() {
        val events = mutableListOf<OcrDiagnosticEvent>()
        val startedAt = 123456789L
        val drain = OcrPluginDiagnosticDrain(startedAt, events::add)
        val message = "OCR_INFERENCE_DEADLINE requestId=plugin;phase=TERMINATION_SIGNAL_START;" +
            "softDueElapsedMs=123461789;hardDueElapsedMs=123463789;" +
            "signalStartedElapsedMs=123461800;signalStartedUptimeMs=123400000;" +
            "lateMs=11;armedElapsedMs=123456789;armedUptimeMs=123394989;" +
            "signalExitedElapsedMs=123461900;accepted=true;privateField=secret"
        val frame = checkNotNull(OcrPluginDiagnosticWire.encode("WARN", 123461801L, message))
        drain.read(sequenceOf(frame.decodeToString().trim()))
        val start = events.single().forRequest("ocr-5", 1, "dynamic-1-24")
        assertEquals("TERMINATION_SIGNAL_START", start.phase)
        assertEquals("ocr-5", start.requestId)
        assertEquals("ms123461800", start.performanceFields["signalStartedElapsedMs"])
        assertEquals("ms123400000", start.performanceFields["signalStartedUptimeMs"])
        assertEquals("ms11", start.performanceFields["lateMs"])
        assertEquals("ms123461789", start.performanceFields["softDueElapsedMs"])
        assertEquals("ms123463789", start.performanceFields["hardDueElapsedMs"])
        assertFalse(start.performanceFields.containsKey("signalExitedElapsedMs"))
        assertFalse(start.performanceFields.containsKey("accepted"))
        assertFalse(start.performanceFields.containsKey("privateField"))
        assertFalse(start.toString().contains("secret"))
        assertEquals(5012L, start.pluginRequestOffsetMs)
    }

    @Test
    fun callerTimeoutDoesNotReleaseAnUnfinishedPhysicalOcrRequest() {
        val gate = OcrOperationGate()
        assertTrue(gate.acquire(0L))
        val entered = CountDownLatch(1)
        val exit = CountDownLatch(1)
        val physical = gate.launchOwned {
            entered.countDown()
            check(exit.await(5, TimeUnit.SECONDS))
            "late"
        }
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val token = OcrRequestCancellation().apply { claim() }
            val clock = { System.nanoTime() / 1_000_000L }
            val failure = runCatching { awaitOcrOperation(physical, token, clock() + 50L, clock) }.exceptionOrNull()
            assertEquals(OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT, (failure as OcrPluginException).failureKind)
            assertFalse(physical.isDone)
            assertFalse(gate.acquire(0L))
        } finally {
            exit.countDown()
        }
        assertEquals("late", physical.get(5, TimeUnit.SECONDS))
        assertTrue(gate.acquire(0L))
        gate.release()
    }

    @Test
    fun callerCancellationWakesWaitWithoutCancellingPhysicalOcrOrAdmittingSuccessor() {
        val gate = OcrOperationGate()
        assertTrue(gate.acquire(0L))
        val exit = CountDownLatch(1)
        val physical = gate.launchOwned {
            check(exit.await(5, TimeUnit.SECONDS))
            "late"
        }
        val token = OcrRequestCancellation().apply { claim() }
        val outcome = AtomicReference<Throwable?>()
        val callerDone = CountDownLatch(1)
        val clock = { System.nanoTime() / 1_000_000L }
        val caller = Thread {
            try {
                awaitOcrOperation(physical, token, clock() + 5_000L, clock)
            } catch (failure: Throwable) {
                outcome.set(failure)
            } finally {
                callerDone.countDown()
            }
        }
        try {
            caller.start()
            token.cancel()
            assertTrue(callerDone.await(2, TimeUnit.SECONDS))
            assertTrue(outcome.get() is OcrRequestCancelledException)
            assertFalse(physical.isDone)
            assertFalse(gate.acquire(0L))
        } finally {
            exit.countDown()
            caller.join(5_000L)
        }
        assertEquals("late", physical.get(5, TimeUnit.SECONDS))
        assertTrue(gate.acquire(0L))
        val next = gate.launchOwned { "fresh" }
        assertEquals("fresh", awaitOcrOperation(next, OcrRequestCancellation().apply { claim() }, clock() + 5_000L, clock))
    }

    @Test
    fun alreadyInterruptedCallerCancelsTokenBeforeAnyPhysicalResultCanBeConsumed() {
        val gate = OcrOperationGate()
        assertTrue(gate.acquire(0L))
        val exit = CountDownLatch(1)
        val physical = gate.launchOwned {
            check(exit.await(5, TimeUnit.SECONDS))
            "late"
        }
        val token = OcrRequestCancellation().apply { claim() }
        val outcome = AtomicReference<Throwable?>()
        val interrupted = java.util.concurrent.atomic.AtomicBoolean()
        val caller = Thread {
            Thread.currentThread().interrupt()
            val clock = { System.nanoTime() / 1_000_000L }
            outcome.set(runCatching { awaitOcrOperation(physical, token, clock() + 5_000L, clock) }.exceptionOrNull())
            interrupted.set(Thread.currentThread().isInterrupted)
        }
        try {
            caller.start()
            caller.join(2_000L)
            assertFalse(caller.isAlive)
            assertTrue(outcome.get() is OcrRequestCancelledException)
            assertTrue(token.isCancelled)
            assertTrue(interrupted.get())
            assertFalse(gate.acquire(0L))
        } finally {
            exit.countDown()
            caller.join(5_000L)
        }
        assertEquals("late", physical.get(5, TimeUnit.SECONDS))
        assertTrue(gate.acquire(0L))
        gate.release()
    }

    @Test
    fun interruptionDuringPhysicalWaitRetiresCallerButNotPhysicalOwner() {
        val gate = OcrOperationGate()
        assertTrue(gate.acquire(0L))
        val physicalEntered = CountDownLatch(1)
        val physicalExit = CountDownLatch(1)
        val callerEnteringWait = CountDownLatch(1)
        val callerDone = CountDownLatch(1)
        val physical = gate.launchOwned {
            physicalEntered.countDown()
            check(physicalExit.await(5, TimeUnit.SECONDS))
            "old"
        }
        val token = OcrRequestCancellation().apply { claim() }
        val outcome = AtomicReference<Throwable?>()
        val interrupted = java.util.concurrent.atomic.AtomicBoolean()
        val clockReads = java.util.concurrent.atomic.AtomicInteger()
        val clock = { System.nanoTime() / 1_000_000L }
        val caller = Thread {
            val deadline = clock() + 5_000L
            try {
                awaitOcrOperation(physical, token, deadline) {
                    // The first read checks admission; the second computes the
                    // actual remaining wait. The physical worker is still blocked.
                    if (clockReads.incrementAndGet() == 2) callerEnteringWait.countDown()
                    clock()
                }
            } catch (failure: Throwable) {
                outcome.set(failure)
            } finally {
                interrupted.set(Thread.currentThread().isInterrupted)
                callerDone.countDown()
            }
        }
        try {
            assertTrue(physicalEntered.await(2, TimeUnit.SECONDS))
            caller.start()
            assertTrue(callerEnteringWait.await(2, TimeUnit.SECONDS))
            val waitEnd = System.nanoTime() + TimeUnit.SECONDS.toNanos(1)
            while (caller.state != Thread.State.TIMED_WAITING && caller.isAlive &&
                System.nanoTime() < waitEnd) {
                Thread.yield()
            }
            assertEquals(Thread.State.TIMED_WAITING, caller.state)
            caller.interrupt()
            assertTrue(callerDone.await(2, TimeUnit.SECONDS))
            assertTrue(outcome.get() is OcrRequestCancelledException)
            assertTrue(interrupted.get())
            assertTrue(token.isCancelled)
            assertFalse(physical.isDone)
            assertFalse(gate.acquire(0L))
        } finally {
            physicalExit.countDown()
            caller.join(5_000L)
        }
        assertEquals("old", physical.get(5, TimeUnit.SECONDS))
        assertTrue(gate.acquire(0L))
        val successor = gate.launchOwned { "fresh" }
        assertEquals("fresh", awaitOcrOperation(successor, OcrRequestCancellation().apply { claim() },
            clock() + 5_000L, clock))
    }

    @Test
    fun cancelledWaitPreservesActualLateNativeAndTransportFailure() {
        val gate = OcrOperationGate()
        assertTrue(gate.acquire(0L))
        val exit = CountDownLatch(1)
        val physical = gate.launchOwned {
            check(exit.await(5, TimeUnit.SECONDS))
            throw IllegalStateException(OcrPluginContract.NATIVE_EXIT_TIMEOUT_SIGNAL)
        }
        val token = OcrRequestCancellation().apply { claim() }
        val clock = { System.nanoTime() / 1_000_000L }
        try {
            token.cancel()
            assertTrue(runCatching {
                awaitOcrOperation(physical, token, clock() + 5_000L, clock)
            }.exceptionOrNull() is OcrRequestCancelledException)
            assertFalse(physical.isDone)
            assertFalse(gate.acquire(0L))
        } finally {
            exit.countDown()
        }
        val late = runCatching { physical.get(5, TimeUnit.SECONDS) }.exceptionOrNull()
        val failure = checkNotNull(late?.cause) as Exception
        assertEquals(OcrPluginFailureKind.OCR_NATIVE_EXIT_TIMEOUT, ocrPhysicalFailureAfterCancellation(failure))
        assertEquals(OcrPluginFailureKind.OCR_CLEANUP_FAILED, ocrPhysicalFailureAfterCancellation(
            IllegalStateException(OcrPluginContract.NATIVE_CLEANUP_FAILURE_SIGNAL)))
        assertEquals(OcrPluginFailureKind.OCR_WATCHDOG_FAILED, ocrPhysicalFailureAfterCancellation(
            IllegalStateException(OcrPluginContract.WATCHDOG_FAILURE_SIGNAL)))
        assertEquals(OcrPluginFailureKind.BINDER_DIED, ocrPhysicalFailureAfterCancellation(
            OcrPluginException("dead", failureKind = OcrPluginFailureKind.BINDER_DIED)))
        assertNull(ocrPhysicalFailureAfterCancellation(OcrRequestCancelledException()))
        assertNull(ocrPhysicalFailureAfterCancellation(OcrRequestInvalidatedException()))
        assertTrue(gate.acquire(0L))
        gate.release()
    }

    @Test
    fun cancellationTokenCannotRetireAnotherCallerOrItsSuccessor() {
        val activeBusiness = OcrRequestCancellation().apply { claim() }
        val queuedUi = OcrRequestCancellation()
        assertFalse(queuedUi.cancelAgainst(activeBusiness))
        assertTrue(queuedUi.isCancelled)
        assertFalse(activeBusiness.isCancelled)
        assertTrue(runCatching { queuedUi.claim() }.exceptionOrNull() is OcrRequestCancelledException)
        assertTrue(runCatching { activeBusiness.claim() }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(activeBusiness.cancelAgainst(activeBusiness))
        assertTrue(activeBusiness.isCancelled)
        val successor = OcrRequestCancellation().apply { claim() }
        assertFalse(activeBusiness.cancelAgainst(successor))
        assertFalse(successor.isCancelled)
    }

    @Test
    fun managerConstructionIsRestrictedToItsExistingSharedFactory() {
        val constructors = OcrManager::class.java.declaredConstructors.filterNot { it.isSynthetic }
        assertEquals(1, constructors.size)
        assertTrue(java.lang.reflect.Modifier.isPrivate(constructors.single().modifiers))
    }

    @Test
    fun api23Through25AreRejectedBeforePluginPlatformCalls() {
        assertEquals(OcrPluginFailureKind.UNSUPPORTED_PLATFORM, ocrHostPlatformFailure(23))
        assertEquals(OcrPluginFailureKind.UNSUPPORTED_PLATFORM, ocrHostPlatformFailure(25))
        assertNull(ocrHostPlatformFailure(26))
    }

    @Test
    fun v1AdmissionRequiresExplicitProtocolAndRejectsIncompatibleVersion() {
        val capabilities = mapOf(
            OcrPluginContract.CAPABILITY_PROTOCOL_VERSION to 1,
            PaddleOcrPluginCapabilityKeys.SUPPORTS_TEXT_DETECTION to true,
            PaddleOcrPluginCapabilityKeys.SUPPORTS_TEXT_RECOGNITION to true,
        )
        assertNull(evaluateOcrCompatibility(OcrPluginContract.ENGINE_PADDLE, capabilities))
        assertEquals(
            OcrCompatibilityIssue.INVALID_PROTOCOL_VERSION,
            evaluateOcrCompatibility(OcrPluginContract.ENGINE_PADDLE,
                capabilities - OcrPluginContract.CAPABILITY_PROTOCOL_VERSION),
        )
        assertEquals(
            OcrCompatibilityIssue.UNSUPPORTED_PROTOCOL_VERSION,
            evaluateOcrCompatibility(OcrPluginContract.ENGINE_PADDLE,
                capabilities + (OcrPluginContract.CAPABILITY_PROTOCOL_VERSION to 2)),
        )
    }

    @Test
    fun disabledSystemComponentsAreNotEligible() {
        assertTrue(isOcrComponentDisabled(PackageManager.COMPONENT_ENABLED_STATE_DISABLED))
        assertTrue(isOcrComponentDisabled(PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER))
        assertTrue(isOcrComponentDisabled(PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED))
        assertFalse(isOcrComponentDisabled(PackageManager.COMPONENT_ENABLED_STATE_ENABLED))
    }

    @Test
    fun diagnosticFactsKeepRequestIdentityAndDropRawFailureText() {
        val event = ocrDiagnosticEventFromMessage(
            "OCR_CLIENT_BINDER_CALL_FAILED requestId=ocr-9;attempt=2;durationMs=11;message=/private/user/image.png;type=IOException",
            correlationId = "preview-4",
        )
        assertEquals("OCR_CLIENT_BINDER_CALL_FAILED", event.code)
        assertEquals("ocr-9", event.requestId)
        assertEquals(2, event.attempt)
        assertEquals(11L, event.elapsedMs)
        assertEquals("preview-4", event.correlationId)
        assertEquals("FAILURE", event.result)
        assertFalse(event.toString().contains("image.png"))
    }

    @Test
    fun lateRequestDiagnosticsCannotBorrowNewCorrelation() {
        val event = ocrDiagnosticEventFromMessage(
            "OCR_CLIENT_REQUEST_FINISHED requestId=ocr-old;outcome=SUCCESS",
            originalRequestId = "ocr-old",
            correlationId = null,
        )
        assertEquals("ocr-old", event.requestId)
        assertNull(event.correlationId)
    }

    @Test
    fun diagnosticDrainKeepsElapsedTimeAndStopsAtTerminalFrame() {
        val events = mutableListOf<OcrDiagnosticEvent>()
        val requestStartedAt = 123_456_789L
        val drain = OcrPluginDiagnosticDrain(requestStartedAt, events::add)
        fun frame(level: String, elapsed: Long, message: String) =
            OcrPluginDiagnosticWire.encode(level, requestStartedAt + elapsed, message)!!.decodeToString().trim()
        drain.read(sequenceOf(
            frame("INFO", 3, "OCR_ENGINE_STARTED"),
            frame("WARN", 7, "OCR_ENGINE_STAGE durationMs=4"),
            frame("INFO", 9, "OCR_PLUGIN_DIAGNOSTIC_END dropped=2"),
            frame("INFO", 10, "OCR_AFTER_TERMINAL"),
        ))
        drain.finish(interrupted = false)
        assertEquals(3, drain.received)
        assertNull(events.first().elapsedMs)
        assertEquals(3L, events.first().pluginRequestOffsetMs)
        assertEquals(4L, events[1].elapsedMs)
        assertEquals(7L, events[1].pluginRequestOffsetMs)
        assertEquals(9L, events[2].pluginRequestOffsetMs)
        assertEquals("OCR_PLUGIN_DIAGNOSTIC_END", events[2].code)
        assertEquals(2, events[2].droppedRecords)
        assertEquals("PLUGIN_END", events.last().result)
        assertEquals(3, events.last().receivedRecords)
        assertEquals(2, events.last().droppedRecords)
        assertEquals("WARN", events.last().level)
    }

    @Test
    fun diagnosticDrainReportsMissingTerminalAndRejectedFrames() {
        val events = mutableListOf<OcrDiagnosticEvent>()
        val drain = OcrPluginDiagnosticDrain(6L, events::add)
        val frame = OcrPluginDiagnosticWire.encode("INFO", 5, "OCR_ENGINE_STARTED")!!.decodeToString().trim()
        drain.read(sequenceOf("malformed frame", frame))
        drain.finish(interrupted = false)
        assertNull(events.first().pluginRequestOffsetMs)
        assertEquals("EOF_WITHOUT_PLUGIN_END", events.last().result)
        assertEquals(1, events.last().droppedRecords)

        val interruptedEvents = mutableListOf<OcrDiagnosticEvent>()
        val interruptedDrain = OcrPluginDiagnosticDrain(0L, interruptedEvents::add)
        interruptedDrain.read(sequenceOf(frame))
        interruptedDrain.finish(interrupted = true)
        assertEquals("OCR_PLUGIN_DIAGNOSTIC_CHANNEL_END", interruptedEvents.last().code)
        assertEquals("WARN", interruptedEvents.last().level)
        assertEquals(1, interruptedEvents.last().receivedRecords)
    }

    @Test
    fun onlyExactPluginSignalsReceiveTypedFailureKinds() {
        assertEquals(
            OcrPluginFailureKind.OCR_TIMEOUT,
            ocrPluginFailureKindFromSignal(IllegalStateException(OcrPluginContract.INFERENCE_TIMEOUT_SIGNAL)),
        )
        assertNull(ocrPluginFailureKindFromSignal(IllegalStateException("timeout from remote peer")))
    }

    @Test
    fun fixedPluginSignalsMapToTheirExactFailureKinds() {
        val cases = listOf(
            OcrPluginContract.INFERENCE_TIMEOUT_SIGNAL to OcrPluginFailureKind.OCR_TIMEOUT,
            OcrPluginContract.INFERENCE_TOTAL_TIMEOUT_SIGNAL to OcrPluginFailureKind.OCR_TOTAL_BUDGET_EXHAUSTED,
            OcrPluginContract.INFERENCE_NO_PROGRESS_SIGNAL to OcrPluginFailureKind.OCR_NO_PROGRESS,
            OcrPluginContract.HOST_REQUEST_TIMEOUT_SIGNAL to OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT,
            OcrPluginContract.NATIVE_EXIT_TIMEOUT_SIGNAL to OcrPluginFailureKind.OCR_NATIVE_EXIT_TIMEOUT,
            OcrPluginContract.NATIVE_CLEANUP_FAILURE_SIGNAL to OcrPluginFailureKind.OCR_CLEANUP_FAILED,
            OcrPluginContract.COLD_LOAD_TIMEOUT_SIGNAL to OcrPluginFailureKind.OCR_COLD_LOAD_TIMEOUT,
            OcrPluginContract.WATCHDOG_FAILURE_SIGNAL to OcrPluginFailureKind.OCR_WATCHDOG_FAILED,
            OcrPluginContract.INPUT_INVALID_SIGNAL to OcrPluginFailureKind.OCR_INPUT_INVALID,
            OcrPluginContract.REQUEST_BUSY_SIGNAL to OcrPluginFailureKind.BUSY_DEFERRED,
        )
        cases.forEach { (signal, expected) ->
            assertEquals(signal, expected, ocrPluginFailureKindFromSignal(IllegalStateException(signal)))
        }
        assertNull(ocrPluginFailureKindFromSignal(IllegalStateException("unregistered plugin error")))
        assertEquals(
            OcrPluginFailureKind.BUSY_DEFERRED,
            ocrPluginFailureKindFromRemoteSignal("Remote exception: ${OcrPluginContract.REQUEST_BUSY_SIGNAL}\n"),
        )
        assertNull(ocrPluginFailureKindFromRemoteSignal("Remote exception: ${OcrPluginContract.REQUEST_BUSY_SIGNAL} with extra text"))
    }

    @Test
    fun onlyDedicatedFreedomOcrPackageAndServiceAreAdmitted() {
        assertTrue(isFreedomOcrPackage("com.freedom.ocr.plugin"))
        assertFalse(isFreedomOcrPackage("com.freedom.ocr.plugin.other"))
        assertFalse(isFreedomOcrPackage("com.freedom"))
        assertTrue(isFreedomOcrService("com.freedom.ocr.plugin", "com.freedom.ocr.plugin.OcrPluginService"))
        assertFalse(isFreedomOcrService("other", "com.freedom.ocr.plugin.OcrPluginService"))
        assertFalse(isFreedomOcrService("com.freedom.ocr.plugin", "com.freedom.ocr.plugin.OtherService"))
    }

    @Test
    fun packageRevisionRejectsSameVersionReinstallAndRemovedPlugin() {
        val original = OcrPackageRevision(versionCode = 7, lastUpdateTime = 100)
        assertTrue(ocrPackageRevisionMatches(original, OcrPackageRevision(7, 100)))
        assertFalse(ocrPackageRevisionMatches(original, OcrPackageRevision(7, 101)))
        assertFalse(ocrPackageRevisionMatches(original, OcrPackageRevision(8, 100)))
        assertFalse(ocrPackageRevisionMatches(original, null))
    }

    @Test
    fun failedAndSuccessfulBindingRegistrationsUnbindExactlyOnce() {
        var failedUnbinds = 0
        var failureCleanup = 0
        val failed = OcrBindingRegistration { failedUnbinds++ }
        try {
            failed.initialize({ failed.close(); failureCleanup++ }) { error("bind rejected") }
        } catch (expected: IllegalStateException) {
            assertEquals("bind rejected", expected.message)
        }
        failed.close()
        assertEquals(1, failureCleanup)
        assertEquals(1, failedUnbinds)

        var successfulUnbinds = 0
        val successful = OcrBindingRegistration { successfulUnbinds++ }
        val result = successful.initialize(successful::close) { "bound" }
        assertEquals("bound", result)
        successful.close()
        successful.close()
        assertEquals(1, successfulUnbinds)
    }

    @Test
    fun terminalBindingRetirementCanReleaseWhileInitializationIsWaitingWithoutDoubleUnbind() {
        val unbinds = java.util.concurrent.atomic.AtomicInteger()
        val entered = java.util.concurrent.CountDownLatch(1)
        val resume = java.util.concurrent.CountDownLatch(1)
        val result = java.util.concurrent.atomic.AtomicReference<Throwable?>()
        val registration = OcrBindingRegistration { unbinds.incrementAndGet() }
        val initializer = Thread {
            try {
                registration.initialize(registration::close) {
                    entered.countDown()
                    check(resume.await(5, java.util.concurrent.TimeUnit.SECONDS))
                    error("terminal callback rejected connection")
                }
            } catch (failure: Throwable) {
                result.set(failure)
            }
        }
        initializer.start()
        try {
            assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS))
            registration.close()
            assertEquals(1, unbinds.get())
            registration.close()
            assertEquals(1, unbinds.get())
        } finally {
            resume.countDown()
            initializer.join(5_000)
        }
        assertFalse(initializer.isAlive)
        assertEquals("terminal callback rejected connection", result.get()?.message)
        assertEquals(1, unbinds.get())
    }

    @Test
    fun compatibilityRequiresSupportedProtocolEngineAndBothRecognitionCapabilities() {
        val base = mapOf(
            OcrPluginContract.CAPABILITY_PROTOCOL_VERSION to 1,
            PaddleOcrPluginCapabilityKeys.SUPPORTS_TEXT_DETECTION to true,
            PaddleOcrPluginCapabilityKeys.SUPPORTS_TEXT_RECOGNITION to true,
        )
        assertNull(evaluateOcrCompatibility(OcrPluginContract.ENGINE_PADDLE,
            base + ("requiresHostVersion" to Long.MAX_VALUE)))
        assertEquals(OcrCompatibilityIssue.UNSUPPORTED_ENGINE,
            evaluateOcrCompatibility("unknown", base))
        assertEquals(OcrCompatibilityIssue.UNSUPPORTED_ENGINE,
            evaluateOcrCompatibility("rapid-ocr", base))
        assertEquals(OcrCompatibilityIssue.MISSING_TEXT_DETECTION,
            evaluateOcrCompatibility(OcrPluginContract.ENGINE_PADDLE,
                base - PaddleOcrPluginCapabilityKeys.SUPPORTS_TEXT_DETECTION))
        assertEquals(OcrCompatibilityIssue.MISSING_TEXT_RECOGNITION,
            evaluateOcrCompatibility(OcrPluginContract.ENGINE_PADDLE,
                base - PaddleOcrPluginCapabilityKeys.SUPPORTS_TEXT_RECOGNITION))
    }

    @Test
    fun connectionSnapshotSeparatesRequestOutcomeFromConnectionHealth() {
        assertEquals(OcrConnectionStatus.CONNECTED, ocrConnectionStatusFromFacts(
            closed = false, operationActive = false, recoveryActive = false,
            hasBinding = true, bindingHealthy = true, connectionFailed = false,
        ))
        assertEquals(OcrConnectionStatus.UNAVAILABLE, ocrConnectionStatusFromFacts(
            closed = false, operationActive = false, recoveryActive = false,
            hasBinding = false, bindingHealthy = false, connectionFailed = true,
        ))
        // A terminal failure must neither block the next connection attempt nor override its success.
        assertEquals(OcrConnectionStatus.CONNECTING, ocrConnectionStatusFromFacts(
            closed = false, operationActive = true, recoveryActive = false,
            hasBinding = false, bindingHealthy = false, connectionFailed = true,
        ))
        assertEquals(OcrConnectionStatus.RECOVERING, ocrConnectionStatusFromFacts(
            closed = false, operationActive = true, recoveryActive = true,
            hasBinding = false, bindingHealthy = false, connectionFailed = true,
        ))
        assertEquals(OcrConnectionStatus.CONNECTED, ocrConnectionStatusFromFacts(
            closed = false, operationActive = false, recoveryActive = false,
            hasBinding = true, bindingHealthy = true, connectionFailed = true,
        ))
        assertEquals(OcrConnectionStatus.NOT_CONNECTED, ocrConnectionStatusFromFacts(
            closed = true, operationActive = false, recoveryActive = false,
            hasBinding = false, bindingHealthy = false, connectionFailed = true,
        ))
        assertEquals(OcrConnectionStatus.RECOVERING, ocrConnectionStatusFromFacts(
            closed = false, operationActive = true, recoveryActive = true,
            hasBinding = false, bindingHealthy = false, connectionFailed = false,
        ))
        assertEquals(OcrConnectionStatus.CONNECTING, ocrConnectionStatusFromFacts(
            closed = false, operationActive = true, recoveryActive = false,
            hasBinding = false, bindingHealthy = false, connectionFailed = false,
        ))
        assertEquals(OcrConnectionStatus.NOT_CONNECTED, ocrConnectionStatusFromFacts(
            closed = false, operationActive = false, recoveryActive = false,
            hasBinding = false, bindingHealthy = false, connectionFailed = false,
        ))
        assertEquals(OcrConnectionStatus.UNAVAILABLE, ocrConnectionStatusFromFacts(
            closed = false, operationActive = false, recoveryActive = false,
            hasBinding = true, bindingHealthy = false, connectionFailed = false,
        ))
        assertEquals(OcrConnectionStatus.NOT_CONNECTED, ocrConnectionStatusFromFacts(
            closed = true, operationActive = false, recoveryActive = false,
            hasBinding = true, bindingHealthy = true, connectionFailed = false,
        ))
    }

    @Test
    fun packageVersionHashAndSignerIdentityChecksRejectMismatches() {
        assertTrue(ocrPluginPackageNameMatches("com.freedom.ocr.plugin", "com.freedom.ocr.plugin"))
        assertFalse(ocrPluginPackageNameMatches("com.freedom.ocr.plugin", "com.attacker.plugin"))
        assertTrue(ocrPluginVersionNameMatches("1.2.3", "1.2.3"))
        assertFalse(ocrPluginVersionNameMatches("1.2.3", "1.2.4"))
        assertTrue(ocrPluginVersionCodeMatches(12, 12))
        assertFalse(ocrPluginVersionCodeMatches(12, 13))
        assertFalse(ocrPluginVersionCodeMatches(0, 0))
        val valid = "a".repeat(64)
        assertTrue(isValidOcrPluginSha256(valid))
        assertTrue(matchesOcrPluginSha256(valid, "A".repeat(64)))
        assertFalse(matchesOcrPluginSha256(valid, "b".repeat(64)))
        assertFalse(isValidOcrPluginSha256("abcd"))
        assertTrue(sameOcrSignerSet(setOf("a", "b"), setOf("b", "a")))
        assertFalse(sameOcrSignerSet(emptySet(), emptySet()))
        assertFalse(sameOcrSignerSet(setOf("a", "b"), setOf("a")))
        assertFalse(sameOcrSignerSet(setOf("a"), setOf("c")))
    }

    @Test
    fun imageAndRecognitionInputBudgetsRejectMalformedOrOversizedValues() {
        assertTrue(isOcrImageWithinBudget(100, 100, 40_000, isRecycled = false))
        assertFalse(isOcrImageWithinBudget(0, 100, 0, isRecycled = false))
        assertFalse(isOcrImageWithinBudget(Int.MAX_VALUE, 100, 400, isRecycled = false))
        assertFalse(isOcrImageWithinBudget(100, 100, Int.MAX_VALUE, isRecycled = false))
        assertFalse(isOcrImageWithinBudget(100, 100, 40_000, isRecycled = true))
        assertTrue(isOcrRecognitionOptionsSupported(2, 4096, .5f))
        assertFalse(isOcrRecognitionOptionsSupported(0, 4096, .5f))
        assertFalse(isOcrRecognitionOptionsSupported(2, Int.MAX_VALUE, .5f))
        assertFalse(isOcrRecognitionOptionsSupported(2, 4096, Float.NaN))
        assertFalse(isOcrRecognitionOptionsSupported(2, 4096, 1.01f))
    }

    @Test
    fun requestTimeoutDoesNotDefineConnectionHealth() {
        val completed = CompletableFuture.completedFuture("old")
        val expired = assertThrows(OcrPluginException::class.java) {
            awaitOcrOperation(completed, OcrRequestCancellation().apply { claim() }, 100L) { 100L }
        }
        assertEquals(OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT, expired.failureKind)
        assertEquals(OcrConnectionStatus.CONNECTED, ocrConnectionStatusFromFacts(
            closed = false, operationActive = false, recoveryActive = false,
            hasBinding = true, bindingHealthy = true, connectionFailed = false,
        ))
        assertEquals("fresh", awaitOcrOperation(CompletableFuture.completedFuture("fresh"),
            OcrRequestCancellation().apply { claim() }, 200L) { 100L })
    }

    @Test
    fun completedReplyCannotOutliveDeadlineOrCancellation() {
        var clockReads = 0
        val reply = CompletableFuture.completedFuture("late")
        val expired = assertThrows(OcrPluginException::class.java) {
            awaitOcrOperation(reply, OcrRequestCancellation().apply { claim() }, 100L) {
                if (++clockReads <= 2) 99L else 100L
            }
        }
        assertEquals(OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT, expired.failureKind)
        assertTrue(clockReads >= 3)
        val canceled = OcrRequestCancellation().apply { claim(); cancel() }
        assertThrows(OcrRequestCancelledException::class.java) {
            awaitOcrOperation(reply, canceled, 200L) { 100L }
        }
        assertEquals("fresh", awaitOcrOperation(CompletableFuture.completedFuture("fresh"),
            OcrRequestCancellation().apply { claim() }, 200L) { 100L })
    }

    @Test
    fun failureKindsKeepExecutionAndConnectionSemantics() {
        assertEquals("TIMEOUT", ocrDiagnosticOutcome(OcrPluginFailureKind.OCR_TIMEOUT.name))
        assertEquals("FAILURE", ocrDiagnosticOutcome(OcrPluginFailureKind.IMAGE_TRANSFER_FAILED.name))
        assertTrue(OcrPluginFailureKind.OCR_TIMEOUT.isOcrTimeoutKind())
        assertFalse(OcrPluginFailureKind.REMOTE_CALL_FAILED.isOcrTimeoutKind())
        val timeoutKinds = setOf(
            OcrPluginFailureKind.OCR_TIMEOUT, OcrPluginFailureKind.OCR_TOTAL_BUDGET_EXHAUSTED,
            OcrPluginFailureKind.OCR_NO_PROGRESS, OcrPluginFailureKind.OCR_NATIVE_EXIT_TIMEOUT,
            OcrPluginFailureKind.OCR_CLEANUP_FAILED, OcrPluginFailureKind.OCR_COLD_LOAD_TIMEOUT,
            OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT, OcrPluginFailureKind.OCR_WATCHDOG_FAILED,
        )
        assertEquals(timeoutKinds, OcrPluginFailureKind.entries.filter { it.isOcrTimeoutKind() }.toSet())
        assertTrue(OcrPluginFailureKind.BINDER_DIED.isRetryableOcrConnectionBindFailure())
        assertFalse(OcrPluginFailureKind.IMAGE_TRANSFER_FAILED.isRetryableOcrConnectionBindFailure())
        assertEquals(OcrPluginFailureKind.OCR_COLD_LOAD_TIMEOUT,
            ocrPluginFailureKindFromSignal(IllegalStateException(OcrPluginContract.COLD_LOAD_TIMEOUT_SIGNAL)))
        assertNull(ocrPluginFailureKindFromSignal(IllegalStateException("cold load timeout")))
        assertEquals(OcrPluginFailureKind.OCR_NO_PROGRESS,
            ocrPluginFailureKindFromSignal(IllegalStateException(OcrPluginContract.INFERENCE_NO_PROGRESS_SIGNAL)))
        assertNull(ocrPluginFailureKindFromSignal(IllegalStateException("native timeout")))
    }

    @Test
    fun handshakeTimeoutRetainsPhysicalLeaseUntilActualExitAndRefusesOverlap() {
        val gate = OcrOperationGate()
        val entered = CountDownLatch(1)
        val exit = CountDownLatch(1)
        val releases = java.util.concurrent.atomic.AtomicInteger()
        val now = { TimeUnit.NANOSECONDS.toMillis(System.nanoTime()) }
        try {
            val timeout = assertThrows(OcrPluginException::class.java) {
                gate.awaitHandshake(now() + 1_000L, now, { java.io.Closeable { releases.incrementAndGet() } }) {
                    entered.countDown()
                    exit.await()
                    "late"
                }
            }
            assertEquals(OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT, timeout.failureKind)
            assertTrue(entered.await(2, TimeUnit.SECONDS))
            assertEquals(0, releases.get())
            val busy = assertThrows(OcrPluginException::class.java) {
                gate.awaitHandshake(now() + 2_000L, now, { error("Overlapping handshake lease") }) {
                    error("Overlapping handshake")
                }
            }
            assertEquals(OcrPluginFailureKind.BUSY_DEFERRED, busy.failureKind)
        } finally {
            exit.countDown()
        }
        assertTrue(gate.acquire(2_000L))
        gate.release()
        assertEquals(1, releases.get())
        assertEquals("fresh", gate.awaitHandshake(now() + 2_000L, now,
            { java.io.Closeable { releases.incrementAndGet() } }) { "fresh" })
        assertEquals(2, releases.get())
    }

    @Test
    fun failedHandshakeReleasesItsLeaseAndAllowsFreshAttempt() {
        val gate = OcrOperationGate()
        val releases = java.util.concurrent.atomic.AtomicInteger()
        val now = { TimeUnit.NANOSECONDS.toMillis(System.nanoTime()) }
        assertThrows(IOException::class.java) {
            gate.awaitHandshake(now() + 2_000L, now, { java.io.Closeable { releases.incrementAndGet() } }) {
                throw IOException("handshake failure")
            }
        }
        assertEquals(1, releases.get())
        assertEquals("fresh", gate.awaitHandshake(now() + 2_000L, now,
            { java.io.Closeable { releases.incrementAndGet() } }) { "fresh" })
        assertEquals(2, releases.get())
    }

    @Test
    fun connectionRecoveryKeepsItsOriginalFiniteAttemptAndTimeBudget() {
        assertEquals(2, OCR_BIND_RECOVERY_MAX_ATTEMPTS)
        assertEquals(8L, OCR_BIND_CONNECT_TIMEOUT_SECONDS)
        assertEquals(400L, OCR_BIND_RETRY_DELAY_MS)
        assertTrue(OcrPluginFailureKind.BINDER_DIED.isRetryableOcrConnectionBindFailure())
        assertTrue(OcrPluginFailureKind.BIND_TIMEOUT.isRetryableOcrConnectionBindFailure())
        assertFalse(OcrPluginFailureKind.PLUGIN_DISABLED.isRetryableOcrConnectionBindFailure())
        assertFalse(OcrPluginFailureKind.PROTOCOL_INCOMPATIBLE.isRetryableOcrConnectionBindFailure())
        assertFalse(OcrPluginFailureKind.IMAGE_TRANSFER_FAILED.isRetryableOcrConnectionBindFailure())
        assertFalse(OcrPluginFailureKind.OCR_COLD_LOAD_TIMEOUT.isRetryableOcrConnectionBindFailure())
    }

    @Test
    fun fixedServiceQueryDistinguishesUninstalledFromMissingComponent() {
        assertEquals(OcrPluginFailureKind.PLUGIN_NOT_INSTALLED, missingOcrServiceFailureKind(null))
        assertEquals(OcrPluginFailureKind.SERVICE_NOT_DISCOVERED, missingOcrServiceFailureKind(7L))
        assertEquals(OcrPluginFailureKind.PROTOCOL_INCOMPATIBLE,
            OcrPluginException("协议不兼容", failureKind = OcrPluginFailureKind.PROTOCOL_INCOMPATIBLE).failureKind)
    }

    @Test
    fun managementBindFactsRetainOnlyAllowedFields() {
        val bind = ocrDiagnosticEventFromMessage("OCR_BIND_RESULT attempt=2;accepted=false;message=/private/user", trustedHostCallback = true)
        assertEquals(2, bind.attempt)
        assertEquals("FAILURE", bind.result)
        assertEquals(OcrPluginFailureKind.BIND_REJECTED, bind.failureKind)
        assertEquals(mapOf("bind_accepted" to "false"), bind.hostFacts)
        val attempt = ocrDiagnosticEventFromMessage("OCR_BIND_ATTEMPT attempt=2;exported=true;serviceEnabled=true;packageEnabled=true;stopped=false;uid=12345;lastUpdateTime=1234567890123", trustedHostCallback = true)
        assertEquals("false", attempt.hostFacts["package_stopped"])
        assertEquals(6, attempt.hostFacts.size)
        assertEquals("uid12345", attempt.hostFacts["service_uid"])
        assertEquals("2009-02-13T23:31:30.123Z", attempt.hostFacts["apk_last_update_utc"])
        assertTrue(ocrDiagnosticEventFromMessage("OCR_STAGE accepted=false", trustedHostCallback = true).hostFacts.isEmpty())
        assertFalse(bind.toString().contains("/private/user"))
        assertTrue(ocrDiagnosticEventFromMessage("OCR_BIND_RESULT accepted=false").hostFacts.isEmpty())
    }

    @Test
    fun bindingFactsRetainExactInstallationAndRegistrationIdentityWithoutRawText() {
        val component = "com.freedom.ocr.plugin/.OcrPluginService"
        val source = ocrDiagnosticEventFromMessage(
            "OCR_BIND_ATTEMPT attempt=2;component=$component;exported=true;serviceEnabled=true;" +
                "packageEnabled=true;stopped=false;permission=${OcrPluginContract.HOST_PERMISSION};" +
                "uid=10451;process=com.freedom.ocr.plugin;versionCode=987654321;" +
                "lastUpdateTime=1234567890123;registrationGeneration=29;message=/private/ocr",
            originalRequestId = "ocr-29", trustedHostCallback = true
        )
        assertEquals("ocr-29", source.requestId)
        assertEquals(2, source.attempt)
        assertEquals("v987654321", source.hostFacts["apk_version_code"])
        assertEquals("2009-02-13T23:31:30.123Z", source.hostFacts["apk_last_update_utc"])
        assertEquals("g29", source.hostFacts["registration_generation"])
        assertEquals("uid10451", source.hostFacts["service_uid"])
        assertEquals("com.freedom.ocr.plugin", source.hostFacts["service_process"])
        assertEquals(OcrPluginContract.HOST_PERMISSION, source.hostFacts["service_permission"])
        assertEquals(component, source.hostFacts["service_component"])
        assertFalse(source.toString().contains("/private/ocr"))
        for (code in listOf("OCR_BIND_RESULT", "OCR_BIND_CALLBACK_CONNECTED",
            "OCR_BIND_CALLBACK_DISCONNECTED", "OCR_BIND_CALLBACK_DIED", "OCR_BINDER_DIED",
            "OCR_BIND_CALLBACK_NULL_BINDING", "OCR_BIND_UNBIND")) {
            val fact = ocrDiagnosticEventFromMessage("$code registrationGeneration=29", trustedHostCallback = true)
            assertEquals(code, "g29", fact.hostFacts["registration_generation"])
        }
        val connected = ocrDiagnosticEventFromMessage(
            "OCR_BINDER_CONNECTED registrationGeneration=29;proxyGeneration=3",
            trustedHostCallback = true
        )
        assertEquals(mapOf("registration_generation" to "g29", "proxy_generation" to "g3"), connected.hostFacts)
        val retired = ocrDiagnosticEventFromMessage(
            "OCR_BINDER_PROXY_RETIRED registrationGeneration=29;proxyGeneration=4;reason=BINDER_DIED",
            trustedHostCallback = true
        )
        assertEquals("g4", retired.hostFacts["proxy_generation"])
        assertEquals("BINDER_DIED", retired.hostFacts["proxy_retirement_reason"])
        val malformed = "OCR_BIND_ATTEMPT component=other/.Service;uid=9999999999999999999999;" +
            "process=private.process;permission=private.permission;versionCode=-1;" +
            "lastUpdateTime=9223372036854775807;registrationGeneration=0"
        assertTrue(ocrDiagnosticEventFromMessage(malformed, trustedHostCallback = true).hostFacts.isEmpty())
        assertTrue(ocrDiagnosticEventFromMessage(
            "OCR_BIND_ATTEMPT versionCode=7;registrationGeneration=29").hostFacts.isEmpty())
    }

    @Test
    fun compatibilityFactsKeepPluginVersionWithoutReintroducingHostVersionGate() {
        val event = ocrDiagnosticEventFromMessage(
            "OCR_PLUGIN_COMPATIBILITY_VERIFIED pluginVersionCode=4;hostVersionCode=9",
            trustedHostCallback = true,
        )
        assertEquals("v4", event.hostFacts["plugin_version_code"])
        assertFalse(event.hostFacts.containsKey("host_version_code"))
    }

    @Test
    fun diagnosticWireAndPerformanceFactsAreBoundedAndDoNotInventMissingMetrics() {
        assertTrue(OcrPluginDiagnosticWire.encode("INFO", 5, "OCR_ENGINE_STARTED") != null)
        assertNull(OcrPluginDiagnosticWire.encode("INFO", 5,
            "OCR_" + "x".repeat(OcrPluginDiagnosticWire.MAX_LINE_BYTES)))
        assertNull(OcrPluginDiagnosticWire.decode("INFO|5|OCR_" + "x".repeat(OcrPluginDiagnosticWire.MAX_LINE_BYTES)))
        assertNull(OcrPluginDiagnosticWire.decode("INFO|5|OCR_EVENT;message=/private/file.png"))

        val decodeKey = OcrPerformanceDiagnostics.numericFields.first { it.first == "decodeMs" }.second
        val detectionKey = OcrPerformanceDiagnostics.numericFields.first { it.first == "detectionMs" }.second
        val recognitionKey = OcrPerformanceDiagnostics.numericFields.first { it.first == "recognitionMs" }.second
        val seriesKey = OcrPerformanceDiagnostics.seriesFields.first().second
        val formatted = OcrPerformanceDiagnostics.formatFields(
            number = { key -> when (key) { decodeKey -> 0L; detectionKey -> 2L; recognitionKey -> 3L; else -> null } },
            series = { if (it == seriesKey) "[640,640](+1)" else "/private/path" },
        )
        assertTrue(formatted.contains("decodeMs=0"))
        assertTrue(formatted.contains("detectionMs=2"))
        assertTrue(formatted.contains("recognitionMs=3"))
        assertTrue(formatted.contains("engineLockWaitMs=UNAVAILABLE"))
        assertTrue(formatted.contains("detInputShape=[640,640](+1)"))
        assertTrue(formatted.contains("recInputShapes=UNAVAILABLE"))
        assertTrue(OcrPerformanceDiagnostics.formatLineTimes((0L..18L).toList()).endsWith("(+3)"))
        val fields = OcrPerformanceDiagnostics.fields(
            number = { key -> if (key == decodeKey) -1L else if (key == detectionKey) 2L else null },
            series = { if (it == seriesKey) "[640,640](+1)" else "/private/path" },
        )
        assertEquals("UNAVAILABLE", fields["decodeMs"])
        assertEquals("2", fields["detectionMs"])
        assertEquals("UNAVAILABLE", fields["recognitionMs"])
        assertEquals("UNAVAILABLE", fields["recInputShapes"])
        assertEquals(fields.entries.joinToString(";") { (label, value) -> "$label=$value" },
            OcrPerformanceDiagnostics.formatFields(
                { key -> if (key == decodeKey) -1L else if (key == detectionKey) 2L else null },
                { if (it == seriesKey) "[640,640](+1)" else "/private/path" },
            ))

        // The v1 extras carrier and the optional pipe carry the same source measurements.
        // A zero is measured, absent/invalid fields are unavailable, and an empty OCR
        // result has no first-row extras: its performance still survives the actual wire/drain.
        val numbers = OcrPerformanceDiagnostics.numericFields.mapIndexed { index, (_, key) ->
            key to index.toLong()
        }.toMap() - recognitionKey
        val series = OcrPerformanceDiagnostics.seriesFields.mapIndexed { index, (_, key) ->
            key to "[${index + 1},2]"
        }.toMap()
        val extrasFields = OcrPerformanceDiagnostics.fields(numbers::get, series::get)
        assertEquals(23, extrasFields.size)
        val events = mutableListOf<OcrDiagnosticEvent>()
        val drain = OcrPluginDiagnosticDrain(100L) { event ->
            events += event.forRequest("host-original", 2, "preview-original", "root-scope")
        }
        val payload = OcrPerformanceDiagnostics.formatFields(numbers::get, series::get)
        val performanceFrame = checkNotNull(OcrPluginDiagnosticWire.encode("INFO", 108L,
            "OCR_STAGE stage=REQUEST_PERFORMANCE;requestId=peer-id;durationMs=8;$payload"))
        val terminalFrame = checkNotNull(OcrPluginDiagnosticWire.encode("INFO", 109L,
            "OCR_PLUGIN_DIAGNOSTIC_END dropped=0"))
        drain.read(sequenceOf(performanceFrame.decodeToString().trim(), terminalFrame.decodeToString().trim()))
        drain.finish(interrupted = false)
        val performance = events.first()
        assertEquals(extrasFields + ("metricsCarrier" to "DIAGNOSTIC_PIPE"), performance.performanceFields)
        assertEquals("0", performance.performanceFields["decodeMs"])
        assertEquals("UNAVAILABLE", performance.performanceFields["recognitionMs"])
        assertEquals("host-original", performance.requestId)
        assertEquals(2, performance.attempt)
        assertEquals("preview-original", performance.correlationId)
        assertEquals("root-scope", performance.diagnosticScope)
        assertEquals(8L, performance.pluginRequestOffsetMs)
        assertEquals(8L, performance.elapsedMs)
        assertEquals("PLUGIN_END", events.last().result)
        assertEquals(0, events.last().droppedRecords)

        // No timer runs beside recognition; actual transport duration is the evidence.
        val measured = ocrDiagnosticEventFromMessage("OCR_CLIENT_BINDER_CALL_SUCCESS durationMs=1000;outcome=SUCCESS")
        assertEquals(1000L, measured.elapsedMs)
        assertEquals("SUCCESS", measured.result)
        assertNull(ocrDiagnosticEventFromMessage("OCR_CLIENT_BINDER_CALL_SUCCESS outcome=SUCCESS").elapsedMs)
    }
    @Test
    fun bindingAndRetryWaitsNeverExceedRemainingHostBudget() {
        assertEquals(8_000L, remainingOcrBindWaitMs(60_000L, 1_000L, 8_000L))
        assertEquals(250L, remainingOcrBindWaitMs(1_250L, 1_000L, 8_000L))
        assertEquals(250L, remainingOcrBindWaitMs(1_250L, 1_000L, 400L))
        assertEquals(0L, remainingOcrBindWaitMs(1_000L, 1_000L, 8_000L))
        assertEquals(0L, remainingOcrBindWaitMs(1_000L, 1_100L, 8_000L))
    }

}
