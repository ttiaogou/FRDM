package com.freedom.adapters.social.momo

import android.content.Context
import com.freedom.adapters.accessibility.android.AndroidActiveWindowRootAccess
import com.freedom.adapters.accessibility.android.AndroidScreenshotCapture
import com.freedom.adapters.accessibility.android.AndroidDialogWindowObservation
import com.freedom.application.ports.GestureSettingsRepository
import com.freedom.application.ports.OcrReviewRepository
import com.freedom.application.ports.RunDiagnosticsPort
import com.freedom.core.logging.BusinessCycleOrigin
import com.freedom.application.ports.SessionSampleArchivePort
import com.freedom.core.accessibility.gesture.GestureExecutionStatus
import com.freedom.features.conversation.domain.contact.ContactIdentityManager
import com.freedom.features.conversation.ports.ConversationRepository
import com.freedom.features.aireply.application.message.ChatMessageParser
import com.freedom.features.aireply.ports.MomoSayHiTraversalCheckpointRepository
import java.util.concurrent.atomic.AtomicLong
import com.freedom.adapters.social.momo.MomoSayHiIdentityFingerprintPolicy.sha256IdentityAnchor
import com.freedom.adapters.social.momo.MomoSayHiIdentityFingerprintPolicy.normalizeIdentityDisplayName
import com.freedom.core.accessibility.api.ScreenRect
import com.freedom.core.accessibility.api.AccessibilityNodeSnapshot
import com.freedom.core.accessibility.api.WindowRef
import com.freedom.core.accessibility.api.ActionDispatchFact
import com.freedom.core.accessibility.events.SelfNavigationTransition
import com.freedom.core.runtime.TaskLease
import com.freedom.features.nearbybrowse.NearbyAction
import com.freedom.features.nearbybrowse.NearbyActionKind
import com.freedom.features.nearbybrowse.NearbyObservation
import com.freedom.features.nearbybrowse.NearbyPage
import com.freedom.features.nearbybrowse.PersonalDynamicVisit
import kotlin.random.Random
import com.freedom.features.aireply.ports.ChatListCandidateSnapshot
import com.freedom.features.aireply.ports.ChatPageSnapshot
import com.freedom.features.aireply.ports.ContactIdentityCaptureOutcome
import com.freedom.features.aireply.ports.ContactIdentityCaptureRequestResult
import com.freedom.features.conversation.domain.contact.ContactIdentityObservation
import com.freedom.features.conversation.domain.contact.ContactRowIdentity

/** Momo browse/navigation/page-inspection implementation group. */
internal class MomoBrowseAdapterComponents(
    context: Context,
    dp: (Int) -> Int,
    onLog: (String) -> Unit,
    gestureSettingsRepository: GestureSettingsRepository,
    pageConfig: MomoPageInspector.Config,
    navigationConfig: MomoNavigationController.Config,
    popupMaxScanNodes: Int,
    popupSafetyMaxIncompleteAttempts: Int,
    feedGestureConfig: MomoFeedGestureController.Config
) {
    val pageInspector = MomoPageInspector(context, dp, pageConfig)
    val pageIdentityMemory = MomoPageIdentityMemory(maxRetentionMs = 6_000L)
    val navigationController = MomoNavigationController(
        context = context,
        dp = dp,
        config = navigationConfig
    )
    val popupInspector = MomoPopupInspector(
        context = context,
        maxScanNodes = popupMaxScanNodes,
        findClickableAncestor = navigationController::findClickableAncestor
    )
    val popupSafetyRetryPolicy = MomoPopupSafetyRetryPolicy(
        maxIncompleteAttemptsPerWindow = popupSafetyMaxIncompleteAttempts
    )
    val feedGestureController = MomoFeedGestureController(
        context = context,
        pageInspector = pageInspector,
        onLog = onLog,
        config = feedGestureConfig,
        gestureSettingsRepository = gestureSettingsRepository
    )
}

/** Chat-page and session-list inspection helpers; no workflow/session state is stored here. */
internal class MomoChatAdapterComponents(
    chatMaxPageInspectionNodes: Int,
    chatMaxRegionInspectionNodes: Int
) {
    val pageInspector = MomoChatPageInspector(
        chatMaxPageInspectionNodes,
        chatMaxRegionInspectionNodes
    )
    val nodeTreeDiagnosticInspector = MomoChatNodeTreeDiagnosticInspector()
    val listSessionExtractor = MomoChatListSessionExtractor()
}

/** Message parsing and OCR execution components. OCR remains lazy until a batch needs it. */
internal class MomoMessageAdapterComponents(
    context: Context,
    rootAccess: AndroidActiveWindowRootAccess,
    targetPackage: String,
    screenshotCapture: AndroidScreenshotCapture?,
    sampleStore: MomoChatSessionSampleStore,
    ocrReviewRepository: OcrReviewRepository,
    onLog: (String) -> Unit,
    onEvidence: (String, String, String, String?, Long) -> Unit = { _, _, _, _, _ -> },
    diagnostics: RunDiagnosticsPort? = null,
    onScopedLog: (BusinessCycleOrigin?, String) -> Unit = { _, message -> onLog(message) }
) {
    val reader = MomoChatMessageReader(
        rootAccess = rootAccess,
        targetPackage = targetPackage,
        parser = ChatMessageParser()
    )
    val ocrProcessorDelegate = lazy(LazyThreadSafetyMode.NONE) {
        MomoChatMessageOcrProcessor(
            context,
            screenshotCapture,
            sampleStore,
            ocrReviewRepository,
            onLog,
            onEvidence,
            diagnostics,
            onScopedLog
        )
    }
    val ocrProcessor by ocrProcessorDelegate
}

/** Session persistence and identity helpers, composed by the Momo adapter facade. */
internal class MomoSessionAdapterComponents(
    context: Context,
    diagnostics: RunDiagnosticsPort,
    conversationRepository: ConversationRepository,
    sayHiTraversalCheckpointRepository: MomoSayHiTraversalCheckpointRepository,
    sampleArchivePort: SessionSampleArchivePort
) {
    val contactIdentityManager = ContactIdentityManager(conversationRepository)
    val inboxIdentity = MomoInboxIdentityCaptureState(contactIdentityManager)
    val chatListSnapshotSequence = AtomicLong(0L)
    val sampleStore = MomoChatSessionSampleStore(context, diagnostics, sampleArchivePort)
    val sayHiTraversalCheckpointStore = MomoSayHiTraversalCheckpointStore(
        sayHiTraversalCheckpointRepository
    )
}

/** Final page-readiness composition; all mutable SayHi state remains owned by the adapter flow. */
internal class MomoPageInspectionComponents(
    browse: MomoBrowseAdapterComponents,
    chat: MomoChatAdapterComponents,
    sayHiAccessibilityInspector: MomoSayHiAccessibilityInspector,
    rootAccess: AndroidActiveWindowRootAccess,
    targetPackage: String,
    dp: (Int) -> Int,
    onLog: (String) -> Unit,
    latestDialogWindowObservation: () -> AndroidDialogWindowObservation?,
    isSayHiProfileScrollPending: (Int) -> Boolean,
    sayHiProfileScrollWindowId: () -> Int
) {
    val gestureReadinessInspector = MomoGesturePageReadinessInspector(
        rootAccess = rootAccess,
        targetPackage = targetPackage,
        dp = dp,
        onLog = onLog,
        popupInspector = browse.popupInspector,
        popupSafetyRetryPolicy = browse.popupSafetyRetryPolicy,
        latestDialogWindowObservation = latestDialogWindowObservation,
        pageInspector = browse.pageInspector,
        chatPageInspector = chat.pageInspector,
        sayHiAccessibilityInspector = sayHiAccessibilityInspector,
        isSayHiProfileScrollPending = isSayHiProfileScrollPending,
        sayHiProfileScrollWindowId = sayHiProfileScrollWindowId
    )
}

internal enum class InboxIdentityCaptureStage {
    AVATAR_TAP_PENDING,
    WAITING_PROFILE,
    WAITING_LIST_RETURN
}

/**
 * Exact, short-lived row evidence used only to bind a profile ID back to the row that opened
 * it. A nickname by itself is deliberately insufficient to restore the association.
 */
internal sealed interface InboxIdentityAnchor {
    val displayName: String
    val taskId: String get() = "AI_REPLY_PRIVATE_MESSAGES"
    fun opaqueKey(): String
    fun matches(candidate: ChatListCandidateSnapshot): Boolean = false
}

internal data class ObservedDetailIdentityAnchor(
    override val displayName: String,
    val sourceWindow: WindowRef,
    val runGeneration: Long,
    val visitToken: String,
    override val taskId: String = "AI_REPLY_PRIVATE_MESSAGES"
) : InboxIdentityAnchor {
    override fun opaqueKey(): String = listOf(
        if (taskId == "AI_REPLY_RECEIVED_GREETINGS") "GREETING_DETAIL" else "OBSERVED_DETAIL",
        sourceWindow.packageName, sourceWindow.windowId,
        sourceWindow.generation, runGeneration, visitToken
    ).joinToString("|").let(::sha256IdentityAnchor)

    override fun toString(): String = "ObservedDetailIdentityAnchor(anchor=[REDACTED])"
}

internal data class InboxIdentityRowAnchor(
    val rowIndex: Int,
    val rowPath: List<Int>,
    override val displayName: String,
    val rowBounds: ScreenRect
) : InboxIdentityAnchor {
    override fun matches(candidate: ChatListCandidateSnapshot): Boolean =
        candidate.selectionClass == "PRIVATE_CHAT" &&
            candidate.rowIndex == rowIndex &&
            candidate.rowTarget.path.childIndices == rowPath &&
            normalizeIdentityDisplayName(candidate.nameText) == normalizeIdentityDisplayName(displayName) &&
            candidate.rowBounds == rowBounds

    override fun opaqueKey(): String = listOf(
        rowIndex,
        rowPath.joinToString("."),
        normalizeIdentityDisplayName(displayName),
        rowBounds.left, rowBounds.top, rowBounds.right, rowBounds.bottom
    ).joinToString("|").let(::sha256IdentityAnchor)
}

internal class PendingInboxIdentityCapture(
    val anchor: InboxIdentityAnchor,
    stage: InboxIdentityCaptureStage,
    lastTransitionAtMs: Long,
    profileBackTimeoutMs: Long
) : MomoInboxIdentityCaptureState.ProfileCapture(profileBackTimeoutMs) {
    @Volatile var stage: InboxIdentityCaptureStage = stage
    @Volatile var lastTransitionAtMs: Long = lastTransitionAtMs
    @Volatile var platformUserId: String? = null
    @Volatile var profileIdentityConflict: Boolean = false
    /** Set only after the unique platform ID has been read in the current transaction. */
    @Volatile var profileEntryVerified: Boolean = false
}

/** Sole run-local owner of avatar/profile capture state for private chats and greetings.
 * Source selection, original-return proof, task leases and business continuation stay with
 * their existing callers. Each visit has its own state; neither visit may borrow the other ID.
 */
internal class MomoInboxIdentityCaptureState(
    private val contactIdentityManager: ContactIdentityManager
) {
    val inboxIdentityCaptureLock = Any()

    /** Shared visit state, not a second scheduler, lease owner or business state machine. */
    internal open class ProfileCapture(profileBackTimeoutMs: Long) {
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
        private val profileDeferredRetryGate = MomoSayHiProfileDeferredRetryGate()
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
            val readout: MomoSayHiPlatformIdentityReadout,
            val decision: ReadDecision
        )

        /** Shared ephemeral read; the adapter must already have confirmed the current profile. */
        fun readVerifiedProfile(nodes: List<AccessibilityNodeSnapshot>): VerifiedProfileRead {
            val readout = MomoSayHiPlatformIdentityParser.parse(nodes)
            return VerifiedProfileRead(readout, decideRead(readout))
        }

        /** This is evidence classification only. Callers still verify the exact profile window. */
        @Synchronized
        fun decideRead(readout: MomoSayHiPlatformIdentityReadout): ReadDecision = when {
            readout.status == MomoSayHiPlatformIdentityStatus.CONFIRMED && !readout.value.isNullOrBlank() ->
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

    private var greetingProfile: ProfileCapture? = null

    /** Preserve the greeting flow's existing return timeout, not the private-chat timeout. */
    fun greetingProfileCapture(profileBackTimeoutMs: Long): ProfileCapture = synchronized(inboxIdentityCaptureLock) {
        greetingProfile ?: ProfileCapture(profileBackTimeoutMs).also { greetingProfile = it }
    }

    /** Both sources use the same resolver; the caller decides when original-return proof permits
     * publishing the result. No raw platform ID or display name is logged here. */
    fun resolveCapturedProfileIdentity(snapshotId: String, displayName: String, platformUserId: String?,
                                       anchorKey: String, taskId: String, onLog: (String) -> Unit): ContactRowIdentity? {
        if (platformUserId.isNullOrBlank()) return null
        return runCatching {
            contactIdentityManager.resolveSnapshot(
                snapshotId = snapshotId,
                observations = listOf(ContactIdentityObservation(
                    displayName = displayName, isPrivateChat = true, platformUserId = platformUserId
                )),
                observedAtMillis = System.currentTimeMillis()
            ).singleOrNull()
        }.onFailure {
            onLog("IDENTITY_RESOLUTION_RETRYABLE task=$taskId;exception=${it.javaClass.simpleName};anchorHash=${anchorKey.take(12)}")
        }.getOrNull()
    }
    @Volatile var pendingInboxIdentityCapture: PendingInboxIdentityCapture? = null
    /** Original row's one-shot navigation receipt, independent of the identity result. */
    private var identityReturnReinspectionKey: String? = null
    var observedDetailIdentityReturnKey: String? = null
    @Volatile var lastConfirmedChatDetailSnapshot: ChatPageSnapshot? = null
    val failedInboxIdentityCaptureKeys = LinkedHashSet<String>()
    val loggedInboxIdentityFailureKeys = LinkedHashSet<String>()
    /** Run-scoped row-anchor cache; never persists a display-name-to-ID mapping across runs. */
    val verifiedInboxIdentityByAnchor = LinkedHashMap<String, String>()
    val completedInboxIdentityOutcomes = LinkedHashMap<String, ContactIdentityCaptureOutcome>()

    fun resetForRun() {
        synchronized(inboxIdentityCaptureLock) {
            pendingInboxIdentityCapture?.resetProfileCapture()
            pendingInboxIdentityCapture = null
            greetingProfile?.resetProfileCapture()
            identityReturnReinspectionKey = null
            observedDetailIdentityReturnKey = null
            lastConfirmedChatDetailSnapshot = null
            failedInboxIdentityCaptureKeys.clear()
            loggedInboxIdentityFailureKeys.clear()
            verifiedInboxIdentityByAnchor.clear()
            completedInboxIdentityOutcomes.clear()
        }
    }

    fun consumeIdentityReturnReinspectionRequest(anchorKey: String? = null): Boolean =
        synchronized(inboxIdentityCaptureLock) {
            val receipt = identityReturnReinspectionKey
            if (receipt == null || (anchorKey != null && receipt != anchorKey)) false
            else {
                identityReturnReinspectionKey = null
                true
            }
        }

    /** Retryable failures must not leave a terminal outcome for the next observation. */
    private fun clearRetryableInboxIdentityState(anchorKey: String) {
        completedInboxIdentityOutcomes.remove(anchorKey)
        failedInboxIdentityCaptureKeys.remove(anchorKey)
        verifiedInboxIdentityByAnchor.remove(anchorKey)
    }

    fun onIdentityVerificationLog(onLog: (String) -> Unit, result: MomoIdentityVerificationResult, reason: String, cacheWrite: Boolean, nextAction: String, anchorKey: String) {
        onLog("IDENTITY_VERIFICATION result=${result.name}；reason=$reason；cacheWrite=$cacheWrite；nextAction=$nextAction；anchorHash=${anchorKey.take(12)}")
    }

    fun completePendingInboxIdentityBinding(
        pending: PendingInboxIdentityCapture,
        identityVerified: Boolean,
        onLog: (String) -> Unit,
        returnedToOriginalChat: Boolean = false
    ): MomoIdentityVerificationResult? = synchronized(inboxIdentityCaptureLock) {
        if (pendingInboxIdentityCapture !== pending) return@synchronized null
        val anchorKey = pending.anchor.opaqueKey()
        val identity = if (identityVerified && !pending.platformUserId.isNullOrBlank()) {
            resolveCapturedProfileIdentity(
                snapshotId = "inbox-identity-${System.nanoTime()}",
                displayName = pending.anchor.displayName,
                platformUserId = pending.platformUserId,
                anchorKey = anchorKey,
                taskId = pending.anchor.taskId,
                onLog = onLog
            )
        } else null
        val result = classifyMomoIdentityVerification(
            confidence = identity?.confidence,
            contactId = identity?.contactId,
            explicitIdentityConflict = returnedToOriginalChat && pending.profileIdentityConflict
        )
        when (result) {
            MomoIdentityVerificationResult.IDENTITY_VERIFIED -> {
                failedInboxIdentityCaptureKeys.remove(anchorKey)
                if (pending.anchor is InboxIdentityRowAnchor) {
                    verifiedInboxIdentityByAnchor[anchorKey] = requireNotNull(pending.platformUserId)
                }
                completedInboxIdentityOutcomes[anchorKey] =
                    ContactIdentityCaptureOutcome.completed(requireNotNull(identity))
                while (verifiedInboxIdentityByAnchor.size > MAX_INBOX_VERIFIED_IDENTITY_CACHE_ENTRIES) {
                    val oldest = verifiedInboxIdentityByAnchor.entries.firstOrNull()?.key ?: break
                    verifiedInboxIdentityByAnchor.remove(oldest)
                }
                onIdentityVerificationLog(onLog, result, "PLATFORM_ID_VERIFIED", true, "VERIFY_BUSINESS_HANDOFF", anchorKey)
            }
            MomoIdentityVerificationResult.IDENTITY_CONFLICT,
            MomoIdentityVerificationResult.IDENTITY_USER_STOPPED -> {
                verifiedInboxIdentityByAnchor.remove(anchorKey)
                failedInboxIdentityCaptureKeys += anchorKey
                completedInboxIdentityOutcomes[anchorKey] = ContactIdentityCaptureOutcome.failed(
                    ContactIdentityCaptureRequestResult.REJECTED, result.name
                )
                onIdentityVerificationLog(onLog, result, "EXPLICIT_IDENTITY_CONFLICT", true, "SKIP_CURRENT_TARGET", anchorKey)
            }
            MomoIdentityVerificationResult.IDENTITY_RETRYABLE -> {
                clearRetryableInboxIdentityState(anchorKey)
                onIdentityVerificationLog(onLog, result, "PROFILE_ID_NOT_CONFIRMED", false, "RETRY_ON_NEXT_OBSERVATION", anchorKey)
            }
        }
        // Atomically retire the pending transaction and publish the independently
        // verified navigation fact. A return receipt alone never proves a contact identity.
        if (returnedToOriginalChat) {
            if (pending.anchor is ObservedDetailIdentityAnchor) observedDetailIdentityReturnKey = anchorKey
            else identityReturnReinspectionKey = anchorKey
        }
        pendingInboxIdentityCapture = null
        result
    }

    private companion object {
        private const val MAX_INBOX_VERIFIED_IDENTITY_CACHE_ENTRIES = 256
    }

    /** Do not use a name lookup to bypass an already blocked or active profile capture. */
    fun isNicknameReuseBlocked(key: String): Boolean =
        synchronized(inboxIdentityCaptureLock) {
            key in failedInboxIdentityCaptureKeys ||
                pendingInboxIdentityCapture?.anchor?.opaqueKey() == key
        }

    fun transitionAvatarClickState(
        pending: ProfileCapture?,
        next: MomoAvatarClickTransactionState,
        reason: String,
        onLog: (String) -> Unit
    ) {
        if (pending == null) return
        val previous = pending.avatarClickState
        if (previous == next) return
        if (!previous.canTransitionTo(next)) {
            onLog(
                "AI 头像点击事务：非法状态转换被拒绝；" +
                    "from=${previous.name}；to=${next.name}；reason=$reason"
            )
            return
        }
        pending.avatarClickState = next
        onLog(
            "AI 头像点击事务状态：from=${previous.name}；to=${next.name}；" +
                "reason=$reason"
        )
    }

    fun releaseAvatarCaptureForRetry(
        pending: PendingInboxIdentityCapture,
        reason: String,
        onLog: (String) -> Unit
    ) {
        transitionAvatarClickState(
            pending,
            MomoAvatarClickTransactionState.AVATAR_RETRY_WAITING,
            reason,
            onLog
        )
        synchronized(inboxIdentityCaptureLock) {
            if (pendingInboxIdentityCapture === pending) pendingInboxIdentityCapture = null
        }
    }

    fun releaseAvatarCaptureAfterProfileMiss(
        pending: PendingInboxIdentityCapture,
        reason: MomoAvatarClickFailureReason,
        onLog: (String) -> Unit
    ) {
        transitionAvatarClickState(
            pending,
            MomoAvatarClickTransactionState.AVATAR_RETRY_WAITING,
            reason.name,
            onLog
        )
        synchronized(inboxIdentityCaptureLock) {
            if (pendingInboxIdentityCapture === pending) pendingInboxIdentityCapture = null
        }
        onLog(
            "AI 头像点击事务：资料页进入失败；释放旧头像事务，下一次观察重新读取聊天详情并重新定位头像；" +
                "reason=${reason.name}；不暂停任务、不标记身份失败、不使用旧坐标、不点击整行"
        )
    }

    fun failPendingInboxIdentityCapture(
        pending: PendingInboxIdentityCapture,
        reason: String,
        onLog: (String) -> Unit
    ) {
        // Row geometry/path may change while the same profile transaction is unwinding;
        // deduplicate by the redacted display identity and reason, not the volatile anchor.
        val logKey = "${normalizeIdentityDisplayName(pending.anchor.displayName)}|$reason"
        val shouldLog: Boolean
        synchronized(inboxIdentityCaptureLock) {
            if (pendingInboxIdentityCapture === pending) pendingInboxIdentityCapture = null
            shouldLog = loggedInboxIdentityFailureKeys.add(logKey)
        }
        transitionAvatarClickState(
            pending,
            MomoAvatarClickTransactionState.AVATAR_UNKNOWN_RECOVERY,
            reason,
            onLog
        )
        if (shouldLog) {
            onLog("AI 身份回接[REQUEST_NOT_PRODUCED]：result=NOT_PRODUCED；reason=$reason")
            onLog("AI 联系人身份采集失败：$reason；保留未验证身份，不以昵称关联历史")
        }
    }

    fun observeContactIdentityCapture(
        anchor: InboxIdentityAnchor,
        requestCapture: () -> ContactIdentityCaptureRequestResult,
        onLog: (String) -> Unit
    ): ContactIdentityCaptureOutcome {
        val key = anchor.opaqueKey()
        synchronized(inboxIdentityCaptureLock) {
            completedInboxIdentityOutcomes[key]?.let { return it }
            // First consume the original return proof, then reacquire the live source.
            if (observedDetailIdentityReturnKey == key || identityReturnReinspectionKey == key) {
                return ContactIdentityCaptureOutcome.waiting(ContactIdentityCaptureRequestResult.RETRY_LATER)
            }
            pendingInboxIdentityCapture?.let { pending ->
                if (pending.anchor.opaqueKey() == key) {
                    // IN_PROGRESS is a non-terminal state. Keep the reason in the
                    // explicit OBSERVE log, never in failureReason.
                    onLog("AI 联系人身份采集[OBSERVE_WAITING]：事务仍在进行；不返回失败原因")
                    return ContactIdentityCaptureOutcome.waiting(
                        ContactIdentityCaptureRequestResult.IN_PROGRESS
                    )
                }
            }
        }
        return when (val request = requestCapture()) {
            ContactIdentityCaptureRequestResult.STARTED,
            ContactIdentityCaptureRequestResult.IN_PROGRESS,
            ContactIdentityCaptureRequestResult.RETRY_LATER ->
                // Waiting is not a terminal failure. The outcome contract rejects a
                // failureReason while awaiting=true; stage details are emitted by the
                // explicit [OBSERVE] and [REQUEST] logs above.
                ContactIdentityCaptureOutcome.waiting(request)
            ContactIdentityCaptureRequestResult.NOT_SUPPORTED ->
                ContactIdentityCaptureOutcome.failed(request, "IDENTITY_CAPTURE_NOT_SUPPORTED")
            ContactIdentityCaptureRequestResult.REJECTED ->
                ContactIdentityCaptureOutcome.failed(request, "IDENTITY_CAPTURE_REQUEST_REJECTED")
        }.also { outcome ->
            onLog(
                "AI 联系人身份采集[OBSERVE_RESULT]：" +
                    "request=${outcome.request.name}；awaiting=${outcome.awaiting}；" +
                    "verified=${outcome.verifiedIdentity != null}；failure=${outcome.failureReason ?: "NONE"}"
            )
        }
    }

    fun cachedPlatformId(key: String): String? =
        synchronized(inboxIdentityCaptureLock) { verifiedInboxIdentityByAnchor[key] }

    fun hasReturnReinspection(anchorKey: String? = null): Boolean =
        synchronized(inboxIdentityCaptureLock) {
            identityReturnReinspectionKey?.let { anchorKey == null || it == anchorKey } == true
        }

    fun hasIdentityConflict(anchorKey: String): Boolean =
        synchronized(inboxIdentityCaptureLock) { anchorKey in failedInboxIdentityCaptureKeys }

    fun hasObservedCapture(key: String): Boolean =
        synchronized(inboxIdentityCaptureLock) {
            pendingInboxIdentityCapture?.anchor?.opaqueKey() == key
        }

    fun hasObservedReturn(key: String): Boolean =
        synchronized(inboxIdentityCaptureLock) { observedDetailIdentityReturnKey == key }

    fun consumeObservedReturn(key: String): Boolean =
        synchronized(inboxIdentityCaptureLock) {
            if (observedDetailIdentityReturnKey != key) false else {
                observedDetailIdentityReturnKey = null
                true
            }
        }

    fun cancelObservedCapture(key: String) {
        synchronized(inboxIdentityCaptureLock) {
            if (pendingInboxIdentityCapture?.anchor?.opaqueKey() == key) pendingInboxIdentityCapture = null
            completedInboxIdentityOutcomes.remove(key)
            if (observedDetailIdentityReturnKey == key) observedDetailIdentityReturnKey = null
            failedInboxIdentityCaptureKeys.remove(key)
        }
    }

    fun releaseIfCurrent(pending: PendingInboxIdentityCapture) {
        synchronized(inboxIdentityCaptureLock) {
            if (pendingInboxIdentityCapture === pending) pendingInboxIdentityCapture = null
        }
    }

    /** Shared avatar outcome transition. A completed/unknown action requires fresh profile evidence. */
    fun settleAvatarOutcome(capture: ProfileCapture, outcome: ProfileScrollOutcome, onLog: (String) -> Unit) {
        val next = if (outcome == ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED)
            MomoAvatarClickTransactionState.AVATAR_RETRY_WAITING
        else MomoAvatarClickTransactionState.AVATAR_ENTRY_VERIFYING
        transitionAvatarClickState(capture, next, "avatarOutcome=${outcome.name}", onLog)
    }

    fun applyAvatarGestureResult(pending: PendingInboxIdentityCapture, status: GestureExecutionStatus, onLog: (String) -> Unit) {
        synchronized(inboxIdentityCaptureLock) {
            if (pendingInboxIdentityCapture !== pending || pending.stage != InboxIdentityCaptureStage.AVATAR_TAP_PENDING) return@synchronized
            val outcome = MomoSayHiProfileDeferredRetryGate.classifyResult(status)
            settleAvatarOutcome(pending, outcome, onLog)
            if (outcome != ProfileScrollOutcome.RETRYABLE_NOT_EXECUTED) {
                pending.stage = InboxIdentityCaptureStage.WAITING_PROFILE
                pending.lastTransitionAtMs = System.currentTimeMillis()
            } else {
                pendingInboxIdentityCapture = null
            }
        }
    }

    fun invalidateCachedIdentity(key: String, verificationResult: MomoIdentityVerificationResult, onLog: (String) -> Unit) {
        synchronized(inboxIdentityCaptureLock) {
            verifiedInboxIdentityByAnchor.remove(key)
            completedInboxIdentityOutcomes.remove(key)
            if (verificationResult.isTerminalFailure()) {
                failedInboxIdentityCaptureKeys += key
                onIdentityVerificationLog(onLog, verificationResult, "EXPLICIT_IDENTITY_CONFLICT", true, "SKIP_CURRENT_TARGET", key)
            } else {
                failedInboxIdentityCaptureKeys.remove(key)
                onIdentityVerificationLog(onLog, verificationResult, "PROFILE_ID_NOT_CONFIRMED", false, "RETRY_ON_NEXT_OBSERVATION", key)
            }
        }
    }

    fun checkCaptureAdmission(anchorKey: String, onLog: (String) -> Unit): ContactIdentityCaptureRequestResult? {
        synchronized(inboxIdentityCaptureLock) {
            if (anchorKey in failedInboxIdentityCaptureKeys) {
                onLog("IDENTITY_CAPTURE_BLOCKED result=IDENTITY_CAPTURE_BLOCKED；reason=EXPLICIT_IDENTITY_CONFLICT；failedCacheHit=true；action=SKIP_CURRENT_TARGET；anchorHash=${anchorKey.take(12)}")
                return ContactIdentityCaptureRequestResult.REJECTED
            }
            onLog("IDENTITY_RETRY_ALLOWED result=IDENTITY_RETRY_ALLOWED；previousFailure=NONE_OR_RETRYABLE；failedCacheHit=false；action=REACQUIRE_AVATAR；anchorHash=${anchorKey.take(12)}")
            val pending = pendingInboxIdentityCapture
            if (pending != null) return ContactIdentityCaptureRequestResult.IN_PROGRESS
        }
        return null
    }

    fun registerCapture(anchorKey: String, pending: PendingInboxIdentityCapture, onLog: (String) -> Unit): ContactIdentityCaptureRequestResult? {
        synchronized(inboxIdentityCaptureLock) {
            if (anchorKey in failedInboxIdentityCaptureKeys) {
                onLog("IDENTITY_CAPTURE_BLOCKED result=IDENTITY_CAPTURE_BLOCKED；reason=EXPLICIT_IDENTITY_CONFLICT；failedCacheHit=true；action=SKIP_CURRENT_TARGET；anchorHash=${anchorKey.take(12)}")
                return ContactIdentityCaptureRequestResult.REJECTED
            }
            if (pendingInboxIdentityCapture != null) {
                return ContactIdentityCaptureRequestResult.IN_PROGRESS
            }
            identityReturnReinspectionKey = null
            pendingInboxIdentityCapture = pending
        }
        return null
    }
}
