# PP 真机黄金闭环与旧测试隔离台账（第二批）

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

以下是现有测试的维护归属，不是本批重命名或移动授权。后续业务测试的主入口、归属和准入遵循 [业务回归保护规范](BUSINESS-REGRESSION-PROTECTION-POLICY.md)；本台账只记录既有测试归属及证据。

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
5. 后续删除、合并、降级或改变发现规则遵循业务回归保护规范，并须保留引用审计；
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

## 7. 第三批重建结果

本批已将三条闭环各自落为一个唯一黄金测试入口：

- `PrivateMessagesGoldenClosureTest`：读取列表、保留已确认收据、仅对唯一收据计数、返回并继续下一个私聊用户；
- `ReceivedGreetingsGoldenClosureTest`：私聊交接、招呼列表读取、详情确认、合法无发送安全返回、计数后回到私聊；
- `BrowseGoldenClosureTest`：对象阶段、详情阶段、两次图片翻页确认、列表返回确认并继续下一个对象。

`business_capability_evidence.json` 新增 `golden_closures`，`verify_business_results.py` 现在要求三条黄金用例在当前 Gradle XML 报告中实际执行且通过。旧组件、R02 trace、安全边界和历史测试仍保留，未删除、未跳过、未放宽断言。

## 8. 第四批：退化注入与 CI 收敛

本批在不改生产业务代码、不删除旧测试的前提下补充两类保护：

- 退化注入：业务结果验证器现在拒绝任一黄金闭环的失败报告、缺失执行或跳过，并拒绝把三条闭环别名到同一个测试入口；对应 Python 测试逐条注入失败结果确认交付被阻断。
- CI 收敛：Freedom APK、OCR plugin APK 和 CodeQL 均等待 `test` job 完成；OCR plugin 单元测试并入统一测试 job，避免 APK 已上传后才发现该模块测试失败。

本批只收敛交付顺序和结果门禁，不冻结测试文件、类名或生产实现；真机完整复跑仍需单独验收，不能由 CI 通过替代。

## 9. G-PRIVATE 回归事故：2026-12-01 首次启动进入详情后无进展

- 事故编号：G-PRIVATE-20261201-DETAIL-PROBE；证据：真机诊断包中的连续详情页节点树及反复 `PRIVATE_STARTUP_DETAIL_OWNERSHIP_WAIT / NODE_TREE_TRUNCATED`，原始敏感归档不入库。
- 根因：辅助诊断证据达到容量上限时，合并截断标志被启动详情归属及观察式身份目标误认为实际遍历不完整。
- 修复：传递独立遍历/证据截断标志，保留旧合并字段供原消费者使用；实际遍历截断及仅有旧截断证据仍拒绝准入；双快照、窗口、租约、身份和发送门禁不变。
- 回归映射：`PrivateMessagesGoldenClosureTest.readsConfirmsCountsReturnsAndContinuesToNextPrivateUser` 内的 `verifyDiagnosticEvidenceOverflowDoesNotBlockPrivateDetail` 经过生产准入、任务租约及身份来源校验，验证证据容量溢出可续接，真实遍历截断重置确认且不得读消息。
- 自动化：PENDING（须以本次 CI 实际执行结果确认）；真机复核：NOT_RUN，不能据此晋级 DEVICE_ACCEPTED 或宣称完整设备闭环通过。

## 10. 全局恢复专项第一阶段：G-PRIVATE-20261201-TRANSIENT-DETAIL

- 审计/施工基线：`431af0c9341cca9ff87a09c6a558506099c82371`，基线 Freedom CI 46685720888 success。
- 事故：系统充电完成通知遮挡聊天标题，诊断 page_004/page_005/page_006 显示同窗口、同代次、标题可见性暂态变化；OCR 回调被安全拒绝后误入列表恢复，人工返回后重新进入才成功。原始归档不入库，安装 APK SHA 未核验。
- 本阶段仅修正共享 AI 观察语义：已确认详情后同窗口 NON_CHAT 且新鲜标题节点与聊天区域仍在、没有明确标题冲突时，输出 TEMPORARILY_UNAVAILABLE，不改变原 pageKind、页面指纹、租约及操作门禁。沿用原暂态只读恢复入口，日志明确记录观察原因。真实列表及没有连续性证据的 NON_CHAT 保留原路由语义。
- 回归映射：`PrivateMessagesGoldenClosureTest.readsConfirmsCountsReturnsAndContinuesToNextPrivateUser` 内 `verifySameWindowPartialDetailIsNotConfirmed` 直接验证生产观察语义及其他窗口、其他标题、无锚点和列表反例；组件级证据，不冒充完整运行时恢复。
- 后续第二阶段修复路由选择、招呼详情绑定和跨路由重新仲裁；消息列表/其他子页面遮挡需各自独立证据，不在本阶段凭同 Activity 推断。自动化 PENDING；设备 NOT_RUN。

## 11. 全局恢复专项第二阶段：原业务详情恢复路由

- 基线 `3399dc42cb0255ecbd74368215026c6200005d45`，Freedom CI 46691486775 success。
- G-PRIVATE：已绑定且正在读取的详情以原业务阶段选择恢复目标，不依赖故障原因字符串；原会话独立恢复时允许既有检查点重新绑定到详情路由，真实列表返回继续走原列表/发送延期验证。
- G-GREETINGS：已绑定详情中断时保存本任务检查点及原行/联系人/窗口绑定、已确认发送收据，失效旧读代次。仅当原任务、原窗口、原身份和原租约重新确认，连续两次独立新鲜采样及 Android READY 完成后，恢复原招呼详情并更新读代次，不将共享详情指纹误归私人消息。真实招呼列表仍走原检查点；未持久化的已确认收据或待发送控制不得盲目退休。
- 回归映射：现有私聊和招呼黄金入口分别调用 `verifyPrivateBoundDetailRecoveryIgnoresReasonSpelling`、`verifyGreetingDetailRecoveryRetainsVisit`；覆盖不同联系人拒绝、首次样本不完成、原路由及租约恢复、招呼详情/列表双向重新仲裁、旧结构回调失效、发送收据保留。自动化 PENDING，设备 NOT_RUN。
- 范围：原精确窗口/租约仍可证明的详情恢复；窗口或租约重新创建且缺少独立原目标证据、已提交 BACK 的特殊返回阶段及分段草稿局部续接仍需后续验证/专项处理。页面指纹、动作参数和持久化契约不变。

## 12. 全局恢复专项第三阶段：身份资料页局部恢复（REC-07 / REC-08）

- 基线 `d1cce7df6566bf1ac111bec10312f4db010687f2`。第二阶段 Freedom CI 46694862221 最终 success（含 CodeQL）。
- G-PRIVATE / G-GREETINGS 共用资料页上滑重试门：区分未派发暂缓与真实上滑；同窗口连续暂缓使用已有有界退避，不再永久封锁；保留真实单次上滑、窗口安全及身份准入限制。私聊滑动回调额外校验原事务和请求 ID。
- 资料页 BACK：保留每轮两次已受理动作限制；重复 BACK 与新一轮必须经原安全扫描、当前窗口、原有等待时限及现有双样本返回重试门；已确认弹层消失后的原后续步骤仍走既有安全返回。未确认返回不等于身份失败；私聊超时仍保留原身份事务，独立确认其他页面才执行既有失败释放；重复 BACK 必须证明原返回来源窗口或已确认的弹层消失后续步骤，其他窗口保持只读。
- 回归映射：`MomoIdentityProfileRecoveryTest` 为两条黄金入口共同支撑的 Adapter 组件测试（现有 app:testDebugUnitTest），覆盖同窗口重复暂缓、重复回调、退避封顶、窗口变化、返回超时、新鲜样本重置、原来源限制及局部预算耗尽后再准入。未新增业务黄金入口。自动化 PENDING；设备 NOT_RUN。未证明平台层实际 BACK 结果或完整业务闭环真机续接。
- CI 修复（46697493467）：动作安全与业务闭环组通过，架构组 168 项中 3 项因局部身份返回新增全局入口调用失败。共用原有同窗口只读表面证据采集，统一入口仍独占任务路由及嵌套页归属；身份返回仅使用唯一正向表面证据，不改指纹、权限门禁及现行检测。修复后 CI PENDING，设备 NOT_RUN。

## 第四阶段：图片、草稿、拦截事务恢复（REC-05/06/09/10）

- 基线：`91b00b5`，CI 46700794801 已通过。图片发送前导航/持久化失败保留子事务；仅在原租约、当前窗口与连续两次正向来源证明满足时重新执行前置步骤。选择恢复要求明确零选中；未知发送保留核验，不回退相册。拦截沿用实际开关状态协调，旧手势回调不能结算新步骤。
- 草稿分段验证/写入暂态异常保留原请求与已核验前缀，使用统一只读退避；已写入不重复写，人工编辑不覆盖。明确未派发的发送接续已有待发送控制恢复，派发不明使用既有严格只读确认路径。未新增调度器或租约所有者。
- 自动回归：两条既有回复黄金入口共享 `verifyDraftChunkRecovery`，适配器独立证据用例 `MomoPrivateFollowUpRecoveryTest` 覆盖检查点失败、超时、来源双样本、迟到回调、未知图片发送、选中数量及拦截状态。CI：PENDING；设备：NOT_RUN。新窗口/租约不能仅凭页面外观继承原事务；进程重启后的不确定发送仍不可盲重发。真机覆盖率待后续验证。

## 14. 全局恢复专项第五阶段：浏览与最终写入权限（REC-11 / REC-12）

- 基线 `4647ecd612607d861d44051841d9e0ca9fd43d0b`，第四阶段 Freedom CI 46705336516 success（含 CodeQL、两个 APK 构建及发布）。
- REC-11：原图片翻阅等待期间进入恢复，原验证时限可能在遮挡中耗尽。仅在同一原图片窗口的两次新鲜详情证据完成恢复后，续接既有验证时限；保留原翻页计划、已确认数量、待验证状态和中断停止策略。仍需新鲜序号证明，绝不根据回调扣次数或重放未决滑动。窗口指纹不同不续接旧计划；相同序号不是原图片组证明。保留详情停留、列表返回与位置验证，不修改原指纹或手势参数。
- REC-12：原最终写入否决仅覆盖已准入 observed-detail 私聊及招呼/子事务。普通私聊恢复也须否决；浏览使用现有 recovery state / touch 状态否决最终写入。复用 `UiWriteAuthorization` 和原租约屏障，不建立新权限状态、不影响只读观察；现有 reducer 状态使用 volatile 发布。旧函数名保留用于现行架构契约。
- 回归映射：`BrowseGoldenClosureTest` 实际 AccountBrowseRuntime + UiWriteAuthorization，覆盖遮挡、双快照、反例重置、待验证图片序号、真实列表路由及最终写入拒绝；`PrivateMessagesGoldenClosureTest` 增加未绑定私聊恢复写入否决，原私聊及招呼恢复故障注入增加实际最终授权断言。平台证据为夹具，非真机或实际 dispatchGesture。自动化 PENDING，设备 NOT_RUN。尚无跨窗口重建的独立图片组身份，不能安全重绑定旧图片计划。

## 15. 全局恢复专项第六阶段：统一回归与观测（部分工程证据）

- 基线 `43609fbdc8eebcacbff7d2e2eb8cc55b55c3391b`；Freedom CI 46707923794、源码导出 46707923691 success。
- 复用 UnifiedRecovery 的结构化诊断与主 lane trace，记录原执行阶段、恢复目的、原因、检查点事实、实际结构读取启动/通过验证、图片验证重新启用、真实序号确认与原列表位置确认；不将 ACTIVE 或门禁通过当作业务完成，不记录原始消息/联系人/窗口指纹。
- 三条黄金入口复用已有私聊/招呼详情恢复与浏览图片场景；断言错误目标及单样本不得启动结构读取，恢复后真实读取入口/图片验证重新启用，调用生产图片确认与列表位置验证逻辑，确认回归双样本门禁。招呼共用夹具由现有 ReceivedGreetingsGoldenClosureTest 调用。组件证据，不等同于真机发送、计数或返回验收。
- 能力清单 recovery/diagnostics 映射至三个已存在黄金入口，门禁逻辑与 case 名称不变。
- 自动化 PENDING；设备 NOT_RUN；本次未新增测试文件、导出入口、恢复所有者、手势或页面指纹。未覆盖所有恢复子事务的最终闭环关联，须继续核验，不能声明专项正式验收完成。

- CI 46715045753：架构组通过；业务组仅招呼黄金闭环失败（`PrivateMessagesGoldenClosureTest.kt:1000`）。旧结构异步结果交付后仍留在模拟调度器 0ms 队列，单次执行无法保证新结构回调已运行。修复夹具按 FIFO 有界排空即时回调，在恢复期间实际执行旧回调并验证无结算、无发送事实重复写入、原检查点保留；恢复后实际执行新回调，保留同 trace 成功断言并增加唯一结果、最终样本保存和原返回提交断言。未修改生产恢复、安全或调度逻辑，未执行延迟计时器。修复 CI PENDING；设备 NOT_RUN。

## 底层保护第六阶段：最终自动化证据（2026-12-01）

- 核验 PP `32e726fbc99566b9f9b8feb0dc5c9001cf669fc1`，Freedom CI [46740518728](https://github.com/ttiaogou/FRDM/actions/runs/46740518728) success；实际下载 Gradle-test-reports artifact 15538970709，SHA-256 `98f18735668dcc5cda704e9c901584ab4a8d02331a59bdcc94a9de0e9d381b25`。11份 JUnit XML 共32项，失败/错误/跳过均0；业务结果验证器确认11份本轮报告、13能力组。原三条黄金入口及原断言自规范正式接入以来未改。

| 黄金入口 | 实际执行用例 | 自动化 | 当前版本真机 |
| --- | --- | --- | --- |
| G-PRIVATE | PrivateMessagesGoldenClosureTest.readsConfirmsCountsReturnsAndContinuesToNextPrivateUser | PASS（1/1） | NOT_RUN |
| G-GREETINGS | ReceivedGreetingsGoldenClosureTest.handsOffReadsConfirmsReturnsToPrivateAndCountsOnlyConfirmedGreeting | PASS（1/1） | NOT_RUN |
| G-BROWSE | BrowseGoldenClosureTest.readsObjectPagesImagesConfirmsReturnAndContinuesNextObject | PASS（1/1） | NOT_RUN |

- 独立支撑：MomoIdentityProfileRecoveryTest 3/3、MomoPrivateFollowUpRecoveryTest 3/3、手势6/6、ReplyLedgerPersistenceTest 7/7、OcrProtectionTest 5/5、RunDiagnosticsStabilityTest 5/5。均非新的业务黄金入口；不能把组件保护替换为实际业务闭环。
- 正式验收仍需最新 APK 真机闭环、故障现场及 BP-007 的剩余源码缺口核销。旧真机归档保持原状态；不擅自晋级 DEVICE_ACCEPTED/PROTECTED，也不删除历史 PENDING 记录。

## 16. 身份采集统一恢复专项 第一阶段（导航归属与暂态观察）

- 基线 `1a2443657771e06c457559f4992e26d2b8818199`；CI 46743010502 全部六项通过（架构、动作安全与业务、两个 APK、CodeQL、发布）。真机事故 5433：正常列表进入私聊身份资料页期间主动隐藏聊天快照被误判 EMPTY_SNAPSHOT，全局聊天详情恢复否决资料页操作，形成返回依赖循环。招呼 PROFILE_SCROLL_PENDING 未进入原暂态导航等待，资料页证据不全时同样有风险（源码证据，未真机复现）。
- 两条私聊来源与招呼共用 Runtime 原身份导航归属判断；依赖已有精确候选锚点/观察目标、活动任务、租约与 adapter 原状态，不建立新恢复 owner。缺失/UNKNOWN 仅保留比较源并隔离旧读取，不创建不可达的父业务恢复目标；全局入口仍对未确认页面否决写入，正面确认其他业务路由仍优先。招呼确认资料页后继续原 adapter step，未确认结构不授予操作权。私聊原返回收据与独立会话证据成立时允许进入既有重绑定消费链。已确认离开原资料事务的其他业务页面不被旧 pending 隐藏。
- 统一诊断 `IDENTITY_NAVIGATION_OBSERVATION_HELD`，记录任务/代次/原因/原阶段与等待结果，不记录原始身份。不改变手势结果分类、滑动预算、BACK 安全门禁、页面指纹或持久化。阶段二/三的失败分类与结果恢复留待后续。
- G-PRIVATE/G-GREETINGS 现有黄金入口新增共享生产 Runtime 故障注入：普通列表及详情启动两条私聊来源、空快照与非空 UNKNOWN 暂态保留、返回收据续接；招呼资料页暂态及未获独立资料证据保留、正面资料页原步骤续接；错误行锚点/owner 结束后的 UNKNOWN 仍触发原恢复；未确认页面运行时仍否决全部写入。夹具提供 adapter 证据，非实际 Android 手势；CI PENDING，设备 NOT_RUN。

## 17. 身份采集统一恢复专项 第二阶段（资料页手势结果）

- 基线 `dd0d8b97b410a9ecc5d968be4f82b76ee1893de1`，第一阶段 CI 46746634382 全部六项通过（架构、动作安全与业务、两个 APK、CodeQL、发布）。事故 5433 的 `PROFILE_SCROLL_REJECTED` 在私聊/招呼原资料页链路均曾直接结束 ID 读取。统一使用现有 `MomoSayHiProfileDeferredRetryGate` 分类及退避；明确 REJECTED/DEFERRED 只消耗本轮请求，不消耗一次成功上滑；ACCEPTED 不是完成；CANCELLED/FAILED、异常及回调超时属于结果未知，退役旧请求并在新鲜资料页上只读复核，不盲目再滑、不伪称成功。同步 REJECTED 若已观察派发边界且没有终态回调，保守归 UNKNOWN。未知结果取得独立资料页证据后仍无唯一 ID，沿原安全返回，不新增身份终态或持久化规则。
- 两条资料页路径共用原 GestureApi 提交/结果解释，原事务仍持有完成/未知状态；每次重试由原观察入口重建节点树、视口、执行上下文和请求 ID，原窗口/代次/租约检查、唯一真实成功滑动预算、BACK 安全门禁、轨迹及配置不变。增加私聊回调等待上限，沿用招呼现有 8s；超时撤销原命令后重新读取。结构化 `IDENTITY_PROFILE_SCROLL_RESULT` 记录动作、任务、窗口、代次、分类与后续操作；超时仅记录原请求已知证据，不用后来窗口冒充故障现场。未重构头像点击失败/身份归档/返回策略；这些链路仍需后续阶段联合验收。
- 现有 `MomoIdentityProfileRecoveryTest` 增加共享生产分类与退避断言，保留原退避和 BACK 检查，并加入 identity/recovery 能力证据映射，不新增黄金闭环。不是 Android 实际回调、完整黄金业务复现或真机证据；完整故障注入待第四阶段。CI PENDING；设备 NOT_RUN。

## 18. 身份采集统一恢复专项 第三阶段（身份结果与原业务返回）

- 基线 `6062bd23b8afb018a0b01cb316f6c78f335522de`，第二阶段 CI 46749272334 成功。复核私聊普通行/详情启动、招呼原行及共享 BACK。原普通私聊回接使用无锚点布尔信号，资料页无 ID 时不发布返回证据，解析器确认但 resolver 失败时又可能发布误导性的成功结果；招呼 resolver 暂不可用被归 AMBIGUOUS，BACK 被拒可能重复归档，弹层消失可能提前返回列表。
- 复用 `MomoIdentityVerificationResult`，完整最终资料页扫描中的多个不同显式 ID 为冲突，缺失/解析存储异常为 RETRYABLE。私聊缓存仅写真实 verified ID，明确冲突进入原隔离缓存；返回导航收据与身份结果原子交接，普通行精确锚点消费，观察详情来源可在原返回证明成立后重新绑定同一 visit 并重试，不授予昵称业务准入。明确冲突在普通私聊超时降级前通过原拒绝会话安全返回链处理；观察详情冲突也复用该返回链，要求原 visit、窗口、租约及独立页面证明。招呼保留已完成读取结果至原行验证，BACK 拒绝不重新解析或归档，弹层关闭后未完成读取则先续读；原行确认后按结果进入现有重试隔离或后续行点击安全门禁。招呼冲突仍使用既有行延期策略，不写成功/计数，不变更持久化。
- `IDENTITY_PROFILE_RETURN_VERIFIED` 记录原来源复核及身份结果，非回复/计数证明。共享组件回归增加结果分类、resolver 异常、精确锚点/一次消费、陈旧完成与缓存隔离断言；私聊现有黄金闭环补入详情来源返回但 ID 可重试、新窗口代次重绑定、同 visit 保留及无提前读取断言。未替代 Android 实际 BACK、完整故障注入或真机证据。头像点击失败与资料页手势结果的组合场景、招呼完整回接和实际故障证据关联仍待第四阶段联合验证。CI PENDING；设备 NOT_RUN。

## 19. 身份采集统一恢复专项 第四阶段（组合故障与证据关联，部分工程证据）

- 基线 `5672b44a05e0472f6648ff7b9b10dfa72ae20b04`；第三阶段 Freedom CI 46753649627 六项通过。两条头像入口统一复用既有资料页动作终态分类与原 GestureApi 终态仲裁，旧回调不得结算新选择；明确未执行使用原有重试/延期，未知执行保留原事务等待独立页面证明。保留原窗口、租约、定位、BACK 门禁、手势参数和业务计数；头像结果增加原动作 ID/窗口/代次结构化记录。
- 原节点树捕获前的触发序号传至既有 FIFO writer，只与相同序号、任务、窗口和代次的保留事故匹配；未匹配不借用同窗口其他事故的截图。独立事故即使结构相同仍可在原预算内分别取证。未增加截图或导出入口。
- 原 MomoIdentityProfileRecoveryTest 补入头像拒绝、陈旧回调、未知执行、资料页拒绝及重试、原身份一次性返回收据组件场景；招呼黄金入口的共享 Runtime 夹具补入返回列表但未确认详情时禁止读取和发送事实写入的断言；RunDiagnosticsStabilityTest 补入同窗口不同事故的节点/截图关联及未匹配序号反例。三条原黄金入口及原断言保留，不新增测试文件。
- 自动化 PENDING；设备 NOT_RUN。组合场景仍为组件与平台证据夹具，未证明真实 Android 派发、招呼从资料页返回到真实发送及计数的同一完整轨迹，也未证明实际故障现场截图和节点树均保存。不得据此晋级正式验收。

## 2026-12-03 私聊相册导航准入退化（批次 A）

- 事故 PP-20261203-ALBUM-A：15:24:32 目录点击提交后阶段先进入 WAIT_FREEDOM，实际目录仍在，页面归属失效导致手势延后及恢复等待；真实设备日志另有相册选择器准入延期。基线 `d892363cea8d42a9839f69482d6759ed04bf82de`，基线 push CI 成功。正常来源为前述已验收私聊媒体闭环；不提交原始敏感日志。
- 修复：排队期间保留当前命令的精确来源页观察资格，仍须现场结构、窗口、代次与事务验证；命令结算后取消来源资格。仅现有同任务 READY 恢复通知可取消明确未提交的导航准入退避，持久化失败和不确定结果不取消；不授权写入，不改变正常节律、发送结果核验或图片→拦截顺序。
- 回归映射：既有 `MomoPrivateFollowUpRecoveryTest` 增加排队来源阶段、明确延期后的 READY 唤醒、回调结算及未知结果/检查点失败负向保护；组件级证据，不替代真实页面、手势和媒体闭环验证。CI PENDING，设备 NOT_RUN。图片发送确认缺陷另归批次 B。

## 2026-12-03 私聊图片结果确认退化（批次 B）

- 事故 PP-20261203-IMAGE-B：真机异常节点树 15:24:52.276，列表 44 行，己方图片索引 42，系统提示索引 43；原尾部普通消息与末行图片硬条件均拒绝证据，导致拦截待办未启动。原始文本及节点树不入库；发送前实际行数未记录。基线 `6768b4478d43efb7cc960dbb863665c562b36b0d`，CI 47062254669 成功。
- 以原事务、窗口、会话、派发凭证、发送前追加边界及唯一己方新增图片为准；仅明确识别的发送前尾部系统提示可提前边界；可见旧边界冲突、候选不唯一、候选之前存在未知索引或状态不明均不得确认/盲重发。保留原发送状态判据、视觉复核、重发门禁和成功持久化后才启动拦截的顺序。无平台稳定消息 ID 的不可见历史重排仍有证据限制；不新增滚动操作。
- 回归映射：现有 `MomoPrivateFollowUpRecoveryTest` 增加匿名结构夹具、非尾部并发文字/对方图片、发送前系统提示、旧消息/歧义/边界冲突/缺口/错会话与发送状态保护；既有 `PrivateMessagesGoldenClosureTest` 继续保护图片确认后账本与拦截顺序。CI PENDING，设备 NOT_RUN。完整取证预算及异常原因专项归批次 C。

## 2026-12-03 私聊故障原因与现场证据（批次 C）

- 基线 `f241587e5dbbb8d8b328b6f7d395a76adb6e1e5b`；批次 B 架构、动作安全/业务闭环及两个 APK 构建任务已通过。事故 PP-20261203-IMAGE-B：核验失败原因原先合并为 UNKNOWN_IMAGE_RESULT_NOT_CONFIRMED，显式子事务采集也可能关联到附近的其他告警；早期低优先级告警可消耗全部 WARN 事故和节点树配额。
- 图片识别器在原有拒绝分支产生稳定原因码；真实子事务第一次及持续失败使用统一 typed ingress、独立精确 trigger sequence、匿名事务关联及现场窗口，复用原有截图/节点采集和导出。只读重检不改变业务结果或权限；截图失败与节点缺失仍明确标注，不将其他页面冒充现场。
- 保留原有总配额（WARN 16、节点树 16、截图字节上限与 worker 不变），其中各 4 个 WARN/节点树名额不允许低优先级上下文耗尽。原先已存在截图字节保留策略。本次不承诺设备不可用、同优先级预算耗尽、进程强杀或截图忙时百分百捕获；匿名 first/persistent 事件不伪造恢复终态。
- 回归映射：`MomoPrivateFollowUpRecoveryTest` 校验实际拒绝分支与正常成功；`RunDiagnosticsStabilityTest` 校验 20 个早期 context 告警后仍保留 4 个 UNKNOWN 故障截图及精确节点链接、总上限不增加。CI PENDING，真机 NOT_RUN。

## 2026-12-03 消息拦截准入退避续接（批次 D）

- 基线 `09d4f13e4aaa8079e97acda0926efa8494d1d845`，CI 47066511650 成功。真机 ZIP 164737-798：16:46:24.175 入口明确 DEFERRED_NOT_READY，READY 后仍等 2.275s；16:47:21.946 返回命令 CANCEL_BEFORE_PLATFORM_DISPATCH（25→26），READY 后仍等 2.258s。两次均最终完成，非图片结果确认阻塞。
- PP-20261203-INTERCEPTION-D：沿用现有父事务 READY 唤醒入口，仅 DEFERRED 或协调器确切页面代次派发前取消回执退回源阶段并退休准入退避；普通 CANCELLED/FAILED/REJECTED、检查点失败和正常完成保留原核验及节律。READY 与回调竞态保留同一步只读通知；重新观察页面、重新定位、租约与检查点原位校验，保留开关已开启证明。使用批次 C 统一故障取证入口，不新增导出。
- 回归映射：`MomoPrivateFollowUpRecoveryTest` 增加 3 个现有父事务回归场景：入口明确未派发与 READY、确切派发前取消返回及 ON/旧回调保护、未知平台结果与 READY 竞态隔离。CI PENDING；真机 NOT_RUN。未改变页面指纹/手势算法/全局节律。

## 2026-12-03 冷启动检查点恢复与启动准入衔接（批次 E1）

- 基线 `2e06d09555013984e1175eb87ce3b53725b882a9`，CI 47072944572 成功。事故 PP-20261203-COLD-CHECKPOINT-E1：真机 ZIP 171933-140，事件124（17:18:05.157）恢复双快照/租约已确认，125 原视口连续，126 历史待复核行7个且允许行级隔离，127 可操作未读1个，130 列表样本完成；其后直到用户停止未发现自主业务手势。无启动工作区确认日志；内部静默门禁状态未直接记录，故障归因为源码链路推断。
- 冷启动加载检查点时未建立普通页面选择启动意图。恢复列表的交接分支原先以该意图作为启动验证条件，造成先处理一次列表而后续观察仍受未确认启动门禁阻挡。修改为依据原启动协调器的未完成工作区状态及适配器既有能力，恢复成功后交回原三次新鲜快照验证，已完成启动验证的运行时恢复与不支持该能力的兼容路径保持原流程。保留检查点、租约、游标、历史未决行和所有写入门禁；不重置启动点击额度、不修改页面指纹或节律。
- 回归映射：`PrivateMessagesGoldenClosureTest` 的 `verifyColdCheckpointRecoveryRestartsPendingStartupProof` 使用真实持久化检查点装载入口、生产恢复/启动/私聊动作链和现有调度夹具，验证双快照及租约后不提前采样/点击、三次验证后采样回调续接原未读会话点击、既有处理记录及收据保留、无重复标签导航或虚假业务确认。CI PENDING，设备 NOT_RUN；E2 静默门禁专项及 D2 应用 READY 续接保留待修，不在 E1 中改动。

- E1 CI 修复：47076604972 架构与两个 APK 构建成功，业务组失败于冷启动回归第1712行（80步未到恢复成功）。测试使用 FIFO，恢复调度器先登记下一退避再请求0ms观察，FIFO 会反复提前执行后续退避并替换前一观察；改用现有延迟优先夹具，保持80步与全部业务/安全断言，补充阶段及日志诊断，并与 AppCompositionRoot 的 `pageSelectedStartup=true` 对齐。不修改生产逻辑或 CI 门禁。新 CI PENDING。

## 2026-12-03 启动静默阻塞持续恢复与精确现场取证（批次 E2）

- 基线 `789e4815f1fff9f806280998cdf527638da6aa23`，CI 47080329862 全部必需检查/发布通过。承接 PP-20261203-COLD-CHECKPOINT-E1：原启动 gate 只依赖首次 intent，已开始但无待执行回调时无法续接；连续变化但单次合法的稳定快照也未消耗既有有限重检预算。取消后的旧定时回调可能清掉新任务句柄。保留 E1 正常交接，只有新鲜普通列表/现有租约、无其他任务/恢复门禁时才由原启动验证器接续；不重置实际导航额度，不复用历史节点，保留三次稳定证据、既有300/400/900ms节律与75次预算。预算耗尽进入原检查点持续只读恢复，未取消用户停止门禁。
- `PRIVATE_STARTUP_BLOCKED` 记录 UNKNOWN_STARTUP_CONTINUATION_LOST / UNKNOWN_STARTUP_PROOF_EXHAUSTED、实际阶段/次数/租约及新鲜窗口身份；通过批次 C 的精确 trigger sequence 捕获节点树及原统一 Incident 截图；无可信窗口时明确缺失，不补用其他页面。无独立调度器、看门狗、取证导出或资源配额变更。
- 回归映射：既有 `PrivateMessagesGoldenClosureTest` E1 场景原样保留，并复用同一真实检查点夹具注入取消回调及76次持续结构变动，检查错误诊断、旧回调隔离、原预算耗尽后恢复、无提前点击、无虚假完成、持久记录保留、无重复标签导航，最终原业务点击。CI PENDING，真机 NOT_RUN。范围仅私聊启动准入及其列表检查点交接；招呼/浏览使用独立已有启动和恢复所有者，不改动；不声称全仓所有静默返回已覆盖，D2 仍待施工。

## 2026-12-03 目标应用 READY 与私聊子事务续接（批次 D2）

- 基线 `1a014d239ebbc4a756b5007086e743484159da3b`；CI 47081942764 成功。承接真机 ZIP 171550-691：17:15:34.286 入口 DEFERRED_NOT_READY，34.682 目标应用 READY，但父 routeRevision=1 未变化，直到36.417才重新提交（额外1.735s）。原统一入口调用 `inspectRecoveryReadiness()` 后丢弃返回值，仅请求普通观察；D 的精确任务路由恢复通知没有产生。
- 复用统一入口已存在的 ownedNestedPage 证明和 Android 只读 readiness；前后窗口一致、原 READY route 与确切 lease 仍有效时，传递独立 `targetAppReadyForPrivateFollowUp` 信号，业务仍检查当前 child/租约/接触/恢复门禁，复用 A/D 的 `onPageRouteReady()`，只解除明确未派发的图片导航/拦截准入等待。未知发送结果、已派发动作、检查点失败及正常节律保持原规则。不修改 routeRevision，不生成虚假 PAGE_RECOVERY_HANDOFF；日志 READY_OBSERVATION_WAKE 区分 TARGET_APP_READY/TASK_ROUTE_RECOVERED。没有新增调度器/指纹/操作许可/导出路径。若原窗口或租约变化，走原只读观察和任务路由恢复，不伪造同路由信号。
- 回归：现有 `PageRecoveryHandoffTest` 验证不变化 route 内真实 READY 与错误 Activity/窗口/代次/包名/模式/替换租约/路由变化/用户停止的隔离；原 `MomoPrivateFollowUpRecoveryTest` 继续保护图片/拦截 deferred-only、未知结果、开关状态及持久化门禁。CI PENDING，设备 NOT_RUN。D2 不扩大其他业务即时唤醒范围；新鲜 READY 是观察提示而非几何可用性保证，后续仍须通过实时定位和原有手势门禁。

## MS-04 / MS-07 历史消息段真实组合回归

- 基线 `613dffdf8fed7e69b6836145a31cf57443b74746`：Freedom CI 47190193650 的架构、全模块测试、签名构建及发布 job 均 success；CodeQL skipped，源码导出 47190193683 success。
- 在现有 G-PRIVATE / G-GREETINGS 主入口内扩展原详情恢复夹具：从已确认第一段与未开始第二段的原始账本出发，接入生产 AiReplyDraftCoordinator、真实运行时恢复、原请求/招呼行联系人关联及租约验证、实际分段输入、发送收据写回与业务完成回调。保留前缀、旧采样、OCR 暂态失败、人工输入冲突及最终收据幂等断言；私聊检查点和计数，招呼发送事实及拒绝返回后的续接均走现有生产逻辑。
- 证据级别：组合回归，Android 输入/发送、读取及账本使用测试夹具；不等于真实平台手势、真机安全返回或完整下一目标处理。两条既有黄金入口继续作为能力门禁，不增加平行入口。
- 本次自动化 PENDING，设备 NOT_RUN。历史事务的所有非 CREATED 后续段状态、实际设备重启与返回后列表推进仍需独立证据，不能仅凭本组合回归宣称专项最终通过。

## 2026-12-04 MC-A 公共消息采集事务正向归属契约

- 基线 `fa472980860210ba522c13679a93ef9b789b5efa`，Freedom CI [47206525646](https://github.com/ttiaogou/FRDM/actions/runs/47206525646) success。真机诊断 20261204-133256-946：13:32:20，正式正文已命中而后续共享消息外壳的非目标结构进入 UNKNOWN，阻断普通 OCR。事故截图由用户补充，导出未关联现场 Incident。
- MC-A：在既有 MomoChatRowCandidatePolicy 内取消专项展示渲染器排除路径；完整可见、层级一致、无正向正文/媒体/候选/OCR 证据的行统一为 NO_CHAT_MESSAGE_OWNERSHIP，不依赖卡片子型、标题或按钮文字。正式消息、方向、已识别媒体、候选证据冲突、不可见及不完整观察的保守边界保留。无新增事务/调度器、手势、页面指纹及发送安全修改。
- 回归：现有 OcrProtectionTest.positiveMessageOwnershipDoesNotDependOnPresentationSubtype 调用真实生产分类器及有效末行解析，覆盖共享外壳的正式正文、两种非目标结构、正式正文/媒体证据未决、裁切/采集不完整、缺父节点及重复路径。归属 G-PRIVATE/G-GREETINGS 共享采集；既有主入口、测试断言和 CI 保留。新增测试 CI PENDING、设备 NOT_RUN；未声明完整业务闭环已恢复。
- 后续 MC-B 至 MC-G 仍须核验公共消息批次、OCR 兜底、文案过滤、草稿/发送证据、重复故障取证及主闭环组合回归，不在 MC-A 提前修改。

## 2026-12-04 MC-B～MC-E 公共消息采集完整契约治理

- 基线 `9a4b3b939ee46fbf2d10bc9b36c7fec597b92b66`，Freedom CI [47279218558](https://github.com/ttiaogou/FRDM/actions/runs/47279218558) success。承接 MC-A 实际事故 20261204-133256-946；既有完整非目标行已从消息序列排除。有效末行/相邻/完整性使用同一正向序列，原始索引仅验证观察覆盖（真实缺失、重复及 UNKNOWN 仍阻止不可靠的最新消息决策）；完整有效末行几何契约由批次统一提供给视觉上下文及严格换行发送证明。
- MC-C：删除 Runtime 在只读 OCR 前对未决末行的额外阻断，保留 OCR 后的实际最新目标、窗口、身份、代次、租约和发送证明；修复无正式容器时补充候选未采集的路径。补充 OCR 仅允许完整可见、确切消息正文分支中的单一非交互 TextView、同根头像/方向及无竞争正文分支；不枚举卡片内容，不将标题/按钮或无归属文字直接送模型。
- MC-D：正式正文的同根方向归属证据贯穿节点正文、OCR 目标、候选解析及缓存；已确认正文不以按钮词、时间格式或同形系统文案作反向剔除，显式系统消息、未确认归属、OCR 质量和视觉防护继续保留。OCR 投影依单条消息证据验证，独立正式节点正文不因另一行 OCR 而丢失；被 OCR 采样或作为 OCR 目标的行不能缺投影降级。
- MC-E：草稿、视觉延期及严格换行发送证明共享有效末行；发送确认仍要求已确认消息归属、原新消息差分、方向、时间、正文哈希及回调/收据门禁。保留原实际 UNKNOWN 后置重检。未改变页面指纹、输入/手势算法、OCR 引擎、默认配置、恢复节律、持久化契约或业务计数。
- 现有 OcrProtectionTest 正向归属用例扩展单一补充正文、竞争分支、按钮及无头像拒绝，增加正文与 UI/系统同形文案及分类探针保护；现有 G-PRIVATE 主入口验证中间/末尾非目标行、混合节点/OCR 证据、缺投影与观察缺口；G-GREETINGS 主入口注入实际 Runtime/Coordinator 的未决末行，验证正向正文仍启动 OCR，只有确定最新有效消息时进入草稿，不提前返回/计数/写收据。均为生产组件及组合夹具，CI PENDING，设备 NOT_RUN。MC-F/G 统一故障取证、完整黄金回归及真机复核仍待施工。

## 2026-12-04 MC-F/MC-G 公共消息读取故障取证及闭环回归

- 基线 `d0c1a3d9e1e64b6b2c6e7387843418ae02a547e6`：Freedom CI [47281911604](https://github.com/ttiaogou/FRDM/actions/runs/47281911604) success；源码导出 success。故障来源 20261204-133256-946（13:32:20 消息准入阻塞仅有 WARN 文本、无 Incident 现场截图）；用户另提供现场截图，原导出仍缺证据。保护能力 G-PRIVATE/G-GREETINGS/ocr/diagnostics。
- MC-F：公共 Runtime 在实际只读复核/末行结构阻塞、或稳定视觉延期仍未准入且快速重试耗尽时输出显式 AI_MESSAGE_READ_BLOCKED。首次复用已有精确页面故障入口，按当前任务、访问令牌、运行代次、窗口与哈希观察标识关联；正常 OCR 等待及有效非目标结构不产生故障。重复独立采样合并同一 Incident，跨原30s重检节拍保留连续次数（不延长截图或节点关联时间窗）。新鲜有效读取才输出 READ_ADMITTED；访问退役为 INTERRUPTED，不伪造草稿、发送、完成或计数。节点/截图复用现有资源门禁、精确序号及同窗口/租约保护，缺失如实记录；不新增导出入口，不承诺系统捕获必然成功。
- MC-G：原 G-PRIVATE 故障夹具验证私聊 OCR 失败事件绑定、无计数/回退、用户停止与过期回调隔离；G-GREETINGS 原正向 OCR 夹具验证非目标结构无故障、真正未决结构触发诊断、同一观察去重、独立观察合并、恢复后草稿才进入原业务入口；RunDiagnosticsStabilityTest 验证原序号截图与节点关联、连续重检单一 Incident、不同窗口/代次/访问禁止结案。保留 MC-A～E 全部既有断言，复用原三条业务闭环及 CI 门禁，未新增测试文件。组合/组件夹具不等于真实 Android 截图或真机完整业务；本批 CI PENDING，设备 NOT_RUN，待完整门禁及真机复测，不标记 PROTECTED。

## 2026-12-04 SEND-02 / SEND-03 公共文本发送事务修复（第一次原子提交）

- 基线 PP `31cc0178a9303928c7ef96fd2c4d495927ae36a4`，Freedom CI [47283703704](https://github.com/ttiaogou/FRDM/actions/runs/47283703704) 与源码导出 47283703773 均 success（基线，非本次提交结果）。故障证据：20261204-151148-219 真机导出，15:10:54.764 发送首段手势 DEFERRED/NOT_DISPATCHED，原事务已记 SENT_UNCONFIRMED，随后只读核验 UNKNOWN；输入框仍有草稿。SEND-01 Activity/窗口就绪准入、SEND-04 故障截图及节点树专项缺口留待第二次提交；本批不改门禁。
- 真实文本发送端口明确区分队列接受与手势终态。队列接受保持原持久 SENDING，等待期间新消息观察不得确认、计数、超时转 UNKNOWN 或重发。确切同事务/原代次/原租约的 NOT_DISPATCHED 通过原 SENDING→PENDING_SEND 转移与既有 PendingSendControl 重检通路；两账本按原身份与状态写入和回读，失败继续有界退避且不提交。恢复时复核当前草稿、会话/窗口、实时发送控件及原写授权，保留原文本、分段、模型请求、历史收据。已派发终态仍须新鲜发送证据；派发未知保留 UNKNOWN 与原只读核验，旧/重复回调不得修改其他事务。崩溃前没有持久明确未派发证据时仍不重放。
- 日志使用既有 SEND trace，新增 MESSAGE_SEND_QUEUED/SENDING，明确未派发输出原 MESSAGE_SEND_DEFERRED/NOT_SUBMITTED 并关联 attemptId，账本未复核显式记录；不另建日志或取证入口。独立图片发送链路 MomoPrivateFollowUpController.submitPrivateFollowUpStep 已在无真实 sendAttempt 的 DEFERRED 返回原阶段，MomoSocialAdapter.sendFreedomImage 仅由 onPlatformDispatched 记录尝试；保留已有图片门禁与回归。本批不修改图片业务。
- 回归映射：现有 G-PRIVATE/G-GREETINGS 主入口共享 GoldenRuntimeFailureInjections.verifyDraftChunkRecovery，新增实际 Coordinator 异步 NOT_DISPATCHED、队列期间连续观察、账本状态、原草稿保留、READY 丢失、输入不可见/人工编辑、恢复后重定位发送、重复回调、真实终态后收据，以及异步 UNKNOWN、停止后旧回调隔离。保留所有旧用例及转移断言；没有新增测试文件。CI PENDING，真机 NOT_RUN；本批组合回归不冒充 Android 实际派发或设备验收。

## 2026-12-04 SEND-01 / SEND-04 文本发送精确准入与故障现场取证（第二次原子提交）

- 基线 PP `930c30610a30798eadfe4cef5aa6e8b551b66202`，第一批 Freedom CI [47291702391](https://github.com/ttiaogou/FRDM/actions/runs/47291702391) 与源码导出 47291702401 success。原真机导出 20261204-151148-219：序号 6708，窗口 3725，Activity 未确认，通用最终派发门禁拒绝；6711 附近明确 NOT_DISPATCHED。故障截图/节点证据缺失。保留第一批 SENDING/PENDING_SEND 与真正 UNKNOWN 的原状态保护。
- SEND-01：MomoDraftTransactionController 复用唯一文本发送控件解析，在首次提交及实际平台派发前重新确认原聊天标题、确切窗口/代次、原租约、完整草稿及唯一发送控件/有效边界一致；不持有 Android 节点。MomoSocialAdapter 的原媒体命令能力槽复用为单一精确命令能力（沿用内部类型和文件名），文本命令专用分支必须通过现有 popup/独立遮挡检查、原聊天详情指纹和实时目标证明，才向原 TargetAppReadinessController 提供事务子窗口证明。普通观察、错误命令、其他模式、其他窗口/代次、租约或文本/控件变化均不得继承。没有取消 Activity 检查、赋予全局 READY 权限、推断 Activity 或变更手势算法/坐标/节律；原 Android Activity 只读恢复继续运行，明确未派发仍由第一批现有恢复机制处理。图片、拦截及浏览规则不改变。
- SEND-04：实际最终派发拒绝通过现有 Gateway 回调进入既有 MomoSocialAdapter→recordPageAnomalyTrigger→统一 Incident/截图和 text-free 节点链，单命令一次 TEXT_SEND_DISPATCH_BLOCKED，明确 NOT_DISPATCHED，关联 actionId、任务、运行代次与精确窗口。窗口缺失或变化时不以晚到窗口补证；Activity 为空时仅在生产者明确现场物理窗口证据、运行/租约及时间关联成立时允许取证，标记 ACTIVITY_UNAVAILABLE，不授予操作权。原资源限额、唯一导出、证据 writer 不变。该动作故障以命令为键，原 AiSend 请求生命周期仍负责实际业务恢复与确认；不把某次未派发命令标为消息成功，也不宣称不同请求/命令的 Incident 已合并。设备不支持、切页、预算/时限/平台拒绝时保留缺失原因。
- 回归：现有 MomoPrivateFollowUpRecoveryTest 增加私聊/招呼共享的真实命令能力与 TargetAppReadinessController 正反例；现有 RunDiagnosticsStabilityTest 验证缺 Activity 的精确现场截图/节点关联、错误运行代次、窗口/命令/模式/来源、缺失现场拒绝取证。第一批 G-PRIVATE/G-GREETINGS 共享夹具和全部原断言保留，未新增测试文件、未改 CI。该 JVM/组件证据不冒充真实 Android 窗口/控件采集。新 CI PENDING，真机 NOT_RUN；待实际运行确认文本发送、收据与计数、恢复及真实证据导出，不提前关闭事故。

## 2026-12-04 OCR-P1 共享文字读取退化保护（组件阶段）

- 归属 G-PRIVATE / G-GREETINGS 的消息读取及可信文字投影阶段：原始 20261204-163827-454 运行中，正式文字的彩色表面/抗锯齿被视觉保护误判，造成正文丢失或无模型请求延期返回；原始图片不入库。修复仅位于既有 MomoOcrVisualSymbolGuard，保留实际视觉前景保护、原文字投影与全部下游业务准入。
- 在既有 OcrProtectionTest 加入 measuredSurfaceAndInkDoNotErasePositivelyRecognizedText、unexplainedChromaticForegroundStillBlocksHallucinatedOcrText、independentTextLineSurvivesWhileVisualLineRemainsUnverified、absentSurfaceOrInkEvidenceNeverGrantsTheNormalization，覆盖合成裁剪像素→真实检测→真实 token/投影→消息类型与解析；未新增测试文件、未删原断言。8 张原裁剪图隔离检测层前后回放符合预期，不代替完整组件/两条主闭环或设备证明。
- CI PENDING，真机 NOT_RUN；UNKNOWN 与延期边界、历史归档日志及完整主闭环退化注入分别由 OCR-P2、OBS-P1、OCR-V1 处理。不得提前将能力标记 PROTECTED。

## 2026-12-04 OCR-P2 未决消息与视觉延期保护

- G-PRIVATE / G-GREETINGS 读取→草稿准入→合法延期/恢复阶段：UNKNOWN 是未决载荷，不是独立的非文本分类；已分类的视觉尾部必须与同一确认行类型一致，缺失/冲突证据不产生延期证明。保留明确视觉类型、相邻可信前文、两份独立新鲜观察及原返回授权。
- 现有 G-PRIVATE 调用 verifyUnknownPayloadCannotProveVisualDeferral，并以 verifyPrivateOcrFailureDoesNotReturnOrCount(unknownContent = true) 覆盖真实 Runtime 的未决载荷复读及低频只读恢复；G-GREETINGS 调用 verifyGreetingUnknownPayloadRecoversWithoutPrematureReturn，验证无提前延期或账本成功，恢复文字才进入原草稿回调。组件还验证同观察 ID、同采集时间、换 visit、UNKNOWN 中断、分类冲突、OCR 可重试失败不能形成有效的稳定证明；正例保留四种明确视觉类型和可信前文。无新增测试文件、无原断言删除。CI PENDING，设备 NOT_RUN，不将组件/组合夹具冒充完整真机闭环。

## 2026-12-04 OBS-P1 历史收据正常结算的日志保护

- G-PRIVATE 历史发送收据→返回检查点阶段：重复持久收据不要求重复样本归档，当前访问的样本捕获标记不证明实际归档调用或写失败。仅修正日志；原收据、返回门禁、配额、检查点与真正写入故障报告不变，G-GREETINGS 独立最终归档门禁不改。
- 原 verifyPrivateBoundDetailRecoveryIgnoresReasonSpelling(settledReturn = true) 增补历史结算 INFO、无重复样本调用及无虚假 CHAT_SAMPLE_NOT_PERSISTED/CHAT_SAMPLE_CALL_FAILED 断言；原实际计数、收据、检查点与返回保护全部保留。CI PENDING，设备 NOT_RUN。

## 2026-12-04 OCR-V1 集中退化保护及验收边界

- G-PRIVATE / G-GREETINGS 共用 OcrProtectionTest 既有正反例新增生产 OCR 候选→同一正式行合并→有效序列/AI 输入门禁断言；原 UNKNOWN 不回退到旧文字、真实彩色前景保护等断言全部保留。
- G-PRIVATE 原 verifyPrivateOcrFailureDoesNotReturnOrCount(unknownContent = true) 增补新鲜读取恢复草稿入口及真实归档调用无序号/异常的日志与 Incident 断言，原历史 settledReturn 回归检查 INFO 无 Incident，保持无重复计数、原检查点和安全返回不变量。
- G-GREETINGS 原 verifyGreetingUnknownPayloadRecoversWithoutPrematureReturn 增补 confirmedVisual 正例，只有两次新鲜明确 IMAGE 才调用已有延期端口，不将 UNKNOWN 或重复 ID 计为证明。仅组合夹具，设备安全返回须复测。OCR 能力证据映射加入现有 ReceivedGreetingsGoldenClosureTest，三条主入口及原断言不变。
- OCR-P1/P2/OBS-P1 CI success；OCR-V1 CI PENDING，设备 NOT_RUN，完整源码退化变体未重跑。提交后需按原完整 CI、APK 构建门禁及设备复测结论更新验收，不提前关闭事故。

## G-PRIVATE 回归事故：2026-12-05 新运行不开始遍历

- 事故编号：G-PRIVATE-20261205-STALE-LIST-RECOVERY；基线 `a4f0c2c45409ba1b93a8c4ecf2130111bba869a4`，Freedom CI 47397830296 success。故障归档 SHA-256 `852b8dea23721814989e3e7c7b9d30f454f1300591a3c2a1af65299228cbe4b3`；三次启动均出现旧检查点 ORIGINAL_UNKNOWN_STILL_BLOCKED、列表已识别但禁止滚动/点击；原始归档不入库，安装 APK SHA 未核验。
- 根因：新运行重置执行器游标，却将未归一化的旧检查点及服务重连语义提交给恢复验证器；旧视口 UNKNOWN 可能要求重新定位才能解除，而恢复门禁又禁止定位。
- 修复：新运行使用同一执行器归一化后的记忆检查点与 NEW_RUN_MEMORY 来源，重新建立只读双快照计划，不重用旧计划；历史可识别 UNKNOWN 转入既有待复核行 ledger，不视为 READ 或完成；上一轮无身份/几何异常重新采集。真实服务中断的同一接续代次保留完整检查点；命名 UNKNOWN 在原有独立完整行条件成立时允许局部定位，即使尚未锁定未读集合；实际选择、返回、发送、计数门禁不变。
- 回归映射：既有私聊黄金入口内增加旧匿名 UNKNOWN、旧命名 UNKNOWN 冷启动运行时故障注入、真实重连接续的负向阻塞和新运行/活跃 UNKNOWN 对照；验证原双样本、租约、工作区稳定采样、真实定位及新鲜行点击，保留发送记忆及命名异常复核义务；不修改原有业务结果断言。自动化 PENDING；设备 NOT_RUN；未证明进程被杀后精确区分用户主动停止与恢复（现有持久化运行授权仅布尔值）。
- 招呼及浏览检查点使用各自页面验证链，未发现本次私聊专属未读 UNKNOWN latch 的直接复用；不改变其他业务恢复契约。无新文件、无持久化 schema 变化。
- CI 47520013480（18b5412）失败：R07 生命周期保护要求既有无参重连启动入口先于两个检查点 reload，新增方法名造成两项架构检测失败；黄金夹具误对普通 ChatListCandidateSnapshot 调用 copy，导致 business:compileTestKotlin 失败，APK 未构建。恢复原重连入口及真实重连语义（新运行仍由 preparePageSelectedStartup 接入）；使用原夹具构造同身份的新鲜 READ 行并增加身份一致断言。未修改架构硬检测、旧断言、页面/动作/发送门禁；本次 CI PENDING，真机 NOT_RUN。

## 2026-12-05：G-GREETINGS 资料页返回动态行键退化（GREETING-PROFILE-RETURN-01）

- 只授权 PP；修复前基线：`43f96a1b5a599765f8cd4218178eb8e9135d6e02`。两份脱敏业务证据来源 SHA-256：`874303340ab5e4c6edf37ee698cca16383867cb9e397037868f83b5466246575`（新招呼插入、原行位移及距离变化）与 `e27825ec6b819ccaae568d0bcef1073cbec4bd8db2051a5cdbd253b163fa44cf`（原行预览变化）。
- 故障：平台身份已确认，返回原列表后内容行键变化，局部查询耗尽仍保留 `PROFILE_BACK_PENDING`，禁止滚动/其他任务，未进入聊天；不写入原始昵称、消息、平台 ID、坐标或 ZIP。
- 修复契约：内容行键仍用于精确快照和账本；同名仅为新只读头像采集候选，重新验证平台身份与原 ID 一致才允许现有安全点击/去重链。可见目标缺失或不完整，复用现有列表滑动；局部耗尽后使用原覆盖回访义务继续遍历，不伪造发送、计数、已处理行或新建不存在的旧键延期记录。
- 组件回归（现有 G-PRIVATE/G-GREETINGS 身份支持入口）：`MomoIdentityProfileRecoveryTest.greetingProfileReturnFindsChangedRowByNicknameButRequiresFreshPlatformId`、`MomoIdentityProfileRecoveryTest.greetingProfileReturnLocalExhaustionPreservesCoverageWithoutFalseProgress`。覆盖位移、距离/预览变化、同名歧义、不可读昵称、不同/缺失身份、持久化失败与覆盖债务；不是 Android 真机端到端回放。
- 交付状态：设备复测 NOT_RUN；构建与回归以该修复提交的 Actions 结果为准。点击来源缺失和 OCR 准入故障另批施工。

## 2026-12-05：G-GREETINGS 点击来源缺失后的目标身份续接（GREETING-DETAIL-RETURN-02）

- 基线：`8cc61d1606348205edc9bccb0f32059c10091ae7`，Freedom CI 47528083544 已通过。脱敏证据 SHA-256：`8d9af79ae92dabe433ebe30ee6bcd46b14f28e6073f59da1afd2caa47ca6ccd7`、`73387523225229e347586cfdce94e2e5482a52601deafb2f4a0c3db1a4e4ea04`、`8184a35fab5e462f3853a2446db10d79751f40772034596b9d0f71e77abb7929`。三次失败均为实际点击、来源缺失、超时、当前聊天指纹通过而 BACK；其中两组另有正常发送收据。
- 修复契约：真实点击来源仍分 VERIFIED/MISSING/CONFLICT；不伪造反馈。不缺证据的正常路径不增加资料页访问；缺失来源且真实派发、手势完成、原平台身份与当前聊天标题/窗口/租约一致时，复用现有聊天详情头像及资料页返回事务，重新读取当前聊天联系人 ID。只有同一子事务的原聊天返回凭证和平台 ID 一致才独立确认目标、进入现有 OCR/绑定/发送确认/返回闭环。明确冲突、不同 ID、过期访问、未派发、错误返回及无法确认的子事务不授权 OCR 或发送。原反馈超时不延长；现有隔离路径及双快照返回仍保留。
- 组件回归：`MomoIdentityProfileRecoveryTest.missingGreetingClickSourceRequiresCompletedDispatchAndIndependentDestinationIdentity`、`MomoIdentityProfileRecoveryTest.greetingDestinationIdentityChildUsesExactVisitAndOriginalReturnReceipt`，归 G-GREETINGS 身份/恢复支撑入口；保留原点击来源、错误控件、手势及返回收据断言。组件回归不是 Android 真机端到端回放。
- 构建及测试结果以本次提交 Actions 为准；设备复测 NOT_RUN。真机仍需验证资料页返回同一窗口 ID、头像目标可用、反馈缺失路径能读消息/产生草稿/正常发送并返回、明确冲突不回复；第三批 OCR 视觉内容准入未改。

## 2026-12-05：G-GREETINGS / G-PRIVATE OCR 区域识别职责冲突（GREETING-OCR-REGION-03A）

- 基线：`c36adf0c39a31cabb662c71743d6ed68182bee06`，第二批 CI 47530627915 已通过。设备故障样本存在混合文字/视觉图形、分离后二次 OCR 已返回一行但被原文字/置信度合并条件拒绝；现场裁剪由用户确认为文字型 Unicode 图形与文字组合。实际两次文字/置信度分项证据缺失，不能断定当次拒绝具体条件。
- 修复契约：现有色彩检测仅定位候选区域，不能自行解释图形。原始混合 OCR 保留；有界复用相同 OCR 通道独立读取无色文字及彩色边缘，验证空间、现有 0.80 置信度和混合 OCR 对边缘字符的佐证，按几何顺序构造投影，不要求独立文字完全等于旧混合结果。原有无色文字精确匹配路径、未知图形防误识别、窗口/方向/消息/发送门禁均保留。已明确识别的 Unicode 封闭文字符号依据确定的字符语义还原，普通图形不作为文字猜测。
- 自动化：`OcrProtectionTest.ocrRegionalRecognitionPreservesTextBearingGlyphWithoutRequiringWholeLineEquality`，`PrivateMessagesGoldenClosureTest` 中共享 `verifyRecognizedTextBearingGlyphProjectionAtModelBoundary`，覆盖分离后文字不一致、低置信度、区域不符、投影篡改、方向未知、普通图形和确切 Unicode 字符；保留原有未知视觉文字误识别回归。两个回复业务共享该生产路径。
- 范围与缺口：现有 OCR 接口只支持行级文本和框，不提供完整表情分类/字符坐标；本批仅对原单行边缘可安全分离形态增加区域证据，复杂中间/多行混排仍需后续审计；不能证明真实插件识别特定图形的置信度。真机 NOT_RUN；异常延期恢复留下一批，CI 以提交后执行结果为准。

## 2026-12-05：OCR 内容失败防活锁（GREETING-OCR-REGION-03B）

- 基线 `4380d09d835443cbf38bfe60296814d8cc31cb9c`，Freedom CI 47534183932 通过。沿用 03A 识别规则及故障来源；未确认的混合 OCR 内容不可当成纯媒体、可信文字或正常无回复。
- 现有 OCR producer 对已完成内容读取分类，提供短期裁剪 SHA-256 与具体失败类别；不记录原文、摘要不输出哈希。插件异常、忙碌、失效、取消无该证据。未通过文字投影的结果不进入识别复用。
- 现有共享消息读取协调器按同 visit、同窗口、完整有效尾部、明确来向与同一裁剪、失败类别独立计数，三次新观测后才允许原有预发送延期；变化、普通 UNKNOWN 或暂态读取清空连续性。私聊保存原未完成检查点后才 Back；招呼沿原行延期及返回门禁；无模型请求、无收据、无计数。下一轮按原有未完成任务/延期规则重访。
- 回归：共享 `verifyUnreadableOcrRequiresThreeFreshExactCrops`；私聊 `verifyPrivateOcrFailureDoesNotReturnOrCount(unreadableMixed = true)`；招呼 `verifyGreetingUnknownPayloadRecoversWithoutPrematureReturn(unreadableMixed = true)`。保留裸 UNKNOWN 与真实 OCR_FAILED 不提前返回断言。现有统一消息读取故障入口记录首次现场证据及后续独立失败；实际截图/节点树、返回及后续轮次真机复核 NOT_RUN。CI PENDING。
