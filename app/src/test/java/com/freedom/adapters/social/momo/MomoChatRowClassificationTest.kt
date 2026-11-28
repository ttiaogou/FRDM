package com.freedom.adapters.social.momo

import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.features.aireply.application.message.ChatMessageCandidate
import com.freedom.features.aireply.domain.message.*
import org.junit.Assert.*
import org.junit.Test

class MomoChatRowClassificationTest {
    private val bounds = ScreenRect(0, 703, 720, 919)
    private fun node(path: List<Int>, id: String, clazz: String, vararg trail: String) =
        MomoChatMessageLayoutNodeEvidence(id, clazz, path, trail.toList())

    private val root = node(emptyList(), "message_root", "RelativeLayout", "message_root")
    private val body = node(listOf(2, 0, 0), "message_tv_layouttextview", "View",
        "message_root", "message_content_layout", "message_layout_rightcontainer", "message_tv_layouttextview")
    private val avatar = node(listOf(1), "message_iv_avatar_container", "RelativeLayout",
        "message_root", "message_iv_avatar_container")
    private val timestamp = node(listOf(0), "message_tv_timestamp", "TextView",
        "message_root", "message_tv_timestamp")

    @Test fun formalBodyHasPriorityOverTimestampAndNeedsNoOcrTextToBeAChatRow() {
        val row = MomoChatRowCandidatePolicy.classifyCollectedRow(4, bounds,
            listOf(root, body, avatar, timestamp), listOf(body), true)
        assertEquals(ChatMessageRowKind.CHAT_MESSAGE, row.kind)
        assertEquals(ChatMessageRowReason.FORMAL_MESSAGE_BODY, row.reason)
        assertEquals(ChatMessageDirection.INCOMING, row.direction)
        assertEquals(DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, row.directionEvidence)
        assertEquals(ChatMessageType.UNKNOWN, row.contentType)
        assertEquals(MessageContentQuality.UNVERIFIED, row.contentQuality)
        assertEquals(4, row.rowIndex)
    }

    @Test fun positivelyClassifiedMediaIsChatNotSystemUi() {
        val media = ChatMessageCandidate(4, bounds, null, bounds, null,
            typeHint = ChatMessageType.IMAGE, explicitDirectionHint = ChatMessageDirection.OUTGOING,
            explicitDirectionEvidence = DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
            contentQuality = MessageContentQuality.UNVERIFIED)
        val mediaBody = node(listOf(2, 0, 0), "message_image", "ImageView", "message_root",
            "message_content_layout", "message_layout_messagecontainer", "message_image")
        val row = MomoChatRowCandidatePolicy.classifyCollectedRow(4, bounds,
            listOf(root, mediaBody), emptyList(), true, media)
        assertEquals(ChatMessageRowKind.UNKNOWN, MomoChatRowCandidatePolicy.classifyCollectedRow(
            4, bounds, listOf(root), emptyList(), true, media).kind)
        assertEquals(ChatMessageRowKind.CHAT_MESSAGE, row.kind)
        assertEquals(ChatMessageType.IMAGE, row.contentType)
        assertEquals(ChatMessageDirection.OUTGOING, row.direction)
    }

    @Test fun capturedNoticeTimeAndEmbeddedGameCardShareGenericNonMessageOwnership() {
        val wrapper = node(emptyList(), "", "LinearLayout", "")
        val notice = node(listOf(0), "message_tv_noticemessage", "TextView", "", "message_tv_noticemessage")
        val time = node(listOf(0), "message_tv_timestamp", "TextView", "", "message_tv_timestamp")
        val container = node(listOf(1), "message_layout_messagecontainer", "LinearLayout", "", "message_layout_messagecontainer")
        val web = node(listOf(1, 0), "mgs_show_web", "FrameLayout", "", "message_layout_messagecontainer", "mgs_show_web")
        val webView = node(listOf(1, 0, 0), "", "WebView", "", "message_layout_messagecontainer", "mgs_show_web", "")
        val game = node(listOf(1, 1), "game_content", "FrameLayout", "", "message_layout_messagecontainer", "game_content")
        fun classify(nodes: List<MomoChatMessageLayoutNodeEvidence>, complete: Boolean = true) =
            MomoChatRowCandidatePolicy.classifyCollectedRow(6, bounds, nodes, emptyList(), complete)
        assertEquals(ChatMessageRowKind.NON_MESSAGE, classify(listOf(wrapper, notice)).kind)
        assertEquals(ChatMessageRowKind.NON_MESSAGE, classify(listOf(wrapper, time)).kind)
        val card = classify(listOf(wrapper, time, container, web, webView, game))
        assertEquals(ChatMessageRowKind.NON_MESSAGE, card.kind)
        assertEquals(ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP, card.reason)
        assertTrue(card.isConfirmedNonMessage)
        assertNull(card.direction)
        assertNull(card.contentType)
        assertNull(card.contentQuality)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(listOf(wrapper, webView)).kind)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(listOf(wrapper, time, container, web, webView, game), false).kind)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(listOf(wrapper, notice, webView)).kind)
        val unrecognizedSibling = node(listOf(2), "unknown_payload", "View", "", "unknown_payload")
        val genericAuxiliary = classify(listOf(wrapper, time, container, web, webView, game, unrecognizedSibling))
        assertEquals(ChatMessageRowKind.NON_MESSAGE, genericAuxiliary.kind)
        assertEquals(ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP, genericAuxiliary.reason)
        assertTrue(genericAuxiliary.isConfirmedNonMessage)
    }

    @Test fun incompleteOrUnanchoredBodyCannotBecomeKnownNonMessage() {
        fun classify(nodes: List<MomoChatMessageLayoutNodeEvidence>, complete: Boolean) =
            MomoChatRowCandidatePolicy.classifyCollectedRow(4, bounds, nodes, listOf(body), complete)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(listOf(root, body, avatar), false).kind)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(listOf(body, avatar), true).kind)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(listOf(root, root, body, avatar), true).kind)
        val noDirection = classify(listOf(root, body), true)
        // The existing body ancestor direction hint is retained without any new heuristic.
        assertEquals(ChatMessageDirection.INCOMING, noDirection.direction)
    }

    @Test fun ocrEnrichesOnlyMatchingAlreadyClassifiedChatRows() {
        val chat = MomoChatRowCandidatePolicy.classifyCollectedRow(4, bounds,
            listOf(root, body, avatar), listOf(body), true)
        val unknown = chat.copy(rowIndex = 5, kind = ChatMessageRowKind.UNKNOWN,
            reason = ChatMessageRowReason.UNRECOGNIZED_STRUCTURE)
        val notice = ChatMessageRowClassification(6, bounds, ChatMessageRowKind.NON_MESSAGE,
            ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP)
        val targets = (4..6).map { ChatMessageOcrTarget(it, bounds, bounds, null, null) }
        val messages = (4..6).map { ChatMessage("m$it", ChatMessageDirection.INCOMING,
            ChatMessageType.EMOJI, null, bounds, DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
            MessageContentQuality.AMBIGUOUS, observationRowIndex = it) }
        val updated = MomoChatRowCandidatePolicy.mergeOcrClassifications(listOf(chat, unknown, notice),
            messages, targets, emptyMap())
        assertEquals(ChatMessageType.EMOJI, updated[0].contentType)
        assertEquals(MessageContentQuality.AMBIGUOUS, updated[0].contentQuality)
        assertEquals(unknown, updated[1])
        assertEquals(notice, updated[2])
        assertEquals(chat, MomoChatRowCandidatePolicy.mergeOcrClassifications(listOf(chat),
            messages.map { it.copy(bounds = ScreenRect(0, 0, 1, 1)) }, targets, emptyMap()).single())
        assertEquals(chat, MomoChatRowCandidatePolicy.mergeOcrClassifications(listOf(chat),
            messages, targets.map { it.copy(classificationOnly = true) }, emptyMap()).single())
        assertEquals(MessageContentQuality.FAILED,
            MomoChatRowCandidatePolicy.mergeOcrClassifications(listOf(chat), emptyList(), targets,
                mapOf(4 to MessageContentQuality.FAILED)).single().contentQuality)
        val conflicting = MomoChatRowCandidatePolicy.mergeOcrClassifications(listOf(chat),
            messages.map { it.copy(direction = ChatMessageDirection.OUTGOING) }, targets, emptyMap()).single()
        assertEquals(ChatMessageDirection.UNKNOWN, conflicting.direction)
        assertEquals(DirectionEvidence.AMBIGUOUS, conflicting.directionEvidence)
    }
}
