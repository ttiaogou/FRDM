package com.freedom.transactions.profile

import com.freedom.observation.api.Observation
import com.freedom.observation.event.*

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.os.Looper
import com.freedom.gesture.api.GestureStatus
import com.freedom.gesture.api.GestureApi
import com.freedom.transactions.page.*
import com.freedom.transactions.action.ActionStep
import com.freedom.transactions.action.TransactionAction
import com.freedom.transactions.dynamic.DynamicDetailTransaction
import com.freedom.transactions.dynamic.PersonalDynamicTransaction
import com.freedom.transactions.dynamic.createDynamicDetailTransaction
import java.util.UUID

private fun Entry.visible() = node.isVisibleToUser && node.bounds.valid()

/** One invocation's actual profile controls. The caller owns the root;
 * all acquired child/ancestor references are released when this read ends. */
@Suppress("DEPRECATION")
internal class ProfileSurface(val tree: PageTree) : AutoCloseable {
    private val owned = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
    val pager: Entry? by lazy { tree.find("pagertabcontent")?.singleOrNull { it.kind == "ViewPager" && it.visible() } }

    private fun own(node: AccessibilityNodeInfo) {
        if (node !== tree.root) owned.add(node)
    }

    private fun sameWindow(node: AccessibilityNodeInfo) =
        node.packageName?.toString() == MOMO && node.windowId == tree.root.windowId

    fun children(entry: Entry): List<Entry>? {
        val out = ArrayList<Entry>()
        for (index in 0 until entry.node.childCount) {
            val node = entry.node.getChild(index) ?: return null
            own(node)
            if (!sameWindow(node)) return null
            // Preserve actual sibling positions; text access filters protected nodes separately.
            out += Entry(node, entry.parents + entry.node)
        }
        return out
    }

    fun findText(text: String, scope: AccessibilityNodeInfo = tree.root): List<Entry>? {
        val matches = scope.findAccessibilityNodeInfosByText(text)
        matches.forEach(::own)
        val out = ArrayList<Entry>()
        for (node in matches) {
            if (!node.isVisibleToUser || node.protectedText()) continue
            val parents = tree.ancestry(node) ?: return null
            if (parents.none { it.protectedText() }) out += Entry(node, parents)
        }
        return out
    }

    /** Only the actual profile pager is searched for list geometry. */
    fun lists(scope: Entry): List<Entry>? = try {
        tree.walk(scope).filter { entry ->
            entry !== scope && entry.kind == "RecyclerView" && entry.visible() &&
                entry.node.isEnabled && scope.node.bounds.contains(entry.node.bounds)
        }.toList()
    } catch (_: NodeUnavailable) { null }

    // Tab selection/labels refer to one small, explicitly located layout.
    val tabStructure: Pair<Entry, List<Entry>>? by lazy {
        val tabs = tree.find("tabs")?.singleOrNull { it.kind == "HorizontalScrollView" && it.visible() }
        if (tabs == null) null else tree.descendants(tabs)?.filter { it.visible() }?.let { tabs to it }
    }

    override fun close() {
        owned.forEach { it.recycle() }
        tree.close()
    }
}

internal fun profileBackControl(tree: PageTree): Rect? {
    val backs = tree.find("iv_back")?.filter { it.kind == "ImageView" && tree.usable(it) } ?: return null
    val profileHeader by lazy {
        tree.find("appbar_layout")?.any { it.visible() } == true ||
            tree.find("personal_root_image")?.any { it.visible() } == true
    }
    return backs.singleOrNull { it.ancestor("rl_toolbar") || profileHeader }?.node?.bounds
}

internal fun profileShell(page: AccessibilityNodeInfo): ProfileSurface? {
    val tree = PageTree.read(page) ?: return null
    var retained = false
    try {
        for (id in listOf("home_page_layout", "bg_click_intercept_view", "knock_web_mk_container")) {
            val matches = tree.find(id) ?: return null
            if (matches.any { it.visible() }) return null
        }
        val bar = tree.find("appbar_layout")?.any { it.kind == "LinearLayout" && it.visible() } ?: return null
        val background = tree.find("personal_root_image")?.any { it.kind == "ImageView" && it.visible() } ?: return null
        val surface = ProfileSurface(tree)
        val valid = background && (bar || surface.pager != null) || bar &&
            tree.find("tabs")?.singleOrNull { it.kind == "HorizontalScrollView" && it.visible() } != null &&
            tree.find("iv_back")?.any { it.kind == "ImageView" && it.visible() } == true
        if (!valid) return null
        retained = true
        return surface
    } finally { if (!retained) tree.close() }
}

/** The caller only needs positive profile structure, not all of its text. */
fun profilePagePresent(page: AccessibilityNodeInfo): Boolean = profileShell(page)?.use { true } == true

internal fun profileSurface(page: AccessibilityNodeInfo): ProfileSurface? {
    val surface = profileShell(page) ?: return null
    var retained = false
    try {
        if (profileSurface(surface) == null) return null
        retained = true
        return surface
    } finally { if (!retained) surface.close() }
}

/** Refine the same scoped read. Only actual selected tab labels matter. */
internal fun profileSurface(surface: ProfileSurface): ProfileSurface? {
    val selected = surface.tree.find("tv_tab_title")?.filter { e ->
        e.visible() && (e.node.isSelected || e.parents.any {
            it.className?.toString()?.substringAfterLast('.')?.endsWith("Tab") == true && it.isSelected
        })
    } ?: return null
    if (selected.any { it.label().startsWith("动态") }) return null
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

/** All original ID evidence routes remain; missing unrelated text is not a gate. */
internal fun profileId(surface: ProfileSurface): IdRead? {
    val candidates = linkedSetOf<String>()
    val tree = surface.tree
    val entries = ArrayList<Entry>()
    for (id in explicitIds + "name") entries += tree.find(id) ?: return null
    for (label in listOf("陌陌", "用户", "MOMO", "ACCOUNT", "USER"))
        entries += surface.findText(label) ?: return null

    fun eligible(entry: Entry) = entry.visible() && tree.window.contains(entry.node.bounds) &&
        !entry.node.protectedText() && entry.parents.none { it.protectedText() }
    fun values(entry: Entry): List<String> {
        if (!eligible(entry)) return emptyList()
        return listOfNotNull(entry.node.text?.toString(), entry.node.contentDescription?.toString())
            .map(String::trim).distinct()
    }
    for (entry in entries.distinctBy { it.node }) {
        if (!eligible(entry)) continue
        val node = entry.node
        val actual = values(entry)
        for (value in actual) {
            labelled.findAll(value).forEach { candidates += it.groupValues[1] }
            if (entry.id in explicitIds && idValue.matches(value)) candidates += value
        }
        if (candidates.size > 1) return IdRead(null, true)
        val parent = entry.parents.lastOrNull() ?: continue
        val parentEntry = Entry(parent, entry.parents.dropLast(1))
        if (actual.any {
                it.uppercase(java.util.Locale.ROOT).replace(Regex("\\s+"), " ").trimEnd(':', '：', '#', ' ') in labels
            }) {
            val siblings = surface.children(parentEntry) ?: return null
            val index = siblings.indexOfFirst { it.node == node }
            if (index < 0) return null
            for (sibling in siblings.drop(index + 1).take(2))
                candidates += values(sibling).filter(idValue::matches)
        }
        if (entry.id == "name" && entry.kind == "TextView" &&
            parent.className?.toString()?.substringAfterLast('.') == "LinearLayout" &&
            parent.isClickable && parent.isLongClickable && actual.any(numeric::matches)) {
            val siblings = surface.children(parentEntry) ?: return null
            if (siblings.any { it.node != node && it.node.isVisibleToUser &&
                    it.node.viewIdResourceName == "$MOMO:id/icon" && it.node.className == "android.widget.ImageView" })
                candidates += actual.filter(numeric::matches)
        }
        if (candidates.size > 1) return IdRead(null, true)
    }
    return IdRead(candidates.singleOrNull(), false)
}

internal fun profileViewport(surface: ProfileSurface): Rect? {
    val t = surface.tree
    val pager = surface.pager ?: return null
    val w = t.window
    val width = w.width()
    val height = w.height()
    val containers = surface.lists(pager) ?: return null
    val anchored = ArrayList<Entry>()
    for (container in containers) {
        val labels = surface.findText("个人信息", container.node) ?: return null
        if (labels.any { it.visible() && it.below(container) && it.label() == "个人信息" }) anchored += container
        if (anchored.size > 1) return null
    }
    val chosen = (if (anchored.isNotEmpty()) anchored else containers).singleOrNull() ?: return null
    val b = chosen.node.bounds
    val header = t.find("personal_profile_name")?.singleOrNull {
        it.node.isVisibleToUser && it.node.isEnabled && it.node.bounds.let { box ->
            box.valid() && box.left >= b.left && box.right <= b.right &&
                box.top >= w.top + height / 3 && box.bottom <= b.top
        }
    }
    val fixed = (surface.findText("关注") ?: return null) + (surface.findText("对话") ?: return null)
    val fixedTop = fixed.filter {
        it.node.isVisibleToUser && it.label() in setOf("关注", "对话") &&
            it.node.bounds.let { box ->
                box.valid() && box.top >= w.top + height * 3 / 4 &&
                    box.left < b.right && box.right > b.left
            }
    }.minOfOrNull { it.node.bounds.top } ?: w.bottom
    val clipped = Rect(
        maxOf(w.left, b.left), maxOf(w.top, minOf(b.top, header?.node?.bounds?.top ?: b.top)),
        minOf(w.right, b.right), minOf(b.bottom, w.top + (height * .82f).toInt(), fixedTop)
    )
    return clipped.takeIf {
        it.valid() && it.width() >= width * .60f && it.height() >= height * .25f &&
            it.width().toLong() * it.height() >= width.toLong() * height * .15
    }
}

internal typealias ProfileOutcome = ProfileVisitTransaction.Outcome
internal typealias ProfileResult = ProfileVisitTransaction.Result

internal data class PersonalTab(val label: String, val bounds: Rect?, val selected: Boolean) {
    val count: Int? get() = Regex("""^动态\s*(\d*)$""").matchEntire(label)?.groupValues?.get(1)
        ?.let { if (it.isEmpty()) 0 else it.toIntOrNull() }
}

private fun profileTabTitles(surface: ProfileSurface): Triple<Entry, List<Entry>, List<Entry>>? {
    val (tabs, entries) = surface.tabStructure ?: return null
    val titles = entries.filter { it.below(tabs) && it.id == "tv_tab_title" && it.kind == "TextView" }
    return Triple(tabs, titles, entries.filter { it.below(tabs) && it.kind.endsWith("Tab") })
}

internal fun profileTabSelection(surface: ProfileSurface): Boolean? {
    val (_, titles, tabs) = profileTabTitles(surface) ?: return null
    val selected = titles.singleOrNull { title ->
        title.node.isSelected || tabs.any { title.below(it) && it.node.isSelected }
    } ?: return null
    val tab = tabs.singleOrNull { selected.below(it) } ?: return null
    if (tabs.any { it.node != tab.node && it.node.isSelected }) return null
    return when {
        titles.singleOrNull { it.label().startsWith("动态") } === selected -> true
        titles.singleOrNull { it.label() in setOf("关于他", "关于她", "关于TA") } === selected -> false
        else -> null
    }
}

internal fun personalDynamicTab(surface: ProfileSurface): PersonalTab? {
    val (tabs, titles, candidates) = profileTabTitles(surface) ?: return null
    val title = titles.singleOrNull { it.label().startsWith("动态") } ?: return null
    val tab = candidates.singleOrNull { title.below(it) } ?: return null
    val bounds = tab.node.bounds.takeIf { surface.tree.usable(tab) && tabs.node.bounds.contains(it) }
    return PersonalTab(title.label(), bounds, tab.node.isSelected || title.node.isSelected)
}

internal fun profileAboutTab(surface: ProfileSurface): Rect? {
    val (tabs, titles, candidates) = profileTabTitles(surface) ?: return null
    val title = titles.singleOrNull { it.label() in setOf("关于他", "关于她", "关于TA") } ?: return null
    return candidates.singleOrNull { title.below(it) && surface.tree.usable(it) &&
        tabs.node.bounds.contains(it.node.bounds) }?.node?.bounds
}

/** Direct profile visit. The parent supplies target locators and its actual stop condition. */
interface ProfileVisitTransaction {
    enum class Outcome { CAPTURED, RETRYABLE, CONFLICT, MISSING, CANCELLED }
    enum class Status { COMPLETED, FAILED, UNKNOWN, CANCELLED }
    data class VisitResult(val status: Status, val returnedToParent: Boolean, val reason: String? = null)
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
    service: AccessibilityService,
    gestureTool: GestureApi,
    origin: (AccessibilityNodeInfo) -> Boolean,
    locate: (AccessibilityNodeInfo) -> Rect?,
    createDetail: ((AccessibilityNodeInfo) -> Boolean, (AccessibilityNodeInfo) -> List<Rect>?) -> DynamicDetailTransaction,
    observation: Observation? = null,
    observationOrigin: RoundOrigin? = null
): ProfileVisitTransaction = ProfileTransaction(service, gestureTool, origin, locate, browseDynamics = true, createDetail = createDetail, observation = observation, observationOrigin = observationOrigin)

/** Direct parent chooses the exact origin and avatar; this child performs entry, identity read,
 * optional personal-feed child, and return to the same parent. No separate identity store. */
internal class ProfileTransaction(
    private val service: AccessibilityService,
    private val gestureTool: GestureApi,
    private val origin: (AccessibilityNodeInfo) -> Boolean,
    private val avatar: (AccessibilityNodeInfo) -> Rect?,
    private val expectedId: String? = null,
    private val browseDynamics: Boolean = false,
    private val createDetail: ((AccessibilityNodeInfo) -> Boolean, (AccessibilityNodeInfo) -> List<Rect>?) -> DynamicDetailTransaction =
        { source, locate -> createDynamicDetailTransaction(service, gestureTool, null, source, locate) },
    private val observation: Observation? = null,
    private val observationOrigin: RoundOrigin? = null
) : ProfileVisitTransaction {
    private val id = "profile-" + UUID.randomUUID()
    private var completed: ProfileResult? = null


    private val actionConsumer = TransactionAction(service, gestureTool, origin = { id }, observation = observation, observationOrigin = observationOrigin)

    private fun active(live: () -> Boolean) = !Thread.currentThread().isInterrupted && live()

    private val roots = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
    private fun AccessibilityNodeInfo?.owned(): AccessibilityNodeInfo? = also { if (it != null) roots.add(it) }

    @Suppress("DEPRECATION")
    private fun readRoot(current: () -> Boolean, accept: (AccessibilityNodeInfo) -> Boolean = { true }): AccessibilityNodeInfo? {
        if (!current()) return null
        val root = service.rootInActiveWindow ?: return null
        var retained = false
        try {
            if (!current() || !nativeActive(root) || !accept(root) || !current()) return null
            retained = true
            return root.owned()
        } finally { if (!retained) root.recycle() }
    }

    /** Profile owns source/destination evidence and the return decision. */
    private fun confirmed(current: () -> Boolean, accept: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? =
        readRoot(current, accept)

    private fun settledTransition(current: () -> Boolean,
                                  source: (AccessibilityNodeInfo) -> Boolean,
                                  destination: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val page = readRoot(current) ?: return null
        if (source(page) == destination(page)) {
            roots.remove(page)
            page.recycle()
            return null
        }
        return page
    }

    private fun returnToComponent(current: () -> Boolean, step: ActionStep,
                                  sourceMatches: (AccessibilityNodeInfo) -> Boolean,
                                  destination: (AccessibilityNodeInfo) -> Boolean,
                                  control: (AccessibilityNodeInfo) -> Rect?): AccessibilityNodeInfo? =
        returnToComponent(current, step, { page ->
            val from = sourceMatches(page)
            val to = destination(page)
            if (from == to) null else to
        }, control)

    private fun returnToComponent(current: () -> Boolean, step: ActionStep,
                                  side: (AccessibilityNodeInfo) -> Boolean?,
                                  control: (AccessibilityNodeInfo) -> Rect?): AccessibilityNodeInfo? {
        if (!active(current)) return null
        fun readSide(): Pair<AccessibilityNodeInfo, Boolean>? {
            val page = readRoot(current) ?: return null
            val value = side(page)
            if (value == null) {
                roots.remove(page)
                page.recycle()
                return null
            }
            return page to value
        }
        var observation = readSide() ?: return null
        if (step.submitted || observation.second) {
            if (observation.second) {
                if (!active(current)) return null
                actionConsumer.clearReturnCheckpoint(step)
                return observation.first
            }
            if (step.submitted && step.status == null) return null
            if (actionConsumer.clearReturnCheckpoint(step) == GestureStatus.COMPLETED)
                report("PROFILE_RETURN_NO_PROGRESS", "FAULT")
        }
        val page = observation.first
        val target = control(page) ?: run {
            report("PROFILE_RETURN_CONTROL_UNAVAILABLE", "FAULT")
            return null
        }
        if (actionConsumer.tap(current, page, target, step) { fresh -> if (side(fresh) == false) control(fresh) else null } ==
            GestureStatus.NOT_DISPATCHED) return null
        val arrived = confirmed(current) { side(it) == true } ?: return null
        if (!active(current)) return null
        actionConsumer.clearReturnCheckpoint(step)
        return arrived
    }

    private fun report(reason: String, nature: String) {
        observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromTransaction("transactions.profile", observationOrigin, id,
                reason, nature == "FAULT"), occurredAtNanos = System.nanoTime())
        } }
    }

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
        observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromTransaction("transactions.profile", observationOrigin, id,
                "STOPPED", false, result = ObservationResult.CANCELLED), occurredAtNanos = System.nanoTime())
        } }
        return ProfileResult(ProfileOutcome.CANCELLED).also { completed = it }
    }

    override fun execute(live: () -> Boolean): ProfileResult {
        if (Looper.myLooper() == Looper.getMainLooper())
            return ProfileResult(ProfileOutcome.RETRYABLE)
        try {
            completed?.let { return it }
            if (!active(live)) return cancel()
            if (readout == null) {
                if (!entry.submitted) {
                    val source = readRoot({ active(live) }, accept = origin) ?: return ProfileResult(ProfileOutcome.RETRYABLE)
                    val target = avatar(source)
                    if (target == null) {
                        report("PROFILE_AVATAR_UNAVAILABLE", "FAULT")
                        readout = ProfileResult(ProfileOutcome.MISSING)
                    } else {
                        val status = actionConsumer.tap({ active(live) }, source, target, entry) { fresh ->
                            if (origin(fresh)) avatar(fresh) else null
                        }
                        if (status == GestureStatus.NOT_DISPATCHED) readout = ProfileResult(ProfileOutcome.MISSING)
                    }
                }
                    if (readout == null) {
                    // Only the reserved avatar action plus two fresh exclusive page observations
                    // may establish arrival. An unknown receipt alone neither proves nor denies it.
                    val current = settledTransition({ active(live) }, origin) {
                        (profileWindow == null || it.windowId == profileWindow) && profileSurface(it)?.use { true } == true
                    }.owned() ?: return ProfileResult(ProfileOutcome.RETRYABLE)
                    actionConsumer.retire(entry)
                    if (origin(current)) {
                        if (entry.status == GestureStatus.COMPLETED)
                            report("PROFILE_ENTRY_NO_PROGRESS", "FAULT")
                        readout = ProfileResult(ProfileOutcome.MISSING)
                    } else {
                        profileWindow = current.windowId
                        // Arrival is proved independently; the ID search still
                        // requires all of its potential visible label candidates.
                        val initial = profileSurface(current)?.use { surface ->
                            val identity = profileId(surface) ?: return@use null
                            val viewport = if (identity.value == null && !identity.conflict && !scroll.submitted)
                                profileViewport(surface) else null
                            identity to viewport
                        } ?: return ProfileResult(ProfileOutcome.RETRYABLE)
                        var found = initial.first
                        if (found.value == null && !found.conflict && !scroll.submitted) {
                            val viewport = initial.second
                            if (viewport == null) report("PROFILE_VIEWPORT_UNAVAILABLE", "FAULT")
                            else {
                                val currentWindow = current.windowId
                                val status = actionConsumer.swipeUp({ active(live) }, current, viewport, scroll) { fresh ->
                                    if (fresh.windowId != currentWindow || origin(fresh)) null
                                    else profileSurface(fresh)?.use {
                                        val identity = profileId(it) ?: return@use null
                                        if (identity.value == null && !identity.conflict) profileViewport(it) else null
                                    }
                                }
                                if (status == GestureStatus.NOT_DISPATCHED)
                                    return ProfileResult(ProfileOutcome.RETRYABLE)
                                val fresh = readRoot({ active(live) }) { it.windowId == profileWindow }
                                    ?: return ProfileResult(ProfileOutcome.RETRYABLE)
                                found = profileSurface(fresh)?.use(::profileId)
                                    ?: return ProfileResult(ProfileOutcome.RETRYABLE)
                            }
                        }
                        actionConsumer.retire(scroll)
                        readout = when {
                            found.conflict || found.value != null && expectedId != null && expectedId != found.value ->
                                ProfileResult(ProfileOutcome.CONFLICT)
                            found.value != null -> ProfileResult(ProfileOutcome.CAPTURED, found.value)
                            else -> {
                                report("PROFILE_ID_UNAVAILABLE", "FAULT")
                                ProfileResult(ProfileOutcome.MISSING)
                            }
                        }
                    }
                }
            }
            if (browseDynamics && !dynamicDone && readout?.outcome == ProfileOutcome.CAPTURED) {
                fun sameProfile(surface: ProfileSurface): Boolean {
                    if (surface.tree.root.windowId != profileWindow) return false
                    val confirmed = profileSurface(surface) ?: return false
                    val identity = profileId(confirmed) ?: return false
                    return !identity.conflict && (identity.value == null || identity.value == readout?.contactId)
                }
                if (dynamic == null) {
                    val page = readRoot({ active(live) }) ?: return ProfileResult(ProfileOutcome.RETRYABLE)
                    val accepted = profileShell(page)?.use {
                        if (sameProfile(it)) true to personalDynamicTab(it)?.count else null
                    } ?: return ProfileResult(ProfileOutcome.RETRYABLE)
                    val count = accepted.second
                    if (count == null || count <= 10) {
                        dynamicDone = true
                    } else {
                        val child = PersonalDynamicTransaction(
                            service, gestureTool, count, profileWindow!!, ::sameProfile, createDetail, observation = observation, observationOrigin = observationOrigin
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
                    if (readRoot({ active(live) }) {
                            profileShell(it)?.use(::sameProfile) == true
                        } == null
                    ) return ProfileResult(ProfileOutcome.RETRYABLE)
                    dynamic = null
                    dynamicDone = true
                }
            }
            val captured = checkNotNull(readout)
            val result = ProfileResult(captured.outcome, captured.contactId, dynamicResult = dynamicResult)
            if (result.outcome == ProfileOutcome.CONFLICT)
                runCatching { report("PROFILE_ID_CONFLICT", "FAULT") }
            val returned = returnToComponent(
                { active(live) }, back,
                { it.windowId == profileWindow && profileSurface(it)?.use { true } == true }, origin,
                control = { fresh -> PageTree.read(fresh)?.use(::profileBackControl) }
            ).owned()
                ?: return result
            if (!nativeActive(returned) || !active(live)) return result
            observation?.let { archive -> runCatching {
                archive.submit(ObservationRecord.fromTransaction("transactions.profile", observationOrigin, id,
                    "PROFILE_RETURN_CONFIRMED", false, result = ObservationResult.SUCCESS)
                    .copy(attributes = mapOf("identity_outcome" to result.outcome.name) +
                        (result.dynamicResult?.let { mapOf("visit_status" to it.status.name) } ?: emptyMap())),
                    occurredAtNanos = System.nanoTime())
            } }
            return result.copy(returnedToParent = true, finished = true).also { completed = it }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return cancel()
        } catch (_: RuntimeException) {
            runCatching { report("PROFILE_EXECUTION_EXCEPTION", "FAULT") }
            return ProfileResult(ProfileOutcome.RETRYABLE)
        } finally {
            roots.forEach { it.recycle() }
            roots.clear()
        }
    }
}
