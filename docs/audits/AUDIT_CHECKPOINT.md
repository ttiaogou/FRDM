# AUDIT_CHECKPOINT — PP 当前治理检查点

## 已验收基线

- 仓库 `ttiaogou/FRDM`；仅授权 `PP-DEV`。本批施工前 HEAD `4d7c339276838e246f1551f8479ebf5c6d218ffe`、tree `9016d930954528945697f2a2ccc7a043df17eee3`；历史只读来源 `19ab9864023fe459537868f44668da3e59ae2f8e`。
- [CI 46899868157](https://github.com/ttiaogou/FRDM/actions/runs/46899868157) success：原 Kotlin 260/260、Python 176/176，Freedom/OCR debug APK 构建成功；CodeQL/verified APK 按原分支条件跳过。完整前次生产缺口修复、checkpoint 余项及未结证据见[固定原检查点](https://github.com/ttiaogou/FRDM/blob/4d7c339276838e246f1551f8479ebf5c6d218ffe/docs/audits/AUDIT_CHECKPOINT.md)。不回滚或改变前次生产修复。

## 当前任务

- BGP-AUD-001（OPEN / VERIFY_PENDING）：用户调整为历史全量核销路线，授权 Core 新测试落点及必要通信安全落点，历史分支只读。第三阶段 3A–3E 集中迁移尚未完成；本次提交可独立回读的部分源码迁移，不冒充完整阶段验收。
- 冻结历史分母：Kotlin 2488、Python 163，共2651个方法；现行 260+176。逐用例交付台账 SHA-256 `0739328bf99139f461bba03c3371209a9d91420cc4fb7cb7ba00856e1061926c`。185 个已确认现行保护（含本轮 Core 17、OCR 13）；本次 1004 个 SOURCE_MIGRATED_CI_PENDING；1262 个默认迁移候选、152 个方法体匹配夹具待核、22 个同名改写待核、12 个历史映射待核、2 个相似候选、10 个明确及2个疑似契约冲突，共1462个尚未处理完。不得据此认定历史用例失效或删除。
- Core：59个生产 Kotlin 文件及模块 build.gradle.kts 的冻结 Git blob 全部一致；保留原包、原类及夹具，47个含测试的旧文件归入11个授权职责文件（290个原方法）；17个已核对方法及必要夹具/帮助函数等效，保留现行落点。旧零方法兼容占位只保留历史追溯，不伪装测试。Core 原历史CI执行身份来自冻结源码相同的旧报告；合并后完整当前编译及运行仍 PENDING。
- 其余本批：B04 原手势模块生产及构建文件全部一致，原4文件补90个方法；B07 原 OcrProtectionTest 增20个原方法；B03 原 BrowseGoldenClosureTest 增68；B02 app 原 MomoReceivedGreetingsProtectionTest 增184、business 原 ReceivedGreetingsGoldenClosureTest 增32；B01 app 原 MomoIdentityProfileRecoveryTest 增119、MomoPrivateFollowUpRecoveryTest 增54、business 原 PrivateMessagesGoldenClosureTest 增129；A08 同包通信传输18个方法集中在授权 AiTransportSecurityProtectionTest（原5个 A08 候选及13个传输相关 B01 候选，关联回复职责）。优先相同生产 owner blob、同模块同包、原类和夹具；非 Core 跨模块依赖/接口完整兼容仍需CI，不以 owner 同 SHA 证明全部行为。
- 新增12个文件（Core 11、A08 1），修改11个既有 Kotlin 测试文件；原260个 Kotlin 方法预期保留，新增1004，预期1264（实际报告待核）。原3黄金入口、9份 Python 测试文件不变；现有 TEST_SOURCE_REGISTRY 仅增加12路径，原有检测规则不改；现有业务 evidence manifest 保留原映射并补齐1004个执行身份，拒绝未执行/失败/跳过的原门禁不变。无生产源码、架构边界、页面指纹、手势算法、默认配置、CI workflow、Gradle 配置、现行断言删减、测试文件删除。
- 验证：原11个受改文件去除新增 import 和新测试段后，现有代码原文保留，方法增量与证据映射逐文件一致；Core/手势冻结生产 blob 比对；OCR 20 个隔离 Kotlin/JVM 1.9+JDK21 实际通过（JUnit-compatible adapter；部分 Android 类型编译占位未调用，非完整 Gradle）。当前完整 CI/架构硬检测/两APK PENDING、设备 NOT_RUN；本批新增984个其余方法未执行当前完整测试。剩余 B05/B06/B07、跨包夹具、架构与运行时区分、冲突及匹配验证继续 OPEN；不提前进入第四阶段验收或核销。
- 契约冲突保持单独登记：旧 UNRECOGNIZED_STRUCTURE 禁止搜索 vs 现行一次有界只读搜索（不得准入业务）；旧空输出两次重试 vs 现行一次重试及发送确认门禁。不得因冲突删减其他有效断言或更改生产逻辑。旧第4阶段的新缺口及设备待验仍通过上述固定检查点追溯。

## 最近结项：测试体系重建

| 项目 | 验收结果 |
| --- | --- |
| 七阶段 | CLOSED：基线、结构、迁移、等效性、退役、回归、治理 |
| 架构测试文件 | 55 → 9；55个旧文件已退役 |
| 行为测试文件 | 11，不变；两类合计20 |
| 架构测试用例 | 171 → 174，原171条映射全部保留，新准入3项通过 |
| 等效性 | 171组 AST、19项夹具、280项依赖，无差异；独立171项通过 |
| 防膨胀 | 第15分片与现有检测器准入；无新测试文件/CI Job |
| 耗时 | 原基线119.612s → 正式切换89.539s → 最终77.056s；单次 Python 测量，不代表均值 |
| 最终 CI | 46793127678 success；起止时间差 432s（单次） |

历史证据：[收敛前完整检查点](https://github.com/ttiaogou/FRDM/blob/4dddea282444646bb7a6df8b59f0b0353488b690/docs/audits/AUDIT_CHECKPOINT.md)（含171条逐用例映射、55条退役 blob、各阶段证据）；[收敛前完整审计台账](https://github.com/ttiaogou/FRDM/blob/4dddea282444646bb7a6df8b59f0b0353488b690/docs/audits/AUDIT_REGISTER.md)（含原9条 CLOSED 事项）；[冻结原件](https://github.com/ttiaogou/FRDM/tree/1c8674fecf14b68ba09c9783f2201a03e156477d)。以上均为固定 SHA，不新增归档文件。

## 未结边界

- A08 数据与通信安全覆盖、既有9个失效职责链接、历史恢复证据不确定性及其他原问题，继续在审计台账原位跟踪，不随本次核销。
- BP-007 同步 I/O、BP-010 长期运行压力、截图实际时效/设备取证、签名/安装及 R09-F 设备清单等尚未全部验收；不以工程 CI 替代真机证据。设备矩阵及历史授权见固定历史检查点；[真机行为基线](DEVICE-ACCEPTED-BEHAVIOR-20261129.md)不变。

