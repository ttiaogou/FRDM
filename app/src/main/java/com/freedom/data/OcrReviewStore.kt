package com.freedom.data

import android.content.Context
import android.os.Environment
import org.json.JSONObject
import com.freedom.application.ports.OcrReviewRepository
import com.freedom.application.ports.OcrReviewEntry
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.UUID

/**
 * Local, app-private evidence store for manual OCR review. Each OCR batch keeps one source
 * screenshot and one original/annotated crop plus its recognized text for every attempted row.
 */
class OcrReviewStore internal constructor(
    private val rootDirectory: File,
    private val maxStoreBytes: Long = MAX_STORE_BYTES,
    private val maxStoreNodes: Int = MAX_STORE_NODES,
    private val onDiagnostic: (String) -> Unit = {}
) : OcrReviewRepository {
    constructor(context: Context) : this(
        File(context.applicationContext.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
            ?: context.applicationContext.filesDir, "FreedomOcrReview"),
        onDiagnostic = { message ->
            kotlin.runCatching { RunDiagnosticsManager.get(context.applicationContext).recordLog(message) }
        }
    )

    init {
        require(maxStoreBytes > 0 && maxStoreNodes > 0)
    }

    @Synchronized
    override fun beginBatch(sourceScreenshotPng: ByteArray, captureDescription: String): String? {
        val batchId = "ocr_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"
        val directory = File(rootDirectory, batchId)
        val metadata = runCatching {
            JSONObject().put("batchId", batchId)
                .put("capturedAtEpochMs", System.currentTimeMillis())
                .put("captureDescription", captureDescription)
                .toString().toByteArray(Charsets.UTF_8)
        }.getOrNull() ?: return null
        if (!admitWrite("BATCH", sourceScreenshotPng.size.toLong() + metadata.size, 5)) return null
        var created = false
        return runCatching {
            Files.createDirectories(rootDirectory.toPath())
            Files.createDirectory(directory.toPath())
            created = true
            check(savePng(File(directory, SOURCE_IMAGE_FILE), sourceScreenshotPng)) { "无法保存 OCR 原始截图" }
            check(savePng(File(directory, BATCH_METADATA_FILE), metadata)) { "无法保存 OCR 批次记录" }
            batchId
        }.getOrElse {
            if (created) runCatching { directory.deleteRecursively() }
            null
        }
    }

    @Synchronized
    override fun saveEntry(
        batchId: String,
        rowIndex: Int,
        originalCropPng: ByteArray?,
        annotatedCropPng: ByteArray?,
        recognizedText: String,
        confidence: Float?,
        lineCount: Int,
        failureReason: String?
    ): Boolean {
        if (!isSafeId(batchId) || rowIndex < 0) return false
        val batchDirectory = File(rootDirectory, batchId)
        if (!batchDirectory.isDirectory || !File(batchDirectory, SOURCE_IMAGE_FILE).isFile) return false
        val entryId = "row_%03d".format(rowIndex)
        val entryDirectory = File(File(batchDirectory, ENTRIES_DIRECTORY), entryId)
        // One row belongs to one batch. Do not delete or overwrite an existing
        // reviewed row on an unsuccessful duplicate capture.
        if (entryDirectory.exists()) return false
        val record = runCatching {
            JSONObject()
                .put("batchId", batchId)
                .put("entryId", entryId)
                .put("capturedAtEpochMs", System.currentTimeMillis())
                .put("rowIndex", rowIndex)
                .put("recognizedText", recognizedText)
                .put("confidence", confidence ?: JSONObject.NULL)
                .put("lineCount", lineCount)
                .put("failureReason", failureReason ?: JSONObject.NULL)
                .put("reviewStatus", OcrReviewRepository.REVIEW_PENDING)
                .put("correctedText", "")
                .put("originalCropSaved", false)
                .put("annotatedImageSaved", false)
        }.getOrNull() ?: return false
        val proposedBytes = (originalCropPng?.size ?: 0).toLong() +
            (annotatedCropPng?.size ?: 0).toLong() + record.toString().toByteArray(Charsets.UTF_8).size
        if (!admitWrite("ENTRY", proposedBytes, 6)) return false
        var created = false
        return runCatching {
            Files.createDirectories(entryDirectory.parentFile!!.toPath())
            Files.createDirectory(entryDirectory.toPath())
            created = true
            val originalFile = originalCropPng?.let { bytes ->
                File(entryDirectory, ORIGINAL_CROP_FILE).takeIf { savePng(it, bytes) }
            }
            val annotatedFile = annotatedCropPng?.let { bytes ->
                File(entryDirectory, ANNOTATED_IMAGE_FILE).takeIf { savePng(it, bytes) }
            }
            record.put("originalCropSaved", originalFile != null)
                .put("annotatedImageSaved", annotatedFile != null)
            check(savePng(File(entryDirectory, ENTRY_METADATA_FILE),
                record.toString().toByteArray(Charsets.UTF_8))) { "无法保存 OCR 样本记录" }
            true
        }.getOrElse {
            if (created) runCatching { entryDirectory.deleteRecursively() }
            false
        }
    }

    @Synchronized
    override fun listEntries(): List<OcrReviewEntry> {
        if (!rootDirectory.isDirectory) return emptyList()
        return rootDirectory.listFiles().orEmpty()
            .filter { it.isDirectory && isSafeId(it.name) }
            .flatMap { batchDirectory ->
                val source = File(batchDirectory, SOURCE_IMAGE_FILE)
                val entriesDirectory = File(batchDirectory, ENTRIES_DIRECTORY)
                val batchEntries = entriesDirectory.listFiles().orEmpty().mapNotNull { entryDirectory ->
                    if (!entryDirectory.isDirectory || !isSafeId(entryDirectory.name)) return@mapNotNull null
                    runCatching {
                        val json = JSONObject(File(entryDirectory, ENTRY_METADATA_FILE).readText(Charsets.UTF_8))
                        OcrReviewEntry(
                            batchId = batchDirectory.name,
                            entryId = json.optString("entryId", entryDirectory.name),
                            capturedAtEpochMs = json.optLong("capturedAtEpochMs", 0L),
                            rowIndex = json.optInt("rowIndex", -1),
                            recognizedText = json.optString("recognizedText"),
                            confidence = if (json.has("confidence") && !json.isNull("confidence")) {
                                json.optDouble("confidence").toFloat().takeIf { it.isFinite() }
                            } else null,
                            lineCount = json.optInt("lineCount", 0),
                            failureReason = json.optString("failureReason").takeIf { it.isNotBlank() && it != "null" },
                            reviewStatus = json.optString("reviewStatus", OcrReviewRepository.REVIEW_PENDING),
                            correctedText = json.optString("correctedText"),
                            sourceImagePath = source.absolutePath,
                            originalCropPath = File(entryDirectory, ORIGINAL_CROP_FILE)
                                .takeIf { it.isFile }?.absolutePath,
                            annotatedImagePath = File(entryDirectory, ANNOTATED_IMAGE_FILE)
                                .takeIf { it.isFile }?.absolutePath
                        ).takeIf { source.isFile && it.rowIndex >= 0 && it.entryId == entryDirectory.name }
                    }.getOrNull()
                }
                batchEntries
            }
            .sortedByDescending { it.capturedAtEpochMs }
    }

    @Synchronized
    override fun markReviewed(batchId: String, entryId: String, status: String, correctedText: String): Boolean {
        if (!isSafeId(batchId) || !isSafeId(entryId) || status !in REVIEW_STATUSES) return false
        val metadata = File(File(File(rootDirectory, batchId), ENTRIES_DIRECTORY), "$entryId/$ENTRY_METADATA_FILE")
        if (!metadata.isFile) return false
        return runCatching {
            val json = JSONObject(metadata.readText(Charsets.UTF_8))
            json.put("reviewStatus", status)
                .put("correctedText", correctedText.take(MAX_CORRECTED_TEXT_LENGTH))
                .put("reviewedAtEpochMs", System.currentTimeMillis())
            val bytes = json.toString().toByteArray(Charsets.UTF_8)
            // Account for the temporary replacement as well as the existing file.
            admitWrite("REVIEW_UPDATE", bytes.size.toLong(), 1) && savePng(metadata, bytes)
        }.getOrDefault(false)
    }

    @Synchronized
    override fun deleteEntry(batchId: String, entryId: String): Boolean {
        if (!isSafeId(batchId) || !isSafeId(entryId)) return false
        val batchDirectory = File(rootDirectory, batchId)
        val entryDirectory = File(File(batchDirectory, ENTRIES_DIRECTORY), entryId)
        if (!entryDirectory.exists()) return false
        val deleted = runCatching { entryDirectory.deleteRecursively() }.getOrDefault(false)
        if (!deleted || entryDirectory.exists()) return false
        val remainingEntries = File(batchDirectory, ENTRIES_DIRECTORY).listFiles().orEmpty()
        if (remainingEntries.none { it.isDirectory }) {
            val batchDeleted = runCatching { batchDirectory.deleteRecursively() }.getOrDefault(false)
            return batchDeleted && !batchDirectory.exists()
        }
        return true
    }

    @Synchronized
    override fun deleteAll(): Boolean {
        if (!rootDirectory.exists()) return true
        val children = rootDirectory.listFiles() ?: return false
        val outcomes = children.map { child ->
            runCatching { child.deleteRecursively() }.getOrDefault(false)
        }
        return outcomes.all { it } && rootDirectory.listFiles().orEmpty().isEmpty()
    }

    private fun savePng(file: File, bytes: ByteArray): Boolean = runCatching {
        val temporary = Files.createTempFile(file.parentFile!!.toPath(), file.name + ".", ".tmp")
        try {
            FileOutputStream(temporary.toFile()).use { output ->
                output.write(bytes)
                output.flush()
                output.fd.sync()
            }
            Files.move(temporary, file.toPath(),
                StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            true
        } finally {
            Files.deleteIfExists(temporary)
        }
    }.getOrDefault(false)

    /**
     * Bounded streaming inventory; never follow symlinks or treat an unreadable
     * directory as empty. Keep existing evidence even when an old installation is
     * already over budget; explicit deletion via the existing UI frees capacity.
     */
    private fun admitWrite(stage: String, additionalBytes: Long, additionalNodes: Int): Boolean {
        val allowed = runCatching {
            if (additionalBytes < 0 || additionalBytes > maxStoreBytes ||
                additionalNodes > maxStoreNodes) return@runCatching false
            val root = rootDirectory.toPath()
            if (Files.notExists(root, LinkOption.NOFOLLOW_LINKS)) return@runCatching true
            var bytes = additionalBytes
            var nodes = additionalNodes
            Files.walk(root).use { paths ->
                val iterator = paths.iterator()
                while (iterator.hasNext()) {
                    if (++nodes > maxStoreNodes) return@runCatching false
                    val attributes = Files.readAttributes(iterator.next(), BasicFileAttributes::class.java,
                        LinkOption.NOFOLLOW_LINKS)
                    if (!attributes.isDirectory && !attributes.isRegularFile) return@runCatching false
                    if (attributes.isRegularFile) {
                        if (attributes.size() > maxStoreBytes - bytes) return@runCatching false
                        bytes += attributes.size()
                    }
                }
            }
            true
        }.getOrDefault(false)
        if (!allowed) runCatching { onDiagnostic("OCR_REVIEW_CAPACITY_REJECTED stage=$stage;reason=QUOTA_OR_INVENTORY_UNAVAILABLE;existingEvidencePreserved=true") }
        return allowed
    }

    private fun isSafeId(value: String): Boolean =
        value.isNotBlank() && value.length <= 96 && value.matches(Regex("[A-Za-z0-9_-]+"))

    companion object {
        private val REVIEW_STATUSES = setOf(
            OcrReviewRepository.REVIEW_PENDING, OcrReviewRepository.REVIEW_CORRECT,
            OcrReviewRepository.REVIEW_INCORRECT, OcrReviewRepository.REVIEW_UNSURE
        )
        private const val SOURCE_IMAGE_FILE = "source_screenshot.png"
        private const val ENTRIES_DIRECTORY = "entries"
        private const val ORIGINAL_CROP_FILE = "ocr_original_crop.png"
        private const val ANNOTATED_IMAGE_FILE = "ocr_annotated.png"
        private const val ENTRY_METADATA_FILE = "entry.json"
        private const val BATCH_METADATA_FILE = "batch.json"
        // Independent manual-review evidence budget, not the incident archive budget.
        private const val MAX_STORE_BYTES = 256L * 1024 * 1024
        private const val MAX_STORE_NODES = 8_192
        private const val MAX_CORRECTED_TEXT_LENGTH = 4_000
    }
}
