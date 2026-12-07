package com.freedom.application.gesture

import com.freedom.core.accessibility.api.*
import com.freedom.core.accessibility.gesture.*
import com.freedom.gesture.api.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class GestureStandaloneTest {
    private val metrics = DisplayMetricsSnapshot(1080, 1920, 2f)
    private fun request(id: String = "tap") = GestureIntentRequest(
        id, GestureIntent.Tap(ScreenRect(300, 400, 600, 650),
            ScreenRect(300, 400, 600, 650), 80),
        GestureExecutionContext(metrics.toGestureCoordinateContext())
    )

    private class Visual(private val available: Boolean) : GestureVisualizationPort {
        var shown: GestureCommand? = null
        override fun show(command: GestureCommand): Boolean { shown = command; return available }
        override fun onCompleted(command: GestureCommand) = Unit
        override fun onCancelled(command: GestureCommand) = Unit
        override fun onRejected(command: GestureCommand, reason: String) = Unit
        override fun onFailed(command: GestureCommand, reason: String) = Unit
        override fun clear() = Unit
    }

    private fun invoke(visible: Boolean, authorized: Boolean, stale: Boolean = false):
        Pair<GestureResult, Int> {
        val calls = AtomicInteger()
        val visual = Visual(visible)
        val port = object : GestureExecutionPort {
            override fun dispatchGesture(spec: GestureSpec, listener: GestureResultListener,
                commandId: String?, guard: GestureDispatchGuard, onPlatformDispatch: () -> Unit): GestureSubmission {
                val accepted = guard.dispatchIfAllowed {
                    assertEquals(visual.shown?.gesture, spec)
                    calls.incrementAndGet()
                    onPlatformDispatch()
                    listener.onResult(GestureCompletion.COMPLETED)
                    true
                }
                return if (accepted) GestureSubmission.ACCEPTED else GestureSubmission.DEFERRED_NOT_READY
            }
        }
        val result = arrayOfNulls<GestureResult>(1)
        val done = CountDownLatch(1)
        val engine: GestureApi = GestureEngine(
            { if (stale) metrics.copy(rotationDegrees = 90) else metrics },
            port, visual, GestureDispatchGuard { action -> authorized && action() },
            DefaultGesturePolicySettingsProvider, Random(3))
        try {
            assertTrue(engine.submit(request()) { result[0] = it; done.countDown() })
            assertTrue("terminal receipt missing", done.await(5, TimeUnit.SECONDS))
            return result[0]!! to calls.get()
        } finally { engine.close() }
    }

    @Test fun publicCallCompletesWithSameVisualAndPhysicalCommand() {
        val (result, count) = invoke(true, true)
        assertEquals(GestureStatus.COMPLETED, result.status)
        assertEquals(1, count)
    }

    @Test fun noVisualizationMeansNoPhysicalDispatch() {
        val (result, count) = invoke(false, true)
        assertEquals(GestureStatus.NOT_DISPATCHED, result.status)
        assertEquals(0, count)
    }

    @Test fun externalDenialMeansNoPhysicalDispatch() {
        val (result, count) = invoke(true, false)
        assertEquals(GestureStatus.NOT_DISPATCHED, result.status)
        assertEquals(0, count)
    }

    @Test fun staleCoordinatesAreRejected() {
        val (result, count) = invoke(true, true, true)
        assertEquals(GestureStatus.NOT_DISPATCHED, result.status)
        assertEquals(0, count)
    }

    @Test fun horizontalGeometryIsRepeatableAndBounded() {
        val config = HorizontalSwipeConfig(HorizontalDirection.LEFT_TO_RIGHT, 50f, 1000f, 100f, 1700f, 800f)
        val a = HorizontalSwipePolicy.createSwipe(config, Random(42))
        val b = HorizontalSwipePolicy.createSwipe(config, Random(42))
        assertNotNull(a)
        assertEquals(a, b)
        assertTrue(a!!.commands.all {
            when (it) {
                is GesturePathCommand.MoveTo -> it.point.x in 50f..1000f && it.point.y in 100f..1700f
                is GesturePathCommand.LineTo -> it.point.x in 50f..1000f && it.point.y in 100f..1700f
                is GesturePathCommand.CubicTo -> listOf(it.control1, it.control2, it.end).all { p ->
                    p.x in 50f..1000f && p.y in 100f..1700f }
            }
        })
    }

    @Test fun deviceCalibrationProducesBoundedNumericResult() {
        val samples = List(3) { List(8) { index -> index * 20L } }
        val result = GestureCalibration.evaluateSamples(samples)
        assertTrue(result.valid)
        assertEquals(20, result.medianIntervalMs)
        assertEquals(10f, result.recommendedFrequencyHz, 0.01f)
        assertFalse(GestureCalibration.evaluateSamples(emptyList()).valid)
    }
}
