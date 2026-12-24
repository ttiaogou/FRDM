package com.freedom.application.gesture

import com.freedom.core.accessibility.gesture.GestureIntentRequest

/**
 * Runtime-only request token. Its constructor is private and the issuance hook is internal to
 * :gesture-runtime; production issuance is owned by GesturePolicyValidator after raw input checks.
 */
internal class ValidatedGestureRequest private constructor(
    val request: GestureIntentRequest
) {
    internal companion object {
        /** Call only after GesturePolicyValidator.validateRequestFields has succeeded. */
        internal fun issueAfterValidation(request: GestureIntentRequest): ValidatedGestureRequest = ValidatedGestureRequest(request)
    }
}

internal sealed interface GestureRequestValidationResult {
    data class Accepted(
        val request: ValidatedGestureRequest
    ) : GestureRequestValidationResult

    data class Rejected(
        val reason: String
    ) : GestureRequestValidationResult
}

