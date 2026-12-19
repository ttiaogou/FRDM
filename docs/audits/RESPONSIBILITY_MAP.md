# Main 职责归属表

本文记录既有职责、协作与依赖边界。职责以 AGENTS.md 和第00节为准；实际工程依赖以当前施工树 Gradle 声明为证。当前施工分支已退役旧观测系统，新增独立 runtime-log 并接入现有事实出口；不代表 main 已同步或真机验收通过。

## 1. 总架构与职责速查

四项自洽：组件内部自洽、组件自身闭环、组件之间协作自洽、全局架构自洽。FRDM 是基础能力宿主，不是业务任务管理者；无匹配规则不产生操作。

| 组件 | 职责 | 不承担 |
|---|---|---|
| app | 启动目标应用、配置/UI、悬浮窗、应用资源及必要直接接线 | 人为全局启停、服务实例管理、业务判定、节点代理、调度、跨业务控制 |
| accessibility | Android 原生服务连接、授权/配置、原生事件、活动窗口根节点包名过滤及直接节点访问 | 公共节点事实生产、缓存、同步、供应、传输、业务判定、公共异常隔离 |
| gesture | 实际手势算法、物理请求所有权、队列/互斥、目标窗口安全、原生派发、同源可视化、回执、取消及排空；向调用者返回实际手势结果 | 业务动作选择、页面识别、准入、推进及观测归档决策 |
| business/private-messages | 入口、未读遍历、历史访问补查、目标、直接会话调用、专属图片发送及证据、拦截、结果及退出 | 公共会话实现、其他业务控制 |
| business/received-greetings | 入口、未读筛选、轮次、目标、计数、会话结果及退出 | 重复会话实现、其他业务控制 |
| business/dynamic-browsing | 入口、阅读预算、滑动点击规则、详情调用、结果及退出 | OCR/手势引擎、其他业务控制 |
| business/nearby-browse | 入口、轮次、广告关闭、滑动/资料选择、子结果与导航退出 | 资料/动态实现、启动其他主业务 |
| transactions/conversation | 会话身份、进入、调用资料/消息、返回及结果 | 主业务遍历、中央授权 |
| transactions/profile | 资料识别、按主业务提供的访问阈值调用个人动态、返回及结果 | 主业务入口、访问阈值制定、数据所有权 |
| transactions/dynamic | 个人动态/详情阅读、局部规则、子调用、返回 | OCR 引擎、全局控制 |
| transactions/message | 会话内解析、数据、AI、输入、发送及真实回读；直接交付消息处理结果 | 根准入、独立数据/AI、物理派发、会话页面返回裁决 |
| transactions/page | 共享纯页面结构及字段解析 | 节点采集、业务控制 |
| reading | 阅读预算及计划纯计算 | 页面、任务生命周期、物理执行 |
| message | 载荷、结构、方向、正文、媒体/OCR及只读证据 | 发送、回复决策、持久化 |
| input | 分段输入、实际编辑及读回 | 发送决策、业务控制 |
| ai | 模型配置、密钥、结构化生成及结果 | 页面、发送、调度、会话数据 |
| conversation | 会话身份、历史、任务、草稿、检查点、持久化及原子更新 | 遍历、计数决策、物理发送 |
| ocr | 插件连接、安装、识别及真实结果、资源 | 业务准入、截图资格裁决 |
| ocr-plugin-api | IPC 协议与能力合同 | 推理、宿主状态 |
| ocr-plugin | 插件 APK、模型、推理及实际资源 | 主程序业务及操作权 |
| runtime-log | 接收既有事实、保存、即时故障证据、容量滚动、成功导出后清理 | 业务控制、事实再审查、公共页面供应、运行状态、重试及调度 |

## 2. 总架构图

```mermaid
flowchart TD
 A[App 启动目标应用] --> W[目标应用活动窗口]
 W --> S[Android 原生无障碍服务]
 S --> E[原生事件及活动窗口根节点包名过滤]
 S -.->|真实连接状态显示| A
 B[动态浏览]
 C[私聊消息]
 D[收到的招呼]
 F[附近浏览]
 B <-->|原生能力及真实结果| S
 C <-->|原生能力及真实结果| S
 D <-->|原生能力及真实结果| S
 F <-->|原生能力及真实结果| S
 L[独立 runtime-log]
 S -->|既有连接事实| L
 B -->|既有事实| L
 C -->|既有事实| L
 D -->|既有事实| L
 F -->|既有事实| L
 T[手势、事务、OCR 宿主] -->|既有结果| L
 A -->|初始化及导出| L
```

图示记录应用与业务对目标应用及原生服务的现行关系。旧观测模块已移除；新 runtime-log 单向消费实际事实，不参与原有业务执行。OCR 宿主无直接原生服务引用的故障如实记录取证不可用；不建立跨进程日志传输。业务按需取得原生节点，自行识别、执行、确认、退出；真实物理执行、安全、回执、资源释放、发送及隐私契约保留。历史职责/施工记录仍可通过 Git 追溯，不作为现行生产调用链。

## 3. 实际依赖关系

依据当前施工树的 settings.gradle.kts 和各模块 Gradle 构建声明。仅记录直接项目依赖，不含第三方库、传递依赖、运行时回调或 IPC。除标明 api 的边外均为 implementation。旧 `:observation` 模块声明及入边已在本分支移除。

| 模块 | 直接项目依赖 |
|---|---|
| :app | :accessibility, :input, :message, :ai, :conversation, :transactions, :private-messages, :dynamic-browsing, :received-greetings, :nearby-browse, :gesture, :ocr, :runtime-log |
| :private-messages | :gesture, :transactions, :conversation, :message, :runtime-log |
| :received-greetings | :conversation, :gesture, :transactions, :runtime-log |
| :dynamic-browsing | :gesture, :transactions, :ocr, :reading, :runtime-log |
| :nearby-browse | :transactions, :gesture, :runtime-log |
| :transactions | :gesture, :input, :message, :ai, :conversation, :ocr, :reading, :runtime-log |
| :input | 无项目依赖 |
| :message | :ocr |
| :ocr | :ocr-plugin-api（api）, :runtime-log |
| :ocr-plugin | :ocr-plugin-api |
| :accessibility | :gesture, :private-messages, :received-greetings, :nearby-browse, :dynamic-browsing, :conversation, :transactions, :input, :ai, :ocr, :runtime-log |
| :gesture | :runtime-log |
| :ai | 无项目依赖 |
| :conversation | 无项目依赖 |
| :reading | 无项目依赖 |
| :ocr-plugin-api | 无项目依赖 |
| :runtime-log | 无项目依赖 |

四个业务模块位于 business/。共17个模块；依赖边以表内列举及各 Gradle 声明为准。当前施工树不存在 observation Gradle 模块或其外围依赖边。


## 4. 权威状态归属

| 状态/事实 | 责任者 |
|---|---|
| 服务连接、权限、配置及事件范围 | Android 系统及原生无障碍服务；仅保留真实能力调用、连接状态显示和必要资源释放所需引用 |
| 本次原生节点读取、业务识别及证据适用性 | 实际任务执行者，无公共事实权威/缓存 |
| 物理手势请求、队列、回执、取消及排空 | gesture；请求取消由持有实际请求的引擎负责 |
| 入口、任务、流程、轮次、结果及退出 | 各业务自身 |
| 子事务局部执行、返回及结果 | 直接父/子各自职责 |
| 业务动作目标、必要业务结果关联及业务凭证 | 实际调用者；不持有或清理物理请求状态 |
| 编辑请求及读回 | input 与实际平台操作边界 |
| 会话、历史、访问、回复任务及检查点 | conversation |
| 模型设置及生成请求 | ai |
| 插件连接、请求、推理及资源 | ocr、ocr-plugin |
| 运行记录、故障现场归档及导出 | runtime-log；实际事实与正常/故障语义由责任组件提交 |
| 用户配置、窗口及图片资源 | App 对应组件 |
| 中央调度、业务控制、公共事实供应及公共异常隔离 | 不设所有者 |

## 5. 事务及协作边界

- 宿主启动按钮只负责启动或唤醒目标应用，不控制节点感知或业务启停；Android 管理原生服务连接，业务直接使用原生节点及必要公共能力，自行准入、串行执行或等待，随宿主进程存在，不设独立生命周期、注册中心、实例工厂或公共前置门禁。
- 主业务拥有自身流程；直接父事务决定是否调用子事务，子事务负责局部执行及结果；实际发生页面进入的事务负责其真实返回，父事务消费结果并继续自身流程。不设中央授权、交接或调度。
- 消息事务在会话页面内执行，不承担会话返回；直接交付 MessageResult，主业务按业务结果选择后续事务或调用会话事务实际返回。会话目标识别复用 matches，最新位置直接消费 latestPosition；不构造 ConversationProof，不保存额外返回窗口状态。宿主负责串行线程调用，消息事务保留实际线程中断及原生节点资源释放。
- 公共工具只承担自身职责；纯解析与计算消费传入参数，不采集公共页面事实，不控制业务。
- 手势调用直接返回 GestureStatus；业务按实际结果和自身页面证据继续或结束。ActionStep、retire() 及调用方物理请求状态已在本候选退役；真实物理派发、安全、回执、取消和排空仍归 gesture。业务发送凭证及实际发送证据不属于物理请求状态。历史施工记录中的旧名称仅供追溯；本候选尚未完成构建及真机验收。
- 状态由第4节责任者持有和更新；其他组件通过实际职责接口消费必要事实，不建立第二权威状态。
- 新日志只接收既有事实；原生服务、手势、四业务、公共事务、OCR 宿主按直接依赖提交。AI 和输入由已经取得实际结果的消息事务直接提交。无服务时如实记录取证不可用，不构造额外服务注册或供应机制。
- 业务独立退役仅删除其目录及必要装配、构建调用点，不影响其他业务。真实物理执行、安全、回执、资源释放、发送及隐私契约仍须遵守现行规范。

本文维护遵循 AGENTS.md；涉及职责、依赖、状态或事务边界变更时同步更新。未完成的构建、设备验收及有效业务保护不因文档收敛而核销。
