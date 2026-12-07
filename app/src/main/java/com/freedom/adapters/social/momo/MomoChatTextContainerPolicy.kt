package com.freedom.adapters.social.momo

import com.freedom.adapters.social.momo.shared.read.MomoChatMessageDirectionPolicy
import com.freedom.adapters.social.momo.shared.read.MomoChatMessageLayoutNodeEvidence
import com.freedom.adapters.social.momo.shared.read.MomoChatMessageTextEvidencePolicy
import com.freedom.adapters.social.momo.shared.read.MomoChatTextEvidence

import com.freedom.core.accessibility.api.ScreenRect

/** 正文的正向准入：只依赖正式文本容器与其所属消息层级，不识别或枚举卡片。 */
internal object MomoChatTextContainerPolicy {
    fun isBodyText(viewId: String, viewIdTrail: List<String>): Boolean {
        val ids = viewIdTrail.map(::entryName)
        val root = ids.indexOfLast { it == "message_root" }
        if (root < 0) return false
        val scoped = ids.drop(root + 1)
        if ("message_content_layout" !in scoped) return false
        return MomoChatRowCandidatePolicy.isFormalTextContainer(viewId) ||
            scoped.any(MomoChatRowCandidatePolicy::isFormalTextContainer)
    }

    fun selectBody(evidence: List<MomoChatTextEvidence>, listBounds: ScreenRect): MomoChatTextEvidence? =
        evidence.asSequence()
            .filter { isBodyText(it.viewId, it.viewIdTrail) }
            .distinctBy { it.value to it.bounds }
            .maxWithOrNull(compareBy<MomoChatTextEvidence> {
                MomoChatMessageTextEvidencePolicy.textScore(it, listBounds)
            }.thenBy { it.value.length })

    /** Missing resource-ID fallback: one non-interactive TextView at the end of the
     * established message payload branch. An arbitrary title/button or sibling payload
     * is not evidence of a chat message. No card IDs or wording are required.
     */
    fun isSupplementalBody(
        body: MomoChatMessageLayoutNodeEvidence,
        nodes: List<MomoChatMessageLayoutNodeEvidence>
    ): Boolean {
        if (body !in nodes || body.clickable || body.editable || body.childCount != 0 ||
            !body.className.substringAfterLast('.').equals("TextView", ignoreCase = true) ||
            MomoChatRowCandidatePolicy.isIgnoredUiTextViewId(body.viewId) ||
            isBodyText(body.viewId, body.viewIdTrail) || body.path.size + 1 != body.viewIdTrail.size
        ) return false
        val ids = body.viewIdTrail.map(::entryName)
        val root = ids.indexOfLast { it == "message_root" }
        if (root < 0 || nodes.count { entryName(it.viewId) == "message_root" } != 1) return false
        val scoped = ids.drop(root + 1)
        if (scoped.size < 4 || scoped[0] != "message_content_layout" ||
            scoped[1] !in setOf("message_layout_leftcontainer", "message_layout_rightcontainer") ||
            scoped[2] != "message_layout_messagecontainer" ||
            scoped.drop(3).dropLast(1).any { it.isNotEmpty() }
        ) return false
        val byPath = nodes.associateBy { it.path }
        if (byPath.size != nodes.size) return false
        val containerPath = body.path.take(root + 3)
        val container = byPath[containerPath] ?: return false
        if (container.childCount != 1 || entryName(container.viewId) != "message_layout_messagecontainer") return false
        // All visible descendants of the payload container must form the same single chain.
        if (nodes.any { it.path.size > containerPath.size &&
                it.path.take(containerPath.size) == containerPath &&
                it.path != body.path.take(it.path.size) }) return false
        for (depth in containerPath.size + 1 until body.path.size) {
            val wrapper = byPath[body.path.take(depth)] ?: return false
            if (wrapper.clickable || wrapper.editable || wrapper.childCount != 1 ||
                wrapper.className.substringAfterLast('.').lowercase() !in
                    setOf("linearlayout", "relativelayout", "framelayout")) return false
        }
        val direction = MomoChatMessageDirectionPolicy.resolveForBody(body.path, body.viewIdTrail, nodes)
        return direction.evidence == com.freedom.features.aireply.domain.message.DirectionEvidence.LAYOUT_ID_AND_HIERARCHY &&
            direction.direction != null &&
            direction.direction != com.freedom.features.aireply.domain.message.ChatMessageDirection.UNKNOWN
    }

    private fun entryName(id: String): String = id.substringAfterLast('/').substringAfterLast(':').lowercase()
}
