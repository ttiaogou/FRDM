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

    @Test fun capturedEmbeddedPresentationUsesRendererEvidenceNotCardSubtype() {
        // Redacted shape from page_018: message shell + one web renderer and its
        // display cover/default chrome. No actual card text, contact ID or screenshot.
        val ids = listOf("message_root", "message_content_layout", "message_layout_rightcontainer",
            "message_layout_messagecontainer", "rlRoot", "root_relative_layout", "mgs_show_web")
        val classes = listOf("RelativeLayout", "LinearLayout", "RelativeLayout",
            "LinearLayout", "RelativeLayout", "RelativeLayout", "FrameLayout")
        val path = listOf(2, 0, 1, 0, 0, 0)
        val branch = ids.indices.map { depth ->
            node(path.take(depth), ids[depth], classes[depth], *ids.take(depth + 1).toTypedArray())
        }
        val web = node(path + 0, "", "WebView", *(ids + "").toTypedArray())
        val cover = node(path.dropLast(1) + 1, "im_bg_cover_root", "FrameLayout",
            *(ids.dropLast(1) + "im_bg_cover_root").toTypedArray())
        val fallback = node(path.dropLast(1) + 2, "rl_show_default", "RelativeLayout",
            *(ids.dropLast(1) + "rl_show_default").toTypedArray())
        val nodes = branch + listOf(avatar, web, cover, fallback)
        fun classify(observed: List<MomoChatMessageLayoutNodeEvidence> = nodes,
            complete: Boolean = true, visible: Boolean = true) =
            MomoChatRowCandidatePolicy.classifyCollectedRow(3, ScreenRect(0, 711, 720, 954), observed, emptyList(),
                complete, rowFullyVisible = visible)

        val presentation = classify()
        assertTrue(presentation.isConfirmedNonMessage)
        assertNull(presentation.contentType)
        assertNull(presentation.direction)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(visible = false).kind)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(complete = false).kind)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(nodes - web).kind)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(nodes - cover).kind)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(nodes - fallback).kind)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(nodes - branch[4]).kind)
        val extra = node(path.take(3) + 1, "unrecognized_payload", "View",
            *(ids.take(4) + "unrecognized_payload").toTypedArray())
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(nodes + extra).kind)
        val formal = node(path.take(3) + 1, "message_tv_layouttextview", "View",
            *(ids.take(4) + "message_tv_layouttextview").toTypedArray())
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(nodes + formal).kind)
        val media = node(path.take(3) + 1, "message_image", "ImageView",
            *(ids.take(4) + "message_image").toTypedArray())
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(nodes + media).kind)

        // Use the real classification + OCR merge + effective-sequence consumer,
        // not a hand-authored NON_MESSAGE result for the presentation.
        val olderBounds = ScreenRect(0, 369, 720, 489)
        val latestBounds = ScreenRect(0, 552, 720, 711)
        val outgoingAvatar = node(listOf(1), "message_layout_avatarcontainer", "RelativeLayout",
            "message_root", "message_layout_avatarcontainer")
        val outgoingBody = body.copy(viewIdTrail = body.viewIdTrail.map {
            if (it == "message_layout_rightcontainer") "message_layout_leftcontainer" else it
        })
        val olderRow = MomoChatRowCandidatePolicy.classifyCollectedRow(1, olderBounds,
            listOf(root, outgoingBody, outgoingAvatar), listOf(outgoingBody), true)
        val latestRow = MomoChatRowCandidatePolicy.classifyCollectedRow(2, latestBounds,
            listOf(root, body, avatar), listOf(body), true)
        val older = ChatMessage("own", ChatMessageDirection.OUTGOING, ChatMessageType.TEXT,
            "已发文本", olderBounds, DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
            MessageContentQuality.VERIFIED, observationRowIndex = 1)
        val latest = ChatMessage("incoming", ChatMessageDirection.INCOMING, ChatMessageType.TEXT,
            "对方文字", latestBounds, DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
            MessageContentQuality.VERIFIED, observationRowIndex = 2)
        val targets = listOf(ChatMessageOcrTarget(1, olderBounds, olderBounds, null, null),
            ChatMessageOcrTarget(2, latestBounds, latestBounds, null, null))
        val wrapper = node(emptyList(), "", "LinearLayout", "")
        val time = node(listOf(0), "message_tv_timestamp", "TextView", "", "message_tv_timestamp")
        val notice = node(listOf(1), "message_tv_noticemessage", "TextView", "", "message_tv_noticemessage")
        val cardBody = node(listOf(2), "message_layout_messagecontainer", "LinearLayout", "", "message_layout_messagecontainer")
        val auxiliary = MomoChatRowCandidatePolicy.classifyCollectedRow(4,
            ScreenRect(0, 954, 720, 1359), listOf(wrapper, time, notice, cardBody), emptyList(), true)
        assertTrue(auxiliary.isConfirmedNonMessage)
        val rows = MomoChatRowCandidatePolicy.mergeOcrClassifications(
            listOf(olderRow, latestRow, presentation, auxiliary), listOf(older, latest), targets, emptyMap())
        val batch = ChatMessageBatch(MessageReadStatus.SUCCESS, "window", listOf(older, latest),
            4, 2, false, 1L, ocrTargets = targets, ocrAttempted = true,
            rowClassifications = rows)
        assertTrue(batch.hasResolvedEffectiveTailOwnership())
        assertTrue(batch.isLatestEffectiveMessage(latest))
        assertTrue(batch.areConsecutiveEffectiveMessages(latest, older))
        assertEquals(listOf(latest, older), batch.aiInputMessagesBottomToTop)
        assertFalse(batch.copy(rowClassifications = rows.map {
            if (it.rowIndex == 3) classify(nodes - web) else it
        }).isLatestEffectiveMessage(latest))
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
