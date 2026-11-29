"""D02-R1..R6: exact reviewed source migration and permanent boundaries.

All prior protected implementation SHA pins remain required after inverse restoration.
No business, gesture, page fingerprint or test exemption.
"""
import unittest
from pathlib import Path
from tools.architecture.test_pp_r00_freeze import git_blob

ROOT = Path(__file__).resolve().parents[2]
EXPORT_PATH = "app/src/main/java/com/freedom/data/RunIncidentAiExport.kt"
EXPORT_PREDECESSOR = "a218d68b2203a5a4b3279dc8ecefe1dcf25444eb"
EXPORT_SUCCESSOR = "2ae3dfa0310f7be9ec9e3a3f4bb4a5e7fe86fa78"
EXPORT_LINK_PREDECESSOR = "52e55b88be4e0ba2e3e9e691d28f3ee70ed4a097"
EXPORT_LINK_EDITS = [
    ("                    .put(\"artifactStorage\", if (saved != null) \"ORIGINAL_SESSION_SAMPLE_ARCHIVE\"\n                        else \"NOT_STORED_IN_DIAGNOSTIC_RUN\")",
     "                    .put(\"artifactStorage\", if (saved != null) \"SESSION_SAMPLE_ARCHIVE_REFERENCE_UNVERIFIED\"\n                        else \"NOT_STORED_IN_DIAGNOSTIC_RUN\")\n                    .put(\"attachmentStatus\", when {\n                        saved != null -> \"REFERENCE_ONLY\"\n                        event.optString(\"result\") == \"MISSING\" -> \"CAPTURE_MISSING\"\n                        else -> \"CALLBACK_ONLY\"\n                    })"),
    ("        return screenshots to ocr\n    }\n\n    private fun sha256File(file: File): String {",
     "        for (index in 0 until ocr.length()) {\n            val result = ocr.getJSONObject(index)\n            val observation = result.getString(\"observationId\")\n            val candidates = (0 until screenshots.length()).map(screenshots::getJSONObject).filter {\n                it.getString(\"observationId\") == observation &&\n                    it.getString(\"status\") in setOf(\"SAVED\", \"PRESENT_NOT_STORED\") &&\n                    it.getLong(\"eventSequence\") < result.getLong(\"eventSequence\")\n            }\n            val screenshot = candidates.singleOrNull()\n            result.put(\"screenshotLinkStatus\", when {\n                screenshot != null -> \"SAME_BATCH_CALLBACK\"\n                candidates.isEmpty() -> \"MISSING_CAPTURE_CALLBACK\"\n                else -> \"AMBIGUOUS_CAPTURE_CALLBACK\"\n            })\n            result.put(\"screenshotEventSequence\", screenshot?.getLong(\"eventSequence\") ?: JSONObject.NULL)\n        }\n        return screenshots to ocr\n    }\n\n    private fun sha256File(file: File): String {"),
]
EXPORT_FOLLOWUP_EDITS = [
    ("                if (relation !in setOf(\"SAME_TRACE\", \"TRIGGER\") &&\n                    observationId != triggerTraceId) return@forEach",
     "                if (relation !in setOf(\"SAME_TRACE\", \"TRIGGER\") ||\n                    observationId != triggerTraceId) return@forEach"),
    ("                        .put(\"eventSequence\", event.optLong(\"sequence\"))\n                        .put(\"phase\", if (event.optString(\"eventType\") == \"RECOVERY_TRANSACTION_RESOLVED\" &&",
     "                        .put(\"eventSequence\", event.optLong(\"sequence\"))\n                        .put(\"eventId\", event.opt(\"eventId\") ?: JSONObject.NULL)\n                        .put(\"eventType\", event.opt(\"eventType\") ?: JSONObject.NULL)\n                        .put(\"traceId\", event.opt(\"traceId\") ?: JSONObject.NULL)\n                        .put(\"actionId\", event.opt(\"actionId\") ?: JSONObject.NULL)\n                        .put(\"phase\", if (event.optString(\"eventType\") == \"RECOVERY_TRANSACTION_RESOLVED\" &&"),
]
STORE_PATH = "app/src/main/java/com/freedom/data/RunIncidentEvidenceStore.kt"
STORE_SUCCESSOR = "6ca30510427539ac693e27a1ce07c8b92725e882"
STORE_C1_PREDECESSOR = "5a56d042a8d969847590548abf63f5164e0afba2"
STORE_C1_EDITS = [
    [
        "    // Pure diagnostic streak; resets on explicit terminal evidence and signature change.\n    private var lastFailureSignature: String? = null\n    private var consecutiveFailures = 0L\n    private var lastFailureElapsedMs = 0L",
        "    // Writer-owned, bounded streaks. Only explicitly identified transactions can\n    // accumulate failures or clear their own streak on authoritative terminal proof.\n    private data class FailureStreak(val signature: Pair<String, String?>, val count: Long, val elapsedMs: Long)\n    private val failureStreaks = linkedMapOf<TransactionKey, FailureStreak>()"
    ],
    [
        "        val signature = level?.let {\n            listOf(event.taskId, event.traceId, event.component, event.eventType,\n                event.reason.orEmpty()).joinToString(\"|\")\n        }\n        if (signature == null) {\n            if (event.result in setOf(\"ACTIVE\", \"CONFIRMED\", \"SUCCEEDED\", \"RESOLVED\") ||\n                event.eventType == \"run_finished\") {\n                lastFailureSignature = null\n                consecutiveFailures = 0L\n            }\n        } else {\n            consecutiveFailures = if (signature == lastFailureSignature &&\n                event.elapsedRealtimeMs - lastFailureElapsedMs in 0L..WINDOW_MS)\n                (consecutiveFailures + 1L).coerceAtMost(999L) else 1L\n            lastFailureSignature = signature\n            lastFailureElapsedMs = event.elapsedRealtimeMs\n        }\n",
        "        failureStreaks.entries.removeAll { (_, streak) ->\n            event.elapsedRealtimeMs - streak.elapsedMs > WINDOW_MS\n        }\n        val terminal = key?.let { RunIncidentEvidencePolicy.outcome(event, it) }\n        if (terminal in setOf(Outcome.RESOLVED, Outcome.INTERRUPTED, Outcome.UNRESOLVED)) {\n            if (key != null) failureStreaks.remove(key)\n        }\n        val consecutiveFailures = if (level != null && key != null &&\n            terminal !in setOf(Outcome.RESOLVED, Outcome.INTERRUPTED, Outcome.UNRESOLVED)) {\n            val signature = event.eventType to event.reason\n            val previous = failureStreaks.remove(key)\n            val count = if (previous != null && previous.signature == signature &&\n                event.elapsedRealtimeMs - previous.elapsedMs in 0L..WINDOW_MS)\n                (previous.count + 1L).coerceAtMost(999L) else 1L\n            if (failureStreaks.size >= MAX_FAILURE_STREAKS) {\n                failureStreaks.remove(failureStreaks.keys.first())\n            }\n            failureStreaks[key] = FailureStreak(signature, count, event.elapsedRealtimeMs)\n            count\n        } else 1L\n"
    ],
    [
        "        byKey.clear()\n",
        "        byKey.clear()\n        failureStreaks.clear()\n"
    ],
    [
        "        private const val WINDOW_MS = 30_000L\n",
        "        private const val WINDOW_MS = 30_000L\n        private const val MAX_FAILURE_STREAKS = 64\n"
    ]
]
STORE_FOLLOWUP_EDITS = [
    ("        val endReason: String = \"NONE\"\n    )",
     "        val endReason: String = \"NONE\",\n        val recoveryConfirmedAt: Long? = null\n    )"),
    ("            val signatureMaterial = listOf(taskId, runGeneration.toString(), reason,\n                stopReason, snapshot.truncated.toString(), structure).joinToString(\"|\")",
     "            val matched = transactions.asReversed().firstOrNull { previous ->\n                previous.trigger.taskId == taskId &&\n                    previous.trigger.windowId == snapshot.windowId &&\n                    previous.trigger.pageGeneration == snapshot.window.generation &&\n                    snapshot.capturedAtEpochMs - previous.trigger.timestampEpochMs in 0L..WINDOW_MS\n            }\n            val recoveryConfirmedAt = matched?.transaction?.recoveryConfirmedAt\n                ?.takeIf { snapshot.capturedAtEpochMs > it }\n            val signatureMaterial = listOf(taskId, runGeneration.toString(), reason,\n                stopReason, snapshot.truncated.toString(), structure).joinToString(\"|\") +\n                if (recoveryConfirmedAt != null) \"|POST_RECOVERY|${matched?.trigger?.sequence}\" else \"\""),
    ("                val matched = transactions.asReversed().firstOrNull { previous ->\n                    previous.trigger.taskId == taskId &&\n                        previous.trigger.windowId == snapshot.windowId &&\n                        previous.trigger.pageGeneration == snapshot.window.generation &&\n                        snapshot.capturedAtEpochMs - previous.trigger.timestampEpochMs in 0L..WINDOW_MS\n                }\n                val latestSameTask = transactions.asReversed().firstOrNull { it.trigger.taskId == taskId }",
     "                val latestSameTask = transactions.asReversed().firstOrNull { it.trigger.taskId == taskId }"),
    ("                val phase = if (matched == null) \"UNLINKED\" else if (\n                    snapshot.capturedAtEpochMs > matched.trigger.timestampEpochMs\n                ) \"POST_TRIGGER\" else \"AT_TRIGGER\"",
     "                val phase = when {\n                    matched == null -> \"UNLINKED\"\n                    recoveryConfirmedAt != null -> \"POST_RECOVERY\"\n                    snapshot.capturedAtEpochMs > matched.trigger.timestampEpochMs -> \"POST_TRIGGER\"\n                    else -> \"AT_TRIGGER\"\n                }"),
    ("                    endReason = when (outcome) {",
     "                    recoveryConfirmedAt = if (outcome == Outcome.RESOLVED &&\n                        key.family == \"RECOVERY\" && event.timestampEpochMs >= matching.trigger.timestampEpochMs\n                    ) event.timestampEpochMs else prior.recoveryConfirmedAt,\n                    endReason = when (outcome) {"),
]
SOURCE = {
  "core/src/main/kotlin/com/freedom/core/logging/RunIncidentClassificationPolicy.kt": [
    "2f1c2a655119fb74e652f2e489db23651e2a3d79",
    "e8dc0c23e61387129d95c63701ec01b393717104"
  ],
  "app/src/main/java/com/freedom/data/RunIncidentEvidenceStore.kt": [
    "e8eb9c3348e7d534e42c562d3c0edb7e9ea60941",
    "81982f3475af8d2514b0cd6a15769d105ddc1e7f"
  ],
  "app/src/main/java/com/freedom/data/RunDiagnosticsManager.kt": [
    "f8376eef53603ac9e817ebdc4d4dd1b2ed23e323",
    "a1ea06a265f43c8154ae36fbd94cc5f8763088d8"
  ],
  "app/src/main/java/com/freedom/data/RunIncidentAiExport.kt": [
    "e35674d9a5cc1fae0cdcf1c1799677c32c36b6b1",
    "a218d68b2203a5a4b3279dc8ecefe1dcf25444eb"
  ],
  "app/src/main/java/com/freedom/adapters/social/momo/MomoChatMessageOcrProcessor.kt": [
    "a2747a151cca6a3a4d432c996cefd1882a68d17b",
    "852867b5089e81de3945848aeca7b50d7606b3b4"
  ],
  "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapterComponents.kt": [
    "f38b3ac6d5fe5edf527f90a458723627127fa5a6",
    "d86c1d1e5508f4d7a11cbe61dbfd372365e53cd2"
  ],
  "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt": [
    "4f03dfde2e09af2fb149cbaf988581605d519615",
    "0ce1898286a8d4c3de566edcbfcb0c1eb9b52f6f"
  ],
  "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt": [
    "8ca4a7faca5f477558854f37aa9253ed9b32057f",
    "c4fc2b356c466de4713e457dda66908983c74f15"
  ]
}
EDITS = {
  "core/src/main/kotlin/com/freedom/core/logging/RunIncidentClassificationPolicy.kt": [
    [
      "                event.eventType.contains(\"PROCESS_CRASH\", ignoreCase = true) ->\n                RunIncidentKind.CRASH\n            event.level == RunLogLevel.FATAL || event.level == RunLogLevel.ERROR ->\n                RunIncidentKind.SEVERE\n            event.eventType.contains(\"UNKNOWN\", ignoreCase = true) ||\n                event.reason.orEmpty().contains(\"UNKNOWN\", ignoreCase = true) ||",
      "                event.eventType.contains(\"PROCESS_CRASH\", ignoreCase = true) ->\n                RunIncidentKind.CRASH\n            // UNKNOWN is a distinct evidence class even if its producer uses ERROR.\n            event.eventType.contains(\"UNKNOWN\", ignoreCase = true) ||\n                event.reason.orEmpty().contains(\"UNKNOWN\", ignoreCase = true) ||"
    ],
    [
      "                event.result.orEmpty().contains(\"UNKNOWN\", ignoreCase = true) ->\n                RunIncidentKind.UNKNOWN\n            occurrences >= 3L && event.level == RunLogLevel.WARN ->\n                RunIncidentKind.CONTINUOUS_FAILURE",
      "                event.result.orEmpty().contains(\"UNKNOWN\", ignoreCase = true) ->\n                RunIncidentKind.UNKNOWN\n            event.level == RunLogLevel.FATAL || event.level == RunLogLevel.ERROR ->\n                RunIncidentKind.SEVERE\n            // occurrences comes from consecutive, same-signature observations; the\n            // evidence store resets it on an explicit recovery or identity change.\n            occurrences >= 3L && event.level == RunLogLevel.WARN ->\n                RunIncidentKind.CONTINUOUS_FAILURE"
    ]
  ],
  "app/src/main/java/com/freedom/data/RunIncidentEvidenceStore.kt": [
    [
      "import java.security.MessageDigest\nimport com.freedom.core.logging.RunDiagnosticEvent\nimport com.freedom.core.logging.RunIncidentEvidencePolicy\nimport com.freedom.core.logging.RunIncidentEvidencePolicy.Relation",
      "import java.security.MessageDigest\nimport com.freedom.core.logging.RunDiagnosticEvent\nimport com.freedom.core.logging.RunIncidentClassificationPolicy\nimport com.freedom.core.logging.RunIncidentEvidencePolicy\nimport com.freedom.core.logging.RunIncidentEvidencePolicy.Relation"
    ],
    [
      "    private val transactions = mutableListOf<OpenCapture>()\n    private val byKey = mutableMapOf<TransactionKey, OpenCapture>()\n    private var claimed = 0\n    private var warningClaims = 0",
      "    private val transactions = mutableListOf<OpenCapture>()\n    private val byKey = mutableMapOf<TransactionKey, OpenCapture>()\n    // Pure diagnostic streak; resets on explicit terminal evidence and signature change.\n    private var lastFailureSignature: String? = null\n    private var consecutiveFailures = 0L\n    private var lastFailureElapsedMs = 0L\n    private var claimed = 0\n    private var warningClaims = 0"
    ],
    [
      "    // Separate bounded node-evidence reserve: ordinary samples and event captures cannot consume it.\n    private val pageSignatures = mutableSetOf<String>()\n    @Volatile private var pageEvidenceCount = 0\n    val hasPageEvidenceCapacity: Boolean get() = pageEvidenceCount < MAX_PAGE_EVIDENCE",
      "    // Separate bounded node-evidence reserve: ordinary samples and event captures cannot consume it.\n    private val pageSignatures = mutableSetOf<String>()\n    private val promotedPageSignatures = mutableSetOf<String>()\n    @Volatile private var pageEvidenceCount = 0\n    val hasPageEvidenceCapacity: Boolean get() = pageEvidenceCount < MAX_PAGE_EVIDENCE"
    ],
    [
      "                .digest(signatureMaterial.toByteArray(Charsets.UTF_8))\n                .joinToString(\"\") { \"%02x\".format(it) }\n            if (signature in pageSignatures) return false\n\n            var limit = 480",
      "                .digest(signatureMaterial.toByteArray(Charsets.UTF_8))\n                .joinToString(\"\") { \"%02x\".format(it) }\n            val promoted = transactions.asReversed().any { prior ->\n                prior.trigger.taskId == taskId &&\n                    prior.trigger.windowId == snapshot.windowId &&\n                    prior.trigger.pageGeneration == snapshot.window.generation &&\n                    File(prior.directory, \"change_evidence.json\").isFile\n            }\n            val admittedPromotion = signature in pageSignatures && promoted &&\n                signature !in promotedPageSignatures\n            if (signature in pageSignatures && !admittedPromotion) return false\n\n            var limit = 480"
    ],
    [
      "                        it.trigger.pageGeneration != snapshot.window.generation).toString()\n                } ?: \"null\"\n                val observationId = taskId + \":w\" + snapshot.windowId +\n                    \":g\" + snapshot.window.generation + \":t\" + snapshot.capturedAtEpochMs\n                val correlation = StringBuilder()\n                    .append(\"{\\\"phase\\\":\\\"AT_TRIGGER\\\"\")\n                    .append(\",\\\"capturedAtEpochMs\\\":\").append(snapshot.capturedAtEpochMs)\n                    .append(\",\\\"windowId\\\":\").append(snapshot.windowId)",
      "                        it.trigger.pageGeneration != snapshot.window.generation).toString()\n                } ?: \"null\"\n                val observationId = MessageDigest.getInstance(\"SHA-256\")\n                    .digest(listOf(runDirectory.name, taskId, snapshot.windowId,\n                        snapshot.window.generation, snapshot.capturedAtEpochMs).joinToString(\"|\")\n                        .toByteArray(Charsets.UTF_8))\n                    .joinToString(\"\") { \"%02x\".format(it) }.take(32)\n                val phase = if (matched == null) \"UNLINKED\" else if (\n                    snapshot.capturedAtEpochMs > matched.trigger.timestampEpochMs\n                ) \"POST_TRIGGER\" else \"AT_TRIGGER\"\n                val correlation = StringBuilder()\n                    .append(\"{\\\"phase\\\":\\\"\").append(phase).append(\"\\\"\")\n                    .append(\",\\\"capturedAtEpochMs\\\":\").append(snapshot.capturedAtEpochMs)\n                    .append(\",\\\"windowId\\\":\").append(snapshot.windowId)"
    ],
    [
      "            writeAtomic(file, payload)\n            pageSignatures.add(signature)\n            pageEvidenceCount++\n            true",
      "            writeAtomic(file, payload)\n            pageSignatures.add(signature)\n            if (admittedPromotion) promotedPageSignatures.add(signature)\n            pageEvidenceCount++\n            true"
    ],
    [
      "        val key = RunIncidentEvidencePolicy.transactionKey(event)\n        val level = RunIncidentEvidencePolicy.triggerLevel(event)\n        val matching = key?.let(byKey::get)?.takeUnless {\n            it.transaction.state in setOf(Outcome.RESOLVED, Outcome.INTERRUPTED)",
      "        val key = RunIncidentEvidencePolicy.transactionKey(event)\n        val level = RunIncidentEvidencePolicy.triggerLevel(event)\n        val signature = level?.let {\n            listOf(event.taskId, event.traceId, event.component, event.eventType,\n                event.reason.orEmpty()).joinToString(\"|\")\n        }\n        if (signature == null) {\n            if (event.result in setOf(\"ACTIVE\", \"CONFIRMED\", \"SUCCEEDED\", \"RESOLVED\") ||\n                event.eventType == \"run_finished\") {\n                lastFailureSignature = null\n                consecutiveFailures = 0L\n            }\n        } else {\n            consecutiveFailures = if (signature == lastFailureSignature &&\n                event.elapsedRealtimeMs - lastFailureElapsedMs in 0L..WINDOW_MS)\n                (consecutiveFailures + 1L).coerceAtMost(999L) else 1L\n            lastFailureSignature = signature\n            lastFailureElapsedMs = event.elapsedRealtimeMs\n        }\n        val classification = RunIncidentClassificationPolicy.classify(event, consecutiveFailures.coerceAtLeast(1L))\n        val matching = key?.let(byKey::get)?.takeUnless {\n            it.transaction.state in setOf(Outcome.RESOLVED, Outcome.INTERRUPTED)"
    ],
    [
      "                )\n                if (persistTransaction(matching, updated, event)) {\n                    if (level != null) stats = stats.copy(merged = stats.merged + 1)\n                    if (updated.state in setOf(Outcome.RESOLVED, Outcome.INTERRUPTED)) byKey.remove(key)",
      "                )\n                if (persistTransaction(matching, updated, event)) {\n                    if (level != null && (event.level.ordinal > prior.highestLevel.ordinal ||\n                        consecutiveFailures == 3L)) {\n                        // An update is bounded by the same incident slot; no new\n                        // recovery action or incident directory is authorized.\n                        runCatching { writeAtomic(File(matching.directory, \"change_evidence.json\"),\n                            \"\"\"{\"schemaVersion\":1,\"eventSequence\":${event.sequence},\"kind\":\"${classification.kind}\",\"captureTier\":\"${classification.captureTier}\",\"trigger\":\"LEVEL_OR_STREAK_CHANGE\"}\"\"\") }\n                    }\n                    if (level != null) stats = stats.copy(merged = stats.merged + 1)\n                    if (updated.state in setOf(Outcome.RESOLVED, Outcome.INTERRUPTED)) byKey.remove(key)"
    ],
    [
      "            }\n            writeAtomic(File(directory, CAPTURE),\n                \"\"\"{\"schemaVersion\":1,\"triggerSequence\":${event.sequence},\"level\":\"${level.name}\",\"severitySource\":\"${event.severitySource.name}\",\"beforeRecords\":${before.size},\"beforeRelated\":${before.count { it.third != Relation.NEARBY_UNCORRELATED }},\"windowMs\":$WINDOW_MS,\"maxAfterRecords\":$MAX_CONTEXT_RECORDS,\"captureStatus\":\"OPEN\"}\"\"\")\n            val capture = OpenCapture(directory, event, level, key,\n                Transaction(state = key?.let { RunIncidentEvidencePolicy.outcome(event, it) } ?: Outcome.OPEN,",
      "            }\n            writeAtomic(File(directory, CAPTURE),\n                \"\"\"{\"schemaVersion\":1,\"triggerSequence\":${event.sequence},\"level\":\"${level.name}\",\"severitySource\":\"${event.severitySource.name}\",\"beforeRecords\":${before.size},\"beforeRelated\":${before.count { it.third != Relation.NEARBY_UNCORRELATED }},\"windowMs\":$WINDOW_MS,\"maxAfterRecords\":$MAX_CONTEXT_RECORDS,\"captureStatus\":\"OPEN\",\"diagnosticKind\":\"${classification.kind}\",\"captureTier\":\"${classification.captureTier}\",\"consecutiveFailures\":$consecutiveFailures}\"\"\")\n            val capture = OpenCapture(directory, event, level, key,\n                Transaction(state = key?.let { RunIncidentEvidencePolicy.outcome(event, it) } ?: Outcome.OPEN,"
    ],
    [
      "    }\n\n    fun finish() {\n        open.toList().forEach { close(it, \"RUN_ENDED\") }",
      "    }\n\n    /** Diagnostic timeout advances without a new business event or UI observation. */\n    fun expireAt(nowElapsedMs: Long) {\n        open.toList().forEach { capture ->\n            if (nowElapsedMs - capture.trigger.elapsedRealtimeMs > WINDOW_MS)\n                close(capture, \"WINDOW_ELAPSED_TIMER\")\n        }\n    }\n\n    fun nextExpiryDelayMillis(nowElapsedMs: Long): Long? =\n        open.minOfOrNull { capture ->\n            (WINDOW_MS + 1L - (nowElapsedMs - capture.trigger.elapsedRealtimeMs))\n                .coerceAtLeast(1L)\n        }\n\n    fun finish() {\n        open.toList().forEach { close(it, \"RUN_ENDED\") }"
    ],
    [
      "            directories(runDirectory).flatMap { dir ->\n                listOf(CAPTURE, TIMELINE, END, TRANSACTION, LATEST, \"error_detail.txt\",\n                    \"incident.json\", \"decision_trace.jsonl\", \"evidence.json\", \"recovery_result.json\")\n                    .map { File(dir, it) }.filter(File::isFile)\n            } + pageEvidenceFiles(runDirectory)",
      "            directories(runDirectory).flatMap { dir ->\n                listOf(CAPTURE, TIMELINE, END, TRANSACTION, LATEST, \"error_detail.txt\",\n                    \"incident.json\", \"decision_trace.jsonl\", \"evidence.json\", \"recovery_result.json\",\n                    \"change_evidence.json\", \"decision_trace_meta.json\")\n                    .map { File(dir, it) }.filter(File::isFile)\n            } + pageEvidenceFiles(runDirectory)"
    ]
  ],
  "app/src/main/java/com/freedom/data/RunDiagnosticsManager.kt": [
    [
      "        var finishReason: String? = null,\n        var fallbackFinishFuture: ScheduledFuture<*>? = null,\n        val finishLatch: CountDownLatch = CountDownLatch(1),\n        val recentEvents: ArrayDeque<RunDiagnosticEvent> = ArrayDeque()",
      "        var finishReason: String? = null,\n        var fallbackFinishFuture: ScheduledFuture<*>? = null,\n        var incidentExpiryFuture: ScheduledFuture<*>? = null,\n        val finishLatch: CountDownLatch = CountDownLatch(1),\n        val recentEvents: ArrayDeque<RunDiagnosticEvent> = ArrayDeque()"
    ],
    [
      "            }\n            flushDuplicateSummary(state)\n            result = state.finishResult\n            reason = state.finishReason",
      "            }\n            flushDuplicateSummary(state)\n            state.incidentExpiryFuture?.cancel(false)\n            state.incidentExpiryFuture = null\n            result = state.finishResult\n            reason = state.finishReason"
    ],
    [
      "        runCatching { state.incidentStore.observe(bounded, state.recentEvents) }\n            .onFailure { synchronized(this) { state.incidentUnexpectedFailures++ } }\n        addRecent(state, bounded)\n        val line = RunDiagnosticEventJsonCodec.encode(bounded)",
      "        runCatching { state.incidentStore.observe(bounded, state.recentEvents) }\n            .onFailure { synchronized(this) { state.incidentUnexpectedFailures++ } }\n        // One clock-driven diagnostic expiry per run. The existing scheduler\n        // posts back to the existing FIFO evidence writer; no business timer or\n        // UI action is introduced, even if no further events arrive.\n        scheduleIncidentExpiry(state)\n        addRecent(state, bounded)\n        val line = RunDiagnosticEventJsonCodec.encode(bounded)"
    ],
    [
      "    }\n\n    private fun sealEvents(directory: File) {\n        RunEventRollingStore.seal(directory) { line ->",
      "    }\n\n    private fun scheduleIncidentExpiry(state: ActiveRun) {\n        val delay = state.incidentStore.nextExpiryDelayMillis(SystemClock.elapsedRealtime()) ?: return\n        synchronized(this) {\n            if (activeRun !== state || state.finishRequested || state.incidentExpiryFuture != null) return\n            state.incidentExpiryFuture = finishScheduler.schedule({\n                synchronized(this) { state.incidentExpiryFuture = null }\n                if (synchronized(this) { activeRun !== state || state.finishRequested }) {\n                    return@schedule\n                }\n                try {\n                    writer.execute {\n                        if (synchronized(this) { activeRun === state && !state.finishRequested }) {\n                            state.incidentStore.expireAt(SystemClock.elapsedRealtime())\n                            scheduleIncidentExpiry(state)\n                        }\n                    }\n                } catch (_: RejectedExecutionException) {\n                    synchronized(this) { state.incidentQueueRejected++ }\n                }\n            }, delay, TimeUnit.MILLISECONDS)\n        }\n    }\n\n    private fun sealEvents(directory: File) {\n        RunEventRollingStore.seal(directory) { line ->"
    ]
  ],
  "app/src/main/java/com/freedom/data/RunIncidentAiExport.kt": [
    [
      "    fun writeSealedRun(\n        directory: File, runId: String, startedAt: Long, finishedAt: Long,\n        mode: String, result: String, selection: Selection = Selection()\n    ) {\n        require(directory.isDirectory && directory.name == runId)\n        val output = File(directory, \"ai_evidence\")\n        if (!output.isDirectory) check(output.mkdirs())\n        val selected = JSONArrayLines()\n        val index = JSONArrayLines()\n        var totalIncidentCount = 0\n        val selectedIncidentSequences = mutableSetOf<Long>()\n        val incidents = RunIncidentEvidenceStore.directories(directory)\n        val pages = RunIncidentEvidenceStore.pageEvidenceFiles(directory)",
      "    fun writeSealedRun(\n        directory: File, runId: String, startedAt: Long, finishedAt: Long,\n        mode: String, result: String, selection: Selection = Selection(),\n        outputDirectory: File = File(directory, \"ai_evidence\")\n    ) {\n        require(directory.isDirectory && directory.name == runId)\n        val output = outputDirectory\n        val canonical = selection == Selection() && output == File(directory, \"ai_evidence\")\n        // Relative paths always point at the same immutable source run, including\n        // independently exported filtered views outside the sealed source tree.\n        val sourcePrefix = output.toPath().toAbsolutePath().normalize()\n            .relativize(directory.toPath().toAbsolutePath().normalize())\n            .toString().replace(File.separatorChar, '/')\n        if (!output.isDirectory) check(output.mkdirs())\n        val selected = JSONArrayLines()\n        val index = JSONArrayLines()\n        var rejectedIncidentRows = 0L\n        var parseFailures = 0L\n        var totalIncidentCount = 0\n        val selectedIncidentSequences = mutableSetOf<Long>()\n        var decisionOmittedCount = 0L\n        var decisionParseFailureCount = 0L\n        val incidents = RunIncidentEvidenceStore.directories(directory)\n        val pages = RunIncidentEvidenceStore.pageEvidenceFiles(directory)"
    ],
    [
      "            val trigger = triggerFromTimeline(File(incident, \"timeline.jsonl\"))\n            val event = trigger?.let { runCatching { RunDiagnosticEventJsonCodec.decode(it) }.getOrNull() }\n            val timestamp = event?.timestampEpochMs ?: 0L\n            if (!selection.matches(runId, timestamp, event?.taskId, incident.name)) continue",
      "            val trigger = triggerFromTimeline(File(incident, \"timeline.jsonl\"))\n            val event = trigger?.let { runCatching { RunDiagnosticEventJsonCodec.decode(it) }.getOrNull() }\n            if (trigger == null || event == null) parseFailures++\n            val timestamp = event?.timestampEpochMs ?: 0L\n            if (!selection.matches(runId, timestamp, event?.taskId, incident.name)) continue"
    ],
    [
      "                if (doc.optJSONObject(\"evidence\")?.optString(\"incidentId\") == incident.name) {\n                    JSONObject()\n                        .put(\"path\", \"../incidents/page_nodes/\" + file.name)\n                        .put(\"phase\", doc.optJSONObject(\"evidence\")?.optString(\"phase\") ?: \"UNKNOWN\")\n                        .put(\"capturedAtEpochMs\", doc.optJSONObject(\"evidence\")?.optLong(\"capturedAtEpochMs\"))",
      "                if (doc.optJSONObject(\"evidence\")?.optString(\"incidentId\") == incident.name) {\n                    JSONObject()\n                        .put(\"path\", \"../page_nodes/\" + file.name)\n                        .put(\"phase\", doc.optJSONObject(\"evidence\")?.optString(\"phase\") ?: \"UNKNOWN\")\n                        .put(\"capturedAtEpochMs\", doc.optJSONObject(\"evidence\")?.optLong(\"capturedAtEpochMs\"))"
    ],
    [
      "                        .put(\"captureDelayMs\", doc.optJSONObject(\"evidence\")?.opt(\"captureDelayMs\") ?: JSONObject.NULL)\n                        .put(\"nodeEvidenceLevels\", doc.optJSONObject(\"evidence\")?.optJSONArray(\"levels\") ?: JSONObject().put(\"status\", \"LEGACY\"))\n                } else null\n            }\n            val evidence = JSONObject()\n                .put(\"nodeTrees\", org.json.JSONArray(linkedPages))\n                .put(\"screenshot\", JSONObject().put(\"status\", \"MISSING\")\n                    .put(\"reason\", \"NO_VERIFIED_INCIDENT_LINK\"))\n                .put(\"ocr\", JSONObject().put(\"status\", \"MISSING\")\n                    .put(\"reason\", \"NO_VERIFIED_INCIDENT_LINK\"))\n                .put(\"unlinkedEvidenceMayExist\", pages.isNotEmpty())\n                .put(\"timestampStatus\", if (timestamp > 0) \"EVENT_TIMESTAMP\" else \"MISSING_TRIGGER\")\n            val summary = JSONObject()",
      "                        .put(\"captureDelayMs\", doc.optJSONObject(\"evidence\")?.opt(\"captureDelayMs\") ?: JSONObject.NULL)\n                        .put(\"nodeEvidenceLevels\", doc.optJSONObject(\"evidence\")?.optJSONArray(\"levels\") ?: JSONObject().put(\"status\", \"LEGACY\"))\n                        .put(\"observationId\", doc.optJSONObject(\"evidence\")?.opt(\"observationId\") ?: JSONObject.NULL)\n                        .put(\"observationIdSource\", doc.optJSONObject(\"evidence\")?.optString(\"observationIdSource\") ?: \"MISSING\")\n                } else null\n            }\n            val multimodal = collectMultimodalReferences(File(incident, \"timeline.jsonl\"),\n                timestamp, event?.traceId)\n            val screenshotRefs = multimodal.first\n            val ocrRefs = multimodal.second\n            val firstNodeId = linkedPages.firstOrNull()?.optString(\"observationId\")?.takeIf { it.isNotBlank() }\n            val observedId = firstNodeId ?:\n                event?.takeIf { it.inputOrigin == \"OCR_BATCH_HASH\" }?.traceId\n            val evidence = JSONObject()\n                .put(\"nodeTrees\", org.json.JSONArray(linkedPages))\n                .put(\"screenshotReferences\", screenshotRefs)\n                .put(\"ocrReferences\", ocrRefs)\n                .put(\"screenshot\", JSONObject().put(\"status\",\n                    if (screenshotRefs.length() > 0) \"SOURCE_CALLBACK_REFERENCED\" else \"MISSING\")\n                    .put(\"reason\", if (screenshotRefs.length() > 0) \"SOURCE_EVENT_LINKED\"\n                        else \"NO_VERIFIED_INCIDENT_LINK\"))\n                .put(\"ocr\", JSONObject().put(\"status\",\n                    if (ocrRefs.length() > 0) \"SOURCE_CALLBACK_REFERENCED\" else \"MISSING\")\n                    .put(\"reason\", if (ocrRefs.length() > 0) \"SOURCE_EVENT_LINKED\"\n                        else \"NO_VERIFIED_INCIDENT_LINK\"))\n                .put(\"unlinkedEvidenceMayExist\", pages.isNotEmpty())\n                .put(\"unverifiedAttachmentCount\", (if (screenshotRefs.length() == 0) 1 else 0) +\n                    (if (ocrRefs.length() == 0) 1 else 0))\n                .put(\"timestampStatus\", if (timestamp > 0) \"EVENT_TIMESTAMP\" else \"MISSING_TRIGGER\")\n            val summary = JSONObject()"
    ],
    [
      "                .put(\"taskId\", event?.taskId ?: JSONObject.NULL)\n                .put(\"traceId\", event?.traceId ?: JSONObject.NULL)\n                .put(\"observationId\", linkedObservationId(event))\n                .put(\"observationIdSource\", if (event?.windowId != null && event.pageGeneration != null)\n                    \"DERIVED_WINDOW_GENERATION_NOT_PRODUCER_ID\" else \"MISSING\")\n                .put(\"triggerEventSequence\", event?.sequence ?: JSONObject.NULL)\n                .put(\"triggerAtEpochMs\", if (timestamp > 0) timestamp else JSONObject.NULL)",
      "                .put(\"taskId\", event?.taskId ?: JSONObject.NULL)\n                .put(\"traceId\", event?.traceId ?: JSONObject.NULL)\n                .put(\"observationId\", observedId ?: JSONObject.NULL)\n                .put(\"observationIdSource\", when {\n                    firstNodeId != null -> \"LINKED_NODE_SNAPSHOT_DERIVED\"\n                    event?.inputOrigin == \"OCR_BATCH_HASH\" -> \"OCR_BATCH_HASH\"\n                    else -> \"MISSING\"\n                })\n                .put(\"triggerEventSequence\", event?.sequence ?: JSONObject.NULL)\n                .put(\"triggerAtEpochMs\", if (timestamp > 0) timestamp else JSONObject.NULL)"
    ],
    [
      "                .put(\"evidencePath\", \"evidence.json\")\n                .put(\"recoveryPath\", \"recovery_result.json\")\n            writeAtomic(File(incident, \"recovery_result.json\"), JSONObject()\n                .put(\"schemaVersion\", 1)\n                .put(\"incidentId\", incident.name)",
      "                .put(\"evidencePath\", \"evidence.json\")\n                .put(\"recoveryPath\", \"recovery_result.json\")\n            if (canonical) writeAtomic(File(incident, \"recovery_result.json\"), JSONObject()\n                .put(\"schemaVersion\", 1)\n                .put(\"incidentId\", incident.name)"
    ],
    [
      "                    else \"NOT_VERIFIED_BUSINESS_RECOVERY\")\n                .toString())\n            writeAtomic(File(incident, \"incident.json\"), summary.toString())\n            writeAtomic(File(incident, \"evidence.json\"), evidence.toString())\n            writeDecisionReferences(incident)\n            index.add(JSONObject()\n                .put(\"incidentId\", incident.name)\n                .put(\"runId\", runId)",
      "                    else \"NOT_VERIFIED_BUSINESS_RECOVERY\")\n                .toString())\n            if (canonical) {\n                writeAtomic(File(incident, \"incident.json\"), summary.toString())\n                writeAtomic(File(incident, \"evidence.json\"), evidence.toString())\n                writeDecisionReferences(incident)\n            }\n            val decisionMeta = jsonFile(File(incident, \"decision_trace_meta.json\"))\n            decisionOmittedCount += decisionMeta?.optLong(\"omitted\", 0L) ?: 0L\n            decisionParseFailureCount += decisionMeta?.optLong(\"unparseableSourceLines\", 0L) ?: 0L\n            if (!index.add(JSONObject()\n                .put(\"incidentId\", incident.name)\n                .put(\"runId\", runId)"
    ],
    [
      "                .put(\"occurrences\", occurrenceCount)\n                .put(\"recoveryOutcome\", outcome)\n                .put(\"incidentPath\", \"../incidents/\" + incident.name + \"/incident.json\")\n                .put(\"timelinePath\", \"../incidents/\" + incident.name + \"/timeline.jsonl\")\n                .put(\"evidencePath\", \"../incidents/\" + incident.name + \"/evidence.json\"))\n        }\n        writeAtomic(File(output, \"incident_index.jsonl\"), index.content())",
      "                .put(\"occurrences\", occurrenceCount)\n                .put(\"recoveryOutcome\", outcome)\n                .put(\"incidentPath\", sourcePrefix + \"/incidents/\" + incident.name + \"/incident.json\")\n                .put(\"timelinePath\", sourcePrefix + \"/incidents/\" + incident.name + \"/timeline.jsonl\")\n                .put(\"evidencePath\", sourcePrefix + \"/incidents/\" + incident.name + \"/evidence.json\"))) {\n                rejectedIncidentRows++\n            }\n        }\n        writeAtomic(File(output, \"incident_index.jsonl\"), index.content())"
    ],
    [
      "            events.bufferedReader(Charsets.UTF_8).useLines { lines ->\n                for (line in lines) {\n                    val json = runCatching { JSONObject(line) }.getOrNull() ?: continue\n                    if (selection.incidentId != null &&\n                        json.optLong(\"sequence\") !in selectedIncidentSequences) continue",
      "            events.bufferedReader(Charsets.UTF_8).useLines { lines ->\n                for (line in lines) {\n                    val json = runCatching { JSONObject(line) }.getOrNull()\n                    if (json == null) { parseFailures++; continue }\n                    if (selection.incidentId != null &&\n                        json.optLong(\"sequence\") !in selectedIncidentSequences) continue"
    ],
    [
      "                        .put(\"eventType\", json.optString(\"eventType\"))\n                        .put(\"level\", json.optString(\"level\"))\n                        .put(\"sourcePath\", \"../events.jsonl\")\n                        .put(\"eventId\", json.optString(\"eventId\"))\n                    if (selected.add(pointer)) retained++ else omitted++",
      "                        .put(\"eventType\", json.optString(\"eventType\"))\n                        .put(\"level\", json.optString(\"level\"))\n                        .put(\"sourcePath\", sourcePrefix + \"/events.jsonl\")\n                        .put(\"eventId\", json.optString(\"eventId\"))\n                    if (selected.add(pointer)) retained++ else omitted++"
    ],
    [
      "            .put(\"selectedTimelinePointers\", retained)\n            .put(\"omittedTimelinePointers\", omitted)\n            .put(\"sourceEventsStatus\", if (events.isFile) \"SEALED_SOURCE\" else \"MISSING\")\n            .put(\"countersPath\", \"../diagnostic_counters.json\")\n            .put(\"eventQueueDropped\", counters?.optLong(\"queueDroppedEvents\") ?: JSONObject.NULL)\n            .put(\"incidentRejected\", counters?.optLong(\"incidentRejected\") ?: JSONObject.NULL)",
      "            .put(\"selectedTimelinePointers\", retained)\n            .put(\"omittedTimelinePointers\", omitted)\n            .put(\"omittedDecisionTraceRows\", decisionOmittedCount)\n            .put(\"unparseableDecisionTraceRows\", decisionParseFailureCount)\n            .put(\"rejectedIncidentIndexRows\", rejectedIncidentRows)\n            .put(\"unparseableTimelineRows\", parseFailures)\n            .put(\"sourceEventsStatus\", if (events.isFile) \"SEALED_SOURCE\" else \"MISSING\")\n            .put(\"countersPath\", sourcePrefix + \"/diagnostic_counters.json\")\n            .put(\"eventQueueDropped\", counters?.optLong(\"queueDroppedEvents\") ?: JSONObject.NULL)\n            .put(\"incidentRejected\", counters?.optLong(\"incidentRejected\") ?: JSONObject.NULL)"
    ],
    [
      "            .put(\"finishedAtEpochMs\", finishedAt)\n            .put(\"result\", result)\n            .put(\"diagnosticReportPath\", \"../diagnostic_report.json\")\n            .put(\"selectedIncidentCount\", index.count)\n            .put(\"selection\", selectionJson(selection))\n            .put(\"completeness\", if (omitted == 0L) \"INDEX_BOUNDED_SOURCE_CHECK_REQUIRED\" else \"INDEX_TRUNCATED\")\n            .toString())\n        writeAtomic(File(output, \"README_AI.md\"), \"\"\"",
      "            .put(\"finishedAtEpochMs\", finishedAt)\n            .put(\"result\", result)\n            .put(\"diagnosticReportPath\", sourcePrefix + \"/diagnostic_report.json\")\n            .put(\"selectedIncidentCount\", index.count)\n            .put(\"selection\", selectionJson(selection))\n            .put(\"completeness\", if (omitted == 0L && rejectedIncidentRows == 0L &&\n                parseFailures == 0L) \"INDEX_BOUNDED_SOURCE_CHECK_REQUIRED\" else \"INDEX_PARTIAL\")\n            .put(\"missingOrOmittedCount\", omitted + rejectedIncidentRows + parseFailures +\n                decisionOmittedCount + decisionParseFailureCount)\n            .toString())\n        writeAtomic(File(output, \"README_AI.md\"), \"\"\""
    ],
    [
      "This is a diagnostic-only, privacy-conscious index, not a verified business outcome.\nUse incident_index.jsonl -> incidentPath -> incident timeline/decision trace.\nOriginal event payloads remain in ../events.jsonl; pointers avoid duplicates.\nBEFORE is LAST_KNOWN, TRIGGER is AT_TRIGGER, AFTER is POST_TRIGGER.\nPOST_RECOVERY requires a verified terminal event; otherwise recovery remains unknown.",
      "This is a diagnostic-only, privacy-conscious index, not a verified business outcome.\nUse incident_index.jsonl -> incidentPath -> incident timeline/decision trace.\nOriginal event payloads remain at sourceRunPath/events.jsonl; pointers avoid duplicates.\nBEFORE is LAST_KNOWN, TRIGGER is AT_TRIGGER, AFTER is POST_TRIGGER.\nPOST_RECOVERY requires a verified terminal event; otherwise recovery remains unknown."
    ],
    [
      "        val files = org.json.JSONArray()\n        names.forEach { name -> val file = File(output, name)\n            files.put(JSONObject().put(\"path\", name).put(\"sizeBytes\", file.length())) }\n        writeAtomic(File(output, \"manifest.json\"), JSONObject()\n            .put(\"schemaVersion\", 1)",
      "        val files = org.json.JSONArray()\n        names.forEach { name -> val file = File(output, name)\n            files.put(JSONObject().put(\"path\", name).put(\"sizeBytes\", file.length())\n                .put(\"sha256\", sha256File(file))) }\n        writeAtomic(File(output, \"manifest.json\"), JSONObject()\n            .put(\"schemaVersion\", 1)"
    ],
    [
      "            .put(\"format\", \"JSONL_TIMELINE_JSON_EVIDENCE\")\n            .put(\"completeOriginalEventBytesDuplicated\", false)\n            .put(\"sourceRunPath\", \"..\")\n            .put(\"incidentCount\", index.count)\n            .put(\"originalIncidentCount\", totalIncidentCount)\n            .put(\"selection\", selectionJson(selection))\n            .put(\"files\", files).toString())",
      "            .put(\"format\", \"JSONL_TIMELINE_JSON_EVIDENCE\")\n            .put(\"completeOriginalEventBytesDuplicated\", false)\n            .put(\"sourceRunPath\", sourcePrefix)\n            .put(\"incidentCount\", index.count)\n            .put(\"originalIncidentCount\", totalIncidentCount)\n            .put(\"omittedIncidentIndexRows\", rejectedIncidentRows)\n            .put(\"unparseableTimelineRows\", parseFailures)\n            .put(\"selection\", selectionJson(selection))\n            .put(\"files\", files).toString())"
    ],
    [
      "    }\n\n    private fun linkedObservationId(event: com.freedom.core.logging.RunDiagnosticEvent?): Any =\n        if (event?.windowId != null && event.pageGeneration != null)\n            event.runId + \":window:\" + event.windowId + \":generation:\" + event.pageGeneration\n        else JSONObject.NULL\n\n    private fun selectionJson(s: Selection): JSONObject = JSONObject()",
      "    }\n\n    /**\n     * The original sealed AI index is immutable to any selection request.\n     * A bounded sibling view retains relative references to the one source run.\n     */\n    fun writeSelectedRun(\n        directory: File, runId: String, startedAt: Long, finishedAt: Long,\n        mode: String, result: String, selection: Selection, destination: File\n    ): File {\n        require(selection != Selection()) { \"A filtered export must specify at least one filter\" }\n        require(selection.runId == null || selection.runId == runId) {\n            \"Selection cannot leave the source run\"\n        }\n        check(File(directory, \"diagnostic_manifest.json\").isFile) {\n            \"Only a sealed run can be selectively indexed\"\n        }\n        // A filtered view must never modify an already sealed run (including\n        // its manifest hashes). The caller owns an external temporary directory.\n        val source = directory.canonicalFile\n        val output = destination.canonicalFile\n        require(output != source && !output.path.startsWith(source.path + File.separator)) {\n            \"Selection output must stay outside the sealed source\"\n        }\n        require(!output.exists()) { \"Selection output already exists\" }\n        writeSealedRun(directory, runId, startedAt, finishedAt, mode, result,\n            selection = selection, outputDirectory = output)\n        return output\n    }\n\n    /** Only attach actual OCR/screenshot producer callbacks, never proximity guesses. */\n    private fun collectMultimodalReferences(\n        timeline: File, triggerAtEpochMs: Long, triggerTraceId: String?\n    ): Pair<org.json.JSONArray, org.json.JSONArray> {\n        val screenshots = org.json.JSONArray()\n        val ocr = org.json.JSONArray()\n        if (!timeline.isFile) return screenshots to ocr\n        timeline.bufferedReader(Charsets.UTF_8).useLines { lines ->\n            lines.forEach { raw ->\n                val envelope = runCatching { JSONObject(raw) }.getOrNull() ?: return@forEach\n                val event = envelope.optJSONObject(\"event\") ?: return@forEach\n                if (event.optString(\"inputOrigin\") != \"OCR_BATCH_HASH\") return@forEach\n                val observationId = event.optString(\"traceId\")\n                if (!observationId.matches(Regex(\"[0-9a-f]{32}\"))) return@forEach\n                val type = event.optString(\"eventType\")\n                val target = when (type) {\n                    \"DIAGNOSTIC_SCREENSHOT_OBSERVED\" -> screenshots\n                    \"DIAGNOSTIC_OCR_OBSERVED\" -> ocr\n                    else -> return@forEach\n                }\n                if (target.length() >= 32) return@forEach\n                // Exact source identity is required. No same-window guessing.\n                val relation = envelope.optString(\"relation\")\n                if (relation !in setOf(\"SAME_TRACE\", \"TRIGGER\") &&\n                    observationId != triggerTraceId) return@forEach\n                val phase = when (envelope.optString(\"phase\")) {\n                    \"BEFORE\" -> \"LAST_KNOWN\"\n                    \"TRIGGER\" -> \"AT_TRIGGER\"\n                    \"AFTER\" -> \"POST_TRIGGER\"\n                    else -> \"UNVERIFIED_PHASE\"\n                }\n                val saved = Regex(\"\"\"(?:^|;)sampleName=([A-Za-z0-9_.-]{1,100})\"\"\")\n                    .find(event.optString(\"message\"))?.groupValues?.get(1)\n                    ?.takeUnless { it == \"NONE\" }\n                val record = JSONObject()\n                    .put(\"observationId\", observationId)\n                    .put(\"observationIdSource\", \"OCR_BATCH_HASH\")\n                    .put(\"kind\", if (target === screenshots) \"SCREENSHOT\" else \"OCR\")\n                    .put(\"phase\", phase)\n                    .put(\"status\", event.optString(\"result\", \"UNKNOWN\"))\n                    .put(\"capturedAtEpochMs\", event.optLong(\"timestampEpochMs\"))\n                    .put(\"captureDelayMs\", event.optLong(\"timestampEpochMs\") - triggerAtEpochMs)\n                    .put(\"sampleArchiveFileName\", saved ?: JSONObject.NULL)\n                    .put(\"artifactStorage\", if (saved != null) \"ORIGINAL_SESSION_SAMPLE_ARCHIVE\"\n                        else \"NOT_STORED_IN_DIAGNOSTIC_RUN\")\n                    .put(\"eventId\", event.optString(\"eventId\"))\n                    .put(\"eventSequence\", event.optLong(\"sequence\"))\n                target.put(record)\n            }\n        }\n        return screenshots to ocr\n    }\n\n    private fun sha256File(file: File): String {\n        val digest = java.security.MessageDigest.getInstance(\"SHA-256\")\n        file.inputStream().use { stream ->\n            val bytes = ByteArray(8192)\n            while (true) {\n                val n = stream.read(bytes)\n                if (n < 0) break\n                digest.update(bytes, 0, n)\n            }\n        }\n        return digest.digest().joinToString(\"\") { \"%02x\".format(it) }\n    }\n\n    private fun selectionJson(s: Selection): JSONObject = JSONObject()"
    ],
    [
      "    private fun writeDecisionReferences(incident: File) {\n        val lines = JSONArrayLines(maxRows = MAX_DECISION_ROWS, maxBytes = 32 * 1024)\n        val source = File(incident, \"timeline.jsonl\")\n        if (source.isFile) {",
      "    private fun writeDecisionReferences(incident: File) {\n        val lines = JSONArrayLines(maxRows = MAX_DECISION_ROWS, maxBytes = 32 * 1024)\n        var omitted = 0L\n        var invalid = 0L\n        val source = File(incident, \"timeline.jsonl\")\n        if (source.isFile) {"
    ],
    [
      "            source.bufferedReader(Charsets.UTF_8).useLines { rows ->\n                rows.forEach { raw ->\n                    val envelope = runCatching { JSONObject(raw) }.getOrNull() ?: return@forEach\n                    val event = envelope.optJSONObject(\"event\") ?: return@forEach\n                    val decision = event.has(\"previousState\") && !event.isNull(\"previousState\") ||",
      "            source.bufferedReader(Charsets.UTF_8).useLines { rows ->\n                rows.forEach { raw ->\n                    val envelope = runCatching { JSONObject(raw) }.getOrNull()\n                    if (envelope == null) { invalid++; return@forEach }\n                    val event = envelope.optJSONObject(\"event\") ?: return@forEach\n                    val decision = event.has(\"previousState\") && !event.isNull(\"previousState\") ||"
    ],
    [
      "                        event.has(\"result\") && !event.isNull(\"result\")\n                    if (!decision) return@forEach\n                    lines.add(JSONObject()\n                        .put(\"eventSequence\", event.optLong(\"sequence\"))\n                        .put(\"phase\", if (event.optString(\"eventType\") == \"RECOVERY_TRANSACTION_RESOLVED\" &&",
      "                        event.has(\"result\") && !event.isNull(\"result\")\n                    if (!decision) return@forEach\n                    val producer = event.optString(\"eventType\") == \"EVIDENCE_STATE_DECISION\" &&\n                        event.optString(\"inputOrigin\") == \"STATE_MACHINE_DECISION\"\n                    val details = event.optString(\"inputOriginEvidence\")\n                    fun token(name: String): String? {\n                        if (!producer) return null\n                        val item = details.split(';').firstOrNull { it.startsWith(name + \"=\") }\n                            ?.substringAfter('=')\n                        return item?.takeIf { it.matches(Regex(\"[A-Z0-9_]{1,100}\")) }\n                    }\n                    val record = JSONObject()\n                        .put(\"eventSequence\", event.optLong(\"sequence\"))\n                        .put(\"phase\", if (event.optString(\"eventType\") == \"RECOVERY_TRANSACTION_RESOLVED\" &&"
    ],
    [
      "                            event.optString(\"result\") == \"ACTIVE\") \"POST_RECOVERY\"\n                            else envelope.optString(\"phase\"))\n                        .put(\"rule\", \"NOT_EMITTED_BY_PRODUCER\")\n                        .put(\"decisionInput\", JSONObject()\n                            .put(\"previousState\", event.opt(\"previousState\") ?: JSONObject.NULL)",
      "                            event.optString(\"result\") == \"ACTIVE\") \"POST_RECOVERY\"\n                            else envelope.optString(\"phase\"))\n                        .put(\"rule\", token(\"rule\") ?:\n                            (if (producer) event.optString(\"reason\").takeIf {\n                                it.matches(Regex(\"[A-Z0-9_]{1,100}\"))\n                            } else null) ?: \"NOT_EMITTED_BY_PRODUCER\")\n                        .put(\"decisionSource\", if (producer) \"PRODUCER_BRANCH\" else \"LEGACY_EVENT_SUMMARY\")\n                        .put(\"decisionInput\", JSONObject()\n                            .put(\"previousState\", event.opt(\"previousState\") ?: JSONObject.NULL)"
    ],
    [
      "                            .put(\"inputOrigin\", event.opt(\"inputOrigin\") ?: JSONObject.NULL))\n                        .put(\"reason\", event.opt(\"reason\") ?: JSONObject.NULL)\n                        .put(\"expectedResult\", \"NOT_EMITTED_BY_PRODUCER\")\n                        .put(\"actualResult\", event.opt(\"result\") ?: JSONObject.NULL)\n                        .put(\"currentState\", event.opt(\"currentState\") ?: JSONObject.NULL)\n                        .put(\"nextAction\", \"NOT_EMITTED_BY_PRODUCER\")\n                        .put(\"sourcePath\", \"timeline.jsonl\"))\n                }\n            }",
      "                            .put(\"inputOrigin\", event.opt(\"inputOrigin\") ?: JSONObject.NULL))\n                        .put(\"reason\", event.opt(\"reason\") ?: JSONObject.NULL)\n                        .put(\"expectedResult\", token(\"expected\") ?: \"NOT_EMITTED_BY_PRODUCER\")\n                        .put(\"actualResult\", event.opt(\"result\") ?: JSONObject.NULL)\n                        .put(\"currentState\", event.opt(\"currentState\") ?: JSONObject.NULL)\n                        .put(\"nextAction\", token(\"next\") ?: \"NOT_EMITTED_BY_PRODUCER\")\n                        .put(\"sourcePath\", \"timeline.jsonl\")\n                    if (!lines.add(record)) omitted++\n                }\n            }"
    ],
    [
      "        }\n        writeAtomic(File(incident, \"decision_trace.jsonl\"), lines.content())\n    }\n",
      "        }\n        writeAtomic(File(incident, \"decision_trace.jsonl\"), lines.content())\n        writeAtomic(File(incident, \"decision_trace_meta.json\"), JSONObject()\n            .put(\"schemaVersion\", 1)\n            .put(\"retained\", lines.count)\n            .put(\"omitted\", omitted)\n            .put(\"unparseableSourceLines\", invalid)\n            .put(\"complete\", omitted == 0L && invalid == 0L)\n            .toString())\n    }\n"
    ]
  ],
  "app/src/main/java/com/freedom/adapters/social/momo/MomoChatMessageOcrProcessor.kt": [
    [
      "    private val ocrReviewStore: OcrReviewRepository,\n    onLog: (String) -> Unit = {},\n) : Closeable {\n    private data class OcrDetectionBox(",
      "    private val ocrReviewStore: OcrReviewRepository,\n    onLog: (String) -> Unit = {},\n    private val onEvidence: (String, String, String, String?, Long) -> Unit = { _, _, _, _, _ -> },\n) : Closeable {\n    private data class OcrDetectionBox("
    ],
    [
      "        onComplete: (MomoChatOcrResult) -> Unit\n    ) {\n        val isCurrent = retainOcrReadValidity { !closed && isRequestCurrent() }\n        fun invalidatedResult(stage: String): MomoChatOcrResult {",
      "        onComplete: (MomoChatOcrResult) -> Unit\n    ) {\n        // The screenshot and OCR result share the actual producer observation,\n        // reduced to an opaque hash to avoid logging conversation/session identifiers.\n        val evidenceId = java.security.MessageDigest.getInstance(\"SHA-256\")\n            .digest(batch.effectiveObservationBatchId.toByteArray(Charsets.UTF_8))\n            .joinToString(\"\") { \"%02x\".format(it) }.take(32)\n        fun evidence(kind: String, status: String, sampleName: String? = null) {\n            runCatching { onEvidence(evidenceId, kind, status, sampleName, System.currentTimeMillis()) }\n        }\n        val isCurrent = retainOcrReadValidity { !closed && isRequestCurrent() }\n        fun invalidatedResult(stage: String): MomoChatOcrResult {"
    ],
    [
      "                }\n                if (frame == null) {\n                    batchLease.close()\n                    onComplete(MomoChatOcrResult(emptyMap(), targets.size, targets.size, \"系统截图失败或当前窗口不可截图\"))",
      "                }\n                if (frame == null) {\n                    evidence(\"SCREENSHOT\", \"MISSING\")\n                    batchLease.close()\n                    onComplete(MomoChatOcrResult(emptyMap(), targets.size, targets.size, \"系统截图失败或当前窗口不可截图\"))"
    ],
    [
      "                    .onFailure { failure -> onLog(\"OCR_CAPTURE_SAMPLE_SAVE_FAILED：${failure.javaClass.simpleName}\") }\n                    .getOrNull()\n                val completionDelivered = java.util.concurrent.atomic.AtomicBoolean(false)\n                val currentRecognition = LinkedHashMap<CropReuseKey, CropRecognition>()",
      "                    .onFailure { failure -> onLog(\"OCR_CAPTURE_SAMPLE_SAVE_FAILED：${failure.javaClass.simpleName}\") }\n                    .getOrNull()\n                evidence(\"SCREENSHOT\",\n                    if (sampleScreenshotPath == null) \"PRESENT_NOT_STORED\" else \"SAVED\",\n                    sampleScreenshotPath?.let { java.io.File(it).name })\n                val completionDelivered = java.util.concurrent.atomic.AtomicBoolean(false)\n                val currentRecognition = LinkedHashMap<CropReuseKey, CropRecognition>()"
    ],
    [
      "                            ))\n                        }\n                        try {\n                            // Keep the monitor hidden while the consumer synchronously merges and",
      "                            ))\n                        }\n                        evidence(\"OCR\", when {\n                            validResult.invalidated -> \"INVALIDATED\"\n                            validResult.failureReason != null -> \"FAILED\"\n                            validResult.failedTargetCount > 0 -> \"PARTIAL\"\n                            else -> \"SUCCEEDED\"\n                        })\n                        try {\n                            // Keep the monitor hidden while the consumer synchronously merges and"
    ]
  ],
  "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapterComponents.kt": [
    [
      "    sampleStore: MomoChatSessionSampleStore,\n    ocrReviewRepository: OcrReviewRepository,\n    onLog: (String) -> Unit\n) {\n    val reader = MomoChatMessageReader(",
      "    sampleStore: MomoChatSessionSampleStore,\n    ocrReviewRepository: OcrReviewRepository,\n    onLog: (String) -> Unit,\n    onEvidence: (String, String, String, String?, Long) -> Unit = { _, _, _, _, _ -> }\n) {\n    val reader = MomoChatMessageReader("
    ],
    [
      "            sampleStore,\n            ocrReviewRepository,\n            onLog\n        )\n    }",
      "            sampleStore,\n            ocrReviewRepository,\n            onLog,\n            onEvidence\n        )\n    }"
    ]
  ],
  "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt": [
    [
      "import com.freedom.core.accessibility.events.AccessibilityEventEnvelope\nimport com.freedom.core.runtime.RunMode\nimport com.freedom.core.runtime.PageFingerprint\nimport com.freedom.core.runtime.TargetAppPageReadiness",
      "import com.freedom.core.accessibility.events.AccessibilityEventEnvelope\nimport com.freedom.core.runtime.RunMode\nimport com.freedom.core.logging.RunDiagnosticInput\nimport com.freedom.core.logging.RunLogCategory\nimport com.freedom.core.logging.RunLogLevel\nimport com.freedom.core.runtime.PageFingerprint\nimport com.freedom.core.runtime.TargetAppPageReadiness"
    ],
    [
      "        sampleStore = sessionComponents.sampleStore,\n        ocrReviewRepository = ocrReviewRepository,\n        onLog = onLog\n    )\n    private val pageInspectionComponents = MomoPageInspectionComponents(",
      "        sampleStore = sessionComponents.sampleStore,\n        ocrReviewRepository = ocrReviewRepository,\n        onLog = onLog,\n        onEvidence = { observationId, kind, status, sampleName, capturedAt ->\n            // The OCR producer already hashed the batch identity. This log is\n            // provenance-only: neither sample attachments nor text are copied.\n            val sample = sampleName?.takeIf {\n                it.matches(Regex(\"[A-Za-z0-9_.-]{1,100}\"))\n            } ?: \"NONE\"\n            runCatching {\n                diagnostics.recordInput(RunDiagnosticInput(\n                    eventType = \"DIAGNOSTIC_\" + kind + \"_OBSERVED\",\n                    category = RunLogCategory.COLLECTION,\n                    level = if (kind == \"OCR\" && status == \"FAILED\")\n                        RunLogLevel.WARN else RunLogLevel.INFO,\n                    component = \"ChatOcrEvidence\",\n                    message = \"kind=$kind;status=$status;sampleName=$sample;capturedAt=$capturedAt\",\n                    taskId = \"AI_REPLY_OCR\",\n                    traceId = observationId,\n                    actionId = observationId,\n                    result = status,\n                    inputOrigin = \"OCR_BATCH_HASH\",\n                    inputOriginEvidence = \"SOURCE_CALLBACK_VERIFIED\"\n                ))\n            }\n        }\n    )\n    private val pageInspectionComponents = MomoPageInspectionComponents("
    ]
  ],
  "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt": [
    [
      "    }\n\n    fun isPrivateFollowUpActive(): Boolean = privateMessagesTraversalTaskExecutor.activePrivateFollowUp != null\n",
      "    }\n\n    /** Decision evidence at actual branch points; never changes the chosen business action. */\n    private fun recordPrivateDecisionEvidence(\n        rule: String, expected: String, actual: String, nextAction: String\n    ) {\n        runCatching {\n            onDiagnosticLog(RunDiagnosticInput(\n                eventType = \"EVIDENCE_STATE_DECISION\",\n                level = RunLogLevel.INFO,\n                category = RunLogCategory.TASK,\n                component = \"PrivateMessagesTraversal\",\n                message = \"Decision evidence: \" + rule,\n                taskId = \"AI_REPLY_PRIVATE_MESSAGES\",\n                previousState = privateMessagesTraversalTaskExecutor.phase.name,\n                currentState = actual,\n                reason = rule,\n                result = actual,\n                inputOrigin = \"STATE_MACHINE_DECISION\",\n                // Codec caps this field at 80 chars; rule is the typed\n                // reason field and the other two facts remain complete here.\n                inputOriginEvidence = \"expected=\" + expected + \";next=\" + nextAction\n            ))\n        }\n    }\n\n    fun isPrivateFollowUpActive(): Boolean = privateMessagesTraversalTaskExecutor.activePrivateFollowUp != null\n"
    ],
    [
      "                \"cacheWrite=false；保持检查点，待原行新鲜可操作证据确认；scope=$scope\")\n            if (!listEvaluation.incompleteUnreadAllowsIndependentTraversal) {\n                recoverRetryablePrivateList(\"PRIVATE_INCOMPLETE_UNREAD_ROW\")\n                return",
      "                \"cacheWrite=false；保持检查点，待原行新鲜可操作证据确认；scope=$scope\")\n            if (!listEvaluation.incompleteUnreadAllowsIndependentTraversal) {\n                recordPrivateDecisionEvidence(\"INCOMPLETE_UNREAD_EVIDENCE\",\n                    \"RETRY_ON_FRESH_LIST\", \"RETRYABLE\", \"RECOVER_RETRYABLE_PRIVATE_LIST\")\n                recoverRetryablePrivateList(\"PRIVATE_INCOMPLETE_UNREAD_ROW\")\n                return"
    ],
    [
      "            if (privateMessagesTraversalTaskExecutor.hasUnresolvedVisibleEdgeEvidence(snapshot)) {\n                recordPrivateUnreadDiagnostic(\"HANDOFF_BLOCKED\", RunLogLevel.WARN, \"BLOCKED\", \"AI 私聊异常会话[HANDOFF_BLOCKED]：边缘未读证据尚未明确；重新观察，不计为已读\")\n                scheduleSessionListStabilityRetry(\"边缘未读证据待复核\")\n                return",
      "            if (privateMessagesTraversalTaskExecutor.hasUnresolvedVisibleEdgeEvidence(snapshot)) {\n                recordPrivateUnreadDiagnostic(\"HANDOFF_BLOCKED\", RunLogLevel.WARN, \"BLOCKED\", \"AI 私聊异常会话[HANDOFF_BLOCKED]：边缘未读证据尚未明确；重新观察，不计为已读\")\n                recordPrivateDecisionEvidence(\"UNRESOLVED_EDGE_EVIDENCE\",\n                    \"NO_TASK_HANDOFF\", \"BLOCKED\", \"SCHEDULE_FRESH_LIST_RECHECK\")\n                scheduleSessionListStabilityRetry(\"边缘未读证据待复核\")\n                return"
    ]
  ]
}

def restore_d02r_source(path, source):
    if path == STORE_PATH:
        if git_blob(source.encode("utf-8")) != STORE_SUCCESSOR:
            raise AssertionError("D02-R recovery evidence follow-up SHA changed")
        for old, new in reversed(STORE_C1_EDITS):
            if source.count(new) != 1:
                raise AssertionError("D02-C1 streak inverse anchor ambiguous")
            source = source.replace(new, old, 1)
        if git_blob(source.encode("utf-8")) != STORE_C1_PREDECESSOR:
            raise AssertionError("D02-C1 streak predecessor not reconstructed")
        for old, new in reversed(STORE_FOLLOWUP_EDITS):
            if source.count(new) != 1:
                raise AssertionError("D02-R recovery evidence inverse anchor ambiguous")
            source = source.replace(new, old, 1)
        if git_blob(source.encode("utf-8")) != SOURCE[path][1]:
            raise AssertionError("D02-R recovery evidence predecessor not reconstructed")
    if path == EXPORT_PATH:
        if git_blob(source.encode("utf-8")) != EXPORT_SUCCESSOR:
            raise AssertionError("D02-R export follow-up SHA changed")
        for old, new in reversed(EXPORT_LINK_EDITS):
            if source.count(new) != 1:
                raise AssertionError("D02-R screenshot link inverse anchor ambiguous")
            source = source.replace(new, old, 1)
        if git_blob(source.encode("utf-8")) != EXPORT_LINK_PREDECESSOR:
            raise AssertionError("D02-R screenshot link predecessor not reconstructed")
        for old, new in reversed(EXPORT_FOLLOWUP_EDITS):
            if source.count(new) != 1:
                raise AssertionError("D02-R export follow-up inverse anchor ambiguous")
            source = source.replace(new, old, 1)
        if git_blob(source.encode("utf-8")) != EXPORT_PREDECESSOR:
            raise AssertionError("D02-R export predecessor not reconstructed")
    if path not in EDITS:
        return source
    previous, current = SOURCE[path]
    if git_blob(source.encode("utf-8")) != current:
        raise AssertionError("D02-R current source SHA changed: " + path)
    for old, new in reversed(EDITS[path]):
        if source.count(new) != 1:
            raise AssertionError("D02-R inverse source anchor ambiguous: " + path)
        source = source.replace(new, old, 1)
    if git_blob(source.encode("utf-8")) != previous:
        raise AssertionError("D02-R prior source SHA not reconstructed: " + path)
    return source

class PpD02RFullContractMigrationTest(unittest.TestCase):
    def historical_all_source_sha_pins_and_historical_exact_inverse(self):
        for path, (old, new) in SOURCE.items():
            with self.subTest(path=path):
                source = (ROOT / path).read_text(encoding="utf-8")
                current = {EXPORT_PATH: EXPORT_SUCCESSOR, STORE_PATH: STORE_SUCCESSOR}.get(path, new)
                self.assertEqual(current, git_blob(source.encode("utf-8")))
                self.assertEqual(old, git_blob(restore_d02r_source(path, source).encode("utf-8")))

    def test_diagnostic_only_and_real_producer_linkage(self):
        def read(path):
            return (ROOT / path).read_text(encoding="utf-8")
        policy = read("core/src/main/kotlin/com/freedom/core/logging/RunIncidentClassificationPolicy.kt")
        store = read("app/src/main/java/com/freedom/data/RunIncidentEvidenceStore.kt")
        manager = read("app/src/main/java/com/freedom/data/RunDiagnosticsManager.kt")
        ocr = read("app/src/main/java/com/freedom/adapters/social/momo/MomoChatMessageOcrProcessor.kt")
        export = read("app/src/main/java/com/freedom/data/RunIncidentAiExport.kt")
        business = read("business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt")
        self.assertIn("DIAGNOSTIC_ONLY", policy)
        self.assertIn("consecutiveFailures", store)
        self.assertIn("LEVEL_OR_STREAK_CHANGE", store)
        self.assertIn("MAX_PAGE_EVIDENCE_BYTES", store)
        self.assertIn("WINDOW_ELAPSED_TIMER", store)
        self.assertIn("scheduleIncidentExpiry", manager)
        self.assertIn("recordInput(RunDiagnosticInput(", read("app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt"))
        self.assertIn("batch.effectiveObservationBatchId", ocr)
        self.assertIn("onEvidence(evidenceId, kind, status", ocr)
        self.assertIn("SOURCE_CALLBACK_REFERENCED", export)
        self.assertIn("EVIDENCE_STATE_DECISION", business)
        self.assertIn("writeSelectedRun(", export)
        self.assertIn("Selection output must stay outside the sealed source", export)
        self.assertIn('sha256File(file)', export)
        self.assertIn('decision_trace_meta.json', export)
        self.assertIn('output.toPath().toAbsolutePath().normalize()', export)
        self.assertNotIn('dispatchGesture(', business)

    def historical_changed_invariants_are_rejected_without_disabling_legacy_guards(self):
        for path, (old, new) in SOURCE.items():
            text = (ROOT / path).read_text(encoding="utf-8")
            with self.subTest(path=path), self.assertRaises(AssertionError):
                restore_d02r_source(path, text + "\n// unexpected mutation\n")
