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

class GestureDynamicsPolicyTest {
    @Test
    fun trajectoryFamiliesProduceBoundedContinuousPlans() {
        val bounds = ScreenRect(0, 0, 1080, 1920)
        val durationMs = 620L

        GestureTrajectoryKind.entries.forEachIndexed { index, trajectory ->
            val plan = GestureDynamicsPolicy.createSwipe(
                bounds = bounds,
                baseAngleDegrees = -90f,
                durationMs = durationMs,
                trajectory = trajectory,
                direction = GestureDirectionProfile(curveAmplitudePx = 18f),
                motion = GestureMotionProfile(maximumVelocityPxPerSecond = 8_000f),
                randomization = GestureSwipeRandomizationProfile.DETERMINISTIC,
                random = Random(index),
                sampleCount = 100
            )

            assertNotNull("trajectory=$trajectory", plan)
            val result = requireNotNull(plan)
            assertEquals(trajectory, result.trajectory)
            assertEquals(durationMs, result.totalDurationMs)
            assertTrue(result.strokes.size >= 5)
            assertTrue(result.strokes.first().startDelayMs == 0L)
            assertTrue(result.strokes.drop(1).all { it.continuationOfPrevious })
            assertTrue(!result.strokes.last().willContinue)

            val points = result.strokes.flatMap { stroke ->
                stroke.commands.flatMap { command ->
                    when (command) {
                        is GesturePathCommand.MoveTo -> listOf(command.point)
                        is GesturePathCommand.LineTo -> listOf(command.point)
                        is GesturePathCommand.CubicTo -> listOf(command.control1, command.control2, command.end)
                    }
                }
            }
            assertTrue("trajectory=$trajectory emitted no path", points.isNotEmpty())
            assertTrue("trajectory=$trajectory escaped safe bounds", points.all { it.isInside(result.safeBounds) })
            assertTrue(result.motion.maximumVelocityPxPerSecond <= 8_000f)
        }
    }

    @Test
    fun infeasibleKinematicConstraintsAreRejected() {
        val plan = GestureDynamicsPolicy.createSwipe(
            bounds = ScreenRect(0, 0, 1080, 1920),
            baseAngleDegrees = -90f,
            durationMs = 100L,
            trajectory = GestureTrajectoryKind.FIXED_CUBIC_BEZIER,
            direction = GestureDirectionProfile(),
            motion = GestureMotionProfile(
                mode = GestureMotionMode.KINEMATIC_LIMITED,
                maximumVelocityPxPerSecond = 100f,
                accelerationPxPerSecondSquared = 100f,
                decelerationPxPerSecondSquared = 100f
            ),
            randomization = GestureSwipeRandomizationProfile.DETERMINISTIC,
            random = Random(1)
        )

        assertNull(plan)
    }

    private fun GesturePoint.isInside(bounds: ScreenRect): Boolean =
        x >= bounds.left && x <= bounds.right - 1 &&
            y >= bounds.top && y <= bounds.bottom - 1
}
