# OCR 插件真机验收清单

这份清单用于 Android Gradle 构建通过后的设备验收。静态测试通过不代表以下项目已验证；每项应在实际目标设备上记录设备型号、Android 版本、ABI、主 APK/插件 APK 版本和结果。

## 1. APK 分离与主包体积

- [ ] 从主程序独立交付 `Freedom-verified-host-apk`（或双包 `Freedom-verified-apks`）提取并安装 `app-debug.apk`，不安装 OCR 插件 APK。正式版仅在独立签名发布存在时验收。
- [ ] 检查 Freedom 主 APK 中不存在 `libonnxruntime.so`、`libonnxruntime4j_jni.so`、`libopencv_java4.so` 和 `.onnx` 模型文件。
- [ ] 检查插件 APK 包含内置 PP-OCRv6 Small 固定模型及引擎，且与主 APK 使用同一长期签名证书（不要求同批构建）。
- [ ] 记录主 APK 实际文件大小；与 OCR 插件 APK 分开统计，不使用两个 APK 的 Artifact ZIP 总大小代替主 APK 大小。

可用 `apkanalyzer files list Freedom.apk` 或解压 APK 检查 `lib/`、`assets/` 内容。

## 2. 独立安装、发现和唤醒

- [ ] 仅安装 Freedom 时，OCR 插件管理页显示无已安装插件；非 OCR 业务和原有窗口/手势流程正常。
- [ ] 通过管理页安装同一长期签名且协议兼容的 OCR 插件 APK；系统安装器要求用户确认安装。
- [ ] 安装完成后重新打开管理页，插件按 `org.autojs.plugin.PADDLE_OCR` + `paddle-ocr` 被发现，显示名称、版本、engine 和 variant。
- [ ] 首次绑定时覆盖插件包处于 stopped 状态的场景；确认无界面 Wake Activity 能启动插件进程并成功完成 Binder 绑定。
- [ ] 检查服务只允许 Freedom 签名权限访问；不同签名的非可信服务不能通过 OCR Host 校验。

## 3. AIDL 接口与图片传输

- [ ] `getInfo()` 返回的 `PluginInfo` 字段及 capabilities 可被主程序正确读取。
- [ ] `detect(ParcelFileDescriptor, OcrOptions)` 和 `recognizeText(...)` 均可往返调用。
- [ ] 普通编码图片可正确解码；raw ARGB 图片路径（如外部 OCR 客户端使用）能按 width/height/stride 校验并解码。
- [ ] 识别结果中的 text、confidence、bounds 和 `extras.quad` 能映射回 Freedom 原有识别结果结构。
- [ ] 大图、多条文本和长时间识别没有 Binder transaction size、FD 泄漏或图片写入线程卡死。

## 4. 引擎和 Binder 生命周期

- [ ] 新安装插件、未安装模型时，在设备断开模型源网络的条件下首次 OCR：确认 PP-OCRv6 Small 从 APK assets 安装到插件私有目录并可识别；文件大小或 SHA-256 不符时不能启用不完整模型。若独立验证无内置 assets 的远端目录分支，单独记录下载失败，不把该分支当作固定模型的首次使用要求。
- [ ] 第二次及连续 OCR 调用复用相同模型配置的引擎，不重复初始化 ONNX Runtime/OpenCV。
- [ ] 更换模型版本或推理参数后旧引擎先释放，再初始化新配置。
- [ ] OCR 连续调用期间连接复用；最后一次调用后空闲约 30 秒，主程序解除 Binder 绑定，插件 `onUnbind()` 释放引擎。
- [ ] 强制停止插件进程或模拟 Binder death 后，下一次 OCR 调用能重新发现并绑定；失败时提示明确，不导致主进程崩溃。

## 5. 管理操作

- [ ] 禁用插件后，默认选择逻辑不再调用该插件；重新启用后可恢复使用。
- [ ] 有新版本时显示更新入口；下载前后校验 APK SHA-256、包名、versionName 和 versionCode。
- [ ] 更新 APK 后服务元数据和版本号刷新，已安装模型按版本/校验策略复用或重新校验。
- [ ] 从系统安装界面卸载 OCR 插件后，Freedom 主 APK 仍可启动；OCR 请求提示需要安装插件。
- [ ] 再次安装插件后无需重装或覆盖安装 Freedom 主 APK。

## 6. 跨版本独立更新（阶段五真机验收）

- [x] CI 分别运行 both、freedom、ocr；确认所有原有检测均执行，只有未选 APK 打包任务被跳过，最终 Artifact 包含且仅包含目标 APK；记录各自 run ID、versionCode 及固定签名。
- [x] 使用不同 run 的独立产物进行覆盖更新；新 run 的 versionCode 高于该包此前已安装的开发版本，另一包版本保持不变。不得使用候选 Artifact 或回退版本。

- [ ] 记录长期证书 SHA-256、两个 APK 各自构建来源、versionCode/versionName、协议声明及 Android 版本。首次从其他签名迁移前安全备份；迁移与后续独立覆盖安装分开记录。
- [ ] 仅覆盖更新主程序，保留既有同签名且未声明协议键的 v1 插件：发现、预检、真实 OCR、草稿生成正常；确认插件未被重装。
- [ ] 保留旧主程序，仅覆盖更新声明 v1 的兼容插件：原有 AIDL 读取、识别正常；确认主程序未被重装。
- [ ] 不同 CI 批次及不同 APK 版本组合可识别；明确不兼容协议、最低主程序版本过高、必要能力缺失、不同签名均拒绝，并核对诊断原因。
- [ ] 独立更新插件导致旧 Binder 失效时，下次请求重新验证并绑定，不重装主程序；可选诊断/raw 能力缺失不阻断编码图像识别。

## 7. Freedom 回归

- [ ] 陌陌聊天消息截图、正文裁剪、目标区域坐标映射、质量分类、样本归档结果与迁移前一致。
- [ ] 监控窗口、配置页面、抽屉/菜单、悬浮窗显示/隐藏、返回行为和手势执行无回归。
- [ ] OCR 超时、插件缺失、插件禁用、模型安装/校验失败（含适用的远端下载失败）和 Binder 异常时，悬浮窗及截图资源能恢复/释放。

## 8. 长期开发签名与双 APK 独立更新验收归档

用户已确认归档。验收对象为 PP 分支开发签名交付，不代表正式发布签名验收或全部第 1–7 节真机项目通过。验收代码基线：`9fa12151b56b71bc1fb2507222f5eb44d8dc40da`。原检查清单保留，不因部分验证而降低门禁。

### 8.1 五阶段施工与 CI 证据

| 阶段 | 证据与结果 |
| --- | --- |
| 1 长期开发签名 | [CI 46784670343](https://github.com/ttiaogou/FRDM/actions/runs/46784670343)，共享长期开发证书建立 |
| 2 强制签名门禁 | `b40eb3d704e145040e211728bd4cc55143c555a8`，守卫适配修正 `c0244146e9557f94cb03d414445dc1f49c2f5a9f`；[CI 46786259956](https://github.com/ttiaogou/FRDM/actions/runs/46786259956) 成功，旧 v1 插件基线 |
| 3 IPC 兼容 | `b1f11484dd9525bcce1e6c906a8c8a3015e04025`；[CI 46788252506](https://github.com/ttiaogou/FRDM/actions/runs/46788252506) 成功 |
| 4 独立构建交付 | `9fa12151b56b71bc1fb2507222f5eb44d8dc40da`；both、freedom、ocr 三种模式实际通过 |
| 5 独立覆盖更新 | 用户确认实际操作，三份统一诊断导出支持功能验收；核心双向独立覆盖更新 DEVICE_ACCEPTED，剩余专项场景见 8.4 |

固定开发证书 SHA-256（公开证书指纹，非密钥）：`5869d5e5eddae03db76c682f9a5b516f6e6180676d3f83b3615cc69b295620d9`。

| CI run | 目标 | versionCode | 最终交付 Artifact | 主 APK 打包 / OCR APK 打包 |
| --- | --- | --- | --- | --- |
| [46789741468](https://github.com/ttiaogou/FRDM/actions/runs/46789741468) | both（push） | 1313 | Freedom-verified-apks | 成功 / 成功 |
| [46791308511](https://github.com/ttiaogou/FRDM/actions/runs/46791308511) | both（手动） | 1316 | Freedom-verified-apks | 成功 / 成功 |
| [46794867373](https://github.com/ttiaogou/FRDM/actions/runs/46794867373) | freedom（手动） | 1318 | Freedom-verified-host-apk | 成功 / 跳过 |
| [46797431873](https://github.com/ttiaogou/FRDM/actions/runs/46797431873) | ocr（手动） | 1321 | Freedom-verified-ocr-apk | 跳过 / 成功 |

以上四次架构、动作安全与业务闭环、CodeQL、目标打包和发布均成功；发布日志核验固定签名、目标包名（com.freedom / com.freedom.ocr.plugin）、versionCode 与 versionName（1.0.0-dev.<run_number>），并记录 FREEDOM_DEV_APK_DELIVERY_VERIFIED。1318、1321 来自同一源码提交的不同构建批次，单包交付独立递增；未选包仅跳过打包，不跳过必需检测。此记录依据实际 CI 发布日志与 Artifact 列表，非重新下载 APK 的独立二进制审计。自动 push / schedule 默认 both，手动 PP 可选择目标，不将自动变更路径识别列为已实现。

### 8.2 真机安装轨迹与实际功能证据

首次迁移：用户确认原主程序为旧临时签名，1316 覆盖被 Android 拒绝；按用户操作记录建立长期签名基线，旧 OCR 插件从 c0244146e9557f94cb03d414445dc1f49c2f5a9f 对应已验证双包产物恢复安装。首次迁移不计作覆盖更新成功。旧插件未声明新协议键；源码默认 versionCode=1、versionName=1.0.0，设备实际版本未独立采集。

| 设备步骤（用户操作记录） | 主程序 | OCR 插件 | 实际结果（诊断 events.jsonl） |
| --- | --- | --- | --- |
| T01 迁移后基线 | 1316 | c0244146 旧 v1 | Binder 开始/成功 10/10；OCR 批次 3；模型生成草稿；至少一次 MESSAGE_SEND_CONFIRMED |
| T02 仅覆盖主程序，不卸载、不更新插件 | 1318 | 同一旧 v1 | Binder 开始/成功 34/34；OCR 批次 8；两次模型草稿及发送账本记录；一次 LIST_RETURN_VERIFIED |
| T03 仅覆盖 OCR，不卸载、不重装主程序 | 保留 1318 | 1321 | Binder 开始/成功 2/2；OCR 批次 3；模型草稿、MESSAGE_SEND_CONFIRMED、GREETING_RETURN_BACK_ACCEPTED |

三份导出均未见 OCR_CLIENT_BINDER_CALL_FAIL/ERROR 事件；调用成功不等于每个识别目标有文字结果，也不等于所有业务闭环无异常。T03 停止前未确认完整招呼列表返回闭环；不据此晋级完整招呼能力。T02 存在部分识别及诊断索引不完整（INDEX_PARTIAL），不宣称所有异常解决。

### 8.3 证据索引（仅脱敏引用，不提交原始 ZIP、聊天正文、截图或节点树）

日期与文件名沿用设备导出名称；各文件 SHA-256 对用户提供的原始 ZIP 字节重新计算。事件序号对应各 ZIP 内 diagnostics/<runId>/events.jsonl，非跨运行序号。

| 原始导出文件 | SHA-256 | 关键事件序号 |
| --- | --- | --- |
| Freedom-运行诊断与会话采集-20261202-101405-386.zip | d181245b7a86172ca53076da92c6dbef192d8616c89326f65f2fe3cf5b8e3883 | 368 Binder 成功；606 OCR_BATCH_RESULT_READY；653 MODEL_RESULT_CLASSIFIED；826 MESSAGE_SEND_CONFIRMED |
| Freedom-运行诊断与会话采集-20261202-103357-177.zip | 6c13df12a2b4862f404796277b54da56775d7429ac644801c72f770aefc7b4de | 882 Binder 成功；1079 OCR_BATCH_RESULT_READY；1123 MODEL_RESULT_CLASSIFIED；1618 发送成功记录；1647 LIST_RETURN_VERIFIED；2798 发送成功记录 |
| Freedom-运行诊断与会话采集-20261202-105558-662.zip | c5a98304278ab51d24647bbc38cfbe3f5465dc15bf9e3d44421161fc88728b14 | 478、614 Binder 成功；487、566、623 OCR_BATCH_RESULT_READY；514 MODEL_RESULT_CLASSIFIED；633 MESSAGE_SEND_CONFIRMED；646 GREETING_RETURN_BACK_ACCEPTED |

原始文件保留在用户侧，仓库仅保存完整性指纹与业务语义。三个 environment.json 均标记 NOT_COLLECTED_NO_SYNTHESIS，Android 版本为 null；设备型号、ABI、安装时实际证书、安装前后版本快照和初始协议握手未采集或未包含在本次导出。版本配对、覆盖安装及另一包未被重装来自用户操作记录与 CI 来源，不伪称设备侧独立测量。三份 events.jsonl 均无 OCR_PLUGIN_COMPATIBILITY_VERIFIED / LEGACY_V1_BASELINE / versionCode= 记录；已观察真实识别功能正常，但不将初次握手日志标为已验证。

### 8.4 验收边界及持续保护

- PASS：三种 CI 交付模式、跨批次固定签名、版本递增与独立产物；用户实际双向独立覆盖更新及 OCR/AI 功能核心目标。
- 自动化保护映射：tools/ci/test_development_signing.sh（签名与交付元数据负向保护）、tools/architecture/test_pp_r09f_apk_delivery.py（交付路由及门禁）、app/src/test/java/com/freedom/ocr/OcrProtectionTest.kt（兼容协议、必要能力与最低主程序版本）。原有架构、动作安全、三条业务闭环及 CodeQL 检测保持不变。
- NOT_RUN / PENDING：专门的重启、强制停止/Binder death 后重连；协议改造前旧主程序与新版插件组合；设备侧错误签名、错误协议、最低主版本与缺失能力负向测试；可选诊断/raw 缺失及其他未单独核验的第 1–7 节项目；配置/数据保留专项对照；正式发布签名验收。自动化拒绝测试不能替代相应真机验证。
- 证据缺口：设备型号、Android/ABI、双包安装版本/证书与初始握手未独立导出；保留为待验证，不补造。已有非 OCR 异常不归因于签名或协议改造，也不认定已经修复。

结论：在长期开发签名一致、IPC 兼容、目标包版本递增的已验证范围内，两个 APK 无需同批构建或同版本号即可分别覆盖更新。核心验收归档不取消剩余检查清单，不作为全量业务回归或正式发布验收。
