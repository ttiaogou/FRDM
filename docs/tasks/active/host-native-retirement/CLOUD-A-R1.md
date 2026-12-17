# CLOUD-A-R1 — 剩余独立修复补充任务书

## 0. 基线与执行边界

- 指定分支：audit/host-native-retirement-20261216
- 生产代码审计基线：ae8e445552b651484de94a9665a1b1049725d85c
- 本文所有行号均指上述基线。先同步最新远端并核实差异，以实际方法和语义定位，不盲目按行号修改。
- 继承 CLOUD-A.md 的全部业务保护、AGENTS.md、00 节、职责归属表及相关 01–08 节约束。施工前阅读治理三件套及持续治理规范。
- 本轮只实施 R1-01 至 R1-06，六项均为独立任务，不依赖 B，不得自行延期。仅允许修改 DynamicReadingTransaction.kt、ProfileTransaction.kt、DynamicBrowsingBusiness.kt、PersonalDynamicTransaction.kt 四个生产文件。不得修改 NearbyBrowseBusiness.kt、B 文件、手势接口、宿主入口、规范及工作流，不新建管理层、兼容接口或生产文件。
- A 已完成八次生产提交；相对共同文档基线净减43行，CI 50080980846 success，真机未验收。保留已有成果，不回滚、不重复原 A01–A06。

## A-R1-01 — 动态详情返回定位条件反转（最高优先级）
文件：transactions/dynamic/DynamicReadingTransaction.kt；finish() L626–709，错误在 L676–678。
根因：原 sourceMatches(fresh) 是父页面证据；Codex 在实际派发前定位中将其写成正向条件，导致详情页面不能取得关闭目标。
将 L677 的定位条件：
    if (sourceMatches(fresh)) DynamicReadingPage.read(fresh)?.takeIf(::owns)?.close else null
修改为：
    if (!sourceMatches(fresh)) DynamicReadingPage.read(fresh)?.takeIf(::owns)?.close else null
保持 read(fresh)、owns、close、手势已有窗口/目标校验及原本的 active(live)。不能仅以非父页证明详情，必须保留 owns 的正向证据。返回后 confirmed(live) 仍以 sourceMatches 为目的页证据。
保留 L634–655 父页优先、已确认父页不点击以及真实回执状态。不得恢复 returnToComponent，不增加返回重试，不改变详情阅读逻辑。
验收：静态逐分支证明父页→不派发、当前拥有详情且有关闭控件→可派发、无关页/不拥有详情→不可派发、派发完成但未观察父页→returnedToParent 不得为 true。检查错误正向条件无残留。

## A-R1-02 — 资料返回派发前及到达后的排他证据恢复（最高优先级）
文件：transactions/profile/ProfileTransaction.kt；execute() L503–546，问题在 L529–532。
原返回逻辑的来源谓词为 fresh.windowId == profileWindow && profileSurface(fresh)?.use { true } == true；目的谓词为 origin(fresh)。不能将 !origin(fresh) 当作资料页证据。
L529–531 的定位 lambda 改为：
    val from = fresh.windowId == profileWindow && profileSurface(fresh)?.use { true } == true
    val to = origin(fresh)
    if (from && !to) PageTree.read(fresh)?.use(::profileBackControl) else null
L532 到达确认须保持原排他语义，即 origin(fresh) && !(fresh.windowId == profileWindow && profileSurface(fresh)?.use { true } == true)。来源与目的同时成立或同时不成立均不授权动作/完成。使用现有 readRoot/active/nativeActive，不新增公共识别器。保留 L509–515 排他检查、L523 PROFILE_RETURN_NO_PROGRESS、L526 PROFILE_RETURN_CONTROL_UNAVAILABLE、L546 真实终态。不得更改资料结果接口或补点策略。
验收：同窗口资料页允许定位；其他窗口、无关页面、来源与目的重合、已在目的页均不允许返回点击；目的确认保持原独立业务结果。与 72536f7c 的原判定逐项等价对照。

## A-R1-03 — 动态首页返回原生节点异常出口释放
文件：business/dynamic-browsing/main/DynamicBrowsingBusiness.kt；returnToFeed() L74–109。
现状 L89–103 已修复正常分支释放，但 L79–80 页面解析或 L100 手势调用抛异常时根节点可泄漏；目的节点在 clearActionStep 抛异常时也须保护。
必须在现有方法内建立明确局部所有权：readSide() 取得根后，以局部移交标志及 try/finally 保证未成功返回 Pair 的根全部释放（包括解析异常）；调用方对来源根及新到达根分别持有，使用 try/finally 保证未移交给 finish() 的根恰好释放一次。已移交的目的根由 finish() L208–215 finally 回收。去掉被 finally 覆盖的手工重复 recycle。可用局部变量/标志，不新增资源管理类。
保留当前返回目标 Nearby、原页面排他检查、exitStep 实际物理状态、真实父页确认。不得修改导航策略、增加重试或删除物理保护。验收覆盖 readSide 解析异常、无控件、回执未确认、未派发、手势中断/异常、目的页不匹配、已在目的页和正常到达；逐条列出所有者与释放位置。

## A-R1-04 — 动态主业务 selection 缓存完整退役
文件：business/dynamic-browsing/main/DynamicBrowsingBusiness.kt。
L65 成员 selection；L121 finishTask 清空；L147 advance 清空；L170 ListStep.Selected(...).also { selection = it }；L199–205 acceptReturned；L269 当前调用。
Flight 已删除，Selected 分支 L252–274 已直接调用一次子事务并获得新根；无需第二份对象身份状态。
删除 selection 字段及其全部写入/清空，Selected 直接 return ListStep.Selected(card, feed.shape)。核实 acceptReturned 的全部消费者（固定基线全仓搜索，含已有测试）；若仅当前局部调用，则将 L199–205 的必要条件直接收敛到 Selected 分支：live()、result.returnedToParent、DynamicFeed.matches(returned) 必须成立，且仅该次局部调用消费时 index++ 一次；删除 acceptReturned。若有真实外部消费者，保持必要局部方法合同并同步现有授权范围内调用，禁止改其他模块，报告具体证据；不得用另一成员缓存取代 selection。
保留局部 next.card/next.shape 及 createDetail 的实际目标重新定位、根节点 finally、未确认时 ROUND_DEFERRED、原阅读时间预算、随机选择和动作节律。
验收：selection 成员及无效赋值零残留，详情一次调用一次消费，未返回不递增索引、不启动下一动作，真实目标定位未改变。

## A-R1-05 — 个人动态重复空值判断删除
文件：transactions/dynamic/PersonalDynamicTransaction.kt；execute() L214–240。
L222–226 已在 wait == null 时交付 UNKNOWN 并退出，L229 的 if (wait != null) 无必要，直接改为 navigationPause(wait)。
保留 L227–228 原生根释放及 finally，禁止修改时间值、等待节律、业务结果或终态接口。
验收：重复判断无残留，null 路径不进入 pause，非 null 路径时间不变。

## A-R1-06 — 两处返回控件缺失故障记录
1. transactions/dynamic/DynamicReadingTransaction.kt finish() L675：将 close ?: return null 改为 close ?: run { report("DYNAMIC_RETURN_CONTROL_UNAVAILABLE", "FAULT"); return null }。
2. transactions/dynamic/PersonalDynamicTransaction.kt finish() L408：将 profileAboutTab ?: return 改为 ?: run { report("PERSONAL_DYNAMIC_RETURN_CONTROL_UNAVAILABLE", "FAULT"); return }。
仅在已正向确认应返回的来源页面且无法定位实际关闭/关于控件时报告。未知页不伪造控件缺失。沿用现有 report()，保留原 NOT_DISPATCHED/UNCONFIRMED 故障，不新增观测模块、不重复提交同一事实、不新增动作。不得把控制缺失标为正常返回。
验收：实际缺控件时有具体故障记录且无派发，正常返回路径不产生该故障；保留独立观测、真实结果语义。

## 共同核销（只验收，不重做）
已完成：动态详情/个人动态通用返回方法删除、两处重复最终资源清理删除、个人动态返回方向修正、资料 confirmed 转发及通用返回重载删除、动态 Flight 删除、动态及附近 factClock 删除、附近 PendingAction 删除及重复准入判断删除。保留这些成果；R1-01/02 只修复局部回归。
明确延期 C03/C04：资料访问策略、completed/finished 终态接口、资料 dynamic/dynamicResult/dynamicDone、附近 visit/visitResult 及进度比较、个人动态 ending 与资料最终动作退休的跨调用语义核销。保留旧调用合同，不建设替代缓存。C02 手势及观测公共接口另行集中处理。宿主装配缺口不在本轮范围。
对已改未验项：核实动态/个人动态正常、中断及异常清理，真实父页到达，附近动作包装退役后的实际回执关联，阅读/浏览预算等效；不以静态或构建替代真机。

## 交付要求
按 R1-01→02→03→04→05→06 连续推进，允许同文件同类项集中提交但须逐项核销。每项记录准确 diff、正向/反向/交叉验证、剩余风险。最终反查所有新旧调用点、父子页面谓词、原生资源所有权及四文件范围，统计生产新增/删除/净变化，增长须说明真实职责。执行现有构建、测试、架构检查；不能运行的项记录实际阻塞，不改工作流或削弱保护。正常推送指定 A 分支，核实最新远端 SHA 及对应 CI；不修改 B，不合 main，真机未执行标 NOT_RUN。六项独立任务均须实际实施，不允许因 C03/C04 延期而整体跳过；如有实证阻塞，明确列出具体方法、调用点及证据，不宣称完成。