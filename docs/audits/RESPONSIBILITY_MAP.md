# Main 职责归属表

| 目录 | 权威职责 |
|---|---|
| gesture/api | 物理请求、坐标快照、结果与被动调用入口 |
| gesture/algorithm | 原始手势几何、运动、概率、配置及纯校准计算 |
| gesture/execution | 命令编译校验、唯一队列、计时、取消、回执 |
| gesture/android | Android 物理派发、连续指针释放及同源可视化 |
| accessibility/api | 无障碍基础能力公开合同、状态、事件及原始读取结果；不拥有业务准入或写权 |
| accessibility/service | 唯一 AccessibilityService、系统授权/连接生命周期及目标范围配置 |
| accessibility/event | 事件归一化、范围过滤、有限去重/节流和异步订阅分发 |
| accessibility/query | 当前窗口和有界节点快照读取；不识别页面、不执行动作 |
| observation/api, event, logging, incident, metrics, storage, export | 独立的结构化事实记录、有限时间线、异常证据、基础指标、受限归档及导出；不得调用应用、手势或业务运行能力 |

外部实际授权及宿主服务尚未建设；不归手势所有。无其他业务模块。
