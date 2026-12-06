# STG — 全业务子事务准入、职责唯一与共享实现专项

> 状态：STG-B1/B2/C/D/E1 CI SUCCESS，真机待验；STG-E2 三来源动态执行接线已实施，当前 CI/真机待验；执行分支：PP-DEV；审计证据基线：68d53f134b6c7e703c3795bb1e9563d25f342d9e；日期：2026-12-06。
> 本任务包含第一批全仓子事务专项审计及后续真机节点树复核的全部已识别问题，不是仅修资料页。任务书中的阶段、编号和候选接口是施工组织，不是新增架构层、状态中心或生产 API 的授权。
> 用户裁决：主事务负责决策与授权，子事务负责执行与结果反馈。治理并非取消安全机制，而是消除重复安全所有权及额外业务阻断点，并消除重复生产代码。私聊、收到的招呼、附近的人必须共用个人资料页与现有个人动态浏览实现；前两者采集 ID，附近的人不采集 ID。

## 1. 执行入口与授权

- 开工检查 git remote / 仓库 ttiaogou/FRDM、准确分支 PP-DEV、HEAD、工作区干净；任一无法确认立即停止。禁止操作其他分支、强推、覆盖并发提交。审计基线用于定位，不要求回退；当前 HEAD 有变化须核对已实施差异和冲突，再连续执行未完成项。
- 完整阅读 AGENTS.md、docs/agent/parts/00-架构冻结与强制约束.md，以及本任务对应的 02、03、04、05、06、07、09、10、11、13、14、15；涉及 01、08、12 时补读相应规则。读 docs/audits/ARCHITECTURE-GOVERNANCE-POLICY.md、BUSINESS-REGRESSION-PROTECTION-POLICY.md、RESPONSIBILITY_MAP.md、AUDIT_REGISTER.md、AUDIT_CHECKPOINT.md、AUDIT_CLOSED_INDEX.md。遵守原规则，禁止修改规范绕过检测。读取 active 下 BLR/PSC 任务检查点，避免并行改动同一职责或回退其已验收成果；不得另行施工其范围。
- 授权范围：本任务明确列出的子事务门禁所有权与流程收敛；个人资料页、ID采集、个人动态浏览共性迁移及三个调用方接入；聊天详情主备指纹改造；有等效证明的重复方法、分支、旧入口退役；直接相关测试、观测、治理台账。允许在现有模块依赖与权威宿主内提取必要共性，不授权重建架构、新增平行管理器、全局状态机或调度中心；新增文件必须有必要性和路径说明。禁止擅自删除文件、检测或有效测试；需删除整个文件时单列申请，不能让未接入旧实现继续作为运行旁路。
- 不修改无关页面指纹、手势算法及参数、坐标扰动、滑动轨迹、输入节律、默认配置、持久化契约、消息去重、发送安全断言、统一入口及原有恢复规则。已有采集阈值和动态抽样算法不变（用户明确要求 ID 缺失时一次实际有效上滑后重读；核对现有重试语义，未派发不消耗次数，父任务后续允许重试，不把一次采集缺失变成永久失败）。不以测试通过为由降低安全断言。
- 任务按 A→H 连续施工，不等待逐阶段批准；遇真正架构/授权冲突记录阻塞项及可选修法，保留安全机制，继续不依赖该阻塞的项。不开新的大范围研究，不重复已确认的审计；只进行一次当前基线定位及必要正反调用链核验。各独立阶段完成后做相应 diff、验证、治理记录及阶段原子提交；不得提交解除门禁但尚未闭环的半成品；最后 H 统一综合验收。此为用户接手施工时的分阶段保存要求；若无法执行 CI/真机，如实列待验，不伪造核销。

## 2. 共用契约（每阶段强制）

| 事实 / 决策 | 唯一责任 | 子事务行为 |
|---|---|---|
| 主任务、目标联系人/条目、任务代次、操作意图、源页面和预期目的地 | 现有主事务及权威租约/身份所有者 | 继承并校验现有上下文，不另发授权、不重新绑定 |
| 页面身份与页面切换 | 现有统一页面判定、父任务的导航结果消费 | 使用权威判定；未确认页面只读，页面变化暂停旧写权；不得自行用内容结果认证页面 |
| 当前动作的真实可执行性 | 现有统一执行门禁、动作组件定位及安全区域检查 | 实时节点、可见、enabled、唯一、当前窗口、范围、遮挡、租约/代次、手势互斥；最终执行通道原样保留 |
| 执行事实 | 唯一手势通道和现有回执 | 区分未提交、暂缓、实际完成、实际失败、取消；回执不等于目的页已到 |
| 结果业务裁决 | 父任务 | 子事务返回事实、原因和结果；父任务决定继续/重试/跳过/恢复/计数 |
| UNKNOWN/启动接管/异常恢复 | 现有恢复权威所有者 | 原有必要稳定样本、隔离与确认不取消；正常已授权路径不得套用异常恢复双采样 |
| 异步和隐私 | 现有生命周期/数据边界 | 每访问实例隔离，取消/迟到回调不得串线；日志掩码，证据走统一导出 |

关键拆分：页面结构成立 != 联系人身份已验证 != 当前局部动作区域就绪 != 消息可发送。读/搜索/定位不得被后续身份绑定或发送条件反向阻断；发送与计数继续要求已有身份、授权、结果验证。昵称被通知遮住但底部结构仍成立时，不否认同窗口、同代次已经验证的会话；不据此盲目点击遮挡区，不跨窗口复用联系人绑定，不凭备用指纹新建未知联系人身份。若遮挡导致全局门禁拒绝，走现有暂缓/恢复，不因本任务放宽。布局判定不等于动作许可。无需强制每一操作重做整页多轮认证，仍需新鲜节点/窗口校验和真实导航确认。

门禁逐项裁决：KEEP（独立必要安全事实）；REUSE（同事实已有权威结果，消费而不重判）；MOVE（前置/后置到真正所有者，不能丢失）；REMOVE_DUP（已证明重复且无独立安全事实）；BLOCKED（证据不足、冲突）。不得按调用次数机械删除：最终派发前窗口/租约复核、实际到页、身份冲突、遮挡、实际结果及恢复双采样是不同安全事实。

## 3. 第一批审计结论与源码锚点（全部纳入）

路径简写：M=app/src/main/java/com/freedom/adapters/social/momo/；A=app/src/main/java/com/freedom/adapters/accessibility/android/；B=business/src/main/kotlin/com/freedom/features/。行号为审计 SHA 的定位提示，当前版本以方法和真实调用链为准。

| 编号 | 证据、根因 | 施工与验收 |
|---|---|---|
| ST-G01 P0 | M/MomoSocialAdapter.kt isIdentityProfileActionWindow L4106–4115；Activity 不匹配时要求 ID parser CONFIRMED 才允许去寻找 ID；inspectPendingSayHiAvatarProfile L3854–4017 / dispatchSayHiProfileIdentityScroll L4018–4097，私聊 WAITING_PROFILE L7875–8206。存在自证循环风险，非已复现死锁。 | B/C：资料页结构与授权独立于 ID/Activity 单一门槛；现有合法资料页、当前窗口、安全 viewport、租约允许采集上滑。ID 不存在不能否决资料页；错误页/旧窗口仍拒绝。 |
| ST-G02 P1 | 同 adapter 两条 inspectPending... 与 dispatch... 平行读取、等待、滑动、回执、重读、返回；共同 parser、scroll policy、deferred gate、executeIdentityProfileScroll、submitVerifiedProfileBackNavigation。 | B/C/E：一份资料读取与采集执行流程，调用方仅参数及父任务结果处理；不复制方法体、不保留可运行旧链。 |
| ST-G03 P0 | M/MomoSocialAdapter.kt L2000–2030、2281–2427、5139–5155：inspectSayHiCardListTapTarget、observeStableCardTarget、dispatchSayHiCardListTap、receivedGreetingsEntryCardNavigationEvidence；MomoSayHiCardListTapPolicy L27–93；MomoGesturePageReadinessInspector L202–224。多轮整页/同目标采样和重复 Activity 检查。 | G：主任务确认入口归属后，子事务查找唯一 close_container+列表，直接经统一通道执行；保留最新节点、窗口、区域、遮挡、租约、回执及实际列表到达验证；删除仅重复准入的稳定等待。 |
| ST-G04 P0 | M/MomoChatPageModels.kt L132–140、267–274：重复 hasStableChatDetailFingerprint，唯一 TITLE_COMPOSER_EMOTES AND 路径；MomoChatPageInspector L121–178、361–413：发送词过宽，早停只看原三锚点；MomoAlternativeFingerprintPolicy 已有 OR 能力。 | F：两主两备独立结构指纹；底部不依赖昵称/头像/消息条数/已读内容；分类、readiness、binding 共用判定，不新增识别器；采集与发送局部安全分离。 |
| ST-G05 P1 | B/aireply/AiReplyObservationRuntime.kt handlePrivateStartupDetailOwnership L4078–4225：启动/恢复接管耦合 route、节点数、消息列表、editable、touch、Android readiness 和 recovery 双样本。非所有正常私聊入口。 | F：页面/主事务接管与局部读取、输入 readiness 分层；正常归属不被消息/输入可用性阻塞；未知启动恢复仍保留必要双样本、归属/身份及租约证明；不能凭空接管任意聊天。 |
| ST-G06 P1 | 同文件 inspectGreetingChatAdmission L1077–1187，DETAIL_READY、source row、verified ID、header、current window、lease；ReceivedGreetingsChatEvidence、hasOffscreenGreetingChatLocators，回调二次 admission。是职责耦合候选，尚未证明所有条件阻塞读取。 | F：追踪采集、绑定、发送及回调各消费者；采集前不要求绑定完成；新绑定/发送保留 verified ID、原始目标及来源证据，已绑定回调校验同 session/代次；去除对同事实重复获取及无关 readiness。 |
| ST-G07 RETAIN | 用户最新裁决：B/nearbybrowse/NearbyBrowseRuntime.kt observe L366–409 的 (page.count ?: 0)>5 是正确业务规则。M/MomoPageInspector.projectNearbyPage 用 tv_tab_title + startsWith("动态") 定位，数字独立解析；裸“动态”可匹配，count=null。 | B/D/E：保留原决策，三调用方共用；已确认资料页的未知/无数字/0–5 直接返回，不为可选浏览重复重读、等待或恢复。观测仍保留真实 count=UNKNOWN/未显示，不伪造实际0或浏览成功。 |
| ST-G08 P1 | A/AndroidAccountBrowseWorkflow.kt checkDetailPageLoaded L2536–2597：普通/图片/视频详情正常点击后仍要求 REQUIRED_STABLE_PAGE_SAMPLES；这是父工作流门禁而非子自证。 | G：正常已授权进入在一次权威、真实的目标页结构证据与当前窗口成立后开始相应子操作；仅有点击完成不够；异常恢复仍按原规则稳定验证；内容未加载只等待对应局部能力。 |
| ST-G09 P2 | A/AndroidAccountBrowseWorkflow.kt L2656–2732；M/MomoSocialAdapter.kt readImageCommentStructure、readBrowseContent L1301–1374：内容读取、窗口和 fingerprint 重查，普通详情遮挡记忆；B/AccountBrowseRuntime.kt L218–342：部分内容可评分，不能证明移动/结束/滑动安全。 | G：同一观察事实由权威投影消费，不重复认证；新鲜窗口、局部读取有效性、部分数据语义、实际滚动/结束证明保留。 |
| ST-G11 P0 | NB-DEVICE-001 新增真实不返回事故：见 §4.4；InputOriginClassifier.noteActivityTransition 的第一过渡关联，AppCompositionRoot 转发 NearbyBrowseModeRuntimeAdapter.attachNavigation，NearbyBrowseRuntime.attachNavigation/matchesAttachedEntry/ownsChild 以唯一 ticket 的窗口与 Activity 为硬匹配；真实资料页不匹配而 UNCLASSIFIED。 | B 优先修复现有导航关联和父归属衔接，E 共享子事务消费权威结果，G 核查同类真实入口。不得放宽最终窗口/租约/指纹、不得凭同包或裸组件接管其他目标。 |
| ST-G10 P2 | M/MomoSocialAdapter.kt L818–828 图片 Activity/内容可见性耦合；MomoGesturePageReadinessInspector L253–257；MomoDynamicDetailFingerprintPolicy L136–177：普通已有三条结构路径、视频全屏媒体及顶部/发布证据。 | G：区分页面身份、加载、操作区域；普通/图片/视频子事务共用必要准入语义，不统一为宽松 Activity-only；没有实证的专属指纹不改，列待真机。 |

补充线索：M/MomoInterceptionTransactionController L63–128 已体现父事务拥有联系人、子事务依据当前 setting_layout_harass/拦截消息弹窗/状态执行；MomoPrivateFollowUpController、MomoImageSendTransactionController L197–280 有相册/目录/Freedom/选择/发送确认及重试流程；必须纳入 A 的门禁台账，但不预设其安全检查冗余。AiReplyPageStability 是 inbox 暂态分类保留，不是所有聊天详情稳定门禁。Nearby 列表安全选择、直播/房间/裁剪排除及误入房间的历史证据说明正确点击不能代替实际到页验证。

## 4. 节点树证据（脱敏结构摘要，足以指导施工）

原始采集来源：用户 2026-12-06 上传 AutoJs6 JSON；初始 私聊资料页.json 为桌面（113 节点、无陌陌节点），已由 私聊资料页(1).json 替代。所有有效样本包 com.immomo.momo，720×1600；坐标只证明布局，不得硬编码。原始节点树含他人昵称、平台 ID、聊天文字，不上传公共仓库；需要测试 fixture 时以本节结构生成最小脱敏样本，不能把真实个人信息写入测试/日志。没有上滑前后成对样本、通知遮挡实际样本、发送按钮出现样本；对应场景须回归及真机验收，不能声称已经验证。

### 4.1 资料页
| 样本 | 节点数 | 不同资源 ID | 动态标题 | ID 候选可见 |
|---|---:|---:|---|---|
| 私聊资料页(1).json | 180 | 53 | 动态1 | 是 |
| 附近人资料页.json | 205 | 55 | 动态39 | 是 |
| 收到的招呼资料页.json | 161 | 58 | 动态54 | 否（存在但超出屏幕） |

三者共有 53 种资源 ID；附近人的 55 种也均在招呼中。共同组件：root_layout(ViewGroup)，personal_root_image(ImageView)，appbar_layout(LinearLayout) 及其 collapsingToolbarLayout(FrameLayout)，personal_profile_name(TextView)，toolbar_id、rl_toolbar 与 iv_back(ImageView)，tabs(HorizontalScrollView)，其后代 tv_tab_title(TextView，关于他/动态数字)，pagertabcontent(ViewPager) 和内部 RecyclerView。root_layout 直接包含 appbar_layout 和 pagertabcontent；其余用实际祖先关系，不假定所有节点直接父子。私聊 tabs 区域 y846–946、内容 y946 起；另两份 y965–1065、内容 y1065 起。返回 iv_back 均 [30,64,102,136]。保留资源 ID/类/祖先/合理区域定位，不绑固定屏幕位置、动态数量、昵称或 ID 可见性。优先复用 MomoPageInspector 中现有资料结构投影，统一供所有调用方；如 Activity 与结构证据不一致，仅按现有页面安全规则及明确结构裁决，不允许任意 Activity 放行。

三份有 ID 候选行：可点击且长按的 LinearLayout 直接含 ImageView icon 与 TextView name（6–12 位数字候选）；招呼样本数字行 y1619 起、visible=false。MomoSayHiPlatformIdentityParser 已识别此结构及明确 ID 标签/专属资源 ID；原规则不改，任意年龄/点赞/数字/name 不得认作身份。不可见节点仅为搜索线索，不采集成已验证 ID；一次真正有效上滑后获取新树，找不到则返回 MISSING/RETRYABLE；歧义/冲突不写入 verified，按既有身份策略处理。

### 4.2 聊天详情
消息详情.json 192 节点/99 种资源 ID，消息，详情.json 106 节点/73 种，交集 72。共同：layout_root，appbar_id/toolbar_id/name_layout/chat_user_name(TextView)，chat_toolbar_menu_container/chat_toolbar_avatar(ImageView)，message_chat_recycler_view(RecyclerView)，message_editor_gallery(LinearLayout)，message_layout_editor_text(RelativeLayout)，editor_layout/message_ed_msgeditor(EditText)，message_btn_openemotes、message_btn_selectpic、message_btn_gotoaudio，paper_single_chat_top_container、paper_single_chat_bottom_container、chat_background_paper_container。消息区底部分别 y1016/1359，输入框及底部区域仍存在。顶部头像两份均可见可点，不代表其点击目标已实证；本次不擅自替换现有头像入口。
- 主路径 A：有效 chat_user_name + message_ed_msgeditor，在同一聊天根、相应上部/底部区域及正确类型。
- 主路径 B：有效 chat_toolbar_avatar + message_chat_recycler_view，在对应顶部与消息容器。
- 底部备用 A：message_chat_recycler_view + message_editor_gallery，二者同聊天根且具备合法消息区/编辑容器关系。
- 底部备用 B：message_layout_editor_text 位于 message_editor_gallery，具有聊天专属输入功能锚点（message_ed_msgeditor 或 message_btn_openemotes/对应输入子结构），并与 paper_single_chat_bottom_container 或其他已确认聊天根结构匹配；不依赖任何顶部昵称/头像。不得仅用通用 EditText 或通用聊天词。优先以现有识别器真实类型与祖先关系验证，若备选 B 祖先关系与原树不符，使用同根及区域关系；必须独立覆盖顶部全遮挡，不能退化成另一条需要顶部的路径。
- 四条 OR，路径内 AND；复用 MomoAlternativeFingerprintPolicy，统一 hasStableChatDetailFingerprint 的实际权威逻辑，不重复布尔表达式。早停改为任一路径已满足且不丢失后续消费者必需局部信息；不能强求 TITLE+COMPOSER+EMOTES 全存在。保留其他页面排斥、真实当前窗口、明确单聊专属布局和完整有效证据。不以“发送”普通文案作为指纹（两份样本无发送按钮）；发送实际发生仍须按原逻辑检查正确目标和输入/发送区域。
- 有顶部通知时：保留已绑定身份与同代次页面事实，底部备用可证明聊天布局；上部动作若被遮挡暂缓，底部动作仍须独立经过既有遮挡/安全门禁；未绑定身份不能借底部指纹跳过身份验证。测试分别覆盖只缺昵称、顶部全部不可见、消息卡片压缩列表、输入区被遮挡、非单聊/错误页面/窗口变化及全路径不满足。

### 4.3 招呼入口卡片
入口卡片(1).json 219 节点，view_container→close_container(LinearLayout，clickable=true、enabled=true、visible=true，区域 [538,97,690,169])→TextView 文案“列表”。子事务定位唯一明确目标；新鲜节点范围和祖先关系、实际目标窗口及父任务授权成立即交统一点击通道，不再要求多轮整体稳定；若目标缺失/歧义/裁剪/遮挡等按已有暂缓与恢复。点击后确认招呼列表而不是只确认回执。返回私聊沿实际直接返回流程，不凭假定卡片宿主页新增返回阶段。


### 4.4 附近资料页无数字且不返回（ST-G11；复用现有 NB-DEVICE-001）
用户提供 `不返回故障-742.zip` 和补充照片。重新读取实际 events.jsonl：seq328 NAVIGATION ATTACHED 将源 command=nearby-8-33（来源 window724、generation18）关联 dialog.h window792/generation19；seq329 MATCHED；seq331 classIsActivity=false / CLASS_NOT_TRACKED；seq349 在真实 window791、activityClass 空、generation19，CHILD_OWNERSHIP_NOT_CONFIRMED（navigationAttached=true、childOwned=false，phase PROFILE、pending NONE）；seq350 PAGE_UNCLASSIFIED、351 UNKNOWN_WRITE_HOLD、352 PAGE_ROUTE_UNCLASSIFIED。现场 incident-352 有截图和无文本节点树；照片显示动态标签存在但无数字。源码及事件均证明阻断在数量决策之前，安装 APK SHA 未确认，不声称精确同版本复现。不得将事故错误归因于 null count。
权威路径：InputOriginClassifier.noteActivityTransition（341 起）从唯一已派发 NAVIGATION_ENTRY 动作关联短期票据，AppCompositionRoot（1299–1307）转发 attachedSelfNavigation，NearbyBrowseModeRuntimeAdapter.attachNavigation（77）→ NearbyBrowseRuntime.attachNavigation（236）锁定首张 transition；matchesAttachedEntry（267）精确匹配目标窗口/Activity；ownsChild（284）→ observe（315）拒绝进入 Phase.PROFILE 决策（366–385）。AppCompositionRoot（846–848）又将 ownsChild/ownsRecoveryWindow/permitsCommand 注入 adapter 路由与动作门禁，单纯修改 observe 的 if 不能修复。
B 阶段修复要求：保留真实派发因果/源命令、源窗口代次、当前 run/lease、有限关联窗口及外部触摸隔离；在现有权威导航/页面观察链中区分中间窗口事实与最终目标到达事实。中间 dialog.h 或缺 Activity 不能永久占用目标关联；通过现有新鲜目标结构与可信同一导航因果补证/确认真正资料页，并由原 owner 更新一次归属，正常 route/READY 随之可推进。若缺可靠因果，只读重检或既有恢复，不凭同包/时间邻近/任意资料页认领。需复核 InputOriginClassifier 是否有通用因果追踪可复用及现有 dialog.h 特例，不能为附近改坏其他导航或新建票据中心。最终执行门禁不变，真正到页后 count=null 直接 BACK，通过统一组件返回及实际列表确认。测试覆盖原始故障因果、无数字/0–5 返回、实际新窗口正确补证、无因果/外部触摸/异窗异代次拒绝、误入房间与返回失败不计成功；复用 B03、MomoBrowsePageEvidenceProtectionTest 与现有授权测试。设备未验收。

## 5. 连续施工阶段（有明确输入、动作、完成条件）

### STG-A — 一次性基线与全范围门禁台账
接收上述第一批 10 项与 ST-G11 最新故障，不重做整轮审计。仅核对当前代码、已变更门禁、正反调用、现有公共能力/权威宿主、相关测试入口及规则冲突。第一批扫描覆盖 app/business/core/gesture/ocr-plugin-api/ocr-plugin 的 436 Kotlin/Java 生产文件目录，但未逐方法完整裁决，不能冒称已证明全仓可删。补齐下列 36 个功能治理对象（功能分类，不要求新增 36 个类/事务）。每个对象记录真实入口→门禁→动作→回执→结果消费者、事实、所有者、正常/恢复路径、裁决、等效证明；没有实际独立事务的合并到真实宿主，标注原因，不漏项。
- 私聊 01 聊天详情、02 头像、03 资料页、04 历史搜索、05 OCR、06 文字回复、07 图片发送、08 图片重试、09 消息拦截、10 返回。
- 招呼 11 入口搜索、12 卡片、13 头像、14 资料页、15 对话详情、16 ID 补采、17 OCR、18 回复、19 返回招呼列表、20 退出至私聊。
- 附近的人 21 资料页、22 个人动态、23 返回、24 误入恢复。
- 公共动态 25 普通详情、26 图片、27 视频、28 评论、29 丰富度读取、30 位置恢复、31 返回。
- 共性支撑 32 弹窗、33 导航、34 节点复核、35 恢复、36 手势。
产出：现有任务文档检查点中的简明门禁处置表（不另建重复台账），关联原审计编号；发现独立必要门禁标 KEEP，不为追求 100% 删除率移除。以源代码调用证据确认修复路径再进入 B。

### STG-B — 三资料页共用结构投影与节点定位（G01/G02/G07）
复用现有 MomoPageInspector、MomoSocialAdapter、MomoGesturePageReadinessInspector 的权威页面分类/动作门禁，统一 profile surface 结构、tab/count/当前 viewport/返回组件及实际页面结果，基于第4节证据，不新增并行识别器。isIdentityProfileActionWindow 改为消费已经确认的资料页结构及父任务有效授权，不再通过 parser 结果认证自己；局部 ID 解析不能否决已确认证据，Activity 不是单一充分/必要证据。保留非目标页面排斥、当前窗口/代次、安全动作区。数量未知保留真实观测语义，但业务决策按原 (count ?: 0) > 5，未知/无数字直接返回，不附加重读门禁。先解决 §4.4 导航归属衔接（ST-G11），不把动态标签或数字当作子事务二次认证；具体技术路径见 A 台账。测试三样本同一识别/定位；ID 缺失/隐藏仍是资料页；错页、窗口变化、不完整证据仍拒绝写。

### STG-C — 私聊/招呼 ID 采集唯一实现（G01/G02）
从两条 inspectPending.../dispatch... 中提取到现有合法宿主的一个共享采集执行流程：有效访问→当前树解析→CONFIRMED 输出；MISSING 查找实时合法垂直 viewport→一次实际有效上滑→重新采集新树→输出确认/缺失/歧义/取消。MomoSayHiPlatformIdentityParser、MomoSayHiProfileScrollPolicy.resolveIdentityViewport、MomoSayHiProfileDeferredRetryGate、executeIdentityProfileScroll、原有回执与 profile 返回能力复用，不复制、不另造 parser/gesture policy。已提交等待终态，DEFERRED_NOT_READY/未派发不计次数；真实失败按既有有限重试/恢复处理，不把 gesture request 当已滑动。父事务保留身份验证与缓存语义，缺失/暂态失败不得污染永久失败缓存或阻断下一次合法采集，冲突仍阻断错误回复。ID 结果与浏览结果分开；取消/冲突/失去授权停止后续写，普通缺失按主事务现行裁决决定是否继续浏览。测试两个入口均走同一执行体，状态/租约/回执隔离，延迟、缺失、冲突、窗口变化安全。

### STG-D — 迁移现有个人动态浏览能力（G07）
唯一算法来源 B/nearbybrowse/NearbyBrowseRuntime.kt：Phase.PROFILE、sampleTarget(count)、sampledRows、observeDynamicProgress、resetScrollProof、stalledDynamicPage、settle、NearbyDynamicEndReason、WAIT_RETURN；配套 MomoPageInspector 的动态列表投影与入口识别。从当前附近人宿主收敛实际浏览执行（动态入口、抽样、进度、滑动回执、无进展、已加载全量、互关限制、抽样结束、返回）到现有架构允许的唯一共性宿主；不让私聊启动整个 NearbyBrowseRuntime，不复制算法、条件、状态机。附近列表遍历、安全选人、附近专属计数仍归附近主任务。
保持 count>5 进入，未知/无数字/0–5 直接返回；诊断保留真实未知并反馈，不新增等待，抽样函数/阈值、真实 row 去重、实际滚动与结束证明、加载/不完整数据、互关限制、无进展和手势参数沿用；不浏览公共动态替代个人动态，不新增互动、发送或点赞。每次 profile visit 独立进度、样本集合、检查点、租约；禁止共享可变字段导致用户串线。先对附近既有行为证明等效，再接其他业务。

### STG-E — 三主事务接入统一个人资料页（G01/G02/G07）
概念契约（按现有类型表达，不强制新建类）：父任务提供访问上下文/租约、collectIdentity、browsePersonalDynamics、原始返回目标；子事务返回 identityOutcome、dynamicOutcome、navigationOutcome（以及必要动作事实）。私聊 collectIdentity=true，招呼 true，附近 false；三者 browsePersonalDynamics=true，动态数规则共享。三者调用同一资料读取、可选采集、动态浏览及返回执行体；附近不触发 ID parser/ID 滑动。资料页执行顺序：确认已授权到页→可选 ID 采集→当前资料状态读动态数（未知/无数字/0–5直接返回）→若>5实时定位动态标签（ID 上滑后用新树，不复用旧 bounds）→浏览→按实际栈从个人动态返回/离开资料页→确认调用方指定的实际目标。仅在已知 count>5 且标签因滑动不可见时，沿现有安全节点搜索/滚动策略有界定位，不新增手势算法；不为找动态标签重复开资料页。返回目标由私聊/招呼/附近调用现场决定，不写死为附近列表，也不新增全局 BACK。未返回目标不能报告完整闭环；保持既有父任务计数、绑定和回复语义，不因浏览成功代替回复/身份确认；不把浏览失败伪装成成功，父任务依已有错误分类裁决。
验收：3 种来源同一真实执行链；私聊和招呼完成采集后接动态，附近跳过 ID；count=1/5/6/未知、可见/不可见 ID、互关限制、实际返回失败及迟到回执、用户停止/代次切换、身份冲突均覆盖；不能为减少代码引入第二套授权或导航。

### STG-F — 聊天详情主备指纹与职责分离（G04/G05/G06）
在现有 MomoChatPageModels、MomoChatPageInspector、MomoAlternativeFingerprintPolicy 统一四条独立结构路径，依据4.2；检查 MomoGesturePageReadinessInspector 等消费者，禁止旁路继续强制旧三锚点。页面确认不依赖消息数量、消息头像/内容、ID 读取、输入可写、全页稳定；局部行为仍需相关区域、最新树和最终授权。观察、历史搜索、头像定位应早于绑定需要的采集，不能因身份未完成而等待身份完成才开始采集。
handlePrivateStartupDetailOwnership：区分正常已知父任务进入、冷启动未知归属接管、异常恢复；正常消费权威到页结果，未知接管保留原有身份/来源/租约与恢复双样本；把 messageListCount/editableInputCount 等局部能力条件移到对应读取或发送操作，不能让未知会话自动获写权。inspectGreetingChatAdmission 与 ReceivedGreetingsChatEvidence：列出读、绑定、写、回调四类消费者；读路径仅需合法观察与真实上下文，绑定及发送需原目标身份/租约，已有绑定回调验同代次、窗口及对应会话，不重复强制因通知遮挡消失的 header。身份冲突、不同联系人、不同任务、旧回调仍拒绝。AiReplyPageStability 原 inbox 暂态分类不可误删。验证顶部遮挡后底部指纹成立、发送仍拒绝错误目标、输入区遮挡不派发、未绑定可安全搜索、异常恢复不降级。

### STG-G — 卡片、公共动态与其余子业务准入收敛（G03/G08/G09/G10 与 A 中其余全部对象）
1. 卡片：MomoSayHiCardListTapPolicy 负责一次结构定位事实，主任务确认入口归属后消费；inspect/observeStableCardTarget/dispatch/navigationEvidence 中逐项去掉仅重复的 Activity/整页稳定/同目标间隔等待。仍在派发边界用实时组件及窗口/安全区/唯一目标/租约证明，不允许旧坐标。一次正确点击仍等待实际招呼列表证据。
2. 公共动态普通详情/图片/视频：AndroidAccountBrowseWorkflow.checkDetailPageLoaded 正常有权进入不再强制连续稳定样本，改为当前真实目标页权威结构确认 + 当前有效任务/窗口，非点击成功即进。异常/UNKNOWN/误入恢复样本门禁保留。MomoDynamicDetailFingerprintPolicy 已有普通三路结构，非本次另造；图片/视频页面身份与内容加载/局部 viewport 可用性分离，证据不足保守只读。readBrowseContent/readImageCommentStructure、详情读取及手势 readiness 共用当前投影，保留异步新鲜性、局部真实证据、部分内容不能证明移动/结束/安全滚动，原丰富度算法、图像横滑/Back、视频和评论原规则不变。
3. 对 A 的剩余 36 对象逐个处置：头像实时定位、历史搜索、OCR、文字/图片发送、图片重试、拦截、各返回、弹窗、导航/节点复核/恢复/手势。拦截以现有 MomoInterceptionTransactionController 的父任务归属+局部 setting_layout_harass、弹窗、实际状态与返回为基准；图片以 MomoImageSendTransactionController、MomoPrivateFollowUpController 的相册→目录→选择→发送真实结果为基准。只消除已证明同事实同所有权的重复判断/代码，不把 OCR/发送真实结果、候选身份、开关状态、消息计数/去重等必要门禁降级。动态列表和附近列表保留主事务安全区域、条目目标/房间排除及动作决策，不允许子事务改变目标。所有 A 对象都有 KEEP/REUSE/MOVE/REMOVE_DUP/BLOCKED 明确结果，不能只处理前十项后宣布全仓完成。

### STG-H — 旧实现退役、集中回归与交付
从三个入口实际追踪至唯一资料页执行体、唯一 ID 采集及 parser、唯一动态数量/入口/抽样/滚动/终态、唯一返回执行通道、唯一聊天详情指纹。扫描旧方法调用和不可达候选，证明无平行旁路；删除本次已授权且证明冗余的方法/分支，不删除文件，不能用兼容壳保留第二套算法。对新增抽象/类/文件列职责及理由，拒绝无实质共用的 wrapper；对真实不同父任务决策保留独立实现，不按行数减量硬合并。完整 diff 检查，执行原架构硬检测、现有相关回归、APK 构建，优先在已有黄金入口和相关测试补充场景，不无限新增测试文件，不删除/放宽断言。CI 使用提交对应 SHA，不能引用旧绿灯。
集中退化验证（临时注入必须恢复且不提交）：旧 ID 自证门槛回归、ID 不见即不识别、正常卡片双采样阻塞、顶部遮挡后所有指纹失效、已绑定与未知身份混淆、正常动态强制恢复双样本、count 未知却等待/错误进入浏览/不能直接返回、附近误采ID、三调用方任一绕过共享体、已提交未回执重复动作、迟到回调串线、实际返回失败仍推进、未确认发送却计数。证明已有/新增有效测试能阻断代表性退化；不得为验证而破坏原门禁。测试覆盖不等于设备证明；真机至少记录三资料入口、ID 缺失上滑后的动态入口、顶部通知/卡片压缩聊天、普通/图片/视频进入与返回、招呼卡片直接进入列表，及私聊/招呼/浏览原黄金闭环。必须实际反馈哪些验证无法执行。
故障证据按统一观测：STG 编号、父/子事务关联、门禁所有者、遮挡/窗口/代次、理由、真实回执、实际返回、失败点截图和节点树（现有统一导出）。严禁记录原始用户 ID、昵称或聊天内容到公共文档/日志。
治理四件套按现有规范仅更新实际相关行、沿用已有稳定审计编号（ST-Gxx 为本文映射，已有登记不重复编号）、检查点及待验证状态；仅有代码或单测不等于已核销，待设备验证必须留待办。不改规范、不覆写 BLR/PSC 任务书，不擅自删除本任务书。

## 6. 施工检查点与交付（执行者原地更新）

| 阶段 | 当前状态 | 证据/变更/验证 |
|---|---|---|
| A | 阶段台账已登记；实现待后续阶段 | 本轮固定 HEAD e520d120e3632ddcebc65efe9f700002fd1976ee；36对象定向裁决见 §6.1；G07 RETAIN、G11 OPEN；没有生产/测试改动，不核销 |
| B | B1/B2 CI SUCCESS | 47631237404、47634370840；G11 设备待验，不核销 |
| C | CI SUCCESS | [47636204638](https://github.com/ttiaogou/FRDM/actions/runs/47636204638)；真机/集中退化待验 |
| D | CI SUCCESS | [47637971835](https://github.com/ttiaogou/FRDM/actions/runs/47637971835)；真机/集中退化待验 |
| E | E1 CI SUCCESS；E2 实施待验 | E1 47639128752；两 AI 身份访问接入同一 PersonalDynamicVisit / submitPersonalVisitAction、原 lease 与目的地；受限未验证事项见 §6.7 |
| F | 待施工 | 四路径与准入分层 |
| G | 待施工 | 卡片/动态/其他门禁逐项裁决 |
| H | 待施工 | 旧链退役及集中回归 |


### 6.1 STG-A 基线接手及36对象门禁裁决（2026-12-06）

远端接手 SHA `e520d120e3632ddcebc65efe9f700002fd1976ee` 与原审计 SHA 的差异仅任务书，未见 Codex A/B/C 提交；无法访问其未提交工作区，不假定已修改。目录树未截断，436 Kotlin/Java 生产文件。核对 AGENTS、00/02/03/04/05/06/07/09/10/11/13/14/15、治理政策及相关既有 OWN、NB/URV/R10/BLR/PSC 记录；后续涉及其他分片按需补读。现有 OWN-04/05/06/07/08 分别保留路由/观察/租约/写权/恢复；OWN-09/10/11/13/14/16/23/33 为相关业务/平台 owner。URV 已清除 CARD_SUBMITTED 旁路，原 LIST_SUBMITTED 和实际返回确认保留；BLR 已有有界调度与异步终态保障，PSC 已有生命周期及历史槽隔离，均禁止回退。台账是定向门禁处置及施工映射，不是全仓逐方法验证或删除证明；KEEP 表示明确保护契约，REUSE/MOVE/REMOVE_DUP 表示后续实施裁决，移除须满足等效证据；有条件项标 BLOCKED/待核对，不能凭方法名删除。以下测试入口为已存在的落点，未执行，不标 PASS。

简称：S=MomoSocialAdapter；R=AiReplyObservationRuntime；P=PrivateMessagesTraversalTaskExecutor；G=ReceivedGreetingsTaskFlowController；N=NearbyBrowseRuntime；NA=NearbyBrowseModeRuntimeAdapter；W=AndroidAccountBrowseWorkflow；BR=AccountBrowseRuntime；Nav=MomoNavigationController；U=UiWriteAuthorization；GC=GestureExecutionCoordinator。共性最终门禁（36）及实际结果确认适用全部动作，恢复（35）不等于正常准入。真实各调用点以当前源码为准。

| ID / 对象 | 入口→门禁/动作→结果消费者（固定源码锚点） | 权威/裁决及后续证明 |
|---|---|---|
| 01 私聊详情 | R.handlePrivateStartupDetailOwnership/handleObservedPrivateDetail/admitObservedPrivateBusiness → S.inspectCurrentChatDetailFingerprint/MomoChatPageInspector → R/P.bindVerifiedDetail | OWN-05/09/16；MOVE 页面确认与局部消息、输入能力分离，REUSE 四路径；未知接管及旧会话隔离 KEEP；F，G04/G05 |
| 02 私聊头像 | S.requestContactIdentityCapture→inspectPendingInboxIdentityCapture→executeIdentityGesture→observeContactIdentityCapture；P.beginIdentityReturn/reconcileIdentityReturn | OWN-13/09；KEEP 新鲜同目标头像、唯一安全区域、回执/身份；MOVE 采集早于绑定，G01/F；不擅换顶部头像，跨目标负例 |
| 03 私聊资料 | S.inspectPendingInboxIdentityCapture→dispatchInboxProfileIdentityScroll→executeIdentityProfileScroll→submitInboxIdentityProfileBack→observeContactIdentityCapture | OWN-13/23；REUSE/MOVE 公共资料投影、ID、浏览与返回；G01/G02/G11，B/C/E；原回执和冲突保留 |
| 04 历史搜索 | R.trySearchUnreadPrivateDetail→privateDetailSearchEligible/Ready→ChatMessageReadCoordinator.readFreshStructureForSearch→isPrivateDetailSearchResultCurrent；P 历史重定位/边界/还债 | OWN-09/14/16；MOVE 局部搜索不依赖回复准入；KEEP 真实方向、未读/已读边界、检查点、底部证据、访问隔离；F/G，不改遍历算法 |
| 05 私聊 OCR | R→ChatMessageReadCoordinator.request/requestOcr→MomoChatMessageReader.readRecentMessages/applyOcrResults→MomoChatMessageOcrProcessor.recognize→批次回调 | OWN-14；REUSE 与17同批次执行，KEEP 请求/visit/窗口、方向/质量、资源、迟到拒绝；身份门禁仅作用绑定/发送；G，未证实额外 OCR 重复准入，不删 |
| 06 私聊文字 | R/B01 已绑定读→MomoDraftInputController.writeDraft/verifyDraft→S.sendDraft/submitBoundTextSend→R.handleSendConfirmationResult/finishConfirmedPrivateSend | OWN-07/09/16；KEEP 真实身份、去重、逐段输入、发送控件、收据唯一和计数；REUSE 页面判定但不撤回发送防错；F/G |
| 07 私聊图片 | MomoPrivateFollowUpController.observe→MomoImageSendTransactionController.observe→S.sendFreedomImage→verifyPrivateImageSend/inspectImageSendResult→原 follow-up | OWN-19/23；REUSE 已有相册阶段/ownedSelectionTarget/ownedSendTarget，KEEP 选图/目录/唯一目标/实际发送；R10-002 仍待设备验，G |
| 08 图片重试 | MomoImageSendTransactionController.reconcilePreSendSource/verifyPrivateImageSend→MomoPrivateFollowUpController.settle/observe→原重试/结束 | OWN-19；KEEP 未知结果先核验、已有有限重试及收据；不因同调用名称移除，G/B01 |
| 09 消息拦截 | MomoPrivateFollowUpController→MomoInterceptionTransactionController.observeInterceptionPage/observe→S.interceptionReturnedToChat | OWN-20/23；KEEP 同任务窗口、setting_layout_harass/弹窗与真实开关、返回原会话；REUSE 局部投影；R10-001 原用户名依赖已退役，不恢复；G |
| 10 私聊返回 | R.submitPrivateReturn/reconcileConfirmedPrivateReturn→S.submitChatActivityReturn/submitPageReturn→Nav.returnTarget→P.completeVerifiedReturn | OWN-09/23；REUSE 统一返回，KEEP 源组件实时复核、预约/终态、实际列表/未完任务；G，URV 不回退 |
| 11 招呼入口搜索 | G.beginNavigationTask/performInitialIdleStep→S.performReceivedGreetingsEntrySearchStep→MomoReceivedGreetingsEntrySearchController.mayDispatch/observeAfterGesture→S.inspectReceivedGreetingsTapTarget | OWN-10/23；KEEP 主列表目标、viewport/搜索代次、实际动作；REUSE 共用当前投影，G，L10-002 恢复需另保留 |
| 12 招呼卡片 | S.performReceivedGreetingsIdleStep→inspectSayHiCardListTapTarget/observeStableCardTarget/dispatchSayHiCardListTap→receivedGreetingsEntryCardNavigationEvidence→G 页面到达 | OWN-10/23；REMOVE_DUP 仅同事实多轮准入，KEEP close_container+列表及当前授权、实际列表；G03/G |
| 13 招呼头像 | S.processReceivedGreetingRows→dispatchSayHiReadOnlyAvatarTap/sayHiTapReadiness→inspectPendingSayHiAvatarProfile→原遍历账本 | OWN-10/13；REUSE 实时目标采集共性，KEEP 行归属/歧义及动作回执；C/G，不把昵称当 ID |
| 14 招呼资料 | S.inspectPendingSayHiAvatarProfile→dispatchSayHiProfileIdentityScroll→executeIdentityProfileScroll→requestSayHiProfileBack/submitVerifiedProfileBackNavigation→原招呼账本 | OWN-13/23；REUSE 同03，MOVE parser 从页面准入移除；B/C/E，G01/G02 |
| 15 招呼详情 | S.dispatchSayHiReadOnlyRowTap→greetingDetailNavigationVerified/greetingDetailHeaderMatches→R.inspectGreetingChatAdmission/G.replaceGreetingVisit | OWN-10/16；MOVE 阅读、绑定、发送分层，REUSE 四指纹，KEEP 来源、verified ID 与 lease；F/G06 |
| 16 招呼补采 ID | S.canStartGreetingDetailIdentityRecheck/startGreetingDetailIdentityRecheck→greetingIdentityChildCurrent→finishGreetingDetailIdentityRecheck | OWN-13/10；REUSE C 采集执行，KEEP 原访问/目标/冲突及迟到隔离，补采不创建独立授权；C/E |
| 17 招呼 OCR | G/R 当前读取→ChatMessageReadCoordinator.requestOcr→MomoChatMessageReader/MomoChatMessageOcrProcessor→R 当前招呼批次 | OWN-14/10；REUSE 同05，KEEP 任务/visit隔离及内容方向/质量；G |
| 18 招呼回复 | R.inspectGreetingChatAdmission→S.submitBoundTextSend→R.completeConfirmedGreetingSend/G.retainConfirmedGreetingSend→persistReceivedGreetingConfirmedSend | OWN-10/12/16；REUSE 页面/写入共性，KEEP verified ID、唯一发送确认、持久化、计数；F/G |
| 19 返回招呼列表 | R.submitGreetingDetailReturn→S.submitGreetingChatReturn/submitPageReturn→Nav→G.completeDetailInspection/原返回核验 | OWN-10/23；REUSE 返回执行，KEEP 发/不发真实终态、实际列表和原账本；G，URV |
| 20 招呼退至私聊 | G.returnForPriorityCheck/confirmCompletionReturn→R.requestGreetingsReturn/handleGreetingsReturnResult→S.returnFromReceivedGreetingsForPriorityCheck/confirmReceivedGreetingsCompletionReturn | OWN-10/12/16；KEEP 实际列表直接返回 inbox、LIST_SUBMITTED、独立恢复/交接；REUSE Nav；禁止恢复 CARD_SUBMITTED；G |
| 21 附近资料 | NA.attachNavigation→N.attachNavigation/matchesAttachedEntry/ownsChild→S.observeNearbyPage/MomoPageInspector.projectNearbyPage→N.Phase.PROFILE | OWN-04/05/06/07/33；MOVE 中间窗口关联与实际目标确认到权威父/导航链，REUSE 资料投影；G11/B；KEEP G07 null→BACK，禁止再等数量 |
| 22 个人动态 | N.Phase.PROFILE→DYNAMIC_TAB→observeDynamicProgress/sampleTarget→settle→动态终态→WAIT_RETURN | OWN-33；REUSE/MOVE 真正浏览实现为唯一合法共享宿主；D/E，原阈值/抽样/行证据及回执 KEEP |
| 23 附近返回 | N.observe BACK→NA.dispatch→S.submitNearbyReturn→Nav→N.settle/WAIT_RETURN→实际 ListPage | OWN-33/23；REUSE 统一返回；KEEP 原 child 与命令/窗口复核、实际返回后计完成；B/E/G，G11 |
| 24 附近误入恢复 | N.ownsRecoveryWindow/ownsChild→NA.ownsRecoveryWindow→S.observeNearbyPage/submitNearbyReturn→实际列表 | OWN-08/33；KEEP 确认的特例返回区域、真实同次因果；无返回组件只读，不凭 profile 指纹接管视频房；G11/B/G |
| 25 公共动态详情 | W.checkDetailPageLoaded→BR.beginDetailReading/advanceDetailReading→W.dispatchDetailScroll→BR.settleDetailScroll | OWN-11/05；MOVE 正常到页与恢复双样本分离；REUSE 既有普通三指纹；KEEP 新鲜 viewport/进度/回执；G08/G09 |
| 26 图片 | W.checkDetailPageLoaded→S.confirmedImageBrowserIdentity/readImageIndex/readBrowseContent→W.readImagePosition/返回及父详情恢复→BR | OWN-11/23；MOVE 加载与页身份分层，KEEP 真实图片位置/移动/遮挡及返回；G08/G10；未证实独立专属替代指纹，不宽松放行 |
| 27 视频 | W.checkDetailPageLoaded→MomoDynamicDetailFingerprintPolicy/平台 readBrowseContent→W.returnFromDetailPage→BR | OWN-11/23；MOVE 正常恢复分层，KEEP 真实视频结构、动作/实际返回，G08/G10 |
| 28 评论 | W.maybeOpenImageComments/freshOwnedImageComment→BR.beginImageCommentOpen/acceptImageCommentOpen→W.advanceImageCommentVisit→BR.finishImageCommentReading/observeImageCommentClosed | OWN-11；KEEP owned sheet、热度、回执及真实关闭/父返回；REUSE 当前投影，不按部分内容推断结束；G/URV-E |
| 29 丰富度 | S.readBrowseContent/readImageCommentStructure→BR.advanceDetailReading/readScreen/recordAdaptiveReading→W.dispatchDetailScroll | OWN-11/23；REUSE 权威同次投影；KEEP 部分内容仅允许原评分，不证明移动/结束/滑动；G09/G |
| 30 位置恢复 | W.beginDynamicNavigationRecovery/finishLocationReturn→BR.attachCardNavigation/isLocationRecoveryWindow/observeRecoveryPage→W.resumeFeedReturnIfConfirmed | OWN-08/11；KEEP 原卡片归属、位置、实际列表与恢复双样本；REUSE 导航事实；G，URV-E/BLR 保护 |
| 31 动态返回 | W.returnFromDetailPage/dispatchBrowseReturn→统一组件与回执→W.finishDetailReturn/checkFeedListReturned→BR.observeFeedReturn | OWN-11/23；REUSE Nav/统一通道；KEEP 原页未离开时访问仍在、真实列表/原位置，不提前清除评论或完成；G/URV-E |
| 32 弹窗 | S.inspectPopup/inspectExternalPopup→MomoPopupInspector/MomoPopupCandidatePolicy→W.handleMomoPopup/AccountBrowsePopupExecutor→原恢复/父任务 | OWN-23/08；KEEP 安全遮挡、明确目标、用户接管；REUSE 现有 popup 事实；G，未证明全部弹窗检查重复 |
| 33 导航 | InputOriginClassifier.noteActivityTransition→AppCompositionRoot 转发→对应父 owner；S.submitPageReturn/Nav.returnTarget→GC→业务目的地确认 | OWN-04/07/23/33；MOVE G11 最终归属，REUSE 同一导航；KEEP 因果、窗口、实际终态与真实目标，禁止全局 BACK；B/G |
| 34 节点复核 | S.inspectGesturePageReadiness→MomoGesturePageReadinessInspector.inspect→GC dispatchPreparedExecution 与 U.permitsBound→当前 owner | OWN-05/07/23；REUSE 同次权威事实，KEEP 最终执行前新鲜节点/当前窗口/合法区域；不是删除临近派发复核；B/F/G |
| 35 恢复 | RunSessionCoordinator.reconcileUnclassifiedPage→UnifiedRecoveryTransactionManager.dispatch→RecoveryCheckpointVerificationCoordinator.observe→现有业务恢复 owner | OWN-04/08；KEEP 双样本、检查点、退避、代次、唤醒；MOVE 仅正常进入不得错误套用恢复；F/G |
| 36 手势 | TaskCoordinator.isCurrent / U.permitsBound→GC.execute/dispatchPreparedExecution→settleFromPlatform/GestureTerminalReceipt→原业务 settle | OWN-06/07 与既有手势 owner；KEEP 唯一物理通道、授权、串行、实时范围、取消/超时、一次终态；不得以收敛削弱；全阶段 |

验证落点（复用，不新造入口）：B01 PrivateMessagesGoldenClosureTest、B02 ReceivedGreetingsGoldenClosureTest、B03 BrowseGoldenClosureTest；app MomoIdentityProfileRecoveryTest、MomoPageObservationProtectionTest、MomoReceivedGreetingsProtectionTest、MomoPrivateFollowUpRecoveryTest、MomoBrowsePageEvidenceProtectionTest；business AiReplyObservationRuntimeProtectionTest、BusinessRecoveryAdmissionProtectionTest、BusinessRecoveryProtectionTest；GestureRuntimeProtectionTest；tools/architecture/test_entry_authorization.py、test_responsibility_ownership.py、test_lifecycle_recovery.py、verify_boundaries.py。A 仅静态路径、故障证据和既有测试入口映射，未运行 Gradle/CI/真机。后续 B 优先落实 G11 和共同资料投影；C/D/E 共享执行、F/G 治理剩余门禁、H 验证实际唯一性。未证明可删除的判断保留，后续若有独立证据再裁决。没有生产状态或职责变更，不修改职责表或核销索引。

每阶段完成后更新同一表，记录真实文件/方法、裁决、验证状态、下一阶段，不反复重审已核验项。中断从最后未完成处续接，先核实 HEAD 和工作区，不重复提交。允许继续无依赖工作，任何 BLOCKED 项不得伪标完成；若用户授权或安全规范冲突，不擅改规范。
最终交付：基线和最终 SHA、实际修改/新增文件和原因、ST-G01…11 每项修复路径及证据、36 对象裁决覆盖、唯一实现调用图和旧入口无引用证据、KEEP 的安全门禁清单、测试/退化/构建/CI/真机逐项结果及未验证、已知风险、治理记录。核销以真实证据为准，不以施工表打勾代替。独立阶段原子提交并在 H 综合验收；提交后从 PP-DEV 实际 HEAD 重新读取变更文件，核对完整 UTF-8 和 diff、无意外变更。若 CI 在提交后才运行，报告实际状态，不声称通过。


### 6.2 STG-B1 实施检查点（基线 `f5de6873181e07a04e030e7afbfbff26cf3e40a3`）
- `MomoPageInspector.projectPersonalProfile` 为唯一资料结构投影；附近入口和私聊/招呼的已采集树共用，根/容器/标签栏与资料专属背景或返回工具栏形成结构证据。动态数解析保持原语义；标签无数字或缺失可产生 count=null，实际目标仍须实时定位。原动态列表投影、抽样、滑动、返回与手势/租约规则未改。
- `MomoSocialAdapter.hasCurrentPersonalProfileStructure/isIdentityProfileActionWindow` 用共享证据替代 Activity 或 ID parser 自证。两条采集流程在使用 ID 解析结果前确认共享资料结构；最终派发、源页排斥、当前窗口/租约和回执不变。统一入口已有同次 profile 投影时直接消费，不再另取树。ID 执行流程合并仍归 C。
- `MomoBrowsePageEvidenceProtectionTest` 原附近投影夹具补真实资料层级（原断言保留）；新增三布局、裸“动态”、无标题、背景隐藏备用结构、缺根/缺证据/错 pager、截断及动态已选的正负样本。未增加测试文件。基线 CI [47629829285](https://github.com/ttiaogou/FRDM/actions/runs/47629829285) SUCCESS；当前阶段完整 CI、Gradle/真机待验，本地环境无仓库网络/Android Gradle。
- **B2/G11 尚未修复**：除 InputOriginClassifier 首 ticket 被 dialog.h 锁定、NearbyBrowseRuntime.matchesAttachedEntry 拒绝真实窗口外，进一步证实 `core/runtime/TargetAppReadiness.kt` 的 evaluate 在 NEARBY_BROWSE 下对空 Activity 一律 STARTING，`isReadyForWindow` 也要求非空 Activity；现有 exact-command 子窗口例外仅 AI_REPLY。故仅修 ticket 或扩大结构指纹均不足以解决实测空 Activity。B2 必须在原导航因果、页面所有权、授权链内补证，若不能取得真实 Activity，须论证原命令绑定证据可等效保护（不得把结构猜成 Activity、不得凭同包放行、不得放宽全局门禁）；复核 FreedomAccessibilityService 的 WINDOW_STATE_CHANGED 关联及真实窗口观测、外部触摸/代次、现有 dialog.h 安全路径。没有完成前不得声称返回故障修复或开始下一完整阶段；G07 RETAIN。B1 是独立提交点，不代表 B 完成。

### 6.3 STG-B2 实施检查点（基线 `b7a4644595c7b71e19b704b39845670a011eb3cb`）

- B1 基线 CI [47631237404](https://github.com/ttiaogou/FRDM/actions/runs/47631237404) SUCCESS。原 ZIP seq317 点击 COMPLETED；328–331 dialog.h/792 被当导航目标但非 Activity；333/338/341 NULL 包名 WINDOWS_CHANGED/791 被正常过滤；340–344 目标应用窗口791内容更新；349–352 真实资料页归属拒绝。保留原 callback 过滤，不接纳 NULL/foreign 事件为业务页。
- InputOriginClassifier 原有有界 dispatch ticket 扩展中间窗口标识、同代次目标包内容事件窗口候选及歧义否决；只有原唯一已完成点击、源命令/源窗口/原 run/同一代次/时限/无外部触摸且无竞争动作，才能消费一次确切目的地观察。服务仅在附近模式使用已支持 dialog.h 特例，正常 AI/公共动态归属语义不变。候选不是 Activity，不改变 Activity tracker 证据。真实页面归属由 NearbyBrowseRuntime.observe 在新鲜 Profile 正向结构后消费原票据并由原 owner 更新；ownsChild 保持只读。经现有 RunSessionCoordinator.requestHeldPageObservation 唤醒原路由观察；当前窗口/租约/实际目的地依然是独立事实。
- MomoSocialAdapter.inspectGesturePageReadiness 仅在当前已归属 profile/dynamic 子页且同一个 pending command 匹配时复用既有 transactionChildWindowConfirmed；TargetAppReadinessController.evaluate 对附近模式接受该精确命令能力（不是 Activity 伪造或普通 READY）。普通空 Activity、错任务、错误窗、遮挡、未确认页面继续拒绝；isReadyForWindow 不接受空 Activity 快照作可复用授权，原 dispatcher/最终租约与返回组件新鲜验证不变。未知 count 原规则直接 BACK；实际列表确认才完成。
- 原 B03 golden 追加真实故障形态回放（中间票据、错误收据、route 未 READY、确认后 null count BACK、异窗/代次拒绝及实际列表）；原输入归属与 READY 测试入口追加独立正负场景。无新增/删除测试文件，无放宽原断言。新 CI 架构/Gradle/构建待验，未完成真机或代表性退化注入。设备安装 SHA 未知，不能宣称实机解决。
- 限制：仅在同一原导航代次及原有短期票据内补证；多候选、超时、不同代次且缺独立 Activity 因果、用户触摸、缺实际资料页结构均保持受控只读，不能放宽窗口检查。G11 保留 VERIFY_PENDING；C 待施工，先检查本阶段 CI 并修复真实失败。

### 6.4 STG-C 实施检查点（基线 `99f94985f9f5b773bb96fd6ead60462d5287a255`）

- B2 CI [47634370840](https://github.com/ttiaogou/FRDM/actions/runs/47634370840) SUCCESS，G11 仍需真机。C 由现有 MomoSocialAdapter.advanceIdentityProfileCapture 单一执行体负责新鲜树、真实资料结构与源页排斥、ProfileCapture.readVerifiedProfile 唯一解析决策、局部 viewport、单次实际滑动预算、预留、原 executeIdentityProfileScroll 与回执。两套旧 dispatch 方法及平行读取体已移除；共同退役超时请求保留 UNKNOWN、不重放。
- 原两个入口只提供已有扫描预算、身份实例/运行及阶段守卫、招呼筛选证据观察和父阶段回调；返回结果为 Waiting、SourcePage 或 Finished(readout)。原资料页未确认时保持只读；招呼保留既有缺失快照/截断局部退出规则，私聊保留待新鲜证据；共同 viewport 不可用仍按既有超时，显式歧义不降级为缺失。最终身份解析/归档、原目标返回证明与缓存处理仍分别归原 owner，返回经既有共享 submitVerifiedProfileBackNavigation。无新状态中心，无附近 ID 调用，无 D/E 动态接入提前实施。
- 现有 MomoIdentityProfileRecoveryTest 补两个访问实例的真实节点解析、不可见 ID、上滑后新鲜 ID、缺失/歧义、禁止二次滑动与隔离；保留原有回执和原返回验证测试。三个现有架构检测仅迁移重复方法体定位到共同实现，并加强两个真实调用者、单一实现、原守卫、预留先于执行及原返回保护；不删除检测、原语义断言不放宽。代码静态检查与提交后文件核验，CI/设备/集中退化待验；后续 D。
- 安全边界：节点扫描和上滑前仍验证当前窗/实际资料结构，最终命令及租约门禁未改；初始多候选仍沿现有一次安全搜索判定，最终冲突不发布已验证 ID。不同业务的历史退出条件保留，未声明所有资料页执行（含 D/E）已经完成共享。

### 6.5 STG-D 实施检查点（基线 `58ad702cc4bc49f015b2335d675588c1a2cff352`）

- C CI [47636204638](https://github.com/ttiaogou/FRDM/actions/runs/47636204638) SUCCESS（架构、动作/黄金闭环、Freedom/OCR debug APK）；CodeQL/发布跳过。D 在现有 business/features/nearbybrowse/NearbyBrowseRuntime.kt 中提取 PersonalDynamicVisit，作为原个人动态子流程的唯一实现，不新增文件、模块、调度器、授权、平台识别或手势通道。原附近父事务已实际切流；只持有 LIST/SELECT/VISIT/VERIFY_LIST、选择与导航归属、唯一 pending、run/窗口、列表结果与业务诊断。子流程唯一持有 PROFILE/DYNAMIC/WAIT_RETURN/VERIFY_DYNAMIC、动态目标、去重行、实际滑动证据、无进展、返回源及过渡等待，每次访问新实例。
- 原 sampleTarget/observeDynamicProgress 原样迁移（6–10 全部；11–30 抽 10–min(20,count)；31+ 抽 20–min(50,count)；原随机源；实际三次无进展探测）。count null/0–5 直接 BACK，>5 才进入动态；loading/incomplete、互关/已加载全部、抽样完成、滚动终点优先级、12 秒原有等待、未知回执不重放、动作动态证据及 matches 原语义保留。子流程从新鲜已归属的 observation 生成原 NearbyAction，并在父事务匹配/退休精确 pending 后消费回执；不持有独立 pending 或租约；父事务实际列表确认才记原闭环。异常误入的归属和返回组件仍由附近父事务确定，子流程只复用既有返回等待与回执状态。
- 原 NearbyBrowseModeRuntimeAdapter/平台手势/统一返回/资料及动态指纹未改。D 的共用契约是 PersonalDynamicVisit 的 Step、advanceOwned、settleOwned、interruptOwned、observeOwnedSurface、resetScrollProof；调用方提供原命令 ID、当前访问的 run/时钟/随机源，且负责当前访问身份、授权、准确 pending、实际回归目标，不可将 Step.Dispatch 当授权。E 负责 AI 两来源接入当前实际平台执行与统一返回，禁止复制平台动作路径或启动整个附近模式；此阶段仅附近调用，不声称三源已接通。
- 原 B03 BrowseGoldenClosureTest 不删改既有断言，新用例直接调用同一生产执行体，覆盖无附近列表入口、6 条抽样、未知数量跳过、两访问状态隔离、错误 run/非终态回执拒绝、返回等待不重放到不同来源、新访问重置。原 B03 全套阈值/采样、进度、误入、导航归属、触摸和返回闭环继续执行。静态核对原算法正文未变、唯一实现、提交后差异；本次 CI、集中退化/真机待验，NB-DEVICE-001 保持 VERIFY_PENDING。下一步 E，先核验 D CI。

### 6.6 STG-E1 平台动作共用接线（基线 `ceb8ce8c447e1cc2a57fd97d178bb32d6d17c5fb`）

- D CI [47637971835](https://github.com/ttiaogou/FRDM/actions/runs/47637971835) SUCCESS。原 NearbyBrowseModeRuntimeAdapter.dispatch 内的手势构造、实际调用及终态回执迁移到既有 MomoSocialAdapter.submitPersonalVisitAction；原附近模式实际切流，AppCompositionRoot 原注入位置接线。保持原 USER_TAP/NAVIGATION_ENTRY、DYNAMIC_TAB/NAVIGATION_TAB、VerticalSwipe 的参数/设置、统一 submitNearbyReturn→submitPageReturn、最终当前窗口/目标/原命令的检查及父 settle。原附近 adapter 仍持有 run/lease/唯一 pending/触摸取消、观察与列表结果，不另建执行器或状态中心。
- E2 尚未完成：两个 AI 入口原来读 ID 即进入返回；必须接入独立 PersonalDynamicVisit、同一访问原窗口/租约和精确 pending 命令、实际个人动态页面路由及返回原招呼列表/原聊天证明。普通 AI 模式不能泛化为个人动态写权；必须消费当前动作且保留 overlay、旧回执隔离和原 profile-return 重检。不得改变现有 dialog.h 特例或把缺失/冲突 ID 宣称已验证。E1 不声称三个业务已经接入。
- 本次未改指纹、手势算法/参数、业务阈值、既有测试或安全断言；原 B03 与架构检查继续保护附近行为。当前 CI/设备待验，下一步 E2。

### 6.7 STG-E2 三来源执行接线（基线 `a2fab2c5ab1c44b85cc252de8f9d2b6b08c7fd77`）

- E1 CI [47639128752](https://github.com/ttiaogou/FRDM/actions/runs/47639128752) SUCCESS。C 的共同 ID 读取在新鲜已确认资料页的终态读取中捕获原 task lease 与窗口，在原 ProfileCapture 中建立独立 PersonalDynamicVisit 访问及唯一待执行命令。直接招呼、私聊和招呼详情补采分别沿原 owner 接入，不改变原 ID 解析、过滤、归档、冲突与缓存裁决。附近从原父任务接入，无 ID parser 或 ID 上滑调用。
- 两 AI 调用方原返回入口在 ID 完成后委托 advanceAiPersonalVisit，使用 D 原唯一算法、E1 原 submitPersonalVisitAction。仅精确当前 pending command、原 lease、真实资料/动态源、同窗口结构、无当前触摸且通过原 READY/overlay/最终手势门禁可写；普通 AI 动态页不授予通用能力。现有 route 消费已归属动态页，原聊天/列表回归观察确认实际目的地，receipt 不代表返回/身份/回复完成。原独立 profile dialog 检查及非终态身份返回路径保留；浏览期出现遮挡仍受控等待。
- 共同 PersonalDynamicVisit 支持实际同一原窗口内、已完成动态返回后正向观察到未选动态的资料页时的一次后续 profile BACK；不重复浏览，不以 UNKNOWN 或异窗证明前进。仍用原返回组件定位与原父确认。两 AI 的 BACK 复用原 source/popup 检查、重试门槛，动态返回使用同一共享动态投影而非 ID 自证。
- 现有 B01/B02 支撑文件追加访问实例/精确命令/旧租约/重置/未知数量测试；B03 追加中间资料页实际后续退出及 UNKNOWN/异窗拒绝，原断言保留。当前 CI/退化及真机待验，不能核销。限制：新动态窗口缺原归属证据不允许接管；已知数量>5但动态标签不可安全点击时仍按共享 Blocked 只读重检，尚未证明 ID 上滑后标签需要额外局部搜索的实际结构/安全滚动方向；不得虚构节点或扩大写权。E2 是否可正式阶段验收需结合 CI、真机及该缺口裁决；不宣称三来源真机闭环已通过。

## 7. Codex 工作入口（直接使用）

在 ttiaogou/FRDM 的 PP-DEV 分支执行 docs/tasks/active/FRDM-STG-subtransaction-governance.md。先按 AGENTS.md 确认 repo/branch/HEAD/干净工作区、必读规范和现有治理记录；严格按 STG-A 至 H 连续施工，所有第一批及补充审计项 ST-G01 至 G11 及 36 个功能对象必须明确处置。优先复用现有权威宿主与调用链；三资料页、ID 采集、个人动态浏览必须真实共享，不创建平行代码。正常准入与恢复安全分离，保持现有动作授权、身份、手势、真实结果、去重与计数安全；不得修改无关算法、配置、规范、测试断言。不得停在分析/方案或单一阶段，不需逐阶段确认；只有实际安全/授权冲突才记录阻塞，继续独立阶段。按文档原地维护检查点，完成统一 diff、架构门禁、黄金闭环、退化验证、APK 构建和独立阶段原子提交，报告真实 CI 与真机状态。不要自动关闭未验证项。不要修改其他分支或其他专项文档。
