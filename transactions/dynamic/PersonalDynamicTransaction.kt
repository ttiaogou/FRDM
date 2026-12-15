package com.freedom.transactions.dynamic

import com.freedom.accessibility.api.NodeSnapshot.FieldRead
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.accessibility.api.AccessibilityClient
import com.freedom.accessibility.api.PageSnapshot
import com.freedom.gesture.api.GestureStatus
import com.freedom.gesture.api.GestureApi
import com.freedom.reading.ListReadingAction
import com.freedom.reading.ListReadingPlan
import com.freedom.reading.ReadingPolicy
import com.freedom.accessibility.api.AccessibilityAuthorization
import com.freedom.transactions.profile.ProfileVisitTransaction
import com.freedom.transactions.action.ActionStep
import com.freedom.transactions.action.TransactionAction
import com.freedom.transactions.navigation.Navigation
import com.freedom.transactions.profile.ProfileSurface
import com.freedom.transactions.profile.personalDynamicTab
import com.freedom.transactions.profile.profileAboutTab
import com.freedom.transactions.profile.profileShell
import com.freedom.transactions.profile.profileTabSelection
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.ln
import kotlin.math.roundToLong
import kotlin.random.Random

private const val LIST_SWIPE_MS = 1800L
private const val LIST_CLICK_MS = 1000L

/** Profile tab owns this list. The hidden sibling profile list and nested media lists are not it. */
internal class PersonalFeed(
    val regions: List<ScreenBounds>,
    val scroll: ScreenBounds?,
    val end: Boolean,
    val loading: Boolean
) {
    companion object {
        private fun source(page: PageSnapshot): ProfileSurface? =
            profileShell(page, requireText = false)?.takeIf { profileTabSelection(it) == true }

        fun matches(page: PageSnapshot): Boolean = source(page) != null

        fun read(page: PageSnapshot): PersonalFeed? = source(page)?.let(::readConfirmed)

        /** The caller has established this exact sample's selected dynamic tab. */
        fun readConfirmed(surface: ProfileSurface): PersonalFeed? {
            val tree = surface.tree
            val page = tree.page
            val pager = surface.pager ?: return null
            val list = tree.visible.singleOrNull { entry ->
                entry.below(pager) && entry.kind == "RecyclerView" && entry.node.enabled &&
                    entry.parents.dropWhile { it !== pager.node }.none {
                        it.className?.substringAfterLast('.') == "RecyclerView"
                    } && pager.node.bounds.intersect(entry.node.bounds) != null
            } ?: return null
            // Filtered page identity does not prove raw card or obstacle coverage.
            // The card parser consumes the original list subtree, including
            // branches excluded from PageTree's structural search.
            if (page.partialReason != null &&
                list.node.subtreeStructureComplete != true
            ) return null
            val viewport = list.node.bounds.intersect(pager.node.bounds)?.intersect(tree.window) ?: return null
            val outside = dynamicObstacles(page.nodes, list.node, viewport) ?: return null
            val visible = outside.fold(listOf(viewport)) { regions, cut -> regions.flatMap { it.subtract(cut) } }
            val regions = list.node.children.filter { it.visibleToUser && it.enabled }.flatMap { row ->
                dynamicContentRegions(row).flatMap { region ->
                    visible.mapNotNull { it.intersect(region)?.intersect(row.bounds) }
                }
            }.filter { it.right - it.left > 2 && it.bottom - it.top > 2 }.distinct()
            val descendants = tree.visible.filter { it.below(list) && visible.any { b -> b.intersect(it.node.bounds) != null } }
            // The existing end markers consume visible TextView labels.
            // Unknown markers cannot be treated as a proven non-terminal list.
            if (page.partialReason != null && descendants.any {
                    it.kind == "TextView" && !it.node.editable && !it.node.password &&
                        (it.node.textRead != FieldRead.COMPLETE ||
                            it.node.contentDescriptionRead != FieldRead.COMPLETE)
                }
            ) return null
            val end = descendants.any {
                it.kind == "TextView" && ((it.id == "loading_more_text" && it.label() == "已加载全部") ||
                    it.label() == "双向关注后可查看更多动态")
            }
            return PersonalFeed(regions, visible.maxByOrNull { (it.right - it.left).toLong() * (it.bottom - it.top) },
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

/** Personal dynamic count is a business-specific time basis, not a public algorithm input. */
internal fun personalListReadingTime(count: Int): Long {
    require(count > 10)
    return (10_000.0 + 8_000.0 * ln(count / 10.0)).roundToLong()
}

/** A profile-owned visit; never a registered main business. */
internal class PersonalDynamicTransaction(
    private val accessibility: AccessibilityClient,
    private val gestureTool: GestureApi,
    private val count: Int,
    private val windowId: Int,
    private val origin: (ProfileSurface) -> Boolean,
    private val createDetail: ((PageSnapshot) -> Boolean, (PageSnapshot) -> List<ScreenBounds>?) -> DynamicDetailTransaction,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val random: Random = Random.Default,
    navigationPause: (Long) -> Unit = { Thread.sleep(it) },
    private val observe: ((ProfileVisitTransaction.Fact) -> Unit)? = null,
    observeAction: ((TransactionAction.Fact) -> Unit)? = null
) {
    private val id = "personal-dynamic-" + UUID.randomUUID()
    private val connection = accessibility.status()
    private val busy = AtomicBoolean(false)
    private var completed: ProfileVisitTransaction.VisitResult? = null
    private val actionConsumer = TransactionAction(accessibility, gestureTool, origin = { id }, observeAction = observeAction)
    private val nav = Navigation(accessibility, actionConsumer, navigationPause)
    private val entry = ActionStep()
    private val back = ActionStep()
    private val time = ListActiveTime()
    private var plan: ListReadingPlan? = null
    private var index = 0
    private var scroll: ActionStep? = null
    private var scrollVersion = -1L
    private var child: DynamicDetailTransaction? = null
    private var childResult: DynamicDetailTransaction.Result? = null
    private var childDue = 0L
    private var ending = false
    private var failureReason: String? = null

    private fun active(live: () -> Boolean): Boolean {
        if (Thread.currentThread().isInterrupted || !live()) return false
        val status = accessibility.status()
        return status.authorization == AccessibilityAuthorization.GRANTED &&
            status.bound && status.initialized && status.configurationApplied &&
            status.connectionGeneration == connection.connectionGeneration &&
            status.configurationGeneration == connection.configurationGeneration &&
            status.interruptCount == connection.interruptCount
    }

    private fun report(reason: String, nature: String) {
        observe?.let { sink -> runCatching { sink(ProfileVisitTransaction.Fact(id, reason, nature)) } }
    }

    private fun scopedSurface(page: PageSnapshot): ProfileSurface? =
        if (page.window.windowId == windowId) profileShell(page, requireText = false) else null

    // A positive profile identity does not prove that its about tab is selected.
    // An unknown selection is neither a return nor a source.
    private fun parentSurface(page: PageSnapshot): ProfileSurface? =
        scopedSurface(page)?.takeIf { profileTabSelection(it) == false && origin(it) }

    private fun parentMatches(page: PageSnapshot): Boolean = parentSurface(page) != null

    private fun sourceMatches(page: PageSnapshot): Boolean =
        page.window.windowId == windowId && PersonalFeed.matches(page)

    private fun feed(page: PageSnapshot): PersonalFeed? =
        if (page.window.windowId == windowId) PersonalFeed.read(page) else null

    fun execute(live: () -> Boolean): ProfileVisitTransaction.VisitResult? {
        if (!busy.compareAndSet(false, true)) return null
        try {
            completed?.let { return it }
            if (!active(live)) return cancel()
            advance(live)
            return if (!active(live)) cancel() else completed
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return cancel()
        } finally {
            busy.set(false)
        }
    }

    private fun cancel(): ProfileVisitTransaction.VisitResult {
        child?.execute { false }
        actionConsumer.retire(entry)
        actionConsumer.retire(back)
        scroll?.let(actionConsumer::retire)
        return ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.CANCELLED, false, "STOPPED")
            .also { completed = it }
    }

    private fun advance(live: () -> Boolean) {
        val detail = child
        if (detail != null) {
            if (childResult == null && clock() >= childDue) {
                val step = detail.execute { active(live) }
                childResult = step.result
                childDue = clock() + (step.nextDelayMillis ?: 0L)
            }
            val returned = childResult ?: return
            if (!active(live)) return
            if (!returned.returnedToParent) {
                completed = ProfileVisitTransaction.VisitResult(
                    if (returned.status == DynamicDetailTransaction.Result.Status.CANCELLED)
                        ProfileVisitTransaction.Status.CANCELLED else ProfileVisitTransaction.Status.UNKNOWN,
                    false, returned.reason)
                return
            }
            // Consume the returned visit only after the live parent list is confirmed below.
        }
        if (!active(live)) return
        if (ending) { finish(live); return }
        var confirmedEntry: PageSnapshot? = null
        if (plan == null) {
            if (!actionConsumer.isDrained()) return
            if (!entry.submitted) {
                var accepted: ProfileSurface? = null
                fun acceptParent(sample: PageSnapshot): Boolean {
                    accepted = parentSurface(sample)
                    return accepted != null
                }
                var page = nav.readExistingOrFresh({ active(live) }, accept = ::acceptParent) ?: return
                var confirmedParent: PageSnapshot? = null
                var tab = accepted?.let(::personalDynamicTab)
                if (tab == null || tab.bounds == null || tab.selected) {
                    // Recheck the actual parent using the existing navigation confirmation.
                    page = nav.confirmed({ active(live) }, page, ::acceptParent) ?: return
                    confirmedParent = page
                    tab = accepted?.let(::personalDynamicTab)
                }
                if (tab == null || tab.bounds == null || tab.selected) {
                    failureReason = "PERSONAL_DYNAMIC_ENTRY_UNAVAILABLE"
                    ending = true
                    finish(live, confirmedParent)
                    return
                }
                val status = actionConsumer.tap({ active(live) }, page, tab.bounds, entry) { fresh ->
                    parentSurface(fresh)?.let(::personalDynamicTab)
                        ?.takeUnless { it.selected }?.bounds
                }
                if (status == GestureStatus.NOT_DISPATCHED) return
            }
            if (!actionConsumer.isDrained()) return
            val arrived = nav.settledTransition({ active(live) }, ::parentMatches, ::sourceMatches) ?: return
            actionConsumer.retire(entry)
            if (parentMatches(arrived)) {
                val status = entry.status ?: GestureStatus.UNKNOWN
                failureReason = "PERSONAL_DYNAMIC_ENTRY_${status.name}_NO_PROGRESS"
                report("PERSONAL_DYNAMIC_ENTRY_NO_PROGRESS",
                    if (status == GestureStatus.COMPLETED) "FAULT" else "ANOMALY")
                ending = true
                finish(live, arrived)
                return
            }
            plan = ReadingPolicy.listPlan(personalListReadingTime(count), LIST_SWIPE_MS, LIST_CLICK_MS, random)
            confirmedEntry = arrived
        }
        // A confirmed child return can supply the same current parent evidence.
        // Post-scroll and other independent observations retain their original contract.
        val page = confirmedEntry?.takeIf { active(live) && it.isCurrent(accessibility.status()) }
            ?: nav.readCurrentOnce(if (scroll != null) scrollVersion else -1L) { active(live) }
        val surface = page?.let(::scopedSurface)
        val selectedTab = surface?.let(::profileTabSelection)
        if (page == null || surface == null || selectedTab != true) {
            time.pause(clock())
            if (page != null && surface != null && selectedTab == false && origin(surface)) {
                // A verified return to the original profile is an interrupted visit,
                // not an unknown page or a successful reading round.
                val returned = nav.confirmed({ active(live) }, page, ::parentMatches) ?: return
                if (returned.isCurrent(accessibility.status()) && actionConsumer.isDrained() && active(live))
                    completed = ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.FAILED, true,
                        "PERSONAL_DYNAMIC_UNEXPECTED_PARENT")
            }
            return
        }
        if (detail != null) {
            // A real returned visit occupies one scheduled slot, not a successful-read count.
            index++
            child = null
            childResult = null
        }
        // The confirmed personal-list page owns this active time, not its local
        // scroll/card geometry. Temporary absence of that geometry cannot stop
        // the clock or veto the independently due return.
        time.resume(clock())
        scroll?.let {
            // A fresh current page is required after the already reserved physical action.
            if (!actionConsumer.isDrained() || it.status == null && it.submitted) return
            if (it.status != GestureStatus.NOT_DISPATCHED) index++
            actionConsumer.retire(it)
            scroll = null
        }
        val current = checkNotNull(plan)
        val elapsed = time.elapsed(clock())
        val list = PersonalFeed.readConfirmed(surface)
        if (elapsed >= current.totalMs || list?.end == true) {
            time.pause(clock())
            ending = true
            finish(live)
            return
        }
        if (list == null || list.loading) return
        // Superseded slots expire; never catch up missed actions beyond their time.
        while (index + 1 < current.actions.size &&
            elapsed >= current.actions[index + 1].timing.startOffsetMs) index++
        val action = current.actions.getOrNull(index) ?: return
        if (elapsed < action.timing.startOffsetMs) return
        // The plan provides preference, not permission. Use the current safe regions
        // and the actual action's existing allowance within the original active-list budget.
        val remaining = current.totalMs - elapsed
        val scrollRegion = list.scroll?.takeIf { remaining >= LIST_SWIPE_MS }
        val canClick = list.regions.isNotEmpty() && remaining >= LIST_CLICK_MS
        if (canClick && (action.action == ListReadingAction.CLICK || scrollRegion == null)) {
            // Any current safe content region is eligible for this random reading slot.
            // Missing geometry is temporary unavailability, never a changed fixed target.
            val detail = createDetail(::sourceMatches, { feed(it)?.regions.orEmpty() })
            time.pause(clock())
            child = detail
            val step = detail.execute { active(live) }
            childResult = step.result
            childDue = clock() + (step.nextDelayMillis ?: 0L)
            return
        }
        val region = scrollRegion ?: return
        val step = ActionStep()
        val status = actionConsumer.swipeUp({ active(live) }, page, region, step, "personal-dynamic-list-scroll") { fresh ->
            feed(fresh)?.takeUnless { it.loading || it.end }?.scroll
        }
        if (status != GestureStatus.NOT_DISPATCHED) {
            scroll = step
            scrollVersion = page.version
        }
    }

    private fun finish(live: () -> Boolean, confirmedParent: PageSnapshot? = null) {
        // A parent already independently confirmed in this invocation needs no second pair.
        // If it is no longer current, the existing ending path re-observes on the next step.
        val page = if (confirmedParent != null) {
            confirmedParent.takeIf { active(live) && it.isCurrent(accessibility.status()) }
        } else nav.returnToComponent(
            { active(live) }, back, ::sourceMatches, ::parentMatches,
            { _, tree -> profileShell(tree, requireText = false)?.let(::profileAboutTab) },
            { fresh -> profileShell(fresh, requireText = false)?.let(::profileAboutTab) }
        )
        if (page == null) return
        val reason = failureReason
        val status = if (reason == null) ProfileVisitTransaction.Status.COMPLETED else ProfileVisitTransaction.Status.FAILED
        if (page.isCurrent(accessibility.status()) && actionConsumer.isDrained() && active(live))
            completed = ProfileVisitTransaction.VisitResult(status, true, reason)
    }
}
