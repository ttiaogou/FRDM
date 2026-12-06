package com.freedom.adapters.social.momo

import com.freedom.core.accessibility.api.WindowRef
import com.freedom.core.accessibility.api.GestureSubmission
import com.freedom.core.accessibility.gesture.GestureExecutionStatus
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.features.conversation.domain.contact.ContactIdentityConfidence
import com.freedom.features.conversation.domain.contact.ContactIdentityManager
import com.freedom.features.conversation.domain.contact.ContactProfile
import com.freedom.features.conversation.domain.contact.ContactRowIdentity
import com.freedom.features.conversation.domain.message.ConversationMessageInput
import com.freedom.features.conversation.domain.message.MessageStoreResult
import com.freedom.features.conversation.ports.ConversationRepository
import com.freedom.features.aireply.ports.ContactIdentityCaptureRequestResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.freedom.features.aireply.ports.ChatUnreadStatus
import com.freedom.features.aireply.ports.ChatUnreadEvidenceSource
import com.freedom.features.aireply.ports.ChatFireStatus
import com.freedom.features.conversation.domain.contact.ContactIdentityObservation
import com.freedom.features.conversation.domain.message.StoredConversationMessage
import org.junit.Assert.assertNotEquals
import com.freedom.features.aireply.domain.message.*
import org.junit.Assert.*
import com.freedom.core.accessibility.api.NodePath
import com.freedom.core.accessibility.api.NodeTarget
import com.freedom.features.aireply.ports.ChatListCandidateSnapshot
import com.freedom.features.aireply.ports.ChatSessionManagementPolicy
import com.freedom.features.aireply.ports.ChatListUnreadNodeEvidence
import com.freedom.features.aireply.ports.ChatNodeTextSource
import com.freedom.features.aireply.ports.ChatPageKind
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.aireply.domain.message.ChatMessageDirection
import com.freedom.features.aireply.domain.message.MessageReadStatus
import com.freedom.features.aireply.domain.message.ChatMessageType
import com.freedom.core.accessibility.api.*
import com.freedom.core.runtime.*
import com.freedom.features.aireply.ai.*
import com.freedom.features.aireply.application.message.*
import com.freedom.features.aireply.ports.*
import java.util.concurrent.Executor
import com.freedom.features.aireply.policy.ConversationFilterEvidence
import com.freedom.features.aireply.policy.ConversationFilterPolicy
import com.freedom.features.aireply.policy.ConversationFilterSettings
import com.freedom.features.aireply.policy.ConversationFilterResult
import com.freedom.features.aireply.policy.ConversationFilterReason
import com.freedom.core.accessibility.api.AccessibilityNodeSnapshot
import com.freedom.core.logging.NodeTreeCapturePriority
import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.NodeTextCapture
import com.freedom.core.runtime.TaskCoordinator
import com.freedom.core.runtime.UiOperationOwnershipCoordinator
import com.freedom.features.aireply.ports.ChatDraftInputTarget
import com.freedom.features.aireply.ports.PrivateChatFollowUpProgress
import com.freedom.adapters.social.momo.MomoInterceptionRecoveryPolicy.Action
import com.freedom.adapters.social.momo.MomoInterceptionRecoveryPolicy.Page
import java.lang.reflect.Proxy
import org.junit.Assert.assertNotNull
import com.freedom.core.runtime.RunMode
import com.freedom.core.runtime.PageRuntimeLifecycle
import com.freedom.core.runtime.PageRuntimeSessionState
import com.freedom.core.runtime.UiWriteAuthorization
import com.freedom.core.runtime.UiWriteScope
import com.freedom.features.aireply.application.message.ChatMessageCandidate

class MomoAlternativeFingerprintPolicyTest {
    @Test fun routesAreOredButConditionsInsideEachRouteAreAnded() {
        val paths = listOf(
            MomoFingerprintPath("primary", listOf(true, false)),
            MomoFingerprintPath("fallback", listOf(true, true))
        )
        assertEquals("fallback", MomoAlternativeFingerprintPolicy.firstMatch(paths))
        assertTrue(MomoAlternativeFingerprintPolicy.matchesAny(paths))
    }

    @Test fun incompleteRoutesDoNotMatchAndDifferentPagesMustBeEvaluatedSeparately() {
        assertFalse(MomoFingerprintPath("empty", emptyList()).matched)
        assertFalse(MomoAlternativeFingerprintPolicy.matchesAny(listOf(
            MomoFingerprintPath("primary", listOf(true, false)),
            MomoFingerprintPath("fallback", listOf(false, true))
        )))
    }
}

class MomoPageIdentityMemoryTest {
    @Test fun retainsOnlySameUnderlyingWindowAndGenerationWhileDialogWindowExists() {
        val window = WindowRef("com.immomo.momo", "Main", 4L, 12)
        val memory = MomoPageIdentityMemory()
        memory.remember(window, "DYNAMIC_FEED", "feed-v2", 1_000L)
        assertEquals("DYNAMIC_FEED", memory.retainForDialog(window, 13, 2_000L)?.pageKind)
        assertNull(memory.retainForDialog(window, 12, 2_000L))
        assertNull(memory.retainForDialog(window.copy(windowId = 15), 13, 2_000L))
        assertNull(memory.retainForDialog(window.copy(generation = 5L), 13, 2_000L))
    }

    @Test fun sameWindowOverlayCanRetainRecentIdentityButNeverAcrossGeneration() {
        val window = WindowRef("com.immomo.momo", "Main", 4L, 12)
        val memory = MomoPageIdentityMemory()
        memory.remember(window, "DYNAMIC_FEED", "feed-v2", 1_000L)
        assertEquals("feed-v2", memory.retainForObstruction(window, 1_500L)?.fingerprint)
        assertNull(memory.retainForObstruction(window.copy(generation = 5L), 1_500L))
    }

    @Test fun doesNotRetainAfterExpiryOrWhenTimeMovesBackwards() {
        val window = WindowRef("com.immomo.momo", "Main", 4L, 12)
        val memory = MomoPageIdentityMemory(maxRetentionMs = 2_000L)
        memory.remember(window, "MESSAGE_WORKSPACE", "msg-v2", 1_000L)
        assertNull(memory.retainForDialog(window, 13, 3_001L))
        assertNull(memory.retainForDialog(window, 13, 900L))
    }
}

class MomoWindowPageFingerprintTest {
    @Test
    fun imageReturnTargetRequiresUniqueLiveCloseInsideItsHeader() {
        val window = com.freedom.core.accessibility.api.WindowRef("com.immomo.momo", "Image", 7L, 12)
        val screen = com.freedom.core.accessibility.api.ScreenRect(0, 0, 720, 1600)
        val close = com.freedom.core.accessibility.api.ScreenRect(20, 60, 100, 150)
        fun node(path: List<Int>, kind: String, id: String, bounds: com.freedom.core.accessibility.api.ScreenRect,
                 clickable: Boolean = false) = com.freedom.core.accessibility.api.AccessibilityNodeSnapshot(
            path = com.freedom.core.accessibility.api.NodePath(path), className = kind,
            viewId = "${window.packageName}:id/$id", text = null, contentDescription = null,
            bounds = bounds, visible = true, enabled = true, checkable = false, checked = false,
            clickable = clickable, longClickable = false, scrollable = false, editable = false,
            selected = false, focused = false, childCount = 0, packageName = window.packageName, windowId = window.windowId
        )
        val nodes = listOf(
            node(emptyList(), "android.widget.FrameLayout", "root", screen),
            node(listOf(0), "android.widget.FrameLayout", "include_feed_top", screen.copy(bottom = 200)),
            node(listOf(0, 0), "android.widget.ImageView", "include_feed_img_close", close, true),
            node(listOf(0, 1), "android.widget.TextView", "include_feed_tv_index", close.copy(left = 200, right = 300))
        )
        val tree = com.freedom.core.accessibility.api.AccessibilityTreeSnapshot(window, nodes, nodes.size, false)
        val source = MomoNavigationController.ReturnSource.IMAGE
        assertEquals(MomoNavigationController.ReturnTarget(source, window, close),
            MomoNavigationController.returnTarget(tree, source, screen))
        for (bad in listOf(
            tree.copy(truncated = true),
            tree.copy(nodes = nodes + nodes[2].copy(path = com.freedom.core.accessibility.api.NodePath(listOf(0, 2)))),
            tree.copy(nodes = nodes.map { if (it == nodes[2]) it.copy(enabled = false) else it }),
            tree.copy(nodes = nodes.map { if (it == nodes[2]) it.copy(windowId = 13) else it }),
            tree.copy(nodes = nodes.map { if (it == nodes[1]) it.copy(viewId = "") else it })
        )) assertNull(MomoNavigationController.returnTarget(bad, source, screen))
        assertNull(MomoNavigationController.returnTarget(tree, MomoNavigationController.ReturnSource.PROFILE, screen))
    }

    @Test
    fun sharedProfileAndGreetingReturnRequireTheirExactHeaderComponents() {
        val window = WindowRef("com.immomo.momo", "Profile", 9L, 23)
        val screen = ScreenRect(0, 0, 720, 1600)
        val header = screen.copy(bottom = 200)
        val back = ScreenRect(30, 64, 102, 136)
        fun node(path: List<Int>, kind: String, id: String, bounds: ScreenRect,
                 clickable: Boolean = false, label: String? = null) = AccessibilityNodeSnapshot(
            path = NodePath(path), className = kind,
            viewId = if (id.isEmpty()) "" else "${window.packageName}:id/$id",
            text = label, contentDescription = null, bounds = bounds, visible = true, enabled = true,
            checkable = false, checked = false, clickable = clickable, longClickable = false,
            scrollable = false, editable = false, selected = false, focused = false,
            childCount = 0, packageName = window.packageName, windowId = window.windowId
        )
        val profile = listOf(
            node(emptyList(), "android.widget.FrameLayout", "root", screen),
            node(listOf(0), "android.widget.FrameLayout", "collapsingToolbarLayout", header),
            node(listOf(0, 0), "android.view.ViewGroup", "toolbar_id", header),
            node(listOf(0, 0, 0), "android.widget.RelativeLayout", "rl_toolbar", header),
            node(listOf(0, 0, 0, 0), "android.widget.ImageView", "iv_back", back, true)
        )
        val greetings = listOf(
            node(emptyList(), "android.widget.FrameLayout", "root", screen),
            node(listOf(0), "android.widget.RelativeLayout", "appbar_id", header),
            node(listOf(0, 0), "android.view.ViewGroup", "toolbar_id", header),
            node(listOf(0, 0, 0), "android.widget.ImageButton", "", back, true),
            node(listOf(0, 0, 1), "android.widget.TextView", "", ScreenRect(120, 60, 420, 150),
                label = "收到的招呼 (99+)"),
            node(listOf(0, 0, 2), "android.widget.ImageButton", "ic_toolbar_all_unread", ScreenRect(450, 60, 540, 150), true),
            node(listOf(0, 0, 3), "android.widget.ImageButton", "ic_toolbar_all_harass", ScreenRect(560, 60, 650, 150), true)
        )
        fun tree(nodes: List<AccessibilityNodeSnapshot>) = AccessibilityTreeSnapshot(window, nodes, nodes.size, false)
        val shared = MomoNavigationController.ReturnSource.PROFILE
        val handoff = MomoNavigationController.ReturnSource.GREETINGS
        assertEquals(back, MomoNavigationController.returnTarget(tree(profile), shared, screen)?.bounds)
        assertEquals(back, MomoNavigationController.returnTarget(tree(greetings), handoff, screen)?.bounds)
        assertNull(MomoNavigationController.returnTarget(tree(profile), handoff, screen))
        assertNull(MomoNavigationController.returnTarget(tree(greetings), shared, screen))
        assertNull(MomoNavigationController.returnTarget(tree(greetings.filterNot { it.text?.contains("收到的招呼") == true }), handoff, screen))
        val card = listOf(
            node(emptyList(), "android.widget.FrameLayout", "root", screen),
            node(listOf(0), "android.widget.LinearLayout", "close_container", header, true, "列表"),
            node(listOf(0, 0), "android.widget.ImageView", "iv_close_top", back)
        )
        assertNull(MomoNavigationController.returnTarget(tree(card), handoff, screen))
        assertNull(MomoNavigationController.returnTarget(tree(profile + profile.last().copy(
            path = NodePath(listOf(0, 0, 0, 1)))), shared, screen))
    }

    @Test
    fun interceptionReturnUsesUniqueLiveHeaderButtonRatherThanArbitraryControl() {
        val window = WindowRef("com.immomo.momo", "ChatSettingActivity", 8L, 23)
        val screen = com.freedom.core.accessibility.api.ScreenRect(0, 0, 720, 1600)
        val back = com.freedom.core.accessibility.api.ScreenRect(20, 60, 100, 150)
        fun node(path: List<Int>, kind: String, id: String, bounds: com.freedom.core.accessibility.api.ScreenRect,
                 clickable: Boolean = false) = com.freedom.core.accessibility.api.AccessibilityNodeSnapshot(
            path = com.freedom.core.accessibility.api.NodePath(path), className = kind,
            viewId = id, text = null, contentDescription = null, bounds = bounds,
            visible = true, enabled = true, checkable = false, checked = false, clickable = clickable,
            longClickable = false, scrollable = false, editable = false, selected = false, focused = false,
            childCount = 0, packageName = window.packageName, windowId = window.windowId
        )
        val nodes = listOf(
            node(emptyList(), "android.widget.FrameLayout", "root", screen),
            node(listOf(0), "android.view.ViewGroup", "header", screen.copy(bottom = 200)),
            node(listOf(0, 0), "android.widget.ImageButton", "", back, true)
        )
        val tree = com.freedom.core.accessibility.api.AccessibilityTreeSnapshot(window, nodes, nodes.size, false)
        val source = MomoNavigationController.ReturnSource.INTERCEPTION
        assertEquals(MomoNavigationController.ReturnTarget(source, window, back),
            MomoNavigationController.returnTarget(tree, source, screen))
        for (bad in listOf(
            tree.copy(truncated = true),
            tree.copy(nodes = nodes + nodes[2].copy(path = com.freedom.core.accessibility.api.NodePath(listOf(0, 1)))),
            tree.copy(nodes = nodes.map { if (it == nodes[2]) it.copy(enabled = false) else it }),
            tree.copy(nodes = nodes.map { if (it == nodes[2]) it.copy(windowId = 24) else it }),
            tree.copy(nodes = nodes.map { if (it == nodes[2]) it.copy(viewId = "other_action") else it })
        )) assertNull(MomoNavigationController.returnTarget(bad, source, screen))
    }

    @Test fun activityClassIsDiagnosticAndNotPartOfPageIdentity() {
        val first = WindowRef("com.immomo.momo", "com.immomo.momo.FirstActivity", 7L, 21)
        val second = WindowRef("com.immomo.momo", "com.immomo.momo.SecondActivity", 7L, 21)
        assertEquals(
            MomoWindowPageFingerprint.create(first, "com.immomo.momo", "DYNAMIC_FEED", "stable-shell-v1"),
            MomoWindowPageFingerprint.create(second, "com.immomo.momo", "DYNAMIC_FEED", "stable-shell-v1")
        )
    }

    @Test fun windowIdGenerationPageKindAndStructureRemainIdentityBound() {
        val window = WindowRef("com.immomo.momo", "A", 7L, 21)
        val key = MomoWindowPageFingerprint.create(window, "com.immomo.momo", "DYNAMIC_FEED", "shell-v1")
        assertNotEquals(key, MomoWindowPageFingerprint.create(window.copy(windowId = 22), "com.immomo.momo", "DYNAMIC_FEED", "shell-v1"))
        assertNotEquals(key, MomoWindowPageFingerprint.create(window.copy(generation = 8L), "com.immomo.momo", "DYNAMIC_FEED", "shell-v1"))
        assertNotEquals(key, MomoWindowPageFingerprint.create(window, "com.immomo.momo", "RECEIVED_GREETINGS_LIST", "shell-v1"))
        assertNotEquals(key, MomoWindowPageFingerprint.create(window, "com.immomo.momo", "DYNAMIC_FEED", "shell-v2"))
    }

    @Test fun wrongPackageOrMissingWindowIdCannotCreateActionablePageKey() {
        val window = WindowRef("com.immomo.momo", "A", 7L, 21)
        assertNull(MomoWindowPageFingerprint.create(window, "com.example", "DYNAMIC_FEED", "shell-v1"))
        assertNull(MomoWindowPageFingerprint.create(window.copy(windowId = -1), "com.immomo.momo", "DYNAMIC_FEED", "shell-v1"))
        assertNull(MomoWindowPageFingerprint.create(window, "com.immomo.momo", "", "shell-v1"))
        assertNull(MomoWindowPageFingerprint.create(window, "com.immomo.momo", "DYNAMIC_FEED", ""))
    }
}

class MomoChatPageClassifierTest {
    private fun stableDetailSignals(
        activityClass: String = MomoChatPageContract.CHAT_DETAIL_ACTIVITY
    ) = MomoChatPageSignals(
        packageMatches = true,
        activityClass = activityClass,
        // A changing/empty message RecyclerView must not affect page identity.
        messageListCount = 0,
        hasCanonicalMessageList = false,
        hasChatTitleAnchor = true,
        hasMessageComposerAnchor = true,
        hasMessageEmotesAnchor = true
    )

    @Test
    fun rejectsWindowFromAnotherPackage() {
        assertEquals(
            MomoChatPageType.UNKNOWN,
            MomoChatPageClassifier.classify(
                stableDetailSignals().copy(packageMatches = false)
            )
        )
    }

    @Test
    fun incompleteMainActivityInspectionIsUnknownRatherThanNonChat() {
        assertEquals(
            MomoChatPageType.UNKNOWN,
            MomoChatPageClassifier.classify(
                MomoChatPageSignals(
                    packageMatches = true,
                    activityClass = MomoChatPageContract.MAIN_ACTIVITY,
                    inspectionIncomplete = true
                )
            )
        )
    }

    @Test
    fun incompleteInboxInspectionCannotConfirmEvenWhenAllVisibleAnchorsMatch() {
        assertEquals(
            MomoChatPageType.UNKNOWN,
            MomoChatPageClassifier.classify(
                MomoChatPageSignals(
                    packageMatches = true,
                    activityClass = MomoChatPageContract.MAIN_ACTIVITY,
                    hasChatTab = true,
                    messageTabSelected = true,
                    hasInboxRecyclerView = true,
                    hasMessageTopTab = true,
                    messageTopTabSelected = true,
                    hasSessionListHierarchy = true,
                    hasMessageSearchAndContactActions = true,
                    inspectionIncomplete = true
                )
            )
        )
    }

    @Test
    fun recognizesInboxThroughTopMessageTabSelectedAndCompleteListShell() {
        assertEquals(
            MomoChatPageType.CHAT_LIST,
            MomoChatPageClassifier.classify(
                MomoChatPageSignals(
                    packageMatches = true,
                    activityClass = MomoChatPageContract.MAIN_ACTIVITY,
                    hasMessageTopTab = true,
                    messageTopTabSelected = true,
                    hasSessionListHierarchy = true,
                    hasInboxRecyclerView = true
                )
            )
        )
    }

    @Test
    fun recognizesInboxThroughBottomChatTabSelectedAndCompleteListShell() {
        assertEquals(
            MomoChatPageType.CHAT_LIST,
            MomoChatPageClassifier.classify(
                MomoChatPageSignals(
                    packageMatches = true,
                    activityClass = MomoChatPageContract.MAIN_ACTIVITY,
                    hasChatTab = true,
                    messageTabSelected = true,
                    hasSessionListHierarchy = true,
                    hasInboxRecyclerView = true
                )
            )
        )
    }

    @Test
    fun appBarSearchAndContactActionsAreNotAThirdListFingerprint() {
        assertEquals(
            MomoChatPageType.NON_CHAT,
            MomoChatPageClassifier.classify(
                MomoChatPageSignals(
                    packageMatches = true,
                    activityClass = MomoChatPageContract.MAIN_ACTIVITY,
                    hasSessionListHierarchy = true,
                    hasInboxRecyclerView = true,
                    hasMessageSearchAndContactActions = true
                )
            )
        )
    }

    @Test
    fun selectedTabWithoutUniqueUsableInboxRecyclerViewCannotConfirmList() {
        val topTab = MomoChatPageSignals(
            packageMatches = true,
            activityClass = MomoChatPageContract.MAIN_ACTIVITY,
            hasMessageTopTab = true,
            messageTopTabSelected = true,
            hasSessionListHierarchy = true,
            hasInboxRecyclerView = false
        )
        assertEquals(MomoChatPageType.NON_CHAT, MomoChatPageClassifier.classify(topTab))
    }

    @Test
    fun selectedBottomChatTabWithoutCompleteSessionHierarchyCannotConfirmList() {
        assertEquals(
            MomoChatPageType.NON_CHAT,
            MomoChatPageClassifier.classify(
                MomoChatPageSignals(
                    packageMatches = true,
                    activityClass = MomoChatPageContract.MAIN_ACTIVITY,
                    hasChatTab = true,
                    messageTabSelected = true,
                    hasInboxRecyclerView = true,
                    hasSessionListHierarchy = false
                )
            )
        )
    }

    @Test
    fun recognizesStableFingerprintWithoutRequiringMessageListOrMessageStructureCounts() {
        assertEquals(
            MomoChatPageType.CHAT_DETAIL_CANDIDATE,
            MomoChatPageClassifier.classify(stableDetailSignals())
        )
    }

    @Test
    fun recognizesEachAuditedIndependentChatDetailStructurePath() {
        val paths = listOf(
            // Main A: exact title and editable composer, without requiring emotes.
            stableDetailSignals().copy(hasMessageEmotesAnchor = false),
            // Main B: toolbar avatar and canonical message list; top title/composer may be hidden.
            stableDetailSignals().copy(
                hasChatTitleAnchor = false, hasMessageComposerAnchor = false,
                hasMessageEmotesAnchor = false, hasToolbarAvatarAnchor = true,
                hasCanonicalMessageList = true
            ),
            // Bottom A: canonical message list and the exact editor gallery in the same root.
            stableDetailSignals().copy(
                hasChatTitleAnchor = false, hasMessageComposerAnchor = false,
                hasMessageEmotesAnchor = false, hasCanonicalMessageList = true,
                hasMessageEditorGallery = true
            ),
            // Bottom B: exact editor layout inside gallery, confirmed bottom container,
            // and a chat-specific composer/emotes anchor; no top identity anchors required.
            stableDetailSignals().copy(
                hasChatTitleAnchor = false, hasMessageComposerAnchor = false,
                hasMessageEmotesAnchor = true, hasMessageLayoutEditorTextInGallery = true,
                hasBottomContainer = true
            )
        )
        paths.forEach { signals ->
            assertEquals(MomoChatPageType.CHAT_DETAIL_CANDIDATE, MomoChatPageClassifier.classify(signals))
            assertEquals(MomoChatPageType.UNKNOWN,
                MomoChatPageClassifier.classify(signals.copy(inspectionIncomplete = true)))
        }
    }

    @Test
    fun bottomChatDetailPathsRequireExactLocalStructureAndRejectPeerAvatarAsToolbarProof() {
        val bottomA = stableDetailSignals().copy(
            hasChatTitleAnchor = false, hasMessageComposerAnchor = false,
            hasMessageEmotesAnchor = false, hasCanonicalMessageList = true,
            hasMessageEditorGallery = true
        )
        assertEquals(MomoChatPageType.NON_CHAT,
            MomoChatPageClassifier.classify(bottomA.copy(hasMessageEditorGallery = false)))
        assertEquals(MomoChatPageType.NON_CHAT,
            MomoChatPageClassifier.classify(bottomA.copy(hasCanonicalMessageList = false)))
        val bottomB = stableDetailSignals().copy(
            hasChatTitleAnchor = false, hasMessageComposerAnchor = false,
            hasMessageEmotesAnchor = true, hasMessageLayoutEditorTextInGallery = true,
            hasBottomContainer = true
        )
        assertEquals(MomoChatPageType.NON_CHAT,
            MomoChatPageClassifier.classify(bottomB.copy(hasBottomContainer = false)))
        assertEquals(MomoChatPageType.NON_CHAT,
            MomoChatPageClassifier.classify(bottomB.copy(hasMessageEmotesAnchor = false)))
        assertEquals(MomoChatPageType.NON_CHAT, MomoChatPageClassifier.classify(
            stableDetailSignals().copy(hasChatTitleAnchor = false, hasMessageComposerAnchor = false,
                hasMessageEmotesAnchor = false, hasPeerMessageAvatarAnchor = true,
                hasCanonicalMessageList = true)))
    }

    @Test
    fun eachStableAnchorIsRequired() {
        val valid = stableDetailSignals()
        assertEquals(
            MomoChatPageType.NON_CHAT,
            MomoChatPageClassifier.classify(valid.copy(hasChatTitleAnchor = false))
        )
        assertEquals(
            MomoChatPageType.NON_CHAT,
            MomoChatPageClassifier.classify(valid.copy(hasMessageComposerAnchor = false))
        )
        assertEquals(MomoChatPageType.CHAT_DETAIL_CANDIDATE,
            MomoChatPageClassifier.classify(valid.copy(hasMessageEmotesAnchor = false)))
    }


    @Test
    fun avatarAndMessageListCannotReplaceTheThreeNodeFingerprint() {
        assertEquals(
            MomoChatPageType.NON_CHAT,
            MomoChatPageClassifier.classify(
                stableDetailSignals().copy(
                    hasChatTitleAnchor = false,
                    hasMessageComposerAnchor = false,
                    hasPeerMessageAvatarAnchor = true,
                    hasCanonicalMessageList = true,
                    hasToolbarBackButton = true
                )
            )
        )
    }

    @Test
    fun incompleteDetailInspectionCannotMatchTheThreeNodeFingerprint() {
        assertEquals(
            MomoChatPageType.UNKNOWN,
            MomoChatPageClassifier.classify(
                stableDetailSignals().copy(
                    hasChatTitleAnchor = false,
                    hasMessageComposerAnchor = false,
                    hasCanonicalMessageList = true,
                    hasToolbarBackButton = true,
                    inspectionIncomplete = true
                )
            )
        )
    }

    @Test
    fun toolbarBackButtonIsNotRequiredForPageIdentity() {
        assertEquals(
            MomoChatPageType.CHAT_DETAIL_CANDIDATE,
            MomoChatPageClassifier.classify(
                stableDetailSignals().copy(hasToolbarBackButton = false)
            )
        )
    }

    @Test
    fun alternateTitleComposerAndMessageRegionPathSurvivesTemporarilyHiddenAvatar() {
        assertEquals(
            MomoChatPageType.CHAT_DETAIL_CANDIDATE,
            MomoChatPageClassifier.classify(
                stableDetailSignals().copy(
                    hasPeerMessageAvatarAnchor = false,
                    hasCanonicalMessageList = true,
                    hasToolbarBackButton = false
                )
            )
        )
    }

    @Test
    fun mainActivityDetailOverlayUsesTheSameStableFingerprint() {
        assertEquals(
            MomoChatPageType.CHAT_DETAIL_CANDIDATE,
            MomoChatPageClassifier.classify(
                stableDetailSignals(MomoChatPageContract.MAIN_ACTIVITY)
            )
        )
    }

    @Test
    fun activityNameCannotVetoACompleteStructuralChatFingerprint() {
        val activities = listOf(
            "com.immomo.momo.message.sayhi.activity.reflect.NewSayHiCardActivity",
            "com.immomo.momo.message.sayhi.activity.reflect.NewSayHiSessionListActivity",
            "com.immomo.momo.mk.MomoMKWebActivity",
            "com.immomo.momo.luaview.LuaViewActivity",
            "com.immomo.momo.ContainerActivity"
        )
        activities.forEach { activity ->
            assertEquals(
                activity,
                MomoChatPageType.CHAT_DETAIL_CANDIDATE,
                MomoChatPageClassifier.classify(stableDetailSignals(activity))
            )
        }
    }

    @Test
    fun incompleteInspectionWithoutAllFingerprintAnchorsRemainsUnknown() {
        assertEquals(
            MomoChatPageType.UNKNOWN,
            MomoChatPageClassifier.classify(
                stableDetailSignals().copy(
                    hasMessageEmotesAnchor = false,
                    inspectionIncomplete = true
                )
            )
        )
    }

    @Test
    fun activityNameAloneIsNeverSufficientToIdentifyChatDetail() {
        assertEquals(
            MomoChatPageType.NON_CHAT,
            MomoChatPageClassifier.classify(
                MomoChatPageSignals(
                    packageMatches = true,
                    activityClass = MomoChatPageContract.CHAT_DETAIL_ACTIVITY
                )
            )
        )
    }

    @Test
    fun oldToolbarAvatarAndCloseButtonSignalsNoLongerDefineChatDetail() {
        assertEquals(
            MomoChatPageType.NON_CHAT,
            MomoChatPageClassifier.classify(
                MomoChatPageSignals(
                    packageMatches = true,
                    activityClass = MomoChatPageContract.MAIN_ACTIVITY,
                    hasCanonicalMessageList = true,
                    messageListCount = 1
                )
            )
        )
    }
}

class AccountBrowseNestedPageOwnershipTest {
    @Test
    fun temporaryActionReadinessDoesNotRevokeCurrentParentForUnclassifiedChild() {
        assertTrue(retainsAccountBrowseOwnershipForUnclassifiedPage(
            "ACCOUNT_BROWSE", recognizedTopLevelMatches = 0, chatPageType = MomoChatPageType.UNKNOWN
        ))
        assertTrue(retainsAccountBrowseOwnershipForUnclassifiedPage(
            "ACCOUNT_BROWSE", recognizedTopLevelMatches = 0, chatPageType = MomoChatPageType.NON_CHAT
        ))
        assertFalse(retainsAccountBrowseOwnershipForUnclassifiedPage(
            "ACCOUNT_BROWSE", recognizedTopLevelMatches = 1, chatPageType = MomoChatPageType.UNKNOWN
        ))
        assertFalse(retainsAccountBrowseOwnershipForUnclassifiedPage(
            "ACCOUNT_BROWSE", recognizedTopLevelMatches = 0, chatPageType = MomoChatPageType.CHAT_DETAIL_CANDIDATE
        ))
        assertFalse(retainsAccountBrowseOwnershipForUnclassifiedPage(
            "AI_REPLY_PRIVATE_MESSAGES", recognizedTopLevelMatches = 0, chatPageType = MomoChatPageType.NON_CHAT
        ))
        assertFalse(retainsAccountBrowseOwnershipForUnclassifiedPage(
            "ACCOUNT_BROWSE", recognizedTopLevelMatches = 0, null
        ))
    }
}

class PrivateDetailSearchReadinessContractTest {
    @Test
    fun onlyExactPrivateDetailSearchCanUseTheActivityMissingChildPath() {
        assertTrue(isPrivateDetailSearchCommand("private-detail-search-command-1"))
        assertFalse(isPrivateDetailSearchCommand("private-detail-send-command-1"))
        assertFalse(isPrivateDetailSearchCommand("other-private-detail-search-command-1"))
        assertFalse(isPrivateDetailSearchCommand(null))

        assertTrue(confirmsActivityMissingPrivateDetailSearchChild(
            activityClass = "", pageType = MomoChatPageType.CHAT_DETAIL_CANDIDATE,
            searchCommandConfirmed = true
        ))
        assertFalse(confirmsActivityMissingPrivateDetailSearchChild(
            activityClass = "com.immomo.momo.maintab.MaintabActivity",
            pageType = MomoChatPageType.CHAT_DETAIL_CANDIDATE, searchCommandConfirmed = true
        ))
        assertFalse(confirmsActivityMissingPrivateDetailSearchChild(
            activityClass = "", pageType = MomoChatPageType.CHAT_LIST,
            searchCommandConfirmed = true
        ))
        assertFalse(confirmsActivityMissingPrivateDetailSearchChild(
            activityClass = "", pageType = MomoChatPageType.CHAT_DETAIL_CANDIDATE,
            searchCommandConfirmed = false
        ))
    }
}
