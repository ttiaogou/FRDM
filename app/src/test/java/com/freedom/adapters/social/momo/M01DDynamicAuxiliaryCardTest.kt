package com.freedom.adapters.social.momo

import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.features.aireply.application.message.ChatMessageCandidate
import com.freedom.features.aireply.domain.message.*
import org.junit.Assert.*
import org.junit.Test

class M01DDynamicAuxiliaryCardTest {
    // Redacted structural projection of the device archive:
    // Freedom-运行诊断与会话采集-20261129-005655-499.zip
    // samples/20261129-005530-76740237/node_trees/page_012.json
    // SHA256 666305d55f0b25a66d098fcf5e120cb44eeadc978449f55a51b7b51835a96801
    // Original row-relative paths, resource entries and classes; no chat text, identity or screenshot.
    private val dynamicFixture = """
        -|-|LinearLayout
        0|message_tv_timestamp|TextView
        1|message_tv_noticemessage|TextView
        2|message_layout_messagecontainer|LinearLayout
        2/0|-|ViewGroup
        2/0/0|svga_like|ImageView
        2/0/1|-|FrameLayout
        2/0/1/0|layout_parent|LinearLayout
        2/0/1/0/0|view_content|View
        2/0/1/0/1|feed_time_site_parent|LinearLayout
        2/0/1/0/2|card_view|FrameLayout
        2/0/1/0/1/0|feed_time_site|TextView
        2/0/1/0/2/0|-|RelativeLayout
        2/0/1/0/2/0/0|img_pics|ViewPager
        2/0/1/0/2/0/1|view_top_bg|View
        2/0/1/0/2/0/2|view_bottom_bg|View
        2/0/1/0/2/0/3|option_layout|LinearLayout
        2/0/1/0/2/0/0/0|-|FrameLayout
        2/0/1/0/2/0/3/0|layout_msg|ImageView
        2/0/1/0/2/0/3/1|layout_like|ImageView
        2/0/1/0/2/0/0/0/0|-|FrameLayout
        2/0/1/0/2/0/0/0/0/0|bg_view|View
        2/0/1/0/2/0/0/0/0/1|imageview|ImageView
    """.trimIndent()

    // Same relative structure, actual row bounds from the two device observations.
    private val beforeManualScroll = ScreenRect(0, 304, 720, 989) // page_009/010 row 1
    private val raw = listOf(
        ScreenRect(0, 293, 720, 431), ScreenRect(0, 431, 720, 551),
        ScreenRect(0, 551, 720, 622), ScreenRect(0, 622, 720, 1307),
        ScreenRect(0, 1307, 720, 1359))
    private val listBounds = ScreenRect(0, 293, 720, 1359)

    private fun nodes(fixture: String): List<MomoChatMessageLayoutNodeEvidence> {
        val fields = fixture.trim().lines().filter(String::isNotBlank).map { line ->
            val (path, id, clazz) = line.trim().split('|')
            Triple(if (path == "-") emptyList() else path.split('/').map(String::toInt),
                if (id == "-") "" else "com.immomo.momo:id/$id", clazz)
        }
        val ids = fields.associate { (path, id, _) -> path to id }
        return fields.map { (path, id, clazz) ->
            MomoChatMessageLayoutNodeEvidence(id, clazz, path,
                (0..path.size).map { depth -> ids.getValue(path.take(depth)) })
        }
    }

    private val dynamicNodes = nodes(dynamicFixture)
    private fun classify(
        evidence: List<MomoChatMessageLayoutNodeEvidence> = dynamicNodes,
        complete: Boolean = true,
        index: Int = 3,
        bounds: ScreenRect = raw[3],
        candidate: ChatMessageCandidate? = null,
        target: ChatMessageOcrTarget? = null
    ) = MomoChatRowCandidatePolicy.classifyCollectedRow(index, bounds, evidence,
        evidence.filter { MomoChatRowCandidatePolicy.isFormalTextContainer(it.viewId) },
        complete, candidate, target)

    @Test fun capturedFeedIsAuxiliaryBeforeAndAfterManualScroll() {
        for (row in listOf(classify(), classify(index = 1, bounds = beforeManualScroll))) {
            assertEquals(ChatMessageRowKind.NON_MESSAGE, row.kind)
            assertEquals(ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP, row.reason)
            assertTrue(row.isConfirmedNonMessage)
            assertNull(row.contentType)
            assertNull(row.contentQuality)
            assertNull(row.direction)
        }
        // Node enumeration order is not evidence of a different card.
        assertEquals(classify(), classify(dynamicNodes.reversed()))
    }

    @Test fun auxiliarySubtypeChangesDoNotBlockButIncompleteObservationRemainsUnknown() {
        val like = dynamicNodes.single { it.viewId.endsWith("/layout_like") }
        val content = dynamicNodes.single { it.viewId.endsWith("/view_content") }
        val options = dynamicNodes.single { it.viewId.endsWith("/option_layout") }
        // A different auxiliary subtype is still a fully observed non-message.
        for (evidence in listOf(dynamicNodes - like, dynamicNodes - content,
            dynamicNodes.map { if (it == like) it.copy(className = "TextView") else it })) {
            val row = classify(evidence)
            assertEquals(ChatMessageRowKind.NON_MESSAGE, row.kind)
            assertEquals(ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP, row.reason)
            assertTrue(row.isConfirmedNonMessage)
            assertNull(row.contentType)
        }
        // Orphan paths, duplicate nodes and inconsistent ancestry remain observation failures.
        val incomplete = listOf(
            dynamicNodes - options,
            dynamicNodes + like,
            dynamicNodes.map { if (it == like) it.copy(viewIdTrail = it.viewIdTrail.dropLast(1)) else it },
            dynamicNodes.map { if (it == content) it.copy(viewId = "unrecognized_body") else it }
        )
        for (evidence in incomplete) {
            val row = classify(evidence)
            assertEquals(ChatMessageRowKind.UNKNOWN, row.kind)
            assertFalse(row.isConfirmedNonMessage)
        }
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(complete = false).kind)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(bounds = ScreenRect(0, 0, 0, 0)).kind)
    }

    @Test fun arbitraryAuxiliarySiblingIsIgnoredButMessageEvidenceCannotBeHidden() {
        val unknown = MomoChatMessageLayoutNodeEvidence("unknown_payload", "View",
            listOf(3), listOf("", "unknown_payload"))
        assertEquals(ChatMessageRowKind.NON_MESSAGE, classify(dynamicNodes + unknown).kind)
        assertTrue(classify(dynamicNodes + unknown).isConfirmedNonMessage)
        val body = unknown.copy(viewId = "message_tv_layouttextview",
            viewIdTrail = listOf("", "message_tv_layouttextview"))
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(dynamicNodes + body).kind)
        val media = unknown.copy(viewId = "message_image", viewIdTrail = listOf("", "message_image"))
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(dynamicNodes + media).kind)
        val wrapped = dynamicNodes.map {
            it.copy(path = listOf(0) + it.path, viewIdTrail = listOf("message_root") + it.viewIdTrail)
        } + MomoChatMessageLayoutNodeEvidence("message_root", "RelativeLayout", emptyList(), listOf("message_root"))
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(wrapped).kind)
        val candidate = ChatMessageCandidate(3, raw[3], null, raw[3], null,
            typeHint = ChatMessageType.DYNAMIC_CARD, contentQuality = MessageContentQuality.UNVERIFIED)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(candidate = candidate).kind)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(
            target = ChatMessageOcrTarget(3, raw[3], raw[3], null, null)).kind)
    }

    // Actual page_012 row 0/1 structure (including original differing child indices).
    private fun textRowFixture(index: Int): List<MomoChatMessageLayoutNodeEvidence> {
        val avatar = if (index == 0) 1 else 0
        val content = avatar + 1
        return nodes(buildString {
            appendLine("-|message_root|RelativeLayout")
            if (index == 0) appendLine("0|message_tv_timestamp|TextView")
            appendLine("$avatar|message_iv_avatar_container|RelativeLayout")
            appendLine("$avatar/0|message_iv_userphoto|ImageView")
            appendLine("$content|message_content_layout|LinearLayout")
            appendLine("$content/0|message_layout_rightcontainer|RelativeLayout")
            appendLine("$content/0/0|message_layout_bubble_anim|FrameLayout")
            appendLine("$content/0/1|message_layout_messagecontainer|LinearLayout")
            appendLine("$content/0/1/0|-|RelativeLayout")
            appendLine("$content/0/1/0/0|message_tv_layouttextview|View")
            appendLine("$content/1|message_status_view|FrameLayout")
            appendLine("$content/1/0|iv_message_status_svga|ImageView")
            appendLine("$content/1/1|iv_message_status|ImageView")
        })
    }

    @Test fun capturedFiveRowSequenceKeepsLatestTextAndPhysicalSendProofSeparate() {
        val notice = nodes("-|-|LinearLayout\n0|message_tv_noticemessage|TextView")
        val rows = listOf(
            classify(textRowFixture(0), index = 0, bounds = raw[0]),
            classify(textRowFixture(1), index = 1, bounds = raw[1]),
            classify(notice, index = 2, bounds = raw[2]),
            classify(),
            classify(notice, index = 4, bounds = raw[4])
        )
        assertEquals(listOf(ChatMessageRowKind.CHAT_MESSAGE, ChatMessageRowKind.CHAT_MESSAGE,
            ChatMessageRowKind.NON_MESSAGE, ChatMessageRowKind.NON_MESSAGE, ChatMessageRowKind.NON_MESSAGE),
            rows.map { it.kind })
        // Synthetic verified OCR payloads for the original two message slots; no real chat text.
        val messages = (0..1).map { index ->
            ChatMessage("fixture-$index", ChatMessageDirection.INCOMING, ChatMessageType.TEXT,
                "fixture text $index", raw[index], DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
                observationRowIndex = index)
        }
        val targets = (0..1).map { ChatMessageOcrTarget(it, raw[it], raw[it], null, null) }
        val enriched = MomoChatRowCandidatePolicy.mergeOcrClassifications(
            rows, messages, targets, emptyMap())
        val complete = mapOf(1 to raw[1])
        val effectiveTail = ChatMessageBatch.resolveCompleteEffectiveTail(enriched, 4, complete, listBounds, true)
        assertEquals(raw[1], effectiveTail)
        val batch = ChatMessageBatch(MessageReadStatus.SUCCESS, "fixture-window", messages,
            5, 2, false, 1L, ocrAttempted = true, ocrTargets = targets,
            rowClassifications = enriched, completeEffectiveTailRowBounds = effectiveTail)
        assertTrue(batch.isLatestEffectiveMessage(messages[1]))
        assertFalse(batch.isLatestEffectiveMessage(messages[0]))
        assertEquals(listOf(messages[1], messages[0]), batch.effectiveMessagesBottomToTop)
        assertNull(batch.completeTailRowBounds)
        val unknown = enriched.map { if (it.rowIndex == 3) it.copy(
            kind = ChatMessageRowKind.UNKNOWN, reason = ChatMessageRowReason.UNRECOGNIZED_STRUCTURE) else it }
        assertFalse(batch.copy(rowClassifications = unknown).isLatestEffectiveMessage(messages[1]))
        assertNull(ChatMessageBatch.resolveCompleteEffectiveTail(unknown, 4, complete, listBounds, true))
    }
}
