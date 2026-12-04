package com.freedom.adapters.social.momo

/** Snapshot-local structural anchors for the primary and alternate dynamic-detail paths. */
internal data class MomoDynamicDetailFingerprintSignals(
    val packageMatches: Boolean,
    val snapshotComplete: Boolean,
    val authorAvatarEntry: Boolean,
    val followAction: Boolean,
    val overflowAction: Boolean,
    val mainContentList: Boolean,
    val fixedBottomCommentAction: Boolean,
    /** Avatar, Follow and overflow must all belong to the same compact top header shell. */
    val headerControlsShareShell: Boolean,
    /** The fixed comment launcher must be a sibling/overlay outside the dynamic-content RecyclerView. */
    val commentActionOutsideContentList: Boolean,
    /** Independent of the floating comment launcher and its screen position. */
    val alternateAuthorHeaderAndContentShell: Boolean = false
)

/** Structural video evidence; no Activity-only, media payload or playback-state identification. */
internal data class MomoVideoViewerFingerprintSignals(
    val packageMatches: Boolean,
    val snapshotComplete: Boolean,
    val videoActivityMatches: Boolean,
    val conflictingHome: Boolean,
    val fullScreenMedia: Boolean,
    val pairedTopTabs: Boolean,
    val topPublishEntry: Boolean
)

/** Ordered alternatives within each page kind. Payload and comment contents are not identity. */
internal object MomoDynamicDetailFingerprintPolicy {
    fun matchedPath(signals: MomoDynamicDetailFingerprintSignals): String? {
        if (!signals.packageMatches || !signals.snapshotComplete) return null
        val complete = signals.authorAvatarEntry &&
            signals.followAction &&
            signals.overflowAction &&
            signals.fixedBottomCommentAction &&
            signals.mainContentList &&
            signals.headerControlsShareShell &&
            signals.commentActionOutsideContentList
        return MomoAlternativeFingerprintPolicy.firstMatch(listOf(
            MomoFingerprintPath("AUTHOR_HEADER_TRIO_AND_FIXED_BOTTOM_COMMENT", listOf(complete)),
            MomoFingerprintPath("BACK_AUTHOR_HEADER_AND_SIBLING_CONTENT_LIST",
                listOf(signals.alternateAuthorHeaderAndContentShell, signals.mainContentList))
        ))
    }

    fun isConfirmed(signals: MomoDynamicDetailFingerprintSignals): Boolean =
        matchedPath(signals) != null

    fun videoMatchedPath(signals: MomoVideoViewerFingerprintSignals): String? {
        if (!signals.packageMatches || !signals.snapshotComplete ||
            !signals.videoActivityMatches || signals.conflictingHome) return null
        return MomoAlternativeFingerprintPolicy.firstMatch(listOf(
            MomoFingerprintPath("FULL_SCREEN_MEDIA_AND_PAIRED_TOP_TABS",
                listOf(signals.fullScreenMedia, signals.pairedTopTabs)),
            MomoFingerprintPath("FULL_SCREEN_MEDIA_AND_TOP_PUBLISH_ENTRY",
                listOf(signals.fullScreenMedia, signals.topPublishEntry))
        ))
    }
}
