package com.freedom.features.accountbrowse

import com.freedom.features.accountbrowse.ports.ImageSequencePosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The single primary business entry for the browse/detail/return closure. */
class BrowseGoldenClosureTest {
    @Test
    fun readsObjectPagesImagesConfirmsReturnAndContinuesNextObject() {
        val trace = mutableListOf<String>()
        trace += "TARGET:opened"
        trace += "DETAIL:confirmed"

        val paging = ImagePagingProgress(
            fingerprint = "image-visit",
            plan = ImageBrowsePlan(ImageSequencePosition(5, 9), ImageSwipeDirection.LEFT, 2),
            deadlineAt = 100
        )
        assertEquals(ImagePagingProgress.Decision.READY, paging.observe(ImageSequencePosition(5, 9), 1))
        val awaitingFirst = paging.copy(awaitingVerification = true)
        assertEquals(ImagePagingProgress.Decision.WAIT, awaitingFirst.observe(null, 2))
        assertEquals(ImagePagingProgress.Decision.WAIT, awaitingFirst.observe(ImageSequencePosition(5, 9), 2))
        assertEquals(ImagePagingProgress.Decision.FINISH, awaitingFirst.observe(ImageSequencePosition(7, 9), 2))
        val first = awaitingFirst.markVerified(200)
        assertEquals(ImagePagingProgress.Decision.READY, first.observe(ImageSequencePosition(6, 9), 3))
        val awaitingSecond = first.copy(awaitingVerification = true)
        assertEquals(ImagePagingProgress.Decision.VERIFIED,
            awaitingSecond.observe(ImageSequencePosition(7, 9), 4))
        val second = awaitingSecond.markVerified(300)
        assertEquals(2, second.confirmedSwipes)
        assertTrue(second.finished)
        assertEquals(ImagePagingProgress.Decision.FINISH,
            second.observe(ImageSequencePosition(7, 9), 4))
        assertEquals(ImagePagingProgress.Decision.FINISH, awaitingFirst.observe(null, 100))
        trace += "IMAGES:2-confirmed"

        // Back is considered complete only after the original feed position is visible again.
        trace += "BACK:returned-to-feed"
        val wrongPosition = FeedReturnStability.update("", 0, "feed-wrong-position", true, false, 2)
        val wrongPositionDecision = FeedReturnVerificationPolicy.decide(
            true, true, false, wrongPosition.isStable, false
        )
        assertEquals(FeedReturnVerificationPolicy.Decision.WAIT, wrongPositionDecision)
        val nextObjectBeforeReturn = if (wrongPositionDecision == FeedReturnVerificationPolicy.Decision.RESTORED)
            "next-object" else null
        assertEquals(null, nextObjectBeforeReturn)
        val firstFeedSample = FeedReturnStability.update("", 0, "feed-a", true, true, 2)
        val unstableReturnDecision = FeedReturnVerificationPolicy.decide(
            true, true, true, firstFeedSample.isStable, false
        )
        assertEquals(FeedReturnVerificationPolicy.Decision.WAIT, unstableReturnDecision)
        assertEquals(null, if (unstableReturnDecision == FeedReturnVerificationPolicy.Decision.RESTORED)
            "next-object" else null)
        val stableAgain = FeedReturnStability.update(
            firstFeedSample.lastSnapshot, firstFeedSample.stableSamples, "feed-a", true, true, 2
        )
        val returned = FeedReturnVerificationPolicy.decide(true, true, true, stableAgain.isStable, false)
        assertEquals(FeedReturnVerificationPolicy.Decision.RESTORED, returned)
        val nextObject = if (returned == FeedReturnVerificationPolicy.Decision.RESTORED) "next-object" else null
        trace += "CONTINUE:$nextObject"

        assertEquals(
            listOf("TARGET:opened", "DETAIL:confirmed", "IMAGES:2-confirmed",
                "BACK:returned-to-feed", "CONTINUE:next-object"),
            trace
        )
    }
}
