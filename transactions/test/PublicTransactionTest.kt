package com.freedom.transactions.navigation

import com.freedom.accessibility.api.*
import com.freedom.runtime.api.*
import com.freedom.transactions.profile.*
import com.freedom.transactions.conversation.chatSurface
import com.freedom.gesture.api.GestureStatus
import org.junit.Assert.*
import org.junit.Test

class PublicTransactionTest {
    private val screen = ScreenBounds(0, 0, 400, 800)
    private fun node(id: String, kind: String, bounds: ScreenBounds = screen, text: String? = null,
                     click: Boolean = false, long: Boolean = false, scroll: Boolean = false,
                     children: List<NodeSnapshot> = emptyList(), selected: Boolean = false,
                     editable: Boolean = false, forward: Boolean? = null, backward: Boolean? = null,
                     className: String = "android.widget.$kind") = NodeSnapshot(
        className, if (id.isBlank()) null else "$MOMO:id/$id", text, null, bounds, true,
        click, children, false, editable = editable, enabled = true, longClickable = long, scrollable = scroll,
        selected = selected, canScrollForward = forward, canScrollBackward = backward)
    private fun page(root: NodeSnapshot) = PageSnapshot(1, RuntimeGeneration(1), 1, 1,
        WindowSnapshot(1, MOMO, 1, screen, true, true), 1, root, 1)
    private fun profile(vararg fields: NodeSnapshot): PageSnapshot {
        val back = node("iv_back", "ImageView", ScreenBounds(10, 10, 50, 60), click = true)
        val header = node("collapsingToolbarLayout", "FrameLayout", children = listOf(
            node("toolbar_id", "ViewGroup", children = listOf(node("rl_toolbar", "RelativeLayout", children = listOf(back))))))
        val bar = node("appbar_layout", "LinearLayout", children = listOf(header, node("tabs", "HorizontalScrollView")))
        val list = node("", "RecyclerView", ScreenBounds(0, 240, 400, 800), scroll = true,
            children = fields.toList())
        val root = node("root_layout", "ViewGroup", children = listOf(bar,
            node("pagertabcontent", "ViewPager", children = listOf(list))))
        return page(node("", "FrameLayout", children = listOf(root)))
    }

    @Test fun profileIdRequiresRealLabelOrObservedNameIconHierarchy() {
        val number = node("name", "TextView", ScreenBounds(20, 300, 160, 330), "12345678")
        assertNull(profileId(checkNotNull(profileSurface(profile(number)))).value)
        val icon = node("icon", "ImageView", ScreenBounds(160, 300, 190, 330))
        val parent = node("", "LinearLayout", ScreenBounds(0, 280, 400, 350), click = true, long = true,
            children = listOf(number, icon))
        assertEquals("12345678", profileId(checkNotNull(profileSurface(profile(parent)))).value)
        val untrusted = node("", "LinearLayout", ScreenBounds(0, 280, 400, 350), click = true,
            children = listOf(number, icon))
        assertNull(profileId(checkNotNull(profileSurface(profile(untrusted)))).value)
        val labelled = node("label", "TextView", ScreenBounds(20, 370, 200, 400), "陌陌号：87654321")
        val conflict = profileId(checkNotNull(profileSurface(profile(parent, labelled))))
        assertTrue(conflict.conflict)
        assertNull(conflict.value)
    }

    @Test fun profileFingerprintDoesNotDependOnIdAndScrollExcludesFixedActions() {
        val fixed = node("", "TextView", ScreenBounds(20, 620, 180, 660), "对话")
        val surface = checkNotNull(profileSurface(profile(fixed)))
        assertNull(profileId(surface).value)
        assertEquals(ScreenBounds(0, 240, 400, 620), profileViewport(surface))
        assertNull(profileSurface(page(node("pagertabcontent", "ViewPager"))))
    }

    @Test fun returnControlsRequirePageContextAndUniqueClickableTarget() {
        val profile = checkNotNull(PageTree.read(profile()))
        assertEquals(ScreenBounds(10, 10, 50, 60), backControl(profile, ReturnSource.PROFILE))
        assertNull(backControl(profile, ReturnSource.CHAT))
        val flattened = page(node("", "FrameLayout", children = listOf(
            node("appbar_layout", "LinearLayout"),
            node("tabs", "HorizontalScrollView"),
            node("iv_back", "ImageView", ScreenBounds(10, 10, 50, 60), click = true)
        )))
        assertNotNull(profileSurface(flattened))
        assertEquals(ScreenBounds(10, 10, 50, 60), backControl(checkNotNull(PageTree.read(flattened)), ReturnSource.PROFILE))
        val wrong = node("iv_back", "ImageView", ScreenBounds(10, 10, 50, 60), click = true)
        assertNull(backControl(checkNotNull(PageTree.read(page(node("", "FrameLayout", children = listOf(wrong))))),
            ReturnSource.PROFILE))
        val button = node("", "ImageButton", ScreenBounds(10, 10, 50, 60), click = true)
        val chat = page(node("appbar_id", "FrameLayout", children = listOf(
            node("toolbar_id", "ViewGroup", children = listOf(button)))))
        assertEquals(button.bounds, backControl(checkNotNull(PageTree.read(chat)), ReturnSource.CHAT))
        val flatChat = page(node("toolbar_id", "ViewGroup", children = listOf(button)))
        assertEquals(button.bounds, backControl(checkNotNull(PageTree.read(flatChat)), ReturnSource.CHAT))
        val two = page(node("appbar_id", "FrameLayout", children = listOf(
            node("toolbar_id", "ViewGroup", children = listOf(button, button)))))
        assertNull(backControl(checkNotNull(PageTree.read(two)), ReturnSource.CHAT))
    }

    @Test fun completeLargePageRetainsNavigationAndComposerEvidence() {
        var deep = node("", "View")
        repeat(40) { deep = node("", "FrameLayout", children = listOf(deep)) }
        val back = node("", "ImageButton", ScreenBounds(10, 10, 50, 60), click = true)
        val header = node("appbar_id", "FrameLayout", children = listOf(
            node("toolbar_id", "ViewGroup", children = listOf(back))))
        val editor = node("message_ed_msgeditor", "EditText", ScreenBounds(20, 700, 300, 760), editable = true)
        val send = node("message_btn_sendtext", "Button", ScreenBounds(310, 700, 390, 760), click = true)
        val composer = node("editor_layout", "LinearLayout", children = listOf(editor, send))
        val large = page(node("", "FrameLayout", children = listOf(header, composer, deep) +
            List(1200) { node("", "View") }))
        assertEquals(back.bounds, backControl(checkNotNull(PageTree.read(large)), ReturnSource.CHAT))
        assertEquals(send.bounds, com.freedom.transactions.message.MomoComposer.resolve(large)?.send)
        val partial = large.copy(partialReason = ReadRejection.BUDGET_DEPTH)
        assertNull(PageTree.read(partial))
        assertNull(com.freedom.transactions.message.MomoComposer.resolve(partial))
    }

    @Test fun onlyExplicitNotDispatchedReopensAnActionStep() {
        val step = ActionStep()
        step.reserve()
        step.settle(GestureStatus.UNKNOWN)
        assertTrue(step.submitted)
        step.settle(GestureStatus.CANCELLED)
        assertTrue(step.submitted)
        step.settle(GestureStatus.NOT_DISPATCHED)
        assertFalse(step.submitted)
        step.reserve()
        step.settle(GestureStatus.COMPLETED)
        assertTrue(step.submitted)
    }

    @Test fun chatIdentityIsIndependentOfComposerAndActualLatestEvidence() {
        fun chat(forward: Boolean?, title: String = "目标") : PageSnapshot {
            val header = node("appbar_id", "FrameLayout", children = listOf(node("toolbar_id", "ViewGroup",
                children = listOf(node("chat_user_name", "TextView", ScreenBounds(60, 10, 280, 60), title)))))
            val list = node("message_chat_recycler_view", "RecyclerView", ScreenBounds(0, 80, 400, 680),
                scroll = true, forward = forward, backward = true, className = "androidx.recyclerview.widget.RecyclerView")
            val editor = node("editor_layout", "LinearLayout", children = listOf(
                node("message_ed_msgeditor", "EditText", ScreenBounds(20, 700, 330, 760), editable = true),
                node("message_btn_openemotes", "ImageView", ScreenBounds(340, 700, 380, 760))))
            return page(node("", "FrameLayout", children = listOf(header, list, editor)))
        }
        assertEquals("目标", checkNotNull(chatSurface(chat(false))).title)
        assertTrue(checkNotNull(chatSurface(chat(false))).atLatest)
        assertFalse(checkNotNull(chatSurface(chat(true))).atLatest)
        assertFalse(checkNotNull(chatSurface(chat(null))).atLatest)
        assertNull(checkNotNull(chatSurface(chat(false, ""))).title)
        val title = node("chat_user_name", "TextView", ScreenBounds(60, 10, 280, 60), "目标")
        val editor = node("message_ed_msgeditor", "EditText", ScreenBounds(20, 700, 330, 760), editable = true)
        val editorOnly = page(node("", "FrameLayout", children = listOf(title, editor)))
        assertEquals("目标", checkNotNull(chatSurface(editorOnly)).title)
        assertFalse(checkNotNull(chatSurface(editorOnly)).atLatest)
        val list = node("message_chat_recycler_view", "RecyclerView", ScreenBounds(0, 80, 400, 680),
            scroll = true, forward = false, backward = true, className = "androidx.recyclerview.widget.RecyclerView")
        val avatar = node("chat_toolbar_avatar", "ImageView", ScreenBounds(10, 10, 50, 60))
        val noComposer = page(node("", "FrameLayout", children = listOf(title, avatar, list)))
        assertTrue(checkNotNull(chatSurface(noComposer)).atLatest)
        assertNull(chatSurface(page(node("", "FrameLayout", children = listOf(title)))))
        assertNull(chatSurface(profile()))
    }
}
