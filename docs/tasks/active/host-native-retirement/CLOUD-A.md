# 云端 A 精细施工任务书
分支 audit/host-native-retirement-20261216。仅负责下列五个生产文件；手势与跨分支签名由 C 阶段处理。
# 共同施工约束
代码基线 72536f7c095da6457c58c76ba9539f0b532b4ed8；行号均指此提交，不是修改后的行号。先读 AGENTS.md、00 节、RESPONSIBILITY_MAP、治理三件套及涉及的 01–08 节。以实际源码定位符号。只做减法；不改业务规则、页面指纹、时间、手势算法、输入/发送安全、持久化合同，不新建管理层/兼容层/代理/目录（生产）。不恢复 TransactionAction、Navigation、ComponentReturn、receivePageFact/requirePageFact/receiveFact；119 个 Kotlin 文件指定符号反查为零。K01 已有效完成部分直接继承。每批报告实际 diff、删除/新增行、职责及测试；增长须说明。构建不等于真机。未证明可删的物理状态保留并列明证据。不得跨所有权文件施工；跨 A/B 接口变更留 C 阶段，原签名及旧消费者有效行为不得破坏。不得改规范或削弱测试。独立工作区、正常推送、禁止 force；阶段提交并核实远端 CI。不得接线宿主业务入口（另行裁决）。业务类与事务工厂虽未装配，不是删除对象。共同文档治理记录最终 C06 统一更新；各分支记录实际差异与未验证事项，不宣称核销。

## A01 动态详情
文件 transactions/dynamic/DynamicReadingTransaction.kt。
- L205–250 execute：删 L209–211、235–237 重复 retirePending/retire(back)/retireAuxiliary；保留 finally 及每次 advance 的 roots 回收。停止、中断仍记录真实取消；正常提前终止 OCR 不删。
- L148–190 returnToComponent：将单一调用的返回逻辑收敛到 L676–707 finish，明确 sourceMatches 为父页、owns 为详情；不新增通用方法。若父页已确认直接交付；仅确认本详情才定位 close 并点击一次，保留派发前重新定位，返回后读原生节点确认。保留已有证据复用及 DYNAMIC_RETURN_NOT_DISPATCHED/UNCONFIRMED，缺关闭控件记录故障，不追加返回重试。所有来源节点释放一次。
- L81 completed、L207 reset：先保持对旧消费者可用的终态合同；不得通过再次执行产生动作。L216/225/229/242 的终态出口一致。与 A02/A04 调用点原子收敛，最终跨接口处理留 C04；不为删字段增加包装。
- L93–112 pending/entered/phase/started/deadline/actions/index/图片位置/评论标志/auxiliary 等真实业务状态保留。returnRequested 只有证明等价才消除；back 只在能保留物理所有权时局部化。L493 plan、L527–629 OCR、L630–674 submit 的阅读预算、目标重新定位及回执保护不改。
- execute(live): Result? 不改变签名。验收：正常详情、失败已返、未返、取消、OCR释放、无重复动作。

## A02 个人动态
文件 transactions/dynamic/PersonalDynamicTransaction.kt。
- L429–435 明确缺陷：当前 sourceMatches=true 被返回方法当作目的页。必须改为 parentMatches 为目的，sourceMatches 为来源；未知页不点击，不假报返回。L184–215 通用 returnToComponent 收敛入 finish L424–449。保留 windowId、origin、关于页签证据；点击 about 控件前再次确认来源，点击后确认父页；无控件/未派发/未确认记录故障。不要新建返回代理。
- L277–280 cancel 重复退休删，保留 L268–274 finally 与 L261–262 每轮回收；L263 已排除 null，删重复 if(wait != null)。
- L141 ending 和 L291/307/324/373：设置后立即 finish 并退出，核实所有出口后删除无效结束续接；不能改变预算到期或列表结束逻辑。
- L134 completed 保持旧合同直至父调用点安全迁移；L248–275 的 UNKNOWN/CANCELLED/成功终态一致。L391–404 详情局部创建、调用、确认父页和 index++ 保留，不重复访问。L135–142 动作证据/计划/计时/索引/失败原因不得误删。
- 保留 personalListReadingTime、数量输入、列表活动计时、详情期间暂停、当前页确认；禁止改变阅读计划。验收：仍在动态页不得判返回成功；已在关于页不点击；陌生窗口不点击；真实返回才交付。

## A03 资料
文件 transactions/profile/ProfileTransaction.kt。
- L348–349 confirmed 是 readRoot 转发，删并替换调用；L363–409 两个 returnToComponent 收敛进 execute 尾部 L558–572，保留来源/目的排他、profileWindow、profileBackControl、RETURN_NO_PROGRESS/CONTROL_UNAVAILABLE，派发前重新定位。不得重复返回。
- L418–425 entry/scroll/back 是动作证据；readout/profileWindow/contact identity 是本次访问证据；dynamic/dynamicResult/dynamicDone 是跨调用子结果管理。一次访问内直接调用 PersonalDynamicTransaction，消费结果；不得在旧 B 消费者仍可重入时直接删除必要续接保护。保留 finished、Result、构造参数及 factory 签名；若局部终态无法与旧 B 兼容，冻结该部分至 C03/C04。
- L427–436 cancel 与 L579–582 finally：统一最终资源释放但不丢迟到物理结果；仍被旧父调用的 execute(false) 保持安全，不重新执行。L440–441 主线程保护保留。L447–498 RETRYABLE 不机械改 MISSING；真实身份冲突/缺失/不可确认严格区分。
- L514–552 访问数量 >10、browseDynamics、同资料身份、读取数量、子结果及父页证明保留；阈值决策归位留 C03。L475–509 ID读取/单次滑动/expectedId 不改。禁止改变资料解析算法。
- 验收：身份成功/冲突/缺失、动态跳过/执行、未返回、取消；旧 ConversationTransaction 与 Nearby 消费合同仍可编译及安全运行。

## A04 动态主业务
文件 business/dynamic-browsing/main/DynamicBrowsingBusiness.kt。
- L68–71 Flight/flight、L115–116 再执行取消、L237–253 子结果续接、L268–274 创建 Flight：原子改为 Selected 分支局部创建、execute 一次、读取新原生根、确认 DynamicFeed.matches 后消费结果；未返结束/延后本轮，无重复访问。旧可空结果按未确认处理。
- L66 selection、L146/169/200/203 选择对象比较：直接局部 chosen 与真实父页证据取代；acceptReturned 如有外部消费者先核实再处理，不改目标卡片重新定位。
- L80–106 returnToFeed：已在目的页不点；确认来源才定位，保留现有导航目标。所有未交付 root 用 finally 回收，包括无控件/未派发/替换来源；已交付 root 由 finish 回收。未确认不得宣称完成，禁止自动补点。
- L48 factClock 无消费者，删。保留 plan/started/index、pending 真实动作证据、PlannedWait、预算及随机选择。验收：详情返回消费一次，未返回不启动下一动作，停留和动作节律不变。

## A05 附近主业务
文件 business/nearby-browse/main/NearbyBrowseBusiness.kt。
- L53–55 PendingAction 仅包装 ActionStep，删；endingAction/closing/swipe 改 ActionStep?；checkpoint.action 改 checkpoint；retire(it.action) 改 retire(it)，不增包装。
- L57–59 Visit、L67 visit、L82–83 取消、L155–178 消费、L240–248 创建：与 A03 终态合同原子修改。直接执行资料并读新根确认 NearbyPage.matches；实际返回失败结束/延后，返回成功但资料失败按原规则继续；仍可能非终态的旧子调用不得丢失或重放，不能证明一次终态则将该子项延至 C04。
- L120–137 previousSwipe/Close/Ending/Child/Result 比较：改依据本次实际动作及页面进展直接继续，不建立新状态机；未确认时等待事实而非自旋。
- L69–73 重复 dynamicSelected 分支删，保留 NearbyPage.matches 和原拒绝码。L34 factClock 删。
- deadline 600–800 秒含子事务、preferProfile、closeAttempted、广告实际效果、结束导航保留；L270–308 不修改原有实际导航目标，UNKNOWN 不重放，非派发和完成区分。
- 验收：广告、滑动、资料访问、到期及取消；不把物理状态当作页面结果。

## A06 验收
逐批 git diff 检查只涉及五文件；保持 B 旧接口能编译。反查 Flight/Visit/PendingAction/factClock 及确认已退役对象，未完成项注明原因；资源回收和业务保护验证，按仓库已有构建/测试/架构检测执行；记录提交 SHA、CI 和真机 NOT_RUN（若未执行）。不修改 B 分支。