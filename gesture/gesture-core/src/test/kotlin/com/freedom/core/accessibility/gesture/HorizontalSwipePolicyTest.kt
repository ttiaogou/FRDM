package com.freedom.core.accessibility.gesture

import com.freedom.core.accessibility.api.GesturePathCommand
import com.freedom.core.accessibility.api.GesturePoint
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HorizontalSwipePolicyTest {
    @Test
    fun bothDirectionsStayBoundedAndMeetMinimumDistance() {
        for (direction in HorizontalDirection.entries) {
            val config = config(direction)
            repeat(32) { seed ->
                val stroke = requireNotNull(HorizontalSwipePolicy.createSwipe(config, Random(seed)))
                val start = (stroke.commands.first() as GesturePathCommand.MoveTo).point
                val segments = stroke.commands.drop(1).map { it as GesturePathCommand.CubicTo }
                val end = segments.last().end
                val distance = when (direction) {
                    HorizontalDirection.LEFT_TO_RIGHT -> end.x - start.x
                    HorizontalDirection.RIGHT_TO_LEFT -> start.x - end.x
                }
                val points = listOf(start) + segments.flatMap { listOf(it.control1, it.control2, it.end) }

                assertTrue(distance >= config.minSwipeDistance)
                assertEquals(config.segments, segments.size)
                assertTrue(points.all { it.isInside(config) })
                assertTrue(stroke.durationMs in 120L..1200L)
                assertEquals(0L, stroke.startDelayMs)
                assertTrue(!stroke.continuationOfPrevious)
                assertTrue(!stroke.willContinue)
            }
        }
    }

    @Test
    fun invalidConfigurationIsRejectedWithoutFallbackGeometry() {
        val config = config(HorizontalDirection.LEFT_TO_RIGHT)

        val invalidConfigurations = listOf(
            "insufficient horizontal range" to config.copy(maxX = 200f),
            "non-finite base Y" to config.copy(baseY = Float.NaN),
            "zero segments" to config.copy(segments = 0),
            "zero minimum speed" to config.copy(minSpeedPxPerMs = 0f)
        )
        for ((caseName, invalid) in invalidConfigurations) {
            assertNull(caseName, HorizontalSwipePolicy.createSwipe(invalid, Random(1)))
        }
    }

    private fun config(direction: HorizontalDirection) = HorizontalSwipeConfig(
        direction = direction,
        minX = 20f,
        maxX = 700f,
        minY = 100f,
        maxY = 500f,
        baseY = 300f
    )

    private fun GesturePoint.isInside(config: HorizontalSwipeConfig): Boolean =
        x.isFinite() && y.isFinite() &&
            x in config.minX..config.maxX && y in config.minY..config.maxY

    @Test
    fun seededHorizontalGeometryIsRepeatable() {
        val configuration = config(HorizontalDirection.LEFT_TO_RIGHT)
        val first = requireNotNull(HorizontalSwipePolicy.createSwipe(configuration, Random(42)))
        assertEquals(first, HorizontalSwipePolicy.createSwipe(configuration, Random(42)))
        assertTrue(first != HorizontalSwipePolicy.createSwipe(configuration, Random(43)))
    }

}
