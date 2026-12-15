package com.freedom.transactions.profile

import android.os.Looper
import com.freedom.accessibility.api.NodeSnapshot.FieldRead
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.accessibility.api.AccessibilityClient
import com.freedom.accessibility.api.PageSnapshot
import com.freedom.gesture.api.GestureStatus
import com.freedom.gesture.api.GestureApi
import com.freedom.runtime.api.*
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

internal enum class ProfileOutcome { CAPTURED, RETRYABLE, CONFLICT, MISSING, CANCELLED }

internal class ProfileResult(
    val outcome: ProfileOutcome,
    val contactId: String? = null,
    val returnedToParent: Boolean = false,
    val dynamicResult: ChildResult? = null
) {
    /** The overall visit must not claim completed browsing when the dynamic child failed.
     * Independently captured identity remains available to the direct parent. */
    fun completion(): ChildResult {
        val dynamicFailure = dynamicResult?.takeIf { it.status != ChildResult.Status.COMPLETED }
        return ChildResult(
            if (outcome == ProfileOutcome.CAPTURED && dynamicFailure == null)
                ChildResult.Status.COMPLETED else ChildResult.Status.FAILED,
            true,
            if (dynamicFailure == null) "PROFILE_ID_" + outcome.name
            else "PROFILE_DYNAMICS_" + dynamicFailure.status.name
        )
    }
}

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

/** Public profile visit uses the same child implementation as conversation entry.
 * The parent declares a fresh source target; only the child performs navigation and browsing.
 * The result is delivered by PublicRuntime.completeChild, not by the factory. */
interface ProfileVisitTransaction : RuntimeTransaction {
    fun advance(auth: ChildAuthorization)
}

fun createProfileVisitTransaction(
    runtime: PublicRuntime,
    accessibility: AccessibilityClient,
    gestureTool: GestureApi,
    origin: (PageSnapshot) -> Boolean,
    locate: (PageSnapshot) -> ScreenBounds?,
    createDetail: ((PageSnapshot) -> Boolean, (PageSnapshot) -> List<ScreenBounds>?) -> DynamicDetailTransaction
): ProfileVisitTransaction = ProfileTransaction(runtime, accessibility, gestureTool, origin, locate, browseDynamics = true, createDetail = createDetail)

/** Direct parent chooses the exact origin and avatar; this child performs entry, identity read,
 * optional personal-feed child, and return to the same parent. No separate identity store. */
internal class ProfileTransaction(
    private val runtime: PublicRuntime,
    private val accessibility: AccessibilityClient,
    private val gestureTool: GestureApi,
    private val origin: (PageSnapshot) -> Boolean,
    private val avatar: (PageSnapshot) -> ScreenBounds?,
    private val expectedId: String? = null,
    private val browseDynamics: Boolean = false,
    private val createDetail: ((PageSnapshot) -> Boolean, (PageSnapshot) -> List<ScreenBounds>?) -> DynamicDetailTransaction =
        { source, locate -> createDynamicDetailTransaction(runtime, accessibility, gestureTool, null, null, source, locate) }
) : ProfileVisitTransaction {
    override val id = "profile-" + UUID.randomUUID()
    override val needsPageText = true


    private val actionConsumer = TransactionAction(accessibility, gestureTool)
    private val nav = Navigation(accessibility, actionConsumer)

    private fun active(auth: ChildAuthorization) =
        !Thread.currentThread().isInterrupted && runtime.isCurrent(auth)

    private val busy = AtomicBoolean(false)
    private val entry = ActionStep()
    private val scroll = ActionStep()
    private val back = ActionStep()
    private var authorization: ChildAuthorization? = null
    private var readout: ProfileResult? = null
    @Volatile private var profileWindow: Int? = null
    private var dynamic: PersonalDynamicTransaction? = null
    private var dynamicAuth: ChildAuthorization? = null
    @Volatile private var dynamicResult: ChildResult? = null
    private var dynamicDone = false

    override fun confirmsScopedPage(page: PageSnapshot): Boolean =
        origin(page) != (entry.submitted &&
            (profileWindow == null || page.window.windowId == profileWindow) &&
            profileSurface(page, requireText = false) != null)

    override fun advance(auth: ChildAuthorization) {
        execute(auth)
    }

    fun resultFor(auth: ChildAuthorization): ProfileResult? =
        readout?.takeIf { authorization === auth }?.let {
            ProfileResult(it.outcome, it.contactId, dynamicResult = dynamicResult)
        }

    fun execute(auth: ChildAuthorization): ProfileResult {
        if (Looper.myLooper() == Looper.getMainLooper() ||
            auth.owner != id ||
            (dynamicAuth == null && !active(auth)) ||
            !busy.compareAndSet(false, true)
        ) return ProfileResult(ProfileOutcome.RETRYABLE)
        try {
            if (authorization != null && authorization !== auth) return ProfileResult(ProfileOutcome.CANCELLED)
            authorization = auth
            if (readout == null) {
                if (!entry.submitted) {
                    val source = nav.readExistingOrFresh({ active(auth) }, accept = origin) ?: return ProfileResult(ProfileOutcome.RETRYABLE)
                    val target = avatar(source)
                    if (target == null) {
                        runtime.reportPageFact(auth, "PROFILE_AVATAR_UNAVAILABLE", RuntimeFactNature.NORMAL)
                        readout = ProfileResult(ProfileOutcome.MISSING)
                    } else {
                        val status = actionConsumer.tap({ active(auth) }, source, target, entry) { fresh ->
                            if (origin(fresh)) avatar(fresh) else null
                        }
                        if (status == GestureStatus.NOT_DISPATCHED) readout = ProfileResult(ProfileOutcome.MISSING)
                    }
                }
                if (readout == null) {
                    // Only the reserved avatar action plus two fresh exclusive page observations
                    // may establish arrival. An unknown receipt alone neither proves nor denies it.
                    val current = nav.settledTransition({ active(auth) }, origin) {
                        profileSurface(it, requireText = false) != null &&
                            (profileWindow == null || it.window.windowId == profileWindow)
                    } ?: return ProfileResult(ProfileOutcome.RETRYABLE)
                    actionConsumer.retire(entry)
                    if (origin(current)) {
                        if (entry.status == GestureStatus.COMPLETED)
                            runtime.reportPageFact(auth, "PROFILE_ENTRY_NO_PROGRESS", RuntimeFactNature.FAULT)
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
                                runtime.reportPageFact(auth, "PROFILE_VIEWPORT_UNAVAILABLE", RuntimeFactNature.ANOMALY)
                            } else {
                                val status = actionConsumer.swipeUp({ active(auth) }, current, viewport, scroll) { fresh ->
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
                                found = nav.readFact({ active(auth) }) {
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
            if (browseDynamics && !dynamicDone && readout?.outcome == ProfileOutcome.CAPTURED) {
                fun sameProfile(surface: ProfileSurface): Boolean {
                    if (surface.tree.page.window.windowId != profileWindow) return false
                    val confirmed = profileSurface(surface) ?: return false
                    val identity = profileId(confirmed)
                    return !identity.conflict && (identity.value == null || identity.value == readout?.contactId)
                }
                if (dynamicAuth == null) {
                    var accepted: ProfileSurface? = null
                    val page = nav.readExistingOrFresh({ active(auth) }) { sample ->
                        accepted = profileShell(sample, requireText = false)?.takeIf(::sameProfile)
                        accepted != null
                    } ?: return ProfileResult(ProfileOutcome.RETRYABLE)
                    val count = personalDynamicTab(checkNotNull(accepted))?.count
                    if (count == null || count <= 10) {
                        dynamicDone = true
                    } else {
                        val child = PersonalDynamicTransaction(
                            runtime, accessibility, gestureTool, count, profileWindow!!, ::sameProfile, createDetail
                        )
                        val granted = runtime.authorizeChild(auth, page.version, child) { _, result ->
                            dynamicResult = result
                        } ?: return ProfileResult(ProfileOutcome.RETRYABLE)
                        dynamic = child
                        dynamicAuth = granted
                    }
                }
                val childAuth = dynamicAuth
                if (childAuth != null) {
                    checkNotNull(dynamic).execute(childAuth)
                    if (dynamicResult?.returnedToParent != true || !active(auth))
                        return ProfileResult(ProfileOutcome.RETRYABLE)
                    if (nav.readExistingOrFresh({ active(auth) }) {
                            profileShell(it, requireText = false)?.let(::sameProfile) == true
                        } == null
                    ) return ProfileResult(ProfileOutcome.RETRYABLE)
                    dynamicAuth = null
                    dynamicDone = true
                }
            }
            val result = checkNotNull(resultFor(auth))
            if (result.outcome in setOf(ProfileOutcome.CONFLICT, ProfileOutcome.MISSING))
                runCatching { runtime.reportPageFact(auth, "PROFILE_ID_" + result.outcome.name,
                    if (result.outcome == ProfileOutcome.MISSING) RuntimeFactNature.NORMAL else RuntimeFactNature.ANOMALY) }
            val returned = nav.returnToComponent(
                { active(auth) }, back,
                { it.window.windowId == profileWindow && profileSurface(it, requireText = false) != null }, origin,
                { _, tree -> profileBackControl(tree) },
                { fresh -> PageTree.read(fresh, requireText = false)?.let(::profileBackControl) }
            )
                ?: return result
            val ok = runtime.completeChild(auth, returned.version, result.completion())
            return ProfileResult(result.outcome, result.contactId, ok, result.dynamicResult)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return ProfileResult(ProfileOutcome.CANCELLED)
        } catch (_: RuntimeException) {
            runCatching { runtime.reportPageFact(auth, "PROFILE_EXECUTION_EXCEPTION", RuntimeFactNature.FAULT) }
            return ProfileResult(ProfileOutcome.RETRYABLE)
        } finally {
            busy.set(false)
        }
    }
}
