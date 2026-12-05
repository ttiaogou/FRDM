package com.freedom.features.accountbrowse

import com.freedom.features.accountbrowse.ports.ImageSequencePosition
import com.freedom.features.accountbrowse.ports.BrowseContentRequest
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
    val wait: BrowseReadingWait = BrowseReadingWait(45_000),
    val visitId: Long = request?.visitId ?: 0L
) {
    fun remainingAt(now: Long): Long =
        (wait.budgetMs - if (wait.suspendedMs == null) (now - wait.dueAt).coerceAtLeast(0) else 0)
            .coerceAtLeast(0)

    fun readNext(now: Long, random: Random): ImageReadingProgress {
        val available = if (wait.dueAt == 0L) wait.budgetMs else remainingAt(now)
        val duration = random.nextLong(tier.minimumMs, tier.maximumMs + 1)
        return copy(wait = wait.copy(budgetMs = available).start(now, duration))
    }

    fun suspend(now: Long): ImageReadingProgress =
        if (wait.suspendedMs != null) this
        else copy(wait = wait.copy(budgetMs = remainingAt(now)).suspend(now))

    fun resume(now: Long): ImageReadingProgress = copy(wait = wait.resume(now))
}
