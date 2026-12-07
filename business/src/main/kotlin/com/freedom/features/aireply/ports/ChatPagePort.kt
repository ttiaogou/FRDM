package com.freedom.features.aireply.ports

/** Gesture callback evidence is not page proof or a UI lease. */
enum class MessageWorkAreaNavigationOutcome {
    COMPLETED,
    DEFERRED_NOT_DISPATCHED,
    UNCONFIRMED
}

interface ChatPagePort {
    /** Returns whether the active social adapter owns the supplied selected package. */
    fun supportsTargetPackage(packageName: String): Boolean

    fun inspectChatPage(): ChatPageSnapshot

    /**
     * Verifies and enters the selected social app's message work area before AI scheduling.
     * Implementations must use a freshly verified, app-specific navigation target; a default
     * no-op keeps platform-neutral test adapters and unsupported social adapters compatible.
     */
    fun ensureMessageWorkArea(): Boolean = true

    /**
     * Optional completion signal for a submitted Message-tab gesture.
     * The overload keeps existing adapters compatible; only a concrete adapter can report
     * an actual dispatch outcome. A missing callback must never be assumed completed.
     */
    fun ensureMessageWorkArea(onGestureOutcome: (MessageWorkAreaNavigationOutcome) -> Unit): Boolean =
        ensureMessageWorkArea()

    /**
     * True when the adapter exposes a stable Message-tab anchor and the runtime can verify the
     * resulting inbox viewport against that anchor using fresh page snapshots. Adapters without
     * this evidence retain the legacy entry contract and must not claim positional verification.
     */
    fun supportsVerifiedMessageWorkAreaNavigation(): Boolean = false

    fun refreshKnownChatRegions(previous: ChatPageSnapshot): ChatRegionSnapshot

}
