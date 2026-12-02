# AUDIT_CHECKPOINT — PP 当前治理检查点

## 已验收基线

- 仓库 `ttiaogou/FRDM`；分支 `PP-DEV`；HEAD `4dddea282444646bb7a6df8b59f0b0353488b690`；tree `42ef2107e674631f7f455a958782caa3c7abce7e`。
- [Freedom CI 46793127678](https://github.com/ttiaogou/FRDM/actions/runs/46793127678)：架构174/174（77.056s）、新准入3/3、架构硬检测、手势6项、业务13能力组/11份本轮报告、Freedom/OCR APK 构建及 CodeQL 全部通过；正式发布及固定签名步骤跳过，真机 NOT_RUN。
- 现行职责与未结事项分别见[职责表](RESPONSIBILITY_MAP.md)、[审计台账](AUDIT_REGISTER.md)；本检查点不授权施工。

## 当前任务

- BGP-AUD-001（OPEN）：旧行为保护复核第三阶段3E。冻结基线 `e65144e5bc892b63f22416d588b969a63a94262c`（[CI 46806403166](https://github.com/ttiaogou/FRDM/actions/runs/46806403166) success）；旧测试只读来源 `19ab9864023fe459537868f44668da3e59ae2f8e`，阶段三施工前基线 `a38c17f7cfb941f3c63e73351dfac08d5878825a`。14份实际 Gradle XML 对应214个行为方法，全部通过、无失败/跳过；架构176/176、手势25/25、13能力组、双APK与CodeQL通过，正式签名/发布因 PP-DEV 分支条件跳过，CI单次382s。报告 artifact `15569590531` SHA-256 `8f5bc722b949f3e31148855e12ad1b8a9fa91be6ce34c6a6a21e6c3c9043be22`。
- 源码复核：14个行为类的方法名集合和实际报告的逐文件方法名摘要匹配；原38个方法均保留，新增176个方法均定位到有断言的直接方法体/支撑夹具。此为源码和执行身份核查，不是所有旧断言、夹具依赖、业务调用及语义重复性的完整证明。
- 3E隔离组件证据：Kotlin/JVM 1.9.0、JDK21；18份当前生产组件源码 Git blob SHA 核验；15组原测试断言片段用 kotlin.test 执行（临时目录、断言运行器适配；实际账本使用原 JVM AES/GCM 夹具、Android Keystore 编译占位未调用）。18项单独生产决策退化全部编译成功，首次17项产生断言失败、1项逃逸；不是完整 Gradle/Android 或真机退化执行。浏览原黄金用例对错误位置与不稳定证据未独立隔离，现行 AccountBrowseRuntime.observeFeedReturn 调用中稳定性计算已包含位置匹配，未证明现有生产故障。本轮仅在 BrowseGoldenClosureTest 增加8条独立位置、页面、根可用性、期限断言（不增加方法）；修正后正常15/15，浏览4项复验4/4拦截，其余14项未改断言，选定18项均有拦截证据。隔离验证证据包 SHA-256 `b32fa977267e8685bbd32b49a5ccf10b7dab1bf6bed545c27b433f4dbd3f5e32`（交付附件，不入库退化源码）。
- 退化验证范围：B01空收据、重复收据、保存失败仍发布3/3；B02错误联系人返回、返回保存失败2/2；B03不稳定返回、错误位置、未确认翻页、单次刷新信号4/4（修正后）；共享任务租约旧租约释放、代次切换2/2；B05日志分通道容量及保留槽2/2；B06错误请求所有者、UNKNOWN重认领2/2；B07批次重叠、迟到成功、退休watchdog3/3。共享租约不能证明手势运行时FIFO/平台终态排空；日志容量不能证明事故闭合/取证关联；未完成的真实退化和所有历史断言等效性、语义重复性继续待验，设备 NOT_RUN。浏览补强后 `f0d8c6fbf44709d2f911616071ddad7b92f792f6` 的 [CI 46810827442](https://github.com/ttiaogou/FRDM/actions/runs/46810827442) success（单次472s）；实际14份 XML、214/214、零失败/跳过，artifact 15571266348 SHA-256 `f7a9889aab014dff832cea4c081f2b80a62ebb0574768aaa65ce78be6c9c21ef`。
- 176个新增方法的历史来源复核：167个方法体一致（忽略缩进/注解位置），3个仅替换加密夹具，6个重写/重建。完整旧断言、必要夹具及语义重复性仍未全部证明。追加 M19 缺失请求错误返回其他记录、M20 横向几何忽略确定性随机输入、M21 三段被截为两段，共3项实际生产组件隔离退化均编译成功、原相关断言片段均通过，补6条原历史断言后正常片段全通过且3项均因断言失败被拦截；选定总集21项均有拦截证据，非全套变异覆盖率。变更仅 ReplyLedgerPersistenceTest 与 HorizontalSwipePolicyTest；该次追加断言后的 [CI 46812848426](https://github.com/ttiaogou/FRDM/actions/runs/46812848426) 已核验为 success（五项工程任务通过，正式发布按分支条件跳过）。补充证据包 SHA-256 `3c97fa2fda725d61bc1dfd8d4e4ee6f3976591422969eb84b0c0506d6e53d8ca`，不提交退化生产代码。
- 本轮3E续接（基线 `2e1b5919a91733a8ce343f7bcc37062c71e1ea63`）：隔离 Kotlin/JVM 1.9.0/JDK21；手势生产 `settleFromPlatform`、`scheduleDrainWatchdog`、`release` 方法片段逐段 FNV-1a 校验，模拟已批准命令、调度及平台回调；观测 `RunIncidentEvidencePolicy` 完整源码 Git blob 校验 `772e461c325e3b3d7054bd6cb203453af90ef564`，使用事件模型夹具。正常场景9/9；M22–24 FIFO/超时提前排空/业务通知期间提前释放，M25–29 外部终态/分段冒充整单/代次冲突/终态合并/模型失败冒充成功，8项编译成功且被相应隔离断言拦截；M24历史断言仅检查通知返回后结果，隔离实验可逃逸，增加通知期间派发次数断言才拦截。证据包 SHA-256 `ff29753ea840f59f730ee111eacb1a1eff1c4d96f206696ef8c4d0770f69e55d`（交付附件，不入库退化源码）。
- 在现有 `GestureRuntimeProtectionTest` 恢复并强化1个历史用例；在 `RunDiagnosticsStabilityTest` 恢复4个历史用例及明确终态/代次断言；同步现有能力证据映射。旧手势/观测三类历史源共50个方法，其中8个与原现行名称相同，42个未匹配名称（名称不是语义等效依据）；本轮恢复其中5个，余项及其他旧文件的逐断言/夹具等效性未完成。旧分支295个 Kotlin/Java 测试源码文件为审计范围，非本轮已逐项审计数。
- 14个行为文件+9个架构文件、3条黄金入口不变；行为方法预计214→219（待实际 Gradle XML 确认）；无生产源码、门禁实现、CI配置变更，无新增/删除文件。当前隔离验证不证明完整 GestureExecutionCoordinator/Android 或 RunIncidentEvidenceStore 的真实退化拦截；完整运行时、事故文件生命周期退化和必要设备验证仍 PENDING/NOT_RUN，补强后的 CI 待核验。保持 BGP-AUD-001 OPEN，不提前核销；[GOV-TEST-001 测试体系重建](AUDIT_CLOSED_INDEX.md)保持 CLOSED。后续执行结果依实际 Git/Actions 核验，不反复提交自引用状态。
- 原任务路线：第一阶段冻结基线及旧有效保护盘点；第二阶段逐断言等效审计及分类；第三阶段补齐确认的旧保护缺口（3E-2 退化、3E-3 等效性、3E-4 恢复基线及验证、3E-5 阶段治理验收）；第四阶段现行生产链路审计新旧体系均未覆盖的行为并补齐新缺口；第五阶段全局退化、完整 CI、滚动核销。第三阶段仍未完全验收，第四、第五阶段未开始。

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

