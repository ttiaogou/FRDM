# Main 审计台账

| 编号 | 事项 | 状态 |
|---|---|---|
| MAIN-GESTURE-001 | 独立手势首次建设：编译、行为测试、架构门禁与真机调用 | PENDING；不继承旧验收 |
| MAIN-GESTURE-002 | 外部实际宿主授权及系统服务接线 | RUN-R3 已实现连接与授权接线，CI 47975078237 成功；实际设备 NOT_RUN |
| MAIN-TEST-001 | Main 测试体系首次建设：唯一入口、准入、执行证据与 CI；UI 预览测试主归属待裁决 | PENDING；第一批架构检测已通过；第二批 B04/A01/A06 保护已登记，待完整 CI 核验 |
| ACC-01 | 独立无障碍基础入口建设与复审返工 | ACC_BLOCKED；R1/R2 CI 47962032220/47964314692 成功；R3 全仓门禁、观测接线、测试、合并 Manifest 与 T11 临时退役验证已施工，当前提交 CI 待核实；真机 T12 NOT_RUN，正式核销不允许 |

| MAIN-OBS-001 | 独立观测底层；OBS-S1/S2 源头精简 | OBS_BLOCKED；S1 CI 47979982934 已通过；S2 分段、冻结、闭环直接替换及合并读取候选已施工，当前整合 CI/T14 待执行；真实截图采集及故障节点树留存未接入，真机 SAF/强杀、高频性能未验证 |
| RUN-01 | Main 公共运行层独立建设 | RUN_FOUNDATION_BLOCKED；RUN-R1/R2/R3 CI 47971752197/47973518293/47975078237 成功；RUN-R4 观测接线已施工、最终 CI 待核；首页仅预览按任务书保留，真实启停界面尚未建设；真实设备、业务闭环未验证 |

| MSG-01 | Main 独立文本输入首次建设；IN01–04，唯一授权编辑器读写、输入安全与回读 | CI 47978453216 已通过（架构、登记测试、Freedom debug APK）；真实 Android/陌陌输入设备 NOT_RUN，不核销 |

| MSG-02 | Main 独立消息解析；OCR 真实接口补齐 | 工程 CI 47986681061 success（含配对 OCR APK）；原节点源码 82995457 的 CI 47981464077 通过；目标截图/MP09–12 识别及像素分离、投影、附加识别、动态互动类型补齐；API26–29 无平台截图能力明确失败，API30+ 真机坐标/安全窗口/实际陌陌 OCR NOT_RUN；不核销。 |
| MAIN-OCR-01 | Main 独立 OCR 插件、宿主及现有 UI/观测接线 | OCR_BLOCKED；OCR-01 `65a3ccb9`、OCR-02 `56f8a6b8`、OCR-03 `eb70b547`、OCR-04 本地实现/回归/构建/签名/隔离退役验证全部完成；实现 SHA `1784dea7` 已正常推送，GitHub CI `47984390230` success（含固定签名配对与候选工件上传），CodeQL 按现行策略 skipped；主 APK minSdk 26 与任务要求 API 23–25 冲突，D01–D11 NOT_RUN，在线 catalog URL 未配置 |

| MSG-03 | Main 独立 AI 模块及现有页面接入 | CI_PASS（修复后）；原 CI 47988366025 在 :app:compileDebugKotlin 失败，AI 模块测试已执行且无失败；修复 FreedomApplication 的可空 Observation 接线，修复后 CI 47989539780 完整 success。真实服务商请求、真机密钥与页面保存/重启 NOT_RUN；不核销 |

| MSG-04 | Main 独立会话数据模块 CD01–04 | CI 47991186588 完整 success；独立会话历史/任务/回执已施工，设备 Keystore/重启/真实会话身份供给未验证；不核销。 |

| MSG-05 | 公共消息子事务首次接线 | CI_PENDING；固定文字/AI 两种入口、真实模块组合、同页控件、持久化发送前基线、物理手势与两次回读、未知只读核验；Main 尚无主业务及真实永久消息/联系人绑定供给，实际闭环 NOT_RUN，不核销。 |
