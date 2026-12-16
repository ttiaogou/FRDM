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

/** Unified archive owner for actual normal and fault records. */
internal class ObservationStore(private val rootPath: File) {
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
            if (parent.parentFile?.name == "faults") "faults/${parent.name}" else parent.name
        } ?: "normal"
        private var remaining = limit
        private var previous = 0L
        var lastLineTerminated = false
            private set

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
                lastLineTerminated = false
                while (remaining > 0) {
                    if (remaining % 4096L == 0L) check()
                    val value = input.read()
                    if (value < 0) {
                        remaining = 0;
                        corrupt();
                        return null
                    }
                    remaining--
                    if (value == '\n'.code) {
                        lastLineTerminated = true
                        break
                    }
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
        val sealed: Boolean,
        val losses: List<Long>?,
        private val release: () -> Unit
    ) : java.io.Closeable {
        private val closed = AtomicBoolean(false)
        val byteLimit = parts.sumOf { it.limit }
        val archiveGroups = parts.map { it.archiveGroup }.toSet()

        fun rewind() = parts.forEach { it.rewind() }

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
            } finally {
                release()
            }
        }
    }

    // A saved export consumes only the exact selected event IDs and archive owners.
    data class ExportCutoff(
        val logSequence: Long = 0,
        val logGroups: Map<String, String> = emptyMap()
    ) {
        fun includes(event: ObservationEvent, archiveGroup: String): Boolean =
            event.sequence <= logSequence && logGroups[event.eventId] == archiveGroup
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
        var lastSequence: Long = 0
    )

    private data class ActiveCycle(
        val segment: Segment,
        val startEventId: String,
        var valid: Boolean = true
    )

    private val root by lazy { rootPath.canonicalFile }
    private val sessionsRoot by lazy { File(root, "sessions") }
    private val normalRoot by lazy { File(root, "normal") }
    private val faultsRoot by lazy { File(root, "faults") }
    private var current: File? = null
    private var writable = true
    private var normalBytes = 0L
    private var importantBytes = 0L
    private var attachmentBytes = 0L
    private var historyBytes = 0L
    private var partCount = 0
    private val ordinary = ArrayDeque<Segment>()
    private var importantTail: Segment? = null
    private val recentFiles = LinkedHashMap<String, Segment>()
    private val activeCycles = LinkedHashMap<Pair<String, String>, ActiveCycle>()
    private val completedCycles = HashMap<String, MutableSet<File>>()
    private val snapshotPins = ConcurrentHashMap<String, Int>()
    private val retired = LinkedHashSet<File>()

    // History eviction counts independent fault/recovery archives only. Normal rotation has a
    // separate physical-part counter; current writes rejected remain losses.
    private val historyEvictions = AtomicLong()
    private val normalHistoryRetired = AtomicLong()

    @Volatile private var cycleDrops = 0L

    private val attachmentFailures = AtomicLong()
    private var lastLossCheckpoint: String? = null

    fun retentionLosses(): Triple<Long, Long, Long> = Triple(historyEvictions.get(), cycleDrops, attachmentFailures.get())

    fun normalHistoryRetiredCount(): Long = normalHistoryRetired.get()

    /** Existing capacity accounting, read only by the background exporter. */
    @Synchronized fun storageUsage(): Map<String, Long> =
        mapOf("normalLogAndPayloadBytes" to normalBytes,
            "faultLogBytes" to importantBytes, "faultAttachmentBytes" to attachmentBytes,
            "archiveAndSessionBytes" to historyBytes)

    @Synchronized fun openSession(sessionId: String): List<ObservationRecovery> {
        require(SESSION_ID.matches(sessionId))
        check(current == null)
        if (!sessionsRoot.exists()) check(sessionsRoot.mkdirs())
        require(
            sessionsRoot.isDirectory &&
                sessionsRoot.canonicalFile.parentFile == root &&
                sessionsRoot.canonicalFile.name == "sessions"
        )
        writable = false
        // The approved upgrade procedure exports and verifies old archives before replacement.
        // Refuse to open an unsupported format before any startup cleanup or eviction.
        requireCurrentFormat()
        ensureDirectory(normalRoot, root)
        ensureDirectory(faultsRoot, root)
        // Only unpublished temporary files from the existing atomic writers are disposable.
        for (archive in listOf(normalRoot) + faultDirectories()) {
            archive.listFiles().orEmpty().filter { file ->
                val name = file.name
                (name.endsWith(".tmp") && ATTACHMENT_FILE.matches(name.removeSuffix(".tmp"))) ||
                    (name.endsWith(".export-clean.tmp") &&
                        isPart(File(archive, name.removeSuffix(".export-clean.tmp"))))
            }.forEach { file ->
                val safe = checkedFile(archive, file)
                check(safe.isFile && safe.delete()) { "TEMP_CLEANUP_FAILED" }
            }
        }
        for (session in sessions()) {
            for (name in listOf(FORMAT, OPEN, SEALED, "losses.csv")) {
                val temporary = checkedFile(session, File(session, "$name.tmp"))
                if (temporary.exists()) check(temporary.isFile && temporary.delete()) { "TEMP_CLEANUP_FAILED" }
            }
        }
        // A process may have exited after writing a payload but before its event.
        // Normal attachments are owned by persisted events. Do not remove payloads
        // when the corresponding event stream is corrupt or unreadable.
        val ownedPayloads = LinkedHashSet<File>()
        var readable = true
        val validPublished = HashSet<File>()
        val publishedCounts = HashMap<File, Long>()
        for (file in normalRoot.listFiles().orEmpty().filter(::isPart)) {
            val published = partName(file).startsWith("done-")
            var intact = true
            var count = 0L
            var first: ObservationEvent? = null
            var last: ObservationEvent? = null
            runCatching {
                Part(checkedFile(normalRoot, file), file.length()).use { part ->
                    while (true) {
                        val event = part.next(partSession(file), false, {}, {
                            readable = false
                            intact = false
                        })?.event ?: break
                        ownedPayloads.addAll(normalPayloads(normalRoot, event))
                        if (published) {
                            if (first == null) first = event
                            if (last?.attributes?.get("obs_cycle_phase") == "COMPLETE") intact = false
                            last = event
                            count += event.repeat?.count?.toLong() ?: 1L
                            val phase = event.attributes["obs_cycle_phase"]
                            if (!part.lastLineTerminated || !isNormal(event) ||
                                cycleKey(event) != first?.let(::cycleKey) ||
                                event.attributes["obs_cycle_admission"] != "CLEAN" ||
                                (phase != "STEP" && event.result != ObservationResult.SUCCESS) ||
                                (phase == "START" && count != 1L) ||
                                (phase !in setOf("START", "STEP", "COMPLETE"))) intact = false
                        }
                    }
                }
            }.onFailure { readable = false; intact = false }
            if (published) publishedCounts[file] = count
            if (published && intact && first?.let(::cycleKey)?.first?.let(::kindHash) == partName(file).split('-')[2] && count == partName(file).split('-')[1].toLong() &&
                first?.attributes?.get("obs_cycle_phase") == "START" &&
                last?.attributes?.get("obs_cycle_phase") == "COMPLETE" &&
                last?.attributes?.get("obs_cycle_commit") == "VALID" &&
                last?.result == ObservationResult.SUCCESS
            ) validPublished.add(file)
        }
        if (readable) normalRoot.listFiles().orEmpty()
            .filter { ATTACHMENT_FILE.matches(it.name) && it !in ownedPayloads }
            .forEach { orphan ->
                if (!runCatching { checkedFile(normalRoot, orphan).delete() }.getOrDefault(false))
                    attachmentFailures.incrementAndGet()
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
            try {
                snapshot(directory).use { snap ->
                    for (line in snap.records(prefixOnly = true, corrupt = { corrupt++ })) {
                        val event = line.event
                        if (event.component == "app.uncaught" &&
                            event.eventType == "thread.uncaught" &&
                            event.exception?.failureClass == ObservationFailureClass.CRASH
                        ) crash = true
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
                }
            )
            // Only intact published cycles may replace a previous complete sample.
            files.filter { it in validPublished }.sortedBy { it.lastModified() }.forEach { file ->
                completedCycles.getOrPut(partName(file).split('-')[2]) { LinkedHashSet() }.add(file)
            }
        }
        val directory = checkedFile(sessionsRoot, File(sessionsRoot, sessionId))
        check(!directory.exists() && directory.mkdirs()) { "SESSION_ALREADY_EXISTS" }
        current = directory
        ordinary.clear()
        importantTail = null
        recentFiles.clear();
        activeCycles.clear()
        // A process can die after publishing the replacement and before retiring its predecessor.
        completedCycles.values.forEach { files ->
            val latest = files.maxByOrNull { it.lastModified() }
            files.filter { it != latest }.forEach { if (retireCycle(it)) files.remove(it) }
        }
        // Rebuild the rolling log inventory.
        rollingFiles().filter { it.isFile && (partName(it).startsWith("normal-") || isPayloadPart(it) ||
            (partName(it).startsWith("done-") && it !in validPublished)) }
            .sortedBy { it.lastModified() }.forEach { file ->
                ordinary.addLast(Segment(file, count = publishedCounts[file] ?: countPart(file), bytes = file.length()))
            }
        // A previous process cannot publish an unfinished cycle as a complete sample.
        rollingFiles().filter { it.isFile && partName(it).startsWith("cycle-") }.forEach { file ->
            val segment = Segment(file, count = countPart(file), bytes = file.length())
            check(rename(segment, "normal-" + partName(file).substringAfterLast('-')))
            ordinary.addLast(segment)
        }
        refreshUsage()
        lastLossCheckpoint = null
        writeMarker(File(directory, FORMAT), FORMAT_VERSION)
        writeMarker(File(directory, OPEN), "open\n")
        pruneEmptySessions()
        // Trim the normal inventory; retain the latest completed samples unless capacity requires retirement.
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
        pruneEmptyFaults()
        check(makeImportantRoom(0))
        pruneEmptySessions()
        check(makeRoom(0, refresh = true))
        writable = true
        return reports
    }

    @Synchronized fun prepareCycle(event: ObservationEvent): ObservationEvent {
        val key = cycleKey(event) ?: return event
        val track = activeCycles[key]
        if (isFaultRecord(event)) track?.valid = false
        val fact = if (event.nature == ObservationNature.FAULT) {
            // Reference the actual persisted START, not a promise of archive retention.
            val startId = track?.takeIf { it.segment.file.isFile }?.startEventId
            event.copy(attributes = event.attributes +
                ("obs_fault_process" to (startId ?: "NOT_AVAILABLE")))
        } else event
        if (fact.attributes["obs_cycle_phase"] != "COMPLETE") return fact
        val valid = track?.valid == true && fact.attributes["obs_cycle_admission"] == "CLEAN" &&
            fact.result == ObservationResult.SUCCESS && isNormal(fact)
        return fact.copy(attributes = fact.attributes + ("obs_cycle_commit" to if (valid) "VALID" else "INCOMPLETE"))
    }

    fun append(
        event: ObservationEvent,
        normal: Boolean,
        bytes: ByteArray = ObservationCodec.encodeLine(event)
    ): AppendResult = synchronized(this) {
        appendLog(event, normal, bytes)
    }

    private fun appendLog(event: ObservationEvent, normal: Boolean, bytes: ByteArray): AppendResult {
        val directory = current ?: return AppendResult.Failed
        if (!writable || bytes.size - 1 > ObservationCodec.MAX_EVENT_BYTES) return AppendResult.Failed
        var dropped = 0L

        fun rejected() = if (dropped > 0L) AppendResult.FailedAfterRoll(dropped) else AppendResult.BudgetReached
        return try {
            val key = cycleKey(event)
            val phase = event.attributes["obs_cycle_phase"]
            val tracked = key?.let(activeCycles::get)
            // The existing current-round part remains the sole owner of its process records.
            val retainedProcess = tracked?.segment?.takeIf {
                !isIndependentRecord(event) && event.attachments.isEmpty() &&
                    it.file.parentFile?.parentFile == faultsRoot && it.file.isFile
            }
            val ordinaryEvent = !isIndependentRecord(event) && retainedProcess == null
            val destination = retainedProcess?.file?.parentFile ?: if (ordinaryEvent) normalRoot else faultDirectory(event)
            val normalPayload = ordinaryEvent && event.attachments.any { it.availability == AttachmentAvailability.AVAILABLE }
            val cycle = if (destination == normalRoot && !normalPayload) tracked?.takeIf {
                it.valid &&
                    partName(it.segment.file).startsWith("cycle-")
            } else null
            val start = destination == normalRoot && !normalPayload && phase == "START" &&
                event.attributes["obs_cycle_admission"] == "CLEAN" && key != null && tracked == null &&
                activeCycles.size < MAX_ACTIVE_CYCLES
            val segment = when {
                retainedProcess != null -> retainedProcess
                !ordinaryEvent -> importantTail?.takeIf {
                    it.file.parentFile == destination && event.attachments.isEmpty() && it.file.isFile &&
                        it.bytes + bytes.size <= SEGMENT_BYTES &&
                        importantBytes + attachmentBytes + bytes.size <= IMPORTANT_BUDGET
                } ?: Segment(partFile(destination, directory.name, "important-${number(event.sequence)}.jsonl"))
                normalPayload -> Segment(partFile(destination, directory.name, "evidence-${number(event.sequence)}.jsonl"))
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
                    val victims = rollingVictims(exclude = segment)
                    if (victims.isEmpty()) return rejected()
                    for (victim in victims) {
                        if (!retireRollingPart(victim, countHistory = false)) return rejected()
                        dropped += victim.count
                    }
                }
            } else if (retainedProcess != null) {
                // Process context must never evict an actual fault or its scene.
                if (importantBytes + attachmentBytes + bytes.size > IMPORTANT_BUDGET) return rejected()
            } else if (!makeImportantRoom(bytes.size.toLong(), newPart,
                    protected = setOf(segment.file))) return rejected()
            if (!makeRoom(bytes.size.toLong(), newPart = newPart)) return rejected()
            if (newPart && partCount >= MAX_PARTS) return rejected()
            FileOutputStream(segment.file, true).use { output ->
                output.write(bytes)
                // Per-record sync for important/cycle completion, otherwise each segment every 32 records.
                if (!ordinaryEvent || !normal || phase == "COMPLETE" ||
                    event.repeat != null || (segment.count + 1) % 32 == 0L) output.fd.sync()
            }
            if (newPart) partCount++
            segment.count += event.repeat?.count?.toLong() ?: 1L
            segment.lastSequence = event.sequence
            segment.bytes += bytes.size
            historyBytes += bytes.size
            if (ordinaryEvent) {
                normalBytes += bytes.size
                if (start) activeCycles[key!!] = ActiveCycle(segment, event.eventId)
                else if (cycle == null && segment !in ordinary) ordinary.addLast(segment)
            } else {
                importantBytes += bytes.size
                if (retainedProcess == null) importantTail = if (event.attachments.isEmpty()) segment else null
            }
            recentFiles[event.eventId] = segment
            while (recentFiles.size > 4096) recentFiles.remove(recentFiles.keys.first())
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
        // The fault's own record is already durable; a failed append never moves its process.
        if (written && event.nature == ObservationNature.FAULT &&
            event.attributes["obs_fault_process"] == track.startEventId)
            retainCurrentFaultProcess(event, track.segment)
        val phase = event.attributes["obs_cycle_phase"]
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
            return // no longer eligible for a normal sample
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

    private fun rename(segment: Segment, name: String): Boolean {
        val target = partFile(requireNotNull(segment.file.parentFile), partSession(segment.file), name)
        if (target.exists()) return false
        FileOutputStream(segment.file, true).use { it.fd.sync() }
        if (!segment.file.renameTo(target)) return false
        segment.file = target
        return true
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

    private fun deletePart(file: File): Boolean {
        if (!file.isFile ||
            !runCatching {
                checkedFile(file.parentFile!!, file);
                true
            }.getOrDefault(false)
        ) return false
        val size = file.length()
        val payloads = if (file.parentFile == normalRoot) payloadsForPart(file) else emptyList()
        if (!file.delete()) return false
        for (payload in payloads) {
            val payloadSize = payload.length()
            if (payload.delete() || !payload.exists()) {
                if (!payload.exists()) {
                    normalBytes -= payloadSize
                    historyBytes -= payloadSize
                }
            } else attachmentFailures.incrementAndGet()
        }
        historyBytes -= size
        partCount--
        return true
    }

    /** Move only the actual current-round part, never search or freeze historical snapshots.
     * Its events remain NORMAL; the existing fault archive owns their retention, not execution. */
    private fun retainCurrentFaultProcess(event: ObservationEvent, segment: Segment): Boolean {
        if (!writable) return false
        if (segment.file.parentFile?.parentFile == faultsRoot) return segment.file.isFile
        if (segment.file.parentFile != normalRoot || !partName(segment.file).startsWith("cycle-") ||
            !segment.file.isFile) return false
        return try {
            val destination = faultDirectory(event)
            val target = partFile(destination, event.processSessionId,
                "important-" + partName(segment.file).substringAfterLast('-'))
            // The fault record already occupies its budget. Use spare capacity for its process only.
            if (target.exists() ||
                importantBytes + attachmentBytes + segment.bytes > IMPORTANT_BUDGET ||
                faultFiles().size + 1 > MAX_FAULT_PARTS) return false
            FileOutputStream(segment.file, true).use { it.fd.sync() }
            if (!segment.file.renameTo(target)) return false
            segment.file = target
            normalBytes -= segment.bytes
            importantBytes += segment.bytes
            true
        } catch (_: Exception) { false }
    }

    /** Independent fault/recovery archives are retained/evicted as whole physical units. */
    private fun makeImportantRoom(incoming: Long, newPart: Boolean = false,
                                  protected: Set<File> = emptySet()): Boolean {
        if (incoming > IMPORTANT_BUDGET) return false
        val protectedDirectories = protected.mapNotNull { it.parentFile }.toSet()
        fun fits() = importantBytes + attachmentBytes + incoming <= IMPORTANT_BUDGET &&
            faultFiles().size + (if (newPart) 1 else 0) <= MAX_FAULT_PARTS
        while (!fits()) {
            val victim = faultDirectories().filter { directory ->
                directory !in protectedDirectories &&
                    directory.listFiles().orEmpty().filter(::isPart).none(::pinnedPart) &&
                    directory.listFiles().orEmpty().any { isPart(it) || ATTACHMENT_FILE.matches(it.name) }
            }.minByOrNull { it.lastModified() } ?: return false
            val children = victim.listFiles() ?: return false
            if (children.any { !it.isFile ||
                     (!isPart(it) && !ATTACHMENT_FILE.matches(it.name)) ||
                    runCatching { checkedFile(victim, it); false }.getOrDefault(true)
                }) return false
            val removed = children.all { it.delete() }
            val directoryRemoved = removed && victim.delete()
            // Even a partial deletion is real loss; do not keep stale usage or references.
            if (children.any { !it.exists() }) {
                historyEvictions.incrementAndGet()
                if (importantTail?.file?.isFile == false) importantTail = null
                recentFiles.entries.removeAll { !it.value.file.isFile }
                activeCycles.entries.removeAll { !it.value.segment.file.isFile }
                refreshUsage()
                pruneEmptySessions()
            }
            if (!directoryRemoved) return false
        }
        return true
    }

    /** Global capacities are independent of the number of process/session markers. */
    private fun makeRoom(incoming: Long, newPart: Boolean = false, refresh: Boolean = false): Boolean {
        if (refresh) refreshUsage()
        return historyBytes + incoming <= HISTORY_BUDGET - MARKER_RESERVE &&
            partCount + (if (newPart) 1 else 0) <= MAX_PARTS
    }

    @Synchronized fun checkpointLosses(stats: ObservationStats) {
        val directory = current ?: return
        val payload = listOf(
            stats.queueDrops, stats.invalidInputs, stats.internalFailures, stats.persistenceFailures,
            stats.storageDrops, stats.historyEvictions, stats.normalCycleRetired, stats.attachmentFailures,
            stats.sceneProcessingDrops, stats.normalLogRetired, stats.normalHistoryRetired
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
    ): ObservationEvent = synchronized(this) {
        if (contents.isEmpty()) return@synchronized event
        val directory = current?.let {
            if (isIndependentRecord(event)) faultDirectory(event) else normalRoot
        }
        val normalPayload = directory == normalRoot
        val attachments = event.attachments.map { item ->
            val bytes = contents[item.attachmentId] ?: return@map item

            fun missing(reason: String) = item.copy(availability = AttachmentAvailability.NOT_AVAILABLE, missingReason = reason)
            if (directory == null || !writable) return@map missing("STORAGE_UNAVAILABLE")
            if (bytes.size.toLong() != item.sizeBytes || !sha256(bytes).equals(item.sha256, ignoreCase = true))
                return@map item.copy(availability = AttachmentAvailability.CORRUPT, missingReason = "ATTACHMENT_HASH_MISMATCH")
            var temporary: File? = null
            try {
                val target = attachmentFile(directory, event.eventId, item.attachmentId)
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
                    return@map item.copy(availability = AttachmentAvailability.AVAILABLE, missingReason = null)
                }
                val incoming = bytes.size.toLong() + ObservationCodec.MAX_EVENT_BYTES + 1
                if (normalPayload) {
                    if (!makeNormalEvidenceRoom(incoming)) return@map missing("ATTACHMENT_BUDGET")
                } else if (!makeImportantRoom(incoming, protected = setOf(File(directory, "pending"))) ||
                    !makeRoom(incoming)) return@map missing("ATTACHMENT_BUDGET")
                temporary = checkedFile(directory, File(directory, target.name + ".tmp"))
                FileOutputStream(temporary).use { output ->
                    output.write(bytes);
                    output.fd.sync()
                }
                check(!target.exists() && temporary.renameTo(target))
                when {
                    normalPayload -> normalBytes += bytes.size
                    else -> attachmentBytes += bytes.size
                }
                historyBytes += bytes.size
                item.copy(availability = AttachmentAvailability.AVAILABLE, missingReason = null)
            } catch (_: Exception) {
                temporary?.delete()
                missing("ATTACHMENT_WRITE_FAILED")
            }
        }
        attachmentFailures.addAndGet(attachments.count { it.attachmentId in contents && it.availability != AttachmentAvailability.AVAILABLE }.toLong())
        event.copy(attachments = attachments)
    }

    @Synchronized fun discardAttachments(event: ObservationEvent) {
        event.attachments.filter { it.availability == AttachmentAvailability.AVAILABLE }.forEach { item ->
            runCatching {
                val file = findAttachmentFile(event, item) ?: return@runCatching
                val size = file.length()
                if (file.delete() || !file.exists()) {
                    when {
                        file.parentFile != normalRoot -> attachmentBytes -= size
                        else -> normalBytes -= size
                    }
                    historyBytes -= size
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
            val stream = synchronized(this) {
                open(findAttachmentFile(event, item))
            } ?: return@runCatching null
            stream.use { readVerifiedAttachment(it, item) }
        }.getOrNull()

    private fun isFaultRecord(event: ObservationEvent) = event.nature == ObservationNature.FAULT || event.eventType == "PAGE_FAULT_SCENE"

    private fun isNormal(event: ObservationEvent) = !isFaultRecord(event) && event.nature == ObservationNature.NORMAL

    // Explicit producer-confirmed recovery is retained independently without changing its nature.
    private fun isIndependentRecord(event: ObservationEvent) = isFaultRecord(event) ||
        event.eventType == "RECOVERY_RESULT"

    @Synchronized fun purgeExported(cutoffs: Map<String, ExportCutoff>): Boolean {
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
        pruneEmptyFaults()
        pruneEmptySessions()
        return complete
    }

    @Synchronized fun retainsLog(eventId: String): Boolean =
        recentFiles[eventId]?.file?.isFile == true

    private fun purgePart(directory: File, input: File, cutoff: ExportCutoff): Boolean {
        val parent = requireNotNull(input.parentFile)
        val file = checkedFile(parent, input)
        if (partName(file).substringAfterLast('-').removeSuffix(".jsonl").toLong() >
            cutoff.logSequence) return true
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
                        if (cutoff.includes(event, part.archiveGroup)) {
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
            val segments = (ordinary.toList() + listOfNotNull(importantTail) +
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
            for (payload in payloads) if (!payload.delete() && payload.exists()) allDeleted = false
            return allDeleted
        } finally {
            temporary.delete()
        }
    }

    @Synchronized fun sealSession(): Unit {
        val directory = current ?: return
        eventFiles(directory).forEach { FileOutputStream(checkedFile(requireNotNull(it.parentFile), it), true).use { output -> output.fd.sync() } }
        writeMarker(File(directory, SEALED), "sealed\n")
        File(directory, OPEN).delete()
        current = null
        // Refresh disk usage/count at lifecycle boundary.
        pruneEmptyFaults()
        pruneEmptySessions()
        makeRoom(0, refresh = true)
    }

    @Synchronized fun snapshotSessions(): List<SnapshotFile> {
        requireCurrentFormat()
        val snapshots = ArrayList<SnapshotFile>()
        try {
            for (directory in sessions().sortedBy { it.lastModified() }) {
                 if (eventFiles(directory).isNotEmpty()) snapshots += snapshot(directory)
            }
            return snapshots
        } catch (error: Exception) {
            snapshots.forEach { it.close() }
            throw error
        }
    }

    private fun snapshot(directory: File): SnapshotFile {
        val parts = ArrayList<Part>()
        val id = directory.name
        try {
            val files = eventFiles(directory)
            require(files.size <= MAX_PARTS)
            for (file in files) {
                val safe = checkedFile(requireNotNull(file.parentFile), file)
                require(safe.isFile)
                parts += Part(safe, safe.length())
            }
            val loss = checkedFile(directory, File(directory, "losses.csv"))
            val losses = if (loss.isFile && loss.length() <= 512) runCatching {
                loss
                    .readText()
                    .trim()
                    .split(',')
                    .map { it.toLong() }
                    .takeIf { it.size == 11 && it.all { n -> n >= 0 } }
            }.getOrNull() else null
            snapshotPins[id] = (snapshotPins[id] ?: 0) + 1
            return SnapshotFile(id, parts, File(directory, SEALED).isFile, losses) {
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
            throw error
        }
    }

    private fun writeMarker(
        target: File,
        contents: String
    ) {
        val temp = checkedFile(target.parentFile!!, File(target.parentFile, target.name + ".tmp"))
        try {
            FileOutputStream(temp, false).use {
                it.write(contents.toByteArray(Charsets.UTF_8))
                it.fd.sync()
            }
            check(temp.renameTo(target))
        } finally {
            temp.delete()
        }
    }

    private fun requireCurrentFormat() {
        val directories = sessions()
        val sessionIds = directories.map { it.name }.toSet()
        // Unrecognized physical archives must not disappear behind filtered file lists.
        check(root.listFiles().orEmpty().all {
            it.name in setOf("sessions", "normal", "faults", "export") ||
                it.isDirectory && it.listFiles()?.isEmpty() == true
        } && sessionsRoot.listFiles().orEmpty().all { it in directories }) { "UNSUPPORTED_ARCHIVE_FORMAT" }
        val faultArchives = faultDirectories()
        check(faultsRoot.listFiles().orEmpty().all { it in faultArchives }) { "UNSUPPORTED_ARCHIVE_FORMAT" }
        check((listOf(normalRoot) + faultArchives).all { archive ->
            archive.listFiles().orEmpty().all { file ->
                !file.name.endsWith(".jsonl") || isPart(file) && partSession(file) in sessionIds
            }
        } && (directories.isNotEmpty() || (listOf(normalRoot) + faultArchives).all {
            it.listFiles().orEmpty().isEmpty()
        })) { "UNSUPPORTED_ARCHIVE_FORMAT" }
        check(directories.all { directory ->
            val marker = checkedFile(directory, File(directory, FORMAT))
            if (marker.exists()) {
                marker.isFile && marker.length() <= 64 && marker.readText() == FORMAT_VERSION
            } else {
                // A crash before the initial format marker is published leaves no events.
                directory.listFiles()?.all { it.isFile && it.name == "$FORMAT.tmp" } == true &&
                    eventFiles(directory).isEmpty()
            }
        }) { "UNSUPPORTED_ARCHIVE_FORMAT" }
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
    private fun isPayloadPart(file: File) = partName(file).startsWith("evidence-")

    private fun normalPayloads(directory: File, event: ObservationEvent): List<File> =
        event.attachments.filter { it.availability == AttachmentAvailability.AVAILABLE }
            .map { attachmentFile(directory, event.eventId, it.attachmentId) }

    private fun payloadsForPart(file: File): List<File> {
        if (!isPayloadPart(file) || !file.isFile) return emptyList()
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

    // Ordinary rolling parts yield first; complete normal samples and fault archives are separate.
    private fun rollingVictims(
        exclude: Segment? = null,
        payloadOnly: Boolean = false
    ): List<Segment> = listOfNotNull(ordinary.filter {
        it !== exclude && !pinnedPart(it.file) && (!payloadOnly || isPayloadPart(it.file))
    }.minByOrNull { it.file.lastModified() })

    private fun retireRollingPart(segment: Segment, countHistory: Boolean = true): Boolean {
        if (!deletePart(segment.file)) return false
        ordinary.remove(segment)
        normalBytes -= segment.bytes
        recentFiles.entries.removeAll { it.value === segment }
        if (countHistory) normalHistoryRetired.incrementAndGet()
        pruneEmptySessions()
        return true
    }

    private fun makeNormalEvidenceRoom(incoming: Long): Boolean {
        if (incoming > NORMAL_BUDGET) return false
        while (normalBytes + incoming > NORMAL_BUDGET || rollingLogPartCount() >= MAX_NORMAL_PARTS) {
            val victims = rollingVictims(payloadOnly = true)
            if (victims.isEmpty() || !victims.all { retireRollingPart(it) }) return false
        }
        return makeRoom(incoming, newPart = true)
    }

    private fun rollingFiles() = normalRoot.listFiles().orEmpty().filter(::isPart)
    private fun rollingLogPartCount() = rollingFiles().size
    private fun faultDirectories() = faultsRoot.listFiles().orEmpty().filter {
        it.isDirectory && SESSION_ID.matches(it.name) &&
            runCatching { checkedFile(faultsRoot, it); true }.getOrDefault(false)
    }
    private fun faultFiles() = faultDirectories().flatMap { it.listFiles().orEmpty().filter(::isPart) }

    /** No lifecycle: a scene belongs to its actual source event, or itself if admission failed. */
    private fun faultDirectory(event: ObservationEvent): File {
        val id = if (event.eventType == "PAGE_FAULT_SCENE") event.correlation.parentEventId ?: event.eventId
            else event.eventId
        require(SESSION_ID.matches(id))
        val directory = checkedFile(faultsRoot, File(faultsRoot, id))
        // Capacity rejection can leave an empty output directory, never a new live fault state.
        if (!directory.exists()) pruneEmptyFaults()
        ensureDirectory(directory, faultsRoot)
        return directory
    }
    private fun eventFiles(directory: File) = (rollingFiles() + faultFiles()).filter { partSession(it) == directory.name }
    private fun pinnedPart(file: File) = (snapshotPins[partSession(file)] ?: 0) > 0

    /** Event-owned payloads are resolved only in the actual record's archive. */
    private fun findAttachmentFile(event: ObservationEvent, item: ObservationAttachment): File? {
        val directory = if (isIndependentRecord(event)) {
            val id = if (event.eventType == "PAGE_FAULT_SCENE")
                event.correlation.parentEventId ?: event.eventId else event.eventId
            require(SESSION_ID.matches(id))
            checkedFile(faultsRoot, File(faultsRoot, id))
        } else normalRoot
        return attachmentFile(directory, event.eventId, item.attachmentId).takeIf { it.isFile }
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

    @Synchronized private fun refreshUsage() {
        normalBytes = rollingFiles().filter { it.isFile }.sumOf { it.length() } +
            normalRoot.listFiles().orEmpty().filter { it.isFile && ATTACHMENT_FILE.matches(it.name) }.sumOf { it.length() }
        importantBytes = faultFiles().filter { it.isFile }.sumOf { it.length() }
        attachmentBytes = faultDirectories().sumOf { directory ->
            directory.listFiles().orEmpty().filter { it.isFile && it.name.startsWith("attachment-") && it.name.endsWith(".bin") }
                .sumOf { it.length() }
        }
        partCount = rollingLogPartCount() + faultFiles().size
        historyBytes = directoryBytes(normalRoot) +
            faultDirectories().sumOf(::directoryBytes) + sessions().sumOf(::directoryBytes)
    }

    private fun pruneEmptyFaults() {
        faultDirectories().filter { it.listFiles()?.isEmpty() == true }.forEach { it.delete() }
    }

    private fun pruneEmptySessions() {
        sessions().filter { it != current && !pinned(it) && eventFiles(it).isEmpty() }.forEach { directory ->
            val children = directory.listFiles().orEmpty()
            val bytes = children.sumOf { it.length() }
            if (children.all { it.isFile && it.name in setOf(FORMAT, OPEN, SEALED, "losses.csv") } &&
                children.all { it.delete() } && directory.delete()) historyBytes -= bytes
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
        private const val FORMAT_VERSION = "global-segments-v3\n"
        private const val OPEN = "session.open"
        private const val SEALED = "session.sealed"
        private const val SEGMENT_BYTES = 128L * 1024
        private const val NORMAL_BUDGET = 8L * 1024 * 1024
        private const val IMPORTANT_BUDGET = 16L * 1024 * 1024
        private const val HISTORY_BUDGET = 64L * 1024 * 1024
        private const val MARKER_RESERVE = 64L * 1024
        private const val MAX_NORMAL_PARTS = 192
        private const val MAX_FAULT_PARTS = 192
        internal const val MAX_ACTIVE_CYCLES = 64
        private const val MAX_PARTS = MAX_NORMAL_PARTS + MAX_FAULT_PARTS
        private val SESSION_ID = Regex("[a-f0-9-]{36}")
        private val ATTACHMENT_FILE = Regex("attachment-[a-f0-9]{64}\\.bin")
        private val FILE_NAME =
            Regex("(?:normal|important|evidence)-[0-9]{20}\\.jsonl|cycle-[a-f0-9]{64}-[0-9]{20}\\.jsonl|done-[0-9]{1,7}-[a-f0-9]{64}-[0-9]{20}\\.jsonl")
    }
}
