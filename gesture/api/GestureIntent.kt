package com.freedom.core.accessibility.gesture

import com.freedom.core.accessibility.api.DisplayMetricsSnapshot
import com.freedom.core.accessibility.api.ScreenRect

/** Physical gesture requests; no business context. */
sealed interface GestureIntent {
    data class Tap(
        val preferredBounds: ScreenRect,
        val targetBounds: ScreenRect,
        val durationMs: Long,
        val displayBounds: ScreenRect? = null
    ) : GestureIntent

    data class DoubleTap(
        val preferredBounds: ScreenRect,
        val targetBounds: ScreenRect,
        val durationMs: Long,
        val intervalMs: Long,
        val displayBounds: ScreenRect? = null
    ) : GestureIntent

    data class VerticalSwipe(
        val viewport: ScreenRect,
        val direction: VerticalSwipeDirection,
        val durationMs: Long
    ) : GestureIntent

    /**
     * Curved vertical swipe request. Curve, perturbation, sampling and density are resolved by
     * GesturePolicyManager from the live runtime policy, never supplied by the caller.
     */
    data class CurvedSwipe(
        val viewport: ScreenRect,
        val durationMs: Long
    ) : GestureIntent

    /** Semantic arbitrary-angle swipe; path geometry and speed remain Runtime-owned. */
    data class DirectionalSwipe(
        val viewport: ScreenRect,
        val angleDegrees: Float,
        val durationMs: Long,
        val axis: GestureIntentAxis = GestureIntentAxis.FREE_ANGLE
    ) : GestureIntent

    /** One image-page swipe; geometry and duration belong to the independent Runtime policy. */
    data class HorizontalPagingSwipe(
        val viewport: ScreenRect,
        val direction: HorizontalPagingDirection
    ) : GestureIntent

    /** One physical edge-to-interior back gesture; geometry belongs to Runtime. */
    object EdgeBack : GestureIntent

    /** Explicit, user-requested gesture on a caller-provided calibration region. */
    data class CalibrationSwipe(
        val region: ScreenRect,
        val durationMs: Long
    ) : GestureIntent
}

/** Axis intent is semantic metadata; it does not expose a physical path or platform implementation. */
enum class GestureIntentAxis { HORIZONTAL, VERTICAL, FREE_ANGLE }

enum class HorizontalPagingDirection { LEFT, RIGHT }

/** Vertical movement is expressed semantically; business code does not calculate endpoints. */
enum class VerticalSwipeDirection {
    UP,
    DOWN
}

/**
 * Immutable physical coordinate environment captured alongside a target window.
 * Gesture coordinates are physical pixels on one display; a rotation or display-size change
 * invalidates the snapshot before the command can be dispatched.
 */
data class GestureCoordinateContext(
    val displayId: Int,
    val widthPixels: Int,
    val heightPixels: Int,
    val density: Float,
    val rotationDegrees: Int
) {
    init {
        require(displayId >= 0) { "displayId must be non-negative" }
        require(widthPixels > 0 && heightPixels > 0) { "display dimensions must be positive" }
        require(density.isFinite() && density > 0f) { "display density must be positive and finite" }
        require(rotationDegrees in setOf(0, 90, 180, 270)) { "rotationDegrees must be a right angle" }
    }
}

internal fun DisplayMetricsSnapshot.toGestureCoordinateContext(): GestureCoordinateContext =
    GestureCoordinateContext(
        displayId = displayId,
        widthPixels = widthPixels,
        heightPixels = heightPixels,
        density = density,
        rotationDegrees = rotationDegrees
    )

data class GestureExecutionContext(
    val coordinateContext: GestureCoordinateContext
)

data class GestureIntentRequest(
    val id: String,
    val intent: GestureIntent,
    val executionContext: GestureExecutionContext,
    val description: String = "gesture"
)

internal enum class GestureKind { TAP, DOUBLE_TAP, LONG_PRESS, SWIPE, DRAG, CUSTOM, EDGE_BACK }
