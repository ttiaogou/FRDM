package com.freedom.adapters.social.momo

import com.freedom.core.accessibility.gesture.GestureExecutionResult
import com.freedom.core.accessibility.gesture.GestureExecutionStatus

/** Pure state reconciliation for the existing private interception child. */
internal object MomoInterceptionRecoveryPolicy {
    enum class Page {
        ORIGINAL_CHAT, SETTINGS_OFF, SETTINGS_ON, POPUP_OFF, POPUP_ON,
        SETTINGS_IDENTITY_UNCONFIRMED, SETTINGS_STATE_UNKNOWN,
        POPUP_SOURCE_UNCONFIRMED, POPUP_STATE_UNKNOWN, UNKNOWN
    }
    enum class Action { OPEN_SETTINGS, OPEN_CONTROL, ENABLE, DISMISS, BACK, COMPLETE, WAIT }
    data class Decision(val action: Action, val verifiedOn: Boolean)

    // The coordinator's page-transition pre-dispatch/queued cancellation receipt has
    // this exact shape. After platform submission its terminal reason instead includes
    // cancellation_requested/platform_result, and remains UNKNOWN. Do not infer
    // non-dispatch from a missing onDispatched callback or a generic CANCELLED status.
    private val pageTransitionBeforeDispatch = Regex(
        "accessibility_window_or_activity_transition;(?:queued_command_invalidated;)?submittedPageGeneration=[0-9]+;currentPageGeneration=[0-9]+"
    )

    fun admissionStatus(result: GestureExecutionResult): GestureExecutionStatus =
        if (result.status == GestureExecutionStatus.CANCELLED &&
            pageTransitionBeforeDispatch.matches(result.reason)) GestureExecutionStatus.DEFERRED
        else result.status

    /** The caller must first prove that the unique, visible status node exists. */
    fun settingsChecked(text: String): Boolean? = when (text.trim()) {
        "已开启" -> true
        "" -> false
        else -> null
    }

    fun reconcile(page: Page, verifiedOn: Boolean): Decision = when (page) {
        Page.ORIGINAL_CHAT -> Decision(if (verifiedOn) Action.COMPLETE else Action.OPEN_SETTINGS, verifiedOn)
        Page.SETTINGS_OFF -> Decision(Action.OPEN_CONTROL, false)
        Page.SETTINGS_ON -> Decision(Action.BACK, true)
        Page.POPUP_OFF -> Decision(Action.ENABLE, false)
        Page.POPUP_ON -> Decision(Action.DISMISS, true)
        // A confirmed row can open the popup even without a status label. After a
        // positive switch read, a missing status label does not invalidate that proof.
        Page.SETTINGS_STATE_UNKNOWN -> Decision(if (verifiedOn) Action.BACK else Action.OPEN_CONTROL, verifiedOn)
        Page.SETTINGS_IDENTITY_UNCONFIRMED,
        Page.POPUP_SOURCE_UNCONFIRMED, Page.POPUP_STATE_UNKNOWN,
        Page.UNKNOWN -> Decision(Action.WAIT, verifiedOn)
    }
}
