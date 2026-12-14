package com.freedom.business.privatemessages

import com.freedom.accessibility.api.*
import com.freedom.conversation.api.VisitCheckpoint
import com.freedom.conversation.api.ConversationVisits
import com.freedom.conversation.api.Badge
import com.freedom.conversation.api.Unread
import com.freedom.core.accessibility.gesture.VerticalSwipeDirection
import com.freedom.gesture.api.GestureStatus
import com.freedom.runtime.api.*
import com.freedom.runtime.control.PublicRuntimeImpl
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Test

class PrivateMessagesBusinessTest {
    private val screen = ScreenBounds(0, 0, 400, 800)
    private val viewport = ScreenBounds(0, 100, 400, 750)
    private fun node(id: String, kind: String, b: ScreenBounds = screen, text: String? = null,
                     click: Boolean = false, children: List<NodeSnapshot> = emptyList(),
                     focus: Boolean? = null, action: Boolean? = null, visible: Boolean = true,
                     forward: Boolean? = null, backward: Boolean? = null, truncated: Boolean = false,
                     selected: Boolean = false, enabled: Boolean = true) =
        NodeSnapshot("android.widget.$kind", if (id.isBlank()) null else "com.immomo.momo:id/$id",
            text, null, b, visible, click, children, truncated, enabled = enabled,
            scrollable = forward == true || backward == true, canScrollForward = forward,
            canScrollBackward = backward, focusable = focus, hasClickAction = action, selected = selected)
    private fun row(y: Int, name: String = "联系人", preview: String = "消息", count: String? = "1",
                    fire: Boolean = false, user: Boolean = true, badgeVisible: Boolean = true,
                    timestamp: Boolean = !fire, truncated: Boolean = false,
                    bounds: ScreenBounds = ScreenBounds(0, y, 400, y + 65),
                    extra: List<NodeSnapshot> = emptyList(), clickable: Boolean = true): NodeSnapshot {
        fun field(id: String, text: String, x: Int, top: Int) =
            node(id, "TextView", ScreenBounds(x, y + top, x + 70, y + top + 20), text)
        val fields = mutableListOf(
            node("chatlist_item_iv_face", "FrameLayout", ScreenBounds(5, y + 5, 55, y + 55),
                click = user, focus = user, action = user),
            field("chatlist_item_tv_name", name, 60, 5),
            field("chatlist_item_tv_content", preview, 60, 35))
        if (timestamp) fields += field("chatlist_item_tv_timestamp", "12:00", 290, 5)
        if (fire) fields += node("session_fire", "ImageView", ScreenBounds(290, y + 5, 325, y + 30))
        if (count != null) fields += node("chatlist_item_tv_status_new", "TextView",
            ScreenBounds(350, y + 5, 380, y + 25), count, visible = badgeVisible)
        return node("item_layout", "FrameLayout", bounds, click = clickable, children = fields + extra, truncated = truncated)
    }
    private fun page(vararg rows: NodeSnapshot, version: Long = 1, time: Long = 1000,
                     forward: Boolean? = true, backward: Boolean? = true,
                     search: Boolean = true, partial: Boolean = false,
                     overlay: NodeSnapshot? = null, flat: Boolean = false,
                     top: String? = null, bottom: Boolean = false,
                     topEnabled: Boolean = true, listEnabled: Boolean = true): PageSnapshot {
        val list = node("recyclerview", "RecyclerView", viewport, children = rows.toList(),
            forward = forward, backward = backward, enabled = listEnabled)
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
                node("tab_title", "TextView", ScreenBounds(10, 10, 80, 65), it,
                    selected = true, enabled = topEnabled)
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
        var exclusion: String? = null
        assertFalse(Inbox.matches(page(real, flat = true, top = "招呼", bottom = true)) { exclusion = it })
        assertEquals("INBOX_OTHER_TAB_CONFIRMED", exclusion)
        val noList = page(real).let { original ->
            original.copy(nodes = node("", "FrameLayout", children =
                original.nodes.children.filterNot { it.viewId == "com.immomo.momo:id/pagertabcontent" }))
        }
        assertFalse(Inbox.matches(noList) { exclusion = it })
        assertEquals("INBOX_LIST_EXCLUDED", exclusion)
        assertFalse(Inbox.matches(page(real, listEnabled = false)) { exclusion = it })
        assertEquals("INBOX_LIST_STRUCTURE", exclusion)
        // The selected title is evidence of identity, not a requested click.
        val disabledMessages = page(real, flat = true, search = false, top = "消息", topEnabled = false)
        assertTrue(Inbox.matches(disabledMessages))
        assertEquals(result.rows.first().hint, checkNotNull(Inbox.read(disabledMessages)).rows.single().hint)
        for (label in listOf("招呼", "收到的招呼")) {
            val disabledOther = page(real, flat = true, top = label, bottom = true, topEnabled = false)
            assertFalse(Inbox.matches(disabledOther))
            assertNull(Inbox.read(disabledOther))
        }
        assertFalse(Inbox.matches(page(real, flat = true, search = false)))
        assertFalse(Inbox.matches(page(real, flat = true).let { original ->
            original.copy(nodes = node("", "FrameLayout", children =
                original.nodes.children.filterNot { it.viewId == "com.immomo.momo:id/pagertabcontent" }))
        }))
        assertNull(Inbox.read(page(real, search = false)))
        assertNull(Inbox.read(page(real, partial = true)))
    }
    @Test fun partialInboxAdmissionConsumesOnlyProvenRelevantFields() {
        val complete = NodeSnapshot.FieldRead.COMPLETE
        fun sampled(snapshot: PageSnapshot, truncateId: String, classCut: Boolean = false): PageSnapshot {
            fun sample(n: NodeSnapshot, index: Int): NodeSnapshot {
                val children = n.children.mapIndexed { i, child -> sample(child, i) }
                val truncated = n.viewId == "com.immomo.momo:id/$truncateId"
                return NodeSnapshot(n.className, n.viewId, n.text, n.contentDescription, n.bounds,
                    n.visibleToUser, n.clickable, children, truncated || children.any { it.truncated },
                    enabled = n.enabled, editable = n.editable, password = n.password,
                    scrollable = n.scrollable, selected = n.selected,
                    canScrollForward = n.canScrollForward, canScrollBackward = n.canScrollBackward,
                    focusable = n.focusable, hasClickAction = n.hasClickAction,
                    originalChildCount = children.size, indexInParent = index,
                    classNameRead = if (truncated && classCut) NodeSnapshot.FieldRead.TRUNCATED else complete,
                    viewIdRead = complete,
                    textRead = if (truncated && !classCut) NodeSnapshot.FieldRead.TRUNCATED else complete,
                    contentDescriptionRead = complete)
            }
            return snapshot.copy(nodes = sample(snapshot.nodes, -1),
                partialReason = ReadRejection.BUDGET_FIELD,
                windowRevisionAfterCapture = snapshot.windowRevision,
                windowRevisionAtDeliveryCheck = snapshot.windowRevision)
        }
        val full = page(row(200), top = "消息", overlay = node("unrelated_text", "TextView", text = "长文字"))
        val local = sampled(full, "unrelated_text")
        val inbox = checkNotNull(Inbox.read(local))
        assertTrue(inbox.hasFullRow)
        assertEquals(Badge(Unread.UNREAD, 1), inbox.rows.single().badge)
        val unrelatedClass = sampled(full, "unrelated_text", classCut = true)
        assertEquals(inbox.rows.single().hint, checkNotNull(Inbox.read(unrelatedClass)).rows.single().hint)
        assertFalse(Inbox.matches(sampled(full, "tab_title", classCut = true)))
        assertFalse(Inbox.matches(sampled(full, "recyclerview", classCut = true)))
        assertNull(Inbox.read(sampled(full, "chatlist_item_tv_name", classCut = true)))
        assertTrue(Inbox.matches(sampled(full, "chatlist_item_tv_name", classCut = true)))
        val decorated = page(row(200, extra = listOf(node("unrelated_row", "TextView", text = "长文字"))), top = "消息")
        assertEquals(inbox.rows.single().badge, checkNotNull(Inbox.read(sampled(decorated, "unrelated_row"))).rows.single().badge)
        assertEquals(false, local.nodes.viewIdPresence("com.immomo.momo:id/home_page_layout"))
        assertEquals(false, local.nodes.viewIdPresence("com.immomo.momo:id/listview"))
        val missingRow = sampled(full, "chatlist_item_tv_content")
        assertNull(Inbox.read(missingRow))
        assertTrue(Inbox.matches(missingRow))
        assertNull(Inbox.read(sampled(full, "tab_title")))
        assertFalse(Inbox.matches(sampled(full, "tab_title")))
        assertNull(Inbox.read(local.copy(windowRevisionAtDeliveryCheck = local.windowRevision + 1)))
        val runtime = java.lang.reflect.Proxy.newProxyInstance(PublicRuntime::class.java.classLoader,
            arrayOf(PublicRuntime::class.java)) { _, _, _ -> error("Admission must not call runtime") } as PublicRuntime
        val visits = java.lang.reflect.Proxy.newProxyInstance(
            com.freedom.conversation.api.ConversationVisits::class.java.classLoader,
            arrayOf(com.freedom.conversation.api.ConversationVisits::class.java)) { _, _, _ ->
            error("Admission must not read storage")
        } as com.freedom.conversation.api.ConversationVisits
        val business = createPrivateMessagesBusiness(runtime, visits) { _, _ -> error("Not admitted yet") }
        assertNull(business.admissionRejection(local))
        assertNull(business.admissionRejection(missingRow))
        val otherTab = sampled(page(row(200), top = "招呼", bottom = true,
            overlay = node("unrelated_text", "TextView", text = "长文字")), "unrelated_text")
        assertEquals("INBOX_OTHER_TAB_CONFIRMED", business.admissionRejection(otherTab))
        val disabledMessage = sampled(page(row(200), search = false, top = "消息", topEnabled = false,
            overlay = node("unrelated_text", "TextView", text = "长文字")), "unrelated_text")
        assertNull(business.admissionRejection(disabledMessage))
        assertNotNull(Inbox.read(disabledMessage))
        for (label in listOf("招呼", "收到的招呼")) {
            val disabledOther = page(row(200), top = label, bottom = true, topEnabled = false,
                overlay = node("unrelated_text", "TextView", text = "长文字"))
            val known = sampled(disabledOther, "unrelated_text")
            assertEquals("INBOX_OTHER_TAB_CONFIRMED", business.admissionRejection(known))
            assertFalse(Inbox.matches(known))
            assertNull(Inbox.read(known))
            // Truncated selected title is unknown, even with otherwise positive anchors.
            assertEquals(RuntimeBusiness.ADMISSION_EVIDENCE_UNKNOWN,
                business.admissionRejection(sampled(disabledOther, "tab_title")))
            assertEquals(RuntimeBusiness.ADMISSION_EVIDENCE_UNKNOWN,
                business.admissionRejection(sampled(disabledOther, "tab_title", classCut = true)))
        }
        assertEquals(RuntimeBusiness.ADMISSION_EVIDENCE_UNKNOWN,
            business.admissionRejection(sampled(page(row(200), search = false, top = "消息",
                topEnabled = false), "tab_title")))
        assertEquals(RuntimeBusiness.ADMISSION_EVIDENCE_UNKNOWN,
            business.admissionRejection(sampled(full, "tab_title")))
        assertEquals(RuntimeBusiness.ADMISSION_EVIDENCE_UNKNOWN,
            business.admissionRejection(local.copy(windowRevisionAtDeliveryCheck = local.windowRevision + 1)))
    }

    @Test fun admissionRejectionExplainsActualStructureWithoutRelaxingRules() {
        fun rejection(snapshot: PageSnapshot): String? {
            var code: String? = null
            Inbox.read(snapshot) { code = it }
            return code
        }
        assertEquals("INBOX_ANCHOR_STRUCTURE", rejection(page(row(200), search = false)))
        assertEquals("INBOX_PARTIAL_TREE", rejection(page(row(200), partial = true)))
        // These are valid list workspaces, not admission rejections. Protect
        // the actual row outcomes instead of a discarded diagnostic string.
        val systemPage = page(row(200, user = false))
        val system = checkNotNull(Inbox.read(systemPage))
        assertTrue(Inbox.matches(systemPage))
        assertFalse(system.hasFullRow)
        assertTrue(system.rows.isEmpty())
        assertFalse(system.anonymous)
        assertFalse(system.hasPrivateUnread)
        assertTrue(system.readBoundary)
        assertNull(rejection(systemPage))

        val missingTimePage = page(row(200, timestamp = false))
        val missingTime = checkNotNull(Inbox.read(missingTimePage))
        assertTrue(Inbox.matches(missingTimePage))
        assertFalse(missingTime.hasFullRow)
        assertTrue(missingTime.rows.isEmpty())
        assertTrue(missingTime.anonymous)
        assertTrue(missingTime.hasPrivateUnread)
        assertFalse(missingTime.readBoundary)
        assertNull(rejection(missingTimePage))

        val clippedPage = page(row(710))
        val clipped = checkNotNull(Inbox.read(clippedPage))
        assertTrue(Inbox.matches(clippedPage))
        assertFalse(clipped.hasFullRow)
        assertFalse(clipped.anonymous)
        assertTrue(clipped.hasPrivateUnread)
        assertFalse(clipped.readBoundary)
        assertFalse(clipped.rows.single().full)
        assertNull(clipped.rows.single().target)
        assertNull(clipped.rows.single().avatar)
        assertNull(rejection(clippedPage))

        val completePage = page(row(200))
        val complete = checkNotNull(Inbox.read(completePage))
        assertTrue(complete.hasFullRow)
        assertNotNull(complete.rows.single().target)
        assertNotNull(complete.rows.single().avatar)
        assertNull(rejection(completePage))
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

    @Test fun nicknameFastPathDoesNotChooseBetweenVisibleSameNameRows() {
        val a = row(200, "同名", "甲")
        val b = row(300, "同名", "乙")
        assertTrue(inbox(a).uniqueNickname("同名"))
        assertFalse(inbox(a, b).uniqueNickname("同名"))
        assertFalse(inbox(a).uniqueNickname("陌生"))
        assertTrue(inbox(a, row(300, "不同")).uniqueNickname("同名"))
    }

    @Test fun listAvatarBelongsToItsOwnCompleteSelectedRow() {
        val first = row(200, "同名", "甲")
        val second = row(300, "同名", "乙", clickable = false)
        val parsed = inbox(first, node("", "FrameLayout", second.bounds, click = true, children = listOf(second)))
        assertSame(first, parsed.rows[0].target)
        assertSame(first.children.first(), parsed.rows[0].avatar)
        assertSame(second, parsed.rows[1].target)
        assertSame(second.children.first(), parsed.rows[1].avatar)
        assertNull(inbox(row(710)).rows.single().avatar)
        assertTrue(inbox(row(200, user = false)).rows.isEmpty())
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
    @Test fun unknownResourceNamesNeitherCreateNorVetoOwnedUnreadEvidence() {
        val decoration = listOf("unread", "msg_count", "message_count", "msg_badge", "message_badge",
            "new_msg", "new_message").map { key ->
            node("decoration_$key", "TextView", ScreenBounds(150, 205, 200, 225), "9")
        }
        val unread = inbox(row(200, count = "3", extra = decoration))
        assertEquals(Badge(Unread.UNREAD, 3), unread.rows.single().badge)
        assertTrue(unread.hasPrivateUnread)
        val read = inbox(row(200, count = null, extra = decoration))
        assertEquals(Badge(Unread.READ, 0), read.rows.single().badge)
        assertFalse(read.hasPrivateUnread)
        val malformed = inbox(row(200, count = "异常", extra = decoration))
        assertEquals(Badge(Unread.UNKNOWN), malformed.rows.single().badge)
        val conflicting = decoration + node("chatlist_item_iv_status_point", "ImageView",
            ScreenBounds(350, 205, 380, 225))
        assertEquals(Badge(Unread.UNKNOWN), inbox(row(200, count = "3", extra = conflicting)).rows.single().badge)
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

    /** Actual root admission and runtime lease handoff, with a scripted driver.
     * Does not pretend to execute the Android Looper-bound private visit worker. */
    @Test fun deferredRootRequiresRealInboxBeforeNewLease() {
        val original = page(row(200, "待恢复"), forward = false, backward = false)
        val unreturned = original.copy(nodes = node("unreturned_fixture", "FrameLayout"))
        val source = object : AccessibilityClient {
            @Volatile var shown = original
            @Volatile var state = AccessibilityStatus(AccessibilityAuthorization.GRANTED, true, true, 0,
                AccessibilityTarget("com.immomo.momo"), 1, 1, true, 1)
            override fun status() = state
            override fun subscribe(observer: AccessibilityObserver): AccessibilityReadResult<AutoCloseable> =
                AccessibilityReadResult.Success(AutoCloseable {})
            override fun eventStats(): AccessibilityReadResult<EventDeliveryStats> = error("not used")
            override fun activeWindow() = AccessibilityReadResult.Success(shown.window)
            override fun nodeSnapshot(windowId: Int?, includeText: Boolean, purpose: CapturePurpose,
                onWindowSelected: ((WindowSnapshot) -> Unit)?): AccessibilityReadResult<NodeSnapshot> =
                AccessibilityReadResult.Success(shown.nodes)
            override fun validateActionWindow(expected: WindowSnapshot, area: ScreenBounds,
                includeText: Boolean?): AccessibilityReadResult<NodeSnapshot?> = error("No UI action")
            fun display(next: PageSnapshot) {
                shown = next
                state = state.copy(windowRevision = state.windowRevision + 1)
            }
        }
        fun await(description: String, condition: () -> Boolean) {
            val deadline = System.nanoTime() + 5_000_000_000L
            while (!condition() && System.nanoTime() < deadline) Thread.sleep(10)
            assertTrue(description, condition())
        }
        PublicRuntimeImpl(source).use { runtime ->
            val data = Proxy.newProxyInstance(ConversationVisits::class.java.classLoader,
                arrayOf(ConversationVisits::class.java)) { _, method, _ ->
                error("Admission must not read or change visit storage: " + method.name)
            } as ConversationVisits
            val realBusiness = createPrivateMessagesBusiness(runtime, data) { _, _ ->
                error("Scripted driver must not create a conversation")
            }
            assertNull(realBusiness.admissionRejection(original))
            assertNotNull(realBusiness.admissionRejection(unreturned))
            val lastLease = AtomicReference<OperationLease?>()
            val grants = AtomicInteger()
            val rejectedChildPage = AtomicInteger()
            val registered = object : RuntimeBusiness by realBusiness {
                override fun admissionRejection(page: PageSnapshot): String? {
                    val reason = realBusiness.admissionRejection(page)
                    if (page.nodes.viewId == unreturned.nodes.viewId && reason != null)
                        rejectedChildPage.incrementAndGet()
                    return reason
                }
                override fun execute(lease: OperationLease): Long? {
                    if (lastLease.getAndSet(lease) !== lease) grants.incrementAndGet()
                    return null
                }
            }
            assertTrue(runtime.register(registered))
            runtime.start()
            await("Initial private inbox lease") { lastLease.get() != null }
            val root = checkNotNull(lastLease.get())
            await("Initial current evidence") { pageOrNull(runtime.requestPage(root, PageDemand.Existing)) != null }
            val child = object : RuntimeTransaction {
                override val id = "scripted-unreturned-conversation"
                override val needsPageText = true
            }
            val consumed = AtomicReference<ChildResult?>()
            val firstPage = checkNotNull(pageOrNull(runtime.requestPage(root, PageDemand.Existing)))
            val auth = checkNotNull(runtime.authorizeChild(root, firstPage.version, child) { owner, result ->
                assertEquals(child.id, owner.owner)
                consumed.set(result)
            })
            source.display(unreturned)
            await("Observed actual non-inbox evidence") {
                runtime.requestPage(auth, PageDemand.Independent())
                pageOrNull(runtime.requestPage(auth, PageDemand.Existing))?.nodes?.viewId == unreturned.nodes.viewId
            }
            val terminal = ChildResult(ChildResult.Status.UNKNOWN, false, "LOCAL_TERMINAL_UNRETURNED")
            assertTrue(runtime.completeChild(auth, 0L, terminal))
            assertEquals(terminal, consumed.get())
            assertFalse(runtime.isCurrent(auth))
            val rejectedBeforeRelease = rejectedChildPage.get()
            assertTrue(runtime.release(root, RuntimeRoundOutcome.DEFERRED))
            assertFalse(runtime.isCurrent(root))
            await("Real admission rejects the still-unreturned page after root release") {
                rejectedChildPage.get() > rejectedBeforeRelease
            }
            repeat(3) { observeUnownedFixture(runtime) }
            assertEquals(1, grants.get())
            assertFalse(runtime.isCurrent(root))
            assertFalse(runtime.isCurrent(auth))

            // Recovery is not permanently blocked: a real inbox may be admitted again.
            // The row has not changed; admission is not evidence that the old visit succeeded.
            source.display(original)
            await("Restored inbox gets a fresh root lease") {
                observeUnownedFixture(runtime)
                grants.get() >= 2
            }
            val next = checkNotNull(lastLease.get())
            assertEquals(2, grants.get())
            assertNotSame(root, next)
            assertEquals(root.generation, next.generation)
            assertTrue(runtime.isCurrent(next))
            assertFalse(runtime.isCurrent(root))
            assertFalse(runtime.isCurrent(auth))
        }
    }

    @Test fun readBoundaryImmediatelyReversesEvenAtStartup() {
        val read = row(200, count = null)
        val initial = inbox(read)
        assertTrue(initial.readBoundary)
        assertEquals(VerticalSwipeDirection.DOWN, (Traversal().next(initial) as Decision.Scroll).direction)
        assertEquals(VerticalSwipeDirection.DOWN, (Traversal().next(inbox(read, forward = null, backward = null)) as Decision.Scroll).direction)
        assertEquals(VerticalSwipeDirection.UP, (Traversal().next(inbox(row(200), forward = null, backward = null)) as Decision.Scroll).direction)
        val traversal = Traversal()
        assertEquals(VerticalSwipeDirection.UP, (traversal.next(inbox(row(200))) as Decision.Scroll).direction)
        assertEquals(VerticalSwipeDirection.DOWN,
            (traversal.next(inbox(read, version = 2, time = 1010)) as Decision.Scroll).direction)
        assertNull(Inbox.read(page(read, partial = true)))
        assertNull(Inbox.read(page(row(200, count = null, truncated = true))))
    }
    @Test fun unreadDirectionDoesNotDependOnRowIdentityOrActionability() {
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
        assertTrue(missingTime.hasPrivateUnread)
        assertEquals(VerticalSwipeDirection.UP, (Traversal().next(missingTime) as Decision.Scroll).direction)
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
            missing.nameKey, missing.rowKey))
        fun view(version: Long) = inbox(read, clipped, version = version, time = 1000 + (version - 1) * 600,
            forward = false, backward = false)
        assertTrue(view(1).readBoundary)
        assertTrue(traversal.next(view(1), history) is Decision.Wait)
        assertTrue(traversal.next(view(2), history) is Decision.Wait)
        val exhausted = traversal.next(view(3), history) as Decision.HistoryExhausted
        assertTrue(exhausted.absent.isEmpty())
        assertTrue(traversal.deferred)
    }

    @Test fun returnedSelectionContinuesUpwardWhenVisibleContentChanges() {
        val t = Traversal()
        val unread = row(200, "联系人", "原消息")
        assertTrue(t.next(inbox(unread, forward = false)) is Decision.Wait)
        val selected = t.next(inbox(unread, version = 2, time = 1600, forward = false)) as Decision.Select
        // A failed visit is deferred, not a completed round; the next different
        // unread row must still be selected by the ordinary upward traversal.
        t.defer()
        assertTrue(t.returned(selected.row.hint))
        val changed = inbox(row(200, "联系人", "已回复", count = null),
            row(300, "另一联系人", "新消息"), version = 3, time = 2200,
            forward = true, backward = true)
        // Unread evidence in the current viewport must not restart the downward search.
        val next = t.next(changed) as Decision.Select
        assertEquals("另一联系人", next.row.hint.name)
        assertTrue(t.deferred)
        assertTrue(t.returned(next.row.hint))
        val read = inbox(row(200, "联系人", "已回复", count = null), version = 4, time = 2800)
        val scroll = t.next(read) as Decision.Scroll
        assertEquals(VerticalSwipeDirection.DOWN, scroll.direction)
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

        // A failed ordinary unread visit must not be immediately reselected by
        // the historical sweep in the same round; its durable record survives.
        val deferred = Traversal()
        val historyRow = row(200, "待恢复")
        val hint = inbox(historyRow).rows.single().hint
        val visit = VisitCheckpoint("private-messages", "com.immomo.momo", "failed-visit",
            hint.nameKey, hint.rowKey, contactId = "12345678")
        val records = listOf(visit)
        val ordinary = deferred.next(inbox(historyRow, forward = false, backward = false), records)
        val selected = if (ordinary is Decision.Select) ordinary else
            deferred.next(inbox(historyRow, forward = false, backward = false, version = 2, time = 1600), records) as Decision.Select
        assertEquals(visit, selected.visit)
        assertEquals(visit, checkNotNull(deferred.selection).visit)
        deferred.defer()
        assertTrue(deferred.returned(selected.row.hint))
        val readRow = row(200, "待恢复", count = null)
        val first = deferred.next(inbox(readRow, forward = false, backward = false, version = 3, time = 2200), records)
        val finished = if (first is Decision.Wait)
            deferred.next(inbox(readRow, forward = false, backward = false, version = 4, time = 2800), records)
        else first
        assertEquals(Decision.Done, finished)
        assertTrue(deferred.deferred)
        assertEquals(visit, records.single())
    }
    @Test fun sameNicknameDifferentRowsAreNotCollapsedAndAmbiguityIsNotCompletion() {
        val t = Traversal()
        val a = row(200, "同名", "甲")
        val b = row(300, "同名", "乙")
        t.next(inbox(a, b, forward = false))
        val s = t.next(inbox(a, b, forward = false, version = 2, time = 1600)) as Decision.Select
        assertEquals("乙", s.row.hint.preview)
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
            hint.nameKey, hint.rowKey, contactId = "12345678", replyTaskId = "original-reply")
        val records = listOf(visit)
        assertTrue(t.next(inbox(r, forward = false, backward = false), records) is Decision.Wait)
        val selected = t.next(inbox(r, forward = false, backward = false, version = 2, time = 1600), records) as Decision.Select
        assertTrue(selected.historical)
        assertEquals(visit, selected.visit)
        assertEquals("original-reply", selected.visit?.replyTaskId)
        val session = checkNotNull(t.selection)
        assertEquals("original-reply", session.visit?.replyTaskId)
        assertEquals(Unread.READ, session.unread)
        assertEquals(Unread.READ, selected.row.badge.status)
        assertTrue(t.returned(hint))
        assertEquals(Decision.Done, t.next(inbox(r, version = 4, time = 2800), records))
    }

    @Test fun successfulBatchYieldsRetainedVisitUntilNextRound() {
        val unread = row(200, "联系人", "来信", count = "1")
        val hint = inbox(unread).rows.single().hint
        val visit = VisitCheckpoint("private-messages", "com.immomo.momo", "original",
            hint.nameKey, hint.rowKey, contactId = "12345678")
        val retained = visit.copy(replyTaskId = "next-batch")
        val read = row(200, "联系人", "已回复", count = null)
        val t = Traversal()
        assertTrue(t.next(inbox(unread, forward = false, backward = false), listOf(visit)) is Decision.Wait)
        val selected = t.next(inbox(unread, forward = false, backward = false,
            version = 2, time = 1600), listOf(visit)) as Decision.Select
        assertFalse(selected.historical)
        assertEquals(visit, selected.visit)
        assertTrue(t.returned(selected.row.hint))
        assertTrue(t.next(inbox(read, forward = false, backward = false,
            version = 3, time = 2200), listOf(retained)) is Decision.Wait)
        assertEquals(Decision.Done, t.next(inbox(read, forward = false, backward = false,
            version = 4, time = 2800), listOf(retained)))
        val next = Traversal()
        assertTrue(next.next(inbox(read, forward = false, backward = false,
            version = 5, time = 3400), listOf(retained)) is Decision.Wait)
        val historical = next.next(inbox(read, forward = false, backward = false,
            version = 6, time = 4000), listOf(retained)) as Decision.Select
        assertTrue(historical.historical)
        assertEquals(retained, historical.visit)
        assertEquals("next-batch", historical.visit?.replyTaskId)

        // Main's newer failure-isolation contract also yields a durable
        // failed ordinary attempt until the next normal admission.
        val failed = Traversal()
        failed.next(inbox(unread, forward = false, backward = false), listOf(visit))
        val attempt = failed.next(inbox(unread, forward = false, backward = false,
            version = 2, time = 1600), listOf(visit)) as Decision.Select
        assertTrue(failed.returned(attempt.row.hint))
        assertTrue(failed.next(inbox(read, forward = false, backward = false,
            version = 3, time = 2200), listOf(visit)) is Decision.Wait)
        assertEquals(Decision.Done, failed.next(inbox(read, forward = false, backward = false,
            version = 4, time = 2800), listOf(visit)))
        val retry = Traversal()
        assertTrue(retry.next(inbox(read, forward = false, backward = false,
            version = 5, time = 3400), listOf(visit)) is Decision.Wait)
        val recovered = retry.next(inbox(read, forward = false, backward = false,
            version = 6, time = 4000), listOf(visit)) as Decision.Select
        assertTrue(recovered.historical)
        assertEquals(visit, recovered.visit)
    }

    @Test fun completeHistorySearchClearsAbsentVisitLocatorsAndRetainsAmbiguousRecords() {
        val r = row(200, "在场", count = null)
        val hint = inbox(r).rows.single().hint
        val absent = RowHint("不在场", "旧消息", "11:00")
        val weak = VisitCheckpoint("private-messages", "com.immomo.momo", "weak",
            absent.nameKey, absent.rowKey)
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
        val missing = VisitCheckpoint("private-messages", "com.immomo.momo", "missing", h.nameKey, h.rowKey)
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
            RowHint("不存在", "旧", "11:00").nameKey, sample.hint.rowKey))
        val many = List(4097) { index ->
            InboxRow(RowHint("联系人$index", "消息", "12:00"), sample.bounds, sample.target, true, false, Badge(Unread.READ, 0), sample.avatar)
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
        assertEquals(Decision.Deferred("SCROLL_NO_PROGRESS", RuntimeFactNature.ANOMALY),
            pending.check(inbox(row(200), version = 3, time = 2400)))
        assertNull(pending.check(inbox(row(200, "已变化"), version = 4, time = 3000)))
        assertNull(pending.check(inbox(row(200), version = 4, time = 3000, forward = false)))
    }

    @Test fun drainedScrollNoProgressConfirmsFaultOnlyForCompletedReceipt() {
        val first = inbox(row(200), version = 1, time = 1000)
        for (status in listOf(GestureStatus.COMPLETED, GestureStatus.UNKNOWN, GestureStatus.CANCELLED, null)) {
            val pending = PrivateMessagesBusiness.Pending(1, "scroll", first.position, VerticalSwipeDirection.UP)
            pending.status = status
            assertTrue(pending.check(inbox(row(200), version = 2, time = 1600)) is Decision.Wait)
            assertEquals(Decision.Deferred("SCROLL_NO_PROGRESS",
                nature = if (status == GestureStatus.COMPLETED) RuntimeFactNature.FAULT else RuntimeFactNature.ANOMALY),
                pending.check(inbox(row(200), version = 3, time = 2400)))
        }
        val completed = PrivateMessagesBusiness.Pending(1, "scroll", first.position, VerticalSwipeDirection.UP)
        completed.status = GestureStatus.COMPLETED
        assertNull(completed.check(inbox(row(200), version = 2, time = 1600, forward = false)))
        assertNull(completed.check(inbox(row(200, "已变化"), version = 3, time = 2400)))
    }

    @Test fun listScrollRegionExcludesLiveFloatingControl() {
        val overlay = node("mf_view", "FrameLayout", ScreenBounds(0, 600, 400, 720))
        val i = checkNotNull(Inbox.read(page(row(200), overlay = overlay)))
        assertEquals(ScreenBounds(0, 100, 400, 600), i.scrollRegion)
    }
}

/** Exercise the runtime's actual internal observation owner after the root has released. */
@Suppress("UNCHECKED_CAST")
private fun observeUnownedFixture(runtime: PublicRuntimeImpl): AccessibilityReadResult<PageSnapshot> {
    val method = PublicRuntimeImpl::class.java.declaredMethods.single {
        it.name.substringBefore('$') == "observePage" && it.parameterCount == 2
    }.apply { isAccessible = true }
    return method.invoke(runtime, null, false) as AccessibilityReadResult<PageSnapshot>
}
