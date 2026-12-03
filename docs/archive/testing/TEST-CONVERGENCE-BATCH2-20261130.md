# 测试收敛第二批：私聊返回游标 — 2026-11-30

## 基线

- 仓库：`ttiaogou/FRDM`
- 分支：`PP`
- 修改基线：`95ecb4fa5f137009f4934df4e55a233bc8914ce6`
- 主入口：`PrivateMessagesGoldenClosureTest.readsConfirmsCountsReturnsAndContinuesToNextPrivateUser`
- 原支撑入口：`R02PrivateReturnTraceTest.restoredBottomToTopCursorRetainsProcessedRowAndNextCandidate`

## 合并内容

将原 R02 测试的独有失败边界并入私聊黄金闭环：

| 保护行为 | 现在由黄金入口断言 |
| --- | --- |
| 返回后的视口仍可恢复 | `isRestoredViewportCompatible(snapshot)` 为真 |
| 恢复仍保持连续性 | `hasRestoredViewportContinuity(snapshot)` 为真 |
| 不重新触发旧的未读准入 | `unreadAdmissionDecision` 为空 |
| 仍处于原来的遍历阶段 | 保持 `SCANNING_BOTTOM_TO_TOP` |
| 已处理用户不重放 | `attemptedSessionKeys` 只保留已处理用户 |
| 已确认收据不丢失 | `checkpointLastSuccessfulTaskId` 保留原收据 |
| 恢复状态不被错误挂起 | `scanContinuityRecoveryPending` 为假 |
| 返回后继续下一个用户 | 仍断言选择 `next` |

这组断言与私聊读取、回复、确认、计数、媒体确认和继续下一个用户处于同一个测试入口中。

## 清理动作

- 删除：`business/src/test/kotlin/com/freedom/features/aireply/R02PrivateReturnTraceTest.kt`
- 保留：私聊黄金入口文件
- 未修改生产源码
- 未修改其它支撑测试
- 测试入口从 1 个独立入口收敛到私聊黄金入口，预计发现范围减少 1 个 Kotlin 测试文件

## 替代证明

原测试的恢复游标断言已经逐项复制到黄金入口，并与相同的读取、发送确认、媒体确认、计数和下一用户选择结果共同执行。若恢复视口兼容、连续性、旧收据保留、旧用户防重放或下一用户选择任一行为退化，黄金入口应失败。

本批没有改变断言强度，也没有用数量目标替代失败边界证明。

## 验证结果

- `git diff --check`：通过。
- Gradle 单测：`NOT_RUN`。当前隔离环境没有 `./gradlew`，也未发现可直接使用的 Gradle wrapper。
- Android 真机：`NOT_RUN`。本批只改测试组织和断言归属，没有设备环境。
- CI：推送后等待 GitHub Actions，未提前报告通过。
