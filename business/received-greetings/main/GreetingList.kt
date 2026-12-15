package com.freedom.business.receivedgreetings

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.transactions.conversation.ConversationEntry
import com.freedom.conversation.api.Badge
import com.freedom.conversation.api.Unread

private const val MOMO = "com.immomo.momo"
private fun AccessibilityNodeInfo.id(id: String) = viewIdResourceName == "$MOMO:id/$id"
private fun AccessibilityNodeInfo.kind(kind: String) = className?.toString()?.substringAfterLast('.') == kind
private fun AccessibilityNodeInfo.label() = text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
    ?: contentDescription?.toString()?.trim().orEmpty()
private fun Rect.valid() = left < right && top < bottom
private fun Rect.overlaps(b: Rect) = valid() && b.valid() &&
    left < b.right && b.left < right && top < b.bottom && b.top < bottom
private fun AccessibilityNodeInfo.visibleIn(bounds: Rect) =
    isVisibleToUser && !isPassword && !isEditable && this.bounds.valid() && bounds.contains(this.bounds)
private fun AccessibilityNodeInfo.usable(bounds: Rect) = isEnabled && visibleIn(bounds)
private val AccessibilityNodeInfo.bounds: Rect get() = Rect().also { getBoundsInScreen(it) }
private fun AccessibilityNodeInfo.protected() = isPassword || isEditable ||
    className?.toString() == "android.widget.EditText" ||
    actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT }
private fun AccessibilityNodeInfo.labelAvailable() = !protected() &&
    (text?.length ?: 0) <= 4096 && (contentDescription?.length ?: 0) <= 4096

/** Scoped reads only. Each native reference acquired here ends with this parser invocation. */
@Suppress("DEPRECATION")
private class GreetingRead(private val root: AccessibilityNodeInfo) : AutoCloseable {
    class Unavailable : RuntimeException()
    private val owned = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<AccessibilityNodeInfo, Boolean>())
    private fun accept(node: AccessibilityNodeInfo): AccessibilityNodeInfo {
        if (node !== root) owned.add(node)
        if (node.packageName?.toString() != MOMO || node.windowId != root.windowId) throw Unavailable()
        return node
    }
    fun find(scope: AccessibilityNodeInfo, id: String): List<AccessibilityNodeInfo> {
        val found = scope.findAccessibilityNodeInfosByViewId("$MOMO:id/$id")
        found.forEach { if (it !== root) owned.add(it) }
        return found.map(::accept)
    }
    fun children(node: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
        if (node.childCount > 5000) throw Unavailable()
        return (0 until node.childCount).map { accept(node.getChild(it) ?: throw Unavailable()) }
    }
    fun walk(scope: AccessibilityNodeInfo, descend: (AccessibilityNodeInfo) -> Boolean = { true }): Sequence<AccessibilityNodeInfo> {
        var count = 0
        fun visit(node: AccessibilityNodeInfo, depth: Int): Sequence<AccessibilityNodeInfo> = sequence {
            if (depth >= 64 || ++count > 5000) throw Unavailable()
            yield(node)
            if (!node.protected() && descend(node)) for (child in children(node)) yieldAll(visit(child, depth + 1))
        }
        return visit(scope, 0)
    }
    override fun close() { owned.forEach { it.recycle() } }
}
private val title = Regex("""^收到的招呼(?:\s*[（(]\d+\+?[）)])?$""")
private val distance = Regex("""^(\d+(?:\.\d+)?)\s*km$""", RegexOption.IGNORE_CASE)
private val activity = Regex("""^(\d+)\s*(分钟|小时|天)前$""")

internal data class GreetingFacts(val distanceKm: Double?, val activeMinutes: Long?) {
    companion object {
        fun read(text: String): GreetingFacts {
            val parts = text.split('·').map(String::trim)
            val km = parts.mapNotNull {
                distance.matchEntire(it)?.groupValues?.get(1)?.toDoubleOrNull()?.takeIf(Double::isFinite)
            }.singleOrNull()
            val minutes = parts.mapNotNull { part ->
                if (part in setOf("在线", "刚刚在线")) 0L else {
                    val match = activity.matchEntire(part) ?: return@mapNotNull null
                    val n = match.groupValues[1].toLongOrNull() ?: return@mapNotNull null
                    val unit = when (match.groupValues[2]) {
                        "小时" -> 60L
                        "天" -> 1440L
                        else -> 1L
                    }
                    n.takeIf { it <= Long.MAX_VALUE / unit }?.times(unit)
                }
            }.singleOrNull()
            return GreetingFacts(km, minutes)
        }
    }
}

private fun greetingKey(vararg parts: String) = java.security.MessageDigest.getInstance("SHA-256")
    .digest(parts.joinToString("") { "${it.length}:$it" }.toByteArray(Charsets.UTF_8))
    .joinToString("") { "%02x".format(it) }

/** Same-holder temporary evidence; none of these fields is a platform identity. */
internal data class GreetingRow(
    val name: String,
    val preview: String,
    val greetingTime: String,
    val bounds: Rect,
    val target: Rect?,
    val targetRegion: Rect?,
    val badge: Badge,
    val age: Int?,
    val facts: GreetingFacts
) {
    val nameKey = greetingKey(name)
    val rowKey = greetingKey(name, preview, greetingTime)

    fun rejection(settings: GreetingSettings): String? = when {
        target == null || targetRegion == null -> "ROW_INCOMPLETE"
        badge.status != Unread.UNREAD -> "NOT_CONFIRMED_UNREAD"
        name.length > 256 -> "ROW_EVIDENCE_UNAVAILABLE"
        settings.activeMinutes > 0 && facts.activeMinutes == null -> "ACTIVE_UNKNOWN"
        settings.activeMinutes > 0 && facts.activeMinutes!! > settings.activeMinutes -> "ACTIVE_OUTSIDE"
        settings.maxDistanceKm > 0 && facts.distanceKm == null -> "DISTANCE_UNKNOWN"
        settings.maxDistanceKm > 0 && facts.distanceKm!! > settings.maxDistanceKm -> "DISTANCE_OUTSIDE"
        (settings.minAge > 0 || settings.maxAge > 0) && age == null -> "AGE_UNKNOWN"
        settings.minAge > 0 && age!! < settings.minAge -> "AGE_BELOW"
        settings.maxAge > 0 && age!! > settings.maxAge -> "AGE_ABOVE"
        else -> null
    }
}

/** Read-only list evidence; actual scroll capability is distinct from a gesture result. */
internal class GreetingList(
    val rows: List<GreetingRow>,
    val scrollRegion: Rect?,
    val forward: Boolean?,
    val backward: Boolean?,
    val loading: Boolean,
    val unresolvedRows: Boolean
) {
    val position = rows.map { it.rowKey to it.bounds }

    companion object {
        @Suppress("DEPRECATION")
        private fun <T> workspace(page: AccessibilityNodeInfo, onExcluded: () -> Unit = {},
                                  consume: (GreetingRead, AccessibilityNodeInfo, AccessibilityNodeInfo) -> T): T? {
            if (page.packageName?.toString() != MOMO) return null
            val window = page.window ?: return null
            val bounds = try {
                if (!window.isActive || window.id != page.windowId) return null
                Rect().also { window.getBoundsInScreen(it) }.takeIf { it.valid() } ?: return null
            } finally { window.recycle() }
            return try {
                GreetingRead(page).use { read ->
                    val listIds = read.find(page, "listview")
                    if (listIds.none { it.kind("RecyclerView") }) {
                        onExcluded()
                        return@use null
                    }
                    val bar = read.find(page, "appbar_id").singleOrNull { it.usable(bounds) } ?: return@use null
                    val toolbar = read.find(bar, "toolbar_id").singleOrNull {
                        it.kind("ViewGroup") && it.usable(bar.bounds)
                    } ?: return@use null
                    val titles = read.walk(toolbar).filter { it.kind("TextView") && it.visibleIn(toolbar.bounds) }.toList()
                    if (titles.any { !it.labelAvailable() } || titles.count { title.matches(it.label()) } != 1)
                        return@use null
                    val list = listIds.singleOrNull {
                        it.kind("RecyclerView") && it.usable(bounds) && it.bounds.top >= toolbar.bounds.bottom
                    } ?: return@use null
                    consume(read, list, toolbar)
                }
            } catch (_: GreetingRead.Unavailable) { null }
        }

        fun matches(page: AccessibilityNodeInfo): Boolean = workspace(page) { _, _, _ -> true } == true
        fun excludes(page: AccessibilityNodeInfo): Boolean {
            var excluded = false
            workspace(page, { excluded = true }) { _, _, _ -> true }
            return excluded
        }

        fun backControl(page: AccessibilityNodeInfo): Rect? = workspace(page) { read, _, toolbar ->
            read.children(toolbar).singleOrNull {
                it.kind("ImageButton") && it.usable(toolbar.bounds) &&
                    it.bounds.right <= toolbar.bounds.left + toolbar.bounds.width() / 3
            }?.bounds
        }

        fun read(page: AccessibilityNodeInfo): GreetingList? = inspect(page) { result, _ -> result }

        @Suppress("DEPRECATION")
        fun selection(page: AccessibilityNodeInfo, choose: (GreetingList) -> GreetingRow?): ConversationEntry.Selection? =
            inspect(page) { result, native ->
                val row = choose(result) ?: return@inspect null
                val target = native[row] ?: return@inspect null
                val region = row.targetRegion ?: return@inspect null
                ConversationEntry.Selection(AccessibilityNodeInfo.obtain(target), region = Rect(region))
            }

        private fun <T> inspect(page: AccessibilityNodeInfo,
                                consume: (GreetingList, Map<GreetingRow, AccessibilityNodeInfo>) -> T): T? =
            workspace(page) { read, list, _ ->
            val native = java.util.IdentityHashMap<GreetingRow, AccessibilityNodeInfo>()
            val holders = read.children(list)
            val rows = holders.mapNotNull { holder ->
                if (!holder.kind("ViewGroup") || !holder.isVisibleToUser ||
                    !holder.bounds.overlaps(list.bounds)) return@mapNotNull null
                // Do not enter nested recommendation/card lists.
                val fields = read.walk(holder) { !it.kind("RecyclerView") }.toList()
                if (fields.any { it.kind("RecyclerView") }) return@mapNotNull null
                fun field(id: String) = fields.singleOrNull { it.id(id) }
                val profile = field("profile_container")?.takeIf { it.kind("LinearLayout") }
                    ?: return@mapNotNull null
                val avatar = field("userlist_item_iv_face")?.takeIf { it.kind("FrameLayout") }
                    ?: return@mapNotNull null
                val name = read.walk(profile).singleOrNull { it.id("userlist_item_tv_name") && it.kind("TextView") }
                    ?: return@mapNotNull null
                val message = field("hi_message_msg_container")?.takeIf { it.kind("LinearLayout") }
                    ?: return@mapNotNull null
                val preview = read.walk(message).singleOrNull { it.id("hilist_tv_msgcontent") && it.kind("TextView") }
                    ?: return@mapNotNull null
                val time = read.walk(message).singleOrNull { it.id("hilist_tv_distance") && it.kind("TextView") }
                    ?: return@mapNotNull null
                val timestamp = field("hi_message_timestamp")?.takeIf { it.kind("TextView") }
                val badgeRoot = read.walk(profile).singleOrNull { it.id("view_badge") && it.kind("LinearLayout") }
                if (listOfNotNull(name, preview, time, timestamp).any { !it.labelAvailable() }) return@mapNotNull null
                val ageLabels = badgeRoot?.let { read.walk(it).filter { n ->
                    n.kind("TextView") && n.usable(holder.bounds)
                }.toList() }.orEmpty()
                val age = if (ageLabels.any { !it.labelAvailable() }) null else ageLabels
                    .mapNotNull { it.label().takeIf { label -> label.matches(Regex("""^\d{1,3}$""")) }?.toIntOrNull() }
                    .filter { it in 1..120 }.singleOrNull()
                val markers = read.walk(message).filter { it.id("hilist_tv_red") }.toList()
                val full = holder.usable(list.bounds) && listOf(avatar, name, message, preview, time)
                    .all { it.usable(holder.bounds) && it.usable(list.bounds) } && name.label().isNotBlank()
                val marker = markers.singleOrNull()
                val badge = when {
                    !full -> Badge(Unread.UNKNOWN)
                    markers.isEmpty() -> Badge(Unread.READ, 0)
                    marker == null || !marker.usable(message.bounds) || !marker.labelAvailable() -> Badge(Unread.UNKNOWN)
                    marker.kind("ImageView") && marker.label().isBlank() -> Badge(Unread.UNREAD)
                    marker.kind("ImageView") || marker.kind("TextView") -> {
                        val raw = marker.label()
                        val exact = raw.toIntOrNull()
                        when {
                            raw.matches(Regex("""^[1-9]\d*\+$""")) -> Badge(Unread.UNREAD)
                            exact != null && exact > 0 -> Badge(Unread.UNREAD, exact)
                            exact == 0 -> Badge(Unread.READ, 0)
                            else -> Badge(Unread.UNKNOWN)
                        }
                    }
                    else -> Badge(Unread.UNKNOWN)
                }
                GreetingRow(name.label(), preview.label(), time.label(), holder.bounds,
                    holder.bounds.takeIf { full }, preview.bounds.takeIf { full && !preview.isClickable &&
                        read.walk(preview).none { it.isClickable || it.isLongClickable || it.isEditable || it.isPassword } }, badge, age,
                    GreetingFacts.read(timestamp?.takeIf { it.usable(holder.bounds) }?.label().orEmpty())).also {
                    if (full) native[it] = holder
                }
            }.sortedBy { it.bounds.top }
            val visibleHolders = holders.filter { it.isVisibleToUser && it.bounds.overlaps(list.bounds) }
            val recommendationBottom = visibleHolders.filter { holder ->
                read.walk(holder) { !it.kind("RecyclerView") }.any { it.id("card_list") && it.kind("RecyclerView") && it.isVisibleToUser }
            }.maxOfOrNull { it.bounds.bottom } ?: list.bounds.top
            val scroll = Rect(list.bounds.left, maxOf(list.bounds.top, recommendationBottom),
                list.bounds.right, list.bounds.bottom).takeIf {
                it.valid() && it.bottom - it.top >= (list.bounds.bottom - list.bounds.top) / 4
            }
            val loading = read.walk(list) { it == list || !it.kind("RecyclerView") }.any { it.kind("ProgressBar") && it.isVisibleToUser && it.bounds.overlaps(list.bounds) }
            val unresolved = visibleHolders.any { holder ->
                read.walk(holder) { !it.kind("RecyclerView") }.any { it.id("profile_container") || it.id("hilist_tv_red") } &&
                    rows.none { it.bounds == holder.bounds && it.target != null && it.badge.status != Unread.UNKNOWN }
            }
            val result = GreetingList(rows, scroll,
                list.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD },
                list.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD }, loading, unresolved)
            consume(result, native)
        }
    }
}
