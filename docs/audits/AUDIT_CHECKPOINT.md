# AUDIT_CHECKPOINT — PP 当前治理检查点

## 最近工程验证基线

- 仓库 `ttiaogou/FRDM`；唯一授权分支 `PP-DEV`。最近实际工程验证SHA `963e7c9e2386d3cd1074caef9f82c759c3fcb26a` [正常CI 47204723280](https://github.com/ttiaogou/FRDM/actions/runs/47204723280) SUCCESS（286 Python、287当前报告、13组业务证据、两debug APK；CodeQL/发布条件跳过，真机NOT_RUN）。最终收尾提交仅撤除临时专项工作流及更新台账，其自动CI以实际结果为准。

## 当前治理任务

- 统一观测专项第一批 UO-A/B/C：施工基线 `64b63753ec72fcf053e6506ca0d289c165a57da5`，上一实际工程交付 SHA `3642e97788ff0ef476c358f5683d9d6cf0b3b5f0` [CI 47278659542](https://github.com/ttiaogou/FRDM/actions/runs/47278659542) SUCCESS；新提交验证 PENDING。OWN-30 生产者按用途映射、异常双入口改为一次 typed+独立展示、展示入口复用既有脱敏、AI transport 原 run 绑定、OCR 预检 display-only 与 Host 回调原 request 绑定；Incident writer 保存当前/最高分类及序号，导出从封存事实投影，旧目录不混算。未改变恢复终态、业务算法、任务授权、手势、默认预算和综合 ZIP 入口。AIOBS-004/008/010、OBS-CLOSURE-002/003 原位跟踪；现有 B05/A09 文件补独立回归，新 CI、完整调用者覆盖、故障注入及真机 PENDING/NOT_RUN，不核销。所有仅 legacy 或 Logcat 的关键调用点尚未逐一迁移，UO-A 按职责/用途完成映射、逐调用点验证未完成。下一步优先完成第一批 CI 与剩余必要生产者核对，再 UO-D/E（统一取证、资源和封存生命周期）。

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
