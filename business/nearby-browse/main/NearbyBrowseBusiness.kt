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
    private val createProfile: ((AccessibilityNodeInfo) -> Boolean, Int?, (AccessibilityNodeInfo) -> Rect?) -> ProfileVisitTransaction,
    private val random: Random = Random.Default,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    @Volatile private var roundActive = false

    private fun current(page: AccessibilityNodeInfo) =
        nativeActive(page)

    private var deadline = 0L
    @Volatile private var endingAction: ActionStep? = null
    private var closing: ActionStep? = null
    private var closeAttempted = false
    private var swipe: ActionStep? = null
    private var preferProfile = false

    fun admissionRejection(page: AccessibilityNodeInfo): String? =
        if (NearbyPage.matches(page)) null else "NEARBY_HOME_UNCONFIRMED"

    private fun stopRound() {
        roundActive = false
        listOfNotNull(endingAction, closing, swipe).forEach(gesture::retire)
        endingAction = null
        closing = null
        swipe = null
        preferProfile = false
        closeAttempted = false
    }

    /** Positive departure, not absence of an entry or a child-page fingerprint. */
    internal fun departureConfirmed(page: AccessibilityNodeInfo): Boolean {
        if (!nativeActive(page)) return false
        if (NearbyPage.dynamicSelected(page)) return endingAction == null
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
                    roundActive && departureConfirmed(root)) {
                    if (roundActive) stopRound()
                    return
                }
                if (!nativeActive(root)) return
                if (!roundActive) {
                    if (admissionRejection(root) != null) return
                    roundActive = true
                    RuntimeLog.normal("附近", "业务准入", "附近列表已识别")
                    deadline = clock() + random.nextLong(600L, 801L) * 1_000L
                }
                val previousSwipe = swipe
                val previousClose = closing
                val previousEnding = endingAction
                val profileReturned = drive(root)
                if (!roundActive) return
                if (
                    swipe?.let { it !== previousSwipe && it.status != null && it.status != GestureStatus.NOT_DISPATCHED } == true ||
                    closing?.let { it !== previousClose && it.status != null } == true ||
                    endingAction?.let { it !== previousEnding && it.status != null &&
                        it.status != GestureStatus.NOT_DISPATCHED } == true) continue
                if (profileReturned) continue
                return
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                stopRound()
                return
            } finally {
                owned?.recycle()
            }
        }
    }

    private fun drive(first: AccessibilityNodeInfo?): Boolean {
        if (endingAction != null) {
            finish(first)
            return false
        }
        val supplied = first?.takeIf { current(it) }
        val page = supplied ?: return false
        val scope = NearbyPage.listScope(page) ?: run {
            if (departureConfirmed(page)) {
                stopRound()
            }
            return false
        }
        scope.use {
            swipe?.let { action ->
                if (action.status == null) return false
                swipe = null
                // The attempt is settled, not necessarily dispatched or successful.
                // Re-evaluate current targets; no historical swipe result grants or denies a visit.
                preferProfile = true
            }

            val ad = scope.advertisement()
            closing?.let { action ->
                if (action.status == null) return false
                closing = null
                if (ad == null) RuntimeLog.normal("附近", "广告关闭结果", "当前列表未见原广告组件")
                else if (action.status == GestureStatus.COMPLETED) RuntimeLog.normal("附近", "广告关闭观察", "物理动作完成，当前仍见广告组件")
                // The current complete page no longer contains the known component.
                // Its observed absence is not a successful physical receipt.
            }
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
                closeAttempted = true
                RuntimeLog.normal("附近", "广告关闭目标", "关闭控件已选中")
                val checkpoint = ActionStep()
                closing = checkpoint
                val request = GestureIntentRequest(actionId, GestureIntent.Tap(rect, rect, 90L),
                    GestureExecutionContext(coordinates), "nearby-ad-close")
                gesture.submitDirect(service, page, request, checkpoint) { fresh -> NearbyPage.advertisement(fresh)?.takeIf { it == ad }?.close }
                return false
            }

            val region = scope.scrollRegion(ad)
            val target = if (preferProfile || region == null)
                scope.read(ad)?.targets()?.randomOrNull(random)
            else null
            if (target != null) {
                RuntimeLog.normal("附近", "资料目标", "资料入口已选中")
                val child = createProfile(NearbyPage::matches, 10) { fresh ->
                    target.bounds.takeIf { NearbyPage.target(fresh, it) == target }
                }
                val result = child.execute()
                preferProfile = false
                if (!result.returnedToParent) {
                    RuntimeLog.fault("附近", "资料查阅中断", "childReturnResult=false; 附近轮次停止", service)
                    stopRound()
                    return false
                }
                return true
            }

            if (region == null) return false
            val coordinates = gesture.coordinates() ?: return false
            RuntimeLog.normal("附近", "列表滑动目标", "滑动区域已识别")
            val id = UUID.randomUUID().toString()
            val checkpoint = ActionStep()
            swipe = checkpoint
            val request = GestureIntentRequest(
                id, GestureIntent.VerticalSwipe(ScreenRect(region.left, region.top, region.right, region.bottom),
                    VerticalSwipeDirection.UP, 520L),
                GestureExecutionContext(coordinates), "nearby-list-scroll"
            )
            val submitted = gesture.submitDirect(service, page, request, checkpoint) { fresh -> NearbyPage.scrollRegion(fresh) }
            if (submitted == GestureStatus.NOT_DISPATCHED) {
                preferProfile = true
                swipe = null
            }
            return false
        }
    }

    private fun finish(supplied: AccessibilityNodeInfo?) {
        val current = supplied?.takeIf { current(it) }
        val page = current ?: return
        endingAction?.let { action ->
            val status = action.status ?: return
            if (status == GestureStatus.COMPLETED && NearbyPage.dynamicSelected(page)) {
                RuntimeLog.normal("附近", "切换动态", "动态页面已识别")
                endingAction = null
                stopRound()
                return
            }
            if (status != GestureStatus.COMPLETED && status != GestureStatus.NOT_DISPATCHED) {
                // Failure or unknown is not a successful arrival; never replay it.
                stopRound()
                return
            }
            if (status == GestureStatus.COMPLETED || !NearbyPage.matches(page)) {
                // Do not infer arrival or departure from missing partial evidence.
                val selected = NearbyPage.dynamicSelected(page)
                if (selected || NearbyPage.matches(page) || departureConfirmed(page)) {
                    if (selected) RuntimeLog.normal("附近", "切换动态", "动态页面已识别; physical=$status")
                    else RuntimeLog.fault("附近", "切换动态", "目的页未识别; physical=$status", service)
                    stopRound()
                }
                return
            }
            // Only a definite non-dispatch on the still-valid nearby page permits another attempt.
            endingAction = null
        }
        val target = NearbyPage.dynamicControl(page) ?: return
        val coordinate = gesture.coordinates() ?: return
        RuntimeLog.normal("附近", "切换动态目标", "动态入口已识别")
        val rect = ScreenRect(target.left, target.top, target.right, target.bottom)
        val actionId = UUID.randomUUID().toString()
        val checkpoint = ActionStep()
        endingAction = checkpoint
        val request = GestureIntentRequest(actionId, GestureIntent.Tap(rect, rect, 90L),
            GestureExecutionContext(coordinate), "nearby-close-dynamic")
        val status = gesture.submitDirect(service, page, request, checkpoint, locateTarget = NearbyPage::dynamicControl)
        if (status == GestureStatus.NOT_DISPATCHED) endingAction = null
        return
    }

}
