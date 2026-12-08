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
| accessibility/query | 唯一窗口及节点平台读取、单在途预算、目标复核和不可变快照；仅在 runtime 现有授权锁内执行指定编辑器精确读写；同一目标窗口/区域校验下提供有界截图（API30+，API34+ 窗口截图）；不识别业务页面、不执行其他节点动作、不留存图片 |
| app/FreedomApplication | 进程宿主组装唯一无障碍连接、手势引擎与运行层，并将无障碍/运行层事实转换到既有 Observation.submit；不拥有业务/运行/观测状态 |
| observation/api, event, logging, incident, metrics, storage, export | 进程内唯一观测实例、独立的结构化事实记录、有限时间线、异常证据、基础指标、受限归档及导出；不得调用应用、手势或业务运行能力 |
| ocr-plugin-api | OCR v1 AIDL/Parcelable、能力键、诊断 wire 合同；不拥有识别引擎、模型或插件状态，不依赖其他项目模块 |
| ocr-plugin | 独立 Freedom OCR APK：Binder 服务、模型与 PaddleOCR 引擎、插件内部生命周期/恢复；只依赖 `ocr-plugin-api`，不依赖主程序及业务、手势、无障碍或 observation |
| ocr | Main 专属 OCR 宿主 library：唯一进程 shared 工厂及 Binder/请求代次/失效与连接生命周期所有者（调用者一次性取消令牌，禁用原子撤销旧请求及绑定）、插件发现及信任校验、OCR 配置存储、安装管理和最小诊断事件；只依赖轻量 `ocr-plugin-api`，不依赖 app/业务/手势/无障碍 |
| app/ui/ocr, UiHost, MainActivity | OCR 管理与用户发起单图测试界面、系统图片选择/安装结果回调；复用 app 进程的唯一 OcrManager，不持有诊断监听、识别、插件、请求或业务状态；OCR 观测由 FreedomApplication 进程宿主接入唯一 Observation |
| runtime/api, control | 公共运行意图、运行代次、唯一页面证据采集/版本/失效/分发、连接重检、业务自主准入冲突协调、唯一根租约及逐级子事务当前执行权、直接父事务结果交接；业务规则仍归业务，持有真实动作预约、最终派发授权与原事务回执供给；文本读写及目标截图复用同一当前授权、页面版本与动作互斥边界；仅输出脱敏运行事实，不依赖观测实现 |
| input/api, execution | 独立文字输入：调用者确认同一页面与目标，内部字素分段、停留、精确比较写入、逐段回读和真实结果；只消费 runtime 公开授权合同，无发送/业务状态/独立写权 |
| message/api, momo, separation | 基于真实不可变页面观察的陌陌行/方向/正文/媒体/临时身份，统一 separation 负责 Unicode、OCR 视觉区域及图文分离证据、逐行置信度与独立文字投影、内容质量/覆盖及执行失败裁决、结构确认与正文可读性分离、边缘独立复认规则；momo 只负责页面行结构及实际 OCR 接线；通过现有 runtime 授权截图及进程唯一 OcrManager 识别，不持业务或操作状态、不决定发送、不留存图像。 |
| ai/api, config, generation | 唯一 AiModelSystem；独立模型配置、Keystore 密文原子存储、明确云端授权、个性化、请求协议及有限技术退避；仅消费解析准入后的文字投影，保留输入格式/隐私/安全及协议检查，不再解析或过滤表情，返回决策或失败，无页面、操作、任务队列与发送权 |
| app/ui/aimodel, personalization | 现有页面通过进程唯一 AI 入口读取/保存，模型预设与 29 项风格共享 AI 权威数据；不持有模型通信及明文密钥存储职责 |
| conversation/api, storage | 唯一会话数据入口与加密原子快照；经调用者核验的会话隔离、观察证据/历史投影（保留原始质量和独立投影覆盖、分数，按现有上下文入口消费）、原子任务认领、分条写前未知、确认回执、保留周期；不决定业务、模型、页面或发送权限。 |
| transactions/message | 同一已授权会话的公共消息子事务；组合既有解析/输入/AI/会话数据/运行层，结构与身份门禁独立于历史正文可读性，最新未读可靠投影准入及发送前投影重检，校验编辑器与发送按钮、保存发送前基线、两次真实回读确认、未知只读核验和原父事务交接；不持主业务准入、联系人选择、列表遍历、额外调度、持久化或物理派发。 |

手势宿主、最终授权及运行观测已接线；实际设备未验收。真实运行启停 API 已有，首页图标仍为预览（RUN-01 §4.6），不声明 UI 已接线。无其他业务模块。
