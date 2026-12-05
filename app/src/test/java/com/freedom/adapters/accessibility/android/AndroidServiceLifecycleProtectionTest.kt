package com.freedom.adapters.accessibility.android

import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import com.freedom.core.runtime.ScheduledTask
import com.freedom.core.runtime.TaskScheduler
import org.junit.Assert.assertFalse
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter

class ActivityRecoveryDeviceFixtureTest {
    private fun fixture(name: String): String =
        requireNotNull(javaClass.classLoader?.getResourceAsStream("recovery/" + name)) {
            "Missing real-device recovery fixture: " + name
        }.bufferedReader().use { it.readText() }

    @Test
    fun processRestartShowsBusinessProofWithMissingActivityAndSafeRejection() {
        val log = fixture("device-process-restart-033243.txt")
        assertTrue(log.contains("PROCESS_RESTART_CHECKPOINT"))
        assertTrue(log.contains("SERVICE_RECONNECT_CHECKPOINT"))
        assertTrue(log.contains("RECOVERY_VERIFIED"))
        assertTrue(log.contains("activity=UNKNOWN"))
        assertTrue(log.contains("APP_NOT_READY"))
    }

    @Test
    fun reconnectEvidenceIncludesLegitimateQuietPeriodAndLaterGestureCancellation() {
        val log = fixture("device-service-reconnect-031120.txt")
        assertTrue(log.contains("STARTING->READY"))
        assertTrue(log.contains("列表滚动被系统取消"))
    }

    /** Sanitized real-device milestones: their order distinguishes observation from resumed work. */
    private fun assertMilestonesInOrder(log: String, vararg milestones: String) {
        var offset = 0
        for (milestone in milestones) {
            val next = log.indexOf(milestone, offset)
            assertTrue("Missing or out-of-order real-device milestone: $milestone", next >= 0)
            offset = next + milestone.length
        }
    }

    @Test
    fun realDeviceServiceReconnectionReacquiresLeaseAndContinuesAutonomousWork() {
        val log = fixture("device-service-reconnect-success-163046.txt")
        assertMilestonesInOrder(
            log,
            "事件=DISCONNECTED；runGeneration=2",
            "任务协调[RELEASED]：task=AI_REPLY_PRIVATE_MESSAGES",
            "事件=DESTROYED；runGeneration=3",
            "事件=RESET；mode=ACCOUNT_BROWSE；reason=AI 模式恢复；runGeneration=4",
            "任务协调[OWNED]：task=AI_REPLY_PRIVATE_MESSAGES；reason=启动私人消息任务；runGeneration=5",
            "TYPE_WINDOW_STATE_CHANGED；事件类型值=32；来源应用=com.immomo.momo；原始控件类名=com.immomo.momo.maintab.MaintabActivity",
            "STARTING->READY",
            "outcome=VerificationSample",
            "outcome=ResumeRequested",
            "任务协调[OWNED]：task=AI_REPLY_PRIVATE_MESSAGES；reason=统一页面路由双快照验证完成；runGeneration=5",
            "消息列表检查点恢复[CONTINUE]",
            "RECOVERY_EXECUTION_READY",
            "手势结束：id=momo-session-scroll-1795336231650；类型=SWIPE；状态=COMPLETED"
        )
        assertTrue("No stale lease rejection is expected in this verified reconnect", !log.contains("任务协调[REJECTED]"))
    }

    @Test
    fun realDeviceProcessRestartTabsStayReadOnlyUntilFreshChatActivityAndListActivity() {
        val log = fixture("device-process-restart-activity-navigation-163324.txt")
        assertMilestonesInOrder(
            log,
            "当前 Activity=未知",
            "maintab_layout_profile",
            "消息列表统一检查点[ROUTE_WAIT]",
            "maintab_layout_chat",
            "APP_NOT_READY",
            "maintab_layout_nearby",
            "消息列表统一检查点[ROUTE_WAIT]",
            "TYPE_WINDOW_STATE_CHANGED；事件类型值=32；来源应用=com.immomo.momo；原始控件类名=com.immomo.momo.message.activity.ChatActivity",
            "TYPE_WINDOW_STATE_CHANGED；事件类型值=32；来源应用=com.immomo.momo；原始控件类名=com.immomo.momo.maintab.MaintabActivity",
            "UNKNOWN->READY",
            "outcome=ResumeRequested",
            "任务协调[OWNED]：task=AI_REPLY_PRIVATE_MESSAGES",
            "消息列表检查点恢复[REANCHOR]",
            "RECOVERY_EXECUTION_READY",
            "手势结束：id=momo-session-scroll-1795336397007；类型=SWIPE；状态=COMPLETED"
        )
        val beforeActivityReturn = log.substringBefore(
            "TYPE_WINDOW_STATE_CHANGED；事件类型值=32；来源应用=com.immomo.momo；原始控件类名=com.immomo.momo.maintab.MaintabActivity"
        )
        assertTrue("Tabs and content changes cannot authorize recovery", !beforeActivityReturn.contains("RECOVERY_EXECUTION_READY"))
    }

    @Test
    fun adbInducedCrashesArePreservedAsExperimentalStimulusNotBusinessFailures() {
        val log = fixture("device-adb-crashes-031122.txt")
        assertTrue(log.contains("CrashedByAdbException"))
        assertTrue(log.contains("shell-induced crash"))
    }
}

class ActivityUsageEvidenceResolverTest {
    private val now = 1_800_000L
    private val target = "com.immomo.momo"
    private val activity = "com.immomo.momo.maintab.MaintabActivity"

    private fun record(
        packageName: String = target,
        activityClass: String = activity,
        transition: ActivityUsageTransition = ActivityUsageTransition.RESUMED,
        time: Long = now - 1_000L
    ) = ActivityUsageTransitionRecord(packageName, activityClass, transition, time)

    @Test
    fun foregroundResumedEventProvidesActivityEvidence() {
        assertEquals(activity, ActivityUsageEvidenceResolver.resolve(listOf(record()), target, now)?.activityClass)
    }

    @Test
    fun pausedTargetActivityInvalidatesFormerResume() {
        assertNull(ActivityUsageEvidenceResolver.resolve(listOf(
            record(time = now - 3_000L),
            record(transition = ActivityUsageTransition.PAUSED, time = now - 500L)
        ), target, now))
    }

    @Test
    fun laterOtherAppResumeInvalidatesHistoricalTargetEvent() {
        assertNull(ActivityUsageEvidenceResolver.resolve(listOf(
            record(time = now - 3_000L),
            record(packageName = "com.android.settings", activityClass = "SettingsActivity", time = now - 500L)
        ), target, now))
    }

    @Test
    fun freshTargetResumeAfterOtherAppRestoresEvidence() {
        val records = listOf(
            record(time = now - 5_000L),
            record(packageName = "com.android.settings", activityClass = "SettingsActivity", time = now - 3_000L),
            record(time = now - 500L)
        )
        assertEquals(activity, ActivityUsageEvidenceResolver.resolve(records, target, now)?.activityClass)
    }

    @Test
    fun widgetClassNamesAreNotAcceptedAsActivityIdentity() {
        assertNull(ActivityUsageEvidenceResolver.resolve(listOf(
            record(activityClass = "androidx.recyclerview.widget.RecyclerView")
        ), target, now))
    }

    @Test
    fun missingAndExpiredEventsNeverInventAnActivity() {
        assertNull(ActivityUsageEvidenceResolver.resolve(emptyList(), target, now))
        assertNull(ActivityUsageEvidenceResolver.resolve(listOf(
            record(time = now - AndroidUsageActivityEvidenceReader.LOOKBACK_MS - 1)
        ), target, now))
    }
}

class AndroidAccessibilityServiceRecoveryCoordinatorTest {
    @Test
    fun idleConnectionConnectsRuntimeAndRefreshesWithoutAttemptingRecovery() {
        val host = FakeHost().apply { runRequested = false }
        val scheduler = FakeScheduler()

        coordinator(host, scheduler).onServiceConnected()

        assertEquals(listOf("clear-activity", "connect", "show-overlay", "refresh"), host.events)
        assertEquals(0, scheduler.pendingCount)
        assertFalse(host.keepAliveStarted)
    }

    @Test
    fun runAuthorizationRestoresPageObservationInsteadOfStoppingTheService() {
        val host = FakeHost().apply { runRequested = true }
        val scheduler = FakeScheduler()

        coordinator(host, scheduler).onServiceConnected()

        assertEquals(
            listOf("clear-activity", "connect", "log:服务重连：重新观察当前页面", "show-overlay", "refresh"),
            host.events
        )
        assertTrue(host.runRequested)
        assertEquals(1, scheduler.pendingCount)
    }

    @Test
    fun pageRestoreConnectsAndSchedulesKeepAliveOnlyAfterOverlayIsShown() {
        val host = FakeHost().apply { runRequested = true }
        val scheduler = FakeScheduler()

        coordinator(host, scheduler).onServiceConnected()

        assertEquals(
            listOf("clear-activity", "connect", "log:服务重连：重新观察当前页面", "show-overlay", "refresh"),
            host.events
        )
        assertEquals(listOf(AndroidAccessibilityServiceRecoveryCoordinator.KEEP_ALIVE_START_DELAY_MS), scheduler.delays)
        assertEquals(1, scheduler.pendingCount)
        scheduler.runNext()
        assertEquals(listOf("clear-activity", "connect", "log:服务重连：重新观察当前页面", "show-overlay", "refresh", "start-keep-alive"), host.events)
        assertTrue(host.keepAliveStarted)
    }

    @Test
    fun restoreClearsActivityEvidenceBeforeRuntimeConnectAndOverlayRecovery() {
        val host = FakeHost().apply { runRequested = true }
        val scheduler = FakeScheduler()

        coordinator(host, scheduler).onServiceConnected()

        assertEquals(
            listOf(
                "clear-activity",
                "connect",
                "log:服务重连：重新观察当前页面",
                "show-overlay",
                "refresh"
            ),
            host.events
        )
        assertEquals(1, scheduler.pendingCount)
    }

    @Test
    fun floatingLauncherRecoversWhenServiceReconnectsWithoutAnActiveRun() {
        val host = FakeHost().apply {
            runRequested = false
            floatingLogEnabled = true
            overlayEnabled = true
        }
        val scheduler = FakeScheduler()

        coordinator(host, scheduler).onServiceConnected()

        assertEquals(listOf("clear-activity", "connect", "show-overlay", "refresh"), host.events)
        assertEquals(0, scheduler.pendingCount)
        assertFalse(host.keepAliveStarted)
    }

    @Test
    fun disabledFloatingLauncherIsNotRestoredWhenServiceReconnects() {
        val host = FakeHost().apply {
            runRequested = false
            floatingLogEnabled = false
            overlayEnabled = false
        }

        coordinator(host, FakeScheduler()).onServiceConnected()

        assertEquals(listOf("clear-activity", "connect", "refresh"), host.events)
        assertFalse(host.events.contains("show-overlay"))
    }

    @Test
    fun revokedOverlayPermissionDoesNotStopRestoredRunOrBlockKeepAlive() {
        val host = FakeHost().apply {
            runRequested = true
            overlayPermission = false
        }
        val scheduler = FakeScheduler()

        coordinator(host, scheduler).onServiceConnected()

        assertEquals(listOf("clear-activity", "connect", "log:服务重连：重新观察当前页面", "refresh"), host.events)
        assertTrue(host.runRequested)
        assertEquals(1, scheduler.pendingCount)
        scheduler.runNext()
        assertTrue(host.keepAliveStarted)
        assertFalse(host.events.contains("show-overlay"))
    }

    @Test
    fun disablingFloatingLogHidesOverlayButDoesNotDisableKeepAlive() {
        val host = FakeHost().apply {
            runRequested = true
            floatingLogEnabled = false
        }
        val scheduler = FakeScheduler()

        coordinator(host, scheduler).onServiceConnected()

        assertEquals(listOf("clear-activity", "connect", "log:服务重连：重新观察当前页面", "refresh"), host.events)
        assertEquals(1, scheduler.pendingCount)
        scheduler.runNext()
        assertTrue(host.keepAliveStarted)
        assertFalse(host.events.contains("show-overlay"))
    }

    @Test
    fun disablingKeepAliveStillAllowsConfiguredOverlayButDoesNotScheduleService() {
        val host = FakeHost().apply {
            runRequested = true
            keepAliveEnabled = false
        }
        val scheduler = FakeScheduler()

        coordinator(host, scheduler).onServiceConnected()

        assertEquals(listOf("clear-activity", "connect", "log:服务重连：重新观察当前页面", "show-overlay", "refresh"), host.events)
        assertEquals(0, scheduler.pendingCount)
    }

    @Test
    fun delayedKeepAliveDoesNotDependOnFloatingLogSetting() {
        val host = FakeHost().apply { runRequested = true }
        val scheduler = FakeScheduler()
        coordinator(host, scheduler).onServiceConnected()

        host.floatingLogEnabled = false
        scheduler.runNext()

        assertTrue(host.keepAliveStarted)
        assertTrue(host.events.contains("start-keep-alive"))
    }

    @Test
    fun delayedKeepAliveIsNotSkippedWhenOverlayPermissionIsRevokedAfterScheduling() {
        val host = FakeHost().apply { runRequested = true }
        val scheduler = FakeScheduler()
        coordinator(host, scheduler).onServiceConnected()

        host.overlayPermission = false
        scheduler.runNext()

        assertTrue(host.keepAliveStarted)
        assertTrue(host.events.contains("start-keep-alive"))
    }

    @Test
    fun delayedKeepAliveIsSkippedWhenKeepAliveSettingIsDisabledAfterScheduling() {
        val host = FakeHost().apply { runRequested = true }
        val scheduler = FakeScheduler()
        coordinator(host, scheduler).onServiceConnected()

        host.keepAliveEnabled = false
        scheduler.runNext()

        assertFalse(host.keepAliveStarted)
        assertFalse(host.events.contains("start-keep-alive"))
    }

    @Test
    fun delayedKeepAliveStartsOnlyWhenAllRuntimeAndPermissionConditionsStillHold() {
        val host = FakeHost().apply { runRequested = true }
        val scheduler = FakeScheduler()
        coordinator(host, scheduler).onServiceConnected()

        host.runRequested = false
        scheduler.runNext()

        assertFalse(host.keepAliveStarted)
        assertFalse(host.events.contains("start-keep-alive"))
    }

    @Test
    fun serviceDestructionCancelsPendingKeepAliveRecovery() {
        val host = FakeHost().apply { runRequested = true }
        val scheduler = FakeScheduler()
        val coordinator = coordinator(host, scheduler)
        coordinator.onServiceConnected()

        coordinator.onServiceDestroyed()
        scheduler.runAll()

        assertEquals(0, scheduler.pendingCount)
        assertFalse(host.keepAliveStarted)
    }

    @Test
    fun repeatedConnectionReplacesThePreviousDelayedStartInsteadOfDuplicatingIt() {
        val host = FakeHost().apply { runRequested = true }
        val scheduler = FakeScheduler()
        val coordinator = coordinator(host, scheduler)
        coordinator.onServiceConnected()
        coordinator.onServiceConnected()

        assertEquals(1, scheduler.pendingCount)
        scheduler.runAll()
        assertEquals(1, host.events.count { it == "start-keep-alive" })
    }

    @Test
    fun pendingBootRecoveryIsAcknowledgedOnlyAfterRuntimeReconciliation() {
        val host = FakeHost().apply {
            runRequested = true
            bootRecoveryPending = true
        }
        val scheduler = FakeScheduler()

        coordinator(host, scheduler).onServiceConnected()

        assertTrue(host.events.indexOf("connect") < host.events.indexOf("clear-boot-recovery"))
        assertTrue(host.events.any { it.contains("开机恢复[RECONCILED]") })
        assertFalse(host.bootRecoveryPending)
    }

    @Test
    fun bootSignalForAlreadyConnectedServiceDoesNotRestartRuntime() {
        val host = FakeHost().apply {
            runRequested = true
            bootRecoveryPending = true
        }
        val recovery = coordinator(host, FakeScheduler())

        recovery.onBootRecoverySignal()

        assertFalse(host.events.contains("connect"))
        assertTrue(host.events.any { it.contains("开机恢复[RECONCILED]") })
        assertFalse(host.bootRecoveryPending)
    }

    @Test
    fun pendingBootRecoveryIsDiscardedWhenUserAlreadyStoppedTheRun() {
        val host = FakeHost().apply {
            runRequested = false
            bootRecoveryPending = true
        }

        coordinator(host, FakeScheduler()).onServiceConnected()

        assertTrue(host.events.any { it.contains("开机恢复[SKIPPED]") })
        assertFalse(host.bootRecoveryPending)
    }

    private fun coordinator(host: FakeHost, scheduler: FakeScheduler) =
        AndroidAccessibilityServiceRecoveryCoordinator(host, scheduler)

    private class FakeHost : AndroidAccessibilityServiceRecoveryCoordinator.Host {
        val events = mutableListOf<String>()
        var runRequested = false
        var overlayPermission = true
        var overlayEnabled = true
        var floatingLogEnabled = true
        var keepAliveEnabled = true
        var keepAliveStarted = false
        var bootRecoveryPending = false

        override fun isRunRequested() = runRequested
        override fun isBootRecoveryPending() = bootRecoveryPending
        override fun clearBootRecoveryPending() {
            events += "clear-boot-recovery"
            bootRecoveryPending = false
        }
        override fun appendLog(message: String) { events += "log:$message" }
        override fun clearActivityContext() { events += "clear-activity" }
        override fun connectRuntime() { events += "connect" }
        override fun canDrawOverlays() = overlayPermission
        override fun isOverlayEnabled() = overlayEnabled
        override fun isFloatingLogEnabled() = floatingLogEnabled
        override fun showOverlay() { events += "show-overlay" }
        override fun isKeepAliveEnabled() = keepAliveEnabled
        override fun startKeepAlive() {
            events += "start-keep-alive"
            keepAliveStarted = true
        }
        override fun refresh() { events += "refresh" }
    }

    private class FakeScheduler : TaskScheduler {
        private data class Entry(val delay: Long, val task: () -> Unit, var cancelled: Boolean = false)
        private val entries = mutableListOf<Entry>()
        val delays: List<Long> get() = entries.map { it.delay }
        val pendingCount: Int get() = entries.count { !it.cancelled }

        override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
            val entry = Entry(delayMillis, task)
            entries += entry
            return ScheduledTask { entry.cancelled = true }
        }

        fun runNext() {
            val entry = entries.firstOrNull { !it.cancelled } ?: return
            entry.cancelled = true
            entry.task()
        }

        fun runAll() {
            while (pendingCount > 0) runNext()
        }
    }
}

class AndroidForegroundActivityRecoveryCoordinatorTest {
    private val proof = ActivityReadOnlyEvidence(
        "com.immomo.momo.maintab.MaintabActivity", 116, 0L, 1_795_289_513_266L
    )

    @Test
    fun twoIndependentSameWindowSamplesAreRequiredBeforeRestoringActivity() {
        val scheduler = FakeScheduler()
        var current = ""
        var accepted = 0
        val recovery = AndroidForegroundActivityRecoveryCoordinator(
            scheduler, { true }, { current },
            { ActivityIdentityProbeResult.Proven(proof) },
            { accepted++; current = it.activityClass; true }
        )
        recovery.ensureStarted()
        scheduler.runNext()
        assertEquals(0, accepted)
        assertEquals(listOf(0L, 350L), scheduler.delays)
        scheduler.runNext()
        assertEquals(1, accepted)
        assertEquals(proof.activityClass, current)
        assertEquals(0, scheduler.pendingCount)
    }

    @Test
    fun rejectedActivityProbeClearsRecoveryLatchSoLifecycleCanRearmIt() {
        var reject = true
        val acceptedScheduler = FakeScheduler()
        val scheduler = object : TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
                if (reject) throw java.util.concurrent.RejectedExecutionException("looper stopped")
                return acceptedScheduler.schedule(delayMillis, task)
            }
        }
        val recovery = AndroidForegroundActivityRecoveryCoordinator(
            scheduler, { true }, { "" }, { ActivityIdentityProbeResult.Proven(proof) }, { true }
        )

        try {
            recovery.ensureStarted()
            throw AssertionError("rejected probe must propagate")
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            assertEquals(0, acceptedScheduler.pendingCount)
        }

        reject = false
        recovery.ensureStarted()
        assertEquals(1, acceptedScheduler.pendingCount)
    }

    @Test
    fun windowIdentityChangeResetsFirstSample() {
        val scheduler = FakeScheduler()
        var next = proof
        var accepted = 0
        val recovery = AndroidForegroundActivityRecoveryCoordinator(
            scheduler, { true }, { "" },
            { ActivityIdentityProbeResult.Proven(next) },
            { accepted++; true }
        )
        recovery.ensureStarted()
        scheduler.runNext()
        next = proof.copy(windowId = 117, windowGeneration = 1L)
        scheduler.runNext()
        assertEquals(0, accepted)
        scheduler.runNext()
        assertEquals(1, accepted)
    }

    @Test
    fun platformWindowReturnUsesExistingTwoSamplesWithoutUsageAccessAndRetainsExactGeneration() {
        val scheduler = FakeScheduler()
        val tracker = AndroidWindowContextTracker()
        val list = "com.immomo.momo.message.sayhi.activity.reflect.NewSayHiSessionListActivity"
        val chat = "com.immomo.momo.message.activity.ChatActivity"
        tracker.observeWindowStateEvent(list, 3083, 23L)
        tracker.observeWindowStateEvent(chat, 3097, 24L)
        var generation = 24L
        var reads = 0
        val logs = mutableListOf<String>()
        val recovery = AndroidForegroundActivityRecoveryCoordinator(
            scheduler, { true }, { tracker.activityForWindow(3083, generation) },
            {
                reads++
                val prior = requireNotNull(tracker.platformRecoveryCandidate(3083, generation))
                ActivityIdentityProbeResult.Proven(
                    ActivityReadOnlyEvidence(prior.activityClass, 3083, generation, null, prior.eventGeneration)
                )
            },
            tracker::restorePlatformActivity,
            logs::add
        )
        recovery.ensureStarted()
        scheduler.runNext()
        assertEquals("", tracker.activityForWindow(3083, 24L))
        generation = 25L
        scheduler.runNext()
        assertEquals("", tracker.activityForWindow(3083, 25L))
        scheduler.runNext()
        assertEquals(list, tracker.activityForWindow(3083, 25L))
        assertEquals(3, reads)
        assertEquals(0, scheduler.pendingCount)
        assertTrue(logs.any { it.contains("activityEvidenceSource=ACCESSIBILITY_WINDOW_STATE_REVALIDATED") })
        assertEquals("", tracker.activityForWindow(3083, 26L))
    }

    @Test
    fun noUsageAccessNeverRestoresActivityAndUsesReadOnlyBackoff() {
        val scheduler = FakeScheduler()
        val logs = mutableListOf<String>()
        val recovery = AndroidForegroundActivityRecoveryCoordinator(
            scheduler, { true }, { "" },
            { ActivityIdentityProbeResult.Pending("USAGE_ACCESS_NOT_GRANTED") },
            { throw AssertionError("Must not accept missing evidence") },
            logs::add
        )
        recovery.ensureStarted()
        scheduler.runNext()
        assertEquals(5_000L, scheduler.delays.last())
        assertTrue(logs.any { it.contains("USAGE_ACCESS_NOT_GRANTED") })
        assertTrue(logs.any { it.contains("activityEvidenceSource=USAGE_ACTIVITY_RESUMED") })
        assertTrue(logs.any { it.contains("rejectReason=USAGE_ACCESS_NOT_GRANTED") })
        recovery.stop()
        assertEquals(0, scheduler.pendingCount)
    }

    @Test
    fun disconnectAndRunStopInvalidateOldCallbacks() {
        val scheduler = FakeScheduler()
        var runRequested = true
        var accepted = 0
        val recovery = AndroidForegroundActivityRecoveryCoordinator(
            scheduler, { runRequested }, { "" },
            { ActivityIdentityProbeResult.Proven(proof) },
            { accepted++; true }
        )
        recovery.ensureStarted()
        scheduler.runNext()
        runRequested = false
        scheduler.runNext()
        assertEquals(0, accepted)
        recovery.restart()
        assertEquals(0, scheduler.pendingCount)
    }

    @Test
    fun transitionRequiresNewWindowSample() {
        val scheduler = FakeScheduler()
        var accepted = 0
        val recovery = AndroidForegroundActivityRecoveryCoordinator(
            scheduler, { true }, { "" },
            { ActivityIdentityProbeResult.Proven(proof) },
            { accepted++; true }
        )
        recovery.ensureStarted()
        scheduler.runNext()
        recovery.onWindowTransition()
        scheduler.runNext()
        assertEquals(0, accepted)
        scheduler.runNext()
        assertEquals(1, accepted)
    }

    private class FakeScheduler : TaskScheduler {
        private data class Entry(val delay: Long, val task: () -> Unit, var cancelled: Boolean = false)
        private val tasks = mutableListOf<Entry>()
        val delays get() = tasks.map { it.delay }
        val pendingCount get() = tasks.count { !it.cancelled }
        override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
            val item = Entry(delayMillis, task)
            tasks += item
            return ScheduledTask { item.cancelled = true }
        }
        fun runNext() {
            val item = tasks.firstOrNull { !it.cancelled } ?: return
            item.cancelled = true
            item.task()
        }
    }
}

class AndroidServiceReceiverRegistryTest {
    @Test
    fun duplicateConnectionRegistrationRegistersEachReceiverOnlyOnce() {
        val registered = mutableListOf<BroadcastReceiver>()
        val unregistered = mutableListOf<BroadcastReceiver>()
        val registry = AndroidServiceReceiverRegistry(
            registerReceiver = { receiver, _ -> registered += receiver },
            unregisterReceiver = { receiver -> unregistered += receiver }
        )
        val receiver = FakeReceiver()

        registry.register(receiver, IntentFilter("first"))
        registry.register(receiver, IntentFilter("second"))

        assertEquals(1, registered.size)
        assertTrue(registry.isRegistered(receiver))
        assertTrue(unregistered.isEmpty())
    }

    @Test
    fun destructionUnregistersEveryReceiverOnceInRegistrationOrder() {
        val registered = mutableListOf<BroadcastReceiver>()
        val unregistered = mutableListOf<BroadcastReceiver>()
        val registry = AndroidServiceReceiverRegistry(
            registerReceiver = { receiver, _ -> registered += receiver },
            unregisterReceiver = { receiver -> unregistered += receiver }
        )
        val first = FakeReceiver()
        val second = FakeReceiver()
        registry.register(first, IntentFilter("first"))
        registry.register(second, IntentFilter("second"))

        registry.unregisterAll()
        registry.unregisterAll()

        assertEquals(listOf(first, second), registered)
        assertEquals(listOf(first, second), unregistered)
        assertFalse(registry.isRegistered(first))
        assertFalse(registry.isRegistered(second))
    }

    @Test
    fun unregisterFailureDoesNotPreventOtherReceiversFromBeingReleased() {
        val attempted = mutableListOf<BroadcastReceiver>()
        val firstReceiver = FakeReceiver()
        val secondReceiver = FakeReceiver()
        val registry = AndroidServiceReceiverRegistry(
            registerReceiver = { _, _ -> Unit },
            unregisterReceiver = { receiver ->
                attempted += receiver
                if (receiver === firstReceiver) error("already unregistered")
            }
        )
        registry.register(firstReceiver, IntentFilter("first"))
        registry.register(secondReceiver, IntentFilter("second"))

        registry.unregisterAll()

        assertEquals(listOf(firstReceiver, secondReceiver), attempted)
        assertFalse(registry.isRegistered(firstReceiver))
        assertFalse(registry.isRegistered(secondReceiver))
    }

    @Test
    fun failedRegistrationIsNotRememberedAndCanBeRetried() {
        var attempts = 0
        val registry = AndroidServiceReceiverRegistry(
            registerReceiver = { _, _ ->
                attempts++
                if (attempts == 1) error("registration rejected")
            },
            unregisterReceiver = { }
        )
        val receiver = FakeReceiver()

        runCatching { registry.register(receiver, IntentFilter("retry")) }
        assertFalse(registry.isRegistered(receiver))
        registry.register(receiver, IntentFilter("retry"))

        assertEquals(2, attempts)
        assertTrue(registry.isRegistered(receiver))
    }

    private class FakeReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = Unit
    }
}

class ObservationOverlayVisibilityStateTest {
    @Test
    fun firstObservationHoldHidesOverlayAndFinalReleaseRestoresEligibility() {
        val state = ObservationOverlayVisibilityState()

        assertTrue(state.shouldBeVisible(floatingLogEnabled = true, touchPassthrough = false))
        assertTrue(state.acquire())
        assertTrue(state.isObservationHidden())
        assertFalse(state.shouldBeVisible(floatingLogEnabled = true, touchPassthrough = false))

        assertTrue(state.release())
        assertEquals(0, state.activeHolds)
        assertTrue(state.shouldBeVisible(floatingLogEnabled = true, touchPassthrough = false))
    }

    @Test
    fun nestedObservationHoldsDoNotRestoreOverlayEarly() {
        val state = ObservationOverlayVisibilityState()

        assertTrue(state.acquire())
        assertFalse(state.acquire())
        assertEquals(2, state.activeHolds)

        assertFalse(state.release())
        assertTrue(state.isObservationHidden())
        assertFalse(state.shouldBeVisible(floatingLogEnabled = true, touchPassthrough = false))

        assertTrue(state.release())
        assertFalse(state.isObservationHidden())
        assertTrue(state.shouldBeVisible(floatingLogEnabled = true, touchPassthrough = false))
    }

    @Test
    fun observationReleaseDoesNotOverrideActiveGestureTouchPassthrough() {
        val state = ObservationOverlayVisibilityState()
        state.acquire()

        assertTrue(state.release())
        assertFalse(state.shouldBeVisible(floatingLogEnabled = true, touchPassthrough = true))
        assertTrue(state.shouldBeVisible(floatingLogEnabled = true, touchPassthrough = false))
    }

    @Test
    fun disabledFloatingLogNeverBecomesVisibleAfterObservation() {
        val state = ObservationOverlayVisibilityState()
        state.acquire()
        state.release()

        assertFalse(state.shouldBeVisible(floatingLogEnabled = false, touchPassthrough = false))
    }

    @Test
    fun duplicateReleaseCannotUnderflowHoldCount() {
        val state = ObservationOverlayVisibilityState()

        assertFalse(state.release())
        assertEquals(0, state.activeHolds)
        state.acquire()
        assertTrue(state.release())
        assertFalse(state.release())
        assertEquals(0, state.activeHolds)
    }
    @Test
    fun leaseReleaseIsIdempotentAndCannotUnderflowObservationState() {
        val state = ObservationOverlayVisibilityState()
        state.acquire()
        var releaseCalls = 0
        val lease = ObservationVisibilityLease {
            releaseCalls += 1
            state.release()
        }

        lease.close()
        lease.close()

        assertEquals(1, releaseCalls)
        assertEquals(0, state.activeHolds)
        assertTrue(lease.isClosed)
        assertTrue(state.shouldBeVisible(floatingLogEnabled = true, touchPassthrough = false))
    }

}

class ObservationVisibilityLeaseRegistryTest {
    @Test
    fun releaseAllClosesEveryOutstandingLeaseExactlyOnce() {
        val registry = ObservationVisibilityLeaseRegistry()
        var firstReleaseCount = 0
        var secondReleaseCount = 0
        val first = ObservationVisibilityLease { firstReleaseCount++ }
        val second = ObservationVisibilityLease { secondReleaseCount++ }

        registry.register(first)
        registry.register(second)

        assertEquals(2, registry.activeLeaseCount())
        assertEquals(2, registry.releaseAll())
        assertTrue(first.isClosed)
        assertTrue(second.isClosed)
        assertEquals(1, firstReleaseCount)
        assertEquals(1, secondReleaseCount)
        assertEquals(0, registry.activeLeaseCount())
    }

    @Test
    fun lateCallbackCloseAfterReleaseAllIsSafe() {
        val registry = ObservationVisibilityLeaseRegistry()
        var releases = 0
        val lease = ObservationVisibilityLease { releases++ }
        registry.register(lease)

        registry.releaseAll()
        lease.close()

        assertTrue(lease.isClosed)
        assertEquals(1, releases)
        assertEquals(0, registry.activeLeaseCount())
    }

    @Test
    fun releaseAllContinuesWhenOneReleaseActionThrows() {
        val registry = ObservationVisibilityLeaseRegistry()
        var healthyReleaseCount = 0
        val broken = ObservationVisibilityLease { error("simulated release failure") }
        val healthy = ObservationVisibilityLease { healthyReleaseCount++ }
        registry.register(broken)
        registry.register(healthy)

        assertEquals(2, registry.releaseAll())
        assertTrue(broken.isClosed)
        assertTrue(healthy.isClosed)
        assertEquals(1, healthyReleaseCount)
        assertEquals(0, registry.activeLeaseCount())
    }

    @Test
    fun repeatedReleaseAllIsIdempotent() {
        val registry = ObservationVisibilityLeaseRegistry()
        var releases = 0
        registry.register(ObservationVisibilityLease { releases++ })

        assertEquals(1, registry.releaseAll())
        assertEquals(0, registry.releaseAll())
        assertEquals(1, releases)
        assertEquals(0, registry.activeLeaseCount())
    }

    @Test
    fun releasingEmptyRegistryIsNoOp() {
        val registry = ObservationVisibilityLeaseRegistry()

        assertEquals(0, registry.releaseAll())
        assertEquals(0, registry.activeLeaseCount())
    }
}

class ObservationVisibilityLeaseVisibilityTest {
    @Test
    fun leaseIsPubliclyUsableAndCloseIsIdempotent() {
        var releases = 0
        val lease = ObservationVisibilityLease { releases++ }

        assertFalse(lease.isClosed)
        lease.close()
        lease.close()

        assertTrue(lease.isClosed)
        assertEquals(1, releases)
    }
}
