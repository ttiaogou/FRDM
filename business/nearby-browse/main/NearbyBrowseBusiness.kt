package com.freedom.business.nearbybrowse

import com.freedom.runtimelog.RuntimeLog


import com.freedom.gesture.api.*
import com.freedom.transactions.page.selectedMainTab
import com.freedom.transactions.page.unexpectedRecovery
import com.freedom.transactions.page.nativeActive
import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.GestureExecutionContext
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.VerticalSwipeDirection
import com.freedom.gesture.api.GestureStatus
import com.freedom.transactions.profile.ProfileVisitTransaction
import java.util.UUID
import kotlin.random.Random

/** Owns the original list, profile visit and local budget. */
class NearbyBrowseBusiness(
    private val service: AccessibilityService,
    private val gesture: GestureApi,
    private val createProfile: () -> ProfileVisitTransaction,
    private val random: Random = Random.Default,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    private var roundActive = false

    private fun report(reason: String, nature: String = "NORMAL") {
        if (nature == "FAULT") RuntimeLog.fault("附近", "业务结果", reason)
        else RuntimeLog.normal("附近", "业务结果", reason)
    }

    private var deadline = 0L


    private fun stopRound(reason: String = "ROUND_ABORTED", nature: String = "NORMAL") {
        if (roundActive) report(reason, nature)
        roundActive = false
    }

    @Suppress("DEPRECATION")
    fun execute() {
        var recoveryAttempts = 0
        while (!Thread.currentThread().isInterrupted) {
            var owned: AccessibilityNodeInfo? = null
            try {
                val root = service.rootInActiveWindow ?: run {
                    if (recoveryAttempts > 0) stopRound("SOURCE_NOT_CONFIRMED", "FAULT")
                    return
                }
                owned = root
                if (root.packageName?.toString()?.let { it != "com.immomo.momo" } == true) {
                    if (roundActive) stopRound("ROUND_DEFERRED")
                    return
                }
                val category = NearbyPage.selectedCategory(root)
                if (category != "附近") {
                    if (!roundActive) return
                    if (category != null || selectedMainTab(root) != null) {
                        stopRound("ROUND_DEFERRED")
                        return
                    }
                    // 附近任务阻断时最多恢复两次，每次重新确认原主页。
                    if (recoveryAttempts < 2 && nativeActive(root) && !Thread.currentThread().isInterrupted) {
                        recoveryAttempts++
                        if (gesture.unexpectedRecovery(service, root, description = "nearby-unexpected-recovery") != GestureStatus.COMPLETED)
                            recoveryAttempts = 2
                        continue
                    }
                    stopRound("SOURCE_NOT_CONFIRMED", "FAULT")
                    return
                }
                recoveryAttempts = 0
                if (!roundActive) {
                    val target = NearbyPage.refreshControl(root) ?: return
                    if (gesture.tap(service, root, target, description = "nearby-entry-refresh") != GestureStatus.COMPLETED) return
                    roundActive = true
                    report("ROUND_STARTED")
                    deadline = clock() + random.nextLong(600L, 801L) * 1_000L
                    continue
                }
                if (!drive(root)) return
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                stopRound()
                return
            } catch (_: RuntimeException) {
                report("NEARBY_EXECUTION_EXCEPTION", "FAULT")
                stopRound("ROUND_DEFERRED")
                return
            } finally {
                owned?.recycle()
            }
        }
        if (Thread.currentThread().isInterrupted) stopRound()
    }

    private fun drive(page: AccessibilityNodeInfo): Boolean {
        if (clock() >= deadline) {
            val target = NearbyPage.dynamicControl(page) ?: return false
            finish(page, target)
            return false
        }
        val scope = NearbyPage.listScope(page) ?: return false
        scope.use {
            val region = scope.scrollRegion()
            val preferProfile = random.nextInt(100) >= 70
            val target = if (preferProfile || region == null)
                scope.read()?.randomOrNull(random)
            else null
            if (target != null) {
                RuntimeLog.normal("附近", "资料目标", "资料入口已选中")
                val child = createProfile()
                val entryStatus = gesture.tap(service, page, target)
                if (entryStatus != GestureStatus.COMPLETED)
                    RuntimeLog.normal("附近", "资料入口动作结果", entryStatus.name)
                if (Thread.currentThread().isInterrupted) {
                    stopRound()
                    return false
                }
                val visit = child.browsePersonalDynamics(10)
                if (Thread.currentThread().isInterrupted) {
                    stopRound()
                    return false
                }
                val before = service.rootInActiveWindow ?: run {
                    report("SOURCE_NOT_CONFIRMED", "FAULT")
                    stopRound("ROUND_DEFERRED")
                    return false
                }
                val action = try {
                    if (before.packageName?.toString() != "com.immomo.momo") {
                        stopRound()
                        return false
                    }
                    if (NearbyPage.selectedCategory(before) == "附近") {
                        RuntimeLog.normal("附近", "资料查阅结束",
                            "status=${visit.status}; reason=${visit.reason}; childReturnResult=true")
                        return true
                    }
                    if (visit.status == ProfileVisitTransaction.Status.CANCELLED) {
                        stopRound()
                        return false
                    }
                    child.returnFromProfile(before)
                } finally { before.recycle() }
                if (Thread.currentThread().isInterrupted || action == ProfileVisitTransaction.Status.CANCELLED) {
                    stopRound()
                    return false
                }
                val current = service.rootInActiveWindow
                val returned = try {
                    if (current != null && current.packageName?.toString() != "com.immomo.momo") {
                        stopRound()
                        return false
                    }
                    current != null && NearbyPage.selectedCategory(current) == "附近"
                } finally { current?.recycle() }
                if (Thread.currentThread().isInterrupted) {
                    stopRound()
                    return false
                }
                RuntimeLog.normal("附近", "资料查阅结束",
                    "status=${visit.status}; reason=${visit.reason}; childReturnResult=$returned")
                // 交回附近主循环，复用原主页感知与阻断出口。
                return true
            }

            if (region == null) return false
            val coordinates = gesture.coordinates() ?: return false
            RuntimeLog.normal("附近", "列表滑动目标", "滑动区域已识别")
            val id = UUID.randomUUID().toString()
            val request = GestureIntentRequest(
                id, GestureIntent.VerticalSwipe(ScreenRect(region.left, region.top, region.right, region.bottom),
                    VerticalSwipeDirection.UP, 520L),
                GestureExecutionContext(coordinates), "nearby-list-scroll"
            )
            val submitted = gesture.submitDirect(service, page, request)
            return submitted == GestureStatus.COMPLETED
        }
    }

    private fun finish(page: AccessibilityNodeInfo, target: Rect) {
        RuntimeLog.normal("附近", "切换动态目标", "动态入口已识别")
        val status = gesture.tap(service, page, target, description = "nearby-close-dynamic")
        if (status != GestureStatus.COMPLETED) {
            stopRound("NEARBY_RETURN_" + status.name)
            return
        }
        stopRound("ROUND_EXIT_ACTION_COMPLETED")
    }
}
