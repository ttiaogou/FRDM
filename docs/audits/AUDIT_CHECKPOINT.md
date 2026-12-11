# Main 检查点

## 严格物理剥离通过后的97处终裁与装配闭环（候选）

- 固定专项2484ab124ab3aed8b52eeb95555086aa7d567245、普通CI48862034114 completed/success（CodeQL skipped）；独立47aef94ebd8196c2bd982bf8363635fc21a232d1、CI48862042312、job150255282691 completed/success。实际完整树49项/删除树48项Python、7个专属测试退役映射、保留Gradle、真实编译边界、merged manifest、双APK及DEX、worktree清理均通过；日志OBS_T14_MODULE_REMOVAL_PASS与OBS_T14_SPECIALIZED_BRIDGES_REMOVAL_PASS。证据artifact16564300685 SHA256 67590412d3378755227170e473720f4c78552f605fad20fbcd614dff1edb9590（CI元数据）。97行/23文件系删除树固定关键词命中，不是97个缺陷或全仓代码计数。
- 固定97行的文件/行号映射（删除树而非正式树）：AccessibilityTypes361、FreedomAccessibilityService38（2，唯一平台事实接线）；AiModelSystem26/28/35/121/122/150/153/154、AiModels207/275/282（11，真实AI请求/结果/可空报告）；ConversationData130/132/139/150、ConversationModels328（5，提交事实/可空报告）；RuntimeTypes99/101/205/319/327、PublicRuntimeImpl24/143/211/264/288（10，根叶关联、事实接口、唯一可选接线）；TextInput73、MessageVisualOcr113（2，调用报告身份）；NearbyBrowseBusiness120/122/124、PrivateMessagesBusiness430、ReceivedGreetingsBusiness302/387（6，实际业务事实）；ConversationTransaction243/255/339、DynamicReadingTransaction128/165/200/302/378、DynamicText81、PersonalDynamicTransaction154、MessageTransaction86/92/282/293/357/374/377/378/640/646/743/778/802/807/808、Navigation193/293/302/308/360/363/367、ProfileTransaction268/282/291/349/361（37，实际子事务事实、请求关联和源报告）；OcrPerformanceDiagnostics4、OcrPluginService32/99/100/469/473/477、OcrManager19/93/109/136/198/333/357/499/504/665/1250/1252/1272/1276/1293/1296/1461（24，v1性能extras、本地日志、宿主可空事实/关联及解析）。2+11+5+10+2+6+37+24=97。
- 分类终裁：实际源事实调用及其可选接口保留在各自责任源，删除模块不要求源权威状态/故障判定改写；单一宿主接线可删除且已由T14验证。报告专用DTO、根叶诊断scope、哈希/映射不是业务必需，只有观察者存在时才消费，明确记为可选源端合同而非“全部物理消失”。v1性能extras和Android本地原生故障日志保持兼容/局部诊断，不能冒称无历史插件兼容风险。专属故障包装/采集槽、跨APK pipe/wire/Relay/Channel已实际退出；97命中仍存在，不宣称零残留，也不把关键词扫描当全量符号证明。
- 新实际缺口：FreedomApplication原OCR和runtime/accessibility仅在有实际Observation时安装，但AI/ConversationData/TextInput/MessageTransaction仍无条件传非空回调，回调中重复forProcess；若观察实例创建失败，旧报告仍计算摘要/DTO/范围，且可能在源责任锁中反复尝试初始化文件/线程。现原进程宿主同一可空observationOwner引用复用原Observation.forProcess，AI/数据/输入/消息/OCR仅存在真实实例时接线；runtime/accessibility、浮窗、Activity使用同一引用。初始化失败本进程不再反复初始化、不建立半接入会话，下一进程按原工厂启动；不新增第二观测实例、队列、恢复机制、业务前置条件或权威状态，不改变原正常报告字段/真实结果。此为实际决定：失败后不在当前进程各业务回调/Activity中重试（原没有统一完整重新装配闭环）。原唯一架构门禁与原负向用例加强真实可选接线、Activity不得绕开宿主、回调无重复工厂，T14精确锚点同步，原测试未删除；CI_PENDING，重新执行正式CI及严格删除反证。
- 十一项自检：1根因是空消费者装配失真/重复查找，原位关闭；2宿主只组装，事实仍属源、存储/统计仍属观测；3初始化局部失败不阻断业务；4无新增业务前置；5依赖方向保持；6仅实际引用在原进程宿主复用，业务状态/存储仍原权威；7只隔离原观测初始化异常，不加重试/降级，不吞业务错误；8源码装配与探针已同步，CI和整合未闭环；9复用原唯一工厂和测试、退役报告时重复初始化；10无预留层/分支；11仅实际有无消费者分支。已核验原同步耦合子项的最小有界接纳非wait-free，仍有短同步接纳及源事实构造，不宣称所有锁/开销为零；真机、真实Binder/native及整合未验，MAIN-OBS-001开放。

## 全仓物理剥离反证｜模块删除通过；133处候选残留语义治理进行中

- 固定授权ttiaogou/FRDM、obs/semantic-isolation-20261211、3252340ddfb3b32f277179c41fe789b29a584834，Main 42a6b3c7。实读AGENTS、00/02/10/11/12/13/14/15及治理/业务保护规则，MAIN-OBS-001仍开放。原正式CI48845128453 success；独立验证分支obs/retirement-probe-20261211固定a60e625b14ae6c283d501a524e0779e09bc12995，CI48845297034、job150195909002 success，实际完整树49项Python、删除树48项、登记Gradle结果、双APK构建、实际编译器四项拒绝及恢复、merged manifest、两APK DEX检查、临时worktree清理均成功。原日志有OBS_T14_MODULE_REMOVAL_PASS；证据artifact16556181314 SHA256 e1b0538c360bfd3a2b9c9c381cb7e1a102a8024e56d2065ba92d319818404379（CI元数据）。仅证明模块/宿主/导出UI资源可删除，不证明所有源端观测专属处理零残留；正式测试未删。
- 固定日志完整重新读取133个命中/30文件。按文件可恢复分组（每个文件的固定行号见job日志）：accessibility/api/AccessibilityTypes.kt 3、service/FreedomAccessibilityService.kt 1；ai/api/AiModelSystem.kt 7、AiModels.kt 3；conversation/api/ConversationData.kt 4、ConversationModels.kt 1；runtime/api/RuntimeTypes.kt 5、control/PublicRuntimeImpl.kt 5；input/api/TextInput.kt 1、message/momo/MessageVisualOcr.kt 1；business/nearby-browse/main/NearbyBrowseBusiness.kt 3、private-messages/main/PrivateMessagesBusiness.kt 1、received-greetings/main/ReceivedGreetingsBusiness.kt 2；transactions/conversation/ConversationTransaction.kt 3、dynamic/DynamicReadingTransaction.kt 5、dynamic/DynamicText.kt 1、dynamic/PersonalDynamicTransaction.kt 1、message/MessageTransaction.kt 15、navigation/Navigation.kt 7、profile/ProfileTransaction.kt 5；OCR 10文件59处（OcrPerformanceDiagnostics 1、OcrPluginContract 2、OcrPluginDiagnosticWire 1、OcrPluginService 8、OcrModelManager 1、OcrEngineHolder 1、OcrPluginDiagnosticRelay 6、ORTSessionManager 1、OcrManager 27、OcrPluginDiagnosticChannel 11）。命中是候选而非缺陷数，原133位置不因本轮改动行号漂移重复计算。
- 本轮实读并裁决AI、会话数据、运行层6个命中文件中的25处（AI10+数据5+运行10）：AiRequest/AiFact独立原请求、持久任务及scope保留现有最小事实传递，AiResult真实元数据返回、privacy/协议/重试控制不改；DataFactKind真实提交/失败事实、原存储任务/dispatch哈希业务消费保留；RuntimeTypes根叶授权及factIssuer真实原身份保留，RuntimeFact和报告出口依赖可选宿主接线，保留原报告合同、安全及原故障证据，不能把事实接口本身算成已退役。实际缺陷为AiModelSystem与ConversationData默认空回调仍计算摘要、构造事件、AI HTTP阶段仍生成字段。原位改可空既有回调，AI仅有消费者时生成摘要/ATTEMPT wireDigest/字段映射和诊断时间，AiTransport原observe可空直接贯穿AiHttp，仅有消费者时生成阶段字段；数据仅有消费者时计算报告摘要/构造DataFact；运行报告在既有lock内无sink直接退出，不进行issuer/关联/等待摘要；原格式校验仍在lock外，不宣称完全无锁或全部源无开销。未新增层、状态、线程、队列、业务门禁或补偿。原测试AiModelSystemTest两处、ConversationDataTest一处、RuntimeAuthorizationTest一处追加无sink生成/真实HTTP取消及释放、真实存储提交/重启/失败、原父子结果场景，保留原断言/登记；ce82e717 CI48848496201 completed/success，架构、全登记回归、真实编译边界、两APK构建及配对发布均通过（CodeQL skipped），Gradle报告artifact16556918015 SHA256 07ba48e78e77f59e0212b66b38bf072a58a43c0bb38d15f7cab1627947d82d1c（CI元数据）；25处当前源码及自动化范围核销，不宣称最终物理零残留。
- 本轮基线ce82e7172cadc427fe4b4721b7b3183d397db59a、Main 42a6b3c7；实读AGENTS、00/01/02/03/04/09/10/11/12/13/14/15、治理与保护规范、原责任表/台账/检查点/核销索引；复读CI48845297034原日志逐文件行号。更正旧人工分组误差：OCR 10文件59处（API4、插件17、宿主38），主业务3文件6处、公共事务7文件37处合43处，输入1、消息OCR1，总133/30不变。剩余不按新行号重复计数。
- 无障碍4处原命中：AccessibilityAccess.installDiagnosticSink及Service.installDiagnosticSink两处为真实宿主可选事实接线。缺sink仍由Service提前构造连接/配置/断开/查询拒绝与partial事实，captureRejected仍提前构造对象。候选原位替换AccessibilityDiagnostics.emit原单一内部出口为同步按需构造lambda，消费sink存在才构造原事实；Service四类原调用及captureRejected直接复用，普通report的scope快照和配置统计读取也仅在真实消费时进行；断开前统计快照仍保留原时序，不改变dispatcher关闭或连接代次，事件分发统计真实状态不动。FreedomApplication.onCreate在所有原业务注册/手势连接接线完成后的最后观测初始化失败时直接结束观测接线，退役原两个永久空消费者（原闭包捕获null本来也永久丢弃，正常初始化行为不变；其他owner原按次获取行为暂不扩大）。原AccessibilityDiagnosticsTest缺失/异常sink测试追加构造次数0/1/2反证，原65+65次真实事实与截图拒绝信息全保留；B05原反射captureRejected签名不改。4b18ef1 CI48850528235 completed/success；两个installDiagnosticSink位置为已裁决的最小接线而非删除其事实功能。
- 原readFaultNodes/readFaultScreenshot两个包装：当前平台读取的实际安全证明仍必须归无障碍（当前授权配置目标、原一次共享查询、sameCaptureScope复核、STALE部分树及作用域失效图片释放；历史页仅通过实际完整window/status/前后revision证明，绝不用于准入）。原readFaultScreenshot提前做触发到采集时长换算属于观测专属加工；候选AccessibilityFaultScreenshot及ObservationFaultScene的旧captureDelayMillis统一替换为实际captureStartedAtNanos原始事实，平台在原请求前及目标选中回调记录时刻，宿主原薄接线传递，Observation.captureScene原唯一归档位置根据原request.occurredAtNanos计算相同毫秒/非负结果，缺实际时刻沿用原观测侧startedAt；未增加查询、计时器、独立状态或字段副本。原readFaultNodes真实采集时间/范围及安全复核无需迁移；readFaultScreenshot的完整平台证明和原始结果合同保留为当前最小调用桥，不称其业务必需或已经物理删除。独立删除探针必须继续列明该专属桥（包括其故障槽和测试）是否可彻底退役，不能以保留安全逻辑为零残留；本轮已完成职责与时间加工裁决，剩余严格物理退役边界仍纳入最终反证。原RuntimePageObservationTest验证真实采集时间在触发与返回之间且原一次读取/历史页/失败字段不变；原ObservationTest三处夹具从固定延迟换成同一原始发生时间+实际纳秒偏移，原导出4ms断言及全部历史证据断言不改；CI_PENDING。
- 本轮逐条阅读原业务/事务43处及输入/消息OCR2处：28个reportPageFact是直接责任源实际发生条件，Nearby 3（未派发/关闭未确认/仍存在）、Private 1（原scroll结束及实际defer）、Greetings 2（无进展/真实容量）、Conversation 3（所选行不可执行/进入无进展/真实异常）、DynamicReading 5（入口/阅读/评论无进展、原准备失败回调、未确认）、PersonalDynamic 1（原进入无进展）、Message 3（回执未确认/异常/原14种终态另页事实）、Navigation 5（匹配未确认/回执超时/返回无进展/树/控件不足）、Profile 5（头像/进入/视口/身份/执行异常）；28处保留真实声明作为必要报告调用点，不复制业务结构判断至观测、不把报告返回值控制执行。MessageTransaction九处（5 MessageFact+4 scope）为原有sink声明、真实帧/终态构造和身份字段，原90eee962已证无消息消费者不构造报告/摘要，原B01等价回归已通过；TextInput一处scope在三回调均空时直接enter，不构造诊断身份，原实际InputResult字段及业务安全保留。以上38处已有明确最小事实/按需加工裁决，不等于删除时这些代码全部物理消失；最终探针须区分必要接线与专属残余。
- 本轮固定4b18ef1aa1b5a8ab555ad54dd1f9141533e1effc、Main 42a6b3c7；实读AGENTS、00/02/03/04/07/10/11/12/13/14/15及治理与业务保护规范、治理四件套；上一轮CI48850528235通过。原7处等待/请求scope：Navigation、MessageTransaction各两次reportWaitFact真实等待起止为源事实，原独立导航waitId/AI请求ID、导航8000ms期限、取消/未知/真实回执及异常状态不变。原位替换PublicRuntime.reportWaitFact原直接waitId/reason/outcome为waitId与result两个同步事实supplier（result Pair为原两值的临时参数，不新增状态/接口层、队列或兼容重载）；PublicRuntimeImpl既有sink安装前运行条件不变，既有引用加volatile，缺sink直接返回而非进入原运行锁/正则/身份/终态计算，报告供应函数在原锁外求值，异常仅影响该报告；原issuer校验、当前证据关联、历史原身份及摘要仍在原锁内，报告结果不控制业务。reportPageFact同样缺sink先退出。Navigation原无条件映射等待结果改为保留真实返回的GestureStatus与实际异常终态原因，由现有等待报告消费时转换；原等待与finally、超时故障声明、回执释放及真实业务结果不改。MessageTransaction同样在原finally仅按需映射真实AiResult，实际生成/保存/发送流程不变。
- 请求身份：原MessageTransaction.generationRequest、DynamicText、MessageVisualOcr三处将已取得原ChildAuthorization的diagnosticWaitScope从提前求值改为原身份supplier；直接替换AiRequest.diagnosticScope和OcrRecognition.recognize现有可空参数类型，不新增其他载体或兼容入口，原请求ID/独立taskId、页面与原授权不可变身份保留。AiModelSystem有真实sink时在原一次生成报告上下文中求值一次，配置失败也仅由原报告求值；OcrManager.recognize有真实sink才解析scope一次，原origin安全校验、OCR实际期限、协议、资源释放、真实返回不改，supplier失败不阻断实际请求且不借用新owner。OCR其他correlationId/序列、safeOrigin、跨APK加工和双载体仍待第59处范围裁决，不宣称其零开销。
- 验证候选：原RuntimeAuthorizationTest真实有sink等待成对报告计数2、无sink父子授权测试waitId/result读取均0且真实父结果继续完成；GreetingListTest原被动代理夹具适配现有supplier并同步消费，原始8个字段、waitId一致/8000ms/结果/RELEASE顺序全部断言保持；AiModelSystemTest有报告scope读取1、同一request无sink生成不再读取、原返回和payload相同；MessageTransactionTest原scope关联断言改为调用原supplier；原B05真实AI报告夹具同步适配，原全部报告内容及阻塞反证不改；原平台及观测测试如上。无新增用例/文件、无正式测试登记删除；无本地Android/真实Binder/设备测试；CI_PENDING，具体编译/架构及回归结果以实际CI为准。
- 九项自检（本轮候选）：①直接治理提前计算及无消费者报告锁；②平台证明/释放留源，延迟计算归观测，真实等待结果留责任源；③不增加业务准入；④原依赖方向及真实API边界不变，只替换原报告参数；⑤原业务、等待、状态/存储/资源权威不转移；⑥原2处包装+7处等待/身份完成当前源码裁决及必要施工，CI/物理退役仍待验；⑦复用原reportWaitFact、原请求identity和既有观测captureScene，原直接scope/提前延迟加工退役；⑧无新增层、接口重载、状态、配置、线程、队列；⑨supplier仅为既有可选报告，不是业务前置条件，不新增补偿；原安全校验及失败/取消传播保留。
- 恢复点：原133处累计74处有当前源码裁决（上一轮65处、此轮9处；不等于已物理删除/最终核销）。剩余OCR双APK 10文件59处完整语义裁决（宿主38、插件17、共享API4），重点判断OCR诊断专属桥及插件性能加工的最小物理退役边界；本轮两处平台故障包装虽已裁决源安全/观测时间归属，但必须在最终删除反证验证严格专属桥退役条件。正式CI待验；之后仍须同步独立探针、实际删除及双APK、全仓反向残留清零、九项综合自检、并行专项整合及真实设备NOT_RUN。MAIN-OBS-001开放，Main/PP-DEV不操作。

- 本轮固定832284a8a148ef49024fe1b0d34d9fae6fdf1dbd，CI48856135648 success（原94a33282 CI48853404551仅GreetingListTest Kotlin解构注解编译失败，832284a8仅修测试，原断言保留）。原T14日志OCR 10文件59处重新定位：API4（性能字段映射、两个pipe能力/FD键、wire编码）、插件17（Service8，ModelManager1，EngineHolder1，Relay6，ORTSessionManager1）、宿主38（Manager27、Channel11）。共享API及Relay/Channel/Drain是明确的可选跨APK观测载体，必要原生安全、识别结果quad、请求ID实际取消与代次、平台权限/签名、实际期限及资源释放不可删；旧v1非空结果extras与空结果pipe各有真实消费，原本地日志含原生故障事实，不能机械删或改协议。本轮原处停止无消费者的host/binding诊断字符串及attempt标签构造、管理scan无消费event、来源正则与Pair、生命周期报告DTO/时钟、识别报告起止时钟及部分字符串加工；状态机原真实转移、拒绝与序号保留，host失败返回仍含实际serviceFacts，接入时原字段/次序及pipe/FD不变。原B07生命周期测试追加无消费者真实转移/拒绝、零诊断时钟读取及后续报告序号连续断言；不新增测试文件/登记、无本地Android/Binder/native验证，CI_PENDING。59处形成当前源码语义分类，物理退役仍待实际删除探针，尤其双APK诊断bridge、旧v1协议兼容/本地性能日志及无障碍故障专属槽；不称全仓零残留或MAIN-OBS-001核销。

- 本轮固定2204e1c0c73f6b15d00df6ed4da0b9b561513cb4、CI48858702987 completed/success，前133处源码语义裁决全部完成（非物理清零）。在既有T14删除探针增加第二层候选实际退役：仅detached worktree删除AccessibilityFaultScreenshot/Nodes及readFault*包装、FAULT_EVIDENCE独立树/截图槽及专属目标选择/范围放宽/截图前校验旁路；保留原业务读取、窗口/区域、代次/授权、动作安全、截图前后验证、业务查询deadline与物理排空。OCR删除可选pipe的共享wire、插件Relay、宿主Channel/Drain及两键、FD/reader、原pipe解码和关联；四处插件原地直接Android Log，原识别/签名/AIDL/Parcelable/原生期限、恢复、资源释放、请求ID/代次、quad/旧v1性能extras及本地日志保留。删除树仅移除七项纯专属测试，混合用例保留业务授权、事实、失败、读写边界及extras断言；调整删除树专属检测而不修改正式门禁/测试，新增全生产/测试源严格符号扫描及双APK DEX排除，原完整树架构回归、原删除树登记Gradle、真实编译边界、manifest和双APK要求保持。候选探针CI_PENDING，待真实日志及报告，不宣称已删除成功；v1 extras、本地日志及源事实接口/接线其余残留仍须逐项判定、最终反证与整合，设备NOT_RUN。

## OCR双APK完整调用链｜已核对源码与自动化核销（CI48841919887 PASS；设备NOT_RUN）

- 授权仓库ttiaogou/FRDM、分支obs/semantic-isolation-20261211，固定241efa652e032338c06cc02f89dcee55e51a5d60、Main 42a6b3c7；第二项核销记录CI48839401136 completed/success。实读AGENTS、00/01/11/12/13/14/15及架构治理、业务保护与治理四件套；执行用户九项自检，M10/M11已通过的宿主fromOcr迁移不重复。无本地Android构建。
- 双APK正反链：App FreedomApplication.ocrOwner原唯一可选sink→OcrManager.recognize→OcrPluginHost验证的BoundOcrPlugin/Binder快照及callLease→IOcrPlugin.detect(in imageFd,in OcrOptions)→PluginService.withRequest→decode→engineLock/withEngineRequest→真实模型及EngineHolder/ORT/native deadline、watchdog、cleanup→OcrResult(text/confidence/bounds/quad及首行extras)→原校验、release与业务结果；独立pipe经OcrPluginDiagnosticRelay非阻塞有界Journal、OcrPluginDiagnosticWire→Host OcrPluginDiagnosticChannel/Drain→原request/attempt/correlation/scope绑定→OcrManager可选sink→App薄适配→ObservationRecord.fromOcr→原submit。Relay实际别名消费者PluginService/ModelManager/EngineHolder/ORTSessionManager，原Android Log保留；engineRequest只在原engineLock范围，生命周期管理不借用识别日志；Host签名permission、包/组件、协议v1、代理代次/取消、真实预算、native退出和生命周期资源安全均不改。AIDL三入口、OcrOptions/Result Parcelable布局、双方manifest及Gradle依赖不改（两APK仅共享ocr-plugin-api；不引入observation逆依赖）。
- D12双载体保留：PluginService.performanceExtras在首个非空OcrResult携带20数值+3序列，成功空结果无首行，REQUEST_PERFORMANCE原pipe/本地日志携带该事实；不支持pipe的旧v1插件、pipe忙/开失败/丢帧/迟到时，非空结果extras独立可用；无extras不伪造事件、已知0与UNAVAILABLE不能混淆。真实宿主允许缺诊断能力（evaluateOcrCompatibility），不把观测通道变成识别准入；双载体保持明确来源而非两个业务结果，不以匹配字段机械去重或加等待、缓存、补偿。v1 wire 2048字节原上限及256/192条、丢弃统计保留；超过线长可明确拒绝，不承诺先前宿主2048字符极限组合在单一pipe帧完整传输；真实旧插件、Binder/FD/native与设备证据NOT_RUN。
- D13最小桥：不删除原签名IPC及事实bridge，不将跨进程通道搬到主APK或观测模块导致反向依赖。原pipe仅有sink才开启，原readerInUse、独立150ms收尾、EOF/terminal/dropped、真实请求身份、cancel/lease.close顺序不变。实际根因：没有sink或结果extras时Manager仍解析23字段并构造无消费map，emitFact/emitDiagnostic无sink仍构造事件/解析字符串，管理扫描重复解码接线；无活动journal时Relay仍做request正则匹配及engineRequest关联。此次原位在现有sink缺席时停止pipe能力查询、无消费者/无extras性能加工及事件构造/文本解析；管理扫描复用原emitDiagnostic，删除重复解包。Relay无journal直接不进行镜像关联，无对应journal不设置engineRequest；本地Log照常、原withRequest/withEngineRequest实际block、实际性能测量/旧v1返回字段、非阻塞pipe及资源所有权保持。未新增接口、状态、线程、队列、补偿；未改识别算法、期限、重试、UI、业务结果或协议。只说明已定位加工被消除，不宣称两APK严格零残留；插件原本地日志和可选跨进程载体仍存在，第四项必须列出实际删除接线及专属桥残留，必要协议兼容保留单独明示，不以模块编译通过冒充严格剥离。
- 自动化候选：原B07 OcrHostContractTest.diagnosticWireAndPerformanceFactsAreBoundedAndDoNotInventMissingMetrics原断言完整，追加同一23字段源的extras语义映射与实际Wire.encode→Drain.read/finish→forRequest等价校验，验证0/UNAVAILABLE、原请求/attempt/trace/scope、真实相对时间/持续时长、terminal及dropped=0。此为真实纯Kotlin载体编码/解析组件，模拟extras取值和pipe帧，不是实机Bundle/Binder/空结果调用，不冒称直接测量无sink开销；原host lifecycle/旧协议、pipe无终帧、plugin native watchdog/退出及B07完整导出等回归均保持，CI_PENDING。新增用例/文件0，未改测试登记。
- 九项自检：①根因为无消费者仍加工及重复管理扫描解码，直接切除原位置；②识别/资源/真实测量属OCR，分类/归档属观测；③sink/journal仅决定是否报告，不限制识别/准入；④无新增模块依赖/跨APK编排，原共享协议不改；⑤原状态、绑定、原生安全、结果及存储所有权不转移；⑥已核对正反向实际载体及原释放，CI/设备及物理删除仍待验；⑦复用原emitDiagnostic并退役重复解析、无消费者加工；⑧无预留设计、新载体或配置；⑨保留原安全、错误与异常隔离，未增补偿性判断。D12/D13为有证据的必要保留与源加工退役裁决候选，不在CI前核销。
- 验收固定83f8c92eca10e0c5c58763c7ceb36eca45680a40，CI48841919887 completed/success，架构、全登记回归、双APK构建及配对发布成功，CodeQL skipped；Gradle报告artifact16552673842、SHA256 8c3d6e38533b98419f5eee607bc7a74775e95d879a22464e66cff80cc17fd965（CI元数据）；第三项D12/D13当前源码及自动化范围核销，原九项自检及必要桥保留结论成立，真实旧插件/Binder/FD/native和设备证据NOT_RUN，严格零残留须在第四项验证。MAIN-OBS-001仍开放。

## 生产源专属加工与冗余载体｜源码及自动化范围核销（CI48837978660 PASS；设备 NOT_RUN）

- 固定验收树90eee96267dcb9b3fff3bcbb02bc9c6f395d75ae、授权仓库ttiaogou/FRDM、分支obs/semantic-isolation-20261211、Main 42a6b3c7。实读AGENTS、00/14/15及架构治理/业务保护和治理四件套；继承前轮实读相关规则及固定源码裁决。按用户批准的四个完整技术工作单位与九项自检执行，不按C1—C6分批重做。无本地Android构建，以固定远端真实CI为据。
- 报告链：原9生产文件32个直接报告位置（固定d1b1ec1行号：PrivateMessagesBusiness:430；NearbyBrowseBusiness:120/122/124；ReceivedGreetingsBusiness:302/387；ConversationTransaction:243/255/339；DynamicReadingTransaction:128/165/200/302/378；PersonalDynamicTransaction:154；ProfileTransaction:268/282/291/349/361；Navigation:193/293/310/317/360/363/367；MessageTransaction:635/653/737/772/796）均保留真实源声明；DynamicReading.pageUnconfirmed另4个调用、DynamicText.count六处回调保留原能力缺失/实际超时/平台异常/真实部分拒绝/OCR异常；MessageTransaction最终结果额外页面事实实际14原因而非旧13计数，局部安全拒绝和父消费前结果是不同证据，不机械合并。真实等待、动作状态、故障、原身份与现场发生点不得迁出责任源；纯语义分类、结构编码、取证策略、精确容量、归档属于观测，继承第一项迁移。
- D07：3af0dde实际删除Inbox.rowFailures及INBOX_NO_FULL_ROW拼接，因非null Inbox后的回调值不进入正式admissionRejection，正常遍历无该消费者。保留workspace真实拒绝、行结构、匿名覆盖、徽标、已读边界及遍历；原B01 admissionRejectionExplainsActualStructureWithoutRelaxingRules保护真实拒绝及三类结构/不可行动/未读边界，CI48835234543通过。D07源码及自动化核销。
- D08：实际rootTaskId、factIssuer、原根叶、独立持久任务摘要和generation有不同事实/关联职责；RuntimeTypes→TextInput/AiRequest/AiFact/OcrManager/MessageFact→宿主fromInput/fromAi/fromOcr/fromMessage及inRound有实际消费者；三段/四段scope各有用途，inRound保留无效scope或身份冲突时原始correlation，不能机械删除独立字段或重新读取当前owner。90eee962已退役MessageTransactionImpl默认空observe与无消费者摘要/MessageFact构造；frame仅接线时生成一次原scope/任务/叶摘要，终态仅接线时构造；MessageParser→MessageVisualOcr.complete→projectCurrent→reusableProjection使用原可空回调，保留实际识别、拒绝原因、完整/部分复用及原异常隔离。D08当前已核对范围条件性退役与必要身份保留成立；不宣称所有诊断工作为零，最终全仓反向消费者与删除反证须复核任何残留，若发现专属加工重新治理。
- D10：InputExecution真实尝试递增及unverified经实际回读清除，内部安全判断及InputResult.attemptedSegments/lastWriteUnverified经原TextInput.onResult→宿主fromInput终态与原输入测试消费；仅逐段成功回调不能复原真实失败/未确认次数，删除需新增计数/回调或降低证据，故保留真实结果及原安全逻辑，不增加状态；最终剥离反证继续核查无观测时的专属开销，不以观测消费本身作为无条件保留理由。
- 验收证据：CI48837978660 completed/success（Group1架构与测试准入、Group2–3全部现有模块测试、实际登记测试结果、真实编译器跨模块拒绝、主程序及OCR双APK构建和配对发布均success；CodeQL skipped）。Gradle报告artifact16551308886，CI提供SHA256 e9ffdf480ff99aac00f1bbca28055b4b2ee42351b24e310998414bb76dd351bf。原B01 generatedDraftSurvivesDecorationChangesWithoutRepeatedModelClaimOrAlignment保留原四个有报告场景及原断言，追加无消息观察者的真实生成/保存/复用/局部修订/输入/确认/父消费；MessageParserTest.completeOcrReuseRequiresExactFreshPixelsAndScope追加无报告真实复用及像素变化重新识别的结果/调用次数；原登记不变。验收不是全仓删除或真机，真实Android/Binder/native、现场取证及设备性能NOT_RUN。
- 九项综合自检（当前报告链与D07/D08/D10范围）：①根因直接消除无消费者加工及重复scope生成，无补偿；②责任源提供真实事实，观测分类/归档由观测所有者；③未新增业务准入或重复证明，可空回调仅决定报告；④原源→宿主→观测依赖不变，无反向依赖/新增编排；⑤原授权/业务状态、持久化、父消费由原层级触发；⑥当前链正反向实际施工及自动化通过，最终全仓及双APK闭环未验；⑦复用原事实出口、退役旧空回调和无消费拼接；⑧无新预留接口、配置或状态；⑨无补偿性防御判断，原安全验证保留。第二项在已核对的冻结源码及自动化子项范围核销，不提前核销MAIN-OBS-001；原详细记录由3af0dde及90eee962固定历史追溯。
- 剩余任务：第三项OCR双APK完整调用链D12/D13（请求身份、诊断事实载体、IPC/AIDL/注册释放、真实业务失败与原返回/引擎生命周期，裁决专属桥的最小必要边界）；第四项全仓正反向物理剥离（原verify-retirement.py按当前实际接线/测试适配，在独立候选执行删除、全保留测试和双APK构建及残留扫描，发现实际残留则按九项治理；并行专项整合后复验）；必要真实Android/Binder/设备高压耗时/实际现场和长期运行等独立NOT_RUN缺口（原V11/V17/V20等）。最终专项/正式交付仍开放，Main/PP-DEV不操作。此提交仅核销记录，生产和测试零变更。

## 全源同步耦合｜源码及自动化核销（CI48829999940 PASS；设备 NOT_RUN）

- 用户批准按完整调用链和独立技术问题组织，合并为四个工作单位：①全源同步耦合验收核销；②生产源观测专属加工与冗余载体统一治理（原32处直接调用、6处回调及消息识别间接链，D07/D08/D10一并按真实消费者裁决）；③OCR双APK完整调用链及必要桥（D12/D13）；④全仓物理剥离反证、遗留清零与整合验证。原C1—C6仅映射，16M/13D冻结范围不扩大。授权仓库 ttiaogou/FRDM、分支 obs/semantic-isolation-20261211、验收树 e77866a36bda8775604ebce0b734e60c3e30753a，Main 42a6b3c7。重新阅读AGENTS、00/01/02/03/04/09/10/11/12/13/14/15、架构治理与业务保护、治理四件套。无本地完整Android构建，依据真实远端CI。
- 第一项技术裁决：原同源权威锁内完整观测校验阻塞已由CI48790538119真实失败反证；经授权复用既有Observation.submit、runtimeHandoff、原事件及节点worker，完整隐私/结构校验、精确字节和关联归原worker；真实发生点身份/等待、短有界接纳、容量、序号、取证触发原位保留。重新核对实际FreedomApplication与MainActivity全部已定位submit接线均使用既有最小交接，未消费最终关联；普通submit保留即时校验拒绝，延期接纳只表示位置取得，最终拒绝不发布；原业务故障声明、结果、授权、物理排空、持久化、真实取消及UI控制不变。不新增线程、队列、管理器、旁路、超时或补偿。不宣称理论wait-free、所有同步成本为零或已复现真机故障。
- 独立失败边界证据：共享附件/非同源接纳及Incident组合CI48766493089；运行同源停止/撤权/重启/新代与父子授权、动作UNKNOWN及物理排空、延期拒绝独立现场CI48796511117、48800252433、48802887638；D03/D04已退役（48808240959）；真实会话数据存储提交、未知与确认CI48810163019；OCR状态机与注册释放（合成外层monitor）CI48811708162；全宿主投影、原即时与延期拒绝对照CI48818813048；真实InputExecution、AccessibilityDiagnostics及消息/招呼测试反向耦合等效迁移CI48823875979；实际AI模型/HTTP生成与取消（合成HTTPS）、MessageTransaction帧/回读/真实存储及父消费（合成平台）、MainActivity实际报告方法（非真实Android生命周期）CI48827431283。原测试及业务安全断言继续保护。
- 最后一项OCR最大组合：固定e77866a3实际增强原B07 ocrLifecycleAndBindingReleaseDoNotAwaitObservationValidation，不新增用例或生产机制。实际OcrPerformanceDiagnostics.fields接受20数值+3个2048字符合法序列+carrier，三个序列各19片，两作用域16/11属性上限；实际宿主投影→唯一submit在原writer暂停时完成全部接纳，验证原请求身份、分组、顺序、最终校验及公开ZIP每个原字段。CI48829999940 completed/success，架构、全登记Gradle/Python回归、实际登记结果、真实跨模块编译拒绝、双APK构建及配对发布均通过，CodeQL skipped；Gradle报告artifact16545804087（CI提供SHA256 740cfe77164fbf9574a575617488cbcf7b99d1113a937c8e64152263b9df1cd1）。该补验为宿主合成合法上限，不是真实Binder/native或设备耗时。原满队列/等待终态、精确16KiB边界、并发/重复、真实双通道、最终拒绝及归档回归随全量通过。
- 核销范围：第一项已证实的生产事实等待完整观测校验/关联的同步耦合，源码及自动化子项PASS；原C3相关成果继承，不再重复施工。MAIN-OBS-001稳定总项继续开放，不新增编号、不移入总项核销索引。真实Android Service/UI/Looper、Binder/native、设备高压提交耗时/长时及实际截图/节点等证据NOT_RUN，原V11/V17/V20等有效缺口不取消；需要的真机证据阻断最终专项核销及正式交付，但不阻塞其余独立技术问题。第二项仍需按32+6及间接链逐点裁决实际观测专属加工与D07/D08/D10（条件不成立保留，不加回调/载体以换取删除）；M10/M11及已通过共性迁移不重复。第三项跨APK桥D12/D13、第四项删除模拟/最终三方整合和必要设备验收未完成。此次仅更新原治理记录，无生产/测试/规范/工作流变化，不修改Main、PP-DEV或另两专项；后续以此检查点进入第二项。


## 生产执行与观测加工同步耦合｜业务夹具与真实源隔离反证（CI48823875979 PASS）

- 授权分支 obs/semantic-isolation-20261211，HEAD 18220093f7ff3a4154e440071f8d05be393a05e5，Main 42a6b3c7；全源统一接纳及M10/11迁移CI48818813048 completed/success，架构、全登记回归、双APK及配对发布通过，CodeQL skipped。实读AGENTS、00/02/03/09/10/11/12/13/14/15及治理/业务保护，不返工通过的统一接纳。
- 真实夹具解耦：MessageTransactionTest 的afterDraft及FRAME_MESSAGES_REUSED控制改为既有ConversationReplies权威prepare成功返回和reconcileLatest复用返回的测试侧委托；实际ConversationData仍完成原真实保存/复用，额外核对返回/持有草稿、admitted非空；原observe只记录。原4个恢复/生成用例断言、发送计数/未知/新代/复用/过期保护原样保留。GreetingListTest 的release不再消费returnWaitId；真实导航/动作/父子及释放条件保持，reportWaitFact仅记当时上下文/参数/时序，在原run完成后校验完整START/END/RELEASE序列、相同身份/8000ms/真实回执；不删原有效保护，不新增生产接口。
- 新B05 actualInputExecutionAndDiagnosticReadReturnWhileWriterValidationIsBlocked：真实InputExecution的busy、分段/实际读回/释放及第二次调用、真实AccessibilityDiagnostics.captureRejected保留原拒绝对象，原writer完整校验阻塞期间均能返回，检查真实提交顺序、关联未结束和最终校验。使用JVM编辑器、时钟及平台边界夹具，不等同TextInput真实运行授权/Android服务全栈。原测试不删，Gradle566→567/Python49。生产代码0、新文件0。
- 同步分组成本边界：AI原源端每事实固定字段集合（transport headers/body阶段及明确metadata/error白名单，providerRequestId<=100，HTTP有效状态/usage Int及固定code，不携带响应正文）；OCR原23字段=20数值+3序列，series字段每项<=2048且限定字符，112字符拆分最多每序列19片（20+57+carrier=78条性能键），原hostFacts按固定code/白名单、标量最多96字符；现有分组由有限字段线性加工并保留原16/11字段与分组接纳序号。当前不引入额外队列/异步组装/补偿来搬移这些有界操作：移入writer会改变组接纳容量、事件顺序、等待和现场时间；保留为现有最小交接前准备。该结论为源码有界性，不是设备实际耗时测量；OCR跨APK原文本解析/诊断桥仍按第四步治理。还需检查真实源极限分组与拒绝/满压、AI/UI及消息生产者独立阻塞反证，不宣称所有同步加工无性能影响。
- CI48822065410 completed/failure：架构及双APK构建通过，发布因回归失败跳过，CodeQL skipped。下载原Gradle测试报告artifact16544101696，唯一失败为B05新增actualInputExecutionAndDiagnosticReadReturnWhileWriterValidationIsBlocked，IllegalArgumentException: Array contains more than one matching element（原报告RuntimeObservationContractTest.kt:1409）；原源码以startsWith+参数数量筛选InputExecution.enter及两个诊断方法，Kotlin生成的局部函数可能同前缀同参数数。此候选依真实生产签名精确选择enter(Object,String,String,Long,Function0,Function2,Function0)、install(Function1)及captureRejected(AccessibilityStatus,CapturePurpose,Integer,Rejected)，不改生产、不调整原断言、不绕过测试。失败基线03fd541f，修复CI48823875979实际通过，Gradle567/Python49不变。其余实际报告无失败，测试夹具迁移保留。
- 本提交仅测试与原治理记录，CI_PENDING；后续按真实CI结果完成第一步全调用链综合验收，实际Android及Binder设备NOT_RUN；不核销MAIN-OBS-001，不进入第二步，其他专项与Main/PP-DEV不操作。


## 生产执行与观测加工同步耦合｜统一接纳（CI48818813048 PASS，技术问题未核销）

- 仓库 ttiaogou/FRDM、授权分支 obs/semantic-isolation-20261211、固定HEAD d75762f688d87fa3a0e7496e84a1ceca821f1951、Main 42a6b3c7；生产基线58c153f CI48811708162通过，文档提交无生产差异。实读AGENTS及00/01/02/03/04/09/10/11/12/13/14/15、治理及业务保护规范。以独立技术问题施工，C3/4/5仅映射。
- 已定位接线核实：AccessibilityDiagnostics.emit→FreedomAccessibilityService连接/配置/中断/断连及Client.read/captureRejected真实返回→App；AI generate snapshot/validity在repository锁外报告、同步HTTP阶段及真实结果；InputExecution busy占用跨started/segment回读报告，TextInput真实返回后报告；MessageTransaction.frame/reconcileLatest实际返回及isPageCurrent、真实结果后handoff；MainActivity/UiHost/HomePage/SettingsMenu/FloatingWindowService原真实UI回调→App；与已验证Runtime/Storage/OCR汇聚唯一submit。宿主直接调用不消费观测回执，不新增控制条件；真实锁/顺序、权威、业务期限及回执保留，不称已证实死锁。
- 同一原接纳机制在宿主全源实际接线选择runtimeHandoff=true，原Codec统一限定已知投影、固定OCR code/生命周期消息、UI真实有界说明、原OCR/AI非负有限ms metric、原有界字段/身份/等待/cycle、无观测自有附件/终态；普通submit仍即时完整校验，原worker做精确校验/编码/关联，原接受位置和最终拒绝契约保留。无新队列、线程、入口、超时、补偿；不改真实生产执行。字段分组、事实固定和现场发起保留在原同步边界，不能等下游关联。保留runtimeHandoff既有参数名避免无关API改名。
- 同链必要M10/M11：将OCR专属结果/级别/性质、原身份/等待、性能字段拆分与分组代码从FreedomApplication迁入既有ObservationRecord.fromOcr，App只解包实际OcrDiagnosticEvent标量及原字段集合，旧ocrObservationRecord生产函数删除、原复数函数仅薄适配，测试单记录helper复用实际适配；无生产逆向依赖/协议变动。此为职责迁移，分组仍在接纳前执行，未声称全部加工已离开源锁。
- B05新增allHostFactProjectionsShareDeferredValidationWithoutChangingGeneralSubmission：真实writer暂停首个无障碍投影完整校验，同源提交返回且AI/input/message/UI/lifecycle/floating均可接纳、序号、未验证不发布、普通即时与延期拒绝等价、真实结果/身份/属性/metric、输入等待终态。既有运行/存储/OCR组合及原断言保留，Gradle565→566/Python49。该测试是投影→真实观测链反证，尚不是所有实际业务生产者/Android调用栈的独立阻塞测试。
- 未闭合：实际无障碍/AI/输入/消息/UI独立失败边界、MessageTransactionTest afterDraft/FRAME_MESSAGES_REUSED 与GreetingListTest release/报告夹具等效迁移、全源容量/等待/取证/真实归档综合复核、OCR原分组同步工作量边界核实、D07/08/10及第二步32+6/间接链其余范围、C5双APK桥与C6脚本反证及三方整合。旧退役脚本仍待C6适配B05/B07及新的薄适配/测试导入，不当作已执行。下一恢复点查本提交真实CI并完成实际生产源/夹具及剩余观测加工反证；不核销独立问题或MAIN-OBS-001，设备NOT_RUN，无本地Android构建，不操作Main/PP-DEV或另两专项。


## 观测专项｜按独立技术问题与完整调用链组织剩余工程（用户已批准调整施工组织）

- 授权仓库 ttiaogou/FRDM、分支 obs/semantic-isolation-20261211，固定验收基线 58c153fe5b26748daea48088562a69358cd98f73，Main 42a6b3c7；CI48811708162 completed/success，架构、全量登记回归/真实编译边界、双APK及配对发布通过，CodeQL skipped；Gradle565/Python49，设备NOT_RUN。原V1.0《FRDM-观测语义职责剥离-正式施工任务书》已重新实读全文，16项M、13项D、外部耦合、31个原测试文件清册及七项自检全部有效；用户本次批准调整原2.2、13、14节的固定C批次施工组织方式，不修改AGENTS/规范、冻结业务、安全、协议或扩大专项范围。本次只更新原治理记录，不改生产、测试、脚本、其他分支。
- 原C1共性语义M01/02/03/07/08/09/12/16及D02/05/06/09共性部分、C2 M04/D01、C3-01、C3-02 M05/06/13/14/15与D03/D04、C3-03会话数据CI48810163019、OCR宿主接纳CI48811708162的源码/自动化成果继承；OCR状态机/注册组合用外层模拟锁，不是完整真实Android Binder链，OCR专属M10/11及D05/06/09专属旧位置未退役；无障碍/AI/输入/消息/UI及全源综合未闭合。C1—C6和子编号仅作成果映射，不再作独立技术问题完成或强制施工顺序依据，不另建平行编号、台账或工程层。
- 技术问题施工单位＝同一根因/待证明技术契约＋全部实际正反调用链＋唯一解决方案＋旧实现退役或保留证据＋独立失败边界及全链路回归。可按实际依赖分提交，每个提交记录真实CI，不以单文件、模块、批次或提交通过代替问题核销。相同公共接口的所有同类调用者先共同裁决再修改；依赖其他问题的必要修改同步处理并交叉映射、只实现一次，不重复施工。未证实的锁路径不宣称死锁，不重做全仓审计；仅针对冻结清单和当前差异闭合。

### 剩余技术问题与依赖（名称为施工单位，不另立工程编号）

| 技术问题/主责 | 完整调用链与剩余施工 | 独立关闭条件 | 原索引 |
|---|---|---|---|
| 生产源同步观测加工阻塞 | 全部已定位源：RuntimeFact、ConversationData、AccessibilityDiagnostics/FreedomAccessibilityService、AiModelSystem、InputExecution/TextInput、MessageTransaction.frame/业务及UI、OcrManager/生命周期/PluginHost→原App接线及转换→Observation.submit→最小有效接纳/身份/等待/容量/序号/现场发起→原event/node writer完整校验/精确字节→Incident/Store/导出。先读剩余实际消费者及锁、回执依赖、重复实现，统一裁决现有runtimeHandoff三源分支及未接入源的最终适用边界（不机械全开、不为名称新建入口）；必要的OCR宿主专属转换M10/11同步与下项协调，若仍在源锁内有实质观测加工则与该链同提交或作为本问题核销前置。保留已通过运行、存储、OCR接纳成果，不重复改写。 | 所有实际源边界/真实调用和不等待下游反证；真实权威运行、保存、取消、释放、输入/消息、UI结果保持；原即时/延期拒绝差异、等待状态、16KiB、320并发/重复1000+1000、满压及终态、同源顺序/身份/旧代、独立现场及最终拒绝/不发布通过。保留必要有界同步最小交接，不以wait-free为目标。MessageTransactionTest原afterDraft/FRAME_MESSAGES_REUSED和GreetingListTest夹具按实际权威结果等效迁移，原断言不删。 | C3-01/02/03/04；C1/C2既有保护；C4-01接线、C5-01必要依赖 |
| 宿主/生产源专属观测语义和报告加工残留 | 原9文件32直接调用＋DynamicText六回调及MessageTransaction/MessageParser/MessageVisualOcr间接链→源端事实声明→App薄适配→现有ObservationRecord/submit→归档/导出；逐项区分真实动作、真实责任源声明、纯观测加工；同一链内迁移并删旧，保留13原因额外报告与MessageFact不同证据，不机械去重。OCR宿主ocrObservationRecord(s) M10/11专属解释与性能序列迁至现有观测所有者，复用C1分组/分类、C3等待；与上项共享宿主接口改动一次，实际旧函数同步退役。 | 32+6及间接链逐项保留/迁移/退役/条件保留证据；源真实业务、故障声明、身份/时刻、16/11属性、指标首组及序列、空结果/取消/未知/失败、隐私、历史可读、真实导出与原测试。D05/06/09 OCR专属旧位置清退；D11两个源端派生故障getter明确保留。 | C4-01/04、C5-01/03；C1/C3成果复用 |
| 私聊Inbox专属报告字符串冗余（D07） | Inbox.rowFailures及INBOX_NO_FULL_ROW→实际返回/PrivateMessagesBusiness消费及原三类ROW_*测试→观测；核查真实拒绝与成功路径，不改遍历/已读边界/历史记忆。 | 无生产消费者且原三类拒绝/结构/匿名覆盖/不可行动及证据等效才删除；否则最小保留及理由。 | C4-02/04 |
| 重复身份载体（D08） | 根/叶/代次/动作身份及诊断scope的源→实际构造/传递→宿主转换→观测关联/归档及全部生产/测试消费者。 | 仅退役证明重复的拼接/传递；rootTaskId、factIssuer、真实scope/hash、图像身份、隐私和原时刻保留，不重新读取当前owner、不加一套传递。条件不成立保留。 | C4-03/04 |
| 输入返回载体（D10） | InputExecution实际写入/回读→InputResult及TextInput→消息事务、观测与原测试→原回执/归档。 | attemptedSegments/lastWriteUnverified仅在原4+10次有效断言、真实次数/未知写入/确认/取消/故障完全等效且无需新增回调、类型、读写或计数状态时删除；否则保留。内部unverified实际安全判断不删。 | C4-03/04 |
| OCR双APK观测专属载体与必要事实桥（D12/D13） | OCR引擎/模型/native→PluginService/Relay/Channel→实际AIDL/Parcelable/Bundle、RESULT_EXTRAS/pipe→Host/Manager→已收敛宿主/观测→真实导出；区分原用户可见诊断、权限签名、真实IPC/预算/取消与专属加工。 | 23字段20数字+3序列、0/UNAVAILABLE、空结果、缺pipe/旧插件、配对及原native退出/清理/迟到/150ms诊断收尾保护；两个APK实际构建及旧插件/设备兼容证据。D12默认保留双载体，D13默认保留必要桥；证据不足明确最小保留和严格零残留限制，提交用户裁决，不机械删或搬进主APK。 | C5-02/03，复用C5-01 |
| 物理剥离与整体交付反证（最终门禁，不新增业务任务） | 正常版完整验证→以实际候选在detached worktree复用原verify-retirement.py（修正遗漏B05及混合测试、导出专属UI/资源/no-op、18模块实际sourceSets反向语义、双APK全部DEX/资源/生成/协议检查、真实脚本执行）→删observation及必要接线→剩余生产真实编译、测试、compiler probe、签名/哈希→反向残留→清理副本；三方整合后以实际最终候选复验。 | 正常和剥离两版本均实际通过、原业务/安全测试不弱化、两APK/生成与资源完整、无专属死分支/空壳；真实设备、旧插件未取证登记NOT_RUN且必需验收阻断最终核销/正式交付。必要OCR桥若保留由用户裁决，不冒称严格零残留。 | C6-01/02/03；C1–C5全成果反证 |

- 执行顺序以技术依赖而非旧编号：先完成第一条所有已定位源及共享入口的统一设计/实际施工、反证；同步完成同调用链必需的第二条纯加工退役（OCR M10/11尤其不得留下重复宿主实现），第二条其余调用点与三个独立条件退役依实际消费者依赖开展；最后OCR双APK专属桥裁决及整体反证。D07/08/10若与前项共享符号须在同一次方案裁决，避免后续推翻已改接口；但不预设必须删除。C6脚本已知修正可与相互独立的源问题按真实依赖推进，实际最终验证在正常候选及三方整合候选上复验。无共同接口/状态冲突才并行。
- 下一恢复点：从58c153fe5b26748daea48088562a69358cd98f73已通过基线起，先统一核实第一条尚未闭合的无障碍、AI、输入、消息/UI与OCR专属加工接线及同类消费者，形成一次完整最小交接裁决后再实际施工，不再按原第三/四/五模块批次逐个扩展开关。当前未实施该重组后的生产改动；MAIN-OBS-001保持开放，设备NOT_RUN，未合Main，三方专项完成后独立整合审计/验证并经用户批准合入。


## C3-03｜OCR 同步报告链原位交接（CI48811708162 PASS）

- 专项分支 obs/semantic-isolation-20261211，固定基线 875e4e27c8019f577959f8cc57e075be446cbf99，Main 42a6b3c7；会话数据CI48810163019 completed/success，第一批源码及自动化PASS，设备NOT_RUN。按AGENTS及00/01/11/12/13/14/15、治理/业务保护及原V1.0 C3-03施工。
- 已定位真实链：OcrManager.startBackgroundPreflight在lock内发事实；preflight/recognize持operationLock；getOrBindPlugin onEvent在activeRequestLock→lock内transition，实际结果接纳与cancelRequest持activeRequestLock，stateMachine.transition自身释锁后仍在调用者外层锁；cancel先递增代次及detach，随后实际close。OcrPluginBinding.onServiceConnected拒绝/空/连接及DeathRecipient、onServiceDisconnected/onBindingDied/onNullBinding在原fail/retireProxy前同步报告；retireProxy及retire先在stateLock真实注销/递增/唤醒，锁外unlink/unbind/报告；真实注册在途IPC lease保护不变。onEvent是真实状态驱动，不整体移作日志，不移动源报告时序。
- 原宿主OCR单监听仍通过ocrObservationRecords映射到唯一submit；仅该接线复用既有runtimeHandoff=true，Codec最小边界允许有界ocr.host固定code消息和原ocr_reported_duration/ms有限非负metric，保留原源身份、等待字段、cycle、容量及完整writer校验/精确字节/最终拒绝。其他普通调用原即时拒绝不变；不修改OCR状态机、Manager、Binder、原超时/取消/实际识别/资源释放、跨APK协议或分组映射，不新增线程/队列/补偿。OCR组装及跨APK加工尚在原路径，C5另治，仍有原有界同步接纳，不宣称所有锁消失。
- 现有B07 App OCR组合新增ocrLifecycleAndBindingReleaseDoNotAwaitObservationValidation：实际纯Kotlin OcrLifecycleStateMachine与OcrBindingRegistration，测试外层monitor模拟Manager锁（非真实Android Manager/Binder），实际原writer完整校验暂停，验证真实状态推进、超时拒绝旧READY、IDLE及新请求、原unbind回调只一次、原序号和最终关联、实际ZIP状态序列/原metric与分组、敏感字段最终拒绝且未归档。原B07/A05等既有测试全保留。Gradle564→565/Python49；不冒称真机/真实Binder故障复现，真实Android调用链需设备验证，C3-03仍未核销。
- 本批CI48811708162实际通过；后续按最新独立技术问题/完整调用链组织，不按旧模块顺序施工；C3-04、C4–C6、三方整合与设备NOT_RUN未完成。MAIN-OBS-001开放，无本地Android构建，不操作Main/PP-DEV及另两专项。


## C3-03｜会话数据同步报告链原位交接（CI48810163019 PASS）

- 专项分支 obs/semantic-isolation-20261211，固定基线 ad1335cc662fe415404ae84438c140472b85b302，Main 42a6b3c7；CI48808240959 completed/success，架构、全量登记回归/真实编译边界、双APK签名及配对发布通过，CodeQL skipped。重读AGENTS及00/01/10/11/12/13/14/15、持续治理与业务保护；按原V1.0第6节C3-03顺序进入ConversationData。
- C3-02阶段核销：D03 CI48786182945，M13/M14/M15 CI48788243406，同源原红48790538119→修复48796511117、满压与真实等待/拒绝现场48800252433、父子/物理排空实际公开导出48802887638、D04实际删除/等效A03与全量48808240959均通过。保留factIssuer、实际权威行为、真实源故障声明/上下文及排空、序号与最终拒绝；仅对已证明完整校验阻塞的路径裁决通过，不称理论wait-free。D03/D04退役及C3-02源码/自动化子项PASS，设备NOT_RUN，MAIN-OBS-001仍开放，不单建核销编号。
- C3-03第一步：ConversationData.fact在原数据锁内实际save/loaded更新后报告DRAFT_PREPARED、DISPATCH_RESERVED、SEND_CONFIRMED等，persist失败先清loaded并报告真实错误；宿主原fromStorage→submit仍同步完整校验。原位复用C3-02已有接纳/原writer路径，宿主仅storage调用选择runtimeHandoff=true；原Codec最小交接边界增加conversation.storage的空属性、无cycle、仅原task/action身份范围，不开放其他来源或改变其原即时拒绝合同。完整校验/精确字节仍由原writer、最终拒绝仍原association；不改ConversationData、save/load、持久化原子性、真实错误、业务状态、原报告先后、线程/队列/容量；runtimeHandoff现有参数名暂保留避免多批无关改名，语义文档明确两类源。
- B05现有App组合新增storageCommitAndReceiptDoNotAwaitObservationValidation：通过实际ConversationData构造及原storage接口夹具，阻塞真实codec完整校验，验证已实际保存草稿先于报告、锁内调用返回、SEND_UNKNOWN持久化及真实确认、重建数据owner读回已完成、失败保存无成功事实、源身份/序号/最终关联；不接真实Android加密文件，不冒充真机或原路径独立红CI（本次首个候选）。Gradle563→564/Python49，现有测试不删。
- 下一恢复点核实本次真实CI；若通过再进入OCR manager/lifecycle/plugin host外层锁核查，随后无障碍、AI、输入、消息、UI已定位链；C3-03/04、C4–C6及三方整合未完成。无本地Android构建/真机，原Main/PP-DEV及另两专项不操作，不核销MAIN-OBS-001。


## C3-02｜D04 条件退役（CI48808240959 PASS）

- 固定专项基线 d88e531ceec3195eb7482872fd0e834129acb0c4，分支 obs/semantic-isolation-20261211，Main 42a6b3c7。CI48802887638 completed/success，架构、全模块登记回归/真实编译边界、双APK签名及配对发布通过，CodeQL skipped。真实父子/排空/公开ZIP组合通过，原CI48801534696编译故障已修复。重读AGENTS及00/01/02/03/04/09/11/12/13/14/15、持续治理及业务保护规范。
- D04裁决：固定基线RuntimeFact构造仅在PublicRuntimeImpl.factLocked；核对factLocked/actionFactLocked全部missing传参（含guard位置true、editor纯报告表达式、子returnedToParent表达式），宿主实际fromRuntime不读evidenceMissing，运行源kind/outcome/reason/gestureStatus/明确faultConfirmed/原context与真实身份保留。默认分支索引RuntimeFact、installObservationSink、evidenceMissing、getEvidenceMissing、evidence_missing及固定专项相对Main变更文件、runtime源/测试、实际宿主、事务观测测试、观测实现/测试与架构及退役脚本交叉核查；无已发现的生产字段消费者、构造/copy/反射映射，索引不是全仓逐文件零残留证明，后续CI真实编译及C6全仓删除反证仍必要。
- 实际删除RuntimeFact.evidenceMissing、factLocked/actionFactLocked两层missing参数及全部传参，无兼容字段或重算；不改变任何faultConfirmed、真实结果、子returnedToParent业务判断、等待、授权、物理排空、编辑器写入/拒绝、现场缺失及隐私/归档规则。原A03 onlyCurrentAuthorizationMaySubmitAndPendingActionBlocksHandoff的旧缺失布尔断言等效迁移：保留UNKNOWN、明确故障、原原因/context，并精确核对第二动作的根/叶/动作/页面/代次、原物理释放事实顺序及实际业务回执；此前已绿B05 runtimeChildReturnAndPhysicalDrainDoNotAwaitObservationValidation真实ZIP故障/UNKNOWN/动作及事务终态保护原样保留。Gradle563/Python49不变，生产2、测试1，无新文件、线程、队列、补偿。 
- D04源码删除实际CI48808240959通过，子项核销；M05/M06已证实的同源完整校验阻塞、父子/动作排空、满压/等待和现场拒绝组合均有通过记录，仍保留有界同步身份/等待/接纳位及现场派发，不宣称所有同步锁消失。C3-02最终裁决、C3-03/04、C4–C6、三方整合与设备NOT_RUN未完成。无本地Android构建，不操作Main/PP-DEV及另两专项，不核销MAIN-OBS-001。


## C3-02｜父子/排空组合 CI48801534696 编译失败修复（CI48802887638 PASS）

- 专项分支 obs/semantic-isolation-20261211，基线 620d2f5407c9dbede41ea6b93d186c1f3ce5b7ed。实际CI48801534696 completed/failure，Group1及主程序/OCR双APK构建通过，Groups2–3 :app:compileDebugUnitTestKotlin 失败，RuntimeObservationContractTest.kt:713–730直接访问observation内部recent/ObservationEvent；新组合测试尚未运行，发布跳过。不是已证实生产故障。
- 只修既有B05组合用例末段：依据现有OcrPreviewScreensContractTest公开导出范式，原association最终校验后通过唯一公开Observation.export读取实际ZIP各/events.jsonl，按原Accepted事件ID等候实际持久化、唯一定位；保留FAULT、UNKNOWN、原因、gesture_status、非空Incident、原叶/动作、ACTION_ENDED及两级TRANSACTION_ENDED/parent_transaction_id全部断言。前段真实子授权、guard、UNKNOWN回执、排空前拒绝、排空后恢复、旧回执隔离及未等待断言原样。无生产改动、无内部API开放、无跳过检测，Gradle563不变。
- 原evidenceMissing及旧测试在该批保留；实际CI48802887638已通过，D04候选见最新检查点，C3-02未核销，设备NOT_RUN，无本地Android构建，不操作Main/PP-DEV。


## C3-02｜父子事务交接与物理排空组合反证候选；D04等效保护前置（CI_PENDING）

- 授权分支 obs/semantic-isolation-20261211，基线 fc24d9f2d7af4427ea20a25c5db48b7d8e596662，Main 42a6b3c7。CI48800252433 completed/success，架构、全模块登记回归、真实编译边界及配对APK发布通过，CodeQL skipped；延期拒绝独立现场组合已通过。已重读AGENTS、00/01/02/03/04/11/12/13/14/15、持续治理及业务保护规范。
- B05现有RuntimeObservationContractTest增加 runtimeChildReturnAndPhysicalDrainDoNotAwaitObservationValidation：在真实PublicRuntimeImpl签发第一层子权的同源事实进入实际writer完整校验时暂停，实际二级子权签发、原平台guard派发、真实引擎回执接口UNKNOWN及明确故障、排空前拒绝完成/释放、真实onDrained后直接父事务逐级结果消费及恢复原根权、旧回执隔离均须在释放观测阻塞前完成。保持实际来源/原根叶/动作/序号，验证最终关联、真实故障及UNKNOWN、物理与事务结束归档标签；不增加生产钩子、线程、队列或补偿。Gradle562→563，生产0，新文件0。
- D04只读核查：RuntimeTypes:218字段、PublicRuntimeImpl:159/221及320/327两级参数，named missing 及1318位置参数、1469–1474编辑器只报告表达式；实际宿主fromRuntime不消费该字段。默认分支索引evidenceMissing仅定义与RuntimeAuthorizationTest:963，RuntimeFact相关索引13文件，不能据索引证明专项全仓零残留。新增组合用例不依赖evidenceMissing，保护真实UNKNOWN回执、实际身份、故障声明/原context、归档及排空；原961（当前963）断言及字段完整保留。待本次CI、全部直接/间接消费者与构造/copy/反射核查后才裁决D04等效退役，不将UNKNOWN一律当故障，不删有效保护。
- 下一恢复点核实本次CI；若通过再做D04条件裁决及实际删除反证；M05/M06最终验收、C3-03/04、C4–C6、Main整合与真机NOT_RUN仍待完成。不核销MAIN-OBS-001，无本地Android构建，不操作Main/PP-DEV。


## C3-02｜运行事实交接 CI48796511117 PASS；延期拒绝现场组合补验（CI48800252433 PASS）

- 授权分支 obs/semantic-isolation-20261211，固定基线 d790f97b730ad2d49b21fe669f5c05e86a4dd081；Main 42a6b3c7a9c598ab0034d257e9952c1b7d592e15。实际查询基线CI48796511117 completed/success，架构、全模块登记结果、真实编译边界负例、双APK签名及配对哈希发布均通过，CodeQL skipped。已重读AGENTS及00/01/02/03/04/11/12/13/14/15、架构治理和业务保护规则。
- 本批仅现有B05 ObservationTest 新增 runtimeHandoffPreservesIndependentSceneAfterDeferredTriggerRejection，使用实际writer及既有runtimeHandoff接入，暂停独立普通运行事实实际codec校验，提交有原页面/事务身份且后续真实敏感属性拒绝的PAGE_ISSUE。两独立现场读必须在最终校验前真实发起；释放后原Accepted位置最终SENSITIVE_INPUT、原触发不发布；两部分按真实独立证据保留，节点实际有效载荷、截图真实缺失、原代次/叶身份、真实拒绝原因、无虚构父事件或Incident。原即时拒绝测试和所有保护不改。Gradle561→562；生产文件0、无新文件/线程/队列/补偿。
- 本次实际CI48800252433已通过。M05/M06剩余父子与动作物理排空组合、D04条件退役、C3-03/04、C4–C6、最终整合及设备NOT_RUN仍未完成。无本地Android构建；本批不操作Main/PP-DEV，不核销MAIN-OBS-001。


## C3-02｜M05/M06 经用户批准的既有接纳位交接改造（候选 CI_PENDING / 设备 NOT_RUN）

- 专项分支 obs/semantic-isolation-20261211，基线 4b914f699d6cf78384b30be94e6ee5d783835606，Main仍42a6b3c7。CI48790538119 completed/failure，Group1及双APK构建通过，Groups2–3真实红在RuntimeObservationContractTest:476，原PAGE_ISSUE、停启、撤权、新执行与原序号在释放阻塞后均实际通过，非等待断言失败；未交付APK，用户确认“我批准施工”。本批重新实读AGENTS、00/01/02/03/04/11/12/13/14/15、架构/业务保护、V1.0第6节及治理四件套/台账。
- 实际修复候选：原唯一Observation.submit增加显式runtimeHandoff参数，仅原宿主RuntimeFact接线选择；不改变运行层factLocked及原权威动作/调度/物理排空/源时刻/身份。现有ObservationPipeline.admit对运行事实只作有界固定形状、身份及真实等待生命周期校验，复用原waitLock并先于日志容量处置，原正常/重要/致命预留、去重、序号、终态预留、普通节点单最新及在途槽、现场原发生点两独立无积压通道不变。原完整ObservationCodec.validate/精确字节检查迁至已有事件resolvePending/节点writer，原字段拷贝冻结、原唯一队列和同一Pending/PendingNode承载，不新增线程、队列、容量、重试、补偿或外部模块依赖。
- 经批准的契约差异：runtimeHandoff的Accepted表示原接纳位和序号已经真实取得而非最终通过完整校验；原association最终明确SENSITIVE_INPUT/INVALID_INPUT/INTERNAL_FAILURE，普通节点被原最新覆盖时真实SUPERSEDED，不误报队列满。延迟拒绝已占用接纳序号，accepted统计含已取得位置但随后拒绝的交接；invalidInputs等原有计数如实记录，未通过校验的pending不对timeline/Incident/归档发布；拒绝的闭环前缀仍由原退役逻辑保护，取证仍在源点发起并依据真实最终关联保留或独立留存。所有非runtimeHandoff源保留原同步精确拒绝、无效输入不占号的契约；测试无writer模式保持原立即校验，仅实际worker执行延迟路径。生产源记录由fromRuntime构建不可变字段，原队列事件值另外脱离；原writer在同一validate内比较原源字段与脱离快照，且对实际脱离值执行完整校验，避免改变源值后误校验他物。会生成后续等待/叶上下文的原wait及parent属性仍在真实源点经原隐私规则验证，普通校验未通过不暴露或生成敏感上下文。原16KiB有效性与敏感边界不放宽。
- 保留已真实失败的同源测试及其原实际codec暂停、停启、新代、租约、顺序断言，三条app组合回归接入实际runtimeHandoff并增加原association最终无拒绝断言。B05新增runtimeHandoffRetainsOriginalCapacityAndWaitLifecycleDuringValidation、runtimeHandoffRejectsUnvalidatedNodeBeforeEncoding实际worker下正常容量/重要预留/WAIT_ENDED拒收仍清除等待、暂停期间未验证不可见、实际敏感字段最终拒绝不发布、危险等待对象在源点拒绝且不生成后续上下文及普通节点拒绝前不转换、有效节点实际保存；Gradle559→561/Python49。既有即时精确16KiB、原队列、取证、归档回归不降级。
- 限制：本候选迁出已证实阻塞的完整校验及精确字节工作，运行权威点仍执行有界同步字段投影、源等待状态和真实队列位置分配/现场派发。不得宣称理论wait-free或所有锁耦合已消除；须待真实CI（包括原红测试）及后续同源满压、父子/动作排空、现场独立和拒绝终态证据完成再裁决M05/M06。D04原evidenceMissing及961断言保留待条件反证；C3-03/04、C4–C6和Main整合/最终物理反证未完成。无完整本地Android构建/真机，远端CI是实际候选门禁。

## C3-02｜M05/M06 同源事实接纳阻塞专项反证（CI48790538119 FAIL；根因反证成立）

- 专项分支 obs/semantic-isolation-20261211，固定基线 3849e60c514f8c809df2496710b35b8cfc4353b2，C3-02第二子步 CI48788243406 completed/success，M13/M14/M15已通过；Main仍42a6b3c7，所有阶段后统一整合。重新实读AGENTS、00/01/02/03/04/11/12/13/14/15、架构治理、业务回归保护、V1.0第6节及治理四件套/台账。
- M05/M06实际源码：PublicRuntimeImpl:150 factLocked→:211 sink在原authority monitor内同步执行；reportPageFact:265–283持有同一锁调用factLocked，stop:384–397先等该锁且STOPPED事实先于running=false/clearOwnershipLocked。宿主实际fromRuntime→Observation.submit→ObservationPipeline.admit→ObservationCodec.validate、waitLock、源wall clock、字段detach、prepareAdmissionTextSizes、事件锁内序号/容量/重复/精确字节/终态预留。已通过的C3-01无关载荷复制与Incident阻塞不是同源事实仍占authority lock的证明。原同步接纳仍有可复现结构风险，未声称已证实设备故障或死锁。
- 在现有RuntimeObservationContractTest新增runtimeOwnFactPreparationMustNotHoldAuthorityThroughStopAndRestart：取得真实旧授权并执行，原reportPageFact经真实factIssuer、真实fromRuntime及唯一submit进入实际ObservationCodec.validate属性遍历，仅在该真实校验路径暂停原值Map.entries（不更改任何值，无生产钩子、不锁定内部monitor名称、不在调用submit之前模拟阻塞、无无关载荷或时钟注入）；并发stop/撤权/start及新代执行，先记是否在释放前完成，再释放并验证原PAGE_ISSUE、STOPPED、OWNERSHIP_RELEASED、新STARTED/ADMISSION/EXECUTION_STARTED均接纳且原身份与sequence因果正确，最后要求未等待。与原两个真实组合测试不同失败边界，原用例不改。Gradle558→559/Python49。**按当前源码预计失败，但尚无实际CI结果；若失败保持真实红证据，不改成通过或跳过。**
- 技术裁决待真实结果：单纯移动sink到锁外会破坏同源顺序/当时身份/等待与现场时机；整体异步submit、新队列、tryLock丢事实、虚构满队列、只缩短时间均被V1.0禁止。原即时报送要求真实接纳、精确16KiB、容量/去重/序号及终态，若需在既有队列内原位改变源接纳合同（先最小事实交接，再原writer完成语义/精确校验），必须明确容量、拒绝、时序与取证影响并取得用户裁决，不能擅自施工。此次仅建立真实失败边界，不修改任何生产逻辑，M05/M06保持未验收；D04保留原evidenceMissing/961断言。无本地完整Android构建/真机，远端CI待核实，下一恢复点读取新CI真实失败或通过原因再决定最小实际治理方案。C3-03/04、C4—C6、Main整合、删除反证未开始。

## C3-02｜第二子步 M13/M14/M15 等待、手势与闭环语义迁移（CI48788243406 PASS / 设备 NOT_RUN）

- 专项分支 obs/semantic-isolation-20261211，基线 15c0fc0ab5470db8121a8a70dd7d2647505a6692，D03实际CI48786182945 completed/success，架构、全模块登记回归、真实编译边界、双APK构建及配对发布通过，CodeQL skipped，Gradle557/Python49。D03源码退役与自动化核销，不移除MAIN-OBS-001。Main仍42a6b3c7，所有阶段后统一整合。已实读AGENTS及00/01/02/03/04/05/06/07/11/12/13/14/15、架构治理、业务回归保护、V1.0第6节、治理四件套/台账。
- M13：宿主原ACTION_REQUESTED/DISPATCHED/RECEIPT_WAIT_STARTED/RESULT、WAIT_STARTED/ENDED、ENGINE_REJECTED的阶段/对象/原因/真实期限属性及原action/request+leaf条件物理删除，归现有ObservationRecord.fromRuntime。仅传原waitObject/waitLimitMs、真实kind/outcome/reason及原correlation；不新增期限、计时、超时或恢复状态；原输入及其他源等待语义不改。
- M14：宿主原仅请求/提交记录intent及真实bounds/duration，实际gestureStatus/reason、generatedStart/End与有两端才计算dx规则完整迁入fromRuntime，宿主仅传原始类型转换（既有ObservationFaultBounds，不新增DTO）。原符号名称、坐标顺序、浮点差值、缺一端不算位移、实际结果不重复意图均保留。M15：原businessId/root task+kind/outcome/roundOutcome判断phase及child_result_status字段迁入fromRuntime；正常PAGE_SNAPSHOT无cycle，准入成功START、拒绝STEP、真实release COMPLETE/DEFERRED/ABORT及原result解释不变，不推断业务完成。旧cycle参数及App 4个相关import删除，无兼容重载；原D03映射及既有序列、容量、隐私/codec/incident/store不改。其他平台scope、遮挡、未知原事件和采集时间字段仍由宿主传原有属性，留后续M05/M06最小交接核查，不能宣称宿主完全薄化。
- B05现有ObservationTest新增 runtimeSourceWaitAndCycleLabelsPreserveAuthorityAndMissingFacts 走实际submit验证原身份、全部等待阶段/无期限、真实终态、缺失身份不伪造等待、闭环phase/result及缺一端不算位移；原 scopedActionReceiptPreservesGeometryAndEndsPhysicalWaitWithinEventBudget 改实际fromRuntime构造并新增原字段逐项相等、原cycle/事件预算/物理等待耗时/codec/遮挡断言全部保留；原C1持久化导出与D03实际组合使用原真实businessId/roundOutcome等价接入，无旧cycle重载。Gradle557→558/Python49；无新增文件/入口/线程/队列/状态/重试或补偿，运行层生产代码本批未改。
- 未完成：M05/M06原PublicRuntimeImpl.factLocked权威锁内同步事实签发及最小接纳边界实证（本批语义仍同步计算，绝不冒称解耦），D04原evidenceMissing及missing参数链和961有效断言继续保留；C3-03/04、C4—C6、Main整合、最终删除反证与真机。无本地完整Android构建，继续授权远端CI。下一恢复点先核实本次CI，再进入C3-02剩余M05/M06与D04条件裁决。

## C3-02｜公共运行层解耦第一子步：D03归档标签退役（CI48786182945 PASS / 设备 NOT_RUN）

- 专项分支 obs/semantic-isolation-20261211，基线 0bc3c5f666d99873503571e165046f4d0ff0e235，C2-03 CI48784177729 completed/success，Main仍42a6b3c7，全部批次后统一整合。已实读AGENTS及00/01/02/03/04/11/12/13/14/15、架构治理与业务回归保护、V1.0第6节、治理四件套/台账。C3-01真实载荷/关联组合前置已通过，不重复施工。
- 真实同步链审计：PublicRuntimeImpl.factLocked在原权威锁内同步构造RuntimeFact并调用sink→FreedomApplication.fromRuntime/submit；调用点涉及stopLocked/clearOwnershipLocked、start、执行开始/结束、unknownEvent、子授权/消费、动作预约/派发/回执/排空、页面/editor等；STOPPED事实在running=false及租约撤权前、OWNERSHIP_RELEASED在清除前、CHILD_RESULT_CONSUMED在实际消费后且子栈弹出前、ACTION_RESULT在真实reported/unknown赋值后但释放及调度前。不能机械尾移，否则原身份/实际因果、取证时刻与原物理排空不变量可能改变。C3-01只证明下游关联及无关载荷准备不阻塞实际停启，不能证明同源锁内所有加工无等待。本批先独立完成D03实际代码退役，再分步迁移M13/M14/M15、原位最小交接和真实阻塞验证，整体C3-02仍PENDING。
- D03：RuntimeTypes.RuntimeFact删除两个观测专属字段faultSeries/faultBoundary（35→33字段），PublicRuntimeImpl.factLocked原两组字符串生成及FreedomApplication两处转发物理删除；原实际权威kind/outcome/faultConfirmed、根叶身份、scope、pageSnapshot、原context及所有调用点/锁/物理执行不变。既有ObservationRecord.fromRuntime按原kind、明确faultConfirmed等价生成PAGE_SUPPLY/SERIES_RECOVERED、TRANSACTION_ENDED、ACTION_ENDED、RUN_ENDED；未证实PAGE_UNAVAILABLE、CHILD_RESULT_REJECTED、ACTION_RESULT、STARTED不补写这些标签。原Incident及存储消费者、历史字段协议不改，不新增载体/入口/线程/队列/重试/补偿。默认分支代码搜索定位5个引用文件并核对专项固定SHA实际文件、构造唯一PublicRuntimeImpl；删除后对应五文件无旧字段名；最终全编译仍待CI。
- 测试：原RuntimeAuthorizationTest平台错误、真实恢复与预算断言保留，原归档字符串断言等效迁至真实RuntimeObservationContractTest的生产fromRuntime接线，实际故障PAGE_SUPPLY、下一代PAGE_AVAILABLE/SERIES_RECOVERED及原STOPPED/RUN_ENDED、原关联阻塞期间新代实际执行及原接受断言保留；原B05新增runtimeArchiveLabelsFollowOnlyAuthorityFacts覆盖全部标签与负向场景，走实际submit和真实事件、源身份及原平台字段。Gradle556→557/Python49不变，无新文件。D03源码退役及CI48786182945实际通过，该子项核销；D04 evidenceMissing及上游missing及RuntimeAuthorizationTest:961原缺失断言暂完整保留，尚未取得等效删除反证，不用UNKNOWN替代。
- 未完成：M13/M14/M15宿主等待/手势/闭环等属性加工、M05/M06运行权威锁及最小交接实证、D04条件裁决、C3-03/04、C4—C6及Main整合、设备验证。本批仅D03，不冒称同步解耦完成；当前没有完整本地Android构建，继续授权远端全量CI。下一恢复点先核实本次CI，再完成C3-02剩余实际迁移与源权威交接专项。

## C2-03｜M04统一现场取证专项验收、D01旧策略核销（自动化 PASS / 设备 NOT_RUN）

- 专项分支 obs/semantic-isolation-20261211，验收固定基线 0613e824839259ef61c26cb327ce87e6965e126d，Main HEAD 42a6b3c7a9c598ab0034d257e9952c1b7d592e15；按用户要求所有批次完成后统一整合冲突，本批不操作Main/PP-DEV。重新实读AGENTS及00/01/02/03/11/12/13/14/15、架构治理与业务回归保护规范、V1.0施工书第5节及治理四件套/测试台账。
- C2-01 CI48780866638、C2-02 CI48782330842均completed/success；后者实际Group1架构及49个Python用例，Groups2–3全模块测试、556登记用例实际结果门禁、真实编译边界负例，Group4主程序及OCR双APK构建、主程序图及无障碍注册、签名/配对哈希校验、产物上传均通过；CodeQL按配置skipped。测试报告artifact16521357470，GitHub清单digest sha256:2d676009f1a4588f3ead626e88b927533cadd3959ac9621d80a89e37fb981920；实际核查job日志和门禁结果，未下载报告ZIP，不声称独立回读哈希或设备验证。
- 从C1-04固定3e3a1043e2c76b2520d17d0ff24c1fcb799d03e8至0613e824，对照两端Git树blob与实际diff，全部变化仅7文件（FreedomApplication.kt、Observation.kt、ObservationTest.kt及四治理文件），生产仅前两文件。原OCR非NORMAL且原transactionId、输入非NORMAL结果、运行ANOMALY+PAGE_ISSUE/ACTION_RESULT+原task/leaf/page的三组外部触发表达均从宿主物理删除，三处原接线仅传原occurredAtNanos；明确faultContext原时刻及原截图reader优先，普通PAGE_SNAPSHOT原独立nodes接线保留。历史树exact/retainPrior原判断同样删除，原不可变历史事实及实际资源移交保留。观察模块唯一submit、observeScene、captureScene各一处，原先取证后日志接纳、截图/节点独立SynchronousQueue、既有加工队列3不变；无逆向生产import、无新增入口/重试/授权条件、无观察返回值驱动业务。Runtime原Unit事实回调未变；其同步等待治理属C3，不能据本批核销。
- 原平台能力完整保留：readFaultScreenshot/readFaultNodes原唯一只读入口、实际授权/连接/初始化/配置及当前目标/真实scope核实、WindowQuery/ScreenshotCapture及普通节点路径与历史页面身份证明不变。宿主仅三处平台读取接线（默认当前截图、明确context截图、独立实时树），不直接查nodeSnapshot，不重复业务owner审批。历史树仅精确供既有脱敏或UNKNOWN独立prior附件，不冒充实时；部分结果、真实缺失、原错误码/时刻/窗口来源及关闭路径保持。原两平台通道、原管线/存储/导出、运行与业务层blob均不变。
- 回归核对：RuntimePageObservationTest原faultEvidenceUsesReadOnlyPurposeAndPreservesPlatformFailureStage、faultCaptureReusesBoundaryStatusWithoutRepeatingPlatformGuard、faultScreenshotUsesCurrentAuthorizedWindowWithoutBusinessPageOrRetry、activeFaultTreeUsesLiveTargetWithoutBusinessWindowOrNodeCache、unknownInvalidationReportsOriginalEvidenceWithoutChangingRecovery、真实scope与普通快照等；AccessibilityQueryTest原faultReadScopeIgnoresContentAndTopologyRevisionButNotActualAuthorization、captureRetainsPurposeSpecificTargetRevisionContract、foreignUnknownAndWrongWindowNodesCannotEnterTargetSnapshot、原预算及不可变树。共核对18项平台相关测试均登记。ObservationTest核对21项证据相关测试均登记：sourceScenePolicyPreservesOriginalScopeAndExactContext、priorSnapshotSelectionPreservesExactMaskAndSeparateHistoricalEvidence保护迁移直接路径；liveFaultNodesAndScreenshotAreDispatchedAndSavedIndependently、captureStartsWhileTriggerLogAdmissionIsStillRunning、explicitAndUnknownCaptureAttemptsSurviveFullLogQueue、rejectedTriggerPreservesIndependentSceneWithoutInventingIncident、busyCaptureRejectsWithoutQueueingOrRetrying、bothBusyCaptureLanesReportOnOriginalTriggerWithoutSecondAdmission、independentScenePartsRequireSamePersistedTriggerAndCompleteNodeTree、unknownEventPreservesPriorNodesIndependentlyOfWaitAndFault、faultFreezesRetainedPriorNodesAndReusesExactPayloadWithoutAbsorbingLaterPages等保护独立通道、原发生点、队列满/拒收、真实父事件/Incident、部分结果、历史/实时区别、忙时不排队不重试。以上均由固定0613e824的全量登记结果门禁验证。A01/A09原verify.py唯一入口、平台读取唯一性、无反向依赖、宿主接入和禁止业务审批检测原样通过。
- 裁决：M04及D01三处旧取证策略已按施工书C2-03完成源码退役与自动化验收，C2阶段PASS；D01为MAIN-OBS-001内退役子项，登记为已核销，不移除尚未完成的MAIN-OBS-001、不新建独立稳定问题编号。C2-03只提交验收记录，生产/测试改动0，Gradle556/Python49不变，无重复机制或额外测试。无需手动重复触发已有相同生产树的专项CI；如文档提交按现有workflow自动执行，仅为新提交门禁。
- 未验证：真实设备截图硬件buffer/bitmap生命周期与实际双通道时序、最终删目录+删必要接线的编译/运行/双APK反证、Main并行成果整合；均保留NOT_RUN/待验收，不冒称正式APK交付。原T14实现锚点待C6等效调整。下一恢复点 C3-02 公共运行层解耦（C3-01已通过，必须保留真实撤权/租约/物理排空与factIssuer；M05/M06/M13/M14/M15、D03及D04条件退役，先核实源端真实同步调用边界，不增加补偿、不机械尾移、不重裁业务）。

## C2-02｜权威平台能力、历史与实时证据边界（CI48782330842 PASS / 设备 NOT_RUN）

- 授权分支 obs/semantic-isolation-20261211，基线 be66baa473afd0c7938657e72e46a05852c6cb70，C2-01 CI48780866638 completed/success，架构、全模块登记回归、真实编译边界、双APK构建及配对发布通过，CodeQL skipped。Gradle555/Python49，C2-01三组原触发条件迁移验证闭合。Main仍42a6b3c7，全部阶段后统一整合冲突；AGENTS及00/01/02/03/11/12/13/14/15、架构治理与业务保护规则已实读。
- 实际正反链：FreedomApplication.installSceneSource及原context闭包→accessibility/api/AccessibilityTypes.kt readFaultScreenshot/readFaultNodes→唯一WindowQuery/ScreenshotCapture及原独立故障槽。平台授权/连接/初始化/配置及目标选择、真实前后scope、唯一实际截图回调/硬件buffer/bitmap裁剪和释放、节点唯一遍历/不可变快照均属原平台，未发现需在本批重建的能力。故障读取不要求业务写权或历史窗口准入，不因页面版本变化拒绝有效当前目标；节点部分成功保留真实已核实子树，实际授权失效仍拒绝。原RuntimePageObservationTest四项平台读取及AccessiblityQueryTest scope/purpose回归实际CI通过。平台源码、权限、线程/槽、业务动作均未修改。
- App两个toObservationScene保留实际类型适配及资源移交：原节点Success/Partial/Rejected原因、节点partial/live及实际时刻；截图原成功图像交给ObservationFaultImage并绑定原close，转换异常关闭成功图像、partial原值关闭（真实ScreenshotCapture只产Success/Rejected），原失败原因/阶段/错误码/时间/窗口来源不变。宿主唯一残余观测专属判断（exact prior及retainPrior）迁至现有ObservationFaultScene.withPriorSnapshot：只消费平台已证明pageVersion、实际window/revision及原不可变prior事实；精确匹配仅供既有脱敏、partial标记保留，不匹配时UNKNOWN保留独立priorNodes，否则不附加；无新查询、无双证据一致性门禁、无新增状态或写入口。不把旧树标成实时，不改变原事件身份。原captureScene中的独立读/加工/拒收/关联/图像finally关闭、忙时原释放均保持不变。
- B05仅在现有ObservationTest新增 priorSnapshotSelectionPreservesExactMaskAndSeparateHistoricalEvidence，验证精确历史、部分树、窗口/页面/起止revision不匹配、无历史、非UNKNOWN不附加历史、真实截图字段不变及懒转换，原unknownEventPreservesPriorNodesIndependentlyOfWaitAndFault改走实际迁移方法且原所有断言保留，真实submit及历史/实时附件关联路径继续保护。Gradle555→556，Python49不变。旧宿主exact/retainPrior条件物理删除，无新生产文件/管理器/线程/队列/重试/补偿；C2-01策略及原普通PAGE_SNAPSHOT路径未改。
- 无完整本地Android构建，继续授权远端CI。真实Android位图/硬件buffer生命周期未在当前设备复验，现有源码审计和自动化不能冒充真机；C2-03已按固定0613e824的实际CI及原回归核销D01，设备缺口独立保留。MAIN-OBS-001保持未核销，C3—C6及最终物理反证未完成。

## C2-01｜三组现场取证触发条件收归观测（CI48780866638 PASS / 设备 NOT_RUN）

- 授权分支 obs/semantic-isolation-20261211，基线 3e3a1043e2c76b2520d17d0ff24c1fcb799d03e8，C1-04 CI48779459657 completed/success，架构、全模块登记回归、真实编译边界、双APK构建及配对发布通过，CodeQL skipped。Gradle554/Python49，C1共性八项迁移验收闭合；OCR专属、C2取证、C3源锁与字段、C4载体、C5/C6保持原批次，未核销MAIN-OBS-001。Main仍42a6b3c7，用户明确全部阶段后统一整合冲突。AGENTS及00/01/02/03/11/12/13/14/15、架构治理与业务保护规则已实读。
- M04/C2-01：FreedomApplication原OCR、输入终态、运行异常三处record.nature/事务/页面/事件种类触发条件全部删除。既有唯一Observation.submit增加可选源发生时刻参数（原事实、非取证命令），在原nodes独立分支后，按原性质判定，优先使用原明确ObservationFaultRequest上下文，否则仅在已有源时刻时由观测判断原三类范围：input.execution INPUT_RESULT非NORMAL；ocr.host非NORMAL且原transactionId非空；runtime.foundation ANOMALY且PAGE_ISSUE/ACTION_RESULT并有原transactionId/taskId/pageIdentity。Runtime fromRuntime的pageIdentity与原pageVersion空值等价，明确故障无上下文不擅自新增默认采集；其他事实、未带源时刻的原调用保持原行为。宿主仅传原时刻及原平台只读适配，明确context时刻/截图闭包优先，原历史树/普通PAGE_SNAPSHOT路径保持原样，D01三处旧条件物理移除候选。
- 原observeScene及双独立实时无等待队列、captureScene先发起再普通事件接纳、Incident后关联、隐私与无伪造父事件、原容量/缺失/忙时合同均未改；不新增入口/模块/管理器/线程/队列/重试或业务准入。C2-02专门核对平台读取、历史树/截图身份与资源关闭等边界；C2-03全量专项验收后才核销D01，不提前宣称设备或物理删除通过。
- B05仅在现有ObservationTest新增 sourceScenePolicyPreservesOriginalScopeAndExactContext，覆盖原输入/有无事务OCR/运行异常范围、正常/无关/无源上下文排除、原身份原时刻、两实际读取、明确截图上下文优先与真实关联；原declaredPageFaultUsesInstalledSceneSourceWithoutSecondCallerReader及两个sourceAnomaly组合改走迁移后的自动触发入口，原断言保留；原explicitAndUnknownCaptureAttemptsSurviveFullLogQueue保留明确故障与未知两场景，再增加迁移后自动异常满队列仍读场景。原源业务及全部门禁不删不弱化。Gradle554→555，Python49不变，CI48780866638实际通过；无完整本地Android构建，继续授权原远端CI。下一批 C2-02，先核实本次CI。

## C1-04｜八项迁移验收与共性旧实现退役（CI48779459657 PASS / 设备 NOT_RUN）

- 基线 98e0af563004d52e12ac84d4d099deddeedc72a5，C1-03 CI48777556232 completed/success，架构、全模块登记回归、真实编译边界、双APK构建签名及配对哈希发布通过，CodeQL skipped。Gradle553/Python49，报告artifact16519793463（GitHub清单digest 029a34f643d2151ab094d6f913f9373533f55508f515c82d1e58a083b3af6c60，未下载实际报告，不冒称回读校验）。按已批准V1.0第4节C1-04实际核对；Main仍42a6b3c7，用户明确全部阶段后统一整合冲突。
- 对比C3-01最终组合 c63a41037f4b07a0d165e84b3065c8c0ffed1d39 至98e0af56共4提交、10个修改文件、生产仅FreedomApplication/MainActivity/ObservationEvent（无生产能力新增，无新文件）。两个宿主原共性直接构造与语义级别结果规则已消失；实际剩余OCR专属构造及三处取证条件分别属于C5/C2，OCR适配相较基线仅复用C1-02字段命名/分组；C3源锁与运行字段、C4事实载体原位保留。ObservationRecord原数据、nature优先级及Codec/Store/Pipeline在C1基线后不变；D02/D05/D06/D09共性旧实现静态无并存，不把OCR或源端必要事实接口列作本批删除。
- M01：原宿主AI/存储/消息/运行/无障碍分类名单、明确故障到既有ObservationRecord.fromAi/fromStorage/fromMessage/fromRuntime/fromAccessibility，原各1接线；B05五族source*Semantics测试实际CI通过，原非故障/未知/异常/明确故障优先合同保留，旧分类退役（OCR专属C5）。
- M02：原上述五族及输入、UI、浮窗级别转换归同一现有构造器；原优先级及容量路径未变；五族、sourceInputSemantics及sourceUiAndFloatingSemantics、既有重要/致命容量回归通过；原宿主共性级别表达退役。
- M03：原五族结果表达同上，运行源四值、合法ABORT/DEFERRED、消息FRAME_EVIDENCE与SEND_UNKNOWN区别及实际身份保持；输入/UI结果由M12/M16接管；B05原语义测试及OcrPreviewScreensContractTest原保护通过；无共性旧结果方法。
- M07：原宿主inRound迁至ObservationRecord成员，原AI、消息、OCR直接3处及fromInput内部1处调用；B05 sourceRoundIdentityRejectsConflictingAndInvalidScopesWithoutInventingOrigin保护原scope/代次/叶冲突、原trace及无live owner；旧宿主定义退役。
- M08：原groupedObservationFields迁至ObservationRecord伴生，AI/OCR原2处调用；sourceFieldGroupingPreservesBoundariesIdentityAndSingleFaultMetric保护16/11属性、分组身份、首组fault/metric、字段可重建及隐私；旧实现退役，OCR长序列特有切段留C5。
- M09：原diagnosticKey迁至同伴生，原AI/OCR2处调用；B05分组及原OCR字段/导出回归保护旧键，旧宿主定义退役。
- M12：原inputObservationRecord迁至fromInput，原3回调直接使用；sourceInputSemanticsPreserveProgressAndExplicitFault及原TextInputTest保护真实计数、身份、等待起止、故障声明/输入业务；原宿主方法及InputStatus import退役，取证与载体分别留C2/C4。
- M16：原MainActivity lifecycleEvent/uiEvent及FreedomApplication.reportFloating保留最薄实际接线，各调用fromLifecycle/fromUi/fromFloating；原HomePage/SettingsMenu/UiHost/FloatingWindowService及SAF真实行为未改；sourceUiAndFloatingSemanticsPreserveActualResultsWithoutDeclaringFaults、accessibilityStateFactsAreAcceptedWithoutWeakeningCredentialProtection及原UI回归通过；原宿主记录构造、MainActivity观测级别/结果import退役。
- 架构：原verify.py唯一入口、观测反向依赖禁令、唯一两宿主、实际运行/无障碍接线负例均未削弱；C1-01由全宿主文字误匹配收紧到真实监听器范围，相关Python A01及真实编译负例CI通过。既有历史v1和退役阈值读取、隐私、OCR导出、AI传输、输入、UI等登记回归在固定98e0af56 CI通过。
- 独立验收缺口：前九项B05源族/身份/分组用例主要核对实际submit及内存事件，任务书还要求实际ZIP，故仅在原ObservationTest新增 sourceSemanticsSurvivePersistenceRestartAndUnifiedExport：实际source构造、唯一submit、真实writer、重启、唯一导出、按原eventId逐项核对性质/结果/级别/原关联/字段及分组、真实等待metric、正常闭环commit、明确故障与隐私拒绝。原历史读兼容和OCR导出用例全部保留。生产改动0；Gradle553→554、Python49不变，不新增文件/管理层。新测试及所有适用门禁已由CI48779459657实际通过。
- 下一恢复点：核实本次专项CI真实报告及新增B05断言；通过后C1共性范围验收闭合，进入C2-01；失败先定位实际断言/夹具/生产语义差异，保留原契约。C2取证、C3源端同步、C4契约、C5 OCR专属、C6物理反证及真机未完成，不提前核销MAIN-OBS-001。无完整本地Android构建；原T14实现锚点待C6按任务书等效调整，未实际删除模拟；不整合Main。

## C1-03｜输入、UI 与悬浮窗观测语义收敛（CI48777556232 PASS / 设备 NOT_RUN）

- 授权分支 obs/semantic-isolation-20261211，基线 28061556f4ddad92631595c2895f0ead80e85cc9，C1-02 CI48773103842 success（架构、全模块登记回归、真实编译边界、双APK构建签名哈希及发布通过；CodeQL skipped），C1-02本批闭合。已完整实读AGENTS及00/01/09/11/12/13/14/15分片、架构治理与业务回归保护规范；Main并行HEAD已到42a6b3c7，用户明确全部C1–C6阶段完成后再整合冲突，本批不操作Main或PP-DEV。
- M12原FreedomApplication.inputObservationRecord整体物理迁入既有ObservationRecord.fromInput；三条原回调传原始InputStatus.name、计数、原scope和明确故障声明，保留原开始/进展/结束、UNKNOWN与失败区分、级别、性质、时间/身份及原取证调用，不移动输入实际执行及未确认状态。M16原MainActivity生命周期/UI和FreedomApplication浮窗记录构造迁至同一现有ObservationRecord.fromLifecycle/fromUi/fromFloating；UI传实际成功/取消事实，原事件名、消息/原因、结果及级别等价。HomePage、SettingsMenu、UiHost、FloatingWindowService、输入生产模块和SAF实际控制、权限、资源顺序未改，不保留原宿主转换副本。C2原取证条件留原处，C4载体不提前精简；无新增文件/管理器/队列/线程/补偿或反向依赖。
- B05现有ObservationTest增加独立输入等待/源端故障和UI/浮窗性质测试各1项，原accessibilityStateFactsAreAcceptedWithoutWeakeningCredentialProtection改走实际迁移构造器、保留其所有真实隐私断言。Gradle551→553，Python49不变，原生产UI与输入测试原样；CI48777556232实际通过。现有旧物理退役脚本锚点已因C1-01变化需在C6等效调整，未假称T14已通过，不在本批扩范围。无完整本地Android构建，继续授权原远端CI。下一批 C1-04 专项验收，不提前核销C1整体或MAIN-OBS-001。

## C1-02｜身份关联、字段命名及分组收敛（CI48773103842 PASS / 设备 NOT_RUN）

- C1-01验收基线 f1b120d383d103f81c57917d171f13e7bf01a956 CI48770487495 success，实际架构、全模块登记回归、双APK构建、签名/哈希及产物发布均通过，CodeQL skipped。两项验收返工闭合，原五组分类/结果/级别迁移通过；M01/M02/M03及D02/D05/D09共性部分完成本批，其他批次不提前核销。
- C1-02（M07/M08/M09）：原宿主inRound、diagnosticKey、groupedObservationFields三个方法的实现从FreedomApplication.kt整体迁至现有ObservationEvent.kt的ObservationRecord成员/伴生方法；原AI/消息/输入/OCR四组inRound调用及AI/OCR两组字段命名和分组接线保持原路径，直接复用，不保留宿主兼容方法。原身份解析、原代次/叶冲突拒绝、trace原值、根闭环STEP、16/11字段限额、分组顺序、首组故障和指标、原字段值及源身份完整保留；原OCR长系列拆段留C5，不新增规则或新状态。
- B05原ObservationTest新增2项独立边界：合法/冲突/非法源scope与原trace，原字段上限、分组顺序及全量字段、唯一故障与指标、真实submit及隐私拒绝。Gradle549→551，Python49不变；原OCR组合测试全部保留，CI_PENDING。Main仍b32d76c668058a8ff4e7c9356e881538306cc28e，独立施工基线保持，整合前须差异审计及完整验证；无本地Android构建，继续授权远端CI。

### C1-01 已验证摘要

- 首候选 1a0f2346c187775f4ef53c36c2549a30503e38c9 CI48769454497 failure，真实失败2项：A01新增反证删除运行层submit但整宿主仍命中OCR的同名record提交；B05新增存储语义测试113行 expected false but true，原报告artifact16514762215 SHA256 a59fadefd3e55a9b612255847d7320587c72d81e6852dd65ef8e758569b59735 回读一致，ObservationTest109项1失败。原Incident契约（ObservationIncidents.kt:174–220）允许同一操作正常后续事实关联已有Incident且不增加故障次数，性质仍NORMAL；并非迁移新增故障。纠正本批新测试的错误预期，保留原类别/级别/结果/身份断言，改为检查同身份关联原Incident ID及原次数、不同身份的容量与任务失败无Incident。不得为了测试改变生产归档。A01将原检测锚点限定在真实运行sink区间，并新增无障碍submit删除负例，原负例全保留。本次不改生产代码、不增测试数量、不删安全检测。Main已移动至b32d76c668058a8ff4e7c9356e881538306cc28e，独立施工分支继续原基线，整合前须差异审计和重新验证；本次未操作Main。

- C3-01共享前置核销：最终组合 c63a41037f4b07a0d165e84b3065c8c0ffed1d39 CI48766493089 success，架构、完整登记回归、真实编译边界、双APK及配对发布通过；CodeQL按配置skipped。C3-01仅共享接纳前置通过，MAIN-OBS-001整体未核销，C3-02/03/04、设备内存/长时及实际故障仍待验证。C1-01从该固定树开始，Main未变；本地完整Android构建环境未建立，继续用户授权分支原CI。
- C1-01候选：M01/M02/M03及D02/D05/D09共性部分，原AI、会话存储、消息、运行、无障碍五组分类/结果/级别迁至现有ObservationRecord伴生构造方法fromAi/fromStorage/fromMessage/fromRuntime/fromAccessibility。原宿主同一调用点只传责任源事实码、明确faultConfirmed、原身份和必要字段；不新增写入口、模块、文件或生产状态，不改原源端故障判定及行为。原AI分组、inRound、diagnosticKey留C1-02，输入/UI/floating留C1-03，OCR特有规则留C5，运行等待/手势/闭环字段及取证条件留C2/C3，均不宣称提前核销。原RuntimeFactOutcome与ObservationResult目前同名四值，fromRuntime按原名字转换并保留ABORT/DEFERRED结果覆盖；源未来新增枚举需同步契约回归。原四类性质的faultConfirmed优先、正常未知结果与UNKNOWN_EVENT区别、消息SEND_UNKNOWN不重复故障、真实frame/终态字段区别不变。
- B05新增5个源族语义真实submit保护，覆盖原各码、级别、结果、明确故障、原身份和重要字段；原测试不删，Gradle544→549。原verify.py两处宿主字面锚点随真实接线迁移，仍要求运行事实映射/submit及无障碍直接提交，不撤销现有唯一入口、依赖、宿主接入、权限和负向检测；A01原文件新增实际宿主及独立移除接线/反向依赖负例，Python48→49。CI_PENDING，未实编不得宣称退役已验收。

### C3-01 已验证历史与剩余限制

- 用户授权独立分支 `obs/semantic-isolation-20261211`，基线 `375b07c8d29fe64fb593ab5ac12ce1b4e8135f0c`、原 CI 48702361443 success；不操作 main 或 PP-DEV。任务书 C1–C6、16迁移/13退役裁决不变。无本地 Android 构建环境，沿用远端原 CI。
- 本次先建立失败基线：`RuntimeObservationContractTest.runtimeStopRestartDoesNotAwaitUnrelatedAdmissionPreparation` 通过原生产 Observation 构造及真实 Clock 接缝在独立普通事件 elapsedTimeNanos 采样暂停，执行真实 PublicRuntimeImpl.stop/start，释放后先核实原代次 STOPPED/新 STARTED/普通事件均 Accepted，再断言停启在释放前已经返回；不改原测试、不新增生产钩子。现有 Pipeline.admit 的 elapsedTimeNanos 位于事件锁内，预期该独立边界断言在未修复基线失败；CI 未取得前不得写为已复现。原 wallTime/Incident 保护继续。此探针不等于 C3-01 整体完成、真实设备故障复现或所有锁已解决。
- 实际失败基线 `854d5c594243fc626098423cd47d49cfb3d6d5e6`，CI 48756433262 failure：架构及两个APK构建 success，CodeQL skipped，发布 skipped；Gradle 实际日志仅新增 B05 `RuntimeObservationContractTest.kt:252` 停启必须在释放前返回的最终断言失败，原事实 Accepted、原代次及新代次先行断言均通过。反证成立，但暂停的是原测试 Clock 接缝在真实接纳临界区中的调用，不能据此认定生产 System.nanoTime 耗时或真机故障根因。原失败探针及全部原断言保留。
- 本次先实施不改变接纳合同的原位收敛：`observation/logging/ObservationPipeline.kt` 原 timelineLocked 唯一入口改为 timeline，锁内仅取得 recent/queue/inFlight/节点在途与待写发布值的同一快照；原去重、序号排序、查询过滤、取最后限定记录及 detached 深拷贝在锁外；resolvePending 同样复用该快照路径并保留 firstSequence 之前的原事实限制。Pending 的已发布 event 使用替换而非修改快照值；无新增状态、文件、入口、锁、线程、队列或补偿。保持原列表优先级、去重顺序、序号、边界及隔离。
- 仍未解决的实际冲突：若直接把 elapsedTimeNanos 移出原事件锁，独立源采样可能与接纳顺序反转；同一重复记录的 firstElapsedNanos 与最后 elapsedTimeNanos 可能违反现有解码合同（ObservationCodec.kt:377），不能改写时间、改变重复接纳容量或删测试来掩盖。原同步接纳精确编码、等待锁及全部已登记源端锁仍待治理。本候选只缩减真实消费者共享临界区，不宣称新增失败探针已修复或 C3-01 验收通过。候选 CI 仍预期保留该已证实阻塞；先核实原保护及无新增失败，不向依赖该契约的正式施工推进。
- 上一候选 `5af895c026d039989d189906bc68eafcf84ea668` CI 48757998856 failure：仅原停启隔离断言 RuntimeObservationContractTest.kt:252 失败，架构及双APK构建通过，未见新增回归。用户选择 A：保留必要的短原子接纳、原回执/序号/容量/重复/时间及安全合同；不再要求人为阻塞必要原子时钟仍能返回。完整JSON编码、真实载荷复制及独立耗时加工移出共享锁。原红基线及原测试历史固定保留，不把生产时钟等同于真实耗时。
- 依据用户批准调整同一B05测试接缝：使用真实二进制附件及原Map读取，在源校验后第二次entries遍历暂停实际载荷复制准备；其余真实运行停启、旧/新代次、三个Accepted及释放前返回断言不变。保留原 Incident/wallTime 用例和所有既有安全断言，不新增用例或生产钩子。当前只改测试夹具，生产仍为上一候选，预期真实复制在锁内阻塞；须核实本次实际红基线，未运行不得宣称复现。随后按A施工，不等待该分支以外的改动。
- 真实附件复制探针固定提交 `811e71b1eb6c3c27100fb33dd9dee774d6fb4d0b`（实际CI结果另核）。本候选保留同一测试源码、全部原回归与原登记数量。C3-01 A生产候选：ObservationPipeline 原验证及合法等待事实消费先行，独立源载荷copy、UUID生成、事件基础字段准备移出事件锁；原共享payloadBytes、真实容量/优先级/拒收、重复合并、终态保留、顺序及实际单调采样在原原子段内保留。ObservationCodec 复用唯一eventFields、Gson标量编码和同一JSON长度遍历，源字符串实际UTF-8编码长度在锁外以一次提交的局部Map准备，最终实际生成字段（受限的ID、时间、序号、等待、周期、重复、载荷状态等）按同一结构计算精确长度；不生产完整JSON行、不持久化尺寸Map、不增加容量/队列/线程/补偿。原16KiB边界及即时INVALID_INPUT不变，原writer仍负责实际JSON及最终Incident关联尺寸校验。B05既有deferredEncodingPreservesExactEventSizeAdmission保留原全部断言，追加固定/生成字段、Unicode、重复/指标/附件等与实际编码字节逐一对照。
- UNKNOWN_EVENT 等待上下文在既有waitLock消费源事实时同时固定，取真实当时叶身份、等待成员及单调时间，不再持事件锁套入waitLock；日志拒收不回滚真实等待生命周期。此处从原较晚接纳时间改为源端观察时刻，避免晚来的无关结束覆盖原事件上下文；保留原WAIT及UNKNOWN回归，需继续增加并发因果、满队列生命周期及精确临界值验证。事件本身单调时间仍在原接纳序号原子段采样，不伪造、不重排。原必要短waitLock及事件原子段并非wait-free。复制提前后单次仍受原源输入6MiB限制，待接纳的瞬时并发拷贝峰值及生产者自身同步成本尚需实测；不增加队列或长期预算。C3-01未核销，C3-02源端运行锁及其他责任源同步治理未开始，不能宣称完整生产非阻塞。
- 原真实载荷反证 811e71b1 CI48760530588 failure，日志唯一失败 RuntimeObservationContractTest.kt:254，即释放前停启返回断言，原三个Accepted和旧/新代次先行断言通过；方案A生产候选 2d702466dd5cdeef7d63eeee8ce62fec684b3ae3 CI48760885937 success，真实原探针源码blob一致，架构、全模块登记回归、实际结果检查、真实编译边界、双APK构建签名哈希发布通过，CodeQL按配置skipped。此为真实修复前后对照，非设备故障复现。
- 本次剩余验收仅在原B05 ObservationTest新增4项独立失败边界，原生产不改、原断言不删、文件数不变，登记Gradle 540→544。exactAdmissionPreservesByteLimitIncludingOneByteOver：实际Gson编码的16383/16384/16385字节源记录真实提交及拒绝，精确字节、实际序号、不占无效序号；delayedUnknownAdmissionKeepsObservedWaitBeforeChildHandoff：真实生产pipeline在UNKNOWN源等待观察之后阻塞独立准备，同时完成WAIT_ENDED和父子交接，核验原等待1250ms、原父身份、后续子等待与过期父上下文隔离；rejectedWaitEndAndStopStillRetireSourceWaitContext：普通容量满后分别拒绝真实WAIT_ENDED及STOPPED，保留重要预留并核验下一UNKNOWN不携带虚假等待、真实损失及序号；concurrentPayloadPressurePreservesBudgetReceiptsAndDetachedBytes：暂停真实Incident writer，8并发2MiB源缓冲提交，检查3接受/5真实预算拒绝、6MiB已接纳载荷预算、非阻塞、脱离源缓冲的持久化字节及释放后的预算清零；记录JVM堆使用采样用于观测，不设新性能阈值。CI_PENDING，尚未运行不得宣称结果。
- 当前内存边界明确：方案A在事件锁前复制载荷，单次源载荷上限6MiB、已接纳及在途写入共享预算6MiB，接纳前多生产者临时副本不计入该预算；8生产者固定负载堆采样只能给该次运行证据，不能证明真实设备峰值、所有并发度下全局临时内存上限或无OOM。不得把已接纳预算当成进程总内存。若要让接纳前副本也共享同一6MiB预算，提前预留可能改变原竞争下的接纳/拒绝顺序，须先技术裁决；本次不擅改合同或加队列。C3-01最终核销及后续C3-02源端锁施工须区分，设备NOT_RUN。
- 实际专项候选 35584e0de9e7e25bce8a30d66d937e331d5e303e CI48763893175 success；架构、全模块回归、登记结果校验、真实禁止依赖编译探针、双APK构建签名哈希发布通过，CodeQL skipped。下载实际Gradle报告artifact 16512305609，SHA256 c68d0ea7f41dc51eef4eabfb2b39217bf9deac87082bf8473757410f3eeee083与GitHub清单一致。ObservationTest XML 104项/0失败/0跳过/0错误，RuntimeObservationContractTest 2项/0失败/0跳过/0错误；四个新增专项真实通过。实际8并发2MiB样本记录heapBefore=97392840、sampledHeapPeak=124131528、heapAfter=124131528、queuedAttachmentBytes=6291456；采样增量26738688字节（25.50MiB），不是全进程峰值或可直接归因于副本的独立分配计数。三接受五真实容量拒绝、已接纳6MiB及实际保存字节、释放后零预算均通过。不得宣称瞬时全局内存仅6MiB。
- 进一步定向核实当前生产载荷拓扑：架构verify.py:677–708唯一submit、App仅FreedomApplication/MainActivity可直接接入，两文件实际全文无attachmentContents赋值；Observation.kt:205–214两个独立单线程现场读取及现有单线程evidenceWorker队列3；273–329实际编码字节、392–405唯一非空附件提交；423–435无实际载荷的缺失元数据直接finish；439–475实际payload仅由已有单证据加工线程提交，忙拒绝先释放image及清除nodes/priorNodes；普通页面节点独立nodeEvidence不占该attachmentContents副本。进程唯一Observation:706–735。故8个二进制并发producer是API压力反证，不是当前生产拓扑；现有实际单路非空附件准备的单次临时复制仍≤6MiB，且不在共享接纳锁；保留原队列容量及资源保护，不为假想额外生产者添加预算预留或新前置。设备峰值和长时负载仍NOT_RUN，未来新增载荷生产入口需重新证明边界。该范围仅当前已审源码，不声称public API任意调用者全局瞬时内存有界。
- C3-01任务书第6.1第一行尚需对实际载荷准备暂停下的真实撤权、新授权及有效执行交接作明确组合断言（原Incident暂停的执行证明继续有效）。本候选仅增强既有RuntimeObservationContractTest.runtimeStopRestartDoesNotAwaitUnrelatedAdmissionPreparation：以真实PublicRuntimeImpl注册原业务接口，先取得旧lease并执行，暂停真实独立载荷复制准备；停止必须撤销原lease，重启在释放前必须完成新授权实际执行。原停启、三个Accepted及代次断言全部保留，追加真实OWNERSHIP_RELEASED/ADMISSION/EXECUTION_STARTED的原根、代次、事务与序号顺序、Accepted；不增加生产钩子、测试文件或用例数。CI_PENDING，原生产树不改；实际通过后才裁决C3-01共享前置并按正式顺序进入C1，不将C3-02/03源端同步治理或设备验证标完成。
- 临时分支只增加原 CI 的自身 push 触发，原测试、构建、签名门禁不变；正式交付不得带入临时触发配置。下一步核实 CI 的实际失败边界，按任务书原位尝试剥离共享接纳临界区非必要加工，保持原容量、序号、等待、隐私和拒绝合同。未通过等效验证不进入 C1–C6 正式交付，不核销 MAIN-OBS-001。

## OBS-07｜公共运行层与事务故障确认治理（候选 CI_PASS / 设备 NOT_RUN / Main 未授权）

- 固定基线 `5e50058895187de3402cc553ba4262ae266146c0`，基线 CI48665437697 success。仅操作已授权独立候选 `obs-07/p1-candidate-20261210`；Main 始终未改，最终验证树 `18ac101c4f6dbe37faaf1c11cdbf5b7e8d6e681a` 比基线领先9个提交、无分叉。本轮经 GitHub 授权接口施工，本地完整 Git 工作区/Android 构建环境因 DNS/工具缺口未建立；不以远端接口代替本地状态核验。
- P1：AB-F01 原查询拒绝及阶段信息保留、AB-F02 末次窗口复核平台异常不降级为正常 STALE、AB-F03 同一已超时查询仍实际持槽且新请求有现成合法性证据时确认故障，普通 BUSY/首次超时/中断/作用域不符不升级；原1500ms等待、物理排空、业务结果及取证槽隔离保留。CI48690112632、48692272682 success。
- P2：AB-F04 可视化结果区分成功、条件不足、取消、超时与异常；超时/异常走原 GestureResult.faultConfirmed，不绕过强制可视化、不改1000ms原期限及派发规则。CI48693053192 success。
- P3：AB-F05/F06/F07 在跨业务准入、轮次结果、通道释放原异常消费处补 CALLBACK_FAILED，不改变匹配、未知结果、交接及物理释放；正常拒绝/null/DEFERRED 不升级。CI48693769208 success。
- P4：C-F01 资料进入完成但原页已稳定确认、C-F02 返回动作完成但原页仍确认、C-F03 私聊稳定无位移故障仅已完成回执、C-F04 评论点击完成但原图未进入评论；原 MISSING/延期/重检/返回/阅读结果不改。CI48694657365 success。C-F05–08 未获准施工，排除。P5反证发现 C-F04 首次观察异图可能误报，已保留原动作窗口与位置、连续观察不符即不确认，不增采样/时间门禁；最终联合 CI48695912248 success。
- 验证：最终候选相对基线22个修改文件，生产12个（+222/-80，净+142）、测试8个（+606/-11）、登记及临时工作流2个（+16/-2）。无新增生产文件/模块/监控线程/时间阈值/补偿，无观测生产文件修改。Gradle 28文件、Python 3文件，明确登记 Gradle 用例488→502，新增14、删除0。架构测试和 source admission 及收尾步骤 success，任务 status 字段仍显示 in_progress 而 conclusion 与 workflow 均 success，保留接口不一致事实；全模块及实际登记结果、编译边界、双 APK、签名/哈希及发布 success，CodeQL skipped。产物主程序16479746786、配套OCR16479921504、测试报告16478803084，关联 SHA 均为最终验证树。
- 取证边界：源码核实 RuntimeFact→FreedomApplication→Observation.submit→Incident/独立节点与截图→导出；obs07DeclaredFaultReasonsUseExistingIncidentSceneAndExportContract 为13种原因码的受控真实归档组件回归，并非真机全链路。资料事务完整入口依赖 Android Looper，无直接新增 JVM 执行覆盖。真实平台查询/手势超时、回调异常、业务执行、节点/截图取得及用户导出 NOT_RUN；未证实根因修复，未核销。
- 待合入候选只在已验证树基础上恢复 Main 原工作流（与基线 blob 一致），并原位更新本检查点及台账；生产、测试、测试登记与通过 CI 的树完全一致，不为纯记录及触发条件恢复制造重复 CI。新交付准备提交本身无独立 CI；取得单独 Main 合入授权后，重新核验最新 Main、无冲突/保留有效变更、正常非强制整合，并核对 Main 实际 CI；真实设备及正式 APK 交付仍按第15节，不提前核销。临时分支在正式验证后清理。

## P2｜公共列表阅读计划连续主动等待上限15秒（正式合入 / Main CI_PENDING / 设备 NOT_RUN）

- 基线 e4826192104f29f92dd30d3f3c08f3a44805e3c1，Main CI48659108130 success；用户明确授权15秒计划等待上限。实际 ReadingPolicy.listPlan 的动态首页120–300秒与个人动态 10000+8000*ln(count/10) 预算均使用1800/1000ms动作占用；原随机动作数下限1和全局有序随机 slack 允许首段、动作间、末段超长等待。详情 verticalPlan/imagePlan 与附近独立节律不在本次列表计划范围，不改。
- 仅原 listPlan 增加15秒生成边界：按最短动作占用推导最低必要次数，原随机数量上限及70/30可选动作偏好保留；每一段随机等待按剩余合法区间直接生成，预留剩余段可行空间，包括最后一段。原总预算、动作占用、正间隔、短预算无法容纳动作时空计划、既有授权及安全等待、过期/收尾均不改。现有生产调用预算和动作时长下可证明每段等待不超过15秒；极端非生产参数若无法覆盖则显式拒绝不合法计划，不冒充可行。无新生产文件、调度器、运行时阈值或补偿。
- 原 B03 用例及断言不改；新增 listPlanBoundsEveryReadingGapAtFifteenSeconds（14种预算各500种种子，首/中/尾间隔、随机性、时长、占用、空计划）。原测试验证70/30偏好与原业务安全；候选 832f09d4af221a65c61b52828e7c09624a70b56d CI48662972057 success（架构、行为全模块、双 APK 构建及发布，CodeQL 按配置跳过）。P1 Main CI48659108130 已通过，P1-04 专项复验和真实设备仍待完成；用户明确授权合入 Main，合入前确认 Main 仍为 e4826192104f29f92dd30d3f3c08f3a44805e3c1，无新分叉；恢复原工作流，其余生产代码、测试及登记与通过候选一致。Main CI_PENDING；不宣称设备验收或正式 APK 交付，临时分支在最终验证后清理。


## P1 观测非阻塞治理 × Main R6 正式合入（Main CI_PENDING / 设备 NOT_RUN）

- Main `a73dcdaee1c8bdeca7f1b3f9fb6a3fe84ecd0be3` CI 48652438578 success；P1-03C `935102ba5b8406b0de9fb097b973a4cddf8a7d30` CI 48656365464 success（行为/架构、双 APK 构建及发布，CodeQL 按配置跳过）。共同祖先 ee3e966bb49307957faed92f1215d3e27013；Main R6 修改会话数据、消息事务及其测试，P1 修改五个观测生产文件及 B05、app 组合测试；生产路径无重叠。以最新 Main 树为基底完整保留 R6，以原始 blob 纳入通过验证的 P1 生产与测试；两个公共治理文件人工合并，保留 R6 记录及新增测试。P1 历次 CI 反证与施工明细固定见 935102ba5b8406b0de9fb097b973a4cddf8a7d30 检查点。
- 原事件队列接收、原 writer 完成 Incident、回执与关联分离、独立节点保留、现场关联完成后原子发布；不新增线程或队列；原源端验证和少量精确编码保留。宿主运行、消息与数据事实转换不消费旧 Incident 回执字段；R6 未变更观测入口。已通过候选的生产代码与测试不做整合期重写。测试台账保留 R6 新增用例、P1 新增 B05 五项及 app 组合一项。
- P1-04 先前 V06/V07 未通过；现候选 CI 已通过真实运行层非阻塞组合测试及原观测回归，整合提交 1d544630f0706aa728027a9f139e75c0f1bc8148 CI48657703857 success（架构、行为全模块、双 APK 构建及发布，CodeQL 按配置跳过）；P1-04 复验仍待执行，实际节点冻结/容量/并发导出及设备未验收事项不核销。Main R6 CI 已通过，原设备缺口保留。用户明确授权合入 Main；合入前远端 Main HEAD 仍为 a73dcdaee1c8bdeca7f1b3f9fb6a3fe84ecd0be3，无新分叉。恢复 Main 原 workflow blob c7625d79f42f3e6a6cdf75d381efb5069450bb27，仅更新治理验证记录，生产及测试源码与已通过整合候选完全一致。Main CI_PENDING，不核销，不宣称设备验收或正式 APK 交付；专项临时分支待正式验证后清理。


## 公共消息 R6 遗漏项收敛（联合 CI_PENDING / 设备 NOT_RUN）

- Main 基线 `ee3e966bb49307957faed92f1215d3ec2957a835`，正式 CI48647519156 success；此前 R1–R5 已合入，原独立及联合 CI 均通过。本次仅补原任务书 R2-02/03、R3-02/03、V01/02/07–09/V14 的剩余可证明事项，不重复 R1–R5。原因：原阶段验收覆盖局部复用与预制草稿恢复，未反查三轮读取中新完成识别成果的实际消费者，也未覆盖真实 worker 从首次生成至保存、修订变化和续发的组合计数。
- R6-01：ConversationData.reconcileLatest 原快速复用将 observation-local rowIndex 当作必要相等条件；实际有序身份、内容及唯一末项证明成立时，按原稳定身份返回新行位置，不枚举完整历史对齐、不改变正文准入、历史歧义、真实相关消息变化、跨会话、未知方向规则。Frame 在确认目标证明作用域和直接会话之前不执行 OCR。仍需新鲜当前页面、最新位置和相关内容证据；无可靠证据时保留原安全采集/对齐，不以节点树相等、同标题或不可见最新内容证明无变化。未将媒体空正文/真实消息变化扩大为可直接复用。
- R6-02：MessageTransaction.frame 原三轮均使用初始 previous.observation/latest；现仅本次有界 frame 调用持有最近有效已完成识别来源及数据所有者已准入结果。页面后续过期不抹除已取得的脱离页面的识别成果；下一轮仍须新鲜截图、相同像素、行结构/方向/区域/作用域、授权等原条件。新部分识别不得继承旧行号准入，只有同一已复用识别证据或本轮实际数据准入才能继续。失败/STALE 批次不提升为有效源；OCR 执行中失效而未产出有效观察的批次仍不可使用。每次独立回执采样从空来源开始，保留两次独立回读；不增加第四轮、等待、缓存系统、数据格式、授权、任务或物理执行入口。完成对齐的事实在页面最终时效复核前记录，避免漏计实际已执行对齐；时效拒绝仍原位生效。
- R6-03：原 B06 preparedDraftSurvivesKnownPageFailureAndRestartWithoutAnotherGeneration 增加行位置变化而稳定身份、上下文及保存次数不变断言；原 A04 completeOcrReuseRequiresExactFreshPixelsAndScope 增加下一轮消费刚完成识别的生产复用分支零调用、STALE 负例。A03 新增 generatedDraftSurvivesDecorationChangesWithoutRepeatedModelClaimOrAlignment（同一个原测试夹具，includeHistory true/false；首次生成后无关节点变化即时续发，以及编辑器暂缺正常返回/新运行代次恢复）：真实 worker、数据所有者及授权/父结果回调；实际草稿保存触发页面变化、首次数据复用后再变化触发原第二轮；断言即时续发模型/认领/草稿/发送均1、前写完整对齐0、原生文字 OCR0；恢复模型仍1、原任务唯一及真实回执确认。平台派发、AI 网络、截图/OCR 为 JVM 受控替身或独立分项测试，不等同真实设备混合 OCR 全链路计数；真实无障碍与两主业务完整设备回归 NOT_RUN。原测试、发送未知、分段、写入失败、父遍历和计数保护不减。
- R6-04：专项工作 HEAD `dab0c89dd3304a0b94d61ba1a7fa3416f38f69b2`，候选以当前 Main 为唯一父提交，联合全仓 CI_PENDING，临时 workflow 仅验证分支；正式推送须独立授权和最新 Main 核验。最终 Main CI/本专项临时分支清理、真实设备复测及原唯一拒绝源定位待完成，不提前核销。

## 公共消息事务 R1–R5 联合候选（CI_PENDING / 设备 NOT_RUN）

- 首次联合 CI48645557401（候选 a81a77b01f4dafccaa5ed954b8b07b79afc91f2c）：架构、主程序/OCR APK 构建成功，B01 测试编译失败：PrivateMessagesBusinessTest.kt:354 错将 SessionSelection.unreadCount 引用在 Decision.Select。仅改为实际 Traversal.selection 的 SessionSelection 并同时断言其原 replyTaskId、原未读数量；保留原断言、全部生产代码和 Main 并行成果。修正候选仍为相对 Main 单提交，完整联合 CI_PENDING，设备 NOT_RUN。
- 施工基线 `a50c8c86386c2fbadbfa2279e8b81bf7337d7dc5`；R5 最新 Main `b14627ded6c42059cb5c490286135551d3e27013`，专项施工 HEAD `5cc0394b465d5f5520743ac5b08a3c42b8138164`。P1–P4 原结果继承；本次 Main OBS-01 等新增观测实现、测试与台账全部保留，唯一文件重叠为测试登记，按 Main 原条目追加 A03 一个既有新增用例。R1–R4 独立 CI 48636252784、48638003531、48640982772、48642108741、48643646747 success；R2 首次 CI48640038745 的 B06 失败系测试使用旧重启前内存实例，仅修正夹具并强化跨作用域断言。
- R1：实际 frame 各次拒绝、OCR 调用/复用原因、历史对齐/数据复用按原事务/任务/页面/采样关联记录；仅被动普通事实，不增加故障触发或业务门禁。原报告草稿保存后 BEFORE_INPUT_UNAVAILABLE 的唯一内部拒绝源未直接证实，原始设备 ZIP 本会话未取得；三轮拒绝及撤权受控回归不等同设备复现。
- R2/R3：数据与操作证据分离；已准入的消息在实际新鲜有序证据、保存链和唯一末项一致时直接复用，不完整枚举历史对齐；部分文字 OCR 复用须原数据准入、同归属、结构/区域及精确像素、无执行故障，保留原覆盖等级；未准入、像素/作用域变化、失败及独立回执继续必要识别。原完整帧复用、发送前真实控制、写前预约、双独立回执及未知只读保留。只在回执阶段计算出站换行确认，无 OCR 候选不启动识别计时。不得以同树代替像素或语义证据。实际设备 OCR、采集与耗时计数待验。
- R4：原 FAILED 草稿经直接历史入口或 enqueue 绑定的原任务别名统一按原基线/投影、授权、认领和分段恢复；不重复 AI，不新建回复任务，缺草稿不再先采集；原输入前缀、已确认段、未知派发、持久化及真实父结果消费保留。A03 originalDraftResumesThroughActualWorkerAndParentReceiptAfterRestart 用实际数据所有者、运行代次、worker、输入和父回调，JVM平台/存储替身，不是物理发送或加密设备证明；R5 同一用例覆盖 includeHistory true/false。
- R5-01/02：实际 app 组装共用 createConversationTransaction/createMessageTransaction；私聊 Generated(count,true,preview)，招呼 Generated(count,false,preview)，均以 replyTaskId ?: taskId 接续；私聊保留原下至上未读和到顶历史补查，招呼保留正常顺序、完成/无回复差异和轮次CAS核销；不变更两个主业务生产源码。动态、附近仅调用既有共享详情/运行/识别能力，不走消息事务。旧分支中直接 FAILED 与别名普通 claim 的分叉已合一，旧部分投影一律复认及非回执换行计算条件退役。保留单一 frame、reconcileLatest、OCR 和发送入口，无兼容旁路。
- 验收矩阵：V01–04/V08/V10：A04 MessageParserTest.completeOcrReuseRequiresExactFreshPixelsAndScope、A03 generationUsesCurrentAuthorizationNotCurrentConversationPage、changedProjectionCannotReuseModelDraftAndPartialTextCannotConfirmSend、PublicTransactionTest.chatIdentityIsIndependentOfComposerAndActualLatestEvidence、B06 latestLocalIdentityUsesOrderedOverlapAndRejectsAmbiguousRepeatedContent；V05/06：原编辑器/按钮与运行层授权/页面回归；V07/V09/V12/13：A03 原草稿恢复组合、B06 preparedDraftSurvivesKnownPageFailureAndRestartWithoutAnotherGeneration、failedDraftWriteDoesNotReportPreparedOrPermitUnstoredDispatch、preDispatchFailureDoesNotRestartModelOrCompleteWithoutReceipt、原回执与前缀测试，AI原网络/响应测试继承；V11 原固定、非文本及无草稿合同保持；V14 B01 historyStartsOnlyAfterOrdinaryTopAndCanSelectAnAlreadyReadVisit 原别名断言、B02 normalTraversalRestoresReadVisitWithoutPrioritySearchOrDuplicateSend 增加父级原任务计数回归，分别与 A03 组合测试支撑，非两主业务完整真机或单一端到端重放。V15 联合全仓CI_PENDING；V16 设备 NOT_RUN。无新增规范、生产文件、持久化格式或调度/补偿。联合候选相对 Main 单正式提交，验证工作流只在独立验证分支；最终 CI 成功且用户明确授权后才更新 Main，不核销。

## 本轮 OBS-01 等待阈值完整退役候选（独立 CI_PASS / 设备 NOT_RUN）
- 基线 `33a5ae1920aee5bc2964adac76089b8230d5fc20`，继承其观测测试同步修正；此前 Main `82232faf3f1a0733eea8309e9faccd5db63bd264` CI48615528106 success。本轮不改规范、正式 workflow、业务执行超时、业务流程、节点编码、容量或附件与隐私机制。删除观测内部等待定时器、兜底计时、主动异常事件及迟发指标；原源端等待身份、真实耗时与 UNKNOWN 上下文保留；只拒绝新 `WAIT_OBSERVATION_THRESHOLD` 提交，历史 v1/v2 记录及归档语义、原归档键兼容保留。
- 首次独立 CI 48625837588：架构、双 APK 构建成功；B05 93 项中 1 项失败（sourceAnomalyPreservesSceneOnceAndPromotesOnlyMatchingConfirmedFault:1647）。测试源端异常缺少 nonSensitiveContentConfirmed，既有取证入口添加 scene_state 后触发既有敏感内容准入；本批仅补齐两个迁移测试的非敏感事实确认，并验证阻塞测试的父事件实际接纳，不修改生产校验或削弱断言。完整复验 CI48627156823 success（架构、全模块测试及测试登记、禁止跨模块编译检查、双 APK 构建及发布检查通过，CodeQL 按原配置跳过）。实际生产/测试候选 `3d1ca80443496d1a83b8f4685a5a126344b5a5df`，验证树 `a941b6157a05bfa845bd9d6cc136cc72c7e895a0` 仅额外改变临时 workflow 触发分支。Main 未合入。
- 回归迁移：旧自主触发断言随授权退役，B05 保留实际等待时长、叶事务/请求身份隔离、源端异常在日志锁阻塞时仍取证、证据父子关联及精确故障提升；替代断言证明等待不派生异常、旧历史可解码、新自主事件拒绝。原正常/未知/异常/故障语义、取证、安全与存储回归保持。独立候选 CI_PASS，不以组件回归代替真机；OBS-03 至 OBS-07 另行治理。

## 本轮 OBS-02 统一语义直接取证闭环（候选组件回归 PASS / 设备 NOT_RUN）
- 在 OBS-01 已通过 CI 的 `3d1ca80443496d1a83b8f4685a5a126344b5a5df` 上核实 `ObservationRecord.nature` → `FreedomApplication` 原事实转换/页面取证请求 → `Observation.submit/observeScene/captureScene` → `ObservationPipeline.submit` → `ObservationIncidents/ObservationStore/ObservationExporter`。NORMAL 即使附带现场请求也不取证；已声明 UNKNOWN/ANOMALY 的页面事实复用独立双读槽，保留真实时间、父事件、缺失原因及各自窗口版本；明确 FAULT 关联 Incident 并冻结；纯 AI/数据类事实无页面请求时只走记录/相应归档。无阈值生成依赖，未新增判断中心或取证入口。
- B05 已有测试证据：declaredPageFaultUsesInstalledSceneSourceWithoutSecondCallerReader、pageAnomalyUsesSharedCaptureWithoutRequiringMatchingEvidence、unknownEventPreservesPriorNodesIndependentlyOfWaitAndFault、liveFaultNodesAndScreenshotAreDispatchedAndSavedIndependently、sourceAnomalyStartsCaptureWhileOrdinaryEventAdmissionIsBlocked、sourceAnomalyPreservesSceneOnceAndPromotesOnlyMatchingConfirmedFault、explicitAndUnknownCaptureAttemptsSurviveFullLogQueue、nonFaultArchivesKeepSeparateOwnersAcrossRestartAndExport、busyCaptureRejectsWithoutQueueingOrRetrying；CI48627156823 全量实际测试及登记检查通过。现有断言足以验证本轮组件边界，不追加重复测试。
- 本轮仅验证及证据登记，生产代码、测试、规范、正式 workflow 均不变，不重跑相同生产树 CI。现场取证成功率、真实设备时机及责任源是否全面声明正确语义未核销；后者归 OBS-07，不在本批补判。Main `a50c8c86386c2fbadbfa2279e8b81bf7337d7dc5` 相对共同基线仅新增 HomePage.kt 独立 UI 变更，最终统一整合需继承并复验，不提前合入。

## 本轮 OBS-03 / OBS-04 保留验证（既有组件 CI_PASS / 设备 NOT_RUN）
- 基线 e3438370a42a8da9c736c42a3acb8d8f66f9df85；沿原 runNodeWriter/persistNodeEvent、store.withNodeStorage/appendNode、makeNodeRoom、retireRollingPart、accountAppend 核实独立节点线程、两锁及容量退役口径。既有 B05 rollingPageSnapshotsKeepOrderBoundCapacityAndExportActualNodes、normalLogAndNodePersistenceDoNotAcquireEachOthersStorageLock、nodeWriterRetainsLatestPendingWhileLogsContinueAndExportKeepsLateNode、ordinaryLogEvidencePressureCannotEvictRollingNodes、nodeCapacityPressureCannotEvictOrdinaryEvidenceAcrossRestart、archiveCapacityEvictsWholeRollingGroupRatherThanOlderCount 等在 CI48627156823 通过。不改生产代码或新增重复测试。16个序列缺口与原留存计数11+2、后续14+2相符，不虚构逐条淘汰身份；实际设备 CPU 影响未证实，保留独立编码。
 
## 本轮 OBS-05 同一未知事件节点附件物理精简（独立 CI_PASS / 设备 NOT_RUN）
- 真机动态归档 seq63 prior-node-tree 与 seq64 node-tree 字节数133794、SHA-256一致；实际旧路径按事件+附件ID保存两份，ZIP同样按附件ID命名。原 Store 复用既有内容哈希载荷：仅同会话、同真实未知父事件、同字节哈希及同物理归档所有者下两种JSON节点角色共享；原事件、附件ID及采集时序不合并，旧文件保持可读，无历史迁移。沿既有冻结、引用保护、容量记账、重启及导出确认清理处理共享载荷；跨归档所有者保留各自必要字节，不新增索引、线程或采集。Exporter 保留原分组，以相同父事件及内容标识统一两个节点角色的ZIP路径，截图和其他附件不变。
- B05 独立缺口新增 unknownSceneNodeRolesShareBytesWithoutSharingArchiveOwnership，检查物理文件、同ZIP路径、原身份、部分冻结、跨所有者独立、重启及分批清理。既有普通节点和正式故障共享及滚动保护保持。候选 `08c96e4ce334a3fefc6bc4c473c9f627d02cbb3f`，CI48633376330 success（架构、全模块测试及登记、双APK构建及发布检查通过，CodeQL按原配置跳过）。验证树 `96b6c16f9d666c7bb79389a2347905b774d06d34` 仅多临时workflow触发分支；Main未合入。

## 本轮 OBS-06 隐私保护边界核实（源码核实 / 既有组件 CI_PASS / 设备 NOT_RUN）
- `accessibility/capture/NodeCapture.kt:12-43,65-80`：目标包及窗口限定、文本显式授权、密码/可编辑/EditText/SET_TEXT及其子树拒读；`observation/api/Observation.kt:490-579`：原普通/现场/历史节点共用编码，排除已知敏感子树，`ObservationCodec.kt:400-414` 屏蔽已识别凭据、邮箱、电话及非法文本。正常标签与普通自由文本（可能含昵称、聊天内容）仍保留，不等于匿名化。结构化日志准入保留非敏感确认、敏感字段/值拒绝，异常不保存原始Throwable消息。
- `ScreenshotCapture.kt:19-130` Android 14+指定窗口、11–13显示区域裁剪，实际授权/目标/范围校验；`FreedomApplication.kt:260-264,525-555` 仅确切旧树供遮盖，默认截图源不带旧树；`Observation.kt:329-355,583-624` 遮盖可见editable/password或可识别敏感文本节点，不匹配时仍按真实截图标识 UNREDACTED，部分树 KNOWN_FIELDS_PARTIAL。截图遮盖不等于全部敏感内容消除；仅由 EditText/SET_TEXT 识别但未标 editable/password 的节点，源端文本已排除，截图遮盖条件未直接覆盖此类标志，属于源码边界差异，未证实真机泄露。旧设备显示区域可能含其他窗口像素，来源如实标识但不保证其他账号/应用内容隔离；不扩大遮盖/采集/准入策略，后续需决策及设备验证。
- `FreedomApplication.kt:255` 应用私有filesDir/observation，Manifest allowBackup=false，原文件并非观测专用加密；`ExportPreview.kt` 提示可能含目标应用内容，`MainActivity.kt:206-230,343-439` 用户选择SAF目的地、哈希回读后才确认消费；ZIP无独立加密，不保证用户所选目的地的后续保密。无自动网络上传路径在本轮核实的统一导出链路中。原保护测试 nodeTextRequiresExplicitRequestAndExcludesSensitiveInputs、foreignUnknownAndWrongWindowNodesCannotEnterTargetSnapshot、faultNodeTreePreservesLabelsHierarchyAndSensitiveFieldBoundary、unconfirmedPayloadAndSensitiveFieldsAreRejectedBeforeQueueing、exceptionCaptureClassifiesWithoutStoringThrowableMessageOrPath、authorizedAttachmentBytesAreVerifiedStoredAndBadHashIsNotAvailable、confirmedExportRemovesOnlySavedPrefixAndItsPayloads 等随 CI48633376330 通过。仅登记，不改生产代码、测试、规范；不声称全面脱敏或真机验收。OBS-07不纳入。

## OBS-01–06 统一整合交付（整合 CI_PASS / Main CI_PENDING / 设备 NOT_RUN）
- 最新 Main `a50c8c86386c2fbadbfa2279e8b81bf7337d7dc5`，共同基线 `33a5ae1920aee5bc2964adac76089b8230d5fc20`；Main独有变更仅 HomePage.kt（blob139e240543de8133a77c7841c15b2e57d06c595d），原blob继承，OBS-01–05代码/测试已通过独立CI，OBS-06仅登记边界。正式workflow及规范保持不变。整合候选 `bb9b2ce859bdaf2c077603205b3a68a8f819ded9`，验证树 `8e903f355500f940574757b59a43850c5244d3e6` 仅临时触发分支不同；CI48635187180 success，架构、全模块回归、双APK及发布检查通过，CodeQL按原配置跳过。交付提交仅同步此治理状态，无生产/测试差异，正常快进Main后核验目标分支CI。设备NOT_RUN、OBS-06策略限制与OBS-07源端覆盖保持未核销；不将工程验证等同真机验收。

## AI-GEN-01 P1–P4 统一整合候选（CI_PENDING / 设备 NOT_RUN）
- 最新 Main 基线 `f4c1fc7b299941dad21255b67cd4a2c11b37d24a`；P1候选 `d7bb5a5bd135b32ee2adf6cfde6cee4c25285172` CI48603246603、P2 `976678d45d842f06c548cedf277bd0ba1502e665` CI48605685496、P3 `aea5c1a29b4788b98ca74fe3840ab71074c6bf32` CI48606684313、P4 `c009a67e06d7db88efbfe90484d75d7eb28a0bd1` CI48608319367均success；上述独立验证不代替整合树验证。Main未改。最新Main独有15提交相对P1起点、10提交相对P2起点；9个非重叠源码/测试文件原blob继承；AI实现及AI测试逐行三方合并无重叠，测试登记保留Main全部现行用例，仅增加5项、迁移1项旧页面取消契约；治理记录原位更新。正式workflow、规范及其他Main成果不变。
- 证据锚点：真机同请求 seq986/987开始及attempt，988前台变化，990阈值21649ms（阈值10000ms、迟发11649ms），995页面不可用、996取消、997等待结束、1000任务失败、1006用户停止；APK提交身份缺失，未证实网络到达及实际响应，未证实调度迟发根因。P1复用现有AI事实出口记录实际传输阶段、累计耗时、取消时已取得元数据；本地写入不等于远端收件。P2退役生成的页面有效性回调，原停止/撤权/代次/配置检查保留。P3原任务加密保存后发DRAFT_PREPARED，输入前原真实页面、投影、编辑器及发送门禁保留；原失败无草稿不盲目重生，已保存草稿按既有检查点恢复。P4仅补timer_entry_delay_ms，原阈值、计时线程、取证、业务控制不变；差值为超期时间中回调进入后的部分，不证明物理阻塞原因。
- 回归映射：A07 transportFactsAndResponseMetadataSurviveCallerCancellation、httpTransportReportsOnlyReachedStages；公共消息 generationUsesCurrentAuthorizationNotCurrentConversationPage 替代旧页面直接取消断言（保留真实撤权）；B06 preparedDraftSurvivesKnownPageFailureAndRestartWithoutAnotherGeneration、failedDraftWriteDoesNotReportPreparedOrPermitUnstoredDispatch；B05 waitThresholdSeparatesCallbackEntryDelayFromMonitorAcquisitionDelay；旧发送保护、原测试及最新Main其他成果保持。全量联合CI及真机待验，未核销。

## P4-08 整合候选 CI 通过后续接 Main 新成果（再次联合验证待执行）
- 前次整合候选 67bd676aecba7689cab489583ca971cb5f345f8d，验证提交 4f8a9be7a2f42261b7277e4eeb6c156bea7ceadd，CI48610236130 success；架构、全量业务回归、双APK构建与发布检查通过，CodeQL 按原条件跳过；15处整合文件已回读核实，V01–V20证据界限与设备NOT_RUN不变。前次验证不代替新整合树CI。
- 验证期间Main推进至 301a93aac1614656129452d179b82e9df0657dfb，CI48610748378 success；新增UI及其测试5文件，与P4变更无交集，原blob完整继承。双亲再整合，不修改其他生产代码或测试，不带入临时workflow，完整联合CI待验，Main尚未合入。

## P4-08 全浏览专项三方整合及回归矩阵（候选 CI_PENDING / 设备 NOT_RUN）
- 当前Main 35dd6c6f11808d58f299fc4275069465f4a7b898，CI48604872502 重跑 success（此前ObservationTest.kt:1140断言失败，未修改观测或降低保护）；P4正式候选 5dab724951a33717b96872a3aecfa0224f862223，P4-06 CI48604151046 success，P4-07仅审计登记；共同基线 d7f94b6b446755b4ae79c3a28ea0c7f0b5513ebd。Main独有18提交、P4独有7提交；双亲整合，11处P4非重叠blob原样继承、4处共享文件语义整合（ScreenBounds公共几何+Main repeatedObservation、检查点双方新记录、台账独立编号、登记双方测试增删）。规范、正式workflow及Main其他成果不变。
- V01–V20逐项核对现有登记测试；以下为受控测试映射及证据边界，不代表本整合树CI或真机已经通过。复用原测试，不机械增加新文件。
| 验收 | 原测试映射 | 证据边界 |
|---|---|---|
| V01 | DynamicFeedTest.nonDynamicRowsUseSwipeAtClickSlot；DynamicReadingTest.personalListUsesOnlyAvailableActionWithoutAddingSlots；NearbyPageTest.noProfileTargetUsesCurrentScrollOrWaitsUntilDeadline | 当前合法滑动 |
| V02 | DynamicFeedTest.unscrollableFeedSelectsLegalCardAtSwipeSlot；DynamicReadingTest.personalListUsesOnlyAvailableActionWithoutAddingSlots；NearbyPageTest.unavailableForwardSwipeAllowsCurrentProfile | 当前合法点击 |
| V03 | DynamicFeedTest.temporarilyUnavailableScrollDoesNotConsumeSlotOrCompleteVisit；DynamicReadingTest.personalClickWaitsForLiveRegionsAndChildResultWithoutConsumingSlot；NearbyPageTest.noProfileTargetUsesCurrentScrollOrWaitsUntilDeadline | 等待/期限 |
| V04 | NearbyPageTest.settledFailedSwipeDoesNotVetoCurrentProfile；DynamicFeedTest.settledScrollUsesCurrentUnchangedViewportForNextSlot | 历史结果非当前权限 |
| V05 | NearbyPageTest.popupGeometryRestrictsOnlyVerifiedLocalRegions | 全遮挡及部分遮挡原目标不放行；部分余域触摸语义NOT_RUN |
| V06 | NearbyPageTest.popupGeometryRestrictsOnlyVerifiedLocalRegions | 连续无遮挡滑动矩形 |
| V07 | NearbyPageTest.popupCloseFailureAllowsSafeVisitAfterPhysicalDrain；popupDisappearanceOrUnavailableCloseAllowsScroll | 关闭失败及排空 |
| V08 | NearbyPageTest.popupGeometryRestrictsOnlyVerifiedLocalRegions；GestureStandaloneTest.compiledTapAndSwipeStayInsideCallerSafeRectangles | 当前安全矩形及受控随机落点；真机NOT_RUN |
| V09 | GestureStandaloneTest.compiledTapAndSwipeStayInsideCallerSafeRectangles；trajectoryBoundsIncludeControlPointsAndEveryStroke | 全轨迹约束 |
| V10 | NearbyPageTest.popupGeometryRestrictsOnlyVerifiedLocalRegions（移动后旧目标失效）；RuntimeAuthorizationTest.finalDispatchRejectsRevocationAndStaleWindowAndIgnoresLateReceipt；RuntimePageObservationTest.coveredEventDoesNotWithdrawNewEvidenceButNewRevisionDoes | 分层受控验证；真实浮窗选择至派发全链及无事件竞态NOT_RUN |
| V11 | NearbyPageTest.popupCloseDoesNotOwnTheRoundDeadline；popupGeometryRestrictsOnlyVerifiedLocalRegions | 到期、遮挡及未排空保护 |
| V12 | DynamicReadingTest.persistentDetailEntryAbsenceReturnsOnlyConfirmedParent；personalEntryMissingControlRechecksAndReturnsLocalFailure | 暂缺及持续缺失 |
| V13 | DynamicReadingTest.commentImageMismatchReturnsWithoutReadingOrWaitingForOldIndex；personalUnexpectedParentReturnsFailureOnlyAfterPhysicalDrain；personalUnknownOrTransientParentDoesNotEndVisit；RuntimeAuthorizationTest.differentMainPageRevokesRootAndChildButUnknownPageDoesNot | 已知局部错误页与异主；实际误入未知/未证实目标页面及异常整链释放合同未闭合 |
| V14 | DynamicReadingTest.personalClickWaitsForLiveRegionsAndChildResultWithoutConsumingSlot；persistentDetailEntryAbsenceReturnsOnlyConfirmedParent；PublicTransactionTest.unknownReturnReceiptRecoversThroughRealRuntimeAndFreshPageControl | 实际归还与未归还 |
| V15 | NearbyPageTest.totalStayExpiresInsideChildWithoutAbortingIt；DynamicReadingTest.personalClickWaitsForLiveRegionsAndChildResultWithoutConsumingSlot | 父子独立期限 |
| V16 | DynamicFeedTest.incidentViewportReplayUsesAvailableCardAfterSettledSwipe；incidentViewportWithNoHistoryUsesSameCurrentCardAndExpires；原P0–P3测试及两份原始结构投影 | 受控回放非设备复现 |
| V17 | NearbyPageTest.oneSwipeOneChildAndRealReturnBeforeNextSwipe；RuntimeAuthorizationTest.closingNavigationRetainsOnlyDeclaredContinuationAndCompletesOnFreshDestination | 原交替及两段收尾 |
| V18 | DynamicReadingTest.personalTabCountAndTerminalMarkersAreScopedToTheActualList；personalListBudgetIsLogarithmic；personalListTimeDoesNotConsumeDetailOrUnconfirmedPageTime；confirmedPersonalListExpiresWithoutLocalListGeometry | 真实标记及独立时钟 |
| V19 | PublicTransactionTest.profileEntryUsesOwnedListAvatarWithoutConversationMessages；capturedProfileIdentityAndDynamicCompletionRemainIndependent；原私聊/招呼全量模块测试 | 共享调用、身份及发送保护；设备NOT_RUN |
| V20 | RuntimeAuthorizationTest.stoppedOrRevokedChildrenCannotReturnOrReacquire；onlyCurrentAuthorizationMaySubmitAndPendingActionBlocksHandoff；establishedChildGestureSurvivesContentButHandoffWaitsForPhysicalDrain；原架构硬门禁 | 撤权及物理互斥 |
- 保留P4-04部分触摸与不可观测竞态、P4-06未知/错误页面异常整链退出合同、P3观测类名美元符号等独立缺口；所有设备行为NOT_RUN，不核销、不冒充正式APK设备验收。整合候选以现有完整CI验证，正式Main只采用无临时触发配置的提交。

## P4-07 全浏览链路交叉核实与退役（静态复核 / P4-08整合待验 / 设备 NOT_RUN）
- 基线 P4-06 57287ce17d150177db529015c688c9b1f5e569ea，验证提交 d3ca9769b352b434a00febcaef2c9d777d365bdc，CI48604151046 success（架构、全量业务回归、双APK构建、发布检查；CodeQL按配置跳过）。最新Main 35dd6c6f11808d58f299fc4275069465f4a7b898，双方共同基线 d7f94b6b，Main独有18提交、P4独有6提交。最终整合重新获取实际HEAD；共同修改的 AccessibilityTypes.kt 与3份治理登记逐项语义合并，Main 独立观测、运行层、UI、AI及其他成果不得覆盖。
- 动态首页 DynamicBrowsingBusiness.advance/execute 仅持120–300秒总预算、时隙、当前卡片及直接子授权；DynamicFeed.regionsFor 的 shape 是选中行的新鲜目标证据，不再作为滚动进展或到期门禁，保留。P0–P3真实结构回归与原父页归还条件仍在；动态首页、个人动态的正向内容区域共享 DynamicContent，未发现需再复制识别或退役的旧滚动全局门禁。
- 个人动态 PersonalDynamicTransaction.execute/finish 持自身活跃列表时钟及子访问结果，双动作择合法方、当前列表几何缺失不暂停已确认页面时间、真实详情独立计时；原动态数量门槛、终止标记、局部失败真实归还及P4-06意外父页失败出口保留。未知页面仍只读重检。
- 附近 NearbyBrowseBusiness.execute/finish 持600–800秒总预算、preferProfile偏好、精确动作/排空及两段收尾；NearbyPage.read/target 保留人物原身份、安全几何与外层列表真实forward；已退役旧readyToSelect成功门禁、广告独占ComponentReturn、遮挡之外的全局阻塞。ScreenBounds.intersect/subtract 已收敛至现有公共坐标值类型，DynamicContent无旧扩展，其他业务复用；本轮不新增工具或通用状态。未证实部分遮挡剩余人行点击语义、真实触摸拦截及不可观测竞态仍NOT_RUN。
- ProfileTransaction.execute/resultFor 持资料访问、ID及直接动态子授权；动态结果失败不伪造整体访问成功，独立已采集ID保留。ConversationTransaction.captureIdentity 仍以原source/目标、真实returnedToParent及当前授权接收资料结果；私聊列表头像入口不浏览个人动态，招呼按现行browsePersonalDynamics规则访问，二者主闭环及发送契约未改。FreedomApplication唯一注册和公共详情工厂在最新Main仍保持，相关三处业务/会话源码与候选blob一致。
- DynamicReadingPage区分普通详情、图片、图片评论、视频的正向结构与安全控件；DynamicReadingTransaction持入口/已进入类型/阅读时钟/图片相邻序号/动作结果，视频直接进入原finish，不新增内容分类。P2评论图序不符只走原合法关闭，不能把同类结构本身当成准确内容ID；误入无法证明目标归属的页面没有新增写权限。DynamicText仍只读调用CaptureRuntime/OCR，不接管生命周期。
- Navigation.read/confirmed/settledTransition/returnToComponent 使用当前叶授权、新鲜源/目的互斥、实际控件、真实回执及返回；运行层 reconcileLocked/currentPageStatus/completeChild/handoffOnPage/actionArea 持唯一授权、新鲜性、排空与异主交接，最新Main对应边界未变化。未知同应用页、非预期已知子页、非目标包不得猜测父页或盲目BACK；缺安全异常整链释放/延期合同及真实证据，P4-06剩余事项不核销，不新增超时。观测 reportPageFact 只发事实，最新Main Observation.kt classCode (L496,502)仍排除美元符号，P3类名缺失独立登记，不改观测。
- 现有B03 DynamicFeedTest/DynamicReadingTest/NearbyPageTest/PublicTransactionTest，A03 RuntimeAuthorizationTest及B04 GestureStandaloneTest保留：P0–P3真实结构、双向合法作业、独立期限、局部遮挡及实际安全矩形、父子真实归还、异主/撤权/未排空、全轨迹安全、私聊/招呼共享调用契约；P4-08在最终整合树上复核全部适用门禁与V01–V20，设备证据缺口单列。P4-07未发现可安全独立追加退役的生产实现，本轮仅登记审计证据，不改生产、测试、规范或正式workflow，不重复施工。

## P4-06 错误页面与异常事务退出（局部候选 CI_PASS / 设备 NOT_RUN）
- 基线 P4-05 638f51cc059d124982b4c9e785ebb921c82e0725 CI48595202455 success；Main 14f5d40cef5fc809b8e5c41c91add591406ee7ee，后续统一整合。AGENTS、00及02/03/04/05/06/07/11/13/14/15、业务回归与持续治理规则已完整读取。
- 已确认 PersonalDynamicTransaction.execute 已建立 plan 后遇原父资料页，旧分支仅暂停活跃时钟；复用 Navigation.confirmed 的新鲜同窗独占父页证据及 runtime.isPageCurrent/completeChild 的当前授权和物理排空保护，真实父页确认后 FAILED/returnedToParent=true，不提交返回手势，不计成功、不新增超时、状态或恢复机制。未知/暂态父页继续原重检。
- DynamicReadingTransaction 已有真实源页异常失败收尾；ProfileTransaction 已有明确身份冲突与当前合法资料页返回；Nearby/Dynamic 根事务只使用已确认列表，runtime.handoffOnPage 对真实其他主业务入口撤销旧链，reconcileLocked 对服务/配置撤权，pendingAction 未排空限制动作及归还；非目标包返回 NOT_TARGET，保留受控等待。未知同应用页面与非预期已知但无法证明本次事务归属的子页没有安全自动返回合同；现有 completeChild(false) 不等于父权已真实归还，Nearby/Dynamic 回调要求 true。未知页面禁止写入及盲目 BACK；是否允许经过明确证据确认的异常整链延期/释放、何种页面可安全返回仍需用户决策及实际页面证据，不以任意时限或假成功解除占权。P4-06 尚未整体核销。
- 现有 B03 DynamicReadingTest 新增 personalUnexpectedParentReturnsFailureOnlyAfterPhysicalDrain、personalUnknownOrTransientParentDoesNotEndVisit；受控当前页/授权模型，非真实设备。原测试不删减。实际未知错误页、物理排空和返回设备行为 NOT_RUN；候选 CI_PENDING。

## P4-05 公共子事务入口与生命周期（候选 CI_PENDING / 设备 NOT_RUN）
- P4-04候选5591ee203b7db3e150950e4cb9adf0b542c12995 CI48593245055 success；Main 14f5d40cef5fc809b8e5c41c91add591406ee7ee（并行观测成果保留，最终整合另验）。原已读规范保持不变；仅施工已授权子事务入口及归还。
- PersonalDynamicTransaction入口tab或安全bounds暂缺、DynamicReadingTransaction入口regions为空时复用Navigation.confirmed已有确认；确认新鲜同窗口源页后再次取当前目标，恢复继续，仍不可用则本次局部FAILED并走原真实父页归还，目标变化null的原失败语义保留；未知页、查询失败、未排空动作不能据此核销。详情内部直接持有原Navigation及ActionStep代替仅转发的ComponentReturn；不改公共接口。
- 个人动态消费详情返回前核实当前真实列表，资料事务消费动态返回前核实原sameProfile；原独立ID、MISSING、已授权子事务自身执行及父任务独立期限保留。附近及动态首页父调用方既有真实归还/失败消费条件已核对，不重复施工。重复未派发但几何有效的重检合同不改；未确认页面持续等待及实际错误归属走P4-06，不新增业务期限或补偿。
- B03新增 persistentDetailEntryAbsenceReturnsOnlyConfirmedParent、personalEntryMissingControlRechecksAndReturnsLocalFailure；原目标改变及暂缺恢复用例使用首次与第二次观测不同的受控样本，原父权归还用例增加未知页不消费；设备NOT_RUN，候选CI_PENDING。

## P4-04 附近悬浮弹窗局部安全与关闭自治（候选 CI_PASS / 设备 NOT_RUN）
- P4-02/03候选ade98a1b39cd92f112313e930438e5fd60808e58 CI48590128447 success；Main d7f94b6b未变，规范与P4-01已读基线一致。重新取得原始“帮我找”弹窗(1).json，394节点，2026-12-05 14:24:48 +0800，SHA256 b025d9e19ff010ee392667f7e27a5dcae59ed40e11c2d4574925917cbb5ff71c；浮层[30,1310,690,1456]覆盖列表[0,156,720,1486]约10.1%，关闭[620,1353,680,1413]；真实列表含ACTION_SCROLL_FORWARD/BACKWARD，三条原正向人物候选不重叠。原始私人节点、坐标以外文本不入库。
- 原两项纯矩形运算由动态扩展移至已有ScreenBounds公共坐标值类型、原实现删除及原动态调用迁移；不复制工具、不加模块依赖、不改架构检测。NearbyPage保持只读，已知当前浮层仅排除相交的人物原目标（部分重叠剩余语义无证据，整条局部不可用）、滑动取实际连续安全矩形；完全/未知遮挡不放行。顶部动态及底部首页控制按当前识别及实际遮挡判断。
- 退役广告关闭独占ComponentReturn及关闭成功全局门禁；复用原物理PendingAction和精确ID、回执、实际排空及新页，连续观察同一浮层一次关闭尝试，未派发、仍存在、证据不全分别如实记录；无结构/文本匹配只记录当前未观察到组件，不推断回执证明关闭。保留原运行层授权、新鲜性、首段窗口修订及后续拓扑守卫、两段收尾及原期限。原手势编译器/校验器校验控制点与全部轨迹，不改算法。
- 既有B03附近测试中新增四项、B04既有手势测试新增一项，台账同步；原弹窗全局禁止断言按用户批准语义迁移，保留未知遮挡及关闭定位、回执、真实子返回/收尾保护。缺真实截图、触摸拦截行为、部分重叠目标剩余点击语义、派发后不可观测无事件变化的实测，NOT_RUN；不伪造真机，后续独立事项继续。候选CI_PENDING。

## P4-02/03 附近首页当前作业能力（候选 CI_PASS / 设备 NOT_RUN）
- P4-01候选37927f1dc95787b5bec672fd9e28f093b9e9a53b CI48588886588 success；Main d7f94b6b未变，规范与P4-01已读版本无差异。原位置收敛 NearbyBrowseBusiness 和 NearbyPage，无新状态、算法、分类器、补偿或目录。历史已结算动作只影响偏好，不是点击许可；未排空、旧页、错误回执、真实子事务尚未归还继续原保护。单动作可用使用该方，无可用动作等待期限，不提前结束或延时。真实外层当前列表明确 forward=false 不提供向上滚动区域，null保留原scrollable判断，不改入场识别、弹窗门禁及两段收尾。新增B03四项并登记；原正常交替、期限内子事务自治、未决回执、两段导航断言保留。待CI，设备NOT_RUN；P4-04未开始。

## P4-01 个人动态合法作业选择（候选 CI_PASS / 设备 NOT_RUN）
- 基线 Main d7f94b6b446755b4ae79c3a28ea0c7f0b5513ebd，整合 CI48585755768 success，Main CI48587193206 success；AGENTS/00及02/03/04/05/06/07/11/13/14/15和业务回归、持续治理规范已完整读取。独立候选 fix/dynamic-page-progress-p4-20261210，不操作 PP-DEV，不修改规范、正式workflow或门禁。
- PersonalDynamicTransaction.execute 在原时隙内以 PersonalFeed 当前正向安全区域及实际动作预算选择；双方可用保留原70/30计划偏好，单方可用执行该方，均不可用等待；无新算法、补偿状态、内容分类器、次数或时间。currentPageStatus/authorizeChild 已排除未决物理动作，继续复用原导航回执、子授权和真实归还。数量对数预算、独立活跃时钟、真实选中页、加载等待、两种真实结束标记不变。
- 现有 B03 两个等待用例的夹具改为两种动作均不可用，保留原未派发、暂缺恢复、回执、子授权及归还断言；新增两项覆盖双向替代、局部失败真实返回、一次时隙及临近到期实际预算，归属同步。候选待 CI；设备 NOT_RUN。P4-02至08不在本批施工。

## RB-01–03 三批整合验证（整合 CI_PASS；Main 交付验证待核）

- 整合候选 `39f060c631ed2d200bd58e6863b59503741e2428`，独立验证提交 `08409421de25e5705f3b8d2a6b600b315d306150`，CI [48604030981](https://github.com/ttiaogou/FRDM/actions/runs/48604030981) success：架构检测、全仓登记回归、真实编译边界、主程序及 OCR APK 构建/签名/证据及上传均通过；CodeQL 按原配置跳过。验证提交与整合候选仅工作流触发分支不同；正式交付沿用原 Main 工作流，生产/测试/资源与通过验证的候选一致。用户已授权合入，Main 自身 CI 待核，真机 NOT_RUN，不核销。

- Main 共同基线 `14f5d40cef5fc809b8e5c41c91add591406ee7ee`；第一批 `e3f5e4a62a0b916996553db2cf142e7659af8270`、第二批 `a569bbb1682f8736f4413fddc52c18d90fb73009`、第三批 `6725d52024f0abef1700b33ffc5368248e8e7003`。三个独立提交均保留；生产、资源、测试与检测器非冲突变更直接复用原 blob；三处共享治理文档保留双方记录，不扩展施工范围。
- RB-01 删除 OCR 无效关闭与未使用局部变量、招呼重复范围校验（配置对象不变量及保存校验保留），原测试补非法持久化数值断言。RB-02/03 范围见下列原候选记录；正式 Main 工作流和规范不变。整合 CI_PENDING，设备 NOT_RUN，不核销，不交付正式 APK。

## RB-02 局部职责收敛：合成节点检查完整退役（候选 CI_PENDING）

- Main 基线 `14f5d40cef5fc809b8e5c41c91add591406ee7ee`；用户授权退役悬浮窗节点可视化，保留悬浮球、原采集与导出、真实手势可视化及统一观测节点证据。独立候选不包含第一批局部精简或第三批个性化。
- 删除 InspectorPreview、InspectorUiContract、专属图标及测试文件；清理悬浮入口、Activity Intent 分支、UiHost 跳转和专属页面引用、12 个专属颜色资源及映射。悬浮菜单仅持有原导出按钮，位置、权限、拖动、闲置贴边、关闭、导出调用不变。
- 用户授权废止的合成示意18项筛选和7项菜单两条契约测试随功能退役，原归属登记同步删除；仍有效浮窗及观测测试不改。无新生产文件、补偿逻辑、规范、门禁或工作流修改。源码与远端差异待复核，候选 CI_PENDING、设备 NOT_RUN，不核销 FLOAT-01，不宣称正式 APK 交付。

## RB-03 个性化功能收敛（候选 CI_PENDING）

- Main 基线 `14f5d40cef5fc809b8e5c41c91add591406ee7ee`。用户授权完整退役高级自定义、独立保存按钮、空状态和本地历史说明；保留六组29项风格及会话存储、30天清理、去重、恢复。独立候选不包含 RB-01/RB-02。
- 原 UI 选项变化直接调用唯一 AiConfiguration.savePersonalization；初始/同值回调不保存，原 worker 串行操作期间显示状态，完成回显实际配置，失败提供重新读取；无新配置所有者、队列或补偿逻辑。原模型配置、密钥、修订检查和下一次 AI 生成消费链保持。
- 旧加密配置 format 1–3 的 custom 不再读取，新写入不再包含该字段；保留原密文、有效风格、密钥准入及原子回读。旧版本程序回退读取新配置未验证。退役仅自定义文本专用安全检查，消息上下文及输出的隐私与安全规则保留。
- 移除 UI 专用公开历史保留天数别名和对应边界检测豁免，实际内部 RETENTION_DAYS/RETENTION_MS、数据路径和测试保持不变。现有 AI 测试保留所有选项/协议/安全等有效断言，退役自定义功能专属断言；增强旧字段不再进入实际请求、无字段读取及连续保存/密钥保护。候选 CI_PENDING、真机 NOT_RUN，不核销 MSG-03，不宣称正式 APK 交付。

## US-00–06 / US-R01–03 观测收敛整合（候选，CI_PENDING）

- 共同基线 bcd778cec3f6d64ccce680d3fe0b339ab13978fc，观测候选 a42e4ee13ccad04d861d097dc540c52232228774 含12个提交，Main d7f94b6b446755b4ae79c3a28ea0c7f0b5513ebd 含14个并行提交；整合仅在原独立施工分支。生产/测试无直接文件冲突，五处共享治理及架构登记合并，双方独有文件保留原 blob，正式 workflow 与现行规范不变。
- US-R01 CI 48585324041 success，US-R02 CI 48587354161 success；US-R03 独立保存的非故障 STEP 不自动损坏正常样本，实际完成、写入丢失、故障冻结及原终态保护不变；明确 UNKNOWN/ANOMALY 的预留现场按原父事件和同一操作证据关联唯一后续确认故障。增强原 B05 两项测试，整合 CI 待验证。
- US-00–06 与 R01–02 阶段记录见 a42e4ee13ccad04d861d097dc540c52232228774 检查点及 Git；保留三类独立归档、统一采集、统计及导出。未知同窗刷新/位移等未证明来源、长期负载、设备实际截图仍待实测，不核销 MAIN-OBS-001，不交付正式 APK。

## P0–P3 三方整合验证（候选 / CI_PENDING / 设备 NOT_RUN）
- 原候选 1b076908da2f19fe2b3730eff527b41fd49e325e，最终P3 CI 48574382941 success；最新Main ea35821768849478612e0b972fc9cb50fc1a7fef（CI48580457047 success）；双方从 bcd778cec3f6d64ccce680d3fe0b339ab13978fc 分叉。保留Main新增7提交和全部其他业务/OCR/门禁变更，合并5处共享文件，P4不施工。整合CI待执行；正式Main CI与真机复测仍待实际结果。

- P3首次候选8913807b在远端差异复核发现注释特殊字符触发替换语义，导致测试文件重复插入旧后缀；该次验证48574084025不作为验收依据。此次基于P2原测试文件重新构造，仅空class解析与两项新测试，原测试逐字保留；生产代码和两份真实投影夹具不变。
## 动态页面驱动 P3（真实故障结构回归 / 候选 CI_PENDING / 设备 NOT_RUN）
- P2验证提交9fa18345c992fc6336f90b4cfe3d3fce7fbcd288，CI48571557722 success；候选基线 7b0d70d15f10a9489492d6005d648022f45f836f，Main bcd778cec3f6d64ccce680d3fe0b339ab13978fc。复核AGENTS/00，前阶段相关规范未变化；仅新增测试、既有夹具目录样本及登记，不修改生产代码、正式workflow或门禁。
- 原《动态(4).zip》事件2076子结果消费成功；2085纵向请求，2089 COMPLETED，2093获取新页，2144观测阈值，2162用户停止。使用normal/attachments/node-tree-0b460b78ce3414751b6e33566af67880f192aaa412b5eda486c77ca2840b88df.json（原文件字节SHA256 329fefd6ceb455df5a8506f8094887d0b4eca79b2531cf6ae81afef4e4fd3077；386节点）和node-tree-75bad39c20bd3e2dba41aad2a939fde5d0ab5065142df9ff199900a21f2debd1.json（原文件字节SHA256 0d40c9e0066e69a69349c90663f0f80b11e1cc509423778df67407292aae8356；390节点）。全部子节点数一致、无truncated；保留树顺序、类/资源ID、屏幕几何、既有夹具所用布尔属性，非标签文本等值代号脱敏，仅保留动态/附近/AI小陌标签；不入库原始日志、截图、私有文字或原始contentDescription。夹具incident-feed-before.tsv SHA256 31a8167bb2291301d6c5e38bc54077c2907a4a8e69af853c077db2bf07fef290、incident-feed-after.tsv SHA256 de8d7251e24dfb4a6ae6ff2ac2774f2e963275e1bc4cbc54f6d4430f5283eed9；传输校验节点数、字符数及FNV一致，远端回读另核。
- 实际可见列表forward true→false，最终候选合法卡片预期slot1；外层ViewPager/隐藏列表仍可滚动，不将它们当当前列表。B03 incidentViewportReplayUsesAvailableCardAfterSettledSwipe / incidentViewportWithNoHistoryUsesSameCurrentCardAndExpires 使用真实投影及注入时间、确定性计划与受控runtime回执，断言回执未到等待、后续合法点击、失败但真实返回结果消费、当前页继续及到期Finishing。原随机计划和预算未记录，不能复现原完整随机历史；原始日志的滚动确有变化，不把P0缺陷定为唯一根因。
- 导出 Observation.kt classCode 不允许$，现场3个标签父容器class=null；原始实时类名未保留，测试解析器空class保持null，未伪造ActionBar$Tab。真实附近入口组件定位不能据本导出证明；原导航/子事务/手势的既有B03、架构、全仓回归继续保护，受控回放不等同真机。候选CI_PENDING，实际平台行为及正式合入待验，不核销。
 
## 动态页面驱动 P2（历史局部条件退役，候选 CI_PENDING / 设备 NOT_RUN）
- P1补充验证提交 69671b650e9512a753c53e72e897baecc1e45f0b，CI 48569254413 success；P2基线 f67170e47daf25d97e2829f132fe2702caa66812，Main bcd778cec3f6d64ccce680d3fe0b339ab13978fc 未变化。AGENTS/00及已读相关规范经差异核验未变，治理及保护契约不改。
- 复核 DynamicBrowsingBusiness 的 pending/selection/flight/ending、DynamicReadingTransaction 的 pending/entered/phase/deadline/returnRequested、PersonalDynamicTransaction 的 entry/scroll/child/ending、runtime.completeChild 和原 ComponentReturn。精确回执、排空、当前证据、逐级父权及实际返回、图片实时边界/原方向等有独立保护职责，保留；P0已退役旧首页视口稳定门禁，P1已解除局部几何对计时、动作偏好的反向控制。
- 两个独立的详情局部活性缺陷：入口已结算、确认仍在原页面时，旧目标局部几何空集合使原稳定确认永不开始，导致子事务不交还父权；删除该局部门禁，保留原稳定来源确认及真实结果，空集合报告 DYNAMIC_ENTRY_TARGET_UNAVAILABLE_AFTER_ACTION，只有正向旧目标证据存在才按原条件确认入口无进展故障。图片评论面板已识别而历史图序不符/未派发时原落入 DYNAMIC_COMMENT_ENTRY_UNCONFIRMED 无限重检；现停止该局部阅读，以原导航确认返回并交付FAILED，不读不确定目标。正常评论计划、未知图序原合同、图序安全及真实归属不变；未知/错误页面仍只读，物理未决仍由原 runtime 阻断写入。
- 已核对详情原局部无进展故障可消费时隙且到期分支有效，不机械删除局部诊断/安全确认。预派发目标临时不可用的原受控重检契约保留（无独立入口期限，持续缺失的调度边界仍为风险，不擅自引入期限）；附近、私聊、招呼的独立实际结果及授权保护不改。本次两处源码缺陷未证明在《动态(4)》末次停滞实际触发。
- 新增既有B03 settledEntryReturnsLocalFailureWhenOldTargetGeometryDisappears 和 commentImageMismatchReturnsWithoutReadingOrWaitingForOldIndex，旧测试原样、归属同步。候选待CI，P3真实节点回放未开始；无新增生产状态、恢复、目录或门禁修改，真机NOT_RUN。
 
## 动态页面驱动 P1 补充（用户批准可执行动作选择；候选 CI_PENDING / 设备 NOT_RUN）
- P1 首批验证提交 9215bd1ebca8c0318578669a1351aefa0bf19e43，CI 48567495808 success；候选基线 55b257d0b90602c7ee7242999e38f774ea67d5ce，Main bcd778cec3f6d64ccce680d3fe0b339ab13978fc。复核 AGENTS/00及前阶段相关规则、05/06安全约束；不改规范和正式workflow。用户明确批准两种作业都可用时维持70/30偏好，只有一种可用则执行该种，两种均不可用则等待页面变化/时间到达；举例广告及直播间无合法动态点击目标。
- DynamicBrowsingBusiness.advance 保留原有限阅读计划、时隙、120–300秒含详情预算、原动作时长及回执/排空；以现有 DynamicFeed 的正向 cards 和当前列表安全滚动区域为动作候选。两种均满足原动作耗时预算时消费原计划偏好，仅一种可执行时消费该作业；不会因不具备计划动作条件而压制另一合法动作。不使用广告/直播关键字、无新识别器/补偿状态/调度器/附加手势；不因授权或派发失败直接换动作；页面归属、加载重检、选中目标重验、真实返回及操作权不变。仅在首页实施；个人动态列表的不同业务契约不顺手变更。原计划已无时隙时按原规则等待到期。
- 旧保护迁移：temporarilyUnavailableScrollDoesNotConsumeSlotOrCompleteVisit 与 completedVisitDoesNotImmediatelyReadmit 的原 forward=false 夹具改为无卡片且不可滑动，保留原等待、非提前结束、恢复滑动、真实到达及释放断言；原单动作可用等待语义经用户明确批准替代。新增 unscrollableFeedSelectsLegalCardAtSwipeSlot、nonDynamicRowsUseSwipeAtClickSlot（既有广告/直播间真实结构夹具移除合法动态行，受控派生样本非本次完整真机节点树）、substitutedSwipeDoesNotExceedOriginalRoundBudget；原正常双可用动作、失败返回、回执/排空及到期保护不改。B03登记同步，P2/P3未施工；实际CI、真机待验证，不核销。
 
## 动态页面驱动 P1（候选 / CI_PENDING / 设备 NOT_RUN）
- P0 验证提交 c3d32162d747305c16c00ced83c7c1146c242eec，CI 48565057478 success；候选基线 ec97517570bb6ca60111eaf8db8a48ecaa7d406f，Main bcd778cec3f6d64ccce680d3fe0b339ab13978fc 未移动。复核 AGENTS、00、02/03/04/07/13/15 及前阶段同基线规范、治理/业务保护契约，不改规范及正式 workflow。
- 真机事件1106 ADMISSION 19:43:28.753 → 2162 OWNERSHIP_RELEASED USER_STOP 19:45:32.008（UTC+8，123.255秒）；根预算120–300秒含详情，未记录随机选值，不能证明到期后未返回。末次列表位移已确认；源码在当前计划为SWIPE且forward=false时等待，后续计划时隙仍按到期推进；无计划/选卡诊断无法断定实际走此分支。DB-02 已批准无底部提前结束，现有 temporarilyUnavailableScrollDoesNotConsumeSlotOrCompleteVisit 验证不可用滑动不消费时隙；不可滑动时改点当前卡片将改变已保护的计划选择语义，需用户裁决，不修改既有断言。
- 确认公共个人动态列表事务原先把 feed 局部几何存在作为活跃时钟条件，已确认选中页却无可读列表时暂停计时。现以同窗口、真实个人动态页面身份与原运行授权/当前页安全保护决定活跃时间；列表缺失仅禁止依赖列表的作业，时间到达可复用原导航返回资料页。保留未知页面暂停、详情期间独立暂停、两个真实结束标记、滚动回执、返回控件/实际到达确认及原结果。新增既有 B03 confirmedPersonalListExpiresWithoutLocalListGeometry，登记同步。详情自身阅读时限、主动态含详情总预算、附近总预算、消息/招呼实际业务结果保护不改。
- 本阶段候选验证待完成；未改变公共阅读算法、概率/时限、授权、观测及手势，原测试不删不改。P1 动态首页动作选择规则待决策；P2/P3 未开始，设备 NOT_RUN。
 
## 动态页面驱动 P0（候选 / CI_PENDING / 设备 NOT_RUN）
- Main 基线 bcd778cec3f6d64ccce680d3fe0b339ab13978fc，CI 48555068075 success。完整 AGENTS/00，相关02/03/04/07/11/13/14/15及治理和业务保护规范；不修改规范或正式 workflow。故障现场 2089 实际手势 COMPLETED，2093 新鲜页面，2144 观测叶进展阈值；两份真实节点树可见行边界变化、当前列表 forward=true→false、无可见 ProgressBar。因此本次实际停滞的具体返回分支尚未证实，不把 P0 的独立源码缺陷冒充唯一根因。
- DynamicBrowsingBusiness.advance 原 pending 先要求 feed 可读、shape变化或第二个稳定样本，才检查120–300秒总预算；原 Pending.shape/stableVersion/stableAt 及旧视口门禁退役。精确回执、UNKNOWN 实际排空、更新后的有效页面、主业务入口归属仍保留；本次已派发占用阅读时隙不计阅读成功，NOT_DISPATCHED 不消费时隙。总时间到达优先于普通列表几何/加载，原 ComponentReturn 附近入口导航及实际到达确认不改。当前列表不可滚动仍属对应动作局部条件；不恢复已退役的首页列表底部结束逻辑。详情、个人动态、附近、私聊及招呼已比较相关等待与收尾链路：详情阅读期限已有到期分支，个人动态活跃预算、附近物理动作/归还子权、消息遍历与发送真实结果保护均不按本次局部滑动门禁机械删除。
- B03 既有 DynamicFeedTest 新增 settledScrollUsesCurrentUnchangedViewportForNextSlot 和 expiredRootWaitsForPhysicalDrainButNotFeedProgress；旧断言不变，归属登记同步。候选静态差异待远端回读、实际 CI 及真机待验证；P1 重点按既有 70/30 有限计划核实滑动不可用时合法点击和自然到期，P2/P3 尚未施工。原始真机隐私附件不入库。
 
## 消息内容语义第七批：唯一裁决权闭环（候选 CI_PENDING）
- 初始 Main 96a2c95b5ee7d64ca9dba53fe8ab245ff6daabd5；当前 Main bcd778cec3f6d64ccce680d3fe0b339ab13978fc，第14分片保留。前三批 CI 48553477329、48555882151、48559148842 success；第四批 CI 48560732987 B05 CAPTURE_BUSY 失败，第五批 c4b26a9b CI 48564969740 success，第六批 ab74a05ad2e3c95cbd47fbe8378dfe197677df2f CI 48572889867 success。第七批以其为基线，在 work/ms-message-semantics-20261210 原处闭环。
- 用户授权：上游一次分类和投影，下游直接消费，不允许重复语义裁决；未知归 UNKNOWN，原有真实图片/表情输出待未来采集，不开展专项测试，不增加识别器或观测机制。
- 已核实 Main 搜索与候选相关源码：三个旧文字占位符仅在分类、拒绝与测试引用，未发现活跃生产者，也无已取得真实历史样本证明必须保留。因此退役三处生产规则，字面内容按实际返回字符处理，不合成描述文字。原持久化 v9 与旧版本兼容、v1/2 无准入覆盖的历史保护保持。未读取用户真机存储，不能证明历史从未包含旧标记；不新增迁移机制。
- 公共 ContentSemantics.Kind.UNKNOWN 及 message.TokenKind.UNKNOWN 统一未知，未分配字符不默认正文；保留 Unicode 15.1 Emoji/Emoji_Presentation 标准属性与文字型字符转换，已知表情/原始无文字和OCR失败的类型及原因分离。已知图片由正向结构确定，不从空结果推断。混合像素空间分离遗留保护保留，取消独立区域文本的额外 keycap/字母条件；未来真实引擎输出注释保留，不扩展空间推断。
- ConversationModels.qualifiedText 直接消费上游明确 TEXT 及非 NONE 投影覆盖，退役 Quality/置信度存在/字符语义/占位字符串准入；保留方向、上下文2000字上限、非空及非法控制/代理字符保护，质量分数仍作为诊断及独立身份对齐事实。公共消息事务与数据精确预览按原始内容和已提供类别/投影消费，已知非文本正常结束不再叠加质量门槛；未知方向、稳定身份、真实未读边界、发前发后回读/哈希、去重及操作授权不变。
- AI唯一生产调用者为公共消息事务；AiProtocol.safeText 只校验非空、容量与非法控制/代理字符，不再自行判断字母/数字/符号类别、表情、占位符或归一化正文空白；原隐私过滤/脱敏、风险判断、请求/响应协议、安全及模型调用状态均保留。直接接口不再作为非文本分类器，原有相关断言迁移到消息解析/事务隔离测试；实际 AI 调用输入仍为已准入文字投影。
- 测试登记改名映射：standaloneOcrSymbolsAndUncertaintyMarkersCannotBecomeVerifiedWords → knownSymbolsAndUnknownCharactersUseOnlySharedClassification（保留已知非文本排除、未知字符、混合保留文字，旧字面标记不特殊处理）；partialCoverageDoesNotAuthorizeUnknownDirectionMediaOrMissingProof → admittedProjectionDoesNotRejudgeQualityConfidenceOrCharacters（保留无准入、方向、非文本与真实格式拒绝，明确允许已准入无分数及不同质量）；invalidLatestMessageAndUnsafePlaceholderNeverReachNetwork → invalidLatestMessageAndMalformedTransportNeverReachNetwork（保留角色、空、非法控制、代理字符及容量负例）；原 parserAdmittedTextIsNotReinterpretedAndPrivacyChecksRemainAtProviderBoundary 强化实际请求透明消费和隐私负例；原消息未读测试补充无分数投影。保留全部测试归属及其他保护，无新文件；自动化为合成组件回归，不冒充真机OCR。
- 本批不新增模块、依赖、生产文件、识别器或采集，不修改观测/规范/Main/正式 workflow。候选 CI_PENDING、真机 NOT_RUN、真实图文输出规律待后续采集，MSG-02 不核销，不正式交付APK。

## OBS 主分支 CI 回归修复（候选 CI_PASS / T14_PASS；Main CI 待复验）
- Main 基线 a0f36b6536b3d90cb8054cf4b28d39574f3d57de，CI 48532527491 行为组149103329082：87项观测测试中1项失败，blockedEvidenceProcessingDoesNotDelayCaptureAndPressureIsReported 第1130行采集开始latch超时；架构、双APK通过，发布跳过。上次候选CI成功不能替代本次失败。
- 源码确认两个采集执行器为SynchronousQueue零排队，parent.join()也可能令工作线程WAITING；原测试仅判断WAITING，无法证明已经回到getTask待接收下一任务，可能误触发合法忙拒。相同夹具代表性留存测试同步修复。原CI未记录失败时线程栈/具体轮次，具体竞态调度待复验，不冒充确定现场证据。
- 仅调整既有B05两项测试的空闲等待条件为executor getTask栈且WAITING，原超时、采集次数、处理队列压力、证据归属、缺失原因、导出计数断言均保留；新增具体轮次和非忙断言。生产代码、门禁、测试归属、正式workflow及其他业务不改。候选78e209bedadd6623e29cd4de6f99aa0e284e0511；验证9eea1e8cb804d9625e04520b2c333b0ff7196edd，仅额外临时workflow。CI 48534218619 success；行为组149109186632原日志五轮受影响两项均BUILD SUCCESSFUL，完整回归证据及11:23:36 OBS_T14_PASS，架构、双APK和发布检查通过，CodeQL按原配置跳过。用户授权继续推进，Main基线未移动；合入时只更新已验证测试及治理记录，正式workflow不改。Main CI以实际合并提交另行核验。V11/V20设备/性能专项仍待验收，不核销。

## OBS 主分支整合（用户授权；候选 CI_PASS / T14_PASS；专项验收未闭合）
- 用户授权将 OBS-G01～G10 与最后两项职责收敛成果合入 Main。合并前 Main 379b02605273befab216a4035fc56ad88ae91fe4，候选 4fcd5ca651071afaf029a149d65fdd0f64e3c87f，领先19提交、落后0，33个变更文件。候选验证提交 70fb021dfa279f39177cecf9c7c0862c331df8f2 与候选仅差临时workflow；CI 48475792561 success，架构、全部已登记回归、双APK、发布检查及T14通过；行为组148910902413实际日志 05:00:55 OBS_T14_PASS，CodeQL按原配置跳过。整合只补治理状态，不改变已验证生产代码/测试；正式workflow、规范、其他分支不改。Main自身CI以实际合并提交另行核验。
- Codex专项验证分支 test/obs-v11-v20-acceptance-20261210，报告HEAD 807015680f3538b3258298a34711f3866784c008；Actions 48482938837 failure，原始日志明确软件CPU模拟不受支持、无硬件加速，模拟器未启动，未执行instrumentation，无真实Bitmap哈希和V20耗时报告。仅环境阻塞，不能证明专项行为通过或失败。临时测试配置不合入。
- V11：节点失败不拦真实截图，Bitmap编码/保存/导出哈希 PENDING；V12现有组件回归 PASS、设备 NOT_RUN；V20原双忙只一次提交等组件回归 PASS，高压实际耗时专项 PENDING（可在JVM独立测试，不依赖Android模拟器）；V17长期设备与平台权限/频控/隐私等设备验收 NOT_RUN。合入不等于核销或正式APK交付，不移出台账，原约束和测试门禁不变。

## OBS 最终两项收敛（候选 CI_PASS / T14_PASS；V11/V20专项待验证）
- 基线 a3d91c34fae0d6fa709e47e873dc648ae8c367bc；Main 379b02605273befab216a4035fc56ad88ae91fe4。上一生产基线 1f5ab6d 的 CI 48472813505 与 T14 PASS 不替代本次验证。按 AGENTS/00/11/12/13/14/15 及治理、业务保护规范施工；不改规范、业务、授权、恢复、平台截图实现、正式workflow、线程数或容量。
- 旧组合取证退役：Observation.installSceneSource 的 nodeReader 必填，ObservationFaultRequest 的单次覆盖仅明确 readScreenshot；captureScene 永远分别派发 SCREENSHOT / NODES，finish 的 part 不再可空，删除同一回调生成两种现场附件及 Incident 完整性对同事件双附件的旧捷径。真实截图的原精确旧树隐私遮盖、未知事件独立历史树、主动节点源、源端实际拒绝/时间/父ID、原唯一编码与归档保持。存储历史组合格式读取及兼容不等于生产组合采集。
- 忙时不再 parent.thenAccept 后在生产者 parent.complete 中执行第二次 finish/submit。原一次触发入队内 scene_state 明确 CAPTURE_BUSY_SCREENSHOT / CAPTURE_BUSY_NODES / CAPTURE_BUSY_BOTH，未执行读取不伪造子事件、时间或附件。已有 captureRequested 与 Incident sceneExpected 保证不把忙当完整；另一通道照常申请、按真实结果留存。原队列满时仍有真实拒绝统计，不保证原事件被接收。无载荷缺失仅在原取证工作线程提交，不占编码队列；有载荷仍走原有界证据加工，绝不新增补偿线程、重试、队列或旁路。
- 测试迁移：原 B05 组合夹具改成两个明确采集源，原双附件断言拆到同一父事件的两条事实，保持历史节点复用、拒绝后真实无父现场、阈值保留、独立采集、处理压力、未知事件历史节点、代表性证据及一次实际读取等契约。busyCaptureRejectsWithoutQueueingOrRetrying 迁移为原触发记录忙、无虚假子事件与无重试；新增 bothBusyCaptureLanesReportOnOriginalTriggerWithoutSecondAdmission 验证两槽实际阻塞、生产者时钟调用仅一次、两次真实读与确切父关联、无忙时子事件、未完整。B05登记同步。现有 JVM/架构/构建/T14 已由 CI 48475792561 验证通过；V11真实Bitmap及V20专项性能实测仍待补齐，禁止为测试新增生产接口、删除有效断言或降低门禁。真机 NOT_RUN，不核销；用户已授权整合。

## OBS 最终验收复核（自动化 CI_PASS / T14_PASS / V11、V20证据不足 / 设备 NOT_RUN）
- 受验生产基线 1f5ab6da02335c040c600298e312d3da300c8000，Main 379b02605273befab216a4035fc56ad88ae91fe4 未移动；验证提交 9ef62e48f368448f1b6f0b529747265e3a06a66f，Freedom CI 48472813505 success，行为组 job 148900990104 实际日志 04:35:29 Required Gradle test evidence passed，04:35:53 OBS retirement reverse scan PASS，04:37:16 删除后保留测试证据通过，04:37:17 OBS_T14_PASS。架构、双APK、发布检查通过，CodeQL按原配置跳过。原规范及正式workflow不改。
- 以下为原任务书20项的组件/受控工程证据映射，不宣称真机通过。B05=observation/test/ObservationTest.kt；A03=runtime/test/RuntimeAuthorizationTest.kt 或 input/test/TextInputTest.kt；A04=runtime/test/RuntimePageObservationTest.kt 或 accessibility/src/test/kotlin/com/freedom/accessibility/AccessibilityQueryTest.kt。
  - V01 B05: scopedActionReceiptPreservesGeometryAndEndsPhysicalWaitWithinEventBudget，断言实际生成坐标、actionId、结束回执、耗时、合法字段预算与编解码；生成坐标不是硬件实际触点。
  - V02 A03: requiresActualReadbackEvenWhenWriteAccepted、observationCallbackCannotChangeVerifiedInputResult，断言未确认不计成功、逐段确认与N+1实际读取；V03 unknownReadAfterAcceptedWriteDeclaresFaultButInitialUnavailableDoesNot、targetLossAndUnknownWriteNeverTriggerAnotherWrite，区分真实异常、未写入、合法取消/目标丢失。
  - V04 B05: waitObservationUsesActualLimitAndDeduplicatesPhysicalAction、inputProgressRenewsOnlyItsOwnNoProgressDeadline、waitThresholdStartsCaptureWhileOrdinaryEventAdmissionIsBlocked，受控时钟及阻塞证据，不声称已复现原20.855秒设备原因。
  - V05 A04: faultScreenshotUsesCurrentAuthorizedWindowWithoutBusinessPageOrRetry，无历史页面/窗口仍申请；V06、V07 A03: explicitFaultSceneCapturesChangedRevisionWithoutClaimingOriginalPage，停止后及迟到故障仍可读、真实业务授权不作为取证审批，平台权限仍须有效。
  - V08 A04: concurrentQueryIsRejectedWithoutWaitingAndPermitIsReleasedOnFailure，原业务截图/业务查询/故障截图/故障树独立有界准入，实际Android并发及频控NOT_RUN；V09 faultEvidenceUsesReadOnlyPurposeAndPreservesPlatformFailureStage，错误码6及阶段原样，真实平台错误仍需设备。
  - V10 A04: activeFaultTreeUsesLiveTargetWithoutBusinessWindowOrNodeCache，实际读、部分树、拒绝及授权隔离。
  - V11 PENDING：B05 liveFaultNodesAndScreenshotAreDispatchedAndSavedIndependently 的截图夹具始终PLATFORM_ERROR，未覆盖节点失败+成功Bitmap经sceneScreenshot编码、附件写入、导出。当前Gradle仅JUnit，非真实Android Bitmap环境；不能以普通ByteArray写入替代实际像素验证。需真机或获准的现有可执行Android图像环境，禁止为测试重建生产图像架构。
  - V12 同一B05双向阻塞用例证明截图失败时节点ACTIVE_CAPTURE及附件AVAILABLE；V13 A03 explicitFaultSceneCapturesChangedRevisionWithoutClaimingOriginalPage 与B05 blockedEvidenceProcessingDoesNotDelayCaptureAndPressureIsReported，实际修订、采集延迟及历史身份分离。
  - V14 B05 blockedEvidenceProcessingDoesNotDelayCaptureAndPressureIsReported、faultCapacityPreservesFirstAndLatestSceneWithExplicitIntermediateRetirement、faultCapacityPrefersClosedArchivesBeforeOlderOpenArchive，实际队列压力、缺失原因、关键留存优先及物理容量证据。
  - V15 B05 fatalEvidenceNeverSealsAsNormalAndRecoveryDistinguishesConfirmedCrash、unfinishedSessionRestoresValidPrefixAndReportsUnknownExit，模拟崩溃事实、原历史与启动恢复，不代表实际系统强杀。
  - V16 B05 failedRoundFreezesItsPriorAndSubsequentRecoveryFacts、sourceRecoveryAndTransactionEndCloseOnlyTheirOwnIncidentsAndLateEvidenceDoesNotReopen，故障终止、普通池物理分离、迟到不复活。
  - V17 B05 normalSessionRollsOldestOrdinaryEventsWithinEightMiB、globalNormalRetentionRollsAcrossProcessRestartsWithoutSessionQuotas、rollingPageSnapshotsKeepOrderBoundCapacityAndExportActualNodes、cycleAdmissionLossIsScopedAndRejectedEndRetiresOnlyItsOwnPrefix、queuePressureMarksOnlyExplicitlyRejectedRootAndCannotCertifyMissingStart、persistedCycleLossCannotReplacePriorSampleEvenWithCleanAdmission，容量压力及归属回归通过，长时设备资源曲线NOT_RUN。
  - V18 B05 exportProducesVerifiedZipWithSingleEventAuthority、exportIncludesVerifiedAttachmentPayloadAndMarksDamagedReference、confirmedExportRemovesOnlySavedPrefixAndItsPayloads，单一ZIP、哈希、历史统计、损坏附件及保存确认；真实SAF设备NOT_RUN。
  - V19 实际T14 PASS：独立worktree删除模块/接入/测试适配，保留其余架构与回归、双APK及DEX反扫；不冒充真机运行。
  - V20 PARTIAL：B05 busyCaptureRejectsWithoutQueueingOrRetrying、captureStartsWhileTriggerLogAdmissionIsStillRunning、storageFailureDoesNotRejectOrBlockEventSubmission 与 A03 observationCallbackCannotChangeVerifiedInputResult，已证实无采集重试、持久化不在业务线程、回调失败不改变输入结果。Observation.captureScene的RejectedExecutionException使用parent.thenAccept，observeScene finally parent.complete 可能在提交线程执行finish(null,CAPTURE_BUSY)并再次pipeline.submit；仅缺失元数据、无图像或磁盘操作，但尚无真实生产者耗时/高压受控证据，不能宣称完全不阻塞。先核实是否需要直接减少同步入队，不增线程/补偿。
- 职责核查：observation 7个生产Kotlin文件；API接线/取证加工、Event事实类型、Codec唯一契约/隐私、Pipeline准入/时序/等待、Incidents关联与生命周期、Store唯一物理留存及Exporter唯一ZIP分别承担必要职责，未发现第二套业务授权或恢复所有者。已退役业务取证审批observationSceneContext、ORIGIN_ENDED主动弃图、frozenRound路由、全局obs_cycle_loss新写入；历史migrateLegacyParts属于原落盘读取升级兼容，缺真实已安装版本证据不删除。可选旧组合读取installSceneSource(nodeReader=null)/captureScene part=null仍被B05夹具使用，生产宿主FreedomApplication 239明确安装两个源；不将测试依赖当生产需求，待逐断言迁移验证后再判断可否退役，不破坏已有效回归或原精确旧树隐私遮盖/UNKNOWN_EVENT历史树。截图独立成功保存与真实设备隐私、平台频控及时间仍未证实。此次仅验收记录，不改生产或测试；不核销，不合入Main。

## OBS-G09 损失归属返工（CI_PASS / T14_PASS / 真机NOT_RUN）
- 固定 Main 379b02605273befab216a4035fc56ad88ae91fe4、整合候选基线 d221a4b9d27b1f2301b0e9993d572f2681320816。复核 AGENTS、00/11/12/13/14/15 分片及治理/业务保护规范；原任务书 G09 要求无关全局损失不得污染完整轮次。源码证据：Pipeline.submit 旧 obs_cycle_loss 加总 queueDrops/invalidInputs/internalFailures/persistenceFailures/storageDrops/nodeProcessingDrops，Store.prepareCycle/noteCycle 比较开始与当前全局计数；源端 FreedomApplication.inRound 和 runtime 原 START/STEP/COMPLETE/ABORT/DEFERRED 已提供精确 kind/id，无需询问业务权威。
- 退役新增事件的 obs_cycle_loss 与存储全局快照比较。原 admission 锁内按实际已接收 START 的 kind/id、原64轮容量记录准入证据；队列拒收、校验拒收及提交异常仅标记明确归属轮次，未追踪或缺失 START 为 UNTRACKED，不伪造 CLEAN；非法节点接线统一计入原拒收统计。生成 obs_cycle_admission CLEAN/LOSS/UNTRACKED，原全局计数/历史检查点保持；历史 obs_cycle_loss 原样读出，不迁移或重判。无归属损失仍在原统计中，但不推断属于任何轮；普通节点滚动和故障独立现场的实际缺失记录保持。
- Store 继续唯一负责实际落盘、Incident、权威终态与同轮分段证明；准入 CLEAN 不代替持久化成功。明确被拒的结束按同一日志队列的下一已接收事实或排空时交给原 writer，精确退休该未完成前缀到普通池，避免占满旧轮次槽；不生成虚假终态、不覆盖旧完整样本。不新增线程、目录、业务状态/超时或恢复条件，不改变隐私、架构门禁、预算及业务。
- B05 在原 ObservationTest 增加3项独立失败边界：实际磁盘样本证明无关/晚到拒收不污染、同轮拒收和缺失开始不替换、终态拒收退休；确定性满队列隔离及缺失 START；真实 Store append 失败即使准入 CLEAN 也禁止替换。测试登记同步，CI 48472813505 success，T14_PASS，真机 NOT_RUN；全局未归属损失不能证明实际来源，历史旧格式仍保留原语义。不核销，不合入 Main。

## OBS-G01～G10 最终整合（CI_PASS / T14_PASS / 总验收仍未闭合）
- 首次整合 CI 48470444859 的行为组另有输入15项中1项失败：原观测回调隔离测试仍断言旧2N读取数，Main已退役每段重复预读，保留初读、每段写前平台比较及写后回读，实际读取为N+1。仅在原测试修正数量并加强逐段回调、确认长度、无伪故障和结果不变断言；不变更生产输入、安全或其他用例。当时另发现G09全局损失污染正常轮次，现见上方返工记录，仍待验证，不核销。
- 首次整合 CI 48470444859 的架构组48项有2项失败：原门禁要求 faultNodes 显式用途分槽，整合时等价嵌套条件失去原锚点。恢复原四类显式单槽选择与共同CAS，业务槽仍由Main的期限线程实际排空释放，故障槽直接执行；未改检测、测试、安全或容量。复验待执行。
- Main固定基线 `379b02605273befab216a4035fc56ad88ae91fe4`；候选 `ba9cfc8caf0a0d0dae3057d91e2454e1c76c1435`，共同祖先 `4c35d88d51f3dd1c8a693068a0b006956074c445`；G10 CI 48469246134 success。33个变更文件：18个观测独有，15个共同变更，保留Main INPUT-01及RUN-INTERRUPT-01。原规范、正式workflow、非观测业务保持；业务查询截止和故障独立采集并存，编辑器授权及原读写保护保留，测试登记合并。真机NOT_RUN，不核销；整合CI及T14待验。

## INPUT-01 分段输入链路专项（组合CI_PASS / Main CI_PENDING / 真机NOT_RUN）
- 正式候选 fix/input-01-convergence-20261209，Main 基线 `d9787769793c896f60e48848c4eaaad6a917ccfc` / CI 48451967945 success。实验分支不合并；D两组有效反证 CI 48453272054、48453288869：全删执行期间调度刷新破坏跨主业务及时撤权，否决。未证明原真机唯一根因。
- C 原责任位置 InputExecution.enter 删除后续段写前重复独立 verify；底层 WindowQuery.accessEditor 保留实际文本精确比较、原首次及每段写后实际回读、分段与停留及取消语义不变。A03 原计数更新至 N+1，并增加下一段写前用户编辑拒绝及已写未核验 BUSY 安全停止断言，登记同步；C CI 48454800038 success。B 候选：原节点最后刷新和祖先查询移至最终授权之前；原 runtime 最终准入锁只保护状态，已准入编辑器调用占用原物理操作互斥槽直到实际返回；停止、撤权不等待，禁止新旧操作重叠，原回执关联原授权。A03 新增阻塞派发、停止/重启及迟到回执回归。B CI 48455886262 success。A候选：原 QueryAdmission 业务查询槽由进程单工作线程承载，外层1500ms等待期限沿用现有整页上限，原轻量50ms和整页遍历限制不变；实际调用及资源回收返回后才释放槽，等待超时/中断使原平台作用域失效，迟到结果不消费，写入结果保守UNKNOWN，不盲重试；真实已派发调用不能强行取消，截图通道保持。A04新增阻塞期限/中断/槽排空与迟到作用域回归。A修正测试泛型后 CI 48457120870 success。状态权限同步读取未纳入本次窗口/节点查询期限。D候选：原单在途页面采集槽承载唯一结果，显式并发调用在4500ms（现有三次平台读取各1500ms）内共享同一次完整观察，完成后重核原代次与当前证据；不重复抓取、无重试，顺序调用保持新鲜采集。调度线程不等待他方采集且原锁内重检实际采集必要性；原跨业务观察/撤权不变。新增A04输入框尺寸变化与同次回读、跨主业务及时撤权、修订失效拒绝三项回归。组合候选 `7b7e216c6b00839f3ec0ea56fde0e810baa3fea5` / CI 48458005822 success（架构、全登记回归、编译边界、双APK构建及发布通过，CodeQL按原配置跳过）。合入前Main仍为原基线，无分叉；本正式提交复用已验证生产与测试blob，恢复Main原工作流，仅补记验证事实，原实验分支不合并。Main CI_PENDING，真机 NOT_RUN。1500ms为业务查询调用方期限，非Android物理调用硬取消；D仅合并同次并发采集，不保证所有平台忙或事件失效消失；真机须验证原输入中断、实际回读/发送及其他共享运行能力，不核销。

## RUN-INTERRUPT-01 公共业务执行边界线程中断隔离（候选 CI_PASS / Main CI_PENDING）
- Main 基线 `4c35d88d51f3dd1c8a693068a0b006956074c445` / CI 48437094632 success。真机导出 freedom-动态1(1).zip：原会话 seq1657 请求导航到附近，1659 派发、1661 导航回执完成，1674 MAIN_PAGE_CHANGED 释放旧权，1675 DRIVER_INVOCATION_ABORTED，1676 附近准入、1677 新调用开始，1678 FATAL UNCAUGHT_EXCEPTION / java.lang.InterruptedException（08:17:10.529 北京时间）；原崩溃栈 Thread.sleep → Navigation.read/confirmed/returnToComponent → DynamicBrowsingBusiness.finish/execute → PublicRuntimeImpl.driveAutomatic → ThreadPoolExecutor。仅登记脱敏事件锚点，不入库原始日志或节点。
- 原责任位置 PublicRuntimeImpl.driveAutomatic：单独捕获 InterruptedException，在原锁内依据原运行代次/根租约判别已撤权取消与仍有效租约异常；前者仅原 EXECUTION_ENDED/CANCELLED/DRIVER_INVOCATION_CANCELLED，后者原 CALLBACK_FAILED/BUSINESS_STEP_INTERRUPTED 明确故障且原执行结束标为 FAILURE。保持 RuntimeException 原处理、finally 原执行槽释放/唤醒/退避、原始关联及中断语义（清理后恢复线程中断标志，由现有 executor 隔离）。不吞掉真正异常，不将中断算成功或业务闭环，不改撤权/动作排空/授权/页面准入/调度、任何业务与公共导航。所有四主业务共用此入口，原子事务局部取消清理保持。
- A03 原 RuntimeAuthorizationTest 新增跨主页面撤权及停止后重启两场景实际线程阻塞中断、同一工作线程续接且无旧中断标志、关联闭合及无伪故障/伪完成；有效租约下意外中断仍报告故障并原租约重检。测试登记同步，候选 d1d5ad55b50c1c924455c7b2228dc8d5d82bef8d CI 48440567861 success（架构、全仓登记回归、双APK构建及发布；CodeQL按原配置跳过）。合入前 Main HEAD 仍为原基线，无分叉；正式交付保持全部生产和测试 blob，恢复原 Main workflow，仅补记验证事实。Main CI_PENDING、真机 NOT_RUN；未修改规范。既有观测 ACTION_RESULT 缺失与崩溃证据留存问题未在本次修复范围内，不核销。

## OBS-G10 性能指标接入（候选 CI_PENDING）
- 基线 G09 `be5e10d4b070f09f00b106e65efcf630337cd6a4`；独立验证提交 `fea7a04e210ce0d8ca3ce1020ed629fb15bd9654` 的 Freedom CI success。Main `379b02605273befab216a4035fc56ad88ae91fe4` 未写入。阅读 AGENTS、00/11/12/13/14/15 分片及持续治理、业务保护规范。
- 复用现有单叶等待身份及单调时钟：同一有效开始/结束事实输出 observed_operation_duration；进度仅更新无进展截止，原起点不重置，缺失/不匹配起点不伪造耗时；阈值实际延迟、现场读取时长复用已有 Metric。AI/OCR复用源端已有elapsed字段，分组只在首组保留Metric。原业务、授权、截止、恢复及日志容量不变。
- 导出清单报告请求时当前进程事件队列深度/高水位/含致命保留槽容量、排队与在途附件字节、最近事件字节、JVM管理堆快照（非Android总进程PSS），原统一ZIP及哈希不变。增强既有B05手势、输入、阈值、导出断言。不新增监控线程、文件或测试文件。
- 补齐普通节点树转换耗时及导出后台读取既有归档容量账（区分正常日志/载荷、滚动节点、故障日志/附件及非滚动节点归档/会话元数据），不扫描磁盘、不新增容量所有者；与请求时进程指标的采样时点明确区分。增强现有节点归档、导出、OCR分组回归；不新增测试文件。尚需验证真实CI、最新Main三方整合、V01–V20、T14、真机验证；性能为现有源端/观测边界耗时，不冒充系统触控或总PSS。CI_PENDING，NOT_RUN，不合入Main，不核销。

## OBS-G09 容量、损失统计与导出治理（候选 CI_PENDING）
- 基线 `686046e6150d34a6d648ad3fe1c92c25d3742692`，G08 CI 48462397099 success；Main 379b026 未写入。阅读 AGENTS、00/11/12/13/14/15 分片及持续治理规范。
- 原 storageDrops 混入普通日志滚动，nodeProcessingDrops 混入正常待处理节点替换，historyEvictions 混入普通节点/普通附件/故障归档。拆分普通日志出现次数、普通物理段、正常样本、待处理正常节点替换和中间场景退休；真实拒收、处理/持久化失败与故障归档淘汰仍独立统计；普通节点替换不再使正常轮完整性失效，实际全局拒收仍保守影响轮，不伪造逐轮归因。现有精确相邻排队聚合与原内容哈希复用继续保留，不盲目合并不同动作/OCR事实。
- 原故障16MiB、192段及全局64MiB预算不增。压力时优先已经结束/历史归档，再释放当前接收归档中间、独占、非固定的实际现场载荷；按证据类型保护已有首次与最近，保留事件时间/结果/哈希、SCENE_RETENTION_LIMIT，原共享引用安全检查及原子记录更新；仍无空间时可淘汰其他活跃归档或拒绝。不存在可释放中间证据、首次/最近过大、段数硬限或导出固定时，不保证最新证据。压力扫描仅在容量不足时，长时真机耗时未验证。
- 导出 formatVersion3 保留统一结构/原哈希验证与确认消费，新增 lostScope/lostProcessSessionId 及 retired；历史 lossCheckpoint 8~10列原值与旧混合口径版本1，新增14列版本2分离口径，均是对应进程累计检查点，当前 lost 为请求时快照，不跨会话求和。
- 新增B05同一归档中间载荷淘汰及活跃/结束归档竞争用例；原节点独立写入、正常完整样本、历史导出兼容与检查点断言增强。没有新线程、目录、存储体系或业务变更，CI_PENDING，真机 NOT_RUN，不合入 Main。下一阶段 G10 性能指标接入与最终整合验证。

## OBS-G08 故障归档生命周期治理（候选 CI_PASS）
- 基线 `00cd03aa57c9ea37033da084d103e97b1bf97f9a`，G07 CI 48460722875 success；Main 379b026 未写入。阅读 AGENTS、00/02/11/12/13/14/15 分片、持续治理及业务保护规范。
- 原 appendLog frozenRound、persistAttachmentsLocked 冻结轮次判定、incidentDirectory 无 Incident 旧目录回落使逻辑结束后正常事实仍物理进入旧故障。统一以当前事件实际 Incident 决定目录，首次故障保留原轮前缀，后续按实际证据引用；真实结束边界独立正常段再按引用冻结，避免吸入无关普通尾段。删除整轮冻结目录隐式保护，保留实际引用及当前写入保护；失败轮保持 INCOMPLETE 不覆盖旧完整样本。
- 原 Incident 所有者、来源恢复/子事务结束/动作释放/根轮结束边界、同批终态、跨归档引用保留；晚到证据继承真实终态，不以旧 OPEN 恢复活跃归档；终态已离开有限时间线且无法证明时保存独立证据，不捏造终态。没有新状态机、目录、线程或业务修改。
- 强化原 B05 failedRound 用例：实际子事务故障与恢复、其他事务普通事实、真实子事务结束、同轮20条普通日志及附件、迟到证据及失败轮完成；逐事件检查物理目录、附件字节与终态，不削弱原正常样本保护。原磁盘预算不变，仍可能受真实容量和时间线裁剪限制；同轮新故障可冻结实际相关历史，活跃归档压力优先级/首末留存及统计留G09。候选 686046e、验证 2c85ada 的 CI 48462397099 success，真机 NOT_RUN，不合入 Main。

## OBS-G07 现场证据保存与崩溃证据恢复（候选 CI_PASS）
- 基线 `8cb2bddb426dd8c7b58d3a931293bd1022561e87`，G06 修复 CI 48458401577 success；Main 并行至 379b02605273befab216a4035fc56ad88ae91fe4，最终整合保留；本阶段不写入。阅读 AGENTS、00/11/12/13/14/15 分片、持续治理及业务保护规范。
- 原 captureScene 按 accepted.captureScene 提前丢弃实际载荷（前2次/每16次），已去除真实采集后的次数筛选，原内容哈希去重与16MiB故障/64MiB总预算不改；仅无实际读取的旧元数据提示仍保留原行为。原单加工队列保留1项普通待处理+2项正式故障额度，处理拒绝记录实际父事件/采集元数据/阶段，保留真实平台失败原因，不另加执行器或采集重试。共享6MiB载荷预算不足时原事件记录实际缺失，存储失败的场景不称成功。
- 明确 CRASH 原统一事件保留同进程有限历史ID，冻结同会话历史节点、日志及已经持久化的证据，原业务身份不改、不推断故障原因；原队列额外一个致命事实保留位置；原200ms fatal-path等待分配50ms已脱离平台的证据处理、150ms原退出等待；不等待新的平台读取。重启原历史扫描输出仍OPEN的归档ID（每会话最多64，超限标记）至现有 startupRecovery，不改变原历史或未知退出的分类。
- 新增B05致命队列保留及载荷压力缺失事实回归；原代表性留存、双向压力、历史节点冻结/重启、未知退出测试强化并保留原安全/业务边界。原磁盘容量仍可能因单归档填满而拒绝最新现场，首末代表取舍/计数统计留G09；事件队列完全满、强制结束进程、实际同步I/O及未取得图像不保证保存；真实Android采集时序与隐私NOT_RUN。候选 00cd03a、验证 90f00ed 的 CI 48460722875 success，不合入 Main。

## OBS-G06 故障现场主动节点树采集（修复候选 CI_PASS）
- 基线 `b3fa90b66e77f5039361c3b321ca805e45d2a051`，G05 CI 48455373449 success；Main d978776 未写入。阅读 AGENTS、00/01/03/11/12/13/14/15 分片与持续治理及业务保护规范。
- 原现场节点只依赖过去正常读取，旧硬检测禁止故障树。按本次已批准职责，原 nodeSnapshot 增加故障用途与当前授权目标选择（无独立 activeWindow 前置），复用唯一根/子节点身份校验、5000节点/64层/1500ms、敏感字段保护及资源释放；业务原读取边界保持。独立单在途故障树槽，不竞争业务查询或截图；实际窗口/修订变化的已验证部分明确 PARTIAL，授权范围失效拒绝。
- 原场景源接入独立实时节点读取，新增一个必要有界无队列节点采集线程；既有截图线程与节点线程同一触发立即分发，各自取得后经原证据加工提交独立 PAGE_FAULT_SCENE/PAGE_PREPRESERVED_SCENE 部分（scene_part=NODES/SCREENSHOT），同一父事件、真实各自采集时间、实际窗口及原因。历史节点不得冒充主动树，既有严格匹配的历史节点仅供原截图遮盖/未知事件历史附件。无新遍历、业务审批、重试、存储或导出系统。复用原有已保存时间线核实同一父事件完整两部分，不将未持久化或部分节点视为完整，不新增索引；超出已有时间线范围时保守不判完整。
- 三项 A04/B05 回归（真实主动节点、双向阻塞独立取证、同父事件已持久化完整性）与原槽测试增强；原架构禁主动树改为必须复用唯一入口、禁止独立窗口查找/截图依赖/旁路，T14 删除接线同步。现有代表性留存、证据加工容量和进程异常恢复由 G07 继续收敛；同步 Binder 可能超出协作预算，真实 Android 并发、时序、截图隐私仍须真机验证。首轮候选 51a5604、验证 78e3f96 的 CI 48457324792 failure：架构与双 APK 构建通过，观测79项1项失败。新增双向独立取证测试漏填非敏感确认，原入口追加 scene_state 后原隐私门禁拒绝，直接转换 Accepted 抛 ClassCastException（ObservationTest.kt:744）。本次仅修正固定非敏感测试夹具及增强准入/Incident/取证断言，不改生产代码、预期行为或安全校验；原独立采集/保存断言完整保留。修复候选 8cb2bdd、验证 d6526cc 的 CI 48458401577 success，真机 NOT_RUN，不合入 Main。

## OBS-G05 统一截图执行链路收敛（候选 CI_PASS）
- 基线 `6fe90d61183685195d34ea9b1180aede82a1ebba`，G04 CI 48453719434 success；Main d9787769793c896f60e48848c4eaaad6a917ccfc 未写入。阅读 AGENTS、00/01/03/11/12/13/14/15 分片、持续治理及业务保护规范。
- G04 仍先通过业务 activeWindow 槽，四次窗口根节点访问路径（选择、独立窗口复核、截图前及后复核）；本阶段在原 captureWindow 同一请求内选择当前实际授权目标，选择时同时核对根所属包及窗口身份，取消独立业务查询和重复前置窗口证明；保留截图后目标身份/几何与真实平台 scope、权限检查。业务截图原区域/授权/前后校验不变。业务查询、业务截图、故障截图分别单在途，互不占用；同一 Android 接口、2秒回调上限、尺寸与真实时间、裁剪、资源释放、平台拒绝不改，不新增线程、轮询、等待队列或重试。
- 强化原 A04 用例：双业务槽占用时故障槽仍可进入、同用途并发拒绝及异常释放；运行回归证明无独立 activeWindow/节点查询，单次实际选择、无历史窗口依赖、平台实际拒绝与无假窗口ID；对应架构检测迁移为同一截图请求内唯一选择、禁止业务前置查询及旁路，保留禁止业务审批/节点旁路/遮挡判断。无新增测试文件或用例身份。候选 b3fa90b、验证 345dd85 的 CI 48455373449 success，真机 NOT_RUN；同步 Binder 调用不由回调2秒强制中止、真实设备截图频率/并发及窗口快速变化后证据可用性仍须真机验证；G06主动节点、G07保存容量待施工，不合入 Main。

## OBS-G04 取证业务依赖剥离（候选 CI_PASS）
- 基线 `9cacc16bd20ad44318465b0eecde270716783848`，G03 CI 48452726898 success；Main d9787769793c896f60e48848c4eaaad6a917ccfc 未写入。阅读 AGENTS、00/01/02/03/11/12/13/14/15 分片、持续治理及业务保护规范。
- 原 runtime.observationSceneContext、宿主截图前后原租约/事务/代次判断及 ORIGIN_ENDED 丢弃全部退役；无有效业务 page/租约/历史 context 亦由唯一平台 activeWindow 与 captureWindow 获取真实当前授权目标，历史窗口/版本仅证明原现场身份与已有节点遮蔽，不限制截图；不搜索其他窗口、不重试、不扩大授权。真实平台拒绝及时间保留。原故障事实不再同步读 platform.status，使用既有历史事实。
- 本次授权替代旧“只使用调用方历史窗口、禁止当前窗口查询”取证契约：原 A04 测试方法迁移至实际目标、无业务快照、停止后、原版本真实性、真实平台拒绝、一次查询和无重试；架构检测保留禁止旁路、目标枚举与独立树查询，同时要求当前窗口唯一查询与禁止业务审批。旧用例归属同步迁移，不删除保护。G05 继续治理 activeWindow 业务读槽竞争和底层重复校验，G06 主动节点树、G07 证据容量待施工。候选 6fe90d6、验证 a32e0ba 的 CI 48453719434 success，真机 NOT_RUN，不合入 Main。

## OBS-G03 等待观测机制收敛（候选 CI_PASS）
- 基线 `a7e670bfd064d9bfdec7a394630e5f24c3160aa5`，G02 CI 48451659014 success；施工前 Main 已并行推进至 d9787769793c896f60e48848c4eaaad6a917ccfc（runtime及治理文件，最终整合保留），本阶段只在连续候选施工。阅读 AGENTS、第00/07/11/13/14/15分片、持续治理及业务保护规范。
- 原等待计时与普通事件入队同锁，已验证源事件在日志入队后才能消费；输入回读事实未参与计时。分离原等待状态短锁，先消费有效源事实，同一原计时器不轮询；输入实际开始、逐段确认、真实结束使用同一请求身份，确认进展更新无进展期限，其他请求/轮询不更新。新增 trigger_delay_ms；观测阈值仍非故障、业务真实超时及恢复策略不改。
- B05 确认真实进展及超时延迟、阻塞普通日志入队时仍能触发场景读；原 A03 增强真实开始及原读写次数保护。未证明真机 20.855 秒延迟的唯一根因；单计时器触发后的同步入队仍可能推迟后续触发，场景源业务锁待 G04，证据容量待 G07。候选 9cacc16、验证 80c0035 的 CI 48452726898 success，真机 NOT_RUN，不合入 Main。

## OBS-G02 故障事实声明与统一触发（候选 CI_PASS）
- 基线 `b81026b8b9736bbdcdf6750e17dcf4ae3d6e4b41`，上一阶段 CI 48450162464 success，Main 仍为 4c35d88。阅读 AGENTS、适用分片、持续治理及业务保护规范。原业务策略、发送安全、等待参数和架构门禁不改。
- InputExecution 的实际写入后 UNKNOWN/未确认及确定内部节律异常在原 InputResult 声明故障；取消、目标丢失、内容冲突、初次不可用不凭状态升级。宿主使用已安装统一场景源立即申请取证，页面 OCR 已声明故障同路接入；普通存储/AI 配置故障仍记录自身 Incident，业务不另建取证体系。
- 共享 MessageTransaction 两业务共同使用：原输入状态的重复 PAGE_ISSUE 除独立前置冲突外退役；发送核验未确认在实际失败位置报告，非存储执行异常在捕获位置报告，原业务结果/重试不改。动态/招呼/私聊/资料/导航已有明确故障源与正常拒绝区分保留；AI三次尝试后的合法本地兜底不等于整体故障。独立导航中断与业务锁问题未在本阶段改动。
- 新增原 InputTest 实际写入未知/初次不可用反证及 B05 默认取证入口实际关联回归；原测试保留。候选 a7e670b、验证 45de446 的 CI 48451659014 success，真机 NOT_RUN；原取证业务依赖与主动节点采集仍待 G04～G06。Main 不写入。

## OBS-G01 本轮观测职责收敛第一阶段（候选 CI_PASS）
- 基线 Main `4c35d88d51f3dd1c8a693068a0b006956074c445`，基线 CI 48437094632 success；完整阅读 AGENTS、00～15 分片、持续治理与业务保护规范。当前仅 G01，不改业务算法、安全校验、规范或事件容量。
- 原宿主 ACTION_RESULT 有14个源属性，带轮次上限11（故障场景需额外 scene_state）；ACTION_GUARD_DENIED 携带重复意图亦超限。原位置按动作 ID 关联请求参数，终态保留坐标/状态/原因/等待结束，遮挡事实保留。InputExecution 仅复用成功回读与现有 InputResult 发布无正文诊断，输入写入/检查/停留、业务结果均不变。
- B05 新增真实轮次预算、原超限反例、等待消费、结果编解码回归；A03 强化实际回读、拒绝与诊断失败隔离测试；T14 仅更新删除实际观测接线的锚点。候选 b81026b、验证 d059cac 的 CI 48450162464 success，真机 NOT_RUN，不合入 Main。

## MT-06 公共消息完整闭环整合（联合 CI_PASS / Main CI_PENDING）
- Main 基线 e1ca6f9203854f00d7aa08fdb4b6db0c01d60645 / CI 48431348052 success；共同祖先 538bb1fc9001171aeeacc4e063b0c1d2f9938cb4，候选 b55156d6fb2034c75e0528ffa0f213a9506e9c05。MT-01 4e1cbec7 / CI 48430459073 success；MT-02 b1466277 / CI 48431618699 success；MT-03 5192ac55 / CI 48432815953 success；MT-04 957e2b62 / CI 48433837549 success；MT-05 b55156d6fb2034c75e0528ffa0f213a9506e9c05 / CI 48435193751 success。规范及治理政策blob相同；保留最新Main图片翻页、实际生成坐标、附近业务及原正式工作流。两侧生产与测试路径无冲突；四份治理/测试登记按职责及用例归属合并，Main未写入。
- 源码反查：公共数据 reconcileLatest 确认候选；消息事务消费 replyRows；原同窗正文锚点门禁、sameVisibleProjection、otherMarker及momo重复摘要/矩形实现已退役；两主业务仍调用同一公共会话/消息事务，资料事务亦被附近业务消费。保留正向消息结构、未知方向拒绝、身份歧义、历史格式兼容、AI固定话术兜底、输入分段及精确检查、写前预约、两次新鲜回读、未知结果自动核验、授权与返回；P11不接入。完整像素摘要只复用同事务上一帧完整OCR结果，发送回执不用复用。静态检查不等于设备行为证明。
- 整合生产及测试文件直接复用已通过候选的Git blob，Main并行生产及测试文件不变；CI仅添加本独立分支push触发，正式合入须恢复Main原配置。联合验证提交 2f1ee32c2c4a80f2418d9ef24a0bdc44b985efe9 / CI 48436196001 success：架构、全登记回归、实际编译边界、双APK构建、签名与产物发布通过。用户授权合入 main；正式提交恢复原 Main 工作流，生产及测试与联合验证候选一致，Main CI_PENDING；真机回复、发送、返回及OCR实际耗时 NOT_RUN；CodeQL按现有配置跳过。既有Main历史检查点保留，MT-01–05施工详细证据见上述固定提交；不核销。

## 图片横向翻页安全与单方向阅读（独立及整合 CI_PASS / Main CI_PENDING）
- 原提交 660c329 CI 48424827553 因测试缺少 HorizontalPagingDirection import 编译失败；仅补齐导入，修复提交 `340e1263c6a456da34d99e64be3562d799b1efbd` CI 48429487892 success（架构、全登记回归、双APK构建及发布通过；CodeQL按配置跳过）。Main 新增 NB-01～05 正式交付 `538bb1fc9001171aeeacc4e063b0c1d2f9938cb4` CI 48429696464 success。保留附近业务全部源码、收尾导航、宿主接线、测试登记及正式CI配置，整合提交 `e125181b581c64d7bd489aa183c6eaf405cac9b4` CI 48430655337 success（架构、全登记回归、双APK构建及发布通过；CodeQL按配置跳过）。用户授权合入；正式交付恢复当前 Main 原工作流 `c7625d79f42f3e6a6cdf75d381efb5069450bb27`，生产及测试与联合验证版本一致，Main CI_PENDING，真机 NOT_RUN。
- 基线 Main `b3343a4822985c16c5c48207b5643c4324e19126` CI 48419780975 success。真机发现最后一张继续向左会进入个人相册，另有横向翻页后意外返回首页；旧日志仅有请求区域，不能确认实际起点。用户批准仅治理横向安全边缘、纵向起点区域、单方向阅读及实际生成坐标观测。
- 原手势编译器仅横向翻页左右保留48dp，交实际视口与原安全区；起始Y取有效区域与屏幕各自35%–65%的交集，结束Y仍小幅偏移；位移至少260px且有效宽度80%，区间不足则沿原拒绝流程。原速度、曲线、授权与连续指针不改。公共图片计划保留数量比例和时间计算，优先未读侧较多方向，等量随机一次，不反向重复；实际序号边界禁止越界，非预期变化停止翻页，未派发及无进展的原时间槽保护保留。数量不足不补偿，剩余时间不延长。
- 原 GestureResult 由执行者提供真实生成命令首末端点（包括连续段），原 runtime ACTION_RESULT 关联动作ID，宿主现有观测属性写入 generated_gesture_start_px/end_px/dx_px；未生成则无值，生成不代表派发或系统触控实测，按原结果区分。不新增日志、业务接口或状态机。
- B04 新增横向编译器两方向、边缘/中段/最小位移/不可用区域回归，原物理回执与连续段回归核验端点；B03 原唯一图片数量断言加强单方向与不重复，新增真机序号边界组合回归；A03 原回执关联测试补坐标透传。测试登记同步，独立及联合 CI_PASS、正式 Main CI_PENDING、真机 NOT_RUN。未修改规范，临时 workflow 不进入 Main。

## NB-05 附近独立业务整合与退役反证（候选 CI_PASS / NB_RETIREMENT_PASS；Main CI_PENDING）
- NB-01 至 NB-04 各阶段 CI 成功，最终 NB-04 a464f947e4a7626341f0ec2ea0a93fc99d4c6314 / 48423199891 success（CodeQL 与正式发布按临时分支配置跳过）。Main b3343a4822985c16c5c48207b5643c4324e19126 相对共同祖先新增20个提交；逐文件三方整合，保留其运行层、动态业务、阅读、无障碍及观测更新与规范，未写 Main。
- 退役反证在独立 detached worktree 删除附近目录、宿主接线、构建及测试登记；保留公共资料及收尾导航能力、其他业务和既有保护，执行架构、全部剩余登记回归及真实 APK/DEX 反查。完整整合候选 4ab4716d873488b43c45086651124cf6553ad978 / CI 48424672274 success，实际日志 NB_RETIREMENT_PASS（job 148735078540）；架构、全登记回归、双 APK 构建、产物校验通过，CodeQL 与正式发布按临时配置跳过。用户明确授权一次性合入；正式候选以当前 Main 为唯一父提交，生产与测试不变，恢复 Main 唯一 push 触发、移除临时退役步骤、保留正式附近测试与构建登记。Main CI_PENDING，真机 NOT_RUN，不核销。

## NODE-R3 导出与普通节点滚动解除反向限制（原候选与整合 CI_PASS / T14_PASS；Main CI_PENDING）
- 基线 Main `e2abdcd6e142e0f6e4f2b9654fcd9d4575c8bfbb`，NODE-R2 候选 CI 48415147101 success，正式 Main 已推进（Main CI 48415945845 success）。已阅读 AGENTS、00/01/03/11/12/13/14/15及持续治理和业务保护规范；不修改规范、业务、采集、独立存储配额及统一ZIP协议。
- 普通节点选定事件分片复用现有 Part 只读句柄；选定的不可变节点载荷按实际源文件共享只读句柄，导出两遍校验都从选定句柄读取，滚动删除后仍能读取原字节，禁止回退到新文件。原普通节点滚动不再受会话级pin限制；原日志/Incident pin保留，故障归档及数据隐私契约不变。单一生产导出，选定普通节点最多32记录/4MiB；已unlink但尚打开的原文件由系统临时保留至导出关闭，最多另占原选定4MiB，不增加滚动配额/持久化副本/队列。成功、失败、取消及初始化异常均释放。
- 导出确认仅按实际导出的节点ID及原归档组清理；导出后提升到新Incident的节点不被早先normal导出消费。原日志序号前缀、SHA256和ZIP回读确认保留。选取和清理仍按原锁顺序协调，不承诺磁盘压力或短时锁协调下每份节点均保存。
- B05 新增满环导出期间继续滚动、原字节两遍读取及确认不误删新尾部，新增已导出normal节点后来归入Incident的保护；原直接清理测试以真实节点身份及组传入等效断言。原候选 c637ae7a 的验证提交 dba3198b CI 48417328263 success，真实日志 OBS_T14_PASS；最新 Main ed008498（CI 48417397834 success）已新增17个提交，保留其全部生产代码、规则及测试登记；正式整合候选 bf875ae7e32c596d1a95823dbd083182dd19e8c4，验证提交 42558e567904cf61eb4a503baa214438a6758744 的 CI 48418427278 success；真实日志确认 OBS_T14_PASS，架构、全模块回归、编译边界、双APK构建签名与发布均通过，CodeQL按配置跳过。正式交付仅补记验证事实，不改变已验证生产代码与测试，不包含临时workflow；Main CI待核，真机NOT_RUN，不核销。

## READ-R5 / GEST-R5 二次整合（CI_PASS，Main CI_PENDING）
- 已验证联合提交 `4a494b4ffbaa4fe7bf8c30d5279a45f7fc386fae` CI 48415243469 success。提交前 Main 新增 NODE-R2 三个提交，最新 `e2abdcd6e142e0f6e4f2b9654fcd9d4575c8bfbb`。保留全部 NODE-R2 源码、三项回归及治理记录；二次整合 `a3eb30500c05682c710fa2adccadbbd9d51d2850` CI 48416296450 success：架构门禁、业务及动作安全回归、主程序与 OCR APK 构建和发布检查通过，CodeQL 按原配置跳过。用户授权合入，正式交付树恢复 Main 原 workflow（blob `07555b81b40e4e920f7143737487b5ff2ad0e82a`），生产代码及测试与已验证版本完全相同。正式 Main CI_PENDING，真机 NOT_RUN，不核销。

## NODE-R2 普通节点树与普通日志存储隔离（候选 CI_PASS / 已合入 Main）
- Main 基线 `67b3b501b0f2ea4ceeccc072ff97bde32fbdacdd`，基线 CI 48410104153 success。完整阅读 AGENTS、00/01/03/11/12/13/14/15、持续架构治理与业务保护规范；未修改规范、业务流程、截图采集或手势。
- ObservationStore 普通日志与普通节点分别拥有滚动清单、物理字节配额、独立写锁与写入失败状态。日志8MiB/192分片、节点4MiB/32快照保持原各自上限；故障16MiB/192分片不改，总历史64MiB包含预留节点4MiB，文件数总限为各独立分片上限之和。保留现有目录与完整节点内容去重、旧载荷可读；普通写入不进入对方锁，不依赖对方剩余容量。原损失检查点由现有日志线程异步执行，节点线程不等待日志落盘。
- 单一故障归档、时间线、事件ID/序号和统一ZIP不变。故障冻结/迟到转移、导出快照与清理、初始化封存等共享操作固定先取日志锁后取节点锁，不在节点锁内逆向获取日志锁；只有已确认故障的迟到节点才进入原故障归档。原会话级导出保护及导出可能阻止滚动尚未解除，属于NODE-R3；磁盘物理I/O仍共享，不声称每份节点都保存或设备压力完全隔离。
- B05 新增3项独立失败边界：普通附件容量压力不淘汰节点、节点容量压力不淘汰普通证据且重启保留、双方正常写入在对方持锁时均可完成。原B05及所有门禁保留。候选CI 48415147101 success（架构、全模块回归、双APK构建及发布，CodeQL按配置跳过），正式候选 e2abdcd6 已正常推进Main，Main CI 48415945845 success；真机NOT_RUN，未核销。临时验证配置未进入Main。

## READ-R5 / GEST-R5 首次联合整合验证（CI_PASS：4a494b4 / 48415243469）
- 固定 Main `67b3b501b0f2ea4ceeccc072ff97bde32fbdacdd`（并行21提交），施工 `4634bf06461afb490ff7f1f88eb3dde5f6b115d6`（独立14提交，R4 CI 48413766937 success），共同基线 `8283f93aac5551bc3a9ac58be4c25edabd01855d`。基于 Main 保留 CAP-G/CAP-R/NODE-R 全部成果，仅合入 GEST 与 READ 差异。无障碍选定窗口复核、查询诊断与截图诊断并存；不复活已退役 targetWindows/截图查询准入槽；保留 Main 当前截图结果、独立观测存储和原隐私规则。测试登记按三方增删合并；临时 workflow 仅用于施工分支，最终合入时恢复 Main 原文件。
- GEST-R1/R2 CI 48395967905、R3 48397378818、R4 48400078455、R4A 48401231914 success；READ-R1 48408850884、R2 48409745122、R3 48411276266、底部退役 48412476142、R4 48413766937 success。最终整合重新执行原架构门禁、全部登记回归、独立退役构建及 APK 配对构建签名。真机 NOT_RUN、附近业务未接入，Main 尚未写入。

## READ-R4 到期导航附近入口（CI_PASS：4634bf0 / 48413766937）
- 施工基线 `00f3d44ca5f6411492f61c6e05bc626ebb28f1f5`，底部退役 CI 48412476142 success。授权范围仅动态首页单向结束导航；第02分片增加明确授权，保持主业务自主准入、写权唯一、既有撤权与交接条件不变。无循环器、无附近接入或反向导航。
- 真实脱敏 feed.tsv 的 home_page_layout/tablayout_id/ActionBar$Tab/附近 TextView 证明当前入口；定位当前可用标签区域并排除遮挡，不持固定坐标。实际选中附近的页面结构只证明导航到达，不代替附近业务准入。沿用 ComponentReturn 的安全提交、回执、真实回读；有下一业务注册时沿用 runtime.roundOutcomeOnHandoff，未注册时确认目标后 release COMPLETE。旧首页到期原地释放、ADMISSION_IDLE 及离开判定退役；不新增调度、公共接口或改 runtime。
- B03 保留原闭环断言，补当前可见标签、遮挡、错误/不完整页面、完成手势但未到达不得释放、长详情正常返回后才导航、真实到达后释放及再次返回首页重新准入。A01 仅登记原公共导航调用点，其他边界不变。CI_PASS、真机 NOT_RUN、附近独立准入未实现；R5 整合候选。Main 不写入。

## READ-R3 动态首页公共算法接入及旧游标退役（CI_PASS）
- 原施工基线 `bc28bca686c2982b35590647377f1964c6e69d9b`，R2 CI 48409745122 success；R3 `856c6220cf9ff04c7c7bb19c1ca5cd1173a28cbd` CI 48411276266 success。底部退役基于该提交；并行 Main `67b3b501b0f2ea4ceeccc072ff97bde32fbdacdd`，不覆盖。
- 首页一次抽取120000–300000ms，使用单调总时钟（含详情），消费 reading.listPlan；移除 FeedCursor、顺序卡片选择及视口变化后重置。按用户授权彻底删除 FeedBottomEvidence、底部双样本状态及消费分支；仅检查当前动作可用性，无法滑动不消耗该时隙、不提前完成，不新增刷新或补偿。首页唯一正常结束依据为本轮时间到期。个人动态底部结束规则不变。安全区域、选定行实时复核、手势回执/排空、未派发及父子授权保护不变；实际返回失败仅消费时间槽，不宣称成功、不重启轮次。由既有 runtime 唤醒，无独立调度器；到期无新阅读动作，等待实际详情返回与未决动作排空后按原 COMPLETE 释放。R4 候选已经接入附近入口导航，见上。
- 新增唯一直接依赖 :reading，同步现有 A01 精确依赖及公开符号门禁和夹具，不放宽其他依赖或测试；旧游标顺序断言按授权替换为计划时序、允许重访、实际返回及时间到期，保留所有正向识别/遮挡/选定行复核/回执与完成不立即重准入断言。按授权退役 endRequiresFreshStableForwardEvidenceAndNonemptyList 的列表终点断言，替代为 temporarilyUnavailableScrollDoesNotConsumeSlotOrCompleteVisit：同一不可滑动状态多次新鲜观察不消费动作，恢复后仍可执行；原空列表准入保护及到期完成保护保留。CI_PENDING、真机 NOT_RUN；R4、R5 待执行，Main 不写入。

## READ-R2 个人动态接入验证（CI_PASS）
- R1 固定提交 `71d86794fcde312f6530e86b93ec51da2c6d0ca9` CI 48408850884 success；Gradle reading/transactions 等全部登记回归已重新执行，Required Gradle test evidence passed；架构、主程序/OCR APK、发布检查成功，CodeQL 按原配置跳过。
- 复核 PersonalDynamicTransaction 实际消费 listPlan、原业务数量公式、列表时钟、未派发动作保留及新鲜页面授权；原 ProfileTransaction 直接父权及公共详情返回不变。只补强现有 personalClickWaitsForLiveRegionsAndChildResultWithoutConsumingSlot 断言：长时间详情不消耗列表预算、返回后剩余列表时间独立耗尽、返回原资料页并反馈完成；不改生产代码、不增加用例名、不修改门禁。
- 新增断言 CI_PENDING，真实设备 NOT_RUN；READ-R3 首页接入及旧游标退役待施工，R4 导航及 R5 整合待执行。Main 不写入。

## READ-R1 公共列表阅读算法收敛（CI_PASS）
- 施工基线 `413bd786465f59e5b36742e505fe76edd6d9b487`，GEST-R4A CI 48401231914 success；并行 Main `e7f586487aa8be30ced7f267c7db870136f83b71` 未覆盖。
- `reading` 保留纯计算，listPlan 接收调用方有限预算，双方动作都能容纳时70%滑动/30%点击；仅一个动作可容纳时选该动作，不强制交替或追赶过期动作。个人动态公式、阈值、时钟及详情闭环保留，公式归属原 PersonalDynamicTransaction，旧 personalListPlan 与现有调用原子退役。原测试保护拆归对应所有者，新增权重与预算边界断言；无需新增模块、公共入口类或修改门禁。
- CI_PENDING、设备 NOT_RUN；R2 验证个人动态，R3 首页接入并退役原游标，R4 另行处理导航契约及规范授权，R5 整合验证；不在本阶段修改首页或导航。未改规范，临时 CI 配置不得合入 Main。


## CAP-R5 集中回归、删除模拟与整合验收（CI_PENDING / T14_PENDING）
- 仓库 ttiaogou/FRDM；Main 最新 e7f586487aa8be30ced7f267c7db870136f83b71，全部生产施工候选 bd9597279777ccafacded9e00e2ca05af399b7b2 相对 Main ahead 13 / behind 0，16个变更文件（9个生产、3个测试、4个治理/登记），无新增或删除生产文件、无非本专项业务流程变更、无 AGENTS/规范/workflow 差异。CAP-G1～G4 已在共同祖先，不重复合并。
- 六阶段候选 CI：CAP-R1 48392771463、R2 48398078066、R3 48399863086、R4 48401565835、NODE-R1.1 48405955695、NODE-R1.2 48408170502 均 success。原 Main 370项具名 Gradle 用例登记全部保留，新增12项（B05 11项、A04 1项）；原其他门禁保持。只更新原治理记录，不另建测试或重复施工。
- 最终候选执行原架构硬检测、全部适用已登记回归、真实编译负向边界、主程序/OCR APK 构建与签名验证及原 T14（docs/tasks/active/observation-system/verify-retirement.py，在 detached worktree 删除 observation 及实际接线，保留非观测回归与 APK/DEX 反查）。最终验证配置仅临时分支，不进入正式候选；CI_PENDING，T14_PENDING，Main 尚未合入。
- 技术限制仍如实保留：Runtime 原事务权威锁与同步事实提交之间的间接等待 OPEN；正常日志、节点写入和证据加工共用原存储所有者并串行提交磁盘，不承诺完全物理隔离；采集或加工极端压力下有界丢失与统计，不能承诺逐份现场必然保存。旧节点载荷按原格式读取，正常节点与 Incident 分别拥有载荷，32条快照记录及4MiB节点预算不变。真机 NOT_RUN，必要设备复测未核销，不以 CI/T14 替代。
- 已读 AGENTS 及适用 00/01/02/03/04/11/12/13/14/15 分片、持续治理和业务保护规则；无需要修改规范的冲突。最终 CI/T14 实际结果及正式合入仍需核实，保持 MAIN-OBS-001 未核销。

## NODE-R1.2 节点树实际存储去重及滚动覆盖（候选 CI_PASS）
- Main e7f586487aa8be30ced7f267c7db870136f83b71；NODE-R1.1 a7392658ef7916d3923f15fad3c3f4e101526997 CI 48405955695 架构、全模块回归、双 APK 构建发布 success（CodeQL 按原配置跳过）。全部阶段后统一整合验证。
- ObservationStore 正常 PAGE_SNAPSHOT 以进程会话+完整编码 SHA256 生成内容载荷名，校验长度与完整内容后复用；保留每次事件的原身份、时序和关联，旧序号载荷继续按原格式读取，不强制重写历史。内部持久化标记禁止外部伪造；解码保留源端原字段额度。按真实唯一载荷字节计算4MiB节点滚动预算，32份快照记录上限保留（不是32份不同内容的无限历史）；共享8MiB正常池及总容量限制不变。
- 滚动和导出确认只删除最后一个引用已退役的载荷；同会话正常区与独立 Incident 各自拥有实际字节，冻结复用本 Incident 已存在的相同载荷，不能移走仍由普通区引用的内容。先写入校验且同步的目标载荷再发布冻结事件；跨归属复制占用真实容量，不伪造归属或建立新 Incident。原精确场景引用沿用 node_ref_seq，存储标记支持已消费原快照后的同归属共享载荷。重启恢复与孤儿清理继续复用原 Store。
- B05 新增2项真实存储/滚动/导出及冻结/重启/引用清理回归。无新增生产文件、管理器、线程、查询、导出体系或数据库。已读 AGENTS 与适用分片及治理规则，无需修改规范。候选 CI 48408170502 success（架构、全模块回归、双 APK 构建及发布；CodeQL 按原配置跳过），最终 CAP-R5 集中验证及 T14、真机待验；Runtime 权威锁间接等待仍 OPEN。

## NODE-R1.1 普通节点树独立保存（候选 CI_PASS）
- Main e7f58648；CAP-R4 86b69085 CI 48401565835 全部门禁成功（CodeQL 原配置跳过）。本阶段只修改独立工作候选，不整合 Main；用户明确全部阶段完成后统一整合验证。
- 普通 PAGE_SNAPSHOT 从日志 Pending 移至独立有界节点写入线程，复用同一序号、会话、事件结构、既有完整编码/隐私规则、滚动分片、故障冻结及 ZIP。移除 NODE_QUEUE_LIMIT；一在途一待保存，普通待保存以最新替换；已明确归属原故障的待保存证据优先保护，超限记 nodeProcessingDrops。无新节点查询、独立数据库、导出入口、重试或补采。旧8/9列损失文件仍可读。
- 复用原冻结函数处理迟到节点，只关联确切原首次故障且已落盘的原 Incident；无原归属不另建 Incident。已被故障日志记录的证据缺失不回写伪造旧状态。按日志和节点各自实际导出前缀消费，避免后落盘旧序号节点被误清理。两条写入链仍共享原存储短时串行提交及会话结束边界；不声称磁盘资源完全隔离或每次快照必然留存。节点原有按序号存储重复载荷待 NODE-R1.2 收敛。
- 新增 B05 两项回归：阻塞节点转换时日志仍落盘、最新替换与导出防误清理；迟到原节点冻结。原附件清理断言适配按链路前缀，不降低保护。源码候选待 CI；最终 T14、整合及真机未验。AGENTS 与本阶段适用规则已读，未修改规范。

## CAP-R4 现场采集与证据加工分离（候选 CI_PASS）
- Main e7f586487aa8be30ced7f267c7db870136f83b71；R3 候选 54591989486258cb1b1eec9a3db900e8043c3aab，组合 CI 48399863086 架构、全模块回归、双 APK 构建发布 success（CodeQL 按原配置跳过），未合入 Main。
- Observation 原 captureScene 内 request.read→parent.join→节点转码/脱敏/JPEG/摘要/入队，改为现有无排队单采集线程只获取并移交已脱离的现场，单证据加工线程有界一在途一待加工（不是截图请求队列）。原宿主只传已有不可变节点快照的惰性转换，不再递归转换占用采集槽；加工线程复用原编码、脱敏、容量、聚合、父事件关联、存储和导出。加工超限/失败释放图片、原子累计 sceneProcessingDrops，不回退到采集或业务线程、不重试、不补采；该计数纳入统一损失检查点及 ZIP manifest，旧8列历史检查点可读，新9列尾部追加。极端拥塞只有聚合损失计数，不能保证逐个丢弃场景的附件记录或无限保存。
- 原 capture_delay_ms、截图帧 uptime、节点原采集时间、窗口代次及场景关系字段保留；新增 capture_read_ms 记录实际 request.read 的耗时（含源端核验，不含后续加工/归档）。原触发和关联身份不变；不新增时间系统。
- R4 的采集线程不再 join 父日志或执行证据加工、提交。加工线程仍需真实父日志结果才能关联，原事务 Runtime 权威锁与 factLocked 同步 sink 的间接等待未消除；未擅自引入新的运行状态或改变运行事实顺序，此项仍 OPEN，不宣称全链路物理隔离。正常节点树保存仍在旧日志链，NODE-R1.1/R1.2 待施工。
- B05 一项压力回归（阻塞加工、继续采集、正常日志独立、超限计数与导出）；原安全、关联、隐私、存储断言保留。已阅读 AGENTS、00/01/02/03/11/12/13/14/15、持续治理及业务回归规则，未修改规范。CI_PENDING，最终 T14、真机 NOT_RUN。

## CAP-R3 重复验证收敛（组合候选 CI_PASS）
- R2 8a7a59fd CI 48398078066 success；最新 Main e7f58648 CI 48398077085 success，整合父树 f5f35c57f20676068b7a36d88e0e9c4d006998fa，保留 CAP-G1～G4 及最新第12节授权修订，不恢复遮挡检查、目标窗口替代搜索、第三读取槽或旧截图线程。组合 CI 48399863086 success（架构、全模块回归、双 APK 构建及发布；CodeQL 按原配置跳过）；T14 在 R5，真机 NOT_RUN。
- AccessibilityTypes.readFaultScreenshot 原连续 status()/sameCaptureScope 重复读取及向 captureWindow 传递同一平台谓词：复用一次前状态与一次后状态，底层 Client.captureWindow 唯一负责实际平台边界的 scope 检查；保留历史权限/配置拒绝原因、明确目标包名/窗口、实际前后状态检查、原错误码；后状态失去 scope 时释放成功/部分图像，不将真实平台失败改写成其他原因。ScreenshotCapture 与 WindowQuery 前后实际窗口/范围/回调/资源保护及共享截图槽不动。
- PublicRuntimeImpl.capturePage 原 isPageCurrent→status→isPageCurrent 重复读取，收敛原谓词为同一锁内返回已核验 status，isPageCurrent 复用；实际派发前后的写权/新鲜页面/未决动作保护不变。FreedomApplication 复用既有未知事件归属检查至有事务归属的显式故障截图，落实用户方案A（原事务结束则丢弃图片、不冒充现场）；保留未知事件已取得的旧节点，阈值原检查不变，无新增权威状态。
- Runtime 锁并非重复验证：同一权威状态的实际同步读取不可安全删除。factLocked 同步提交观测记录时持锁的间接等待仍存在；须在后续采集/日志执行隔离时以原责任位置核实解决，不引入平行运行状态或绕过必要归属保护。本阶段未宣称彻底解耦。R4 还须处理采集后 parent.join、加工与结果提交占用采集槽。
- 新增 A04 一项（原真实故障入口两次边界读取、原错误码、连接变化与陈旧拒绝），现有 G2/A04、R1/R2 及业务原断言保留。AGENTS、00/01/02/03/04/11/12/13/14/15 与治理规则无新增冲突；不修改规范，未施工 NODE-R1。

## CAP-R1/R2 与 Main CAP-G1～G4 整合
- Main e7f586487aa8be30ced7f267c7db870136f83b71 CI 48398077085 success；工作候选 8a7a59fdfae745c7a61fa55652946b1a081185ec CI 48398078066 success。保留双方有效生产、测试和治理成果：G1 窗口来源标识及遮挡退役、G2 指定窗口不搜索、G3 最终拒绝诊断、G4 枚举及第三读取槽退役；R1 三类取证入口先发起采集，R2 单线程无排队、退役外层4秒等待。合并不重新建设或恢复旧接口，不含临时 workflow。组合 CI_PENDING，真机 NOT_RUN。

## CAP-R2 线程转接及嵌套等待收敛（候选 CI_PASS）
- 基线 Main 8283f93a；R1 正式候选 44010a3469ed563ee0ad9da977024f9e94220590，CI 48392771463 架构、全模块回归、真实编译边界、双 APK 构建签名发布 success（CodeQL 按原配置跳过），设备 NOT_RUN。未合入 Main。
- Observation 原场景 worker 改为 SynchronousQueue 单在途无排队；退役 screenshotWorker 及宿主/请求的 Executor 参数，AccessibilityClient.readFaultScreenshot 在原场景线程直接调用统一 captureWindow，退役外层 CompletableFuture/get(4s) 及外层迟到结果释放转接；ScreenshotCapture.kt 原唯一平台调用、2 秒系统回调等待、错误码、迟到 HardwareBuffer 释放及全部窗口/权限/范围/图片资源安全保护不改。业务截图入口及 QueryAdmission 单在途边界不改。
- 真实同步系统调用本身不保证在 2 秒内返回；异常卡死只占有界单采集槽，后续请求拒绝而不创建新线程、不补采；不声称整次截图严格2秒。R1 的采集后父事件关联等待、证据加工占槽与 Runtime 归属锁不在本阶段删除，分别待 R4/R3。新增 B05 忙拒绝用例，原 A04/B05 适配签名及同线程断言，保留全部原保护。CI 48398078066 success（全模块回归、架构、双 APK 构建及发布；CodeQL 按原配置跳过），T14 在 R5 集中执行，真机 NOT_RUN。
- 已完整阅读 AGENTS、00/01/02/03/04/11/12/13/14/15、持续治理及业务保护规范，无需修改规范。未新增线程、文件、补偿、队列或业务状态。

## CAP-R1 采集前置依赖收敛（候选 CI_PASS）
- 基线 Main 8283f93aac5551bc3a9ac58be4c25edabd01855d；Main CI 48386539307 success；A12 整合 CI 48384809160 success、T14_PASS，真机 NOT_RUN。未重复引入 A12 或旧候选。
- 明确故障、未知事件及等待阈值复用 Observation.observeScene：先提交现有有界场景执行，再提交日志；阈值事实在锁内形成、锁外分发，不依赖 Accepted。保留取证自身身份和声明校验、平台/隐私/范围安全、Incident 聚合与统一存储；日志拒绝时用真实 trigger_rejection 保留独立滚动证据，不伪造 parentEventId、Incident 或正常业务闭环。已受理显式采集请求的触发事件保持独立身份，代表性保留裁决仅作用于采集后的附件；非代表性结果标记 REPRESENTATIVE_RETENTION，不改变故障裁决。
- 本阶段只解除单次采集对日志接收及 Incident 结果的前置依赖；原场景线程及其有界队列、既有截图内外等待、归属验证与证据加工暂保留。采集后的关联仍需要实际提交结果，下一阶段 CAP-R2/R3/R4 继续收敛；NODE-R1 未施工。B05 新增5项回归（拒收、队列满、接收锁内阻塞、代表性留存、阈值分发）；候选 CI 48392771463 success，最终 T14 与真机待验。源端 FreedomApplication 未知事件前后调用 PublicRuntimeImpl.observationSceneContext（Runtime 锁）；factLocked 同步提交事实时仍持该锁，故真实平台采集可能间接受原提交时长影响。本批保留原现场安全复核，不将入口解耦夸称完全物理解耦；CAP-R3 须核实必要归属校验的锁边界，CAP-R4 须收敛采集后关联等待占用执行资源。
- 完整阅读 AGENTS、00/01/02/03/04/07/11/12/13/14/15、持续治理及业务回归规则，无需修改规范。第14节聚合仅控制代表性留存，不控制明确取证请求发起；不扩展事件监听、业务操作权、主动节点查询或存储体系。

## CAP-G1～G4 截图职责收敛（G1～G4 组合 CI_PASS / Main CI_PENDING）
- Main 基线 `8283f93aac5551bc3a9ac58be4c25edabd01855d`，CI 48386539307 success；前置部分候选 bd4867d0。用户单独授权修订第12节截图范围冲突，原最小必要、授权、应用/账号/会话隔离及外部传输条款不删改；明确旧版显示区域实际像素非独立目标窗口图、调用方负责内容判断与敏感信息处理。仅截图特例，其他规范不变。
- 所有支持版本的业务/故障截图不进入动作遮挡循环；退役截图专属遮挡条件、特殊放行、矩形黑色遮罩、计数及失效阶段；保留原授权、目标身份/区域、系统版本/单次调用、回调时限、实际目标前后复核及资源释放。现有动作窗口检查及手势可视化保护不变。旧版显示区域可能含其他可见窗口内容，观测以实际截图来源标识，不冒充纯目标窗口；原已知敏感字段遮蔽不改。G1 CI 48391986489 success（独立验证提交 85dad72b 仅增加临时 workflow 触发范围）。
- 原 A04 版本遮挡/矩形交集断言随授权退役，原不同用途修订有效性断言及全部动作/授权断言保留；A01 新增实际源码调用边界反复发检查，登记同步。G1 CI_PASS、真机 NOT_RUN，不核销；未加入重试、白名单、临时关闭可视化、替代入口。Android 12 实际 OCR 链路仍需真机验证。
- G2 基线 `e6010d72600a9356c9e534f8ad208071a44b8644`；原 readFaultScreenshot 先 activeWindow，再按条件 targetWindows 搜索，现仅使用请求已有 WindowSnapshot；无目标返回 NO_WINDOW/TARGET_WINDOW，包名与权限/连接不符按原事实返回。实际平台仍按指定 ID/包名/区域验证，不换目标、不重试；已有节点采集、业务截图、手势、事件、取证调度及原资源处理不改。缺少既有窗口证据的故障/未知事件将明确缺失截图，不使用后来窗口冒充；正常窗口枚举公共接口留至 G4 核实退役。新增 A04 单元回归覆盖不同活动窗口、无目标、外包、指定窗口失败、活动查询失败及撤权，无故障窗口查询/节点读取；原测试全保留，CI 48393609612 success（独立验证提交 ac7bd20e 仅增加临时 workflow 触发范围），真机 NOT_RUN，不核销。未发现需修订规范的冲突。
- G3 基线 `56bb4f5e5bf6d1ef3f9d2bff11318860bdccc49e`；截图入口按最终拒绝单独提交 SCREENSHOT_REJECTED、用途、阶段、系统错误码及请求窗口；不重复通用 QUERY_REJECTED；未发起截图的业务权限拒绝明确标记 READ_ADMISSION，实际失效按 POST_CAPTURE；不凭诊断自动创建 Incident。消息解析保留批次原拒绝及未识别语义；运行层原 capturePage 提交关联 PAGE_ISSUE，使用已核验的原请求页面与真实授权，未经验证页面不关联、复制授权不报告；覆盖消息与动态共同入口，不重复新增事务日志，保留业务原结果；观测不主动采集、不补偿、不改变 AI/OCR 算法。新增原诊断及消息解析回归，扩充既有授权回归，登记同步。CI 48395572237 success（独立验证提交 157e91e 仅增加临时 workflow 触发范围），真机 NOT_RUN，不核销；无规范冲突、未修改规范。
- G4 基线 `a3eea4ad02bc21bacb3bdfe62ca34b3af4c01898`；Main 仍为初始基线。反向调用核查：targetWindows 在 G2 后仅剩接口、服务转接、WindowQuery 实现、两处测试替身和门禁；activeWindow 真实消费者为 runtime 普通页面读取及其复核。删除无消费者枚举链和 activeWindow 的故障用途参数，退役只供原故障窗口枚举/活动窗口查询的第三槽，保留原普通查询/编辑器和截图双独立单在途、共享截图互斥及失败释放。A01 门禁收窄接口并禁止故障截图重新查询活动窗口、枚举目标和节点树，原 A04 运行替身计数覆盖任何主动窗口查询；并发测试保留实际双槽隔离、竞争拒绝及失败释放。无新规范冲突；G4 组合 CI 48397085637 success（正式候选 776ec4f，验证提交 c27bc5e 仅增加临时 workflow 触发分支；架构检测、动作安全与业务闭环、主程序/OCR APK 构建及产物发布通过，CodeQL 依既有配置跳过）。用户授权合入 Main，本交付仅补记验证证据，正式候选不含临时配置；Main CI_PENDING；Android 12 可视化开启下实际业务截图、OCR、消息草稿与故障取证复测 NOT_RUN，不核销。

## OCR-B3 启动激活兼容退化修复（候选 CI_PENDING）
- Main 基线 `58ab04eeaa713cc524521e2e5fcdd3787749fcb4`；退役前 Main d961567 真机导出 20261210_020134 显示绑定拒绝后请求 Activity 激活，422ms 后绑定成功，后续 OCR 成功；退役后真机绑定持续拒绝。系统内部拒绝原因未知。
- 本批仅恢复首次前台启动一次激活，复用签名权限及专属组件核验，启动无界面 Activity 后执行原后台 Binder 预检；主程序只转发前台时机，状态与连接归 OCR。保留原识别、权限、资源生命周期，不恢复业务、周期、失败补偿唤醒、内部启用开关、主动终止或保活。
- A01 原全面退役检测按授权收敛为启动激活唯一正反例；其他保护不变。候选 CI_PENDING、设备 NOT_RUN、未核销；临时验证配置不得进入 Main。

## A12-06 已有未知事件独立取证（候选 CI_PENDING）
- Main 基线 58ab04eeaa713cc524521e2e5fcdd3787749fcb4；A12-01 CI 48360117728 success，A12-02 修复复验 48365041293 success，A12-03 48367452363 success，A12-04 48369983459 success，A12-05 48373429719 success（CodeQL 按原条件跳过）。
- 真实事件来源：AccessibilityConnection.Snapshot.classifyEvent 仅对无包名 TYPE_WINDOWS_CHANGED 认定 INVALIDATION_ONLY；FreedomAccessibilityService 归一化 invalidationOnly 后由既有订阅交给 runtime，其他未知/外部事件仍按原范围过滤；普通目标事件不能判断操作来源，不额外分类为未知，不推断用户手动操作。runtime 在原归属/代次校验后、既有页面失效前报告 UNKNOWN_EVENT，保留事件序列、来源未知、实际事件 uptime、revision、原根/叶/动作（如有）及当前已有快照身份；已覆盖事件保留真实事件但不重复失效页面。无主动节点查询或新增监听。
- 每个已接收 UNKNOWN_EVENT 独立请求一次原场景链路，不依赖10秒、未决等待或真实故障；优先队列/容量约束不变，源端无等待、无授权时亦可保留目标范围事实，原运行归属不符时记录缺失。观测利用已有等待状态记录当时唯一观察对象、持续时间，存在歧义仅记录多个等待，不凭时间认定故障。独立事件身份用于关联，不代表操作来源。
- PAGE_PREPRESERVED_SCENE 标记 capture_trigger=UNKNOWN_EVENT，原事件保留接收时已有快照的身份和采集时间；同版本节点仍使用原 node-tree，不同版本旧快照独立 prior-node-tree，不能用于随后截图的节点匹配和敏感字段定位。实际截图仍复用原授权、目标范围、隐私和时序校验；换任务时拒绝后来页面，保留原已取得旧节点证据。无精确节点证据/截图时如实标明缺失；不伪造事件发生瞬间的截图。
- 正常未知事件及其证据进入原有滚动池/统一导出，不创建故障 Incident；仅真实确认故障且同根/叶/动作或请求的证据允许归档关联（无精确身份保持独立），不改变故障裁决与恢复。既有等待计时、正常调度、业务重检、监听范围、原测试及安全门禁不变。新增 A04/B05 两项回归，A12 六阶段代码候选齐备，完整 CI、T14、真机、合入 Main 仍待验证；CAP-R 未开始，极端压力迟到证据和采集及时性不核销。
- 规范核对：第0、01、02、03、11、12、13、14、15节未发现直接冲突；本阶段不得将未知事件认定为用户干预或故障、不得扩大监听范围或阻塞业务、不得新增节点查询。未授权修改 AGENTS 及规范。

## OBS-G8 最新 Main 整合（整合 CI_PASS，T14_PASS，Main CI_PENDING）
- 本次基线 Main `1ee38957b8f78d6d4cc71235ca0a69ef2e10eea4`；观测成果 `b2ea06a57d047f0dd2a8d473f4accb0e742f9f28`；用户排除 OBS-R `01e98974`，A12 与 CAP-R1～R5 未施工。保留 RG、DB-R、OCR-R/B1–B5；动态事务沿用 Main 迁移位置与等待算法，只收敛显式事实接口；旧动态测试迁移位置同步。T14 旧 CI 48337090703 failure：删除观测后 OCR 适配测试无法编译；修正仅作用于 detached 副本，普通 CI 全部原断言保留；整合 CI 48356859632 success，T14 输出 OBS_T14_PASS；普通架构、全模块测试及登记、负向真实编译、主程序与 OCR APK 构建签名及发布均通过；CodeQL 按原条件跳过。
- 历史整合 CI 48335832493 success；旧 T14 CI 48337090703 failure 已由当前脚本修复并在最新整合树验证通过。验证提交 b8a0685ce68d60c10e81809fc41fffbaedfd4cfc 与正式候选 7cebd445b378c9667f1da80f5c265963fa66356a 仅临时 workflow 不同。
- A01/A02/A03：ObservationRecord.faultClass（ObservationEvent.kt:136）、Observation.submit（169–186）、ObservationException.capture（45）、ObservationIncidents.prepare（71）分别明确故障声明、取证及异常类型记录；普通执行失败不自动建档。普通已取得附件可留存；普通事件主动调用故障取证回调会被跳过（Observation.kt:184），没有独立正常截图请求契约，不宣称该能力已实现。
- A04/A05：ObservationIncidents.prepare（78–157）不凭关联范围改写父事件或请求身份；同范围上下文可关联，明确连续性才跨现场版本聚合。A06：finishBoundary（234–295）来源恢复/事务结束/动作释放独立封存，迟到结果使用有界历史中的终态；历史超出索引的极端场景仍需压力验证。A07/A08/A09：Pipeline（119–125、219–220）优先级与终态批接收；Store（332–337、794、1094、1215）仅实际 Incident 或已冻结归属进入故障目录，普通附件/优先级不触发归档，不以旧事件 ID 新建故障目录。
- A10：host 按 fact.faultConfirmed 转接，Runtime.factLocked 及 reportPageFact 原责任边界提供声明；仅已实现且经核实的能力故障覆盖，不等价于全部异常、全部业务均有完整诊断字段。A11：Runtime 原正常 read 产生 PAGE_SNAPSHOT，Store.makeNodeRoom（605）及 MAX_NODE_PARTS（1306）滚动保留，压力导致缺失有据。A12 OPEN：没有原权威截止的静默挂起仍不具备可靠故障确认，禁止观测按无日志时长推断。A13：Store.prepareCycle（332–337）冻结既有相关节点，Observation.kt:207–213 记录时钟；无关、过时、缺失证据不重查。A14：AccessibilityClient.readFaultScreenshot 仅进行截图必要窗口范围校验，原 nodeSnapshot 无故障用途参数，宿主无 nodeSnapshot 查询；整合 CI 架构保护通过，T14 和设备验证另计。
- 最新整合全树核验：23 个观测独有文件按原始 blob 继承，70 个 Main 独有文件中仅迁移后的动态事务、对应测试及招呼事务接入已批准事实契约，18 个共同变更按真实差异整合；无意外删除及旧主动查询回流。正式 workflow、AGENTS 及规范与最新 Main 一致。
- T14 在 detached worktree 删除观测模块及接线；8 个只依赖观测的 OCR 适配用例仅在副本退出，6 个 OCR 行为/UI 用例保留，正式14个用例均执行；实际保留模块测试、APK 和 DEX 反查通过。
- G1–G7 独立验证 CI 48317130495/48320386661/48323226633/48325329753/48328186843/48330664200/48333841269 全部 success；观测施工基线 97566c21ff779b6be89b421210812e55c42f7521；并行 Main 基线 b659ebdb8eea84a19025b889c536751fe0c01379。
- 合入方式：以最新 Main 为唯一父提交，正式候选的生产、测试、脚本、检测及工作流保持一致，仅更新两份治理文档登记本次验收证据，不引入临时验证配置或 OBS-R 候选历史。
- MAIN-OBS-001 不核销：A12 未施工、普通主动截图请求未实现、历史已存在错误归档及极端压力迟到证据关联待核、真机 NOT_RUN；后续 CAP-R1～R5 独立施工。正式 Main CI 待确认。


## RG 最终整合（整合 CI_PASS，Main CI_PENDING）
- 最新 Main b659ebdb8eea84a19025b889c536751fe0c01379 CI 48330803821 success；RG-06 1c224e7a98d0bc94b6728d5bfb3874014629f0fc CI 48309350322 success；退役 81b1b658 CI 48308661063 success。保留双方有效变更。公共存储 v9 支持两种 v8；公共会话保留私聊列表头像/唯一昵称路径及招呼会话后资料路径，共用资料、消息及返回事务。整合候选 37eed2fe9e6be5c5dfaa5b181b88d7ea40c8982e CI 48337264514 success；最新退役候选 9d9d971b521d4538d967abdbf718239b2655b905 CI 48337294137 success、RG_RETIREMENT_PASS；首次整合 CI 48336565086 因六项已迁移动态测试重复登记失败，仅纠正旧套件重复登记后全量重验；主程序/OCR APK、架构、全部登记回归、编译边界及产物校验通过，CodeQL 按原配置跳过。用户已授权正式合入，采用最新 Main 为唯一父提交，不保留临时触发配置历史，正式代码与通过 CI 的候选完全一致；Main CI_PENDING，真机未验证。

## RG-06 整合与物理退役验证（候选 CI_PENDING）
- 基线 Main 08c2e71、RG-05 cbeaafd02c457b76201b5c93c34afae29ac06663，累计 ahead 4/behind 0；CI 48306180788 success，常规门禁、app/OCR 构建、编译拒绝及产物核验通过，CodeQL 原配置跳过。源码职责复核及准确退役清单见 docs/tasks/active/received-greetings/PROGRESS.md。
- 独立退役提交 81b1b6580fe74341cdf9be8830c1ea61bc9ad7d9，CI 48308661063：实际删除 8 个专属目录文件及注册、构建、配置 UI、专属测试接线；远端树确认全部共享模块与其他业务 blob 不变，完整 CI success，APK/DEX 反证通过。仅模拟分支存在删除和 DEX 检测配置，不进入 Main。原 PM/DB 退役脚本依赖既有缺失的 workflow 锚点，不在本次擅自修复。
- 本批正式候选只维护检查点、台账、任务进度和临时触发配置，不重复施工通过的生产代码。候选/退役最终 CI_PENDING；4096 轮次容量与真机缺口见进度；设备 NOT_RUN、不核销、已获合入授权，重新整合 CI_PENDING。

## RG-05 未完成任务及人数恢复闭环（独立 CI_PASS）
- 基线 RG-04 `a6926e63da0fa4c5d836c97f1687f4678ce46c27` CI 48303101419 success；Main 未修改。轮次冻结原配置，记录完成任务及真实平台 ID，采用原加密快照 v8 的调用者作用域通用 CAS，原 v1–7 可读。确认子事务已回到列表后，核验持久化回复确实 COMPLETED，原子提交轮次计数并移除访问义务；提交结果不明则重读原状态，不补发、不重复计数。保留未清访问引用的回复任务，关闭轮次不清空未遇到的义务。原有历史保留周期不改。
- B 方案：正常自上而下遇到已有访问即续接；同名变更只允许已绑定 ID 的唯一候选进入公共资料复核，变更预览只使用原有任务恢复路径，禁止重新生成；已绑定说明资料/动态流程已完成，不重复浏览。原子收尾先存 RETURNING 语义，真实消息页交接时提交删除，失败不阻止其他业务，未确认收尾再入只续接返回。服务/进程中断后须合法重新准入招呼列表；不从冷启动子页擅自恢复，不加第二次搜索。
- B02 组合测试：5已成3恢复2、原配置冻结、已读任务顺序恢复、已发送已回未计数、丢失提交回执、未遇到保留、收尾不重启、同名冲突。B06 原加密编解码测试：未知发送不允许核销、已确认未计数、写前失败及写后回执丢失、跨作用域隔离、旧 v7 读取及未清访问引用保留。A01 权限门禁更新。受控替身测试不等于真实设备；真实进程杀死/服务重连、物理返回与实际未知发送仍 NOT_RUN；CI_PENDING，RG-06待施工，不核销。

## RG-04 收到的招呼主业务正常闭环（候选 CI_PENDING）
- 基线 RG-03 `303d406b93478ba934d5efb2c38a80c8f76cae47` CI 48299723349 success；Main 08c2e71 未修改。新增单一 ReceivedGreetingsBusiness，宿主仅注册现有运行层；持有一轮配置快照、自上而下筛选及子事务结果消费，复用加密访问意图和公共会话/资料/动态/首次消息事务。未知发送不计数；持久化轮次恢复仍为 RG-05，既有未完成访问保留不盲目重发。
- 共享原私聊页面指纹原样归位为导航证据，公共返回接受同一已颁发的根/子授权；公共会话入口消费实际选中行安全子区域。运行层已有跨主页面交接继续即时撤销旧根，只增无子权/未决动作的可选结果读取，未结束、未知或非目标页面不标正常完成；不改变调度、权限或交接条件。保留私聊原入口识别条件。
- B02 生产根+公共返回受控组合覆盖目标5/不足3/0不限/空列表/跨屏/已读与筛选/发送未知；A03 实际运行层交接完成结果与未完成子授权负向保护。子会话结果由测试替身模拟，真实设备发送、边界、动态、返回尚未验收；CI_PENDING，真机 NOT_RUN；无稳定底部证据不正常结束；容量保护达到4096个尝试提示时保留轮次并报告，不伪造完成。RG-05/06待施工。

## RG-03 招呼列表解析与筛选配置（候选 CI_PENDING）
- 基于 RG-02 `27e295d158069b9af9df761e19270757a55dbac6` CI 48295508793 success；Main `08c2e71cfd46cf25390449e0957f142e2735fce1` 保持不变。首次建立 business/received-greetings，只含配置及解析；按真实标题和同 holder 字段、排除推荐卡片、红点可无数字、未知启用条件跳过；不把无合格用户当底部。首页原筛选卡片左滑/右滑、人数 0 默认、五项使用专属 SharedPreferences，不改其他预览项。配置保存为 Android apply 异步落盘，设备重启和实际滑动待真机；测试以可控偏好后端验证重新实例化读取，不冒充实机。
- 新增 B02、B06、首页滑动方向及 A01 门禁回归，真实匿名夹具不含昵称/消息原文。RG-04 自动执行及底部双样本确认、RG-05 轮次恢复、RG-06 退役模拟尚未施工；CI_PENDING，设备 NOT_RUN。

## RG-02 公共资料与个人动态子事务（候选 CI_PENDING）
- 基线 `08c2e71cfd46cf25390449e0957f142e2735fce1`，RG-01 Main CI 48290666739 success。依据 RG 任务书 06A 及用户个人动态真实节点样本；现有私聊默认仅采集 ID，不开启个人动态。
- 原动态详情、只读 OCR、页面结构、安全内容区域迁入 transactions/dynamic；旧主业务文件删除，共享测试与匿名详情样本随职责迁移，保留原主列表及主子授权回归。资料内显式请求且已证实动态数量 >10 时逐级授权；个人列表预算 T=10+8 ln(N/10) 秒，一次计划、详情期间暂停活跃时间，列表内真实两种结束标记触发原资料页返回。复用既有 runtime、物理手势与返回能力，不新增调度器或档案。
- 精确更新依赖、公开符号及 OCR/授权边界；旧测试保护随实现迁移。新增预算、计时、选中页与结束标记回归。候选 CI_PENDING、真实设备资料→动态→详情→资料→原父页 NOT_RUN；尚未启动 RG-03，临时 CI 配置不合入 Main。


## RG-01 公共未读语义及首次回复契约（整合 CI_PASS，Main CI_PENDING）
- 基线 `83f03e990b599e9daa6cf21e4a854c3dee80da65`，基线 CI 48245574214 success。公共未读标记保留 READ/UNREAD/UNKNOWN 与可选精确数量；私聊取消选择阶段 1..48 门槛，已知数量仍由实际采集范围证明。未知数量采用与已准入行预览完全相同的最新已验证入站文本作为明确行边界，不伪造数量、不把可见旧消息当作本次消息。原数据对齐、历史上下文选择、幂等任务、输入及发送确认保护不变。
- 原访问记录数量可空，编解码 v7 兼容 v1–6；在现有 B01/公共消息/B06 用例及原登记文件增加范围、方向、预览、持久化和回归保护；公共值类型精确准入，不放宽其他架构检测。未运行本地 Gradle，独立及整合远端 CI 已执行；真实设备首轮招呼主业务尚未接入，RG-02–06 待施工，不核销。

- 候选 407818857e0726f4a0a9f6f4dc8948d7cb72e4f6 CI 48247016270 failure：架构及 app/ocr APK 构建通过，唯一失败为既有 RuntimeAuthorizationTest.conflictingAdmissionsAndChangedEvidenceNeverGrantOwnership:233（ClassCastException）。注销冲突业务后旧回调可能满足仅按版本增长的等待；原测试改为等待注销后新建窗口修订对应的真实页面，保留冲突、STALE、唯一有效租约和复制租约拒绝断言，成功断言显式报告实际 Admission。未修改运行层生产代码或检测门禁；修复候选 e8371e04c3fc3d77cb9d3ceeb10a41d03ebefa30 CI 48285673654 success，具体拒绝类型未留于现有日志。当前 Main 已前移至 5e85832e6729b8d540a17e82d303f78a7c6d107d，本次整合验证以该 Main 为第二父提交，保留 RUN-S4/S5 全部生产与测试成果及 RG-01 修复。Main 基线 CI 48284831605 success；整合提交 969740e0c7b4c9c89501969d1fc3bff6254fdb98 CI 48287217555 success（架构、全模块回归、实际登记测试、编译边界及 app/ocr APK 构建、发布成功；CodeQL 按原配置跳过）。用户授权正式合入，采用以最新 Main 为唯一父提交的整合树，恢复原工作流，不带入临时配置历史；生产、测试、检测与整合候选一致，Main CI_PENDING，真机 NOT_RUN，不核销。

## CAP 截图稳定性专项（CI_PENDING）
- 基线 ccaffdca1b41d0916cd92d66c8849523ab97b377，CAP-01/02/03 CI 48231759247/48233347214/48234048825 success，Main 未合入。用户 Android 12 多次测试取得真实截图与深层节点，但截图间歇性 PRE_CAPTURE/STALE。源码证据：AccessibilityTypes 原先串行节点后截图；Service 对故障显示图强制拓扑计数一致；WindowQuery 截图继承50ms业务校验预算并归并 STALE；ScreenshotCapture 丢弃 Partial 原因。无法以既有日志还原每次具体分支。
- 本次仅截图链路：原场景 worker 与单在途无队列截图 worker 并行采集，独立结果在既有附件关联处汇合；节点异常不阻断截图、截图异常不丢弃节点；超时晚到图片释放。删除全局拓扑通知计数强等式，保留真实权限、连接、目标窗口与区域、前后遮蔽范围等校验；故障截图窗口查询独立1500ms软预算，实际超限和包名未知/目标缺失分别记录，业务截图及动作门禁仍用原合同。API30–33 非原子显示截图仍需真机验证实际隐私范围，不能承诺任意瞬时窗口变化可证明。
- A04 现有故障取证测试用双锁存器证明节点与截图互相独立启动、失败证据保留；A03 旧验证调用显式执行器，既有保护不删除。CI_PENDING；真实截图成功率、节点采集稳定性、业务内部 BUSY 尚待验证，未核销。

## MAIN-OBS-001 / OBS-F01–07 故障现场取证根因修复候选
- 基线 `3adb982e7c97dd5d3b24dcc6d4becb863a0155d8`；真机 ZIP 20261209_102324：7次现场记录，2份独立节点树（无文本），0张截图；3次 PRE_CAPTURE/NOT_TARGET、1次 TARGET_WINDOW/STALE、3次 FAULT_SCOPE/STALE；无容量或写入丢失。
- 原位置消除历史内容/拓扑修订及业务写权对只读取证的阻断，业务读写/截图原校验不变；实际目标包、权限、连接配置、平台资源约束保留。当前证据实际窗口及采集首末修订、延迟如实标记，不将后续页面冒充原页。节点树与截图各一次独立读取；恢复节点文本及描述，保留密码/编辑值及明确敏感信息遮蔽。API30–33 显示截图允许真实已证明本应用/目标包覆盖窗口，仍拒绝外部或未知遮挡；API34+ 单窗口截图不重走动作遮挡。取消取证循环重试、持续准入时长及人为 FAILURE 改写；原故障请求触发观测，不新增管理器、线程、状态机、文件夹或容量。截图保存不再依赖完整树；同修订可用节点只用于遮盖已知敏感区域，无可用遮盖范围标记 TARGET_SCOPE_ONLY，不声称完全匿名；用户主动导出提示核对敏感页面内容。
- 原 A03/A04/B05/A09 回归扩充原始结果、改版后取证、真实授权/目标边界、树失败仍尝试截图、文本字段与敏感内容遮蔽、一次读取；原候选 CI 48219475668 success；整合 UUIDv4 误判修复、RUN-S3 回归及当前 Main CI 配置后 CI_PENDING，真机 NOT_RUN。S11 后半批未合入。


## OBS-S11（首批通用聚合候选；CI_PENDING）
- 基线 `eb36b2446e74b8a6abf45d2f78739540369fbe2f`，OBS-S10 完整 CI 48208016824 success，main 未合入。
- 退役 Incident 内 runtime.foundation/ACTION_GUARD_DENIED/NOT_TARGET/NOT_DISPATCHED 专项聚合；宿主转换实际下游结果关系，观测按唯一原始动作或同原因事务关系关联，并保留原始父事件 ID。不确定关系不强行合并。具有完整场景范围的重试采用通用聚合，窗口修订、内容变化、不同任务独立。
- 同一范围、同一内容连续待写事实合并，保留原 ID、准确次数、首末时刻和序号；首次故障、代表性取证、附件和边界事件独立保留。超过聚合上限如实标记；持久化/滚动损失按逻辑次数计数，旧记录兼容，导出区分物理记录数与事实次数。
- B05 增加连续 1000 次正常与 1000 次故障聚合、变化原因及独立请求验证；原手势因果用例保留并增加父事件关联断言。
- 剩余：非连续重复与 OCR 不同载体证据去重、各故障目录独立上下文完整性及附件/导出校验；本批尚未核销 S11。S12/S13/T14/真机待执行。
  
## OBS-S10（完整 CI PASS；未合入 Main）
- 基线 `d08814fa0ada1749c6e5159d368a80dd568a6494`，S9 整合 CI 48203336817 success；S10 首批 CI 48204719393 success，后续统一合入，Main 未修改。
- 无障碍：退役 readCounts 与每64次抽样；真实读取失败、部分结果、配置、生命周期、事件溢出直接提交，保留失败隔离与 65+65 事实完整性回归。
- 运行/手势：退役例行 PAGE_INVALIDATED 与每次正常快照日志；保留首次页面、不可用及恢复、真实派发、预约拒绝、引擎回执、授权交接和异常槽释放；不改变动作门禁或调度。
- 会话/私聊：退役 ThreadLocal 及业务执行包裹，持久化事件以真实任务和发送预约摘要关联；消息结果在父事务消费前提交，子结果保留原因、状态及父事务摘要。原任务与发送确认、因果关系的统一归并留 S11。
- AI：补齐尝试取消事实，不改三次提交、上下文、发送或安全逻辑。
- OCR：单进程可选事实回调；原请求不可变关联随原调用及 Binder 回调传递，不维护 requestCorrelations；退役宿主慢调用计时器和性能择优状态，保留实际 Binder 耗时、真实插件阶段和可用结果 extras 来源。原慢告警定时器断言随授权退役，原有性能数据、隐私及协议测试保留并补实际耗时断言。诊断 FD 单在途，发送端关闭后独立有界收尾，不阻塞识别；无源或读取失败如实记录。设备 FD 清退仍待核。
- 普通设置及浮窗交互日志退役，权限、窗口生命周期、故障、目标启动、运行及导出保留。未修改 UI 行为。
- 完整工程验证 CI 48208016824 success；S11 统一聚合/因果关联（含 OCR 两载体重复事实、父子事务结果）、S12、S13、T14 与真机均未核销。

## OBS-S9（独立与 RUN-S2 整合 CI PASS；未合入 Main，设备 NOT_RUN）

- 基线 `fbe6b18d56382193b8d82b4ee1ac165eca332336`，原基线 69d9d960 的 CI 48186761190 success；本候选从更新的 DB-03 基线独立施工，独立 CI 48191123807 全部常规工程门禁通过；T14 与设备截图待核。
- 公共运行层退役 AdmissionWait、observeAdmissionWait、readFaultScene、missingScene 及 RuntimeFact 取证闭包；保留原故障时刻可验证平台事实及已签发对象来源，业务授权失效不直接丢弃真实故障报告。
- observation 自主决定取证、有限并发及忙碌重试，承担脱敏编码与附件关联。Application 仅组装、事实转换、提供只读平台能力；不反向引入业务或 runtime 依赖。
- 继续复用唯一 Android 系统截图，保留原业务截图约束、旧系统遮挡保护及目标和修订一致性；API34+ 已知窗口的取证不依赖窗口焦点。不安全证据如实缺失，节点树不因后续截图失败而被无条件丢弃。
- A03/A04 修改为保护已签发对象来源、停止后原故障仍可取证、变化的内容修订仍拒绝、业务截图用途不变；B05 新增观测侧持续准入故障取证策略验证。独立及整合工程验证已通过；真机待核，不核销。
- 整合验证基线 `76e81628dcb1b7e1f39c3a7f67bfde6c7726b450`，保留 ARCH-03/04、DB-04、RUN-S1/S2 的有效变更；临时 CI 触发配置不进入 main。

## ARCH-04（工程候选验收通过；Main CI 待核）
- 修复验证提交 `f421b1413e2f024e568823b98ed1c68d2393370f`，CI 48190688189 success：架构检测、全模块登记回归、真实编译拒绝、DB/PM 独立退役构建及 DEX 检查、配对 APK 签名和上传全部通过；CodeQL、ACC/OBS 退役按现有条件跳过。正式候选 `89a463df4c772d1bc3468d97b5c2f93a93a39286` 与验证提交六个变更文件内容一致（仅移除临时分支 CI 触发配置）。远端强制分支保护、DB-04 接线及真机仍待验证，不冒充已完成。
- CI 48189849480：架构门禁、全模块测试（含新增主子事务组合）、四项编译拒绝、正常配对 APK、DB 删除后保留模块回归/配对 APK/Manifest 全部成功；DEX 文件名正则误用双反斜杠导致 No DEX evidence；同处残留符号词边界亦有相同错误。修正两处 Python 原始字符串转义，保留 DEX 非空及业务描述符缺失断言；PM 退役及签名上传因前序失败跳过，修复后待复验。
- ARCH-03 整合 CI 48188853525 success，正式合入 `7280b5e962b09e585190a614c1ea4ce7edaebc2b`；全模块回归、实际四项编译拒绝、PM退役、配对APK通过，CodeQL按配置跳过。基于当前尚未注册宿主的DB-03，补独立动态业务目录删除模拟（保留全部共享模块、登记回归及真实APK/DEX检查），以及实际主业务到视频详情子事务授权、返回、父权恢复、轮次结束组合测试（受控runtime，不冒充真机）。
- 不改变生产业务逻辑及规范；远端强制合入保护未启用、真机未验收、DB-04宿主未接线；候选CI待核，不核销。

## ARCH-03（架构强制检测；整合 CI 48188853525 success，已合入 Main）
- 原独立候选 `758fc875f7498b4284b35748cb3d43ac71984fb5` CI 48185732680 success；整合基线 `fbe6b18d56382193b8d82b4ee1ac165eca332336`，保留 DB-03、RUN-AUDIT-01 及原有效检测/回归。16模块目录/注册/直接依赖 scope 门禁，公开顶层类型清单扩展，A01 两组反例与真实 Kotlin 四项编译拒绝。按 DB-03 已实现的 reading/transactions/ocr 直接依赖调整动态模块白名单，保留其唯一工厂和 ComponentReturn 接口，不允许公开实现类型。
- 无生产逻辑变更；整合 CI 待核，临时分支配置不得合入 Main；远端强制合入保护及真机未核销。

## GEST-R2（实际手势轨迹遮挡与未派发退避；原候选 CI 48178177075 success；整合 CI 待核）
- 整合最新 Main `21d3934c72195dabf4dcea4d0ee9b3d84957a1c9`，DB-02 Main CI 48178180363 success；生产与测试文件无冲突，保留 DB-02 模块、工作流、硬检测及登记。原首轮 CI 48177981599 因 runtime 非必要 ScreenRect import 被门禁拦截，删除该 import 后既有授权回调正常推断类型，原候选 CI 48178177075 success；CodeQL 按配置跳过。整合验证待核。
- 基线 `297e05d1261787de5d53369af42dec882c9f43e7`，Main CI 48175592857 success；GEST-R1 Main CI 48170366865 success。第三次真机无普通浮窗，遮挡诊断定位窗口3/type3、bounds(672,56,720,1572)，原授权区(0,156,720,1356)，115次 NOT_TARGET/1次 STALE，无实际派发。具体系统功能及旧实际路径没有直接证据。
- 保留所有手势算法、参数、同源预览、原业务授权区及窗口/租约门禁。由原不可变 GestureSpec 计算包含所有触点/控制点/连续段的保守整数像素包络；宿主最终 guard 验证包络不越授权区，原 WindowQuery 对包络校验真实遮挡、代次及窗口；仍逐物理段复核，不按窗口类型豁免系统侧栏。包络而非精确曲线相交，复杂曲线可能保守拒绝，待设备验证；截图及编辑器保护不变。
- 原 runtime 以同叶/窗口/语义意图的单份未派发退避记录复用已有阶梯及唯一调度器；事件可立即唤醒只读观察及跨业务交接，但不再因自身窗口事件或回执立即重复派发。当前失败同叶自动执行暂缓至退避期限，新的合法窗口/所有者可推进；未派发记录不等于动作成功，正常完成和撤权清理。已派发未知及物理槽保护原样保留。B04 增完整曲线/多段包络断言，A03 强化真实 runtime 正反向窗口授权、事件风暴下退避和恢复；原断言保留。真机 NOT_RUN，不核销。


## OBS-S8（故障聚合与截图取证准入；回归修正 CI 48172501973 success；最新架构基线整合验证待核）
- 最新基线 `0fce4fc7d075faff235f3387b34e5c193994949c`，保留 ARCH-02B/GEST-R1 及全部实际手势安全判断。第一轮 OBS-S8 独立 CI 48167581005 success；整合其观测生产代码和42项B05测试。关闭浮窗真机166事件、19次现场，9次NOT_TARGET、9次CAPTURE_BUSY、1次BUSY，窗口修订60；不认定具体阻挡窗口。
- 唯一 captureWindow 合同显式目的，故障取证在API34+指定窗口使用共同目标身份/区域/代次/时效校验，不再拒绝仅遮挡动作区域的窗口；API30–33屏幕裁剪及业务OCR截图保留原遮挡规则、隐私遮罩和权限，未增加截图入口。明确平台限制：旧系统真实遮挡时仍可能拒绝，不能把外部窗口作为目标证据。
- 取证前/系统回调/超时/帧校验/转换/后验/脱敏编码阶段及原Android截图错误码进入同一观测事件；节点不完整仍不得导出不安全截图。GEST-R1新增三项可视化标记合并为一个结构字段，保留事实且不超过观测闭环字段上限。现有A04补目的分支与运行层真实回调传播回归。
- 同动作原因/结果关联、同根事务和故障作用域聚合、暂态查询、相同现场字节复用、导出后保留后续引用沿用已验证 OBS-S8；整合CI 48171408098 架构与配对APK成功，运行授权原用例第608行因新增FAULT_SCOPE诊断字段使旧完整对象相等断言失配；仅补齐预期字段，保留STALE、无窗口、无节点和不调用截图的全部原断言。修正后CI 48172501973 success（架构、全模块回归、Main/OCR APK构建签名和发布均通过；CodeQL按原条件跳过）。最新 main 8e972b87715b8d2b2a0718cc34c7d248a798f903 仅更新 AGENTS.md，无源码或测试冲突；完整保留新规范，CI 48173633500 success。随后 ARCH-02C 合入 1e08bf3a6496209c7f2c0b5afa297f6098f2b8a8，保留进程所有者、公开能力与新架构硬检测，仅合并宿主取证字段、观测测试登记及原台账；最终整合CI待核。真机及T14未核销。未改变业务手势、OCR识别或规范。

## ARCH-02D（业务与宿主接口收敛；原候选 CI 48174947772 success；整合 CI 48182462165 success；Main CI 待核）
- 基线 `1e08bf3a6496209c7f2c0b5afa297f6098f2b8a8`，ARCH-02C 整合 CI 48172327813 success 且已合入，Main CI 48174276569 success；保留 GEST-R1 及 AGENTS 最新条款。
- 私聊具体实现 internal，唯一宿主工厂返回现有 RuntimeBusiness；公共会话/消息事务具体实现 internal，公开创建入口和仅 execute/resultFor 合同，资料和返回内部类型封闭，消息内部交接重试不再公开。继续按原有直接父事务选择目标、授权及调用，宿主仅按需创建；保持原有 AI/OCR/数据延迟初始化及全部观测事实，不改变业务逻辑。
- 宿主三个 UI 能力 getter 收敛为 App internal；现有 A01 检测追加公开类型清单、主业务接入、事务及 UI 角色反例；私聊删除模拟锚点同步。无新生产文件、Gradle 模块、规范或调度器；原候选 CI 48174947772 success（架构、回归、APK、私聊退役模拟）；整合基线 `815809f110d7413814f967c9be992eb21a73902e`，CI 48179895763 success，保留 DB-02、OBS-S8、GEST-R2，整合 CI 48182462165 success（架构、全模块回归、配对 APK 构建签名及发布、私聊独立退役模拟）；正式提交不含临时 CI 配置，仅补记验证证据。Main CI 待核，ACC/OBS 退役探针及 CodeQL 未运行，真机 NOT_RUN，不核销。

## GEST-R1（公共手势派发专项修复；CI_PENDING）
- 初始基线 `47959c730eeb4fbcbd470b30f825cbb9a616beeb`，main CI 48165671599 success；施工期间 ARCH-02B 合入，整合基线 `7f2b49959f324852d52215befdb3aaa4fa65e04b`，保留其能力边界、规范与检测规则。两份真机导出各18/10次最终窗口校验 NOT_TARGET，实际派发均为0；普通浮窗关闭后持续。源码确认专属轨迹 View 设置 IMPORTANT_FOR_ACCESSIBILITY_NO，与窗口归属核验依赖根节点冲突；旧导出未记录被拒绝的覆盖层，不能冒充真机根因已实证。
- 原轨迹 View 公开固定身份标记，仍由原非触摸/非焦点窗口配置负责显示。WindowQuery 只认可当前窗口中同包、同窗口ID、明确专属标记且非交互的无障碍覆盖层；不依赖平台可能缺失的标题，不放行未知或外部覆盖层。截图仍禁止轨迹遮挡，原目标、坐标、授权和物理回执不变。原 ACTION_GUARD_DENIED 关联第一阻挡窗口脱敏证据（类型/范围/层级/根归属类别/标记命中），不另建观测入口。
- 现有 A04 测试补真实判定函数正反例；原 B04/授权回归与硬检测不变。仅当前缺陷修复，不改真实手势算法、节律、普通浮窗/主业务、规范及检测规则。普通浮窗实际与操作区域重叠仍按原安全机制阻断；设备窗口归属与实际派发待验证，不核销。

## ARCH-02C（独立能力模块封闭；原候选 CI 48170284095 success；整合 CI 48172327813 success；Main CI 待核）
- 基线 `7f2b49959f324852d52215befdb3aaa4fa65e04b`，ARCH-02B 独立 CI 48167336704 success 并已合入；Main CI 48168355008 success。本批不修改 AI 协议、会话持久化契约、OCR 模型/绑定逻辑或观测留存/导出规则。
- AI 回复生成与用户配置接口分离；会话访问检查点与消息/发送记录接口分离；生产构造经各自唯一进程工厂，宿主私有权威实例，原测试注入构造保持 internal。OCR 识别及用户管理/预览分离，原 shared 工厂保留，绑定和配置存储 internal；安装管理仍供实际 UI 使用。
- Observation 保留原进程工厂，禁止外部直接构造；内部时间线/统计/恢复类型收敛，现有事实提交、用户导出、真实保存确认不变。既有 A01 检测补充全仓角色及所有者绕过反例，无新模块/生产文件。首轮独立 CI 48169652359 的架构反例误报现有诊断文本，收敛为实际引用匹配并补原诊断文本正例及工厂绕过反例；另首轮 App 单测编译发现四处 OCR 观测夹具直接调用旧公开构造；仅在现有测试文件使用私有构造反射建立独立夹具，仍走真实提交/导出，保留全部断言，不重新开放生产构造。修正候选 CI 48170284095 success（架构、回归、APK、私聊退役模拟）；整合 GEST-R1 基线 `0fce4fc7d075faff235f3387b34e5c193994949c`，CI 48170366865 success，整合 CI 48172327813 success（含 APK、私聊退役模拟）；最新 Main 仅新增 AGENTS.md 临时分支管理条款，正式提交保留该条款及 GEST-R1 全部实现，不含临时 CI 配置。Main CI 待核，设备 NOT_RUN，不核销。

## ARCH-02B（基础执行能力隔离；独立 CI 48167336704 success；Main CI 48168355008 success）
- 基线 `47959c730eeb4fbcbd470b30f825cbb9a616beeb`；ARCH-02A 独立 CI 48164363793 success，Main CI 48165671599 success。沿用现有模块及唯一权威实现。
- 无障碍 AccessibilityControl 仅用户状态、目标和设置，AccessibilityClient 仅 runtime 平台查询/订阅/授权编辑器与截图，两个 UI 改用 controls；同一服务、配置及连接权威，无新增状态。测试夹具移除不再属于 runtime 客户端的三个无效设置方法，原行为断言保持。
- 手势模块算法、校准、物理路径、策略配置及派发内部合同封闭；AndroidGestureSystem.create 仅宿主连接及真实授权，原默认设置与算法不变。业务仍通过语义请求及 runtime 授权；不删算法、不改坐标、节律、回执。
- 文字输入/消息解析沿用 ARCH-02A 已有最小权限类型，不重复实现。现有 A01 检测新增公开类型清单与平台/物理能力调用角色约束，两项反例登记；无新增生产文件、模块或管理器。独立验证 CI 48167336704 success：架构及全模块回归、Main/OCR APK、私聊独立退役模拟、签名及交付校验通过；相对候选仅临时 CI 触发配置不同，正式提交不含临时配置。Main CI 48168355008 success，CodeQL 按原配置跳过，真机 NOT_RUN，不核销。

## ARCH-02A（公共运行权限与页面交接收敛；独立验证 CI 48164363793 success；Main CI 48165671599 success）
- 基线 `8d5aecc8c5b1d8bca206cf44277a1d17e872862e`；PM-S4 main CI 48161998805 success。只改现有运行合同、必要消费调用点及原 A01/A03 测试与治理登记；无新增 Gradle 模块、调度器、状态所有者或规范修改。
- RuntimeControl 仅启停/运行查询；PublicRuntime 仅业务授权、观察及语义动作；EditorRuntime 仅授权编辑器能力；CaptureRuntime 仅当前证据和截图。由同一运行实例实现，宿主独占创建及注册，UI 不取得完整实现。原物理派发、回执、代次、安全校验保持；检测阻断跨角色能力扩张。
- 主业务统一 admissionRejection 单次裁决，删除四个空 onPage 覆盖，正常执行由业务请求下次唤醒间隔，统一退避和串行执行资源保持。异主正向页面出现时撤销旧根/子权及取消待决物理动作；普通子页/未知页不据此撤权；歧义不授予操作权。现有受控手工测试入口、订阅入口限制为 runtime internal，生产业务默认自动执行且必须实现 execute，禁止生产业务自行选择被动模式；保留现有页面通知合同和受控测试模式，后续不以删除测试保护为代价退役。
- 新增异主页面/未知子页授权回归及能力扩张反例，原断言保留。独立验证提交 `eb0d9f7a9c35860bf40ca6cef31fa29a00872ac9`，CI 48164363793 success：架构及全部登记测试、Main/OCR APK 构建、签名校验与私聊独立退役模拟通过。相对候选 `d7057bcf475ca4b4898a28d85a902a263ae84172` 仅临时 CI 触发配置不同；正式提交不包含该临时配置，仅补记验证证据。Main CI 48165671599 success；CodeQL 按原配置跳过；真实设备跨主业务切换、异常恢复仍未验收，不核销。

## PM-S4（公共子事务与恢复闭环收敛；CI_PENDING）
- 基线 `a628b294c4555029e525fba2a70869b212a7aad6`，main CI 48158177970 success；独立退役模拟 48157693550 success。仅现有公共事务及现有 A03 测试登记；不改公共调度、租约、手势参数、发送储存和规范。
- 复用 Navigation 物理回执等待；未知提交/未知回执不冒充未派发；当前授权及物理槽空闲后用两次独立页面证据确认到达/未到达；原来源稳定可延期结束，返回源仍稳定时重新定位现时组件提交新动作，绝不重放旧坐标或系统 BACK。页面确认和返回不强制正文重合；同窗口同标题结合实际授权导航，跨窗口仍需正向锚点。消息写入保留实际对方ID绑定、核验窗口及已有正向消息证据；证据不足时消息子事务仍可在确认父页面上交还操作权，不误发。
- 局部缺头像/滑动区/latest 等条件不升级主准入，已确认来源时安全延期返回；消息 proof 单次计算，手势回执等待复用，AI 单次快照变化后重读同一授权会话，发送前原完整身份/基线/投影/去重检查不变；新增 A03 三项（含实际 PublicRuntimeImpl、模拟物理未知回执、原地确认/新返回动作及原父授权恢复的组合回归），并强化现有身份反例。1..48/99+ 不能通过删除上游判断解决，仍受真实可验证最新消息覆盖及数据契约限制，多屏采集需另行决策。设备实际闭环、进程/服务中断授权恢复及跨业务交接未验收；不核销。

## PM-S3（私聊主业务执行精简；main CI 48158177970 success；独立退役模拟 CI 48157693550 success）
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

## DB-02（验证分支 CI_PASS，Main CI_PENDING）
- 原候选基线 `9a8b79af`；验证基线 `297e05d1261787de5d53369af42dec882c9f43e7`，保留 PM-S2～S4、ARCH-02A～C、GEST-R1、OBS-S8 等并行成果。DB-01 CI 48147333350 success。新增独立动态列表业务、实时安全区域、游标及原授权滑动回执，不依赖正文、媒体类别或 OCR 准入，不去重。
- 原3份脱敏树1164节点及7项原测试保留；仅适配最新 admissionRejection/execute 合同与 ACTION_PENDING 未决保护。临时验证分支 `816dd9d3` CI 48176980505 success，架构、全部登记测试、配对 APK 构建签名及 PM 退役检测通过；CodeQL 按原配置跳过。合入时移除临时分支触发配置，生产源码不变。真实首页到底无设备证据，不核销；DB-03/04尚未施工、不注册宿主。

## DB-03（CI_PENDING）
- 基线 `21d3934c72195dabf4dcea4d0ee9b3d84957a1c9`，DB-02 验证 CI 48176980505 success、Main CI 48178180363 success；完整读取既有规范及源样本。独立动态业务新增实际父子授权链、普通/图片/评论/视频内容结构与一次阅读预算，视频不计算停留；图片浮窗使用同一图片关闭组件。复用既有导航原返回闭环，仅增加 ComponentReturn 最小入口；不复制返回实现。
- 单独 DynamicText 只消费原 CaptureRuntime/OcrRecognition 读取必要字数，限制作用域、次数、时限与证据新鲜度；不保存图像或正文，失败未知并保守计划。依赖门禁仅允许该文件消费这两个角色，DB-04 才在进程宿主实际注入及注册。阅读预留纵向1800ms、横向2400ms（含派发等待的工程预算，非物理引擎硬时限）；实际结果由回执及页面新证据判断，到期不提交新阅读滑动，未决动作仍待真实通道释放。真机时间、OCR、页面跳转和全部闭环未核销。
- 新增10份脱敏详情节点样本及4项 B03 回归，保留DB-02 原7项和全部共享回归；临时分支触发配置不得进入 Main。完整工程验证待 CI；不修改规范及其他业务。
- DB-03 修复 CI 48180220359：原始图片浮窗证据确认 `tv_comment_content` 是非聚焦、非点击 TextView，但 editable=true；统一查询对 editable 隐藏文本的契约不变。仅在同一真实评论行头像/作者/时间结构下选取正文视觉区域，输入框结构及边界仍是采样前提；不读取 editable 原生文字，不扩充权限，不改测试预期。保留全部原有回归，复验待执行。
- 修复后候选 `56587407` CI 48182157166 success；在最新 Main `ed166f844bce331d9e6f2b2d83c0daac26d58d15` 整合 GEST-R2/ARCH-02D，保留两方台账和测试。按 ARCH-02D 封闭动态实现，宿主唯一工厂返回 RuntimeBusiness；统一返回仅公开 ComponentReturn 最小接口及工厂，内部实现封闭。OCR 仅由 DynamicText 实际消费，宿主工厂只传递角色。整合分支 CI 待验证；DB-04 未注册，不核销。
- 整合提交 `fceaa0185f26707dee1d2b0d6430a3ce1fd38ced` CI 48186766197 success：架构硬检测、全仓登记测试、PM 独立退役、配对 APK 构建签名与上传通过；CodeQL 按原配置跳过。合入基线 `69d9d960252539037a3c095abba6fecb52372424`，新增 RUN-AUDIT-01 仅台账记录，完整保留；移除临时分支触发配置，生产及测试源码与通过验证的整合提交一致。Main CI 待核，DB-04 尚未施工，真机未验收，不核销。

## DB-04（整合 CI_PASS，Main CI_PENDING）
- 最新 Main `e5ded7fc654de6568b9734a61fea7687835d4447` CI 48191542460 success；原 DB-04 候选 `9e49e041381300faa6f4693ba609f3552d2ac779` CI 48188834982 动态退役通过，但新增组合测试局部变量名遮蔽造成 Kotlin 类型不匹配。ARCH-03/04 已在 Main 建立模块依赖门禁、实际编译边界、动态父子闭环组合及唯一退役入口；沿用这些实现，不复制原候选测试或脚本。保留全部原有用例及测试归属，增强原 B03 根事务组合测试的工厂、冷启动阻断、安全区域、视频关闭组件及到底不重新准入断言；用显式 bounds 参数避免同名遮蔽。A01 原测试增强宿主唯一接线和退役残留断言。
- 实际注册动态业务并注入原 runtime、capture、OCR；现有运行事实直接进入统一观测。模块图仅增加 app→dynamic-browsing 已授权依赖；ARCH-04 退役入口增加实际宿主和 app 构建接线删除，其他回归与 DEX 断言不变。无新生产模块、独立脚本、规范修改或其他业务改动。整合 CI 待验证；真机未验收，不核销。
- 整合提交 `28e65a6c3456192d7e37da07bd08003cb8388f98` CI 48192945951 success，架构、全部登记回归、真实编译拒绝、动态和私聊独立退役（含 APK/DEX）、配对 APK 构建签名及上传通过；ACC/OBS 退役和 CodeQL 按配置未运行。合入时仅移除临时 CI 触发配置及补记验证事实，生产与测试源码保持一致；Main CI 待核，真机 NOT_RUN，不核销。

## RUN-S1（Main CI_PASS）
- 初始 Main 7280b5e962b09e585190a614c1ea4ce7edaebc2b，CI 48189406304 success；整合基线 `e5ded7fc654de6568b9734a61fea7687835d4447`，完整保留并行 ARCH-04 等变更。首段保持原快照，后续由实际前段完成回调触发，原引擎约束段序，运行层保留原预约、授权及实时窗口/轨迹安全。独立窗口状态修订用于拓扑读及最终校验，普通内容修订不再否决连续段；窗口状态疑义停止空间动作并原地释放，真实回执与未知排空不变。未改算法、业务、规范或架构检测。
- A03 新增2项、B04 新增1项；原测试只适配阶段参数。候选 3685470f13454d874ce29c6c5032875a886045d3 CI 48192028329 success；整合基线 bbb24ad62d9942b951476cad1e23f4cee51c78e7 CI 48193959671 success，保留 DB-04 全部变更；整合提交 `fa6f1251604b921ea24ab522e24f0396cb4ba262` CI 48195172082 success；架构、全模块回归、真实编译拒绝、DB/PM 独立退役及配对 APK 构建签名上传通过；CodeQL 与 ACC/OBS 退役按原配置跳过。正式合入仅恢复原 Main 工作流触发配置及补记验证事实，生产与测试源码保持一致，Main ed73746e46631a206981fc85a1e9a56a999a4e8e CI 48196307288 success。Android continuation、实际拓扑、同窗语义变化及事故复现 NOT_RUN；S2/S3、F11 未施工，不核销。

## RUN-S2（候选 CI_PASS，Main CI_PENDING）
- 基线 ed73746e46631a206981fc85a1e9a56a999a4e8e CI 48196307288 success。F03-F06：原状态所有者不变；叶权/新鲜证据谓词收敛，空闲及最终异步复核不删；事件源修订号用于已经覆盖事件去重，原状态采样与发布在权威锁内比较，保留真实事件及旧代次/旧订阅隔离。单一未派发检查点按原 owner/window/intent 拒绝重复提交，实际被拒绝的自动步骤复用已有退避间隔，其他 intent 不受整叶提前阻断。父子、主业务交接、取消/未知排空及编辑/截图安全保留。观测未发现足以支持修改的具体退化，仍待 S3 联合回归。
- A03/A04 各新增1项，原退避回归增加读次数上界；候选 `d24fb5fd2178fa8193620f7ed25a8e807821e2cf` CI 48199445132 success，架构、全仓模块回归、真实编译拒绝、DB/PM 退役、配对 APK 构建签名上传通过；CodeQL 按原条件跳过。正式合入只恢复原触发配置及补记验证事实，Main CI_PENDING。Android 实测、实际拓扑和事故复现 NOT_RUN，S3 与 F11 未施工，不核销。

## PM-R2（返工候选 CI_PASS，Main CI_PENDING）

- 基线 `7b7b57166a012fb046d047cac7a546488777fa25` CI 48239414244 success；前次 PM-R2 虽通过 CI，用户真机确认整屏普通私聊已读仍继续下探，直至物理底部。原因：原 readBoundary 将全行完整、匿名、重复、上下裁切条件和额外两次稳定采样用于方向决策。已授权新契约：有效私聊页面中存在可见普通未读徽标且未达物理底部才下探；无该证据（含启动时、仅系统未读、边缘裁切、身份不完整）立即进入上行遍历；无效/部分/截断页仍拒绝。没有未读证据不把 UNKNOWN 变成 READ。
- 仅在 Inbox 原行解析提前复用归属徽标及现有 badge()，已知系统行排除；仍具未读徽标但缺时间或完整身份的行不能漏掉方向证据。readBoundary 直接取反；正常边界双采样退役，含未读的物理底部及顶部/历史底部证据确认保留；完整行/重复/匿名检查仅用于原可操作性和历史完整覆盖，UNKNOWN 不点击、不核销。既有单一运行授权、手势、回执、历史补查与清除规则不变。动态浏览非消息列表，不适用该契约。
- B01 替代原方向限制断言：boundaryNeedsTwoIndependentStableReadObservations → readBoundaryImmediatelyReversesEvenAtStartup（启动整屏无未读、从未读到已读立即反向、partial/truncated拒绝）；unknownBadgeAndClippedRowsCannotProveReadBoundary → unreadDirectionDoesNotDependOnRowIdentityOrActionability（匿名、重复、缺时间有未读、UNKNOWN 不点击）；lowerClippedRowRequiresPositiveReadEvidenceBeforeReversing → lowerClippedRowUsesOnlyVisibleUnreadEvidenceForDirection（无徽标/不可见徽标不阻断、明确未读阻断、目标不可点击）；upperClippedRowDoesNotBlockBoundaryAndIsProcessedWhenExposed 保留并加强 7px 裁切场景、后续露出真实未读。系统单独/混合、物理底部选择顺序、顶部独立证据、历史清除否定保护与容量测试保留，因删除正常边界等待而调整相应调用次数，不取消其独立断言。
- 无新增生产文件或状态机；仅当前私聊范围。前次候选 e24ea4c8c8766c4cf13677678a62dad0f01eaddf CI 48214413646 success，Main 3adb982e7c97dd5d3b24dcc6d4becb863a0155d8 CI 48215921756 重跑 success（历史结果不等于本次真机验收）。候选 cea37009aa95c3496663bd00fe90d1e5362c99ae CI 48241497811 failure：架构与双 APK 构建通过，私聊测试编译因 NodeSnapshot 非 data class 不支持 copy() 失败；仅修正原测试夹具构造，保持全部断言和生产源码，修正 `f0cd48161cd510024d2c1972c79682690647cde6` CI 48242506284 success（架构硬检测、全模块回归、实际登记测试、真实编译拒绝、主程序与 OCR APK 构建签名及发布均通过；CodeQL 按原配置跳过）；正式合入只恢复 Main 原工作流触发配置及补记验证事实，生产/测试/测试登记与验证候选一致；Main CI_PENDING；设备 NOT_RUN，不核销。

## RUN-S4/S5（联合候选 CI_PASS，Main CI_PENDING）

- Main 基线 `83f03e990b599e9daa6cf21e4a854c3dee80da65`（并行变更保留，CI 48245574214 success；前一基线 573c20c250969a3f4c5d7c38ce9d88b6504c163d CI 48243256504 success）。真机事件 661–667 出现 CONTINUATION_3_BUSY 后 CANCELLED；旧日志未标识具体占用者。QueryAdmission 现将业务查询/动作窗口检查共用 business 槽，故障节点树与截图已有独立槽。运行层 tick、私聊/浏览、公共会话/消息/资料/导航事务经统一 refreshPage；编辑器/业务截图走原授权和空闲检查；观测走独立故障入口，未发现已接入宿主另设业务节点查询链路。
- S4 原处修改 tick、driveAutomatic、refreshPage：未收到结果的 pendingAction 持有动作区间，暂停普通采样，直接请求返回 BUSY 但不访问平台、不制造页面故障；复用预约，不引入新槽、优先级队列、状态机或重试。采样开始前锁内对账/失效旧页，提交仍需要真实新鲜页；已预约动作阻止后续采样，首次及每续段的窗口/遮挡/授权/拓扑校验不变。结果唤醒原采样；UNKNOWN 只读重检，物理写槽等 drain。真实拓扑变化立即阻止续段；同窗主业务身份在恢复新鲜采样后确认，不能靠内容变化猜测；真实异主证据仍撤权，排空前不授权新业务。
- S5 自动无匹配仅记录 UNKNOWN 原因、不提交 faultContext；显式正常拒绝不再 FAILURE 或误关联旧任务；真实准入回调异常仍 CALLBACK_FAILED。未准入的 budget/node unavailable 是观察等待，PLATFORM_ERROR 为独立基础设施故障；已建立主权后原页面/动作故障和已签发对象历史取证保留。观测宿主/归档算法不改，不增加冷却或去重。
- 测试：continuousDispatchKeepsOriginalReservationAcrossContentRefresh → continuousDispatchDefersPageReadsUntilResult（原请求/首次/续段/回执断言保留，追加主动及后台读次数和结果后新页）；establishedChildGestureSurvivesContentButHandoffWaitsForPhysicalDrain（拓扑变化拒绝续段，UNKNOWN 后确认异主，禁止新权直至 drain，旧回调不得污染新权；同窗身份确认时序依授权新契约调整）；persistentAutomaticRejectionCapturesReadOnlySceneBeforeAnyLease → automaticAdmissionWaitingIsNotAFaultAndAuthorizedFaultStillCaptures（两次等待不取证、真实授予后故障仍取证，保留变化修订证据）；newBudgetRejectionsRequestFaultEvidenceBeforeAdmission → budgetWaitingBeforeAdmissionAndActualFaultEvidenceAfterAdmission（四类预算前后分层及前置真实平台故障）；B05 explicitFaultEvidencePreservesOutcomeAndReadsOnce 增普通等待不建 Incident、明确授权故障仍取证，观测不改写结果。
- 两个独立原因，同一原责任文件联合验证；无新增生产文件，不改业务、无障碍、手势和观测生产实现。候选 `2a1ab646914ccd311e412ee50eb9d194721a5537` CI 48246186103 success（架构硬检测、全模块回归、实际登记测试、真实编译拒绝、配对 APK 构建签名及发布通过，CodeQL 按原配置跳过）；正式合入仅恢复 Main 原工作流触发配置及补记验证事实，生产、测试及测试登记与已验证候选一致；Main CI_PENDING；Android 实际竞争、同窗内容交接及取证设备复测 NOT_RUN，不核销。

## RUN-S3（最终组合 CI_PASS，Main CI_PENDING）
- 基线 `76e81628dcb1b7e1f39c3a7f67bfde6c7726b450`；RUN-S2 候选 CI 48199445132 success，Main CI 48200952990 success。按原任务书 22–24 节，本批验证为主；不改变生产算法、规范、架构门禁或业务期待。实际宿主 FreedomApplication 181–185 已注册私聊及动态（DB-04），纠正固定审计基线“动态未注册”的历史事实，不据此宣称真机闭环。
- F01/F02：原 GestureRequestGuard/GestureDispatchGuard 传递段序，GestureEngine 约束连续段与顺序，AndroidGestureDispatcher 从前段真实完成回调派发；runtime.actionGuardRejectionLocked 首段 freshEvidenceLocked，后段原预约+共同 ownsLocked/拓扑/真实目标校验，原 pageVersion 回执；退役的是首段 raw revision/page 对象强等式对后段的永久限制，未删除首段校验。F03/F04/F06：原 runtime ownsLocked/freshEvidenceLocked 分工，isPageCurrent 仍含空槽；事件携带原 raw revision，已覆盖事件不重复撤证据，未知覆盖保守失效；原异步两端复核、epoch/订阅隔离及真实写后失效保留。F05：driveAutomatic 不再以 owner/window 整叶等待，submitAction 原 owner/window/intent 截止时间及 deferredRetry 本轮调度保留，其他动作成功不消除原失败 intent 截止时间；旧整叶阻断退役。
- F07：admit/handoffOnPage/authorizeChild/completeChild/release 保留；他主真实正向入口或 ADMISSION_IDLE 证据才切换，未知过渡不撤权，父子归还不重走主准入。F08：MessageVisualOcr.complete 持原 page、原行 crop、callerCurrent、请求 deadline，MessageTransaction.frame 失败后原 3 次重读；currentConversationEvidence 可重绑同一会话且模型配置隔离由 AI 拥有。不能证明旧图像/新行等价，未放松 OCR；无已复现 AI/OCR 调用侧缺陷，不改。F09：TextInput/InputExecution 每段独立精确读写；MessageTransaction reserveDispatch/verifySend 依真实新 outgoing；Navigation 真实页面确认和返回。F10：原 RUN-S3 基线 factLocked runCatching sink、readFaultScene 原 scope/时间/窗口/资源、QueryAdmission 保持；整合基线 OBS-S9–S11 已将旧 runtime 取证回调替换为 AccessibilityFaultContext（detached fault-point facts），runtime.factLocked 仅发送真实事实，取证由观测宿主和无障碍既有只读入口负责，不以取证裁权。最新合同以现有 OBS 治理证据为准，不恢复旧实现。F11：独立 PM-R2 AUDIT_PENDING，原 Inbox 及遍历规则不变。F12：generation/connection/configuration/pageVersion/raw revision/topology/物理槽各自隔离，未合并。
- 回执调用点核对：PrivateMessagesBusiness.onActionResult 370–375、DynamicBrowsingBusiness.onActionResult 117–122、DynamicReadingTransaction.onActionResult 63–66、Navigation.receipt 170–176 均匹配原 auth 实例/pageVersion/actionId；ConversationTransaction/ProfileTransaction/MessageTransaction/公共返回统一委托 Navigation，不把刷新后的 version 替代原回执。私聊/动态父子完成仍以原结果和新父页证明为准。以上为当前源码核查，不代替设备验证。

### V01–V12 生产入口及证据映射（原候选及前次整合 CI_PASS，最终组合 CI_PASS；平台端替身不计真机）
| 验收 | 已登记用例/执行入口和预期 | 剩余证据 |
|---|---|---|
| V01 | A03 continuousDispatchKeepsOriginalReservationAcrossContentRefresh；实际 runtime + 测试平台：首段接受，内容 revision/page 变化，后段允许，原回执关联；B04 continuationGuardRejectsSkippedAndDuplicatePhysicalSegments 经实际引擎约束段序 | Android 实际回调及真实 COMPLETED NOT_RUN |
| V02 | A03 finalDispatchRejectsRevocationAndStaleWindowAndIgnoresLateReceipt、coordinatesComeFromCurrentBoundHostAndRejectStaleOrCopiedEvidence；旧首派发证据/复制拒绝 | 真机 NOT_RUN |
| V03 | A03 continuationRejectsTopologyChangeDuringFinalValidation、establishedChildGestureSurvivesContentButHandoffWaitsForPhysicalDrain；拓扑变化和同窗口正向异主撤权拒绝空间移动 | 真窗口/实际指针原地释放 NOT_RUN |
| V04 | A03 stoppedOrRevokedChildrenCannotReturnOrReacquire、blockedBusinessDoesNotDelayPlatformRevocationOrPermitOverlappingSteps；A04 reconnectionReplacesSubscriptionAndRejectsOldLease；旧运行/连接/回调不可串线 | 设备断连/配置切换 NOT_RUN |
| V05 | A03 nestedChildReturnsOnlyToItsDirectParentWithoutReadmission、onlyCurrentAuthorizationMaySubmitAndPendingActionBlocksHandoff；B03 rootAuthorizesVideoChildReturnsAndCompletesRound；共享 unknownReturnReceiptRecoversThroughRealRuntimeAndFreshPageControl | 真实导航 NOT_RUN |
| V06 | A03 finalDispatchRejectsRevocationAndStaleWindowAndIgnoresLateReceipt、continuationRejectsTopologyChangeDuringFinalValidation；A04 onlyVerifiedOwnNoninteractiveOverlayMayPassWindowGuard；B04 staleCoordinatesAreRejected、trajectoryBoundsIncludeControlPointsAndEveryStroke | 实际遮挡、旋转、窗口 stamp 并发 NOT_RUN |
| V07 | A03 undispatchedAutomaticActionsUseBoundedRetryDespiteWindowEvents、sameLeafMayChooseDifferentActionDuringUndispatchedBackoff；500ms/1s 间隔、读次数上界、其他 intent 允许 | 30s 长期真实场景 NOT_RUN |
| V08 | A03 establishedChildGestureSurvivesContentButHandoffWaitsForPhysicalDrain；B04 unknownReceiptKeepsPhysicalSlotUntilLateTerminalDrain、queuedCancellationAndPlatformReceiptKeepExecutionSerial；B01 drainedUnknownScrollUsesFreshEvidenceWithoutBlindReplay；共享 onlyExplicitNotDispatchedReopensAnActionStep | 真机物理回执与释放 NOT_RUN |
| V09 | A03 editorUsesCurrentOwnerAndExactPageAndRechecksAtFinalDispatch；input confirmsEveryCumulativeWriteAndFinalText、detectsUserEditAtFinalCompareAndDuringDwell、targetLossAndUnknownWriteNeverTriggerAnotherWrite；共享 sendConfirmationRequiresNewStableOutgoingAfterExactTail、sameTextIsNotConfirmationWithoutStableIdentityAndExactRevision | 真机输入/真实发送 NOT_RUN |
| V10 | A03 screenshotRequiresAuthenticCurrentPageAndRevocationInvalidatesCapture；共享 modelRequestRebindsFreshSameConversationButRejectsChangedTargetOrRevocation、changedProjectionCannotReuseModelDraftAndPartialTextCannotConfirmSend、actualParserProjectionReachesTransactionDataWithoutReinterpretingRawText；AI cancelledOrChangedContextStopsRetry；OCR cancellationTokenCannotRetireAnotherCallerOrItsSuccessor、lateRequestDiagnosticsCannotBorrowNewCorrelation | 实际截图+OCR行匹配、AI实时请求 BUSY 组合 NOT_RUN |
| V11 | A04 faultEvidenceUsesReadOnlyPurposeAndPreservesPlatformFailureStage、concurrentQueryIsRejectedWithoutWaitingAndPermitIsReleasedOnFailure；A03 explicitFaultSceneUsesOnlyCurrentAuthorizedTargetAndRejectsChangedRevision、establishedChildGestureSurvivesContentButHandoffWaitsForPhysicalDrain；observation storageFailureDoesNotRejectOrBlockEventSubmission；原事实与故障取证失败不裁决业务 | 实际故障读与业务读竞争 NOT_RUN |
| V12 | B01 readBoundaryImmediatelyReversesEvenAtStartup、unreadDirectionDoesNotDependOnRowIdentityOrActionability、unreadCountUsesOwnedBadgeAndFireCannotCreateUnread、physicalBottomFallsBackAndSelectsBottommostUnreadBeforeTop、historyStartsOnlyAfterOrdinaryTopAndCanSelectAnAlreadyReadVisit、completeHistorySearchClearsAbsentVisitLocatorsAndRetainsAmbiguousRecords；B03 authorizedScrollWaitsForReceiptAndFreshViewport、scheduledClicksRequireReturnAndMayRevisitSameVisibleCard、temporarilyUnavailableScrollDoesNotConsumeSlotOrCompleteVisit、completedVisitDoesNotImmediatelyReadmit；共享 profileFingerprintDoesNotDependOnIdAndScrollExcludesFixedActions | 私聊/动态/资料页全实际调用链与事故复现 NOT_RUN；F11独立 |

- 新增 A03 一项组合回归：真实 PublicRuntimeImpl、正向异主页面、测试平台端提交/回执、普通内容 revision 变化、继续段、未知回执排空与观察 sink 抛异常；验证旧子权/旧结果不可越权进入新业务，不假冒 Android 真实派发。原候选 `713de27710865b3a06336506ce9842f3b01e0c94` CI 48201464786 success，架构、全模块回归、真实编译拒绝、DB/PM退役、配对APK构建交付通过；整合基线 `891ced1f69db87b2d0fa61f9deeb5872c0d52c6f` CI 48210587975 success，保留其5个并行提交所有生产及测试成果；前次整合 `6ac9050080eac21dde676b37279a16a9e86b4695` CI 48213322531 success；最终组合基线 `3adb982e7c97dd5d3b24dcc6d4becb863a0155d8` 已合入 PM-R2（其候选 CI 48214413646 success，Main CI 48215921756 首次失败于既有 ObservationTest.persistentAdmissionEvidenceIsDecidedByObservationNotRuntime 的断言，失败任务已触发重跑，未修改观测实现或测试）。保留 PM-R2 全部生产源码和回归；F11 以独立 PM-R2 最新记录为准，不恢复其旧边界。最终组合后续修复复验见下；真机未测不核销。

- RUN-S3 最终组合 `c6787f821ce0dc19f3dc119e489759e0f1ed78e3` CI 48217837949 failure，架构、APK构建及退役通过，测试失败于 ObservationTest.persistentAdmissionEvidenceIsDecidedByObservationNotRuntime:73（read 已触发但 PAGE_FAULT_SCENE 未进入时间线）；PM-R2 Main CI 48215921756 重跑 success。静态链路 Observation.observePageFault.finish → pipeline.submit → ObservationCodec.validate → scene_incident_id 通用 textRejectReason → phone：自产 UUIDv4 的连续数字/连接号可以匹配 phone；固定样例 12345678-1234-4abc-8def-abcdefabcdef 实际正则命中 12345678-1234。未取得失败运行的随机 UUID，不宣称证实两次失败的具体值。修复原 ObservationCodec，仅此结构化字段、PAGE_FAULT_SCENE、存在 parentEventId 且 canonical UUIDv4 时识别为 ID，其他隐私/格式/确认/容量规则保持不变，原事件关联仍由 incident owner 核验；不改取证、业务、调度、权限或测试旧预期。新增 B05 generatedIncidentUuidDoesNotBecomeSensitivePhoneText 走 Observation.submit/recent/encode/decode，固定失败边界及6项负向断言；保留原持续准入取证回归。复用原最终组合验证分支，不另建分支。修复 `d6401a7a029da1f263f5e776ad8e94b08d8fc184` CI 48218849705 success，架构硬检测、全模块回归（含原持续准入、UUID确定性、RUN-S3联合及PM-R2）、真实编译拒绝、DB/PM独立退役、配对APK构建签名发布通过；CodeQL及ACC/OBS退役按原配置跳过。正式合入仅恢复原工作流触发配置、补记验证事实，Main CI_PENDING；设备 NOT_RUN，不核销。

## DB-OCR-01（独立 CI_PASS，整合 CI_PENDING）
- Main 基线 `7b7b57166a012fb046d047cac7a546488777fa25` CI 48239414244 success；PP-DEV 只读基线 b61a5b7eed16bdbefa381ceb5146ae64a2ac4412。PP-DEV MainActivity/应用/OcrManager 已有后台预检、前台显式授权激活、复用 Binder；实际 bindService(BIND_AUTO_CREATE) 与 Main 一致，不能据此认定 Android 拒绝已修复。真机独立识别 3891ms/25行，动态 1s 批次限制，后续独立扫描仍实际返回 false。采用唯一进程宿主一次 service-only 预检，无 Activity 启动、不等待业务准入、不新增管理器。连接等待、重新发现和重试消费真实 OCR 请求期限；取消时不继续尝试。
- 动态仍以原生安全文字优先，统一批次准备使用现有60s上限，保留每组最多4个缺失裁剪，首次 OCR 异常停止本批余下识别、保留两组原生计数；阅读时间从准备结束开始计算，原阅读算法/手势和返回保持不变。原始图片评论 TextView 实际具有 editable=true、ACTION_SET_TEXT，不将其冒充只读，不放开原生文本保护；CAP 的原始结构不变，只强化真实 EditText/SET_TEXT 的文本排除并维持后代保护。既有断言保留，补3项测试与原 A04/B03 断言。平台根因未闭合；真机 OCR 冷启动/后台连接/跨业务复用均 NOT_RUN。待全仓 CI，不核销。
- 首轮 CI 48241017062 架构门禁拒绝 `NodeCapture.kt` 的 `ACTION_SET_TEXT.id in actionIds`：该语句只读取已经采集的动作元数据，强化输入保护，并无执行入口。沿用 CAP 唯一采集器原有元数据登记方式，只增加该精确成员表达式；原 performAction 等动作阻断不变，补充允许只读成员检查及拒绝独立取动作常量、真实写入的反例。复验待执行。
- 候选 `5a2a134097223ff9194d72447ce5a3616b0c325d` CI 48241256866 success；架构、全仓回归、DB/PM 退役、配对 APK 构建及发布通过，CodeQL 按配置跳过。按用户授权把进程启动预检线程及一次性启动状态、关闭取消和退出清理移至原 OcrManager；现有 operationLock 串行资源复用，后台等待可中断。FreedomApplication 只调用 `ocrOwner.startBackgroundPreflight()`；不扩展 OcrManagement/OcrRecognition 接口，不建立新线程所有者。A01 原业务能力边界测试新增宿主同步预检和外部启动旁路反例；不改变原三项修复的行为目标，复验待执行。
- CI 48242636705 新增预检归属反例未触发：测试误调用 business_capability_boundary，而实际门禁在 independent_capability_boundary。将两条反例和正例移入既有独立公共能力测试，断言内容与生产规则不变；原有效测试均保留。复验待执行。
- 最终独立候选 `0ecd2e4d94c70ee501112a0e228a82d687027f7c` CI 48242807196 success：架构硬检测、全仓回归、实际编译拒绝、DB/PM退役及双 APK 构建签名发布通过，CodeQL按配置跳过。最新 Main `573c20c250969a3f4c5d7c38ce9d88b6504c163d` 已并入 PM-R2 简化未读边界，生产代码无交集；保留其全部私聊生产/测试及账本、责任记录，OCR 相关三项登记用例独立增量合并，原候选所有生产/测试 blob 不变。整合复验待执行；真机绑定根因未闭合，不核销。

## PM-ORDER-01｜私聊执行顺序与昵称ID关联（整合候选 CI_PASS）

- 基线 `08c2e71cfd46cf25390449e0957f142e2735fce1`，Main CI 48290666739 success。授权范围仅业务顺序及旧链路退役，不修改规范、模块依赖、存储格式、消息发送及正常/历史遍历契约。
- 原流程：列表行→会话→消息解析/方向/同根头像→资料ID→返回会话。新流程：选中列表行→同一行归属头像→现有 ProfileTransaction（继承授权）→真实返回列表→原 bindVisit→重新定位同一列表行→会话→消息→返回列表。旧 peerAvatar、PEER_AVATAR_UNAVAILABLE、profileResult、identityBound 退役；原资料页、消息解析、统一导航、原预期ID冲突保护不变。资料页事务仍位于既有公共事务边界内部，前置状态在归还后释放。
- 本阶段不把临时历史检查点当长期身份库，尚无长期匹配时仍需采集；第二阶段再接入长期昵称与ID匹配。无有效ID、绑定失败或目标失效不发送，原检查点保留，正常业务续接不改。
- B01 listAvatarBelongsToItsOwnCompleteSelectedRow（同名不同目标、裁切、非用户）；A03 profileEntryUsesOwnedListAvatarWithoutConversationMessages（直接列表头像、跨行、缺失、部分及失效目标）。第一阶段候选 ba8c5ab87da3e105c48538551569b1e119f63686 CI 48316610546 success；Android实际列表头像导航、完整业务闭环 NOT_RUN，不核销。
- 第二阶段：原数据所有者中新增独立 ContactIdentity，按 platform/contactId 唯一存当前昵称，精确查询仅唯一 ID 命中；同名多ID保留歧义，同ID改名替换旧昵称，未建立身份时直接采集，新ID正常新增。独立于任务检查点/消息历史，复用同一加密快照，所有原数据变更用命名 copy 保留身份记录；codec v8 读取 v1–7 不猜测身份；8192 条及既有8MiB限制，实际存储失败明确延期而非伪造成功。原单账号本地范围不扩大。
- 正常/历史精确目标的唯一匹配先持久化 visit 绑定，再跳过 ProfileTransaction；可见同名多行或历史变更行继续采集，历史预期ID冲突保护保留；重新定位仍使用当前行。实际采集先 bindVisit 再 rememberIdentity，不用缓存命中刷新身份。昵称本地唯一不等于平台全球唯一，未见过的同名/改名身份无法仅凭昵称排除，真机未测。
- 现有 ConversationVisits 精确增加 lookupContactId/rememberIdentity 两个方法，独立能力硬检测同步登记这两项，其他权限/边界/安全检测不变；无新增模块/文件。B06 identityRecordSurvivesVisitCleanupHistoryExpiryAndRestart、identityLookupPreservesSameNameAmbiguityAndUpdatesById、identityCodecReadsVersionSevenAndDoesNotPublishFailedWrites；B01 nicknameFastPathDoesNotChooseBetweenVisibleSameNameRows；A03 cachedEntryCannotReplaceAnAlreadyBoundContact。第二阶段整合候选 85a31d930ff13ae05e8efc706980553226bec647 CI 48318611298 success（架构、全部登记回归及实际测试结果、真实编译拒绝、配对APK构建签名及发布均通过；CodeQL按原配置跳过；当前工作流无完整私聊模块删除模拟步骤，本轮未执行）。
- 最终阶段核对实际 main HEAD 与基线 08c2e71cfd46cf25390449e0957f142e2735fce1 一致，无并行变更；检查16个相关源码/测试文件，peerAvatar、profileResult、identityBound、PEER_AVATAR_UNAVAILABLE、onIdentity 无残留，原资料页及消息解析保留，确认长期身份记录与未完成访问记忆及30天消息清理分离。整合提交仅恢复 main 原工作流触发配置并补记事实，生产及测试源码和检测规则与已通过候选一致；Main CI_PENDING，真机 NOT_RUN，不核销。

## PM-C02 / PM-C03｜补偿逻辑退役

- 基线 `1c70c59c3d71939ef154f3891239afdc7c7803af`，Main CI 48321096436 success。用户授权仅两项；消息生成前失败续接及 AI 固定回复不施工，不新增补偿层。
- PM-C02：原 bindObservation 截断方向未知之前的消息、frame 用 minOf 缩减明确数量。现 bindObservation 接受原未读数量，证据尾部须覆盖全部明确数量，历史不可靠前缀可隔离，未读缺证不缩减或猜测，原 count 传递 reconcileLatest/Frame；方向/结构/发送保护、无数字预览证据及媒体处理保持。A03 knownUnreadRangeCannotBeShortenedAfterDirectionUncertainty 走实际解析器与绑定入口，覆盖4/3缺证、2完整尾部、完整4、超出5。
- PM-C03：用户确认正常返回列表位置保持。删除 Flight.origin、全视口副本及返回时提示比较触发 reposition；保留真实返回确认、原遍历阶段及选中目标失效的唯一 reposition 调用。B01 returnedSelectionContinuesUpwardWhenVisibleContentChanges 走原 Traversal，正常返回内容变化后继续选择并向上，不是设备级导航验证。
- 仅两处生产文件、现有两处测试文件及登记；无新模块或规范/门禁修改，临时CI触发仅候选分支。整合候选 83fafad90f566d389aff416af0409ec1a914cb50 CI 48327476676 success（架构、已登记回归及动作安全、配对APK构建签名与发布通过，CodeQL按配置跳过）；Main 与候选生产/测试内容一致，恢复原工作流触发配置，Main CI_PENDING、真机 NOT_RUN，不核销。

## DB-R / OCR-R 独立整合（CI_PASS；待最终 Main 整合）

- 用户裁决：OBS-R 暂列候选，不进入 Main；候选 `01e9897440b5573e0b3dcdacb5ff5130515f564b`（CI 48299532341 success），原联合 `5f4ea2b3d7debbb3946558e5ebaa1bc41fdcc9b7`（CI 48315919999 success）保留但禁止整体合入。与正在施工的观测专项存在契约冲突，后续另行逐项裁决。本次不修改 observation、runtime、accessibility、宿主观测接线或其他业务事务的 OBS-R 改动。
- Main 基线 `08c2e71cfd46cf25390449e0957f142e2735fce1`，DB-R S4/S5 `e1244bb25da1fa5c98219e9b87e832bdddcc4b8a` CI 48303177578 success；OCR-R `30a4ae549e9e38e90ffc69407f6af95072041e4e` CI 48310680808 success。独立摘取动态首页/详情身份与动作条件分离、局部动作及图序恢复，以及公开 OCR 识别能力解耦、输入前日志、截图失败与异常报告。动态事务移除 OBS-R 增加的5处故障上报及新快照参数；OCR-R 新增截图/识别错误仍走 Main 原 reportPageFault(auth,reason) 接口，不引入新观测契约；后续 OBS-G 按其统一事实接收契约迁移该调用。识别算法、模型、手势及 AGENTS 不变。
- 保留 B03 动态原用例和新增4项、A01 OCR 原测试强化及新增1项，按原归属登记；OBS-R 的生产、测试、台账变更未纳入。此前联合 CI 不等于此次剥离验证；本分支重新执行全仓门禁、实际编译拒绝、DB/PM 退役、配对 APK，临时工作流不进入 Main。设备 NOT_RUN，不核销。

## OCR-B 专项（B1/B2/B3/B4/B5 CI_PASS）

- 用户授权：B1 永久失效连接释放；B2 已采集必要诊断字段恢复；B3 唤醒完整退役；B4 FRDM 插件启用开关退役；B5（原 OCR-B07）插件不得主动终止自身进程；保留正常预检、识别算法、安全隔离。各阶段独立提交，最后与最新 Main 一次整合。OBS-R 保留独立候选，不合入。
- B1 施工基线 `5eeb53385b535ff410ab484a9fd3e0772943cf75`，独立 DB/OCR CI 48317553897 success；Main 最新核实 `b659ebdb8eea84a19025b889c536751fe0c01379`。OcrPluginBinding.fail 原仅清除代理、标记失败，永久注册留至闲置或后续调用；本次复用原关闭路径原子置 closed、保留原失败、唤醒等待者、撤销旧代理/验证身份；无在途租约立即解绑，有在途 IPC 由原 lease 结束时解绑，不依赖5分钟闲置；OcrBindingRegistration 用原子一次性释放防回调/初始化并发重复解绑。普通 onServiceDisconnected/Binder death 仍仅退役代理，保留 Android 自动重连，不新增重试、主动连接或管理器。
- A08 原31项保留，新增终态释放与初始化异常收尾竞争的实际注册对象回归1项；B1 候选 `bcad7f843fc012e5bfe75cd344b5d456c27dea81` CI 48331953664 success；Android 真机 onBindingDied/后台绑定及系统拒绝原因 NOT_RUN，不核销。工作流仅本专项临时分支触发，最终还原 Main 工作流。
- B2：基线 `bcad7f843fc012e5bfe75cd344b5d456c27dea81`。OCR 自有 hostFacts 白名单恢复服务组件、原安装版本及毫秒更新时间（UTC ISO-8601，无损）、固定服务进程/权限、Android 服务 UID、连接注册/代理代次、旧代理退休原因及兼容核验版本；原回调补携带已有注册代次，非新增采样。仅可信宿主解析，原始异常文本/用户内容、未知进程/权限、非法或溢出数值不进入事实；版本和代次、UID 用明确类型前缀，无须变更 Observation 的敏感号码检测。原状态、连接行为、观测生产代码及接收契约均不改。A08 原32项、B07 app 原13项保留，分别新增实际解析和原观测导出验证各1项；现有管理绑定断言扩大到两项已采集字段。候选 `c7848e6aaeac6933e410ea68e09da8dd000f7d79` CI 48333250277 success，真机系统拒绝原因 NOT_RUN，不核销。
- B3：用户明确授权完整退役唤醒。基线 `c7848e6aaeac6933e410ea68e09da8dd000f7d79`。删除 OcrPluginWakeActivity 文件及 Manifest 注册、ACTION_WAKE、宿主唤醒探测/授权/事件/事实分支、管理/预检/识别 allowActivityWake 参数、UI 主线程窗口焦点授权任务、MainActivity/UiHost/SettingsMenu 唤醒专用参数传递。SettingsMenu 的 animate 及页面切换不变；MainActivity 的 foregroundResumed 仍服务浮窗 Intent 调度，保留。原 AIDL v1、正常 bindService(BIND_AUTO_CREATE)、服务发现、原预算/重试、签名权限和系统停止状态事实、UI 代次与请求取消不变。不新增补偿机制。A08 仅删除2项已授权废止功能断言，原混合测试移除唤醒断言并保留其余；A01 原门禁保留，增加服务-only 回归，反例覆盖 Manifest/API/宿主/UI 与宿主直接 Activity 启动。测试归属同步，候选 `79eeaa73e6fbdf628ac0f03b7ba7119ee0792cc9` CI 48334751999 success、真机 NOT_RUN；历史迁移记录保持原历史证据，不作为现行契约。
- B4：基线 `79eeaa73e6fbdf628ac0f03b7ba7119ee0792cc9`。用户明确下载安装默认提供能力，关闭/禁用由 Android 用户系统管理。物理删除 OcrPluginSettingsStore.kt；删除 OcrManagement.setPluginEnabled、宿主 setEnabled/isEnabled、InstalledOcrPlugin.enabled、管理 UI 开关和专属 runManagerAction、预检/绑定前后/缓存验证中的本地偏好门禁、扫描异常改写及开关撤销代次逻辑。旧 ocr_plugin_manager 偏好不再读写，无迁移/清理兼容代码；旧值不影响升级后的识别。系统真实禁用依原 PackageManager/ServiceInfo 核验，PLUGIN_DISABLED 仍为系统事实；保留实际 Binder 当前性、取消/连接代次、安装卸载、签名/权限/协议及正常启动预检。A08 仅退役1项已废止的本地开关撤销测试，其余保持；A01 旧 settings 封闭测试迁移到仍有效的 OcrPluginHost/BoundOcrPlugin，新增禁止旧开关/存储回归，原 B3 门禁继续生效。无新增生产文件、观测/业务修改或补偿层。候选 `1847833e3dfaa1629af63218e38b82284d7ae4ab` CI 48335794625 success（架构、业务回归、配对 APK 构建与发布通过；CodeQL 按原配置跳过），真机及升级后旧偏好验证 NOT_RUN，不核销。
- B5（原 OCR-B07）：用户确认方案 A，基线 `1847833e3dfaa1629af63218e38b82284d7ae4ab`。退役 OcrPluginService.restartOcrPluginProcess 及其 killProcess 动作与 PROCESS_RESTART 诊断；原一次性 guard、超时及 native 取消、安全退出和释放约束保持；原进程级不安全状态改为记录首个真实引擎失败原因，后续识别沿原 AIDL 已有类型化信号拒绝复用不安全资源；生命周期回调不关闭所有权不明的引擎。正常成功、正常解绑/销毁清理及已安全退出的超时引擎重建保留。不新增保活、唤醒、重启或服务管理机制。原 A08 37 项不删减；原 A01 门禁补充禁止主动停止服务和终止进程，新增反例测试1项并登记。真正卡死的 native 调用无法强制返回，宿主现有预算仍生效；Android 或用户管理进程，设备复验 NOT_RUN。候选 `e696c805ccee82cc6cfa482749812c016e1b09c7` CI 48342997054 success；OBS-R 不纳入，Main 待整合。

## DB/OCR 最终整合验证与 Main 交付

- 基线 Main `d9615674950a16a6d3e2662928b2d10455b9a9ca` CI 48338071586 success；OCR-B `e696c805ccee82cc6cfa482749812c016e1b09c7` CI 48342997054 success；分叉共同基线 `08c2e71cfd46cf25390449e0957f142e2735fce1`。保留并行 RG-02～06、PM-ORDER-01、PM-C02/C03，及 DB-R、OCR-R、OCR-B1～5；OBS-R 独立候选不摘取。动态详情、文本适配与安全区域改动原位整合至 transactions/dynamic；不恢复旧业务目录。共用详情保留直接父权及源页回调：目标变化 null，暂缺合法区域 empty，个人动态原有无目标失败语义不变。新增四项动态回归按现有主列表/公共详情归属登记，不复活六项已迁移测试。保留 RG 现有阅读计划、持久化、授权及全仓 CI。最新 Main 原 PM/DB 退役脚本旧锚点缺口已由 RG-06 登记，不以常规 CI 冒充独立退役；实际真机 NOT_RUN。首次候选 `4bd91828ed261e84930db259f3a8223477b10f1f` CI 48352097646 因两处迁移测试编译错误失败；仅修正测试辅助函数 visible/enabled 参数和主业务测试引用公共内部类的问题，不改生产代码，不减断言。最终候选 `03abfad72fddd9ab834429d60b9e0353f3a1991a` CI 48353667079 success：架构、全仓登记回归、编译边界、主程序/OCR APK 与发布检查通过，CodeQL 按原配置跳过。正式交付恢复 Main 原工作流，生产与测试 blob 与通过候选一致；Main CI_PENDING，设备 NOT_RUN，不核销。
