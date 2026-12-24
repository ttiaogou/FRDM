package com.freedom.transactions.profile

import com.freedom.runtimelog.RuntimeLog


import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.gesture.api.*
import com.freedom.transactions.page.*
import com.freedom.transactions.dynamic.DynamicDetailTransaction
import com.freedom.transactions.dynamic.PersonalDynamicTransaction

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

    // One native title lookup per surface; only the title ancestry is needed.
    val tabTitles: List<Entry>? by lazy {
        tree.find("tv_tab_title")?.filter { it.kind == "TextView" && it.visible() }
    }

    override fun close() {
        owned.forEach { it.recycle() }
        tree.close()
    }
}

private fun ProfileSurface.hasProfileTabs(): Boolean = profileTabsConfirmed() == true

private fun ProfileSurface.profileTabsConfirmed(): Boolean? = tabTitles?.any { title ->
    val label = title.label()
    title.tabParent() != null &&
        (label.startsWith("动态") || label in setOf("关于他", "关于她", "关于TA"))
}

/** 复用资料正向身份；读取未知与未匹配分开交付。 */
fun profileEntryConfirmed(page: AccessibilityNodeInfo): Boolean? =
    PageTree.read(page)?.let(::ProfileSurface)?.use { it.profileTabsConfirmed() }

internal class IdRead(
    val value: String?,
    val conflict: Boolean
)

private val numeric = Regex("^\\d{6,12}$")

/** The observed identity row owns its numeric name and sibling icon. */
internal fun profileId(surface: ProfileSurface): IdRead {
    for (entry in surface.tree.find("name").orEmpty()) {
        val node = entry.node
        if (entry.kind != "TextView" || !node.isVisibleToUser || node.protectedText() ||
            entry.parents.any { it.protectedText() }) continue
        val candidates = listOfNotNull(node.text?.toString(), node.contentDescription?.toString())
            .map(String::trim).filter(numeric::matches).distinct()
        if (candidates.isEmpty()) continue

        val parent = entry.parents.lastOrNull() ?: continue
        if (!parent.kind("LinearLayout") || !parent.isClickable || !parent.isLongClickable) continue
        val parentEntry = Entry(parent, entry.parents.dropLast(1))
        if (surface.children(parentEntry).any {
                it.node != node && it.node.isVisibleToUser &&
                    it.node.viewIdResourceName == "$MOMO:id/icon" && it.node.className == "android.widget.ImageView"
            }) return IdRead(candidates.singleOrNull(), candidates.size > 1)
    }
    return IdRead(null, false)
}


internal typealias ProfileOutcome = ProfileVisitTransaction.Outcome
internal typealias ProfileResult = ProfileVisitTransaction.Result

internal data class PersonalTab(val bounds: Rect?, val selected: Boolean)

private fun dynamicCount(label: String): Int? = Regex("""^动态\s*(\d*)$""").matchEntire(label)?.groupValues?.get(1)
        ?.let { if (it.isEmpty()) 0 else it.toIntOrNull() }

private fun Entry.tabParent(): Entry? {
    val index = parents.indexOfLast {
        it.className?.toString()?.endsWith("Tab") == true && it.visibleRegion()
    }
    if (index < 0) return null
    return Entry(parents[index], parents.take(index))
}

internal fun profileTabSelection(surface: ProfileSurface): Boolean? {
    val selected = surface.tabTitles?.firstOrNull { title ->
        title.node.isSelected || title.tabParent()?.node?.isSelected == true
    } ?: return null
    val label = selected.label()
    return when {
        label.startsWith("动态") -> true
        label in setOf("关于他", "关于她", "关于TA") -> false
        else -> null
    }
}

internal fun personalDynamicTab(surface: ProfileSurface): PersonalTab? {
    val title = surface.tabTitles?.firstOrNull { it.label().startsWith("动态") } ?: return null
    val tab = title.tabParent() ?: return null
    val bounds = tab.node.bounds.takeIf { surface.tree.usable(tab) }
    return PersonalTab(bounds, tab.node.isSelected || title.node.isSelected)
}

/** Profile visit after the parent has performed the entry action. */
interface ProfileVisitTransaction {
    enum class Outcome { CAPTURED, RETRYABLE, CONFLICT, MISSING, CANCELLED }
    enum class Status { COMPLETED, FAILED, UNKNOWN, CANCELLED }
    /** Reading completion does not imply a page return; returnFromProfile owns that action. */
    data class VisitResult(val status: Status, val reason: String? = null)
    data class Result(
        val outcome: Outcome,
        val contactId: String? = null
    )
    fun captureIdentity(): Result
    fun browsePersonalDynamics(threshold: Int?): VisitResult
    /** Status describes the physical return action; the caller owns destination recognition. */
    fun returnFromProfile(page: AccessibilityNodeInfo): Status
}

fun createProfileVisitTransaction(
    service: AccessibilityService,
    gestureTool: GestureApi,
    createDetail: () -> DynamicDetailTransaction,
    expectedId: String? = null
): ProfileVisitTransaction = ProfileTransaction(service, gestureTool, expectedId, createDetail)

/** Owns profile identity read, optional personal-feed child and physical return. */
internal class ProfileTransaction(
    private val service: AccessibilityService,
    private val gestureTool: GestureApi,
    private val expectedId: String? = null,
    private val createDetail: () -> DynamicDetailTransaction
) : ProfileVisitTransaction {

    private fun interrupted() = Thread.currentThread().isInterrupted

    private val roots = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
    private fun AccessibilityNodeInfo?.owned(): AccessibilityNodeInfo? = also { if (it != null) roots.add(it) }

    private inline fun <T : Any> readControl(
        onEnded: (String) -> Unit = {},
        read: (AccessibilityNodeInfo) -> T?
    ): Pair<AccessibilityNodeInfo, T>? {
        if (interrupted()) throw InterruptedException()
        run {
            val page = service.rootInActiveWindow.owned()
            if (page != null) {
                val otherApplication = page.packageName?.toString()?.let { it != MOMO } == true
                val usable = page.packageName?.toString() == MOMO
                if (usable) {
                    val value = read(page)
                    if (value != null) return page to value
                }
                val departed = otherApplication || (usable && selectedMainTab(page) != null)
                roots.remove(page)
                page.recycle()
                if (departed) {
                    report("PAGE_DEPARTED", "NORMAL")
                    onEnded("PAGE_DEPARTED")
                    return null
                }
            }
        }
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        report("CONTROL_UNAVAILABLE", "FAULT")
        onEnded("CONTROL_UNAVAILABLE")
        return null
    }

    private fun report(reason: String, nature: String, attributes: Map<String, String> = emptyMap()) {
        if (nature == "FAULT") RuntimeLog.fault("资料", "事务结果", reason)
        else RuntimeLog.normal("资料", "事务结果", if (attributes.isEmpty()) reason else "$reason; $attributes")
    }

    override fun captureIdentity(): ProfileResult = withRoots {
            val (current, initial) = readControl({ reason -> return@withRoots ProfileResult(if (reason == "CONTROL_UNAVAILABLE") ProfileOutcome.MISSING else ProfileOutcome.CANCELLED) }) { PageTree.read(it)?.let(::ProfileSurface)?.use { surface ->
                profileId(surface).takeIf { id -> id.value != null || id.conflict || surface.hasProfileTabs() }
            } }
                ?: return@withRoots ProfileResult(ProfileOutcome.CANCELLED)
            var found = initial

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
                    if (gestureTool.swipeUp(service, checkNotNull(current), viewport) != GestureStatus.COMPLETED) {
                        return@withRoots ProfileResult(ProfileOutcome.MISSING)
                    }
                    roots.remove(current)
                    current.recycle()
                    report("PROFILE_ID_SCROLL_COMPLETED", "NORMAL")
                    found = readControl({ reason -> return@withRoots ProfileResult(if (reason == "CONTROL_UNAVAILABLE") ProfileOutcome.MISSING else ProfileOutcome.CANCELLED) }) { PageTree.read(it)?.let(::ProfileSurface)?.use(::profileId)?.takeIf { id -> id.value != null || id.conflict } }?.second
                        ?: return@withRoots ProfileResult(ProfileOutcome.CANCELLED)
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
                    report("PROFILE_ID_CAPTURED", "NORMAL")
                if (identity.outcome == ProfileOutcome.CONFLICT) report("PROFILE_ID_CONFLICT", "FAULT")
                identity
    }

    override fun browsePersonalDynamics(threshold: Int?): ProfileVisitTransaction.VisitResult = withRoots {
        if (threshold == null) return@withRoots ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.COMPLETED)
        fun readLabel(root: AccessibilityNodeInfo): String? {
            val titles = root.findAccessibilityNodeInfosByViewId("$MOMO:id/tv_tab_title")
            try {
                val labels = titles.filter { node ->
                    node.packageName?.toString() == MOMO && node.windowId == root.windowId &&
                        node.kind("TextView") && node.isVisibleToUser && node.bounds.valid() && !node.protectedText()
                }.map { node ->
                    node.text?.toString()?.trim()?.takeIf { it.isNotBlank() }
                        ?: node.contentDescription?.toString()?.trim().orEmpty()
                }
                return labels.firstOrNull { it.startsWith("动态") }
                    ?: if (labels.any { it in setOf("关于他", "关于她", "关于TA") }) "" else null
            } finally { titles.forEach { if (it !== root) it.recycle() } }
        }
        var (page, label) = readControl({ reason ->
            return@withRoots ProfileVisitTransaction.VisitResult(
                if (reason == "CONTROL_UNAVAILABLE") ProfileVisitTransaction.Status.FAILED
                else ProfileVisitTransaction.Status.CANCELLED, reason)
        }, ::readLabel) ?: return@withRoots ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.CANCELLED)
        if (dynamicCount(label) == 0) {
            roots.remove(page)
            page.recycle()
            Thread.sleep(500L)
            val fresh = readControl({ reason ->
                return@withRoots ProfileVisitTransaction.VisitResult(
                    if (reason == "CONTROL_UNAVAILABLE") ProfileVisitTransaction.Status.FAILED
                    else ProfileVisitTransaction.Status.CANCELLED, reason)
            }, ::readLabel) ?: return@withRoots ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.CANCELLED)
            page = fresh.first
            label = fresh.second
        }
        val count = dynamicCount(label)
                report("PROFILE_DYNAMIC_COUNT", "NORMAL", attributes = mapOf("count" to (count?.toString() ?: "UNAVAILABLE"), "threshold" to threshold.toString()))
                if (count != null && count > threshold) {
                    roots.remove(page)
                    page.recycle()
                    return@withRoots PersonalDynamicTransaction(
                        service, gestureTool, count, createDetail
                    ).execute()
                } else {
                    report("PROFILE_DYNAMIC_SKIPPED", "NORMAL")
                }
                return@withRoots ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.COMPLETED)
    }

    private inline fun <T> withRoots(block: () -> T): T {
        try { return block() }
        finally { roots.forEach { it.recycle() }; roots.clear() }
    }

    override fun returnFromProfile(page: AccessibilityNodeInfo): ProfileVisitTransaction.Status {
        if (interrupted()) return ProfileVisitTransaction.Status.CANCELLED
        if (page.packageName?.toString() != MOMO) {
            report("PAGE_DEPARTED", "NORMAL")
            return ProfileVisitTransaction.Status.CANCELLED
        }
        val backTarget = PageTree.read(page)?.let(::ProfileSurface)?.use { surface ->
            val recognized = surface.hasProfileTabs()
            if (interrupted()) return ProfileVisitTransaction.Status.CANCELLED
            if (!recognized) {
                report("PROFILE_RETURN_SURFACE_UNCONFIRMED", "FAULT")
                return ProfileVisitTransaction.Status.UNKNOWN
            }
            surface.tree.find("iv_back")?.firstOrNull { surface.tree.usable(it) }?.node?.bounds
        } ?: run {
            if (interrupted()) return ProfileVisitTransaction.Status.CANCELLED
            report("PROFILE_RETURN_TARGET_UNCONFIRMED", "FAULT")
            return ProfileVisitTransaction.Status.FAILED
        }
        if (interrupted()) return ProfileVisitTransaction.Status.CANCELLED
        RuntimeLog.normal("资料", "返回目标", "返回控件已识别")
        val status = gestureTool.tap(service, page, backTarget, description = "资料返回")
        if (status != GestureStatus.COMPLETED) {
            if (interrupted()) return ProfileVisitTransaction.Status.CANCELLED
            report("PROFILE_RETURN_ACTION_${status.name}", "FAULT")
            return ProfileVisitTransaction.Status.FAILED
        }
        RuntimeLog.normal("资料", "事务结果", "PROFILE_RETURN_ACTION_COMPLETED")
        return ProfileVisitTransaction.Status.COMPLETED
    }
}
