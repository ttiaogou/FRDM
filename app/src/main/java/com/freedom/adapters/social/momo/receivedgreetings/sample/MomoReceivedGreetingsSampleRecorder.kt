package com.freedom.adapters.social.momo.receivedgreetings.sample

import com.freedom.adapters.social.momo.receivedgreetings.MomoSayHiPageInspection
import com.freedom.adapters.social.momo.shared.profile.MomoPlatformIdentityStatus
import com.freedom.adapters.social.momo.shared.sample.MomoSampleRunScope
import com.freedom.adapters.social.momo.shared.sample.MomoSampleStorePort
import com.freedom.features.conversation.domain.contact.ContactRowIdentity
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** Owns the received-greetings-only local sample counters, signatures, and records. */
internal class MomoReceivedGreetingsSampleRecorder(
    private val sampleStore: MomoSampleStorePort
) {
    private companion object { const val MAX_SAMPLES = 100 }

    private var sampleCount = 0
    private val signatures = mutableSetOf<String>()

    init {
        sampleStore.registerRunScopedRecorder(::resetForNewRun, ::sampleCountForArchive)
    }

    private fun resetForNewRun() {
        sampleCount = 0
        signatures.clear()
    }

    private fun sampleCountForArchive(): Int = sampleCount

    fun persistIdentityResult(
        rowKeyHash: String,
        displayName: String?,
        status: MomoPlatformIdentityStatus,
        candidateCount: Int,
        source: String,
        identity: ContactRowIdentity?
    ): Boolean = sampleStore.withActiveRun { scope ->
        if (!scope.acceptingRecords || rowKeyHash.isBlank()) return@withActiveRun false
        val directory = scope.directory ?: return@withActiveRun false
        val file = File(directory, "sayhi_identities.jsonl")
        val record = JSONObject()
            .put("capturedAtEpochMs", System.currentTimeMillis())
            .put("rowKeyHash", rowKeyHash)
            .put("displayName", displayName ?: JSONObject.NULL)
            .put("identityStatus", status.name)
            .put("candidateCount", candidateCount)
            .put("source", source)
            .put("contactId", identity?.contactId ?: JSONObject.NULL)
            .put("identityConfidence", identity?.confidence?.name ?: JSONObject.NULL)
        runCatching {
            check(file.exists() || file.createNewFile()) { "无法创建收到招呼身份样本文件" }
            java.io.RandomAccessFile(file, "rw").use { output ->
                output.seek(output.length())
                output.write((record.toString() + "\n").toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            true
        }.getOrDefault(false)
    }

    fun persistInspection(inspection: MomoSayHiPageInspection): Boolean =
        sampleStore.withActiveRun { scope -> persistInspection(scope, inspection) }

    private fun persistInspection(scope: MomoSampleRunScope, inspection: MomoSayHiPageInspection): Boolean {
        if (!scope.acceptingRecords || inspection.kind == com.freedom.adapters.social.momo.MomoSayHiPageKind.UNKNOWN) return false
        val directory = scope.directory ?: return false
        if (sampleCount >= MAX_SAMPLES) return false

        val sample = MomoReceivedGreetingsSampleMapper.sayHiInspectionJson(inspection)
        val signature = MessageDigest.getInstance("SHA-256")
            .digest(sample.toString().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        if (signature in signatures) return false

        val record = JSONObject(sample.toString())
            .put("capturedAtEpochMs", System.currentTimeMillis())
            .put("sampleIndex", sampleCount + 1)
            .put("contentSignature", signature)
        val file = File(directory, "sayhi_pages.jsonl")
        val originalLength = file.takeIf(File::isFile)?.length() ?: 0L
        return runCatching {
            check(file.exists() || file.createNewFile()) { "无法创建 SayHi 样本文件" }
            java.io.RandomAccessFile(file, "rw").use { output ->
                output.seek(output.length())
                output.write((record.toString() + "\n").toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            signatures += signature
            sampleCount++
            true
        }.getOrElse {
            runCatching { java.io.RandomAccessFile(file, "rw").use { it.setLength(originalLength) } }
            scope.onArchiveWriteFailure()
            false
        }
    }
}
