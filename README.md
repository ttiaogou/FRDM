# FRDM / Freedom

Freedom 是 Android 无障碍辅助交互项目，包含独立的业务 Feature、平台适配、任务及 UI 操作权协调、手势执行和可选 OCR 插件。此页是项目导航，不是施工授权。

## 当前工程入口

- [AGENTS.md](AGENTS.md)：唯一项目级施工入口；先实际读取 AGENTS.md 链接的第 0 节，再按任务阅读相关规范分片。
- [现行架构](docs/ARCHITECTURE.md)：九个物理 Gradle 模块、运行链路和职责边界。
- [接口与契约说明](docs/ARCHITECTURE-CONTRACTS-3.0.md)：现行边界索引与 3.0 迁移历史的区分。
- [手势模块](docs/GESTURE-MODULE-BOUNDARIES.md) · [架构检测与 CI](docs/GESTURE-ARCHITECTURE-GUARDRAILS.md)。
- [OCR 插件架构与安装](docs/ocr/OCR-PLUGIN-ARCHITECTURE.md) · [OCR 设备验收](docs/ocr/OCR-PLUGIN-DEVICE-ACCEPTANCE.md)。
- [治理检查点](docs/audits/AUDIT_CHECKPOINT.md) · [未核销事项](docs/audits/AUDIT_REGISTER.md) · [核销索引](docs/audits/AUDIT_CLOSED_INDEX.md)：仅专项治理按规则维护；日常任务使用 Git/CI 追溯。
- 历史证据：[R09-G 工程验收](docs/audits/FRDM-PP-R09-G-FINAL-ENGINEERING-ACCEPTANCE.md) · [G01-A 文档引用审计](docs/audits/FRDM-PP-G01-A-DOCUMENT-INTEGRITY-AUDIT.md)。
- [AI 运行观测三批验收](docs/audits/FRDM-PP-AI-OBS-THREE-BATCH-ACCEPTANCE.md)：三批核心施工、唯一导出链路、CI/APK 与真机导出证据已闭环。

历史修复与审计记录不是当前施工任务。需要追溯时查阅 [历史文档归档索引](docs/archive/README.md)。当前规范与代码不一致时，按照 AGENTS.md 记录冲突，不以旧设计重建架构。

## 构建与交付

JDK 17、Gradle 8.9、Android SDK（compileSdk 35）；实际 CI 以 [.github/workflows/android-build.yml](.github/workflows/android-build.yml) 为准。

    python3 -m unittest discover -s tools/architecture -p 'test_*.py' -v
    python3 tools/architecture/verify_boundaries.py --root .
    gradle :app:assembleDebug
    gradle :app:testDebugUnitTest

现行 CI 共六个 job：架构检测与全模块单测并行；两个 debug APK 构建依赖架构检测，分别构建 Freedom 与 OCR 插件；CodeQL 与 verified APK 发布按分支/事件条件执行，发布依赖测试、两 APK 和 CodeQL。普通 PP-DEV push 不执行 CodeQL/正式发布。PP 的配套签名检查、候选工件及最终发布以实际工作流条件为准，不能将 debug 构建当成正式发布。例行 CI 不再构建精简对比 APK。主 APK 不包含 OCR 引擎/模型；插件独立安装，固定模型随插件 APK 交付。

最新工程状态见[治理检查点](docs/audits/AUDIT_CHECKPOINT.md)及 [Actions](https://github.com/ttiaogou/FRDM/actions)。历史 R09-F F01–F12 仍按原清单管理，工程构建不代替设备实测。
