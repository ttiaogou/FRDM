package com.freedom.ocr.plugin.runtime

import org.junit.Test
import com.freedom.ocr.plugin.OcrPluginRequestSlot
import com.freedom.ocr.plugin.OcrPluginLifecycle
import com.freedom.ocr.plugin.model.BundledModelFile
import com.freedom.ocr.plugin.model.prepareBundledModel
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import org.junit.Assert.*
import com.paddle.ocr.engine.OcrInferenceDeadline
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import com.paddle.ocr.engine.*
import com.paddle.ocr.PaddleOCRConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import com.paddle.ocr.engine.OcrInferenceTimeout

/** Native OCR deadlines and cache lifetimes in the existing plugin module. */
class OcrPluginRuntimeProtectionTest {

    @Test
    fun pluginRequestSlotRejectsBusyCallsWithoutBlockingOrReleasingCurrentOwner() {
        val slot = OcrPluginRequestSlot()
        assertTrue(slot.tryEnter())
        assertFalse(slot.tryEnter())
        slot.leave()
        assertTrue(slot.tryEnter())
        slot.leave()
    }

    @Test
    fun retiredBindingRejectsLateDecodedRequestAndKeepsReleaseCurrent() {
        val lifecycle = OcrPluginLifecycle()
        assertNull(lifecycle.requestEpoch())
        lifecycle.bind()
        val request = requireNotNull(lifecycle.requestEpoch())
        val release = lifecycle.retire()
        assertNull(lifecycle.requestEpoch())
        assertFalse(lifecycle.isCurrent(request))
        assertTrue(lifecycle.isCurrent(release))
    }

    @Test
    fun rebindInvalidatesOnlyOldReleaseAndOldRequestEpochs() {
        val lifecycle = OcrPluginLifecycle()
        lifecycle.bind()
        val first = requireNotNull(lifecycle.requestEpoch())
        val release = lifecycle.retire()
        lifecycle.bind()
        val second = requireNotNull(lifecycle.requestEpoch())
        assertFalse(lifecycle.isCurrent(first))
        assertFalse(lifecycle.isCurrent(release))
        assertTrue(lifecycle.isCurrent(second))
        val unbind = lifecycle.retire()
        val destroy = lifecycle.retire()
        assertFalse(lifecycle.isCurrent(unbind))
        assertTrue(lifecycle.isCurrent(destroy))
        assertNull(lifecycle.requestEpoch())
    }

    @Test
    fun characterDictionaryReadsOnlySuppliedModelFile() {
        val directory = Files.createTempDirectory("ocr-dictionary").toFile()
        try {
            val dictionary = File(directory, "inference.yml")
            dictionary.writeText("PostProcess:\n  character_dict:\n    - A\n    - B\n")
            assertEquals(listOf("A", "B", " "), com.paddle.ocr.model.ModelConfig.parse(dictionary).characterList)
            assertTrue(dictionary.delete())
            assertThrows(com.paddle.ocr.model.OCRError.ConfigParseFailed::class.java) {
                com.paddle.ocr.model.ModelConfig.parse(dictionary)
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun bundledSpec(path: String, text: String) = BundledModelFile(
        path, text.toByteArray().size.toLong(),
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) },
    )

    @Test
    fun nativeTerminationStartDoesNotBuildPipeMessageWithoutRequestJournal() {
        var builds = 0
        OcrPluginDiagnosticRelay.deadlineSignalStarting("no-journal") {
            builds++
            "unused"
        }
        assertEquals(0, builds)
    }

    @Test
    fun bundledModelReusesValidFilesAndRepairsSameSizeCorruption() {
        val root = Files.createTempDirectory("ocr-bundled-model").toFile()
        try {
            val destination = File(root, "model")
            val spec = bundledSpec("det/inference.onnx", "abc")
            var reads = 0
            val open: (String) -> java.io.InputStream = { reads++; "abc".byteInputStream() }
            assertTrue(prepareBundledModel(destination, listOf(spec), open))
            assertFalse(prepareBundledModel(destination, listOf(spec), open))
            assertEquals(1, reads)
            File(destination, spec.path).writeText("xyz")
            assertTrue(prepareBundledModel(destination, listOf(spec), open))
            assertEquals("abc", File(destination, spec.path).readText())
            assertEquals(2, reads)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun incompleteOrWrongBundledUpdateDoesNotReplaceInstalledModel() {
        val root = Files.createTempDirectory("ocr-model-update").toFile()
        try {
            val destination = File(root, "model")
            val a = bundledSpec("det/inference.onnx", "old-det")
            val b = bundledSpec("rec/inference.onnx", "old-rec")
            prepareBundledModel(destination, listOf(a, b)) { if (it == a.path) "old-det".byteInputStream() else "old-rec".byteInputStream() }
            val next = listOf(bundledSpec(a.path, "new-det"), bundledSpec(b.path, "new-rec"))
            assertTrue(runCatching {
                prepareBundledModel(destination, next) { if (it == a.path) "new-det".byteInputStream() else "bad-rec".byteInputStream() }
            }.isFailure)
            assertTrue(a.matches(destination) && b.matches(destination))
            assertFalse(File(root, "model.staging").exists())
            assertTrue(runCatching {
                prepareBundledModel(destination, next) { throw java.io.FileNotFoundException(it) }
            }.isFailure)
            assertTrue(a.matches(destination) && b.matches(destination))
            assertTrue(prepareBundledModel(destination, next) { if (it == a.path) "new-det".byteInputStream() else "new-rec".byteInputStream() })
            assertTrue(next.all { it.matches(destination) })
            assertFalse(File(root, "model.previous").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun interruptedModelPromotionRestoresValidPreviousFiles() {
        val root = Files.createTempDirectory("ocr-model-recovery").toFile()
        try {
            val destination = File(root, "model")
            val spec = bundledSpec("rec/inference.yml", "dictionary")
            prepareBundledModel(destination, listOf(spec)) { "dictionary".byteInputStream() }
            assertTrue(destination.renameTo(File(root, "model.previous")))
            File(root, "model.staging").mkdirs()
            assertFalse(prepareBundledModel(destination, listOf(spec)) { error("valid previous files need no extraction") })
            assertTrue(spec.matches(destination))
            assertFalse(File(root, "model.previous").exists())
            assertFalse(File(root, "model.staging").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    // Behavior cases run through the production OCR guards and policy components.
    @Test
    fun coldLoadHasIndependentBudgetAndDoesNotConsumeHotInferenceBudget() = NativeExitFixture().coldLoadHasIndependentBudgetAndDoesNotConsumeHotInferenceBudget()

    @Test
    fun lateAcquisitionCannotSucceedEvenWhenWatchdogCallbackHasNotRun() = NativeExitFixture().lateAcquisitionCannotSucceedEvenWhenWatchdogCallbackHasNotRun()

    @Test
    fun blockedNativeTerminationCannotBlockIndependentHardRecovery() = NativeExitFixture().blockedNativeTerminationCannotBlockIndependentHardRecovery()

    @Test
    fun actualExitAndCleanupRetireOldWatchdog() = NativeExitFixture().actualExitAndCleanupRetireOldWatchdog()

    @Test
    fun failedReleaseEscalatesImmediatelyAndCannotPublishSuccess() = NativeExitFixture().failedReleaseEscalatesImmediatelyAndCannotPublishSuccess()

    private class NativeExitFixture {
        fun coldLoadHasIndependentBudgetAndDoesNotConsumeHotInferenceBudget() {
            var now = 100L
            val reasons = mutableListOf<String>()
            val cold = OcrEngineRecoveryGuard(AtomicReference<OcrEngineRecoveryGuard.Failure?>(null), now, { now }, { reasons.add(it) },
                OcrEngineRecoveryGuard.Phase.COLD_LOAD)
            now = 29_999L
            assertFalse(cold.escalateIfDue())
            assertTrue(cold.finish())
            val hot = OcrEngineRecoveryGuard(AtomicReference<OcrEngineRecoveryGuard.Failure?>(null), now, { now }, { reasons.add(it) })
            now += 6999L
            assertFalse(cold.escalateIfDue())
            assertFalse(hot.escalateIfDue())
            now += 1L
            assertTrue(hot.escalateIfDue())
            assertEquals(listOf("EXIT_GRACE_EXPIRED"), reasons)
        }

        fun lateAcquisitionCannotSucceedEvenWhenWatchdogCallbackHasNotRun() {
            var now = 0L
            val reasons = mutableListOf<String>()
            val cold = OcrEngineRecoveryGuard(AtomicReference<OcrEngineRecoveryGuard.Failure?>(null), 0L, { now }, { reasons.add(it) },
                OcrEngineRecoveryGuard.Phase.COLD_LOAD)
            now = 30_000L
            assertFalse(cold.finish())
            assertFalse(cold.escalateIfDue())
            assertEquals(listOf("COLD_LOAD_DEADLINE_EXPIRED"), reasons)
        }

        fun blockedNativeTerminationCannotBlockIndependentHardRecovery() {
            val now = AtomicLong(0L)
            val entered = CountDownLatch(1)
            val release = CountDownLatch(1)
            val hardExit = CountDownLatch(1)
            val deadline = OcrInferenceDeadline(now::get, {
                entered.countDown()
                release.await()
            })
            val guard = OcrEngineRecoveryGuard(AtomicReference<OcrEngineRecoveryGuard.Failure?>(null), 0L, now::get, { hardExit.countDown() })
            now.set(5000L)
            val softWorker = Thread { deadline.requestTerminationIfDue() }.apply {
                isDaemon = true
                start()
            }
            try {
                assertTrue(entered.await(2, TimeUnit.SECONDS))
                now.set(7000L)
                // Deliberately do not call deadline.checkActive: the native cancellation owns
                // that lock. A separate guard must remain callable while it is blocked.
                assertTrue(guard.escalateIfDue())
                assertEquals(0L, hardExit.count)
                assertFalse(guard.finish())
                assertTrue(softWorker.isAlive)
            } finally {
                release.countDown()
                softWorker.join(2000L)
            }
            assertFalse(softWorker.isAlive)
            deadline.retire()
            assertFalse(guard.escalateIfDue())
        }

        fun actualExitAndCleanupRetireOldWatchdog() {
            var now = 0L
            val reasons = mutableListOf<String>()
            val old = OcrEngineRecoveryGuard(AtomicReference<OcrEngineRecoveryGuard.Failure?>(null), now, { now }, { reasons.add(it) })
            now = 5500L
            assertTrue(old.finish())
            val next = OcrEngineRecoveryGuard(AtomicReference<OcrEngineRecoveryGuard.Failure?>(null), now, { now }, { reasons.add(it) })
            now = 7000L
            assertFalse(old.escalateIfDue())
            assertFalse(next.escalateIfDue())
            assertTrue(old.finish())
            assertFalse(old.escalateReleaseFailure())
            assertTrue(reasons.isEmpty())
        }

        fun failedReleaseEscalatesImmediatelyAndCannotPublishSuccess() {
            val reasons = mutableListOf<String>()
            val guard = OcrEngineRecoveryGuard(AtomicReference<OcrEngineRecoveryGuard.Failure?>(null), 0L, { 5500L }, { reasons.add(it) })
            assertTrue(guard.escalateReleaseFailure())
            assertFalse(guard.escalateReleaseFailure())
            assertFalse(guard.finish())
            assertEquals(listOf("ENGINE_RELEASE_FAILED"), reasons)
        }
    }

    @Test
    fun oneImageSharesBudgetAcrossDetectionAndRecognition() = InferenceDeadlineFixture().oneImageSharesBudgetAcrossDetectionAndRecognition()

    @Test
    fun lateSuccessCannotPublishEvenIfWatchdogWasDelayed() = InferenceDeadlineFixture().lateSuccessCannotPublishEvenIfWatchdogWasDelayed()

    @Test
    fun successfulOrRetiredRequestCannotCancelItsSuccessor() = InferenceDeadlineFixture().successfulOrRetiredRequestCannotCancelItsSuccessor()

    @Test
    fun failedRequestRetirementStopsWatchdog() = InferenceDeadlineFixture().failedRequestRetirementStopsWatchdog()

    private class InferenceDeadlineFixture {
        fun oneImageSharesBudgetAcrossDetectionAndRecognition() {
            var now = 100L
            var calls = 0
            val deadline = OcrInferenceDeadline({ now }, { calls++ })
            now = 3100L
            deadline.checkActive()
            now = 5099L
            deadline.checkActive()
            assertEquals(0, calls)
            now = 5100L
            assertTrue(deadline.requestTerminationIfDue())
            assertFalse(deadline.requestTerminationIfDue())
            assertThrows(OcrInferenceTimeout::class.java) { deadline.checkActive() }
            assertThrows(OcrInferenceTimeout::class.java) { deadline.complete() }
            assertEquals(1, calls)
        }

        fun lateSuccessCannotPublishEvenIfWatchdogWasDelayed() {
            var now = 0L
            var calls = 0
            val deadline = OcrInferenceDeadline({ now }, { calls++ })
            now = 5001L
            assertThrows(OcrInferenceTimeout::class.java) { deadline.complete() }
            assertEquals(1, calls)
            deadline.retire()
            assertFalse(deadline.requestTerminationIfDue())
        }

        fun successfulOrRetiredRequestCannotCancelItsSuccessor() {
            var now = 0L
            var oldCalls = 0
            val first = OcrInferenceDeadline({ now }, { oldCalls++ })
            now = 100L
            first.complete()
            var newCalls = 0
            val second = OcrInferenceDeadline({ now }, { newCalls++ })
            now = 5100L
            assertFalse(first.requestTerminationIfDue())
            assertTrue(second.requestTerminationIfDue())
            assertEquals(0, oldCalls)
            assertEquals(1, newCalls)
        }

        fun failedRequestRetirementStopsWatchdog() {
            var now = 0L
            var calls = 0
            val deadline = OcrInferenceDeadline({ now }, { calls++ })
            deadline.retire()
            now = 6000L
            assertFalse(deadline.requestTerminationIfDue())
            assertEquals(0, calls)
        }
    }

    @Test
    fun differentImageSizesReuseTheSameEngineKey() = EngineCacheFixture().differentImageSizesReuseTheSameEngineKey()

    @Test
    fun requestLimitRetainsOriginalPrecedence() = EngineCacheFixture().requestLimitRetainsOriginalPrecedence()

    @Test
    fun modelVersionThreadsAndOtherConfigStillInvalidateEngineKey() = EngineCacheFixture().modelVersionThreadsAndOtherConfigStillInvalidateEngineKey()

    private class EngineCacheFixture {
        private val defaultConfig = PaddleOCRConfig()

        private fun key(
            config: PaddleOCRConfig = defaultConfig,
            model: String = "ppocrv6_small",
            version: String = "1",
            threads: Int = 2,
        ) = OcrEngineHolder.EngineKey.from(model, version, threads, config)

        fun differentImageSizesReuseTheSameEngineKey() {
            val dimensions = listOf(429, 296, 425, 169, 265, 296, 425)
            val keys = dimensions.map { longSide ->
                key(defaultConfig.copy(detMaxSideLimit = resolveDetectionMaxSideLimit(0, longSide)))
            }
            assertEquals(1, keys.distinct().size)
        }

        fun requestLimitRetainsOriginalPrecedence() {
            assertEquals(429, resolveDetectionMaxSideLimit(0, 429))
            assertEquals(169, resolveDetectionMaxSideLimit(0, 169))
            assertEquals(512, resolveDetectionMaxSideLimit(512, 429))
            assertEquals(296, resolveDetectionMaxSideLimit(-1, 296))
            assertEquals(4000, resolveDetectionMaxSideLimit(0, 0))
            assertEquals(4000, resolveDetectionMaxSideLimit(-1, -1))
        }

        fun modelVersionThreadsAndOtherConfigStillInvalidateEngineKey() {
            val original = key()
            assertNotEquals(original, key(model = "other"))
            assertNotEquals(original, key(version = "2"))
            assertNotEquals(original, key(threads = 4))
            listOf(
                defaultConfig.copy(detLimitSideLen = 96),
                defaultConfig.copy(detLimitType = "max"),
                defaultConfig.copy(detThresh = 0.4f),
                defaultConfig.copy(detBoxThresh = 0.7f),
                defaultConfig.copy(detUnclipRatio = 1.8f),
                defaultConfig.copy(recScoreThresh = 0.5f),
                defaultConfig.copy(recBatchSize = 2),
            ).forEach { assertNotEquals(original, key(it)) }
        }
    }
}


class OcrEngineRecoveryGuardTest {
    @Test fun blockedColdLoadEscalatesOnceAtHardDeadline() {
        val now = AtomicLong(0L)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val exited = CountDownLatch(1)
        val reasons = mutableListOf<String>()
        val cold = OcrEngineRecoveryGuard(AtomicReference<OcrEngineRecoveryGuard.Failure?>(null), 0L, now::get, { reasons.add(it) },
            OcrEngineRecoveryGuard.Phase.COLD_LOAD)
        val worker = Thread {
            entered.countDown()
            release.await()
            cold.finish()
            exited.countDown()
        }.apply { isDaemon = true; start() }
        try {
            assertTrue(entered.await(2, TimeUnit.SECONDS))
            now.set(29_999L)
            assertFalse(cold.escalateIfDue())
            now.set(30_000L)
            assertTrue(cold.escalateIfDue())
            assertFalse(cold.escalateIfDue())
            assertTrue(worker.isAlive)
        } finally {
            release.countDown()
            worker.join(2000L)
        }
        assertEquals(0L, exited.count)
        assertFalse(cold.finish())
        assertEquals(listOf("COLD_LOAD_DEADLINE_EXPIRED"), reasons)
    }

    @Test fun lateHotExitCannotSucceedBeforeDelayedWatchdog() {
        val reasons = mutableListOf<String>()
        val hot = OcrEngineRecoveryGuard(AtomicReference<OcrEngineRecoveryGuard.Failure?>(null), 0L, { 7000L }, { reasons.add(it) })
        assertFalse(hot.finish())
        assertFalse(hot.escalateIfDue())
        assertEquals(listOf("EXIT_GRACE_EXPIRED"), reasons)
    }

    @Test fun softCancelAndHardRecoveryShareStartAndRetireOnlyAfterCleanup() {
        var now = 100L
        val events = mutableListOf<String>()
        val deadline = OcrInferenceDeadline({ now }, { events.add("terminate") }, startedAtMs = now)
        val guard = OcrEngineRecoveryGuard(AtomicReference<OcrEngineRecoveryGuard.Failure?>(null), now, { now }, { events.add(it) })
        now = 5100L
        assertTrue(deadline.requestTerminationIfDue())
        assertThrows(OcrInferenceTimeout::class.java) { deadline.complete() }
        deadline.retire()
        now = 6000L
        assertFalse(guard.escalateIfDue())
        events += "actual-exit-and-cleanup"
        assertTrue(guard.finish())
        now = 7100L
        assertFalse(guard.escalateIfDue())
        assertFalse(deadline.requestTerminationIfDue())
        assertEquals(listOf("terminate", "actual-exit-and-cleanup"), events)
    }

    @Test fun hardRecoveryWaitsForSoftBudgetAndExitGrace() {
        var now = 100L
        val reasons = mutableListOf<String>()
        val guard = OcrEngineRecoveryGuard(AtomicReference<OcrEngineRecoveryGuard.Failure?>(null), now, { now }, { reasons.add(it) })
        now = 7099L
        assertFalse(guard.escalateIfDue())
        now = 7100L
        assertTrue(guard.escalateIfDue())
        assertFalse(guard.escalateIfDue())
        assertFalse(guard.finish())
        assertEquals(listOf("EXIT_GRACE_EXPIRED"), reasons)
    }

    // PP stable dynamic-deadline and native cleanup behavior coverage.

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
        val guard = OcrEngineRecoveryGuard(AtomicReference<OcrEngineRecoveryGuard.Failure?>(null), 0, clock::get, { escalated.incrementAndGet() }, inferenceDeadline = deadline)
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
            val guard = OcrEngineRecoveryGuard(AtomicReference<OcrEngineRecoveryGuard.Failure?>(null), 0, clock::get, { reason.set(it); fired.countDown() }, phase)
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
        val guard = OcrEngineRecoveryGuard(AtomicReference<OcrEngineRecoveryGuard.Failure?>(null), 0, clock::get, { count.incrementAndGet() })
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
        val processFailure = AtomicReference<OcrEngineRecoveryGuard.Failure?>(null)
        val guard = OcrEngineRecoveryGuard(processFailure, 0L, clock::get, {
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
            check(processFailure.get()?.reason == "EXIT_GRACE_EXPIRED")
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
        val guard = OcrEngineRecoveryGuard(AtomicReference<OcrEngineRecoveryGuard.Failure?>(null), 0L, { 0L }, {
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
        val guard = OcrEngineRecoveryGuard(AtomicReference<OcrEngineRecoveryGuard.Failure?>(null), 0, { 0L }, { reason ->
            check(reason == "ENGINE_RELEASE_FAILED"); count.incrementAndGet()
        })
        check(guard.escalateReleaseFailure())
        check(!guard.escalateReleaseFailure() && !guard.finish() && count.get() == 1)
    }


    @Test fun unresolvedQuarantineSchedulesOneIdentityAndExitCannotReviveOldRequest() {
        val process = AtomicReference<OcrEngineRecoveryGuard.Failure?>(null)
        val clock = AtomicLong(0L)
        val scheduled = mutableListOf<OcrEngineRecoveryGuard.Failure>()
        val guard = OcrEngineRecoveryGuard(process, 0, clock::get, {}, onQuarantined = { scheduled += it })
        clock.set(5_000)
        check(!guard.escalateIfDue() && scheduled.isEmpty())
        clock.set(7_000)
        check(guard.escalateIfDue() && !guard.escalateIfDue())
        val fault = scheduled.single()
        check(process.get() === fault)
        var reserved = 0
        check(OcrEngineRecoveryGuard.claimProcessExit(process, fault, releaseUnusedExit = { error("unexpected unused reservation") }) { reserved++; true })
        check(process.get()?.exitClaimed == true && process.get()?.reason == fault.reason)
        check(!guard.finish { error("exit already owns the fault") })
        check(!OcrEngineRecoveryGuard.claimProcessExit(process, fault, releaseUnusedExit = { error("unexpected unused reservation") }) { error("duplicate reservation") })
        check(reserved == 1)
    }

    @Test fun safeRetirementAndForeignQuarantineDefeatDelayedProcessExit() {
        val process = AtomicReference<OcrEngineRecoveryGuard.Failure?>(null)
        val guard = OcrEngineRecoveryGuard(process, 0L, { 7_000L }, {})
        check(guard.escalateIfDue())
        val old = checkNotNull(process.get())
        check(!guard.finish { true } && process.get() == null)
        check(!OcrEngineRecoveryGuard.claimProcessExit(process, old, releaseUnusedExit = { error("unexpected unused reservation") }) { error("safe fault must not reserve") })
        val next = OcrEngineRecoveryGuard.Failure("EXIT_GRACE_EXPIRED")
        process.set(next)
        check(!OcrEngineRecoveryGuard.claimProcessExit(process, old, releaseUnusedExit = { error("unexpected unused reservation") }) { error("foreign fault") })
        check(!OcrEngineRecoveryGuard.claimProcessExit(process, next, releaseUnusedExit = { error("unexpected unused reservation") }) { false })
        check(process.get() === next)
    }

    @Test fun unusedProcessExitReservationIsReturnedWhenSafeRetirementWins() {
        val directory = java.nio.file.Files.createTempDirectory("ocr-unused-exit").toFile()
        val marker = java.io.File(directory, "ocr-recovery-exit")
        try {
            val process = AtomicReference<OcrEngineRecoveryGuard.Failure?>(null)
            val guard = OcrEngineRecoveryGuard(process, 0L, { 7_000L }, {})
            check(guard.escalateIfDue())
            val old = checkNotNull(process.get())
            var returned = 0
            check(!OcrEngineRecoveryGuard.claimProcessExit(process, old, releaseUnusedExit = {
                check(marker.delete())
                returned++
            }) {
                check(marker.createNewFile())
                check(!guard.finish { true })
                true
            })
            check(process.get() == null && !marker.exists() && returned == 1)
            val next = OcrEngineRecoveryGuard.Failure("ENGINE_RELEASE_FAILED")
            process.set(next)
            check(OcrEngineRecoveryGuard.claimProcessExit(process, next, releaseUnusedExit = {
                error("claimed exit must retain its reservation")
            }) { marker.createNewFile() })
            check(marker.exists() && process.get()?.exitClaimed == true)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun processExitBudgetSurvivesProcessRecreationUntilFreshSuccess() {
        val directory = java.nio.file.Files.createTempDirectory("ocr-exit-budget").toFile()
        val marker = java.io.File(directory, "ocr-recovery-exit")
        try {
            fun attempt(): Boolean {
                val fault = OcrEngineRecoveryGuard.Failure("ENGINE_RELEASE_FAILED")
                val process = AtomicReference<OcrEngineRecoveryGuard.Failure?>(fault)
                return OcrEngineRecoveryGuard.claimProcessExit(process, fault, releaseUnusedExit = { error("unexpected unused reservation") }) { marker.createNewFile() }
            }
            check(attempt())
            check(!attempt()) // New in-memory process state must not reset the disk budget.
            check(marker.delete()) // Only a successful fresh recognition clears the marker.
            check(attempt())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun hardTimeoutRecoveryWaitsForRetirementAndNeverRevivesOldRequest() {
        for (phase in OcrEngineRecoveryGuard.Phase.values()) {
            val clock = AtomicLong(0)
            val process = AtomicReference<OcrEngineRecoveryGuard.Failure?>(null)
            val reports = mutableListOf<String>()
            val guard = OcrEngineRecoveryGuard(process, 0, clock::get, { reports += it }, phase)
            clock.set(if (phase == OcrEngineRecoveryGuard.Phase.INFERENCE) 7_000L else 30_000L)
            check(guard.escalateIfDue())
            val oldFailure = checkNotNull(process.get())
            var retireCalls = 0
            check(!guard.finish {
                retireCalls++
                check(process.get() === oldFailure)
                check(!guard.escalateIfDue())
                true
            })
            check(process.get() == null && retireCalls == 1 && reports == listOf(oldFailure.reason))
            val next = OcrEngineRecoveryGuard(process, clock.get(), clock::get, {})
            clock.addAndGet(7_000)
            check(next.escalateIfDue())
            val newFailure = checkNotNull(process.get())
            check(!guard.finish { error("old guard must not retire again") })
            check(process.get() === newFailure && !guard.escalateIfDue())
        }
    }

    @Test fun hardTimeoutRecoveryRetainsIsolationWithoutSuccessfulRetirement() {
        for (retirement in listOf<(() -> Boolean)?>(null, { false }, { error("close failed") })) {
            val process = AtomicReference<OcrEngineRecoveryGuard.Failure?>(null)
            val guard = OcrEngineRecoveryGuard(process, 0L, { 7_000L }, {})
            check(guard.escalateIfDue())
            val failure = process.get()
            val result = runCatching { guard.finish(retirement) }
            check(result.getOrNull() != true && process.get() === failure)
            check(!guard.finish { error("retirement must not be retried") })
        }
        for (reason in listOf("ENGINE_RELEASE_FAILED", "WATCHDOG_TASK_FAILED")) {
            val process = AtomicReference<OcrEngineRecoveryGuard.Failure?>(null)
            val guard = OcrEngineRecoveryGuard(process, 0L, { 0L }, {})
            if (reason == "ENGINE_RELEASE_FAILED") guard.escalateReleaseFailure()
            else guard.escalateWatchdogFailure(reason)
            check(!guard.finish { error("uncertain failure must not attempt retirement") })
            check(process.get()?.reason == reason)
        }
    }

    @Test fun normalExitAndUnownedIsolationCannotInvokeHardRecovery() {
        val process = AtomicReference<OcrEngineRecoveryGuard.Failure?>(null)
        val normal = OcrEngineRecoveryGuard(process, 0L, { 0L }, {})
        check(normal.finish { error("normal completion must retain its engine") })
        val existing = OcrEngineRecoveryGuard.Failure("EXIT_GRACE_EXPIRED")
        process.set(existing)
        val other = OcrEngineRecoveryGuard(process, 0L, { 7_000L }, {})
        check(!other.finish { error("foreign isolation must not be cleared") })
        check(process.get() === existing)
    }

    @Test fun nativeResourceScopeReleasesPartialAcquisitionsAndPreservesFailure() {
        val primary = IllegalStateException("operation failure")
        val released = mutableListOf<String>()
        val failure = runCatching {
            withOcrNativeResources {
                own("first", Any()) { released += "first"; error("first close") }
                val second = own("second", Any()) { released += "second" }
                release(second)
                own("third", Any()) { released += "third"; error("third close") }
                throw primary
            }
        }.exceptionOrNull()
        check(failure is OcrNativeCleanupFailure && failure.resource == "third")
        check(failure.suppressed.any { it === primary })
        check(failure.suppressed.any { it is OcrNativeCleanupFailure && it.resource == "first" })
        check(released == listOf("second", "third", "first"))
    }

    @Test fun nativeResourceScopeTransfersOutputOnlyAfterSafeTemporaryCleanup() {
        val output = Any()
        val released = mutableListOf<String>()
        val returned = withOcrNativeResources {
            own("temporary", Any()) { released += "temporary" }
            transfer(own("output", output) { released += "output" })
        }
        check(returned === output && released == listOf("temporary"))
        val failure = runCatching {
            withOcrNativeResources {
                own("temporary", Any()) { released += "failed temporary"; error("close") }
                transfer(own("output", output) { released += "failed output" })
            }
        }.exceptionOrNull()
        check(failure is OcrNativeCleanupFailure && failure.resource == "temporary")
        check(released == listOf("temporary", "failed temporary", "failed output"))

        var closeAttempts = 0
        val earlyFailure = runCatching {
            withOcrNativeResources {
                val resource = own("early", Any()) { closeAttempts++; error("close") }
                release(resource)
            }
        }.exceptionOrNull()
        check(earlyFailure is OcrNativeCleanupFailure && closeAttempts == 1)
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

        // Advance across the exact cutoff between cancellation and active checks.
        for ((kind, cutoff, hostCap) in listOf(
            Triple(OcrInferenceTimeoutKind.HOST_REQUEST, 8_000L, 10_000L),
            Triple(OcrInferenceTimeoutKind.TOTAL_BUDGET, 30_000L, null),
            Triple(OcrInferenceTimeoutKind.NO_PROGRESS, 5_000L, null),
        )) {
            val reads = AtomicInteger()
            val crossing = OcrInferenceDeadline(
                { if (reads.getAndIncrement() == 0) cutoff - 1L else cutoff },
                totalBudgetMs = 30_000L,
                noProgressBudgetMs = if (kind == OcrInferenceTimeoutKind.NO_PROGRESS) 5_000L else 40_000L,
                startedAtMs = 0L,
                hostDeadlineElapsedMs = hostCap,
            )
            val expired = runCatching { crossing.checkActive() }.exceptionOrNull()
            check(expired is OcrInferenceTimeout && expired.kind == kind)
            check(crossing.snapshot().status == OcrInferenceDeadline.Status.TIMED_OUT)
            check(crossing.snapshot().hardDeadlineAtMs == cutoff + 2_000L)
        }
    }

    @Test fun progressingImageCompletesBeyondLegacyBudgetAndRetiresGuard() {
        val clock = AtomicLong(0L)
        val signals = AtomicInteger()
        val escalations = AtomicInteger()
        val deadline = OcrInferenceDeadline(clock::get, terminate = { signals.incrementAndGet() })
        val guard = OcrEngineRecoveryGuard(AtomicReference<OcrEngineRecoveryGuard.Failure?>(null), 0L, clock::get, { escalations.incrementAndGet() }, inferenceDeadline = deadline)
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
        val guard = OcrEngineRecoveryGuard(AtomicReference<OcrEngineRecoveryGuard.Failure?>(null), 0L, clock::get, { reason ->
            check(reason == "EXIT_GRACE_EXPIRED")
            escalations.incrementAndGet()
        }, inferenceDeadline = deadline)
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
        val guard = OcrEngineRecoveryGuard(AtomicReference<OcrEngineRecoveryGuard.Failure?>(null), 0L, clock::get, { escalations.incrementAndGet() }, inferenceDeadline = deadline)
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
