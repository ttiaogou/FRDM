package com.freedom.ocr

import com.freedom.data.OcrReviewStore
import com.freedom.adapters.social.momo.MomoChatOcrDisposition
import com.freedom.adapters.social.momo.MomoChatOcrResult
import com.freedom.adapters.social.momo.MomoChatMessageLayoutNodeEvidence
import com.freedom.adapters.social.momo.MomoChatRowCandidatePolicy
import com.freedom.adapters.social.momo.MomoChatTextContainerPolicy
import com.freedom.adapters.social.momo.MomoChatMessageTextEvidencePolicy
import com.freedom.adapters.social.momo.MomoChatOcrCandidateMapper
import com.freedom.adapters.social.momo.MomoOcrVisualSymbolGuard
import com.freedom.adapters.social.momo.MomoOcrTextProjector
import com.freedom.adapters.social.momo.OcrVisualRect
import com.freedom.adapters.social.momo.OcrVisualLine
import com.freedom.features.aireply.domain.message.MessageContentQuality
import com.freedom.features.aireply.domain.message.OcrTextProjectionStatus
import com.freedom.features.aireply.application.message.ChatMessageCandidate
import com.freedom.features.aireply.application.message.ChatMessageParser
import com.freedom.features.aireply.domain.message.ChatMessageOcrTarget
import com.freedom.features.aireply.domain.message.ChatMessageType
import com.freedom.features.aireply.domain.message.DirectionEvidence
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.features.aireply.domain.message.ChatMessageBatch
import com.freedom.features.aireply.domain.message.ChatMessageDirection
import com.freedom.features.aireply.domain.message.ChatMessageRowKind
import com.freedom.features.aireply.domain.message.ChatMessageRowClassification
import com.freedom.features.aireply.domain.message.MessageReadStatus
import com.freedom.features.aireply.domain.message.ChatMessageRowReason
import org.autojs.plugin.common.api.PluginCapabilityKeys
import org.autojs.plugin.paddle.ocr.api.OcrPluginContract
import org.autojs.plugin.paddle.ocr.api.PaddleOcrPluginCapabilityKeys
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OcrProtectionTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun rejectsEmptyPartialOrUnrelatedSignerSets() {
        assertTrue(sameOcrSignerSet(setOf("a", "b"), setOf("b", "a")))
        assertFalse(sameOcrSignerSet(emptySet(), emptySet()))
        assertFalse(sameOcrSignerSet(setOf("a", "b"), setOf("a")))
        assertFalse(sameOcrSignerSet(setOf("a"), setOf("c")))
    }

    @Test fun ordinaryOcrRecoveryNeverLaunchesActivityEvenForStoppedPackage() {
        for (stopped in listOf<Boolean?>(null, false, true)) {
            assertEquals("WAKE_SKIPPED_SERVICE_ONLY", ocrActivityWakeRejection(false, true, true, stopped))
        }
    }

    @Test fun explicitActivationRequiresTrustedEnabledAndKnownPackageRegardlessOfStoppedFlag() {
        for (stopped in listOf(false, true)) {
            assertNull(ocrActivityWakeRejection(true, true, true, stopped))
            assertEquals("WAKE_REJECTED_UNTRUSTED_SIGNATURE", ocrActivityWakeRejection(true, false, true, stopped))
            assertEquals("WAKE_REJECTED_DISABLED", ocrActivityWakeRejection(true, true, false, stopped))
        }
        assertEquals("WAKE_SKIPPED_STOPPED_STATE_UNKNOWN", ocrActivityWakeRejection(true, true, true, null))
    }

    @Test fun foregroundStartPermitCanAuthorizeExistingProbeAndCannotLeakToLaterRun() {
        val probe = com.freedom.MainActivity.OcrForegroundProbe()
        val first = Any()
        val next = Any()
        assertFalse(probe.canActivate { true })
        probe.authorize(first)
        assertTrue(probe.canActivate { true })
        assertFalse(probe.canActivate { false })
        probe.authorize(next)
        probe.revoke(first)
        assertTrue(probe.canActivate { true })
        probe.revoke(next)
        assertFalse(probe.canActivate { true })
        probe.authorize(next)
        probe.cancelActivation()
        assertFalse(probe.canActivate { true })
    }

    @Test fun standaloneDiagnosticDrainPreservesNativeStageAndTerminalFrame() {
        val records = mutableListOf<Pair<com.freedom.core.logging.RunLogLevel, String>>()
        val drain = OcrPluginDiagnosticDrain { level, message -> records += level to message }
        val wire = org.autojs.plugin.paddle.ocr.api.OcrPluginDiagnosticWire
        fun frame(level: String, elapsed: Long, message: String) =
            requireNotNull(wire.encode(level, elapsed, message)).toString(Charsets.UTF_8).trimEnd('\n')
        drain.read(sequenceOf(
            frame("INFO", 10L, "OCR_NATIVE_RUN requestId=ocr-1;model=detection;phase=START"),
            frame("WARN", 5_010L, "OCR_INFERENCE_DEADLINE requestId=ocr-1;phase=TERMINATION_REQUESTED"),
            frame("INFO", 5_100L, "OCR_PLUGIN_DIAGNOSTIC_END dropped=0"),
            frame("INFO", 5_101L, "OCR_NATIVE_RUN requestId=other;phase=START")
        ))
        drain.finish(false)
        assertEquals(3, drain.received)
        assertEquals(4, records.size)
        assertTrue(records[0].second.contains("model=detection;phase=START"))
        assertEquals(com.freedom.core.logging.RunLogLevel.WARN, records[1].first)
        assertTrue(records.last().second.contains("status=PLUGIN_END"))
        assertFalse(records.any { it.second.contains("requestId=other") })
    }

    @Test fun globalExportIncludesStandaloneLogsWithoutRequiringARunAndOmitsAbsentLogs() {
        val root = temporary.newFolder("global-ocr-export")
        val runs = File(root, "runs")
        val records = listOf(
            "OCR 独立测试：testId=test-1;OCR_IMAGE_DECODED：720x1600",
            "OCR 独立测试：testId=test-1;OCR_PLUGIN_DIAGNOSTIC requestId=ocr-1;phase=TERMINATION_REQUESTED",
            "OCR 独立测试：testId=test-1;OCR_STANDALONE_TEST_FINISHED result=FAILED;state=OCR_TIMEOUT"
        )
        fun export(name: String, logs: List<String>): File {
            val destination = File(root, name)
            com.freedom.ui.logs.SessionSampleArchiveManager.createExportBundle(
                archives = emptyList(), diagnosticsRunsDirectory = runs, destination = destination,
                includeAllDiagnostics = true,
                recentLogText = com.freedom.ui.logs.LogTextFormatter.buildOptionalLogExportContent(logs)
            )
            return destination
        }
        java.util.zip.ZipFile(export("logs.zip", records)).use { zip ->
            val entry = requireNotNull(zip.getEntry("recent-display.txt"))
            val content = zip.getInputStream(entry).bufferedReader().use { it.readText() }
            assertTrue(content.contains("OCR_IMAGE_DECODED"))
            assertTrue(content.contains("TERMINATION_REQUESTED"))
            assertTrue(content.contains("state=OCR_TIMEOUT"))
            assertNotNull(zip.getEntry("EXPORT-MANIFEST.txt"))
        }
        java.util.zip.ZipFile(export("no-logs.zip", emptyList())).use { zip ->
            assertNull(zip.getEntry("recent-display.txt"))
            assertNotNull(zip.getEntry("EXPORT-MANIFEST.txt"))
        }
        val sealed = File(runs, "existing-run").apply { mkdirs() }
        File(sealed, "diagnostic_manifest.json").writeText("{}")
        File(sealed, "events.jsonl").writeText("existing evidence")
        java.util.zip.ZipFile(export("existing-data.zip", emptyList())).use { zip ->
            assertNull(zip.getEntry("recent-display.txt"))
            val evidence = requireNotNull(zip.getEntry("diagnostics/existing-run/events.jsonl"))
            assertEquals("existing evidence", zip.getInputStream(evidence).bufferedReader().use { it.readText() })
        }
    }

    @Test fun cachedInstallationMustMatchEvenForSameVersionReinstall() {
        val bound = OcrPackageRevision(42L, 1000L)
        assertTrue(ocrPackageRevisionMatches(bound, OcrPackageRevision(42L, 1000L)))
        assertFalse(ocrPackageRevisionMatches(bound, OcrPackageRevision(43L, 1000L)))
        assertFalse(ocrPackageRevisionMatches(bound, OcrPackageRevision(42L, 2000L)))
        assertFalse(ocrPackageRevisionMatches(bound, null))
    }

    @Test fun disabledSystemComponentStatesAreNotEligible() {
        // Android's integer constants are inlined; no Android runtime or mocked PackageManager is used.
        assertFalse(isOcrComponentDisabled(android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT))
        assertFalse(isOcrComponentDisabled(android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED))
        assertTrue(isOcrComponentDisabled(android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED))
        assertTrue(isOcrComponentDisabled(android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER))
        assertTrue(isOcrComponentDisabled(android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED))
    }

    @Test fun failedBindingRegistrationIsReleasedExactlyOnceBeforeNewAttempt() {
        var oldUnbinds = 0
        val old = OcrBindingRegistration { oldUnbinds++ }
        val failure = runCatching {
            old.initialize(old::close) { throw IllegalStateException("bind failed") }
        }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        old.close()
        assertEquals(1, oldUnbinds)
        var newUnbinds = 0
        val fresh = OcrBindingRegistration { newUnbinds++ }
        assertEquals("connected", fresh.initialize(fresh::close) { "connected" })
        assertEquals(0, newUnbinds)
        fresh.close()
        assertEquals(1, newUnbinds)
        assertEquals(1, oldUnbinds)
    }

    private val baselineCapabilities = mapOf<String, Any?>(
        PluginCapabilityKeys.REQUIRES_HOST_VERSION to 1L,
        PaddleOcrPluginCapabilityKeys.SUPPORTS_TEXT_DETECTION to true,
        PaddleOcrPluginCapabilityKeys.SUPPORTS_TEXT_RECOGNITION to true,
    )

    @Test fun existingUnmarkedAndDeclaredV1PluginsAcceptIndependentHostVersions() {
        val protocol = OcrPluginContract.CAPABILITY_PROTOCOL_VERSION
        for (hostVersion in listOf(1L, 2L, 1000L)) {
            assertNull(evaluateOcrCompatibility("paddle-ocr", hostVersion, baselineCapabilities))
            assertNull(evaluateOcrCompatibility("paddle-ocr", hostVersion, baselineCapabilities + (protocol to 1)))
            assertNull(evaluateOcrCompatibility("paddle-ocr", hostVersion, baselineCapabilities + (protocol to 1L)))
        }
        assertNull(evaluateOcrCompatibility("rapid-ocr", 2L, baselineCapabilities))
        // Optional diagnostic/raw/orientation features are not required.
        assertNull(evaluateOcrCompatibility("paddle-ocr", 2L, baselineCapabilities +
            (OcrPluginContract.CAPABILITY_DIAGNOSTIC_PIPE to false)))
    }

    @Test fun rejectsExplicitIncompatibleOrMalformedProtocolInsteadOfFallingBack() {
        val key = OcrPluginContract.CAPABILITY_PROTOCOL_VERSION
        assertEquals(OcrCompatibilityIssue.UNSUPPORTED_PROTOCOL_VERSION,
            evaluateOcrCompatibility("paddle-ocr", 1000, baselineCapabilities + (key to 2)))
        for (value in listOf(null, "1", 0, -1, 1.5, true)) {
            assertEquals(OcrCompatibilityIssue.INVALID_PROTOCOL_VERSION,
                evaluateOcrCompatibility("paddle-ocr", 1000, baselineCapabilities + (key to value)))
        }
    }

    @Test fun rejectsUnsatisfiedHostVersionAndMissingRequiredCapabilities() {
        val host = PluginCapabilityKeys.REQUIRES_HOST_VERSION
        val detection = PaddleOcrPluginCapabilityKeys.SUPPORTS_TEXT_DETECTION
        val recognition = PaddleOcrPluginCapabilityKeys.SUPPORTS_TEXT_RECOGNITION
        assertEquals(OcrCompatibilityIssue.HOST_VERSION,
            evaluateOcrCompatibility("paddle-ocr", 1, baselineCapabilities + (host to 2L)))
        for (value in listOf(null, "1", -1, 1.5)) {
            assertEquals(OcrCompatibilityIssue.INVALID_HOST_VERSION_REQUIREMENT,
                evaluateOcrCompatibility("paddle-ocr", 1, baselineCapabilities + (host to value)))
        }
        assertEquals(OcrCompatibilityIssue.UNSUPPORTED_ENGINE,
            evaluateOcrCompatibility("unknown", 1, baselineCapabilities))
        for (metadata in listOf(baselineCapabilities - detection, baselineCapabilities + (detection to false))) {
            assertEquals(OcrCompatibilityIssue.MISSING_TEXT_DETECTION,
                evaluateOcrCompatibility("paddle-ocr", 1, metadata))
        }
        for (metadata in listOf(baselineCapabilities - recognition, baselineCapabilities + (recognition to "true"))) {
            assertEquals(OcrCompatibilityIssue.MISSING_TEXT_RECOGNITION,
                evaluateOcrCompatibility("paddle-ocr", 1, metadata))
        }
    }

    @Test fun byteBudgetRejectsNewEvidenceWithoutEvictingExistingReview() {
        val root = temporary.newFolder("review")
        val diagnostics = mutableListOf<String>()
        val store = OcrReviewStore(root, maxStoreBytes = 4_096L, onDiagnostic = { diagnostics += it })
        val batch = requireNotNull(store.beginBatch(ByteArray(256), "capture"))
        assertTrue(store.saveEntry(batch, 0, ByteArray(128), ByteArray(128), "row", 0.9f, 1))
        val before = store.listEntries().single()
        assertFalse(store.saveEntry(batch, 1, ByteArray(4_096), null, "overflow", null, 0))
        assertNull(store.beginBatch(ByteArray(4_096), "overflow"))
        assertEquals(before, store.listEntries().single())
        assertTrue(File(before.sourceImagePath).isFile)
        assertTrue(diagnostics.any { it.contains("OCR_REVIEW_CAPACITY_REJECTED") })
        assertTrue(store.deleteAll())
        assertNotNull(store.beginBatch(ByteArray(256), "after explicit delete"))
    }

    @Test fun nodeBudgetAndLegacyOverLimitRejectGrowthWithoutDeletion() {
        val root = temporary.newFolder("legacy")
        repeat(10) { File(root, "old-$it").writeText("preserve") }
        val store = OcrReviewStore(root, maxStoreNodes = 8)
        assertNull(store.beginBatch(ByteArray(1), "new"))
        assertEquals(10, root.listFiles()?.size)
        assertTrue(root.listFiles().orEmpty().all { it.readText() == "preserve" })
    }

    @Test fun metadataFailureAndReviewQuotaKeepOriginalRecord() {
        val root = temporary.newFolder("review-update")
        val store = OcrReviewStore(root, maxStoreBytes = 4_096L)
        val batch = requireNotNull(store.beginBatch(ByteArray(256), "capture"))
        assertFalse(store.saveEntry(batch, 1, null, null, "invalid", Float.NaN, 1))
        assertTrue(store.saveEntry(batch, 0, ByteArray(128), null, "first", null, 0))
        val before = store.listEntries().single()
        assertFalse(store.markReviewed(batch, before.entryId, "CORRECT", "x".repeat(4_000)))
        assertEquals(before, store.listEntries().single())
        assertTrue(store.markReviewed(batch, before.entryId, "CORRECT", "ok"))
        assertEquals("ok", store.listEntries().single().correctedText)
    }

    @Test fun duplicateRowCannotReplaceExistingEvidence() {
        val store = OcrReviewStore(temporary.newFolder("duplicate"))
        val batch = requireNotNull(store.beginBatch(ByteArray(16), "capture"))
        assertTrue(store.saveEntry(batch, 0, ByteArray(16), null, "first", null, 0))
        assertFalse(store.saveEntry(batch, 0, ByteArray(16), null, "second", null, 0))
        assertEquals("first", store.listEntries().single().recognizedText)
    }


    @Test fun sealedStandaloneOcrTestsExportAsVerifiedTransactionsAndKeepActiveTestsOut() {
        val root = temporary.newFolder("standalone-ocr-transactions")
        val diagnosticsRuns = File(root, "runs").apply { mkdirs() }
        val sampleRoot = File(root, "samples").apply { mkdirs() }
        val ocrRoot = File(root, "ocr_tests").apply { mkdirs() }

        fun sha256(bytes: ByteArray): String =
            java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }

        val sealed = File(ocrRoot, "test-1").apply { mkdirs() }
        val artifactBytes = linkedMapOf(
            "input.png" to byteArrayOf(1, 2, 3, 4),
            "events.jsonl" to """{"testId":"test-1","requestId":"ocr-1","attempt":1}""".toByteArray(),
            "result.json" to """{"status":"FAILED","failureKind":"OCR_NO_PROGRESS"}""".toByteArray(),
            "performance.json" to """{"status":"PARTIAL","missingReason":"PLUGIN_TIMINGS_UNAVAILABLE"}""".toByteArray(),
            "recovery.json" to """{"status":"FAILURE_CAPTURED","nodeTreeStatus":"NOT_APPLICABLE"}""".toByteArray(),
        )
        val files = org.json.JSONArray()
        artifactBytes.forEach { (name, bytes) ->
            File(sealed, name).writeBytes(bytes)
            files.put(org.json.JSONObject()
                .put("path", name)
                .put("sizeBytes", bytes.size)
                .put("sha256", sha256(bytes)))
        }
        File(sealed, "manifest.json").writeText(
            org.json.JSONObject()
                .put("schemaVersion", 1)
                .put("testId", "test-1")
                .put("state", "SEALED")
                .put("outcome", "FAILED")
                .put("missingReasons", org.json.JSONArray().put("PLUGIN_TIMINGS_UNAVAILABLE"))
                .put("files", files)
                .toString()
        )
        File(File(ocrRoot, "test-active").apply { mkdirs() }, "manifest.json")
            .writeText("""{"schemaVersion":1,"testId":"test-active","state":"ACTIVE"}""")

        // A sealed transaction with a same-size corrupted payload must fail
        // verification, not be exported or destructively cleaned up.
        val inputFile = File(sealed, "input.png")
        val originalInput = inputFile.readBytes()
        val corruptDestination = File(root, "corrupt.zip")
        try {
            inputFile.writeBytes(byteArrayOf(4, 3, 2, 1))
            val failure = runCatching {
                com.freedom.ui.logs.SessionSampleArchiveManager.createExportBundle(
                    archives = emptyList(),
                    diagnosticsRunsDirectory = diagnosticsRuns,
                    destination = corruptDestination,
                    includeAllDiagnostics = true,
                )
            }.exceptionOrNull()
            assertTrue(failure is IllegalStateException)
            assertTrue(failure?.message.orEmpty().contains("文件哈希校验失败"))
            assertFalse(corruptDestination.exists())
            assertTrue("corrupted evidence remains available for investigation", sealed.isDirectory)
        } finally {
            inputFile.writeBytes(originalInput)
        }

        val destination = File(root, "combined.zip")
        val receipt = com.freedom.ui.logs.SessionSampleArchiveManager.createExportBundle(
            archives = emptyList(),
            diagnosticsRunsDirectory = diagnosticsRuns,
            destination = destination,
            includeAllDiagnostics = true,
        )
        assertTrue(receipt.sources.any {
            it.kind == com.freedom.ui.logs.SessionSampleArchiveManager.SourceKind.OCR_TEST &&
                it.runId == "test-1"
        })
        java.util.zip.ZipFile(destination).use { zip ->
            val input = requireNotNull(zip.getEntry("ocr_tests/test-1/input.png"))
            assertEquals(4L, input.size)
            val failure = requireNotNull(zip.getEntry("ocr_tests/test-1/result.json"))
            assertTrue(zip.getInputStream(failure).bufferedReader().use { it.readText() }.contains("OCR_NO_PROGRESS"))
            assertNull(zip.getEntry("ocr_tests/test-active/manifest.json"))
            val manifest = zip.getInputStream(requireNotNull(zip.getEntry("EXPORT-MANIFEST.txt")))
                .bufferedReader().use { it.readText() }
            assertTrue(manifest.contains("OCR 测试=test-1"))
            assertTrue(manifest.contains("活动或未封存事务未打包"))
        }

        var rejectedTamperedZip = false
        try {
            com.freedom.ui.logs.SessionSampleArchiveManager.cleanupAfterVerifiedExport(
                receipt = receipt,
                savedZip = java.io.ByteArrayInputStream("not the exported archive".toByteArray()),
                sampleRoot = sampleRoot,
                diagnosticsRunsDirectory = diagnosticsRuns,
                withSealedHistory = { copy -> copy(emptySet()) },
            )
        } catch (_: IllegalStateException) {
            rejectedTamperedZip = true
        }
        assertTrue(rejectedTamperedZip)
        assertTrue("tampered external copy must preserve original OCR evidence", sealed.isDirectory)

        val cleanup = com.freedom.ui.logs.SessionSampleArchiveManager.cleanupAfterVerifiedExport(
            receipt = receipt,
            savedZip = destination.inputStream(),
            sampleRoot = sampleRoot,
            diagnosticsRunsDirectory = diagnosticsRuns,
            withSealedHistory = { copy -> copy(emptySet()) },
        )
        assertEquals(1, cleanup.deleted)
        assertFalse(sealed.exists())
        assertTrue("unsealed OCR transaction remains untouched",
            File(ocrRoot, "test-active").isDirectory)
    }

    @Test fun stablePluginSignalsMapToExactFailureKinds() {
        val signals = mapOf(
            OcrPluginContract.INFERENCE_TIMEOUT_SIGNAL to OcrPluginFailureKind.OCR_TIMEOUT,
            OcrPluginContract.INFERENCE_TOTAL_TIMEOUT_SIGNAL to OcrPluginFailureKind.OCR_TOTAL_BUDGET_EXHAUSTED,
            OcrPluginContract.INFERENCE_NO_PROGRESS_SIGNAL to OcrPluginFailureKind.OCR_NO_PROGRESS,
            OcrPluginContract.HOST_REQUEST_TIMEOUT_SIGNAL to OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT,
            OcrPluginContract.NATIVE_EXIT_TIMEOUT_SIGNAL to OcrPluginFailureKind.OCR_NATIVE_EXIT_TIMEOUT,
            OcrPluginContract.NATIVE_CLEANUP_FAILURE_SIGNAL to OcrPluginFailureKind.OCR_CLEANUP_FAILED,
            OcrPluginContract.COLD_LOAD_TIMEOUT_SIGNAL to OcrPluginFailureKind.OCR_COLD_LOAD_TIMEOUT,
            OcrPluginContract.WATCHDOG_FAILURE_SIGNAL to OcrPluginFailureKind.OCR_WATCHDOG_FAILED,
            OcrPluginContract.INPUT_INVALID_SIGNAL to OcrPluginFailureKind.OCR_INPUT_INVALID,
        )
        signals.forEach { (signal, kind) ->
            assertEquals(kind, ocrPluginFailureKindFromSignal(IllegalStateException(signal)))
        }
        assertNull(ocrPluginFailureKindFromSignal(IllegalStateException("unrecognized plugin signal")))
    }

    @Test fun recoveryDecisionDoesNotReplayUnknownFailuresAndSeparatesControlOutcomes() {
        assertEquals(OcrRecoveryAction.RETRY_CURRENT_REQUEST,
            OcrPluginFailureKind.REMOTE_CALL_FAILED.recoveryAction())
        assertEquals(OcrRecoveryAction.REACQUIRE_FRESH_OBSERVATION,
            OcrPluginFailureKind.UNKNOWN.recoveryAction())
        assertEquals(OcrRecoveryAction.CANCELLED,
            OcrPluginFailureKind.REQUEST_CANCELLED.recoveryAction())
        assertEquals(OcrRecoveryAction.INVALIDATED,
            OcrPluginFailureKind.REQUEST_INVALIDATED.recoveryAction())
        assertEquals(OcrRecoveryAction.DEFER_BUSY,
            OcrPluginFailureKind.BUSY_DEFERRED.recoveryAction())
        for (kind in listOf(
            OcrPluginFailureKind.BIND_REJECTED,
            OcrPluginFailureKind.BIND_TIMEOUT,
            OcrPluginFailureKind.BINDER_DIED,
            OcrPluginFailureKind.SERVICE_DISCONNECTED,
            OcrPluginFailureKind.OCR_TOTAL_BUDGET_EXHAUSTED,
            OcrPluginFailureKind.OCR_NO_PROGRESS,
            OcrPluginFailureKind.OCR_NATIVE_EXIT_TIMEOUT,
            OcrPluginFailureKind.OCR_CLEANUP_FAILED,
            OcrPluginFailureKind.OCR_COLD_LOAD_TIMEOUT,
            OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT,
            OcrPluginFailureKind.OCR_WATCHDOG_FAILED,
        )) {
            assertEquals(kind.name, OcrRecoveryAction.REACQUIRE_FRESH_OBSERVATION, kind.recoveryAction())
            assertTrue(kind.name, kind.requiresFreshOcrObservation())
        }
    }

    @Test fun batchDispositionDistinguishesEmptyFailureCancellationInvalidationAndDeferral() {
        assertEquals(MomoChatOcrDisposition.EMPTY_RESULT,
            MomoChatOcrResult(emptyMap(), 1, 1, emptyResult = true).disposition)
        assertEquals(MomoChatOcrDisposition.FAILED,
            MomoChatOcrResult(emptyMap(), 1, 1,
                failureKind = OcrPluginFailureKind.OCR_CLEANUP_FAILED).disposition)
        assertEquals(MomoChatOcrDisposition.CANCELLED,
            MomoChatOcrResult(emptyMap(), 0, 0,
                failureKind = OcrPluginFailureKind.REQUEST_CANCELLED).disposition)
        assertEquals(MomoChatOcrDisposition.INVALIDATED,
            MomoChatOcrResult(emptyMap(), 0, 0, invalidated = true,
                failureKind = OcrPluginFailureKind.REQUEST_INVALIDATED).disposition)
        assertEquals(MomoChatOcrDisposition.BUSY_DEFERRED,
            MomoChatOcrResult(emptyMap(), 0, 0, admissionDeferred = true,
                failureKind = OcrPluginFailureKind.BUSY_DEFERRED).disposition)
        val timeout = MomoChatOcrResult.hostBatchTimeout(3)
        assertEquals(MomoChatOcrDisposition.RETRYABLE_FAILURE, timeout.disposition)
        assertTrue(timeout.retryableFailure)
        assertEquals(OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT, timeout.failureKind)
    }

    @Test fun diagnosticPipeLossNeverMasqueradesAsCompletePluginEvidence() {
        val records = mutableListOf<Pair<com.freedom.core.logging.RunLogLevel, String>>()
        val drain = OcrPluginDiagnosticDrain { level, message -> records += level to message }
        val start = requireNotNull(
            org.autojs.plugin.paddle.ocr.api.OcrPluginDiagnosticWire.encode(
                "INFO", 10L, "OCR_NATIVE_RUN requestId=ocr-78;model=recognition;phase=START"
            )
        ).toString(Charsets.UTF_8).trimEnd('\n')
        drain.read(sequenceOf(start, "truncated frame"))
        drain.finish(false)
        assertEquals(1, drain.received)
        assertTrue(records.first().second.contains("phase=START"))
        assertEquals(com.freedom.core.logging.RunLogLevel.WARN, records.last().first)
        assertTrue(records.last().second.contains("status=EOF_WITHOUT_PLUGIN_END"))
        assertTrue(records.last().second.contains("rejected=1"))
        assertTrue(records.last().second.contains("pluginEndSeen=false"))
        assertFalse(records.any { it.second.contains("status=PLUGIN_END") })
    }


    @Test fun positiveMessageOwnershipDoesNotDependOnPresentationSubtype() {
        fun node(id: String, type: String, path: List<Int>, vararg ancestors: String) =
            MomoChatMessageLayoutNodeEvidence(id, type, path, ancestors.toList() + id)
        val root = node("message_root", "RelativeLayout", emptyList())
        val avatar = node("message_iv_avatar_container", "RelativeLayout", listOf(0), "message_root")
        val content = node("message_content_layout", "RelativeLayout", listOf(1), "message_root")
        val direction = node("message_layout_rightcontainer", "RelativeLayout", listOf(1, 0),
            "message_root", "message_content_layout")
        val container = node("message_layout_messagecontainer", "LinearLayout", listOf(1, 0, 0),
            "message_root", "message_content_layout", "message_layout_rightcontainer")
        val shell = listOf(root, avatar, content, direction, container)
        val ancestors = container.viewIdTrail.toTypedArray()
        val body = node("message_tv_layouttextview", "View", listOf(1, 0, 0, 0), *ancestors)
        val messageBounds = ScreenRect(0, 100, 720, 200)
        val extraBounds = ScreenRect(0, 200, 720, 400)
        val message = MomoChatRowCandidatePolicy.classifyCollectedRow(
            0, messageBounds, shell + body, listOf(body), true, rowFullyVisible = true)
        assertEquals(ChatMessageRowKind.CHAT_MESSAGE, message.kind)
        assertEquals(ChatMessageRowReason.FORMAL_MESSAGE_BODY, message.reason)
        assertEquals(ChatMessageDirection.INCOMING, message.direction)

        // Same message chrome, two unrelated payload shapes. Neither needs a renderer allowlist.
        val extra = node("content_layout", "LinearLayout", listOf(1, 0, 0, 0), *ancestors)
        val title = node("content_tv_title", "TextView", listOf(1, 0, 0, 0, 0),
            *extra.viewIdTrail.toTypedArray())
        val actions = node("content_action_list", "LinearLayout", listOf(1, 0, 0, 0, 1),
            *extra.viewIdTrail.toTypedArray())
        val button = node("actionlist_tv_action_0", "TextView", listOf(1, 0, 0, 0, 1, 0),
            *actions.viewIdTrail.toTypedArray())
        val card = shell + listOf(extra, title, actions, button)
        val novel = shell + node("new_platform_surface", "WebView", listOf(1, 0, 0, 0), *ancestors)
        fun classify(nodes: List<MomoChatMessageLayoutNodeEvidence>, complete: Boolean = true,
                     fullyVisible: Boolean = true) =
            MomoChatRowCandidatePolicy.classifyCollectedRow(1, extraBounds, nodes, emptyList(),
                complete, rowFullyVisible = fullyVisible)
        for (nodes in listOf(card, novel)) {
            val auxiliary = classify(nodes)
            assertEquals(ChatMessageRowKind.NON_MESSAGE, auxiliary.kind)
            assertEquals(ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP, auxiliary.reason)
            assertNull(auxiliary.direction)
            assertEquals(messageBounds, ChatMessageBatch.resolveCompleteEffectiveTail(
                listOf(message, auxiliary), 1, mapOf(0 to messageBounds),
                ScreenRect(0, 0, 720, 600), true))
        }

        // A known body with missing visibility/ownership is not an auxiliary row.
        val media = node("message_image", "ImageView", listOf(1, 0, 0, 0), *ancestors)
        for (nodes in listOf(shell + body, shell + media)) {
            val unresolved = classify(nodes)
            assertEquals(ChatMessageRowKind.UNKNOWN, unresolved.kind)
            assertNull(ChatMessageBatch.resolveCompleteEffectiveTail(
                listOf(message, unresolved), 1, mapOf(0 to messageBounds),
                ScreenRect(0, 0, 720, 600), true))
        }
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(card, complete = false).kind)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(card, fullyVisible = false).kind)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(card - actions).kind)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(card + title).kind)

        // Missing body resource ID: a single non-interactive leaf in the exact
        // established payload branch and a same-root avatar are positive evidence.
        val fallback = node("", "TextView", listOf(1, 0, 0, 0), *ancestors)
        val fallbackShell = shell.dropLast(1) + container.copy(childCount = 1)
        val fallbackNodes = fallbackShell + fallback
        assertTrue(MomoChatTextContainerPolicy.isSupplementalBody(fallback, fallbackNodes))
        val supplemental = MomoChatRowCandidatePolicy.classifyCollectedRow(
            1, extraBounds, fallbackNodes, emptyList(), true, rowFullyVisible = true,
            ocrFallbackBodies = listOf(fallback))
        assertEquals(ChatMessageRowReason.OCR_SUPPLEMENTAL_TEXT_BODY, supplemental.reason)
        assertEquals(ChatMessageDirection.INCOMING, supplemental.direction)
        assertFalse(MomoChatTextContainerPolicy.isSupplementalBody(title, card))
        val control = fallback.copy(clickable = true)
        assertFalse(MomoChatTextContainerPolicy.isSupplementalBody(control, fallbackShell + control))
        assertFalse(MomoChatTextContainerPolicy.isSupplementalBody(fallback, fallbackNodes - avatar))
        assertFalse(MomoChatTextContainerPolicy.isSupplementalBody(fallback, fallbackNodes +
            node("another_surface", "View", listOf(1, 0, 0, 1), *ancestors)))
    }

    @Test fun confirmedBodyTextIsNotAUiLabelEvenWhenTheWordsMatch() {
        val list = ScreenRect(0, 0, 720, 600)
        val row = ScreenRect(0, 100, 720, 200)
        val body = ScreenRect(140, 120, 340, 170)
        val avatar = ScreenRect(20, 110, 95, 185)
        val target = ChatMessageOcrTarget(0, row, body, body, avatar,
            explicitDirectionHint = ChatMessageDirection.INCOMING,
            explicitDirectionEvidence = DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
            bodyOwnershipConfirmed = true)
        val parser = ChatMessageParser()
        for (text in listOf("图片", "发送", "你可以发语音吗", "我已经关注你了", "12:30", "你们已经成为好友")) {
            assertFalse(MomoChatMessageTextEvidencePolicy.isIgnoredStructuralText(
                text, "message_tv_layouttextview", formalBody = true))
            val direct = ChatMessageCandidate(0, row, body, list, text, typeHint = ChatMessageType.TEXT,
                explicitDirectionHint = ChatMessageDirection.INCOMING,
                explicitDirectionEvidence = DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
                bodyOwnershipConfirmed = true)
            assertEquals(text, parser.parse(listOf(direct)).single().content)
            val recognized = MomoChatOcrCandidateMapper.parse(
                listOf(target), mapOf(0 to text), list, parser, 10).single()
            assertEquals(text, recognized.content)
            assertEquals(ChatMessageType.TEXT, recognized.type)
            assertEquals(ChatMessageDirection.INCOMING, recognized.direction)
        }
        assertTrue(MomoChatOcrCandidateMapper.parse(
            listOf(target.copy(classificationOnly = true)), mapOf(0 to "图片"), list, parser, 10).isEmpty())
        assertTrue(MomoChatOcrCandidateMapper.parse(
            listOf(target.copy(bodyOwnershipConfirmed = false)), mapOf(0 to "发送"), list, parser, 10).isEmpty())
        val explicitSystem = ChatMessageCandidate(0, row, body, list, "你们已经成为好友",
            typeHint = ChatMessageType.SYSTEM, isSystemMessage = true, bodyOwnershipConfirmed = true)
        assertEquals(ChatMessageType.SYSTEM, parser.parse(listOf(explicitSystem)).single().type)
    }

    // Synthetic neutral strokes and their RGB antialiasing on an independently measured
    // surface. No real chat text, screenshots, identifiers or device-specific coordinates.
    private fun syntheticInkCrop(width: Int, height: Int, surface: Int): IntArray {
        val ink = 0xff3b3b3b.toInt()
        val pixels = IntArray(width * height) { surface }
        fun blend(surfacePart: Int): Int {
            fun channel(shift: Int): Int {
                val a = (surface ushr shift) and 0xff
                val b = (ink ushr shift) and 0xff
                return (a * surfacePart + b * (10 - surfacePart) + 5) / 10
            }
            return (0xff shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
        }
        // An enclosed surface-colored island and AA edge formerly look like a compact glyph.
        for (y in 14..33) for (x in 10..29) {
            val edge = minOf(x - 10, 29 - x, y - 14, 33 - y)
            pixels[y * width + x] = when (edge) {
                0 -> blend(5)
                1, 2 -> ink
                3 -> blend(9)
                else -> surface
            }
        }
        return pixels
    }

    @Test fun measuredSurfaceAndInkDoNotErasePositivelyRecognizedText() {
        val samples = listOf(Triple(96, 59, 0xffffe9be.toInt()),
            Triple(192, 59, 0xff9fe7ff.toInt()), Triple(425, 99, 0xffffcb78.toInt()))
        for ((width, height, surface) in samples) {
            val pixels = syntheticInkCrop(width, height, surface)
            val regions = MomoOcrVisualSymbolGuard.detectColorRegions(width, height) { x, y ->
                pixels[y * width + x]
            }
            assertTrue("measured surface and ink are not visual glyph evidence", regions.isEmpty())
            val text = "测试文字"
            val line = OcrVisualLine(text, OcrVisualRect(6, 10, width - 6, height - 10), emptyList())
            val reconciled = MomoOcrVisualSymbolGuard.reconcileWithTokens(listOf(line), regions)
            assertEquals(text, reconciled.text)
            val projection = requireNotNull(MomoOcrTextProjector.extract(reconciled.text, reconciled.tokens))
            assertEquals(text, projection.text)
            assertEquals(OcrTextProjectionStatus.COMPLETE, projection.status)
            assertEquals(ChatMessageType.TEXT,
                MomoChatMessageTextEvidencePolicy.classifyOcrBody(reconciled.text, reconciled.tokens))

            val list = ScreenRect(0, 0, 720, 600)
            val row = ScreenRect(0, 100, 720, 120 + height)
            val body = ScreenRect(140, 110, 140 + width, 110 + height)
            val avatar = ScreenRect(20, 110, 95, 185)
            val target = ChatMessageOcrTarget(0, row, body, body, avatar,
                explicitDirectionHint = ChatMessageDirection.INCOMING,
                explicitDirectionEvidence = DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
                bodyOwnershipConfirmed = true)
            val message = MomoChatOcrCandidateMapper.parse(listOf(target),
                mapOf(0 to reconciled.text), list, ChatMessageParser(), 10,
                mapOf(0 to reconciled.tokens)).single()
            assertEquals(ChatMessageType.TEXT, message.type)
            assertEquals(text, message.content)
            assertEquals(MessageContentQuality.VERIFIED, message.contentQuality)
            assertEquals(ChatMessageDirection.INCOMING, message.direction)
            // Consume the same result through the production row merge, not just its
            // isolated text classifier. The original formal row must retain its ownership.
            val structural = ChatMessageRowClassification(0, row, ChatMessageRowKind.CHAT_MESSAGE,
                ChatMessageRowReason.FORMAL_MESSAGE_BODY, ChatMessageType.UNKNOWN,
                ChatMessageDirection.INCOMING, DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
                MessageContentQuality.UNVERIFIED)
            val merged = MomoChatRowCandidatePolicy.mergeOcrClassifications(listOf(structural),
                listOf(message), listOf(target), mapOf(0 to message.contentQuality))
            assertEquals(structural.copy(contentType = ChatMessageType.TEXT,
                contentQuality = MessageContentQuality.VERIFIED), merged.single())
            val batch = ChatMessageBatch(MessageReadStatus.SUCCESS, "synthetic-window",
                listOf(message), 1, 1, false, 1L, coordinateListBounds = list,
                ocrTargets = listOf(target), ocrAttempted = true, ocrAttemptedTargetCount = 1,
                ocrRecognizedTargetCount = 1, ocrTokensByRowIndex = mapOf(0 to reconciled.tokens),
                ocrTextProjectionsByRowIndex = mapOf(0 to projection), rowClassifications = merged,
                completeEffectiveTailRowBounds = ChatMessageBatch.resolveCompleteEffectiveTail(
                    merged, 0, mapOf(0 to row), list, true))
            assertTrue(batch.hasCompleteEffectiveTail(message))
            assertTrue(batch.hasCompleteEffectiveMessageSequence())
            assertEquals(listOf(message), batch.aiInputMessages)
        }
    }

    @Test fun unexplainedChromaticForegroundStillBlocksHallucinatedOcrText() {
        val width = 96
        val height = 59
        for (surface in listOf(0xffffffff.toInt(), 0xffffe9be.toInt(), 0xff9fe7ff.toInt())) {
            val pixels = syntheticInkCrop(width, height, surface)
            for (y in 15..38) for (x in 44..67) pixels[y * width + x] = 0xffe02864.toInt()
            val regions = MomoOcrVisualSymbolGuard.detectColorRegions(width, height) { x, y ->
                pixels[y * width + x]
            }
            assertTrue(regions.contains(OcrVisualRect(44, 15, 68, 39)))
            for (falseText in listOf("86", "ββ")) {
                val line = OcrVisualLine(falseText, OcrVisualRect(42, 13, 70, 41), emptyList())
                val reconciled = MomoOcrVisualSymbolGuard.reconcileWithTokens(listOf(line), regions)
                assertNull(MomoOcrTextProjector.extract(reconciled.text, reconciled.tokens))
                assertEquals(ChatMessageType.UNKNOWN,
                    MomoChatMessageTextEvidencePolicy.classifyOcrBody(reconciled.text, reconciled.tokens))
                val list = ScreenRect(0, 0, 720, 600)
                val row = ScreenRect(0, 100, 720, 200)
                val body = ScreenRect(140, 110, 140 + width, 110 + height)
                val target = ChatMessageOcrTarget(0, row, body, body, ScreenRect(20, 110, 95, 185),
                    explicitDirectionHint = ChatMessageDirection.INCOMING,
                    explicitDirectionEvidence = DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
                    bodyOwnershipConfirmed = true)
                val message = MomoChatOcrCandidateMapper.parse(listOf(target),
                    mapOf(0 to reconciled.text), list, ChatMessageParser(), 10,
                    mapOf(0 to reconciled.tokens)).single()
                val structural = ChatMessageRowClassification(0, row, ChatMessageRowKind.CHAT_MESSAGE,
                    ChatMessageRowReason.FORMAL_MESSAGE_BODY, ChatMessageType.UNKNOWN,
                    ChatMessageDirection.INCOMING, DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
                    MessageContentQuality.UNVERIFIED)
                val merged = MomoChatRowCandidatePolicy.mergeOcrClassifications(listOf(structural),
                    listOf(message), listOf(target), mapOf(0 to message.contentQuality))
                assertEquals(ChatMessageType.UNKNOWN, merged.single().contentType)
                assertEquals(ChatMessageRowKind.CHAT_MESSAGE, merged.single().kind)
                assertEquals(MessageContentQuality.AMBIGUOUS, merged.single().contentQuality)
                assertNull(message.content)
                assertFalse(message.isAiInputEligible)
            }
            assertEquals(MomoOcrVisualSymbolGuard.UNKNOWN_VISUAL_SYMBOL,
                MomoOcrVisualSymbolGuard.reconcileWithTokens(emptyList(), regions).text)
        }
    }

    @Test fun independentTextLineSurvivesWhileVisualLineRemainsUnverified() {
        val width = 96
        val height = 99
        val pixels = syntheticInkCrop(width, height, 0xffffe9be.toInt())
        for (y in 60..80) for (x in 44..67) pixels[y * width + x] = 0xffe02864.toInt()
        val regions = MomoOcrVisualSymbolGuard.detectColorRegions(width, height) { x, y ->
            pixels[y * width + x]
        }
        val reconciled = MomoOcrVisualSymbolGuard.reconcileWithTokens(listOf(
            OcrVisualLine("测试文字", OcrVisualRect(6, 10, 90, 40), emptyList()),
            OcrVisualLine("86", OcrVisualRect(42, 55, 70, 85), emptyList())), regions)
        val projection = requireNotNull(MomoOcrTextProjector.extract(reconciled.text, reconciled.tokens))
        assertEquals("测试文字", projection.text)
        assertEquals(OcrTextProjectionStatus.PARTIAL, projection.status)
        assertEquals(listOf(0), projection.includedLineIndices)
        assertEquals(listOf(1), projection.excludedLineIndices)
        assertEquals(ChatMessageType.TEXT,
            MomoChatMessageTextEvidencePolicy.classifyOcrBody(reconciled.text, reconciled.tokens))
    }

    @Test fun ocrRegionalRecognitionPreservesTextBearingGlyphWithoutRequiringWholeLineEquality() {
        val line = OcrVisualRect(8, 10, 90, 60)
        val region = OcrVisualRect(10, 15, 46, 55)
        val reconciled = MomoOcrVisualSymbolGuard.reconcileWithTokens(
            listOf(OcrVisualLine("月嘛", line, emptyList())), listOf(region))
        assertNull(MomoOcrTextProjector.extract(reconciled.text, reconciled.tokens))
        val proof = com.freedom.features.aireply.domain.message.OcrRegionalTextEvidence(
            99, 75, 0.94f,
            com.freedom.features.aireply.domain.message.OcrIsolatedTextEvidence(
                com.freedom.features.aireply.domain.message.OcrContentRect(0, 0, 48, 75),
                com.freedom.features.aireply.domain.message.OcrContentRect(10, 15, 46, 55), "月", 0.95f),
            com.freedom.features.aireply.domain.message.OcrIsolatedTextEvidence(
                com.freedom.features.aireply.domain.message.OcrContentRect(48, 0, 99, 75),
                com.freedom.features.aireply.domain.message.OcrContentRect(52, 15, 88, 55), "吗", 0.96f))
        fun withProof(p: com.freedom.features.aireply.domain.message.OcrRegionalTextEvidence) =
            reconciled.tokens.map { token ->
                if (token.kind == com.freedom.features.aireply.domain.message.OcrContentKind.PLACEHOLDER)
                    token.copy(regionalTextEvidence = p) else token
            }
        val verified = withProof(proof)
        val projection = requireNotNull(MomoOcrTextProjector.extract(reconciled.text, verified))
        assertEquals("月吗", projection.text)
        assertEquals(OcrTextProjectionStatus.PARTIAL, projection.status)
        assertEquals(ChatMessageType.TEXT,
            MomoChatMessageTextEvidencePolicy.classifyOcrBody(reconciled.text, verified))
        assertEquals(MessageContentQuality.AMBIGUOUS,
            com.freedom.adapters.social.momo.MomoOcrQualityPolicy.classify(reconciled.text))
        for (bad in listOf(proof.copy(wholeLineConfidence = 0.79f),
            proof.copy(visualRead = proof.visualRead.copy(confidence = 0.79f)),
            proof.copy(plainRead = proof.plainRead.copy(confidence = 0.79f)),
            proof.copy(visualRead = proof.visualRead.copy(recognizedText = "日")),
            proof.copy(plainRead = proof.plainRead.copy(recognizedBounds =
                com.freedom.features.aireply.domain.message.OcrContentRect(42, 15, 88, 55))))) {
            assertNull(MomoOcrTextProjector.extract(reconciled.text, withProof(bad)))
        }
        val explicit = MomoOcrVisualSymbolGuard.reconcileWithTokens(
            listOf(OcrVisualLine("🏠🈷️吗", line, emptyList())), emptyList())
        assertEquals("🏠🈷️吗", explicit.text)
        assertEquals("月吗", MomoOcrTextProjector.extract(explicit.text, explicit.tokens)?.text)
        assertEquals("VS無", com.freedom.features.aireply.domain.message.OcrTextProjection
            .normalizeRecognizedTextSymbols("🆚🈚️"))
    }

    @Test fun absentSurfaceOrInkEvidenceNeverGrantsTheNormalization() {
        val width = 96
        val height = 59
        val surface = 0xffffe9be.toInt()
        val solid = IntArray(width * height) { surface }
        val brokenEdge = syntheticInkCrop(width, height, surface).also { it[0] = 0xffffffff.toInt() }
        for (pixels in listOf(solid, brokenEdge)) {
            val regions = MomoOcrVisualSymbolGuard.detectColorRegions(width, height) { x, y ->
                pixels[y * width + x]
            }
            assertTrue(regions.isNotEmpty())
            val line = OcrVisualLine("86", OcrVisualRect(6, 10, 90, 49), emptyList())
            val reconciled = MomoOcrVisualSymbolGuard.reconcileWithTokens(listOf(line), regions)
            assertNull(MomoOcrTextProjector.extract(reconciled.text, reconciled.tokens))
        }
    }
}
