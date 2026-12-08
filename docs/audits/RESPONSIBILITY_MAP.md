# Main 职责归属表

| 目录 | 权威职责 |
|---|---|
| gesture/api | 物理请求、坐标快照、结果与被动调用入口 |
| gesture/algorithm | 原始手势几何、运动、概率、配置及纯校准计算 |
| gesture/execution | 命令编译校验、唯一队列、计时、取消、回执 |
| gesture/android | Android 物理派发、连续指针释放及同源可视化 |
| accessibility/api | 唯一公开 AccessibilityAccess 客户端入口、状态、事件及原始读取合同；不拥有业务准入或写权 |
| accessibility/service | 唯一 AccessibilityService、进程内连接/配置代次和显式目标所有者、系统授权查询 |
| accessibility/event | 事件归一化、范围过滤、有限去重/节流和异步订阅分发 |
| accessibility/query | 批准的窗口及节点快照职责；目前仍在 service，待 ACC-R2 归位 |
| observation/api, event, logging, incident, metrics, storage, export | 独立的结构化事实记录、有限时间线、异常证据、基础指标、受限归档及导出；不得调用应用、手势或业务运行能力 |

手势实际授权与手势宿主接线尚未建设；无障碍服务已注册，实际设备未验收。无其他业务模块。
