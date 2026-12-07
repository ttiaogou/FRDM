package com.freedom.adapters.social.momo

import com.freedom.features.shared.personalvisit.NearbyDynamicEndReason
import com.freedom.features.shared.personalvisit.NearbyListDecision

import com.freedom.adapters.social.momo.shared.profile.MomoPersonalProfileProjection

import com.freedom.features.shared.popup.PopupEvidence

import com.freedom.adapters.social.momo.shared.navigation.MomoNavigationController

import com.freedom.features.shared.personalvisit.NearbyPage
import com.freedom.core.accessibility.api.*
import com.freedom.core.accessibility.events.AccessibilityEventEnvelope
import com.freedom.core.accessibility.events.AccessibilityEventType
import com.freedom.core.accessibility.events.AccessibilitySourceSnapshot
import com.freedom.core.accessibility.gesture.GestureExecutionStatus
import com.freedom.core.accessibility.gesture.GestureExecutionContext
import com.freedom.core.accessibility.gesture.GestureCoordinateContext
import com.freedom.core.accessibility.gesture.GestureExecutionListener
import com.freedom.core.accessibility.gesture.GestureExecutionResult
import com.freedom.core.accessibility.gesture.GestureIntent
import com.freedom.core.accessibility.gesture.GestureIntentRequest
import com.freedom.core.accessibility.gesture.ImagePagingDirection
import com.freedom.core.accessibility.gesture.VerticalSwipeDirection
import com.freedom.core.runtime.TaskCoordinator
import com.freedom.core.runtime.UiOperationOwnershipCoordinator
import com.freedom.features.aireply.ports.ChatDraftInputTarget
import com.freedom.features.aireply.ports.PrivateChatFollowUpProgress
import com.freedom.adapters.social.momo.MomoInterceptionRecoveryPolicy.Action
import com.freedom.adapters.social.momo.MomoInterceptionRecoveryPolicy.Page
import com.freedom.adapters.accessibility.android.AndroidAccountBrowseWorkflow
import com.freedom.core.accessibility.overlay.OverlayPort
import com.freedom.features.accountbrowse.AccountBrowsePhase
import com.freedom.features.accountbrowse.AccountBrowseRuntime
import com.freedom.features.accountbrowse.ports.*
import com.freedom.gesture.api.GestureApi
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test
import com.freedom.core.runtime.*
import com.freedom.features.aireply.ports.*
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import com.freedom.core.accessibility.api.AccessibilityNodeSnapshot
import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.NodePath
import com.freedom.core.accessibility.api.NodeTextCapture
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.WindowRef
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import com.freedom.core.runtime.RunMode
import org.junit.Assert.assertEquals
import com.freedom.core.runtime.PageRuntimeLifecycle
import com.freedom.core.runtime.PageRuntimeSessionState
import com.freedom.core.runtime.UiWriteAuthorization
import com.freedom.core.runtime.UiWriteScope
import com.freedom.features.aireply.domain.message.*
import com.freedom.features.aireply.application.message.ChatMessageCandidate
import com.freedom.features.aireply.domain.message.ChatMessageDirection
import com.freedom.core.accessibility.api.NodeTarget
import com.freedom.features.aireply.ports.ChatListCandidateSnapshot
import com.freedom.features.aireply.ports.ChatNodeTextSource
import com.freedom.features.aireply.ports.ChatPageKind
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.aireply.ports.ChatSessionManagementPolicy

class MomoDynamicDetailFingerprintPolicyTest {
    @Test
    fun nearbyProjectionRequiresSelectedListRealUserAndExactVisibleFooter() {
        fun node(path: List<Int>, id: String = "", kind: String = "FrameLayout",
                 bounds: ScreenRect = ScreenRect(0, 0, 720, 1600), label: String = "",
                 selected: Boolean = false, clickable: Boolean = false, visible: Boolean = true) =
            MomoPersonalProfileProjection.NearbyNode(path, id, kind, label, bounds, visible, selected, clickable)
        val display = ScreenRect(0, 0, 720, 1600)
        val userArea = ScreenRect(180, 300, 510, 400)
        val list = listOf(
            node(emptyList(), "home_page_layout"),
            node(listOf(0), "appbar_id"),
            node(listOf(0, 0), "tablayout_id"),
            node(listOf(0, 0, 0), "tab_title", "TextView", ScreenRect(0, 0, 100, 80), "附近", selected = true),
            node(listOf(1), "pagertabcontent"),
            node(listOf(1, 0), "view_root"),
            node(listOf(1, 0, 0), kind = "RecyclerView", bounds = ScreenRect(0, 100, 720, 1500)),
            node(listOf(1, 0, 1), kind = "RecyclerView", visible = false),
            node(listOf(1, 0, 0, 1), bounds = ScreenRect(0, 700, 720, 900), clickable = true)
        )
        val row = listOf(1, 0, 0, 0)
        val shell = row + 0
        val base = shell + 0
        val users = listOf(
            node(row, bounds = ScreenRect(0, 240, 720, 600), clickable = true),
            node(shell, kind = "ViewGroup", bounds = ScreenRect(0, 240, 720, 600), clickable = true),
            node(base),
            node(base + 0, kind = "ImageView", bounds = ScreenRect(0, 300, 150, 400)),
            node(base + 1, kind = "ViewGroup", bounds = userArea),
            node(base + listOf(1, 0), kind = "TextView", bounds = userArea),
            node(base + listOf(1, 1), kind = "TextView", bounds = userArea)
        )
        for (extra in listOf(emptyList(), listOf(node(shell + 1, kind = "ImageView",
            bounds = ScreenRect(30, 450, 300, 590), clickable = true)), listOf(node(base + listOf(0, 0),
            bounds = ScreenRect(0, 300, 120, 380), clickable = true)))) {
            val page = MomoPageInspector.projectNearbyPage(display, list + users + extra) as NearbyPage.ListPage
            assertEquals(listOf(userArea), page.userTargets)
        }
        // Real captured user-info shape (sanitized): nickname/distance, clickable
        // age/gender badge with its own ImageView, description, and independent media.
        // Positive row recognition must not reject the whole info region.
        val infoPath = base + 1
        val nickname = ScreenRect(180, 300, 350, 330)
        val distance = ScreenRect(420, 300, 510, 330)
        val age = ScreenRect(180, 335, 240, 360)
        val description = ScreenRect(180, 365, 480, 400)
        val actualInfo = users.take(4) + listOf(
            node(infoPath, kind = "ViewGroup", bounds = userArea),
            node(infoPath + 0, kind = "ViewGroup", bounds = ScreenRect(180, 300, 510, 330)),
            node(infoPath + listOf(0, 0), kind = "TextView", bounds = nickname),
            node(infoPath + listOf(0, 1), kind = "TextView", bounds = distance),
            node(infoPath + 1, kind = "LinearLayout", bounds = age, clickable = true),
            node(infoPath + listOf(1, 0), kind = "ImageView", bounds = ScreenRect(180, 335, 200, 360)),
            node(infoPath + listOf(1, 1), kind = "TextView", bounds = ScreenRect(200, 335, 240, 360)),
            node(infoPath + 2, kind = "ViewGroup", bounds = description),
            node(infoPath + listOf(2, 0), kind = "TextView", bounds = description)
        )
        for (extra in listOf(emptyList(), listOf(node(shell + 1, kind = "ImageView",
            bounds = ScreenRect(30, 450, 300, 590), clickable = true)), listOf(node(base + listOf(0, 0),
            bounds = ScreenRect(0, 300, 120, 380), clickable = true)))) {
            val projected = MomoPageInspector.projectNearbyPage(display, list + actualInfo + extra) as NearbyPage.ListPage
            assertEquals(listOf(description), projected.userTargets)
        }
        // Actual live badge is a non-clickable label inside the media entry;
        // actual room badge is a clickable label under the avatar. Either makes
        // the entire positive user container unsafe, including nickname/description.
        val liveMedia = node(shell + 1, kind = "ViewGroup", bounds = ScreenRect(180, 450, 510, 590))
        val liveEntry = node(shell + listOf(1, 0), bounds = ScreenRect(180, 450, 340, 590), clickable = true)
        val liveBadge = node(shell + listOf(1, 0, 1), kind = "TextView",
            bounds = ScreenRect(277, 480, 343, 520), label =
                MomoPageInspector.nearbyNodeLabel("", "TextView", true) { "直播" })
        val roomInfo = actualInfo.map { item ->
            if (item.path == base + 0) item.copy(kind = "FrameLayout", clickable = true) else item
        }
        val avatar = node(base + listOf(0, 0), kind = "ImageView", bounds = ScreenRect(0, 300, 150, 400))
        val roomBadge = node(base + listOf(0, 1), kind = "TextView",
            bounds = ScreenRect(57, 365, 145, 400), clickable = true, label =
                MomoPageInspector.nearbyNodeLabel("", "TextView", true) { "聊天室" })
        val bottomNavigation = node(listOf(9), id = "tab_item_tv_label", kind = "TextView",
            bounds = ScreenRect(180, 1520, 240, 1590), label = "直播")
        fun projectedTargets(extra: List<MomoPersonalProfileProjection.NearbyNode>) =
            (MomoPageInspector.projectNearbyPage(display, list + actualInfo + extra) as NearbyPage.ListPage).userTargets
        assertEquals(listOf(description), projectedTargets(listOf(bottomNavigation)))
        assertTrue(projectedTargets(listOf(liveMedia, liveEntry, liveBadge, bottomNavigation)).isEmpty())
        assertTrue((MomoPageInspector.projectNearbyPage(display,
            list + roomInfo + avatar + roomBadge + bottomNavigation) as NearbyPage.ListPage).userTargets.isEmpty())
        assertTrue(projectedTargets(listOf(liveMedia, liveEntry, liveBadge.copy(visible = false))).isEmpty())
        assertEquals("", MomoPageInspector.nearbyNodeLabel("", "TextView", true) { "直播第三天" })
        assertEquals("", MomoPageInspector.nearbyNodeLabel("", "TextView", true) { "ordinary description" })
        assertEquals("", MomoPageInspector.nearbyNodeLabel("tab_item_tv_label", "TextView", false) {
            error("out-of-scope user text must not be read")
        })
        assertEquals("动态296", MomoPageInspector.nearbyNodeLabel("tv_tab_title", "TextView", false) { "动态296" })

        // A mixed screen must keep its ordinary user; do not blacklist the page.
        fun translated(nodes: List<MomoPersonalProfileProjection.NearbyNode>, rowIndex: Int, dy: Int) =
            nodes.map { item ->
                val b = item.bounds
                item.copy(path = row.dropLast(1) + rowIndex + item.path.drop(row.size),
                    bounds = ScreenRect(b.left, b.top + dy, b.right, b.bottom + dy))
            }
        val mixed = MomoPageInspector.projectNearbyPage(display, list.dropLast(1) + actualInfo +
            translated(actualInfo + liveMedia + liveEntry + liveBadge, 1, 400) +
            translated(roomInfo + avatar + roomBadge, 2, 800) + bottomNavigation) as NearbyPage.ListPage
        assertEquals(listOf(description), mixed.userTargets)
        assertEquals(com.freedom.features.shared.personalvisit.NearbyListDecision(3, 2, 0, 0), mixed.decision)
        // The platform clips bounds to the visible list, so absence of a badge in
        // a boundary row cannot establish safety even when some text is visible.
        val clipped = actualInfo.map { item ->
            if (item.path == row) item.copy(bounds = ScreenRect(0, 100, 720, 600)) else item
        }
        val clippedPage = MomoPageInspector.projectNearbyPage(display, list + clipped) as NearbyPage.ListPage
        assertTrue(clippedPage.userTargets.isEmpty())
        assertEquals(com.freedom.features.shared.personalvisit.NearbyListDecision(1, 0, 1, 0), clippedPage.decision)

        val partialCover = node(listOf(8), bounds = description, clickable = true)
        val covered = MomoPageInspector.projectNearbyPage(display, list + actualInfo + partialCover) as NearbyPage.ListPage
        assertEquals(listOf(nickname), covered.userTargets)
        val fullyCovered = MomoPageInspector.projectNearbyPage(display, list + actualInfo +
            node(listOf(8), bounds = userArea, clickable = true)) as NearbyPage.ListPage
        assertTrue(fullyCovered.userTargets.isEmpty())
        assertEquals(com.freedom.features.shared.personalvisit.NearbyListDecision(1, 0, 0, 1), fullyCovered.decision)
        assertNull(MomoPageInspector.projectNearbyPage(display, list + users +
            node(listOf(8), "bg_click_intercept_view")))
        val tabBounds = ScreenRect(0, 80, 240, 190)
        val profile = listOf(
            node(emptyList(), "root_layout", "ViewGroup"),
            node(listOf(0), "appbar_layout", "LinearLayout"),
            node(listOf(0, 1), "collapsingToolbarLayout", "FrameLayout"),
            node(listOf(0, 1, 0), "toolbar_id", "ViewGroup"),
            node(listOf(0, 1, 0, 0), "rl_toolbar", "RelativeLayout"),
            node(listOf(0, 1, 0, 0, 0), "iv_back", "ImageView"),
            node(listOf(2), "pagertabcontent", "ViewPager"),
            node(listOf(0, 0), "tabs", "HorizontalScrollView", bounds = tabBounds),
            node(listOf(0, 0, 0), kind = "ActionBarTab", bounds = tabBounds, clickable = true),
            node(listOf(0, 0, 0, 0), "tv_tab_title", "TextView", tabBounds, "动态21")
        )
        assertEquals(NearbyPage.Profile(21, tabBounds, false),
            MomoPageInspector.projectNearbyPage(display, profile))
        val contentBounds = ScreenRect(0, 200, 720, 1400)
        val dynamic = profile.dropLast(1) + profile.last().copy(label = "动态18", selected = true) +
            node(listOf(1), kind = "RecyclerView", bounds = contentBounds) +
            node(listOf(1, 0), kind = "LinearLayout", bounds = ScreenRect(0, 1300, 720, 1380))
        val footer = node(listOf(1, 0, 0), "loading_more_text", "TextView", ScreenRect(0, 1300, 720, 1380), "已加载全部")
        assertEquals(NearbyPage.Dynamic(contentBounds, true), MomoPageInspector.projectNearbyPage(display, dynamic + footer))
        assertEquals(NearbyPage.Dynamic(contentBounds, false),
            MomoPageInspector.projectNearbyPage(display, dynamic + footer.copy(visible = false)))
        assertEquals(NearbyPage.Dynamic(contentBounds, false),
            MomoPageInspector.projectNearbyPage(display, dynamic + footer.copy(path = listOf(2))))

        // Real anonymous post row and mutual-follow footer, with collection row positions.
        val listNode = dynamic[dynamic.lastIndex - 1].copy(collectionRowCount = 18, canScrollForward = false)
        val postBounds = ScreenRect(0, 200, 720, 1300)
        val post = node(listOf(1, 0), kind = "FrameLayout", bounds = postBounds, clickable = true).copy(rowIndex = 16)
        val postShell = node(listOf(1, 0, 0), kind = "FrameLayout", bounds = postBounds)
        val mutualBounds = ScreenRect(0, 1300, 720, 1400)
        val mutualRow = node(listOf(1, 1), kind = "FrameLayout", bounds = mutualBounds, clickable = true).copy(rowIndex = 17)
        val mutualGroup = node(listOf(1, 1, 0), kind = "ViewGroup", bounds = mutualBounds)
        val mutualText = node(listOf(1, 1, 0, 0), kind = "TextView", bounds = mutualBounds,
            label = MomoPageInspector.nearbyNodeLabel("", "TextView", false, insidePersonalPager = true) {
                "双向关注后可查看更多动态"
            })
        val personal = dynamic.dropLast(2) + listOf(listNode, post, postShell)
        val mutual = MomoPageInspector.projectNearbyPage(display, personal + listOf(mutualRow, mutualGroup, mutualText))
            as NearbyPage.Dynamic
        assertTrue(mutual.atBottom)
        assertEquals(com.freedom.features.shared.personalvisit.NearbyDynamicEndReason.MUTUAL_FOLLOW_REQUIRED, mutual.endReason)
        assertEquals(mapOf(16 to postBounds), mutual.progress?.rows)
        assertEquals(false, mutual.progress?.canScrollForward)
        assertEquals(true, mutual.progress?.complete)
        val postText = mutualText.copy(path = listOf(1, 0, 0, 0))
        val notFooter = MomoPageInspector.projectNearbyPage(display, personal + postText) as NearbyPage.Dynamic
        assertFalse(notFooter.atBottom)
        val loading = MomoPageInspector.projectNearbyPage(display, personal +
            node(listOf(1, 1), kind = "ProgressBar", bounds = mutualBounds)) as NearbyPage.Dynamic
        assertEquals(true, loading.progress?.loading)
        val missingIndex = MomoPageInspector.projectNearbyPage(display,
            personal.map { if (it.path == post.path) it.copy(rowIndex = null) else it }) as NearbyPage.Dynamic
        assertEquals(false, missingIndex.progress?.complete)
    }

    @Test
    fun personalProfileProjectionSharesStructureWithoutActivityIdentityOrDynamicCount() {
        val display = ScreenRect(0, 0, 720, 1600)
        val window = WindowRef("com.immomo.momo", "", 19L, 791)
        fun node(path: List<Int>, id: String, kind: String, bounds: ScreenRect = display,
                 label: String = "", selected: Boolean = false, clickable: Boolean = false) =
            MomoPersonalProfileProjection.NearbyNode(path, id, kind, label, bounds, true, selected, clickable)
        // Common anonymous hierarchy from the three real profile layouts.
        // The two header heights are intentionally different; no user payload is required.
        for ((height, text, count) in listOf(
            Triple(846, "动态1", 1), Triple(965, "动态39", 39),
            Triple(965, "动态54", 54), Triple(965, "动态", null)
        )) {
            val tabBounds = ScreenRect(360, height, 720, height + 100)
            val body = ScreenRect(0, height + 100, 720, 1600)
            val nodes = listOf(
                node(listOf(0), "personal_root_image", "ImageView"),
                node(listOf(1), "root_layout", "ViewGroup"),
                node(listOf(1, 0), "appbar_layout", "LinearLayout"),
                node(listOf(1, 0, 0), "collapsingToolbarLayout", "FrameLayout"),
                node(listOf(1, 0, 0, 0), "toolbar_id", "ViewGroup"),
                node(listOf(1, 0, 0, 0, 0), "rl_toolbar", "RelativeLayout"),
                node(listOf(1, 0, 0, 0, 0, 0), "iv_back", "ImageView", ScreenRect(30, 64, 102, 136)),
                node(listOf(1, 0, 1), "tabs", "HorizontalScrollView", ScreenRect(0, height, 720, height + 100)),
                node(listOf(1, 0, 1, 0), "", "ActionBarTab", tabBounds, clickable = true),
                node(listOf(1, 0, 1, 0, 0), "tv_tab_title", "TextView", tabBounds, text),
                node(listOf(1, 1), "pagertabcontent", "ViewPager", body)
            )
            fun tree(input: List<MomoPersonalProfileProjection.NearbyNode>, truncated: Boolean = false) =
                AccessibilityTreeSnapshot(window, input.map {
                    AccessibilityNodeSnapshot(
                        path = NodePath(it.path), className = it.kind,
                        viewId = if (it.id.isEmpty()) "" else "com.immomo.momo:id/" + it.id,
                        text = it.label, contentDescription = null, bounds = it.bounds,
                        visible = it.visible, enabled = true, checkable = false, checked = false,
                        clickable = it.clickable, longClickable = false, scrollable = false,
                        editable = false, selected = it.selected, focused = false, childCount = 0,
                        packageName = window.packageName, windowId = window.windowId
                    )
                }, input.size, truncated)
            val expected = NearbyPage.Profile(count, tabBounds, false)
            assertEquals(expected, MomoPageInspector.projectNearbyPage(display, nodes))
            assertEquals(expected, MomoPersonalProfileProjection.projectIdentityProfile(display, tree(nodes)))
            for (activity in listOf("", "OtherActivity")) {
                val original = tree(nodes)
                assertEquals(expected, MomoPersonalProfileProjection.projectIdentityProfile(display,
                    original.copy(window = original.window.copy(activityClass = activity))))
            }
            assertEquals(expected, MomoPersonalProfileProjection.projectIdentityProfile(display, tree(nodes.filterNot {
                it.id == "personal_root_image"
            })))
            assertNull(MomoPersonalProfileProjection.projectIdentityProfile(display, tree(nodes, truncated = true)))
            assertNull(MomoPersonalProfileProjection.projectIdentityProfile(display, tree(nodes.filterNot {
                it.id == "root_layout"
            })))
            assertNull(MomoPersonalProfileProjection.projectIdentityProfile(display, tree(nodes.filterNot {
                it.id == "personal_root_image" || it.id == "iv_back"
            })))
            val missingLabel = nodes.filterNot { it.id == "tv_tab_title" }
            assertEquals(NearbyPage.Profile(null, null, false),
                MomoPageInspector.projectNearbyPage(display, missingLabel))
            assertEquals(NearbyPage.Profile(null, null, false),
                MomoPersonalProfileProjection.projectIdentityProfile(display, tree(missingLabel)))
            assertNull(MomoPersonalProfileProjection.projectIdentityProfile(display, tree(nodes.map {
                if (it.id == "tv_tab_title") it.copy(selected = true) else it
            })))
            val wrongPager = nodes.map {
                if (it.id == "pagertabcontent") it.copy(path = listOf(3)) else it
            }
            assertNull(MomoPersonalProfileProjection.projectIdentityProfile(display, tree(wrongPager)))
        }
    }

    @Test
    fun productionProjectionCarriesCurrentWindowOnlyForPositiveObservation() {
        val window = WindowRef("com.immomo.momo", "ContentActivity", 12L, 35)
        for (kind in listOf(BrowsePageKind.DETAIL, BrowsePageKind.IMAGE_VIEWER, BrowsePageKind.VIDEO_VIEWER)) {
            val evidence = projectObservedBrowsePage(window, kind, "live", 100, "confirmed")
            assertEquals(window, evidence.observedWindow)
            assertEquals(window.windowId, evidence.windowId)
            assertNull(evidence.locationWindow)
        }
        assertNull(projectObservedBrowsePage(
            window, BrowsePageKind.DETAIL, "retained", 35, "obstructed"
        ).observedWindow)
        assertNull(projectObservedBrowsePage(
            window, BrowsePageKind.UNKNOWN, "unclassified", 100, "unclassified"
        ).observedWindow)
        assertEquals(window, projectObservedBrowsePage(
            window, BrowsePageKind.LOCATION_FEED, "location", 100, "confirmed"
        ).locationWindow)
    }

    @Test
    fun imageContentDistinguishesUnknownCountsAndOverlayObstruction() {
        fun node(path: List<Int>, id: String, text: String = "", top: Int = 0, bottom: Int = 160,
                 visible: Boolean = true, scrollable: Boolean = false) =
            MomoPageInspector.ContentNode(
                path, id, "", text, ScreenRect(0, top, 720, bottom), visible, scrollable = scrollable
            )

        val window = WindowRef("com.immomo.momo", "ImageBrowser", 14, 7)
        val request = BrowseContentRequest(BrowsePageKind.IMAGE_VIEWER, "image", window, 2, 1)
        val display = ScreenRect(0, 0, 720, 1600)
        fun photo(index: String, likes: String, comments: String) = listOf(
            node(emptyList(), "", bottom = 1600),
            node(listOf(0), "include_feed_tv_index", index),
            node(listOf(1), "include_feed_like_container"),
            node(listOf(1, 0), "include_feed_like_switcher"),
            node(listOf(1, 0, 0), "", likes),
            node(listOf(2), "include_feed_comment_container"),
            node(listOf(2, 0), "include_feed_tv_comment", comments)
        )
        val closed = MomoPageInspector.parseBrowseContent(request, display, photo("5/6", "2", "评论") + listOf(
            node(listOf(3), "comment_layout", visible = false),
            node(listOf(3, 0), "list_view_feed_comment", visible = false)
        ), complete = true) as BrowseContentEvidence.Image
        assertEquals(ImageSequencePosition(5, 6), (closed.index as ImageIndexReadResult.Confirmed).position)
        assertEquals(BrowseContentCount.Known(2), closed.likes)
        assertEquals(BrowseContentCount.Unknown.MISSING, closed.comments)
        assertEquals(ImageCommentOverlay.CLOSED, closed.overlay)

        val overlayNodes = listOf(
            node(listOf(3), "comment_layout", top = 528, bottom = 1600).copy(kind = "FrameLayout"),
            node(listOf(3, 0), "list_view_feed_comment", top = 578, bottom = 1600, scrollable = true).copy(kind = "RecyclerView"),
            node(listOf(3, 0, 0), "tv_comment_content", "sample", 600, 720),
            node(listOf(3, 1), "comment_title_icon", top = 528, bottom = 578)
                .copy(kind = "View", bounds = ScreenRect(330, 542, 390, 550)),
            node(listOf(3, 2), "feed_comment_input_layout", top = 1469, bottom = 1600).copy(kind = "LinearLayout")
        )
        val rich = photo("8/9", "336", "129") + overlayNodes
        val open = MomoPageInspector.parseBrowseContent(request, display, rich, true) as BrowseContentEvidence.Image
        assertEquals(ImageSequencePosition(8, 9), (open.index as ImageIndexReadResult.Confirmed).position)
        assertEquals(BrowseContentCount.Known(336), open.likes)
        assertEquals(BrowseContentCount.Known(129), open.comments)
        assertEquals(ImageCommentOverlay.OPEN, open.overlay)
        assertEquals(ScreenRect(0, 578, 720, 1469), open.commentViewport)
        assertTrue(open.overlayCanScroll)
        assertEquals(1, open.overlayVisibleCommentNodes)
        assertFalse(open.overlayEndVisible)
        assertNull(open.commentEntry)

        // Shape is the observed real same-window sheet, independent of successful payload.
        val loading = MomoPageInspector.parseBrowseContent(request, display,
            rich.filterNot { it.id == "tv_comment_content" } +
                node(listOf(3, 0, 0), "", "正在加载评论", 600, 720).copy(kind = "ProgressBar"),
            true) as BrowseContentEvidence.Image
        assertEquals(ImageCommentOverlay.OPEN, loading.overlay)
        assertEquals(open.commentViewport, loading.commentViewport)
        assertFalse(loading.overlayCanScroll)
        assertFalse(loading.overlayEndVisible)
        assertNull(loading.overlayContentSignature)
        val owner = com.freedom.features.accountbrowse.ImageCommentReadingProgress(
            request, ImageSequencePosition(8, 9), "open", dispatched = true, completed = true)
        assertTrue(owner.sheetConfirmed(loading))
        assertNull(owner.readingEvidence(loading))
        assertTrue(com.freedom.features.accountbrowse.ImageCommentReadinessScope(owner).accepts(loading))
        assertFalse(com.freedom.features.accountbrowse.ImageCommentReadinessScope(owner, owner.readingEvidence(open)!!)
            .accepts(loading))

        val stablePayload = MomoPageInspector.parseBrowseContent(request, display,
            photo("8/9", "337", "129") + overlayNodes, true) as BrowseContentEvidence.Image
        assertEquals(open.overlayContentSignature, stablePayload.overlayContentSignature)
        val ended = MomoPageInspector.parseBrowseContent(request, display, rich + listOf(
            node(listOf(3, 0, 1), "tv_comment_content", "below input", 1500, 1580),
            node(listOf(3, 0, 2), "", "没有更多评论了", 1320, 1390)
        ), true) as BrowseContentEvidence.Image
        assertEquals(1, ended.overlayVisibleCommentNodes)
        assertTrue(ended.overlayEndVisible)
        assertFalse(ended.overlayCanScroll)
        assertNotEquals(open.overlayContentSignature, ended.overlayContentSignature)

        val entryBounds = ScreenRect(420, 1400, 510, 1490)
        val entryPhoto = photo("8/9", "336", "129").map {
            when (it.id) {
                "include_feed_comment_container" -> it.copy(bounds = entryBounds, clickable = true)
                "include_feed_tv_comment" -> it.copy(bounds = ScreenRect(430, 1410, 490, 1480))
                else -> it
            }
        }
        val entry = MomoPageInspector.parseBrowseContent(request, display, entryPhoto, true) as BrowseContentEvidence.Image
        assertEquals(entryBounds, entry.commentEntry)
        val nonClickable = MomoPageInspector.parseBrowseContent(request, display,
            entryPhoto.map { if (it.id == "include_feed_comment_container") it.copy(clickable = false) else it },
            true) as BrowseContentEvidence.Image
        assertNull(nonClickable.commentEntry)

        val blocked = MomoPageInspector.parseBrowseContent(
            request, display, rich.filterNot { it.id == "feed_comment_input_layout" }, true
        ) as BrowseContentEvidence.Image
        assertEquals(ImageCommentOverlay.UNKNOWN, blocked.overlay)
        assertFalse(blocked.overlayCanScroll)
        assertNull(blocked.commentEntry)

        val ambiguous = MomoPageInspector.parseBrowseContent(
            request, display, photo("1/2", "999999999999999", "129") +
                node(listOf(2, 1), "include_feed_tv_comment", "129"), true
        ) as BrowseContentEvidence.Image
        assertEquals(BrowseContentCount.Unknown.INVALID, ambiguous.likes)
        assertEquals(BrowseContentCount.Unknown.AMBIGUOUS, ambiguous.comments)
        val partial = MomoPageInspector.parseBrowseContent(request, display, rich, false)
            as BrowseContentEvidence.Image
        assertEquals(BrowseContentUnavailable.SCAN_INCOMPLETE, partial.incompleteReason)
        assertEquals(BrowseContentCount.Known(129), partial.comments)
        assertEquals(ImageCommentOverlay.UNKNOWN, partial.overlay)
        assertNull(partial.commentViewport)
        assertNull(partial.commentEntry)
        assertFalse(partial.overlayCanScroll)
        assertFalse(partial.overlayEndVisible)
    }

    @Test
    fun textContentCountsOnlyClippedBodyAndIdentifiedCommentRows() {
        val window = WindowRef("com.immomo.momo", "Detail", 14, 7)
        val request = BrowseContentRequest(BrowsePageKind.DETAIL, "detail", window, 2, 1)
        val display = ScreenRect(0, 0, 720, 1600)
        fun node(path: List<Int>, kind: String, bounds: ScreenRect, text: String = "", id: String = "",
                 clickable: Boolean = false, scrollable: Boolean = false) =
            MomoPageInspector.ContentNode(path, id, kind, text, bounds, clickable = clickable, scrollable = scrollable)
        fun rect(top: Int, bottom: Int) = ScreenRect(0, top, 720, bottom)
        val common = listOf(
            node(emptyList(), "FrameLayout", display),
            node(listOf(0), "RecyclerView", rect(170, 1520), scrollable = true),
            node(listOf(0, 0), "ViewGroup", rect(180, 780)),
            node(listOf(0, 0, 0), "View", rect(190, 350)),
            node(listOf(1), "FrameLayout", ScreenRect(500, 1400, 720, 1480), clickable = true),
            node(listOf(1, 0), "ViewGroup", ScreenRect(510, 1410, 700, 1470)),
            node(listOf(1, 0, 0), "ImageView", ScreenRect(530, 1420, 570, 1460)),
            node(listOf(1, 0, 1), "TextView", ScreenRect(580, 1420, 680, 1460), "评论")
        )
        val empty = MomoPageInspector.parseBrowseContent(request, display, common + listOf(
            node(listOf(0, 1), "TextView", rect(825, 865), "暂无评论"),
            node(listOf(0, 2), "RecyclerView", rect(900, 1380), scrollable = true),
            node(listOf(0, 2, 0), "TextView", rect(960, 1040), "recommendation")
        ), true) as BrowseContentEvidence.Detail
        assertEquals(2, empty.bodyNodes)
        assertEquals(0, empty.commentNodes)
        assertEquals(BrowseContentCount.Known(0), empty.commentCount)
        assertTrue(empty.endVisible)
        assertFalse(empty.canContinue)

        val comments = listOf(
            node(listOf(0, 1), "TextView", rect(825, 865), "全部评论(51)"),
            node(listOf(0, 2), "ViewGroup", rect(870, 1500), id = "view_comment_info"),
            node(listOf(0, 2, 0), "TextView", rect(1000, 1120), "sample", "tv_comment_content"),
            node(listOf(0, 2, 1), "TextView", rect(1400, 1460), "obscured", "tv_comment_content")
        )
        val rich = MomoPageInspector.parseBrowseContent(request, display, common + comments, true)
            as BrowseContentEvidence.Detail
        assertEquals(BrowseContentCount.Known(51), rich.commentCount)
        assertEquals(2, rich.commentNodes)
        assertEquals(rect(170, 1400), rich.viewport)
        assertTrue(rich.canContinue)
        assertFalse(rich.endVisible)

        val withoutLauncher = MomoPageInspector.parseBrowseContent(
            request, display, common.filterNot { it.path.firstOrNull() == 1 } + comments, true
        ) as BrowseContentEvidence.Detail
        assertEquals(2, withoutLauncher.bodyNodes)
        assertTrue(withoutLauncher.commentNodes >= 2)
        assertEquals(BrowseContentUnavailable.UNSAFE_VIEWPORT, withoutLauncher.incompleteReason)
        assertTrue(withoutLauncher.viewport.isEmpty)
        assertFalse(withoutLauncher.canContinue)
        assertFalse(withoutLauncher.endVisible)

        val likes = node(listOf(0, 2, 2), "TextView", rect(1120, 1150), "6", "like_count")
        fun withCounter(counter: MomoPageInspector.ContentNode) =
            MomoPageInspector.parseBrowseContent(request, display, common + comments + counter, true)
                as BrowseContentEvidence.Detail
        assertEquals(withCounter(likes).contentSignature, withCounter(likes.copy(text = "7")).contentSignature)
        val anonymousPayload = node(listOf(0, 2, 2), "TextView", rect(1120, 1150), "123")
        assertNotEquals(withCounter(anonymousPayload).contentSignature,
            withCounter(anonymousPayload.copy(text = "456")).contentSignature)
        assertNotEquals(withCounter(anonymousPayload.copy(text = "刚刚")).contentSignature,
            withCounter(anonymousPayload.copy(text = "1分钟前")).contentSignature)
        assertFalse(MomoPageInspector.isVisibleCommentObstruction(false, display, display))
        assertFalse(MomoPageInspector.isVisibleCommentObstruction(true, ScreenRect(0, 1600, 720, 1600), display))
        assertFalse(MomoPageInspector.isVisibleCommentObstruction(true, ScreenRect(0, 1601, 720, 1700), display))
        assertTrue(MomoPageInspector.isVisibleCommentObstruction(true, ScreenRect(0, 528, 720, 1600), display))
        val loading = node(listOf(0, 3), "ProgressBar", rect(1300, 1360))
        val loadingEvidence = MomoPageInspector.parseBrowseContent(request, display, common + comments + loading, true)
            as BrowseContentEvidence.Detail
        assertEquals(BrowseContentUnavailable.CONTENT_LOADING, loadingEvidence.incompleteReason)
        assertEquals(rich.bodyNodes, loadingEvidence.bodyNodes)
        assertFalse(loadingEvidence.canContinue)
        assertFalse(loadingEvidence.endVisible)

        val finished = MomoPageInspector.parseBrowseContent(request, display, common + comments +
            node(listOf(0, 3), "TextView", rect(1300, 1360), "没有更多评论了"), true)
            as BrowseContentEvidence.Detail
        assertTrue(finished.endVisible)
        assertFalse(finished.canContinue)
        val incomplete = MomoPageInspector.parseBrowseContent(
            request, display, common + comments, false, BrowseContentUnavailable.FOREIGN_NODE
        ) as BrowseContentEvidence.Detail
        assertEquals(BrowseContentUnavailable.FOREIGN_NODE, incomplete.incompleteReason)
        assertEquals(rich.bodyNodes, incomplete.bodyNodes)
        assertEquals(rich.commentNodes, incomplete.commentNodes)
        assertTrue(incomplete.viewport.isEmpty)
        assertFalse(incomplete.canContinue)
        assertFalse(incomplete.endVisible)
        assertEquals(BrowseContentEvidence.Unknown(BrowseContentUnavailable.WINDOW_CHANGED),
            MomoPageInspector.parseBrowseContent(
                request, display, common + comments, false, BrowseContentUnavailable.WINDOW_CHANGED
            ))
    }

    @Test fun anonymousDetailCommentsRemainReadableWhenTitleScrollsAway() {
        // Anonymized from the ordinary detail samples: the actual comment row,
        // avatar, content, name, custom body and reply footer all have empty IDs.
        val display = ScreenRect(0, 0, 720, 1600)
        val window = WindowRef("com.immomo.momo", "DetailActivity", 3L, 21)
        val request = BrowseContentRequest(BrowsePageKind.DETAIL, "detail", window, 1L, 7L)
        fun node(path: List<Int>, kind: String, bounds: ScreenRect, text: String = "",
                 clickable: Boolean = false, scrollable: Boolean = false) =
            MomoPageInspector.ContentNode(path, "", kind, text, bounds, clickable = clickable, scrollable = scrollable)
        fun rect(top: Int, bottom: Int) = ScreenRect(0, top, 720, bottom)
        val chrome = listOf(
            node(emptyList(), "FrameLayout", display),
            node(listOf(0), "RecyclerView", rect(144, 1600), scrollable = true),
            node(listOf(1), "FrameLayout", ScreenRect(500, 1400, 720, 1480), clickable = true),
            node(listOf(1, 0), "ViewGroup", ScreenRect(510, 1410, 700, 1470)),
            node(listOf(1, 0, 0), "ImageView", ScreenRect(530, 1420, 570, 1460)),
            node(listOf(1, 0, 1), "TextView", ScreenRect(580, 1420, 680, 1460), "评论")
        )
        fun comment(index: Int, top: Int): List<MomoPageInspector.ContentNode> {
            val row = listOf(0, index)
            val shell = row + listOf(0, 0, 0)
            val avatar = shell + 0
            val content = shell + 1
            val action = shell + 2
            return listOf(
                node(row, "FrameLayout", rect(top, top + 200), clickable = true),
                node(row + 0, "ViewGroup", rect(top, top + 200)),
                node(row + listOf(0, 0), "ViewGroup", rect(top, top + 169)),
                node(shell, "FrameLayout", ScreenRect(30, top + 30, 720, top + 169)),
                node(avatar, "FrameLayout", ScreenRect(30, top + 30, 105, top + 105)),
                node(avatar + 0, "ImageView", ScreenRect(36, top + 36, 99, top + 99), clickable = true),
                node(content, "ViewGroup", ScreenRect(121, top + 30, 592, top + 169), clickable = true),
                node(content + 0, "ViewGroup", ScreenRect(121, top + 30, 247, top + 68)),
                node(content + listOf(0, 0), "TextView", ScreenRect(121, top + 30, 247, top + 68), "匿名", clickable = true),
                node(content + 1, "View", ScreenRect(121, top + 74, 592, top + 116)),
                node(content + 2, "ViewGroup", ScreenRect(121, top + 126, 411, top + 159)),
                node(content + listOf(2, 0), "TextView", ScreenRect(121, top + 126, 411, top + 159), "1天前 · 1km · 回复"),
                node(action, "ViewGroup", ScreenRect(592, top + 30, 720, top + 134), clickable = true),
                node(action + 0, "ImageView", ScreenRect(632, top + 30, 680, top + 78))
            )
        }
        val title = node(listOf(0, 1), "TextView", rect(650, 710), "全部评论(51)")
        val initial = MomoPageInspector.parseBrowseContent(request, display, chrome + listOf(
            node(listOf(0, 0), "FrameLayout", rect(144, 650), clickable = true),
            node(listOf(0, 0, 0), "View", rect(170, 600)),
            title
        ) + comment(2, 710), true) as BrowseContentEvidence.Detail
        assertEquals(2, initial.bodyNodes)
        assertEquals(14, initial.commentNodes)
        assertEquals(BrowseContentCount.Known(51), initial.commentCount)
        assertTrue(initial.canContinue)

        val continued = MomoPageInspector.parseBrowseContent(request, display, chrome +
            comment(0, 200) + comment(1, 400), true) as BrowseContentEvidence.Detail
        assertEquals(0, continued.bodyNodes)
        assertEquals(28, continued.commentNodes)
        assertEquals(BrowseContentCount.Unknown.MISSING, continued.commentCount)
        assertTrue(continued.canContinue)
        assertNotEquals(initial.contentSignature, continued.contentSignature)

        val ended = MomoPageInspector.parseBrowseContent(request, display, chrome +
            comment(0, 200) + node(listOf(0, 1), "TextView", rect(450, 500), "没有更多评论了") +
            listOf(node(listOf(0, 2), "FrameLayout", rect(500, 700)),
                node(listOf(0, 2, 0), "RecyclerView", rect(510, 690), scrollable = true)), true)
            as BrowseContentEvidence.Detail
        assertEquals(14, ended.commentNodes)
        assertTrue(ended.endVisible)
        assertFalse(ended.canContinue)
    }

    private fun complete() = MomoDynamicDetailFingerprintSignals(
        packageMatches = true,
        snapshotComplete = true,
        authorAvatarEntry = true,
        followAction = true,
        overflowAction = true,
        mainContentList = true,
        fixedBottomCommentAction = true,
        headerControlsShareShell = true,
        commentActionOutsideContentList = true
    )

    @Test fun allFourStableControlsAndTheirContainerRelationshipsConfirmDetail() {
        assertEquals(
            "AUTHOR_HEADER_TRIO_AND_FIXED_BOTTOM_COMMENT",
            MomoDynamicDetailFingerprintPolicy.matchedPath(complete())
        )
        assertTrue(MomoDynamicDetailFingerprintPolicy.isConfirmed(complete()))
    }

    @Test fun everyOneOfTheFourControlsIsMandatory() {
        val valid = complete()
        val missingControls = listOf(
            "author avatar" to valid.copy(authorAvatarEntry = false),
            "follow action" to valid.copy(followAction = false),
            "overflow action" to valid.copy(overflowAction = false),
            "fixed bottom comment action" to valid.copy(fixedBottomCommentAction = false)
        )
        for ((caseName, signals) in missingControls) {
            assertFalse(caseName, MomoDynamicDetailFingerprintPolicy.isConfirmed(signals))
        }
    }

    @Test fun headerControlsMustBelongToTheSameHeaderShell() {
        assertFalse(
            MomoDynamicDetailFingerprintPolicy.isConfirmed(
                complete().copy(headerControlsShareShell = false)
            )
        )
    }

    @Test fun bottomCommentLauncherMustBeOutsideTheDynamicContentRecyclerView() {
        assertFalse(
            MomoDynamicDetailFingerprintPolicy.isConfirmed(
                complete().copy(commentActionOutsideContentList = false)
            )
        )
    }

    @Test fun contentListRemainsMandatoryAndOnlyOneCompletePathExists() {
        assertFalse(
            MomoDynamicDetailFingerprintPolicy.isConfirmed(
                complete().copy(mainContentList = false)
            )
        )
    }

    @Test fun incompleteSnapshotOrWrongPackageFailsClosed() {
        val invalidSnapshots = listOf(
            "incomplete snapshot" to complete().copy(snapshotComplete = false),
            "wrong package" to complete().copy(packageMatches = false)
        )
        for ((caseName, signals) in invalidSnapshots) {
            assertFalse(caseName, MomoDynamicDetailFingerprintPolicy.isConfirmed(signals))
        }
    }

    @Test fun videoIdentityPreservesObservedStructureAndRejectsUncorroboratedActivity() {
        val observed = MomoVideoViewerFingerprintSignals(
            packageMatches = true, snapshotComplete = true, videoActivityMatches = true,
            conflictingHome = false, fullScreenMedia = true, pairedTopTabs = true, topPublishEntry = true
        )
        assertEquals("FULL_SCREEN_MEDIA_AND_PAIRED_TOP_TABS",
            MomoDynamicDetailFingerprintPolicy.videoMatchedPath(observed.copy(topPublishEntry = false)))
        assertEquals("FULL_SCREEN_MEDIA_AND_TOP_PUBLISH_ENTRY",
            MomoDynamicDetailFingerprintPolicy.videoMatchedPath(observed.copy(pairedTopTabs = false)))
        val missingActivity = observed.copy(videoActivityMatches = false)
        // The supplied full-screen video tree confirms all three structural anchors.
        // Missing Activity alone is not a failure; missing independent structure still is.
        assertEquals("FULL_SCREEN_MEDIA_AND_BOTH_TOP_ANCHORS",
            MomoDynamicDetailFingerprintPolicy.videoMatchedPath(missingActivity))
        for (invalid in listOf(
            missingActivity.copy(fullScreenMedia = false),
            missingActivity.copy(pairedTopTabs = false),
            missingActivity.copy(topPublishEntry = false),
            missingActivity.copy(snapshotComplete = false),
            missingActivity.copy(packageMatches = false),
            missingActivity.copy(conflictingHome = true),
            observed.copy(fullScreenMedia = false),
            observed.copy(pairedTopTabs = false, topPublishEntry = false),
            observed.copy(snapshotComplete = false),
            observed.copy(packageMatches = false),
            observed.copy(conflictingHome = true)
        )) assertNull(MomoDynamicDetailFingerprintPolicy.videoMatchedPath(invalid))
    }

    @Test fun postAndCommentPayloadAreNotFingerprintInputs() {
        // No comment count, comment text, empty-state copy, post text, photo count or like count
        // participates in the identity policy; only the fixed four controls and structure do.
        assertTrue(MomoDynamicDetailFingerprintPolicy.isConfirmed(complete()))
    }
}

/** B03 component evidence: production Android workflow, simulated platform ports. */
class AndroidBrowseWorkflowReturnTest {
    @Test
    fun detailReturnRequiresFreshMatchingFeedBeforeNextScroll() {
        verifyWorkflowReturn(openImageCard = false)
        verifyWorkflowReturn(openImageCard = true)
    }

    @Test
    fun twoDeferredCardTapsReacquireAndCompleteRealWorkflowThroughNextScroll() {
        verifyWorkflowReturn(openImageCard = true, deferredTaps = 2)
    }

    @Test
    fun rejectedCardRescanReportsFaultAndRecoversBeforeNextCardTap() {
        verifyWorkflowReturn(openImageCard = true, deferredTaps = 2, rejectFirstRescan = true)
    }

    @Test
    fun projectedDetailWithUnknownCommentCountReadsAndScrollsWithoutGestureWindow() {
        verifyWorkflowReturn(
            openImageCard = false, scrollText = true, parseVisibleDetail = true, missingAuxWindowDuringContent = true
        )
    }

    @Test
    fun projectedSameWindowSingleImageReadsWithoutGestureWindow() {
        verifyWorkflowReturn(
            openImageCard = true, singleImage = true, knownLowHeatComments = true,
            missingAuxWindowDuringContent = true, samePhysicalWindow = true
        )
    }

    @Test
    fun unknownPhysicalPopupCloseIsNotReplayedAndPreDispatchRejectionDoesNotSpendBudget() {
        val window = WindowRef("com.immomo.momo", "DialogActivity", 4L, 31)
        val popup = PopupEvidence(
            signature = "popup-a", critical = false,
            containerTarget = NodeTarget(window, NodePath(listOf(0)), "com.immomo.momo:id/dialog"),
            closeTarget = NodeTarget(window, NodePath(listOf(0, 1)), "com.immomo.momo:id/close"),
            closeBounds = ScreenRect(100, 100, 160, 160),
            closeTargetBounds = ScreenRect(80, 80, 180, 180),
            description = "safe close", targetWindow = window
        )
        for (safeAtDispatch in listOf(true, false)) {
            var captureContextCalls = 0
            var gestureSubmissions = 0
            var platformCalls = 0
            var proofCalls = 0
            val scheduler = object : TaskScheduler {
                override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask = ScheduledTask { }
            }
            val gateway = strictPort(AccessibilityGateway::class.java) { name, _ ->
                when (name) {
                    "displayMetrics" -> DisplayMetricsSnapshot(720, 1600, 2f)
                    "currentGestureWindow" -> window
                    "isWindowCurrent" -> true
                    else -> error("Unexpected gateway call: $name")
                }
            }
            val social = strictPort(SocialBrowsePort::class.java) { name, args ->
                when (name) {
                    "inspectPopup" -> popup
                    "isSafePopupCloseCurrent" -> {
                        assertEquals(popup, args[0]); proofCalls++; safeAtDispatch
                    }
                    else -> error("Unexpected social browse call: $name")
                }
            }
            val overlay = strictPort(OverlayPort::class.java) { name, _ -> error("Unexpected overlay call: $name") }
            lateinit var workflow: AndroidAccountBrowseWorkflow
            val gesture = strictPort(GestureApi::class.java) { name, args ->
                when (name) {
                    "captureContext" -> {
                        captureContextCalls++
                        GestureExecutionContext(1L, args[0] as WindowRef, args[1] as GestureCoordinateContext)
                    }
                    "execute" -> {
                        gestureSubmissions++
                        val request = args[0] as GestureIntentRequest
                        val listener = args[1] as GestureExecutionListener
                        assertNull(workflow.inspectBoundSafetyClose("unrelated"))
                        assertFalse(listener.isDispatchTargetCurrent("unrelated"))
                        assertEquals(safeAtDispatch, workflow.inspectBoundSafetyClose(request.id))
                        assertEquals(safeAtDispatch, listener.isDispatchTargetCurrent(request.id))
                        if (safeAtDispatch) {
                            platformCalls++
                            listener.onResult(GestureExecutionResult(request.id, GestureExecutionStatus.CANCELLED))
                        } else listener.onResult(GestureExecutionResult(request.id, GestureExecutionStatus.DEFERRED))
                        assertNull(workflow.inspectBoundSafetyClose(request.id))
                        assertFalse(listener.isDispatchTargetCurrent(request.id))
                        GestureSubmission.ACCEPTED
                    }
                    else -> error("Unexpected gesture call: $name")
                }
            }
            workflow = AndroidAccountBrowseWorkflow(
                accessibilityGateway = gateway, gesturePolicy = gesture, taskScheduler = scheduler,
                isBrowseModeActive = { true }, socialBrowsePort = social, overlayPort = overlay,
                isMonitoringRunning = { true }, targetPackage = { "com.immomo.momo" },
                monitorPageContext = { "" }, onLog = {}, pageObservationCoordinator = PageObservationCoordinator(scheduler)
            )
            val runtime = (workflow.javaClass.getDeclaredField("accountBrowseRuntime\$delegate")
                .apply { isAccessible = true }.get(workflow) as Lazy<*>).value as AccountBrowseRuntime
            runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_DYNAMIC_TAB)
            workflow.startIfIdle()
            val inspectPopupAction = workflow.javaClass.getDeclaredMethod("handleMomoPopup").apply { isAccessible = true }
            assertEquals(true, inspectPopupAction.invoke(workflow))
            if (safeAtDispatch) assertEquals(true, inspectPopupAction.invoke(workflow))
            assertEquals(1, captureContextCalls)
            assertEquals(1, gestureSubmissions)
            assertEquals(2, proofCalls)
            assertEquals(if (safeAtDispatch) 1 else 0, platformCalls)
            assertEquals(safeAtDispatch, runtime.session.popupOutcomeUnknown)
            assertEquals(if (safeAtDispatch) 1 else 0, runtime.session.popupActionAttempts)
        }
    }

    @Test
    fun retainedPageGateUsesStructuredObstructionAndIgnoresDiagnosticWording() {
        val recovery = com.freedom.adapters.accessibility.android.AccountBrowseRecoveryExecutor()
        val page = BrowsePageEvidence(
            packageName = "com.immomo.momo", activityClass = "FeedActivity",
            pageKind = BrowsePageKind.DETAIL, fingerprint = "detail-fingerprint",
            confidence = 100, reason = "diagnostic mentions 遮挡 but tree shows page"
        )

        assertFalse(recovery.isRetainedObstructionEvidence(page))
        assertTrue(recovery.isConfirmedDetailPage(page))

        val retained = page.copy(
            confidence = 35,
            reason = "logger text changed",
            obstructionEvidence = BrowsePageObstructionEvidence(
                source = BrowsePageObstructionEvidence.Source.DIALOG_WINDOW,
                blockingWindowId = 91
            )
        )
        assertTrue(recovery.isRetainedObstructionEvidence(retained))
        assertFalse(recovery.isConfirmedDetailPage(retained))
        assertEquals(91, retained.obstructionEvidence?.blockingWindowId)
    }

    @Test
    fun physicalPopupCloseRequiresSameFreshTargetAndDoesNotSpendBudgetBeforeDispatch() {
        data class Outcome(val inspections: Int, val contextCaptures: Int, val submissions: Int, val attempts: Int)
        val window = WindowRef("com.immomo.momo", "DialogActivity", 4L, 31)
        val closeBounds = ScreenRect(100, 100, 160, 160)
        val closeTargetBounds = ScreenRect(80, 80, 180, 180)
        val popup = PopupEvidence(
            signature = "popup-a", critical = false,
            containerTarget = NodeTarget(window, NodePath(listOf(0)), "com.immomo.momo:id/dialog"),
            closeTarget = NodeTarget(window, NodePath(listOf(0, 1)), "com.immomo.momo:id/close"),
            closeBounds = closeBounds, closeTargetBounds = closeTargetBounds,
            description = "safe close", targetWindow = window
        )
        fun attempt(freshPopup: PopupEvidence): Outcome {
            var inspections = 0
            var contextCaptures = 0
            var submissions = 0
            val scheduler = object : TaskScheduler {
                override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask = ScheduledTask { }
            }
            val gateway = strictPort(AccessibilityGateway::class.java) { name, _ ->
                when (name) {
                    "displayMetrics" -> DisplayMetricsSnapshot(720, 1600, 2f)
                    else -> error("Unexpected gateway call: $name")
                }
            }
            val social = strictPort(SocialBrowsePort::class.java) { name, _ ->
                when (name) {
                    "inspectPopup" -> if (inspections++ == 0) popup else freshPopup
                    else -> error("Unexpected social browse call: $name")
                }
            }
            val overlay = strictPort(OverlayPort::class.java) { name, _ ->
                error("Unexpected overlay call: $name")
            }
            val gesture = strictPort(GestureApi::class.java) { name, _ ->
                when (name) {
                    "captureContext" -> { contextCaptures++; null }
                    "execute" -> { submissions++; GestureSubmission.ACCEPTED }
                    else -> error("Unexpected gesture call: $name")
                }
            }
            val workflow = AndroidAccountBrowseWorkflow(
                accessibilityGateway = gateway, gesturePolicy = gesture, taskScheduler = scheduler,
                isBrowseModeActive = { true }, socialBrowsePort = social, overlayPort = overlay,
                isMonitoringRunning = { true }, targetPackage = { "com.immomo.momo" },
                monitorPageContext = { "" }, onLog = {},
                pageObservationCoordinator = PageObservationCoordinator(scheduler)
            )
            workflow.javaClass.getDeclaredMethod("handleMomoPopup").apply { isAccessible = true }
                .invoke(workflow)
            val session = workflow.javaClass.getDeclaredMethod("getAccountBrowseSession").apply {
                isAccessible = true
            }.invoke(workflow) as com.freedom.features.accountbrowse.AccountBrowseSessionStatePort
            return Outcome(inspections, contextCaptures, submissions, session.popupActionAttempts)
        }

        val unchangedTarget = attempt(popup)
        assertEquals(2, unchangedTarget.inspections)
        assertEquals(1, unchangedTarget.contextCaptures)
        assertEquals(0, unchangedTarget.submissions)
        assertEquals(0, unchangedTarget.attempts)

        for (invalid in listOf(
            popup.copy(closeTargetBounds = ScreenRect(81, 80, 181, 180)),
            popup.copy(critical = true),
            popup.copy(targetWindow = window.copy(generation = 5L)),
            popup.copy(closeTarget = null),
            popup.copy(closeTarget = NodeTarget(window, NodePath(listOf(1)), "other")),
            popup.copy(closeBounds = ScreenRect(300, 300, 350, 350)),
            popup.copy(signature = "different-popup")
        )) {
            val movedTarget = attempt(invalid)
            assertEquals(2, movedTarget.inspections)
            assertEquals(0, movedTarget.contextCaptures)
            assertEquals(0, movedTarget.submissions)
            assertEquals(0, movedTarget.attempts)
        }
    }

    @Test
    fun textReadingWaitsForFreshContentBeforeContinuingToVerifiedReturn() {
        verifyWorkflowReturn(openImageCard = false, scrollText = true)
    }

    @Test
    fun richTextContinuesPastFormerTimeAndSwipeLimitsUntilContentEnd() {
        verifyWorkflowReturn(openImageCard = false, scrollText = true, textScreens = 7)
    }

    @Test
    fun twoCompletedMotionlessProbesWithStableContentConfirmEndWithoutCountingSwipes() {
        verifyWorkflowReturn(openImageCard = false, scrollText = true, textChanges = false, bottomNoMotion = true)
    }

    @Test
    fun unchangedTextAfterScrollNeverReplaysTheGestureOrPrematurelyReturns() {
        verifyWorkflowReturn(openImageCard = false, scrollText = true, textChanges = false)
    }

    @Test
    fun longImageVisitStillRequiresPlannedSwipeAndVerifiedIndex() {
        verifyWorkflowReturn(openImageCard = true, longImageVisit = true)
    }

    @Test
    fun unverifiedCommentOverlayBlocksUnderlyingPagingAndBack() {
        verifyWorkflowReturn(openImageCard = true, obstruction = ImageCommentOverlay.OPEN)
        verifyWorkflowReturn(openImageCard = true, longImageVisit = true, obstruction = ImageCommentOverlay.OPEN)
        verifyWorkflowReturn(openImageCard = true, obstruction = ImageCommentOverlay.OPEN,
            imageEvidenceFailure = BrowseContentUnavailable.FOREIGN_NODE)
    }

    @Test
    fun commentObstructionRecoveryPreservesTheOriginalImageVisitAndInterval() {
        verifyWorkflowReturn(openImageCard = true, obstruction = ImageCommentOverlay.OPEN, recoverObstruction = true)
    }

    @Test
    fun overlayDuringImageVerificationCannotCountOrReplayThePendingSwipe() {
        verifyWorkflowReturn(openImageCard = true, obstructPendingSwipe = true)
    }

    @Test
    fun ownedImageCommentsScrollToEndThenUseSingleDetailBack() {
        verifyWorkflowReturn(openImageCard = true, readImageComments = true)
        verifyWorkflowReturn(openImageCard = true, readImageComments = true, firstReturnStaysOnSource = true)
    }

    @Test
    fun lateHeatOpensCommentsWithoutRestartingImageVisit() {
        verifyWorkflowReturn(openImageCard = true, readImageComments = true, heatArrivesAfterPlanning = true)
    }

    @Test
    fun lowHeatWithKnownCommentsDoesNotOpenCommentSheet() {
        verifyWorkflowReturn(openImageCard = true, knownLowHeatComments = true)
        verifyWorkflowReturn(openImageCard = true, singleImage = true, knownLowHeatComments = true,
            missingAuxWindowAfterImagePlan = true)
    }

    @Test
    fun structurallyOwnedLoadingSheetReturnsWithoutFakingReadingCompletion() {
        verifyWorkflowReturn(openImageCard = true, readImageComments = true, commentBodyUnavailable = true)
    }

    @Test
    fun unconfirmedCommentOpeningNeverAdoptsOrClosesSheet() {
        verifyWorkflowReturn(openImageCard = true, readImageComments = true, unconfirmedCommentOpen = true)
    }

    @Test
    fun commentOverlayAppearingAtFinalActionCheckBlocksSwipeAndBack() {
        verifyWorkflowReturn(openImageCard = true, lateObstruction = true)
        verifyWorkflowReturn(openImageCard = true, singleImage = true, lateObstruction = true)
    }

    @Test
    fun optionalImageEvidenceFailureDoesNotBlockVerifiedPagingAndReturn() {
        for (reason in listOf(BrowseContentUnavailable.SCAN_INCOMPLETE, BrowseContentUnavailable.NODE_READ_FAILED,
            BrowseContentUnavailable.STRUCTURE_UNCONFIRMED, BrowseContentUnavailable.FOREIGN_NODE,
            BrowseContentUnavailable.CHILD_UNAVAILABLE, BrowseContentUnavailable.TIME_LIMIT,
            BrowseContentUnavailable.WINDOW_CHANGED)) {
            verifyWorkflowReturn(openImageCard = true, imageEvidenceFailure = reason)
        }
    }

    @Test
    fun unavailableTextEvidenceSafelyReturnsWithoutClaimingContentEnd() {
        verifyWorkflowReturn(openImageCard = false, textEvidenceFailure = BrowseContentUnavailable.CHILD_UNAVAILABLE)
    }

    @Test
    fun detailReturnNotDispatchedUsesBackoffAndReacquiresTarget() {
        verifyWorkflowReturn(openImageCard = false, deferredReturns = 3)
    }

    private fun verifyWorkflowReturn(
        openImageCard: Boolean,
        deferredTaps: Int = 0,
        rejectFirstRescan: Boolean = false,
        scrollText: Boolean = false,
        textChanges: Boolean = true,
        longImageVisit: Boolean = false,
        obstruction: ImageCommentOverlay? = null,
        recoverObstruction: Boolean = false,
        obstructPendingSwipe: Boolean = false,
        lateObstruction: Boolean = false,
        singleImage: Boolean = false,
        textScreens: Int = 2,
        bottomNoMotion: Boolean = false,
        readImageComments: Boolean = false,
        unconfirmedCommentOpen: Boolean = false,
        imageEvidenceFailure: BrowseContentUnavailable? = null,
        textEvidenceFailure: BrowseContentUnavailable? = null,
        knownLowHeatComments: Boolean = false,
        commentBodyUnavailable: Boolean = false,
        missingAuxWindowAfterImagePlan: Boolean = false,
        heatArrivesAfterPlanning: Boolean = false,
        parseVisibleDetail: Boolean = false,
        missingAuxWindowDuringContent: Boolean = false,
        samePhysicalWindow: Boolean = false,
        firstReturnStaysOnSource: Boolean = false,
        deferredReturns: Int = 0
    ) {
        val pkg = "com.immomo.momo"
        val feedWindow = WindowRef(pkg, "MainActivity", 2L, 22)
        val imageWindow = WindowRef(
            pkg, if (openImageCard) "ImageActivity" else "DetailActivity", 3L,
            if (samePhysicalWindow) feedWindow.windowId else 21
        )
        val detail = projectObservedBrowsePage(imageWindow,
            if (openImageCard) BrowsePageKind.IMAGE_VIEWER else BrowsePageKind.DETAIL,
            "detail-window", 100, "FRESH_READ")
        val feed = projectObservedBrowsePage(feedWindow, BrowsePageKind.DYNAMIC_FEED,
            "feed-window", 100, "FRESH_READ")
        val original = "card-a | card-b | card-c | card-d"
        val viewport = ScreenRect(0, 200, 720, 1400)
        var cardBounds = ScreenRect(0, 300, 720, 1000)
        var page = if (openImageCard) feed else detail
        var visibleSnapshot = original
        var scrollPlans = 0
        var cardSelections = 0
        var imageIndex = 1
        var overlayState = ImageCommentOverlay.CLOSED
        var imageContentReads = 0
        var imageObstructionReads = 0
        val imageVisits = mutableSetOf<Long>()
        var readingClock = 0L
        var textScreen = 0
        var commentScreen = 0
        val commentScreens = 7
        fun readVisibleDetail(request: BrowseContentRequest): BrowseContentEvidence {
            fun node(path: List<Int>, kind: String, top: Int, bottom: Int, text: String = "",
                     id: String = "", clickable: Boolean = false, scrollable: Boolean = false) =
                MomoPageInspector.ContentNode(path, id, kind, text, ScreenRect(0, top, 720, bottom),
                    clickable = clickable, scrollable = scrollable)
            val nodes = listOf(
                node(emptyList(), "FrameLayout", 0, 1600),
                node(listOf(0), "RecyclerView", 200, 1520, scrollable = true),
                node(listOf(0, 0), "ViewGroup", 200, 500),
                node(listOf(0, 0, 0), "TextView", 200, 340, "screen-$textScreen"),
                node(listOf(0, 1), "ViewGroup", 600, 840, id = "view_comment_info"),
                node(listOf(0, 1, 0), "TextView", 640, 740, "comment-$textScreen", id = "tv_comment_content"),
                MomoPageInspector.ContentNode(listOf(1), "", "FrameLayout", "", ScreenRect(500, 1400, 720, 1480),
                    clickable = true),
                MomoPageInspector.ContentNode(listOf(1, 0), "", "ViewGroup", "", ScreenRect(510, 1410, 700, 1470)),
                MomoPageInspector.ContentNode(listOf(1, 0, 0), "", "ImageView", "", ScreenRect(530, 1420, 570, 1460)),
                MomoPageInspector.ContentNode(listOf(1, 0, 1), "", "TextView", "评论", ScreenRect(580, 1420, 680, 1460))
            ) + if (textScreen == textScreens - 1)
                listOf(node(listOf(0, 2), "TextView", 900, 950, "没有更多评论了")) else emptyList()
            return MomoPageInspector.parseBrowseContent(request, ScreenRect(0, 0, 720, 1600), nodes, true)
        }
        val commentEntry = ScreenRect(420, 1400, 510, 1490)
        val commentViewport = ScreenRect(0, 578, 720, 1469)
        val scheduledDelays = mutableListOf<Long>()
        val requests = mutableListOf<GestureIntentRequest>()
        val actions = mutableListOf<MomoNavigationController.ReturnSource>()
        val returnCommands = mutableListOf<String>()
        val deferredReturnCommands = mutableListOf<String>()
        var returnTargetReads = 0
        val callbacks = mutableListOf<() -> Unit>()
        val pendingCardTerminals = mutableListOf<() -> Unit>()
        val diagnostics = mutableListOf<com.freedom.core.logging.RunDiagnosticInput>()
        var rejectNextSchedule = false
        lateinit var workflow: AndroidAccountBrowseWorkflow
        var observedObstruction = false
        val scheduler = object : TaskScheduler {
            override fun schedule(delayMillis: Long, task: () -> Unit): ScheduledTask {
                if (rejectNextSchedule) {
                    rejectNextSchedule = false
                    throw java.util.concurrent.RejectedExecutionException("fixture rescan rejected")
                }
                scheduledDelays += delayMillis
                val timed = { readingClock += delayMillis; task() }
                callbacks += timed
                return ScheduledTask { callbacks.remove(timed) }
            }
        }
        val gateway = strictPort(AccessibilityGateway::class.java) { name, args ->
            when (name) {
                "displayMetrics" -> DisplayMetricsSnapshot(720, 1600, 2f)
                "currentGestureWindow" -> when {
                    page == feed -> feedWindow
                    missingAuxWindowDuringContent -> null
                    missingAuxWindowAfterImagePlan && imageContentReads > 0 -> null
                    else -> imageWindow
                }
                "isWindowCurrent" -> args.single() == if (page == feed) feedWindow else imageWindow
                "performGlobalAction" -> throw AssertionError("Dynamic return must use its own component")
                else -> error("Unexpected gateway call: $name")
            }
        }
        val social = strictPort(SocialBrowsePort::class.java) { name, args ->
            when (name) {
                "getDetailActivityClass" -> detail.activityClass
                "supportsTargetPackage" -> args.single() == pkg
                "isMainActivity" -> args.single() == feed.activityClass
                "isDetailActivity" -> args.single() == detail.activityClass
                "isImageBrowserActivity" -> openImageCard && args.single() == detail.activityClass
                "isVideoViewerActivity" -> false
                "inspectPage" -> {
                    // Model the common page inspector rejecting an actual unowned obstruction.
                    // A single image never runs the paging-specific check.
                    if (lateObstruction && singleImage && page == detail &&
                        workflow.phase == AccountBrowsePhase.DETAIL_DWELL) {
                        overlayState = ImageCommentOverlay.OPEN
                        observedObstruction = true
                    }
                    if (page == detail && observedObstruction && overlayState == ImageCommentOverlay.OPEN)
                        page.copy(
                            pageKind = BrowsePageKind.UNKNOWN, confidence = 0,
                            reason = "temporary obstruction observed",
                            obstructionEvidence = BrowsePageObstructionEvidence(
                                BrowsePageObstructionEvidence.Source.SAME_WINDOW_POPUP
                            )
                        )
                    else page
                }
                "inspectPopup" -> null
                "hasImageNavigationObstruction" -> {
                    assertEquals(detail, args.single())
                    imageObstructionReads++
                    if (lateObstruction && imageObstructionReads == 2) overlayState = ImageCommentOverlay.OPEN
                    (overlayState == ImageCommentOverlay.OPEN).also { if (it) observedObstruction = true }
                }
                "inspectDetail" -> DetailEvidence(page == feed,
                    page == detail && !(observedObstruction && overlayState == ImageCommentOverlay.OPEN),
                    detail.fingerprint, "FRESH_READ")
                "selectVisibleFeedCard" -> {
                    cardSelections++
                    FeedSelectionResult(FeedCardCandidate(cardBounds, "image-card", feedWindow, cardBounds),
                        1, 0, 0, 0, "FRESH_READ", feed.fingerprint, original, observationWindow = feedWindow)
                }
                "readImageCommentStructure" -> {
                    val request = args.single() as BrowseContentRequest
                    assertEquals(imageWindow, request.window)
                    assertTrue(readImageComments)
                    BrowseContentEvidence.Image(
                        request, ImageIndexReadResult.Confirmed(
                            ImageSequencePosition(imageIndex, if (singleImage) 1 else 2),
                            detail.fingerprint, imageWindow, viewport),
                        BrowseContentCount.Unknown.MISSING, BrowseContentCount.Unknown.MISSING,
                        overlayState, if (overlayState == ImageCommentOverlay.OPEN) commentViewport else null,
                        null, false, null
                    )
                }
                "readBrowseContent" -> {
                    val request = args.single() as BrowseContentRequest
                    assertEquals(imageWindow, request.window)
                    if (request.pageKind == BrowsePageKind.IMAGE_VIEWER) {
                        imageVisits += request.visitId
                        imageContentReads++
                    }
                    if (request.pageKind == BrowsePageKind.IMAGE_VIEWER && imageEvidenceFailure != null) {
                        BrowseContentEvidence.Unknown(imageEvidenceFailure)
                    } else if (request.pageKind == BrowsePageKind.IMAGE_VIEWER &&
                        commentBodyUnavailable && overlayState == ImageCommentOverlay.OPEN) {
                        BrowseContentEvidence.Unknown(BrowseContentUnavailable.SCAN_INCOMPLETE)
                    } else if (request.pageKind == BrowsePageKind.IMAGE_VIEWER) BrowseContentEvidence.Image(
                        request, ImageIndexReadResult.Confirmed(
                            ImageSequencePosition(imageIndex, if (singleImage) 1 else 2), detail.fingerprint, imageWindow, viewport
                        ),
                        BrowseContentCount.Known(2),
                        when {
                            readImageComments && (!heatArrivesAfterPlanning || imageIndex == 2) ->
                                BrowseContentCount.Known(129)
                            knownLowHeatComments -> BrowseContentCount.Known(1)
                            else -> BrowseContentCount.Unknown.MISSING
                        },
                        overlayState,
                        if (readImageComments && overlayState == ImageCommentOverlay.OPEN) commentViewport else null,
                        if (readImageComments && overlayState == ImageCommentOverlay.CLOSED) commentEntry else null,
                        readImageComments && !commentBodyUnavailable && overlayState == ImageCommentOverlay.OPEN &&
                            commentScreen < commentScreens - 1,
                        if (readImageComments && !commentBodyUnavailable && overlayState == ImageCommentOverlay.OPEN)
                            "comment-screen-$commentScreen" else null,
                        overlayVisibleCommentNodes = if (readImageComments && !commentBodyUnavailable) 5 else 0,
                        overlayEndVisible = readImageComments && !commentBodyUnavailable && commentScreen == commentScreens - 1
                    ) else if (textEvidenceFailure != null) {
                        BrowseContentEvidence.Unknown(textEvidenceFailure)
                    } else if (parseVisibleDetail) readVisibleDetail(request)
                    else BrowseContentEvidence.Detail(
                        request, viewport, 49, 41, BrowseContentCount.Known(51),
                        canContinue = scrollText && textScreen < textScreens - 1,
                        endVisible = textScreen == textScreens - 1,
                        contentSignature = "screen-$textScreen"
                    )
                }
                "readImageIndex" -> ImageIndexReadResult.Confirmed(
                    ImageSequencePosition(imageIndex, if (singleImage) 1 else 2), detail.fingerprint, imageWindow, viewport)
                "inspectFeed" -> FeedEvidence(page == feed, feed.fingerprint, 4, viewport, "FRESH_READ")
                "captureVisibleFeedSnapshot" -> visibleSnapshot
                "loadFeedGestureProfile" -> FeedGestureProfile(500L)
                "planFeedGesture" -> {
                    scrollPlans++
                    FeedGesturePlan(viewport, "FeedList", args.single() as FeedGestureProfile,
                        WindowRef(pkg, feed.activityClass, 2L, 22))
                }
                else -> error("Unexpected browse port call: $name")
            }
        }
        val overlay = strictPort(OverlayPort::class.java) { name, _ ->
            when (name) {
                "isMonitorAttached" -> false
                "hideFirstSwipeCountdown" -> Unit
                else -> error("Unexpected overlay call: $name")
            }
        }
        val gesture = strictPort(GestureApi::class.java) { name, args ->
            when (name) {
                "captureContext" -> GestureExecutionContext(1L, args[0] as WindowRef,
                    args[1] as GestureCoordinateContext)
                "execute" -> {
                    val request = args[0] as GestureIntentRequest
                    requests += request
                    when (val intent = request.intent) {
                        is GestureIntent.Tap -> {
                            assertTrue(openImageCard)
                            if (request.id.startsWith("accountbrowse-detail-comment-open-")) {
                                assertTrue(readImageComments)
                                assertEquals(imageWindow, request.executionContext.targetWindow)
                                assertEquals(commentEntry, intent.targetBounds)
                                assertEquals(2, imageIndex)
                                assertTrue(actions.isEmpty())
                                val listener = args[1] as GestureExecutionListener
                                assertTrue(listener.isDispatchTargetCurrent(request.id))
                                listener.onDispatched(request.id, readingClock)
                                overlayState = ImageCommentOverlay.OPEN
                                assertNotNull(workflow.imageCommentReadinessScope(null, true))
                                assertNull(workflow.imageCommentReadinessScope(request.id, false))
                            } else {
                            assertEquals(feedWindow, request.executionContext.targetWindow)
                            assertEquals(cardBounds, intent.targetBounds)
                            val listener = args[1] as GestureExecutionListener
                            assertTrue("Every new card, including a reselected one, must pass its live phase gate",
                                listener.isDispatchTargetCurrent(request.id))
                            if (requests.size <= deferredTaps) {
                                // Accepted by the queue, then explicitly deferred before platform dispatch.
                                // Deliver after execute() has returned to exercise the asynchronous terminal path.
                                pendingCardTerminals += {
                                    listener.onResult(GestureExecutionResult(request.id, GestureExecutionStatus.DEFERRED))
                                }
                            } else {
                                listener.onDispatched(request.id, 100L)
                                page = detail
                            }
                            }
                        }
                        is GestureIntent.VerticalSwipe -> {
                            assertTrue(scrollText || readImageComments)
                            assertEquals(imageWindow, request.executionContext.targetWindow)
                            assertEquals(VerticalSwipeDirection.UP, intent.direction)
                            val expectedViewport = if (readImageComments) commentViewport else viewport
                            assertEquals(expectedViewport, intent.viewport)
                            assertTrue(actions.isEmpty())
                            val listener = args[1] as GestureExecutionListener
                            assertTrue(listener.isDispatchTargetCurrent(request.id))
                            if (readImageComments) {
                                val scope = requireNotNull(workflow.imageCommentReadinessScope(request.id, false))
                                val fresh = social.readBrowseContent(scope.comment.request) as BrowseContentEvidence.Image
                                assertTrue(scope.accepts(fresh))
                                assertNull(workflow.imageCommentReadinessScope("wrong-scroll-command", false))
                                assertNull(workflow.imageCommentReadinessScope(null, false))
                                assertFalse(scope.accepts(fresh.copy(overlay = ImageCommentOverlay.CLOSED)))
                                assertFalse(scope.accepts(fresh.copy(overlayContentSignature = "stale-signature")))
                                assertFalse(scope.accepts(fresh.copy(commentViewport = ScreenRect(0, 0, 720, 1600))))
                                assertFalse(scope.accepts(fresh.copy(index = ImageIndexReadResult.Confirmed(
                                    ImageSequencePosition(1, 2), detail.fingerprint, imageWindow, viewport))))
                            }
                            listener.onDispatched(request.id, readingClock)
                            if (readImageComments) {
                                assertNull(workflow.imageCommentReadinessScope(request.id, false))
                                assertEquals(ImageCommentOverlay.OPEN, overlayState)
                                assertTrue(commentScreen < commentScreens - 1)
                                commentScreen++
                            }
                            if (!bottomNoMotion) {
                                val raw = AccessibilityEventEnvelope(
                                    AccessibilityEventType.VIEW_SCROLLED, pkg, "RecyclerView", emptySet(),
                                    readingClock, emptyList(), null,
                                    AccessibilitySourceSnapshot(
                                        "RecyclerView", "", null, null, expectedViewport, false, false, true, false
                                    ),
                                    windowId = imageWindow.windowId, pageGeneration = imageWindow.generation
                                )
                                // The fake GestureApi has no platform dispatch ledger. Run the real
                                // source classifier as the Android pipeline does, without fabricating
                                // SELF_INJECTED or treating the queue callback as platform proof.
                                val origin = com.freedom.core.accessibility.events.InputOriginClassifier()
                                    .classify(raw, imageWindow.activityClass, imageWindow.generation, pkg)
                                assertEquals(com.freedom.core.accessibility.events.InputOrigin.APPLICATION_INTERNAL,
                                    origin.origin)
                                workflow.handleManualInteractionFallback(raw.copy(inputOriginDecision = origin))
                            }
                        }
                        is GestureIntent.ImagePagingSwipe -> {
                            assertTrue(openImageCard)
                            assertEquals(imageWindow, request.executionContext.targetWindow)
                            assertEquals(ImagePagingDirection.LEFT, intent.direction)
                            assertEquals(viewport, intent.viewport)
                            assertTrue((args[1] as GestureExecutionListener).isDispatchTargetCurrent(request.id))
                            // Gesture completion alone does NOT change the observed index.
                        }
                        else -> error("Unexpected gesture before the next scroll is planned")
                    }
                    if (request.intent !is GestureIntent.Tap || requests.size > deferredTaps) {
                        val status = if (unconfirmedCommentOpen &&
                            request.id.startsWith("accountbrowse-detail-comment-open-"))
                            GestureExecutionStatus.CANCELLED else GestureExecutionStatus.COMPLETED
                        (args[1] as GestureExecutionListener).onResult(
                            GestureExecutionResult(request.id, status))
                    }
                    GestureSubmission.ACCEPTED
                }
                else -> error("Unexpected gesture port call: $name")
            }
        }
        workflow = AndroidAccountBrowseWorkflow(
            accessibilityGateway = gateway,
            gesturePolicy = gesture,
            taskScheduler = scheduler,
            isBrowseModeActive = { true },
            socialBrowsePort = social,
            overlayPort = overlay,
            isMonitoringRunning = { true },
            targetPackage = { pkg },
            monitorPageContext = { "" },
            onLog = {},
            pageObservationCoordinator = PageObservationCoordinator(scheduler),
            currentRunGeneration = { 1L },
            readingClockMs = { readingClock },
            onDiagnosticLog = diagnostics::add,
            findReturnTarget = { source, window ->
                returnTargetReads++
                MomoNavigationController.ReturnTarget(source, window, ScreenRect(25, 40, 100, 120))
            },
            submitPageReturn = { target, command, owner, currentSource, terminal ->
                assertTrue(owner())
                assertTrue(currentSource())
                assertEquals(imageWindow, target.window)
                assertEquals(if (openImageCard) MomoNavigationController.ReturnSource.IMAGE
                    else MomoNavigationController.ReturnSource.DETAIL, target.source)
                if (deferredReturnCommands.size < deferredReturns) {
                    deferredReturnCommands += command
                    terminal(ActionDispatchFact.NOT_DISPATCHED)
                    GestureSubmission.DEFERRED_NOT_READY
                } else {
                    actions += target.source
                    returnCommands += command
                    if (readImageComments && overlayState == ImageCommentOverlay.OPEN) {
                        val scope = requireNotNull(workflow.imageCommentReadinessScope(command, false))
                        assertTrue(scope.comment.ownsReturn)
                        assertEquals(command, scope.comment.returnCommandId)
                        assertNull(scope.scroll)
                        assertNull(workflow.imageCommentReadinessScope("wrong-return-command", false))
                        assertNull(workflow.imageCommentReadinessScope(null, false))
                        assertEquals(if (commentBodyUnavailable) 0 else commentScreens - 1, commentScreen)
                        assertEquals(2, imageIndex)
                        returnCommands.dropLast(1).forEach {
                            assertNull(workflow.imageCommentReadinessScope(it, false))
                        }
                    }
                    if (!firstReturnStaysOnSource || actions.size > 1) {
                        overlayState = ImageCommentOverlay.CLOSED
                        page = feed
                    }
                    terminal(com.freedom.core.accessibility.api.ActionDispatchFact.COMPLETED)
                    GestureSubmission.ACCEPTED
                }
            }
        )
        // Seed only the visit already opened by the preceding card-selection phase.
        // No test-driven phase transitions after this setup; the scheduled production
        // callbacks own detail confirmation, BACK, return proof and next-scroll planning.
        val runtime = (workflow.javaClass.getDeclaredField("accountBrowseRuntime\$delegate")
            .apply { isAccessible = true }.get(workflow) as Lazy<*>).value as AccountBrowseRuntime
        runtime.session.deadlineAt = Long.MAX_VALUE
        if (openImageCard) {
            // Seed the preceding verified feed-scroll boundary, not the opened detail.
            runtime.session.scrollEventSeen = true
            runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_CARD_OPEN)
        } else {
            runtime.session.sourceFingerprint = feed.fingerprint
            runtime.session.sourceSnapshot = original
            runtime.transitionTo(AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD)
        }
        workflow.startIfIdle()
        workflow.scheduleAccountBrowseStep(0L)

        fun step() {
            assertTrue("Production workflow must schedule the next callback", callbacks.isNotEmpty())
            callbacks.removeAt(0).invoke()
        }
        if (openImageCard) {
            repeat(deferredTaps) { index ->
                step()
                assertEquals(index + 1, requests.size)
                assertEquals((index + 1) * 2, cardSelections)
                assertEquals(AccountBrowsePhase.WAIT_FOR_CARD_OPEN, workflow.phase)
                assertTrue(runtime.session.gestureInFlight)
                assertEquals(feed, page)
                assertNull(runtime.session.cardEntryEvidence)
                rejectNextSchedule = rejectFirstRescan && index == 0
                pendingCardTerminals.removeAt(0).invoke()
                assertFalse(runtime.session.gestureInFlight)
                assertNull(runtime.session.cardEntryEvidence)
                assertEquals("", runtime.session.sourceFingerprint)
                assertEquals("", runtime.session.sourceSnapshot)
                assertEquals(AccountBrowsePhase.WAIT_FOR_SAFE_CARD, workflow.phase)
                assertTrue(actions.isEmpty())
                cardBounds = ScreenRect(0, 310 + index * 10, 720, 1010 + index * 10)
                if (rejectFirstRescan && index == 0) {
                    val fault = diagnostics.single { it.result == "CONTINUATION_FAILED" }
                    assertEquals("CARD_RESCAN_SCHEDULE_REJECTED", fault.reason)
                    assertEquals(requests.single().id, fault.actionId)
                    assertEquals(feedWindow.windowId, fault.windowId)
                    assertEquals(feedWindow.generation, fault.windowGeneration)
                    assertTrue(com.freedom.core.logging.RunIncidentEvidencePolicy.isBrowseAdmissionTrigger(fault))
                    assertFalse(runtime.canExecuteAutomaticStep())
                    step() // First fresh read-only sample.
                    assertFalse(runtime.canExecuteAutomaticStep())
                    assertEquals(1, requests.size)
                    step() // Second sample reopens the existing phase scheduler.
                    assertTrue(runtime.canExecuteAutomaticStep())
                    assertEquals(1, requests.size)
                }
            }
            step() // Production card selection, window-bound tap and completed callback.
            assertEquals((deferredTaps + 1) * 2, cardSelections)
            assertEquals(deferredTaps + 1, requests.size)
            assertEquals(AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD, workflow.phase)
            if (!rejectFirstRescan) {
                assertFalse(diagnostics.any { it.result == "CONTINUATION_FAILED" })
            }
        }
        step()
        assertEquals(AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD, workflow.phase)
        assertTrue(actions.isEmpty())
        step()
        assertEquals(AccountBrowsePhase.DETAIL_DWELL, workflow.phase)
        if (obstruction != null) {
            overlayState = obstruction
            if (longImageVisit) readingClock += 45_000L
            step()
            assertTrue(actions.isEmpty())
            assertTrue(requests.none { it.intent is GestureIntent.ImagePagingSwipe || it.intent is GestureIntent.VerticalSwipe })
            assertEquals(0, requireNotNull(runtime.session.imagePagingProgress).confirmedSwipes)
            assertFalse(runtime.canExecuteAutomaticStep())
            if (!recoverObstruction) return
            readingClock += 60_000L
            repeat(2) {
                step()
                assertFalse(runtime.canExecuteAutomaticStep())
                assertTrue(actions.isEmpty())
            }
            overlayState = ImageCommentOverlay.CLOSED
            step()
            assertFalse(runtime.canExecuteAutomaticStep())
            step()
            assertTrue(runtime.canExecuteAutomaticStep())
            assertEquals(1, imageVisits.size)
            val obstructionEvent = diagnostics.single { it.result == "IMAGE_READING_SUSPENDED" }
            val startedEvent = diagnostics.single { it.result == "IMAGE_READING_STARTED" }
            assertEquals(startedEvent.traceId, obstructionEvent.traceId)
            assertEquals(imageWindow.generation, obstructionEvent.windowGeneration)
            assertEquals("NAVIGATION_OBSTRUCTION_OR_WINDOW_INVALID", obstructionEvent.reason)
        }
        if (lateObstruction) {
            if (longImageVisit) readingClock += 45_000L
            step()
            assertEquals(1, imageContentReads)
            assertEquals(if (singleImage) 0 else 2, imageObstructionReads)
            assertEquals(ImageCommentOverlay.OPEN, overlayState)
            assertTrue(actions.isEmpty())
            assertTrue(requests.none { it.intent is GestureIntent.ImagePagingSwipe })
            assertEquals(0, requireNotNull(runtime.session.imagePagingProgress).confirmedSwipes)
            assertFalse(runtime.canExecuteAutomaticStep())
            return
        }
        if (openImageCard && !singleImage) {
            // The late-heat fixture starts with 2 images, 2 likes and unknown comments:
            // LOW. Only initially known 129 comments produce MEDIUM. Late heat may
            // enable comments but must not replace the original reading plan or tier.
            val expectedTier = if (readImageComments && !heatArrivesAfterPlanning) "MEDIUM" else "LOW"
            val expectedImageDwell = if (expectedTier == "MEDIUM") 2_000L..4_000L else 1_500L..3_000L
            val started = diagnostics.single { it.result == "IMAGE_READING_STARTED" }
            assertTrue(started.inputOriginEvidence.orEmpty().contains("tier=$expectedTier;"))
            if (heatArrivesAfterPlanning) {
                assertTrue(started.inputOriginEvidence.orEmpty().contains("commentsKnown=false;"))
            }
            if (longImageVisit) readingClock += 45_000L
            if (!recoverObstruction) {
                assertTrue("First image is read before any swipe",
                    scheduledDelays.last() in expectedImageDwell)
            }
            step() // Production image swipe request and completed callback.
            assertEquals(deferredTaps + 2, requests.size)
            assertEquals(0, requireNotNull(runtime.session.imagePagingProgress).confirmedSwipes)
            assertTrue(actions.isEmpty())
            step() // Re-reading the unchanged index must neither count nor BACK.
            assertEquals(0, requireNotNull(runtime.session.imagePagingProgress).confirmedSwipes)
            assertEquals(deferredTaps + 2, requests.size)
            assertTrue(actions.isEmpty())
            imageIndex = 2 // New platform observation, not a business state transition.
            if (obstructPendingSwipe) {
                overlayState = ImageCommentOverlay.OPEN
                step()
                assertEquals(0, requireNotNull(runtime.session.imagePagingProgress).confirmedSwipes)
                assertEquals(1, requests.count { it.intent is GestureIntent.ImagePagingSwipe })
                assertTrue(actions.isEmpty())
                overlayState = ImageCommentOverlay.CLOSED
                step()
                assertFalse(runtime.canExecuteAutomaticStep())
                step()
                assertTrue(runtime.canExecuteAutomaticStep())
            }
            step()
            assertEquals(1, requireNotNull(runtime.session.imagePagingProgress).confirmedSwipes)
            val reading = diagnostics.single { it.result == "IMAGE_READING_WAIT" }
            assertEquals(requests.last().id, reading.actionId)
            assertTrue(reading.inputOriginEvidence.orEmpty().contains("tier=$expectedTier;"))
            assertEquals(started.traceId, reading.traceId)
            assertTrue("Last confirmed image is read before BACK",
                scheduledDelays.last() in expectedImageDwell)
            assertEquals(deferredTaps + 2, requests.size)
            assertTrue(actions.isEmpty())
        } else if (!openImageCard) {
            step() // Read current content and wait according to the initial score.
            if (textEvidenceFailure != null) step() // One bounded retry before safe fallback.

            val detailDelay = if (textEvidenceFailure != null || parseVisibleDetail) 2_000L..4_000L else 6_000L..10_000L
            assertTrue(scheduledDelays.last() in detailDelay)
            if (parseVisibleDetail) {
                val reading = diagnostics.single { it.result == "DETAIL_READING_WAIT" }
                assertEquals("PARTIAL", reading.reason)
                assertTrue(reading.inputOriginEvidence.orEmpty().contains("tier=SIMPLE"))
                assertTrue(reading.inputOriginEvidence.orEmpty().contains("countKnown=false"))
            }
            assertTrue(requests.isEmpty())
            assertTrue(actions.isEmpty())
            if (scrollText) {
                step() // Issue and settle one vertical reading gesture.
                assertEquals(1, requests.size)
                step() // Unchanged snapshot cannot confirm the swipe or return.
                assertEquals(1, requests.size)
                assertTrue(actions.isEmpty())
                if (textChanges) {
                    textScreen = 1
                    step() // Proof of new content triggers another reading interval.
                    assertTrue(scheduledDelays.last() in detailDelay)
                    assertTrue(actions.isEmpty())
                    while (textScreen < textScreens - 1) {
                        step()
                        assertEquals(textScreen + 1, requests.size)
                        assertTrue(actions.isEmpty())
                        textScreen++
                        step()
                        assertTrue(scheduledDelays.last() in detailDelay)
                        assertTrue(actions.isEmpty())
                    }
                } else if (bottomNoMotion) {
                    readingClock += 20_000L
                    step() // A first terminal, motionless probe is not sufficient to declare the bottom.
                    assertEquals(2, requests.size)
                    assertTrue(actions.isEmpty())
                    step() // First fresh observation after the independent second probe.
                    assertEquals(2, requests.size)
                    assertTrue(actions.isEmpty())
                    readingClock += 20_000L
                } else {
                    readingClock += 20_000L // Expire underlying verification without pretending it succeeded.
                }
            }
        }
        if (readImageComments) {
            step() // Open the comment sheet from the final confirmed image.
            assertEquals(ImageCommentOverlay.OPEN, overlayState)
            assertEquals(1, requests.count { it.id.startsWith("accountbrowse-detail-comment-open-") })
            assertTrue(actions.isEmpty())
            if (heatArrivesAfterPlanning) {
                val decision = diagnostics.single { it.result == "IMAGE_COMMENT_DECISION" }
                assertTrue(decision.inputOriginEvidence.orEmpty().contains("commentsKnown=true;eligible=true;"))
                assertEquals(diagnostics.single { it.result == "IMAGE_READING_STARTED" }.traceId, decision.traceId)
            }
            if (unconfirmedCommentOpen) {
                step()
                assertTrue(actions.isEmpty())
                assertTrue(requests.none { it.intent is GestureIntent.VerticalSwipe })
                assertFalse(runtime.canExecuteAutomaticStep())
                assertFalse(diagnostics.any { it.result == "IMAGE_COMMENT_OPEN_CONFIRMED" })
                return
            }
            var steps = 0
            while (workflow.phase != AccountBrowsePhase.WAIT_FOR_LIST_RETURN && steps++ < 80) {
                if (actions.isNotEmpty()) assertEquals(ImageCommentOverlay.CLOSED, overlayState)
                step()
            }
            assertEquals(if (commentBodyUnavailable) 0 else commentScreens - 1,
                requests.count { it.intent is GestureIntent.VerticalSwipe })
            assertEquals(if (commentBodyUnavailable) 0 else commentScreens - 1, commentScreen)
            if (commentBodyUnavailable) {
                assertTrue(diagnostics.any { it.reason == "CONTENT_EVIDENCE_UNAVAILABLE_SAFE_RETURN" })
                assertFalse(diagnostics.any { it.reason == "CONTENT_END_CONFIRMED" || it.reason == "STABLE_CONTENT_END" })
            }
            assertEquals(2, imageIndex)
            assertEquals(1, imageVisits.size)
            assertTrue(diagnostics.any { it.result == "IMAGE_COMMENT_OPEN_CONFIRMED" })
            assertTrue(diagnostics.any { it.result == "IMAGE_COMMENT_READING_ENDED" && it.reason == "HANDOFF_TO_DETAIL_RETURN" })
            assertFalse(diagnostics.any { it.result == "IMAGE_COMMENT_CLOSED" })
        } else step()
        if (textEvidenceFailure != null) {
            assertTrue(diagnostics.any { it.result == "DETAIL_READING_WAIT" && it.reason == textEvidenceFailure.name })
            assertTrue(diagnostics.any { it.reason == "CONTENT_EVIDENCE_UNAVAILABLE_SAFE_RETURN" })
            assertFalse(diagnostics.any { it.reason == "CONTENT_END_CONFIRMED" || it.reason == "STABLE_CONTENT_END" })
        }
        if (knownLowHeatComments) {
            assertFalse(requests.any { it.id.startsWith("accountbrowse-detail-comment-open-") })
            assertEquals(2, imageContentReads)
        }
        if (imageEvidenceFailure != null) {
            assertEquals("Optional content is sampled once for planning and once for the comment decision",
                2, imageContentReads)
            assertTrue(imageObstructionReads > 0)
            assertFalse(requests.any { it.id.startsWith("accountbrowse-detail-comment-open-") })
        }
        if (singleImage) assertEquals(0, imageObstructionReads)
        repeat(deferredReturns) { index ->
            assertEquals(AccountBrowsePhase.DETAIL_DWELL, workflow.phase)
            assertEquals(detail, page)
            assertTrue(actions.isEmpty())
            assertEquals(listOf(500L, 1000L, 2000L)[index], scheduledDelays.last())
            assertEquals(original, runtime.session.sourceSnapshot)
            step()
        }
        if (deferredReturns > 0) {
            assertEquals(deferredReturns + 1, returnTargetReads)
            assertEquals(deferredReturns + 1, (deferredReturnCommands + returnCommands).toSet().size)
        }
        if (firstReturnStaysOnSource) {
            assertEquals(AccountBrowsePhase.WAIT_FOR_LIST_RETURN, workflow.phase)
            assertEquals(detail, page)
            assertEquals(1, actions.size)
            assertNotNull(workflow.imageCommentReadinessScope(null, true))
            assertNull(workflow.imageCommentReadinessScope(returnCommands.single(), false))
            step()
            assertEquals(1, actions.size)
            runtime.session.deadlineAt = 0L
            step() // First fresh same-source sample is not permission to return again.
            assertEquals(1, actions.size)
            step() // Second fresh sample uses a new visualized return command.
            assertEquals(2, actions.size)
            assertEquals(2, returnCommands.toSet().size)
            assertEquals(feed, page)
            assertEquals(1, imageVisits.size)
            assertEquals(1, requests.count { it.id.startsWith("accountbrowse-detail-comment-open-") })
        }
        val expectedBacks = List(if (firstReturnStaysOnSource) 2 else 1) {
            if (openImageCard) MomoNavigationController.ReturnSource.IMAGE
            else MomoNavigationController.ReturnSource.DETAIL
        }
        assertEquals(AccountBrowsePhase.WAIT_FOR_LIST_RETURN, workflow.phase)
        assertEquals(expectedBacks, actions)
        if (bottomNoMotion) {
            val ended = diagnostics.single { it.result == "DETAIL_READING_ENDED" }
            assertEquals("STABLE_CONTENT_END", ended.reason)
            assertTrue(ended.inputOriginEvidence.orEmpty().contains("confirmed=0"))
            assertEquals(2, requests.count { it.intent is GestureIntent.VerticalSwipe })
        }
        if (longImageVisit) {
            assertEquals(1, requests.count { it.intent is GestureIntent.ImagePagingSwipe })
            assertEquals(1, requireNotNull(runtime.session.imagePagingProgress).confirmedSwipes)
        }

        // Even two identical wrong-position samples cannot restore the original feed.
        // A subsequent matching sample starts a new sequence rather than inheriting proof.
        val wrongPosition = "wrong-a | wrong-b | wrong-c | wrong-d"
        for (sample in listOf(original, wrongPosition, wrongPosition, original)) {
            visibleSnapshot = sample
            step()
            assertEquals(AccountBrowsePhase.WAIT_FOR_LIST_RETURN, workflow.phase)
            assertEquals(0, scrollPlans)
            assertEquals(expectedBacks, actions)
        }
        visibleSnapshot = original
        step()
        assertEquals(AccountBrowsePhase.WAIT_FOR_LIST_SCROLL, workflow.phase)
        // Execute the actually scheduled continuation, not a test-authored transition.
        step()
        assertEquals(AccountBrowsePhase.WAIT_FOR_SCROLL_SETTLE, workflow.phase)
        assertEquals(1, scrollPlans)
        assertEquals(expectedBacks, actions)
    }

    private fun <T> strictPort(type: Class<T>, call: (String, List<Any?>) -> Any?): T =
        type.cast(Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args ->
            call(method.name, args?.toList().orEmpty())
        })
}
