package com.freedom.adapters.social.momo

import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.features.aireply.domain.message.*
import org.junit.Assert.*
import org.junit.Test

class M01D2APositiveMessageOwnershipTest {
    private val bounds = ScreenRect(0, 100, 720, 200)
    private fun node(path: List<Int>, id: String, clazz: String, vararg trail: String) =
        MomoChatMessageLayoutNodeEvidence(id, clazz, path, trail.toList())
    private val wrapper = node(emptyList(), "", "LinearLayout", "")
    private val root = node(emptyList(), "message_root", "RelativeLayout", "message_root")
    private val content = node(listOf(0), "message_content_layout", "LinearLayout",
        "message_root", "message_content_layout")
    private val body = node(listOf(0, 0), "message_tv_layouttextview", "View",
        "message_root", "message_content_layout", "message_tv_layouttextview")
    private val avatar = node(listOf(1), "message_iv_avatar_container", "RelativeLayout",
        "message_root", "message_iv_avatar_container")

    private fun classify(nodes: List<MomoChatMessageLayoutNodeEvidence>, complete: Boolean = true,
        formal: List<MomoChatMessageLayoutNodeEvidence> = emptyList(), index: Int = 0) =
        MomoChatRowCandidatePolicy.classifyCollectedRow(index, bounds, nodes, formal, complete)

    @Test fun arbitraryCompleteAuxiliaryTreesRequireNoSubtypeRecognition() {
        for (id in listOf("future_card_v1", "new_social_panel", "other_promotional_item", "custom_banner")) {
            val panel = node(listOf(0), id, "FrameLayout", "", id)
            val label = node(listOf(0, 0), "text_label", "TextView", "", id, "text_label")
            val image = node(listOf(0, 1), "preview_image", "ImageView", "", id, "preview_image")
            val row = classify(listOf(wrapper, panel, label, image))
            assertEquals(ChatMessageRowKind.NON_MESSAGE, row.kind)
            assertEquals(ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP, row.reason)
            assertTrue(row.isConfirmedNonMessage)
            assertNull(row.contentType)
            assertNull(row.direction)
        }
    }

    @Test fun realTextOwnershipExistsBeforeOcrAndDoesNotRequireAuxiliaryLabels() {
        val row = classify(listOf(root, content, body, avatar), formal = listOf(body))
        assertEquals(ChatMessageRowKind.CHAT_MESSAGE, row.kind)
        assertEquals(ChatMessageRowReason.FORMAL_MESSAGE_BODY, row.reason)
        assertEquals(ChatMessageDirection.INCOMING, row.direction)
        assertEquals(ChatMessageType.UNKNOWN, row.contentType)
        assertEquals(MessageContentQuality.UNVERIFIED, row.contentQuality)
        assertFalse(row.isConfirmedNonMessage)
    }

    @Test fun potentialMessageOrFailedObservationCannotBeDismissedAsAuxiliary() {
        val orphan = node(listOf(0, 0), "label", "View", "", "missing_parent", "label")
        val standaloneAvatar = node(listOf(0), "message_iv_avatar_container",
            "RelativeLayout", "", "message_iv_avatar_container")
        val standaloneContent = node(listOf(0), "message_content_layout",
            "LinearLayout", "", "message_content_layout")
        val cases = listOf(
            classify(listOf(root, content, avatar)),
            classify(listOf(wrapper, standaloneAvatar)),
            classify(listOf(wrapper, standaloneContent)),
            classify(listOf(wrapper, orphan)),
            classify(listOf(wrapper, wrapper)),
            classify(listOf(wrapper), complete = false),
            classify(emptyList())
        )
        for (row in cases) {
            assertEquals(ChatMessageRowKind.UNKNOWN, row.kind)
            assertFalse(row.isConfirmedNonMessage)
        }
    }

    @Test fun ocrCannotPromoteAnUnrelatedAuxiliaryRowToMessage() {
        val row = classify(listOf(wrapper, node(listOf(0), "future_card", "TextView", "", "future_card")))
        val message = ChatMessage("synthetic", ChatMessageDirection.INCOMING, ChatMessageType.TEXT,
            "synthetic text", bounds, DirectionEvidence.LAYOUT_ID_AND_HIERARCHY, observationRowIndex = 0)
        val target = ChatMessageOcrTarget(0, bounds, bounds, null, null)
        assertEquals(row, MomoChatRowCandidatePolicy.mergeOcrClassifications(
            listOf(row), listOf(message), listOf(target), emptyMap()).single())
    }
}
