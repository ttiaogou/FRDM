package com.freedom.business.nearbybrowse

import com.freedom.runtimelog.RuntimeLog


import com.freedom.gesture.api.*
import com.freedom.gesture.api.ActionStep
import com.freedom.transactions.page.selectedMainTab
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

/** Owns the original list, advertisement, profile visit and local budget. */
class NearbyBrowseBusiness(
    private val service: AccessibilityService,
    private val gesture: GestureApi,
    private val createProfile: (String, (AccessibilityNodeInfo) -> Boolean, (AccessibilityNodeInfo) -> Rect?) -> ProfileVisitTransaction,
    private val random: Random = Random.Default,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val currentChange: () -> Long,
    private val awaitChange: (Long, Long?) -> Boolean
) {
    private var roundIdentity: String? = null

    private fun current(page: AccessibilityNodeInfo) =
        nativeActive(page)

    private fun report(reason: String, nature: String = "NORMAL") {
        if (nature == "FAULT") RuntimeLog.fault("附近", "业务结果", reason, service)
        else RuntimeLog.normal("附近", "业务结果", reason)
    }

    private var deadline = 0L
    private var closeAttempted = false
    private var preferProfile = false

    fun admissionRejection(page: AccessibilityNodeInfo): String? =
        if (NearbyPage.matches(page)) null else "NEARBY_HOME_UNCONFIRMED"

    private fun stopRound(reason: String = "ROUND_ABORTED", nature: String = "NORMAL") {
        if (roundIdentity != null) report(reason, nature)
        roundIdentity = null
        preferProfile = false
        closeAttempted = false
    }

    /** Positive departure, not absence of an entry or a child-page fingerprint. */
    internal fun departureConfirmed(page: AccessibilityNodeInfo): Boolean {
        if (!nativeActive(page)) return false
        if (NearbyPage.dynamicSelected(page)) return true
        return selectedMainTab(page)?.let { it != "maintab_layout_nearby" } == true || NearbyPage.otherCategorySelected(page)
    }


    @Suppress("DEPRECATION")
    fun execute() {
        while (true) {
            var owned: AccessibilityNodeInfo? = null
            try {
                val root = service.rootInActiveWindow ?: return
                owned = root
                if (root.packageName?.toString() != "com.immomo.momo" ||
                    roundIdentity != null && departureConfirmed(root)) {
                    if (roundIdentity != null) stopRound("ROUND_DEFERRED")
                    return
                }
                if (!nativeActive(root)) return
                if (roundIdentity == null) {
                    if (admissionRejection(root) != null) return
                    roundIdentity = UUID.randomUUID().toString()
                    report("ROUND_STARTED")
                    deadline = clock() + random.nextLong(600L, 801L) * 1_000L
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
    }

    private fun drive(first: AccessibilityNodeInfo?): Boolean {
        val supplied = first?.takeIf { current(it) }
        val page = supplied ?: return false
        val scope = NearbyPage.listScope(page) ?: run {
            if (departureConfirmed(page)) {
                stopRound("ROUND_DEFERRED")
            }
            return false
        }
        scope.use {
            val ad = scope.advertisement()
            if (ad == null) closeAttempted = false

            // Only an unresolved physical action or an active child delays the original deadline.
            if (clock() >= deadline) {
                preferProfile = false
                finish(page)
                return false
            }

            val close = ad?.close
            if (close != null && !closeAttempted) {
                val coordinates = gesture.coordinates() ?: return false
                val actionId = UUID.randomUUID().toString()
                val rect = ScreenRect(close.left, close.top, close.right, close.bottom)
                RuntimeLog.normal("附近", "广告关闭目标", "关闭控件已选中")
                closeAttempted = true
                val checkpoint = ActionStep()
                val request = GestureIntentRequest(actionId, GestureIntent.Tap(rect, rect, 90L),
                    GestureExecutionContext(coordinates), "nearby-ad-close")
                val status = try {
                    gesture.submitDirect(service, page, request, checkpoint) { fresh -> NearbyPage.advertisement(fresh)?.takeIf { it == ad }?.close }
                } catch (e: InterruptedException) {
                    gesture.retire(checkpoint)
                    throw e
                }
                if (status != GestureStatus.COMPLETED) report("NEARBY_AD_CLOSE_" + status.name, "FAULT")
                return status == GestureStatus.COMPLETED
            }

            val region = scope.scrollRegion(ad)
            val target = if (preferProfile || region == null)
                scope.read(ad)?.targets()?.randomOrNull(random)
            else null
            if (target != null) {
                RuntimeLog.normal("附近", "资料目标", "资料入口已选中")
                val child = createProfile(checkNotNull(roundIdentity), NearbyPage::matches) { fresh ->
                    target.bounds.takeIf { NearbyPage.target(fresh, it) == target }
                }
                val returned = child.enterProfile() && child.browsePersonalDynamics(10).returnedToParent && child.returnFromProfile()
                preferProfile = false
                if (!returned) {
                    RuntimeLog.fault("附近", "资料查阅中断", "childReturnResult=false", service)
                    stopRound("ROUND_DEFERRED")
                    return false
                }
                return true
            }

            if (region == null) return false
            val coordinates = gesture.coordinates() ?: return false
            RuntimeLog.normal("附近", "列表滑动目标", "滑动区域已识别")
            val id = UUID.randomUUID().toString()
            val checkpoint = ActionStep()
            val request = GestureIntentRequest(
                id, GestureIntent.VerticalSwipe(ScreenRect(region.left, region.top, region.right, region.bottom),
                    VerticalSwipeDirection.UP, 520L),
                GestureExecutionContext(coordinates), "nearby-list-scroll"
            )
            val submitted = try {
                gesture.submitDirect(service, page, request, checkpoint) { fresh -> NearbyPage.scrollRegion(fresh) }
            } catch (e: InterruptedException) {
                gesture.retire(checkpoint)
                throw e
            }
            preferProfile = true
            if (submitted != GestureStatus.COMPLETED && submitted != GestureStatus.NOT_DISPATCHED)
                report("NEARBY_SCROLL_" + submitted.name, "FAULT")
            return submitted == GestureStatus.COMPLETED
        }
    }

    private fun finish(supplied: AccessibilityNodeInfo?) {
        val current = supplied?.takeIf { current(it) }
        val page = current ?: return
        val target = NearbyPage.dynamicControl(page) ?: return
        RuntimeLog.normal("附近", "切换动态目标", "动态入口已识别")
        val coordinate = gesture.coordinates() ?: return
        val rect = ScreenRect(target.left, target.top, target.right, target.bottom)
        val actionId = UUID.randomUUID().toString()
        val checkpoint = ActionStep()
        val request = GestureIntentRequest(actionId, GestureIntent.Tap(rect, rect, 90L),
            GestureExecutionContext(coordinate), "nearby-close-dynamic")
        var boundary = currentChange()
        val status = try {
            gesture.submitDirect(service, page, request, checkpoint, locateTarget = NearbyPage::dynamicControl)
        } catch (e: InterruptedException) {
            gesture.retire(checkpoint)
            throw e
        }
        if (status != GestureStatus.COMPLETED) {
            stopRound("NEARBY_RETURN_" + status.name, "FAULT")
            return
        }
        while (!Thread.currentThread().isInterrupted) {
            val observed = currentChange()
            val root = service.rootInActiveWindow
            try {
                if (root != null && nativeActive(root) && NearbyPage.dynamicSelected(root)) {
                    stopRound("ROUND_COMPLETE")
                    return
                }
            } finally { root?.recycle() }
            if (observed != boundary) {
                boundary = observed
                continue
            }
            if (!awaitChange(boundary, null)) break
            boundary = currentChange()
        }
        stopRound("ROUND_DEFERRED")
    }
}
