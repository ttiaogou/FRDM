package com.freedom.adapters.social.momo

/**
 * Page-aware popup-candidate rules for the known Momo received-greetings profile-card deck.
 *
 * The profile Activity exposes several overlapping, preloaded cards below one visible card.
 * Those carousel layers and their centered descendants are normal page content, not independent
 * popup windows. Only their geometric overlay heuristic is suppressed; explicit Dialog/Popup
 * classes, unknown dismissable nodes, and all candidates outside the deck remain inspectable.
 */
internal object MomoPopupCandidatePolicy {
    const val SAY_HI_CARD_STACK_VIEW_ID = "com.immomo.momo:id/slideStackView"

    private val SAFE_CLOSE_LABELS = setOf(
        "关闭", "关闭弹窗", "关闭广告", "取消", "暂不", "暂不升级", "稍后", "稍后再说",
        "以后再说", "知道了", "我知道了", "×", "✕", "x", "X", "Close", "close", "Dismiss", "dismiss"
    )
    private val CRITICAL_CUES = setOf(
        "权限", "授权", "允许", "同意", "隐私", "协议", "支付", "充值", "购买",
        "删除", "注销", "退出登录", "身份验证", "安全验证", "实名认证", "确认提交",
        "确定要", "是否删除", "是否退出", "登录", "绑定手机号", "开启定位", "开启相机"
    )
    private val POPUP_CONTENT_CUES = setOf(
        "温馨提示", "系统提示", "公告", "新版本", "版本升级", "弹窗",
        "广告", "跳过广告", "开屏", "推广", "sponsored", "advertisement", "立即下载", "立即安装"
    )
    private val ADVERTISING_CUES = setOf(
        "广告", "跳过广告", "开屏", "推广", "sponsored", "advertisement", "立即下载", "立即安装"
    )

    /** Raw hierarchy facts are shared; page-aware scoring below stays a separate safety policy. */
    fun isDialogLikeClassName(className: String): Boolean {
        val simple = className.substringAfterLast('.')
        return simple.contains("Dialog", ignoreCase = true) ||
            simple.contains("Popup", ignoreCase = true) ||
            simple.contains("BottomSheet", ignoreCase = true)
    }

    fun isCenteredOverlay(left: Int, top: Int, right: Int, bottom: Int,
                          screenWidth: Int, screenHeight: Int): Boolean {
        val width = right - left
        val height = bottom - top
        val centerX = (left + right) shr 1
        val centerY = (top + bottom) shr 1
        return width >= (screenWidth * 0.55f).toInt() && width < (screenWidth * 0.99f).toInt() &&
            height >= (screenHeight * 0.16f).toInt() && height < (screenHeight * 0.88f).toInt() &&
            kotlin.math.abs(centerX - screenWidth / 2) <= (screenWidth * 0.20f).toInt() &&
            centerY in (screenHeight * 0.20f).toInt()..(screenHeight * 0.82f).toInt()
    }

    fun structuralCandidateScore(dismissable: Boolean, dialogClass: Boolean, centeredOverlay: Boolean): Int =
        when {
            dismissable -> 100
            dialogClass -> 90
            centeredOverlay -> 20
            else -> 0
        }

    fun hasCriticalCue(values: Iterable<String>): Boolean =
        values.any { value -> CRITICAL_CUES.any { cue -> value.contains(cue, ignoreCase = true) } }

    fun hasPopupContentCue(values: Iterable<String>): Boolean =
        values.any { value -> POPUP_CONTENT_CUES.any { cue -> value.contains(cue, ignoreCase = true) } }

    fun hasAdvertisingCue(values: Iterable<String>): Boolean =
        values.any { value -> ADVERTISING_CUES.any { cue -> value.contains(cue, ignoreCase = true) } }

    fun isSafeCloseControl(label: String, viewId: String): Boolean {
        val safeLabel = SAFE_CLOSE_LABELS.any { label.equals(it, ignoreCase = true) }
        val safeId = viewId.substringAfterLast('/').let { id ->
            id.contains("close", ignoreCase = true) || id.contains("dismiss", ignoreCase = true) ||
                id.contains("cancel", ignoreCase = true)
        }
        return (safeLabel || safeId) && !CRITICAL_CUES.any { cue -> label.contains(cue, ignoreCase = true) }
    }

    private val EXPECTED_CARD_DECK_VIEW_IDS = setOf(
        SAY_HI_CARD_STACK_VIEW_ID,
        "com.immomo.momo:id/slide_card_container",
        "com.immomo.momo:id/slidecard_layout",
        "com.immomo.momo:id/rv_card_content",
        "com.immomo.momo:id/slide_like_container",
        "com.immomo.momo:id/slide_dislike_container",
        "com.immomo.momo:id/top_bar_container",
        "com.immomo.momo:id/ai_reply_section",
        "com.immomo.momo:id/svga_like_bg"
    )


    private val CHAT_INLINE_CARD_CUES = setOf("是否关注对方", "相遇成功", "聊天助手")

    /** True only for the target app's known inline chat cards; this is not a blanket dialog bypass. */
    fun isInsideKnownChatInlineCard(
        activityClass: String?,
        inherited: Boolean,
        text: String,
        description: String
    ): Boolean {
        if (activityClass != "com.immomo.momo.message.activity.ChatActivity") return false
        if (inherited) return true
        val evidence = "$text $description"
        return CHAT_INLINE_CARD_CUES.any { evidence.contains(it, ignoreCase = true) }
    }

    fun isFreedomOwnedOverlayPackage(packageName: String?): Boolean =
        packageName == "com.freedom" || packageName == "com.freedom.debug"

    fun chatCandidateScore(
        insideKnownInlineCard: Boolean,
        dismissable: Boolean,
        explicitDismissControl: Boolean,
        dialogClass: Boolean,
        centeredOverlay: Boolean
    ): Int = when {
        // Real Dialog/Popup semantics remain visible even when nested inside inline content.
        dialogClass -> structuralCandidateScore(false, dialogClass = true, centeredOverlay = false)
        insideKnownInlineCard -> 0
        dismissable && explicitDismissControl -> structuralCandidateScore(
            dismissable = true, dialogClass = false, centeredOverlay = false
        )
        // ChatActivity is a dense message surface. Geometry alone is not modal evidence there.
        centeredOverlay -> 0
        else -> 0
    }

    fun isInsideExpectedSayHiCardDeck(
        activityClass: String?,
        inherited: Boolean,
        viewId: String,
        confirmedSayHiCard: Boolean = false
    ): Boolean =
        (confirmedSayHiCard || activityClass == MomoSayHiPageContract.CARD_ACTIVITY) &&
            (inherited || viewId == SAY_HI_CARD_STACK_VIEW_ID)

    fun candidateScore(
        activityClass: String?,
        insideExpectedSayHiCardDeck: Boolean,
        viewId: String,
        dismissable: Boolean,
        dialogClass: Boolean,
        centeredOverlay: Boolean,
        confirmedSayHiCard: Boolean = false
    ): Int {
        val expectedDeckStructure = (confirmedSayHiCard || activityClass == MomoSayHiPageContract.CARD_ACTIVITY) &&
            insideExpectedSayHiCardDeck && viewId in EXPECTED_CARD_DECK_VIEW_IDS

        // Preserve the existing priority: dismissable evidence scores above Dialog class names.
        // Ignore it only for the known carousel's own structural nodes. Unknown dismissable
        // descendants remain candidates and are still checked.
        if (dismissable && !expectedDeckStructure) return structuralCandidateScore(
            dismissable = true, dialogClass = dialogClass, centeredOverlay = centeredOverlay
        )
        if (dialogClass) return structuralCandidateScore(false, dialogClass = true, centeredOverlay = false)

        // A centered rectangle is only a weak popup signal. Inside slideStackView it describes
        // the visible card, its preloaded neighbors, and their content regions, so ignore that
        // heuristic there while continuing to traverse and inspect every descendant.
        if (centeredOverlay && !insideExpectedSayHiCardDeck) return structuralCandidateScore(
            dismissable = false, dialogClass = false, centeredOverlay = true
        )
        return 0
    }

    fun isExpectedDeckCandidateSuppressed(
        activityClass: String?,
        insideExpectedSayHiCardDeck: Boolean,
        viewId: String,
        dismissable: Boolean,
        centeredOverlay: Boolean,
        dialogClass: Boolean,
        confirmedSayHiCard: Boolean = false
    ): Boolean {
        if ((!confirmedSayHiCard && activityClass != MomoSayHiPageContract.CARD_ACTIVITY) ||
            !insideExpectedSayHiCardDeck || dialogClass
        ) return false

        val knownDeckStructure = viewId in EXPECTED_CARD_DECK_VIEW_IDS
        return (centeredOverlay && !dismissable) || (dismissable && knownDeckStructure)
    }
}
