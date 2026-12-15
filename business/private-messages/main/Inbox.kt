package com.freedom.business.privatemessages

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.freedom.transactions.conversation.ConversationEntry
import com.freedom.conversation.api.Badge
import com.freedom.conversation.api.Unread
import com.freedom.transactions.page.messageInboxWorkspace

private const val MOMO = "com.immomo.momo"

private fun AccessibilityNodeInfo.id(name: String) = viewIdResourceName == "$MOMO:id/$name"

private fun AccessibilityNodeInfo.kind(name: String) = className?.toString()?.substringAfterLast('.') == name

private fun AccessibilityNodeInfo.label() =
    (text?.toString()?.takeIf { it.isNotBlank() } ?: contentDescription?.toString())
        ?.trim()
        ?.replace(Regex("\\s+"), " ")
        .orEmpty()

private val AccessibilityNodeInfo.bounds: Rect get() = Rect().also { getBoundsInScreen(it) }
private fun AccessibilityNodeInfo.clickAction() = actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK }
private fun Rect.valid() = right > left && bottom > top

private fun Rect.intersects(b: Rect) =
    valid() &&
        b.valid() &&
        left < b.right &&
        right > b.left &&
        top < b.bottom &&
        bottom > b.top

private fun AccessibilityNodeInfo.visibleIn(b: Rect) =
    isVisibleToUser &&
        isEnabled &&
        !isPassword &&
        !isEditable &&
        bounds.valid() && b.contains(bounds)

private val unknown = Badge(Unread.UNKNOWN)
private val read = Badge(Unread.READ, 0)
private val countLabel = Regex("^(?:(\\d{1,4})条?(?:未读(?:消息)?|新消息|新信息)|(?:未读(?:消息)?|新消息|新信息)(\\d{1,4}))$")
private val clock =
    Regex("^(?:\\d{1,2}:\\d{2}|(?:昨天|前天|周[一二三四五六日天])\\d{1,2}:\\d{2}|(?:昨天|前天)?\\d{1,2}月\\d{1,2}日?|\\d{1,2}-\\d{1,2}|\\d{1,4}分钟前|\\d{1,3}(?:小时|天)前)$")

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
    val bounds: Rect,
    val target: Rect?,
    val full: Boolean,
    val fire: Boolean,
    val badge: Badge
)

internal class Inbox(
    val page: AccessibilityNodeInfo,
    val listBounds: Rect,
    val forward: Boolean,
    val backward: Boolean,
    val rows: List<InboxRow>,
    val anonymous: Boolean,
    val scrollRegion: Rect?,
    val hasPrivateUnread: Boolean
) {
    val hasFullRow get() = rows.any { it.full }
    val bottom get() = !forward
    val top get() = !backward
    val duplicates = rows.groupingBy { it.hint }.eachCount().filterValues { it > 1 }.keys
    fun uniqueNickname(nickname: String) = rows.count { it.hint.name == nickname } == 1
    // Direction uses visible unread evidence, not click eligibility or history coverage.
    val readBoundary get() = !hasPrivateUnread
    val position by lazy { rows.map { it.hint to it.bounds } }
    val signature by lazy {
        listOf(listBounds, forward, backward,
            anonymous, hasPrivateUnread, rows.map { listOf(it.hint, it.bounds, it.full, it.badge) })
    }

    companion object {
        fun matches(page: AccessibilityNodeInfo, rejected: (String) -> Unit = {}): Boolean =
            messageInboxWorkspace(page, requireRows = false, rejected = rejected) { _, _ -> true } == true

        fun read(page: AccessibilityNodeInfo, rejected: (String) -> Unit = {}): Inbox? =
            inspect(page, rejected) { inbox, _ -> inbox }

        /** Copy only the selected row/avatar before the workspace releases its nodes. */
        @Suppress("DEPRECATION")
        fun selection(page: AccessibilityNodeInfo, choose: (Inbox) -> InboxRow?): ConversationEntry.Selection? =
            inspect(page, {}) { inbox, native ->
                val row = choose(inbox) ?: return@inspect null
                val pair = native[row] ?: return@inspect null
                val region = row.target ?: return@inspect null
                ConversationEntry.Selection(AccessibilityNodeInfo.obtain(pair.first),
                    pair.second?.let { AccessibilityNodeInfo.obtain(it) }, Rect(region))
            }

        private fun <T> inspect(page: AccessibilityNodeInfo, rejected: (String) -> Unit,
                                consume: (Inbox, Map<InboxRow, Pair<AccessibilityNodeInfo, AccessibilityNodeInfo?>>) -> T): T? =
            messageInboxWorkspace(page, rejected = rejected) { list, entries ->
            val rows = ArrayList<InboxRow>()
            val native = HashMap<InboxRow, Pair<AccessibilityNodeInfo, AccessibilityNodeInfo?>>()
            val holders = entries.filter { it.second.lastOrNull() == list }.map { it.first }
            var anonymous = holders.size != list.childCount
            var hasPrivateUnread = false
            for (holder in holders) {
                if (!holder.isVisibleToUser || !holder.bounds.intersects(list.bounds)) continue
                val fields = entries
                    .filter { it.first == holder || holder in it.second }
                    .filterNot { p -> p.second.dropWhile { it != holder }.any { it.kind("RecyclerView") } }
                val item = fields.map { it.first }.filter { it.id("item_layout") }.singleOrNull()
                if (item == null) {
                    if (fields.none { it.first.id("active_rv") || it.first.id("notice_layout_content_root") }) {
                        anonymous = true
                    }
                    continue
                }
                val inside = fields.filter { item in it.second }.map { it.first }

                fun field(id: String) = inside.filter { it.id(id) }.singleOrNull()
                val avatar = field("chatlist_item_iv_face")
                val nonUser = avatar != null && avatar.kind("FrameLayout") &&
                    !avatar.isClickable && avatar.isFocusable == false && avatar.clickAction() == false
                val badges = inside.filter { it.id("chatlist_item_tv_status_new") }
                    .map { it to badge(it.text?.toString()) } +
                    inside.filter { it.id("chatlist_item_iv_status_point") }
                        .map { it to Badge(Unread.UNREAD) }
                fun markerKind(node: AccessibilityNodeInfo) =
                    if (node.id("chatlist_item_iv_status_point")) node.kind("ImageView")
                    else node.kind("TextView")
                // Inspect the existing owned badge before checking click eligibility.
                // Known system rows do not participate; incomplete rows can still show unread.
                if (!nonUser && badges.any { (node, state) ->
                        markerKind(node) && node.isVisibleToUser && node.isEnabled &&
                            !node.isPassword && !node.isEditable && node.bounds.intersects(item.bounds) &&
                            node.bounds.intersects(list.bounds) && state.status == Unread.UNREAD
                    }
                ) hasPrivateUnread = true
                val name = field("chatlist_item_tv_name")
                val preview = field("chatlist_item_tv_content")
                val timestamp = field("chatlist_item_tv_timestamp")
                val fire = field("session_fire")
                if (avatar == null || !avatar.kind("FrameLayout")) {
                    anonymous = true
                    continue
                }
                // Definitive non-user interaction structure; never filter a nickname or preview.
                if (nonUser && avatar.visibleIn(item.bounds)) continue
                if (!avatar.isClickable ||
                    avatar.isFocusable != true ||
                    avatar.clickAction() != true
                ) {
                    anonymous = true
                    continue
                }
                if (name == null ||
                    !name.kind("TextView") ||
                    preview == null ||
                    !preview.kind("TextView")
                ) {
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
                val fireOk = fire != null && fire.visibleIn(item.bounds)
                if (n.isBlank() || p.isBlank() || (!timeOk && !fireOk)) {
                    anonymous = true
                    continue
                }
                val full = item.visibleIn(list.bounds) &&
                    avatar.visibleIn(item.bounds) &&
                    name.visibleIn(item.bounds) &&
                    preview.visibleIn(item.bounds) &&
                    (timeOk || fireOk)
                val state = when {
                    badges.size > 1 -> unknown
                    badges.isEmpty() -> if (full) read else unknown
                    !markerKind(badges[0].first) || !badges[0].first.visibleIn(item.bounds) ||
                        !badges[0].first.visibleIn(list.bounds) -> unknown
                    // Keep incomplete rows UNKNOWN for selection and coverage, not direction.
                    !full && badges[0].first.text.isNullOrBlank() -> unknown
                    else -> badges[0].second
                }
                val row = InboxRow(
                    RowHint(n, p, if (timeOk) t else "fire"), item.bounds, item.bounds.takeIf { full }, full, fireOk, state
                )
                rows += row
                if (full) native[row] = item to avatar
            }
            val blocked = entries
                .filter { p ->
                    p.first.isVisibleToUser &&
                        (
                            (list in p.second && (p.first.kind("RecyclerView") || p.first.id("notice_layout_content_root"))) ||
                                p.first.id("mf_view")
                        )
                }.map { it.first.bounds }
                .filter { it.intersects(list.bounds) }
            // mf_view may be a sibling overlay outside the returned list subtree.
            // Query only this original obstruction and release the acquired references.
            val floating = page.findAccessibilityNodeInfosByViewId("$MOMO:id/mf_view")
            val floatingBounds = try {
                if (floating.any { it.packageName?.toString() != MOMO || it.windowId != page.windowId })
                    return@messageInboxWorkspace consume(Inbox(page, list.bounds,
                        list.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD },
                        list.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD },
                        rows.sortedBy { it.bounds.top }, anonymous, null, hasPrivateUnread), native)
                floating.filter { it.isVisibleToUser && it.bounds.intersects(list.bounds) }.map { it.bounds }
            } finally { floating.forEach { if (it !== page) it.recycle() } }
            var regions = listOf(list.bounds)
            for (b in (blocked + floatingBounds).distinct()) {
                regions = regions
                    .flatMap { a ->
                        if (!a.intersects(b)) listOf(a) else listOf(
                            Rect(a.left, a.top, a.right, minOf(a.bottom, b.top)),
                            Rect(a.left, maxOf(a.top, b.bottom), a.right, a.bottom),
                            Rect(a.left, a.top, minOf(a.right, b.left), a.bottom),
                            Rect(maxOf(a.left, b.right), a.top, a.right, a.bottom)
                        ).filter {
                            it.valid() &&
                                it.right - it.left >= (list.bounds.right - list.bounds.left) / 2 &&
                                it.bottom - it.top >= (list.bounds.bottom - list.bounds.top) / 4
                        }
                    }.distinct()
                    .take(64)
            }
            val region = regions.maxByOrNull { (it.right - it.left).toLong() * (it.bottom - it.top) }
            val forward = list.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD }
            val backward = list.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD }
            val inbox = Inbox(page, list.bounds, forward, backward, rows.sortedBy { it.bounds.top }, anonymous, region, hasPrivateUnread)
            consume(inbox, native)
        }
    }
}
