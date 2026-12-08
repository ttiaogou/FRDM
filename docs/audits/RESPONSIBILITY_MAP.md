# Main 职责归属表

| 目录 | 权威职责 |
|---|---|
| gesture/api | 物理请求、坐标快照、真实结果及物理槽释放通知、按请求授权的被动入口 |
| gesture/algorithm | 原始手势几何、运动、概率、配置及纯校准计算 |
| gesture/execution | 命令编译校验、唯一队列、计时、取消、回执 |
| gesture/android | Android 物理派发、连续指针释放及同源可视化 |
| accessibility/api | 唯一公开 AccessibilityAccess 客户端入口、状态、事件、诊断事实合同、分发统计与不可变原始读取合同；不拥有业务准入或写权 |
| accessibility/service | 唯一 AccessibilityService、进程内连接/配置代次、窗口证据失效版本和显式目标所有者、系统授权查询、脱敏基础事实出口 |
| accessibility/event | 归一化事件的入队前有限去重、进程级订阅容量、每订阅者有界邮箱及隔离分发；范围由服务入口核验 |
| accessibility/query | 唯一窗口及节点平台读取、单在途预算、目标复核和不可变快照；不识别页面、不执行动作 |
| app/FreedomApplication | 进程宿主组装唯一无障碍连接、手势引擎与运行层，并将无障碍/运行层事实转换到既有 Observation.submit；不拥有业务/运行/观测状态 |
| observation/api, event, logging, incident, metrics, storage, export | 进程内唯一观测实例、独立的结构化事实记录、有限时间线、异常证据、基础指标、受限归档及导出；不得调用应用、手势或业务运行能力 |
| runtime/api, control | 公共运行意图、运行代次、唯一页面证据采集/版本/失效/分发、连接重检、业务自主准入冲突协调、唯一根租约及逐级子事务当前执行权、直接父事务结果交接；业务规则仍归业务，持有真实动作预约、最终派发授权与原事务回执供给；仅输出脱敏运行事实，不依赖观测实现 |

手势宿主、最终授权及运行观测已接线；实际设备未验收。真实运行启停 API 已有，首页图标仍为预览（RUN-01 §4.6），不声明 UI 已接线。无其他业务模块。
