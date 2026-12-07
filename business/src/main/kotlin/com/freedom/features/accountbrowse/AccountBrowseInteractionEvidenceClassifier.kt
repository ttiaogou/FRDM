package com.freedom.features.accountbrowse

import com.freedom.core.accessibility.events.AccessibilityEventEnvelope
import com.freedom.core.accessibility.events.AccessibilityEventType

/** Typed facts for the existing interaction classifier; the category string is a log projection. */
enum class AccountBrowseInteractionKind {
    SELF_CLICK_LEDGER_MATCH, PROGRAMMATIC_ACTION_ASSOCIATED, STARTUP_OR_LAYOUT_EVENT,
    TOUCH_CORRELATED_CLOSE_CONTROL_CLICK, CLOSE_CONTROL_CLICK_UNCONFIRMED,
    TOUCH_CORRELATED_SCROLL, TOUCH_CORRELATED_CLICK, TOUCH_CORRELATED_TARGET_EVENT,
    POSSIBLE_DELAYED_PROGRAMMATIC_SCROLL, UNATTRIBUTED_TARGET_SCROLL, UNATTRIBUTED_TARGET_INTERACTION
}

data class AccountBrowseInteractionEvidence(
    val kind: AccountBrowseInteractionKind,
    val description: String,
    val hasIndependentTouchEvidence: Boolean = false,
    val isCloseControlCandidate: Boolean = false,
    val hasTouchOverlap: Boolean = false
) {
    val category: String get() = kind.name
}

/**
 * Describes the evidence available for a target-app interaction without changing the
 * existing recovery safety gate. In particular, a possible delayed programmatic scroll
 * is an unknown-origin clue, not proof of a human actor or a self-injected action.
 */
class AccountBrowseInteractionEvidenceClassifier(
    private val eventClassifier: AccountBrowseInteractionEventClassifier =
        AccountBrowseInteractionEventClassifier()
) {

    fun classifyTargetEvent(
        event: AccessibilityEventEnvelope,
        now: Long,
        isRecyclerView: Boolean,
        context: AccountBrowseInteractionContext,
        lastProgrammaticScrollAt: Long,
        lastProgrammaticScrollLabel: String
    ): AccountBrowseInteractionEvidence {
        val hasTouch = hasIndependentTouchEvidence(now, context)
        val overlap = context.lastGlobalTouchDuringGesture && context.lastGlobalTouchEventAt > 0L &&
            now - context.lastGlobalTouchEventAt in 0..GLOBAL_TOUCH_EVENT_ASSOCIATION_MS
        val closeControlCandidate = event.type == AccessibilityEventType.VIEW_CLICKED &&
            hasCloseControlSemantics(event)

        if (!eventClassifier.requiresInteractionRecheck(event, now, context) &&
            eventClassifier.isVerifiedSelfClick(event, context.touchActive)) {
            return AccountBrowseInteractionEvidence(
                kind = AccountBrowseInteractionKind.SELF_CLICK_LEDGER_MATCH,
                description = "点击事件已匹配实际平台手势账本；actionId=${event.inputOriginDecision?.actionId}"
            )
        }
        if (eventClassifier.isProgrammaticInteractionEvent(event.type, now, context)) {
            val touchOverlap = when {
                hasTouch -> "；同时存在近期独立全局触摸证据，无法区分自动动作反馈与同期人工触摸"
                overlap -> "；同期触摸来源待确认，不能排除外部触摸"
                else -> ""
            }
            return AccountBrowseInteractionEvidence(
                kind = AccountBrowseInteractionKind.PROGRAMMATIC_ACTION_ASSOCIATED,
                description = "与 Freedom 自动动作关联的事件；动作=${context.programmaticActionLabel.ifBlank { "自动动作" }}；当前处于原有程序动作关联窗口或自动滑动确认阶段；不据此认定为人工操作$touchOverlap",
                hasIndependentTouchEvidence = hasTouch,
                hasTouchOverlap = overlap
            )
        }

        val startupSuppression = eventClassifier.startupScrollSuppressionLog(
            eventType = event.type,
            now = now,
            isRecyclerView = isRecyclerView,
            context = context
        )
        if (startupSuppression != null && !eventClassifier.requiresInteractionRecheck(event, now, context)) {
            return AccountBrowseInteractionEvidence(
                kind = AccountBrowseInteractionKind.STARTUP_OR_LAYOUT_EVENT,
                description = "$startupSuppression；此事件按现有启动/页面验证策略处理，不单独认定为人工操作"
            )
        }

        if (closeControlCandidate) {
            val touchDescription = if (hasTouch) {
                "存在近期全局触摸证据=${context.lastGlobalTouchEventName}"
            } else {
                "没有收到独立全局触摸证据"
            }
            return AccountBrowseInteractionEvidence(
                kind = if (hasTouch) AccountBrowseInteractionKind.TOUCH_CORRELATED_CLOSE_CONTROL_CLICK else AccountBrowseInteractionKind.CLOSE_CONTROL_CLICK_UNCONFIRMED,
                description = "检测到目标控件点击事件，控件文本/描述/ViewId 含关闭或跳过语义；$touchDescription；只能标记为关闭控件点击候选，不能确认是否关闭了广告",
                hasIndependentTouchEvidence = hasTouch,
                isCloseControlCandidate = true,
                hasTouchOverlap = overlap
            )
        }

        if (hasTouch) {
            val kind = when {
                event.type == AccessibilityEventType.VIEW_SCROLLED && isRecyclerView -> AccountBrowseInteractionKind.TOUCH_CORRELATED_SCROLL
                event.type == AccessibilityEventType.VIEW_CLICKED -> AccountBrowseInteractionKind.TOUCH_CORRELATED_CLICK
                else -> AccountBrowseInteractionKind.TOUCH_CORRELATED_TARGET_EVENT
            }
            return AccountBrowseInteractionEvidence(
                kind = kind,
                description = "目标应用控件事件与近期全局触摸事件在时间上相关；最近触摸事件=${context.lastGlobalTouchEventName}；系统未提供手指坐标，无法确认具体触点或操作目标",
                hasIndependentTouchEvidence = true,
                hasTouchOverlap = overlap
            )
        }

        if (event.type == AccessibilityEventType.VIEW_SCROLLED && isRecyclerView) {
            val elapsedSinceProgrammaticScroll = now - lastProgrammaticScrollAt
            if (lastProgrammaticScrollAt > 0L &&
                elapsedSinceProgrammaticScroll in 0..DELAYED_PROGRAMMATIC_SCROLL_DIAGNOSTIC_WINDOW_MS
            ) {
                return AccountBrowseInteractionEvidence(
                    kind = AccountBrowseInteractionKind.POSSIBLE_DELAYED_PROGRAMMATIC_SCROLL,
                    description = "距最近一次 Freedom 自动滚动动作 ${elapsedSinceProgrammaticScroll}ms；动作=${lastProgrammaticScrollLabel.ifBlank { "自动滚动" }}；可能是延迟滚动反馈，但证据不足以确认；来源仍未知，不据此认定为人工操作或自主动作",
                    hasTouchOverlap = overlap
                )
            }
            return AccountBrowseInteractionEvidence(
                kind = AccountBrowseInteractionKind.UNATTRIBUTED_TARGET_SCROLL,
                description = "检测到目标应用 RecyclerView 滚动事件，但没有独立全局触摸证据，也没有落在自动滚动诊断关联窗口内；来源未知；控件滚动事件不等于手指坐标，仅用于安全复核",
                hasTouchOverlap = overlap
            )
        }

        return AccountBrowseInteractionEvidence(
            kind = AccountBrowseInteractionKind.UNATTRIBUTED_TARGET_INTERACTION,
            description = "检测到目标应用控件交互事件，但没有独立全局触摸证据，也未匹配到已知 Freedom 自动动作；事件来源未知，仅用于安全复核，不认定为人工操作",
            hasTouchOverlap = overlap
        )
    }

    fun describePageTransition(
        now: Long,
        lastGlobalTouchEventAt: Long,
        lastGlobalTouchEventName: String,
        lastGlobalTouchDuringGesture: Boolean,
        lastTargetInteractionAt: Long,
        lastTargetInteractionKind: AccountBrowseInteractionKind?,
        lastTargetInteractionDescription: String
    ): String {
        val targetInteractionAge = now - lastTargetInteractionAt
        if (lastTargetInteractionAt > 0L &&
            targetInteractionAge in 0..PAGE_TRANSITION_ASSOCIATION_WINDOW_MS &&
            (lastTargetInteractionKind == AccountBrowseInteractionKind.TOUCH_CORRELATED_CLOSE_CONTROL_CLICK ||
                lastTargetInteractionKind == AccountBrowseInteractionKind.CLOSE_CONTROL_CLICK_UNCONFIRMED)
        ) {
            return "页面切换发生在关闭语义候选点击后 ${targetInteractionAge}ms；前序证据=$lastTargetInteractionDescription；只能判断为疑似关闭控件点击后的页面变化，不能确认是广告关闭"
        }

        val touchAge = now - lastGlobalTouchEventAt
        val independentTouch = lastGlobalTouchEventAt > 0L &&
            touchAge in 0..GLOBAL_TOUCH_EVENT_ASSOCIATION_MS &&
            !lastGlobalTouchDuringGesture
        if (independentTouch) {
            return "页面切换发生在全局触摸事件=${lastGlobalTouchEventName} 后 ${touchAge}ms；只能确认时间相邻，无法定位具体按钮或确认页面切换原因"
        }

        if (lastTargetInteractionAt > 0L &&
            targetInteractionAge in 0..PAGE_TRANSITION_ASSOCIATION_WINDOW_MS
        ) {
            return "页面切换发生在最近目标控件交互后 ${targetInteractionAge}ms；前序证据=$lastTargetInteractionDescription；仅表示时间相关，不证明因果关系"
        }

        return "仅确认 Activity 发生变化；没有可关联的近期触摸或目标控件交互证据，来源未知"
    }

    private fun hasIndependentTouchEvidence(
        now: Long,
        context: AccountBrowseInteractionContext
    ): Boolean {
        if (context.touchActive) return true
        if (context.lastGlobalTouchDuringGesture) return false
        val elapsed = now - context.lastGlobalTouchEventAt
        return context.lastGlobalTouchEventAt > 0L && elapsed in 0..GLOBAL_TOUCH_EVENT_ASSOCIATION_MS
    }

    private fun hasCloseControlSemantics(event: AccessibilityEventEnvelope): Boolean {
        val evidence = buildList {
            event.source?.viewId?.let(::add)
            event.source?.text?.let(::add)
            event.source?.contentDescription?.let(::add)
            event.contentDescription?.let(::add)
            addAll(event.eventText)
        }.joinToString(" ").lowercase()
        return CLOSE_CONTROL_HINTS.any(evidence::contains)
    }

    private companion object {
        const val GLOBAL_TOUCH_EVENT_ASSOCIATION_MS = 1_500L
        const val PAGE_TRANSITION_ASSOCIATION_WINDOW_MS = 2_000L
        const val DELAYED_PROGRAMMATIC_SCROLL_DIAGNOSTIC_WINDOW_MS = 3_500L
        val CLOSE_CONTROL_HINTS = setOf("关闭", "close", "dismiss", "跳过", "skip")
    }
}
