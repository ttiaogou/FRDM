package com.freedom.core.accessibility.gesture

import com.freedom.core.accessibility.api.GesturePathCommand
import com.freedom.core.accessibility.api.GesturePoint
import com.freedom.core.accessibility.api.ScreenRect
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureGeometryPolicyTest {
    @Test
    fun safeTapSamplingStaysInsideTheVerifiedIntersection() {
        val preferred = ScreenRect(100, 200, 400, 500)
        val target = ScreenRect(120, 180, 360, 460)
        val display = ScreenRect(0, 0, 720, 1600)
        val sharedBounds = ScreenRect(120, 200, 360, 460)
        val safeRegion = requireNotNull(GestureGeometryPolicy.tapValidationRegion(sharedBounds))

        repeat(128) { seed ->
            val point = requireNotNull(
                GestureGeometryPolicy.sampleTapPoint(preferred, target, display, Random(seed))
            )
            assertTrue(point.x in safeRegion.left..safeRegion.right)
            assertTrue(point.y in safeRegion.top..safeRegion.bottom)
            val stroke = requireNotNull(GestureGeometryPolicy.createTapCommands(point, sharedBounds, Random(seed)))
            assertEquals(2, stroke.size)
            val end = (stroke.last() as GesturePathCommand.LineTo).point
            assertTrue(safeRegion.contains(end))
        }

        assertNull(
            GestureGeometryPolicy.sampleTapPoint(
                preferredBounds = ScreenRect(0, 0, 20, 20),
                targetBounds = ScreenRect(30, 30, 40, 40),
                displayBounds = display,
                random = Random(1)
            )
        )
    }

    @Test
    fun verticalSwipeStaysBoundedAndKeepsOneContinuousFivePhaseStroke() {
        val bounds = ScreenRect(0, 0, 1080, 2400)
        val durationMs = 600L
        val plan = requireNotNull(
            GestureGeometryPolicy.createVerticalSwipe(
                bounds = bounds,
                direction = GestureGeometryPolicy.VerticalSwipeDirection.UP,
                random = Random(778),
                durationMs = durationMs
            )
        )

        assertEquals(5, plan.strokes.size)
        assertEquals(durationMs, plan.strokes.sumOf { it.durationMs })
        assertTrue(plan.start.y > plan.end.y)
        assertTrue(plan.strokes.first().willContinue)
        assertTrue(plan.strokes.drop(1).all { it.continuationOfPrevious })
        assertTrue(plan.strokes.dropLast(1).all { it.willContinue })
        assertTrue(!plan.strokes.last().willContinue)

        val pathPoints = plan.strokes.flatMap { stroke ->
            stroke.commands.flatMap { command ->
                when (command) {
                    is GesturePathCommand.MoveTo -> listOf(command.point)
                    is GesturePathCommand.LineTo -> listOf(command.point)
                    is GesturePathCommand.CubicTo -> listOf(command.control1, command.control2, command.end)
                }
            }
        }
        assertTrue(pathPoints.isNotEmpty())
        assertTrue(pathPoints.all { it.isInside(plan.safeBounds) })
        assertEquals(plan.start, plan.strokes.first().commands.first().pointOrNull())
    }

    private fun GesturePoint.isInside(bounds: ScreenRect): Boolean =
        x >= bounds.left && x < bounds.right && y >= bounds.top && y < bounds.bottom

    private fun GesturePathCommand.pointOrNull(): GesturePoint? = when (this) {
        is GesturePathCommand.MoveTo -> point
        is GesturePathCommand.LineTo -> point
        is GesturePathCommand.CubicTo -> end
    }

    // Independent behavior boundaries, retaining the existing regression entry.
    @Test
    fun safeDisplayBoundsReserveConservativeSystemEdgeBands() = InwardBoundsFixture().safeDisplayBoundsReserveConservativeSystemEdgeBands()

    @Test
    fun tapStrokeRejectsPointsOutsideTheInwardSafeRegion() = InwardBoundsFixture().tapStrokeRejectsPointsOutsideTheInwardSafeRegion()

    private class InwardBoundsFixture {
        fun safeDisplayBoundsReserveConservativeSystemEdgeBands() {
            val safe = GestureGeometryPolicy.safeDisplayBounds(
                displayBounds = ScreenRect(0, 0, 1080, 2400),
                density = 3f
            )

            assertEquals(ScreenRect(72, 72, 1008, 2328), safe)
            assertNull(GestureGeometryPolicy.safeDisplayBounds(ScreenRect(0, 0, 80, 80), 3f))
        }

        fun tapStrokeRejectsPointsOutsideTheInwardSafeRegion() {
            val bounds = ScreenRect(100, 200, 300, 280)
            val nearEdge = GesturePoint(101f, 201f)

            assertNull(GestureGeometryPolicy.createTapCommands(nearEdge, bounds, Random(9)))
        }

        private fun GesturePoint.isWithin(bounds: ScreenRect): Boolean =
            x >= bounds.left && x <= bounds.right - 1 &&
                y >= bounds.top && y <= bounds.bottom - 1
    }
}
