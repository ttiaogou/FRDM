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
    val generatedEnd: Pair<Float, Float>? = null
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

/** Actual caller's validation of the exact queued request, checked at each actual dispatch.
 * Segment zero is the first dispatch; a positive index comes only from the physical
 * adapter after the previous retained pointer's completed receipt.
 * The caller checks current task, platform and target safety before invoking action. Its marker is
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
        guard: GestureRequestGuard,
        listener: GestureListener
    ): Boolean

    /**
     * Consume one physical request serially on a background caller thread.
     * The caller supplies the overall wait budget (including queue and preparation).
     * The engine retains ownership of its platform timeout and physical slot.
     * UNKNOWN is not evidence of non-dispatch or physical release.
     * The listener continues to receive actual evidence after this call returns.
     * Never call from the Android main thread or a gesture callback.
     */
    @Throws(InterruptedException::class)
    fun submitAndAwait(
        request: GestureIntentRequest,
        guard: GestureRequestGuard,
        listener: GestureListener,
        waitLimitMs: Long
    ): GestureStatus

    fun cancel(id: String): Boolean

    override fun close()
}

/** The actual caller owns current task and target evidence. Invoke the supplied action at most
 * once, synchronously, within the actual dispatch validation boundary. Never defer or retain it. */
internal fun interface GestureDispatchGuard {
    fun dispatchIfAllowed(segmentIndex: Int, action: () -> Boolean): Boolean
}
