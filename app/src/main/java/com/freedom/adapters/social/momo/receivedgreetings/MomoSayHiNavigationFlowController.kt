package com.freedom.adapters.social.momo.receivedgreetings

/**
 * Owns the navigation checkpoint between the received-greetings entry, its foreground profile
 * card, and the actual received-greetings message list. A list Activity seen before the card's
 * explicit "列表" control is tapped is only an intermediate Activity and must not be scanned.
 */
/** Result of observing the received-greetings entry candidate. */
internal enum class EntryTargetStabilityResult {
    STABLE,
    WAITING_FOR_STABLE_SAMPLE,
    NOT_LOCATING_ENTRY
}

internal enum class MomoSayHiNavigationPhase {
    IDLE,
    LOCATING_ENTRY,
    WAITING_FOR_PROFILE_CARD,
    STABILIZING_PROFILE_CARD,
    WAITING_FOR_RECEIVED_LIST,
    STABILIZING_MANUAL_RECEIVED_LIST,
    RECEIVED_LIST_CONFIRMED
}

internal class MomoSayHiNavigationFlowController(
    private val requiredStableSamples: Int = 2,
    private val minimumStableSampleIntervalMs: Long = 250L
) {
    var phase: MomoSayHiNavigationPhase = MomoSayHiNavigationPhase.IDLE
        private set

    private var stableWindowKey: String = ""
    private var stableTargetSignature: String = ""
    private var stableSampleCount: Int = 0
    private var lastStableSampleAtMs: Long = 0L
    private var entryRequestId: String? = null
    private var cardListRequest: Triple<String, String, String>? = null

    @Volatile var receivedGreetingsEntryTapPending: Boolean = false
    /** Scoped to one read-only probe; it enables manual-list stability, never navigation. */
    @Volatile var manualReceivedGreetingsArrivalProbeActive: Boolean = false
    @Volatile var sayHiCardListTapPending: Boolean = false
    @Volatile var receivedGreetingsEntryTapAtMs: Long = 0L
    @Volatile var sayHiCardListTapAtMs: Long = 0L
    @Volatile var lastSayHiCardListTapAtMs: Long = 0L
    @Volatile var lastReceivedGreetingsEntryTapAtMs: Long = 0L
    @Volatile var lastReceivedGreetingsEntryDiagnostic: String = ""
    @Volatile var lastReceivedGreetingsEntryDiagnosticAtMs: Long = 0L
    @Volatile var lastReceivedGreetingsNavigationWaitActivityClass: String = ""

    /** Run-local entry/card evidence; independent of the existing phase reset. */
    fun resetEntryNavigationRuntime() {
        receivedGreetingsEntryTapPending = false
        manualReceivedGreetingsArrivalProbeActive = false
        cardListRequest = null
        sayHiCardListTapPending = false
        receivedGreetingsEntryTapAtMs = 0L
        sayHiCardListTapAtMs = 0L
        lastSayHiCardListTapAtMs = 0L
        lastReceivedGreetingsEntryTapAtMs = 0L
        lastReceivedGreetingsEntryDiagnostic = ""
        lastReceivedGreetingsEntryDiagnosticAtMs = 0L
        lastReceivedGreetingsNavigationWaitActivityClass = ""
    }

    init {
        require(requiredStableSamples >= 2)
        require(minimumStableSampleIntervalMs >= 0L)
    }

    /** The navigation intent survives transient evidence and individual tap failures. */
    @Synchronized
    fun beginEntrySearch(preserveDispatchedCooldown: Boolean = false) {
        clearStableEvidence()
        entryRequestId = null
        cardListRequest = null
        receivedGreetingsEntryTapPending = false
        receivedGreetingsEntryTapAtMs = 0L
        if (!preserveDispatchedCooldown) lastReceivedGreetingsEntryTapAtMs = 0L
        phase = MomoSayHiNavigationPhase.LOCATING_ENTRY
    }

    @Synchronized
    fun isEntryNavigationPending(): Boolean =
        phase == MomoSayHiNavigationPhase.LOCATING_ENTRY ||
            phase == MomoSayHiNavigationPhase.WAITING_FOR_PROFILE_CARD

    @Synchronized
    fun observeStableEntryTarget(
        windowKey: String,
        signature: String,
        capturedAtMs: Long
    ): EntryTargetStabilityResult {
        if (phase != MomoSayHiNavigationPhase.LOCATING_ENTRY) {
            return EntryTargetStabilityResult.NOT_LOCATING_ENTRY
        }
        return if (recordStableSample(windowKey, signature, capturedAtMs)) {
            EntryTargetStabilityResult.STABLE
        } else {
            EntryTargetStabilityResult.WAITING_FOR_STABLE_SAMPLE
        }
    }

    @Synchronized
    fun invalidateEntryStability() {
        if (phase == MomoSayHiNavigationPhase.LOCATING_ENTRY) clearStableEvidence()
    }

    @Synchronized
    fun reserveEntryTap(requestId: String): Boolean {
        if (phase != MomoSayHiNavigationPhase.LOCATING_ENTRY || entryRequestId != null ||
            requestId.isBlank() || stableSampleCount < requiredStableSamples) return false
        beginEntryNavigation()
        entryRequestId = requestId
        receivedGreetingsEntryTapPending = true
        receivedGreetingsEntryTapAtMs = 0L
        return true
    }

    @Synchronized
    fun isEntryRequestCurrent(requestId: String): Boolean = entryRequestId == requestId

    @Synchronized
    fun recordEntryDispatch(requestId: String, nowMs: Long): Boolean {
        if (!isEntryRequestCurrent(requestId) || nowMs <= 0L) return false
        receivedGreetingsEntryTapAtMs = nowMs
        lastReceivedGreetingsEntryTapAtMs = nowMs
        return true
    }

    @Synchronized
    fun finishEntryTap(requestId: String, awaitPageEvidence: Boolean, nowMs: Long): Boolean {
        if (!isEntryRequestCurrent(requestId)) return false
        entryRequestId = null
        if (awaitPageEvidence) {
            if (receivedGreetingsEntryTapAtMs <= 0L) receivedGreetingsEntryTapAtMs = nowMs
            // A terminal result starts a full page-verification interval, not a blind retry.
            receivedGreetingsEntryTapAtMs = nowMs
        } else {
            beginEntrySearch()
        }
        return true
    }

    @Synchronized
    fun beginEntryNavigation() {
        clearStableEvidence()
        phase = MomoSayHiNavigationPhase.WAITING_FOR_PROFILE_CARD
    }

    /** Returns true only after the same exact card target was observed in spaced snapshots. */
    @Synchronized
    fun observeStableCardTarget(
        windowKey: String,
        targetSignature: String,
        capturedAtMs: Long
    ): Boolean {
        if (phase == MomoSayHiNavigationPhase.WAITING_FOR_PROFILE_CARD) {
            phase = MomoSayHiNavigationPhase.STABILIZING_PROFILE_CARD
        }
        if (phase != MomoSayHiNavigationPhase.STABILIZING_PROFILE_CARD) return false
        return recordStableSample(windowKey, targetSignature, capturedAtMs)
    }

    /**
     * Moves to the list-wait phase only after a stable card target has been confirmed and its
     * validated tap is about to be dispatched.
     */
    @Synchronized
    fun markCardListTapSubmitted(requestId: String, windowKey: String, targetSignature: String): Boolean {
        if (phase != MomoSayHiNavigationPhase.STABILIZING_PROFILE_CARD ||
            stableSampleCount < requiredStableSamples || requestId.isBlank() ||
            windowKey != stableWindowKey || targetSignature != stableTargetSignature ||
            cardListRequest != null
        ) return false
        cardListRequest = Triple(requestId, windowKey, targetSignature)
        clearStableEvidence()
        phase = MomoSayHiNavigationPhase.WAITING_FOR_RECEIVED_LIST
        return true
    }

    @Synchronized
    fun ownsCardListRequest(requestId: String, windowKey: String, targetSignature: String): Boolean =
        phase == MomoSayHiNavigationPhase.WAITING_FOR_RECEIVED_LIST &&
            cardListRequest == Triple(requestId, windowKey, targetSignature)

    @Synchronized
    fun finishCardListRequest(requestId: String) {
        if (cardListRequest?.first == requestId) cardListRequest = null
    }

    @Synchronized
    fun markCardListTapFailed() {
        cardListRequest = null
        if (phase == MomoSayHiNavigationPhase.WAITING_FOR_RECEIVED_LIST) {
            phase = MomoSayHiNavigationPhase.STABILIZING_PROFILE_CARD
        }
        clearStableEvidence()
    }

    /** A confirmed final list requires two stable, complete list-container snapshots. */
    @Synchronized
    fun observeStableReceivedList(
        windowKey: String,
        listSignature: String,
        capturedAtMs: Long
    ): Boolean {
        if (phase == MomoSayHiNavigationPhase.RECEIVED_LIST_CONFIRMED) return true
        if (phase != MomoSayHiNavigationPhase.WAITING_FOR_RECEIVED_LIST) return false
        val stable = recordStableSample(windowKey, listSignature, capturedAtMs)
        if (stable) {
            cardListRequest = null
            phase = MomoSayHiNavigationPhase.RECEIVED_LIST_CONFIRMED
        }
        return stable
    }

    /**
     * Confirms a list reached through user navigation. Unlike the automated path, this does not
     * require a preceding profile-card/list-button transition; the same complete list evidence
     * and spaced same-window snapshots are still mandatory.
     */
    @Synchronized
    fun observeStableManuallyOpenedReceivedList(
        windowKey: String,
        listSignature: String,
        capturedAtMs: Long
    ): Boolean {
        if (phase == MomoSayHiNavigationPhase.RECEIVED_LIST_CONFIRMED) return true
        if (phase == MomoSayHiNavigationPhase.IDLE) {
            clearStableEvidence()
            phase = MomoSayHiNavigationPhase.STABILIZING_MANUAL_RECEIVED_LIST
        }
        if (phase != MomoSayHiNavigationPhase.STABILIZING_MANUAL_RECEIVED_LIST) return false
        val stable = recordStableSample(windowKey, listSignature, capturedAtMs)
        if (stable) phase = MomoSayHiNavigationPhase.RECEIVED_LIST_CONFIRMED
        return stable
    }

    @Synchronized
    fun resetCardStability() {
        if (phase == MomoSayHiNavigationPhase.STABILIZING_PROFILE_CARD) clearStableEvidence()
    }

    @Synchronized
    fun resetListStability() {
        if (phase == MomoSayHiNavigationPhase.WAITING_FOR_RECEIVED_LIST) clearStableEvidence()
    }

    @Synchronized
    fun resetManualListStability() {
        if (phase == MomoSayHiNavigationPhase.STABILIZING_MANUAL_RECEIVED_LIST) {
            clearStableEvidence()
            phase = MomoSayHiNavigationPhase.IDLE
        }
    }

    @Synchronized
    fun reset() {
        clearStableEvidence()
        entryRequestId = null
        cardListRequest = null
        phase = MomoSayHiNavigationPhase.IDLE
    }

    @Synchronized
    fun isWaitingForCard(): Boolean =
        phase == MomoSayHiNavigationPhase.WAITING_FOR_PROFILE_CARD ||
            phase == MomoSayHiNavigationPhase.STABILIZING_PROFILE_CARD

    /**
     * The entry tap is asynchronous: until the real card structure arrives, transient page
     * observations must not be treated as a failed main-chat-list identity check. The caller
     * applies the existing bounded navigation timeout before retrying the confirmed source.
     */
    @Synchronized
    fun shouldAwaitProfileCardEvidence(
        cardStructureConfirmed: Boolean,
        entryTapPending: Boolean
    ): Boolean =
        entryTapPending &&
            phase == MomoSayHiNavigationPhase.WAITING_FOR_PROFILE_CARD &&
            !cardStructureConfirmed

    /**
     * A live target-app snapshot may temporarily lack its Activity label after dispatch.
     * This is a bounded read-only hold for the existing entry attempt, never card proof,
     * a lease grant, a fresh deadline, or permission to retry a click.
     */
    @Synchronized
    fun isAwaitingEntryTransitionEvidence(
        activityClass: String,
        cardActivityClass: String,
        listActivityClass: String,
        freshTargetWindowObserved: Boolean,
        nowMs: Long,
        timeoutMs: Long
    ): Boolean {
        if (!isWaitingForCard() || receivedGreetingsEntryTapAtMs <= 0L || timeoutMs <= 0L) return false
        if (activityClass != cardActivityClass && activityClass != listActivityClass &&
            !(activityClass.isBlank() && freshTargetWindowObserved)
        ) return false
        val elapsedMs = nowMs - receivedGreetingsEntryTapAtMs
        return elapsedMs >= 0L && elapsedMs < timeoutMs
    }

    @Synchronized
    fun isWaitingForReceivedList(): Boolean =
        phase == MomoSayHiNavigationPhase.WAITING_FOR_RECEIVED_LIST

    @Synchronized
    fun isReceivedListConfirmed(): Boolean =
        phase == MomoSayHiNavigationPhase.RECEIVED_LIST_CONFIRMED

    @Synchronized
    fun isManuallyStabilizingReceivedList(): Boolean =
        phase == MomoSayHiNavigationPhase.STABILIZING_MANUAL_RECEIVED_LIST

    /** The final greetings list is inspected by its dedicated listview pipeline, never the
     * generic chat-page root walker, which could race RecyclerView animations during swipes. */
    @Synchronized
    fun shouldUseDedicatedReceivedListInspector(isReceivedListSurface: Boolean): Boolean =
        isReceivedListSurface &&
            (phase == MomoSayHiNavigationPhase.WAITING_FOR_RECEIVED_LIST ||
                phase == MomoSayHiNavigationPhase.STABILIZING_MANUAL_RECEIVED_LIST ||
                phase == MomoSayHiNavigationPhase.RECEIVED_LIST_CONFIRMED)

    private fun recordStableSample(
        windowKey: String,
        signature: String,
        capturedAtMs: Long
    ): Boolean {
        if (windowKey.isBlank() || signature.isBlank() || capturedAtMs <= 0L) {
            clearStableEvidence()
            return false
        }
        if (windowKey != stableWindowKey || signature != stableTargetSignature) {
            stableWindowKey = windowKey
            stableTargetSignature = signature
            stableSampleCount = 1
            lastStableSampleAtMs = capturedAtMs
            return false
        }
        if (capturedAtMs < lastStableSampleAtMs) {
            clearStableEvidence()
            stableWindowKey = windowKey
            stableTargetSignature = signature
            stableSampleCount = 1
            lastStableSampleAtMs = capturedAtMs
            return false
        }
        if (capturedAtMs - lastStableSampleAtMs >= minimumStableSampleIntervalMs) {
            stableSampleCount++
            lastStableSampleAtMs = capturedAtMs
        }
        return stableSampleCount >= requiredStableSamples
    }

    private fun clearStableEvidence() {
        stableWindowKey = ""
        stableTargetSignature = ""
        stableSampleCount = 0
        lastStableSampleAtMs = 0L
    }
}
