package com.freedom.core.logging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RunLogBudgetPolicyTest {
    @Test
    fun truncateUtf8NeverExceedsLimitForChineseText() {
        val value = "自由运行日志诊断".repeat(100)
        val result = RunLogBudgetPolicy.truncateUtf8(value, 97)

        assertTrue(RunLogBudgetPolicy.utf8Size(result) <= 97)
        assertTrue(result.isNotEmpty())
        assertTrue(result.all { it.code in 0x4E00..0x9FFF })
    }

    @Test
    fun truncateUtf8DoesNotSplitSurrogatePair() {
        val value = "A😀B"
        val result = RunLogBudgetPolicy.truncateUtf8(value, 5)

        assertEquals("A😀", result)
        assertTrue(RunLogBudgetPolicy.utf8Size(result) <= 5)
    }

    @Test
    fun redactSensitivePayloadKeepsFieldNameButHidesBody() {
        val value = "消息正文=这是用户的私密消息；result=FAILED"
        val result = RunLogBudgetPolicy.redactSensitivePayload(value)

        assertTrue(result.contains("消息正文=<REDACTED>"))
        assertTrue(!result.contains("这是用户的私密消息"))
        assertTrue(result.contains("result=FAILED"))
    }



    @Test
    fun bothAiReplyBusinessesMapModelAndSendFieldsToStructuredEventMetadata() {
        for (task in listOf("AI_REPLY_PRIVATE_MESSAGES", "AI_REPLY_RECEIVED_GREETINGS")) {
            val requestId = "12345678-1234-1234-1234-123456789abc"
            val modelLog = "AI 模型生命周期：component=MODEL；requestId=$requestId；" +
                "taskId=$task；generation=12；eventType=MODEL_REQUEST_FINISHED；" +
                "retryState=SUCCEEDED；reasonCode=MODEL_DECISION_REPLY；finalState=SUCCEEDED"
            val sendLog = "AI 消息发送链路：component=SEND；requestId=$requestId；" +
                "taskId=$task；generation=12；eventType=MESSAGE_SEND_CONFIRMED；" +
                "segmentIndex=0；sendStatus=CONFIRMED"

            val model = RunLogBudgetPolicy.toEvent(modelLog, "RUN_01", 1, 100, 200)
            val send = RunLogBudgetPolicy.toEvent(sendLog, "RUN_01", 2, 101, 201)

            assertEquals("RUN_01", model.runId)
            assertEquals("RUN_01", send.runId)
            assertEquals(task, model.taskId)
            assertEquals(task, send.taskId)
            assertEquals(requestId, model.traceId)
            assertEquals(model.traceId, send.traceId)
            assertEquals("MODEL_REQUEST_FINISHED", model.eventType)
            assertEquals("MESSAGE_SEND_CONFIRMED", send.eventType)
            assertEquals("AI 模型生命周期", model.component)
            assertEquals("AI 消息发送链路", send.component)
            assertEquals(modelLog, model.message)
            assertEquals(sendLog, send.message)
        }
    }

    @Test
    fun aiTraceUnknownTaskKeepsRunIdentityButStillLinksByRequestId() {
        val log = "AI 消息发送链路：component=SEND；requestId=request-123；" +
            "taskId=UNKNOWN；eventType=MESSAGE_SEND_REHYDRATED；sendAttemptOrigin=RECOVERED_SYNTHETIC"
        val event = RunLogBudgetPolicy.toEvent(log, "RUN_RECOVERY", 3, 4, 5)
        assertEquals("RUN_RECOVERY", event.taskId)
        assertEquals("request-123", event.traceId)
        assertEquals("MESSAGE_SEND_REHYDRATED", event.eventType)
    }

    @Test
    fun legacyEventsKeepOriginalActionIdAndTextInferenceWithoutAiTracePrefix() {
        val log = "正常任务：eventType=NOT_A_TRACE；requestId=foreign-value；" +
            "taskId=AI_REPLY_PRIVATE_MESSAGES；actionId=gesture-123"
        val event = RunLogBudgetPolicy.toEvent(log, "RUN_LEGACY", 1, 1, 1)
        assertEquals("RUN_LEGACY", event.taskId)
        assertEquals("gesture-123", event.traceId)
        assertEquals("gesture-123", event.actionId)
        // Legacy substring matching of "Type=" inside "eventType=" is unchanged.
        assertEquals("NOT_A_TRACE", event.eventType)
        assertEquals(log, event.message)
    }

    @Test
    fun malformedOrConflictingAiTraceFieldsCannotOverwriteRunMetadata() {
        val prefix = "AI 模型生命周期：component=MODEL；taskId=AI_REPLY_PRIVATE_MESSAGES；"
        val duplicated = prefix + "requestId=first；requestId=second；eventType=MODEL_REQUEST_FINISHED"
        val invalid = prefix + "requestId=secret@example.com；eventType=MODEL_REQUEST_FINISHED"
        val wrongComponent = "AI 模型生命周期：component=SEND；requestId=forged；" +
            "taskId=AI_REPLY_PRIVATE_MESSAGES；eventType=MODEL_REQUEST_FINISHED"
        val wrongEvent = prefix + "requestId=valid-123；eventType=MESSAGE_SEND_COMPLETED"
        for (log in listOf(duplicated, invalid)) {
            val event = RunLogBudgetPolicy.toEvent(log, "RUN_GUARD", 1, 1, 1)
            assertEquals("RUN_GUARD", event.traceId)
            assertEquals("AI_REPLY_PRIVATE_MESSAGES", event.taskId)
            assertEquals("MODEL_REQUEST_FINISHED", event.eventType)
        }
        val spoofed = RunLogBudgetPolicy.toEvent(wrongComponent, "RUN_GUARD", 2, 2, 2)
        assertEquals("RUN_GUARD", spoofed.traceId)
        assertEquals("RUN_GUARD", spoofed.taskId)
        assertEquals("MODEL_REQUEST_FINISHED", spoofed.eventType)
        val crossed = RunLogBudgetPolicy.toEvent(wrongEvent, "RUN_GUARD", 3, 3, 3)
        assertEquals("valid-123", crossed.traceId)
        assertEquals("MESSAGE_SEND_COMPLETED", crossed.eventType)
    }

    @Test
    fun structuredNodeEvidenceLongerThanLegacyFourKbLimitIsPreserved() {
        val value = "AI 模式节点树明细：" + "node-evidence/0/1/2;class=TextView;flags=visible || ".repeat(90)
        val event = RunLogBudgetPolicy.toEvent(
            message = value,
            runId = "RUN_NODE_TREE",
            sequence = 1,
            timestampEpochMs = 1,
            elapsedRealtimeMs = 1
        )

        assertEquals(value, event.message)
        assertTrue(RunLogBudgetPolicy.utf8Size(event.message) > 4 * 1024)
        assertTrue(RunLogBudgetPolicy.utf8Size(event.message) < RunLogBudgetPolicy.MAX_RUN_EVENT_RECORD_BYTES)
    }

    @Test
    fun sampleArchiveBudgetsAllowMoreRuntimeLogsAndNodeTrees() {
        assertTrue(RunLogBudgetPolicy.MAX_SAMPLE_RUNTIME_LOG_RECORD_BYTES >= 32 * 1024)
        assertTrue(RunLogBudgetPolicy.MAX_SAMPLE_RUNTIME_LOG_BYTES >= 8 * 1024 * 1024)
        assertTrue(RunLogBudgetPolicy.MAX_SAMPLE_RUNTIME_LOG_ENTRIES >= 2_500)
        assertTrue(RunLogBudgetPolicy.MAX_SAMPLE_NODE_TREE_SAMPLES >= 64)
        assertEquals(16, RunLogBudgetPolicy.MAX_SAMPLE_STANDARD_NODE_TREE_SAMPLES)
    }

    @Test
    fun successfulReadOnlyOcrSummaryWithZeroFailuresRemainsInfo() {
        val message = "收到招呼只读 OCR 采集：样本=1；读取状态=SUCCESS；消息行=1；" +
            "OCR目标=1；已识别=1；失败=0；截断=false；唯一身份=已验证；未调用 AI 消息回调，不输入、不发送"
        assertEquals(RunLogLevel.INFO, RunLogBudgetPolicy.inferLevel(message))
        assertEquals(RunLogLevel.INFO, RunLogBudgetPolicy.inferLevel("OCR采集汇总：OCR失败区域=0"))
        assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel("诊断记录：截断=true"))
    }

    @Test
    fun nonZeroFailureCounterStillProducesError() {
        val message = "收到招呼只读 OCR 采集：读取状态=PARTIAL；已识别=1；失败=1；截断=false"
        assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel(message))
    }

    @Test
    fun asynchronousReceivedGreetingsNavigationWaitIsInfoNotFalseError() {
        val message = "收到的招呼导航：入口点击已提交，等待异步进入 NewSayHiCardActivity；" +
            "当前过渡 Activity=NewSayHiSessionListActivity；elapsed=1370ms；不执行主聊天列表身份失败判定"
        assertEquals(RunLogLevel.INFO, RunLogBudgetPolicy.inferLevel(message))
        assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel(
            "$message；页面切换失败：IllegalStateException"
        ))
    }

    @Test
    fun exhaustedSnapshotRecoveryIsWarningWhileIntermediateRetriesRemainInfo() {
        assertEquals(RunLogLevel.INFO, RunLogBudgetPolicy.inferLevel(
            "AI 页面观察[SNAPSHOT_RECOVERY]：页面快照为空；retry=1/3；350ms 后重新获取"
        ))
        assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel(
            "AI 页面观察[SNAPSHOT_RECOVERY_EXHAUSTED]：连续 3 次快照恢复仍为空"
        ))
    }

    @Test
    fun completedGestureWithCallbackDrainTimeoutFalseRemainsInfo() {
        assertEquals(
            RunLogLevel.INFO,
            RunLogBudgetPolicy.inferLevel(
                "手势平台终态已确认；platformResult=COMPLETED；businessResult=COMPLETED；callbackAfterDrainTimeout=false"
            )
        )
        assertEquals(
            RunLogLevel.WARN,
            RunLogBudgetPolicy.inferLevel("手势回调等待；callbackAfterDrainTimeout=true")
        )
    }


    @Test
    fun observationQualityStatesAreWarningsRatherThanRuntimeErrors() {
        val directionUnknown = "AI 模式消息读取：状态=DIRECTION_UNKNOWN；方向不明=7；" +
            "OCR失败区域=0；最新对方文字消息=无/不确定"
        val partialOcr = "AI 模式消息读取：状态=OCR_PARTIAL；方向不明=6；" +
            "OCR已识别区域=6；OCR失败区域=1；OCR状态=部分 OCR 目标未产生有效文字或文本框"

        assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel(directionUnknown))
        assertEquals(RunLogCategory.DATA_QUALITY, RunLogBudgetPolicy.inferCategory(directionUnknown))
        assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel(partialOcr))
        assertEquals(RunLogCategory.DATA_QUALITY, RunLogBudgetPolicy.inferCategory(partialOcr))
    }

    @Test
    fun privateRowObservationWarningsDoNotHideRealFailures() {
        val retry = "AI 私聊异常会话[INCOMPLETE_UNREAD_RETRYABLE]：unresolved=1；cacheWrite=false；保持检查点"
        val blocked = "AI 私聊异常会话[ROW_SCOPED_BLOCK]：仅隔离待复核会话；禁止提前完成本轮"
        val relocation = "AI 私聊异常会话[RELOCATION_WAIT]：已确认顶部但原异常未解决；按现有退避等待下一次新鲜列表观察"
        for (message in listOf(retry, blocked, relocation)) {
            assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel(message))
            assertEquals(RunLogCategory.DATA_QUALITY, RunLogBudgetPolicy.inferCategory(message))
            assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel("$message；读取失败"))
            assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel("$message；IllegalStateException"))
            assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel("$message；写入失败"))
            assertEquals(RunLogLevel.FATAL, RunLogBudgetPolicy.inferLevel("$message；FATAL"))
        }
        assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel("AI 私聊异常会话[OTHER]：异常"))
    }

    @Test
    fun t05PrivateRowRecoveryTransitionsAreInfoButActualFailuresStayVisible() {
        val messages = listOf(
            "AI 私聊异常会话[RELOCATION_ORIGIN_VERIFIED]：已重新找到目标或确认已读边界；保留未解决身份",
            "AI 私聊异常会话[RELOCATION_STARTED]：保留原轮次、已处理记录与未决身份；重新寻找待处理目标，找到后立即反向处理",
            "AI 私聊异常会话[DEFERRED_WORK_HANDOFF]：局部待复核身份不计为完成；保留检查点并安全交接"
        )
        for (message in messages) {
            assertEquals(RunLogLevel.INFO, RunLogBudgetPolicy.inferLevel(message))
            assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel("$message；写入失败"))
            assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel("$message；IllegalStateException"))
            assertEquals(RunLogLevel.FATAL, RunLogBudgetPolicy.inferLevel("$message；FATAL"))
            assertTrue(RunLogBudgetPolicy.inferLevel("$message；TIMEOUT") != RunLogLevel.INFO)
        }
    }

    @Test
    fun t05CombinedPrivateRowDecisionRetainsWarningAndScope() {
        val prefix = "AI 私聊异常会话[INCOMPLETE_UNREAD_RETRYABLE]：unresolved=1；cacheWrite=false；保持检查点，待原行新鲜可操作证据确认；scope="
        for (scope in listOf(
            "ROW_SCOPED_BLOCK；仅隔离待复核会话；其余列表动作仍须通过原有窗口、租约与手势门禁；禁止提前完成本轮",
            "LIST_EVIDENCE_INSUFFICIENT；缺少独立完整行证据或存在无法安全跨视口匹配的匿名行；保持原恢复门禁"
        )) {
            val message = prefix + scope
            assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel(message))
            assertEquals(RunLogCategory.DATA_QUALITY, RunLogBudgetPolicy.inferCategory(message))
            assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel("$message；读取失败"))
        }
    }

    @Test
    fun receivedGreetingsNavigationPauseAfterTimeoutIsWarning() {
        val message = "收到的招呼导航暂停：异步页面切换等待失败或超时；不把中间页面当作消息列表"

        assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel(message))
        assertEquals(RunLogCategory.NAVIGATION, RunLogBudgetPolicy.inferCategory(message))
    }

    @Test
    fun concreteExceptionStillOverridesObservationQualityWarning() {
        assertEquals(
            RunLogLevel.ERROR,
            RunLogBudgetPolicy.inferLevel("AI 模式消息读取：状态=OCR_PARTIAL；OCR解析异常：IllegalStateException")
        )
    }

    @Test
    fun explicitErrorSeverityIsNotDowngradedWithObservationQualityText() {
        val message = "[ERROR] AI 模式消息读取：状态=DIRECTION_UNKNOWN；OCR失败区域=0"
        assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel(message))
    }


    @Test
    fun identityObserveWaitingWithNegatedFailureIsInfoWithoutHidingRealFailures() {
        val waiting = "AI 联系人身份采集[OBSERVE_WAITING]：事务仍在进行；不返回失败原因"
        val event = RunLogBudgetPolicy.toEvent(
            waiting, "RUN_IDENTITY_WAIT", 1, 1, 1
        )
        assertEquals(RunLogLevel.INFO, event.level)
        assertEquals(null, event.result)
        assertTrue(RunLogBudgetPolicy.isBenignIdentityObservationWait(waiting))
        // The negation must not suppress real failures or other uncertain observations.
        assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel(
            "$waiting；资料页读取失败：IllegalStateException"
        ))
        assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel(
            "$waiting；状态=UNKNOWN"
        ))
        assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel(
            "其他模块：不返回失败原因"
        ))
        assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel(
            "AI 联系人身份采集[OBSERVE_WAITING]：资料页读取失败"
        ))
    }

    @Test
    fun routineReadOnlyReadinessWaitIsInfoButActualRejectionAndFailuresRemainVisible() {
        val waiting = "目标应用就绪状态[TRANSITION]：READY->STARTING；mode=AI_REPLY；" +
            "package=com.immomo.momo；activity=UNKNOWN；windowId=3083；pageGeneration=24；" +
            "reason=当前 Activity 身份尚未确认"
        assertEquals(RunLogLevel.INFO, RunLogBudgetPolicy.inferLevel(waiting))
        assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel(
            "自主手势派发拒绝[APP_NOT_READY]：status=STARTING；mode=AI_REPLY；windowId=3083；reason=当前 Activity 身份尚未确认"
        ))
        assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel("$waiting；读取失败"))
        assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel("$waiting；读取异常：IllegalStateException"))
        assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel("$waiting；TIMEOUT"))
        assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel(
            waiting.replace("READY->STARTING", "READY->BLOCKED")
        ))
    }

    @Test
    fun routineLegacyObservationsDoNotClaimIncidentSlotsButRealWarningsDo() {
        val scroll = "22:24:24.795  列表滚动 操作区域：内容列表 说明：检测到内容列表的滚动位置或可见项目发生变化。" +
            "\u001f原始事件名=TYPE_VIEW_SCROLLED；事件类型值=4096；来源应用=com.immomo.momo；" +
            "原始控件类名=androidx.recyclerview.widget.RecyclerView；当前 Activity=com.immomo.momo.maintab.MaintabActivity；" +
            "AI Reply 仅将目标事件用于页面结构观察；UNKNOWN 不参与任务调度；控件坐标范围=[0,156][720,1486]；" +
            "控件 ViewId=com.immomo.momo:id/recyclerview；控件能力=可滚动；注意：这是控件边界，不是手指触摸坐标"
        val routine = listOf(
            scroll,
            "22:22:48.941  导航事务[UNMATCHED]：未找到唯一来源点击；package=com.immomo.momo；targetActivity=com.immomo.momo.message.activity.ChatSettingActivity；sourcePageGeneration=5；targetPageGeneration=6；targetWindowId=97；transitionAtUptimeMs=37750670",
            "22:22:57.540  统一页面恢复[UNMATCHED_OBSERVATION]：未登记导航；targetActivity=com.immomo.momo.message.activity.ChatActivity；等待目标页面指纹，不直接判定UNKNOWN或恢复",
            "22:22:52.876  收到的招呼入口位置记忆[OBSERVED]：previous=UNKNOWN;position=UNKNOWN;reason=NO_CONFIRMED_BASELINE",
            "22:22:51.822  AI Reply 完整模型链路已启动：普通聊天按底部至顶部扫描；进入会话读取消息、调用模型并自动发送；样本目录=/storage/emulated/0/Android/data/com.freedom/files/Documents/FreedomSamples/runs/20261128-222251-67581083",
            "22:22:51.649  目标应用就绪状态[TRANSITION]：UNKNOWN->STARTING；mode=AI_REPLY；package=UNKNOWN；activity=UNKNOWN；windowId=-1；pageGeneration=-1；reason=AI Reply 页面运行时启动；等待目标应用正式就绪",
            "22:22:57.518  目标应用就绪状态[TRANSITION]：STARTING->UNKNOWN；mode=NONE；package=UNKNOWN；activity=UNKNOWN；windowId=-1；pageGeneration=-1；reason=检测到窗口或Activity变化；必须重新确认目标应用和业务页面就绪",
            "22:23:26.494  目标应用就绪状态[TRANSITION]：UNKNOWN->READY；mode=AI_REPLY；package=com.immomo.momo；activity=com.immomo.momo.maintab.MaintabActivity；windowId=83；pageGeneration=10；reason=目标应用前台静默5000ms已完成，Activity、窗口及业务页面条件均已确认"
        )
        for ((index, message) in routine.withIndex()) {
            val event = RunLogBudgetPolicy.toEvent(message, "run", index.toLong() + 1, 100L, 100L)
            assertEquals(message, RunLogLevel.INFO, event.level)
            assertEquals(null, RunIncidentEvidencePolicy.triggerLevel(event))
            val legacyWarning = event.copy(level = RunLogLevel.WARN, result = "WARNING_OR_UNCERTAIN")
            assertEquals(null, RunIncidentEvidencePolicy.triggerLevel(legacyWarning))
            assertEquals(RunLogLevel.WARN, RunIncidentEvidencePolicy.triggerLevel(
                legacyWarning.copy(severitySource = RunLogSeveritySource.PRODUCER_DECLARED)
            ))
            for (suffix in listOf("；TIMEOUT", "；读取失败")) {
                val failure = RunLogBudgetPolicy.toEvent(message + suffix, "run", 100L, 200L, 200L)
                assertTrue(failure.level != RunLogLevel.INFO)
                assertTrue(RunIncidentEvidencePolicy.triggerLevel(failure) != null)
            }
        }
        val actualFailure = RunLogBudgetPolicy.toEvent(
            "22:23:58.948  PRIVATE_INTERCEPTION WAIT stage=INTERCEPTION_TAP_SWITCH;reason=INTERCEPTION_SETTINGS_STATE_UNKNOWN",
            "run", 101L, 200L, 200L
        )
        assertEquals(RunLogLevel.WARN, RunIncidentEvidencePolicy.triggerLevel(actualFailure))
    }

    @Test
    fun exactGreetingMilestonesDoNotConsumeIncidentBudgetButFailuresStillDo() {
        val messages = listOf(
            "收到的招呼入口位置记忆[OBSERVED]：previous=UNKNOWN;position=UNKNOWN;reason=NO_CONFIRMED_BASELINE;searchPosition=ABOVE",
            "收到的招呼入口位置记忆[OBSERVED]：previous=UNKNOWN;position=VISIBLE;reason=ENTRY_VISIBLE;searchPosition=VISIBLE",
            "收到招呼业务导航[CHAT_DETAIL_VERIFIED]：联系人ID、聊天标题、窗口和任务租约已复核；保留收到招呼任务继续读取消息",
            "AI 发送确认[READ_ONLY_RECHECK]：当前目标聊天与任务租约已验证；重新读取消息，不发送",
            "GREETING_SEND_FACT_PERSISTED：已确认发送事实落盘；尚未确认安全返回"
        )
        for (message in messages) {
            val normal = RunLogBudgetPolicy.toEvent("23:13:23.403  " + message, "run", 1L, 100L, 100L)
            assertEquals(message, RunLogLevel.INFO, normal.level)
            assertEquals(null, RunIncidentEvidencePolicy.triggerLevel(normal))
            assertEquals(RunLogLevel.WARN, RunIncidentEvidencePolicy.triggerLevel(
                normal.copy(level = RunLogLevel.WARN, severitySource = RunLogSeveritySource.PRODUCER_DECLARED)))
            for (suffix in listOf("；TIMEOUT", "；读取失败")) {
                val failure = RunLogBudgetPolicy.toEvent(message + suffix, "run", 2L, 200L, 200L)
                assertTrue(failure.level != RunLogLevel.INFO)
                assertTrue(RunIncidentEvidencePolicy.triggerLevel(failure) != null)
            }
        }
        assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel(
            "收到的招呼入口位置记忆[OBSERVED]：previous=ABOVE;position=UNKNOWN;reason=MOVEMENT_UNPROVEN;searchPosition=ABOVE"))
    }

    @Test
    fun normalStartupDirectoryIsMetadataAndAppendedFailureIsNotHidden() {
        val startup = "AI Reply 完整模型链路已启动：普通聊天按底部至顶部扫描；进入会话读取消息、调用模型并自动发送；样本目录="
        val directory = "/storage/emulated/0/Android/data/com.freedom/files/Documents/FreedomSamples/runs/20261128-222251-67581083"
        for (message in listOf(startup + directory, "22:22:51.822  " + startup + directory)) {
            assertTrue(RunLogBudgetPolicy.isRoutineLegacyObservation(message))
            assertEquals(RunLogLevel.INFO, RunLogBudgetPolicy.inferLevel(message))
            assertEquals(RunLogLevel.INFO, RunLogBudgetPolicy.toEvent(message, "run", 1, 100, 100).level)
            assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel("$message；TIMEOUT"))
            assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel("$message；读取失败"))
        }
        // Path components are metadata, even if they resemble failure keywords.
        val keywordDirectory = directory.replace("/Documents/", "/Documents/ERROR/")
        assertEquals(RunLogLevel.INFO, RunLogBudgetPolicy.inferLevel(startup + keywordDirectory))
        assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel(startup + keywordDirectory + "；读取失败"))
        assertTrue(!RunLogBudgetPolicy.isRoutineLegacyObservation(startup + directory + " TIMEOUT"))
        assertTrue(!RunLogBudgetPolicy.isRoutineLegacyObservation(startup + directory + "；取消"))
        assertTrue(!RunLogBudgetPolicy.isRoutineLegacyObservation(startup + directory + "；状态=UNKNOWN"))
        assertTrue(!RunLogBudgetPolicy.isRoutineLegacyObservation(startup + ""))
    }

    @Test
    fun acceptedRecoveryProgressDoesNotCreateAnotherIncident() {
        val transitions = listOf(
            Triple("CheckpointLoaded", "ACTIVE", "RECOVERING"),
            Triple("VerificationStarted", "RECOVERING", "VERIFYING"),
            Triple("VerificationSample", "VERIFYING", "VERIFYING"),
            Triple("ResumeRequested", "VERIFYING", "RESUMING"),
            Triple("ResumeCompleted", "RESUMING", "ACTIVE")
        )
        for (reason in listOf("GESTURE_SCROLL_CANCELLED", "EMPTY_SNAPSHOT")) {
            for ((outcome, before, after) in transitions) {
                val message = "23:13:47.409  recoveryType=recovery_event; outcome=$outcome; " +
                    "taskId=AI_REPLY_PRIVATE_MESSAGES; routeId=AI_REPLY_PRIVATE_MESSAGES; runGeneration=1; " +
                    "checkpointId=AI_REPLY_PRIVATE_MESSAGES:CHECKPOINT:1795878826784; observationGeneration=10; " +
                    "unknownReason=$reason; stateBefore=$before; stateAfter=$after; accepted=true"
                val event = RunLogBudgetPolicy.toEvent(message, "run", 1, 100, 100)
                assertEquals(message, RunLogLevel.INFO, event.level)
                assertEquals(null, RunIncidentEvidencePolicy.triggerLevel(event))
                val legacyWarning = event.copy(level = RunLogLevel.WARN)
                assertEquals(null, RunIncidentEvidencePolicy.triggerLevel(legacyWarning))
                assertEquals(RunLogLevel.WARN, RunIncidentEvidencePolicy.triggerLevel(
                    legacyWarning.copy(severitySource = RunLogSeveritySource.PRODUCER_DECLARED)
                ))
                assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel(message.replace("accepted=true", "accepted=false")))
                assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel(message + ";TIMEOUT"))
                assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel(message + ";读取失败"))
            }
        }
        val opening = "23:13:46.796  recoveryType=recovery_event; outcome=UnknownPage; " +
            "taskId=AI_REPLY_PRIVATE_MESSAGES; routeId=AI_REPLY_PRIVATE_MESSAGES; runGeneration=1; " +
            "checkpointId=AI_REPLY_PRIVATE_MESSAGES:CHECKPOINT:1795878826784; observationGeneration=9; " +
            "unknownReason=GESTURE_SCROLL_CANCELLED; stateBefore=ACTIVE; stateAfter=RECOVERING; accepted=true"
        assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel(opening))
    }

    @Test
    fun inferLevelAndCategoryAreDeterministic() {
        assertEquals(RunLogLevel.ERROR, RunLogBudgetPolicy.inferLevel("OCR 解析失败：IllegalStateException"))
        assertEquals(RunLogCategory.ERROR, RunLogBudgetPolicy.inferCategory("节点检索失败"))
        assertEquals(RunLogLevel.WARN, RunLogBudgetPolicy.inferLevel("事件提纯[DEDUP]"))
    }
}
