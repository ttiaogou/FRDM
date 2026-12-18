package com.freedom.transactions.profile

import com.freedom.observation.api.Observation
import com.freedom.observation.event.*

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.os.Looper
import com.freedom.gesture.api.*
import com.freedom.transactions.page.*
import com.freedom.gesture.api.ActionStep
import com.freedom.transactions.dynamic.DynamicDetailTransaction
import com.freedom.transactions.dynamic.PersonalDynamicTransaction
import java.util.UUID

private fun Entry.visible() = node.isVisibleToUser && node.bounds.valid()

/** One invocation's actual profile controls. The caller owns the root;
 * all acquired child/ancestor references are released when this read ends. */
@Suppress("DEPRECATION")
internal class ProfileSurface(val tree: PageTree) : AutoCloseable {
    private val owned = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())

    private fun own(node: AccessibilityNodeInfo) {
        if (node !== tree.root) owned.add(node)
    }

    fun children(entry: Entry): List<Entry> {
        val out = ArrayList<Entry>()
        for (index in 0 until entry.node.childCount) {
            val node = entry.node.getChild(index) ?: continue
            own(node)
            // Preserve actual sibling positions; text access filters protected nodes separately.
            out += Entry(node, entry.parents + entry.node)
        }
        return out
    }

    fun findText(text: String, scope: AccessibilityNodeInfo = tree.root): List<Entry> {
        val matches = scope.findAccessibilityNodeInfosByText(text)
        matches.forEach(::own)
        val out = ArrayList<Entry>()
        for (node in matches) {
            if (!node.isVisibleToUser || node.protectedText()) continue
            val parents = tree.ancestry(node) ?: continue
            if (parents.none { it.protectedText() }) out += Entry(node, parents)
        }
        return out
    }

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
    return tree.find("iv_back")?.firstOrNull { it.kind == "ImageView" && tree.usable(it) }?.node?.bounds
}

internal fun profileShell(page: AccessibilityNodeInfo): ProfileSurface? {
    val tree = PageTree.read(page) ?: return null
    var retained = false
    try {
        val surface = ProfileSurface(tree)
        if (tree.find("personal_root_image")?.any { it.visible() } != true &&
            tree.find("appbar_layout")?.any { it.visible() } != true) return null
        retained = true
        return surface
    } finally { if (!retained) tree.close() }
}

/** The caller only needs positive profile structure, not all of its text. */
fun profilePagePresent(page: AccessibilityNodeInfo): Boolean = profileShell(page)?.use { true } == true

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
internal fun profileId(surface: ProfileSurface): IdRead {
    val candidates = linkedSetOf<String>()
    val tree = surface.tree
    val entries = sequence {
        for (id in explicitIds + "name") yieldAll(tree.find(id).orEmpty())
        for (label in listOf("陌陌", "用户", "MOMO", "ACCOUNT", "USER"))
            yieldAll(surface.findText(label))
    }

    fun eligible(entry: Entry) = entry.node.isVisibleToUser &&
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
        if (candidates.isNotEmpty()) return IdRead(candidates.singleOrNull(), candidates.size > 1)
        val parent = entry.parents.lastOrNull() ?: continue
        val parentEntry = Entry(parent, entry.parents.dropLast(1))
        if (actual.any {
                it.uppercase(java.util.Locale.ROOT).replace(Regex("\\s+"), " ").trimEnd(':', '：', '#', ' ') in labels
            }) {
            val siblings = surface.children(parentEntry)
            val index = siblings.indexOfFirst { it.node == node }
            if (index >= 0) for (sibling in siblings.drop(index + 1).take(2))
                candidates += values(sibling).filter(idValue::matches)
        }
        if (entry.id == "name" && entry.kind == "TextView" &&
            parent.className?.toString()?.substringAfterLast('.') == "LinearLayout" &&
            parent.isClickable && parent.isLongClickable && actual.any(numeric::matches)) {
            val siblings = surface.children(parentEntry)
            if (siblings.any { it.node != node && it.node.isVisibleToUser &&
                    it.node.viewIdResourceName == "$MOMO:id/icon" && it.node.className == "android.widget.ImageView" })
                candidates += actual.filter(numeric::matches)
        }
        if (candidates.isNotEmpty()) return IdRead(candidates.singleOrNull(), candidates.size > 1)
    }
    return IdRead(null, false)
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
    val selected = titles.firstOrNull { title ->
        title.node.isSelected || tabs.any { title.below(it) && it.node.isSelected }
    } ?: return null
        return when {
        selected.label().startsWith("动态") -> true
        selected.label() in setOf("关于他", "关于她", "关于TA") -> false
        else -> null
    }
}

internal fun personalDynamicTab(surface: ProfileSurface): PersonalTab? {
    val (_, titles, candidates) = profileTabTitles(surface) ?: return null
    val title = titles.firstOrNull { it.label().startsWith("动态") } ?: return null
    val tab = candidates.firstOrNull { title.below(it) } ?: return null
    val bounds = tab.node.bounds.takeIf { surface.tree.usable(tab) }
    return PersonalTab(title.label(), bounds, tab.node.isSelected || title.node.isSelected)
}

internal fun profileAboutTab(surface: ProfileSurface): Rect? {
    val (tabs, titles, candidates) = profileTabTitles(surface) ?: return null
    val title = titles.firstOrNull { it.label() in setOf("关于他", "关于她", "关于TA") } ?: return null
    return candidates.firstOrNull { title.below(it) && surface.tree.usable(it) }?.node?.bounds
}

/** Direct profile visit. The parent supplies target locators and its actual stop condition. */
interface ProfileVisitTransaction {
    enum class Outcome { CAPTURED, RETRYABLE, CONFLICT, MISSING, CANCELLED }
    enum class Status { COMPLETED, FAILED, UNKNOWN, CANCELLED }
    data class VisitResult(val status: Status, val returnedToParent: Boolean, val reason: String? = null)
    data class Result(
        val outcome: Outcome,
        val contactId: String? = null
    )
    fun enterProfile(): Boolean
    fun browsePersonalDynamics(threshold: Int?): VisitResult
    fun returnFromProfile(): Boolean
}

fun createProfileVisitTransaction(
    service: AccessibilityService,
    gestureTool: GestureApi,
    origin: (AccessibilityNodeInfo) -> Boolean,
    locate: (AccessibilityNodeInfo) -> Rect?,
    createDetail: ((AccessibilityNodeInfo) -> Boolean, (AccessibilityNodeInfo) -> List<Rect>?) -> DynamicDetailTransaction,
    observation: Observation? = null,
    observationOrigin: RoundOrigin? = null,
    currentChange: () -> Long,
    awaitChange: (Long, Long?) -> Boolean
): ProfileVisitTransaction = ProfileTransaction(service, gestureTool, origin, locate, createDetail = createDetail, observation = observation, observationOrigin = observationOrigin, currentChange = currentChange, awaitChange = awaitChange)

/** Direct parent chooses the exact origin and avatar; this child performs entry, identity read,
 * optional personal-feed child, and return to the same parent. No separate identity store. */
internal class ProfileTransaction(
    private val service: AccessibilityService,
    private val gestureTool: GestureApi,
    private val origin: (AccessibilityNodeInfo) -> Boolean,
    private val avatar: (AccessibilityNodeInfo) -> Rect?,
    private val expectedId: String? = null,
    private val createDetail: ((AccessibilityNodeInfo) -> Boolean, (AccessibilityNodeInfo) -> List<Rect>?) -> DynamicDetailTransaction,
    private val observation: Observation? = null,
    private val observationOrigin: RoundOrigin? = null,
    private val onCapturedIdentity: (String) -> Unit = {},
    private val currentChange: () -> Long,
    private val awaitChange: (Long, Long?) -> Boolean
) : ProfileVisitTransaction {
    private val id = "profile-" + UUID.randomUUID()

    private fun interrupted() = Thread.currentThread().isInterrupted

    private val roots = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
    private fun AccessibilityNodeInfo?.owned(): AccessibilityNodeInfo? = also { if (it != null) roots.add(it) }

    @Suppress("DEPRECATION")
    private fun readRoot(accept: (AccessibilityNodeInfo) -> Boolean = { true }): AccessibilityNodeInfo? {
        if (interrupted()) return null
        val root = service.rootInActiveWindow ?: return null
        var retained = false
        try {
            if (!nativeActive(root) || !accept(root)) return null
            retained = true
            return root.owned()
        } finally { if (!retained) root.recycle() }
    }

    private fun report(reason: String, nature: String, result: ObservationResult = ObservationResult.UNKNOWN,
                       attributes: Map<String, String> = emptyMap()) {
        observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromTransaction("transactions.profile", observationOrigin, id,
                reason, nature == "FAULT", result = result).copy(attributes = attributes), occurredAtNanos = System.nanoTime())
        } }
    }

    override fun enterProfile(): Boolean = withRoots {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            report("PROFILE_WORKER_REQUIRED", "FAULT")
            return@withRoots false
        }
        val entry = ActionStep()
        try {
            val source = readRoot(accept = origin)
                ?: run {
                    report("PROFILE_SOURCE_UNAVAILABLE", "FAULT")
                    return@withRoots false
                }
            val target = avatar(source) ?: run {
                report("PROFILE_AVATAR_UNAVAILABLE", "FAULT")
                return@withRoots false
            }
            val boundary = currentChange()
            if (gestureTool.tap(service, source, target, entry) { fresh ->
                    avatar(fresh)
                } != GestureStatus.COMPLETED) {
                report("PROFILE_ENTRY_ACTION_UNCONFIRMED", "FAULT")
                return@withRoots false
            }
            report("PROFILE_ENTRY_ACTION_COMPLETED", "NORMAL", ObservationResult.SUCCESS)
            awaitPage(boundary) { !origin(it) && profilePagePresent(it) }
            true
        } finally { gestureTool.retire(entry) }
    }

    fun captureIdentity(): ProfileResult = withRoots {
        val scroll = ActionStep()
        try {
            val current = readRoot(accept = ::profilePagePresent) ?: return@withRoots ProfileResult(ProfileOutcome.MISSING)
                var found = profileShell(current)?.use(::profileId)
                    ?: return@withRoots ProfileResult(ProfileOutcome.MISSING)
                report("PROFILE_ID_LOOKUP", "NORMAL", attributes = mapOf("found" to (found.value != null).toString(), "conflict" to found.conflict.toString()))
                if (found.value == null && !found.conflict) {
                    val coordinates = gestureTool.coordinates()
                    if (coordinates == null) {
                        report("PROFILE_ID_SCROLL_FAILED", "FAULT")
                        return@withRoots ProfileResult(ProfileOutcome.MISSING)
                    }
                    val viewport = Rect(
                        (coordinates.widthPixels * .05f).toInt(),
                        (coordinates.heightPixels * .10f).toInt(),
                        (coordinates.widthPixels * .95f).toInt(),
                        (coordinates.heightPixels * .85f).toInt()
                    )
                    if (gestureTool.swipeUp(service, current, viewport, scroll) { viewport } != GestureStatus.COMPLETED) {
                        report("PROFILE_ID_SCROLL_FAILED", "FAULT")
                        return@withRoots ProfileResult(ProfileOutcome.MISSING)
                    }
                    report("PROFILE_ID_SCROLL_COMPLETED", "NORMAL", ObservationResult.SUCCESS)
                    val next = readRoot(accept = ::profilePagePresent)?.let { fresh -> profileShell(fresh)?.use(::profileId) }
                    report("PROFILE_ID_LOOKUP_AFTER_SCROLL", "NORMAL", attributes = mapOf("available" to (next != null).toString(), "found" to (next?.value != null).toString(), "conflict" to (next?.conflict == true).toString()))
                    found = next ?: found
                }
                val identity = when {
                    found.conflict || found.value != null && expectedId != null && expectedId != found.value ->
                        ProfileResult(ProfileOutcome.CONFLICT)
                    found.value != null -> ProfileResult(ProfileOutcome.CAPTURED, found.value)
                    else -> {
                        report("PROFILE_ID_UNAVAILABLE", "FAULT")
                        ProfileResult(ProfileOutcome.MISSING)
                    }
                }
                if (identity.outcome == ProfileOutcome.CAPTURED)
                    report("PROFILE_ID_CAPTURED", "NORMAL", ObservationResult.SUCCESS)
                identity.contactId?.let(onCapturedIdentity)
                if (identity.outcome == ProfileOutcome.CONFLICT) report("PROFILE_ID_CONFLICT", "FAULT")
                identity
        } finally { gestureTool.retire(scroll) }
    }

    override fun browsePersonalDynamics(threshold: Int?): ProfileVisitTransaction.VisitResult = withRoots {
        if (threshold == null) return@withRoots ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.COMPLETED, true)
                val page = readRoot(accept = ::profilePagePresent)
                    ?: return@withRoots ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.UNKNOWN, false)
                val count = page?.let { profileShell(it)?.use(::personalDynamicTab)?.count }
                report("PROFILE_DYNAMIC_COUNT", "NORMAL", attributes = mapOf("count" to (count?.toString() ?: "UNAVAILABLE"), "threshold" to threshold.toString()))
                if (page != null && count != null && count > threshold) {
                    val receipt = PersonalDynamicTransaction(
                        service, gestureTool, count, page.windowId, { true }, createDetail,
                        observation = observation, observationOrigin = observationOrigin,
                        currentChange = currentChange, awaitChange = awaitChange
                    ).execute()
                    report("PROFILE_DYNAMIC_RESULT", "NORMAL", attributes = mapOf("visit_status" to (receipt?.status?.name ?: "UNAVAILABLE")))
                    return@withRoots receipt ?: ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.UNKNOWN, false)
                } else {
                    report("PROFILE_DYNAMIC_SKIPPED", "NORMAL")
                }
                return@withRoots ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.COMPLETED, true)
    }

    private inline fun <T> withRoots(block: () -> T): T {
        try { return block() }
        finally { roots.forEach { it.recycle() }; roots.clear() }
    }

    private fun awaitPage(after: Long, accept: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
        var boundary = after
        while (!interrupted()) {
            val observed = currentChange()
            val page = readRoot(accept)
            if (page != null) return page
            if (observed != boundary) {
                boundary = observed
                continue
            }
            if (!awaitChange(boundary, null)) break
            boundary = currentChange()
        }
        throw InterruptedException()
    }

    override fun returnFromProfile(): Boolean = withRoots {
        val back = ActionStep()
        try {
        val page = readRoot(accept = ::profilePagePresent) ?: run {
        report("PROFILE_RETURN_PAGE_UNAVAILABLE", "FAULT")
        return@withRoots false
        }
        val backTarget = PageTree.read(page)?.use(::profileBackControl) ?: run {
            report("PROFILE_RETURN_CONTROL_UNAVAILABLE", "FAULT")
            return@withRoots false
        }
        val boundary = currentChange()
        if (gestureTool.tap(service, page, backTarget, back) { fresh ->
                if (profilePagePresent(fresh)) PageTree.read(fresh)?.use(::profileBackControl) else null
            } != GestureStatus.COMPLETED) {
            report("PROFILE_RETURN_ACTION_UNCONFIRMED", "FAULT")
            return@withRoots false
        }
        observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromTransaction("transactions.profile", observationOrigin, id,
                "PROFILE_RETURN_ACTION_COMPLETED", false, result = ObservationResult.SUCCESS),
                occurredAtNanos = System.nanoTime())
        } }
        awaitPage(boundary, origin)
        true
        } finally { gestureTool.retire(back) }
    }
}
