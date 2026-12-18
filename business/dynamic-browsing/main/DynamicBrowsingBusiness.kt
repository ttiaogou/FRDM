package com.freedom.business.dynamicbrowsing

import com.freedom.runtimelog.RuntimeLog


import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.gesture.GestureExecutionContext
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.VerticalSwipeDirection
import com.freedom.gesture.api.*
import com.freedom.gesture.api.ActionStep
import com.freedom.transactions.page.selectedMainTab
import com.freedom.transactions.page.nativeActive
import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.transactions.dynamic.DynamicDetailTransaction
import com.freedom.transactions.dynamic.createDynamicDetailTransaction
import com.freedom.reading.ListReadingAction
import com.freedom.reading.ListReadingPlan
import com.freedom.reading.ReadingPolicy
import java.util.UUID
import kotlin.random.Random

private const val LIST_SWIPE_MS = 1800L
private const val LIST_CLICK_MS = 1000L

internal sealed interface ListStep {
    data class Selected(val card: DynamicCard, val shape: FeedShape) : ListStep
    data object Scrolling : ListStep
    data object ActionUnconfirmed : ListStep
    data object Finishing : ListStep
    data object Waiting : ListStep
    data class PlannedWait(val millis: Long) : ListStep
}

/** Each business owns the direct detail invocation and its own reading budget. */
class DynamicBrowsingBusiness(
    private val service: AccessibilityService,
    private val gesture: GestureApi,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val random: Random = Random.Default,
    private val currentChange: () -> Long,
    private val awaitChange: (Long, Long?) -> Boolean,
    private val createDetail: ((AccessibilityNodeInfo) -> Boolean, (AccessibilityNodeInfo) -> List<Rect>?) -> DynamicDetailTransaction =
        { source, locate -> createDynamicDetailTransaction(service, gesture, null, source, locate, currentChange = currentChange, awaitChange = awaitChange) }
) {


    private fun report(reason: String, nature: String = "NORMAL") {
        if (nature == "FAULT") RuntimeLog.fault("动态", "业务结果", reason, service)
        else RuntimeLog.normal("动态", "业务结果", reason)
    }

    private var plan: ListReadingPlan? = null
    private var started = 0L
    private var index = 0

    fun admissionRejection(page: AccessibilityNodeInfo): String? =
        if (DynamicFeed.matches(page)) null else "DYNAMIC_HOME_UNCONFIRMED"

    private fun finishTask(reason: String = "ROUND_ABORTED", nature: String = "NORMAL") {
        if (plan != null) report(reason, nature)

        plan = null
    }

    internal fun advance(page: AccessibilityNodeInfo): ListStep {
        val home = DynamicFeed.homeScope(page) ?: return ListStep.Waiting
        home.use {
            if (plan == null) {
                plan = ReadingPolicy.listPlan(random.nextLong(120_000L, 300_001L), LIST_SWIPE_MS, LIST_CLICK_MS, random)
                started = clock()
                index = 0

                report("ROUND_STARTED")
            }
            val current = checkNotNull(plan)
            val elapsed = (clock() - started).coerceAtLeast(0L)
            // The root budget includes detail visits. No new reading action starts at expiry.
            if (elapsed >= current.totalMs) {
                return ListStep.Finishing
            }
            while (index + 1 < current.actions.size &&
                elapsed >= current.actions[index + 1].timing.startOffsetMs) index++
            val action = current.actions.getOrNull(index) ?: return ListStep.PlannedWait(current.totalMs - elapsed)
            if (elapsed < action.timing.startOffsetMs) return ListStep.PlannedWait(action.timing.startOffsetMs - elapsed)
            // The scheduled preference applies when both actions are available. A missing
            // safe target region excludes only its own action; an alternative must fit the
            // original round budget using its own serial gesture allowance.
            val remaining = current.totalMs - elapsed
            // Scheduled swipes need no card content. Parse cards only for an eligible click.
            var region = if (action.action != ListReadingAction.CLICK && remaining >= LIST_SWIPE_MS)
                home.scrollRegion() else null
            if (region == null && remaining >= LIST_CLICK_MS) {
                val feed = home.read() ?: return ListStep.Waiting
                if (feed.loading) return ListStep.Waiting
                if (feed.cards.isNotEmpty()) {
                    val card = feed.cards.random(random)
                    RuntimeLog.normal("动态首页", "详情目标", "卡片已选中")
                    return ListStep.Selected(card, feed.shape)
                }
                region = feed.scrollRegion?.takeIf { remaining >= LIST_SWIPE_MS }
            } else if (region == null && remaining >= LIST_SWIPE_MS && action.action == ListReadingAction.CLICK) {
                region = home.scrollRegion()
            }
            val target = region ?: return ListStep.Waiting
            val coordinates = gesture.coordinates() ?: return ListStep.Waiting
            RuntimeLog.normal("动态首页", "列表滑动目标", "滑动区域已识别")
            val actionId = UUID.randomUUID().toString()
            val checkpoint = ActionStep()
            val request = GestureIntentRequest(
                actionId,
                GestureIntent.VerticalSwipe(ScreenRect(target.left, target.top, target.right, target.bottom),
                    VerticalSwipeDirection.UP, 520L),
                GestureExecutionContext(coordinates), "dynamic-list-scroll"
            )
            val result = try {
                gesture.submitDirect(service, page, request, checkpoint) { fresh ->
                    DynamicFeed.scrollRegion(fresh)
                }
            } catch (interrupted: InterruptedException) {
                gesture.retire(checkpoint)
                throw interrupted
            }
            if (result == GestureStatus.NOT_DISPATCHED) return ListStep.Waiting
            if (result != GestureStatus.COMPLETED) {
                report("DYNAMIC_SCROLL_RESULT_UNCONFIRMED", "FAULT")
                return ListStep.ActionUnconfirmed
            }
            index++
            return ListStep.Scrolling
        }
    }

    /** One exit action; only actual destination evidence completes the round. */
    @Suppress("DEPRECATION")
    private fun finish() {
        val page = service.rootInActiveWindow ?: run {
            finishTask("ROUND_DEFERRED")
            return
        }
        val step = ActionStep()
        var boundary = currentChange()
        try {
            if (!nativeActive(page)) {
                finishTask("ROUND_DEFERRED")
                return
            }
            if (DynamicFeed.nearbySelected(page)) {
                finishTask("ROUND_COMPLETE")
                return
            }
            val target = DynamicFeed.nearbyControl(page)
            if (!DynamicFeed.matches(page) || target == null) {
                finishTask("ROUND_DEFERRED")
                return
            }
            RuntimeLog.normal("动态首页", "切换附近目标", "附近入口已识别")
            val status = gesture.tap(service, page, target, step) { fresh ->
                if (DynamicFeed.matches(fresh)) DynamicFeed.nearbyControl(fresh) else null
            }
            if (status != GestureStatus.COMPLETED) {
                finishTask("DYNAMIC_EXIT_ACTION_UNCONFIRMED", "FAULT")
                return
            }
        } catch (interrupted: InterruptedException) {
            gesture.retire(step)
            throw interrupted
        } finally {
            page.recycle()
        }
        while (!Thread.currentThread().isInterrupted) {
            val observed = currentChange()
            val arrived = service.rootInActiveWindow
            try {
                if (arrived != null && nativeActive(arrived) && DynamicFeed.nearbySelected(arrived)) {
                    finishTask("ROUND_COMPLETE")
                    return
                }
            } finally { arrived?.recycle() }
            if (observed != boundary) {
                boundary = observed
                continue
            }
            if (!awaitChange(boundary, null)) break
            boundary = currentChange()
        }
        finishTask("ROUND_DEFERRED")
    }

    /** Positive departure, not absence of an entry or a child-page fingerprint. */
    internal fun departureConfirmed(page: AccessibilityNodeInfo): Boolean {
        if (!nativeActive(page)) return false
        if (DynamicFeed.nearbySelected(page)) return true
        return selectedMainTab(page)?.let { it != "maintab_layout_nearby" } == true ||
            DynamicFeed.otherCategorySelected(page)
    }


    @Suppress("DEPRECATION")
    fun execute() {
        while (true) {
            var owned: AccessibilityNodeInfo? = null
            try {
                val entry = service.rootInActiveWindow ?: return
                owned = entry
                if (entry.packageName?.toString() != "com.immomo.momo" || plan != null && departureConfirmed(entry)) {
                    if (plan != null) finishTask("ROUND_DEFERRED")
                    return
                }
                return when (val next = advance(entry)) {
                    ListStep.Scrolling -> continue
                    ListStep.ActionUnconfirmed -> finishTask("ROUND_DEFERRED")
                    ListStep.Finishing -> finish()
                    ListStep.Waiting -> {
                        if (plan != null && clock() - started >= checkNotNull(plan).totalMs) finish()
                        else Unit
                    }
                    is ListStep.PlannedWait -> {
                        owned?.recycle()
                        owned = null
                        Thread.sleep(next.millis)
                        continue
                    }
                    is ListStep.Selected -> {
                        val child = createDetail(DynamicFeed::matches) { page ->
                            DynamicFeed.read(page)?.regionsFor(next.card, next.shape).orEmpty()
                        }
                        val result = child.execute() ?: run {
                            RuntimeLog.fault("动态首页", "首页任务中断", "详情事务未交付结果", service)
                            finishTask("ROUND_DEFERRED")
                            return
                        }
                        if (!result.returnedToParent) {
                            if (result.status != DynamicDetailTransaction.Result.Status.CANCELLED) RuntimeLog.fault("动态首页", "首页任务中断", "详情事务未交还首页; reason=${result.reason}", service)
                            finishTask("ROUND_DEFERRED")
                            return
                        }
                        index++
                        continue
                    }
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                finishTask()
                return
            } finally {
                owned?.recycle()
            }
        }
    }
}
