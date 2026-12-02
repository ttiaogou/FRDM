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
import org.junit.Assert.assertFalse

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

    // Independent behavior boundaries, retaining the existing regression entry.
    @Test
    fun axisConstraintRejectsIncompatibleDirection() = MotionSafetyFixture().axisConstraintRejectsIncompatibleDirection()

    @Test
    fun kinematicModeHonorsStartPeakReleaseAndAccelerationConstraints() = MotionSafetyFixture().kinematicModeHonorsStartPeakReleaseAndAccelerationConstraints()

    @Test
    fun failedPauseDistributionRejectsTheSwipeInsteadOfFallingBackToFixedDuration() = MotionSafetyFixture().failedPauseDistributionRejectsTheSwipeInsteadOfFallingBackToFixedDuration()

    @Test
    fun touchProfileIsValidatedButAccessibilityCapabilityRemainsExplicitlyUnsupported() = MotionSafetyFixture().touchProfileIsValidatedButAccessibilityCapabilityRemainsExplicitlyUnsupported()

    private class MotionSafetyFixture {
        private val bounds = ScreenRect(0, 0, 1080, 1920)

        private val duration = 620L

        fun axisConstraintRejectsIncompatibleDirection() {
            val plan = GestureDynamicsPolicy.createSwipe(
                bounds = bounds,
                baseAngleDegrees = 45f,
                durationMs = 620L,
                trajectory = GestureTrajectoryKind.FIXED_CUBIC_BEZIER,
                direction = GestureDirectionProfile(axis = GestureAxis.HORIZONTAL, baseAngleDegrees = 45f),
                motion = GestureMotionProfile(maximumVelocityPxPerSecond = 8_000f),
                random = Random(8)
            )
            assertEquals(null, plan)
        }

        fun kinematicModeHonorsStartPeakReleaseAndAccelerationConstraints() {
            val plan = GestureDynamicsPolicy.createSwipe(
                bounds = bounds,
                baseAngleDegrees = -90f,
                durationMs = 620L,
                trajectory = GestureTrajectoryKind.RANDOMIZED_CUBIC_BEZIER,
                direction = GestureDirectionProfile(),
                motion = GestureMotionProfile(
                    mode = GestureMotionMode.KINEMATIC_LIMITED,
                    initialVelocityPxPerSecond = 100f,
                    maximumVelocityPxPerSecond = 4_000f,
                    releaseVelocityPxPerSecond = 80f,
                    accelerationPxPerSecondSquared = 20_000f,
                    decelerationPxPerSecondSquared = 18_000f
                ),
                randomization = GestureSwipeRandomizationProfile.DETERMINISTIC,
                random = Random(13)
            )
            assertNotNull(plan)
            assertEquals(100f, plan!!.motion.initialVelocityPxPerSecond, 0.01f)
            assertEquals(80f, plan.motion.releaseVelocityPxPerSecond, 0.01f)
            assertTrue(plan.motion.maximumVelocityPxPerSecond in 100f..4_000f)
            assertEquals(20_000f, plan.motion.accelerationPxPerSecondSquared, 0.01f)
            assertEquals(18_000f, plan.motion.decelerationPxPerSecondSquared, 0.01f)
        }

        fun failedPauseDistributionRejectsTheSwipeInsteadOfFallingBackToFixedDuration() {
            val profile = GestureTimeDistributionProfile(
                kind = GestureTimeDistributionKind.TRUNCATED_NORMAL,
                centerMs = 100.0,
                standardDeviationMs = 1_000_000_000.0,
                minimumMs = 90L,
                maximumMs = 110L
            )
            assertTrue(profile.isValid())
            val plan = GestureDynamicsPolicy.createSwipe(
                bounds = bounds,
                baseAngleDegrees = -90f,
                durationMs = duration,
                trajectory = GestureTrajectoryKind.FIXED_CUBIC_BEZIER,
                direction = GestureDirectionProfile(),
                motion = GestureMotionProfile(maximumVelocityPxPerSecond = 8_000f),
                pause = GesturePauseProfile(
                    enabled = true,
                    probability = 1f,
                    durationMs = 80L,
                    durationDistribution = profile
                ),
                randomization = GestureSwipeRandomizationProfile.DETERMINISTIC,
                random = Random(4)
            )
            assertEquals(null, plan)
        }

        fun touchProfileIsValidatedButAccessibilityCapabilityRemainsExplicitlyUnsupported() {
            assertTrue(GestureTouchProfile(pressure = 0.7f, contactWidthPx = 10f, contactHeightPx = 15f).isValid())
            assertFalse(GestureTouchProfile(pressure = 1.5f).isValid())
            val report = GesturePlatformCapabilityReport.ACCESSIBILITY_SERVICE
            assertFalse(report.pressureInjectionSupported)
            assertFalse(report.contactAreaInjectionSupported)
            assertFalse(report.toolTypeInjectionSupported)
            assertFalse(report.postReleaseInertiaControllable)
            assertTrue(report.continuedStrokeSupported)
        }
    }
}
