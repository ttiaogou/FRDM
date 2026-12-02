package com.paddle.ocr.engine

import com.freedom.ocr.plugin.runtime.OcrEngineRecoveryGuard
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import org.junit.Test

class OcrRecoveryProtectionTest {
    @Test fun blockedNativeTerminationDoesNotBlockChecksOrHardExit() {
        val clock = AtomicLong(0)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val checked = CountDownLatch(1)
        val retired = CountDownLatch(1)
        val escalated = AtomicInteger()
        val failure = AtomicReference<Throwable?>()
        val deadline = OcrInferenceDeadline(clock::get, { entered.countDown(); release.await() })
        val guard = OcrEngineRecoveryGuard(0, clock::get, { escalated.incrementAndGet() })
        clock.set(5_000)
        val terminator = thread(isDaemon = true) { deadline.requestTerminationIfDue() }
        var owner: Thread? = null
        try {
            check(entered.await(5, TimeUnit.SECONDS))
            owner = thread(isDaemon = true) {
                try {
                    check(runCatching { deadline.checkActive() }.exceptionOrNull() is OcrInferenceTimeout)
                    check(!deadline.requestTerminationIfDue())
                    checked.countDown()
                    deadline.retire()
                    retired.countDown()
                } catch (error: Throwable) { failure.set(error); checked.countDown() }
            }
            check(checked.await(5, TimeUnit.SECONDS))
            failure.get()?.let { throw it }
            check(!retired.await(100, TimeUnit.MILLISECONDS))
            clock.set(6_999)
            check(!guard.escalateIfDue())
            clock.set(7_000)
            check(guard.escalateIfDue())
            check(!guard.escalateIfDue() && !guard.finish() && escalated.get() == 1)
        } finally {
            release.countDown()
            terminator.join(5_000)
            owner?.join(5_000)
        }
        failure.get()?.let { throw it }
        check(retired.count == 0L && !deadline.requestTerminationIfDue())
    }

    @Test fun lateOwnerRejectsResultWithoutCallingNativeTermination() {
        val clock = AtomicLong(0)
        val calls = AtomicInteger()
        val deadline = OcrInferenceDeadline(clock::get, { calls.incrementAndGet() })
        clock.set(5_000)
        check(runCatching { deadline.complete() }.exceptionOrNull() is OcrInferenceTimeout)
        deadline.retire()
        check(calls.get() == 0 && !deadline.requestTerminationIfDue())
    }

    @Test fun normalCompletionRetiresWithoutLateNativeSignal() {
        val clock = AtomicLong(0)
        val calls = AtomicInteger()
        val deadline = OcrInferenceDeadline(clock::get, { calls.incrementAndGet() })
        clock.set(4_999)
        check(!deadline.requestTerminationIfDue())
        deadline.complete()
        deadline.retire()
        clock.set(8_000)
        check(!deadline.requestTerminationIfDue() && calls.get() == 0)
    }

    @Test fun elapsedClockJumpIsObservedByBothRecoveryPhases() {
        for (phase in OcrEngineRecoveryGuard.Phase.values()) {
            val clock = AtomicLong(0)
            val fired = CountDownLatch(1)
            val reason = AtomicReference<String>()
            val executor = ScheduledThreadPoolExecutor(1).apply { removeOnCancelPolicy = true }
            val budget = if (phase == OcrEngineRecoveryGuard.Phase.INFERENCE) 7_000L else 30_000L
            val guard = OcrEngineRecoveryGuard(0, clock::get, { reason.set(it); fired.countDown() }, phase)
            val task = scheduleElapsedDeadlineWatchdog(executor, clock::get, budget) { guard.escalateIfDue() }
            try {
                clock.set(budget - 1)
                check(!fired.await(350, TimeUnit.MILLISECONDS))
                clock.set(budget + 14_210)
                check(fired.await(5, TimeUnit.SECONDS))
                check(reason.get() == if (phase == OcrEngineRecoveryGuard.Phase.INFERENCE)
                    "EXIT_GRACE_EXPIRED" else "COLD_LOAD_DEADLINE_EXPIRED")
                check(!guard.finish() && !guard.escalateIfDue())
            } finally { task.cancel(false); executor.shutdownNow() }
        }
    }

    @Test fun delayedWatchdogCannotAuthorizeLateCompletion() {
        val clock = AtomicLong(0)
        val count = AtomicInteger()
        val guard = OcrEngineRecoveryGuard(0, clock::get, { count.incrementAndGet() })
        clock.set(21_210)
        check(!guard.finish() && !guard.escalateIfDue() && count.get() == 1)
    }

    @Test fun failedNativeCleanupIsTypedAndEscalatesOnlyOnce() {
        val cause = IllegalStateException("fixture close failure")
        val failure = runCatching { closeOcrNativeResource("RUN_OPTIONS") { throw cause } }.exceptionOrNull()
        check(failure is OcrNativeCleanupFailure && failure.cause === cause && failure.resource == "RUN_OPTIONS")
        val count = AtomicInteger()
        val guard = OcrEngineRecoveryGuard(0, { 0L }, { reason ->
            check(reason == "ENGINE_RELEASE_FAILED"); count.incrementAndGet()
        })
        check(guard.escalateReleaseFailure())
        check(!guard.escalateReleaseFailure() && !guard.finish() && count.get() == 1)
    }
}
