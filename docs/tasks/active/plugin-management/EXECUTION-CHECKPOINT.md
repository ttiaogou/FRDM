# Main 插件管理与 OCR 运行体系精简施工检查点

## 基线与权限

- 目标仓库：`ttiaogou/FRDM`
- 基线：`25f3abcf775ea1cc28f3a19dd287ee74f1b34eec`
- 候选分支：`codex/plg-main-20261212`
- 当前 HEAD：S01 提交完成后回填
- 本检查点仅记录该候选工作区的施工；未获授权合入 `main`，未发布 GitHub Release。

## PLG-S01｜固定插件登记、安装管理与发行契约

### 当前实现与直接改动

- 生产插件身份固定为包名 `com.freedom.ocr.plugin`、ID `freedom-paddle-ocr-pp-ocrv6-small`。发行元数据只接受 schema 1 中唯一登记项及单个最新版本字段；未登记身份、重复插件、历史版本数组、ABI 变体、非 GitHub HTTPS 下载地址、错误版本和 SHA-256 均拒绝。
- 移除了 ABI 分支、多历史版本排序、目录离线缓存与失败时使用旧缓存的回退。离线时仍独立扫描 Android 已安装/可用状态；在线发行元数据失败时当前界面清空版本信息并显示错误，不把旧版本标成最新。
- 保留 APK 包名、版本名/版本码、防降级、宿主签名集合、SHA-256、下载容量、HTTPS、连接/读取超时及原子临时文件校验。下载重定向现在只允许 HTTPS GitHub Releases 及其资产域名。
- Android 安装/卸载仍由系统确认。安装改为请求系统结果；结果回传后删除临时 APK 并重新读取系统插件状态。未知来源许可页面开启前删除尚未提交给安装器的 APK。进程异常遗留 APK 在后续下载时按 48 小时上限清理；未完成系统结果前不会主动删除安装器正在读取的文件。
- 没有增加 APK 文件选择 UI；用户外部手动安装仍由 Android 系统处理，界面返回时重新读取系统状态。安装管理路径不触发 OCR 识别请求。
- CI 候选元数据输出切换到固定最新版本结构，且限定可信 GitHub Releases URL。没有创建或发布正式 Release。

### 退役及验证

- 退役：`OcrPluginRelease.apkVariants` / `assetForDevice()`、`OcrPluginCatalogEntry.releases` / `latestRelease`、多版本与候选筛选、持久化旧目录缓存、失败时旧发行数据回退。
- 新增测试覆盖固定身份与最新版本解析、拒绝未知/多版本/ABI 结构、缺字段/非法哈希/不可信地址及空目录。
- 验证：`:ocr:testDebugUnitTest` 42 项通过；`:app:compileDebugKotlin` 通过；架构 Python 测试 49/49 通过；`tools/architecture/verify.py` 通过；TEST-OWNERSHIP-LEDGER JSON 与 `git diff --check` 通过。
- NOT_RUN：Android 真机系统安装、拒绝/取消、外部手动安装后状态回读、断网状态、私有/匿名发行资产访问、稳定签名及正式 Release。当前 Main 没有正式 GitHub Release 资产，候选工作流产物不作为正式发布。

### 下一施工位置

- PLG-S02：固定组件系统查询、绑定身份核验以及管理扫描临时 Binder/报告的职责和消费者收敛。
- 不重复实施：S01 元数据/安装迁移。若后续接口依赖变化，仅做必要调用者适配。

## 后续阶段记录

PLG-S02—S12 尚未施工；不得将本节计划视为验收通过。每批完成后在本文件追加实际改动、退役对象、提交、验证和未验证事项。
