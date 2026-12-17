# B-R1 剩余施工核销及补充任务书
基线 0f1739a50fac5647f5eecb452af21e5e3a55e862；仅 B 分支 audit/host-native-retirement-k02-k06-20261217。本文件补充 CLOUD-B.md，未修改的业务保护仍有效。行号指本基线。只做下列五项独立施工，禁止重做已经删除的接口、增加管理层或跨 A 文件。先读 AGENTS、00 节、职责表及相关规范；按原有验证规范执行，不修改 CI 或规范规避检查。

## 一、已完成关闭（源码级，不等于真机验收）
B-C01 图片 confirmed 转发；B-C02 拦截 confirmed 转发；B-C03 会话 confirmed 转发；B-C04 招呼 factClock。禁止重建或重复施工。

## 二、必须实施的独立遗漏
### B-R1-01 拦截返回接口迁移缺口（优先）
transactions/conversation/InterceptionTransaction.kt L61–64 剩余签名 current, step, side, control, existing=null。L125–130 已迁移正确；L205–207、213–215 仍传旧的 source/destination 双 lambda，静态参数不匹配。将 L205 调用第三参数改为 { page -> val from = InterceptionPage.checked(page) == true; val to = InterceptionPage.settings(page) != null || parentMatches(page); if (from == to) null else to }，保留 control = InterceptionPage::dismiss。L213 调用第三参数改为 { page -> val from = InterceptionPage.settings(page) != null && InterceptionPage.settingsOn(page) != false; val to = parentMatches(page); if (from == to) null else to }，保留 control = InterceptionPage::back。不恢复旧重载，不修改页面指纹；检查三个调用点参数均与实际签名一致。编译未执行前不得宣称通过。
### B-R1-02 图片最终资源释放
transactions/conversation/ImageSendTransaction.kt L143–144 handBack 的最终 retire 移至 L361–363 executeWorker finally；保留 reportTerminal/真实结果与 L85–89 nextAction 阶段退休。finally 对 step 和 sendAttempt 按引用身份去重（sendAttempt !== step），保证节点释放即使清理异常亦执行。保留持久化 checkpoint、baseline、实际发送请求与迟到回执；不得将 retire 当作物理排空成功、不得清除未知发送预约。若物理退休与故障记录顺序有真实依赖，保持等价顺序并报告依据。不得改变发送及重试流程。
### B-R1-03 拦截最终资源释放
InterceptionTransaction.kt L141 handBack 与 L221 InterruptedException 的最终 retire(step) 收敛至 L224–226 finally；确保 releaseRoots 必然执行，保留 L99–103 nextAction、报告及真实结果。禁止删除 step.submitted 的仍有效防重入保护；不改变三处返回场景。
### B-R1-04 会话返回局部收敛
transactions/conversation/ConversationTransaction.kt L288 起唯一 returnToComponent 及 L674 唯一调用；将必要逻辑收敛至 finishReturn，消除通用方法及参数转接。必须保留同一会话/选中来源互斥判断、控件重新定位、RETURN_NO_PROGRESS/RETURN_CONTROL_UNAVAILABLE、旧续接中真实物理状态、clearActionStep 及回收所有权。旧父事务仍可能重入，禁止提前删除防重入及 finished 合同，不增加点击/重试次数。已在目的页直接交付，不伪造成功。禁止改消息、私聊阈值、招呼规则。
### B-R1-05 招呼原生节点回收
business/received-greetings/main/ReceivedGreetingsBusiness.kt L253–284 returnToInbox。readSide 获取根后异常/不满足条件亦回收；已保留的来源根在本方法 finally 回收，含无控件、未派发、未确认、到达后替换来源等路径。目的根仅在成功交付给 finish 时转移所有权，否则本方法回收；避免重复 recycle。保留现有真实页面判断、returnStep 保护、持久化轮次关闭及原有导航规则；找不到控件/未派发/未确认按真实结果记录，不追加重试。

## 三、明确延期至共同整合（不施工）
C04：B01 completed/confirmReturn/finished 与 B04 message/profile/final/completed、子事务缓存、再次 execute(false)、B05/B06 Flight 与 previousChild/previousResult 等依赖旧终态的路径，整合后原子处理；B02/B03 move 的 step.submitted 续接保护同样留待完整调用核销。主业务其他 previous 比较如不能独立证明等价一并列 C04，不另建机制。C03：私聊 FollowUps/advanceFollowUps 及资料访问策略迁移。C02：手势观测事实。发送未知恢复、持久化 claim/预约、草稿和真实动作保护永久保留，不是延期删除对象。

## 四、已修改但仅验收
私聊 settleScroll @Synchronized 删除：核实实际线程所有权；当前尚无宿主装配，不能宣称真机单线程已证实。招呼 Ending.confirmed 删除：核实 commitRound 的真实成功及丢失确认路径，保留持久化语义。会话及拦截重载已删：只验证已迁移调用的等价性（R1-01 明确遗漏除外），不重建重载。若发现回归，报告具体证据而非重新施工全部任务。

## 五、交付与验收
依次完成 R1-01 至 R1-05，不得将明确独立项自行延期。仅上述四个生产文件；每批实际 diff、正反向调用、资源释放及回归验证，报告净代码增减与必要增长依据。B 原始 Gradle DNS 失败，Actions 无本分支运行记录，真机 NOT_RUN；如仍阻塞，如实标记，不修改工作流，单独请求授权工程验证。不得宣称 B07 已通过。正常提交推送并核对远端 HEAD；不修改 A 分支，不合 main。