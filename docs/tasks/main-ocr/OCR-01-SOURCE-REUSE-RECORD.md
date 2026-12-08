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
