# Main 检查点

## PM-S3（私聊主业务执行精简；CI_PENDING）
- 基线 `69c8251ba809f811d150845a596a5a5e53cf730c`，main CI 48155521417 success。仅私聊主业务原两文件及现有 B01/治理登记；不改公共运行、子事务、规范及手势参数。
- 普通/历史遍历复用一份覆盖记录，保留必要方向进度及去重；局部未读/身份/目标缺证不阻断其他行及下一屏，未完整覆盖标记 DEFERRED；超限不再永久等待，覆盖不完整不得核销缺席历史访问；已排空未知/完成但无进展滑动依两次真实视口结束延期轮次，不重放旧动作；复用同快照解析，移除第二层步骤结果及平行选择状态。
- 原 B01 负向保护迁移为不得误判 COMPLETE，新增局部坏行、空视口、容量及未知滑动回归；保留边界双证据、写前访问意图、联系人绑定、未知发送和真实返回保护。1..48 为共享消息及持久化契约，本批仅局部延期，不擅改跨模块契约；PM-S4 核实。工程及真机待验收。

## PM-S2（页面指纹与任务准入收敛；main CI 48155521417 success）
- 基线 `9a8b79af9d726622caf8e3aa743cd4948a0a889a`，CI 48150095235 success。仅 Main；参考 PP-DEV 既有三组列表指纹和资料结构，不迁移旧模块。
- 列表指纹从作业行解析中分离；顶部消息标签、底部消息标签、搜索与联系人动作三组证据 OR，真实列表必须位于 pager 且排除嵌套活跃列表。明确选中招呼标签时阻断，缺少标签文字不否定其他指纹；完整用户行仅用于遍历和动作。会话详情复用唯一消息候选规则，编辑器、消息列表、内容解析按作业需要消费；资料页背景/折叠头部证据独立于操作能力，去除固定多层容器，返回仍定位实际唯一可用控件。
- 原 B01/A03 测试及登记等效迁移、补扁平层级与缺失局部组件、错误页及歧义反例；不修改规范、检测规则、公共调度、发送保护或业务作业顺序。PM-S3/S4 保留遍历与事务恢复专项。全仓 CI、设备测试待核，不核销。

## OBS-S7（全局正常滚动、故障独立归档；独立验证 CI 成功）
- 初始基线 `6e620a0bbd53f463196738a1182d29bb093efc28`，PM-R1 CI 48144267238 success；整合至最新 `1471c53f2586288cf769541a02066ec015f627ce`，完整保留 DB-01 及其工作流、检测与测试登记。本次用户明确：跨进程/会话/任务只允许一份逻辑正常日志，只有实际故障独立累计，成功导出消费已交付数据，按导出/首次故障时间命名。
- `ObservationStore` 原分段、快照、完整业务闭环保留与事件权威复用，正常分段统一写入 normal 目录、全局8MiB和分段上限；会话目录仅留恢复标记及损失检查点，不再决定日志容量或淘汰。故障目录以首次真实墙钟时间（毫秒）命名，冲突追加序号；按 Incident 聚合及冻结相关证据，故障全局16MiB受限淘汰，保留现有6MiB单事件/队列、64MiB全局及导出预算。正常取消不产生独立故障归档；真实失败无需 Throwable 即可登记 Incident，不伪造异常。旧平面分段一次性移动，保留原事件ID及附件；无法确定实际故障时间的旧证据/独立附件显式 unknown，不伪造时间；旧混合段保持原字节与关联，不重复写旧路径。
- ZIP v3 唯一 normal/events.jsonl 与各 incidents/<时间>/events.jsonl，截图/节点树使用生成的可识别名称及校验哈希，事件不重复；保留原进程标识、序号、相对时间和快照完整性，跨分组引用先作有界索引，拒绝消费损坏/遗漏的有效源证据。SAF 默认文件名采用本地导出发起时间（秒），保留系统选择目的地及私有临时文件安全命名。复用 PM-R1 真实保存并回读验证后的单次 confirmSaved/purgeExported，按原快照末序号在新目录中清除源事件和附件，保留新增尾部，不增加清理入口。
- 原 B05/B07 测试落点更新布局断言，历史会话配额保护迁移为跨进程全局8MiB及最旧普通分段淘汰、完整样本及事故保留；新增首次故障时间/同毫秒冲突/重复事件/合法取消与导出命名回归，保留原导出消费、现场容量、损坏证据及恢复断言；不修改规范或硬检测规则。独立验证分支 CI 48149200512 success：架构、全模块回归、Main/OCR 配对 APK 构建签名及发布均通过；仅临时触发分支配置与候选不同，不纳入 main。main 合入后 CI 待核；CodeQL 按原配置跳过，设备迁移与 SAF/故障现场、T14 退役模拟仍 NOT_RUN，不核销 MAIN-OBS-001。


## PM-R1（启动诊断、故障现场及导出消费；CI_PENDING）
- 基线 `25cdb4da9f94b212a8185165e4ba84ab18c2f0ba`，ACC-R5 CI 48138216477 success；真机 ZIP(4) 共503事件，最新49事件含8次 PAGE_AVAILABLE、1次通用 BUDGET_EXCEEDED，无成功 ADMISSION。未能凭旧 ZIP 确认实际 APK SHA；不猜测页面条件根因，不修改业务规则或规范。
- Inbox 原判定一次执行，固定无敏感内容原因覆盖搜索/列表/重叠、行结构/头像/时间/裁切；正常轮次观察 ADMISSION_IDLE 不当故障。自动未准入首次记录原因、同作用域持续2s申请代表性只读现场，后续最长30s间隔；原 Incident 聚合采样，预算四种具体原因纳入页面故障，不要求已有租约，仍严格验证运行/目标/窗口/代次及脱敏。无新增写权或业务调度。
- 导出内部已校验 ZIP 生成一次性消费确认，只有 MainActivity 实际 SAF 写入并大小/SHA-256 回读一致才调用。存储按实际导出各会话末序号消费，串行于持久化，混合段保留新增尾部并原子替换，完整旧段及对应已导出附件清除，旧会话仅剩已导出元数据时删除；未知文件或附件保守保留。部分/损坏原始有效证据未导出时不消费；失败/取消不消费。新事件、队列与业务数据完全不删除；现有运行累计统计及活跃 Incident 关联仍保留，已导出现场不阻断后续补采。无新管理器、文件或依赖。
- 新增 A03 两项（持续拒绝场景与四类预算），B01 一项（真实判定原因），B05 一项（未确认不删除、历史附件及混合前缀消费、重复确认和后续导出），扩充损坏附件导出不消费原始记录断言。完整 CI、真机准入/现场、SAF 失败/取消及连续两次导出待验收。


## ACC-R5（整页采集与故障证据容量治理；CI_PENDING）
- Main 基线 `5a24bc9bdf3e590677fce152d1b76356f073d7bb`，OBS-S3～S6 main CI 48131761151 success。用户真机启动后重复出现 BUDGET_EXCEEDED，原日志不能区分时间/节点/深度/字段；完整页面仍可能因业务指纹未匹配不准入。本次经用户授权仅处理容量链路，不改规范、页面匹配、发送、授权或 PP-DEV。
- 唯一整页采集预算 5000节点、64层、1500ms、单字段4096字符；保留单在途、包名/窗口/代次校验、部分结果拒绝写入、编辑/口令文本保护；轻量窗口/编辑查询原预算不变。首次明确 BUDGET_TIME/NODES/DEPTH/FIELD，仍保留其他旧原因。业务列表、公共详情、消息全页及 composer 不再重复施加512/1000节点及32层限制；独立单消息行64节点/32层上限仍用于内容确认。
- 故障树结构 JSON 上限4MiB，补已有只读焦点、长按、点击/滚动可用元数据，不新增正文、描述或编辑值；截图仍须完整结构脱敏。Observation.MAX_ATTACHMENT_BYTES 统一单事件合计、待写载荷及存储读回6MiB，编码/大小/哈希及隐私检查仍有效。截图1.5MiB、重要证据16MiB、历史64MiB及导出64MiB总预算不变；不能承诺所有现场永久保留。故障读取同一目标窗口，3s现场有效期不变。
- 原测试落点新增5项：精确上限与四种超限、私聊大页、消息大页、公共导航/输入大页、完整6MiB附件从队列、持久化到重启与 ZIP 实际字节读取，超额及隐私拒绝保留。当前 CI_PENDING，Android实际采集耗时、真实准入与故障截图/节点树导出 NOT_RUN，不核销。


## OBS-S3～S6（独立验证 CI_PASS，main 集中提交待 CI）
- 验证分支 `audit/obs-s3-s6-validation-20261208`，候选 `8e21d5948e73e5bd540a2aac11110ad63ea44d9f` 的 CI 48129392459：架构硬检测、配对 APK 构建与签名成功；观测 36 项中 `normalSessionRollsOldestOrdinaryEventsWithinEightMiB` 失败，App 测试因调用 internal `stats/recent` 编译失败。根因：NOT_IN_SCOPE 占位附件误占重要区、跨模块测试仍依赖已退役接口。修正队列和存储共享附件保留判据，保留真实现场缺失证据为重要；原滚动与队列测试扩充正反向保护。App 原用例通过唯一公开 submit/export 验证实际事件数、内容、脱敏及 manifest 的拒绝计数，不重新公开历史读取接口。修复 HEAD `299dca2a28cd222faf460fbf096b90107f705b87` 的独立验证 CI 48130811054 已成功：架构、全部当前模块回归与登记测试结果、双 APK 构建、签名、哈希核验及上传均通过。用户授权集中合入 main；本次只合并已验证的生产/测试文件，更新验证台账，main 自身 CI 待核。T14 在手动 CI 中跳过，现有模拟脚本仍有旧宿主接线删除锚点，未更新、未运行，不核销。
- 初始基线 `fb031ed51de2c25bbbec57d6688ad986ac541b51`；整合至最新 `9133545becc8e5d8b4c2e2c6539ed5a8c7654b6e`，保留 UI-R3（48125659344 success）与 RUN-R5（48127557718 success）。不修改规范、生产流程、OCR wire/算法、发送门禁或其他分支。
- 按用户裁决完整退役实时订阅、人工摘要、重复指标及 Incident 文件、历史公开读取、旧单文件格式、无调用采样辅助方法及附件索引；保留统一 ZIP manifest/events/实际附件，附件路径与哈希直接关联事件。严格 JSON 类型/边界/隐私校验保留；只合并确有重复的字段校验，不强行反射化。已退役订阅测试改为公开接口不存在及单事件权威断言，恢复夹具使用现行分段格式。
- 根租约只读摘要沿父子授权传递，AI 请求、OCR 原始请求/异步 drain、同步会话调用作用域、消息事实使用同一根任务 ID、代次及原始请求/页/回复摘要，不从当前全局任务推断归属。宿主唯一转换入口附加 STEP；AI 驼峰字段规范化，AI/OCR 共享既有属性容量分组，保留隐私校验。独立 UI/OCR 管理事实不附加业务归属。真实私聊轮次完成才通过 release 报告 COMPLETE，未处理项明确 DEFERRED，普通释放 ABORT。故障轮次冻结原证据及后续恢复事实、正常轮次仅成功完整保存后替换旧样本，容量淘汰及缺失显式统计。OCR drain 未完整标为重要诊断，迟到事实保持原归属且不得混入新轮次。
- 宿主仅保留单在途现场读取资源；Incident 唯一聚合，采集缺失可补采，权威轮次边界关联证据而非猜测故障已恢复。普通页面过渡不取证；启动恢复报告进入 manifest，删除历史事件内存副本。保留原有有效安全和权限保护。
- B05、A03、AI、会话及 B07 原测试文件新增/扩充回归：根授权摘要继承、明确轮次结束、普通 WARN 不占重要容量、故障滚动/冻结与后续恢复、跨模块正常样本和迟到隔离、AI 事实归属、会话作用域释放、OCR 字段及原始页关联、取证失败补采与 Incident 边界。测试归属同步登记。独立验证已完成常规工程门禁，main 最终 CI 待核；真机、完整恢复与退役模拟 NOT_RUN，不核销 MAIN-OBS-001。


## RUN-R5（显式目标应用唤醒；CI_PENDING）
- Main 基线 `d36c1c77b0324ac13ad26fc94fc129d6b6e1eb15`，CI 48125659344 success；用户真机发现首页启动未唤醒目标，实际源码仅设置目标并 runtime.start，缺少 Android 启动请求。按用户授权修复，不变更私聊或公共运行层。
- 首页显式启动读取现有唯一目标配置，用 PackageManager.getLaunchIntentForPackage 查找系统启动入口；缺失时提示且不启动运行，入口存在则沿原先 runtime.start 后调用 context.startActivity。派发失败（ActivityNotFoundException/SecurityException）撤销本次运行并提示；仅记录原 UI 观测入口下的脱敏启动请求事实，不将请求提交当作实际到达或业务成功。停止不唤醒目标，后台恢复不自动重复打开目标。
- 为既有自定义包名选择兼容 Android 11+，清单只增加 MAIN/LAUNCHER intent 可见性声明，不请求 QUERY_ALL_PACKAGES、不枚举已安装应用、不添加权限或服务。应用确实到达及私聊合法页面仍由原 runtime 和业务准入确认。
- 无新增生产文件、模块、管理器、调度器或存储。现有 app JVM 测试只有 JUnit，未引入额外 Android UI 框架或以文案断言代替平台验证；完整 CI 待执行；设备需确认默认/自定义目标、未安装/无启动入口、系统拒绝、冷启动子页及停止行为。


## UI-R3（CI_PENDING，设备待验收）
- Main 基线 `fb031ed51de2c25bbbec57d6688ad986ac541b51`，CI 48118644167 success。用户真机视频确认 AI 全屏配置返回直接退到桌面、OCR 管理跳转风格不协调；用户批准固定原 86% 宽、外框静止，内容水平切换 220ms 平滑减速；系统返回逐级回配置及首页，右上关闭直接回首页。
- 原 SettingsMenu 唯一拥有内部子页和动画，UiHost 提供现有三个内容视图，Activity 仅转交系统返回；恢复配置时保留已选二级目标，不主动唤醒插件。删除 AI 旧全屏挂载、OCR 管理 Dialog、校准 Dialog 及各自重复标题；一级开关、外框/遮罩和导出路径保持原契约。
- OCR 管理实际附着窗口及代次替代管理 Dialog 焦点核验；嵌入页保留于具体操作弹窗后，离开配置即取消旧 UI 持有资源及回调。原 OCR 测试/插件安装/卸载/人工核验预览、AI 密钥编辑及安全逻辑、校准预览语义保留；不改底层模块。新增层级进入/完成/返回/完成观测事件，复用原入口。
- 无新增生产文件或导航管理器；现有 app JVM 仅 JUnit，未引入 UI 测试框架或以字符串断言冒充设备行为验证；完整 CI 待执行，真机复测动画、各二级返回、系统授权/图片选择/密钥编辑、OCR 主动唤醒及导出回归。发现独立个性化页面也未纳入 Activity 返回分派，本次仅配置菜单边界，不顺手修改。

## OBS-R2（CI_PENDING，真机待核）
- Main 基线 `8fa5f06430bbe94dca7b7bab00a4ef406f37707d`，AI-S2 CI 48116953902 success；并行 PM-S1 更新至 `93499c2fda4e3be9caa204222d1185f3308c96a2`，比较确认生产与测试文件无交集，治理文档按新基线合并，整合 CI 待验证。旧导出本次运行 invalidInputs=298、两次插件诊断收到284条；拒绝原文与实际开机时长未留存，不宣称逐条归因。
- OCR v1 wire 保持兼容，宿主复用每次 Binder 调用已有单调时钟起点，计算 plugin_request_offset_ms；早于起点的时间不伪造为零。原 elapsed_ms 仅承载真正阶段耗时，不再被 wire 时间覆盖。删除重复状态绝对时间输出，保留权威状态、顺序及统一观测自身时间；状态机内部时钟及原测试不变。
- 性能拆分保留实际耗时、指标、请求/尝试/关联和相对时间。现行隐私、容量、观测底层及 OCR 算法/插件 APK 不改。原 A08 drain 用例用长开机时钟验证偏移/真实耗时与结束计数，B07 性能分组断言扩充并新增真实 Observation.submit 接收与敏感输入拒绝回归；CI 与长开机真机导出待验证，不核销。

## PM-S1（私聊运行接线精简；CI_PENDING）
- 基线 `8fa5f06430bbe94dca7b7bab00a4ef406f37707d`，AI-S2 CI 48116953902 success；PM-04 CI 48112124893 success，含独立退役模拟。保留 AI-S2 和并行成果，不改规范、PP-DEV、消息或发送规则。
- 自动与显式请求共享 admit 内部唯一匹配与授权，保留同页全候选冲突、新鲜证据、代次及动作门禁；正常无匹配的自动观察不伪造准入故障。删除无人调用的 newRound，主业务内部 drive/定位不再向外暴露；真实 DetailStarted 类型替代诊断字符串。
- 轮次完成保留有界列表比较事实并释放根租约，不把轮次完成当发送成功。相同列表的版本变化不立即重跑，实际可见行/作用域变化唤醒；保留30s级别的有界补查，覆盖不可见未读与未完成任务。未增加业务定时器或持久化状态。首页目标读取现有 AccessibilityAccess 权威配置，单默认值，不另存显示/包名副本。
- 原 tick worker 同时执行取消/连接重检，阻塞会话事务的确占用该线程；增加仅由原 tick 提交的单在途串行执行通道，无第二调度器。调度可在事务等待期间撤权、取消及重连；撤权中断旧执行，实际退出前不再提交另一业务 step；旧代次不写新状态。保留全部原动作及消息写前/回执保护。新 A03 自动单次匹配、阻塞撤权与串行回归，B01 完成轮次唤醒回归。
- 当前候选回读及 CI 待核；真实设备停启、服务重连、可见/离屏新消息、历史任务及发送闭环未验收。无新增生产文件或独立功能；[pm-retirement] 重新验证删除边界。


## AI-S2（CI_PENDING，设备待验收）
- Main 基线 `ff197c994cb293d5e76a257d496d642fa9c38039`，CI 48113190720 success；用户明确要求退役独立云端授权机制与附加 UI。Key 显式保存启用，清空撤销；有效 HTTPS/模型配置及现有请求代次、隐私/脱敏/业务授权仍必须满足。保存配置不发起模型请求；旧请求失效继续由既有 revision/配置校验控制。
- 原加密文件、Keystore、AAD、原子写及读回核验不变。内层 JSON v3 不写独立授权字段；v1/v2 兼容读取仅保留此前已授权的 Key，明确未授权的 Key 返回空并须重新输入保存，不静默启用云端传输。旧文件不在读取时重写；下一次配置保存进入 v3，旧版本不支持回读 v3。无新增运行状态、存储或管理器。
- 页面移除独立授权、确认弹窗及底部状态说明；外框按实际已保存长度显示星号，不返回密钥明文。仅在密钥编辑框保留一条必要启用/撤销及脱敏传输说明，不额外确认。原 A07 测试迁移到真实 Key 启停及重试撤销，新增旧格式安全兼容回归；其余断言不变。实际 Android 编译/CI、真机保存/重启/请求待核。298 条观测输入拒绝不在本次施工范围。

## PM-04（真实运行接线；CI_PENDING）
- 基线 `8e68051be0a56abde0916eb43bf381dcfdf3a2d0`，CI 48109459238 success；PM-03 CI 48103875613 success；保留 FMT-01 官方 Kotlin 格式及用户单账号裁决，不改规范、PP-DEV 或业务页面识别规则。
- 首页现有图标真实调用唯一 runtime.start/stop，读取真实运行意图更新展示；默认目标实际配置为 com.immomo.momo，不启动第三方应用、不要求本方账号。用户切换页面，主业务仍用实际页面自主准入；非列表/冷启动详情不得获得新租约。进程宿主注册一个私聊实例；移除其 import + register 调用即可切断业务接线。
- runtime 现有单一 tick worker 按实际页面和已有 requestAdmission 驱动 opt-in 业务，原根租约在子事务持有叶子操作权时仍可推进父事务协调；原授权/回执/页面版本门禁不变；等待沿用 500ms 至30s 退避，事件即时唤醒；轮次结束释放根，重新准入。停止先撤权，现有在途调用按各自取消/超时退出；未引入第二个调度器。无障碍重新连接在合法列表重新准入，持久化记忆续接；进程死亡后需用户重新启动，冷启动子页不接管。
- 新增 A03 自动运行、子事务授权连续及 stop/restart 代次回归；A01 退役残留反例；沿用已有 PM02/03 列表和历史回归。真实完整黄金轨迹尚未取得，不冒充端到端验证。
- 临时工作树私聊退役脚本由本提交 CI [pm-retirement] 显式运行；只移除模块、宿主接线和相应构建/测试登记，不删共享会话、AI、事务、运行或其他测试。验证剩余生产引用、全登记回归、Main/OCR APK、DEX 及 Manifest。真实工作树不删除任何业务源码。CI 及设备均待核验，不能提前宣告完成。

## PM-03（单账号收尾施工，CI_PENDING）
- 初始 Main 基线 `3bd1176b0cff3428e03289954ac81695642524a3`，CI 48089641708 success；整合基线 `2aaf2c3b0d63cca5ed23d6c91bdf22bbc84a2d1d` 保留新增业务回归保护规范；AI 断言治理 CI 48088860079 success。用户明确裁决当前单账号使用，不建设本方账号采集、持续验证、登录或多账号管理。私聊仅以真实列表结构自主准入；公共会话以资料页确认的对方平台ID构建直接会话，本方账号不再是调用参数或启动条件。
- 第10、12分片及原隔离保护不修改。旧加密快照的四字段分区编码保留，单账号生产入口使用固定本地数据分区而非伪造登录账号；历史旧分区不自动混合、不删除。v6 新增访问意图记录不含本方账号字段（前序 v6 候选从未合入 Main），兼容读 v1–5。当前仅支持同一本方账号使用；更换本方账号不得继续混用同一份本地会话数据。本批不提前建设切换界面或自动迁移。
- 私聊 worker step 使用现有 runtime 授权；点击前持久化访问意图，公共详情调用原资料及消息事务，按真实对方ID写入绑定；消息事务复用 AI、历史上下文、输入及已存在发送状态，去重得到的真实 task ID 同一加密快照持久化；实际返回列表后主业务推进。失败或未知保留意图，不重发。正常未读到顶后才下行补查历史，精确旧行提示及原未读证据可恢复此前尚未创建消息任务的访问；变化行提示仅允许恢复既有任务，禁止猜测旧未读。
- 完整连续扫描且独立确认物理底部后，对未出现的记忆定位提示核销访问义务（不删除联系人历史、消息、发送任务及回执）；已见同名但身份歧义、扫描截断或失去连续性不核销。昵称/预览/时间仍是定位提示，不是平台ID；改名导致原提示不可找到时，仅核销访问定位记忆，后续新未读仍受原发送记录保护。
- 原 B01 新增2项（历史优先级及缺失定位核销），B06 新增4项（写前记忆、原权威任务别名、写失败、单账号直接会话与旧分区隔离）。沿用既有架构检测，增加私聊向公共事务和会话API的合法单向依赖，不添加新数据库、调度器、生产文件或账号管理模块。
- 验证边界：当前仅完成候选静态源码与文件回读，完整 Android 构建/CI 待核。PM-04 负责真实注册、启停、运行驱动与删除模拟；资料页到达、未读证据、视口身份变化、原任务及未知发送真实续接尚需真机验证。未证明整条业务黄金闭环，不核销。

## OBS-R（CI_PENDING，真机待核）
- Main 基线 `8594341f54634ac3ccdd1482c96689f5931dfa21`；SettingsMenu.refreshAuthorization 状态文本 Authorization: GRANTED/NOT_GRANTED/UNKNOWN 确认命中现有凭据正则；改为 Accessibility state + 原枚举，实际状态、事件名、结果、提交链路及隐私校验均不变。
- 旧导出 9 条拒绝与三类各三次状态读取吻合，拒绝原文未留存，不宣称逐条直接核实；原 B05 ObservationTest 新增三状态接收及凭据拦截回归（真实 Observation.submit），不是 Android UI 端到端测试。
- 无新增生产文件或观测机制；保留并行 AI 施工。OCR-R5 CI 48083410393 success；本次 CI 与设备重新导出待验证，不核销。规范引用的 BUSINESS-REGRESSION-PROTECTION-POLICY.md 在当前 Main 不存在，按现行 AGENTS/15 节保留全部有效测试，未擅自补建文档。

## AI-ASSERT-01（提示词断言治理，CI_PENDING）
- Main 基线 `f71b3efd2099c9fdb86c6c73170aaedb0dd3f17f`；CI 48086918926 实际失败仅 AI catalogAndPromptPreserveAllSixDimensions 与 App catalogContainsSixGroupsAndTwentyNineOrderedChoices 两项；架构及配对 APK 构建 job 通过。保留用户 `5a5914c` 的全部提示词和界面名称修改。
- 断言替换映射：旧性格风格/暧昧原文前缀、保存后固定“回复长度：20字以内”替换为 6 维度/29 个稳定有序 ID、默认配置及实际所选指令在系统消息内出现（全选项、全部 provider、两种协议），自定义偏好仍须实际进入请求；旧 UI 首尾固定名称及默认显示文案替换为完整目录名称、选项 ID/顺序、默认 ID/对应实时显示名一致，重命名 defaultsMatchTheFrozenDisplayContract 为 defaultsMatchConfiguredIdsAndLabels 并更新唯一清单。
- 旧 additionalProperties 字符串计数替换为实际 DeepSeek 两种请求 schema 接入与 JSON required/属性/动作/禁止额外字段结构保护；OpenAI/兼容接口校验实际 schema 与模式一致。系统/个性化自然语言、展示名称、标点、段落排列不做固定原文匹配。保留全部隐私/脱敏/上下文/三次提交/兜底/解析/取消/授权断言。无生产代码、规范、架构门禁变更；原 19 项 AI/个性化测试均保留执行。远端完整 CI 待核；不提前核销 PM-02 或启动 PM-03。

## PM-02（候选实现，未验证）
- Main 基线 `6f6ba73ae08a3ef2d200170c088f9ec39119687f`；PP-DEV `b61a5b7` 仅参考已确认节点与业务规则，不迁移代码。采用搜索入口、同一真实用户行头像交互结构正向准入，不依赖 Activity、昵称黑名单及消息预览语义。
- 新增独立 `business/private-messages`；唯一节点读取合同增加只读聚焦/点击能力元数据；未读角标与小火花分离、两次新鲜稳定边界证据、物理顶部/底部、原授权物理滑动及回执、普通会话选择。昵称与预览/时间组合仅作为临时视口提示，不作为持久身份。
- B01 新增 8 个单元测试，A01 增加模块依赖反例；统一 Gradle、测试清单和架构入口登记。尚未执行完整 Android 构建与 CI；账号身份、会话子事务、持久化历史恢复、真实启停及真机均待后续，不宣称闭环已验收。

## OCR-R5（CI_PENDING，真机待验证）
- Main 基线 `fa9e3853452b7c077c04df02a077d8d679153f1a`；OCR-R4 CI 48082020581 success。管理扫描经唯一 OcrManager 诊断监听及 FreedomApplication 转换到既有 Observation；管理探测不推进识别生命周期，不持有业务状态或改变 Binder/权限/协议逻辑。
- 每次管理扫描独立 scan 请求与 UI 关联，实际探测轮次在既有回调源绑定；只传允许的布尔/计数/枚举事实（候选、服务/包启用与停止、Binder 接受/存活、唤醒及释放结果），不提交原始异常文本、UID、路径或时间戳。三处安装但未核验的界面统一消费真实报告，区分绑定拒绝、超时、协议、权限等；不声称签名核验失败。
- 原 A08/B07 文件增加3项回归并登记；无新增生产文件、模块、观测出口。完整 CI、实机绑定与综合导出证据待核，OBS-R 仍未施工，不核销。

## OCR-R4（CI_PENDING，真机待验证）
- Main 基线 `c9cbe4db2c4b9602e03701464224f9adc6195dc2`；真实故障截图显示发现服务但 bindService=false，现有导出缺少管理扫描 OCR 事实，不能认定 Android 拒绝绑定的唯一根因。
- 纠正已有接口授权：首次从配置打开或主动刷新管理页可受控唤醒；被动恢复扫描及业务默认不获 Activity 唤醒权限。UI 工作线程经有限主线程查询当前 Dialog 的显示/焦点/代次、宿主前台状态，已关闭或过期请求拒绝唤醒；唤醒导致的 Activity 返回不重复启动仍在途的扫描。保留已有 Binder 注册与签名权限、协议、禁用、连接代次检查，不迁移插件算法。
- 已有 probePlugin 的连接失败重试次数不增加，仅限定一次主动唤醒尝试；新增原 A08 测试文件 1 项唤醒范围及次数回归，原测试保持不变。无新增生产文件或模块；完整 CI 和真机绑定/识别待核。OCR-R5 的管理扫描观测接线和错误显示及 OBS-R 仍待施工，不核销 MAIN-OCR-01。

## FLOAT-01（FLOAT-R1/R2 合并施工，CI_PENDING）
- 初始 Main 基线 `8040d53dcc666059dbb07355fc5cc82f5fefe6ef`，并行 OBS-S3 更新到 `d24fb3d5988ac10a014beabc979faba05558750e`；保留其全部有效改动，仅在最新进程宿主和治理文件增加浮窗接线。PP-DEV `b61a5b7` 仅只读参考：54dp、240ms、25% 向外隐藏、0.42 初始垂直比例、60dp/92dp 快捷项；独立闲置 3 秒是本次新增决定。
- 退役唯一应用内 FloatingPreview；非导出 specialUse 前台宿主按用户显式开启与悬浮权限创建小型 WindowManager 窗口，关闭/权限撤销/服务销毁清理。不得依赖无障碍授权、主程序页面或运行意图。仅可见按钮区域触摸，菜单收起恢复闲置计时。
- 配置开关查询实际窗口状态；系统授权返回保留面板；快捷导出复用已验收链路，节点检查保留原合成预览，不声明真实外部节点可视化。统一观测由现有进程宿主接线。
- 新增独立 A05 浮窗布局几何契约回归（左右边缘/裁切触摸面积/纵向边界）；现有 UI、业务及测试门禁不变。Android 编译、CI 和真机交互待核；不核销。正式 APK 交付仍受设备验收约束。

## CD-S1 会话管理模块精简（CI_PENDING）
- Main 基线 `e705135cda539a966c903e0abd5510483e57d455`，AI-S1 CI 48066405765 success；本次只操作 main，未改规范、AI、业务流程、模块边界、文件/目录数。
- 生产唯一调用者 transactions/message 已使用 reconcileLatest；退役 record、context、history 原始历史查询及 matchingReplyTasks 预留查词接口，消息证据和话术哈希仍存原加密快照，任务按作用域/触发 ID/回执哈希/状态/冷却联合保护不降低。旧测试通过真实 reconcileLatest、实际生成 ID 及加密 codec 快照检查，不再借生产旁路注入 ID。
- 仅以确定的有序连续链合并上下文：退役 messageAtMillis 时间排序及三套合并分支；旧字段保留序列化以免丢失已有证据。旧快照没有链时只使用最近可证实的同批次顺序作为起点，不将观察时间当作发送时间。已断开的旧记录保留但不加载模型。偏移匹配先排除不满足真实未读证据的候选；若竞争只在历史、所有可行匹配均在真实未读尾部之前且该尾部无历史重复候选，可单独建立新链，无法唯一确认当前消息时仍拒绝猜测。保留旧数据、原始质量、部分投影及顺序。
- 认领和恢复认领共用实际状态转换；已证实未派发和派发前失败共用失败持久化，分别保留证据门禁。加密快照保留旧密文认证及原子写入，编码一次并对实际回读的认证明文逐字节比较，消除二次/三次编码；保留异常后的重新读取。未证实 V1–4 从未部署，兼容读取保留，V5 格式及保留周期不变。
- 测试退役映射：原固定 ID/独立历史时间路径断言迁至真实入口分配 ID、连续链、断链不混入、无证据 ID 拒绝；同文不同消息、OCR 修订、跨账号隔离、30 条上限、未决发送不驱逐、回执哈希与冷却/恢复/原始正文保护保留。capacityRefusesNewWorkWithoutEvictingUnknownAndHashLookupIsScoped 更名为 capacityRefusesNewWorkWithoutEvictingUnknownAndReceiptHashIsScoped，旧未调用查词断言改为实际未知任务作用域与回执哈希断言。新增竞争历史不阻断独立未读及再观察身份不变断言。
- 完整 Android/CI 待核；真机、真实联系人绑定、未读计数和统一恢复实际接线 NOT_RUN；不核销。

## AI-S1 AI 独立模块精简（CI_PENDING）
- 基线 `7b899308f32e649ee309b562ef8877faf69423a5`，CI 48064093362 success；只操作 main。施工时并行 OCR 修复推进至 `e388274e6022eab2bb057d8962334e641a35e02d`，生产文件无重叠，保留 OCR 修复及台账，整合后重新执行 CI。实际固定 temperature=0.4、token=256 保留，退役无效配置及页面透传；现有加密设置 JSON v2 可读取 v1、保留全部有效配置/密钥/授权/超时/个性化，旧无效字段不再写入，不支持旧 APK 反读 v2。
- 本地凭据及敏感内容规则单一来源，保留场景差异（输入风险、历史排除、相邻凭据、回复安全），一次脱敏后构造各次独立请求；原远端协议、预设、九项解析错误及三次重试/本地兜底不变。保留会话数据入库证据检查与 AI 独立出网边界格式检查（非重复 OCR/图文识别），删除 AI 内部重复空值/占位判断；不新增依赖或公共工具。
- 配置读改写使用唯一 repository.update：认证读取、原子写入、真实回读验证，退役原额外认证读取及调用者再次读取；每次请求/传输/响应的实时授权和取消检查保留。退役测试专用 parse 包装，测试直接走 parseDetailed。
- 用户明确强制退役 WAIT/DO_NOT_REPLY 下游行为：AI 远端解析内部保留，成功出口只允许非空回复；删除 completeWithoutSend、NO_REPLY、事务分支与宿主观测映射。旧持久化记录不清空。原 preDispatchFailureDoesNotRestartModelAndNoReplyCreatesNoReceipt 按授权替换为 preDispatchFailureDoesNotRestartModelOrCompleteWithoutReceipt，保留失败不重新生成及零发送回执保护，新增失败不标记完成断言；远端 WAIT/DO_NOT_REPLY 重试测试保留并覆盖三次均不回复的本地兜底，配置夹具断言一次读改写只两次读取。旧无效配置值断言退役，实际参数断言保留。
- 不改规范、不新增文件、不改消息身份、历史合并或存储兼容；其余会话管理精简留 CD-S1。未运行本地完整 Android 构建；现有 CI 待核，实际服务商、真机 Keystore 和业务发送 NOT_RUN，不核销。

## MSG-R3 收尾（CI_PENDING）

- Main 基线 `552aa13e9e7f2ebf95be73d922ac9fff3af71f69`，CI 48055505699 success。施工期间 Main 并行推进 OCR-S1 至 `0e1d6a57b7f4dc36eba993a840eb05bce5dbc061`，生产文件无重叠，治理文档按实际变更合并；该 OCR CI 48061719908 尚待确认，整合后完整 CI 重新验证。用户授权一次收尾提交；不改规范、不新增文件/模块、恢复调度器或业务。PP-DEV 不修改。
- AI 唯一出口继续保留原格式检查、云授权及三次提交；所有上下文风险行本地筛选（当前风险阻断，历史风险排除），手机号/身份证/邮箱脱敏及回复安全支持全角检测，相邻凭据提示及独立值本地识别，自定义提示风险阻断。规则并非通用本地模型，不能证明未知格式的全部敏感信息被识别；实际网络隐私验证 NOT_RUN。
- conversation 唯一数据所有者按已核实最新会话的有序重叠分配/复用本地 ID；相邻锚点允许中间 OCR 修订；同文不同位置区分，竞争匹配不猜；无重叠仅有真实未读证据且无相同历史候选时分配本地 ID，不能凭观察时间伪造历史发送顺序。现有加密 codec v5 向后读取 v1–4，只增加最近经重叠确认的历史链起点，已建立链跨视口及进程保留顺序，断链不混入旧历史。真实样本下重复文本及无锚点仍可能暂停。
- 公共消息事务退役 RowIdentity、逐行父证明与父提交 triggerId/unreadIds；父业务只提供实际会话级归属、直聊、最新位置及未读数量证据，事务自己完成解析、有效未读尾部、调用数据匹配及消费上下文；新联系人只提交最新未读；已确认非文字尾部允许回看可信未读文本，不跨不确定尾部。原确认、续发、授权、回执不降级。
- 统一恢复接线核实：RuntimeTransaction/PublicRuntime 的子授权、回执和结果归还仍是唯一通道；Main 当前没有实际 RuntimeBusiness 注册/恢复唤醒调用者，MessageTransaction 仅宿主工厂，不能冒充完整统一恢复。后续主业务通过真实授权启动或恢复原事务；本次不另建恢复机制。真机、实际联系人/最新位置/未读数量与运行恢复集成均 NOT_RUN；不核销。

## OCR-S4 OCR 收敛终检（工程基线 CI PASS；最终描述纠正 CI_PENDING；设备验收 BLOCKED）
- 初始基线 `552aa13e9e7f2ebf95be73d922ac9fff3af71f69`；S1 `0e1d6a57` CI 48061719908 success、S2 `0d3e53e6` CI 48063121084 success、S3/本批核验基线 `7b899308f32e649ee309b562ef8877faf69423a5` CI 48064093362 success。仅 main；本批生产差异只纠正 PluginInfo.description 中已退役的“按需下载”描述，不修改算法、模型清单、协议、测试或规范。
- 逐模块源文件清单复核：ocr 7→6 文件，3223→2929 行；ocr-plugin 14→14 文件，2730→2396 行；ocr-plugin-api 11→11 文件，290→294 行（Kotlin/AIDL 含注释空行，不含构建期生成 SDK）；管理 UI 799→796 行；合计7042→6415行，净减627行、1个生产文件。成熟 PaddleOCR 七个自有算法源、构建期固定 SDK 和三个模型哈希不变。
- 退役核查：OcrPluginSelection.kt 删除，OcrManager.bind 走 host.bindPlugin/probePlugin；queryOcrService 固定包及组件，管理查询与识别共享准入，installer 仅允许专属包。模型 ensureInstalled 只读取签名 APK 内置清单和资产，固定单模型，完整文件校验、私有目录、暂存/恢复保留，运行时目录刷新/在线下载及插件 Manifest INTERNET 退役；构建期下载、宿主 APK 下载不属于退役。原私有目录缓存仅停用不额外迁移清理。
- 实际消费者：FreedomApplication 通过 OcrManager.shared 进程单例，OCR UI 的 preflight/recognize 与 message/momo/MessageVisualOcr.recognize 使用该入口；transactions/message 传入同一 OCR 能力，观测经既有进程监听接入。v1 AIDL/Parcelable 布局不变；recognizeText、raw 图像选项、旧能力键仍是兼容边界，不在未完成跨版本设备验证前删除。管理 UI 的列表外形、重复快照构造及宿主便捷查询是剩余小型精简候选，未证明全仓/外部消费者闭合，不为追求行数另造抽象。不能宣称每一行均必要。
- 工程证据：CI 48064093362，架构 Python 30项通过；所有登记模块测试实际执行且报告准入通过（含 ocr 与 ocr-plugin），Main/OCR debug APK 构建、主 APK 任务图隔离、签名一致、产物哈希及上传成功。主 APK SHA-256 e8be228faab946e49b5d728f045fb31423ea7c5998c0fffae9373157bd3fb95d；插件 SHA-256 bc78abc10357fa02ba8fc2cda0d3d773468313cdb94b6306fb7ba3f505354ea2；配套开发证书 SHA-256 5869d5e5eddae03db76c682f9a5b516f6e6180676d3f83b3615cc69b295620d9。工件 Freedom-OCR-paired-candidate-48064093362-1 (16170126292)，Gradle-test-reports-48064093362-1 (16168802616)。CodeQL 按现行条件跳过；未下载工件独立解包、未做全模块删除模拟、未执行本地 Android 构建，不以 CI 代替实际 D01–D11 设备测试。实际 HTTPS 发行地址、正式签名/跨版本互操作、API23–25 原任务与 Main minSdk26 冲突仍保留不核销；最终描述纠正提交单独记录 CI_PENDING。
- 当前停止扩张 OCR 结构；仅凭已验证新证据继续处置必要缺陷。MAIN-OCR-01 保留于审计台账，核销索引不增加条目。前三阶段历史明细可由固定提交和 CI 追溯。

## MSG-R3 公共消息事务技术纠正（CI_PENDING）

- Main 基线 `4e0a322ded39ed51a71c83cd639d20d58059cb3c`，MSG-R2 CI 48052947916 success。PP-DEV b61a5b7 仅读取字素分段、发送匹配及原始队列恢复技术，不迁移旧协调器或新增模块。用户明确第09分片 2–3 改为随机1–3，禁止多字符一次性填充，500–900ms逐段实际回读等原约束不改。
- input 原确定性分段替换为扩展字素1–3、有候选时随机并优先标点/词界；原精确读写/取消/节律不降低。每条待发消息持久化随机种子和最近已回读前缀，重建同一分段计划；续接时必须重新确认精确检查点及原输入前缀（空编辑器可重新输入），未证实的部分输入不猜测拥有权。
- conversation 原加密原子快照 codec v4 向后读取1–3；仅未确认段保存原始正文，确认后清除正文、保留哈希/回执；准备及逐条确认保存当前有序消息基线与可信投影摘要。历史格式不合格及纯符号排除，既有联系人的时间/锚点合并仍须真实时序证明；不把观察时间伪作发送时间。旧版本缺失原文不猜测补齐。
- 公共消息事务在同一确认链增加完整 OCR 独立行拼接（只去掉 OCR 行间分隔、保留原始消息修订），数据回执仍验证实际待发正文哈希。未知发送先两次新鲜只读确认；持久化已确认前缀后仅当前授权、同会话与精确检查点成立时续发原始待发段，不重新调用AI、不重放未知或已确认段。退役原始剩余正文不保存/不续发路径与远端 WAIT 直接完成路径；保留冲突、发送结果未知及现有动作安全门禁。
- 保留现有 MessageTarget 独立身份接口：旧 ChatMessageIdentity 几何/邻居哈希不是平台永久ID；没有主业务真实节点样本/永久身份来源，不能假造稳定身份或把不确证视口当同一会话。主业务与公共事务的真实绑定供给及已确认视觉尾部裁决待真实接线/用户规则，不宣称完整闭环。现有测试及登记更新，远端 CI 待核，本地未执行完整Android构建，实际设备/历史密钥恢复/发送 NOT_RUN；不核销。

## MSG-R2 AI 成熟技术继承与三次提交（CI_PENDING）

- Main 基线 `0811358d46f04ba6cc91f2851fc6b77ad382a84a`，MSG-R1 CI 48049766785 success。PP-DEV b61a5b7 仅为技术事实依据；不迁移类文件。恢复原四个 OpenAI、两个 DeepSeek 预设，退役新增 deepseek-chat 预设（已保存自定义配置不强制改写）。保留加密、授权、角色、提示词、参数与供应商请求协议。
- 原 AI 唯一生成入口三次有界调用，严格 JSON→简化 JSON→简化 JSON；两次均沿用 Main 已有 2500ms 间隔，不引入未启用的旧纯文本降级。远端空/错误/无回复决策统一继续，第三次无可用正文返回全角 ？？？ 且 localFallback=true，不伪造远端成功；本地安全、授权、配置、取消不兜底。退役 retryFormat 重试裁决及前两次 WAIT/DO_NOT_REPLY 直接返回路径。公共事务现有 REPLY 入口自然消费结果，不另写重试。
- 恢复兼容数组 text 提取、九项固定解析原因、HTTP 状态及固定供应商错误字段词表、DeepSeek x-request-id 安全筛选、内容/推理状态、finish reason、Token、耗时；现有统一观测入口交付。请求记录为实际脱敏 payload 摘要及条数，不保留可识别会话正文/凭据；旧分支明文脱敏上下文归档不照搬。
- 三项已授权退役行为测试改为三次上限、远端 WAIT/DO_NOT_REPLY 与本地安全区分、各 HTTP 失败同一预算；新增九项解析原因测试，原有授权/取消/安全/协议/隐私检查保留并扩展。真实 API、设备 Keystore、实际发送 NOT_RUN；本地完整 Android 测试未运行，待现有 CI。上下文源头过滤与消息发送/恢复留 MSG-R3，不修改 input/、事务、数据或规范。

## MSG-R1 消息识别与解析技术纠正（CI_PENDING）

- 用户授权仅 main；初始 HEAD `9fb45532ec2e4b002a42efb187598e441e02e208`，基线 CI 48039546249 success。PP-DEV `b61a5b7eed16bdbefa381ceb5146ae64a2ac4412` 仅读取其正向消息归属、正式正文、OCR 候选及头像 ID 技术依据，不搬运源码。
- 在原 MomoMessages.kt 删除卡片枚举/黑名单、动态和互动分类、文案枚举、祖先名称和气泡/头像几何方向推断；完整非消息行按 AUXILIARY 排除，正式载荷缺证及截断仍不冒充非消息。方向仅由同根唯一合法头像容器 ID 决定。保留原有截图及授权边界、媒体正向分类、原始文本和结构证据。
- 移除解析层先到先得 OCR 配额，由原 MessageVisualOcr 的 20 个目标/60 秒预算对最新行优先执行，输出顺序不变；超预算仍保留结构与未识别证据。现有 Unicode 带文字标签/独立区域复认算法保留，补充 🈶 语义保护；未经真机校准的普通 OCR 0.80 门槛不修改。
- 原四项方向/卡片行为测试按已授权退役契约更名并登记：sameRootAvatarIsTheOnlyDirectionAuthority、conflictingAvatarIdsAndMultipleRootsStayUnknown、missingAvatarContainerNeverUsesGeometryOrImageHints、arbitraryNonMessagePresentationsDoNotBlockEffectiveMessages；保留冲突、多根、截断及不可确认保护，增加新未知展示、有效顺序、OCR 配额和 Unicode 断言。未运行本地完整 Android 测试，待既有远端 CI；真实陌陌节点/高亮 OCR 设备样本 NOT_RUN，不核销。公共事务稳定 ID/有效未读尾部及发送恢复仍属 MSG-R3；AI 属 MSG-R2，不修改其他模块或规范。

## MSG-02 OCR 补齐（CI_PENDING）

- 整合基线 `e2ae14052442ab2a45303df30bc25e475f005d94`，保留 OCR-04 远端证据；原节点源码 82995457 的 CI 47981464077 已通过。MP09–12 使用现有 runtime 当前叶授权/真实页面实例、现有 accessibility 唯一查询入口截图，API34+目标窗口、API30–33 默认显示精确坐标及遮挡校验后只交付目标区域，不保存图片；API26–29 明确不可用，不新增投屏权限或降级旁路。
- message 模块使用真实 OcrManager.recognize（调用者传入进程唯一实例），按同一页版本、窗口修订及事务有效性取消，20 个候选/60秒整批预算；按源截图尺度 floor/ceil 后减像素原点；有界像素连通分量、实测背景/中性墨色、行框和 token 原文重构；最多两次独立不重叠区域读取，0.80 与精确文本校验；部分投影不提升原始质量。动态/互动按正式媒体分支正向结构，冲突保留 UNKNOWN。无缓存、无发送、无第二 OCR 或截图服务。
- 新增 7 项解析测试、1 项 runtime 授权测试及 1 项架构反例；不降低原测试。真实截图授权、系统时间戳、API30–33 坐标/遮挡、API34 窗口图、实际陌陌文字/表情样本及 OCR 插件识别仍需真机，不等同于自动化通过。远端 CI 待核；本批不核销。

## MSG-01 文本输入（CI 已通过，设备待验收）

- 初始已验证基线 `6bd1a0d42a445aba00e561c796bb2dd4c992ae0e`（CI 47975078237 success）；整合基线 `dedb8fb1bb903a58a130b7df1dff8469323bf6de` 保留 RUN-R4。用户授权 main、允许通过远端 CI 验证，PP-DEV 只读；不改规范、不搬运旧代码。
- 新建 `:input` 独立模块，消费现有 runtime 授权及 accessibility 的不可变目标合同。2–3 Unicode 扩展字素、单字例外、500–900ms等待、原草稿保护、精确回读、取消和未知结果；不发送、不识别具体业务、不持业务状态。调用者提供同一真实会话的逐次选择器；需要聚焦时由已授权调用者走现有物理手势，不新增点击旁路。
- 普通节点快照仍隐藏 editable/password 文本，仅增加编辑器事实；runtime 的当前授权锁、真实页面证据和现有 pendingAction 校验统一门禁；唯一 WindowQuery 有界检查目标窗口、唯一编辑器、刷新、精确比较与文本写入。Android IPC 不是跨进程原子 compare-and-set；平台结果不明禁止继续写。未接入主业务，不声称已真机发送。
- 现有唯一架构检测器仅准入精确文本写入调用，其余节点/全局操作禁止；新增 input 11 个 JUnit 用例（A03）、runtime 1 个 A03 用例及 A01 旁路反例，登记到原测试体系，现有 CI 纳入编译与报告。原检测及测试不删除。OBS 隔离验证脚本保留新 input 回归。
- 本地仅先前独立 JVM 夹具 11/11；完整集成、Gradle、架构检测和 APK 已由远端 CI 47978453216 实际验证通过。真实陌陌编辑器 hint/焦点、Android 字素及窗口行为 NOT_RUN。暂不核销 MSG-01；不改变既有 RUN/ACC/OBS 未结事项。

## RUN-01

- 基线：`21343df298bc2ee53d8e86081675a1999144800c`，授权分支 `main`；此前 ACC/OBS 成果已在该基线保留。
- 当前：创建 `:runtime` 独立模块，提供运行意图/代次、页面快照、业务注册与准入、唯一租约、父子授权及 GestureApi 动作提交边界；app 仅组装 AccessibilityAccess 客户端与 runtime 实例。
- 待验证：Android 编译、runtime 单测、远端 CI、真实无障碍授权及手势宿主/设备闭环。未接入具体业务，不将基础合同视为业务验收。
- CI 47967177553 首次暴露 runtime 对 `GestureIntentRequest` 包路径引用错误，已修正为现有 `com.freedom.core.accessibility.gesture` 契约，等待纠正提交 CI；本地 Gradle 仍因 wrapper DNS 不可用未执行。
- CI 47967972649 暴露 app minSdk 23 与现有 `:gesture` minSdk 26 的 Manifest 合并冲突；为保留真实 GestureApi 接线且不使用 `tools:overrideLibrary`，将 app minSdk 对齐到 26，待重新验证。
- CI `47968833583` 已成功：架构门禁、已登记模块测试、Freedom debug APK 及合并无障碍注册检查通过；OCR/CodeQL 按现行工作流条件跳过。该结果不证明 runtime 基础合同完成。

### RUN-R1（页面供给返工）
- 基线：main `38ea7957c23883eea45fcfecda820a7daec683e2`；原远端 CI 47969252909 成功。本批仅修复 R02–R06 与基础重连相关边界。
- runtime 复用 AccessibilityClient 的窗口与有界节点读取，窗口修订号由现有平台所有者只读公开，采集前后核对连接、配置、窗口证据；部分/失败结果不作为有效准入证据。初始获取、合并事件、单在途读、有界退避、健康状态检查、重新订阅及旧连接/回调隔离。页面快照在运行内外单调编号，业务占用时仅向所属主业务供给；子事务实际控制权留 R2。未配置、断连、撤权或配置变更清除旧证据与旧租约，不以普通页面变化裁决业务退出。文本仅由已接入业务显式声明需要，底层敏感输入保护保持不变。
- A04 最小新增三项真实基础合同测试：共享节点证据/归属分发、失败失效/恢复、重连替换订阅/旧租约隔离。复用现有 Gradle、报告准入和 CI，不建设模拟业务场景。远端 CI 47971752197 成功（架构、已登记测试、Freedom debug APK）；OCR/CodeQL 跳过。真机 NOT_RUN。

### RUN-R2（业务准入与父子操作权）
- 基线：main `de12d8e09e02773cab8e807d3972d98e166fb18b`，RUN-R1 CI 47971752197 成功。R2 只闭合 R07–R10 及相关动作入口的当前执行者核验。候选业务自主判断同一新鲜页面，多个匹配/异常/证据失效时不授予租约；授权对象按实例身份校验，根租约与子事务栈为唯一操作权。
- 直接父事务选择目标及子事务并传递结果消费者；子事务接收新鲜页面、逐级授权，父事务暂停动作。仅当前子事务可报告结果；成功必须由子事务确认已返回父页面并绑定当前版本，直接父事务先消费结果、再恢复控制。消费失败不提前归还。停止、解绑、配置变化、注销清除整条授权链；正常页面变化不撤销根租约。未决动作阻止交接，UNKNOWN 不冒充已结束；实际宿主派发、最终 guard、动作回执及安全取消/旧引擎清理在 R3 闭合。本批默认未接通手势时拒绝执行，不改手势算法。
- 新增 A03 四项独立契约保护（冲突/过期、逐级归还、撤权隔离、当前执行者与未决动作阻断）；R1 共享分发用例仅将第二个消费者设为不满足准入，保留原断言，冲突由 A03 单独保护。沿用现有检测/CI，不建立模拟业务系统。远端 CI 47973518293 成功（架构、已登记测试、Freedom debug APK）；设备 NOT_RUN。

### RUN-R3（真实手势接线与结果）
- 基线：main `a856fdabb04fb12685b456b2059d94b524e46526`；RUN-R2 CI 47973518293 成功。本批仅 R11/R12 与真实宿主生命周期接线。app 通过唯一 accessibility 连接资源回调创建现有 AndroidGestureSystem，每连接一个引擎，断开/替换释放；启用任务书明确批准的 canPerformGestures，保留唯一服务、唯一物理派发、无节点/全局动作旁路。手势算法、策略、坐标/节律参数不变。
- 手势引擎将原请求传入宿主 guard，运行层以精确请求、当前授权对象、运行代次、连接/配置/页面版本、物理区域及目标窗口验证；实际派发与撤权同一原子边界。使用原 WindowQuery 有界拓扑检查遮挡；只认可平台可识别的本应用已标记非触摸可视化层。连续段回调移到有生命周期的非主线程，保留原连续指针释放。正常页面变化不撤销主租约，但失效证据不允许继续空间动作。Android 不提供原子窗口/手势事务；实际覆盖层可见性、窗口事件与连续滑动效果须设备验证。
- 停止/撤权请求取消，UNKNOWN 不释放物理占用；新增实际槽释放通知处理迟到终态/宿主销毁，未重发、未把回执当业务成功。仅向原当前事务发送关联真实回执，旧结果不推进新业务。未接入具体业务或 UI 启停；R4 完成统一观测和真实启停接线。
- 复用现有 A03/B04/A01 用例，新增最终派发拒绝/旧回调、UNKNOWN 后迟到终态释放两项独立契约；原测试增加物理通道释放与结果归属断言，保持已登记回归。更新唯一检测器允许精确宿主入口及实际能力声明，不降低直接派发/服务/节点旁路保护。退役模拟未要求，不执行。远端 CI 47975078237 成功（架构、全部已登记测试、Freedom debug APK）；真机 NOT_RUN。

### RUN-R4（统一观测与交付收尾）
- 基线：main `6bd1a0d42a445aba00e561c796bb2dd4c992ae0e`，RUN-R3 CI 47975078237 成功。本批 R13：在原运行权威转移位置提交固定结构事实，包含启停、平台变化、页面版本/失效/不可用、准入、租约释放、子授权/结果、动作提交/最终 guard 拒绝、取消请求、真实回执/物理槽释放及结果消费者异常；应用进程宿主仅转换至既有 Observation.submit。运行层不依赖 observation Gradle 模块，不另建记录、持久化或导出系统；观测失败不控制运行。任务/事务/动作相关标识采用摘要，不记录授权凭证、正文、包名或自由文本；旧动作事实保留原代次。无有效故障现场截图/节点树的记录明确标记缺失，不虚构附件。
- 启停边界：PublicRuntime.start/stop/isRunning 已是真实运行意图接口；HomePage footer 仍明确为预览，RUN-01 §4.6 禁止把预览改成运行 UI，本批不改 UI、不自动配置陌陌包名；现有显式自定义目标配置仍经 AccessibilityAccess.setTarget，runtime 消费相同平台状态。真实 UI 启停接线缺口在首个业务/界面接入时处理；不伪报为已接线。
- 测试：在现有 A03 授权契约中补充观测异常不改变授权、根/子/动作/页/代次关联及脱敏断言，不新增测试文件、不新增测试平台。原 observation 退役脚本的精确切割边界随实际接线更新，保留运行层检测；未额外执行删除模拟。复用现有 CI 及报告核验。
- 业务接入：使用 FreedomApplication.runtime（PublicRuntime），显式目标配置后由用户意图调用 start；注册 RuntimeBusiness，读取 PageSnapshot，业务自主 canAdmit 后 requestAdmission；当前 OperationAuthorization 提交动作，原 RuntimeTransaction 收到 RuntimeActionReceipt，子事务按 authorizeChild/completeChild 逐级闭环；release/stop 释放或撤销。动作受理不等于执行或业务成功，UNKNOWN 未确认通道终态禁止交接。待真实业务按自身页面规则接入，不新增业务或公共事务。
- 最终 CI PENDING，设备及真实业务 NOT_RUN，截图/节点故障留存及 UI 接线限制保留；未经实际验证不关闭 RUN-01，不声明正式 APK 交付。

本批基线 cd315d13ed087d056b2c6704893fc0bf969691e0；授权分支 main。

MAIN-TEST-001：第一批独立测试基础设施已提交；CI 47948089418 的 architecture job 已通过，Gradle 与 CodeQL 在第二批施工前尚未完成。UI 预览 6 项保持执行，主归属 PENDING。

第二批：在 Main 现有 B04 测试文件增加 4 项，保护安全点击交集、连续滑动、等待边界、串行/取消及晚回调；A01 新增模块边界 4 项，A06 新增物理派发安全 3 项，均测试现有唯一检测入口。保持原有断言、生产代码、Gradle 与五 Job 结构，不迁移 PP-DEV 代码。
- 登记：B04 10 项，A01 4 项，A06 3 项，A10 5 项，UI 6 项，共 28 项；以 TEST-OWNERSHIP-LEDGER.json 为准。
- 真实 CI、Android 编译及新增用例执行 PENDING；真机、实际宿主授权与服务接线 NOT_RUN。静态门禁不能替代真机；APK Job 仍暂停，不作正式交付。
- 原 MAIN-GESTURE-001/002 未结限制不变。待 CI 通过后核销自动化已验证部分，保留设备验证和 UI 归属未决事项。

## ACC-01 / ACC-R3

- 基线 main `6f648e9c010dcd35f94bc996496d404826b01380`，保留 OBS-R1 并行施工。ACC-R1 CI 47962032220 与 ACC-R2 CI 47964314692 已核实：架构、全量已登记回归及 Freedom debug APK 成功；OCR/CodeQL 按工作流条件跳过。
- R3：唯一检测器覆盖实际 Git 生产 Java/Kotlin 源码（含新模块）与生产 Manifest；检查唯一服务/回调、原始窗口节点读取边界、具体服务暴露、节点/全局动作与物理派发旁路，保留 gesture 唯一合法平台派发及现有执行端口。检查启动时监听关闭、最小权限/配置及真正 APK 合并 Manifest。静态词法检测不等同于可穷尽的反射/动态调用语义证明。
- 观测接线：app 进程宿主 `FreedomApplication` 复用 OBS-R1 的 `Observation.forProcess` 与唯一 `submit`，在 Activity 或系统服务之前安装无障碍元数据事实适配；记录连接、中断、断开、配置结果、事件超限累计及查询失败/部分结果（首次及每64次聚合）；不采集包名、节点正文、截图、凭据、不创建第二日志或业务状态。失败不得改变原查询结果；无观测实例时能力仍独立可用。无障碍不依赖 observation 项目。R3 将订阅容量收敛到进程内，旧实例未退出回调继续占用容量；平台无法撤回已开始回调。
- 新增 6 个 Kotlin 及 4 个 Python 用例，原 17 项 Kotlin 保护保留；无障碍模块累计 23 项 Kotlin 用例，归属登记同步。覆盖事件范围、节点/敏感输入保护、重连容量、诊断隔离与聚合、全仓入口负例及 Manifest 契约。CI 保留五 Job，正式 APK Job 校验实际合并服务；仅标记 [acc-retirement] 的 push 在同一 Job 执行任务专属 T11 脚本，非每次 push 的新增常驻 Job。
- T11 方案：`docs/tasks/active/accessibility-unified-entry/verify-retirement.py` 仅在 detached 临时 worktree 删除 accessibility/ 及 Gradle、两处现有 UI 接线、app 诊断宿主与注册、ACC 专属门禁/测试登记/CI/治理接线；保留 observation、gesture、app 和所有非 ACC 测试；重新运行 Python、Gradle 报告核验与 APK 构建，检查最终合并 Manifest 无服务；不提交模拟删除。以实际日志 ACC_T11_PASS 为证，当前 PENDING。
- 验收矩阵：T01–T09 实现与静态合同/单测覆盖，实际本批 CI 及设备证据待核；T10 本批完整回归、APK PENDING；T11 PENDING；T12 NOT_RUN。真机/签名正式交付未验证，不可核销；现有 50ms 为软预算，Android IPC 和窗口树不具备可强制中断、原子快照保证。未在本地执行 Android Gradle 构建。
- 首次 R3 CI 47966359302 的架构检查发现新门禁将合法 AccessibilityService 类型参数误判为第二服务；仅精确修正继承识别并补合法参数及真实继承反例，保持唯一服务与读取旁路保护；修复后 CI/T11 待核实。
- 最终状态 ACC_BLOCKED：保留实际远端 CI 与 T11 结果核验，以及真机安装、授权/撤权、连接/重连、受控目标事件、窗口/节点、非目标隔离、进程重启和真实观测导出验证。RUN-01 实际接入须按当前公开 API；本任务不提前实现业务、手势执行或 runtime。

## OBS-01 A 批次

- 基线：`cd315d13ed087d056b2c6704893fc0bf969691e0`，分支 `main`，开工工作区清洁；集成时保留远端后续 ACC 提交及其 AGENTS/治理更新。
- 新增独立 `:observation` Android library；唯一公共事件写入方法为 `Observation.submit`，事件采用版本化 JSON 编解码、会话序号、墙钟与单调时间，输入敏感信息拒绝；内存队列、近期时间线及订阅缓冲有硬上限。
- A 测试登记：`observation/test/ObservationTest.kt`（B05，4 项）；JSON 往返/敏感拒绝、重要队列预留、订阅回放及实时/取消、并发序号/容量。
- A 验证：`:observation:testDebugUnitTest` 4 项通过；初次验证发现 JSON 正则编译及类型问题，已修复后重跑通过。整合后的完整回归与架构检测待最终验收。
- 未完成：持久化/恢复、异常/Incident、指标、ZIP 导出、App 接线、最终 CI 及删除模拟均待后续批次。

## OBS-01 B 批次

- 在唯一写入工作线程接入 `ObservationStore`：按 JSONL 行顺序追加并同步写入；普通事件 8 MiB/会话，重要事件独立 16 MiB/会话，历史最多20个会话且最多64 MiB。重要事件优先使用独立队列余量。近期恢复读入上限256条/2 MiB。
- `session.open`/`session.sealed` 标记区分正常结束、原因未知退出、损坏尾部及不可读档案。恢复扫描后台执行，仅接受首个坏行前的有效前缀；不会推断强杀为崩溃，也不混入新会话 ID。恢复失败/存储失败仅增加观测错误计数，已接纳内存事件仍可读取。
- B 新增6项测试：未封存档案与损坏尾部有效前缀、正常封存及重启读取、存储失败不影响事件接纳、未完成标记分类为未知退出、会话数留存上限、存储根路径越界拒绝；该文件当前共10项 B05。
- B 验证：`:observation:testDebugUnitTest` 10项通过。真实强杀/断电路径仍未作设备验证；T10 真机约束保留。
- 未完成：异常分类/Incident、性能指标、ZIP/SAF、宿主接线、CI全矩阵及删除模拟未核销；进入 C 批次。

## OBS-01 C 批次

- 异常：新增受控分类/调用栈捕获器；仅保留异常类型、错误码、阶段、cause 类型和有限类/方法帧，舍弃原始异常消息及源码路径。取消分类不创建自动 Incident；未归属失败保持各自 ID，明确相关联的重复失败才聚合。
- Incident：统一事件中生成签名、首次/最近序号、次数、有限前后证据 ID、捕获状态及缺失原因；会话结束记为 `INTERRUPTED` 且业务结果 `UNKNOWN`，不等价于业务恢复。导出时校验引用是否实际落盘，并将缺失证据标 `PARTIAL`。
- 指标：提供单调时钟耗时及标注口径的 managed heap 采样构造器，连同队列/丢弃/写入失败计数从统一事件和 Stats 获取；无定时轮询或独立指标数据库。
- 导出：单个异步 ZIP 实现，按持久化文件长度取得稳定快照，含 JSONL、客观 summary、事件化 Incident 索引、指标、格式/序列范围/每文件 SHA-256 清单；64 MiB 上限，导出临时文件写后重读校验并失败清理。无附件 payload、截图、OCR 或节点树，清单显式说明缺失。
- 宿主接线：`MainActivity` 记录真实生命周期并以保留原处理器链方式采集 JVM 未捕获异常；现有导出确认界面启动唯一系统 `ACTION_CREATE_DOCUMENT` 流程，后台复制后对用户选定 URI 回读 SHA/长度校验，不申请广泛存储权限；取消/失败不清理源观测数据。与远端 ACC 导出预览合并，保留其界面状态/选项；实际导出回调仅在用户确认后调用。
- C 测试：异常分类与脱敏、Incident 关联/不合并/会话中断、基础指标、ZIP 清单与真实文件校验及失败/取消清理、未知字段/单事件上限/危险附件名、墙钟跳变、空/缺失/不可读档案区分、唯一写入入口及快速拒绝；当前 B05 测试文件累计21项。`:observation:testDebugUnitTest` 与 `:app:testDebugUnitTest` 通过，`:app:assembleDebug` 通过；设备 SAF 选择器及未捕获异常现场行为仍须真机验证。
- 未完成：D 批次统一架构检测/CI 注册、全回归、APK、删除模拟及最终治理验收。


## OBS-01 D 批次（远端集成验收待补记）

- 唯一检测入口 `tools/architecture/verify.py` 同时保留 Main 的 gesture 与 accessibility 架构检查，并新增 observation 目录归属、反向依赖禁止、宿主接入集中度、唯一 `submit` 写入方法与权限门禁。
- 现有工作流保留 ACC 已启用的架构、测试与 Main APK Job，增加 observation 编译、单测、报告上传及 CodeQL 编译任务；CodeQL 和 OCR Job 继续按主线条件禁用。
- D 整合前本地验证：Gradle 完整回归成功；gesture 6/6、observation 22/22、app 6/6，无失败/错误/跳过。Python 架构交付测试 5/5，唯一检测器及 Gradle 报告核验通过。APK：`app/build/outputs/apk/debug/app-debug.apk`，1,097,472 bytes。
- T14 已在最终远端基线 `0e19eacb` 上的整合提交 `a7730b915e6ce15aba38176fe9b411065aff25a3` 上通过：独立 worktree 删除 `observation/`（含测试），移除其模块注册、app 依赖、宿主/导出接线、检测、CI 与测试登记；accessibility 2/2、gesture 10/10、app 6/6，原有 APK、13 项 Python 架构测试、`verify.py`、`--gradle-results` 均通过。打包 Manifest 恰有唯一 `FreedomAccessibilityService`，仍具 `BIND_ACCESSIBILITY_SERVICE`，且无观测残留；临时 worktree 已清理，模拟删除未提交。
- 整合最新 main 的完整回归成功：accessibility 2/2、gesture 10/10、observation 22/22、app 6/6；13 项 Python 架构测试通过，`verify.py` 与 `--gradle-results` 均通过。整合版 APK 为 1,130,401 bytes，SHA-256 `5531fac5c31ace55d2d0a6060d63485a9bd096f53bf5ff68ed7e0fff1ae91060`。修复了 ACC 导出界面构造参数与 OBS 回调的集成编译错误（命名参数）。
- 尚待：推送及目标 SHA 的 GitHub CI。CodeQL Job 在最新 main 中被显式 `if: false` 禁用，按现行约束保持未运行；OCR Job 亦按任务约束禁用。设备不可用：没有 emulator，adb daemon 因只读 `/home/agent/.android` 无法启动；真机授权、SAF 文件选择器和进程强杀均 NOT_RUN。
- 最终按任务书定义：设备验证缺失时为 `OBS_BLOCKED`，不得核销。

## MAIN-OBS-001 / OBS-S2 存储机制重新实现

- 初始基线 `89fd164e486727cd52ca45bb19b33f4353b4b046`，S1 CI 47979982934 架构、测试及 Freedom APK 通过，OCR/CodeQL 依现行条件跳过。整合基线 `82995457a45d92fd3dee193b89da1a414ae1ea40`，完整保留 MSG-02、MSG-01、RUN、ACC 等最新成果；不改其他生产模块、现有接口、UI 或规范。
- 旧普通日志全文件滚动重写、跨历史会话解析/筛选/重写正常闭环、重复容量清理及 events.roll 临时文件生产路径退役。新写入按 128KiB 普通段、故障优先文件及独立闭环样本存储：普通容量超限直接淘汰旧普通段；冻结时将包含关联证据的段原子改名保留原始事件 ID、序列、字节，不重复复制；冻结整个段可能同时保留少量相邻记录，闭环证据段可大于普通段，统一计入 16MiB 重要容量。无法确认或冻结关联证据时标明部分留存，不伪造完整。每种主任务完整、成功、无丢失的生产者确认闭环，完成文件同步落盘及原子发布后才按 kind 哈希定位并删除同类旧样本；文件名携带已持久化记录数，无需重读旧样本计数。并发快照持有时推迟相关删除，不停止业务，必要时拒绝观测追加，计入现有损失计数。
- 保持普通 8MiB/会话、重要及附件 16MiB/会话、历史总量 64MiB/20 会话及既有导出空间约束；留出 64KiB 标记预算，最多 384 个事件文件/全历史、192 个/会话（普通分段为重要文件预留位置）。历史淘汰按字节/文件数/会话数统一处置；历史淘汰计数以实际删除的历史留存单元（文件或会话）累计，不冒充具体事件数。当前段引用索引 4096 条，已移出索引而无法确认的关联保守标记缺失；无额外持续历史解析或重复数据源。旧版本已存在的 events.jsonl 仍作为只读历史档案恢复/导出及按容量淘汰，不再使用旧写入或重写机制；旧档内闭环不做跨文件迁移式替换，以免静默毁损历史。
- 恢复与导出共用有界分段读取与序列归并，按每个文件的冻结长度读取，保留有效前缀、取消与损坏计数，维持现有 JSONL/ZIP 对外协议。保持 31 项 B05 原测试登记，更新受内部文件布局变更影响的测试夹具与断言：实际写满分段、冻结前后字节不变、旧闭环样本直接删除、快照仍读原长度、原故障/附件/恢复契约保持；旧 JSONL 损坏档案测试继续有效。生产 Kotlin 2057→2013 行（S2 净减44；S1+S2 从2154 净减141），测试766→784行；未新增生产文件/目录、管理器或业务状态机。不把减行数作为唯一验收指标。
- 截图实际接线核实：FreedomApplication.kt 的运行故障缺失证据明确标记截图 CAPTURE_NOT_IMPLEMENTED、节点树 NO_RETAINED_FAULT_SNAPSHOT；观测只具真实附件接收/保存/校验/导出能力，不具备实际现场截图采集，故障节点树留存同样未接入。本次不扩大 S2 范围建设采集系统。
- 本地无 Android SDK/Gradle，按已授权 Main 远端 CI 验证；最终提交使用既有 [obs-retirement] 触发 T14，保留最新 MSG-02 的删除模拟接线与回归。当前尚未实际执行 S2 构建、测试、删除模拟，真机 SAF/进程强杀及实测高频性能仍 NOT_RUN，不能核销 OBS_PASS。R3 原 CI 47968187508 因并行 runtime/Manifest 整合失败未执行 T14；最新基线 S1 CI 成功，但不代替本次 T14。

## MAIN-OCR-01 OCR-01（本地阶段完成）

- 基线 main `7eb60417ccd543f8b76839d6155f52eb79961c9e`；固定只读源 PP-DEV `b61a5b7eed16bdbefa381ceb5146ae64a2ac4412`。主线此前已经前进，保留远端 ACC/OBS 治理成果；PP-DEV 工作区未改。
- `:ocr-plugin-api` 与独立 `:ocr-plugin` 首批模块、API/插件 31 个固定源文件完成接入；复用差异逐文件记录在 `docs/tasks/main-ocr/OCR-01-SOURCE-REUSE-RECORD.md`。Paddle/插件算法与运行源无逻辑差异；包名、AIDL descriptor、旧服务 Action 及两个旧产品域 capability namespace 转为 Freedom；协议为新 v1，旧 descriptor 不兼容；API minSdk 23。固定 SDK revision、20 文件 allowlist、ONNX Runtime 1.21.1、OpenCV 4.9.0、Coroutines 1.9.0、模型版本/哈希保留。
- 许可核查：MPL-2.0 全文和适配来源说明入库；PaddleOCR Apache-2.0 LICENSE 随插件 APK 实际打包。2026-12-08 官方模型 API 元数据将 PP-OCRv6 Small det/rec 仓库标记为 Apache-2.0；模型 revision、最小大小与 SHA-256 固定。构建时已验证三项模型缓存完整并打进 OCR APK。
- A01 唯一架构检测器新增 API/插件依赖方向、包名、SDK 边界、API轻量性、运行测试存在/最低用例数及 app 禁止反向依赖检查；A01/A08 工程登记同步。Gradle 报告核验器支持单测试文件多个测试 suite，使固定源全部 34 个运行保护用例均被逐项登记。
- 验证：`python3 -m unittest discover -s tools/architecture -p 'test_*.py'` 23/23；`python3 tools/architecture/verify.py` PASS；Gradle 8.11.1/JDK17 执行 `:ocr-plugin-api:assembleDebug :ocr-plugin:testDebugUnitTest :ocr-plugin:assembleDebug` 成功，AIDL compile 成功，插件测试 34/34、失败/错误/跳过均为 0。Main 实际 wrapper 是 Gradle 8.11.1，沿用未回退；JDK 使用 17。构建期间 Java 使用环境系统证书仓，未修改工程证书配置。
- APK 内容核验：`ocr-plugin/build/outputs/apk/debug/ocr-plugin-debug.apk`，235,221,892 bytes，SHA-256 `167cd4f9724cf4ed506d2520859a1dba588283dac2172ad359e2f606bfd43ac8`；包含三项 PP-OCRv6 Small 模型、PaddleOCR LICENSE、ONNX Runtime/OpenCV 原生库；aapt 显示 applicationId `com.freedom.ocr.plugin`、minSdk 26、targetSdk 35、Freedom Action/WAKE、`paddle-ocr` category 与 signature IPC 权限。APK debug 签名可验证；与 Main APK 配套证书须在 OCR-04 成对核对。
- 仍未验证：独立 API23–25 主程序启动、配套主 APK、真实插件安装/IPC/中文图片推理、真机模型离线首用、插件故障恢复及完整 CI；这些不属于本阶段 PASS。进入 OCR-02 宿主独立管理实施。

## MAIN-OCR-01 OCR-02（阶段完成）

- 宿主 `ocr/` library 已接入 OCR Manager/Host/生命周期/安装器/选择/诊断通道及 OCR 独占设置存储；主程序传入真实宿主 `VERSION_CODE` 与可选发行目录配置，不添加第二层 facade。保持 API/宿主 minSdk 23，插件路径在 API 26 门禁后才可调用；AIDL 与 app 的 Kotlin 编译通过。
- 保留 Binder 连接代次、显式服务绑定、可信签名与 PluginInfo/version/protocol/capability 核验、启用状态唯一存储、有限前台 Wake、FD 传输和限流诊断终止/丢失语义。宿主只发布白名单诊断事实，不包含原始图片、识别正文、路径或远端异常文本。修复预检中不受控的业务诊断关联；手工 correlation id 按请求生存期隔离。
- 安装闭环接入真实 HTTPS catalog 配置（空值时不伪造地址）、包名/version/SHA-256/发布者签名校验、同目录临时文件及原子替换、Android 用户确认安装、最小私有目录 FileProvider；无静默安装/卸载。Catalog 未配置时在线安装仍为发布配置待办，非 OCR 主程序不受影响。
- A01 检测器增加宿主 minSdk/API 方向、禁止业务/旧观测所有权、宿主保护用例存在、app 不直接依赖插件 APK 等门禁；A08 增加 10 项宿主协议、API 23–25、Wake 授权、禁用组件、脱敏事件、关联隔离、诊断终止/缺失及选择策略用例。原固定插件运行保护测试 34 项未删改。
- 发现无障碍门禁把 OCR 的 Android `ServiceConnection.onServiceConnected(ComponentName, IBinder)` 误判为第二个 AccessibilityService；将检测改为精确识别无障碍零参数生命周期 callback，并新增普通 Binder callback 通过及真实第二入口拒绝用例，未放宽真实安全边界。
- 验证：架构 Python 24/24，`tools/architecture/verify.py` PASS。Gradle 8.11.1/JDK17：`:ocr-plugin-api:assembleDebug :ocr:testDebugUnitTest :ocr:assembleDebug :ocr-plugin:testDebugUnitTest :ocr-plugin:assembleDebug :app:compileDebugKotlin` PASS；宿主单测 10 项，插件运行保护 34 项（本次输入未变，Gradle 标记 UP-TO-DATE，OCR-01 原始通过证据仍适用）。`:app:assembleDebug` PASS；任务图仅包含 `ocr` 与轻量 `ocr-plugin-api`，不含 `ocr-plugin`/SDK/模型准备任务。主 APK 2.9 MiB、SHA-256 `eec68db55c8dfcf68e2411f03d279565f1a6a488233e43941fa53a78b6909db0`，签名证书 SHA-256 `f4d5fbb5ab834f406859cf706ed0ca5dd7c5101bf866e601f44a44bd35efb53d` 与 OCR-01 插件一致；APK/DEX 无 OCR 模型、ONNX Runtime、OpenCV 或 Paddle 类。Merged Manifest 已核对自定义 signature 权限、OCR 查询及不可导出 FileProvider。`verify.py --gradle-results` 当前报告 23 个既有 accessibility/observation 用例尚未执行，因此此项是未完成门禁而非断言失败；完整报告门禁留最终回归运行。对应 CI、真机安装/IPC/识别未执行。
- 最新 `origin/main` 在 OCR-02 实施期间由 `7eb60417` 前进至 `de12d8e0`（13 个远端提交，含 RUN-A—R1 与 OBS-R3）；已先备份并将 OCR-01 安全 rebase 至最新 main，形成 `83f64672`，保留 runtime/gesture/observation 变更。最新 OBS-R3 提交删除了 OCR 固定源及来源/许可证文件；因本任务明确要求 OCR-01 继续有效，rebase 按任务恢复其原文件和登记，没有改写远端提交。PP-DEV 保持只读。合并后再次执行架构 24/24、AIDL/host/plugin 测试与主 APK 构建；OCR-02 以本次阶段提交收束后直接进入 OCR-03；远端 CI 与真机验收统一在最终阶段执行。

## MAIN-OCR-01 OCR-03（已提交）

- `FreedomApplication` 按需持有进程内唯一 `OcrManager`；现有 `UiHost`/OCR 预览页面接入插件扫描、启用/禁用、安装/更新/卸载的系统用户确认、刷新和真实失败显示。配置缺少在线 catalog 时明确显示未配置，不提供虚构地址。
- 单图测试由系统 `ACTION_OPEN_DOCUMENT` 选择图片，仅授予本次读取 URI 权限；后台读取并按 32 MiB/12,000 px 约束采样解码，连接验证是真实本机 Binder 预检，识别结果展示文字/置信度/坐标及空结果，完成、取消和离屏均释放图片并拒绝过期 UI 回调。人工核验预览继续明确标记为未接入合成示例。
- `MainActivity` 将受限 OCR 诊断白名单映射到现有 Observation；请求关联真实来自 OCR 请求，业务 run/task/page 关联保持为空。观测接纳失败被隔离，不影响识别；不采集原图、识别正文、URI 或任意错误消息。
- 新增 6 项 B07 UI/观测契约测试并登记唯一所有权；本地 `:app:testDebugUnitTest :app:compileDebugKotlin` 通过。阶段 diff 已 `git diff --check`，无生产模块或规范越界。
- 阶段提交 `eb70b547` 已完成；后续 OCR-04 执行了全量回归并覆盖此阶段代码。设备矩阵、在线 catalog、远端 CI 按 OCR-04 记录。

## MAIN-OCR-01 OCR-04（本地施工和远端工程验收完成；业务设备条件阻塞正式 PASS）
- OCR-R1 `14f18d94fe8ff8831a424acc9da36602a5766756`：唯一实例、请求隔离、禁用撤销及 3 项回归；OCR-R2 `7d672311ca5f869644168dcd4b6b73c9c3063e0d`：进程级观测、固定请求身份、结构化结果、有界性能数据及 5 项回归。
- OCR-R3：可信且已安装的旧协议 FRDM 插件可走系统卸载确认，不开放不可信包；安装前及系统确认前拒绝降级及主程序更新，容量上限从 180 MiB 修正为 300 MiB。新增 2 项回归；现有 CI 生成配套 APK 哈希/版本候选目录，读取 FREEDOM_OCR_CATALOG_URL、FREEDOM_OCR_APK_URL、FREEDOM_OCR_VERSION_CODE、FREEDOM_OCR_VERSION_NAME 配置；无真实发行地址不宣称在线可用。保留原有签名校验，候选目录不自动发布。集中 CI PENDING，真机及在线发行 BLOCKED/NOT_RUN，不核销。

- 宿主保护测试 20 项、Main Observation 导出测试 1 项、插件运行保护 34 项均保留；OCR 用例迁移映射逐项登记 PP-DEV 固定源 `OcrProtectionTest.kt` 的全部 151 个 `@Test`，区分迁移/等效与明确范围外，不把业务识别实现迁入 OCR。单测所有权唯一，检查点及审计台账未核销未验证项。
- CI 已启用 `build-ocr-plugin-apk`，依赖架构和完整测试；同一 runner 构建 app/plugin 配对 APK，核实签名证书一致性并上传候选工件和版本/哈希证据。app 独立任务图不触发插件 SDK/模型准备。CodeQL 仍由现行策略禁用，不能记作通过。
- 对最新整合树执行架构 Python 26/26 与架构/源码准入 PASS；全模块 Gradle `--rerun-tasks --continue` 共 165/165 测试通过（accessibility 24、gesture 11、observation 31、runtime 9、input 11、message 12、OCR host 20、OCR plugin 34、app 13；失败/错误/跳过均为 0）；`verify.py --gradle-results` PASS。所有模块 debug APK 构建 PASS。workflow YAML 解析、所有内嵌 shell `bash -n` 和 `git diff --check` PASS。
- 最新 app APK 为 3,304,510 bytes，SHA-256 `cd2837ede0066b9a4d96a13b0e03c12bedd33b5e5118f33ede71e042fbdbbcb3`；插件 APK 为 235,221,891 bytes，SHA-256 `992007a8b41eb02ace517b4d98d0ad1b6bd40260d5931d073de438ddc03e79b6`。两者 `apksigner` 均有效且证书 SHA-256 相同：`f4d5fbb5ab834f406859cf706ed0ca5dd7c5101bf866e601f44a44bd35efb53d`。app `com.freedom` minSdk 26/targetSdk 34；插件 `com.freedom.ocr.plugin` minSdk 26/targetSdk 35。主 APK 独立性检查及 `verify.py --apk` PASS：主 APK 无 OCR/Paddle/ONNX Runtime/OpenCV/plugin DEX 类与模型资源；插件包含两份 ONNX、一份识别配置及 OCR 原生运行库。
- 最新基线隔离删除模拟在独立临时 worktree 实际撤除 OCR 三模块、app OCR 接线、CI、架构准入、登记及专属测试。Python 架构单测 19/19、架构准入 PASS；非 OCR Gradle 回归 104/104（accessibility 24、gesture 11、observation 31、runtime 9、input 11、message 12、app 6；失败/错误/跳过均为 0）；报告门禁、Main APK 构建及合并无障碍 Manifest 检查 PASS。退休 APK DEX 与 ZIP 不含 OCR/Paddle/ONNX/OpenCV 类、库或资源。模拟 worktree 已清理，未提交删除。
- **未验证/阻塞**：任务要求主程序支持 API 23–25/minSdk 23，但实际主 APK minSdk 26，且现有 gesture 模块要求 26；没有绕过或降低既有最低版本约束，故 D09/API 23–25 BLOCKED。D01–D11 真机/模拟器矩阵 NOT_RUN（没有可用设备）；线上 catalog URL 未配置；GitHub CI 已确认固定开发签名 secret 已配置，配对签名校验通过；CodeQL 依现行策略禁用。上述外部验收未核销，最终状态只能为 `OCR_BLOCKED`。
- 最新远端整合基线 `e8f24259dd14035c5b9cdcf3266702162904ebb6` 保留 `69d500a8` 的 OBS-S2 全部源码成果及远端 MSG-02 `PARTIAL_DEFERRED` 记录。其后 OCR-01 至 OCR-04 安全 rebase，提交分别为 `65a3ccb9`、`56f8a6b8`、`eb70b547`；OCR-04 为本阶段最终提交（SHA 在最终交付记录报告，避免自引用）。在这一整合树上重新完成上述全部本地测试和构建。实现提交 `1784dea7b572a780b98f6cde3fc86a42bc110e8b` 已正常推送至 `main`，fetch 回读本地/远端 HEAD 一致；GitHub Actions run `47984390230` 对应该 SHA 完整 success（架构、全量测试及准入、主 APK 构建、配对 OCR APK 构建/隔离/固定签名校验/工件上传）。CodeQL 依策略 skipped。

## MSG-03 独立 AI 模块及现有页面接入

- 前置 MSG-02 提交 c1a73fa37fb4fd81492bfc77352afa36573f7be9 对应 CI 47986681061 完整 success；实际设备截图/OCR 验证仍 NOT_RUN。
- 从零实现 :ai 模块，依赖方向 app -> ai，无其他工程依赖；进程唯一 AiModelSystem 暴露模型配置/授权/个性化与 generate，已有页面直接读写。六维 29 项、稳定 ID、默认和原始提示词保持，配置默认 0.3/256/30s 与实际生成 0.4/256 区分；DeepSeek 与 OpenAI 兼容 wire 分离；PP-DEV 仅固定需求事实，不迁移旧类。DeepSeek 供应商 schema 提示两句之间按固定源码实际拼接无额外换行，修正需求附录转述差异。
- 默认拒绝云端请求，用户授权、撤权、配置变更和上下文有效性均参与实际出口复核；仅 HTTPS/禁跳转/有界响应，AES-256-GCM AndroidKeyStore 原子存储、缺失密钥不替换密文；结构化结果/程序失败/本地安全 veto 分离，最多 STRICT + 2500ms + SIMPLE 两次技术请求，绝无 6000ms 第三次、固定兜底、发送或业务重试。
- 新增 A07 14 项与 A01 1 项；纳入现有 CI 与登记。真实 API key、供应商可用性、设备 Keystore、真实 UI 操作与恢复 NOT_RUN。用户已有页面模型预设作为配置事实保留，不声明现行供应商一定支持。会话记录页面对 MSG-04 尚未施工的存储明确标注待接入。原提交 22f12911f22399ce0211604e2e1973db5eedd7f6 的 CI 47988366025 架构通过、AI 单测任务成功，app Kotlin 编译在 FreedomApplication.kt:34 因 Observation.forProcess() 返回可空类型而失败。仅在原 AI 观测接线处改用安全调用 `observation?.submit(...)`，与既有运行层/OCR 判空隔离一致；未修改 AI 协议、测试、门禁或规范。修复后 CI 47989539780 完整 success；进入 MSG-04。

## MSG-04 独立会话数据

- 开工基线 28311c7c2771b3396824a1b5f4366046874b0500；MSG-03 修复 CI 47989539780 完整 success。依据既定 CD01–04 规格从零实现 conversation/，app 进程唯一组装，不迁移旧代码。现有个性化页仅更新真实保留周期文字，不改页面结构。
- 已核验身份由调用者提供；会话按平台/账号/联系人/会话严格隔离。观察批次/行/临时身份与可信稳定消息 ID 分离；重复观察/OCR 修订非新消息；同文不同消息保留。当前上下文优先，历史仅经同批可靠锚点或可信时间接入，最多30条/每条2000字符；部分、未知及非文字不进入模型投影。
- 唯一任务记录包含稳定消息、内容版本、作用域、任务/认领 ID、冷却与有序分条哈希；先持久化可能派发为未知，再由调用者执行及确认。失败不自动重试模型，未知不重放；唯一真实收据和已确认发出消息不可重复核销。所有权不包含调度、操作授权或真实页面确认。实际 Momo 稳定身份供给由后续事务提供；未知身份不准入自动回复任务。
- Android Keystore AES-256-GCM/随机12字节IV/128位标签/AAD、noBackupFilesDir、AtomicFile、写后回读；缺失密钥/损坏/写失败不冒充空数据。首次记录30天到期访问清理，保留未决发送与部分已发送任务；容量上限512会话、2000行、1024任务、30分条/任务、8MiB明文编码。超限明确拒绝，不删未决任务。提供同一会话内话术哈希及时间范围的任务查询，保留用户、冷却和状态证据，绝不因同文自动判重；写入结果不明时重读真实存储，不盲发。采用单一快照存储以避免双账本；高频设备性能未测。
- 新增 B06 15 项及 A01 1 项，统一 CI 登记。整合基线 376dec7d1d9e091c0f9a66f4cd697ded1bd0f325；保留并行 CI 改名、缓存与签名流程，仅向现行 android-build.yml 增加 conversation 测试及报告。完整 Android 回归/构建待 CI；实际设备加密、重启和会话采集 NOT_RUN。未推进 MSG-05，不核销。

## MSG-05 公共消息事务

- 基线 `001dc63e636f39b156c93f54a4ecae666196c2ee`；MSG-04 CI 47991186588 完整 success。仅 main，不迁移 PP-DEV。建立公共事务目录 transactions/message（一个公共事务 Gradle 宿主，不为每步建模块）。进程组装复用四个独立模块及 OCR、runtime；每次由直接父事务授权一个实例；绑定会话作用域创建时固定，禁止主线程阻塞执行。固定文字不调用 AI；AI 只调用一次生成入口，原内部技术退避保持，合法 WAIT/DO_NOT_REPLY 不发送，无自动问号兜底。
- 父事务必须提供真实会话匹配、单聊、最新可见列表及可核验稳定消息 ID/修订证据。没有身份供给明确阻断，不以昵称、屏幕指纹、窗口号或同文伪造永久 ID。新档案模式只记录/提交指定最新未读作为本轮输入，不加载历史；历史模式使用会话数据既有上下文。群聊、未核实方向/未读、截断及目标变化阻断。Main 当前没有正式主业务、真实永久消息身份供给及列表导航事务，故尚不能直接从主页面运行；本批不擅建主业务或导航。
- 复用唯一手势宿主的现有 displaySnapshot，经 runtime 当前叶授权返回坐标；TextInput 增加同页精确只读确认，不开第二输入通道。正式同编辑器父节点下唯一发送按钮，继续复用手势安全内收及可视化。现有会话存储编码 v2 加入发送前稳定消息基线，兼容读取 v1；旧未知记录缺基线不得自动核销。先存未知再提交；只对明确未派发恢复已知失败，不盲发；两次独立新鲜回读、空编辑框、同一稳定出站 ID/版本及原文哈希、原消息尾部衔接才确认。未知只读检查；未决同会话先核验，其他会话不阻塞。只交回已核实的同一会话父事务，真正返回列表归会话详情父事务。剩余分条原文未持久化，不重新生成或盲发。
- 新增 5 项事务证据/控件测试、2 项数据测试、1 项运行授权坐标测试、1 项架构反例；现行 CI 纳入测试/构建。未进行真实主业务闭环及设备验收，完整 CI 待核。本批新增阶段结果事实使用现有观测入口；现场截图/节点树留存沿用原未完成限制，不虚构取证。

## MP-R1 独立图文分离结构及算法完善

- Main 基线 b168a506ca4d73355ed36f330940484e4eac1de2，CI 47993642035 success（已核对远端）；整合基线 a8bb58b1df20db9a824a7e487c12d2096769756f，CI 47996622056 success；保留 OCR-R1–R3 并行源码/治理/测试变更，recognize 具名参数兼容。PP-DEV b61a5b7eed16bdbefa381ceb5146ae64a2ac4412 仅提取功能及参数依据。未复制 PP-DEV 源码、未迁移旧类/兼容层、未改变 Gradle 模块。将 Main 已有纯像素/文字分离责任原处收敛为 message/separation/ContentSeparation.kt，momo 保留实际截图/识别及行结构；现有接口不变。
- 保留现有彩色分量、背景墨色剔除、连通区域与预算；补齐标准 Unicode 带文字标签的精确规范化、图形顺序、相邻同边同带区域覆盖、2px 隔离、0.80 独立复认和原行/彩色区域几何验证。原始识别串与分离投影分开，保守拒绝无字符框的中间/跨行图形、未被覆盖区域和无法证实的字符；最多两次附加识别。不提升原始消息质量。PP-DEV 中双区高置信独立复认且首轮边缘标签吻合的规则在 Main 重写；不主张图形语义正确的真机结论。
- 6项新独立用例；既有测试仅换纯逻辑实际归属及加强2px裁剪夹具，原断言全部保留；原 A01 模块门禁加强 separation 独立性。普通 OCR 行置信度、独立投影质量裁决留 MP-R2；AI/会话/事务与重复过滤留 MP-R3，本批不变更。真实陌陌样本、旧设备与 OCR 真实识别 NOT_RUN，CI 47997214584 完整 success（CodeQL 按现行策略跳过），不核销。

## MP-R2 置信度裁决及独立文字投影

- Main 开工基线 d9d8f7aa3c7785dcd310cbe7d9e405eccea3071c；MP-R1 CI 47997214584 架构/全量单测/主及配套 OCR APK/发布检查通过，CodeQL 按现行策略 skipped。PP-DEV b61a5b7 只读功能事实：0.42 为低置信符号阈值；0.80 为独立复认阈值；旧普通行质量裁决未设置等价高置信阈值。Main 暂用 0.80 作为普通 OCR 行直接文字门槛（保守初始值，非旧分支已调优的普通行参数，待真实样本校准），0.42 仅保留独立边缘复认的既有初始佐证门槛，不授予文字可信度。
- 原分离责任内一次裁决：节点非 OCR 文字不伪造分数；OCR 原始行分数、原始内容质量、覆盖状态 COMPLETE/PARTIAL/NONE 分离；逐行投影文本、入选/排除行、最弱证据分数与拒绝原因可核验，不平均提升低分行、不把纯标点/未知图形/不确定标记当可靠文字。已分离的图文和可靠局部行保留独立文字投影，不升级原文质量/身份/版本；区域独立复认仍需原有几何与内容佐证，双区纠正取三项证据最小分数，单区可靠复认取实际独立分数。原始行或区域执行异常与空识别/内容不确定区分；可确认的局部证据不会被附加读失败抹掉，陈旧页仍整批撤销。
- 未改 AI、会话数据及公共消息事务，现有严格准入仍未消费独立 PARTIAL 投影；MP-R3 修正下游、重复解析退役。原25项回归保留，新增7项，统一台账/CI。真机 OCR 置信度、图文样本、实际 AI 全链路 NOT_RUN；CI 47998389430 完整 success，不核销。

## MP-R3 下游接线与重复职责退役

- Main 基线 fd415d05a1f3788175b16bc8b33b0b703f39e3eb，MP-R2 CI 47998389430 success。消息解析独立提供结构确认、原始质量、文字投影覆盖和证据分数；已知结构的 OCR 内容歧义不再使整个会话不能读取，截断/陈旧/未知结构或方向、群聊、稳定 ID/目标/授权不符仍阻断。最新未读自身必须具备可靠投影；早期未读媒体或无可靠文字可排除，不向旧消息回退。固定发送、真实新增出站消息原文 VERIFIED 与哈希双回读保护不降低；AI 等待/发送前还核对投影变化，禁止沿用同原始版本但不同投影的旧回复。
- 既有 conversation 原子密文编码 v3 保存独立覆盖和分数，原文/原始质量不提升、不变更原身份，旧 v1/v2 行数据保留但无当前可信投影准入证据，须真实重新读取后才能进入上下文；未知发送和任务记录原契约保持。独立 PARTIAL 投影在显式证据及方向/文字类型安全检查通过后可进入上下文及任务认领。历史读取仍遵循原有时序和新档案规则。
- AI 删除独立 emojiBase/modifier 字符遍历和删除表情算法，保留输入格式/控制字符/非法 Unicode/未知标记/隐私脱敏/风险 veto；仅调用者提供已准入文字投影，不再拆分或修正消息。模型配置/提示词/请求次数保持。直接 API 调用者必须遵守文本合同，AI 不再二次识别原始混合消息。
- 新增8项测试（结构1、数据3、事务3、模型1），含真实节点解析→父身份绑定→会话数据投影准入的组合回归，原断言保留。CI 48036976276 完整 success；真实陌陌样本、设备加密升级、真实模型和主业务完整闭环 NOT_RUN。未新增模块或目录，未复制 PP-DEV；稳定身份供给、导航、运行恢复和未派发续接不在本批，未核销。

## MSG-02 高亮气泡与彩色文字语义保护

- Main 基线 d699cb9b3d1f4fa2023f876e0f52d95af9629390；MP-R3 CI 48036976276 success。仅在现有 message/separation/ContentSeparation.kt 原处修复，未新增模块、未改 OCR 插件/AI/存储/事务及置信度门槛。背景从四角与四边实际像素拟合平面或有限双线性变化，维持每边95%、内部过半证据；新增 RGB 容差2、角点单通道变化上限64（工程初值，非真实样本已校准），支持实际测得的深浅中性墨色及抗锯齿混合；不同颜色局部斑块仍参与图形检测，不当成背景。未证明的复杂高亮/纹理不强行剥离。
- 整行原文始终保留。彩色区域及普通区域各最多一次独立复认，0.80 门槛与原有边缘/几何校验保留；若两区域按原空间顺序完全复核原文（允许边界空白差异）则保留原文投影。整行0.42以上但不足0.80仅作佐证，双区域均独立达标且准确吻合才准入，取二者最低分；高分整行取三项最小分。保持原明确 Unicode 标签双区纠正保护；普通 OCR 字符有冲突不猜测或重复追加。仅对单一边缘图形、独立复认明确为单个非文字 emoji、几何覆盖、非显式 Unicode 文字标签的单个边缘字符与剩余文本精确对应且三项高分的场景，允许排除误识别字符；空结果/失败/纯符号不得据此删字。原始质量仍为 AMBIGUOUS，投影 PARTIAL，复用现有下游独立投影准入。
- 原33项解析回归保留，新增5项（深浅色与渐变、局部斑块与真实图形、双向单字语义、冲突/缺证、明确非文本证据）；总38项。真实高亮/陌陌 OCR 样本与复杂非平面背景 NOT_RUN，仍需设备回放；本批 CI_PENDING，不核销。

## PM-1 公共返回、资料身份、会话详情事务

- Main 基线 2e4084974b91f5022771bc0ea4c7bc64bbcfcacc；CI 48073995634 success。PP-DEV b61a5b7eed16bdbefa381ceb5146ae64a2ac4412 仅节点结构和技术参考，重新编写三个公共事务目录，不增加 Gradle 模块。无障碍快照补实际 longClickable/scrollable/selected/前后滚动能力只读事实；不执行节点 Action。导航使用当前授权物理入口和动作回执，明确未派发才允许再次提交，返回以两次真实页面确认；聊天返回 toolbar_id/appbar_id ImageButton，资料返回 iv_back/rl_toolbar/toolbar_id/collapsingToolbarLayout。
- 资料页 root_layout/appbar_layout/tabs/pagertabcontent 与背景或返回结构，明确标签、资源ID、name+icon 同父长按结构采集唯一 ID；冲突拒绝；未读到时按现有实际 RecyclerView 视口、82%下界和固定按钮边界仅一次上滑（520ms），无旁路。会话详情调用消息解析已存在的结构/方向证据；父供给选中直接会话行、真实登录账号、未读计数，子事务负责进入、调用资料/消息、返回来源；新档案与历史由现有会话数据及消息事务决定，不重复存储。
- 保守新接线：以同次导航、标题和本次正文锚点保护返回归属；独立登录账号尚无生产供给；平台滚动 action 可用性证明最新位置，非真实设备已验证。OCR-only 无可靠正文锚点、控件或滚动证据不足时暂不执行，不冒充已有真机能力；PM-2/3 接线时核实并完善实际样本与恢复。原有消息事务和 AI/会话模块保持不变。新增5项公共事务结构/动作状态测试；扩展现有架构反例，仅读取滚动 action 元数据而不执行；CI_PENDING，真机 NOT_RUN。未修改规范或 PP-DEV。

## OBS-S3 明确页面故障现场取证（CI_PENDING）

- 初始与整合基线 `8040d53dcc666059dbb07355fc5cc82f5fefe6ef`；S1 CI 47979982934 成功；S2 CI 47981844178 测试、Freedom APK 与当时基线 T14 删除模拟成功。保留 PM-01、MSG、OCR、AI、会话等原有成果；本次仅补齐第14分片明确要求的故障截图/节点树，不变更业务条件、节律、页面匹配、恢复、权限或工程规范。
- 原运行层已有 AccessibilityClient.captureWindow（API30+，API34+ 窗口级；低版本受原平台接口限制）和 nodeSnapshot，复用唯一入口、查询预算及目标窗口安全校验；既有页面不可用、手势失败/未知、编辑器实际写入故障及明确 PAGE_FAULT 报告才提供短期取证能力；当前公共返回、资料、会话与消息事务在真实页面故障分支报告，正常取消、AI/存储等非页面故障不自动截图。故障请求捕获运行、当前授权、平台状态、窗口修订及时间，单在途，无等待队列；取证前后同目标、同窗口、同代次/修订及授权复核，最长有效窗口3秒，不能保证业务恢复前一定取得截图；已变化/失权/超限等记录真实缺失，不阻塞或控制业务。原截图平台拒绝原因仍可能是通用 PLATFORM_ERROR，不伪造更具体错误。
- 进程宿主先提交原故障，单次后台取证，结果关联原 eventId 与 Incident；可确认同一故障范围（运行/事务/原因/窗口/修订）的重复发生采用有界累计记录并引用原故障，不再次采集。采集结束只关闭证据收集，不宣称业务恢复，保留真实缺失及关联。既有 Observation 唯一提交/附件/冻结/滚动/综合导出继续复用。节点树只保留节点结构、安全格式类名/资源ID、坐标和状态，不保存 text、description、编辑值、密码；截图在内存进行缩放与内容节点遮挡，保存 JPEG 脱敏布局证据而非未经处理的全屏，完整可信树/根范围不足则缺失；对自定义绘制的任意敏感像素不能承诺自动识别，真实隐私效果待设备核验。节点树512KiB、图像1536KiB，复用单事件附件2MiB及既有磁盘上限。未引入截图存储、导出旁路、第三方依赖、新权限或生产文件。
- 原 B05 31项保留，增加 explicitSceneResultLinksFaultAndEndsCollectionWithoutClaimingRecovery；A03原8项保留，增加 explicitFaultSceneUsesOnlyCurrentAuthorizedTargetAndRejectsChangedRevision；账本同步。验证捕获范围与引用契约，不把 JVM 伪装成 Android 实际截图测试。最新仓库 T14 原脚本在后续 OCR/AI/公共事务接线后仍需对应更新核验，不沿用 S2 成功作为最新分支退役证明。本地无 Android 构建环境，依既有授权远端 CI；真机截图/节点树、UI像素遮挡、安全窗口、快速转场、真实业务闭环、持续性能尚未验证，OBS_BLOCKED。

## DB-01（CI_PENDING）
- 原候选基线 `25cdb4da9f94b212a8185165e4ba84ab18c2f0ba`；整合基线 `6e620a0bbd53f463196738a1182d29bb093efc28`，保留 PM-R1 并行提交与已有台账；新增 reading 独立纯 JVM 公共算法、B03 测试及 A01 边界门禁，接入现有 Gradle/CI 与测试台账。
- 独立 Kotlin 1.9/JVM17 目标编译及4个测试方法通过；全仓 Gradle、架构检测和 CI 尚未执行。私聊退役脚本按登记报告目录识别 JVM 与 Android 测试任务，不减少既有测试；无动态业务接线，不修改规范，不核销。
