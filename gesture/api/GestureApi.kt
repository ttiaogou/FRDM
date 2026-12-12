package com.freedom.gesture.api

import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.GestureCoordinateContext

enum class GestureStatus { COMPLETED, NOT_DISPATCHED, CANCELLED, FAILED, UNKNOWN }

data class GestureResult(
    val id: String,
    val status: GestureStatus,
    val reason: String = "",
    /** Declared by the physical execution owner, not inferred from a status. */
    val faultConfirmed: Boolean = false,
    /** Endpoints of the generated command in physical pixels, not sampled touch coordinates. */
    val generatedStart: Pair<Float, Float>? = null,
    val generatedEnd: Pair<Float, Float>? = null,
    /** Width of the actual compiler validation region, not the caller viewport. */
    val generatedRegionWidthPx: Float? = null,
    /** Nominal generated command duration, not observed touch-event timing. */
    val generatedDurationMs: Long? = null
)

/** Immutable timing facts from the physical adapter; null status means accepted dispatch.
 * Generated endpoints describe the planned command, not measured touch input. */
data class GestureSegmentFact(
    val index: Int,
    val elapsedMs: Long,
    val segmentDurationMs: Long,
    val plannedDurationMs: Long,
    val status: GestureStatus?,
    val generatedStart: Pair<Float, Float>? = null,
    val generatedEnd: Pair<Float, Float>? = null,
    /** Non-null only for stationary retained-pointer release, never a spatial segment.
     * index then identifies the preceding retained segment; duration is the planned release duration. */
    val pointerReleaseReason: String? = null
)

fun interface GestureListener {
    fun onResult(result: GestureResult)

    /** The execution owner has armed its existing platform receipt timeout. */
    fun onReceiptWaitStarted(id: String, limitMs: Long) = Unit

    /** Optional actual consumer of read-only physical timing and release evidence.
     * No consumer means no segment-only work. Never a command receipt or permission. */
    val onSegmentFact: ((String, GestureSegmentFact) -> Unit)? get() = null

    /** The physical slot actually drained, including a late terminal receipt or host disposal. */
    fun onDrained(id: String) = Unit
}

/** Host authorization of the exact queued request, checked at each actual dispatch.
 * Segment zero is the first dispatch; a positive index comes only from the physical
 * adapter after the previous retained pointer's completed receipt.
 * The host may perform bounded validation before invoking action. Its marker is
 * called synchronously only when the engine actually enters the platform call. */
fun interface GestureRequestGuard {
    fun dispatchIfAllowed(
        request: GestureIntentRequest,
        trajectoryBounds: ScreenRect,
        segmentIndex: Int,
        action: (markAttempted: () -> Unit) -> Boolean
    ): Boolean
}

/** A passive physical gesture capability. No business or page lifecycle ownership. */
interface GestureApi : AutoCloseable {
    /** Current coordinates from the bound physical host, not a cached business display. */
    fun coordinates(): GestureCoordinateContext? = null

    fun submit(
        request: GestureIntentRequest,
        listener: GestureListener
    ): Boolean

    fun cancel(id: String): Boolean

    override fun close()
}

/** The caller owns permission and current target evidence. Invoke the supplied action at most
 * once, synchronously, within the caller's authorization boundary. Never defer or retain it. */
internal fun interface GestureDispatchGuard {
    fun dispatchIfAllowed(segmentIndex: Int, action: () -> Boolean): Boolean
}
