package com.freedom.adapters.social.momo.shared.profile

import com.freedom.core.accessibility.api.NodePath
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.query.NodeTreeIndex

/** A short-lived, geometry-bounded identity target resolved from one complete snapshot. */
internal data class MomoIdentityTapTarget(
    val path: NodePath,
    val targetBounds: ScreenRect,
    val preferredBounds: ScreenRect,
    val excludedBounds: List<ScreenRect> = emptyList()
)

/** Shared identity avatar locator; callers retain their own transaction and authorization. */
internal object MomoConversationAvatarTargetPolicy {
    fun resolveConversationAvatarTarget(index: NodeTreeIndex): MomoIdentityTapTarget? {
        val container = index.snapshot.nodes.lastOrNull { node ->
            node.visible && node.viewId.substringAfterLast('/') == "message_iv_avatar_container" &&
                !node.bounds.isEmpty && node.bounds.left < 180
        } ?: return null
        val image = index.descendantsOf(container.path, includeSelf = true).firstOrNull { node ->
            node.visible && node.viewId.substringAfterLast('/') == "message_iv_userphoto" && !node.bounds.isEmpty
        } ?: return null
        return MomoIdentityTapTarget(image.path, image.bounds, image.bounds)
    }
}
