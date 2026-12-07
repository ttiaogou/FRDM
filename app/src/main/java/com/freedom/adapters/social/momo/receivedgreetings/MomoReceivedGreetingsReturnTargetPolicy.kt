package com.freedom.adapters.social.momo.receivedgreetings

import com.freedom.adapters.social.momo.MomoAppDescriptor
import com.freedom.adapters.social.momo.shared.navigation.MomoNavigationController

/** Structural evidence specific to the received-greetings page's physical return control. */
internal object MomoReceivedGreetingsReturnTargetPolicy {
    fun matches(facts: MomoNavigationController.ReturnCandidateFacts): Boolean {
        val node = facts.node
        val parent = facts.parent
        val grandparent = facts.grandparent
        val prefix = "${node.packageName}:id/"
        return node.className == "android.widget.ImageButton" && node.viewId.isBlank() &&
            facts.leftHeader && parent.viewId == prefix + "toolbar_id" &&
            grandparent?.viewId == prefix + "appbar_id" && facts.siblings.let { items ->
                items.any { it.text?.trim()?.matches(Regex("收到的招呼(?:\\s*[(（][0-9]+[+]?[)）])?")) == true } &&
                    items.any { it.viewId == prefix + "ic_toolbar_all_unread" } &&
                    items.any { it.viewId == prefix + "ic_toolbar_all_harass" }
            }
    }
}
