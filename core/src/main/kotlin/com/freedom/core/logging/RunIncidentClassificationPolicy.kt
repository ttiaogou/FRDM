package com.freedom.core.logging

import java.security.MessageDigest

/** Diagnostic-only interpretation. These labels MUST NOT drive task state or recovery. */
enum class RunIncidentKind { NORMAL, RETRYABLE, CONTINUOUS_FAILURE, UNKNOWN, SEVERE, CRASH }
enum class RunIncidentCaptureTier { NONE, CONTEXT, SUMMARY, FULL }

data class RunIncidentClassification(
    val kind: RunIncidentKind,
    val captureTier: RunIncidentCaptureTier,
    val evidenceReason: String,
    val signature: String = "",
    val consecutiveFailures: Long = 1L
)

/** Stable, diagnostic-only identity for one class of producer failure. */
data class RunIncidentSignature(val value: String) {
    init { require(value.matches(Regex("[a-f0-9]{64}"))) }
}

/** Classify existing producer evidence without altering the legacy incident trigger gate. */
object RunIncidentClassificationPolicy {
    fun signature(event: RunDiagnosticEvent): RunIncidentSignature {
        // Deliberately omit timestamps, sequence, message and payload. The digest
        // keeps bounded metadata free of raw IDs or user text while preserving
        // distinctions needed to reset a diagnostic streak.
        val material = listOf(
            event.component, event.eventType, event.level.name, event.reason.orEmpty(),
            event.result.orEmpty()
        ).joinToString("\u001f")
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(material.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return RunIncidentSignature(digest)
    }

    fun classify(event: RunDiagnosticEvent, occurrences: Long = 1L): RunIncidentClassification {
        val category = when {
            event.eventType == "previous_run_recovered_uncleanly" ||
                event.result == "ABORTED_UNCLEANLY" ||
                event.eventType.contains("PROCESS_CRASH", ignoreCase = true) ->
                RunIncidentKind.CRASH
            // UNKNOWN is a distinct evidence class even if its producer uses ERROR.
            event.eventType.contains("UNKNOWN", ignoreCase = true) ||
                event.reason.orEmpty().contains("UNKNOWN", ignoreCase = true) ||
                event.result.orEmpty().contains("UNKNOWN", ignoreCase = true) ->
                RunIncidentKind.UNKNOWN
            event.level == RunLogLevel.FATAL || event.level == RunLogLevel.ERROR ->
                RunIncidentKind.SEVERE
            // occurrences comes from consecutive, same-signature observations; the
            // evidence store resets it on an explicit recovery or identity change.
            RunIncidentEvidencePolicy.isBrowseAdmissionTrigger(event) ||
                (occurrences >= 3L && event.level == RunLogLevel.WARN) ->
                RunIncidentKind.CONTINUOUS_FAILURE
            event.level == RunLogLevel.WARN ->
                RunIncidentKind.RETRYABLE
            else -> RunIncidentKind.NORMAL
        }
        val tier = when (category) {
            RunIncidentKind.NORMAL -> RunIncidentCaptureTier.NONE
            // A read that actually blocked an owned business visit needs live evidence
            // from its first occurrence, not only after its retry budget is exhausted.
            RunIncidentKind.RETRYABLE -> if (RunIncidentEvidencePolicy.isMessageReadBlocked(event) ||
                RunIncidentEvidencePolicy.isTextSendDispatchBlocked(event) ||
                RunIncidentEvidencePolicy.hasOwnedPageFaultIngressEvidence(event))
                RunIncidentCaptureTier.SUMMARY else RunIncidentCaptureTier.CONTEXT
            RunIncidentKind.CONTINUOUS_FAILURE, RunIncidentKind.UNKNOWN ->
                RunIncidentCaptureTier.SUMMARY
            RunIncidentKind.SEVERE, RunIncidentKind.CRASH -> RunIncidentCaptureTier.FULL
        }
        return RunIncidentClassification(category, tier, "DIAGNOSTIC_ONLY",
            signature(event).value, occurrences.coerceAtLeast(1L))
    }
}
