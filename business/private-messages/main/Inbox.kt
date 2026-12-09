package com.freedom.business.privatemessages

import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.runtime.api.PageSnapshot
import com.freedom.conversation.api.Badge
import com.freedom.conversation.api.Unread

private const val MOMO = "com.immomo.momo"

private fun NodeSnapshot.id(name: String) = viewId == "$MOMO:id/$name"

private fun NodeSnapshot.kind(name: String) = className?.substringAfterLast('.') == name

private fun NodeSnapshot.label() =
    (text?.takeIf { it.isNotBlank() } ?: contentDescription)
        ?.trim()
        ?.replace(Regex("\\s+"), " ")
        .orEmpty()

private fun ScreenBounds.valid() = right > left && bottom > top

private fun ScreenBounds.contains(b: ScreenBounds) =
    b.valid() &&
        b.left >= left &&
        b.top >= top &&
        b.right <= right &&
        b.bottom <= bottom

private fun ScreenBounds.intersects(b: ScreenBounds) =
    valid() &&
        b.valid() &&
        left < b.right &&
        right > b.left &&
        top < b.bottom &&
        bottom > b.top

private fun NodeSnapshot.visibleIn(b: ScreenBounds) =
    visibleToUser &&
        enabled &&
        !password &&
        !editable &&
        b.contains(bounds)

private val unknown = Badge(Unread.UNKNOWN)
private val read = Badge(Unread.READ, 0)
private val countLabel = Regex("^(?:(\\d{1,4})条?(?:未读(?:消息)?|新消息|新信息)|(?:未读(?:消息)?|新消息|新信息)(\\d{1,4}))$")
private val clock =
    Regex("^(?:\\d{1,2}:\\d{2}|(?:昨天|前天|周[一二三四五六日天])\\d{1,2}:\\d{2}|(?:昨天|前天)?\\d{1,2}月\\d{1,2}日?|\\d{1,2}-\\d{1,2}|\\d{1,4}分钟前|\\d{1,3}(?:小时|天)前)$")

// Distance is part of the owned preview, not a separate node.
private val distancePreview = Regex("^\\d+(?:\\.\\d+)?\\s*(?:km|m)\\s*·\\s*\\S")
private val sparkPrompt = Regex("^(?:今日互聊可点亮火花|火花快消失了，快来聊天点亮|火花熄灭，连续互聊\\d+天可重燃)$")

private fun badge(text: String?): Badge {
    val value = text.orEmpty().trim().replace(Regex("\\s+"), "")
    if (value.isEmpty() || value in setOf("已读", "无未读", "没有未读")) return read
    if (Regex("^[1-9]\\d*\\+$").matches(value)) return Badge(Unread.UNREAD)
    val exact = if (Regex("^\\d+$").matches(value)) value.toIntOrNull()
    else countLabel
        .matchEntire(value)
        ?.groupValues
        ?.drop(1)
        ?.firstOrNull { it.isNotEmpty() }
        ?.toIntOrNull()
    return when {
        exact == 0 -> read
        exact != null && exact > 0 -> Badge(Unread.UNREAD, exact)
        else -> unknown
    }
}

/** Local viewport hint only; never a platform identity or persistent contact key. */
internal data class RowHint(
    val name: String,
    val preview: String,
    val time: String
) {
    val nameKey = lookupKey(name)
    val rowKey = lookupKey(name, preview, time)
}

private fun lookupKey(vararg parts: String) =
    java.security.MessageDigest
        .getInstance("SHA-256")
        .digest(parts.joinToString("") { "${it.length}:$it" }.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

internal class InboxRow(
    val hint: RowHint,
    val bounds: ScreenBounds,
    val target: NodeSnapshot?,
    val full: Boolean,
    val fire: Boolean,
    val badge: Badge
)

internal class Inbox(
    val page: PageSnapshot,
    val list: NodeSnapshot,
    val rows: List<InboxRow>,
    val anonymous: Boolean,
    val scrollRegion: ScreenBounds?,
    val hasPrivateUnread: Boolean
) {
    val hasFullRow get() = rows.any { it.full }
    val bottom get() = list.canScrollForward == false
    val top get() = list.canScrollBackward == false
    val duplicates = rows.groupingBy { it.hint }.eachCount().filterValues { it > 1 }.keys
    // Direction uses visible unread evidence, not click eligibility or history coverage.
    val readBoundary get() = !hasPrivateUnread
    val position by lazy { rows.map { it.hint to it.bounds } }
    val signature by lazy {
        listOf(list.bounds, list.canScrollForward, list.canScrollBackward,
            anonymous, hasPrivateUnread, rows.map { listOf(it.hint, it.bounds, it.full, it.badge) })
    }

    companion object {
        private fun workspace(
            page: PageSnapshot,
            rejected: (String) -> Unit
        ): Pair<NodeSnapshot, List<Pair<NodeSnapshot, List<NodeSnapshot>>>>? {
            fun reject(reason: String): Nothing? {
                rejected(reason)
                return null
            }
            val w = page.window
            if (w.packageName != MOMO || !w.isActive || !w.bounds.valid()) return reject("INBOX_WINDOW_MISMATCH")
            if (page.partialReason != null) return reject("INBOX_PARTIAL_TREE")
            val entries = ArrayList<Pair<NodeSnapshot, List<NodeSnapshot>>>()

            fun walk(n: NodeSnapshot, parents: List<NodeSnapshot>): Boolean {
                if (n.truncated) return false
                if (n.password || n.editable) return true
                entries += n to parents
                return n.children.all { walk(it, parents + n) }
            }
            if (!walk(page.nodes, emptyList())) return reject("INBOX_TRUNCATED_TREE")

            val visible = entries.filter { it.first.visibleIn(w.bounds) }
            fun under(p: Pair<NodeSnapshot, List<NodeSnapshot>>, id: String) =
                p.second.any { it.id(id) }

            val list = visible.singleOrNull { p ->
                p.first.id("recyclerview") && p.first.kind("RecyclerView") &&
                    under(p, "pagertabcontent") && !under(p, "active_rv")
            }?.first ?: return reject("INBOX_LIST_STRUCTURE")

            // PP-DEV's three independent routes, using the actual Main snapshot hierarchy.
            // Rows and their actionability are deliberately not page-identity evidence.
            val top = visible.any { p ->
                p.first.id("tab_title") && p.first.kind("TextView") &&
                    p.first.selected && p.first.label() == "消息" && under(p, "tablayout_id")
            }
            val bottom = visible.any { (n, _) ->
                n.id("maintab_layout_chat") && n.selected && n.clickable
            }
            val search = visible.any { (n, _) ->
                n.id("session_global_search") && n.clickable && !n.bounds.intersects(list.bounds)
            }
            val contacts = visible.any { (n, _) ->
                n.id("action_jump_contact") && n.clickable && !n.bounds.intersects(list.bounds)
            }
            // Explicit greetings selection is negative evidence, not an absent message label.
            val otherTop = visible.any { p ->
                p.first.id("tab_title") && p.first.kind("TextView") && p.first.selected &&
                    p.first.label() in setOf("招呼", "收到的招呼") && under(p, "tablayout_id")
            }
            if (otherTop || !(top || bottom || (search && contacts))) return reject("INBOX_ANCHOR_STRUCTURE")
            return list to entries
        }

        fun matches(page: PageSnapshot, rejected: (String) -> Unit = {}): Boolean =
            workspace(page, rejected) != null

        fun read(page: PageSnapshot, rejected: (String) -> Unit = {}): Inbox? {
            val (list, entries) = workspace(page, rejected) ?: return null
            val rows = ArrayList<InboxRow>()
            val rowFailures = linkedSetOf<String>()
            var anonymous = false
            var hasPrivateUnread = false
            for (holder in list.children) {
                if (!holder.visibleToUser || !holder.bounds.intersects(list.bounds)) continue
                val fields = entries
                    .filter { it.first === holder || holder in it.second }
                    .filterNot { p -> p.second.dropWhile { it !== holder }.any { it.kind("RecyclerView") } }
                val item = fields.map { it.first }.filter { it.id("item_layout") }.singleOrNull()
                if (item == null) {
                    if (fields.none { it.first.id("active_rv") || it.first.id("notice_layout_content_root") }) {
                        anonymous = true
                        rowFailures += "ROW_ITEM"
                    }
                    continue
                }
                val inside = fields.filter { item in it.second }.map { it.first }

                fun field(id: String) = inside.filter { it.id(id) }.singleOrNull()
                val name = field("chatlist_item_tv_name")
                val preview = field("chatlist_item_tv_content")
                val timestamp = field("chatlist_item_tv_timestamp")
                if (name == null || !name.kind("TextView") ||
                    preview == null || !preview.kind("TextView")
                ) {
                    rowFailures += "ROW_NAME_PREVIEW_STRUCTURE"
                    anonymous = true
                    continue
                }
                val n = name.label()
                val p = preview.label()
                val t = timestamp?.label().orEmpty()
                val timeOk = timestamp != null &&
                    timestamp.kind("TextView") &&
                    clock.matches(t.replace(" ", "")) &&
                    timestamp.visibleIn(item.bounds)
                // The observed spark tag is an icon, background and numeric counter in
                // the same tag group. Known spark prompts also occur without that tag.
                val tag = field("tag_container")
                val fireOk = sparkPrompt.matches(p) ||
                    (tag != null && tag.kind("LinearLayout") && tag.visibleIn(item.bounds) &&
                        tag.children.any { group ->
                            group.kind("ViewGroup") &&
                                group.children.any { it.id("icon") && it.kind("ImageView") } &&
                                group.children.any { it.id("bg_view") && it.kind("View") } &&
                                group.children.any {
                                    it.id("text_content") && it.kind("TextView") &&
                                        it.label().toIntOrNull()?.let { count -> count > 0 } == true
                                }
                        })
                // One positive definition, shared by direction, selection and history.
                // Neither an avatar nor any of its interaction properties defines identity.
                if (n.isBlank() || p.isBlank() ||
                    !(distancePreview.containsMatchIn(p) && timeOk || fireOk)
                ) {
                    rowFailures += "ROW_PRIVATE_STRUCTURE"
                    // Unidentified rows never count as private unread or as proof of
                    // complete history coverage. Existing coverage remains conservative.
                    anonymous = true
                    continue
                }
                val badges = inside.filter { it.id("chatlist_item_tv_status_new") }
                    .map { it to badge(it.text) } +
                    inside.filter { it.id("chatlist_item_iv_status_point") }
                        .map { it to Badge(Unread.UNREAD) }
                fun markerKind(node: NodeSnapshot) =
                    if (node.id("chatlist_item_iv_status_point")) node.kind("ImageView")
                    else node.kind("TextView")
                if (badges.any { (node, state) ->
                        markerKind(node) && node.visibleToUser && node.enabled &&
                            !node.password && !node.editable && node.bounds.intersects(item.bounds) &&
                            node.bounds.intersects(list.bounds) && state.status == Unread.UNREAD
                    }
                ) hasPrivateUnread = true
                val full = item.visibleIn(list.bounds) &&
                    name.visibleIn(item.bounds) &&
                    preview.visibleIn(item.bounds)
                if (!full) rowFailures += "ROW_CLIPPED"
                val otherMarker = inside.any {
                    val id = it.viewId
                        .orEmpty()
                        .substringAfterLast('/')
                        .lowercase(java.util.Locale.ROOT)
                    !it.id("chatlist_item_tv_status_new") &&
                        !it.id("chatlist_item_iv_status_point") &&
                        listOf("unread", "msg_count", "message_count", "msg_badge", "message_badge", "new_msg", "new_message").any(id::contains)
                }
                val state = when {
                    otherMarker || badges.size > 1 -> unknown
                    badges.isEmpty() -> if (full) read else unknown
                    !markerKind(badges[0].first) || !badges[0].first.visibleIn(item.bounds) ||
                        !badges[0].first.visibleIn(list.bounds) -> unknown
                    // Keep incomplete rows UNKNOWN for selection and coverage, not direction.
                    !full && badges[0].first.text.isNullOrBlank() -> unknown
                    else -> badges[0].second
                }
                val target = if (!full) null else listOf(item, holder).firstOrNull {
                    it.clickable && it.visibleIn(list.bounds) && it.bounds.contains(item.bounds)
                }
                rows += InboxRow(RowHint(n, p, if (timeOk) t else "fire"), item.bounds, target, full, fireOk, state)
            }
            val blocked = entries
                .filter { p ->
                    p.first.visibleToUser &&
                        (
                            (list in p.second && (p.first.kind("RecyclerView") || p.first.id("notice_layout_content_root"))) ||
                                p.first.id("mf_view")
                        )
                }.map { it.first.bounds }
                .filter { it.intersects(list.bounds) }
            var regions = listOf(list.bounds)
            for (b in blocked) {
                regions = regions
                    .flatMap { a ->
                        if (!a.intersects(b)) listOf(a) else listOf(
                            ScreenBounds(a.left, a.top, a.right, minOf(a.bottom, b.top)),
                            ScreenBounds(a.left, maxOf(a.top, b.bottom), a.right, a.bottom),
                            ScreenBounds(a.left, a.top, minOf(a.right, b.left), a.bottom),
                            ScreenBounds(maxOf(a.left, b.right), a.top, a.right, a.bottom)
                        ).filter {
                            it.valid() &&
                                it.right - it.left >= (list.bounds.right - list.bounds.left) / 2 &&
                                it.bottom - it.top >= (list.bounds.bottom - list.bounds.top) / 4
                        }
                    }.distinct()
                    .take(64)
            }
            val region = regions.maxByOrNull { (it.right - it.left).toLong() * (it.bottom - it.top) }
            val inbox = Inbox(page, list, rows.sortedBy { it.bounds.top }, anonymous, region, hasPrivateUnread)
            if (!inbox.hasFullRow) rejected("INBOX_NO_FULL_ROW:" + rowFailures.ifEmpty { setOf("ROW_NOT_VISIBLE") }
                .take(3).joinToString("/"))
            return inbox
        }
    }
}
