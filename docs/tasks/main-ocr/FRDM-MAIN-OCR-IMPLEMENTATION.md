# FRDM Main — OCR 独立插件系统连续施工任务书

任务编号：MAIN-OCR-01  
目标分支：`main`；仓库：`ttiaogou/FRDM`  
施工执行者：Codex；复审：Chat  
任务性质：Main 首次建设；复用 PP-DEV 经实际使用验证的 OCR 核心，不整体迁移旧架构。  
本文件为专项施工任务，不替代 AGENTS.md，不授权范围外修改或擅自推送。

## 0. 施工基准与执行纪律

- 审计基准 Main：`6f648e9c010dcd35f94bc996496d404826b01380`。
- 固定复用源 PP-DEV：`b61a5b7eed16bdbefa381ceb5146ae64a2ac4412`。PP-DEV 仅供读取，严禁写入。
- 开工前同步远端 main，确认工作区干净、仓库和用户授权分支，记录实际起始 HEAD。若 Main 已前进，只核对本任务接入点的差异并保留其他有效成果；不得回退至审计 SHA 或覆盖其他施工。固定 PP-DEV 来源不得擅自替换。
- 实际阅读 Main 的 AGENTS.md、规则分片 00、01、11、12、13、14、15 及 `docs/audits/ARCHITECTURE-GOVERNANCE-POLICY.md`，读取职责表、台账、检查点及测试所有权登记；若确实触及其他规则主题，补读对应分片。不修改 AGENTS.md 和规则分片。
- 本任务触发首次核心模块边界与跨进程主干链路治理。沿用 Main 的治理四件套与测试登记，不复制 PP-DEV 历史台账、冻结规则或验收结论。
- 只做本任务必要的文件、逻辑、接口、测试和接线；拒绝过度设计、无关重构、通用插件框架、重复状态机、旁路与补偿层。不得以精简为由删减稳定性、安全校验或有效保护。
- 按 OCR-01 至 OCR-04 顺序连续施工。无需逐批询问或重新审计全仓；每批仅一次集中提交，不为小问题分散提交。遇到可独立完成的阻塞项，继续其他不受影响的工作，登记真实状态；遇授权、规范冲突或不能安全整合时不得擅自降级目标。
- 所有原有适用门禁、测试和工程规则保持有效。失败必须在对应责任位置修复；不得跳过、改预期、删断言、伪造报告或通过排除规则隐藏源码。

## 1. 最终交付目标与范围冻结

Freedom OCR 为单独 Android APK，可独立构建、安装、启用、禁用、更新、卸载，具有自己的版本、进程、模型和引擎资源。主程序可在未安装/禁用/卸载/插件异常情况下正常启动和使用非 OCR 能力。协议兼容、签名连续时，插件更新无需主程序更新。

OCR 的唯一业务能力：由外部提供图片及合法识别参数，输出文字行、坐标、置信度和现有支持的识别元数据；或者明确的失败/取消/不可用结果。保留真实空结果与失败的区别。OCR 不主动截图、不决定何时识别、不识别业务页面、不拥有业务状态、不进行业务恢复、不控制输入与发送。

本次明确不做：公共消息内容解析、Emoji/表情包识别和文字分离、消息语义质量判定、聊天气泡裁剪、AI 回复、私聊/招呼/动态/资料业务接入、旧业务样本及人工纠错归档、任何未来业务的预置调度、通用插件框架。Main 原有人工核验预览保留但不得展示虚假已接入状态；单图 OCR 测试结果的即时展示属于本任务。

## 2. 物理边界与状态所有权（施工目标）

```text
FRDM/
  ocr-plugin/      独立 APK：识别、模型、引擎、IPC 服务
  ocr-plugin-api/  轻量共享 AIDL、Parcelable、能力与诊断协议
  ocr/             Android library：宿主识别接口、发现绑定、安装管理及配置
  app/             既有界面、系统交互与观测接线
```

依赖只允许 `app -> ocr -> ocr-plugin-api`、`ocr-plugin -> ocr-plugin-api`；app 如需直接引用共享 DTO，可显式依赖轻量 API（或由 ocr 传递暴露），不得直接依赖插件 APK。`ocr-plugin-api` 不依赖其他项目模块或重型运行库；`ocr-plugin` 不依赖宿主、app、业务、手势、无障碍或 observation；`ocr` 不依赖 app、业务、手势或无障碍。观测由 app 接线，通过宿主最小诊断回调送入现有 Observation；不得使 OCR 运行取决于观测成功。

- 插件拥有模型目录、原生引擎与推理生命周期；宿主唯一共享管理器拥有 Binder 连接、请求代次、失效、绑定和空闲释放；插件启用配置由宿主专属设置存储唯一持有；安装与系统卸载由用户确认及 Android 平台决定，UI 不自行维护第二套真值。
- 外部识别调用保留请求取消/失效机制，但不得引入旧业务租约、页面指纹、业务代次或业务恢复决策。请求身份仅属于 OCR 调用，不是操作授权。
- 宿主构建配置不得反向引用 `com.freedom.BuildConfig`（属于 app）。用最少参数或模块自身配置传递真实宿主版本及发行目录 URL；不得伪造版本值或增建全局配置中心。
- 移除独立插件 APK 或关闭 OCR 后，不影响其他模块。工程层面删除 OCR 三个专属模块并移除 app/Gradle/Manifest/CI/登记等直接接线应能保留非 OCR 主程序构建能力；在临时工作树验证，不在 main 提交删除实验。

## 3. OCR-01：独立插件、协议及构建基座

### 3.1 明确复用文件（固定 PP-DEV SHA）

保留 `ocr-plugin/` 全部现行 18 个受版本控制的文件（14 个生产 Kotlin 源文件、Manifest、模型目录、Gradle、1 个插件运行保护测试文件），禁止携带 build 输出或旧历史实现。生产源码逐项如下，路径相对于 `ocr-plugin/src/main/java/`：

```text
com/freedom/ocr/plugin/OcrPluginService.kt
com/freedom/ocr/plugin/OcrPluginWakeActivity.kt
com/freedom/ocr/plugin/model/OcrModelManager.kt
com/freedom/ocr/plugin/runtime/OcrEngineHolder.kt
com/freedom/ocr/plugin/runtime/OcrEngineRecoveryGuard.kt
com/freedom/ocr/plugin/runtime/OcrImageFdDecoder.kt
com/freedom/ocr/plugin/runtime/OcrPluginDiagnosticRelay.kt
com/paddle/ocr/PaddleOCR.kt
com/paddle/ocr/engine/DetectionEngine.kt
com/paddle/ocr/engine/OCREngine.kt
com/paddle/ocr/engine/ORTSessionManager.kt
com/paddle/ocr/engine/OcrInferenceDeadline.kt
com/paddle/ocr/model/ModelConfig.kt
com/paddle/ocr/util/OpenCVUtils.kt
```

其他四个文件：`build.gradle.kts`、`src/main/AndroidManifest.xml`、`src/main/assets/ocr-model-catalog.json`、`src/test/java/com/freedom/ocr/plugin/runtime/OcrPluginRuntimeProtectionTest.kt`。

完整复用 `ocr-plugin-api/` 13 个文件：`build.gradle.kts`、`consumer-rules.pro`，及下列相对 `src/main/` 的 AIDL/Kotlin 文件：

```text
aidl/org/autojs/plugin/common/api/PluginInfo.aidl
aidl/org/autojs/plugin/paddle/ocr/api/IOcrPlugin.aidl
aidl/org/autojs/plugin/paddle/ocr/api/OcrOptions.aidl
aidl/org/autojs/plugin/paddle/ocr/api/OcrResult.aidl
java/org/autojs/plugin/common/api/PluginCapabilityKeys.kt
java/org/autojs/plugin/common/api/PluginInfo.kt
java/org/autojs/plugin/paddle/ocr/api/OcrPerformanceDiagnostics.kt
java/org/autojs/plugin/paddle/ocr/api/OcrPluginContract.kt
java/org/autojs/plugin/paddle/ocr/api/OcrPluginDiagnosticWire.kt
java/org/autojs/plugin/paddle/ocr/api/PaddleOcrOptionExtraKeys.kt
java/org/autojs/plugin/paddle/ocr/api/PaddleOcrPluginCapabilityKeys.kt
```

### 3.2 FRDM 产品及协议身份

执行以下命名映射，禁止两套协议并存；这是协议命名迁移，不是重写算法。

| 对象 | 原命名 | Main 目标 |
|---|---|---|
| 共享公共 DTO 包 | org.autojs.plugin.common.api | com.freedom.ocr.api.common |
| OCR AIDL/Kotlin 包 | org.autojs.plugin.paddle.ocr.api | com.freedom.ocr.api |
| OCR 服务 Action | org.autojs.plugin.PADDLE_OCR | com.freedom.ocr.action.RECOGNIZE |
| Category | paddle-ocr | 保持（技术能力标识，不是第三方产品身份） |
| APK applicationId | com.freedom.ocr.plugin | 保持 |
| 产品名称 | Freedom OCR 插件 | 保持 |
| WAKE Action | com.freedom.ocr.plugin.action.WAKE | 保持 |
| IPC 权限 | com.freedom.permission.BIND_OCR_PLUGIN | 保持 signature |

同步调整 AIDL 目录、包声明、跨包 import、Parcelable 名称、生成接口 descriptor、Gradle namespace、consumer-rules、Manifest queries/filters、测试及相关文档。保留原方法顺序、参数/结果字段、能力键、失败信号及数值、版本判定和 Parcel 读写顺序；仅对确实作为 AutoJs6 产品/协议身份的标识作一致替换，技术引擎/模型名与第三方归属声明不变。Main 新协议建立自己的 v1 兼容基线，不能宣称与 PP-DEV 旧 Binder descriptor 兼容；首次使用必须配套新版主程序和插件，拒绝旧协议而非回退。签名不匹配或版本不允许升级时明确提示，禁止自动卸载旧应用或降低签名安全。

### 3.3 完整算法构建链

原 `preparePaddleOcrSdk`、固定提交、20 个文件白名单及缓存、生成源码目录、许可证资产与预构建依赖必须保留。固定 PaddleOCR commit：`dab3fe35379033fdcb2d0e9572fac0b36c9a9ebf`。

```text
PaddleOCRConfig.kt, EngineConfig.kt
engine/OCREngineResult.kt, engine/RecognitionEngine.kt
model/OCRBox.kt, model/OCRError.kt, model/OCRResult.kt, model/OCRRunResult.kt
postprocess/BoxSorter.kt, postprocess/CTCDecoder.kt, postprocess/QuadTextCrop.kt
postprocess/QuadGeometry.kt, postprocess/DBPostProcessor.kt, postprocess/PolygonUnclip.kt
preprocess/RecPreprocessor.kt, preprocess/DetPreprocessor.kt
util/YamlUtils.kt, util/MathUtils.kt, util/ImageUtils.kt, util/BitmapUtils.kt
```

保留 `prepareBundledOcrModels`、模型目录三种文件（检测 ONNX、识别 ONNX、识别 YAML）、固定 revision、SHA-256、最小大小、缓存和私有目录原子安装。固定 PP-OCRv6 Small 模型必须随插件打包；首次识别无需访问模型源。禁止把模型或 ONNX/OpenCV 打进主 APK；保留 ONNX Runtime Android 1.21.1、OpenCV Android 4.9.0、Coroutines Android 1.9.0。禁止擅自升级算法、阈值、字典或推理配置。构建时需要网络与缓存属于已有实现的真实边界，不谎称构建完全离线。

保留插件全部本地适配算法及运行逻辑（包括检测输入尺寸参数与引擎缓存键的区别）。保留冷加载、热推理、无进展超时、原生退出与释放失败处理、watchdog 和独立进程恢复；不能用宿主重复重试替代插件自有恢复。

### 3.4 许可证与工程门禁

复用 `docs/third-party/AUTOJS6-PLUGIN-PORTING-NOTICE.md`、`MPL-2.0.txt`、`PaddleOCR-Android-Integration.md`，更新为 Main 真实路径、命名与改动，去除不再真实的旧业务描述，不去除原版权、许可证或来源提交。保留 PaddleOCR Apache-2.0 许可证及适用第三方声明，发行时落实 MPL 覆盖源码及修改的提供义务、适用许可证和 notices；核实固定模型与其分发许可。不得把复用源码声明为 FRDM 原创。核实生成的 PaddleOCR LICENSE/模型许可可随发行提供；缺失时登记发布阻塞。

Main 原有 Gradle：AGP 8.7.3、Kotlin 2.0.21、Gradle 8.9、JDK 17、compileSdk 35。沿用，若确有冲突须说明证据并作最小范围适配。Main app minSdk 23、targetSdk 34 保持；独立插件 minSdk 26、targetSdk 35 保持。共享 API 原 minSdk 26，须在核实无 API 26 专属加载/调用后使 API/宿主 library 能与 Main minSdk 23 正常合并；宿主对 API 23–25 在进入 API 26 路径前明确返回不支持，不得使用 tools:overrideLibrary 掩盖兼容问题或未经授权抬高 app minSdk。若无法安全适配，记录冲突，不伪装通过。

在新模块准入前，同步扩展 Main 唯一检测器 `tools/architecture/verify.py`、现有适用架构测试及 `docs/audits/TEST-OWNERSHIP-LEDGER.json`，建立 A01 模块边界与 API/模型隔离、A08 必要安全保护；本任务允许建立确有独立保护缺口的 OCR 测试落点，仍须满足第15节的职责归类。不得复制 PP-DEV 整套工具。

### 3.5 阶段验收与提交

- 插件 API AIDL 生成成功；API 与插件编译、插件运行保护测试通过；插件 APK 实际生成，检查模型/第三方资源位于插件 APK。
- 对照固定源生成文件清单与本地算法源码，形成逐文件差异记录（原样/命名/构建适配）；任何算法或稳定性行为差异都必须明确证据，不得无意改变。
- 现有 Main 架构门禁及受影响回归通过；未执行不得写 PASS。
- 集中提交：`OCR-01: establish standalone Freedom OCR plugin and protocol`。

## 4. OCR-02：宿主接口、插件管理与稳定性闭合

### 4.1 明确复用清单

将 PP-DEV 的下列文件移入 Main 专属 `ocr/` Android library。源路径前缀为 `app/src/main/java/com/freedom/`，目标按 `ocr/src/main/java/com/freedom/ocr/` 放置（设置存储归 OCR 专属范围）。

| 源文件 | 施工裁决 |
|---|---|
| ocr/OcrManager.kt | 保留进程共享管理器、识别入口、FD 传输、绑定复用、请求代次和恢复；仅剥离旧观测及业务上下文 |
| ocr/OcrPluginHost.kt | 保留发现、签名、显式绑定、兼容性、代理验证、注册释放、重连、唤醒门禁；改协议及配置来源 |
| ocr/OcrLifecycleStateMachine.kt | 保留 OCR 自有状态、失败分类及重试边界；不继承业务恢复状态 |
| ocr/OcrPluginInstaller.kt | 保留发行目录解析、ABI 选择、HTTPS、下载、包名/版本/SHA/签名校验、系统安装；改配置与 FileProvider 接线 |
| ocr/OcrPluginSelection.kt | 保留选择策略及能力匹配；改协议引用 |
| ocr/OcrPluginDiagnosticChannel.kt | 保留有界 FD 诊断流、终止帧及缺失诊断；改为最小宿主回调 |
| data/OcrPluginSettingsStore.kt | 迁入 OCR 专属目录，保留启用状态唯一来源 |

### 4.2 具体外部依赖剥离

- `OcrManager.kt`：原 `RunDiagnosticsManager`、`BusinessCycleOrigin`、`OcrObservationContext` 及直接记录旧运行输入的调用（固定源 405 行附近）不得迁移。保留请求/尝试身份、原始来源绑定和迟到事件不误关联的语义；使用调用方显式可选的最小关联信息，不查询当前业务运行状态。
- `OcrPluginDiagnosticChannel.kt`：原 `open(diagnostics, runId, ...)` 及 `RunLogLevel` 依赖替换为 OCR 自身最小诊断字段/回调，保留协议解码、限流、终止及缺失提示，不建立新日志存储。
- `OcrPluginHost.kt` 原 `com.freedom.BuildConfig.VERSION_CODE`、`com.freedom.data.OcrPluginSettingsStore`；`OcrPluginInstaller.kt` 原 `com.freedom.BuildConfig.OCR_PLUGIN_CATALOG_URL` 与 AndroidX FileProvider：按新模块归属及宿主真实配置适配。AndroidX 依赖仅在需要的模块引入，优先保留旧经验证版本 1.15.0 并核对 API 23 兼容。
- `OcrLifecycleStateMachine.kt` 的 `requiresFreshOcrObservation()` 等语义允许保留为“调用方应提供新的有效输入”的 OCR 错误提示，不得自行触发业务截图、任务恢复或消息重放。
- 保留宿主请求超时、FD 容量、调用取消/失效、连接代次、真实安装 revision 变化验证、Binder 死亡/失效/重连、绑定释放 exactly-once、签名信任、空结果区别、独立冷/热超时与失败分类。不得用 catch-all 重试或假成功遮蔽异常。
- 普通后台识别、预检、自动恢复不得主动启动 Activity。保留只有明确用户发起的 OCR 操作且处于合法前台状态时才允许的有限 wake 授权（不可泄漏至下一请求），不恢复旧业务运行启动流程。
- 公开最小宿主调用面：图片+识别选项、取消/失效、原有结构化文字行结果/类型化异常、插件可用状态、管理操作。基于现有 `OcrManager`/`OcrPluginHost`/`OcrPluginInstaller`，禁止额外再包一套同职责 manager/facade。调用为阻塞时必须明确后台线程契约；无条件后台自启动识别不在范围内。

### 4.3 安装、更新及卸载真实闭环

- 在 OCR 宿主 library 或主程序唯一 Manifest 接线处声明最小必需权限、`signature` 自定义权限与 uses-permission、包/Action/Category 查询、不可导出的 FileProvider 及最小路径授权。参考 PP-DEV `app/src/main/res/xml/ocr_plugin_file_paths.xml`（仅 OCR 私有 APK/缓存路径），禁止共享根目录；插件 service/wake 保留签名权限。系统安装和卸载使用用户确认，不静默操作。
- 发行目录按 `OcrPluginInstaller.parseCatalog()` 真实格式：`schemaVersion: 1`，`plugins[]` 含 `packageName`、`pluginId`、`title`、`engine`、`variant`、`releases[]`，发行项含 `versionName`、`versionCode`、`apkUrl`、`sha256` 或 `apkVariants[]`（abi、apkUrl、sha256）。PP-DEV `docs/ocr/release-manifest.example.json` 是旧单发行格式，只可参考，不能直接供安装器使用。
- 提供真实格式的示例/发行配置，构建工件生成对应包名、版本与 SHA-256。在线安装/更新必须使用经授权实际 HTTPS 目录和 APK URL；不虚构地址、不把 Actions 临时工件链接当作稳定公开发行地址、不擅自上传到外部平台、不提交密钥。没有真实配置时仍可完成安装器实现、测试夹具及本地安装验证，在线发行标为 BLOCKED，并列出具体待配置值。
- 维持插件独立 versionCode/versionName，升级时与历史已安装版本、签名、协议兼容策略一致。可信签名匹配仍需 Android 更新规则满足；版本降级/旧签名不匹配/目录错误/校验错误/网络异常不得覆盖已验证文件或假报安装成功。扫描真实安装状态刷新 UI，系统安装器已打开并非安装完成。
- 启用/禁用须作用于唯一宿主配置；禁用后新请求拒绝、旧连接和迟到结果安全失效，重新启用后按真实状态发现；卸载、更新、重新安装及系统禁用后应重新核对状态、释放无效代理，不能沿用旧 Binder。

### 4.4 阶段验收与提交

- `:ocr:assembleDebug`、宿主行为/安全测试通过；app 依赖轻量宿主及 API，能够独立组装，不必触发插件模型/引擎构建（验证 Gradle 任务图及 APK 内容）。
- 典型路径：未安装、禁用、签名/协议拒绝、正常识别、连续请求、断线恢复、超时取消及迟到结果拒绝都有明确结果；验证 API 23–25 不触发高版本接口。
- 确认无旧业务与旧诊断类型引用，无重复所有者，无主程序反向依赖。
- 集中提交：`OCR-02: integrate independent OCR host and plugin management`。

## 5. OCR-03：Main 现有界面与统一观测接入

接入 `app/src/main/java/com/freedom/ui/ocr/OcrPreviewScreens.kt`；保留 `UiHost.kt`、`SettingsMenu.kt` 现有入口与视觉结构，必要的系统回调由 `MainActivity.kt`/现有 UI 宿主接线。不得整体复制 PP-DEV 2852 行 MainActivity 或重建设置页。

参考固定源 PP-DEV `MainActivity.kt`：`showOcrPluginManager()`（494行）、`launchOcrImageTest()`（1133行）、`runOcrImageTest()`（1144行）、`showOcrPluginActions()`（1463行）、`downloadAndInstallOcrPlugin()`（1537行）、`resumePendingOcrPluginInstall()`（1562行）。仅参考实现中 OCR 独立管理与图片测试路径，业务启动、监控、样本归档路径禁止迁入。系统卸载参考原 `ACTION_DELETE`（1505行附近）。

- 管理界面显示实际安装、启用、版本、兼容性及可获取版本，提供扫描、安装/重新安装、更新、禁用/启用、卸载及真实失败原因。无发行目录或网络失败时显示真实不可用原因，已安装可用插件不因在线目录缺失被误报失效。
- 测试 OCR：用户选择图片（系统文档选择器，最小 URI 授权），有界解码，后台识别，显示文字、坐标/置信度或现有支持的结果信息，以及明确无文字/错误/取消；完成后释放资源。原图不自动上传，不新增长期聊天样本仓库。离开界面/取消/重建不得发布过期 UI 结果。
- 连接验证使用真实本地 Binder 握手，不将其误称为网络 OCR。测试入口与管理入口使用同一宿主连接所有者；不新增 OCR 自动运行或业务接入。
- 保留现有人工核验界面入口的实际未接入提示，避免示例样本冒充真实结果；不施工聊天样本保存/纠错等模块。
- Main `observation/api/Observation.kt` 已提供 `Observation.submit(ObservationRecord)`，由 app 接线至现有 process observation。使用结构化来源/事件、请求 ID、尝试、时间、阶段、结果、异常分类、耗时及可用关联；无业务上下文就真实缺省，不补造任务 ID。保留旧诊断流完整性语义（终止帧、丢失记录、耗时字段）；不记录原始图片、识别正文、路径中隐私数据或任意远端异常文本。观测失败、容量拒绝不得影响 OCR 成功/失败语义，不建设第二套导出；通过 Main 现有导出验证 OCR 诊断可见。无实际业务页面故障时不得伪造截图、节点树或业务事件。

阶段验收：界面接线、识别测试、安装回调、刷新、取消、错误呈现及观测独立性通过适用测试；保持现有其他 UI 和导出行为；无法实机操作的验证登记 NOT_RUN，不以静态检查替代。

集中提交：`OCR-03: connect OCR management UI and unified observation`。

## 6. OCR-04：测试体系、CI、独立交付和最终核验

### 6.1 测试复用规则与精确迁移边界

- 插件 `OcrPluginRuntimeProtectionTest.kt` 全量保留（固定源约 655 行），仅允许包名、编译适配；保护冷/热预算、原生终止阻塞、迟到成功、释放失败、引擎缓存键、超时与 watchdog 的原有断言。禁止为了通过删除测试。
- 旧宿主 `app/src/test/java/com/freedom/ocr/OcrProtectionTest.kt`（约 3005 行）是混装文件，禁止整文件复制。对下列源位置的所有实际测试、夹具和断言建立“源用例 → Main 用例/原断言 → 保留/等效/不属范围 → 证据”映射；不需要再次全仓审计。行号为固定源定位，不是可删除范围的机械判断：
  - 400–453：请求诊断身份、前台 wake 门禁；保留通用身份/授权语义，旧业务 run-start 夹具不迁移。
  - 454–741：独立诊断 drain、安装 revision、系统禁用、绑定释放、协议兼容、安全能力、诊断丢失；保留 OCR 通用保护。旧全局导出/独立封存（475、594 附近）用 Main 现有导出和真实诊断关联的等效证据，不移植旧归档机制。
  - 742–836：完整 OCR 生命周期、绑定期间超时、图片传输失败、连接复用、失败分类；保留。
  - 921–949、962–1019：选择策略、超时信号、失败分类、签名集；保留。新协议测试旧 descriptor 拒绝，独立宿主/插件版本兼容保持；旧协议兼容断言按本任务明确废止的协议身份改为相应正反契约，不弱化安全。
  - 1429–1569：绑定注册/释放、状态转换、选择策略等宿主保护；保留其所有适用断言。
  - 1570–1718：性能诊断和发现报告的完整测试；保留并适配。
  - 2936–2982：类型化信号和恢复决策；保留 OCR 自身部分。
  - 76–399、837–920、950–961、1020–1428、1719–2935、2983–末尾主要为消息识别/气泡/AI 准入/批次/样本与业务语义。默认不迁移；若其中夹有独立的 OCR 宿主安全断言须提取，不把业务断言迁到 OCR。排除理由逐用例记录，不能以文件名或行范围直接认定全部无关。
- 本任务只要求核实上述已定位的混装测试文件及新实现的必要差异，不再要求全仓推理；逐断言映射是第一批审计尚未完成的证据工作，随施工完成，不得省略或把混装业务测试整体带入 Main。
- Main 现行 B07 OCR、A01 模块依赖、A05 生命周期恢复、A08 IPC/安全、A09 观测、A10 工程交付按主职责归属，单用例只登记一次，跨职责关联。已有测试文件优先补充；确有独立保护职责才新增对应文件，不按施工批次拆文件。更新 `TEST-OWNERSHIP-LEDGER.json` 及 `verify.py` 的实际报告准入，不降低既有门禁。
- 独立保护至少覆盖：真实空结果；API 23–25 不支持；无插件/禁用/卸载/更新；错误签名、包名/版本/哈希、协议及能力拒绝；图片/FD 非法输入及上限；取消/超时/迟到/重连；原生恢复；诊断终止和丢失/隐私；识别不依赖观测；主 APK 无重型 OCR 依赖。已有等效测试则复用，不重复新增断言。

### 6.2 禁止迁移对象（反向核验清单）

以下路径以 PP-DEV 固定 SHA 为基准，禁止直接复制或以改名隐藏：

```text
app/src/main/java/com/freedom/adapters/social/momo/shared/read/
  MomoChatMessageOcrProcessor.kt
  MomoChatOcrCandidateMapper.kt
  MomoChatOcrResult.kt
  MomoOcrCropGeometry.kt
  MomoOcrQualityPolicy.kt
  MomoOcrSampleMetrics.kt
  MomoOcrTextProjector.kt
  MomoOcrVisualSymbolGuard.kt
  OcrBatchAdmissionGate.kt
business/src/main/kotlin/com/freedom/features/aireply/domain/message/
  OcrContentToken.kt, OcrTextProjection.kt, OcrUncertaintyMarkers.kt
business/src/test/kotlin/com/freedom/features/aireply/ai/BusinessOcrContextProtectionTest.kt
app/src/main/java/com/freedom/data/OcrReviewStore.kt
app/src/main/java/com/freedom/application/ports/OcrReviewRepository.kt
app/src/main/java/com/freedom/adapters/social/momo/MomoChatSessionSampleStore.kt
app/src/main/java/com/freedom/application/ports/SessionSampleArchivePort.kt
app/src/main/java/com/freedom/ui/logs/SessionSampleArchiveManager.kt
```

其他禁入：旧 `RunDiagnosticsManager`/`RunDiagnosticsPort`/`BusinessCycleOrigin`/`OcrObservationContext`，旧业务任务、AI、无障碍截图适配、旧监控与发送授权、历史 JSON IPC、双协议兼容层、PP-DEV 测试检测器与历史治理台账、整份旧 app Gradle、Manifest、MainActivity、工作流。保留第三方来源文档中真实历史描述不算运行残留；不得为消灭来源字样删除许可。

### 6.3 CI：复用 Main 现有工作流

现有 `.github/workflows/gesture.yml` 中 `build-ocr-plugin-apk` 当前 `if: ${{ false }}`，且未上传插件工件。完成实际模块及保护后，在现有工作流中启用 OCR job，补齐测试、构建、签名、工件上传和适用安全验证；不新建平行 OCR 工作流，不复制 PP-DEV 工作流整份，不改变无关 Job 结构和门禁。CodeQL 当前整体禁用：按 Main 现行策略补齐 OCR 编译输入及适用安全验证；若正式发布依赖尚未启用的安全门禁，登记 BLOCKED，不伪报通过，不擅自变更全仓 CodeQL 策略。

- 保留已有 Gradle 测试/架构 Job；加入宿主、插件及 API 适用测试任务和报告路径，保持真实 `--gradle-results` 校验。沿用 Gradle 8.9/JDK17/SDK35。
- 恢复/配置固定 PaddleOCR 源码与模型缓存，键包含固定构建配置、模型目录；缓存命中仍执行现有模型哈希校验。失败不得跳过模型构建。
- 采用同一可信开发签名；参考 `PP-DEV/tools/ci/development-signing.sh`（必要片段），在 Main 原位置或确有必要的唯一工具中接线。两 APK 如在独立 runner 构建，必须使用同一已配置开发证书；无固定证书时可在同一受控 runner 生成配套调试构建以验证当前配套，但不能宣称跨运行版本可更新，不能将不配套的 APK 当成已验证工件。跨次更新/正式发行需稳定签名与版本连续性。
- 使用 `apksigner verify --print-certs` 验证两个 APK 的证书摘要确实一致（不能只各自显示“签名有效”）；必要时复用现有 Job 的 artifact/验证步骤，只有实际成对核验后才能标记配套交付。禁止发布未通过门禁的 APK 为正式版本。
- 上传独立主 APK、独立 OCR APK、测试报告与配套签名/版本证据；工件命名可沿用现有 Main 风格，OCR 文件明确区分。正式发布条件按 AGENTS 15；设备未测时只可标为候选验证工件，不冒称正式交付。

### 6.4 本地及 CI 命令（按实际注册模块/任务补齐）

```bash
python3 -m unittest discover -s tools/architecture -p 'test_*.py'
python3 tools/architecture/verify.py
./gradlew --no-daemon :gesture:testDebugUnitTest :accessibility:testDebugUnitTest :observation:testDebugUnitTest :app:testDebugUnitTest :ocr:testDebugUnitTest :ocr-plugin:testDebugUnitTest
./gradlew --no-daemon :ocr-plugin-api:assembleDebug :ocr:assembleDebug :app:assembleDebug :ocr-plugin:assembleDebug
python3 tools/architecture/verify.py --gradle-results
```

另执行原工作流要求的所有现有 assemble/test/safety 步骤，及 API 模块若新增测试后的实际任务；不得以本段简化命令替代现有完整门禁。保存真实退出码、测试计数、报告路径、APK 大小及 SHA-256/签名。检查 Gradle dependency graph、主 APK zip/DEX/native/assets 与插件 APK 内容，证明主 APK 无 PaddleOCR SDK、ONNX Runtime/OpenCV 原生库及模型；验证 `:app:assembleDebug --dry-run` 不包含 `:ocr-plugin` 的模型下载/构建任务。

### 6.5 真实设备与独立管理验收矩阵（缺设备如实 NOT_RUN）

| 编号 | 必须执行的场景 | 通过标准 |
|---|---|---|
| D01 | 仅安装主 APK | 主程序正常启动，现有非 OCR 能力正常；OCR 明确未安装 |
| D02 | 安装可信配套插件 | 管理页发现真实版本；握手成功，启用状态正确 |
| D03 | 断网、首次加载固定模型，测试真实中文图片 | 识别成功；模型来自插件资产，无模型源网络依赖；返回文字行、位置及置信度 |
| D04 | 多尺寸连续识别、无文字图、损坏/超限图 | 正常结果、空结果、失败可区分；引擎正确复用，资源有界 |
| D05 | 取消、超时、插件进程终止及重新连接 | 主程序不崩溃，不发布迟到结果；后续合法请求可恢复 |
| D06 | 禁用、重新启用 | 禁用时拒绝识别并安全失效；重新启用后正常识别 |
| D07 | 仅更新插件 APK（同签名、较高 versionCode、协议兼容） | 主程序 APK/版本不变，刷新真实版本并重新识别；插件版本与主版本独立 |
| D08 | 卸载插件、再次安装 | 主程序正常；旧 Binder 不再可用；重新安装后恢复 |
| D09 | 不可信签名/旧协议/不支持能力及低 Android 版本 | 明确拒绝，不出现崩溃/绕过；API 23–25 主程序可运行 |
| D10 | 实际配置的 HTTPS 发行目录安装/更新 | 验证包名、版本、ABI、哈希及签名，系统用户确认；失败不污染已验证缓存 |
| D11 | 导出既有统一观测 | OCR 请求/故障信息可关联；无识别正文或伪造业务状态；观测异常不阻断识别 |

D07 需要真实两个可升级签名一致的插件版本；没有旧/新配套工件或固定签名不得用“重新安装同版本”代替。D03/D05 等真实设备现象不能用 JVM 单测冒充。必要时用同一固定测试签名生成两个版本进行验收，不把临时测试版本伪装成正式发行。

### 6.6 最终剥离反证及差异核验

- 静态确认三个模块专属、无旧业务类型、无 `org.autojs` 运行协议引用（第三方许可说明除外）、无旧协议入口；生成 AIDL、合并 Manifest、混淆规则、源码/测试/CI 路径一致。
- 在独立临时工作树中移除 OCR 三模块及明确 app 依赖/UI接线/manifest权限/CI/准入登记，验证原 app 非 OCR 编译与适用架构回归。保留最小移除调用点及证据；不把模拟删除提交到 main。
- 对照固定 PP-DEV 基准输出逐文件原样复用/适配清单；全部算法、模型及保护的差异必须能解释为本任务需要，不接受无意义重构。检查主 APK 体积与 OCR APK 资产隔离，不承诺任意体积数字。
- 更新 Main 治理四件套及现有测试登记：记录实际职责、边界、状态所有权、基线、实际验证与剩余限制。只核销已验证事项，设备未验收或发行配置缺失继续保留，不继承 PP-DEV PASS。
- 阶段集中提交：`OCR-04: verify OCR independence and integrate CI delivery`。

## 7. Git 与最终交付判定

- 每阶段完成并验证后一次提交，记录提交 SHA。最后重新 fetch 远端 main，检查分叉；安全整合其他有效成果后重新执行受影响的全量门禁。禁止 force push、禁止非授权分支写入、禁止把审计源 PP-DEV 当施工分支。
- 获得用户明确远端推送授权后正常 push 到 main，重新读取目标分支中所有变更文件并核对文本完整性、编码、实际差异和 HEAD；确认本地与远端 HEAD 一致，检查该 SHA 对应实际 CI。无推送授权只报告本地成果及待推送状态，不擅自提交远端。
- 输出一个集中交付报告：起止 HEAD、阶段提交、实际文件及变更原因、复用清单差异、逐断言测试映射、命令/CI/工件链接、签名及 APK 证据、删除模拟、设备矩阵及待办，列出任何未经预期的差异或外部条件。
- 最终状态只允许 `OCR_PASS`（全部必要编译、测试、适用安全门禁、签名、工件、远端与真实设备/发行路径均满足本次目标）或 `OCR_BLOCKED`（列明具体未满足项、已经完成部分与实际证据）。可以说明“源码施工完成/CI通过”，但缺必要实机、在线目录、固定签名、正式门禁、授权或远端确认时不得声称 OCR_PASS。PENDING、NOT_RUN、BLOCKED 用于单项状态，不等于 PASS。

## 8. 启动提示词（交给 Codex）

> 在 `ttiaogou/FRDM` 的 `main` 分支执行 MAIN-OCR-01。先完整阅读 Main AGENTS.md 及任务书要求的规则，核对 HEAD 和工作区，严格依据本任务书连续完成 OCR-01～OCR-04，按阶段一次提交，禁止修改 PP-DEV。复用固定 PP-DEV 的稳定 OCR 核心，改用 FRDM 产品及通信身份，保留算法、稳定性保护与第三方许可；只做 OCR 独立插件、宿主、现有界面及统一观测的必要接线，不施工消息解析、表情分离或具体业务。完成现有测试/CI/签名/独立性验证和治理登记；按实际证据报告 OCR_PASS 或 OCR_BLOCKED，未经明确授权不得远端推送。不逐阶段询问，不额外开展全仓审计，不扩大范围。
