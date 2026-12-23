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
        val completion: java.util.concurrent.CompletableFuture<GestureStatus>
    ) {
        val returnDelayMs = Random.Default.nextLong(800L, 1201L)
        var command: GestureCommand? = null
        var cancelled = false
        var attempted = false
        var settled = false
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
        waitLimitMs: Long
    ): GestureStatus {
        require(waitLimitMs > 0)
        check(android.os.Looper.myLooper() != android.os.Looper.getMainLooper())
        check(Thread.currentThread() !== workerThread) { "Cannot await on gesture worker" }
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        val completion = java.util.concurrent.CompletableFuture<GestureStatus>()
        val entry = Entry(request, guard, completion)
        val accepted = try {
            enqueue(entry)
        } catch (failure: RuntimeException) {
            cancelEntry(entry)
            RuntimeLog.fault("手势", request.description, "提交异常: ${failure.javaClass.simpleName}")
            return delayedResult(entry, completion.getNow(GestureStatus.UNKNOWN))
        }
        if (!accepted) {
            RuntimeLog.fault("手势", request.description, "NOT_DISPATCHED: enqueue rejected")
            return delayedResult(entry, GestureStatus.NOT_DISPATCHED)
        }
        val status = try {
            completion.get(waitLimitMs, TimeUnit.MILLISECONDS)
        } catch (_: java.util.concurrent.TimeoutException) {
            cancelEntry(entry)
            // Serialize delivery for this request, not physical engine ownership.
            synchronized(completion) {
                if (!completion.isDone) {
                    RuntimeLog.fault("手势", request.description, "调用等待超时; 物理结果未确认")
                    // Caller result only; physical ownership and late receipts stay in the engine.
                    completion.complete(GestureStatus.UNKNOWN)
                }
                completion.getNow(GestureStatus.UNKNOWN)
            }
        } catch (interrupted: InterruptedException) {
            cancelEntry(entry)
            throw interrupted
        } catch (failure: RuntimeException) {
            cancelEntry(entry)
            throw failure
        }
        return delayedResult(entry, status)
    }

    private fun delayedResult(entry: Entry, status: GestureStatus): GestureStatus {
        try {
            Thread.sleep(entry.returnDelayMs)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        return status
    }

    private fun enqueue(entry: Entry): Boolean = synchronized(lock) {
        val id = entry.request.id
        if (closed || id.isBlank() || active?.settled == true || active?.request?.id == id ||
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
        val command = when (val compiled = compiler.compile(validated.request, decision)) {
            is GestureCommandCompilationResult.Compiled -> compiled.command
            is GestureCommandCompilationResult.Rejected -> {
                finish(entry, GestureStatus.NOT_DISPATCHED, compiled.reason)
                return
            }
        }
        when (val validation = validator.validateAndApprove(command)) {
            is GestureCommandValidationResult.Approved -> Unit
            is GestureCommandValidationResult.Rejected -> {
                finish(entry, GestureStatus.NOT_DISPATCHED, validation.reason)
                return
            }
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
            runCatching { visualizer.onFailed(command, reason) }
            RuntimeLog.fault("手势", entry.request.description, reason)
        }
        dispatch(entry, command)
    }

    private fun current(entry: Entry): Boolean =
        synchronized(lock) {
            !closed && active === entry && !entry.cancelled && !entry.settled
        }

    private fun dispatch(
        entry: Entry,
        command: GestureCommand
    ) {
        val trajectoryBounds = command.gesture.trajectoryBounds()
        var nextSegment = 0
        fun reject(reason: String): Boolean {
            runCatching { RuntimeLog.fault("手势", entry.request.description, "DISPATCH_REJECT; requestId=${entry.request.id}; $reason") }
            return false
        }
        val guard = GestureDispatchGuard { segmentIndex, action ->
            // The adapter advances only after the preceding retained pointer completed.
            // An independent gesture cannot acquire a continuation authorization.
            val continuation = segmentIndex == 0 ||
                (command.gesture.willContinue &&
                    command.gesture.additionalStrokes.getOrNull(segmentIndex - 1)?.continuationOfPrevious == true)
            val ready = synchronized(lock) {
                continuation && segmentIndex == nextSegment && current(entry)
            }
            if (!ready) reject("segment_not_ready; segment=$segmentIndex; next=$nextSegment; continuation=$continuation")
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
                        if (invoked || segmentIndex != nextSegment || !current(entry))
                            reject("dispatch_entry_changed; segment=$segmentIndex; next=$nextSegment; invoked=$invoked")
                        else if (!validator.coordinatesCurrent(command))
                            reject("dispatch_coordinate_context_changed; expected=${command.executionContext.coordinateContext}")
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
                                finish(
                                    entry,
                                    if (result == GestureCompletion.CANCELLED) GestureStatus.CANCELLED
                                    else GestureStatus.COMPLETED,
                                    result.name
                                )
                            }
                        }
                    }

                },
                command.id, guard
            ) {
                synchronized(lock) { entry.attempted = true }
                val intent = entry.request.intent
                if (intent is GestureIntent.Tap) {
                    val dispatchUptimeMs = android.os.SystemClock.uptimeMillis()
                    val dispatchElapsedMs = android.os.SystemClock.elapsedRealtime()
                    runCatching {
                        RuntimeLog.normal("手势", entry.request.description,
                            "TAP_DISPATCH_ATTEMPT; requestId=${entry.request.id}; " +
                                "dispatchUptimeMs=$dispatchUptimeMs; dispatchElapsedMs=$dispatchElapsedMs; " +
                                "preferredBounds=${intent.preferredBounds}; targetBounds=${intent.targetBounds}; " +
                                "trajectory=${command.gesture.commands}; durationMs=${command.gesture.durationMs}")
                    }
                }
            }
        }.getOrElse {
            reject("dispatch_exception; type=${it.javaClass.simpleName}")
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
            GestureSubmission.DEFERRED_NOT_READY -> finish(entry, GestureStatus.NOT_DISPATCHED,
                if (synchronized(lock) { entry.attempted }) "platform_dispatch_refused" else "platform_not_dispatched")
            // If the platform call was attempted but no trustworthy receipt exists, do not
            // unblock a later command on speculation. A late platform callback can drain it.
            GestureSubmission.REJECTED -> unknown(entry, "platform_rejected_or_unknown")
        }
    }

    private fun unknown(
        entry: Entry,
        reason: String
    ) {
        val discarded = synchronized(lock) {
            if (active !== entry || entry.settled) return
            entry.settled = true
            pending.toList().also { pending.clear() }
        }
        notify(entry, GestureStatus.UNKNOWN, reason)
        discarded.forEach {
            notify(it, GestureStatus.NOT_DISPATCHED, "previous_physical_result_unknown")
        }
        entry.command?.let { runCatching { visualizer.onFailed(it, reason) } }
        // Do not free the active slot until a real platform terminal callback or host disposal.
    }

    private fun finish(
        entry: Entry,
        status: GestureStatus,
        reason: String
    ) {
        val (notifyResult, actualReason) = synchronized(lock) {
            if (active !== entry) return
            entry.timeout?.cancel(false)
            active = null
            val firstResult = !entry.settled
            entry.settled = true
            firstResult to if (status == GestureStatus.NOT_DISPATCHED && entry.cancelled && !entry.attempted)
                "cancelled_before_dispatch" else reason
        }
        if (notifyResult) {
            notify(entry, status, actualReason)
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
        } else if (status == GestureStatus.COMPLETED || status == GestureStatus.CANCELLED) {
            val fact = "${entry.request.intent.javaClass.simpleName}: 迟到平台回执=$actualReason; 业务结果不变"
            if (actualReason == "CANCELLED") RuntimeLog.fault("手势", entry.request.description, fact)
            else RuntimeLog.normal("手势", entry.request.description, fact)
        }
        pump()
    }

    private fun notify(
        entry: Entry,
        status: GestureStatus,
        reason: String
    ) {
        synchronized(entry.completion) {
            val alreadyDelivered = entry.completion.isDone
            val fact = "${entry.request.intent.javaClass.simpleName}: $status; $reason" +
                "; returnDelayMs=${entry.returnDelayMs}; requestId=${entry.request.id}" +
                (if (alreadyDelivered) "; 调用结果已交付，物理事实继续记录" else "")
            if (status == GestureStatus.COMPLETED || reason == "cancelled_before_dispatch" || reason.startsWith("caller_cancelled") ||
                (reason == "closed" && status == GestureStatus.NOT_DISPATCHED) ||
                (alreadyDelivered && status == GestureStatus.UNKNOWN)) {
                RuntimeLog.normal("手势", entry.request.description, fact)
            } else {
                RuntimeLog.fault("手势", entry.request.description, fact)
            }
            entry.completion.complete(status)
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
                    entry.timeout?.cancel(false)
                }
            }
        }
        worker.execute {
            discarded.forEach {
                if (!it.settled) notify(it, if (it.attempted) GestureStatus.UNKNOWN else GestureStatus.NOT_DISPATCHED, "closed")
            }
            runCatching { visualizer.clear() }
            runCatching { platform.close() }
        }
        worker.shutdown()
    }
}
