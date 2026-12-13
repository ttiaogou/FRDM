package com.freedom.ui.floating

import com.freedom.parseRoundScope
import com.freedom.ui.components.RunVisual
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingWindowContractTest {
    @Test fun idleTuckKeepsOnlyVisibleWidthAtEitherEdge() {
        val size = 56
        val hidden = floatingHiddenWidth(size, 28)
        assertEquals(28, hidden)
        assertEquals(28, size - hidden)
        assertEquals(20, floatingHiddenWidth(48, 28))
        assertEquals(0, floatingHiddenWidth(24, 28))
        assertEquals(0, floatingEdgeX(1080, size, hidden, false))
        assertEquals(1080, floatingEdgeX(1080, size, hidden, true) + size - hidden)
    }

    @Test fun fullButtonRestoresToTheSameEdge() {
        assertEquals(0, floatingEdgeX(1080, 56, 0, false))
        assertEquals(1024, floatingEdgeX(1080, 56, 0, true))
    }

    @Test fun verticalPlacementRespectsInsetsAndSmallScreens() {
        assertEquals(28, floatingClampY(-100, 1920, 32, 28, 36))
        assertEquals(1852, floatingClampY(2000, 1920, 32, 28, 36))
        assertEquals(0, floatingClampY(100, 20, 32, 28, 36))
        assertEquals(28, floatingClampY(100, 60, 32, 28, 36))
    }

    @Test fun wakeClickCountsAsFirstAndSecondStopsWithin600Millis() {
        val clicks = FloatingClickPair()
        assertFalse(clicks.click(1000))
        assertTrue(clicks.isPending(1600))
        assertFalse(clicks.isPending(1601))
        assertTrue(clicks.click(1600))
        assertFalse(clicks.isPending(1600))
        assertFalse(clicks.click(1700))
    }

    @Test fun platformHomeAndReleaseFailuresStayLocalAndAreNeverRetried() {
        val feedback = FloatingRunFeedback()
        assertTrue(feedback.start(7))
        assertTrue(feedback.stop(7))
        var requests = 0
        val denied = SecurityException("home request rejected")
        assertSame(denied, floatingPlatformFailure { requests++; throw denied })
        assertEquals(1, requests)
        assertEquals(RunVisual.CONNECTED, feedback.presentation(true).visual)
        assertNull(floatingPlatformFailure { requests++ })
        assertEquals(2, requests)

        val removal = IllegalArgumentException("window removal unconfirmed")
        val calls = mutableListOf<String>()
        val unwatch = IllegalStateException("listener removal failed")
        for (failure in listOf(null, removal, unwatch)) {
            calls.clear()
            assertSame(failure, floatingPlatformFailure {
                floatingReleaseResources(
                    remove = { calls += "remove"; if (failure === removal) throw removal },
                    unwatch = { calls += "unwatch"; if (failure === unwatch) throw unwatch },
                    finish = { calls += "foreground" }
                )
            })
            assertEquals(listOf("remove", "unwatch", "foreground"), calls)
        }
        assertTrue(feedback.start(8))
        assertSame(unwatch, floatingPlatformFailure { throw unwatch })
        assertEquals(8L, feedback.presentation(true).generation)
    }

    @Test fun lateClickStartsNewPairAndDragOrCancelClearsPair() {
        val clicks = FloatingClickPair()
        assertFalse(clicks.click(1000))
        assertFalse(clicks.click(1601))
        clicks.reset()
        assertFalse(clicks.click(1700))
        assertTrue(clicks.click(2200))
        assertFalse(clicks.click(2250))
        clicks.reset()
        assertFalse(clicks.click(2300))
    }

    @Test fun producerScopeRejectsConflictingIdentityWithoutArchive() {
        val root = "a".repeat(64)
        val leaf = "b".repeat(64)
        val token = "private-messages/7/$root/$leaf"
        fun scope(value: String?, generation: Long? = null, transaction: String? = null) =
            parseRoundScope(value, generation, transaction)?.scope
        assertEquals(FloatingFactScope(7, root, leaf), scope(token, 7, leaf))
        assertNull(scope(token, 8))
        assertNull(scope(token, transaction = "c".repeat(64)))
        assertNull(scope("private-messages/7/$root/not-a-digest"))
        assertNull(scope("private-messages/7/not-a-digest/$leaf"))
        assertNull(scope("private-messages/-1/$root/$leaf"))
        // The host now owns parsing; the archive must not recreate or reinterpret these identities.
        for (invalid in listOf(null, "", "private-messages/7", "bad scope/7/$root",
            "private-messages/-1/$root", "private-messages/no/$root",
            "private-messages/7/${root.uppercase()}", "private-messages/7/$root/invalid",
            "$token/extra")) {
            assertNull("Unexpected scope: $invalid", scope(invalid))
        }
        assertEquals(FloatingFactScope(7, root, null), scope("private-messages/7/$root"))
        assertEquals(FloatingFactScope(7, root, leaf), scope("private-messages/7/$root", 7, leaf))
    }

    @Test fun runIndicatorUsesVerticalUntilNormalActivity() {
        assertEquals(com.freedom.R.drawable.ic_run_start, RunVisual.DISCONNECTED.iconRes)
        assertEquals(com.freedom.R.drawable.ic_run_start, RunVisual.CONNECTED.iconRes)
        assertEquals(com.freedom.R.drawable.ic_run_stop, RunVisual.NORMAL.iconRes)
        assertEquals(com.freedom.R.drawable.ic_run_stop, RunVisual.ATTENTION.iconRes)
    }

    @Test fun presentationUsesBindingAndOnlyCurrentRunNormalEvidence() {
        val feedback = FloatingRunFeedback()
        assertEquals(RunVisual.DISCONNECTED, feedback.presentation(false).visual)
        assertEquals(RunVisual.CONNECTED, feedback.presentation(true).visual)
        assertTrue(feedback.start(7))
        val scope = FloatingFactScope(7, "task", "transaction")
        assertFalse(feedback.consume(scope, "runtime.foundation", "STARTED", null, SourceEventNature.NORMAL))
        assertEquals(RunVisual.CONNECTED, feedback.presentation(true).visual)
        assertTrue(feedback.consume(scope, "runtime.foundation", "PAGE_SNAPSHOT", null,
            SourceEventNature.NORMAL, normalEvidence = true))
        assertEquals(RunVisual.NORMAL, feedback.presentation(true).visual)
        assertEquals(RunVisual.DISCONNECTED, feedback.presentation(false).visual)
        assertTrue(feedback.stop(7))
        assertEquals(RunVisual.CONNECTED, feedback.presentation(true).visual)
        assertTrue(feedback.start(9))
        assertFalse(feedback.consume(scope, "runtime.foundation", "PAGE_SNAPSHOT", null,
            SourceEventNature.NORMAL, normalEvidence = true))
        assertFalse(feedback.stop(7))
        assertFalse(feedback.start(7))
        assertEquals(FloatingPresentation(9, RunVisual.CONNECTED), feedback.presentation(true))
    }

    @Test fun allNonNormalNaturesHoldAttentionUntilTheirOwnScopeEnds() {
        val feedback = FloatingRunFeedback()
        feedback.start(1)
        val a = FloatingFactScope(1, "root", "a")
        val b = a.copy(transactionId = "b")
        val c = a.copy(transactionId = "c")
        assertTrue(feedback.consume(a, "runtime.foundation", "UNKNOWN_EVENT", "unknown", SourceEventNature.UNKNOWN))
        assertFalse(feedback.consume(b, "ocr.host", "OCR_RESULT", "anomaly", SourceEventNature.ANOMALY))
        assertFalse(feedback.consume(c, "input.execution", "INPUT_RESULT", "fault", SourceEventNature.FAULT))
        assertFalse(feedback.consume(a, "runtime.foundation", "PAGE_SNAPSHOT", null,
            SourceEventNature.NORMAL, normalEvidence = true))
        assertEquals(RunVisual.ATTENTION, feedback.presentation(false).visual)
        assertFalse(feedback.consume(a, "runtime.foundation", "CHILD_RESULT_CONSUMED", null,
            SourceEventNature.NORMAL, boundary = "TRANSACTION_ENDED"))
        assertFalse(feedback.consume(b, "runtime.foundation", "CHILD_RESULT_CONSUMED", null,
            SourceEventNature.NORMAL, boundary = "TRANSACTION_ENDED"))
        assertEquals(RunVisual.ATTENTION, feedback.presentation(true).visual)
        assertTrue(feedback.consume(c, "runtime.foundation", "CHILD_RESULT_CONSUMED", null,
            SourceEventNature.NORMAL, boundary = "TRANSACTION_ENDED"))
        assertEquals(RunVisual.NORMAL, feedback.presentation(true).visual)
    }

    @Test fun seriesAndActionClosuresRequireExactSourceAndScope() {
        val feedback = FloatingRunFeedback()
        feedback.start(3)
        val scope = FloatingFactScope(3, "root", "leaf", "action", connectionGeneration = 5, configurationGeneration = 8)
        feedback.consume(scope, "runtime.foundation", "PAGE_UNAVAILABLE", "fault", SourceEventNature.FAULT, series = "PAGE_SUPPLY")
        feedback.consume(scope, "runtime.foundation", "ACTION_RESULT", "failed", SourceEventNature.ANOMALY)
        feedback.consume(scope.copy(actionId = "other"), "runtime.foundation", "ACTION_CHANNEL_RELEASED",
            null, SourceEventNature.NORMAL, boundary = "ACTION_ENDED")
        feedback.consume(scope.copy(connectionGeneration = 6), "runtime.foundation", "PAGE_AVAILABLE",
            null, SourceEventNature.NORMAL, normalEvidence = true, series = "PAGE_SUPPLY", boundary = "SERIES_RECOVERED")
        assertEquals(RunVisual.ATTENTION, feedback.presentation(true).visual)
        feedback.consume(scope, "runtime.foundation", "ACTION_CHANNEL_RELEASED", null,
            SourceEventNature.NORMAL, boundary = "ACTION_ENDED")
        assertEquals(RunVisual.ATTENTION, feedback.presentation(true).visual)
        feedback.consume(scope, "runtime.foundation", "PAGE_AVAILABLE", null,
            SourceEventNature.NORMAL, normalEvidence = true, series = "PAGE_SUPPLY", boundary = "SERIES_RECOVERED")
        assertEquals(RunVisual.NORMAL, feedback.presentation(true).visual)
    }

    @Test fun unscopedAndOverflowAttentionAreRetainedUntilStop() {
        val feedback = FloatingRunFeedback()
        feedback.start(1)
        feedback.consume(FloatingFactScope(1), "runtime.foundation", "UNKNOWN_EVENT", null, SourceEventNature.UNKNOWN)
        val root = FloatingFactScope(1, "task", "leaf")
        repeat(129) { index ->
            feedback.consume(root.copy(requestId = "request-$index"), "ocr.host", "OCR_RESULT", null, SourceEventNature.FAULT)
        }
        feedback.consume(root, "runtime.foundation", "OWNERSHIP_RELEASED", null, SourceEventNature.NORMAL,
            boundary = "ROUND_ENDED")
        assertEquals(RunVisual.ATTENTION, feedback.presentation(true).visual)
        assertTrue(feedback.stop(1))
        assertEquals(RunVisual.CONNECTED, feedback.presentation(true).visual)
    }
}
