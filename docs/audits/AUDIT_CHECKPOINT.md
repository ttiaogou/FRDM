Y��x-���jם��i��+��j[h��ܢ���͵�:-jZ.����)޳p�"�8�S# AUDIT_CHECKPOINT — PP 当前治理检查点

仅记录当前进度，不替代 [AGENTS.md](../../AGENTS.md)，不授权下一阶段改动。历史见 Git 提交及原审计报告。reviewedHead/tree 为本轮实际复核的施工前基线，最近完整 CI 已通过的提交另见已验收工程基线；本次结项记录提交的 SHA 和 CI 以 Git/Actions 实际记录为准，避免自引用及无意义反复提交。

| 字段 | 当前记录 |
| --- | --- |
| repository / branch | ttiaogou/FRDM / PP |
| reviewedHead | bc08a0d009a32f6fcd110868cba40a6f7ec0253f |
| reviewedTree | 0998cfe14afa107e4622274983cc325732bd0d2b |
| 已验收工程基线 | PP fe8a580f3f2ef00bd73de915fc8ef15b84ac8894；[完整 CI 46275570577](https://github.com/ttiaogou/FRDM/actions/runs/46275570577) completed/success |
| 当前任务 | PP CI：用户要求开发阶段不强制固定签名，修复缺失签名 secret 导致的两个 APK job 失败 |
| 当前状态 | 固定开发签名改为可选；默认 Debug 签名可独立上传，已配置固定证书时仍验证一致；新 CI 待验 |
| 验证策略 | 保持五 job、独立构建、全部架构及业务回归、OCR 单测、CodeQL；新增缺 secret、默认 Debug、已配置证书、错误签名及无效密钥专项测试；实际 CI 待验 |
| 设备验收 | 用户认可 150454-430 2+2+2 及再次进入招呼列表、150757-156 拦截成功与 1/2；详见 [永久行为基线](DEVICE-ACCEPTED-BEHAVIOR-20261129.md)；APK SHA 未核验，历史其余未覆盖场景保留 |
| 当前职责建档 | 32 项：A 16、B 12、C 4；证据基线仍按职责表，不虚报逐方法核查 |
| 台账 | 54 项：RETAINED 3、CANDIDATE 16、OPEN 3、LIMITATION 1、DEFERRED 1、CLOSED 8、VERIFY_PENDING 22 |
| 工作区 | 远端 Git tree/compare；无本地 checkout 验证 |
| 改动范围 | 共享 CI 签名脚本、android-build.yml（步骤命名）、R09-F Python、ArchitectureBoundaryTest、当前检查点；不改生产业务、Manifest 或正式签名配置 |
| 下一阶段 | 核验本轮五 job、两 APK 上传；默认 Debug 跨 runner/run 证书可能不同，设备绑定与覆盖安装未验 |

## CI 修复：固定开发签名不再强制（用户授权 2026-11-29）

- 前次 [CI 46284814785](https://github.com/ttiaogou/FRDM/actions/runs/46284814785)：架构、全部业务回归、CodeQL、两 APK assemble 及 OCR 单测均成功。两个 APK job 唯一失败为 FREEDOM_DEV_KEYSTORE_BASE64 为空、FREEDOM_DEV_SIGNER_SHA256 缺失，导致上传跳过。
- 用户明确当前开发阶段不需要固定签名。缺少 secret 时沿用 AGP 默认 Debug 签名，只检查 APK 自身签名有效，不要求固定证书，正常上传；有配置时继续严格验证固定证书，配置错误不得回落。原有 signature 级 IPC 权限及 release 签名不变。五 job、两次 APK 构建与两份直接上传保持。
- 默认 Debug 不保证两个 runner 或前后 run 签名相同，因此不能承诺 OCR 服务绑定、跨版本覆盖安装或长期升级兼容；不宣称真机已验收。交付规范正文仍由用户自行维护。

## CI 主程序与 OCR 独立并行构建（历史）

- 恢复 2026-11-22 五 job：arch-guard 后 test、build-freedom-apk、build-ocr-plugin-apk、codeql 并行；主/OCR 各 assembleDebug 一次、各自直接上传，OCR 单测仍在上传后执行，无精简版、候选传输、发布等待 job。CodeQL 编译不打包。
- 保留 signature 级权限及已有 release 签名配置。仅接入可选固定开发 keystore Gradle 属性 freedomDevStoreFile；可信 PP 非 PR 构建从同一仓库 secret FREEDOM_DEV_KEYSTORE_BASE64 恢复标准 Android debug 格式开发密钥（androiddebugkey/android），分别校验 APK signer SHA256 与该密钥证书一致，缺失密钥时保留编译检查但拒绝上传并使 CI 失败。禁止回落到随机签名配套工件。私钥不入源码、不作为 cache 或 artifact 上传，构建后删除临时文件。PR 和其他 ref 保留编译与测试，不发布随机签名 APK。
- GitHub 连接不支持 secrets 管理，无法确认实际密钥配置；首次迁移可能需要原合法签名或用户备份后重新安装两应用；同密钥、接口兼容后主程序更新不要求 OCR 更新。当前 OCR 每轮 CI 仍构建一次，按变化触发发布是另一个可选优化，不在此轮增加机制。新 CI 未完成，交付规范正文由用户自行维护。

## CI 产物上传与源代码验收分离（上一轮历史）

- 用户明确区分 APK 构建产物与源代码验收：构建及配套签名成功即可上传，业务回归/CodeQL 失败仍阻断源代码验收，禁止把红色 CI 或未完成检查当成通过。取消 publish-apks 及跨 runner 候选打包、下载、重复上传；不修改交付规范正文，原说明与现行授权的差异由用户后续维护。
- OCR 单测在同 runner 两件上传后执行，取消时不执行，失败照常使 job/CI 失败；不移除原 Gradle 测试，不改变签名、权限或生产源码。架构门禁仍先于构建；测试/扫描/构建三个 job 仍并行。
- 上轮 CI 46282535084 已确认架构通过及三个分支同时启动，查询时未完成；本轮完整 CI 及实际工件待核验。

## CI 去除重复构建（上一轮历史）

- R09-F 5608cf2873c5e9e96104ea8caec1cc8805532457 增加同 runner OCR 配套构建，独立 OCR job 同时保留；历史精简对比仅少 1806 bytes。CI 46275570577 精简构建 61s、配套 OCR 45s、独立 OCR 测试及构建 39s。
- 保留同 runner 原 debug 签名策略，主 APK assemble 一次，OCR testDebugUnitTest + assembleDebug 一次，移除重复的独立 OCR job 和例行 shrink 对比；保留可手工使用的 Gradle shrink 参数，不更改生产构建默认配置。CodeQL 仅编译源码，不算 APK 打包。发布仍要求架构、测试、CodeQL、配套构建全成功，并校验两件 SHA256。
- 前次 CI 46281730131 实际架构通过，16:04:37 UTC 四个分支同时开始；前次 Kotlin ArchitectureBoundaryTest 仍要求旧五 job 及三工件上传，本轮迁移对应断言，不删除该测试或业务断言。前次完整 CI 尚无确认成功证据，新 CI 待验。

## CI 并行构建证据（上一轮历史）

- BGP-03（96f7c87b5aa6b963798a17339b20ca17fed1d0ef）将 build-freedom-apk 的 needs 从 arch-guard 扩为四个 gate。CI 46275570577：架构 129s，测试 221s，OCR 62s，CodeQL 328s，主 APK 289s；主 APK 在架构完成 333s 后开始，整轮 755s。
- 现行方案：主 APK 构建恢复只依赖 arch-guard；普通、精简与配套 OCR 仍在同 runner 构建和签名校验，内部候选仅作 job 间传输、保留 1 天，非正式交付。发布 job 依赖全部五项前置成功，校验候选 SHA256 后才发布原三份正式工件。候选仍对有 Actions 工件访问权限者可见；不作为验收或正式交付凭据。
- 独立 OCR 构建与配套 OCR 构建有重复编译成本，但分别承担独立测试和同签名交付，暂保留。CodeQL stub 按现有兼容用途保留，不删除。无生产职责变化。新 CI、APK 实物、实际性能待核验。

## R11-B 证据

- 真机日志 169 条 WARN，16 份 incident，153 次拒绝。正常滚动的固定 UNKNOWN 说明、常规就绪转换等被旧关键词分级当作警告。原日志保留，只对已观测的精确正常 legacy 记录识别时间前缀及结构化说明；WARN 取证入口复用同一分类。真实未知页面、超时、失败和明确声明级别不降级，原有事件容量/高严重级别预留不改。新增真机样例正负向测试。
- 原 ZIP 清单复核：incidents/page_nodes/page-1.json 已登记相对路径、大小和 SHA256，实际哈希相符；不改导出或 manifest。诊断节点文件及日志证据分开保留。新 CI/设备验证未执行完成，不推断全部告警为误判。

## R11-A 证据

- 用户照片显示动态加热为系统通知行，有红色 1 徽标且无普通时间戳。原分类器精确系统名称名单遗漏，可能被归为 UNCLASSIFIED；seq1431 私人未读=0、未分类=2、全体未读=1，随后滑动到 seq1477/1481 才出现边界候选；无同次行名称证明，不宣称唯一因果。
- 仅新增精确名称，复用既有 privateBoundaryReadStatus(SYSTEM_ENTRY)=READ，原始未读徽标仍 UNREAD，禁止点击入私聊。原真实私人未读及未知未分类、稳定两次、恢复账本等保护不改。新增分类到业务边界回归断言，既有 l07cSystemBadgesAreReadForBoundaryWithoutChangingRawStateOrEligibility 等仍执行。新 CI/真机未验。

## R10-B CI 修复证据

- CI 46152556918 架构 job 141002125916：243 tests，3 failures；同一 PP reduction 规则指出 AppCompositionRoot 的 PageRuntimeLifecycle 引用 4 > 2。其他四个 job 跳过，不推断编译通过。
- 将原 reconcileUnclassifiedPage 返回值改为只读观察结果：仅同代次、允许观察、未处于交接或 STOPPING、且仍然未确认时返回 true；首次转入未确认、已确认、旧代次返回 false。原状态转移及写权门禁不变。组装层复用返回值并校验同一 session，不自行增加生命周期判定。实际文本引用：AppCompositionRoot 4→2，RunSessionCoordinator 33→33；原架构 verifier 和阈值不改。
- 原协调器回归增强首次/持续/旧代次/恢复断言，原测试仍保留；精确逆向复原前一 CI 源码，R00/R01 原清单不变。完整 CI 和真机待验证。

## R10-B 本轮证据

- 全局统一观察入口覆盖私聊、招呼、动态任务；连续观察仍 UNCLASSIFIED 才触发通用取证，准确包名/窗口 ID/代次匹配且 5 秒内的页面类告警可以触发；拦截/图片现有子事务明确证据失败在原 wait 回调触发，正常发送中、手势等待和退避不触发。无新调度器/任务授权。
- 共用 MomoSocialAdapter 只读 captureAnomalyPage；目标包、当前窗口、runId 重验，NONE 文本模式，480 节点、48 深度、300ms；每轮至少间隔 1s、单份写入在途、诊断 warning lane 容量检查。重复结构及原因在 writer 去重；窗口/运行代次或原因变化可保留新证据。
- RunIncidentEvidenceStore 原 writer 内独立异常节点保留 16 份、每份 128 KiB（最多 2 MiB/轮），结构 JSON 原子写入 incidents/page_nodes/page-N.json；普通 64 份预算/标准 16 份不变。超限不覆盖既有现场，过大缩减节点并保留截断信息；故障时也可能因窗口切换、无根、写队列满或容量耗尽未采到，不把取证变成业务前置条件。
- 原诊断 manifest、ZIP 组合以及 incident history 复制校验包含异常节点文件，只有节点证据没有日志 incident 的轮次也保留；原历史 20 轮/16 MiB 上限仍生效。仅有精确窗口证据的告警才参与，未覆盖每个无上下文错误或崩溃后的页面；不为故障而持续采样所有节点。
- 原 R05/R08/D01/R10-A 精确逆向经 R10-B 归一后继续核验，原 R00/R01 清单和 S0 不修改。新源码/测试未本地 Gradle 执行；真机、实际 ZIP 尚待验。

## R10-A 本轮证据

- 拦截设置页行已确认时不再读取 tv_user_name/原聊天标题；缺少状态标签可打开弹窗，不视为 OFF 或成功；实际 switch OFF 才切换，ON 才确认，之后允许已验证开关的返回路径。状态明确 OFF 则仍重新核验，不盲目切换。
- 统一入口对非独立业务页面优先复用当前子事务的实际组件证据；独立页面匹配优先、原聊天身份返回确认、父租约/运行代次、窗口、实际命令 permit、检查点、用户触摸及 UNKNOWN 门禁全部保留。MomoPrivateFollowUpController 和 RunSessionCoordinator 不新增或改变权威状态。
- 图片发送审计：WAIT_FREEDOM/WAIT_SELECTION 补用原 ownedSelectionTarget/ownedSendTarget（后者保持原相册 windowId 和代次条件）；保留原相册/目录/重试弹窗证据及具体发送防重复门禁。图片发送没有本次真机复现证据。
- R10-A 精确修改指纹及逆向可恢复全部四个前置源码/测试 blob，D01-D3 与 R05-F 历史重建保持；M04 冻结动作解析器不改。原 SETTING_STATE_UNKNOWN 等待断言仅按已授权的确认行可打开/已验证可返回规则更新；未知页面和弹窗证据不足仍 WAIT。
- 无本地 Gradle 或真机执行结果；本次报告不宣称通过。异常节点采集另一个已约定提交，不扩大本次。

## 批次进度

| 批次 | 状态及证据 |
| --- | --- |
| G01-A | 完成：[引用及冻结核查](FRDM-PP-G01-A-DOCUMENT-INTEGRITY-AUDIT.md)，46134802486 success |
| G01-B | 完成：[现行架构说明](FRDM-PP-G01-B-CURRENT-DOCUMENTATION.md)，46135597745 架构 gate success |
| G01-C | 完成：[历史归档](FRDM-PP-G01-C-HISTORICAL-DOCUMENT-ARCHIVE.md)，46136302512 架构 gate success |
| G01-D | 完成：三文档已建，46136977140 架构 gate success |
| G01-E | 完成：导航及精确保护接入，46137618668 完整 CI success |
| G01-F | 累计差异、规范、归档、结构及已验收基线复核完成；完整 CI 46139876328 success |
| D01-A | 只读核心链路审计；遗留引用未穷尽 |
| D01-B | 独立节点 ZIP 退役子项实施，修复提交完整 CI 46142186044 success；剩余缓存/旧接收器未收敛 |
| D01-C | 三范围统一导出已实施；完整 CI 46143262439 success |
| D01-D1 | 旧批量 ZIP 打包器退役；完整 CI 46144656958 success |
| D01-D2 | 旧节点检查器四个专属组件退役；完整 CI 46145903809 success |
| D01-D3 | 用户专项授权 S0 节点旧广播及重复缓存退役；完整 CI 46147357411 success |
| D01-D4 | 扩展全仓引用及专项回归；完整 CI 46148339153 success |
| D01-E | 工程验收通过；真机未执行；候选问题保留 |

## G01-F 复核及验收证据

- G01-A 前基线 a61a7cf736a5e98d98b1325f7a244865e59b8805 与 G01-E HEAD 完整未截断 tree 比较：925 → 936 blob；Git compare 5 commits ahead、0 behind、50 renamed / 11 added / 10 modified（Git rename 为相似性分类）。仅两份非 Markdown 差异：G01-A 新增文档扫描器、G01-E 原 R01 测试追加；778 个原源码/规范/冻结清单/CI/Gradle 等保护范围文件 blob 一致，436 个物理 main Kotlin 文件不变。没有生产源码、业务测试、构建及工作流变更。
- AGENTS 旧 blob e0879a754be35699d0cc8741caa4e31cccd1aa1b、新 blob edb31ea66ae4ff5f6fd8aea0dd3b347c7cf8352f；原全文 7238 bytes 为新全文 9563 bytes 的完整前缀。十份规则 blob 与原 R01 一致；R01 原清单 033bb92c5bc369ba7d7e315ac11fd3bfc9b513a7，INTEGRITY.json 718949976c8ec98598f247fdd5d854e815101c03 均未变。现有 R01 精确迁移保留全部旧测试，新增三项结构/逆向验证。
- 归档索引 53 项逐一比对：52 项原 blob 完全一致，旧 ARCHITECTURE.original.md 的 7 处链接反向恢复后全文与原文完全一致。重点检查 AGENTS、三份治理文档、归档索引 218 处仓库内部路径链接，无缺失目标；全仓词法扫描不证明外部 URL、锚点或动态路径有效。
- [G01-E 架构 job 140956354191](https://github.com/ttiaogou/FRDM/actions/runs/46137618668/job/140956354191)：216 Python tests、三项新增测试均 ok、ARCHITECTURE CHECK PASSED；936 tracked / 934 text / 2 PNG / 110 文档及配套 / 0 链接异常候选。Unit tests and reports、Build Freedom debug APK、Build OCR plugin debug APK、CodeQL 均 completed/success。
- [G01-E APK job 140956846775](https://github.com/ttiaogou/FRDM/actions/runs/46137618668/job/140956846775) 实际日志三次 BUILD SUCCESSFUL，R09F_APK_SIGNING_PAIR_VERIFIED SHA256=716ffba13bbb5019717d9eecfc21b793353005138a31ea1cdbafe607954b7220。普通、精简、OCR 工件均存在且查询时未过期；为同 run debug 配套，不是长期正式签名合同。
- 台账 DOC-007/008 依据 G01-E 完整 CI 与 G01-F 实际复审关闭；其余 R09G-G01～09 及 GOV-001 保留原分类。职责表 A/B/C 不改变；尚未穷尽逐方法状态读写、动态调用图及全仓语义去重，不将结构验证当作全部 AI 合规或设备通过。用户延期真机 F01–F12 仍有效。
- 此为治理工程基础设施验收，不是新增生产架构，不是对任何历史候选代码的删除授权。历史索引见 [归档](../archive/README.md)。

## D01-B 本轮证据

- 基线 S0 Service blob 2ee39d722c21947e1a73305ec8559e1f0226cdc8；其旧高亮接收器仍读取 LatestAccessibilityNodeDump。禁止为清理缓存而擅改 S0。
- MainActivity 7e4148b1006924f66b11308f394b7752279f0984 → 94a8c122f60d52f24d59b4edb96d212a7d6a295d；LatestAccessibilityNodeDump 0373e7e20e2d921aebb2559fe910a6c7aed22c67 → 2d636faa98ed11fdecae133692ab3b4ff720905e。两文件均仅删 70 行，精确逆向重建原文。新检测 [D01-B](../../tools/architecture/test_pp_d01b_node_zip_retirement.py) 保留原 R08-D 历史逆向，R00/R01 追加准确 S1/证据 pin，未删减原断言。
- 保留现有运行诊断、归档导出、可视化布局保存、自动监控摘要及缓存读写；D01-C 未施工。无本地 Gradle/真机结果；新提交 CI 状态以后续实际 Actions 为准。

## D01-B CI 修复证据

- [CI 46140766984](https://github.com/ttiaogou/FRDM/actions/runs/46140766984) 对 6dc090025ab32234804efe415b6f7bf295416056 completed/failure：架构及资源、Freedom APK、OCR APK、CodeQL 均 success；[单测 job 140966463064](https://github.com/ttiaogou/FRDM/actions/runs/46140766984/job/140966463064) App 961 项中 1 项失败，FloatingWindowLifecycleBoundaryTest.runRecordsZipExportRemainsIndependentOfTheFloatingWindow 第 106 行仍要求已授权退役的 launchNodeDumpExport() 存在。
- 仅把旧存在性断言迁移为禁止入口及方法存在，更新 logExport 方法截取边界；原有悬浮生命周期、保存、回读、清理及其他断言不变。原测试 blob b7e725a22c349128aa720bf32fa8e13f95336ca9 → 9dc38c8285e88d2d30f033f414f46b7111e6eab2；R01 保留原清单并追加精确新 pin 与逆向重建检查。生产源码不变，新 CI 待验证。

## D01-C 本轮证据

- MainActivity 94a8c122f60d52f24d59b4edb96d212a7d6a295d → 099ca52fb0d6dcf1ae9d394fa624725f5d233a3c；综合范围默认全部已封存样本，选择等待封存时复用原确认、轮询，保留原归档选择路径。诊断、归档、综合共用 createExportBundle、SAF、回读和保护性清理；未改请求码及保存事务。
- SessionSampleArchiveManager 7840a6f0f279bd4b6f33bc6814c6e053eed059ae → c1527cfb178dffd2b429924f0a245cb6327edde3；只修正关联历史报告兼容条件，排除 active/finalizing、未关联历史封存要求与删除授权不变。
- [D01-C 精确迁移测试](../../tools/architecture/test_pp_d01c_combined_export_migration.py) 接入原 R00/R01/D01-B/R08-D 历史链；[组合导出测试](../../app/src/test/java/com/freedom/ui/logs/D01cCombinedExportTest.kt) 覆盖双样本共享关联诊断、未封存、旧关联与未关联历史、独立异常、无样本情形、清理保护。新 CI 待验证，未本地构建/真机测试。

## D01-D1 本轮证据

- 基线 2f5a7a4aa0325cf14cc1163ffc280f56d8d2122a；[CI 46143262439](https://github.com/ttiaogou/FRDM/actions/runs/46143262439) 五个 job 全部 success。分批扫描同一 Git Tree 中 App main 239 个 Kotlin/Java/XML/AIDL/JSON/properties 文件，旧方法仅自身定义，明确已见两处单测调用；不将词法扫描冒充全仓动态调用分析。
- SessionSampleArchiveManager c1527cfb178dffd2b429924f0a245cb6327edde3 → f64aa840ffb36e8ae9a679af9bbcb2af7fc1efe5，精确删除旧方法 61 行；现行 createExportBundle、cleanupAfterVerifiedExport、源指纹与封存保护逐字节不变。
- SessionSampleArchiveManagerTest 755a8f1aa7c51037e3c1036223ea9e733d313423 → efbc15dfc2c46e3c976caa10270e07c34aa2fa25；旧多归档隔离、内容和源保护迁移至当前 samples/runId 结构，旧至少两条限制退役，验证单条有效及空选择无诊断拒绝。新增 [D01-D1 精确迁移与全模块引用门禁](../../tools/architecture/test_pp_d01d1_batch_packager_retirement.py)，串接 D01-C 历史逆向，原清单及 S0 不变。新 CI 待验，无本地 Gradle/真机结果。

## D01-D2 本轮证据

- 基线 080fcd17a43f919898435a720806b1d9b8440cb4；[CI 46144656958](https://github.com/ttiaogou/FRDM/actions/runs/46144656958) 五个 job 全部 success。接续 D01-D 首段 App 112 个文件引用扫描，对 D01-D1 基线其余 127 个 App main 文件扫描；四个候选标识仅在四个专属文件自身/组内出现，未声称穷尽动态调用。
- 退役 S1 旧检查器文件及 blob：NodeInspectorDialog.kt 4ed1964e5f932df8ce3a02c72821e7e801f0d648；NodeInspectorBoundsMap.kt ab0dff47ab04ea956eede8d2ba9345177f577629；NodeInspectorTextFormatter.kt a6c7dbb92e20257fc41ad774ea6a4519a8d7b631；NodeCapturePresentationPort.kt dcea2c8aefabbd712435273a9262fcd51ec75f2d。原 manifest 与 S0 不变，R00 校验旧 pin、精确缺失与其它全部源码；新增 [D01-D2 检测](../../tools/architecture/test_pp_d01d2_legacy_inspector_retirement.py)。
- AccessibilityInspectorPipelineBoundaryTest 14aa980f91bd9478b45b95790593439bd27167aa → 8acfe58fc2d9d9f6f6d6e0958a794c8b4b0e8bbb；只迁移旧 Activity 两项展示测试，逆向可恢复原文件，剩余 Service/窗口/预算/触摸/隐私测试原文不变。现行浮动搜索同步计算，旧 Activity 的 160ms 独立 executor 契约不再适用；不宣称性能等价、不改动现行搜索，后续独立性能评估。现行悬浮可视化、归档、Service、缓存、监控及共享 core 工具均未修改。新 CI 待验，无本地 Gradle/真机结果。

## D01-D3 本轮证据

- 基线 880aed8170612c9947caeca18e94301c9c8c089f；[CI 46145903809](https://github.com/ttiaogou/FRDM/actions/runs/46145903809) completed/success。接续 App main 235 文件引用扫描，旧四广播无其他发送者；仅作用于已授权节点旧链路，不将词法扫描等同动态可达性全证明。
- S0 FreedomAccessibilityService 2ee39d722c21947e1a73305ec8559e1f0226cdc8 → 22d1c7743405d93be4f89013c927bc6f74ba5c0f，精确删除旧手动 receiver、两个旧高亮处理器、旧分支/注册/缓存引用及专属 imports/getter；原 manifest 不改、其余 75 个 S0 pin 不改。保留现行三个广播、统一事件入口、生命周期及手势校准。
- MonitorActions 7178c1ab450d2f907654ca99b18074380b85d4ce → 33ba225388dd5db5cfc82fcbec2cb8d056c27ce9；AppCompositionRoot 0aed30d8527e25c3ac9d732b194a1f9aaf145b6f → 2611f7d457dbff02c2c4aef116714b86dfa8c7ef；MomoSocialAdapter e92cb4a3348146fa055fd3aa2b6abda2dac80824 → 8af64ca8d467e4d1eea9e8b2a7cdd411b2cee95f；AccessibilityTreePreviewUseCase 0ae9544e71ac944c2090b643ea755ddfedfe6f27 → ea7326f8099a31a976ead6904155fe63f37fc3e7。旧缓存 2d636faa98ed11fdecae133692ab3b4ff720905e 完整退役；监控运行门禁、350ms 防抖、串行扫描及结构化摘要原行为保留；归档记录原文不改。
- 新增 [D01-D3 精确迁移检测](../../tools/architecture/test_pp_d01d3_legacy_node_cache_retirement.py)，八个修改的生产/单测源码可逆向恢复；历史缓存内容仅在测试证据中保留，继续串接 D01-B、D01-D2、R05-H、R08-F 旧逆向。原安全断言仍作用于现行链路或历史精确证据，不把旧单节点重新定位机制宣称为现行功能。完整新 CI 待验，无本地 Gradle/真机结果。

## D01-D4 本轮证据

- 8b51829fd256af52559bfba5c0549dc80a05c028 对应 CI 46147357411，五个 job 全部 success，233 项 Python 测试，D01-B/C/D1/D2/D3 16 项专项及 R00/R01 冻结门禁全部通过。Git Tree 937 个 tracked 文件，459 个 main 源码及文本资源（app 234、business 118、core 58、gesture 21、ocr-plugin-api 11、ocr-plugin 17）。已有门禁覆盖各自范围，不将全部 tracked 文件宣称为已逐个读取。
- 新增 [D01-D4 全仓引用及专项回归](../../tools/architecture/test_pp_d01d4_node_export_reference_regression.py)，基于 git ls-files 检查运行源码、构建配置、旧广播字面量/参数、旧组件测试 import；保留历史证据及合法负向断言。检查三范围唯一打包、回读再清理、源数据保护、节点职责、窗口变化及生命周期；输出共享候选引用，不禁止合理使用。新 CI 待验，无本地 Gradle 或真机结果。
- D01-013/014 新增候选：可视化失败分支保留当前快照的契约需决议；共享类型/工具引用待新门禁输出及语义核验。生产源码未改。D01-001～012 仍待真机，历史状态原样保留。

## D01-E 最终集成验收证据

- PP de167db5ca40c4b12dd12b541229b88434a52586 对应 [CI 46148339153](https://github.com/ttiaogou/FRDM/actions/runs/46148339153) completed/success，Architecture 140989188803、Unit 140989567134、Freedom APK 140989567094、OCR APK 140989567207、CodeQL 140989567126 全部成功。实际日志：237 Python tests（D01 专项 20 项），R00/R01 通过；新增扫描 runtime/config=476、test-source=279、tracked=938，通过其限定词法覆盖及负向检测。并非全仓动态调用穷尽。
- 与 D01-A 基线 285c3d123d533e26aa68f3d2fab5d5b968329504 比较，两棵完整 Git Tree 未截断，7 commits ahead/0 behind，32 个文件变化（新增7、删除5、修改20）；生产涉及12文件，新增97行、删除1684行、净减1587行，含 D01-C 新功能；不是前述仅清理阶段的累计净减数。原 R00/R01 manifest、AGENTS、android-build workflow 原 blob 不变；S0 唯一获授权 Service 迁移受精确 pin 及逆向保护。
- 三范围入口共享 MainActivity 唯一导出事务，SessionSampleArchiveManager 唯一打包/回读校验/保护性清理；GlobalNodeLayoutVisualizationUseCase 实时快照、自动 MonitorStore 结构摘要、MomoChatSampleNodeTreeStore 历史证据各自独立。D01-001～012 工程通过但 VERIFY_PENDING；D01-013 可视化失败仍保留快照待契约/设备复核；D01-014 NodeCaptureSource 仍供 NodeInspectorValidationReport 使用，planner 仅见定义/单测，独立审计；NodeTargetResolver/NodeTreeIndex 有有效生产引用，保留。
- CI APK 工件：[普通版](https://github.com/ttiaogou/FRDM/actions/runs/46148339153/artifacts/15264847619)、[精简版](https://github.com/ttiaogou/FRDM/actions/runs/46148339153/artifacts/15264986392)、[配套 OCR](https://github.com/ttiaogou/FRDM/actions/runs/46148339153/artifacts/15264877229)、[测试报告](https://github.com/ttiaogou/FRDM/actions/runs/46148339153/artifacts/15265175016)，复核时均未过期；构建日志签名配对验证通过。未实际下载/安装工件或执行本地 Gradle/adb；不得把 CI 签名门禁等同设备验签。

### D01-E 真机专项清单（全部 NOT_RUN）

使用同一 CI 的配套 APK、授权测试设备/账号及脱敏样本。先备份需要保留的数据：导出成功回读后会清理符合条件的源数据。记录 APK/系统/目标应用版本、设备/时间、runId、实际操作、脱敏 ZIP 清单及日志；不要上传原始会话正文。

| 编号 | 场景 | 预期 | 状态 |
|---|---|---|---|
| E01 | 普通版及配套 OCR 安装、授权、绑定；精简版单独复测 | 服务/悬浮窗、OCR 正常 | NOT_RUN |
| E02 | 主界面及悬浮采集与导出 | 三范围一致，综合默认，独立节点 ZIP 不再出现 | NOT_RUN |
| E03 | 实时节点边界、层级、多窗口、搜索与布局保存 | 只读当前目标，JSON 不含文本/描述；检查同步搜索响应 | NOT_RUN |
| E04 | 页面/目标切换、清除、中断/断连；无可见边界及浮层附加失败 | 正常生命周期清空旧快照；失败后层级留存行为记录供 D01-013 决议 | NOT_RUN |
| E05 | 动态浏览与停止 | 自动预览摘要、调度停止及业务隔离，无旧缓存入口 | NOT_RUN |
| E06 | 正常采集封存、完整采集归档 ZIP | 历史节点、样本、截图/OCR及关联诊断按实际采集存在，运行 ID 隔离 | NOT_RUN |
| E07 | 仅运行诊断 ZIP | 日志、已封存诊断和异常证据，不复制活动目录或停止任务 | NOT_RUN |
| E08 | 综合 ZIP（空样本、多样本、活动采集） | 已封存全量、关联历史兼容、证据去重；当前采集需明确停止并完成封存或仅导出已有封存 | NOT_RUN |
| E09 | SAF 取消、保存失败、回读失败 | 原始数据保留，失败提示明确 | NOT_RUN |
| E10 | 成功回读及清理 | 只清理校验且符合资格的已导出源；保留活动、变化、被引用数据及新日志，业务运行不受意外影响 | NOT_RUN |

真机状态需由实际设备证据更新；原 R09-F F01–F12 不被此专项替代。当前记录提交不自引用 SHA/CI，也不为记录其成功反复制造提交。

## D01-F 本轮证据

- 施工初始 R10-B fa6c3b76d23e237d4c79eb1d2ccfef8776f18b68，[CI 46153406059](https://github.com/ttiaogou/FRDM/actions/runs/46153406059) 五项全部 success。提交前 PP 前进 R11-A/B，最终基线 04d704ef6137465f23c46768fe1fb5d4274e850a，[CI 46155874225](https://github.com/ttiaogou/FRDM/actions/runs/46155874225) 初查运行中。完整 tree 重新核对并保留 R11 变更及历史证据。用户截图显示三个按钮；授权唯一综合入口。
- MainActivity 099ca52fb0d6dcf1ae9d394fa624725f5d233a3c → 775008a3cc80927a913e569aa438c8e038dbad59；LogRecordsDialog cc26e51c6a2fb3788359b189ca23f979e1371f4f → 468cbf7f53b5cd88fed715847b09392d25fbabae。仅删独立诊断/归档按钮、launchLogExport、showArchiveExportActions、showSessionSampleArchiveExportPicker、confirmSessionSampleExport（含专属对话框），移除旧 picker 默认回调并更新封存提示。综合导出仍明确 includeAllDiagnostics=true、最近展示日志及全郼�]-�G����ƭy�X��ܝ��X�ܙ[�];�#9��:+�y�k��#��k��ԗАU��T�8� �"���y�$y.�y..���9����+�H��ӻ�#:)�k��Q9..�c�. 9c�+��o���i��/��'��!�+�.%9�!���T�U�Q;�#9��9d#9.��b�K���c���.���(K��9��a�y�cy��yk��[��Y[�8� ��"yk��fay���e�9c.�b!�U��Q��T������Q��T��&��.�.c��'�k��al� e9�:-a9��y/�y� HRT��S���#9.#ya`z+�9.�yd#9��c��o.�(c9d"9nm�.#yd#9�iy��8� �c���'�k���Ը� y�*�f�����x� z"��ic�� z`k��(y���.#yc�8� ��H
���
���&�d#9�o�d#yo �n.9�����yg*9c��[��Y[�9��oey�+�+�{�#9.)za�y�"�n���%�/���yi,z-)yca���a�yaizh�9��a�H�[��W�]�Y[��K���ۘ;�#9� 9i&�. 9�(yd#9�����:"���z(iza���.�/&��#9.�yc��M�9.�K�L��P�9�.�h�9���g�� ���9���h㹦�9k�za��.#y�/�k�x� ��H
���J���&�g*9�9�"y��z b��*�+��+�y�k�.#z-��d�:/�y�&9�*�+��f.���y.)9.*��'�k��.&�b�ya���e�b!��+�a�yaiyc�+��U�QS��W��UW�P�T�SӘ;�&�c��a���e�� z` :`o�� y�$�kf9b�9/g9k�9aj9.#yb�8� �RH:/j:/�y/&9ab:a���*9��9i-9�#��k���[K�^X�Yۙ^;�#9am�.幥��.��.��.�y�/��.����SRUQЖW���P�T�;�&�f�9�i9�+:/k�.#y.��(j9�`9�"y.&�b�y⭹� y�.�b!��+�ga�m�)����� ��H
�������&��!�a�RH��ӋҔ�ӓ9���.�������y�,yc���[�[��Y[�ZQ^ܝ9.���'��#9nm�h��b�9��9���.��L�M�� z(��� y�iy.#���9��z)����9�:(c9�l8� y�'�k���ԋ��*�f��'�.�� !yf�, �o%y�*9c�a���e�/j:/�HY]x� ��f�`"z, ��*ܚ]T�[X�Y�[�9o�zhn�d$y��:/�:(c9��oeyi%��9�빨!���oez/��a��#9.#y/&�a�ya�ym�l ykf:/�:(c;�&�c����9d"�T9.#y`f���9�9.&�b�y�`�fd9��9�`�� �. 9.*��*�f��\�[�[YH9.#y�by.��m�j�:+�H�T:fa9.���&��!�+�.+y�#��k��iy��9.#�kf9`�9/cy�k�� ��H
��j�9�-�l`:fd
���&��.�l$y�'��.�.��m�yg.��k�� yk�9�m:-�9�`9�"y⭹� y�.�a���e��y�:)����� y�'�k����K��*�f�n�����. 9c���'�.�� !H؜�\��][ےY;�":"���y��9/&��!y�f��!�T�U�Q;�"x� T��ԑP�ՑT�H9�9g.�aj9�(y� y�ez#��d�9��9���i&��hy.��T9�9���b,9����-��+8� �."�/�: �yb��.#yc��.��%�+�K��H:`&�/����9��y..�m칮�z-��c��)�y�`�� �g 9�"H�H9k��fay�����9b%�a*�)����hn{�#9.#yo����9bcy�!�..�k�9ajT��� �������T��9i&��hy.���f�`"yf�od�i#y�.��H9b'yi��k�z+�yg���..�NLYYYLL��ؙLX���ٍ�XX�Y�LL�L�;�#9.�9.�9g���m�o��/��!��L��Y�̌�M����͍��L��L����L�L�8� ��蹧"H�T�9�'�doydj9�'�� yc�+�x� ya���e�d�9k�9a�.��� ym�g*:/�9�����9.�8� ��H9g*9�蹧"yk�9ab�+�y.+yb�9aiz/�:(c8� y���e�8� y.��b�yd�9o �n.9�9��9d"9�f�`"{�#:j�:+�y.��.��o%y�*9�!�d$y��9���.���#9.%9l ykf9��oeya�yk�z`$9ke�"��/�y� y. :!�8� �)����# �f�9..��f�`"y�(�o%y�'��$9fj;�#9��9����T9.��a�� y�'�k��i&��(y� yf��f-���z+�y�k�d�[���Y9�'��.�j�9�-�.�yo�y�.:j�8� ��+9��9.��H9.�yk�yn�X�[ۜ�9��9� y..�a�� ��H9�+9g,9k�9�m9f�od���:g,�[���Y��H9�jy�*�k���ܙ˚��ۋ���ӓؚ�X��];�#9��9h���b�+�y.$��*��ӈ9k���9d#��T�9k�9a�.#��'�doydj9�'�.$�hnH�:hnz`&�/��� ��9�(zj�9쯹�k��n�+�9��9n�acy�k����� y��9d�9n#;�#9�'�.��/�z-e�.#��蹧"y��z* 9/�y�fx� �������T��ԍH9k�9a�+�y�k�i#y�.��H9g����LY��LXٌX������NY��M�MLYNX���MNX8� ��*�f�.#��Ԉ9al� e9d#9���j�:+�y���e�9��al����d�9�'�.�� !y�ny�(x� �a���e�k�9a�/�y�fy��9.��.���n�g��� y.��.�Q8� z/�z.*�Q9d�9b�9/gQ;�#9�.�i,yke���y/�y�fy..��n�� ���9h��e&y�ny�(yc�b�9/g:.��.�yf�od��#9/�y�fyc���"yc��c�`!�d$zj�:+�x� ��H:"���x� y�*�f�d��Ԉ9d#9��:a��f�� y�h�i#yd#��9g.�� y��9b�9/gQ9�9b!��+�c���9����f�`"H�T9.�yo�yk�9�$8� �k�9�m�H9.�y�+9�(HX�[ۜ�9��9� y..�a��#[���Y9�'��.��*�/�:(c8� �������T��9�h�i#yd#�"���z+�y�k�b!��'�H9g������N�ĽYLM���M�XNML�L�X��ٌX͌�8� �m칧"z"���yo���i�.�yg*9c.zacy�蹧"y.��b�x� y��c��� y.���(yd�9o �n.9���e�9���#9nm�.)y�/9�f�.��d#9.��b�y�9�#��k��h�i#y��9� y����!�..���ԑP�ՑT�X8� ��h�i#ybcyd#��9��9d#9�����9d!9/�y�fy. 9.�{�#9�����y/o��*9c��+�y�k�k�za��d�9c��c�`!�d$zj�:+�x� ��H9.�yi!9�!�m칧"z"���yo���i�� �!�b�:)�c�y�h�i#yd#��*�f�.#��Ը� y."y��z+�y�k��9�'�.�� !y��d#9��9al� e9c�[���Y9�'��.�j�9�-�.�yo�yk�9�$8� �������T��9�*�f�f�, ��iy��9�.:j���H9g�����M��X�؎X��MYL�XM̘YL�M�NYL،�L�8� �k�9a�.�yal� e9d#9�ny�(x� yn��c����9��y.%9�ez#���$9b���9e+�. 9�*�f�f�, �� �`&z`"y�.�i,y�%�a�yi#y����#��k��!�+�8� �fa9.�����.��d#y.�z+�y�#�kf9g*9o%y�*;�&�g*:)��c!y�.:j�9bcy.#yh�9�#�fa9.��kf9g*8� ��H9��9h��`�9b!��Ԉ9i,z-)x� za�yi#y�*�f�c�/��b,9�*�f��9f�od�� �)�k��aiyc�����. Q8� y�h�i#yd#�!�b�:a��f�� y�'�k��fa9.���.:j�9d�9�'��.�j�9�-�.�y�*�k�9�$8� ��������P�H9.��b�z/���yi,z-)z+�y�l:f�9���":`�9b!�k����{�"B��H9g���L�M�MYM�����͙X�؎MY�ٍ��X�8� ��9�"z+⹥�H�Q��ܚ]\�9a�y.�y�#��k��[��X�[ے�^H9��9���+�9oey�"y�c:/���yi,z-)z+�y�l;�#9.�yd#9.��b�y�#��k���9� y�!y�!��&��.�l$yc��/�y.��b�z.��.�y�9.��.��.#y�+�b�8� ��蹧"yo �n.:)�c�x� y.&�b�y�h�i#x� y��c����b�b��e�9�yc�a��f�h�9��.#yc�8� ��H9h��b�9.�9���.��b�x� y��9al��$9b��c��'�k���h�i#y��9� yf�od��&�/�y�fy쯹�k�c��c�`!�d$yd�9a�����e�9�x� ����. 9��9i-؜�\��][ےY�[��Y[�Y8� yb!��n�jlyb�9k��fayc�+�yc�k�9�m:fṢ$:j�9�-�l&��*�k����{�&����H9o�zj�:+�{�#9�'��.��*�/�:(c8� �������L�9i#y�.:+�9oeB��H9bcy. 9��9��y�yke���{�"9/�y�fyc��c�.��k���#9.#y/g9..�od�bcy��ym�y��9�`��"{�&��H�]�Y]�YXY;�&��YNL�L��X�L�LMM��M��٘���L���H�]�Y]�Y�Y{�&�L�͎XM�̌�����؍X��XX٘�NLLB�H9m�j�9�-�m�y�"�g����&��YNL�L��X�L�LMM��M��٘���L���&��k�9�m�H���L��LM�J΋���]X����K�X[���Kє�K�X�[ۜ�ܝ[������L��LM�H��\]Y��X��\�H9od�bcy.��b�{�&����LLKL�H9�*9�-��'��.��h�d$zj�9�-��.9.ayf�od�/�y���H9od�bcy⭹� {�&�."y�nym�y�"��H9aj:`&�/���&��*9�-��k�+�9.)9.�y�h�n.9�'��.�(c9..��&��.9.ayf�od���9h���b�+�H�H9o�zj��H:j�:+�y�e��i{�&��蹧"y/�y��9aj:`�9/�y�f{�&�f�k���*9�-�j�9�-��9.&�b�y�����9.#��'�k��.��.��hn�n���&��'�k���[�[Yx� z-)��+8� zaczh�K����� y�鹢*��e��iyd�9nl�c�9c�zi�9��9d"9�b�+�{�&�쯹�k�c��c�`!�d$yd��H9f�c%��H9c�:-)��&�:hn{�&��URS�Q�� P�S�QUH�� S�S�x� SSRUUSӈx� QQ�T��Qx� P���Q8� U�T�Q�W�S�S����H9�.yb�:# �f�;�&�.�H�[�[YH9�b�+�yh��a��� y��9�鹢*��e��iy.#���y/g9�`���9d"9�b�+�x� T�K�KP�9쯹�k�/�y��8� y�*9�-�j�9�-�idyc⹬���!�+�9oe{�&��'�.����9� K��b�b���hmzgh��!��K�k�yaj:e�9�y.#yc��H9."�. :f-���{�&��.:j�9��9h��f�od�k�9�m�{�&��*��iy����(y��9al��.yb�:hn�`&�/��f�k��(c9..�f�od�c���9n�9�'��.�i#y�b��#9.#za�yoezh�9�'H9�+9�(yi#y�.9k��faz+��c����. 9aiyc��� Q�ܝ�\�\�� T\[[�x� TY�S؜�\��][ې��ܙ[�]ܸ� U\����ܙ[�]ܸ� UZS�\�][ۓ�ۙ\��\��ܙ[�]ܸ� T�[��\��[ې��ܙ[�]ܸ� P��\��][۔���9�9��9al���9� yc⹬���!�."z(j8� ���9�'�.�� c:-(�c�9��;�#9.#yb-� c:-(�(j;�&є��LK��9m��n�+�8� ��H9�+9g,9�dy��9��9��z)�����]X��#:a���*:/�9���f�k���YK���\\�H9��ym�{�&��+9g,ܘYH9.#��'��.��*�/�:(c;�#�H9⭹� y.�yk��faHX�[ۜ�9..�a�� �������L�9i#y�.:+�9oeB��H9bcy. 9��9��y�yke���y/�y�f{�&��H�]�Y]�YXY;�&��ؙYM�XYY�LYM��M�Y�M�ML�����B�H�]�Y]�Y�Y{�&���YX�L���M���M�NNY����Y�H9m�j�9�-�m�y�"�g����&��ؙYM�XYY�LYM��M�Y�M�ML�����{�&��k�9�m�H��MN�MJ΋���]X����K�X[���Kє�K�X�[ۜ�ܝ[�����MN�M
H��\]Y��X��\�H9od�bcy.��b�{�&���L�9a�����.#���ym�y����h�` ��*:# �f�9i#y�.�H9od�bcy⭹� {�&�)�:# ���9�!x� yc���!��yd�9�"y�b9��z* 9/�y�f{�&�od�bcy��9.��H9o�zj�;�&є��LH9�.�fj:e�9�y���.���*�k�9�$�H:j�:+�y�e��i{�&�쯹�k�/�y�fHQ�S��9c��c�bcy� 8� yk�9�m9��9�!��yc�c���H9��z* ;�&��9�"y�'�.�����.��� z)�9b&yb!��a�� y�b�+�y.#���9n�/�y��9.#yc��H9c�:-)��&�M:hn{�&��URS�Q�� P�S�QUHM�� S�S�8� SSRUUSӈx� QQ�T��Qx� P���Q8� U�T�Q�W�S�S���B�H9�.yb�:# �f�;�&�.�HQ�S��� y.&�b�y/�y��:)�:# �� T�ԌH9c��c�` ��*:+�9�#�� y����!�+�9oeyc��H9����h�쯹�k�/�y����&�.#y�.y�'�.����9� y�%�.&�b�y�b�+�B�H9."�. :f-���{�&��.:j�9od�bcy��9.�9k�9�m�{�&�k�ya�������9��:-'���z`$:hnz(iz-���by.��(c9..�+�y�k�d#�/�y����#9.#zfcy/c�j�:+�z �yb�H:/�9���M�LX��M�Y����YL،Y����L�ؙYX�9k�9�m�H��NM���9�$9b��� ��9�"y�'�.��� R��[�9f�od�� yc��i���!yceyc⹢b�b��� yk�yaj:`.�/�y�*�/빥.x� ��+9g,9�dy��9��9��z)�����]X��#9�*��+9g,ܘYH9�%�+��i!�j�:+�{�&����H9o�zj�8� �������L9i#y�.:+�9oeB��H9."�. :/k�M����؍XXM��M���NLM���X���LMٙYYY��H�����̍�M9�\��]X�\�H�]H9m�`&�/���#�Ԉ�؈:`&�/���&�[�]\��[��\ܝ�9i,z-)y.��\��]X�\�P��[�\�U\���T�[��P\��]X�\�Q�]P�Y�ܙP[���Y�Z[;�#9����h�b&y.�y��yc��cey.*��YY��#9�9/빫h�..�/�z-e�f�d"9nm�)�y�`�aj:`�:j�:+�H�ظ� �-)��+9�(9l!9�"yk��fay��ydb��n�d#y/빫h�� ��H9c��c�쯹�k���9k�y��y��y/�y�fy/a�.#yc�.#��h�n.9c�y�;�&�.#yb(:fi9�'�.����'�k��.&�b�yf�od��#9.#y��9�.z/�:(c:`.�/�x� �od�bcy��9.�9k�9�m�K�T�9.#�+��i!�j�9�-�l&�o�yk��fay�.:j�8� �����RH:/�:(c:)๭b�.#�o �n.:+�y�k�������."y�nze�y��j�9�-�8�%���LLKL�B��H9od�bczj�9�-�g����&�X[���Kє�X���NMN�ٌ�Y����NLMY��Y�MX�X�M8� ��H9."y�ny�.9o����ym�ym�k�9�$;�&�)๭b�."�."����.#�+�y�k�a`��l9�k�� yo �n.9�o�d#K�b!��n��[��Y[�9�'�doydj9�'��-a9��:+�za��� y���. RH9k�9a�cc�+��� ��H9e+�. 9�*9�-�k�9a�d�-��..������X�[ۑ^ܝX�[ۜ�
X8����Y�[��\��[۔�[\Q^ܝ

X8����\��[۔�[\P\��]�SX[�Y�\��ܙX]Q^ܝ�[�J
X;�&�/�:(c9l ykf9�'��$ZW�]�Y[��X9��[�[��Y[�ZQ^ܝ9.#y��9�$9�+9.�9.*��*9�-�k�9a�yc��� ��H�H:+�y�k��&���YY�H�H����MM�M��J΋���]X����K�X[���Kє�K�X�[ۜ�ܝ[������MM�M��H�X��\���&���\��H����MM�MLJ΋���]X����K�X[���Kє�K�X�[ۜ�ܝ[������MM�ML
H�X��\���&�������-a9��8� yaj9�(yge�cey�b�� P��TS8� Q��YY�HX�Y����[��[ۛK��ԈT�9c��o�d#y��9��yaj:`��X��\��� ��H9�'��.�+�y�k��&��*9�-���9/���9� 9��9��9n��T9m침.:j�XYۛ��X����[�Y��ZW�]�Y[��X;�#9cc�+��..���W�RW�S��QS��U�QS��X���&�M�9�hH[��Y[�9�(�o%yaj:`�9�"y�"y�b:-��o�;�#X[�Y�\�9d�9n#�i)�l#�aj:`�9c.zac{�#�M9�hy.��.��d��9.�z"���y�$za��f��#:"���y�$K��*�f��od��h�a�yaiyi,z-)yga�..�8� ��H9od�bcy���+���&���ym�y����h�k��.by�RH:/�:(c:)๭b�.#�o �n.:+�y�k�."y�ny�.9o���빨!�c���h�o#�j�9�-�k�9�$8� �c��c�K��9.+y�:f-���y�)��'9o�zj�8�'y���ke�/�y�fy..�c��c�+�9oe{�#9�+:"��..�od�bcze�y��⭹� {�&�.#yal�e�yam�.�.&�b�y.$�hny�%��KQ�9��9���+��i!��!ycex� ��H:+���+�y�k��&��."y�nzj�9�-���ydb�J��KTPRKSД�U�QKP�U�PP��TS��K�Y
x� �������L9.&�b�z �yb��/�y��9i#yk�y��9��y�{�"���LLKL�{�"B��H�]�Y]�YXY;�&�N�XLM�XLML����X���N�LN͙�����H�]�Y]�Y�Y{�&�L̘ML�����M��M�L���NMٌM؂�H9�*9�-��k�+�9�9�빨!��&�/�y��9.&�b�z/�:(c: �yb�� #:gg�.��� yk���;�&��h�n.9�izj�8� y�h�i#yd�9��y��y/�y� y�h��k��#9a`z+�9�by.��k���9�%:/���#9�'�k��.&�b�z` 9c%�f.���y.�9.�8� ��H9k�z+�y���+��c�d#���y.��hnz)�H�� y��yk�z+�yc�:-)�JUQUԑQ�T�T��Y
H9���L9.&�b�z �yb��/�y��9i#yk�{�&�i#y�*���LK���#9��9h����PUQL{�g��� �..�)�yc��c�a�����` 9ah�n.9c�y�;�#9.&�b�y�����:e�9�yc�..�T�:j�:+�y/�z-e�m칣�yai{�&��*��m�l/yam�/fy�����9��9��yc��'�k��.&�b�z)����� ��H:j�:+�{�&���9� yk�9a����LMM��X��\���&ќ�YY�H�H���LMM�9��z+蹥�[����ܙ\��� ���9�+9g,�X���]�ܘYH9�%��'��.�i#y�b�� ��H9�+9�(y.�y��9��9.)9.�y����!�+�9oe{�#9��9�'�.��� y�b�+�x� z)�:# �� P�H9�%� c:-(�c�9��;�&�."�. 9�iy�"y�*9�-���9�`�k�z+�y�'�k��.&�b�yf�od��"y�b9�)��#9.#y��9h��a������ yk�y�nyl`��%�a�yi#yc�:-)�� ������9�+9. 9�n{�&� b�i*y��yk��.#�.&�b�yk�:"*�/���y�)��"���LLKL�{�"B��H�]�Y]�YXY;�&�X�����MYX�����NX�Y��LMNYLٍ͌LX�����H�]�Y]�Y�Y{�&�Y�͘�N��Y��NY�Y�M�MYX�M��M��H9.��b�{�&�/�i#HԑQUP�S�L{�&�b'yi����yk���*�l,y���:/���(z+鹠�y.#z)����m��k�+�9k�:"*��iy��;�#9c�+��/�y�fy�iy��9.%:` 9ony���k��/c{�&���9��yk���9c.�g��b-���9f�b,9�9�"yaj:a��)�k��� ���:l�9o���i������z-l9c����9���.��.�K��!�h����c�������URSԑPQH9.#�lc�neyi%�e�9�x� ��H9�'�.��c�9��9.�HZT�\S؜�\��][۔�[�[Y{�&�c��.&�b�y⭹� H�ۙ\�� zhmzgh��!��x� y�b�b��� yc�z` x� zaczh�x� y� y.ayc%�.#��h�i#y�'�fd9.#yc�8� ���9h���h�-'�d$y��9d"9�b�+�ynm�al� e9�:(c9�����:+�y�k��&���9��9c�:-)�d�9�+9��9��y�{�#9��9��9h���%�b(:fi9���.��� ��H:j�:+�{�&�gfy� ym�o �i#y�.;�&���9�+9g,ܘYK�k�9�m�X���];�#�H9o�yk��fay�����;�#:+��i!�i#y�b���ԕS�� ��*���z-��o�zg 9f�od�c�+��i!�j�:+�ybcy.#yk����T�9�h�o#�j�9�-�� ��H:`e��f{�&�-�9.��b�y�h�i#y�!�+�f�9��.#�o �n.:+�y�k�h�9���e�y���"9d#���y.)9�n{�"{�&���9m�+�y�#�c����9��yb(:fi9�9���.��� x� �+�)�HUQUԑQ�T�T��YԑQUP�S�Lx� ������9�+9.�9�n{�&�-�9.��b�y�h�i#y."�."����f�9���"���LLKL�{�"B��H�]�Y]�YXY;�&�L�ؙM�Y�M��ٌ�NLL�Y�L�XM���MY��H�]�Y]�Y�Y{�&��̘�NLL�Y��M͘��X͘�XX�NY�M���H9�+9. 9�nyc���H��LL�L��[��[Y;�&�� 9��9g�����YY�H�H���LM�L�9.�9.*��؈�X��\���#9.�zg 9�+9. 9�nz+��i!�i#y�b�� ��H�P�RT��USӋL{�&�m�j�:+�y�$9b���h�i#yal�e�yd#�` 9onyb!�c�yfj�⭹� y�.�.��.�{�&���9��9�.��9����/�o#�.��.������{�#9�"yod�bcH\��ܝ[���X���[�9al� e:a�z+�{�#9�����z b�n��/��f�, �f�9��� �/�y�fyl&��*�k�9�$9�:-�9.��b�y� �-m���9��y�yc�X[�Y�\�[�{�&�.#y�.y�b�b��� zhmzgh��!��x� zaczh�x� y� y.ayc%��%��h�i#yc๥l8� ��H9��9h��."zhnyk��fay��9.�ܝ[�[YH9f�od�nm���aiy�9�"y.&�b�y�����:e�9�{�&��'�.��c�9���X�ݙ\�Q]�[�\�]�\�� PZT�\S؜�\��][۔�[�[Yx� �gfy� ym�o �i#y�.;�#9k�9�m�H9o�zj�;�&��+9g,ܘYH9�*��i�(c8� z+��i!���ԕS�� ��H9�+9."y�nyo �n.:+�y�k�h�9��c⹠h�i#yal� e9c�i!9�!��&�.#yal�e�y�'�k��+��i!�j�9�-��.�c��� �+�)�HUQUԑQ�T�T��Y�P�RT��USӋLx� ���H9�+9.�9�nH�H9��y��yg����&�XLX�MM�L�N�X��Y����XM�YXM���X;�"�YHL�Y��NM�M�Y�NYNMَ͘XX��ؙ���L��;�"{�&����LLL��H9�����MNK�M�;�#9e+�. 9i,z-)y..��X��\Y:.��.�z-b�`/:(j:/��o#�c.zacx� �.�y�by.��, ��m�X�ݙ\�Q]�[�\�]�\�9�9��yc��d#�-b�`/9.#�k�9�$9�!y�!�hn�n���#9/�y� y�+9.�9�ny�'�doydj9�'�� y���.��.������y.#���9��y�y/�y��;�&�.#y/빥.y��9�b�� y�b�+�y�%��x� ���9� yk�9a����LLL����X��\���&����H9o�zj�;�#:+��i!���ԕS�� ������9�+9."y�n{�&�o �n.9c�+�y.#��h�i#y�����:e�y���"���LLKL�{�"B��H�]�Y]�YXY;�&�L��M��LL��؎�LX�L�NXXL�ٙML�YB�H�]�Y]�Y�Y{�&��MXXM���L���Lٍ���Y��YL��M̘��HД�P���T�KLK���&�쯹�k��h�n.:a�9�"��yb!��n�� y��:e+�db�+i�aczh�zf�9��� y쯹�k���9� z+�y�k�k�9a�al� e9c�/���yi,z-)yb!��n��&�/�y�fy�9�"yk�za��."�fd8� y.��b�y�h�i#y.#�e+�. 9k�9a�yc��� ��H9�+9.�9�ny/�i#H�H���͍M�H9b'y��y������cey�b�ќ�YY�HT���ԈT��X��\���#��TS[����ܙ\���&�.#y��9bcy�!�k�9�m�H9�$9b��� ��+9."y�ny��9h���hnyk��fayf�od��#9��aiyc��.&�b�y�����9�(9l!;�&�gfy� ym�o �i#y�.;�#9k�9�m�H9o�zj�;�#:+��i!���ԕS�� ��H9c��c!HMH9.*��*��k�+�[��Y[�9.#y�by.��MH9�(y.&�b�yi,z-)x� ���9쯹�k�+�y�k�.#y�'9�b��#9.�ykf9g*9�"zfd:h�9��� y�*�al� e9c��c칥�yo��c��'��.�i#y�b��.�c��� �+�)�HUQUԑQ�T�T��YД�P���T�KLK��� ���H9�+9."y�nH�H9��y��{�&��]�Y]�YXYX����LY�L�YX���M��ٙNNLMX�NLL;�#�]�Y]�Y�YH����̌YM��YMM�LٍML��MNY�NM��;�&������NH9cey�b�.):hnyi,z-){�#9�"HД�P���T�KLK��9/빫h�쯹�k��h�n.9.��.��b)9k��hn�n��c�(iyl ykf9�b�+�H�^\�{�&�.#y/빥.y.&�b�x� yk�za��� y�h�i#yal� e8� y�'�.��k�9a�e�9�x� P�H9�%���z* 8� ����H9o�zj�;�#9�+9g,ܘYK�+��i!���ԕS�� ������9aj9.&�b�zd�f�.+y��ym�y�+9. 9�n{�&��h�d$z+�b*�.#�+��c�a�aize�y��H�]�Y]�YXY�ML�����Y��M���YNM�NNNLY�̌��X�X�H�]�Y]�Y�YN�L��M�XY�̍̍���ٍ���MY�X���M�XLX�H9g���k�9�m�H��L̎L��X��\���&�# �f��SLK������#9/o��*9c���"H�\��Y�Y\�� X�]��Y��^:+�y�#�� \�[�[Yx� \�XY��ܙ[�]ܸ� y�h�i#z, �n��.#���yo��aiyc��� ���9h��f��hnz!,y�c��������"y�b9n��b%����z b����do9��9d"9f�od��#9��aiyc�������9�(9l!;�&�.#yc�9���ۙ\��#9.#y��9h���%�b(:fi9���.���#9.#y�.y�b�b��� y�!��x� yc�z` x� zaczh�x� P�H9�%���z* 8� ��H9�+9g,9k�9�mܘYH9�*��i�(c;�#�H9d�:+��i!�o�zj�;�&�ab9�k�+�9�h�d$y�h�����j��/d�/�y��8� y�*��k�+�:(c9����x� y�����9c�9c%�d#��h�i#H�Ԉ9.#�#by�/�� y�*�.���'�&f�`a�aczh�y�%�/�9f�� ��SL��K���8� Q�SLH9d#���y��9���i!9�!�� ������9aj9.&�b�zd�f�.+y��ym�y�+9.�9�n{�&��Թ�h�i#y��y��x� y.��b�y�'�doydj9�'�.#�o ��iyf�, �f�9��H�]�Y]�YXY����M�LLN�Y�X�YMML�NMXٙYL��M�Y���]�Y]�Y�YN���Y�NL�NL��YLLX�̍�M�LY�X��\�[[�H��YY�H�H��M��LM��X��\��� ��H:# �f��SL��K��� ��Ԉ[Y[�]:/繣�zf�9��.�yg*9e+�. �[��[���[�X��9�i�(c;�&��*9�-�`g9�h��-�l/�/���"����*�a���h�i#H[�H9nm�+�9oeHS�T��TQ;�&����, �n��f�, ��9aly.��c�y��9�!y�!�c���\�]�.���(K�, �n��.�9�c9�g�� ��H9/빥.y�蹧"y.&�b�K�[���Y9���.��� ym칧"H��[�9f�od����.��c�.)9.�y����!�+�9oex� ���9��9���.��� y��9b(:fi8� y��9������ۙ\�� y��9�!��K��b�b������e�9c๥l�k�yaj9��z* 9��9�.x� �)๭b�����*9c�����. :+⹥�x� ��H9�+9g,[���YܘYH9.#��'��.���ԕS��&�k�9�m�K�T�9.�yc�.�9�(H�]Y��9.�yk��faz/�:(c9�����9..�a��#9�*�j�:+�y.#yo��al�e�H�SL��K��� ��+9."y�nH�SL�H9��9���/�y�fx� �������SLL9�+9. 9�.�c���&�d"9��y�(yg����9c�z` y��9� yk�9�m9.�9��B��H9.��n�����9�`�b!��+�X[���Kє�X�;�&ܙ]�Y]�YXYX�X��X�MX��̍X���MX���L�Mؙ���NXL�;�#�]�Y]�Y�YH����L�L�Y��XM��X��XٌMYM����؎X8� ��H:f!z+��Q�S�˛Y8� p��8� L�����K�L8� z c:-(�(j8� y.&�b�y/�y��:)�:# �.#�m�j�9�-��'��.�idy� ��.yf�;�&�d"9��H�RU��ӓ�ԑTH9.�y..���z b�/�ykf9��9� {�#9�*�������do9d"9��y��9c�z` y.��k��.�9��y�9�"y.&�b�H�[�[Yx� ��H9�+9�(yc깥.z#by�/�cc�, �fj9�9���. 9��9� y.���'�� y�9�"H�[�[YH9�9d#9. 9.��b�Kݚ\�]���c������o ��iy��y�-�.#�c�+��)�k��e):a��� X��\��][ۈ9��y��� y�蹧"H��[�9f�od��b�+�y.#�.)9.�yc�:-)��&�.#y�.yc�9���do9�9� 9��9k�yaj:/�9f繭�:-.z !{�"�SLL�9�fyd#���{�"x� ��H9��9��9h���b(:fi9���.���&���9��9⭹� H�ۙ\��&�)๭b�i#y�*9c����yo��aiyc���#9.#za��fṭ�9�k��h����� ��K��b�+�y.#�+��i!����+��o�zhn�/�yk��fay�i�(c9��9��;�#9�'��.���ԕS��&��*�`&�/��bcy.#y�!����Q8� �����9�+9. 9�n{�&�aj9.���b�+�y.#��H9k�z+�{�"���LLKL�;�"B��H9.��n�����9�`�b!��+��&�X[���Kє�X�;�&�k�z+�yg���LXX�����L�����L��LMY��YNML�XN�X;�&��+9g,9m�y/g9c.�b'yi��nl�a�8� ��H9�+9�nyc�+��k�z+�y�b�+�y���.��� y.&�b�y�����9�(9l!8� y�'�k��, ��*:d�� P�H9/�z-e�d�9."y.�y�*9�-���9/���9�h�n.:/�:(c9od��h��&�.#y/빥.y�'�.��.��� x� y�b�+�yk���8� y�b�b��� y����x� yk�yaj9��z* 8� zhmzgh��!��y�%��H9m�y/g9�`x� ��H9��9�y�����;�&�͍H9.*�c������b�+�K������9���.���&̎L�9.*�ܘ��\�9���.���&���9.*�]ۈ9�����9�b�+�y���.���&�K��9.*���[�\�9��y��{�&�M�H9.*�]ۈ[�]\�9��y��x� ��H�\�[�\����\X�[]W�]�Y[��K���ۘ9od�bcy..�L�9.*��\X�[]x� LLH9.*��X�H�Z]x� L�9.*�X��\Y�\�{�&��\�Y�W؝\�[�\��ܙ\�[˜X: �zj�:+�y��ydb��i�(c�i,z-)K�-��/���#9/a�.#z �z+�y�#�-�9�b�+�y�9.&�b�yf�9��:hn�n���%��'�k�����b,9���e�y��� ��H9�+9g,:j�:+�{�&�]ۈ9�����9�b�+�HM�H:hnz`&�/���"9�K�NL�9���"{�&�/�y�c9��9��z`&�/��nm���ydb�LH9.*�Y�\�ܞ{�&�ܘYx� R��[��[���Y9cey�b�� PT�9d�9�'��.��+9�nH��ԕS�;�#9c��f�9�+��+9g,9��ܘYK�ܘYHܘ\\��#9�'��.�.#yg*9�+9g,9��h��� ��H:/�9���g��������;�&���YY�H�H���LM���9d���\��H���LM��9ga��X��\���&�.#y�+��+9�ny��9.�9.���'��9�����8� ��H9���+���&�."�. 9�ny.�y��z b�� y�-�b,9���do8� y�c�)�9."y�hze�y��n����e+�. 9..��b�+�yaiyc���&�.��.�K��ԋ�f�i#K�j��/d���鹢*���h�i#y/g9..�e�y��g.��k��%�aly.��k�yaj:/�y�c9i!9�!�� �����b�+�yab9i!�.�zf�9��d�9od�lg�k�z+�{�#9�*������9�`�.#yb(:fi9�%�a�yn�� ��H:+��Ṣ�ydb��&�ЕT�S�T��T�QԑT��SӋUT�PUQUL���LL��YJ�T�S�T��T�QԑT��SӋUT�PUQUL���LL��Y
x� ������9�+9.�9�n{�&��'��.�n�:a�ze�y����9�9.#�����b�+�zf�9���"���LLKL�;�"B��H9.��n�����9�`�b!��+��&�X[���Kє�X�;�&���ym�yg���MML�L�Y�M�YM���Y�Y��L�Y����ؘ;�&�m�y/g9c.�b'yi��nl�a�8� ��H9�+9�nyc�n�����'��.�n�:a�z(c9..�idyd�9�b�+�yod�lg�c�:-)��#9.#y�.y�'�.��.��� x� y�b�+�yk���8� P�x� y�b�b��� y����x� yk�yaj9��z* 8� zhmzgh��!��y�%�n�:+�:acy�k�� ��H9."y�hye+�. 9..�e�y��m��n�+�;�&��T�U�UX9��z b�+��c帡��i!9�!���������9�k�+�8���+�y�l8���/�9f縡�������{�&��QԑQUS���9��z b�.�9��x������do9i!9�!����+�y�l8���/�9f繢��do8���/�9f���z b���������{�&��P�����X9k�z,hz+��c帡��+鹠�K�b�9� x���/�9f��k�+�8����.9�!���:/����������K��h�i#x� ��H9."y.�y�*9�-��'��.�od��h�m칣"H�KL�M�9��yk��..�n�:a�z(c9..��iy��;�&�.#yf�k�����e�9�,�� ygd9�!�� y��c��c��� z"���z-��o�8� z"���y�l:a��� y�h�����%��(yg��/��a��#9.#y���od��h�a��aaH[���Y9���b,9���!�b�9f繥/�� ��H9����b�+�za���*�]9g���i!�.�yd�9��9��9od�lg�f�9���&�/�y�fy���.��� y/�y�fy�h�n.9c�y�8� y/�y�fy��z* ;�&�c.�b!�..�e�y��� yaly.��k�yaj8� yo��`'���9.��� yc��c��a�yi#zf�9��`&z`"{�#9.#yg*9�+9�nyb(:fi8� y���b�8� z-��/���%�fcy���b�+�x� ��H9od�bcH�\�[�\����\X�[]W�]�Y[��K���ۘ9d�9�����:j�:+�yfj9�i�(c:+�y.by�*��.{�&�."�. :f-���ya�y�k�k�����.*���y��y�9e+�. �ۙ\��#9nm�(iyaay�,�k��a�9�"��yc�f�9��9�����:e�9�x� ��H:+���c�:-)��&�ЕT�S�T��Q��S�P���T�T�L���LL��YJ�T�S�T��Q��S�P���T�T�L���LL��Y
x� ��q�,1# PP 真机黄金闭环与旧测试隔离台账（第二批）

- 仓库：`ttiaogou/FRDM`
- 分支：`PP`
- 施工基线：`5454508c90b1f979e42287edfafca2d1ffcdf43b`
- 日期：2026-11-30
- 范围：从三份用户提供的真机正常运行归档提炼业务闭环，建立唯一主测试入口的归属和旧测试隔离台账
- 本批不改生产代码、现有测试实现、CI 工作流、手势、算法、安全断言、页面指纹或默认配置

## 1. 需求理解与施工边界

本批保护的是业务运行能力：目标被正确读取、处理完成、结果被确认、计数正确、返回正确位置并继续后续任务。保护对象不包括源码文件、类名、方法体、调用次数、节点路径、坐标、时间戳或历史实现方式。

本批只建立黄金契约和隔离台账，不重建三条主闭环测试，不删除旧文件，不把现有测试从正常发现路径移走，也不把三份真机事件逐条硬编码为脆弱断言。当前 Git 基线即为旧测试的可恢复备份参照。

## 2. 三条黄金闭环

### G-PRIVATE：私聊用户连续处理闭环

唯一主入口应证明以下业务结果和顺序：

1. 从私聊列表读取可处理目标，并尊重未读边界与列表耗尽事实；
2. 进入正确会话，重新确认页面、窗口、身份和当前目标；
3. 读取消息，合并文字、媒体/OCR 和既有上下文；
4. 生成并提交回复，确认发送结果或确认合法的无发送终态；
5. 只有唯一消息收据成立时才计数，不以手势完成、草稿存在或未知状态计数；
6. 安全返回私聊列表，推进当前目标并继续下一个用户；
7. 临时页面、OCR、回调或窗口失败保持任务可恢复，不把暂态失败永久写入业务失败缓存。

黄金结果不是“某个方法被调用”，而是：`读取 → 处理 → 结果确认 → 唯一收据/合法终态 → 计数规则 → 返回 → 继续`。

### G-GREETINGS：收到招呼交替闭环

唯一主入口应证明以下业务结果和交接顺序：

1. 私聊阶段完成后，按任务交接进入收到招呼入口；
2. 读取招呼卡片和目标，进入正确详情并确认身份；
3. 完成回复、发送确认或合法无发送终态；
4. 只有对应结果成立才推进收到招呼计数；
5. 返回收到招呼列表并确认当前目标已经处理；
6. 收到招呼阶段完成后返回私聊任务，而不是停在招呼卡片或重新进入已完成卡片；
7. 私聊与收到招呼交替时，两个任务的检查点、身份、回调和计数不串线。

黄金结果是：`私聊交接 → 招呼读取/确认 → 处理结果确认 → 计数 → 返回招呼列表 → 返回私聊 → 继续`。

### G-BROWSE：浏览对象连续处理闭环

唯一主入口应证明以下业务结果和恢复能力：

1. 读取当前浏览对象并确认对象归属；
2. 进入详情/动态，完成对象要求的读取或图片翻页；
3. 对暂态窗口、页面和返回状态进行原有安全确认；
4. 返回浏览列表并确认返回，而不是把详情页当作列表完成；
5. 推进对象游标并继续下一个对象；
6. 暂态失败可恢复，不能错误地把局部视口或一次未知状态当作全局耗尽。

黄金结果是：`对象读取 → 详情/动态处理 → 返回确认 → 游标推进 → 继续/恢复`。

## 3. 真机黄金证据映射

三份归档只作为业务语义来源；它们不进入仓库，不固定坐标、窗口号、节点路径、时间戳、消息正文、节点数量或模型输出文本。

| 归档 | SHA-256 | 可提炼的黄金行为证据 | 限制 |
| --- | --- | --- | --- |
| `回复，图片发送和消息拦截正常.zip` | `b09c5a59b6ddce5aac248d36386691025cb34a3a37c00ba5903fcd50242672a6` | 私聊图片发送确认、返回原会话、消息拦截子事务继续；3 个 session lists、1 个 chat batch、7 个唯一消息指纹、195 条事件、24 次节点树采集；写入/归档/截图失败为 0 | 证明正常运行来源，不构成可独立重放的 Android 端到端测试 |
| `正常完成任务交替。.zip` | `b80716592588e5b9c43f858f544f7245528fb3490c09acceded378e4234d196e` | 私聊与收到招呼交替、目标处理后返回并继续；5 个 session lists、7 个 chat batches、13 个唯一消息指纹、15 次消息观察、661 条事件、60 次节点树采集、9 次招呼页面采样；写入/归档/截图失败为 0 | 运行日志中存在技术层重检和异步事件，不能把每条事件都视为业务步骤 |
| `消息拦截正常(1).zip` | `606b9a92279c49328c86d2752ae04ca7bd11334f6aa3db62939acd9fd0ab420f` | 私聊消息拦截完成、设置变更后回到原聊天并继续观察；3 个 session lists、1 个 chat batch、5 个唯一消息指纹、155 条事件、17 次节点树采集；写入/归档/截图失败为 0 | 重点是拦截作为私聊闭环内部场景，不建立第四条顶层业务闭环 |

真机黄金证据的使用规则：测试只断言稳定业务里程碑及其因果关系；节点树、截图和结构日志用于失败诊断及证据关联，不作为源码冻结或正常路径的精确快照门禁。

## 4. 唯一主测试入口与支持测试归属

以下是现有测试的维护归属，不是本批重命名或移动授权。后续新测试必须先归入一个主闭环；无法归入闭环的测试只能归入共享安全或快速组件层，不能新建第四个业务入口。

| 归属 | 现有代表性入口 | 允许保护的内容 |
| --- | --- | --- |
| G-PRIVATE 主入口候选 | `business/src/test/kotlin/com/freedom/features/aireply/AiReplyObservationRuntimeTest.kt`、`PrivateMessagesTraversalTaskExecutorTest.kt`、`PrivateMessagesCheckpointRecoveryTest.kt`、`PrivateMessagesUnreadBoundaryCoverageTest.kt`、`R02PrivateReturnTraceTest.kt` | 私聊读取、身份、回复/媒体子场景、收据、计数、返回、续接和暂态恢复的组合结果 |
| G-GREETINGS 主入口候选 | `AiReplyObservationRuntimeTest.kt`、`ReceivedGreetingsTaskExecutorTest.kt`、`ReceivedGreetingsCheckpointVerificationTest.kt`、`ReceivedGreetingsSendReturnJournalTest.kt`、`app/src/test/java/com/freedom/adapters/social/momo/R02GreetingsTraceTest.kt` | 招呼入口、目标处理、发送/合法无发送终态、计数、返回、私聊交接和跨任务隔离 |
| G-BROWSE 主入口候选 | `AccountBrowseStateMachineTest.kt`、`AccountBrowseManualRecoveryTest.kt`、`FeedReturnVerificationPolicyTest.kt`、`ImagePagingProgressTest.kt`、`R02ImagePagingTraceTest.kt` | 浏览对象、详情/动态、图片翻页、返回、游标继续和暂态恢复 |
| 共享安全测试 | `R02PageRoutingTraceTest.kt`、`R02OwnershipTraceTest.kt`、`R02GestureDispatchTraceTest.kt`、窗口/租约/页面归属/危险写拒绝测试 | 所有闭环共同依赖的页面、窗口、写授权、手势结果和安全拒绝；不拥有业务完成结论 |
| 快速组件测试 | 身份、OCR、Draft、Media Ledger、导航策略、检查点存储、诊断导出等单元测试 | 局部规则的快速反馈；不得单独宣称私聊、招呼或浏览业务完成 |
| 历史/重复隔离候选 | `tools/architecture/test_pp_r*.py`、`test_pp_d*.py`、`test_pp_l*.py`、`test_pp_m*.py` 及冻结/迁移命名的历史方法 | 仅保留为审计候选和 Git 可恢复记录；逐项证明前不得删除、跳过或改变断言 |

“主入口候选”表示下一阶段需要通过测试内容和结果映射最终确定的唯一 owner，不表示当前已有一条完整端到端自动回放。当前 `business_capability_evidence.json` 仍是 13 个 capability 的旧结构，本批不改其执行语义。

## 5. 旧测试隔离方案

本批采用维护归属隔离，不采用物理删除或从 CI 正常发现中排除：

1. 备份基线：`5454508c90b1f979e42287edfafca2d1ffcdf43b`，工作区初始干净，全部旧文件可从该 Git 提交恢复；
2. 入口隔离：每个新增或强化的业务行为只能登记到 G-PRIVATE、G-GREETINGS、G-BROWSE 之一；
3. 支持隔离：共享安全和快速组件测试保留，但不再作为顶层业务完成证明；
4. 历史隔离：历史迁移/冻结/重复候选保留原文件和正常断言，暂不参与主闭环维护台账；
5. 任何后续删除、合并、降级或改变发现规则，都必须有引用审计、等价/更强保护证明和单独授权；
6. 隔离完成的判定不是“测试数量减少”，而是同一业务结果只有一个维护入口，新增缺陷优先补入该入口的场景矩阵。

因此，本批没有删除文件、没有移动测试、没有跳过测试、没有放宽断言，也没有改变 CI 的测试发现范围。这样可以先停止膨胀，同时不牺牲现有保护；真正的测试瘦身留到有证据的后续批次。

## 6. 施工完成判定与后续阶段

本批完成条件：

- 三条黄金闭环及其业务完成结果已登记；
- 三份真机归档已绑定到稳定业务语义，未把偶然技术细节写成门禁；
- 现有测试有主入口候选、共享安全、快速组件和历史隔离归属；
- 旧测试拥有可恢复 Git 基线，且未从正常发现路径移除；
- 本批没有生产行为或测试执行行为变化。

下一阶段才进行逐个测试方法的最终 owner 映射，并从每条闭环中挑选或补齐一个少量组合入口；同时把 `verify_business_results.py` 的结果门禁扩展为闭环里程碑/因果校验。该阶段需要实际运行验证，不能由本台账直接宣称完成。

