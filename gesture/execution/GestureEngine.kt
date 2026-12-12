package com.freedom.application.gesture

import com.freedom.core.accessibility.api.*
import com.freedom.core.accessibility.gesture.*
import com.freedom.gesture.api.*
import java.util.ArrayDeque
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/** Owns only a bounded physical command queue and its terminal receipts. */
internal class GestureEngine(
    private val metrics: () -> DisplayMetricsSnapshot,
    private val platform: GestureExecutionPort,
    private val visualizer: GestureVisualizationPort,
    private val authorization: GestureRequestGuard,
    settings: GesturePolicySettingsProvider,
    random: Random = Random.Default
) : GestureApi {
    private class Entry(
        val request: GestureIntentRequest,
        val listener: GestureListener
    ) {
        var command: GestureCommand? = null
        var cancelled = false
        var attempted = false
        var settled = false
        var scheduled: ScheduledFuture<*>? = null
        var timeout: ScheduledFuture<*>? = null
    }

    private val lock = Any()
    private val worker = ScheduledThreadPoolExecutor(1).apply {
        removeOnCancelPolicy = true
        setExecuteExistingDelayedTasksAfterShutdownPolicy(false)
    }
    private val pending = ArrayDeque<Entry>()
    private val validator = GesturePolicyValidator(metrics)
    private val compiler = GestureCommandCompiler(metrics, random)
    private val policies = GesturePolicyManager(settings, random)
    private var active: Entry? = null
    private var closed = false

    override fun submit(
        request: GestureIntentRequest,
        listener: GestureListener
    ): Boolean =
        synchronized(lock) {
            if (closed ||
                request.id.isBlank() ||
                active?.request?.id == request.id ||
                pending.any { it.request.id == request.id } ||
                pending.size >= 32
            ) return false
            pending.addLast(Entry(request, listener))
            worker.execute(::pump)
            true
        }

    private fun pump() {
        val entry = synchronized(lock) {
            if (closed || active != null || pending.isEmpty()) return
            pending.removeFirst().also { active = it }
        }
        val validated = validator.validateRequest(entry.request) as? GestureRequestValidationResult.Accepted
        val decision = runCatching { policies.select(entry.request) }.getOrNull()
        if (validated == null || decision == null) {
            finish(entry, GestureStatus.NOT_DISPATCHED, "invalid_request_or_policy")
            return
        }
        val compiled = compiler.compile(validated.request, decision) as? GestureCommandCompilationResult.Compiled
        val command = compiled?.command
        if (command == null || validator.validateAndApprove(command) !is GestureCommandValidationResult.Approved) {
            finish(entry, GestureStatus.NOT_DISPATCHED, "invalid_geometry")
            return
        }
        entry.command = command
        if (!current(entry)) {
            finish(entry, GestureStatus.NOT_DISPATCHED, "cancelled_before_dispatch")
            return
        }
        val visualization = runCatching { visualizer.show(command) }.getOrDefault(GestureVisualizationResult.FAILED)
        if (visualization != GestureVisualizationResult.SHOWN) {
            val reason = when (visualization) {
                GestureVisualizationResult.CANCELLED -> "visualization_cancelled"
                GestureVisualizationResult.UNAVAILABLE -> "visualization_unavailable"
                GestureVisualizationResult.TIMEOUT -> "visualization_timeout"
                GestureVisualizationResult.FAILED -> "visualization_failed"
                GestureVisualizationResult.SHOWN -> error("Shown visualization is not a rejection")
            }
            finish(entry, GestureStatus.NOT_DISPATCHED, reason,
                faultConfirmed = visualization == GestureVisualizationResult.TIMEOUT ||
                    visualization == GestureVisualizationResult.FAILED)
            return
        }
        synchronized(lock) {
            if (!closed) entry.scheduled = worker.schedule(
                { dispatch(entry, command) },
                command.preDispatchDelayMs, TimeUnit.MILLISECONDS
            )
        }
    }

    private fun current(entry: Entry): Boolean =
        synchronized(lock) {
            !closed && active === entry && !entry.cancelled && !entry.settled
        }

    private fun dispatch(
        entry: Entry,
        command: GestureCommand
    ) {
        if (!current(entry) || validator.validate(command) != null) {
            finish(entry, GestureStatus.NOT_DISPATCHED, "cancelled_or_stale_coordinates")
            return
        }
        val trajectoryBounds = command.gesture.trajectoryBounds()
        var nextSegment = 0
        val guard = GestureDispatchGuard { segmentIndex, action ->
            // The adapter advances only after the preceding retained pointer completed.
            // An independent gesture cannot acquire a continuation authorization.
            val continuation = segmentIndex == 0 ||
                (command.gesture.willContinue &&
                    command.gesture.additionalStrokes.getOrNull(segmentIndex - 1)?.continuationOfPrevious == true)
            val ready = synchronized(lock) {
                continuation && segmentIndex == nextSegment && current(entry)
            }
            if (!ready) false
            else {
                var invoked = false
                var accepted = false
                // Platform evidence may take time. Do not hold the engine lock
                // while the host reads it; cancellation and disposal remain possible.
                authorization.dispatchIfAllowed(entry.request, trajectoryBounds, segmentIndex) { markAttempted ->
                    synchronized(lock) {
                        // The host holds its final authorization boundary here.
                        // Recheck the exact entry, sequence and display after the read,
                        // then keep both boundaries through the actual platform call.
                        if (invoked || segmentIndex != nextSegment || !current(entry) ||
                            validator.validate(command) != null
                        ) false
                        else {
                            invoked = true
                            markAttempted()
                            action().also { result ->
                                accepted = result
                                if (result) nextSegment++
                            }
                        }
                    }
                }
                invoked && accepted
            }
        }
        val submission = runCatching {
            platform.dispatchGesture(
                command.gesture,
                object : GestureResultListener {
                    override fun onResult(result: GestureCompletion) {
                        synchronized(lock) {
                            if (!closed) worker.execute {
                                val cancelled = synchronized(lock) { entry.cancelled }
                                finish(
                                    entry,
                                    if (cancelled || result == GestureCompletion.CANCELLED) GestureStatus.CANCELLED
                                    else GestureStatus.COMPLETED,
                                    if (cancelled) "caller_cancelled;platform=${result.name}" else result.name
                                )
                            }
                        }
                    }

                    override fun onSegment(index: Int, elapsedMs: Long, completion: GestureCompletion?) {
                        val spec = command.gesture
                        val total = (listOf(spec.startDelayMs + spec.durationMs) +
                            spec.additionalStrokes.map { it.startDelayMs + it.durationMs }).max()
                        val segmentDuration = if (!spec.willContinue) total
                            else if (index == 0) spec.durationMs
                            else spec.additionalStrokes.getOrNull(index - 1)?.durationMs ?: return
                        val endpoints = if (index == 0 && completion == null) generatedEndpoints(spec) else null
                        val status = when (completion) {
                            GestureCompletion.COMPLETED -> GestureStatus.COMPLETED
                            GestureCompletion.CANCELLED -> GestureStatus.CANCELLED
                            null -> null
                        }
                        runCatching {
                            entry.listener.onSegmentFact(entry.request.id, GestureSegmentFact(
                                index, elapsedMs, segmentDuration, total, status,
                                endpoints?.first, endpoints?.second
                            ))
                        }
                    }
                },
                command.id, guard
            ) {
                synchronized(lock) { entry.attempted = true }
            }
        }.getOrElse {
            if (synchronized(lock) { entry.attempted }) GestureSubmission.REJECTED
            else GestureSubmission.DEFERRED_NOT_READY
        }
        when (submission) {
            GestureSubmission.ACCEPTED -> {
                val limitMs = synchronized(lock) {
                    if (closed || active !== entry) null
                    else {
                        val duration = (
                            listOf(command.gesture.startDelayMs + command.gesture.durationMs) +
                                command.gesture.additionalStrokes.map { it.startDelayMs + it.durationMs }
                        ).max()
                        val limit = duration + 3000L
                        entry.timeout = worker.schedule(
                            { unknown(entry, "platform_callback_timeout") },
                            limit, TimeUnit.MILLISECONDS
                        )
                        limit
                    }
                }
                // Report the limit already armed by this owner, outside its lock.
                if (limitMs != null) runCatching {
                    entry.listener.onReceiptWaitStarted(entry.request.id, limitMs)
                }
            }
            GestureSubmission.DEFERRED_NOT_READY -> finish(entry, GestureStatus.NOT_DISPATCHED, "platform_guard_denied")
            // If the platform call was attempted but no trustworthy receipt exists, do not
            // unblock a later command on speculation. A late platform callback can drain it.
            GestureSubmission.REJECTED -> unknown(entry, "platform_rejected_or_unknown")
        }
    }

    private fun unknown(
        entry: Entry,
        reason: String
    ) {
        val notify = synchronized(lock) {
            if (active !== entry || entry.settled) false
            else {
                entry.settled = true;
                true
            }
        }
        if (notify) {
            entry.command?.let { runCatching { visualizer.onFailed(it, reason) } }
            notify(entry, GestureStatus.UNKNOWN, reason, faultConfirmed = !synchronized(lock) { entry.cancelled })
        }
        // Do not free the active slot until a real platform terminal callback or host disposal.
    }

    private fun finish(
        entry: Entry,
        status: GestureStatus,
        reason: String,
        faultConfirmed: Boolean = false
    ) {
        val (notify, confirmed, actualReason) = synchronized(lock) {
            if (active !== entry) return
            entry.scheduled?.cancel(false)
            entry.timeout?.cancel(false)
            active = null
            val firstResult = !entry.settled
            entry.settled = true
            Triple(firstResult, faultConfirmed && !entry.cancelled,
                if (status == GestureStatus.NOT_DISPATCHED && entry.cancelled && !entry.attempted)
                    "cancelled_before_dispatch" else reason)
        }
        if (notify) {
            entry.command?.let { command ->
                runCatching {
                    when (status) {
                        GestureStatus.COMPLETED -> visualizer.onCompleted(command)
                        GestureStatus.CANCELLED -> visualizer.onCancelled(command)
                        GestureStatus.NOT_DISPATCHED -> visualizer.onRejected(command, actualReason)
                        else -> visualizer.onFailed(command, actualReason)
                    }
                }
            }
            notify(entry, status, actualReason, faultConfirmed = confirmed)
        }
        drained(entry)
        pump()
    }

    private fun drained(entry: Entry) {
        runCatching { entry.listener.onDrained(entry.request.id) }
    }

    private fun notify(
        entry: Entry,
        status: GestureStatus,
        reason: String,
        faultConfirmed: Boolean = false
    ) {
        val endpoints = generatedEndpoints(entry.command?.gesture)
        runCatching {
            entry.listener.onResult(GestureResult(entry.request.id, status, reason, faultConfirmed,
                generatedStart = endpoints.first, generatedEnd = endpoints.second))
        }
    }

    private fun generatedEndpoints(spec: GestureSpec?): Pair<Pair<Float, Float>?, Pair<Float, Float>?> {
        val start = (spec?.commands?.firstOrNull() as? GesturePathCommand.MoveTo)?.point
        val last = (spec?.additionalStrokes?.lastOrNull()?.commands ?: spec?.commands)?.lastOrNull()
        val end = when (last) {
            is GesturePathCommand.MoveTo -> last.point
            is GesturePathCommand.LineTo -> last.point
            is GesturePathCommand.CubicTo -> last.end
            null -> null
        }
        return start?.let { it.x to it.y } to end?.let { it.x to it.y }
    }

    override fun cancel(id: String): Boolean =
        synchronized(lock) {
            if (closed) return false
            val queued = pending.firstOrNull { it.request.id == id }
            if (queued != null) {
                pending.remove(queued)
                worker.execute {
                    notify(queued, GestureStatus.NOT_DISPATCHED, "cancelled_before_dispatch");
                    drained(queued)
                }
                return true
            }
            val entry = active?.takeIf { it.request.id == id && !it.settled } ?: return false
            entry.cancelled = true
            worker.execute {
                if (!synchronized(lock) { entry.attempted })
                    finish(entry, GestureStatus.NOT_DISPATCHED, "cancelled_before_dispatch")
            }
            true
        }

    override fun close() {
        val discarded = synchronized(lock) {
            if (closed) return
            closed = true
            (pending.toList() + listOfNotNull(active)).also {
                pending.clear()
                active = null
                it.forEach { entry ->
                    entry.cancelled = true
                    entry.scheduled?.cancel(false)
                    entry.timeout?.cancel(false)
                }
            }
        }
        worker.execute {
            discarded.forEach {
                if (!it.settled) notify(it, if (it.attempted) GestureStatus.UNKNOWN else GestureStatus.NOT_DISPATCHED, "closed")
                drained(it)
            }
            runCatching { visualizer.clear() }
            runCatching { platform.close() }
        }
        worker.shutdown()
    }
}
