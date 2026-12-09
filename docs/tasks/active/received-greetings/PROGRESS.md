# 收到的招呼施工进度

- RG-01：Main `08c2e71cfd46cf25390449e0957f142e2735fce1`，CI 48290666739 success。
- RG-02：独立候选 `27e295d158069b9af9df761e19270757a55dbac6`，CI 48295508793 success，纳入本次正式整合，真机未验证。
- RG-03：独立候选 `303d406b93478ba934d5efb2c38a80c8f76cae47`，CI 48299723349 success，列表解析与配置编辑。用户节点树脱敏夹具位于 `business/received-greetings/test/fixtures/`。0 人为默认，采用现有全零约定。在线别名、真机配置重新启动、实际卡片手势、空列表及真实底部仍需验证。
- RG-04：独立候选 `a6926e63da0fa4c5d836c97f1687f4678ce46c27`，CI 48303101419 success。访问意图持久化、首次回复、确认后计数、主页面真实交接；B02/A03测试，设备未验证。
- RG-05：独立候选 `cbeaafd02c457b76201b5c93c34afae29ac06663`，CI 48306180788 success；轮次原子持久化及正常顺序恢复，设备未验证。
- RG-06：整合候选；实际退役验证分支已建立，见下列清单。RG-06 原候选 CI 48309350322 success；退役 CI 48308661063 success；用户已授权最新 Main 整合后合入。

## RG-06 最终验证与退役清单

### 基线与工程证据

- Main HEAD `08c2e71cfd46cf25390449e0957f142e2735fce1`；RG-05 HEAD `cbeaafd02c457b76201b5c93c34afae29ac06663`。累计候选领先 Main 4 个提交、落后 0，未有其他提交需要整合。
- RG-05 CI [48306180788](https://github.com/ttiaogou/FRDM/actions/runs/48306180788) success：架构、行为/安全、主程序 APK、OCR APK、签名/产物验证全部成功。CodeQL 依原配置跳过。回归日志记录正常构建及四项实际 Kotlin 禁止访问的编译拒绝，不能作为实机运行证据。
- 职责复核：GreetingList 只识别条目及筛选；GreetingConfiguration 持有专属配置；ReceivedGreetingsBusiness 消费公共授权、会话访问及确认结果；ConversationTransaction 按直接父权调用 ProfileTransaction 和 MessageTransaction；PersonalDynamicTransaction 位于公共事务层，使用 ReadingPolicy、唯一手势/返回能力、详情暂停列表计时；原自主动态通过 createDynamicDetailTransaction 调用同一详情实现；首次回复 includeHistory=false，仅用当次已证实入站范围；VisitRounds 由公共加密存储持有通用数据接口和原子提交，不解释轮次业务语义。此为源码职责检查，不是设备全链路通过。

### 实际物理退役验证（只在隔离分支）

- 分支 `work/rg-06-retirement-probe-08c2e71`，提交 [81b1b65](https://github.com/ttiaogou/FRDM/commit/81b1b6580fe74341cdf9be8830c1ea61bc9ad7d9)，CI [48308661063](https://github.com/ttiaogou/FRDM/actions/runs/48308661063)。已实际移除目录及全部 8 个文件，非仅模拟清单；远端读取确认不存在，变更文件内容编码和 SHA 一致，公共事务、会话存储、运行层、阅读、私聊和自主动态的文件 blob SHA 全部保持不变。
- 生产退役清单：删除 `business/received-greetings/`；删除 `settings.gradle.kts` 的 include/projectDir 两项、`app/build.gradle` 的 implementation 一项；删除 FreedomApplication 的两条招呼 import 与一处注册；移除 HomePage 专属筛选/人数卡片入口、字段和持久化接线（保留既有通用编辑器、运行控制与其他 UI）。这次在隔离分支基于已核对的 RG-03 前 UI 版本去除招呼专属部分，未调整其他 UI 行为。
- 工程接线清单：仅去除已不存在模块的 Gradle 测试/构建任务及报告路径；测试登记删除对应模块两份用例表；移除专属卡片滑动用例，保留通用首页输入校验。所有保留业务和公共测试、既有架构门禁均未删除。仅在模拟分支增加 APK DEX 反证，要求招呼包不存在且资料、个人动态、公共详情、私聊、自主动态类保留。临时删除内容、触发配置及 DEX 步骤不进入正式分支。完整 CI PASS，日志 RG_RETIREMENT_PASS，APK DEX 不含招呼包且保留公共与其他业务。

### 未验收与已知限制

- 真机 NOT_RUN：无数字红点及 OCR 正文、AI 首次回复/真实发送及去重；真实资料动态数量阈值、详情阅读期间计时暂停恢复、文字/图片/视频返回、两种动态结束边界；招呼真实空列表/底部、人数 0/5/3/2、真实进程杀死及服务重连、未知发送证据恢复、返回私聊且运行继续；配置重启及实际卡片手势。不得使用受控替身、节点夹具或 CI 代替设备验收。
- 0 为不按人数停止，并非没有工程容量边界；目前轮次尝试/完成记录达到 4096 时进入延期并保留进度，超容量真实闭环尚无证据。此为前阶段已登记的实现限制，不作无限容量承诺。
- 既有 Main 的 PM/DB 独立退役脚本分别依赖 workflow 已不存在的旧步骤锚点，静态确认此缺口早于本次。此次招呼采用独立删除分支，不调用这些失效入口；原脚本未修改，另行治理，不声称本次验证了这两个主业务自身的独立删除。
- 最终候选和退役 CI 均须对应实际 SHA，用户已授权合入 Main；不核销、不声明设备验收或正式 APK 交付。

## 最新 Main 整合
- Main b659ebdb8eea84a19025b889c536751fe0c01379（CI 48330803821 success），RG-06 1c224e7a98d0bc94b6728d5bfb3874014629f0fc。保留 PM-ORDER-01、PM-C02、PM-C03 及 RG 成果；加密快照统一 v9，两种 v8 仅按完整且唯一合法结构解码；私聊先身份后会话、招呼先会话后资料，复用唯一公共资料子事务；新增编解码回归，原测试全部保留。整合候选 37eed2fe9e6be5c5dfaa5b181b88d7ea40c8982e CI 48337264514 success；最新退役候选 9d9d971b521d4538d967abdbf718239b2655b905 CI 48337294137 success、RG_RETIREMENT_PASS；首次整合 CI 48336565086 因六项已迁移动态测试重复登记失败，仅纠正旧套件重复登记后全量重验；主程序/OCR APK、架构、全部登记回归、编译边界及产物校验通过，CodeQL 按原配置跳过。正式合入基于 b659ebdb8eea84a19025b889c536751fe0c01379 单一父提交，去除临时触发配置，保留正式招呼测试/构建接线；Main CI_PENDING，真机 NOT_RUN。
