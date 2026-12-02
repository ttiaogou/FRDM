# AUDIT_CHECKPOINT — PP 当前治理检查点

## 已验收基线

- 仓库 `ttiaogou/FRDM`；分支 `PP-DEV`；HEAD `4dddea282444646bb7a6df8b59f0b0353488b690`；tree `42ef2107e674631f7f455a958782caa3c7abce7e`。
- [Freedom CI 46793127678](https://github.com/ttiaogou/FRDM/actions/runs/46793127678)：架构174/174（77.056s）、新准入3/3、架构硬检测、手势6项、业务13能力组/11份本轮报告、Freedom/OCR APK 构建及 CodeQL 全部通过；正式发布及固定签名步骤跳过，真机 NOT_RUN。
- 现行职责与未结事项分别见[职责表](RESPONSIBILITY_MAP.md)、[审计台账](AUDIT_REGISTER.md)；本检查点不授权施工。

## 当前任务

- BGP-AUD-001（OPEN）：旧行为保护复核第三阶段；施工基线 `a38c17f7cfb941f3c63e73351dfac08d5878825a`（[CI 46795650608](https://github.com/ttiaogou/FRDM/actions/runs/46795650608) success），旧测试只读来源 `19ab9864023fe459537868f44668da3e59ae2f8e`。原有38个行为方法保留，按35个锁定施工单元选取独立边界新增176个方法；行为文件11→14、架构文件9不变，三条黄金入口不变。
- 新准入：MomoReceivedGreetingsProtectionTest、GestureRuntimeProtectionTest、OcrPluginRuntimeProtectionTest；原准入检测器及业务/手势XML结果门禁同步更新。13能力组、3个黄金场景、186个非黄金组件场景、25个手势场景共214个行为方法。[CI 46805187097](https://github.com/ttiaogou/FRDM/actions/runs/46805187097)（`9e4ed45610266158f59b26b934e8e68cf0b0d6e4`）架构和双 APK 构建通过；JUnit 单例初始化、app 测试孤立注解阻断回归与 CodeQL。修复仅调整两个测试源码容器/注解，214 个方法及原断言、结果门禁保持；修复后 CI、真实退化注入、真机验证和全部旧断言等效性待核验，不提前宣称通过或关闭。
- [GOV-TEST-001 测试体系重建](AUDIT_CLOSED_INDEX.md)保持 CLOSED；本轮只跟踪 BGP-AUD-001，不重新打开历史治理任务。后续执行结果依实际 Git/Actions 核验，不反复提交自引用状态。


## 最近结项：测试体系重建

| 项目 | 验收结果 |
| --- | --- |
| 七阶段 | CLOSED：基线、结构、迁移、等效性、退役、回归、治理 |
| 架构测试文件 | 55 → 9；55个旧文件已退役 |
| 行为测试文件 | 11，不变；两类合计20 |
| 架构测试用例 | 171 → 174，原171条映射全部保留，新准入3项通过 |
| 等效性 | 171组 AST、19项夹具、280项依赖，无差异；独立171项通过 |
| 防膨胀 | 第15分片与现有检测器准入；无新测试文件/CI Job |
| 耗时 | 原基线119.612s → 正式切换89.539s → 最终77.056s；单次 Python 测量，不代表均值 |
| 最终 CI | 46793127678 success；起止时间差 432s（单次） |

历史证据：[收敛前完整检查点](https://github.com/ttiaogou/FRDM/blob/4dddea282444646bb7a6df8b59f0b0353488b690/docs/audits/AUDIT_CHECKPOINT.md)（含171条逐用例映射、55条退役 blob、各阶段证据）；[收敛前完整审计台账](https://github.com/ttiaogou/FRDM/blob/4dddea282444646bb7a6df8b59f0b0353488b690/docs/audits/AUDIT_REGISTER.md)（含原9条 CLOSED 事项）；[冻结原件](https://github.com/ttiaogou/FRDM/tree/1c8674fecf14b68ba09c9783f2201a03e156477d)。以上均为固定 SHA，不新增归档文件。

## 未结边界

- A08 数据与通信安全覆盖、既有9个失效职责链接、历史恢复证据不确定性及其他原问题，继续在审计台账原位跟踪，不随本次核销。
- BP-007 同步 I/O、BP-010 长期运行压力、截图实际时效/设备取证、签名/安装及 R09-F 设备清单等尚未全部验收；不以工程 CI 替代真机证据。设备矩阵及历史授权见固定历史检查点；[真机行为基线](DEVICE-ACCEPTED-BEHAVIOR-20261129.md)不变。

