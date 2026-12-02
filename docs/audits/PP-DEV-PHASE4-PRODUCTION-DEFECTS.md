# PP-DEV 第四阶段：生产缺陷清单

- 仓库/分支：`ttiaogou/FRDM` / `PP-DEV`
- 复核基线：`485070766321820675f87f63cd674c5ac1f6d385`
- 当前已知未解决的本阶段生产缺陷：**0**
- 下列两项为第三阶段失败中确认的生产隐私缺陷，已修复并经后续 CI 验证；保留记录以追溯失败处理，不计入当前 OPEN 缺陷。

| ID | 发现证据 | 原因与影响 | 修复 | 验证/状态 |
|---|---|---|---|---|
| PD-01 | CI #1358/#1359 中 `VisibleDraftFlowTest#modelOutputCategoriesCoverValidAndInvalidDecisionsWithoutRawExplanation` 的隐私断言失败。 | `AiReplyDraftCoordinator` 曾将模型自由文本理由/详情（`rawReason`、`rawReasonDetail`）写入诊断日志，可能包含原始用户内容。 | commit `9fdd5f9d6846f838dc91c17db98d911d96c32f01` 改为沿用 reason hash、详情存在性与长度等结构化字段，不输出原文；没有修改测试预期。 | 对应测试在后续 CI #1377/#1379 执行通过；当前完整 CI #1388（run `46976383724`）通过。FIXED_AND_VERIFIED。 |
| PD-02 | CI #1358 中 `VisibleDraftFlowTest#p3LogsNeverExposeFreeModelReasonModelNameOrConversationIdentity` 隐私日志保护失败。 | 相邻日志路径仍输出 `reason` / `reasonDetail` 原文，与最小必要及脱敏要求冲突。 | 同一修复提交消除三处自由文本直出，仅保留非敏感摘要/长度信息；调用链、重试、发送行为和断言均未改变。 | CI #1359 起该测试通过；#1377/#1379 和当前 #1388 通过。FIXED_AND_VERIFIED。 |

## 阶段处理结论

其他迁移失败按测试导入/现行 API/夹具兼容修复；所有曾报告的运行时行为差异均转入独立的 `CONTRACT_CONFLICT` 清单，没有冒充生产缺陷或在本轮修改生产契约。CI #1388 的通过说明当前受 CI 覆盖的工程检查通过，不替代真机验收，也不裁决24项历史冲突。