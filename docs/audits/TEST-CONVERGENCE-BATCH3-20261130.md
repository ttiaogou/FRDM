# 测试收敛第三批：浏览图片与私聊媒体账本 — 2026-11-30

## 基线

- 仓库：`ttiaogou/FRDM`
- 分支：`PP`
- 修改基线：`74a57ba3813a95dc86249a4d33b1817e615223bd`
- 本批为一个原子收敛批次，包含两个主闭环和两个被替代的独立测试入口。

## 合并与删除

### 浏览闭环

将 `R02ImagePagingTraceTest` 的不确定证据边界并入 `BrowseGoldenClosureTest`：

- 缺少当前位置证据时保持 `WAIT`；
- 位置未变化时保持 `WAIT`；
- 新位置确认后才完成一次翻页；
- 达到两次确认后才完成浏览；
- 完成后的重复观察保持 `FINISH`；
- 超时后的不完整证据不会伪造新的翻页。

删除：

`business/src/test/kotlin/com/freedom/features/accountbrowse/R02ImagePagingTraceTest.kt`

### 私聊媒体子事务

将 `R02MediaLedgerTraceTest` 的媒体账本边界并入 `PrivateMessagesGoldenClosureTest`：

- 同一发送确认重复提交只计一次；
- 达到媒体阈值前不能开启拦截；
- 错误 checkpoint 不能确认图片；
- 图片确认后重建账本仍保留状态；
- 重建后才能开启拦截；
- 错误联系人不能使用其他联系人的 checkpoint；
- 已确认发送计数保持为 1。

删除：

`business/src/test/kotlin/com/freedom/features/aireply/domain/contact/R02MediaLedgerTraceTest.kt`

## 保护范围

两个独立测试的失败边界已经进入各自业务黄金入口。浏览入口仍然保护图片查看、Back 返回和继续下一目标；私聊入口仍然保护读取、回复、发送确认、媒体发送确认、计数和继续下一用户。

本批没有放宽断言，没有修改生产源码，没有改变手势、页面识别或默认配置。

## 验证

- `git diff --check`：要求通过。
- Gradle 单测：当前环境没有 `./gradlew`，标记 `NOT_RUN`。
- 真机验证：本批未执行，标记 `NOT_RUN`。
- CI：提交后等待 GitHub Actions，不能提前报告通过。
