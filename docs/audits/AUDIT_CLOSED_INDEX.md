# Main 核销索引

| 编号 | 事项 | 状态 | 验收证据 | 固定历史证据 |
|---|---|---|---|---|
| RUN-CHAIN-01-SOFTWARE | 六链路已批准精简软件子项：主动页面供应退役及相关局部冗余消除 | CANDIDATE_SOFTWARE_CLOSED（仅候选软件；main未合入） | S01/S02/S08/S09实际生产5文件净-39、17施工映射及26旧覆写退役；CI49339427007、49346806932 SUCCESS，原148测试保留及独立物理排空补强；设备、整合、E02/S06待证与历史故障仍见RUN-CHAIN-01，不核销整个专项 | [d4455d1a](https://github.com/ttiaogou/FRDM/commit/d4455d1a46b4635a6d6e8d520078aeb105daac2d) |
| RUN-AUDIT-01-CONSUME | 直接父子结果消费等待原driverGate后、未进入旧回调前的撤权与代次隔离（RUN-AUDIT-01独立软件子项） | CANDIDATE_SOFTWARE_CLOSED（历史候选软件子项核销；固定提交ef26e651已进入main历史，原基线main CI49189575181 SUCCESS；未扩大核销范围，未重做专项验收） | CI48921393747、48928560403 SUCCESS；实际在途driver、停止/撤权、原预约复核、内联重入和回调异常回归；不关闭整个RUN-AUDIT-01及其他间歇性问题/设备验收 | [ef26e651](https://github.com/ttiaogou/FRDM/commit/ef26e651b48c4796779a3055b299433664c5cd36) |
| MAIN-OBS-001-ADMISSION-LOCK | 接纳锁竞争伪报QUEUE_FULL及跳过生命周期/真实容量治理（MAIN-OBS-001独立软件子项） | CANDIDATE_SOFTWARE_CLOSED（历史候选软件子项核销；固定提交8862782e已进入main历史，原基线main CI49189575181 SUCCESS；未扩大核销范围，未重做专项验收） | CI48926840663、48928560403 SUCCESS；实际发布锁占用时停止/重启、父子消费、故障及真实容量回归；不关闭持续高压性能、设备证据及MAIN-OBS-001整体 | [8862782e](https://github.com/ttiaogou/FRDM/commit/8862782e52346e1c86e8c0ead474eb5475ab6e8a) |
