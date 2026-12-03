# AUDIT_CHECKPOINT — PP 当前治理检查点

## 最近工程验证基线

- 仓库 `ttiaogou/FRDM`；唯一授权分支 `PP-DEV`。最终工程验收基线 `d3ad0f2c131e7d518aa5e5ba7066f19d05bff4c0` [CI 47160969105](https://github.com/ttiaogou/FRDM/actions/runs/47160969105) SUCCESS：286项Python（27.477秒）、2406项Kotlin（286份XML，0失败/跳过）、三黄金入口、13组业务、25项手势、两debug APK；CodeQL/固定签名/发布按条件跳过，真机 NOT_RUN。

## 当前治理任务

- 全仓测试有效性收敛专项：七项施工进入收尾，工程验证与实际性能目标已取得证据。Python 103.090→27.477秒（73.35%），Gradle 157→70秒（55.41%，不同CI运行器/缓存状态，非严格受控基准）；100任务中缓存39→64，6个测试进程实际运行，14/15个Kotlin编译任务命中缓存。施工前2416→2406个Kotlin入口（10个取消独立执行，其中4个原runtime方法仍由黄金入口调用），Python 286不变。测试源码54份不变，3736997→3741133字节（+0.11%）；XML用例累计10.184→13.762秒，维护工时及全部契约等效未证明，不宣称五项目标全核销。
- 最终隔离退化复验：与当前PP-DEV Git blob一致的5份生产组件，原三类退化（重复收据、错误返回联系人、单帧返回稳定）由6个独立/原黄金提取片段拦截，原始与恢复均通过；追加空确认收据、持久化拒绝仍返回成功、忽略返回位置三类各1个组件探针，原始/退化/恢复均符合预期。非完整现行黄金链路变异或Android真机。当前完整黄金入口及原有负向架构检测由[CI 47160969105](https://github.com/ttiaogou/FRDM/actions/runs/47160969105)验证。业务门禁使用同blob检测器、当前286份报告副本及现行清单代表性投影注入13项（黄金失败/跳过/缺失/重复映射、3个修正组件缺失），全部阻断且恢复通过；完整清单由CI通过。
- BGP-AUD-001 保持OPEN：施工六的3个修正入口在当前CI通过；固定10条剩余历史身份补回7条（两处类迁移、三条runtime事件、两条横向滑动）。2651项中2648条已关联当前执行入口，3条旧模型契约未取得完整目标；不等同于逐断言语义等效。最终增量对账及复验包 `PP-DEV-phase7-final-verification.zip` SHA-256 `d518bebb135d1ea26ad24d2289235fd693d11295ce195062b14fbf934c650f89`；`phase7_historical_delta.tsv` SHA-256 `a8cb45734421b204b3075c576b269cb250ace8785e92bc68ae698bed5afd9fcc`。原主TSV不覆盖，旧最终分类副本未找回。详见审计台账。
- 本专项停止扩大候选及重复全仓盘点；工程通过不等于设备验收、完整Runtime退化或历史语义全部核销。以后依现行第15分片维护新增/修复的独立失败边界，不恢复原5.4同形断言流水。C11/C21/C22、OCR跨版本接线及原盘点差异继续原编号跟踪。

- 断言语义专项 AS-A：第一批 `12400b52a013a02b37f819bbe0518505e172ed61` [CI 47170624571](https://github.com/ttiaogou/FRDM/actions/runs/47170624571) SUCCESS。第二批（该提交为基线）：B03 既有文件增加生产 AndroidAccountBrowseWorkflow 组件回归（预置已打开对象的起始阶段，真实调度回调自行确认详情、提交唯一 BACK、错位后双样本复核、实际调度下一轮滑动规划）；B01/B02 既有黄金调用的 Runtime 方法增加真实入参及配额状态断言。原三黄金入口、全部有效断言及生产实现不变；新组件用例纳入现有业务证据门禁。第二批 [CI 47172398338](https://github.com/ttiaogou/FRDM/actions/runs/47172398338) SUCCESS；非完整卡片打开、图片翻页、平台手势/真机验收；私聊/招呼人工拼接替代、Runtime 退化复验尚未核销。 AS-F 第一批（固定基线 `69cda6e2e23501495bf4f307eaaa1b1d5b3886f0`，[CI 47172398338](https://github.com/ttiaogou/FRDM/actions/runs/47172398338) SUCCESS）：隔离 Kotlin/JVM 以4份 Git blob 一致源码（配额类从完整文件提取）及12个现行测试方法/夹具的等义断言提取运行，原始12/12 PASS，7个独立组件变异均编译成功并触发8次目标断言失败，无非断言错误；恢复12/12 PASS。M03收据及参与者去重、M08位置阈值及错位重置、M09单样本/稳定门禁/错误页门禁。证据包 `PP-DEV-AS-F-first-evidence.zip` SHA-256 `f23516e03483b378fe0442387a9c067406c1742868a702c4a1c5c830505afbe5`（交付附件）。非完整 Gradle/JUnit 或黄金 Runtime 变异；新增AS-A断言、M01/M02/M04/M05/M06/M07/M10及完整黄金链路仍待验证，不授权退役断言，真机NOT_RUN。

## 未结边界

- 其他未核销事项、既有设备验收缺口、观测/资源/隐私风险、A08 保护及职责证据映射依[审计台账](AUDIT_REGISTER.md)维护；不得凭本轮文档调整关闭。R09-F F01–F12 原设备清单仍独立保留。

## 最近结项与历史追溯

- GOV-TEST-001 七阶段工程验收及其他已核销事项以[唯一核销索引](AUDIT_CLOSED_INDEX.md)为准，不重复登记。
- 去流水化前完整记录：[检查点](https://github.com/ttiaogou/FRDM/blob/3f6d03be42011755c23f07d506bca4d0a8aeaa3e/docs/audits/AUDIT_CHECKPOINT.md)、[审计台账](https://github.com/ttiaogou/FRDM/blob/3f6d03be42011755c23f07d506bca4d0a8aeaa3e/docs/audits/AUDIT_REGISTER.md)。原始施工、迁移、CI 修复和逐项证据均由固定 Git 历史追溯，不在本检查点继续追加流水。
