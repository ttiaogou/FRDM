package com.freedom.transactions.profile

import android.os.Looper
import com.freedom.accessibility.api.NodeSnapshot.FieldRead
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.accessibility.api.AccessibilityClient
import com.freedom.accessibility.api.PageSnapshot
import com.freedom.gesture.api.GestureStatus
import com.freedom.gesture.api.GestureApi
import com.freedom.accessibility.api.AccessibilityAuthorization
import com.freedom.transactions.navigation.Navigation
import com.freedom.transactions.page.*
import com.freedom.transactions.action.ActionStep
import com.freedom.transactions.action.TransactionAction
import com.freedom.transactions.dynamic.DynamicDetailTransaction
import com.freedom.transactions.dynamic.PersonalDynamicTransaction
import com.freedom.transactions.dynamic.createDynamicDetailTransaction
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

internal class ProfileSurface(
    val tree: PageTree,
    val pager: Entry?
)

internal fun profileBackControl(tree: PageTree): ScreenBounds? {
    val visible = tree.visible
    val profileHeader = visible.any { it.id == "appbar_layout" || it.id == "personal_root_image" }
    return visible.singleOrNull { e ->
        tree.usable(e) &&
            e.kind == "ImageView" && e.id == "iv_back" &&
            (profileHeader || e.ancestor("rl_toolbar"))
    }?.node?.bounds
}

internal fun profileShell(page: PageSnapshot, requireText: Boolean = true): ProfileSurface? =
    PageTree.read(page, requireText = false)?.let { profileShell(it, requireText) }

/** Consume the already proved structure of this exact detached sample. */
internal fun profileShell(tree: PageTree, requireText: Boolean): ProfileSurface? {
    val v = tree.visible
    if (requireText && !profileTextAvailable(tree)) return null
    if (v.any { it.id in setOf("home_page_layout", "bg_click_intercept_view", "knock_web_mk_container") }) return null
    val bar = v.any { it.id == "appbar_layout" && it.kind == "LinearLayout" }
    val pager = v.singleOrNull { it.id == "pagertabcontent" && it.kind == "ViewPager" }
    val tabs = v.singleOrNull { it.id == "tabs" && it.kind == "HorizontalScrollView" }
    // The profile background and collapsed profile header are alternative evidence.
    // Neither identity collection nor return-control usability decides page identity.
    val background = v.any { it.id == "personal_root_image" && it.kind == "ImageView" }
    val back = v.any { it.id == "iv_back" && it.kind == "ImageView" }
    if (!(background && (bar || pager != null) || bar && tabs != null && back)) return null
    return ProfileSurface(tree, pager)
}

// Identity, labels and scrolling consume visible, non-protected text.
// Off-screen text does not participate in these original searches.
private fun profileTextAvailable(tree: PageTree): Boolean =
    tree.page.partialReason == null || tree.visible.none {
        tree.window.contains(it.node.bounds) && !it.node.editable && !it.node.password &&
            (it.node.textRead != FieldRead.COMPLETE || it.node.contentDescriptionRead != FieldRead.COMPLETE)
    }

/** Read-only evidence that the current sample still shows a profile surface. */
fun profilePagePresent(page: PageSnapshot): Boolean = profileShell(page, requireText = false) != null

internal fun profileSurface(page: PageSnapshot, requireText: Boolean = true): ProfileSurface? =
    profileShell(page, requireText = false)?.let { profileSurface(it, requireText) }

/** Refine the same structural sample without repeating the shell search. */
internal fun profileSurface(surface: ProfileSurface, requireText: Boolean = true): ProfileSurface? {
    val page = surface.tree.page
    if (requireText && !profileTextAvailable(surface.tree)) return null
    val selectedTitles = surface.tree.visible.filter { e ->
        e.id == "tv_tab_title" && (e.node.selected || e.parents.any {
            it.className?.substringAfterLast('.')?.endsWith("Tab") == true && it.selected
        })
    }
    if (page.partialReason != null && selectedTitles.any {
            it.node.textRead != FieldRead.COMPLETE || it.node.contentDescriptionRead != FieldRead.COMPLETE
        }) return null
    if (selectedTitles.any { it.label().startsWith("动态") }) return null
    return surface
}

internal class IdRead(
    val value: String?,
    val conflict: Boolean
)

private val labelled =
    Regex("(?:陌陌号|陌陌ID|用户ID|用户号|MOMO\\s*ID|ACCOUNT\\s*ID|USER\\s*ID)\\s*[:：#]?\\s*([A-Za-z0-9_-]{4,32})(?![A-Za-z0-9_-])", RegexOption.IGNORE_CASE)
private val idValue = Regex("^[A-Za-z0-9_-]{4,32}$")
private val numeric = Regex("^\\d{6,12}$")
private val explicitIds = setOf("user_id", "tv_user_id", "momo_id", "tv_momo_id", "profile_user_id", "tv_uid", "uid")
private val labels = setOf("陌陌号", "陌陌ID", "用户ID", "用户号", "MOMO ID", "USER ID", "ACCOUNT ID")

internal fun profileId(surface: ProfileSurface): IdRead {
    val candidates = linkedSetOf<String>()
    val visible = surface.tree.visible
    for (entry in visible) {
        val node = entry.node
        if (!surface.tree.window.contains(node.bounds) || node.password || node.editable) continue
        val values = listOfNotNull(node.text, node.contentDescription).map(String::trim).distinct()
        for (value in values) {
            labelled.findAll(value).forEach { candidates += it.groupValues[1] }
            if (entry.id in explicitIds && idValue.matches(value)) candidates += value
        }
        val parent = entry.parents.lastOrNull() ?: continue
        if (values.any { it.uppercase(java.util.Locale.ROOT).replace(Regex("\\s+"), " ").trimEnd(':', '：', '#', ' ') in labels }) {
            val index = parent.children.indexOf(node)
            parent.children
                .drop(index + 1)
                .take(2)
                .filter {
                    it.visibleToUser &&
                        !it.password &&
                        !it.editable &&
                        surface.tree.window.contains(it.bounds)
                }.forEach { sibling ->
                    listOfNotNull(sibling.text, sibling.contentDescription)
                        .map(String::trim)
                        .filter(idValue::matches)
                        .forEach { candidates += it }
                }
        }
        // Actual device layout: numeric ID in TextView name, sibling icon, exact long-clickable parent.
        if (entry.id == "name" &&
            entry.kind == "TextView" &&
            parent.className?.substringAfterLast('.') == "LinearLayout" &&
            parent.clickable &&
            parent.longClickable &&
            parent.children.any {
                it !== node &&
                    it.visibleToUser &&
                    it.viewId == "$MOMO:id/icon" &&
                    it.className == "android.widget.ImageView"
            }
        ) {
            values.filter(numeric::matches).forEach { candidates += it }
        }
    }
    return IdRead(candidates.singleOrNull(), candidates.size > 1)
}

internal fun profileViewport(surface: ProfileSurface): ScreenBounds? {
    val t = surface.tree
    val pager = surface.pager ?: return null
    val w = t.window
    val width = w.right - w.left
    val height = w.bottom - w.top
    val containers = t.visible.filter {
        it.below(pager) &&
            it.kind == "RecyclerView" &&
            it.node.enabled &&
            pager.node.bounds
                .contains(it.node.bounds)
    }
    val anchored = containers.filter { c -> t.visible.any { it.below(c) && it.label() == "个人信息" } }
    val chosen = (if (anchored.isNotEmpty()) anchored else containers).singleOrNull() ?: return null
    val b = chosen.node.bounds
    val header = t.visible.singleOrNull {
        it.id == "personal_profile_name" &&
            it.node.enabled &&
            it.node.bounds.left >= b.left &&
            it.node.bounds.right <= b.right &&
            it.node.bounds.top >= w.top + height / 3 &&
            it.node.bounds.bottom <= b.top
    }
    val fixedTop = t.visible
        .filter {
            it.label() in setOf("关注", "对话") &&
                it.node.bounds.top >= w.top + height * 3 / 4 &&
                it.node.bounds.left < b.right &&
                it.node.bounds.right > b.left
        }.minOfOrNull { it.node.bounds.top } ?: w.bottom
    val clipped = ScreenBounds(
        maxOf(w.left, b.left), maxOf(w.top, minOf(b.top, header?.node?.bounds?.top ?: b.top)),
        minOf(w.right, b.right), minOf(b.bottom, w.top + (height * .82f).toInt(), fixedTop)
    )
    val cw = clipped.right - clipped.left
    val ch = clipped.bottom - clipped.top
    return clipped.takeIf {
        it.valid() &&
            cw >= width * .60f &&
            ch >= height * .25f &&
            cw.toLong() * ch >= width.toLong() * height * .15
    }
}

internal typealias ProfileOutcome = ProfileVisitTransaction.Outcome
internal typealias ProfileResult = ProfileVisitTransaction.Result

/** Positive profile-tab evidence from the real tabs hierarchy, not the text node's coordinates. */
internal data class PersonalTab(val label: String, val bounds: ScreenBounds?, val selected: Boolean) {
    val count: Int? get() = Regex("""^动态\s*(\d*)$""").matchEntire(label)?.groupValues?.get(1)
        ?.let { if (it.isEmpty()) 0 else it.toIntOrNull() }
}

private fun profileTabTitles(surface: ProfileSurface): Pair<Entry, List<Entry>>? {
    val tree = surface.tree
    val tabs = tree.visible.singleOrNull { it.id == "tabs" && it.kind == "HorizontalScrollView" } ?: return null
    val titles = tree.visible.filter { it.below(tabs) && it.id == "tv_tab_title" && it.kind == "TextView" }
    if (tree.page.partialReason != null && titles.any {
            it.node.textRead != FieldRead.COMPLETE || it.node.contentDescriptionRead != FieldRead.COMPLETE
        }
    ) return null
    return tabs to titles
}

/** Actual selected tab: dynamic (true), about (false), or unconfirmed (null).
 * Count, enabled and click eligibility do not prove selection. */
internal fun profileTabSelection(surface: ProfileSurface): Boolean? {
    val (tabs, titles) = profileTabTitles(surface) ?: return null
    val tabCandidates = surface.tree.visible.filter { it.below(tabs) && it.kind.endsWith("Tab") }
    val selected = titles.singleOrNull { title ->
        title.node.selected || tabCandidates.any { title.below(it) && it.node.selected }
    } ?: return null
    val tab = tabCandidates.singleOrNull { selected.below(it) } ?: return null
    // A second selected tab with no readable title still conflicts.
    if (tabCandidates.any { it.node !== tab.node && it.node.selected }) return null
    return when {
        titles.singleOrNull { it.label().startsWith("动态") } === selected -> true
        titles.singleOrNull { it.label() in setOf("关于他", "关于她", "关于TA") } === selected -> false
        else -> null
    }
}

internal fun personalDynamicTab(surface: ProfileSurface): PersonalTab? {
    val tree = surface.tree
    val (tabs, titles) = profileTabTitles(surface) ?: return null
    val title = titles.singleOrNull { it.label().startsWith("动态") } ?: return null
    val tabsForTitle = tree.visible.filter { it.below(tabs) && title.below(it) && it.kind.endsWith("Tab") }
    val tab = tabsForTitle.singleOrNull() ?: return null
    val bounds = tab.node.bounds.takeIf {
        tree.usable(tab) && tabs.node.bounds.contains(it)
    }
    return PersonalTab(title.label(), bounds, tab.node.selected || title.node.selected)
}

internal fun profileAboutTab(surface: ProfileSurface): ScreenBounds? {
    val tree = surface.tree
    val (tabs, titles) = profileTabTitles(surface) ?: return null
    val title = titles.singleOrNull { it.label() in setOf("关于他", "关于她", "关于TA") } ?: return null
    return tree.visible.singleOrNull { it.below(tabs) && title.below(it) &&
        it.kind.endsWith("Tab") && tree.usable(it) &&
        tabs.node.bounds.contains(it.node.bounds) }?.node?.bounds
}

/** Direct profile visit. The parent supplies target locators and its actual stop condition. */
interface ProfileVisitTransaction {
    enum class Outcome { CAPTURED, RETRYABLE, CONFLICT, MISSING, CANCELLED }
    enum class Status { COMPLETED, FAILED, UNKNOWN, CANCELLED }
    data class VisitResult(val status: Status, val returnedToParent: Boolean, val reason: String? = null)
    data class Fact(val transactionId: String, val reason: String, val nature: String)
    data class Result(
        val outcome: Outcome,
        val contactId: String? = null,
        val returnedToParent: Boolean = false,
        val dynamicResult: VisitResult? = null,
        val finished: Boolean = returnedToParent || outcome == Outcome.CANCELLED
    ) {
        /** Identity and optional browsing outcome are independent facts. */
        fun completion(): VisitResult {
            val dynamicFailure = dynamicResult?.takeIf { it.status != Status.COMPLETED }
            return VisitResult(
                if (outcome == Outcome.CAPTURED && dynamicFailure == null) Status.COMPLETED
                else if (outcome == Outcome.CANCELLED) Status.CANCELLED else Status.FAILED,
                returnedToParent,
                if (dynamicFailure == null) "PROFILE_ID_" + outcome.name
                else "PROFILE_DYNAMICS_" + dynamicFailure.status.name
            )
        }
    }
    fun execute(live: () -> Boolean): Result
}

fun createProfileVisitTransaction(
    accessibility: AccessibilityClient,
    gestureTool: GestureApi,
    origin: (PageSnapshot) -> Boolean,
    locate: (PageSnapshot) -> ScreenBounds?,
    createDetail: ((PageSnapshot) -> Boolean, (PageSnapshot) -> List<ScreenBounds>?) -> DynamicDetailTransaction,
    observe: ((ProfileVisitTransaction.Fact) -> Unit)? = null,
    observeAction: ((TransactionAction.Fact) -> Unit)? = null
): ProfileVisitTransaction = ProfileTransaction(accessibility, gestureTool, origin, locate, browseDynamics = true, createDetail = createDetail, observe = observe, observeAction = observeAction)

/** Direct parent chooses the exact origin and avatar; this child performs entry, identity read,
 * optional personal-feed child, and return to the same parent. No separate identity store. */
internal class ProfileTransaction(
    private val accessibility: AccessibilityClient,
    private val gestureTool: GestureApi,
    private val origin: (PageSnapshot) -> Boolean,
    private val avatar: (PageSnapshot) -> ScreenBounds?,
    private val expectedId: String? = null,
    private val browseDynamics: Boolean = false,
    private val createDetail: ((PageSnapshot) -> Boolean, (PageSnapshot) -> List<ScreenBounds>?) -> DynamicDetailTransaction =
        { source, locate -> createDynamicDetailTransaction(accessibility, gestureTool, null, null, source, locate) },
    private val observe: ((ProfileVisitTransaction.Fact) -> Unit)? = null,
    private val observeAction: ((TransactionAction.Fact) -> Unit)? = null
) : ProfileVisitTransaction {
    private val id = "profile-" + UUID.randomUUID()
    private val connection = accessibility.status()
    private var completed: ProfileResult? = null


    private val actionConsumer = TransactionAction(accessibility, gestureTool, origin = { id }, observeAction = observeAction)
    private val nav = Navigation(accessibility, actionConsumer)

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

    private val busy = AtomicBoolean(false)
    private val entry = ActionStep()
    private val scroll = ActionStep()
    private val back = ActionStep()
    private var readout: ProfileResult? = null
    @Volatile private var profileWindow: Int? = null
    private var dynamic: PersonalDynamicTransaction? = null
    private var dynamicResult: ProfileVisitTransaction.VisitResult? = null
    private var dynamicDone = false

    private fun cancel(): ProfileResult {
        dynamic?.execute { false }
        actionConsumer.retire(entry)
        actionConsumer.retire(scroll)
        actionConsumer.retire(back)
        return ProfileResult(ProfileOutcome.CANCELLED).also { completed = it }
    }

    override fun execute(live: () -> Boolean): ProfileResult {
        if (Looper.myLooper() == Looper.getMainLooper() || !busy.compareAndSet(false, true))
            return ProfileResult(ProfileOutcome.RETRYABLE)
        try {
            completed?.let { return it }
            if (!active(live)) return cancel()
            if (!actionConsumer.isDrained()) return ProfileResult(ProfileOutcome.RETRYABLE)
            if (readout == null) {
                if (!entry.submitted) {
                    val source = nav.readExistingOrFresh({ active(live) }, accept = origin) ?: return ProfileResult(ProfileOutcome.RETRYABLE)
                    val target = avatar(source)
                    if (target == null) {
                        report("PROFILE_AVATAR_UNAVAILABLE", "NORMAL")
                        readout = ProfileResult(ProfileOutcome.MISSING)
                    } else {
                        val status = actionConsumer.tap({ active(live) }, source, target, entry) { fresh ->
                            if (origin(fresh)) avatar(fresh) else null
                        }
                        if (status == GestureStatus.NOT_DISPATCHED) readout = ProfileResult(ProfileOutcome.MISSING)
                    }
                }
                if (!actionConsumer.isDrained()) return ProfileResult(ProfileOutcome.RETRYABLE)
                if (readout == null) {
                    // Only the reserved avatar action plus two fresh exclusive page observations
                    // may establish arrival. An unknown receipt alone neither proves nor denies it.
                    val current = nav.settledTransition({ active(live) }, origin) {
                        profileSurface(it, requireText = false) != null &&
                            (profileWindow == null || it.window.windowId == profileWindow)
                    } ?: return ProfileResult(ProfileOutcome.RETRYABLE)
                    actionConsumer.retire(entry)
                    if (origin(current)) {
                        if (entry.status == GestureStatus.COMPLETED)
                            report("PROFILE_ENTRY_NO_PROGRESS", "FAULT")
                        readout = ProfileResult(ProfileOutcome.MISSING)
                    } else {
                        profileWindow = current.window.windowId
                        // Arrival is proved independently; the ID search still
                        // requires all of its potential visible label candidates.
                        val surface = profileSurface(current) ?: return ProfileResult(ProfileOutcome.RETRYABLE)
                        var found = profileId(surface)
                        if (found.value == null && !found.conflict && !scroll.submitted) {
                            val viewport = profileViewport(surface)
                            if (viewport == null) {
                                report("PROFILE_VIEWPORT_UNAVAILABLE", "ANOMALY")
                            } else {
                                val status = actionConsumer.swipeUp({ active(live) }, current, viewport, scroll) { fresh ->
                                    if (fresh.window.windowId != current.window.windowId || origin(fresh)) null
                                    else profileSurface(fresh)?.takeIf {
                                        val identity = profileId(it)
                                        identity.value == null && !identity.conflict
                                    }?.let(::profileViewport)
                                }
                                if (status == GestureStatus.NOT_DISPATCHED)
                                    return ProfileResult(ProfileOutcome.RETRYABLE)
                                // The already confirmed visit may consume identity as a sampled
                                // fact. Return navigation and further actions still obtain their
                                // own independently current evidence.
                                found = nav.readFact({ active(live) }) {
                                    if (it.window.windowId != profileWindow || it.version <= current.version) null
                                    else profileSurface(it)?.let(::profileId)
                                } ?: return ProfileResult(ProfileOutcome.RETRYABLE)
                            }
                        }
                        actionConsumer.retire(scroll)
                        readout = when {
                            found.conflict || found.value != null && expectedId != null && expectedId != found.value ->
                                ProfileResult(ProfileOutcome.CONFLICT)
                            found.value != null -> ProfileResult(ProfileOutcome.CAPTURED, found.value)
                            else -> ProfileResult(ProfileOutcome.MISSING)
                        }
                    }
                }
            }
            if (!actionConsumer.isDrained()) return ProfileResult(ProfileOutcome.RETRYABLE)
            if (browseDynamics && !dynamicDone && readout?.outcome == ProfileOutcome.CAPTURED) {
                fun sameProfile(surface: ProfileSurface): Boolean {
                    if (surface.tree.page.window.windowId != profileWindow) return false
                    val confirmed = profileSurface(surface) ?: return false
                    val identity = profileId(confirmed)
                    return !identity.conflict && (identity.value == null || identity.value == readout?.contactId)
                }
                if (dynamic == null) {
                    var accepted: ProfileSurface? = null
                    nav.readExistingOrFresh({ active(live) }) { sample ->
                        accepted = profileShell(sample, requireText = false)?.takeIf(::sameProfile)
                        accepted != null
                    } ?: return ProfileResult(ProfileOutcome.RETRYABLE)
                    val count = personalDynamicTab(checkNotNull(accepted))?.count
                    if (count == null || count <= 10) {
                        dynamicDone = true
                    } else {
                        val child = PersonalDynamicTransaction(
                            accessibility, gestureTool, count, profileWindow!!, ::sameProfile, createDetail, observe = observe, observeAction = observeAction
                        )
                        dynamic = child
                    }
                }
                val child = dynamic
                if (child != null) {
                    if (dynamicResult == null) dynamicResult = child.execute { active(live) }
                    val receipt = dynamicResult ?: return ProfileResult(ProfileOutcome.RETRYABLE)
                    if (!active(live)) return cancel()
                    if (!receipt.returnedToParent) {
                        val captured = checkNotNull(readout)
                        return ProfileResult(captured.outcome, captured.contactId,
                            dynamicResult = receipt, finished = true).also { completed = it }
                    }
                    if (nav.readExistingOrFresh({ active(live) }) {
                            profileShell(it, requireText = false)?.let(::sameProfile) == true
                        } == null
                    ) return ProfileResult(ProfileOutcome.RETRYABLE)
                    dynamic = null
                    dynamicDone = true
                }
            }
            val captured = checkNotNull(readout)
            val result = ProfileResult(captured.outcome, captured.contactId, dynamicResult = dynamicResult)
            if (result.outcome in setOf(ProfileOutcome.CONFLICT, ProfileOutcome.MISSING))
                runCatching { report("PROFILE_ID_" + result.outcome.name,
                    if (result.outcome == ProfileOutcome.MISSING) "NORMAL" else "ANOMALY") }
            val returned = nav.returnToComponent(
                { active(live) }, back,
                { it.window.windowId == profileWindow && profileSurface(it, requireText = false) != null }, origin,
                { _, tree -> profileBackControl(tree) },
                { fresh -> PageTree.read(fresh, requireText = false)?.let(::profileBackControl) }
            )
                ?: return result
            if (!returned.isCurrent(accessibility.status()) || !actionConsumer.isDrained() || !active(live)) return result
            return result.copy(returnedToParent = true, finished = true).also { completed = it }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return cancel()
        } catch (_: RuntimeException) {
            runCatching { report("PROFILE_EXECUTION_EXCEPTION", "FAULT") }
            return ProfileResult(ProfileOutcome.RETRYABLE)
        } finally {
            busy.set(false)
        }
    }
}
