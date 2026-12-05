package com.freedom.features.accountbrowse

import com.freedom.features.accountbrowse.ports.ImageSequencePosition
import com.freedom.features.accountbrowse.ports.BrowseContentRequest
import com.freedom.features.accountbrowse.ports.BrowseContentEvidence
import com.freedom.features.accountbrowse.ports.ImageIndexReadResult
import com.freedom.features.accountbrowse.ports.ImageCommentOverlay
import kotlin.random.Random

/** Volatile cursor for one admitted image visit. No coordinates or pending command survive reset. */
data class ImagePagingProgress(
    val fingerprint: String,
    val plan: ImageBrowsePlan? = null,
    val confirmedSwipes: Int = 0,
    val awaitingVerification: Boolean = false,
    val deadlineAt: Long,
    val finished: Boolean = false,
    val stopAfterVerification: Boolean = false,
    val pendingActionId: String? = null
) {
    enum class Decision { WAIT, READY, VERIFIED, FINISH }

    fun observe(position: ImageSequencePosition?, now: Long): Decision {
        if (finished) return Decision.FINISH
        if (position == null) return if (now >= deadlineAt) Decision.FINISH else Decision.WAIT
        val selected = plan ?: return if (position.total == 1) Decision.FINISH else Decision.READY
        if (position.total != selected.startPosition.total || confirmedSwipes >= selected.swipeCount) {
            return Decision.FINISH
        }
        val delta = if (selected.direction == ImageSwipeDirection.LEFT) 1 else -1
        val current = selected.startPosition.current + delta * confirmedSwipes
        if (awaitingVerification) {
            if (position.current == current + delta) return Decision.VERIFIED
            if (position.current != current || now >= deadlineAt) return Decision.FINISH
            return Decision.WAIT
        }
        return if (position.current == current && now < deadlineAt) Decision.READY else Decision.FINISH
    }

    /** Recovery may renew only the original image visit's evidence deadline. It
     * cannot verify a swipe, restart an unknown command or bind a different window. */
    fun resumeVerificationAfterRecovery(
        verifiedFingerprint: String,
        nextDeadlineAt: Long
    ): ImagePagingProgress =
        if (finished || fingerprint != verifiedFingerprint) this
        else copy(deadlineAt = maxOf(deadlineAt, nextDeadlineAt))

    fun markVerified(nextDeadlineAt: Long): ImagePagingProgress {
        val selected = requireNotNull(plan)
        check(awaitingVerification && confirmedSwipes < selected.swipeCount)
        val count = confirmedSwipes + 1
        return copy(
            confirmedSwipes = count, awaitingVerification = false, pendingActionId = null,
            deadlineAt = nextDeadlineAt, finished = stopAfterVerification || count == selected.swipeCount
        )
    }
}


/** Reading time uses a monotonic clock. The action verifier separately owns its deadline. */
data class ImageReadingProgress(
    val fingerprint: String,
    val request: BrowseContentRequest?,
    val tier: ImageReadingTier,
    val wait: BrowseReadingWait = BrowseReadingWait(),
    val visitId: Long = request?.visitId ?: 0L,
    val comment: ImageCommentReadingProgress? = null,
    val runGeneration: Long? = request?.runGeneration
) {
    fun remainingAt(now: Long): Long = wait.remainingAt(now)

    fun readNext(now: Long, random: Random): ImageReadingProgress {
        val duration = random.nextLong(tier.minimumMs, tier.maximumMs + 1)
        return copy(wait = wait.start(now, duration))
    }

    fun suspend(now: Long): ImageReadingProgress =
        if (wait.suspendedMs != null) this else copy(wait = wait.suspend(now))

    fun resume(now: Long): ImageReadingProgress = copy(wait = wait.resume(now))
}

/** Owned by the original image visit; not a new task or a global popup permit. */
enum class ImageCommentReadingStage { OPENING, READING, DONE, ABANDONED }

data class ImageCommentReadingProgress(
    val request: BrowseContentRequest,
    val position: ImageSequencePosition,
    val openCommandId: String,
    val stage: ImageCommentReadingStage = ImageCommentReadingStage.OPENING,
    val dispatched: Boolean = false,
    val completed: Boolean = false,
    val deadlineAt: Long = 0L,
    val closedSamples: Int = 0
) {
    // A visit-bound authorization for the parent's normal BACK, not a separate sheet-close transaction.
    val returnCommandId: String get() = "accountbrowse-detail-comment-return-$openCommandId"
    val ownsReturn: Boolean get() = stage == ImageCommentReadingStage.DONE && dispatched && completed

    fun matches(content: BrowseContentEvidence.Image): Boolean {
        val index = content.index as? ImageIndexReadResult.Confirmed ?: return false
        return content.request == request && index.position == position &&
            index.targetWindow == request.window && index.pageFingerprint == request.fingerprint
    }

    fun sheetConfirmed(content: BrowseContentEvidence.Image): Boolean =
        matches(content) && content.overlay == ImageCommentOverlay.OPEN &&
            content.commentViewport?.isEmpty == false

    fun readingEvidence(content: BrowseContentEvidence.Image): BrowseContentEvidence.Detail? {
        if (!sheetConfirmed(content) ||
            (content.overlayVisibleCommentNodes <= 0 && !content.overlayEndVisible)) return null
        val viewport = content.commentViewport?.takeUnless { it.isEmpty } ?: return null
        val signature = content.overlayContentSignature?.takeIf { it.isNotBlank() } ?: return null
        return BrowseContentEvidence.Detail(
            request, viewport, 0, content.overlayVisibleCommentNodes, content.comments,
            content.overlayCanScroll && !content.overlayEndVisible, content.overlayEndVisible, signature
        )
    }
}

/** An immutable projection of the existing visit/command; it grants no operation rights. */
data class ImageCommentReadinessScope(
    val comment: ImageCommentReadingProgress,
    val scroll: BrowseContentEvidence.Detail? = null
) {
    fun accepts(content: BrowseContentEvidence.Image): Boolean {
        if (!comment.sheetConfirmed(content)) return false
        val expected = scroll ?: return true
        val current = comment.readingEvidence(content) ?: return false
        return current.request == expected.request && current.viewport == expected.viewport &&
            current.contentSignature == expected.contentSignature && current.canContinue
    }
}
