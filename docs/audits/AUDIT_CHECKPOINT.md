# AUDIT_CHECKPOINT — PP 当前治理检查点

仅记录当前进度，不替代 [AGENTS.md](../../AGENTS.md)，不授权下一阶段改动。历史见 Git 提交及原审计报告。reviewedHead/tree 为本轮实际复核的施工前基线，最近完整 CI 已通过的提交另见已验收工程基线；本次结项记录提交的 SHA 和 CI 以 Git/Actions 实际记录为准，避免自引用及无意义反复提交。













## PP-DEV 架构测试体系重建第七阶段：统一测试治理准入（2026-12-02）

- reviewedHead: `ab689fd00b4eef6a1f8dbee4e971b7ec1c7b25e1`；reviewedTree: `bd3bcc20d60ef14b4048d9e51f1a5db3b3539dcc`；PP-DEV。第六阶段记录 CI [46790723471](https://github.com/ttiaogou/FRDM/actions/runs/46790723471) 五项通过、发布跳过。正式切换 CI 46789761786 整轮起止 402s，原冻结 CI 46771010905 为470s；单次对照，非平均。用户授权第15分片与规则去重、原检测器准入和必要正反例。
- 规范职责迁移：业务保护 §1 通用保护原则、§4 通用准入/退役、§5 通用验证/交付/证据要求迁入15；业务契约、三黄金入口、业务能力登记与验收、真机复测、黄金证据、业务证据门禁保留。第10分片通用可测试性迁入15，AI专属正文保留。AGENTS 保持唯一施工授权，增加15导航和必读要求；持续架构治理规范不动。现行汇编由新分片正文同步，INTEGRITY.json 更新受影响项及行号、SHA-256、字节数；历史原件及01–09、11–14正文不动。第15分片4节，规则不以历史哈希冻结测试实现。
- 原 verify_boundaries.py 增加单一 TEST_SOURCE_REGISTRY（A01–A10/B01–B07，A08 暂空，9个 Python/11个 Kotlin 测试文件及7个必要辅助源码）；比对实际源码，阻断未登记路径、退役文件复活、必需文件缺失、重复登记；保护现有 unittest/硬检测/结果门禁及共享 Gradle 入口的显式过滤、条件跳过。Git checkout 扫描 tracked/非忽略本地文件；导出树扫描排除生成/缓存目录。仅静态路径与已知入口检查，不声称穷尽任意动态脚本、Gradle 自定义 sourceSets 或恶意变更规则本身；职责语义和授权仍须审计。无新增 CI workflow/job、无新测试文件。
- A10 追加3个准入验证用例，原171方法内容逐字不变，预计174项；行为测试及配置不动。正反例覆盖现行登记、未登记/退役/未批准 A08、必需源缺失、正常资源不误判、发现过滤及条件跳过。既有171对映和55退役台账不变。A08实质覆盖缺口、既有9个历史失效链接及真机验收不在本轮。实际完整CI和新增正反例待验，不提前结项。


## PP-DEV 架构测试体系重建第六阶段：正式切换后回归与退化验证（2026-12-02）

- reviewedHead: `3ec9f3620509e564d0fe4d764dbe68bdae2c0723`；reviewedTree: `1072a4fcbfcde60d62eaefe0816171459487971d`；PP-DEV。实际 [正式切换 CI 46789761786](https://github.com/ttiaogou/FRDM/actions/runs/46789761786) 对应上述 HEAD。[架构 job 143148991564](https://github.com/ttiaogou/FRDM/actions/runs/46789761786/job/143148991564) 实际执行 171 个用例、171 PASS、0 failure/error/skip；逐 ID 对照 171 条迁移映射，缺失/多余/重复均为 0；原 ARCHITECTURE CHECK PASSED。冻结基线 119.612s → 正式切换 89.539s（单次 Python unittest 测量减少 30.073s，25.14%，不是整个 CI 耗时结论）；过渡期 342 项与一次性审计已撤销，不计入长期耗时对比。
- [行为门禁 job 143148991965](https://github.com/ttiaogou/FRDM/actions/runs/46789761786/job/143148991965) 一次 Gradle 执行成功；GESTURE_BEHAVIOR_PASSED（6 必需用例），BUSINESS_CAPABILITY_EVIDENCE_PASSED（11 份本轮报告、13 能力组）；现行 manifest 明确要求 PrivateMessagesGoldenClosureTest、ReceivedGreetingsGoldenClosureTest、BrowseGoldenClosureTest 三个不同黄金入口实际通过。与冻结 Git tree 比较仅 55 旧测试移除、9 新测试新增、现有检查点及职责表修改，所有生产源码、Kotlin 行为测试、硬检测器、配置和原 CI 工作流 blob 均未改变。
- 代表性退化拦截以正式切换后实际 PASS 的原有负向/注入用例及其源码断言复核为证据，以下不是仅按方法名推断，也不是另外修改生产仓库并重新构建的独立 mutation run。复合断言及现有正反 fixture 继续保留，不额外增加文件或平行门禁。

| 保护职责 | 实际通过的用例（简写） | 原有注入/判定证据 |
| --- | --- | --- |
| A01 | test_module_boundaries.ModuleCoverageTest.test_excluded_placeholder_cannot_hide_production_code | 对排除清单 fixture 注入 class/fun/val 生产声明，要求均产生违规；空/仅历史注释允许 |
| A01 | test_module_boundaries.ModuleBoundaryVerifierTest.test_business_module_cannot_add_runtime_dependency | 模拟 business 多出 gesture-runtime 依赖，要求精确识别非法依赖；属于策略差集自测 |
| A02 | test_responsibility_ownership.DomainOwnershipTest.test_missing_or_duplicate_authority_and_disconnected_edge_are_rejected | 重复/缺失 owner 及删除实际源码副本中的接线 token，要求检测器拒绝 |
| A03 | test_entry_authorization.UnifiedAuthorityPathsTest.test_extra_dispatch_and_capability_paths_are_rejected | 在内存源码图注入 6 类额外派发、租约构造、入口及状态路径，要求 authority_violations 非空 |
| A05 | test_lifecycle_recovery.RecoveryAdmissionTest.test_missing_recovery_or_callback_gate_is_detected | 对每个必需恢复/回调 token 作源码副本替换，逐项要求路径及 token 对应违规 |
| A06 | test_gesture_safety.GestureSafetyResultsTest.test_all_required_cases_must_pass_and_must_not_be_skipped | 临时 XML 正例放行；必需动力学测试报告改为跳过必须拦截 |
| A09 | test_observability.NodeExportReferenceTest.test_reference_gate_detects_wire_literals_config_and_test_imports | 5 类退役广播、字面量、keep 规则、测试 import、旧打包调用须命中；合法负例及历史文档不误报 |
| A10 | test_engineering_delivery.BusinessResultsTest.test_fault_injection_cannot_alias_three_closures_to_one_test | 将招呼入口映射到私聊入口，必须拦截黄金闭环重名 |

- A09 故障截图与导出：同一正式 CI 中 IncidentScreenshotCoverageTest.test_incident_creation_has_one_central_screenshot_attempt 及 test_ai_export_references_canonical_incident_screenshot 实际 PASS，核对集中截图尝试、缺失原因、统计顺序和导出引用；这是现有源码静态契约验证，不是新增真实设备故障或删除截图调用的独立注入。行为门禁的生产组件测试正常执行，不宣称全场景真机覆盖。A08 网络、证书等原体系未证实覆盖仍独立待审计。
- 本轮复核时各任务状态：Group 1 — Architecture boundaries: success；Groups 2–3 — Action safety and business closures: success；Group 4 — Build OCR plugin debug APK: success；Group 4 — Build Freedom debug APK: success；Group 4 — Java and Kotlin CodeQL analysis: success；Group 4 — Publish verified APKs: skipped。签名校验在该 PP-DEV debug 构建中跳过，不代表正式发布验收；本轮未真机测试。完整 CI 总耗时、仍未完成的任务及第六阶段最终结项须以实际完成记录复核；不伪造 PASS，不再为记录反复触发 CI。此次只在已有检查点登记上述证据，未修改测试、生产代码、配置或执行入口。第七阶段防膨胀准入治理尚未施工。


## PP-DEV 架构测试体系重建第五阶段：正式切换与旧测试退役（2026-12-02）

- reviewedHead: `ab7312f9848b52c9d3ca3401fead30df40d51777`；reviewedTree: `d2181c0eeea70957b0525c0cb669d7b3b47d8075`；施工分支 PP-DEV。用户已明确授权第五阶段退役。冻结备份 [pp-dev-architecture-tests-legacy-20261201](https://github.com/ttiaogou/FRDM/tree/1c8674fecf14b68ba09c9783f2201a03e156477d)（tree f8864c7229e1695a07a2c18709a462fbc144ef62）复核通过，55 个旧 test_*.py 在施工前与备份 blob 完全一致。
- 第四阶段 [CI 46788510830 / architecture job 143144613045](https://github.com/ttiaogou/FRDM/actions/runs/46788510830/job/143144613045) 已通过：原 342 个用例全部通过，171 组 AST、19 个 fixture、280 个 global binding、0 issue；711 个 UTF-8 文件、2 个非文本文件、0 个保留代码引用命中；临时工作树实际不存在 55 个旧文件，9 个新文件独立执行 171/171（111.560s），missing/extra 为空，失败、错误、跳过、expected failure、unexpected success 均为0，原硬检测 0，MIGRATION_PHASE4_VERIFIED。行为门禁已通过；核验时该 CI 任务状态：Group 1 — Architecture boundaries: success；Groups 2–3 — Action safety and business closures: success；Group 4 — Build OCR plugin debug APK: success；Group 4 — Java and Kotlin CodeQL analysis: in_progress；Group 4 — Build Freedom debug APK: success。此前第三阶段完整 CI 两 APK 构建及 CodeQL 已通过。新正式切换提交仍需完整 CI 与第六阶段验收，不将未完成检查记为通过。
- 实际退役范围仅为下表 55 个旧 Python 测试命名文件（39 个原活动模块、16 个非活动/历史辅助模块），与第四阶段候选清单精确一致。9 个新测试文件原 blob 不变，171 个新 ID 与原 ID 一对一映射保留；原检测引擎、run_live_checks.py、normalize_agent_parts.py、__init__.py、4 个 JSON 配置/历史清单、Kotlin 行为测试、生产代码、AGENTS 和规则正文不改。无需额外历史辅助模块（独立运行已验证）。不创建仓内 legacy 副本，原件保留在固定历史 SHA 与备份分支。
- 现行职责表中的 17 个活动旧链接按实际迁移映射改为新职责文件，5 个非活动旧链接指向冻结 SHA 并标为历史证据，未把非活动用例宣称为现行保护；7 个历史检查点相对链接改为固定 SHA，正文、原用例映射及历史证据不改。职责表中本轮之前已不存在的 9 个不同旧路径仍是既有文档遗留事项，未擅自修复或重新分配保护。扫描命中的其他日期化盘点、归属台账、历史报告、archive 以及 pp_r01_contracts.json 的原路径/哈希是历史证据，保持原样；R00 报告的辅助函数保留说明是 PP 历史状态，PP-DEV 现已退役该历史模块。不得据历史清单恢复旧冻结门禁。
- 移除仅为第四阶段存在的临时工作树/AST/引用审计步骤；经字节内容比较恢复至第三阶段已验收原 android-build.yml，不改变既有 unittest discovery、硬检测、业务/手势门禁、APK、签名及 CodeQL 条件。正式 CI 预计仅发现 171 个架构用例；第六阶段复核真实结果、代表性退化拦截、CI 耗时和完整构建。本次无生产行为变化，无真机验收声明。A08 原体系新增安全覆盖需求仍独立待审计。

| 退役文件（相对仓库路径） | 冻结原件 blob |
| --- | --- |
| `tools/architecture/test_ai_decision_gateway_wiring.py` | `096676f9328afff950cfc9cdc1f8d8eef1631535` |
| `tools/architecture/test_ai_decision_policy_contracts.py` | `48f0b1596bec88f7f70157095525dce514133669` |
| `tools/architecture/test_ai_reply_business_policies.py` | `53085d09e3e5c84c2fdfcc4b9f4747aefd99e399` |
| `tools/architecture/test_ai_reply_policy_registry_wiring.py` | `aa51aa3c3e13fe4d3734101f12701102aaf811fb` |
| `tools/architecture/test_business_results.py` | `b42ee6ec42bf75df80517cb83409bb51142180d1` |
| `tools/architecture/test_gesture_behavior_results.py` | `79a64077e0c587c9f735e5fe32a0e621dabe7166` |
| `tools/architecture/test_m04_media_click_freeze.py` | `ee58f6fec177d78317a11b59cb435698360a113e` |
| `tools/architecture/test_normalize_agent_parts.py` | `2e7758fa2bccf0f02bd9b39c30b074a071374ed9` |
| `tools/architecture/test_pp_d01b1_diagnostic_event_schema.py` | `1b2dcc497fd7c313efc7633f4edfa2df1276d465` |
| `tools/architecture/test_pp_d01b2_typed_ingress_migration.py` | `e846f3da03534f7bee1402b4148c377312766be4` |
| `tools/architecture/test_pp_d01b_node_zip_retirement.py` | `a81475c5d55dde34e4c605110f6c2168719b9af1` |
| `tools/architecture/test_pp_d01c_combined_export_migration.py` | `83e1dcfe13b3fdc8a55d284082af4b8ee551e45a` |
| `tools/architecture/test_pp_d01d1_batch_packager_retirement.py` | `cf6c5f76348a256e3e420ad0f0c78c31c426de52` |
| `tools/architecture/test_pp_d01d2_legacy_inspector_retirement.py` | `667cd324835197c48659e9f1f346c48709459990` |
| `tools/architecture/test_pp_d01d3_legacy_node_cache_retirement.py` | `f5f6e175283cdf3eb01b114d02658ae24a189db4` |
| `tools/architecture/test_pp_d01d4_node_export_reference_regression.py` | `37b6461e14fb578512cf3ef946b790c126feb378` |
| `tools/architecture/test_pp_d01f_single_export_entry.py` | `ce5c597d093bdf55c51d4c428cc0438409f1a349` |
| `tools/architecture/test_pp_d02_incident_evidence_migration.py` | `199bac2f1a7876c133a052700860047a73185dd1` |
| `tools/architecture/test_pp_d02r_full_contract_migration.py` | `d73fc16f7fb2219c91545baa32a150e4cb264215` |
| `tools/architecture/test_pp_g01a_document_inventory.py` | `7acb0a643109acc52e0cb882b2505330efeea22a` |
| `tools/architecture/test_pp_l09_entry_position_repair.py` | `dfa7abc0d7adc7d402c784373fbf8630facf7926` |
| `tools/architecture/test_pp_l09b_entry_navigation.py` | `0c06f04c3c4a2f5e14f8e6d67f476542331afcdd` |
| `tools/architecture/test_pp_m01c_draft_read_boundary.py` | `41c2098764bb2539919b896fa05fe350f7942373` |
| `tools/architecture/test_pp_m01d2c_positive_message_boundary.py` | `743abaac0f02baace1fda61efc53abe221fb9254` |
| `tools/architecture/test_pp_m01e2_recovered_detail_search.py` | `eecb31e10cc7bd72c67c2c5b5bb89d3f7287b76d` |
| `tools/architecture/test_pp_m01e_private_detail_message_search.py` | `d076c9aa0f32c98bdcaf5b29893d3c39f96f5364` |
| `tools/architecture/test_pp_m02_private_identity_reuse.py` | `74f9cf871de421f53f1b61d95d415ece2b3e6a94` |
| `tools/architecture/test_pp_r00_freeze.py` | `419b2fd7c96f795f621ffc0b5f1a0cd542b459ff` |
| `tools/architecture/test_pp_r05_integration_acceptance.py` | `cb2537f571b13e7114f0ba4ecc8aba79785c43d8` |
| `tools/architecture/test_pp_r06_diagnostics_migration.py` | `eb945df588a40c568290c9959a9c8b55c1580998` |
| `tools/architecture/test_pp_r06_greeting_evidence_migration.py` | `9f5a2a571c56c659c8f1d85dec31e954e3938437` |
| `tools/architecture/test_pp_r06_integration_acceptance.py` | `8768c67abd1410f5d3662e0eef55926830dfca20` |
| `tools/architecture/test_pp_r06_message_read_evidence_migration.py` | `aaf73cfb6191662f18ef0affa7dfc6cf8f0cb628` |
| `tools/architecture/test_pp_r06_page_evidence_migration.py` | `5e1d4ada8243c63ec2b173fbecb0a74e61b6ffef` |
| `tools/architecture/test_pp_r06_private_candidate_migration.py` | `abb5697511f320b1bd15b925787340bd7c3f360b` |
| `tools/architecture/test_pp_r07_greeting_visit_migration.py` | `558aeeffaff376ce76f32ab1ffbf6dd5da394a47` |
| `tools/architecture/test_pp_r07_integration_acceptance.py` | `5dca4966d3565a01e0b137c5ad396cf1acdab14c` |
| `tools/architecture/test_pp_r07_message_read_lifecycle_migration.py` | `08fbc2f41673ac2e7344fd149b9764e3affdee2f` |
| `tools/architecture/test_pp_r07_page_observation_migration.py` | `4104f0d01b78ad234681c0e9982a6c732dcd49bd` |
| `tools/architecture/test_pp_r07_paired_task_lifecycle_migration.py` | `58167220c7913406780b76f25ba7efa405c8053f` |
| `tools/architecture/test_pp_r07_private_visit_migration.py` | `a392e5f74c4b779130e2ac89c4f31d1cd57f960b` |
| `tools/architecture/test_pp_r07_recovery_lifecycle_migration.py` | `9f3957fd7c49806ba2176f7300c66b6efd65c768` |
| `tools/architecture/test_pp_r07_send_follow_up_lifecycle_migration.py` | `8f8a6a63dabe4c13a485481322dff6778da93479` |
| `tools/architecture/test_pp_r08_private_viewport_policy_migration.py` | `0d21ff2ddd057194e1f92951c5ab2dcdf373f652` |
| `tools/architecture/test_pp_r09a_repository_acceptance.py` | `44405dddaa6c4205fc58c6796b5fc05f264be1dd` |
| `tools/architecture/test_pp_r09b_followup_cleanup.py` | `381e7c0d8818e629037606add9c50b6d91551edf` |
| `tools/architecture/test_pp_r09b_legacy_cleanup.py` | `159b50349ef1cfd4f0950e1d2f13c2bb65655294` |
| `tools/architecture/test_pp_r09b_legacy_inventory.py` | `3e5c5d0e7f913113749e72133e101cb28091ccea` |
| `tools/architecture/test_pp_r09c_authority_acceptance.py` | `33bba22ec8750c58b7005ef2c86d18c09f8f8bfa` |
| `tools/architecture/test_pp_r09d_recovery_acceptance.py` | `5c075d99cf8655efa9c3baadc772b2fa643f1b07` |
| `tools/architecture/test_pp_r09f_apk_delivery.py` | `e7c287c1aae80d205e173894d032cdbeadb452a6` |
| `tools/architecture/test_pp_r10a_child_component_evidence.py` | `2175dd25ca5fadbe2d4e8720f0caf9f7b0d92acd` |
| `tools/architecture/test_pp_r10b_anomaly_node_evidence.py` | `728dc45d734c174071b9b637a836318eac64d9c9` |
| `tools/architecture/test_pp_r11_incident_screenshot_coverage.py` | `c82174e121e9a052b2865f8e00205ccc2e9128ff` |
| `tools/architecture/test_verify_boundaries.py` | `e65c56deba1fd08687db5a1a67b4d45d25dfe36d` |


## PP-DEV 架构测试体系重建第四阶段：独立运行结果采集修复（2026-12-01）

- reviewedHead: `6832f4c615e6611574a8aecf23953579bdf30806`；reviewedTree: `c21c893ef22ba832ff4f4b23a8ca633cf272e52f`；PP-DEV。失败 [CI 46787414538 / architecture job 143140860699](https://github.com/ttiaogou/FRDM/actions/runs/46787414538/job/143140860699)：原 discovery 342 PASS，硬检测 PASS；迁移 AST methods=171、fixtures=19、global_bindings=280、issues=0；引用扫描 tracked_text=711、non_text=2、retained_review=0。隔离工作树旧文件全部不存在，unittest 实际 Ran 171 tests in 99.516s / OK / returncode=0，独立硬检测 0。临时程序把通过统计为170，唯一缺失 ID 为 DocumentReferenceInventoryTest.test_repository_document_reference_inventory，其 G01A_SCAN/REF 等 stdout 插在 verbose 测试名称及 ok 之间；正则匹配遗漏造成末尾 AssertionError，构建/CodeQL 后续门禁正常阻断。业务门禁通过。该问题属于验证器结果采集，不属于生产或迁移测试失败。
- 仅修复临时独立验证结果采集：用相同 unittest discovery 和标准 TextTestRunner，通过 TextTestResult.addSuccess 实际成功回调获取 test.id()，JSON 单独写入临时目录而非解析混合日志；完整 stdout/stderr 仍输出供追溯。保留精确171个 ID、退出码、独立硬检测及所有既有 AST/引用断言；额外显式核验 testsRun=171、成功 ID 不重复、失败/错误/跳过/预期失败/意外成功均为0。未改任何测试方法、生产代码、旧文件、CI 原门禁或发布条件。
- 本地以独立合成 unittest 夹具验证修复机制：有输出的正常测试复现原正则少计（1/2），结构化回调正确记录2/2；跳过、断言失败、缺失用例三个负例均拒绝。该夹具不是仓库实际测试，完整验证以新 CI 为准。原始失败日志保留为证据；历史/现行文档引用仍待分类处理，旧文件未获最终退役资格，本次不提前切换。


## PP-DEV 架构测试体系重建第四阶段：覆盖对照与独立运行验证（2026-12-01）

- reviewedHead: `7b3c2aa4b667c159faac6753ccc308c4ddc1fd04`；reviewedTree: `8271df5e7b90dd3367cea3e62a58e4460518a6d1`；PP-DEV。冻结备份 `1c8674fecf14b68ba09c9783f2201a03e156477d`（tree f8864c7229e1695a07a2c18709a462fbc144ef62）复核通过。完整 Git Tree 对照证明原 55 个旧 test_*.py blob 全部不变；冻结后仅新增 9 个职责测试文件、修改现有检查点。前一完整 [CI 46785849697](https://github.com/ttiaogou/FRDM/actions/runs/46785849697/job/143135449130) 实际发现 342 个用例、342 PASS、0 failure/error/skip（177.867s），171 原 ID 与 171 新 ID 均与检查点映射一致；原架构硬检测、行为门禁、两 APK 构建和 CodeQL 全部通过；发布跳过。此为并存执行证据，不等同独立运行证明。
- 新 9 个文件已回读，未发现直接导入旧测试模块；现有 run_live_checks.py 为通用 discovery 入口；pp_r01_contracts.json 中 contracts / protected_gate_files 仍有历史路径，治理文档亦有旧链接。不能仅以无导入认定全部引用已解决。现行冻结清单及历史文档本轮不改。
- 为实际证明切换前的独立性，授权范围内在现有 android-build.yml 的 arch-guard 中加入一次性 PP-DEV 第四阶段取证步骤（不新增 workflow/job/常驻测试文件，不改变原 discovery、硬检测、业务门禁、APK 或签名条件）。在现有 checkout 上逐对比对 171 组 AST（含断言、参数、子测试、必要 fixture、递归全局 binding/helper；显式可逆重命名，R10B 仅等效路径键），扫描全 Git tracked UTF-8 文件对 55 个旧模块的引用并分类报告；非文本单列，历史文档、清单、保留文件引用须人工复核，不以纯文本命中自动删除。原 55 个文件作为完整候选退役清单输出。随后在临时 detached Git worktree 中仅从临时索引及目录移除这 55 个文件，核验 9 个新文件独立 discovery 的 171 个精确 PASS ID 及原硬检测，最后清理临时工作树；PP-DEV 实际提交仍保留全部旧文件、旧检测和历史备份。该临时步骤仅为本阶段证据收集，第五阶段获授权切换时移除，不作为第二套长期门禁。
- 本轮未发现已证实的迁移断言缺口；需以新 CI 的 MIGRATION_AST_ISSUE、MIGRATION_REF、MIGRATION_ISOLATED_RESULT、MIGRATION_ISOLATED_HARD_CHECK 与最终状态核验后再定结论，若发现迁移差异须修根因并重验，不放宽断言。A08 等原体系新增契约覆盖需求与迁移缺口分开登记；本轮未宣称全量安全或真机取证覆盖。
- 本提交只修改既有 workflow 和本检查点，不修改生产、行为测试、架构硬检测器、新旧测试源码及历史分支。第四阶段真实独立运行、完整引用报告及最终退役批准仍 PENDING；第五阶段不提前施工。首次临时取证结果以实际新 CI 为准。


## PP-DEV 架构测试体系重建第三阶段第六批：A10（2026-12-01）

- reviewedHead: `92035a56d8a1497ab3202455fe44c9ab713b6107`；reviewedTree: `704c7b9fd0ad4118e8824b4a3be93795547bce7f`；PP-DEV。历史备份仍为 `1c8674fecf14b68ba09c9783f2201a03e156477d`。上一提交 [Freedom CI 46784403630](https://github.com/ttiaogou/FRDM/actions/runs/46784403630) 实际发现 320 个用例、全部通过（197.149s），前 5 批 149 个新 ID 全部执行通过；架构硬检测、行为门禁、两 APK 构建通过；CodeQL 通过。
- 本批新增 `tools/architecture/test_engineering_delivery.py`（A10，22 个活动用例）：business_results 5、normalize_agent_parts 2、G01A 文档引用 2、R09B followup cleanup 1、R09B legacy inventory 2、R09F APK 交付 6、综合 verifier 4。保留原测试方法、setUp/setUpClass、check、make_root、原 G01A 全部扫描及分类 helper、R09B 词法扫描 helper、R09F violations 与构建/签名负向注入。相同 MODULES 元组复用；冲突标识符作可逆重命名：业务结果 violations → business_result_violations，交付 violations → apk_delivery_violations，两个 inventory → document_inventory/source_inventory。保留各自原函数语义与调用；不恢复历史逆向冻结，不修改现有门禁。G01A 与 R09B 的候选报告仍为 advisory，不将候选变成删除许可。R09F 签名与权限复合检查主归 A10、关联 A08。
- 6 批累计迁入 171/171，剩余 0 项。全量 171 条原执行 ID 与第一阶段冻结 CI 46771010905 的架构任务 143084441625 实际 PASS ID 集合精确一致；新 ID 一对一且无重叠。上一批 320 个实际 PASS ID 含全部原 171 及前 5 批新 149；最后 22 个新 ID 待本次 CI。预计过渡期 discovery 342 项（171+171），不是新增保护数量。新结构为 A01 10、A02 26、A03 26、A04 8、A05 42、A06 2、A07 16、A08 暂无独立文件、A09 19、A10 22，共 9 个实际活动测试文件。尚未切换、删除或停用旧测试。
- 第三阶段内容迁移完毕（本次 CI 待验），下一阶段为全量覆盖对照、依赖核验及缺口补齐。须逐项核对 171 组方法及必要 fixture/helper、常量、导入、生产检测调用；核查所有非活动历史模块的传递依赖、源码/文档引用及实际独立发现范围，核验新体系无需旧模块即可执行并保持原退化拦截；区分原有契约的迁移缺口与原体系自身的新增覆盖需求（含 A08）。第五阶段获授权后才统一退役已等效替代的旧文件并保持历史备份。生产源码、行为测试、CI、硬检测引擎、现行规范、历史备份均不改动。

| 原执行 ID | 新执行 ID |
| --- | --- |
| `test_business_results.BusinessResultsTest.test_passed_scenarios_not_file_contents_are_required` | `test_engineering_delivery.BusinessResultsTest.test_passed_scenarios_not_file_contents_are_required` |
| `test_business_results.BusinessResultsTest.test_missing_skipped_and_failed_scenarios_block` | `test_engineering_delivery.BusinessResultsTest.test_missing_skipped_and_failed_scenarios_block` |
| `test_business_results.BusinessResultsTest.test_missing_contract_and_reports_block` | `test_engineering_delivery.BusinessResultsTest.test_missing_contract_and_reports_block` |
| `test_business_results.BusinessResultsTest.test_fault_injection_each_golden_closure_blocks_delivery` | `test_engineering_delivery.BusinessResultsTest.test_fault_injection_each_golden_closure_blocks_delivery` |
| `test_business_results.BusinessResultsTest.test_fault_injection_cannot_alias_three_closures_to_one_test` | `test_engineering_delivery.BusinessResultsTest.test_fault_injection_cannot_alias_three_closures_to_one_test` |
| `test_normalize_agent_parts.NormalizeAgentPartsTest.test_normalizes_only_after_full_archive_match` | `test_engineering_delivery.NormalizeAgentPartsTest.test_normalizes_only_after_full_archive_match` |
| `test_normalize_agent_parts.NormalizeAgentPartsTest.test_refuses_corrupt_source_without_mutating_files` | `test_engineering_delivery.NormalizeAgentPartsTest.test_refuses_corrupt_source_without_mutating_files` |
| `test_pp_g01a_document_inventory.DocumentReferenceInventoryTest.test_repository_document_reference_inventory` | `test_engineering_delivery.DocumentReferenceInventoryTest.test_repository_document_reference_inventory` |
| `test_pp_g01a_document_inventory.DocumentReferenceInventoryTest.test_local_target_classification` | `test_engineering_delivery.DocumentReferenceInventoryTest.test_local_target_classification` |
| `test_pp_r09b_followup_cleanup.PpR09bFollowupCleanupTest.test_retired_symbols_and_live_overlay_entry` | `test_engineering_delivery.RetiredComponentEntryTest.test_retired_symbols_and_live_overlay_entry` |
| `test_pp_r09b_legacy_inventory.PpR09bLegacyInventoryTest.test_inventory_distinguishes_bodies_literals_and_references` | `test_engineering_delivery.SourceInventoryAdvisoryTest.test_inventory_distinguishes_bodies_literals_and_references` |
| `test_pp_r09b_legacy_inventory.PpR09bLegacyInventoryTest.test_whole_module_inventory_advisory` | `test_engineering_delivery.SourceInventoryAdvisoryTest.test_whole_module_inventory_advisory` |
| `test_pp_r09f_apk_delivery.PpR09fApkDeliveryTest.test_independent_runners_and_apk_signature_verification` | `test_engineering_delivery.ApkDeliveryTest.test_independent_runners_and_apk_signature_verification` |
| `test_pp_r09f_apk_delivery.PpR09fApkDeliveryTest.test_rejects_removed_signer_check_or_duplicate_ocr_delivery` | `test_engineering_delivery.ApkDeliveryTest.test_rejects_removed_signer_check_or_duplicate_ocr_delivery` |
| `test_pp_r09f_apk_delivery.PpR09fApkDeliveryTest.test_rejects_serial_build_or_upload_and_failure_masking` | `test_engineering_delivery.ApkDeliveryTest.test_rejects_serial_build_or_upload_and_failure_masking` |
| `test_pp_r09f_apk_delivery.PpR09fApkDeliveryTest.test_rejects_duplicate_assembly_or_comparison_build` | `test_engineering_delivery.ApkDeliveryTest.test_rejects_duplicate_assembly_or_comparison_build` |
| `test_pp_r09f_apk_delivery.PpR09fApkDeliveryTest.test_development_signing_does_not_replace_release_or_signature_permission` | `test_engineering_delivery.ApkDeliveryTest.test_development_signing_does_not_replace_release_or_signature_permission` |
| `test_pp_r09f_apk_delivery.PpR09fApkDeliveryTest.test_optional_development_signer_and_default_debug_apk` | `test_engineering_delivery.ApkDeliveryTest.test_optional_development_signer_and_default_debug_apk` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_large_classes_are_advisories_not_automatic_violations` | `test_engineering_delivery.EngineeringVerifierTest.test_large_classes_are_advisories_not_automatic_violations` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_current_agents_manifest_and_parts_pass_integrity_check` | `test_engineering_delivery.EngineeringVerifierTest.test_current_agents_manifest_and_parts_pass_integrity_check` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_agents_integrity_rejects_modified_or_missing_content` | `test_engineering_delivery.EngineeringVerifierTest.test_agents_integrity_rejects_modified_or_missing_content` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_agents_integrity_rejects_manifest_mismatch` | `test_engineering_delivery.EngineeringVerifierTest.test_agents_integrity_rejects_manifest_mismatch` |


## PP-DEV 架构测试体系重建第三阶段第五批：A09（2026-12-01）

- reviewedHead: `a9ceafd45e80bfa7a7e21dc6e0a416628de7597d`；reviewedTree: `b617c49c0087a412f4745173906c1d7fda747b8b`；PP-DEV。历史备份仍为 `1c8674fecf14b68ba09c9783f2201a03e156477d`。上一提交 [Freedom CI 46783048933](https://github.com/ttiaogou/FRDM/actions/runs/46783048933) 实际发现 301 个用例、全部通过（195.613s），前 4 批 130 个新 ID 全部执行通过；架构硬检测、行为门禁、两 APK 构建通过；CodeQL 在本轮初次核验时尚未完成。
- 本批新增 `tools/architecture/test_observability.py`（A09，19 个活动用例），D01B1/B2/B/D1/D2/D3/D4/F、D02/D02R、R10B/R11 共 12 个原活动模块。保留原测试方法、setUp、正反例、subTest、真实源码检查、原 D01D4 tracked_paths/scope/retired_violations/read 及完整扫描范围、正则和契约。复用相同 MANAGER 常量；冲突常量作可逆标识符重命名（归档管理器、退役 inspector/导出入口、R11 Path 常量），不修改断言。
- R10B 原活动用例仅迭代历史 EDITS 的路径键取现行源码，不读取逆向编辑值；以 ANOMALY_SOURCE_PATHS 保存原有 9 个键及顺序，独立与 BEFORE/AFTER 两字典键核对一致。该方法其余内容保留，仅作标识符替换；不复制无关历史逆向数据。D01D2 原 RETIRED 字典按原值保留；其它 historical_* 方法及专属依赖不迁入。新文件不导入旧测试模块。
- A09 包含故障截图集中触发、缺失状态、异步采集与 writer 隔离、封存和 AI 导出引用等既有静态保护；本批不是全场景真机故障取证验收，不宣称截图/节点树覆盖率 100%，不改生产观测逻辑及 B05 行为测试。D02 隐私、预算与来源复合用例主归 A09、关联 A08，不拆散或重复迁入。
- 累计迁入 149/171，余 22 项（A10）；本批 19 个新 ID 与前 4 批 130 个 ID 无重叠。过渡期原 171 项仍执行，预计 discovery 320 项（171+149），不是新增保护数量。未退役旧文件，生产源码、行为测试、CI、硬检测引擎与历史备份均不改动。新 CI、独立运行和退化对照待验。下一批 A10。

| 原执行 ID | 新执行 ID |
| --- | --- |
| `test_pp_d01b1_diagnostic_event_schema.PpD01B1DiagnosticEventSchemaTest.test_names_version_and_full_nullable_coverage` | `test_observability.DiagnosticEventSchemaTest.test_names_version_and_full_nullable_coverage` |
| `test_pp_d01b2_typed_ingress_migration.PpD01B2TypedIngressMigrationTest.test_one_typed_conversion_path_and_original_dedup_severity_contract` | `test_observability.TypedDiagnosticIngressTest.test_one_typed_conversion_path_and_original_dedup_severity_contract` |
| `test_pp_d01b_node_zip_retirement.D01bNodeZipRetirementTest.test_retired_zip_has_no_production_reference` | `test_observability.RetiredNodeZipEntryTest.test_retired_zip_has_no_production_reference` |
| `test_pp_d01d1_batch_packager_retirement.D01d1BatchPackagerRetirementTest.test_no_retired_packager_reference_in_any_module` | `test_observability.RetiredBatchPackagerTest.test_no_retired_packager_reference_in_any_module` |
| `test_pp_d01d2_legacy_inspector_retirement.D01d2LegacyInspectorRetirementTest.test_retired_files_and_production_references_absent` | `test_observability.RetiredNodeInspectorTest.test_retired_files_and_production_references_absent` |
| `test_pp_d01d3_legacy_node_cache_retirement.D01d3LegacyNodeCacheRetirementTest.test_retired_broadcasts_callbacks_and_cache_absent_from_production` | `test_observability.NodeCaptureOwnershipTest.test_retired_broadcasts_callbacks_and_cache_absent_from_production` |
| `test_pp_d01d3_legacy_node_cache_retirement.D01d3LegacyNodeCacheRetirementTest.test_live_capture_monitor_and_archive_remain_separate` | `test_observability.NodeCaptureOwnershipTest.test_live_capture_monitor_and_archive_remain_separate` |
| `test_pp_d01d4_node_export_reference_regression.D01d4NodeExportReferenceRegressionTest.test_tracked_runtime_build_and_test_import_references` | `test_observability.NodeExportReferenceTest.test_tracked_runtime_build_and_test_import_references` |
| `test_pp_d01d4_node_export_reference_regression.D01d4NodeExportReferenceRegressionTest.test_reference_gate_detects_wire_literals_config_and_test_imports` | `test_observability.NodeExportReferenceTest.test_reference_gate_detects_wire_literals_config_and_test_imports` |
| `test_pp_d01d4_node_export_reference_regression.D01d4NodeExportReferenceRegressionTest.test_current_verified_export_transaction` | `test_observability.NodeExportReferenceTest.test_current_verified_export_transaction` |
| `test_pp_d01d4_node_export_reference_regression.D01d4NodeExportReferenceRegressionTest.test_retained_node_paths_have_distinct_owners_and_lifecycle` | `test_observability.NodeExportReferenceTest.test_retained_node_paths_have_distinct_owners_and_lifecycle` |
| `test_pp_d01f_single_export_entry.D01fSingleExportEntryTest.test_one_top_level_export_action_and_no_legacy_runtime_reference` | `test_observability.UnifiedExportEntryTest.test_one_top_level_export_action_and_no_legacy_runtime_reference` |
| `test_pp_d01f_single_export_entry.D01fSingleExportEntryTest.test_comprehensive_scope_and_confirmed_seal_preserved` | `test_observability.UnifiedExportEntryTest.test_comprehensive_scope_and_confirmed_seal_preserved` |
| `test_pp_d02_incident_evidence_migration.PpD02IncidentEvidenceMigrationTest.test_diagnostic_only_budgets_privacy_provenance_and_ai_manifest` | `test_observability.IncidentEvidenceContractTest.test_diagnostic_only_budgets_privacy_provenance_and_ai_manifest` |
| `test_pp_d02r_full_contract_migration.PpD02RFullContractMigrationTest.test_diagnostic_only_and_real_producer_linkage` | `test_observability.ObservabilityProducerLinkageTest.test_diagnostic_only_and_real_producer_linkage` |
| `test_pp_r10b_anomaly_node_evidence.R10bAnomalyNodeEvidenceTest.test_live_read_only_shared_path_and_sealed_evidence` | `test_observability.AnomalyNodeEvidenceTest.test_live_read_only_shared_path_and_sealed_evidence` |
| `test_pp_r11_incident_screenshot_coverage.PpR11IncidentScreenshotCoverageTest.test_incident_creation_has_one_central_screenshot_attempt` | `test_observability.IncidentScreenshotCoverageTest.test_incident_creation_has_one_central_screenshot_attempt` |
| `test_pp_r11_incident_screenshot_coverage.PpR11IncidentScreenshotCoverageTest.test_android_capture_is_registered_once_at_composition_root` | `test_observability.IncidentScreenshotCoverageTest.test_android_capture_is_registered_once_at_composition_root` |
| `test_pp_r11_incident_screenshot_coverage.PpR11IncidentScreenshotCoverageTest.test_ai_export_references_canonical_incident_screenshot` | `test_observability.IncidentScreenshotCoverageTest.test_ai_export_references_canonical_incident_screenshot` |


## PP-DEV 架构测试体系重建第三阶段第四批：A07/A08（2026-12-01）

- reviewedHead: `ad5502e376fc5f9022922ca7fd952c39fc1831ec`；reviewedTree: `8f516d1505c31e098c2120baf8a6c51e9beb7652`；PP-DEV。历史备份仍为 `1c8674fecf14b68ba09c9783f2201a03e156477d`。上一提交 [Freedom CI 46781704728](https://github.com/ttiaogou/FRDM/actions/runs/46781704728) 实际发现 285 个用例、全部通过（224.755s），前 3 批 114 个新 ID 全部执行通过；架构硬检测、行为门禁、两 APK 构建通过；CodeQL 在本次核验时尚未完成。未把未完成的检查标记通过。
- 本批新增 `tools/architecture/test_ai_boundaries.py`（A07，16 个活动用例），四个 AI gateway/policy/registry 模块各 3 个，M01C 草稿读取边界 2 个，M01D2C 消息分类及已确认行消费边界 2 个。原方法名称、setUpClass、正反例、subTest、真实源码检查与辅助函数完整保留；原 APP 常量值一致并共用。为消除同一文件的全局命名冲突，M01C AI → DRAFT_AI_ROOT，M01D2C POLICY → ROW_CANDIDATE_POLICY，仅可逆标识符重命名，不修改字符串、预期或断言。保持三个原正则清理 helper 与各自调用，不强行归并语义。新文件不导入旧测试模块。
- A08：核对上一批实际执行 ID 去除 114 条已迁映射后的 57 条剩余原用例，未识别出适合独立迁入 A08 的未归属用例。OCR host/plugin 依赖隔离已在 A01（既有硬检测器仍检验 AIDL 契约及插件模块边界），B06/B07 原持久化及 OCR 行为测试不动；R09F 开发/发布签名与签名权限复合检查主归 A10，D02 证据预算、隐私与来源复合检查主归 A09，M01D2C 已确认行持久化约束主归 A07，均关联 A08、不拆散或重复迁入。保留 A08 管理分类，不建立空壳 test_data_security.py。此结论仅限迁移原 171 项，不代表 §12 数据与通信安全全部覆盖；网络传输/证书验证、密钥存储、敏感数据与 IPC 等实际覆盖缺口须在第四阶段逐契约审计，未核验项不得宣称已保护。
- 累计迁入 130/171，余 41 项（A09 19、A10 22，待实际逐方法核对）；本批 16 个新 ID 与前 3 批 114 个 ID 无重叠。过渡期原 171 项仍执行，预计 discovery 301 项（171+130），不是新增保护数量。未退役旧文件，生产源码、行为测试、CI、硬检测引擎与历史备份均不改动。新 CI 和后续退化对照待验。下一批 A09。

| 原执行 ID | 新执行 ID |
| --- | --- |
| `test_ai_decision_gateway_wiring.AiDecisionGatewayWiringTest.test_draft_coordinator_depends_on_gateway_not_engine_or_transport` | `test_ai_boundaries.AiDecisionGatewayWiringTest.test_draft_coordinator_depends_on_gateway_not_engine_or_transport` |
| `test_ai_decision_gateway_wiring.AiDecisionGatewayWiringTest.test_application_uses_one_gateway_factory_and_distinct_business_identities` | `test_ai_boundaries.AiDecisionGatewayWiringTest.test_application_uses_one_gateway_factory_and_distinct_business_identities` |
| `test_ai_decision_gateway_wiring.AiDecisionGatewayWiringTest.test_gateway_does_not_gain_ui_or_second_provider_implementation` | `test_ai_boundaries.AiDecisionGatewayWiringTest.test_gateway_does_not_gain_ui_or_second_provider_implementation` |
| `test_ai_decision_policy_contracts.AiDecisionPolicyContractsBoundaryTest.test_contracts_remain_in_business_and_never_depend_on_platform_adapters` | `test_ai_boundaries.AiDecisionPolicyContractsBoundaryTest.test_contracts_remain_in_business_and_never_depend_on_platform_adapters` |
| `test_ai_decision_policy_contracts.AiDecisionPolicyContractsBoundaryTest.test_gateway_reuses_existing_model_outcome_without_second_transport` | `test_ai_boundaries.AiDecisionPolicyContractsBoundaryTest.test_gateway_reuses_existing_model_outcome_without_second_transport` |
| `test_ai_decision_policy_contracts.AiDecisionPolicyContractsBoundaryTest.test_policy_is_declarative_and_registry_returns_nullable_unknown` | `test_ai_boundaries.AiDecisionPolicyContractsBoundaryTest.test_policy_is_declarative_and_registry_returns_nullable_unknown` |
| `test_ai_reply_business_policies.AiReplyBusinessPoliciesBoundaryTest.test_separate_policies_declare_distinct_history_scope_but_same_model_contract` | `test_ai_boundaries.AiReplyBusinessPoliciesBoundaryTest.test_separate_policies_declare_distinct_history_scope_but_same_model_contract` |
| `test_ai_reply_business_policies.AiReplyBusinessPoliciesBoundaryTest.test_composition_uses_strategies_for_private_identity_and_draft_history` | `test_ai_boundaries.AiReplyBusinessPoliciesBoundaryTest.test_composition_uses_strategies_for_private_identity_and_draft_history` |
| `test_ai_reply_business_policies.AiReplyBusinessPoliciesBoundaryTest.test_policies_cannot_take_over_page_read_ocr_gestures_or_send` | `test_ai_boundaries.AiReplyBusinessPoliciesBoundaryTest.test_policies_cannot_take_over_page_read_ocr_gestures_or_send` |
| `test_ai_reply_policy_registry_wiring.AiReplyPolicyRegistryWiringTest.test_registry_is_closed_to_unknown_task_ids` | `test_ai_boundaries.AiReplyPolicyRegistryWiringTest.test_registry_is_closed_to_unknown_task_ids` |
| `test_ai_reply_policy_registry_wiring.AiReplyPolicyRegistryWiringTest.test_root_shares_one_registry_with_both_callbacks_and_model_path` | `test_ai_boundaries.AiReplyPolicyRegistryWiringTest.test_root_shares_one_registry_with_both_callbacks_and_model_path` |
| `test_ai_reply_policy_registry_wiring.AiReplyPolicyRegistryWiringTest.test_draft_requests_are_admitted_by_registry_and_retry_keeps_source_policy` | `test_ai_boundaries.AiReplyPolicyRegistryWiringTest.test_draft_requests_are_admitted_by_registry_and_retry_keeps_source_policy` |
| `test_pp_m01c_draft_read_boundary.M01CDraftReadBoundaryTest.test_draft_consumes_effective_sequence_not_platform_classification` | `test_ai_boundaries.DraftReadBoundaryTest.test_draft_consumes_effective_sequence_not_platform_classification` |
| `test_pp_m01c_draft_read_boundary.M01CDraftReadBoundaryTest.test_recovery_proof_is_not_send_or_return_authority` | `test_ai_boundaries.DraftReadBoundaryTest.test_recovery_proof_is_not_send_or_return_authority` |
| `test_pp_m01d2c_positive_message_boundary.M01D2CPositiveMessageBoundaryTest.test_retired_classification_cannot_return_to_tracked_kotlin` | `test_ai_boundaries.PositiveMessageBoundaryTest.test_retired_classification_cannot_return_to_tracked_kotlin` |
| `test_pp_m01d2c_positive_message_boundary.M01D2CPositiveMessageBoundaryTest.test_history_and_dedup_use_existing_confirmed_row_contract` | `test_ai_boundaries.PositiveMessageBoundaryTest.test_history_and_dedup_use_existing_confirmed_row_contract` |


## PP-DEV 架构测试体系重建第三阶段第三批：A05/A06（2026-12-01）

- reviewedHead: `1f50d495754ca1b4245e408d94ce4cef9bfc4646`；reviewedTree: `a1ae7e8993acf00b97af354c9f788f5c0a6664ba`；PP-DEV。历史备份仍为 `1c8674fecf14b68ba09c9783f2201a03e156477d`。上一提交 [Freedom CI 46780328816](https://github.com/ttiaogou/FRDM/actions/runs/46780328816) 实际发现 241 个用例、全部通过（179.994s），前两批 70 个新 ID 全部执行通过；架构硬检测、行为门禁、两 APK 构建及 CodeQL 通过；发布跳过。
- 本批新增 `tools/architecture/test_lifecycle_recovery.py`（A05，42 个活动用例）和 `tools/architecture/test_gesture_safety.py`（A06，2 个活动用例）。A05 迁入 M01E2 1、R09D 3、综合 verifier 38（自动恢复、配对任务、L07/L09/L10、P3/P5/P6/P7、终态及重试缓存、checkpoint、统一恢复状态机）；A06 迁入 gesture_behavior_results 2，连同 write_reports 原夹具完整迁移。综合 verifier 中涉及平台旁路、模块依赖、手势授权、OCR 及终态的复合用例主归 A05，关联其它职责但不拆散、不重复迁入。既已归 A03 的 UI 平台写入检查及 A01 的手势模块依赖检查不再复制到 A06；独立 verify_boundaries.py 中手势唯一通道等现行硬检测仍保持原样，A06 两项结果验证器自测不能冒充独立手势通道完整覆盖。
- 原方法名称、方法体、setUpClass、write_reports、正反例、subTest、真实 guard 调用保留；R09D REQUIRED 及 violations 原样迁入，M01E2 仅迁入活动用例需要的 RUNTIME、READ_OWNER 常量。仅调整测试类名、公共导入及常量组织；历史 SHA、inverse 数据及 historical_* 方法不迁入，新文件不导入旧测试模块。旧文件、旧历史证据、生产源码、规范、行为测试、CI 及硬检测引擎均不修改。
- 累计迁入 114/171，余 57 项；本批 44 个新 ID 与前两批 70 个 ID 无重叠。过渡期原 171 项仍执行，预计 discovery 285 项（171+114），不是新增保护数量。未退役旧文件，实际运行及退化对照待新 CI 和后续验收。第四批再迁移 A07/A08；A08 需根据剩余真实用例判断是否建立独立文件，不以空壳填充职责。

| 原执行 ID | 新执行 ID |
| --- | --- |
| `test_pp_m01e2_recovered_detail_search.M01E2RecoveredDetailSearchTest.test_recovery_search_precedes_identity_and_is_not_business_admission` | `test_lifecycle_recovery.RecoveredDetailSearchTest.test_recovery_search_precedes_identity_and_is_not_business_admission` |
| `test_pp_r09d_recovery_acceptance.PpR09dRecoveryAcceptanceTest.test_recovery_checkpoint_and_async_admission_edges` | `test_lifecycle_recovery.RecoveryAdmissionTest.test_recovery_checkpoint_and_async_admission_edges` |
| `test_pp_r09d_recovery_acceptance.PpR09dRecoveryAcceptanceTest.test_missing_recovery_or_callback_gate_is_detected` | `test_lifecycle_recovery.RecoveryAdmissionTest.test_missing_recovery_or_callback_gate_is_detected` |
| `test_pp_r09d_recovery_acceptance.PpR09dRecoveryAcceptanceTest.test_greeting_notification_interruption_preserves_unsubmitted_draft` | `test_lifecycle_recovery.RecoveryAdmissionTest.test_greeting_notification_interruption_preserves_unsubmitted_draft` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_automatic_recovery_hard_guards_accept_current_production_graph` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_automatic_recovery_hard_guards_accept_current_production_graph` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_paired_ai_task_boundary_accepts_current_production_graph` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_paired_ai_task_boundary_accepts_current_production_graph` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_paired_ai_task_boundary_rejects_completion_gates_and_missing_checkpoint` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_paired_ai_task_boundary_rejects_completion_gates_and_missing_checkpoint` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_l07_guard_rejects_child_and_recovery_lifecycle_bypasses` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_l07_guard_rejects_child_and_recovery_lifecycle_bypasses` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_l09_guard_rejects_position_lifecycle_and_search_gate_bypasses` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_l09_guard_rejects_position_lifecycle_and_search_gate_bypasses` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_l10_ocr_recovery_guard_accepts_current_graph` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_l10_ocr_recovery_guard_accepts_current_graph` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_l10_ocr_recovery_guard_rejects_unsafe_bypasses` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_l10_ocr_recovery_guard_rejects_unsafe_bypasses` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_automatic_recovery_hard_guards_reject_old_handoff_interfaces_and_files` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_automatic_recovery_hard_guards_reject_old_handoff_interfaces_and_files` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_automatic_recovery_hard_guards_reject_regressed_backoff_and_terminal_retry` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_automatic_recovery_hard_guards_reject_regressed_backoff_and_terminal_retry` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_automatic_recovery_hard_guards_require_two_fresh_snapshots_and_completion` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_automatic_recovery_hard_guards_require_two_fresh_snapshots_and_completion` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_automatic_recovery_hard_guards_require_all_three_checkpoint_routes` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_automatic_recovery_hard_guards_require_all_three_checkpoint_routes` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_automatic_recovery_hard_guards_require_checkpoint_repositories_and_identity` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_automatic_recovery_hard_guards_require_checkpoint_repositories_and_identity` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_automatic_recovery_hard_guards_require_both_ai_resume_proofs` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_automatic_recovery_hard_guards_require_both_ai_resume_proofs` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_final_boundaries_reject_platform_and_terminal_unknown_bypasses` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_final_boundaries_reject_platform_and_terminal_unknown_bypasses` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_final_boundaries_reject_retryable_permanent_cache_write` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_final_boundaries_reject_retryable_permanent_cache_write` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p3_shared_task_lifecycle_accepts_current_production_graph` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_p3_shared_task_lifecycle_accepts_current_production_graph` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p3_rejects_missing_generation_to_task_slot_revoke` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_p3_rejects_missing_generation_to_task_slot_revoke` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p3_rejects_unshared_root_task_coordinator` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_p3_rejects_unshared_root_task_coordinator` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p3_rejects_stale_active_task_visibility_and_extra_execution_owner` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_p3_rejects_stale_active_task_visibility_and_extra_execution_owner` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p3_rejects_business_owned_generation_advance` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_p3_rejects_business_owned_generation_advance` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p5_recovery_adapter_registry_accepts_all_existing_business_routes` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_p5_recovery_adapter_registry_accepts_all_existing_business_routes` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p5_rejects_business_raw_route_registration_or_local_fallback` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_p5_rejects_business_raw_route_registration_or_local_fallback` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p5_rejects_browse_bypassing_mode_scoped_recovery_matching` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_p5_rejects_browse_bypassing_mode_scoped_recovery_matching` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p5_rejects_missing_secondary_task_ownership_and_new_registry` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_p5_rejects_missing_secondary_task_ownership_and_new_registry` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p5_rejects_unsafe_unscoped_match_or_loss_of_typed_checkpoint_adapter` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_p5_rejects_unsafe_unscoped_match_or_loss_of_typed_checkpoint_adapter` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p6_unified_recovery_manager_accepts_production_wiring` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_p6_unified_recovery_manager_accepts_production_wiring` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p6_rejects_missing_process_manager_injection_and_extra_manager_owner` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_p6_rejects_missing_process_manager_injection_and_extra_manager_owner` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p6_rejects_unchecked_old_generation_and_missing_verified_completion` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_p6_rejects_unchecked_old_generation_and_missing_verified_completion` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p6_rejects_unknown_retryable_pause_without_shared_checkpoint_entry` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_p6_rejects_unknown_retryable_pause_without_shared_checkpoint_entry` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p7_legacy_bypass_guards_accept_migrated_production_graph` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_p7_legacy_bypass_guards_accept_migrated_production_graph` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p7_rejects_old_business_callbacks_and_nullable_event_fallback` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_p7_rejects_old_business_callbacks_and_nullable_event_fallback` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p7_rejects_double_recovery_route_registration_and_raw_eviction` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_p7_rejects_double_recovery_route_registration_and_raw_eviction` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p7_rejects_unidentified_recovery_dispatch_and_fingerprint_bypass` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_p7_rejects_unidentified_recovery_dispatch_and_fingerprint_bypass` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p7_browse_checkpoint_state_must_surface_the_active_verification_lane` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_p7_browse_checkpoint_state_must_surface_the_active_verification_lane` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p7_rejects_reused_browse_verifier_lane_and_duplicate_send_identity` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_p7_rejects_reused_browse_verifier_lane_and_duplicate_send_identity` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_checkpoint_restore_requires_read_only_verification_gate` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_checkpoint_restore_requires_read_only_verification_gate` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_unified_recovery_state_machine_rejects_business_page_dependencies` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_unified_recovery_state_machine_rejects_business_page_dependencies` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_adapter_cannot_instantiate_or_force_resume_recovery_machine` | `test_lifecycle_recovery.LifecycleRecoveryVerifierTest.test_adapter_cannot_instantiate_or_force_resume_recovery_machine` |
| `test_gesture_behavior_results.GestureBehaviorResultsTest.test_missing_reports_and_missing_cases_are_blocked` | `test_gesture_safety.GestureSafetyResultsTest.test_missing_reports_and_missing_cases_are_blocked` |
| `test_gesture_behavior_results.GestureBehaviorResultsTest.test_all_required_cases_must_pass_and_must_not_be_skipped` | `test_gesture_safety.GestureSafetyResultsTest.test_all_required_cases_must_pass_and_must_not_be_skipped` |


## PP-DEV 架构测试体系重建第三阶段第二批：A03/A04（2026-12-01）

- reviewedHead: `90a8a61db8ffdb2150dc0c63f2d5b242adfe8cf1`；reviewedTree: `f9ebd7a30ad9048e2209b94291642249cb5159b3`；PP-DEV。历史备份仍为 `1c8674fecf14b68ba09c9783f2201a03e156477d`。上一提交 [Freedom CI 46778906304](https://github.com/ttiaogou/FRDM/actions/runs/46778906304) 实际发现 207 个用例、全部通过（161.177s），A01/A02 的 36 个新 ID 全部执行通过；架构硬检测、行为门禁、两 APK 构建及 CodeQL 通过；发布跳过。
- 本批新增 `tools/architecture/test_entry_authorization.py`（A03，26 个活动用例）和 `tools/architecture/test_page_observation.py`（A04，8 个活动用例）。A03 迁入 M04 1、L09B 3、M02 1、R09C 3、R10A 1、综合 verifier 17；A04 迁入 L09 1、R09B legacy cleanup 2、综合 verifier P2 5。招呼窗口同步先于 UI 所有权的复合断言主归 A03、关联 A04；L09B quota/receipt/handoff 复合用例主归 A03、关联 A05；原断言不拆散、不重复迁入。
- 原方法名称、方法体、setUpClass、正反例、subTest、真实 guard 调用保留；原 R09C COUNTS/REQUIRED 及 authority_violations 函数原样迁入，按原值复用相同 ADAPTER 常量。仅调整测试类名、公共导入与常量组织；历史 SHA、inverse 数据及 historical_* 方法不迁入，新文件不导入旧测试模块。旧文件、旧历史证据、生产源码、规范、行为测试、CI 及硬检测引擎均不修改。
- 累计迁入 70/171，余 101 项；本批 34 个新 ID 与第一批 36 个 ID 无重叠。过渡期原 171 项仍执行，预计 discovery 241 项（171+70）；不等同新增保护。尚未退役旧文件，实际运行及退化对照待新 CI 和后续验收。第三批再迁移 A05/A06。

| 原执行 ID | 新执行 ID |
| --- | --- |
| `test_m04_media_click_freeze.M04MediaClickFreezeTest.test_retired_manual_media_entry_is_absent` | `test_entry_authorization.RetiredMediaEntryTest.test_retired_manual_media_entry_is_absent` |
| `test_pp_l09b_entry_navigation.L09BEntryClickTest.test_l10b_card_resume_keeps_original_navigation_and_write_gates` | `test_entry_authorization.GreetingsEntryNavigationTest.test_l10b_card_resume_keeps_original_navigation_and_write_gates` |
| `test_pp_l09b_entry_navigation.L09BEntryClickTest.test_l10c_quota_receipt_and_handoff_preserve_original_authorities` | `test_entry_authorization.GreetingsEntryNavigationTest.test_l10c_quota_receipt_and_handoff_preserve_original_authorities` |
| `test_pp_l09b_entry_navigation.L09BEntryClickTest.test_live_entry_write_checks_and_terminal_recovery` | `test_entry_authorization.GreetingsEntryNavigationTest.test_live_entry_write_checks_and_terminal_recovery` |
| `test_pp_m02_private_identity_reuse.M02PrivateIdentityReuseBoundaryTest.test_reuse_is_not_new_identity_or_capture_authority` | `test_entry_authorization.IdentityReuseAuthorityTest.test_reuse_is_not_new_identity_or_capture_authority` |
| `test_pp_r09c_authority_acceptance.PpR09cAuthorityAcceptanceTest.test_repository_has_only_reviewed_authority_paths` | `test_entry_authorization.UnifiedAuthorityPathsTest.test_repository_has_only_reviewed_authority_paths` |
| `test_pp_r09c_authority_acceptance.PpR09cAuthorityAcceptanceTest.test_extra_dispatch_and_capability_paths_are_rejected` | `test_entry_authorization.UnifiedAuthorityPathsTest.test_extra_dispatch_and_capability_paths_are_rejected` |
| `test_pp_r09c_authority_acceptance.PpR09cAuthorityAcceptanceTest.test_removed_route_guard_and_unbarriered_publication_rejected` | `test_entry_authorization.UnifiedAuthorityPathsTest.test_removed_route_guard_and_unbarriered_publication_rejected` |
| `test_pp_r10a_child_component_evidence.R10aChildComponentEvidenceTest.test_live_child_proof_and_unchanged_final_authority` | `test_entry_authorization.ChildOperationAuthorityTest.test_live_child_proof_and_unchanged_final_authority` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_greetings_window_sync_must_precede_ui_ownership_even_if_later_fallback_remains` | `test_entry_authorization.EntryAuthorizationVerifierTest.test_greetings_window_sync_must_precede_ui_ownership_even_if_later_fallback_remains` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p1_business_entry_accepts_current_production_wiring` | `test_entry_authorization.EntryAuthorizationVerifierTest.test_p1_business_entry_accepts_current_production_wiring` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p1_business_entry_rejects_service_window_bypass` | `test_entry_authorization.EntryAuthorizationVerifierTest.test_p1_business_entry_rejects_service_window_bypass` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p1_business_entry_rejects_direct_pipeline_binding` | `test_entry_authorization.EntryAuthorizationVerifierTest.test_p1_business_entry_rejects_direct_pipeline_binding` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p1_business_entry_rejects_missing_gateway_wiring` | `test_entry_authorization.EntryAuthorizationVerifierTest.test_p1_business_entry_rejects_missing_gateway_wiring` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p4_authorization_accepts_current_production_outlets` | `test_entry_authorization.EntryAuthorizationVerifierTest.test_p4_authorization_accepts_current_production_outlets` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p4_rejects_broad_any_task_gateway_checks` | `test_entry_authorization.EntryAuthorizationVerifierTest.test_p4_rejects_broad_any_task_gateway_checks` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p4_rejects_unprotected_composer_semantic_write` | `test_entry_authorization.EntryAuthorizationVerifierTest.test_p4_rejects_unprotected_composer_semantic_write` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p4_rejects_ungated_global_action_and_browse_input` | `test_entry_authorization.EntryAuthorizationVerifierTest.test_p4_rejects_ungated_global_action_and_browse_input` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p4_rejects_unapproved_platform_node_action_owner` | `test_entry_authorization.EntryAuthorizationVerifierTest.test_p4_rejects_unapproved_platform_node_action_owner` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p4_rejects_bypassed_shared_authorization_in_composition_root` | `test_entry_authorization.EntryAuthorizationVerifierTest.test_p4_rejects_bypassed_shared_authorization_in_composition_root` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_ui_platform_write_guard_accepts_current_audited_outlets` | `test_entry_authorization.EntryAuthorizationVerifierTest.test_ui_platform_write_guard_accepts_current_audited_outlets` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_ui_platform_write_guard_rejects_renamed_and_null_safe_receivers` | `test_entry_authorization.EntryAuthorizationVerifierTest.test_ui_platform_write_guard_rejects_renamed_and_null_safe_receivers` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_ui_platform_write_guard_rejects_new_calls_inside_approved_owners` | `test_entry_authorization.EntryAuthorizationVerifierTest.test_ui_platform_write_guard_rejects_new_calls_inside_approved_owners` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_ui_platform_write_guard_rejects_expression_and_callable_reference_bypasses` | `test_entry_authorization.EntryAuthorizationVerifierTest.test_ui_platform_write_guard_rejects_expression_and_callable_reference_bypasses` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_ui_platform_write_guard_accepts_gateway_forwarding_and_ignores_non_code` | `test_entry_authorization.EntryAuthorizationVerifierTest.test_ui_platform_write_guard_accepts_gateway_forwarding_and_ignores_non_code` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_unified_accessibility_entry_requires_single_forwarding_callback` | `test_entry_authorization.EntryAuthorizationVerifierTest.test_unified_accessibility_entry_requires_single_forwarding_callback` |
| `test_pp_l09_entry_position_repair.EntryPositionRepairTest.test_directional_hint_is_not_current_visibility_or_tap_authority` | `test_page_observation.EntryPositionEvidenceTest.test_directional_hint_is_not_current_visibility_or_tap_authority` |
| `test_pp_r09b_legacy_cleanup.PpR09bLegacyCleanupTest.test_no_retired_symbol_in_production_tests_or_resource_references` | `test_page_observation.RegionRefreshObservationTest.test_no_retired_symbol_in_production_tests_or_resource_references` |
| `test_pp_r09b_legacy_cleanup.PpR09bLegacyCleanupTest.test_live_region_refresh_channel_guards` | `test_page_observation.RegionRefreshObservationTest.test_live_region_refresh_channel_guards` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p2_observation_ownership_accepts_injected_production_paths` | `test_page_observation.PageObservationVerifierTest.test_p2_observation_ownership_accepts_injected_production_paths` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p2_observation_guard_rejects_local_fallback_construction` | `test_page_observation.PageObservationVerifierTest.test_p2_observation_guard_rejects_local_fallback_construction` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p2_observation_guard_rejects_direct_greetings_task_start` | `test_page_observation.PageObservationVerifierTest.test_p2_observation_guard_rejects_direct_greetings_task_start` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p2_observation_guard_rejects_legacy_timers_and_missing_runtime_wiring` | `test_page_observation.PageObservationVerifierTest.test_p2_observation_guard_rejects_legacy_timers_and_missing_runtime_wiring` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p2_observation_guard_rejects_disabled_mode_isolation` | `test_page_observation.PageObservationVerifierTest.test_p2_observation_guard_rejects_disabled_mode_isolation` |


## PP-DEV 架构测试体系重建第三阶段第一批：A01/A02（2026-12-01）

- reviewedHead: `1540a201865581a47383d239d6428b65c3b78078`；reviewedTree: `e755c7d5386da9f0e6286504c86bdd8254fe6af4`；PP-DEV。历史备份仍为 `1c8674fecf14b68ba09c9783f2201a03e156477d`。上一提交 [Freedom CI 46777586989](https://github.com/ttiaogou/FRDM/actions/runs/46777586989) 的架构组 171 用例与硬检测通过，行为门禁、两 APK 构建、CodeQL 通过；发布跳过。
- 本批新增 `tools/architecture/test_module_boundaries.py`（A01，10 个活动用例）和 `tools/architecture/test_responsibility_ownership.py`（A02，26 个活动用例）；保留原测试方法名称、原 setUpClass、正反例、subTest、断言和真实检测器调用。R09A 的扫描/依赖 3 用例归 A01，owner/edge 2 用例归 A02；综合 verifier 7 个 A01、17 个 A02；R05/R06/R07 活动用例 2/2/3 归 A02。OCR host/plugin 依赖用例主归 A01、关联 A08，不在 A08 重复迁入；复合所有权/生命周期断言不拆散；恢复状态机依赖及终态复合用例留后续批次。
- 同一目标模块内消除 helper/常量冲突，仅作可逆标识符重命名：R05 integration_violations → platform_ownership_violations；R06 integration_violations → evidence_ownership_violations、OWNERS → EVIDENCE_OWNERS；R07 RUNTIME → STATE_RUNTIME、WIRING → STATE_WIRING；R09A OWNERS → DOMAIN_OWNERS。原方法体及 helper 源码按逆映射核验；历史 historical_* 方法及其专属逆迁移导入不迁入，新文件不导入旧 test_* 模块。旧文件、旧历史证据、生产源码、规范、行为测试、CI 及硬检测引擎均不修改。
- 过渡期旧 171 用例继续执行，预计当前统一 discovery 为 207 用例（171+36），不是新增 36 项保护；累计已迁入 36/171，余 135 项待迁移。未退役任何旧文件。新提交实际发现、执行、回归及退化对照待 CI/后续验收，不将静态核验等同于通过。
- 下表记录一对一迁移 ID（源文件以冻结基线为准；目标以本次实际提交为准），各方法保持原名；第三阶段第二批再处理 A03/A04。

| 原执行 ID | 新执行 ID |
| --- | --- |
| `test_pp_r09a_repository_acceptance.PpR09ARepositoryAcceptanceTest.test_all_physical_main_sources_are_in_existing_scan_and_module_selection` | `test_module_boundaries.ModuleCoverageTest.test_all_physical_main_sources_are_in_existing_scan_and_module_selection` |
| `test_pp_r09a_repository_acceptance.PpR09ARepositoryAcceptanceTest.test_excluded_placeholder_cannot_hide_production_code` | `test_module_boundaries.ModuleCoverageTest.test_excluded_placeholder_cannot_hide_production_code` |
| `test_pp_r09a_repository_acceptance.PpR09ARepositoryAcceptanceTest.test_actual_project_dependency_graph_is_acyclic_and_matches_existing_contract` | `test_module_boundaries.ModuleCoverageTest.test_actual_project_dependency_graph_is_acyclic_and_matches_existing_contract` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p0_authority_guard_protects_core_dependency_direction` | `test_module_boundaries.ModuleBoundaryVerifierTest.test_p0_authority_guard_protects_core_dependency_direction` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_kotlin_scanner_ignores_comments_and_string_literals` | `test_module_boundaries.ModuleBoundaryVerifierTest.test_kotlin_scanner_ignores_comments_and_string_literals` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_gradle_dependency_parser_ignores_comments` | `test_module_boundaries.ModuleBoundaryVerifierTest.test_gradle_dependency_parser_ignores_comments` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_runtime_dependency_policy_does_not_export_geometry_module` | `test_module_boundaries.ModuleBoundaryVerifierTest.test_runtime_dependency_policy_does_not_export_geometry_module` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_business_module_cannot_add_runtime_dependency` | `test_module_boundaries.ModuleBoundaryVerifierTest.test_business_module_cannot_add_runtime_dependency` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_ocr_plugin_is_not_a_host_gradle_dependency` | `test_module_boundaries.ModuleBoundaryVerifierTest.test_ocr_plugin_is_not_a_host_gradle_dependency` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_core_test_source_cannot_import_app_implementation` | `test_module_boundaries.ModuleBoundaryVerifierTest.test_core_test_source_cannot_import_app_implementation` |
| `test_pp_r09a_repository_acceptance.PpR09ARepositoryAcceptanceTest.test_additional_domain_owner_declarations_and_live_integration_edges` | `test_responsibility_ownership.DomainOwnershipTest.test_additional_domain_owner_declarations_and_live_integration_edges` |
| `test_pp_r09a_repository_acceptance.PpR09ARepositoryAcceptanceTest.test_missing_or_duplicate_authority_and_disconnected_edge_are_rejected` | `test_responsibility_ownership.DomainOwnershipTest.test_missing_or_duplicate_authority_and_disconnected_edge_are_rejected` |
| `test_pp_r05_integration_acceptance.PpR05IntegrationAcceptanceTest.test_reviewed_single_owners_and_live_wiring` | `test_responsibility_ownership.PlatformComponentOwnershipTest.test_reviewed_single_owners_and_live_wiring` |
| `test_pp_r05_integration_acceptance.PpR05IntegrationAcceptanceTest.test_missing_owner_duplicate_state_and_disconnected_ports_fail_closed` | `test_responsibility_ownership.PlatformComponentOwnershipTest.test_missing_owner_duplicate_state_and_disconnected_ports_fail_closed` |
| `test_pp_r06_integration_acceptance.PpR06IntegrationAcceptanceTest.test_integrated_single_owners_state_and_entry_wiring` | `test_responsibility_ownership.ReadOnlyEvidenceOwnershipTest.test_integrated_single_owners_state_and_entry_wiring` |
| `test_pp_r06_integration_acceptance.PpR06IntegrationAcceptanceTest.test_duplicate_owner_state_or_disconnected_boundary_fails_closed` | `test_responsibility_ownership.ReadOnlyEvidenceOwnershipTest.test_duplicate_owner_state_or_disconnected_boundary_fails_closed` |
| `test_pp_r07_integration_acceptance.PpR07IntegrationAcceptanceTest.test_integrated_63_migrated_declarations_have_nine_unique_owners` | `test_responsibility_ownership.CrossOwnerStateTest.test_integrated_63_migrated_declarations_have_nine_unique_owners` |
| `test_pp_r07_integration_acceptance.PpR07IntegrationAcceptanceTest.test_cross_owner_reset_reconnect_and_live_wiring` | `test_responsibility_ownership.CrossOwnerStateTest.test_cross_owner_reset_reconnect_and_live_wiring` |
| `test_pp_r07_integration_acceptance.PpR07IntegrationAcceptanceTest.test_cross_owner_duplicate_missing_and_lifetime_mutations_rejected` | `test_responsibility_ownership.CrossOwnerStateTest.test_cross_owner_duplicate_missing_and_lifetime_mutations_rejected` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_pp_reduction_guard_accepts_current_production_graph` | `test_responsibility_ownership.ResponsibilityOwnershipVerifierTest.test_pp_reduction_guard_accepts_current_production_graph` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_pp_reduction_guard_rejects_new_runtime_file_even_with_unrelated_name` | `test_responsibility_ownership.ResponsibilityOwnershipVerifierTest.test_pp_reduction_guard_rejects_new_runtime_file_even_with_unrelated_name` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_pp_reduction_guard_rejects_new_or_duplicate_declaration_in_existing_runtime` | `test_responsibility_ownership.ResponsibilityOwnershipVerifierTest.test_pp_reduction_guard_rejects_new_or_duplicate_declaration_in_existing_runtime` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_pp_reduction_guard_rejects_new_observation_channel_in_existing_or_external_owner` | `test_responsibility_ownership.ResponsibilityOwnershipVerifierTest.test_pp_reduction_guard_rejects_new_observation_channel_in_existing_or_external_owner` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_pp_reduction_guard_rejects_duplicate_control_reference_and_new_consumer` | `test_responsibility_ownership.ResponsibilityOwnershipVerifierTest.test_pp_reduction_guard_rejects_duplicate_control_reference_and_new_consumer` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_pp_reduction_guard_rejects_retired_page_control_symbols_anywhere` | `test_responsibility_ownership.ResponsibilityOwnershipVerifierTest.test_pp_reduction_guard_rejects_retired_page_control_symbols_anywhere` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_pp_reduction_guard_rejects_retired_shared_observation_reset_alias` | `test_responsibility_ownership.ResponsibilityOwnershipVerifierTest.test_pp_reduction_guard_rejects_retired_shared_observation_reset_alias` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_pp_reduction_guard_permits_retiring_debt_and_ignores_comments` | `test_responsibility_ownership.ResponsibilityOwnershipVerifierTest.test_pp_reduction_guard_permits_retiring_debt_and_ignores_comments` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p0_authority_guard_accepts_current_production_graph` | `test_responsibility_ownership.ResponsibilityOwnershipVerifierTest.test_p0_authority_guard_accepts_current_production_graph` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p0_authority_guard_rejects_duplicate_or_missing_declarations` | `test_responsibility_ownership.ResponsibilityOwnershipVerifierTest.test_p0_authority_guard_rejects_duplicate_or_missing_declarations` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p0_authority_guard_rejects_new_construction_and_extra_owner_instance` | `test_responsibility_ownership.ResponsibilityOwnershipVerifierTest.test_p0_authority_guard_rejects_new_construction_and_extra_owner_instance` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p0_authority_guard_freezes_per_route_recovery_owners` | `test_responsibility_ownership.ResponsibilityOwnershipVerifierTest.test_p0_authority_guard_freezes_per_route_recovery_owners` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p0_authority_guard_limits_existing_transition_factories` | `test_responsibility_ownership.ResponsibilityOwnershipVerifierTest.test_p0_authority_guard_limits_existing_transition_factories` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p0_authority_guard_rejects_alias_and_typealias_bypasses` | `test_responsibility_ownership.ResponsibilityOwnershipVerifierTest.test_p0_authority_guard_rejects_alias_and_typealias_bypasses` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_p0_authority_guard_ignores_comments_and_literals` | `test_responsibility_ownership.ResponsibilityOwnershipVerifierTest.test_p0_authority_guard_ignores_comments_and_literals` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_account_browse_runtime_owns_immutable_session_snapshot` | `test_responsibility_ownership.ResponsibilityOwnershipVerifierTest.test_account_browse_runtime_owns_immutable_session_snapshot` |
| `test_verify_boundaries.ArchitectureVerifierUnitTest.test_account_browse_session_owner_cannot_be_constructed_outside_runtime` | `test_responsibility_ownership.ResponsibilityOwnershipVerifierTest.test_account_browse_session_owner_cannot_be_constructed_outside_runtime` |


## PP-DEV 架构测试体系重建第二阶段：目标结构确定（2026-12-01）

- reviewedHead: `1c8674fecf14b68ba09c9783f2201a03e156477d`；reviewedTree: `f8864c7229e1695a07a2c18709a462fbc144ef62`；仓库 ttiaogou/FRDM，施工分支 PP-DEV。第一阶段备份分支 [pp-dev-architecture-tests-legacy-20261201](https://github.com/ttiaogou/FRDM/tree/pp-dev-architecture-tests-legacy-20261201) 已复核与该 HEAD/tree 一致；历史精确引用以固定 SHA 为准，备份分支仅供对照，不在其上施工。
- 原基线 [Freedom CI 46771010905](https://github.com/ttiaogou/FRDM/actions/runs/46771010905/job/143084441625) 实际发现并执行 39 个 Python 模块、171 个用例，171 PASS、0 failure/error/skip，119.612s；独立架构硬检测 PASS。55 个 test_*.py 命名文件中 16 个无活动 test_* 方法，不代表没有被引用的辅助代码。两 APK 构建、CodeQL、行为门禁通过，PP-DEV 该轮签名/发布步骤跳过。行为测试 11 个文件、38 个源码 @Test 入口，不在本轮迁移范围。
- 统一五级管理结构：测试体系 → 职责分类 → 测试文件 → 测试用例 → 测试断言。行为、架构是两个逻辑体系，仍遵守实际模块边界。本阶段只登记目标架构测试结构，不改现行规范、不创建空壳测试文件、不迁移测试、不切换门禁；第三阶段迁入首批真实测试内容时才创建相应文件。

| 职责 | 目标文件（tools/architecture/ 下） | 首批承接范围及边界 |
| --- | --- | --- |
| A01 模块边界与依赖方向 | test_module_boundaries.py | 模块图、源码扫描覆盖、依赖方向、排除路径、Gradle/Kotlin 扫描边界；R09A 相关用例及综合检测器对应方法 |
| A02 组件职责与状态所有权 | test_responsibility_ownership.py | R05/R06/R07 集成验收中的独立 owner、唯一状态及接线；P0、browse 状态、PP runtime reduction 对应方法 |
| A03 统一入口与操作授权 | test_entry_authorization.py | P1/P4、Android 写入旁路、R09C、L09B 入口、M02 身份复用授权、R10A 子事务授权、M04 退役人工媒体入口 |
| A04 页面识别与观察边界 | test_page_observation.py | P2、L09 位置提示、R09B legacy refresh；页面观察只读、窗口/页面证据与当前可见性，不新增识别算法 |
| A05 任务生命周期与异常恢复 | test_lifecycle_recovery.py | P3/P5/P6/P7、恢复/checkpoint、配对任务、L07/L09/L10 恢复、M01E2、R09D；保留原正反例和跨职责复合断言 |
| A06 手势执行通道与安全约束 | test_gesture_safety.py | 现有 gesture_behavior_results 验证器自测和综合检测中明确属于手势通道的用例（逐方法确认）；手势 Kotlin 行为测试不迁移，硬检测器不拆改 |
| A07 AI 与业务职责隔离 | test_ai_boundaries.py | 4 个 ai_* 模块及 M01C/M01D2C；决策 gateway、policy registry、消息/历史/草稿的职责与证据边界 |
| A08 数据与通信安全 | test_data_security.py | 既有 OCR host/plugin 隔离等确属此职责的源码检测；当前仅为候选落点，不能以隔离检查冒充完整通信/持久化安全覆盖；若无适用独立用例不创建空壳 |
| A09 统一观测与故障证据 | test_observability.py | 12 个 D01/D02/R10B/R11 活动模块的日志 schema、typed ingress、旧入口退役、证据关联、唯一导出、故障截图等 19 个用例 |
| A10 工程规范与交付门禁 | test_engineering_delivery.py | business_results、normalize_agent_parts、G01A、R09B followup/legacy inventory、R09F；规范完整性、结果报告和交付门禁；共享扫描器自测按实际职责归属 |

- 上表是目标路径与候选迁移路由，不是已完成的逐用例等效映射。跨职责复合用例以主要保护对象选择唯一主归属，原有全部断言、夹具、子测试及检测函数调用保留；其它职责仅关联引用。综合 test_verify_boundaries.py 中 88 个活动方法按实际检测函数和保护目标路由，不复制、不无授权拆散复合断言。A08 不为数量目标新增空文件；A06/A10 手势结果门禁自测主归属 A06，工程交付为关联职责。预计约 10 个活动文件，不作为删除上限。
- 非测试支持：原 verify_boundaries.py、verify_business_results.py、verify_gesture_behavior_results.py、run_live_checks.py、normalize_agent_parts.py、__init__.py 及 4 个 JSON 配置/证据文件原样保留。历史 test_pp_r00_freeze.py 当前只提供 git_blob 辅助函数，明确仍有 fixture 引用；不得仅凭 0 个活动用例删除。第三阶段逐一核对所有历史模块的传递导入、常量、夹具、逆向历史函数及文档链接；必要共享辅助代码可迁入不以 test_ 开头的单一非测试模块，名称和是否需要新增以实际依赖为准。历史证据留在备份基线，不恢复废止的冻结门禁，不遗留新体系对待退役模块的失效引用。
- 现行 CI 继续执行 `python3 -m unittest discover -s tools/architecture -p 'test_*.py' -v` 与 `python3 tools/architecture/verify_boundaries.py --root . --show-advisories`。迁移期新旧用例不得被混同为保护数量增长；切换前旧门禁不撤销，按 171 个原执行 ID 建立唯一新 ID 映射，核查实际发现、断言、依赖和故障注入；更新必要的有效文档链接但不改历史原件。旧文件退役需独立授权及等效或更强证据。
- 本阶段仅在现有检查点登记结构和前一阶段证据，不创建额外治理文件；生产代码、测试源码、CI、现行规范、历史备份均不改动。新提交 CI 尚待核验。第三阶段从 A01/A02 开始实际迁移，完整导入依赖及逐断言核对尚未完成，不宣称新体系已经运行。


## 底层保护第六阶段：最终验收与工程收口（2026-12-01）

- reviewedHead: `32e726fbc99566b9f9b8feb0dc5c9001cf669fc1`；reviewedTree: `e023288290eb03696515e7127e25d8a9e7268846`；仓库 ttiaogou/FRDM，分支 PP。实际完整 Freedom CI [46740518728](https://github.com/ttiaogou/FRDM/actions/runs/46740518728) success，源码导出 46740518712 success。六个 job（架构、动作/业务、两个 APK、CodeQL、发布）均 success；两 APK 签名检查与 verified APK artifact 上传通过，不代表不同批次 debug 签名一致或正式设备验收。
- 实际读取本轮 Gradle-test-reports artifact 15538970709 ZIP，SHA-256 `98f18735668dcc5cda704e9c901584ab4a8d02331a59bdcc94a9de0e9d381b25`。11 份 JUnit XML 共32项，失败0、错误0、跳过0；三条黄金闭环各1，身份/私聊子事务恢复各3，手势6，ReplyLedgerPersistenceTest 7，OcrProtectionTest 5，RunDiagnosticsStabilityTest 5。日志实际执行 :app:testDebugUnitTest、:business:test、:gesture-core:test（非 FROM-CACHE），OCR plugin:testDebugUnitTest NO-SOURCE。现有结果门禁输出 GESTURE_BEHAVIOR_PASSED（6项）及 BUSINESS_CAPABILITY_EVIDENCE_PASSED（11份报告、13能力组）。架构组 171 项通过；未将 JVM 夹具等同于设备端到端。
- 自规范正式接入 `7ccccc0e5030e842c2043cdaea8718050a9563eb` 起至 reviewedHead：7个提交，30个路径变化，3个新增独立组件测试文件，无删除。实际比较28个受保护路径（含14分片、现行/原始归档、AGENTS、完整性清单、三黄金入口、原主要架构/业务检测、workflow），blob 全部相同。现行源码434份；12份 Kotlin 测试及辅助源（11测试类+1辅助）、55份 Python 架构测试文件。统计不等于逐方法穷尽审计。R11 仅增断言，原有门禁未取消。

### 14份规范复核矩阵

| 分片 | 原职责/实现 | 本次验收结论 |
| --- | --- | --- |
| 01 | 服务、订阅、运行授权、生命周期日志 | 已有保护及架构门禁；Android 重连/冷启动与授权持久化待验 |
| 02 | PageObservationCoordinator / RunSessionCoordinator / TaskCoordinator / UiWriteAuthorization | 唯一观察/租约/写入权、代次和恢复；三黄金自动回归通过，真机待验 |
| 03 | AndroidAccessibilityEventPipeline / AndroidNodeSnapshotReader | 有界检索、事件过滤和刷新；架构/业务门禁通过，设备覆盖未穷尽 |
| 04 | GestureExecutionCoordinator / AndroidGestureDispatcher | 唯一动作与结果闭环；架构及动作回归通过，Android 平台回调待验 |
| 05 | 手势安全区域 | 现有几何行为门禁通过，不改算法 |
| 06 | 手势轨迹/滑动 | 现有动态及滑动行为门禁通过，不改算法 |
| 07 | 时间策略 | 原参数与行为保留；未单独完成所有时序分布真机测量 |
| 08 | 现有手势可视化 | 现有安全边界保留，设备权限/旋转/覆盖层异常待验 |
| 09 | 输入和发送安全 | 原分段、最终写入及确认保护保留；黄金/恢复测试通过，设备待验 |
| 10 | AI 回复及仓储去重 | 三黄金及独立持久化组件回归通过；实际模型/发送/返回仍需设备 |
| 11 | 并发与资源 | OCR、诊断、容量、调度及部分 UI I/O 已整改；BP-007 同步 I/O 仍有源码缺口 |
| 12 | 数据与通信 | 三仓储保护、OCR 身份、容量和原有隐私门禁；设备密钥/签名/留存及其他敏感证据未全面核验 |
| 13 | 异常稳定性 | 失败分类、部分线程/资源保护和压力夹具通过；BP-007、BP-010 未结 |
| 14 | 统一观测 | 有界异步截图/节点缺失/统一导出；实际故障现场及封存设备复核待验 |

### 结项与未结边界

- 自动化工程验收 PASS（以 reviewedHead 的实际 CI/XML 为准）；BP-001～013 均已实施相应整改，但不将部分整改、组件证据及 Android 未测项标成 CLOSED。第六阶段文档验收已记录，正式设备验收 BLOCKED。
- BP-007 仍有明确源码缺口：MonitorStoreRepository.init 与 RunDiagnosticsManager.init/recoverPreviousRunIfNeeded 在构造链执行目录、封存及读取；MonitorStore.setRunning 在同步锁内 commit（返回值未判定）与 beginRun/finishRun；RunDiagnosticsManager.writeMarker 仍存在同步 I/O 及失败处理限制；LocalReplyTaskRepository/LocalReplySegmentTaskRepository 同步锁及加密文件事务；MomoChatSessionSampleStore.beginRun/recordNodeTree/finishRun 同步 I/O（MomoSocialAdapter 的结构读取调用）。必须沿原调用者确定实际线程、事务提交和停止/重启因果，再迁移；不允许直接 apply() 或取消确认/安全门。此阶段未改生产源码，不能核销 BP-007。
- 设备验收最小矩阵：同一已核验 APK/插件签名的升级与冷启动，重复启停/授权撤销及进程中断；私聊2人→招呼2人→私聊续接并含头像/资料页暂态失败；浏览图片切换及 Back 后继续；故障截图/节点树及缺失原因、旧回调/封存后证据隔离；OCR 失败/重连、账本迁移/去重、长期运行 ANR/OOM/资源曲线与导出完整性。实际设备证据 NOT_RUN，具体时长/阈值不擅自设为通过标准。旧真机证据不自动迁移为本 HEAD 的新验收。
- 本轮仅更新现有审计台账、检查点与黄金闭环证据记录，未新增文件、规范、测试体系或生产变更。结项记录提交 SHA 与其文档 CI 以实际 Git/Actions 为准，不重复提交自引用状态。以后按现有治理执行已登记缺口，不另建治理阶段；不以本记录授权架构重建。

## 第五阶段集中收尾检查点（2026-12-01）

- 基线 PP `10cc23fa32cb9243984dd93f7b2fef2fe8578a80`，Freedom CI 46737481985 success。范围 BP-006/007/011/012/013；既有业务、手势、页面指纹、授权及导出 owner 不变。
- BP-011：RunDiagnosticsManager 的单个无排队截图 worker，既有平台回调/latch 仅在该 worker 等待，PNG 编码不占 UI；FIFO writer 仅冻结事件、提交工作及消费结果。封存关闭票据，拒绝迟到结果，写明失败原因；拒绝不可信窗口/代次，保留原 screenshot.png 及状态路径。
- BP-006/012：触发后5秒内准入、原25秒等待；新增 8 MiB 单图、32 MiB 单 run、128 MiB 位图内存保护，均为工程资源预算，不改业务配置。无容量或忙碌时明确缺失，不以事后图冒充故障现场。解绑旧服务截图回调。
- BP-013：节点路径保留实际失败原因，按精确触发序列写状态；只有有效 incident 关联才算已捕获，封存 AI 视图明确节点/截图附件及状态不一致。仍不能保证 Android 在所有故障时刻可截图或访问节点。
- 保留 R11 原有断言并增加非阻塞执行边界断言；在现有 RunDiagnosticsStabilityTest 增加3个独立测试，覆盖忙碌、完成/封存、迟到结果及单 worker 无排队。完整 CI 待验。
- 未完成 BP-007：冷启动诊断恢复、授权 commit/新 run marker、业务账本与样本同步 I/O 需与现有服务及持久事务所有权统一迁移，不能以异步 apply、提前成功或拆散封存事务来替代；BP-010 真机压力、截图实际时效/资源、设备异常注入未执行。未关闭候选。完整 CI 待验。

## 第五阶段第四批主线程与长期运行稳定性检查点（2026-12-01）

- 基线 PP `c53aec9af5f50c9c337f5fb7aada032fcfdfcb8a`；Freedom CI 46733626762 全部 success。仅 BP-007/010，保留 BP-011 与其他未结事项。
- 原诊断 owner 暴露只读启动就绪及有界等待；MainActivity 等待旧 run 的精确 latch 后重验权限、目标及运行请求；等待期间不发布授权，取消/离开页面丢弃迟到启动回调。MonitorStore 启动前就绪检查；不把持久授权 commit 改为 apply，不重建运行态。
- 现有单一综合导出入口、档案 owner/ZIP 校验、停止确认及封存后确认不变；档案恢复/扫描/轮询交 Activity 单个在途工作线程，UI Handler 只调度下一轮，销毁取消回调；停止前校验原运行上下文。
- AI 加密配置读取和保存移至工作线程，保存成功后才更新 UI，保存期间防重复；云端授权仍按既有 API Key 保存结果处理。现有诊断调度器 remove-on-cancel，重复封存请求合并，导出等待仅触发对应旧 run 的封存。
- 新增一份独立 JVM 资源保护测试（取消 2000 个延迟任务、5000 个普通事件滚动且保留故障/生命周期证据）；实际 CI 待验，不冒充 Android ANR/OOM 实测。
- 未完成：冷启动诊断恢复、授权 commit 与新 run marker 的同步持久化、业务账本及样本 I/O 仍可能阻塞；BP-010 真机长期运行/压力验证未执行。BP-011、BP-006/012/013 不混入本批。完整 CI 待验，不关闭候选。

## 第五阶段第三批 CI 编译修复检查点（2026-12-01）

- 基线 PP `caedf902c88fc66ecca1082b2ff7f78aefdd8fa4`；Freedom CI 46732139063：架构检查与 OCR APK 构建通过；主程序编译、测试作业及 CodeQL 均因 OcrReviewStore.kt:30 构造委托参数中未限定的 runCatching 隐式使用尚未初始化的 this 而失败。
- 仅将该调用限定为顶层 kotlin.runCatching，保留原诊断回调、容量策略、存储所有权和其他第三批保护；原检测及测试不变。
- 本地最小 Kotlin 构造函数复现：原表达式编译失败，限定顶层调用后编译成功。该复现不是完整 Android 构建，实际新 CI 与真机仍待验证。

## 第五阶段第三批 OCR 输入、插件与资源保护检查点（2026-12-01）

- 基线 PP `5f4d56479f5c19e57296edbaa11490fd3ceb2b6a`，Freedom CI 46727831935 success。范围 BP-004/005/008/009，不处理其他候选。
- 复用现有 OCR Host/Binding/Installer 的签名信任关系、动态发现、Binder 与安装入口；拒绝非匹配签名，下载 APK 校验后原子替换，不改签名配置、引擎、模型、选择优先级或 IPC 格式。
- 复用原 12000 维度与 128 MiB 单输入限额，增加 30 秒 FD 读写截止、保持 raw 声明长度校验；同一服务内输入锁串行解码且不占用既有 engineLock 等待 FD，编码缓冲不重复复制，原 worker 完成 PNG 编码后传输线程仅持字节并非阻塞写入，根图/crop/lease 原 L10 顺序保留。
- OCR 核验 Store 新证据准入采用 256 MiB、8192 文件/目录节点硬预算；含临时写入预留，拒绝超限并记录原因，不自动清理历史用户证据，既有手动清理可释放容量。容量参数为本次规范落实的工程选择，不改业务默认配置。
- 新增一份独立 JVM 组件测试（5项），原测试/门禁不改。完整 CI、Android 签名安装/绑定、FD 阻塞与解码压力、现有 OCR 业务真机耗时均待验，不关闭候选。

## 第五阶段第二批持久化与敏感数据保护检查点（2026-12-01）

- 基线 PP `648c9716f41ed4ee4ab10b7bd061a81b6abd701e`，Freedom CI 46725290045 全部 success。范围 BP-001/002/003、OWN-24。
- 复用已有 ConversationStoreCipher 与 Android Keystore AES-GCM 实现，原会话密钥/AAD/文件格式不变；回复整任务及分段账本各用独立密钥别名和认证上下文。原账本文件名、行字段、状态转移、请求键、发送收据、去重语义不变。
- 未加密历史账本全量解析后才原子迁移，保留旧行字节；损坏、空白无版本、未知版本、密钥不可用、认证失败、写入失败均不得冒充空账本；加密后才创建临时文件并同步原子替换。读取旧密文不生成替代密钥。真实旧 APK 降级兼容未承诺。
- 复用原业务只读确认边界，持久化异常返回 UNKNOWN，不发出成功收据；已有黄金业务测试与规则不改。新增一份独立 JVM 持久化组件测试，覆盖迁移、状态、去重、损坏、认证、写入失败；不建立平行黄金入口。Android Keystore、设备升级/异常断电、主线程 I/O 与全盘留存策略仍待专项验证。
- 本轮 CI、设备及读回结果以实际证据为准，不预写 PASS，不关闭未验项。

## 第五阶段第一批 CI 修复检查点（2026-12-01）

- 基线 PP `5cde14e1c5809580e6ac6cca8cea5eddc37827d0`；Freedom CI 46724059462：业务及动作安全通过，Group 1 的 171 项测试仅 L10 OCR ordered gate 失败；下游构建与 CodeQL 未执行。
- 仅修复 MomoChatMessageOcrProcessor.recognizeNext：四个提前退出分支恢复独立裁剪图先释放再通知，finally 保留兜底且检查对象归属和已回收状态。根图与批次租约仍由实际 worker 退出释放。
- 原架构检测、负向断言、业务测试、构建配置及其他第五阶段整改不变；现有 L10 有序 token 检查前后对照与负向替换通过，完整 CI/真机待验。

## 底层保护第五阶段第一批检查点（2026-12-01）

- 施工前基线 PP `7ccccc0e5030e842c2043cdaea8718050a9563eb`；Freedom CI 46720596407 success。
- 本批修复 BP-001/002 的三个持久化组件解析失败与原子替换边界、BP-004 的 OCR 编码输入预算、BP-009 的 OCR 位图归属和释放、BP-006/012 的 Incident 截图窗口匹配与缺失原因；复用现有组件，原数据格式、业务流程、手势参数与现有测试不变。
- 截图仅在已知窗口/页面代次一致时允许写入；缺失触发上下文的图片明确标记为后续上下文证据，不声称故障瞬间。原串行诊断等待仍未整改（BP-011）。
- 未完成：BP-003/005/007/008/010/011/013；BP-001/002/004/006/009/012 的完整运行时验证与独立失败边界仍待验，不关闭候选。原 AIOBS-004/005/006/007/010、R10-003、R09G-G06/G08 台账状态保留。
- 本次提交 CI、设备复核及读回结果以实际 Git/Actions 为准，不预写 PASS。

## 底层保护规范正式接入检查点（2026-12-01）

- 施工前基线：PP `5fdaec9fd562889477f553d0185a0d1e6a1b29a7`；上一轮 Freedom CI 46718576587 已通过。
- 经授权新增 11～14 四份强制规范，原 01～10 正文及生产源码、业务测试、CI 配置不变。
- 现行汇编与完整性清单按当前 01～14 实际正文重新生成；修正接入前已存在的 01 元数据与汇编旧前言不一致。原始归档不变。
- 复用现有文档完整性检查，验证有序分片、清单、现行汇编及任务索引，接入现行架构检查；不恢复历史源码冻结。
- 本次仅文档接入及必要文档检测，底层实现和独立失败边界仍待第四阶段核验；本次提交的实际 CI 与读回结果以 Git/Actions 为准。

## 当前规范体系收敛交付检查点（2026-12-01）

| 字段 | 当前记录 |
| --- | --- |
| repository / branch | ttiaogou/FRDM / PP |
| reviewedHead | f35b3e35f46a9d164ef008ab8639fba00f4e6b7f |
| reviewedTree | a5c2191e512380c587604c04a7c1b0e771bedf0e |
| 当前任务 | 用户授权的四阶段规范职责收敛，作为一个原子提交交付 |
| 变更范围 | 全局九条架构规则迁入 AGENTS；01/03/09 技术分片等义引用；NAVIGATION 与相关审计说明去重；汇编及完整性清单同步 |
| 不变约束 | 原归档、技术参数、算法、概率分布、执行条件、真机行为及现有测试和 CI |
| 规则冲突 | 设备行为变更的复测条件口径不一致；本轮不降低设备行为基线的必需复测约束，留待单独授权裁决 |
| 验证状态 | 文档迁移与内容完整性待提交后读回；CI 和设备测试以实际结果为准 |
| 后续事项 | 核验 Actions 及文件完整性；继续梳理未决冲突，避免历史证据变成独立施工规则 |

## 上一次检查点（原文保留）

| 字段 | 当前记录 |
| --- | --- |
| repository / branch | ttiaogou/FRDM / PP |
| reviewedHead | bc08a0d009a32f6fcd110868cba40a6f7ec0253f |
| reviewedTree | 0998cfe14afa107e4622274983cc325732bd0d2b |
| 已验收工程基线 | PP fe8a580f3f2ef00bd73de915fc8ef15b84ac8894；[完整 CI 46275570577](https://github.com/ttiaogou/FRDM/actions/runs/46275570577) completed/success |
| 当前任务 | PP CI：用户要求开发阶段不强制固定签名，修复缺失签名 secret 导致的两个 APK job 失败 |
| 当前状态 | 固定开发签名改为可选；默认 Debug 签名可独立上传，已配置固定证书时仍验证一致；新 CI 待验 |
| 验证策略 | 保持五 job、独立构建、全部架构及业务回归、OCR 单测、CodeQL；新增缺 secret、默认 Debug、已配置证书、错误签名及无效密钥专项测试；实际 CI 待验 |
| 设备验收 | 用户认可 150454-430 2+2+2 及再次进入招呼列表、150757-156 拦截成功与 1/2；详见 [永久行为基线](DEVICE-ACCEPTED-BEHAVIOR-20261129.md)；APK SHA 未核验，历史其余未覆盖场景保留 |
| 当前职责建档 | 32 项：A 16、B 12、C 4；证据基线仍按职责表，不虚报逐方法核查 |
| 台账 | 54 项：RETAINED 3、CANDIDATE 16、OPEN 3、LIMITATION 1、DEFERRED 1、CLOSED 8、VERIFY_PENDING 22 |
| 工作区 | 远端 Git tree/compare；无本地 checkout 验证 |
| 改动范围 | 共享 CI 签名脚本、android-build.yml（步骤命名）、R09-F Python、ArchitectureBoundaryTest、当前检查点；不改生产业务、Manifest 或正式签名配置 |
| 下一阶段 | 核验本轮五 job、两 APK 上传；默认 Debug 跨 runner/run 证书可能不同，设备绑定与覆盖安装未验 |

## CI 修复：固定开发签名不再强制（用户授权 2026-11-29）

- 前次 [CI 46284814785](https://github.com/ttiaogou/FRDM/actions/runs/46284814785)：架构、全部业务回归、CodeQL、两 APK assemble 及 OCR 单测均成功。两个 APK job 唯一失败为 FREEDOM_DEV_KEYSTORE_BASE64 为空、FREEDOM_DEV_SIGNER_SHA256 缺失，导致上传跳过。
- 用户明确当前开发阶段不需要固定签名。缺少 secret 时沿用 AGP 默认 Debug 签名，只检查 APK 自身签名有效，不要求固定证书，正常上传；有配置时继续严格验证固定证书，配置错误不得回落。原有 signature 级 IPC 权限及 release 签名不变。五 job、两次 APK 构建与两份直接上传保持。
- 默认 Debug 不保证两个 runner 或前后 run 签名相同，因此不能承诺 OCR 服务绑定、跨版本覆盖安装或长期升级兼容；不宣称真机已验收。交付规范正文仍由用户自行维护。

## CI 主程序与 OCR 独立并行构建（历史）

- 恢复 2026-11-22 五 job：arch-guard 后 test、build-freedom-apk、build-ocr-plugin-apk、codeql 并行；主/OCR 各 assembleDebug 一次、各自直接上传，OCR 单测仍在上传后执行，无精简版、候选传输、发布等待 job。CodeQL 编译不打包。
- 保留 signature 级权限及已有 release 签名配置。仅接入可选固定开发 keystore Gradle 属性 freedomDevStoreFile；可信 PP 非 PR 构建从同一仓库 secret FREEDOM_DEV_KEYSTORE_BASE64 恢复标准 Android debug 格式开发密钥（androiddebugkey/android），分别校验 APK signer SHA256 与该密钥证书一致，缺失密钥时保留编译检查但拒绝上传并使 CI 失败。禁止回落到随机签名配套工件。私钥不入源码、不作为 cache 或 artifact 上传，构建后删除临时文件。PR 和其他 ref 保留编译与测试，不发布随机签名 APK。
- GitHub 连接不支持 secrets 管理，无法确认实际密钥配置；首次迁移可能需要原合法签名或用户备份后重新安装两应用；同密钥、接口兼容后主程序更新不要求 OCR 更新。当前 OCR 每轮 CI 仍构建一次，按变化触发发布是另一个可选优化，不在此轮增加机制。新 CI 未完成，交付规范正文由用户自行维护。

## CI 产物上传与源代码验收分离（上一轮历史）

- 用户明确区分 APK 构建产物与源代码验收：构建及配套签名成功即可上传，业务回归/CodeQL 失败仍阻断源代码验收，禁止把红色 CI 或未完成检查当成通过。取消 publish-apks 及跨 runner 候选打包、下载、重复上传；不修改交付规范正文，原说明与现行授权的差异由用户后续维护。
- OCR 单测在同 runner 两件上传后执行，取消时不执行，失败照常使 job/CI 失败；不移除原 Gradle 测试，不改变签名、权限或生产源码。架构门禁仍先于构建；测试/扫描/构建三个 job 仍并行。
- 上轮 CI 46282535084 已确认架构通过及三个分支同时启动，查询时未完成；本轮完整 CI 及实际工件待核验。

## CI 去除重复构建（上一轮历史）

- R09-F 5608cf2873c5e9e96104ea8caec1cc8805532457 增加同 runner OCR 配套构建，独立 OCR job 同时保留；历史精简对比仅少 1806 bytes。CI 46275570577 精简构建 61s、配套 OCR 45s、独立 OCR 测试及构建 39s。
- 保留同 runner 原 debug 签名策略，主 APK assemble 一次，OCR testDebugUnitTest + assembleDebug 一次，移除重复的独立 OCR job 和例行 shrink 对比；保留可手工使用的 Gradle shrink 参数，不更改生产构建默认配置。CodeQL 仅编译源码，不算 APK 打包。发布仍要求架构、测试、CodeQL、配套构建全成功，并校验两件 SHA256。
- 前次 CI 46281730131 实际架构通过，16:04:37 UTC 四个分支同时开始；前次 Kotlin ArchitectureBoundaryTest 仍要求旧五 job 及三工件上传，本轮迁移对应断言，不删除该测试或业务断言。前次完整 CI 尚无确认成功证据，新 CI 待验。

## CI 并行构建证据（上一轮历史）

- BGP-03（96f7c87b5aa6b963798a17339b20ca17fed1d0ef）将 build-freedom-apk 的 needs 从 arch-guard 扩为四个 gate。CI 46275570577：架构 129s，测试 221s，OCR 62s，CodeQL 328s，主 APK 289s；主 APK 在架构完成 333s 后开始，整轮 755s。
- 现行方案：主 APK 构建恢复只依赖 arch-guard；普通、精简与配套 OCR 仍在同 runner 构建和签名校验，内部候选仅作 job 间传输、保留 1 天，非正式交付。发布 job 依赖全部五项前置成功，校验候选 SHA256 后才发布原三份正式工件。候选仍对有 Actions 工件访问权限者可见；不作为验收或正式交付凭据。
- 独立 OCR 构建与配套 OCR 构建有重复编译成本，但分别承担独立测试和同签名交付，暂保留。CodeQL stub 按现有兼容用途保留，不删除。无生产职责变化。新 CI、APK 实物、实际性能待核验。

## R11-B 证据

- 真机日志 169 条 WARN，16 份 incident，153 次拒绝。正常滚动的固定 UNKNOWN 说明、常规就绪转换等被旧关键词分级当作警告。原日志保留，只对已观测的精确正常 legacy 记录识别时间前缀及结构化说明；WARN 取证入口复用同一分类。真实未知页面、超时、失败和明确声明级别不降级，原有事件容量/高严重级别预留不改。新增真机样例正负向测试。
- 原 ZIP 清单复核：incidents/page_nodes/page-1.json 已登记相对路径、大小和 SHA256，实际哈希相符；不改导出或 manifest。诊断节点文件及日志证据分开保留。新 CI/设备验证未执行完成，不推断全部告警为误判。

## R11-A 证据

- 用户照片显示动态加热为系统通知行，有红色 1 徽标且无普通时间戳。原分类器精确系统名称名单遗漏，可能被归为 UNCLASSIFIED；seq1431 私人未读=0、未分类=2、全体未读=1，随后滑动到 seq1477/1481 才出现边界候选；无同次行名称证明，不宣称唯一因果。
- 仅新增精确名称，复用既有 privateBoundaryReadStatus(SYSTEM_ENTRY)=READ，原始未读徽标仍 UNREAD，禁止点击入私聊。原真实私人未读及未知未分类、稳定两次、恢复账本等保护不改。新增分类到业务边界回归断言，既有 l07cSystemBadgesAreReadForBoundaryWithoutChangingRawStateOrEligibility 等仍执行。新 CI/真机未验。

## R10-B CI 修复证据

- CI 46152556918 架构 job 141002125916：243 tests，3 failures；同一 PP reduction 规则指出 AppCompositionRoot 的 PageRuntimeLifecycle 引用 4 > 2。其他四个 job 跳过，不推断编译通过。
- 将原 reconcileUnclassifiedPage 返回值改为只读观察结果：仅同代次、允许观察、未处于交接或 STOPPING、且仍然未确认时返回 true；首次转入未确认、已确认、旧代次返回 false。原状态转移及写权门禁不变。组装层复用返回值并校验同一 session，不自行增加生命周期判定。实际文本引用：AppCompositionRoot 4→2，RunSessionCoordinator 33→33；原架构 verifier 和阈值不改。
- 原协调器回归增强首次/持续/旧代次/恢复断言，原测试仍保留；精确逆向复原前一 CI 源码，R00/R01 原清单不变。完整 CI 和真机待验证。

## R10-B 本轮证据

- 全局统一观察入口覆盖私聊、招呼、动态任务；连续观察仍 UNCLASSIFIED 才触发通用取证，准确包名/窗口 ID/代次匹配且 5 秒内的页面类告警可以触发；拦截/图片现有子事务明确证据失败在原 wait 回调触发，正常发送中、手势等待和退避不触发。无新调度器/任务授权。
- 共用 MomoSocialAdapter 只读 captureAnomalyPage；目标包、当前窗口、runId 重验，NONE 文本模式，480 节点、48 深度、300ms；每轮至少间隔 1s、单份写入在途、诊断 warning lane 容量检查。重复结构及原因在 writer 去重；窗口/运行代次或原因变化可保留新证据。
- RunIncidentEvidenceStore 原 writer 内独立异常节点保留 16 份、每份 128 KiB（最多 2 MiB/轮），结构 JSON 原子写入 incidents/page_nodes/page-N.json；普通 64 份预算/标准 16 份不变。超限不覆盖既有现场，过大缩减节点并保留截断信息；故障时也可能因窗口切换、无根、写队列满或容量耗尽未采到，不把取证变成业务前置条件。
- 原诊断 manifest、ZIP 组合以及 incident history 复制校验包含异常节点文件，只有节点证据没有日志 incident 的轮次也保留；原历史 20 轮/16 MiB 上限仍生效。仅有精确窗口证据的告警才参与，未覆盖每个无上下文错误或崩溃后的页面；不为故障而持续采样所有节点。
- 原 R05/R08/D01/R10-A 精确逆向经 R10-B 归一后继续核验，原 R00/R01 清单和 S0 不修改。新源码/测试未本地 Gradle 执行；真机、实际 ZIP 尚待验。

## R10-A 本轮证据

- 拦截设置页行已确认时不再读取 tv_user_name/原聊天标题；缺少状态标签可打开弹窗，不视为 OFF 或成功；实际 switch OFF 才切换，ON 才确认，之后允许已验证开关的返回路径。状态明确 OFF 则仍重新核验，不盲目切换。
- 统一入口对非独立业务页面优先复用当前子事务的实际组件证据；独立页面匹配优先、原聊天身份返回确认、父租约/运行代次、窗口、实际命令 permit、检查点、用户触摸及 UNKNOWN 门禁全部保留。MomoPrivateFollowUpController 和 RunSessionCoordinator 不新增或改变权威状态。
- 图片发送审计：WAIT_FREEDOM/WAIT_SELECTION 补用原 ownedSelectionTarget/ownedSendTarget（后者保持原相册 windowId 和代次条件）；保留原相册/目录/重试弹窗证据及具体发送防重复门禁。图片发送没有本次真机复现证据。
- R10-A 精确修改指纹及逆向可恢复全部四个前置源码/测试 blob，D01-D3 与 R05-F 历史重建保持；M04 冻结动作解析器不改。原 SETTING_STATE_UNKNOWN 等待断言仅按已授权的确认行可打开/已验证可返回规则更新；未知页面和弹窗证据不足仍 WAIT。
- 无本地 Gradle 或真机执行结果；本次报告不宣称通过。异常节点采集另一个已约定提交，不扩大本次。

## 批次进度

| 批次 | 状态及证据 |
| --- | --- |
| G01-A | 完成：[引用及冻结核查](FRDM-PP-G01-A-DOCUMENT-INTEGRITY-AUDIT.md)，46134802486 success |
| G01-B | 完成：[现行架构说明](FRDM-PP-G01-B-CURRENT-DOCUMENTATION.md)，46135597745 架构 gate success |
| G01-C | 完成：[历史归档](FRDM-PP-G01-C-HISTORICAL-DOCUMENT-ARCHIVE.md)，46136302512 架构 gate success |
| G01-D | 完成：三文档已建，46136977140 架构 gate success |
| G01-E | 完成：导航及精确保护接入，46137618668 完整 CI success |
| G01-F | 累计差异、规范、归档、结构及已验收基线复核完成；完整 CI 46139876328 success |
| D01-A | 只读核心链路审计；遗留引用未穷尽 |
| D01-B | 独立节点 ZIP 退役子项实施，修复提交完整 CI 46142186044 success；剩余缓存/旧接收器未收敛 |
| D01-C | 三范围统一导出已实施；完整 CI 46143262439 success |
| D01-D1 | 旧批量 ZIP 打包器退役；完整 CI 46144656958 success |
| D01-D2 | 旧节点检查器四个专属组件退役；完整 CI 46145903809 success |
| D01-D3 | 用户专项授权 S0 节点旧广播及重复缓存退役；完整 CI 46147357411 success |
| D01-D4 | 扩展全仓引用及专项回归；完整 CI 46148339153 success |
| D01-E | 工程验收通过；真机未执行；候选问题保留 |

## G01-F 复核及验收证据

- G01-A 前基线 a61a7cf736a5e98d98b1325f7a244865e59b8805 与 G01-E HEAD 完整未截断 tree 比较：925 → 936 blob；Git compare 5 commits ahead、0 behind、50 renamed / 11 added / 10 modified（Git rename 为相似性分类）。仅两份非 Markdown 差异：G01-A 新增文档扫描器、G01-E 原 R01 测试追加；778 个原源码/规范/冻结清单/CI/Gradle 等保护范围文件 blob 一致，436 个物理 main Kotlin 文件不变。没有生产源码、业务测试、构建及工作流变更。
- AGENTS 旧 blob e0879a754be35699d0cc8741caa4e31cccd1aa1b、新 blob edb31ea66ae4ff5f6fd8aea0dd3b347c7cf8352f；原全文 7238 bytes 为新全文 9563 bytes 的完整前缀。十份规则 blob 与原 R01 一致；R01 原清单 033bb92c5bc369ba7d7e315ac11fd3bfc9b513a7，INTEGRITY.json 718949976c8ec98598f247fdd5d854e815101c03 均未变。现有 R01 精确迁移保留全部旧测试，新增三项结构/逆向验证。
- 归档索引 53 项逐一比对：52 项原 blob 完全一致，旧 ARCHITECTURE.original.md 的 7 处链接反向恢复后全文与原文完全一致。重点检查 AGENTS、三份治理文档、归档索引 218 处仓库内部路径链接，无缺失目标；全仓词法扫描不证明外部 URL、锚点或动态路径有效。
- [G01-E 架构 job 140956354191](https://github.com/ttiaogou/FRDM/actions/runs/46137618668/job/140956354191)：216 Python tests、三项新增测试均 ok、ARCHITECTURE CHECK PASSED；936 tracked / 934 text / 2 PNG / 110 文档及配套 / 0 链接异常候选。Unit tests and reports、Build Freedom debug APK、Build OCR plugin debug APK、CodeQL 均 completed/success。
- [G01-E APK job 140956846775](https://github.com/ttiaogou/FRDM/actions/runs/46137618668/job/140956846775) 实际日志三次 BUILD SUCCESSFUL，R09F_APK_SIGNING_PAIR_VERIFIED SHA256=716ffba13bbb5019717d9eecfc21b793353005138a31ea1cdbafe607954b7220。普通、精简、OCR 工件均存在且查询时未过期；为同 run debug 配套，不是长期正式签名合同。
- 台账 DOC-007/008 依据 G01-E 完整 CI 与 G01-F 实际复审关闭；其余 R09G-G01～09 及 GOV-001 保留原分类。职责表 A/B/C 不改变；尚未穷尽逐方法状态读写、动态调用图及全仓语义去重，不将结构验证当作全部 AI 合规或设备通过。用户延期真机 F01–F12 仍有效。
- 此为治理工程基础设施验收，不是新增生产架构，不是对任何历史候选代码的删除授权。历史索引见 [归档](../archive/README.md)。

## D01-B 本轮证据

- 基线 S0 Service blob 2ee39d722c21947e1a73305ec8559e1f0226cdc8；其旧高亮接收器仍读取 LatestAccessibilityNodeDump。禁止为清理缓存而擅改 S0。
- MainActivity 7e4148b1006924f66b11308f394b7752279f0984 → 94a8c122f60d52f24d59b4edb96d212a7d6a295d；LatestAccessibilityNodeDump 0373e7e20e2d921aebb2559fe910a6c7aed22c67 → 2d636faa98ed11fdecae133692ab3b4ff720905e。两文件均仅删 70 行，精确逆向重建原文。新检测 [D01-B](https://github.com/ttiaogou/FRDM/blob/1c8674fecf14b68ba09c9783f2201a03e156477d/tools/architecture/test_pp_d01b_node_zip_retirement.py) 保留原 R08-D 历史逆向，R00/R01 追加准确 S1/证据 pin，未删减原断言。
- 保留现有运行诊断、归档导出、可视化布局保存、自动监控摘要及缓存读写；D01-C 未施工。无本地 Gradle/真机结果；新提交 CI 状态以后续实际 Actions 为准。

## D01-B CI 修复证据

- [CI 46140766984](https://github.com/ttiaogou/FRDM/actions/runs/46140766984) 对 6dc090025ab32234804efe415b6f7bf295416056 completed/failure：架构及资源、Freedom APK、OCR APK、CodeQL 均 success；[单测 job 140966463064](https://github.com/ttiaogou/FRDM/actions/runs/46140766984/job/140966463064) App 961 项中 1 项失败，FloatingWindowLifecycleBoundaryTest.runRecordsZipExportRemainsIndependentOfTheFloatingWindow 第 106 行仍要求已授权退役的 launchNodeDumpExport() 存在。
- 仅把旧存在性断言迁移为禁止入口及方法存在，更新 logExport 方法截取边界；原有悬浮生命周期、保存、回读、清理及其他断言不变。原测试 blob b7e725a22c349128aa720bf32fa8e13f95336ca9 → 9dc38c8285e88d2d30f033f414f46b7111e6eab2；R01 保留原清单并追加精确新 pin 与逆向重建检查。生产源码不变，新 CI 待验证。

## D01-C 本轮证据

- MainActivity 94a8c122f60d52f24d59b4edb96d212a7d6a295d → 099ca52fb0d6dcf1ae9d394fa624725f5d233a3c；综合范围默认全部已封存样本，选择等待封存时复用原确认、轮询，保留原归档选择路径。诊断、归档、综合共用 createExportBundle、SAF、回读和保护性清理；未改请求码及保存事务。
- SessionSampleArchiveManager 7840a6f0f279bd4b6f33bc6814c6e053eed059ae → c1527cfb178dffd2b429924f0a245cb6327edde3；只修正关联历史报告兼容条件，排除 active/finalizing、未关联历史封存要求与删除授权不变。
- [D01-C 精确迁移测试](https://github.com/ttiaogou/FRDM/blob/1c8674fecf14b68ba09c9783f2201a03e156477d/tools/architecture/test_pp_d01c_combined_export_migration.py) 接入原 R00/R01/D01-B/R08-D 历史链；[组合导出测试](../../app/src/test/java/com/freedom/ui/logs/D01cCombinedExportTest.kt) 覆盖双样本共享关联诊断、未封存、旧关联与未关联历史、独立异常、无样本情形、清理保护。新 CI 待验证，未本地构建/真机测试。

## D01-D1 本轮证据

- 基线 2f5a7a4aa0325cf14cc1163ffc280f56d8d2122a；[CI 46143262439](https://github.com/ttiaogou/FRDM/actions/runs/46143262439) 五个 job 全部 success。分批扫描同一 Git Tree 中 App main 239 个 Kotlin/Java/XML/AIDL/JSON/properties 文件，旧方法仅自身定义，明确已见两处单测调用；不将词法扫描冒充全仓动态调用分析。
- SessionSampleArchiveManager c1527cfb178dffd2b429924f0a245cb6327edde3 → f64aa840ffb36e8ae9a679af9bbcb2af7fc1efe5，精确删除旧方法 61 行；现行 createExportBundle、cleanupAfterVerifiedExport、源指纹与封存保护逐字节不变。
- SessionSampleArchiveManagerTest 755a8f1aa7c51037e3c1036223ea9e733d313423 → efbc15dfc2c46e3c976caa10270e07c34aa2fa25；旧多归档隔离、内容和源保护迁移至当前 samples/runId 结构，旧至少两条限制退役，验证单条有效及空选择无诊断拒绝。新增 [D01-D1 精确迁移与全模块引用门禁](https://github.com/ttiaogou/FRDM/blob/1c8674fecf14b68ba09c9783f2201a03e156477d/tools/architecture/test_pp_d01d1_batch_packager_retirement.py)，串接 D01-C 历史逆向，原清单及 S0 不变。新 CI 待验，无本地 Gradle/真机结果。

## D01-D2 本轮证据

- 基线 080fcd17a43f919898435a720806b1d9b8440cb4；[CI 46144656958](https://github.com/ttiaogou/FRDM/actions/runs/46144656958) 五个 job 全部 success。接续 D01-D 首段 App 112 个文件引用扫描，对 D01-D1 基线其余 127 个 App main 文件扫描；四个候选标识仅在四个专属文件自身/组内出现，未声称穷尽动态调用。
- 退役 S1 旧检查器文件及 blob：NodeInspectorDialog.kt 4ed1964e5f932df8ce3a02c72821e7e801f0d648；NodeInspectorBoundsMap.kt ab0dff47ab04ea956eede8d2ba9345177f577629；NodeInspectorTextFormatter.kt a6c7dbb92e20257fc41ad774ea6a4519a8d7b631；NodeCapturePresentationPort.kt dcea2c8aefabbd712435273a9262fcd51ec75f2d。原 manifest 与 S0 不变，R00 校验旧 pin、精确缺失与其它全部源码；新增 [D01-D2 检测](https://github.com/ttiaogou/FRDM/blob/1c8674fecf14b68ba09c9783f2201a03e156477d/tools/architecture/test_pp_d01d2_legacy_inspector_retirement.py)。
- AccessibilityInspectorPipelineBoundaryTest 14aa980f91bd9478b45b95790593439bd27167aa → 8acfe58fc2d9d9f6f6d6e0958a794c8b4b0e8bbb；只迁移旧 Activity 两项展示测试，逆向可恢复原文件，剩余 Service/窗口/预算/触摸/隐私测试原文不变。现行浮动搜索同步计算，旧 Activity 的 160ms 独立 executor 契约不再适用；不宣称性能等价、不改动现行搜索，后续独立性能评估。现行悬浮可视化、归档、Service、缓存、监控及共享 core 工具均未修改。新 CI 待验，无本地 Gradle/真机结果。

## D01-D3 本轮证据

- 基线 880aed8170612c9947caeca18e94301c9c8c089f；[CI 46145903809](https://github.com/ttiaogou/FRDM/actions/runs/46145903809) completed/success。接续 App main 235 文件引用扫描，旧四广播无其他发送者；仅作用于已授权节点旧链路，不将词法扫描等同动态可达性全证明。
- S0 FreedomAccessibilityService 2ee39d722c21947e1a73305ec8559e1f0226cdc8 → 22d1c7743405d93be4f89013c927bc6f74ba5c0f，精确删除旧手动 receiver、两个旧高亮处理器、旧分支/注册/缓存引用及专属 imports/getter；原 manifest 不改、其余 75 个 S0 pin 不改。保留现行三个广播、统一事件入口、生命周期及手势校准。
- MonitorActions 7178c1ab450d2f907654ca99b18074380b85d4ce → 33ba225388dd5db5cfc82fcbec2cb8d056c27ce9；AppCompositionRoot 0aed30d8527e25c3ac9d732b194a1f9aaf145b6f → 2611f7d457dbff02c2c4aef116714b86dfa8c7ef；MomoSocialAdapter e92cb4a3348146fa055fd3aa2b6abda2dac80824 → 8af64ca8d467e4d1eea9e8b2a7cdd411b2cee95f；AccessibilityTreePreviewUseCase 0ae9544e71ac944c2090b643ea755ddfedfe6f27 → ea7326f8099a31a976ead6904155fe63f37fc3e7。旧缓存 2d636faa98ed11fdecae133692ab3b4ff720905e 完整退役；监控运行门禁、350ms 防抖、串行扫描及结构化摘要原行为保留；归档记录原文不改。
- 新增 [D01-D3 精确迁移检测](https://github.com/ttiaogou/FRDM/blob/1c8674fecf14b68ba09c9783f2201a03e156477d/tools/architecture/test_pp_d01d3_legacy_node_cache_retirement.py)，八个修改的生产/单测源码可逆向恢复；历史缓存内容仅在测试证据中保留，继续串接 D01-B、D01-D2、R05-H、R08-F 旧逆向。原安全断言仍作用于现行链路或历史精确证据，不把旧单节点重新定位机制宣称为现行功能。完整新 CI 待验，无本地 Gradle/真机结果。

## D01-D4 本轮证据

- 8b51829fd256af52559bfba5c0549dc80a05c028 对应 CI 46147357411，五个 job 全部 success，233 项 Python 测试，D01-B/C/D1/D2/D3 16 项专项及 R00/R01 冻结门禁全部通过。Git Tree 937 个 tracked 文件，459 个 main 源码及文本资源（app 234、business 118、core 58、gesture 21、ocr-plugin-api 11、ocr-plugin 17）。已有门禁覆盖各自范围，不将全部 tracked 文件宣称为已逐个读取。
- 新增 [D01-D4 全仓引用及专项回归](https://github.com/ttiaogou/FRDM/blob/1c8674fecf14b68ba09c9783f2201a03e156477d/tools/architecture/test_pp_d01d4_node_export_reference_regression.py)，基于 git ls-files 检查运行源码、构建配置、旧广播字面量/参数、旧组件测试 import；保留历史证据及合法负向断言。检查三范围唯一打包、回读再清理、源数据保护、节点职责、窗口变化及生命周期；输出共享候选引用，不禁止合理使用。新 CI 待验，无本地 Gradle 或真机结果。
- D01-013/014 新增候选：可视化失败分支保留当前快照的契约需决议；共享类型/工具引用待新门禁输出及语义核验。生产源码未改。D01-001～012 仍待真机，历史状态原样保留。

## D01-E 最终集成验收证据

- PP de167db5ca40c4b12dd12b541229b88434a52586 对应 [CI 46148339153](https://github.com/ttiaogou/FRDM/actions/runs/46148339153) completed/success，Architecture 140989188803、Unit 140989567134、Freedom APK 140989567094、OCR APK 140989567207、CodeQL 140989567126 全部成功。实际日志：237 Python tests（D01 专项 20 项），R00/R01 通过；新增扫描 runtime/config=476、test-source=279、tracked=938，通过其限定词法覆盖及负向检测。并非全仓动态调用穷尽。
- 与 D01-A 基线 285c3d123d533e26aa68f3d2fab5d5b968329504 比较，两棵完整 Git Tree 未截断，7 commits ahead/0 behind，32 个文件变化（新增7、删除5、修改20）；生产涉及12文件，新增97行、删除1684行、净减1587行，含 D01-C 新功能；不是前述仅清理阶段的累计净减数。原 R00/R01 manifest、AGENTS、android-build workflow 原 blob 不变；S0 唯一获授权 Service 迁移受精确 pin 及逆向保护。
- 三范围入口共享 MainActivity 唯一导出事务，SessionSampleArchiveManager 唯一打包/回读校验/保护性清理；GlobalNodeLayoutVisualizationUseCase 实时快照、自动 MonitorStore 结构摘要、MomoChatSampleNodeTreeStore 历史证据各自独立。D01-001～012 工程通过但 VERIFY_PENDING；D01-013 可视化失败仍保留快照待契约/设备复核；D01-014 NodeCaptureSource 仍供 NodeInspectorValidationReport 使用，planner 仅见定义/单测，独立审计；NodeTargetResolver/NodeTreeIndex 有有效生产引用，保留。
- CI APK 工件：[普通版](https://github.com/ttiaogou/FRDM/actions/runs/46148339153/artifacts/15264847619)、[精简版](https://github.com/ttiaogou/FRDM/actions/runs/46148339153/artifacts/15264986392)、[配套 OCR](https://github.com/ttiaogou/FRDM/actions/runs/46148339153/artifacts/15264877229)、[测试报告](https://github.com/ttiaogou/FRDM/actions/runs/46148339153/artifacts/15265175016)，复核时均未过期；构建日志签名配对验证通过。未实际下载/安装工件或执行本地 Gradle/adb；不得把 CI 签名门禁等同设备验签。

### D01-E 真机专项清单（全部 NOT_RUN）

使用同一 CI 的配套 APK、授权测试设备/账号及脱敏样本。先备份需要保留的数据：导出成功回读后会清理符合条件的源数据。记录 APK/系统/目标应用版本、设备/时间、runId、实际操作、脱敏 ZIP 清单及日志；不要上传原始会话正文。

| 编号 | 场景 | 预期 | 状态 |
|---|---|---|---|
| E01 | 普通版及配套 OCR 安装、授权、绑定；精简版单独复测 | 服务/悬浮窗、OCR 正常 | NOT_RUN |
| E02 | 主界面及悬浮采集与导出 | 三范围一致，综合默认，独立节点 ZIP 不再出现 | NOT_RUN |
| E03 | 实时节点边界、层级、多窗口、搜索与布局保存 | 只读当前目标，JSON 不含文本/描述；检查同步搜索响应 | NOT_RUN |
| E04 | 页面/目标切换、清除、中断/断连；无可见边界及浮层附加失败 | 正常生命周期清空旧快照；失败后层级留存行为记录供 D01-013 决议 | NOT_RUN |
| E05 | 动态浏览与停止 | 自动预览摘要、调度停止及业务隔离，无旧缓存入口 | NOT_RUN |
| E06 | 正常采集封存、完整采集归档 ZIP | 历史节点、样本、截图/OCR及关联诊断按实际采集存在，运行 ID 隔离 | NOT_RUN |
| E07 | 仅运行诊断 ZIP | 日志、已封存诊断和异常证据，不复制活动目录或停止任务 | NOT_RUN |
| E08 | 综合 ZIP（空样本、多样本、活动采集） | 已封存全量、关联历史兼容、证据去重；当前采集需明确停止并完成封存或仅导出已有封存 | NOT_RUN |
| E09 | SAF 取消、保存失败、回读失败 | 原始数据保留，失败提示明确 | NOT_RUN |
| E10 | 成功回读及清理 | 只清理校验且符合资格的已导出源；保留活动、变化、被引用数据及新日志，业务运行不受意外影响 | NOT_RUN |

真机状态需由实际设备证据更新；原 R09-F F01–F12 不被此专项替代。当前记录提交不自引用 SHA/CI，也不为记录其成功反复制造提交。

## D01-F 本轮证据

- 施工初始 R10-B fa6c3b76d23e237d4c79eb1d2ccfef8776f18b68，[CI 46153406059](https://github.com/ttiaogou/FRDM/actions/runs/46153406059) 五项全部 success。提交前 PP 前进 R11-A/B，最终基线 04d704ef6137465f23c46768fe1fb5d4274e850a，[CI 46155874225](https://github.com/ttiaogou/FRDM/actions/runs/46155874225) 初查运行中。完整 tree 重新核对并保留 R11 变更及历史证据。用户截图显示三个按钮；授权唯一综合入口。
- MainActivity 099ca52fb0d6dcf1ae9d394fa624725f5d233a3c → 775008a3cc80927a913e569aa438c8e038dbad59；LogRecordsDialog cc26e51c6a2fb3788359b189ca23f979e1371f4f → 468cbf7f53b5cd88fed715847b09392d25fbabae。仅删独立诊断/归档按钮、launchLogExport、showArchiveExportActions、showSessionSampleArchiveExportPicker、confirmSessionSampleExport（含专属对话框），移除旧 picker 默认回调并更新封存提示。综合导出仍明确 includeAllDiagnostics=true、最近展示日志及全部已封存样本；有活动采集时保留仅导出已封存/确认停止并等待封存两种操作，不停止任务的默认选择不变。底层打包/回读/清理、诊断 writer、异常节点证据、布局保存及节点可视化不改。
- [D01-F 精确迁移与单入口检测](https://github.com/ttiaogou/FRDM/blob/1c8674fecf14b68ba09c9783f2201a03e156477d/tools/architecture/test_pp_d01f_single_export_entry.py)；原 D01-B/C/D4、R08-D 历史逆向继续核验，Kotlin 浮窗两个测试文件迁移过期 UI 契约；原 S0 与冻结清单不改。新 CI 待验，无本地 Gradle 或真机验收。
- E02 现行预期改为主界面/悬浮入口均仅一个综合导出按钮。原 E06/E07 独立导出入口已退役，改为验证综合 ZIP 中对应采集/诊断子目录及内容；E08–E10 仍按原安全约束。保留 R11-A/B 最新真机证据及待验证项。

## 接续维护

- 每次获授权施工先读现行规范、[职责表](RESPONSIBILITY_MAP.md)、[台账](AUDIT_REGISTER.md) 和本检查点，核实实际 PP HEAD；只读或禁止写入任务不擅自维护文件。
- 更新真实受影响职责/问题及证据；如无职责或问题变化，不强制改写对应文档。检查点在下一次获授权任务核实前一提交实际 CI 后更新；不把未知结果填 PASS、不为追写结果反复触发无意义提交。
- 继续复用原有架构和业务测试。现有治理结构门禁保护编号、记录及导航，不证明所有业务无重复。GOV-001 与 R09-G 候选按独立授权逐项处理；F01–F12 设备结果仅在有实际证据后更新。

## M01-E2 详情页主动搜索恢复覆盖

- 审计基线 PP b5d8452eb7368fe722f31d82520178ff9156b2df；完整 CI [46175350805](https://github.com/ttiaogou/FRDM/actions/runs/46175350805) success，同提交 46178218023 cancelled。设备日志显示恢复型详情页身份采集前无可见消息头像，原 M01-E 被身份准入及恢复排除条件阻断。
- 复用 AiReplyObservationRuntime 和 ChatMessageReadCoordinator；既有选中会话、检查点无发送请求的恢复会话、已确认的列表到详情恢复绑定共享搜索。仅搜索结构探针单独复核新鲜窗口、页面、代次与租约；普通消息读取/OCR/草稿/历史/发送准入保持原验证。保留原单次搜索、手势、页面指纹；不增加人工进入适配。存在已登记 replyRequestKey 或活动发送、资料页事务时不搜索。
- 新专项回归验证恢复时先搜索再定位头像、身份未确认时不采集样本/OCR、不推进检查点；原 M01-E 历史逆向及精确冻结保留。CI、APK 和设备回归本次提交后待实际验证；不宣称本地构建。

## L09 招呼入口方位连续性修复

- PP 基线 9118d4b5a52abff536317f96467f0348a9a39554，CI 46178880275 已全部成功。用户真机报告私聊配额完成后招呼入口搜索朝错误方向；已有位置被 MOVEMENT_UNPROVEN 降为 UNKNOWN，旧搜索默认向列表末尾。
- 现有位置 owner 区分实时方位与最近确认的搜索侧，弱观察或重排不抹掉侧向提示，可靠新观察覆盖；真实 VISIBLE 仅当前使用，跨普通列表 surface 或运行结束清理提示。UNKNOWN 无提示时先向列表顶部，原物理边界双样本、反向、租约、点击门禁、手势与发送逻辑保持。日志新增 observedPosition/searchPosition/hintSource。
- 原始冻结清单保留，精确逆向串接历史门禁；专项单测新增返回重排、旧侧保留、新方向覆盖、歧义、运行/页面隔离及原双向边界回归。新提交 CI 和真机待验证，不宣称本地构建。

- L09 CI 接续：PP 3107d86736d2e329679d6911b0361f6c13fff271 的 [46180475294](https://github.com/ttiaogou/FRDM/actions/runs/46180475294) 架构测试 260 项中 1 项失败，M02 直接校验 M01-E 时期 adapter 哈希未先逆向 L09；后续构建未执行。仅将该历史哈希断言接入现有精确 L09 inverse，并更新 R01 对应测试 pin；全部原 M02 逆向、现场身份/采集断言及变异拒绝保留。生产源码不变，新 CI 待验证。

## L09-B 招呼入口点击可靠性与恢复

- 基线 PP d40505ec658f1fd1f63ee18a181f61828b252c06，完整 CI 46180870257 success。真机 03:33:36.445 UNKNOWN_WRITE_HOLD，03:33:37.590 已预留入口点击，延迟中仍滚动，03:33:38.042 REJECTED；旧导航 reset 后被独立私聊路由接管。实际拒绝位于授权门禁还是平台未能由旧分类唯一证明。
- 复用导航 phase、原稳定采样间隔、原写入授权预检/最终授权、Android READY 与唯一 Gesture API；入口新鲜稳定证据、真实派发前精确目标复核、请求 ID 和代次终态、未派发不消耗冷却、实际完成/取消后核验源页面，暂时 UNKNOWN 只读恢复。仅入口期共享普通列表路由，非入口业务门禁不改。位置记忆与双向搜索控制器、物理边界算法、指纹及手势配置未改；暧昧/不完整入口证据等待而非滑过。新增联合导航/写权回归、业务路由回归、精确历史逆向。新 CI/APK/真机待核验。

## L10-A 私聊边界证据

- 17a443a049af28f3f0ac1056b1cf966d72fc99c8 完整 CI 46186752602 success。044721-403 seq879/886/888/892/902；当前视口 4 个 READ 私聊及末尾裁剪系统行，未记录向下搜索，后续直接顶部复核及 TRAVERSAL_EXHAUSTED。导出无集合总行数/方向字段，不能独立确认遗漏未读。
- 复用 OWN-09 现有 owner、collection evidence、定位和双快照；仅已知非完整顶部不得建立空扫描原点。无未读前缀时保留下方搜索义务；已确认物理边界后仍可从下至上返回，正常中间已读边界/已有未读处理路径保持；旧空检查点在已知部分顶部补证，保留业务账本。无新持久化字段。
- 新增六个业务组件测试，R08-C 旧逆向先精确复原原 owner，R00/R01 原清单、既有检测及 CI 配置保持。当前无本地 checkout 或本地 Gradle 验证，CI/APK/真机以实际结果为准。卡片及配额另批处理。

## L10-B 招呼入口卡片证据

- 第一批 PP 8684459c186310d154ee89900b3c0312f89e3238 完整 CI 46191671752 success，APK 均已上传，真机仍待验。044609-018 seq1121/1138/1146/1163/1164/1166：列表宿主→卡片后统一恢复只接受最终列表，形成只读等待；044721-403 seq970/971 同类。卡片现有目标策略及稳定性判定仍是唯一点击能力。
- 新增仅限原入口导航阶段的只读证据投影，复用已有精确 close_container/“列表”政策、当前窗口和原卡片 windowIdentity。入口过渡只读等待沿用原期限，不将宿主认作最终列表，不将卡片证据用于私聊到招呼跨任务接管。原列表 recovery fingerprint 和匹配算法保持。
- 同任务已有招呼恢复复用原 verifier 和两次新样本、Android READY、租约与恢复确认；确认前复查卡片证据，再续接原导航阶段，下一份新快照才允许原 adapter 安全点击。旧发送/草稿、外部窗口、无阶段证据均不准入；进程重建阶段丢失场景不扩展。新增四项 runtime 组合测试和精确历史逆向，未删除旧断言。完整 CI/APK 及真机结果以实际运行记录为准。

- L10-B CI 接续：9696598a85d82963efa12ad67ead3ad099240712 的 [46231646902](https://github.com/ttiaogou/FRDM/actions/runs/46231646902) 仅历史 R08-G 接口计数断言失败（43 vs 44）；APK/单测未执行。保留原 43 方法及精确逆向，显式要求唯一新增只读接口且默认 null，新增变异拒绝，R01 精确登记；生产代码不变。

## L10-C 两人配额与跨任务循环

- PP 8f838c9a828ef38353167fb78b2e3da70c650a91 完整 CI 46231850118 success。044609-018 seq251/955/1058 真实详情准入发送及返回无 PRIVATE COUNT；源码原配额准入明确排除 observedBusinessAdmitted。044721-403 seq520/815/817 招呼配额 1/2、2/2 及安全交接正常，seq847 private=null 后 seq902 私聊报告耗尽；前两批修复后真机未验。
- OWN-12 现有 quota 区分 slice 内稳定参与者与 run 内唯一收据；已 ready 收据禁止覆盖；既有 owner 与 runtime 调用链保留。独立验证的详情续接 AI 确认发送进入相同 pending→checkpoint ready→已确认列表计数；OCR、UNKNOWN、手动打开本身、恢复子事务本身均不计。缺平台身份的既有已准入行沿用稳定会话键，不作跨会话身份猜测。
- 发送控制未决不允许配额交接；非配额交接先处理已 ready 收据；满额的私聊通过真实招呼接管才退休旧 slice，部分信用在异常接管保留，原双任务检查点及租约安全门禁不变。新增四项 runtime/owner 测试，强化原详情端到端回归；精确逆向复原 L10-B/R07-G，未删旧断言。无新 owner/持久化契约；进程重启或未完成子事务不能从旧账本猜测 quota。完整 CI、APK 及真机结果以实际记录为准。

L10-003 CI 接续：PP 722d4401a7f1d06b0497f9f6456b4e28404be27c 的 CI 46233519568 架构与资源门禁、独立 OCR APK 成功，business 1022 项中 1 项失败（r04cObservedVisitPersistsExactRequestBeforeSharedDraftAndConfirmation，行 4142，配额预期 1 实际 0）。新增模拟返回 snapshot 的短 Activity 与真实行 WindowRef 完整 Activity 不同、snapshot 代次 3 与行代次 1 不同，违反原 Android READY/当前窗口一致性门禁；仅将 fixture Activity/行代次与同一返回窗口对齐并补失败日志，原计数、收据、去重断言保留。精确逆向及 R01 登记，生产代码与其他断言不变；新 CI/真机待验。

L10-003 第二次 CI 接续：PP 66aa463c06f9a8f3c1f2b5716fdca9d58c07a41d CI 46234163628 架构、Freedom/OCR APK、CodeQL success；business 1022 项中 1 项失败，r04c 同一断言。日志明确显示 RECEIPT_RETAINED、INBOX_RECOVERY_VERIFIED、Android READY/双快照/UI操作权通过，随后原启动工作区 RECOVERY_REVERIFY、INBOX_ALREADY_VISIBLE，测试仅直接调用 runFullInspection，没有执行 AiReplyStartupReadinessCoordinator 所有的两次 300ms 新鲜稳定采样任务。修正测试驱动为实际执行既有 FakeScheduler 回调，新增恢复后仍 0/收据 ready、第二份稳定证据后仍 0、三份确认先于计数的断言；原计数及去重断言均保留，生产源码、门禁、参数不变。新 CI/真机待验；L10-003 VERIFY_PENDING。

L10-001/002/003 与消息拦截真机正向验收（2026-11-29）：PP 工程基线 61e8908b13c85ba21094568ba6033fb0084f292f，CI 46235033517 完整 success。用户确认两份正常运行：150454-430（私聊 2→招呼 2→私聊 2→再进入招呼列表；含一次视觉延期不计配额），150757-156（文本发送→消息拦截，拒绝/取消后自主恢复→开关 ON→原聊天→列表→1/2）。建立 [永久行为基线](DEVICE-ACCEPTED-BEHAVIOR-20261129.md)，按真实事件序号和测试映射固化，强化真实 runtime 多轮计数/转交轨迹，新增拦截 policy/操作权与拦截-only runtime/账本/返回配额组合测试；全部旧断言、生产源码、CI 及规则原文保留。原始 ZIP 不入库。设备 APK SHA 未记录，未覆盖实际 Android 完整重放或历史所有异常分支；保留各原问题 VERIFY_PENDING 的其余待验边界，不能以本次成功抹除历史限制。新测试 CI 待验。

## BGP-01 首批业务回归保护治理规范（2026-11-29）

- 施工前确认仓库 `ttiaogou/FRDM`、唯一授权分支 `PP`，reviewed HEAD `1613509325f600bb40f69bb33d3b550ee1245055`、tree `4a2afc550c52c22802afb1045fa0ffb903c0d4ee`；通过 GitHub 远端 tree 及 commits 审计，本轮无本地 checkout，不能声称已执行本地 `git status`。
- 实际审计现行 AGENTS §0/导航、按需规则、统一无障碍入口、RunSessionCoordinator/PageObservationCoordinator、业务 owner、既有 R02 测试和 2026-11-29 用户验收基线；未改运行时链路。
- 新增 `docs/audits/BUSINESS-REGRESSION-PROTECTION-POLICY.md`，在 `README.md` 接入施工阅读导航，更新本检查点；`AGENTS.md` 保持原精确冻结字节不变，不修改旧验收轨迹、测试、手势、业务算法、页面指纹、安全断言或 CI 配置。
- 已识别的门禁风险：`build-freedom-apk` 当前只依赖 `arch-guard`，未串行依赖 `test`，因此单测失败仍可能上传 APK；本批仅记载，留待明确的门禁建设批处理，禁止宣称已修好。
- 首次 CI `46238222781` 的架构 job 因新增 AGENTS 导航违反原 R01/G01-E 的字节精确保护而失败（2 项）；本次接续恢复 AGENTS 原 blob 并改在 README 导航，不修改测试/哈希规则，不降级断言。最终 CI、APK 和真机结果须在接续提交后另核实。2026-11-29 的验收来源与测试映射仍以既有 `DEVICE-ACCEPTED-BEHAVIOR-20261129.md` 为准；设备 APK SHA 未知不伪报。

### BGP-01 授权入口迁移

- 用户明确批准由 AGENTS.md 唯一施工入口强制接入，撤销 README 新增入口；前次完整 CI 46238396833 已通过。
- 施工前 HEAD 2c12f8f2a7247fe7bb0e8c30a0f67a5513a52d71；原 AGENTS 9563 bytes / edb31ea66ae4ff5f6fd8aea0dd3b347c7cf8352f 保持完整前缀；新全文 10337 bytes / 7f6ab1cfbc5f5b54de2c8c4e0e2dd1638774bcdd。R01 原清单不变，精确迁移及反向测试保留，新增截断旧前缀的拒绝验证。
- 仅修改入口、规范引用、检查点及对应冻结测试；不改生产代码、原验收证据或 CI 配置。新 CI 与 APK 待实际核验。


## AI 运行观测系统 D01-A — 2026-11-29 新专项审计

- **基线**：`ttiaogou/FRDM` / `PP`，施工前 HEAD `24fdac0ea63f5b4d1790c167cb1c1c62f91b60a4`，tree `a989f838a26506e2a4fe081618cfceb9317e7073`（GitHub recursive tree，未截断）；与历史节点导出 D01-A～F 不混淆。
- **当前任务/范围**：全仓采集、日志、诊断和异常入口的静态正反链路/owner/线程/资源/读写审计，整理 [专项报告](FRDM-PP-AI-OBS-D01-A-ENTRY-AUDIT.md)，在 AUDIT_REGISTER 追加 AIOBS-001～012；不改变任何生产、测试、手势、页面指纹、预算和现有架构。OWN-01/05/14/28/29/30/31/32 职责未改变，故职责表不作无证据重写。
- **已确认现状**：统一事件入口、channel 合并、Android Gateway 有界节点、截图 coordinator、业务样本、单 writer JSONL/多 lane/近期 ring/异常前后文/恢复事务/页面异常节点、历史保护与唯一综合导出均已实现；不重复搭建 manager。
- **候选/缺口**：channel 间读取复用、普通树 JSON/TXT/XML 多格式带来的写入成本、缺少双层关键/高频 ring、跨来源 observation 因果 ID、异常现场相位标注、队列满时证据完整性、各源总盘预算、线程耗时和隐私；均以报告的 CONFIRMED_SOURCE/CANDIDATE 划界。
- **回归保护**：现有 AGENTS §0、BGP-01、用户 2026-11-29 正向业务行为基线完整保留；不修改任何生产/测试/CI，未执行 Android 真机或长跑。
- **工作区核查**：GitHub API 读取 PP tree/远端 diff；**未执行本地 checkout/status**，因此不声称已验证本地工作区 clean。
- **下一阶段**：D01-B typed event contract，须经单独任务授权、按 R00/R01/业务测试进行回归；D01-C 因果 ID，D01-D 读取资源治理，D01-E ring/写入治理，均未实施。
- **本轮验证状态**：文档提交后按实际 GitHub Actions HEAD 更新口头交付；不为记录自引用 SHA 或 CI 未完成而再次修改文件触发循环。

## AI 运行观测系统 D01-B / B1 — 2026-11-29

- **安全基线**：仓库 `ttiaogou/FRDM`，授权分支 `PP`，施工前 HEAD `cdef1e4cc3b4085d99e70edbd8a6ddb48ea71a91`，tree `26a1cf7722751e473b90c50c3dfb1ad549e34e72`；GitHub API 直接提交，不使用本地 checkout，故本地 `git status` 未运行。
- **任务边界**：B1 仅统一现有 `RunDiagnosticEvent` 的 JSONL v2 事件字段名称/顺序和协议版本常量，属于现有 core 模型与 data codec 职责，不新增诊断入口、owner、业务/手势/页面操作；不提前施工 B2 内部事件转换、B3～B6、D01-C/D/E。
- **现状/兼容**：旧 codec 使用 `schemaVersion=2` 与 28 个固定 JSON 键；解码历史字段名并保留老的默认值、`LEGACY_INFERRED`/明确声明的 `PRODUCER_DECLARED`；`errorDetail` 仍独立预算持久化。只将 codec 原键引用换成 `RunDiagnosticEventSchema` 常量；输出字段顺序、值、null、脱敏和预算行为保持原状。
- **永久检测**：新增 core JUnit `RunDiagnosticEventSchemaTest` 保护 v2 28 字段、版本及声明级别/legacy provenance；新增 Python `test_pp_d01b1_diagnostic_event_schema.py` 证明 v2 编解码器/模型精确 SHA 及逆向。R00/R01 以原历史 SHA 为前驱新增精确后继 SHA；R08-E 原先的回退和故障注入断言保留，先逆向撤销 B1 替换再验证旧 R08 源码。
- **文件审查**：仅 core 模型、data codec、三项既有冻结回归、两项新增回归及本检查点；零删除，无业务、Android Service、Task/UI、持久存储预算、工作流配置变更。D01-A 的 AIOBS-001～012 与旧 D01-013/014、R09G 候选保留。
- **验证待填**：远端比较提交 diff、架构和全部 JUnit/CodeQL/Freedom+OCR APK 以本轮实际 Actions 结果核实；此静态记录不将尚未完成的 CI 或真机验收写为 PASS。下一步 B2 须独立授权。

## AI 运行观测系统 D01-B / B2–B6 — 2026-11-29

- **已核实分支/基线**：`ttiaogou/FRDM` 的 `PP`，HEAD `30a7e9d005b3c804de77d23b74a394aab8673a04`，tree `0031256688590b963ff40e56ec3bea7a7935e05e`；B1 完整 CI [46241703726](https://github.com/ttiaogou/FRDM/actions/runs/46241703726) success（架构、单测、CodeQL、Freedom/OCR APK）。仅通过远端 GitHub API 施工；本地 checkout/status 不适用，必须在交付时核实远端 diff/HEAD。
- **现行架构/作用域**：遵守 AGENTS 第 0 节、01/02/03/10、BGP-01、用户真机两人配额/招呼交替及拦截自动恢复黄金证据；`RunDiagnosticsManager` 继续为唯一事件转换/写入/生命周期 owner，`RunDiagnosticsPort` 契约与统一无障碍入口不动。不新增任何日志/事件 manager、状态机或调度通道。
- **B2 生产收敛**：原 `recordInput()` 与 `recordStructured()` 分别物化 `RunDiagnosticInput.toEvent()`，现改为同一 `recordTypedInput()` 完成当前 run 校验、单一序号分配、时钟取值、`toEvent()`、`recordInternal()`。双方保持原 `@Synchronized` 保护；`recordInput` 仍仅允许非 ERROR/FATAL 普通去重；`recordStructured` 仍仅允许 `result=DEDUPLICATED` 去重。
- **B3/B4 兼容**：`RunDiagnosticInput` 原有 `PRODUCER_DECLARED` 的 level 不从 message 二次推断；旧文本 `recordLog → RunLogBudgetPolicy.toEvent` 保留 `LEGACY_INFERRED`；JSONL v2 codec 保持 B1 完整源 hash `9e4d4c49d47295442956b206010327c3d5db234c`；独立 `errorDetail` 脱敏、字节配额及异步保存路径不变。无消息正文扩展采集、预算/写入语义变更。
- **B5 回归与旧保护**：新增 core JUnit 覆盖 INFO 包含“失败=0”、WARN/ERROR 与文字无关、ID/代次、脱敏、legacy 级别来源；新增架构测试严格逆向 B2 两处改动至旧 manager SHA，并验证 codec/legacy policy 原 SHA、原去重/异常存储/事件级别规则。R10-B 先严格逆向 B2 再运行原行级历史逆向；R00/R01 精确递进登记，历史断言保留。无测试删除/门禁豁免。
- **施工范围及待验**：仅 `RunDiagnosticsManager`、R10-B/R00/R01 保护、两项新增测试及本检查点；零删除。不提前执行 D01-C 因果字段、D01-D 读取共享或 D01-E 双层缓冲。CI 与 APK 必须以本轮 Actions 全部作业最终结果为准，真机/长期性能未在本轮运行。原 AIOBS-001～012 等候选不关闭。

## D02-A～F AI 异常证据索引增量实施 — 2026-11-29

- **施工确认**：仓库 `ttiaogou/FRDM`，仅授权 `PP`，基线 HEAD `f5a56b0e86a773e47192ea4cb63b343eece7c319`，tree `07acdcdb51f522888caa3fdf60de5b6cf1a62833`。GitHub API 远端提交，不宣称本地 git status clean；提交后以实际 HEAD/diff/CI 复核。
- **架构审计**：现有 OWN-01 无障碍回调只进 forwarder/pipeline/统一入口；OWN-30 的 RunDiagnosticsManager 是唯一诊断 owner，RunIncidentEvidencePolicy/RunIncidentEvidenceStore 已有旧警告过滤、最多 32 个 incident、30 秒前后文、独立 16 份节点异常证据、事务状态/合并、异常历史保留。SessionSampleArchiveManager 的原综合 ZIP 会递归复制已封存 diagnostics 目录；无需新 ZIP owner。
- **D02-A**：新增 core 的只读 `RunIncidentClassificationPolicy`，显式区分 NORMAL/RETRYABLE/CONTINUOUS_FAILURE/UNKNOWN/SEVERE/CRASH 以及取证级别；分类与实际业务恢复隔离，不改变既有 `triggerLevel()`、租约、退避或任务状态。
- **D02-B/D**：沿用已有 BEFORE/TRIGGER/AFTER 时间线、30 秒硬上限、事务首证/最新证/状态、重复签名与容量拒绝；封存时附加 AI 只读索引，业务线程不生成 ZIP。运行异常恢复时只整理可读的已有证据，缺失不伪造。
- **D02-C**：沿用现有结构化节点 JSON，追加摘要/带层级精简树/预算内原全树；新增采集时间、窗口/代次、回放阶段、时延、来源/关联状态。只有相同 task、window、generation 且时间窗内的证据才附 incidentId。没有真正 OCR/截图原件对应证明时一律 MISSING_NO_VERIFIED_LINK，不声称已经关联。observationId 为标明 DERIVED 的本地结构键，不是假装真实生产者 ID。
- **D02-E/F**：新增只读 `RunIncidentAiExport`，运行封存及上一进程中断恢复后生成 `ai_evidence/README_AI.md`、`manifest.json`、`environment.json`、`configuration.json`、`run_summary.json`、`incident_index.jsonl`、`timeline.jsonl`、`resource_metrics.jsonl`，在现有 incident 目录生成 `incident.json`、`decision_trace.jsonl`、`recovery_result.json`、`evidence.json`。仅索引既有 JSONL/JSON 证据，不复写大体积聊天/截图内容；任务/时间/运行/异常 filter 由只读 Selection 表达。没有生产者明确提供的决策规则、预期/下一动作，标记 NOT_EMITTED_BY_PRODUCER，不假造业务决策。新增内容仍由现有综合 ZIP 导出而非新入口。
- **验证与已知差距**：新增只读分类/core JUnit、选择器/app JUnit 和严格历史源码逆向/架构测试；原 R00/R01/R08-E/R10-B/D01-B2 逐级严格恢复，不删除/放宽旧保护。未改变原页面指纹、手势算法/节律、配额、消息拦截、未知恢复或既有 JSONL v2。尚未接入生产者宣告的 observationId/decisionRule/expectedResult/nextAction 或截图/OCR 的真实关联，不能将缺证据视为已采集；按原 AIOBS-004/005/010 保留候选，端到端真机复验未进行。CI/APK 结果以实际 Actions 终态为准，文档不预写 PASS。

## D02-R1～R6 收敛实施检查点 — 2026-11-29

- **分支安全**：本轮仅对 `ttiaogou/FRDM` 的 `PP` 分支施工，基线 HEAD `432d74d3d2c9dd39e48527ab48d8016a3259c169`，tree `419168da901fb363aae26335d79ab26d10cdd7e5`；没有本地 checkout，不宣称本地工作区清洁，最后使用 GitHub 远端 HEAD/diff/CIs 复核。
- **AGENTS 与边界**：沿用现有统一无障碍事件入口、诊断唯一 owner、原任务/页面/手势操作权及业务恢复状态机；不添加第二事件队列或第二调度器；黄金真机 BGP-01 配额、招呼、私聊交替保护不修改。源码文件与历史测试零删除。
- **R1**：`RunIncidentEvidenceStore.observe` 原 FIFO 写者上实时计算生产者事件类型、连续相同签名警告次数；按明确成功/恢复事件、不同签名或窗口过期重置。保留 `RunIncidentEvidencePolicy.triggerLevel` 原触发硬规则，UNKNOWN 优先于 ERROR 的证据分类；`capture.json` 附加 `diagnosticKind/captureTier/consecutiveFailures`，等级不改变业务恢复。
- **R2**：为现有开放异常窗口增加同一 `finishScheduler` 上的单一到期计划，实际封存仍回到原诊断 FIFO writer；窗口无后续事件也会结束。运行结束取消计时任务；原前文、触发与后文的预算、恢复证明和独立事务不变。
- **R3**：原聊天 OCR 生产者在既有截图回调及实际 OCR 回调上提供同一批次的 SHA256 不可逆标识；已有 sample 存储仅记录受限 basename，不复制图像或文字。事件走原 `RunDiagnosticsPort.recordInput`，源证据明确 `OCR_BATCH_HASH`。节点树仍为无文本 v1 JSON，观察 ID 为另一只读快照派生标识且标注 `DERIVED`，相同任务/窗口/代次/30 秒内才绑定 incident。按实际时间区分 AT_TRIGGER/POST_TRIGGER；缺乏真实关联的资料保持 MISSING，不允许以同窗口强行合并不同来源。原真实 OCR、截图算法、节奏、遮挡租约不变。
- **R4**：同签名异常继续在原 incident 目录累计，严重程度或连续失败升级写入预算内 `change_evidence.json`，最多一次同结构节点补采机会，仍受 16 份/128KiB 总预算约束。独立风暴容量不放宽。
- **R5**：在现有私聊未读证据不足和边缘未读阻断两个真实业务决策分支写入只读 `EVIDENCE_STATE_DECISION`；原决策、退避、缓存动作完全不动。AI 轨迹优先采用源头明确的 rule/expected/next，其他旧事件仍显示 `NOT_EMITTED_BY_PRODUCER`；因此本轮不代表所有业务状态机分支均已覆盖。
- **R6**：标准 AI JSON/JSONL 文件继续由原 `RunIncidentAiExport` 产生，并增加源文件 SHA256、被省略与无法解析的行数、真实 OCR/截图生产者回调引用及决策轨迹 meta。筛选调用 `writeSelectedRun` 必须向源运行目录外的目标目录输出，不会重写已封存运行；原综合 ZIP 不做新的业务权限授权。一个截图 basename 不等于已验证 ZIP 附件：标识中明确来源与存储位置。
- **验收局限**：缺少真机人工场景、完整跨所有状态机决策点的覆盖、真实 Node/截图库统一原生产者 observationId（节点源会清楚标 DERIVED）、POST_RECOVERY 现场全模态捕获和独立多条件 ZIP 的端到端样本。上述能力不可从编译/CI 通过推断为已满足原要求。需按 CI 实际结果列出未覆盖项，不得提前标为完全 PASS。

### D02-R6 多条件筛选回归复核

- PP 初始审计基线为 `991ed9e0d5066dcbda01cdb27f7089acaf1102e3`，交付基线已快进至 `93df5fc2357c846b364fc902650dc84f63e38de2`。既有 D02-R 生命周期、取证、决策和导出代码已在远端提交。
- 在既有导出测试中加入运行、时间、任务和异常的组合筛选，验证事件引用指向源文件，且封存目录内容逐字节保持一致。覆盖范围为筛选索引生成器，独立 ZIP 产出、真实多模态四阶段证据和 Android 真机验收仍待核验。本提交 CI 以对应 Actions 终态为准。
- 本地完整回归暴露 Android JVM 桩未实现 `org.json.JSONObject.put`，新增测试专用 JSON 实现后 D02-R 导出与生命周期专项 6 项通过。R00 校验精确登记构建配置旧、新哈希，生产依赖与既有断言保留。

### D02-R3/R5 导出证据复核

- PP 基线 `611fc0a1cf1b22d247c819dfc171509e9bf64159`。截图与 OCR 关联同时验证时间线关系和生产者批次。决策导出保留源事件类型、事件 ID、追踪 ID 和动作 ID，缺失字段保留为空。新增错批次及动作身份回归，保留原有历史逆向验证。
- 节点、截图和 OCR 同源采集、恢复后现场、无动作 ID 的分支及独立筛选 ZIP 仍待完成。完整 CI 以本次 Actions 终态为准，Android 真机未运行。

### D02-R3 恢复后节点证据分期

- PP 基线 `62475839321de096b7e7ea8e528a2009cc3f1c62`。已有节点快照仅在匹配既有任务、窗口、代次和异常时间窗，并严格晚于同事务的明确恢复终态时标为 `POST_RECOVERY`。恢复前后的相同结构各保留一份，继续使用原证据容量和历史逆向验证。
- 仅处理已有节点快照。自动触发恢复后截图与 OCR、三种证据的生产者级同源关联及 Android 真机验收仍待完成。

### D02-R3 截图回调来源核验

- PP 基线 `6d3a66eb3b8ebce5da29a72ae04ca7e9e3b074e2`。导出仅关联同批次、序号更早且捕获成功的唯一截图回调。候选缺失或重复时明确标记。附件文件名仅证明存在引用；在解包核验前不声明附件存在。
- 新增部分 OCR 失败、重复截图及迟到截图的回归。观察入口统一 ID、恢复后自动采集、真实附件核验和真机验收仍未完成。


### D02-C1 事务连续失败计数隔离（部分实施）

- PP 基线 `892574e49d4a6d80f4220b76d1ccb855fcf73ac4`。现有诊断 FIFO writer 内以明确 TransactionKey 独立记录有界连续失败计数，仅同事务明确终态清理；缺少可信事务身份的事件不累加。既有异常触发、业务恢复、窗口/手势门禁及采集预算不变。
- 增加交替事务、无关成功及真实恢复终态回归；保留精确历史逆向和冻结门禁。统一源头 observationId/incidentId、分类驱动实际取证及完整集成验收尚未实施；新 CI 待验证，真机未运行。

## BGP-02 复核记录

- 前一检查点字段（保留历史事实，不作为当前施工授权）：
- reviewedHead：61e8908b13c85ba21094568ba6033fb0084f292f
- reviewedTree：d92dd3689a74472066c04ff47b5c87eacfba9105
- 已验收工程基线：PP 61e8908b13c85ba21094568ba6033fb0084f292f；[完整 CI 46235033517](https://github.com/ttiaogou/FRDM/actions/runs/46235033517) completed/success
- 当前任务：2026-11-29 用户真机正向验收永久回归保护
- 当前状态：三批工程 CI 全通过；用户确认两份正常真机行为；永久回归新增测试 CI 待验
- 验证策略：既有保护全部保留；固定用户验收的业务结果与真实事件顺序；真实 runtime、账本、配额/租约、拦截策略和平台反馈组合测试；精确历史逆向和 R01 固化
- 台账：40 项：RETAINED 3、CANDIDATE 6、OPEN 1、LIMITATION 1、DEFERRED 1、CLOSED 8、VERIFY_PENDING 20
- 改动范围：仅 runtime 测试增量、新拦截策略与操作权组合测试、R01/L09-B 精确保护、用户验收契约及治理记录；生产源码/手势/页面指纹/安全门禁不变
- 下一阶段：核验新增回归完整 CI；未来每次相关改动须通过固定行为回归及相应真机复测，不重录预期
- 本次复核实际读取统一入口、Forwarder、Pipeline、PageObservationCoordinator、TaskCoordinator、UiOperationOwnershipCoordinator、RunSessionCoordinator、CompositionRoot 的相关源码及治理三表。无生产职责变更，不刷职责表；FRZ-001/002 已登记。
- 本地网络无法解析 GitHub，采用远端固定 tree/compare 施工；本地 Gradle 与真机未运行，CI 状态以实际 Actions 为准。

## BGP-03 复核记录

- 前一检查点字段保留：
- reviewedHead：f7bed00179aef8091e6794c9d40ca65507cd6fc1
- reviewedTree：0070db9ebe28d0b0fe682d8697a859f474c8461d
- 已验收工程基线：PP f7bed00179aef8091e6794c9d40ca65507cd6fc1；[完整 CI 46255846854](https://github.com/ttiaogou/FRDM/actions/runs/46255846854) completed/success
- 当前任务：BGP-02 冻结与施工文档适用范围复核
- 当前状态：规范澄清、原指纹和有效断言保留；当前提交 CI 待验；FRZ-001 机器门禁替代未完成
- 验证策略：精确保留 AGENTS 历史前缀、完整新指纹及原 R01 断言；现有生产文件、规则分片、测试与构建保护不变
- 台账：54 项：RETAINED 3、CANDIDATE 16、OPEN 4、LIMITATION 1、DEFERRED 1、CLOSED 8、VERIFY_PENDING 21
- 改动范围：仅 AGENTS、业务保护规范、R00/R01 历史适用说明、治理记录及 R01 文档精确迁移；不改生产源码或业务测试
- 下一阶段：核验当前提交完整 CI；对冻结维护负担逐项补足等价行为证据后迁移，不降低验证能力
- 远端 PP 97e1c043961db60d8638ae3b1d4b677092cbedac 完整 CI 46259778074 成功。现有生产、Kotlin 回归、原始清单及手势、安全逻辑未修改。本地网络无法解析 GitHub，未本地 Gradle 或设备验证；新 CI 待验。

## BGP-04 复核记录

- 上一轮 PP 96f7c87b5aa6b963798a17339b20ca17fed1d0ef CI 46262272694 的 architecture gate 已通过，OCR job 通过；Unit tests and reports 失败于 ArchitectureBoundaryTest.ciRunsTheArchitectureGateBeforeAndroidBuild，旧正则仅接受单个 needs，现修正为依赖集合并要求全部验证 job。账本映射按实际报告类名修正。
- 历史精确比对方法保留但不参与正常发现；不删除生产/真实业务回归，不更改运行逻辑。当前提交完整 CI/APK 与设备验收尚待实际核验。

## AI 运行观测与异常证据系统三批闭环验收 — 2026-11-29

- 当前验收基线：`ttiaogou/FRDM` / `PP` / `fe8a580f3f2ef00bd73de915fc8ef15b84ac8894`。
- 三批核心施工已完成：观测上下文与证据元数据、异常签名/分类/incident 生命周期/资源计量、统一 AI 导出协议。
- 唯一用户导出链路为 `showCollectionExportActions()` → `beginSessionSampleExport()` → `SessionSampleArchiveManager.createExportBundle()`；运行封存生成 `ai_evidence` 的 `RunIncidentAiExport` 不构成第二个用户导出接口。
- CI 证据：Freedom CI [46275570577](https://github.com/ttiaogou/FRDM/actions/runs/46275570577) success；Source TXT [46275570550](https://github.com/ttiaogou/FRDM/actions/runs/46275570550) success；架构/资源、全模块单测、CodeQL、Freedom debug/shrink-only/OCR APK 及签名检查全部 success。
- 真机证据：用户提供的最新 PP 构建 ZIP 已核验 `diagnostics/<runId>/ai_evidence`，协议为 `FRDM_AI_INCIDENT_EVIDENCE` v2；16 条 incident 索引全部有有效路径，manifest 哈希/大小全部匹配，394 条事件和 47 份节点树采集，节点树/截图/归档写入失败均为 0。
- 当前结论：施工文档定义的 AI 运行观测与异常证据三批核心目标可正式验收完成。历史 D01/D02 中的阶段性“待验”文字保留为历史记录，本节为当前闭环状态；不关闭其他业务专项或 R09-F 独立设备清单。
- 详细证据：[三批验收报告](FRDM-PP-AI-OBS-THREE-BATCH-ACCEPTANCE.md)。

## BGP-04 业务能力保护复审检查点（2026-11-29）

- reviewedHead：e8baa0d1421a0152d73061bb758ba1876f6d0b68
- reviewedTree：532a453c47db48b416878a6d907c0658a43f14cb
- 用户确认的目标：保护业务运行能力而非代码实现；正常步骤、恢复和续接保持正确，允许等价实现演进，真实业务退化阻断交付。
- 审计结论及后续事项见 [持续审计台账](AUDIT_REGISTER.md) 的 BGP-04 业务能力保护复审；复用 FRZ-001/002，新增 BGP-AUD-001～003。主要历史冻结退出正常发现，业务结果门禁及主 APK 验证依赖已接入；未穷尽其余架构检查及真实业务覆盖。
- 验证：源码导出 46279145470 success；Freedom CI 46279145478 查询时 in_progress。无本地 checkout/Gradle 或真机复测。
- 本次仅更新两份治理记录，无生产、测试、规范、CI 或职责变更；下一步按用户授权审计真实业务回归有效性，不新增冻结、审批层或重复台账。


## 第一批：聊天绑定与业务导航连续性（2026-11-29）

- reviewedHead：1bcc7795ebb8202799b1ff0e159e363f51c7046b
- reviewedTree：ed0b436c1877ef7e9f1f56494485dec4564fd946
- 任务：修复 GREET-BIND-001；初始绑定未就绪的过渡详情不覆盖已确认导航来源，只读保留来源且退役旧定位；无绑定的区域刷新回到现有全量观察。新鲜快照继续走原独立身份/标题/窗口/租约/DETAIL_READY 与屏幕外门禁。
- 生产变更仅 AiReplyObservationRuntime；原业务状态 owner、页面指纹、手势、发送、配额、持久化与恢复期限不变。新增正负向组合测试并关联现行结果证据；更新台账和本检查点，无新增或删除文件。
- 验证：静态差异复核；无本地 Gradle/完整 checkout，CI 待实际结果，设备复测 NOT_RUN。未满足必需回归及设备验证前不宣称 APK 正式验收。
- 遗留：跨任务恢复标识隔离与异常证据预算/闭环（后续两批）；无已证明可直接删除的旧代码。详见 AUDIT_REGISTER.md GREET-BIND-001。


## 第二批：跨任务恢复上下文隔离（2026-11-29）

- reviewedHead：d137be6efa663f3a8a129d865349a608628d55fd
- reviewedTree：7808c2be89052eff176cd7ac6beab8585f148f3d
- 第一批原 CI 46280912903 cancelled；最新基线 Freedom CI 46286011693 五个 job success，仍需第一批设备复测。
- REC-ISOLATION-001：已验证成功恢复关闭后退役分发器/状态机身份；无激活的旧显式事件拒绝，按当前 task/run/checkpoint 关联重试，旧私聊延迟回调隔离。保留尚未完成的跨任务挂起检查点及 manager lane；不改手势、页面指纹、配额、持久化或恢复参数。
- 新增三项实际组件/runtime 回归并纳入现有业务结果门禁；生产变更 RecoveryEventDispatcher、AiReplyObservationRuntime。静态差异复核，完整 CI 待验；本地 Gradle 未执行、设备 NOT_RUN。
- 第三批异常证据预算及恢复关联另处理；不关闭真实设备验收缺口。详见 AUDIT_REGISTER.md REC-ISOLATION-001。

- 第二批 CI 接续基线：`aa004ab557a3818fac875fb8639a71ea4307cdda`（tree `13ed2c59654709fe9e976cf9acd347bf3d650234`）；46286911275 架构 159/160，唯一失败为 P6 accepted 身份赋值表达式匹配。仅等价调整 RecoveryEventDispatcher 的接受后赋值与完成清理顺序，保持第二批生命周期、旧事件拒绝与检查点保护；不修改检测、测试或 CI。源码导出 46286911273 success；新 CI 待验，设备 NOT_RUN。


## 第三批：异常取证与恢复结果闭环（2026-11-29）

- reviewedHead：8127168f0512c7b8710d1ca06e881aa3cfd552ee
- reviewedTree：3d04549aa6b6107d2ce3f44382c1f64ae2c1472b
- OBS-CLOSURE-001/002：精确正常里程碑分类、无键告警配额隔离、精确终态证据导出关联及连续失败分类；保留现有容量上限、任务恢复与唯一导出接口。
- 第二批修复 CI 46287365781 初查架构/单测/Freedom APK/OCR APK success，CodeQL in_progress；不提前标完整 CI 成功。第三批新增3项实际回归，纳入原业务结果映射；静态差异复核，完整 CI 待验，设备 NOT_RUN。
- 原包 15 个未确认 incident 不等于 15 次业务失败。无精确证据不猜测，仍存在有限预算、未关联历史日志及真机复测缺口。详见 AUDIT_REGISTER.md OBS-CLOSURE-001/002。

- 第三批 CI 接续：reviewedHead `9b70cd711f53eebf02a40f4f0cfe8a8e15c58110`，reviewedTree `0b27d446c21e7df9e45407503f5526158efe816f`；46288373019 单测两项失败，按 OBS-CLOSURE-001/002 修正精确正常事件判定顺序及补封存测试 fixture；不修改业务、容量、恢复关联、生产导出门禁、CI 或断言。新 CI 待验，本地 Gradle/设备 NOT_RUN。


## 全业务链集中施工第一批：正向识别与读取准入闭环

- reviewedHead: `1522f74d020efd08296bbae9758d9991fc22c9c9`
- reviewedTree: `13d7e6d5afd727278f087cf4c37055fab3ce61a1`
- 基线完整 CI 46289072893 success；范围 FULL-01/02/04/06，使用原有 classifier、batch suffix 证明、runtime、read coordinator、恢复调度与日志入口。新增四项脱敏结构/有效序列/私聊招呼组合回归，纳入原结果映射；不变更 owner，不新增或删除文件，不改手势、指纹、发送、配额、CI 或断言。
- 本地完整 Gradle 未执行，CI 和设备待验；先确认正向正文/媒体保护、未确认行拒绝、结构变化后恢复 OCR 与草稿、未产生虚假配额或返回。FULL-03/05/07/08、FULL-09 后续独立处理。


## 全业务链集中施工第二批：OCR恢复续接、任务生命周期与异步回调隔离

- reviewedHead: `627e651183ef5c5e54d90db58541cfee06ca61d6`; reviewedTree: `4fc845dd2dd19301892289d1010ab72716410af9`; baseline Freedom CI 46294707116 success。
- 范围 FULL-03/05/07。OCR timeout 连接隔离仅在唯一 winning callback 执行；用户停止收尾进程级未决恢复 lane 并记录 INTERRUPTED；旧调度回调的共享句柄清理受 visit/代次/调度令牌约束。
- 修改既有业务/Android 文件、已有 Kotlin 回归文件及两份治理记录。无新文件、无删除、无架构 owner、无指纹/手势/时间参数/安全断言更改。观测沿用原统一诊断。
- 本地 Android Gradle 与真机 NOT_RUN；完整 CI/APK 以及二次 Git diff 以实际运行结果为准，未验证不得关闭 FULL-03/05/07。第三批 FULL-08/09 独立保留。


## FULL-10 第一缺口：合法模型无发送终态完整交接

- 仓库/授权分支 `ttiaogou/FRDM` / `PP`；reviewedHead `ab9bbecd15b6c25c77a41c4646534e7bfffe8aa3`，reviewedTree `c0c0f3a3521f29a6b5b0061cf095e4dfb2468cb9`。
- 阅读 AGENTS.md、§0、02/03/04/09/10、职责表、业务保护规范与已验收真机契约。根因：合法 WAIT/DO_NOT_REPLY 仅为私聊保存终态，未把招呼合法无发送事实交给现有业务 Runtime。
- 本次只改草稿协调器的统一终态产生、现有 Runtime 的同一任务/visit/窗口/租约异步接收与只读观察唤醒、composition 接线、既有 Kotlin 回归测试与两份台账；不改变招呼的最终安全返回消费者（FULL-12 留后续）。
- 无新增/删除文件；无新状态 owner；观测复用原日志入口，不采集消息正文。CI/测试与设备结论必须依实际执行更新，真机 NOT_RUN；未通过前不标 CLOSED。

## 第一批：全仓测试与 CI 审计（2026-11-30）

- 仓库/授权分支：`ttiaogou/FRDM` / `PP`；审计基线 `8e09ac747cc812bb3c92ce15fb9d194a20ea8d6a`；本地工作区初始干净。
- 本批只读审计测试文件、业务结果映射、真实调用链、CI 依赖和三份用户提供的正常运行归档；不修改生产代码、测试实现、手势、算法、安全断言、页面指纹或 CI 工作流。
- 盘点结果：365 个受控测试/架构文件；292 个 `src/test` 文件；73 个 Python 架构测试文件；1,782 个 Kotlin `@Test` 方法；161 个 Python unittest 方法。
- `business_capability_evidence.json` 当前为 13 个 capability、11 个 trace suite、30 个 accepted case；`verify_business_results.py` 能验证报告执行/失败/跳过，但不能证明跨测试的业务因果顺序或真实端到端闭环。
- 本地验证：Python 架构测试 161 项通过（约 75.992 秒）；边界检查通过并报告 11 个 advisory；Gradle、Kotlin/Android 单测、APK 和真机本批 `NOT_RUN`，原因是本地无 Gradle/Gradle wrapper，真机不在本地环境。
- 远端基线结果：Freedom CI `46386117466` 和 Source TXT `46386117468` 均 success；不是本批提交产生的结果。
- 结论：下一批以私聊、收到招呼、浏览三条闭环建立唯一主测试入口；身份/OCR/回复/媒体/拦截/恢复作为闭环场景或共享安全边界处理。旧测试先备份隔离和归属审计，未经授权不删除或重建。
- 详细报告：[BUSINESS-REGRESSION-TEST-AUDIT-20261130.md](BUSINESS-REGRESSION-TEST-AUDIT-20261130.md)。


## 第二批：真机黄金闭环提炼与旧测试隔离（2026-11-30）

- 仓库/授权分支：`ttiaogou/FRDM` / `PP`；施工基线 `5454508c90b1f979e42287edfafca2d1ffcdf43b`；工作区初始干净。
- 本批只建立真机黄金行为契约和测试归属台账，不改生产代码、测试实现、CI、手势、算法、安全断言、页面指纹或默认配置。
- 三条唯一主闭环已登记：`G-PRIVATE` 私聊读取→处理→结果确认→计数→返回→继续；`G-GREETINGS` 私聊交接→招呼处理→计数→返回招呼→返回私聊→继续；`G-BROWSE` 对象读取→详情/动态→返回确认→游标推进→继续/恢复。
- 三份用户真机归档已按 SHA-256 绑定为黄金行为来源；不固定时间戳、坐标、窗口号、节点路径、节点数量、正文或模型输出，不把归档冒充 Android 端到端自动回放。
- 旧测试采用 Git 基线备份和维护归属隔离：保留文件、保留正常发现、保留断言；区分主闭环、共享安全、快速组件、历史/重复隔离候选，不在本批删除、移动、跳过或降级测试。
- 当前 `business_capability_evidence.json` 和结果验证器执行语义未改；下一阶段再确定每个方法的唯一 owner，并补充稳定里程碑及因果结果门禁。
- 详细台账：[BUSINESS-GOLDEN-CLOSURES-20261130.md](BUSINESS-GOLDEN-CLOSURES-20261130.md)。

## 检查点恢复与规范收敛记录（2026-12-01）

- 本次施工前基线：PP `c076b6a045bce409615866064f2a9b4d4a46d2fe`；通过 GitHub 授权接口操作，无本地工作区。
- `528a4c7` 写入后检查点无法按 UTF-8 读取；恢复其直接父提交 `ab2ba2bd668234eaf214581401e33273f3be140d` 中的正常正文（blob `22c6fcead0d9fd1c2a7caff88a40d2cbd03e7e67`），保留全部原记录。损坏版本仍可由 Git 历史追溯，具体写入根因及损坏版本独有内容尚未确证。
- 后续业务闭环建设、测试收敛与修复的实际提交记录见 [PP 历史](https://github.com/ttiaogou/FRDM/compare/ab2ba2bd668234eaf214581401e33273f3be140d...c076b6a045bce409615866064f2a9b4d4a46d2fe)；三条黄金入口及第三、四批建设记录见 [黄金闭环台账](BUSINESS-GOLDEN-CLOSURES-20261130.md)。不以提交说明冒充测试或设备验收。
- `c076b6a` 将业务回归保护规范收敛为五章，同步调整 AGENTS.md 与持续架构治理规范，未修改生产代码、测试或 CI。此前未能读取检查点，故在本次补记。
- 本次仅恢复检查点并在 AGENTS.md 增加写入后读回完整性验证要求；历史正文保持不变。提交及读回结果以实际 Git 记录为准，本次 CI 与真机验证未执行，不标 PASS。
