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
        val deadline = OcrInferenceDeadline(clock::get)
        deadline.setTerminationHandler { entered.countDown(); release.await() }
        val guard = OcrEngineRecoveryGuard(0, clock::get, { escalated.incrementAndGet() }).apply { observeInferenceDeadline(deadline) }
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
        val deadline = OcrInferenceDeadline(clock::get, totalBudgetMs = 5_000L)
        clock.set(5_000)
        check(runCatching { deadline.complete() }.exceptionOrNull() is OcrInferenceTimeout)
        deadline.retire()
        check(!deadline.requestTerminationIfDue())
    }

    @Test fun normalCompletionRetiresWithoutLateNativeSignal() {
        val clock = AtomicLong(0)
        val deadline = OcrInferenceDeadline(clock::get, totalBudgetMs = 30_000L, noProgressBudgetMs = 5_000L)
        clock.set(4_999)
        check(!deadline.requestTerminationIfDue())
        deadline.complete()
        deadline.retire()
        clock.set(8_000)
        check(!deadline.requestTerminationIfDue())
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
        clock.set(7_000)
        check(!guard.finish() && !guard.escalateIfDue() && count.get() == 1)
        check(guard.failureReason() == "EXIT_GRACE_EXPIRED")
    }

    @Test fun completedProgressExtendsNoProgressWindowButNeverTotalBudget() {
        val clock = AtomicLong(0)
        val deadline = OcrInferenceDeadline(clock::get)
        clock.set(4_000)
        check(deadline.recordCompletedProgress(1, "detection"))
        check(deadline.snapshot().softDeadlineAtMs == 9_000L)
        clock.set(8_999)
        check(!deadline.requestTerminationIfDue())
        clock.set(9_000)
        check(deadline.requestTerminationIfDue())
        check(deadline.snapshot().hardDeadlineAtMs == 11_000L)
    }

    @Test fun progressingInferenceCannotExceedTotalBudgetAndLateProgressCannotReviveIt() {
        val clock = AtomicLong(0)
        val deadline = OcrInferenceDeadline(clock::get)
        for (sequence in 1L..7L) {
            clock.set(sequence * 4_000L)
            check(deadline.recordCompletedProgress(sequence, "stage"))
        }
        check(deadline.snapshot().softDeadlineAtMs == 30_000L)
        clock.set(30_000L)
        check(runCatching { deadline.recordCompletedProgress(8L, "late") }.exceptionOrNull() is OcrInferenceTimeout)
        check(deadline.snapshot().status == OcrInferenceDeadline.Status.TIMED_OUT)
        check(deadline.snapshot().hardDeadlineAtMs == 32_000L)
    }

    @Test fun duplicateOrRegressingProgressDoesNotRefreshDeadline() {
        val clock = AtomicLong(0)
        val deadline = OcrInferenceDeadline(clock::get)
        clock.set(2_000L)
        check(deadline.recordCompletedProgress(2L, "stage"))
        clock.set(3_000L)
        check(!deadline.recordCompletedProgress(2L, "duplicate"))
        check(!deadline.recordCompletedProgress(1L, "regressing"))
        check(deadline.snapshot().softDeadlineAtMs == 7_000L)
    }

    @Test fun hostDeadlineCapsInferenceAndReservesExitGrace() {
        val clock = AtomicLong(0)
        val deadline = OcrInferenceDeadline(clock::get, hostDeadlineElapsedMs = 10_000L)
        clock.set(4_000L)
        check(deadline.recordCompletedProgress(1L, "detection"))
        check(deadline.snapshot().softDeadlineAtMs == 8_000L)
        clock.set(7_000L)
        check(deadline.recordCompletedProgress(2L, "recognition"))
        check(deadline.snapshot().softDeadlineAtMs == 8_000L)
        check(deadline.snapshot().hardDeadlineAtMs == 10_000L)
    }

    @Test fun hardEscalationCallbackRunsOutsideGuardLockAndIsClaimedOnce() {
        val clock = AtomicLong(7_000L)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val calls = AtomicInteger()
        val failure = AtomicReference<Throwable?>()
        val guard = OcrEngineRecoveryGuard(0L, clock::get, {
            calls.incrementAndGet()
            entered.countDown()
            release.await()
        })
        val escalator = thread(isDaemon = true) {
            runCatching { guard.escalateIfDue() }.exceptionOrNull()?.let(failure::set)
        }
        try {
            check(entered.await(5, TimeUnit.SECONDS))
            val result = AtomicReference<Boolean?>()
            val finisher = thread(isDaemon = true) { result.set(guard.finish()) }
            finisher.join(1_000L)
            check(!finisher.isAlive) { "finish waited for the external isolation callback" }
            check(result.get() == false)
            check(!guard.escalateIfDue() && calls.get() == 1)
        } finally {
            release.countDown()
            escalator.join(5_000L)
        }
        failure.get()?.let { throw it }
    }

    @Test fun periodicWatchdogSurvivesCallbackFailure() {
        val clock = AtomicLong(0L)
        val failures = AtomicInteger()
        val attempts = AtomicInteger()
        val completed = CountDownLatch(1)
        val executor = ScheduledThreadPoolExecutor(1).apply { removeOnCancelPolicy = true }
        val task = scheduleElapsedDeadlineWatchdog(
            executor,
            clock::get,
            dueAtMs = 0L,
            onFailure = { failures.incrementAndGet() },
        ) {
            if (attempts.incrementAndGet() == 1) error("injected watchdog callback failure")
            completed.countDown()
        }
        try {
            check(completed.await(5, TimeUnit.SECONDS))
            check(attempts.get() >= 2 && failures.get() == 1)
        } finally {
            task.cancel(false)
            executor.shutdownNow()
        }
    }

    @Test fun watchdogSchedulingFailureHasAnExplicitOneShotEscalation() {
        val calls = AtomicInteger()
        val reason = AtomicReference<String?>()
        val guard = OcrEngineRecoveryGuard(0L, { 0L }, {
            calls.incrementAndGet()
            reason.set(it)
        })
        check(guard.escalateWatchdogFailure("WATCHDOG_SCHEDULE_FAILED"))
        check(!guard.escalateWatchdogFailure("WATCHDOG_SCHEDULE_FAILED"))
        check(calls.get() == 1 && reason.get() == "WATCHDOG_SCHEDULE_FAILED")
        check(!guard.finish())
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


    @Test fun timeoutCauseSeparatesNoProgressTotalBudgetAndHostRequestCaps() {
        val noProgressClock = AtomicLong(0)
        val noProgress = OcrInferenceDeadline(noProgressClock::get)
        noProgressClock.set(5_000L)
        val stalled = runCatching { noProgress.checkActive() }.exceptionOrNull()
        check(stalled is OcrInferenceTimeout)
        check(stalled.kind == OcrInferenceTimeoutKind.NO_PROGRESS)

        val totalClock = AtomicLong(0)
        val total = OcrInferenceDeadline(
            totalClock::get,
            totalBudgetMs = 30_000L,
            noProgressBudgetMs = 40_000L,
        )
        totalClock.set(30_000L)
        val exhausted = runCatching { total.checkActive() }.exceptionOrNull()
        check(exhausted is OcrInferenceTimeout)
        check(exhausted.kind == OcrInferenceTimeoutKind.TOTAL_BUDGET)

        val hostClock = AtomicLong(0)
        val host = OcrInferenceDeadline(
            hostClock::get,
            totalBudgetMs = 30_000L,
            noProgressBudgetMs = 40_000L,
            hostDeadlineElapsedMs = 10_000L,
        )
        hostClock.set(8_000L)
        val hostExpired = runCatching { host.checkActive() }.exceptionOrNull()
        check(hostExpired is OcrInferenceTimeout)
        check(hostExpired.kind == OcrInferenceTimeoutKind.HOST_REQUEST)
    }

    @Test fun progressingImageCompletesBeyondLegacyBudgetAndRetiresGuard() {
        val clock = AtomicLong(0L)
        val signals = AtomicInteger()
        val escalations = AtomicInteger()
        val deadline = OcrInferenceDeadline(clock::get, terminate = { signals.incrementAndGet() })
        val guard = OcrEngineRecoveryGuard(0L, clock::get, { escalations.incrementAndGet() }).apply {
            observeInferenceDeadline(deadline)
        }
        for (sequence in 1L..3L) {
            clock.set(sequence * 4_000L)
            check(deadline.recordCompletedProgress(sequence, "recognition"))
            check(!guard.escalateIfDue())
            check(!deadline.requestTerminationIfDue())
        }
        clock.set(12_500L)
        deadline.complete()
        deadline.retire()
        check(guard.finish())
        clock.set(60_000L)
        check(!guard.escalateIfDue() && !deadline.requestTerminationIfDue())
        check(signals.get() == 0 && escalations.get() == 0)
    }

    @Test fun completedInferenceRemainsGuardedUntilNativeCleanupActuallyExits() {
        val clock = AtomicLong(0L)
        val signals = AtomicInteger()
        val escalations = AtomicInteger()
        val deadline = OcrInferenceDeadline(clock::get, terminate = { signals.incrementAndGet() })
        val guard = OcrEngineRecoveryGuard(0L, clock::get, { reason ->
            check(reason == "EXIT_GRACE_EXPIRED")
            escalations.incrementAndGet()
        }).apply { observeInferenceDeadline(deadline) }
        clock.set(4_000L)
        check(deadline.recordCompletedProgress(1L, "recognition"))
        clock.set(6_000L)
        deadline.complete()
        deadline.retire()
        // The native pipeline has returned, but the owner has not yet finished
        // RunOptions.close(): the hard guard still owns the cleanup deadline.
        clock.set(10_999L)
        check(!guard.escalateIfDue())
        check(deadline.hardDeadlineAtMs() == 11_000L)
        check(deadline.snapshot().hardDeadlineAtMs == 11_000L)
        clock.set(11_000L)
        check(guard.escalateIfDue())
        check(!guard.finish() && !guard.escalateIfDue())
        check(!deadline.requestTerminationIfDue())
        check(signals.get() == 0 && escalations.get() == 1)
    }

    @Test fun lateWatchdogPreservesFirstExpiredBudgetAndNeverExtendsHardDeadline() {
        val clock = AtomicLong(0L)
        val signals = AtomicInteger()
        val escalations = AtomicInteger()
        val deadline = OcrInferenceDeadline(clock::get, terminate = { signals.incrementAndGet() })
        val guard = OcrEngineRecoveryGuard(0L, clock::get, { escalations.incrementAndGet() }).apply {
            observeInferenceDeadline(deadline)
        }
        // Reproduce the ocr-78 guard delay, without pretending to reproduce Android scheduling.
        clock.set(58_883L)
        check(guard.escalateIfDue())
        val timeout = runCatching { deadline.checkActive() }.exceptionOrNull()
        check(timeout is OcrInferenceTimeout && timeout.kind == OcrInferenceTimeoutKind.NO_PROGRESS)
        check(deadline.snapshot().softDeadlineAtMs == 5_000L)
        check(deadline.snapshot().hardDeadlineAtMs == 7_000L)
        check(!guard.finish() && !guard.escalateIfDue())
        check(signals.get() == 1 && escalations.get() == 1)
    }

    @Test fun lateHostCapDoesNotReplaceEarlierNoProgressCause() {
        val clock = AtomicLong(0L)
        val deadline = OcrInferenceDeadline(clock::get, hostDeadlineElapsedMs = 10_000L)
        clock.set(20_000L)
        val timeout = runCatching { deadline.checkActive() }.exceptionOrNull()
        check(timeout is OcrInferenceTimeout && timeout.kind == OcrInferenceTimeoutKind.NO_PROGRESS)
        check(deadline.snapshot().softDeadlineAtMs == 5_000L)
        check(deadline.snapshot().hardDeadlineAtMs == 7_000L)
    }

}
