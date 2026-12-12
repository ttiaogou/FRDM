# OCR-01 固定源复用差异记录

- Main 起始提交：`7eb60417ccd543f8b76839d6155f52eb79961c9e`
- 固定只读源：PP-DEV `b61a5b7eed16bdbefa381ceb5146ae64a2ac4412`
- 对照结论：固定源 31 个 API/插件文件全部纳入；下表中 Paddle 算法与插件运行逻辑逐字节保持固定源实现。共享协议包、生成身份、两个旧 capability namespace 及服务 Action 按任务书迁为 Freedom v1；API `minSdk` 从 26 调整为 23。另有协议注释更新，不改运行逻辑。
- 旧 `org.autojs` Binder descriptor 不兼容 Main v1；完整主程序与插件必须配套安装。category、引擎/模型名、AIDL 方法顺序、Parcel 写读顺序、字段、能力语义、尺寸限制、失败信号、版本判断及模型参数保留。

## `ocr-plugin-api/`（13 个固定源文件）

| 固定源相对路径 | Main 路径 | 差异处置 |
|---|---|---|
| `build.gradle.kts` | 同路径 | 构建适配：namespace 改为 `com.freedom.ocr.api`，minSdk 23；AIDL、JDK、编译目标不变。 |
| `consumer-rules.pro` | 同路径 | 命名适配：保留 Parcelable/AIDL keep 保护并改为 Freedom 包。 |
| `src/main/aidl/org/autojs/plugin/common/api/PluginInfo.aidl` | `src/main/aidl/com/freedom/ocr/api/common/PluginInfo.aidl` | 仅包名/路径改为 Freedom。 |
| `src/main/aidl/org/autojs/plugin/paddle/ocr/api/IOcrPlugin.aidl` | `src/main/aidl/com/freedom/ocr/api/IOcrPlugin.aidl` | 仅包名、导入及 DTO 命名空间改为 Freedom；方法与参数顺序不变。 |
| `src/main/aidl/org/autojs/plugin/paddle/ocr/api/OcrOptions.aidl` | `src/main/aidl/com/freedom/ocr/api/OcrOptions.aidl` | 仅包名/路径改为 Freedom。 |
| `src/main/aidl/org/autojs/plugin/paddle/ocr/api/OcrResult.aidl` | `src/main/aidl/com/freedom/ocr/api/OcrResult.aidl` | 仅包名/路径改为 Freedom；字段布局不变。 |
| `src/main/java/org/autojs/plugin/common/api/PluginCapabilityKeys.kt` | `src/main/java/com/freedom/ocr/api/common/PluginCapabilityKeys.kt` | 包名及旧产品域 capability 值改为 Freedom 域，键语义和字段保留。 |
| `src/main/java/org/autojs/plugin/common/api/PluginInfo.kt` | `src/main/java/com/freedom/ocr/api/common/PluginInfo.kt` | 仅包名/路径改为 Freedom；Parcelable 写读次序与字段不变。 |
| `src/main/java/org/autojs/plugin/paddle/ocr/api/OcrPerformanceDiagnostics.kt` | `src/main/java/com/freedom/ocr/api/OcrPerformanceDiagnostics.kt` | 仅包名改为 Freedom。 |
| `src/main/java/org/autojs/plugin/paddle/ocr/api/OcrPluginContract.kt` | `src/main/java/com/freedom/ocr/api/OcrPluginContract.kt` | 包名与 Main service Action 改为 Freedom v1；其他协议值、能力、信号和上限保留；更新协议注释。 |
| `src/main/java/org/autojs/plugin/paddle/ocr/api/OcrPluginDiagnosticWire.kt` | `src/main/java/com/freedom/ocr/api/OcrPluginDiagnosticWire.kt` | 仅包名改为 Freedom。 |
| `src/main/java/org/autojs/plugin/paddle/ocr/api/PaddleOcrOptionExtraKeys.kt` | `src/main/java/com/freedom/ocr/api/PaddleOcrOptionExtraKeys.kt` | 仅包名改为 Freedom；option key 保留。 |
| `src/main/java/org/autojs/plugin/paddle/ocr/api/PaddleOcrPluginCapabilityKeys.kt` | `src/main/java/com/freedom/ocr/api/PaddleOcrPluginCapabilityKeys.kt` | 仅包名改为 Freedom；能力字段和值保留。 |

## `ocr-plugin/`（18 个固定源文件）

| 固定源路径 | Main 路径 | 差异处置 |
|---|---|---|
| `build.gradle.kts` | 同路径 | 原样保留：签名配置、SDK 固定 revision/20 文件白名单、模型校验/打包任务及依赖版本。 |
| `src/main/AndroidManifest.xml` | 同路径 | 仅服务 Action 改为 Freedom v1；applicationId、WAKE、signature 权限与 category 保留。 |
| `src/main/assets/ocr-model-catalog.json` | 同路径 | 原样保留：固定模型 revisions、HTTPS、最小大小与 SHA-256。 |
| `src/main/java/com/freedom/ocr/plugin/OcrPluginService.kt` | 同路径 | 仅共享 API 导入、服务协议 identity 调整；请求边界、运行恢复、超时与错误分类保持固定源。 |
| `src/main/java/com/freedom/ocr/plugin/OcrPluginWakeActivity.kt` | 同路径 | 原样保留。 |
| `src/main/java/com/freedom/ocr/plugin/model/OcrModelManager.kt` | 同路径 | 原样保留。 |
| `src/main/java/com/freedom/ocr/plugin/runtime/OcrEngineHolder.kt` | 同路径 | 仅共享 API 导入改名；缓存键、推理和释放行为原样保留。 |
| `src/main/java/com/freedom/ocr/plugin/runtime/OcrEngineRecoveryGuard.kt` | 同路径 | 原样保留。 |
| `src/main/java/com/freedom/ocr/plugin/runtime/OcrImageFdDecoder.kt` | 同路径 | 仅共享 API 导入改名；FD/图片边界与超时原样保留。 |
| `src/main/java/com/freedom/ocr/plugin/runtime/OcrPluginDiagnosticRelay.kt` | 同路径 | 仅共享 API 导入改名；诊断协议与有界传输原样保留。 |
| `src/main/java/com/paddle/ocr/PaddleOCR.kt` | 同路径 | 原样保留。 |
| `src/main/java/com/paddle/ocr/engine/DetectionEngine.kt` | 同路径 | 原样保留。 |
| `src/main/java/com/paddle/ocr/engine/OCREngine.kt` | 同路径 | 原样保留。 |
| `src/main/java/com/paddle/ocr/engine/ORTSessionManager.kt` | 同路径 | 原样保留。 |
| `src/main/java/com/paddle/ocr/engine/OcrInferenceDeadline.kt` | 同路径 | 仅共享 API 导入改名；预算、watchdog、失败语义原样保留。 |
| `src/main/java/com/paddle/ocr/model/ModelConfig.kt` | 同路径 | 原样保留。 |
| `src/main/java/com/paddle/ocr/util/OpenCVUtils.kt` | 同路径 | 原样保留。 |
| `src/test/java/com/freedom/ocr/plugin/runtime/OcrPluginRuntimeProtectionTest.kt` | 同路径 | 全量保留 34 个 `@Test` 用例与原断言；仅适配 API 包名。 |

## 许可与模型依据

- 插件与 API 来源说明、MPL-2.0 全文及 PaddleOCR 集成说明置于 `docs/third-party/`；固定 PaddleOCR SDK 源 revision 与 Apache-2.0 LICENSE 由原 Gradle 任务获取并随插件打包。
- 2026-12-08 读取 Hugging Face 官方模型 API 元数据：`PaddlePaddle/PP-OCRv6_small_det_onnx`（revision `28fe5895c24fd108c19eb3e8479f4ab385fbfc62`）及 `PaddlePaddle/PP-OCRv6_small_rec_onnx`（revision `b8f84f0b80c529de40b4fbb3544b84fa7233a513`）均标记 `apache-2.0`。构建仍验证目录固定的 SHA-256 与最小大小；未修改模型参数。
- 本文件由逐项固定源对照生成；除上表明确的协议命名、Manifest Action、API minSdk 与注释差异外，算法及插件运行保护没有源码差异。

## PLG-S10 候选增量来源与许可闭合

- 核查基线：Main candidate `e25d7519ae49ce2ab3db147b9710b53a00be0448`，对应本表固定源记录及其 AutoJs6 上游 revision `b95b98b339c56ab12ba20b279d2b998eb6e2778c`、AutoJs6 Paddle plugin revision `522b2d4183de8963a070ec0f7b0db655d18c84e6`。此处复用已建立的逐文件差异资料；没有把移植后代码改名误判为独立重写。
- API 文件当前处置：AIDL/Parcelable（`PluginInfo`, `IOcrPlugin`, `OcrOptions`, `OcrResult`）继续保留，方法及字段顺序未改；`PluginInfo` 的通用 Parcel 字段、版本元数据、`variant` 和 `supportedAbis` 值继续保留以维持当前及已支持 v1 组合；仅不再填报 `AutoJs6 plugin API` collaborator（这不是实际产品协作声明）。当前 Main 不再用 ABI/variant 进行候选筛选。固定服务身份、插件版本、Paddle 引擎和协议所需能力仍由现有握手核验。`OcrPerformanceDiagnostics`, `OcrPluginContract`, `OcrPluginDiagnosticWire`, `PaddleOcrOptionExtraKeys`, `PaddleOcrPluginCapabilityKeys` 保留其仍在使用的协议/识别/性能/诊断职责，不作无证据的协议裁剪。
- 完整退役 API 源文件：`ocr-plugin-api/src/main/java/com/freedom/ocr/api/common/PluginCapabilityKeys.kt`。原 `NATIVE_PAGE_ALIGNMENT`、`SUPPORTED_ABIS` 两个通用插件筛选键在仓库中没有定义外消费者；Main 已不扫描/选择候选，OCR host 不读取键，插件没有生产性设置，因此删文件，不改 AIDL/Parcelable。独立 `PluginInfo.supportedAbis` 字段和值继续保留，不与已退役的 ABI 资产筛选混为一谈。
- 活跃移植来源继续明示：`PluginInfo` 与必要协议类型、`OcrPluginHost`, `OcrManager`, `OcrPluginInstaller`, `OcrPluginService`, 模型/引擎持有者、FD 解码与 relay 等仍为来源记录中的衍生或适配代码；S01–S09 的行为修改没有形成清洁室重写证据。PaddleOCR 的20个构建 allowlist 源文件来自其独立 pinned revision/Apache-2.0，不能计入 AutoJs6 删除量。
- 旧移植功能的当前状态已在 `docs/third-party/AUTOJS6-PLUGIN-PORTING-NOTICE.md` 明确区分：动态插件发现、候选管理、空闲解绑及识别请求重放等源自历史模式但已由此前阶段退役。AutoJs6 保留为源代码 provenance，不再作为产品 collaborator 元数据；有效许可证/来源记录没有删除或改写。
- 二进制通知接线：Main `app/build.gradle` 将 MPL-2.0 与 provenance notice 加入 Main APK；`ocr-plugin/build.gradle.kts` 将其加入插件 APK，同时继续获取、缓存并打包固定 PaddleOCR revision 的 Apache-2.0 LICENSE。独立软件包的实际 APK 内容须在 S10/S12 构建中检查，不用 Gradle 脚本声明代替打包证据。
- 保留 / 退役归类：已核对的 API 和插件源文件按本表既有逐文件路径维持 KEEP/适配；只有无消费者的通用 `PluginCapabilityKeys.kt` 标为 RETIRE。没有证据支持把剩余 MPL-derived source 标作独立实现；本次没有删除 MPL 声明。MPL source availability / 公开仓库匿名访问及正式 release signer 仍是未来正式发行前置条件，不在本候选分支发布或公开。
