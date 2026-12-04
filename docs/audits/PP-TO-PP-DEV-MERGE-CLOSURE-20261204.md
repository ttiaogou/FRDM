# PP → PP-DEV 合并工程结项记录（2026-12-04）

状态：**CLOSED（限定范围的工程结项）**。本记录是用户单独授权的项目交付证据，不是新增规范、平行台账或对既有审计事项的核销；不覆盖既有文档，不改变其状态。

## 1. 范围与基线

- 仓库 `ttiaogou/FRDM`，唯一写入分支 `PP-DEV`。
- 冻结来源 PP：[`fa472980860210ba522c13679a93ef9b789b5efa`](https://github.com/ttiaogou/FRDM/tree/fa472980860210ba522c13679a93ef9b789b5efa)；不把后续 PP 提交纳入本次工程，包括 MC-A `9a4b3b939ee46fbf2d10bc9b36c7fec597b92b66`。
- 工程交付及实际验证 SHA：[`3642e97788ff0ef476c358f5683d9d6cf0b3b5f0`](https://github.com/ttiaogou/FRDM/tree/3642e97788ff0ef476c358f5683d9d6cf0b3b5f0)；本结项文档的后续提交不是该 CI 的执行 SHA。
- 保持 PP-DEV 原有文档及有效保护；不追求文件、方法或断言数量归零。逐项明确处置，不以百分之百语义等效为本专项结项条件；未经证明的边界必须保留。
- 本次合并不是整分支无条件覆盖，也不授权删除历史文件、降低安全门禁或正式发布。

## 2. 施工记录

| 阶段 | Git SHA（固定链接） | 实际处置 |
|---|---|---|
| M01 | [`4bdb2fe2`](https://github.com/ttiaogou/FRDM/commit/4bdb2fe216b860eba7d164b30ddd6664c5379632) | 冻结迁移前 PP-DEV 基线；只读，无独立提交 |
| M02 | [`aff3e44c`](https://github.com/ttiaogou/FRDM/commit/aff3e44c883ffd85f3b77122dc32b9f6b13151ed) | 同步冻结 PP 生产源码 |
| M03 | [`dca6f19c`](https://github.com/ttiaogou/FRDM/commit/dca6f19c3f1276ec369c342a52802b80f7440502) | 测试夹具适配 |
| M04-A | [`aaccd14d`](https://github.com/ttiaogou/FRDM/commit/aaccd14d4d091e449b5bdc5fd469eb0bde0439ca) | 手势执行事实及契约 |
| M04-B | [`af197dd6`](https://github.com/ttiaogou/FRDM/commit/af197dd613c6f7628aaa8ceaafe9d04bcb8364aa) | 私聊、招呼、历史任务恢复 |
| M04-C | [`8c99e759`](https://github.com/ttiaogou/FRDM/commit/8c99e759c9bad2390968fd9b55fdb87c3e31cbb8) | 持久发送证明及草稿保护 |
| M04-D | [`1c0208e3`](https://github.com/ttiaogou/FRDM/commit/1c0208e340630028c8d71971a3a9c015fef8be13) | OCR 恢复 |
| M04-E | [`acce6912`](https://github.com/ttiaogou/FRDM/commit/acce691208cfe881d12d005cedcb23e9ab14d476) | 事件路由和故障证据 |
| M04-F | [`5ace17ba`](https://github.com/ttiaogou/FRDM/commit/5ace17bace10f7922d7e71dae804c29a23670da7) | 剩余架构和证据映射 |
| M05 | [`6040f2d7`](https://github.com/ttiaogou/FRDM/commit/6040f2d70418ac2de95aaaed6d8d7eb2ee9e379a) | 双分支差异、专项回归及分类契约 |
| M06 | [`3642e977`](https://github.com/ttiaogou/FRDM/commit/3642e97788ff0ef476c358f5683d9d6cf0b3b5f0) | 共享运行时回归迁移及最终工程验收 |

最终四个生产差异继续保留 PP-DEV 的额外保护：LocalReplySegmentTaskRepository.kt（发送凭证/身份不可变）、AiReplyObservationRuntime.kt（错误会话延期状态）、PrivateMessagesTraversalTaskExecutor.kt（错误会话历史记忆保留）、AiReplyDraftCoordinator.kt（草稿持久化及敏感日志）。这是有限源码审计与自动化证据，不宣称所有行为严格等效。

## 3. 黄金闭环和专项回归

| 原 PP 主入口/测试 | PP-DEV 承接证据 |
|---|---|
| PrivateMessagesGoldenClosureTest | 保留同名主入口；历史记忆补偿、冷启动检查点、身份重试、分段发送恢复、OCR 外部窗口/停止隔离等进入现有黄金入口 |
| ReceivedGreetingsGoldenClosureTest | 保留同名主入口；旧回调、原事务、错误详情隔离、静默恢复及真实历史分段续接进入现有入口 |
| BrowseGoldenClosureTest | 保留同名主入口；图片翻页、回调、静默外部窗口恢复、延期尝试额度一次返还 |
| PageRecoveryHandoffTest | 8/8 项名称关联 RunSessionLifecycleProtectionTest |
| OcrRecoveryProtectionTest | 18/18 项名称关联 OcrPluginRuntimeProtectionTest |
| 其他专项 | 资料页双事务、媒体子业务、持久化账本、OCR、统一观测及故障证据进入已有职责文件 |

M05 与 M06 迁入的场景通过最终 CI；保留 PP-DEV 原有用例，不因覆盖重叠而删除。主入口存在、方法名称关联及组合回归通过不代表全部旧断言、夹具或真机动作逐项等效。

## 4. 原基线独有 56 个检测脚本逐项处置

以两个固定 SHA 的完整文件树为准。38 个脚本由现行职责文件承接；16 个脚本无可发现测试方法，历史保留；2 个脚本的交付策略差异保留。对照 Python 方法主体：173 个可发现方法中，138 个主体一致、32 个同名适配、3 个未保留原方法。该统计为方法文本对照，非逐断言和辅助函数的形式化等效证明。

| 原基线路径 | 处置 | 承接位置/理由 |
|---|---|---|
| `tools/architecture/test_ai_decision_gateway_wiring.py` | 已承接 | `test_ai_boundaries.py` |
| `tools/architecture/test_ai_decision_policy_contracts.py` | 已承接 | `test_ai_boundaries.py` |
| `tools/architecture/test_ai_reply_business_policies.py` | 已承接 | `test_ai_boundaries.py` |
| `tools/architecture/test_ai_reply_policy_registry_wiring.py` | 已承接 | `test_ai_boundaries.py` |
| `tools/architecture/test_pp_m01c_draft_read_boundary.py` | 已承接 | `test_ai_boundaries.py` |
| `tools/architecture/test_pp_m01d2c_positive_message_boundary.py` | 已承接 | `test_ai_boundaries.py` |
| `tools/architecture/test_pp_d01b1_diagnostic_event_schema.py` | 已承接 | `test_observability.py` |
| `tools/architecture/test_pp_d01b2_typed_ingress_migration.py` | 已承接 | `test_observability.py` |
| `tools/architecture/test_pp_d01b_node_zip_retirement.py` | 已承接 | `test_observability.py` |
| `tools/architecture/test_pp_d01d1_batch_packager_retirement.py` | 已承接 | `test_observability.py` |
| `tools/architecture/test_pp_d01d2_legacy_inspector_retirement.py` | 已承接 | `test_observability.py` |
| `tools/architecture/test_pp_d01d3_legacy_node_cache_retirement.py` | 已承接 | `test_observability.py` |
| `tools/architecture/test_pp_d01d4_node_export_reference_regression.py` | 已承接 | `test_observability.py` |
| `tools/architecture/test_pp_d01f_single_export_entry.py` | 已承接 | `test_observability.py` |
| `tools/architecture/test_pp_d02_incident_evidence_migration.py` | 已承接 | `test_observability.py` |
| `tools/architecture/test_pp_d02r_full_contract_migration.py` | 已承接 | `test_observability.py` |
| `tools/architecture/test_pp_r10b_anomaly_node_evidence.py` | 已承接 | `test_observability.py` |
| `tools/architecture/test_pp_r11_incident_screenshot_coverage.py` | 已承接 | `test_observability.py` |
| `tools/architecture/test_business_results.py` | 已承接 | `test_engineering_delivery.py` |
| `tools/architecture/test_normalize_agent_parts.py` | 已承接 | `test_engineering_delivery.py` |
| `tools/architecture/test_pp_g01a_document_inventory.py` | 已承接 | `test_engineering_delivery.py` |
| `tools/architecture/test_pp_r09b_followup_cleanup.py` | 已承接 | `test_engineering_delivery.py` |
| `tools/architecture/test_pp_r09b_legacy_inventory.py` | 已承接 | `test_engineering_delivery.py` |
| `tools/architecture/test_gesture_behavior_results.py` | 已承接 | `test_gesture_safety.py` |
| `tools/architecture/test_m04_media_click_freeze.py` | 已承接 | `test_entry_authorization.py` |
| `tools/architecture/test_pp_l09b_entry_navigation.py` | 已承接 | `test_entry_authorization.py` |
| `tools/architecture/test_pp_m02_private_identity_reuse.py` | 已承接 | `test_entry_authorization.py` |
| `tools/architecture/test_pp_r09c_authority_acceptance.py` | 已承接 | `test_entry_authorization.py` |
| `tools/architecture/test_pp_r10a_child_component_evidence.py` | 已承接 | `test_entry_authorization.py` |
| `tools/architecture/test_pp_l09_entry_position_repair.py` | 已承接 | `test_page_observation.py` |
| `tools/architecture/test_pp_r09b_legacy_cleanup.py` | 已承接 | `test_page_observation.py` |
| `tools/architecture/test_pp_r05_integration_acceptance.py` | 已承接 | `test_responsibility_ownership.py` |
| `tools/architecture/test_pp_r06_integration_acceptance.py` | 已承接 | `test_responsibility_ownership.py` |
| `tools/architecture/test_pp_r07_integration_acceptance.py` | 已承接 | `test_responsibility_ownership.py` |
| `tools/architecture/test_pp_r09a_repository_acceptance.py` | 已承接 | `test_module_boundaries.py + test_responsibility_ownership.py` |
| `tools/architecture/test_pp_m01e2_recovered_detail_search.py` | 已承接 | `test_lifecycle_recovery.py` |
| `tools/architecture/test_pp_r09d_recovery_acceptance.py` | 已承接 | `test_lifecycle_recovery.py` |
| `tools/architecture/test_verify_boundaries.py` | 已承接 | `上述职责文件（88 项：83 主体一致、5 适配）` |
| `tools/architecture/test_pp_d01c_combined_export_migration.py` | 历史保留，不启用 | 原基线无可发现 test_ 方法；历史逆向/冻结或辅助证据留在 Git |
| `tools/architecture/test_pp_m01e_private_detail_message_search.py` | 历史保留，不启用 | 原基线无可发现 test_ 方法；历史逆向/冻结或辅助证据留在 Git |
| `tools/architecture/test_pp_r00_freeze.py` | 历史保留，不启用 | 原基线无可发现 test_ 方法；历史逆向/冻结或辅助证据留在 Git |
| `tools/architecture/test_pp_r06_diagnostics_migration.py` | 历史保留，不启用 | 原基线无可发现 test_ 方法；历史逆向/冻结或辅助证据留在 Git |
| `tools/architecture/test_pp_r06_greeting_evidence_migration.py` | 历史保留，不启用 | 原基线无可发现 test_ 方法；历史逆向/冻结或辅助证据留在 Git |
| `tools/architecture/test_pp_r06_message_read_evidence_migration.py` | 历史保留，不启用 | 原基线无可发现 test_ 方法；历史逆向/冻结或辅助证据留在 Git |
| `tools/architecture/test_pp_r06_page_evidence_migration.py` | 历史保留，不启用 | 原基线无可发现 test_ 方法；历史逆向/冻结或辅助证据留在 Git |
| `tools/architecture/test_pp_r06_private_candidate_migration.py` | 历史保留，不启用 | 原基线无可发现 test_ 方法；历史逆向/冻结或辅助证据留在 Git |
| `tools/architecture/test_pp_r07_greeting_visit_migration.py` | 历史保留，不启用 | 原基线无可发现 test_ 方法；历史逆向/冻结或辅助证据留在 Git |
| `tools/architecture/test_pp_r07_message_read_lifecycle_migration.py` | 历史保留，不启用 | 原基线无可发现 test_ 方法；历史逆向/冻结或辅助证据留在 Git |
| `tools/architecture/test_pp_r07_page_observation_migration.py` | 历史保留，不启用 | 原基线无可发现 test_ 方法；历史逆向/冻结或辅助证据留在 Git |
| `tools/architecture/test_pp_r07_paired_task_lifecycle_migration.py` | 历史保留，不启用 | 原基线无可发现 test_ 方法；历史逆向/冻结或辅助证据留在 Git |
| `tools/architecture/test_pp_r07_private_visit_migration.py` | 历史保留，不启用 | 原基线无可发现 test_ 方法；历史逆向/冻结或辅助证据留在 Git |
| `tools/architecture/test_pp_r07_recovery_lifecycle_migration.py` | 历史保留，不启用 | 原基线无可发现 test_ 方法；历史逆向/冻结或辅助证据留在 Git |
| `tools/architecture/test_pp_r07_send_follow_up_lifecycle_migration.py` | 历史保留，不启用 | 原基线无可发现 test_ 方法；历史逆向/冻结或辅助证据留在 Git |
| `tools/architecture/test_pp_r08_private_viewport_policy_migration.py` | 历史保留，不启用 | 原基线无可发现 test_ 方法；历史逆向/冻结或辅助证据留在 Git |
| `tools/architecture/test_pp_r09f_apk_delivery.py` | 部分承接，交付差异保留 | test_engineering_delivery.py；固定证书、独立交付和最终签名策略不强制同步 |
| `tools/ci/test_development_signing.sh` | 不迁移 | PP 固定证书及独立 APK 交付专项，PP-DEV 保持现有可选开发签名和构建策略 |

未保留原名称的三项：`test_rejects_removed_or_bypassed_final_signing_gate`、`test_rejects_independent_delivery_gate_bypasses`、`test_required_development_signer_rejects_default_debug_apk`。不将 PP-DEV 的普通调试构建等同正式签名发布；若未来要求正式交付，必须另行完成发布策略与相应门禁验收。

## 5. 最终 CI 证据

[Freedom CI #47278659542](https://github.com/ttiaogou/FRDM/actions/runs/47278659542) — SUCCESS，执行 SHA `3642e97788ff0ef476c358f5683d9d6cf0b3b5f0`。

| 检查 | 结果 | 证据 |
|---|---|---|
| 架构检测 286 项 | PASS | job [144858552690](https://github.com/ttiaogou/FRDM/actions/runs/47278659542/job/144858552690)，Ran 286 tests；ARCHITECTURE CHECK PASSED |
| 全模块 Gradle 测试 | PASS | job [144858552348](https://github.com/ttiaogou/FRDM/actions/runs/47278659542/job/144858552348)，BUILD SUCCESSFUL |
| 手势行为门禁 | PASS | 同 job，25 required cases |
| 业务能力门禁及三黄金入口 | PASS | 同 job，288 current-run reports / 13 capability groups |
| Freedom debug APK 构建 | PASS | job [144858843478](https://github.com/ttiaogou/FRDM/actions/runs/47278659542/job/144858843478) |
| OCR debug APK 构建 | PASS | job [144858843403](https://github.com/ttiaogou/FRDM/actions/runs/47278659542/job/144858843403) |
| CodeQL | SKIPPED | PP-DEV 分支条件 |
| 固定证书签名、候选 APK 上传和正式发布 | SKIPPED | PP-DEV 分支条件 |
| 真机复测 | NOT_RUN | 本次未取得新设备验收证据 |

## 6. 最终裁决及保留事项

- M01～M06 工程结项；56 项均有处置决定，不要求所有差异消除。未发现需要在本专项立即新增的业务检测文件；不额外施工。
- 未证明的逐断言/夹具等效性、历史 BGP-AUD-001 等既有开放问题仍按原台账追踪，本记录不关闭或覆盖它们；不将历史阶段的既有有限证据提升为全面验证。
- 固定签名、CodeQL、发布及设备验收未完成，不能据此宣称正式 APK 已交付或全部能力已取得真机验收。后续仅按新增变更、真实故障或独立授权维护。
- 本记录为独立的一次性合并交付记录；既有规范、治理台账、索引、测试、生产代码及 CI 不改动。结项记录提交后的 CI 如有触发，以实际执行结果为准。
