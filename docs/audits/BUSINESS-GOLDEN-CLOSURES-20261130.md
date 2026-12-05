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

## G-PRIVATE 回归事故：2026-12-05 新运行不开始遍历（PP-DEV 增量同步第一批）

- 事故 G-PRIVATE-20261205-STALE-LIST-RECOVERY；PP 来源 `18b541211256d42ef1b33d5de1d032763d13d95b` 及 CI 接续 `43f96a1b5a599765f8cd4218178eb8e9135d6e02`，故障归档 SHA-256 `852b8dea23721814989e3e7c7b9d30f454f1300591a3c2a1af65299228cbe4b3`；PP-DEV 基线 `dc6d60396b6439a1c9dc85886e2d3ec2d4c1c506`，基线 CI 47541600387 SUCCESS。旧 UNKNOWN 视口检查点与重连恢复门禁互锁，导致新运行无法定位和遍历。
- 新运行以 executor 归一化后的业务记忆创建 NEW_RUN_MEMORY 双快照恢复计划，不沿用旧退避；保留具名未决行、未完成会话和发送收据，匿名旧几何证据重新观察。真实同代次服务重连继续完整检查点及旧计划；允许独立完整行支持只读定位准备，原选择、返回、操作权、发送、计数门禁不变。
- PP-DEV 原异步样本归档准入、回调代次隔离、迟到目录封存及调度拒绝处理保留；新运行/重连参数随现有启动回调传递。重连待办仅绑定现有 generation，普通暂停/停止清除。没有新增 owner、文件、持久化 schema、平行入口或修改规范、CI 与架构检测。
- 回归归属现有 PrivateMessagesGoldenClosureTest（private/recovery 能力既有映射）：旧匿名/具名 UNKNOWN 新运行、真实重连接续阻断、现行 UNKNOWN 与新运行隔离；沿用现有启动故障夹具、双快照、独立工作区证明、实际定位及持久化点击意图断言。保留原断言。目标提交的自动化与退化执行 PENDING；Android 真机 NOT_RUN。未证明进程被杀后全部重启场景，不改变 PP-DEV 原运行授权与停止持久化策略。
- CI 47545012041 FAILED：A09 样本启动结构检测 1 项因参数签名变化无法定位；business 1061 项中 9 项失败（8 项原私聊/招呼交接及恢复、1 项未读 UNKNOWN 原视口保护）。接续纠正：保留非页面选择入口原 durable checkpoint 身份及既有游标初始化契约；页面选择的新运行仍用 NEW_RUN_MEMORY 及归一化检查点，恢复详情比较和招呼回接使用同一归一化语义。未锁定集合的活跃 UNKNOWN 仅在存在原已验证视口证据且独立行成立时允许定位，保留无锚点 UNKNOWN 原阻断。A09 同一结构检测仅适配真实新参数签名并增加参数传递检查，原准入断言不降低；旧 Kotlin 测试及新黄金回归不修改。修复后 CI PENDING，真机 NOT_RUN。
- 接续 CI 47545958461：Groups 2–3 SUCCESS，原 9 项业务失败已消除；Group 1 三项失败同源（AiReplyObservationRuntime.pageSelectedStartup 引用 5 > 4）。在既有启动模式分支统一计算招呼启动仲裁与中断私聊游标恢复两个局部决策，保留页面选择/兼容入口原真值关系及异步归档门禁，不增加持久状态或修改架构检测、回归断言；该控制引用从 5 收敛至 4。目标 CI PENDING，设备 NOT_RUN。
- 接续 CI 47546551330 SUCCESS；第一批自动化验收通过，设备 NOT_RUN。

## 2026-12-05：G-GREETINGS 资料页返回动态行键退化（GREETING-PROFILE-RETURN-01）

- PP 来源修复前基线：`43f96a1b5a599765f8cd4218178eb8e9135d6e02`。两份脱敏业务证据来源 SHA-256：`874303340ab5e4c6edf37ee698cca16383867cb9e397037868f83b5466246575`（新招呼插入、原行位移及距离变化）与 `e27825ec6b819ccaae568d0bcef1073cbec4bd8db2051a5cdbd253b163fa44cf`（原行预览变化）。
- 故障：平台身份已确认，返回原列表后内容行键变化，局部查询耗尽仍保留 `PROFILE_BACK_PENDING`，禁止滚动/其他任务，未进入聊天；不写入原始昵称、消息、平台 ID、坐标或 ZIP。
- 修复契约：内容行键仍用于精确快照和账本；同名仅为新只读头像采集候选，重新验证平台身份与原 ID 一致才允许现有安全点击/去重链。可见目标缺失或不完整，复用现有列表滑动；局部耗尽后使用原覆盖回访义务继续遍历，不伪造发送、计数、已处理行或新建不存在的旧键延期记录。
- 组件回归（现有 G-PRIVATE/G-GREETINGS 身份支持入口）：`MomoIdentityProfileRecoveryTest.greetingProfileReturnFindsChangedRowByNicknameButRequiresFreshPlatformId`、`MomoIdentityProfileRecoveryTest.greetingProfileReturnLocalExhaustionPreservesCoverageWithoutFalseProgress`。覆盖位移、距离/预览变化、同名歧义、不可读昵称、不同/缺失身份、持久化失败与覆盖债务；不是 Android 真机端到端回放。
- 交付状态：设备复测 NOT_RUN；构建与回归以该修复提交的 Actions 结果为准。点击来源缺失见下节，OCR 准入另批施工。

## 2026-12-05：G-GREETINGS 点击来源缺失后的目标身份续接（GREETING-DETAIL-RETURN-02）

- 基线：`8cc61d1606348205edc9bccb0f32059c10091ae7`，Freedom CI 47528083544 已通过。脱敏证据 SHA-256：`8d9af79ae92dabe433ebe30ee6bcd46b14f28e6073f59da1afd2caa47ca6ccd7`、`73387523225229e347586cfdce94e2e5482a52601deafb2f4a0c3db1a4e4ea04`、`8184a35fab5e462f3853a2446db10d79751f40772034596b9d0f71e77abb7929`。三次失败均为实际点击、来源缺失、超时、当前聊天指纹通过而 BACK；其中两组另有正常发送收据。
- 修复契约：真实点击来源仍分 VERIFIED/MISSING/CONFLICT；不伪造反馈。不缺证据的正常路径不增加资料页访问；缺失来源且真实派发、手势完成、原平台身份与当前聊天标题/窗口/租约一致时，复用现有聊天详情头像及资料页返回事务，重新读取当前聊天联系人 ID。只有同一子事务的原聊天返回凭证和平台 ID 一致才独立确认目标、进入现有 OCR/绑定/发送确认/返回闭环。明确冲突、不同 ID、过期访问、未派发、错误返回及无法确认的子事务不授权 OCR 或发送。原反馈超时不延长；现有隔离路径及双快照返回仍保留。
- 组件回归：`MomoIdentityProfileRecoveryTest.missingGreetingClickSourceRequiresCompletedDispatchAndIndependentDestinationIdentity`、`MomoIdentityProfileRecoveryTest.greetingDestinationIdentityChildUsesExactVisitAndOriginalReturnReceipt`，归 G-GREETINGS 身份/恢复支撑入口；保留原点击来源、错误控件、手势及返回收据断言。组件回归不是 Android 真机端到端回放。
- 构建及测试结果以本次提交 Actions 为准；设备复测 NOT_RUN。真机仍需验证资料页返回同一窗口 ID、头像目标可用、反馈缺失路径能读消息/产生草稿/正常发送并返回、明确冲突不回复；第三批 OCR 视觉内容准入未改。
- PP-DEV 增量同步第二批：基线 `f38ce509f71c7ad93ffc58f03c13ae6c1372aa75`，CI 47546551330 SUCCESS；PP 来源 `8cc61d1606348205edc9bccb0f32059c10091ae7` / `c36adf0c39a31cabb662c71743d6ed68182bee06`，来源 CI 47528083544 / 47530627915 SUCCESS。保留 DEV 已私有化的身份状态访问与原测试、异步归档及第一批恢复修复；既有组件回归加入四项场景及证据映射。未修改页面指纹、手势参数、持久化 schema 或架构检测。目标分支 CI PENDING；设备 NOT_RUN；未运行独立退化注入。
- 第二批 CI 47547452484：Groups 2–3 SUCCESS，Group 1 两项失败（A03 旧直接 return 行点击调用定位、A04 旧内联唯一行匹配及窗口重绑定位）。接续仅维护原两项结构检测：A03 保留过滤/去重顺序、拒绝终态与恢复例外，定位实际唯一派发调用；A04 保留页面确认→唯一精确行→平台身份→最新目标→窗口重绑→派发的原顺序，新增同名候选仅头像复核、不准直接派发聊天行、同 ID 比较、候选窗口和最终重绑约束。未改生产代码、检测上限、旧行为断言或规范。目标 CI PENDING，真机 NOT_RUN。
- 接续 CI 47547926379 SUCCESS；第二批自动化验收通过，设备 NOT_RUN。

## 2026-12-05：G-GREETINGS / G-PRIVATE OCR 区域识别职责冲突（GREETING-OCR-REGION-03A）

- 基线：`c36adf0c39a31cabb662c71743d6ed68182bee06`，第二批 CI 47530627915 已通过。设备故障样本存在混合文字/视觉图形、分离后二次 OCR 已返回一行但被原文字/置信度合并条件拒绝；现场裁剪由用户确认为文字型 Unicode 图形与文字组合。实际两次文字/置信度分项证据缺失，不能断定当次拒绝具体条件。
- 修复契约：现有色彩检测仅定位候选区域，不能自行解释图形。原始混合 OCR 保留；有界复用相同 OCR 通道独立读取无色文字及彩色边缘，验证空间、现有 0.80 置信度和混合 OCR 对边缘字符的佐证，按几何顺序构造投影，不要求独立文字完全等于旧混合结果。原有无色文字精确匹配路径、未知图形防误识别、窗口/方向/消息/发送门禁均保留。已明确识别的 Unicode 封闭文字符号依据确定的字符语义还原，普通图形不作为文字猜测。
- 自动化：`OcrProtectionTest.ocrRegionalRecognitionPreservesTextBearingGlyphWithoutRequiringWholeLineEquality`，`PrivateMessagesGoldenClosureTest` 中共享 `verifyRecognizedTextBearingGlyphProjectionAtModelBoundary`，覆盖分离后文字不一致、低置信度、区域不符、投影篡改、方向未知、普通图形和确切 Unicode 字符；保留原有未知视觉文字误识别回归。两个回复业务共享该生产路径。
- 范围与缺口：现有 OCR 接口只支持行级文本和框，不提供完整表情分类/字符坐标；本批仅对原单行边缘可安全分离形态增加区域证据，复杂中间/多行混排仍需后续审计；不能证明真实插件识别特定图形的置信度。真机 NOT_RUN；异常延期恢复见下节；目标分支 CI 以提交后执行结果为准。

## 2026-12-05：OCR 内容失败防活锁（GREETING-OCR-REGION-03B）

- 基线 `4380d09d835443cbf38bfe60296814d8cc31cb9c`，Freedom CI 47534183932 通过。沿用 03A 识别规则及故障来源；未确认的混合 OCR 内容不可当成纯媒体、可信文字或正常无回复。
- 现有 OCR producer 对已完成内容读取分类，提供短期裁剪 SHA-256 与具体失败类别；不记录原文、摘要不输出哈希。插件异常、忙碌、失效、取消无该证据。未通过文字投影的结果不进入识别复用。
- 现有共享消息读取协调器按同 visit、同窗口、完整有效尾部、明确来向与同一裁剪、失败类别独立计数，三次新观测后才允许原有预发送延期；变化、普通 UNKNOWN 或暂态读取清空连续性。私聊保存原未完成检查点后才 Back；招呼沿原行延期及返回门禁；无模型请求、无收据、无计数。下一轮按原有未完成任务/延期规则重访。
- 回归：共享 `verifyUnreadableOcrRequiresThreeFreshExactCrops`；私聊 `verifyPrivateOcrExternalInterferenceDoesNotReturnOrCount(unreadableMixed = true)`；招呼 `verifyGreetingUnknownPayloadRecoversWithoutPrematureReturn(unreadableMixed = true)`。保留裸 UNKNOWN 与真实 OCR_FAILED 不提前返回断言。现有统一消息读取故障入口记录首次现场证据及后续独立失败；实际截图/节点树、返回及后续轮次真机复核 NOT_RUN。CI PENDING。
- PP-DEV 增量同步第三批：基线 `0bd0775423f4b82474b86f0a99d7b5a0d7e1c260`，CI 47547926379 SUCCESS；来源 PP `4380d09d835443cbf38bfe60296814d8cc31cb9c`、`9f99e156836766e7b1ae922d8a7c6148239fe258`、`b267641018f288e461f3bd294ba8322c4461705f`（末次来源 CI 47536433646 / 47536433618 SUCCESS）。保留 DEV 的请求级日志回调、统一诊断来源及资源释放/缓存准入边界；共享黄金入口使用 DEV 现有调度夹具，私聊 unreadableMixed 场景归现有 verifyPrivateOcrExternalInterferenceDoesNotReturnOrCount。原测试和安全断言保留，组件回归证据映射更新。未改指纹、手势、默认配置、插件接口、独立观测出口及架构检测规则。目标 CI PENDING；真机与独立退化执行 NOT_RUN。

## G-BROWSE 回归事故：图片阅读完成后返回阻塞（incident-435）

- PP-DEV 修复前基线 `74c99c456cb96f95df4221e934027ce9b9c9713c`，Freedom CI 47548645799 SUCCESS；PP 原返回行为参考 `b267641018f288e461f3bd294ba8322c4461705f`。真机证据：单图阅读完成、IMAGE_READING_SUSPENDED、恢复稳定计数持续 0/2，未提交 BACK；故障截图及脱敏节点树未见展开评论。首次阻断具体布尔条件及运行 APK 对应 SHA 未确认，不推断真实浮窗或具体窗口冲突。
- 用户授权调整评论子业务契约：未触发评论时保留 PP 原详情返回；触发时原丰富度、入口动作收据及安全区域阅读保留，结束后交还同一主详情 BACK，不再要求独立关闭评论或关闭样本。已确认自动打开的同一 visit 仅复用原窗口绑定授权执行主 BACK；用户操作撤销归属；真实未归属遮挡、独立弹窗、旧代次、未确认动作及返回列表位置不符仍由原安全门禁阻断。图片专用正面遮挡判断限于尚待翻阅的图片，不参与已完成阅读的 BACK 或统一恢复样本。视频原返回链不变。
- 现有 AndroidBrowseWorkflowReturnTest 支撑 G-BROWSE：低热单图且辅助活动窗口不可用时走主返回、已确认评论安全滑动至底部后单次主 BACK、评论正文缺失不伪称读到底、实际遮挡及未确认打开不误执行、原位置确认后才继续。旧两次 BACK 契约经授权替换为单次主 BACK；原真实遮挡、滚动结果、操作权限及位置确认保护保留。同步现有 A04 结构检查及能力证据映射，不新增文件或测试入口。
- 目标 CI PENDING；设备 NOT_RUN。夹具模拟一次系统 BACK 返回原列表，不证明真实 Android 在评论展开时 GLOBAL_ACTION_BACK 的行为；必须真机核实。未执行独立退化注入。

## G-BROWSE 动态浏览子业务职责与丰富度采集

- B03 仍使用 `BrowseGoldenClosureTest` 主入口。现有 `AndroidBrowseWorkflowReturnTest` 组合生产投影、普通详情内容解析、无辅助手势窗口、SIMPLE 停留、真实滑动收据与新屏、单主 Back、原列表位置验证。另有同窗口单图与迟到热度用例；`MomoDynamicDetailFingerprintPolicyTest` 覆盖生产投影、部分结构证据和安全视口负例。
- 代表性退化与各阶段 CI 见治理检查点。当前证据来自自动化夹具和真实生产调用点。设备验收见 DB-BROWSE-DEVICE。

| 验收项 | 自动化证据 |
| --- | --- |
| V01 | `productionProjectionCarriesCurrentWindowOnlyForPositiveObservation`、A04 生产调用接线、DB-D 两项组合回归 |
| V02 | `projectedDetailWithUnknownCommentCountReadsAndScrollsWithoutGestureWindow`、`projectedSameWindowSingleImageReadsWithoutGestureWindow`、A04 只读与写权边界 |
| V03 | `projectedDetailWithUnknownCommentCountReadsAndScrollsWithoutGestureWindow`、`anonymousDetailCommentsRemainReadableWhenTitleScrollsAway` |
| V04 | `textContentCountsOnlyClippedBodyAndIdentifiedCommentRows`、`imageContentDistinguishesUnknownCountsAndOverlayObstruction` |
| V05 | `unavailableTextEvidenceSafelyReturnsWithoutClaimingContentEnd`、普通详情解析的加载及跨窗口负例；B03 `verifyAdaptiveContentRetryAndProof`：有界补采、部分评分、完整新屏验证、部分样本不得证明底部 |
| V06 | `lateHeatOpensCommentsWithoutRestartingImageVisit`、`lowHeatWithKnownCommentsDoesNotOpenCommentSheet`、`longImageVisitStillRequiresPlannedSwipeAndVerifiedIndex`；B03 `verifyLateImageRequestBinding`：补齐同 visit 请求、不重建计划、保留已确认游标、拒绝错配请求 |
| V07 | `ownedImageCommentsScrollToEndThenUseSingleDetailBack` |
| V08 | `structurallyOwnedLoadingSheetReturnsWithoutFakingReadingCompletion`、`unconfirmedCommentOpeningNeverAdoptsOrClosesSheet`、评论回调及错误命令范围断言 |
| V09 | `overlayDuringImageVerificationCannotCountOrReplayThePendingSwipe`、`commentOverlayAppearingAtFinalActionCheckBlocksSwipeAndBack`、`commentObstructionRecoveryPreservesTheOriginalImageVisitAndInterval` |
| V10 | B03 主入口的动态内容恢复与视频分支、`productionProjectionCarriesCurrentWindowOnlyForPositiveObservation`、A04 媒体父详情保护 |
| V11 | B03 错误目标与租约负例、A04 真实独立窗口与弹窗扫描断言、动作回调窗口当前性退化 |
| V12 | `commentObstructionRecoveryPreservesTheOriginalImageVisitAndInterval`、B03 `verifyInterruptedImageAndFinalWriteRecovery`：同指纹续接保持原进度，新指纹经双样本确认后退役旧子业务且保留原列表检查点；A06 检查点隔离 |
| V13 | `detailReturnRequiresFreshMatchingFeedBeforeNextScroll`、A06 原位置双样本及重复 Back 退化 |
| V14 | 两项无手势窗口组合回归及 `unavailableTextEvidenceSafelyReturnsWithoutClaimingContentEnd`、`commentObstructionRecoveryPreservesTheOriginalImageVisitAndInterval` 中的质量、原因和访问关联断言 |
