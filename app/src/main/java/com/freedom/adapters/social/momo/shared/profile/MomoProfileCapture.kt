package com.freedom.adapters.social.momo.shared.profile

import com.freedom.adapters.social.momo.shared.navigation.MomoCompletionBackRetryGate
import com.freedom.adapters.social.momo.shared.profile.MomoAvatarClickTransactionState
import com.freedom.adapters.social.momo.shared.profile.MomoProfileDeferredRetryGate
import com.freedom.adapters.social.momo.shared.profile.ProfileScrollOutcome
import com.freedom.adapters.social.momo.shared.profile.canTransitionTo
import com.freedom.core.accessibility.api.AccessibilityNodeSnapshot
import com.freedom.core.accessibility.api.ActionDispatchFact
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.core.accessibility.events.SelfNavigationTransition
import com.freedom.core.runtime.TaskLease
import com.freedom.features.shared.personalvisit.NearbyAction
import com.freedom.features.shared.personalvisit.NearbyActionKind
import com.freedom.features.shared.personalvisit.NearbyObservation
import com.freedom.features.shared.personalvisit.NearbyPage
import com.freedom.features.shared.personalvisit.PersonalDynamicVisit
import kotlin.random.Random

internal open class MomoProfileCapture(profileBackTimeoutMs: Long) {
    data class ScrollToken(val requestId: String, val window: WindowRef)
    enum class ReadDecision { UNIQUE_ID, NEED_SCROLL, FINAL_UNVERIFIED }

    /**
     * The existing identity visitor owns one command slot and its original lease.
     * All browsing decisions remain in PersonalDynamicVisit, not in this slot.
     */
    class PersonalVisit(
        val window: WindowRef,
        val lease: TaskLease,
        nowMs: () -> Long,
        random: Random
    ) {
        val execution = PersonalDynamicVisit(lease.runGeneration, nowMs, random)
        private var observedWindow = window
        data class Pending(val action: NearbyAction, val reservedAt: Long)
        @Volatile var pending: Pending? = null
            private set

        @Synchronized
        fun owns(snapshot: NearbyObservation, currentLease: TaskLease?): Boolean {
            if (lease != currentLease) return false
            val live = snapshot.window
            if (live != observedWindow && !(observedWindow.windowId >= 0 &&
                live.windowId == observedWindow.windowId && live.packageName == observedWindow.packageName &&
                observedWindow.activityClass.isNotBlank() && live.activityClass == observedWindow.activityClass &&
                live.generation > observedWindow.generation && execution.stage != PersonalDynamicVisit.Stage.PROFILE)
                && !execution.confirmsOwnedActivityTransition(observedWindow, snapshot)
            ) return false
            return when (val page = snapshot.page) {
                is NearbyPage.Profile -> !page.selected
                is NearbyPage.Dynamic -> execution.stage != PersonalDynamicVisit.Stage.PROFILE ||
                    pending?.action?.kind == NearbyActionKind.DYNAMIC_TAB
                else -> false
            }
        }

        @Synchronized
        fun plan(snapshot: NearbyObservation, currentLease: TaskLease?, nextId: () -> String): PersonalDynamicVisit.Step {
            if (pending != null || !owns(snapshot, currentLease)) return PersonalDynamicVisit.Step.Waiting
            if (observedWindow != snapshot.window) {
                execution.resetScrollProof()
                observedWindow = snapshot.window
            }
            execution.observeOwnedSurface(snapshot.page)
            if (execution.confirmIntermediateProfileReturn(snapshot)) return PersonalDynamicVisit.Step.Advanced
            return execution.advanceOwned(snapshot, nextId)
        }

        @Synchronized
        fun reserve(action: NearbyAction, nowMs: Long): Boolean {
            if (pending != null || action.run != lease.runGeneration || action.window != observedWindow ||
                action.kind !in setOf(NearbyActionKind.DYNAMIC_TAB, NearbyActionKind.DYNAMIC_SCROLL, NearbyActionKind.BACK))
                return false
            pending = Pending(action, nowMs)
            execution.reserveOwnedNavigation(action)
            return true
        }

        @Synchronized
        fun permits(snapshot: NearbyObservation, commandId: String, currentLease: TaskLease?): Boolean =
            owns(snapshot, currentLease) && pending?.action?.let { it.id == commandId && it.matches(snapshot) } == true

        @Synchronized
        fun settle(action: NearbyAction, fact: ActionDispatchFact): Boolean {
            if (pending?.action != action || fact == ActionDispatchFact.ADMITTED) return false
            if (!execution.settleOwned(action, fact)) return false
            pending = null
            return true
        }

        @Synchronized
        fun attachNavigation(evidence: SelfNavigationTransition, currentLease: TaskLease?): Boolean =
            lease == currentLease && execution.attachOwnedNavigation(evidence)

        @Synchronized
        fun invalidateNavigation() = execution.invalidateOwnedNavigation()

        @Synchronized
        fun resetScrollProof() = execution.resetScrollProof()
    }

    @Volatile var personalVisit: PersonalVisit? = null
        private set

    @Synchronized
    fun beginPersonalVisit(window: WindowRef, lease: TaskLease, nowMs: () -> Long,
                           random: Random = Random.Default): Boolean {
        val current = personalVisit
        if (current != null) return current.window == window && current.lease == lease
        if (profileBackInFlight || profileScrollInFlight || window.windowId < 0) return false
        personalVisit = PersonalVisit(window, lease, nowMs, random)
        return true
    }

    @Volatile var profileReadCompleted = false
    @Volatile var profileReadAttempts = 0
    @Volatile var avatarClickState = MomoAvatarClickTransactionState.AVATAR_CLICK_PREPARING

    fun transitionAvatarClickState(next: MomoAvatarClickTransactionState, reason: String, onLog: (String) -> Unit) {
        val previous = avatarClickState
        if (previous == next) return
        if (!previous.canTransitionTo(next)) {
            onLog("AI 头像点击事务：非法状态转换被拒绝；from=${previous.name}；to=${next.name}；reason=$reason")
            return
        }
        avatarClickState = next
        onLog("AI 头像点击事务状态：from=${previous.name}；to=${next.name}；reason=$reason")
    }

    fun settleAvatarOutcome(outcome: ProfileScrollOutcome, onLog: (String) -> Unit) {
        val next = if (outcome == ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED)
            MomoAvatarClickTransactionState.AVATAR_RETRY_WAITING
        else MomoAvatarClickTransactionState.AVATAR_ENTRY_VERIFYING
        transitionAvatarClickState(next, "avatarOutcome=${outcome.name}", onLog)
    }
    @Volatile private var activeBackCommandId: String? = null
    val profileBackInFlight: Boolean get() = activeBackCommandId != null

    @Synchronized
    fun reserveProfileBack(commandId: String): Boolean {
        if (commandId.isBlank() || activeBackCommandId != null || profileScrollInFlight ||
            personalVisit?.pending != null) return false
        activeBackCommandId = commandId
        return true
    }

    fun isProfileBackCurrent(commandId: String): Boolean = activeBackCommandId == commandId

    @Synchronized
    fun finishProfileBack(commandId: String): Boolean {
        if (!isProfileBackCurrent(commandId)) return false
        activeBackCommandId = null
        return true
    }

    @Volatile private var activeScroll: ScrollToken? = null
    @Volatile private var scrollOutcome: ProfileScrollOutcome? = null
    @Volatile var profileScrollSettledAtMs: Long = 0L
        private set
    private val profileDeferredRetryGate = MomoProfileDeferredRetryGate()
    val profileBackRetryGate = MomoCompletionBackRetryGate(profileBackTimeoutMs)
    @Volatile var profileBackDialogPending = false
        private set
    @Volatile var profileBackDialogWindowId: Int = -1
        private set
    @Volatile var profileBackWindowId: Int = -1
        private set
    @Volatile var backAttempts: Int = 0
        private set

    val profileScrollRequestId: String? get() = activeScroll?.requestId
    val profileScrollWindowId: Int get() = activeScroll?.window?.windowId ?: -1
    val profileScrollInFlight: Boolean get() = activeScroll != null
    val profileScrollAttempted: Boolean get() = scrollOutcome == ProfileScrollOutcome.COMPLETED
    val profileScrollOutcomeUnknown: Boolean get() = scrollOutcome == ProfileScrollOutcome.UNKNOWN

    data class VerifiedProfileRead(
        val readout: MomoPlatformIdentityReadout,
        val decision: ReadDecision
    )

    /** Shared ephemeral read; the adapter must already have confirmed the current profile. */
    fun readVerifiedProfile(nodes: List<AccessibilityNodeSnapshot>): VerifiedProfileRead {
        val readout = MomoPlatformIdentityParser.parse(nodes)
        return VerifiedProfileRead(readout, decideRead(readout))
    }

    /** This is evidence classification only. Callers still verify the exact profile window. */
    @Synchronized
    fun decideRead(readout: MomoPlatformIdentityReadout): ReadDecision = when {
        readout.status == MomoPlatformIdentityStatus.CONFIRMED && !readout.value.isNullOrBlank() ->
            ReadDecision.UNIQUE_ID
        profileScrollAttempted || profileScrollOutcomeUnknown -> ReadDecision.FINAL_UNVERIFIED
        else -> ReadDecision.NEED_SCROLL
    }

    @Synchronized
    fun mayAttemptProfileScroll(window: WindowRef, nowUptimeMs: Long): Boolean =
        !profileReadCompleted && !profileBackInFlight && !profileScrollInFlight && !profileScrollAttempted &&
            !profileScrollOutcomeUnknown && profileDeferredRetryGate.mayAttempt(window, nowUptimeMs)

    /** Reserve only the newly constructed command identity, never a node or coordinate. */
    @Synchronized
    fun reserveProfileScroll(requestId: String, window: WindowRef, nowUptimeMs: Long): Boolean {
        if (requestId.isBlank() || !mayAttemptProfileScroll(window, nowUptimeMs)) return false
        activeScroll = ScrollToken(requestId, window)
        return true
    }

    /** A stale callback cannot change the state, gate or attempt budget of a new visit. */
    @Synchronized
    fun settleProfileScroll(requestId: String, outcome: ProfileScrollOutcome,
                            nowWallMs: Long, nowUptimeMs: Long): Boolean {
        val token = activeScroll?.takeIf { it.requestId == requestId } ?: return false
        scrollOutcome = profileDeferredRetryGate.settle(outcome, requestId, token.window, nowUptimeMs)
        profileScrollSettledAtMs = if (outcome == ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED) 0L else nowWallMs
        profileReadAttempts = 0
        activeScroll = null
        return true
    }

    /** Callback timeout retires the exact request as UNKNOWN; never replays the swipe. */
    @Synchronized
    fun retireProfileScroll(nowWallMs: Long): ScrollToken? {
        val token = activeScroll ?: return null
        scrollOutcome = ProfileScrollOutcome.UNKNOWN
        profileScrollSettledAtMs = nowWallMs
        profileReadAttempts = 0
        activeScroll = null
        return token
    }

    @Synchronized
    fun isProfileScrollSettling(nowWallMs: Long, settleMs: Long): Boolean =
        profileScrollSettledAtMs > 0L && nowWallMs - profileScrollSettledAtMs < settleMs

    /** Called only after a verified-source BACK may have reached Android. */
    @Synchronized
    fun recordProfileBackSubmission(windowId: Int, dialogPresent: Boolean, dialogWindowId: Int,
                                    maxAttempts: Int, nowUptimeMs: Long) {
        require(maxAttempts > 0)
        backAttempts = backAttempts % maxAttempts + 1
        profileBackWindowId = windowId
        profileBackDialogWindowId = dialogWindowId
        profileBackDialogPending = dialogPresent
        profileBackRetryGate.onSubmitted(nowUptimeMs)
    }

    @Synchronized
    fun observeProfileDialogGone() { profileBackDialogPending = false }

    @Synchronized
    fun observeProfileReturn() { profileBackWindowId = -1 }

    @Synchronized
    fun resetProfileCapture() {
        personalVisit = null
        profileReadCompleted = false
        profileReadAttempts = 0
        avatarClickState = MomoAvatarClickTransactionState.AVATAR_CLICK_PREPARING
        activeBackCommandId = null
        activeScroll = null
        scrollOutcome = null
        profileScrollSettledAtMs = 0L
        profileDeferredRetryGate.reset()
        profileBackRetryGate.reset()
        profileBackDialogPending = false
        profileBackDialogWindowId = -1
        profileBackWindowId = -1
        backAttempts = 0
    }
}
