package com.freedom.ocr

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.BadParcelableException
import android.os.Build
import android.os.DeadObjectException
import android.os.IBinder
import android.os.Looper
import android.os.RemoteException
import android.os.SystemClock
import com.freedom.ocr.api.common.PluginCapabilityKeys
import com.freedom.ocr.api.common.PluginInfo
import com.freedom.ocr.api.IOcrPlugin
import com.freedom.ocr.api.OcrPluginContract
import com.freedom.ocr.api.PaddleOcrPluginCapabilityKeys
import com.freedom.ocr.settings.OcrPluginSettingsStore
import java.io.Closeable
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

internal const val FREEDOM_OCR_PACKAGE = "com.freedom.ocr.plugin"
private const val FREEDOM_OCR_SERVICE = "$FREEDOM_OCR_PACKAGE.OcrPluginService"

internal fun isFreedomOcrPackage(packageName: String): Boolean = packageName == FREEDOM_OCR_PACKAGE

internal fun isFreedomOcrService(
    packageName: String,
    serviceName: String
): Boolean = isFreedomOcrPackage(packageName) && serviceName == FREEDOM_OCR_SERVICE

private val NEXT_REGISTRATION_GENERATION = AtomicLong(0L)

/** Installed OCR service discovered through the Freedom v1 action/category contract. */
data class InstalledOcrPlugin(
    val serviceInfo: ServiceInfo,
    val info: PluginInfo,
    val enabled: Boolean,
) {
    val packageName: String get() = serviceInfo.packageName
    val versionName: String get() = info.versionName
}

data class OcrPluginDiscoveryReport(
    val plugins: List<InstalledOcrPlugin>,
    val attempts: Int,
    val serviceCandidateCount: Int,
    val eligibleServiceCount: Int,
    val queryCompleted: Boolean,
    val failures: List<String>,
    val failureKind: OcrPluginFailureKind? = null,
) {
    fun diagnosticMessage(): String =
        when {
            plugins.any { it.enabled } -> "已验证 ${plugins.count { it.enabled }} 个已启用 OCR 插件服务（扫描 ${attempts} 次）"
            plugins.isNotEmpty() -> "已发现 ${plugins.size} 个 OCR 插件服务，但在 Freedom 插件设置中均处于禁用状态"
            failureKind == OcrPluginFailureKind.PLUGIN_NOT_INSTALLED -> "未安装 OCR 插件 APK"
            failureKind == OcrPluginFailureKind.PLUGIN_DISABLED -> "已安装 OCR 插件，但插件或服务处于禁用状态"
            failureKind == OcrPluginFailureKind.UNSUPPORTED_PLATFORM -> "OCR 插件要求 Android API 26 或更高版本"
            failureKind == OcrPluginFailureKind.PERMISSION_DENIED -> "OCR 插件绑定权限不匹配或未授予"
            failureKind == OcrPluginFailureKind.PROTOCOL_INCOMPATIBLE -> "OCR 插件通信协议或主程序版本不兼容"
            failureKind == OcrPluginFailureKind.SERVICE_NOT_DISCOVERED -> "OCR 插件 APK 已安装，但系统未发现已注册的 OCR 服务"
            failureKind == OcrPluginFailureKind.BIND_REJECTED -> "OCR 服务绑定被拒绝，未完成 Binder 与协议核验"
            failureKind == OcrPluginFailureKind.BIND_TIMEOUT -> "OCR 服务绑定等待超时，未完成 Binder 与协议核验"
            failureKind == OcrPluginFailureKind.BINDER_DIED -> "OCR Binder 已失效，连接核验未完成"
            failureKind == OcrPluginFailureKind.SERVICE_DISCONNECTED -> "OCR 服务连接已断开"
            failureKind == OcrPluginFailureKind.REMOTE_CALL_FAILED -> "OCR 服务远程调用失败，核验未完成"
            !queryCompleted -> "OCR 服务查询未完成：${failures.firstOrNull() ?: "未知查询错误"}"
            serviceCandidateCount == 0 -> "系统暂未发现已注册的 OCR 服务；这不等同于确认 APK 未安装"
            else -> "发现 $serviceCandidateCount 个 OCR 服务候选，但连接或元数据验证未成功：${failures.firstOrNull() ?: "未知错误"}"
        }
}

internal enum class OcrPluginHostStage {
    DISCOVERY_STARTED,
    CANDIDATES_FOUND,
    BIND_STARTED,
    BIND_REJECTED,
    BIND_CONNECTED,
    PLUGIN_INFO_VERIFIED,
    WAKE_RESULT,
}

internal data class OcrPluginHostEvent(
    val stage: OcrPluginHostStage,
    val attempt: Int,
    val packageName: String? = null,
    val componentName: String? = null,
    val detail: String = "",
)

/**
 * Freedom v1 host for the independently installed OCR plugin. Implementation is adapted from
 * the credited AutoJs6 source; the Binder descriptor is the renamed Freedom protocol.
 *
 * The host queries the public OCR action/category, binds explicitly to the resolved component,
 * verifies PluginInfo on the live Binder connection and transfers ownership of that connection
 * to OcrManager. A preflight and the first real OCR request must share the same OcrManager instance.
 */
internal class OcrPluginHost(
    context: Context,
    private val hostVersionCode: Long
) {
    private val appContext = context.applicationContext
    private val settings = OcrPluginSettingsStore(appContext)

    internal fun isTrustedPackage(packageName: String): Boolean =
        isFreedomOcrPackage(packageName) && hasTrustedOcrSignature(appContext, packageName)

    internal fun canUninstall(packageName: String): Boolean =
        canManageOcrUninstall(
            packageName, appContext.packageName,
            installedVersionCode(packageName) != null, isTrustedPackage(packageName)
        )

    fun discoverInstalled(): List<InstalledOcrPlugin> = discoverInstalledWithDiagnostics().plugins

    fun discoverInstalledWithDiagnostics(
        maxAttempts: Int = DEFAULT_DISCOVERY_ATTEMPTS,
        allowActivityWake: () -> Boolean = { false },
        onDiagnostic: (String) -> Unit = {},
    ): OcrPluginDiscoveryReport = probePlugin(false, maxAttempts, allowActivityWake, {}, onDiagnostic).first

    fun setEnabled(
        packageName: String,
        enabled: Boolean
    ) {
        require(isFreedomOcrPackage(packageName)) { "不支持的 OCR 插件包" }
        settings.setEnabled(packageName, enabled)
    }

    fun isEnabled(packageName: String): Boolean = isFreedomOcrPackage(packageName) && settings.isEnabled(packageName)

    /** Recognition retains the verified connection; management reads metadata and releases it. */
    internal fun bindPlugin(
        allowActivityWake: () -> Boolean = { false },
        onEvent: (OcrPluginHostEvent) -> Unit = {},
        onDiagnostic: (String) -> Unit = {},
        deadlineElapsedMs: Long = SystemClock.elapsedRealtime() + OcrPluginContract.MAX_HOST_REQUEST_BUDGET_MS,
        checkCurrent: () -> Unit = {},
    ): BoundOcrPlugin {
        val (report, bound) = probePlugin(true, BIND_ATTEMPTS, allowActivityWake, onEvent, onDiagnostic,
            deadlineElapsedMs, checkCurrent)
        return bound ?: throw OcrPluginUnavailableException(
            (listOf(report.diagnosticMessage()) + report.failures.take(6)).joinToString("；"),
            failureKind = report.failureKind ?: OcrPluginFailureKind.UNKNOWN,
        )
    }

    /** One discovery/admission path for the fixed Freedom service. */
    private fun probePlugin(
        retainConnection: Boolean,
        maxAttempts: Int,
        allowActivityWake: () -> Boolean,
        onEvent: (OcrPluginHostEvent) -> Unit,
        onDiagnostic: (String) -> Unit,
        deadlineElapsedMs: Long = SystemClock.elapsedRealtime() + OcrPluginContract.MAX_HOST_REQUEST_BUDGET_MS,
        checkCurrent: () -> Unit = {},
    ): Pair<OcrPluginDiscoveryReport, BoundOcrPlugin?> {
        require(maxAttempts in 1..5)
        if (ocrHostPlatformFailure(Build.VERSION.SDK_INT) != null) {
            return OcrPluginDiscoveryReport(
                emptyList(), 0, 0, 0, false,
                listOf("OCR 插件要求 Android API 26 或更高版本"),
                OcrPluginFailureKind.UNSUPPORTED_PLATFORM
            ) to null
        }
        val failures = LinkedHashSet<String>()
        var attempts = 0
        var candidates = 0
        var eligible = 0
        var queryCompleted = false
        var failureKind = OcrPluginFailureKind.UNKNOWN
        var wakeAttempted = false

        fun report(plugin: InstalledOcrPlugin? = null) =
            OcrPluginDiscoveryReport(
                listOfNotNull(plugin), attempts, candidates, eligible, queryCompleted,
                failures.toList(), if (plugin == null) failureKind else null,
            )

        fun requireCurrent() {
            checkCurrent()
            if (SystemClock.elapsedRealtime() >= deadlineElapsedMs) {
                throw OcrPluginException("OCR 连接请求期限已到", failureKind = OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT)
            }
        }

        for (attempt in 1..maxAttempts) {
            requireCurrent()
            attempts = attempt
            // Tag each existing callback at its source, including asynchronous Binder callbacks.
            val diagnostic: (String) -> Unit = { message ->
                onDiagnostic(message.substringBefore(' ') + " attempt=$attempt;" + message.substringAfter(' ', ""))
            }
            onEvent(OcrPluginHostEvent(OcrPluginHostStage.DISCOVERY_STARTED, attempt))
            var binding: OcrPluginBinding? = null
            var component: String? = null
            try {
                val candidate = queryOcrService()
                queryCompleted = true
                if (candidate != null) candidates = 1
                onEvent(
                    OcrPluginHostEvent(
                        OcrPluginHostStage.CANDIDATES_FOUND, attempt,
                        detail = "candidateCount=${if (candidate == null) 0 else 1}"
                    )
                )
                diagnostic("OCR_DISCOVERY candidates=${if (candidate == null) 0 else 1}")
                val service = candidate?.let { refreshServiceInfo(it, diagnostic) }
                    ?: throw OcrPluginException(
                        "未发现 Freedom OCR 服务",
                        failureKind =
                            if (installedVersionCode(FREEDOM_OCR_PACKAGE) == null) OcrPluginFailureKind.PLUGIN_NOT_INSTALLED
                            else OcrPluginFailureKind.SERVICE_NOT_DISCOVERED
                    )
                component = ComponentName(service.packageName, service.name).flattenToShortString()
                serviceIneligibility(service)?.let { throw OcrPluginException(it.message, failureKind = it.kind) }
                eligible = 1
                if (retainConnection && !isEnabled(service.packageName)) {
                    throw OcrPluginException("Freedom OCR 插件已禁用", failureKind = OcrPluginFailureKind.PLUGIN_DISABLED)
                }
                onEvent(OcrPluginHostEvent(OcrPluginHostStage.BIND_STARTED, attempt, service.packageName, component))
                requireCurrent()
                val connection = OcrPluginBinding(
                    appContext, service,
                    connectTimeoutSeconds = DISCOVERY_CONNECT_TIMEOUT_SECONDS, onDiagnostic = diagnostic,
                    deadlineElapsedMs = deadlineElapsedMs
                )
                binding = connection
                requireCurrent()
                onEvent(OcrPluginHostEvent(OcrPluginHostStage.BIND_CONNECTED, attempt, service.packageName, component))
                val proxy = connection.currentProxy()
                    ?: throw OcrPluginException("OCR Binder 在 PluginInfo 核验前失效", failureKind = OcrPluginFailureKind.BINDER_DIED)
                val info = proxy.service.getInfo()
                requireCurrent()
                if (!connection.isProxyCurrent(proxy) || !connection.isInstallationCurrent()) {
                    throw OcrPluginException("OCR Binder 或 APK 在 PluginInfo 核验期间失效", failureKind = OcrPluginFailureKind.BINDER_DIED)
                }
                inspectPluginCompatibility(service, info, diagnostic)?.let {
                    throw OcrPluginException(it.description, failureKind = OcrPluginFailureKind.PROTOCOL_INCOMPATIBLE)
                }
                val descriptor = InstalledOcrPlugin(service, info, isEnabled(service.packageName))
                if (retainConnection && !descriptor.enabled) {
                    throw OcrPluginException("Freedom OCR 插件已禁用", failureKind = OcrPluginFailureKind.PLUGIN_DISABLED)
                }
                onEvent(
                    OcrPluginHostEvent(
                        OcrPluginHostStage.PLUGIN_INFO_VERIFIED, attempt,
                        service.packageName, component, "engine=${info.engine};version=${info.versionName}"
                    )
                )
                if (!retainConnection) return report(descriptor) to null
                connection.markProxyVerified(proxy, descriptor)
                val result = report(descriptor) to BoundOcrPlugin(descriptor, connection)
                binding = null // Transfer ownership only after successful verification.
                return result
            } catch (error: Exception) {
                if (error is CancellationException || Thread.currentThread().isInterrupted) throw error
                failureKind = error.toOcrPluginFailureKind()
                if (!retainConnection && failureKind.isRetryable() && candidates != 0 && !isEnabled(FREEDOM_OCR_PACKAGE)) {
                    failureKind = OcrPluginFailureKind.PLUGIN_DISABLED
                }
                val detail = error.message ?: error.javaClass.simpleName
                failures += "${failureKind}：$detail"
                diagnostic("OCR_SERVICE_CANDIDATE_REJECTED kind=$failureKind;component=${component.orEmpty()};type=${error.javaClass.simpleName}")
                if (component != null) onEvent(
                    OcrPluginHostEvent(
                        OcrPluginHostStage.BIND_REJECTED,
                        attempt, FREEDOM_OCR_PACKAGE, component, "${failureKind}：$detail"
                    )
                )
            } finally {
                binding?.close()
            }
            val retryable = failureKind.isRetryable() || failureKind == OcrPluginFailureKind.SERVICE_NOT_DISCOVERED
            if (attempt >= maxAttempts || !retryable) break
            requireCurrent()
            if (ocrProbeMayWake(failureKind, wakeAttempted)) {
                val wake = wakePlugin(FREEDOM_OCR_PACKAGE, allowActivityWake)
                // A denied foreground check does not consume the one activation attempt.
                wakeAttempted = wake != "WAKE_SKIPPED_SERVICE_ONLY"
                failures += "插件唤醒结果：$wake"
                onEvent(OcrPluginHostEvent(OcrPluginHostStage.WAKE_RESULT, attempt, FREEDOM_OCR_PACKAGE, detail = wake))
                diagnostic("OCR_WAKE result=$wake")
            }
            requireCurrent()
            val retryWait = remainingOcrBindWaitMs(deadlineElapsedMs, SystemClock.elapsedRealtime(),
                DISCOVERY_RETRY_DELAY_MS * attempt)
            if (retryWait > 0L) SystemClock.sleep(retryWait)
        }
        return report() to null
    }

    fun installedVersionCode(packageName: String): Long? =
        if (isFreedomOcrPackage(packageName)) readOcrPackageRevision(appContext, packageName)?.versionCode else null

    /** Recheck the live installation before reusing or publishing a previously verified Binder. */
    internal fun cachedBindingFailure(plugin: BoundOcrPlugin): OcrPluginFailureKind? {
        if (!plugin.isConnectionCurrent()) return OcrPluginFailureKind.BINDER_DIED
        if (!isEnabled(plugin.descriptor.packageName)) return OcrPluginFailureKind.PLUGIN_DISABLED
        val currentService = refreshServiceInfo(plugin.descriptor.serviceInfo)
            ?: return OcrPluginFailureKind.SERVICE_NOT_DISCOVERED
        serviceIneligibility(currentService)?.let { return it.kind }
        if (!plugin.isInstallationCurrent()) return OcrPluginFailureKind.BIND_REJECTED
        return null
    }

    /** Wait only on the current registration, then verify the new proxy before publication. */
    internal fun awaitVerifiedReconnect(
        plugin: BoundOcrPlugin,
        previousProxyGeneration: Long,
        timeoutMs: Long,
        onDiagnostic: (String) -> Unit = {},
    ): OcrBinderSnapshot? {
        val waitMs = minOf(timeoutMs, TimeUnit.SECONDS.toMillis(DISCOVERY_CONNECT_TIMEOUT_SECONDS))
        if (waitMs <= 0L || !plugin.isRegistrationCurrent()) return null
        onDiagnostic("OCR_BINDER_RECONNECT_WAIT registrationGeneration=${plugin.registrationGeneration};previousProxyGeneration=$previousProxyGeneration;timeoutMs=$waitMs")
        val proxy = plugin.awaitAutomaticReconnect(previousProxyGeneration, waitMs)
        if (proxy == null) {
            onDiagnostic("OCR_BINDER_RECONNECT_END registrationGeneration=${plugin.registrationGeneration};result=TIMEOUT_OR_TERMINAL")
            return null
        }
        val failure = verifyCurrentProxy(plugin, proxy, onDiagnostic)
        if (failure != null) {
            onDiagnostic("OCR_BINDER_RECONNECT_REJECTED registrationGeneration=${plugin.registrationGeneration};proxyGeneration=${proxy.proxyGeneration};failure=${failure.failureKind}")
            return null
        }
        onDiagnostic("OCR_BINDER_RECONNECT_VERIFIED registrationGeneration=${proxy.registrationGeneration};proxyGeneration=${proxy.proxyGeneration}")
        return proxy
    }

    /** Revalidate installation identity, service policy and live PluginInfo on a fresh proxy. */
    internal fun verifyCurrentProxy(
        plugin: BoundOcrPlugin,
        proxy: OcrBinderSnapshot,
        onDiagnostic: (String) -> Unit = {},
    ): OcrPluginException? {
        if (proxy.registrationGeneration != plugin.registrationGeneration || !plugin.isProxyCurrent(proxy)) {
            return OcrPluginException("OCR Binder 代理代次已退休", failureKind = OcrPluginFailureKind.BINDER_DIED)
        }
        val currentService = refreshServiceInfo(plugin.descriptor.serviceInfo, onDiagnostic)
            ?: return OcrPluginException("OCR 服务组件已不可见或已卸载", failureKind = OcrPluginFailureKind.SERVICE_NOT_DISCOVERED)
        serviceIneligibility(currentService)?.let {
            return OcrPluginException(it.message, failureKind = it.kind)
        }
        if (!plugin.isInstallationCurrent()) {
            return OcrPluginException("OCR 插件 APK 在 Binder 重连期间已更新", failureKind = OcrPluginFailureKind.BIND_REJECTED)
        }
        val info = try {
            proxy.service.getInfo()
        } catch (failure: Exception) {
            return OcrPluginException(
                "重连 Binder 的 PluginInfo 读取失败：${failure.message ?: failure.javaClass.simpleName}",
                failure,
                failure.toOcrPluginFailureKind(),
            )
        }
        if (!plugin.isProxyCurrent(proxy) || !plugin.isInstallationCurrent()) {
            return OcrPluginException("OCR Binder 或 APK 在重连核验期间再次变化", failureKind = OcrPluginFailureKind.BINDER_DIED)
        }
        val incompatibility = inspectPluginCompatibility(currentService, info, onDiagnostic)
        if (incompatibility != null) {
            return OcrPluginException(
                "重连 OCR 插件协议不兼容：${incompatibility.description}",
                failureKind = OcrPluginFailureKind.PROTOCOL_INCOMPATIBLE,
            )
        }
        plugin.markProxyVerified(proxy, InstalledOcrPlugin(currentService, info, enabled = true))
        return null
    }

    private fun queryOcrService(): ServiceInfo? {
        val intent = Intent(OcrPluginContract.ACTION_OCR)
            .addCategory(OcrPluginContract.CATEGORY_OCR)
            .setPackage(FREEDOM_OCR_PACKAGE)
        val packageManager = appContext.packageManager
        // Include disabled components for accurate diagnostics; eligibility still rejects them.
        val flags = PackageManager.GET_RESOLVED_FILTER or PackageManager.MATCH_DISABLED_COMPONENTS
        val matches = if (Build.VERSION.SDK_INT >= 33) {
            packageManager.queryIntentServices(
                intent,
                PackageManager.ResolveInfoFlags.of(flags.toLong()),
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.queryIntentServices(intent, flags)
        }
        return matches
            .mapNotNull { it.serviceInfo }
            .firstOrNull { isFreedomOcrService(it.packageName, it.name) }
    }

    private fun refreshServiceInfo(
        candidate: ServiceInfo,
        onDiagnostic: (String) -> Unit = {},
    ): ServiceInfo? {
        val component = ComponentName(candidate.packageName, candidate.name)
        return try {
            if (Build.VERSION.SDK_INT >= 33) {
                appContext.packageManager
                    .getServiceInfo(component, PackageManager.ComponentInfoFlags.of(PackageManager.MATCH_DISABLED_COMPONENTS.toLong()))
            } else {
                @Suppress("DEPRECATION")
                appContext.packageManager.getServiceInfo(component, PackageManager.MATCH_DISABLED_COMPONENTS)
            }
        } catch (error: Exception) {
            onDiagnostic(
                "OCR_SERVICE_INFO_REFRESH_FAILED component=${component.flattenToShortString()};" +
                    "type=${error.javaClass.simpleName};message=${error.message ?: "无异常消息"}"
            )
            null
        }
    }

    private data class OcrServiceIssue(
        val kind: OcrPluginFailureKind,
        val message: String
    )

    private fun serviceIneligibility(serviceInfo: ServiceInfo): OcrServiceIssue? {
        if (!isFreedomOcrService(serviceInfo.packageName, serviceInfo.name)) {
            return OcrServiceIssue(OcrPluginFailureKind.PERMISSION_DENIED, "非 Freedom OCR 专属服务")
        }
        if (!serviceInfo.exported) return OcrServiceIssue(OcrPluginFailureKind.PERMISSION_DENIED, "服务未导出")
        val explicitlyDisabled = runCatching {
            val pm = appContext.packageManager
            isOcrComponentDisabled(pm.getApplicationEnabledSetting(serviceInfo.packageName)) ||
                isOcrComponentDisabled(pm.getComponentEnabledSetting(ComponentName(serviceInfo.packageName, serviceInfo.name)))
        }.getOrElse {
            return OcrServiceIssue(OcrPluginFailureKind.BIND_REJECTED, "无法重新验证插件或服务启用状态")
        }
        if (!serviceInfo.enabled || !serviceInfo.applicationInfo.enabled || explicitlyDisabled) {
            return OcrServiceIssue(OcrPluginFailureKind.PLUGIN_DISABLED, "服务或插件包已禁用")
        }
        if (serviceInfo.permission != OcrPluginContract.HOST_PERMISSION) {
            return OcrServiceIssue(OcrPluginFailureKind.PERMISSION_DENIED, "服务签名权限不匹配：${serviceInfo.permission}")
        }
        if (!isTrustedPackage(serviceInfo.packageName)) {
            return OcrServiceIssue(OcrPluginFailureKind.PERMISSION_DENIED, "OCR 插件发布者签名与 Freedom 不匹配")
        }
        val granted = runCatching {
            appContext.packageManager.checkPermission(
                OcrPluginContract.HOST_PERMISSION,
                appContext.packageName,
            ) == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (!granted) {
            return OcrServiceIssue(OcrPluginFailureKind.PERMISSION_DENIED, "Freedom 未获得 OCR 插件绑定权限")
        }
        return null
    }

    private fun wakePlugin(
        packageName: String,
        allowActivityWake: () -> Boolean
    ): String {
        // Both discovery paths reach this same gate. Ordinary OCR/rebind never grants activation.
        if (!runCatching(allowActivityWake).getOrDefault(false)) return "WAKE_SKIPPED_SERVICE_ONLY"
        val trusted = isTrustedPackage(packageName)
        if (!trusted) return "WAKE_REJECTED_UNTRUSTED_SIGNATURE"
        val appInfo = runCatching {
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT >= 33) {
                appContext.packageManager.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                appContext.packageManager.getApplicationInfo(packageName, 0)
            }
        }.getOrNull()
        val stopped = appInfo?.let { it.flags and ApplicationInfo.FLAG_STOPPED != 0 }
        val packageDisabled = runCatching {
            isOcrComponentDisabled(appContext.packageManager.getApplicationEnabledSetting(packageName))
        }.getOrDefault(true)
        ocrActivityWakeRejection(
            activationAllowed = runCatching(allowActivityWake).getOrDefault(false),
            trusted = trusted,
            enabled = isEnabled(packageName) && appInfo?.enabled != false && !packageDisabled,
            stopped = stopped,
        )?.let { return it }
        val componentClass = "$packageName.OcrPluginWakeActivity"
        val intent = Intent(OcrPluginContract.ACTION_WAKE)
            .addCategory(Intent.CATEGORY_DEFAULT)
            .setClassName(packageName, componentClass)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            // Recheck the caller's live foreground/run authorization at the actual launch boundary.
            if (!runCatching(allowActivityWake).getOrDefault(false)) return "WAKE_SKIPPED_SERVICE_ONLY"
            appContext.startActivity(intent)
            "WAKE_ACTIVITY_START_REQUESTED component=$componentClass;stopped=$stopped"
        } catch (error: Exception) {
            "WAKE_ACTIVITY_START_FAILED component=$componentClass type=${error.javaClass.simpleName} message=${error.message ?: "无异常消息"}"
        }
    }

    /** Shared discovery and live-connection admission. Signature checks precede this metadata read. */
    @Suppress("DEPRECATION")
    private fun inspectPluginCompatibility(
        serviceInfo: ServiceInfo,
        info: PluginInfo,
        onDiagnostic: (String) -> Unit,
    ): OcrCompatibilityIssue? {
        val capabilities = info.capabilities
        val metadata = buildMap<String, Any?> {
            for (key in OCR_COMPATIBILITY_KEYS) {
                if (capabilities?.containsKey(key) == true) put(key, capabilities.get(key))
            }
        }
        val issue = evaluateOcrCompatibility(info.engine, hostVersionCode, metadata)
        val component = ComponentName(serviceInfo.packageName, serviceInfo.name).flattenToShortString()
        val declared = metadata.containsKey(OcrPluginContract.CAPABILITY_PROTOCOL_VERSION)
        if (issue != null) {
            onDiagnostic("OCR_SERVICE_CANDIDATE_REJECTED kind=PROTOCOL_INCOMPATIBLE component=$component;reason=${issue.name};protocolDeclared=$declared;hostVersionCode=$hostVersionCode;pluginVersionCode=${info.versionCode}")
        } else {
            onDiagnostic("OCR_PLUGIN_COMPATIBILITY_VERIFIED component=$component;source=DECLARED;hostVersionCode=$hostVersionCode;pluginVersionCode=${info.versionCode}")
        }
        return issue
    }

    companion object {
        private const val DEFAULT_DISCOVERY_ATTEMPTS = 3
        private const val BIND_ATTEMPTS = 2
        private const val DISCOVERY_CONNECT_TIMEOUT_SECONDS = 8L
        private const val DISCOVERY_RETRY_DELAY_MS = 400L
    }
}

internal enum class OcrCompatibilityIssue(
    val description: String
) {
    INVALID_PROTOCOL_VERSION("插件通信协议版本字段无效"),
    UNSUPPORTED_PROTOCOL_VERSION("插件通信协议版本不受支持"),
    INVALID_HOST_VERSION_REQUIREMENT("插件最低主程序版本字段无效"),
    HOST_VERSION("插件要求的 Freedom 主程序版本过高"),
    UNSUPPORTED_ENGINE("不支持的 OCR 引擎"),
    MISSING_TEXT_DETECTION("插件缺少必要文字检测能力"),
    MISSING_TEXT_RECOGNITION("插件缺少必要文字识别能力"),
}

private val OCR_COMPATIBILITY_KEYS = listOf(
    OcrPluginContract.CAPABILITY_PROTOCOL_VERSION,
    PluginCapabilityKeys.REQUIRES_HOST_VERSION,
    PaddleOcrPluginCapabilityKeys.SUPPORTS_TEXT_DETECTION,
    PaddleOcrPluginCapabilityKeys.SUPPORTS_TEXT_RECOGNITION,
)

/** Pure v1 admission policy; does not grant trust or change the Binder wire contract.
 * Main rejects plugins that omit its protocol version; optional diagnostic/raw
 * image capabilities are not required for encoded-image detect().
 */
internal fun evaluateOcrCompatibility(
    engine: String?,
    hostVersionCode: Long,
    capabilities: Map<String, Any?>,
): OcrCompatibilityIssue? {
    fun integral(value: Any?): Long? =
        when (value) {
            is Int -> value.toLong()
            is Long -> value
            is Short -> value.toLong()
            is Byte -> value.toLong()
            else -> null
        }
    val protocolKey = OcrPluginContract.CAPABILITY_PROTOCOL_VERSION
    if (!capabilities.containsKey(protocolKey)) return OcrCompatibilityIssue.INVALID_PROTOCOL_VERSION
    val protocol = integral(capabilities[protocolKey])?.takeIf { it > 0L }
        ?: return OcrCompatibilityIssue.INVALID_PROTOCOL_VERSION
    if (protocol !in OcrPluginContract.MIN_SUPPORTED_PROTOCOL_VERSION.toLong()..OcrPluginContract.MAX_SUPPORTED_PROTOCOL_VERSION.toLong()) {
        return OcrCompatibilityIssue.UNSUPPORTED_PROTOCOL_VERSION
    }
    val hostKey = PluginCapabilityKeys.REQUIRES_HOST_VERSION
    val requiredHost = if (capabilities.containsKey(hostKey)) {
        integral(capabilities[hostKey])?.takeIf { it >= 0L }
            ?: return OcrCompatibilityIssue.INVALID_HOST_VERSION_REQUIREMENT
    } else 0L
    if (requiredHost > hostVersionCode) return OcrCompatibilityIssue.HOST_VERSION
    if (engine != OcrPluginContract.ENGINE_PADDLE) return OcrCompatibilityIssue.UNSUPPORTED_ENGINE
    if (capabilities[PaddleOcrPluginCapabilityKeys.SUPPORTS_TEXT_DETECTION] != true) {
        return OcrCompatibilityIssue.MISSING_TEXT_DETECTION
    }
    if (capabilities[PaddleOcrPluginCapabilityKeys.SUPPORTS_TEXT_RECOGNITION] != true) {
        return OcrCompatibilityIssue.MISSING_TEXT_RECOGNITION
    }
    return null
}

internal fun ocrHostPlatformFailure(sdkInt: Int): OcrPluginFailureKind? =
    if (sdkInt < 26) OcrPluginFailureKind.UNSUPPORTED_PLATFORM else null

/** A probe may attempt activation once, and only for connection/discovery failures. */
internal fun ocrProbeMayWake(
    failure: OcrPluginFailureKind,
    attempted: Boolean
): Boolean =
    !attempted &&
        failure in setOf(
            OcrPluginFailureKind.BIND_REJECTED, OcrPluginFailureKind.BIND_TIMEOUT,
            OcrPluginFailureKind.SERVICE_NOT_DISCOVERED, OcrPluginFailureKind.BINDER_DIED,
            OcrPluginFailureKind.SERVICE_DISCONNECTED,
        )

/** Activity activation is a user-facing fallback, not an ordinary Binder recovery action. */
internal fun ocrActivityWakeRejection(
    activationAllowed: Boolean,
    trusted: Boolean,
    enabled: Boolean,
    stopped: Boolean?,
): String? =
    when {
        !activationAllowed -> "WAKE_SKIPPED_SERVICE_ONLY"
        !trusted -> "WAKE_REJECTED_UNTRUSTED_SIGNATURE"
        !enabled -> "WAKE_REJECTED_DISABLED"
        stopped == null -> "WAKE_SKIPPED_STOPPED_STATE_UNKNOWN"
        // STOPPED is diagnostic only: a trusted, enabled package may need explicit activation
        // after a failed bind even when Android reports it as not stopped.
        else -> null
    }

internal fun isOcrComponentDisabled(state: Int): Boolean =
    state in setOf(
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER,
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED,
    )

/** PackageManager installation identity, independent of the plugin's reported IPC version. */
internal data class OcrPackageRevision(
    val versionCode: Long,
    val lastUpdateTime: Long
)

internal fun ocrPackageRevisionMatches(
    bound: OcrPackageRevision,
    current: OcrPackageRevision?
): Boolean = current != null && bound == current

internal fun readOcrPackageRevision(
    context: Context,
    packageName: String
): OcrPackageRevision? =
    runCatching {
        @Suppress("DEPRECATION")
        val info = if (Build.VERSION.SDK_INT >= 33) {
            context.packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
        } else {
            context.packageManager.getPackageInfo(packageName, 0)
        }
        val versionCode = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        OcrPackageRevision(versionCode, info.lastUpdateTime)
    }.getOrNull()

/** The installed host's signer is the existing companion-plugin trust anchor. */
internal fun hasTrustedOcrSignature(
    context: Context,
    packageName: String
): Boolean =
    runCatching {
        context.packageManager.checkSignatures(context.packageName, packageName) == PackageManager.SIGNATURE_MATCH
    }.getOrDefault(false)

private fun Exception.toOcrPluginFailureKind(): OcrPluginFailureKind =
    when (this) {
        is OcrPluginException -> failureKind
        is DeadObjectException -> OcrPluginFailureKind.BINDER_DIED
        is BadParcelableException -> OcrPluginFailureKind.PROTOCOL_INCOMPATIBLE
        is RemoteException -> OcrPluginFailureKind.REMOTE_CALL_FAILED
        is SecurityException -> OcrPluginFailureKind.PERMISSION_DENIED
        else -> OcrPluginFailureKind.UNKNOWN
    }

/** A live host-to-plugin AIDL connection. The owner controls its lifetime explicitly. */
internal data class OcrBinderSnapshot(
    val service: IOcrPlugin,
    val registrationGeneration: Long,
    val proxyGeneration: Long,
)

internal class BoundOcrPlugin internal constructor(
    descriptor: InstalledOcrPlugin,
    private val binding: OcrPluginBinding,
) : Closeable {
    @Volatile var descriptor: InstalledOcrPlugin = descriptor
        private set
    val service: IOcrPlugin get() = currentProxy()?.service
        ?: throw OcrPluginException("OCR Binder 已断开", failureKind = OcrPluginFailureKind.BINDER_DIED)
    internal val registrationGeneration: Long get() = binding.registrationGeneration
    internal val currentProxyGeneration: Long get() = binding.currentProxyGeneration

    internal fun currentProxy(): OcrBinderSnapshot? = binding.currentProxy()

    internal fun isProxyCurrent(proxy: OcrBinderSnapshot): Boolean = binding.isProxyCurrent(proxy)

    internal fun isProxyVerified(proxy: OcrBinderSnapshot): Boolean = binding.isProxyVerified(proxy)

    internal fun acquireCallLease(proxy: OcrBinderSnapshot): Closeable? = binding.acquireCallLease(proxy)

    internal fun markProxyVerified(
        proxy: OcrBinderSnapshot,
        updatedDescriptor: InstalledOcrPlugin? = null
    ) {
        binding.markProxyVerified(proxy, updatedDescriptor)
        updatedDescriptor?.let { descriptor = it }
    }

    internal fun isConnectionCurrent(): Boolean = binding.isConnectionCurrent()

    internal fun isRegistrationCurrent(): Boolean = binding.isRegistrationCurrent()

    internal fun isInstallationCurrent(): Boolean = binding.isInstallationCurrent()

    internal fun awaitAutomaticReconnect(
        previousProxyGeneration: Long,
        timeoutMs: Long
    ): OcrBinderSnapshot? = binding.awaitAutomaticReconnect(previousProxyGeneration, timeoutMs)

    override fun close() = binding.close()
}

/**
 * A bind attempt owns a ServiceConnection even if Android returns false or throws.
 * The enclosing binding closes it on every unsuccessful initialization.
 */
internal class OcrBindingRegistration(
    private val unbind: () -> Unit
) : Closeable {
    private val attempted = AtomicBoolean(false)

    fun <T> initialize(
        closeBinding: () -> Unit,
        block: () -> T
    ): T {
        check(attempted.compareAndSet(false, true))
        try {
            return block()
        } catch (error: Throwable) {
            closeBinding()
            throw error
        }
    }

    override fun close() {
        if (attempted.compareAndSet(true, false)) unbind()
    }
}

internal fun remainingOcrBindWaitMs(deadlineElapsedMs: Long, nowElapsedMs: Long, maximumMs: Long): Long =
    (deadlineElapsedMs - nowElapsedMs).coerceIn(0L, maximumMs)

internal class OcrPluginBinding(
    context: Context,
    private val serviceInfo: ServiceInfo,
    private val connectTimeoutSeconds: Long = 8L,
    private val onDiagnostic: (String) -> Unit = {},
    private val deadlineElapsedMs: Long = Long.MAX_VALUE,
) : Closeable {
    private val appContext = context.applicationContext
    private val latch = CountDownLatch(1)
    private val stateLock = Any()
    private var connectedBinder: IBinder? = null
    private var connectedService: IOcrPlugin? = null
    private var deathRecipient: IBinder.DeathRecipient? = null
    private var proxyGeneration: Long = 0L
    private var activeCallLeases: Int = 0
    private var registrationClosed = false
    private var failure: Throwable? = null
    private var closed = false
    private val connection: ServiceConnection
    private val registration: OcrBindingRegistration
    private val packageRevision: OcrPackageRevision
    internal val registrationGeneration: Long = NEXT_REGISTRATION_GENERATION.incrementAndGet()

    @Volatile private var verifiedProxyGeneration: Long = -1L

    init {
        require(connectTimeoutSeconds > 0L)
        check(Looper.myLooper() != Looper.getMainLooper()) {
            "OCR Service 必须从工作线程绑定；不能在主线程等待 ServiceConnection"
        }
        val component = ComponentName(serviceInfo.packageName, serviceInfo.name)
        packageRevision = readOcrPackageRevision(appContext, component.packageName)
            ?: throw OcrPluginException("OCR 插件 APK 安装信息暂不可读", failureKind = OcrPluginFailureKind.BIND_REJECTED)
        if (!hasTrustedOcrSignature(appContext, component.packageName)) {
            throw OcrPluginUnavailableException("OCR 插件发布者签名未验证", OcrPluginFailureKind.PERMISSION_DENIED)
        }
        connection = object : ServiceConnection {
            override fun onServiceConnected(
                name: ComponentName?,
                binder: IBinder?
            ) {
                if (name != component) {
                    onDiagnostic("OCR_BIND_CALLBACK_REJECTED reason=UNTRUSTED_COMPONENT_OR_SIGNATURE;registrationGeneration=$registrationGeneration")
                    fail(OcrPluginUnavailableException("OCR 服务连接身份已变化", OcrPluginFailureKind.PERMISSION_DENIED))
                    return
                }
                if (binder == null) {
                    onDiagnostic("OCR_BIND_CALLBACK_NULL component=${component.flattenToShortString()};registrationGeneration=$registrationGeneration")
                    fail(OcrPluginException("OCR 插件返回空 Binder：$component", failureKind = OcrPluginFailureKind.BINDER_DIED))
                    return
                }
                onDiagnostic("OCR_BIND_CALLBACK_CONNECTED component=${component.flattenToShortString()};alive=${binder.isBinderAlive};ping=DEFERRED_TO_BIND_WORKER;registrationGeneration=$registrationGeneration")
                val proxy = IOcrPlugin.Stub.asInterface(binder)
                val recipient = IBinder.DeathRecipient {
                    onDiagnostic("OCR_BINDER_DIED component=${component.flattenToShortString()};registrationGeneration=$registrationGeneration")
                    retireProxy(binder, "BINDER_DIED")
                }
                try {
                    binder.linkToDeath(recipient, 0)
                } catch (remote: RemoteException) {
                    fail(OcrPluginException("无法监听 OCR Binder 生命周期：$component", remote, OcrPluginFailureKind.BINDER_DIED))
                    return
                }
                val retired = synchronized(stateLock) {
                    if (closed || failure != null) {
                        null
                    } else {
                        val previous = connectedBinder to deathRecipient
                        connectedBinder = binder
                        connectedService = proxy
                        deathRecipient = recipient
                        proxyGeneration++
                        verifiedProxyGeneration = -1L
                        latch.countDown()
                        (stateLock as java.lang.Object).notifyAll()
                        previous
                    }
                }
                if (retired == null) {
                    runCatching { binder.unlinkToDeath(recipient, 0) }
                    return
                }
                retired.second?.let { runCatching { retired.first?.unlinkToDeath(it, 0) } }
                onDiagnostic("OCR_BINDER_CONNECTED component=${component.flattenToShortString()};registrationGeneration=$registrationGeneration;proxyGeneration=$proxyGeneration")
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                if (name != null && name != component) {
                    fail(OcrPluginException("OCR 服务断开回调组件不匹配：$name", failureKind = OcrPluginFailureKind.PERMISSION_DENIED))
                    return
                }
                onDiagnostic("OCR_BIND_CALLBACK_DISCONNECTED component=${component.flattenToShortString()};registrationGeneration=$registrationGeneration")
                retireProxy(null, "SERVICE_DISCONNECTED")
            }

            override fun onBindingDied(name: ComponentName?) {
                onDiagnostic("OCR_BIND_CALLBACK_DIED component=${component.flattenToShortString()};registrationGeneration=$registrationGeneration")
                fail(OcrPluginException("OCR 插件绑定失效：$component", failureKind = OcrPluginFailureKind.BINDER_DIED))
            }

            override fun onNullBinding(name: ComponentName?) {
                onDiagnostic("OCR_BIND_CALLBACK_NULL_BINDING component=${component.flattenToShortString()};registrationGeneration=$registrationGeneration")
                fail(OcrPluginException("OCR 插件返回空服务绑定：$component", failureKind = OcrPluginFailureKind.BIND_REJECTED))
            }
        }

        registration = OcrBindingRegistration {
            runCatching { appContext.unbindService(connection) }
                .onSuccess {
                    runCatching {
                        onDiagnostic("OCR_BIND_UNBIND registrationGeneration=$registrationGeneration;success=true")
                    }
                }.onFailure { failure ->
                    runCatching {
                        onDiagnostic("OCR_BIND_UNBIND registrationGeneration=$registrationGeneration;success=false;type=${failure.javaClass.simpleName};message=${failure.message ?: "NONE"}")
                    }
                }
        }

        // Explicit component binding avoids a second implicit resolution step after PackageManager
        // has already identified the service. The action is retained because OcrPluginService.onBind
        // uses it to select the Freedom v1 AIDL Binder.
        val intent = Intent(OcrPluginContract.ACTION_OCR).setComponent(component)
        val appInfo = serviceInfo.applicationInfo
        val serviceFacts = "component=${component.flattenToShortString()};exported=${serviceInfo.exported};" +
            "serviceEnabled=${serviceInfo.enabled};packageEnabled=${appInfo.enabled};" +
            "permission=${serviceInfo.permission ?: "NONE"};uid=${appInfo.uid};process=${serviceInfo.processName ?: "DEFAULT"};" +
            "stopped=${appInfo.flags and ApplicationInfo.FLAG_STOPPED != 0};" +
            "versionCode=${packageRevision.versionCode};lastUpdateTime=${packageRevision.lastUpdateTime};registrationGeneration=$registrationGeneration"
        onDiagnostic("OCR_BIND_ATTEMPT $serviceFacts")
        registration.initialize(::close) {
            if (SystemClock.elapsedRealtime() >= deadlineElapsedMs) {
                throw OcrPluginException("OCR 连接请求期限已到", failureKind = OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT)
            }
            val accepted = try {
                appContext.bindService(intent, connection, Context.BIND_AUTO_CREATE)
            } catch (error: SecurityException) {
                throw OcrPluginUnavailableException(
                    "Android 拒绝 OCR Service 绑定（SecurityException）：$serviceFacts；${error.message ?: "无异常消息"}",
                    failureKind = OcrPluginFailureKind.PERMISSION_DENIED,
                    cause = error,
                )
            } catch (error: Exception) {
                throw OcrPluginException(
                    "调用 bindService 异常：$serviceFacts；${error.javaClass.simpleName}:${error.message ?: "无异常消息"}",
                    error,
                    OcrPluginFailureKind.BIND_REJECTED,
                )
            }
            onDiagnostic("OCR_BIND_RESULT component=${component.flattenToShortString()};accepted=$accepted;registrationGeneration=$registrationGeneration")
            if (!accepted) {
                throw OcrPluginUnavailableException(
                    "Android bindService 返回 false；$serviceFacts；检查服务是否仍启用、组件名是否有效及插件 APK 是否刚更新",
                    failureKind = OcrPluginFailureKind.BIND_REJECTED,
                )
            }
            val waitMs = remainingOcrBindWaitMs(deadlineElapsedMs, SystemClock.elapsedRealtime(),
                TimeUnit.SECONDS.toMillis(connectTimeoutSeconds))
            if (waitMs == 0L || !latch.await(waitMs, TimeUnit.MILLISECONDS)) {
                val kind = if (SystemClock.elapsedRealtime() >= deadlineElapsedMs || waitMs == 0L)
                    OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT else OcrPluginFailureKind.BIND_TIMEOUT
                throw OcrPluginException(
                    "bindService 已接受，但 onServiceConnected 在 ${waitMs}ms 内未到达；$serviceFacts",
                    failureKind = kind,
                )
            }
            synchronized(stateLock) { failure }?.let { error ->
                if (error is OcrPluginException) throw error
                throw OcrPluginException("OCR 插件连接失败：${error.message}", error, OcrPluginFailureKind.BINDER_DIED)
            }
            if (!hasTrustedOcrSignature(appContext, component.packageName)) {
                throw OcrPluginUnavailableException("OCR 插件发布者签名在 Binder 连接后未通过验证", OcrPluginFailureKind.PERMISSION_DENIED)
            }
        }
    }

    internal fun currentProxy(): OcrBinderSnapshot? =
        synchronized(stateLock) {
            val binder = connectedBinder ?: return@synchronized null
            val proxy = connectedService ?: return@synchronized null
            if (closed || failure != null || !binder.isBinderAlive) return@synchronized null
            OcrBinderSnapshot(proxy, registrationGeneration, proxyGeneration)
        }

    internal fun isProxyCurrent(proxy: OcrBinderSnapshot): Boolean =
        synchronized(stateLock) {
            !closed &&
                failure == null &&
                proxy.registrationGeneration == registrationGeneration &&
                proxy.proxyGeneration == proxyGeneration &&
                connectedBinder === proxy.service.asBinder() &&
                connectedService === proxy.service &&
                connectedBinder?.isBinderAlive == true
        }

    internal fun isProxyVerified(proxy: OcrBinderSnapshot): Boolean =
        isProxyCurrent(proxy) && verifiedProxyGeneration == proxy.proxyGeneration

    internal fun acquireCallLease(proxy: OcrBinderSnapshot): Closeable? {
        synchronized(stateLock) {
            if (closed ||
                failure != null ||
                proxy.registrationGeneration != registrationGeneration ||
                proxy.proxyGeneration != proxyGeneration ||
                connectedBinder !== proxy.service.asBinder() ||
                connectedBinder?.isBinderAlive != true ||
                verifiedProxyGeneration != proxy.proxyGeneration
            ) return null
            activeCallLeases++
        }
        val released = AtomicBoolean(false)
        return Closeable {
            if (released.compareAndSet(false, true)) releaseCallLease()
        }
    }

    private fun releaseCallLease() {
        val unbind = synchronized(stateLock) {
            check(activeCallLeases > 0) { "OCR Binder call lease underflow" }
            activeCallLeases--
            if (closed && activeCallLeases == 0 && !registrationClosed) {
                registrationClosed = true
                true
            } else false
        }
        if (unbind) registration.close()
    }

    internal fun markProxyVerified(
        proxy: OcrBinderSnapshot,
        updatedDescriptor: InstalledOcrPlugin? = null
    ) {
        check(isProxyCurrent(proxy)) { "Cannot verify a retired OCR Binder proxy" }
        verifiedProxyGeneration = proxy.proxyGeneration
    }

    internal fun isConnectionCurrent(): Boolean = currentProxy() != null

    internal val currentProxyGeneration: Long get() = synchronized(stateLock) { proxyGeneration }

    internal fun isRegistrationCurrent(): Boolean = synchronized(stateLock) { !closed && failure == null }

    internal fun awaitAutomaticReconnect(
        previousProxyGeneration: Long,
        timeoutMs: Long
    ): OcrBinderSnapshot? {
        if (timeoutMs <= 0L) return null
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        synchronized(stateLock) {
            while (!closed && failure == null) {
                val binder = connectedBinder
                val proxy = connectedService
                if (binder != null && proxy != null && proxyGeneration > previousProxyGeneration && binder.isBinderAlive) {
                    return OcrBinderSnapshot(proxy, registrationGeneration, proxyGeneration)
                }
                val remaining = deadline - SystemClock.elapsedRealtime()
                if (remaining <= 0L) return null
                try {
                    (stateLock as java.lang.Object).wait(remaining)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return null
                }
            }
            return null
        }
    }

    internal fun isInstallationCurrent(): Boolean =
        ocrPackageRevisionMatches(packageRevision, readOcrPackageRevision(appContext, serviceInfo.packageName))

    private fun retireProxy(
        expectedBinder: IBinder?,
        reason: String
    ) {
        val retired = synchronized(stateLock) {
            val binder = connectedBinder ?: return
            if (expectedBinder != null && binder !== expectedBinder) return
            val recipient = deathRecipient
            connectedBinder = null
            connectedService = null
            deathRecipient = null
            proxyGeneration++
            verifiedProxyGeneration = -1L
            (stateLock as java.lang.Object).notifyAll()
            binder to recipient
        }
        retired.second?.let { runCatching { retired.first.unlinkToDeath(it, 0) } }
        onDiagnostic("OCR_BINDER_PROXY_RETIRED registrationGeneration=$registrationGeneration;proxyGeneration=$proxyGeneration;reason=$reason")
    }

    /** Terminal callback failures retire the registration, not just its Binder proxy. */
    private fun fail(error: Throwable) = retire(error)

    override fun close() = retire(null)

    private fun retire(error: Throwable?) {
        val binder: IBinder?
        val recipient: IBinder.DeathRecipient?
        val unbind: Boolean
        synchronized(stateLock) {
            if (closed) return
            if (error != null && failure == null) failure = error
            closed = true
            binder = connectedBinder
            recipient = deathRecipient
            connectedBinder = null
            connectedService = null
            deathRecipient = null
            proxyGeneration++
            verifiedProxyGeneration = -1L
            // Existing in-flight IPC leases finish before unbinding; no idle timer is involved.
            unbind = activeCallLeases == 0 && !registrationClosed
            if (unbind) registrationClosed = true
            latch.countDown()
            (stateLock as java.lang.Object).notifyAll()
        }
        if (binder != null && recipient != null) runCatching { binder.unlinkToDeath(recipient, 0) }
        if (unbind) registration.close()
    }
}

open class OcrPluginException(
    message: String,
    cause: Throwable? = null,
    val failureKind: OcrPluginFailureKind = OcrPluginFailureKind.UNKNOWN,
) : Exception(message, cause)

class OcrPluginUnavailableException(
    message: String,
    failureKind: OcrPluginFailureKind = OcrPluginFailureKind.SERVICE_NOT_DISCOVERED,
    cause: Throwable? = null,
) : OcrPluginException(message, cause, failureKind)
