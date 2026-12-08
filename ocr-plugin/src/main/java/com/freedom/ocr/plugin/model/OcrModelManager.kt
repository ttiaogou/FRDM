package com.freedom.ocr.plugin.model

import android.content.Context
import android.os.SystemClock
import com.freedom.ocr.plugin.runtime.OcrPluginDiagnosticRelay as Log
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest

/** The signed plugin APK is the only model source. Private files are extracted, never downloaded. */
internal class OcrModelManager(
    context: Context
) {
    private val appContext = context.applicationContext
    private val modelDirectory = File(appContext.noBackupFilesDir, "ocr/models/$MODEL_ID")
    private var validated: ModelFiles? = null

    data class ModelFiles(
        val modelId: String,
        val version: String,
        val detectionModel: File,
        val recognitionModel: File,
        val recognitionConfig: File,
    )

    @Synchronized
    fun ensureInstalled(): ModelFiles {
        val startedAt = SystemClock.elapsedRealtime()
        logModel("MODEL_PREPARE_START", "modelId=$MODEL_ID")
        try {
            validated?.let {
                logModel("MODEL_VALIDATION_CACHE_HIT", "modelId=$MODEL_ID;version=${it.version}")
                return it
            }
            // Never consult the retired on-disk remote catalog or selected-model preferences.
            val catalog = appContext.assets
                .open("ocr-model-catalog.json")
                .bufferedReader()
                .use { JSONObject(it.readText()) }
            require(catalog.getInt("schemaVersion") == 1) { "不支持的内置 OCR 模型清单格式" }
            val models = catalog.getJSONArray("models")
            require(models.length() == 1) { "OCR 插件必须内置且仅内置一个模型" }
            val model = models.getJSONObject(0)
            require(
                model.getString("modelId") == MODEL_ID &&
                    model.getString("engineId") == "paddle-onnx" &&
                    model.getInt("engineApiVersion") == 1
            ) {
                "内置 OCR 模型与当前引擎不兼容"
            }
            val version = model.getString("version")
            require(version.isNotBlank() && version.length <= 80) { "OCR 模型版本号不合法" }
            val sizes = model.getJSONArray("minimumSizes")
            require(sizes.length() == 3) { "OCR 模型文件大小配置必须包含三项" }
            val hashes = model.getJSONObject("sha256")
            val specs = listOf("det/inference.onnx", "rec/inference.onnx", "rec/inference.yml")
                .mapIndexed { index, path ->
                    BundledModelFile(path, sizes.getLong(index), hashes.getString(listOf("det", "rec", "recConfig")[index]))
                }
            logModel("MODEL_VALIDATE_START", "modelId=$MODEL_ID;version=$version")
            val prepared = prepareBundledModel(modelDirectory, specs) { path ->
                appContext.assets.open("models/$MODEL_ID/$path")
            }
            if (prepared) logModel("MODEL_INSTALL_SUCCESS", "source=apk_assets;modelId=$MODEL_ID;version=$version")
            logModel("MODEL_VALIDATE_END", "modelId=$MODEL_ID;valid=true;extracted=$prepared")
            return ModelFiles(
                MODEL_ID, version,
                File(modelDirectory, specs[0].path), File(modelDirectory, specs[1].path),
                File(modelDirectory, specs[2].path)
            ).also {
                validated = it
                logModel("MODEL_PREPARE_SUCCESS", "modelId=$MODEL_ID;version=$version;durationMs=${SystemClock.elapsedRealtime() - startedAt}")
            }
        } catch (failure: Throwable) {
            Log
                .e(LOG_TAG, "OCR_MODEL_STAGE stage=MODEL_PREPARE_FAILED;modelId=$MODEL_ID;durationMs=${SystemClock.elapsedRealtime() - startedAt};type=${failure.javaClass.simpleName};message=${failure.message}", failure)
            throw failure
        }
    }

    private fun logModel(
        stage: String,
        details: String
    ) = Log.i(LOG_TAG, "OCR_MODEL_STAGE stage=$stage;pid=${android.os.Process.myPid()};thread=${Thread.currentThread().name};$details")

    companion object {
        private const val LOG_TAG = "FreedomOcrModel"
        const val MODEL_ID = "ppocrv6_small"
    }
}

private const val MAX_MODEL_FILE_BYTES = 100L * 1024L * 1024L

internal data class BundledModelFile(
    val path: String,
    val minimumBytes: Long,
    val sha256: String
) {
    init {
        require(minimumBytes in 1L..MAX_MODEL_FILE_BYTES && sha256.matches(Regex("[0-9a-fA-F]{64}"))) {
            "内置 OCR 模型校验配置不合法"
        }
    }

    fun matches(root: File): Boolean {
        val file = File(root, path)
        if (!file.isFile || file.length() !in minimumBytes..MAX_MODEL_FILE_BYTES) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }.equals(sha256, ignoreCase = true)
    }
}

/** Validate the complete model set before publishing it; a failed update leaves the old set intact.
 * Returns true when extracted, false when the existing pinned files are already valid.
 * The caller owns serialization and the process-local successful validation cache.
 */
internal fun prepareBundledModel(
    destination: File,
    specs: List<BundledModelFile>,
    openAsset: (String) -> InputStream,
): Boolean {
    val parent = requireNotNull(destination.parentFile)
    val staging = File(parent, "${destination.name}.staging")
    val backup = File(parent, "${destination.name}.previous")
    parent.mkdirs()
    check(parent.isDirectory) { "无法创建 OCR 模型目录" }
    if (!destination.exists() && backup.exists()) {
        check(backup.renameTo(destination)) { "无法恢复上次完整 OCR 模型" }
    }
    check(staging.deleteRecursively()) { "无法清理旧 OCR 模型暂存目录" }
    if (specs.all { it.matches(destination) }) {
        check(backup.deleteRecursively()) { "无法清理旧 OCR 模型备份" }
        return false
    }

    try {
        for (spec in specs) {
            val file = File(staging, spec.path)
            file.parentFile?.mkdirs()
            openAsset(spec.path).use { input ->
                FileOutputStream(file).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        check(total <= MAX_MODEL_FILE_BYTES) { "内置模型文件超过允许大小" }
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            }
            check(spec.matches(staging)) { "内置 OCR 模型文件校验失败：${spec.path}" }
        }
        check(backup.deleteRecursively()) { "无法清理旧 OCR 模型备份" }
        if (destination.exists()) {
            check(destination.renameTo(backup)) { "无法备份当前 OCR 模型" }
        }
        check(staging.renameTo(destination)) { "无法启用内置 OCR 模型" }
        check(backup.deleteRecursively()) { "无法清理旧 OCR 模型备份" }
        return true
    } catch (failure: Throwable) {
        if (!destination.exists() && backup.exists() && !backup.renameTo(destination)) {
            failure.addSuppressed(IllegalStateException("无法恢复上次 OCR 模型；保留备份供下次恢复"))
        }
        throw failure
    } finally {
        staging.deleteRecursively()
    }
}
