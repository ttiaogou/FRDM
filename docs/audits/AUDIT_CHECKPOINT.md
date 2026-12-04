# AUDIT_CHECKPOINT — PP 当前治理检查点

## 最近工程验证基线

- 仓库 `ttiaogou/FRDM`；唯一授权分支 `PP-DEV`。最近已通过工程验证 SHA `f42f69155e896c0440cde75f06e4603135d1c009` [CI 47364182805](https://github.com/ttiaogou/FRDM/actions/runs/47364182805) SUCCESS（ER4-C 第一批）；真机 NOT_RUN。

## 当前治理任务

- 证据留存阶段四 ER4-A/B：基线 `a8e59f05ed4bb90782768af2ac513574d699b29b`，CI 47355169306 FAILURE（架构 290 项中 A02 1 项失败，动作安全及业务闭环通过，APK 跳过）；本次仅将 A02 活调用保护迁移至带来源的 Gateway 调用及默认注入工厂，在原负向用例独立验证断开两处边界，生产代码不变；修复 CI 47359120219 SUCCESS。现有 RunBusinessCycleEvidence 记录权威起始 eventId，RunDiagnosticsManager/Port 捕获不可变来源并复用 v2 parentEventId，保留旧父链及原事务 trace/request/action、局部代次；生产者在原观察、OCR 读取、模型发起/重试/发送、浏览动作、手势命令处传递来源，不靠日志时间推断；跨 run 拒绝、缺失身份不借用当前闭环。B05 原文件新增迟到/跨代/跨任务/跨 run、codec 与原身份回归；A07 原网关断言迁移为带来源调用并保护旧注入工厂。原 rolling store、容量、故障分类、业务决策、恢复、手势及统一导出策略不改。限制：起点入队不等于落盘，ER4-D 必须核验原始起点实际存在；尚未穷尽所有普通/异步生产者（包括 OCR 逐行/全局 relay、历史恢复及部分 legacy），不得据此主动淘汰未关联记录。ER4-C 本批：OCR 逐行、递归裁剪、隔离识别沿用原批次日志 sink；原 writer 按实际写入起点、直接父链、run/主任务、序列及 loss epoch 区分候选、未证实和保护记录，B05 增加入队未写、旧闭环、跨任务/run、故障和原槽不变的回归。第一批 CI 47364182805 SUCCESS。ER4-C 剩余处置：原 OCR relay 用有界原 requestId 来源，预检/裁剪/隔离请求携带原批次 run/任务/起点；无源/独立测试不借用活动业务 run，Momo 展示路径标记 UNBOUND。writer 只承认当前候选、实际仍在盘、同子任务、序列递减的有界间接父链（512 身份、32 级），缺父/过限/过期继续兜底；B05/B07 现有用例保护。历史进程恢复写原 run 生命周期，OCR 来源附件/截图样本引用排除普通候选；会话样本、人工核验、独立 OCR、AI 上下文仍由原各自所有者保存，留待第五阶段关联冻结及 CAP 计量，不把独立存储当普通过程。其余无可验证来源 legacy 明确保留原兜底，未宣称穷尽生产者或完整取证；不据此淘汰。准入只分类、不改变实际滚动，ER4-C 有限施工待 CI；ER4-D 与第五至八阶段待施工。真机 NOT_RUN。
- 统一观测专项第三批 UO-F/G：施工基线 `136dcce2d056c929c5c5912c5e91ba2df1822403`，新 CI PENDING。唯一综合导出入口/SAF 保存回读/清理及活动历史排除保持；封存清单原子发布，copy/receipt 前复核当前诊断及内层 AI 清单列出文件身份/大小/SHA-256，历史无哈希标记不冒充验证；独立异常副本同样检查，流式比较避免整文件读入。AI 投影不以 incidentId 单独证明非 OCR 节点、callback 不只凭 hash 跨 run/task，缺失计数为 null、无 events 或决策省略为 INDEX_PARTIAL。B05 现有测试增加同长篡改、内层哈希错配、恢复正例、节点错窗、缺失计数及 A09 顺序断言；先前截图迟到、终态错代、来源隔离、原回读/清理和三个业务黄金入口继承原门禁。本轮未单独执行生产变异注入或真机，不冒充拦截成绩；新 CI 待验证。
- 专项处置边界：已完成三批核心施工，未核销事项 AIOBS-001/002/003/004/005/006/007/008/009/010/011/012、OBS-CLOSURE-001/002/003、R10-003 等按原编号保留。明确剩余：关键 legacy/Logcat 生产者完整覆盖、设备截图/节点/权限/跨代、长期总盘/内存/时延、历史兼容和 SAF 真实回读验证；无设备及独立压力/退化证据不宣称 100% 取证或全部关闭。新 CI 后仅按实际失败或明确缺口处置，不重复扩大台账或另建入口。

## 最近结项及继承证据

- 全仓测试有效性收敛专项：七项施工进入收尾，工程验证与实际性能目标已取得证据。Python 103.090→27.477秒（73.35%），Gradle 157→70秒（55.41%，不同CI运行器/缓存状态，非严格受控基准）；100任务中缓存39→64，6个测试进程实际运行，14/15个Kotlin编译任务命中缓存。施工前2416→2406个Kotlin入口（10个取消独立执行，其中4个原runtime方法仍由黄金入口调用），Python 286不变。测试源码54份不变，3736997→3741133字节（+0.11%）；XML用例累计10.184→13.762秒，维护工时及全部契约等效未证明，不宣称五项目标全核销。
- 最终隔离退化复验：与当前PP-DEV Git blob一致的5份生产组件，原三类退化（重复收据、错误返回联系人、单帧返回稳定）由6个独立/原黄金提取片段拦截，原始与恢复均通过；追加空确认收据、持久化拒绝仍返回成功、忽略返回位置三类各1个组件探针，原始/退化/恢复均符合预期。非完整现行黄金链路变异或Android真机。当前完整黄金入口及原有负向架构检测由[CI 47160969105](https://github.com/ttiaogou/FRDM/actions/runs/47160969105)验证。业务门禁使用同blob检测器、当前286份报告副本及现行清单代表性投影注入13项（黄金失败/跳过/缺失/重复映射、3个修正组件缺失），全部阻断且恢复通过；完整清单由CI通过。
- BGP-AUD-001 保持OPEN：施工六的3个修正入口在当前CI通过；固定10条剩余历史身份补回7条（两处类迁移、三条runtime事件、两条横向滑动）。2651项中2648条已关联当前执行入口，3条旧模型契约未取得完整目标；不等同于逐断言语义等效。最终增量对账及复验包 `PP-DEV-phase7-final-verification.zip` SHA-256 `d518bebb135d1ea26ad24d2289235fd693d11295ce195062b14fbf934c650f89`；`phase7_historical_delta.tsv` SHA-256 `a8cb45734421b204b3075c576b269cb250ace8785e92bc68ae698bed5afd9fcc`。原主TSV不覆盖，旧最终分类副本未找回。详见审计台账。
- 本专项停止扩大候选及重复全仓盘点；工程通过不等于设备验收、完整Runtime退化或历史语义全部核销。以后依现行第15分片维护新增/修复的独立失败边界，不恢复原5.4同形断言流水。C11/C21/C22、OCR跨版本接线及原盘点差异继续原编号跟踪。

- AS-A~G有限断言治理结项（非全仓断言等效证明）：A移除伪造串联轨迹，补真实浏览工作流组件；B限定首帧断言退役及UUID关联修复；C 24处日志驱动条件替换，45处runUntilLog、95处反射明确保留；D 5份架构测试加强检测，286方法不变；E明确处置、不再扩充；F本轮13/13；G撤除临时工作流并归并台账，正式CI及生产/测试源码与已验快照一致。三黄金入口/13组能力保持，6份Kotlin测试、5份Python测试、1份证据映射、1份生产诊断UUID修复、2份治理文档净变更。历史有限证据及保留理由见[AS-A至E完整处置及历史证据](https://github.com/ttiaogou/FRDM/blob/be62d0054b67433ec4c81b1751ceb96c89d6bee9/docs/audits/AUDIT_REGISTER.md)。 专项执行SHA `963e7c9e2386d3cd1074caef9f82c759c3fcb26a`，[AS-F 47204722741](https://github.com/ttiaogou/FRDM/actions/runs/47204722741) SUCCESS，Browse 2/2、Runtime 3/3、Static 8/8均KILLED_ASSERTION；共同基线与恢复分别1/6/7项PASS，全部tracked_clean=True；F-D06/D08合法格式正例PASS。F-B01/B02各实际计数0→1断言失败；F-C01私聊quota前置负向断言1171失败，F-C02黄金招呼首次样本错误交还租约的直接断言及另一个日志等待断言失败，F-C03实际提交等待条件失败（9步），不宣称均为直接最终业务断言。F-D01~08各1个Python目标断言失败，非Kotlin编译或运行证明。证据artifact：browse [15774271164](https://github.com/ttiaogou/FRDM/actions/runs/47204722741/artifacts/15774271164) SHA-256 `2181b73819cbc7f04f7ac37add3037652077ae01f2353b3a1ad347e5642f1211`；runtime [15772044837](https://github.com/ttiaogou/FRDM/actions/runs/47204722741/artifacts/15772044837) `b22067d30f46263a486608cb1a750af6860aecb7be32271e387201257629e283`；static [15772469181](https://github.com/ttiaogou/FRDM/actions/runs/47204722741/artifacts/15772469181) `4d0c04eae356f58182e08f0d0c4322ca325fb6ca3c7ff9114f01b1a2fc613935`（Actions元数据digest及原始job日志核对，未下载独立重算，2026-12-17到期；固定执行SHA保留脚本与矩阵）。[正常CI 47204723280](https://github.com/ttiaogou/FRDM/actions/runs/47204723280) SUCCESS，286 Python/27.210s、Gradle 28s、287当前XML报告/13组业务证据、两debug APK；CodeQL及发布按原条件跳过。时间受缓存/运行器影响，不宣称断言治理带来加速。首次临时YAML启动失败无job，修复后仅一轮实际专项；历史EQ01/EQ02/LOG01及未受影响M系证据继承。 BGP-AUD-001仍OPEN仅承接既有未证实边界：2651项中2648历史身份关联、3条VisibleDraftFlowTest完整旧契约未核销，原分类工作副本缺失及C11/C21/C22等原冲突/OCR跨版本接线继续跟踪；私聊/招呼未证明同一完整模型-Adapter事务，浏览从已验证滚动边界开始且未实际打开第二卡片；设备NOT_RUN，不晋级PROTECTED、不宣称正式发布或全量等效。有限断言专项不再重开或重复验证，未来仅依据真实新增故障/变更维护。

## 未结边界

- 其他未核销事项、既有设备验收缺口、观测/资源/隐私风险、A08 保护及职责证据映射依[审计台账](AUDIT_REGISTER.md)维护；不得凭本轮文档调整关闭。R09-F F01–F12 原设备清单仍独立保留。

## 最近结项与历史追溯

- GOV-TEST-001 七阶段工程验收及其他已核销事项以[唯一核销索引](AUDIT_CLOSED_INDEX.md)为准，不重复登记。
- 去流水化前完整记录：[检查点](https://github.com/ttiaogou/FRDM/blob/3f6d03be42011755c23f07d506bca4d0a8aeaa3e/docs/audits/AUDIT_CHECKPOINT.md)、[审计台账](https://github.com/ttiaogou/FRDM/blob/3f6d03be42011755c23f07d506bca4d0a8aeaa3e/docs/audits/AUDIT_REGISTER.md)。原始施工、迁移、CI 修复和逐项证据均由固定 Git 历史追溯，不在本检查点继续追加流水。
