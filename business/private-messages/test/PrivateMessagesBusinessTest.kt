package com.freedom.business.privatemessages

import com.freedom.accessibility.api.*
import com.freedom.conversation.api.VisitCheckpoint
import com.freedom.conversation.api.Badge
import com.freedom.conversation.api.Unread
import com.freedom.core.accessibility.gesture.VerticalSwipeDirection
import com.freedom.gesture.api.GestureStatus
import com.freedom.runtime.api.*
import org.junit.Assert.*
import org.junit.Test

class PrivateMessagesBusinessTest {
    private val screen = ScreenBounds(0, 0, 400, 800)
    private val viewport = ScreenBounds(0, 100, 400, 750)
    private fun node(id: String, kind: String, b: ScreenBounds = screen, text: String? = null,
                     click: Boolean = false, children: List<NodeSnapshot> = emptyList(),
                     focus: Boolean? = null, action: Boolean? = null, visible: Boolean = true,
                     forward: Boolean? = null, backward: Boolean? = null, truncated: Boolean = false,
                     selected: Boolean = false) =
        NodeSnapshot("android.widget.$kind", if (id.isBlank()) null else "com.immomo.momo:id/$id",
            text, null, b, visible, click, children, truncated, enabled = true,
            scrollable = forward == true || backward == true, canScrollForward = forward,
            canScrollBackward = backward, focusable = focus, hasClickAction = action, selected = selected)
    private fun row(y: Int, name: String = "联系人", preview: String = "消息", count: String? = "1",
                    fire: Boolean = false, user: Boolean = true, badgeVisible: Boolean = true,
                    timestamp: Boolean = !fire, truncated: Boolean = false,
                    bounds: ScreenBounds = ScreenBounds(0, y, 400, y + 65),
                    avatar: Boolean = true, avatarClickable: Boolean = true,
                    rowClickable: Boolean = true, sparkText: Boolean = false): NodeSnapshot {
        fun field(id: String, text: String, x: Int, top: Int) =
            node(id, "TextView", ScreenBounds(x, y + top, x + 70, y + top + 20), text)
        val content = when {
            sparkText -> "火花快消失了，快来聊天点亮"
            user && !fire -> "0.52km·$preview"
            else -> preview
        }
        val fields = mutableListOf(
            field("chatlist_item_tv_name", name, 60, 5),
            field("chatlist_item_tv_content", content, 60, 35))
        if (avatar) fields += node("chatlist_item_iv_face", "FrameLayout",
            ScreenBounds(5, y + 5, 55, y + 55),
            click = avatarClickable, focus = avatarClickable, action = avatarClickable)
        if (timestamp) fields += field("chatlist_item_tv_timestamp", "12:00", 290, 5)
        if (fire) {
            val tagBounds = ScreenBounds(200, y + 5, 255, y + 30)
            fields += node("tag_container", "LinearLayout", tagBounds, children = listOf(
                node("", "ViewGroup", tagBounds, children = listOf(
                    node("icon", "ImageView", tagBounds),
                    node("bg_view", "View", tagBounds),
                    node("text_content", "TextView", tagBounds, "2")
                ))
            ))
        }
        if (count != null) fields += node("chatlist_item_tv_status_new", "TextView",
            ScreenBounds(350, y + 5, 380, y + 25), count, visible = badgeVisible)
        return node("item_layout", "FrameLayout", bounds, click = rowClickable, children = fields, truncated = truncated)
    }
    private fun page(vararg rows: NodeSnapshot, version: Long = 1, time: Long = 1000,
                     forward: Boolean? = true, backward: Boolean? = true,
                     search: Boolean = true, partial: Boolean = false,
                     overlay: NodeSnapshot? = null, flat: Boolean = false,
                     top: String? = null, bottom: Boolean = false): PageSnapshot {
        val list = node("recyclerview", "RecyclerView", viewport, children = rows.toList(),
            forward = forward, backward = backward)
        val inner = node("session_list_inner_container", "FrameLayout", children = listOf(list))
        val container = node("session_list_page_layout", "FrameLayout", children = listOf(inner))
        val pager = node("pagertabcontent", "ViewPager", children = listOf(if (flat) list else container))
        val actions = if (search) listOf(
            node("session_global_search", "FrameLayout", ScreenBounds(10, 10, 290, 65), click = true),
            node("action_jump_contact", "FrameLayout", ScreenBounds(310, 10, 390, 65), click = true)
        ) else emptyList()
        val toolbar = node("toolbar_id", "FrameLayout", children = actions)
        val bar = node("appbar_id", "FrameLayout", children = listOf(toolbar))
        val tabs = top?.let {
            node("tablayout_id", "FrameLayout", children = listOf(
                node("tab_title", "TextView", ScreenBounds(10, 10, 80, 65), it, selected = true)
            ))
        }
        val bottomTab = if (bottom) node("maintab_layout_chat", "FrameLayout",
            ScreenBounds(160, 750, 240, 800), click = true, selected = true) else null
        val header = if (flat) actions else listOf(bar)
        return PageSnapshot(version, RuntimeGeneration(1), 1, 1,
            WindowSnapshot(1, "com.immomo.momo", 1, screen, true, true), time,
            node("", "FrameLayout", children = header + listOfNotNull(tabs, pager, bottomTab, overlay)), version,
            if (partial) ReadRejection.BUDGET_EXCEEDED else null)
    }
    private fun inbox(vararg rows: NodeSnapshot, version: Long = 1, time: Long = 1000,
                      forward: Boolean? = true, backward: Boolean? = true) =
        checkNotNull(Inbox.read(page(*rows, version = version, time = time, forward = forward, backward = backward)))

    @Test fun admissionUsesIndependentWorkspaceFingerprintsNotRowCompleteness() {
        val real = row(200, "订阅内容", "新成就：火花熄灭")
        val system = row(300, "系统", user = false)
        val result = checkNotNull(Inbox.read(page(real, system)))
        assertTrue(result.hasFullRow)
        assertEquals(1, result.rows.size)
        assertEquals("订阅内容", result.rows.single().hint.name)
        assertFalse(checkNotNull(Inbox.read(page(system))).hasFullRow)
        assertTrue(Inbox.matches(page(system)))
        assertTrue(Inbox.matches(page(flat = true)))
        assertTrue(Inbox.matches(page(real, flat = true, search = false, top = "消息")))
        assertTrue(Inbox.matches(page(real, flat = true, search = false, bottom = true)))
        assertTrue(Inbox.matches(page(real, flat = true)))
        assertFalse(Inbox.matches(page(real, flat = true, top = "招呼", bottom = true)))
        assertFalse(Inbox.matches(page(real, flat = true, search = false)))
        assertFalse(Inbox.matches(page(real, flat = true).let { original ->
            original.copy(nodes = node("", "FrameLayout", children =
                original.nodes.children.filterNot { it.viewId == "com.immomo.momo:id/pagertabcontent" }))
        }))
        assertNull(Inbox.read(page(real, search = false)))
        assertNull(Inbox.read(page(real, partial = true)))
    }
    @Test fun admissionRejectionExplainsActualStructureWithoutRelaxingRules() {
        fun rejection(snapshot: PageSnapshot): String? {
            var code: String? = null
            Inbox.read(snapshot) { code = it }
            return code
        }
        assertEquals("INBOX_ANCHOR_STRUCTURE", rejection(page(row(200), search = false)))
        assertEquals("INBOX_PARTIAL_TREE", rejection(page(row(200), partial = true)))
        assertEquals("INBOX_NO_FULL_ROW:ROW_PRIVATE_STRUCTURE", rejection(page(row(200, user = false))))
        assertEquals("INBOX_NO_FULL_ROW:ROW_PRIVATE_STRUCTURE", rejection(page(row(200, timestamp = false))))
        assertEquals("INBOX_NO_FULL_ROW:ROW_CLIPPED", rejection(page(row(710))))
        assertNull(rejection(page(row(200))))
    }

    @Test fun ordinaryRowsUseDistanceTimeOrSparkNotAvatarProperties() {
        val ordinary = row(120, "订阅内容", avatar = false)
        val inertAvatar = row(190, "普通用户", avatarClickable = false)
        val sparkTag = row(260, "火花用户", fire = true, avatar = false)
        val sparkPrompt = row(330, "火花提醒", sparkText = true, avatar = false)
        val subscription = row(400, "订阅内容", "系统通知", user = false, count = "5")
        val greetings = row(470, "收到的招呼", "有45个新招呼", user = false,
            timestamp = false, count = "45")
        val arbitraryFireText = row(540, "系统", "新成就：火花熄灭", user = false)
        val mixed = inbox(ordinary, inertAvatar, sparkTag, sparkPrompt, subscription, greetings, arbitraryFireText)
        assertEquals(listOf("订阅内容", "普通用户", "火花用户", "火花提醒"), mixed.rows.map { it.hint.name })
        assertTrue(mixed.rows.all { it.full && it.target != null && it.badge.status == Unread.UNREAD })
        assertTrue(mixed.hasPrivateUnread)
        val nonPrivate = inbox(subscription, greetings, arbitraryFireText)
        assertTrue(nonPrivate.rows.isEmpty())
        assertTrue(nonPrivate.readBoundary)
        assertTrue(nonPrivate.anonymous)
        assertEquals(VerticalSwipeDirection.DOWN, (Traversal().next(nonPrivate) as Decision.Scroll).direction)
    }

    @Test fun completeLargeInboxIsNotTruncatedAgainByTheBusiness() {
        val original = page(row(200, count = "2"))
        val root = node("", "FrameLayout", children = original.nodes.children +
            List(1200) { node("", "View", visible = false) })
        val expanded = original.copy(nodes = root)
        val inbox = checkNotNull(Inbox.read(expanded))
        assertTrue(inbox.hasFullRow)
        assertEquals(Badge(Unread.UNREAD, 2), inbox.rows.single().badge)
        assertNull(Inbox.read(expanded.copy(partialReason = ReadRejection.BUDGET_NODES)))
    }

    @Test fun unreadCountUsesOwnedBadgeAndFireCannotCreateUnread() {
        fun state(row: NodeSnapshot) = inbox(row).rows.single().badge
        assertEquals(Badge(Unread.UNREAD, 2), state(row(200, count = "2", fire = true)))
        assertEquals(Badge(Unread.UNREAD), state(row(200, count = "99+")))
        assertEquals(Badge(Unread.READ, 0), state(row(200, count = "0")))
        assertEquals(Badge(Unread.READ, 0), state(row(200, count = "")))
        assertEquals(Badge(Unread.READ, 0), state(row(200, count = null, fire = true)))
        assertEquals(Badge(Unread.UNKNOWN), state(row(200, count = "异常")))
        assertEquals(Badge(Unread.UNKNOWN), state(row(200, count = "1", badgeVisible = false)))
    }
    @Test fun completedRoundWaitsForChangedRowsOrBoundedRecheck() {
        val read = row(200, count = null)
        val completed = CompletedInbox(inbox(read, time = 1000))
        assertFalse(completed.shouldRescan(inbox(read, version = 2, time = 1600)))
        assertFalse(completed.shouldRescan(inbox(read, version = 3, time = 30_999)))
        assertTrue(completed.shouldRescan(inbox(read, version = 4, time = 31_000)))
        assertTrue(completed.shouldRescan(inbox(row(200, count = "1"), version = 2, time = 1600)))
        val newRun = page(read, time = 1600).copy(generation = RuntimeGeneration(2))
        assertTrue(completed.shouldRescan(checkNotNull(Inbox.read(newRun))))
    }

    @Test fun readBoundaryImmediatelyReversesEvenAtStartup() {
        val read = row(200, count = null)
        val initial = inbox(read)
        assertTrue(initial.readBoundary)
        assertEquals(VerticalSwipeDirection.DOWN, (Traversal().next(initial) as Decision.Scroll).direction)
        val traversal = Traversal()
        assertEquals(VerticalSwipeDirection.UP, (traversal.next(inbox(row(200))) as Decision.Scroll).direction)
        assertEquals(VerticalSwipeDirection.DOWN,
            (traversal.next(inbox(read, version = 2, time = 1010)) as Decision.Scroll).direction)
        assertNull(Inbox.read(page(read, partial = true)))
        assertNull(Inbox.read(page(row(200, count = null, truncated = true))))
    }
    @Test fun unreadDirectionUsesPositiveTypeButNotActionability() {
        val read = row(200, "同名", count = null)
        val duplicate = row(300, "同名", count = null)
        val malformed = row(400, count = "异常", timestamp = false)
        val complete = inbox(read, duplicate, malformed)
        assertTrue(complete.anonymous)
        assertFalse(complete.duplicates.isEmpty())
        assertTrue(complete.readBoundary)
        assertEquals(VerticalSwipeDirection.DOWN, (Traversal().next(complete) as Decision.Scroll).direction)

        val missingTime = inbox(row(400, count = "2", timestamp = false))
        assertTrue(missingTime.rows.isEmpty())
        assertFalse(missingTime.hasPrivateUnread)
        assertTrue(missingTime.anonymous)
        assertEquals(VerticalSwipeDirection.DOWN, (Traversal().next(missingTime) as Decision.Scroll).direction)
        val nonActionable = inbox(row(200, rowClickable = false, avatar = false))
        assertTrue(nonActionable.hasPrivateUnread)
        assertNull(nonActionable.rows.single().target)
        assertEquals(VerticalSwipeDirection.UP, (Traversal().next(nonActionable) as Decision.Scroll).direction)
        val unknown = inbox(row(200, count = "异常"))
        assertEquals(Unread.UNKNOWN, unknown.rows.single().badge.status)
        assertTrue(unknown.readBoundary)
        assertEquals(VerticalSwipeDirection.DOWN, (Traversal().next(unknown) as Decision.Scroll).direction)
    }
    @Test fun upperClippedRowDoesNotBlockBoundaryAndIsProcessedWhenExposed() {
        val traversal = Traversal()
        val upper = row(80, "上缘", count = null)
        val read = row(200, "完整已读", count = null)
        val first = inbox(upper, read)
        val clipped = first.rows.first()
        assertFalse(clipped.full)
        assertNull(clipped.target)
        assertEquals(Unread.UNKNOWN, clipped.badge.status)
        assertTrue(first.readBoundary)
        assertEquals(VerticalSwipeDirection.DOWN, (traversal.next(first) as Decision.Scroll).direction)
        val exposed = traversal.next(inbox(row(200, "上缘", count = "2"),
            row(300, "完整已读", count = null), version = 2, time = 1010)) as Decision.Select
        assertEquals("上缘", exposed.row.hint.name)
        assertEquals(Badge(Unread.UNREAD, 2), exposed.row.badge)

        val knownUnread = inbox(row(95, "上缘未读", count = "2"), read)
        assertEquals(Badge(Unread.UNREAD, 2), knownUnread.rows.first().badge)
        assertFalse(knownUnread.readBoundary)
        assertEquals(VerticalSwipeDirection.UP, (Traversal().next(knownUnread) as Decision.Scroll).direction)
        assertTrue(inbox(upper).readBoundary)
        val sevenPixels = row(35, "裁切", count = null,
            bounds = ScreenBounds(0, 100, 400, 107))
        val clamped = inbox(sevenPixels, read)
        assertTrue(clamped.anonymous)
        assertTrue(clamped.readBoundary)
        assertEquals(VerticalSwipeDirection.DOWN, (Traversal().next(clamped) as Decision.Scroll).direction)
    }

    @Test fun lowerClippedRowUsesOnlyVisibleUnreadEvidenceForDirection() {
        val read = row(200, "完整已读", count = null)
        val unknownBottom = row(710, "下缘", count = null)
        val first = inbox(read, unknownBottom)
        assertTrue(first.readBoundary)
        assertEquals(Unread.UNKNOWN, first.rows.last().badge.status)
        assertNull(first.rows.last().target)
        assertEquals(VerticalSwipeDirection.DOWN, (Traversal().next(first) as Decision.Scroll).direction)
        val explicitUnread = inbox(read, row(710, "下缘", count = "3"))
        assertEquals(Badge(Unread.UNREAD, 3), explicitUnread.rows.last().badge)
        assertFalse(explicitUnread.readBoundary)
        assertNull(explicitUnread.rows.last().target)
        assertEquals(VerticalSwipeDirection.UP, (Traversal().next(explicitUnread) as Decision.Scroll).direction)
        val hiddenBadge = inbox(read, row(710, "下缘", count = "3", badgeVisible = false))
        assertTrue(hiddenBadge.readBoundary)
        assertEquals(Unread.UNKNOWN, hiddenBadge.rows.last().badge.status)
        val explicitRead = inbox(read, row(710, "下缘", count = "0"))
        assertEquals(Badge(Unread.READ, 0), explicitRead.rows.last().badge)
        assertFalse(explicitRead.rows.last().full)
        assertNull(explicitRead.rows.last().target)
        assertTrue(explicitRead.readBoundary)
        assertEquals(VerticalSwipeDirection.DOWN, (Traversal().next(explicitRead) as Decision.Scroll).direction)
    }

    @Test fun directionEvidenceNeverProvesHistoricalCoverage() {
        val traversal = Traversal()
        val read = row(200, "完整已读", count = null)
        val clipped = row(710, "下缘已读", count = "0")
        val missing = RowHint("未找到联系人", "旧消息", "11:00")
        val history = listOf(VisitCheckpoint("private-messages", "com.immomo.momo", "missing",
            missing.nameKey, missing.rowKey, 1))
        fun view(version: Long) = inbox(read, clipped, version = version, time = 1000 + (version - 1) * 600,
            forward = false, backward = false)
        assertTrue(view(1).readBoundary)
        assertTrue(traversal.next(view(1), history) is Decision.Wait)
        assertTrue(traversal.next(view(2), history) is Decision.Wait)
        val exhausted = traversal.next(view(3), history) as Decision.HistoryExhausted
        assertTrue(exhausted.absent.isEmpty())
        assertTrue(traversal.deferred)
    }

    @Test fun physicalBottomFallsBackAndSelectsBottommostUnreadBeforeTop() {
        val t = Traversal()
        val upper = row(200, "上")
        val lower = row(300, "下")
        assertTrue(t.next(inbox(upper, lower, forward = false)) is Decision.Wait)
        val lowerSelected = t.next(inbox(upper, lower, version = 2, time = 1600, forward = false)) as Decision.Select
        assertEquals("下", lowerSelected.row.hint.name)
        assertTrue(t.next(inbox(upper, lower, version = 3, time = 2200, forward = false)) is Decision.Wait)
        assertTrue(t.returned(lowerSelected.row.hint))
        val upperSelected = t.next(inbox(upper, lower, version = 4, time = 2800, forward = false)) as Decision.Select
        assertEquals("上", upperSelected.row.hint.name)
    }
    @Test fun sameNicknameDifferentRowsAreNotCollapsedAndAmbiguityIsNotCompletion() {
        val t = Traversal()
        val a = row(200, "同名", "甲")
        val b = row(300, "同名", "乙")
        t.next(inbox(a, b, forward = false))
        val s = t.next(inbox(a, b, forward = false, version = 2, time = 1600)) as Decision.Select
        assertEquals("0.52km·乙", s.row.hint.preview)
        val ambiguous = Traversal()
        val identical = row(300, "同名", "甲")
        ambiguous.next(inbox(a, identical, forward = false, backward = false))
        assertTrue(ambiguous.next(inbox(a, identical, forward = false, backward = false, version = 2, time = 1600)) is Decision.Wait)
        assertEquals(Decision.Done, ambiguous.next(inbox(a, identical, forward = false, backward = false, version = 3, time = 2200)))
        assertTrue(ambiguous.deferred)
    }
    @Test fun topRequiresIndependentEvidenceAndUnresolvedRowsBlockCompletion() {
        val t = Traversal()
        val r = row(200, count = null)
        assertTrue(t.next(inbox(r, forward = false, backward = false)) is Decision.Wait)
        assertTrue(t.next(inbox(r, forward = false, backward = false, version = 1, time = 1600)) is Decision.Wait)
        assertTrue(t.next(inbox(r, forward = false, backward = false, version = 2, time = 1200)) is Decision.Wait)
        assertEquals(Decision.Done, t.next(inbox(r, forward = false, backward = false, version = 3, time = 1600)))
        val bad = Traversal()
        val u = row(200, count = "异常")
        assertTrue(bad.next(inbox(u, forward = false, backward = false)) is Decision.Wait)
        assertEquals(Decision.Done, bad.next(inbox(u, forward = false, backward = false, version = 2, time = 1600)))
        assertTrue(bad.deferred)
        assertFalse(t.deferred)
    }
    @Test fun historyStartsOnlyAfterOrdinaryTopAndCanSelectAnAlreadyReadVisit() {
        val t = Traversal()
        val r = row(200, "历史", count = null)
        val hint = inbox(r).rows.single().hint
        val visit = VisitCheckpoint("private-messages", "com.immomo.momo", "history",
            hint.nameKey, hint.rowKey, 2, "12345678")
        val records = listOf(visit)
        assertTrue(t.next(inbox(r, forward = false, backward = false), records) is Decision.Wait)
        val selected = t.next(inbox(r, forward = false, backward = false, version = 2, time = 1600), records) as Decision.Select
        assertTrue(selected.historical)
        assertEquals(visit, selected.visit)
        assertEquals(Unread.READ, selected.row.badge.status)
        assertTrue(t.returned(hint))
        assertEquals(Decision.Done, t.next(inbox(r, version = 4, time = 2800), records))
    }

    @Test fun completeHistorySearchClearsAbsentVisitLocatorsAndRetainsAmbiguousRecords() {
        val r = row(200, "在场", count = null)
        val hint = inbox(r).rows.single().hint
        val absent = RowHint("不在场", "旧消息", "11:00")
        val weak = VisitCheckpoint("private-messages", "com.immomo.momo", "weak",
            absent.nameKey, absent.rowKey, 1)
        val bound = weak.copy(taskId = "bound", contactId = "12345678")
        val possible = weak.copy(taskId = "possible", nameKey = hint.nameKey)
        val records = listOf(weak, bound, possible)
        val t = Traversal()
        assertTrue(t.next(inbox(r, forward = false, backward = false), records) is Decision.Wait)
        assertTrue(t.next(inbox(r, forward = false, backward = false, version = 2, time = 1600), records) is Decision.Wait)
        val exhausted = t.next(inbox(r, forward = false, backward = false, version = 3, time = 2200), records) as Decision.HistoryExhausted
        assertEquals(listOf(weak, bound), exhausted.absent)
    }

    @Test fun localUnavailableRowsDoNotBlockOtherRowsOrNextViewport() {
        val t = Traversal()
        val valid = row(200, "可处理")
        val capped = row(300, "未知数量", count = "99+")
        val malformed = row(400, "缺组件", timestamp = false)
        t.next(inbox(valid, capped, malformed, forward = false))
        val unknownCount = t.next(inbox(valid, capped, malformed, forward = false, version = 2, time = 1600)) as Decision.Select
        assertEquals("未知数量", unknownCount.row.hint.name)
        assertEquals(Badge(Unread.UNREAD), unknownCount.row.badge)
        // A failed detail range proof is local; the parent still processes the other row.
        t.defer()
        assertTrue(t.returned(unknownCount.row.hint))
        val selected = t.next(inbox(valid, capped, malformed, forward = false, version = 3, time = 2200)) as Decision.Select
        assertEquals("可处理", selected.row.hint.name)
        assertTrue(t.returned(selected.row.hint))
        assertEquals(VerticalSwipeDirection.DOWN,
            (t.next(inbox(valid, capped, malformed, forward = false, version = 4, time = 2800)) as Decision.Scroll).direction)
        assertTrue(t.deferred)
        val next = t.next(inbox(row(200, "下一屏"), version = 5, time = 3400)) as Decision.Select
        assertEquals("下一屏", next.row.hint.name)
    }

    @Test fun ownedRedPointAndLargeCountAreUnreadWithoutASelectionCapacityGate() {
        val dot = row(200, count = null).let { original ->
            node("item_layout", "FrameLayout", original.bounds, click = true,
                children = original.children + node("chatlist_item_iv_status_point", "ImageView",
                    ScreenBounds(350, 205, 380, 225)))
        }
        val visible = inbox(dot, forward = false)
        assertEquals(Badge(Unread.UNREAD), visible.rows.single().badge)
        assertFalse(visible.readBoundary)
        val t = Traversal()
        t.next(visible)
        val selected = t.next(inbox(dot, forward = false, version = 2, time = 1600)) as Decision.Select
        assertNull(selected.row.badge.count)
        val large = Traversal()
        val many = row(200, count = "49")
        large.next(inbox(many, forward = false))
        val selectedMany = large.next(inbox(many, forward = false, version = 2, time = 1600)) as Decision.Select
        assertEquals(Badge(Unread.UNREAD, 49), selectedMany.row.badge)
    }

    @Test fun emptyOrSystemOnlyViewportCanContinueButCannotClearHistoryWithoutCoverage() {
        val t = Traversal()
        val empty = inbox()
        assertTrue(empty.readBoundary)
        assertEquals(VerticalSwipeDirection.DOWN, (t.next(empty) as Decision.Scroll).direction)
        val system = inbox(row(200, user = false, count = "10"))
        assertTrue(system.readBoundary)
        assertEquals(VerticalSwipeDirection.DOWN, (Traversal().next(system) as Decision.Scroll).direction)
        val mixed = inbox(row(200, count = null), row(300, user = false, count = "10"))
        assertTrue(mixed.readBoundary)
        assertEquals(VerticalSwipeDirection.DOWN, (Traversal().next(mixed) as Decision.Scroll).direction)
        val unread = inbox(row(200, count = "1"), row(300, user = false, count = "10"))
        assertFalse(unread.readBoundary)
        assertEquals(VerticalSwipeDirection.UP, (Traversal().next(unread) as Decision.Scroll).direction)
        val r = row(200, count = null)
        val h = inbox(r).rows.single().hint
        val missing = VisitCheckpoint("private-messages", "com.immomo.momo", "missing", h.nameKey, h.rowKey, 1)
        val history = listOf(missing)
        assertTrue(t.next(inbox(forward = false, backward = false, version = 2, time = 1600), history) is Decision.Wait)
        assertTrue(t.next(inbox(forward = false, backward = false, version = 3, time = 2200), history) is Decision.Wait)
        val end = t.next(inbox(forward = false, backward = false, version = 4, time = 2800), history) as Decision.HistoryExhausted
        assertTrue(end.absent.isEmpty())
        assertTrue(t.deferred)
    }

    @Test fun coverageCapacityDoesNotFreezeTraversalOrRetireAbsentVisit() {
        val t = Traversal()
        val read = row(200, count = null)
        val base = inbox(read, forward = false, backward = false)
        val sample = base.rows.single()
        val history = listOf(VisitCheckpoint("private-messages", "com.immomo.momo", "missing",
            RowHint("不存在", "旧", "11:00").nameKey, sample.hint.rowKey, 1))
        val many = List(4097) { index ->
            InboxRow(RowHint("联系人$index", "消息", "12:00"), sample.bounds, sample.target, true, false, Badge(Unread.READ, 0))
        }
        fun view(version: Long) = Inbox(base.page.copy(version = version, capturedAtMillis = version * 600),
            base.list, many, false, base.scrollRegion, false)
        assertTrue(t.next(view(1), history) is Decision.Wait)
        assertTrue(t.next(view(2), history) is Decision.Wait)
        val end = t.next(view(3), history) as Decision.HistoryExhausted
        assertTrue(end.absent.isEmpty())
        assertTrue(t.deferred)
    }

    @Test fun drainedUnknownScrollUsesFreshEvidenceWithoutBlindReplay() {
        val first = inbox(row(200), version = 1, time = 1000)
        val pending = PrivateMessagesBusiness.Pending(1, "scroll", first.position, VerticalSwipeDirection.UP)
        pending.status = GestureStatus.UNKNOWN
        assertTrue(pending.check(first) is Decision.Wait)
        assertTrue(pending.check(inbox(row(200), version = 2, time = 1600)) is Decision.Wait)
        assertTrue(pending.check(inbox(row(200), version = 2, time = 2400)) is Decision.Wait)
        assertEquals(Decision.Deferred("SCROLL_NO_PROGRESS"),
            pending.check(inbox(row(200), version = 3, time = 2400)))
        assertNull(pending.check(inbox(row(200, "已变化"), version = 4, time = 3000)))
        assertNull(pending.check(inbox(row(200), version = 4, time = 3000, forward = false)))
    }

    @Test fun listScrollRegionExcludesLiveFloatingControl() {
        val overlay = node("mf_view", "FrameLayout", ScreenBounds(0, 600, 400, 720))
        val i = checkNotNull(Inbox.read(page(row(200), overlay = overlay)))
        assertEquals(ScreenBounds(0, 100, 400, 600), i.scrollRegion)
    }
}
