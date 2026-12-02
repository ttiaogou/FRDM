# AUDIT_CHECKPOINT — PP 当前治理检查点

## 已验收基线

- 仓库 `ttiaogou/FRDM`；分支 `PP-DEV`；HEAD `4dddea282444646bb7a6df8b59f0b0353488b690`；tree `42ef2107e674631f7f455a958782caa3c7abce7e`。
- [Freedom CI 46793127678](https://github.com/ttiaogou/FRDM/actions/runs/46793127678)：架构174/174（77.056s）、新准入3/3、架构硬检测、手势6项、业务13能力组/11份本轮报告、Freedom/OCR APK 构建及 CodeQL 全部通过；正式发布及固定签名步骤跳过，真机 NOT_RUN。
- 现行职责与未结事项分别见[职责表](RESPONSIBILITY_MAP.md)、[审计台账](AUDIT_REGISTER.md)；本检查点不授权施工。

## 当前任务

- BGP-AUD-001（OPEN）：原五阶段路线：1 冻结基线及旧有效保护盘点；2 逐断言等效审计及分类；3 恢复确认的历史保护缺口；4 审计现行生产链路中新旧均未覆盖的行为并补齐；5 全局代表性退化、完整 CI、滚动核销。第三阶段3E集中收敛施工，第四、第五阶段未开始。第三阶段目标尽量不遗漏重要独立保护，不设人为百分比或恢复全部历史方法的指标；不能因此放宽第15分片的有效保护要求。
- 第三阶段前基线 `a38c17f7cfb941f3c63e73351dfac08d5878825a`；旧只读来源 `19ab9864023fe459537868f44668da3e59ae2f8e`；本次施工前 `cee4398943e5ba053aabeba4dce1d9b3d97fb897`。[完整前次3E历史检查点](https://github.com/ttiaogou/FRDM/blob/cee4398943e5ba053aabeba4dce1d9b3d97fb897/docs/audits/AUDIT_CHECKPOINT.md) 固定保留原始38+176方法迁移、29项选定隔离退化、夹具及未结限制。 [CI 46864781863](https://github.com/ttiaogou/FRDM/actions/runs/46864781863) 五项工程任务通过；本轮重新校验 artifact 15595297051 SHA-256 `140b3d465a223f2a54c927766371cd5479aa0ad55f126d63071ae568cc3f5904`，实际14份 Gradle XML、219/219、失败/错误/跳过均0。
- 全量历史文件初筛：295/295文件已读且 Git blob SHA 核验；正则识别2487个 @Test fun，其中7个App架构源111方法、2个无检出方法源，286份行为/混合候选2376方法。同名177、同名且规范化方法体指纹匹配166；7份全同名、62份部分同名、217份无直接匹配候选（不等于缺口）。逐文件覆盖矩阵 CSV SHA-256 `2193d6c4fdebf8b8dead034a496e471ea8c2789d3b80e4544fcdaea4e26e8d4b`（交付附件）。方法名/指纹仅定位线索；未证明全部夹具、行为语义、失效契约或独立契约分母，不能计算业务覆盖率。
- 本次冻结优先补强组：G01 共享页面路由作用域、未知/外部页面拒绝、只读副作用隔离；G03 卡片/空视口可搜、正式文本与OCR候选阻断搜索、错误或过期读取和安全视口边界；G04 招呼卡片精确控件、几何及窗口/时序稳定；G06 手势队列容量、旧窗口取消、延迟前目标/运行代次重验、延期续接、平台终态排空；G07 独立取证到期、取证关闭非业务恢复、无关证据预算、关键事故保留；G09 OCR异常新观察、精确冷热超时分类；兼顾G02跨slice回执/参与者去重、未读几何冲突，B03 foreign target恢复、B06持久claim字段及非法状态推进。仅在原8个测试文件增加27个测试入口（预期219→246），复用现有14个行为文件、9个架构文件、3黄金入口；同步现有能力证据映射；没有生产源码、配置、算法、门禁实现或CI更改，新增/删除文件均0。
- 历史契约冲突：M01E原 UNRECOGNIZED_STRUCTURE 拒绝搜索的断言与当前生产允许一次有界只读旧消息搜索的契约不一致；保留现行黄金用例对不准入模型的断言，新增当前只读搜索许可和其他失效/截断/未读到的负向边界；未修改任何现行断言。G07旧事故存储编码夹具改为当前命名参数；B06采用现行加密夹具。历史未迁移项不自动认定重复或失效。
- 代表性退化 M30–32：完整生产 PageFingerprintRouter.kt `efcfb3b253a0c276b0c6a23610063d25bc891a7b`、RunMode.kt `20b58f32d085323ce546be26a685ca5d373c5e48` Git blob SHA核验，kotlin.test 适配断言直接调用真实 router/registry（非完整 PageObservationCoordinator/Gradle）。忽略匹配、忽略任务作用域、匹配触发检查点写入；正常3/3，三项独立变异编译成功并因断言失败拦截；初次本地classpath失败后仅纠正运行器路径。证据包 SHA-256 `6e76a0702e84cedfa7221519ea8fc7ce880acc7f38ba6b26ca96c25a31e1c4b6`（交付附件）；累计选定32项（不同证据等级，不是变异覆盖率）。退化源码不入库。
- 3E-5工程评估基线 `d72a53be2b13e864491ccad054aeec977af97111`：[CI 46878023133](https://github.com/ttiaogou/FRDM/actions/runs/46878023133) 五项工程任务通过，架构176项、14份Gradle XML共246项通过、失败/错误/跳过0；artifact 15602315572 SHA-256 `e0b7ae3189621fb1afb519a17f2b52b9cba8e1183b7433b83065e4f747952606`。
- 本轮用户限定四组契约：恢复历史 l10c 多轮交替实际运行时（真实配额 owner、租约、返回调度及保留游标，已验证回执由夹具提供）；M01E 卡片遮挡实际运行链（取消原滚动、保存检查点、先有界搜索再绑定、未准入模型/业务、无OCR/归档）；模型异常重试及发送门禁（重试前无写入、用户输入/代次变化取消、技术失败可重领、旧回调、现行一次重试后兜底仍需实际发送确认）；未知未读（不同视口、截断、逐行独立解除、不可见子节点证据恢复）。复用原两份黄金闭环及现有夹具，新增10个测试入口，预计246→256；无生产源码、配置、门禁实现、CI配置、新增/删除文件。模型旧两次重试已与现行 MAX_EMPTY_MODEL_RETRIES=1 不符，不恢复过期次数；现行已有未知发送不重放、分段发送确认、配额去重不重复恢复。
- CI 46881376947（基线 `c24238827e5e0283d138d32c1809a17da14291a5`）实际14 XML /256项，255通过、1失败、0错误/跳过；artifact 15603151021 SHA-256 `9319206b51221bb0e3cd3ace8a7bbcced7f5ab5bf0428fb4e16abc57d608d1ad`。失败 exhaustedModelRetryCannotConfirmBeforeFreshOutgoingEvidence：预期 CONFIRMED 实际 WAITING。源码根因：本地兜底跳过 REQUESTED→MODEL_COMPLETED，后续 DRAFT_APPLIED/PENDING_SEND/SENDING/SENT 状态被既有迁移规则拒绝。修复仅复用既有 updateTaskStatus，账本准备失败禁止输入/发送并记录原因；增强同一失败用例的账本状态、拒绝准备负向断言，原 CONFIRMED 断言及状态规则不变。最新用户授权 CI 调优：主分支 main push、tag push、release published、现有 PP verified APK 交付 push 才运行 CodeQL；测试分支 push、PR、手动及计划构建不运行 CodeQL。PP 手动/计划只保留原候选 APK 构建，不发布 verified APK；正式发布仍依赖测试、两个构建及 CodeQL 成功；现有 A10 检测新增触发条件及反向变异保护。仅 PP-DEV 修改，主分支/发布分支须合入后才生效。
- 修复及调优后的CI PENDING；本次仅为四组最后集中施工，不新增第三阶段审计范围。第三阶段工程收尾须依据实际CI及各组执行结果；完整手势/事故存储变异执行归第五阶段，不以32项隔离拦截冒充；必要 Android/Native/设备验收 PENDING/NOT_RUN，历史语义未穷尽保留限制，重要新增缺口归第四阶段审计，不能据此提前宣布所有历史契约等效。BGP-AUD-001 OPEN，GOV-TEST-001 CLOSED，第四/第五阶段未开始。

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

