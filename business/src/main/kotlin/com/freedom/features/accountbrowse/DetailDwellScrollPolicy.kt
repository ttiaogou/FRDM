package com.freedom.features.accountbrowse

import com.freedom.features.accountbrowse.ports.BrowseContentCount
import com.freedom.features.accountbrowse.ports.BrowseContentEvidence
import kotlin.math.ln1p

/**
 * Filters layout-driven RecyclerView scroll callbacks immediately after a detail page
 * has been confirmed. This is deliberately limited to the short startup grace period.
 */
internal object DetailDwellScrollPolicy {
    const val STARTUP_GRACE_PERIOD_MS = 2_000L

    fun shouldIgnore(
        isScrollEvent: Boolean,
        isDetailActivity: Boolean,
        isDetailDwell: Boolean,
        isRecyclerView: Boolean,
        elapsedSinceDwellStartMs: Long
    ): Boolean =
        isScrollEvent &&
            isDetailActivity &&
            isDetailDwell &&
            isRecyclerView &&
            elapsedSinceDwellStartMs in 0 until STARTUP_GRACE_PERIOD_MS
}

internal enum class DetailReadingTier(val minimumMs: Long, val maximumMs: Long, val swipeLimit: Int) {
    SIMPLE(2_000, 4_000, 1),
    MODERATE(4_000, 7_000, 2),
    RICH(6_000, 10_000, 3),
    VERY_RICH(8_000, 12_000, 4);

    companion object {
        fun from(evidence: BrowseContentEvidence.Detail?): DetailReadingTier {
            val score = evidence?.let {
                val comments = (it.commentCount as? BrowseContentCount.Known)?.value ?: 0
                it.bodyNodes.coerceIn(0, 120) + 0.6 * it.commentNodes.coerceIn(0, 120) +
                    5 * ln1p(comments.coerceAtMost(10_000).toDouble())
            } ?: 0.0
            return when {
                score < 40 -> SIMPLE
                score < 75 -> MODERATE
                score < 110 -> RICH
                else -> VERY_RICH
            }
        }
    }
}

/** The interval and its active budget are owned by the visit, including while suspended. */
data class BrowseReadingWait(
    val budgetMs: Long,
    val dueAt: Long = 0,
    val suspendedMs: Long? = null
) {
    fun start(now: Long, durationMs: Long): BrowseReadingWait {
        val charged = durationMs.coerceIn(0, budgetMs)
        return BrowseReadingWait(budgetMs - charged, now + charged)
    }

    fun suspend(now: Long): BrowseReadingWait =
        if (suspendedMs != null) this else copy(suspendedMs = (dueAt - now).coerceAtLeast(0))

    fun resume(now: Long): BrowseReadingWait =
        suspendedMs?.let { copy(dueAt = now + it, suspendedMs = null) } ?: this
}

data class DetailReadingProgress(
    val run: Long,
    val visit: Long,
    val fingerprint: String,
    val wait: BrowseReadingWait = BrowseReadingWait(30_000),
    val swipeLimit: Int? = null,
    val verifiedSwipes: Int = 0,
    val initialRetry: Boolean = false,
    val allowScroll: Boolean = false,
    val pending: PendingDetailScroll? = null,
    val deferredOnce: Boolean = false,
    val finished: Boolean = false
)

data class PendingDetailScroll(
    val requestId: String,
    val content: BrowseContentEvidence.Detail,
    val dispatchedAtUptime: Long? = null,
    val positionObserved: Boolean = false,
    val verifyBy: Long? = null,
    val mayVerify: Boolean = false,
    val stopAfterVerification: Boolean = false
)

sealed interface DetailReadingStep {
    data object Return : DetailReadingStep
    data class Wait(val delayMs: Long) : DetailReadingStep
    data class Scroll(val content: BrowseContentEvidence.Detail) : DetailReadingStep
}
