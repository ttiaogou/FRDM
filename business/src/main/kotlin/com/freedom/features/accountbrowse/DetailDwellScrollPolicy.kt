package com.freedom.features.accountbrowse

import com.freedom.features.accountbrowse.ports.BrowseContentCount
import com.freedom.features.accountbrowse.ports.BrowseContentEvidence
import com.freedom.features.accountbrowse.ports.BrowsePageKind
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

internal enum class DetailReadingTier(val minimumMs: Long, val maximumMs: Long) {
    SIMPLE(2_000, 4_000),
    MODERATE(4_000, 7_000),
    RICH(6_000, 10_000),
    VERY_RICH(8_000, 12_000);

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

/** A per-screen reading interval, not a limit on total visit duration. */
data class BrowseReadingWait(
    val dueAt: Long = 0,
    val suspendedMs: Long? = null
) {
    fun start(now: Long, durationMs: Long): BrowseReadingWait =
        BrowseReadingWait(now + durationMs.coerceAtLeast(0))

    fun remainingAt(now: Long): Long = suspendedMs ?: (dueAt - now).coerceAtLeast(0)

    fun suspend(now: Long): BrowseReadingWait =
        if (suspendedMs != null) this else copy(suspendedMs = (dueAt - now).coerceAtLeast(0))

    fun resume(now: Long): BrowseReadingWait =
        suspendedMs?.let { copy(dueAt = now + it, suspendedMs = null) } ?: this
}

data class DetailReadingProgress(
    val run: Long,
    val visit: Long,
    val fingerprint: String,
    val wait: BrowseReadingWait = BrowseReadingWait(),
    val hasReadScreen: Boolean = false,
    val verifiedSwipes: Int = 0,
    val noProgressProbes: Int = 0,
    val initialRetry: Boolean = false,
    val allowScroll: Boolean = false,
    val pending: PendingDetailScroll? = null,
    val deferredOnce: Boolean = false,
    val finished: Boolean = false,
    val stopReason: String? = null,
    val pageKind: BrowsePageKind = BrowsePageKind.DETAIL
)

data class PendingDetailScroll(
    val requestId: String,
    val content: BrowseContentEvidence.Detail,
    val dispatchedAtUptime: Long? = null,
    val positionObserved: Boolean = false,
    val verifyBy: Long? = null,
    val mayVerify: Boolean = false,
    val stopAfterVerification: Boolean = false,
    val unchangedSamples: Int = 0
)

sealed interface DetailReadingStep {
    data object Return : DetailReadingStep
    data class Wait(val delayMs: Long) : DetailReadingStep
    data class Scroll(val content: BrowseContentEvidence.Detail) : DetailReadingStep
}
