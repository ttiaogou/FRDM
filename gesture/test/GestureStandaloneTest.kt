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

    private class Visual(
        private val available: Boolean,
        private val outcome: (() -> GestureVisualizationResult)? = null
    ) : GestureVisualizationPort {
        var shown: GestureCommand? = null
        override fun show(command: GestureCommand): GestureVisualizationResult {
            shown = command
            return outcome?.invoke() ?: if (available) GestureVisualizationResult.SHOWN
                else GestureVisualizationResult.UNAVAILABLE
        }
        override fun onCompleted(command: GestureCommand) = Unit
        override fun onCancelled(command: GestureCommand) = Unit
        override fun onRejected(command: GestureCommand, reason: String) = Unit
        override fun onFailed(command: GestureCommand, reason: String) = Unit
        override fun clear() = Unit
    }

    private fun invoke(visible: Boolean, authorized: Boolean, stale: Boolean = false,
                       outcome: (() -> GestureVisualizationResult)? = null): Pair<GestureResult, Int> {
        val calls = AtomicInteger()
        val visual = Visual(visible, outcome)
        val port = object : GestureExecutionPort {
            override fun dispatchGesture(spec: GestureSpec, listener: GestureResultListener,
                commandId: String?, guard: GestureDispatchGuard, onPlatformDispatch: () -> Unit): GestureSubmission {
                val accepted = guard.dispatchIfAllowed(0) {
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
        val requestGuard = GestureRequestGuard { _, bounds, _, action ->
            val command = requireNotNull(visual.shown)
            assertEquals(command.gesture.trajectoryBounds(), bounds)
            assertTrue(bounds.left >= 300 && bounds.right <= 600)
            assertTrue(bounds.top >= 400 && bounds.bottom <= 650)
            authorized && action {}
        }
        val engine: GestureApi = GestureEngine(
            { if (stale) metrics.copy(rotationDegrees = 90) else metrics },
            port, visual, DefaultGesturePolicySettingsProvider, Random(3))
        try {
            assertTrue(engine.submit(request(), requestGuard) { result[0] = it; done.countDown() })
            assertTrue("terminal receipt missing", done.await(5, TimeUnit.SECONDS))
            val receipt = requireNotNull(result[0])
            val spec = visual.shown?.gesture
            if (spec != null) {
                val start = (spec.commands.first() as GesturePathCommand.MoveTo).point
                val end = (spec.commands.last() as GesturePathCommand.LineTo).point
                assertEquals(start.x to start.y, receipt.generatedStart)
                assertEquals(end.x to end.y, receipt.generatedEnd)
            } else {
                assertNull(receipt.generatedStart)
                assertNull(receipt.generatedEnd)
            }
            return receipt to calls.get()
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
        assertEquals("visualization_unavailable", result.reason)
        assertFalse(result.faultConfirmed)
        assertEquals(0, count)
    }

    @Test fun visualizationFailureAndTimeoutAreNotDispatchedFaults() {
        val cases = listOf(
            GestureVisualizationResult.TIMEOUT to "visualization_timeout",
            GestureVisualizationResult.FAILED to "visualization_failed",
            GestureVisualizationResult.CANCELLED to "visualization_cancelled"
        )
        for ((outcome, reason) in cases) {
            val (result, count) = invoke(true, true) { outcome }
            assertEquals(GestureStatus.NOT_DISPATCHED, result.status)
            assertEquals(reason, result.reason)
            assertEquals(outcome != GestureVisualizationResult.CANCELLED, result.faultConfirmed)
            assertEquals(0, count)
        }
        val (exception, count) = invoke(true, true) { error("Unexpected visualization exception") }
        assertEquals(GestureStatus.NOT_DISPATCHED, exception.status)
        assertEquals("visualization_failed", exception.reason)
        assertTrue(exception.faultConfirmed)
        assertEquals(0, count)
    }

    @Test fun cancelledVisualizationDoesNotConfirmFaultOrDispatch() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val results = java.util.concurrent.LinkedBlockingQueue<GestureResult>()
        val drains = java.util.concurrent.LinkedBlockingQueue<String>()
        val calls = AtomicInteger()
        val visual = Visual(true) {
            entered.countDown()
            check(release.await(5, TimeUnit.SECONDS))
            GestureVisualizationResult.TIMEOUT
        }
        val port = object : GestureExecutionPort {
            override fun dispatchGesture(spec: GestureSpec, listener: GestureResultListener,
                commandId: String?, guard: GestureDispatchGuard, onPlatformDispatch: () -> Unit): GestureSubmission {
                calls.incrementAndGet()
                return GestureSubmission.DEFERRED_NOT_READY
            }
        }
        val requestGuard = GestureRequestGuard { _, _, _, action -> action {} }
        val engine = GestureEngine({ metrics }, port, visual,
            DefaultGesturePolicySettingsProvider, Random(3))
        try {
            assertTrue(engine.submit(request(), requestGuard, object : GestureListener {
                override fun onResult(result: GestureResult) { results.add(result) }
                override fun onDrained(id: String) { drains.add(id) }
            }))
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            assertTrue(engine.cancel("tap"))
            release.countDown()
            val result = checkNotNull(results.poll(5, TimeUnit.SECONDS))
            assertEquals(GestureStatus.NOT_DISPATCHED, result.status)
            assertEquals("cancelled_before_dispatch", result.reason)
            assertFalse(result.faultConfirmed)
            assertEquals("tap", drains.poll(5, TimeUnit.SECONDS))
            assertEquals(0, calls.get())
            assertTrue(results.isEmpty())
        } finally {
            release.countDown()
            engine.close()
        }
    }

    @Test fun blockedAuthorizationAllowsCancellationAndDisposalBeforePhysicalDispatch() {
        for (dispose in listOf(false, true)) {
            val entered = CountDownLatch(1)
            val release = CountDownLatch(1)
            val results = java.util.concurrent.LinkedBlockingQueue<GestureResult>()
            val drains = java.util.concurrent.LinkedBlockingQueue<String>()
            val calls = AtomicInteger()
            val attempts = AtomicInteger()
            val port = object : GestureExecutionPort {
                override fun dispatchGesture(
                    spec: GestureSpec, listener: GestureResultListener, commandId: String?,
                    guard: GestureDispatchGuard, onPlatformDispatch: () -> Unit
                ): GestureSubmission {
                    val accepted = guard.dispatchIfAllowed(0) {
                        onPlatformDispatch()
                        calls.incrementAndGet()
                        listener.onResult(GestureCompletion.COMPLETED)
                        true
                    }
                    return if (accepted) GestureSubmission.ACCEPTED else GestureSubmission.DEFERRED_NOT_READY
                }
            }
            val requestGuard = GestureRequestGuard { request, _, _, action ->
                if (request.id == "tap") {
                    entered.countDown()
                    check(release.await(8, TimeUnit.SECONDS))
                }
                action { attempts.incrementAndGet() }
            }
            val engine = GestureEngine(
                { metrics }, port, Visual(true), DefaultGesturePolicySettingsProvider, Random(3)
            )
            fun listener() = object : GestureListener {
                override fun onResult(result: GestureResult) { results.add(result) }
                override fun onDrained(id: String) { drains.add(id) }
            }
            val stopping = java.util.concurrent.FutureTask<Boolean> {
                if (dispose) {
                    engine.close()
                    true
                } else engine.cancel("tap")
            }
            try {
                assertTrue(engine.submit(request(), requestGuard, listener()))
                assertTrue(entered.await(5, TimeUnit.SECONDS))
                Thread(stopping).start()
                // Old implementation holds the engine lock until the external read returns.
                assertTrue("Cancellation or disposal waited for external authorization",
                    stopping.get(2, TimeUnit.SECONDS))
                assertEquals(0, calls.get())
                assertEquals(0, attempts.get())
                assertTrue(results.isEmpty())
                release.countDown()
                val denied = checkNotNull(results.poll(5, TimeUnit.SECONDS))
                assertEquals(GestureStatus.NOT_DISPATCHED, denied.status)
                assertEquals(if (dispose) "closed" else "cancelled_before_dispatch", denied.reason)
                assertFalse(denied.faultConfirmed)
                assertEquals("tap", drains.poll(5, TimeUnit.SECONDS))
                assertEquals(0, calls.get())
                assertEquals(0, attempts.get())
                if (!dispose) {
                    assertTrue(engine.submit(request("next"), requestGuard, listener()))
                    val next = checkNotNull(results.poll(5, TimeUnit.SECONDS))
                    assertEquals("next", next.id)
                    assertEquals(GestureStatus.COMPLETED, next.status)
                    assertEquals("next", drains.poll(5, TimeUnit.SECONDS))
                    assertEquals(1, calls.get())
                    assertEquals(1, attempts.get())
                } else {
                    assertFalse(engine.submit(request("next"), requestGuard, listener()))
                }
                assertTrue(results.isEmpty())
                assertTrue(drains.isEmpty())
            } finally {
                release.countDown()
                engine.close()
            }
        }
    }

    @Test fun displayChangeDuringAuthorizationRejectsOldPhysicalCommand() {
        val display = java.util.concurrent.atomic.AtomicReference(metrics)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val results = java.util.concurrent.LinkedBlockingQueue<GestureResult>()
        val attempts = AtomicInteger()
        val calls = AtomicInteger()
        val port = object : GestureExecutionPort {
            override fun dispatchGesture(
                spec: GestureSpec, listener: GestureResultListener, commandId: String?,
                guard: GestureDispatchGuard, onPlatformDispatch: () -> Unit
            ): GestureSubmission {
                val accepted = guard.dispatchIfAllowed(0) {
                    onPlatformDispatch()
                    calls.incrementAndGet()
                    listener.onResult(GestureCompletion.COMPLETED)
                    true
                }
                return if (accepted) GestureSubmission.ACCEPTED else GestureSubmission.DEFERRED_NOT_READY
            }
        }
        val requestGuard = GestureRequestGuard { _, _, _, action ->
            entered.countDown()
            check(release.await(8, TimeUnit.SECONDS))
            action { attempts.incrementAndGet() }
        }
        val engine = GestureEngine(
            display::get, port, Visual(true), DefaultGesturePolicySettingsProvider, Random(3)
        )
        try {
            assertTrue(engine.submit(request(), requestGuard) { results.add(it) })
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            display.set(metrics.copy(rotationDegrees = 90))
            release.countDown()
            val result = checkNotNull(results.poll(5, TimeUnit.SECONDS))
            assertEquals(GestureStatus.NOT_DISPATCHED, result.status)
            assertFalse(result.faultConfirmed)
            assertEquals(0, calls.get())
            assertEquals(0, attempts.get())
        } finally {
            release.countDown()
            engine.close()
        }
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

    @Test fun trajectoryBoundsIncludeControlPointsAndEveryStroke() {
        val spec = GestureSpec(
            listOf(
                GesturePathCommand.MoveTo(GesturePoint(10.2f, 20f)),
                GesturePathCommand.CubicTo(
                    GesturePoint(5.5f, 30f), GesturePoint(80.1f, 70f), GesturePoint(30f, 40f)
                )
            ), 100L, additionalStrokes = listOf(
                GestureStrokeSpec(listOf(GesturePathCommand.MoveTo(GesturePoint(35f, 90.5f))), 100L)
            )
        )
        assertEquals(ScreenRect(5, 20, 82, 92), spec.trajectoryBounds())
        assertEquals(
            ScreenRect(15, 18, 16, 19),
            GestureSpec(listOf(GesturePathCommand.MoveTo(GesturePoint(15f, 18f))), 80L).trajectoryBounds()
        )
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

    @Test fun horizontalDistanceBandRejectsInvalidRangesAndKeepsActualGeometryBounded() {
        for (width in listOf(527f, 887f)) for (direction in HorizontalDirection.entries) {
            val config = HorizontalSwipeConfig(direction, 96f, 96f + width, 100f, 1700f, 800f,
                minSwipeDistance = width * .95f, maxSwipeDistance = width * .98f)
            val distances = mutableListOf<Float>()
            repeat(128) { seed ->
                val stroke = requireNotNull(HorizontalSwipePolicy.createSwipe(config, Random(seed)))
                val start = (stroke.commands.first() as GesturePathCommand.MoveTo).point
                val end = (stroke.commands.last() as GesturePathCommand.CubicTo).end
                val dx = if (direction == HorizontalDirection.LEFT_TO_RIGHT) end.x - start.x else start.x - end.x
                assertTrue(dx in config.minSwipeDistance..config.maxSwipeDistance)
                assertTrue(stroke.durationMs in 120L..1200L)
                assertTrue(stroke.commands.all { command ->
                    val points = when (command) {
                        is GesturePathCommand.MoveTo -> listOf(command.point)
                        is GesturePathCommand.LineTo -> listOf(command.point)
                        is GesturePathCommand.CubicTo -> listOf(command.control1, command.control2, command.end)
                    }
                    points.all { it.x in config.minX..config.maxX && it.y in config.minY..config.maxY }
                })
                distances += dx
            }
            assertTrue(distances.max() > distances.min())
            assertNull(HorizontalSwipePolicy.createSwipe(config.copy(maxSwipeDistance = 1f), Random(0)))
            assertNull(HorizontalSwipePolicy.createSwipe(config.copy(maxSwipeDistance = width + 1f), Random(0)))
            assertNull(HorizontalSwipePolicy.createSwipe(config.copy(maxSwipeDistance = Float.NaN), Random(0)))
        }
    }

    @Test fun horizontalPagingCompilerReservesEdgesAndSamplesMiddleBand() {
        val viewport = ScreenRect(0, 100, 1080, 1700)
        val coordinates = GestureExecutionContext(metrics.toGestureCoordinateContext())
        val validator = GesturePolicyValidator { metrics }
        fun compile(bounds: ScreenRect, direction: HorizontalPagingDirection, seed: Int): GestureCommandCompilationResult {
            val request = GestureIntentRequest("paging", GestureIntent.HorizontalPagingSwipe(bounds, direction), coordinates)
            val validated = validator.validateRequest(request) as GestureRequestValidationResult.Accepted
            val decision = requireNotNull(GesturePolicyManager(DefaultGesturePolicySettingsProvider, Random(seed)).select(request))
            return GestureCommandCompiler({ metrics }, Random(seed)).compile(validated.request, decision)
        }
        for (direction in HorizontalPagingDirection.entries) {
            val starts = mutableListOf<Float>()
            val startsX = mutableListOf<Float>()
            val distances = mutableListOf<Float>()
            repeat(96) { seed ->
                val command = (compile(viewport, direction, seed) as GestureCommandCompilationResult.Compiled).command
                val region = command.validationRegion
                assertEquals(96f, region.left, 0f)
                assertEquals(983f, region.right, 0f)
                val start = (command.gesture.commands.first() as GesturePathCommand.MoveTo).point
                val end = (command.gesture.additionalStrokes.last().commands.last() as GesturePathCommand.CubicTo).end
                assertTrue(start.x in region.left..region.right && end.x in region.left..region.right)
                val startMinY = maxOf(region.top + (region.bottom - region.top) * .35f, 1920f * .35f)
                val startMaxY = minOf(region.top + (region.bottom - region.top) * .65f, 1920f * .65f)
                assertTrue(start.y in startMinY..startMaxY)
                assertTrue(kotlin.math.abs(end.y - start.y) <= 24.001f)
                val dx = if (direction == HorizontalPagingDirection.LEFT) start.x - end.x else end.x - start.x
                val safeWidth = region.right - region.left
                assertTrue(dx in maxOf(260f, safeWidth * .95f)..(safeWidth * .98f))
                starts += start.y
                startsX += start.x
                distances += dx
            }
            assertTrue(starts.max() - starts.min() > 300f)
            assertTrue(startsX.max() > startsX.min())
            assertTrue(distances.max() > distances.min())
        }
        assertTrue(compile(ScreenRect(0, 100, 1080, 300), HorizontalPagingDirection.LEFT, 3)
            is GestureCommandCompilationResult.Rejected)
        assertTrue(compile(ScreenRect(100, 500, 300, 1300), HorizontalPagingDirection.RIGHT, 3)
            is GestureCommandCompilationResult.Rejected)
        // A narrower browser viewport uses its own safe width, not the full display.
        for (bounds in listOf(ScreenRect(100, 100, 628, 1700), ScreenRect(150, 100, 417, 1700))) {
            for (direction in HorizontalPagingDirection.entries) repeat(96) { seed ->
                val command = (compile(bounds, direction, seed) as GestureCommandCompilationResult.Compiled).command
                val width = command.validationRegion.right - command.validationRegion.left
                val start = requireNotNull(command.generatedStart)
                val end = requireNotNull(command.generatedEnd)
                val dx = if (direction == HorizontalPagingDirection.LEFT) start.first - end.first else end.first - start.first
                assertTrue(dx in maxOf(260f, width * .95f)..(width * .98f))
            }
        }
        // A 263px safe region cannot satisfy both the 260px minimum and 98% maximum.
        assertTrue(compile(ScreenRect(150, 500, 414, 1300), HorizontalPagingDirection.RIGHT, 3)
            is GestureCommandCompilationResult.Rejected)
    }

    @Test fun deviceCalibrationProducesBoundedNumericResult() {
        val samples = List(3) { List(8) { index -> index * 20L } }
        val result = GestureCalibration.evaluateSamples(samples)
        assertTrue(result.valid)
        assertEquals(20, result.medianIntervalMs)
        assertEquals(10f, result.recommendedFrequencyHz, 0.01f)
        assertFalse(GestureCalibration.evaluateSamples(emptyList()).valid)
    }

    @Test fun tapUsesOnlyTheInwardIntersectionAndRejectsUnsafeStroke() {
        val preferred = ScreenRect(100, 100, 500, 500)
        val target = ScreenRect(200, 200, 600, 600)
        val display = ScreenRect(0, 0, 450, 450)
        val intersection = ScreenRect(200, 200, 450, 450)
        val region = GestureGeometryPolicy.tapValidationRegion(intersection)!!
        val random = Random(19)
        repeat(32) {
            val point = GestureGeometryPolicy.sampleTapPoint(preferred, target, display, random)!!
            assertTrue(region.contains(point))
            val commands = GestureGeometryPolicy.createTapCommands(point, intersection, random)!!
            assertTrue(region.contains((commands.first() as GesturePathCommand.MoveTo).point))
            assertTrue(region.contains((commands.last() as GesturePathCommand.LineTo).point))
        }
        assertNull(GestureGeometryPolicy.createTapCommands(GesturePoint(200f, 200f), intersection))
        assertNull(GestureGeometryPolicy.sampleTapPoint(preferred, ScreenRect(700, 700, 800, 800), display))
        assertNull(GestureGeometryPolicy.sampleTapPoint(preferred, ScreenRect(220, 220, 221, 221), display))
    }

    @Test fun compiledTapAndSwipeStayInsideCallerSafeRectangles() {
        // An actual nearby popup projection: the caller's selected safe rectangles
        // end before the obstacle, rather than using the whole list or row.
        val target = ScreenRect(30, 347, 690, 523)
        val viewport = ScreenRect(0, 156, 720, 1310)
        val coordinates = GestureExecutionContext(metrics.toGestureCoordinateContext())
        val validator = GesturePolicyValidator { metrics }
        for ((intent, allowed) in listOf(
            GestureIntent.Tap(target, target, 90L) to target,
            GestureIntent.VerticalSwipe(viewport, VerticalSwipeDirection.UP, 520L) to viewport
        )) {
            var compiled = 0
            repeat(32) { seed ->
                val request = GestureIntentRequest("local-region", intent, coordinates)
                val validated = validator.validateRequest(request) as GestureRequestValidationResult.Accepted
                val decision = requireNotNull(GesturePolicyManager(DefaultGesturePolicySettingsProvider, Random(seed)).select(request))
                val result = GestureCommandCompiler({ metrics }, Random(seed)).compile(validated.request, decision)
                if (result is GestureCommandCompilationResult.Compiled) {
                    compiled++
                    val bounds = result.command.gesture.trajectoryBounds()
                    assertTrue(bounds.left >= allowed.left && bounds.top >= allowed.top &&
                        bounds.right <= allowed.right && bounds.bottom <= allowed.bottom)
                }
            }
            assertTrue(compiled > 0)
        }
    }

    @Test fun verticalSwipeKeepsDirectionAndContinuousPointer() {
        val bounds = ScreenRect(100, 100, 980, 1820)
        for (direction in GestureGeometryPolicy.VerticalSwipeDirection.values()) {
            val plan = GestureGeometryPolicy.createVerticalSwipe(bounds, direction, Random(7), 500L)!!
            assertTrue(if (direction == GestureGeometryPolicy.VerticalSwipeDirection.UP)
                plan.end.y < plan.start.y else plan.end.y > plan.start.y)
            assertTrue(plan.strokes.size > 1)
            assertFalse(plan.strokes.first().continuationOfPrevious)
            assertFalse(plan.strokes.last().willContinue)
            assertEquals(500L, plan.strokes.sumOf { it.durationMs })
            for ((previous, next) in plan.strokes.zipWithNext()) {
                assertTrue(previous.willContinue)
                assertTrue(next.continuationOfPrevious)
                assertEquals(previous.startDelayMs + previous.durationMs, next.startDelayMs)
            }
        }
        assertNull(GestureGeometryPolicy.createVerticalSwipe(ScreenRect(0, 0, 20, 20),
            GestureGeometryPolicy.VerticalSwipeDirection.UP))
    }

    @Test fun continuationGuardRejectsSkippedAndDuplicatePhysicalSegments() {
        val stages = java.util.concurrent.CopyOnWriteArrayList<Int>()
        val segmentFacts = java.util.concurrent.CopyOnWriteArrayList<GestureSegmentFact>()
        val done = CountDownLatch(1)
        val results = java.util.concurrent.LinkedBlockingQueue<GestureResult>()
        val port = object : GestureExecutionPort {
            override fun dispatchGesture(
                spec: GestureSpec, listener: GestureResultListener, commandId: String?,
                guard: GestureDispatchGuard, onPlatformDispatch: () -> Unit
            ): GestureSubmission {
                assertTrue(spec.willContinue)
                assertTrue(spec.additionalStrokes.isNotEmpty())
                assertFalse(guard.dispatchIfAllowed(1) { error("continuation before first") })
                assertTrue(guard.dispatchIfAllowed(0) { onPlatformDispatch(); true })
                checkNotNull(listener.onSegment)(0, 100L, null, null)
                checkNotNull(listener.onSegment)(0, 200L, GestureStatus.COMPLETED, null)
                assertFalse(guard.dispatchIfAllowed(0) { error("duplicate first") })
                if (spec.additionalStrokes.size > 1)
                    assertFalse(guard.dispatchIfAllowed(2) { error("skipped segment") })
                for (index in spec.additionalStrokes.indices) {
                    assertTrue(spec.additionalStrokes[index].continuationOfPrevious)
                    // Simulated completion; real Android receipt still requires device proof.
                    assertTrue(guard.dispatchIfAllowed(index + 1) { true })
                    checkNotNull(listener.onSegment)(index + 1, 300L + index * 200L, null, null)
                    checkNotNull(listener.onSegment)(index + 1, 400L + index * 200L, GestureStatus.COMPLETED, null)
                    assertFalse(guard.dispatchIfAllowed(index + 1) { error("duplicate segment") })
                }
                assertFalse(guard.dispatchIfAllowed(spec.additionalStrokes.size + 1) { error("past command end") })
                listener.onResult(GestureCompletion.COMPLETED)
                return GestureSubmission.ACCEPTED
            }
        }
        val visual = Visual(true)
        val requestGuard = GestureRequestGuard { _, _, index, action ->
            stages += index
            action {}
        }
        val engine = GestureEngine(
            { metrics }, port, visual, DefaultGesturePolicySettingsProvider, Random(7)
        )
        try {
            val swipe = request("continued").copy(intent = GestureIntent.VerticalSwipe(
                ScreenRect(100, 100, 980, 1820), VerticalSwipeDirection.UP, 520
            ))
            assertTrue(engine.submit(swipe, requestGuard, object : GestureListener {
                override fun onResult(result: GestureResult) { results.add(result); done.countDown() }
                override val onSegmentFact: (String, GestureSegmentFact) -> Unit = { id, fact ->
                    assertEquals(swipe.id, id)
                    segmentFacts.add(fact)
                }
            }))
            assertTrue(done.await(8, TimeUnit.SECONDS))
            val receipt = results.single()
            assertEquals(GestureStatus.COMPLETED, receipt.status)
            val spec = requireNotNull(visual.shown).gesture
            val start = (spec.commands.first() as GesturePathCommand.MoveTo).point
            val end = (spec.additionalStrokes.last().commands.last() as GesturePathCommand.CubicTo).end
            assertEquals(start.x to start.y, receipt.generatedStart)
            assertEquals(end.x to end.y, receipt.generatedEnd)
            assertTrue(stages.size > 1)
            assertEquals(stages.indices.toList(), stages.toList())
            assertEquals(stages.size * 2, segmentFacts.size)
            assertEquals(stages.toList(), segmentFacts.filter { it.status == null }.map { it.index })
            assertTrue(segmentFacts.filter { it.status != null }.all { it.status == GestureStatus.COMPLETED })
            assertEquals(receipt.generatedStart, segmentFacts.first().generatedStart)
            assertEquals(receipt.generatedEnd, segmentFacts.first().generatedEnd)
            val durations = listOf(spec.durationMs) + spec.additionalStrokes.map { it.durationMs }
            assertEquals(durations, segmentFacts.filter { it.status == null }.map { it.segmentDurationMs })
            assertTrue(segmentFacts.all { it.plannedDurationMs == durations.sum() })
            assertEquals(100L, segmentFacts.first().elapsedMs)
            assertEquals(200L, segmentFacts[1].elapsedMs)
        } finally { engine.close() }
    }

    @Test fun boundedWaitsRejectInvalidProfiles() {
        val random = Random(11)
        for (kind in GestureTimeDistributionKind.values()) {
            val profile = GestureTimeDistributionProfile(kind = kind)
            repeat(16) {
                val value = GestureTimeDistributionPolicy.sampleMillis(profile, random)
                assertNotNull(value)
                assertTrue(value!! in profile.minimumMs..profile.maximumMs)
            }
        }
        assertNull(GestureTimeDistributionPolicy.sampleMillis(
            GestureTimeDistributionProfile(minimumMs = -1L)))
        assertEquals(0L, GestureTimeDistributionPolicy.sampleMillis(
            GestureTimeDistributionProfile(enabled = false)))
    }

    @Test fun retainedPointerReleaseEvidenceDoesNotReplaceCommandReceiptOrDrain() {
        val listeners = java.util.concurrent.LinkedBlockingQueue<GestureResultListener>()
        val results = java.util.concurrent.LinkedBlockingQueue<GestureResult>()
        val drained = java.util.concurrent.LinkedBlockingQueue<String>()
        val evidence = java.util.concurrent.LinkedBlockingQueue<GestureSegmentFact>()
        val limits = java.util.concurrent.LinkedBlockingQueue<Long>()
        val port = object : GestureExecutionPort {
            override fun dispatchGesture(spec: GestureSpec, listener: GestureResultListener,
                commandId: String?, guard: GestureDispatchGuard, onPlatformDispatch: () -> Unit): GestureSubmission {
                assertTrue(spec.willContinue)
                assertTrue(guard.dispatchIfAllowed(0) { onPlatformDispatch(); true })
                checkNotNull(listener.onSegment)(0, 5L, null, null)
                checkNotNull(listener.onSegment)(0, 100L, GestureStatus.COMPLETED, null)
                // A guard refusal is not another spatial platform dispatch.
                assertFalse(guard.dispatchIfAllowed(1) { error("revoked continuation reached platform") })
                listeners.add(listener)
                return GestureSubmission.ACCEPTED
            }
        }
        val requestGuard = GestureRequestGuard { _, _, index, action -> index == 0 && action {} }
        val engine = GestureEngine({ metrics }, port, Visual(true),
            DefaultGesturePolicySettingsProvider, Random(7))
        try {
            val swipe = request("release-evidence").copy(intent = GestureIntent.VerticalSwipe(
                ScreenRect(100, 100, 980, 1820), VerticalSwipeDirection.UP, 520))
            val listener = object : GestureListener {
                override fun onResult(result: GestureResult) { results.add(result) }
                override fun onDrained(id: String) { drained.add(id) }
                override fun onReceiptWaitStarted(id: String, limitMs: Long) { limits.add(limitMs) }
                override val onSegmentFact: (String, GestureSegmentFact) -> Unit = { id, fact ->
                    assertEquals(swipe.id, id)
                    evidence.add(fact)
                }
            }
            for (terminal in listOf(GestureStatus.COMPLETED, GestureStatus.CANCELLED)) {
                assertTrue(engine.submit(swipe, requestGuard, listener))
                val physical = listeners.poll(8, TimeUnit.SECONDS) ?: error("Missing physical listener")
                val accepted = evidence.poll(8, TimeUnit.SECONDS) ?: error("Missing accepted segment")
                assertEquals(GestureStatus.COMPLETED, evidence.poll(8, TimeUnit.SECONDS)?.status)
                assertEquals(accepted.plannedDurationMs + 3000L, limits.poll(8, TimeUnit.SECONDS))
                val report = checkNotNull(physical.onSegment)
                report(0, 101L, null, "POINTER_RELEASE_ACCEPTED")
                val release = evidence.poll(1, TimeUnit.SECONDS) ?: error("Missing release dispatch")
                assertNull(release.status)
                assertEquals("POINTER_RELEASE_ACCEPTED", release.pointerReleaseReason)
                assertTrue(results.isEmpty())
                assertTrue(drained.isEmpty())
                report(0, 102L, terminal, "POINTER_RELEASE_${terminal.name}")
                val result = evidence.poll(1, TimeUnit.SECONDS) ?: error("Missing release result")
                assertEquals(terminal, result.status)
                assertEquals("POINTER_RELEASE_${terminal.name}", result.pointerReleaseReason)
                assertNull(result.generatedStart)
                assertNull(result.generatedEnd)
                assertTrue("Evidence alone cannot settle a command", results.isEmpty())
                assertTrue(drained.isEmpty())
                // Both actual release callback outcomes terminate the interrupted
                // logical command as CANCELLED, not successful spatial movement.
                physical.onResult(GestureCompletion.CANCELLED)
                assertEquals(GestureStatus.CANCELLED, results.poll(8, TimeUnit.SECONDS)?.status)
                assertEquals(swipe.id, drained.poll(8, TimeUnit.SECONDS))
            }
            assertTrue(engine.submit(swipe, requestGuard, listener))
            val physical = listeners.poll(8, TimeUnit.SECONDS) ?: error("Missing physical listener")
            val accepted = evidence.poll(8, TimeUnit.SECONDS) ?: error("Missing accepted segment")
            val completed = evidence.poll(8, TimeUnit.SECONDS) ?: error("Missing segment receipt")
            assertNull(accepted.status)
            assertEquals(GestureStatus.COMPLETED, completed.status)
            assertEquals(accepted.plannedDurationMs + 3000L, limits.poll(8, TimeUnit.SECONDS))
            val report = checkNotNull(physical.onSegment)
            // These are independent simulated platform outcomes; the adapter's
            // actual dispatch/callback behavior still requires device evidence.
            report(0, 101L, GestureStatus.NOT_DISPATCHED, "POINTER_RELEASE_REFUSED")
            val refused = evidence.poll(1, TimeUnit.SECONDS) ?: error("Missing release refusal")
            assertEquals("POINTER_RELEASE_REFUSED", refused.pointerReleaseReason)
            assertEquals(GestureStatus.NOT_DISPATCHED, refused.status)
            assertEquals(0, refused.index)
            assertEquals(1L, refused.segmentDurationMs)
            assertEquals(accepted.plannedDurationMs, refused.plannedDurationMs)
            assertNull(refused.generatedStart)
            assertNull(refused.generatedEnd)
            assertTrue(results.isEmpty())
            assertTrue(drained.isEmpty())
            // No terminal platform callback after a refusal: the original
            // timeout must leave the slot occupied, not report completion.
            val unknown = results.poll(8, TimeUnit.SECONDS) ?: error("Missing original timeout")
            assertEquals(GestureStatus.UNKNOWN, unknown.status)
            assertEquals("platform_callback_timeout", unknown.reason)
            assertTrue(drained.isEmpty())
            assertEquals(accepted.generatedStart, unknown.generatedStart)
            assertEquals(accepted.generatedEnd, unknown.generatedEnd)
            // Refused release has no trusted terminal receipt. Only disposal
            // drains this simulated host, retaining the original UNKNOWN result.
            engine.close()
            assertEquals(swipe.id, drained.poll(8, TimeUnit.SECONDS))
            assertTrue(results.isEmpty())
        } finally { engine.close() }
    }

    @Test fun interruptedContinuationWithoutSegmentConsumerRetainsSlotUntilTerminalReceipt() {
        val calls = java.util.concurrent.LinkedBlockingQueue<Pair<String, GestureResultListener>>()
        val results = java.util.concurrent.LinkedBlockingQueue<GestureResult>()
        val drained = java.util.concurrent.LinkedBlockingQueue<String>()
        val limits = java.util.concurrent.LinkedBlockingQueue<Long>()
        val port = object : GestureExecutionPort {
            override fun dispatchGesture(spec: GestureSpec, listener: GestureResultListener,
                commandId: String?, guard: GestureDispatchGuard, onPlatformDispatch: () -> Unit): GestureSubmission {
                assertNull(listener.onSegment)
                assertTrue(guard.dispatchIfAllowed(0) { onPlatformDispatch(); true })
                if (spec.willContinue) {
                    assertFalse(guard.dispatchIfAllowed(1) { error("revoked continuation reached platform") })
                }
                calls.add(checkNotNull(commandId) to listener)
                return GestureSubmission.ACCEPTED
            }
        }
        val requestGuard = GestureRequestGuard { _, _, index, action -> index == 0 && action {} }
        val engine = GestureEngine({ metrics }, port, Visual(true),
            DefaultGesturePolicySettingsProvider, Random(7))
        fun listener() = object : GestureListener {
            override fun onResult(result: GestureResult) { results.add(result) }
            override fun onDrained(id: String) { drained.add(id) }
            override fun onReceiptWaitStarted(id: String, limitMs: Long) { limits.add(limitMs) }
        }
        fun swipe(id: String) = request(id).copy(intent = GestureIntent.VerticalSwipe(
            ScreenRect(100, 100, 980, 1820), VerticalSwipeDirection.UP, 520))
        try {
            assertTrue(engine.submit(swipe("interrupted"), requestGuard, listener()))
            val interrupted = requireNotNull(calls.poll(8, TimeUnit.SECONDS))
            assertEquals("interrupted", interrupted.first)
            assertTrue(requireNotNull(limits.poll(8, TimeUnit.SECONDS)) > 3000L)
            assertTrue(results.isEmpty() && drained.isEmpty())
            // The platform adapter maps both terminal release callbacks to CANCELLED.
            interrupted.second.onResult(GestureCompletion.CANCELLED)
            assertEquals(GestureStatus.CANCELLED, results.poll(8, TimeUnit.SECONDS)?.status)
            assertEquals("interrupted", drained.poll(8, TimeUnit.SECONDS))

            assertTrue(engine.submit(swipe("release-unconfirmed"), requestGuard, listener()))
            val unconfirmed = requireNotNull(calls.poll(8, TimeUnit.SECONDS))
            assertEquals("release-unconfirmed", unconfirmed.first)
            assertTrue(requireNotNull(limits.poll(8, TimeUnit.SECONDS)) > 3000L)
            assertTrue(engine.submit(request("successor"), requestGuard, listener()))
            // An absent terminal callback cannot release the physical slot.
            val unknown = requireNotNull(results.poll(8, TimeUnit.SECONDS))
            assertEquals("release-unconfirmed", unknown.id)
            assertEquals(GestureStatus.UNKNOWN, unknown.status)
            assertEquals("platform_callback_timeout", unknown.reason)
            assertTrue(drained.isEmpty() && calls.isEmpty())
            unconfirmed.second.onResult(GestureCompletion.CANCELLED)
            assertEquals("release-unconfirmed", drained.poll(8, TimeUnit.SECONDS))
            val successor = requireNotNull(calls.poll(8, TimeUnit.SECONDS))
            assertEquals("successor", successor.first)
            assertTrue(requireNotNull(limits.poll(8, TimeUnit.SECONDS)) > 3000L)
            unconfirmed.second.onResult(GestureCompletion.COMPLETED)
            successor.second.onResult(GestureCompletion.COMPLETED)
            val completed = requireNotNull(results.poll(8, TimeUnit.SECONDS))
            assertEquals("successor", completed.id)
            assertEquals(GestureStatus.COMPLETED, completed.status)
            assertEquals("successor", drained.poll(8, TimeUnit.SECONDS))
            assertTrue(results.isEmpty() && drained.isEmpty())
        } finally { engine.close() }
    }

    @Test fun queuedCancellationAndPlatformReceiptKeepExecutionSerial() {
        val calls = java.util.concurrent.LinkedBlockingQueue<Pair<String, GestureResultListener>>()
        val results = java.util.concurrent.LinkedBlockingQueue<GestureResult>()
        val drained = java.util.concurrent.LinkedBlockingQueue<String>()
        val limits = java.util.concurrent.LinkedBlockingQueue<Pair<String, Long>>()
        val expected = java.util.concurrent.ConcurrentHashMap<String, Long>()
        fun listener() = object : GestureListener {
            override fun onResult(result: GestureResult) { results.add(result) }
            override fun onDrained(id: String) { drained.add(id) }
            override fun onReceiptWaitStarted(id: String, limitMs: Long) { limits.add(id to limitMs) }
        }
        val port = object : GestureExecutionPort {
            override fun dispatchGesture(spec: GestureSpec, listener: GestureResultListener,
                commandId: String?, guard: GestureDispatchGuard, onPlatformDispatch: () -> Unit): GestureSubmission {
                val accepted = guard.dispatchIfAllowed(0) {
                    onPlatformDispatch()
                    val id = checkNotNull(commandId)
                    // Receipt and drain consumers alone must not install diagnostic work.
                    assertNull(listener.onSegment)
                    expected[id] = (listOf(spec.startDelayMs + spec.durationMs) +
                        spec.additionalStrokes.map { it.startDelayMs + it.durationMs }).max() + 3000L
                    calls.add(id to listener)
                    true
                }
                return if (accepted) GestureSubmission.ACCEPTED else GestureSubmission.DEFERRED_NOT_READY
            }
        }
        val requestGuard = GestureRequestGuard { _, _, _, action -> action {} }
        val engine: GestureApi = GestureEngine(
            { metrics }, port, Visual(true), DefaultGesturePolicySettingsProvider, Random(3))
        fun nextResult() = results.poll(8, TimeUnit.SECONDS) ?: error("Missing terminal receipt")
        fun nextCall() = calls.poll(8, TimeUnit.SECONDS) ?: error("Missing platform submission")
        try {
            assertTrue(engine.submit(request("first"), requestGuard, listener()))
            val first = nextCall()
            assertEquals("first", first.first)
            assertEquals("first" to expected.getValue("first"), limits.poll(8, TimeUnit.SECONDS))
            assertFalse(engine.submit(request("first"), requestGuard) { results.add(it) })
            assertTrue(engine.submit(request("discard"), requestGuard, listener()))
            assertTrue(engine.submit(request("second"), requestGuard, listener()))
            assertTrue(engine.cancel("discard"))
            val discarded = nextResult()
            assertEquals("discard", discarded.id)
            assertEquals(GestureStatus.NOT_DISPATCHED, discarded.status)
            assertTrue("Second command dispatched before first receipt", calls.isEmpty())
            first.second.onResult(GestureCompletion.CANCELLED)
            val cancelled = nextResult()
            assertEquals("first", cancelled.id)
            assertEquals(GestureStatus.CANCELLED, cancelled.status)
            val second = nextCall()
            assertEquals("second", second.first)
            assertEquals("second" to expected.getValue("second"), limits.poll(8, TimeUnit.SECONDS))
            assertTrue(limits.isEmpty())
            first.second.onResult(GestureCompletion.COMPLETED)
            second.second.onResult(GestureCompletion.COMPLETED)
            val completed = nextResult()
            assertEquals("second", completed.id)
            assertEquals(GestureStatus.COMPLETED, completed.status)
            assertTrue("Late callback produced another result", results.isEmpty())
            assertEquals(listOf("discard", "first", "second"),
                List(3) { drained.poll(8, TimeUnit.SECONDS) })
            assertTrue(drained.isEmpty())
            // The same physical engine must consult only the guard supplied with each request.
            val deniedGuard = GestureRequestGuard { actual, _, _, _ ->
                assertEquals("denied", actual.id)
                false
            }
            assertTrue(engine.submit(request("denied"), deniedGuard, listener()))
            val denied = nextResult()
            assertEquals("denied", denied.id)
            assertEquals(GestureStatus.NOT_DISPATCHED, denied.status)
            assertEquals("denied", drained.poll(8, TimeUnit.SECONDS))
            assertTrue(calls.isEmpty())
            assertTrue(limits.isEmpty())
            assertTrue(engine.submit(request("caller-cancelled"), requestGuard, listener()))
            val callerCancelled = nextCall()
            assertEquals("caller-cancelled", callerCancelled.first)
            assertEquals("caller-cancelled" to expected.getValue("caller-cancelled"), limits.poll(8, TimeUnit.SECONDS))
            assertTrue(engine.cancel("caller-cancelled"))
            callerCancelled.second.onResult(GestureCompletion.COMPLETED)
            val cancelledByCaller = nextResult()
            assertEquals("caller-cancelled", cancelledByCaller.id)
            assertEquals(GestureStatus.CANCELLED, cancelledByCaller.status)
            assertEquals("caller_cancelled:platform-COMPLETED", cancelledByCaller.reason)
            assertFalse(cancelledByCaller.faultConfirmed)
            assertEquals("caller-cancelled", drained.poll(8, TimeUnit.SECONDS))
            assertTrue(results.isEmpty())
            assertTrue(drained.isEmpty())
        } finally { engine.close() }
    }
    
    @Test fun unknownReceiptKeepsPhysicalSlotUntilLateTerminalDrain() {
        val callbacks = java.util.concurrent.LinkedBlockingQueue<GestureResultListener>()
        val results = java.util.concurrent.LinkedBlockingQueue<GestureResult>()
        val drained = java.util.concurrent.LinkedBlockingQueue<String>()
        val port = object : GestureExecutionPort {
            override fun dispatchGesture(spec: GestureSpec, listener: GestureResultListener,
                commandId: String?, guard: GestureDispatchGuard, onPlatformDispatch: () -> Unit): GestureSubmission {
                val attempted = guard.dispatchIfAllowed(0) {
                    onPlatformDispatch()
                    callbacks.add(listener)
                    true
                }
                return if (attempted) GestureSubmission.REJECTED else GestureSubmission.DEFERRED_NOT_READY
            }
        }
        val requestGuard = GestureRequestGuard { _, _, _, action -> action {} }
        val engine: GestureApi = GestureEngine(
            { metrics }, port, Visual(true), DefaultGesturePolicySettingsProvider, Random(3))
        try {
            assertTrue(engine.submit(request("unknown"), requestGuard, object : GestureListener {
                override fun onResult(result: GestureResult) { results.add(result) }
                override fun onDrained(id: String) { drained.add(id) }
            }))
            val callback = callbacks.poll(8, TimeUnit.SECONDS) ?: error("Missing dispatch")
            assertEquals(GestureStatus.UNKNOWN, results.poll(8, TimeUnit.SECONDS)?.status)
            assertTrue(drained.isEmpty())
            callback.onResult(GestureCompletion.CANCELLED)
            assertEquals("unknown", drained.poll(8, TimeUnit.SECONDS))
            assertTrue(results.isEmpty())
            callback.onResult(GestureCompletion.COMPLETED)
            assertTrue(drained.isEmpty())
        } finally { engine.close() }
    }

}
