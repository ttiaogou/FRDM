# Main 插件管理与 OCR 运行体系精简施工检查点

## 基线与权限

- 目标仓库：`ttiaogou/FRDM`
- 基线：`25f3abcf775ea1cc28f3a19dd287ee74f1b34eec`
- 候选分支：`codex/plg-main-20261212`
- S01 提交：`b26f060c3f06616522f343cdb0fd8456562de9d5`
- S02 提交：`443da19eee1605eb97b744b2f53dd5bbfb56cdc5`
- S03 提交：`e87b153d2e29afba2fcb536f6888faa47676de79`
- S04 提交：`44f99929414c823109dd046ef8e036f47cde6d92`
- 本次接管基线：`1df71c2a9d3bbc0e381353ac46f8bdc36d4ba961`；最新候选以包含 PLG-F01 记录的提交为准，历史 S12 及 R1/R2 验证见下文。
- 本检查点仅记录该候选工作区的施工；未获授权合入 `main`，未发布 GitHub Release。

## PLG-S01｜固定插件登记、安装管理与发行契约

### 当前实现与直接改动

- 生产插件身份固定为包名 `com.freedom.ocr.plugin`、ID `freedom-paddle-ocr-pp-ocrv6-small`。发行元数据只接受 schema 1 中唯一登记项及单个最新版本字段；未登记身份、重复插件、历史版本数组、ABI 变体、非 GitHub HTTPS 下载地址、错误版本和 SHA-256 均拒绝。
- 移除了 ABI 分支、多历史版本排序、目录离线缓存与失败时使用旧缓存的回退。离线时仍独立扫描 Android 已安装/可用状态；在线发行元数据失败时当前界面清空版本信息并显示错误，不把旧版本标成最新。
- 保留 APK 包名、版本名/版本码、防降级、宿主签名集合、SHA-256、下载容量、HTTPS、连接/读取超时及原子临时文件校验。下载重定向现在只允许 HTTPS GitHub Releases 及其资产域名。
- Android 安装/卸载仍由系统确认。安装改为请求系统结果；结果回传后删除临时 APK 并重新读取系统插件状态。未知来源许可页面开启前删除尚未提交给安装器的 APK。进程异常遗留 APK 在后续下载时按 48 小时上限清理；未完成系统结果前不会主动删除安装器正在读取的文件。
- 没有增加 APK 文件选择 UI；用户外部手动安装仍由 Android 系统处理，界面返回时重新读取系统状态。安装管理路径不触发 OCR 识别请求。
- CI 候选元数据输出切换到固定最新版本结构，且限定可信 GitHub Releases URL。没有创建或发布正式 Release。

### 退役及验证

- 退役：`OcrPluginRelease.apkVariants` / `assetForDevice()`、`OcrPluginCatalogEntry.releases` / `latestRelease`、多版本与候选筛选、持久化旧目录缓存、失败时旧发行数据回退。
- 新增测试覆盖固定身份与最新版本解析、拒绝未知/多版本/ABI 结构、缺字段/非法哈希/不可信地址及空目录。
- 验证：`:ocr:testDebugUnitTest` 42 项通过；`:app:compileDebugKotlin` 通过；架构 Python 测试 49/49 通过；`tools/architecture/verify.py` 通过；TEST-OWNERSHIP-LEDGER JSON 与 `git diff --check` 通过。
- NOT_RUN：Android 真机系统安装、拒绝/取消、外部手动安装后状态回读、断网状态、私有/匿名发行资产访问、稳定签名及正式 Release。当前 Main 没有正式 GitHub Release 资产，候选工作流产物不作为正式发布。

### 下一施工位置

- PLG-S02 完成：`OcrPluginHost.queryOcrService()` 使用固定 `ComponentName` 与 `PackageManager.getServiceInfo()`（含 Android 33+ Flags API 差异）；`app/src/main/AndroidManifest.xml` 登记 OCR 包可见性。不存在未知服务枚举或候选列表。
- 管理页安装查询改为 PackageManager 版本读取，当前连接状态只读 `OcrManager.hasHealthyConnection()` 并复用现有连接验证，不创建新 Binder。退役 `OcrPluginDiscoveryReport`、`discoverInstalled*` 管理 API、临时探测连接、扫描候选计数及 `OCR_MANAGEMENT_SCAN_*` 事件。
- 连接路径继续执行导出/启用状态、权限、签名、Binder 与 `PluginInfo` 协议/能力核验；未安装、组件缺失、禁用、权限拒绝、协议不兼容仍保留各自的真实失败类型。固定组件查询由主绑定路径使用，业务连接保持唯一持有。
- 验证：`:ocr:testDebugUnitTest` 42/42、`:app:testDebugUnitTest` 46/46、`:app:compileDebugKotlin` PASS；架构 Python 50/50 PASS；`tools/architecture/verify.py` PASS；Manifest、ledger JSON、`git diff --check` PASS。原架构检测对 `scan-*` 管理事务的两条断言已证实只保护已退役扫描入口，已改为拒绝旧扫描 API/事件回归，并新增固定 ComponentName/包可见性门禁。
- NOT_RUN：设备上已安装/禁用/服务缺失/权限不符/协议不兼容/更新重装状态矩阵；通过正式 CI 的候选分支结果。
- 下一施工位置：PLG-S03，保护启动唤醒与连接生命周期，退役五分钟空闲解绑的完整方法、状态、计时器和专属诊断；保持历史已验证启动行为。
- 不重复实施：S01 固定发行契约和系统安装回执；S02 固定组件查询与唯一连接拥有者。

## 后续阶段记录

## PLG-S04｜有限连接恢复与失败请求重放退役

- 退役 `MAX_REQUEST_ATTEMPTS=2` 原请求循环、`RETRY_CURRENT_REQUEST` 与旧输入重放分支；单次识别最多调用一次 `detect()`。Binder/识别失败如实返回，调用方需要时自行取得新观察后再提交新请求。
- `OcrPluginBinding` 现向既有唯一 `OcrManager` 报告 Binder death、ServiceConnection 断线、binding death/null binding；记录故障时 proxy generation，避免恢复线程错过快速 Android 自动重连。无识别请求时也能启动同一恢复流程。
- 恢复优先等待并验证 Android 已建立的新 Binder；否则关闭失效注册并使用现有 `OcrPluginHost.bindPlugin()` 的有界绑定流程。预算常量保持原值：最多 2 次、每次连接等待最多 8 秒、重试间隔 400ms；Host 请求总预算沿用 `MAX_HOST_REQUEST_BUDGET_MS`。永久条件不进入重复重绑。成功以真实 Binder/PluginInfo 重新核验为准，不等新的识别成功。
- 恢复中没有健康 Binder 时的新请求返回 `BUSY_DEFERRED`，不排队；恢复完成/失败后后续新请求可独立尝试。模型、原生推理、图片传输等非连接故障不会仅因请求失败而释放健康 Binder。旧连接代次、关闭、请求取消与恢复任务身份继续隔离。
- 更新测试登记：OCR 宿主 43/43、App 46/46；`:ocr:testDebugUnitTest :app:testDebugUnitTest :app:compileDebugKotlin` PASS。架构 Python 51/51 PASS，`tools/architecture/verify.py` PASS，TEST-OWNERSHIP-LEDGER JSON 和 `git diff --check` PASS。
- 提交：`44f99929414c823109dd046ef8e036f47cde6d92`。NOT_RUN：Android 真机空闲断线、在途断线、Binder death、达到恢复上限及后续新调用恢复矩阵。
- 下一施工位置：PLG-S05，核查宿主与插件两侧请求准入、取消及真实执行槽所有权；不重复施工 S04 的连接恢复。
- 不重复实施：S01 固定发行契约，S02 固定服务查询/身份核验，S03 启动唤醒保护及空闲解绑完整退役。

## PLG-S05｜非等待单请求准入、取消及资源安全

- 宿主识别入口复用既有 `OcrOperationGate.acquire(0L)` 非等待准入（已由 S04 物理执行槽与无重放闭环保护）；本阶段未增加第二个宿主调度机制。
- 插件 `OcrPluginService.detectInternal()` 和 `recognizeText()` 现在共用单一原子请求槽。并发 Binder 请求在读 FD/解码前返回稳定 `REQUEST_BUSY_SIGNAL`；拒绝路径关闭其接收的 `ParcelFileDescriptor`。已准入请求在图片解码、识别及 Bitmap 清理全部结束后才释放槽。退役 `synchronized(imageRequestLock)` 隐式等待队列。
- 宿主将精确插件 BUSY 信号映射为 `BUSY_DEFERRED`，包括 Binder 封装后的末尾稳定信号；该结果不改变连接状态、不触发恢复或故障分类。任意错误文本不会匹配该信号。
- `cancelRequest()` 仍使该请求代次失效并唤醒调用者，但不退休健康 Binder。物理线程仍持有原操作槽和 Binder call lease，直到同步跨进程调用真实返回；取消不能释放被占用槽并启动并发推理，迟到结果仍被丢弃。真实物理连接故障在现有责任路径处理。
- 验证：`:ocr-plugin:testDebugUnitTest` 39/39（含原生恢复保护 22 与插件运行保护 17）；`:ocr:testDebugUnitTest` 43/43；`:app:testDebugUnitTest` 46/46；`:app:compileDebugKotlin` PASS。架构 Python 51/51 PASS，`tools/architecture/verify.py` PASS；ledger JSON 和 `git diff --check` PASS。架构突变测试覆盖移除非等待准入、取消退休 Binder、BUSY 错误映射和插件槽/释放路径。
- 提交：`3632d679e70f59b2d329a6c75f28ab8d647e9c99`。NOT_RUN：真实并发 Binder 调用、取消中仍在执行原生推理、取消后连接保持及资源 FD 设备检查。同步 AIDL 执行期间普通调用者取消不保证远端立即停止，槽继续占用到远端实际返回。
- 下一施工位置：PLG-S06，拆分并核对安装事实、连接事实、单次识别结果及协议兼容性；复用当前唯一连接所有者，不建立平行状态机。
- 不重复实施：S01 安装发布契约，S02 固定服务身份与唯一连接拥有者，S03 持续健康连接，S04 有限恢复与失败请求不重放。

## PLG-S06｜连接状态、结果、协议兼容收敛

- 退役 `OcrManagement.hasHealthyConnection()` 布尔状态接口。现有 `OcrManager` 按自身关闭标志、恢复任务 ID、活动 Binder 的当前/已验证身份及生命周期状态即时投影 `NOT_CONNECTED / CONNECTING / CONNECTED / RECOVERING / UNAVAILABLE`；UI 管理页通过现有 refresh 读取该只读快照，不新建连接，也不维护平行连接状态机。
- 活动且已验证 Binder 是连接状态的权威事实，所以请求超时/失败时只要 Binder 仍健康，状态仍为 `CONNECTED`。恢复流程以唯一连接 owner 的 recovery ID 显示 `RECOVERING`；未安装或握手失败显示不可用/未连接。请求返回继续由 `List`/精确异常信号表达成功、空结果、忙碌、取消、超时和其他失败；保留既有超时、迟到响应隔离及 busy signal。
- 移除主程序版本码传入 `OcrManager`/`OcrPluginHost` 的连接准入链，以及 `requiresHostVersion` capability 注册、插件发布和拒绝理由。握手仍要求协议版本、Paddle 引擎和文本检测/识别能力，并保留固定服务身份、签名权限及 PackageManager 核验；协议 v1 AIDL/Parcelable 布局未变。`REQUIRES_HOST_VERSION` 是移植能力键，本次删除其使用常量与运行门禁，其他来源/许可相关对象留待 S10/S11 逐项核定。
- 验证：`:ocr:testDebugUnitTest` 44/44、`:ocr-plugin:testDebugUnitTest` 39/39、`:app:testDebugUnitTest` 46/46、`:app:compileDebugKotlin` PASS、`:ocr-plugin:compileDebugKotlin` PASS；架构 Python 51/51 PASS、`tools/architecture/verify.py` PASS、TEST-OWNERSHIP-LEDGER JSON 与 `git diff --check` PASS。连接投影测试覆盖识别超时/调用失败下健康连接保持 connected、恢复中、连接中、永久不可用及 manager close。
- 提交：`b1434dc0f829dc367212bd655d69113c92c7c6ce`。设备/多版本真机组合 NOT_RUN；UI 快照按现有页面刷新读取，当前没有新增状态监听或轮询。候选分支远端 CI 目前未执行。
- PLG-S07 检查点提交：`588cab54b1a4222869bc33f459b354a808798e28`。下一阶段为 PLG-S08。
- 不重复实施：S01固定发行管理，S02固定组件身份/签名协议核验，S03持久连接，S04唯一有限恢复，S05非等待忙碌和取消隔离。

## PLG-S03｜启动唤醒与持续连接

- 退役 `scheduleIdleUnbind()`、`idleUnbindRunnable`、五分钟常量、所有调度/撤销调用及“空闲释放”诊断。完成识别或启动预检后不再定时解绑健康 Binder。
- 保留 `idleHandler`，它仍用于现有诊断管道 `finishAsync(idleHandler)`；保留首次前台启动的 `startBackgroundPreflight`、显式唤醒 Activity、预检握手及原有 400ms settle 行为；保留 `close()` 和真实失败/失效路径的 `releaseBinding()`。
- 验证：`:ocr:testDebugUnitTest` 42/42、`:app:testDebugUnitTest` 46/46、`:app:compileDebugKotlin` PASS；架构 Python 51/51 PASS；`tools/architecture/verify.py` PASS；旧定时器符号定向反查无生产引用，`git diff --check` PASS。
- NOT_RUN：真机冷启动/强杀/重启唤醒、空闲超过 5 分钟后连接保持、Activity 进出、系统更新/卸载及服务结束后的真实 Binder 生命周期。
- 下一施工位置：PLG-S04，整合唯一有限连接恢复、退役旧请求重放和独立重复预算，保持失败请求最多实际调用一次。
- 不重复实施：S01 发行安装契约，S02 固定组件绑定/管理查询拆分，S03 空闲解绑完整退役及唤醒保护。

PLG-S01—S10 施工记录见本文件上文；PLG-S11/S12 状态以对应阶段记录为准。不得把候选本地验证视为远端 CI、真机验收或 main 合入。


## PLG-S07｜引擎模型生命周期最小闭环

- 当前 HEAD（本阶段提交前）：`b1434dc0f829dc367212bd655d69113c92c7c6ce`。

- 定向核对 `OcrPluginService` 的 `modelManager`/`engineHolder` 惰性初始化：`getInfo()` 与启动绑定握手不访问模型或引擎；识别路径 `detectInternal -> recognizeBitmap` 才调用 `ensureInstalled()` 并取得引擎。故启动唤醒保持轻量，首次识别负责模型准备。
- `OcrModelManager` 使用 APK 内固定模型清单，核对 schema、引擎、大小和 SHA-256；先写 staging、同步落盘后原子提升，失败时恢复备份；仅缓存已验证模型。没有联网模型下载、模型选择器或空闲释放计时器。
- `OcrEngineHolder` 按模型 ID/版本、线程数及 OCR 配置复用引擎；请求级图像尺寸不污染共享缓存键。配置变更会重建；异常引擎隔离，失败释放不会发布可用实例。`onUnbind/onDestroy` 的代次和实例计数防止旧异步清理释放新引擎，并在既有引擎锁内安全释放。S05 的物理请求槽保证取消只使调用者结果失效，推理真实返回/清理前不允许并行请求或提前释放。
- 裁决：当前实现已满足本阶段；没有生产代码修改，也没有将必要 watchdog、原生退出/释放失败保护误判为业务重试。没有发现能够证明安全退役的额外引擎机制。
- 验证复用本阶段前一提交的有效结果：`:ocr-plugin:testDebugUnitTest` 39/39，含引擎恢复与生命周期保护；`:ocr:testDebugUnitTest` 44/44；`:app:testDebugUnitTest` 46/46；`:app:compileDebugKotlin`、`:ocr-plugin:compileDebugKotlin` PASS；架构 Python 51/51，`tools/architecture/verify.py` PASS。S07 未改生产/测试源码，因此不重复运行未受影响套件。
- NOT_RUN：真机启动不加载模型、首次冷加载/热复用、长时间空闲后复用、服务真实结束释放及内存/延迟趋势；候选远端 CI 未运行。
- 本阶段代码净变更：0；新增施工证据仅本检查点。
- 下一施工位置：PLG-S08，定向核对插件管理与图片识别界面，退役单独连接测试/识别按钮及其独占状态，确保选择成功即复用同一 OCR 入口执行一次。


## PLG-S08｜插件管理界面最小交互

- 基线：`588cab54b1a4222869bc33f459b354a808798e28`。
- 在 `OcrPreviewScreens.managerContent()`/`showTest()` 移除单独的“本地连接验证”和“开始 OCR 识别”按钮及其 `verifyLocalConnection()`、`recognizeSelectedImage()` 行为；入口改为“选择图片并识别”。插件管理刷新仍仅读取 PackageManager、发行元数据和既有 `manager.connectionStatus()`，没有管理页 Binder 握手/扫描。
- `onImageSelected()` 在系统选择成功后先执行原有有界图片读取和解码；随后直接调用本页面唯一 `startRecognition()`，仅提交一次 `manager.recognize(bitmap, OcrOptions(), correlationId, cancellation)`。取消选图不提交；忙碌、取消、空结果、失败和有效结果继续使用真实请求结果。新增实际耗时显示。
- 新增受限尺寸的缩略预览 Bitmap，与识别输入 Bitmap 分离；输入仍受 `MAX_PREVIEW_IMAGE_BYTES` 限制，结果回调仍由 UI generation 和当前页面校验。预览在下一次选图前先从 ImageView 脱离再释放；识别 Bitmap 由尚未启动时的 cancellation owner 或实际请求 worker 回收。关闭/离开页面仍撤销本界面请求、丢弃迟到结果并释放页面所拥有的图片资源。未新增连接状态、调度、业务入口或持久化。
- 变更文件：`app/src/main/java/com/freedom/ui/ocr/OcrPreviewScreens.kt`、对应 `OcrPreviewScreensContractTest.kt`、`tools/architecture/verify.py`、`tools/architecture/test_module_boundaries.py`、`docs/audits/TEST-OWNERSHIP-LEDGER.json`、本检查点。UI 源文件净 +14 行（60 增/46 删）；其余新增：UI 测试 +9、台账 +2、架构测试 +17、硬检测 +18。本阶段源码/检测净增约 +60 行，无模块依赖、协议、默认配置或手势变更。
- 验证：`:app:testDebugUnitTest` 47/47（零失败/错误/跳过；UI 合约测试 16/16）；`:app:compileDebugKotlin` PASS；架构检测 52/52 PASS、`tools/architecture/verify.py` PASS；TEST-OWNERSHIP-LEDGER JSON、`git diff --check` PASS。新增测试保护实际耗时与空结果；新增架构突变断言保护单一选图入口、禁止独立连接测试及识别按钮，并要求选图回调直接提交。
- 设备 NOT_RUN：系统图片选择取消、大图/损坏图、真实插件忙碌/超时/结果渲染、连续进入退出及内存释放需真机。候选分支远端 CI NOT_RUN；未推送/未发布。
- 提交：`84c9caddeece9aafdd8063d54de2a8c815eeb749`。下一施工位置：PLG-S09。


## PLG-S09｜统一观测与重复诊断退役

- 基线：`84c9caddeece9aafdd8063d54de2a8c815eeb749`。
- 调用链核验：`FreedomApplication` 继续是唯一 OCR 宿主事实到 `Observation` 的接线；UI 仅接收 `OCR_CLIENT_REQUEST_FINISHED` 展示请求结果。`OcrManager` 持有请求/连接事实，按当前请求关联身份提交结构化事件。`OcrPluginDiagnosticRelay` 仅在该请求携带诊断 FD 时建立有限 journal，非阻塞写入；宿主 `OcrPluginDiagnosticChannel/Drain` 在同步 Binder 请求期间读取并异步收尾。识别结果 extras 与独立诊断管道保留为两种真实载体：空结果无行 extras 时仍需管道性能证据。此边界已有跨进程协议与丢失记录保护，不改线协议、截图隐私或异步排空。
- 反向核对 S01–S06 退役产物：管理扫描/候选事件、五分钟空闲解绑事件及请求重放符号均无生产发射者或活跃路径；对应宿主诊断解析/映射未发现需进一步删除项。保留 `OCR_CLIENT_ENGINE_CHANNEL_RETIRED`，因为当前识别失败时它记录原输入/帧失效及 `replay=false`，不是旧请求重试；保留 `isRetryableOcrConnectionBindFailure()`，它仍由实际有限连接恢复调用。
- 发现并退役两处 S06 后无来源的移植残留：`ocrHostDiagnosticFacts()` 对 `hostVersionCode` 的诊断解析分支已无生产发射者，删除该解析，仅保留实际插件版本与协议身份；`OcrPluginFailureKind.isRetryable()` 是旧通用别名，仅剩一项测试引用且会混淆连接恢复与请求重放，删除别名，测试改为直接核实失败对应 fresh observation 的既有语义。此举不改变请求执行、绑定恢复、故障类别或用户业务决定。
- 修改文件：`OcrManager.kt`（移除 host 版本死解析）、`OcrLifecycleStateMachine.kt`（移除无调用者 retry 别名）、`OcrHostContractTest.kt`（1 项新增兼容诊断来源保护并迁移旧断言）、`tools/architecture/verify.py`、`tools/architecture/test_module_boundaries.py`、`TEST-OWNERSHIP-LEDGER.json`、本检查点。生产源码净删除 4 行；其他新增 15 行、删除 1 行；无模块依赖、AIDL、协议布局、资源生命周期、默认配置或观测存储改动。
- 验证：`:ocr:testDebugUnitTest` 45/45、`:ocr-plugin:testDebugUnitTest` 39/39、`:app:testDebugUnitTest` 47/47；三模块 Kotlin compile PASS；架构检测 52/52 PASS、`tools/architecture/verify.py` PASS；JSON 与 `git diff --check` PASS。旧事件/方法引用的定向反查无活跃扫描、空闲解绑或请求重放生产入口。
- 设备 NOT_RUN：Binder 断线/请求失败后的真机完整事件流、空 OCR 结果与超时故障归档/导出、隐私字段核验；候选远端 CI NOT_RUN，未推送/未发布。
- 下一施工位置：PLG-S10，逐文件检查 AutoJs6 来源记录、源文件声明、collaborators、插件 API、模型/引擎依赖和包内许可材料；不得仅因独立 APK 或改名而移除有效来源义务。

## PLG-S10｜来源、能力与许可材料闭合

- 基线：`e25d7519ae49ce2ab3db147b9710b53a00be0448`。复用已固定的逐文件上游来源表和 pinned PaddleOCR/模型来源，不把已有适配文件误报为 clean-room rewrite。
- 退役：删除 `ocr-plugin-api/.../common/PluginCapabilityKeys.kt`。`NATIVE_PAGE_ALIGNMENT`、`SUPPORTED_ABIS` 通用键无生产消费者，宿主固定服务接入不读取它们；这不涉及 `PluginInfo.supportedAbis` Parcel 字段或实际 v1 wire 布局。对应 architecture public-symbol 清单和测试已同步移除并加断言。
- 保留：AIDL/Parcelable 字段与顺序、`PluginInfo.variant` / `supportedAbis` 数据、实际使用的 `PaddleOcrOptionExtraKeys` / `PaddleOcrPluginCapabilityKeys`、固定组件身份/签名/协议能力核验、Paddle OCR/ONNX/OpenCV 及模型许可。没有修改 APK 包身份、默认配置或识别行为。
- 修正：不再把 `AutoJs6 plugin API` 当作产品 collaborator 上报；保留每个衍生文件的 MPL provenance 和 MPL-2.0 全文。AutoJs6 notice 现区分仍保留的派生实现与已退役导入模式。主 APK 和独立 OCR 插件 APK 均打包 `THIRD_PARTY_NOTICES/MPL-2.0.txt` 与来源说明，OCR 插件同时保留固定 PaddleOCR revision 的 Apache-2.0 license。
- 文件：`app/build.gradle`、`ocr-plugin/build.gradle.kts`、`ocr-plugin-api/.../PluginCapabilityKeys.kt`（删除）、`PluginInfo.kt`、`OcrPluginService.kt`、AutoJs6 porting notice、OCR source reuse record、`tools/architecture/verify.py`、`tools/architecture/test_module_boundaries.py`、本检查点。应用/插件构建脚本新增声明复制逻辑，未增 Gradle module 或 runtime 管理代码。非检查点净差异为 66 insertions / 18 deletions；其中生产 API 文件净退役 7 行，其他为许可接线、责任说明及检测保护。
- 验证：` :ocr-plugin-api:testDebugUnitTest :ocr:testDebugUnitTest :ocr-plugin:testDebugUnitTest :app:testDebugUnitTest` BUILD SUCCESSFUL；API 模块无单元测试（0），OCR 45/45、插件 39/39、App 47/47。` :app:assembleDebug :ocr-plugin:assembleDebug` BUILD SUCCESSFUL；APK 实际内容核验：Main 含 MPL 16,631 字节与 provenance 3,926 字节；插件含相同两份材料及 PaddleOCR license 11,376 字节。`tools/architecture/verify.py` PASS，架构 Python 52/52 PASS，`git diff --check` PASS。
- CI/设备：候选分支未推送，远端 CI NOT_RUN；真机安装、许可展示及完整识别仍 NOT_RUN。正式发行前仍需确认 MPL 覆盖源代码的公开获取与正式签名安排；本候选没有发布或公开发行。
- 本阶段提交：本检查点随 S10 同一原子提交；提交后的 HEAD 即本节所在提交。下一步 PLG-S11：基于整合树反向引用和退役清单核验。

## PLG-S11｜反向引用、最终退役及物理边界反证

- 基线：S10 `1a02da23bec3b5a96dfcd493320181a3b75fcf7f`。对本任务逐阶段退役符号反向扫描生产源码、测试、CI、Gradle、Manifest、AIDL 和 API；同时核对间接模块依赖及打包 APK，不用关键词零命中代替语义判断。
- 退役清单闭合：固定多 ABI 候选字段/`assetForDevice()`、多历史发行记录、扫描报告/API/管理临时连接、空闲解绑调度与诊断、请求重放循环及请求重试延迟、`hasHealthyConnection()`、`requiresHostVersion` 运行门禁、旧管理连接验证/单独识别入口、通用 `PluginCapabilityKeys.kt`、无调用者的 `isRetryable()` 别名均无生产定义、调用或构建入口。对应旧行为只在必要的负向测试或硬检测中作为禁止回归样本出现。
- 反向关系裁决：UI 的 `snapshot.releases` / `loadLatestReleases()` 是当前单插件的发行结果展示，不是退役的多历史 `OcrPluginCatalogEntry.releases/latestRelease` API。`PaddleOcrPluginCapabilityKeys` 是仍由固定 host 与 OCR 插件生产者共同使用的引擎能力合同，不能与已删除的通用 AutoJs 键混淆。`isRetryableOcrConnectionBindFailure()` 仍被有限连接恢复实际调用，保留正确；旧 `hostVersionCode` 只见于负向测试夹具/兼容日志样例，生产端未读取。
- 依赖/二进制证据：Main 仅依赖 OCR host；host/API 不依赖 plugin APK；plugin 只依赖 API。实际 Debug APK 分别为 4,047,476 bytes / SHA-256 `724354af7fdc632f931c8ba63ec776985a2c6577c14f2156bcf5aa61b625ce91`（Main）和 235,230,252 bytes / SHA-256 `ed591679d4147a74f5cabee814b11c1ef48e8cdd6770a2e1387b35cf9a21f789`（plugin）。Main DEX 无 plugin 类、无模型资产、无 ONNX/OpenCV 原生库；plugin DEX 无 Main UI/runtime 类，插件 APK 含模型、ONNX Runtime/OpenCV 与各自许可。两 APK 许可材料清单已在 S10 逐项核对。
- 删除反证：S10 删除 generic capability source 后，API、host、plugin、Main 全链路编译与双 APK 构建成功；删除后的 API 类不在运行依赖中，协议 Parcelable/AIDL 顺序未变。静态/架构反向核查结果与构建反证一致；没有恢复已退役代码或留下禁用开关/旁路。
- 验证：`tools/architecture/verify.py` PASS；架构 Python 52/52 PASS；`:app:assembleDebug :ocr-plugin:assembleDebug` 已在 S10 PASS，`:ocr-plugin-api:testDebugUnitTest :ocr:testDebugUnitTest :ocr-plugin:testDebugUnitTest :app:testDebugUnitTest` 45/0/39/47 tests 分别无失败（API 0 tests）；真实编译边界 probe 拒绝四个非法跨模块调用，并恢复后正常编译。全量 S12 回归尚待执行。
- 工具观察：额外试跑 `tools/architecture/verify.py --dynamic-retirement` 时，其既有探针定位 dynamic-browsing 的 `DB isolated retirement build and regression` workflow 步骤，但当前 workflow 已无此锚点，故探针以 `ValueError` 结束。该探针测试的是动态浏览业务删除，不是本 PLG OCR 退役验收；未将其计作 PASS，也未为无关探针扩大施工。S12 仍执行适用默认架构/全模块回归及 OCR/Main 物理边界核验。
- 阶段代码变更：0；仅追加本检查点证据。NOT_RUN：候选远端 CI、真机矩阵、正式来源可公开获取及正式签名/发行访问验证。下一阶段 PLG-S12：整合前确认 main 无新增提交，执行全模块测试、双 APK 构建/签名/hash/内容验收及最终报告；不合入 main。

## PLG-S12｜最终整合工程验证与交付

- 施工前/基线：Main `25f3abcf775ea1cc28f3a19dd287ee74f1b34eec`；执行前再次 `git ls-remote origin refs/heads/main`，远端仍为同一 SHA，故无新增 Main 提交需整合。最终工作仅在候选分支 `codex/plg-main-20261212`；未合入、未推送 Main，也未改写其他分支。
- 全模块回归：`./gradlew testDebugUnitTest :app:assembleDebug :ocr-plugin:assembleDebug` BUILD SUCCESSFUL；再运行 `:reading:test` 覆盖纯 JVM 模块。TEST-OWNERSHIP-LEDGER 登记的 687 个 Gradle case 均实际执行，0 failures/errors/skipped；`:ocr:testDebugUnitTest` 45、`:ocr-plugin:testDebugUnitTest` 39、`:app:testDebugUnitTest` 47、`:reading:test` 8 均通过，其余业务/基础模块也由全仓 `testDebugUnitTest` 执行。`tools/architecture/verify.py` PASS；架构 Python 52/52 PASS；`verify.py --gradle-results` PASS；实际 Kotlin 跨模块编译 probe 拒绝四项非法访问，清理临时探针后正常编译。`git diff --check` PASS。
- APK 验收：Main Debug APK `app/build/outputs/apk/debug/app-debug.apk`，4,047,476 bytes，SHA-256 `724354af7fdc632f931c8ba63ec776985a2c6577c14f2156bcf5aa61b625ce91`，包名 `com.freedom`；独立插件 Debug APK `ocr-plugin/build/outputs/apk/debug/ocr-plugin-debug.apk`，235,230,252 bytes，SHA-256 `ed591679d4147a74f5cabee814b11c1ef48e8cdd6770a2e1387b35cf9a21f789`，包名 `com.freedom.ocr.plugin`。`apksigner verify` 两包均通过 v2、各一个 signer，证书 SHA-256 `32bbcd7aa483617f5b3b3238d147c271917225422f6690eb3381fac0093b1c5d`。这是本地 debug 签名，不是正式发行签名。
- 包边界：Main APK DEX 无 OCR plugin 包类，且不含 OCR 模型、ONNX Runtime 或 OpenCV 本地库；独立插件 APK DEX 无 Main UI/runtime 类，含 PP-OCRv6 模型、ONNX Runtime、OpenCV。Main 和插件分别打包 MPL-2.0 全文及 AutoJs6 provenance，插件另含 PaddleOCR Apache-2.0 license。签名/内容检查直接针对上述实际 APK，不以构建脚本声明代替。
- 施工提交：S01 `b26f060c3f06616522f343cdb0fd8456562de9d5`；S02 `443da19eee1605eb97b744b2f53dd5bbfb56cdc5`；S03 `e87b153d2e29afba2fcb536f6888faa47676de79`；S04 `44f99929414c823109dd046ef8e036f47cde6d92`；S05 `3632d679e70f59b2d329a6c75f28ab8d647e9c99`；S06 `b1434dc0f829dc367212bd655d69113c92c7c6ce`；S07 `588cab54b1a4222869bc33f459b354a808798e28`；S08 `84c9caddeece9aafdd8063d54de2a8c815eeb749`；S09 `e25d7519ae49ce2ab3db147b9710b53a00be0448`；S10 `1a02da23bec3b5a96dfcd493320181a3b75fcf7f`；S11 `1b25b9b55926a137fd040fe628e1e4187000b874`；S12 本检查点与最终交付为同一原子提交。
- 实际剩余验收：远端 Actions CI NOT_RUN（候选没有推送）；Android 真机 V01–V11 NOT_RUN；正式 GitHub Release/下载资产、匿名源码可访问义务和正式发行密钥 NOT_RUN。当前无正式 OCR Release 资产，不能把本地 APK 或 Actions artifact 称为正式发行候选。
- 最终状态：PLG-S01—S12 的授权软件施工、候选提交、全仓本地测试、架构/编译边界、双 APK 构建、debug 签名、哈希与物理边界验收完成。等待用户决定是否授权推送候选分支以取得远端 CI；正式合入 Main 仍需单独授权。未验证设备或发布事项不作核销。

## PLG-R1/R2 生产复审修正｜连接所有权与请求状态解耦

- 基线：现有候选 `e8c8e9865368b299a161d238564b81761cb8d878`，分支 `codex/plg-main-20261212`；未重新施工 PLG-S01—S12。Main 只读基线仍为 `25f3abcf775ea1cc28f3a19dd287ee74f1b34eec`。
- 根因裁决：`getOrBindPlugin` 与 `recoverConnection` 各自执行 bind/verify/publish/listener 接线；恢复摘除旧 `activePlugin` 的窗口允许新请求从空缓存再开一条绑定。另有 Manager 以旧 `OcrLifecycleStateMachine.current()==OCR_TIMEOUT` 拦截请求、结果发布和连接发布。旧请求重试退役后仍保留没有不同执行结果的 `OcrRecoveryAction` / `requiresFreshOcrObservation` 分支。
- 治理：普通连接和恢复统一经过 `bindAndPublishPlugin` 的固定 Host bind、发布前安装/代理/协议既有验证、按 `connectionOperationId + bindingEpoch` 原子发布及失败退休。普通请求与有限恢复共用一个连接操作身份；缓存空且操作仍在途时返回现有 `BUSY_DEFERRED`，不新建第二次 bind。缓存失效时先在同一锁内退休原 binding 并取得唯一 operation ID，不再提前把 `activePlugin` 置空遗失注册引用。Android 自动重连等待仍是恢复专属前置步骤。
- 请求/连接裁决：已删除 `recognizeOwned` 中旧全局 timeout 对新请求、迟到结果及结果接受的门禁；仍由当前 request 的绝对 deadline、requestGeneration、取消令牌、Binder proxy/registration 身份、`bindingEpoch`、物理 `operationGate` 与原 `callLease` 决定有效性。`connectionStatus` 现在仅投影 Manager 关闭事实、连接操作/恢复 owner、活动绑定及实时代理验证，不读取请求生命周期。移除无仓内消费者的 `OcrManager.currentState()` 公开访问器；生命周期事件/序号和超时失败分类仍作为观测事实保留。
- 迟到取消故障：不再由旧 worker 直接 `retireBindingLocked()` 并中断任意当前恢复。只有请求 generation/ID仍有效、原 `requestPlugin` 与 `requestBindingEpoch` 仍是活动 binding、其捕获 proxy 已确实消失且没有其他 connection operation owner 时，才向既有有限恢复 owner 提交该连接失败；请求/引擎故障仍按原真实类型记录，不重放已取消输入。
- 旧衍生实现退役：删除 `OcrRecoveryAction`、`recoveryAction()`、`requiresFreshOcrObservation()` 及 `OCR_CLIENT_ENGINE_CHANNEL_RETIRED` 唯一生产诊断发射点（调用分支的两条路径原本均抛同一 typed exception，仓内无该事件消费者）。保留 `attempt=1` / 单次 request attempt 关联、`isRetryableOcrConnectionBindFailure()`（有限连接恢复实际调用）、具体 `OcrPluginFailureKind`、`toLifecycleState()` / `isOcrTimeoutKind()` 的真实诊断映射、Binder/引擎取消租约与跨进程插件 `requestSlot` / `engineLock`。
- 管理 UI R05：`refreshManager` 先读取并发布本地已安装版本、卸载资格和 `manager.connectionStatus()` 快照，之后才在后台读取发行目录并更新版本列表/目录错误；不增加状态机、监听器、轮询或业务门禁。
- 真实改动：生产文件 3 个修改、无新增/删除生产文件。最终 `git diff --numstat`：`OcrManager.kt` +195/-166、`OcrLifecycleStateMachine.kt` +5/-58、`OcrPreviewScreens.kt` +28/-22；生产代码合计 +228/-246，净删 18 行。状态机额外允许新请求在 Manager 已重新验证缓存 Binding 后从 IDLE 记录 SERVICE_READY；超时仍不允许旧请求直接恢复，迟到结果断言覆盖此边界。测试 `OcrHostContractTest.kt` +41/-63：移除手动伪造重置后的连接健康测试，改为检查超时不决定连接健康及超时后新请求的诊断迁移；保留 late-result、cancel、lease、binding registration、真实故障分类及原有限恢复预算保护。另更新 architecture hard checks、测试归属 ledger 和 `RESPONSIBILITY_MAP.md` 的 OCR/UI 职责行；无 Gradle 模块/依赖、AIDL/Parcelable、签名/发行、OCR 算法、模型、400ms/8s/2次绑定预算、请求期限、BUSY、隐私或手势合同变化。
- 九项施工自检：1 根因——PASS，唯一共享绑定/发布并清除重复权限窗口；2 职责——PASS，Manager 管连接操作所有权、Host 管 Android Service/Binder、插件管真实推理；3 前置——PASS，移除旧请求终态门禁，deadline/BUSY/身份验证仍生效；4 依赖——PASS，模块方向未变，app → ocr → ocr-plugin-api、plugin → api；5 副作用——PASS，连接发布/退休按 operation ID 和 epoch 归唯一 owner，取消旧 worker 不直接释放新连接；6 闭环——PASS（源码路径/本地回归），实际 Android/Binder 交错矩阵另记 NOT_RUN；7 重复——PASS，`host.bindPlugin()` 仅一个 Manager 调用点并被普通接入/恢复共用，退役无差异结果分类；8 预留——PASS，无新架构/执行线程/协调器，删除已无消费者衍生项；9 防御性——PASS，连接状态不读取 OCR 请求终态，保留请求 deadline、proxy、generation 与物理 lease 的必要复核。
- 验证：最终代码树运行 `./gradlew testDebugUnitTest :reading:test :app:assembleDebug :ocr-plugin:assembleDebug` BUILD SUCCESSFUL；29 个 Gradle XML 汇总 687 个 case，fail/error/skip 均为 0；`python3 tools/architecture/verify.py` PASS；`python3 tools/architecture/verify.py --gradle-results` PASS；架构 Python 52/52 PASS；TEST-OWNERSHIP-LEDGER JSON、`git diff --check` PASS。两个 APK 均由 `apksigner verify` 确认 v2 签名有效且各有一个 Android Debug signer；Main Debug APK SHA-256 `10e271125f44e82be247a465bcf645eb9e019b46e3732e6c891db00613a9563c`；OCR 插件 Debug APK SHA-256 `88df99dde23a15684aa273599564c64b68132aad6a61f01f5ad693717bb64ab5`。本地 Debug 构建，不是正式签名/发行证明。
- 远端验收：代码与检查点提交 `19fe069d8ad0797b26fae62a385d6dc1e258813a` 已推送 `codex/plg-main-20261212`；GitHub Freedom CI run [49062774411](https://github.com/ttiaogou/FRDM/actions/runs/49062774411) 对应同一 SHA，结论 `success`。架构边界、全模块安全与业务回归/编译反证、主 APK、OCR 插件 APK 及候选 APK/evidence 上传作业均成功；Java/Kotlin CodeQL job 按工作流配置显示 skipped。工作流记录的 OCR 候选在线安装提示因缺少稳定发行签名或获授权的 APK URL，故不宣称正式发布可安装。候选分支当前远端 HEAD 为 `19fe069d8ad0797b26fae62a385d6dc1e258813a`；Main 未修改，HEAD 仍为 `25f3abcf775ea1cc28f3a19dd287ee74f1b34eec`。
- 未验证/剩余证据：真实 Manager + Android Binder 控制交错（R01a/b、R02a–d、R03a/b、R04a/b）及管理页网络阻塞情形（R05a/b）未在设备执行；本仓 OCR JVM 测试没有 Android/Binder 受控实例化测试接缝，本次未增加新的生产抽象来伪造其证明。启动唤醒、真实断线/重连、插件更新/卸载、在途取消、不同发行版本、真机 OCR 及真实导出均 NOT_RUN。正式发行签名与可公开下载资产沿用原 NOT_RUN。不合入 Main。
- CI 回读说明通过独立纯证据提交累计写入本检查点；该文档提交不改变已验证生产代码树。

## PLG-F01｜旧诊断状态机必要性裁决与退役（接管候选）

- 基线：`1df71c2a9d3bbc0e381353ac46f8bdc36d4ba961`（原候选），Main `25f3abcf775ea1cc28f3a19dd287ee74f1b34eec` 未授权修改；上轮代码 CI 49062774411 成功，CodeQL skipped。施工前已读 AGENTS.md、00/01/11/12/13/14/15 分片、职责表/治理及回归保护规范。
- 正反向证据：原 OcrManager 持有 OcrLifecycleStateMachine，只有旧诊断超时重置与取消诊断防护读取其 current；真实连接状态由当前 binding/operation 事实表达。原 transition() 的返回不再控制实际调用、发布或恢复，previousState/stateSequence 仅经 OcrDiagnosticEvent → FreedomApplication.ocrObservationRecords → ObservationRecord.fromOcr 投影成归档属性，未发现生产控制消费者；App 原两项测试实际消费这些字段与旧反射状态机，不能冒充无引用删除。统一观测自己的 sequence、采集时间、事件关联、隐私校验、异步提交仍保留。
- 裁决：删除 17 种混合状态及 OcrLifecycleTransition、OcrLifecycleStateMachine、ALLOWED_TRANSITIONS、toLifecycleState、跨请求重置/拒绝迁移。原文件仅保留 OcrConnectionStatus、OcrPluginFailureKind、取消异常及独立失败分类，原位更名 OcrRuntimeFacts.kt，无新模块/状态机/协调器；8 种超时失败的分类语义保持。新事实 OCR_HOST_PHASE 直接由实际责任源提交，预检/绑定现有真实阶段和终态继续记录，关闭/取消不再虚构 IDLE，失败携带真实 failureKind，普通绑定阶段复用已有 OCR_HOST_* 事件。去掉 previousState/stateSequence 的源→宿主→归档专属参数，无新观测序号、无第二归档入口；历史属性仍按现有通用 Map 读取。未修改观测存储/导出协议及 AIDL。
- 不变量：原单一 detect 和 host.bindPlugin 调用点、connectionOperationId/bindingEpoch、请求 deadline/token/generation、结果接受校验、物理 operationGate 和 callLease、绑定及启动唤醒预算均保留。F01 不修 F02 恢复耗尽 UNAVAILABLE、F03 预检 releaseBinding/断线重复接纳、F04 网络迟到快照，避免重复施工或补偿。
- 等效保护迁移：OcrHostContractTest.requestTimeoutDoesNotDefineConnectionHealth 改走真实 awaitOcrOperation，超时拒绝后独立连接事实仍可用、新请求可成功；lifecyclePublishesOrderedOutcomesAndRejectsLateSuccessAfterTimeout → completedReplyCannotOutliveDeadlineOrCancellation，覆盖完成后过期及取消拒绝、后续请求成功。原 callerTimeoutDoesNotReleaseAnUnfinishedPhysicalOcrRequest、取消/中断、注册一次释放及有限恢复预算用例保留。App ocrRelativeTimingAndStateSequencePassWithoutRelaxingPrivacy → ocrRelativeTimingAndDirectPhasePassWithoutRelaxingPrivacy，保留实际导出、隐私负例、等待三阶段/关联；ocrLifecycleAndBindingReleaseDoNotAwaitObservationValidation 从退役反射状态机迁至现有生产 dispatchOcrSourceFact + 实际 OcrBindingRegistration + 原观测管道，验证阻塞归档校验不阻塞提交/一次释放、不同请求身份及统一事件顺序、性能字段上限、实际隐私拒绝。合成组件测试不冒充 Manager/Binder 真机；旧诊断矩阵断言退出，实际迟到结果代次/期限/代理硬检测保留，测试登记名称原位同步，测试数量不变。
- 源码对账（相对接管基线，按原文件与对应改名文件的文本行数）：OcrManager -133，旧状态机文件→OcrRuntimeFacts -170，FreedomApplication -2，ObservationEvent -4；生产净删309行。实际 Git diff 以最终候选回读为准。规范和工作流未改；原职责表、MAIN-OCR-01 台账、全局检查点、测试登记及本检查点同提交。
- 验证：已核对上述源、核心消费者、测试映射、结构差异与 JSON 登记；本环境不能完整 clone/执行 Android Gradle，未声称本地 Gradle、架构测试或 APK 构建通过。候选 CI_PENDING；真机/并发交错 NOT_RUN，正式发行签名/授权资产缺口保留。未核销，未合入 Main。F01 后续以候选实际 CI 及复审裁决为准。

- F01 CI 触发配置：用户授权在当前候选分支的既有 Freedom CI push branches 中临时加入 `codex/plg-main-20261212`，仅改变触发范围，保留全部 job、测试、签名与上传约束；正式整合前恢复 Main 原工作流，不将本临时触发配置带入 Main。F01 代码提交 `b2e6ada29d971307a09cbbf0f6e68f88d5366954`，本提交仅修改触发配置及本检查点；CI 实际结果：49067676352 completed/SUCCESS（触发配置提交 e2e1da27；五 job 成功、CodeQL skipped；设备 NOT_RUN）。

## PLG-F02｜连接生命周期及失败终态闭环（接管候选）

- 基线：`e2e1da27c10f3ab01b61f5a09df0395c2fe329b4`；Main `25f3abcf775ea1cc28f3a19dd287ee74f1b34eec` 不动。F01 固定候选 e2e1da27c10f3ab01b61f5a09df0395c2fe329b4，CI49067676352 completed/SUCCESS：架构、登记回归、配对 APK 构建及候选校验上传五 job 成功；CodeQL skipped，设备 NOT_RUN；临时触发配置须在最终整合前恢复 Main 原配置。 本次已完整读取 AGENTS.md 与适用分片、职责归属及治理规范。
- 生产证据：F01 后 OcrRuntimeFacts.kt 原状态投影在无绑定且无操作时一律返回 NOT_CONNECTED；OcrManager 普通绑定 finally 清操作 ID、恢复 finally 清操作 ID 并可能重装监听。旧失败证据只在日志存在，不能作为运行权威，R3-01 缺失终态成立。F02 不恢复诊断状态机。
- 裁决与落点：PLG-F02 候选：R3-01 根因是连接操作结束后无失败事实，空绑定被统一投影为 NOT_CONNECTED。现 OcrManager 原 lock 下仅持有 connectionFailed（连接建立/恢复失败终态事实，不是请求准入或平行状态机）；启动激活真实失败、当前绑定失败、永久连接条件及当前恢复耗尽写入，核验发布清除；取消、旧操作、BUSY 不冒充普通绑定失败。恢复失败在同一 owner 下退休自身绑定并结束操作，锁外释放，失败收尾不再重新接线。状态投影区分 NOT_CONNECTED/CONNECTING/CONNECTED/RECOVERING/UNAVAILABLE，关闭优先；安装查询仍独立。失败不阻止后续按原入口重连，识别期限/取消/代次、物理槽、唯一 host.bindPlugin、原 2 次/8 秒/400ms 与启动唤醒不变。既有 connectionSnapshotSeparatesRequestOutcomeFromConnectionHealth 增强失败无绑定、下一次连接/恢复、成功/关闭优先断言；去掉重复断言，不新增用例名称、测试文件或生产抽象。源码核查，F02 CI_PENDING、真机 NOT_RUN；启动预检越权释放、成功恢复监听接线交错及管理刷新待 F03/F04，不核销。
- 状态关系：初始/关闭→NOT_CONNECTED；当前普通操作→CONNECTING；当前恢复→RECOVERING；已验证健康 Binder→CONNECTED；注册不健康或连接操作真实终态失败→UNAVAILABLE。旧失败在下一次操作中被实时操作事实覆盖，成功核验发布后清除；不会成为新请求门禁。状态读取保留原 PackageManager/身份/代理校验在锁外，最终在原锁内读取当前 owner 事实；并发变化时不把旧绑定健康结果套到新绑定，瞬时快照不等于实时 UI 更新。
- 失败出口：普通绑定 catch 只接受仍持 operation ID 和当前 epoch 的真实失败；共享 bindAndPublishPlugin 可能在发布后立即失效而原位递增 epoch，故恢复失败裁决依据当前 operation ID 及 operation epoch 与 bindingEpoch 一致，而不是已退休的初始 epoch。恢复 catch 在锁内写失败终态并退休自身连接，锁外复用现有 close/lease 释放；finally 仅当前成功操作再接线，失败操作 ID 已清，不再重装监听。F03 仍核查成功回调接线及预检 releaseBinding 越权，不宣称全部 Binder 交错已验证。
- 测试：原 OcrHostContractTest.connectionSnapshotSeparatesRequestOutcomeFromConnectionHealth 去除重复 CONNECTED 断言，保留其原保护并增加失败无绑定、后续连接/恢复、成功及关闭优先；requestTimeoutDoesNotDefineConnectionHealth 仍走实际 awaitOcrOperation 并验证独立连接状态。原用例名称和 TEST-OWNERSHIP-LEDGER 无增删；既有架构检测增加对失败事实不进入识别执行的边界约束，不新增测试框架。
- 生产源码净增25行（OcrManager +24，OcrRuntimeFacts +1），真实 Git 增删以最终候选对账为准。无 UI、引擎、插件 IPC、观测归档、业务或 workflow 变更。原 MAIN-OCR-01、职责表、全局检查点、本检查点同步；不提前写核销索引。
- 验证：本轮仅授权接口静态源码/差异复核与现有测试合同增强；未本地运行 Gradle/Android 构建，F02 固定候选 3aea69a3cd37d9a00637d961ca436fcc637826c3，CI49068390879 completed/SUCCESS：架构、登记回归、配对 APK 构建及校验上传五 job 成功；CodeQL skipped，设备 NOT_RUN。 真实失效/恢复耗尽/后续新请求/并发/设备均 NOT_RUN，正式稳定签名及授权下载资产沿用原未决。F03/F04/F05/F06 待施工；不合入 Main。

## PLG-F03｜连接退休权与有限恢复闭环（接管候选）

- 基线：`3aea69a3cd37d9a00637d961ca436fcc637826c3`；Main `25f3abcf775ea1cc28f3a19dd287ee74f1b34eec` 不动。F02 固定候选 3aea69a3cd37d9a00637d961ca436fcc637826c3，CI49068390879 completed/SUCCESS：架构、登记回归、配对 APK 构建及校验上传五 job 成功；CodeQL skipped，设备 NOT_RUN。 本次已完整读取 AGENTS.md 与适用分片、职责归属及治理规范。
- 生产根因：原 preflight catch 对除 BUSY 外的失败执行无所有权 releaseBinding，可能取消独立 Binder 回调启动的恢复；close 重复清操作与线程后又全局 release。原 Host onServiceConnected 即清 lastConnectionLoss 和 lastConnectionLossProxyGeneration，迟到旧回调缺代理代次门禁，接线有第二条空代理补报路径；两个独立的五种连接失败分类重复。F02 已实现失败终态及失败不重新接线，不重做。
- 裁决与落点：PLG-F03 候选：R3-02/R3-04，退役预检无所有权的 releaseBinding 及仅关闭使用的包装，管理器关闭在原锁内退休自己的连接、锁外释放；预检只核验当前已验证代理并报告本次结果。原 Host 两个断线字段合并为 pendingConnectionLoss（失败分类+既有代理代次），不在未验证的 onServiceConnected 清除；仅同代次核验成功原子清除。监听接线重报未解决的真实丢失，Manager 按原 binding epoch、操作 ID、现有 proxy/loss generation 接纳；迟到已解决旧断线不得启动恢复，新的真实丢失仍能接纳。请求只可报告其尚未退休且真实不可用的原代理，代次已前进则由原回调处理，原生失败不冒充连接失败；两条请求故障报告共用路径。普通接入在连接操作活跃时直接 BUSY，收敛重复准入及相同五种连接失败分类，保留原有限预算、签名/协议/物理租约、启动唤醒与独立请求结果。未增加线程、状态机、计时器或去重缓存。源码和现有架构反例增强，F03 CI_PENDING、真实 Binder 并发/设备 NOT_RUN；F04 管理刷新待施工，不提前核销。
- 正向与反向边界：连接回调→Host 现有 stateLock 原子保留失联事实，回调在锁外通知→Manager 原 lock 检查所属 binding epoch、活动绑定、当前或待核验失联代理代次及连接操作身份→既有有限恢复。新代理到达而尚未验证时保留失联，核验成功才清理；故迟到旧失联在已核验新代次后失效，而新故障在同一现有操作期间仍有待核验事实供成功收尾接线读取。失败收尾依 F02 退休/清 owner，不重装旧监听。请求只能报告相同代理代次尚未被回调退休且 currentProxy 不可用的事实，已退休代理由真实回调负责。原物理错误分类仍原样用于识别结果/观测，非连接类错误不用于退休真实连接。正常接入只在没有当前连接操作时复用/绑定；额外检查为既有代次与操作身份，不新增独立状态。保持 Host 回调锁外、Manager 释放锁外；唯一 host.bindPlugin 和 detect 调用点不变。
- 测试映射：原 test_ocr_keeps_healthy_binding_and_retains_async_diagnostic_handler 保留不空闲解绑/启动/诊断收尾断言，关闭释放从退役包装迁至 close 原位退休+释放；现有 observation 架构反例增加预检越权释放及未验证回调清除失联事实反例，原恢复/取消/边界反例不改；原 B07 有限尝试与时间预算、取消/超时物理占用、注册释放测试保留。测试名称、数量及 TEST-OWNERSHIP-LEDGER 不变；不把源码反例或纯 JVM 测试冒充 Android/Binder 实际交错。
- 生产净删22行（OcrManager -28、OcrPluginHost +5、OcrRuntimeFacts +1），实际 Git 增删以最终候选回读为准；两个断线字段归并一条原有事实，退役 releaseBinding 与重复 CONNECTION_FAILURE_KINDS，无新增模块、运行线程、状态机、额外恢复预算、IPC、UI 或业务改动。现有审计台账、职责归属、全局及专项检查点同步；不提前写核销索引。
- 验证：本轮仅授权接口静态核查与现有架构反例增强，无完整本地 Gradle/Android 环境；F03 固定候选 4f653bd463c3b59c7a8e4b22a87dd512c4280520，CI49069126218 completed/SUCCESS：架构、登记回归、配对 APK 构建及校验上传五 job 成功；CodeQL skipped，真实 Binder 并发及设备 NOT_RUN。 真实预检/断线交错、迟到回调、恢复成功再断开、恢复耗尽/下一请求、真机均 NOT_RUN；正式发行及授权资产缺口保留。F04/F05/F06 未施工，不合入 Main。

## PLG-F04｜管理界面直接化（接管候选）

- 基线：`4f653bd463c3b59c7a8e4b22a87dd512c4280520`；Main `25f3abcf775ea1cc28f3a19dd287ee74f1b34eec` 不动。F03 固定候选 4f653bd463c3b59c7a8e4b22a87dd512c4280520，CI49069126218 completed/SUCCESS：架构、登记回归、配对 APK 构建及校验上传五 job 成功；CodeQL skipped，真实 Binder 并发及设备 NOT_RUN。 本次已完整读取 AGENTS.md 与适用分片、职责归属及治理规范。
- 生产证据：原 OcrPreviewScreens.refreshManager 的 managerScanGeneration 从本地读开始保持到网络请求完成，pendingManagerRefresh 也只在网络完成后接纳；同一 worker 执行本地读、目录、图像及下载。原网络完成提交 localSnapshot.copy(...)，其中连接、安装、卸载准入仍是网络开始前的旧事实。页面只有进入/恢复/显式刷新等触发，连接 owner 无管理页专属变化通知；已有 uiSink 仅呈现业务请求终态，不能把诊断事件充当连接权威。R3-05 两项根因成立。
- 裁决与落点：PLG-F04 候选：R3-05，退役串行的本地→在线→旧快照再次发布及网络持有本地刷新占用。页面原 worker 负责本地读取与图像测试，独立单线程 networkWorker 只承担发行目录与 APK 下载；本地先发布，网络完成在主线程只更新当前快照的 release/error 字段，不覆盖任何本地安装、卸载准入或连接事实。原本地单在途及一个合并刷新保留，网络目录最多一个在途，恢复界面、系统安装卸载结果、测试返回及连接变化只刷新本地，首次进入/用户刷新才读取目录。现有 OcrManager 原锁下单页面可关闭的连接变化通知复用既有主线程 Handler 合并投递，实际 owner 状态变更处触发，页面只读 connectionStatus()/系统安装事实，不以观测、日志或目录作为准入。附着订阅、脱离/销毁释放、两执行器随页面销毁；无轮询、额外连接、平行权威状态或恢复机制。保留现有单图选择自动识别、安全及资源归属。F04 CI_PENDING，真实网络阻塞、界面/Binder 时序及设备 NOT_RUN；F05/F06 待验，不核销。
- 执行关系：页面只保留当前 ManagerSnapshot 作为展示；局部读取返回时取主线程现行目录字段，在线完成时取主线程现行本地字段，双方各写自己的真实来源，移除 finished 参数及网络占用本地扫描代次的逻辑，原扫描名改为 localRefreshGeneration。连接通知由启动失败、连接操作接纳/完成、恢复接纳/完成及退休等原有 owner 写入点发出，通知不携带第二套状态，只请求重新读取；主线程 Handler 归并未处理通知，锁内不执行页面回调。连接通知和网络执行器不依赖 observation。管理页现有工作线程仍串行处理本地读取与单图测试，测试对话期间本地读取可能等待测试结束，未宣称硬实时；网络不再阻塞两者。外部包变化由既有 onHostResumed/系统结果回调复核，无额外包广播与轮询。
- 保留：现有固定插件身份、系统安装/卸载确认与下载校验、图像选择自动提交一次识别、图片/取消/代次保护、单连接及有限恢复均不改。现有页面离开销毁逻辑保留；新增可关闭通知句柄在 detach/dispose 清理，networkWorker 随原 worker shutdownNow；网络仍沿原有界超时。离开后迟到结果不更新 UI；实际平台网络取消/安装资源生命周期需在 F05 与真机复核。
- 测试映射：原 observation 架构本地先发布/不另建连接保护迁至独立本地与 networkWorker、迟到目录只写当前快照、页面订阅不加载目录的实际源路径，添加三条对应变异反例；OcrManagement 现有精确方法白名单仅登记本次唯一只读变化订阅，不放宽业务可见性。原测试名称、用例数量及 TEST-OWNERSHIP-LEDGER 不变；不把源码反例冒充真实慢网络、Android UI 或 Binder 并发测试。
- 生产净增56行（OcrManager +36、OcrPreviewScreens +20），实际 Git 增删以最终候选对账为准。增长的必要性：现有 owner 的可注销、非阻塞 UI 变化通知及必要的独立网络执行边界，原串行重复发布与挂起依赖已替换。无新模块、状态机、轮询线程、连接、恢复机制、IPC 或业务改动。原审计台账、职责归属、全局及专项检查点同步；不提前写核销索引。
- 验证：本轮仅授权接口源码、差异及架构反例核查，未本地运行 Gradle/Android 构建；F04 固定候选 ee0a0e2d09e6e26201da6320051dec1ba6238f90，CI49070383544 completed/SUCCESS：架构、登记回归、配对 APK 构建及校验上传五 job 成功；CodeQL skipped，真实慢网络、Binder 及设备 NOT_RUN。 慢网络期间真实状态更新、网络错误/迟到、页面销毁、安装卸载回读、真实 OCR/Binder 及设备仍 NOT_RUN；正式发行签名与授权资产缺口保留。F05/F06 未施工，不合入 Main。

## PLG-F05-A｜固定单插件直接化与无消费者退役（接管候选）

- 基线：`ee0a0e2d09e6e26201da6320051dec1ba6238f90`；Main `25f3abcf775ea1cc28f3a19dd287ee74f1b34eec` 不动。F04 固定候选 ee0a0e2d09e6e26201da6320051dec1ba6238f90，CI49070383544 completed/SUCCESS：架构、登记回归、配对 APK 构建及校验上传五 job 成功；CodeQL skipped，真实慢网络、Binder 及设备 NOT_RUN。 本次完整阅读 AGENTS.md 与适用分片、职责归属及治理规范。
- 依据前次 F05 九项裁决（3 PASS、5 部分通过、1 FAIL），仅施工 F05-04/05/06；原生产证据：OcrPreviewScreens 173–251 多插件集合/排序、253–315 管理入口、398–431 二次选择、629–691 动态包名与目录未知提示；Host 220 未调用安装版本包装、543/844 描述符参数传递与实际未消费；OcrEngineHolder 39/128/151 isLoaded 只写、147–170 releaseLocked 成功 true/失败抛出。前次针对性反查及本轮直接调用核对，非全仓删除模拟。
- 裁决与落点：PLG-F05-A 候选：F05-04/05/06，固定单插件 UI 原位退役 displayedPlugins/visiblePackages/selectedPackage/PluginRow/updatePluginRow 及动态行排序，单一固定行、固定安装卸载目标、单一发行元数据展示；不改外部发行目录 schema、安装版本/签名/hash 校验及系统确认。首页选择图片并识别打开原对话框后立即走现有 beginImageSelection，保留取消后重新选择和每次选择直接识别一次、图片资源和代次保护。目录尚无结果、未配置及读取失败如实区分，不冒充已确认无发行。退役内部 installedPackageRevision 包装、OcrPluginBinding.markProxyVerified 未消费参数、BoundOcrPlugin 更新描述符无调用依据的 nullable 默认分支、OcrEngineHolder.isLoaded 只写字段和 releaseLocked 无差异 Boolean 返回；保留真实描述符更新、APK 安装代次复核、引擎缓存、释放异常/隔离及生命周期保护。idleHandler 仅原对象更名 mainHandler，原诊断收尾和连接通知保持。无新模块、状态机、线程、缓存或协议变更。原架构用例保留并增加首击打开选择器反例及单插件结构保护，原测试登记不变。F05-A CI_PENDING、真机 NOT_RUN；不提前核销。
- 保护及测试：OcrPreviewScreens 固定包名仍传既有 installer/manager 系统安全入口，保留安装/重新安装/更新/卸载条件、确认、目录独立刷新及最新快照合并；目录外部 plugins 数组格式与 installer 公开读取合同不改，解析器已有恰一条记录验证。保留原合成样本只读预览（不属于本批批准变更，后续 F05-D 裁决其必要性）。图片对话框先创建再启动现有系统选择器，保留选图取消重选、无重复识别按钮、真实耗时/结果、generation/cancellation/bitmap 资源。原 test_ocr_image_selection_is_the_single_direct_recognition_entry 增加直接打开 picker 反例，原正向及负向保护继续；原 test_ocr_keeps_healthy_binding_and_retains_async_diagnostic_handler 对同一实际 Handler 的断言仅迁移命名。原测试名称及数量、TEST-OWNERSHIP-LEDGER 不变。删除的引擎 isLoaded 不参与实际缓存决策，releaseLocked 仅由实际资源释放/异常控制，isolateAfterTimeout 仍按 runCatching.isSuccess 返回；原 releaseFailed、引擎隔离、真实生命周期代次均不改。
- 源码对账净删64行（UI -48、Host -9、EngineHolder -7、Manager 0），实际 Git 增删以最终候选回读为准；无新文件/架构/线程/补偿。更新原 MAIN-OCR-01、职责表、全局及专项检查点，不提前核销。
- 本批九项源码自检：1 原多插件编排根因删除；2 UI、Binder、引擎各原位；3 不增加运行门禁；4 依赖不变；5 不迁移权威状态与资源所有权；6 本批静态链路完成但真实 picker 及平台交错未执行；7 复用已有 picker/安装/识别；8 退役只写字段和无消费者参数；9 简化固定对象与无差异返回，保留真实安全保护。整个 F05 不得据此全部 PASS。
- 验证边界：本轮仅授权接口源码、结构差异核查，没有完整本地 Android/Gradle 环境；CI_PENDING、设备 NOT_RUN。F05 余项：F05-B（F05-03）下载完成且页面失效时未移交 APK 释放、HTTP 失败出口；F05-C（F05-01/02）同步 getInfo 无完整恢复时间退出保证及已知安装身份失效后旧注册等待；F05-D（F05-07）引擎释放交错、全仓反向残留与九项最终复审；正式发行签名/授权资产及 MPL 对应源可获取性、真实 Android/Binder/网络/设备均保留待验证。最终仅删除候选临时 push 分支触发配置，保留有效发行目录和 URL 验证工作流改动。F06 待验。

### F05-A 首次 CI 失败及原位修正

- F05-A 首次 CI49072304873：架构 Job 150948452430 失败，原 test_ocr_image_selection_is_the_single_direct_recognition_entry 新增反例未被拦截（AssertionError not raised）；业务及模块回归 Job 150948452605 成功，APK 构建/上传及 CodeQL 跳过。根因是首次选图源码检查误接纳重新选择按钮中的同名回调。原 verify.py 检查收紧为 showTest 内独立调用行，原反例及全部保护保留；对固定原源码及原反例做针对性匹配核查，正向命中、反例拒绝；非完整 Python/Gradle 执行。生产代码不变。修正版 CI_PENDING；F05-B 已定位原未移交 APK 迟到返回未释放及 openConnection 建连/HTTP 非成功出口未断开的根因，遵守分批门禁，F05-A 修正版 CI 通过前不提交 F05-B 生产修改。
- 本轮仅修改既有架构检测一处断言与治理记录；无生产源码、测试数量、规范或工作流变化。候选基线 `ee048b55bb92204270b043cc3938a1f14cb6bc68`，Main `25f3abcf775ea1cc28f3a19dd287ee74f1b34eec` 未授权修改；不核销。

## PLG-F05-B｜安装文件资源闭环与网络失败出口（接管候选）

- 基线：`1f588039a066c7d020ec0a354a2df1a326d10b83`；Main `25f3abcf775ea1cc28f3a19dd287ee74f1b34eec` 不动。F05-A 修正版固定候选 1f588039a066c7d020ec0a354a2df1a326d10b83，CI49072670585 completed/SUCCESS：架构、全模块回归、双 APK 构建及校验上传五 job 成功；CodeQL skipped，真实设备 NOT_RUN；首次架构失败证据保留。 本次已完整读取 AGENTS.md 与适用分片、职责归属及治理规范。
- 原生产证据：OcrPreviewScreens.startPluginInstall 迟到成功直接 return@post；pendingInstallApk 只在页面 onSystemPackageResult 清理，UiHost.disposeOcr 将页面置空，MainActivity 原回调只转发；openConnection 在 connect/responseCode 及 HTTP 错误出口不能保证 disconnect，正常下载及读取原本已有 finally。F05-03 原根因成立，新增本次核实的已移交文件回调丢失问题。
- 裁决与落点：PLG-F05-B 候选（F05-03）：原下载结果遇失效页面直接返回导致未移交 APK 遗留；原页面持有已交系统 APK，销毁后 Activity 结果可能无消费者；HTTP connect/responseCode 异常及非 2xx/3xx 响应未断开。现未移交下载文件由原下载结果持有者在页面失效、投递失败、权限设置分支及移交异常处删除；成功打开 Android 安装器才把文件所有权移至现有 MainActivity，沿原 onActivityResult 在 UI 转发前释放，随现有 savedInstanceState 记录路径、恢复后仍可消费结果；单一安装结果槽防覆盖。UiHost 只转发原安装动作/结果，不新增管理器，UI 下载忙碌状态与图片识别占用分离。原 openConnection 收敛为同文件内部 openOcrReleaseConnection，失败/重定向在 finally 断开，只有 2xx 移交给原 downloadText/downloadFile（既有 finally 释放）；读循环响应已有 worker 中断。保留 HTTPS/受信地址、重定向/连接及读取超时、大小、SHA-256、签名/版本/包名校验、系统确认及原异常清理。无新增线程、定时器、补偿任务或运行状态机。新增两项 B07 可控 HttpURLConnection 回归及登记，原架构用例增强页面与 Activity 所有权约束。F05-B 固定候选 0000ef9908201249739edff5aa81857c7b9d4743，CI49073467846 completed/SUCCESS：架构、全模块回归、双 APK 构建及校验上传五 job 成功；CodeQL skipped，真实 Android 安装/网络/设备 NOT_RUN。
- 真实所有权：未移交由下载页持有，在回调拒绝、权限设置及失败出口释放；只有 InstallerOpened 才由原 Activity 接管，页面不再持有 pendingInstallApk。保存路径仅来自本 Activity 已提交的应用私有下载文件，恢复沿原 savedInstanceState；系统结果先释放再转发，页面不存在仍可释放；不在 onDestroy 强删系统仍可能读取的文件。安装在途槽仅保护对应实际系统请求，非识别准入；没有新增安装管理器。原网络读取消检查在既有 readTimeout 后/读取间生效，不宣称立即中断阻塞 read。文件删除沿原 File.delete 语义，未实测拒绝删除。
- 测试映射：现有 OcrHostContractTest 新增 releaseConnectionDisconnectsOnConnectResponseAndHttpFailure（connect/response 异常、HTTP 503 每连接一次断开）及 releaseRedirectClosesOldConnectionAndOnlyTransfersAcceptedResponse（合法重定向关闭、成功移交、非受信重定向拒绝且不建下一连接）；同文件原函数移动至内部可控连接工厂入口，不引入第二网络实现；现有 TEST-OWNERSHIP-LEDGER B07 增2项，不改原安全/容量/签名测试。既有 test_ocr_management_uses_fixed_component_and_has_no_candidate_scan_api 增强未移交释放、Activity 独占持有、系统结果先释放、保存路径断言；静态断言不冒充平台回调测试。
- 生产净增37行（UI -1、UiHost +4、MainActivity +21、Installer +13），实际 Git 增删以最终候选回读为准；新增为资源所有权及异常释放必要实现，原 UI 所有权退役。职责表、原 MAIN-OCR-01、全局及专项检查点、测试登记同提交；不提前核销。
- 本批九项源码自检：1 原首次资源泄漏出口修复；2 安装器负责网络，页面负责未移交结果，Activity 负责系统结果；3 只保留真实系统安装占用；4 UiHost 转发，不反向控制 OCR；5 资源移交以实际打开安装器为依据；6 静态链路修复，平台异常证据仍未执行；7 复用原下载、系统安装及 Activity 结果入口；8 无预留机制；9 直接 finally/所有权转移，不加补偿清理。本批不等同整个 F05 PASS。
- 验证边界：本轮仅授权接口源码、结构差异核查，未本地运行 Gradle/Android 或完整 Python，F05-B CI_PENDING。待验证：真实下载时关闭页面/Handler 投递失败、安装取消/权限/Activity 重建/系统结果回调、真实 HTTP 超时与磁盘删除失败；既有48小时孤儿文件回收仍仅作异常退出残留兜底，平台未送回结果或异常退出不声称即时回收，极端长时间安装超过保留周期及文件系统拒绝删除未验证；网络现有连接/读取超时不是整个下载的绝对截止。F05-C（F05-01/02）有限恢复时间边界及旧注册无意义等待；F05-D（F05-07）引擎释放交错、全仓反向残留与九项最终复审；正式发行签名/授权资产及 MPL 对应源可获取性、真实 Android/Binder/网络/设备未结；F06 待验。最终只移除候选临时分支触发配置，保留有效发行目录/URL 验证改动。

## PLG-F05-C｜有限握手时间边界及旧注册等待收敛（接管候选）

- 基线：`0000ef9908201249739edff5aa81857c7b9d4743`；Main `25f3abcf775ea1cc28f3a19dd287ee74f1b34eec` 不动。F05-B 固定候选 0000ef9908201249739edff5aa81857c7b9d4743，CI49073467846 completed/SUCCESS：架构、全模块回归、双 APK 构建及校验上传五 job 成功；CodeQL skipped，真实 Android 安装/网络/设备 NOT_RUN。 本次已完整读取 AGENTS.md 与适用分片、职责归属及治理规范。
- 原生产证据：Host bindPlugin 的 getInfo 同步调用在 requireCurrent 前后；awaitVerifiedReconnect 只限制等待回调，verifyCurrentProxy 同步 getInfo 没有独立等待退出；旧安装身份检查在等待新代理之后，普通请求还能直接调用 verifyCurrentProxy。F05-01/02 根因成立；现有 OcrOperationGate.launchOwned、awaitOcrOperation 和 OcrPluginBinding.activeCallLeases 已具备可复用的物理退出与租约合同。
- 裁决与落点：PLG-F05-C 候选（F05-01/02）：原 bindPlugin 与自动重连 verifyCurrentProxy 都在编排线程同步 getInfo，前后期限判断无法退出未返回的 IPC。现 OCR Host 复用已有 OcrOperationGate/awaitOcrOperation 物理槽与有界等待合同，单独一个握手槽实例（不能嵌套获取已被识别持有的原槽），两条握手使用同一槽、同一绝对期限和真实调用租约；只在物理工作实际退出后释放租约及槽，不 cancel Future、不伪造 Binder 退出、不强行解绑、不启动重叠握手。逻辑超时拒绝迟到结果并进入既有失败退休和终态，后续请求只有在真实握手退出后可取得新握手槽；平台同步 IPC 永不返回时该槽保持 BUSY，不能承诺强制恢复。识别原物理占用及已核验代理门禁不变，握手租约只允许受信当前未核验代理读取 PluginInfo，共用原注册 lease 计数及释放。普通请求发现未核验代理改由唯一恢复 owner 接纳，不再直接核验；已知安装代次变化在旧注册等待之前判定并跳过，通过原 bindAndPublishPlugin 重新核验；永久安装/权限/协议条件直接结束当前操作，不再盲目重绑。复用原2次绑定尝试、8秒连接等待、400毫秒重试间隔及60秒绝对预算；发布前再次检查当前操作及期限。无新模块、协调器、定时器、恢复重试策略或状态机；新增物理握手工作线程由既有 launchOwned 创建，最大单在途。B07 新增2项真实 JVM 槽/租约回归，既有架构检测/反例原位增强，设备 NOT_RUN。
- 保护边界：连接所有者仍使用原操作 ID/epoch；握手租约与已核验识别租约使用同一 acquireLease，识别继续要求 verifiedProxyGeneration。工作线程只读取 PluginInfo、不发布连接；核验及发布由原逻辑线程完成，实际期限/代次失效拒绝。工作线程启动前失败在原调用线程归还槽及租约，启动成功则实际退出释放；取消/超时不提前释放。无并行连接权威，普通请求识别不排队；临时注册是否可被创建与物理握手占用分开，不以槽忙冒充 Binder 已释放。
- 测试映射：现有 OcrHostContractTest 新增 handshakeTimeoutRetainsPhysicalLeaseUntilActualExitAndRefusesOverlap（锁住真实物理调用、期限退出、槽忙不取新租约、实际释放、后续请求成功）及 failedHandshakeReleasesItsLeaseAndAllowsFreshAttempt（实际失败释放及后续接纳），使用生产 awaitHandshake/OcrOperationGate，登记B07；原物理识别超时、取消、有限连接预算测试不变。现有架构检测补两条握手必须经过同一槽、安装身份检查先于旧注册等待、普通请求不直接核验的约束及反例；不把 JVM 代替真实 Binder/Android 安装交错。
- 本批九项源码自检：1 修复同步握手等待根因；2 Host 拥有 IPC 物理边界、Manager 拥有连接编排；3 跳过无效安装旧注册等待；4 模块依赖不变；5 真实物理退出归还原租约和占用；6 逻辑期限/物理退出分离，平台 IPC 永不返回及系统调用阻塞不能承诺物理闭环；7 复用原物理槽/等待/租约/绑定入口；8 无额外重试或预留；9 退役请求侧直接核验和重复绑定退休分支，保留必要安全保护。整个 F05 不得据此全部 PASS。
- 验证边界：本轮仅授权接口静态核查、候选差异，未运行完整本地 Gradle/Android/Python，F05-C CI_PENDING、设备 NOT_RUN。待验证：真实远端 Binder getInfo 卡住、死亡、迟到回复及恢复后再次识别；Android PackageManager、bindService、unbindService 等系统调用也可能异常阻塞，本次只解决 PluginInfo 同步握手，不把它们承诺为绝对有界；握手超时时下一次连接尝试仍可能在握手准入前短暂创建并释放注册，不会启动第二个物理握手。F05-B 的 Android 安装取消、重建、网络及文件删除异常设备证据仍未结；F05-D（F05-07）引擎释放交错、全仓反向残留与九项最终复审；正式发行签名/授权资产及 MPL 对应源可获取性未结；F06 待验。最终只移除候选临时分支触发配置，保留有效发行目录/URL 验证改动。

## PLG-F05-D1｜引擎释放与生命周期交错治理（接管候选）

- 固定基线：`811605e6883bfce28aa675a56ad8d687ad9cca58`；F05-C CI [49075552393](https://github.com/ttiaogou/FRDM/actions/runs/49075552393) SUCCESS；Main `25f3abcf775ea1cc28f3a19dd287ee74f1b34eec` 不动。本次读取 AGENTS.md、00/01/02/11/12/13/14/15、职责总表/图/状态、治理及回归规范。
- 源码根因：OcrPluginService 原 scheduleLifecycleRelease 记录 expectedCreation 后在 engineLock 内比较，真实冷加载完成使 engineCreateCount 增加，导致仍未重绑的释放错误跳过；detectInternal 在取得 engineLock 前解码，解绑先释放后旧请求仍可重新加载。服务销毁后的异步释放与新实例可能交错，原实例级锁/槽不能保护共享模型暂存目录；新旧实例原生操作也可能重叠。ORTSessionManager.release 清理自身 sessions，不关闭共享 OrtEnvironment。
- PLG-F05-D1：修复解绑/销毁发生在首次引擎创建期间因 creationCount 变化跳过释放，以及图片解码跨退休代次后重新加载引擎；原生命周期令牌改为绑定事实的不可复用身份，解码前捕获、engineLock 内取得模型/引擎前复核；生命周期释放仅按自身当前退休令牌及原安全隔离事实裁决。原物理请求槽和引擎锁移至插件进程唯一实例，避免服务重建与共享模型目录/原生调用交错；各服务仍只释放自己的 holder。保留实际推理退出/Bitmap 清理前占用、原 watchdog、失败隔离、签名及 IPC 合同；未新增恢复任务或重试。原 A08 文件新增2项生命周期身份回归，原架构检测新增反例；CI_PENDING，真机 NOT_RUN。
- 保护：绑定令牌只代表服务实例绑定事实；解绑/销毁令牌更新后，旧解码不能取得引擎；已在 engineLock 内开始的物理工作仍自然退出并清理。重新绑定使旧释放无效；若释放已进入锁，新请求只能在释放完成后取得引擎。旧实例只释放自身 holder。移除 OcrEngineHolder.currentCreationCount 只读快照，保留锁内创建次数、引擎缓存及超时隔离。getInfo 不加载模型；Binder 接口、预算及正常取消合同不改。跨实例旧 holder 与新 holder 短暂共存不等于并行原生操作，不声称平台异步任务立即退出。
- 验证：原 A08 文件新增 retiredBindingRejectsLateDecodedRequestAndKeepsReleaseCurrent、rebindInvalidatesOnlyOldReleaseAndOldRequestEpochs，登记原测试归属；原 architecture observation 门禁及突变反例原位补强。仅源码/静态差异核对，完整 Gradle/Python CI_PENDING，真实 Android/Binder/原生交错 NOT_RUN，不以 JVM 令牌测试代替真实服务。无新文件、模块、恢复策略或生产定时器。下一步 F05-D2/D3/D4，F06 待验；未获授权合入 Main。

## PLG-F05-D2～D4｜剩余实现必要性、全仓反向残留及九项交叉复审（同一施工单位）

- 固定候选 `bd4b2f5b7577b8926da14a04d11381892d2b00a2`；D1 CI [49076960412](https://github.com/ttiaogou/FRDM/actions/runs/49076960412) SUCCESS，五项必需 job 成功，CodeQL skipped，Main `25f3abcf775ea1cc28f3a19dd287ee74f1b34eec` 不动。沿用且复核前轮 AGENTS.md、00/01/02/11/12/13/14/15、职责总表/图/状态、治理及业务回归规范。
- PLG-F05-D2～D4：同一施工单位完成剩余必要性裁决及定向反查；固定候选 bd4b2f5b 的196个受版本控制源码/测试/工程文件读取0失败，固定生成SDK20源文件均读回；旧多插件扫描/版本选择/空闲解绑/请求重放/混合诊断状态/旧主版本门禁/创建次数释放门禁未见生产残留，负向测试、实际v1合同保留。人工核验合成只读预览依据原需求保留，不宣称真实样本已实现。退役宿主两个仅测试使用的超时包装、无实例的冷加载异常类、测试专属deadline后置注入、重复固定服务查询、独立APK内未消费的SDK通用create/recognize/字节数组入口及默认资源/asset回退、无消费者冷加载getter、OpenCV恒true返回。实际文件由原model manager传入，真实deadline、原生清理、真实推理算法不变。修复选择图预览构造Throwable及Handler拒绝投递后的Bitmap释放、BUSY/退休Binder拒绝时附带诊断FD关闭。原A08文件新增1项实际文件字典回归，原超时及硬guard测试直接使用真实分类/构造，既有架构门禁增加反例；无新文件/模块/状态机/线程/恢复策略，CI_PENDING，真机NOT_RUN。
- 反查范围：固定提交完整tree 437条，逐批读取196个非docs源码、测试、AIDL、Manifest、Gradle、工作流及脚本（0读取失败），围绕既知退役符号及OCR入口定向检索，逐个裁决实际命中；HomePage.selectedPackage是目标应用配置而非旧多插件状态；requiresHostVersion等负向测试不删除。进一步核查Gradle固定PaddleOCR revision dab3fe35379033fdcb2d0e9572fac0b36c9a9ebf 的20个生成源，RecognitionEngine真实调用ORTSessionManager，未见退役SDK调用。生成上游BitmapUtils.imdecodeBGR定义保留于固定外部源，已无本地入口，未改生成清单或上游算法。定向反查不是对全仓任意未命名等效实现的形式化证明；本轮未执行本地删除编译模拟或DEX检查。
- 源码根因及保护：原Host固定query和refresh各自读取PackageManager，后者将异常统一为组件缺失，改为唯一固定查询并复用原失败分类；签名、服务启用、权限、安装代次、兼容核验、握手槽及有限恢复不变。PaddleOCR/OCREngine原有无消费者SDK入口可绕开实际模型与显式共享deadline，现仅保留实际文件与显式期限入口；模型字典及ONNX只读取原已校验私有文件，真实缺失按原类型失败；OpenCV底层实际initLocal false检查及异常日志保留。guard只在构造时接收deadline，移除仅测试用后置注入，原phase/期限/硬退出/失败隔离和实际物理锁不变。原UI构造失败只catch Exception，外层runCatching会捕获Throwable却遗留Bitmap；Handler.post返回false未回收双图，现按原持有者直接释放。原插件BUSY/退休早退只关imageFd，收到的可选诊断FD未被withRequest接管，现直接由既有relay关闭，不开新journal，不改变业务准入及旧v1 IPC。
- 必要保留：人工核验只读预览（原需求保留且清楚标示合成数据）、系统安装确认及原签名/hash/版本/容量/HTTPS、一次启动激活、v1 AIDL/Parcelable/旧默认性能结果及raw/encoded真实兼容合同、固定目录外部schema、唯一连接所有者及有限恢复、物理请求槽/握手槽/原生锁、取消迟到隔离/原生失败隔离/watchdog、模型hash及原子提取回滚、独立本地性能日志和有真实消费者的诊断管道。无需求扩张，不增加正式发行、真实样本保存或UI功能。
- 九项交叉裁决（源级）：1根因直接修复；2Host/Plugin/UI各在原责任位置；3退役无消费SDK默认/重复查询与包装，保留签名/权限/原生安全必要门禁；4模块/AIDL/Gradle未改；5连接状态仍Manager、资源实际owner；6源级闭环候选，CI与设备待验；7复用固定查询、真实分类器、原ModelManager、原Relay；8无新增预留；9直接File和显式deadline，消除无差异返回，保留必要原生安全。最终全工程裁决不提前PASS。
- 测试：原A08 failureKindsKeepExecutionAndConnectionSemantics四断言迁至真实分类器（精确正向分类及任意自由文本拒绝），4处guard测试改为与生产相同构造传deadline，原断言不改；新增characterDictionaryReadsOnlySuppliedModelFile实际读取及缺失失败；原架构测试增强单查询/SDK退役、两FD释放、图片不可投递及构造异常反例；原测试登记+1，未删除测试。未在本地完成Gradle/Python，CI_PENDING；设备包括Android Binder、真实冷/热加载、原生释放、网络/安装/UI资源生命周期仍NOT_RUN，正式发行签名/授权资产/MPL对应源可访问性待证；F06进行最终工程核验及临时工作流清理，不核销MAIN-OCR-01，不合入Main。

## PLG-F06｜最终工程核验、产物反证与正式工作流清理（候选）

- 仓库 ttiaogou/FRDM；固定已验生产树 `860c6646ba6b8a114be2b4e1dbf59ba80339c07d`，Main `25f3abcf775ea1cc28f3a19dd287ee74f1b34eec`，ahead 25 / behind 0，未分叉。沿用并核对未变更的 AGENTS.md、适用 00/01/02/11/12/13/14/15 分片、职责总表/图/状态、治理与业务回归规范；未改变规范、职责、模块或状态所有权。D2～D4 实际 CI [49078369421](https://github.com/ttiaogou/FRDM/actions/runs/49078369421) completed/SUCCESS；架构、全模块测试、主APK、插件APK、校验上传五必需job通过；CodeQL按现行配置skipped。F05-A原失败及修正版历史证据保留，不重复施工。
- 测试数量对账：Main登记679 Gradle+49 Python；候选登记694 Gradle+52 Python（净+18）。实际 CI Gradle报告 artifact 16661770831 下载后解析29个JUnit XML suite，694 tests、0 failures、0 errors、0 skipped；OCR插件原文件42项（20 runtime+22 guard）、Host原文件49项、App OCR UI原文件16项，三文件共107项；Python日志52 tests OK，原架构准入、登记结果门禁、真实编译器禁止跨模块访问均成功。新增测试在原A08/B07/A01文件登记，不新增测试文件；登记及实际执行结果一致。
- 测试迁移复核（对照Main和候选实际测试体）：compatibilityRequiresSupportedEngineHostVersionAndBothRecognitionCapabilities→compatibilityRequiresSupportedProtocolEngineAndBothRecognitionCapabilities：保留引擎与两个识别能力拒绝断言，废止host版本门禁断言改为无该门禁；另原v1协议测试继续拒绝未知/不兼容协议。lifecycleTimeoutReleasesBindingAndAdmitsNewRequestWithoutDiagnosticConsumer→requestTimeoutDoesNotDefineConnectionHealth、connectionSnapshotSeparatesRequestOutcomeFromConnectionHealth及原注册幂等/物理占用测试：旧超时强制解绑和混合状态准入不再是契约，保留新请求接纳与幂等释放；lifecyclePublishesOrderedOutcomesAndRejectsLateSuccessAfterTimeout→completedReplyCannotOutliveDeadlineOrCancellation、握手物理租约及原取消/迟到回归：退役混合sequence，保留实际deadline/取消/迟到拒绝；failureRecoverySeparatesRetryFreshInputCancellationAndDeferral→failureKindsKeepExecutionAndConnectionSemantics、connectionRecoveryKeepsItsOriginalFiniteAttemptAndTimeBudget及原物理占用/取消测试：退役请求重放/旧状态映射，实际timeout集合、精确稳定信号、连接/执行分类保留；singlePluginDiscoveryReportsDistinctFailureBoundaries→fixedServiceQueryDistinguishesUninstalledFromMissingComponent及原协议测试：退役候选扫描，不混淆未安装、组件缺失、协议不兼容。installedBindFailureIsNotDescribedAsSignatureOrProtocolMismatch→managementDisplaysOnlyTheExistingOwnersConnectionSnapshot及源端真实失败分类/观测测试：不再由管理页猜测连接失败原因，保留真实连接状态及源端分类。managementBindFactsAreAcceptedByExistingObservation→connectionBindFactsAreAcceptedByExistingObservation：实际bind_accepted、失败、身份和入库断言保留，scan身份改为connection；ocrRelativeTimingAndStateSequencePassWithoutRelaxingPrivacy→ocrRelativeTimingAndDirectPhasePassWithoutRelaxingPrivacy：保留相对耗时、隐私拒绝及等待生命周期，退役混合previous_state/state_sequence，直接phase和真实结果取代。上述为批准变化的契约映射，不声称废止行为仍等效，也不把纯JVM替代真实Binder。候选全部原登记未变更用例继续执行；当前没有新增测试退役授权或施工。
- 实际双APK验收：下载 CI artifact 16661611418，evidence.txt 固定commit与候选一致；直接计算 app SHA256 024964804a74b26ca0c9e9dd4967bba71cc3d9457f586637867c604915163b1e，plugin SHA256 44baa8982932752cc7ac8ec30c2e2bb7a43d1ded8a7582a9d7ee3c0de2d5ee3e，均与CI evidence一致；CI apksigner及发布job证实共同签名 5869d5e5eddae03db76c682f9a5b516f6e6180676d3f83b3615cc69b295620d9，stable_signing=CONFIGURED，开发签名不是正式发行签名证明。主APK com.freedom 1/1.0，插件 com.freedom.ocr.plugin 1/1.0.0。主APK 26 DEX/4992定义类，无插件50类、Paddle/ONNX/OpenCV、lib/及模型assets；插件11 DEX/2390定义类，Paddle80、ONNX64、OpenCV211、插件50，com.freedom仅共享API24及插件50，无宿主/业务/观测类；实际本地解析DEX class_def/class_data/method_id，不以字符串匹配冒充类定义。两APK共享API各24类。旧OcrLifecycleStateMachine、OcrPluginDiscoveryReport、OcrColdLoadTimeout、通用PluginCapabilityKeys不见定义；定向旧方法installedPackageRevision/currentState/hasHealthyConnection/currentCreationCount/refreshServiceInfo/超时包装/guard后置deadline等未见实际定义。仍保留真实PaddleOCR显式create、实际recognizeResult链、结果耗时getter、上游固定BitmapUtils.imdecodeBGR定义（D2～D4已判定本地无消费者，未改上游allowlist）；不把同名正常协程create或识别方法当残留，不声称任意未知等价旁路形式化清零。
- APK模型：插件唯一内置目录schema1及三文件，检测9880512字节/SHA256 d73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e；识别21159378字节/5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634；字典配置150579字节/ab078671bb49f06228eadccd34f1bb501e157f7a047095ffb943ba81512c77d1；实际值和目录固定哈希/最小大小全部一致。插件四ABI的ONNX/OpenCV原生库保留，非已退役的APK候选ABI筛选。两APK确有MPL-2.0与来源notice，插件另有PaddleOCR Apache-2.0 LICENSE。MPL对应源可获取性未验，不等同完整发行许可验收。实际候选catalog schema1单项固定最新版本，apkUrl为空；CI明确告警不可在线安装，不创建Release或擅自配置URL。
- 九项最终工程裁决：继承D2～D4源级实际证据及本轮构建/测试/DEX证据，根因、职责、必要前置、依赖、状态/副作用、复用、预留、防御性在已审范围内通过工程核验；闭环工程通过原固定生产树的验证，真实Android Binder/服务重建、系统调用未返回、启动唤醒及恢复、取消与原生释放交错、安装/更新/卸载、Activity重建/图片与APK清理、慢网络/实际冷热推理、跨版本升级仍NOT_RUN；物理阻塞不可强制终止，HTTP连接/读超时不是绝对下载截止。正式发行签名、授权资产URL、MPL对应源码可获取性仍待证；CodeQL skipped。没有新增生产问题施工，不核销MAIN-OCR-01，不把未知真实设备结果当通过。
- 工作流清理：仅将push branches恢复为[main]；workflow_dispatch、可信GitHub Releases HTTPS校验和新版固定最新发行schema原样保留；本提交仅工作流单行与原治理文档更新，生产/测试/构建任务/签名配置不变。授权接口无workflow_dispatch写操作，清理后的候选不会由push自动触发，需在既有Freedom CI界面手动选择codex/plg-main-20261212触发并核实新HEAD，最终同SHA CI_PENDING；不以原树CI冒充清理提交CI，不修改main，不新建临时工作流。最终合入Main须用户独立批准。
