# AUDIT_CHECKPOINT — PP 当前治理检查点

## 已验收基线

- 仓库 `ttiaogou/FRDM`；仅授权 `PP-DEV`。本批施工前 HEAD `ce76a4950b861533a3813b0016afdd99416ab3ff`、tree `1667a3b2d55b5228d20e04f5b9abcdfea216432a`；历史只读来源 `19ab9864023fe459537868f44668da3e59ae2f8e`。
- [CI 46923809071](https://github.com/ttiaogou/FRDM/actions/runs/46923809071) success：全模块 Kotlin 1264/1264（原260+前批1004），Python 176/176，Freedom/OCR debug APK 构建通过；CodeQL及正式发布依原条件跳过、真机 NOT_RUN。逐用例核对该次原始 XML；[前批固定检查点](https://github.com/ttiaogou/FRDM/blob/ce76a4950b861533a3813b0016afdd99416ab3ff/docs/audits/AUDIT_CHECKPOINT.md)。

## 当前任务

- BGP-AUD-001（OPEN / VERIFY_PENDING）：本批仅第三阶段第一次剩余有效测试集中迁移，按用户六阶段路线执行；阶段四集中处理失败及契约冲突，阶段五去重收敛，阶段六全量核销。原第四阶段扩展性生产审计暂停。本批为部分施工，不宣称第一次或第三阶段完成。
- 原用户提供的冻结台账 SHA-256 `0739328bf99139f461bba03c3371209a9d91420cc4fb7cb7ba00856e1061926c` 对应2651条记录、前批写入前状态：2242默认候选中950个原类同名执行、30个手势类改名执行；再核对4个相似候选及20个准备中的OCR，前批1004源码迁移均有实际CI执行身份。原168确认等效+17个前批Core确认等效=185。故本轮默认候选精确1262，不重复迁移。更新后的逐用例交付台账（会话附件）SHA-256 `09a3e3a9012c9856747b312cd43c5575002c3c47474e8148f80220ad022bf630`。
- 本批实际源迁移67个（B01 17、B02 16、B03 7、B05 5、B06 7、B07 15），19个原测试类归入8个既有同包职责文件。保留原方法、断言及必要夹具，原文件正文去除新增import及尾部迁移段后完全一致；没有新文件、生产代码、CI/Gradle/检测逻辑变更或测试删除。业务证据manifest仅增加67执行身份及相应能力关联，原门禁不变。全量Gradle/架构/APK验证 PENDING，真机 NOT_RUN；预计 Kotlin 1331，实际以本批CI报告为准。
- 等效合并2个：LocalReplyTaskRepositoryTest#claimIsAtomicAcrossRepositoryInstancesAndStatusIsOwnerChecked → ReplyLedgerPersistenceTest#crossInstanceClaimAndStateUpdatesRequireTheExactOwner（同一账本跨实例claim、拒绝非owner、允许正确owner、状态恢复，额外断言owner未变）；#modelOnlyRetryableFailureCanBeReclaimedAfterRepositoryReopen → #retryableModelFailureCanBeReclaimedButOldOwnerCannotPublish（相同失败及重开后claim、旧owner拒绝和新owner完成断言，现行加密JVM夹具），两目标在CI 46923809071实际PASS。
- 新增2个契约冲突，保留原测试：MomoSayHiProfileDeferredRetryGateTest#secondDeferralSuspendsRepeatedRequestsUntilWindowEvidenceChanges；MomoSayHiP4RegressionTest#deferralDoesNotConsumeSwipeAndNewRunCannotInheritPreviousRetryHold。旧同窗口二次延期后要求直到窗口变化才允许再次尝试（120000/100000ms仍false）；现行 MomoSayHiProfileDeferredRetryGate.mayAttempt() 对连续延期使用RecoveryScheduler有界退避并在新鲜完整当前窗口证据时允许探测，保留单次真实滑动机会。现行02/03分片要求外层持续有界恢复，不允许静默永久阻塞。建议阶段四裁决旧禁止重试断言，保留其余代次、预算、重置保护；未经授权不改生产、不改旧断言、不退役。原10明确+2疑似冲突保留原样。
- 冻结分母2651：185 ALREADY_MIGRATED，1004 MIGRATED（前批CI PASS），2 EQUIVALENT_MERGED，67 SOURCE_MIGRATED_CI_PENDING，1191 MIGRATION_CANDIDATE，152方法体匹配夹具待核、22同名改写待核、12历史映射待核、2相似候选、12明确冲突、2疑似冲突。未处理/冲突/本批待CI合计1460，不能核销第三阶段。现行超大职责文件和跨包/旧接口落点需逐一核实，不机械添加新文件或恢复历史冻结测试。后续从1191默认候选继续，不重新盘点、不重复迁移；188等效候选及14冲突仍未完成。
- 本轮未做生产缺陷修复；前次生产修复、设备待验及原治理记录见[固定历史检查点](https://github.com/ttiaogou/FRDM/blob/ce76a4950b861533a3813b0016afdd99416ab3ff/docs/audits/AUDIT_CHECKPOINT.md)。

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

