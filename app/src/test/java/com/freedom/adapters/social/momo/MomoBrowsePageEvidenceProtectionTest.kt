package com.freedom.adapters.social.momo

import com.freedom.core.accessibility.api.*
import com.freedom.core.accessibility.gesture.GestureExecutionStatus
import com.freedom.core.runtime.TaskCoordinator
import com.freedom.core.runtime.UiOperationOwnershipCoordinator
import com.freedom.features.aireply.ports.ChatDraftInputTarget
import com.freedom.features.aireply.ports.PrivateChatFollowUpProgress
import com.freedom.adapters.social.momo.MomoInterceptionRecoveryPolicy.Action
import com.freedom.adapters.social.momo.MomoInterceptionRecoveryPolicy.Page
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

    @Test fun postAndCommentPayloadAreNotFingerprintInputs() {
        // No comment count, comment text, empty-state copy, post text, photo count or like count
        // participates in the identity policy; only the fixed four controls and structure do.
        assertTrue(MomoDynamicDetailFingerprintPolicy.isConfirmed(complete()))
    }
}
