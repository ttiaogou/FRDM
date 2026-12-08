# Main 检查点

本批基线 cd315d13ed087d056b2c6704893fc0bf969691e0；授权分支 main。

MAIN-TEST-001：第一批独立测试基础设施已提交；CI 47948089418 的 architecture job 已通过，Gradle 与 CodeQL 在第二批施工前尚未完成。UI 预览 6 项保持执行，主归属 PENDING。

第二批：在 Main 现有 B04 测试文件增加 4 项，保护安全点击交集、连续滑动、等待边界、串行/取消及晚回调；A01 新增模块边界 4 项，A06 新增物理派发安全 3 项，均测试现有唯一检测入口。保持原有断言、生产代码、Gradle 与五 Job 结构，不迁移 PP-DEV 代码。
- 登记：B04 10 项，A01 4 项，A06 3 项，A10 5 项，UI 6 项，共 28 项；以 TEST-OWNERSHIP-LEDGER.json 为准。
- 真实 CI、Android 编译及新增用例执行 PENDING；真机、实际宿主授权与服务接线 NOT_RUN。静态门禁不能替代真机；APK Job 仍暂停，不作正式交付。
- 原 MAIN-GESTURE-001/002 未结限制不变。待 CI 通过后核销自动化已验证部分，保留设备验证和 UI 归属未决事项。

## ACC-01 / ACC-R2

- 基线 main `5cc58b8a8bf94784dcaa2218b013c11d4d821aa0`。R1 对应 CI 47962032220 已核实：架构、测试、Freedom debug APK 成功；OCR APK、CodeQL 依工作流条件跳过。设备仍 NOT_RUN。
- R2 施工：取消 Android 回调逐条 Handler 投递，统一事件分发器按订阅者有界邮箱（默认64条、最多8订阅者）及独立串行工作线程，入队前合并重复内容事件；窗口事件优先保留，极端全窗口事件超限明确计数，序列保留；取消、旧代次、配置切换清理队列。慢订阅者不阻塞其他订阅者；已开始的外部回调无法强制撤回，关闭后未退出线程仍占用订阅容量。无订阅者不缓存。无来源窗口变化仅允许经已授权目标的脱敏失效信号（若系统实际投递）；其他外包/未知内容拒绝。
- 查询职责迁至 `accessibility/query/WindowQuery.kt` 与 `ReadBudget.kt`，service 仅连接和调用入口。默认最大64窗口、1000节点尝试、深度32、50ms单调时钟软遍历预算、字段512字符；进程内最多1个在途查询，无等待队列，主线程查询显式拒绝。Android IPC 不能强制中断；单次有界窗口拓扑及目标根复核可能超过软预算。连接/配置/窗口变化失效，跨包节点不读取，密码及可编辑输入不采集文本/描述；不默认读取正文。不伪造节点；明确 Success/Partial/Rejected；快照边界与子列表不可变，原生对象按平台语义释放。Android 不提供原子窗口及树快照，本批不声称完全消除平台竞态，设备验证仍需完成。
- API 变化：`eventStats()` 读取真实分发计数；`AccessibilityReadResult.Partial`、`ScreenBounds`、`invalidationOnly` 及明确拒绝原因；调用方需处理部分结果、BUSY、CALLER_THREAD 和 STALE，不把部分结果作为完整页面证据。实际 runtime 尚未建设，不修改 RUN-01 或手势代码。
- R2 新增 4 项事件测试、5 项 A04 查询测试；保留原3项事件契约与R1的5项连接测试。现有架构入口增加 query 文件及 service 无直接窗口/节点访问的最小检查，完整全仓负向门禁留 R3。候选静态核验、真实 CI 待完成；未进行本地 Android 构建或真机测试。
- 剩余 R3：全仓唯一入口及反向检测负例、必要测试与实际证据、删除模拟、观测生命周期/失败/超限事实接线及最终验收。当前 observation 由 MainActivity 持有实例，不能从 accessibility 另建实例或绕过唯一入口；按原批准边界完成宿主接线，不修改其内部职责。ACC-01 尚不能 PASS。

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
