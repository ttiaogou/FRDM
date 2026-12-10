package com.freedom.observation.storage

import com.freedom.observation.api.Observation
import com.freedom.observation.api.ObservationExitState
import com.freedom.observation.api.ObservationRecovery
import com.freedom.observation.api.ObservationStats
import com.freedom.observation.event.*
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.ArrayDeque
import java.util.PriorityQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** Unified archive owner with separate normal-log and rolling-node write lanes. */
internal class ObservationStore(
    private val rootPath: File,
    private val protectPendingNode: (ObservationEvent) -> Boolean = { false }
) {
    data class Line(
        val event: ObservationEvent,
        val bytes: ByteArray,
        val archiveGroup: String
    )

    class Part(
        file: File,
        val limit: Long
    ) : java.io.Closeable {
        private val source = FileInputStream(file)
        private var input = BufferedInputStream(source)
        val archiveGroup = file.parentFile?.let { parent ->
            if (parent.parentFile?.name == "incidents") "incidents/${parent.name}" else parent.name
        } ?: "normal"
        private var remaining = limit
        private var previous = 0L

        fun next(
            sessionId: String,
            prefixOnly: Boolean,
            check: () -> Unit,
            corrupt: () -> Unit
        ): Line? {
            while (remaining > 0) {
                check()
                val bytes = ByteArrayOutputStream()
                var oversized = false
                while (remaining > 0) {
                    if (remaining % 4096L == 0L) check()
                    val value = input.read()
                    if (value < 0) {
                        remaining = 0;
                        corrupt();
                        return null
                    }
                    remaining--
                    if (value == '\n'.code) break
                    if (bytes.size() < ObservationCodec.MAX_EVENT_BYTES) bytes.write(value) else oversized = true
                }
                val raw = bytes.toByteArray()
                val event = if (oversized) null else runCatching {
                    ObservationCodec.decode(String(raw, Charsets.UTF_8))
                }.getOrNull()
                if (event != null && event.processSessionId == sessionId && (event.repeat?.firstSequence ?: event.sequence) > previous) {
                    previous = event.sequence
                    return Line(event, raw, archiveGroup)
                }
                corrupt()
                if (prefixOnly) return null
            }
            return null
        }

        fun rewind() {
            source.channel.position(0)
            input = BufferedInputStream(source)
            remaining = limit
            previous = 0
        }

        override fun close() = source.close()
    }

    class SnapshotFile(
        val sessionId: String,
        private val parts: List<Part>,
        private val nodePayloads: Map<String, FileInputStream>,
        val sealed: Boolean,
        val losses: List<Long>?,
        private val release: () -> Unit
    ) : java.io.Closeable {
        private val closed = AtomicBoolean(false)
        val byteLimit = parts.sumOf { it.limit }
        val archiveGroups = parts.map { it.archiveGroup }.toSet()

        fun rewind() = parts.forEach { it.rewind() }

        /** Read only the original ordinary-node payload selected for this export.
         * Open file descriptors retain the actual immutable bytes even after rolling unlink. */
        fun readNodeAttachment(event: ObservationEvent, id: String): ByteArray? = runCatching {
            if (closed.get() || event.processSessionId != sessionId || id != "node-tree") return@runCatching null
            val item = event.attachments.single { it.attachmentId == id && it.availability == AttachmentAvailability.AVAILABLE }
            val stream = nodePayloads[event.eventId] ?: return@runCatching null
            stream.channel.position(0)
            readVerifiedAttachment(stream, item)
        }.getOrNull()

        /** Merge one head per ordered file, not all events in memory. No JSON parsing on the eviction path. */
        fun records(
            prefixOnly: Boolean = false,
            check: () -> Unit = {},
            corrupt: () -> Unit = {},
            archiveGroup: String? = null
        ): Sequence<Line> =
            sequence {
                val heads = PriorityQueue<Pair<Line, Part>>(compareBy { it.first.event.sequence })
                for (part in parts.filter { archiveGroup == null || it.archiveGroup == archiveGroup })
                    part.next(sessionId, prefixOnly, check, corrupt)?.let { heads.add(it to part) }
                var previous = 0L
                while (heads.isNotEmpty()) {
                    check()
                    val (line, part) = heads.remove()
                    if ((line.event.repeat?.firstSequence ?: line.event.sequence) > previous) {
                        previous = line.event.sequence
                        yield(line)
                    } else corrupt()
                    part.next(sessionId, prefixOnly, check, corrupt)?.let { heads.add(it to part) }
                }
            }

        override fun close() {
            if (closed.compareAndSet(false, true)) try {
                parts.forEach { runCatching { it.close() } }
                nodePayloads.values.toSet().forEach { runCatching { it.close() } }
            } finally {
                release()
            }
        }
    }

    // Each independently ordered lane has its own verified export prefix.
    data class ExportCutoff(
        val logSequence: Long = 0,
        val nodeSequence: Long = 0,
        val nodeGroups: Map<String, String> = emptyMap(),
        val logGroups: Map<String, String>? = null
    ) {
        fun forEvent(event: ObservationEvent): Long =
            if (event.eventType == "PAGE_SNAPSHOT") nodeSequence else logSequence

        // A node may have moved from the normal ring into a new incident since
        // export selection. The earlier normal export does not consume that archive.
        fun includes(event: ObservationEvent, archiveGroup: String): Boolean =
            if (event.eventType == "PAGE_SNAPSHOT") event.sequence <= nodeSequence &&
                nodeGroups[event.eventId] == archiveGroup
            else event.sequence <= logSequence && (logGroups == null || logGroups[event.eventId] == archiveGroup)
    }

    sealed class AppendResult {
        object Written : AppendResult()

        object BudgetReached : AppendResult()

        object Failed : AppendResult()

        data class Rolled(
            val droppedNormalEvents: Long
        ) : AppendResult()

        data class FailedAfterRoll(
            val droppedNormalEvents: Long
        ) : AppendResult()
    }

    private data class Segment(
        var file: File,
        var count: Long = 0,
        var bytes: Long = 0,
        var lastSequence: Long = 0,
        // Only the still-outstanding reads of a current-process trigger; not persisted.
        var pendingSceneParts: Set<String> = emptySet()
    )

    private data class ActiveCycle(
        val segment: Segment,
        var valid: Boolean = true
    )

    private val root by lazy { rootPath.canonicalFile }
    private val sessionsRoot by lazy { File(root, "sessions") }
    private val normalRoot by lazy { File(root, "normal") }
    private val unknownRoot by lazy { File(root, "unknown") }
    private val anomalyRoot by lazy { File(root, "anomaly") }
    private val rollingRoots by lazy { listOf(normalRoot, unknownRoot, anomalyRoot) }
    private val incidentsRoot by lazy { File(root, "incidents") }
    private var current: File? = null
    private var writable = true
    private val nodeLock = Any()
    private var nodeWritable = false
    private var normalBytes = 0L
    private var nodeBytes = 0L
    private var importantBytes = 0L
    private var attachmentBytes = 0L
    private var historyBytes = 0L
    private var partCount = 0
    private val ordinary = ArrayDeque<Segment>()
    private val nodeParts = ArrayDeque<Segment>()
    private var importantTail: Segment? = null
    private val recentFiles = LinkedHashMap<String, Segment>()
    private val activeCycles = LinkedHashMap<Pair<String, String>, ActiveCycle>()
    private val completedCycles = HashMap<String, MutableSet<File>>()
    private val snapshotPins = ConcurrentHashMap<String, Int>()
    private val retired = LinkedHashSet<File>()

    // History eviction counts fault archives only. Normal rotation has a
    // separate physical-part counter; current writes rejected remain losses.
    private val historyEvictions = AtomicLong()
    private val normalHistoryRetired = AtomicLong()
    private val incidentSceneRetired = AtomicLong()

    @Volatile private var cycleDrops = 0L

    private val attachmentFailures = AtomicLong()
    private var lastLossCheckpoint: String? = null

    fun retentionLosses(): Triple<Long, Long, Long> = Triple(historyEvictions.get(), cycleDrops, attachmentFailures.get())

    fun additionalRetentionCounts(): Pair<Long, Long> = normalHistoryRetired.get() to incidentSceneRetired.get()

    /** Existing capacity accounting, read only by the background exporter. */
    @Synchronized fun storageUsage(): Map<String, Long> = synchronized(nodeLock) {
        val unknownBytes = directoryBytes(unknownRoot)
        val anomalyBytes = directoryBytes(anomalyRoot)
        mapOf("normalLogAndPayloadBytes" to (normalBytes - unknownBytes - anomalyBytes).coerceAtLeast(0),
            "unknownArchiveBytes" to unknownBytes, "anomalyArchiveBytes" to anomalyBytes, "rollingNodeBytes" to nodeBytes,
            "faultLogBytes" to importantBytes, "faultAttachmentBytes" to attachmentBytes,
            "archiveAndSessionMetadataBytesExcludingRollingNodes" to historyBytes)
    }

    /** Node persistence never acquires the log/archive monitor. Shared operations acquire
     * that monitor first and the node lock second. The callback must not enter log storage. */
    internal fun <T> withNodeStorage(action: () -> T): T = synchronized(nodeLock, action)

    @Synchronized fun openSession(sessionId: String): List<ObservationRecovery> = synchronized(nodeLock) {
        require(SESSION_ID.matches(sessionId))
        check(current == null)
        if (!sessionsRoot.exists()) check(sessionsRoot.mkdirs())
        require(
            sessionsRoot.isDirectory &&
                sessionsRoot.canonicalFile.parentFile == root &&
                sessionsRoot.canonicalFile.name == "sessions"
        )
        writable = false
        nodeWritable = false
        rollingRoots.forEach { ensureDirectory(it, root) }
        ensureDirectory(incidentsRoot, root)
        migrateLegacyParts()
        // A process may have exited after writing a payload but before its event.
        // Normal attachments are owned by persisted events. Do not remove payloads
        // when the corresponding event stream is corrupt or unreadable.
        for (archive in rollingRoots) {
            val ownedPayloads = LinkedHashSet<File>()
            var readable = true
            for (file in archive.listFiles().orEmpty().filter(::isPart)) {
                runCatching {
                    Part(checkedFile(archive, file), file.length()).use { part ->
                        while (true) {
                            val event = part.next(partSession(file), false, {}, { readable = false })?.event ?: break
                            ownedPayloads.addAll(normalPayloads(archive, event))
                        }
                    }
                }.onFailure { readable = false }
            }
            if (readable) archive.listFiles().orEmpty()
                .filter { ATTACHMENT_FILE.matches(it.name) && it !in ownedPayloads }
                .forEach { orphan ->
                    if (!runCatching { checkedFile(archive, orphan).delete() }.getOrDefault(false))
                        attachmentFailures.incrementAndGet()
                }
        }
        refreshUsage()
        completedCycles.clear()
        retired.clear()
        val reports = ArrayList<ObservationRecovery>()
        for (directory in sessions().sortedBy { it.lastModified() }) {
            val files = eventFiles(directory)
            var valid = 0
            var corrupt = 0
            var crash = false
            var unreadable = false
            val openIncidents = LinkedHashSet<String>()
            var incidentIndexLimited = false
            try {
                snapshot(directory).use { snap ->
                    for (line in snap.records(prefixOnly = true, corrupt = { corrupt++ })) {
                        val event = line.event
                        if (event.component == "app.uncaught" &&
                            event.eventType == "thread.uncaught" &&
                            event.exception?.failureClass == ObservationFailureClass.CRASH
                        ) crash = true
                        event.incident?.let { incident ->
                            if (incident.state == ObservationIncidentState.OPEN) {
                                if (incident.incidentId in openIncidents || openIncidents.size < 64)
                                    openIncidents.add(incident.incidentId)
                                else incidentIndexLimited = true
                            } else openIncidents.remove(incident.incidentId)
                        }
                        valid++
                    }
                }
            } catch (_: Exception) {
                unreadable = true
            }
            val state = when {
                unreadable -> ObservationExitState.UNREADABLE
                corrupt > 0 -> ObservationExitState.CORRUPT_TAIL
                files.isEmpty() && !File(directory, FORMAT).isFile -> ObservationExitState.EVENT_FILE_MISSING
                valid == 0 -> ObservationExitState.EMPTY
                crash -> ObservationExitState.CRASH
                !File(directory, SEALED).isFile -> ObservationExitState.UNKNOWN_EXIT
                else -> ObservationExitState.NORMAL
            }
            reports += ObservationRecovery(
                directory.name, state, valid, corrupt,
                when (state) {
                    ObservationExitState.UNREADABLE -> "EVENT_FILE_UNREADABLE"
                    ObservationExitState.EVENT_FILE_MISSING -> "EVENT_FILE_MISSING"
                    ObservationExitState.EMPTY -> "EMPTY_EVENT_FILE"
                    ObservationExitState.CORRUPT_TAIL -> "CORRUPT_JSONL_TAIL"
                    else -> null
                },
                interruptedIncidentIds = if (state == ObservationExitState.NORMAL) emptyList()
                    else openIncidents.toList(),
                incidentIndexLimited = incidentIndexLimited
            )
            // Only published, complete cycle files are candidates. No history event scan is needed for replacement.
            files.filter { partName(it).startsWith("done-") && it.isFile }.sortedBy { it.lastModified() }.forEach { file ->
                completedCycles.getOrPut(partName(file).split('-')[2]) { LinkedHashSet() }.add(file)
            }
        }
        val directory = checkedFile(sessionsRoot, File(sessionsRoot, sessionId))
        check(!directory.exists() && directory.mkdirs()) { "SESSION_ALREADY_EXISTS" }
        current = directory
        ordinary.clear()
        nodeParts.clear()
        importantTail = null
        recentFiles.clear();
        activeCycles.clear()
        // A process can die after publishing the replacement and before retiring its predecessor.
        completedCycles.values.forEach { files ->
            val latest = files.maxByOrNull { it.lastModified() }
            files.filter { it != latest }.forEach { if (retireCycle(it)) files.remove(it) }
        }
        // Restore the independent rolling inventories from existing on-disk parts.
        rollingFiles().filter { it.isFile && (partName(it).startsWith("normal-") || isPayloadPart(it) ||
            partName(it).startsWith("sample-")) }
            .sortedBy { it.lastModified() }.forEach { file ->
                val segment = Segment(file, count = countPart(file), bytes = file.length(),
                    lastSequence = if (isNodePart(file)) nodePartEvent(file)?.sequence ?: 0L else 0L)
                if (isNodePart(file)) nodeParts.addLast(segment) else ordinary.addLast(segment)
            }
        // A previous process cannot publish an unfinished cycle as a complete sample.
        rollingFiles().filter { it.isFile && partName(it).startsWith("cycle-") }.forEach { file ->
            val segment = Segment(file, count = countPart(file), bytes = file.length())
            check(rename(segment, "normal-" + partName(file).substringAfterLast('-')))
            ordinary.addLast(segment)
        }
        refreshUsage()
        lastLossCheckpoint = null
        writeMarker(File(directory, FORMAT), "global-segments-v2\n")
        writeMarker(File(directory, OPEN), "open\n")
        pruneEmptySessions()
        // Trim each normal inventory independently at upgrade/start as well as on append. Latest complete samples are
        // never evicted just because a process restarted.
        while (normalBytes > NORMAL_BUDGET || rollingLogPartCount() > MAX_NORMAL_PARTS) {
            val victims = rollingVictims()
            if (victims.isNotEmpty()) {
                if (!victims.all { retireRollingPart(it) }) break
            } else {
                val sample = completedCycles.values.flatten().minByOrNull { it.lastModified() } ?: break
                if (!retireCycle(sample)) break
                completedCycles.values.forEach { it.remove(sample) }
            }
        }
        check(normalBytes <= NORMAL_BUDGET && rollingLogPartCount() <= MAX_NORMAL_PARTS)
        pruneEmptyIncidents()
        check(makeImportantRoom(0))
        check(makeNodeRoom(0, newPart = false))
        pruneEmptySessions()
        check(makeRoom(0, refresh = true))
        writable = true
        nodeWritable = true
        reports
    }

    /** Normal segments are promoted in place when referenced, with their original IDs and sequence. */
    @Synchronized fun prepareCycle(input: ObservationEvent): ObservationEvent {
        var event = input
        val incident = event.incident
        val round = cycleKey(event)?.let(activeCycles::get)
        val normalEvent = isNormal(event)
        if (incident != null) synchronized(nodeLock) {
            val destination = incidentDirectory(event)
            val refs = incident.evidenceEventIds.filter { it != event.eventId }
            val retainedNodes = nodeParts.mapNotNull { segment ->
                nodePartEvent(segment.file)?.let { it to segment }
            }
            val nodesById = retainedNodes.associate { (record, segment) -> record.eventId to segment }
            val refSegments = refs.mapNotNull { recentFiles[it] ?: nodesById[it] }
            var unavailable = refSegments.size != refs.size
            // The in-memory timeline is intentionally smaller than the rolling disk pool.
            // On the first fault, also freeze attributable node parts still on disk.
            val rollingNodes = if (incident.firstSequence == (event.repeat?.firstSequence ?: event.sequence)) retainedNodes
                .filter { (record, _) -> priorNodeBelongsToFault(record, event) }.map { it.second }
            else emptyList()
            // Freeze the round prefix once at the actual first fault. Later
            // evidence follows explicit references, never the round's former archive.
            if (round != null) round.valid = false
            val roundPrefix = round?.segment?.takeIf { incident.firstSequence == (event.repeat?.firstSequence ?: event.sequence) }
            val segments = (refSegments + listOfNotNull(roundPrefix) + rollingNodes).distinct()
            val protected = segments.map { it.file }.toSet() + File(destination, "incident.id")
            for (segment in segments) {
                if (!freezeSegment(segment, destination, protected)) unavailable = true
            }
            if (unavailable) event = event.copy(
                incident = incident.copy(
                    captureState = ObservationCaptureState.PARTIAL,
                    missingReason = "EVIDENCE_FREEZE_LIMIT"
                )
            )
        }
        val key = cycleKey(event) ?: return event
        if (event.attributes["obs_cycle_phase"] != "COMPLETE") return event
        val track = activeCycles[key]
        val valid = track != null &&
            track.valid &&
            event.attributes["obs_cycle_admission"] == "CLEAN" &&
            event.result == ObservationResult.SUCCESS &&
            normalEvent
        return event.copy(attributes = event.attributes + ("obs_cycle_commit" to if (valid) "VALID" else "INCOMPLETE"))
    }

    private fun freezeSegment(segment: Segment, destination: File, protected: Set<File>): Boolean {
        if (!segment.file.isFile) return false
        if (segment.file.parentFile !in rollingRoots) return true
        val nodePart = isNodePart(segment.file)
        val nodeEventId = if (nodePart) nodePartEvent(segment.file)?.eventId else null
        val payloads = payloadsForPart(segment.file)
        val payloadBytes = payloads.sumOf { it.length() }
        val shared = payloads.any { SHARED_NODE_FILE.matches(it.name) }
        val addedPayloadBytes = payloads.filterNot {
            SHARED_NODE_FILE.matches(it.name) && checkedFile(destination, File(destination, it.name)).isFile
        }.sumOf { it.length() }
        if (!makeImportantRoom(segment.bytes + addedPayloadBytes + ObservationCodec.MAX_EVENT_BYTES + 1,
                newPart = true, protected = protected)) return false
        if (nodePart && !makeRoom(segment.bytes + addedPayloadBytes, newPart = true)) return false
        if (!nodePart && shared && !makeRoom(payloads.filter {
                SHARED_NODE_FILE.matches(it.name) && !checkedFile(destination, File(destination, it.name)).isFile
            }.sumOf { it.length() })) return false
        val priorFile = segment.file
        if (!runCatching {
                rename(segment, if (isPayloadPart(priorFile) || partName(priorFile).startsWith("sample-")) partName(priorFile)
                    else "frozen-" + partName(priorFile).substringAfterLast('-'), destination)
            }.getOrDefault(false)) return false
        if (nodePart) nodeParts.remove(segment) else ordinary.remove(segment)
        activeCycles.values.filter { it.segment === segment }.forEach { it.valid = false }
        retired.remove(priorFile)
        completedCycles.values.forEach { it.remove(priorFile) }
        completedCycles.entries.removeAll { it.value.isEmpty() }
        if (nodePart) {
            // Frozen evidence now belongs to the existing incident/log owner.
            nodeEventId?.let { recentFiles[it] = segment }
            while (recentFiles.size > 4096) recentFiles.remove(recentFiles.keys.first())
            // A shared node may still have normal owners, or already have a
            // verified copy in this incident. Account actual physical bytes.
            refreshUsage()
        } else if (shared) {
            refreshUsage()
        } else {
            normalBytes -= segment.bytes + payloadBytes
            importantBytes += segment.bytes
            attachmentBytes += payloadBytes
        }
        return !nodePart || payloadBytes > 0L
    }

    /** A delayed node can still join its already-persisted first fault, using
     * the original identity. No substitute incident is created. */
    @Synchronized fun freezeLateNode(node: ObservationEvent, fault: ObservationEvent) {
        val incident = fault.incident ?: return
        if (incident.firstSequence != (fault.repeat?.firstSequence ?: fault.sequence) || !priorNodeBelongsToFault(node, fault)) return
        val destination = recentFiles[fault.eventId]?.file?.takeIf { it.isFile }?.parentFile ?: return
        if (destination == normalRoot || readIncidentOwner(destination) !=
            "${fault.processSessionId}\n${incident.incidentId}\n") return
        synchronized(nodeLock) {
            val segment = nodeParts.firstOrNull {
                it.lastSequence == node.sequence && partSession(it.file) == node.processSessionId &&
                    nodePartEvent(it.file)?.eventId == node.eventId
            } ?: return
            if (!freezeSegment(segment, destination, setOf(segment.file, File(destination, "incident.id"))))
                attachmentFailures.incrementAndGet()
        }
    }

    fun append(
        event: ObservationEvent,
        normal: Boolean,
        bytes: ByteArray = ObservationCodec.encodeLine(event),
        incidentBoundary: Boolean = false,
        archivePrior: List<Pair<File, ObservationEvent>> = emptyList()
    ): AppendResult = if (isOrdinaryNode(event)) synchronized(nodeLock) {
        appendNode(event, bytes)
    } else synchronized(this) {
        appendLog(event, normal, bytes, incidentBoundary, archivePrior)
    }

    private fun isOrdinaryNode(event: ObservationEvent) =
        event.eventType == "PAGE_SNAPSHOT" && event.incident == null

    private fun appendNode(event: ObservationEvent, bytes: ByteArray): AppendResult {
        val directory = current ?: return AppendResult.Failed
        if (!nodeWritable || bytes.size - 1 > ObservationCodec.MAX_EVENT_BYTES) return AppendResult.Failed
        return try {
            val file = partFile(normalRoot, directory.name, "nodes-${number(event.sequence)}.jsonl")
            check(!file.exists())
            if (!makeNodeRoom(bytes.size.toLong(), normalPayloads(normalRoot, event).singleOrNull()))
                return AppendResult.BudgetReached
            FileOutputStream(file).use { output ->
                output.write(bytes)
                output.fd.sync()
            }
            nodeBytes += bytes.size
            nodeParts.addLast(Segment(file, 1L, bytes.size.toLong(), event.sequence))
            AppendResult.Written
        } catch (_: Exception) {
            // Failure of the node lane must not disable ordinary log persistence.
            nodeWritable = false
            AppendResult.Failed
        }
    }

    private fun appendLog(event: ObservationEvent, normal: Boolean, bytes: ByteArray,
                          incidentBoundary: Boolean, archivePrior: List<Pair<File, ObservationEvent>>): AppendResult {
        val directory = current ?: return AppendResult.Failed
        if (!writable || bytes.size - 1 > ObservationCodec.MAX_EVENT_BYTES) return AppendResult.Failed
        var dropped = 0L

        fun rejected() = if (dropped > 0L) AppendResult.FailedAfterRoll(dropped) else AppendResult.BudgetReached
        return try {
            val key = cycleKey(event)
            val phase = event.attributes["obs_cycle_phase"]
            val tracked = key?.let(activeCycles::get)
            val ordinaryEvent = event.incident == null
            val destination = if (ordinaryEvent) rollingRoot(event) else incidentDirectory(event)
            val normalPayload = ordinaryEvent && event.attachments.any { it.availability == AttachmentAvailability.AVAILABLE }
            val cycle = if (destination == normalRoot && !normalPayload) tracked?.takeIf {
                it.valid &&
                    partName(it.segment.file).startsWith("cycle-")
            } else null
            val start = destination == normalRoot && !normalPayload && phase == "START" &&
                event.attributes["obs_cycle_admission"] == "CLEAN" && key != null && tracked == null &&
                activeCycles.size < MAX_ACTIVE_CYCLES
            val archiveKey = event.archiveSummary?.groupId
            val segment = when {
                archiveKey != null -> Segment(partFile(destination, directory.name,
                    "${if (event.attachments.any { it.availability == AttachmentAvailability.AVAILABLE }) "evidence" else "sample"}-$archiveKey-${number(event.sequence)}.jsonl"))
                !ordinaryEvent -> importantTail?.takeIf {
                    it.file.parentFile == destination && event.attachments.isEmpty() && it.file.isFile &&
                        it.bytes + bytes.size <= SEGMENT_BYTES &&
                        importantBytes + attachmentBytes + bytes.size <= IMPORTANT_BUDGET
                } ?: Segment(partFile(destination, directory.name, "important-${number(event.sequence)}.jsonl"))
                normalPayload -> Segment(partFile(destination, directory.name, "evidence-${number(event.sequence)}.jsonl"))
                destination != normalRoot -> Segment(partFile(destination, directory.name, "normal-${number(event.sequence)}.jsonl"))
                // The actual boundary may be referenced by several incidents.
                // Isolate it before promotion, not the unrelated normal tail.
                incidentBoundary -> Segment(partFile(normalRoot, directory.name, "normal-${number(event.sequence)}.jsonl"))
                cycle != null -> cycle.segment
                start -> Segment(partFile(normalRoot, directory.name, "cycle-${kindHash(key!!.first)}-${number(event.sequence)}.jsonl"))
                else -> ordinary.lastOrNull {
                    it.file.parentFile == normalRoot && partSession(it.file) == directory.name &&
                        !isPayloadPart(it.file) && it.bytes + bytes.size <= SEGMENT_BYTES
                } ?: Segment(partFile(normalRoot, directory.name, "normal-${number(event.sequence)}.jsonl"))
            }
            val newPart = !segment.file.exists()
            if (ordinaryEvent) {
                while (normalBytes + bytes.size > NORMAL_BUDGET ||
                    (newPart && rollingLogPartCount() >= MAX_NORMAL_PARTS)
                ) {
                    val victims = rollingVictims(exclude = segment, protectedArchive = archiveKey)
                    if (victims.isEmpty()) return rejected()
                    for (victim in victims) {
                        if (!retireRollingPart(victim, countHistory = false)) return rejected()
                        dropped += victim.count
                    }
                }
            } else if (!makeImportantRoom(bytes.size.toLong(), newPart,
                    protected = incidentFiles(event) + segment.file)) return rejected()
            if (!makeRoom(bytes.size.toLong(), newPart = newPart)) return rejected()
            if (newPart && partCount >= MAX_PARTS) return rejected()
            FileOutputStream(segment.file, true).use { output ->
                output.write(bytes)
                // Per-record sync for important/cycle completion, otherwise each segment every 32 records.
                if (!ordinaryEvent || !normal || archiveKey != null || phase == "COMPLETE" ||
                    event.repeat != null || (segment.count + 1) % 32 == 0L) output.fd.sync()
            }
            if (newPart) partCount++
            segment.count += event.repeat?.count?.toLong() ?: 1L
            segment.lastSequence = event.sequence
            segment.bytes += bytes.size
            historyBytes += bytes.size
            if (ordinaryEvent) {
                normalBytes += bytes.size
                if (start) activeCycles[key!!] = ActiveCycle(segment)
                else if ((cycle == null || incidentBoundary) && segment !in ordinary) ordinary.addLast(segment)
            } else {
                importantBytes += bytes.size
                importantTail = if (event.attachments.isEmpty() && archiveKey == null) segment else null
            }
            recentFiles[event.eventId] = segment
            while (recentFiles.size > 4096) recentFiles.remove(recentFiles.keys.first())
            if (archiveKey != null) {
                if (event.eventType == "PAGE_PREPRESERVED_SCENE") {
                    val parent = event.correlation.parentEventId?.let(recentFiles::get)
                    val part = event.attributes["scene_part"]
                    if (parent != null && part != null) parent.pendingSceneParts -= part
                } else {
                    segment.pendingSceneParts = when (event.attributes["scene_state"]) {
                        "REQUESTED" -> setOf("NODES", "SCREENSHOT")
                        "CAPTURE_BUSY_SCREENSHOT" -> setOf("NODES")
                        "CAPTURE_BUSY_NODES" -> setOf("SCREENSHOT")
                        else -> emptySet()
                    }
                }
                runCatching { retireSupersededArchive(archivePrior + (segment.file to event), segment.file) }
                    .onFailure { attachmentFailures.incrementAndGet() }
            }
            if (dropped > 0L) AppendResult.Rolled(dropped) else AppendResult.Written
        } catch (_: Exception) {
            writable = false
            if (dropped > 0L) AppendResult.FailedAfterRoll(dropped) else AppendResult.Failed
        }
    }

    @Synchronized fun noteCycle(
        event: ObservationEvent,
        written: Boolean
    ) {
        val key = cycleKey(event) ?: return
        val track = activeCycles[key] ?: return
        val phase = event.attributes["obs_cycle_phase"]
        // A separately archived non-fault step is not a missing normal step.
        // Only the source's actual terminal outcome determines completion;
        // a failed write or admission still invalidates the sample.
        if (phase == "STEP" && event.incident == null &&
            event.nature in setOf(ObservationNature.UNKNOWN, ObservationNature.ANOMALY)) {
            track.valid = track.valid && written && event.attributes["obs_cycle_admission"] == "CLEAN"
            return
        }
        track.valid = track.valid &&
            written &&
            isNormal(event) &&
            (phase == "STEP" || event.result == ObservationResult.SUCCESS) &&
            event.attributes["obs_cycle_admission"] == "CLEAN" &&
            track.segment.lastSequence == event.sequence &&
            (phase != "START" || track.segment.count == 1L)
        if (phase != "COMPLETE" && phase != "ABORT" && phase != "DEFERRED") return
        val segment = track.segment
        if (!partName(segment.file).startsWith("cycle-")) {
            activeCycles.remove(key)
            return // already frozen as evidence
        }
        if (phase == "COMPLETE" && track.valid && event.attributes["obs_cycle_commit"] == "VALID") {
            // The complete file is synced before atomic publication and before the old sample is retired.
            if (!rename(segment, partName(segment.file).replaceFirst("cycle-", "done-${segment.count}-"))) {
                retireIncompleteCycle(key)
                return
            }
            activeCycles.remove(key)
            val published = completedCycles.getOrPut(kindHash(key.first)) { LinkedHashSet() }
            for (prior in published.toList()) {
                if (pinnedPart(prior)) retired.add(prior)
                else if (retireCycle(prior)) published.remove(prior)
            }
            published.add(segment.file)
        } else {
            retireIncompleteCycle(key)
        }
    }

    /** A terminal rejected at admission still ends sample eligibility. Keep its actual
     * prefix as ordinary evidence, never fabricate a terminal event or touch a complete sample. */
    @Synchronized fun retireIncompleteCycle(key: Pair<String, String>) {
        val track = activeCycles[key] ?: return
        track.valid = false
        val segment = track.segment
        if (partName(segment.file).startsWith("cycle-")) {
            check(rename(segment, "normal-" + partName(segment.file).substringAfterLast('-')))
            if (segment !in ordinary) ordinary.addLast(segment)
        }
        activeCycles.remove(key)
    }

    private fun cycleKey(event: ObservationEvent): Pair<String, String>? {
        val kind = event.attributes["obs_cycle_kind"] ?: return null
        return kind to (event.attributes["obs_cycle_id"] ?: return null)
    }

    private fun kindHash(kind: String) = sha256(kind.toByteArray(Charsets.UTF_8))

    private fun number(value: Long) = value.toString().padStart(20, '0')

    private fun rename(
        segment: Segment,
        name: String,
        destination: File = requireNotNull(segment.file.parentFile)
    ): Boolean {
        val target = partFile(destination, partSession(segment.file), name)
        if (target.exists()) return false
        // Sync the complete prefix before publishing a new retention class.
        FileOutputStream(segment.file, true).use { it.fd.sync() }
        val payloads = if (segment.file.parentFile != destination) payloadsForPart(segment.file) else emptyList()
        // Shared node bytes stay with each retained owner. Ordinary attachments
        // still move in place; only a shared payload needs a verified copy.
        val moved = ArrayList<Pair<File, File>>()
        val created = ArrayList<File>()
        var temporary: File? = null
        var published = false
        try {
            for (payload in payloads) {
                val next = checkedFile(destination, File(destination, payload.name))
                if (SHARED_NODE_FILE.matches(payload.name)) {
                    if (next.exists()) {
                        if (!next.isFile || next.length() != payload.length() ||
                            sha256(next.readBytes()) != sha256(payload.readBytes())) return false
                    } else {
                        val temp = checkedFile(destination, File(destination, next.name + ".tmp"))
                        temporary = temp
                        FileOutputStream(temp).use { output ->
                            payload.inputStream().use { it.copyTo(output) }
                            output.fd.sync()
                        }
                        if (!temp.renameTo(next)) return false
                        created += next
                        temporary = null
                    }
                } else {
                    if (next.exists() || !payload.renameTo(next)) return false
                    moved += payload to next
                }
            }
            if (!segment.file.renameTo(target)) return false
            segment.file = target
            published = true
            for (payload in payloads.filter { SHARED_NODE_FILE.matches(it.name) }) {
                if (!deleteUnreferencedPayload(payload)) attachmentFailures.incrementAndGet()
            }
            return true
        } finally {
            temporary?.delete()
            if (!published) {
                moved.asReversed().forEach { (old, new) -> if (!new.renameTo(old)) attachmentFailures.incrementAndGet() }
                created.forEach { if (!it.delete()) attachmentFailures.incrementAndGet() }
            }
        }
    }

    private fun retireCycle(file: File): Boolean {
        if (!file.exists()) return true
        val size = file.length()
        val count = partName(file).split('-')[1].toLong()
        if (!deletePart(file)) return false
        normalBytes -= size
        pruneEmptySessions()
        cycleDrops += count
        return true
    }

    private fun pinned(directory: File) = (snapshotPins[directory.name] ?: 0) > 0

    private fun deletePart(file: File, retainPayload: File? = null): Boolean {
        if (!file.isFile ||
            !runCatching {
                checkedFile(file.parentFile!!, file);
                true
            }.getOrDefault(false)
        ) return false
        val size = file.length()
        val ordinaryNode = file.parentFile == normalRoot && isNodePart(file)
        val payloads = if (file.parentFile in rollingRoots) payloadsForPart(file) else emptyList()
        if (!file.delete()) return false
        for (payload in payloads) {
            val payloadSize = payload.length()
            if (payload == retainPayload) continue
            if (deleteUnreferencedPayload(payload)) {
                if (!payload.exists()) {
                    if (ordinaryNode) nodeBytes -= payloadSize else {
                        normalBytes -= payloadSize
                        historyBytes -= payloadSize
                    }
                }
            } else attachmentFailures.incrementAndGet()
        }
        if (!ordinaryNode) {
            historyBytes -= size
            partCount--
        }
        return true
    }

    private fun incidentFiles(event: ObservationEvent): Set<File> =
        event.incident?.evidenceEventIds.orEmpty().mapNotNull(recentFiles::get).map { it.file }.toSet()

    /** Prefer completed or interrupted historical archives. No separate live
     * incident index: the latest persisted owner fact is authoritative here. */
    private fun isOpenCurrentIncident(directory: File): Boolean {
        val owner = readIncidentOwner(directory)?.trimEnd()?.split('\n') ?: return true
        if (owner.size != 2) return true
        if (owner[0] != current?.name) return false
        var latest: ObservationEvent? = null
        var corrupt = false
        for (file in directory.listFiles().orEmpty().filter(::isPart)) {
            Part(checkedFile(directory, file), file.length()).use { part ->
                while (true) {
                    val event = part.next(partSession(file), false, {}, { corrupt = true })?.event ?: break
                    if (event.incident?.incidentId == owner[1] && event.sequence > (latest?.sequence ?: 0L))
                        latest = event
                }
            }
        }
        return corrupt || latest?.incident?.state.let { it == null || it == ObservationIncidentState.OPEN }
    }

    /** Only under byte pressure, release an intermediate, exclusively owned
     * scene payload. Preserve the event, its hash, first/latest scene per
     * evidence kind, and all shared or pinned evidence. */
    private fun retireIntermediateScene(directory: File): Boolean {
        if (directory.listFiles().orEmpty().filter(::isPart).any(::pinnedPart)) return false
        val scenes = ArrayList<Pair<File, ObservationEvent>>()
        val references = HashMap<File, Int>()
        // Resolve only this archive's own payloads, not every archive for each
        // reference. Shared prior-node payloads must also count as owners.
        fun ownedPayload(event: ObservationEvent, item: ObservationAttachment): File? {
            if (event.eventType == "PAGE_SNAPSHOT" && item.attachmentId == "node-tree")
                return snapshotPayload(directory, event, item).takeIf { it.isFile }
            return sequenceOf(referencedNodeFile(directory, event, item),
                attachmentFile(directory, event.eventId, item.attachmentId),
                scenePayloadFile(directory, event, item),
                storedPreservedNodePayload(directory, event, item)).filterNotNull().firstOrNull { it.isFile }
        }
        var corrupt = false
        for (file in directory.listFiles().orEmpty().filter(::isPart)) {
            var only: ObservationEvent? = null
            var count = 0
            Part(checkedFile(directory, file), file.length()).use { part ->
                while (true) {
                    val event = part.next(partSession(file), false, {}, { corrupt = true })?.event ?: break
                    count++
                    only = event
                    event.attachments.filter { it.availability == AttachmentAvailability.AVAILABLE }.forEach { item ->
                        val payload = ownedPayload(event, item)
                        if (payload != null) references[payload] = (references[payload] ?: 0) + 1
                    }
                }
            }
            val event = only
            if (count == 1 && event?.eventType == "PAGE_FAULT_SCENE" &&
                event.attachments.any { it.availability == AttachmentAvailability.AVAILABLE })
                scenes += file to event
        }
        if (corrupt) return false
        val intermediate = scenes.groupBy { (_, event) -> event.attributes["scene_part"] ?: "COMBINED" }
            .values.flatMap { group -> group.sortedBy { it.second.sequence }.drop(1).dropLast(1) }
            .sortedBy { it.second.sequence }
        for ((file, event) in intermediate) {
            val released = event.attachments.mapNotNull { item ->
                if (item.availability != AttachmentAvailability.AVAILABLE) null
                else ownedPayload(event, item)?.takeIf { references[it] == 1 }
                    ?.let { item.attachmentId to it }
            }.toMap()
            if (released.isEmpty()) continue
            // Retention changes availability, not the original acquisition
            // result or occurrence time. Keep that historical fact intact.
            val updated = event.copy(
                incident = event.incident?.copy(captureState = ObservationCaptureState.PARTIAL,
                    missingReason = "SCENE_RETENTION_LIMIT"),
                attachments = event.attachments.map { item ->
                    if (item.attachmentId in released) item.copy(
                        availability = AttachmentAvailability.NOT_AVAILABLE, missingReason = "SCENE_RETENTION_LIMIT")
                    else item
                })
            val encoded = ObservationCodec.encodeLine(updated)
            if (encoded.size - 1 > ObservationCodec.MAX_EVENT_BYTES) continue
            writeMarker(file, String(encoded, Charsets.UTF_8))
            recentFiles[event.eventId]?.bytes = file.length()
            incidentSceneRetired.incrementAndGet()
            val before = importantBytes + attachmentBytes
            released.values.toSet().forEach { payload ->
                if (!deleteUnreferencedPayload(payload)) attachmentFailures.incrementAndGet()
            }
            refreshUsage()
            if (importantBytes + attachmentBytes < before) return true
        }
        return false
    }

    /** Independent incident directories are evicted as units, never by process count.
     * Under pressure prefer closed archives, then intermediate payloads of the
     * receiving archive, and only then other open archives. */
    private fun makeImportantRoom(incoming: Long, newPart: Boolean = false,
                                  protected: Set<File> = emptySet(), sceneOwner: File? = null): Boolean {
        if (incoming > IMPORTANT_BUDGET) return false
        val protectedDirectories = protected.mapNotNull { it.parentFile }.toSet()
        fun fits() = importantBytes + attachmentBytes + incoming <= IMPORTANT_BUDGET &&
            faultFiles().size + (if (newPart) 1 else 0) <= MAX_FAULT_PARTS
        while (!fits()) {
            val candidates = incidentDirectories().filter { directory ->
                directory !in protectedDirectories &&
                    directory.listFiles().orEmpty().filter(::isPart).none(::pinnedPart) &&
                    directory.listFiles().orEmpty().any { isPart(it) || ATTACHMENT_FILE.matches(it.name) }
            }.sortedBy { it.name }
            val closed = candidates.firstOrNull { !isOpenCurrentIncident(it) }
            if (closed == null && sceneOwner != null &&
                importantBytes + attachmentBytes + incoming > IMPORTANT_BUDGET &&
                retireIntermediateScene(sceneOwner)) continue
            val victim = closed ?: candidates.firstOrNull() ?: return false
            val children = victim.listFiles() ?: return false
            if (children.any { !it.isFile ||
                    (it.name != "incident.id" && !isPart(it) && !ATTACHMENT_FILE.matches(it.name)) ||
                    runCatching { checkedFile(victim, it); false }.getOrDefault(true)
                }) return false
            if (!children.all { it.delete() } || !victim.delete()) return false
            if (importantTail?.file?.parentFile == victim) importantTail = null
            recentFiles.entries.removeAll { it.value.file.parentFile == victim }
            historyEvictions.incrementAndGet()
            refreshUsage()
            pruneEmptySessions()
        }
        return true
    }

    /** The node inventory owns its own record and unique physical-payload quota. */
    private fun makeNodeRoom(incoming: Long, pendingPayload: File? = null, newPart: Boolean = true): Boolean {
        if (incoming + (pendingPayload?.length() ?: 0L) > NODE_BUDGET) return false
        fun fits() = nodeBytes + incoming <= NODE_BUDGET &&
            nodeParts.size + (if (newPart) 1 else 0) <= MAX_NODE_PARTS
        while (!fits()) {
            val victim = nodeParts.sortedWith(
                compareBy<Segment> { it.file.lastModified() }.thenBy { it.lastSequence }
            ).firstOrNull { segment ->
                nodePartEvent(segment.file)?.let { !protectPendingNode(it) } ?: true
            } ?: return false
            if (!deletePart(victim.file, pendingPayload)) return false
            nodeParts.remove(victim)
            nodeBytes -= victim.bytes
            normalHistoryRetired.incrementAndGet()
        }
        return true
    }

    /** Global capacities are independent of the number of process/session markers. */
    private fun makeRoom(incoming: Long, newPart: Boolean = false, refresh: Boolean = false): Boolean {
        if (refresh) refreshUsage()
        return historyBytes + incoming <= HISTORY_BUDGET - NODE_BUDGET - MARKER_RESERVE &&
            partCount + (if (newPart) 1 else 0) <= MAX_PARTS
    }

    @Synchronized fun checkpointLosses(stats: ObservationStats) {
        val directory = current ?: return
        val payload = listOf(
            stats.queueDrops, stats.invalidInputs, stats.internalFailures, stats.persistenceFailures,
            stats.storageDrops, stats.historyEvictions, stats.normalCycleRetired, stats.attachmentFailures,
            stats.sceneProcessingDrops, stats.nodeProcessingDrops, stats.normalLogRetired,
            stats.normalHistoryRetired, stats.normalNodeSuperseded, stats.incidentSceneRetired
        ).joinToString(",") + "\n"
        if (lastLossCheckpoint == payload) return
        val file = checkedFile(directory, File(directory, "losses.csv"))
        val size = file.length()
        if (!makeRoom(payload.toByteArray(Charsets.UTF_8).size.toLong())) return
        writeMarker(file, payload)
        historyBytes += file.length() - size
        lastLossCheckpoint = payload
    }

    // Attachment paths derive only from generated event IDs and hashes, not caller filenames.
    private fun attachmentFile(
        directory: File,
        eventId: String,
        attachmentId: String
    ): File = checkedFile(directory, File(directory, "attachment-" + sha256("$eventId:$attachmentId".toByteArray(Charsets.UTF_8)) + ".bin"))

    private fun sha256(bytes: ByteArray): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }

    fun persistAttachments(
        event: ObservationEvent,
        contents: Map<String, ByteArray>
    ): ObservationEvent = if (isOrdinaryNode(event)) synchronized(nodeLock) {
        persistAttachmentsLocked(event, contents, normalNode = true)
    } else synchronized(this) {
        persistAttachmentsLocked(event, contents, normalNode = false)
    }

    private fun persistAttachmentsLocked(
        event: ObservationEvent,
        contents: Map<String, ByteArray>,
        normalNode: Boolean
    ): ObservationEvent {
        if (contents.isEmpty()) return event
        val directory = current?.let {
            if (normalNode) normalRoot else if (event.incident == null) rollingRoot(event) else incidentDirectory(event)
        }
        val normalPayload = directory in rollingRoots
        var nodeReference: String? = null
        var sharedNodeReference = false
        var preservedNodeShared = false
        val attachments = event.attachments.map { item ->
            val bytes = contents[item.attachmentId] ?: return@map item

            fun missing(reason: String) = item.copy(availability = AttachmentAvailability.NOT_AVAILABLE, missingReason = reason)
            if (directory == null || !(if (normalNode) nodeWritable else writable)) return@map missing("STORAGE_UNAVAILABLE")
            if (bytes.size.toLong() != item.sizeBytes || !sha256(bytes).equals(item.sha256, ignoreCase = true))
                return@map item.copy(availability = AttachmentAvailability.CORRUPT, missingReason = "ATTACHMENT_HASH_MISMATCH")
            var temporary: File? = null
            try {
                // Reuse the exact already-frozen node payload instead of storing a
                // second copy alongside the screenshot. Identity, time and hash must match.
                if (event.eventType == "PAGE_FAULT_SCENE" && item.attachmentId == "node-tree" &&
                    event.attributes["node_origin"] == "PRIOR_SNAPSHOT" &&
                    event.attributes["node_capture_elapsed_ms"] != null) {
                    val faultSequence = event.attributes["fault_seq"]?.removePrefix("seq")?.toLongOrNull()
                    val source = directory.listFiles().orEmpty().filter(::isNodePart)
                        .mapNotNull(::nodePartEvent).filter { prior ->
                            faultSequence != null && prior.sequence < faultSequence &&
                                prior.processSessionId == event.processSessionId &&
                                prior.correlation.runId == event.correlation.runId &&
                                prior.correlation.generation == event.correlation.generation &&
                                (prior.correlation.taskId == null || prior.correlation.taskId == event.correlation.taskId) &&
                                prior.correlation.pageIdentity != null &&
                                prior.correlation.pageIdentity == event.correlation.pageIdentity &&
                                prior.correlation.windowIdentity == event.correlation.windowIdentity &&
                                prior.attributes["captured_elapsed_ms"] == event.attributes["node_capture_elapsed_ms"] &&
                                prior.attributes["window_revision"] == event.attributes["capture_start_revision"] &&
                                prior.attachments.any { it.attachmentId == item.attachmentId &&
                                    it.availability == AttachmentAvailability.AVAILABLE &&
                                    it.sizeBytes == item.sizeBytes && it.sha256 == item.sha256 }
                        }.maxByOrNull { it.sequence }
                    if (source != null) {
                        val payload = snapshotPayload(directory, source, source.attachments.single { it.attachmentId == "node-tree" })
                        if (payload.isFile && payload.length() == item.sizeBytes &&
                            sha256(payload.readBytes()) == item.sha256) {
                            nodeReference = "seq${source.sequence}"
                            sharedNodeReference = source.attributes["node_payload"] == "CONTENT_HASH"
                            return@map item.copy(availability = AttachmentAvailability.AVAILABLE, missingReason = null)
                        }
                    }
                }
                val preserved = preservedNodePayload(directory, event, item)
                val target = if (normalNode && item.attachmentId == "node-tree")
                    sharedNodePayload(directory, event.processSessionId, checkNotNull(item.sha256))
                else preserved ?: scenePayloadFile(directory, event, item) ?: attachmentFile(directory, event.eventId, item.attachmentId)
                if (target.isFile) {
                    check(target.length() == bytes.size.toLong() && target.inputStream().buffered().use { input ->
                        val buffer = ByteArray(8192)
                        var offset = 0
                        while (offset < bytes.size) {
                            val count = input.read(buffer, 0, minOf(buffer.size, bytes.size - offset))
                            if (count <= 0 || (0 until count).any { buffer[it] != bytes[offset + it] }) return@use false
                            offset += count
                        }
                        input.read() == -1
                    })
                    // The existing payload is protected while making room for
                    // the new snapshot record, even if its last old owner rolls out.
                    if (normalNode && !makeNodeRoom(ObservationCodec.MAX_EVENT_BYTES + 1L, target)) {
                        val size = target.length()
                        if (!deleteUnreferencedPayload(target)) attachmentFailures.incrementAndGet()
                        else if (!target.exists()) {
                            nodeBytes -= size
                        }
                        return@map missing("NODE_ROLLING_BUDGET")
                    }
                    if (preserved != null) preservedNodeShared = true
                    return@map item.copy(availability = AttachmentAvailability.AVAILABLE, missingReason = null)
                }
                val incoming = bytes.size.toLong() + ObservationCodec.MAX_EVENT_BYTES + 1
                if (normalNode) {
                    if (!makeNodeRoom(incoming)) return@map missing("NODE_ROLLING_BUDGET")
                } else if (normalPayload) {
                    if (!makeNormalEvidenceRoom(incoming, archiveKey(event))) return@map missing("ATTACHMENT_BUDGET")
                } else if (!makeImportantRoom(incoming, protected = incidentFiles(event) + File(directory, "incident.id"),
                        sceneOwner = directory.takeIf { event.eventType == "PAGE_FAULT_SCENE" }) ||
                    !makeRoom(incoming)) return@map missing("ATTACHMENT_BUDGET")
                temporary = checkedFile(directory, File(directory, target.name + ".tmp"))
                FileOutputStream(temporary).use { output ->
                    output.write(bytes);
                    output.fd.sync()
                }
                check(!target.exists() && temporary.renameTo(target))
                when {
                    normalNode -> nodeBytes += bytes.size
                    normalPayload -> normalBytes += bytes.size
                    else -> attachmentBytes += bytes.size
                }
                if (!normalNode) historyBytes += bytes.size
                if (preserved != null) preservedNodeShared = true
                item.copy(availability = AttachmentAvailability.AVAILABLE, missingReason = null)
            } catch (_: Exception) {
                temporary?.delete()
                missing("ATTACHMENT_WRITE_FAILED")
            }
        }
        attachmentFailures.addAndGet(attachments.count { it.attachmentId in contents && it.availability != AttachmentAvailability.AVAILABLE }.toLong())
        val attributes = when {
            normalNode && attachments.any { it.attachmentId == "node-tree" && it.availability == AttachmentAvailability.AVAILABLE } ->
                event.attributes + ("node_payload" to "CONTENT_HASH")
            preservedNodeShared -> event.attributes + ("node_payload" to "CONTENT_HASH")
            nodeReference != null -> event.attributes + ("node_ref_seq" to checkNotNull(nodeReference)) +
                if (sharedNodeReference) mapOf("node_ref_payload" to "CONTENT_HASH") else emptyMap()
            else -> event.attributes
        }
        return event.copy(attachments = attachments, attributes = attributes)
    }

    fun discardAttachments(event: ObservationEvent) {
        if (isOrdinaryNode(event)) synchronized(nodeLock) { discardAttachmentsLocked(event) }
        else synchronized(this) { discardAttachmentsLocked(event) }
    }

    private fun discardAttachmentsLocked(event: ObservationEvent) {
        event.attachments.filter { it.availability == AttachmentAvailability.AVAILABLE }.forEach { item ->
            runCatching {
                val file = if (event.eventType == "PAGE_SNAPSHOT" && item.attachmentId == "node-tree")
                    snapshotPayload(normalRoot, event, item).takeIf { it.isFile }
                else if (event.attributes["node_payload"] == "CONTENT_HASH" &&
                    event.eventType == "PAGE_PREPRESERVED_SCENE") {
                    val owner = if (event.incident == null) rollingRoot(event) else incidentDirectory(event)
                    storedPreservedNodePayload(owner, event, item)?.takeIf { it.isFile } ?: findAttachmentFile(event, item)
                } else findAttachmentFile(event, item)
                if (file == null) return@runCatching
                val size = file.length()
                if (deleteUnreferencedPayload(file) && !file.exists()) {
                    when {
                        file.parentFile !in rollingRoots -> attachmentBytes -= size
                        event.eventType == "PAGE_SNAPSHOT" -> nodeBytes -= size
                        else -> normalBytes -= size
                    }
                    if (!isOrdinaryNode(event)) historyBytes -= size
                }
            }
        }
    }

    /** Only the existing exporter may resolve actual attachment bytes. */
    fun readAttachment(
        event: ObservationEvent,
        id: String
    ): ByteArray? =
        runCatching {
            val item = event.attachments.single { it.attachmentId == id && it.availability == AttachmentAvailability.AVAILABLE }
            fun open(file: File?): FileInputStream? {
                if (file == null || !file.isFile || file.length() != item.sizeBytes ||
                    item.sizeBytes !in 0..Observation.MAX_ATTACHMENT_BYTES) return null
                return file.inputStream()
            }
            // Ordinary nodes have a direct owner lookup without the log monitor.
            // Only a promoted/fault-owned node requires the archive lookup.
            val stream = (if (isOrdinaryNode(event)) synchronized(nodeLock) {
                val owner = partFile(normalRoot, event.processSessionId, "nodes-${number(event.sequence)}.jsonl")
                if (owner.isFile) open(snapshotPayload(normalRoot, event, item)) else null
            } else null) ?: synchronized(this) {
                if (event.eventType == "PAGE_SNAPSHOT") synchronized(nodeLock) {
                    open(findAttachmentFile(event, item))
                } else open(findAttachmentFile(event, item))
            } ?: return@runCatching null
            stream.use { readVerifiedAttachment(it, item) }
        }.getOrNull()

    // A scene is a supporting fact, not a new occurrence. Its original trigger
    // determines its rolling archive; confirmed incident evidence retains its
    // existing explicit owner and can be promoted without changing event nature.
    private fun rollingRoot(event: ObservationEvent): File = when {
        event.eventType == "PAGE_PREPRESERVED_SCENE" ->
            if ((event.attributes["capture_nature"] ?: if (event.attributes["capture_trigger"] == "UNKNOWN_EVENT")
                    "UNKNOWN" else "ANOMALY") == "UNKNOWN")
                unknownRoot else anomalyRoot
        event.nature == ObservationNature.UNKNOWN -> unknownRoot
        event.nature == ObservationNature.ANOMALY -> anomalyRoot
        else -> normalRoot
    }

    private fun isNormal(event: ObservationEvent) = event.incident == null && rollingRoot(event) == normalRoot

    // One checkpoint per retained event, in the existing event files. Only stable
    // source codes define a group; run, page, window, request and action IDs do not.
    private fun archiveKey(event: ObservationEvent): String? {
        if (event.eventType == "PAGE_PREPRESERVED_SCENE") {
            val parent = event.correlation.parentEventId?.let(recentFiles::get)?.file ?: return null
            return parent.takeIf { it.isFile }?.let(::archiveGroupKey)
        }
        if (event.nature !in setOf(ObservationNature.UNKNOWN, ObservationNature.ANOMALY)) return null
        val fields = event.attributes
        // Keep the existing group-key shape, including historical threshold grouping, for old archives.
        val identity = listOf(event.nature?.name, event.component, event.eventType, event.reason, event.stage,
            fields["obs_cycle_kind"], fields["event_type"], fields["gesture_status"], fields["failure_kind"],
            fields["provider"], fields["observed_object"].takeIf { event.eventType == "WAIT_OBSERVATION_THRESHOLD" })
        return sha256(ObservationCodec.encodeJson(identity).toByteArray(Charsets.UTF_8))
    }

    private fun archiveGroupKey(file: File): String? = partName(file).split('-').let { parts ->
        parts.getOrNull(1)?.takeIf { parts.size == 3 && parts[0] in setOf("sample", "evidence") && it.length == 64 }
    }

    private fun belongsToArchive(file: File, key: String): Boolean =
        archiveGroupKey(file) == key

    private fun readArchivePart(file: File): ObservationEvent? = runCatching {
        Part(checkedFile(requireNotNull(file.parentFile), file), file.length()).use { part ->
            part.next(partSession(file), true, {}, { error("CORRUPT_ARCHIVE_PART") })?.event
        }
    }.getOrNull()

    private fun archiveParts(key: String): List<Pair<File, ObservationEvent>> =
        (rollingFiles() + faultFiles()).filter { belongsToArchive(it, key) }.mapNotNull { file ->
            readArchivePart(file)?.takeIf { it.archiveSummary?.groupId == key }?.let { file to it }
        }

    private fun captureFailed(event: ObservationEvent): Boolean =
        when (event.attributes["scene_part"]) {
            "NODES" -> event.result != ObservationResult.SUCCESS || event.attachments.none {
                it.attachmentId == "node-tree" && it.availability == AttachmentAvailability.AVAILABLE
            }
            "SCREENSHOT" -> event.attachments.none {
                it.attachmentId == "screenshot" && it.availability == AttachmentAvailability.AVAILABLE
            }
            else -> event.result != ObservationResult.SUCCESS
        }

    private fun captureBusy(event: ObservationEvent): Boolean =
        event.attributes["scene_state"]?.startsWith("CAPTURE_BUSY") == true

    /** Runs only on the existing log writer, after actual attachment persistence.
     * A scene carries the same cumulative checkpoint, but never adds an occurrence.
     * Count a capture failure only once for its real, persisted triggering event. */
    @Synchronized fun prepareArchive(event: ObservationEvent): Pair<ObservationEvent, List<Pair<File, ObservationEvent>>> {
        val key = archiveKey(event) ?: return event to emptyList()
        val parts = archiveParts(key)
        val prior = parts.map { it.second }
        val latest = prior.mapNotNull { it.archiveSummary }.maxWithOrNull(ObservationArchiveSummary.checkpointOrder)
        val scene = event.eventType == "PAGE_PREPRESERVED_SCENE"
        val count = if (scene) 0L else event.repeat?.count?.toLong() ?: 1L
        val failed = if (!scene) {
            if (captureBusy(event)) count else 0L
        } else {
            val parent = prior.singleOrNull { it.eventId == event.correlation.parentEventId }
                ?: return event to emptyList()
            if (captureFailed(event) && !captureBusy(parent) && prior.none {
                    it.eventType == "PAGE_PREPRESERVED_SCENE" && it.correlation.parentEventId == parent.eventId &&
                        captureFailed(it)
                }) 1L else 0L
        }
        if (scene && latest == null) return event to emptyList()
        return event.copy(archiveSummary = ObservationArchiveSummary(key,
            Math.addExact(latest?.occurrenceCount ?: 0L, count),
            Math.addExact(latest?.captureFailureCount ?: 0L, failed),
            latest?.firstWallTimeMillis ?: event.repeat?.firstWallTimeMillis ?: event.wallTimeMillis,
            if (scene) requireNotNull(latest).lastWallTimeMillis else event.wallTimeMillis)) to parts
    }

    /** Retire only after the replacement record and its available payloads have
     * been published. Retain the latest real fact, latest usable evidence of each
     * kind, its real parent, and outstanding capture results; never touch incidents. */
    private fun retireSupersededArchive(parts: List<Pair<File, ObservationEvent>>, published: File) {
        // The writer already read these parts to compute the checkpoint, under the same store lock.
        val records = parts.filter { it.first.parentFile in rollingRoots && it.first.isFile }
            .sortedWith(compareBy<Pair<File, ObservationEvent>> { it.second.processSessionId == current?.name }
                .thenBy { if (it.second.processSessionId == current?.name) it.second.sequence else it.first.lastModified() }
                .thenBy { it.second.sequence })
        val keep = linkedSetOf(published)
        val scenes = records.filter { it.second.eventType == "PAGE_PREPRESERVED_SCENE" }
        val triggers = records.filter { it.second.eventType != "PAGE_PREPRESERVED_SCENE" }
        triggers.lastOrNull()?.let { keep += it.first }
        scenes.groupBy { it.second.attributes["scene_part"] }.values.forEach { keep += it.last().first }
        val attachmentIds = records.flatMap { it.second.attachments }.map { it.attachmentId }.toSet()
        for (id in attachmentIds) {
            val usable = records.filter { (_, fact) -> fact.attachments.any {
                it.attachmentId == id && it.availability == AttachmentAvailability.AVAILABLE
            } }
            usable.lastOrNull()?.let { keep += it.first }
            if (id == "node-tree") usable.lastOrNull { it.second.attributes["node_read"] == null }
                ?.let { keep += it.first }
        }
        // Outstanding reads are tracked by the existing current-process part.
        // A completed read whose old evidence rolled out must never become pending again.
        records.filter { pendingArchiveEvidence(it.second) }.forEach { keep += it.first }
        val parents = records.filter { it.first in keep }.mapNotNull { it.second.correlation.parentEventId }.toSet()
        triggers.filter { it.second.eventId in parents }.forEach { keep += it.first }
        for ((file, _) in records) {
            if (file in keep || pinnedPart(file)) continue
            ordinary.firstOrNull { it.file == file }?.let { retireRollingPart(it) }
        }
    }

    @Synchronized fun purgeExported(cutoffs: Map<String, ExportCutoff>): Boolean = synchronized(nodeLock) {
        var complete = true
        for (directory in sessions().filter { it.name in cutoffs }) {
            if (pinned(directory)) {
                complete = false
                continue
            }
            val cutoff = cutoffs.getValue(directory.name)
            for (file in eventFiles(directory)) {
                val cleaned = runCatching { purgePart(directory, file, cutoff) }.getOrDefault(false)
                if (!cleaned) complete = false
            }
            // A historical directory with no remaining events owns no new records.
            if (directory != current && eventFiles(directory).isEmpty()) {
                val children = directory.listFiles().orEmpty()
                if (children.any {
                        it.name !in setOf(FORMAT, OPEN, SEALED, "losses.csv") || !it.isFile ||
                            runCatching { checkedFile(directory, it); false }.getOrDefault(true)
                    } || !children.all { it.delete() } || !directory.delete()
                ) complete = false
            }
        }
        refreshUsage()
        pruneEmptyIncidents()
        pruneEmptySessions()
        complete
    }

    // A saved prefix can precede one of the independent capture results.
    // Keep its real parent and completed sibling until both reads finish.
    private fun pendingArchiveEvidence(event: ObservationEvent): Boolean {
        val id = if (event.eventType == "PAGE_PREPRESERVED_SCENE") event.correlation.parentEventId else event.eventId
        return id != null && recentFiles[id]?.pendingSceneParts?.isNotEmpty() == true
    }

    @Synchronized fun retainsLog(eventId: String): Boolean =
        recentFiles[eventId]?.file?.isFile == true

    private fun purgePart(directory: File, input: File, cutoff: ExportCutoff): Boolean {
        val parent = requireNotNull(input.parentFile)
        val file = checkedFile(parent, input)
        if (partName(file).substringAfterLast('-').removeSuffix(".jsonl").toLong() >
            maxOf(cutoff.logSequence, cutoff.nodeSequence)) return true
        val temporary = checkedFile(parent, File(parent, file.name + ".export-clean.tmp"))
        val removed = ArrayList<String>()
        val payloads = LinkedHashSet<File>()
        var retained = 0L
        var last = 0L
        var corrupt = false
        try {
            Part(file, file.length()).use { part ->
                FileOutputStream(temporary).use { output ->
                    while (true) {
                        val line = part.next(directory.name, false, {}, { corrupt = true }) ?: break
                        val event = line.event
                        if (cutoff.includes(event, part.archiveGroup) && !pendingArchiveEvidence(event) &&
                            (event.eventType != "PAGE_SNAPSHOT" || !protectPendingNode(event))) {
                            removed += event.eventId
                            event.attachments.filter { it.availability == AttachmentAvailability.AVAILABLE }.forEach {
                                findAttachmentFile(event, it)?.let(payloads::add)
                            }
                        } else {
                            output.write(line.bytes)
                            output.write('\n'.code)
                            retained += event.repeat?.count?.toLong() ?: 1L
                            last = event.sequence
                        }
                    }
                    output.fd.sync()
                }
            }
            if (corrupt) return false
            if (removed.isEmpty()) return true
            val segments = (ordinary.toList() + nodeParts.toList() + listOfNotNull(importantTail) +
                activeCycles.values.map { it.segment } + recentFiles.values).filter { it.file == file }.distinct()
            // A cycle with its exported beginning removed is no longer a complete local
            // sample. Demote before rewriting; a crash during cleanup cannot certify it.
            var target = file
            if (retained > 0L && (partName(file).startsWith("cycle-") || partName(file).startsWith("done-"))) {
                target = partFile(normalRoot, directory.name, "normal-" + partName(file).substringAfterLast('-'))
                if (target.exists() || !file.renameTo(target)) return false
                segments.forEach { it.file = target }
                activeCycles.entries.removeAll { it.value.segment in segments }
                completedCycles.values.forEach { it.remove(file) }
                retired.remove(file)
                segments.forEach { if (it !in ordinary) ordinary.addLast(it) }
            }
            val committed = if (retained == 0L) target.delete() else temporary.renameTo(target)
            if (!committed) return false
            removed.forEach(recentFiles::remove)
            if (retained == 0L) {
                ordinary.removeAll { it in segments }
                nodeParts.removeAll { it in segments }
                if (segments.any { it === importantTail }) importantTail = null
                activeCycles.entries.removeAll { it.value.segment in segments }
                recentFiles.entries.removeAll { it.value in segments }
                completedCycles.values.forEach { it.remove(file) }
                retired.remove(file)
            } else segments.forEach {
                it.bytes = target.length()
                it.count = retained
                it.lastSequence = last
            }
            completedCycles.entries.removeAll { it.value.isEmpty() }
            var allDeleted = true
            for (payload in payloads) if (!deleteUnreferencedPayload(payload)) allDeleted = false
            return allDeleted
        } finally {
            temporary.delete()
        }
    }

    @Synchronized fun sealSession(): Unit = synchronized(nodeLock) {
        val directory = current ?: return@synchronized
        eventFiles(directory).forEach { FileOutputStream(checkedFile(requireNotNull(it.parentFile), it), true).use { output -> output.fd.sync() } }
        writeMarker(File(directory, SEALED), "sealed\n")
        File(directory, OPEN).delete()
        current = null
        nodeWritable = false
        // Refresh disk usage/count at lifecycle boundary.
        pruneEmptyIncidents()
        pruneEmptySessions()
        makeRoom(0, refresh = true)
    }

    @Synchronized fun snapshotSessions(): List<SnapshotFile> = synchronized(nodeLock) {
        val snapshots = ArrayList<SnapshotFile>()
        try {
            for (directory in sessions().sortedBy { it.lastModified() }) {
                if (eventFiles(directory).isNotEmpty()) snapshots += snapshot(directory, retainNodePayloads = true)
            }
            snapshots
        } catch (error: Exception) {
            snapshots.forEach { it.close() }
            throw error
        }
    }

    private fun snapshot(directory: File, retainNodePayloads: Boolean = false): SnapshotFile {
        val parts = ArrayList<Part>()
        val nodePayloads = LinkedHashMap<String, FileInputStream>()
        val openedPayloads = LinkedHashMap<File, FileInputStream>()
        val id = directory.name
        try {
            val files = eventFiles(directory)
            require(files.size <= MAX_PARTS + MAX_NODE_PARTS)
            for (file in files) {
                val safe = checkedFile(requireNotNull(file.parentFile), file)
                require(safe.isFile)
                parts += Part(safe, safe.length())
                if (retainNodePayloads && safe.parentFile == normalRoot && isNodePart(safe)) {
                    val event = nodePartEvent(safe) ?: continue
                    val item = event.attachments.singleOrNull {
                        it.attachmentId == "node-tree" && it.availability == AttachmentAvailability.AVAILABLE
                    } ?: continue
                    val payload = snapshotPayload(normalRoot, event, item)
                    // Missing/corrupt bytes remain explicitly unavailable to the exporter;
                    // never resolve a new live pathname as a substitute.
                    if (item.sizeBytes !in 0..Observation.MAX_ATTACHMENT_BYTES ||
                        !payload.isFile || payload.length() != item.sizeBytes) continue
                    val stream = openedPayloads[payload] ?: runCatching { payload.inputStream() }.getOrNull()
                        ?.also { openedPayloads[payload] = it } ?: continue
                    nodePayloads[event.eventId] = stream
                }
            }
            val loss = checkedFile(directory, File(directory, "losses.csv"))
            val losses = if (loss.isFile && loss.length() <= 512) runCatching {
                loss
                    .readText()
                    .trim()
                    .split(',')
                    .map { it.toLong() }
                    .takeIf { (it.size in 8..10 || it.size == 14) && it.all { n -> n >= 0 } }
            }.getOrNull() else null
            snapshotPins[id] = (snapshotPins[id] ?: 0) + 1
            return SnapshotFile(id, parts, nodePayloads, File(directory, SEALED).isFile, losses) {
                synchronized(this) {
                    val count = (snapshotPins[id] ?: 1) - 1
                    if (count > 0) snapshotPins[id] = count else {
                        snapshotPins.remove(id)
                        retired.filter { partSession(it) == id }.forEach { old ->
                            if (runCatching { retireCycle(old) }.getOrDefault(false)) {
                                retired.remove(old)
                                completedCycles.values.forEach { it.remove(old) }
                                completedCycles.entries.removeAll { it.value.isEmpty() }
                            }
                        }
                    }
                }
            }
        } catch (error: Exception) {
            parts.forEach { runCatching { it.close() } }
            openedPayloads.values.forEach { runCatching { it.close() } }
            throw error
        }
    }

    private fun writeMarker(
        target: File,
        contents: String
    ) {
        val temp = checkedFile(target.parentFile!!, File(target.parentFile, target.name + ".tmp"))
        FileOutputStream(temp, false).use {
            it.write(contents.toByteArray(Charsets.UTF_8));
            it.fd.sync()
        }
        check(temp.renameTo(target))
    }

    private fun sessions(): List<File> =
        sessionsRoot.listFiles().orEmpty().filter {
            it.isDirectory &&
                SESSION_ID.matches(it.name) &&
                runCatching {
                    checkedFile(sessionsRoot, it);
                    true
                }.getOrDefault(false)
        }

    private fun ensureDirectory(directory: File, parent: File) {
        if (!directory.exists()) check(directory.mkdirs())
        require(directory.isDirectory && directory.canonicalFile.parentFile == parent.canonicalFile &&
            directory.canonicalFile.name == directory.name)
    }

    private fun partName(file: File) = file.name.substringAfter("--")
    private fun partSession(file: File) = file.name.substringBefore("--")
    private fun isPart(file: File) = SESSION_ID.matches(partSession(file)) && FILE_NAME.matches(partName(file))
    private fun partFile(directory: File, session: String, name: String): File {
        require(SESSION_ID.matches(session) && FILE_NAME.matches(name))
        return checkedFile(directory, File(directory, "$session--$name"))
    }
    private fun isNodePart(file: File) = partName(file).startsWith("nodes-")

    private fun isPayloadPart(file: File) = isNodePart(file) || partName(file).startsWith("evidence-")

    private fun normalPayloads(directory: File, event: ObservationEvent): List<File> =
        event.attachments.filter { it.availability == AttachmentAvailability.AVAILABLE }.map { item ->
            if (event.eventType == "PAGE_SNAPSHOT" && item.attachmentId == "node-tree")
                snapshotPayload(directory, event, item)
            else storedPreservedNodePayload(directory, event, item) ?: attachmentFile(directory, event.eventId, item.attachmentId)
        }

    private fun payloadsForPart(file: File): List<File> {
        if (!isPayloadPart(file) || !file.isFile) return emptyList()
        if (isNodePart(file)) return listOfNotNull(nodePayloadForPart(file)?.takeIf { it.isFile })
        val directory = requireNotNull(file.parentFile)
        val result = LinkedHashSet<File>()
        Part(checkedFile(directory, file), file.length()).use { part ->
            while (true) {
                val event = part.next(partSession(file), false, {}, { error("CORRUPT_EVIDENCE_PART") })?.event ?: break
                result.addAll(normalPayloads(directory, event).filter { it.isFile })
            }
        }
        return result.toList()
    }

    // Reuse the rolling inventory. Under quota pressure ordinary history yields
    // first; a non-fault group is evicted as a unit rather than silently rolling
    // its newest checkpoint back to an older count. Incident files are untouched.
    private fun rollingVictims(
        exclude: Segment? = null,
        protectedArchive: String? = null,
        payloadOnly: Boolean = false
    ): List<Segment> {
        fun eligible(segment: Segment) = segment !== exclude && !pinnedPart(segment.file) &&
            (protectedArchive == null || !belongsToArchive(segment.file, protectedArchive))
        val candidates = ordinary.filter { eligible(it) && (!payloadOnly || isPayloadPart(it.file)) }
            .sortedBy { it.file.lastModified() }
        candidates.firstOrNull { archiveGroupKey(it.file) == null }?.let { return listOf(it) }
        for (candidate in candidates) {
            val key = archiveGroupKey(candidate.file) ?: continue
            val members = ordinary.filter { belongsToArchive(it.file, key) }
            if (members.all(::eligible)) return members.sortedBy { it.file.lastModified() }
        }
        return emptyList()
    }

    private fun retireRollingPart(segment: Segment, countHistory: Boolean = true): Boolean {
        if (!deletePart(segment.file)) return false
        ordinary.remove(segment)
        normalBytes -= segment.bytes
        recentFiles.entries.removeAll { it.value === segment }
        if (countHistory) normalHistoryRetired.incrementAndGet()
        pruneEmptySessions()
        return true
    }

    private fun makeNormalEvidenceRoom(incoming: Long, protectedArchive: String? = null): Boolean {
        if (incoming > NORMAL_BUDGET) return false
        while (normalBytes + incoming > NORMAL_BUDGET || rollingLogPartCount() >= MAX_NORMAL_PARTS) {
            val victims = rollingVictims(protectedArchive = protectedArchive, payloadOnly = true)
            if (victims.isEmpty() || !victims.all { retireRollingPart(it) }) return false
        }
        return makeRoom(incoming, newPart = true)
    }

    private fun nodePartEvent(file: File): ObservationEvent? = runCatching {
        Part(checkedFile(requireNotNull(file.parentFile), file), file.length()).use { part ->
            part.next(partSession(file), true, {}, {})?.event?.takeIf { it.eventType == "PAGE_SNAPSHOT" }
        }
    }.getOrNull()

    internal fun priorNodeBelongsToFault(
        prior: ObservationEvent,
        fault: ObservationEvent,
        crash: Boolean = fault.incident?.failureClass == ObservationFailureClass.CRASH
    ): Boolean {
        val source = prior.correlation
        val target = fault.correlation
        if (prior.processSessionId != fault.processSessionId || prior.sequence >= fault.sequence) return false
        // Confirmed process crashes retain historical nodes from that process,
        // regardless of business identity. Original timestamps and owners stay intact.
        if (fault.component == "app.uncaught" && fault.eventType == "thread.uncaught" &&
            crash) return true
        if (source.runId == null || source.runId != target.runId ||
            source.generation == null || source.generation != target.generation) return false
        if (target.taskId != null && source.taskId == target.taskId) return true
        // A pre-admission node may belong to the new task only with exact page and
        // platform identity. Never absorb another task's rolling history.
        return source.taskId == null && source.pageIdentity != null &&
            source.pageIdentity == target.pageIdentity && source.windowIdentity != null &&
            source.windowIdentity == target.windowIdentity &&
            listOf("connection_generation", "configuration_generation", "window_revision").all {
                prior.attributes[it] != null && prior.attributes[it] == fault.attributes[it]
            }
    }
    private fun nodePayload(directory: File, session: String, sequence: String): File =
        attachmentFile(directory, "$session:$sequence", "node-tree")
    private fun sharedNodePayload(directory: File, session: String, hash: String): File =
        checkedFile(directory, File(directory, "attachment-node-" +
            sha256("$session:${hash.lowercase(java.util.Locale.ROOT)}".toByteArray(Charsets.UTF_8)) + ".bin"))

    // Only the two node roles of one real unknown trigger can share bytes.
    // Session, parent event and physical archive owner remain independent.
    private fun preservedNodePayload(directory: File, event: ObservationEvent, item: ObservationAttachment): File? {
        if (event.eventType != "PAGE_PREPRESERVED_SCENE" || event.attributes["capture_trigger"] != "UNKNOWN_EVENT" ||
            item.attachmentId !in setOf("node-tree", "prior-node-tree") || item.mediaType != "application/json") return null
        val parent = event.correlation.parentEventId ?: return null
        val hash = item.sha256 ?: return null
        return sharedNodePayload(directory, "${event.processSessionId}:$parent", hash)
    }

    private fun storedPreservedNodePayload(directory: File, event: ObservationEvent, item: ObservationAttachment): File? =
        if (event.attributes["node_payload"] == "CONTENT_HASH") preservedNodePayload(directory, event, item) else null

    private fun snapshotPayload(directory: File, event: ObservationEvent, item: ObservationAttachment): File =
        if (event.attributes["node_payload"] == "CONTENT_HASH")
            sharedNodePayload(directory, event.processSessionId, checkNotNull(item.sha256))
        else nodePayload(directory, event.processSessionId, number(event.sequence))

    private fun nodePayloadForPart(file: File): File? {
        if (!isNodePart(file)) return null
        val event = nodePartEvent(file) ?: return null
        val item = event.attachments.singleOrNull {
            it.attachmentId == "node-tree" && it.availability == AttachmentAvailability.AVAILABLE
        } ?: return null
        return snapshotPayload(requireNotNull(file.parentFile), event, item)
    }
    private fun rollingFiles() = rollingRoots.flatMap { it.listFiles().orEmpty().filter(::isPart) }
    private fun rollingLogPartCount() = rollingFiles().count { !isNodePart(it) }
    private fun incidentDirectories() = incidentsRoot.listFiles().orEmpty().filter {
        it.isDirectory && INCIDENT_NAME.matches(it.name) &&
            runCatching { checkedFile(incidentsRoot, it); true }.getOrDefault(false)
    }
    private fun faultFiles() = incidentDirectories().flatMap { it.listFiles().orEmpty().filter(::isPart) }
    private fun eventFiles(directory: File) = (rollingFiles() + faultFiles()).filter { partSession(it) == directory.name }
    private fun pinnedPart(file: File) = (snapshotPins[partSession(file)] ?: 0) > 0

    private fun incidentDirectoryFor(session: String, identity: String, wallTime: Long, knownTime: Boolean = true): File {
        val owner = "$session\n$identity\n"
        incidentDirectories().firstOrNull { readIncidentOwner(it) == owner }?.let { return it }
        pruneEmptyIncidents()
        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss_SSS", java.util.Locale.ROOT)
            .format(java.util.Date(wallTime))
        val base = if (knownTime) "incident_$stamp" else
            "incident_unknown_" + sha256(owner.toByteArray(Charsets.UTF_8)).take(16)
        val directory = (0..MAX_FAULT_PARTS).asSequence().map { suffix ->
            checkedFile(incidentsRoot, File(incidentsRoot, if (suffix == 0) base else "${base}_$suffix"))
        }.firstOrNull { !it.exists() } ?: error("INCIDENT_NAME_CAPACITY")
        ensureDirectory(directory, incidentsRoot)
        writeMarker(File(directory, "incident.id"), owner)
        historyBytes += File(directory, "incident.id").length()
        return directory
    }

    private fun readIncidentOwner(directory: File): String? = runCatching {
        val marker = checkedFile(directory, File(directory, "incident.id"))
        if (marker.isFile && marker.length() <= 256) marker.readText() else null
    }.getOrNull()

    private fun incidentDirectory(event: ObservationEvent): File {
        val incident = requireNotNull(event.incident) { "NO_INCIDENT_OWNER" }
        return incidentDirectoryFor(event.processSessionId, incident.incidentId,
            incident.firstWallTimeMillis ?: event.wallTimeMillis, knownTime = incident.firstWallTimeMillis != null)
    }

    private fun scenePayloadFile(directory: File, event: ObservationEvent, item: ObservationAttachment): File? {
        val identity = event.incident?.incidentId ?: event.attributes["scene_incident_id"] ?: return null
        if (event.eventType != "PAGE_FAULT_SCENE" ||
            readIncidentOwner(directory) != "${event.processSessionId}\n$identity\n") return null
        val hash = item.sha256 ?: return null
        return checkedFile(directory, File(directory, "attachment-scene-" +
            sha256("${hash.lowercase(java.util.Locale.ROOT)}:${item.attachmentId}".toByteArray(Charsets.UTF_8)) + ".bin"))
    }

    private fun referencedNodeFile(directory: File, event: ObservationEvent, item: ObservationAttachment): File? {
        if (event.eventType != "PAGE_FAULT_SCENE" || item.attachmentId != "node-tree") return null
        val identity = event.incident?.incidentId ?: event.attributes["scene_incident_id"] ?: return null
        if (readIncidentOwner(directory) != "${event.processSessionId}\n$identity\n") return null
        val sequence = event.attributes["node_ref_seq"]?.removePrefix("seq")?.toLongOrNull() ?: return null
        if (sequence <= 0 || sequence >= event.sequence) return null
        return if (event.attributes["node_ref_payload"] == "CONTENT_HASH")
            sharedNodePayload(directory, event.processSessionId, checkNotNull(item.sha256))
        else nodePayload(directory, event.processSessionId, number(sequence))
    }

    private fun findAttachmentFile(event: ObservationEvent, item: ObservationAttachment): File? {
        if (event.eventType == "PAGE_SNAPSHOT" && item.attachmentId == "node-tree") {
            val directories = listOf(normalRoot) + incidentDirectories()
            // Locate the owning snapshot part, never borrow another incident's
            // same-content file or a file belonging to an already-retired snapshot.
            val owner = directories.firstOrNull {
                partFile(it, event.processSessionId, "nodes-${number(event.sequence)}.jsonl").isFile
            } ?: return null
            return snapshotPayload(owner, event, item).takeIf { it.isFile }
        }
        if (event.attributes["node_payload"] == "CONTENT_HASH" &&
            preservedNodePayload(unknownRoot, event, item) != null) {
            // A shared name is not ownership. Find this exact persisted part,
            // including after a move into an incident or a process restart.
            val suffix = "-${number(event.sequence)}.jsonl"
            val owner = (rollingFiles() + faultFiles()).firstOrNull {
                partSession(it) == event.processSessionId && partName(it).endsWith(suffix) &&
                    readArchivePart(it)?.eventId == event.eventId
            }?.parentFile ?: return null
            return storedPreservedNodePayload(owner, event, item)?.takeIf { it.isFile }
        }
        for (directory in rollingRoots) {
            val payload = attachmentFile(directory, event.eventId, item.attachmentId)
            if (payload.isFile) return payload
        }
        for (directory in incidentDirectories()) {
            referencedNodeFile(directory, event, item)?.let { if (it.isFile) return it }
            // Existing event-owned payloads remain readable until consumed.
            val original = attachmentFile(directory, event.eventId, item.attachmentId)
            if (original.isFile) return original
            val shared = scenePayloadFile(directory, event, item)
            if (shared?.isFile == true) return shared
        }
        return null
    }

    /** The same scene bytes may be referenced by a newer, not-yet-exported event.
     * Scan only the bounded owning archive; a corrupt record forbids destructive cleanup. */
    private fun deleteUnreferencedPayload(file: File): Boolean {
        if (!file.exists()) return true
        val directory = requireNotNull(file.parentFile)
        if (directory.parentFile != incidentsRoot && !SHARED_NODE_FILE.matches(file.name)) return file.delete()
        var corrupt = false
        for (partFile in directory.listFiles().orEmpty().filter {
            isPart(it) && (directory != normalRoot || isNodePart(it))
        }) {
            Part(checkedFile(directory, partFile), partFile.length()).use { part ->
                while (true) {
                    val event = part.next(partSession(partFile), false, {}, { corrupt = true })?.event ?: break
                    if (event.attachments.any { item ->
                            item.availability == AttachmentAvailability.AVAILABLE &&
                                (attachmentFile(directory, event.eventId, item.attachmentId) == file ||
                                    scenePayloadFile(directory, event, item) == file ||
                                    storedPreservedNodePayload(directory, event, item) == file ||
                                    referencedNodeFile(directory, event, item) == file ||
                                    (event.eventType == "PAGE_SNAPSHOT" && item.attachmentId == "node-tree" &&
                                        snapshotPayload(directory, event, item) == file))
                        }) return true
                }
            }
        }
        return !corrupt && file.delete()
    }

    private fun countPart(file: File): Long {
        var count = 0L
        Part(checkedFile(requireNotNull(file.parentFile), file), file.length()).use { part ->
            while (true) {
                val event = part.next(partSession(file), false, {}, {})?.event ?: break
                count += event.repeat?.count?.toLong() ?: 1L
            }
        }
        return count
    }

    private fun refreshUsage() = synchronized(nodeLock) {
        val normalParts = rollingFiles().filter { it.isFile }
        val rolling = normalParts.filter(::isNodePart)
        val nodePayloads = (rolling.mapNotNull(::nodePayloadForPart) +
            normalRoot.listFiles().orEmpty().filter { it.isFile && SHARED_NODE_FILE.matches(it.name) })
            .filter { it.isFile }.toSet()
        nodeBytes = rolling.sumOf { it.length() } + nodePayloads.sumOf { it.length() }
        normalBytes = normalParts.filterNot(::isNodePart).sumOf { it.length() } +
            rollingRoots.sumOf { archive -> archive.listFiles().orEmpty().filter {
                it.isFile && ATTACHMENT_FILE.matches(it.name) && it !in nodePayloads
            }.sumOf { it.length() } }
        importantBytes = faultFiles().filter { it.isFile }.sumOf { it.length() }
        attachmentBytes = incidentDirectories().sumOf { directory ->
            directory.listFiles().orEmpty().filter { it.isFile && it.name.startsWith("attachment-") && it.name.endsWith(".bin") }
                .sumOf { it.length() }
        }
        partCount = rollingLogPartCount() + faultFiles().size
        // The global log/archive limit reserves the independent node quota.
        historyBytes = rollingRoots.sumOf(::directoryBytes) - nodeBytes +
            incidentDirectories().sumOf(::directoryBytes) + sessions().sumOf(::directoryBytes)
    }

    private fun pruneEmptyIncidents() {
        incidentDirectories().filter { directory ->
            directory.listFiles().orEmpty().all { it.name == "incident.id" && it.isFile }
        }.forEach { directory ->
            val children = directory.listFiles().orEmpty()
            val bytes = children.sumOf { it.length() }
            if (children.all { it.delete() } && directory.delete()) historyBytes -= bytes
        }
    }

    private fun pruneEmptySessions() {
        sessions().filter { it != current && !pinned(it) && eventFiles(it).isEmpty() }.forEach { directory ->
            val children = directory.listFiles().orEmpty()
            val bytes = children.sumOf { it.length() }
            if (children.all { it.isFile && it.name in setOf(FORMAT, OPEN, SEALED, "losses.csv") } &&
                children.all { it.delete() } && directory.delete()) historyBytes -= bytes
        }
    }

    /**
     * One-time upgrade of the previous flat per-process layout. Move bytes, never
     * reconstruct/drop an unexported record. Mixed old fault segments remain intact.
     * The old folders become metadata only; failure stops writes rather than losing data.
     */
    private fun migrateLegacyParts() {
        for (directory in sessions()) {
            val legacy = directory.listFiles().orEmpty().filter { FILE_NAME.matches(it.name) }
                .sortedBy { it.name.substringAfterLast('-') }
            if (legacy.isEmpty()) continue
            val owners = LinkedHashMap<String, Pair<String, Long>>()
            fun scan(file: File, action: (ObservationEvent) -> Unit) {
                if (!file.isFile) return
                Part(checkedFile(requireNotNull(file.parentFile), file), file.length()).use { part ->
                    while (true) {
                        val line = part.next(directory.name, false, {}, {}) ?: break
                        action(line.event)
                    }
                }
            }
            // Include already moved parts so an interrupted migration can resume.
            for (file in (legacy + eventFiles(directory)).sortedBy { it.name.substringAfterLast('-') }) {
                scan(file) { event ->
                    val incident = event.incident
                    if (incident != null) {
                        val owner = incident.incidentId to (incident.firstWallTimeMillis ?: event.wallTimeMillis)
                        for (id in listOf(event.eventId) + incident.evidenceEventIds) {
                            if (owners.size < 8192) owners.putIfAbsent(id, owner)
                        }
                    }
                }
            }
            for (file in legacy) {
                var owner: Pair<String, Long>? = null
                scan(file) { event ->
                    if (owner == null) owner = event.incident?.let {
                        it.incidentId to (it.firstWallTimeMillis ?: event.wallTimeMillis)
                    } ?: owners[event.eventId]
                }
                val important = owner != null
                val destination = owner?.let {
                    incidentDirectoryFor(directory.name, it.first, it.second)
                } ?: normalRoot
                var hasPayload = false
                scan(file) { event ->
                    for (item in event.attachments) {
                        val old = attachmentFile(directory, event.eventId, item.attachmentId)
                        if (old.exists()) {
                            hasPayload = true
                            val target = attachmentFile(destination, event.eventId, item.attachmentId)
                            check(!target.exists() && old.renameTo(target))
                        }
                    }
                }
                val name = when {
                    important && !file.name.startsWith("important-") && !file.name.startsWith("frozen-") ->
                        "frozen-" + file.name.substringAfterLast('-')
                    !important && hasPayload -> "evidence-" + file.name.substringAfterLast('-')
                    !important && (file.name.startsWith("important-") || file.name.startsWith("frozen-")) ->
                        "normal-" + file.name.substringAfterLast('-')
                    else -> file.name
                }
                val target = partFile(destination, directory.name, name)
                check(!target.exists() && checkedFile(directory, file).renameTo(target))
            }
        }
    }

    private fun directoryBytes(directory: File) =
        directory
            .listFiles()
            .orEmpty()
            .filter {
                it.isFile &&
                    runCatching {
                        checkedFile(directory, it);
                        true
                    }.getOrDefault(false)
            }.sumOf { it.length() }

    private fun checkedFile(
        directory: File,
        file: File
    ): File {
        val canonical = file.canonicalFile
        require(canonical.parentFile == directory.canonicalFile && canonical.name == file.name)
        return canonical
    }

    companion object {
        private fun readVerifiedAttachment(stream: FileInputStream, item: ObservationAttachment): ByteArray? {
            if (item.sizeBytes !in 0..Observation.MAX_ATTACHMENT_BYTES) return null
            val buffer = ByteArray(item.sizeBytes.toInt())
            var offset = 0
            while (offset < buffer.size) {
                val count = stream.read(buffer, offset, buffer.size - offset)
                if (count <= 0) return null
                offset += count
            }
            if (stream.read() != -1) return null
            val hash = MessageDigest.getInstance("SHA-256").digest(buffer)
                .joinToString("") { "%02x".format(it) }
            return buffer.takeIf { hash.equals(item.sha256, ignoreCase = true) }
        }

        private const val FORMAT = "segments.format"
        private const val OPEN = "session.open"
        private const val SEALED = "session.sealed"
        private const val SEGMENT_BYTES = 128L * 1024
        private const val NORMAL_BUDGET = 8L * 1024 * 1024
        private const val NODE_BUDGET = 4L * 1024 * 1024
        private const val MAX_NODE_PARTS = 32
        private const val IMPORTANT_BUDGET = 16L * 1024 * 1024
        private const val HISTORY_BUDGET = 64L * 1024 * 1024
        private const val MARKER_RESERVE = 64L * 1024
        private const val MAX_NORMAL_PARTS = 192
        private const val MAX_FAULT_PARTS = 192
        internal const val MAX_ACTIVE_CYCLES = 64
        private const val MAX_PARTS = MAX_NORMAL_PARTS + MAX_FAULT_PARTS
        private val SESSION_ID = Regex("[a-f0-9-]{36}")
        private val INCIDENT_NAME = Regex("incident_(?:[0-9]{8}_[0-9]{6}_[0-9]{3}|unknown_[a-f0-9]{16})(?:_[0-9]+)?")
        private val ATTACHMENT_FILE = Regex("attachment-(?:(?:scene|node)-)?[a-f0-9]{64}\\.bin")
        private val SHARED_NODE_FILE = Regex("attachment-node-[a-f0-9]{64}\\.bin")
        private val FILE_NAME =
            Regex("(?:normal|frozen|important|nodes|evidence)-[0-9]{20}\\.jsonl|(?:sample|evidence)-[a-f0-9]{64}-[0-9]{20}\\.jsonl|cycle-[a-f0-9]{64}-[0-9]{20}\\.jsonl|done-[0-9]{1,7}-[a-f0-9]{64}-[0-9]{20}\\.jsonl")
    }
}
