package com.freedom.application.runtime

import com.freedom.adapters.social.momo.MomoNavigationController
import com.freedom.adapters.social.momo.MomoDynamicCardSelector
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.adapters.social.momo.MomoDetailStructureNode
import com.freedom.adapters.social.momo.MomoDynamicDetailFingerprintPolicy
import com.freedom.adapters.social.momo.MomoDynamicDetailFingerprintSignals
import com.freedom.adapters.social.momo.MomoVideoViewerFingerprintSignals
import com.freedom.adapters.social.momo.MomoChatListSessionPolicy
import com.freedom.adapters.social.momo.MomoChatPageClassifier
import com.freedom.adapters.social.momo.MomoChatPageSignals
import com.freedom.adapters.social.momo.MomoChatPageType
import com.freedom.app.registerEntryPageRoutes
import com.freedom.core.accessibility.events.AccessibilityEventEnvelope
import com.freedom.core.runtime.PageFingerprint
import com.freedom.core.runtime.PageObservationCoordinator
import com.freedom.core.runtime.ScheduledTask
import com.freedom.core.runtime.TaskScheduler
import com.freedom.core.runtime.ModeRuntimePort
import com.freedom.core.runtime.PageRuntimeLifecycle
import com.freedom.core.runtime.RunMode
import com.freedom.core.runtime.RunStateRepository
import com.freedom.core.runtime.RuntimeLogSink
import com.freedom.core.runtime.TaskCoordinator
import com.freedom.core.runtime.TaskLease
import com.freedom.core.runtime.UiOperationOwnershipCoordinator
import java.util.ArrayDeque
import org.junit.Assert.*
import org.junit.Test

/** Shared production coordinator regression: READY alone must not strand the business owner. */
class PageRecoveryHandoffTest {
    private class State : RunStateRepository {
        private var requested = true
        override fun isRunRequested() = requested
        override fun setRunRequested(requested: Boolean) { this.requested = requested }
    }

    private class Owner(
        override val mode: RunMode,
        private val tasks: TaskCoordinator,
        private val clock: RunGenerationClock
    ) : ModeRuntimePort {
        var starts = 0
        var preparationRetries = 0
        var stops = 0
        var rejectNextNotice = false
        val recovered = mutableListOf<String>()
        var lastGuard: (() -> Boolean)? = null

        override fun onRunStarted(taskId: String, retry: Boolean): Boolean {
            if (retry) preparationRetries++ else starts++
            return tasks.tryAcquire(taskId, clock.current()) != null
        }

        override fun onPageRecovered(taskId: String, isCurrent: () -> Boolean): Boolean {
            assertTrue(isCurrent())
            if (rejectNextNotice) {
                rejectNextNotice = false
                return false
            }
            recovered += taskId
            lastGuard = isCurrent
            return true
        }

        override fun onRunStopped(reason: String) { stops++ }
        override fun onAccessibilityServiceConnected() = Unit
        override fun onAccessibilityServiceDisconnected() = Unit
        override fun onTargetApplicationEvent(event: AccessibilityEventEnvelope) = Unit
    }

    private class Fixture {
        val state = State()
        val clock = RunGenerationClock()
        val tasks = TaskCoordinator(UiOperationOwnershipCoordinator())
        val ai = Owner(RunMode.AI_REPLY, tasks, clock)
        val browse = Owner(RunMode.ACCOUNT_BROWSE, tasks, clock)
        val notices = ArrayDeque<() -> Unit>()
        val diagnosticEvents = mutableListOf<com.freedom.core.logging.RunDiagnosticInput>()
        var observationRequests = 0
        val coordinator = RunSessionCoordinator(
            state = state,
            runtimes = mapOf(ai.mode to ai, browse.mode to browse),
            log = RuntimeLogSink { },
            generationClock = clock,
            taskCoordinator = tasks,
            onObserveCurrentPage = { observationRequests++ },
            scheduleRecoveryNotification = { notices.addLast(it) },
            onDiagnosticLog = { diagnosticEvents += it }
        )
        init { coordinator.synchronizeRunRequest() }

        fun start(taskId: String, mode: RunMode): TaskLease {
            assertEquals(PageRuntimeLifecycle.READY,
                coordinator.routeIndependentPageTask(mode, taskId)?.lifecycle)
            return requireNotNull(tasks.currentLease())
        }

        fun unknown() {
            coordinator.reconcileUnclassifiedPage(clock.current(), false)
            assertEquals(PageRuntimeLifecycle.UNCLASSIFIED, coordinator.currentPageRuntimeSession()?.lifecycle)
            assertNull(coordinator.currentWriteRoute())
        }

        fun verifiedNestedPage() { coordinator.reconcileUnclassifiedPage(clock.current(), true) }

        fun drain() {
            while (notices.isNotEmpty()) notices.removeFirst().invoke()
        }
    }

@Test fun ordinaryDynamicStructureAndResidualTapRegionsReplayRealFeedCards() {
        // 2026-12-04 AutoJs6 files 23_12_25, 23_13_24, 23_13_42, 23_13_51, 23_15_05.
        // All 16 direct children of the visible dynamic RecyclerView, including clipped rows.
        // GZIP of anonymous preorder facts: !time/card expected; kind flags childCount l t r b.
        // Flags: visible=1, enabled=2, click=4, other interaction=8 (long-click-only,
        // not a co-located long press on a clickable control). No text, IDs, names or payload.
        // The 11-27 file is greetings, not part of this feed corpus.
        val encoded = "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"
        val raw = java.util.zip.GZIPInputStream(java.util.Base64.getDecoder().decode(encoded).inputStream())
            .bufferedReader(Charsets.UTF_8).use { it.readText() }
        val sha = java.security.MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        assertEquals("bb8518552ec0ee9864ac4a855c1408be4698caf974fcbdb1f7e56e412bee875e", sha)
        val kinds = mapOf("F" to "FrameLayout", "G" to "ViewGroup", "I" to "ImageView",
            "T" to "TextView", "V" to "View", "L" to "LinearLayout", "X" to "Other")
        val policy = MomoDynamicCardSelector
        fun overlaps(a: ScreenRect, b: ScreenRect): Boolean =
            !a.isEmpty && !b.isEmpty && a.left < b.right && b.left < a.right &&
                a.top < b.bottom && b.top < a.bottom
        var total = 0
        var ordinary = 0
        var eligible = 0
        var retainedMedia = 0
        for (section in raw.trim().split("!").filter { it.isNotBlank() }) {
            val lines = section.trim().lines()
            val header = lines.first().split(' ')
            val expected = header[1] == "1"
            var cursor = 1
            val facts = mutableListOf<MomoDynamicCardSelector.CardNodeFact>()
            fun visit(path: List<Int>) {
                val values = lines[cursor++].split(' ')
                val flags = values[1].toInt()
                val count = values[2].toInt()
                val b = values.drop(3).map(String::toInt)
                facts += MomoDynamicCardSelector.CardNodeFact(path, kinds.getValue(values[0]),
                    ScreenRect(b[0], b[1], b[2], b[3]), flags and 1 != 0, flags and 2 != 0,
                    flags and 4 != 0, flags and 8 != 0, count)
                repeat(count) { visit(path + it) }
            }
            visit(emptyList())
            assertEquals(lines.size, cursor)
            assertEquals(header[0], expected, policy.isOrdinaryDynamic(facts, true))
            assertFalse(policy.isOrdinaryDynamic(facts, false))
            assertNull(policy.safeCardBounds(facts, false))
            val regions = policy.safeCardRegions(facts, true)
            val safe = policy.safeCardBounds(facts, true)
            if (!expected) {
                assertTrue(regions.isEmpty())
                assertNull(safe)
            } else {
                ordinary++
                // Corpus-specific role paths are the independent expected regions,
                // not the production matcher. All other card space is retained.
                val root = facts.first().bounds
                val media = facts.filter { it.path.size == 6 && it.path.take(3) == listOf(0, 0, 1) &&
                    it.kind == "FrameLayout" && it.clickable && it.visible && !it.bounds.isEmpty }
                val blockers = facts.filter { it.visible && !it.bounds.isEmpty &&
                    ((it.path.size > 3 && it.path.take(3) == listOf(0, 0, 0) &&
                        (it.clickable || it.otherInteraction || it.kind == "ImageView" || it.kind == "TextView")) ||
                        (it.path.size == 5 && it.path.take(4) == listOf(0, 0, 3, 0))) }
                for (tile in media) {
                    assertTrue(header[0], regions.any { region ->
                        region.left <= tile.bounds.left && region.top <= tile.bounds.top &&
                            region.right >= tile.bounds.right && region.bottom >= tile.bounds.bottom
                    })
                    retainedMedia++
                }
                regions.forEach { region ->
                    assertTrue(region.left >= root.left && region.top >= root.top &&
                        region.right <= root.right && region.bottom <= root.bottom)
                    assertTrue(header[0], blockers.none { overlaps(region, it.bounds) })
                }
                // Independent union-area oracle: partition the rectangle by the known
                // forbidden control edges. Every remaining area must be retained.
                val xs = (listOf(root.left, root.right) + blockers.flatMap {
                    listOf(it.bounds.left.coerceIn(root.left, root.right), it.bounds.right.coerceIn(root.left, root.right))
                }).distinct().sorted()
                val ys = (listOf(root.top, root.bottom) + blockers.flatMap {
                    listOf(it.bounds.top.coerceIn(root.top, root.bottom), it.bounds.bottom.coerceIn(root.top, root.bottom))
                }).distinct().sorted()
                var expectedArea = 0L
                for ((left, right) in xs.zipWithNext()) for ((top, bottom) in ys.zipWithNext()) {
                    val cell = ScreenRect(left, top, right, bottom)
                    if (blockers.none { overlaps(cell, it.bounds) }) expectedArea += cell.width.toLong() * cell.height
                }
                assertEquals(header[0], expectedArea, regions.sumOf { it.width.toLong() * it.height })
                regions.forEachIndexed { index, region ->
                    assertTrue(regions.drop(index + 1).none { overlaps(region, it) })
                }
                // The existing 75%/18% admission dimensions are unchanged (720x1600).
                if (root.width >= 540 && root.height >= 288) {
                    eligible++
                    assertNotNull(header[0], safe)
                    assertTrue(regions.contains(safe))
                }
                if (header[0] == "23_15_05/1") {
                    // Real nine-image/VIP card: the card's content is irrelevant to
                    // click eligibility. Generic clickable nodes are not forbidden controls.
                    assertEquals(9, media.size)
                    val tile = media.first()
                    val tileBounds = tile.bounds
                    val extraContent = MomoDynamicCardSelector.CardNodeFact(tile.path + 1, "TextView",
                        ScreenRect(tileBounds.left, tileBounds.top, tileBounds.left + 10, tileBounds.top + 10),
                        clickable = true)
                    val overlaid = facts.map { if (it == tile) it.copy(childCount = 2) else it } + extraContent
                    val changedPoster = facts.map { if (it.path == tile.path + 0) it.copy(kind = "View") else it }
                    val independentTile = facts.map { if (it == tile) it.copy(otherInteraction = true) else it }
                    val body = facts.single { it.path == listOf(0, 0, 1, 0) }
                    val changedBodyAction = facts.map { if (it == body) it.copy(otherInteraction = true) else it }
                    val arbitrary = facts + MomoDynamicCardSelector.CardNodeFact(listOf(99), "ViewGroup",
                        root, clickable = true)
                    val unknownContent = facts.map { if (it.path.size > 3 && it.path.take(3) == listOf(0, 0, 1))
                        it.copy(kind = "Unknown", clickable = true, otherInteraction = true) else it }
                    for (variant in listOf(overlaid, changedPoster, independentTile, changedBodyAction, arbitrary, unknownContent)) {
                        assertTrue(policy.isOrdinaryDynamic(variant, true))
                        assertEquals(regions, policy.safeCardRegions(variant, true))
                    }
                    // A real forbidden control, not an arbitrary clickable content node,
                    // must carve out its own region even when moved to the selected area.
                    val selected = requireNotNull(safe)
                    val avatar = facts.single { it.path == listOf(0, 0, 0, 0) }
                    val moved = facts.map { if (it == avatar) it.copy(bounds = selected) else it }
                    assertTrue(policy.isOrdinaryDynamic(moved, true))
                    val recomputed = policy.safeCardRegions(moved, true)
                    assertTrue(recomputed.isNotEmpty())
                    assertTrue(recomputed.none { overlaps(it, selected) })
                    assertTrue(policy.safeCardRegions(facts.map {
                        if (it == avatar) it.copy(bounds = root) else it
                    }, true).isEmpty())
                    assertEquals(regions, policy.safeCardRegions(facts.map {
                        if (it == avatar) it.copy(clickable = false) else it
                    }, true))
                    val identityIcon = facts.single { it.path == listOf(0, 0, 0, 1, 0, 1) }
                    assertEquals(regions, policy.safeCardRegions(facts.map {
                        if (it == identityIcon) it.copy(clickable = false) else it
                    }, true))
                    val footer = facts.single { it.path == listOf(0, 0, 3, 0, 1) }
                    val shiftedFooter = facts.map { if (it == footer) it.copy(bounds = selected) else it }
                    assertTrue(policy.isOrdinaryDynamic(shiftedFooter, true))
                    assertTrue(policy.safeCardRegions(shiftedFooter, true).none { overlaps(it, selected) })
                    val withoutFooter = facts.filterNot { it.path.take(3) == listOf(0, 0, 3) }
                    assertFalse(policy.isOrdinaryDynamic(withoutFooter, true))
                }
            }
            total++
        }
        assertEquals(16, total)
        assertEquals(11, ordinary)
        assertEquals(6, eligible)
        assertEquals(22, retainedMedia)
    }


    @Test fun homeRefreshTargetRequiresLiveExactBottomBarAndLabelGeometry() {
        // Redacted 182934-510 page-5: exact Home FrameLayout and its visible
        // text label inside the five-slot tabwidget. No fixed tap coordinate.
        val target = ScreenRect(0, 2194, 216, 2340)
        val label = ScreenRect(85, 2291, 131, 2325)
        val bar = ScreenRect(0, 2194, 1080, 2340)
        val display = ScreenRect(0, 0, 1080, 2340)
        fun accepted(
            exact: Boolean = true, sameWindow: Boolean = true, frame: Boolean = true,
            bottomBar: Boolean = true, clickable: Boolean = true,
            bounds: ScreenRect = target, labelBounds: ScreenRect = label,
            barBounds: ScreenRect = bar
        ) = MomoNavigationController.isVerifiedHomeTarget(exact, sameWindow, frame,
            bottomBar, clickable, bounds, labelBounds, barBounds, display, 1800, 2340)
        assertTrue(accepted())
        assertFalse(accepted(exact = false))
        assertFalse(accepted(sameWindow = false))
        assertFalse(accepted(frame = false))
        assertFalse(accepted(bottomBar = false))
        assertFalse(accepted(clickable = false))
        assertFalse(accepted(bounds = bar))
        assertFalse(accepted(labelBounds = ScreenRect(301, 2291, 347, 2325)))
        assertFalse(accepted(bounds = ScreenRect(0, 2194, 0, 2340)))
        assertFalse(accepted(barBounds = ScreenRect(0, 2194, 1080, 2350)))
    }

    @Test fun detailCommentPositionAndAuthorBadgesDoNotInvalidateStructuralIdentity() {
        // Anonymized complete device trees: single-image fault page-3/4/5/6 and
        // normal detail page-3. The exact control label is reconstructed from the screenshot;
        // the exported structural tree itself omits text.
        val policy = MomoDynamicDetailFingerprintPolicy
        fun n(path: List<Int>, kind: String, l: Int, t: Int, r: Int, b: Int,
              clickable: Boolean = false, text: String = "") =
            MomoDetailStructureNode(path, kind, ScreenRect(l, t, r, b), clickable, text)
        val shell = n(emptyList(), "FrameLayout", 0, 0, 1080, 2340)
        val wrapper = n(listOf(2), "ViewGroup", 0, 192, 1080, 2340)
        val list = n(listOf(2, 0), "RecyclerView", 0, 192, 1080, 2340)
        fun launcher(top: Int, index: Int): List<MomoDetailStructureNode> {
            val p = listOf(index)
            return listOf(
                n(p, "FrameLayout", 809, top, 1042, top + 115, true),
                n(p + 0, "ViewGroup", 857, top + 26, 994, top + 88),
                n(p + listOf(0, 0), "ImageView", 857, top + 26, 919, top + 88),
                n(p + listOf(0, 1), "TextView", 924, top + 31, 994, top + 83, text = "评论")
            )
        }
        for ((top, index) in listOf(2112 to 3, 1841 to 4)) {
            val controls = launcher(top, index)
            val facts = listOf(shell, wrapper, list) + controls
            val matched = policy.findCommentLaunchers(facts, list, 1080, 2340).single()
            assertEquals(controls.first(), matched)
            assertTrue(policy.sharesContentCommentShell(facts, list, matched, 1080, 2340))
            val headerAbsent = MomoDynamicDetailFingerprintSignals(
                packageMatches = true, snapshotComplete = true,
                authorAvatarEntry = false, followAction = false, overflowAction = false,
                mainContentList = true, fixedBottomCommentAction = true,
                headerControlsShareShell = false, commentActionOutsideContentList = true,
                alternateContentAndCommentShell = true
            )
            assertEquals("CONTENT_LIST_AND_EXTERNAL_COMMENT_SHELL", policy.matchedPath(headerAbsent))
            assertNull(policy.matchedPath(headerAbsent.copy(mainContentList = false)))
            assertNull(policy.matchedPath(headerAbsent.copy(fixedBottomCommentAction = false)))
            assertNull(policy.matchedPath(headerAbsent.copy(alternateContentAndCommentShell = false)))
            assertNull(policy.matchedPath(headerAbsent.copy(snapshotComplete = false)))
            assertNull(policy.matchedPath(headerAbsent.copy(packageMatches = false)))
            val duplicate = facts + launcher(top, 5)
            assertEquals(2, policy.findCommentLaunchers(duplicate, list, 1080, 2340).size)
            assertTrue(policy.findCommentLaunchers(facts.filterNot { it.text == "评论" },
                list, 1080, 2340).isEmpty())
            val inside = controls.map { it.copy(path = list.path + it.path) }
            assertTrue(policy.findCommentLaunchers(listOf(shell, wrapper, list) + inside,
                list, 1080, 2340).isEmpty())
            assertFalse(policy.sharesContentCommentShell(facts.filterNot { it == wrapper },
                list, matched, 1080, 2340))
            val otherShell = matched.copy(path = listOf(8, 4))
            assertFalse(policy.sharesContentCommentShell(facts, list, otherShell, 1080, 2340))
        }
        val author = n(listOf(0), "ViewGroup", 245, 94, 755, 198, true)
        val nameRow = n(listOf(0, 0), "ViewGroup", 245, 94, 530, 154)
        val name = n(listOf(0, 0, 0), "TextView", 245, 94, 450, 154, true)
        val metadata = n(listOf(0, 1), "TextView", 245, 154, 474, 198)
        val badgeShell = n(listOf(0, 0, 1), "LinearLayout", 460, 109, 530, 139)
        val badge = n(listOf(0, 0, 1, 0), "TextView", 460, 109, 530, 139, true)
        val noBadge = listOf(author, nameRow, name, metadata)
        val withBadge = noBadge + listOf(badgeShell, badge)
        assertTrue(policy.hasAuthorNameRows(author, noBadge))
        assertTrue(policy.hasAuthorNameRows(author, withBadge))
        assertTrue(policy.hasAuthorNameRows(author, withBadge + badge.copy(path = listOf(0, 0, 1, 1))))
        assertFalse(policy.hasAuthorNameRows(author, withBadge.filterNot { it == metadata }))
        assertFalse(policy.hasAuthorNameRows(author, withBadge.filterNot { it == name }))
        assertFalse(policy.hasAuthorNameRows(author,
            withBadge.map { if (it == metadata) it.copy(bounds = ScreenRect(245, 100, 474, 150)) else it }))
    }

    @Test fun dynamicDetailAlternateAndVideoPathsPreserveIndependentStructuralEvidence() {
        val ordinary = MomoDynamicDetailFingerprintSignals(
            packageMatches = true, snapshotComplete = true,
            authorAvatarEntry = true, followAction = true, overflowAction = true,
            mainContentList = true, fixedBottomCommentAction = true,
            headerControlsShareShell = true, commentActionOutsideContentList = true,
            alternateAuthorHeaderAndContentShell = true
        )
        val primary = "AUTHOR_HEADER_TRIO_AND_FIXED_BOTTOM_COMMENT"
        val alternate = "BACK_AUTHOR_HEADER_AND_SIBLING_CONTENT_LIST"
        assertEquals(primary, MomoDynamicDetailFingerprintPolicy.matchedPath(ordinary))
        // Real detail visits retain the sibling author header/list while the comment
        // launcher moves from the bottom band to 1841/2340 during comment loading.
        val moved = ordinary.copy(fixedBottomCommentAction = false, commentActionOutsideContentList = false)
        assertEquals(alternate, MomoDynamicDetailFingerprintPolicy.matchedPath(moved))
        assertEquals(alternate, MomoDynamicDetailFingerprintPolicy.matchedPath(
            moved.copy(authorAvatarEntry = false, headerControlsShareShell = false)))
        assertNull(MomoDynamicDetailFingerprintPolicy.matchedPath(moved.copy(
            alternateAuthorHeaderAndContentShell = false)))
        assertNull(MomoDynamicDetailFingerprintPolicy.matchedPath(moved.copy(mainContentList = false)))
        assertNull(MomoDynamicDetailFingerprintPolicy.matchedPath(moved.copy(snapshotComplete = false)))
        assertNull(MomoDynamicDetailFingerprintPolicy.matchedPath(moved.copy(packageMatches = false)))
        // 2026-12-05 01:32:30: left return + title, without a right action.
        val policy = MomoDynamicDetailFingerprintPolicy
        assertTrue(policy.locationHeaderMatches(2, true, 1, true, false))
        assertTrue(policy.locationHeaderMatches(3, true, 2, true, true))
        assertFalse(policy.locationHeaderMatches(2, false, 1, true, false))
        assertFalse(policy.locationHeaderMatches(2, true, 1, false, true))
        assertFalse(policy.locationHeaderMatches(3, true, 2, true, false))
        assertFalse(policy.locationHeaderMatches(3, true, 1, true, false))
        assertFalse(policy.locationHeaderMatches(4, true, 3, true, true))
        val video = MomoVideoViewerFingerprintSignals(
            packageMatches = true, snapshotComplete = true, videoActivityMatches = true,
            conflictingHome = false, fullScreenMedia = true, pairedTopTabs = true,
            topPublishEntry = true
        )
        assertEquals("FULL_SCREEN_MEDIA_AND_PAIRED_TOP_TABS",
            MomoDynamicDetailFingerprintPolicy.videoMatchedPath(video))
        assertEquals("FULL_SCREEN_MEDIA_AND_TOP_PUBLISH_ENTRY",
            MomoDynamicDetailFingerprintPolicy.videoMatchedPath(video.copy(pairedTopTabs = false)))
        assertNull(MomoDynamicDetailFingerprintPolicy.videoMatchedPath(video.copy(fullScreenMedia = false)))
        assertNull(MomoDynamicDetailFingerprintPolicy.videoMatchedPath(video.copy(
            pairedTopTabs = false, topPublishEntry = false)))
        assertNull(MomoDynamicDetailFingerprintPolicy.videoMatchedPath(video.copy(videoActivityMatches = false)))
        assertNull(MomoDynamicDetailFingerprintPolicy.videoMatchedPath(video.copy(conflictingHome = true)))
        assertNull(MomoDynamicDetailFingerprintPolicy.videoMatchedPath(video.copy(snapshotComplete = false)))
        assertNull(MomoDynamicDetailFingerprintPolicy.videoMatchedPath(video.copy(packageMatches = false)))
    }

    @Test fun readableNonScrollableInboxSupportsColdEntryAndBothIndependentPageSwitches() {
        // Redacted page-4/5/6 facts: one visible, enabled inbox RecyclerView with
        // positive bounds and nine children; bottom chat tab and bubble selected.
        // The device reports scrollable=false and neither directional scroll action.
        val scrollable = false
        val readable = MomoChatListSessionPolicy.isReadableInboxRecyclerView(
            boundsValid = true, enabled = true, childCount = 9
        )
        assertFalse(scrollable)
        assertTrue(readable)
        assertFalse(MomoChatListSessionPolicy.isReadableInboxRecyclerView(false, true, 9))
        assertFalse(MomoChatListSessionPolicy.isReadableInboxRecyclerView(true, false, 9))
        assertFalse(MomoChatListSessionPolicy.isReadableInboxRecyclerView(true, true, 0))
        val signals = MomoChatPageSignals(
            packageMatches = true,
            hasChatTab = true,
            messageTabSelected = true,
            hasSessionListHierarchy = true,
            hasInboxRecyclerView = readable
        )
        assertEquals(MomoChatPageType.CHAT_LIST, MomoChatPageClassifier.classify(signals))
        assertNotEquals(MomoChatPageType.CHAT_LIST,
            MomoChatPageClassifier.classify(signals.copy(hasInboxRecyclerView = false)))
        assertNotEquals(MomoChatPageType.CHAT_LIST,
            MomoChatPageClassifier.classify(signals.copy(messageTabSelected = false)))
        assertNotEquals(MomoChatPageType.CHAT_LIST,
            MomoChatPageClassifier.classify(signals.copy(hasSessionListHierarchy = false)))
        assertEquals(MomoChatPageType.UNKNOWN,
            MomoChatPageClassifier.classify(signals.copy(inspectionIncomplete = true)))
        assertEquals(MomoChatPageType.UNKNOWN,
            MomoChatPageClassifier.classify(signals.copy(packageMatches = false)))

        val router = PageObservationCoordinator(object : TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask =
                error("This regression uses independent observations, not a timer")
        })
        val pkg = "com.immomo.momo"
        router.registerEntryPageRoutes { pkg }
        val inbox = PageFingerprint(pkg, "", MomoChatPageClassifier.classify(signals).name)
        val browse = PageFingerprint(pkg, "", "DYNAMIC_FEED", "momo-dynamic-feed-v2")
        val pages = listOf(
            Triple(inbox, RunMode.AI_REPLY, "AI_REPLY_PRIVATE_MESSAGES"),
            Triple(browse, RunMode.ACCOUNT_BROWSE, "ACCOUNT_BROWSE")
        )
        assertNull(router.matchFingerprint(inbox.copy(semanticPage = "UNKNOWN")))
        for (startIndex in pages.indices) {
            val f = Fixture()
            val (firstFingerprint, firstMode, firstTask) = pages[startIndex]
            assertEquals("ENTRY:$firstTask", router.matchFingerprint(firstFingerprint))
            assertEquals(PageRuntimeLifecycle.READY,
                f.coordinator.routeIndependentPageTask(firstMode, firstTask)?.lifecycle)
            repeat(4) { index ->
                val (destinationFingerprint, destinationMode, destinationTask) =
                    pages[(startIndex + index + 1) % pages.size]
                val sourceLease = requireNotNull(f.tasks.currentLease())
                val sourceOwner = if (sourceLease.taskId == "ACCOUNT_BROWSE") f.browse else f.ai
                val destinationOwner = if (destinationMode == RunMode.ACCOUNT_BROWSE) f.browse else f.ai
                val sourceStops = sourceOwner.stops
                val destinationStarts = destinationOwner.starts
                f.unknown() // e.g. a transient permission prompt during navigation
                val oldGeneration = f.clock.current()
                assertEquals("ENTRY:$destinationTask", router.matchFingerprint(destinationFingerprint))
                f.coordinator.routeIndependentPageTask(destinationMode, destinationTask, oldGeneration)
                assertFalse(f.tasks.isCurrent(sourceLease))
                assertNull(f.coordinator.currentWriteRoute())
                assertTrue(f.clock.current() > oldGeneration)
                assertEquals(sourceStops + 1, sourceOwner.stops)
                assertEquals(destinationStarts, destinationOwner.starts)
                // Source-generation evidence may not start the destination.
                f.coordinator.routeIndependentPageTask(destinationMode, destinationTask, oldGeneration)
                assertNull(f.coordinator.currentWriteRoute())
                assertEquals(PageRuntimeLifecycle.READY,
                    f.coordinator.routeIndependentPageTask(destinationMode, destinationTask,
                        f.clock.current())?.lifecycle)
                assertEquals(destinationTask, f.coordinator.currentWriteRoute()?.taskId)
                assertEquals(destinationTask, f.tasks.currentLease()?.taskId)
                assertEquals(destinationStarts + 1, destinationOwner.starts)
                assertTrue(f.ai.recovered.isEmpty())
                assertTrue(f.browse.recovered.isEmpty())
            }
            f.coordinator.stop("user stop")
            assertNull(f.coordinator.currentWriteRoute())
            assertNull(f.tasks.currentLease())
        }
    }

    @Test fun heldPageObservationRequestIsReadOnlyAndScopedToCurrentTask() {
        val f = Fixture()
        val task = "AI_REPLY_RECEIVED_GREETINGS"
        val lease = f.start(task, RunMode.AI_REPLY)
        val initialRequests = f.observationRequests
        assertFalse(f.coordinator.requestHeldPageObservation(task))
        assertEquals(initialRequests, f.observationRequests)
        f.unknown()
        val held = f.coordinator.currentPageRuntimeSession()
        val before = f.observationRequests
        assertFalse(f.coordinator.requestHeldPageObservation("AI_REPLY_PRIVATE_MESSAGES"))
        assertFalse(f.coordinator.requestHeldPageObservation("ACCOUNT_BROWSE"))
        assertEquals(before, f.observationRequests)
        assertTrue(f.coordinator.requestHeldPageObservation(task))
        assertEquals(before + 1, f.observationRequests)
        assertEquals(held, f.coordinator.currentPageRuntimeSession())
        assertNull(f.coordinator.currentWriteRoute())
        assertTrue(f.tasks.isCurrent(lease))
        assertTrue(f.notices.isEmpty())
        f.verifiedNestedPage()
        assertFalse(f.coordinator.requestHeldPageObservation(task))
        f.drain()
        assertEquals(listOf(task), f.ai.recovered)
        f.unknown()
        f.coordinator.stop("user stop")
        val stoppedRequests = f.observationRequests
        assertFalse(f.coordinator.requestHeldPageObservation(task))
        assertEquals(stoppedRequests, f.observationRequests)
        assertNull(f.coordinator.currentWriteRoute())
    }

    @Test fun targetAppReadyWithinUnchangedPrivateRouteRequiresExactWindowAndLease() {
        val f = Fixture()
        val task = "AI_REPLY_PRIVATE_MESSAGES"
        val lease = f.start(task, RunMode.AI_REPLY)
        val route = requireNotNull(f.coordinator.currentWriteRoute())
        val window = com.freedom.core.accessibility.api.WindowRef(
            "com.immomo.momo", "SettingsActivity", 26L, 2104)
        val ready = com.freedom.core.runtime.TargetAppReadinessSnapshot(
            status = com.freedom.core.runtime.TargetAppReadinessStatus.READY,
            targetPackage = window.packageName, foregroundPackage = window.packageName,
            activityClass = window.activityClass, runMode = RunMode.AI_REPLY,
            windowId = window.windowId, pageGeneration = window.generation
        )
        fun accepts(
            evidence: com.freedom.core.runtime.TargetAppReadinessSnapshot = ready,
            expectedLease: TaskLease = lease,
            expectedRouteRevision: Long = route.routeRevision,
            currentWindow: com.freedom.core.accessibility.api.WindowRef? = window
        ) = f.coordinator.isCurrentPrivateChildReadiness(
            expectedRouteRevision, expectedLease, window, evidence, currentWindow
        )
        assertFalse(accepts(ready.copy(status = com.freedom.core.runtime.TargetAppReadinessStatus.STARTING)))
        assertFalse(accepts(ready.copy(pageGeneration = 25L)))
        assertFalse(accepts(ready.copy(windowId = 2105)))
        assertFalse(accepts(ready.copy(activityClass = "OtherActivity")))
        assertFalse(accepts(ready.copy(foregroundPackage = "other.package")))
        assertFalse(accepts(ready.copy(runMode = RunMode.ACCOUNT_BROWSE)))
        assertFalse(accepts(currentWindow = null))
        assertFalse(accepts(currentWindow = com.freedom.core.accessibility.api.WindowRef(
            "com.immomo.momo", "SettingsActivity", 27L, 2104
        )))
        assertTrue(accepts())
        assertEquals(route, f.coordinator.currentWriteRoute())
        assertTrue(f.tasks.isCurrent(lease))
        assertTrue(f.notices.isEmpty())
        assertTrue(f.ai.recovered.isEmpty()) // No fabricated task-route recovery.
        assertTrue(f.diagnosticEvents.none { it.eventType == "PAGE_RECOVERY_HANDOFF" })
        assertTrue(f.tasks.release(lease))
        val replacement = requireNotNull(f.tasks.tryAcquire(task, f.clock.current()))
        assertFalse(accepts())
        assertTrue(accepts(expectedLease = replacement))
        f.unknown()
        assertFalse(accepts(expectedLease = replacement))
        f.verifiedNestedPage()
        assertFalse(accepts(expectedLease = replacement))
        val recovered = requireNotNull(f.coordinator.currentWriteRoute())
        assertTrue(accepts(expectedLease = replacement, expectedRouteRevision = recovered.routeRevision))
        f.coordinator.stop("user stop")
        assertFalse(accepts(expectedLease = replacement, expectedRouteRevision = recovered.routeRevision))
    }

    @Test fun recoveryDiagnosticsRetainSameTaskRouteAndActualNotificationOrder() {
        val f = Fixture()
        val task = "AI_REPLY_PRIVATE_MESSAGES"
        f.start(task, RunMode.AI_REPLY)
        f.unknown()
        f.verifiedNestedPage()
        f.drain()
        val events = f.diagnosticEvents.filter { it.eventType == "PAGE_RECOVERY_HANDOFF" }
        assertEquals(listOf("INTERRUPTED", "READY", "NOTIFICATION_SCHEDULE_REQUESTED",
            "NOTIFICATION_SCHEDULE_ACCEPTED", "NOTIFICATION_DISPATCHED", "NOTIFICATION_ACCEPTED"),
            events.map { it.result })
        assertEquals(setOf(task), events.map { it.taskId }.toSet())
        assertEquals(1, events.map { it.traceId }.toSet().size)
        assertEquals(1, events.map { it.actionId }.toSet().size)
        assertTrue(events.all { it.inputOriginEvidence?.contains("businessCompletion=false") == true })
    }

    private fun verifySilentEntryPollAndStop(task: String, mode: RunMode) {
        val f = Fixture()
        val owner = if (mode == RunMode.AI_REPLY) f.ai else f.browse
        val lease = f.start(task, mode)
        data class Tick(val delay: Long, val callback: () -> Unit, var cancelled: Boolean = false)
        val ticks = ArrayDeque<Tick>()
        var externalWindowPresent = true
        lateinit var retry: EntryPageObservationRetry
        retry = EntryPageObservationRetry(
            scheduleReadOnlyObservation = { delay, callback ->
                val tick = Tick(delay, callback)
                ticks.addLast(tick)
                com.freedom.core.runtime.ScheduledTask { tick.cancelled = true }
            },
            currentRunGeneration = f.clock::current,
            isObservationAllowed = f.coordinator::isPageObservationAllowed,
            onRetry = {
                f.coordinator.reconcileUnclassifiedPage(f.clock.current(), !externalWindowPresent)
                retry.update(externalWindowPresent, keepObserving = true)
            }
        )
        fun tick() {
            val current = ticks.firstOrNull { !it.cancelled } ?: error("No independent page retry")
            ticks.remove(current)
            assertTrue(current.delay in 1L..30_000L)
            current.callback()
        }
        f.unknown()
        retry.update(true, keepObserving = true)
        tick()
        assertTrue(owner.recovered.isEmpty())
        assertNull(f.coordinator.currentWriteRoute())
        // Only platform evidence changes: no target application event is delivered.
        externalWindowPresent = false
        tick()
        assertEquals(PageRuntimeLifecycle.READY, f.coordinator.currentWriteRoute()?.lifecycle)
        assertEquals(1, f.notices.size)
        f.drain()
        assertEquals(listOf(task), owner.recovered)
        assertTrue(f.tasks.isCurrent(lease))
        externalWindowPresent = true
        tick()
        externalWindowPresent = false
        tick()
        assertEquals(1, f.notices.size)
        val retired = ticks.firstOrNull { !it.cancelled }?.callback
        assertNotNull(retired)
        f.coordinator.stop("user stop while recovery notification queued")
        retry.cancel()
        f.drain()
        retired?.invoke()
        assertEquals(listOf(task), owner.recovered)
        assertEquals(1, owner.starts)
        assertNull(f.coordinator.currentWriteRoute())
        assertNull(f.tasks.currentLease())
    }

    @Test fun sameTaskRecoveryWakesEachBusinessExactlyOncePerEpisodeWithoutRestart() {
        for ((taskId, mode) in listOf(
            "AI_REPLY_PRIVATE_MESSAGES" to RunMode.AI_REPLY,
            "AI_REPLY_RECEIVED_GREETINGS" to RunMode.AI_REPLY,
            "ACCOUNT_BROWSE" to RunMode.ACCOUNT_BROWSE
        )) {
            val f = Fixture()
            val owner = if (mode == RunMode.AI_REPLY) f.ai else f.browse
            val lease = f.start(taskId, mode)
            assertTrue(f.notices.isEmpty())
            f.unknown()
            assertTrue(f.tasks.isCurrent(lease))
            f.verifiedNestedPage()
            assertEquals(PageRuntimeLifecycle.READY, f.coordinator.currentWriteRoute()?.lifecycle)
            assertEquals(1, f.notices.size)
            repeat(3) {
                f.verifiedNestedPage()
                f.coordinator.routeIndependentPageTask(mode, taskId)
            }
            assertEquals(1, f.notices.size)
            f.drain()
            assertEquals(listOf(taskId), owner.recovered)
            f.unknown()
            assertFalse(requireNotNull(owner.lastGuard).invoke())
            // The independently selected top-level page has the same recovery contract.
            f.coordinator.routeIndependentPageTask(mode, taskId)
            f.drain()
            assertEquals(listOf(taskId, taskId), owner.recovered)
            assertEquals(1, owner.starts)
            assertEquals(0, owner.preparationRetries)
            assertEquals(0, owner.stops)
            assertTrue(f.tasks.isCurrent(lease))
            assertTrue((if (mode == RunMode.AI_REPLY) f.browse else f.ai).recovered.isEmpty())
            verifySilentEntryPollAndStop(taskId, mode)
        }
    }

    @Test fun nestedPageWaitsForExactTaskLeaseAndDoesNotLoseRecoveryAcrossStarting() {
        val f = Fixture()
        val task = "AI_REPLY_PRIVATE_MESSAGES"
        val original = f.start(task, RunMode.AI_REPLY)
        f.unknown()
        assertTrue(f.tasks.release(original))
        f.verifiedNestedPage()
        assertEquals(PageRuntimeLifecycle.STARTING, f.coordinator.currentPageRuntimeSession()?.lifecycle)
        assertNull(f.coordinator.currentWriteRoute())
        assertTrue(f.notices.isEmpty())
        val sibling = requireNotNull(f.tasks.tryAcquire("AI_REPLY_RECEIVED_GREETINGS", f.clock.current()))
        f.verifiedNestedPage()
        assertNull(f.coordinator.currentWriteRoute())
        assertTrue(f.notices.isEmpty())
        assertTrue(f.tasks.release(sibling))
        val renewed = requireNotNull(f.tasks.tryAcquire(task, f.clock.current()))
        f.verifiedNestedPage()
        assertEquals(PageRuntimeLifecycle.READY, f.coordinator.currentWriteRoute()?.lifecycle)
        f.drain()
        assertEquals(listOf(task), f.ai.recovered)
        assertTrue(f.tasks.isCurrent(renewed))
        assertEquals(1, f.ai.starts)
    }

    @Test fun lateNoticeCannotUseAReplacedLeaseEvenWhenTaskAndGenerationAreUnchanged() {
        val f = Fixture()
        val task = "AI_REPLY_PRIVATE_MESSAGES"
        val original = f.start(task, RunMode.AI_REPLY)
        f.unknown()
        f.verifiedNestedPage()
        assertEquals(1, f.notices.size)
        assertTrue(f.tasks.release(original))
        val replacement = requireNotNull(f.tasks.tryAcquire(task, f.clock.current()))
        f.drain()
        assertTrue(f.ai.recovered.isEmpty())
        f.verifiedNestedPage()
        assertEquals(1, f.notices.size)
        f.drain()
        assertEquals(listOf(task), f.ai.recovered)
        assertTrue(f.tasks.isCurrent(replacement))
    }

    @Test fun queuedNoticeCannotCrossUserStopOrIndependentTaskSwitch() {
        val f = Fixture()
        val task = "AI_REPLY_PRIVATE_MESSAGES"
        f.start(task, RunMode.AI_REPLY)
        f.unknown()
        f.verifiedNestedPage()
        f.coordinator.routeIndependentPageTask(RunMode.ACCOUNT_BROWSE, "ACCOUNT_BROWSE")
        f.start("ACCOUNT_BROWSE", RunMode.ACCOUNT_BROWSE)
        f.drain()
        assertTrue(f.ai.recovered.isEmpty())
        assertTrue(f.browse.recovered.isEmpty())
        f.unknown()
        f.verifiedNestedPage()
        assertEquals(1, f.notices.size)
        f.coordinator.stop("user stop")
        f.drain()
        assertTrue(f.browse.recovered.isEmpty())
        assertNull(f.coordinator.currentWriteRoute())
        assertNull(f.tasks.currentLease())
    }

    @Test fun rejectedObservationRequestRemainsRetryableWithoutStartingAgain() {
        val f = Fixture()
        val task = "AI_REPLY_RECEIVED_GREETINGS"
        f.start(task, RunMode.AI_REPLY)
        f.unknown()
        f.ai.rejectNextNotice = true
        f.verifiedNestedPage()
        f.drain()
        assertTrue(f.ai.recovered.isEmpty())
        f.verifiedNestedPage()
        f.drain()
        assertEquals(listOf(task), f.ai.recovered)
        f.verifiedNestedPage()
        f.drain()
        assertEquals(listOf(task), f.ai.recovered)
        assertEquals(1, f.ai.starts)
        assertEquals(0, f.ai.preparationRetries)
    }
}
