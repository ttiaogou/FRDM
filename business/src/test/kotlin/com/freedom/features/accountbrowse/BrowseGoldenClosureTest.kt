package com.freedom.features.accountbrowse

import com.freedom.features.accountbrowse.ports.ImageSequencePosition
import org.junit.Assert.assertEquals
import org.junit.Test

/** The single primary business entry for the browse/detail/return closure. */
class BrowseGoldenClosureTest {
    @Test
    fun readsObjectPagesImagesConfirmsReturnAndContinuesNextObject() {
        val machine = AccountBrowseStateMachine()
        val trace = mutableListOf<String>()
        machine.transitionTo(AccountBrowsePhase.WAIT_FOR_CARD_OPEN)
        trace += "READ:${machine.phase}"
        machine.transitionTo(AccountBrowsePhase.WAIT_FOR_DETAIL_LOAD)
        trace += "DETAIL:${machine.phase}"

        val paging = ImagePagingProgress(
            fingerprint = "image-visit",
            plan = ImageBrowsePlan(ImageSequencePosition(5, 9), ImageSwipeDirection.LEFT, 2),
            deadlineAt = 100
        )
        val first = paging.copy(awaitingVerification = true).markVerified(200)
        val second = first.copy(awaitingVerification = true).markVerified(300)
        trace += "PAGES:${second.confirmedSwipes}:${second.finished}"

        machine.transitionTo(AccountBrowsePhase.WAIT_FOR_LIST_RETURN)
        trace += "RETURN:${machine.phase}"
        val stable = FeedReturnStability.update("", 0, "feed-a", true, true, 2)
        val stableAgain = FeedReturnStability.update(
            stable.lastSnapshot, stable.stableSamples, "feed-a", true, true, 2
        )
        trace += "CONTINUE:${FeedReturnVerificationPolicy.decide(true, true, true, stableAgain.isStable, false)}"
        machine.transitionTo(AccountBrowsePhase.WAIT_FOR_CARD_OPEN)
        trace += "NEXT:${machine.phase}"

        assertEquals(
            listOf("READ:WAIT_FOR_CARD_OPEN", "DETAIL:WAIT_FOR_DETAIL_LOAD", "PAGES:2:true",
                "RETURN:WAIT_FOR_LIST_RETURN", "CONTINUE:RESTORED", "NEXT:WAIT_FOR_CARD_OPEN"),
            trace
        )
    }
}
