package com.freedom.core.logging

import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.NodeTextCapture

/** Evidence association only: never authorizes a business operation or establishes causality. */
object RunIncidentEvidencePolicy {
    enum class Relation { SAME_TRACE, SAME_ACTION, SAME_TASK_PAGE, NEARBY_UNCORRELATED }

    fun triggerLevel(event: RunDiagnosticEvent): RunLogLevel? {
        if (RunDiagnosticAnalyzer.isPreviousRunRecoveryEvent(event) ||
            event.result == "DEDUPLICATED" || event.eventType == "event_dedup_summary" ||
            event.eventType in setOf("run_started", "run_finished")
        ) return null
        return when (event.level) {
            RunLogLevel.FATAL -> RunLogLevel.FATAL
            RunLogLevel.ERROR -> when {
                RunDiagnosticAnalyzer.isRuntimeFailureEvent(event) -> RunLogLevel.ERROR
                RunLogBudgetPolicy.isNonFatalQualityWarningMessage(event.message) -> RunLogLevel.WARN
                else -> null
            }
            RunLogLevel.WARN -> if (event.severitySource == RunLogSeveritySource.LEGACY_INFERRED &&
                RunLogBudgetPolicy.isRoutineLegacyObservation(event.message)) null else RunLogLevel.WARN
            else -> null
        }
    }

    /** Same bounded evidence budgets, with actual UNKNOWN/severe incidents ahead of
     * context-only warnings. Severity and task authority are never changed here. */
    fun capturePriority(event: RunDiagnosticEvent): Int =
        if (event.level == RunLogLevel.FATAL) RunIncidentCaptureTier.FULL.ordinal + 1
        else RunIncidentClassificationPolicy.classify(event).captureTier.ordinal

    /** Recovery opening uses the run generation; model/send requests have their own counters. */
    fun isRecoveryOpening(event: RunDiagnosticEvent): Boolean =
        event.severitySource == RunLogSeveritySource.PRODUCER_DECLARED &&
            event.component == "UnifiedRecovery" && event.eventType == "RECOVERY_TRANSACTION_OPENED"

    /** Only a producer's complete recovery-window ingress observation can establish
     * physical-window evidence when Activity is unavailable. It is not a page fingerprint. */
    fun hasWindowOnlyRecoveryEvidence(event: RunDiagnosticEvent): Boolean =
        isRecoveryOpening(event) &&
            event.inputOriginEvidence == "LIVE_WINDOW_AT_TRIGGER_INGRESS" &&
            event.requestGeneration != null && !event.packageName.isNullOrBlank() &&
            event.packageName != "UNKNOWN" && (event.windowId ?: -1) >= 0 &&
            event.pageGeneration != null && event.pageGeneration == event.windowGeneration &&
            event.activityClass.isNullOrBlank()

    /** Full producer window identity is enough to nominate a page-evidence read,
     * irrespective of the diagnostic category. Never infer a missing field. */
    fun hasPhysicalTriggerWindow(event: RunDiagnosticEvent): Boolean =
        event.severitySource == RunLogSeveritySource.PRODUCER_DECLARED &&
            !event.packageName.isNullOrBlank() && event.packageName != "UNKNOWN" &&
            (event.windowId ?: -1) >= 0 && (event.pageGeneration ?: -1L) >= 0L &&
            (event.windowGeneration == null || event.windowGeneration == event.pageGeneration) &&
            ((!event.activityClass.isNullOrBlank() && event.activityClass != "UNKNOWN") ||
                hasWindowOnlyRecoveryEvidence(event))

    /** Source admission is identical before queueing and at the writer boundary.
     * It is not incident linkage: capture time and exact transaction are checked separately.
     */
    fun isValidOcrSourceTree(source: OcrObservationContext, snapshot: AccessibilityTreeSnapshot): Boolean =
        snapshot.textCapture == NodeTextCapture.NONE && snapshot.nodes.size in 1..480 &&
            snapshot.window == source.window && snapshot.windowId == source.window.windowId &&
            snapshot.capturedAtEpochMs > 0L &&
            source.observationId.matches(Regex("[0-9a-f]{32}"))

    private fun known(value: String?, runId: String): String? =
        value?.takeUnless { it.isBlank() || it == runId ||
            it.equals("UNKNOWN", true) || it.equals("NONE", true) || it.equals("null", true) }

    /** Only explicit producer identities can merge or settle an incident. */
    data class TransactionKey(
        val runId: String, val taskId: String, val traceId: String,
        val generation: Long?, val family: String, val reason: String?
    )
    enum class Outcome { OPEN, RECOVERING, RESOLVED, UNRESOLVED, INTERRUPTED }

    /** One lifecycle vocabulary for all diagnostic incident owners. */
    object Lifecycle {
        val terminal: Set<Outcome> = setOf(Outcome.RESOLVED, Outcome.UNRESOLVED, Outcome.INTERRUPTED)
        val active: Set<Outcome> = setOf(Outcome.OPEN, Outcome.RECOVERING)

        fun isTerminal(state: Outcome?): Boolean = state in terminal
        fun canMerge(state: Outcome?): Boolean = state !in terminal

        fun advance(current: Outcome, observed: Outcome?): Outcome = when {
            observed == null -> current
            observed in terminal -> observed
            observed == Outcome.RECOVERING && current == Outcome.OPEN -> Outcome.RECOVERING
            observed == Outcome.RECOVERING -> Outcome.RECOVERING
            else -> current
        }
    }

    fun transactionKey(event: RunDiagnosticEvent): TransactionKey? {
        if (event.severitySource != RunLogSeveritySource.PRODUCER_DECLARED) return null
        val task = known(event.taskId, event.runId) ?: return null
        val trace = known(event.traceId, event.runId) ?: known(event.actionId, event.runId) ?: return null
        val family = when {
            event.component == "UnifiedRecovery" && event.eventType.startsWith("RECOVERY_TRANSACTION_") -> "RECOVERY"
            event.component == "AiModel" && event.eventType.startsWith("MODEL_") &&
                event.requestGeneration != null -> "MODEL"
            event.component == "AiSend" && event.eventType.startsWith("MESSAGE_SEND_") &&
                event.requestGeneration != null -> "SEND"
            event.inputOrigin == "OCR_BATCH_HASH" && event.requestGeneration != null &&
                trace.matches(Regex("[0-9a-f]{32}")) && event.observationId == trace &&
                event.captureId == trace && event.windowGeneration == event.pageGeneration &&
                event.windowId?.let { it >= 0 } == true && event.pageGeneration != null &&
                !event.packageName.isNullOrBlank() && !event.activityClass.isNullOrBlank() &&
                ((event.component == "OcrPlugin" && event.eventType == "ocr_plugin_diagnostic") ||
                    (event.component == "OcrManager" && event.eventType == "OCR_CLIENT_BINDER_CALL_FAILED") ||
                    (event.component == "ChatOcrEvidence" && event.eventType in setOf(
                        "DIAGNOSTIC_SCREENSHOT_OBSERVED", "DIAGNOSTIC_OCR_OBSERVED"))) -> "OCR"
            else -> "EVENT:${event.component}:${event.eventType}"
        }
        return TransactionKey(event.runId, task, trace, event.requestGeneration, family,
            if (family == "OCR") "${event.packageName}|${event.activityClass}|${event.windowId}|${event.pageGeneration}"
            else event.reason.takeIf { family.startsWith("EVENT:") })
    }

    /** A matching key is necessary but not sufficient: require an authoritative terminal event. */
    fun outcome(event: RunDiagnosticEvent, key: TransactionKey): Outcome? {
        if (transactionKey(event) != key) return null
        return when (key.family) {
            "RECOVERY" -> when {
                event.eventType == "RECOVERY_TRANSACTION_RESOLVED" && event.result == "ACTIVE" -> Outcome.RESOLVED
                event.eventType == "RECOVERY_TRANSACTION_INTERRUPTED" && event.result == "STOPPED_BY_USER" -> Outcome.INTERRUPTED
                event.eventType == "RECOVERY_TRANSACTION_PROGRESS" &&
                    event.result in setOf("RECOVERING", "VERIFYING", "RESUMING") -> Outcome.RECOVERING
                else -> null
            }
            "MODEL" -> when {
                event.eventType == "MODEL_REQUEST_FINISHED" && event.result == "SUCCEEDED" -> Outcome.RESOLVED
                event.eventType == "MODEL_REQUEST_FINISHED" && event.result == "CANCELLED" -> Outcome.INTERRUPTED
                event.eventType == "MODEL_REQUEST_FINISHED" && event.result == "FAILED" -> Outcome.UNRESOLVED
                event.eventType in setOf("MODEL_RETRY_SCHEDULED", "MODEL_RETRY_EXECUTING", "MODEL_ATTEMPT_STARTED") -> Outcome.RECOVERING
                else -> null
            }
            "OCR" -> if (event.eventType == "DIAGNOSTIC_OCR_OBSERVED" &&
                event.component == "ChatOcrEvidence") when (event.result) {
                "SUCCEEDED" -> Outcome.RESOLVED
                "FAILED", "PARTIAL" -> Outcome.UNRESOLVED
                "INVALIDATED" -> Outcome.INTERRUPTED
                else -> null
            } else null
            "SEND" -> when {
                event.eventType == "MESSAGE_SEND_COMPLETED" && event.result == "CONFIRMED" -> Outcome.RESOLVED
                event.eventType in setOf("MESSAGE_SEND_SUBMITTED", "MESSAGE_SEND_REHYDRATED", "MESSAGE_SEND_CONFIRMED") -> Outcome.RECOVERING
                else -> null
            }
            else -> null
        }
    }

    fun relation(trigger: RunDiagnosticEvent, candidate: RunDiagnosticEvent): Relation? {
        if (trigger.runId != candidate.runId || trigger.eventId == candidate.eventId) return null
        val task = known(trigger.taskId, trigger.runId)
        val otherTask = known(candidate.taskId, candidate.runId)
        if (task != null && otherTask != null && task != otherTask) return null
        val trace = known(trigger.traceId, trigger.runId)
        val otherTrace = known(candidate.traceId, candidate.runId)
        val action = known(trigger.actionId, trigger.runId)
        val otherAction = known(candidate.actionId, candidate.runId)
        val generationConflict = trigger.requestGeneration != null && candidate.requestGeneration != null &&
            trigger.requestGeneration != candidate.requestGeneration
        if (generationConflict) return null
        // Explicitly conflicting causal parents on the same producer key
        // are separate incident sources, not exact trace evidence.
        val triggerKey = transactionKey(trigger)
        if (triggerKey != null && triggerKey == transactionKey(candidate) &&
            trigger.parentEventId != null && candidate.parentEventId != null &&
            trigger.parentEventId != candidate.parentEventId) return null
        // Explicitly different request traces cannot be silently associated by page proximity.
        if (trace != null && otherTrace != null && trace != otherTrace) return null
        if (trace != null && trace == otherTrace &&
            (transactionKey(trigger)?.family == "OCR" || transactionKey(candidate)?.family == "OCR") &&
            transactionKey(trigger) != transactionKey(candidate)) return null
        if (trace != null && trace == otherTrace) return Relation.SAME_TRACE
        if (action != null && otherAction != null && action != otherAction) return null
        if (action != null && action == otherAction) return Relation.SAME_ACTION
        if (task != null && task == otherTask && trigger.windowId != null &&
            trigger.windowId == candidate.windowId && trigger.pageGeneration != null &&
            trigger.pageGeneration == candidate.pageGeneration
        ) return Relation.SAME_TASK_PAGE
        return Relation.NEARBY_UNCORRELATED
    }
}
