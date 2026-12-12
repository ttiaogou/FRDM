package com.freedom.core.accessibility.api

import com.freedom.gesture.api.GestureStatus

internal data class DisplayMetricsSnapshot(
    val widthPixels: Int,
    val heightPixels: Int,
    val density: Float,
    /** Android display identity used by the coordinate snapshot; the current adapter targets the default display. */
    val displayId: Int = 0,
    /** Display rotation in clockwise degrees: 0, 90, 180 or 270. */
    val rotationDegrees: Int = 0
)

data class ScreenRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val isEmpty: Boolean get() = width == 0 || height == 0
}

internal data class GesturePoint(
    val x: Float,
    val y: Float
)

/** Commands retain the original path shape without exposing android.graphics.Path. */
internal sealed interface GesturePathCommand {
    data class MoveTo(
        val point: GesturePoint
    ) : GesturePathCommand

    data class LineTo(
        val point: GesturePoint
    ) : GesturePathCommand

    data class CubicTo(
        val control1: GesturePoint,
        val control2: GesturePoint,
        val end: GesturePoint
    ) : GesturePathCommand
}

internal data class GestureStrokeSpec(
    val commands: List<GesturePathCommand>,
    val durationMs: Long,
    /** Absolute start time from the overall gesture start. */
    val startDelayMs: Long = 0L,
    /** Continue the immediately preceding stroke without lifting the same pointer. */
    val continuationOfPrevious: Boolean = false,
    /** Keep this pointer down for one more continuation segment. */
    val willContinue: Boolean = false
) {
    init {
        require(commands.isNotEmpty()) { "Gesture path cannot be empty" }
        require(durationMs > 0L) { "Gesture duration must be positive" }
        require(startDelayMs >= 0L) { "Gesture start delay cannot be negative" }
    }
}

internal data class GestureSpec(
    val commands: List<GesturePathCommand>,
    val durationMs: Long,
    val startDelayMs: Long = 0L,
    val willContinue: Boolean = false,
    val additionalStrokes: List<GestureStrokeSpec> = emptyList()
) {
    init {
        require(commands.isNotEmpty() && durationMs > 0 && startDelayMs >= 0)
    }
}

internal enum class GestureCompletion { COMPLETED, CANCELLED }

internal fun interface GestureResultListener {
    fun onResult(result: GestureCompletion)

    /** Optional adapter evidence; a null status is actual platform acceptance.
     * A non-null release reason distinguishes stationary cleanup from a spatial segment. */
    val onSegment: ((Int, Long, GestureStatus?, String?) -> Unit)? get() = null
}

internal enum class GestureSubmission { ACCEPTED, DEFERRED_NOT_READY, REJECTED }
