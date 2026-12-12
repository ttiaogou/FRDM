package com.freedom.core.accessibility.gesture

import com.freedom.core.accessibility.api.GestureSpec
import com.freedom.core.accessibility.api.GesturePathCommand
import com.freedom.core.accessibility.api.ScreenRect
import java.util.Collections
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Immutable command shared by the executor and visualizer.
 *
 * The constructor is internal to :gesture-runtime. Other modules may inspect the exact command for
 * visualization, but cannot construct or copy an executable command. The path lists are defensive
 * immutable snapshots so the validation receipt cannot be invalidated after approval.
 */
internal class GestureCommand(
    val id: String,
    val kind: GestureKind,
    gesture: GestureSpec,
    /** Immutable coordinate region checked again by the serial executor before visualization/dispatch. */
    val validationRegion: GestureCoordinateRegion,
    /** Exact runtime/window/display snapshot shared by the request, preview and platform dispatch. */
    val executionContext: GestureExecutionContext,
    val description: String = "",
    /** Runtime-sampled delay before the single Android dispatch call; never a second dispatch path. */
    val preDispatchDelayMs: Long = 0L,
    /** Descriptive only: not injectable through AccessibilityService.dispatchGesture(). */
    internal val touchProfile: GestureTouchProfile = GestureTouchProfile(),
    internal val platformCapabilities: GesturePlatformCapabilityReport =
        GesturePlatformCapabilityReport.ACCESSIBILITY_SERVICE,
    /** Kinematic metadata describes release velocity; post-release fling remains target-app owned. */
    internal val releaseVelocityPxPerSecond: Float = 0f,
    /** Advisory fling prediction only; the host app controls post-UP scrolling. */
    internal val inertiaEstimate: GestureInertiaEstimate? = null
) {
    init {
        require(preDispatchDelayMs in 0L..10_000L)
        require(releaseVelocityPxPerSecond.isFinite() && releaseVelocityPxPerSecond >= 0f)
    }

    val gesture: GestureSpec = gesture.toImmutableSnapshot()

    // One immutable plan, shared by visualization, receipt timeout and optional diagnostics.
    val plannedDurationMs: Long = maxOf(
        this.gesture.startDelayMs + this.gesture.durationMs,
        this.gesture.additionalStrokes.maxOfOrNull { it.startDelayMs + it.durationMs } ?: 0L
    )
    val generatedStart: Pair<Float, Float>? =
        (this.gesture.commands.firstOrNull() as? GesturePathCommand.MoveTo)?.point?.let { it.x to it.y }
    val generatedEnd: Pair<Float, Float>? =
        when (val last = (this.gesture.additionalStrokes.lastOrNull()?.commands ?: this.gesture.commands).lastOrNull()) {
            is GesturePathCommand.MoveTo -> last.point
            is GesturePathCommand.LineTo -> last.point
            is GesturePathCommand.CubicTo -> last.end
            null -> null
        }?.let { it.x to it.y }

    private fun GestureSpec.toImmutableSnapshot(): GestureSpec =
        copy(
            commands = Collections.unmodifiableList(ArrayList(commands)),
            additionalStrokes = Collections.unmodifiableList(
                additionalStrokes.map { stroke ->
                    stroke.copy(commands = Collections.unmodifiableList(ArrayList(stroke.commands)))
                }
            )
        )
}

/** Conservative pixel envelope of the exact compiled command, including every continuation.
 * A cubic Bezier stays within its control-point hull. Include all control points, not just
 * endpoints or sampled positions. Stationary touches still occupy a nonempty pixel region.
 * Called only after the existing command validator has checked every coordinate. */
internal fun GestureSpec.trajectoryBounds(): ScreenRect {
    val points = (listOf(commands) + additionalStrokes.map { it.commands }).flatten().flatMap {
        when (it) {
            is GesturePathCommand.MoveTo -> listOf(it.point)
            is GesturePathCommand.LineTo -> listOf(it.point)
            is GesturePathCommand.CubicTo -> listOf(it.control1, it.control2, it.end)
        }
    }
    return ScreenRect(
        floor(points.minOf { it.x }).toInt(),
        floor(points.minOf { it.y }).toInt(),
        ceil(points.maxOf { it.x }).toInt() + 1,
        ceil(points.maxOf { it.y }).toInt() + 1
    )
}

/** Only SHOWN permits physical dispatch. Other results describe the actual visualization outcome. */
internal enum class GestureVisualizationResult { SHOWN, UNAVAILABLE, CANCELLED, TIMEOUT, FAILED }

internal interface GestureVisualizationPort {
    fun show(command: GestureCommand): GestureVisualizationResult

    fun onCompleted(command: GestureCommand)

    fun onCancelled(command: GestureCommand)

    fun onRejected(
        command: GestureCommand,
        reason: String
    )

    fun onFailed(
        command: GestureCommand,
        reason: String
    )

    fun clear()
}
