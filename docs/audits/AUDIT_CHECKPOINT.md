# AUDIT_CHECKPOINT — PP 当前治理检查点

## URV-E 复核返工：详情返回终态与目的地分离（CI_PENDING）

- 复核基线 `3188d983683d2fa9e790ee575842bdb7a29a3f6a`，[URV-D CI 47606195976](https://github.com/ttiaogou/FRDM/actions/runs/47606195976) SUCCESS；不是本轮修改的验收证据。
- 缺口：详情物理手势终态后过早清除图片评论访问，若仍在原详情，失去 owned sheet 准入并转刷新恢复。保留访问至目的地确认；原窗口/指纹、原列表快照、原评论结构连续双样本、无未授权遮挡、原自动操作门禁均成立才重定位组件；每次新命令 ID，终态后旧命令无写权。无需第二次系统 BACK，不重读、不重新打开评论，不提前确认返回或滚动。原 B03 入口增加完成但原页未离开后复核、重试及旧命令负例；保留正常单击返回路径。
- D 已移除 CARD_SUBMITTED 及卡片第二次系统返回；LIST_SUBMITTED 仍作为实际招呼列表返回事实和异常卡片诊断，不是冗余第二层。X01/X02 保留证据边界。
- 同类地点动态缺口：保留原卡片归属至目的地确认，WAIT_FOR_LIST_RETURN 只接受确切的同一窗口、同代次、原访问账本且无新详情绑定；超时后原双样本与派发前复核路径重新定位组件。失去归属继续只读；确认列表或新内容后退役账本。独立 B03 负例保护新代次、异窗、新详情绑定与已退休账本。提前观测列表的阶段续接同时退休该次未完成返回命令，防止旧终态卡住 gestureInFlight。
- 清理已无生产语义的卡片中转接口链：MomoSocialAdapter 恒 false 实现、ChatPagePort 默认 false、TaskExecutor/FlowController 转发以及观察 Runtime 的旧中转 route 豁免。保留卡片入口导航、X01 现场取证及 LIST_SUBMITTED 真实返回事实。相关业务、适配与架构测试未发现旧接口消费者。保留独立 inbox 双样本和任务交接保护。
- 首轮返工提交 `0c051e40e95699178cf604aa0c59c14aed0e97fd`，CI 47608000982 核对时 IN_PROGRESS；第二轮 `a3b1761dfd35cc34f74a91b769d4cf3367d26fff`。新 CI、独立退化与设备 NOT_RUN。URV-E 尚未完整验收，不宣称全部闭环。

## URV-D 招呼列表交接与附近浏览返回（CI_PENDING）

- 基线 `d7bd8693028e23e409f26491de8b77cb1ff6391e`，URV-C [47605338311](https://github.com/ttiaogou/FRDM/actions/runs/47605338311) SUCCESS，架构、业务及双 APK 构建通过。按 PP-DEV 条件 CodeQL/发布 SKIPPED，真机 NOT_RUN。
- T03：现有招呼 owner 持有 checkpoint 与返回意图，公共 GREETINGS 组件定位、物理手势、真实终态后更新 LIST_SUBMITTED。删除 CARD_SUBMITTED 及第二次系统返回；卡片继续是进入列表入口，X01 非预期实际出现时只读、原 incident 入口取证，不授予退出动作。普通 inbox 原独立双快照与租约交接保留。
- T02：附近资料/动态复用 PROFILE iv_back，保留原 count、footer、child owner、WAIT_RETURN 与原理由重检；派发前再次观测当前组件。ADMITTED 不消费 pending；COMPLETED 记录原 NEARBY_BACK_ADMITTED，列表观测仍独立。B02/B03 原入口补排队、终态、交接和返回确认；现有页面测试补 T02/T03 与卡片负例。
- 工程 CI_PENDING，真机 NOT_RUN；X01 CONDITIONAL_COMPATIBILITY 尚未真机验证，X02 DEFERRED_EVIDENCE 不阻塞已证实范围施工；E 尚未准入。完整验收依实际提交 CI。

## URV-C 第二轮 CI 返工（CI_PENDING）

- 提交 `cb0c424b0909fcd8f9c307e43e90c27f386ff47f` 的 [CI 47604772971](https://github.com/ttiaogou/FRDM/actions/runs/47604772971) FAILURE；Groups 2–3 全部 SUCCESS，Group 1 为 307 项中 1 项失败，Group 4 未运行。
- 唯一失败为资料页架构检测使用全函数首次字符串位置，误匹配 sourceKey 内 dialogHPresent 以及两分支相同的派发前校验。按预约/终态、真实 dialog.h 例外、物理返回分别限定检测范围，保留全部旧安全条件并加强分支唯一性和终态顺序。
- 修改前用远端原源码复算新顺序，六项独立文本退化（两分支各自的复查、旧所有权、预约、目的地验证门禁、重复系统返回）均被新条件拦截；此为定向静态复算，不替代 Python unittest 或完整 CI。
- 本轮不修改任何生产代码及业务回归用例，完整 CI 待新提交确认；设备 NOT_RUN，D/E 未准入。

## URV-C 首轮 CI 返工（CI_PENDING）

- 提交 `37db611c426d46b74e36b7215e45ecb3f13b6af5` 的 [CI 47604250119](https://github.com/ttiaogou/FRDM/actions/runs/47604250119) FAILURE：架构 307 项中 3 项失败；business 1066 项中 2 项失败，Android Kotlin 编译通过，APK 发布门禁未运行。
- 私聊旧同步终态被额外调度一轮导致原回归观察到执行事实未消费；恢复同线程同步终态交付，异步回调仍走原 scheduler，ADMITTED 不消费且终态原子去重。原两项失败业务测试不修改。
- L10 门禁跟随招呼异步调用链，保留发送事实与最终样本持久化先于返回的约束，新增回调所有权与重复终态退化断言；资料页门禁检查迁移后的实际只读安全检查以及派发前复查，增加滚动/返回互斥断言。未削弱旧保护。
- 本次返工仅依实际新提交 CI 验收，设备 NOT_RUN。D/E 未准入。

## URV-C 工程验证检查点（CI_PENDING）

- 基线 `37218e67fb49b5648c5b90bffcd52f8f537d0cbb`，URV-B CI [47573360773](https://github.com/ttiaogou/FRDM/actions/runs/47573360773) SUCCESS。
- 候选代码：T01 私聊三处返回及招呼详情 completion/no-send/defer/隔离/重试迁移；T02 资料页公共定位与原 owner 的异步终态，真实 dialog.h 保留 X02；T08 拦截设置公共定位。新增预约/旧回调保护断言在已有测试中。
- B01 原入口增加排队事实不推进、终态仅消费一次且列表确认独立的异步回归；B02 原入口增加已确认发送持久化后异步返回去重回归。旧同步夹具合同保留。工程验证由实际提交对应的 GitHub Actions 执行；当前 CI_PENDING，独立退化未执行，真机 NOT_RUN。URV-D/E 未推进。

## URV-B 动态返回组件化

- 续接基线 b16e1b5320e08e557f16103b196ca5b0035ab8db，URV-A 完整 CI 47572151435 SUCCESS。
- 图片、详情、视频、地点及已归属内容恢复接入公共定位和异步手势终态。排队期间保留原访问，实际终态后进入目的地验证。已结束评论限定原返回命令和实际关闭组件，原位置连续确认保留。
- 浏览 Kotlin 定向回归通过。结构门禁按实际手势事实迁移，最终阶段 CI 待回读。URV-C/D/E 尚未施工，真机 NOT_RUN。

## URV-A 公共返回组件定位与手势事实

- 基线 `d0ae22b916c2d8ceb5ae972d23fcafef001dec69`。生产引用闭合确认动态详情/地点/恢复、聊天/资料页/招呼交接、附近及拦截设置入口。平台 BACK 保留底层 API；弹窗 ACTION_DISMISS 在现有独立处置链，X01/X02 保留原执行路径，X03/X04 延期。
- 现有 MomoNavigationController 负责 T01–T08 的只读组件证据，MomoSocialAdapter 复用现有 GestureApi 和一次性终态收据。目前业务调用仍保持原行为，URV-B 首先消费图片及动态返回组件。后续还需独立目的地验证及真机验收。

## NB-R4 CI 返工：诊断归属收敛

- 基线 `6c2da9f3c1afba8474ca523a9ca704ce7b166d10`，[47616716135](https://github.com/ttiaogou/FRDM/actions/runs/47616716135) Group 1 307 项中 4 项失败，Groups 2–3 SUCCESS；Group 4 未运行。根因是组合根重复生命周期判断（4 > 2）及附近适配器新增 RouteFault 声明。
- 原 RunSessionCoordinator 输出只读路由诊断结果，复用既有 UNCLASSIFIED 判定及 currentWriteRoute，组合根仅转发已确认状态；附近适配器仅保留最后一次诊断 trace/窗口去重键，不新增运行时状态类型。不改任何架构门禁、测试阈值或业务算法。
- 原生命周期测试补证首次未知、恢复、错误任务/代次拒绝；原 R4 取证路径及决策证据保留。新 CI_PENDING，真机 NOT_RUN；R5 待施工。

## NB-R4 附近故障现场及决策证据

- 基线 `61efc91086695ef2bd2712d538763d1a1676e638`，R3 CI [47615235842](https://github.com/ttiaogou/FRDM/actions/runs/47615235842) SUCCESS。
- OBS-F01：原附近投影仅输出同一有界扫描的数量与坐标，不留存个人文本；原 Runtime 记录选择/无候选、关联 ID、子页归属、阈值/到底及返回事实；原派发账本记录原 commandId 与实际平台 actionId。正常记录依原滚动容量，不建独立日志。
- 原统一入口在首次实际 UNCLASSIFIED 时发出同轮路由异常；原统一观测 ingress 对附近明确故障的生产者窗口、当前代次及租约再次核验，原节点树/截图 worker 与 writer 沿精确触发序号取证。缺失、过期或换窗明确拒绝，不将后续页面冒充原现场；未分类重复观察按同一路由/窗口合并，真实路由重新确认不等于业务完成。
- 原 B03/B05 测试补证混排统计、决策链、同一触发截图/节点树、缺失窗口及过期拒绝、准确终态和唯一导出。无新增文件、无手势/公共动态业务改动；CI_PENDING、真机 NOT_RUN。R5 综合验收待施工，NB-DEVICE-001 不核销。

## NB-R3 附近误入恢复闭环

- 基线 `704f6ea6c17696e7fcddf94c9533d88d5bbbc1b0`，R2 CI [47614197869](https://github.com/ttiaogou/FRDM/actions/runs/47614197869) SUCCESS。
- 原访问自身导航关联仅提名误入窗口；复用已验证的图片/视频/详情/地点结构和对应返回组件，当前窗口、原租约、READY、遮挡和命令授权仍独立校验。正常附近返回及误入返回统一走原 submitPageReturn；只有实际附近列表回归才释放该轮，误入恢复不得记为正常访问完成。无组件则保持现有退避，记录一次当前窗口缺口；不增加系统 Back、猜测坐标或新返回识别规则。
- 真机直播 page-2 树 41 节点没有可点击返回组件，聊天室已关联 VoiceChatRoomActivity 后只取得独立权限弹窗及浮窗树；不能证明其退出组件。该两个实测误入场景主动退出仍 VERIFY_PENDING，不能假报已核销；待完整退出组件节点证据后接入原返回契约。R1 预防规则仍有效。
- 原 B03 测试新增独立误入恢复用例及映射，保护错误窗口、无组件、写权、重取新坐标、结果未知、实际列表确认及不计正常闭环。CI_PENDING，真机 NOT_RUN；公共动态生产行为不修改。R4 故障证据、R5 综合验收待施工。

## NB-R2 附近首次资料页归属及导航关联

- 基线 `6045b67eb0633ccbdb35d67bf89a5743cfe14d53`，R1 CI [47613577720](https://github.com/ttiaogou/FRDM/actions/runs/47613577720) SUCCESS。
- NB-F04：原 dispatchGesture 账本保留平台 actionId 与业务 sourceCommandId、来源窗口，原唯一导航关联向业务携带这些事实；附近按当前动作/运行/来源代次/窗口匹配，不再比较两种 ID。首次目标允许同一 Activity/窗口的更新代次，仍须实时正向页面证据、原稳定采样及写权；错误窗口、错误命令、旧代次不继承；NOT_DISPATCHED 清除未生效关联。
- 原 InputEventObservationTest 与 BrowseGoldenClosureTest 既有方法补证不同 ID、296 动态、初次遮挡、当前窗口代次及错误来源。原能力映射不变。无新增文件、无手势算法和公共动态业务决策改动。CI_PENDING、真机 NOT_RUN；R3 恢复、R4 观测、R5 综合验收待施工。

## NB-R1 附近整容器安全区域裁决

- 基线 `89210c76ac3859f289d92b16e5f12a5e56de2c18`，基线 CI [47610028535](https://github.com/ttiaogou/FRDM/actions/runs/47610028535) SUCCESS。
- NB-F05：三份原始附近列表节点树显示普通、直播、聊天室用户共享基础信息；直播 badge 是内容区域内无 ID TextView，聊天室 badge 是头像区域内无 ID TextView。用户实测带标志的整行点击均进入对应内容。原扫描仅保留三个结构文本 ID，丢失入口文字；原安全计算只避让独立控件。附近扫描在 pager/view_root 内仅保留精确“直播”“聊天室”标志，不留存其他用户文本；原正向识别及手势派发/复查不变，在每行的安全区域计算前拒绝整行入口标志，视口边界可能截断的行暂不选。底部导航标志、其他行及普通图片/年龄图标不否决正常行。
- 原三份节点树按修订前后投影条件进行独立结构复算：纯列表 7→6，直播 6→3（排除两个带标志行及一个边缘行），聊天室 7→4（排除一个带标志行及两个边缘行）。均保留正常候选；复算不是 Kotlin CI 或真机执行证据。
- 原 MomoBrowsePageEvidenceProtectionTest 的 B03 生产投影用例补充两种真实 badge 位置、混排、边界裁剪、页面外标志、精确文本及隐私断言；原能力映射入口不变，不新增文件。CI_PENDING，真机待复测，NB-DEVICE-001 不核销。
- 后续按 R2（业务请求与底层导航关联、首次子窗暂态恢复）→ R3（有证据的错误进入恢复）→ R4（现有统一观测补齐决策与现场节点树/截图关联）→ R5（综合验收）执行；本提交只实施 R1，公共动态业务不修改。

## NB-F01～F03 附近正向识别与自动恢复返工

- 基线 `dcb212e3270b215ff88674f2a4043683be8ab1c9`，基线 CI [47567409967](https://github.com/ttiaogou/FRDM/actions/runs/47567409967) SUCCESS。
- F01：真实用户信息区包含年龄/性别 ImageView 及独立点击控件；旧整块否决导致样本零候选。保留行结构正向识别，每行选择一个实际非点击文字安全区域并排除独立可点击控件重叠。原三份节点树脱敏结构复算候选为纯列表 7、直播 6、聊天室 7；复算非 Android 实测。
- F02/F03：原 NearbyBrowseRuntime 持有同一轮访问、已关联导航及已确认子窗；未知进入/标签结果按实际新鲜页面续接；触摸取消旧动作不清除已确认访问，原窗同 Activity 新代次重检，不继承其他窗口或未关联手动进入。原 12s 转场等待复用；未知或延迟 Back 仅在原安全返回条件仍成立时重新观察并生成新动作，不增加正常 Back 次数。旧代次、错误窗口、未授权操作仍拒绝。
- 仅修改既有 Inspector、Runtime、原 B03 测试及能力映射、当前治理记录；无新增文件，不改公共路由/手势/授权或规范。CI_PENDING，真机 NOT_RUN；不宣称已经 DEVICE_ACCEPTED。

## NB-C 附近观测闭环与交付

- 附近任务阶段及访问事实经现有统一观测写入，依次证明开始、行点击完成、合法跳过或 footer 到底、Back 接受及实际列表返回。空候选、未知结果和部分闭环不覆盖最近完整槽。诊断不会授权动作。
- `normal-latest-NEARBY_BROWSE.jsonl` 使用原 writer、封存和导出。正常总预算和原 fallback 保留不变；原任务在实际容量压力下优先取得原容量，附近槽淘汰记录原因、字节和行数，其他业务槽和故障保护不被挤占。
- B03/CANDIDATE，设备验收 NOT_RUN。真实系统 Back 目的地、动态阈值场景、遮挡恢复、现场节点及截图见 NB-DEVICE-001。最终 CI 按实际提交 SHA 回读。

## NB-B 附近随机访问闭环

- 附近每轮先上滑并等待真实终态，再从同源可见用户区域随机选择一次。资料读取及尾部判断沿原入口，新动作绑定运行、窗口、实际目标及统一写权。正常结束只请求一次主 Back，直到原附近列表正向确认。
- 原 B03 文件补组合闭环、阈值和旧回调/错误目的地保护，并登记执行证据。提交 `ba87d901d60806f7a2d8e57b3527e8bad8d45fbc` 完整 CI [47566485588](https://github.com/ttiaogou/FRDM/actions/runs/47566485588) SUCCESS。六种隔离退化均被原测试拦截，分别是提前点击、重复点击、等于 5 时点击、未到 footer 即 Back、未确认返回推进及旧代次继续写。设备 NOT_RUN。

## NB-A 附近业务入口与只读准备

- 基线 `f8eec6fd1d77f108362f493ba9309b51dedd9f18`，基线 CI [47562393636](https://github.com/ttiaogou/FRDM/actions/runs/47562393636) SUCCESS。附近以独立 mode/task 进入原路由、观察、租约及写权链。
- 新增 `NearbyBrowseRuntime.kt` 与 `NearbyBrowseModeRuntimeAdapter.kt`。本阶段只建立生命周期、正向结构及只读观察，附近生产动作尚未接入。OWN-04/05/06/07 权威保持原归属。提交 `709851fa8e4d635bb6bfd9daa47d7a8567c00b4b` 完整 CI [47565503597](https://github.com/ttiaogou/FRDM/actions/runs/47565503597) SUCCESS，设备 NOT_RUN。

## 动态浏览子业务职责与丰富度采集 · DB-D

- 返工提交 `4f1a6275ce898bc73ec42b94063146ab562d781c` 的 CI [47561756402](https://github.com/ttiaogou/FRDM/actions/runs/47561756402) FAILURE：架构及两 APK 构建通过，模块测试仅 `lateHeatOpensCommentsWithoutRestartingImageVisit` 失败（首图停留断言）。夹具初始 2 图、2 赞、评论数未知，评分约 7.30 属 LOW；后续评论数 129 才使热度为 MEDIUM。原测试以是否最终阅读评论推断初始 MEDIUM 停留，造成重叠区间之外的合法 LOW 样本失败。仅修正原测试按初始证据断言精确评级和停留区间，新增同 visit 评级不重建、迟到热度决策关联断言；不改变生产算法、随机节律、安全或原业务闭环。纠正提交 CI PENDING，设备 NOT_RUN。

- DB 专项针对性返工基线 `334345fb05da2052f367ff2a78ec21afbf4300c0`，原最终 CI [47560390740](https://github.com/ttiaogou/FRDM/actions/runs/47560390740) SUCCESS。复核确认四个缺口：详情恢复双样本通过但旧指纹未退役、部分采集失败没有覆盖既有有界重读、部分样本签名可能误验滑动/底部、初始图片请求缺失后不能绑定原 visit。返工仅在 AccountBrowseRuntime 原所有者和 ImageReadingProgress 中修复：已确认的新详情绑定退役旧子业务及未决动作，不改原列表检查点、不重放；每屏复用一次补采，部分节点只参与评分；滑动及底部验证须完整同窗证据（独立计数缺失不等同扫描不完整）；原 visit/run/指纹内补齐缺失图片请求，既有计划/进度/停留不变。B03 原主入口扩充四项独立回归，无新增文件、无规范或公共写权修改。最终返工 CI PENDING、设备 NOT_RUN；不得将旧 CI 或夹具当作新版本真机验收。

- 基线 `c7619f21b106f2b8e726da300569a0e0d365cc79`，生产验收提交 `f4f634dd25aacce2d5faaa0fb381b735e21d1c1f`。本提交仅补 B03 已有入口用例、证据映射和治理。最终 CI 按本提交实际 SHA 回读。
- DB-01/02、DB-16 RETAINED：动态列表正向识别、安全视口、位置匹配和同一位置双样本。DB-03/04/05 FIXED：原 Runtime 卡片派发证据与 Adapter 当前窗口投影。DB-06/07/08/09 FIXED：现有只读采集、独立指标及不完整结果。DB-10/11/12、DB-13/14/15、DB-17 FIXED：既有访问内阅读、迟到热度、受限动作及单主返回；公共写权及实际遮挡检查仍走原通道。
- V01–V05：生产投影、同窗/跨窗、缺辅助手势窗口、普通正文节点与未知评论数的 SIMPLE 逐屏、部分样本及缺视口负向。V06–V09：原图序及停留、低热与迟到热度、真实评论安全区域、打开未知、遮挡和中途恢复。V10–V13：视频免阅读、统一授权负例、稳定恢复和原列表位置；原业务与安全门禁套件继续执行。V14：同访问关联、质量、节点计数和缺失原因。
- 本地独立退化证据：移除窗口字段及断开生产投影、恢复手势窗口读取前置、未知评论数拒绝正文、初始图热度限制、重复 Back、跳过原位置校验、移除最终图片动作窗口校验均被原入口或结构门禁拦截。所有退化在独立临时副本中执行，未纳入分支。
- 真机 NOT_RUN。须用最终候选 APK 验证真实动态节点及评论布局、页面切换、用户接管和 Android 单次 Back 的实际目的地。详情见台账 DB-BROWSE-DEVICE。

## 动态浏览子业务职责与丰富度采集 · DB-C

- 普通详情逐屏读取并按当屏内容评分，图片在原计划完成后以当前热度决定可选评论，晚到指标不重建已形成的翻阅计划。
- 当前窗口和动作目标验证仍在既有手势及导航通道。普通推进及恢复消费一次新鲜页面证据；评论阅读结束交还唯一主 Back，仍须确认真实列表及原位置。
- 已登记迟到热度回归和原动作负向保护。DB-C 提交 `f4f634dd25aacce2d5faaa0fb381b735e21d1c1f` 已回读 9 个文件，完整 CI [47559786662](https://github.com/ttiaogou/FRDM/actions/runs/47559786662) SUCCESS。真机 NOT_RUN。

## 动态浏览子业务职责与丰富度采集 · DB-B

- 普通及图片内容请求从已确认的只读观察取得窗口；内容采集在同一活动根中复核访问指纹与窗口。图片序号的独立入口仍校验视口与唯一标签。
- 以原扫描预算保留同源局部节点和指标。局部扫描缺口不证明动作视口、浮窗状态或结束；普通详情缺 launcher 仍提供正文及评论数量证据。结构化日志只记录范围、质量及计数。
- DB-B 提交 `8d65de08c4d645de71ffcb896adec747cd97b3ec` 已回读 8 个文件，完整 CI [47559002242](https://github.com/ttiaogou/FRDM/actions/runs/47559002242) SUCCESS。真机 NOT_RUN。

## 动态浏览子业务职责与丰富度采集 · DB-A

- 审计基线 `c7619f21b106f2b8e726da300569a0e0d365cc79`，tree `b57f104eb2e5e0dea972fbabb6fb75474d0493c0`，基线 CI [47552978267](https://github.com/ttiaogou/FRDM/actions/runs/47552978267) SUCCESS。
- 当前页面投影携带同一次已验证根窗口事实。普通详情、图片和视频复用该投影，地点窗口保留原专用字段。卡片派发证据由原 Runtime 按完成状态、访问阶段、运行与窗口事实校验，原写授权继续独立裁决。
- 实际生产投影接线、窗口与遮挡负向保护由既有 Android 和架构测试覆盖。DB-A 提交 `3bb6f48d241c7155348100badebe03d501d15c6d` 已回读 10 个文件，完整 CI [47558273004](https://github.com/ttiaogou/FRDM/actions/runs/47558273004) SUCCESS。真机 NOT_RUN。

## 当前任务：BP-007 运行授权停止失败后的进程重启保护

- 仓库/分支：`ttiaogou/FRDM` / `PP-DEV`；本次基线 `f34dac3d75aa1fb69a074fd1e8c64e8d64cd1002`（PSC-H），基线 CI [47500625510](https://github.com/ttiaogou/FRDM/actions/runs/47500625510) SUCCESS。仅修复停止授权与进程重启交界。
- 原因：旧 monitor_running=true 在停止 commit 失败后可能残留；原进程 volatile 撤权不能跨进程。现有 MonitorStore 唯一 owner 增加负向停止记录，先原子创建记录再写原授权；恢复时记录存在、无效或读取失败均否决旧 true。正常持久授权恢复、同进程服务重连和业务准入不改；只有显式启动在 commit 与诊断运行成功后才清除记录。
- 任何一路持久撤权成功均返回停止持久化成功；两路都未确认时仍返回失败、保持当前进程撤权及既有清理，无法保证下一进程区分未留任何持久证据的停止与合法异常退出。无权限改变整个跨进程自动恢复契约，不假称彻底解决双失败。设备断电耐久性未验证。
- 测试：现有 RunSessionLifecycleProtectionTest 增加真实临时文件/重新构造读取器的旧 true 阻断、正常恢复、重复停止及无效记录保留；现有 test_entry_authorization 增加实际生产调用顺序、启动门禁及停止结果保护。不新增仓库文件、模块或平行授权 owner；新增的是内部运行时停止标记，不迁移原 SharedPreferences 格式。静态与回归测试、双 APK 构建由本次提交完整 CI 执行，当前 CI_PENDING；真机 NOT_RUN。前序完整检查点见基线 Git 历史。
- 下一步：核对本提交完整 CI，真机注入首选授权提交失败并杀进程/重连，验证停止标记和重新显式启动；双失败仍须单独授权跨进程恢复策略。

## PSC-H 综合工程验收与结项

- 仓库/分支：`ttiaogou/FRDM` / `PP-DEV`。本轮 PSC 实施基线 `01861bad7977af398023e47c56424ecc96717d09`（任务文档已登记、PSC-A 尚未施工，且包含此前 PDC-E 补充纠正）；方案审计基线为 `78631e9d41fa6d490a462d12bbfb6d9b8f26249c`，生产证据基线沿用计划记录的 PDC-G SHA `513c06812fa2fe1ca8be16211cd09b1a0669725e`。最终 PSC-G 生产验收 SHA：`7b079aee0709b32ef3fe9bf476e2b265261ad63e`。PSC-H 只更新现有治理文档，不改生产代码或测试。
- 阶段提交父链与最终 CI：A 首次提交 `281738f7f9525d31bbffa914b0abe6e400ac7764`（首次 CI [47485555977](https://github.com/ttiaogou/FRDM/actions/runs/47485555977) 的模块 job 失败），同阶段修正 `45e9ffff136f87682e6aab1c48026e7bb302b012` / [47486887263](https://github.com/ttiaogou/FRDM/actions/runs/47486887263) SUCCESS；B `1d9a31a24362fed8dfb4c14d4c69548a63f14d1d`（首次 CI [47491686638](https://github.com/ttiaogou/FRDM/actions/runs/47491686638) 的模块 job 失败），同阶段 fixture 修正 `174b53d08529a7dd6405909e374d9afb67b40861` / [47492514010](https://github.com/ttiaogou/FRDM/actions/runs/47492514010) SUCCESS；C `82fce686c07c132bacfc88bce242584bd1bceb35` / [47493549710](https://github.com/ttiaogou/FRDM/actions/runs/47493549710) SUCCESS；D `12605f29b4edf2bfe4f345073c8696416f36195f` / [47495173065](https://github.com/ttiaogou/FRDM/actions/runs/47495173065) SUCCESS；E `649595549c40e7f21f6ce2f6bc2c267da899aa57` / [47496541419](https://github.com/ttiaogou/FRDM/actions/runs/47496541419) SUCCESS；F `36394239dc3011d6494b18b7270c61fa91f518e8` / [47497570392](https://github.com/ttiaogou/FRDM/actions/runs/47497570392) SUCCESS；G `7b079aee0709b32ef3fe9bf476e2b265261ad63e` / [47499702299](https://github.com/ttiaogou/FRDM/actions/runs/47499702299) SUCCESS. Each final successful run completed the required architecture, module/business regression and two debug APK jobs. CodeQL, signature verification where no optional key was configured, artifact upload and publish steps were SKIPPED by workflow conditions; those are not counted as passes. Initial A/B module-job failures were followed by same-stage corrections and passing full CI, without weakening tests.
- H1 cumulative PSC-A～G diff, from execution baseline `01861bad7977af398023e47c56424ecc96717d09` to production SHA: 49 existing paths modified, zero added/deleted. Categories: 29 production files (`+1620/-473`), 17 test/architecture-test files (`+631/-46`), 3 governance files (`+82/-23`); net `+2333/-542`. No Gradle/build configuration, manifest, AIDL, persisted format or module-dependency changes. H adds only the existing checkpoint and register documents; the closure index is unchanged, and the production SHA remains unchanged.
- H2 architecture and contracts: parent history is linear on PP-DEV; no force push or cross-branch transfer. Changes stay within existing owners and their tests; no new manager, cache framework, state center, scheduler, export route, persistence format or default behavior. Existing authorization, operation-right, run/visit generation, message receipt, gesture/OCR and recovery gates remain in place. The cache-owner change in G binds the one-shot preload to exact contact/visit/run/task/window context; mismatch discards and queries current verified identity. Detached hierarchy snapshots remain read-only, target-scoped, and invalidated by existing lifecycle paths.
- H3 golden and negative-path coverage: the successful final full-module CI run includes `PrivateMessagesGoldenClosureTest`, `ReceivedGreetingsGoldenClosureTest`, and `BrowseGoldenClosureTest`, along with the business and action-safety suites. The CI run passed the module-test invocation, required gesture/business regression jobs, architecture gates, and both APK builds. Existing negatives continue to cover unconfirmed/duplicate receipts, wrong task/window/generation, unknown-send non-replay, failed return not advancing, persistence failure not treated as success, and evidence failure not granting write authority. Local Kotlin/Android tests were NOT_RUN because this workspace cannot resolve Android Gradle Plugin 8.7.3 and has no Android SDK; the full remote CI is the executed evidence.
- H4 synthetic pressure evidence, executed in the successful full module CI: `RunDiagnosticsStabilityTest.admittedProcessRowsRollWithConfirmedCyclesAndIncompleteCandidatesKeepOldSlot` repeats 100 private/greeting and 100 browse cycles with fixed rolling slots; `longNormalEventStreamRotatesWithoutErasingFaultOrLifecycleEvidence` processes 5,000 normal events while asserting the byte cap and preservation of fault/lifecycle evidence; `boundedFailureVariantsKeepLatestTriggerAcrossTerminalAndIsolateConflictingRoots` merges 100 repeats without adding incident timeline rows. `ReplyLedgerPersistenceTest.segmentQueueBatchingBoundsLedgerOperationsForSyntheticRecordSets` compares fixed 100/1,000/10,000 segment sets, asserting one encrypted publish/readback and no rewrite on exact retry. These synthetic cases establish their asserted bounds only; they do not prove all-store global capacity or real-device memory/latency bounds.
- H5 physical/long-duration validation: real device, paired installed APK interaction, OCR/SAF/Keystore/FD behavior, baseline-vs-final P50/P95/P99, and 5m/1h/5h/24h measurements are NOT_RUN (no device or install access in this cloud). CI built both debug APKs, but signing verification/artifact upload and publish were skipped; formal release acceptance is therefore NO. The outstanding stop-persistence-failure restart case may restore an old disk authorization and remains unresolved; synchronous stop persistence thread cost is unmeasured. Cross-root total storage budget and history-ledger absolute bound remain DEFERRED under the existing register; this work does not claim “no long-term slowdown.”
- H6 governance: PSC-G cache correctness is source- and CI-verified; same-contact cross-visit/run/task/window reuse is rejected. Device OCR/caller timing remains under AIOBS-012 and is DEFERRED. D01-013 detached hierarchy behavior is RETAINED with real-device ephemeral-text lifetime NOT_RUN. No broader open issue was closed by build results. Existing responsibility owner OWN-15 reflects the context-bound one-shot history slot. New/deleted assets: 0.
- PSC-H documentation commit and its CI are recorded in the final delivery report against their actual SHA; no production/test change is part of H.
