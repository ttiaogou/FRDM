package com.freedom.adapters.accessibility.android

import com.freedom.features.accountbrowse.ports.PopupEvidence
import com.freedom.core.accessibility.api.ScreenRect

/** Stateless safe-popup action selection; the Feature-owned popup counters remain outside. */
internal class AccountBrowsePopupExecutor {
    sealed interface Decision {
        data object Critical : Decision
        data class Wait(val delayMs: Long) : Decision
        data object NoSafeAction : Decision
        data object AttemptsExhausted : Decision
        data class CoordinateTap(
            val preferredBounds: ScreenRect,
            val targetBounds: ScreenRect
        ) : Decision
    }

    fun decide(
        popup: PopupEvidence,
        nowEpochMs: Long,
        nextAttemptAtEpochMs: Long,
        actionAttempts: Int,
        maxAttempts: Int,
        minimumPollMs: Long
    ): Decision {
        if (popup.critical) return Decision.Critical
        if (nowEpochMs < nextAttemptAtEpochMs) {
            return Decision.Wait((nextAttemptAtEpochMs - nowEpochMs).coerceAtLeast(minimumPollMs))
        }
        if (!popup.hasSafePhysicalClose()) return Decision.NoSafeAction
        if (actionAttempts >= maxAttempts) return Decision.AttemptsExhausted
        return Decision.CoordinateTap(requireNotNull(popup.closeBounds), requireNotNull(popup.closeTargetBounds))
    }
}
