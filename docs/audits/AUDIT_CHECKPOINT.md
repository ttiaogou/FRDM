# Main 检查点

## MSG-01 文本输入（提交待远端 CI）

- 初始已验证基线 `6bd1a0d42a445aba00e561c796bb2dd4c992ae0e`（CI 47975078237 success）；整合基线 `dedb8fb1bb903a58a130b7df1dff8469323bf6de` 保留 RUN-R4。用户授权 main、允许通过远端 CI 验证，PP-DEV 只读；不改规范、不搬运旧代码。
- 新建 `:input` 独立模块，消费现有 runtime 授权及 accessibility 的不可变目标合同。2–3 Unicode 扩展字素、单字例外、500–900ms等待、原草稿保护、精确回读、取消和未知结果；不发送、不识别具体业务、不持业务状态。调用者提供同一真实会话的逐次选择器；需要聚焦时由已授权调用者走现有物理手势，不新增点击旁路。
- 普通节点快照仍隐藏 editable/password 文本，仅增加编辑器事实；runtime 的当前授权锁、真实页面证据和现有 pendingAction 校验统一门禁；唯一 WindowQuery 有界检查目标窗口、唯一编辑器、刷新、精确比较与文本写入。Android IPC 不是跨进程原子 compare-and-set；平台结果不明禁止继续写。未接入主业务，不声称已真机发送。
- 现有唯一架构检测器仅准入精确文本写入调用，其余节点/全局操作禁止；新增 input 11 个 JUnit 用例（A03）、runtime 1 个 A03 用例及 A01 旁路反例，登记到原测试体系，现有 CI 纳入编译与报告。原检测及测试不删除。OBS 隔离验证脚本保留新 input 回归。
- 本地仅先前独立 JVM 夹具 11/11；完整集成、Gradle、架构检测和 APK 由本次远端 CI 实际验证，当前 PENDING。真实陌陌编辑器 hint/焦点、Android 字素及窗口行为 NOT_RUN。暂不核销 MSG-01；不改变既有 RUN/ACC/OBS 未结事项。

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

## OBS-R1（远端集成，CI 待核验）

- 初始基线 `5cc58b8a8bf94784dcaa2218b013c11d4d821aa0`，候选 `2c5cadef435715d6f52b9d76c2a71e307771d9e2`；远端整合基线 `97f457a204a2fbc9f930f599e409ee14e20cc328`，保留 ACC-R2 源码、测试及治理变更。
- 关闭请求不等待写入线程；写入线程消耗最终唤醒后直接退出，后台封存、清理订阅；异常/持久化失败不伪造正常封存。进程唯一观测实例替代 Activity 所有权；保留原未捕获异常处理链，真实已落盘崩溃与未知退出区分，Android 强杀不保证回调或未落盘证据。导出取消不 join。
- B05 保留旧断言并补足后台退出、真实封存及三项独立用例，登记共25项。唯一架构检测入口随崩溃处理器归属迁移调整，不削弱唯一宿主及异常处理链保护。未新增生产文件，不改规范，不改 ACC/手势，不加日志显示界面。
- 用户在明确获知本地 Android 构建不可用后要求通过授权接口提交；本次以远端 CI 作为待执行验证，不将静态核查视为构建通过。设备 NOT_RUN，R1 暂不核销，R2/R3 未施工。

## OBS-R2（远端集成待验证）

- 初始基线 `6f648e9c010dcd35f94bc996496d404826b01380`：R1 CI 47964489974 的架构、单测、Freedom APK 成功；OCR APK、CodeQL 按既有条件跳过。最新整合基线 `4969b1a6d8390c2f3a943ed30b6ac1a7ae5df74b`，保留 ACC-R3 及 OCR 任务书，不改其他系统实现与工程规范。
- 在现有 Incident 结构内修复后续关联，稳定操作范围不使用易变页面/父链接；歧义不误认，显式 incidentEndId/incidentEndReason 结束，保留首次触发及近期证据，未获得前/后证据不标 COMPLETE，容量满明确终止。
- 存储：原 JSONL 滚动一次释放至少 512KiB（不足则尽可能满足最低需要），跳过已冻结引用、附件和受保护的当前/最近有效闭环；普通事件批量 sync，异常及有效完成同步写入。历史淘汰普通证据优先，实际删除成功才计数；统一会话字节预算内校验并存储明确授权非敏感附件。后台校验 SHA-256；内容缺失/错误哈希不声称可用。普通闭环仅接受显式 START/STEP/COMPLETE/ABORT/DEFERRED 事实，已确认成功且已持久化才尝试替换同类旧正常证据，不新增业务状态机。队列、事件及附件内容、索引和磁盘均有界；losses.csv 记录有界累计计数（周期和正常封存检查点，强杀前未落盘计数不可保证）。普通滚动仍采用原文件路径分批压缩，不引入平行存储。
- 隐私：默认拒绝未经生产者确认的自由文本、属性和附件；敏感字段/常见秘密、电话拒绝；确认不是任意文本/二进制的自动语义脱敏，生产者仍必须保证只提交非敏感内容。保留 app 已有真实生命周期和 ACC-R3 数值诊断接线，仅更新明确非敏感声明。
- B05 原25项，新增4项（Incident 前后/明确结束、未确认内容/敏感字段、真实附件/错误哈希、跨会话正常闭环替换）；原滚动测试额外保护故障引用，原 Incident 断言按前后证据完整性加强。R2 不新增生产文件或日志显示、业务/截图/节点采集。真实附件 ZIP 快照与载荷交付留 R3；当前导出对未实际打包的附件明确 NOT_AVAILABLE/ATTACHMENT_NOT_EXPORTED，不伪造。测试、构建和最终退役验证尚未执行；本地无 Android SDK/Gradle，沿用用户授权的远端 CI 验证，未核销。真实高频性能与真机仍未验证。

## OBS-R3（最终施工，验证待核验）

- 初始/整合基线 `8cc1eb84ba93c6fef7808ba4ef918ecd6d642e5a`。R2 CI 47967122058 的架构、测试、Freedom APK 成功，OCR APK 与 CodeQL 按条件跳过；保留 RUN-01、ACC-R3 及其他并行成果。
- 原有 ZIP 生成在后台完成路径检查、旧临时文件清理、快照、实际附件验证及归档。快照事件以已打开文件和长度限定；快照持有期间历史淘汰不得删除其会话附件，容量不足拒绝新增而非无限占用；正常事件仍可追加。附件按事件/附件 ID 哈希路径归档，索引及实际 SHA-256 核验，缺失/损坏/超限明确标记；ZIP 目录唯一性、成员实际长度/摘要、取消及失败清理；会话持久化丢失检查点和索引省略计数写入 manifest。运行计数取请求时的实时统计，归档范围以实际快照为准，不冒充全量历史。
- 原现有综合导出入口仍是唯一用户入口，SAF 使用 ACTION_CREATE_DOCUMENT；保存前验证私有 ZIP 路径，后台复制与回读校验，失败尝试清理新建目标，供应商不支持删除则明确提示。Activity 重建保留已准备好的待保存文件名、未完成生成取消，不改进程观测所有权。界面只更新既有导出说明，不增加页面/悬浮窗或采集功能。
- B05 29项基础上新增2项：真实附件 ZIP/坏附件、活动快照长度与历史淘汰保护；原用例保留。新增 T14 独立 worktree 退役证明脚本，仅在明确 [obs-retirement] 提交运行，生产门禁不弱化；保留 accessibility、gesture、runtime、app 及相应测试，反向扫描并重新构建 APK、核验剩余服务。脚本与 CI 尚未实际运行，本地无 Android SDK/Gradle，按用户已授权的远端 CI 验证。真机 SAF、进程强杀、实测高频性能 NOT_RUN；不提前核销 OBS_PASS。
