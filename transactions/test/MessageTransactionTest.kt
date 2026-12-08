package com.freedom.transactions.message

import com.freedom.accessibility.api.NodeSnapshot
import com.freedom.accessibility.api.ScreenBounds
import com.freedom.accessibility.api.WindowSnapshot
import com.freedom.conversation.api.*
import com.freedom.runtime.api.PageSnapshot
import com.freedom.runtime.api.RuntimeGeneration
import org.junit.Assert.*
import org.junit.Test

class MessageTransactionTest {
    private fun row(id: String?, text: String, index: Int, direction: Direction = Direction.OUTGOING,
                    quality: Quality = Quality.VERIFIED, kind: Kind = Kind.TEXT,
                    revision: String = messageHash(text)) =
        MessageEvidence("batch", index, "visual-$index", revision, id, direction, "same-root",
            kind, quality, text, text, 1000L)
    private fun baseline(vararg rows: MessageEvidence) = SendBaseline(rows.map {
        BaselineRow(checkNotNull(it.stableMessageId), it.contentRevision)
    })

    @Test fun sendConfirmationRequiresNewStableOutgoingAfterExactTail() {
        val a = row("a", "你好", 0, Direction.INCOMING)
        val b = row("b", "回复", 1)
        val sent = row("c", "回复", 2)
        assertSame(sent, newOutgoing(baseline(a, b), listOf(a, b, sent), messageHash("回复")))
        assertSame(sent, newOutgoing(baseline(a, b), listOf(b, sent), messageHash("回复")))
        assertNull(newOutgoing(baseline(a, b), listOf(a, b), messageHash("回复")))
        assertNull(newOutgoing(baseline(a, b), listOf(sent), messageHash("回复")))
    }

    @Test fun sameTextIsNotConfirmationWithoutStableIdentityAndExactRevision() {
        val a = row("a", "前文", 0)
        val original = baseline(a)
        assertNull(newOutgoing(original, listOf(a, row(null, "回复", 1)), messageHash("回复")))
        assertNull(newOutgoing(original, listOf(a, row("a", "回复", 1)), messageHash("回复")))
        assertNull(newOutgoing(original, listOf(row("a", "变更", 0), row("new", "回复", 1)), messageHash("回复")))
        assertNull(newOutgoing(original, listOf(a, row("new", "回复", 1), row("later", "回复", 2)), messageHash("回复")))
    }

    @Test fun unverifiedIncomingMediaAndWrongTextCannotConfirmSend() {
        val a = row("a", "前文", 0)
        val original = baseline(a)
        val cases = listOf(row("new", "回复", 1, Direction.INCOMING),
            row("new", "回复", 1, quality = Quality.PARTIAL), row("new", "回复", 1, kind = Kind.IMAGE),
            row("new", "别的", 1))
        cases.forEach { assertNull(newOutgoing(original, listOf(a, it), messageHash("回复"))) }
        assertNotNull(newOutgoing(baseline(), listOf(row("new", "👋", 0, kind = Kind.EMOJI)), messageHash("👋")))
    }

    private val window = ScreenBounds(0, 0, 1000, 1000)
    private val editor = ScreenBounds(10, 910, 800, 980)
    private val button = ScreenBounds(820, 910, 990, 980)
    private fun node(id: String, bounds: ScreenBounds, type: String, children: List<NodeSnapshot> = emptyList(),
                     label: String? = null, clickable: Boolean = false, editable: Boolean = false,
                     enabled: Boolean = true, password: Boolean = false) =
        NodeSnapshot(type, "com.immomo.momo:id/$id", label, null, bounds, true, clickable, children,
            false, editable, enabled, password)
    private fun composer(children: List<NodeSnapshot>) = node("editor_layout", ScreenBounds(0, 900, 1000, 1000),
        "android.widget.LinearLayout", children)
    private fun page(children: List<NodeSnapshot>) = PageSnapshot(1, RuntimeGeneration(1), 1, 1,
        WindowSnapshot(1, "com.immomo.momo", 1, window, true, true), 1000,
        node("root", window, "android.widget.FrameLayout", children), 1)
    private fun input(password: Boolean = false) = node("message_ed_msgeditor", editor,
        "android.widget.EditText", editable = true, password = password)
    private fun send(label: String? = null, enabled: Boolean = true, bounds: ScreenBounds = button) =
        node("message_btn_sendtext", bounds, "android.widget.Button", label = label, clickable = true, enabled = enabled)

    @Test fun actualComposerRequiresUniqueSiblingButtonWithCorrectTypeAndBounds() {
        val ready = page(listOf(composer(listOf(input(), send()))))
        val control = MomoComposer.resolve(ready)!!
        assertEquals(editor, control.editor.bounds)
        assertEquals(button, control.send)
        assertNull(MomoComposer.resolve(page(listOf(composer(listOf(input())), send())))!!.send)
        assertNull(MomoComposer.resolve(page(listOf(composer(listOf(input(), send(), send())))))!!.send)
        assertNull(MomoComposer.resolve(page(listOf(composer(listOf(input(), send("删除"))))))!!.send)
        assertNull(MomoComposer.resolve(page(listOf(composer(listOf(input(), send(enabled = false))))))!!.send)
        assertNull(MomoComposer.resolve(page(listOf(composer(listOf(input(), send(bounds = editor))))))!!.send)
    }

    @Test fun passwordOrMultipleEditorsAndWrongWindowNeverQualify() {
        assertNull(MomoComposer.resolve(page(listOf(composer(listOf(input(password = true), send()))))))
        assertNull(MomoComposer.resolve(page(listOf(composer(listOf(input(), input(), send()))))))
        val good = page(listOf(composer(listOf(input(), send()))))
        assertNull(MomoComposer.resolve(good.copy(window = good.window.copy(packageName = "example.other"))))
        assertNull(MomoComposer.resolve(good.copy(window = good.window.copy(isActive = false))))
    }
}
