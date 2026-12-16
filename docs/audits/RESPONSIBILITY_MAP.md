# Main 职责归属表

本文记录 main 现行批准架构的职责、协作与依赖边界。职责以 AGENTS.md 和第00节为准；实际工程依赖以 Gradle 声明为证。历史施工记录通过 Git 追溯。本文不代表构建或真机验收通过。

## 1. 总架构与职责速查

四项自洽：组件内部自洽、组件自身闭环、组件之间协作自洽、全局架构自洽。FRDM 是基础能力宿主，不是业务任务管理者；无匹配规则不产生操作。

| 组件 | 职责 | 不承担 |
|---|---|---|
| app | 装配、用户全局启停、配置/UI、悬浮窗、应用资源及接线 | 业务判定、节点代理、调度、跨业务控制 |
| accessibility | 原生服务连接、授权/配置、目标包名、事件范围与最小变化通知 | 公共节点事实生产、缓存、同步、供应、传输、业务判定、公共异常隔离 |
| gesture | 实际手势算法、物理队列/互斥、目标安全、原生派发、同源可视化、回执及排空 | 业务动作选择、准入、推进 |
| business/private-messages | 入口、未读遍历、历史访问补查、目标、直接会话调用、结果及退出 | 公共会话实现、其他业务控制 |
| business/received-greetings | 入口、未读筛选、轮次、目标、计数、会话结果及退出 | 重复会话实现、其他业务控制 |
| business/dynamic-browsing | 入口、阅读预算、滑动点击规则、详情调用、结果及退出 | OCR/手势引擎、其他业务控制 |
| business/nearby-browse | 入口、轮次、广告关闭、滑动/资料选择、子结果与导航退出 | 资料/动态实现、启动其他主业务 |
| transactions/conversation | 会话身份、进入、调用资料/消息/图片/拦截、返回及结果 | 主业务遍历、中央授权 |
| transactions/profile | 资料识别、调用个人动态、返回及结果 | 主业务入口、数据所有权 |
| transactions/dynamic | 个人动态/详情阅读、局部规则、子调用、返回 | OCR 引擎、全局控制 |
| transactions/message | 会话内解析、数据、AI、输入、发送及真实回读 | 根准入、独立数据/AI、物理派发 |
| transactions/action | 必要局部动作检查点、工具调用与结果关联 | 公共事实采样/供应、物理资源所有权、业务编排 |
| transactions/page | 共享纯页面结构及字段解析 | 节点采集、业务控制 |
| transactions/navigation | 真实返回及结果、调用者实际目标 | 中央控制、系统 BACK 旁路 |
| reading | 阅读预算及计划纯计算 | 页面、任务生命周期、物理执行 |
| message | 载荷、结构、方向、正文、媒体/OCR及只读证据 | 发送、回复决策、持久化 |
| input | 分段输入、实际编辑及读回 | 发送决策、业务控制 |
| ai | 模型配置、密钥、结构化生成及结果 | 页面、发送、调度、会话数据 |
| conversation | 会话身份、历史、任务、草稿、检查点、持久化及原子更新 | 遍历、计数决策、物理发送 |
| ocr | 插件连接、安装、识别及真实结果、资源 | 业务准入、截图资格裁决 |
| ocr-plugin-api | IPC 协议与能力合同 | 推理、宿主状态 |
| ocr-plugin | 插件 APK、模型、推理及实际资源 | 主程序业务及操作权 |
| observation | 责任源直交事实、正常/故障记录、故障独立原生只读取证、留存与导出 | 反控、业务状态、调度、恢复、在线因果推断 |

## 2. 总架构图

```mermaid
flowchart TD
 A[App 启停及装配] --> S[Android 原生无障碍服务]
 S --> E[目标包名及原生事件配置]
 S -->|连接变化| A
 B[动态浏览]
 C[私聊消息]
 D[收到的招呼]
 F[附近浏览]
 B <-->|原生能力及真实结果| S
 C <-->|原生能力及真实结果| S
 D <-->|原生能力及真实结果| S
 F <-->|原生能力及真实结果| S
 B -->|直接提交事实| O[统一观测]
 C -->|直接提交事实| O
 D -->|直接提交事实| O
 F -->|直接提交事实| O
 T[公共事务及实际工具责任源] -->|直接提交事实| O
 A -->|仅装配原生服务引用及自身事实| O
 O -->|故障独立原生只读取证| S
```

图示为批准的职责关系，不代表业务接线已完成；本专项候选不建立业务入口桥梁。业务按需取得原生节点，自行识别、执行、确认、退出；实际任务执行者直接使用必要原生能力及真实公共工具，纯组件使用传入参数。父子直接协作，不设公共事实供应、规则执行器、中央调度、准入、授权、交接或异常隔离。真实物理执行、安全、回执、资源释放、发送及隐私契约保留；独立观测不参与业务。删除任意业务目录及最小装配/构建调用点不影响其他业务；删除全部业务后仍可连接、通知及提供能力，不主动产生业务动作。

## 3. 实际依赖关系

依据 main 提交 `6196c8897d784626010c32a63353cb4a11123781` 的 settings.gradle.kts 和全部17个模块的 Gradle 构建声明。仅记录直接项目依赖，不含第三方库、传递依赖、运行时回调或 IPC。除标明 api 的边外均为 implementation。

| 模块 | 直接项目依赖 |
|---|---|
| :app | :accessibility, :observation, :input, :message, :ai, :conversation, :transactions, :private-messages, :dynamic-browsing, :received-greetings, :nearby-browse, :gesture, :ocr |
| :private-messages | :observation, :gesture, :transactions, :conversation |
| :received-greetings | :observation, :conversation, :gesture, :transactions |
| :dynamic-browsing | :observation, :gesture, :transactions, :ocr, :reading |
| :nearby-browse | :observation, :transactions, :gesture |
| :transactions | :observation, :gesture, :input, :message, :ai, :conversation, :ocr, :reading |
| :input | :observation |
| :message | :ocr |
| :ocr | :observation, :ocr-plugin-api（api） |
| :ocr-plugin | :ocr-plugin-api |
| :accessibility | 无项目依赖 |
| :gesture | 无项目依赖 |
| :observation | 无项目依赖 |
| :ai | :observation |
| :conversation | :observation |
| :reading | 无项目依赖 |
| :ocr-plugin-api | 无项目依赖 |

四个业务模块位于 business/。共17个模块、44条直接项目依赖边；observation 无反向项目依赖。


## 4. 权威状态归属

| 状态/事实 | 责任者 |
|---|---|
| 用户全局启停 | App |
| 服务连接、权限、配置及事件范围 | 原生无障碍服务；宿主仅消费连接变化以装配及释放资源 |
| 本次原生节点读取、业务识别及证据适用性 | 实际任务执行者，无公共事实权威/缓存 |
| 物理手势、队列、回执及排空 | gesture |
| 入口、任务、流程、轮次、结果及退出 | 各业务自身 |
| 子事务局部执行、返回及结果 | 直接父/子各自职责 |
| 局部动作身份、结果关联及检查点 | 实际调用者 |
| 编辑请求及读回 | input 与实际平台操作边界 |
| 会话、历史、访问、回复任务及检查点 | conversation |
| 模型设置及生成请求 | ai |
| 插件连接、请求、推理及资源 | ocr、ocr-plugin |
| 观测事实、故障证据及资源、留存及导出 | observation |
| 用户配置、窗口及图片资源 | App 对应组件 |
| 中央调度、业务控制、公共事实供应及公共异常隔离 | 不设所有者 |

## 5. 事务及协作边界

- 宿主只负责装配、全局启停及原生通道；业务依据自身页面条件准入，直接使用原生节点及必要公共能力，串行执行并自行结束。
- 主业务拥有自身流程；直接父事务决定是否调用子事务，子事务负责局部执行、真实返回及结果，父事务消费结果并继续自身流程。不设中央授权、交接或调度。
- 公共工具只承担自身职责；纯解析与计算消费传入参数，不采集公共页面事实，不控制业务。
- 状态由第4节责任者持有和更新；其他组件通过实际职责接口消费必要事实，不建立第二权威状态。
- 责任源直接提交正常或故障事实；观测独立保存、取证和导出，不参与业务决策或恢复。
- 业务独立退役仅删除其目录及必要装配、构建调用点，不影响其他业务。真实物理执行、安全、回执、资源释放、发送及隐私契约仍须遵守现行规范。

本文维护遵循 AGENTS.md；涉及职责、依赖、状态或事务边界变更时同步更新。未完成的构建、设备验收及有效业务保护不因文档收敛而核销。
