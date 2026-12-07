package com.freedom.adapters.social.momo.receivedgreetings

/** Existing greeting workflow timings and bounds, owned alongside their only consumer. */
internal object MomoReceivedGreetingsWorkflowSettings {
    const val RECEIVED_GREETINGS_ENTRY_VERIFY_TIMEOUT_MS = 4_000L
    const val RECEIVED_GREETINGS_ENTRY_RETRY_COOLDOWN_MS = 12_000L
    const val SAYHI_CARD_LIST_VERIFY_TIMEOUT_MS = 4_000L
    const val SAYHI_CARD_LIST_TAP_COOLDOWN_MS = 12_000L
    const val SAYHI_CARD_LIST_PRE_TAP_MAX_SNAPSHOT_AGE_MS = 750L
    const val SAYHI_ROW_PRE_TAP_MAX_SNAPSHOT_AGE_MS = 750L
    const val SAYHI_ROW_DETAIL_VERIFY_TIMEOUT_MS = 8_000L
    const val SAYHI_CLICK_EVENT_SETTLE_MS = 700L
    const val SAYHI_DETAIL_BACK_TIMEOUT_MS = 8_000L
    const val SAYHI_DETAIL_BACK_RECOVERY_TIMEOUT_MS = 8_000L
    const val SAYHI_PROFILE_ROW_RECOVERY_MAX_ATTEMPTS = 5
    const val MAX_SAYHI_PROCESSED_ROWS = 600
    const val MAX_SAYHI_ROW_RETRY_BACKOFF_STAGE = 4
    const val RECEIVED_GREETINGS_ENTRY_SEARCH_SCROLL_DURATION_MS = 520L
    const val RECEIVED_GREETINGS_PRE_TAP_MAX_SNAPSHOT_AGE_MS = 750L
    const val RECEIVED_GREETINGS_ENTRY_DIAGNOSTIC_INTERVAL_MS = 5_000L
}
