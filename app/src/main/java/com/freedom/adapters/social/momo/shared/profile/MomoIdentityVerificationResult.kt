package com.freedom.adapters.social.momo.shared.profile

import com.freedom.features.conversation.domain.contact.ContactIdentityConfidence
import com.freedom.features.conversation.domain.contact.ContactRowIdentity

/** Adapter-level outcome; deliberately does not change the shared confidence model. */
internal enum class MomoIdentityVerificationResult {
    IDENTITY_VERIFIED,
    IDENTITY_RETRYABLE,
    IDENTITY_CONFLICT,
    IDENTITY_USER_STOPPED
}

internal fun MomoIdentityVerificationResult.isTerminalFailure(): Boolean =
    this == MomoIdentityVerificationResult.IDENTITY_CONFLICT ||
        this == MomoIdentityVerificationResult.IDENTITY_USER_STOPPED

internal fun classifyMomoIdentityVerification(
    confidence: ContactIdentityConfidence?,
    contactId: String?,
    explicitIdentityConflict: Boolean = false,
    userStopped: Boolean = false
): MomoIdentityVerificationResult = when {
    userStopped -> MomoIdentityVerificationResult.IDENTITY_USER_STOPPED
    explicitIdentityConflict -> MomoIdentityVerificationResult.IDENTITY_CONFLICT
    confidence == ContactIdentityConfidence.PLATFORM_ID_VERIFIED && !contactId.isNullOrBlank() ->
        MomoIdentityVerificationResult.IDENTITY_VERIFIED
    else -> MomoIdentityVerificationResult.IDENTITY_RETRYABLE
}

/** Classify a complete final profile read separately from navigation proof. */
internal fun classifyMomoProfileIdentity(
    readout: MomoPlatformIdentityReadout,
    resolved: ContactRowIdentity?
): MomoIdentityVerificationResult = classifyMomoIdentityVerification(
    confidence = resolved?.confidence?.takeIf {
        readout.status == MomoPlatformIdentityStatus.CONFIRMED && !readout.value.isNullOrBlank()
    },
    contactId = resolved?.contactId,
    explicitIdentityConflict = readout.status == MomoPlatformIdentityStatus.AMBIGUOUS &&
        readout.candidateCount > 1
)
