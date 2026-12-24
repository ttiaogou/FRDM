package com.freedom.core.accessibility.gesture

import com.freedom.core.accessibility.api.GesturePathCommand
import com.freedom.core.accessibility.api.GesturePoint
import com.freedom.core.accessibility.api.ScreenRect
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Shared, platform-neutral geometry rules for safe screen taps and curved movement gestures.
 * The caller supplies fresh accessibility bounds and keeps the returned geometry immutable for
 * both visualization and dispatch.
 */
internal object GestureGeometryPolicy {
    /**
     * AccessibilityService does not expose the foreground application's WindowInsets. Until a
     * target-window inset adapter is available, reserve a conservative edge band on every side.
     * This is intentionally a safety exclusion, not a claim that it exactly mirrors system insets.
     */
    fun safeDisplayBounds(
        displayBounds: ScreenRect,
        density: Float,
        edgeGuardDp: Float = DEFAULT_SYSTEM_EDGE_GUARD_DP
    ): ScreenRect? {
        if (displayBounds.isEmpty ||
            !density.isFinite() ||
            density <= 0f ||
            !edgeGuardDp.isFinite() ||
            edgeGuardDp < 0f
        ) return null
        val guardPx = ceil(density * edgeGuardDp).toInt()
        if (displayBounds.width <= guardPx * 2 + 2 ||
            displayBounds.height <= guardPx * 2 + 2
        ) return null
        return ScreenRect(
            left = displayBounds.left + guardPx,
            top = displayBounds.top + guardPx,
            right = displayBounds.right - guardPx,
            bottom = displayBounds.bottom - guardPx
        )
    }

    /**
     * Samples uniformly from the safe inward region of the intersection of all verified bounds.
     * Narrow targets retain their available pixel coordinates.
     */
    fun sampleTapPoint(
        preferredBounds: ScreenRect,
        targetBounds: ScreenRect,
        displayBounds: ScreenRect,
        random: Random = Random.Default,
        insetRatio: Float = DEFAULT_TAP_INSET_RATIO
    ): GesturePoint? {
        val region = tapValidationRegion(
            intersect(preferredBounds, targetBounds, displayBounds) ?: return null,
            insetRatio
        ) ?: return null
        val point = GesturePoint(
            x = region.left + random.nextFloat() * (region.right - region.left),
            y = region.top + random.nextFloat() * (region.bottom - region.top)
        )
        return point.takeIf(region::contains)
    }

    /**
     * Exact inclusive coordinate region used by both tap sampling and tap-stroke creation.
     * The right/bottom edge reserves the final display pixel before applying the inward margin.
     */
    fun tapValidationRegion(
        bounds: ScreenRect,
        insetRatio: Float = DEFAULT_TAP_INSET_RATIO
    ): GestureCoordinateRegion? {
        if (bounds.isEmpty || !insetRatio.isFinite() || insetRatio < 0f || insetRatio >= 0.5f) {
            return null
        }
        val width = bounds.width.toFloat()
        val height = bounds.height.toFloat()
        val insetX = minOf(width * insetRatio, (width - 1f) / 2f)
        val insetY = minOf(height * insetRatio, (height - 1f) / 2f)
        val left = bounds.left + insetX
        val top = bounds.top + insetY
        val right = bounds.right - 1f - insetX
        val bottom = bounds.bottom - 1f - insetY
        return GestureCoordinateRegion(left, top, right, bottom)
    }

    /** A stationary Android touch needs only its sampled point. */
    fun createTapCommands(
        point: GesturePoint,
        safeBounds: ScreenRect
    ): List<GesturePathCommand>? {
        val region = tapValidationRegion(safeBounds) ?: return null
        if (!region.contains(point)) return null
        return listOf(GesturePathCommand.MoveTo(point))
    }

    fun validationRegion(bounds: ScreenRect): GestureCoordinateRegion? {
        if (bounds.isEmpty || bounds.width < 2 || bounds.height < 2) return null
        return GestureCoordinateRegion(
            bounds.left.toFloat(),
            bounds.top.toFloat(),
            (bounds.right - 1).toFloat(),
            (bounds.bottom - 1).toFloat()
        )
    }

    internal fun sampleTruncatedGaussianOffset(
        sigmaPx: Float,
        maxAbsOffsetPx: Float,
        random: Random = Random.Default
    ): Float? {
        if (!sigmaPx.isFinite() ||
            sigmaPx <= 0f ||
            !maxAbsOffsetPx.isFinite() ||
            maxAbsOffsetPx <= 0f
        ) return null
        repeat(MAX_GAUSSIAN_REJECTION_ATTEMPTS) {
            val first = random.nextDouble().coerceAtLeast(MIN_BOX_MULLER_U1)
            val second = random.nextDouble()
            val standardNormal = sqrt(-2.0 * ln(first)) * cos(2.0 * PI * second)
            val offset = (standardNormal * sigmaPx).toFloat()
            if (offset.isFinite() && abs(offset) <= maxAbsOffsetPx) return offset
        }
        return null
    }

    private fun intersect(
        first: ScreenRect,
        second: ScreenRect,
        third: ScreenRect
    ): ScreenRect? {
        val bounds = ScreenRect(
            left = maxOf(first.left, second.left, third.left),
            top = maxOf(first.top, second.top, third.top),
            right = minOf(first.right, second.right, third.right),
            bottom = minOf(first.bottom, second.bottom, third.bottom)
        )
        return bounds.takeUnless { it.isEmpty }
    }

    private const val DEFAULT_TAP_INSET_RATIO = 0.15f
    private const val DEFAULT_SYSTEM_EDGE_GUARD_DP = 24f
    private const val MAX_GAUSSIAN_REJECTION_ATTEMPTS = 128
    private const val MIN_BOX_MULLER_U1 = 1e-12
}
