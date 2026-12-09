package com.freedom.transactions.dynamic

import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.gesture.api.GestureStatus
import com.freedom.reading.ListReadingAction
import com.freedom.reading.ListReadingPlan
import com.freedom.reading.ReadingPolicy
import com.freedom.runtime.api.*
import com.freedom.transactions.navigation.ActionStep
import com.freedom.transactions.navigation.Navigation
import com.freedom.transactions.profile.personalDynamicTab
import com.freedom.transactions.profile.profileAboutTab
import com.freedom.transactions.profile.profileShell
import java.util.UUID

/** Profile tab owns this list. The hidden sibling profile list and nested media lists are not it. */
internal class PersonalFeed(
    val regions: List<ScreenBounds>,
    val scroll: ScreenBounds?,
    val end: Boolean,
    val loading: Boolean
) {
    companion object {
        fun read(page: PageSnapshot): PersonalFeed? {
            val surface = profileShell(page) ?: return null
            if (personalDynamicTab(surface)?.selected != true) return null
            val tree = surface.tree
            val pager = surface.pager ?: return null
            val list = tree.visible.singleOrNull { entry ->
                entry.below(pager) && entry.kind == "RecyclerView" && entry.node.enabled &&
                    entry.parents.dropWhile { it !== pager.node }.none {
                        it.className?.substringAfterLast('.') == "RecyclerView"
                    } && pager.node.bounds.intersect(entry.node.bounds) != null
            } ?: return null
            val viewport = list.node.bounds.intersect(pager.node.bounds)?.intersect(tree.window) ?: return null
            val outside = dynamicObstacles(page.nodes, list.node, viewport)
            val visible = outside.fold(listOf(viewport)) { regions, cut -> regions.flatMap { it.subtract(cut) } }
            val regions = list.node.children.filter { it.visibleToUser && it.enabled }.flatMap { row ->
                dynamicContentRegions(row).flatMap { region ->
                    visible.mapNotNull { it.intersect(region)?.intersect(row.bounds) }
                }
            }.filter { it.right - it.left > 2 && it.bottom - it.top > 2 }.distinct()
            val descendants = tree.visible.filter { it.below(list) && visible.any { b -> b.intersect(it.node.bounds) != null } }
            val end = descendants.any {
                it.kind == "TextView" && ((it.id == "loading_more_text" && it.label() == "已加载全部") ||
                    it.label() == "双向关注后可查看更多动态")
            }
            return PersonalFeed(regions, visible.maxByOrNull { (it.right - it.left).toLong() * (it.bottom - it.top) }
                ?.takeIf { list.node.scrollable && list.node.canScrollForward != false },
                end, descendants.any { it.kind == "ProgressBar" })
        }
    }
}

/** Monotonic active-list budget. The detail transaction owns its own clock. */
internal class ListActiveTime {
    private var accumulated = 0L
    private var start: Long? = null
    fun resume(now: Long) { if (start == null) start = now }
    fun pause(now: Long) { accumulated = elapsed(now); start = null }
    fun elapsed(now: Long): Long = accumulated + (start?.let { (now - it).coerceAtLeast(0L) } ?: 0L)
}

/** A profile-owned visit; never a registered main business. */
internal class PersonalDynamicTransaction(
    private val runtime: PublicRuntime,
    private val count: Int,
    private val windowId: Int,
    private val origin: (PageSnapshot) -> Boolean,
    private val createDetail: ((PageSnapshot) -> Boolean, (PageSnapshot) -> List<ScreenBounds>?) -> DynamicDetailTransaction,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L }
) : RuntimeTransaction {
    override val id = "personal-dynamic-" + UUID.randomUUID()
    override val needsPageText = true
    private val nav = Navigation(runtime)
    private val entry = ActionStep()
    private val back = ActionStep()
    private val time = ListActiveTime()
    private var plan: ListReadingPlan? = null
    private var index = 0
    private var scroll: ActionStep? = null
    private var child: DynamicDetailTransaction? = null
    private var childAuth: ChildAuthorization? = null
    @Volatile private var childResult: ChildResult? = null
    private var owner: ChildAuthorization? = null
    private var ending = false
    private var result = ChildResult.Status.COMPLETED

    override fun onActionResult(receipt: RuntimeActionReceipt) = nav.receipt(receipt)

    private fun feed(page: PageSnapshot): PersonalFeed? =
        if (page.window.windowId == windowId) PersonalFeed.read(page) else null

    fun execute(auth: ChildAuthorization) {
        if (Thread.currentThread().isInterrupted || auth.owner != id || owner?.let { it !== auth } == true) return
        owner = auth
        val detailAuth = childAuth
        if (detailAuth != null) {
            if (childResult == null) checkNotNull(child).execute(detailAuth)
            if (childResult?.returnedToParent != true || !nav.active(auth)) return
            child = null
            childAuth = null
            childResult = null
        }
        if (!nav.active(auth)) return
        if (ending) { finish(auth); return }
        if (plan == null) {
            if (!entry.submitted) {
                val page = nav.read(auth, origin) ?: return
                val target = profileShell(page)?.let(::personalDynamicTab)
                    ?.takeIf { it.count > 10 && !it.selected }?.bounds
                if (target == null || nav.tap(auth, page, target, entry) == GestureStatus.NOT_DISPATCHED) {
                    result = ChildResult.Status.FAILED
                    ending = true
                    finish(auth)
                    return
                }
            }
            val arrived = nav.settledTransition(auth, origin) { feed(it) != null } ?: return
            if (origin(arrived)) {
                result = ChildResult.Status.FAILED
                ending = true
                finish(auth)
                return
            }
            plan = ReadingPolicy.personalListPlan(count, 1800L, 1000L)
            time.resume(clock())
        }
        val page = (runtime.refreshPage() as? AccessibilityReadResult.Success)?.value
            ?.takeIf { runtime.isPageCurrent(auth, it) }
        val list = page?.let(::feed)
        if (page == null || list == null) {
            time.pause(clock())
            return
        }
        scroll?.let {
            // A fresh current page is required after the already reserved physical action.
            if (it.status == null && it.submitted) return
            scroll = null
        }
        time.resume(clock())
        val current = checkNotNull(plan)
        val elapsed = time.elapsed(clock())
        if (list.end || elapsed >= current.totalMs) {
            time.pause(clock())
            ending = true
            finish(auth)
            return
        }
        if (list.loading) return
        val action = current.actions.getOrNull(index) ?: return
        if (elapsed < action.timing.startOffsetMs) return
        if (elapsed + action.timing.durationMs > current.totalMs) {
            index = current.actions.size
            return
        }
        when (action.action) {
            ListReadingAction.SWIPE -> {
                index++
                val region = list.scroll ?: return
                val step = ActionStep()
                scroll = step
                nav.swipeUp(auth, page, region, step, "personal-dynamic-list-scroll")
            }
            ListReadingAction.CLICK -> {
                if (list.regions.isEmpty()) { index++; return }
                val detail = createDetail({ feed(it) != null }, { feed(it)?.regions?.takeIf { regions -> regions.isNotEmpty() } })
                val granted = runtime.authorizeChild(auth, page.version, detail) { _, result -> childResult = result }
                    ?: return
                time.pause(clock())
                index++
                child = detail
                childAuth = granted
                detail.execute(granted)
            }
        }
    }

    private fun finish(auth: ChildAuthorization) {
        val page = nav.returnToComponent(
            auth, back, { feed(it) != null }, origin,
            { profileShell(it)?.let(::profileAboutTab) }
        ) ?: return
        runtime.completeChild(auth, page.version, ChildResult(result, true))
    }
}
