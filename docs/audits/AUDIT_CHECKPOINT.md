# Main 检查点

本批基线 cd315d13ed087d056b2c6704893fc0bf969691e0；授权分支 main。

MAIN-TEST-001：第一批独立测试基础设施已提交；CI 47948089418 的 architecture job 已通过，Gradle 与 CodeQL 在第二批施工前尚未完成。UI 预览 6 项保持执行，主归属 PENDING。

第二批：在 Main 现有 B04 测试文件增加 4 项，保护安全点击交集、连续滑动、等待边界、串行/取消及晚回调；A01 新增模块边界 4 项，A06 新增物理派发安全 3 项，均测试现有唯一检测入口。保持原有断言、生产代码、Gradle 与五 Job 结构，不迁移 PP-DEV 代码。
- 登记：B04 10 项，A01 4 项，A06 3 项，A10 5 项，UI 6 项，共 28 项；以 TEST-OWNERSHIP-LEDGER.json 为准。
- 真实 CI、Android 编译及新增用例执行 PENDING；真机、实际宿主授权与服务接线 NOT_RUN。静态门禁不能替代真机；APK Job 仍暂停，不作正式交付。
- 原 MAIN-GESTURE-001/002 未结限制不变。待 CI 通过后核销自动化已验证部分，保留设备验证和 UI 归属未决事项。
