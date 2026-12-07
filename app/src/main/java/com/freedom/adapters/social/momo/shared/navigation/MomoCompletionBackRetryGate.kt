package com.freedom.adapters.social.momo.shared.navigation

import com.freedom.adapters.social.momo.shared.navigation.MomoReturnStabilityConfirmationPolicy

/** A submitted BACK cannot be replayed until its settle interval and fresh source proof pass. */
internal class MomoCompletionBackRetryGate(private val timeoutMs: Long) {
    private val confirmation = MomoReturnStabilityConfirmationPolicy()
    private var submittedAtMs: Long? = null

    init { require(timeoutMs > 0L) }

    @Synchronized
    fun onSubmitted(nowMs: Long) {
        submittedAtMs = nowMs
        confirmation.reset()
    }

    @Synchronized
    fun mayRetry(sourceKey: String?, nowMs: Long): Boolean {
        val submitted = submittedAtMs ?: return false
        if (nowMs - submitted < timeoutMs || sourceKey.isNullOrBlank()) {
            confirmation.reset()
            return false
        }
        return confirmation.observe(sourceKey, nowMs)
    }

    /**
     * A profile return may advance from a positively disappeared dialog to its verified
     * profile. Replays (including a new bounded round) must prove the original source
     * window and earn the same settle interval and two fresh samples as completion BACK.
     * The caller independently performs all window, overlay and operation safety checks.
     */
    @Synchronized
    fun maySubmitProfileBack(
        sourceKey: String?,
        nowMs: Long,
        acceptedAttempts: Int,
        maxAttempts: Int,
        sameSourceWindow: Boolean,
        forwardFromDialog: Boolean
    ): Boolean {
        require(maxAttempts > 0 && acceptedAttempts in 0..maxAttempts)
        if (sourceKey.isNullOrBlank()) {
            confirmation.reset()
            return false
        }
        if (acceptedAttempts == 0) return submittedAtMs == null
        if (forwardFromDialog && acceptedAttempts < maxAttempts) return true
        if (!sameSourceWindow && !forwardFromDialog) {
            confirmation.reset()
            return false
        }
        return mayRetry(sourceKey, nowMs)
    }

    @Synchronized
    fun invalidateSamples() = confirmation.reset()

    @Synchronized
    fun reset() {
        submittedAtMs = null
        confirmation.reset()
    }
}
