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
import com.freedom.transactions.dynamic.createDynamicDetailTransaction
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
    fun execute(): Result
}

fun createProfileVisitTransaction(
    service: AccessibilityService,
    gestureTool: GestureApi,
    origin: (AccessibilityNodeInfo) -> Boolean,
    locate: (AccessibilityNodeInfo) -> Rect?,
    createDetail: ((AccessibilityNodeInfo) -> Boolean, (AccessibilityNodeInfo) -> List<Rect>?) -> DynamicDetailTransaction,
    dynamicCountThreshold: Int?,
    observation: Observation? = null,
    observationOrigin: RoundOrigin? = null
): ProfileVisitTransaction = ProfileTransaction(service, gestureTool, origin, locate, dynamicCountThreshold = dynamicCountThreshold, createDetail = createDetail, observation = observation, observationOrigin = observationOrigin)

/** Direct parent chooses the exact origin and avatar; this child performs entry, identity read,
 * optional personal-feed child, and return to the same parent. No separate identity store. */
internal class ProfileTransaction(
    private val service: AccessibilityService,
    private val gestureTool: GestureApi,
    private val origin: (AccessibilityNodeInfo) -> Boolean,
    private val avatar: (AccessibilityNodeInfo) -> Rect?,
    private val expectedId: String? = null,
    private val dynamicCountThreshold: Int? = null,
    private val createDetail: ((AccessibilityNodeInfo) -> Boolean, (AccessibilityNodeInfo) -> List<Rect>?) -> DynamicDetailTransaction =
        { source, locate -> createDynamicDetailTransaction(service, gestureTool, null, source, locate) },
    private val observation: Observation? = null,
    private val observationOrigin: RoundOrigin? = null,
    private val onCapturedIdentity: (String) -> Unit = {}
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

    private fun cancel(): ProfileResult {
        observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromTransaction("transactions.profile", observationOrigin, id,
                "INTERRUPTED", false, result = ObservationResult.CANCELLED), occurredAtNanos = System.nanoTime())
        } }
        return ProfileResult(ProfileOutcome.CANCELLED)
    }

    override fun execute(): ProfileResult {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            report("PROFILE_WORKER_REQUIRED", "FAULT")
            return ProfileResult(ProfileOutcome.RETRYABLE)
        }
        val entry = ActionStep()
        val scroll = ActionStep()
        val back = ActionStep()
        try {
            if (interrupted()) return cancel()
            val source = readRoot(accept = origin)
                ?: run {
                    report("PROFILE_SOURCE_UNAVAILABLE", "FAULT")
                    return ProfileResult(ProfileOutcome.MISSING, finished = true)
                }
            val target = avatar(source) ?: run {
                report("PROFILE_AVATAR_UNAVAILABLE", "FAULT")
                return ProfileResult(ProfileOutcome.MISSING, finished = true)
            }
            if (gestureTool.tap(service, source, target, entry) { fresh ->
                    avatar(fresh)
                } != GestureStatus.COMPLETED) {
                report("PROFILE_ENTRY_NO_PROGRESS", "FAULT")
                return returnAfterEntryFailure(ProfileResult(ProfileOutcome.MISSING), back)
            }
            report("PROFILE_ENTRY_ACTION_COMPLETED", "NORMAL", ObservationResult.SUCCESS)
            val current = readRoot() ?: run {
                report("PROFILE_ENTRY_ROOT_UNAVAILABLE", "FAULT")
                return ProfileResult(ProfileOutcome.MISSING, finished = true)
            }
            var found = profileShell(current)?.use(::profileId)
                ?: run {
                    report("PROFILE_STRUCTURE_UNAVAILABLE", "FAULT")
                    return returnAfterEntryFailure(ProfileResult(ProfileOutcome.MISSING), back)
                }
            report("PROFILE_ID_LOOKUP", "NORMAL", attributes = mapOf("found" to (found.value != null).toString(), "conflict" to found.conflict.toString()))
            if (found.value == null && !found.conflict) {
                val coordinates = gestureTool.coordinates()
                if (coordinates == null) {
                    report("PROFILE_ID_SCROLL_FAILED", "FAULT")
                    return ProfileResult(ProfileOutcome.MISSING, finished = true)
                }
                val viewport = Rect(
                    (coordinates.widthPixels * .05f).toInt(),
                    (coordinates.heightPixels * .10f).toInt(),
                    (coordinates.widthPixels * .95f).toInt(),
                    (coordinates.heightPixels * .85f).toInt()
                )
                if (gestureTool.swipeUp(service, current, viewport, scroll) { viewport } != GestureStatus.COMPLETED) {
                    report("PROFILE_ID_SCROLL_FAILED", "FAULT")
                    return ProfileResult(ProfileOutcome.MISSING, finished = true)
                }
                report("PROFILE_ID_SCROLL_COMPLETED", "NORMAL", ObservationResult.SUCCESS)
                val next = readRoot()?.let { fresh -> profileShell(fresh)?.use(::profileId) }
                report("PROFILE_ID_LOOKUP_AFTER_SCROLL", "NORMAL", attributes = mapOf("available" to (next != null).toString(), "found" to (next?.value != null).toString(), "conflict" to (next?.conflict == true).toString()))
                found = next ?: found
            }
            val captured = when {
                found.conflict || found.value != null && expectedId != null && expectedId != found.value ->
                    ProfileResult(ProfileOutcome.CONFLICT)
                found.value != null -> ProfileResult(ProfileOutcome.CAPTURED, found.value)
                else -> {
                    report("PROFILE_ID_UNAVAILABLE", "FAULT")
                    ProfileResult(ProfileOutcome.MISSING)
                }
            }
            if (captured.outcome == ProfileOutcome.CAPTURED)
                report("PROFILE_ID_CAPTURED", "NORMAL", ObservationResult.SUCCESS)
            captured.contactId?.let(onCapturedIdentity)
            var dynamicResult: ProfileVisitTransaction.VisitResult? = null
            if (dynamicCountThreshold != null && captured.outcome == ProfileOutcome.CAPTURED) {
                val page = readRoot()
                val count = page?.let { profileShell(it)?.use(::personalDynamicTab)?.count }
                report("PROFILE_DYNAMIC_COUNT", "NORMAL", attributes = mapOf("count" to (count?.toString() ?: "UNAVAILABLE"), "threshold" to dynamicCountThreshold.toString()))
                if (page != null && count != null && count > dynamicCountThreshold) {
                    val receipt = PersonalDynamicTransaction(
                        service, gestureTool, count, page.windowId, { true }, createDetail,
                        observation = observation, observationOrigin = observationOrigin
                    ).execute()
                    dynamicResult = receipt
                    report("PROFILE_DYNAMIC_RESULT", "NORMAL", attributes = mapOf("visit_status" to (receipt?.status?.name ?: "UNAVAILABLE")))
                    if (interrupted()) return cancel()
                } else {
                    report("PROFILE_DYNAMIC_SKIPPED", "NORMAL")
                }
            }
            val result = captured.copy(dynamicResult = dynamicResult)
            if (result.outcome == ProfileOutcome.CONFLICT) report("PROFILE_ID_CONFLICT", "FAULT")
            if (interrupted()) return cancel()
            return returnFromProfile(result, back)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return cancel()
        } catch (_: RuntimeException) {
            runCatching { report("PROFILE_EXECUTION_EXCEPTION", "FAULT") }
            return if (back.submitted) ProfileResult(ProfileOutcome.MISSING, finished = true)
            else runCatching { returnAfterEntryFailure(ProfileResult(ProfileOutcome.MISSING), back) }
                .getOrElse { ProfileResult(ProfileOutcome.MISSING, finished = true) }
        } finally {
            gestureTool.retire(entry)
            gestureTool.retire(scroll)
            gestureTool.retire(back)
            roots.forEach { it.recycle() }
            roots.clear()
        }
    }

    private fun returnAfterEntryFailure(result: ProfileResult, back: ActionStep): ProfileResult {
        val page = readRoot() ?: run {
            report("PROFILE_RETURN_PAGE_UNAVAILABLE", "FAULT")
            return result.copy(finished = true)
        }
        if (origin(page)) {
            report("PROFILE_ALREADY_AT_ORIGIN", "NORMAL", ObservationResult.SUCCESS)
            return result.copy(returnedToParent = true, finished = true)
        }
        if (!profilePagePresent(page)) {
            report("PROFILE_RETURN_PAGE_UNAVAILABLE", "FAULT")
            return result.copy(finished = true)
        }
        return returnFromProfile(result, back)
    }

    private fun returnFromProfile(result: ProfileResult, back: ActionStep): ProfileResult {
        val page = readRoot() ?: run {
        report("PROFILE_RETURN_PAGE_UNAVAILABLE", "FAULT")
        return result.copy(finished = true)
        }
        val backTarget = PageTree.read(page)?.use(::profileBackControl) ?: run {
            report("PROFILE_RETURN_CONTROL_UNAVAILABLE", "FAULT")
            return result.copy(finished = true)
        }
        if (gestureTool.tap(service, page, backTarget, back) { fresh ->
                PageTree.read(fresh)?.use(::profileBackControl)
            } != GestureStatus.COMPLETED) {
            report("PROFILE_RETURN_NO_PROGRESS", "FAULT")
            return result.copy(finished = true)
        }
        observation?.let { archive -> runCatching {
            archive.submit(ObservationRecord.fromTransaction("transactions.profile", observationOrigin, id,
                "PROFILE_RETURN_ACTION_COMPLETED", false, result = ObservationResult.SUCCESS)
                .copy(attributes = mapOf("identity_outcome" to result.outcome.name) +
                    (result.dynamicResult?.let { mapOf("visit_status" to it.status.name) } ?: emptyMap())),
                occurredAtNanos = System.nanoTime())
        } }
        return result.copy(returnedToParent = true, finished = true)
    }
}
