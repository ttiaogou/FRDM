# BIR-01-R2-01｜分类纠正与审计基线收敛

状态：R2-01 完成（限定分类/台账对齐范围）；R2-02 至 R2-08 尚未完成。NOT_FOR_IMPLEMENTATION。不是代码施工授权。

## 1. 基线和范围

- 源码锚点：PP-DEV `250e6a3f437689e5eaa546ad8734b839f52736a0`。原始 456 个生产对象覆盖台账保留，R1 分类覆盖仍为历史输入。
- 对比原始 c429d26454ea21da15fa17910cb18d648de5ee0c 至当前锚点：18 个生产路径修改，无生产路径新增/删除；逐个读取当前 blob。对比 e1bc4ed7c8a841158751e4ddfe7391d138384e7f 至锚点：13 个生产路径修改。
- 原始台账的 105 个直接命中路径均已读取（104 个程序化符号扫描 + 147 配置合同实际读取）；逐一检查 R1 的 35 个招呼专属候选的反向消费者。另对生产变更路径重读，避免沿用旧代码位置。源文件符号静态扫描使用声明名/关联类型，不把未命中当成不可达证明。原 351 个无直接命中的对象保留 R1 分类，不宣称重新完成全仓语义审计。
- 250e6a3 的 B-10 同窗口 Activity 所有权修复期间推进 HEAD：已复核 Adapter/Components/AppCompositionRoot/NearbyBrowseRuntime 新 blob；ProfileCapture.PersonalVisit 新增 attachNavigation/invalidateNavigation、现有 visit 关联 SelfNavigationTransition，业务父所有权和 pending command 仍独立。R2-03/06 设计必须使用新基线，不能丢失这部分。B-41 变更的 DraftCoordinator、Gateway、诊断和 transport 亦已刷新 blob；逐符号发送/诊断设计由 R2-05/06 完成。

## 2. 已完成的分类和表格纠正

| 分类 | R1 | R2-01 |
|---|---:|---:|
| COMPOSITION | 6 | 6 |
| GLOBAL_GOVERNANCE | 4 | 4 |
| GREETINGS_ONLY | 35 | 31 |
| MIXED | 20 | 23 |
| OTHER_BUSINESS | 27 | 27 |
| PRIVATE_ONLY | 4 | 4 |
| SHARED_CAPABILITY | 303 | 303 |
| SHARED_TRANSACTION | 57 | 58 |

- 35 个原专属候选中，4 个不得整文件归入招呼：122（共用会话头像）、128（共用导航/拦截诊断）、133（共享 profile 延迟重试）、134（共享 profile 滑动/许可）。剩余 31 个专属职责候选，其中 130 在限定扫描内无外部生产符号引用，单独 HOLD；其余 30 仍需精确消费点及 fixture/编译闭合后才允许迁移。没有实际移除任何业务或代码。
- 306 从 SHARED_TRANSACTION 改 MIXED：共享账本与招呼专属证据不能混为一体，历史记录字段保持。147 保持 COMPOSITION 作为通用启动配置接缝，明确不归招呼独有、不拆除其他业务字段。269 保留 SHARED_TRANSACTION 但限定为私聊↔招呼配对协调，不当作通用恢复。
- 补齐共享事务表遗漏 084/093/259/262/269/306，同时加入 133/134；306 作为涉及共享账本的混合对象同时登记混合表，不宣称整个文件共享。补齐混合/装配 147/328 并新增 122/128/306。125 修正为有状态独立实例。132 额外保留私聊也消费的 PROFILE_ACTIVITY hint。138 检查点类与 132 标量解析的错误退役行已纠正；保留 138 自身迁移记录。
- 共享事务台账 63 行，混合/装配台账 31 行，退役台账 45 行；三表为当前工作表，R1 原始 coverage/overrides 保持原样。未完成的精确设计不能用通用目标代替，归相应 R2 后续任务。

## 3. R2 当前唯一分类索引和专属复核证据

- `BIR-01-R2-CLASSIFICATION-BASELINE.tsv`：456 个原对象完整索引，R1→R2 分类、路径、当前 blob、证据范围及后续边界，优先于 R1 分类矛盾描述。
- `BIR-01-R2-01-EXCLUSIVE-REVERSE-CONSUMERS.tsv`：35 个原专属候选逐行核验，证据中的 Adapter/Components 分别指 MomoSocialAdapter.kt/MomoSocialAdapterComponents.kt；显式标注旧锚点的行号不得当作当前行号；无全量编译调用图声明。
- `BIR-01-R2-01-BASELINE-DELTA.tsv`：18 个变更生产路径原/现 blob。

## 4. 阶段边界

R2-01 的分类收敛不等于后续源码拆分就绪。共享导航/弹窗 R2-02，profile/identity R2-03，read/OCR/session R2-04，draft/send R2-05，task/recovery R2-06，剩余大宿主逐符号和动态注册/测试消费闭合 R2-07，整体验证及可执行施工批次 R2-08。原 R1 的 351 个无直接命中路径未重新全量语义扫描、编译级引用闭合和运行验证均未执行；所有专属候选仍禁止实际删除。未运行 Gradle/CI/真机。后续阶段由 Chat 继续设计，不转交 Codex 自主裁决。
