package com.freedom.adapters.accessibility.android

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.os.Handler
import android.os.HandlerThread
import com.freedom.core.accessibility.api.GestureCompletion
import com.freedom.core.accessibility.api.GestureExecutionPort
import com.freedom.gesture.api.GestureDispatchGuard
import com.freedom.core.accessibility.api.GesturePathCommand
import com.freedom.core.accessibility.api.GestureResultListener
import com.freedom.core.accessibility.api.GestureSpec
import com.freedom.core.accessibility.api.GestureStrokeSpec
import com.freedom.core.accessibility.api.GestureSubmission

/** Only physical Android dispatch and continuation management. */
internal class AndroidGestureDispatcher(
    private val service: AccessibilityService
) : GestureExecutionPort {
    // Continuations also run off main: target validation can require a bounded platform read.
    private val callbacks = HandlerThread("freedom-gesture-receipts").apply { start() }
    private val callbackHandler = Handler(callbacks.looper)

    override fun close() {
        callbacks.quitSafely()
    }

    override fun dispatchGesture(
        spec: GestureSpec,
        listener: GestureResultListener,
        commandId: String?,
        guard: GestureDispatchGuard,
        onPlatformDispatch: () -> Unit
    ): GestureSubmission {
        val gestureStartedAtNanos = System.nanoTime()
        fun elapsedMs(): Long = ((System.nanoTime() - gestureStartedAtNanos) / 1_000_000L).coerceAtLeast(0L)

        fun segmentFact(index: Int, elapsed: Long, completion: GestureCompletion? = null) {
            runCatching { listener.onSegment(index, elapsed, completion) }
        }

        var dispatchTimestampReported = false

        fun reportPlatformDispatch() {
            if (!dispatchTimestampReported) {
                dispatchTimestampReported = true
                runCatching(onPlatformDispatch)
            }
        }

        val strokes = buildList {
            add(
                GestureStrokeSpec(
                    commands = spec.commands,
                    durationMs = spec.durationMs,
                    startDelayMs = spec.startDelayMs,
                    continuationOfPrevious = false,
                    willContinue = spec.willContinue
                )
            )
            addAll(spec.additionalStrokes)
        }
        if (strokes.isEmpty()) return GestureSubmission.DEFERRED_NOT_READY

        // Convert every path before beginning platform dispatch. A malformed later segment must
        // never leave a finger-down prefix with no valid continuation or release geometry.
        val paths = strokes.map { stroke ->
            AndroidGesturePathFactory.create(stroke.commands) ?: return GestureSubmission.DEFERRED_NOT_READY
        }
        val hasContinuation = strokes.drop(1).any { it.continuationOfPrevious }
        if (hasContinuation &&
            (
                !strokes.first().willContinue ||
                    strokes.drop(1).any { !it.continuationOfPrevious } ||
                    strokes.last().willContinue
            )
        ) return GestureSubmission.DEFERRED_NOT_READY

        var terminalDelivered = false

        fun finish(completed: Boolean) {
            if (terminalDelivered) return
            terminalDelivered = true
            listener.onResult(if (completed) GestureCompletion.COMPLETED else GestureCompletion.CANCELLED)
        }

        if (!hasContinuation) {
            val builder = GestureDescription.Builder()
            for ((index, stroke) in strokes.withIndex()) {
                val androidStroke = runCatching {
                    GestureDescription.StrokeDescription(
                        paths[index],
                        stroke.startDelayMs,
                        stroke.durationMs,
                        stroke.willContinue
                    )
                }.getOrNull() ?: run {
                    return GestureSubmission.DEFERRED_NOT_READY
                }
                if (!runCatching { builder.addStroke(androidStroke) }.isSuccess) {
                    return GestureSubmission.DEFERRED_NOT_READY
                }
            }
            val description = runCatching { builder.build() }.getOrNull() ?: run {
                return GestureSubmission.DEFERRED_NOT_READY
            }
            var dispatchedAt: Long? = null
            val accepted = runCatching {
                guard.dispatchIfAllowed(0) {
                    reportPlatformDispatch()
                    val result = service.dispatchGesture(
                        description,
                        object : AccessibilityService.GestureResultCallback() {
                            override fun onCompleted(gestureDescription: GestureDescription?) {
                                segmentFact(0, elapsedMs(), GestureCompletion.COMPLETED)
                                finish(true)
                            }

                            override fun onCancelled(gestureDescription: GestureDescription?) {
                                segmentFact(0, elapsedMs(), GestureCompletion.CANCELLED)
                                finish(false)
                            }
                        },
                        callbackHandler
                    )
                    if (result) dispatchedAt = elapsedMs()
                    result
                }
            }.getOrDefault(false)
            if (accepted) dispatchedAt?.let { segmentFact(0, it) }
            return if (accepted) GestureSubmission.ACCEPTED else if (dispatchTimestampReported)
                GestureSubmission.REJECTED else GestureSubmission.DEFERRED_NOT_READY
        }

        // StrokeDescription.continueStroke() is designed to continue a still-down pointer in
        // the *next* GestureDescription. Each segment is therefore submitted from the previous
        // segment's onCompleted callback. This remains one logical coordinator command, one
        // one final listener result; every platform dispatch
        // still passes through this sole Gateway method.
        fun releaseContinuedPointer(
            previousStroke: GestureDescription.StrokeDescription,
            previousStrokeIndex: Int
        ) {
            val endpoint = strokes.getOrNull(previousStrokeIndex)?.commands?.lastOrNull()?.let { command ->
                when (command) {
                    is GesturePathCommand.MoveTo -> command.point
                    is GesturePathCommand.LineTo -> command.point
                    is GesturePathCommand.CubicTo -> command.end
                }
            }
            // A zero-length continuation is a documented stationary touch; with willContinue=false
            // it closes the retained pointer without introducing another spatial movement.
            val releasePath = endpoint?.let {
                AndroidGesturePathFactory.create(listOf(GesturePathCommand.MoveTo(it)))
            }
            if (releasePath == null || !previousStroke.willContinue()) {
                // Cannot establish a terminal platform receipt for the retained pointer.
                return
            }
            val releaseAccepted = runCatching {
                val releaseStroke = previousStroke.continueStroke(releasePath, 0L, 1L, false)
                val releaseDescription = GestureDescription.Builder().addStroke(releaseStroke).build()
                service.dispatchGesture(
                    releaseDescription,
                    object : AccessibilityService.GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) = finish(false)

                        override fun onCancelled(gestureDescription: GestureDescription?) = finish(false)
                    },
                    callbackHandler
                )
            }.getOrDefault(false)
            // A refused release does not establish pointer termination; engine timeout remains UNKNOWN.
            if (!releaseAccepted) return
        }

        fun dispatchSegment(
            index: Int,
            previousStroke: GestureDescription.StrokeDescription?
        ): Boolean {
            val stroke = strokes[index]
            val androidStroke = runCatching {
                if (index == 0) {
                    GestureDescription.StrokeDescription(
                        paths[index], stroke.startDelayMs, stroke.durationMs, stroke.willContinue
                    )
                } else {
                    val previous = previousStroke
                        ?: throw IllegalArgumentException("orphan_continuation_stroke_$index")
                    if (!previous.willContinue()) {
                        throw IllegalArgumentException("previous_stroke_did_not_allow_continuation_$index")
                    }
                    // startTime is relative to this new GestureDescription, so zero chains the
                    // next segment immediately at the previous segment's exact endpoint.
                    previous.continueStroke(paths[index], 0L, stroke.durationMs, stroke.willContinue)
                }
            }.getOrNull() ?: run {
                if (previousStroke != null) releaseContinuedPointer(previousStroke, index - 1)
                return false
            }
            val description = runCatching {
                GestureDescription.Builder().addStroke(androidStroke).build()
            }.getOrNull() ?: run {
                if (previousStroke != null) releaseContinuedPointer(previousStroke, index - 1)
                return false
            }
            // Revalidate the exact command before every spatial segment. A page/window
            // transition or revoked task lease can happen while Android is completing the
            // preceding segment. If a pointer is retained, close it in place without moving
            // it; never submit the next segment after the guard fails.
            var receiptDelivered = false
            var dispatchedAt: Long? = null
            val accepted = runCatching {
                guard.dispatchIfAllowed(index) {
                    if (index == 0) reportPlatformDispatch()
                    val result = service.dispatchGesture(
                        description,
                        object : AccessibilityService.GestureResultCallback() {
                            override fun onCompleted(gestureDescription: GestureDescription?) {
                                if (terminalDelivered || receiptDelivered) return
                                receiptDelivered = true
                                segmentFact(index, elapsedMs(), GestureCompletion.COMPLETED)
                                if (index == strokes.lastIndex) {
                                    finish(true)
                                } else {
                                    dispatchSegment(index + 1, androidStroke)
                                }
                            }

                            override fun onCancelled(gestureDescription: GestureDescription?) {
                                if (terminalDelivered || receiptDelivered) return
                                receiptDelivered = true
                                segmentFact(index, elapsedMs(), GestureCompletion.CANCELLED)
                                finish(false)
                            }
                        },
                        callbackHandler
                    )
                    if (result) dispatchedAt = elapsedMs()
                    result
                }
            }.getOrDefault(false)
            if (accepted) dispatchedAt?.let { segmentFact(index, it) }
            if (!accepted && previousStroke != null) {
                releaseContinuedPointer(previousStroke, index - 1)
            }
            return accepted
        }

        val firstAccepted = dispatchSegment(0, null)
        if (!firstAccepted) {
            return if (dispatchTimestampReported) GestureSubmission.REJECTED else GestureSubmission.DEFERRED_NOT_READY
        }
        return GestureSubmission.ACCEPTED
    }
}
