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
        ocrTarget: ChatMessageOcrTarget? = null,
        rowFullyVisible: Boolean = false,
        ocrFallbackBodies: List<MomoChatMessageLayoutNodeEvidence> = emptyList()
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
            val supplementalBodies = ocrFallbackBodies.filter { body ->
                body in rowNodes && belongsToRoot(body) &&
                    body.className.substringAfterLast('.').endsWith("textview", ignoreCase = true)
            }
            val media = rowCandidate?.takeIf { parsed ->
                parsed.typeHint in setOf(ChatMessageType.IMAGE, ChatMessageType.VOICE, ChatMessageType.VIDEO) &&
                    rowNodes.count { node -> belongsToRoot(node) &&
                        MomoChatMessageTextEvidencePolicy.classifiedMediaBodyType(node.viewId, node.viewIdTrail) ==
                            parsed.typeHint } == 1
            }
            if (bodies.isNotEmpty() || supplementalBodies.isNotEmpty() || media != null) {
                val bodyForDirection = bodies.singleOrNull() ?: supplementalBodies.singleOrNull()
                val resolved = bodyForDirection?.let { body ->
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
                    when {
                        bodies.isNotEmpty() -> ChatMessageRowReason.FORMAL_MESSAGE_BODY
                        supplementalBodies.isNotEmpty() -> ChatMessageRowReason.OCR_SUPPLEMENTAL_TEXT_BODY
                        else -> ChatMessageRowReason.CLASSIFIED_MEDIA_BODY
                    },
                    type, direction, directionEvidence, MessageContentQuality.UNVERIFIED)
            }
        }
        // An embedded presentation can reuse message chrome without owning a formal
        // chat payload. Require its independently observed renderer contract, not a
        // card subtype, label, avatar, or the mere absence of recognized text.
        if (candidate == null && ocrTarget == null && visibleFormalBodies.isEmpty() &&
            ocrFallbackBodies.isEmpty() && rowFullyVisible && root != null && hasCompleteRowHierarchy(rowNodes) &&
            hasExclusiveEmbeddedPresentation(root, rowNodes)
        ) return result(ChatMessageRowKind.NON_MESSAGE, ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP)

        // A possible real message with missing body or conflicting ownership is not auxiliary.
        // An already generated candidate/target without matching ownership also fails closed.
        if (candidate != null || ocrTarget != null || visibleFormalBodies.isNotEmpty() ||
            ocrFallbackBodies.isNotEmpty() || rowNodes.any { node ->
                val id = normalizedId(node.viewId)
                id in messageRowAnchorIds || id in messageContentContainerIds ||
                    id in setOf("message_iv_avatar_container", "message_layout_avatarcontainer") ||
                    isFormalTextContainer(id) ||
                    id in MomoChatMessageTextEvidencePolicy.classifiedMediaBodyIds()
            })
            return unknown(ChatMessageRowReason.UNRECOGNIZED_STRUCTURE)
        if (!hasCompleteRowHierarchy(rowNodes))
            return unknown(ChatMessageRowReason.INCOMPLETE_STRUCTURE)

        return result(ChatMessageRowKind.NON_MESSAGE, ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP)
    }

    /**
     * The platform's embedded presentation renderer uses the same outer chat chrome.
     * Recognize the renderer ownership, not what the web surface displays. A bare
     * WebView, unknown sibling payload, missing parent, or formal/media body is
     * not evidence of a presentation-only row.
     */
    private fun hasExclusiveEmbeddedPresentation(
        root: MomoChatMessageLayoutNodeEvidence,
        nodes: List<MomoChatMessageLayoutNodeEvidence>
    ): Boolean {
        if (root.path.isNotEmpty() || classEntry(root) != "relativelayout" ||
            nodes.any { node ->
                isFormalTextContainer(node.viewId) ||
                    normalizedId(node.viewId) in MomoChatMessageTextEvidencePolicy.classifiedMediaBodyIds()
            }
        ) return false
        val host = nodes.singleOrNull { normalizedId(it.viewId) == "mgs_show_web" &&
            classEntry(it) == "framelayout" } ?: return false
        val trail = host.viewIdTrail.map(::normalizedId)
        if (trail.size < 6 || trail.take(2) != listOf("message_root", "message_content_layout") ||
            trail[2] !in setOf("message_layout_leftcontainer", "message_layout_rightcontainer") ||
            trail[3] != "message_layout_messagecontainer" ||
            trail.takeLast(3) != listOf("rlroot", "root_relative_layout", "mgs_show_web")
        ) return false
        val rendererParent = host.path.dropLast(1)
        // Distinguish the observed display renderer from an arbitrary WebView or
        // a newly introduced message payload using a similar resource name.
        val rendererSiblings = nodes.filter { it.path.size == host.path.size &&
            it.path.dropLast(1) == rendererParent }
        if (rendererSiblings.none { normalizedId(it.viewId) == "im_bg_cover_root" && classEntry(it) == "framelayout" } ||
            rendererSiblings.none { normalizedId(it.viewId) == "rl_show_default" && classEntry(it) == "relativelayout" }
        ) return false
        if (nodes.none { node -> node.path.size > host.path.size &&
                node.path.take(host.path.size) == host.path && classEntry(node) == "webview" }) return false

        // Outside the host only the already observed layout chrome and the renderer's
        // cover/default presentation siblings are permitted. A second payload branch
        // is unresolved, even if it has no known text or media resource ID.
        for (depth in host.path.indices) {
            val parent = host.path.take(depth)
            val branch = host.path.take(depth + 1)
            val chrome = when (depth) {
                0 -> setOf("message_iv_avatar_container", "message_layout_avatarcontainer",
                    "message_layout_top_container", "message_end_view", "message_tv_timestamp", "message_layout_tail")
                1 -> setOf("message_status_view")
                2 -> setOf("message_layout_bubble_anim")
                host.path.lastIndex -> setOf("im_bg_cover_root", "rl_show_default")
                else -> emptySet()
            }
            if (nodes.any { node -> node.path.size == depth + 1 &&
                    node.path.take(depth) == parent && node.path != branch &&
                    normalizedId(node.viewId) !in chrome }) return false
        }
        return true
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

    private fun classEntry(node: MomoChatMessageLayoutNodeEvidence): String =
        node.className.substringAfterLast('.').lowercase()

    private fun normalizedId(rawId: String): String =
        rawId.substringAfterLast('/').substringAfterLast(':').lowercase()
}
