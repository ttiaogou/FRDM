# Main 检查点

## RT01-06-10-01 — 原生SQLite直连与SQLCipher完整退役（独立候选，远端实验通过，真机待验）

- 固定基线 `51a027ffb5ebb02f98bc0608c04c864e97255139`；当时 main `fd65af6cd63b174ceac6c13ff44a57504b268494`，基线领先27、落后0。生产提交 `4a825bf7a616568231157d5c0ccfa3eafd8b3996`，ConversationData Blob `440680f3811e4ff3b61fb52f05aaa479ff0eac23`。生产代码/配置2文件净-67，职责文档2增2删；无新增生产文件、迁移、适配层、管理器、双写或回退。
- 原生 Android SQLiteDatabase 直连 `noBackupFilesDir/conversation-native.db`，保持原有唯一进程所有者、七张业务表（DDL逐字节相同）、四个显式索引、18个业务接口、14个 beginTransaction、17个 endTransaction、19个 setTransactionSuccessful 调用及容量清理函数原样。保持 WAL/FULL、外键及损坏失败边界；API26 不支持 UPSERT，复用原有事务内存在性判断直接 INSERT/UPDATE，未新增读查询，现有计数上限保留。无数据库独立密钥、封装或SQLCipher加载；AI配置独立加密不变。已有加密文件/密钥不主动清除或读取，历史不继承；应用沙箱与系统存储保护不等同于数据库独立加密。
- 正向/反向/上下游：逐个读取149个源码与构建配置文件，零读取失败，未发现SQLCipher、Zetetic、AndroidX SQLite、旧数据库密钥或快照消费者；宿主 FreedomAccessibilityService.kt:115 原有进程所有者向私聊/招呼访问、消息事务、私聊后续事实直接注入。生产候选与运行实验仅额外存在隔离实验和工作流；APK独立构建提交与生产候选仅差工作流。生产、实验均未合入main。
- 真实 Android x86_64 4KiB 模拟器：API35 SQLite 3.44.3，T01–T11 11/11 PASS，日志及产物 [run 52229380993](https://github.com/ttiaogou/FRDM/actions/runs/52229380993) / [artifact 18022788412](https://github.com/ttiaogou/FRDM/actions/runs/52229380993/artifacts/18022788412)，进程2486→2737；API26 SQLite 3.18.2，T01–T11 11/11 PASS，日志及产物 [run 52230073689](https://github.com/ttiaogou/FRDM/actions/runs/52230073689) / [artifact 18022929910](https://github.com/ttiaogou/FRDM/actions/runs/52230073689/artifacts/18022929910)，进程4252→4390；两个归档实际下载并核对APK SHA256、断言及版本。T09兼容原生查询计划两种输出格式，仍要求索引命中；T11在实际写入事务连接读取FULL及外键，并增加原生文件头断言。首次API26运行因旧取证脚本getconf不存在在安装前退出；仅改隔离脚本读取/proc/self/smaps，未降低断言。
- T01 2000消息滚动保护、T02 512会话历史、T03全部受保护回滚、T04过期释放顺序、T05当前及最近消息保护、T06 1024任务、T07 512检查点、T08 8192身份及计数/回执原子性、T09四索引及SQL查询计划、T10跨游标边界裁剪、T11进程重开/完整性/外键/WAL/FULL/原生文件头：两组全部通过。
- 统一远端构建：首次 run 52229380949 主程序编译成功，后续核销脚本浅克隆无法解析父提交，未上传主程序；修复仅隔离构建工作流 fetch-depth:0。最终 [run 52229695203](https://github.com/ttiaogou/FRDM/actions/runs/52229695203) SUCCESS（app及独立OCR插件均成功），构建提交 `7d804da6a080d3dbc78d4e149a4ace956992fb69`，主程序 [artifact 18023168980](https://github.com/ttiaogou/FRDM/actions/runs/52229695203/artifacts/18023168980) 实际下载核对：3,283,728字节，SHA256 `4d56ab3e1917c7d4c6811b5e692050481b69f388ed89500b8d8686c5faaed8f8`，固定开发签名，APK内.so为0，Gradle运行依赖无SQLCipher/Zetetic/AndroidX SQLite。对比旧 run 52094774170 artifact 17970136784 实际APK 24,989,258字节、4个SQLCipher .so，净减21,705,530字节（86.86%）。
- 真实手机完整业务长跑、实际延时以及日志完整性仍 NOT_RUN；本记录不进入正式核销索引。建议备份必要配置后干净安装，旧加密数据不继承，未修改main。

## RT01-06-09-02 — 累计正反向及交叉验收（候选软件通过，真机待验）
- 固定候选 `9d2cdec2131e08beebc10205764fb0310c8948da`；main `fd65af6cd63b174ceac6c13ff44a57504b268494`，领先26、落后0。三组既有接口及18实现、7表4显式索引、17处事务开启/结束、宿主唯一装配及私聊/招呼/消息事务直接消费者静态交叉核验；全仓反向核销通过。
- 独立验证提交 `38e0b928a39f85dbd5d3d3a24921b2a565014776` 相较固定候选仅修改临时工作流，实际 [CI 52094774170](https://github.com/ttiaogou/FRDM/actions/runs/52094774170) SUCCESS，4 job 均通过。主APK 24,989,258字节、OCR APK 235,213,868字节；下载两组产物校验ZIP及APK SHA-256一致、配对开发签名一致。主APK四ABI SQLCipher原生库齐全，ZIP及四ABI ELF PT_LOAD均16KB对齐（设备实际16KB运行未测）。
- 隔离实验提交 `64e8e0c33f85f94199335b81c23ddb508f6ab431` 直接编译对应生产源码，原始T01–T11不改；[CI 52094844841](https://github.com/ttiaogou/FRDM/actions/runs/52094844841) SUCCESS，实际 Android API35 x86_64 4KB页环境11/11通过，force-stop前后进程2576→3056，数据库完整性ok、外键检查无异常、WAL/FULL、索引及容量回滚验证通过；[原始证据](https://github.com/ttiaogou/FRDM/actions/runs/52094844841/artifacts/17970507181) 下载并核对SHA-256与断言。图片/拦截及真实上下游业务流程仍需真机验证，不把静态核销或数据库实验冒充完整业务回归。
- 留存候选软件构建与实验结果，旧设备快照及密钥不主动删除、不迁移、不兼容。业务真机长跑、持续性能及日志完整性 NOT_RUN，不进入正式核销索引，不合入main；本检查点仅记录证据，生产源码及正式构建配置保持固定候选原样。

## RT01-06-09-01 — 旧存储机制消费者核销（独立候选）
- 固定生产基线 `6af8ab5ea1408653ea323c035a588dcc58e85e65`，逐批核对完整 Git 树的 197 个文本 Blob（3,319,584 字节；另有 PNG、Gradle Wrapper JAR 各一）；两个旧模型辅助函数仅自身声明命中，旧存储目录无文件，其他旧机制命中属于历史文档。退役目录声明和两处无消费者辅助函数，修正现行职责说明，历史记录原样保留；增量 SQL、事务、调用者及依赖不改。
- 本次为静态核销候选；全仓远端构建及真机待验，不进入正式核销索引，不合入 main。

## IC04–IC05 私聊待办控制整体退役（候选，待验收）
- 初始 main `014548cb58604b99354e2018614240b662943bcf`；独立候选，不合入 main。4个生产文件 +64/-128，净-64；职责表同步。旧待办协调、前置执行、ALREADY_COMPLETED触发及数据待办创建/撤销退役；仅本次SENT按实际累计与配置直接执行图片、拦截。已有拦截事实仍阻止新回复；未决图片证据仅供只读核实，不重发。v2现有v24数据仅解码真实事实，v25写入新事实结构。
- 全部111个Kotlin文件的原始Blob与固定树逐一匹配；旧生产引用核销，diff --check通过。仓库当前无Kotlin测试源，环境无Gradle/Android SDK；编译、回归、CI及设备 NOT_RUN。仍有未决图片证据因后续文本发送滚出可视区域的可能；拦截实际开关与返回问题留IC07，最终整合验证后才核销。

## IC08-03-R1 旧拦截任务状态退役（候选，待验收）
- 父候选 `27fc352620e04b90bae6f0e5de15f995364c6079`。删除 INTERCEPTED 枚举、任务清理及轮次提交消费者；现有 v2 codec v24/v25 只读识别旧状态，有确认片段仅保留原 scope、任务/访问标识、片段索引、哈希和实际派发/回执 ID，不含草稿、不计完整回复、不恢复执行；无确认片段直接退役。v26 在同一加密快照保存历史回执，复用现有30日保留及回执唯一性规则；旧状态不写入新快照。其他任务、未知发送及私聊累计/图片/拦截事实不变。
- 111个Kotlin源文件固定树Blob逐一匹配，生产枚举/调用/旧状态约束静态核销，唯一旧字面值留在旧版解码；diff --check 通过。4生产文件 +92/-37；无新增任务状态、控制机制或测试文件。编译、旧快照实际往返、回归、CI及真机 NOT_RUN；不核销专项，不移动 main。

## F01–F07 故障职责治理（S01候选，未核销）
- 施工分支 `audit/fault-responsibility-20261221`；初始基线 `e8e2e60bc5cd84ba0b769c8fd9bf46107a26e497`，S01 生产候选 `53501098bb1cd9c5152b6164fd7abbc87d324acf`：3生产文件 +11/-16。退役发送前己方ID强制门禁、文本状态固定子节点数量及类名等限制；保留原会话/输入/动作/持久化未知/回执保护，图片共享失败函数不改。基线缺失或状态证据不足交付 SEND_UNKNOWN，不假定发送成功。
- 已核对候选差异及已知接口调用者；固定树编译、CI、真机 NOT_RUN。原生ID变化与新增实际消息的对应关系、无ID时发送确认及文本状态特征待证；不新增识别机制，不宣称F02核销。下一步 S01-R1 对必要证据定向核实，后续 S02–S11 按统一施工计划。远端分支尚未移动，main不改。

## RA 原生任务离页及串行重新准入（专项候选，未核销）
- 授权分支 audit/task-native-readmission-20261219；基线 c7c7ce7421edc3d8772ed7080db543ecbe848383；RA04-01 11a786c01816c47ea6f46940fd52021cba88c27b；RA04-01-R1 acc81121fe1a910656df8c6432fb11f7079fd357；R1收尾生产候选 8a6fe1e2ac554382eca12199abfe44f62d6681f3，较上一阶段6生产文件+45/-40。远端施工分支及main未推送修改。
- 七子事务等待及招呼返回区分明确异包、未知事实和可用目标应用根；原窗口及动作保护保留，未知事实继续原事件等待；发送未知检查点保留。资料与动态详情退役 entryMainTab，资料跨步骤观察标志及 entering 传递退役；附近、动态直接调用传入原 departureConfirmed，个人动态与会话使用原页面事实；不修改原识别条件、宿主或规范。已确认的目标页优先于离页裁决，来源页仍按既有步骤处理。
- 受影响六生产文件及接口消费者静态核实，旧入口标签与观察字段引用为零；完整构建、CI、设备 NOT_RUN。保留原事件过滤，异包即时唤醒不保证。父子退出与真实返回结果、线程中断语义、串行续接留原阶段，不核销专项。下一步 RA04-02；RA04-03已取消，RA04-04/05、RA05/06待执行。
- RA04-02 0daa7454462cc3d8c9e0fcda7d4789e94ed3d36f；R1生产候选 2c1b37e08e8ca235ecb08232f08764c3d9e39790。七事务等待结束不再伪造线程中断；真实中断仍传播，明确离页与等待结束直接交付，发送未知保护保留。定向源码及消费者核实，未编译，未推送；父子取消结果消费仍留RA04-04。下一步RA04-04，RA04-03取消。
- RA04-04/R1/R2-R1生产候选 e54b3a7001e947f7ee2b0f2b1e1cf058b7cb5076；父子取消消费、资料返回实际结果、历史取消保留、原生等待修正。RA04-05/R1生产候选 6ed6300b545946c5c5d62aa323db0d46e0d0ec67；三主业务离页及轮次收尾，+14/-3；私聊及宿主入口不改。12方向为静态调用顺序推演，非设备验证。原目标包事件过滤保留，跨应用即时唤醒不保证；RA05全仓验收及RA06构建/真机待执行，未推送。

- RA05-01/R1 96f6e78f3d1ac2c2772dcc1c0b3fad6bf9a550a8；RA05-02/R1 5db140dc12021e3ba9de1cb517f2943a4579aa29；RA05-03/R1 7dc691459e83e00701e7989c7ae6331355881b60。不同会话离页、动态详情等待复用、图片/拦截/资料返回直接父事务离页条件接入。RA05-04：11生产文件及2治理文档累计差异核对，宿主、规范、职责表未修改；原事件过滤保留，跨应用即时唤醒不保证。代码搜索为默认分支索引，候选修改文件按SHA读取，不能宣称全仓零残留。构建、CI、设备 NOT_RUN；RA06-01整合及RA06-02推送构建待执行，不核销。

## HOST-NATIVE-RETIRE-01 宿主原生入口退役（专项候选，未核销）
- 授权分支 audit/host-native-retirement-20261216；基线 45a9c15ead830530d2080396b97a7007f6addeba；H07-R1 候选 19524af1b5317498294073b6d095aeaf8e8dbda7。生产5文件净减371行，删除两个失效业务退役脚本205行；观测T14固定历史复现保留。四业务、事务、手势、OCR、AI及观测生产代码无最终差异。
- T01–T09、J01–J05 受影响文件正向核验完成：原生服务独占连接状态及变化判断，宿主只消费连接变化装配/释放资源，不重复持有实例或代报连接事实；旧事件分发、事务构造、运行代次、事实中转及悬浮反馈退出。保留原生事件配置、全局启停、OCR预检、手势资源、观测资源绑定及双击停止返回桌面。首页直接读取连接状态；未新增业务桥梁、通知、补偿或中央机制。
- H06 CI49924281975 SUCCESS，仅临时设备构建证据；最终候选CI、全仓固定树穷尽反查、真机连接/断开/重连、首页即时刷新及双击行为未闭合。H07-R3、H08待执行；临时CI配置不得进入正式整合，不核销，不宣称业务接线完成。

## 临时构建与设备验证（用户授权，非正式验收）
- 备份分支 audit/backup-native-direct-architecture-20261215 固定 eaccc438949122e507e0019bce9f2e83f8416fd6；历史测试基线 e589097bdbb1cc1d5d931d83cbf1bbce68984c1b、eae1bb395c6eac71e2b0d64533bb07adf759f3d8 均在其祖先链。
- CI 49635699892：架构测试0项退出5；真实Gradle编译中无障碍、公共事务与四业务成功，App 3文件223条诊断。用户授权在施工分支物理删除 verify.py、撤下旧检测与测试CI调用；仅执行独立编译/签名与标识UNVERIFIED的设备测试产物。保留既有保护契约，不视为正式验收，不合入main，不发布正式APK；恢复检测和有效历史业务测试后再完整验证。


## 02-03 全仓测试物理退役（用户授权，候选，不可交付）
- 施工分支 audit/runtime-direct-decoupling-20261214；候选父基线 eae1bb395c6eac71e2b0d64533bb07adf759f3d8；远端分支仍为 75b7a6f5be61ef848fda87bf361a429bb0c641e9。此前02-01、02-02、02-03A/B候选沿父链完整保留。
- 用户明确要求全部删除测试：物理删除14个 Kotlin 测试文件、3个 Python 测试文件、17个测试夹具样本，共34个文件；清空现行测试登记（386个 Gradle、45个 Python 已登记用例）。原文件、断言、样本、归属记录全部可从父基线追溯。未改生产、架构检测器、CI、规范或构建声明；不以零测试冒充通过。
- 保护缺口：真实输入、手势、AI、OCR、持久化、观测、UI、业务配置与架构/交付保护均未建立新回归证据。用户授权删除测试不等于解除真实功能、安全、数据契约。现行 AGENTS/15 分片要求正式验收前重新核实有效保护并取得实际验证，仍禁止正式 APK 交付与合入 main。当前检测器要求非空测试登记及已删除测试文件，预期阻断；未降低门禁。实际测试、构建、设备 NOT_RUN；不核销。
- 下一步：02-04 候选正反交叉验收，明确独立能力和旧检测残留；不再逐条迁移旧测试，不补偿重建旧架构；03 公共事务与消息解析后续治理。

## 06 最小原生服务入口接入（候选，不可交付，未核销）
- 仓库 ttiaogou/FRDM；授权施工分支 audit/runtime-direct-decoupling-20261214；父候选 0c2f55fcc513dd01205fb26cc1f361709d162bd2；远端 75b7a6f5be61ef848fda87bf361a429bb0c641e9。05定向修正沿候选链保留。
- 只在 accessibility 模块恢复既有 service/FreedomAccessibilityService.kt 的原生服务入口及对应 Gradle sourceSet。现有 Manifest 和权限、XML、其他生产文件、测试/检测门禁及 CI 保持原样。连接回调设置目标 com.immomo.momo 和五类必要事件；公开原生已连接实例、无数据变化通知注册/注销；onInterrupt 不等于断连，onUnbind/onDestroy 清理连接及监听。无节点供应、代理、缓存、统一运行层、手势、OCR、观测接线或业务启动。
- 目标包名及事件类型是本次独立验证的固定范围，不冒充完整 App 目标选择配置。App 仍存在已删除旧 API 消费和装配签名缺口；不能直接构建完整 APK。最小服务实际 Android 编译、系统授权绑定、目标事件、原生 rootInActiveWindow 按需读取及断连重连待验证；不得将源码或模拟检查冒充真机通过。
- 下一步：独立编译 accessibility 模块；使用隔离的最小验证宿主（临时验证工程须单独授权，不进入正式生产目录）完成真机只读验证；之后才处理正式 App 原生接线，接入四业务及真实工具。测试保护与完整工程门禁保持未核销；未获推送授权不更新远端分支，不合入 main。

## ND02 原生封装物理删除基线（不可构建，不可交付，未核销）
- 用户明确授权：只执行ND01候选第一、三、四部分，第二部分（无障碍模块外的生产封装及其调用者）全部不动；固定父基线 91f80f782ab97027fd8b269a9e1673fa872679cd，仅分支 audit/runtime-direct-decoupling-20261214。
- 物理删除 accessibility 六个生产目录共9个Kotlin文件、4个旧无障碍测试文件、8个依赖旧模型的混合业务/事务/消息测试文件及旧ACC退役脚本。退役直接依赖这些实现的结构断言、固定派发位置断言、已删测试登记及CI旧测试任务；保留真实构建、Manifest、权限、独立模块和其他未授权代码。未重建任何接口、服务、兼容机制或业务接线。
- 旧测试与有效行为保护证据固定于父基线；本次允许物理退役，不等于有效行为、安全及数据合同核销。测试等效保护、全部有效行为和设备验证PENDING；本地构建NOT_RUN、设备NOT_RUN，预期编译失败。禁止正式APK交付及合入main。
- 下一步独立验证：开启Android无障碍服务、指定目标包名、打开目标应用、感知原生页面变化并直接读取组件、文本、属性和父子结构。先不接入业务、手势、OCR、观测，不定义节点供应/传输/管理机制。第二部分原生产文件及旧引用保留为后续另行裁决的缺口。

## FACT-S06 全局启停与最终闭环（施工候选，未核销）
- 唯一授权施工分支 audit/runtime-direct-decoupling-20261214；固定基线 bea9559475e0ce0c8566b057adb866fdaf26a6cf；S05 CI49517871839 SUCCESS，架构、回归、App/OCR构建及发布通过，CodeQL跳过；全专项设备NOT_RUN。
- 已定位并最小修复：最后一个事实订阅关闭时，即使旧同步子事务仍等待也退休源epoch，旧请求按注册时epoch拒绝，不释放未返回的资源容量；当前服务的初始化/配置未完成仅允许事实订阅保留，真实读与授权/动作门禁不变，applyConfiguration原finally供应新事实。四主业务原退出循环不再取走下一轮入口；私聊退出标记与完成记忆在原退出清理内核对。无中央控制、无新生产文件、无新线程或轮询。
- A05原测试文件新增 closingLastFactObserverInvalidatesWaitingChildAndItsLateDemand，固定旧等待跨最后订阅关闭、晚到需求拒绝及新订阅真实新版本。现有断言保留，测试登记原位增加1项。静态候选，CI_PENDING，本地完整构建NOT_RUN。
- 尚未闭合：服务授权未知/撤销及容量拒绝后的真实恢复；无事件且必要事实终态拒绝时的业务结果、退出与再次进入；四业务退出/完成回调交错的运行反证、私聊原30秒复查取舍（保留现有被动策略，不恢复主动轮询）、全仓逐点正反交叉及真机BUSY/查询计数/吞吐对照。不得宣称S06完成、BUSY消除、真机通过或合入main。

## FACT-S05 业务结束与自然交替（CI SUCCESS，设备未验）
- 用户裁决：用户启停决定程序运行；页面变化决定事实；有效事实与自身真实结果推动业务；生命周期是结果。禁止中央运行层、调度、授权、交接及并行普通主动读取。原真机包freedom-动态(6).zip 1787次普通节点BUSY、具体调用者不足，照片偶发翻页不治理。
- 已验证：S01 27a6a8e CI49472272306 SUCCESS；S02 0515cd3 CI49473870003 SUCCESS；S03原b15f755 CI49475371046 SUCCESS、返工bb28c4d5 CI49479182877测试接口编译FAILURE、修复eff4eb15 CI49480594521 SUCCESS；S04 2df622ec1d1de2856a09a525dd8144541ef30a85 CI49511224212 SUCCESS。S05以2df622e为唯一基线；全专项设备NOT_RUN。
- 根因：四主业务原sleep无法响应离开，原无本业务指纹的完整样本在私聊/动态/附近被当离开，招呼覆盖搜索缺列表也可能误判；已持子事务时原循环可能继续子工作直到下一轮。新候选在原订阅回调识别当前明确离开，现有本地任务取消标志传递给原直接子调用及动作；原队列按原定时节律等待，明确离开才提前退出；未知不结束，预期正常目的页仍由原返回流程处理，取消只影响所属任务、物理占用不伪造排空。私聊完成记忆仅确认离开后清除，不恢复轮询。无新工作线程、队列、跨业务依赖、中央状态。
- 事实依据：PageTree新增纯selectedMainTab，只读取现有底部根容器唯一可见选中FrameLayout身份；各业务自主按现有明确排他tab和已知目的/来源判断。附近已返回结果与明确profileShell矛盾时继续原DEFERRED，普通未知不冒充确定离开；profilePagePresent仅复用现有纯profileShell，不裁决子业务。真正外包ROOT_IDENTITY拒绝沿原源交付。尚无明确根导航/目标退出事实的页面（例如某些直播/加载覆盖）不猜测离开，保留原安全目标检查；设备覆盖需最终验证。
- 时序：原TransactionAction精确onDrained记录请求排空单调毫秒，四主业务的动作结果要求比源样本版本更新且采样不早于实际排空；NOT_DISPATCHED无物理时间要求；原requirePageFact追加既有source notBeforeMillis条件并合并最高版本/时间，不新增查询、时钟服务或定时器。保留原500ms稳定确认、局部业务节律、发送/编辑器/手势安全、数据及子结果合同；独立采样仍同源。测试时钟只注入物理事实的时间轴，不改真实动作执行。
- 原四业务被动入口回归增加未知/明确根页/过期证据断言；新增私聊排空前高版本不能结算、动态未知页保留与明确切换/新入口重启两项，原测试登记+2；测试替身同步requirePageFact参数（含全限定名与委托），原测试断言保留。候选CI PENDING，未本地Android构建，设备NOT_RUN。
- 剩余S06：用户全局启停、服务重连/订阅拒绝恢复、原无事件30秒复查语义（不恢复非活跃主动轮询）、事实等待/资源/终态、全仓旧接口反查、最终正反交叉及真机。快速页面变化合并时未实际交付的离开无法凭空确认；无事件且新鲜度需求终态拒绝、真实BUSY/延迟、毫秒时序及全部合法子页切换待验证。CI与真机均未通过前不得核销，不合入main。

## S05 集中工程验证（CI修复中，未核销）
- 远端090cf829d0e8d1524bea83f7e1659f8e7bb2b45d；CI49462195223：架构、App/OCR APK构建成功，原公共事务编译与App OCR失败已解决；公共事务92项仅1失败，MessageTransactionTest.kt:267 ComparisonFailure。现行独立消息事务诊断身份为 transaction/用户运行代次/事务哈希，原测试仍期待裸id；仅该断言改为现行精确身份，其他生成有效性、失效页面、停止与frame保护原样保留。无生产、门禁、登记或工作流改动，发布及CodeQL跳过，新候选未执行，真机未验。
- 远端39c4a307af9cc7ade7084857eb62937c15ae226c已推送；CI49460260642：Group1成功，App/OCR APK构建成功，Groups2–3失败（公共事务测试编译6条诊断、App 41项中1项OCR失败），发布与CodeQL跳过。两处真实根因：PublicTransactionTest两处尾随lambda误绑定observeAction而非observeWait，改命名参数不改断言；OcrPreviewScreensContractTest原四段trace把连接代次当用户运行代次，改为真实五段trace及独立direct scope，保留页/轮次/事务/性能关联、无效scope和管理调用不归属保护，旧trace不猜测身份。仅两测试文件及台账检查点，无生产/门禁/登记修改。新候选尚未运行，完整CI、发布及真机未验。
- 继承 S04 只读验收基线 ba1fb928ac91da021ca5c2c0e2dcda601e7f779f：远端 b0aae7fa，候选领先8提交、无分叉、21文件变化，runtime目录不存在；26 Kotlin/3 Python测试源登记相符，S02八文件275具名用例登记相符，26 Kotlin测试源未见旧中央接口符号。静态核对不是全套执行或逐断言等效证明。
- S04明确缺口：附近/动态/招呼的现有JUnit JVM测试调用直接execute入口，Android Looper方法无实际环境。仅三个原测试类及其模块testImplementation引入Mockito 5.14.2，逐测试线程局部模拟Looper.getMainLooper/myLooper，关闭静态mock；仍执行真实生产execute与物理guard、回执、数据断言，不改生产、不启用全局returnDefaultValues、不跳过用例。新增测试依赖能否解析及静态mock实际运行待CI。
- 附近原oneSwipeOneChildAndRealReturnBeforeNextSwipe同一用例保留正常真实归还路径，追加终态称返回但完整页面仍为资料页的反例，核实无新动作、无第二子事务、ROUND_DEFERRED而非成功；当前生产遇完整矛盾页面结束本轮而非沿用旧中央回调等待，原安全保护不降级，实际运行待CI。
- 旧ObservationRecord.fromRuntime仍有现有观测测试消费者，未证实真实历史兼容需求或生产调用者；不为测试恢复中央机制、不擅删原保护，本轮不把其测试视作直接事实链路验收。S01–S04其余成果保留。X01–X09、手动切页/动态未确认离开、ACC历史T11与OBS历史T14限制及私聊/附近退役模拟仍按原待验证登记。
- 本地无法解析GitHub域名，无Gradle，完整本地Python/Gradle/设备NOT_RUN；候选仅用于已授权施工分支的远端CI验证，非正式交付，不操作main、不核销。通过后按实际构建及真机证据验收；失败按完整日志集中归因处理，不新增阶段。

## S03 现行架构检测与退役验证入口（静态候选，未验收）
- 基线 b6a4d6bc497a0ba30305051bb7823ca3d84fe1cc。实际 CI49450412454 Group1 两项失败均出自 verify.observation 的 Message archive must preserve typed source facts：消息工厂与会话工厂之间新增独立 actionFact/detailTransaction，旧截取范围误含 actionFact 的 UI 发布。按实际 messageTransaction → actionFact 边界截取，保留 typed fromMessage、可选归档、UI分离与 deferred submit 检查。原禁止任意宿主直接记录的要求仅适配现有 sourceFact/actionFact 两个明确责任源转换位置，仍精确限制记录数量、原轮次/事务/动作/页面/窗口身份、真实故障分类、源时刻及可选归档；原AI/OCR/input/无障碍安全门禁不放宽。现有A01反例原位补证，不新增测试名称。
- 现行四业务直接使用 TransactionAction/ActionStep：在唯一已有公开符号登记及实际业务文件依赖白名单精确接通；纯解析文件仍禁止动作能力。动态/招呼/附近实际独立工作入口 Looper 及本地有界事件处理按现有职责限定，HomePage 旧 runtime 入口改为用户 start/stop/isRunning，保留禁止旧中央目录/包/模块和越权调用的负向检测。无生产、规范、工作流或测试登记改动。
- 私聊与附近现有独立退役脚本移除旧中央注册及过时递归CI步骤锚点；仅在隔离树按实际宿主工厂块、专属句柄的声明/关闭/清空、原导入和模块依赖、测试登记/CI任务清除，保留真实剩余回归、构建、Manifest与DEX反查。静态核对工厂块及句柄锚点唯一，未实际运行删除模拟。ACC历史T11脚本依赖已失效旧拓扑，且当前无障碍为多个保留模块基础能力；不得按原脚本删宿主或截断现行测试，当前不作为已通过验证。观测T14脚本明确固定历史 SOURCE/patch/树，仅为历史复现，不当作当前剥离证据；两者保留原文件，不擅自重建专项。
- S02全部静态候选继承，不重复修改；本批仅检测与两项脚本、台账/检查点。未能在本地解析GitHub域名获取完整工作区，Python全套、Gradle、CI与真机均 NOT_RUN；静态检查不替代实际执行。S03施工候选结束，下一步 S04 只读正反交叉审计（仍适用X01–X09、保护等效、真实现行门禁/脚本），集中提交推送后S05完整CI/APK与设备；未核销，不操作main。

## S02 实际失败测试清理（施工中，未验收）
- 父基线 9a97daad8b0f022e96ef994db7210be50fdd82be（S01候选）；实际失败CI49450412454。第一组只改私聊测试、观测两失败及登记。删除无调用的旧runtime反射辅助函数、旧类型及中央单叶/STOPPED推导断言；业务纯解析、遍历、历史、回执结果和观测独立等待、拒绝归档仍清理、旧轮隔离保护保留。私聊使用实际PageSnapshot及直接手势监听消费，不写生产检查点、不恢复旧中央夹具；观测使用独立源起止和真实ROUND_ABORTED/COMPLETE，两个用例名称同步登记。原用例数量不是目标。
- S02-07 App观测合同：保留真实消息、输入/数据事实及独立观测写入阻塞保护；移除中央注册、租约、授权、回调消费模拟，使用实际直接消息工作入口、真实页面及工具监听、直接结果。S02-05 公共动态阅读：删除个人动态旧中央授权/拒绝完成模拟，直接调用实际 PersonalDynamicTransaction、实际独立节点/物理回执及子结果；中央授权拒绝专属断言退役，中央拒绝完成专属断言改为S01真实排空与后续页面证据保护，保留阅读计划、局部不可用、返回失败、真实计时及原用例；读取次数按直接派发实际鲜样本路径核对，待运行验证。S02-03 动态主列表：移除中央租约、授权及交接模拟，使用现有独立页事实、真实请求守卫、精确回执/排空和直接详情结果；保留预算、目标、错误回执、过期、独立返回及真实详情验证。两项执行入口调用Android Looper的JVM环境兼容待实际CI，不能改生产迁就或跳过有效用例。S02-02 收到招呼：清除中央租约/授权/交接夹具，原真实计数、持久访问/轮次、回执与排空、返回证据及直接子结果保护保留；旧reportPageFact(PAGE_MATCH_UNCONFIRMED)投影已退役，未确认到达的业务保护仍保留，现有公共返回缺少该专属页原因事实单列观测风险，不恢复中央投影。实际等待起止采用事务源actionId/origin/limit/status。JVM Looper待验。S02-01—S02-08 均已形成静态候选（S02-04/06 本轮，尚未运行验证）；不采用废弃候选、不修改生产或架构检测，不宣称CI通过。S02–S04集中提交，Gradle/设备NOT_RUN。

- S02-04/06：NearbyPageTest 17项、PublicTransactionTest 26项原具名用例均保留；仅替换已退役中央类型、租约/授权/回调夹具和中央控制断言，使用现行 PageSnapshot/AccessibilityClient、真实 TransactionAction 的物理 guard、精确回执/排空监听、直接 ProfileVisitTransaction.Result 与实际 PrivateFollowUpTransaction/父事务结果消费；保留目标、预算、未知/失败、X07首次到达、图片持久化、拦截次序、结果不重复和存储拒绝保护。附近原中央回调先于实际主页面到达的夹具改为直接子事务未结束至实际返回，错误终态回执与主页面冲突的语义仍需 S04/CI核实。附近直接 execute 的 Android Looper JVM环境与其他已改测试同属待验风险；Gradle未运行，不能声称等效、编译或CI通过。测试用例名称未变，登记保持原有；无生产/检测/规范修改。S02静态候选结束，S03下一批，S04只读验证，S05实际CI/设备。

## S01 生产接线缺口修复（集中施工候选，未验收）
- 基线 b0aae7fa8c538bd0be96f41048222a4d6c6f8f81；最新实际 CI 49450412454 FAILURE 与49445146131一致（7测试文件1380编译诊断、观测2失败、架构2失败，生产编译无失败报告，APK/设备未验）。只读复查A基线后20个变化生产文件、相关上下游；108个生产文件哈希未变，17模块42边未变，旧runtime目录不存在；非128文件全量重新逐行核验。
- S01-01：ConversationTransaction 入口和恢复推进、ProfileTransaction 入口和资料子事务推进、PersonalDynamicTransaction 入场，以及 MessageTransaction 确认前缀后下一段输入，复用自身现有 isDrained()；未排空返回既有未完成/延期语义，消息只释放已确认前缀后的未派发剩余义务，保留持久发送凭证。未增加等待计时、轮询、跨业务控制、接口或新状态，不以物理回执替代页面或发送确认。待S02/C03实际回归反证。
- S01-02：GestureEngine实际取消结果 reason 原含分号等号，与 ObservationCodec code 契约冲突；源头改为 caller_cancelled:platform-COMPLETED 等合法原因码，仍保留取消者及平台终态，观测安全校验不放宽。现有 GestureStandaloneTest 的串行/取消用例追加实际调用者取消、真实回执和排空断言，原断言及用例登记不变；未运行。
- S01-03：DynamicReadingTransaction 的 pageUnconfirmed 等未终态路径在手动离开时可能等待；现有未识别页/局部缺证不等于已确认离开，无法证明普适正向离开事实；不添加新分类、超时、补偿或全局控制。本轮只读裁决为真机专项待反证（已确认原父页/外部切页/其他同App页面、临时读取失败、正常业务导航），未声称修复或核销。
- 剩余 S02/C01 清除失效测试和旧依赖、修复实际失败有效测试；S03/C02 修复旧检测，保护新架构；S04/C03 正反交叉验证；S05 完整CI与真机。S01–S04 同一集中批次，不单独推送；不采用作废的旧候选。本轮仅源码静态核对，Gradle及设备 NOT_RUN，尚未验收、不核销。

## 当前施工主线与剩余任务（用户纠正，未核销）
- 唯一施工分支 audit/runtime-direct-decoupling-20261214；有效生产基线 46d6645917ec964db356ead6136d9fcafb3c0fc7（9c453915 的 B01–B09 接线候选 + X07），均已推送。原 C01–C03 未推送候选 4ad19134 和后续未推送修复候选 f9f403a5 作废，不继承、不回滚有效生产提交。
- 目标：删除统一运行层后仅完成生产接线，使业务直接使用现有合法能力并形成自身闭环；随后让测试适应并保护批准的新架构。不是迁移旧运行层、旧测试机制或重建测试体系。
- 实际 CI 49445146131 FAILURE：四主业务、公共事务、App 等生产编译任务完成，无生产编译失败报告；七个旧接口依赖测试文件共1380条编译诊断（私聊63、动态251、附近441、招呼145、公共动态阅读99、公共事务273、App观测108）；ObservationTest 实际125项中2失败；架构检测52项中2失败，共同首个断言为 Message archive must preserve typed source facts。诊断数量不等于独立缺陷数量；完整构建、行为及真机未通过，不证明生产接线完整。
- 先核实当前生产代码实际接线（只读正向、反向、交叉审计），以批准架构及业务契约为判据；B01–B09/X07 已提交但未验收，仅发现明确生产缺口时单独登记并按授权最小修复，禁止为测试修改生产代码。随后按 C01、C02 集中消除实际失败根因，C03 验证，不把测试通过等同业务正确。D01完整CI，D02真实设备验收。
- C01 清除已退役中央机制专属测试和剩余测试旧依赖；失败但仍有效的测试只修复必要接口、夹具和现行事实验证；保留业务、安全、数据、真实结果的有效保护。83个已退役中央测试及其他历史数量仅追溯，不恢复、不逐项迁移，不主动重构无关未失败测试；按实际退役/修复更新登记。
- C02 清除已经失效的旧架构存在性要求，针对实际失败与明确残留修正现有检测及仍有效的退役验证脚本；保护新架构职责、依赖、直接调用、物理执行及安全边界，禁止中央机制复生。不放宽真实保护，不建立平行检测器。
- C03 仅对实际成果作正向、反向、交叉验证：接线完整、旧机制无残留、有效保护未丢失、X01–09仍适用风险和跨业务闭环；按证据登记缺口与阻塞。不作为迁移、生产改造或新增测试建设批次。明确缺失的有效保护按现行规范另行裁决，不凭数量补测试。
- 本次仅纠正治理记录，生产、测试、检测、规范均未修改；C01–03、D01–02 均未核销；main 不操作。

## X07 附近到期导航与动态独立入口（生产候选，未核销）
- 基线 9c4539154baaf002dee33ad12653b55cd97617c2；用户授权优先处理 X07 后提交施工分支。原两步导航在首次切至动态后，第二次双击底栏首页会跨入另一主业务的合法页面。采用首次真实导航到动态即结束附近的最短闭环，退役第二次双击、endingStep 和 homeControl 专属定位；不改变动态准入、其他业务、工具或模块依赖。
- 原点击目标、实际派发安全、精确回执、物理排空和更新后的当前动态选中证据保留；明确未派发仅可在仍为合法附近页面重检后提交，失败/取消/未知不假报成功，部分证据不猜测到达。动态业务仅凭自身入口开始，附近不在动态页继续发动作。不设跨业务等待、互斥、交接或新入口。
- 原 NearbyPageTest 到达控件保护改为动态页不能再定位附近退出动作，原到期测试更新为仅一次导航；C01 清除旧 runtime 专属测试及夹具依赖，修复仍有效的失败测试；回执与排空顺序、旧样本、未知/失败、未派发及动态入场为有效保护或待验证风险，C03 核实实际证据，不宣称已执行。生产静态候选，完整 CI、C01–03、D01–02 仍待；真机行为与退役双击可能原有刷新/置顶效果尚未验证，不核销。

## B01–B09 集中生产候选（未核销）
- 父基线 d8865fe3bdb7ec61d61793d4a6c59fb85d9244c1；四业务独立订阅、首样本、事件与局部线程；复用 TransactionAction/ActionStep、精确回执与排空；七事务直接结果；App仅装配、启停和UI；观测按真实轮次、事务、动作及请求关联，退出旧全局单叶推导。
- 不新增生产文件/目录/依赖边，17模块42边不变。静态检查不代替编译及行为验证。X07：附近原退出先到动态页再双击底栏首页，动态独立入口消费同一节点事实，未发现可区分证据。原导航未擅改，不新增跨业务互斥。需裁决是否第一次到达动态页即结束附近、退役第二步，否则需独立真实页面证据。
- B01–B09 与 X07 已推送至授权施工分支；CI49445146131 FAILURE，生产编译未报告失败，旧测试/检测阻断，设备 NOT_RUN；连续启停、查询BUSY、订阅重连、真实回执、观测兼容及有效保护仍待反证。C01–03/D01–02 未验收，不核销。

## 独立去中心化｜A：全仓接口依赖审计与剩余施工冻结（静态基线）

- 授权分支：audit/runtime-direct-decoupling-20261214；审计基线：c0e59a04134e250feba4266aaac635f84554c29a。读取 AGENTS.md 及适用治理资料。生产文件未改；仅更新本检查点和现有审计台账。前 06A/06B 过程证据可由固定基线原检查点追溯。
- 文件树完整、未截断：264 个 tracked blob，17 个 Gradle 模块，42 条直接项目依赖，128 个生产 Kotlin/Java 文件逐文件读取并提取接口、导入和调用证据；26 个 Kotlin 测试文件逐文件读取，3 个 Python 测试文件、verify.py、4 个专项退役脚本及相关 Gradle、Manifest/AIDL 核对。全仓静态覆盖不等于每条运行路径或每条测试断言的等效性已经证明。
- 既有 CI 49436866611 FAILURE：Group1 首个失败为 DynamicBrowsingBusiness 旧 runtime.api.ActionResult 依赖；Group2–3 失败，生产明确诊断 237（动态116、附近121）；私聊、招呼、公共事务生产编译已过；测试明确诊断 566（私聊57、招呼143、动态阅读99、公共事务267）。App 未进入实际编译，其他后继错误不得估为零；后续 CodeQL/构建/发布未执行。A 不将此次失败当作完整问题全集。

### A1 正向与反向接口闭合矩阵

| 责任源 / 接口 | 实际消费者或旧调用位置 | 静态裁决 / 施工边界 |
|---|---|---|
| accessibility/api/AccessibilityTypes.kt:406–448；service/FreedomAccessibilityService.kt:253–268,394–429；event/AccessibilityEventDispatcher.kt；query/ReadBudget.kt | 四主业务、七公共事务的事实读取及 TextInput、MessageParser/OCR；App 旧注册入口 | status/subscribe/readPage/validateActionWindow/accessEditor/captureWindow 均是现有能力，业务不得再造节点供应中心。四业务尚无生产订阅。事件有界、允许丢弃，查询观察通道单物理占用、另有动作通道；首次有效事实、事件更新、断线重订阅、实际当前性、未知与 BUSY 需闭合。并发重复采集/饥饿是待反证风险，不能靠统一轮询或父事务供节点。 |
| gesture/execution/GestureEngine.kt:45–57,136–150,235–345；现有 GestureApi/Listener | transactions/action/TransactionAction.kt:72–124,183–191；Navigation.kt:221–258,289–295；私聊458–520、招呼349–415；动态/附近旧动作调用 | 请求接收≠已派发≠结果≠物理排空。现有物理通道串行保留。TransactionAction 结果先清 pending、实际 drain 后到，submit 只检查 pending 未检查 undrained，clearReturnCheckpoint 可先重置；公共导航局部存在提前重试/预留风险。私聊、招呼重复目标及实际窗口校验；下一批统一复用现有最小动作能力，调用者拥有自己的 locator、检查点和结果，不能重建动作管理器或复制第三、第四份校验。 |
| MessageTransaction、ConversationTransaction、ProfileVisitTransaction、PersonalDynamicTransaction、DynamicReadingTransaction、ImageSendTransaction、InterceptionTransaction | 父事务与四主业务的实际 execute/Step/Result 消费；App 工厂 | 正向有直接结果，反向存在终态不闭合及返回歧义。详 A2；统一纠正实际语义而非创造一个通用运行结果层。 |
| input/api/TextInput；message/api/MessageParser；message/momo/MessageVisualOcr；AI；conversation 数据；reading；OCR IPC | 消息/会话/动态事务及 App 的装配 | 现有输入取消、编辑结果、消息未知发送票据、持久历史及 CAS、纯阅读预算、OCR 识别/管理和独立插件契约保留；无必要重写底层能力。OCR 插件自己的 runtime 包是独立实现，不能按名字删除。 |
| private-messages/main/PrivateMessagesBusiness.kt；received-greetings/main/ReceivedGreetingsBusiness.kt | App 工厂及各自会话调用 | 生产候选已改为直接依赖；真实事件驱动、终止、用户生命周期、结果归因尚未闭合；独立业务规则及数据状态保留。 |
| dynamic-browsing/main/DynamicBrowsingBusiness.kt:43–269；DynamicFeed.kt | App、动态详情、导航、手势 | 旧运行层调用仍在；保留120–300秒计划、1800/1000ms读取槽、包含子事务的主计划计时；实际子结果/返回及退出闭合。 |
| nearby-browse/main/NearbyBrowseBusiness.kt:25–265；NearbyPage.kt | App、资料访问、手势、结束导航 | 旧运行层调用仍在；保留600–800秒预算、广告单次尝试、滑动/资料策略。退出依赖旧提交接口，必须确认实际中间页/目的页及排空，另见 A2 双业务页面冲突。 |
| app/src/main/java/com/freedom/FreedomApplication.kt:89–150,233,279,313–364；HomePage.kt:79,499–532；FloatingWindowService.kt:212–217,502–606 | 四业务、七事务、TextInput、真实服务 gestureHost、用户按钮、浮窗、观测 | App 仍持旧 runtimeImpl、register、RuntimeFact；须一次性迁移所有构造和实际使用者，只拥有全局用户会话意图和装配。禁止在 App 逐业务 step、选择业务或串行业务循环；真实服务建立/销毁绑定同一手势实例，保留 launch 失败回滚及浮窗同代次启停语义。 |
| observation/api/Observation.kt；event/ObservationCodec.kt、ObservationEvent.kt；logging/ObservationPipeline.kt | App 与各真实事实责任源；已有 AI/OCR/input/message/UI 非中央来源、历史记录 | 旧 RuntimeFact 投影、中央生命周期及单 leaf 推导尚存；真实独立来源关联及周期闭合迁移，保留既有延迟验证、脱敏、历史兼容、证据和非阻塞接收。 |

直接旧 com.freedom.runtime 生产引用精确集中在 DynamicBrowsingBusiness.kt、NearbyBrowseBusiness.kt、FreedomApplication.kt；HomePage、FloatingWindowService 为间接启停消费者。禁止将它们的旧接口用别名、代理或兼容中央层复活。42 条直接项目依赖：App 13、私聊4、招呼4、动态5、附近3、公共事务8、input1、message2、OCR1、OCR插件1，其余0。当前无需新增依赖边。

### A2 交叉问题与反证要求（编译通过亦不能核销）

| 编号 | 源码证据与裁决 | 必须验证的结果 |
|---|---|---|
| X01 | ReadBudget 单观察通道与独立事件订阅、四业务当前无生产订阅；私聊311–338、招呼421–440有500ms fallback，私聊原30秒完成后重新检查另有原规则。 | 冷启动无事件也能取得事实；实际事件、新鲜事实复用、BUSY/未知、断线重连及停止有明确定义。不得用四路无条件500ms轮询替代事件，也不擅改原局部时间规则；不得建立节点共享调度中心。 |
| X02 | TransactionAction 先消费结果再收 drain、clearReturnCheckpoint 可先重置；Navigation 221–258局部重试与289–295公开路径 drain 保护不一致。私聊458–520/招呼349–415重复近似动作安全检查。 | 精确请求ID、真实提交状态、取消、回执和排空可区分；未排空不能开启需要前次物理完成的新步骤；提交异常不虚构结果、物理所有权不被上层提前释放。正反向同步全部动作调用者。 |
| X03 | ProfileVisitTransaction.Result 246–270 completion 将 RETRYABLE 等映射 FAILED，缺少明确的未结束/已结束但未返回区分；ProfileTransaction 431–439、PersonalDynamicTransaction 192–195、ConversationTransaction 293–295及501–503对未返回结果可能一直等待。MessageResult 76–81也需结合实际完成和返回语义核实。 | 对每条真实父子边分别证明进行中、成功、失败、取消、终态未返回、未知发送、实际返回的消费规则；不会因 false 永久卡住或误计成功。不得将结果缓存当新页面事实。 |
| X04 | DynamicReadingTransaction 131–153取消终态未缓存；ImageSendTransaction 158–161、InterceptionTransaction 105–108 inactive 提前返回，未显式本地退役/终态缓存；Conversation.cancel 391–399级联停止不等于实际 drain。 | 同一任务实例停止后不复活，已发生不可逆动作不重复；仍由实际物理责任源排空，异步晚到回执不影响新实例。MessageTransaction 864–913 未知发送票据保护必须保持。 |
| X05 | PersonalDynamicTransaction 192、303消费 Step 时未使用 nextDelayMillis；动态主业务与个人动态预算有不同计时职责。Conversation.captureIdentity 287–295的再次读取须核实是否为重复前置。 | 原等待及预算语义不丢失，不重复准入；只有证实非必要检查才退役，实际目标安全不减弱，不增加公共计时调度。 |
| X06 | 私聊550–591、招呼448–467/500–515：缓存子结果后实际主页面不匹配可能持续等待；私聊只对特定 tab 证据退出。 | 确认离开与不可观察/部分事实严格分离；用户手动切页、子事务返回、停止、断连、正常轮次完成各自闭合；计数及历史进度只按原真实结果更新。 |
| X07 | NearbyBrowseBusiness 215–255结束流程先进入动态页再底栏双击，步骤以手势 COMPLETED 推进；NearbyPage 96–130 中第二步要求动态页，DynamicFeed 64–103 的独立入口可能同时成立。 | 这是已确认的结构冲突风险，尚未取得真机复现。先证明实际事实可以区分正常入口与结束导航并验证两种执行顺序；若原流程无法区分，不擅改业务规则，提交明确导航方案请求用户决策。不能引入跨业务互锁、静音、优先级、等待令牌、中央交接；不能借手势串行假装业务独立。招呼→私聊、动态→附近的到达证据亦须验证。 |
| X08 | MessageVisualOcr 117–122新 token 是 message-connection-configuration-page-row，FreedomApplication 636–649仍读取旧4字段并把连接/用户运行代次混淆；MessageTransaction 354–355及DynamicReadingTransaction 426传本地 id，App 622–634 parseRoundScope 仍要求旧3–4段标识。 | 关联格式不一致是明确缺陷。分别保留用户会话代次、连接/配置、实际页面、真实业务轮次、子事务及动作身份；不得猜测缺失字段，不通过当前全局业务反查历史责任。 |
| X09 | TransactionAction 的 observeWait 尚未接实际生产观察者；GestureListener.onSegmentFact/onReceiptWaitStarted 未接生产消费者；现有私聊/招呼及多个事务 Fact 字段不足。ObservationCodec 241–300、ObservationPipeline 573–625、Observation.submit 265–294、ObservationEvent 526–590保留中央 lifecycle/单 leaf/捕获条件。 | 直接来源实际字段与周期、等待、异常、动作关联完整；不再由中央 ADMISSION/OWNERSHIP_RELEASED/CHILD_AUTHORIZED/CHILD_RESULT_CONSUMED 推导当前任务；保留隐私、预算、导出及历史数据兼容。runtimeHandoff 参数被多个真实非中央源使用，不能机械删除。 |

### A3 测试及检测反向残留全集（静态分类）

现有登记：26 个 Kotlin 测试文件 / 653 个具名用例；3 个 Python 测试文件 / 52 个用例，合计 705。实际文件和登记用例数量核对，仅为历史扫描基线，不是必须维持的数量；当前失败与有效保护由 C/D 核实。下列 7 个文件含真实旧中央类型/导入，合计覆盖150个用例（非指150个全失效）：

| 文件 | 已登记用例 |
|---|---:|
| app/src/test/java/com/freedom/RuntimeObservationContractTest.kt | 7 |
| business/dynamic-browsing/test/DynamicFeedTest.kt | 18 |
| business/nearby-browse/test/NearbyPageTest.kt | 17 |
| business/private-messages/test/PrivateMessagesBusinessTest.kt | 28 |
| business/received-greetings/test/GreetingListTest.kt | 13 |
| transactions/test/DynamicReadingTest.kt | 41 |
| transactions/test/PublicTransactionTest.kt | 26 |

另 observation/test/ObservationTest.kt（125）及 app/src/test/java/com/freedom/ui/floating/FloatingWindowContractTest.kt（12）含旧 runtime.foundation 来源/语义字符串；应逐断言区分历史兼容与已经退役的中央生命周期假设。9个目标文件共287个登记用例，其余17个文件直接旧名筛查未发现同类引用；全部有效保护继续执行。先前已移出登记的83个旧中央专属用例已退役，仅以删除前固定历史基线追溯；不恢复、不逐项迁移。若发现实际仍有效的保护缺口，按现行规范独立登记和裁决，不将83与当前705相加或将数量作为施工目标。

verify.py 913–923 防止恢复中央运行层的规则保留；1029–1088动作职责/可见性、1280–1308动态依赖、1393–1459 App/UI能力边界按实际新接口核对，1488起的精确42边及真实禁止依赖编译探针保留。test_module_boundaries.py 等原有正式验证规则不得整体放宽；CI 首个断言失败不是检查完成。C02 纠正实际失败及明确残留的失效规则，保留现行有效检测；C03 核实正反交叉证据，D01 执行正式门禁，不建设平行检测系统。

四份退役脚本残留：business/private-messages/verify-retirement.py:34 旧register字符串；docs/tasks/active/nearby-browse/verify-retirement.py:37–39旧调用块；docs/tasks/active/accessibility-unified-entry/verify-retirement.py:49,84旧清理/截断测试；docs/tasks/active/observation-system/verify-retirement.py:26–28,138–180硬绑定已删除runtime文件及补丁。C 依据现行用途和真实删除反证修改仍有效探针或登记历史退役依据，禁止因为脚本失败复活中央代码，禁止无依据删除保护。

### A4 冻结剩余施工清单（按闭环而非报错、文件拆分）

| 批次项 | 施工责任与同步范围 | 完成证据 |
|---|---|---|
| B01 | 无障碍实际事实入口与事件；四业务首次事实、订阅、重连、当前性、退出/未知；X01 | 无中央供节点、无新增统一轮询；事件和启动、断连与BUSY反证 |
| B02 | 现有动作能力最小必要收敛；七事务、公共导航及四业务的提交/真实回执/取消/排空同步；X02 | 每请求物理闭环、复用安全检查、无提前重试或复制守卫；不扩依赖边 |
| B03 | 七公共事务及父子真实结果合同，消费实际终态、失败/取消/未返回、局部时间；输入/OCR/AI/持久化现有合同；X03–05 | 逐直接父子边正常/异常/停止闭合，无重复发送、无假返回、无复活 |
| B04 | 私聊、招呼直接入口与结果消费、停止、重连、历史/轮次；X06 | 独立主业务完整流程、原计数与历史规则不变 |
| B05 | 动态业务去除旧接口、直接详情/手势/导航，原计划及时间 | 自身完整轮次及实际目的页，所有直接调用点一致 |
| B06 | 附近业务去除旧接口，资料/广告/手势/退出真实结果；X07 | 原策略和独立边界成立；双业务入口冲突反证，无法按原流程区分则显式提交用户裁决，未解决不核销B |
| B07 | App 实际工具、七事务工厂、四业务独立启停及 UI/浮窗、真实服务生命周期 | 旧runtimeImpl/register/旧启动接口全部退役；App只装配与全局启停，无逐步业务控制 |
| B08 | 各责任源观测直连，OCR/消息/轮次关联，实际周期/等待/异常及旧中央投影退役；X08–09 | 原有效观测及历史兼容，真实关联不丢失，不成为控制路径 |
| B09 | B 全部变更接口及正反消费者交叉核对，旧引用/隐式代理/重复能力反向清理 | 同一候选生产树完成，17模块42边不变，禁止按B子项分别推送；不以未编译App作为成功 |
| C01 | 清除旧运行层专属测试与剩余旧依赖；仅针对实际失败及明确残留修复仍有效的测试，使用新架构实际接口；登记同步 | 失效测试退役，有效保护不丢失，不恢复旧夹具机制、不改生产代码、不以数量为目标 |
| C02 | 清除失效旧架构检测；针对实际失败及明确残留纠正现有检测和仍有效的退役脚本，保护批准的新架构 | 保留有效门禁、依赖与职责保护、中央机制禁止复生及适用的实际删除反证；不降级真实保护 |
| C03 | 对实际生产接线、旧残留清除、有效测试及检测成果正向、反向、交叉验证，核对X01–09及登记 | 实际证据与未决缺口；不迁移旧测试、不建设新测试体系、不修改生产架构，不以数量或编译成功代替闭环 |
| D01 | 全仓正式 CI/真实编译/全量测试、适用CodeQL及APK构建签名 | 真实运行证据及报告，不能以静态扫描冒充 |
| D02 | 四业务独立启停和真机完整闭环；删除其他业务反证、手动切页/取消/断连、双业务页面冲突与未知发送、观测核验 | 真实设备证据及用户验收，未验收不得宣称交付或核销 |

**冻结约束**：B01–09 是同一个集中生产闭环施工范围，不是9次远端提交；若施工途中发现新增真实缺口，记录提供者、调用者、证据、影响及必要性，禁止无依据扩展范围。B 已提交但未验收；先以批准架构和业务契约只读核实实际生产接线，明确缺口另行登记并按授权最小修复。C 只清除失效旧测试/检测及旧依赖、修复实际失败的有效保护并验证；不得为测试改生产、不得恢复旧机制、不得无关重构；D 必须依据实际 CI 和设备。不得复原中央运行层、设置替代调度器、扩大公共职责、引入跨业务控制、通过额外等待弥补接口缺陷或为了通过 CI 恢复已退役机制。

**A 状态**：全仓静态接口扫描与关键调用链交叉审计完成，剩余范围冻结；不宣称逐断言等效、独立检测实际运行、全仓编译、真机语义或无任何其他缺陷已证明。授权 GitHub 远端文件接口可用，未建立本地可运行全量 Gradle 工作区，因此本批不伪造独立门禁或构建证据。A 历史 CI FAILURE 保留；X07 已在46d66459按用户裁决修改，当前CI49445146131 FAILURE，B/C/D完整验收未完成。A仅治理记录，不核销原 DIRECT-DECOUPLE-01。

## 独立去中心化｜05E 公共会话自身直接闭环（源码候选，未验收）

- 05D 基线 `8cf1eccb98a117d0d395defc22b5712c7c70521c`；CI49434486689 FAILURE，生产直接编译诊断120→45，个人动态22→0、资料48→0，仅会话45；架构门禁仍阻断旧runtime。05E 会话移除PublicRuntime、RuntimeTransaction、ChildAuthorization、中央结果归还及旧诊断接口；实际停止/连接条件、局部任务状态、直接子结果、真实独立返回及物理排空由自身负责。保留身份采集、消息与图片/拦截顺序、数据契约及原私聊非返回终态/招呼待返回差异；ConversationResult区分业务结果、已确认返回、终态与返回原因，同实例终态不重复执行。责任源事实待App/观测直接装配。
- 05E 仅修改公共会话及治理文档；私聊、招呼的旧构造/回执消费者随06A/B迁移，现有测试夹具仍有退役依赖待10逐断言迁移。源码检查不等同编译或测试，CI PENDING，设备 NOT_RUN；禁止正式交付。

## 独立去中心化｜05D 个人动态及资料自身闭环（源码候选，未验收）

- 05C 基线 `8f936d63997c558069a23b203c9a8d3b665c52ab`，CI49433710371 架构及编译失败：直接编译诊断172→120，动态详情43→0、个人动态31→22、资料48、会话50；无05C新增生产直接诊断。05D 个人动态及资料移除旧中央接口、授权、结果归还；直接父子调用及局部真实结果，停止隔离所属动作、实际返回与物理排空才报告返回成功。保留原身份判断、动态阈值、列表阅读时间/动作、未知页面语义与返回控制。资料与个人动态事实直接回调，装配待07/09；会话直接消费真实资料身份结果，05E去除自身旧接口。主业务、App旧调用仍待06/07。
- 现有身份/动态结果独立性测试改用新合同，修正05C测试嵌套状态类型限定；原个人动态夹具仍绑定退役运行层，下一步按真实工具及事实迁移，不能视为测试通过。CI PENDING，设备 NOT_RUN，禁止正式交付。

## 独立去中心化｜05C 动态详情直接执行及真实结果（源码候选，未验收）

- 基线 `477517ca42472c4fd425d851e0b26ae5849e01e9` / CI49432794312 FAILURE：旧runtime门禁仍阻断；生产编译诊断338→172，图片发送76→0、拦截63→0、会话77→50，剩会话50、详情43、个人动态31、资料48；未发现05B新增直接编译诊断，测试未执行。05C 动态详情退役RuntimeTransaction、PublicRuntime、ChildAuthorization和中央完成归还；自身直接读无障碍、消费本次手势回执及真实排空，以单次Step返回原局部下一步时间或真实Result，终态同实例不重做，实际停止取消所属动作与辅助任务。原计划、时间预算、OCR非阻塞、导航及真实进展判断不改。实际诊断事实按原因/性质/动作和本事务身份直接回调，07/09装配现有观测。
- 个人动态实际详情调用改用直接Step结果，按真实返回确认原父页后消费原阅读槽；自身旧生命周期待05D。会话/资料默认详情工厂签名同步；主业务及App的旧构造/调用者随06/07迁移。DynamicReadingTest 原详情夹具、局部不完整事实反例及具名测试原位迁移，新增回执未排空及同实例不重做断言；个人动态混合夹具待05D。仅源码静态候选，未本地Gradle验证；CI PENDING、设备 NOT_RUN，禁止交付。

## 独立去中心化｜05B 图片发送、拦截直接调用及真实排空（源码候选，未验收）

- 基线 `13cff1de0c2efe836e517f77c65325aa6907c02a` / CI49431166041 FAILURE：架构检测阻断旧runtime导入，transactions六文件仍引用删除接口，编译诊断会话77、图片76、拦截63、详情43、个人动态31、资料48；MessageTransaction/TransactionAction 无直接诊断。05B 图片、拦截退役中央授权及结果归还，直接调用者提供实际停止条件；局部事务自行读取节点、保持既有阶段、原图片未决凭证和原拦截安全判定，直接返回可区分未完成/终态、真实返回与失败的专属结果。会话直接消费，不经中央授权；其余会话、资料及动态生命周期仍待05C–05E。
- 原物理 GestureListener.onDrained 明确与 onResult/UNKNOWN 不同，05A直接动作消费器遗漏排空事实；本批在现有 TransactionAction 内关联本次实际请求的排空，局部取消/回执不提前抹去；消息及两个末端事务仅在自身实际请求排空、必要真实返回条件成立后交付结果；不增加计时、调度、物理队列或新业务前置。原直接动作及消息回归原位增加迟到、错误ID、UNKNOWN和同实例不重发断言；图片/拦截既有混合回归仍含已删除的父子授权夹具，须在05E实际父事务接通时原位迁移，未删除原断言、未减门禁。静态差异检查，CI PENDING、设备 NOT_RUN，禁止正式交付；05B软件验收仍未完成。

## 独立去中心化｜05A 消息事务直接调用及结果（候选，未验收）

- 05A 消息末端事务及直接会话调用候选：CI49430242695 拦截两处参数错位消除，动态详情84→43，TransactionAction 无直接诊断，剩旧生命周期/观测阻断；04工具接线候选未组合验收。MessageTransaction 不再实现 RuntimeTransaction，不持 PublicRuntime/ChildAuthorization、不申请中央许可/回执归还，实例独占任务，调用者传真实停止条件及装配阶段实际用户会话关联代次；自身从无障碍读取与复核，实际连接/配置/中断代次变化隔离；直接返回 MessageResult，同页实际确认不足只复核已算结果而不再次执行。ConversationTransaction 直接调用并消费该结果，其他父子链待05B等。原生成、持久化、输入、发送、未知防重不改。旧AI等待/页面事实改为现有 MessageFact 可选只读字段提交，App真实观察映射和用户会话关联装配待07/09，不宣称已闭合观测。MessageTransactionTest 移除中央测试夹具，原具名用例保留，直接结果、同实例重复调用不得再写/派发/生成，重启新实例/会话隔离；其他文件混合夹具待迁移。当前静态差异核验，CI PENDING、设备 NOT_RUN；禁止交付。独立性验收：隔离其他主业务及一切中央控制，仅实际入口事实、必要工具和用户全局启停即可自行判断、执行、读取后续事实、消费结果、结束；05/06落实，11独立性反证，禁止父级节点供应机制。

## 独立去中心化｜04B-4B 动态详情非阻塞动作与拦截编译修复（候选，未验收）

- 04B-4B 动态详情非阻塞动作直连候选：CI49428200601 发现 InterceptionTransaction 两处返回定位函数因新增可选样本参数位置错误，改为具名 control 参数；五个其他事务的报错显著减少，仍有旧生命周期与观测阻断。DynamicReadingTransaction 直接用现有 Navigation.readCurrentOnce、GestureApi.coordinates、TransactionAction 同一请求/守卫/精确回执，非阻塞 awaitReceipt=false，不新设等待线程、物理队列或8秒同步等待。Pending 持真实 ActionStep，独立结果页版本、原阅读预算、250ms等原局部步进值、回执状态区分、进展判定和取消隔离保留；返回可复用本事务同一有效样本，无父级节点供应。实际 locator 校验所需范围，当前且局部缺失的树不因 BUDGET_FIELD 之外的局部限制被一律拒绝；仍要求同窗口/平台、局部目标、实际遮挡及必要文本。原 PublicTransactionTest 增加异步、局部证据与精确回执断言；DynamicReadingTest 的详情工具夹具改用直接无障碍/手势，旧父子生命周期夹具、PersonalHarness 与其他组合测试待05迁移及工程核验。此处仅完成04工具接线候选；05必须退役剩余旧执行/授权/结果归还与诊断依赖（09装配观测），不新增中央接口。确认子事务自己从无障碍唯一入口按需读取，父级只调用与消费结果。静态核验，CI PENDING、设备 NOT_RUN，不核销或交付。

## 独立去中心化｜04B-4A 会话/资料/图片/拦截/个人动态实际工具直连（候选，未验收）

- 04B-4A 会话/资料/图片/拦截/个人动态实际工具直连（候选）：五个事务直接持 AccessibilityClient、GestureApi，复用既有 Navigation/TransactionAction 真实节点、定位、派发及结果；移除中央动作回执转发。调用者显式传局部当前条件，尚引用删除的父子生命周期（05退役）。原恢复的单次样本由 Navigation.readCurrentOnce 直接取得，不引入重试/缓存；独立返回仍按原确认预算。图片状态回调直接接收样本、范围、可点击及局部当前条件，不传中央授权，App实际装配待07。原识别、状态分支、持久化、图片发送未决凭证、手势算法及阅读计划不变。原组合测试依赖旧父子Runtime夹具，原文件与具名断言不删、不跳过，随05对应父子闭环迁移，不宣称本批测试通过；动态详情独有非阻塞动作回执待04B-4B，04A局部不完整事实复核等效性同步待核实。04B-3 CI49427056031 消息编译诊断126→63，剩父子/观测及连带错误，公共事务测试未执行。04B-4A静态差异核验、CI PENDING、设备 NOT_RUN；尚不可构建/交付。

## 独立去中心化｜04B-3 公共消息事务实际工具调用（候选，未验收）

- 04B-3 公共消息事务实际工具接线候选：MessageTransaction 直接使用 AccessibilityClient.readPage、MessageParser.parse 的实际截图/OCR接口、TextInput.enter/matches、GestureApi.coordinates及 TransactionAction.submit 真回执；原样本只在真实平台仍当前时复用，独立样本版本不得重复；实际最终发送保留同联系人、最新位置、消息尾部、输入框及按钮定位、实际文本复核。持久化预留、未知发送独立回读、防重和原AI/数据调用流程不改。原测试的工具夹具改用真实接口代理，保留具名用例；物理提交返回false不证明具体BUSY，诊断改为SUBMISSION_REJECTED，非派发与未知结果保护不降级。旧父子授权/结果归还及诊断仍有原删除接口引用，明确待05/09退役，不新增兼容实现；App构造接线待07。04B-2 CI49425918316 Navigation/TransactionAction/DynamicText 无直接编译诊断，剩7事务文件阻断。04B-3静态差异核验，CI PENDING，设备 NOT_RUN，不核销。

## 独立去中心化｜04B-2 公共导航直接事实及动作（候选，未验收）

- 04B-2 公共导航直连候选：Navigation 直接 AccessibilityClient.readPage(includeText=true) 消费真实事实、PageSnapshot.isCurrent 校验、调用者显式传入已有样本及局部停止条件，不新增缓存/调度或重读既有有效样本；原5次读取上限、500–700ms停顿、两次独立同窗口同平台事实确认及实际控件定位保留。ComponentReturn 直接持实际工具入口和局部返回检查点，不再接收中央回执。TransactionAction 修复已收到精确回执后提交调用异常仍返回UNKNOWN的结果优先级缺陷；未收到回执仍UNKNOWN。原导航直接/返回恢复回归在 PublicTransactionTest 原位迁移，观测页面事实及等待由现有局部回调提交，09接实际观测。原中央授权断言不是新机制；实际调用者及其他组合夹具仍待04B-3/4、05、06。04B-1 CI49424599915 DynamicText 与 TransactionAction 无直接编译诊断，剩余8个事务文件阻断模块测试。04B-2 静态核验，远端CI PENDING、设备 NOT_RUN，不核销。

## 独立去中心化｜04B-1 动态阅读截图及OCR直连（候选，未验收）

- 04B-1 动态阅读截图/OCR直接接线：DynamicText 去除 CaptureRuntime、ChildAuthorization、中央 PageSnapshot，直接用现有 AccessibilityClient.captureWindow(page.window, page.finishedStatus, sample.bounds)，以当前事务条件、平台实际新鲜度及原阅读剩余时限约束截图和识别。识别前后检查实际页面；拒绝由原无障碍事实源记录，不重复上报。保留原 native 优先、未知不置零、每组最多4个裁剪、单辅助物理worker、非阻塞消费及原计划计算。DynamicReadingTransaction 的实际 DynamicText 构造与 start 调用同步接通，诊断关联标识暂取原调用者字段，随父子直接接线退役；其余旧执行接口尚待04B/05。DynamicReadingTest 的4处截图夹具及样本字段原位迁移，不删除具名用例。04A CI49423217369 在 TransactionAction.kt 无直接编译诊断，transactions 其余9个文件编译失败，混合测试未执行；04B-1 CI PENDING、设备 NOT_RUN，App 实际装配待07，不宣称模块闭合。

## 独立去中心化｜04A 公共事务动作直连（候选，未验收）

- 04A 公共事务动作直连候选：现有 TransactionAction 直接消费 AccessibilityClient、GestureApi。原 ActionStep 局部检查点保留，真实请求监听器绑定精确 Pending 与请求ID；拒绝提交和实际 NOT_DISPATCHED 才解除保留，UNKNOWN/局部超时不作未派发，retire 仅取消本请求，不宣称物理排空。首次派发使用真实新节点事实及实际目标定位，发送文本确认由调用者提供已有输入比对；复用 validateActionWindow 的拓扑/遮挡检查，不重复采集节点；连续段只检查同平台及拓扑，原手势引擎负责物理串行。原8秒回执等待、开始/结束/超时事实以局部可选观察回调返回，09装配源事实。现有 PublicTransactionTest 两项检查点用例原位迁移，旧混合组合测试及实际事务调用者仍待04B/05，不能宣称 transactions 编译通过。上轮 CI49422236810 Gesture 生产、测试编译及测试通过，全仓阻塞 transactions。04A 静态差异核验，CI PENDING、真机 NOT_RUN，不核销、不交付。

## 独立去中心化｜03C 手势实际请求及结果接线（候选，未验收）

- 03C 手势请求直接接线（候选）：原 GestureApi.submit 的最终派发检查由宿主全局 guard 改为每条实际请求显式提供原 GestureRequestGuard，现有物理队列 Entry 直接持请求、guard、监听器；GestureEngine 在原实际派发/连续段边界调用该请求的 guard，保留锁外事实复核、锁内精确请求/坐标/取消复核、实际派发标记、真实回执、超时UNKNOWN、取消和物理排空。AndroidGestureSystem.create 不再接收中央 guard。App 原 installGestureHost 直接装配唯一服务手势引擎，生命周期关闭并解除同一实例引用，不再经 runtimeImpl.gestureGuard/bindGestureHost。此处不建立跨业务权限或任务映射；实际事务调用者必须在04接入真实当前目标、平台状态、局部任务取消和发送安全，App全局启停归07，不能将本批视为真实设备派发已闭合。9处 GestureStandaloneTest 夹具迁移显式请求 guard，原断言保留，串行测试增加不同请求拒绝/成功反例；门禁、算法、时限、测试登记均不改。上轮 CI49421441815 Message编译及测试通过，Gesture原测试通过，全仓阻塞迁移至transactions。03C 远端 CI PENDING，设备 NOT_RUN，不核销。

## 独立去中心化｜03B 现有工具直接调用：消息截图与OCR（候选，未验收）

- 03B 消息截图/OCR（候选）：MessageParser/MessageVisualOcr 直接用 AccessibilityClient.captureWindow(page.window, page.finishedStatus, region)，以真实平台新鲜度与调用事务取消条件贯穿捕获和识别。保持既有截图失败事实、原始像素/来源摘要、局部几何、OCR时限、接收/发送方向、唯一锚及独立回执保护。原生 MessageObservationId 仍仅持平台事实；仅本次识别结果携带调用事务提供的局部引用身份，用于证据复用隔离，不是授权、注册或共享状态。跨任务/未绑定、连接/配置/窗口变化均拒绝复用；诊断标识仅用于既有OCR事实。原消息测试原位迁移真实平台事实夹具、跨任务反例及截图拒绝/取消调用反例，测试名称与门禁不改。03A CI49420709459 证实 input 生产、测试编译及测试任务通过，全仓失败仅 message 编译及其反向依赖检查。03B 源码候选静态核验，远端 CI PENDING，真机 NOT_RUN；实际 MessageTransaction/图片事务调用者须提供每次实际任务的局部身份及取消条件，归04/05，App归07，不提前核销。

## 独立去中心化｜03A 现有工具直接调用：输入（候选，未验收）

- 03A 输入工具（候选）：TextInput 直接持有现有 AccessibilityClient，readPage(includeText=true) 提供实际节点，accessEditor 返回真实 EditorOutcome；同次输入内仅复用刚读回且仍有效的页面用于紧接的写入，独立读回仍重新采样。调用者显式提供取消条件与诊断关联标识（后者不授予操作权）；保留局部会话选择、编辑器绑定、连接/配置变化隔离、平台最终检查、分段和真实结果。原读取失败用例改用实际平台接口夹具，新增直接读写/读回/取消和失效反例，登记同步；InputExecution、门禁、规范不改。上轮 CI49419914578 的 accessibility 编译及单元测试任务无失败，全仓失败在 input、message 旧引用。本批本地 Android 构建不可用，远端 CI PENDING。App TextInput 装配、MessageTransaction 调用者及消息截图/OCR 仍待接线，不宣称跨模块闭环或正式验收。

## 独立去中心化｜02 纯节点解析直接事实接线（候选，未验收）

- 基线 `8be94ea1505c1462158969c674adc7e8916ff8fa`。原10个纯节点解析文件（DynamicFeed、NearbyPage、Inbox、GreetingList、MomoMessages、DynamicReadingPage、ImageSendEvidence、MomoComposer、MessageInbox、PageTree）直接改用 `com.freedom.accessibility.api.PageSnapshot`，原窗口、节点、局部完整性、结构、方向、几何、发送回读判定保持原样。9个文件仅替换导入；MomoMessages 的消息观测身份改用真实样本版本、请求开始的连接/配置/窗口修订、实际窗口及采样时间。配套修改现有 MessageParser 原生入口与 MessageObservationId，删除其旧中央运行代次字段，不伪造代次，不引入替代类型、采集、缓存或调度。
- 消息 OCR 的旧 CaptureRuntime/OperationAuthorization 及旧代次比较仍在待接线范围，现阶段不可编译；真实调用事务必须闭合停止/跨任务隔离后才准入旧证据复用，不能把平台连接代次当任务代次。旧 OCR 断言、跨任务反例和八个混合测试文件保持，不删除或跳过有效保护。其余执行调用者、首样本/事件消费、既有 accessibility 编译缺口见下述修复，仍待远端验证。原架构门禁、Gradle、测试登记不改。仅静态差异核验，完整编译/CI PENDING，真机 NOT_RUN，不核销、不交付、不合入 main。

- 无障碍编译修复：CI49419077698 在 :accessibility:compileDebugKotlin 报 FreedomAccessibilityService.kt:441–442 的三个编译诊断，根因是 WindowQuery.nodeSnapshot 新增末尾 Boolean activeOnly 后旧尾随 lambda 绑定错误。原 validateActionWindow 调用显式指定 onWindowSelected，保留 activeOnly=false 默认及原窗口、节点、轨迹、遮挡、时限校验；无新接口或逻辑。无障碍模块13个 Kotlin 文件定向检查未见其他同类调用。原测试及检测不改；远端复验 PENDING，不提前核销。

## 独立去中心化｜01 无障碍事实读取与事件更新（候选，未验收）

- 起点 `f67557b886194b8bf445bb43776bea4ddd75595d`，新分支 audit/runtime-direct-decoupling-20261214。施工三个最已写入 AGENTS.md 及00分片：最短调用链、最短完整闭环、最小必要前置。
- `AccessibilityClient.readPage(includeText)` 直接复用既有 observation 查询 lane/1500ms上限、WindowQuery.nodeSnapshot、captureNodeTree、实际窗口/root复核及平台连接/配置/拓扑/内容证据。主动读取无需先有事件，不再先单独 activeWindow 再采集整树；真实选窗时分配样本版本和采样时间。PageSnapshot 只持窗口、节点、版本、时间、实际请求起止平台状态及部分原因；不含业务身份、租约、工作代次、授权或业务决策。成功、部分、拒绝沿用 AccessibilityReadResult；isCurrent 仅表达已观察事实新鲜性，不授予写权或证明字段完整。
- 原事件100ms全局首条保留/后条抑制会丢失最终修订通知；原位改为每个现有订阅邮箱仅合并同键、相邻且尚未取出的内容通知，保留最新修订；已取出则后续变化照常传递。队列满优先淘汰较旧内容通知，保留拓扑；全拓扑满仍显式统计溢出。coalesced 统计被替换的待交付订阅记录，不代表真实页面变化次数。原有过滤、线程、容量、连接/隐私及物理查询资源保护保留。
- 仅改4个无障碍生产文件；无新文件、线程、定时器、采集规划、缓存、共享等待、业务注册或中央运行机制。截图、输入和手势实际能力未改。现有只读事实可直接共享同一个返回对象；当前没有额外缓存或自动事实广播，首样本实际 App 调用及事件后的业务消费尚待接线。事件过滤、队列极端溢出及真实设备事件缺失的端到端影响仍待验证；不得宣称所有实际变化必然已被采集。
- 现有 A04/A05 测试文件新增3具名用例：detachedPageFreshnessDependsOnlyOnActualPlatformFacts、deliveredContentDoesNotSuppressTheLastNewRevision、fullContentQueueRetainsLatestRevisionWithoutEvictingTopology；原 duplicateContentEventsAreCoalescedPerWindowAndGeneration 改为受控队列夹具，保留按窗口/配置区别、合并计数，并断言最新通知替换旧通知；登记同步。原测试保护仍需实际运行。新抽象方法在后续业务/事务接线时更新相关旧模拟 AccessibilityClient 夹具，不建立兼容缺省。旧runtime 83个登记未核销。
- 自动 CI：仅把本独立分支加入 push triggers，同时清除物理删除的 :runtime 测试/构建/CodeQL任务及对应空报告路径，其他现有验证门禁保持。整体尚不具备可构建前提（28文件仍引用中央合同，旧 verify.py 和测试登记仍指向已删除模块）。实际CI待核实，设备 NOT_RUN；临时分支触发范围不得带入 main。
- 后续：实际验证无障碍独立能力，按真实消费字段接通10个纯解析文件及实际首样本、事件更新消费；不恢复旧类型契约/中央机制，不以当前候选声明01验收完成。


## 独立去中心化｜删除后连接缺口首次源码检查

固定基线 `5b643d98bf4b46de3565e074dc94d222ea5f40a1`；远端递归树未截断，runtime 目录为零，17模块128个生产 Kotlin/Java 源码逐文件读取并筛查旧中央包引用，再复核真实接口、调用、接线及易误判的名称。**28个生产文件直接引用 com.freedom.runtime，集中在8个模块；另外 HomePage 与 FloatingWindowService 经 App 消费启停。其余9模块无中央包直接引用，不等于接线、安全或测试均已闭环。** 这是源码静态检查，不是实际编译错误清单或最终逐断言验收。

| 模块 | 直接引用文件 | 实际缺口 / 可直接使用的现有事实 |
|---|---:|---|
| app | 1 | FreedomApplication 原中央实例、注册、启停、事务工厂、手势绑定及 RuntimeFact 投影断开；HomePage 与 FloatingWindowService 启停间接断开。保留用户意图及装配，直接连接现有能力；不重建注册调度。 |
| private-messages | 2 | PrivateMessagesBusiness、Inbox；本身列表/遍历/历史访问/会话目标保留，旧执行身份、节点/动作/父子结果连接断开。 |
| received-greetings | 2 | ReceivedGreetingsBusiness、GreetingList；列表、选择、轮次计数保留。GreetingRound 的 closing 持久 payload 写读依赖旧枚举名字，必须保护既有实际数据读写语义，不保留中央类型。 |
| dynamic-browsing | 2 | DynamicBrowsingBusiness、DynamicFeed；现有阅读计划/列表判定/详情调用，旧执行、节点、动作、子结果断开。 |
| nearby-browse | 2 | NearbyBrowseBusiness、NearbyPage；自身列表、滑动、资料、广告及结束动作依旧合同调用；不恢复跨业务关闭交接。 |
| transactions | 15 | action/TransactionAction；conversation/ConversationTransaction、ImageSendTransaction、InterceptionTransaction；dynamic/DynamicReadingPage、DynamicReadingTransaction、DynamicText、PersonalDynamicTransaction；message/ImageSendEvidence、MessageTransaction、MomoComposer；navigation/Navigation；page/MessageInbox、PageTree；profile/ProfileTransaction。纯解析只需真实节点输入；其余按直接父子、节点、工具结果及局部状态连接，保留现有业务算法。 |
| input | 1 | TextInput 的 EditorRuntime、操作授权、页面获取、实际编辑连接断开；已有 InputExecution、EditorTarget/EditorOperation/EditorOutcome、AccessibilityClient.accessEditor。真实会话绑定、分段、取消、读回保留。 |
| message | 3 | MessageParser、MessageVisualOcr、MomoMessages；真实节点输入及现有 AccessibilityClient.captureWindow 的截图结果连接；现有解析/OCR能力不迁移。 |
| accessibility | 0 | AccessibilityClient.status/subscribe/activeWindow/nodeSnapshot/validateActionWindow/accessEditor/captureWindow 均存在；NodeSnapshot、WindowSnapshot、读取结果存在；现有事实入口欠首样本、事件更新、必要新鲜读取及供消费者使用的完整事实连接。先用既有查询和事件机制，不假定必须新增类。 |
| gesture | 0 | GestureApi.coordinates/submit/cancel、GestureListener.onResult/onDrained、AndroidGestureSystem.create 具备；宿主 guard 接线断开，真实当前目标、安全及物理互斥需闭合，不以无条件放行替代。 |
| observation | 0 | Observation.submit、ObservationRecord、现有来源/证据/存储接口可用；原 runtime.foundation 触发规则和 validateRuntimeHandoff 对实际新责任源及历史记录须核对；非中央来源仍使用 runtimeHandoff 参数，禁止按名称整体删除。 |
| ai | 0 | 未发现中央包直接引用；复用现有生成。 |
| conversation | 0 | 未发现中央包直接引用；复用持久数据和检查点，保留历史兼容与发送未知保护。 |
| reading | 0 | 未发现中央包直接引用；复用原计划。 |
| ocr | 0 | 未发现中央包直接引用；复用现有宿主与识别。 |
| ocr-plugin | 0 | 自身 runtime 子包属于独立 OCR 推理/故障隔离，不是被删除中央模块。 |
| ocr-plugin-api | 0 | 未发现中央包直接引用，保持 IPC。 |

10个仅依赖旧 PageSnapshot 数据契约的文件：DynamicFeed、NearbyPage、Inbox、GreetingList、MomoMessages、DynamicReadingPage、ImageSendEvidence、MomoComposer、MessageInbox、PageTree。优先按真实消费字段连接现有节点事实，不能据缺失类型名字推定必须原样恢复。余18个直接引用文件涉及实际调用、状态、结果或接线，尚未逐调用完成新实现。

关键事实入口：AccessibilityTypes.kt:372–426（平台已有调用）；GestureApi.kt:35–76（真实回执与排空）；AndroidGestureSystem.kt:38–67（宿主 guard）；TextInput.kt:48–152（实际输入绑定及读回）；Observation.kt:260–297、ObservationCodec.kt:241–288（真实来源及既有非中央延迟提交）；FreedomApplication.kt:276–358、404–471（原断开工厂、启停/绑定/观测投影）；HomePage.kt:79、499–532；FloatingWindowService.kt:212–217；ReceivedGreetingsBusiness.kt:31–130（持久轮次 payload）。

工程/测试缺口：settings 与原8条直接 runtime 依赖已删除；tools/architecture/verify.py 仍硬编码 runtime 文件、宿主和原调用许可；TEST-OWNERSHIP-LEDGER.json 两条已删除测试登记共83个具名用例（42页面、41授权），须区别真实保护及已退役机制，不恢复原机制，不降低有效保护。剩余测试源码、反射/字符串、资源及构建边界尚待独立核对。工作流仅 main push 自动触发，本基线无 push CI run，未执行实际编译或设备。**不得将当前检查标为完整验收或已接通。**

下一步按批准的去中心化四项自洽，从当前17模块现有真实能力与输入输出确定最小连接；不复用旧方案、不增加替代中心。本轮未修改生产源码或工程门禁。


## 独立去中心化施工｜规范与职责修订（未验收）

- 删除基线 `207db80d9c15feae01035a01faccbf6c7bdfd55f`；按用户明确授权同步 AGENTS.md、相关分片和职责表，确立组件内部自洽、自身闭环、协作自洽、全局架构自洽；禁止调度器、统一运行层和等价中央机制。
- 17个模块生产源码未改，原有效业务、物理安全、数据及测试合同待实际核实。旧规范冲突已修订相关条款；原架构门禁和测试登记未改，仍可能阻断。下一步以删除后的实际源码核查真实连接缺口，不继承旧专项方案。
- 构建/CI、设备 NOT_RUN；不得交付或合入 main。

## 独立去中心化施工｜物理删除基线（未验收）

- 分支 `audit/runtime-direct-decoupling-20261214`；起点 `f117d306c3e12f1d2536e9f7de41e6f2d88629b5`。仅以 main 原有模块为基础，不继承先前施工分支或方案。
- 本轮删除 runtime 全目录5个文件及 Gradle 模块声明和8条直接入边，剩余17个模块生产源码未变。保留旧门禁和测试台账以暴露缺口；原测试的有效行为保护尚未完成核验。禁止补回旧接口或建立替代中心。
- 仅静态树差异核验；构建/CI NOT_RUN，设备 NOT_RUN；预期旧架构检测及引用编译阻断。不得交付 APK 或合入 main。后续根据实际缺口独立审查现有接口和必要连接，原规范冲突待用户授权修订。

## 两专项组合整合｜授权合入 main（组合 CI_PENDING，设备 NOT_RUN）

- 最新main基线 `001b659b5e07593652d1b1f0fd4a8fe11eb2d195` / CI49289233193 SUCCESS；共同继承的最小前置治理 `af8dcdc50f00d33840d961858930455c3405c5c9`；第二会话 `ab9722fa25a6d5f8f46f532c24c2ae1da95c9643` / CI49358393304 SUCCESS；运行链路 `6309b94caf1a28a015c4c6dc666053c9cb9dec37` / CI49351033288 SUCCESS。三方合并保留main P5-04职责文档、两专项及共同33提交成果。暂不宣称main已移动或组合验收通过。
- 第二会话S01–S06软件验收通过：列表数量/预览退出回复范围和访问存储，当前正式消息范围负责业务裁决，历史记忆不以观察时间否决事实；v15兼容读旧布局，真实任务身份、方向、预约、去重和独立回执保留；无独立实例证据不得编造身份。原故障复放及设备S07 NOT_RUN；旧APK不可读取新v15记录。完整施工依据保留在独立分支历史。
- RUN-CHAIN-01-SOFTWARE候选子项软件验收通过：S01主动页回调退役、S02 activeWindow完成后50ms降级退役、S08重复局部谓词/定位退役、S09未提交返回有效目的页可作首样本；独立确认、物理排空、授权及真实回执不变；E02/S06独立待证及设备验收不关闭。先行最小前置治理S01–S09共同基线全部保留，不扩大其裁决。
- 组合候选仅进行三方源码/测试及职责文档合并，不新建生产机制；Gradle登记741个；main正式工作流保持原内容，临时验证触发配置不得进入main。组合CI与真实设备证据须独立核实；main新变更需再核对，禁止强制覆盖。原P5-04及历史检查点、未结台账和原核销索引继续保留。

## 职责归属增量核验（文档施工候选）

- 原事实基线 `362ebfcfc62cf91d056f1915a75ffd06543f12aa`；D-01核验 `2c046af6aafb7e9ad2537500ef32af67de759765`（main，领先9/落后0），[CI49202102363](https://github.com/ttiaogou/FRDM/actions/runs/49202102363) SUCCESS。该CI对应现有生产树，不是本次文档补丁CI。
- 保留原页面证据S01–S07完整记录及原未结保护、实际采集性能和设备验收条件；原阶段记录不作为现行工程状态。此次仅更新职责事实表达，不核销专项，不更改架构/生产/门禁。P5交叉及完整应用验证待完成。

## 页面证据 S07｜消息原生同样本基础扫描（候选 CI_PENDING）

- CI 49199061535 对应 `fbe2c06bce8adf67dd8d76e5896449d7339904d8`：架构、主程序及OCR APK构建通过，业务测试在 :message:compileDebugUnitTestKotlin 失败（MessageParserTest.kt:106–110，size/get/iterator 无法解析），产物发布跳过。根因是局部计数辅助类 original 与外层同名 PageSnapshot 冲突；两个本轮计数辅助类统一改为独立 backingNodes 属性，保留全部原断言及计数方式，生产代码、测试登记、CI门禁不改。修复提交待重新验证；设备 NOT_RUN。

- 继承 S06 固定 `3d6366c02f9e09252c21f6ba09ea5afeaf038d0b` / CI49197765913 SUCCESS（五项必需任务通过，CodeQL 按原配置跳过）。S01–S06 工程验证通过；真实物理采集、解析耗时、独立轮询必要性及设备证据仍待 E1。
- 根因：MomoMessages.chatPageStructure 与 parse 对同一 PageSnapshot 各自基础 scan；ChatSurface 的惰性消息及 MessageTransaction.frame 在已获会话证明后重读。原 ChatPageStructure 携带本次不可变样本的按需原生解析，原 MessageParser.parse 消费精确对象的基础 scan，ConversationProof 传递同一结构证据；其他样本沿原扫描。不使结构读取依赖正文、OCR 或编辑器，保留原行范围、方向、身份、数据所有权、OCR像素绑定与两次独立真实回执；R07原nativeObservation及ready同页派发保护不变。不新增跨样本缓存、模块、管理器、恢复或授权。
- 原 MessageParserTest / PublicTransactionTest 原位增加根遍历单次/双次正控制、同元数据不同对象重新扫描、正文缺证仍拒绝和真实会话锚点消费；原 MessageTransactionTest worker 夹具消费原结构并保留发送、未知恢复及独立回执断言。未增加测试名或文件，不改工作流或 main。候选 CI_PENDING，设备 NOT_RUN。

## 页面证据 S06｜公共动态详情同样本解析（候选 CI_PENDING）

- 继承 S05 固定 `d1060d0400cd9c75d8d1ff3fd2f7bb10bd7524de` / CI49196762857 SUCCESS（五项必需任务通过，CodeQL 按原配置跳过）。S01–S05 工程验证通过，剩余独立轮询必要性、实际采集及解析性能收益、设备证据尚未核销。
- 根因：详情返回同一快照反复判来源/详情及重解析关闭控件；普通详情、图片评论同一列表重复遍历。原位复用本次返回局部 ReturnEvidence 与 raw listNodes 投影，Navigation 原返回循环增加 internal side 形式，原双谓词调用继续沿唯一循环。仅同一不可变 PageSnapshot 对象复用；不同样本重新识别。保留来源/目的排他、原 PageTree 几何门禁、实际派发复核、独立版本与时间确认、读取预算、OCR/计划及真实动作回执。confirmsScopedPage 仍独立证明来源及详情，不能以单方匹配替代排他。不新增跨样本缓存、管理器、调度或补偿。
- 原 B03 详情回归原位增强真实视频返回中同样本来源判断次数、至少两次独立返回采样及独立样本解析一致性；保留原各类型、缺证、动作故障和OCR保护。无新增测试名或目录。候选 CI_PENDING，设备 NOT_RUN；main 与工作流不改。

## 页面证据 S05｜资料与个人动态同样本结构（候选 CI_PENDING）

- 继承 S04 固定 `3263289e73cc2ce385b1e78850113654918b8080` / CI49195566603 SUCCESS（五项必需任务通过，CodeQL 按原配置跳过）；S01–S04 工程回归通过，设备 NOT_RUN，实际采集及解析性能收益、剩余独立轮询必要性待验收。
- 根因：个人动态执行先 matches 再 read 重做资料壳/选中标签，父页面确认 origin 与 about 选择重复解析结构，资料确认身份后再次取动态标签。原位复用 ProfileSurface：身份完整文字条件由原判定独立细化，个人动态已确认当前样本通过 readConfirmed 消费原结构，父身份、实际 about/dynamic/unknown、初次导航与实际派发新样本分别保留。局部 accepted 仅存于一次导航调用，无跨样本缓存；没有新权威、依赖、模块或补偿。原时长、计数、区域、回执及返回合同不变。
- 原回归测试原位增强实际根遍历计数、双次重读正控制、结构复用与新样本独立性、严格文字反例。候选待 CI，不提前核销。main 与工作流不改。

## 页面证据 S04｜公共会话选中入口同样本解析（候选 CI_PENDING）

- 继承 S03 固定 `61a60d077f92fad0cf97cead457fbce1585faacf` / CI49194150867 SUCCESS（五项必需任务通过，CodeQL 按原配置跳过）。S01–S03 工程回归通过；剩余独立轮询必要性、实际采集及解析性能收益、设备验收尚未核销。
- 根因：ConversationEntry 原分别请求 selected row / avatar / entry region，私聊及招呼定位回调重复解析整列表。原位改为一次 locateSelected 返回同样本 Selection(row, avatar, region)，以明确 captureListAvatar 意图替代旧可空头像回调。私聊原 nickname 唯一性、精确 hint、badge、历史任务条件及归属头像保护保留；招呼原 rowKey、changed name 唯一性、历史/新任务 badge 与设置、非独立点击正文区域保留。来源页身份确认与完整行证据不同，保留原 matches；公共 PageTree 几何独立验证、节点同一性、父子归属、窗口内收及实际派发新样本重检均不删，不引入跨样本缓存。旧三个公开定位回调同步退役；App 工厂不变。
- 原 A03/B02 既有回归原位迁移，增加单次定位消费、原行/头像/区域一致性、跨行区域拒绝，保留异主头像、局部截断及原完整招呼业务回放。无新增目录、依赖、测试名称或门禁；候选待 CI，设备 NOT_RUN，main 与工作流不改。

## 页面证据 S03｜动态首页同样本解析（候选 CI_PENDING）

- 继承 S02 固定 `1bcf6022f99761f0b8db0af81d69b6567dc88c46` / CI49192966304 SUCCESS（五项必需任务通过，CodeQL 按原配置跳过）。S01/S02 工程回归通过；独立轮询必要性、实际物理采集和解析耗时收益、设备证据尚未核销。
- 根因：动态首页 advance 先 matches 再 read，execute 在选择后对同一 page 再 read；父事务返回还重复 matches。原位以 DynamicFeed.HomeScope 局部供应结构、节点投影及列表解析，复用首页节点投影定位上下边栏；Selected 携带原 FeedShape，删除授权前同样本重解析；父返回沿 acceptReturned 唯一原判定。导航控件仍保留原唯一性及遮挡条件，实际独立样本重新识别/定位，所有运行授权检查、计划、时间、手势及子结果语义不变。不引入跨样本缓存或新模块。
- 原 B03 动态业务回归用例原位增强：真实根执行到子授权之间的根遍历计数等于单次列表解析，双次解析正控制、选中 shape 与原样本一致；原新鲜选中行反证、文本缺失/结构准入及整链回放保留。未新增测试名、目录、依赖或门禁。候选 CI_PENDING，设备 NOT_RUN；main 和工作流不改。

## 页面证据 S02｜附近列表同样本解析（候选 CI_PENDING）

- 继承 S01 固定 `774d79a23aba65eaa5a4b7c16105249a999b9f50` / CI49191864364 SUCCESS（五项必需任务通过，CodeQL 按原配置跳过）；main 362ebfcfc62cf91d056f1915a75ffd06543f12aa，仅正式工作流恢复相对共同父提交不同。本次不修改 main 或工作流。
- 根因：NearbyPage.target 对每个候选重走 read/listRoot/outerLists/advertisement；原位由一次 ListScope 供应同样本结构、唯一外层列表、局部内容及广告，ListContent.targets 按需使用本次列表的原始一体行索引，保留原候选次序、原始几何唯一性（包括不合格行）、文字字段完整性、广告未知/遮挡与滑动边界。不保留跨样本缓存，不改变准入、选择权、时间或手势参数；实际最终派发仍以新样本重新定位、比较原 Target，广告独立关闭回执及局部缺证 fallback 保留。
- 原 B03 测试文件既有用例增加根遍历计数、按需批量目标一致性、独立重检和不合格重复几何反例。无新增测试文件、名称或登记。候选尚未实跑 CI；S01 余下普通轮询必要性、真机采集量与解析性能仍待验收，不提前核销。

## 页面证据供应 S01｜候选验证（CI_PENDING，非正式验收）

- 继承 `f67e27e012edeb5319b2df38a5d73680fc5f062c` 全部消息证据成果及原工程验收记录。本候选原位迁移 PageAccess.requestPage、直接生产调用及旧接口回归夹具，运行层内部保留无主调度观察，不开放业务强制无授权采集接口；现有架构检测同步迁移，原测试名称保留。动态详情稳定样本推进保留首个时间基准并消费新的版本，避免重复供应过早样本。
- 保守保留尚无充分等效证据的部分独立轮询、实际派发复核、导航/发送独立确认、全局修订失效、真实编辑器读写及故障只读取证。S01 尚未实际完整编译或验证，部分普通轮询及不足样本推进的必要性仍待核验，不标记已核销、不宣称实际物理采集收益、设备 NOT_RUN。原固定历史剥离重放脚本不随现行源码接口改写。
- 用户明确授权向本候选分支推送以执行远端 CI，main 不动，原任务欠证与临时 CI 配置恢复要求保留。

## 消息证据治理｜P6 正式 main 工程合入（CI SUCCESS；正式业务验收欠证）

- 固定候选 `7d530f3df2444c90f38b7a5825d258d6be80f954` / CI [49183176262](https://github.com/ttiaogou/FRDM/actions/runs/49183176262) SUCCESS：架构、全模块测试及具名登记核查、实际编译反证、双APK构建和产物校验五项必需job通过，CodeQL按原配置跳过。原候选基线 main `50006399c5ddb98fcde9d117617c4834c205584d`；原固定 main `362ebfcfc62cf91d056f1915a75ffd06543f12aa` 包含固定候选7d530f3d（领先2/落后0），正式 [CI49189575181](https://github.com/ttiaogou/FRDM/actions/runs/49189575181) SUCCESS，五项必需job通过、CodeQL跳过。此前专项 P1–P4 8095c017 / CI49173033640、R03/R07/R10 9bbfd8ea / CI49177993914、R09 705ccd8a / CI49179981765 均SUCCESS；详细历史及原断言见固定提交。
- 原施工C01–C07与R01–R10工程对账：结构可证明范围内独立识别、同源新鲜像素复用、显式多目标及历史分离、实际必要发送边界、独立双样本回执、收发交错、剩余义务和惰性上下文已施工。R03/R07现行生产定向审计未发现确定性缺陷，不再安排推测性优化；不宣称全OCR范围还能无损削减或实际请求次数下降。原目标修订、歧义及真实回执安全保护保留。
- R09：原clearVisit按实际绑定保留SEND_UNKNOWN及仍有效的已存草稿，空定位及无有效草稿保持原退役，原业务计数归属不丢失。X07：原enqueue原子保存本visit新建后续批次归属，招呼消费ownsReplyTask，保留原SENT计数、按联系人去重、真实完成及轮次CAS；关联旧完成任务不冒充新批。原B02/B06及worker回归已随上述CI通过。v14兼容读取v1–13，旧不同ID无归属证据维持原判定；不补记历史次数，不降级旧APK。私聊原完整确认草稿一次计数、图片预约、已确认拦截终止及未知只读核验保留。
- P5第01次：定向反向残留检查覆盖AI/会话数据/消息解析/公共事务/私聊/招呼34个生产Kotlin文件及相关宿主、架构入口；旧单触发、admittedPartialRows、全投影强等值及招呼旧计数消费等已识别对象未见有效残留；legacyContinuationProjection、replyTaskId保留实际兼容/恢复消费者。不是全树全部退役符号穷尽证明。第02次：跨模块源码契约及已通过组合/组件回归对照，未发现新的确定性缺陷；招呼恢复回归与数据持久化测试分别验证，不冒称整链真机。第03次：原P0–P4/R01–R10及X07工程成果对账完成，原定逐项独立反例、全树反查仍欠完整证据。第04次：本记录滚动更新；不增加新的施工问题，不删除未完成的台账项。
- 待证：原事故精确拒绝分支PARTIAL；原任务书全树退役反查与逐条V/P/N/X独立证据未完全覆盖；原必需真机、真实provider、实际FULL/REGION请求次数、安装身份及性能收益NOT_RUN/未测。不将CI等同真机，不将工程阶段完成等同正式核销或正式APK交付。MT-06、MSG-04、RG-05等未结事项保留，独立私聊后续专项欠证不在本次核销范围。
- P6工程合入及正式main CI已确认；保留正式设备验收与工程合入的区分，以及原必需交付条件（正式workflow完整blob核验，保留已批准Gradle daemon参数、移除临时候选push触发，核验最终生产/测试/门禁与已通过候选的一致性；后续任何远端修改仍须符合原授权规则）。原候选与最终树逐项一致性、工作流完整blob对账未在本次文档治理重做，已有证据按历史固定提交追溯；上述欠证不得提前关闭。

## 构建耗时优化｜正式 main 参数恢复（CI_PENDING）

- main 20a4049805a0ab014e853a0fa55aca0972e6c8a1 / CI49173193489 SUCCESS。用户明确Gradle daemon为独立持久构建耗时优化，不属于临时验证配置；纠正上次工作流全量恢复时误移除该参数。
- 恢复联合验证通过候选328de18 / CI49172555368的唯一全模块测试命令 `--daemon` 参数，使后续编译器探针可复用Gradle进程；完整工作流与该已验候选仅主分支触发范围不同，仍为 `[main]`。其他测试、架构门禁、APK构建、发布条件及生产代码不变，main新CI待验。未测量本次实际耗时收益，不提前核销原业务证据缺口。

## 私聊后续事务与运行指示器/公共等待专项｜已正式合入（原基线 main CI SUCCESS；业务欠证）

- 共同基线 main a4ba87d10f8e5b49fe66c20d12e12e9a26355d35；私聊候选 8d79ea013eae5b7fe7d0a9646fe7acd9102c1af7 / CI49170021579 SUCCESS；运行指示器/稳定性候选 74c5e4be670598e393bd1edacacea50fb24b3763 / CI49167629704 SUCCESS；联合整合 328de18b1ceb76dffd5977296dffe59071a9e47d / CI49172555368 SUCCESS：架构、全模块测试、具名结果核对、真实编译器反例、app/OCR构建及候选APK上传均通过，CodeQL依原工作流禁用而跳过。
- 两候选共同测试文件精确上下文合并、登记并集725项（Gradle/Python），双方提交历史保留；正式树生产及测试与联合通过候选一致。按用户合入授权，恢复原main工作流完整blob 7569497222473b39052d3565e50efe7385109302，含原no-daemon参数；不将临时触发、尚未单独批准的daemon优化、剥离模拟带入正式树。原固定main 362ebfcf包含联合候选328de18（领先20/落后0），CI49189575181 SUCCESS。
- 本次仅工程合入，不宣称正式APK或真机验收。PM-FOLLOW-UP-01仍保留：完整主业务实际端到端、合法列表反复重入的组合反证、历史有效保护对账、三独立剥离结论对最终树影响复核及真实设备NOT_RUN；已有三剥离成功只对应固定fc55663基线，不做实际删除。原有效保护与业务行为不退役，不提前核销。

## 私聊双目标专项｜P4 跨根准入反证补充（候选 CI_PENDING）

- 固定基线 7f46e2957a8bf2c4a249e10cb7d222c482cd7f68 / CI49168917945 SUCCESS，原两项反射调用修复已通过。P4三剥离仍为固定fc55663基线的三份SUCCESS。
- 源级整链：FreedomApplication:314–330 私聊唯一注册及配置/数据/图片证据接线，PrivateMessagesBusiness.drive:461起实际列表准入、持久visit、直接会话授权、真实回执消费/清理；ConversationTransaction.execute:380起实际入口/身份→消息→父advanceFollowUps→子结果与真实返回/false终态；runtime.release:1654起仅在当前根及无物理未决时释放，重新准入仍依真实主页面。正常有列表的失败轮次finishRound:443起复用CompletedInbox（同签名30秒复查，变化立即唤醒）；未归还且无列表的失败出口不伪造CompletedInbox或清除历史。静态未证明新的生产缺陷：仍停非列表不应重新准入；真实列表恢复允许新根，不能把周期历史重查等同成功，亦不永久封禁未完成访问。
- B01原文件新增 deferredRootRequiresRealInboxBeforeNewLease，使用真实PublicRuntimeImpl、实际私聊admissionRejection及受控驱动/子终态，核实未知非列表延期释放后实际拒绝新根、恢复真实列表才有同代次新租约、旧根/子授权失效。原测试及登记保留，新增1项。受控驱动未运行Android Looper绑定的真实PrivateMessagesBusiness.drive/ConversationTransaction.execute，非完整主业务端到端，未模拟真实存储故障或连续合法列表重入下同一失败的全部组合；该范围仍待平台可执行证据。未改变生产、依赖、工作流或门禁，不核销设备NOT_RUN。CI_PENDING。

## 私聊双目标专项｜P4 CI修正（候选 CI_PENDING）

- 最新失败基线 e0ca02cf1813102a60892980f51c172512b57a2f / CI49167955689 FAILURE：架构与双APK构建成功，transactions 88项2失败（imageFiveActionsReserveBeforeSendAndReturnOnlyProvenResult、interceptionFiveActionsReturnAndAlreadyOnNeverToggles），均为PublicTransactionTest.kt:1267 NoSuchMethodException。上一轮executeWorker改internal后旧JVM反射名称失效；原夹具改为类型明确的直接调用（含后续兄弟子事务），保留全部测试名称、断言、回放及授权/回执/动作计数保护，不改生产、门禁、工作流或测试登记。候选CI_PENDING，完整主业务入口/跨根无进展及设备NOT_RUN仍未核销。

- 正式专项基线 e6a726968c1e7a014a3d7629a207aa568b1e2bd4 / CI49165433462 FAILURE：架构、app与ocr APK构建SUCCESS；Groups2–3中transactions 88项1失败。下载原报告artifact16698295050，PublicTransactionTest.imageFiveActionsReserveBeforeSendAndReturnOnlyProvenResult 第1543行历史图片确认后真实调用父advanceFollowUps第1288行，根因InterceptionTransaction.execute第106行 Android Looper.myLooper未被JVM模拟；不是已证明生产发送失败。原三剥离候选均SUCCESS：49164988803、49165126584、49164850538（基线fc55663，历史兼容存储保留，不等同完整数据退役）。
- 核查transactions全部16生产Kotlin文件：两个internal叶唯一执行调用者为ConversationTransactionImpl.advanceFollowUps，唯一生产入口为已经验证Looper非主线程的父execute。原叶重复Looper包装退役，原executeWorker成为单一内部入口并由父直接消费；保留原叶auth.owner/精确实例/active/互斥/终态/回执及runtime物理排空限制，其他公共事务不改。不修改测试、依赖、架构门禁、工作流或持久化。此项是线程边界收敛，须重新运行正式组合CI，旧剥离成功仅对应各自固定基线；设备NOT_RUN、完整主业务入口尚未覆盖，不核销。

## 私聊双目标专项｜P3正式通过；P4组合回放与三个独立剥离（CI_PENDING，设备NOT_RUN）

- 基线 fc55663f4c176e4f9fe3218dd3a5bb00d1cbae6b / CI49163742521 SUCCESS。独立临时验证分支（均禁止合并/安装候选）：图片剥离 9721046004a2109d2337862ba182219e30abb043 / CI49164988803；拦截剥离 00747491f2bad9b16eec4b99538155da162fa574 / CI49165126584；联合剥离 9e87c90684508c8c4acd83ff1fe1d2a89014b0ea / CI49164850538。各基于同一已验基线；删叶、专属识别、配置、接线及对应活动消费，历史加密格式和兼容数据API/保护保留；联合剥离把原私聊延期终态条件显式保留为privateVisit（仅验证分支）。分别核销6/2/10专属测试登记于临时树，混装保护保留对应另一功能；正式树不删测试、不删功能。
- 正式树P4-A原A03回放增强：当前发送/历史只读确认后，真实会话父消费并授权真实拦截叶，按原组件返回，核销顺序及实际手势次数、不授第三叶；fixture从已确认会话的局部消费边界开始，数据端口脚本配合原真实持久化测试，非完整主业务入口/真机。原运行层回调异常测试改为连续两次拒绝再成功，期间禁止兄弟/根释放；持续永久异常不会伪造消费，真实不可中断/未排空仍受原隔离，未授权公共合同变更。F6本轮同联系人去重已有回归；无合法列表返回时只能原延期释放，后续真实列表重新准入并非证明旧行已变化，跨根无进展循环仍为待反证边界。设备NOT_RUN、三剥离CI及组合CI待结果，不核销。

## 私聊双目标专项｜P3综合CI架构合同对账修正（候选 CI_PENDING）

- 基线 8abb9562f12bcc15aeea8de4b633c0ac6754cd79 / CI49161627769 FAILURE：Groups 2–3 SUCCESS，Group 1 52项中1项失败，PrivateReplyFollowUps 精确方法集合未登记P3-C已批准待办撤回合同；CodeQL及APK构建未执行。根因是新增数据合同与架构检测未同步，不是关闭检测的理由。
- 原精确集合只增 withdrawPrivateFollowUps，仍拒绝额外/缺失方法；原调用者约束保留，新增直接撤回符号只能由会话父事务消费（数据所有者内部不变），宿主/叶/主业务越权反例及接口增删反例原位增强。无生产代码、AGENTS、工作流改动。P4正式准入须待本候选CI通过，真机NOT_RUN。

## 私聊双目标专项｜P3-A通过；P3-B/C/D连续施工（候选 CI_PENDING，设备 NOT_RUN）

- 基线 049bbf0b40b30488819d2588c31a0eebfef4d2c9 / CI49159494634 SUCCESS；P3-B e534e34a89e602d93dd608b052cae97a4507bab9；P3-C 9f93f91a5f1fe70ff2b486ae54b0aaf6646ed109；P3-D本提交。三批单独提交、一次推送验证，不改变Main/PP-DEV。
- D-P03宿主传真实配置资源数，直接会话父只在新图片准入要求恰一，历史预约仅只读；D-P04前边界必须可见且与有区别能力的文字/表情正文修订相符，非文字媒体同摘要不可证明身份，保守UNKNOWN；原计数/方向/唯一候选/状态框保护保留。D-P05前批已实现本次成功回执后单次原消息重试。D-P07未知或可能已派发终态由父请求原数据所有者撤回PENDING拦截为NOT_DUE，保留图片预约与成功事实；配置关闭撤回无预约待办，未决图片仍只读。存储失败不伪造取消；下一次根据持久计数恢复合法待办，图片仍PENDING时不重建已撤回拦截，图片成功核销后方可再按阈值准入；其他联系人不受影响。计数与后续arm分开提交的重启窗口由原父准入直接消费持久计数弥合，无独立恢复器。
- B01同一PageTree复用、删除重复row检查；B02两个move仍有专属阶段差异，保留既有公共动作与导航调用；B03集合索引/状态框与公共parser职责不同，保留独立证据，不做无证明合并；B04精确sendAttempt/阶段/窗口/防重入保护保留；B05 P2/P3已退出明确无进展与历史重放，未证明等效的发送前恢复保留。F7新增资源数0/2、历史边界/并发入站、禁用/撤回/重启计数与原回执测试，原具名用例不删除。实机及完整主业务端到端反例未运行。P4需独立和联合剥离、动态反证、正式整合验证；临时工作流不得进入Main。不提前核销。

## 私聊双目标专项｜P2-C通过；P3-A 原失败图片重试准入（候选 CI_PENDING，设备 NOT_RUN）

- 基线 54f22d73c2800bc18d1f884c217904b41712bd38 / CI49158694588 SUCCESS；专项分支 feature/private-follow-up-extraction-20261213；Main 与 PP-DEV 不动。D-P05用户已裁决：仅本次发送按钮实际成功回执、原消息明确失败且已有重试组件可恢复；历史预约不是实际发送动作证明，不重新打开相册或重新选图。
- P3-A 原ImageSendTransaction仅在首次精确COMPLETED回执且非历史恢复、节点已确认失败、非离线时进入既有RETRY_OPEN/RETRY_CONFIRM；当前实例最多一次恢复尝试（保守有界施工选择），再次失败返回UNKNOWN保留原检查点，不添加新动作链或补偿。已提交重试后无进展仍按P2终止。原A03回放增加同次重试成功、一次失败终止、发送回执UNKNOWN禁止重试、历史失败禁止重试；保留旧离线/历史成功/核销失败断言。真实设备NOT_RUN。
- P3后续：D-P03资源数量准入、D-P04历史边界证据反证、D-P07本次剩余拦截取消及关闭配置合同、其他最小必要性闭合仍待施工；P2-C端到端主业务/会话与真实存储故障未实跑，不冒称核销。临时工作流不得带入Main。

## 私聊双目标专项｜P2-B通过；P2-C 逐级终态、排空与活性反例（候选 CI_PENDING，设备 NOT_RUN）

- 基线 496d28befde0d0735674b3f34c8901c98d9044a1 / CI49157748237 SUCCESS；专项分支 feature/private-follow-up-extraction-20261213，Main a4ba87d10f8e5b49fe66c20d12e12e9a26355d35 与 PP-DEV b61a5b7eed16bdbefa381ceb5146ae64a2ac4412 不动；AGENTS.md、00、职责归属表重核。
- 原A03运行层嵌套排空测试保留成功返回路径并增 UNKNOWN/false正式终态：物理未排空不得交还、不得授权兄弟或释放根，排空后仅直接父消费、逐级交还、旧权限失效、迟到重复回执不串线、根延期释放并重新准入。原A03子事务回放接入真实会话父事务的结果消费边界，验证失败终态不核销、不授权兄弟，拦截核销false/存储异常及已恢复图片核销false不重复动作、精确检查点仍用于核销；测试通过反射注入真实授权和回调所得终态，调用生产advanceFollowUps，不声称执行完整会话入口/返回或实际持久化故障。原B01遍历测试增强失败延期后选择其他未读行断言，保留历史去重保护。
- 三个原测试文件、原41/25/27具名登记不增不减；本批不改生产代码、运行层、工作流或持久化。CI_PENDING。完整主业务drive→会话execute→叶→返回的端到端运行、真实存储异常、原设备证据仍未实跑；缺合法返回控件时不承诺自动回列表，P3合法图片重试及取消拦截合同、P4、E1仍待。不核销。

## 私聊双目标专项｜P2-A通过；P2-B 剩余失败出口（候选 CI_PENDING，设备 NOT_RUN）

- 基线 48b805fdaf1ac7db0adf372ae54e4af876c52507 / CI49156676433 SUCCESS。P2-B仅私聊后续事务及其会话父事务、原回放测试：现有有界读/返回预算内不能证明后续控件或结果时，终止本次局部事务，不将缺证判成功；同一正式终态待物理排空/消费时仅重新交还，保留原发送检查点，不重发原动作。返回无法确认的私聊会话向根提交false，已有根延期出口，招呼普通返回合同不变。已证实未派发且完成原数据释放后延期当前访问，不永久取消业务。
- 图片预约拒绝/数据异常、子结果已返回但核销拒绝或ConversationDataException由原责任层消费为当前访问失败，未确认记录不清除、不授权后续兄弟。避免活跃子事务期间重复查询/arm数据；持久化所有权、存储格式、运行层/导航公共默认行为不变。原回放用例增加缺失选择控件、预约拒绝、返回控件缺失及返回无进展反例，保留原断言。
- P2-C尚需真实父链组合及未排空、迟到回执、数据核销失败反例验证；P3原失败图片重试准入、持久取消剩余拦截合同及历史证据待施工；未获合法返回控件时不承诺自动回列表；设备NOT_RUN。临时CI触发配置仍仅专项使用，不得带入Main。

## 私聊双目标专项｜P1 通过；P2-A 局部无进展终态与逐级消费（候选 CI_PENDING，设备 NOT_RUN）

- 专项分支 feature/private-follow-up-extraction-20261213；P1固定基线 0535308be4034be335649b383a16c5eb4cb9d7c0，CI49154964816 SUCCESS；Main a4ba87d10f8e5b49fe66c20d12e12e9a26355d35、PP-DEV b61a5b7eed16bdbefa381ceb5146ae64a2ac4412 不动。重读AGENTS.md、00分片并按原P2施工任务书核对。
- P2-A：已提交的前进动作经原独立页面确认仍无进展时，不再无条件重放；图片、拦截提交真实失败或未知终态，能确认原会话则真实归还。拦截设置页存在原已识别返回控件时沿原BACK阶段携带失败结果，不重新开关。不能证明合法返回时提交returnedToParent=false；直接会话父事务消费该终态，不授权兄弟，尝试原已证明会话/列表返回链，无父页证据时逐级提交false。私聊根任务只在真实Inbox下继续原遍历，不能确认Inbox且收到false终态时经原release(DEFERRED)释放，保留历史记录，不猜测点击或强制排空。普通未读遍历已尝试的持久访问也登记到既有本轮attemptedHistory，避免本轮历史补查立即重进；无新调度器或公共运行层改动。
- 原事务回放与遍历测试原位增强，保留原断言、原测试登记；候选CI_PENDING。P2-B仍需闭合后续控件缺失、返回阶段无进展及数据核销失败等出口，核实完整父链动态反例；无合法返回控件时只能释放并等待正常页面重新具备准入，不能保证自动回列表。危险动作未排空不得交权，真机NOT_RUN；P3业务合同、P4及最终整合未完成。

## 私聊双目标专项｜P0 通过；P1 局部动作检查点退役（候选 CI_PENDING，设备 NOT_RUN）

- 专项分支 feature/private-follow-up-extraction-20261213；施工基线 b1ddc4f9ef583f6997111a40aede0d0dadb8b33c，CI49153725720 SUCCESS；原整合 CI49152938358 因测试旧 rect 调用编译失败，原位保留坐标断言后重新通过。Main a4ba87d10f8e5b49fe66c20d12e12e9a26355d35 未改。AGENTS.md 与00分片原Blob不变，继承完整阅读。
- P1：图片/拦截子事务直接复用既有 TransactionAction.retire，独立页面证据允许切换阶段时退役普通局部检查点；首次图片 SEND→VERIFY 保留 sendAttempt 精确关联，明确未派发消费后才清理该关联，真实交还成功后清理本地关联。无物理释放、授权、公共动作实现或业务状态合同变更。原 A03 用例原位增强：非关联检查点退役不得丢失迟到回执、实际未消费关联退役后不得消费旧回执；不新增测试文件或降低原断言。P2终态/活性、P3发送成功回执后才准许原消息重试、历史证据与拦截取消合同仍待施工；不核销，临时工作流不得进入Main。

## 当前专项｜NAV 公共导航治理正式整合（生产候选 CI_SUCCESS；main CI_PENDING；设备 NOT_RUN）

- 基线 main `f2cdcdb3a5a39f72b78d3e00fc788b4b13a86d42`，固定专项生产候选 `8eed434848a71433b67c3ca5eddecb0e1126bf40`；E1完成，V1/V2/V3源码裁决。固定生产候选 8eed434848a71433b67c3ca5eddecb0e1126bf40 / CI49131297292 SUCCESS（五必需job通过，CodeQL原配置SKIPPED）；E1核验29份XML、709 Gradle用例零失败/错误/跳过，52 Python通过，登记755→761、零删除；四项非法访问编译拒绝及正常编译恢复，双APK签名/哈希与发布通过；App 26 DEX定向旧符号零残留（专项交接第110节）。
- P1 CI49103707267、P2 CI49105858423、P3A CI49107120772、P3B CI49116198674、P4A CI49117388155、P4B CI49119530811、P4C CI49123061477、P5 CI49130012664、P6 CI49131297292 均SUCCESS；固定SHA与历史失败/修复证据留原台账及Git。26来源/10G/22B/40D/12N组级对账，非穷尽组合实证。
- 退役旧混合提交、导航动作消费/页面定义/路径/返回适配、childOf及多余ComponentReturn许可；保留物理回执/排空、独立fresh、原有限等待、逐级结果、普通跨根交接及附近两段合同。V1组合排他、V2重复共享采集join及等待参数合理性（后续专项）、V3真实注册招呼持久CAS组合竞态、旧版新增反例未实跑、原始故障包未定位、设备NOT_RUN保留，不宣称原断言全部穷尽或历史故障核销。main整合CI_PENDING。
- 用户授权正式整合；原main workflow blob `7569497222473b39052d3565e50efe7385109302` 精确恢复，生产与测试不再修改。其他专项检查点及核销索引原样保留；待main CI实际核验，不宣称正式APK设备验收完成。

## 私聊后续功能专项｜第三批最终收口（候选，CI_PENDING，设备 NOT_RUN）

- 仓库 ttiaogou/FRDM；分支 feature/private-follow-up-extraction-20261213；Main f2cdcdb3a5a39f72b78d3e00fc788b4b13a86d42，PP-DEV b61a5b7eed16bdbefa381ceb5146ae64a2ac4412，均未修改。第二批起点 0524d24bf71e11edccf7039060d24f733354a6f9，CI49121300545 SUCCESS；固定生产候选 2c443c4a64ad7185d4de8b601413c12c9aff11cf。
- PP-DEV AiReplyObservationRuntime.kt:5999 起以整次回复的 finalSendConfirmationId 计数，不以Main分段消息数量计数。现有ConversationData.confirm在任务真实COMPLETED转移及绑定的private-messages访问内原子累计，保留去重/跨任务清理/持久化异常；招呼无计数。原加密Codec v11兼容读取v1–v10；旧分支数据和配置不自动迁移，Main历史未登记计数不反推。数据计数与状态候选CI49122270990、49122569225 SUCCESS。
- 原主页两行恢复阈值编辑、0禁用、图片阈值不得大于开启的拦截阈值、图片先导入；Freedom媒体仅导入应用自有副本并按内容哈希去重，清空最后资源同时关闭图片阈值，API26–28不擅自扩大权限。单张导入上限64MiB；保留原唯一选中组件语义，不擅自挑选多张图片中的任意一张。
- 公共会话父事务按私聊配置快照和实际完成计数决定两个独立子事务，图片优先；招呼工厂原样。现有统一授权、导航、回执及截图保留；新增被动PrivateReplyFollowUps数据能力并精确登记仅宿主与会话父事务可消费，原架构门禁不放宽。图片写前存储必要的原消息边界（无原文/坐标），已知未派发释放，重启只核实不重发；未知返回实际父会话后延期。拦截依据实际开关，不重复翻转。
- 新增第二批5项既有文件测试：ConversationDataTest 2项（回复计数/持久完成与排序）；HomeInputValidationTest 1项（阈值/资源）；PublicTransactionTest 1项（待办顺序）；MessageTransactionTest 1项（图片边界恢复）；原A01反例增加专属数据权限负向。无新增测试文件。第二批最终16cfb6fa734e248fb8a8bb53ce60085f829a55fc CI49123317581 SUCCESS，已核实。
- 第三批固定候选33ec66d66c8e36c851a9c138f48c9c50a8edcadf：原会话已确认时缺初始组件则真实FAILED归还；图片上传中/离线/未确认保留写前证据并UNKNOWN归还，局部延期由原业务处理，不扩大到全局。未派发预约释放丢失确认幂等，确定未发送重新进入相册时刷新基线；仍无归属的页面不盲目退出。旧图补做成功不替代新访问的文字回复，继续原消息任务去重；已到拦截阈值但未核销禁止新回复。若已有待发图片后用户将图片关闭而拦截仍启用，两者顺序不擅自跳过，保留待办，配置变更的最终处置需用户确认。
- 第三批回放：PublicTransactionTest新增 interceptionFiveActionsReturnAndAlreadyOnNeverToggles、imageFiveActionsReserveBeforeSendAndReturnOnlyProvenResult；使用原PublicRuntimeImpl、原gestureGuard、实际Navigation与父权归还，模拟Android页面及物理回执，不是设备。五动作/已开不翻转/缺入口局部失败；图片写前预约、实际新增图、重启只读确认、离线和未知禁止重发。原ConversationDataTest增加释放写入成功但回执丢失反例，原顺序测试增加单功能及不同阈值反例。完整测试结果以最新CI为准。

### PP-DEV 历史保护定向对账（未最终核销）

源固定 b61a5b7eed16bdbefa381ceb5146ae64a2ac4412。Git树1126项且未截断；直接相关源包括 MomoPrivateFollowUpRecoveryTest.kt（2494行，混装文字输入/其他页面/两功能）、BusinessContactLedgerProtectionTest.kt（11项）、AiReplyObservationRuntimeProtectionTest.kt:4292–4350（10项相关组合场景）；另有ReplyLedgerPersistenceTest、PrivateMessagesGoldenClosureTest等共享保护。以下只列已核对的具体契约和对应Main断言/剩余缺口，不按文件体量冒充全量逐断言等效。

| 原保护契约 | Main候选证据及剩余缺口 |
|---|---|
| ContactMessageLedgerTest.countsOnlyDistinctConfirmedSendEventsPerContact；confirmedCountsAndPendingActionSurviveLedgerRecreation | ConversationDataTest.privateReplyCountIsAtomicDeduplicatedAndIndependentOfGreetingsAndExpiry：整次完成、重复确认、跨重启/清理、招呼隔离、不同联系人；未完全覆盖永久历史收据跨新任务碰撞 |
| thresholdPausesContactAndCleanupWaitsForConfirmedInterception；contactCannotAccumulateMoreSendsAfterThresholdUntilInterception；interceptionConfirmationIsPersistedInsteadOfDeletingTheContactRecord | ConversationTransaction直接父事务守门及实际返回；privateFollowUpCompletionRequiresExactImageAttemptAndPreservesOrderAcrossRestart保留完成/待办，不删除计数；完整主业务回放仍缺 |
| zeroThresholdsDisableActionsAndImageThresholdIsReportedOnce；imageOnlyThresholdNeverEnablesInterceptionWhenDefaultIsDisabled；differentEnabledThresholdsTriggerIndependentlyAtTheirOwnCounts；zeroImageThresholdDoesNotCreateAnImageConfirmation | privateFollowUpOrderUsesOnlyPendingEnabledChildren、配置校验、数据完成不可重复触发；阈值配置变化期间待办策略及端到端计数到授权仍未验 |
| equalThresholdRequiresConfirmedImageBeforeInterceptionAcrossRestart | privateFollowUpCompletionRequiresExactImageAttemptAndPreservesOrderAcrossRestart、privateFollowUpOrderUsesOnlyPendingEnabledChildren；不以分段消息或手势回执核销 |
| blankInputsAreRejectedAndRunResetClearsAllContacts | ConversationScope/真实ID、原加密存储非法证据拒绝；旧测试显式clearAll并非运行重启；本次未迁移清除全部联系人的功能，无用户授权不能删除历史，差异待裁决 |
| MomoPrivateFollowUpRecoveryTest：capturedSettingsStatusIsExact、alreadyEnabledSettingsSkipsPopupAndToggle、positiveSwitchAndReturnNeverToggleAgain、missingSettingsStatusOpensControlButNeverEnablesWithoutPopupProof | InterceptionPage精确状态与局部控件、interceptionUsesOnlyOwnedSwitchAndLiveDismissRegion、interceptionFiveActionsReturnAndAlreadyOnNeverToggles；部分/延迟/错页及取消逐场景未齐 |
| MomoPrivateFollowUpRecoveryTest：imageAppendProofAcceptsNoticeAndConcurrentMessagesWithoutRequiringListTail、imageAppendProofRejectsHistoricalAmbiguousAndIncompleteCandidates、newOutgoingImageMustBeNewTailOfOriginalChat、capturedNodeStatesDistinguishSuccessFailureAndSending、orangeUnreadAndGreenReadAreSuccessOnlyWithNonClickableStatus | MessageTransactionTest.imageAppendProofRequiresNewExactOutgoingAndLocalStatus、imageAttemptCheckpointRetainsOnlyBoundaryAcrossRestart、MessageParserTest.imageStatusColorsRequirePositiveConsistentEvidence及新增真实运行层回放；通知行/并发消息/上传状态与重发弹窗完整反例待补 |
| MomoPrivateFollowUpRecoveryTest：唯一相册入口、选择、目录标签、选中数量与真实新窗口，ambiguousSendDoesNotReopenAlbumEvenAfterTimeout、provenUnsubmittedSendReturnsToVerifiedSelectionInsteadOfWaitingForAnImpossibleReceipt | freedomAlbumRequiresSingleSelectionAndDoesNotRequireComposer、imageFiveActionsReserveBeforeSendAndReturnOnlyProvenResult、写前预约及未派发归还；旧多窗口异常恢复、迟到回执、确认重发实际回放仍欠 |
| 旧READY、旧租约/命令前缀、旧混合事务checkpoint/backoff测试 | Main使用现有RuntimeAuthorizationTest、Navigation与ActionStep合同，不移植旧调度或READY；需逐断言核对安全等效，不能仅以原机制退役认定原保护无效 |
| AiReplyObservationRuntimeProtectionTest:4292–4350组合场景（同阈值顺序、图片未知不拦截、各独立阈值、错误返回、持久化失败、安静等待/重检） | 当前数据与单独两个实际子事务回放，未完成实际ConversationTransaction+私聊主业务整链回放；不得宣称组合等效 |

- 容量反证：原65536去重收据上限在每次确认的同一全局快照persist中判断，累计到上限会阻断后续私聊文字确认，永久散列原始编码至少65536×66=4325376字节（约4.125MiB，未含scope及其他会话数据），且与现有8MiB总预算竞争，存在影响其他会话的风险。不能以CI通过冒充长期安全；禁止静默清空或重置用户计数。后续应裁决利用既有唯一回复收据状态转移实现压缩/保留期限与等效去重的方案；本批未改容量或保留策略。
- 后续仍需完整历史断言映射、实际父子主业务链及退役删除模拟（源码移除与编译/回归/APK）、真实相册/图片发送/拦截/网络恢复真机验证。未取得设备证据及完整CI不得核销，临时工作流不得带入Main。


### 第三批最终收口追加｜2026-12-13

- 起点 f80526279e2cbb7770743f779d3c00b13a8c69a2，CI49124878566 SUCCESS；最新生产候选 65596ff46f2e804f9d3a062776049c8a0026cb38，CI49126960034 PENDING。Main/PP-DEV固定基线不动；规范与模块目录、runtime/gesture/accessibility/business/input/ai/ocr/observation原Blob保持不变。
- 正向：完整文字回复的唯一原子完成转移累计→会话父事务消费配置、阈值/待办→逐个授权独立图片/拦截→原导航与动作回执→独立结果与实际返回→父事务持久核销→原私聊列表消费；同阈值未知图片不得开启拦截。反向：专属工厂仅由私聊注册消费，招呼继续原工厂；无独立租约、调度、截图入口、全局恢复状态、子事务互调；截图由原message边界消费，数据只有conversation所有者。交叉：旧专属READY/手势许可/兼容层不迁移；现有真实作用域、当前目标、结果和返回合同保留，历史纯实现测试不直接搬入。
- 容量根因已修：74f0afa74cb63ed524559c55d3d6623410b3fb5a，CI49126719624 SUCCESS。正常及恢复两处MessageTransaction.confirm均使用原ticket.dispatchId作receiptId；ConversationData.ticketSegment核对原claim/dispatch/hash/baseline，confirm仅在实际SEND_UNKNOWN转COMPLETED时原子累计；同一确认重复调用不再次转移，过期旧ticket无任务则NOT_FOUND。退役候选永久receiptHashes索引及65536条运行上限，按联系人定长Int累计，达到配置可表达最大值饱和。Codec v12读取v1–v11，v10/11遗留散列读时验证并保留确切数量、待办/完成及图片未决检查点。新增测试覆盖旧格式、固定编码大小、65536后继续确认、重复收据、过期旧票据拒绝。原8192联系记录及8MiB总存储预算仍有效；不宣称任意伪造新任务/跨过期窗口重用任意receiptId的永久去重合同，生产事实唯一性由原票据转移承担，旧独立ledger API的该类输入不再有生产入口。
- 历史直接图片节点缺口：PP-DEV MomoPrivateFollowUpRecoveryTest.MediaProofFixture和MomoImageSendEvidenceInspector.newImage接受content下直接ImageView；Main MomoMessages原来必须中间container。仅在现有通用解析器纳入已验证直接image_content形态，保持其他媒体及文本规则；图片结果补回原直接自方头像和状态图标在原列表/根内的必要证据。原MessageTransactionTest.imageAppendProofRequiresNewExactOutgoingAndLocalStatus补直接布局、通知行、并发对方图片、进度/未知/冲突、索引重复、历史边界变化、count-only断言；新增imageRetryDialogRequiresExactOwnedControlsAndNoConflictingOverlay覆盖精确文案、唯一按钮、额外遮挡、动作证据及部分树反例。该候选CI_PENDING，不提前宣称通过。
- 测试登记全量集合对比：Main 652具名Gradle测试，候选665；原登记减少0，新增13，均在既有测试文件；无skip新增、无删除原用例。此为登记对账，不等于全部旧PP-DEV逐断言等效。新增真实运行层独立五动作回放、图片优先/独立阈值、存储恢复、旧直接布局和弹窗保护；旧混装输入/广告等非本专项保护保留Main自身原测试，不能以旧文件数量直接比较。
- 联合物理删除反证：独立分支 audit/private-follow-up-removal-20261213，提交 a41b9c18876675e34509b0fe3b5773615f52a7c7，tree 062b93874b6ed25dee3b5382cfcee0c5a071c985，CI49126764445 SUCCESS（架构、动作/业务回归、双APK、发布通过；CodeQL原配置跳过）。候选删除5个新生产文件：ImagePoolMediaStore.kt、PrivateReplyConfiguration.kt、InterceptionTransaction.kt、ImageSendEvidence.kt、ImageSendTransaction.kt，恢复其余22个原文件（含测试/台账及后来直接图片结构增补）；最终65596ff4逆向构造树与已验证删除tree完全同一，262个Blob逐个对比差异0；相对Main全部262个Blob只有.github/workflows/android-build.yml临时触发差异，生产/测试无残留。不得合入或安装删除模拟APK。本证明联合源码可退出，不证明v12运行数据可以直接降级到旧Main。
- 独立退出映射（静态、未分别编译）：拦截单独退出：删除transactions/conversation/InterceptionTransaction.kt，清除ConversationEntry.FollowUps.interceptionThreshold、PrivateFollowUpAction.INTERCEPTION/分派/拦截阻断及顺序、app配置和UI拦截字段、PrivateReplyFollowUps拦截待办及状态/核销和测试的专属分支；保留图片及共享回复累计。图片单独退出：删除ImageSendTransaction.kt、ImageSendEvidence.kt、ImagePoolMediaStore.kt；清除会话父事务IMAGE/图片阈值和预约消费、app图片资源配置/导入清理及接线、message专属imageStatus裁决/历史direct结构增量须按其他调用者证据决定是否保留；清除conversation专属imageAttempt/待办/完成及测试；保留拦截及共同计数。运行数据退役需兼容读取已部署Codec及真实资源处理，不能机械还原旧格式。
- 保留未决：两个功能分别物理删除并独立编译尚未执行；PP-DEV组合闭环、延迟/错误返回、迟到回执及失败重发全场景逐断言等效仍有欠项；禁用已有待办图片后拦截如何处理及多个导入资源但唯一选择控件的真实行为需确认，不擅自改业务策略。真机NOT_RUN；不核销、不合入main。临时workflow必须排除。

## OCR 原生故障专项｜单元四（原候选 CI_SUCCESS；整合 CI_PENDING；设备 NOT_RUN）

- 最终整合：原候选 19673a24c37d1dcce19cd0163d79be3cc3333560 的CI49093103113 SUCCESS，架构52项通过、全模块Gradle执行成功、双APK及交付job成功，CodeQL原配置跳过。最新main 46e0bb58862d08626c8132b61fd0767ed8feb5f0 自共同基线仅更新AGENTS.md及00分片，两文件与专项22文件无交集；完整重读新版AGENTS及适用分片。保留main两份规范原Blob与专项全部7个提交，整合候选重新CI。B07原42项保留、新增9项均登记；RuntimeAuthorizationTest原40项保留，两个夹具仅同步时序；A01原禁止终止测试按已批准方案B迁移，原禁止反例保留并增加受限退出反例。设备NOT_RUN，首次故障触发未确认，MAIN-OCR-01不核销；不合入main。

- 仓库ttiaogou/FRDM；main仍为424b2d6745a229d4807272cd25b5201e03748ec9；四单元施工基线cd86f9fd129af25d8110384d61f3ba7982d8256f。单元三CI49090439410 SUCCESS，前序各单元CI均通过，CodeQL原配置跳过。正式候选原领先6提交、无分叉；临时验证工作流不进入正式树。完整重读AGENTS及00/01/11/12/13/14/15分片，职责表1–4。
- 正反交叉复核：固定20个原SDK源中的6项本地适配、14项生成，当前树无重叠路径；宿主OcrManager/OcrPluginHost/OcrRuntimeFacts、IPC及Manifest无专项变更；原物理槽、真实Binder死亡、有限重连、签名/代次核验、旧请求不重放继续有效。退出与安全退役只由故障身份CAS裁决，未增加线程或第二恢复体系。
- 发现并修正两类组合缺陷：1. 旧故障在退出资格文件原子创建与退出CAS之间安全恢复时，未实际取得退出权却占用下一次退出资格。原claimProcessExit仅在本次预留成功且CAS失败时调用归还，Service原预算锁内删除本次文件；失败保守保留并报告。新增B07回归及A01反例，原进程次数上限、唯一自身PID及10秒延迟不变。2. 冷加载Session创建在成功日志之前返回但所有权在日志之后登记；若阶段诊断异常，Session逃离原清理路径。两个Session在原createSession调用内直接登记，Holder创建先存缓存再报告，关闭失败权威状态先于日志；关闭阶段诊断不覆盖实际资源结果。未改模型/识别算法/超时参数或业务。
- 独立JVM：旧Guard真实文件反例失败，新Guard（blob c46c7a0eb10eaacbb33a2c45aee4ee6aeabb9349）13/13通过，deadline原blob保持；真实loadModels与release方法提取经长度/hash31匹配，模拟ONNX资源及日志失败，旧2/5、新5/5通过；Holder改动为静态核查、待全工程CI，并非真机。新增1项原测试登记；旧退出保护未削弱。完整CI_PENDING。
- 真机尚无ADB/连接设备，须验证正常输出等效、真实软超时/硬超时及晚退役、持久卡死退出前后PID、真实Binder死亡/代理代次/旧IPC退出、下一次新识别、二次故障止损及成功后预算恢复、用户停止、文件/调度异常和长期压力；采集首次故障前后日志（非阻塞请求管道可能丢弃/关闭，晚期退出须另用logcat核对），不以连接成功代替识别恢复。10秒为候选默认值未做设备优化；MAIN-OCR-01仍开放，main未改。

## 既有专项｜PLG-F06 工程验收与临时配置清理（固定候选已进入main；设备及发行欠证）

- PLG-F06：固定完整生产树 860c6646ba6b8a114be2b4e1dbf59ba80339c07d，CI49078369421 SUCCESS（五必需job通过，CodeQL skipped）；实际Gradle报告29 suites/694 tests/0失败/0错误/0跳过，Python实际52项通过；主/插件APK实际ZIP、37个DEX的类定义及定向退役方法反查、两APK哈希、三个模型文件哈希/最小大小与内置目录、实际许可证打包核验通过。主APK无插件/Paddle/ONNX/OpenCV类、native库或模型，插件无宿主/业务/观测类；共享API各24类保留。配置开发签名同一SHA256，stable_signing=CONFIGURED；实际候选目录apkUrl为空，不可在线安装。仅清除临时候选push分支触发、保留main与workflow_dispatch及正式schema/URL校验；本次无生产/测试/Gradle/规范变更，原候选清理后CI曾待手动触发；原固定main 362ebfcf已包含860c6646（领先98/落后0），正式CI49189575181 SUCCESS。清理提交自身CI与最终树逐项对账未在本次重做，真机与正式发行证据NOT_RUN/PENDING，MAIN-OCR-01不核销。
- 历史候选基线 Main 25f3abcf775ea1cc28f3a19dd287ee74f1b34eec，候选固定生产树曾领先25、落后0；保留原清理仅工作流单行及治理文档更新的核验要求，以及原清理提交需手动workflow_dispatch核实最终HEAD的独立验证条件；不得以当前main CI替代清理提交自身CI。当前工程合入状态见上。测试登记及实际执行证据、8项测试迁移映射、双APK及模型实际反证见原专项 [EXECUTION-CHECKPOINT.md](../tasks/active/plugin-management/EXECUTION-CHECKPOINT.md) PLG-F06 节。真实设备、发行条件及CodeQL限制继续独立登记。

## 既有专项｜PLG-F05-D2～D4 统一治理闭环（固定860c6646，CI49078369421 SUCCESS）

- 仓库 ttiaogou/FRDM；候选 codex/plg-main-20261212；固定基线 bd4b2f5b7577b8926da14a04d11381892d2b00a2，D1 CI49076960412 SUCCESS（架构、全登记回归、双APK构建及校验上传成功，CodeQL skipped）；Main 25f3abcf775ea1cc28f3a19dd287ee74f1b34eec 不动。
- PLG-F05-D2～D4：同一施工单位完成剩余必要性裁决及定向反查；固定候选 bd4b2f5b 的196个受版本控制源码/测试/工程文件读取0失败，固定生成SDK20源文件均读回；旧多插件扫描/版本选择/空闲解绑/请求重放/混合诊断状态/旧主版本门禁/创建次数释放门禁未见生产残留，负向测试、实际v1合同保留。人工核验合成只读预览依据原需求保留，不宣称真实样本已实现。退役宿主两个仅测试使用的超时包装、无实例的冷加载异常类、测试专属deadline后置注入、重复固定服务查询、独立APK内未消费的SDK通用create/recognize/字节数组入口及默认资源/asset回退、无消费者冷加载getter、OpenCV恒true返回。实际文件由原model manager传入，真实deadline、原生清理、真实推理算法不变。修复选择图预览构造Throwable及Handler拒绝投递后的Bitmap释放、BUSY/退休Binder拒绝时附带诊断FD关闭。原A08文件新增1项实际文件字典回归，原超时及硬guard测试直接使用真实分类/构造，既有架构门禁增加反例；无新文件/模块/状态机/线程/恢复策略，CI_PENDING，真机NOT_RUN。
- 九项自检：根因/职责/前置/依赖/副作用/复用/预留/防御性源级核对；完整闭环工程CI_PENDING、真实平台NOT_RUN，生成源定向查阅不等同本地生成或DEX核验。F06复核最终完整树、双APK、测试登记及所有已知限制；不提前核销，不合入Main。
- 原专项 [EXECUTION-CHECKPOINT.md](../tasks/active/plugin-management/EXECUTION-CHECKPOINT.md) 记录完整裁决、保留项及验证边界。

## 既有专项｜PLG-F05-D1 引擎释放与生命周期交错治理（候选，CI_PENDING）

- 仓库 ttiaogou/FRDM；候选 codex/plg-main-20261212；固定基线 811605e6883bfce28aa675a56ad8d687ad9cca58，F05-C CI49075552393 SUCCESS；Main 25f3abcf775ea1cc28f3a19dd287ee74f1b34eec 未修改。
- PLG-F05-D1：修复解绑/销毁发生在首次引擎创建期间因 creationCount 变化跳过释放，以及图片解码跨退休代次后重新加载引擎；原生命周期令牌改为绑定事实的不可复用身份，解码前捕获、engineLock 内取得模型/引擎前复核；生命周期释放仅按自身当前退休令牌及原安全隔离事实裁决。原物理请求槽和引擎锁移至插件进程唯一实例，避免服务重建与共享模型目录/原生调用交错；各服务仍只释放自己的 holder。保留实际推理退出/Bitmap 清理前占用、原 watchdog、失败隔离、签名及 IPC 合同；未新增恢复任务或重试。原 A08 文件新增2项生命周期身份回归，原架构检测新增反例；CI_PENDING，真机 NOT_RUN。
- 验证：授权接口固定源码和差异审查；未在本地执行完整 Gradle/Python 或 Android 真机。真实解绑冷加载、解码跨代次、销毁重建、原生释放失败及长时间阻塞待设备验证。F05-D2/D3/D4、F06及正式发行证据待验；不核销，不合入 Main。
- 详见原专项 [EXECUTION-CHECKPOINT.md](../tasks/active/plugin-management/EXECUTION-CHECKPOINT.md) 的 PLG-F05-D1 记录。

## 既有专项｜PLG-F05-C 有限握手时间边界及旧注册等待收敛（候选，CI_PENDING）

- 仓库 ttiaogou/FRDM；只操作 codex/plg-main-20261212；本轮基线 `0000ef9908201249739edff5aa81857c7b9d4743`，Main `25f3abcf775ea1cc28f3a19dd287ee74f1b34eec` 未修改。F05-B 固定候选 0000ef9908201249739edff5aa81857c7b9d4743，CI49073467846 completed/SUCCESS：架构、全模块回归、双 APK 构建及校验上传五 job 成功；CodeQL skipped，真实 Android 安装/网络/设备 NOT_RUN。
- 已读 AGENTS.md、00/01/11/12/13/14/15 分片、职责总表/总图/权威状态、持续治理及业务回归保护规范。PLG-F05-C 候选（F05-01/02）：原 bindPlugin 与自动重连 verifyCurrentProxy 都在编排线程同步 getInfo，前后期限判断无法退出未返回的 IPC。现 OCR Host 复用已有 OcrOperationGate/awaitOcrOperation 物理槽与有界等待合同，单独一个握手槽实例（不能嵌套获取已被识别持有的原槽），两条握手使用同一槽、同一绝对期限和真实调用租约；只在物理工作实际退出后释放租约及槽，不 cancel Future、不伪造 Binder 退出、不强行解绑、不启动重叠握手。逻辑超时拒绝迟到结果并进入既有失败退休和终态，后续请求只有在真实握手退出后可取得新握手槽；平台同步 IPC 永不返回时该槽保持 BUSY，不能承诺强制恢复。识别原物理占用及已核验代理门禁不变，握手租约只允许受信当前未核验代理读取 PluginInfo，共用原注册 lease 计数及释放。普通请求发现未核验代理改由唯一恢复 owner 接纳，不再直接核验；已知安装代次变化在旧注册等待之前判定并跳过，通过原 bindAndPublishPlugin 重新核验；永久安装/权限/协议条件直接结束当前操作，不再盲目重绑。复用原2次绑定尝试、8秒连接等待、400毫秒重试间隔及60秒绝对预算；发布前再次检查当前操作及期限。无新模块、协调器、定时器、恢复重试策略或状态机；新增物理握手工作线程由既有 launchOwned 创建，最大单在途。B07 新增2项真实 JVM 槽/租约回归，既有架构检测/反例原位增强，设备 NOT_RUN。
- 本轮修改 OcrPluginHost、OcrManager 两个生产文件；B07 原文件新增2项及登记；既有架构正反例增强。新增为实际握手逻辑等待与物理租约分离所需，不改变业务、插件 AIDL、识别算法、工作流或规范。仅授权接口静态核查，未本地运行 Gradle/完整 Python；候选 CI 待回读。
- 待验证：真实远端 Binder getInfo 卡住、死亡、迟到回复及恢复后再次识别；Android PackageManager、bindService、unbindService 等系统调用也可能异常阻塞，本次只解决 PluginInfo 同步握手，不把它们承诺为绝对有界；握手超时时下一次连接尝试仍可能在握手准入前短暂创建并释放注册，不会启动第二个物理握手。F05-B 的 Android 安装取消、重建、网络及文件删除异常设备证据仍未结；F05-D（F05-07）引擎释放交错、全仓反向残留与九项最终复审；正式发行签名/授权资产及 MPL 对应源可获取性未结；F06 待验。最终只移除候选临时分支触发配置，保留有效发行目录/URL 验证改动。
- 详见原专项 [EXECUTION-CHECKPOINT.md](../tasks/active/plugin-management/EXECUTION-CHECKPOINT.md) 的 PLG-F05-C 节；MAIN-OCR-01、职责归属表、测试登记及检查点同步，不提前核销，不合入 Main。

## 既有专项证据｜三专项统一整合（原记录，CI_PENDING）

- 基线 main `f2f5fd2b9c9d1aeed56161960cfb308e4df9ca9a`，三专项固定源：横向翻页/观测 `5f757af06bcdad87cbdde8de2fdc07ec937b1219`（CI49018103572 SUCCESS）；公共截图 `f7c71f983eeb7cb20e3a5b0376aba32c0fba13d0`（CI49017199211 SUCCESS）；运行层测试时序 `f5335df7d6e10e5b863bf38371a86cb6397fd130`（CI49018132679 SUCCESS，独立修复只完成一次完整CI，稳定性尚需多轮验证）。main原同SHA CI49011204317成功、49014208190失败、49018391434再次成功；不抵消历史失败。
- 本次以截图完整候选树为底，纳入横向/观测7个独立正式生产或测试文件原blob；三项横向/观测登记按原顺序并入截图登记，保留其5项新增用例及1项迁移名称；运行层原失败用例按独立修复完整替换，截图新增用例原样保留；审计台账ACC-01/RUN-AUDIT-01及横向/观测既有稳定编号原位累计，检查点两份独立来源均保留。工作流使用main原blob c7625d79f42f3e6a6cdf75d381efb5069450bb27，排除横向分支临时触发配置；无规范或架构检测器变更。
- 横向图页安全区域95%～98%，独立绝对最小值与实际端点范围保护不变；观测仅移除可从根reason/原端点推导的重复字段，保留独立原因与真实生成端点。截图正常资源BUSY不触发现场重复取证，实际失败仍记录；ACTION_RESULT独立事实不受截图PAGE_ISSUE分类影响。运行层交接测试只修夹具，无生产调度改动。未增加新生产逻辑或补偿机制。
- 独立通过不等于组合验收：整合HEAD需完整架构、登记回归、APK构建与发布检查，并复核测试间歇失败稳定性；真机横向翻页/截图吞吐及旧平台物理完成未知风险未获设备证据，NOT_RUN；未核销、未合入main。若main变动，重新整合并验证。


> P1 D1/D2 独立专项候选（基线 `f2f5fd2b9c9d1aeed56161960cfb308e4df9ca9a`）：原唯一截图派发点统一物理占用及334ms完成后间隔，保留原2秒调用方期限、独立用途/节点槽和资源清理；新增A04两项回归。首版4ed3468e CI49013865247 SUCCESS；续候选：原位补齐派发前撤权释放，D4退役DynamicText已报告拒绝的重复异常，保留独立异常及原执行语义，运行层正常物理准入拒绝不触发取证，实际平台错误保留ANOMALY；原B03测试迁移及A03/A04新增回归已登记；续提交7fd63438 CI49015490659 SUCCESS（CodeQL既有跳过）。本轮候选：首次实际超时、回调/派发异常保留ANOMALY，后续同一未知完成状态的BUSY如实记录但不再作为新故障触发现场取证；原A03用例增强覆盖一次超时、两次未知完成拒绝及独立Code3，未删原断言。AOSP显示屏/窗口入口按派发时间限频，不提供公开取消或确认排空；无回调时严格单在途与自动恢复不能同时证明，禁止以计时或重连假造完成；D2永久无回调恢复仍BLOCKED，另有同步平台派发本身阻塞不受原Future等待2秒约束，未修改该既有边界。设备NOT_RUN，生产候选1e5310897719ad5783653229dc3b64e321563405的CI49016211693 completed/SUCCESS；不得核销或合入main。
>
> P1固定候选正反向复核（1e531089）：对比基线3个提交12个改动路径，无新文件、规范及工作流变更。业务CaptureRuntime→service.captureWindow→QueryAdmission→WindowQuery→captureScreenshot；故障readFaultScreenshot（含应用两处接线）→同一service/WindowQuery→同一截图入口；API30–33与34+唯一平台派发、用途特有查询槽、故障节点独立槽保留。原有verify.py平台旁路门禁和对应测试仍在；DynamicText返回Rejected只消费，独立异常及Partial保留，MessageVisualOcr返回批次失败仍消费原结果；runtime原PAGE_ISSUE保留阶段/码/原页面，三种资源BUSY为NORMAL，Observation原ANOMALY现场入口不再被这些状态触发。A04三项新增、A03一项新增并增强、B03原两项调整已登记；未执行全仓逐文件反证或真机回调/硬件缓冲故障注入，不宣称全面闭合。D2永久占用为当前候选已知交付阻塞：若仍坚持未知物理请求不得重叠，无法用公开API保证自动恢复；可选策略是将约束改为有界本地请求生命周期+平台派发互斥/限频，原Future超时后仅允许新真实请求按正常准入，明确不宣称旧平台物理完成，旧回调不得释放新所有者/晚图须关闭；该策略改变原严格单在途契约；用户随后已批准，按下述施工记录执行。无真实证据证明所有设备334ms足够或永久无回调发生率；原正常多区域截图可能遭新BUSY，须验证吞吐与业务识别保护。

> P1 D2最终施工（用户明确批准有界本地请求生命周期替代永久占用）：基线 f902059ce2a679fb593a6564f39d96aaaddcdfe0。原ScreenshotAdmission保留进程级唯一状态；实际派发返回且本地终态（真实回调或调用者超时/中断/调用异常）才释放，原2秒等待及334ms释放后冷却保留；撤权未派发直接释放；取消Future及原资源清理后释放，晚到成功回调关闭旧图，不影响新所有者。退役abandoned/abandonWait、永久等待回调条件、PLATFORM_COMPLETION_UNKNOWN及运行层对应消费；原A04永久拒绝用例按授权迁移为超时后允许新请求且迟到旧回调隔离，新增同步派发未返回禁止释放断言，原正常回调/间隔/撤权断言保留，A03按剩余两种BUSY及真实超时/Code3继续验证。没有新增模块、队列、重试或恢复机制。软件永久占用缺陷已按批准合同施工，CI_PENDING；平台物理完成未知仍不可证明，可能与下一次合法派发重叠，平台限频真实效果、正常多区域截图吞吐及晚图资源真机验证NOT_RUN；同步派发阻塞未返回不受原Future期限约束，仍有阻塞风险，按实际证据登记，不提前核销或合入main。

> 独立 Main CI 间歇失败复审（基线 f2f5fd2b9c9d1aeed56161960cfb308e4df9ca9a，分支 fix/runtime-handoff-ci-race-20261212）：49011204317成功；同SHA 49014208190失败，job150760366635原日志及artifact16633798186的JUnit XML确认 RuntimeAuthorizationTest.childResultConsumptionRetainsObservationDemandAndDefersNewDriverUntilParentResumes 耗时0.38s、L1153 expected1/actual2；截图分支CI49013865247/49015490659通过不证明故障消失。原测试在首轮真实driver结束后异步创建交接线程，未同步交接预约前窗口；authorizeChild原有即时唤醒允许预约前下一轮合法执行。修复候选只调整原A03测试夹具：driverReady/finishDriver锁存器确保真实driver持槽至returning预约；在父callback入口前验证未进入、completion未完成、调用次数1；释放真实driver后原双无权、文本需求、事件独立读取、调用/启动次数1、父消费结果、原根恢复及唯一准入全部保留；增加首轮真实结束事实和未完成保护，FutureTask传播返回线程异常，finally释放两锁存器。生产代码、测试台账名称、断言预期、规范、工作流不变。旧失败不含实际第二轮时间线，测试竞态为已发现可证静态缺口，不宣称排除生产竞态；候选CI_PENDING，未本地运行，须多次同SHA完整/专项回归，若仍失败继续定位生产调度，不降低断言。未合入main，不带入截图专项。

## 当前专项｜五专项最终整合（整合CI通过，已授权合入main）

- 五专项正式整合753f0165 CI49010348712 completed/SUCCESS：架构、全登记回归、双APK构建及发布检查通过，CodeQL按原配置skipped。67路径P25/M41/R1及70来源测试映射已闭合，F05-A/B、F03/F04/T14软件整合子项核销；用户2026-12-12授权合入main，明确不得带入临时配置工作流。恢复原main工作流144cb8d5同一blob（仅去除整合分支触发）；生产、正式测试、登记、架构检测器、退役工具及规范与已验收753f0165完全一致。main CI_PENDING；真机及高压等原独立未结事项保留，证据归档分支不合入。

- 固定生产/测试基线6508abcb9beec1d960e9ece8d673b06af99b207e，CI49007324698 SUCCESS；真实XML artifact16631480343逐项核实671无失败/跳过，49 Python通过（job150737856405）。F05-A/B已验证通过；先前夹具CI失败修复通过。合入前main固定144cb8d5577200317901c64f8dab72d4ac5f18d0，本次已取得合入授权。
- F03/F04/T14修正版 d0fb5208，CI49008865616全部SUCCESS：固定基线6508abcb，实际删除树78080ac902b09fb0cb9986d8b0b12d0b6afd2291，506 XML全部PASS、49 Python、实际编译边界、独立App任务图、双APK签名/Manifest/DEX正反查通过；保留插件REQUEST_PERFORMANCE及v1性能偏好/字段、原非归档回归，正式生产及671+49登记不动。原退役脚本原位替换为此通过验证版本（b4999ac9），不迁入独立验证工作流。证据artifact16631856278 SHA256 a7d7471d2239c9e8ee1e9c9db81066290c5dec728fcf560d698c95566259453d；原始输入artifact16622413114，历史patch SHA256 f071e0f0a6b5f57f215144a43a60c1523c70874c29439286951ca27d68590908，修正patch SHA256 55ee78ea65e7c79fa9cbe8ee807405d2cd0b741596a796c1825303cfa58bfa5b。T14独立归档CI49010056974 SUCCESS，固定证据提交 044550ed37b4fff60f89297ba1b55bc6e0eb8921，两份实际补丁的远端blob分别0f72c1330ae71954af62a3e16054511c854d2f1b、9c76730b04ba7882063aeaf8df9ff517618761b5，与原下载补丁字节匹配；原始/修正T14报告及正式XML保留在独立归档分支，永不合入正式树。复现原输入：git fetch origin audit/obs-t14-evidence-20261212；git show 044550ed37b4fff60f89297ba1b55bc6e0eb8921:docs/tasks/active/observation-system/evidence-20261212/historical/t14-evidence/actual-complete-retirement.patch > /tmp/t14-original.patch；原verify-retirement.py --patch /tmp/t14-original.patch --worktree <独立路径> --evidence <独立路径>。
- 五源各自祖先：b17d4a59/f98ed758→375b07c8；38623eaa/ffafea53→42a6b3c7；f66b4702→4c35d88d。依各源与祖先登记差集得到32/5/29/1/3，70来源行、68同名、2迁移；69原Gradle映射及两补充迁移Gradle用例均按真实XML名称唯一PASS，1 Python逐名ok。结合固定eff042d6逐路径语义审计、此次源/目标方法及相关断言对照、F05实修，不以同名/通过代替保护；下表为来源→落点→保护→既有实际执行证据，最终整合提交753f0165正常CI49010348712已SUCCESS。正式测试登记不新增、不删除。
- 67路径旧矩阵为修复前证据，当前5个D及1个V已按F05、T14及职责细表同步纠正；最终裁决25 P、41 M（含已修复且整合CI通过）、1 R、0新增未裁决路径。全量设备及高压CAS/堆压力等原独立缺口仍NOT_RUN，不扩大核销或发布授权。

| # | 来源 | 原测试 | 正式落点 | 保护等效性 | CI49007324698 |
|---|---|---|---|---|---|
| 1 | b17d4a59 | `observation/test/ObservationTest.kt#sourceScenePolicyPreservesOriginalScopeAndExactContext` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 2 | b17d4a59 | `observation/test/ObservationTest.kt#priorSnapshotSelectionPreservesExactMaskAndSeparateHistoricalEvidence` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 3 | b17d4a59 | `observation/test/ObservationTest.kt#allHostFactProjectionsShareDeferredValidationWithoutChangingGeneralSubmission` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 4 | b17d4a59 | `observation/test/ObservationTest.kt#runtimeHandoffRetainsOriginalCapacityAndWaitLifecycleDuringValidation` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 5 | b17d4a59 | `observation/test/ObservationTest.kt#runtimeHandoffPreservesIndependentSceneAfterDeferredTriggerRejection` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 6 | b17d4a59 | `observation/test/ObservationTest.kt#runtimeHandoffRejectsUnvalidatedNodeBeforeEncoding` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 7 | b17d4a59 | `observation/test/ObservationTest.kt#sourceSemanticsSurvivePersistenceRestartAndUnifiedExport` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 8 | b17d4a59 | `observation/test/ObservationTest.kt#sourceInputSemanticsPreserveProgressAndExplicitFault` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 9 | b17d4a59 | `observation/test/ObservationTest.kt#sourceUiAndFloatingSemanticsPreserveActualResultsWithoutDeclaringFaults` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 10 | b17d4a59 | `observation/test/ObservationTest.kt#sourceRoundIdentityRejectsConflictingAndInvalidScopesWithoutInventingOrigin` | `observation/test/ObservationTest.kt#sourceRoundIdentityProjectionRejectsConflictingOrigins` | 归档投影+宿主真实解析：保留任务/叶/trace/幂等/代次冲突及非法scope；补充 app RuntimeObservationContractTest.producerRoundScopeOwnsParsingAndRejectsConflictingFactIdentity、FloatingWindowContractTest.producerScopeRejectsConflictingIdentityWithoutArchive，两项XML均PASS | PASS（XML） |
| 11 | b17d4a59 | `observation/test/ObservationTest.kt#sourceFieldGroupingPreservesBoundariesIdentityAndSingleFaultMetric` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 12 | b17d4a59 | `observation/test/ObservationTest.kt#sourceAiSemanticsPreserveTransportDecisionAndFaultSeparation` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 13 | b17d4a59 | `observation/test/ObservationTest.kt#sourceStorageSemanticsKeepCapacityAndTaskFailureDistinctFromConfirmedFault` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 14 | b17d4a59 | `observation/test/ObservationTest.kt#sourceMessageSemanticsKeepFrameEvidenceAndTransactionOutcomeSeparate` | 同路径同名 | source normalProgressEvidence权威替代旧原因字符串，正常帧与真实事务终态独立 | PASS（XML） |
| 15 | b17d4a59 | `observation/test/ObservationTest.kt#sourceRuntimeSemanticsPreserveDeferralUnknownAndExplicitFault` | 同路径同名 | 源nature替代旧布尔、明确正常延期/异常/确认故障；保持非故障不产生Incident | PASS（XML） |
| 16 | b17d4a59 | `observation/test/ObservationTest.kt#runtimeArchiveLabelsFollowOnlyAuthorityFacts` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 17 | b17d4a59 | `observation/test/ObservationTest.kt#runtimeSourceWaitAndCycleLabelsPreserveAuthorityAndMissingFacts` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 18 | b17d4a59 | `observation/test/ObservationTest.kt#sourceAccessibilitySemanticsPreserveActualReadAndConfigurationResults` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 19 | b17d4a59 | `observation/test/ObservationTest.kt#exactAdmissionPreservesByteLimitIncludingOneByteOver` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 20 | b17d4a59 | `observation/test/ObservationTest.kt#delayedUnknownAdmissionKeepsObservedWaitBeforeChildHandoff` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 21 | b17d4a59 | `observation/test/ObservationTest.kt#rejectedWaitEndAndStopStillRetireSourceWaitContext` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 22 | b17d4a59 | `observation/test/ObservationTest.kt#concurrentPayloadPressurePreservesBudgetReceiptsAndDetachedBytes` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 23 | b17d4a59 | `app/src/test/java/com/freedom/ui/ocr/OcrPreviewScreensContractTest.kt#ocrLifecycleAndBindingReleaseDoNotAwaitObservationValidation` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 24 | b17d4a59 | `app/src/test/java/com/freedom/RuntimeObservationContractTest.kt#runtimeStopRestartDoesNotAwaitUnrelatedAdmissionPreparation` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 25 | b17d4a59 | `app/src/test/java/com/freedom/RuntimeObservationContractTest.kt#runtimeOwnFactPreparationMustNotHoldAuthorityThroughStopAndRestart` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 26 | b17d4a59 | `app/src/test/java/com/freedom/RuntimeObservationContractTest.kt#runtimeChildReturnAndPhysicalDrainDoNotAwaitObservationValidation` | 同路径同名 | locateTarget/markAttempted迁移，原权威/物理排空断言保留，F05实际宿主导出关联增强 | PASS（XML） |
| 27 | b17d4a59 | `app/src/test/java/com/freedom/RuntimeObservationContractTest.kt#storageCommitAndReceiptDoNotAwaitObservationValidation` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 28 | b17d4a59 | `app/src/test/java/com/freedom/RuntimeObservationContractTest.kt#actualInputExecutionAndDiagnosticReadReturnWhileWriterValidationIsBlocked` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 29 | b17d4a59 | `app/src/test/java/com/freedom/RuntimeObservationContractTest.kt#actualAiGenerationAndCancellationDoNotAwaitObservationValidation` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 30 | b17d4a59 | `app/src/test/java/com/freedom/RuntimeObservationContractTest.kt#actualMessageFrameSendAndParentConsumptionDoNotAwaitObservationValidation` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 31 | b17d4a59 | `app/src/test/java/com/freedom/RuntimeObservationContractTest.kt#actualActivityReportMethodsReturnWhileObservationWriterIsBlocked` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 32 | b17d4a59 | `tools/architecture/test_module_boundaries.py#test_observation_semantic_factories_preserve_host_submission_boundary` | 同路径同名 | 原检测+变异反证保留，责任源/宿主映射迁移；架构job150737856405逐名ok | PASS（Python日志） |
| 33 | 38623eaa | `app/src/test/java/com/freedom/ui/floating/FloatingWindowContractTest.kt#presentationUsesBindingAndOnlyCurrentRunNormalEvidence` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 34 | 38623eaa | `app/src/test/java/com/freedom/ui/floating/FloatingWindowContractTest.kt#allNonNormalNaturesHoldAttentionUntilTheirOwnScopeEnds` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 35 | 38623eaa | `app/src/test/java/com/freedom/ui/floating/FloatingWindowContractTest.kt#seriesAndActionClosuresRequireExactSourceAndScope` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 36 | 38623eaa | `app/src/test/java/com/freedom/ui/floating/FloatingWindowContractTest.kt#unscopedAndOverflowAttentionAreRetainedUntilStop` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 37 | 38623eaa | `runtime/test/RuntimePageObservationTest.kt#runIntentReadDoesNotQueryPlatformOrGrantAdmission` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 38 | ffafea53 | `gesture/test/GestureStandaloneTest.kt#blockedAuthorizationAllowsCancellationAndDisposalBeforePhysicalDispatch` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 39 | ffafea53 | `gesture/test/GestureStandaloneTest.kt#displayChangeDuringAuthorizationRejectsOldPhysicalCommand` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 40 | ffafea53 | `observation/test/ObservationTest.kt#nodeMetadataCapacityKeepsActualReadReasonAndReportsAttachmentBudgetInExport` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 41 | ffafea53 | `accessibility/src/test/kotlin/com/freedom/accessibility/AccessibilityQueryTest.kt#directChildOmissionReasonsStayLocalDespiteEarlierAggregateLimit` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 42 | ffafea53 | `runtime/test/RuntimePageObservationTest.kt#unknownTruncationCannotBecomeBudgetFailureOrCurrentAuthority` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 43 | ffafea53 | `runtime/test/RuntimePageObservationTest.kt#reconciledStatusDoesNotConsumeNewPageWakeup` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 44 | ffafea53 | `runtime/test/RuntimePageObservationTest.kt#singleBusinessPassiveObservationDoesNotWaitForActiveDriver` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 45 | ffafea53 | `runtime/test/RuntimePageObservationTest.kt#stableLocalTargetOmissionDoesNotWithdrawAcceptedPageOrGrantPartialAuthority` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 46 | ffafea53 | `runtime/test/RuntimePageObservationTest.kt#partialEntranceUsesActualRequiredIdCoverageWithoutPromotingUnknown` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 47 | ffafea53 | `runtime/test/RuntimePageObservationTest.kt#partialChildPageUsesLeafProofAndRejectsUnresolvedCompetingEntrance` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 48 | ffafea53 | `runtime/test/RuntimePageObservationTest.kt#installedPartialEditorRetainsExactAuthorityAndRawCandidateCoverage` | 同路径同名 | 原断言保留，增强真实字段、raw槽和partial原因 | PASS（XML） |
| 49 | ffafea53 | `runtime/test/RuntimeAuthorizationTest.kt#firstDispatchUsesFreshTargetEvidenceInsteadOfOriginalContentRevision` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 50 | ffafea53 | `runtime/test/RuntimeAuthorizationTest.kt#reservedSendRechecksActualDraftThroughReadOnlyEditorOperation` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 51 | ffafea53 | `input/test/TextInputTest.kt#inputRefreshPreservesSourceFailureWithoutInventingTargetLoss` | 同路径同名 | 原false faultConfirmed迁NORMAL，真实读失败/不冒充目标丢失 | PASS（XML） |
| 52 | ffafea53 | `message/test/MessageParserTest.kt#fieldLimitedChatKeepsIdentitySeparateFromMessageRange` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 53 | ffafea53 | `message/test/MessageParserTest.kt#completeMessageRangeIsNotTruncatedAtFortyEightRows` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 54 | ffafea53 | `conversation/test/ConversationDataTest.kt#largeVerifiedBatchAndSendBaselinesSurviveRestartWithoutDroppingRows` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 55 | ffafea53 | `transactions/test/MessageTransactionTest.kt#composerUsesOnlyProvenFieldOmissionsAndRequiresActualSendLabel` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 56 | ffafea53 | `transactions/test/MessageTransactionTest.kt#actualMessageWorkerUsesStablePartialComposerThroughInputAndIndependentReceipt` | 同路径同名 | 原verifyOriginalDraftRecovery同参数与真实partial composer/输入/回执；新增进展性质断言 | PASS（XML） |
| 57 | ffafea53 | `transactions/test/PublicTransactionTest.kt#inboxWorkspaceIgnoresOnlyProvenExcludedBranchOmissions` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 58 | ffafea53 | `transactions/test/PublicTransactionTest.kt#navigationReadPreservesLastActualFailureWithoutPromotingPartial` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 59 | ffafea53 | `transactions/test/PublicTransactionTest.kt#pageTreePreservesOnlyProvenExcludedDescendantOmissions` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 60 | ffafea53 | `transactions/test/PublicTransactionTest.kt#navigationConsumesScopedProfileFactWithoutGrantingPartialAuthority` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 61 | ffafea53 | `transactions/test/PublicTransactionTest.kt#selectedRowGeometryDoesNotRequireUnrelatedText` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 62 | ffafea53 | `business/private-messages/test/PrivateMessagesBusinessTest.kt#partialInboxAdmissionConsumesOnlyProvenRelevantFields` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 63 | ffafea53 | `transactions/test/DynamicReadingTest.kt#personalListSeparatesFilteredIdentityFromRawGeometryCoverage` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 64 | ffafea53 | `transactions/test/DynamicReadingTest.kt#actualDynamicChildUsesCurrentPartialSourceThroughRuntime` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 65 | ffafea53 | `transactions/test/DynamicReadingTest.kt#fieldLimitedDetailConsumesOwnGeometryAndRejectsMissingRelevantEvidence` | 同路径同名 | 原断言保留，新增独立辅助槽拒绝 | PASS（XML） |
| 66 | ffafea53 | `app/src/test/java/com/freedom/RuntimeObservationContractTest.kt#hostPreservesReadFailureAndLocalNodeEvidence` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 67 | f66b4702 | `observation/test/ObservationTest.kt#completeActionEvidenceFitsCycleBudgetWithoutRelaxingOtherRecords` | `observation/test/ObservationTest.kt#scopedActionReceiptPreservesGeometryAndEndsPhysicalWaitWithinEventBudget` | 原组合payload换真实请求/回执/段/等待；容量/敏感反例、长值ms123456789、段字段、实际几何、序列化保留；eff042d6补段容量/隐私反例 | PASS（XML） |
| 68 | f98ed758 | `accessibility/src/test/kotlin/com/freedom/accessibility/AccessibilityQueryTest.kt#faultSelectionPreservesActiveTargetAndLegacyScreenshotRange` | 同路径同名 | 原活动目标/旧截图范围断言保留，新增非活动未知窗口反例 | PASS（XML） |
| 69 | f98ed758 | `accessibility/src/test/kotlin/com/freedom/accessibility/AccessibilityQueryTest.kt#faultSelectionRejectsAmbiguityUnknownRootAndIncompleteListWithoutLeakingRoots` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |
| 70 | f98ed758 | `accessibility/src/test/kotlin/com/freedom/accessibility/AccessibilityQueryTest.kt#faultSelectionReleasesIdentityOnScopeLossDeadlineAndPlatformException` | 同路径同名 | 原有效断言保留（F01/F02路径语义证据及本次源码断言反查） | PASS（XML） |

## 历史施工证据｜F05（6508abcb CI通过，原候选记录）

- F05动作诊断关联调用链原位修复候选（基线9f0342cc，CI49006659908 SUCCESS）：恢复DynamicReadingTransaction已结算且COMPLETED且无进展分支原p.id→PublicRuntime.reportPageFact可选actionId→PublicRuntimeImpl.factLocked既有脱敏→宿主及Observation归档。未改故障性质、业务结果、授权、节律、观测关联算法或状态。既有RuntimeAuthorizationTest恢复110L耗时、动作/事务/任务/代次关联及与下一动作、下一子事务隔离；DynamicReadingTest校验实际第一翻页动作而非下一动作；既有RuntimeObservationContractTest通过真实宿主投影、归档导出核对动作与事务关联及ANOMALY性质。未新增用例名称/文件，登记671+49不变；仅六个生产/测试文件及原台账本次候选修改。CI_PENDING，设备NOT_RUN，F05未核销。F03/F04及严格T14保持独立未结。
- 前次CI49004437080失败于MessageTransactionTest.kt:555将Partial强制转Success；9f0342cc仅修测试夹具当前页准备，CI49006659908已SUCCESS，无生产修改；此CI阻塞已解除。以下保留固定eff042d6的67路径裁决作为修复前证据，F05涉及路径不在本次提前改判。

## 历史审计证据及更新后的67路径矩阵（原基线eff042d6）

- 固定授权仓库 ttiaogou/FRDM、分支 integration/five-candidates-20261211；实际审计基线 `eff042d65ee8ae42a09da71703f0241f258cc293`，完整CI [49000262967](https://github.com/ttiaogou/FRDM/actions/runs/49000262967) SUCCESS；main `144cb8d5577200317901c64f8dab72d4ac5f18d0` 未变。已读 AGENTS/00及适用分片、架构职责总表/总图/权威状态、治理与回归保护规范。仅授权接口源码核查，无本地工作区/真机执行。
- 源 b17d4a59/38623eaa/ffafea53/f66b4702/f98ed758 各祖先差异47/24/59/18/7，95并集、35共享、67非同内容；六树无截断，逐路径矩阵与真实差异集合一致（67唯一、无缺项/额外项）。继承前轮源码和测试证据，再按源commit patch新增语句/断言与固定最终源码对照；文本筛选仅定位差异，结合调用/所有权/原测试进行裁决，不以统计/同名/CI单独证明行为。b17 ObservationTest缺GitHub patch，以完整祖先/源/最终测试体对照。
- 既有长耗时隐私断言修复eff042d6已经CI通过；测试登记671 Gradle/49 Python未变，源新增32/5/29/1/3的两处更名、旧RunIndicator替换已核；122 Kotlin/Java/AIDL生产文件十项旧符号反查0命中。历史Inspector、观测自行阈值、普通OCR正文二次分数、AI与数据重复语义裁决及生成阶段页面门禁按实际新合同退出；发送前身份、目标、正文/回执0.80及真实返回保护保留。
- **确认缺陷 F05-A（生产诊断关联，非翻页执行故障）**：源 [f66b4702 DynamicReadingTransaction](https://github.com/ttiaogou/FRDM/blob/f66b4702/transactions/dynamic/DynamicReadingTransaction.kt#L157) 对实际已完成但无进展的动作明确传 `actionId = p.id`；源 RuntimeTypes.kt#L325、PublicRuntimeImpl.kt#L284 接收并传递。当前 DynamicReadingTransaction.kt#L204-L206、RuntimeTypes.kt#L382、PublicRuntimeImpl.kt#L322-L341 没有该参数。当前 factLocked#L177-L233 本来即可脱敏actionId但此链默认null，FreedomApplication.submitRuntimeObservation#L439只映射原值，ObservationIncidents.sameWaitOperation#L60-L66明确要求动作匹配。真实结果：故障仍报告、P4失败归还仍有效，但丢失该次动作直接关联；不是故障次数或业务停滞根因的设备证明。源提交 dca68438 的分段整合未承接这项独立能力。F05原位恢复源可选actionId并透传原p.id、现有脱敏/归档路径；不恢复布尔nature、不猜当前动作、不新建映射/状态/采集，不改变业务执行、安全门禁或节律。
- **确认缺陷 F05-B（测试保全）**：源 [RuntimeAuthorizationTest](https://github.com/ttiaogou/FRDM/blob/f66b4702/runtime/test/RuntimeAuthorizationTest.kt#L638) 原assertEquals(110L, segmentResult.gestureSegment?.elapsedMs)以及TEST_ACTION_NO_PROGRESS的动作/事务关联测试未完整承接。当前测试#L1435-L1436仍送110L，#L1539-L1557断言原动作筛选、派发10L、初始几何、结果状态及计划时长，但未验证110L，也未调用原无进展关联。F05在现有用例原位恢复110L及正确动作/事务、不同动作不串线、真实DynamicReadingTest的p.id断言；不修改正确生产计时、不新增测试文件、无故障补偿。
- **既有 F03/F04（工具）**：正式 verify-retirement.py 两处旧OCR锚点失配，T14独立脚本有不同适配；正式插件 REQUEST_PERFORMANCE 与旧v1可选extras仍保留。第二批处理独立物理剥离和等效证明，不能从正式正常CI推断T14通过。
- 八项自检：F05-A根因是原报告合同遗漏；报告源掌握实际p.id/runtime负责身份投影/宿主与观测被动消费，局部证据不升级全局失败，不新增前置或反向依赖；闭环须真实源→runtime→archive及独立负例，复用既有factLocked/测试，不加补偿或预留。F05-B只恢复实际原合同保护；F03不触碰正常生产。此次只读审计后写治理记录，未修复代码、未声称新CI或设备通过。
- 原eff042d6历史67路径裁决：P25、M35、R1、D5、V1；下方矩阵已按本轮F05/T14及职责表修复更新为P25/M41/R1，最终整合CI49010348712已通过。为五源差异路径裁决，不宣称仓库任意运行交错、动态旁路或真实设备均已穷尽；F01/F02不再泛化为未列名的67路径待办，已确认修复及明确验证项进入后续批次。MAIN-TEST-001保留至最终整合CI；ARCH-04本轮T14独立等效工程补证已通过，其他原未结限制及设备NOT_RUN仍保留，不授权合入main。

| 固定基线差异路径 | 裁决 | 证据/处理 |
|---|---|---|
| `.github/workflows/android-build.yml` | M | 仅push分支适配，主线作业一致 |
| `accessibility/api/AccessibilityTypes.kt` | M | EVIDENCE_UNKNOWN与AMBIGUOUS_WINDOW合并，读取分权及阶段 |
| `accessibility/query/WindowQuery.kt` | M | selectFaultTarget单次窗口表、有界64、唯一目标及释放；旧activeWindow(recheck=false)退出 |
| `accessibility/service/AccessibilityDiagnostics.kt` | M | connectionChanged与可空archive分别通知 |
| `accessibility/service/FreedomAccessibilityService.kt` | M | WAIT_DEADLINE、scope/topology、真实queryStage及动作目标复核 |
| `accessibility/src/test/kotlin/com/freedom/accessibility/AccessibilityDiagnosticsTest.kt` | P | 源3新增断言保留 |
| `accessibility/src/test/kotlin/com/freedom/accessibility/AccessibilityQueryTest.kt` | P | 源37/25新增断言保留，独立窗口三回归 |
| `ai/api/AiModels.kt` | P | 新增源声明保留 |
| `ai/api/AiModelSystem.kt` | M | 独立UI/可空归档源事实，真实授权、重试、取消 |
| `ai/generation/AiHttp.kt` | M | 实际传输阶段、按消费者加工、流及连接释放 |
| `ai/test/AiModelSystemTest.kt` | P | 源10新增断言保留，网络与取消保护 |
| `app/src/main/java/com/freedom/FreedomApplication.kt` | M | 唯一归档、parseRoundScope、submitRuntimeObservation保留源字段；动作ID缺失来自上游 |
| `app/src/main/java/com/freedom/MainActivity.kt` | M | 复用进程归档所有者、原SAF/生命周期 |
| `app/src/main/java/com/freedom/ui/components/UiKit.kt` | M | ATTENTION迁至专色 |
| `app/src/main/java/com/freedom/ui/floating/FloatingWindowService.kt` | M | 源事实反馈、600ms点击对、窗口释放；旧轮询/导出退出 |
| `app/src/main/java/com/freedom/ui/theme/UiColors.kt` | P | 源声明及专色保留 |
| `app/src/main/res/values/colors.xml` | P | 源资源保留，增加专色 |
| `app/src/test/java/com/freedom/RuntimeObservationContractTest.kt` | M | 源239+33新增断言中3处为nature、locateTarget、markAttempted接口迁移 |
| `app/src/test/java/com/freedom/ui/floating/FloatingWindowContractTest.kt` | P | 源39新增断言，身份解析负例及本地异常增强 |
| `app/src/test/java/com/freedom/ui/ocr/OcrPreviewScreensContractTest.kt` | P | 源37新增断言，原14测试保留 |
| `business/nearby-browse/main/NearbyBrowseBusiness.kt` | P | 源6hunk新增语句保留，广告及真实授权 |
| `business/nearby-browse/test/NearbyPageTest.kt` | P | 源新增断言保留 |
| `business/private-messages/main/Inbox.kt` | R | 无人消费rowFailures退役，真实行/未读/已读边界保留 |
| `business/private-messages/main/PrivateMessagesBusiness.kt` | P | 源9hunk新增语句保留，遍历/历史/子结果 |
| `business/private-messages/test/PrivateMessagesBusinessTest.kt` | M | 源31+21新增断言保留，行诊断换业务状态 |
| `business/received-greetings/main/ReceivedGreetingsBusiness.kt` | P | 源7hunk新增语句保留，真实回复/归还 |
| `business/received-greetings/test/GreetingListTest.kt` | P | 源2新增断言，8000ms、actionId、结束释放 |
| `conversation/api/ConversationData.kt` | P | 源3hunk新增语句，数据事实与存储隔离 |
| `conversation/test/ConversationDataTest.kt` | P | 源3+25新增断言，方向/类型/覆盖/持久化 |
| `docs/audits/AUDIT_CHECKPOINT.md` | M | 本次原位记录矩阵、同步CI证据 |
| `docs/audits/AUDIT_REGISTER.md` | M | 原编号登记事实缺陷，保留其余限制 |
| `docs/audits/RESPONSIBILITY_MAP.md` | M | 职责细表F05和OCR/观测边界同步；正式总表/总图/状态所有权不变 |
| `docs/audits/TEST-OWNERSHIP-LEDGER.json` | P | 32/5/29/1/3新增登记、两更名、旧指示器替换；671+49及插件套件保留 |
| `docs/tasks/active/observation-system/verify-retirement.py` | M | F03/F04纠正候选通过独立CI49008865616，旧证据哈希校验、保留独立IPC及日志，待正式CI |
| `gesture/android/AndroidGestureDispatcher.kt` | M | 真实分段与原地释放，单调同源时钟及可空消费者 |
| `gesture/api/GestureApi.kt` | M | 旧空回调改可空，GestureSegmentFact保留 |
| `gesture/api/GesturePhysicalTypes.kt` | M | 可空物理段回调、同源计划/释放标记 |
| `gesture/execution/GestureEngine.kt` | M | 唯一物理槽、真实回执/排空，复用端点和时间 |
| `gesture/test/GestureStandaloneTest.kt` | P | 源30+11新增断言保留，真实释放 |
| `input/api/TextInput.kt` | M | InputFactNature替代布尔，真实结果保留 |
| `input/execution/InputExecution.kt` | M | 真实读写/回读/忙标记退出，性质责任源 |
| `input/test/TextInputTest.kt` | M | 源11新增断言中1条faultConfirmed替换NORMAL，其余原样 |
| `message/test/MessageParserTest.kt` | P | 源6+26新增断言，旧OCR正文门槛按授权退役 |
| `observation/api/Observation.kt` | M | 取证与日志接纳独立，NodeAttachmentBuffer、字段状态及隐私 |
| `observation/event/ObservationCodec.kt` | M | 24字段旧动作特例退出，真实分组及容量/敏感保护 |
| `observation/event/ObservationEvent.kt` | M | 宿主解析身份，归档投影及源性质 |
| `observation/logging/ObservationPipeline.kt` | M | CAS有界接纳、独立writer关联，旧接纳锁退出 |
| `observation/test/ObservationTest.kt` | M | b17缺patch以祖先/源/最终源码核对35变更/22新增；ffafea53源50新增断言；f66长值补强CI已过 |
| `ocr-plugin/src/main/java/com/freedom/ocr/plugin/runtime/OcrPluginDiagnosticRelay.kt` | M | 实际journal才构造deadlineSignalStarting事实，独立日志不退役 |
| `ocr/src/main/java/com/freedom/ocr/OcrManager.kt` | M | 调用取消与物理占用退出分离、Binder释放、UI与归档独立，正式IPC/日志保留 |
| `ocr/src/test/java/com/freedom/ocr/OcrHostContractTest.kt` | P | 源20新增断言，原30用例保留，当前39 |
| `runtime/api/RuntimeTypes.kt` | M | F05-A已恢复可选actionId，保留nature；6508abcb CI49007324698通过 |
| `runtime/control/PublicRuntimeImpl.kt` | M | F05-A原factLocked透传脱敏actionId；CI49007324698通过 |
| `runtime/test/RuntimeAuthorizationTest.kt` | M | F05-B原110L耗时、动作/事务身份及隔离反证恢复；CI49007324698通过 |
| `runtime/test/RuntimePageObservationTest.kt` | M | 源2+8+117新增断言，旧RunIndicator由运行意图与UI回归替换 |
| `tools/architecture/test_module_boundaries.py` | M | 独立窗口旧断言换新门禁及变异测试 |
| `tools/architecture/verify.py` | M | 唯一归档/责任源/无障碍/数据/运行控制实际边界保留 |
| `transactions/conversation/ConversationTransaction.kt` | P | 源5hunk新增语句保留，直接父子授权/消费 |
| `transactions/dynamic/DynamicReadingTransaction.kt` | M | F05-A真实p.id恢复，P4 FAILED/UNKNOWN行为不改；CI49007324698通过 |
| `transactions/dynamic/DynamicText.kt` | M | 原60秒同步准备改剩余预算/唯一无队列辅助槽，当前/截止保护 |
| `transactions/dynamic/PersonalDynamicTransaction.kt` | P | 源8hunk新增语句保留，局部时钟及授权 |
| `transactions/message/MessageTransaction.kt` | M | 六类进展及SENT/ALREADY_COMPLETED源分类，发送前门禁及0.80回执保护 |
| `transactions/navigation/Navigation.kt` | M | 实际等待身份/结果、读取阶段；布尔迁性质 |
| `transactions/profile/ProfileTransaction.kt` | P | 源8hunk新增语句保留，实际身份及返回 |
| `transactions/test/DynamicReadingTest.kt` | P | 源8新增断言保留，F05补实际p.id端到端关联 |
| `transactions/test/MessageTransactionTest.kt` | P | 源10+23新增断言，授权替代生成页绑定，真实发送门禁 |
| `transactions/test/PublicTransactionTest.kt` | P | 源61新增断言保留，实际返回 |

## 最近验收｜五候选最终成果闭合与 Main 同步（PARTIAL，CI_PASS 48990143988）

- 仓库 ttiaogou/FRDM；授权分支 integration/five-candidates-20261211；固定父 `e78da355b31326489178350cd2040ebb2b84cbe4` CI 48968868680 SUCCESS；最新 main `144cb8d5577200317901c64f8dab72d4ac5f18d0`，双方原分叉 84/4，main 独有四提交仅 AGENTS.md 与职责归属表。此次双父同步：AGENTS.md 完全继承 main 原 blob，不另行修改规范；职责总表/总图/权威状态/维护规则完整继承，保留整合候选全部详细职责，附近业务行合并新增职责而不重复行。已核实四主业务真实宿主注册、模块依赖、附近唯一工厂/internal、原运行/手势/观测角色。生产、测试、测试登记、架构检测和正常工作流均不修改。
- 固定 T14 独立分支 `02d93823cea77f1bd873cc9410c33a8652786cf9` [CI 48988348227](https://github.com/ttiaogou/FRDM/actions/runs/48988348227) 实际全部必要步骤 SUCCESS：49 Python、505 Gradle、真实编译边界、双 APK/签名/Manifest/DEX 反查、证据上传；仅独立树，正式树保留 observation 和全部登记测试，设备 NOT_RUN。最终反查发现 T14 探针同时删除了正式插件独立 REQUEST_PERFORMANCE 本地日志及旧 v1 detect 默认性能 extras（OcrPluginService.kt / OcrPluginContract.kt / OcrPerformanceDiagnostics.kt），与原检查点明确保留该独立消费者的裁决不同；自动化执行通过不等于这两个合同等效验证。正式源仍保留两项，本轮不删除；严格等效反证需补证或另行裁决，不冒称 T14 已覆盖该合同。
- 固定五候选 b17d4a59 / 38623eaa / ffafea53 / f66b4702 / f98ed758 各自比较祖先的差异路径为47/24/59/18/7，并集95，共享35；按源候选文件与最终 blob 对照，同内容5/8/15/0/0，67个唯一非同内容路径仍需语义逐符号裁决（不以统计判通过）。ffafea53 已在祖先链，其余有独有历史，不能以 ancestry 代替成果核对。额外 P0/P2/P4 UI 独立源分支 ui/run-attention-color-20261212@37b1e140c7bf7746b920259be24aeaa11397d1 已在正式祖先链；P3测试校准不整体合入。
- 正式测试登记 671 Gradle /49 Python；原五候选相对各自祖先新增32/5/29/1/3项，逐名称登记对照为31/5/29/0/3项同名保留；两项更名实际源码已找到：sourceRoundIdentityRejectsConflictingAndInvalidScopesWithoutInventingOrigin → sourceRoundIdentityProjectionRejectsConflictingOrigins（原 task/leaf/trace/幂等/代次冲突）+ producerRoundScopeOwnsParsingAndRejectsConflictingFactIdentity / producerScopeRejectsConflictingIdentityWithoutArchive（宿主真实 parser）；completeActionEvidenceFitsCycleBudgetWithoutRelaxingOtherRecords → scopedActionReceiptPreservesGeometryAndEndsPhysicalWaitWithinEventBudget（源实际分组、容量拒绝、真实等待、回执几何及序列化），共用 codec 仍统一拒绝敏感键、cycle 容量未扩大。分段事件专属容量反例及全部原独立断言仍需最终复核，不能把名称映射当作等效完成。其余缺名16项为历史继承或已授权 UI 前台指示迁移；Inspector、观测阈值及 OCR 正文置信度旧合同不可机械复活；真实截图目标、正文及发送权保护须核对新合同。
- 本轮已查实际 Runtime.factLocked 先保留 UI 再分流归档；无障碍 selectFaultTarget 现有单次列表、有界64、root身份/歧义及 API34 非活动窗口范围；UI 原轮询退役、实际事实消费；AI 责任源 normal/anomaly/unknown 枚举及真实 HTTP 阶段，不将未知默认 NORMAL；真实 AI/发送/数据和手势独立安全仍需逐共享差异闭合。未改变生产逻辑，不新增重复/补偿或前置条件，不核销父项。
- 下一闭合门禁：本次同步提交正常完整 CI；继续67个非同内容路径中尚未裁决的实际差异及历史测试等效核验；严格T14独立日志/旧版IPC边界补证；设备缺口如实登记。未获授权不得合入 main；不以本次同步或 CI 成功代替五候选整体核销。

## 最近验收｜管理与插件管道收尾 CI 修复（CI_PASS 48968868680）

- 固定基线ad105981b394fd45aef668d8a04a1bc6b548a8a1，CI48968274121 Group1 job150612965222 实际49项中唯一ERROR：test_observation_semantic_factories_preserve_host_submission_boundary 在初次verify.observation调用缺临时夹具OcrPluginDiagnosticRelay.kt（FileNotFoundError，verify.py:770）。其后ORTSessionManager.kt也未在原copyfile清单。Groups2–3 SUCCESS，双APK与发布因Group1失败SKIPPED，不误报构建通过。授权integration/five-candidates-20261211，阅读AGENTS、第0/14/15及治理规则。
- 根因是新增检测输入未同步原真实源码复制夹具；只在原test_module_boundaries.py该用例的copyfile清单补齐两个实际生产文件，原生产源码、verify.py、新旧变异反证与所有有效断言、工作流不改；两文件均为已有检测与变异对象，不新增测试/依赖/补偿。静态核查十一项，实际CI复验待执行；Main不操作、不推进T14、不核销。

## 最近施工｜无消费者加工语义反查：管理与插件管道收尾（PARTIAL，CI_FAILED 48968274121）

- 固定基线189215d7bd5177cd5aad6f9ef581891414a57f3a，CI48967503306 必要作业全部SUCCESS、CodeQL skipped。授权 integration/five-candidates-20261211；Main及源分支不操作。读取AGENTS、第0/1/11/12/13/14/15分片及两治理规则。
- 管理反查：OcrManager.startBackgroundPreflight启动ID仅用于归档激活事实及预检诊断correlation；discoverInstalledWithDiagnostics扫描ID仅归档，真实报告attempt/candidates/eligible/failures仍服务管理UI和错误传播。两者无归档不分配ID或做终态额外分类；预检失败和HOST阶段事实加工按归档消费者执行，保留实际启动、预检串行槽、绑定回调驱动状态、超时、异常传播及资源释放。preflight/recognize/close的原真实生命周期请求身份不移除。OcrPluginHost.probePlugin的发现/验证/绑定、失败报告和状态回调仍有实际管理/运行消费者；可空onDiagnostic字符串插值及serviceFacts按safe-call惰性，未删。
- 插件反查：ORTSessionManager.withInferenceDeadline仅TERMINATION_SIGNAL_START使用独立非阻塞pipe而不进入logcat；原字符串在无journal时仍构造。原OcrPluginDiagnosticRelay.deadlineSignalStarting改为lambda，已存在原request journal才求值并append；无新锁/线程/重试/状态。原实际native setTerminate、soft/hard期限、信号前后时钟和故障分类、原watchdog/cleanup/本地logcat完整保持。A08新增无journal不执行factory独立回归并登记；现有架构检测增强4组变异反证，不放宽原检测。
- 剥离边界：OcrLifecycleStateMachine.sequence仍支持显式后装report时给出全生命周期顺序（原lifecyclePublishesOrderedOutcomesAndRejectsLateSuccessAfterTimeout要求sequence=6），不把真实状态机改成归档依赖；剥离树应移除专属序号及相关仅归档断言，不删状态迁移/拒绝晚到/资源测试。OcrPluginService本地性能日志及旧v1结果extras有独立消费合同，保留；仅pipe镜像、host专属归档解析/字段和TERMINATION_SIGNAL_START独立传输可物理删除。当前585行T14探针旧迁移中将本地性能格式和旧v1 extras一并移除，与最新消费者裁决不等效；需整合历史2317行严格探针、调整此边界并在实际保留树验证，不得将旧PASS继承到新树。仍未证明所有生产文本/标量残留为零，下一阶段直接进行T14完整物理剥离构造及正反验证，不再单独反复提交语义扫描。
- 十一项静态自检：原位收敛三生产文件，原有回归全部保留；无新增业务条件、反向约束、旁路、兼容层或补偿；新增1独立用例、4变异反证、登记同步。CI_PENDING，本地完整编译未执行，跨版本设备/真实native/Android UI NOT_RUN，不核销。

## 最近验收｜无消费者加工语义反查：OCR宿主物理终态与恢复证据（PARTIAL，CI_PASS 48967503306）

- 固定基线193eebcff85e57af05c4a01f58c86e279b9b8aa5，CI48966532748 必要作业全部SUCCESS、CodeQL skipped。授权 integration/five-candidates-20261211，Main及源分支不操作。读取AGENTS、第0/11/12/14/15分片及两治理规则。
- 复核Runtime.factLocked共同UI事实及archive专属投影、reportWaitFact和segment消费者；AI generate/report及AiHttp阶段字段和计时；InputExecution可空真实回调；ConversationData事实安全调用惰性digest；MessageTransaction.publishFact/帧可空工厂；AccessibilityDiagnostics分流、GestureEngine可空segment。前批原位收敛和独立CI证据有效，未重做。此次为重点源端复查，不将符号扫描冒充全仓无残留证明。
- 新增OCR双父整合后残留证据：OcrManager.recognize/recognizeOwned attemptsUsed只在调用者/物理终态事实读取，无消费不分配AtomicInteger；调用者结果分类仅终态消费者需要，物理结果/迟到取消故障的额外归档分类仅archive需要；Binder异常的额外类型映射仅archive消费，原异常传播不变。pendingRecoveryRegistrationGeneration/pendingRecoveryProxyGeneration仅用于rememberVerifiedRecovery和成功后证据匹配/清理，不参与实际恢复裁决；缺archive时直接不维护、不进入专属记录锁与成功匹配锁。实际reconnectVerified、绑定epoch、activeRequestGeneration、requestId、物理slot、deadline、状态机、物理失败退休、回执及异常全部保留；不得为剥离删除权威事实。
- 插件OcrPluginService.detectInternal/Log.withRequest/mirror：诊断pipe无FD即不建Journal，不编码、关联或记录丢弃；EXTRA_INCLUDE_RESULT_PERFORMANCE按archive选择返回载体，旧v1调用缺偏好仍默认true，文本入口false；本地Log.i/w/e为独立消费端，performanceExtras仍供REQUEST_PERFORMANCE日志和请求的旧结果extras，不判为无消费者。真实quad、宿主deadline、native guard/termination及类型失败合同独立保留。跨版本设备和高压实测仍NOT_RUN；本地日志范围与T14最终剥离白名单须按真实消费端明确裁决，不能直接删除。
- 原位修改OcrManager及唯一架构检测/原变异测试，新增4个变异反证，不增测试文件/用例名称、不改协议/业务/回归有效断言/CI。十一项静态自检：收敛实际归档专属加工根因，保留UI消费者、唯一权威与原恢复链，不增反向条件、补偿、依赖、状态所有者或调度。CI_PENDING、本地完整编译未执行。余下：宿主其他管理路径与插件deadline日志加工细粒度、所有剩余标量及完整T14严格剥离探针（需适配此次原位guard）、最终五候选闭合。未核销。

## 最近验收｜混合测试正反交叉总校验（PARTIAL，CI_PASS 48966532748）

- 固定基线3ca0b5c90f37d7d9c8f460222733504a9d930edc，CI48965738711 必要作业全部SUCCESS、CodeQL skipped。授权 integration/five-candidates-20261211；Main及源分支不操作。阅读AGENTS、第0/2/4/11/12/13/14/15分片及两治理规则。
- 反向回读：两份原宿主文件与36c767279ee0e58324efb1cb36f3f951b55ac73f完整内容相同，RuntimeObservationContractTest blob ed359da962d2eae96e05f4272f9f5e217eb2d8ff，OcrPreviewScreensContractTest blob 49a4c1b29a367d3248f6a215b15b7b99951e6f23。共14宿主用例（原13+deadline）、15 OCR UI用例（含5纯UI）；没有退役、跳过或削弱。正向按各用例断言组核对现有独立保护，以下是严格T14迁移映射，不授权在正式树删除混合测试。
- 宿主映射（原文件行号固定基线）：L41 ocrDeadlineEvidenceSurvivesGroupedObservationAdmission归档字段分组、关联、准入仅归档；源deadline wire/termination start/原生guard保留OcrHostContractTest与OcrPluginRuntimeProtectionTest。L76 hostPreservesPointerReleaseEvidenceWithoutSynthesizingActionBoundary为导出字段及禁止虚构动作/incident，归档断言随归档；GestureStandaloneTest.retainedPointerReleaseEvidenceDoesNotReplaceCommandReceiptOrDrain及interruptedContinuationWithoutSegmentConsumerRetainsSlotUntilTerminalReceipt独立保护真实engine/guard，Android实际release onCompleted/onCancelled、拒绝/异常未实测。L171 producerRoundScopeOwnsParsingAndRejectsConflictingFactIdentity的generation/root/leaf、错误digest及冲突检查由FloatingWindowContractTest.producerScopeRejectsConflictingIdentityWithoutArchive保护，归档cycle/withRoundOrigin仅归档。L197 hostPreservesReadFailureAndLocalNodeEvidence的原始字段、partial、原因、阶段、child gaps在AccessibilityQueryTest.individualFieldReadPreservesLimitsAndDistinguishesOmissionFromNull、directChildOmissionReasonsStayLocalDespiteEarlierAggregateLimit、RuntimePageObservationTest.capturePreservesRejectedQueryDetailsAtEveryReadBoundary、installedPartialEditorRetainsExactAuthorityAndRawCandidateCoverage及TextInputTest.inputRefreshPreservesSourceFailureWithoutInventingTargetLoss保留；host投影、归档准入/导出及worker关闭属于归档。
- L308 runtimeStopRestartAndNewExecutionDoNotAwaitIncidentAssociation：原平台初始错误→旧运行停止→新代次自动执行组合尚缺无消费者测试；本轮新增A04 initialPlatformFailureDoesNotAdmitAndRestartExecutesOnlyNewGenerationWithoutArchive，实际PublicRuntimeImpl、真实调度及Source平台夹具，初始PLATFORM_ERROR拒绝准入、零页面/执行、明确停止、恢复后新代次自动执行/页面/租约、旧代次不得执行，最后停止撤权。原故障关联、PAGE_SUPPLY/SERIES_RECOVERED/RUN_ENDED归档断言保留。L456 runtimeHostStopRestartAndChildConsumptionRemainIndependentOfPublicationLock、L578 runtimeStopRestartDoesNotAwaitUnrelatedAdmissionPreparation、L747 runtimeOwnFactPreparationMustNotHoldAuthorityThroughStopAndRestart的停止/换代、新根、旧权威失效、父回执由RuntimeAuthorizationTest.interruptedDriverCancelsOnRevocationAndNextBusinessUsesSameWorker、childResultWaitingForDriverIsConsumedOnlyWhileItsHandoffIsCurrent、nestedChildReturnsOnlyToItsDirectParentWithoutReadmission、automaticDriverAdmitsOnlyOnMatchingPageResumesChildAndStopsWithRoot保护；归档锁/准备、事实时序与关联不冒充独立业务行为。L911 runtimeChildReturnAndPhysicalDrainDoNotAwaitObservationValidation的授权、真实UNKNOWN、原页面/结果、排空前禁止归还/再派发、直接父逐级返回、重复迟到回调保护由nestedReturnWaitsForUnknownActionPhysicalDrainWithoutArchive；归档segment/incident/导出留原。
- L1196 storageCommitAndReceiptDoNotAwaitObservationValidation的实际三次持久保存、准备/发送未知/确认/重启、失败无保存以及幂等由ConversationDataTest.storageCommitAndReceiptPreserveDurableStateWithoutReporter保护；事实关联与阻塞归档归观测。L1326 actualInputExecutionAndDiagnosticReadReturnWhileWriterValidationIsBlocked的累积写/每次读/等待/再进入由TextInputTest.confirmsEveryCumulativeWriteAndFinalText、oneGraphemeStillWaitsAndReads与RuntimePageObservationTest的查询边界保护；原截图拒绝对象同一性在AccessibilityDiagnosticsTest.screenshotRejectionKeepsPurposeStageCodeAndTargetWithoutDeclaringIncident（仍含诊断消费者）及runtime无消费者原截图失败返回保护，是否在剥离树保留该责任边界须严格T14核验。L1547 actualAiGenerationAndCancellationDoNotAwaitObservationValidation由AiModelSystemTest.actualGenerationAndHeaderCancellationReleaseConnectionWithoutArchive和httpTransportReportsOnlyReachedStages保护成功/取消、请求ID/usage/真实HTTP阶段、释放；归档scope/字段组/顺序留原。L1664 actualMessageFrameSendAndParentConsumptionDoNotAwaitObservationValidation由MessageTransactionTest.fixedMessageWorkerReturnsToParentAndDoesNotCreateTaskWithoutComposer及actualMessageWorkerUsesStablePartialComposerThroughInputAndIndependentReceipt保护实际Fixed发送、两次采样确认、父结果、无composer拒绝和持久状态；FRAME_READY/归档关联留原。L1861 actualActivityReportMethodsReturnWhileObservationWriterIsBlocked只执行uiEvent/lifecycleEvent报告方法，不执行Android生命周期/启动或导出UI本体，归档专属；不得以此核销设备UI。
- OCR UI逐用例：纯UI L122 imageSamplingKeepsDimensionsAndBitmapBudgetBounded、L132 invalidImageBoundsAreRejectedBeforeDecode、L137 lateImageOrRecognitionResultCannotCrossUiGeneration、L154 renderedResultsIncludeTextConfidenceAndCoordinates、L213 installedBindFailureIsNotDescribedAsSignatureOrProtocolMismatch必须全部保留；L144 successfulEmptyOcrResultRemainsDistinctFromFailure保留formatOcrLines(emptyList())独立断言，归档SUCCESS/FAILURE/EMPTY投影独立归档；L347 ocrLifecycleAndBindingReleaseDoNotAwaitObservationValidation的状态序列、timeout、解绑一次、新request在OcrHostContractTest.lifecycleTimeoutReleasesBindingAndAdmitsNewRequestWithoutDiagnosticConsumer及lifecyclePublishesOrderedOutcomesAndRejectsLateSuccessAfterTimeout保留，最大性能字段、隐私、writer不等待及导出是归档。其余8组L34 observationKeepsFailureCancellationAndIncompleteDiagnosticsDistinct、L55 messageOcrEvidenceCorrelatesExactOriginatingPageWithoutAttributingManagementCalls、L84 completePerformanceFactsFitExistingObservationAndPreserveRequestIdentity、L162 observationReceivesOnlyStructuredOcrFactsAndNoBusinessContext、L184 structuredOcrDiagnosticIsVisibleThroughExistingObservationExport、L226 managementBindFactsAreAcceptedByExistingObservation、L244 restoredBindingFactsSurviveExistingScopedObservationAndExport、L284 ocrRelativeTimingAndStateSequencePassWithoutRelaxingPrivacy均为归档映射、隐私、分组/时间/关联/准入和导出；独立OCR终态/请求ID/绑定/原生期限/调用者取消与物理槽保留在A08/B07原用例及新增UI-only分流，不能整体删OCR UI文件。源分支新B03辅助期限/撤权/原生计数也保留。
- 十一项自检：仅补独立缺口1用例并同步登记、沿用原责任与夹具，生产零修改、无新增前置/反向控制/补偿；原混合断言未变。不把按断言组源码映射视为剥离实跑；仍需严格T14保留树逐断言差异、独立运行及残留验证（含截图返回对象边界），真实Android手势/Binder/native/Activity等设备NOT_RUN。尚未本地完整编译，CI_PENDING；后续无消费者加工语义反查、完整2317行T14探针与五候选总闭合，不核销。

## 最近验收｜混合测试独立行为保护：OCR终态与动态辅助期限（PARTIAL，CI_PASS 48965738711）

- 固定基线b387a941cd848f3c235c369d6f763d7d935ce97c，CI48965043481 必要作业全部SUCCESS、CodeQL skipped；授权 integration/five-candidates-20261211，Main及源分支不操作。阅读AGENTS、第0/3/11/12/13/14/15分片及两治理规则。
- 核对OcrPreviewScreensContractTest：imageSampling、invalidBounds、lateGeneration、format、installedBindFailure为独立UI行为；successfulEmpty同时含UI空结果及归档映射，保留UI断言；其余归档投影、导出、性能分组、时间与wait关联不冒充独立行为。ocrLifecycleAndBindingReleaseDoNotAwaitObservationValidation的独立状态、timeout后禁止迟到成功、一次解绑、新请求在原lifecycleTimeoutReleasesBindingAndAdmitsNewRequestWithoutDiagnosticConsumer保护；实际物理slot/调用者取消、timeout、迟到失败和下一请求已有原OcrHostContractTest用例。原pluginDeadlineWirePreservesActualClocksWithoutRawContent、terminationStartWireIsEvidenceEvenWithoutNativeSignalReturn及原插件期限测试保护wire与原生guard，宿主deadline分组属于归档，保留原测试。实际Manager→Binder→native及Android UI仍未执行。
- A08增强原diagnosticOutcomesRetainEmptyFailureTimeoutAndCancellationSemantics，对EMPTY/SUCCESS/FAILURE/TIMEOUT/CANCELLED/INVALIDATED六终态在UI-only和双消费者接线验证原caller只通知一次，迟到physical不再次结算UI、下一caller独立、无消费时不构造事实。B03新增auxiliaryDeadlineAndRevocationPreserveNativeCountsAndSuppressLateFailures，复用真实DynamicText.start/count、原auth/page及拒绝截图夹具，分别验证零预算不提交、当前允许各crop独立失败、执行中到期或撤权停止剩余crop、旧页面不报告过期adapter失败，全部保留已确认native计数及未知值，不触发OCR；原有阅读时间、物理结果与计划保护不变。未执行实际像素识别或平台Binder；不把拒绝截图夹具冒充真实设备。
- 十一项自检：仅补独立保护，复用原owner及现有文件、现有调度/捕获和源事实分流，不增加生产前置/依赖/补偿/状态或反向控制。新增1用例登记同步、增强1原用例；原混合断言、规范、检测、CI及核销索引不变。本地完整编译未执行，CI_PENDING，设备NOT_RUN。剩余混合逐断言总校验（含初始平台故障跨代次）、无消费者语义反查及严格T14完整探针整合与五候选总闭合，不提前核销。

## 最近验收｜混合测试独立行为保护：AI真实生成与取消（PARTIAL，CI_PASS 48965043481）

- 固定基线3fb22fa6752be96b70af7e2f8b1dad3469a3abe9，CI48964248777 必要作业全部SUCCESS、CodeQL skipped；授权 integration/five-candidates-20261211，Main及源分支不操作。已读AGENTS、第0/10/11/12/13/14/15分片及两治理规则。
- 对照原actualAiGenerationAndCancellationDoNotAwaitObservationValidation及A07现有modelFactsRetainTheExplicitOriginWithoutChangingGeneration、transportFactsAndResponseMetadataSurviveCallerCancellation、httpTransportReportsOnlyReachedStages等：原独立模型和HTTP阶段测试各自已有覆盖，缺无归档的实际AiModelSystem→AiHttp→协议解析组合。A07在原AiModelSystemTest新增actualGenerationAndHeaderCancellationReleaseConnectionWithoutArchive，使用实际模型及HTTP传输、配置内存与HTTPS连接夹具，无真实外网；无消费者/UI-only分别执行成功→响应头取消→新请求成功。验证原正文/单次尝试/非fallback/请求ID/usage、每次连接及两流释放、取消后无响应正文读取且无重试、独立新连接、实际配置connect/readTimeout、三次同业务请求负载、UI实际阶段及无归档字段、无消费者scope及archive clock不计算。原混合用例事实分组、归档顺序和真实writer阻塞及原单测全部保留，不删。
- 十一项自检：复用唯一模型、传输及既有Memory夹具，新增1独立测试且原文件归属登记同步，不改生产、规范、CI、检测或核销索引，不增加前置、补偿、依赖或状态所有者。尚未本地完整编译，CI_PENDING，真实外网/TLS及设备未执行；剩余OCR UI/期限/辅助OCR及混合总校验、无消费者加工语义反查、完整严格T14和五候选闭合PENDING。

## 最近验收｜混合测试独立行为保护：运行代次与父结果（PARTIAL，CI_PASS 48964248777）

- 固定基线48ffbb7c74fa28bdbf733da7d175f41350d98cab，CI48963527806 必要作业全部SUCCESS、CodeQL skipped；授权 integration/five-candidates-20261211，Main及源分支不操作。读取AGENTS、第0/2/11/13/14/15分片及两治理规则。
- 对照原宿主runtimeStopRestartAndNewExecutionDoNotAwaitIncidentAssociation、runtimeHostStopRestartAndChildConsumptionRemainIndependentOfPublicationLock、runtimeStopRestartDoesNotAwaitUnrelatedAdmissionPreparation、runtimeOwnFactPreparationMustNotHoldAuthorityThroughStopAndRestart的实际撤权、代次/根ID、直接父结果和旧执行退出；其归档阻塞/序号/关联仍属原混合用例。既有A04失败页恢复与无归档查询拒绝、A03嵌套归还/物理排空、旧授权失效保护不重复建设。
- A03原interruptedDriverCancelsOnRevocationAndNextBusinessUsesSameWorker加入无归档接线，保留原有归档接线及取消、关联、顺序全部断言；两种接线分别执行主动停止重启与真实主业务切换，验证实际旧执行中断、新执行复用worker且未继承中断、新根ID、旧根释放拒绝、新权威不变，停止重启明确换代。原childResultWaitingForDriverIsConsumedOnlyWhileItsHandoffIsCurrent扩展无归档接线，当前/STOP/DISCONNECT三种真实并发场景分别验证等待中的授权撤销、旧回调不执行、有效结果只消费一次且原授权对象/结果不变；新代次拒绝旧根释放、旧子结果和旧父授权并保持新根；原事实顺序和撤权证据断言仅在实际安装归档接线执行，未删除。
- 十一项自检：复用原实际runtime、driverGate、授权链及夹具，仅增强原2用例，无新增生产条件、依赖、状态、补偿、锁或测试文件；原测试登记及混合用例不变。尚未本地完整编译、CI_PENDING、设备NOT_RUN。原初始平台故障后跨代次恢复的独立组合及全部混合等效仍待最终核对；后续AI真实生成/取消、OCR UI/期限及辅助OCR、完整严格T14和五候选总闭合PENDING，不提前核销。

## 最近验收｜混合测试独立行为保护：查询与输入（PARTIAL，CI_PASS 48963527806）

- 固定基线126a73ab4407dbd16e2b50e79295e40c4b2be925，CI48962793507 必要作业全部SUCCESS、CodeQL skipped；固定正文实际发送、父归还及无composer不建任务独立测试通过。授权 integration/five-candidates-20261211，Main及源分支不操作。阅读AGENTS、第0/2/3/9/11/12/14/15分片与两治理规则。
- 原宿主actualInputExecutionAndDiagnosticReadReturnWhileWriterValidationIsBlocked实际执行InputExecution及AccessibilityDiagnostics.captureRejected（不是实际Android节点遍历），原写入/读回/等待/结果保护在TextInputTest、查询槽与部分证据在AccessibilityQueryTest、实际公共运行查询/编辑器组合在RuntimePageObservationTest及已通过的MessageTransactionTest。仅补独立缺口：A03原confirmsEveryCumulativeWriteAndFinalText复用同一实际InputExecution在无开始/无进展消费者或进展回调失败后再次进入，以原完整文本只读验证成功、零新增写/等待、确切新增1次读、无未确认写；原首次分段保护不变。
- A04原capturePreservesRejectedQueryDetailsAtEveryReadBoundary在实际runtime无归档及有归档两种接线执行原8组初始窗口、节点、末次窗口的拒绝场景，返回原原因/阶段/遮挡数据，原归档断言在原接线全部保留。原installedPartialEditorRetainsExactAuthorityAndRawCandidateCoverage增强同一原始树、字段COMPLETE/SUPPRESSED/TRUNCATED、真实缺失子项及其原因的独立断言；仍拒绝不明确的编辑器且不增加平台访问。现有faultCaptureReusesBoundaryStatusWithoutRepeatingPlatformGuard保护无归档实际截图结果、权限及无多余读取。归档投影、关联与writer阻塞仍留原宿主用例，不删。无Android实际遍历/截图/输入设备证据。
- 十一项自检：仅原测试增强，原责任源及实际调用链不变；不增加生产代码、回调入口、前置、锁、依赖或补偿，无新增用例名称，测试登记不改。两治理原位更新，CI_PENDING，本地完整编译未执行，设备NOT_RUN。剩余其他宿主旧/新代次与父回执负向、AI真实生成取消、9 OCR UI、deadline及辅助OCR逐断言，完整严格T14与总闭合PENDING，不提前核销。

## 最近验收｜混合测试独立行为保护：固定正文与无输入框拒绝（PARTIAL，CI_PASS 48962793507）

- 固定基线91e277e975b6e3637df2274d259bab3538475fe1，CI48961815429 必要作业全部success、CodeQL skipped；前一CI48960936272因OCR测试缺少JUnit assertSame导入失败，仅补导入后通过。授权分支 integration/five-candidates-20261211，Main及源分支不操作。已读AGENTS、0/9/10/15分片及两治理规则。
- 原宿主actualMessageFrameSendAndParentConsumptionDoNotAwaitObservationValidation的实际Fixed正文、真实直接父归还、持久完成、无composer不建任务/不发送属于独立保护；原MessageTransactionTest既有Generated及历史草稿恢复覆盖不等效。原executeWorker先建立实际frame并在新Fixed入队之前检查MomoComposer；不修改该生产合同。
- A03原MessageTransactionTest新增fixedMessageWorkerReturnsToParentAndDoesNotCreateTaskWithoutComposer，复用实际runtime、原worker、MessageParser、ConversationData及原夹具，Fixed模式不建visit、不安装message UI/归档或data回调，使用实际runtime editor入口与模拟平台边界。验证正向一次写入/发送、真实双次采样后的确认段数、直接父回执、子撤权及父保持、完成状态重启可见；负向真实无composer返回RETRYABLE/COMPOSER_UNAVAILABLE、直接父FAILED、无新增任务（含重启）、无新增editor访问/写/发送、原完成保持；AI及OCR不得被调用。既有原混合测试及全部断言不删，观察专属FRAME_READY/序列/阻塞验证仍留原测试。
- 十一项自检：仅现有测试和治理登记；复用实际责任源、原夹具、唯一数据所有者、原授权与副作用链；不新增生产逻辑、依赖、门禁、补偿或预留机制。未本地完整编译，候选CI_PENDING，真机NOT_RUN。仍待真实查询/输入组合、其余13宿主和9 OCR UI逐断言、deadline及动态辅助OCR、完整严格T14探针整合与总闭合，不核销。

## 最近验收｜混合测试独立行为保护：物理槽与嵌套归还（PARTIAL，CI_PASS 48961815429）

- 固定整合基线36c767279ee0e58324efb1cb36f3f951b55ac73f，CI48959788225 SUCCESS 已核实。授权 integration/five-candidates-20261211；源ui/run-attention-color-20261212及Main不操作。阅读AGENTS、第0/2/4/11/12/13/14/15分片、两治理规则；原混合宿主runtimeChildReturnAndPhysicalDrainDoNotAwaitObservationValidation（整合基线L911起）、runtime原授权/回执/排空实现、手势真实adapter/engine、OCR物理槽和独立源事实分流及原固定T14删除树映射逐组核对。
- A03新增RuntimeAuthorizationTest.nestedReturnWaitsForUnknownActionPhysicalDrainWithoutArchive：使用实际PublicRuntimeImpl及原Source/Business/Transaction夹具、不安装任何归档或分段消费者；根→直接子→嵌套叶取得权威，实际提交及guard派发，回执前及UNKNOWN后双层completeChild与根release阻断，真实UNKNOWN携原叶身份、页面版本、原因、faultConfirmed；原物理槽排空前无父结果、不得重派发；真实drain后只归还直接父、再归还根，原顺序及结果不变，迟到COMPLETED及重复drain不覆写旧回执/不触发新父回调。原宿主观测阻塞、证据关联及序列断言保持，旧删除树仅分散用例映射的组合缺口现有独立用例候选补强。
- B04新增GestureStandaloneTest.interruptedContinuationWithoutSegmentConsumerRetainsSlotUntilTerminalReceipt：真实GestureEngine/guard/编译、模拟平台边界，不安装onSegment；实际首段接纳与次段拒绝，终态CANCELLED正常单次回执与排空；另一次无终态在原超时产生UNKNOWN、后继已提交但不能进入物理平台、迟到终态只排空且继发正常完成，重复旧回调不得产生第二回执或排空。原混合retainedPointerReleaseEvidenceDoesNotReplaceCommandReceiptOrDrain全保留。源码核实AndroidGestureDispatcher.releaseContinuedPointer中释放onCompleted/onCancelled均finish(false)，路径/描述构造失败、拒绝及派发异常无可信终态，保持原槽；两真实平台回调及拒绝/异常分别执行仍需真机或实际Android测试，不能以模拟同一个CANCELLED替代，MAIN-GESTURE-001设备NOT_RUN。
- A08原OcrHostContractTest.diagnosticOutcomesRetainEmptyFailureTimeoutAndCancellationSemantics增强：物理请求终态在双消费者存在时只传归档，不再次发布UI，原UI-only不构造物理终态及消费者隔离断言保留。现有callerTimeoutDoesNotReleaseAnUnfinishedPhysicalOcrRequest、callerCancellationWakesWaitWithoutCancellingPhysicalOcrOrAdmittingSuccessor及中断/迟到原生失败用例直接保护真实OcrOperationGate/awaitOcrOperation且不依赖归档，不另造同类测试；真实manager→Binder→原生调用/回执以及期限字段的T14迁移仍未验证。动态阅读P2/P4已有独立真实计划/结果保护，未改其业务契约。
- 新增2用例按原文件主归属登记，增强1既有用例；不删原测试、不动生产、规范、检测脚本、CI配置或核销索引。本地完整编译未执行，远端CI_PENDING，真机NOT_RUN。剩余：消息固定正文/无composer不建任务、真实查询/输入组合、其他13宿主及9 OCR UI逐断言差异与新增deadline观测组/动态辅助OCR保护，完整2317行T14探针语义整合及反向残留验证仍PENDING。当前580行系早期候选探针（后续已有小量变更），不以旧固定树通过替代当前验证；不提前核销。
- 十一项自检：本次仅补独立失败边界，实际责任源与原夹具复用，未新增生产条件、依赖、状态副作用、恢复或补偿，所有原有效断言未删。实际新用例结果及完整等效闭环待CI/严格T14，真实平台失败边界独立待设备证据。

## 最近验收｜UI 独立分支及 OCR/动态阅读成果三方整合（CI_PASS 48959788225）

- 共同祖先 8a87ddd2a0ef6be5667126ae4212f5d1dfdfa870；整合父 6b1ef20557dc036139f6d9dd99988899552f8230 CI48958088766 SUCCESS；独立父 37b1e140c7bfef7746b920259be24aeaa11397d1 CI48956147225 SUCCESS。双方分别9/14独有提交，32/18改动文件，7共同路径。用户授权仅整合至 integration/five-candidates-20261211，Main 及源分支不改。读 AGENTS、第0/7/8/11/12/13/14/15分片与原专项证据。双父提交，保留独立历史。
- 源独有10个生产/测试路径直接取源blob；颜色ATTENTION复用UiColors.runAttention=#FF3B30；P0原单一物理OCR占用、调用取消和期限/物理清理分离、原生终止开始/返回证据；P2原生计划先行及按需辅助OCR、P4详情局部失败与未确认结果经真实返回保留，全部保留原源实现与测试。源独有workflow修改只增加源分支push触发，属临时验证配置，不带入目标；现有Main/整合分支触发保持。
- 实质冲突 OcrManager：以独立父实际物理所有权及识别流程为基础，迁入整合父唯一shared工厂双消费者、safeOrigin及真实调用终态分流；receivedAt是绝对期限依据，必须保留；预算差值、逻辑终态耗时、物理终态耗时只在实际archive存在时计算，物理结束仅归档不再第二次控制UI；独立原诊断管道与性能载体按实际archive偏好接线，保留旧插件v1合同、真实故障分类及取消/超时/物理占用。未新增调度、补偿、状态机或重试。两份共同测试基于祖先逐行差异无重叠合并，保留两处反射签名迁移和源新增OCR证据/物理槽用例，原UI-only断言增加物理终态不构造事实反例。测试登记并集新增源15项，原3个独立行为补强及其他原用例保留。
- MAIN-OCR-01、MAIN-TEST-001、MAIN-OBS-001及职责表原位保留双方语义；无核销。普通CI_PENDING，本地完整编译未执行；Android真机NOT_RUN。既有T14严格树2317行与候选脚本差异仍未处理，新增物理终态、期限软终止证据及并行辅助OCR需纳入后续独立行为保护/严格删除的新增反查，不宣称等效通过。P3测试校准按源任务最后单独处理，不整体合并旧测试祖先；P1暂缓，P0真实Native根因、同步PNG期限和永久隔离恢复仍未闭合。下一目标以本次整合后CI成功的固定树继续混合测试逐断言保护，不提前核销。

### 源独立专项交接｜P4 详情局部结果闭环，P3置后（2026-12-12）

- 仓库 ttiaogou/FRDM；独立分支 ui/run-attention-color-20261212，故障审计基线 aec1a07bb60f9204e2d4391a0499f16fd0e379e6，本批基线 1a4e33183e0d6bbcaab9b0ec1a527a981bba519e。P0-01/02 CI48944984499、P0-03 CI48945812203、P0-04A CI48946580290、P0-05 CI48948593810、P2-A CI48949612288、P2-B [CI48954752542](https://github.com/ttiaogou/FRDM/actions/runs/48954752542) SUCCESS；设备NOT_RUN。P2-B按批准的原生计划先行、仅高等级按需OCR、已知图序只影响评论、一次有效更新且不缩时/不重放、到期无等待、原物理所有权不改。
- P4候选：原详情确认横/纵无进展及评论进入无进展报告FAULT却仍返回COMPLETED；详情现保留确认故障FAILED、实际派发后无充分进展证明UNKNOWN，先真实归还再交结果；未派发/自然终点不误报故障，不新增重试、手势、调度、父级全局失败。原runtime CHILD_RESULT_CONSUMED直接消费真实status，观测TRANSACTION_ENDED直接拼接child_result_status；无需修改两层。父列表原时隙消费与自身预算完成合同不变。新增2项真实到期反例，3处错误完成断言授权迁移，保留原方向、故障确认、后续合法动作、返回及未派发保护。源独立父CI48956147225 SUCCESS，真机NOT_RUN，不核销。
- P3依用户要求最后执行：原 test/horizontal-paging-calibration@30f9d6ca3e9fd61b434057b82a4e9b17f4ab819e 仍存在，专项每组20个有效样本、五组、自动停止与返回；与当前基线共同祖先42a6b3c7a9c598ab0034d257e9952c1b7d592e15，旧分支ahead41/behind62，不整体合并。待P4验证后仅迁移专属入口、分组参数、样本判定、真实几何和测试自动结束能力，逐项适配当前公共运行、观测与手势接口，不修改生产默认参数。P1暂缓（已交接）；P0真实Native根因、永久隔离恢复、同步PNG期限及其他独立未结保留；main未授权合入。

## 最近验收｜混合测试逐断言保护：独立行为缺口补强（PARTIAL，CI_PASS 48958088766）

- 基线 ea90354c71960d998bd83f773739c959df0abd02，CI48956345829 SUCCESS 已核实；唯一授权候选 integration/five-candidates-20261211，Main 不操作。阅读 AGENTS.md、第0/15分片、架构与业务回归保护规则；核对实际13个宿主混合用例的断言位置、9个OCR UI删除候选及原独立严格树28ca8271的对应迁移和映射。
- 本轮明确补强四项独立真实行为：① AiModelSystemTest.httpTransportReportsOnlyReachedStages 使用非默认配置12345ms、实际HttpsURLConnection.connectTimeout/readTimeout，归档、UI-only、无回调三条入口均验证；UI-only及无回调前人为复位不同值，禁止沿用前次成功假象，原阶段/结果/归档属性断言保持。② OcrHostContractTest.lifecycleTimeoutReleasesBindingAndAdmitsNewRequestWithoutDiagnosticConsumer 使用实际OcrLifecycleStateMachine/OcrBindingRegistration，发现→绑定→就绪→识别→超时、拒绝晚到READY及SUCCESS、IDLE、重复close只解绑一次、新请求成功且无诊断时钟消费；原归档阻塞组合测试不删。③ FloatingWindowContractTest.producerScopeRejectsConflictingIdentityWithoutArchive 调用实际parseRoundScope并消费UI scope，正例、代次冲突、事务冲突、错误digest、负代次、空值及三段继承；T14候选脚本仅将测试入口切换为保留的parseFloatingScope，不改预期。④ ConversationDataTest.storageCommitAndReceiptPreserveDurableStateWithoutReporter 使用真实数据所有者/Codec与无回调内存持久夹具：准备、预约、完成各一实际保存，预约/完成重启可见、同收据幂等不重复保存、写失败不改变编码/计数、恢复后失败任务无未确认发送且原完成记录保持；原receiptIsExactIdempotentAndCannotConfirmAnotherTaskOrChangedRevision同时增强实际写计数断言。新增3项现有职责用例，登记保持A05/A08/B06原文件主归属，AI为原用例增强。
- 原13宿主候选断言/夹具裁决（固定基线源码行；退役的观测语义仍在正式树测试，待最终物理剥离裁决，不以CI证明全部等效）：

| 原用例及基线断言位置 | 实际保留目标与剩余差异 |
|---|---|
| hostPreservesPointerReleaseEvidenceWithoutSynthesizingActionBoundary L106–122 | 归档字段/不合成incident是观测专属；GestureStandaloneTest.retainedPointerReleaseEvidenceDoesNotReplaceCommandReceiptOrDrain L531–627保护拒绝、UNKNOWN、物理槽/排空及几何，旧删除树两个release结果最终同一CANCELLED，独立平台完成/取消/refused边界仍PENDING，设备NOT_RUN |
| producerRoundScopeOwnsParsingAndRejectsConflictingFactIdentity L141–159 | L141–147真实UI作用域验证迁入本轮新增浮窗用例；L153–159归档correlation/cycle映射仍在原测试；T14需执行保留实际UI解析器 |
| hostPreservesReadFailureAndLocalNodeEvidence L175–216 | 归档scene及字段映射不同于真实readReason/queryStage；TextInputTest.inputRefreshPreservesSourceFailureWithoutInventingTargetLoss和RuntimePageObservationTest.capturePreservesRejectedQueryDetailsAtEveryReadBoundary保护独立失败分类；节点字段/部分树及资源释放逐断言仍需对照严格树 |
| runtimeStopRestartAndNewExecutionDoNotAwaitIncidentAssociation L352–403 | 原实际停止/代次替换/新执行与故障页恢复；RuntimeAuthorizationTest.interruptedDriverCancelsOnRevocationAndNextBusinessUsesSameWorker覆盖恢复路径；Incident阻塞夹具退出属归档专属，原故障真实阶段及独立重启边界仍需逐项核实 |
| runtimeHostStopRestartAndChildConsumptionRemainIndependentOfPublicationLock L485–528 | 真实子结果归还、旧父撤权、新代次实际执行；RuntimeAuthorizationTest.childResultConsumptionRetainsObservationDemandAndDefersNewDriverUntilParentResumes及childResultWaitingForDriverIsConsumedOnlyWhileItsHandoffIsCurrent为已有目标，需核验所有返回/旧授权负向断言；归档序号/锁条件独立 |
| runtimeStopRestartDoesNotAwaitUnrelatedAdmissionPreparation L636–691 | 旧/新根ID及授权、stop和新执行；同上述实际driver目标，归档附件准备阻塞不再存在；旧/新根身份与失败边界仍需确认 |
| runtimeOwnFactPreparationMustNotHoldAuthorityThroughStopAndRestart L803–860 | 同上加原责任源性质、身份及顺序；stoppedOrRevokedChildrenCannotReturnOrReacquire及driver目标，原源事实时点/代次保护待逐项反证 |
| runtimeChildReturnAndPhysicalDrainDoNotAwaitObservationValidation L1000–1085 | nestedChildReturnsOnlyToItsDirectParentWithoutReadmission实际两级结果归还及拒绝旧授权；establishedChildGestureSurvivesContentButHandoffWaitsForPhysicalDrain实际拒绝、UNKNOWN及排空后准入；组合内双层当前权威在真实物理槽UNKNOWN期间禁止父/子退出的同场景保护仍PENDING |
| storageCommitAndReceiptDoNotAwaitObservationValidation L1228–1270 | 真实三次保存/状态/重启/失败写计数新增独立无归档用例；归档摘要/顺序与阻塞writer留在原用例；T14需实际执行新增用例，旧独立树存储迁移锚点需合并 |
| actualInputExecutionAndDiagnosticReadReturnWhileWriterValidationIsBlocked L1404–1437 | TextInputTest.confirmsEveryCumulativeWriteAndFinalText原写/回读/等待/长度及无开始回调/进展失败分支，requiresActualReadbackEvenWhenWriteAccepted真实失败；真实查询对象返回/独立查询槽仍需对照AccessibilityQueryTest及实际严格删除树 |
| actualAiGenerationAndCancellationDoNotAwaitObservationValidation L1591–1623 | AiModelSystemTest.httpTransportReportsOnlyReachedStages及transportFactsAndResponseMetadataSurviveCallerCancellation真实阶段、取消、元数据；本轮增强实际connect/read超时参数，原组合的真实一次生成/取消/断开次数和usage仍需对照严格树逐断言；归档组序号属观测专属 |
| actualMessageFrameSendAndParentConsumptionDoNotAwaitObservationValidation L1793–1819 | MessageTransactionTest.generatedDraftSurvivesDecorationChangesWithoutRepeatedModelClaimOrAlignment及originalDraftResumesThroughActualWorkerAndParentReceiptAfterRestart真实输入/发送/收据/父结果/完成状态；实际固定正文、无composer不建任务的组合负向及独立采样仍PENDING |
| actualActivityReportMethodsReturnWhileObservationWriterIsBlocked L1889–1895 | 原导出/生命周期记录和归档阻塞夹具为归档专属，删除导出不证明Activity其他UI行为，真实选择/权限/生命周期保留及设备证据另验 |

- OCR UI九退出候选：observationKeepsFailureCancellationAndIncompleteDiagnosticsDistinct L35–51原归档分类，保留Host diagnosticOutcomes/Nature实际源分类；messageOcrEvidenceCorrelatesExactOriginatingPageWithoutAttributingManagementCalls L57–80含UI仍用的消息来源身份，实际UI解析独立负向尚PENDING；completePerformanceFactsFitExistingObservationAndPreserveRequestIdentity L93–113、observationReceivesOnlyStructuredOcrFactsAndNoBusinessContext L168–180、structuredOcrDiagnosticIsVisibleThroughExistingObservationExport L192–205、managementBindFactsAreAcceptedByExistingObservation L233–236、restoredBindingFactsSurviveExistingScopedObservationAndExport L263–273均为原记录映射/隐私/导出，实际插件身份/安全/本地性能消费者须区别，不提前退役；ocrRelativeTimingAndStateSequencePassWithoutRelaxingPrivacy L291–338含归档等待映射与真实期限，需与bindingAndRetryWaitsNeverExceedRemainingHostBudget/实际状态保护交叉核实；ocrLifecycleAndBindingReleaseDoNotAwaitObservationValidation L424–446实际状态/解绑组合本轮新增无诊断用例，L452–520归档分组/容量/隐私不混同本地性能载体。mixed successfulEmptyOcrResultRemainsDistinctFromFailure保留真实空结果UI及源分类。
- 重要阻塞：先前严格T14固定分支28ca8271实际脚本2317行，当前候选脚本仅580行（修改前），包含较早退役子集，并未继承完整物理剥离脚本；本轮仅适配新增UI作用域测试，不把旧CI成功转移至当前候选。后续须合并/语义重建完整探针，保留当前新增3用例、实际超时及存储计数断言，并更新旧探针重复插入scope和storage替代测试的锚点、现有回调迁移。此前实际160退出或改名的整体逐断言还未完结，本轮不得核销MAIN-TEST-001。普通CI_PENDING；真实设备NOT_RUN，最终T14未执行。生产文件零修改、既有原用例零退役、原测试未削弱、未新增文件/平行验证体系。下一目标继续未闭合混合行为、实际完整探针合并和反向复验。

## 最近验收｜悬浮窗真实异常及资源生命周期闭合候选（CI_PASS 48956345829，设备NOT_RUN）

- 基线 64d0a12ff7bf87ee3e5d6b6e6285393ca77cfa5d，CI48955084330 SUCCESS 已核实；唯一授权候选 integration/five-candidates-20261211，Main 不操作。阅读 AGENTS.md 及服务/可视化/并发/异常/观测/测试规则；核对 MainActivity 启停与错误提示、FreedomApplication 唯一停止入口与归档接线、FloatingWindowService 完整生命周期、原混合T14退役路径。
- 请求桌面：全局运行停止仍由原runtime入口完成，HOME请求单次执行；抛RuntimeException时悬浮窗本地Toast明确运行已停止、桌面请求失败，原归档记录仅消费事实；无失败重启、额外全局停止、重试或模拟手势。成功事件仅称HOME已请求，不证明桌面实际前台。
- 窗口释放：先撤销当前Service的active/计时/动画/点击状态及持有引用，真实view撤销点击/触摸监听、可点击/聚焦并置GONE，再单次removeViewImmediate；正常返回才记录window.detached/WINDOW_REMOVED，未确认移除时保留失败事实及本地提示，不再无条件伪称成功，未有窗口也不伪造移除事实。物理移除失败后系统资源是否最终清理仍需真机验证，不能以本地失活或成功返回冒充设备实证。
- 解除AppOps监听失败明确提示与记录；权限回调在投递及执行时均验证原active实例，active在真实attach后、注册监听前建立，销毁即撤销，避免已销毁实例回调继续控制服务。窗口移除、监听解除、前台服务收尾采用同文件实际执行的try/finally独立阶段，super.onDestroy在finally；不以归档结果决定任何清理。无新增管理器、线程、队列、状态机、重试或业务门禁。未改手势可视化执行、原双击阈值、正常运行视觉及全局运行权威。
- 现有FloatingWindowContractTest增独立A05用例并登记：实际单次平台操作结果辅助函数与实际teardown阶段执行函数验证成功、HOME拒绝、移除异常、监听解除异常及后续独立清理顺序；反馈模型原代次停止/启动保护仍成立。JVM不实例化真实Android Service，不能证明真实窗口释放/Toast/系统HOME/权限回调行为。T14脚本移除归档专属成功分支但保留本地真实失败处理；未运行严格T14。本地完整编译未执行，CI_PENDING，Android真机NOT_RUN，不核销。
- 十一项自检：根因、职责、前置、依赖、副作用、重复、预留、防御源码核对；隔离、异常及软件闭环待CI，物理窗口及监听资源闭环待设备。下一目标混合测试逐断言等效保护；最终严格T14及五候选成果总闭合仍PENDING。

## 最近验收｜输入、消息事务与会话数据实际消费者收敛（CI_PASS 48955084330）

- 基线 ce23791a9197f85cc8ed8e535fb2b1d9e866a53d，CI48953948693 SUCCESS 已核实；唯一授权候选 integration/five-candidates-20261211，Main 不操作。阅读 AGENTS.md 及适用输入、AI安全、并发、通信、异常、观测与测试规则；反查 TextInput/InputExecution、消息事务及MessageParser/MessageVisualOcr、会话数据工厂、DataFact、宿主、测试与退役脚本。
- 输入：原宿主归档开始回调已可空、分段和终态实际UI需要保留；原执行层仍以空函数代替缺消费者，现沿原接口传实际可空回调，未安装不调用；不新增输入读取/等待/写入/前置条件，原InputResult、精确回读和取消/未确认分类保留；宿主UI失败不再跳过已有归档提交，归档仍实际可空且只构造需提交事实。
- 消息：原UI只消费既有normalProgressEvidence，常驻全量observe却构造非进展事实与归档专属phase/attempt/sample/page/window/row。原工厂独立可空UI与observe，复用唯一进展裁决；无实际归档时跳过非进展事实构造及专属字段提取，实际UI进展、共同任务/事务归属及已确认完成不变；真实归档存在时完整保留原进展与非进展事实、字段与源时点，两个消费者失败隔离。消息解析、OCR像素复用、数据对齐、发送前安全、持久化预约、独立收据、父事务回执均不改。保留共同MessageFact形状用于原消费者，最终物理剥离另证。
- 会话数据：现有ConversationData.forProcess由宿主可空接线；fact内部safe-call已惰性构造DataFact及task/dispatch摘要，失败/容量/过期事实与真实持久化状态更新分离。本次源码反查未确认同类无消费者加工根因，原实现保持，不把真实身份哈希/历史过期/存储状态当观测冗余。
- 增强原输入回读用例（空回调与进展回调失败仍保持原真实结果、写入/回读和等待数）；原消息worker测试覆盖无消费者、UI-only、双消费者及UI失败下真实生成/写入/发送/数据/父事务回执不退化，归档原字段断言不删。已有App反射InputExecution.enter JVM参数类型不变；消息原尾随observe回调保留，已核对已知生产/测试调用点。架构接线检查、既有变异反证及T14仅UI宿主替换适配；最终T14未运行，不认定物理删除成立。无本地完整编译/真机证据，CI_PENDING，NOT_RUN，不核销。
- 十一项自检：根因、职责、前置、依赖、副作用、重复、预留、防御源码核对；失败隔离、异常及闭环待CI。未新增管理器、线程、锁、队列、业务门禁或补偿机制。下一独立目标悬浮窗真实异常职责；混合测试逐断言保护、最终严格T14、候选成果及真机闭合保留。

## 最近验收｜AI 责任源、网络阶段反馈及归档加工收敛（CI_PASS 48953948693）

- 基线 819e109cbd9a825ee82d250e08365016530b12b6，CI48952234359 SUCCESS 已核实；唯一授权候选 integration/five-candidates-20261211，Main 不操作。核对 AGENTS.md、AI/并发/通信/异常/工程验证规则，AI 唯一工厂、生成、HTTP、返回元数据、宿主、普通及反射夹具、架构及T14脚本。
- 根因：原AI宿主UI与归档共用常驻消费者，导致无归档时仍计算wireDigest、上下文/消息数量、连接/读取限制展示字段、阶段和请求耗时、取消原因/最后阶段及元数据映射；网络阶段仍有实际UI进展需求，不能简单关闭全部回调。原唯一工厂改为实际可空UI/归档两个消费者，原真实源事实、共同安全摘要与原始scope保留，归档属性工厂仅实际归档存在时执行；实际HTTP阶段继续反馈，UI-only时不读归档时钟及不构造归档属性；两个回调异常相互隔离，源头事实分类保持原样（UNKNOWN不改NORMAL）。
- AI原结果AiResult.metadata含provider/model/usage/finish/内容状态/HTTP状态/脱敏请求ID等仍为现行返回合同，保留；未证明这些公开元数据可退役，不作生产删除。连接/读取超时、readBounded安全时钟、TLS、配置/取消复核、请求协议、输入输出安全、原重试/兜底及实际回复结果不改；无新线程、锁、管理器、业务条件或补偿。归档与UI均不存在时仍保留原不安装传输回调路径。
- 增强AiModelSystemTest既有两用例：UI-only保持相同生成及真实网络阶段、无归档时钟/属性；两消费者单独抛异常仍保持原结果及另一消费者事实；有归档字段与原阶段保护不删。App阻塞writer组合回归反射构造器迁移至实际六参数签名，原全部断言不改。现有架构检测及变异反证同步独立定位AI、runtime UI接线及网络属性；T14宿主仅UI接线适配。未本地编译、未运行最终严格T14；跨版本OCR真机、AI外部网络真机及其他设备事项仍NOT_RUN。CI_PENDING，不核销。
- 十一项自检：根因、职责、前置、依赖、副作用、重复、预留、防御源码核对；隔离、异常及完整闭环待CI。下一独立任务文本输入、消息及持久化无消费者加工；浮窗异常、混合断言等效、最终严格T14及五候选闭合保留。

## 最近验收｜OCR 插件性能载体按实际消费返回（CI_PASS 48952234359）

- 基线 8f7044b7bc7f7be162b2f3122b45931d14178597、CI48950030093 SUCCESS 已核实；授权候选 integration/five-candidates-20261211，Main 不操作。阅读 AGENTS.md 及本任务适用规则；反查 shared manager、AIDL detect/recognizeText、OcrResult extras、OcrPerformanceDiagnostics、插件service/relay、SDK结果计时、宿主解析、预览消费、签名许可与v1源复用记录。
- 裁决：性能数据有既有插件Android Log出口（含空结果）与结果extras独立传输出口；宿主只在实际归档时读取性能，业务读取真实文本、置信、bounds与quad，不依赖这些性能字段；recognizeText只消费字符串。不能以缺诊断pipe判断缺归档（pipe失败/繁忙时结果extras仍是独立证据），也不能用诊断关联ID推断旧调用者意图。
- 原v1可扩展Bundle增加单个可选EXTRA_INCLUDE_RESULT_PERFORMANCE偏好，宿主明确传 diagnosticSink != null；新插件对缺字段的旧detect调用维持true、旧插件忽略新增可选键；AIDL方法、Parcelable字段/顺序、版本、安全和兼容准入不变。两Binder入口复用同一原识别实现（原detect主体迁至同一binder私有detectInternal），仅实际要求时第一行复制性能Bundle，recognizeText不附加即丢弃的结果性能；每行quad、真实内容/失败/取消、模型/引擎/锁/期限/清理均不改。插件本地REQUEST_PERFORMANCE日志及SDK测量继续消费原有性能数据，不伪称整个插件不再加工性能。
- 架构接线检查及现有变异用例增加六项独立反证：宿主恒请求、旧默认改false、文本请求附加、无条件附加、删除本地性能日志、删除quad均阻断。原测试用例及断言不删；T14脚本适配新入口与字段退役及残留检查。严格T14尚未运行，既有T14脚本删除详细本地REQUEST_PERFORMANCE记录的语义需在最终退役复验中区分本地日志与归档专属载体，不以当前源码收敛代替该裁决。无全仓本地独立编译或跨版本真机结果，NOT_RUN。
- 十一项自检：根因、职责、前置、依赖、副作用、重复、预留、防御源码核对；失败隔离、异常及闭环待CI/跨版本IPC验证。新增键为旧调用者兼容所需的可选声明，不引入业务条件或额外控制机制。CI_PENDING；下一独立任务AI，后续输入/消息/持久化、浮窗异常、混合测试保护、T14及五候选总闭合均保留，不核销。

## 最近验收｜OCR 宿主终态反馈、跨进程诊断与归档消费者收敛（CI_PASS 48950030093）

- 基线 6cc290a6c28e14572a5b3c3351cef2e29831c2c7，CI48949045238 SUCCESS 已核实；唯一授权候选 integration/five-candidates-20261211，Main 不操作。核对 AGENTS.md、已有适用分片、OCR manager/host/channel、插件service/relay、宿主、消息OCR调用、相关普通/反射测试及T14脚本。
- 根因：原常驻OCR UI消费者使归档回调恒存在；即使归档不可用也建立诊断pipe、读取和转换性能extras、宿主文本诊断、生命周期投影并采集专属时间，且UI跟随归档传输异常。原唯一shared工厂分为UI终态和实际可空archive；原责任源只将真实识别终态交给UI，保持原结果/失败分类/任务身份；归档继续消费原完整责任源事实及诊断pipe，传输丢失是归档自身异常而非识别终态。实际archive缺失时不打开诊断pipe、不传诊断请求ID、不解析结果性能字段、不构造归档专属事件或采集专属耗时；宿主原共同身份校验保留，UI不构造ObservationCorrelation/Cycle。两个消费者异常隔离，无新增业务状态、门禁、重试、锁、线程、队列、IPC方法或协议字段。
- 插件本地Android Log及现有v1结果extras保留：本地诊断确有既有日志出口，不能把宿主无消费者直接等同于插件无消费者；结果extras可能有独立协议消费者，未证明所有接收方可退役，暂不改变跨版本合同及SDK计时。插件端返回性能载体的独立消费/协议核实仍PENDING，不宣称插件所有诊断计算已消失。原识别、裁剪、超时、Binder生命周期、图片和原生资源安全不改。
- 原OcrHostContractTest增强实际源事实分流函数反证：UI-only不执行归档专属工厂、终态原样交付、两消费者故障相互隔离、普通诊断仅归档；保留原断言，架构接线及变异反证、T14宿主剥离脚本适配。原反射manager构造器测试仅检查私有性，不固定参数；已核对当前已知相关调用点，未取得全仓独立本地反查/编译结果。CI_PENDING，真机NOT_RUN，严格T14未运行，不核销。
- 十一项自检：根因、职责、前置、依赖、副作用、重复、预留、防御源码核对；隔离、异常、完整闭环待CI。后续AI、文本输入/消息/持久化及浮窗异常、混合保护和五候选总闭合继续，保留独立插件载体疑项。

## 最近验收｜无障碍连接反馈与归档加工解耦（CI_PASS 48949045238）

- dc0e61cf CI48948541370 FAILURE：架构检测、双APK构建均通过；唯一报告失败为 App 组合测试 actualInputExecutionAndDiagnosticReadReturnWhileWriterValidationIsBlocked（job150550030806，RuntimeObservationContractTest.kt:1384，NoSuchMethodException）。原反射夹具仍调用已迁移的单参数 JVM install(Function1)，未跟随本轮双消费者真实入口。原位改为精确 install(Function0, Function1)，传 null UI callback 和真实 archive sink；保留原输入执行、阻塞writer、实际截图拒绝、回执及后续全部断言，不新增生产兼容层、不改变生产代码或工作流。原失败证据保留，修复提交待完整CI；此前漏查跨模块反射调用，现有该文件反射入口已复核。

- 基线 6dfc4aaa6a55ef29245108c608467122f916d96e；CI48947662985 SUCCESS 已核实；唯一候选 integration/five-candidates-20261211，Main 不操作。核对 AGENTS.md、既有适用规则、实际生产调用点与测试。
- 根因：原宿主为主页及悬浮窗连接刷新常驻安装全量 AccessibilityDiagnostic sink；即使 archive 不存在，也构造查询/截图等诊断事实、断连统计与溢出诊断快照。沿原安装入口将实际连接变化通知与可空归档消费者分离，实际连接/断连仍原时点通知 UI，原 archive 源事实先于 UI 捕获，消费异常隔离；无 archive 时诊断工厂不执行、断连不采样统计、事件溢出不生成额外快照。保留原事件计数、队列、丢弃规则、stats 权威查询、真实查询与截图返回、配置代次和授权；无新模块、线程、队列、重试或业务门禁。
- 增强原 AccessibilityDiagnosticsTest 与 AccessibilityEventDispatcherTest 用例，分别反证 UI-only 不构造归档事实、两消费者异常互不影响及有/无溢出快照时相同事件保留和实际计数；原测试登记、断言、规则及 workflow 不删减，架构接线检测、变异测试及 T14 退役脚本同步适配。
- 11项自检：根因、职责、前置、依赖、副作用、重复、预留、防御源码核对；隔离、异常和完整闭环待实际 CI。未执行本地 Android 编译或严格T14。CI_PENDING；真机 NOT_RUN；其他责任源（OCR、AI、输入、消息、持久化）剩余语义反查仍 PENDING，不核销；悬浮窗真实异常及混合保护留后续。

## 最近验收｜公共运行事实、UI 与归档消费者完整链路收敛（CI_PASS 48947662985）

- 唯一授权正式候选 integration/five-candidates-20261211，施工基线 8a87ddd2a0ef6be5667126ae4212f5d1dfdfa870，完整 CI48940103724 SUCCESS；Main 144cb8d5577200317901c64f8dab72d4ac5f18d0 不操作。完整阅读 AGENTS.md 及本次适用00/01/02/03/04/08/11/12/13/14/15、持续治理及业务回归规范。沿实际 runtime fact→宿主→UI/归档链核对；前一会话部分成果以远端实际源码为准。
- 根因：原通用回调在UI存在时仍加工归档专属历史上下文、手势请求属性、父事务关联等；纯归档等待事实仍求值，driver诊断仍生成UUID。原位将同一安装入口区分可空UI/普通归档/物理段归档消费者，宿主普通与段归档复用同一个可空映射；共享身份一次求值，UI只获得共同事实，归档专属字段在实际archiveSink存在后生成；仅实际归档消费者才采样原事件时间、复制原归属、构建历史上下文及归档投影。两消费者异常隔离。纯等待/driver诊断不投UI，缺归档时不求值等待供应者、不创建driver诊断ID、不进入receipt诊断锁；保留原driver故障归属、真实等待期限、动作回执/物理排空、原权威状态。拒绝动作事实直接复用已有根任务摘要，不重复哈希。不改业务、授权、安全门禁、调度/线程/锁/队列或状态所有权。
- 现有 RuntimeAuthorizationTest 两项增强：UI-only 实际调用证明等待供应者不执行、物理段回调缺席、源故障共同身份保留但历史/几何/归档字段缺席，实际动作与排空保持；双消费者反证两边异常不妨碍另一消费者，原归档字段、身份、回执及授权断言不删。架构门禁与原变异反证迁移至真实独立接线，保留源性质及可空归档保护，T14脚本宿主剥离接线改用明确UI-only入口。未新增测试用例名称或修改测试登记、规范及workflow。严格最终T14须在剩余语义及混合保护闭合后实测，当前不宣称T14_PASS。
- 十一项自检：根因、职责、前置、依赖、副作用、异常、重复、预留及防御的源码裁决见上；故障隔离与完整闭环的实际全量回归待CI。当前环境无可用本地Git/Android构建工作区，GitHub DNS失败，经授权接口构造候选；不伪报本地测试。CI_PENDING，真机NOT_RUN，高压PENDING。剩余其他源端无消费者加工语义反查仍须补齐；本次不处理浮窗两个catch、不退役混合测试、不核销父项、不合入Main。下一恢复点：核实本提交CI；失败只修复本链；继续独立语义剩余项、悬浮窗异常职责、逐断言保护、严格T14及五候选有效成果总闭合。

## 最近验收基线｜五候选返工：严格物理退役工程反证及治理裁决（2026-12-12）

- 仓库 ttiaogou/FRDM，授权正式候选 integration/five-candidates-20261211 固定生产基线 266e24ff1b6e8d69604ad232d4caab4a2a2624de，完整 [CI48928560403](https://github.com/ttiaogou/FRDM/actions/runs/48928560403) SUCCESS，CodeQL按原配置skipped；Main 144cb8d5577200317901c64f8dab72d4ac5f18d0 未授权合入，施工前候选ahead48/behind4，97文件差异，公共祖先42a6b3c7a9c598ab0034d257e9952c1b7d592e15。需在最终整合时保留Main独有四提交。
- 固定独立验证分支 audit/obs-strict-retirement-ui-20261212 @ 28ca827114cb532195fd3001becb87160df2d931；[最终CI48939061377](https://github.com/ttiaogou/FRDM/actions/runs/48939061377) 实际SUCCESS，job150519356724；[证据包16601368866](https://github.com/ttiaogou/FRDM/actions/runs/48939061377/artifacts/16601368866) 实际下载并检查。固定删除树不等于正式生产源修改；临时workflow及删除专属测试不得直接合入正式树。
- 严格T14工程实证：第一批133个Kotlin文件指定符号0残留；最终178个跟踪文本文件源码/资源/依赖指定符号0残留；49 Python unittest、487登记Gradle用例、架构准入、双APK构建、双Manifest及DEX/资源检查均成功，真实输出OBS_T14_PASS。App APK SHA256 48aa20152f324ba7888c97ebcdcce3fda9f2d688a1dd413a6e9fb7059a225e35（25个DEX）；OCR APK SHA256 391a507635adf2a19df8f879083126f296f412e8b75f79eb5a1d4fbc24d0ba59（11个DEX）。非正式APK交付。
- 原模块及专属调用退出的实际差异见 actual-deletion-full.patch：Observation、故障独立节点/截图、历史上下文、分段诊断、OCR pipe/wire/relay/计时、存储DataFact、AI归档属性、输入启动回调、消息归档阶段/样本字段、UI导出及资源。保留原业务读取/发送、实际授权、手势终态和物理槽排空、OCR权限/识别期限/资源与UI事实。正式候选仍保有观测能力。
- 测试差异（实际 final-retirement-evidence.json / mixed-test-assertion-diff.patch）：645→487，160退出或更名、2新增或更名；其中124 ObservationTest、13 RuntimeObservationContractTest、9 OCR UI、5 OCR host、3 AccessibilityQuery、3 RuntimePageObservation、2 AccessibilityDiagnostics、1 ConversationData改名；新增现有浮窗文件实际UI解析保护和存储真实持久化替代用例。整文件移除的13个宿主用例已有目标映射，但不能以目标名称存在/运行通过证明逐断言等效。9个OCR UI用例含真实生命周期及绑定释放组合保护，仍需核实。AI删除原connect/readTimeout记录断言后需以真实连接参数断言确认等效；GestureStandaloneTest两种模拟release终态在删除树中不再经诊断报告而同一physical.onResult(CANCELLED)，仅能证明保留逻辑结果，需核实负向失败边界；正式生产测试未修改/削弱。
- 具体反证缺口：删除树 FloatingWindowService.kt 原请求系统桌面、removeViewImmediate 两个catch移除归档报告后为空，需裁决真正异常处置和测试，不为去空分支改变UI生命周期；RuntimeFact仍含若干仅由归档消费的标量/派生（如obstruction、roundOutcome、waitLimitMs、parentTransactionId等需逐字段区分权威结果与专属投影），以及事件名/方法无消费者加工的语义反查。已去掉完整pageSnapshot、unknownEvent副本，不代表全部无消费者加工已闭合。指定符号扫描不证明未命名等效残留不存在。
- 原driverGate间歇回归：48930916737第一次失败，重跑job150497307608通过；独立复现48931784100未复现，原始根因未知，保留问题及证据，不以重跑覆盖原失败。原真机异常与现场不冒充修复。
- 核销范围仅限两个独立候选软件子项：RUN-AUDIT-01-CONSUME 与 MAIN-OBS-001-ADMISSION-LOCK，证据及固定SHA见唯一核销索引；父项 RUN-AUDIT-01、MAIN-OBS-001、MAIN-GESTURE-001、FLOAT-01、MAIN-TEST-001、ARCH-04 继续开放。子项编号本次按原父项稳定编号派生，非重复新问题。

### 十一项施工自检（工程与语义分别裁决）

| 项目 | 裁决及实际证据 |
|---|---|
| 1 根因 | 候选软件PASS：ef26e651原gate内复核真实reservation与槽清理；8862782e接纳CAS替代锁竞争伪报容量；其他真机/间歇根因未证实 |
| 2 职责 | 工程PASS：原运行/平台/手势/宿主/UI/归档边界与现有架构准入；剩余共享事实的生产消费者逐字段核实PENDING |
| 3 故障隔离 | 软件PASS：正式CI及实际发布锁占用组合反证，独立树归档模块/IPC退出；持续高压耗时和真实设备NOT_RUN |
| 4 前置条件 | 已审查差异内未增加业务准入、观测许可或重复查证门禁；保留真正权限/窗口/物理安全；完整五候选反查PENDING |
| 5 依赖方向 | 固定树工程PASS：178文本文件零指定残留、49架构回归、双Manifest/DEX通过；正式最终整合树待复核 |
| 6 副作用归属 | 软件证据支持原授权、物理槽、持久化、OCR资源所有者；混合测试实际持久化及物理回执差异仍待逐断言闭合 |
| 7 异常职责 | PARTIAL：回调异常、撤权、迟到结果、OCR取消/超时等现有回归成功；删除树浮窗两个空catch及设备异常处置待裁决 |
| 8 完整闭环 | T14固定树工程PASS；混合测试等效、剩余归档标量语义和五候选总账PENDING，不作整体PASS |
| 9 重复实现 | 已确认手势一次不可变总时长/端点复用、故障专属lane/归档加工删除；全仓未命名重复与无消费者加工PENDING |
| 10 预留设计 | 指定资源/空归档接口/IPC无残留；共享事实剩余字段/空异常分支待裁决 |
| 11 防御性编程 | 生产候选原位gate和接纳原子边界、无新增补偿队列/线程；CAS持续高压、独立删除树异常处理及最终五候选差异待复核 |

### 下一恢复点

1. 以完整差异逐断言核实13宿主、9 OCR UI、其他混合用例，补真正失去的行为保护而非重造诊断。审查剩余仅归档标量/空异常分支。任何需修改源/探针的事项集中修复，重跑严格T14，不削弱门禁。
2. 施工单位5：五候选 b17d4a59 / 38623eaa / ffafea53 / f66b4702 / f98ed758 的有效成果和共享契约逐符号闭合（95个差异文件/35共享文件为原审计口径，最终实际差异需更新）；对AI NORMAL→UNKNOWN、测试等效、跨分支新增消费者明确裁决。不能将本轮T14替代该总账。
3. 设备NOT_RUN：真实Android指针release/超时/迟到、运行停启与真实父子消费、节点/截图现场、OCR生命周期及实际识别、悬浮窗口/桌面启动/旋转权限；持续高压接纳CAS/堆/时耗未测。各独立缺口保留，不阻断独立软件证据记录。
4. Main合入必须另行明确授权。先核对Main独有提交、完成有效成果总闭合、在实际最终整合SHA重跑正常工作流与严格反证；不能把临时验证分支或临时workflow合入main。
5. 本次治理文档原子提交仅更新四件套，无生产/测试/工作流/规范变更。实际提交及远端CI以对应Git记录为准；历史专项记录已收敛至[固定原件](https://github.com/ttiaogou/FRDM/blob/266e24ff1b6e8d69604ad232d4caab4a2a2624de/docs/audits/AUDIT_CHECKPOINT.md)，下方其他独立未核实任务的记录原样保留，避免顺手改变未授权范围。

## 阶段性整合｜RUN-AUDIT-01 + Main OBS-07/UI-02（整合 CI_PASS / Main CI_PASS / 设备 NOT_RUN）

- 固定双方已通过基线：本专项 6ee4043d6a0d717c77441e19a3023681b93669fc CI48771087421 success；Main b32d76c668058a8ff4e7c9356e881538306cc28e CI48768627393 success；共同基线 5e50058895187de3402cc553ba4262ae266146c0。用户授权先整合冲突并验证，再合入Main，A4-02后续暂停。本次合并保留双方独立提交祖先，整合候选仅独立分支 integration/run-page-evidence-20261211，本专项原分支和Main均不修改。
- 已在原位置合并无障碍查询、运行层、事务、真实故障判定与原回归保护；Main独有文件直接使用固定SHA原blob（含悬浮/主页交互、手势可视化、原观测归档回归及私聊回归），旧悬浮资源按Main已批准退役。双方测试登记取并集，无删除测试。旧竞争业务回调异常即排除并交接的实现断言调整为明确异常、无错误交接、待实际归属明确后交接；预算/普通BUSY不撤销仍当前的旧事实，已确认超时持槽故障仍留证。真实拓扑/作用域丢失继续拒绝，普通内容变化不等价真实scope。原独立业务流程、动作安全、权限与时间约束保留。具体分批证据见本专项检查点。
- 用户明确确认通过并授权合入。整合验证提交2ffdb180fd90be61d39c2d3d341df9ec63742108，CI48773629511 completed/success：架构与源码准入、全模块行为回归、实际登记结果、真实编译边界反证、App/OCR APK构建签名、哈希验证及发布全部通过，CodeQL按配置skipped。测试登记Gradle 28文件570项（此前533项统计漏计OCR插件37项多套件用例，登记本身无遗漏）、Python 3文件48项，双方618项并集全部保留。合入前复核Main仍为b32d76c668058a8ff4e7c9356e881538306cc28e，整合候选领先43、落后0；本次正式候选仅恢复原Main workflow blob及原台账/检查点验证状态，生产、测试、测试登记及检测器与通过验证树一致。Main CI_PENDING，真机NOT_RUN；保留原专项/整合分支至Main验证完成，不核销T02、OBS、FLOAT等未结事项，不作为真机或正式APK验收。后续施工从最新Main基线继续A4-02剩余部分，不重做已通过项。

## UI-02 运行交互优化（专项 CI_PASS / 已授权整合 / Main CI_PENDING / 设备 NOT_RUN）
- 基线 `375b07c8d29fe64fb593ab5ac12ce1b4e8135f0c`；仅运行反馈、主页按压、悬浮胶囊、双击停止及旧悬浮导出退役。主页绿色竖线/黄色横线；悬浮增加目标前台绿色横线，复用原窗口读取结果，不以业务租约或节点完整性、观测日志判定，不新增平台查询、业务准入或调度。
- 胶囊 48×32dp，原 24dp 线条资源；贴边隐藏 37.5%，可见至少 28dp、图标居中；闲置 3 秒；600ms 双击，唤醒即第一击，拖动/取消清除点击对。停止复用唯一 runtime.stop 后请求系统 HOME；不承诺系统已实际切换。主页导出不变，悬浮专属 Intent、菜单、资源退役；不新增红色状态或启动失败文字。
- 原浮窗测试按新尺寸保持边界断言并增加点击对保护，RuntimePageObservationTest 增加真实窗口事实及节点独立性保护，原门禁仅登记新增的最小只读能力及悬浮停止入口，旧拒绝断言保留。专项 CI 48765310924 success（验证树 `0b6bec5cbb30d16efbac9543041a791db8070f4b` 相对正式候选 `42d40e9b3dd573e0b9badeeed40770d0db2057e4` 仅临时工作流触发分支不同）；架构、全模块测试及登记结果、编译边界、双 APK 构建、签名与发布通过，CodeQL 按配置跳过。用户授权整合前复核 Main 仍为原基线，无分叉；仅补本次验证记录，不引入临时工作流或其他任务变更。Main CI 待核验，设备 NOT_RUN，不核销 FLOAT-01；真机必须核实半隐藏首次点击、左右居中、按压、停止/桌面、前台颜色及窗口遮挡。

## OBS-07｜公共运行层与事务故障确认治理（候选 CI_PASS / 设备 NOT_RUN / Main 未授权）

- 固定基线 `5e50058895187de3402cc553ba4262ae266146c0`，基线 CI48665437697 success。仅操作已授权独立候选 `obs-07/p1-candidate-20261210`；Main 始终未改，最终验证树 `18ac101c4f6dbe37faaf1c11cdbf5b7e8d6e681a` 比基线领先9个提交、无分叉。本轮经 GitHub 授权接口施工，本地完整 Git 工作区/Android 构建环境因 DNS/工具缺口未建立；不以远端接口代替本地状态核验。
- P1：AB-F01 原查询拒绝及阶段信息保留、AB-F02 末次窗口复核平台异常不降级为正常 STALE、AB-F03 同一已超时查询仍实际持槽且新请求有现成合法性证据时确认故障，普通 BUSY/首次超时/中断/作用域不符不升级；原1500ms等待、物理排空、业务结果及取证槽隔离保留。CI48690112632、48692272682 success。
- P2：AB-F04 可视化结果区分成功、条件不足、取消、超时与异常；超时/异常走原 GestureResult.faultConfirmed，不绕过强制可视化、不改1000ms原期限及派发规则。CI48693053192 success。
- P3：AB-F05/F06/F07 在跨业务准入、轮次结果、通道释放原异常消费处补 CALLBACK_FAILED，不改变匹配、未知结果、交接及物理释放；正常拒绝/null/DEFERRED 不升级。CI48693769208 success。
- P4：C-F01 资料进入完成但原页已稳定确认、C-F02 返回动作完成但原页仍确认、C-F03 私聊稳定无位移故障仅已完成回执、C-F04 评论点击完成但原图未进入评论；原 MISSING/延期/重检/返回/阅读结果不改。CI48694657365 success。C-F05–08 未获准施工，排除。P5反证发现 C-F04 首次观察异图可能误报，已保留原动作窗口与位置、连续观察不符即不确认，不增采样/时间门禁；最终联合 CI48695912248 success。
- 验证：最终候选相对基线22个修改文件，生产12个（+222/-80，净+142）、测试8个（+606/-11）、登记及临时工作流2个（+16/-2）。无新增生产文件/模块/监控线程/时间阈值/补偿，无观测生产文件修改。Gradle 28文件、Python 3文件，明确登记 Gradle 用例488→502，新增14、删除0。架构测试和 source admission 及收尾步骤 success，任务 status 字段仍显示 in_progress 而 conclusion 与 workflow 均 success，保留接口不一致事实；全模块及实际登记结果、编译边界、双 APK、签名/哈希及发布 success，CodeQL skipped。产物主程序16479746786、配套OCR16479921504、测试报告16478803084，关联 SHA 均为最终验证树。
- 取证边界：源码核实 RuntimeFact→FreedomApplication→Observation.submit→Incident/独立节点与截图→导出；obs07DeclaredFaultReasonsUseExistingIncidentSceneAndExportContract 为13种原因码的受控真实归档组件回归，并非真机全链路。资料事务完整入口依赖 Android Looper，无直接新增 JVM 执行覆盖。真实平台查询/手势超时、回调异常、业务执行、节点/截图取得及用户导出 NOT_RUN；未证实根因修复，未核销。
- 待合入候选只在已验证树基础上恢复 Main 原工作流（与基线 blob 一致），并原位更新本检查点及台账；生产、测试、测试登记与通过 CI 的树完全一致，不为纯记录及触发条件恢复制造重复 CI。新交付准备提交本身无独立 CI；取得单独 Main 合入授权后，重新核验最新 Main、无冲突/保留有效变更、正常非强制整合，并核对 Main 实际 CI；真实设备及正式 APK 交付仍按第15节，不提前核销。临时分支在正式验证后清理。

## RUN-AUDIT-01｜T01最终裁决及T02-A1恢复检查点（2026-12-11）

- A6集中验收修正候选：基线7d8e72bb7ab5c1f5e77c56a2fde7e5e63faec33c CI48837127095 failure，架构48项1失败（原唯一入口检测识别Observation API内OutputStream两个write），Gradle实际XML共591项588通过3失败（NearbyPageTest.kt:724，ObservationTest.kt:1601，宿主测试编译器内联single多匹配）；双APK未执行。未知截断专项及其余未失败回归保持。原有节点编码的有界内存输出移至已存在ObservationCodec内部实现，API仅调用原sceneNodes流程及唯一submit，无新入口/文件/架构规则/容量变化，原超限异常及两个消费者仍共用原4MiB。附近测试原夹具类名短名却使用带点后缀、无实际人物行，修正为原生产类型语义和真实人物行，保留负向并补实际target拒绝。故障附件原XML仅报告NOT_AVAILABLE，不能据此认定磁盘故障；实际recent含排队/在途记录且采集线程空闲不等于持久化完成，复用既有测试的PENDING_PERSISTENCE过滤与processed检查，补真实源时间/关联及失败诊断，不削弱AVAILABLE、超限、原因/阶段及ZIP逐字节断言。宿主反射改精确签名和已存在pipeline.stats，清理复用该文件原worker等待方式并验证退出，不改生产映射。CI_PENDING、设备NOT_RUN；等待真实复验判定存储是否另有根因，A6/T02未核销，Main未改。
- A6第二次CI修正候选：基线87fc3a17e66e6833955ee17decb90000cfba9127，CI48849577494 completed/failure，架构和双APK构建签名通过，Groups 2–3日志仅报告app RuntimeObservationContractTest.hostPreservesReadFailureAndLocalNodeEvidence L86 ClassCastException（26项1失败），后续登记/真实编译反证及APK发布跳过。实际TextInput.enter使用OperationAuthorization.diagnosticWaitScope（业务/代次/根SHA-256/叶SHA-256）；测试传入private-messages/1/task，原inRound拒绝非法根摘要，不产生transactionId，ObservationCodec.validate对wait_phase=ENDED要求transactionId及requestId/actionId，故submit拒绝而强转Accepted失败。仅原位修正该测试夹具为真实格式，并验证run/root/leaf/request关联、显式断言Accepted并显示拒绝原因；原真实宿主转换、源原因阶段、实际持久化和ZIP导出、资源退出断言不变。生产、规范、检测、测试登记均不改；CI_PENDING，设备NOT_RUN，A6/T02未核销、Main未改。
- 实际动作目标与安全执行完整链路（T03/D17及同链D24）恢复点：固定基线c181d2da26b955593e2c8fa089ec3afec42ef5cf，CI48851141240 completed/success，实查架构、全模块回归、实际测试登记、真实非法跨模块访问编译反证、App/OCR APK构建签名及校验发布通过，CodeQL skipped，设备NOT_RUN。T02/A6累计软件候选通过，不等于设备验收或整体核销。用户批准按完整调用链一次闭合，非按批次编号。重新完整阅读AGENTS及00–15分片、持续治理及回归保护规则。固定SHA正向审计RuntimeTypes.PublicRuntime.submitAction/submitClosingNavigation→PublicRuntimeImpl.submit/PendingAction/actionGuardRejectionLocked/gestureGuard→GestureEngine.dispatch→AndroidGestureDispatcher→AccessibilityClient.validateActionWindow→FreedomAccessibilityService.Client.readCurrent/QueryAdmission→WindowQuery.validateWindow。当前首派发仍仅精确旧page/revision、真实窗口拓扑和实际轨迹/原授权区；几何请求未携可重定位业务目标，实际目标在相同修订下改变并不能由这些条件证明未变。普通内容修订不能直接当目标失效，但在独立目标证据未建立前不得删原freshEvidenceLocked。持续指针原拓扑/排空保护保留。GestureEngine.dispatch L120–143在自身锁内调用runtime守卫，不能简单塞入整树查询或可能等待业务锁的目标回调；需保持停止/取消、实际平台调用与回执语义、原有最终派发原子边界。普通refreshPage在未决预约期间明确BUSY，不能在守卫中递归调用；复用既有实际平台查询通道，不新增独立采集调度/线程/锁/补偿。固定SHA核查business/transactions全部20个生产Kotlin文件：四主业务直接消费位置DynamicBrowsingBusiness L184、NearbyBrowseBusiness L155/193/231、PrivateMessagesBusiness L418、ReceivedGreetingsBusiness L332；公共事务ConversationTransaction L251、ProfileTransaction L293/319、PersonalDynamicTransaction L167/254、DynamicReadingTransaction L382、MessageTransaction L727、Navigation L318–375/returnToComponent。私聊/招呼必须原选中行身份及相应badge/候选排他、附近人物标签和广告/视口、动态卡片与视口、资料来源/头像/身份相关区域、个人动态实际tab、阅读图片序号/评论控制、返回的实际来源与唯一关闭控件，不能以同坐标或同类ID代替同目标。统一导航已有纯定位能力需在原责任位置迁移，不复制。私聊locateSelectedRow消费traversal.selection，实际执行线程和业务同步边界需核查，不直接把现有任意回调搬入引擎锁。输入现有TextInput→runtime.operateEditor→WindowQuery.accessEditor独立按ID/class/bounds/目标窗口/可用/敏感祖先、刷新后原文本精确比较及最终写权；应保留，不重复实现。发送MessageTransaction L710–727实际两次input.matches及持久化dispatch reservation必须保留，最终手势独立目标确认不能替代原会话/消息基线/真实草稿/独立回执。对未派发结果只按真实原因清理预约并沿原重检，不能盲目重发；真实目标变化不能继续依赖未收到事件的旧样本。D24实际48限制在message/momo/MomoMessages.kt有效消息行rows.size>48返回TRUNCATED，是单一消息解析容量约束（不是48个独立限制），现有非消息行不占预算的回归保留；是否必要需依原消息解析、对齐、发送及数据消费者裁决，不强行算作手势窗口门禁。待完成：独立动作目标证据具体合同、平台有界读取与引擎锁/撤权原子性设计、所有上述实际消费者原位迁移、同修订目标变化/无关字段变化/真实异主/遮挡/撤权/未知结果/真实发送及双回执联合反证、D24剩余限制逐项归属及必要退役。现为只读源码审计恢复点，未修改生产/测试/规范/检测/工作流，未执行新测试；本地Git无法解析github.com，无完整本地工作区；未宣称全仓反向扫描完成（一次大批工具调用超限），设备NOT_RUN；T03未施工完成、不核销、不改Main。
- T03同链独立技术问题：最终派发验证期间的引擎同步锁与真实尝试事实治理候选。固定基线0f23602c87cc5dc3c9f966bee7a465da1855239e，CI48854865742 completed/success；AGENTS及00–15分片、持续治理/回归保护规则已重新完整读取。原GestureEngine.dispatch持engine lock调用runtime.gestureGuard，实际validateActionWindow为有界平台读，期间cancel/close被阻塞，且原validator.validate只在读前复核。原位将外部授权/平台只读验证移出engine lock，仍在原runtime最终授权边界内取得原engine lock，重新检查精确entry/segment/当前显示及取消，实际派发同时持有两个原有边界；engine其余回执/释放/取消/销毁路径不持engine lock回调runtime，禁止增加锁或线程。原GestureRequestGuard唯一合同以同步markAttempted标记实际调用，替换旧callback而非新增入口，runtime仅在engine真正进入平台调用时设置dispatchAttempted，拒绝不伪造动作；已尝试的false/异常仍沿原物理未知与排空合同，已接受才写dispatchTopologyRevision。原NOT_DISPATCHED取消原因从引擎真实状态确定，保留已派发未知/连续指针释放、可视化和安全门禁。B04原文件新增阻塞验证时取消/销毁及时返回、无晚派发/无虚假attempt/单次排空/下一合法动作、显示在验证中变化不得执行旧命令两用例；A03原reservedAction用例增加最终engine拒绝不撤当前证据反例，原接受派发仍限制证据与物理通道。原直接守卫夹具及B03/A03事务实际runtime假平台调用同步迁移marker，测试登记新增2项，其他保护不改。无业务流程/手势参数/观测/调度/规范/检测器/新文件变更。仍未完成D17业务语义目标重新定位及无关内容修订放行：原首派发精确page/revision保护保持；不得将锁治理误报为T03完整闭合。D24解析容量和其他限制仍待实际裁决，T04/T06未执行；本地DNS失败、无Gradle工作区，CI_PENDING，设备NOT_RUN，Main未改，不核销。
- T03/D17首派发实际目标重确认候选（基线e2fe771daa3e5d62a91bdceb9c67c06589fdbda3，CI48857430393 completed/success）：原提交合同强制消费业务所属纯定位回调，普通提交仍需原当前页/操作权；首派发退役原始全局内容revision相等门禁，保留同预约、原拓扑、精确当前授权，以既有动作查询槽内真实树采样及窗口遮挡复核取得新证据，业务原定位确认同目标和同几何范围，竞争主页面沿原裁决合同排除异主/未知，末次检查新采样revision及授权，实际派发仍经原engine及runtime边界。连续指针段沿原拓扑与实际尝试/排空合同，不重新启动业务识别。局部目标失败撤下旧页证据而不直接撤原租约或推进业务，沿原回执与重检恢复。四主业务和公共Conversation/Profile/PersonalDynamic/DynamicReading/Message/Navigation原位迁移；私聊回调消费绑定授权的不可变选中行，不在engine锁下调用业务锁；发送保留原真实草稿、会话消息基线、持久化预约、双回执及UNKNOWN不盲重发，末次复用原只读editor通道检查实际草稿，原生可验证行以新鲜原始投影比较，含不可独立重证的OCR/不透明消息行仍保守保留旧revision要求。未新增线程、独立调度、重试或授权入口。九项自检：替换根因门禁；职责原位；仅动作相关条件及新鲜性/排他/安全必要约束；业务依赖runtime合同、runtime依赖平台和engine，不反向依赖具体业务；回调只读、实际副作用仍由原责任源触发；已迁移列明生产调用链及回归夹具；复用原树/窗口/编辑器/竞争裁决/业务定位；无预留实现或新组件；不叠加普通动作旧revision门禁。A03新增firstDispatchUsesFreshTargetEvidenceInsteadOfOriginalContentRevision及reservedSendRechecksActualDraftThroughReadOnlyEditorOperation，既有回执/遮挡/撤权/连续段及事务回归适配合同。候选尚未实际执行CI，本地DNS失败且无完整Gradle工作区；设备NOT_RUN，Android非原子采样/派发及不可见像素变化、真实动作槽耗时须真机核查。不宣称整体核销；T04与D24剩余限制（含消息行48上限）及T06待完成，专项候选先互相整合验证后才考虑Main。
- T03/D17候选1d8df4f7056894ad9d3aac52214fb6fe4d0ad88a，CI48866192952 completed/success（架构、动作安全与业务回归、双APK构建及校验发布通过，CodeQL skipped）；软件验证通过，设备NOT_RUN，不核销。
- T04/S03及T05/D24同次完整施工候选：固定基线1d8df4f7056894ad9d3aac52214fb6fe4d0ad88a。原PublicRuntimeImpl.needsScheduledCaptureLocked把无当前页时的被动采集限制为执行结束或注册多个业务，退役执行中单业务禁止采集；原捕获单槽、共享完成、有界等待及未回执动作/editor互斥不变，已占用捕获槽不再由tick发起冗余计划刷新。原ensureSubscription.onEvent仅凭已核对平台revision去重，可能吞掉尚无对应当前页的恢复唤醒；去重要求已安装当前页覆盖该事件，原100ms合并、原退避、scope、真实异主及授权门禁保留。原MomoMessages.parse有效行48上限、ConversationData.reconcileLatest批次48、SendBaseline 48、ConversationCodec两个48读取限制同步退役；解析沿原完整结构及平台节点/深度/期限预算，数据层复用原MAX_MESSAGES=2000真实总容量，模型、接入、编码解码共用此内部常量（从ConversationState归位同模块模型；无新容量参数），8MiB实际编码、历史保留、任务容量、30条模型上下文、收据、未知发送、身份/顺序/唯一性均不变。MessageEvidence旧rowIndex<=511退役：实际消费者仅排序、等值、集合与键匹配，不按序号分配数组；保留非负、唯一性和原Int编码。新解码兼容原格式及旧记录，但新产生大于48行基线/大于511行号的记录可能不被旧版本接受，禁止以降级或清除数据掩盖此风险。A04新增reconciledStatusDoesNotConsumeNewPageWakeup、singleBusinessPassiveObservationDoesNotWaitForActiveDriver；原B消息解析测试新增completeMessageRangeIsNotTruncatedAtFortyEightRows；原B06数据测试新增largeVerifiedBatchAndSendBaselinesSurviveRestartWithoutDroppingRows；覆盖真实合法50行、旧行不能冒充新收据、51行后续基线、序号大于511的后缀、重启还原、超出真实容量拒绝且不改变数据。九项静态自检：直接修根因；调度/解析/数据各归原模块；退役业务数量、仅状态revision及无依据行数/索引门槛；原依赖方向和原读写所有权保持；现有单槽/调度/恢复/编解码及安全证据链复用；不另建组件、轮询、重试、管理器、补偿或预留分支；本次已生成生产及回归候选，CI_PENDING，不能宣称完整验收；原完整调用链的真实设备延迟/资源消耗、T01/T02/T03/T04/T05设备证据及T06多专项联合整合、全量剩余限制反向审查仍待核实。Main不改。
- T04/T05候选b00d2ded10ed0e5f3a006f631c6b207723dd8eab CI48869795381 completed/failure：Group1及app/OCR构建成功，Groups2–3 :message:testDebugUnitTest 45项1失败，MessageParserTest.clippingAndRowBudgetCannotProduceAConfirmedBody L290仍要求49个重复坐标行触发已批准退役的48上限；这是未同步迁移的旧数量断言，非已证明生产退化。原用例名、裁剪/深层/多正文歧义及无关节点保护均保留，仅将旧数量断言替换为真实BUDGET_NODES/DEPTH/TIME及截断节点的生产解析反证，均要求TRUNCATED、结构不完整、无已确认行；前次新建真实50个不重叠合法行正例仍保留。生产、容量、安全门禁、测试登记、架构规则、工作流不改。未取得完整后续模块测试结果，不冒充已通过；修复CI_PENDING，设备NOT_RUN，Main未改。

- A6余项收尾候选（用户批准四项统一施工）：固定基线0292b99b8fc8a70c7f06f2fea338c4a8bbc9cfb7 CI48830497369 completed/success（架构、全模块动作安全与业务回归、双APK构建签名发布，CodeQL skipped）；设备NOT_RUN。复核四主业务、原Navigation/PageTree/MessageInbox、Conversation/Profile/PersonalDynamic/DynamicReading、MomoMessages/Composer及input/runtime实际证据消费。退役MessageInbox无关class与行内非消费字段text整体拒绝、原重复list.truncated聚合门槛（保留raw子树/相关标记/候选/字段保护）；GreetingList原全树class限定到实际toolbar/list候选和原任意类搜索，行读取只要求真实命名字段/年龄候选文字；DynamicFeed首页身份只用实际home/selected tab/pager类型，原投影/卡片/外层列表及导航候选仍分别消费实际范围；NearbyPage原外层列表搜索仅遍历到已证明RecyclerView终端，不读行内类型裁决身份，人物/广告/导航必要类型和标签完整仍要求；Profile原ID搜索排除窗外字段，与实际profileId扫描范围一致。原PageTree通用原始类型/ID、任意结构候选与原子节点范围证明，DynamicReadingPage无唯一资源ID的作者头/列表及视频任意类型搜索，PersonalDynamic的原卡片几何/终止、MomoMessages/Composer实际相关字段、导航真实回执/租约/修订/遮挡、未知竞争入口仍有实际消费者，保留，不机械清除truncated/partialReason或预算；T03实际目标独立复核、T04调度、T05 48条限制不动。运行层原Success(truncated)→BUDGET_EXCEEDED兜底改为EVIDENCE_UNKNOWN+NODE_TRUNCATION_REASON_UNKNOWN，保留实际采样不授予新写权；原PageSnapshot携已知queryStage并复用在重复交付/既有截图现场转换，lastUnavailable单状态按reason/stage/boundary识别重复事实而原同reason回调去重保持。原普通PAGE_SNAPSHOT节点writer和故障/历史节点sceneNodes两个入口统一4MiB字节上限，在UTF-8写出时终止超限，不返回破损JSON；超限明确ATTACHMENT_BUDGET，与NODE_ENCODING_FAILED及源node_read/node_stage、正常PAGE_SNAPSHOT.reason/stage独立。无新增公开执行通道、独立采集/存储/补偿、时间或容量数值；原6MiB组合上限不变。按当前序列化字段名及ASCII固定状态计算，相比未编码这四字段，COMPLETE四项增加109B/节点（5000节点545000B≈0.52MiB），最长状态四项129B/节点（5000节点645000B≈0.62MiB），每条childGap按实际整数/原因编码另增，单槽示例81B；故新增元数据可能使原临界样本超限，不提高阈值、不隐去元数据。B05新增真实生产编码器临界大树与同形状metadata增量、普通节点和故障现场双入口真实超限、保留源原因/阶段以及有效附件逐字节ZIP反证；A04新增真实runtime未知截断不授权/保留事实/原恢复；原四业务及公共资料5个既有用例加相关/无关字段反证，原B05实际宿主转换用例增强源Partial/Rejected与输入事实真实入库导出。测试登记增2个，原保护保留。指定映射的反向复核完成候选；代码搜索仅默认分支、实际候选以固定SHA回读，不能冒充当前远端全仓逐文件重扫；设备/平台事件实际缺证原因、真实设备大样本及并行观测专项整合待T06独立验收。CI_PENDING：新用例未实际执行，未核销A6/T02，不提前T03，不改Main。

- A6遗留整树限制退役与真实原因传递首个候选：基线0f1d075b37379cac56c7856810cd9d09358c53c0 CI48827151565 completed/success（架构、全模块动作安全与业务回归、双APK构建签名发布，CodeQL按配置跳过）；设备NOT_RUN。原MomoMessages/Composer/runtime.operateEditor完整链退役非候选节点class全局完整门槛；真实稳定BUDGET_FIELD且raw结构、所有ID及实际字段截断仍必需；会话标题候选class、唯一列表class及原消息列表全部相关class、实际editor/send class及文本标签分别保持证据充分，真实平台重验/安全祖先/写权/逐段读回/两次独立回执不变。WindowQuery原targetOrBudgetFailure及输入层粗粒度映射退役：实际已证实窗口/目标/敏感祖先不匹配保持TARGET_LOST；读取预算、节点refresh失败、未证实scope变化及遮挡不冒充目标丢失；EditorOutcome.Rejected与InputResult保留可知readReason/queryStage，经原INPUT_RESULT结构化字段交给原宿主与观测，可能已写UNKNOWN、精确租约/当前页/物理槽/最终派发/内容冲突及不可重放保护不改。原故障/普通节点场景宿主转换及原sceneNodes编码补齐四字段实际读取状态和直接childGaps的起止槽/真实原因；不新增采集、导出入口、反向控制、容量或隐私例外；原4MiB附件上限保留，新增元数据对接近上限样本的影响待真机/大样本验证。强化原A04消息解析/runtime编辑器及B01实际消息worker/composer、A03输入回读、B05节点编码共6个具名用例；新增A03实际TextInput刷新失败正反例、B05实际宿主转换与输入观测记录回归，同原测试登记，无新文件/规则/状态机/补偿。原所有调用者仍执行全仓CI；不机械删除truncated/partialReason/全局修订，因原始采集、诊断导出、未知结构/候选排他和实际写权仍消费；残余各业务/子事务范围限制、runtime Success(truncated)旧兜底真实原因及同轮联合反证仍须复核，平台不能定位具体变化组件不推断。真实源回调UNKNOWN及设备实际执行仍待T03/T06，观察系统并行专项整合冲突独立核对。CI_PENDING，设备NOT_RUN，不宣称A6/T02核销，不改Main。

- 四大主业务准入与排他判定候选（原A5成果映射）。上一公共子事务候选ea3951a03239dbdd0363f83c2ce32ce9acbb7de9 CI48824694775 completed/success（架构、全模块动作安全与业务回归、双APK构建签名及发布；CodeQL按配置跳过），设备NOT_RUN。固定该通过提交为本轮基线，继续原授权分支。四业务实际入口和消费者统一检查：原MessageInbox工作区分离身份与行数据，完整行消费保持默认原门禁，私聊主准入/返回/招呼目的地仅用原工作区结构及相关选中标签；已完成轮次但行数据不足用既有ADMISSION_IDLE表示已知归属无新工作裁决，明确招呼选中证据才返回INBOX_OTHER_TAB_CONFIRMED；真实父页返回后原子结果消费不因无关行文字阻断，未读、历史补查、行选择和数据保护不变。GreetingList原toolbar标题和唯一列表结构归位workspace，matches/backControl独立于行读取；相关行文本不足仍不生成行或底部结论。DynamicFeed/NearbyPage原入口仅在真实稳定BUDGET_FIELD、全部raw子槽、ID/class及真实选中类别文字完整时消费局部证据；动态/附近以实际相反选中类别正向证据排他，不把截断标签或仅首页ID当排除；动态视口投影仅要求原投影行的实际点击文字，附近原广告识别相关文字未知保留Advertisement(null)禁止不明遮挡区域动作，原人物目标标签、原导航控制标签及真实几何保护保留。三个主业务原刷新接受Success/Partial后仍要求精确已安装当前页及原匹配/动作门禁；已授权子页不得冷启动自行取得主权。无运行层/手势/配置/持久化合同、公开入口、补偿、预算及检测器变更；原四个现有登记用例强化稳定字段证据、正向/明确异类/未知结构标签/修订变化、行缺证不伪造未读/目标及广告遮挡。仍未证明的结构缺失、真实异主、未知竞争入口一律保持UNKNOWN或原拒绝；全四业务真实平台联合交接/设备行为及后续A6遗留限制退役和真实原因传播待验证。CI_PENDING、设备NOT_RUN、不核销T02、不改Main。

- 上一输入与发送完整链修正提交4c4fe5d1e88ae6bba9bfe13c0dcbabcc396ef2a7 CI48821846385 completed/success（架构、全模块安全与业务回归、双APK构建签名及发布；CodeQL按配置跳过），软件验证通过、设备NOT_RUN。公共子事务剩余证据消费候选（A4-03/A4-05/A4-06成果映射）：原ChatSurface.peerAvatar在原消息解析已经证明真实同根入站行后只消费PageTree几何，不要求列表外文字；原ProfileTransaction两独立到达观察只消费资料归属，绑定本次实际窗口后ID读取仍要求全部潜在候选完整；PersonalDynamic原已确认父页面上的tab识别只消费原tab相关标签与结构。原DynamicReadingPage在真实稳定BUDGET_FIELD且raw结构/ID/class完整、既有独立页面类型正向证明时，相关内容缺证不再抹除已证明类型/关闭几何；只读ReadingSurface保留readingEvidenceComplete=false，不产出未证实阅读位置/视口/正文/评论/进展。原DynamicReadingTransaction以同一事实供叶授权归属、实际到达、阅读准备/进展及返回；缺证不建计划、不提交阅读手势、不确认未知图序/评论结果，原已运行阅读预算到期可经原双采样真实返回；未确认评论结果如实失败，原实际动作及返回安全不改。强化原A03聊天身份/头像几何（无关文字、正文缺证、失效反例）与B03实际详情worker（未准备不得动作、恢复后原预算到期即使索引缺证仍安全返回）原同用例保护，无新文件/公开入口/检测/补偿/预算参数。未知消息行正文不产出原消息行，资料潜在身份冲突/相关tab/真实列表终止及raw结构缺证继续阻断对应动作，不跨入A5主业务准入、T03实际动作独立复核或T05容量裁决。CI_PENDING、设备NOT_RUN，未核销T02；完整联合回归及余项复核待CI。

- 用户批准按独立技术问题及完整调用链施工（原A4-04/A4-05相关映射）。固定基线1e1e444fc9ba3d17d55c7dfcbaea51ddaefaf0ba CI48812944715 success；第七批CI已通过。输入与发送链候选：原MomoComposer仅在稳定BUDGET_FIELD、实际文字截断、全部raw子槽及ID/class证据完整时消费相关编辑器结构，发送按钮仍要求自身标签完整及原唯一同父几何/类型/可用保护；原TextInput仅消费已安装且当前的同一Partial，局部缺证UNAVAILABLE而非TARGET_LOST；原runtime.operateEditor以原精确授权/快照及raw编辑器唯一性和实际平台重验为门禁，保留遮挡/祖先/真实文本精确比较、物理槽及最终派发。原输入逐段核验、会话最新身份及消息数据、发送前持久化预约和两次独立回执不改。A04新增真实runtime正反例；B01新增composer及实际消息worker经原TextInput和真实runtime编辑器守卫、模拟平台输入/动作回执的回归；共新增3个具名用例，无新文件/公共入口/观测实现/补偿或时间参数。未知raw结构/ID、相关正文/标签不放行；真实目标与真机平台调用仍待独立T03及设备验收。CI_PENDING、设备NOT_RUN；Main未授权不改，不核销T02。后续按公共子事务余项、四主业务准入排他、退役及真实原因闭合组织，不重做已完成编号。
- 输入与发送链首次CI 48817893244 completed/failure：实际XML汇总29套件587项、586通过、1失败；新增composer与实际消息worker局部输入/发送独立回执回归均通过，TextInput 15项通过。唯一失败RuntimePageObservationTest.installedPartialEditorRetainsExactAuthorityAndRawCandidateCoverage L1138实际返回EditorOutcome.Text而断言比较两个普通class实例；非运行层拒绝，实际文字尚需字段断言确认。原位修正同用例两处对象相等断言，分别验证返回类型及value精确等于draft；其他负向保护与生产代码、登记、检测不变。原首次失败证据保留，后续CI_PENDING、设备NOT_RUN，T02未核销。

- A4-03第七批候选：第六批公共机制和实际消费者按同一调用链续接，不按编号额外拆分。基线860c2ceda49fccce86ac9524e8d0f52b2131e21c CI48809381347 success，Main 42a6b3c7a9c5不改。原MomoMessages唯一scan改为消费真实稳定BUDGET_FIELD且全raw结构、ID/class覆盖明确的采样，聊天标题、列表末端和原消息行的相关文字分别证明；无关列表外文字截断不阻断真实行解析，相关正文缺失仍原TRUNCATED不产出行，禁止将截断标题当身份。原MessageTransaction接入第六批叶证据合同，原frame及handBack消费已安装真实Partial，原当前性、身份、最新位置、数据准入、输入/发送及独立回执保护不改。Profile原可见非保护身份/标签范围保留、非可见文字不参与，个人动态tab范围独立检查，原raw卡片结构及终止文字完整性不降级。DynamicReadingPage原raw扫描对同类字段局部缺失仅要求实际结构与相关文字；视频几何独立，图片索引/计数/评论和普通详情列表仍需实际相关文本。A04和B03各新增1用例（真实解析与原详情事务刷新/返回），原测试断言保留，登记更新。已知限制：实际缺失raw结构/未知ID仍不可假定排他，输入组件、消息发送闭环仍需A4-04/05，主业务排他A5；未完成A4-03全量反证及联合回归，不核销；CI_PENDING、设备NOT_RUN。
- A4-03第六批候选（基线878a8573cb1ee5e935b8bba7f18d70d49542b398 CI48804573956 success；Main 42a6b3c7a9c5不改）：原RuntimeTransaction增加唯一只读confirmsScopedPage合同，已有叶事务用原来源/目的页面判定供原acceptPage评估，非准入、非动作许可；锁外计算后原scope/revision/epoch/叶权重检、异主未知/竞争冲突/真实交接原门禁保留，叶回调失败沿原失败事实。Conversation/Profile/PersonalDynamic/DynamicReading接入原source与实际动作预约后的目标判定；Profile只读结构确认和原ID读取区分，已确认资料返回的几何不依赖无关文字，选中标签文字未知仍拒绝，身份采集/滚动/动态选项原规则不改。Navigation原回退结构和控件只消费几何，原来源/目的及双独立采样不变；PersonalDynamic与DynamicReading原单次refresh接受已安装且仍当前的真实Partial，原局部几何/阅读时序不变。A04新增精确叶权、无证明/竞争未知/真实异主及复制页保护；B03新增真实runtime+实际动态子事务+原PersonalFeed解析+唯一GestureGuard的局部来源实际提交回归。原所有用例保留，登记37/33。限制：主业务未知排他仍安全阻断（真实四主业务对于raw缺失未必能排除竞争）；消息子事务、chatSurface与动态详情raw完整性和相关局部字段、输入等仍须A4-04/A4-05及A5迁移，不能把本批当作全部子页闭合。无新增文件、状态所有者、补偿、旁路或手势算法修改；860c2ceda49f CI48809381347 completed/success、设备NOT_RUN、不核销T02、不合入Main。
- A4-03第五批候选：原运行层唯一acceptPage/installPageLocked接纳稳定且真实局部限制的Partial候选，保留原Partial和源原因，根/冷启必须唯一正向入口且其他入口明确排除，已有子权不重裁父准入，未证明部分子页仍只读；原精确对象/租约/修订/物理门禁不变。四主业务缺证走原ADMISSION_EVIDENCE_UNKNOWN；原必需资源ID的全raw覆盖可证明缺席，不以无匹配冒充排除；私聊原workspace只在不需要文本的非列表非选中标题节点容许明确字段截断，实际私聊fresh及Navigation接受已安装当前部分证据。输入仍保留原完整性限制待A4-04，其他主业务部分正向与子页面当前用途尚待迁移。A04新增1项生产runtime根准入/当前性/未知/异主交接回归，原断言保留，旧假业务夹具按UNKNOWN合同表达部分未知。 同批补齐原ConversationEntry选中行/头像的纯几何消费，在已确认来源且结构/ID/class完整时仅容许明确无关文本截断，资料身份等文本消费者保持原限制。编辑器真实当前但相关证据未迁移返回UNAVAILABLE而非TARGET_LOST。新增B01真实私聊准入与字段正反例、A03真实原选中行/头像几何反例；累计新增3个具名用例。 基线28fb9d0567bdde9290247833bb64c9fd1c707c8d CI48800339250 success，Main 42a6b3c7a9c5不改。候选e3dde75dfebf CI48803024652 failure（架构、App/OCR构建成功；runtime 70项中1项失败，发布skipped）。返工：原RuntimePageObservationTest.admittedDriverCanConsumeLocalWorkWithoutFreshPageButCannotAuthorizeFromOldEvidence在旧夹具无条件返回null，部分采样被新合同解释成正向准入，导致未进入无当前页的原保护路径；仅按既有Consumer同一合同将该夹具的部分页判定改为ADMISSION_EVIDENCE_UNKNOWN，原全部断言、等待、旧页拒绝、续接、释放、准入次数及实际生产代码不改。返工878a8573cb1e CI48804573956 completed/success（架构、动作安全及业务闭环、双APK构建发布通过，CodeQL skipped）、设备NOT_RUN；A4-03剩余子页面当前用途及A4-04～06/A5/A6/T03～06待，不核销T02。
- A4-03第四批（基线6f5bda585434444796b6337a639d7c805c57e201 CI48794114364 success；Main 42a6b3c7a9c5不改）：按用户批准重新排序，先公共运行层真实证据消费及归属/写权合同，随后A4-04输入与实际目标、A4-05公共会话/资料/动态/消息、A4-06联合回归、A5四主业务、A6退役与真实原因导出；T01设备待、T03目标独立复核、T04采集调度延迟、T05 48行、T06联合整合设备。源码确认freshEvidenceLocked的partialReason==null与唯一非空page安装点重复；原位移除此重复谓词，仅精确已安装对象及原live scope/revision判断不变。原acceptCompletePage/installCompletePage仍只接纳完整候选，未退役安装限制、写权未放宽。四主业务admissionRejection目前部分页未普遍实现充分排他/UNKNOWN，不能把Partial直接安装后让通用写权被旧消费者使用。原Navigation五次同一readObservation循环分离当前页确认与脱离写权的事实消费，部分事实仅真实局部原因+已记录revision不变+现有授权仍有效，调用者原范围解析负责充分性；ProfileTransaction在已确认访问并执行原上滑后的身份采集实际使用readFact产出IdRead，仍同窗口、更高版本、原profileSurface/profileId；不从部分事实授子权/手势/返回，原回退重检与独立返回保留。A03新增真实PublicRuntimeImpl+原Navigation+原ProfileId消费回归，原15项不变、登记16；实际完整ProfileTransaction真机闭环待。后续必须在原统一候选裁决中同步迁移四主业务的正向/未知/排他及实际当前用途消费、证明原单页安装资格与动作门禁再退役原完整安装限制，不能以readFact替代操作闭合或增补偿/白名单。候选28fb9d0567bd CI48800339250 completed/success、设备NOT_RUN、不核销T02、不合入Main。
- A4-03第三批（基线ca87644dbbb7ea20b1f22a2e0cde6ba7701caefc CI48790255289 success；Main 42a6b3c7a9c5不改）：复核PageTree实际下游PersonalFeed.matches/read、ProfileId原父子/兄弟字段、ConversationEntry原同一对象、Navigation.read/confirmed/return及DynamicContent原raw行与遮挡搜索。第二批过滤结构可读不证明raw几何完整；PersonalFeed在Partial时原目标列表raw子树必须已证明完整，身份匹配独立保留。原唯一dynamicObstacles在实际已证明的独立可见控件处仍停止并扣除原边界；对仍须遍历的raw分支若直接结构未证明完整则返回null，不把未知冒充无障碍或真实遮挡。原DynamicFeed两调用点仅适配同一现有公共函数的未知结果（主业务既有完整页门禁及全部规则不变）；不另建区域计算器或新增补偿。B03原DynamicReadingTest新增personalListSeparatesFilteredIdentityFromRawGeometryCoverage，真实个人动态fixture+采样元数据覆盖独立已切断控件、未知隐藏控件子树、列表内缺证，身份均保留且后两种不产出几何；原31项不改、登记32项。现有Runtime仅安装Success，freshEvidenceLocked仍要求对象同一且partialReason==null，Navigation确认及写权均不消费Partial；后续实际业务局部证据消费须在原授权与真实目标复核合同下裁决，不伪造Success或新授权。A4-03仍未完全闭合，A4-04～06/A5/A6待，候选6f5bda585434 CI48794114364 completed/success（架构、动作安全/业务闭环、双APK构建与发布，CodeQL skipped）；设备NOT_RUN、不核销T02、不合入Main。
- A4-03第二批（基线6371939860e509fa075074052f78df1359c8a413 CI48786619724 success；Main 42a6b3c7a9c5不改）：固定候选核对PageTree原Navigation返回控制/真实到达、ConversationEntry头像及行/ChatSurface同根头像、ProfileShell/Surface/Id/Viewport/Tab等消费者。ProfileId直接读取原父节点兄弟顺序及图标class/ID，不能笼统豁免原节点字段。原PageTree.read仅在真实目标活动窗口、记录revision一致、已知局部限制、所有相关节点直接结构及使用字段完整且至少一个原已排除password/editable根有真实已记录直接遗漏时读取脱离平台的结构事实；保留editable根原位置但不可操作，password根不进入entries，两者class/ID及受保护文本必须有明确证据。普通分支缺证、未记录缺失、真实STALE及未知字段拒绝；未将任意深层缺证或时间变化泛化为已证明无关。复用Navigation/MessageInbox原相同局部原因枚举判断，无新增文件、采集、状态、补偿、公开执行能力。原完整树分支、资料身份/真实排他、重复控制、Navigation.read仅Success且当前页、返回两次独立回读及物理写权均保留。A03原PublicTransactionTest新增pageTreePreservesOnlyProvenExcludedDescendantOmissions，覆盖真实保护分支/身份/返回、原editable不可操作、普通分支/未知原因/字段/STALE及冲突/异主反例；登记14→15，候选ca87644dbbb7 CI48790255289 completed/success（架构、动作安全/业务闭环、双APK构建与发布；CodeQL skipped）。业务实际接收Partial及完整新鲜执行/归属合同、A4-03余项、A4-04～06/A5/A6仍待；设备NOT_RUN、不核销T02、不合入Main。
- A4-03第一批（基线f3ee3b72f6d4fd807d4643b8461cf03c092c2a1f CI48782484688 success，Main 42a6b3c7a9c5不改）：固定源码复核原PageTree.read、backControl、Navigation.read/confirmed/returnToComponent、MessageInbox.messageInboxWorkspace，及原私聊Inbox/PrivateMessagesBusiness、招呼返回/交接、ConversationTransaction、ProfileTransaction、PersonalDynamicTransaction、DynamicReadingPage消费。原Navigation.read五次新鲜读取统一PAGE_MATCH_UNCONFIRMED，现只在原结束事实位置消费最后一次实际结果，区分Rejected/Partial及真实枚举/固定stage、成功采样但指纹不匹配、匹配但当前性未确认；原5次、500–700ms、返回null、授权及独立结果确认不变，不新增观测、共享等待者不升级平台故障。原MessageInbox扫描已按password/editable排除分支；在已记录采样修订一致、真实窗口条件、已知结构/字段/预算限制且实际缺失仅位于原排除且不在列表内的分支，所有相关节点直接结构/四字段完整、原列表raw子树完整时，允许只读结构判定；原唯一列表、多独立锚点及招呼负向证据保持。任意可见/不可见普通分支缺证、列表内缺证、时间变化/未知、未证明排除范围仍拒绝。完整页原分支等效；不改主业务、既有授权/写权/返回到达、原Runtime仍不安装Partial。原A03 PublicTransactionTest新增inboxWorkspaceIgnoresOnlyProvenExcludedBranchOmissions（独立真实scope判定及反例）与navigationReadPreservesLastActualFailureWithoutPromotingPartial（真实运行授权、原导航消费注入的实际读取结果、五次、非故障、部分不得进入确认）；登记12→14、Gradle572→574、Python48不变。未将PageTree所有消费者放宽，因为原各调用方仍有全域唯一性、目标身份、负向排除与实际操作当前性要求；后续A4-03逐相关范围裁决，不以单个组件存在替代排他/归属；本轮仅第一批，业务实际使用Partial的完整新鲜执行与归属合同、A4-04/05、A5及A6导出待，候选6371939860e5 CI48786619724 completed/success（架构、动作安全/业务闭环、双APK构建及发布成功，CodeQL skipped），设备NOT_RUN，不核销T02、不合入Main。

- A4-02第四批（基线5a2cda075cd92b7721969563215da29e16a12342 CI48779709181 success，Main 42a6b3c7a9c5不改）：原PageSnapshot由既有采样/最终检查/交付revision推导sampledRevisionsUnchanged三态，false=实际记录不等，null=证据未记录，true=各已规定检查相等；不等价原子采样、任一相关局部范围覆盖、当前窗口归属或权限，不新增状态/平台访问/公开执行接口。原capturePageOnce已验证同一真实目标窗口且scope/topology/epoch成立的Partial经reportUnavailable处理时，原NOT_TARGET可实际来自NodeCapture遗漏外包/窗子节点（非实际目标窗口拒绝），以前与Rejected(NOT_TARGET)同样撤销之前仍当前的accepted page；现仅原已核实Partial且记录revision不变时，将该原因按局部限制走既有当前证据保留/再次scope复核路径，实际Rejected、当前性未知或失效仍沿原拒绝，不从Partial安装/发布/授予操作权、旧租约/原写权及物理门禁不变、不改变故障语义/去重/重检。现有A04新增stableLocalTargetOmissionDoesNotWithdrawAcceptedPageOrGrantPartialAuthority（实际PublicRuntimeImpl+原Gateway模拟、真实局部ChildGap、相关范围唯一与全树未知、既有当前页不被撤销、Partial不得授权及分发、同原因实际窗口拒绝仍撤销、缺revision未知），原4处采样/共享回归增强三态断言，登记34→35，Gradle合计571→572，Python 48不变。无新增文件/协调器/补偿或规范/检测修改。消费资格技术裁决：实际业务可基于已采样相关范围作结构判断；已记录内容修订变化时仅历史事实，未知不冒充稳定；即使局部完整及记录revision不变仍需原授权/实际页面确认，不允许通过局部事实写入或跨业务交接。A4-03须在原PageTree/Navigation/MessageInbox相关判断中实际应用并逐个证明相关范围，不机械删除whole-tree门禁；A4-04/05、A5主业务、A6原判定退役和导出闭合仍待。候选f3ee3b72f6d4 CI48782484688 completed/success（架构、全模块行为、双APK构建与发布；CodeQL skipped），A4-02软件阶段完成，真机NOT_RUN；不核销T02，不合入Main。

- A4-02第三批（基线474bacdac3d1b5b65169583192b71aad9739d89b CI48776970811 success，Main 42a6b3c7a9c5不改）：原readCurrent普通内容修订形成Partial却无阶段，旧diagnostic把所有NODE_SNAPSHOT Partial归为TREE_TRAVERSAL；原runtime.reject保留原Rejected但reportUnavailable仅枚举导致RuntimeFact/原宿主事件丢失源queryStage。现原Partial带可空queryStage、真实树限制/最终查询限制、窗口复核及POST_READ_CONTENT分别记录，既有聚合原因保持，未记录阶段不猜测。原RuntimeFact复用已有上报路径携真实stage及pageReadBoundary（INITIAL_WINDOW/NODE_SNAPSHOT/FINAL_PAGE_CHECK/CAPTURE_ADMISSION），原宿主映射至ObservationRecord.stage及page_read_boundary；已有故障节点scene nodeStage可消费Partial真实阶段。原候选及交付仅内容修订的Partial分别记录实际失败阶段，非写权。原局部BUSY/预算保留旧有效页、共享等待4500ms、scope/epoch/物理及归属保护、故障条件/记录次数/回调去重不变，未新增观测生产文件/采集/状态/补偿；已有真实stage不同的故障仍经原Incident证据签名区分。原AccessibilityQueryTest/RuntimePageObservationTest/RuntimeObservationContractTest/ObservationTest增强预算、实际源返回及fact/接收和ZIP组件回归，测试登记不变（571 Gradle；48 Python）；宿主接线静态核实，App回归按原受控映射，非真机整链。共享等待独有queryStage仍仅返回调用方（不把等待者超时冒充供给故障）；后续实际消费者原因/未知、局部证据消费资格及A6导出完整性（childGaps/字段级证据尚未编码）、真实设备待验。候选5a2cda075cd9 CI48779709181 completed/success、设备NOT_RUN，不核销T02、不合入Main。

- A4-02第二批（从已合入且CI_PASS的Main 42a6b3c7a9c598ab0034d257e9952c1b7d592e15 / CI48774650532 success恢复，原专项分支work/run-page-evidence-20261210为Main祖先，正常快进新候选；整合2ffdb180fd90 CI48773629511 success；双方成果完整继承）：固定源码复核NodeCapture.read原子节点缺失只记整树ReadBudget.reason，先发生BUDGET_FIELD可掩盖后续具体NODE_UNAVAILABLE/NOT_TARGET/STALE及节点数/深度/时间限制。现原ReadBudget.visit从Boolean原位替换为本次准确ReadRejection?（null=允许；整树reason、issueCount、详细/粗粒度语义、节点/深度/时间和字段预算均不改），原全部调用点WindowQuery根与NodeCapture子遍历适配，旧方法无兼容层。NodeSnapshot内不可变ChildGap记录原父节点直接遗漏槽位的范围及原实际阻断原因；单个未取得节点记录单槽，停止遍历只记录一条未尝试尾部范围，不按报告childCount分配额外对象，无新增平台访问、遍历、缓存、状态所有者或观测通道。STALE仅实际读当前性复核未通过，不推断具体节点消失、人工变化或超时根因；无原始槽位原因仍未知。字段截断、其他分支缺证、完整范围不相互污染。已有聚合truncated/partialReason、原真实窗口/授权/写权/业务流程不改。A04原访问预算用例等效强化为准确本次拒绝，新增directChildOmissionReasonsStayLocalDespiteEarlierAggregateLimit（混合原因、范围/超大尾部、不可变、健全兄弟、未知兼容），原登记21→22，Gradle合计570→571（含OCR多套件37项），测试仍在原文件。该JVM测试验证预算及不可变证据契约，实际Android节点取得/缺失和实际事件关联仍需真机。候选474bacdac3d1 CI48776970811 completed/success、设备NOT_RUN；A4-02下一步：明确原RuntimeFact/宿主现有queryStage丢失边界与局部证据消费资格，A4-03～06/A5/A6尚未完成；不宣称局部证据自动拥有当前写权、不核销T02、不合入Main。

- 用户明确授权将本次技术延期事项、T01最终裁决及T02-A1只读审计成果同步至原临时分支 work/run-page-evidence-20261210，防止长上下文中断丢失恢复点。代码审计基线 9ad770318e5ce8f3baba0489173b5b7424c816b2；C5 CI48712923433 success（架构、全模块登记回归、真实编译反证、App/OCR APK构建签名上传通过，CodeQL skipped）；远端Main 375b07c8d29fe64fb593ab5ac12ce1b4e8135f0c，未整合。此提交仅原检查点和台账，无生产/测试/规范/检测器变更；设备NOT_RUN，不核销。不将历史CI_PENDING标签视为当前状态。
- 全部延期任务映射：T01=D22（查询期限与共享交付，软件设计治理结束、设备待验）；T02=D02/D04（全局内容修订与局部页面证据消费，A1审计中）；T03=D17（真实动作目标独立重确认，待专项）；T04=S03衍生的被动采集/调度延迟（待专项）；T05=D24（剩余不合理限制和遗留退役，待专项）；T06（最终联合回归、与Main三方语义冲突审计及授权整合、真机验收，待执行）。原D01–D30证据及未决事项保持，不能以部分批次通过替代全量核销。
- T01 C6最终技术裁决：保留普通轻量50ms、业务外层1500ms、故障整树独立1500ms及共享等待者4500ms；原业务整树内部重复1500ms已退役。4500ms不再解释为三个底层期限之和，而是原同步完成契约的有界等待，招呼roundOutcomeOnHandoff→commitRound→persist→storage.save及事务通知仍可能延迟结果；禁止无界get、取消共享、提前交付未确认归属页、额外线程/补偿。硬期限完全耗尽而必要真实复核未完成时返回超时，物理槽排空后释放；仅期限内合法复核的Partial可交付，不增时间裕量、缓存或迟到回填。C1–C5已有CI验证，具体数值未证实；不再扩大T01源码施工。
- T01设备待验V01普通50ms读取失败频率，V02复杂页1500ms实际耗时，V03共享4500ms是否正常业务触发，V04超时后恢复，V05停止/重启代次隔离，V06交接/存储实际阻塞。PAGE_CAPTURE_WAIT_DEADLINE已在原Rejected.queryStage区分，尚未证明完整传至最终观测导出；保留取证缺口，不改观测。既有真机异常记录不是这些期限的唯一根因证明。
- T02目标：不是限制局部业务读取节点树数量，也不是增减5000节点/64层/4096字符、50/1500/4500ms；而是治理已取得局部事实被无关全局内容修订或整树截断否决，及证据不足被误作目标不存在。平台继续唯一事实供给，runtime继续唯一页面/授权状态所有者，业务负责解释自身所需证据。区分历史采样事实、当前性、相关范围完整性、页面归属、业务结果及真实操作许可；普通内容版本变化不等于整个页面身份变更，但拓扑不变不能证明旧节点仍当前，不得直接以拓扑版本替换写权的全局修订校验。
- A1源码证据：accessibility/service/FreedomAccessibilityService.onAccessibilityEvent及Client.readCurrent已有windowRevision/windowTopologyRevision分离，NODE_SNAPSHOT同拓扑内容修订可为Partial(STALE)；runtime/control/PublicRuntimeImpl.freshEvidenceLocked L480–487绑定原page对象、完整性、作用域与windowRevision；currentPageStatus/availablePageStatus、admit、authorizeChild/completeChild、acceptCompletePage、operateEditor、capturePage、gestureCoordinates和首段动作使用各自必要当前证据。连续手势原拓扑隔离保留，D17具体动作重定位归T03。T01候选只读交接/同步完成及真实撤权保护不改。
- A1节点语义：accessibility/capture/NodeCapture.kt L57–110 的truncated=budget.issueCount!=issuesBefore||children.size!=childCount，后代读取问题/字段超限可上传播，根截断不表示所有分支无效，也不能证明已取得属性均完整；NodeSnapshot已有originalChildCount/indexInParent/depth。Partial(STALE)可能混合多个采样时刻，不能当完整当前页。A2/A3先明确真实scope、原始修订、局部属性与子树完整性表达，不新建节点管理器、白名单、缓存或并行采集。
- A1消费者与边界：私聊PrivateMessagesBusiness.drive/Inbox.read/messageInboxWorkspace：正向未读、行属性、主体结构为候选，保留未读边界、昵称唯一、历史任务不存在及清除、真实返回和授权；招呼ReceivedGreetingsBusiness.execute/GreetingList.read：同样保留标记缺失/已读、底部、历史目标、成功人数/持久化；动态DynamicBrowsingBusiness.advance/DynamicFeed.homePager/read：主体、导航分类、局部卡片事实为候选，保留唯一性、遮挡/安全区域及结果；附近NearbyBrowseBusiness.execute/NearbyPage.read/matches/advertisement/target：主体、人及广告存在为候选，广告缺失不能直接认定消失，保留关闭结果、目标、滑动区域及返回。
- A1公共子事务：transactions/navigation/Navigation.PageTree.read L64–90拒绝任意部分/截断，readExistingOrFresh/read/confirmed/returnToComponent分别是准备、独立取样、到达及来源/目的排他证明，不能机械放宽；ConversationTransaction.chatSurface/matchesOrigin/matchesMessageTarget分离聊天主体、联系人/窗口/锚点和写入，ProfileTransaction.profileShell/profileSurface/profileId分离主体与身份唯一/冲突，PersonalDynamicTransaction.PersonalFeed.matches/read、DynamicReadingPage/DynamicReadingTransaction分离主体/内容/实际动作、列表结束/加载；DynamicText.count已有脱离当前页的独立像素只读OCR，不重复施工。message/momo/MomoMessages.chatPageStructure/parse全树拒绝与消息ObservationStatus.PARTIAL不同；MessageVisualOcr.complete及MessageTransaction保留会话/行归属、方向、对齐、发送及独立回执，不能把节点部分证据直接认定为完整消息历史。input/api/TextInput.access将Partial映射TARGET_LOST，属明确失败分类缺陷；复用InputExecution现有UNAVAILABLE→READ_UNAVAILABLE/未确认写入UNKNOWN、真实取消/目标失效语义，不放宽编辑器写权。App宿主RuntimeFact/故障证据按原采样及关联留存，与业务控制分离；不改观测。
- A1续审中断恢复（用户确认局部页面变化不应导致快照失败）：文档基线861f5baafe6ab0b2a4cb79248ac05e6bb2530ea5 CI48718070069 success，生产基线仍9ad770318e5c。快照采集成功、相关范围完整、事实当前性、操作许可必须区分，局部内容变化不应抹去合法已采样事实，不将历史事实冒充当前目标，不改变原节点数量及期限。
- 固定SHA Git树未截断，共147个.kt/.java文件，其中测试28、生产119；按模块反向核查已成功返回核心模块以外82文件及核心37文件中的13文件（共95文件的源码引用定位，不等于95文件全部语义审计完成）。AI、conversation数据/存储、reading、gesture全部23生产文件、OCR宿主/API/plugin、App UI和observation独立组件无直接PageSnapshot/NodeSnapshot/PageAccess/CaptureRuntime等核心页面符号命中；App FreedomApplication是唯一该批直接命中，既有RuntimeFact及故障截图精确关联，不改观测。核心已返回批次：accessibility全部9文件、DynamicBrowsingBusiness、DynamicFeed、NearbyBrowseBusiness、message/separation/ContentSeparation。最后发起的12文件批次未完整返回，不计完成；继续时从NearbyPage、Inbox、PrivateMessagesBusiness、GreetingConfiguration、GreetingList、ReceivedGreetingsBusiness、TextInput、InputExecution、MessageParser、MessageVisualOcr、MomoMessages、RuntimeTypes开始，再覆盖PublicRuntimeImpl及11个transactions文件（实际以Git树剩余差集为准，共24核心文件）。此前A1关键调用链已有语义证据，不重复无意义读取；符号筛查仅辅助，需核对实际消费语义。
- 关联测试批次读取12个文件，但输出截断，不能宣称逐断言闭合。已得到明确证据：RuntimeAuthorizationTest.conflictingAdmissionsAndChangedEvidenceNeverGrantOwnership/closingNavigationRetainsOnlyDeclaredContinuationAndCompletesOnFreshDestination/reservedActionDoesNotWithdrawPageFactButActualDispatchAndWriteChannelRemainProtected/screenshotRequiresAuthenticCurrentPageAndRevocationInvalidatesCapture保护授权、真实当前目标及来源；MessageParserTest.rejectsWrongApplicationDuplicateListAndPartialObservation/completeLargeChatPageIsNotTruncatedAgainByTheParser保护完整与唯一性，completeOcrReuseRequiresExactFreshPixelsAndScope保护独立像素；PublicTransactionTest.completeLargePageRetainsNavigationAndComposerEvidence/chatIdentityIsIndependentOfComposerAndActualLatestEvidence明确旧整页拒绝断言；MessageTransactionTest.generationUsesCurrentAuthorizationNotCurrentConversationPage/generatedDraftSurvivesDecorationChangesWithoutRepeatedModelClaimOrAlignment已保护生成与页面解耦，latestReliablePartialTextCanReplyDespiteEarlierUnreadMediaOrUnqualifiedContent/changedProjectionCannotReuseModelDraftAndPartialTextCannotConfirmSend区分消息内容部分证据与真实回执；DynamicFeedTest.admissionDoesNotRequireTextCardsOrScrollability/homeIdentityDoesNotDependOnNavigationOrListUsability/nearbyNavigationUsesCurrentUnobstructedTab；NearbyPageTest.advertisementRequiresIndependentCloseAndActualDisappearance/incompleteOrForeignEvidenceCannotAdmit；PrivateMessagesBusinessTest.admissionUsesIndependentWorkspaceFingerprintsNotRowCompleteness/readBoundaryImmediatelyReversesEvenAtStartup/directionEvidenceNeverProvesHistoricalCoverage/completeHistorySearchClearsAbsentVisitLocatorsAndRetainsAmbiguousRecords/localUnavailableRowsDoNotBlockOtherRowsOrNextViewport；GreetingListTest.historicalRowsAreReadAndActivityDoesNotUseGreetingClock。后续逐项查看完整测试体、保留真实安全/业务断言、只在已批准新证据合同下替换旧粗粒度实现断言；补核RuntimePageObservationTest、AccessibilityQueryTest、TextInputTest、DynamicReadingTest及其他关联测试的完整断言和台账。A1仍未闭合，不进A2施工。
- A1第二轮（固定生产9ad770318e5ce8f3baba0489173b5b7424c816b2，文档起点0425f43dc5f87cecbf004108757a6f9c3e09bfa1，CI48720518027 success）：原余24核心文件全部成功返回源码。具体为NearbyPage、Inbox、PrivateMessagesBusiness、GreetingConfiguration、GreetingList、ReceivedGreetingsBusiness、TextInput、InputExecution、MessageParser、MessageVisualOcr、MomoMessages、RuntimeTypes、PublicRuntimeImpl、transactions的ConversationTransaction、DynamicContent、DynamicReadingPage、DynamicReadingTransaction、DynamicText、PersonalDynamicTransaction、MessageTransaction、MomoComposer、MessageInbox、Navigation、ProfileTransaction。固定SHA树与原95定位合计覆盖119生产文件的获取/引用定位；较大文件采用关联方法上下文摘取，部分输出有截断，不能宣称119逐文件全语义完成。GreetingConfiguration L32–61仅配置偏好读写，无页面消费，排除本项施工。
- A1私聊：MessageInbox.messageInboxWorkspace L40–51拒绝任意partial/truncated；Inbox.read L146–160先检测已归属未读，L211–219缺marker在full时判READ，L105–110 readBoundary=!hasPrivateUnread、top/bottom及昵称唯一均依赖完整证明。PrivateMessagesBusiness.Traversal.observe L102–118、next L165–200、historical L241–252、drive L488–494表明正向未读可独立保留，但未读缺失、重复/唯一性、完整历史覆盖与清理不得从缺证推出；已确认普通无未读边界立即转向的原规则不改。相关范围未知必须与真正否定区分，不擅加稳定采样次数或改变原遍历。
- A1招呼：GreetingList.read L103–106整树拒绝，L142–166 marker缺失→READ、preview无可点击/编辑后代、L168–182推荐区遮挡、loading与unresolvedRows均需其相关范围完备；ReceivedGreetingsBusiness.confirmBottom L277–285、execute L385–403、locate L414–419分别消费独立底部、加载/未决、单行目标和唯一性。不得将缺失行当已读、无加载或完成；计数、历史/持久化不变。NearbyPage.listRoot L21–43整树拒绝；advertisement L109–142的null是缺失证明，未确认广告结构返回Advertisement(null)；unobstructed L93–94及read L166–195消费广告几何。必须区分广告存在、未知、真实消失，不能直接让null代表未知并放开点击/滑动。
- A1公共事务：Navigation.PageTree.read L64–90任意truncated使树不可用；readExistingOrFresh L185–193与read L195–205用途不同，返回L350–376需来源/目的排他及独立确认。ConversationTransaction L42–49、L230–237选择行/头像同对象且同父归属；L270–294要求真实latest后授权消息。ProfileTransaction.profileShell L19–32主体与ID独立，profileId L58–104唯一/冲突；L319–324 tab==null或count<=10会结束动态阶段，若以后局部消费，未知tab不能直接等价确认无需浏览。PersonalDynamicTransaction L166–178未知页不算返回，保留独立真实父页与结果。DynamicContent L46–57否定性子节点结构/遮挡，DynamicReadingPage L49–59全树拒绝及首页排除，L142–156列表/遮挡/终点；DynamicReadingTransaction L100–106、L240–242、L335–371区分准备与当前动作，DynamicText.count已消费独立采样像素，不重复施工。
- A1消息及输入：MomoMessages.chatPageStructure L109–115与parse L148–159整树拒绝，parse L183–190另有48消息行上限，属独立原限制，不擅改，需T05裁决而非本次节点数量治理。MessageParser.structureComplete L151–157的内容部分不等于页面结构缺证。MessageVisualOcr.complete L44–60仍同时校验调用者/页当前性及真实截图；仅历史像素可保留不等于最新消息、对齐、回执成立。MessageTransaction.frame L400–459刷新只取Success，解析/对齐前后全局current、真实scope/directChat/atLatest、独立发送回执分开治理；MomoComposer.resolve L19–67整体截断拒绝，编辑器/发送组件唯一及同父归属不能放开。TextInput.access L103–123 Partial→TARGET_LOST；InputExecution L56–65已有UNAVAILABLE→READ_UNAVAILABLE（未写）/UNKNOWN（未确认写后），L102–128明确拒绝与未验证结果区分。后续只纠正证据不足分类，不引入额外读取、写入或自动重发。
- A1运行层：RuntimeTypes.PageSnapshot L28–38只有全局windowRevision及partialReason；PageEvidence L259–267只有isPageCurrent，不能表达某个相关范围的已采样事实或完整性。PublicRuntimeImpl.freshEvidenceLocked L480–488绑定page对象/完整/连接配置/全局修订；currentPageStatus L1648–1659另受物理写入影响，availablePageStatus L1664–1669另受预约影响；L1535–1546首段全局修订与续段拓扑隔离、L1561–1566编辑器及L1797–1801新派发保护不可机械放宽。保留真实撤权、scope/epoch、候选交接、T01共享时限与物理排空，不将所有现有isPageCurrent调用机械替换。A2必须先按用途逐项裁决，并把D17真实目标复核留T03。
- A1测试本轮逐体核对23个重点方法（A04 runtime5/查询5，A03输入4，B03动态4/附近2，B01私聊3），均在原TEST-OWNERSHIP-LEDGER.json相应归属中。A04 admittedDriverCanConsumeLocalWorkWithoutFreshPageButCannotAuthorizeFromOldEvidence、contentChangeBeforeNodeReadDoesNotInvalidateNewlySampledEvidence、contentChangeAfterNodeReadPreservesDetachedEvidenceWithoutWriteAuthority、contentChangeDuringNodeReadReturnsReadOnlyPartialEvidence、sharedPartialDeliveryPreservesContentChangesButRejectsRealScopeLoss保留旧证据无写权、真scope撤权/普通修订事实保留；查询exactNodeBudgetIsCompleteButExtraAttemptIsExplicitlyPartial、depthAndMonotonicTimeLimitsRejectFurtherTraversal、businessTreeUsesEnclosingDeadlineAndRetainsStructuralBudget、captureRetainsPurposeSpecificTargetRevisionContract、nodeTextRequiresExplicitRequestAndExcludesSensitiveInputs保留预算、真实授权与隐私。A03 requiresActualReadbackEvenWhenWriteAccepted、targetLossAndUnknownWriteNeverTriggerAnotherWrite、unknownReadAfterAcceptedWriteDeclaresFaultButInitialUnavailableDoesNot、postWriteBusyStopsInputWithoutAnotherWrite保留真实回读/不重写，尚缺直接TextInput.refreshPage Partial映射回归。B01 directionEvidenceNeverProvesHistoricalCoverage、readBoundaryImmediatelyReversesEvenAtStartup、completeHistorySearchClearsAbsentVisitLocatorsAndRetainsAmbiguousRecords；B03 detailIdentitySurvivesUnavailableControlsAndRejectsBareContainers、detachedReadingPreparationSurvivesContentInvalidationWithoutAuthorizingOldPage、nativeTextUsesNoCaptureOrOcrAndUnknownDoesNotBecomeZero、personalTabCountAndTerminalMarkersAreScopedToTheActualList、advertisementRequiresIndependentCloseAndActualDisappearance、incompleteOrForeignEvidenceCannotAdmit。部分旧断言同时包含任意partial拒绝与真实业务安全，未来仅在批准证据合同后分解前者，不删有效断言；本轮无测试修改、无新CI执行/设备验证。
- A1第三轮：生产固定9ad770318e5ce8f3baba0489173b5b7424c816b2；文档起点e50305cb9affb584dc4bcdefc8bc326e2d3ca390，实际CI48744476295 success；Main 375b07c8d29fe64fb593ab5ac12ce1b4e8135f0c未改。核实AGENTS、第0及相关分片，继续原D02/D04，不改生产、测试、规范、检测或工作流。原119生产文件获取覆盖不重新计数。
- 运行层采集/交付完整方法：PublicRuntimeImpl L856–952 refreshPage/validateCompleteDeliveryLocked/validatePartialDeliveryLocked，独立共享物理占用及4500ms期限保持；已合法采样Success可能因同步通知后全局修订改变被整体Rejected(STALE)，而Partial在同真实scope/topology下可交付；区别历史事实与当前发布/操作能力，不撤销T01安全保护。L953–1088 capturePageOnce先/末次真实窗口复核、采样scope/epoch、物理写区间及原partial reason必须保留；L1091–1177 acceptCompletePage完整候选以now==sampled、epoch、租约与注册一致作权威前提，异主候选先撤旧可用页，锁外业务轮次回调，复核后同锁清旧权安装新页；已有收尾连续操作唯一例外不扩大。L1179–1251 recipients/publish/reportUnavailable区分叶事务/交接空分发、局部预算失败与真实撤权；只读事实能留存不等于可发布为当前页。
- 授权副作用：PublicRuntimeImpl L1255–1327 admit对全部注册主业务同一页评估，null=可准入、ADMISSION_IDLE=匹配但不启动，matchingPages>1拒绝，锁外回调后重新检查同页/注册/代次；现有拒绝字符串并未表达不匹配与证据不足的独立结果。若A2允许相关范围证据，不能把未知竞争业务当确定排除，冷启动仍需唯一真实主归属，异主确认仍需正向且足够排他证明，不新增第二准入。L1329–1364 authorizeChild仅直接当前叶父权、无物理未决、精确pageVersion、合法唯一子事务，入栈并按文本需求失效/分发；不是重新准入。L1366–1416 completeChild实际returnedToParent要求当前版本，锁内returning暂停写权、锁外父回调、失败保留子权、真实代次/帧复核后才归还；父回调期间已完成业务数据不应被无关页面修订回滚。L1553–1647 operateEditor真实页对象、唯一ID/类型/几何/敏感祖先及写权复核，最终guard占物理槽，Accepted/Unknown失效并待物理排空；L1676–1713 capturePage以availablePageStatus准入、捕获期间及返回后仍依原全局current，后置STALE关闭图像，后续需区分合法取得的历史像素与当前裁剪/行归属。L1715–1767坐标与动作区域仍需真实宿主和当前安全范围。D17目标重确认留T03，不用拓扑替代所有写权复核。
- 调用点/业务副作用：固定SHA核对10个主/子事务执行文件的runtime.currentPage/refreshPage/isPageCurrent/authorizeChild/completeChild/release/gestureCoordinates/submitAction等实际引用位置。PrivateMessagesBusiness L425–576真实返回+已完成子结果后clearVisit，历史清理另需完整覆盖；L504–515 locateSelectedRow缺证会撤仅从未派发的未绑定新visit并reposition/defer，未来未知不能直接等价目标消失；L518–560先rememberVisit，再昵称唯一缓存绑定/真实Profile回调bindVisit+rememberIdentity，再授子权。ReceivedGreetingsBusiness L194–276 begin/finish/roundOutcomeOnHandoff/close涉及持久化开始、关闭和真实目的页；L334–447真实返回、NO_REPLY仅清访问、已发送或已完成由commitRound对账后计数，失去存储回执读取既有轮次；L409–439先保存访问意图再授子权，未授仅撤新意图。DynamicBrowsingBusiness L100–258动作排空/新版本才消耗原调度槽，真实子返回才计槽，期限到不要求成功阅读，目标回调null与empty语义需保持；NearbyBrowseBusiness L77–242广告关闭后独立消失/未知、目标几何重认、实际子返回、收尾续段及deadline均不改。Navigation、Conversation、Profile、PersonalDynamic、DynamicReading、MessageTransaction各实际父子调用点保留真实源/目的和结果证明，相关准备事实不得强制证明无关完整树；精确目标执行治理仍留T03。
- 消息/OCR/存储链：MessageTransaction L90–139 newOutgoing只认新稳定OUTGOING、准确文本hash、原tail后缀与唯一身份；L186–272 bindObservation先scope/directChat/atLatest/真实消息列表/状态，未知方向只截不可靠前缀；L350–491 frame三次有界重检，仅Success，解析前/后、align前/后全局current。MessageVisualOcr.complete L30–155 capturePage取得独立像素后仍在逐行识别前后和最终依callerCurrent+isPageCurrent，全局修订可使合法OCR事实走failedBatch(STALE)清空行；必须分离已采样像素/行事实与最新会话、顺序及写权，旧像素不能冒充当前像素，原识别预算、真实授权、像素和scope重用规则保持。frame的reconcileLatest有持久化副作用，align后页面失效不撤销已存真实数据，但不允许旧结果直接充当独立回执；当前已有recognitionSource与admitted复用，不增加缓存或重复对齐。
- 数据层完整关键方法：ConversationData L127–343唯一进程所有者、persist先storage.save后loaded发布，失败清loaded待真实磁盘重读；state读入口可能执行已存在的崩溃恢复及期限清理，不能称所有数据读取无副作用。rememberVisit先写意图，bindVisit禁止换联系人，clearVisit只移访问义务不删历史/任务/回执，rememberIdentity独立于任务及历史；commitRound CAS校验scope/轮次/精确visit/真实COMPLETED任务并原子保存轮次与清访问。L344–570 reconcileLatest核对单批、唯一行索引、无外部永久ID、已知方向/独立预览、时间顺序、唯一有序重叠/锚点；可能分配local ID、替换latestChain及persist，且对已验证等价continuation复用。禁止把树范围未知、缺行、顺序不明当真实完整尾部交给data，不把页面条件迁入数据owner；现有数据保护不改。固定SHA仍有48行边界（parser及data）及firstContactCountSelectsIncomingAcrossOutgoingAndShortVisibleRange保护真实可见短范围（5提示、3已见入站）业务语义，不能因T02擅自改变原计数，也不可把采集缺证当真实短范围；与Main实际并行业务差异留T06裁决，48限制仍留T05。
- 发送与恢复副作用：MessageTransaction L496–639已存在完成/未知/失败原任务判定，已确认存储上下文AI仅要求真实授权而非实时页面，enqueue/claim/prepare只一次；L640–799先持久化草稿、前置重新验证projection/baseline、真实editor逐段输入并保存历史已读前缀；发送前确认完整输入，reserveDispatch写SEND_UNKNOWN后再次实际校验，只有明确NOT_DISPATCHED才撤预约，任何可能派发的不确定不重发。L813–863 verifySend每次独立fresh+OCR，空编辑器、新稳定发送行、原精确尾部和两不同版本匹配后confirm；recover仅只读验证，不重放；L905–921真实same-page父归还及已算结果幂等续交。ConversationData L572–909 enqueue/claim/prepare/recordInputProgress/reserveDispatch/confirm/confirmNotDispatched/failBeforeDispatch完整核查：canonical去重、原claim、文本hash及基线、唯一receipt/行、持久化状态机、旧未知保持；EncryptedConversationStorage L16–105 AES-GCM AtomicFile同步写入和真实解密回读，非独立数据库或新存储。不增加写回/回滚/补偿；授权与数据权威职责不混装。
- 间接接线：FreedomApplication L157–201、L253–276核对唯一ConversationData、TextInput、MessageTransaction/CaptureRuntime、四主业务注册、父子工厂及唯一runtime gestureGuard宿主；业务数据回调/观测仅现有事实接线，观测专项不改。外围82文件的间接回调/类型别名逐文件零遗漏反证仍未闭合。
- 测试逐体核对本轮106个新增（RuntimeAuthorizationTest 12、MessageParserTest 10、MessageTransactionTest 14、PublicTransactionTest 11、DynamicFeedTest 7、GreetingListTest 11、ConversationDataTest 17、AccessibilityQueryTest 13、TextInputTest 11）；与上一轮23共129，固定原TEST-OWNERSHIP-LEDGER.json 13个直接相关文件登记299项，全部核对名称无缺失。严格口径为已回读方法体并核对重点断言/部分夹具，未执行新CI或设备验证；独立辅助夹具/其他非重点断言仍需随施工映射核验。5文件用例体全部覆盖：MessageTransactionTest14、PublicTransactionTest11、GreetingListTest11、AccessibilityQueryTest18、TextInputTest15。特别保留真实冲突/授权/父子返回、可用只读事实与写权分离、独立OCR像素、AI一次请求、历史持久化/未知发送、输入回读与隐私、预算/物理排空、真实业务计数；旧整树拒绝混合断言仅待批准A2/A3合同后逐项分解，不删业务保护。
- 测试恢复位置（均固定SHA源码行范围，避免重复）：本轮RuntimeAuthorizationTest L408–588/636–755/944–990/1283–1412/1476–1569；MessageParserTest L51–110/121–158/245–278/321–431/792–818；MessageTransactionTest全部14及主要恢复夹具L31–733；PublicTransactionTest L43–357；DynamicFeedTest L76–202/482–541；GreetingListTest L56–133/386–518；ConversationDataTest L60–100/320–495/567–658/763–804/830–842/863–895；AccessibilityQueryTest补L42–73/104–249/258–283/298–447；TextInputTest补L1–90/101–116/145–207。上一轮已核对用例名见原记录。剩余未完整逐体核验170个登记用例（含待判定是否直接受T02影响），分布：RuntimePageObservationTest25、RuntimeAuthorizationTest17、MessageParserTest33、ConversationDataTest22、PrivateMessagesBusinessTest22、DynamicFeedTest11、DynamicReadingTest25、NearbyPageTest15；不得将170均称为T02缺陷或要求重写。不在这13文件范围的关联测试需按实际跨模块契约确定，不靠文件名排除。
- A1第四轮：生产固定9ad770318e5ce8f3baba0489173b5b7424c816b2；文档起点391179726c630989082791a63dcce79ebed1635f，CI48745790115 success；Main 375b07c8d29fe64fb593ab5ac12ce1b4e8135f0c，未整合。按AGENTS、第0及02/03/04/05/09/11/12/14/15分片、治理与业务回归保护规范继续。审计只读、经原授权仅同步两治理文件。
- A1-01外围反向边界：固定SHA未截断树82个外围生产文件全部补查import、接口/函数引用、注入、类型别名/反射候选与关键调用上下文（gesture23、app15、ocr宿主6/接口7/插件14、observation7、ai5、conversation4、reading1）。手势算法/编译/几何/节律只消费请求及显示度量，GestureApi.GestureRequestGuard→AndroidGestureSystem.create L38–62→GestureEngine.dispatch L96–150→runtime.gestureGuard是间接授权消费，不是平行页面观察。App FreedomApplication L261–289唯一装配/故障读源，L431–445原不可变节点异步观测；HomePage L414–460只明确用户启停及目标配置，不独立准入；SettingsMenu只controls，OCR预览只用户独立图像，其他UI无额外页面写权。AI AiModels.AiRequest.isCurrent→AiModelSystem.generate L88–146/159–230→transport validity仅真实调用者授权、配置与线程；不引入页面修订依赖。ConversationData数据副作用见第三轮，数据模型/存储无UI权威；ReadingPolicy仅计划。Observation.installSceneSource/submit L177–265只读故障来源与异步档案提交，实际宿主返回不作为业务授权条件；观测内部回调、节点编码、Incident、容量、导出不接管业务。OCR OcrManager.recognize L518–551以Bitmap/请求代次/期限/取消消费，OcrPluginService L55–135通过IOcrPlugin.detect/recognizeText文件描述符及options输入返回OCR结果；AIDL无页面权威对象。各外围Gradle边界已核对，无向runtime/业务模块反向依赖；App为唯一宿主接线。ocr-plugin/build.gradle.kts L65–150固定外部PaddleOCR dab3fe35379033fdcb2d0e9572fac0b36c9a9ebf并生成20个SDK源码（不在119仓库跟踪生产统计）；本次只确认构建/IPC边界，不冒充逐文件审计外部生成源码、设备安装产物。未发现需修改外围职责的证据。A1-01仓库跟踪源码的接口级反向核查及关键间接调用已完成；逐文件全语义零遗漏及最终调用用途反证在A1-03总校验，不把工具筛查当最终证明。
- A1-02 runtime实际执行：PublicRuntimeImpl L444–498 clearOwnershipLocked停止/撤权清叶权与请求取消，不在权威锁内进入手势engine；L1414–1550 release仅原有效根租约且无未决物理动作，bindGestureHost隔离服务连接，gestureGuard在同一reservation校验身份、窗口、范围、原代次/租约/host，锁外真实窗口复核后锁内再次检查并包裹实际dispatch。首段仍freshEvidenceLocked全局revision/真实页对象；后续仅受同一已接受动作、拓扑、安全范围及撤权保护。L1648–1675 currentPageStatus区分预约与实际写入/unknown，availablePageStatus再要求无预约；L1770–1907 submit锁内唯一预约、锁外engine提交、真实收尾导航续段专属，异常保持UNKNOWN；L1909–1998 handleActionResult/Drained防迟到、仅明确未派发触发原同意图退避，unknown保留物理槽，旧结果不改新授权。release本身不要求额外新页；业务完成证明仍由原事务承担。D17首段实际目标重认留T03，不用拓扑直接替换全局写权门禁。
- A1-02物理手势：GestureEngine L61–129先编译/校验、可视化后延迟，最终逐段授权回调只执行一次；L132–254区分未派发/平台回执/UNKNOWN及真实排空。AndroidGestureDispatcher L80–115普通实际dispatch、L160–231连续动作在前段完成后再次guard；L123–157 releaseContinuedPointer为原已按下指针原位终止的1ms无位移续段，仅回CANCELLED或无可靠回执保留UNKNOWN，不是新业务动作/二次点击/新的授权旁路；不因T02擅改该原物理收尾能力。轨迹、安全几何、物理队列/回执/真实遮挡全部保留。
- A1-02平台查询与编辑器：FreedomAccessibilityService.Client.readCurrent L310–374普通节点/窗口查询采用topologyOnly，内容变化在NODE_SNAPSHOT交付Partial(STALE)，真实连接/授权/中断/期限与拓扑仍生效；L379–392实际动作窗口查询不消费整树。WindowQuery.validateWindow L171–271核对真实目标包名/窗口、几何包含、高层遮挡及末次stamp；自己的非交互可视化层仅按已有身份验证，不改。WindowQuery.accessEditor L354–491实时按唯一viewId定位、核实祖先/类型/几何/敏感属性、刷新真实node、读真实文本及期望前缀后进入唯一EditorDispatchGuard，ACTION_SET_TEXT只此处；资源回收不改。Client.accessEditor L428–481保留实际已接受/UNKNOWN写回执，超时/中断可能已写必须UNKNOWN，不能按未写或自动重试。新增同源失败分类证据：普通Editor query使用全局revision，Client Rejected(STALE)直接TARGET_LOST（L469–479），WindowQuery的scope/current失败也可能通过targetOrBudgetFailure映射TARGET_LOST（L377–455）；与TextInput.access Partial→TARGET_LOST同属证据不足/真实目标失效混淆，须按来源区分，不把所有STALE改成可写或所有UNKNOWN改成未写。原50/1500/4500ms、节点数量、祖先约束及安全检查不动，已实际取得的写回执不被普通revision抹除。
- A1-02截图及OCR复用：runtime.capturePage→Client.captureWindow L394–426→WindowQuery.captureWindow L274–303→captureScreenshot L15–155存在各自有效scope/时点/坐标/所有权与原全局current检查。Android>=34指定窗口，旧平台显示屏裁剪如实windowIsolated；截图实际时间、像素大小、区域转换及资源关闭均保留。业务截图原精确版本变化可丢弃已合法采样图像，需A2区分历史采样事实与当前裁剪/消息行归属，而非直接放行旧图片。故障截图独立Purpose不动。MessageVisualOcr L158–183 stale批次清行；L185–269 cropDigest含像素尺寸/隔离标记/全部像素，reusableProjection限定同代次/连接/配置/窗口、新版本、唯一同rowIndex且visualIdentity/方向/区域/structure及完全投影或数据owner已准入的部分投影、相同当前独立像素及无执行失败；L271–310 update保留raw质量/内容修订与投影独立。复用是原有当前像素反证，不新增缓存、不复用独立回执样本，不降低真实行归属/发送安全。A1-02剩余实际方法级链已补齐，平台时序及真机未验证；D17/T05/观测不扩大。
- A1-03消费者最终分类初稿：1历史只读事实（节点采集、OCR原像素、观测归档、已确认数据/模型上下文）不以普通无关修订否决存在性；2相关范围结构/唯一性/否定/覆盖（主业务准入冲突、聊天最新位置/连续消息尾、同名/ID、广告缺失、加载/底部/历史清理）必须独立证明，未知不转否定；3当前用途（实际父子到达/页面交接、局部组件当前性、已确认写权）区分事实与时点、scope；4物理写入（editor/gesture实际派发、互斥、真实窗口/目标/遮挡/代次）维持原强门禁，具体目标重认T03；5持久化与真实完成（消息对齐、任务/访问/计数、未知发送恢复、两独立回执）只消费其原独立证据，不为局部节点可读而降低。尚需按实际调用点形成最后逐项施工映射，不能对全部isPageCurrent统一放宽。
- A1-04新增42个方法体逐断言重点核验：RuntimePageObservationTest余25（A04总30）、RuntimeAuthorizationTest余17（A03总29）。两文件全部实际@Test方法与原TEST-OWNERSHIP-LEDGER.json逐名吻合，无新增/缺登记。前者原恢复范围L113–467/468–612/656–872/979–1141/1210–1568，保护独立故障证据/共享同一观察、真实窗口丢失与局部预算失败不同、已采样事实与授权分离、共享期限及stop/重启物理排空、真实handoff候选不发布/不错误结束轮次；ownerAndJoinerRejectCompletePageInvalidatedDuringNotification（L1279–1334）仅普通修订即整页Rejected为旧交付实现断言，未来应拆成已采样事实保留+不得授权/不得错误交付的等效保护；invalidatedHandoffCandidateDoesNotStartRoundClosureOrDeliverSuccess同时模拟真实候选rootId变化必须保留不错误轮次关闭/授予。后者余17范围L45–407/589–635/756–943/991–1282/1413–1475，保护一次主准入、真实撤权及同一worker隔离、真实动作回执/排空、普通内容不影响已建立连续动作但拓扑变化否决、独立动作退避及真实回执关联、故障观测只读不控制运行。finalDispatchRejectsRevocationAndStaleWindowAndIgnoresLateReceipt中的旧首段新鲜性必须保留真实目标安全，不机械替换。所有已有测试保持未改。
- A1-04累计：上一轮129+本轮42=171/299（13个直接相关登记文件的重点方法体核验口径，非全仓测试总数/执行通过率），完整方法体覆盖7文件：RuntimePageObservationTest30、RuntimeAuthorizationTest29、MessageTransactionTest14、PublicTransactionTest11、GreetingListTest11、AccessibilityQueryTest18、TextInputTest15。剩余6文件128项：MessageParserTest33、ConversationDataTest22、PrivateMessagesBusinessTest22、DynamicFeedTest11、DynamicReadingTest25、NearbyPageTest15；下一轮从这些固定SHA剩余方法开始，按业务/结构保护与纯OCR算法/持久化编码等独立契约裁决，不重读已完成方法，不要求无关用例重写。辅助夹具及其他跨模块关联仍在最终映射核验。
- A1第五轮最终静态裁决：生产固定9ad770318e5ce8f3baba0489173b5b7424c816b2，文档起点6fddea74273d0b698aca1e47382ddd3c84c6bee5，CI48747879303已核实success；Main 375b07c8d29fe64fb593ab5ac12ce1b4e8135f0c，未整合。按原AGENTS、此前已核对的必读及关联分片、职责表、原测试登记和原治理规则，继续剩余测试、消费者用途总映射与施工范围裁决，仅同步原两治理文件。
- A1-04末轮新增128个方法体核查，原171+128=299/299（13个直接相关登记测试文件，非全仓测试总数或执行通过率）；末轮逐名核实全部6文件实际@Test与登记完全吻合：MessageParserTest43、ConversationDataTest39、PrivateMessagesBusinessTest25、DynamicFeedTest18、DynamicReadingTest29、NearbyPageTest17。新增方法分别33/22/22/11/25/15。实际回读范围：MessageParserTest L111–120/159–244/279–320/432–791/819–951；ConversationDataTest L101–319/496–566/659–762/805–829/843–862/896–1009；PrivateMessagesBusinessTest L1–264/284–350/342–483（原已查夹具和方向/历史3项继续保留）；DynamicFeedTest L203–481/542–669（含RuntimeHarness）；DynamicReadingTest L75–123/280–587/767–1002（含前次已查局部准备等）；NearbyPageTest L150–393/394–693（含verifyVisit及邻近主入口夹具）。原7文件128方法体已在此前检查点记录，不重复计数。方法体及重点断言核查不冒充所有夹具、运行时、设备或构建验证。
- 测试语义裁决补充：私聊unreadDirectionDoesNotDependOnRowIdentityOrActionability/upperClippedRowDoesNotBlockBoundaryAndIsProcessedWhenExposed/lowerClippedRowUsesOnlyVisibleUnreadEvidenceForDirection/emptyOrSystemOnlyViewportCanContinueButCannotClearHistoryWithoutCoverage证实原readBoundary是相关当前可见私聊未读正向证据缺失所决定的遍历方向，并非所有行已确认READ，也不是历史覆盖。修正此前容易混淆的表述：有意裁切、真实匿名/未知badge和真正完整可见范围内无正向未读原允许转向；不得借T02改为必须逐行确认已读；因采集截断或相关范围未知导致未发现未读，不能冒充已取得完整相关可见方向证据，后续仅区分这两者。保留立即反向、底部回退、从下到上、已返回继续向上、顶端独立证据、历史另搜、真实覆盖后清除、同名不误选、原4096覆盖容量溢出不退休访问、UNKNOWN排空后新鲜观测。原partial拒绝混合断言仅待新合同分解，不新增稳定采样或改变遍历。
- 消息解析33项保护：真实正文/媒体结构、归属、方向、唯一有序行、独立像素及裁剪、原raw/token/投影/置信度、未知图形与真实非文本、区域反证、原算法不重判。arbitraryNonMessagePresentationsDoNotBlockEffectiveMessages L494–525明确真实完整非消息槽不占有效消息行预算、未知截断槽不能直接排除为非消息；structuralObservationSurvivesContentUncertaintyButNotUnknownRowOwnership等原断言保留。T02不改ContentSeparation/ContentSemantics纯算法、不改现行48行及OCR/30上下文等独立限制，48行留T05。ConversationData22项保护真实scope、同名及独立身份、有效访问绑定/清除、旧存储格式、最新入站行而非虚构未读数量、时间/重叠、草稿和同一任务、续接、UNKNOWN不得淘汰、原原子持久化；preparedDraftSurvivesKnownPageFailureAndRestartWithoutAnotherGeneration已保护同一已核验投影复用而不重复模型/历史写入，未知新内容不可对齐入库。无需改数据owner、加缓存或迁移codec。
- 浏览测试11+25+15项保护：原动作机会、真实独立当前目标/实际回执与返回，明确未派发不消耗槽，UNKNOWN等待真实排空，父子计时隔离、真实完成与暂态缺证不同；动态合法卡与非动态行、列表主体/当前能力分离，已到期根不依赖无关列表几何；动态详情独立OCR准备不侵占阅读时段、原生文字无需截图、未知不当零、图索引/方向/真实边界、真实子归还及来源核验；个人动态仅实际列表时段计时，未知/暂态父页不结束，真实父归还及物理排空保留；附近广告缺证/存在/独立确认消失、局部遮挡与实际安全范围、外层列表滑动、原子父子回执/轮次到期及收尾保留。现有fixture/Proxy并非真实runtime全链路，独立平台实测待A6/T06；不得为T02改变阅读计划/节律、附近停留预算、原父子业务规则。DynamicReadingTest.personalListUsesOnlyAvailableActionWithoutAddingSlots的实际独立到达/返回采样和不重复读取断言保留。
- A1-03/05最终施工映射（以下是原位置的施工依据，不预先授权新增公共API/具体类型/跨模块架构；A2应先完成合同裁决再改代码）：A2=accessibility/api/AccessibilityTypes.AccessibilityStatus/AccessibilityReadResult/NodeSnapshot与service/FreedomAccessibilityService.Client.readCurrent L310–374、runtime/api/RuntimeTypes.PageSnapshot/PageEvidence/PageAccess/PublicRuntime现有契约；runtime/control/PublicRuntimeImpl L197、480–498、518–536、852–1088、1091–1251、1255–1416、1520–1675、1676–1810。区分采样有效、当前相关事实、真实scope、完整/部分、归属/授权/物理互斥；不将所有旧global revision直接替换为topology，不新增采集器、状态中心或旧证据写权。原Success在通知完成时失效的旧整页拒绝实现断言（RuntimePageObservationTest L1279–1334）仅可在保留已采样事实且绝不给旧页写权、不伪造交接成功的等效新合同下替换；真实窗口/代次/撤权/交接候选有效/排空、唯一注册主归属保持。admit/acceptCompletePage竞争业务须区分已匹配、确定不匹配、相关证据不足，不把未知竞争者排除。
- A3=accessibility/capture/NodeCapture.captureNodeTree L23–110、accessibility/api/AccessibilityTypes.NodeSnapshot L86及query/WindowQuery.nodeSnapshot L304–352、ReadBudget原预算与问题来源。保留原始子数、索引、深度、资源回收、真实scope与5000/64/4096、50/1500/4500ms；分别表达字段可用/完整、结构枚举是否完整、子树缺证和相关范围是否具备否定/唯一/覆盖资格。父级truncated聚合可为历史诊断事实但不应再作为所有子树的统一否决；未知字段/缺失子节点不能被猜为空、默认或无目标。采集跨内容时点不能假装完整当前页，原唯一供给和安全范围不变；不做逐业务定制平台采集白名单。
- A4=transactions/navigation/Navigation.PageTree.read L64–90、readExistingOrFresh/read/confirmed L185–240、returnToComponent L350–415；transactions/navigation/MessageInbox.messageInboxWorkspace L32–86；input/api/TextInput.matches/access L87–125→InputExecution L56–128、runtime.operateEditor L1553–1647→Client.accessEditor L428–481→WindowQuery.accessEditor L354–491。按真实读用途接受必要事实，不机械改所有refreshPage Success-only为Partial；来源/目的独立、真实否定及写权检查保留。统一区分证据不足UNAVAILABLE、真实TARGET_LOST、已撤权CANCELLED、物理BUSY、明确NOT_WRITTEN、可能已写UNKNOWN；不得仅因Partial或普通内容revision认定目标丢失，也不能将所有STALE/UNKNOWN变为可重试未写。复用原InputExecution真实回读/进度/故障分支，不另建输入补偿。截图供给runtime.capturePage L1676–1713、Client.captureWindow L394–426、WindowQuery.captureWindow L274–303、ScreenshotCapture保留独立真实窗口/像素/归属；能保留采样图像不等于给旧坐标操作或证明当前消息行。DynamicText.count已经独立消费采样像素，不重复施工。
- A5主业务调用映射：Inbox.matches/read L118–262→PrivateMessagesBusiness.fresh/locateSelectedRow/finish/drive L332、416–560，按原可见未读方向/行选择唯一性/历史覆盖与真实完成分别消费，局部缺证不得撤新访问意图或清历史；GreetingList.read L103–186→ReceivedGreetingsBusiness.admissionRejection/roundOutcomeOnHandoff/execute L194–447，标记/加载/底部/遮挡/唯一性、真实返回与持久化计数不混；DynamicFeed.homePager/read L53–145→DynamicBrowsingBusiness.advance/acceptReturned/execute L107–258，区分主体与卡/控制/原动作机会及父子真实归还；NearbyPage.listRoot/control/advertisement/target/read L19–199→NearbyBrowseBusiness L57–242，未知广告/目标不能当消失，不放宽实际安全区或真实结果，原业务期限/流程不变。四主业务及公共导航要共同区分肯定证据与相关范围的否定/排他/唯一性，不改变准入所有者。
- A5公共子事务及消息调用映射：ConversationTransaction L43–108/189/232/286–333保留聊天主体、真实源行/头像同父、最新位置、身份、父授权；ProfileTransaction.profileShell/profileSurface/profileId L19–104及L319–353区分主体/唯一ID/动态tab缺证与确认无tab或数量不需浏览；PersonalDynamicTransaction.PersonalFeed.matches/read L31–34、L166–244区分主体/局部列表/真实父页；DynamicReadingPage.read L49–218、DynamicContent、DynamicReadingTransaction L102–371区分内容/控件/终点、真实当前动作和准备。MessageParser.chatPageStructure/parse L172–190→MomoMessages L88–190及行解析、MomoComposer.resolve L19–67、MessageVisualOcr.complete/reusableProjection L30–155/158–269→MessageTransaction.bindObservation/frame L186–272/361–456、发送/verifySend/recover/归还L496–921→ConversationData.reconcileLatest/原任务、访问、原子存储链：相关范围缺行或未知归属不得对齐、分配永久ID或写入；内容投影部分不等于结构部分，保留原数据owner已验证的部分投影、顺序及独立像素复用；允许历史准备事实不等于允许最新会话、输入或发送回执。保留两独立新版本回执、真实editor、先存未知预约、可能派发只读确认、不重发；只在调用者正确证明所需事实后消费数据层，ConversationData/codec、AI/OCR独立模块无需重写。App唯一组合和观测只读关联保持原位，不把观测作为控制。
- A6验收与待退役映射：在A2–A5实现完整等效合同后，逐处替换已登记的无关整树partial/truncated否决（runtime旧完整交付、PageTree/MessageInbox及四主业务/子事务解析、MomoMessages/MomoComposer）、统一错误TARGET_LOST映射、仅因普通无关修订否决合法已采样只读事实的旧判断；是否完全移除旧字段或旧公共方法取决于实际剩余诊断/真实写权消费者，不能直接删除共享工具或旧全局revision/真实门禁。逐一校验上述调用点、正负例和独立失败边界，原299方法重点断言等效保护，增加仅缺失的直接失败回归：无关局部截断仍保留已采样事实、相关范围未知不冒充否定/唯一/覆盖、已采样事实不允许写入/交接、输入部分读取UNAVAILABLE与真实TARGET_LOST、保留可能已写UNKNOWN、完整最新消息/独立回执；不为测试批次增文件，不削弱测试或检测。原另外15登记Gradle文件按职责区分间接保护：A05事件/连接/生命周期、A09诊断、B04物理、A07 AI、A08 OCR、B03纯计划、B05观测、独立UI/配置，不属于299逐体核查口径；原测试全部继续执行，未宣称逐断言核查这些文件。已回读tools/architecture/test_module_boundaries.py L98/147/271/303/528/533/545/738相应保护、test_gesture_safety.py L23/29；现有公开能力白名单/唯一平台入口/截图非遮挡门禁/纯OCR与纯解析边界必须保留，如A2确需公开合同变化须先明确与原检测和规范关系并经授权，不擅改规则。A6联合CI、等效断言及真实设备待验；T01设备未核销，T03真实目标、T04调度、T05其他限制及T06与Main三方语义整合仍按原计划。
- 最终反证及范围：固定SHA119仓库跟踪生产源码均已获取/引用定位，核心37文件已按实际页面供给/运行授权/解析/主子业务/输入/OCR调用与副作用逐轮核查，外围82接口/回调/模块图及关键间接调用核查；末轮总映射重新对照核心符号引用及实际方法行。未发现需要新增外围所有者或另一采集/缓存/补偿/授权/持久化机制的依据。A1静态施工依据和指定直接消费者范围完成；不声称119个文件每个非相关方法逐字审计，不声称外部生成20个PaddleOCR SDK源码、其他15登记Gradle文件逐断言或实际设备验证完成；这些已确认独立边界或联合回归范围，不再人为扩展A1，若后续合同确实触及则专项核验。A1完成不等于T02修复完成或问题核销。
- A1状态：A1-01外围反向边界、A1-02实际执行链、A1-03消费者用途及A1-05施工/退役映射已完成指定静态范围；A1-04直接相关13文件299/299方法体与重点断言核查完成，原登记逐名吻合。T02-A1静态审计及施工依据完成，A2为下一阶段（先合同裁决/必要授权，再原位施工），A3–A6待执行。没有生产/测试/规范/检测/工作流修改，无新测试实际执行、设备NOT_RUN，未核销T02、未合入Main；T01软件治理结束设备待验，T03–T06仍待。外部SDK及未逐体核查的独立测试和设备验证范围如上，联合回归保留，不把静态审计冒充设备验收。禁止扩大范围/增补偿/改原节点数量期限、业务规则、安全门禁或观测专项。
- T02-A2-01施工候选（基线d2f2838469ba13a6f5d956fed538ba421a191b65，A1 CI48749133668 success；原生产9ad770318e5c）：用户授权进入A2；完整阅读AGENTS及第00/01/02/03/04/05/09/10/11/12/13/14/15分片、治理和回归保护规则，固定原临时分支，Main 375b07c8d29f不改。契约裁决：合法采样事实、事实当前性、真实作用域、相关范围完整性及操作许可分离；普通内容修订不等同真实窗口/授权变化。首批仅修复已接受完整样本在同步通知期间失去全局当前性被整体拒绝：PublicRuntimeImpl.validateCompleteDeliveryLocked原位以同一PageCapture读取原采样状态，先保留原freshEvidenceLocked完整交付；仅仍为同一已安装页、向前内容修订、原平台scope/topology一致且平台有效时，以原节点、原版本/采样时点复制partialReason=STALE返回现有Partial；真实scope/topology变化、失效/替换、未通过候选交接、撤权/物理槽仍原拒绝。所有者和共享者沿现有同一交付验证；未新增状态/缓存/API/公开符号、独立采集、重试、线程或补偿，不提前完成Future，不改期限、节点预算、业务规则/观测/手势写权及A3字段结构。已存在的Partial原验证保持。A2-01不授予部分证据主准入、父子交接或写权，未将全局revision机械替换为topology。
- A2-01 A04回归映射：原RuntimePageObservationTest.ownerAndJoinerRejectCompletePageInvalidatedDuringNotification保持登记和方法名，原“不允许交付完整当前页/授权”保护保留；原单一普通修订整体Rejected实现断言替换为两调用者同一Partial、原节点对象/版本/修订/采样时间保留、不可当前/不可子授权；新增同方法内真实拓扑变化及interrupt scope丢失负例，均仍Rejected，scope丢失撤旧权，普通内容/拓扑不撤旧租约。原invalidatedHandoffCandidateDoesNotStartRoundClosureOrDeliverSuccess、stoppedHandoff及原所有其他安全/业务断言不改。不增加测试文件/方法或登记数，不改检测器、规范或工作流。实际CI_PENDING，未本地编译/测试，设备NOT_RUN，不核销。
- A2-01候选6b782266c8df37de50e39842c54c211e01f9ca1b对应CI48750521334已核实success，设备NOT_RUN，未核销。
- T02-A2-02施工候选（基线6b782266c8df37de50e39842c54c211e01f9ca1b，Main 375b07c8d29f，原授权临时分支）：上一轮已完整阅读AGENTS及第00/01/02/03/04/05/09/10/11/12/13/14/15分片、治理和回归规则，核实A1施工映射及原verify.py公开符号/能力白名单；上次批量工具调用达上限未更新分支，本次用户明确授权直接恢复代码与提交，先确认HEAD未变，不重复审计。原PublicRuntimeImpl.capturePageOnce的nodeScope.windowRevision与after.windowRevision差异被nodePartial优先原因掩盖；原validatePartialDeliveryLocked在之后普通内容修订仍保留原Partial但未独立表达变化。现有RuntimeTypes.PageSnapshot增加两个不可变原平台读数字段windowRevisionAfterCapture（最终窗口复核后的状态读数）、windowRevisionAtDeliveryCheck（实际交付检查读数）；windowRevision仍为节点查询前原读数，partialReason仍为原主要限制。未记录字段为null，不猜测、不生成新版本或节点身份；采样结束读数包含最终窗口复核而非精准逐节点时间，不能称为原子快照。由原capturePageOnce实填，A2-01完整转Partial保留原采集区间并更新交付读数，原Partial在scope/topology核实后仅必要时更新交付读数、保留原树对象/采样版本/采样时间/主要限制；所有者/共享者沿现有交付路径，若实际检查读数相同复用原结果。无新增公开类型/能力方法、查询、重试、线程、缓存、状态所有者、节点预算或期限；现有公开数据契约字段补充未改变模块依赖、能力白名单或检测器。
- A2-02证明裁决：起点!=采集结束说明查询及最终复核区间有全局内容变化，不定位变化节点或精确变化时点，不得把跨时点采样冒充同一时刻完整事实；起点==结束也仅表示未观察到该全局修订变化，原Partial/字段/结构限制仍在，不能证明原子性、局部完整/否定/唯一或真实动作目标；结束!=交付检查说明后续内容信号，不抹去原已采样事实、不证明某局部当前性；原STALE等源限制仍独立有效。局部相关字段/子树完整性的正向/否定/唯一/覆盖条件需A3，当前相关目标必须依据原真实scope及独立新鲜证据，不能仅凭拓扑或上述数值授权；原freshEvidenceLocked、主准入、页面发布/交接、物理安全与既有真实scope/topology失效不放宽。未将元数据当作新通用门禁；A3/A4/A5后续按实际消费者使用，不增旁路采集。
- A2-02 A04回归映射：原RuntimePageObservationTest的localRefreshBudgetDoesNotWithdrawCurrentEvidence、contentChangeBeforeNodeReadDoesNotInvalidateNewlySampledEvidence、contentChangeAfterNodeReadPreservesDetachedEvidenceWithoutWriteAuthority、contentChangeDuringNodeReadReturnsReadOnlyPartialEvidence、sharedPartialDeliveryPreservesContentChangesButRejectsRealScopeLoss、ownerAndJoinerRejectCompletePageInvalidatedDuringNotification共6原方法补充读数/独立限制及真实授权断言；共享部分交付增加仅采集结束后变化的独立场景，与采集中及之后均变化、真实scope丢失原场景分别验证。保留原同一部分结果、原树/时间/版本、真实撤权及禁止子授权的保护，不删原断言、测试方法及登记，不改检测器、业务、观测或规范。新候选CI_PENDING，未本地编译/实际执行、设备NOT_RUN。
- A2-02候选ad0b786f4fd329c6b0d2dd3b1d39cc14e29955ae对应CI48753108930已核实success，设备NOT_RUN，未核销。
- T02-A2-03施工候选（基线ad0b786f4fd329c6b0d2dd3b1d39cc14e29955ae，Main 375b07c8d29f，原授权临时分支）：完整读AGENTS、第00/02/03/11/13/15及本次前序适用规范、治理和回归保护；核对A1的四主业务实际admissionRejection调用与RuntimeBusiness、PublicRuntimeImpl.acceptCompletePage/admit、原verify.py公开符号与能力白名单。实际缺陷：原交接alternatives.filter将识别回调异常直接当非匹配，且多个竞争业务匹配仍可触发原轮次回调和根/子撤权；原字符串未表达相关入口证据未知。原RuntimeBusiness现有回调契约增加共享固定常量ADMISSION_EVIDENCE_UNKNOWN，表示相关入口证据不足，不能当排他；保留null=可准入、ADMISSION_IDLE=匹配但无工作、完整页既有固定拒绝码。无新公开类型/能力方法、准入中心、业务状态或额外采集。原admit在原全体一次评估/真实当前页/冲突校验后拒绝明确未知，回调失败继续原拒绝；acceptCompletePage原位保留竞争者单次回调结果，明确未知、回调失败或多个竞争者匹配（含idle）时不安装候选、撤下旧可用页、保留有效原根及子权，不触发轮次回调、不转移授权；实际回调异常沿原RuntimeFact CALLBACK_FAILED报告固定原因，不记录异常正文、不改观测实现。沿原候选未获确认路径返回Rejected(STALE)，不引入重试或另设读取结果；未知竞争解除后原统一采集/调度、唯一异主交接、收尾续段特例及真实撤权继续原逻辑。正常子页面所有竞争入口均排除时仍沿原父子自治安装，不重复证明原owner准入；多个竞争入口仅阻断当前候选，不新增全局任务禁止状态。
- A2-03边界：现有四主业务仍只在当前完整页上返回既有指纹判断，未改具体指纹/业务规则，也不把所有原UNCONFIRMED诊断字符串粗暴归为未知，否则会永久阻断合法业务。明确未知的公共证明消费已建立，具体局部字段、结构、相关范围未知及否定证据的生产分类必须随A3/A5接入；现阶段实际回调异常和竞争多匹配的交接缺陷已原位修复，不能宣称局部部分页准入完成。不改变原全局revision/真实scope/物理安全、T01期限、节点预算、父子归属/真实返回、存储、观测、T03真实目标复核；无补偿、缓存、额外线程或旁路。
- A2-03 A03回归：原RuntimeAuthorizationTest新增独立失败边界unresolvedCompetingEntranceCannotGrantOrCompleteHandoff（登记同步原TEST-OWNERSHIP-LEDGER.json，29→30项），覆盖冷启动明确未知/实际回调失败不可获唯一准入，已持根或子权时竞争入口未知/失败/idle冲突均不能安装候选、授权/归还或调用轮次结算，原权有效但无可用页；独立明确排除后原真实交接、新准入及根/子轮次报告区别恢复。原全部用例及检测保留，无新文件、规范/工作流修改；CI_PENDING、设备NOT_RUN，未本地实际执行。
- T02-A2-04联合回归与退役裁决（固定生产及验证基线e4a4cd8b7ddb40ebc2099f1860ef704b9bb66ffe，Main 375b07c8d29f，授权分支work/run-page-evidence-20261210）：用户确认A2-03通过，远端核实CI48754718097 completed/success；复核A2-01 CI48750521334、A2-02 CI48753108930、A2-03 CI48754718097三次实际job/step，均为架构检测/测试源码准入、全模块测试/实际登记结果门禁/真实编译边界反证、App及OCR APK构建/签名/校验发布通过；CodeQL均skipped，真机NOT_RUN，不冒充已执行。A2起点d2f2838469ba至本生产基线正向3提交8修改文件，无新增文件；生产仅RuntimeTypes.kt（+18/-2）及PublicRuntimeImpl.kt（+56/-13），净增59行；测试仅原RuntimePageObservationTest.kt（+109/-51）及RuntimeAuthorizationTest.kt（+82/-0），两文件实际各30项与登记一致，A03新增1独立失败边界，原登记和断言保护未删除。无业务/平台采集/观测/调度/检测器/工作流/规范改动。以最后一轮累计源码CI作为联合回归证据，不重复无意义运行；本次只更新治理记录，不声称本次新执行测试。
- A2-04实际退役及保留：PublicRuntimeImpl.validateCompleteDeliveryLocked L928–956原仅freshEvidenceLocked成功否则整体拒绝的旧判断，已原位替换为同已安装页且仅向前普通内容修订时保留Partial(STALE)，真实scope/topology/明确撤权/替换/未确认候选仍拒绝。L958–974、capturePageOnce L1034–1095及RuntimeTypes.PageSnapshot L28–46记录原采样起点、最终复核、交付检查读数，与主要部分原因独立；原单一原因不再作为完整时序表达，字段仍供原消费者，未删除。读数仅是原平台检查时点（包括发布前捕获的状态），不是逐节点时间、原子采样、内容定位或以后时刻的当前性保证，缺证不能凭相等值补齐；未记录或尚未进行返回检查的对象不得当成已取得额外证明。L1142–1180旧交接filter静默排除异常已退役，明确未知/实际异常/多个竞争者匹配（含idle）阻断当前候选，不作轮次结算；L1323–1355新准入亦拒绝明确未知，回调失败及冲突原保护不变。当前未重裁已有owner准入；没有新增权威状态或平行通道。原freshEvidenceLocked、真实窗口/拓扑/作用域/epoch、父子授权/真实回执/物理互斥、T01共享时限/排空必须保留，不列为冗余；现有A2范围无独立旧方法/文件可直接删除，禁止为追求删行破坏真实安全契约。
- A2-04余项移交：当前四业务admissionRejection仍为完整页既有指纹判断，具体ADMISSION_EVIDENCE_UNKNOWN生产返回尚未接入；A2-03公共消费已有测试但不是四业务局部适配证据。A2尚不允许Partial直接取得当前写权；未接受归属的候选仍Rejected(STALE)，未将采样事实的存在与候选当前使用资格混为成功，相关只读消费/失败分类待A4/A5裁决。A3-01先在唯一NodeCapture/ReadBudget/NodeSnapshot链明确字段读出与完整性（className/viewId/text/contentDescription截断、未请求/敏感抑制、确实为空不可混淆），A3-02区分直接子枚举（originalChildCount/indexInParent）与后代/子树缺证，原truncated聚合及预算原因保留至合法消费者接入；A3-03确认相关范围否定/唯一/覆盖资格，不能从一个完整叶节点推出整范围完整；A3-04原AccessibilityQueryTest回归及联合校验。该批次拆分为后续施工顺序建议，具体字段及接口须在施工前按规范裁决，不提前授权新增架构。原5000节点/64层/4096字符、50/1500/4500ms、文本隐私及回收规则不变。A4公共消费者/失败分类、A5四主业务及子事务、A6完整调用点退役/联合回归仍待；明确禁止把当前尚未消费的新元数据变为另一道全局门禁、缓存或补偿。
- A2状态：A2-01/02/03实际CI通过；A2-04指定范围联合自动化证据、代码差异、旧判断退役及剩余映射复核完成；T02-A2公共契约软件阶段完成，下一步T02-A3节点字段、结构、子树及相关范围完整性治理。T02整体未修复/核销；A3–A6待，T01设备待验，T03真实目标复核/T04调度/T05其他限制/T06与Main三方语义整合按原范围待执行。设备NOT_RUN，CodeQL skipped，Main不改。本次为治理记录同步，不改生产/测试/规范/检测/工作流；对应文档提交CI状态须以实际远端查询为准。
- A3-01施工候选（基线ccfdd96b3eb84d01ed18789acd530afe58bb3d87，CI48756369309 completed/success，Main 375b07c8d29f，授权分支work/run-page-evidence-20261210）：完整阅读AGENTS及第00/03/11/12/14/15分片、治理和回归保护规范；复用A1调用映射及A2裁决，不重复审计。核对原AccessibilityTypes.NodeSnapshot、NodeCapture.captureNodeTree、ReadBudget.field、WindowQuery唯一调用及accessibility模块其余生产/测试使用位置、架构检测公开符号和唯一节点构建约束。根因：原field仅返回截断后的字符串，issueCount及节点truncated聚合不能定位哪一字段完整、截断或未读；原null也不能区分平台真实返回与隐私禁止。原NodeSnapshot内嵌FieldRead（COMPLETE/TRUNCATED/NOT_REQUESTED/SUPPRESSED/UNKNOWN）及四字段各自读取状态，未知默认为UNKNOWN而非猜测完整；COMPLETE含实际平台null/空串，只是getter读数完整，不证明业务不存在、不证明同一时刻或当前性。原ReadBudget.field直接替换返回值为Pair<实际String?,FieldRead>，单一MAX_FIELD_CHARS/原exceed、reason及issueCount保留；调用者给出既有文本许可的省略原因，惰性读取保证未请求/敏感禁止时不调用getter，不视作预算故障。NodeCapture唯一遍历填充四字段状态，className/viewId总按原规则读取，text/contentDescription按原请求/密码/编辑类型/动作及祖先继承判断，未请求与请求后因敏感保护禁止区分，不读取隐藏原文。字段级完整性与后代聚合truncated独立；原NodeSnapshot.truncated、节点数/深度/字符预算5000/64/4096、50/1500/4500ms、scope/资源回收、观测输出、业务规则及真实写权不变。无新增文件/采集器/管理器/缓存/补偿，未扩大公开能力入口，嵌套类型属现有只读快照契约，原返回String?的field实现直接替换、不留兼容旁路。
- A3-01 A04回归映射：原AccessibilityQueryTest.fullTreeBudgetAllowsLargerPagesAndReportsSpecificExceededLimit原4096完整/4097截断、BUDGET_FIELD与节点深度期限断言保留并增加字段状态核验；新增独立失败边界individualFieldReadPreservesLimitsAndDistinguishesOmissionFromNull，检验一个字段超限不污染其余字段、null/空串、未请求/敏感省略不调用提供者、不增加预算问题、快照四字段状态及未记录UNKNOWN，原登记18→19。原nodeTextRequiresExplicitRequestAndExcludesSensitiveInputs及全部其他用例保持；真实Android getter/整树真机验证未做，现有单元测试验证生产字段读取逻辑及快照合同，不冒充平台端到端验收。CI_PENDING，设备NOT_RUN。
- A3-01候选fafde49060a90375385f3dfe5635090edeb97baf对应CI48758005481已核实completed/success，设备NOT_RUN，不核销。
- T02-A3-02施工候选（基线fafde49060a90375385f3dfe5635090edeb97baf，Main 375b07c8d29f，授权分支work/run-page-evidence-20261210）：完整阅读AGENTS及第00/03/11/12/14/15分片、治理和回归保护规范，复用A1/A2审计映射；核实NodeCapture.captureNodeTree在原唯一读取链每节点已真实记录childCount、原始childIndex，缺失/异目标/预算/失效的子节点不进入children，保留原budget记录。PageTree、MomoMessages、GreetingList、DynamicFeed、NearbyPage等仍存在聚合truncated旧消费者，后续A4/A5替换，不提前改业务。根因是truncated汇总字段、直接缺失、后代缺失及时间问题，不能定位结构范围。本批仅原AccessibilityTypes.NodeSnapshot增加不可变推导属性directChildrenComplete及subtreeStructureComplete，前者依据实际原始子数、已取得子节点数量及原索引：子数未记录或等量但索引缺证=null，已知数量不符或位置不符（包括重复、跳槽、重排）=false，完整有序覆盖=true；明确空子列表需原始子数为0。后者由直接结构及各子节点结构覆盖自底向上计算，已知不完整优先于未记录；直接子完整且某后代缺失时父直接结构仍完整、子树不完整，健康兄弟分支不受污染。两个结果只表述已采样结构槽位覆盖，字段状态与原truncated、当前性、scope/拓扑、相关业务否定/唯一/覆盖及写权独立；结构完整绝非原子采样或真实UI不存在的证明。直接复用现有原始事实、每节点构造时线性扫描已拥有的直接子列表，无额外平台查询、全树重复递归、采集器、缓存、版本或状态所有者；NodeCapture/ReadBudget无需改动，旧聚合truncated及所有预算、期限、隐私与资源回收保持。保留原公开只读快照类型和构建唯一性，未新增公开能力方法或文件。
- A3-02 A04回归映射：原AccessibilityQueryTest新增独立失败边界directChildCoverageIsIndependentOfDescendantAndFieldLimits，登记19→20，验证字段截断不否决已记录结构、深层缺失不否决父直接结构或健康兄弟、已取得不可变子列表不受原可变列表后续修改、计数相等但索引重复/跳槽/重排不能误报完整、缺索引/缺计数为未知、未知后代不冒充完整、明确缺失优先及空列表/获取失败区分。原全部测试不删改，未修改检测器、规范、工作流、观测输出、业务或运行授权。CI_PENDING，未本地实际执行，真实Android节点取得与时序设备NOT_RUN。
- A3-02候选b5930b122f95e28d18250983e684cb246514570a对应CI48760498042已核实completed/success，设备NOT_RUN，不核销。
- T02-A3-03施工候选（基线b5930b122f95e28d18250983e684cb246514570a，Main 375b07c8d29f，授权分支work/run-page-evidence-20261210）：完整阅读AGENTS及第00/03/11/12/14/15分片、治理和回归保护规范；复用A1/A2及A3-01/02结果，核对NodeSnapshot原字段/结构证据、PageTree/Inbox/GreetingList/MomoMessages等原搜索与公开符号限制。用户明确认可准入以原相关组件证据为准、不因无关变化阻断；同时要求避免笼统“页面快照发生变化”，反馈真实原因。仅在原NodeSnapshot中建立不可变ScopeProof值契约（matchCount为同一相关采样范围中已确认的不同匹配项数量，structureCoverage为相关范围实际槽位覆盖true/false/null，unresolvedReasons为未决候选实际非敏感固定原因码的集合；每个未决候选必须提供实际原因，无法定位时保持明确未知，不得用空原因集合冒充全已判定）。不另建搜索器或遍历、业务谓词、全局门禁、状态机、版本、缓存、查询/写权、日志系统；由原消费者选择相关范围并以原搜索结果构造，不能从筛选后的列表数量或单个叶完整性伪造全范围覆盖。exhaustive仅在相关结构覆盖true且候选均有确定判断时成立；exists在已确认匹配至少一个时为true，零个且exhaustive时为false，否则null；unique在确认多个不同匹配时为false，exhaustive时按是否恰好一个决定，否则null。结构缺证/未记录与候选未决独立保留；正向存在不要求不相关范围完整，但必须有实际相关字段/结构条件，原条件若本就要求唯一/排他/完整遍历仍保留。此值仅表述当前采样所能支持的证据结论，不证明同时性、局部当前性、真实窗口或写权，完整相关树也不自动证明UI/历史任务不存在。无新增文件，原NodeCapture、ReadBudget、truncated、预算、期限、授权、业务指纹、状态及观测实现不变；未接入现有消费者，不宣称运行行为已经改变。
- A3-03 A04回归映射：原AccessibilityQueryTest新增独立失败边界scopeProofDistinguishesExistenceAbsenceUniquenessAndUnknownReasons，登记20→21；完整局部范围与无关缺失分离，零/一/多匹配结合不完整/未知覆盖，已证明不存在、多个确定匹配、一个正向匹配但唯一未证、相关字段未决与结构覆盖独立、多个实际原因保留及不可变性，均经过新增生产ScopeProof推导而非在测试内复制判断；测试夹具仅模拟原采样事实，不冒充Android真实节点/时序或主业务准入。原测试和检测不删改，CI_PENDING，设备NOT_RUN。
- T02真实原因闭环验收要求（用户本轮明确提出，属于D02/D04现有问题而非独立观测任务）：A3保持事实及相关范围证明，A4公共运行与事务消费须区分源端真实scope/窗口/拓扑/全局内容修订、采集预算/字段/结构限制、证据时序、缺证、归属冲突及真实操作门禁；A5在原业务判断点明确相关组件/条件、匹配/否定/唯一/覆盖结果、具体未决原因、实际影响及原恢复动作，沿原结构化结果及RuntimeFact/现有业务事实传递，不新增反馈通道、不让观测反向控制、不新增无关准入条件，不改原日志容量/去重/隐私规则。A6验收须逐调用点证明真实原因生成→返回→消费→既有观测记录/导出的对应关系，验证无关组件改变仍允许原合法条件、相关缺证只限对应条件、真实窗口变化/竞争/物理安全仍阻断；禁止用笼统STALE/BUSINESS_REJECTED或“页面快照变化”吞掉已知具体原因，保留原结果分类需要时须带原始原因/阶段，平台不能定位变化源则如实标识范围未知，不猜测具体组件、不将未知冒充故障。A2/A3证据供应与该结果消费尚有区别，实际当前性证明能力、旧聚合限制退役及回归/真机证据留A4–A6闭环，当前不夸大完成度。
- T02-A3-04联合核查（2026-12-11，授权分支work/run-page-evidence-20261210，固定生产基线60d6f4529346a33ff88de90e9a876c8b584ef083，Main 375b07c8d29fe64fb593ab5ac12ce1b4e8135f0c）：完整阅读AGENTS及第00/02/03/11/12/14/15分片、持续治理及业务回归保护规范。A3-01 fafde49060a9 / CI48758005481、A3-02 b5930b122f95 / CI48760498042、A3-03 60d6f4529346 / CI48764253230均实查任务及步骤成功：架构/测试准入、全模块登记回归、真实非法跨模块编译反证、App/OCR APK构建签名、证据哈希及上传；CodeQL均skipped，设备NOT_RUN。对A2-04 ccfdd96b3eb84d01ed18789acd530afe58bb3d87累计3提交8修改文件、3生产文件（AccessibilityTypes/NodeCapture/ReadBudget）净增82行、1原测试文件净增162行、4治理文件，无新增文件。未重复运行已取得的相同生产基线测试，不冒充设备验收。
- A3-04保护核验：直接比较A2-04与A3-03原AccessibilityQueryTest方法体，原18项无删除；17项方法体一致，fullTreeBudgetAllowsLargerPagesAndReportsSpecificExceededLimit仅将原4096/4097字段长度断言适配Pair实际值并新增COMPLETE/TRUNCATED状态断言，原长度及其他预算保护保留。新增individualFieldReadPreservesLimitsAndDistinguishesOmissionFromNull、directChildCoverageIsIndependentOfDescendantAndFieldLimits、scopeProofDistinguishesExistenceAbsenceUniquenessAndUnknownReasons，A04现有文件21项与原TEST-OWNERSHIP-LEDGER逐名核对。实际生产字段读取、不可变直接子/后代结构及范围存在/否定/唯一推导已受组件回归保护；范围夹具由测试构造，不证明真实Android采样时序、实际业务匹配或操作权。
- A3-04原位退役与保留：旧ReadBudget.field仅返回String?的实现已被原位替换为实际值及读取状态，NodeCapture唯一遍历填充；无新增兼容入口、遍历、组件注册表或状态所有者。原NodeSnapshot.truncated、PageSnapshot.partialReason、全局windowRevision、窗口/拓扑/授权检查仍有真实消费者，不得在A3提前全删；原字符/节点/深度/期限、隐私和子节点回收保持。采样字段完整、结构覆盖与相关范围证明不是局部当前性或真实写权。ReadBudget.mark目前保留聚合主要原因与issueCount，NodeCapture保留原始子数/索引并省略缺失槽位，但并未保存每个缺失槽位的具体失败原因；不能将整树主要原因伪称为该局部的精确原因。A4/A5须区分已知源端原因、相关范围结构缺证及无法定位的明确未知，若必要原因无法由原事实表达，先裁决最小原处证据缺口，不添加猜测、全局门禁、第二采集或日志体系。
- A3-04下游施工映射（固定SHA回读18个相关生产文件的实际旧判断，复用A1其余消费者语义审计，不宣称重做全仓逐方法）：A4 runtime/control/PublicRuntimeImpl.freshEvidenceLocked L480及交付/采集/当前性与准入链（原truncated转主要原因L1034）分离已采样事实、真实scope/拓扑、相关证据、当前写权和唯一归属；transactions/navigation/Navigation.PageTree.read L67/77与readExistingOrFresh/read L191/201保留真实返回、排他及动作当前性，替换不必要整树读取门槛；MessageInbox L42/46将主体正向与相关范围唯一分开；input/api/TextInput.access L105/115–120仍将Partial/缺证和真实目标失效混同，按原失败类别及写权约束治理。A4公共事务的ConversationTransaction、ProfileTransaction、DynamicReadingPage、PersonalDynamicTransaction、MessageTransaction、MomoComposer、MomoMessages、MessageVisualOcr保留会话/身份/目标唯一、当前像素、遮挡、导航归属、消息对齐/真实回读/发送回执；只替换无关全局修订/任意截断及粗粒度失败，不将证据不足冒充否定。A5原业务Inbox与MessageInbox私聊主体/未读标记/边界/历史覆盖，GreetingList L106/148招呼主体/未读/加载/底部/真实计数，DynamicFeed L54–55首页/导航/卡片，NearbyPage L22–23/73–74主体/广告及安全区域分别在原消费者确定实际相关范围、独立匹配与未决原因，不把组件条件移交公共运行层。各阶段复用现有测试落点并保留A1映射的安全与业务断言，具体逐调用点改动需在A4/A5施工前确认；A6闭合剩余旧限制退役及源端原因→结果→消费→既有观测/导出。当前尚未接入生产消费者、未证明真实局部当前性或原因完整反馈。
- A3状态：A3-01/02/03实际CI通过，A3-04指定范围联合软件证据、测试保护、旧限制和下游映射核查完成；下一步T02-A4公共运行与公共事务证据消费/失败分类，先按原责任链确定细分施工批次，不扩大至T03动作目标独立复核或观测专项。T02未修复核销，A5/A6待，T01设备待验、T03–T06仍待，不合入Main。本次仅同步原治理记录，无生产/测试/规范/检测/工作流修改；文档提交CI按远端实际结果报告。
- A3-04候选988d2de19f9f CI48768107122 completed/success，A3软件阶段完成；设备NOT_RUN，不核销。
- T02-A4-01候选（基线988d2de19f9f486340b5ad726f673c4f6ebfa7a3，授权分支work/run-page-evidence-20261210，Main 375b07c8d29f）：完整读取AGENTS及第00/02/03/11/12/13/14/15分片、持续治理及业务回归保护规范。A4分批顺序：01原运行准入/交接已知原因保留；02当前证据、采样事实与真实作用域/时序/失败传播契约，先明确局部当前性技术缺口；03统一导航与公共页面结构消费；04公共输入失败与真实目标绑定；05公共会话/资料/动态与消息解析、对齐、发送、回执；06公共消费联合回归及旧限制核查。后续细分依实际证据，A5四主业务指纹及业务规则仍待，T03真实动作独立复核、独立观测改造不在本批范围。
- A4-01根因：PublicRuntimeImpl.admit在已知竞争业务ADMISSION_EVIDENCE_UNKNOWN或回调失败时仍返回BUSINESS_REJECTED；acceptCompletePage已区分未知/异常/多匹配但Boolean false被capturePageOnce统一映射STALE。仅原运行层与原Admission结果原位区分EVIDENCE_UNKNOWN/CALLBACK_FAILED；交接方法返回实际拒绝或null（已接受），用既有Rejected.queryStage保留HANDOFF_ADMISSION_EVIDENCE_UNKNOWN、HANDOFF_ADMISSION_CALLBACK_FAILED、HANDOFF_ADMISSION_CONFLICT，保留原STALE拒绝类别与原真实失效分支，优先实际回调异常、再已确认冲突、后证据不足。未知/冲突沿原RuntimeFact.ADMISSION UNKNOWN（无新任务/故障归属）保留候选事实，原回调失败事实保留；不扩大观测职责，不推断具体节点，不修改各业务规则/状态或写权，原lease/child、独占槽、真实唯一交接、同步轮次报告、scope/epoch和失效保护不变。不新增查询/日志通道/补偿或文件。
- A4-01回归：原A03 RuntimeAuthorizationTest.unresolvedCompetingEntranceCannotGrantOrCompleteHandoff保留无授权、无候选发布、根/子权连续、禁止旧页操作与子完成、无错误轮次及恢复真实交接全部断言；仅原粗粒度返回断言改为实际已知原因，增加既有RuntimeFact类别、非故障/故障真实语义及原因传递检查；测试登记不变，不新增用例。CI_PENDING、设备NOT_RUN。实际业务局部证据生产、原因精确到组件、局部当前性、报告到既有观测导出仍待A4-02以后/A5/A6，未核销T02、不合入Main。

- A4-01 19f03f2f7ce6 CI48768905384 completed/success；A4-02候选（基线19f03f2f7ce6ef698904c509c4177e33245e485a，Main b32d76c668058a8ff4e7c9356e881538306cc28e，原授权分支）：完整阅读AGENTS及第00/02/03/11/12/13/14/15分片、持续治理及业务回归保护规范。核实FreedomAccessibilityService.onAccessibilityEvent只保留包、窗口、事件类型、contentChangeTypes和全局修订，不保留可靠变化节点身份；readCurrent节点只读同拓扑内容变化可返回Partial(STALE)，NodeSnapshot结构/字段完整不能证明当前节点，不能从变化类型或拓扑稳定推断实际局部不变。A4-02本批解决已成功采集但在原候选准入评估前或评估中仅全局内容向前修订时被整体Rejected(STALE)丢失的事实消费缺口；原acceptCompletePage原位返回已有AccessibilityReadResult<PageSnapshot>?，原candidate/ownership当前性布尔检查原位替换为具体结果（null为检查通过），在真实scope/拓扑/epoch、运行代次、物理安全、原所有者及注册关系均保持时，且原竞争评估无异常/未决/多匹配，保留原采样节点及采样时序为Partial(STALE)，更新实际交付复核修订，不安装/发布候选、不授权、不执行轮次回调、不提交或推进交接；真实scope/topology/epoch/物理未决/注册变更继续拒绝。竞争未知/异常/冲突及进入实际轮次结算后失效仍沿A4-01/原拒绝合同，不扩大只读候选保留范围。继续复用原在途共享交付，不新增读查询、状态、组件注册表、日志通道或补偿；A2-04此前未接受候选一律拒绝的实现仅在本明确普通内容变化只读事实场景调整，原安全契约保留。
- A4-02 A04回归：原RuntimePageObservationTest.invalidatedHandoffCandidateDoesNotStartRoundClosureOrDeliverSuccess扩充同窗口内容变化/真实拓扑变化/实际作用域变化三种，原owner/joiner无成功、无轮次回调、真实失效拒绝保护保留；内容变化断言原候选节点对象/版本/采样修订保留、交付修订真实、同一共享Partial、不成为当前页、不能授权子事务、不发布候选；拓扑/作用域拒绝，scope撤权仍成立。测试登记无变化。CI_PENDING、设备NOT_RUN。技术限制：尚不能证明全局变化与某个组件无关，也不以旧采样事实冒充当下实际组件。A4-02剩余实际结构性局部证据消费所需的当前页归属与原写权边界、真实原因阶段传递须先裁决（不提前把所有Partial授予当前页或以拓扑替代写权），A4-03～06/A5/A6待；T03真实动作独立复核保持专项，不核销T02、不合入Main。

- 2026-12-11 用户授权阶段性整合，暂停T02-A4-02后续。候选6ee4043d6a0d717c77441e19a3023681b93669fc CI48771087421 success，Main b32d76c668058a8ff4e7c9356e881538306cc28e CI48768627393 success，共同基线5e50058895187de3402cc553ba4262ae266146c0，候选领先39/落后18，双方21文件重叠。仅独立整合分支integration/run-page-evidence-20261211施工；原专项及Main不改。整合第1批实际冲突修复：合并原QueryAdmission观察/动作两通道与Main超时占用归因，在各既有lane以原BusinessQuery生命周期原位替换布尔占用，原生产端完成时限、物理占用释放、正常/中断/期限占用区分、截图/故障独立槽及节点字段/预算不变；AccessibilityReadResult/EditorOutcome保留Main queryBlockedScope，服务保留作用域校验及原内容变化只读部分结果，两边实际断言合并。测试登记无变化。仅阶段性保存，尚未完整整合运行层消费、UI/业务/导航等其他Main差异、架构规则、治理与测试登记，暂不执行完整CI或合入；非最终候选，真机NOT_RUN。A4-02剩余任务保持暂停。

- 阶段性整合第2批运行层冲突（基线d964960b47585790a9ea5b186cdacd64d9f160db）：保留Main只读RunIndicator投影及原activeWindow复用、作用域失效等待、原启动停止反馈；与本专项完整/部分候选、共享交付、归属核查分离。原运行层接入queryBlockedScope的既有结构校验，保留页面/手势/输入超时占用故障分类、业务拒绝及物理安全；局部BUSY且已有当前页时不撤销原页，只有已证明的超时占用仍记录故障。原交接竞争未知或回调失败不能冒充排除或授权交接，故Main旧允许异常后仍交接的实现断言以更强安全契约替换，故障真实语义及无任务误关联保留；原结算回调失败/动作通道释放回调失败事实保留。Main旧内容修订等同真实作用域损失的测试改用真实拓扑变化，不否定本专项的只读事实/源端拒绝保留；原局部预算/普通BUSY不撤销仍当前页及源端失败返回均保留。Main新增8个运行层用例移入原A03/A04文件，尚需合并登记与全量CI，其他Main源码及测试尚待整合；本阶段仅保存，不合入Main。

- 阶段性整合第3批：原私聊滚动无进展故障仅基于实际COMPLETED回执，与首轮复用当前证据并存；原动态评论进入无进展仅同原图/窗口及完成回执确认，保留独立内容准备与实际操作当前性；资料进入/统一返回无进展故障保留真实完成回执及独立页面确认，原Navigation.readExistingOrFresh仅用于准备；原公共事务测试合并未知/完成回执两种路径并保留独立采样断言，原动态新增两项评论故障回归。架构规则同时保留currentPage权限边界与runIndicator只读UI权限边界，原负向检测并存。尚待无冲突Main文件引入、治理及登记合并和整合CI。

## T01-C5｜联合回归及退役核查候选（CI_PENDING）

- 基线 e832a18a3cf3e88cdb5bacab223f28686851273d，C4-03 CI48711898131 success：架构边界/测试源准入、全模块Gradle测试、实际测试登记结果、非法跨模块访问编译反证、app/OCR debug APK构建签名及上传全部通过；CodeQL skipped，设备NOT_RUN。Main 375b07c8d29fe64fb593ab5ac12ce1b4e8135f0c未改。与S05 aeac5c03相比T01累计7提交16个修改文件，无新增文件/模块/线程；回读ReadBudget/WindowQuery/Client、PageCapture/交付/acceptCompletePage及两业务、原测试/台账。生产旧PageObserver、handoffOnPage及旧业务目的页isPageCurrent依赖未在相关固定SHA源码发现；业务整树第二计时、等待者迟到重判已退役，轻量50ms、外层1500ms、故障树1500ms与共享4500ms保留。候选全仓反向扫描仍受工具上限限制，不冒充零遗漏。
- 已通过基线覆盖：A04结构预算、真实超时/中断与物理排空、独立动作lane、完成部分结果；共享同一证据、有效旧证据保留、实际作用域失效、停止/排空、普通内容部分事实、完整结果失效、交接前有效性/只读候选；A03父子授权、回执/物理排空、收尾导航、真实交接及轮次结果；B02/B03业务原回归。发现组合缺口：停止/重启发生于异主页面同步轮次回调之中，且另有共享等待者。原A04增加stoppedHandoffDrainsWithoutPublishingLateCandidateIntoNewRun，模拟锁外慢轮次回调，验证原候选只读、停止提前终止等待、原采集占用直到实际回调退出、重启不竞争、过期只读检查失效、迟到COMPLETE不能被归为新代次轮次完成或发布旧候选、新代次独立恢复合法准入。原断言均保留；台账30项逐名匹配。仅测试及原治理文件，无生产改动，CI_PENDING。
- C6裁决边界：4500ms仍是现有同步完成合同的有界等待，非三个底层查询期限之和；持久化/事务回调可能不受底层期限约束，不能直接get()无界等待、提前完成Future或取消共享。1500ms完全耗尽后部分证据仍无法保证及时复核交付；实际参数与真实平台/存储耗时待真机，不擅改数值。D02/D04/D17/S03/D24等其他T项未施工；本轮不核销，待C5实际CI及C6裁决。


## T01-C4-03｜目的页面发布与旧操作权交接（CI_PENDING）

- 基线 ac786704b70f8400fd9ce74566c918cd0a6d8d28，C4-01/02 CI48710212858 success；Main 375b07c8d29fe64fb593ab5ac12ce1b4e8135f0c。原page在handoff前安装，动态/招呼轮次回调依赖旧租约对目的页isPageCurrent。原位改为采集局部候选，沿现有采样scope、epoch、状态与注册/租约复核后安装；无主或单主及未确认异主继续原逻辑；确认异主先撤下原可用页，候选不进入page，原轮次回调消费只读isDestinationCurrent检查（原权威状态，无新增授权/状态/缓存）；业务确认/持久化保持原规则及锁外同步。最终同一运行锁内撤销旧权后安装新页，释放事实显式保留原目的页证据；原已批准收尾双击精确控制及结束闭环保留。仍有效旧页在候选识别期间保留，未扩大为所有查询期间禁止操作；不处理D17同修订下旧目标重确认。
- RuntimeBusiness既有回调签名增加只读校验替换动态/招呼原isPageCurrent调用，两处生产实现及4处测试文件随原合同迁移；原父子、物理排空、停止、事件、观测实现不改。A04新增候选不可用于旧权、不得授权子/新主、原轮次结果与新主同一页且无重复读取回归；台账29项匹配，动态用例补负向校验。原测试断言保留语义，CI待验。PAGE_SNAPSHOT仍记录实际采样，PAGE_AVAILABLE仅在完成所有权处理后可用；原交接释放事实保留目的证据。
- Q01–Q11：解决新页面提前成为旧权可用证据的根因，不增全局门禁、线程、临时授权或补偿，不改持久化契约。同步持久化仍可能阻塞共享交付，不能称4500ms已可删除；候选检查与真实I/O之间仍非原子（原数据契约不改），C5/C6及具体期限真机验证待完成。50/1500/4500ms不调整，其他T项不扩展；CI_PENDING、设备NOT_RUN，不核销。


## T01-C4｜交接回调前有效性与统一完成结果裁决（CI_PENDING）

- 基线 5245e9abc00707166c6ac5e7b21ce199a54aa770，C3 CI48706802943 success；Main 375b07c8d29fe64fb593ab5ac12ce1b4e8135f0c。handoffOnPage替代业务指纹判断在锁外运行，原实现判断结束即调用可能持久化的roundOutcomeOnHandoff，之后才复核原证据、租约和注册关系；本批实际调用前复用原状态/授权事实，真实范围、候选页、原租约或注册关系失效退出旧交接；已有子授权/未决写入/返回/收尾导航则不调用旧轮次报告，原真实主业务切换及后置复核保留。正常回调和锁外持久化不改，不增状态、线程、重试、期限或模块。
- 原完整结果仅共享等待者交付时复核；采集所有者在同步交接和通知后直接返回Success。本批复用原完整证据交付核验，所有者于同步交接/通知结束后核验，等待者于取回时核验；C1/C2终态、部分结果及物理槽保护保留。A04增加2项latch回归：指纹评估后目的页失效不启动旧轮次报告且双方拒绝失效完整页；普通通知中实际修订变化双方拒绝且原租约连续。台账28项一致，原断言不改。
- 未闭合：动态及招呼roundOutcomeOnHandoff依赖runtime.isPageCurrent(旧租约,目的页)，招呼同步commitRound→persist→storage.save；不能机械提前撤权、提前完成Future或在锁内存储。新页写入page后、归属裁决前旧租约同时有效的区间未消除，存储阻塞和事务通知同步依赖未解除。彻底分离需独立只读交接证据及持久化完成/撤权契约裁决；不新增临时全局写门禁、回调特权或补偿。50/1500/4500ms不变，其他T项不扩展。Q01–Q11依原位修正时序、既有状态所有权及业务安全保护；CI_PENDING、设备NOT_RUN，不核销。


## T01-C3｜独立普通页面订阅退役候选（CI_PENDING）

- 基线 454bb0b98ee9337a6a8034bb17b36f4e9e4e26eb，CI48705290377 success；Main 375b07c8d29fe64fb593ab5ac12ce1b4e8135f0c。固定SHA递归Git树438项、未截断；runtime模块全部5文件与树blob一致，build.gradle.kts明确main api/control、test test目录。PageObserver及其subscribe为internal，实际仅RuntimePageObservationTest两处订阅且onPage均Unit，分别记录NO_WINDOW和阻塞BUDGET_NODES交付回归；RuntimeAuthorizationTest无订阅。另固定SHA核对四主业务及公共事务20文件、App生产15文件和输入2文件均未发现独立订阅或普通回调覆写；宿主实际观测接线为installObservationSink。默认分支搜索仅辅助，超出模块的全仓源码扫描工具调用上限，未声称全仓零遗漏；模块编译与CI仍为实际反证。
- 原位删除内部PageObserver类型、observers集合、subscribe入口及注册触发的失效/调度、成功与失败双分发中的独立分支、close清理；保留RuntimeTransaction.onPage/onPageUnavailable、recipientsLocked/deliverPage、主子接收顺序及真实当前证据/接收者判定、AccessibilityObserver平台事件订阅、RuntimeFact、回执和父子结果。两处A04测试改用原Consumer接收失败通知，保留原测试名称、全部275条assert/check行及阻塞、同证据/作用域、失败恢复等断言；26项台账逐名匹配，无新增/删减测试用例、检测/台账无需修改。
- Q01–Q11：删除无生产用途的平行通知链与独立注册副作用，职责归原runtime单一分发；不改变业务授权、状态所有者、依赖、失败处理及实际排空，不增线程、缓存、恢复、补偿、额外时限或接口。此退役不代表普通事务回调与共享结果已经彻底解耦；为保护原有共享输入回读、父子分发和现有有效断言，保留事务通知同步顺序，必要业务交接及招呼持久化仍同步，C4另审。4500ms及50/1500ms不调，C1/C2原终态保护保留；其他T项不扩展。CI_PENDING，设备NOT_RUN，不核销。


## T01-C1/C2｜共享等待生命周期与交付作用域（CI_PENDING）

- 基线 c7011886085e8578eddc4552dd0002af6bc5e67e，CI48702836342 success；Main 375b07c8d29fe64fb593ab5ac12ce1b4e8135f0c。用户仅批准C1/C2。PublicRuntimeImpl原PageCapture Future在停止或已采样真实平台作用域变化时提前完成拒绝，实际采集槽不清空、不取消平台调用，仍由原所有者finally释放；所有者消费同一不可覆盖的终态。单一采集的原不可变平台样本仅附于原PageCapture、在原锁内读写，不另建权威状态。正常主业务交接、普通内容修订及未采样的新采集不取消共享Future。
- 共享等待4500ms保持，原BUDGET_TIME reason保持，新增既有Rejected.queryStage固定值PAGE_CAPTURE_WAIT_DEADLINE区分共享等待与底层WAIT_DEADLINE；不改下游原因分支、观测代码或数值。原Success共享校验不变，Partial在原所有者及共享者实际交付时对比原采样平台作用域及拓扑（排除普通内容修订），真实撤权/连接、配置、中断及拓扑不匹配拒绝，普通内容变化仍只读部分事实，不发布为当前页、不获写权；原Rejected保持源原因。C3/C4未施工，业务交接、普通回调分发、原持久化契约和采集完成顺序不改。
- A04原RuntimePageObservationTest新增3项：停止/平台scope失效提前退出与原物理槽仍占用/后续恢复；真实4500ms共享等待阶段与底层期限区分及有效原页不撤销；部分证据交付期间普通内容变化正例与真实scope变化反例。原用例断言不改，唯一测试台账逐名核对26项。Q01–Q11：原位修复生命周期及失败边界，保留已有槽、线程、授权、业务/数据职责和异常保护；不增加补偿、重试、缓存、管理器、额外期限或写权。复验CI_PENDING、设备NOT_RUN，不核销。1500ms硬期限耗尽后部分证据及C3–C6、具体期限真机仍待，其他T项不施工。


## T01 续候选｜业务整树期限唯一所有者（CI_PENDING）

- 基线 1ccc1d058ea1945e974f80f6e64260447f92cbbc，CI48701781366 success；Main 9cbd4a7253547206e96163883e71f718ac72a6f5。业务整树原内部1500ms从查询线程进入WindowQuery后才开始，与更早启动的QueryAdmission同值期限重叠；正常业务调用无法在外期限已到之后再交付内期限耗尽结果。原处退役业务整树第二计时，直接消费既有QueryAdmission期限及取消守卫，ReadBudget只保留原结构/字段限额；根对象获取后在遍历前核对原守卫，子节点前后及末次真实窗口复核、服务作用域、实际排空、动作与编辑器、安全门禁均不变。故障树仍使用原独立1500ms内部预算，轻量50ms及调用者1500ms、共享4500ms不调数值，无新增线程、缓存、补偿、恢复或模块依赖。
- A04在原AccessibilityQueryTest增加业务整树唯一时钟与结构部分结果交付、外期限拒绝的确定性回归，原故障树/预算/并发/中断/迟到断言不动；同步唯一测试台账，实际源码18项与登记18项逐名核对一致。职责表同步期限所有权语义。Q01–Q11：删除无独立有效窗口的重复计时、仍在accessibility原责任位置、局部结果和安全拒绝不扩大、不改变状态所有权/依赖/物理排空、不加预留；本候选待CI，不称内外超期部分交付已彻底解决。
- 技术边界：保留1500ms硬等待及禁止迟到交付时，无法保证耗尽整个期限的部分树还能完成窗口/授权复核并及时返回；保证该类证据交付需裁决预算与交付契约，不能擅增时间裕量、缓存或放宽实际复核。4500ms共享采集仍需界定同步业务交接及回调是否属于结果交付合同；既有automaticInputReadbackSharesScheduledCaptureAfterEditorResize要求共享页且分发完成，不通过提前释放结果、取消共享、无界等待改变现有契约。具体时间参数及真实平台耗时/阻塞待真机；其他T项不施工，设备NOT_RUN，CI_PENDING，不核销。


## T01 首候选 CI 修复｜测试归属登记（CI_PENDING）

- 基线 86834930361e1868ad9c7cbe91b6f7de787c219e，CI48700852586 failure；原始job149699775416 日志：Gradle BUILD SUCCESSFUL，随后 Require actual registered test results / verify.py --gradle-results 报 BLOCKED: Unregistered executed case: com.freedom.accessibility.AccessibilityQueryTest.completedPartialResultIsNotReclassifiedWhenCallerResumesAfterDeadline。架构检查、app/OCR APK构建通过，APK发布因门禁失败跳过。原测试报告artifact16482076473。
- 原 TEST-OWNERSHIP-LEDGER.json 的 AccessibilityQueryTest A04 登记补齐上述已执行用例，逐名核对源码17项与登记17项一致；仅登记一个用例，原测试、生产、规范和检测器均不改。原T01设计缺陷、期限数值及其他延期事项保持原范围。复验CI_PENDING，设备NOT_RUN，不核销。


## T01｜已确定查询期限设计缺陷：第一候选 / CI_PENDING

- 基线 aeac5c0328101a06834e05fdaf056660618f32a6，S05 CI48697933585 success；Main 9cbd4a7253547206e96163883e71f718ac72a6f5 不动。用户授权只治理剩余技术问题、先做源码及自动化可确定事项，具体期限数值留真机。Q01–Q11原位实施：QueryAdmission 将完成时限判定移至生产者完成边界，移除等待线程取回结果后再次按当前时刻否定结果；保留真实超时、迟到拒绝、中断、物理排空和原线程/槽。Client.readCurrent 明确区分等待退出与平台作用域拒绝，原平台工作及编辑器写入继续受二者共同限制，作用域/授权核验不放宽。WindowQuery 动作遮挡预算超限直接返回实际预算原因，编辑器预算不足映射原UNAVAILABLE而非TARGET_LOST，仍拒绝写入，沿原InputExecution处理（未验证写入仍UNKNOWN）。
- A04原AccessibilityQueryTest增加确定性时钟回归：生产者期限内完成的Partial不能因等待者晚恢复而改写；原迟到结果拒绝、真实物理占用、独立槽、中断保护用例不改。无生产新文件、线程、状态机、接口扩展或补偿；仅测试时钟注入沿现有单调钟方式。50/1500/4500ms、整树节点/深度/字段限制全部保留；T01未闭合：相同内外1500ms可能仍在预算耗尽前后无法交付部分结果，不能给退出调用方塞迟到结果；4500ms共享采集等待与回调生命周期的耦合仍待独立裁决；不假设可取消Android平台调用、不通过任意新增时间裕量掩盖冲突。编辑器/动作实际预算分类和期限数值需要真机核查。D02/D04/D17/D24及S03衍生问题未施工。设备NOT_RUN，CI_PENDING，不核销。


## S05｜非技术争议退役复核及联合回归（候选 / CI_PENDING）

- 独立基线 `b8d6346d528507c5d9b9827910d002cbd11688aa`；S04 CI48697241144 success：架构、业务/动作安全回归、app/OCR APK构建与发布通过，CodeQL按配置跳过。S03修复CI48695601711 success。当前远端Main 9cbd4a7253547206e96163883e71f718ac72a6f5 相对专项初始Main 5e50058895187de3402cc553ba4262ae266146c0 新增10提交；ReadBudget、FreedomAccessibilityService、PublicRuntimeImpl、私聊、导航、动态等存在文件级重叠；尚未整合或裁决语义冲突，本批只验证原独立候选，不写Main。
- 源码复核：QueryAdmission 原业务观察与动作槽竞争关系已拆分；tick先驱动已授权业务，driveAutomatic 的 readFailure 只限制无租约的首次准入，原已授权查询白名单不再存在；currentEvidenceLocked 区别留存样本与当前用途，authorizeChild/completeChild 只因采集文本需求变化撤回旧样本，并保留精确版本与物理互斥；currentPageStatus 区别预约和真实派发，availablePageStatus 的截图/坐标通道限制仍为必要保护；Navigation及PersonalDynamic的S04重复读取已退役。未取得D24及其他未闭合退役项的完整删除依据，不将当前仍有效的冷启动、目标、部分证据及期限保护当旧代码删除；本批无生产修改。
- 联合回归映射：A04 blockedObservationDoesNotOccupyActionQueryLaneAndActionLaneStaysExclusive（查询槽）；admittedLocalStepRunsWhileScheduledObservationIsBlocked、admittedDriverCanConsumeLocalWorkWithoutFreshPageButCannotAuthorizeFromOldEvidence（驱动）；localRefreshBudgetDoesNotWithdrawCurrentEvidence、contentChangeDuringNodeReadReturnsReadOnlyPartialEvidence、finalWindowMismatchWithdrawsEarlierObservationEvenWithoutContentEvent（页面）；A03 reservedActionDoesNotWithdrawPageFactButActualDispatchAndWriteChannelRemainProtected、childResultConsumptionRetainsObservationDemandAndDefersNewDriverUntilParentResumes（写权/交接）；B03 personalListUsesOnlyAvailableActionWithoutAddingSlots（S04调用消费）；公共返回unknownReturnReceiptRecoversThroughRealRuntimeAndFreshPageControl（真实结果）。S05增强现有A04 authorityHandoffReusesCurrentObservationWithoutNewReadOrOldOwnerPermission：原零重复读取、旧权拒绝断言保留，联接局部预算失败/旧完整证据复用、内容真实变化后旧结果拒绝、独立采样恢复及直接父权归还。未新增测试文件/用例或调整既有预期。
- Q01–Q11：现有退役证据复核、职责与所有权不变、局部失败不升级、必要安全与原业务保持、真实回归增强、不新增接口/线程/等待/补偿。D02/D04/D17/D22/D24、被动采集延迟、全部消费者及技术退役未闭合；候选CI_PENDING，真机NOT_RUN，尚未最终验收，不核销。


## S04｜非技术争议部分：现有完整页面证据消费（候选 / CI_PENDING）

- 基线 `21b5dbc8712613a32aec6b6ac5f67692f4071a9c`，S03修复 CI48695601711 success；仅独立分支，Main不动。四主业务首次驱动已有currentPage复用；私聊/招呼父结果、动态父返回、附近结束、消息frame及发送/返回均保留独立结果观测；会话/资料/个人动态入口已复用Navigation.readExistingOrFresh。动态详情内容准备已有脱离页面动作当前性治理。
- Navigation.returnToComponent 首次未预约返回仅复用仍当前且唯一匹配来源的完整页；目的页确认、已预约/未知结果的两次独立观测及最终tap/坐标/写权均保持。PersonalDynamicTransaction 同次 settledTransition 两次独立到达确认的最终页仍当前则直接消费，否则原refreshPage；后续调用、动作和子结果仍独立刷新。两处退役无独立语义的再次读取；不改变页面规则、动作目标、节律、授权、安全或业务流程。
- B03 原 personalListUsesOnlyAvailableActionWithoutAddingSlots 增加读取次数断言（首次来源1+到达2，正常返回前列表1+目的2），原动作次数、结果、其他失败/未知保护用例保持；没有新增测试文件/用例、生产字段、线程、接口、补偿。Q01–Q11：原处退役、职责/依赖/所有权不变、局部消费、不增加前置、结果/异常保护不变、原回归增强、复用现有能力、无预留与补偿。
- D02/D04/D17/D22及其他部分证据、全局版本、目标重确认、期限技术边界仍延期；未宣称全量消费者闭合。S05退役联合验收及真机NOT_RUN；CI_PENDING，不核销。


## S03 CI 修复｜交接回归准备流程（CI_PENDING）

- 基线 17f12fd46597a08c869dc81d340276698fd2ac5c CI48693697794 failure。架构检查及 app/OCR APK 构建通过，runtime 52项测试中1项失败，APK发布跳过。原始报告 artifact 16476594124 的 TEST-com.freedom.runtime.RuntimeAuthorizationTest.xml 证实新增交接用例在第710行初始 await 超时（Expected page delivery），未进入实际结果消费验证。
- 测试替身改变叶事务文本需求后仅等待被动采样；原自动驱动先于计划采集、单业务执行时不做竞争采集的现行时序不能保证此准备方式。测试在首次合法授权后使用原 refreshPage 显式取得子事务页面，并新增文本及当前对象断言；实际交接期的观察、禁止新driver、无双方写权、父授权恢复、唯一准入等原断言全部保留。不改生产代码、不延长等待、不放宽断言。生产调度是否存在被动采集延迟仍不能据此排除，按原延期技术范围登记，独立真机/组合验证待补。
- 修复仅测试与原台账/检查点，待远端CI验证，不合入Main，不核销。


## S03｜公共调度与直接父子结果交接（候选 / CI_PENDING）

- Main 5e50058895187de3402cc553ba4262ae266146c0；候选基线 0785a707041261cdabce9147ac462f38be844f43 CI48691983005 success。用户授权继续S03；D17/D22等前轮延期技术问题不扩展。
- D08/D09/D10/D11/D12/D13：原 completeChild 在父结果消费期间以 returning 暂停双方操作权，但 driveAutomatic 仅核对根lease，可能在尚无当前叶权时启动新的根业务调用。入口、预约和实际调用前消费已有交接事实，不另建状态；调度观察、真实撤权及旧单在途执行隔离保留。原 needsPageTextLocked 以 recipientsLocked 决定需求，returning期间无分发对象并不代表尚在栈中的子事务不再需要文本；直接消费原栈叶与注册主业务声明，完成移除后才切换需求；不扩大文本采集范围。
- Q01 原位删除分发名单间接控制读取需求及根lease代替完整交接状态的错误关系；Q02 调度、直接父子权威状态仍归runtime；Q03 不阻断观察或无关平台能力；Q04 仅消费已存在的交接互斥，不增加业务准入；Q05 无依赖/接口变更；Q06 returning、children、lease所有权不变；Q07 原结果消费失败、撤权、回执、恢复机制不变；Q08 新增实际runtime交接与独立观察回归，待CI；Q09 复用既有交接及调度入口；Q10 无新增预留、字段、工作线程、等待期限；Q11 直接消费原权威状态，不加重试或补偿。
- A03 childResultConsumptionRetainsObservationDemandAndDefersNewDriverUntilParentResumes：父回调未返回时双方无写权，独立刷新仍保持原子文本需求，事件唤醒不提前启动新driver；真实消费成功后恢复原根授权和执行，不重新准入。保留既有嵌套交接、撤权、单执行槽、局部查询失败、物理互斥及业务原流程测试。目标重新确认、部分证据、期限技术问题仍延期；设备 NOT_RUN，CI_PENDING，不合入Main、不核销。


## S02｜页面当前性与动作预约分离（候选 / CI_PENDING）

- Main 5e50058895187de3402cc553ba4262ae266146c0；候选基线 3466c7c960482f5425fa2417808349351df12208 CI48690306441 success。用户要求先施工非技术争议部分，D17目标重确认、D22期限及其他未闭合技术问题延期，不扩大范围。
- D01/D02/D06/D13/D20：currentPageStatus 原将任何 pendingAction（即使尚未调用平台）视为页面不可用。仅预约并非页面变化，现有 PendingAction 记录实际平台派发尝试，实际未决调用（包括派发被拒绝而结果未知）与编辑器操作仍禁止声明页面当前。截图及坐标获取使用原通道门禁；submit、authorizeChild、completeChild、editor、refreshPage 保护不变。末次窗口复核正向不匹配直接撤销旧页，区别查询失败及内容事件。保留全局版本的当前写入证明，未改变页面解析及业务规则。
- Q01 删除预约等同失效的根因；Q02 证据与执行状态各归原所有者；Q03 预约不扩大为只读事实不可用；Q04 退役该不必要前置，实际未决及原操作门禁保留；Q05 无新依赖/公共能力；Q06 原PendingAction新增唯一真实派发尝试事实，不建平行状态；Q07 保留实际派发未知、撤权、局部失败和真实窗口变化处置；Q08 本子项有正反回归，S02未闭合的技术部分延期；Q09 复用原证据和物理通道；Q10 无预留机制；Q11 直接区分预约与真实派发，不加重试、缓存、线程或补偿。
- A03 reservedActionDoesNotWithdrawPageFactButActualDispatchAndWriteChannelRemainProtected：预约仍可查询真实原页、禁止伪造证据/旧授权、截图/坐标/再次动作/子授权/刷新仍按原条件拒绝，派发后不可将原页当当前，回执后恢复新样本。A04 finalWindowMismatchWithdrawsEarlierObservationEvenWithoutContentEvent：真实窗口不匹配无须等事件即可撤销旧页，原租约保持。未执行真机，CI_PENDING，不核销，不合入Main。


## D01–D30｜公共运行层集中候选（S01–S03实际施工，S04–S05未闭合 / CI_PENDING）

- 授权施工分支 work/run-page-evidence-20261210，基线 1fa1d80601dca6d3beae72b27867cc7438d1c17b CI48682501772 success；Main 5e50058895187de3402cc553ba4262ae266146c0。用户批准 D01–D30、Q01–Q11，锁定本次治理范围。禁止改动规范、业务流程、节律、手势算法及观测系统实现。
- 最终实现方向：原 QueryAdmission 按观察与动作复核/编辑器两个物理生命周期隔离；现有唯一页面证据留存与当前用途判定分离；已授权 driver 不再由局部读取失败白名单决定；父子授权切换复用当前证据；真正需要页面的新动作/业务结果仍消费实际当前目标，旧授权及物理未决保护不变。原 RUN-AUDIT-01 台账也已记录历史真机 CONTINUATION_3_BUSY；本候选不把该历史事件冒充当前故障的唯一根因。
- 实施与退役：D01/D05/D06/D08/D11/D13/D20/D23/D25、X01/X04–X07/X10/X13/X15/X16 关联。复用原采集、调度、授权、重检及分发链；移除普通内容变化清空、已授权查询白名单及无条件父子授权失效；准入/交接/发布/唤醒改用当前有效证据，不以历史样本代替新事实；原动作窗口/编辑器共用独立有界准入槽，普通窗口/节点仍复用观察槽；已确认未派发不无条件废弃快照。父子文本采集需求变化仍清除旧样本。仍保留真实范围/拓扑/代次、写入前目标证据、物理结果与排空的保护。
- Q01 原位删除错误控制关系，不新增补偿；Q02 查询生命周期归 accessibility，证据/授权/调度归 runtime，业务解释不迁入公共层；Q03 局部读取失败与资源占用限制原能力；Q04 移除额外已授权驱动前置及无条件授权切换失效；Q05 模块依赖与接口不变；Q06 原page唯一留存、原授权及物理槽状态所有权不变；Q07 现行查询期限、真实失败、迟到作废和物理排空保留；Q08 本候选仅验证实际覆盖范围，不核销全部30项；Q09 复用唯一QueryAdmission、capture、driver、既有分发与重检；Q10 新增的第二有界查询工作线程仅用于已证实的观察/动作资源隔离，无新增缓存、队列积压、管理器、预留分支；Q11 删除全局驱动白名单与错误清空，以当前证据谓词消除旧隐含依赖。
- A04 新增观察阻塞时动作查询独立且动作槽串行、调度观察阻塞时局部driver可推进、父子授权复用当前事实且旧授权无权限；调整原A03交接测试，将无条件要求新版本替换为同一已证明事实交接及授权互斥（原独立结果采样/撤权/目标安全断言保留）。
- 未闭合：D02/D04/D17/D22及S04完整消费、D24等剩余退役与S05联合验收。坐标请求没有足够的可重定位业务目标，不能直接取消最终派发的当前证据校验；具体目标重确认契约仍需完成，部分证据也不得当作完整树。1500ms及4500ms现行期限未改，不宣称已证明数值必要或消除迟到部分结果丢弃；需要设备耗时及实际平台并发证据。本次没有通过增加未经裁决的期限掩盖缺口。候选 CI_PENDING，Android真机NOT_RUN，不合入Main，不核销。


## R03-01 关联 R03-04｜动态内容准备与页面动作条件分离（候选子项 / CI_PENDING / 未闭合）

- Main 5e50058895187de3402cc553ba4262ae266146c0；候选基线 91832d1c5403856e343c2e6640a6ba5603951e69 CI48681577347 success；完整保留并行提交的准备阶段证据复用及独立采样保护。源码事实：DynamicText.count 在 capturePage 已成功交付独立像素后，以原页 isPageCurrent 拒绝识别结果；DynamicReadingTransaction.plan 又在内容准备后以原页当前性拒绝计划，导致同一已进入子事务重复准备。原 execute 已先确认当前页、归属结构及 entered，后续 submit 仍重新校验当前页、授权及统一物理执行。
- Q01 退役只读计算及准备阶段错误前置，不补偿；Q02 已采像素识别由OCR负责，阅读计划由所属事务负责，动作有效性由原执行链负责；Q03 原页变化仅限制依赖该页的后续操作，不撤销已取得事实；Q04 取消识别结果接收及本次计划建立的原页动作有效性前置，保留原预算、有效子授权及下一步当前页确认；Q05 不增依赖、不让公共层解释业务；Q06 计划仍由原子事务所有者写入，撤权后不建立；Q07 原截图失败、OCR失败及时间上限报告和处理不改；Q08 本消费路径有回归，完整局部证据消费仍未闭合；Q09 复用原计划、原授权、原页面校验；Q10 无新增预留能力；Q11 不新增生产缓存、字段、重试、定时器或旁路，移动现有计划后判断至依赖页面的步骤之前，删除识别结果的重复原页限制。
- B03新增 detachedReadingPreparationSurvivesContentInvalidationWithoutAuthorizingOldPage：现有平台替身模拟内容准备期间原证据失效、未知结构无动作、重新确认所属详情后不重复准备、实际返回闭环；原准备时间不计入批准阅读间隔等测试保留。新增测试使用拒绝截图替身验证原生数据/局部缺失时的准备路径，并未直接验证真机截图成功后的 OCR 异步链。原阅读计划算法、参数、内容采集预算、当前页识别及动作门禁不变。全局版本限制尚存：业务定位与最终派发之间的异步间隔仍缺独立目标复核；不擅自删除，不核销 R03-01 或 R03-04；设备 NOT_RUN，不合入 Main。


## R03-01/R03-03 关联候选｜现有页面结构证明的消费复用（CI_PENDING / 未闭合）

- Main 5e50058895187de3402cc553ba4262ae266146c0；前候选 284dec46cb82e943fd7b048e06b1d316d16e83ca CI48679871708 success。结构识别证据：ConversationTransaction 使用 sourceMatches、locateSelectedRow、PageTree 内节点身份、可用性及触控区域；ProfileTransaction 使用 origin、avatar、profileSurface/profileId；PersonalDynamicTransaction 使用 profileShell/tab；DynamicReadingTransaction 使用 sourceMatches/locateRegions；各自负责目标。物理执行端 GestureIntent 仅持有坐标区域，PublicRuntimeImpl.actionGuardRejectionLocked 与 WindowQuery.validateActionWindow 复核授权、窗口、遮挡及修订，不能证明相同窗口同一坐标仍属于原业务目标。普通内容事件不证明目标变化；但删除全局修订条件而不复核目标亦不能证明目标未变。此项继续登记，不引入第二套业务识别/安全机制，不解除现有写权断言。
- Q01：直接退役准备阶段已有当前证据仍必读的调用条件。Q02：业务/事务传入原页面结构谓词，Navigation 复用原证据供应，不替业务识别。Q03：已有证据不匹配仅回到原 bounded read，不否定其他消费者。Q04：首次动态详情及会话/资料/个人动态入口准备无需强制独立采样；真实结果确认继续 fresh read/confirmed。Q05：原 transactions→runtime 方向不变；无反向业务依赖。Q06：不改变页面、授权、动作及业务状态所有权。Q07：复用原 read 的有界重检和实际失败报告，不增加重试层。Q08：现有证据复用与独立采样正反保护补齐；全局内容修订、部分证据消费仍未闭合。Q09：复用既有 currentPage、isPageCurrent、read 与原业务结构识别。Q10：仅实际入口准备消费者，无新接口、缓存、状态、线程、管理器。Q11：避免重复平台读取，保留明确独立采样与最后写权复核。
- A03 既有 unknownReturnReceiptRecoversThroughRealRuntimeAndFreshPageControl 增强：同一现有页面实例可被准备消费、confirmed 必须取得更新版本且间隔不少于500ms，原动作未知/真实返回/授权断言保留。DynamicReadingTest 两个既有代理接入 currentPage；不把已有对象冒充独立采样。此项与 R03-03 相邻但仅修改入口准备，授权切换清空及其他消费者尚待统一裁决。未改变业务目标识别、手势参数、发送校验或规范。设备 NOT_RUN，不核销，不合入 Main。


## R03-01｜末次窗口复核真实结果与证据失效分离（候选子项 / CI_PENDING / 未闭合）

- Main 5e50058895187de3402cc553ba4262ae266146c0；候选基线 e62ee5df3a108f344b1bed50ae7ef2543aadb5cd CI48676374617 success。事实：PublicRuntimeImpl.capturePageOnce 原将末次 activeWindow 任意失败经 nullable next 统一转 STALE；reportUnavailable 对 BUSY/预算保留仍有效的旧页、对 STALE 撤销，因此末次局部预算失败绕过已有隔离。首窗及节点 Rejected 原亦丢失结构化原因。
- Q01：直接退役错误分类，不加重试或补偿。Q02：供应层如实传递平台结果，不代替消费者判定业务。Q03：局部 BUSY/预算仅失败本次读取，不撤销仍有效旧证据；真实 NO_WINDOW 仍撤销。Q04：去除末次复核失败必等于 STALE 的错误前置，不降低成功复核要求。Q05：原有 runtime→accessibility 依赖方向不变，无新编排。Q06：原 reportUnavailable 持有页面失效，原 reconcileLocked 持有真实范围与授权变更，保持所有权。Q07：真实 Rejected 原样返回（含阶段），范围/代次/真实窗口不一致仍 STALE，Partial 窗口不当作成功页；复用现有局部/全局失败处置；报告在锁外发起。Q08：末次查询局部失败及真实窗口丢失正反验证，R03-01 整体未闭合。Q09：复用现有 Rejected、reportUnavailable、reconcileLocked，无新状态。Q10：只改既有采集链及测试，不增功能/预留分支。Q11：使用原结果类型替代 null→统一 STALE 的间接路径，不新增缓存、线程、重试、授权机制。
- A04新增 finalWindowQueryLocalFailurePreservesCurrentEvidenceAndSourceReason、finalWindowQueryActualLossWithdrawsEvidenceAndPreservesSourceReason，保留原安全断言及 CI 门禁。失败不会发布新页。实际范围变化优先按原失效处理。A01 普通内容全局修订、A02 isPageCurrent 的复合语义、A03 部分证据消费者尚未闭合：在坐标请求不能独立重新证明业务目标前不删除必要安全校验；不以该子项替代 R03-05。设备 NOT_RUN，不核销，不合入 Main。


## P1-04｜节点采样边界候选 CI 修复（待复验 / 未闭合）

- 068e3e2549d4727b1faf1c67ff1aebbd0e4ebfac CI48675710908 failure：架构、主程序及 OCR APK 构建通过；运行层45项测试1项失败，contentChangeAfterNodeReadPreservesDetachedEvidenceWithoutWriteAuthority 的 RuntimePageObservationTest.kt:733 错误比较两次独立 NodeSnapshot 实例。NodeSnapshot 非 data class 且无值相等实现；不是该断言所称的证据内容差异。
- 仅修复新增回归测试：平台替身记录本次节点查询实际返回的原对象，断言部分结果同一对象、与上次快照不同对象，保留修订、旧证据失效、部分证据不能授权、有效租约连续性全部断言。生产源码、架构门禁、原测试、工作流未改。候选 CI_PENDING、设备 NOT_RUN。下游审计已核对四主业务解析器及公共导航、资料、会话、动态、消息事务：完整树条件涉及唯一目标/遮挡/负向证据，禁止直接将不完整树当完整写权证据；后续仍需具体消费需求及重复读取裁决，未闭合，不合入 Main。


## P1-04｜窗口复核与节点采样时段分离（候选 / CI_PENDING / 未闭合）

- 前候选 367d48e3ff23c0279108b3fc4a3589c329dd6073 CI48673836351 success；Main 5e50058895187de3402cc553ba4262ae266146c0 未变。
- Q1：capturePageOnce 原把第一次窗口读取到最终复核全部纳入节点内容一致性要求，读取前普通内容改变也拒绝新树。候选在原锁内取得节点采样开始的真实状态，以节点读取开始修订标记快照；节点采样期间/后发生内容变化仍不发完整写权证据，而按真实 Partial 返回。Q2：读取前局部内容改变不再否定随后新采样；仅影响已有旧页及真正跨修订的结果。Q3：保留真实窗口/范围/代次/授权/写后失效及实际物理写互斥；退役节点尚未开始时的内容静止要求。Q4：窗口证据与节点证据分别由原采集链提供，不以通知冒充业务页面身份。Q5：原方法原锁原状态，未新增缓存、线程、接口、重试、补偿。
- A04 新增采样前内容变化可接受新证据、采样后内容变化保留真实只读结果且旧页/部分页不可获写权；原采样中变化测试保留。并发加入读取的真实拓扑变化拒绝断言仍全部保留，原测试注入的单纯内容变化改为真实拓扑修订，另有前后内容变化正负反证。无完整当前页仍不得新准入或提交动作。生产改动仅 runtime/control/PublicRuntimeImpl.kt，测试及登记同步。P1-04 尚需实际下游局部消费与目标安全审计，P1-05 未闭合；设备 NOT_RUN；不得核销或合入 Main。


## P1-04｜已授权事务驱动与局部页面读取分离（候选 / CI_PENDING / 未闭合）

- Main 5e50058895187de3402cc553ba4262ae266146c0 未移动；前候选 edb2ade3a568b8d9fccf3c5486a59137cf3efa97 CI48671585518 success。第02分片要求只读观察、任务准备、最终写入许可分离，主业务合法授权连续性不因局部条件不足撤销。源码 tick 原对任意读取失败不调用 driver，driveAutomatic 原对 page==null 一律拒绝，已准入根租约和未准入等同限制。
- 五问：Q1 原授权有效但无法驱动自身非页面工作，候选补该路径及负向旧证据/新准入回归，完整动作消费尚未闭合；Q2 原局部失败扩大至全部已有业务驱动，现仅限制依赖证据的真实操作；Q3 退役已有授权必须有完整页的调度前置，保留真正平台范围、订阅、单在途执行、未回执物理互斥和新业务正向准入；Q4 公共层协调授权及执行，业务自行判定下一步条件；Q5 原位调整两处，复用原预算分类及调度，未加线程、缓存、状态或重试机制。失败范围仅预算/忙/STALE/节点不可用，真实平台不可用及撤权不放行。未放宽任何 UI 写入、子授权或完成结果门禁。
- A04 新增 admittedDriverCanConsumeLocalWorkWithoutFreshPageButCannotAuthorizeFromOldEvidence：实际公共运行层自动 worker、局部预算失败、旧页失效、有效租约、旧证据子授权拒绝、业务主动延期及无完整页不再准入。只测试 JVM 平台替身，真机 NOT_RUN。原调度及动作安全回归保留；P1-04 剩余部分证据消费、动作目标新鲜性及 P1-05 全量反查未完成，不核销，不合入 Main。


## P1-01～03 候选 CI 修复（待复验 / 未闭合）

- 候选 8e5a2bc60883e2876142646370bd2011fa226a0b CI48670449437 failure：架构及双 APK 构建通过；行为组 DynamicFeedTest 12、NearbyPageTest 9、GreetingListTest 6 失败，日志均为 IllegalStateException，源码定位三个测试模块的旧 PublicRuntime 动态代理缺 currentPage 分支（分别2/6/1处）。发布检查因行为组失败未运行。
- 仅补齐已有测试代理的现有快照读取契约：沿原 owns/lease 谓词返回同一证据，不调用 refreshPage、不增加授权、不忽略其他未知方法。DynamicFeedTest 既有用例追加首次0次刷新及后续1次独立刷新断言，原业务/安全断言保留。生产源码、架构门禁、工作流和测试登记不改。下一候选 CI_PENDING；设备 NOT_RUN；P1-04～06 尚未施工，不核销、不合入 Main。


## 公共页面证据职责第一批｜RUN-01～04 续施工候选（未闭合 / CI_PENDING / 设备 NOT_RUN）

- 基线 Main 5e50058895187de3402cc553ba4262ae266146c0 CI48665437697 success；前候选 99a801f8d32f6e9c68eaea39a9b83edfda71e1fa CI48666503229 success。本次仍独立候选，不合入 Main。
- RUN-01/04：真实平台窗口/连接/配置/中断及查询预算是读取边界，普通内容修订不再中途终止节点遍历；变化期间已取得的节点仅以 Partial(STALE) 交付，不进入当前完整写权证据，不冒充同一时刻一致树。原始修订仍保护新动作，事件去重不能证明目标未变，不把合并当作安全证明。事件发生在前后窗口查询的其他边界仍可能拒绝当前读；后续安全动作活性与更细目标复核待审计，不宣称解决真机根因。
- RUN-02：局部预算及忙不直接证明当前页面无效；实际刷新结果仍按真实失败返回，不用旧页冒充新采样。真实窗口/范围/写后失效及未决动作保护保留。
- RUN-03：PublicRuntime.currentPage(authorization) 只提供现有当前证据且不新增缓存，四主业务首次执行优先消费准入后已有证据，其余主动刷新及独立结果复核不改；架构白名单精确新增此公共业务只读接口，EditorRuntime/CaptureRuntime 不扩权，原负向检测保持并增加跨角色反证。
- 五问审查：Q1 完整闭环：首次消费及局部失败路径有候选实现；变化部分证据的下游消费、目标新鲜性及全量调用链尚未闭合，留 P1-04～05。Q2 局部扩大：普通内容不再中止节点遍历，预算/忙不撤销仍有效的同窗口快照；原始修订仍保守限制新动作。Q3 前置条件：退役刷新起点清空、首次必读；真实窗口、运行代次、写权、物理安全及独立采样保留。Q4 职责：供应原始事实，业务解释目标，执行层守住动作安全；不新增消费裁决者。Q5 精简：复用原当前页谓词、修订、队列、快照及授权，不新增状态、线程、缓存、重试或旁路。实际不同窗口即使通知未到也撤销原页；已保留的当前页不报告全局PAGE_UNAVAILABLE，局部失败仍直接返回调用方，底层查询记录不改。已有部分原因保留，不被普通内容通知覆盖。A04 新增局部预算与内容变化部分证据回归；原真实失败、并发刷新新修订拒绝、授权及动作保护不改。候选CI_PENDING，真机NOT_RUN；未核销。


## 公共页面证据职责第一批｜RUN-02 刷新起点退役候选（未闭合 / CI_PENDING / 设备 NOT_RUN）

- 施工基线 `5e50058895187de3402cc553ba4262ae266146c0`，Main CI48665437697 success；已确认并行观测、阅读间隔成果均保留。仅临时候选分支施工，未授权正式推送 Main。
- Q1职责：公共运行层拥有当前证据供应；发起新读取不是实际页面失效事实。Q2目的：原刷新先清空曾间接限制旧证据上的动作与新采样重叠。Q3必要性：保留现有范围、真实失败、修订、授权、写后失效及动作安全门禁；若读取期间实际物理写尚未回执或编辑器在途，不发布该次采样。Q4影响：单纯开始读取不再撤销全部下游的已有当前证据；真实失败仍由原路径处理，局部失败与只读消费边界待统一裁决。Q5简洁：仅原 capturePageOnce 收敛，不增状态、缓存、线程、重试或接口。
- A04 新增 refreshKeepsCurrentEvidenceUntilSuccessfulReplacement；原 failedReadInvalidatesOldPageAndRecoversFromEvent、joinedRefreshRejectsCaptureInvalidatedByNewRevision 及授权/动作安全回归保持。候选 CI_PENDING；动作/编辑器并发组合、真机及 RUN-01、03、04 未闭合，不核销。候选工作流仅增加独立分支触发，禁止带入 Main。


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

- 本轮首页退役重构 DB01–03：候选起点 `1dd608adfec01b9deb6b37fd48483e59d91671f0`；DB01 `3f772f04481028b799bce814eb1781c5d2f21463`，DB02 `a8143fd9da697f641553f0aeffcd21c18ce5d706`，DB03 生产候选 `004e6d4747b246c5574f1eccc8f7aa3856eb1790`。只静态核对首页、详情、宿主与公共手势；首页286→229行。实际退出动作、原生事件等待及真机刷新效果待验，构建/设备 NOT_RUN；未推送分支或 main；下一步 DB04 统一验收。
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

## DIRECT-DECOUPLE-01 — 旧中央运行层测试与门禁退役（02 前专项）

- 基线：79fc141bcebb325381b8bbb37f323d5b543ef502；仅测试、检测与治理记录，不修改生产代码，不恢复中央运行层。
- 移除已经不存在的两个 runtime 测试文件的 83 个有效登记位置；历史断言可在删除前 Git 基线 f117d306c3e12f1d2536e9f7de41e6f2d88629b5 追溯。另删除 App 的 8 个中央投影/运行控制夹具用例及私聊旧租约重入用例 1 个，名称：hostActionResultAdmissionPreservesStatusDistinctCauseAndEndpoints、hostPreservesPointerReleaseEvidenceWithoutSynthesizingActionBoundary、hostPreservesReadFailureAndLocalNodeEvidence、runtimeStopRestartAndNewExecutionDoNotAwaitIncidentAssociation、runtimeHostStopRestartAndChildConsumptionRemainIndependentOfPublicationLock、runtimeStopRestartDoesNotAwaitUnrelatedAdmissionPreparation、runtimeOwnFactPreparationMustNotHoldAuthorityThroughStopAndRestart、runtimeChildReturnAndPhysicalDrainDoNotAwaitObservationValidation、deferredRootRequiresRealInboxBeforeNewLease。此为旧实现测试退役，不代表相关有效保护已经核销。
- 取消检测器对 runtime 模块、旧接口、中央注册、租约授权及观测转发的存在性要求；替换为禁止旧模块/包重新出现的负向检查。更新真实 17 模块依赖、直接调用角色及无障碍 PageSnapshot/readPage 边界；保留平台原始接口、真实物理手势、输入、截图、数据及业务隔离保护。编译探针保留独立模块内部可见性检查；旧动态业务退役探针因硬编码中央注册路径退役，后续按实际直连路径验证物理删除、构建与 DEX。
- 原有效语义仍待闭合：真实节点/事件、实际入口、物理排空、停止隔离、父子结果、观测非阻塞、异常及数据安全；不得用旧租约、旧调度、旧中央投影恢复测试。剩余含旧类型的混合测试随对应独立接口施工处理，不删除有效业务断言，不以兼容层消除编译错误。
- 当前非最终可构建候选；生产旧调用残留仍应被负向检查阻断，CI 未通过前不得记为验收。02 尚未开始。

## NRT-S06-R3 消息事实下游越权裁决退役
- 基线 7eabb6d1e155bcd8c82937453d3ee347449da35a；生产候选 86cbde02eb0eb04c320321889bf557b678118f74；7个连续提交，7生产文件 +89/-338。
- NRT01–21：正文唯一性、裁剪门槛、OCR重复证明、历史正文资格及局部覆盖治理；保留原生识别配置、物理传输、历史身份及回复范围。日志补充第一现场。
- 静态定向检查已执行；原始正文优先，局部结果保留证据，混合表情准确性及历史部分目标消费待验证。构建 NOT_RUN，设备 NOT_RUN，不核销，不宣称正式验收。


## FAULT-RESP-20261221 — S01–S10 累计故障职责治理

- 原始基线 e8e2e60bc5cd84ba0b769c8fd9bf46107a26e497；生产候选 e5f6830ff100d529bd2ab14816880ea6d36dca1d；35个连续候选，17个生产文件 +267/-423（净-156）。
- 已实施：发送前己方ID缺失否决退役；私聊昵称缓存直入退役；当前回复范围、历史关联、草稿重放、上下文及访问清理部分收敛；未关联消息按联系人保留最新采集批次，已关联历史及回执保留；OCR重复资格检查、手势重复窗口证明、动态详情重复遍历及会话根节点集合收敛；无消费者查询、结果投影和clearVisit完成参数退役。
- 未结：发送后uniqueId及真实发送状态证据；历史未发送任务占用、访问续接及当前目标资格（62522595修改已由de4ef4f2撤销）；未关联事实不等于可发送目标；独立保存覆盖旧未关联批次的容量、顺序及升级兼容性待验证；OCR绑定拒绝根因、手势队列及物理安全、详情固定布局与局部失败范围仍待证。不得把部分退役记为完整核销。
- 静态差异与定向消费者检查完成，非全仓编译证明；CI NOT_RUN，设备 NOT_RUN，main未合入。S11统一推送及构建待执行；本专项保持PENDING，不进入核销索引。

## MN01 — 文本发送原生集合证据收敛（PENDING）

- 施工基线 ffe502e13de55ee4cba722b4a9a363c288ef3428；生产候选 4d57244e8fb5eed9a5348c0d509cd9d31635973c，3生产文件 +33/-37（含必要事实注释，净-4）。
- 继承发送前历史ID缺失不否决发送；退役 outgoingNodeIds/outgoingIdentity 及历史 uniqueId 差集，使用发送前可选 rowCount、发送后原生列表行号及己方头像标记消费本地新增行事实。计数包含通知，行号不是永久身份，缺失不作为发送准入门禁；明确失败/未知及发送回执保留。不改图片发送、OCR、手势及父业务规则。
- 七份实际节点树离线事实核对：输入未发送19行→刚发送20行（新增己方19）；稳定20→22有两个己方新增位置；22→23仅新增对方22。此为采样结构核对，非Kotlin执行或真机验收。前插旧历史/重载可能使行号重排，不能将当前追加假设推广为永久身份；真实失败、瞬态状态及并发人工发送仍待证。候选对多己方新增位置交付UNKNOWN。
- CI NOT_RUN，设备 NOT_RUN；旧接口主分支索引定向检查及本次三文件差异核对已完成，尚无完整候选树编译证明。未推送分支、未合入main、不进入核销索引。下一步MN01-R1：剩余发送证据边界、接口及实际回执交叉核销；证据不足项单独延期。

## MN02 — 原生消息采集与OCR需求收敛（PENDING）

- 继承MN01-R1候选 7893008189b7247c8fb58f0d8459eb0b14e879d8（1生产文件+10/-6）；状态节点查询收敛至新增己方行，发送前可选计数异常不阻断点击。原生发送状态及集合重排仍需设备证据。
- MN02生产候选 e1bddc0088a93619e3b3d742d6219b8c2040ecd2；4生产文件+43/-28，净+15（含事实注释、可选原生属性和顺序分支）。保留局部rowIndex原合同，增加独立原生nativeRowIndex/nativeRowCount事实；单列表且原生位置完整、无重复时直接按集合顺序，否则沿用现有坐标顺序。原生位置/计数缺失不拒绝采集；OCR完成或失败保留这些属性。
- currentReplyRange改为直接消费原生MessageRow；确定当前范围无可用正文且无裁剪需求时不截图、不OCR；移除ocrCandidates/recognitionCandidates中转，消息事务决定候选范围。有回复需求时暂保留现有历史关联所用可见正文锚点，尚未实现逐条最小OCR范围；不能因跳过旧行文字而制造新身份或重复发送。现行requireLatest滚动门禁尚未改动；历史关联语义、私聊及招呼计数未改。
- 七份原始节点树离线检查：每份列表暴露行号均非负、唯一；刚进/输入未发送待回复行18，刚发送/稳定/22行样本无待回复尾部，23行样本待回复22，独立6行样本待回复3/4/5（首行系统通知）。不冒充Kotlin运行。CI NOT_RUN，设备 NOT_RUN；旧接口消费者定向检查及候选diff核对，未全仓编译。未推送、未合入main；保持PENDING。
- 下一阶段MN02-R1：原生采集与回复范围职责分离（原计划MN03），核销滚动状态前置拒绝、原生事实交付及OCR历史锚点依赖；证据不足单项延期，禁止新增机制。

## MN02-R1 — 原生采集与最新回复范围分离（PENDING）

- 基线 0ab941bbc22502e6f5bfbd9ef7e858ed582b2291；生产候选 23f6dba217d6ec39beb0089b34f9f3cdb8d17f01、5bd683d1d410dad267f1f181dfc705c90c5aceb3。四个生产文件实际阶段差异+50/-29、净+21（含注释）；不增加生产文件、运行机制。修复上一候选引用不存在的MessageKind.SYSTEM编译缺口（原生解析不输出独立系统通知行）。
- 退役requireLatest参数、NO_UNIQUE_LIST/STALE采集状态及提前拒绝分支。原生列表可读即采集；atLatest为集合尾部事实，优先使用原生最后集合位置/总行数（包括通知），原生位置不足时沿用既有滚动属性；列表归属或最新端不明仍交付可读行。消息事务仅一次裁决最新回复资格，旧页或未知最新端记录LATEST_RANGE_UNCONFIRMED并返回既有RETRYABLE，不执行OCR、AI或发送，也不以旧页重写最新历史链；未新增持久化旧页事实的机制。原先这些情形会经采集失败交付FAILED，RETRYABLE允许父业务沿既有规则返回且不记为完成访问，属本轮明确边界调整，待真机确认。
- 消息事务一次计算原生回复范围，recognizeMessages仅消费传入的原生观察及范围，frame复用同一局部索引映射，不在OCR后重新计算回复范围。OCR正常/失败保留atLatest。当前仍保留历史锚点相关OCR候选，未实现逐条最小范围；历史数据及发送回执规则未改。
- 七份真实节点树均为单列表可见行：总数19/19/20/20/22/23/6，最后原生行18/18/19/19/21/22/5，均处于最新端。仅核对离线数据；没有实际非最新页、集合属性缺失或重载样本，不能宣称这些边界已真机验收。定向扫描主分支消费者及累计修改17生产文件，旧requireLatest/采集STALE/NO_UNIQUE_LIST未见残留；图片发送原有单参数parse调用不需改动。CI NOT_RUN、设备 NOT_RUN，未完成全仓编译；不进入核销索引。
- 下一阶段MN04（原计划）：OCR按实际回复及上下文内容需求收敛；历史关联所需正文锚点须与MN06交叉治理，不盲目删除、不制造新身份，不新增控制机制。MN03剩余新增范围/重复遍历事项保留至后续MN07/MN08，不冒充全部完成。

## MN03 — 原生范围按需查询与重复解析治理（PENDING）

- 本轮基线 e5b9f63fa2f73c1b17750d5a51b90db6d7e6cc16（44候选）。生产候选 998171486ee8b29feefb95ad945627d7d2c6c26f、367b750f7d01cf34db1ac74b9597d2ab617012db；仅MomoMessages.kt，实际阶段差异+29/-31，净-2（含事实注释）。累计生产候选领先原main 46、落后0，17生产文件+393/-515，净-122。
- MN03-01/02继承MN02-R1，不重复施工。MN03-03/04：文本发送确认先取直接集合子节点位置，只在既有[before,count)范围查询己方标记；无需全列表搜索头像再逐条追溯集合位置，保留同根方向标记、明确失败、UNKNOWN及回执合同。不把行号当永久身份。普通解析复用单根既有局部节点、直接使用已取得根节点、资源ID优先筛选，已明确非文字媒体不继续遍历正文载体，移除重复载体构造及无消费者的可空结果。MN03-05：子树访问RuntimeException的影响限制到对应子树，继续采集可读兄弟；不重试、不新增状态/门禁。异常样本及部分采集完整性仍未真机验收，不能保证所有属性异常均已局部化。
- 七份原始JSON实际离线检查：56个集合子节点中55个单消息根、1个通知、0个多根。连续五组比较：19->19为0/8；19->20为1/8且己方19；20->20为0/8；20->22为2/9且己方20/21；22->23为1/9且无己方新增。旧/新范围筛选的己方位置离线一致。查询范围非Android实际访问次数/耗时；未执行Kotlin、CI、设备测试。
- 历史数据仍要求完整可见重叠证据，发送后reconcileHistory仍采集当前可见窗口，不能为减少遍历而截断并伪造身份或覆盖已保存事实。MN03-03/04其余历史关联所需遍历、MN03-05异常边界待MN06/MN07交叉核销；MN08处理已经取得的对方新增事实。禁止为此增加缓存、轮询、等待、重复证明或任务状态。此轮仅局部生产施工与离线证据核对，不宣称MN03全部验收。下一阶段MN04按需OCR，保留尚未解除的历史正文依赖并列明延期。CI NOT_RUN、设备 NOT_RUN，未推送分支或合入main，不进入核销索引。

## MN03-R1 — 旧实现与并存路径返工（PENDING）

- 用户再次明确：先退役旧实现及消费者依赖，再以原生事实补齐必要缺口；禁止兼容层、新旧并存、旧机制备用、转移门禁冒充退役及无实际消费者的代码；必要事实注释保留。该要求记录于本专项，不擅改AGENTS.md及规范分片。
- 继承269e4cb7568f24e43a2a0a7b34c6f70deb6b21b8；生产候选af4c806f4785a98fdfd948472f4cd7846a192c51、4e76f5bfbd94d5a145d74e4a3a5dcdd3651fba1f。4生产文件阶段差异+47/-62，净-15；累计17生产文件+385/-522，净-137，生产候选领先原main49、落后0。
- 删除MessageRow.rowIndex、nativeRowIndex字段及MessageObservation.nativeRowCount字段，退役全部构造、OCR传递消费者；原生行号直接用于集合排序与本次临时证据，不另存位置模型。MessageEvidence.rowIndex为原持久化批次内序号，现仅在bindObservation按实际已排序列表生成，非原生位置或永久身份；原数据格式和回执不改。currentReplyRange直接选同一有序列表的元素下标，OCR保持元素顺序，frame消费同一范围，无重复范围判断。无需几何排序或滚动动作备用证明；位置不全仍保留原生子节点遍历所得的可读事实，不用旧坐标推断顺序。只有原生集合总数与实际末尾位置决定最新端，其他位置缺失不作为额外末端条件。
- 仍保留原有业务对最新回复范围的必要约束：末端无法确认时不自动发送，既有RETRYABLE，不恢复旧备用门禁。旧页/未知末端尚无独立历史保存路径；不得直接调用会改变最新历史链的旧接口伪造新链。真实属性缺失、乱序/前插/重载及发送失败场景待设备证据。
- 七份真实JSON由本轮离线重新读取：原生位置、总数、末尾和待回复范围均与原有记录一致（19/19/20/20/22/23/6；待回复18/18/空/空/空/22/3,4,5）。非Kotlin实际运行。定向读回四修改文件及图片、历史数据消费者，退役字段和滚动备用不存在于四修改文件；历史批次序号仍有存储、关联消费者，不能当成原生索引继续叠加。未全仓编译或真实设备验收，CI NOT_RUN、设备 NOT_RUN。未推送分支、未合入main、不进入核销索引。
- 仍未完成：有回复需求时历史正文锚点扩大OCR范围；发送后全可见窗口历史采集与历史关联依赖；不得再加兼容路径，应先退役该依赖及消费者，再以实际需要的原生事实/文字补齐。跨会话永久身份证据及未知发送保护不能用原生行号替代。下一阶段：MN03-R2，集中核销历史关联对非必要全窗口采集及OCR的依赖，按同一职责顺序实施，不重复本轮已退役项。

## MN03-R2 / MN03-R2-R1 — 新增原生事实直接消费及保存边界（PENDING）

- 继承16ab8181fa0cc9a9cfe82a24f3eb18a88efd0ad1。MN03-R2生产候选0fcdf3d9cd3eebe08694bac6a9a43f4726437fc5，4生产文件+120/-110，净+10。删除reconcileHistory、replyRequested模式及泛型project中转；outgoingSendStatus替换为outgoingSendEvidence，发送确认后交付实际新增原生行，历史保存不再重新解析整个可见窗口，不以保存结果覆盖物理发送回执。新增行只作为实际观察保存，不赋予未经证明的跨会话身份。
- MN03-R2-R1生产候选4d3a368c696d2542ddbdd160ff20da3d8b8093d1，2生产文件+21/-24，净-3。退役新增槽位的独立己方头像查询，方向确认和后续正文解释共享一次取得的原生节点条目；保留明确发送状态节点的独立查询。parseSlots直接消费条目，不重新读取槽位；普通解析仍按需逐槽读取。七份实际JSON离线检查连续追加场景19→20、20→22、22→23，新旧方向查询所得己方位置分别为19、20/21、空；这不是Kotlin运行或异常场景验证。原生子树部分读取与此前资源ID查询异常语义不完全等同，实际失效/混合方向/重排场景待设备证据，不宣称发送确认已完整等效验收。
- 退役历史关联时整体丢弃未关联观察、仅因存在未关联记录强制写入、旧版关联批次选择混入未关联记录的实现。已保存未关联事实继续留在现有History内，仍不进入已关联链、永久身份、回复目标或回执；独立记录不因后续关联成功而被自动清除。此项改变先前仅保留最新未关联批次的策略：保留所有实际未关联批次直至现有历史保留期/容量规则生效，不增加存储模型或保留机制。代价为重复观察可能增长、较早触发既有容量限制；尚未执行长期运行验证，用户需核实该保留边界。未修改保留期、容量或实际发送回执规则。
- 尚未完成：跨会话历史关联仍使用正文锚点，存在回复需求时仍会扩大OCR至可见候选；当前七份快照不能证明永久原生行身份，不能直接删除必要的重复发送保护或用坐标/行号/相同文本伪造身份。本轮未修改OCR选择及历史关联锚点算法，不将其标记为已退役。缺少证据的跨会话身份替代单项延期；后续从实际OCR内容需求切入，先退役可证实的非必要调用，不用新的兼容路径绕过旧关联。真实未关联记录长期增长和发送异常证据需设备验证。
- 截至生产候选4d3a368：相对原main e8e2e60bc5cd84ba0b769c8fd9bf46107a26e497领先52、落后0；17生产文件+452/-582，净-130。仅候选差异/定向源码及原始JSON核对；CI NOT_RUN，设备 NOT_RUN，未推送、未合入main，不进入核销索引。

## MN04 — 实际文字需求及局部重复OCR退役（PENDING）

- 继承cbfe1fa84931a50fa0a054761c591181c8e7f08f。生产候选36f814d64967e4e2f8032083ba7b1ab618d283cc及8ce3ed21aa015d976c61c9df5cf480204126b951；仅ContentSeparation.kt，累计本阶段+13/-21，净-8（含事实注释）。删除有可用整行文字后的局部OCR、无正文用途的图形区域OCR及局部结果再筛选；首次识别无可用文字且现有分离条件成立时仅补读剩余文字区域，每行最多一次。像素图形区域检测及原有文字/表情投影职责保留；不增加候选规则、服务调用机制、重试、兼容路径。原生可用文字原本不提交OCR候选，不重复添加检查。
- 在临时Kotlin独立控制流模型中验证6种模拟输入：可用文本、纯表情、无图形区域、左侧图形、右侧图形、无剩余裁剪区域；附加识别调用次数分别0/0/0/1/1/0，左右裁剪范围正确。该模型只复现候选调用条件和几何分离边界，非完整生产ContentSeparation运行、真实图像检测、真实OCR插件、Android构建或设备验证。原有区域OCR结果的额外诊断证据不再产生；需要真实混合内容样本核实整体识别等效性。
- MN04尚未整体完成：MessageTransaction.recognizeMessages在实际回复需求成立时仍选全可见OCR候选，ConversationData.reconcileLatest仍以正文锚点关联历史。现有证据不足以将原生行号用于跨会话永久身份；不能擅自删除防重发依据、降低AI相邻文本安全上下文或增加兼容层。该依赖必须单独按真实身份/实际正文用途拆分，证据不足延期。已确认已取得原生正文时不OCR、无回复正文需求时不OCR，不重复施工。MN05余下OCR故障和正文投影职责继续按原方案核销；本轮不再重复区域OCR退役。
- 截至生产候选8ce3ed2：相对main e8e2e60bc5cd84ba0b769c8fd9bf46107a26e497领先55、落后0；18生产文件+465/-603，净-138；MN专项相对继承候选净+18。CI NOT_RUN，设备 NOT_RUN，未推送分支、未合入main，不进入核销索引。

## MN04-R1 — 当前回复正文及必要前文按需识别（PENDING）

- 继承04c509d92ff8cc38aae5047965eaa2b0efd89f5e。生产候选53eee165597f6ab5d508052a9c90e95a9444c726、e4ddbb9ec3a5281e155955ee8f0d10aa8cdc5f0b。本阶段4生产文件实际差异+46/-25，净+21（含必要事实注释）。删除仅查询当前task的旧接口，替换为同一次既有数据读取交付任务及当前联系人是否有实际已保存历史/任务的事实replyFacts；不保留旧入口，不增加独立数据查询。消息事务负责正文需求范围，数据组件仅提供现有事实。
- 无已有历史及任务时，原有AI上下文只消费当前回复目标，但保留precedingText实际相邻安全上下文。OCR候选限于当前回复范围及最近可用前文所需区域，已有可用原生前文之前的候选不读取；未知方向不进入此类文本上下文。若原生前文未暴露正文，复用一次既有截图和原有倒序识别循环，取得最近可用前文后不再识别更早的正文。无当前正文需求或无待识别区域时不截图/不OCR。当前回复目标原有方向、范围、30条上下文容量、AI安全逻辑、发送及任务回执保护未修改；不新增调度、缓存、重试或额外等待。新增局部变量仅表达本次识别已取得的前文事实。
- 8项独立Kotlin控制流模型实际运行通过：无范围、原生正文及前文均可读、原生前文缩小范围、最近OCR前文即停止、更近前文不可读时继续、未知方向排除、既有历史仍保留候选、无正文需求。此验证只复现候选选择及倒序循环条件，不是生产模块/Android构建、真实图像、插件或真机测试。定向候选读回核对旧data.task接口退出及complete签名消费者，主分支索引仅见消息事务消费者，不冒充完整候选树编译。
- 尚未完成：已有历史或任务的联系人仍需正文锚点参与身份关联，OCR可见候选范围未整体退役；不能用原生行号替代跨会话身份。已知联系人实际AI背景范围及身份依赖须后续集中核销；本轮不增加兼容机制掩盖证据不足。未识别的更早正文不再于首次访问补入历史，原生行事实仍保存；可能影响下一次历史锚点匹配与背景完整性，待真实连续访问验证。刻意未识别的行仍可能影响原有整体采集状态PARTIAL，未将其冒充OCR执行失败；原有采集状态语义及OCR实际失败边界留MN05核销。无实际前文时仍可能遍历所需的全部前文候选；未对识别耗时或七份JSON推断实际OCR次数。
- 截至生产候选e4ddbb9：相对main e8e2e60bc5cd84ba0b769c8fd9bf46107a26e497领先58、落后0，18生产文件+504/-621，净-117；MN相对继承候选净+39。CI NOT_RUN，设备 NOT_RUN，未推送、未合入main、不进入核销索引。下一阶段MN05——OCR失败及文字结果职责收敛；跨会话OCR锚点范围单项延期至MN06历史关联，待证据，不重复本阶段施工。

- MN05（待验收）：生产候选0d41c8575e27f71d24ba18ba2c60dba85c717b57，MessageVisualOcr.kt +6/-11。删除OCR整体采集完成度重判，保留原生采集状态；无有效文字或明确非文本分类时保留原生行内容、修订值及状态，仅交付OCR证据。有效正文及明确表情仍更新内容解释。原生状态OCR_REQUIRED现在表示初次采集事实而非最终文字完成度；实际OCR批次状态独立。未识别的原始OCR字符串不再覆盖行正文，诊断细节可能减少。批次状态与下游历史正文锚点仍待交叉核销。仅静态差异核实，未构建、未真机、未推送、未合入main。累计生产净-122行。


## MN06–MN09-04 — 累计候选静态验收（PENDING）

- 生产基线 c5352c682fd2cba51fdbb0defd8ed36b0d8d5043；相对原始 main e8e2e60bc5cd84ba0b769c8fd9bf46107a26e497 领先94、落后0；19生产文件 +721/-1158，净-437。此前MN条目为历史施工记录，现行职责以本节为准。
- 消息事务单次回复任务交付 MessageResult（结果及实际新增消息事实）；私聊、招呼主业务按原有业务规则串行消费新增事实，私聊每次完成后处理图片及拦截；不在消息事务内编排多个回复任务。会话返回仍归会话事务。原生采集、OCR、实际发送确认、数据保存各自负责自身事实。
- 退役历史正文锚点、旧任务续接字段及OCR批次二次裁决；实际观察批次内序号不是永久原生身份。数据组件按访问ID关联任务，保存实际回执与新增行；招呼完成访问与轮次进度原子提交。已派发发送动作在延迟返回中断后仍读取一次原生事实，随后处理停止，不新增等待或重试。
- 用户裁决：旧存储全部业务数据不继承（历史、任务、回执、访问、轮次、私聊计数、图片及拦截记录）；conversation.v2 独立运行，无迁移、兼容、并行或回退路径。原8MiB共享容量问题延期，不扩大容量或拆分存储。
- MN09静态检查：19修改生产文件扫描17项退役标识零残留，原始main索引反查已知消费者，宿主创建接口回读。候选全仓编译、架构检测、CI及真机均 NOT_RUN；历史任务重新生成时原始相邻正文完整性、真实追加/重载与中断场景、容量长期运行仍需验证。未推送、未合入main，不进入正式核销索引。
