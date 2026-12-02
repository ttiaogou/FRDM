package com.freedom.ocr

import com.freedom.data.OcrReviewStore
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import com.freedom.core.accessibility.api.ScreenRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import com.freedom.adapters.social.momo.*
import com.freedom.features.aireply.domain.message.MessageContentQuality
import com.freedom.features.aireply.domain.message.OcrContentRect
import com.freedom.features.aireply.domain.message.OcrContentKind
import com.freedom.features.aireply.domain.message.OcrIsolatedTextEvidence
import com.freedom.features.aireply.domain.message.OcrTextProjection
import com.freedom.features.aireply.domain.message.OcrTextProjectionStatus
import org.junit.Assert.assertTrue
import com.freedom.features.aireply.application.message.ChatMessageParser
import com.freedom.features.aireply.domain.message.*
import org.junit.Assert.assertNotNull
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Assert.assertFalse
import org.autojs.plugin.common.api.PluginInfo
import org.autojs.plugin.paddle.ocr.api.OcrPluginContract
import org.autojs.plugin.paddle.ocr.api.OcrPerformanceDiagnostics
import org.autojs.plugin.paddle.ocr.api.OcrPluginDiagnosticWire
import org.autojs.plugin.paddle.ocr.api.OcrSlowCallObservation
import com.freedom.core.logging.RunLogLevel

class OcrProtectionTest {

    // Historical B07 cases: original independent assertions retained.
    @Test
    fun recordsTheCompleteSuccessfulOcrLifecycleInOrder() {
        var now = 100L
        val transitions = mutableListOf<OcrLifecycleTransition>()
        val machine = OcrLifecycleStateMachine({ now }) { transitions += it }

        assertTrue(machine.transition(OcrLifecycleState.DISCOVERING, "request-1", reason = "discover"))
        now += 10
        assertTrue(machine.transition(OcrLifecycleState.BINDING, "request-1", reason = "bind"))
        now += 10
        assertTrue(machine.transition(OcrLifecycleState.SERVICE_READY, "request-1", packageName = "com.freedom.ocr.plugin", reason = "ready"))
        now += 10
        assertTrue(machine.transition(OcrLifecycleState.OCR_RUNNING, "request-1", packageName = "com.freedom.ocr.plugin", reason = "detect"))
        now += 10
        assertTrue(machine.transition(OcrLifecycleState.OCR_SUCCESS, "request-1", packageName = "com.freedom.ocr.plugin", reason = "result"))

        assertEquals(
            listOf(
                OcrLifecycleState.DISCOVERING,
                OcrLifecycleState.BINDING,
                OcrLifecycleState.SERVICE_READY,
                OcrLifecycleState.OCR_RUNNING,
                OcrLifecycleState.OCR_SUCCESS,
            ),
            transitions.map { it.current },
        )
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), transitions.map { it.sequence })
        assertEquals(listOf(100L, 110L, 120L, 130L, 140L), transitions.map { it.atElapsedRealtimeMs })
        assertEquals("com.freedom.ocr.plugin", transitions.last().packageName)
        assertEquals(OcrLifecycleState.OCR_SUCCESS, machine.current())
    }

    @Test
    fun timeoutCanEndARequestThatIsStillBinding() {
        val machine = OcrLifecycleStateMachine()
        machine.transition(OcrLifecycleState.DISCOVERING, "request-bind-timeout", reason = "discover")
        machine.transition(OcrLifecycleState.BINDING, "request-bind-timeout", reason = "bind")
        assertTrue(machine.transition(OcrLifecycleState.OCR_TIMEOUT, "request-bind-timeout", reason = "batch timeout"))
        assertFalse(machine.transition(OcrLifecycleState.SERVICE_READY, "request-bind-timeout", reason = "late bind"))
        assertEquals(OcrLifecycleState.OCR_TIMEOUT, machine.current())
    }

    @Test
    fun imageTransferFailureHasItsOwnTerminalState() {
        val machine = OcrLifecycleStateMachine()
        machine.transition(OcrLifecycleState.DISCOVERING, "request-image", reason = "discover")
        machine.transition(OcrLifecycleState.BINDING, "request-image", reason = "bind")
        machine.transition(OcrLifecycleState.SERVICE_READY, "request-image", reason = "ready")
        machine.transition(OcrLifecycleState.OCR_RUNNING, "request-image", reason = "detect")
        assertTrue(machine.transition(OcrLifecycleState.OCR_IMAGE_TRANSFER_FAILED, "request-image", reason = "pipe failed"))
        assertEquals(OcrLifecycleState.OCR_IMAGE_TRANSFER_FAILED, machine.current())
        assertFalse(OcrPluginFailureKind.IMAGE_TRANSFER_FAILED.isRetryable())
    }

    @Test
    fun retainedServiceCanServeMultipleSequentialOcrRequests() {
        val machine = OcrLifecycleStateMachine()
        machine.transition(OcrLifecycleState.DISCOVERING, "preflight", reason = "discover")
        machine.transition(OcrLifecycleState.BINDING, "preflight", reason = "bind")
        machine.transition(OcrLifecycleState.SERVICE_READY, "preflight", reason = "verified")
        machine.transition(OcrLifecycleState.OCR_RUNNING, "ocr-1", reason = "first detect")
        assertTrue(machine.transition(OcrLifecycleState.OCR_SUCCESS, "ocr-1", reason = "first result"))
        assertTrue(machine.transition(OcrLifecycleState.SERVICE_READY, "ocr-2", reason = "reuse retained binder"))
        assertTrue(machine.transition(OcrLifecycleState.OCR_RUNNING, "ocr-2", reason = "second detect"))
        assertTrue(machine.transition(OcrLifecycleState.OCR_SUCCESS, "ocr-2", reason = "second result"))
    }

    @Test
    fun imagePipelineFailureIsNotRetryableAsAPluginBindFailure() {
        assertEquals(
            OcrLifecycleState.OCR_IMAGE_TRANSFER_FAILED,
            OcrPluginFailureKind.IMAGE_TRANSFER_FAILED.toLifecycleState(),
        )
        assertFalse(OcrPluginFailureKind.IMAGE_TRANSFER_FAILED.isRetryable())
    }

    @Test
    fun failureKindsMapToStableUiStatesAndRetryPolicy() {
        assertEquals(OcrLifecycleState.PLUGIN_NOT_INSTALLED, OcrPluginFailureKind.PLUGIN_NOT_INSTALLED.toLifecycleState())
        assertEquals(OcrLifecycleState.PERMISSION_DENIED, OcrPluginFailureKind.PERMISSION_DENIED.toLifecycleState())
        assertEquals(OcrLifecycleState.BIND_FAILED, OcrPluginFailureKind.BIND_REJECTED.toLifecycleState())
        assertEquals(OcrLifecycleState.OCR_TIMEOUT, OcrPluginFailureKind.OCR_TIMEOUT.toLifecycleState())
        assertTrue(OcrPluginFailureKind.BIND_REJECTED.isRetryable())
        assertTrue(OcrPluginFailureKind.BIND_TIMEOUT.isRetryable())
        assertFalse(OcrPluginFailureKind.PERMISSION_DENIED.isRetryable())
        assertFalse(OcrPluginFailureKind.PLUGIN_DISABLED.isRetryable())
        assertFalse(OcrPluginFailureKind.IMAGE_TRANSFER_FAILED.isRetryable())
    }

    @Test
    fun rejectsNewBatchUntilTheOriginalWorkerActuallyReleasesItsLease() {
        val gate = OcrBatchAdmissionGate()
        val active = gate.tryAcquire()

        assertNotNull(active)
        assertNull(gate.tryAcquire())

        active!!.close()
        assertNotNull(gate.tryAcquire())
    }

    @org.junit.Test
    fun lostReadCannotResumeOldScreenshotEvenWhenPageReturns() {
        var current = true
        var calls = 0
        val admission = retainOcrReadValidity { calls++; current }
        org.junit.Assert.assertTrue(admission())
        current = false
        org.junit.Assert.assertFalse(admission())
        current = true
        org.junit.Assert.assertFalse(admission())
        org.junit.Assert.assertEquals(2, calls)
    }

    @org.junit.Test
    fun failedWindowCheckRetiresReadRatherThanAllowingFurtherRequests() {
        val admission = retainOcrReadValidity { error("window unavailable") }
        org.junit.Assert.assertFalse(admission())
        org.junit.Assert.assertFalse(admission())
    }

    @Test
    fun nonEmptyOcrTextIsAdmittedForModelInput() {
        assertEquals(MessageContentQuality.VERIFIED, MomoOcrQualityPolicy.classify("睡不着呀"))
    }

    @Test
    fun ordinarySingleEngineTextDoesNotRequireIndependentOcrProof() {
        assertEquals(MessageContentQuality.VERIFIED, MomoOcrQualityPolicy.classify("你好，晚上好"))
    }

    @Test
    fun recognizedTextWithVisualMarkerIsAmbiguous() {
        assertEquals(
            MessageContentQuality.AMBIGUOUS,
            MomoOcrQualityPolicy.classify("在吗${MomoOcrVisualSymbolGuard.UNKNOWN_VISUAL_SYMBOL}")
        )
    }

    @Test
    fun recognizedTextWithPunctuationMarkerIsAmbiguous() {
        assertEquals(
            MessageContentQuality.AMBIGUOUS,
            MomoOcrQualityPolicy.classify("你好${MomoOcrVisualSymbolGuard.UNCERTAIN_TEXT_SYMBOL}")
        )
    }

    @Test
    fun symbolOnlyRecognizedTextIsAmbiguous() {
        assertEquals(MessageContentQuality.AMBIGUOUS, MomoOcrQualityPolicy.classify(")("))
    }

    @Test
    fun recognizedTextWithUncertainLineMarkerIsAmbiguous() {
        assertEquals(
            MessageContentQuality.AMBIGUOUS,
            MomoOcrQualityPolicy.classify("${MomoOcrVisualSymbolGuard.UNCERTAIN_SYMBOL_ONLY} 在吗a")
        )
    }

    @Test
    fun visualMarkersInTheMiddleOfReadableTextRemainAmbiguous() {
        val markers = listOf(
            MomoOcrVisualSymbolGuard.UNKNOWN_VISUAL_SYMBOL,
            MomoOcrVisualSymbolGuard.UNCERTAIN_TEXT_SYMBOL,
            MomoOcrVisualSymbolGuard.UNCERTAIN_SYMBOL_ONLY
        )
        markers.forEach { marker ->
            assertEquals(
                MessageContentQuality.AMBIGUOUS,
                MomoOcrQualityPolicy.classify("你好${marker}还没睡吗")
            )
        }
    }

    @Test
    fun defaultSelectionUsesUpstreamVariantBeforeRecommendedFlag() {
        data class Candidate(val packageName: String, val info: PluginInfo)
        val candidates = listOf(
            Candidate("com.example.ocr.v5-recommended", PluginInfo().apply {
                id = "recommended"
                variant = "v5"
            }),
            Candidate("com.example.ocr.v6", PluginInfo().apply { variant = "v6" }),
        )
        assertEquals(
            "com.example.ocr.v6",
            OcrPluginSelection.selectDefault(
                candidates,
                { it.info },
                { it.packageName },
                recommendedDefaultOf = { it?.id == "recommended" },
            )?.packageName,
        )
    }

    @Test
    fun recommendedFlagBreaksEqualVariantTieBeforePackageName() {
        data class Candidate(val packageName: String, val info: PluginInfo)
        val candidates = listOf(
            Candidate("com.example.ocr.a", PluginInfo().apply { variant = "v6" }),
            Candidate("com.example.ocr.z", PluginInfo().apply {
                id = "recommended"
                variant = "v6"
            }),
        )
        assertEquals(
            "com.example.ocr.z",
            OcrPluginSelection.selectDefault(
                candidates,
                { it.info },
                { it.packageName },
                recommendedDefaultOf = { it?.id == "recommended" },
            )?.packageName,
        )
    }

    @Test
    fun profileNormalizationMatchesAutoJs6Conventions() {
        assertEquals("pp-ocr-v6-mobile", OcrPluginSelection.normalizeProfile(" PP_OCR V6 Mobile "))
    }

    @Test
    fun screenCropBoundsMatchPaddedBubbleClampedOcrCrop() {
        val bounds = MomoOcrCropGeometry.screenCropBounds(
            rootBounds = ScreenRect(0, 0, 720, 1_600),
            screenBounds = ScreenRect(140, 1_277, 268, 1_320),
            paddingPx = 8,
            clampTo = ScreenRect(140, 1_239, 268, 1_358)
        )

        assertEquals(ScreenRect(140, 1_269, 268, 1_328), bounds)
    }

    @Test fun exactTypedSignalIsNonRetryableTimeout() {
        assertTrue(isNativeInferenceTimeoutSignal(IllegalStateException(OcrPluginContract.INFERENCE_TIMEOUT_SIGNAL)))
        assertFalse(OcrPluginFailureKind.OCR_TIMEOUT.isRetryable())
        assertEquals(OcrLifecycleState.OCR_TIMEOUT, OcrPluginFailureKind.OCR_TIMEOUT.toLifecycleState())
    }

    @Test fun coldTimeoutIsExactAndUsesExistingFreshObservationPolicy() {
        val marker = OcrPluginContract.COLD_LOAD_TIMEOUT_SIGNAL
        assertTrue(isColdLoadTimeoutSignal(IllegalStateException(marker)))
        assertFalse(isNativeInferenceTimeoutSignal(IllegalStateException(marker)))
        assertFalse(isColdLoadTimeoutSignal(IllegalStateException("prefix $marker")))
        assertFalse(isColdLoadTimeoutSignal(IllegalArgumentException(marker)))
        assertFalse(isColdLoadTimeoutSignal(IllegalStateException(OcrPluginContract.INFERENCE_TIMEOUT_SIGNAL)))
        assertTrue(OcrPluginFailureKind.OCR_TIMEOUT.requiresFreshOcrObservation())
        assertFalse(OcrPluginFailureKind.OCR_TIMEOUT.isRetryable())
    }

    @Test fun unrelatedErrorsCannotMasqueradeAsTimeout() {
        assertFalse(isNativeInferenceTimeoutSignal(IllegalStateException("other error")))
        assertFalse(isNativeInferenceTimeoutSignal(IllegalStateException("prefix " + OcrPluginContract.INFERENCE_TIMEOUT_SIGNAL)))
        assertFalse(isNativeInferenceTimeoutSignal(IllegalArgumentException(OcrPluginContract.INFERENCE_TIMEOUT_SIGNAL)))
    }
    @Test fun engineChannelFaultsRequireFreshFrameButOrdinaryFailuresKeepExistingPolicy() {
        assertTrue(OcrPluginFailureKind.OCR_TIMEOUT.requiresFreshOcrObservation())
        assertTrue(OcrPluginFailureKind.BINDER_DIED.requiresFreshOcrObservation())
        assertTrue(OcrPluginFailureKind.SERVICE_DISCONNECTED.requiresFreshOcrObservation())
        assertFalse(OcrPluginFailureKind.UNKNOWN.requiresFreshOcrObservation())
        assertFalse(OcrPluginFailureKind.IMAGE_TRANSFER_FAILED.requiresFreshOcrObservation())
        assertFalse(OcrPluginFailureKind.BIND_TIMEOUT.requiresFreshOcrObservation())
        assertFalse(OcrPluginFailureKind.REMOTE_CALL_FAILED.requiresFreshOcrObservation())
    }

    @get:Rule val temporary = TemporaryFolder()

    @Test fun rejectsEmptyPartialOrUnrelatedSignerSets() {
        assertTrue(sameOcrSignerSet(setOf("a", "b"), setOf("b", "a")))
        assertFalse(sameOcrSignerSet(emptySet(), emptySet()))
        assertFalse(sameOcrSignerSet(setOf("a", "b"), setOf("a")))
        assertFalse(sameOcrSignerSet(setOf("a"), setOf("c")))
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

    // Behavior cases run through the production OCR guards and policy components.
    @Test
    fun mapsScreenCoordinatesToScaledScreenshotAndClampsToBubble() = CropBoundsFixture().mapsScreenCoordinatesToScaledScreenshotAndClampsToBubble()

    @Test
    fun returnsNullWhenBodyIsOutsideVisibleRoot() = CropBoundsFixture().returnsNullWhenBodyIsOutsideVisibleRoot()

    private class CropBoundsFixture {
        fun mapsScreenCoordinatesToScaledScreenshotAndClampsToBubble() {
            val mapped = MomoOcrCropGeometry.mapToBitmapRect(
                rootBounds = ScreenRect(0, 0, 720, 1_600),
                screenBounds = ScreenRect(140, 472, 455, 595),
                bitmapWidth = 1_440,
                bitmapHeight = 3_200,
                paddingPx = 8,
                clampTo = ScreenRect(140, 434, 455, 633)
            )

            assertEquals(ScreenRect(280, 928, 910, 1_206), mapped)
        }

        fun returnsNullWhenBodyIsOutsideVisibleRoot() {
            val mapped = MomoOcrCropGeometry.mapToBitmapRect(
                rootBounds = ScreenRect(0, 0, 720, 1_600),
                screenBounds = ScreenRect(100, 1_700, 300, 1_800),
                bitmapWidth = 720,
                bitmapHeight = 1_600
            )

            assertNull(mapped)
        }
    }

    @Test
    fun emptyResultIsFailed() = RecognitionQualityFixture().emptyResultIsFailed()

    @Test
    fun standaloneEmojiKeycapsAndPunctuationDoNotBecomeVerifiedText() = RecognitionQualityFixture().standaloneEmojiKeycapsAndPunctuationDoNotBecomeVerifiedText()

    @Test
    fun normalTextWithPunctuationAndNumbersStaysVerified() = RecognitionQualityFixture().normalTextWithPunctuationAndNumbersStaysVerified()

    private class RecognitionQualityFixture {
        fun emptyResultIsFailed() {
            assertEquals(MessageContentQuality.FAILED, MomoOcrQualityPolicy.classify(" \n\t"))
        }

        fun standaloneEmojiKeycapsAndPunctuationDoNotBecomeVerifiedText() {
            listOf("😊", "❤️", "1️⃣", "?!", "....").forEach { symbol ->
                assertEquals(MessageContentQuality.AMBIGUOUS, MomoOcrQualityPolicy.classify(symbol))
            }
        }

        fun normalTextWithPunctuationAndNumbersStaysVerified() {
            listOf("晚上好😊", "Hi :)", "8点见？", "666").forEach { text ->
                assertEquals(MessageContentQuality.VERIFIED, MomoOcrQualityPolicy.classify(text))
            }
        }
    }

    @Test
    fun uncertaintyWithinSameLineIsNeverStrippedToAdmitNeighborText() = TextProjectionFixture().uncertaintyWithinSameLineIsNeverStrippedToAdmitNeighborText()

    @Test
    fun independentlyRecognizedLinesSurviveASeparateUncertainVisualLine() = TextProjectionFixture().independentlyRecognizedLinesSurviveASeparateUncertainVisualLine()

    @Test
    fun edgeVisualRegionNeedsSeparateMatchingOcrEvidence() = TextProjectionFixture().edgeVisualRegionNeedsSeparateMatchingOcrEvidence()

    @Test
    fun mismatchedOrReorderedTokensMustFailClosed() = TextProjectionFixture().mismatchedOrReorderedTokensMustFailClosed()

    private class TextProjectionFixture {
        private fun line(text: String, top: Int = 0): OcrVisualLine =
            OcrVisualLine(text, OcrVisualRect(0, top, 150, top + 24), emptyList())

        fun uncertaintyWithinSameLineIsNeverStrippedToAdmitNeighborText() {
            val region = OcrVisualRect(22, 2, 44, 23)
            val rendered = MomoOcrVisualSymbolGuard.reconcileWithTokens(
                listOf(line("在吗a")), listOf(region)
            )
            assertEquals("${MomoOcrVisualSymbolGuard.UNCERTAIN_SYMBOL_ONLY} 在吗a", rendered.text)
            assertNull(MomoOcrTextProjector.extract(rendered.text, rendered.tokens))
        }

        fun edgeVisualRegionNeedsSeparateMatchingOcrEvidence() {
            val line = OcrVisualLine("哈哈，我也是，牛马生活", OcrVisualRect(0, 0, 392, 59), emptyList())
            val region = OcrVisualRect(355, 14, 391, 48)
            val rendered = MomoOcrVisualSymbolGuard.reconcileWithTokens(listOf(line), listOf(region))
            assertNull(MomoOcrTextProjector.extract(rendered.text, rendered.tokens))
            val bounds = OcrTextProjection.isolatedCropBounds(OcrContentRect(0, 0, 392, 59),
                OcrContentRect(355, 14, 391, 48), 392, 59)!!
            assertEquals(OcrContentRect(0, 0, 353, 59), bounds)
            val proof = OcrIsolatedTextEvidence(bounds, OcrContentRect(1, 16, 350, 47), line.text, 0.95f)
            val tokens = rendered.tokens.map {
                if (it.kind == OcrContentKind.TEXT) it.copy(isolatedTextEvidence = proof) else it
            }
            val projection = MomoOcrTextProjector.extract(rendered.text, tokens)!!
            assertEquals(line.text, projection.text)
            assertEquals(OcrTextProjectionStatus.PARTIAL, projection.status)
            assertEquals(MessageContentQuality.AMBIGUOUS, MomoOcrQualityPolicy.classify(rendered.text))
            assertNull(OcrTextProjection.isolatedCropBounds(OcrContentRect(0, 0, 392, 59),
                OcrContentRect(180, 14, 214, 48), 392, 59))
            assertEquals(OcrContentRect(38, 0, 392, 59),
                OcrTextProjection.isolatedCropBounds(OcrContentRect(0, 0, 392, 59),
                    OcrContentRect(0, 14, 36, 48), 392, 59))
        }

        fun independentlyRecognizedLinesSurviveASeparateUncertainVisualLine() {
            val region = OcrVisualRect(20, 42, 46, 61)
            val rendered = MomoOcrVisualSymbolGuard.reconcileWithTokens(
                listOf(line("今晚有空吗"), line("在吗a", 40), line("明天也可以", 90)),
                listOf(region)
            )
            val projection = MomoOcrTextProjector.extract(rendered.text, rendered.tokens)!!
            assertEquals("今晚有空吗\n明天也可以", projection.text)
            assertEquals(OcrTextProjectionStatus.PARTIAL, projection.status)
            assertEquals(listOf(0, 2), projection.includedLineIndices)
            assertEquals(listOf(1), projection.excludedLineIndices)
            assertEquals(MessageContentQuality.AMBIGUOUS, MomoOcrQualityPolicy.classify(rendered.text))
        }

        fun mismatchedOrReorderedTokensMustFailClosed() {
            val rendered = MomoOcrVisualSymbolGuard.reconcileWithTokens(
                listOf(line("第一行"), line("第二行", 80)), emptyList()
            )
            assertNull(MomoOcrTextProjector.extract(rendered.text + "尾部", rendered.tokens))
            assertNull(MomoOcrTextProjector.extract(rendered.text, rendered.tokens.reversed()))
            assertNull(MomoOcrTextProjector.extract(rendered.text, rendered.tokens.dropLast(1)))
        }
    }

    @Test
    fun coloredEmojiMisreadAsAsciiLetterIsReplacedByExplicitUnknownMarker() = VisualEvidenceFixture().coloredEmojiMisreadAsAsciiLetterIsReplacedByExplicitUnknownMarker()

    @Test
    fun visualSymbolWithoutCharacterGeometryMakesWholeLineUncertain() = VisualEvidenceFixture().visualSymbolWithoutCharacterGeometryMakesWholeLineUncertain()

    @Test
    fun lowConfidencePunctuationIsMarkedForReviewInsteadOfPassedAsCertain() = VisualEvidenceFixture().lowConfidencePunctuationIsMarkedForReviewInsteadOfPassedAsCertain()

    private class VisualEvidenceFixture {
        fun coloredEmojiMisreadAsAsciiLetterIsReplacedByExplicitUnknownMarker() {
            val line = OcrVisualLine(
                text = "嗨打个招呼e你这么晚也没睡",
                bounds = OcrVisualRect(0, 0, 160, 24),
                symbols = listOf(
                    OcrVisualSymbol("e", OcrVisualRect(58, 3, 70, 19), 0.91f)
                )
            )

            val result = MomoOcrVisualSymbolGuard.reconcile(
                lines = listOf(line),
                colorRegions = listOf(OcrVisualRect(57, 2, 71, 20))
            )

            assertEquals("嗨打个招呼${MomoOcrVisualSymbolGuard.UNKNOWN_VISUAL_SYMBOL}你这么晚也没睡", result)
            assertTrue(result.contains(MomoOcrVisualSymbolGuard.UNKNOWN_VISUAL_SYMBOL))
            assertTrue(!result.contains("招呼e你"))
        }

        fun lowConfidencePunctuationIsMarkedForReviewInsteadOfPassedAsCertain() {
            val line = OcrVisualLine(
                text = "你好？真的！",
                bounds = OcrVisualRect(0, 0, 100, 24),
                symbols = listOf(OcrVisualSymbol("？", OcrVisualRect(32, 2, 44, 22), 0.21f))
            )
            assertEquals(
                "你好${MomoOcrVisualSymbolGuard.UNCERTAIN_TEXT_SYMBOL}真的！",
                MomoOcrVisualSymbolGuard.reconcile(listOf(line), emptyList())
            )
        }

        fun visualSymbolWithoutCharacterGeometryMakesWholeLineUncertain() {
            val line = OcrVisualLine(
                text = "在吗a",
                bounds = OcrVisualRect(0, 0, 80, 24),
                symbols = emptyList()
            )
            assertEquals(
                "${MomoOcrVisualSymbolGuard.UNCERTAIN_SYMBOL_ONLY} 在吗a",
                MomoOcrVisualSymbolGuard.reconcile(
                    listOf(line),
                    listOf(OcrVisualRect(30, 2, 50, 22))
                )
            )
        }
    }

    @Test
    fun recognitionReuseSlotRetiresPreviousBatchAndLatePublications() = RecognitionReuseFixture().recognitionReuseSlotRetiresPreviousBatchAndLatePublications()

    @Test
    fun previousRecognitionBatchRequiresCurrentCompleteSameWindowAndBoundedAge() = RecognitionReuseFixture().previousRecognitionBatchRequiresCurrentCompleteSameWindowAndBoundedAge()

    @Test
    fun outgoingBaselineReuseRequiresConfirmedBatchAndExactPixelsAndStructure() = RecognitionReuseFixture().outgoingBaselineReuseRequiresConfirmedBatchAndExactPixelsAndStructure()

    @Test
    fun mismatchedOrMissingOcrEvidenceCannotBeUsedForPartialAdmission() = RecognitionReuseFixture().mismatchedOrMissingOcrEvidenceCannotBeUsedForPartialAdmission()

    private class RecognitionReuseFixture {
        private val listBounds = ScreenRect(0, 0, 720, 900)

        private fun target(row: Int = 3) = ChatMessageOcrTarget(
            rowIndex = row,
            rowBounds = ScreenRect(0, 200, 720, 335),
            bodyBounds = ScreenRect(140, 215, 450, 300),
            bubbleBounds = ScreenRect(125, 202, 470, 318),
            avatarBounds = ScreenRect(12, 205, 85, 280)
        )

        private fun line(text: String, top: Int = 0, symbols: List<OcrVisualSymbol> = emptyList()) =
            OcrVisualLine(text, OcrVisualRect(0, top, 200, top + 28), symbols)

        fun recognitionReuseSlotRetiresPreviousBatchAndLatePublications() {
            val slot = MomoChatMessageOcrProcessor.RecognitionReuseSlot<String>()
            val first = slot.begin()
            assertNull(first.previous)
            assertTrue(slot.publish(first, "first"))
            val second = slot.begin()
            assertEquals("first", second.previous)
            assertFalse(slot.publish(first, "stale-first"))
            // A failed/timed-out batch never publishes, and its consumed predecessor stays retired.
            val third = slot.begin()
            assertNull(third.previous)
            assertFalse(slot.publish(second, "late-second"))
            assertTrue(slot.publish(third, "third"))
            slot.invalidate()
            assertFalse(slot.publish(third, "late-third"))
            val fourth = slot.begin()
            assertNull(fourth.previous)
            slot.close()
            assertFalse(slot.publish(fourth, "after-close"))
            val afterClose = slot.begin()
            assertNull(afterClose.previous)
            assertFalse(slot.publish(afterClose, "closed"))
        }

        fun previousRecognitionBatchRequiresCurrentCompleteSameWindowAndBoundedAge() {
            val session = "momo|1|13|conversation=42"
            val batch = ChatMessageBatch(MessageReadStatus.SUCCESS, session, emptyList(), 1, 1, false,
                61_000L, ocrTargets = listOf(target()))
            fun eligible(current: ChatMessageBatch, previousSession: String = session, previousAt: Long = 1_000L) =
                MomoChatMessageOcrProcessor.canReusePreviousRecognitionBatch(current, previousSession, previousAt)
            assertTrue(eligible(batch))
            assertFalse(eligible(batch.copy(capturedAtMillis = 61_001L)))
            assertFalse(eligible(batch.copy(capturedAtMillis = 999L)))
            assertFalse(eligible(batch, previousSession = "momo|1|14|conversation=42"))
            assertFalse(eligible(batch, previousSession = "momo|1|13|conversation=99"))
            assertFalse(eligible(batch.copy(windowSessionKey = null)))
            assertFalse(eligible(batch.copy(windowSessionKey = "momo|1|13|conversation=unknown"),
                previousSession = "momo|1|13|conversation=unknown"))
            assertFalse(eligible(batch.copy(truncated = true)))
            assertFalse(eligible(batch.copy(coordinateSpaceReliable = false)))
            assertFalse(eligible(batch.copy(ocrTargets = emptyList())))
            assertFalse(eligible(batch.copy(ocrTargets = List(21) { target(it) })))
            assertTrue(MomoChatMessageOcrProcessor.canRetainRecognitionBatch(batch))
        }

        fun outgoingBaselineReuseRequiresConfirmedBatchAndExactPixelsAndStructure() {
            val outgoing = target().copy(
                explicitDirectionHint = ChatMessageDirection.OUTGOING,
                identityDirectionHint = ChatMessageDirection.OUTGOING,
                structureSignature = "verified-row",
                neighborSignature = "previous-row"
            )
            val batch = ChatMessageBatch(
                MessageReadStatus.SUCCESS, "momo|1|13|conversation=42",
                emptyList(), 1, 1, false, 1L,
                windowSnapshotSignature = "structure-one"
            )
            val png = byteArrayOf(1, 2, 3)
            val key = MomoChatMessageOcrProcessor.outgoingBaselineCropReuseKey(batch, outgoing, png)
            assertNotNull(key)
            assertEquals(key, MomoChatMessageOcrProcessor.outgoingBaselineCropReuseKey(batch, outgoing, png.copyOf()))
            assertNotEquals(key, MomoChatMessageOcrProcessor.outgoingBaselineCropReuseKey(
                batch, outgoing.copy(rowIndex = outgoing.rowIndex + 1), png))
            assertNotEquals(key, MomoChatMessageOcrProcessor.outgoingBaselineCropReuseKey(batch, outgoing, byteArrayOf(1, 2, 4)))
            assertNotEquals(key, MomoChatMessageOcrProcessor.outgoingBaselineCropReuseKey(
                batch, outgoing.copy(neighborSignature = "changed-neighbor"), png))
            assertNotEquals(key, MomoChatMessageOcrProcessor.outgoingBaselineCropReuseKey(
                batch, outgoing.copy(bodyBounds = ScreenRect(140, 216, 450, 301)), png))
            assertNotEquals(key, MomoChatMessageOcrProcessor.outgoingBaselineCropReuseKey(
                batch.copy(windowSessionKey = "momo|1|14|conversation=42"), outgoing, png))
            assertNull(MomoChatMessageOcrProcessor.incomingCropReuseKey(batch, outgoing, png))
            assertNull(MomoChatMessageOcrProcessor.outgoingBaselineCropReuseKey(
                batch.copy(truncated = true), outgoing, png))
            assertNull(MomoChatMessageOcrProcessor.outgoingBaselineCropReuseKey(
                batch.copy(windowSnapshotSignature = ""), outgoing, png))
            assertNull(MomoChatMessageOcrProcessor.outgoingBaselineCropReuseKey(
                batch, outgoing.copy(identityDirectionHint = null), png))
            assertTrue(MomoChatMessageOcrProcessor.canReuseConfirmedOutgoingBaseline(
                "confirmed", "confirmed", "structure-one", "structure-one"))
            // Actual send proof always has a null authorization, even with identical pixels.
            assertFalse(MomoChatMessageOcrProcessor.canReuseConfirmedOutgoingBaseline(
                null, "confirmed", "structure-one", "structure-one"))
            assertFalse(MomoChatMessageOcrProcessor.canReuseConfirmedOutgoingBaseline(
                "confirmed", "another-batch", "structure-one", "structure-one"))
            assertFalse(MomoChatMessageOcrProcessor.canReuseConfirmedOutgoingBaseline(
                "confirmed", "confirmed", "structure-two", "structure-one"))
            assertFalse(MomoChatMessageOcrProcessor.canReuseConfirmedOutgoingBaseline(
                "confirmed", "confirmed", "", ""))
        }

        fun mismatchedOrMissingOcrEvidenceCannotBeUsedForPartialAdmission() {
            val result = MomoOcrVisualSymbolGuard.reconcileWithTokens(
                listOf(line("你好😊还没睡")), emptyList()
            )
            assertNull(MomoOcrTextProjector.extract(result.text + "篡改", result.tokens))
            assertNull(MomoOcrTextProjector.extract(result.text, result.tokens.dropLast(1)))
            assertNull(MomoOcrTextProjector.extract(result.text, result.tokens.reversed()))
            val onlyClassification = target().copy(classificationOnly = true)
            assertTrue(MomoChatOcrCandidateMapper.parse(
                listOf(onlyClassification), mapOf(3 to "个人资料"), listBounds,
                ChatMessageParser(), 10
            ).isEmpty())
        }
    }

    @Test
    fun timeoutDoesNotImplicitlyReleaseTheWorkerLease() = WorkerAdmissionFixture().timeoutDoesNotImplicitlyReleaseTheWorkerLease()

    @Test
    fun concurrentAttemptsAdmitOnlyOneBatch() = WorkerAdmissionFixture().concurrentAttemptsAdmitOnlyOneBatch()

    private class WorkerAdmissionFixture {
        fun timeoutDoesNotImplicitlyReleaseTheWorkerLease() {
            val gate = OcrBatchAdmissionGate()
            val lease = gate.tryAcquire()!!

            // The caller may have timed out, but only the worker's finally block releases the lease.
            assertNull(gate.tryAcquire())
            lease.close()
            assertNotNull(gate.tryAcquire())
        }

        fun concurrentAttemptsAdmitOnlyOneBatch() {
            val gate = OcrBatchAdmissionGate()
            val start = CountDownLatch(1)
            val completed = CountDownLatch(8)
            val admitted = AtomicInteger(0)
            val leases = java.util.Collections.synchronizedList(mutableListOf<OcrBatchAdmissionGate.Lease>())

            repeat(8) {
                Thread {
                    start.await()
                    gate.tryAcquire()?.let {
                        admitted.incrementAndGet()
                        leases += it
                    }
                    completed.countDown()
                }.start()
            }
            start.countDown()

            assertTrue(completed.await(2, TimeUnit.SECONDS))
            org.junit.Assert.assertEquals(1, admitted.get())
            leases.forEach { it.close() }
        }

    }

    @Test
    fun rejectedBindingReleasesBeforeNextAttempt() = BindingLifetimeFixture().rejectedBindingReleasesBeforeNextAttempt()

    @Test
    fun exceptionalBindingAndInterruptedWaitReleaseExactlyOnce() = BindingLifetimeFixture().exceptionalBindingAndInterruptedWaitReleaseExactlyOnce()

    @Test
    fun successfulBindingRemainsOwnedUntilExplicitClose() = BindingLifetimeFixture().successfulBindingRemainsOwnedUntilExplicitClose()

    private class BindingLifetimeFixture {
        fun rejectedBindingReleasesBeforeNextAttempt() {
            val events = mutableListOf<String>()
            repeat(2) {
                val registration = OcrBindingRegistration { events += "unbind" }
                val expected = IllegalStateException("bindService returned false")
                try {
                    registration.initialize(registration::close) {
                        events += "bind"
                        throw expected
                    }
                    fail("Rejected binding must not succeed")
                } catch (actual: IllegalStateException) {
                    assertSame(expected, actual)
                }
                registration.close()
            }
            assertEquals(listOf("bind", "unbind", "bind", "unbind"), events)
        }

        fun exceptionalBindingAndInterruptedWaitReleaseExactlyOnce() {
            listOf(SecurityException("denied"), InterruptedException("cancelled")).forEach { expected ->
                var releases = 0
                val registration = OcrBindingRegistration { releases++ }
                try {
                    registration.initialize(registration::close) { throw expected }
                    fail("Binding initialization must fail")
                } catch (actual: Exception) {
                    assertSame(expected, actual)
                }
                registration.close()
                assertEquals(1, releases)
            }
        }

        fun successfulBindingRemainsOwnedUntilExplicitClose() {
            var releases = 0
            val registration = OcrBindingRegistration { releases++ }
            assertEquals("verified", registration.initialize(registration::close) { "verified" })
            assertEquals(0, releases)
            registration.close()
            registration.close()
            assertEquals(1, releases)
        }
    }

    @Test
    fun emptyRecognitionIsDistinctFromPluginOrCallFailure() = HostLifecycleFixture().emptyRecognitionIsDistinctFromPluginOrCallFailure()

    @Test
    fun transientBindFailureCanRecoverThroughRediscovery() = HostLifecycleFixture().transientBindFailureCanRecoverThroughRediscovery()

    @Test
    fun runningRequestCanEndInAnExplicitTimeoutState() = HostLifecycleFixture().runningRequestCanEndInAnExplicitTimeoutState()

    @Test
    fun rejectsUnsafeTransitionAndDoesNotCorruptCurrentState() = HostLifecycleFixture().rejectsUnsafeTransitionAndDoesNotCorruptCurrentState()

    private class HostLifecycleFixture {
        fun emptyRecognitionIsDistinctFromPluginOrCallFailure() {
            val machine = OcrLifecycleStateMachine()
            machine.transition(OcrLifecycleState.DISCOVERING, "request-2", reason = "discover")
            machine.transition(OcrLifecycleState.BINDING, "request-2", reason = "bind")
            machine.transition(OcrLifecycleState.SERVICE_READY, "request-2", reason = "ready")
            machine.transition(OcrLifecycleState.OCR_RUNNING, "request-2", reason = "detect")
            assertTrue(machine.transition(OcrLifecycleState.OCR_EMPTY_RESULT, "request-2", reason = "no text lines"))
            assertEquals(OcrLifecycleState.OCR_EMPTY_RESULT, machine.current())
        }

        fun transientBindFailureCanRecoverThroughRediscovery() {
            val machine = OcrLifecycleStateMachine()
            machine.transition(OcrLifecycleState.DISCOVERING, "request-3", reason = "discover")
            machine.transition(OcrLifecycleState.BINDING, "request-3", reason = "bind")
            assertTrue(machine.transition(OcrLifecycleState.BIND_FAILED, "request-3", reason = "bindService false"))
            assertTrue(machine.transition(OcrLifecycleState.DISCOVERING, "request-3", attempt = 2, reason = "retry"))
            assertTrue(machine.transition(OcrLifecycleState.BINDING, "request-3", attempt = 2, reason = "bind"))
            assertTrue(machine.transition(OcrLifecycleState.SERVICE_READY, "request-3", attempt = 2, reason = "ready"))
        }

        fun runningRequestCanEndInAnExplicitTimeoutState() {
            val machine = OcrLifecycleStateMachine()
            machine.transition(OcrLifecycleState.DISCOVERING, "request-timeout", reason = "discover")
            machine.transition(OcrLifecycleState.BINDING, "request-timeout", reason = "bind")
            machine.transition(OcrLifecycleState.SERVICE_READY, "request-timeout", reason = "ready")
            machine.transition(OcrLifecycleState.OCR_RUNNING, "request-timeout", reason = "detect")
            assertTrue(machine.transition(OcrLifecycleState.OCR_TIMEOUT, "request-timeout", reason = "batch timeout"))
            assertEquals(OcrLifecycleState.OCR_TIMEOUT, machine.current())
            assertFalse(machine.transition(OcrLifecycleState.OCR_SUCCESS, "request-timeout", reason = "late result after timeout"))
        }

        fun rejectsUnsafeTransitionAndDoesNotCorruptCurrentState() {
            val machine = OcrLifecycleStateMachine()
            assertFalse(machine.transition(OcrLifecycleState.OCR_SUCCESS, "request-4", reason = "invalid without OCR"))
            assertEquals(OcrLifecycleState.IDLE, machine.current())
        }
    }

    @Test
    fun defaultSelectionPrefersNewerVariantThenStablePackageName() = PluginSelectionFixture().defaultSelectionPrefersNewerVariantThenStablePackageName()

    @Test
    fun matchesEngineIdEngineVariantAndProfile() = PluginSelectionFixture().matchesEngineIdEngineVariantAndProfile()

    private class PluginSelectionFixture {
        fun matchesEngineIdEngineVariantAndProfile() {
            val info = PluginInfo().apply {
                id = "freedom-paddle-ocr-pp-ocrv6-small"
                engine = "paddle-ocr"
                variant = "v6-small"
            }
            assertTrue(OcrPluginSelection.matches(info, info.id, "paddle-ocr", "v6-small", null))
            assertFalse(OcrPluginSelection.matches(info, null, "rapid-ocr", null, null))
            assertFalse(OcrPluginSelection.matches(info, null, null, "v5", null))
            assertFalse(OcrPluginSelection.matches(info, "another-plugin", null, null, null))
        }

        fun defaultSelectionPrefersNewerVariantThenStablePackageName() {
            data class Candidate(val packageName: String, val info: PluginInfo)
            val candidates = listOf(
                Candidate("com.example.ocr.v5", PluginInfo().apply { variant = "v5" }),
                Candidate("com.example.ocr.v6", PluginInfo().apply { variant = "v6-small" }),
                Candidate("com.example.ocr.v6-alt", PluginInfo().apply { variant = "v6" }),
            )
            assertEquals(
                "com.example.ocr.v6",
                OcrPluginSelection.selectDefault(candidates, { it.info }, { it.packageName })?.packageName,
            )
        }
    }
}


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

class OcrPluginDiscoveryReportTest {
    @Test
    fun emptyServiceQueryDoesNotClaimThatPluginApkIsNotInstalled() {
        val report = OcrPluginDiscoveryReport(
            plugins = emptyList(),
            attempts = 3,
            serviceCandidateCount = 0,
            eligibleServiceCount = 0,
            queryCompleted = true,
            failures = emptyList(),
        )

        assertTrue(report.diagnosticMessage().contains("不等同于确认 APK 未安装"))
    }

    @Test
    fun failedBinderValidationIsReportedSeparatelyFromMissingService() {
        val report = OcrPluginDiscoveryReport(
            plugins = emptyList(),
            attempts = 2,
            serviceCandidateCount = 1,
            eligibleServiceCount = 1,
            queryCompleted = true,
            failures = listOf("com.example.ocr：等待 OCR 插件连接超时"),
        )

        assertTrue(report.diagnosticMessage().contains("连接或元数据验证未成功"))
        assertTrue(report.diagnosticMessage().contains("连接超时"))
    }
}
