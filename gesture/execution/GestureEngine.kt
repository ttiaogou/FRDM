package com.freedom.application.gesture

import com.freedom.runtimelog.RuntimeLog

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
    settings: GesturePolicySettingsProvider,
    random: Random = Random.Default,
    private val service: android.accessibilityservice.AccessibilityService
) : GestureApi {
    private class Entry(
        val request: GestureIntentRequest,
        val guard: GestureRequestGuard,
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
    @Volatile private var workerThread: Thread? = null
    private val worker = ScheduledThreadPoolExecutor(1) { task ->
        Thread(task, "FRDM-gesture").also { workerThread = it }
    }.apply {
        removeOnCancelPolicy = true
        setExecuteExistingDelayedTasksAfterShutdownPolicy(false)
    }
    private val pending = ArrayDeque<Entry>()
    private val validator = GesturePolicyValidator(metrics)
    private val compiler = GestureCommandCompiler(metrics, random)
    private val policies = GesturePolicyManager(settings, random)
    private var active: Entry? = null
    private var closed = false

    override fun submitAndAwait(
        request: GestureIntentRequest,
        guard: GestureRequestGuard,
        listener: GestureListener,
        waitLimitMs: Long
    ): GestureStatus {
        require(waitLimitMs > 0)
        check(android.os.Looper.myLooper() != android.os.Looper.getMainLooper())
        check(Thread.currentThread() !== workerThread) { "Cannot await on gesture worker" }
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        val completion = java.util.concurrent.CompletableFuture<GestureStatus>()
        var receipt: GestureResult? = null
        val entry = Entry(request, guard, object : GestureListener {
            override fun onResult(result: GestureResult) {
                receipt = result
                try {
                    listener.onResult(result)
                } finally {
                    if (result.status == GestureStatus.UNKNOWN) completion.complete(result.status)
                }
            }

            override fun onDrained(id: String) {
                try {
                    listener.onDrained(id)
                } finally {
                    receipt?.let { completion.complete(it.status) }
                }
            }
        })
        val accepted = try {
            enqueue(entry)
        } catch (failure: RuntimeException) {
            cancelEntry(entry)
            RuntimeLog.fault("手势", request.description, "提交异常: ${failure.javaClass.simpleName}", service)
            return completion.getNow(GestureStatus.UNKNOWN)
        }
        if (!accepted) {
            RuntimeLog.fault("手势", request.description, "NOT_DISPATCHED: enqueue rejected", service)
            return GestureStatus.NOT_DISPATCHED
        }
        return try {
            completion.get(waitLimitMs, TimeUnit.MILLISECONDS)
        } catch (_: java.util.concurrent.TimeoutException) {
            cancelEntry(entry)
            completion.getNow(GestureStatus.UNKNOWN).also { status ->
                if (status == GestureStatus.UNKNOWN) RuntimeLog.fault("手势", request.description, "调用等待超时; 物理结果未确认", service)
            }
        } catch (interrupted: InterruptedException) {
            cancelEntry(entry)
            throw interrupted
        }
    }

    override fun submit(
        request: GestureIntentRequest,
        guard: GestureRequestGuard,
        listener: GestureListener
    ): Boolean = try {
        enqueue(Entry(request, guard, listener)).also { accepted ->
            if (!accepted) RuntimeLog.fault("手势", request.description, "NOT_DISPATCHED: enqueue rejected", service)
        }
    } catch (failure: RuntimeException) {
        RuntimeLog.fault("手势", request.description, "提交异常: ${failure.javaClass.simpleName}", service)
        throw failure
    }

    private fun enqueue(entry: Entry): Boolean = synchronized(lock) {
        val id = entry.request.id
        if (closed || id.isBlank() || active?.request?.id == id ||
            pending.any { it.request.id == id } || pending.size >= 32
        ) return false
        pending.addLast(entry)
        try {
            worker.execute(::pump)
        } catch (failure: RuntimeException) {
            pending.remove(entry)
            throw failure
        }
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
            finish(entry, GestureStatus.NOT_DISPATCHED, reason)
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
                // while the caller reads it; cancellation and disposal remain possible.
                entry.guard.dispatchIfAllowed(entry.request, trajectoryBounds, segmentIndex) { markAttempted ->
                    synchronized(lock) {
                        // The request's caller holds its final dispatch validation boundary here.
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
                                    if (cancelled) "caller_cancelled:platform-${result.name}" else result.name
                                )
                            }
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
                synchronized(lock) {
                    if (!closed && active === entry) {
                        entry.timeout = worker.schedule(
                            { unknown(entry, "platform_callback_timeout") },
                            command.plannedDurationMs + 3000L, TimeUnit.MILLISECONDS
                        )
                    }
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
            notify(entry, GestureStatus.UNKNOWN, reason)
        }
        // Do not free the active slot until a real platform terminal callback or host disposal.
    }

    private fun finish(
        entry: Entry,
        status: GestureStatus,
        reason: String
    ) {
        val (notifyResult, actualReason) = synchronized(lock) {
            if (active !== entry) return
            entry.scheduled?.cancel(false)
            entry.timeout?.cancel(false)
            active = null
            val firstResult = !entry.settled
            entry.settled = true
            firstResult to if (status == GestureStatus.NOT_DISPATCHED && entry.cancelled && !entry.attempted)
                "cancelled_before_dispatch" else reason
        }
        if (notifyResult) {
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
            notify(entry, status, actualReason)
        } else if (status == GestureStatus.COMPLETED || status == GestureStatus.CANCELLED) {
            val fact = "${entry.request.intent.javaClass.simpleName}: 迟到平台回执=$actualReason; 业务结果不变"
            if (actualReason == "CANCELLED") RuntimeLog.fault("手势", entry.request.description, fact, service)
            else RuntimeLog.normal("手势", entry.request.description, fact)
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
        reason: String
    ) {
        val result = GestureResult(entry.request.id, status, reason)
        runCatching { entry.listener.onResult(result) }
        val fact = "${entry.request.intent.javaClass.simpleName}: $status; $reason"
        if (status == GestureStatus.COMPLETED || reason == "cancelled_before_dispatch" || reason.startsWith("caller_cancelled") || (reason == "closed" && status == GestureStatus.NOT_DISPATCHED)) {
            RuntimeLog.normal("手势", entry.request.description, fact)
        } else {
            RuntimeLog.fault("手势", entry.request.description, fact, service)
        }
    }

    override fun cancel(id: String): Boolean = synchronized(lock) {
        val entry = pending.firstOrNull { it.request.id == id }
            ?: active?.takeIf { it.request.id == id }
            ?: return false
        cancelEntry(entry)
    }

    private fun cancelEntry(entry: Entry): Boolean = synchronized(lock) {
        if (closed) return false
        if (pending.remove(entry)) {
            worker.execute {
                notify(entry, GestureStatus.NOT_DISPATCHED, "cancelled_before_dispatch")
                drained(entry)
            }
            return true
        }
        if (active !== entry || entry.settled) return false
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
