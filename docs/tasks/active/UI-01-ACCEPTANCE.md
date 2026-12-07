# FRDM UI-01 纯界面阶段验收

## 基线与范围

- 仓库：`ttiaogou/FRDM`；授权施工分支：`main`。
- 初始 HEAD：`b08a6d486ec7325c93c758f923405799209a5899`，与施工开始时的 `origin/main` 一致。
- 本阶段不推送远端。PP-DEV 工作树仍为 `e12d27c472b90bdc46062cbf2ff1f7acaaa79e1a`，未修改。
- 六批施工已完成。生产代码只含 Android 应用壳、UI 装配、界面页面/组件/主题与图标资源；不包含配置持久化、权限申请、无障碍服务、系统悬浮窗、手势、调度/恢复、公共事务、AI/OCR 处理、文件导出或观测运行功能。

## 批次提交

| 批次 | 本地提交 | 结果 |
|---|---|---|
| UI-01A | `b8e8e08c4798edc072ebc242d526a3c2295c4bc0` | 最小 Android 工程、应用入口、主题、弹窗背景、图标及 Gradle Wrapper |
| UI-01B | `a6deb81a4718330acab5d907b88dd72838f2079f` | 配置主页、目标/数字编辑与运行状态视觉预览 |
| UI-01C | `f9c64e0dee1f74f769c26b8845285b74357ab08d` | 设置菜单、个性化页面及 29 个静态选项 |
| UI-01D | `9359afcfb82fe624a4a2784fb82b5d4588a10174` | AI、校准和 OCR 预览页面；API Key 不持久化、不回显 |
| UI-01E | `07150ddf6ea196af958d718eaa3e6119aa613d9c` | 导出预览、应用内悬浮示意、合成节点检查 UI 和契约测试 |
| UI-01F | 本文档所在提交 | 集中验收、范围检查及交付状态 |

以上提交均只在本地 `main`，未推送。

## 目录与依赖归属

```text
app/src/main/java/com/freedom/
├── MainActivity.kt                 # 应用启动与系统栏
└── ui/
    ├── UiHost.kt                   # 页面装配、界面内导航与浮层预览开关
    ├── aimodel/                    # AI 配置外观
    ├── calibration/                # 校准说明弹窗外观
    ├── components/                 # 被多个页面使用的视觉组件
    ├── export/                     # 导出弹窗与确认预览
    ├── floating/                   # 应用窗口内的悬浮按钮示意
    ├── home/                       # 配置主页与本地编辑预览
    ├── inspector/                  # 合成节点示意、筛选、菜单和层级
    ├── ocr/                        # OCR 管理与核验示意
    ├── personalization/            # 个性化静态选项与编辑页
    ├── settings/                   # 菜单
    └── theme/                      # 颜色与主题绘制工具
```

资源位于 `app/src/main/res/{drawable,drawable-nodpi,values}`。共包含 7 种图标与弹窗背景；图标资源从 PP-DEV 原始视觉文件复制，未迁移旧业务代码。单 Gradle app 模块内，`MainActivity` 仅挂载 `UiHost`；`UiHost` 装配 UI 页面；页面依赖 `components`/`theme`。没有 `core`、`domain`、`data`、业务或平台执行目录，也没有为后续功能创建占位接口或空模块。

生产 Kotlin 共 16 个文件、1,980 行（`app/src/main/java`，不含测试、资源及生成文件）。新增的纯 UI 单元测试 6 项；其中检查了 18 个节点筛选项和 7 个长按菜单项的顺序与数量。

## 验收矩阵

| 项目 | 状态 | 证据/边界 |
|---|---|---|
| UI-A01 主页与编辑 | 代码/资源检查通过 | 页面顺序、主题与界面默认值已实现；未在设备上截图比对 |
| UI-A02 设置菜单 | 代码检查通过 | 菜单 8 项；权限仅显示未接入状态，不读取系统权限 |
| UI-A03 个性化 | 代码与单测通过 | 6 组、29 项、默认值及 500 字限制；不持久化 |
| UI-A04 二级预览 | 代码检查通过 | AI/校准/OCR 页面仅为预览；无网络、授权、OCR 或插件实际操作 |
| UI-A05 导出 | 代码检查通过 | 确认页不读取、写入、打包或删除数据；不启动系统文件选择器 |
| UI-A06 悬浮/节点检查 | 契约测试通过 | 只在 app 窗口内展示；节点内容为明确标注的合成示意，不读取外部节点 |
| UI-A07 工程验证 | 通过 | `./gradlew check :app:assembleDebug` 成功；含 debug/release 单测和 lint |
| UI-A08 施工边界 | 静态检查通过 | 源码和 Manifest 未发现权限声明、后台服务、网络、存储或真实无障碍/悬浮窗接入；APK 权限清单为空 |
| UI-A09 目录/依赖 | 通过 | 本文目录树及单向 UI 装配关系已核对；无新增业务或治理模块 |

视觉参考图片已阅读，源代码与资源按规格做静态核对。**设备安装、运行时导航、不同屏幕尺寸及像素级截图比对未执行**：当前没有可用模拟器/设备，ADB 也无法在宿主只读的 Android 用户目录下启动。图标原始资源已在阶段 A 按字节核对；这一点不替代真机显示验证。

## 工程结果

- 最终 debug APK：`app/build/outputs/apk/debug/app-debug.apk`。
- 包名 `com.freedom`，`minSdk 23`、`targetSdk 34`、`compileSdk 35`；`aapt` 读取包信息成功，debug 签名验证成功。
- 最近一次 APK SHA-256：`0323f6da819400a03e5766c734cae645cdd6e31e79065aac3a455c2aa7f573ae`。
- `check` 运行 debug/release 两套各 6 项单元测试；均无失败。Lint 成功，尚有 20 条非阻断警告（主要是系统栏/键盘 API 弃用及静态中文文案提示）。
- main 分支没有可用的 GitHub Actions workflow；因此无远端 CI 运行记录。没有把本地构建称作 CI。
- 设备安装与屏幕视觉验收：`NOT_RUN`。未来业务功能：`NOT_IN_SCOPE`。
