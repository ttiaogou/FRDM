package com.freedom.adapters.social.momo.shared

/** Platform-level scroll dimensions, navigation scan bounds and existing gesture timings shared by Momo adapter workflows. */
internal object MomoSocialAdapterSettings {
    const val MIN_SAFE_SESSION_SWIPE_WIDTH_PX = 240
    const val MIN_SAFE_SESSION_SWIPE_HEIGHT_PX = 240
    const val GESTURE_TERMINAL_TIMEOUT_MS = 12_000L
    const val NAVIGATION_TAP_DURATION_MS = 90L
    const val NAVIGATION_EVIDENCE_MAX_NODES = 1_200
    const val MAX_NAVIGATION_EVIDENCE_LOG_ITEMS = 8
}
