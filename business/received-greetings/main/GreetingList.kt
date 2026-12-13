package com.freedom.business.receivedgreetings

import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.NodeSnapshot.FieldRead
import com.freedom.accessibility.api.ReadRejection
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.conversation.api.Badge
import com.freedom.conversation.api.Unread
import com.freedom.runtime.api.PageSnapshot

private const val MOMO = "com.immomo.momo"
private fun NodeSnapshot.id(id: String) = viewId == "$MOMO:id/$id"
private fun NodeSnapshot.kind(kind: String) = className?.substringAfterLast('.') == kind
private fun NodeSnapshot.label() = text?.trim()?.takeIf { it.isNotEmpty() }
    ?: contentDescription?.trim().orEmpty()
private fun ScreenBounds.valid() = left < right && top < bottom
private fun ScreenBounds.contains(b: ScreenBounds) = valid() && b.valid() &&
    left <= b.left && top <= b.top && right >= b.right && bottom >= b.bottom
private fun ScreenBounds.overlaps(b: ScreenBounds) = valid() && b.valid() &&
    left < b.right && b.left < right && top < b.bottom && b.top < bottom
private fun NodeSnapshot.visibleIn(bounds: ScreenBounds) =
    visibleToUser && !password && !editable && bounds.contains(this.bounds)
private fun NodeSnapshot.usable(bounds: ScreenBounds) = enabled && visibleIn(bounds)
private fun NodeSnapshot.nodes(): Sequence<NodeSnapshot> = sequence {
    yield(this@nodes)
    children.forEach { yieldAll(it.nodes()) }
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
    val bounds: ScreenBounds,
    val target: NodeSnapshot?,
    val targetRegion: ScreenBounds?,
    val badge: Badge,
    val age: Int?,
    val facts: GreetingFacts
) {
    val nameKey = greetingKey(name)
    val rowKey = greetingKey(name, preview, greetingTime)

    fun rejection(settings: GreetingSettings): String? = when {
        target == null || targetRegion == null -> "ROW_INCOMPLETE"
        badge.status != Unread.UNREAD -> "NOT_CONFIRMED_UNREAD"
        name.length > 256 || (badge.count == null && preview.isBlank()) -> "ROW_EVIDENCE_UNAVAILABLE"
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

/** Read-only evidence. A single non-scrollable observation is not completion proof. */
internal class GreetingList(
    val list: NodeSnapshot,
    val rows: List<GreetingRow>,
    val back: NodeSnapshot?,
    val scrollRegion: ScreenBounds?,
    val forward: Boolean?,
    val backward: Boolean?,
    val loading: Boolean,
    val unresolvedRows: Boolean
) {
    val position = rows.map { it.rowKey to it.bounds }
    val signature = listOf(list.bounds, forward, backward, loading, unresolvedRows,
        list.children.filter { it.visibleToUser }.map { it.bounds }, rows.map { it.rowKey to it.badge })

    companion object {
        private fun workspace(
            page: PageSnapshot,
            onExcluded: () -> Unit = {}
        ): Pair<NodeSnapshot, NodeSnapshot>? {
            val window = page.window
            if (!window.isActive || window.packageName != MOMO || !window.bounds.valid()) return null
            val nodes = page.nodes.nodes().toList()
            if (page.partialReason != null) {
                if (page.partialReason != ReadRejection.BUDGET_FIELD || page.sampledRevisionsUnchanged != true ||
                    page.nodes.subtreeStructureComplete != true || nodes.any {
                        it.childGaps.isNotEmpty() || it.viewIdRead != FieldRead.COMPLETE
                    } || nodes.none { it.classNameRead == FieldRead.TRUNCATED ||
                        it.textRead == FieldRead.TRUNCATED || it.contentDescriptionRead == FieldRead.TRUNCATED }
                ) return null
            } else if (nodes.any { it.truncated }) return null
            // The covered raw search may exclude the required list structure.
            // Missing title, disabled list and uncertain candidate are not exclusion.
            val listIds = nodes.filter { it.id("listview") }
            if (listIds.none { it.kind("RecyclerView") } &&
                (page.partialReason == null || listIds.all { it.classNameRead == FieldRead.COMPLETE })
            ) {
                onExcluded()
                return null
            }
            val bar = nodes.singleOrNull { it.id("appbar_id") && it.usable(window.bounds) } ?: return null
            if (page.partialReason != null && (bar.nodes().any {
                    it.id("toolbar_id") && it.usable(bar.bounds) && it.classNameRead != FieldRead.COMPLETE
                } || listIds.any { it.usable(window.bounds) && it.classNameRead != FieldRead.COMPLETE })
            ) return null
            val toolbar = bar.nodes().singleOrNull { it.id("toolbar_id") && it.kind("ViewGroup") &&
                it.usable(bar.bounds) } ?: return null
            if (page.partialReason != null && toolbar.nodes().any {
                    it.visibleIn(toolbar.bounds) && it.classNameRead != FieldRead.COMPLETE
                }) return null
            val titles = toolbar.nodes().filter { it.kind("TextView") && it.visibleIn(toolbar.bounds) }.toList()
            if (page.partialReason != null && titles.any {
                    it.textRead != FieldRead.COMPLETE || it.contentDescriptionRead != FieldRead.COMPLETE
                }) return null
            if (titles.count { title.matches(it.label()) } != 1) return null
            val list = listIds.singleOrNull { it.kind("RecyclerView") &&
                it.usable(window.bounds) && it.bounds.top >= toolbar.bounds.bottom } ?: return null
            return list to toolbar
        }

        fun matches(page: PageSnapshot): Boolean = workspace(page) != null

        fun excludes(page: PageSnapshot): Boolean {
            var excluded = false
            workspace(page) { excluded = true }
            return excluded
        }

        private fun back(toolbar: NodeSnapshot) = toolbar.children.singleOrNull {
            it.kind("ImageButton") && it.clickable && it.usable(toolbar.bounds) &&
                it.bounds.right <= toolbar.bounds.left + (toolbar.bounds.right - toolbar.bounds.left) / 3
        }

        fun backControl(page: PageSnapshot): ScreenBounds? = workspace(page)?.second?.let(::back)?.bounds

        fun read(page: PageSnapshot): GreetingList? {
            val (list, toolbar) = workspace(page) ?: return null
            // All list types can affect nested-list, holder or loading detection.
            // Text is consumed only by named row fields and potential age labels.
            if (page.partialReason != null) {
                val nodes = list.nodes().toList()
                if (nodes.any { it.classNameRead != FieldRead.COMPLETE }) return null
                fun unknownLabel(node: NodeSnapshot) = node.textRead != FieldRead.COMPLETE ||
                    node.contentDescriptionRead != FieldRead.COMPLETE
                if (nodes.any {
                        (it.id("userlist_item_tv_name") || it.id("hilist_tv_msgcontent") ||
                            it.id("hilist_tv_distance") || it.id("hi_message_timestamp") ||
                            it.id("hilist_tv_red")) && unknownLabel(it)
                    } || nodes.filter { it.id("view_badge") }.any { badge ->
                        badge.nodes().any { it.kind("TextView") && unknownLabel(it) }
                    }) return null
            }
            val back = back(toolbar)
            val rows = list.children.mapNotNull { holder ->
                if (!holder.kind("ViewGroup") || !holder.clickable || !holder.visibleToUser ||
                    !holder.bounds.overlaps(list.bounds)) return@mapNotNull null
                // Do not enter nested recommendation/card lists.
                val fields = holder.nodes().toList()
                if (fields.any { it.kind("RecyclerView") }) return@mapNotNull null
                fun field(id: String) = fields.singleOrNull { it.id(id) }
                val profile = field("profile_container")?.takeIf { it.kind("LinearLayout") }
                    ?: return@mapNotNull null
                val avatar = field("userlist_item_iv_face")?.takeIf { it.kind("FrameLayout") && it.clickable }
                    ?: return@mapNotNull null
                val name = profile.nodes().singleOrNull { it.id("userlist_item_tv_name") && it.kind("TextView") }
                    ?: return@mapNotNull null
                val message = field("hi_message_msg_container")?.takeIf { it.kind("LinearLayout") }
                    ?: return@mapNotNull null
                val preview = message.nodes().singleOrNull { it.id("hilist_tv_msgcontent") && it.kind("TextView") }
                    ?: return@mapNotNull null
                val time = message.nodes().singleOrNull { it.id("hilist_tv_distance") && it.kind("TextView") }
                    ?: return@mapNotNull null
                val timestamp = field("hi_message_timestamp")?.takeIf { it.kind("TextView") }
                val badgeRoot = profile.nodes().singleOrNull { it.id("view_badge") && it.kind("LinearLayout") }
                val age = badgeRoot?.nodes()?.filter { it.kind("TextView") && it.usable(holder.bounds) &&
                    it.label().matches(Regex("""^\d{1,3}$""")) }?.mapNotNull { it.label().toIntOrNull() }
                    ?.filter { it in 1..120 }?.toList()?.singleOrNull()
                val markers = message.nodes().filter { it.id("hilist_tv_red") }.toList()
                val full = holder.usable(list.bounds) && listOf(avatar, name, message, preview, time)
                    .all { it.usable(holder.bounds) && it.usable(list.bounds) } && name.label().isNotBlank()
                val marker = markers.singleOrNull()
                val badge = when {
                    !full -> Badge(Unread.UNKNOWN)
                    markers.isEmpty() -> Badge(Unread.READ, 0)
                    marker == null || !marker.usable(message.bounds) -> Badge(Unread.UNKNOWN)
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
                    holder.takeIf { full }, preview.bounds.takeIf { full && !preview.clickable &&
                        preview.nodes().none { it.clickable || it.longClickable || it.editable || it.password } }, badge, age,
                    GreetingFacts.read(timestamp?.takeIf { it.usable(holder.bounds) }?.label().orEmpty()))
            }.sortedBy { it.bounds.top }
            val visibleHolders = list.children.filter { it.visibleToUser && it.bounds.overlaps(list.bounds) }
            val recommendationBottom = visibleHolders.filter { holder ->
                holder.nodes().any { it.id("card_list") && it.kind("RecyclerView") && it.visibleToUser }
            }.maxOfOrNull { it.bounds.bottom } ?: list.bounds.top
            val scroll = ScreenBounds(list.bounds.left, maxOf(list.bounds.top, recommendationBottom),
                list.bounds.right, list.bounds.bottom).takeIf {
                list.scrollable && it.valid() && it.bottom - it.top >= (list.bounds.bottom - list.bounds.top) / 4
            }
            val loading = list.nodes().any { it.kind("ProgressBar") && it.visibleToUser && it.bounds.overlaps(list.bounds) }
            val unresolved = visibleHolders.any { holder ->
                holder.nodes().any { it.id("profile_container") || it.id("hilist_tv_red") } &&
                    rows.none { it.bounds == holder.bounds && it.target != null && it.badge.status != Unread.UNKNOWN }
            }
            return GreetingList(list, rows, back, scroll,
                list.canScrollForward, list.canScrollBackward, loading, unresolved)
        }
    }
}
