# FRDM-HTA：Codex 连续施工计划书（第八轮审计后的执行版）
版本：2026-12-06 / V2；接续原 HTA-V1，不另立架构或重复专项。
仓库 ttiaogou/FRDM；唯一分支 PP-DEV；审计固定 HEAD 30616947bb73f702b29b846e86dbda107c700cdb；tree 7765fc51e1d5d2be859b1ac825a390ac4974929b。历史 CI 47640696030 SUCCESS（仅该版本）。本计划编制时未再次查询远端；Codex 开工必须核对实际 HEAD。禁止操作 PP 或其他分支、强推和覆盖他人修改。
输入：随包原任务书、A 检查点、B 第1—8轮检查点及逐文件覆盖表、四份规范修订稿。原有规范与 STG/BLR/PSC 的完整验收义务持续有效。本执行版细化施工顺序和旧代码处置，不替代原规范、证据或授权。

## 1. 接手目标与当前状态
A COMPLETE；B IN_PROGRESS：463/463 首次证据覆盖，249 FULL_TEXT待调用链，213 PARTIAL待全文与调用链，1完整核销。覆盖率100%不等于B退出。51项记录不是51个已证实故障，区分缺陷、风险、候选、保留。不要重新从A开始，不再泛审计已经证实的同一问题。旧STG A—E2成果继承（设备待验），STG-F/G/H并入HTA-E/F/G，36对象逐项对应，保留原稳定编号与治理四件套。
最终目标：主业务唯一准入、父事务逐级授权、子事务内部自治、授权连续、结果逐级反馈；统一执行层只校验既有有效授权和真实动作安全；共享实现唯一。迁移与退役同一批完成，不新增正确实现而保留旧错误运行链，不为减少行数删有效保护。完整目标与异常/恢复定义以V1 §2为准。

## 2. 不可突破的施工边界
完整阅读实际HEAD的AGENTS.md、00—15现行分片、ARCHITECTURE、治理规则及四件套、STG/BLR/PSC相关任务和回归保护。四份修订稿上次确认尚未入库；Codex核实实际内容而不是只看文件名。若尚未正式入库，可完成B及无冲突、已授权的独立工作；C/D及依赖新授权语义的变更必须以用户正式规范/单独授权为前置，不能自行覆盖规范。需变更规则时列明冲突、前后文、影响，等待专门授权；不中断无依赖的工作。ARCHITECTURE实际现状在验证后更新，禁止提前宣称目标完成。
保留现有 TaskCoordinator、UiOperationOwnershipCoordinator、TaskExecutionController、UiWriteAuthorization、RunSessionCoordinator、统一观察、手势队列及原子最终派发边界。不得新建平行授权/状态/恢复/识别/调度中心，不扩展命令前缀白名单作为修复，不伪造Activity，不把局部组件存在当任意写权。
仅主业务入口完成准入；已授权的自动、手动、历史、误入子页均依真实归属接纳，错误目标不算成功。冷启动子页无主租约仅只读，不自动返回以取得资格；真正中断恢复依持久意图、停止标记、检查点、新代次及真实恢复证明续接，绝不复活旧租约。正常子页切换保持主租约，触摸/遮挡/不完整证据限制当前动作，不自动否定所属事务。真实离开、停止、代次失效、错窗、服务断开按既有安全规则处理。
不改变未授权指纹（原STG-F明确批准的路径除外）、手势算法/参数、坐标、安全区域、时间节律、默认配置、输入/发送身份、历史搜索、计数去重、持久化和IPC合同、隐私、用户交互。保留真实返回确认、实际平台结果、当前窗口/目标/租约/代次复核与触摸保护。已有检测和有效测试不删除、不削弱。新增文件须明确必要性和无法复用理由。方法、成员、分支、回调等已证冗余且范围已授权时实际删除；整个文件、资源文件、测试文件的删除仍须遵循原单独授权，不把本计划当作新授权。确属全文件废弃且尚未授权，列精确路径、替代和证明、标BLOCKED，不留可运行旁路，不伪报物理删除。外围超出已批准范围的变更先登记裁决，独立继续核心批次。禁止以本专项绕开系统/平台权限及保护。

## 3. B9：本地一次性建立全仓引用索引并完成B退出（先执行，不重复八轮初审）
1. 检查 remote、git branch --show-current、git rev-parse HEAD、git status --porcelain、git ls-tree -r HEAD；如实际HEAD不同，git diff --name-status <审计SHA>..HEAD，只复核改变及依赖受影响部分。工作区有他人修改不得重置。若Codex工作区无授权repo或不能在PP-DEV提交，记录阻塞，禁止换分支假装完成。
2. 以原第八轮清单为输入，核对463条路径（436 Kotlin、6 AIDL、21 XML；路径拼接37355字符、FNV-1a32=b818240c），另纳入实际Gradle sourceSets、Manifest注册、构建、反射、JNI、生成代码、资源、IPC、测试及外部兼容合同；实际树变化用增量记录。一次性在本地建立符号—声明—调用者—接线—测试索引；优先IDE/编译器符号解析，rg/git grep只作候选发现，不以文本零命中证明不可达。不要提交临时索引脚本或大批生成表；在现有专项检查点留可复核路径、行号/SHA和检索命令。例：git grep -n -w 'inspectFeedReturn' HEAD -- '*.kt' '*.java' '*.xml' '*.aidl' '*.kts'；再查 import alias、函数引用::、override、构造、接口实现、注册、默认参数、字符串/序列化、测试fixture、SDK调用。所有旧符号都查声明及消费，不能仅查当前主链。
3. 补读213个PARTIAL的未读范围；249个FULL_TEXT只补必要引用/职责，不重复全文扫描；逐文件REVIEWED/KEEP/REUSE/MOVE/REMOVE_DUP/RETIRE_UNUSED/BLOCKED/N/A，N/A写真实职责和引用理由。核实原STG36对象与四主业务所有正常/手动/历史/误入/冷启动/恢复/交接链。对旧符号优先 B08/15/16/23/27/33/35/37/40/45/48/49/51，其他按依赖归组。确认没有新代码遮蔽旧路径；新增实际问题使用原稳定号或扩展定位号，不无止境扩张审计范围。
4. 每项输出旧符号精确路径/签名/行号，全部生产caller/测试/外部合同，实际新宿主与迁移清单，删除的成员/分支/状态/专用依赖，必须保留的独立安全事实，正负验证命令，处置状态。候选只有在无合法调用或完成迁移且兼容义务明确后才判RETIRE_UNUSED；不以测试引用为自动删除理由。若需外部证据或单独授权，明确BLOCKED原因、影响和解阻条件，非独立阻塞不得跳过主链。已确认缺陷不能用BLOCKED掩盖有条件可实施的工作。B退出：全仓每文件有实质可追溯裁决，全部51条及A/STG遗留映射到施工批次；没有未解释的PARTIAL或FULL_TEXT待核，不要求此时缺陷已清零。独立阻塞可有明确裁决；不能以无法访问全仓却声称全部已审。B只读，无生产修改、无空提交；记录检查点后直接进入符合前置条件的施工。

## 4. 连续施工批次与依赖
每批均为原子可验收闭环；迁移旧调用与删除已证冗余符号同批进行。F是全仓反向核验和剩余退役，不是延期删除所有旧代码的理由。C/D若拆开会造成未授权写入或返回死锁，合并同一个原子提交。以下 B编号均在§5逐项定义，跨批依赖只由一个实际宿主实施，其他批次仅消费和验证，不重复修改。
P0 = B9：完成上节索引及最终裁决。先确认规范入库状态与本地验证能力。
P1 = HTA-C + D核心：B04/06/07/08/14/15/22/26/32、A02/A03、B16/17的执行安全边界。沿现有统一入口→主路由→任务租约→子访问→动作执行，区分route READY与TargetAppReadiness；复用MomoWindowPageFingerprint的窗口代次与结构证据，不新增认证中心。优先修复普通动态详情返回缺Activity导致NOT_DISPATCHED，若E3返回/退避必须同时改则纳入同批，不能提交只撤门禁的半成品。证明四主业务入口/手动接纳/冷启动/恢复/撤权/错窗安全。旧startup/claim与白名单在等效后直接移除。B17需验证原安全释放指针与后续移动边界，不能粗暴打断释放或改变算法。
P2 = HTA-E1：B01/02/03/05/09/13/21/23/25/29/47（B29仅已批准结构范围），私聊及招呼消息区搜索、头像、ID、发送前绑定、回执、历史、返回及交接。子动作条件独立，发送安全不得退化。落实原STG-F已授权指纹工作，复用当前结构投影；完整正常与负例测试。
P3 = HTA-E2：B10/11/12及STG三来源个人资料/动态剩余；继承E2，不重建PersonalDynamicVisit。B11特殊系统BACK和现行规范冲突单独裁决；有真实可安全返回控件和授权才替换；无证据不得盲点或扩大例外。附近未知动态数按原规则跳过可选浏览并返回，不伪造真实数量；附近不采ID。
P4 = HTA-E3/E4 + D结果语义：B18/19/20/24/27/28/30/31/33/34/35/46、A04，公共动态普通/图片/视频/评论/地点、拦截、相册、非敏感弹窗，统一动作事实、恢复与局部结果。B24/19/20/31/34分别来自不同权威事实，不造通用字符串分类中心。复用RecoveryScheduler原参数，不增加固定高频派发。返回后真实父页/位置/计数核验。若P1需结果合同同步迁移，应在P1实现后P4复用。
P5 = HTA-F：B37/38/39/40/41/42/43/44/45/48/49/50/51/36及所有前批旧链复核。独立外围候选只在已授权范围内收敛，否则作明确保留/冲突清单；优先无调用旧接口和实际重复门禁，不能借机全面重构UI、OCR算法、数据/插件协议。B44只读取证，不授写权；必要时与P1/P4共性证据同步。B36/50默认KEEP或BLOCKED，不自动终止升级兼容。完成后列全仓旧符号删除与残留理由，无重复运行旁路。
P6 = HTA-G：集中退化注入、现有架构硬检测、黄金回归、附近回归、APK构建、实际提交SHA CI、真机验收、治理四件套与STG映射。无真机通道标NOT_RUN/待验；不正式核销设备依赖问题。ARCHITECTURE记录实际实现与待验证，不以任务书目标冒充现状。

## 5. B-01—B-51 执行清单（逐项最终裁决，候选非直接删除授权）
格式：编号｜主批次｜预裁决；旧符号/范围 → 权威替代；验证。各行精确路径、固定SHA和行号在同编号原检查点，B9须补实际引用。下列“删除”均以范围授权、引用证明和正负等效验证为先决；整文件另授权。
B-01｜P2（P1共性）｜MOVE：AiReplyObservationRuntime正常详情/搜索/手动接纳中的AndroidRecoveryExecutionGate.assess调用（原12处须逐个分类）→ 已授权访问、当前窗口/局部目标；移除正常链复用异常恢复门禁的分支，KEEP真正恢复和招呼主列表准入。验：缺Activity合法搜索；错窗、触摸、旧代次及恢复样本不足拒绝；未绑定不发送。
B-02｜P2｜MOVE：AiReplyPageEvidence.chatLocatorWindow/windowSessionKey/chatSurfaceKey在普通搜索链的composer/title/绑定依赖 → 现有访问及真实消息区窗口、局部搜索策略；移除搜索专用重复绑定条件，KEEP发送和完整身份绑定。验：输入框/头像暂缺可安全搜索；不完整扫描/错会话/未决发送严格隔离；已读历史规则不变。
B-03｜P2｜MOVE：inspectGreetingChatAdmission/greetingBindingRejectReason对路由、读取的完整绑定重复门禁 → 父访问归属、局部读取、独立严格绑定/发送；删重复admission分支，KEEP未绑定合法导航与真实恢复。验：原目标同窗暂态标题缺失可准备；错ID、换行、跨代/未确认发送不计数。
B-04｜P1｜MOVE/REMOVE_DUP：pageSelectedPrivateStartupVerificationPending/historicalManualDetail允许无主租约详情补claim的普通启动分支 → 主列表正式准入、合法访问接纳或原强恢复；清除普通补领链及其专用状态/回调。验：直接冷启动子页、已选列表未获租约后手动详情均只读不自动返回；已获授权手动/未读/历史可进入；真正恢复保留。
B-05｜P2｜REMOVE_DUP：MomoChatPageSignals与MomoChatPageInspection的hasStableChatDetailFingerprint重复表达 → 现有唯一结构投影，落实已批准STG-F两主两备及扫描一致性；清理重复计算/只为旧路径存在字段（须核实）。验：原结构夹具、遮挡与不完整树、同一页面结果一致；页面身份不代替联系人/发送。
B-06｜P1｜MOVE/REMOVE_DUP：TargetAppReadiness mode例外、transactionChildWindowConfirmed、MomoSocialAdapter命令前缀/ownedNestedPage与MomoGesturePageReadinessInspector按业务重复准入 → 原主租约、合法visit、实时动作安全。逐个迁移nearby、personal visit、评论、相册、地点等，移除重复准入字段/模式/前缀分支及接线；KEEP具体真实命令/媒体目标安全、原位复核。验：四业务子页及动态返回缺Activity；未知/错包窗/遮挡/旧授权拒绝；不是扩大白名单。
B-07｜P1｜MOVE：NearbyBrowseModeRuntimeAdapter.ownsChild/ownsRecoveryWindow混入!isTouchActive → runtime真实访问归属；触摸仅在现有动作guard及取消链；移除归属处触摸否决。验：同页触摸暂停后续接，无重复租约；用户换页/冲突不自动写。
B-08｜P1｜条件RETIRE_UNUSED：AiReplyObservationRuntime无参scheduleInitialObservation、pageSelectedStartup=false旧claim/ensureMessageWorkArea路径；TaskExecutionController/UiWriteAuthorization nullable fixture默认授权兼容 → 已接线页面选择入口、明确测试隔离及真实恢复；同B15反查后删专属旧链。验：实际连接/断开、停止、冷启动、合法恢复；不把fixture默认当生产已证旁路。
B-09｜P2｜条件RETIRE_UNUSED：ReceivedGreetingsChatEvidence三个转发 matchesReceivedGreetingsChatHeader/collectReceivedGreetingsChatWindowEvidence/verifyReceivedGreetingsChatWindowEvidence → AiReplyPageEvidence对应共享实现；若无独立合同迁移引用并删薄壳，KEEP hasOffscreenGreetingChatLocators。验：招呼绑定/窗口与offscreen真实语义不变。
B-10｜P3｜KEEP+MOVE：PersonalVisit.owns的Activity相关同访问代次变化条件、advanceAiPersonalVisit重复mayWrite/return门禁候选 → 已有PersonalDynamicVisit、advanceIdentityProfileCapture、submitPersonalVisitAction及当前真实导航证据；等效后清理旧条件，非重做E2。验：私聊/招呼采ID、附近不采，正确返回、未知数跳过、错窗/错访问阻断。
B-11｜P3｜BLOCKED/冲突：submitVerifiedProfileBackNavigation的dialog.h→performVerifiedNavigationBack (X02) 与02/04规则冲突 → 有真实安全物理组件时走submitPageReturn；证据或授权缺失保持冲突登记，不扩大系统BACK、盲滑或取消现有保护。验：具体弹窗安全关闭和实际父页；无目标/敏感/未知拒绝。
B-12｜P3｜条件RETIRE_UNUSED/REUSE：MomoSayHiProfileScrollPolicy.permitsPendingProfileScroll与permitsIdentityProfileScroll → 现有共享资料结构、精确命令窗口/viewport，保留独立事实；迁移或删无用途旧permit。验：实际可滑范围、位移、身份采集、未派发重试与冲突。
B-13｜P2｜MOVE：MomoSayHiCardListTapPolicy、readiness及adapter归属重复Activity/结构与稳定位置裁决 → 唯一真实卡片结构与统一实时点击安全；仅移除重复准入，KEEP必要稳定/位置。验：正常卡片到招呼列表、未知/不稳定目标不点；不恢复CARD_SUBMITTED返卡旁路。
B-14｜P1｜MOVE：FreedomAccessibilityService窗口变化触发TargetAppReadiness.invalidate后重新业务准入 → 原主任务归属连续、旧窗/坐标/命令失效及新鲜动作安全；不删真实窗口代次事件和Activity只读恢复。验：详情/图片正常切换，真实离开、错窗及旧命令拒绝。
B-15｜P1｜条件RETIRE_UNUSED：ModeRuntimePort.onAccessibilityServiceConnected旧hook及AiReply/AccountBrowse/Nearby adapter override、专属重连claim与无参启动 → RunSessionCoordinator.onAccessibilityServiceConnected实际页面选择链；同B08去旧接线，不删真实服务回调。验：主入口重连、持久检查点、停止标记、冷启动子页。
B-16｜P1/P4｜条件RETIRE_UNUSED：GestureExecutionPort旧2/3/4参默认重载（ACCEPTED推断/丢commandId）→ 当前5参Gateway/AndroidGestureDispatcher实际平台回执链；迁移生产与fixture后删默认降级。验：队列接纳≠派发，首段拒绝、未知回调、真实取消、已执行前缀。
B-17｜P1｜安全风险待核：AndroidGestureDispatcher.dispatchSegment后续段不走首次canDispatch，结合Coordinator取消/drain → 现有执行权与取消边界，按原契约限制撤权后新增空间动作，保留releaseContinuedPointer安全释放；不得改轨迹/算法或把后续段当新业务。验：用户STOP/换窗/旧租约与正常连续动作、真实回执，先验证既有保护再改。
B-18｜P4｜MOVE：Gateway/Dispatcher普通READY对已验证非敏感弹窗关闭可能自锁 → 原安全处置局部动作及统一授权，保留真实遮挡、敏感保护，ACTION_DISMISS与04冲突需裁决；不设通用豁免。验：具体合法关闭真实消失后恢复；敏感/未知/错窗/撤权拒绝。
B-19｜P4｜MOVE：AndroidAccountBrowseWorkflow弹窗仅消费ActionResult.performed并耗尽次数、SystemDismiss候选丢失 → 现有ActionDispatchFact/权威回执与真实关闭验证；退役布尔猜测/未派发计次。验：前置拒绝不耗真实尝试；UNKNOWN不重放；真实失败原预算；物理回退仅已证明未派发且目标仍安全。
B-20｜P4｜MOVE：AccountBrowseRecoveryExecutor.isRetainedObstructionEvidence等reason字符串门禁 → BrowsePageEvidence/PopupEvidence权威结构化遮挡事实；迁移各Workflow消费者后删字符串解析。验：改日志文案不改行为；真实遮挡、消失、未知与错窗安全。
B-21｜P2｜MOVE：ObservedPrivateChatIdentityTarget.sourceWindow要求messageListTarget+inputFieldTarget → 同授权访问及真实采集源窗（现有ChatPageSnapshot证据），移除身份采集不必要composer依赖；KEEP真实联系人和发送绑定。验：输入暂缺时安全采集，错窗/会话/冷启动拒绝。
B-22｜P1｜REUSE/MOVE：AiReplyPageStability.stabilizeConfirmedChatList同Activity要求、MomoInboxPageRecognizer/MomoReceivedGreetingsPageRecognizer薄转发候选 → 现有同窗结构与入口投影，真实异常映射/模块合同必要则保留。验：真实列表anchor同窗可维持，过期/错窗不保持；主入口不放宽。
B-23｜P2｜条件RETIRE_UNUSED：ChatMessagePort默认结构读→普通读、丢isRequestCurrent及confirmedBaselineObservationId重载；ChatDraftInputPort二参sendDraft/默认三参丢callback → 现行MomoSocialAdapter独立结构/OCR/完整终态接口；删旧默认和专属override须全引用证明。验：结构阶段无OCR、过期OCR丢弃、发送排队不算确认、真实回执。
B-24｜P4｜MOVE：MomoInterceptionRecoveryPolicy.admissionStatus正则把部分CANCELLED解释DEFERRED → GestureExecutionCoordinator/既有ActionDispatchFact提供真实未派发事实；迁移拦截回退后删regex，不能把所有取消视为未派发。验：日志文案无关、排队撤销与真实派发取消/未知分离、已执行前缀不重放。
B-25｜P2｜REMOVE_DUP/MOVE：MomoDraftTransactionController.sendDraft同步重复包/Activity判断 → isCurrentDraftTarget及现有新鲜发送目标证据；异步/聚焦后/实际派发前安全复核KEEP。验：合法Activity变化重读，错联系人/用户编辑/撤权/按钮变动拒绝。
B-26｜P1｜待证KEEP/MOVE：ReceivedGreetingsRecoveryRouteAdapter.matches宽谓词与MessageListRecoveryRouteAdapter → 现有权威fingerprint生产者和allowedTaskIds；查所有来源，若上游已严格约束则保留；不能凭宽谓词断言冷启动旁路。验：真正恢复正确路由，错任务/错指纹/冷启动拒绝。
B-27｜P4｜条件RETIRE_UNUSED：MomoImageEntryPolicy.resolve、MomoAlbumSelectorInspector.resolve、MomoAlbumDirectoryInspector.isConfirmed/resolveFreedom、MomoFreedomAlbumInspector完整inspect旧路径 → 实际resolveOwned、selector inspect、resolveFreedomName、ownedSelectionTarget/ownedUnselectedTarget/ownedSendTarget等现行局部方法；区别仍用的selector inspect，逐方法迁移/删旧整页重复准入。验：真实目录、唯一目标、零/单选择、返回发送证据、用户权限弹窗安全。
B-28｜P4｜MOVE：MomoImageSendEvidenceInspector.newImage/confirmedMessageList Activity非空/一致性限制 → 原会话精确窗口代次、原baseline及追加真实图片行证明；退役额外业务Activity门禁而不把UNKNOWN改成功。验：原会话缺Activity仍可凭真实证据确认，错误窗/重复发送禁止。
B-29｜P2/P4｜条件MOVE/BLOCKED：MomoSayHiPageContract.classify、MomoDynamicDetailFingerprintPolicy.videoMatchedPath及detailActivityClass媒体返回条件 → 现有合法访问局部结构证据；真正指纹变更不在既授权范围时单列冲突。验：真实卡/视频/父详情，错页与不完整结构拒绝，不以可见组件替代页面识别。
B-30｜P4｜REUSE/REMOVE_DUP：MomoSayHiListSnapshotRecoveryPolicy独立retryDelayRangesMs默认表 → RecoveryScheduler.readOnlyRetryDelayMs；删重复默认参数表，保持500/1000/2000/5000/10000/30000ms、计数和正常settle节律；必要测试注入合同保留。验：各尝试与封顶数值一致、事件唤醒及隔离。
B-31｜P4｜MOVE：MomoSayHiTraversalState.deferRow以safeTargetFailureReasonPrefix分类，adapter拼接原因/常量 → 当前目标校验的结构化结果；迁移后删前缀控制及专用拼接。验：3次安全预算、证据变化/双样本重启、临时失败与冲突，文案不影响决策。
B-32｜P1｜待证REUSE：RecoveryContext.observeTarget与pageRecoveryVerificationGate.observe双重样本 → 已有acknowledgeVerifiedCheckpoint/shared ResumeReady；仅同一事实确证重复时移除第二裁决，其他必要observeTarget保持。验：真正恢复原双样本、run/checkpoint/observation identity及独立目的地验证，正常访问不套恢复。
B-33｜P4｜条件RETIRE_UNUSED：FeedReturnVerificationPolicy.rootAvailable=false/PAUSE_ROOT_UNAVAILABLE及Workflow不可达消费 → 当前缺root先只读重检，再正常位置确认；全引用证明后删参数/枚举/分支。验：缺root仍等待，真实列表/位置/错误页原行为不变。
B-34｜P4｜MOVE：AccountBrowseInteractionEventClassifier/AccountBrowseInteractionEvidenceClassifier消费programmaticActionLabel、lastGlobalTouchEventOrigin、category字符串 → 既有InputOriginClassifier/ledger、明确动作事实及真实触摸；移除诊断文字控制分支，保留显示日志与未知安全复核。验：未知不升级SELF_INJECTED，真实同期触摸保护，文案变化不影响流程。
B-35｜P4｜条件RETIRE_UNUSED：SocialBrowsePort.inspectFeedReturn/FeedReturnEvidence及MomoSocialAdapter override → inspectFeed/captureVisibleFeedSnapshot/scrollExecutor.isFeedPositionRestored/AccountBrowseRuntime.observeFeedReturn；与B33统一反查后移除仅服务旧接口的DTO/分支。验：真实位置与稳定确认，不降为仅到列表。
B-36｜P5｜KEEP/BLOCKED：OCR旧PluginManager/IOcrPluginService及legacyBinder、两APK的AIDL/Manifest action → 仅证明客户端废弃且无外部兼容义务才退役；服务端旧协议有实际注册，需独立版本兼容授权，保留签名权限与原生资源安全。验：支持版本、签名/IPC、模型/资源生命周期；无授权不删。
B-37｜P5｜条件RETIRE_UNUSED：TaskPolicy.evaluateTrigger/perceptionConfig/recoveryDirective及两策略override、AiReplyTaskPolicyDefaults、专用DTO/enum → 现行任务/恢复/读取权威实现，不把未接线接口重新接入；保留contextPolicy/modelContract及实际registry。验：真实上下文、模型合同、未知任务fail-closed；全引用无合法消费者才删。
B-38｜P5｜REMOVE_DUP候选：NodeSelector.matches/criteria重复逐字段条件 → 现有NodeSelector唯一条件定义，保留短路、诊断逐项统计、anyOf/noneOf、捕获状态、预算与性能；不改变算法。验：全部字段/组合正反例等价，诊断统计/性能不退化；外围范围不明则登记。
B-39｜P5｜KEEP/REUSE待证：AccessibilityNodeInspectionIndex、NodeTreeIndex、AccessibilityHierarchyTree、NodeBoundsHitTester、NodeInspectorOperations等路径与命中重叠 → 现有共享查询仅在等价时复用；单窗/多窗排序、UI展开/隐藏、区域搜索各自合同KEEP，删无独立职责薄壳须证实。验：窗口排序、路径、隐藏、点击命中与诊断一致。
B-40｜P5｜条件RETIRE_UNUSED：OverlayPort.showNodeLayoutBounds/showPersistentNodeLayoutBounds→AndroidOverlayPort override→NodeBoundsHighlightOverlay.showAll/showAllPersistent/showAllInternal及专用状态/资源 → 当前showInteractiveNodeLayoutBounds/showInteractiveAll；保留单节点highlight、交互式检查、快照和层级。验：真实人工检查/清除/窗口排序、无旧生产引用。
B-41｜P5｜MOVE/KEEP：RunDiagnosticsManager.recordLogWithOrigin/RunLogBudgetPolicy.toEvent旧文本推断及现行producer → 原recordInput/recordTypedInput结构化观测；逐producer迁移后移除仅现行重复分类，历史schema v1与LogTextFormatter展示KEEP。验：事故签名、严重级别、连续计数、预算、截图触发、统一ZIP不退化；不新建存储中心。
B-42｜P5｜REMOVE_DUP候选：MomoChatSampleArchivePackager与SessionSampleArchiveRecovery重复manifest/空间/ZIP遍历/回读 → 唯一既有宿主共享封存底层及SessionSampleArchiveIntegrity；正常与恢复生命周期、临时文件/备份/原子替换分别保留。验：正常封存、空间不足、损坏/异常恢复、回读失败不清源。
B-43｜P5｜条件RETIRE_UNUSED/KEEP：MomoChatSessionSampleStore.recordRuntimeLog无canonical run fallback及其预算/计数/消费者；独立event timeline/JSON TXT XML节点树 → 原统一诊断/NodeDumpFormatter；先证合法无关联采集是否存在、格式是否有独立字段/合同；仅无必要重复留存才退役。验：真实样本、故障截图/节点树、历史导出完整，禁止删历史数据。
B-44｜P5（可随P1/P4）｜MOVE：RunIncidentEvidencePolicy.hasWindowOnlyTriggerEvidence/hasPhysicalTriggerWindow及AppCompositionRoot的ACTIVITY_NOT_CONFIRMED分类限制 → 已有真实故障源窗口/代次/run/任务/观察时间证据与统一截图；仅扩展确证同源现场覆盖，不伪造Activity或放宽跨窗。验：普通动态未派发等真实故障可关联截图/树，过期/错窗/错代次拒绝；只读取证不授写权，未封存ZIP不能证明历史事故唯一原因。
B-45｜P5｜条件RETIRE_UNUSED：RunIncidentAiExport.writeSelectedRun及专属Selection/outputDirectory分支 → 现行writeSealedRun与唯一用户ZIP入口；只有全引用及筛选功能/外部合同核查无用途才删。验：已封存源不改、实际用户导出与完整性。
B-46｜P4｜REMOVE_DUP/REUSE：MomoPopupInspector.inspectWithDeadline与inspectBlockingOverlay独立扫描/几何/关键弹窗判定 → 现有Inspector/MomoPopupCandidatePolicy共享底层事实；保留普通探测与严格安全的不同输出、扫描完整性、真实关闭目标；不得用普通探测直接放行。验：聊天内联卡、招呼deck、敏感/未知遮挡、预算不完整、闭环返回。
B-47｜P2｜REMOVE_DUP：MomoChatUiTextFilter与MomoChatMessageTextEvidencePolicy重复规范化/词表，Reader L811双调用 → 现有权威文本规则宿主，共享规范化和词表、明确精确/宽匹配不同合同；不把contains用于已确认正文。验：正式正文含“图片/发送”不误滤，敲敲/通知不送模型、OCR未确认正文处理原样。
B-48｜P5｜条件RETIRE_UNUSED：MomoOcrVisualSymbolGuard.reconcile纯字符串包装及MomoOcrTextSelector.selectPrimary → 已用reconcileWithTokens及真实现行OCR选择逻辑；仅无调用/合同才删，选择器整文件单列授权。验：视觉token、未知符号、原渲染和识别结果不变。
B-49｜P5｜条件RETIRE_UNUSED：OcrPluginInstaller.downloadLatestPluginApk及仅其使用的默认包常量 → 实际downloadPluginApk(packageName)；无调用/SDK合同才删。验：用户系统安装确认、HTTPS、签名/摘要、FileProvider原保护。
B-50｜P5｜KEEP：LegacyRunModeMigration.removeObsoleteSelection、TaskLaunchParametersStore旧设置/URI迁移、EncryptedAiModelConfigurationRepository旧codec、旧个性化值读取 → 当前升级合同，除非明确停止旧版本兼容授权不删。验：旧配置升级、用户数据/默认值与持久安全不变。
B-51｜P5｜条件RETIRE_UNUSED：ic_floating_capture/clear/close/hierarchy/logs/more.xml → 现行浮窗资源；查R.drawable、XML别名、manifest、动态getIdentifier、打包/主题；无引用后列整文件删除授权，不因小资源偏离主链。验：实际菜单、人工检查、导出、图标主题不变。

## 6. 批次验证与交付门禁（Codex 必须实际运行，不只列计划）
开工先读实际CI workflow、Gradle任务、现有黄金入口、架构检测和原STG-H退化清单，形成一次命令表；按真实仓库脚本执行，不凭空假设任务名。每批复用直接相关测试和原架构硬检测；依赖批次完整通过再提交。不能跑的记录命令、错误、未验证影响；不弱化断言、不删有效测试、不新增大量同类文件。必要测试优先现有黄金入口/支撑文件。区分本地实际运行、远端CI与设备证据。
共同正负矩阵：四主业务初次准入/合法手动与自动/历史；错误目标/误入；冷启动子页与未准入主列表后进入详情；真正中断恢复/停止/新代次；合法访问局部组件缺失及缺Activity可继续安全观察/动作；错包错窗、真实遮挡、用户触摸、过期回执、撤权禁止；未派发不计真实尝试，UNKNOWN不重放；发送/ID/去重/错误会话/回执不退化；三来源共享资料与个人动态、附近不采ID及未知数返回；公共动态媒体/评论/地点实际返回原位置，真实父页未确认不推进；原时间退避与事件唤醒。保留三黄金闭环及附近回归。原STG-F/G/H、BLR/PSC保护不重复重建。
G集中退化：在可恢复的未提交工作区临时注入代表性退化（无主租约子页写入、无真实确认即计数、错误窗口派发、撤权后新空间动作、同一回执重复计数、返回未确认仍推进、已知未派发变成功、临时身份失败写永久缓存、真实触摸误判、重复旧入口复活），证明既有/更新测试真实失败，撤销注入、复跑通过，不能把退化提交；保存命令、失败证据、恢复后结果。APK构建及当前SHA全部适用CI实际状态；设备验收需真实设备版本、runID、动作/回执/父页、截图/节点树与统一导出，无法跑明确NOT_RUN，禁止将CI成功当真机成功。

## 7. 旧代码退役的硬交付（每批+P5复核）
为每个旧符号输出：ID｜旧路径/签名｜全部生产引用及迁移去向｜旧调用者实际删改位置｜替代权威宿主/无用途证明｜独立安全/兼容合同｜测试证据｜处置。状态限定 REMOVED（实际diff与反向引用证实）、MIGRATED（须列仍保留的必要入口理由，重复链必须退出）、KEEP（必要性）、BLOCKED（原因/解阻条件）、N/A。候选未证实不能标REMOVED；旧方法仅移动/改名/薄转发或添加新类不算退役；测试或历史兼容引用应分类，不能删测试换零引用。旧入口不再生产可达是退役的必要条件，不是唯一证据。若确有独立合法用途，写清谁调用及为什么不重复，不强求零旧名称。
计量以实际Git tree及diff为准：审计基线436 Kotlin，6,218,419字节；历史比较99f94985f9f5b773bb96fd6ead60462d5287a255→30616947... 净增354行/19,480字节（仅四次提交，不代表全历史）。每批和最终统计生产文件数、源码字节、增删行、净变化、退役方法/状态/分支/接口/资源数与保留理由。若净增长，说明必要新增和相应旧代码退役，不以负行数为唯一验收，也不以源码大小推断APK大小。重点大文件 AiReplyObservationRuntime/MomoSocialAdapter/AiReplyDraftCoordinator/AndroidAccountBrowseWorkflow/RunDiagnosticsManager/MainActivity，不按体积强拆。

## 8. 连续执行与中断接续（不因普通施工事项反复询问）
每批开始记录当前HEAD、规范、前置和目标；只改本批直接相关文件，git diff --stat / --name-status / --check / 完整diff及旧符号反查，实际测试、检查点、一个独立原子提交，不按文件拆分。允许C/D依赖合并。提交前核对远端未变化；通过授权方式提交至PP-DEV，不强推；提交后核对实际远端HEAD和全部变更文件、UTF-8、实际差异、CI。无权限/无真实CI不能伪报提交或通过。审计不造空提交。已完成独立批次及时保存检查点和提交，避免额度中断丢失；未通过的互依赖半成品不得推送，记录实际diff和失败点，不擅自重置他人变化。
在现有专项检查点和治理四件套记录每批：阶段状态、起止SHA、修改/新增/删除列表及理由、旧符号处置、实际测试/CI、设备未验、阻塞及下一批。原任务编号及STG映射保持。新增任务书入库位置若经授权为docs/tasks/active/FRDM-HTA-transaction-autonomy.md，不随意修改AGENTS或旧任务书；也可先使用本地资料包。若额度/对话中断，从最新有效提交及检查点恢复，仅增量复核，不重新制定计划。可独立执行的工作继续；真正需要授权的冲突单列，不擅自处理，不借阻塞宣布全专项完成。
最终交付：逐文件覆盖最终裁决、51项及A/STG稳定编号映射、全部旧符号实际退役清单/必要保留/BLOCKED清单、完整diff与净体积、正负用例和退化证据、CI/APK/真机结果、治理四件套及剩余待验。只有证据齐全才核销，缺设备/兼容/整文件删除授权要真实留项。
