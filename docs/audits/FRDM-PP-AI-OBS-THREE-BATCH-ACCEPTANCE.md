# FRDM PP — AI 运行观测与异常证据系统三批施工验收

## 当前基线

- 仓库：`ttiaogou/FRDM`
- 分支：`PP`
- 验收提交：`fe8a580f3f2ef00bd73de915fc8ef15b84ac8894`
- 范围：AI 运行观测与异常证据系统施工文档定义的三批核心目标；不替代其他 R09、L10 或业务专项的独立验收。

## 三批完成情况

### 第一批：观测上下文与证据基础

- 统一 run/task/trace/action/observation/capture/incident 上下文关联。
- 统一证据阶段、时间、窗口/代次、来源和缺失元数据。
- 保留原无障碍入口、业务状态机、手势算法、页面指纹和安全断言。

### 第二批：异常与 incident 运行链路

- 统一异常签名、分类和连续失败计数。
- 统一 incident 生命周期、终态、恢复、超时和 run 结束处理。
- 完善双层有界缓冲及 trigger/before/after/page evidence 资源计量。

### 第三批：AI 导出与验收闭环

- 统一 AI 导出协议：`FRDM_AI_INCIDENT_EVIDENCE`，`protocolVersion=2`。
- 唯一用户导出链路为：
  `showCollectionExportActions()` → `beginSessionSampleExport()` → `SessionSampleArchiveManager.createExportBundle()`。
- `RunIncidentAiExport.writeSealedRun()` 只负责运行封存时生成 `ai_evidence`，不是第二个用户导出入口。

## 工程验证

- 架构回归：156 项通过。
- Freedom CI：46275570577，success。
- Source TXT CI：46275570550，success。
- 架构与资源门禁、全模块单元测试、CodeQL、Freedom debug/shrink-only/OCR APK、APK 签名校验：全部 success。

## 真机导出验证

用户提供的最新 PP 构建真机包已核验：

- 4 个会话列表、4 个聊天批次、15 次消息观测、9 条 AI 可处理消息。
- 394 条事件时间线、47 份节点树证据。
- 节点树、截图、归档写入失败均为 0。
- ZIP 内存在 `diagnostics/<runId>/ai_evidence/`。
- `manifest.json`、`resource_metrics.jsonl`、`run_summary.json`、`incident_index.jsonl` 均符合统一协议。
- incident 索引 16 条，引用路径全部存在。
- manifest 中文件大小和 SHA-256 全部匹配。
- `incidentSignature` 与 `consecutiveFailures` 已导出。

## 结论与边界

三批施工文档定义的 AI 运行观测与异常证据核心目标已完成，可以进入正式使用和维护阶段。该结论不关闭其他业务专项、历史 R09-F 设备清单或与本系统无关的长期性能/压力测试事项；这些事项仍按各自文档状态管理。
