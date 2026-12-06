package com.freedom.core.logging

import com.freedom.core.accessibility.api.AccessibilityTreeSnapshot
import com.freedom.core.accessibility.api.NodeTextCapture
import com.freedom.core.accessibility.api.WindowRef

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

    /** Explicit blocked admission, not an inferred warning or an ordinary OCR wait. */
    fun isMessageReadBlocked(event: RunDiagnosticEvent): Boolean =
        event.severitySource == RunLogSeveritySource.PRODUCER_DECLARED &&
            event.component == "AiReplyMessageRead" && event.eventType == "AI_MESSAGE_READ_BLOCKED" &&
            event.inputOrigin == "MESSAGE_READ_ADMISSION" && event.result == "READ_BLOCKED" &&
            event.level == RunLogLevel.WARN

    /** Actual pre-platform refusal of a text-send command, not a queued gesture or receipt. */
    fun isTextSendDispatchBlocked(event: RunDiagnosticEvent): Boolean =
        event.severitySource == RunLogSeveritySource.PRODUCER_DECLARED &&
            event.component == "AiTextSendAdmission" && event.eventType == "TEXT_SEND_DISPATCH_BLOCKED" &&
            event.inputOrigin == "TEXT_SEND_ADMISSION" && event.result == "NOT_DISPATCHED" &&
            event.level == RunLogLevel.WARN && event.actionId?.startsWith("momo-send-") == true &&
            event.actionId == event.traceId &&
            event.taskId in setOf("AI_REPLY_PRIVATE_MESSAGES", "AI_REPLY_RECEIVED_GREETINGS")

    /** Recovery opening uses the run generation; model/send requests have their own counters. */
    fun isRecoveryOpening(event: RunDiagnosticEvent): Boolean =
        event.severitySource == RunLogSeveritySource.PRODUCER_DECLARED &&
            event.component == "UnifiedRecovery" && event.eventType == "RECOVERY_TRANSACTION_OPENED"

    /** The terminal producer must name the actual recovery target before a capture can be queued. */
    fun isExactRecoveryCaptureTarget(event: RunDiagnosticEvent): Boolean =
        event.component == "UnifiedRecovery" && event.eventType == "RECOVERY_TRANSACTION_RESOLVED" &&
            event.result == "ACTIVE" && event.requestGeneration != null &&
            !event.observationId.isNullOrBlank() && hasPhysicalTriggerWindow(event)

    /** Only a producer's complete recovery-window ingress observation can establish
     * physical-window evidence when Activity is unavailable. It is not a page fingerprint. */
    fun hasWindowOnlyRecoveryEvidence(event: RunDiagnosticEvent): Boolean =
        isRecoveryOpening(event) &&
            event.inputOriginEvidence == "LIVE_WINDOW_AT_TRIGGER_INGRESS" &&
            event.requestGeneration != null && !event.packageName.isNullOrBlank() &&
            event.packageName != "UNKNOWN" && (event.windowId ?: -1) >= 0 &&
            event.pageGeneration != null && event.pageGeneration == event.windowGeneration &&
            event.activityClass.isNullOrBlank()

    /** Only exact typed physical-window triggers may retain evidence without Activity.
     * This rule is diagnostic-only and grants no gesture or page authority. */
    fun hasTextSendTriggerWindowEvidence(event: RunDiagnosticEvent): Boolean =
        isTextSendDispatchBlocked(event) &&
            event.inputOriginEvidence == "LIVE_WINDOW_AT_TRIGGER_INGRESS" &&
            event.requestGeneration != null && !event.packageName.isNullOrBlank() &&
            event.packageName != "UNKNOWN" && (event.windowId ?: -1) >= 0 &&
            event.pageGeneration != null && event.pageGeneration == event.windowGeneration

    private const val BROWSE_CARD_ADMISSION = "BROWSE_CARD_ADMISSION"
    private val browseAdmissionFaultResults = setOf("CONTINUOUS_NO_PROGRESS", "CONTINUATION_FAILED")

    private fun isBrowseAdmissionIdentity(component: String, eventType: String, taskId: String?,
                                          generation: Long?, trace: String?): Boolean =
        component == "AccountBrowseRuntime" && eventType == BROWSE_CARD_ADMISSION &&
            taskId == "ACCOUNT_BROWSE" && generation != null &&
            trace?.startsWith("browse-card:$generation:") == true

    fun isBrowseAdmissionTrigger(input: RunDiagnosticInput): Boolean =
        isBrowseAdmissionIdentity(input.component, input.eventType, input.taskId,
            input.requestGeneration, input.traceId) &&
            input.level == RunLogLevel.WARN && input.result in browseAdmissionFaultResults

    fun isBrowseAdmissionTrigger(event: RunDiagnosticEvent): Boolean =
        event.severitySource == RunLogSeveritySource.PRODUCER_DECLARED &&
            isBrowseAdmissionIdentity(event.component, event.eventType, event.taskId,
                event.requestGeneration, event.traceId) &&
            event.level == RunLogLevel.WARN && event.result in browseAdmissionFaultResults

    private val nearbyFaultTypes = setOf("NEARBY_PAGE_ROUTE_UNKNOWN", "NEARBY_ACTION_OUTCOME_UNKNOWN",
        "NEARBY_RECOVERY_RETURN_UNAVAILABLE", "NEARBY_DECISION_BLOCKED")

    private fun nearbyFaultIdentity(component: String, eventType: String, taskId: String?): Boolean =
        component == "NearbyBrowseRuntime" && eventType in nearbyFaultTypes && taskId == "NEARBY_BROWSE"

    fun isNearbyPageFaultTrigger(input: RunDiagnosticInput): Boolean =
        nearbyFaultIdentity(input.component, input.eventType, input.taskId) &&
            input.level == RunLogLevel.WARN

    fun isNearbyPageFaultTrigger(event: RunDiagnosticEvent): Boolean =
        event.severitySource == RunLogSeveritySource.PRODUCER_DECLARED &&
            nearbyFaultIdentity(event.component, event.eventType, event.taskId) &&
            event.level == RunLogLevel.WARN

    /** Both admission owners must retain the actual producer window, not a later replacement. */
    fun verifyNearbyPageFaultWindow(input: RunDiagnosticInput, window: WindowRef): RunDiagnosticInput =
        if (isNearbyPageFaultTrigger(input) && input.requestGeneration != null &&
            input.evidenceMissingReason == null) verifySuppliedPageFaultWindow(input, window) else input

    /** The producer's actual scan/failure window must still match at owned ingress.
     * Never acquire a replacement window for a missing/stale scan. */
    fun verifyBrowseAdmissionWindow(input: RunDiagnosticInput, window: WindowRef): RunDiagnosticInput =
        if (isBrowseAdmissionTrigger(input)) verifySuppliedPageFaultWindow(input, window) else input

    private fun verifySuppliedPageFaultWindow(input: RunDiagnosticInput, window: WindowRef): RunDiagnosticInput =
        if (window.windowId >= 0 && window.generation >= 0L &&
            window.packageName.isNotBlank() && window.packageName != "UNKNOWN" &&
            input.windowId == window.windowId && input.pageGeneration == window.generation &&
            input.windowGeneration == window.generation && input.packageName == window.packageName &&
            input.activityClass == window.activityClass &&
            input.inputOrigin == null && input.inputOriginEvidence == null)
            input.copy(inputOrigin = "PAGE_FAULT_TRIGGER_WINDOW",
                inputOriginEvidence = "LIVE_WINDOW_AT_TRIGGER_INGRESS")
        else input

    fun hasOwnedBrowseAdmissionEvidence(event: RunDiagnosticEvent): Boolean =
        isBrowseAdmissionTrigger(event) && event.inputOrigin == "PAGE_FAULT_TRIGGER_WINDOW" &&
            event.inputOriginEvidence == "LIVE_WINDOW_AT_TRIGGER_INGRESS" &&
            !event.packageName.isNullOrBlank() && event.packageName != "UNKNOWN" &&
            (event.windowId ?: -1) >= 0 && event.pageGeneration != null &&
            event.pageGeneration == event.windowGeneration

    private val pageFaultCategories = setOf(RunLogCategory.NAVIGATION, RunLogCategory.GESTURE,
        RunLogCategory.TASK, RunLogCategory.INPUT)

    /** Only an explicitly scoped typed failure may acquire a diagnostic window at ingress.
     * Existing OCR/model/send evidence and producer-supplied identity are never overwritten.
     * The Android registration must independently check the live run and lease.
     */
    fun isPageFaultIngressCandidate(input: RunDiagnosticInput): Boolean =
        !isBrowseAdmissionTrigger(input) && !isNearbyPageFaultTrigger(input) &&
            input.level in setOf(RunLogLevel.WARN, RunLogLevel.ERROR, RunLogLevel.FATAL) &&
            input.category in pageFaultCategories &&
            input.component !in setOf("AiModel", "AiSend", "OcrManager", "OcrPlugin", "ChatOcrEvidence",
                "AiReplyMessageRead", "AiTextSendAdmission", "UnifiedRecovery") &&
            input.requestGeneration != null && !input.taskId.isNullOrBlank() &&
            input.taskId !in setOf("UNKNOWN", "NONE") &&
            input.windowId == null && input.pageGeneration == null && input.windowGeneration == null &&
            input.packageName == null && input.activityClass == null &&
            input.inputOrigin == null && input.inputOriginEvidence == null &&
            input.evidencePhase == null && input.capturedAtEpochMs == null

    fun attachPageFaultIngressWindow(input: RunDiagnosticInput, window: WindowRef): RunDiagnosticInput =
        if (isPageFaultIngressCandidate(input) && window.packageName.isNotBlank() &&
            window.packageName != "UNKNOWN" && window.windowId >= 0 && window.generation >= 0L
        ) input.copy(packageName = window.packageName, activityClass = window.activityClass,
            windowId = window.windowId, pageGeneration = window.generation,
            windowGeneration = window.generation, inputOrigin = "PAGE_FAULT_TRIGGER_WINDOW",
            inputOriginEvidence = "LIVE_WINDOW_AT_TRIGGER_INGRESS")
        else input

    fun hasOwnedPageFaultIngressEvidence(event: RunDiagnosticEvent): Boolean =
        hasOwnedBrowseAdmissionEvidence(event) || (!isBrowseAdmissionTrigger(event) &&
        event.severitySource == RunLogSeveritySource.PRODUCER_DECLARED &&
            event.level in setOf(RunLogLevel.WARN, RunLogLevel.ERROR, RunLogLevel.FATAL) &&
            event.category in pageFaultCategories &&
            event.inputOrigin == "PAGE_FAULT_TRIGGER_WINDOW" &&
            event.inputOriginEvidence == "LIVE_WINDOW_AT_TRIGGER_INGRESS" &&
            event.requestGeneration != null && event.taskId !in setOf("", "UNKNOWN", "NONE", event.runId) &&
            !event.packageName.isNullOrBlank() && event.packageName != "UNKNOWN" &&
            (event.windowId ?: -1) >= 0 && event.pageGeneration != null &&
            event.pageGeneration == event.windowGeneration)

    fun hasWindowOnlyTriggerEvidence(event: RunDiagnosticEvent): Boolean =
        hasWindowOnlyRecoveryEvidence(event) ||
            ((hasTextSendTriggerWindowEvidence(event) || hasOwnedPageFaultIngressEvidence(event)) && event.activityClass.isNullOrBlank())

    /** Full producer window identity is enough to nominate a page-evidence read,
     * irrespective of the diagnostic category. Never infer a missing field. */
    fun hasPhysicalTriggerWindow(event: RunDiagnosticEvent): Boolean =
        // Recheck observations belong to the original read incident, not a new live scene.
        (!isMessageReadBlocked(event) || event.inputOriginEvidence == "FAULT_AT_TRIGGER") &&
            (!isTextSendDispatchBlocked(event) || hasTextSendTriggerWindowEvidence(event)) &&
            (!isBrowseAdmissionTrigger(event) || hasOwnedBrowseAdmissionEvidence(event)) &&
            (!isNearbyPageFaultTrigger(event) || hasOwnedPageFaultIngressEvidence(event)) &&
            event.severitySource == RunLogSeveritySource.PRODUCER_DECLARED &&
            !event.packageName.isNullOrBlank() && event.packageName != "UNKNOWN" &&
            (event.windowId ?: -1) >= 0 && (event.pageGeneration ?: -1L) >= 0L &&
            (event.windowGeneration == null || event.windowGeneration == event.pageGeneration) &&
            ((!event.activityClass.isNullOrBlank() && event.activityClass != "UNKNOWN") ||
                hasWindowOnlyTriggerEvidence(event))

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

    /** Export delivery is a non-page transaction, not a fault of the foreground business.
     * Only the explicit typed producer may select this evidence disposition.
     */
    fun isNonPageExport(event: RunDiagnosticEvent): Boolean =
        event.severitySource == RunLogSeveritySource.PRODUCER_DECLARED &&
            event.component == "CollectionExport" && event.taskId == "COLLECTION_EXPORT" &&
            event.category == RunLogCategory.ARCHIVE && event.eventType.startsWith("EXPORT_") &&
            event.windowId == null && event.pageGeneration == null && event.windowGeneration == null &&
            event.packageName == null && event.activityClass == null

    fun transactionKey(event: RunDiagnosticEvent): TransactionKey? {
        if (event.severitySource != RunLogSeveritySource.PRODUCER_DECLARED) return null
        val task = known(event.taskId, event.runId) ?: return null
        val trace = known(event.traceId, event.runId) ?: known(event.actionId, event.runId) ?: return null
        val family = when {
            isNonPageExport(event) &&
                trace.matches(Regex("export-[0-9]{8}-[0-9]{6}-[0-9]{3}")) &&
                event.requestId == trace && event.actionId == trace -> "EXPORT"
            isBrowseAdmissionIdentity(event.component, event.eventType, event.taskId,
                event.requestGeneration, trace) -> "BROWSE_CARD_ADMISSION"
            event.component == "NearbyBrowseRuntime" && task == "NEARBY_BROWSE" &&
                event.requestGeneration != null && trace.startsWith("nearby-route:${event.requestGeneration}:") &&
                event.eventType in setOf("NEARBY_PAGE_ROUTE_UNKNOWN", "NEARBY_ROUTE_RECOGNIZED") -> "NEARBY_ROUTE"
            event.component == "UnifiedRecovery" && event.eventType.startsWith("RECOVERY_TRANSACTION_") -> "RECOVERY"
            event.component == "AiModel" && event.eventType.startsWith("MODEL_") &&
                event.requestGeneration != null -> "MODEL"
            event.component == "AiSend" && event.eventType.startsWith("MESSAGE_SEND_") &&
                event.requestGeneration != null -> "SEND"
            hasTextSendTriggerWindowEvidence(event) -> "TEXT_SEND_ADMISSION"
            event.component == "AiReplyMessageRead" && event.inputOrigin == "MESSAGE_READ_ADMISSION" &&
                event.eventType in setOf("AI_MESSAGE_READ_BLOCKED", "AI_MESSAGE_READ_ADMITTED", "AI_MESSAGE_READ_INTERRUPTED") &&
                event.requestGeneration != null && (event.windowId ?: -1) >= 0 &&
                event.pageGeneration != null && event.pageGeneration == event.windowGeneration &&
                !event.packageName.isNullOrBlank() && !event.activityClass.isNullOrBlank() -> "MESSAGE_READ"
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
            if (family in setOf("OCR", "MESSAGE_READ", "TEXT_SEND_ADMISSION")) "${event.packageName}|${event.activityClass}|${event.windowId}|${event.pageGeneration}"
            else event.reason.takeIf { family.startsWith("EVENT:") })
    }

    private fun hasPhysicalRouteObservation(event: RunDiagnosticEvent): Boolean =
        !event.packageName.isNullOrBlank() && event.packageName != "UNKNOWN" &&
            (event.windowId ?: -1) >= 0 && event.pageGeneration != null &&
            event.pageGeneration == event.windowGeneration

    /** A matching key is necessary but not sufficient: require an authoritative terminal event. */
    fun outcome(event: RunDiagnosticEvent, key: TransactionKey): Outcome? {
        if (transactionKey(event) != key) return null
        return when (key.family) {
            "EXPORT" -> when {
                event.eventType == "EXPORT_COMPLETED" && event.result == "SUCCEEDED" -> Outcome.RESOLVED
                event.eventType == "EXPORT_COMPLETED" && event.result == "PARTIAL" -> Outcome.UNRESOLVED
                event.eventType == "EXPORT_CANCELLED" && event.result == "CANCELLED" -> Outcome.INTERRUPTED
                event.eventType == "EXPORT_RETRY_REQUESTED" && event.result == "SUCCEEDED" -> Outcome.RECOVERING
                else -> null
            }
            "BROWSE_CARD_ADMISSION" -> when {
                event.result == "DETAIL_CONFIRMED" && event.level == RunLogLevel.INFO -> Outcome.RESOLVED
                event.result == "INTERRUPTED" && event.level == RunLogLevel.INFO -> Outcome.INTERRUPTED
                else -> null
            }
            "NEARBY_ROUTE" -> if (event.eventType == "NEARBY_ROUTE_RECOGNIZED" &&
                event.level == RunLogLevel.INFO && event.result == "ROUTE_RECOGNIZED" &&
                event.reason == "FRESH_ROUTE_CONFIRMED" && hasPhysicalRouteObservation(event))
                Outcome.RESOLVED else null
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
            "MESSAGE_READ" -> when {
                event.eventType == "AI_MESSAGE_READ_ADMITTED" && event.result == "READ_ADMITTED" &&
                    event.inputOriginEvidence == "FRESH_ADMISSION_VERIFIED" -> Outcome.RESOLVED
                event.eventType == "AI_MESSAGE_READ_INTERRUPTED" && event.result == "VISIT_RETIRED" -> Outcome.INTERRUPTED
                else -> null
            }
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
            (transactionKey(trigger)?.family in setOf("OCR", "MESSAGE_READ", "TEXT_SEND_ADMISSION") ||
                transactionKey(candidate)?.family in setOf("OCR", "MESSAGE_READ", "TEXT_SEND_ADMISSION")) &&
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
