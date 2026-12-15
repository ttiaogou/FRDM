package com.freedom.business.receivedgreetings

import com.freedom.accessibility.api.*
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.accessibility.api.WindowSnapshot
import com.freedom.accessibility.api.ReadRejection
import com.freedom.conversation.api.Badge
import com.freedom.conversation.api.Unread
import android.os.Looper
import org.junit.Before
import org.junit.After
import org.junit.Test
import org.mockito.MockedStatic
import org.mockito.Mockito
import com.freedom.accessibility.api.AccessibilityReadResult
import com.freedom.conversation.api.VisitRounds
import com.freedom.conversation.api.VisitRoundCheckpoint
import com.freedom.conversation.api.VisitCheckpoint
import com.freedom.core.accessibility.gesture.GestureCoordinateContext
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.VerticalSwipeDirection
import com.freedom.gesture.api.GestureApi
import com.freedom.gesture.api.GestureRequestGuard
import com.freedom.gesture.api.GestureListener
import com.freedom.gesture.api.GestureResult
import com.freedom.transactions.action.TransactionAction
import com.freedom.gesture.api.GestureStatus
import com.freedom.transactions.conversation.ConversationEntry
import com.freedom.transactions.conversation.ConversationOutcome
import com.freedom.transactions.conversation.ConversationResult
import com.freedom.transactions.conversation.ConversationTransaction
import com.freedom.transactions.message.MessageMode
import com.freedom.transactions.message.MessageRequest
import java.lang.reflect.Proxy

class GreetingListTest {
    // Only Android's thread identity is simulated. Production execute and its guards still run.
    private var workerLooper: MockedStatic<Looper>? = null

    @Before fun bindWorkerLooper() {
        val main = Mockito.mock(Looper::class.java)
        val platform = Mockito.mockStatic(Looper::class.java)
        workerLooper = platform
        platform.`when`<Looper> { Looper.getMainLooper() }.thenReturn(main)
        platform.`when`<Looper?> { Looper.myLooper() }.thenReturn(null)
    }

    @After fun releaseWorkerLooper() {
        workerLooper?.close()
    }

    private val window = ScreenBounds(0, 0, 720, 1600)
    private fun page(root: NodeSnapshot, partial: ReadRejection? = null): PageSnapshot {
        val status = AccessibilityStatus(AccessibilityAuthorization.GRANTED, true, true, 0,
            AccessibilityTarget("com.immomo.momo"), 1, 1, true, windowRevision = 1)
        return PageSnapshot(WindowSnapshot(1, "com.immomo.momo", 1, window, true, true),
            root, 1, 1000, status, status, partial)
    }

    private fun <T> unused(type: Class<T>): T = type.cast(
        Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, _ ->
            error("Unexpected admission dependency: ${method.name}")
        })

    private fun fixture(name: String): NodeSnapshot {
        val lines = checkNotNull(javaClass.getResourceAsStream("/$name.tsv")).bufferedReader().use { it.readLines() }
        var i = 0
        fun parse(): NodeSnapshot {
            val fields = lines[i++].split('\t', limit = 6)
            val (depth, kind, id, bounds, flags) = fields
            val text = fields[5]
            val (l,t,r,b) = bounds.split(',').map(String::toInt)
            val children = mutableListOf<NodeSnapshot>()
            while (i < lines.size && lines[i].substringBefore('\t').toInt() > depth.toInt()) children += parse()
            return NodeSnapshot(kind, id.ifBlank { null }, text.ifBlank { null }, null,
                ScreenBounds(l,t,r,b), 'v' in flags, 'c' in flags, children, false,
                enabled = 'e' in flags, scrollable = 's' in flags,
                canScrollForward = 'f' in flags, canScrollBackward = 'b' in flags)
        }
        return parse().also { check(i == lines.size) }
    }

    @Test fun realListBindsSameRowAndDoesNotUseRecommendationCardsOrSummaryCount() {
        val list = checkNotNull(GreetingList.read(page(fixture("greeting-list"))))
        check(list.back != null && list.forward == true)
        check(list.rows.size == 4)
        val first = list.rows.first()
        check(first.age == 21 && first.facts.distanceKm == 2.99 && first.facts.activeMinutes == 1L)
        check(first.badge == Badge(Unread.UNREAD) && first.target != null)
        check(first.targetRegion == ScreenBounds(268, 841, 636, 879))
        check(list.rows[1].facts.distanceKm == 0.26 && list.rows[1].age != 1)
        check(list.rows.last().badge.status == Unread.UNKNOWN && list.rows.last().target == null)
        check(list.rows.count { it.rejection(GreetingSettings()) == null } == 3)
        fun sampled(root: NodeSnapshot, cut: (NodeSnapshot) -> Boolean, unknown: Boolean = false,
                    classCut: Boolean = false, unrelatedClass: Boolean = false): PageSnapshot {
            val field = NodeSnapshot.FieldRead.COMPLETE
            fun copy(n: NodeSnapshot, index: Int): NodeSnapshot {
                val children = n.children.mapIndexed { i, child -> copy(child, i) }.toMutableList()
                if (index == -1) children += NodeSnapshot("android.widget.TextView", "unrelated", "prefix", null,
                    ScreenBounds(0, 0, 1, 1), false, false, emptyList(), true,
                    originalChildCount = 0, indexInParent = children.size,
                    classNameRead = if (unrelatedClass) NodeSnapshot.FieldRead.TRUNCATED else field,
                    viewIdRead = if (unknown) NodeSnapshot.FieldRead.UNKNOWN else field,
                    textRead = if (unrelatedClass) field else NodeSnapshot.FieldRead.TRUNCATED, contentDescriptionRead = field)
                val omitted = cut(n)
                val protected = n.editable || n.password
                return NodeSnapshot(n.className, n.viewId, n.text.takeUnless { protected },
                    n.contentDescription.takeUnless { protected }, n.bounds, n.visibleToUser, n.clickable,
                    children, omitted || children.any { it.truncated }, editable = n.editable,
                    enabled = n.enabled, password = n.password, longClickable = n.longClickable,
                    scrollable = n.scrollable, selected = n.selected, canScrollForward = n.canScrollForward,
                    canScrollBackward = n.canScrollBackward, focusable = n.focusable, hasClickAction = n.hasClickAction,
                    originalChildCount = children.size, indexInParent = index,
                    classNameRead = if (omitted && classCut) NodeSnapshot.FieldRead.TRUNCATED else field, viewIdRead = field,
                    textRead = if (protected) NodeSnapshot.FieldRead.SUPPRESSED
                        else if (omitted && !classCut) NodeSnapshot.FieldRead.TRUNCATED else field,
                    contentDescriptionRead = if (protected) NodeSnapshot.FieldRead.SUPPRESSED else field)
            }
            return page(copy(root, -1), partial = ReadRejection.BUDGET_FIELD)

        }
        val raw = fixture("greeting-list")
        fun unmarked(n: NodeSnapshot): NodeSnapshot = copyNode(n, n.children.map(::unmarked),
            clickable = n.clickable && n.className?.endsWith("ImageButton") != true &&
                n.viewId?.endsWith("/userlist_item_iv_face") != true && list.rows.none { it.bounds == n.bounds },
            scrollable = n.scrollable && n.viewId?.endsWith("/listview") != true)
        val reduced = checkNotNull(GreetingList.read(page(unmarked(raw))))
        check(reduced.back?.bounds == list.back?.bounds && reduced.scrollRegion == list.scrollRegion)
        check(reduced.rows.map { Triple(it.rowKey, it.badge, it.targetRegion) } ==
            list.rows.map { Triple(it.rowKey, it.badge, it.targetRegion) })
        fun duplicateBack(n: NodeSnapshot): NodeSnapshot = copyNode(n, n.children.map(::duplicateBack) +
            n.children.filter { it.className?.endsWith("ImageButton") == true && it.bounds == list.back?.bounds })
        check(GreetingList.backControl(page(duplicateBack(unmarked(raw)))) == null)
        fun disableTitle(node: NodeSnapshot): NodeSnapshot = NodeSnapshot(
            node.className, node.viewId, node.text, node.contentDescription, node.bounds,
            node.visibleToUser, node.clickable, node.children.map(::disableTitle), node.truncated,
            editable = node.editable, enabled = node.enabled && node.text?.startsWith("收到的招呼") != true,
            password = node.password, scrollable = node.scrollable,
            canScrollForward = node.canScrollForward, canScrollBackward = node.canScrollBackward)
        val disabledTitle = disableTitle(raw)
        check(GreetingList.matches(page(disabledTitle)))
        check(GreetingList.backControl(page(disabledTitle)) == list.back?.bounds)
        check(GreetingList.matches(sampled(disabledTitle, { false })))
        check(!GreetingList.excludes(page(disabledTitle)))
        check(GreetingList.excludes(page(messagesPage())))
        check(GreetingList.excludes(sampled(messagesPage(), { false })))
        check(!GreetingList.excludes(sampled(messagesPage(), { false }, unknown = true)))
        val local = sampled(raw, { false })
        val classOutside = sampled(raw, { false }, unrelatedClass = true)
        check(GreetingList.matches(classOutside) && GreetingList.read(classOutside) != null)
        val classRow = sampled(raw, { it.viewId?.endsWith("/hilist_tv_msgcontent") == true }, classCut = true)
        check(GreetingList.matches(classRow) && GreetingList.read(classRow) == null)
        check(!GreetingList.matches(sampled(raw, { it.text?.startsWith("收到的招呼") == true }, classCut = true)))
        val localRows = checkNotNull(GreetingList.read(local)).rows
        check(GreetingList.matches(local) && localRows.map { it.rowKey to it.badge } == list.rows.map { it.rowKey to it.badge })
        check(localRows.map { it.targetRegion } == list.rows.map { it.targetRegion })
        val rowMissing = sampled(raw, { it.viewId?.endsWith("/hilist_tv_msgcontent") == true })
        check(GreetingList.matches(rowMissing) && GreetingList.read(rowMissing) == null)
        check(GreetingList.backControl(rowMissing) == list.back?.bounds)
        val unknownTitle = sampled(raw, { it.text?.startsWith("收到的招呼") == true })
        check(!GreetingList.matches(unknownTitle))
        check(!GreetingList.excludes(unknownTitle))
        check(!GreetingList.matches(sampled(raw, { false }, unknown = true)))
        check(!GreetingList.matches(local.copy(finishedStatus = local.finishedStatus.copy(windowRevision = 2L))))
        val business = ReceivedGreetingsBusiness(unused(AccessibilityClient::class.java),
            unused(GestureApi::class.java), unused(VisitRounds::class.java),
            { error("Admission must not read configuration") },
            { _, _, _ -> error("Admission must not create child") })
        check(business.admissionRejection(rowMissing) == null)
        check(business.admissionRejection(page(disabledTitle)) == null)
        check(business.admissionRejection(unknownTitle) == "ADMISSION_EVIDENCE_UNKNOWN")
    }

    @Test fun historicalRowsAreReadAndActivityDoesNotUseGreetingClock() {
        val list = checkNotNull(GreetingList.read(page(fixture("greeting-history"))))
        check(list.rows.any { it.facts.activeMinutes == 60L })
        check(list.rows.any { it.facts.activeMinutes == 18L * 1440 })
        check(list.rows.filter { it.target != null }.all { it.badge.status == Unread.READ })
        check(list.rows.none { it.rejection(GreetingSettings()) == null })
        check(GreetingList.read(page(fixture("greeting-history"), ReadRejection.BUDGET_NODES)) == null)
    }

    @Test fun numericBadgeAndConflictingMarkersKeepSharedUnreadMeaning() {
        fun transform(node: NodeSnapshot, markerText: String, duplicate: Boolean): NodeSnapshot {
            val isMarker = node.viewId == "com.immomo.momo:id/hilist_tv_red"
            val children = node.children.map { transform(it, markerText, duplicate) }.flatMap {
                if (duplicate && it.viewId == "com.immomo.momo:id/hilist_tv_red") listOf(it, it) else listOf(it)
            }
            return NodeSnapshot(if (isMarker) "android.widget.TextView" else node.className,
                node.viewId, if (isMarker) markerText else node.text, node.contentDescription,
                node.bounds, node.visibleToUser, node.clickable, children, node.truncated,
                enabled = node.enabled, scrollable = node.scrollable, canScrollForward = node.canScrollForward,
                canScrollBackward = node.canScrollBackward)
        }
        val root = fixture("greeting-list")
        fun badge(value: String, duplicate: Boolean = false) =
            checkNotNull(GreetingList.read(page(transform(root, value, duplicate)))).rows.first().badge
        check(badge("3") == Badge(Unread.UNREAD, 3))
        check(badge("99+") == Badge(Unread.UNREAD))
        check(badge("0") == Badge(Unread.READ, 0))
        check(badge("3", true) == Badge(Unread.UNKNOWN))
    }

    @Test fun enabledConditionsAreInclusiveAndUnknownNeverBecomesZero() {
        val row = checkNotNull(GreetingList.read(page(fixture("greeting-list")))).rows.first()
        check(row.copy(preview = "", badge = Badge(Unread.UNREAD)).rejection(GreetingSettings()) == null)
        check(row.copy(preview = "", badge = Badge(Unread.READ)).rejection(GreetingSettings()) == "NOT_CONFIRMED_UNREAD")
        check(row.copy(preview = "", badge = Badge(Unread.UNKNOWN)).rejection(GreetingSettings()) == "NOT_CONFIRMED_UNREAD")
        check(row.rejection(GreetingSettings(1, 3, 21, 21, 0)) == null)
        check(row.rejection(GreetingSettings(1, 2, 21, 21, 5)) == "DISTANCE_OUTSIDE")
        check(row.rejection(GreetingSettings(1, 3, 22, 0, 0)) == "AGE_BELOW")
        check(row.rejection(GreetingSettings(1, 3, 0, 20, 0)) == "AGE_ABOVE")
        val unknown = row.copy(age = null, facts = GreetingFacts(null, null))
        check(unknown.rejection(GreetingSettings()) == null)
        check(unknown.rejection(GreetingSettings(activeMinutes = 1)) == "ACTIVE_UNKNOWN")
        check(unknown.rejection(GreetingSettings(maxDistanceKm = 3)) == "DISTANCE_UNKNOWN")
        check(unknown.rejection(GreetingSettings(minAge = 18)) == "AGE_UNKNOWN")
        check(GreetingFacts.read("2.99km · 在线").activeMinutes == 0L)
        check(GreetingFacts.read("2.99km · 刚刚在线").activeMinutes == 0L)
        check(GreetingFacts.read("2.99km · 20小时前").activeMinutes == 1200L)
        check(GreetingFacts.read("2.99km · 18天前").activeMinutes == 25920L)
        check(GreetingFacts.read("08:34").distanceKm == null)
        check(GreetingFacts.read("999999999999999999999天前").activeMinutes == null)
    }

    private fun copyNode(
        node: NodeSnapshot, children: List<NodeSnapshot> = node.children,
        text: String? = node.text, forward: Boolean? = node.canScrollForward,
        backward: Boolean? = node.canScrollBackward, clickable: Boolean = node.clickable,
        scrollable: Boolean = node.scrollable
    ) = NodeSnapshot(node.className, node.viewId, text, node.contentDescription,
        node.bounds, node.visibleToUser, clickable, children, node.truncated,
        enabled = node.enabled, editable = node.editable, password = node.password,
        scrollable = scrollable, selected = node.selected, canScrollForward = forward,
        canScrollBackward = backward)

    private fun NodeSnapshot.all(): Sequence<NodeSnapshot> = sequence {
        yield(this@all)
        children.forEach { yieldAll(it.all()) }
    }

    private fun viewport(start: Int, count: Int, forward: Boolean, excluded: Set<Int> = emptySet(),
                         read: Set<Int> = emptySet(), scrollable: Boolean = true): NodeSnapshot {
        val root = fixture("greeting-list")
        fun replace(node: NodeSnapshot): NodeSnapshot {
            if (node.viewId == "com.immomo.momo:id/listview") {
                val rows = node.children.filter { row ->
                    row.all().any { it.viewId == "com.immomo.momo:id/hilist_tv_red" && it.visibleToUser }
                }.take(count).mapIndexed { index, row ->
                    val number = start + index
                    fun anonymize(n: NodeSnapshot): NodeSnapshot {
                        val newText = when (n.viewId) {
                            "com.immomo.momo:id/userlist_item_tv_name" -> "用户$number"
                            "com.immomo.momo:id/hilist_tv_msgcontent" -> "招呼$number"
                            "com.immomo.momo:id/hi_message_timestamp" ->
                                if (number in excluded) "50km · 1小时前" else "1km · 1分钟前"
                            else -> n.text
                        }
                        return copyNode(n, n.children.filterNot {
                            number in read && it.viewId == "com.immomo.momo:id/hilist_tv_red"
                        }.map(::anonymize), newText)
                    }
                    copyNode(anonymize(row), clickable = false)
                }
                check(rows.size == count)
                return copyNode(node, rows, forward = forward, backward = start > 1, scrollable = scrollable)
            }
            return copyNode(node, node.children.map(::replace))
        }
        return replace(root)
    }

    private fun messagesPage(): NodeSnapshot {
        fun node(id: String, kind: String, bounds: ScreenBounds, children: List<NodeSnapshot> = emptyList(),
                 text: String? = null, selected: Boolean = false) =
            NodeSnapshot("android.widget.$kind", "com.immomo.momo:id/$id", text, null,
                bounds, true, false, children, false, enabled = true, selected = selected)
        return node("root", "FrameLayout", window, listOf(
            node("tablayout_id", "LinearLayout", ScreenBounds(0, 0, 720, 150), listOf(
                node("tab_title", "TextView", ScreenBounds(10, 20, 120, 80), text = "消息", selected = true)
            )),
            node("pagertabcontent", "ViewPager", ScreenBounds(0, 150, 720, 1600), listOf(
                node("recyclerview", "RecyclerView", ScreenBounds(0, 150, 720, 1600))
            ))
        ))
    }

    /** Deliberately retained across root instances to model process restart. The actual encrypted
     * CAS, task-completion and write-failure contract is covered by ConversationDataTest. */
    private class RoundMemory : VisitRounds {
        val saved = mutableListOf<VisitCheckpoint>()
        val sent = mutableSetOf<String>()
        var checkpoint: VisitRoundCheckpoint? = null
        var loseCompletionAcknowledgement = false
        // Simulate the data owner's already-proven outstanding reply obligation.
        val retained = mutableSetOf<String>()
        override fun pendingVisits(owner: String, platform: String) =
            saved.filter { it.owner == owner && it.platform == platform }
        override fun rememberVisit(visit: VisitCheckpoint): VisitCheckpoint = visit.also { saved += it }
        override fun bindVisit(visit: VisitCheckpoint, contactId: String): VisitCheckpoint {
            val i = saved.indexOfFirst { it.taskId == visit.taskId }
            check(i >= 0 && (saved[i].contactId == null || saved[i].contactId == contactId))
            return saved[i].copy(contactId = contactId).also { saved[i] = it }
        }
        override fun clearVisit(visit: VisitCheckpoint, completed: Boolean) =
            if (visit.taskId in retained) completed else saved.remove(visit)
        override fun lookupContactId(platform: String, nickname: String): String? = error("Greeting must not look up a nickname")
        override fun rememberIdentity(platform: String, nickname: String, contactId: String) = error("Greeting must not store a nickname")
        override fun roundCheckpoint(owner: String, platform: String) =
            checkpoint?.takeIf { it.owner == owner && it.platform == platform }
        override fun commitRound(expected: VisitRoundCheckpoint?, next: VisitRoundCheckpoint?,
                                 completedVisit: VisitCheckpoint?): Boolean {
            if (checkpoint == next && (completedVisit == null || completedVisit !in saved ||
                    completedVisit.taskId in retained)) return true
            if (checkpoint != expected) return false
            if (completedVisit != null) {
                check((completedVisit.replyTaskId ?: completedVisit.taskId) in sent)
                check(completedVisit in saved)
                if (completedVisit.taskId !in retained) check(saved.remove(completedVisit))
            }
            checkpoint = next
            if (completedVisit != null && loseCompletionAcknowledgement) {
                loseCompletionAcknowledgement = false
                error("simulated lost durable commit acknowledgement")
            }
            return true
        }
    }

    /** Drives the actual root business and shared component return. Conversation results are
     * controlled at the existing public child contract, not fabricated as device/AI evidence. */
    private inner class RoundHarness(
        settings: GreetingSettings,
        private val screens: List<NodeSnapshot>,
        private val failed: Set<String> = emptySet(),
        val data: RoundMemory = RoundMemory(),
        private val noReply: Set<String> = emptySet(),
        private val asynchronousReturn: Boolean = false
    ) {
        private var sequence = 1L
        private var index = 0
        private var arrived = false
        var evidence = page(screens.first())
        private var revision = 1L
        private fun status() = evidence.finishedStatus.copy(windowRevision = revision)
        val selected = mutableListOf<String>()
        var swipes = 0
        var returns = 0
        var unresolvedArrival = false
        private var returnActionId: String? = null
        private val returnWaitEntered = java.util.concurrent.CountDownLatch(1)
        private val returnWaitFacts = java.util.concurrent.CopyOnWriteArrayList<TransactionAction.Fact>()
        private val returnTimeline = java.util.concurrent.CopyOnWriteArrayList<String>()
        var released: GreetingRoundOutcome? = null
        val saved get() = data.saved
        private val live = { released == null }
        private fun nextFact(): PageSnapshot {
            sequence++
            val root = if (!arrived) screens[index] else messagesPage().let {
                if (!unresolvedArrival) it else copyNode(it, it.children + NodeSnapshot(
                    "androidx.recyclerview.widget.RecyclerView", "com.immomo.momo:id/listview",
                    null, null, ScreenBounds(0, 150, 720, 1600), true, false, emptyList(), false,
                    enabled = false))
            }
            val current = status()
            evidence = page(root).copy(version = sequence, capturedAtMillis = sequence * 600,
                sampledStatus = current, finishedStatus = current)
            return evidence
        }
        private val platform = Proxy.newProxyInstance(AccessibilityClient::class.java.classLoader,
            arrayOf(AccessibilityClient::class.java)) { _, method, _ ->
            when (method.name) {
                "status" -> status()
                "requirePageFact" -> null // next step receives a real fixture from the source
                "readPage", "receivePageFact" -> AccessibilityReadResult.Success(nextFact())
                "validateActionWindow" -> AccessibilityReadResult.Success(null)
                else -> error("Unexpected greeting platform call: ${method.name}")
            }
        } as AccessibilityClient
        private val gesture = object : GestureApi {
            override fun coordinates() = GestureCoordinateContext(0, 720, 1600, 1f, 0)
            override fun submit(request: GestureIntentRequest, guard: GestureRequestGuard,
                                listener: GestureListener): Boolean {
                val area = when (val intent = request.intent) {
                    is GestureIntent.Tap -> intent.targetBounds
                    is GestureIntent.VerticalSwipe -> intent.viewport
                    else -> error("Unexpected greeting gesture")
                }
                check(guard.dispatchIfAllowed(request, area, 0) { mark -> mark(); true })
                when (val intent = request.intent) {
                    is GestureIntent.VerticalSwipe -> {
                        check(intent.direction == VerticalSwipeDirection.UP && index + 1 < screens.size)
                        index++; swipes++
                    }
                    is GestureIntent.Tap -> {
                        val back = checkNotNull(GreetingList.read(evidence)?.back).bounds
                        check(intent.targetBounds.left == back.left && intent.targetBounds.right == back.right)
                        arrived = true; returns++; returnActionId = request.id
                    }
                    else -> error("Unexpected greeting gesture")
                }
                revision++
                fun receipt() {
                    listener.onResult(GestureResult(request.id, GestureStatus.COMPLETED))
                    listener.onDrained(request.id)
                }
                if (asynchronousReturn && request.intent is GestureIntent.Tap) {
                    Thread {
                        check(returnWaitEntered.await(5, java.util.concurrent.TimeUnit.SECONDS))
                        receipt()
                    }.apply { isDaemon = true; start() }
                } else receipt()
                return true
            }
            override fun cancel(id: String) = false
            override fun close() = Unit
        }
        val business = ReceivedGreetingsBusiness(platform, gesture, data, { settings },
            { _, entry, request -> child(entry, request) },
            factClock = { evidence.capturedAtMillis },
            observe = { reason, _, _ ->
                if (reason == "ROUND_COMPLETE" || reason == "ROUND_DEFERRED") {
                    check(arrived && returnActionId != null)
                    returnTimeline += "ROUND_END"
                    released = if (reason == "ROUND_COMPLETE") GreetingRoundOutcome.COMPLETE else GreetingRoundOutcome.DEFERRED
                }
            },
            observeAction = { fact ->
                if (fact.actionId == returnActionId && fact.eventType in setOf("WAIT_STARTED", "WAIT_ENDED")) {
                    returnWaitFacts += fact
                    returnTimeline += fact.eventType
                    if (fact.eventType == "WAIT_STARTED") returnWaitEntered.countDown()
                }
            })

        private fun child(entry: ConversationEntry, request: MessageRequest): ConversationTransaction {
            val mode = request.mode as MessageMode.Generated
            val visit = saved.single { (it.replyTaskId ?: it.taskId) == request.taskId }
            check(!mode.includeHistory && entry.expectedContactId == visit.contactId)
            check(!entry.captureListAvatar && entry.matchedContactId == null)
            check(entry.browsePersonalDynamics == (visit.contactId == null))
            return object : ConversationTransaction {
                override fun execute(live: () -> Boolean): ConversationResult {
                    check(live() && entry.sourceMatches(evidence))
                    val target = checkNotNull(entry.locateSelected(evidence))
                    val expected = checkNotNull(GreetingList.read(evidence)?.rows?.single { it.name == entry.peerName })
                    check(target.row === expected.target && target.region == expected.targetRegion && target.avatar == null)
                    selected += entry.peerName
                    entry.onCapturedIdentity("id-" + entry.peerName.removePrefix("用户").padStart(4, '0'))
                    val prior = request.taskId in data.sent
                    val skipped = entry.peerName in noReply && !prior
                    val success = prior || skipped || entry.peerName !in failed
                    if (success && !skipped) data.sent += request.taskId
                    val result = ConversationResult(
                        if (prior) ConversationOutcome.ALREADY_COMPLETED
                        else if (skipped) ConversationOutcome.NO_REPLY
                        else if (success) ConversationOutcome.SENT else ConversationOutcome.SEND_UNKNOWN,
                        if (skipped) "CURRENT_RANGE_NO_TEXT" else if (success) "CONFIRMED" else "UNKNOWN", true)
                    return result
                }
            }
        }

        fun step() { check(released == null); business.execute(nextFact(), live) }

        fun run() {
            check(business.admissionRejection(evidence) == null)
            check(business.admissionRejection(page(messagesPage())) != null)
            repeat(80) { if (released == null) step() }
            check(released != null && returns == 1)
            val actionId = checkNotNull(returnActionId)
            if (asynchronousReturn) {
                check(returnTimeline == listOf("WAIT_STARTED", "WAIT_ENDED", "ROUND_END"))
                check(returnWaitFacts.size == 2)
                val started = returnWaitFacts[0]
                val ended = returnWaitFacts[1]
                check(started.actionId == actionId && ended.actionId == actionId)
                check(started.origin != null && started.origin == ended.origin)
                check(started.reason == "AWAIT_ACTION_RECEIPT" && started.waitLimitMs == 8000L)
                check(started.status == null && ended.status == GestureStatus.COMPLETED)
                check(ended.reason == GestureStatus.COMPLETED.name && !ended.faultConfirmed)
            } else {
                check(returnWaitFacts.isEmpty())
                check(returnTimeline == listOf("ROUND_END"))
            }
        }
    }

    @Test fun normalRoundStopsAtFiveOrActualBottomAndZeroHasNoCountLimit() {
        val first = viewport(1, 3, true, scrollable = false)
        val second = viewport(4, 3, false)
        val limited = RoundHarness(GreetingSettings(roundLimit = 5), listOf(first, second),
            asynchronousReturn = true)
        limited.run()
        check(limited.selected == (1..5).map { "用户$it" } && limited.swipes == 1)
        check(limited.saved.isEmpty() && limited.released == GreetingRoundOutcome.COMPLETE)
        val fewer = RoundHarness(GreetingSettings(roundLimit = 5), listOf(viewport(1, 3, false)))
        fewer.run()
        check(fewer.selected.size == 3 && fewer.swipes == 0 && fewer.released == GreetingRoundOutcome.COMPLETE)
        val skipped = RoundHarness(GreetingSettings(roundLimit = 2), listOf(viewport(1, 3, false)),
            noReply = setOf("用户1"))
        skipped.run()
        check(skipped.selected == listOf("用户1", "用户2", "用户3"))
        check(skipped.saved.isEmpty() && skipped.data.sent.size == 2 &&
            skipped.released == GreetingRoundOutcome.COMPLETE)
        val unlimited = RoundHarness(GreetingSettings(roundLimit = 0), listOf(first, second))
        unlimited.run()
        check(unlimited.selected == (1..6).map { "用户$it" } && unlimited.released == GreetingRoundOutcome.COMPLETE)
        val empty = RoundHarness(GreetingSettings(roundLimit = 5), listOf(viewport(1, 0, false)))
        empty.run()
        check(empty.selected.isEmpty() && empty.released == GreetingRoundOutcome.COMPLETE)

        // Positive inbox evidence plus an unexcluded greeting candidate is
        // not a confirmed return; completing it later must not re-dispatch.
        val uncertain = RoundHarness(GreetingSettings(roundLimit = 1), listOf(viewport(1, 0, false)))
        uncertain.unresolvedArrival = true
        repeat(8) { if (uncertain.returns == 0) uncertain.step() }
        check(uncertain.returns == 1 && uncertain.released == null)
        check(!GreetingList.matches(uncertain.evidence) && !GreetingList.excludes(uncertain.evidence))
        check(com.freedom.transactions.page.messageInboxWorkspace(uncertain.evidence, requireRows = false) != null)
        uncertain.unresolvedArrival = false
        repeat(8) { if (uncertain.released == null) uncertain.step() }
        check(uncertain.released == GreetingRoundOutcome.COMPLETE && uncertain.returns == 1)
    }

    @Test fun skippedReadAndFilteredRowsNeverOpenAndUnknownSendDoesNotCount() {
        val first = viewport(1, 3, true, excluded = setOf(2), read = setOf(1))
        val second = viewport(4, 3, false)
        val h = RoundHarness(GreetingSettings(activeMinutes = 5, maxDistanceKm = 5, roundLimit = 2),
            listOf(first, second), failed = setOf("用户3"))
        h.run()
        check(h.selected == listOf("用户3", "用户4", "用户5"))
        check(h.saved.size == 1 && h.saved.single().contactId == "id-0003")
        check(h.released == GreetingRoundOutcome.DEFERRED)
    }

    @Test fun interruptedRoundRestoresOriginalFivePersonTargetAndCountsRemainingTwo() {
        val memory = RoundMemory()
        val original = RoundHarness(GreetingSettings(roundLimit = 5),
            listOf(viewport(1, 3, true)), data = memory)
        repeat(6) { original.step() }
        val savedRound = checkNotNull(memory.checkpoint)
        check(GreetingRound.restore(savedRound).count == 3)
        check(memory.sent.size == 3 && memory.saved.isEmpty())
        // Settings edited during interruption must not rewrite the admitted round.
        val restarted = RoundHarness(GreetingSettings(roundLimit = 99),
            listOf(viewport(4, 3, false)), data = memory)
        restarted.run()
        check(restarted.selected == listOf("用户4", "用户5"))
        check(memory.sent.size == 5 && memory.checkpoint == null && memory.saved.isEmpty())
        check(restarted.released == GreetingRoundOutcome.COMPLETE)
    }

    @Test fun normalTraversalRestoresReadVisitWithoutPrioritySearchOrDuplicateSend() {
        val memory = RoundMemory()
        val first = RoundHarness(GreetingSettings(roundLimit = 2),
            listOf(viewport(2, 1, false)), data = memory)
        first.step() // Child returned and recorded its send, before the parent accounts for it.
        check(memory.sent.size == 1 && memory.saved.size == 1)
        check(GreetingRound.restore(checkNotNull(memory.checkpoint)).count == 0)
        val restarted = RoundHarness(GreetingSettings(roundLimit = 9),
            listOf(viewport(1, 3, false, read = setOf(2))), data = memory)
        restarted.run()
        check(restarted.selected == listOf("用户1", "用户2"))
        check(memory.sent.size == 2 && memory.saved.isEmpty() && memory.checkpoint == null)

        // At the real root/child contract, a deferred visit can later return
        // SENT for its canonical original task. Account exactly once and clear
        // the original visit, not a fabricated second task.
        val pending = RoundMemory()
        val deferred = RoundHarness(GreetingSettings(roundLimit = 1),
            listOf(viewport(1, 1, false)), failed = setOf("用户1"), data = pending)
        deferred.step()
        deferred.step()
        check(pending.sent.isEmpty() && pending.saved.size == 1)
        check(GreetingRound.restore(checkNotNull(pending.checkpoint)).count == 0)
        val original = pending.saved.single().copy(replyTaskId = "original-reply")
        pending.saved[0] = original
        val recovered = RoundHarness(GreetingSettings(roundLimit = 1),
            listOf(viewport(1, 1, false, read = setOf(1))), data = pending)
        recovered.step()
        recovered.step()
        check(pending.sent == setOf("original-reply") && pending.saved.isEmpty())
        check(GreetingRound.restore(checkNotNull(pending.checkpoint)).count == 1)
        recovered.run()
        check(recovered.selected == listOf("用户1") && pending.checkpoint == null)
    }

    @Test fun durableCountLostAcknowledgementReloadsWithoutOpeningAnotherConversation() {
        val memory = RoundMemory()
        val h = RoundHarness(GreetingSettings(roundLimit = 1),
            listOf(viewport(1, 3, false)), data = memory)
        h.step()
        memory.loseCompletionAcknowledgement = true
        h.step()
        check(memory.saved.isEmpty() && GreetingRound.restore(checkNotNull(memory.checkpoint)).count == 1)
        h.run()
        check(h.selected == listOf("用户1") && memory.sent.size == 1 && memory.checkpoint == null)
    }

    @Test fun retainedReplyObligationYieldsAndLostAccountingAckDoesNotCountTwice() {
        val memory = RoundMemory()
        val h = RoundHarness(GreetingSettings(roundLimit = 2),
            listOf(viewport(1, 3, false)), data = memory)
        h.step()
        val original = memory.saved.single()
        memory.retained += original.taskId
        memory.loseCompletionAcknowledgement = true
        h.step()
        check(GreetingRound.restore(checkNotNull(memory.checkpoint)).count == 1)
        check(memory.saved.single() == original)
        h.run()
        check(h.selected == listOf("用户1", "用户2"))
        check(memory.saved.single() == original && h.released == GreetingRoundOutcome.DEFERRED)
        check(memory.sent.size == 2 && memory.checkpoint == null)

        // A later legal traversal consumes the data owner's canonical next batch.
        // The already counted contact is not visited repeatedly within this round.
        val rebound = original.copy(replyTaskId = "next-batch", ownsContinuedReply = true)
        memory.saved[0] = rebound
        memory.retained.clear()
        val resumed = RoundHarness(GreetingSettings(roundLimit = 1),
            listOf(viewport(1, 2, false, read = setOf(1))), data = memory)
        resumed.step()
        resumed.step()
        check(resumed.selected == listOf("用户1"))
        check(GreetingRound.restore(checkNotNull(memory.checkpoint)).count == 1)
        check("next-batch" in memory.sent && memory.saved.isEmpty())
        resumed.run()
        check(resumed.released == GreetingRoundOutcome.COMPLETE)
    }

    @Test fun completedContinuationCountsAfterRestartButHistoricalAliasDoesNot() {
        for (owned in listOf(true, false)) {
            val memory = RoundMemory()
            val initial = RoundHarness(GreetingSettings(roundLimit = 1),
                listOf(viewport(1, 1, false)), data = memory)
            initial.step()
            val original = memory.saved.single()
            memory.retained += original.taskId
            initial.run()
            check(memory.saved.single() == original && memory.checkpoint == null)

            val canonical = if (owned) "next-batch" else "historical-alias"
            memory.saved[0] = original.copy(replyTaskId = canonical, ownsContinuedReply = owned)
            memory.retained.clear()
            val screen = listOf(viewport(1, 1, false, read = setOf(1)))
            if (owned) {
                // New batch really completes, then the parent is interrupted before counting.
                val interrupted = RoundHarness(GreetingSettings(roundLimit = 1), screen, data = memory)
                interrupted.step()
                check(canonical in memory.sent)
                check(GreetingRound.restore(checkNotNull(memory.checkpoint)).count == 0)
            } else {
                // An independent historical send is not a new reply in this round.
                memory.sent += canonical
            }
            val restarted = RoundHarness(GreetingSettings(roundLimit = 1), screen, data = memory)
            restarted.step()
            memory.loseCompletionAcknowledgement = true
            restarted.step()
            check(GreetingRound.restore(checkNotNull(memory.checkpoint)).count == if (owned) 1 else 0)
            check(memory.saved.isEmpty())
            restarted.run()
            check(restarted.selected == listOf("用户1") && memory.checkpoint == null)
            check(memory.sent.size == 2)
        }
    }

    @Test fun pendingVisitNotEncounteredIsRetainedAndClosingRoundDoesNotRestart() {
        val memory = RoundMemory()
        val first = RoundHarness(GreetingSettings(roundLimit = 5),
            listOf(viewport(1, 1, false)), failed = setOf("用户1"), data = memory)
        first.step()
        first.step()
        check(memory.saved.size == 1 && memory.sent.isEmpty())
        val resumed = RoundHarness(GreetingSettings(roundLimit = 5),
            listOf(viewport(2, 0, false)), data = memory)
        resumed.run()
        check(resumed.selected.isEmpty() && memory.saved.size == 1 && memory.checkpoint == null)
        check(resumed.released == GreetingRoundOutcome.DEFERRED)
        val closing = GreetingRound.start("received-greetings", "com.immomo.momo", GreetingSettings(roundLimit = 5))
        memory.checkpoint = closing.closingCheckpoint(GreetingRoundOutcome.DEFERRED)
        val returnOnly = RoundHarness(GreetingSettings(roundLimit = 99),
            listOf(viewport(1, 3, false)), data = memory)
        returnOnly.run()
        check(returnOnly.selected.isEmpty() && memory.saved.size == 1 && memory.checkpoint == null)
    }

    @Test fun changedPreviewRequiresVerifiedBindingAndUnboundOrAmbiguousNameIsNotRecovered() {
        val list = checkNotNull(GreetingList.read(page(viewport(1, 2, false, read = setOf(1)))))
        val row = list.rows.first()
        val work = GreetingRound.start("received-greetings", "com.immomo.momo", GreetingSettings())
        val old = VisitCheckpoint("received-greetings", "com.immomo.momo", "task-1",
            row.nameKey, "a".repeat(64))
        check(work.select(list, listOf(old))?.row?.name == "用户2")
        val bound = old.copy(contactId = "id-0001")
        val selected = checkNotNull(work.select(list, listOf(bound)))
        check(selected.row.name == "用户1" && selected.visit == bound)
        check(work.select(list, listOf(bound, bound.copy(taskId = "task-2")))?.row?.name == "用户2")
    }

    @Test fun passiveEntryDoesNotReadOrStartWorkerUntilCurrentStructureMatches() {
        val first = page(fixture("greeting-list"))
        val caller = Thread.currentThread()
        val workerEntered = java.util.concurrent.CountDownLatch(1)
        val reads = java.util.concurrent.atomic.AtomicInteger()
        var closed = false
        lateinit var receiver: PageFactObserver
        val platform = Proxy.newProxyInstance(AccessibilityClient::class.java.classLoader,
            arrayOf(AccessibilityClient::class.java)) { _, method, args ->
            when (method.name) {
                "subscribePageFacts" -> {
                    receiver = args[0] as PageFactObserver
                    AccessibilityReadResult.Success(AutoCloseable { closed = true })
                }
                "status" -> if (Thread.currentThread() === caller) first.finishedStatus else {
                    // Prove that the local worker was actually created, then make its
                    // initial fact stale before it can run a task or call Android Looper.
                    workerEntered.countDown()
                    first.finishedStatus.copy(windowRevision = first.finishedStatus.windowRevision + 1)
                }
                "readPage" -> { reads.incrementAndGet(); error("Idle entry must not collect nodes") }
                else -> error("Unexpected platform call: ${method.name}")
            }
        } as AccessibilityClient
        val business = ReceivedGreetingsBusiness(platform, unused(GestureApi::class.java), unused(VisitRounds::class.java), { error("Unexpected settings") }, { _, _, _ -> error("Unexpected conversation") })
        check(business.admissionRejection(first) == null)
        val unrelated = first.copy(nodes = NodeSnapshot("android.widget.FrameLayout", null, null, null,
            first.window.bounds, true, false, emptyList(), false))
        check(business.admissionRejection(unrelated) != null)
        // Missing entry evidence is not departure; a selected foreign root is.
        check(!business.departureConfirmed(unrelated))
        val otherTab = NodeSnapshot("android.widget.FrameLayout",
            "com.immomo.momo:id/maintab_layout_nearby", null, null, first.window.bounds,
            true, false, emptyList(), false, selected = true)
        val rootNav = NodeSnapshot("android.widget.FrameLayout",
            "com.immomo.momo:id/maintab_bottom_container", null, null, first.window.bounds,
            true, false, listOf(otherTab), false)
        check(business.departureConfirmed(first.copy(nodes = rootNav)))
        check(!business.departureConfirmed(first.copy(nodes = rootNav,
            finishedStatus = first.finishedStatus.copy(windowRevision = first.finishedStatus.windowRevision + 1))))
        val subscription = business.start { true }
        try {
            receiver.onFact(AccessibilityReadResult.Success(unrelated))
            receiver.onFact(AccessibilityReadResult.Partial(first.copy(partialReason = ReadRejection.STALE), ReadRejection.STALE))
            receiver.onFact(AccessibilityReadResult.Rejected(ReadRejection.BUSY))
            check(!workerEntered.await(100, java.util.concurrent.TimeUnit.MILLISECONDS))
            check(reads.get() == 0)
            receiver.onFact(AccessibilityReadResult.Success(first))
            check(workerEntered.await(3, java.util.concurrent.TimeUnit.SECONDS))
            check(reads.get() == 0)
        } finally {
            subscription.close()
        }
        check(closed)
    }

}
