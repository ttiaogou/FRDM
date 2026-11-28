package com.freedom.adapters.social.momo

import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.features.aireply.application.message.ChatMessageCandidate
import com.freedom.features.aireply.domain.message.ChatMessage
import com.freedom.features.aireply.domain.message.ChatMessageDirection
import com.freedom.features.aireply.domain.message.ChatMessageOcrTarget
import com.freedom.features.aireply.domain.message.ChatMessageRowClassification
import com.freedom.features.aireply.domain.message.ChatMessageRowKind
import com.freedom.features.aireply.domain.message.ChatMessageRowReason
import com.freedom.features.aireply.domain.message.ChatMessageType
import com.freedom.features.aireply.domain.message.DirectionEvidence
import com.freedom.features.aireply.domain.message.MessageContentQuality

/**
 * Momo-only allowlist for text evidence that may represent a chat message.
 *
 * A RecyclerView row can also contain greeting prompts, embedded WebViews, games and card
 * controls. Those controls must never become message candidates merely because they expose text.
 * Keep this policy based on resource-id structure, not translated button labels.
 */
internal object MomoChatRowCandidatePolicy {
    private val messageRowAnchorIds = setOf(
        "message_root",
        "message_content_layout",
        "chat_message_item"
    )

    private val explicitMessageBodyIds = setOf(
        "message_tv_layouttextview",
        "message_text",
        "msg_text",
        "chat_content",
        "bubble_text"
    )

    private val messageContentContainerIds = setOf(
        "message_content_layout",
        "message_layout_leftcontainer",
        "message_layout_rightcontainer",
        "message_bubble"
    )

    private val ignoredUiTextIds = setOf(
        "message_tv_timestamp",
        "message_tv_noticemessage",
        "tv_show",
        "rd_tv_show",
        "tv_tips",
        "tv_desc",
        "tv_loading_tips"
    )

    fun hasMessageRowAnchor(viewIds: Collection<String>): Boolean = viewIds.any { rawId ->
        val id = normalizedId(rawId)
        id in messageRowAnchorIds || id in explicitMessageBodyIds
    }

    fun isMessageBodyText(viewId: String, ancestorViewIds: Collection<String>): Boolean {
        val id = normalizedId(viewId)
        if (id in ignoredUiTextIds) return false
        if (id in explicitMessageBodyIds) return true
        return ancestorViewIds.any { normalizedId(it) in messageContentContainerIds }
    }

    fun isIgnoredUiTextViewId(viewId: String): Boolean = normalizedId(viewId) in ignoredUiTextIds

    /** 正式文字容器的精确资源名；不把普通消息布局或卡片内的标签视为正文。 */
    fun formalTextContainerIds(): Set<String> = explicitMessageBodyIds

    fun isFormalTextContainer(viewId: String): Boolean = normalizedId(viewId) in explicitMessageBodyIds

    /** Single row-ownership decision at collection time. Confirm chat by its own
     * formal text/media structure, never by payload text or a list of auxiliary card types.
     * Incomplete observations or possible chat ownership without a readable body stay unresolved.
     */
    fun classifyCollectedRow(
        rowIndex: Int,
        rowBounds: ScreenRect,
        rowNodes: List<MomoChatMessageLayoutNodeEvidence>,
        visibleFormalBodies: List<MomoChatMessageLayoutNodeEvidence>,
        structureComplete: Boolean,
        candidate: ChatMessageCandidate? = null,
        ocrTarget: ChatMessageOcrTarget? = null
    ): ChatMessageRowClassification {
        fun result(kind: ChatMessageRowKind, reason: ChatMessageRowReason) =
            ChatMessageRowClassification(rowIndex, rowBounds, kind, reason)
        fun unknown(reason: ChatMessageRowReason) = result(ChatMessageRowKind.UNKNOWN, reason)
        if (!structureComplete || rowBounds.isEmpty || rowNodes.isEmpty())
            return unknown(ChatMessageRowReason.INCOMPLETE_STRUCTURE)

        val roots = rowNodes.filter { normalizedId(it.viewId) == "message_root" }
        val root = roots.singleOrNull()
        val rowCandidate = candidate?.takeIf { it.rowIndex == rowIndex && it.rowBounds == rowBounds }
        val rowTarget = ocrTarget?.takeIf { it.isMessageTextTarget &&
            it.rowIndex == rowIndex && it.rowBounds == rowBounds }
        if (root != null && classEntry(root) == "relativelayout") {
            fun belongsToRoot(body: MomoChatMessageLayoutNodeEvidence): Boolean {
                val nearestRoot = body.viewIdTrail.indexOfLast { normalizedId(it) == "message_root" }
                return nearestRoot >= 0 && body.path.take(nearestRoot) == root.path &&
                    body.path.size + 1 == body.viewIdTrail.size
            }
            val bodies = visibleFormalBodies.filter { body ->
                body in rowNodes && belongsToRoot(body) &&
                    MomoChatTextContainerPolicy.isBodyText(body.viewId, body.viewIdTrail)
            }
            val media = rowCandidate?.takeIf { parsed ->
                parsed.typeHint in setOf(ChatMessageType.IMAGE, ChatMessageType.VOICE, ChatMessageType.VIDEO) &&
                    rowNodes.count { node -> belongsToRoot(node) &&
                        MomoChatMessageTextEvidencePolicy.classifiedMediaBodyType(node.viewId, node.viewIdTrail) ==
                            parsed.typeHint } == 1
            }
            if (bodies.isNotEmpty() || media != null) {
                val resolved = bodies.singleOrNull()?.let { body ->
                    MomoChatMessageDirectionPolicy.resolveForBody(body.path, body.viewIdTrail, rowNodes)
                }
                val directionSources = listOfNotNull(
                    rowTarget?.explicitDirectionHint?.let { it to rowTarget.explicitDirectionEvidence },
                    rowCandidate?.takeUnless { it.isSystemMessage }?.let { parsed ->
                        parsed.explicitDirectionHint?.let { it to parsed.explicitDirectionEvidence }
                    },
                    resolved?.let { evidence -> evidence.direction?.let { it to evidence.evidence } }
                )
                val direction = directionSources.map { it.first }.distinct().singleOrNull()
                    ?.takeIf { directionSources.none { it.second == DirectionEvidence.AMBIGUOUS } }
                    ?: ChatMessageDirection.UNKNOWN
                val directionEvidence = if (direction == ChatMessageDirection.UNKNOWN) DirectionEvidence.AMBIGUOUS
                    else directionSources.first().second
                // A formal custom-drawn text container may hold a sticker. Until OCR supplies
                // evidence its content type remains UNKNOWN, not a fabricated text message.
                val type = rowCandidate?.typeHint?.takeUnless { it == ChatMessageType.SYSTEM }
                    ?: ChatMessageType.UNKNOWN
                return ChatMessageRowClassification(rowIndex, rowBounds, ChatMessageRowKind.CHAT_MESSAGE,
                    if (bodies.isNotEmpty()) ChatMessageRowReason.FORMAL_MESSAGE_BODY
                    else ChatMessageRowReason.CLASSIFIED_MEDIA_BODY,
                    type, direction, directionEvidence, MessageContentQuality.UNVERIFIED)
            }
        }
        // A possible real message with missing body or conflicting ownership is not auxiliary.
        // An already generated candidate/target without matching ownership also fails closed.
        if (candidate != null || ocrTarget != null || visibleFormalBodies.isNotEmpty() ||
            rowNodes.any { node ->
                val id = normalizedId(node.viewId)
                id in messageRowAnchorIds || id in messageContentContainerIds ||
                    id in setOf("message_iv_avatar_container", "message_layout_avatarcontainer") ||
                    isFormalTextContainer(id) ||
                    id in MomoChatMessageTextEvidencePolicy.classifiedMediaBodyIds()
            })
            return unknown(ChatMessageRowReason.UNRECOGNIZED_STRUCTURE)
        if (!hasCompleteRowHierarchy(rowNodes))
            return unknown(ChatMessageRowReason.INCOMPLETE_STRUCTURE)

        // Legacy auxiliary labels below are retained temporarily for diagnostic compatibility.
        // They are not prerequisites for excluding a complete non-message row.
        val timestamp = "message_tv_timestamp"
        val notice = "message_tv_noticemessage"
        val labelsOnly = rowNodes.all { node ->
            val id = normalizedId(node.viewId)
            if (id.isEmpty()) classEntry(node) in setOf("linearlayout", "relativelayout", "framelayout")
            else id in setOf(timestamp, notice) && classEntry(node) == "textview"
        }
        if (labelsOnly) {
            val notices = rowNodes.count { normalizedId(it.viewId) == notice }
            val timestamps = rowNodes.count { normalizedId(it.viewId) == timestamp }
            if (notices == 1 && timestamps <= 1)
                return result(ChatMessageRowKind.SYSTEM_NOTICE, ChatMessageRowReason.NOTICE_LAYOUT)
            if (notices == 0 && timestamps == 1)
                return result(ChatMessageRowKind.TIME_SEPARATOR, ChatMessageRowReason.TIMESTAMP_LAYOUT)
        }

        // M01-D: a feed inserted by the platform is not a user-shared chat card.
        // Require the observed notice + feed hierarchy and no competing message evidence.
        if (rowCandidate == null && rowTarget == null &&
            isObservedAuxiliaryFeedCard(rowNodes, timestamp, notice))
            return result(ChatMessageRowKind.SYSTEM_CARD, ChatMessageRowReason.SYSTEM_CARD_LAYOUT)

        // Device-observed auxiliary card hierarchy (page_026). A WebView or a label
        // alone is insufficient; require the dedicated container and both scoped markers.
        val cardContainers = rowNodes.filter { normalizedId(it.viewId) == "message_layout_messagecontainer" }
        val card = cardContainers.singleOrNull()
        if (card != null && classEntry(card) == "linearlayout") {
            val web = rowNodes.singleOrNull { normalizedId(it.viewId) == "mgs_show_web" &&
                classEntry(it) == "framelayout" && inside(it, card) }
            val game = rowNodes.any { normalizedId(it.viewId) == "game_content" &&
                classEntry(it) == "framelayout" && inside(it, card) }
            val outsideCardKnown = rowNodes.all { node ->
                node.path == card.path || inside(node, card) ||
                    (inside(card, node) && normalizedId(node.viewId).isEmpty() &&
                        classEntry(node) in setOf("linearlayout", "relativelayout", "framelayout")) ||
                    (normalizedId(node.viewId) == timestamp && classEntry(node) == "textview")
            }
            if (outsideCardKnown && web != null && game &&
                rowNodes.any { classEntry(it) == "webview" && inside(it, web) })
                return result(ChatMessageRowKind.SYSTEM_CARD, ChatMessageRowReason.SYSTEM_CARD_LAYOUT)
        }
        return result(ChatMessageRowKind.NON_MESSAGE, ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP)
    }

    /** A generic non-message decision requires a coherent, bounded observed row.
     * Missing parents, duplicate paths or inconsistent trails are observation failures,
     * not proof of absent message ownership. No auxiliary IDs/classes are enumerated here.
     */
    private fun hasCompleteRowHierarchy(nodes: List<MomoChatMessageLayoutNodeEvidence>): Boolean {
        val byPath = nodes.associateBy { it.path }
        if (byPath.size != nodes.size || emptyList<Int>() !in byPath) return false
        return nodes.all { node ->
            node.path.size + 1 == node.viewIdTrail.size &&
                node.viewIdTrail.indices.all { depth ->
                    byPath[node.path.take(depth)]?.let { ancestor ->
                        normalizedId(ancestor.viewId) == normalizedId(node.viewIdTrail[depth])
                    } == true
                }
        }
    }

    /** OCR can enrich only an already classified chat slot of the exact raw index/bounds.
     * It never changes ownership or upgrades unknown/system rows into messages.
     */
    fun mergeOcrClassifications(
        rows: List<ChatMessageRowClassification>,
        messages: List<ChatMessage>,
        targets: List<ChatMessageOcrTarget>,
        qualityByRowIndex: Map<Int, MessageContentQuality>
    ): List<ChatMessageRowClassification> = rows.map { row ->
        if (row.kind != ChatMessageRowKind.CHAT_MESSAGE) return@map row
        val target = targets.singleOrNull { it.isMessageTextTarget &&
            it.rowIndex == row.rowIndex && it.rowBounds == row.rowBounds } ?: return@map row
        val message = messages.singleOrNull { it.observationRowIndex == target.rowIndex &&
            it.bounds == target.rowBounds && it.type != ChatMessageType.SYSTEM }
        if (message == null) {
            return@map if (qualityByRowIndex[row.rowIndex] == MessageContentQuality.FAILED)
                row.copy(contentQuality = MessageContentQuality.FAILED) else row
        }
        val conflictingDirection = row.direction != null && row.direction != ChatMessageDirection.UNKNOWN &&
            message.direction != ChatMessageDirection.UNKNOWN && message.direction != row.direction
        row.copy(contentType = message.type,
            direction = if (conflictingDirection) ChatMessageDirection.UNKNOWN else message.direction,
            directionEvidence = if (conflictingDirection) DirectionEvidence.AMBIGUOUS else message.directionEvidence,
            contentQuality = message.contentQuality)
    }

    /**
     * Device-observed native auxiliary feed (page_009/010/012). Match the same-row
     * resource/class/parent structure, not text labels, card_view alone, or fixed coordinates.
     * An unrecognized branch or a message-body/row anchor must remain UNKNOWN.
     */
    private fun isObservedAuxiliaryFeedCard(
        nodes: List<MomoChatMessageLayoutNodeEvidence>,
        timestamp: String,
        notice: String
    ): Boolean {
        val byPath = nodes.associateBy { it.path }
        if (byPath.size != nodes.size) return false
        val row = byPath[emptyList()] ?: return false
        if (normalizedId(row.viewId).isNotEmpty() || classEntry(row) != "linearlayout") return false
        if (nodes.any { node ->
                node.path.size + 1 != node.viewIdTrail.size ||
                    node.viewIdTrail.indices.any { depth ->
                        val ancestor = byPath[node.path.take(depth)]
                        ancestor == null || normalizedId(ancestor.viewId) != normalizedId(node.viewIdTrail[depth])
                    }
            }) return false
        fun child(parent: MomoChatMessageLayoutNodeEvidence, id: String, clazz: String) =
            nodes.singleOrNull { it.path.size == parent.path.size + 1 &&
                it.path.dropLast(1) == parent.path &&
                normalizedId(it.viewId) == id && classEntry(it) == clazz }

        val time = child(row, timestamp, "textview") ?: return false
        val label = child(row, notice, "textview") ?: return false
        val container = child(row, "message_layout_messagecontainer", "linearlayout") ?: return false
        val group = child(container, "", "viewgroup") ?: return false
        val frame = child(group, "", "framelayout") ?: return false
        val feed = child(frame, "layout_parent", "linearlayout") ?: return false
        val content = child(feed, "view_content", "view") ?: return false
        val timeSite = child(feed, "feed_time_site_parent", "linearlayout") ?: return false
        val feedTime = child(timeSite, "feed_time_site", "textview") ?: return false
        val card = child(feed, "card_view", "framelayout") ?: return false
        val media = child(card, "", "relativelayout") ?: return false
        val pager = child(media, "img_pics", "viewpager") ?: return false
        val options = child(media, "option_layout", "linearlayout") ?: return false
        val comment = child(options, "layout_msg", "imageview") ?: return false
        val like = child(options, "layout_like", "imageview") ?: return false
        val required = setOf(row, time, label, container, group, frame, feed, content,
            timeSite, feedTime, card, media, pager, options, comment, like)
        // Only the observed decorative branches may supplement the required structure.
        // Reject unknown siblings even inside the card; this is not a generic feed allowlist.
        return nodes.all { node ->
            node in required || when (normalizedId(node.viewId)) {
                "svga_like" -> classEntry(node) == "imageview" && node.path.dropLast(1) == group.path
                "view_top_bg", "view_bottom_bg" ->
                    classEntry(node) == "view" && node.path.dropLast(1) == media.path
                "" -> classEntry(node) == "framelayout" && inside(node, pager)
                "bg_view" -> classEntry(node) == "view" && inside(node, pager)
                "imageview" -> classEntry(node) == "imageview" && inside(node, pager)
                else -> false
            }
        }
    }

    private fun classEntry(node: MomoChatMessageLayoutNodeEvidence): String =
        node.className.substringAfterLast('.').lowercase()

    private fun inside(node: MomoChatMessageLayoutNodeEvidence, parent: MomoChatMessageLayoutNodeEvidence): Boolean =
        node.path.size > parent.path.size && node.path.take(parent.path.size) == parent.path

    private fun normalizedId(rawId: String): String =
        rawId.substringAfterLast('/').substringAfterLast(':').lowercase()
}
