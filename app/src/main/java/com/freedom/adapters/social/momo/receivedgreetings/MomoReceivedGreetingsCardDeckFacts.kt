package com.freedom.adapters.social.momo.receivedgreetings

import com.freedom.adapters.social.momo.MomoSayHiPageContract
import com.freedom.adapters.social.momo.shared.popup.MomoPopupCandidatePolicy

internal object MomoReceivedGreetingsCardDeckFacts {
    internal const val STACK_VIEW_ID = "com.immomo.momo:id/slideStackView"
    private val expectedViewIds = setOf(
        STACK_VIEW_ID,
        "com.immomo.momo:id/slide_card_container",
        "com.immomo.momo:id/slidecard_layout",
        "com.immomo.momo:id/rv_card_content",
        "com.immomo.momo:id/slide_like_container",
        "com.immomo.momo:id/slide_dislike_container",
        "com.immomo.momo:id/top_bar_container",
        "com.immomo.momo:id/ai_reply_section",
        "com.immomo.momo:id/svga_like_bg"
    )

    fun classify(activityClass: String?, inherited: Boolean, viewId: String): MomoPopupCandidatePolicy.ExpectedContentFacts {
        val inside = activityClass == MomoSayHiPageContract.CARD_ACTIVITY && (inherited || viewId == STACK_VIEW_ID)
        return MomoPopupCandidatePolicy.ExpectedContentFacts(
            insideExpectedContent = inside,
            knownExpectedStructure = inside && viewId in expectedViewIds
        )
    }
}
