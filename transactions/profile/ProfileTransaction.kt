package com.freedom.transactions.profile

import com.freedom.runtimelog.RuntimeLog


import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.os.Looper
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

internal fun profileShell(page: AccessibilityNodeInfo): ProfileSurface? =
    PageTree.read(page)?.let(::profileShell)

internal fun profileShell(page: AccessibilityNodeInfo, bounds: Rect): ProfileSurface? =
    profileShell(PageTree.read(page, bounds))

private fun profileShell(tree: PageTree): ProfileSurface? {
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

private fun dynamicCount(label: String): Int? =
    Regex("""^动态\s*(\d*)$""").matchEntire(label)?.groupValues?.get(1)
        ?.let { if (it.isEmpty()) 0 else it.toIntOrNull() }

internal data class PersonalTab(val bounds: Rect?, val selected: Boolean)

/** Read only the dynamic title needed by the count decision. */
@Suppress("DEPRECATION")
private fun personalDynamicCount(page: AccessibilityNodeInfo): Int? {
    val titles = page.findAccessibilityNodeInfosByViewId("$MOMO:id/tv_tab_title")
    try {
        for (title in titles) {
            if (!title.isVisibleToUser) continue
            val label = title.text?.toString()?.trim()
                ?: title.contentDescription?.toString()?.trim().orEmpty()
            val count = dynamicCount(label)
            if (count != null) return count
        }
        return null
    } finally { titles.forEach { it.recycle() } }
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

@Suppress("DEPRECATION")
internal fun personalDynamicTab(page: AccessibilityNodeInfo): PersonalTab? {
    val titles = page.findAccessibilityNodeInfosByViewId("$MOMO:id/tv_tab_title")
    try {
        for (title in titles) {
            if (!title.isVisibleToUser) continue
            val label = title.text?.toString()?.trim()
                ?: title.contentDescription?.toString()?.trim().orEmpty()
            if (dynamicCount(label) == null) continue
            val parent = title.parent
            try {
                val selected = title.isSelected || (parent?.className?.toString()?.endsWith("Tab") == true && parent.isSelected)
                return PersonalTab(title.bounds.takeIf { title.usable() }, selected)
            } finally { parent?.recycle() }
        }
        return null
    } finally { titles.forEach { it.recycle() } }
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
    fun enterProfile(page: AccessibilityNodeInfo? = null, target: Rect? = null): Boolean
    fun browsePersonalDynamics(threshold: Int?): VisitResult
    /** True means the physical return gesture completed; the caller owns destination recognition. */
    fun returnFromProfile(): Boolean
}

fun createProfileVisitTransaction(
    service: AccessibilityService,
    gestureTool: GestureApi,
    origin: (AccessibilityNodeInfo) -> Boolean,
    locate: (AccessibilityNodeInfo) -> Rect?,
    createDetail: ((AccessibilityNodeInfo, Rect) -> Boolean, (AccessibilityNodeInfo) -> List<Rect>?) -> DynamicDetailTransaction,
    currentChange: () -> Long,
    awaitChange: (Long, Long?) -> Boolean
): ProfileVisitTransaction = ProfileTransaction(service, gestureTool, origin, locate, createDetail = createDetail, currentChange = currentChange, awaitChange = awaitChange)

/** Direct parent chooses the exact origin and avatar; this child performs entry, identity read,
 * optional personal-feed child, and return to the same parent. No separate identity store. */
internal class ProfileTransaction(
    private val service: AccessibilityService,
    private val gestureTool: GestureApi,
    private val origin: (AccessibilityNodeInfo) -> Boolean,
    private val avatar: (AccessibilityNodeInfo) -> Rect?,
    private val expectedId: String? = null,
    private val createDetail: ((AccessibilityNodeInfo, Rect) -> Boolean, (AccessibilityNodeInfo) -> List<Rect>?) -> DynamicDetailTransaction,


    private val onCapturedIdentity: (String) -> Unit = {},
    private val currentChange: () -> Long,
    private val awaitChange: (Long, Long?) -> Boolean
) : ProfileVisitTransaction {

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

    private fun <T : Any> awaitControl(read: (AccessibilityNodeInfo) -> T?): Pair<AccessibilityNodeInfo, T> {
        while (!interrupted()) {
            val boundary = currentChange()
            val page = readRoot()
            if (page != null) {
                val value = read(page)
                if (value != null) return page to value
                roots.remove(page)
                page.recycle()
            }
            if (!awaitChange(boundary, null)) break
        }
        throw InterruptedException()
    }

    private fun report(reason: String, nature: String, attributes: Map<String, String> = emptyMap()) {
        if (nature == "FAULT") RuntimeLog.fault("资料", "事务结果", reason, service)
        else RuntimeLog.normal("资料", "事务结果", if (attributes.isEmpty()) reason else "$reason; $attributes")
    }

    override fun enterProfile(page: AccessibilityNodeInfo?, target: Rect?): Boolean = withRoots {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            report("PROFILE_WORKER_REQUIRED", "FAULT")
            return@withRoots false
        }
            val source = page ?: readRoot(accept = origin)
                ?: run {
                    report("PROFILE_SOURCE_UNAVAILABLE", "FAULT")
                    return@withRoots false
                }
            val entryTarget = target ?: avatar(source) ?: run {
                report("PROFILE_AVATAR_UNAVAILABLE", "FAULT")
                return@withRoots false
            }
            RuntimeLog.normal("资料", "入口目标", "头像入口已识别")
            if (gestureTool.tap(service, source, entryTarget) { fresh ->
                    avatar(fresh)
                } != GestureStatus.COMPLETED) {
                report("PROFILE_ENTRY_ACTION_UNCONFIRMED", "FAULT")
                return@withRoots false
            }
            report("PROFILE_ENTRY_ACTION_COMPLETED", "NORMAL")
            true
    }

    fun captureIdentity(): ProfileResult = withRoots {
            val (current, initial) = awaitControl { profileShell(it)?.use(::profileId) }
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
                    if (gestureTool.swipeUp(service, checkNotNull(current), viewport) { fresh ->
                        viewport.takeIf { profilePagePresent(fresh) }
                    } != GestureStatus.COMPLETED) {
                        report("PROFILE_ID_SCROLL_FAILED", "FAULT")
                        return@withRoots ProfileResult(ProfileOutcome.MISSING)
                    }
                    roots.remove(current)
                    current.recycle()
                    report("PROFILE_ID_SCROLL_COMPLETED", "NORMAL")
                    found = awaitControl { profileShell(it)?.use(::profileId)?.takeIf { id -> id.value != null || id.conflict } }.second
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
                identity.contactId?.let(onCapturedIdentity)
                if (identity.outcome == ProfileOutcome.CONFLICT) report("PROFILE_ID_CONFLICT", "FAULT")
                identity
    }

    override fun browsePersonalDynamics(threshold: Int?): ProfileVisitTransaction.VisitResult = withRoots {
        if (threshold == null) return@withRoots ProfileVisitTransaction.VisitResult(ProfileVisitTransaction.Status.COMPLETED, true)
                val (page, count) = awaitControl(::personalDynamicCount)
                report("PROFILE_DYNAMIC_COUNT", "NORMAL", attributes = mapOf("count" to (count?.toString() ?: "UNAVAILABLE"), "threshold" to threshold.toString()))
                if (count > threshold) {
                    val windowId = page.windowId
                    roots.remove(page)
                    page.recycle()
                    val receipt = PersonalDynamicTransaction(
                        service, gestureTool, count, windowId, { true }, createDetail,
                        currentChange = currentChange, awaitChange = awaitChange
                    ).execute()
                    when (receipt?.status) {
                        ProfileVisitTransaction.Status.COMPLETED, ProfileVisitTransaction.Status.CANCELLED ->
                            report("PROFILE_DYNAMIC_RESULT", "NORMAL", attributes = mapOf("visit_status" to receipt.status.name))
                        else -> report("PROFILE_DYNAMIC_RESULT_${receipt?.status?.name ?: "UNAVAILABLE"}", "FAULT")
                    }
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

    override fun returnFromProfile(): Boolean = withRoots {
        val (page, backTarget) = awaitControl { root -> profileShell(root)?.use { profileBackControl(it.tree) } }
        RuntimeLog.normal("资料", "返回目标", "返回控件已识别")
        if (gestureTool.tap(service, page, backTarget) { fresh ->
                profileShell(fresh)?.use { profileBackControl(it.tree) }
            } != GestureStatus.COMPLETED) {
            report("PROFILE_RETURN_ACTION_UNCONFIRMED", "FAULT")
            return@withRoots false
        }
        RuntimeLog.normal("资料", "事务结果", "PROFILE_RETURN_ACTION_COMPLETED")
        true
    }
}
