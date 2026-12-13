package com.freedom.ocr

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

sealed interface OcrPluginInstallAction {
    data class InstallerOpened(
        val packageName: String,
        val versionName: String
    ) : OcrPluginInstallAction

    data object UnknownSourcesPermissionRequired : OcrPluginInstallAction
}

data class DownloadedOcrPluginApk(
    val file: File,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
)

data class OcrPluginReleaseMetadata(
    val packageName: String,
    val pluginId: String,
    val title: String,
    val versionName: String,
    val versionCode: Long,
    val apkUrl: String,
    val sha256: String,
)

/**
 * Fixed Freedom OCR release installer. A verified APK remains in private storage only while
 * Android's package installer may still be reading it.
 */
class OcrPluginInstaller(
    context: Context,
    private val catalogUrl: String
) {
    private val appContext = context.applicationContext
    val catalogConfigured: Boolean get() = catalogUrl.isNotBlank()

    fun loadLatestReleases(): List<OcrPluginReleaseMetadata> {
        val url = catalogUrl.trim()
        if (url.isBlank()) return emptyList()
        require(url.startsWith("https://")) { "OCR 插件目录必须使用 HTTPS" }
        return parseOcrPluginReleaseMetadata(downloadText(url, MAX_CATALOG_BYTES))
    }

    /** Blocking network operation. Invoke from an IO/background thread. */
    fun downloadPluginApk(packageName: String): DownloadedOcrPluginApk {
        require(Build.VERSION.SDK_INT >= 26) { "OCR 插件要求 Android API 26 或更高版本" }
        require(packageName == FREEDOM_OCR_PACKAGE) { "仅允许安装已登记的 Freedom OCR 插件" }
        val release = loadLatestReleases().firstOrNull { it.packageName == packageName }
            ?: throw OcrPluginException("OCR 插件目录中没有找到：$packageName")
        require(release.versionName.matches(Regex("[A-Za-z0-9._+-]{1,64}"))) { "插件版本号格式不合法" }
        require(release.versionCode > 0L) { "插件发行版缺少有效 versionCode" }
        requireInstallableVersion(packageName, release.versionCode)
        require(release.apkUrl.startsWith("https://")) { "插件 APK 下载地址必须使用 HTTPS" }
        require(isValidOcrPluginSha256(release.sha256)) { "插件 APK SHA-256 格式不合法" }

        val directory = File(appContext.filesDir, "ocr-plugin-apks").apply { mkdirs() }
        check(directory.isDirectory) { "无法创建插件 APK 缓存目录" }
        removeExpiredApks(directory)
        val candidate = File.createTempFile("ocr-plugin-", ".apk", directory)
        try {
            downloadFile(release.apkUrl, candidate, MAX_PLUGIN_APK_BYTES)
            require(matchesOcrPluginSha256(sha256(candidate), release.sha256)) {
                "OCR 插件 APK SHA-256 校验失败，已拒绝安装"
            }
            val archiveInfo = packageInfoFromArchive(candidate)
            require(ocrPluginPackageNameMatches(packageName, archiveInfo.packageName)) { "下载的 APK 包名与插件目录不匹配" }
            require(ocrPluginVersionNameMatches(release.versionName, archiveInfo.versionName)) { "下载的 APK versionName 与插件目录不匹配" }
            val archiveVersionCode = if (Build.VERSION.SDK_INT >= 28) archiveInfo.longVersionCode else {
                @Suppress("DEPRECATION")
                archiveInfo.versionCode.toLong()
            }
            require(ocrPluginVersionCodeMatches(release.versionCode, archiveVersionCode)) { "下载的 APK versionCode 与插件目录不匹配" }
            require(sameOcrSignerSet(currentSignerDigests(hostSigningInfo()), currentSignerDigests(archiveInfo))) {
                "下载的 OCR 插件 APK 发布者签名与 Freedom 不匹配"
            }
            return DownloadedOcrPluginApk(candidate, packageName, release.versionName, release.versionCode)
        } catch (failure: Exception) {
            candidate.delete()
            throw failure
        }
    }

    /** Starts Android's package installer. Invoke from an Activity's main thread. */
    fun requestSystemInstall(
        activity: Activity,
        downloaded: DownloadedOcrPluginApk,
        requestCode: Int,
    ): OcrPluginInstallAction {
        require(Build.VERSION.SDK_INT >= 26) { "OCR 插件要求 Android API 26 或更高版本" }
        requireInstallableVersion(downloaded.packageName, downloaded.versionCode)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.packageManager.canRequestPackageInstalls()) {
            activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}")))
            return OcrPluginInstallAction.UnknownSourcesPermissionRequired
        }
        val uri = FileProvider.getUriForFile(
            activity,
            "${appContext.packageName}.ocr.plugin.fileprovider",
            downloaded.file,
        )
        activity.startActivityForResult(
            Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                setDataAndType(uri, APK_MIME_TYPE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra(Intent.EXTRA_RETURN_RESULT, true)
            },
            requestCode,
        )
        return OcrPluginInstallAction.InstallerOpened(downloaded.packageName, downloaded.versionName)
    }

    private fun requireInstallableVersion(
        packageName: String,
        versionCode: Long
    ) {
        require(isFreedomOcrPackage(packageName) && packageName != appContext.packageName) { "仅允许安装 Freedom OCR 专属插件" }
        val installed = readOcrPackageRevision(appContext, packageName)
        require(isOcrPluginVersionInstallable(installed?.versionCode, versionCode)) { "拒绝插件版本降级" }
        if (installed != null) require(hasTrustedOcrSignature(appContext, packageName)) {
            "已安装插件签名与 Freedom 不匹配，请在系统应用设置中处理旧安装"
        }
    }

    @Suppress("DEPRECATION")
    private fun signingFlags(): Int =
        if (Build.VERSION.SDK_INT >= 28) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else PackageManager.GET_SIGNATURES

    private fun hostSigningInfo(): PackageInfo =
        if (Build.VERSION.SDK_INT >= 33) {
            appContext.packageManager.getPackageInfo(
                appContext.packageName,
                PackageManager.PackageInfoFlags.of(signingFlags().toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            appContext.packageManager.getPackageInfo(appContext.packageName, signingFlags())
        }

    private fun packageInfoFromArchive(apkFile: File) =
        if (Build.VERSION.SDK_INT >= 33) {
            appContext.packageManager.getPackageArchiveInfo(
                apkFile.absolutePath,
                PackageManager.PackageInfoFlags.of(signingFlags().toLong()),
            ) ?: throw OcrPluginException("无法读取已下载的 OCR 插件 APK")
        } else {
            @Suppress("DEPRECATION")
            appContext.packageManager.getPackageArchiveInfo(apkFile.absolutePath, signingFlags())
                ?: throw OcrPluginException("无法读取已下载的 OCR 插件 APK")
        }

    @Suppress("DEPRECATION")
    private fun currentSignerDigests(info: PackageInfo): Set<String> {
        val signers = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
        return signers
            .orEmpty()
            .map { signature ->
                MessageDigest
                    .getInstance("SHA-256")
                    .digest(signature.toByteArray())
                    .joinToString("") { "%02x".format(it) }
            }.toSet()
    }

    private fun downloadText(
        rawUrl: String,
        maxBytes: Int
    ): String {
        val connection = openOcrReleaseConnection(rawUrl)
        try {
            val length = connection.contentLengthLong
            if (length > 0L) require(length <= maxBytes) { "OCR 插件目录文件过大" }
            return connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream(if (length in 1..maxBytes.toLong()) length.toInt() else 4096)
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var total = 0
                while (true) {
                    if (Thread.currentThread().isInterrupted) throw InterruptedIOException("OCR 插件下载已取消")
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= maxBytes) { "OCR 插件目录超过大小限制" }
                    output.write(buffer, 0, count)
                }
                require(total > 0) { "OCR 插件目录为空" }
                if (length > 0L) require(total.toLong() == length) { "OCR 插件目录下载不完整" }
                output.toString(Charsets.UTF_8.name())
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun downloadFile(
        rawUrl: String,
        destination: File,
        maxBytes: Long
    ) {
        val temporary = File(destination.parentFile, destination.name + ".part")
        temporary.delete()
        val connection = openOcrReleaseConnection(rawUrl)
        try {
            val length = connection.contentLengthLong
            require(isOcrPluginDownloadSizeAllowed(length, maxBytes)) { "OCR 插件 APK 大小异常" }
            connection.inputStream.use { input ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var total = 0L
                    while (true) {
                        if (Thread.currentThread().isInterrupted) throw InterruptedIOException("OCR 插件下载已取消")
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= maxBytes) { "OCR 插件 APK 超过允许大小" }
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                    require(total == length) { "OCR 插件 APK 下载不完整" }
                }
            }
            if (destination.exists()) check(destination.delete()) { "无法替换旧版 OCR 插件 APK" }
            check(temporary.renameTo(destination)) { "无法保存 OCR 插件 APK" }
        } catch (failure: Exception) {
            temporary.delete()
            throw failure
        } finally {
            connection.disconnect()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun removeExpiredApks(directory: File) {
        val expiry = System.currentTimeMillis() - APK_ORPHAN_MAX_AGE_MS
        directory.listFiles()?.filter { it.isFile && it.lastModified() < expiry }?.forEach { it.delete() }
    }

    companion object {
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        private const val MAX_CATALOG_BYTES = 256 * 1024
        private const val APK_ORPHAN_MAX_AGE_MS = 48L * 60L * 60L * 1000L
    }
}

private const val CONNECT_TIMEOUT_MS = 20_000
private const val READ_TIMEOUT_MS = 120_000
private const val MAX_REDIRECTS = 5

/** Return ownership only for an accepted response; all other exits close their own connection. */
internal fun openOcrReleaseConnection(
    rawUrl: String,
    connectionFor: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
): HttpURLConnection {
    var target = URL(rawUrl)
    repeat(MAX_REDIRECTS + 1) { redirectCount ->
        require(isTrustedOcrReleaseUrl(target.toString())) { "插件下载地址或重定向目标不是受信任的 HTTPS GitHub Releases 地址" }
        val connection = connectionFor(target)
        var accepted = false
        try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "Freedom-OCR-Plugin-Manager")
            connection.connect()
            val status = connection.responseCode
            if (status in 300..399) {
                val location = connection.getHeaderField("Location")
                require(redirectCount < MAX_REDIRECTS && !location.isNullOrBlank()) { "插件下载重定向次数过多" }
                target = URL(target, location)
            } else {
                require(status in 200..299) { "插件下载失败：HTTP $status" }
                accepted = true
                return connection
            }
        } finally {
            if (!accepted) connection.disconnect()
        }
    }
    throw OcrPluginException("插件下载重定向次数过多")
}

private const val FREEDOM_OCR_PLUGIN_ID = "freedom-paddle-ocr-pp-ocrv6-small"

internal fun parseOcrPluginReleaseMetadata(content: String): List<OcrPluginReleaseMetadata> {
    val root = JSONObject(content)
    require(root.optInt("schemaVersion", 0) == 1) { "不支持的 OCR 插件目录版本" }
    val array = root.optJSONArray("plugins") ?: JSONArray()
    return buildList<OcrPluginReleaseMetadata> {
        for (index in 0 until array.length()) {
            val obj = array.optJSONObject(index) ?: throw IllegalArgumentException("OCR 插件发行项格式无效")
            val packageName = obj.optString("packageName").trim()
            val pluginId = obj.optString("pluginId").trim()
            require(packageName == FREEDOM_OCR_PACKAGE && pluginId == FREEDOM_OCR_PLUGIN_ID) {
                "发行目录包含未登记的插件身份"
            }
            add(OcrPluginReleaseMetadata(
                packageName = packageName,
                pluginId = pluginId,
                title = "Freedom OCR",
                versionName = obj.optString("versionName").trim().also {
                    require(it.matches(Regex("[A-Za-z0-9._+-]{1,64}"))) { "插件版本号格式不合法" }
                },
                versionCode = obj.optLong("versionCode", 0L).also {
                    require(it > 0L) { "插件发行版缺少有效 versionCode" }
                },
                apkUrl = obj.optString("apkUrl").trim().also {
                    require(isTrustedOcrReleaseUrl(it)) { "插件 APK 下载地址不是受信任的 HTTPS GitHub Releases 地址" }
                },
                sha256 = obj.optString("sha256").trim().also {
                    require(isValidOcrPluginSha256(it)) { "插件 APK SHA-256 格式不合法" }
                },
            ))
        }
    }.also { require(it.size == 1) { "发行目录必须且只能声明一个已登记的 Freedom OCR 最新版本" } }
}

internal fun isTrustedOcrReleaseUrl(value: String): Boolean = runCatching {
    val url = URL(value)
    url.protocol.equals("https", ignoreCase = true) && url.host.lowercase() in setOf(
        "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com",
    )
}.getOrDefault(false)

/** Empty or partially matching signer sets do not establish a companion identity. */
internal fun sameOcrSignerSet(
    host: Set<String>,
    candidate: Set<String>
): Boolean = host.isNotEmpty() && host == candidate

internal fun ocrPluginPackageNameMatches(
    expected: String,
    actual: String?
): Boolean = expected == actual

internal fun ocrPluginVersionNameMatches(
    expected: String,
    actual: String?
): Boolean = expected == actual

internal fun ocrPluginVersionCodeMatches(
    expected: Long,
    actual: Long
): Boolean = expected > 0L && expected == actual

internal fun isValidOcrPluginSha256(value: String): Boolean = value.matches(Regex("[0-9a-fA-F]{64}"))

internal fun matchesOcrPluginSha256(
    actual: String,
    expected: String
): Boolean = isValidOcrPluginSha256(actual) && isValidOcrPluginSha256(expected) && actual.equals(expected, ignoreCase = true)

// The existing universal OCR APK is approximately 235 MB. Keep a finite limit above it.
internal const val MAX_PLUGIN_APK_BYTES = 300L * 1024L * 1024L

internal fun isOcrPluginDownloadSizeAllowed(
    length: Long,
    limit: Long = MAX_PLUGIN_APK_BYTES
): Boolean = length > 0L && length <= limit

internal fun isOcrPluginVersionInstallable(
    installedVersion: Long?,
    releaseVersion: Long
): Boolean = releaseVersion > 0L && (installedVersion == null || releaseVersion >= installedVersion)

internal fun canManageOcrUninstall(
    packageName: String,
    hostPackage: String,
    installed: Boolean,
    trusted: Boolean,
): Boolean = isFreedomOcrPackage(packageName) && packageName != hostPackage && installed && trusted
