package com.freedom.adapters.social.momo

import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.aireply.ports.ChatSessionManagementPolicy
import org.json.JSONObject
import java.io.File

/** Owns shared chat-header validation diagnostics for the local sample archive. */
internal class MomoChatSampleMetadataStore(
    private val isRunAcceptingRecords: () -> Boolean,
    private val runDirectory: () -> File?,
    private val appendJsonLine: (String, JSONObject) -> Unit,
    private val onArchiveWriteFailure: () -> Unit
) {
    fun persistChatHeaderValidationDiagnostic(
        snapshot: ChatPageSnapshot,
        expectedSessionName: String?,
        matched: Boolean,
        expectedCandidate: com.freedom.features.aireply.ports.ChatListCandidateSnapshot? = null
    ) {
        if (!isRunAcceptingRecords() || runDirectory() == null) return
        val diagnostic = snapshot.chatHeaderDiagnostic
        val expectedProfile = ChatSessionManagementPolicy.profileSessionTitle(expectedSessionName)
        val actualProfile = ChatSessionManagementPolicy.profileSessionTitle(snapshot.chatTitleText)
        val comparison = ChatSessionManagementPolicy.compareSessionTitles(
            expectedSessionName, snapshot.chatTitleText
        )
        appendJsonLine("session_navigation.jsonl", JSONObject()
            .put("event", "chat_header_validation")
            .put("capturedAt", System.currentTimeMillis())
            .put("activity", snapshot.activityClass)
            .put("pageKind", snapshot.pageKind.name)
            .put("matched", matched)
            .put("expectedTitleLength", expectedSessionName.orEmpty().trim().length)
            .put("actualTitleLength", snapshot.chatTitleText.orEmpty().trim().length)
            .put("expectedCandidate", expectedCandidate?.let(MomoChatSampleDataMapper::candidateIdentityJson))
            .put("titleComparison", JSONObject()
                .put("normalizedEqual", comparison.normalizedEqual)
                .put("commonPrefixCodePointCount", comparison.commonPrefixCodePointCount)
                .put("commonSuffixCodePointCount", comparison.commonSuffixCodePointCount)
                .put("expectedUnmatchedCodePointCount", comparison.expectedUnmatchedCodePointCount)
                .put("actualUnmatchedCodePointCount", comparison.actualUnmatchedCodePointCount)
                .put("expectedProfile", MomoChatSampleDataMapper.titleProfileJson(expectedProfile))
                .put("actualProfile", MomoChatSampleDataMapper.titleProfileJson(actualProfile)))
            .put("headerNode", diagnostic?.let { item ->
                JSONObject()
                    .put("viewId", "com.immomo.momo:id/chat_user_name")
                    .put("nodePath", item.nodePath)
                    .put("found", item.found)
                    .put("textLength", item.textLength)
                    .put("contentDescriptionLength", item.contentDescriptionLength)
                    .put("isVisibleToUser", item.isVisibleToUser)
                    .put("bounds", JSONObject()
                        .put("left", item.left).put("top", item.top)
                        .put("right", item.right).put("bottom", item.bottom))
                    .put("boundsValid", item.boundsValid)
                    .put("parentFound", item.parentFound)
                    .put("parentClassName", item.parentClassName)
                    .put("parentViewId", item.parentViewId)
                    .put("parentIsVisibleToUser", item.parentIsVisibleToUser)
                    .put("parentBoundsValid", item.parentBoundsValid)
                    .put("readOutcome", item.readOutcome)
            }))
    }

}
