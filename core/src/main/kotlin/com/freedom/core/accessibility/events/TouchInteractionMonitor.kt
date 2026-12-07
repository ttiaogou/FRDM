package com.freedom.core.accessibility.events

import com.freedom.core.logging.RunDiagnosticInput
import com.freedom.core.logging.RunLogCategory
import com.freedom.core.logging.RunLogLevel

/**
 * Observes system-delivered touch-interaction boundaries without claiming who originated them.
 * Accessibility's global touch boundary events have no trustworthy actor/injection provenance.
 * The monitor therefore reports observability and pairing only; it never emits PHYSICAL_USER.
 */
class TouchInteractionMonitor(
    private val onDiagnostic: (RunDiagnosticInput) -> Unit = {}
) {
    data class Snapshot(
        val startCount: Long,
        val endCount: Long,
        val orphanEndCount: Long,
        val duplicateStartCount: Long,
        val interactionActive: Boolean,
        val lastDurationMs: Long?
    )

    private val lock = Any()
    private var startCount = 0L
    private var endCount = 0L
    private var orphanEndCount = 0L
    private var duplicateStartCount = 0L
    private var activeStartEventTimeMs: Long? = null
    private var lastDurationMs: Long? = null
    private var sequence = 0L

    fun record(
        type: AccessibilityEventType,
        eventTimeMs: Long,
        callbackUptimeMs: Long,
        packageName: String?,
        windowId: Int
    ): Snapshot? {
        val line: String
        val boundary: String
        val result: Snapshot
        synchronized(lock) {
            sequence += 1L
            when (type) {
                AccessibilityEventType.TOUCH_INTERACTION_START -> {
                    boundary = "START"
                    startCount += 1L
                    val duplicateStart = activeStartEventTimeMs != null
                    if (duplicateStart) duplicateStartCount += 1L
                    activeStartEventTimeMs = eventTimeMs
                    lastDurationMs = null
                    line = "全局触摸监控[START]：seq=$sequence；eventTimeUptimeMs=$eventTimeMs；" +
                        "callbackUptimeMs=$callbackUptimeMs；package=${packageName.orEmpty().ifBlank { "SYSTEM/NULL" }}；" +
                        "windowId=$windowId；origin=UNKNOWN；actorProvenance=UNAVAILABLE；" +
                        "duplicateStart=$duplicateStart"
                }
                AccessibilityEventType.TOUCH_INTERACTION_END -> {
                    endCount += 1L
                    val startedAt = activeStartEventTimeMs
                    if (startedAt == null) {
                        boundary = "END_UNPAIRED"
                        orphanEndCount += 1L
                        lastDurationMs = null
                        line = "全局触摸监控[END_UNPAIRED]：seq=$sequence；eventTimeUptimeMs=$eventTimeMs；" +
                            "callbackUptimeMs=$callbackUptimeMs；package=${packageName.orEmpty().ifBlank { "SYSTEM/NULL" }}；" +
                            "windowId=$windowId；origin=UNKNOWN；actorProvenance=UNAVAILABLE"
                    } else {
                        boundary = "END"
                        lastDurationMs = (eventTimeMs - startedAt).coerceAtLeast(0L)
                        activeStartEventTimeMs = null
                        line = "全局触摸监控[END]：seq=$sequence；eventTimeUptimeMs=$eventTimeMs；" +
                            "callbackUptimeMs=$callbackUptimeMs；durationMs=$lastDurationMs；" +
                            "package=${packageName.orEmpty().ifBlank { "SYSTEM/NULL" }}；windowId=$windowId；" +
                            "origin=UNKNOWN；actorProvenance=UNAVAILABLE"
                    }
                }
                else -> return null
            }
            result = snapshotLocked()
        }
        // Preserve the former warning/capture admission for UNKNOWN provenance.
        // The producer owns the boundary fact; the display text is not parsed.
        emit(RunDiagnosticInput(
            eventType = "GLOBAL_TOUCH_BOUNDARY", level = RunLogLevel.WARN,
            category = RunLogCategory.INPUT, component = "TouchInteractionMonitor",
            message = line, result = "WARNING_OR_UNCERTAIN", reason = boundary,
            packageName = packageName?.takeIf { it.isNotBlank() }, windowId = windowId,
            inputOrigin = InputOrigin.UNKNOWN.name,
            inputOriginEvidence = "GLOBAL_TOUCH_EVENT_WITHOUT_ACTOR_PROVENANCE"
        ))
        return result
    }

    fun snapshot(): Snapshot = synchronized(lock) { snapshotLocked() }

    fun appendSummary(reason: String, category: RunLogCategory = RunLogCategory.INPUT) {
        val state = snapshot()
        emit(RunDiagnosticInput(
            eventType = "GLOBAL_TOUCH_SUMMARY", level = RunLogLevel.INFO,
            category = category, component = "TouchInteractionMonitor", reason = reason,
            message = "全局触摸监控[SUMMARY]：reason=$reason；start=${state.startCount}；end=${state.endCount}；" +
                "unpairedEnd=${state.orphanEndCount}；duplicateStart=${state.duplicateStartCount}；" +
                "interactionActive=${state.interactionActive}；lastDurationMs=${state.lastDurationMs ?: "NONE"}；" +
                "physicalUserConfirmed=0；externalInjectedConfirmed=0"
        ))
    }

    fun reset(reason: String) {
        val previous = snapshot()
        synchronized(lock) {
            startCount = 0L
            endCount = 0L
            orphanEndCount = 0L
            duplicateStartCount = 0L
            activeStartEventTimeMs = null
            lastDurationMs = null
            sequence = 0L
        }
        emit(RunDiagnosticInput(
            eventType = "GLOBAL_TOUCH_RESET", level = RunLogLevel.INFO,
            category = RunLogCategory.INPUT, component = "TouchInteractionMonitor", reason = reason,
            message = "全局触摸监控[RESET]：reason=$reason；previousStart=${previous.startCount}；" +
                "previousEnd=${previous.endCount}；previousActive=${previous.interactionActive}"
        ))
    }

    private fun emit(input: RunDiagnosticInput) {
        runCatching { onDiagnostic(input) }
    }

    private fun snapshotLocked() = Snapshot(
        startCount = startCount,
        endCount = endCount,
        orphanEndCount = orphanEndCount,
        duplicateStartCount = duplicateStartCount,
        interactionActive = activeStartEventTimeMs != null,
        lastDurationMs = lastDurationMs
    )

}
