"""R08-H: exact consolidation of existing low-level Momo read fallbacks."""
import unittest
from pathlib import Path
from tools.architecture.test_pp_r00_freeze import git_blob

ROOT = Path(__file__).resolve().parents[2]
SHARED = "app/src/main/java/com/freedom/adapters/social/momo/MomoNodeReadFallbacks.kt"
SHARED_BLOB = "df39945103fb16e193cefcdac85a5bf84162b382"
PREVIOUS = {
  "app/src/main/java/com/freedom/adapters/social/momo/MomoChatListSessionExtractor.kt": "581a0a323522ed6e12b71fe2e1d85fb197adb18e",
  "app/src/main/java/com/freedom/adapters/social/momo/MomoChatMessageReader.kt": "1cc8714d36bcf379ee108dccb108aa988dc33fa2",
  "app/src/main/java/com/freedom/adapters/social/momo/MomoChatPageInspector.kt": "25af913c686272851a511bf33f667f01b4431f6e"
}
INVERSE = {
  "app/src/main/java/com/freedom/adapters/social/momo/MomoChatListSessionExtractor.kt": [
    [
      "    private fun empty(reason: String) = MomoChatListSessionExtraction(\n",
      "    private fun boundsOf(node: AccessibilityNodeInfo): ScreenRect {\n        val rect = Rect()\n        runCatching { node.getBoundsInScreen(rect) }\n        return ScreenRect(rect.left, rect.top, rect.right, rect.bottom)\n    }\n\n    private fun empty(reason: String) = MomoChatListSessionExtraction(\n"
    ],
    [
      "    companion object {\n",
      "    private fun safeBoolean(block: () -> Boolean): Boolean = runCatching(block).getOrDefault(false)\n    private fun safeInt(block: () -> Int): Int = runCatching(block).getOrDefault(0)\n    private fun safeNode(block: () -> AccessibilityNodeInfo?): AccessibilityNodeInfo? = runCatching(block).getOrNull()\n\n    companion object {\n"
    ],
    [
      "import android.view.accessibility.AccessibilityNodeInfo\nimport com.freedom.adapters.social.momo.momoReadBooleanOrFalse as safeBoolean\nimport com.freedom.adapters.social.momo.momoReadIntOrZero as safeInt\nimport com.freedom.adapters.social.momo.momoReadNodeOrNull as safeNode\nimport com.freedom.adapters.social.momo.momoReadBounds as boundsOf\n",
      "import android.view.accessibility.AccessibilityNodeInfo\n"
    ]
  ],
  "app/src/main/java/com/freedom/adapters/social/momo/MomoChatMessageReader.kt": [
    [
      "import android.view.accessibility.AccessibilityNodeInfo\n",
      "import android.graphics.Rect\nimport android.view.accessibility.AccessibilityNodeInfo\n"
    ],
    [
      "    private fun intersects(first: ScreenRect, second: ScreenRect): Boolean =\n",
      "    private fun boundsOf(node: AccessibilityNodeInfo): ScreenRect {\n        val rect = Rect()\n        runCatching { node.getBoundsInScreen(rect) }\n        return ScreenRect(rect.left, rect.top, rect.right, rect.bottom)\n    }\n\n    private fun intersects(first: ScreenRect, second: ScreenRect): Boolean =\n"
    ],
    [
      "    private companion object {\n",
      "    private fun safeBoolean(block: () -> Boolean): Boolean = runCatching(block).getOrDefault(false)\n    private fun safeInt(block: () -> Int): Int = runCatching(block).getOrDefault(0)\n    private fun safeNode(block: () -> AccessibilityNodeInfo?): AccessibilityNodeInfo? =\n        runCatching(block).getOrNull()\n\n    private companion object {\n"
    ],
    [
      "import android.view.accessibility.AccessibilityNodeInfo\nimport com.freedom.adapters.social.momo.momoReadBooleanOrFalse as safeBoolean\nimport com.freedom.adapters.social.momo.momoReadIntOrZero as safeInt\nimport com.freedom.adapters.social.momo.momoReadNodeOrNull as safeNode\nimport com.freedom.adapters.social.momo.momoReadBounds as boundsOf\n",
      "import android.view.accessibility.AccessibilityNodeInfo\n"
    ]
  ],
  "app/src/main/java/com/freedom/adapters/social/momo/MomoChatPageInspector.kt": [
    [
      "    companion object {\n",
      "    private fun safeBoolean(block: () -> Boolean): Boolean = runCatching(block).getOrDefault(false)\n    private fun safeInt(block: () -> Int): Int = runCatching(block).getOrDefault(0)\n    private fun safeNode(block: () -> AccessibilityNodeInfo?): AccessibilityNodeInfo? = runCatching(block).getOrNull()\n\n    companion object {\n"
    ],
    [
      "import android.view.accessibility.AccessibilityNodeInfo\nimport com.freedom.adapters.social.momo.momoReadBooleanOrFalse as safeBoolean\nimport com.freedom.adapters.social.momo.momoReadIntOrZero as safeInt\nimport com.freedom.adapters.social.momo.momoReadNodeOrNull as safeNode\n",
      "import android.view.accessibility.AccessibilityNodeInfo\n"
    ]
  ]
}

# M01-A: reverse only the exact authorized row-classification hunks before replaying
# R08-H's original fallback migration. Any other change still fails the old blob proof.
M01_A_READER_INVERSE = [
    ("            structureEvidence,\n            ocrTarget,\n            classification = classify(candidate, ocrTarget)\n        )", "            structureEvidence,\n            ocrTarget\n        )"),
    ("                unexposedMessageTextViews.size, structureEvidence, ocrTarget,\n                classification = classify(target = ocrTarget)\n            )", "                unexposedMessageTextViews.size, structureEvidence, ocrTarget\n            )"),
    ("        fun classify(candidate: ChatMessageCandidate? = null, target: ChatMessageOcrTarget? = null) =\n            MomoChatRowCandidatePolicy.classifyCollectedRow(rowIndex, rowBounds, layoutNodeEvidence,\n                visibleFormalBodies, !truncated && !classificationIncomplete && coordinateSpaceReliable, candidate, target)\n        if (!hasFormalContainer && !hasMediaContainer) {\n            // Preserve the existing message read/counter behavior for non-candidates.\n            return RowRead(null, false, 0, 0, classification = classify())\n        }\n\n        val rowViewIds = signatures.map { signature ->", "        val rowViewIds = signatures.map { signature ->"),
    ("                        val child = safeNode { node.getChild(childIndex) }\n                        if (child == null) {\n                            classificationIncomplete = true\n                            continue\n                        }\n                        queue.add(", "                        val child = safeNode { node.getChild(childIndex) } ?: continue\n                        queue.add("),
    ("                    val layoutNode = MomoChatMessageLayoutNodeEvidence(\n                        viewId = viewId,\n                        className = normalizedClass,\n                        path = pending.path,\n                        viewIdTrail = idTrail\n                    )\n                    layoutNodeEvidence += layoutNode\n                    if (hasFormalContainer && MomoChatRowCandidatePolicy.isFormalTextContainer(viewId) &&\n                        !bounds.isEmpty && intersects(bounds, listBounds) && intersects(bounds, rowBounds)) {\n                        visibleFormalBodies += layoutNode\n                    }\n\n                    if ((hasFormalContainer || hasMediaContainer) && !bounds.isEmpty && intersects(bounds, listBounds) &&", "                    layoutNodeEvidence += MomoChatMessageLayoutNodeEvidence(\n                        viewId = viewId,\n                        className = normalizedClass,\n                        path = pending.path,\n                        viewIdTrail = idTrail\n                    )\n\n                    if (!bounds.isEmpty && intersects(bounds, listBounds) &&"),
    ("                    val contentDescription = if (hasFormalContainer || hasMediaContainer)\n                        safeString { node.contentDescription?.toString().orEmpty() }.trim() else \"\"\n                    val text = if (hasFormalContainer || hasMediaContainer)\n                        safeString { node.text?.toString().orEmpty() }.trim() else \"\"", "                    val contentDescription = safeString { node.contentDescription?.toString().orEmpty() }.trim()\n                    val text = safeString { node.text?.toString().orEmpty() }.trim()"),
    ("        val layoutNodeEvidence = ArrayList<MomoChatMessageLayoutNodeEvidence>()\n        val visibleFormalBodies = ArrayList<MomoChatMessageLayoutNodeEvidence>()\n        var classificationIncomplete = false\n        val signatures", "        val layoutNodeEvidence = ArrayList<MomoChatMessageLayoutNodeEvidence>()\n        val signatures"),
    ("        // Collect bounded structure for every visible row, including non-message UI.\n        // Only the existing formal/media paths may collect payload evidence or OCR targets.\n        val queue", "        if (!hasFormalContainer && !hasMediaContainer) {\n            recycle(row)\n            return RowRead(null, false, 0, 0)\n        }\n\n        val queue"),
    ("            return RowRead(null, false, 0, 0, classification = ChatMessageRowClassification(\n                rowIndex, rowBounds, ChatMessageRowKind.UNKNOWN, ChatMessageRowReason.ROW_NOT_VISIBLE))\n        }\n\n        // 仅对正式文本容器", "            return RowRead(null, false, 0, 0)\n        }\n\n        // 仅对正式文本容器"),
    ("            completeTailRowBounds = completeTailRowBounds,\n            rowClassifications = rowClassifications\n        )", "            completeTailRowBounds = completeTailRowBounds\n        )"),
    ("            val row = safeNode { listNode.getChild(index) }\n            if (row == null) {\n                rowClassifications += ChatMessageRowClassification(index, null,\n                    ChatMessageRowKind.UNKNOWN, ChatMessageRowReason.ROW_UNAVAILABLE)\n                continue\n            }\n            scannedRows++\n            val rowRead = readRow(row, index, listBounds, coordinateSpaceReliable)\n            rowClassifications += rowRead.classification\n", "            val row = safeNode { listNode.getChild(index) } ?: continue\n            scannedRows++\n            val rowRead = readRow(row, index, listBounds, coordinateSpaceReliable)\n"),
    ("        val ocrTargets = ArrayList<ChatMessageOcrTarget>()\n        val rowClassifications = ArrayList<ChatMessageRowClassification>()\n", "        val ocrTargets = ArrayList<ChatMessageOcrTarget>()\n"),
    ("            ocrTextProjectionsByRowIndex = result.textProjectionsByRowIndex,\n            rowClassifications = if (result.invalidated || result.admissionDeferred) batch.rowClassifications\n                else MomoChatRowCandidatePolicy.mergeOcrClassifications(batch.rowClassifications,\n                    ocrMessages, batch.ocrTargets, result.qualityByRowIndex)\n        )", "            ocrTextProjectionsByRowIndex = result.textProjectionsByRowIndex\n        )"),
    ("            completeTailRowBounds = readResult.completeTailRowBounds,\n            rowClassifications = readResult.rowClassifications,\n", "            completeTailRowBounds = readResult.completeTailRowBounds,\n"),
    ("        val completeTailRowBounds: ScreenRect? = null,\n        val rowClassifications: List<ChatMessageRowClassification> = emptyList()\n    )", "        val completeTailRowBounds: ScreenRect? = null\n    )"),
    ("        val ocrTarget: ChatMessageOcrTarget? = null,\n        val classification: ChatMessageRowClassification\n    )", "        val ocrTarget: ChatMessageOcrTarget? = null\n    )"),
    ("import com.freedom.features.aireply.domain.message.ChatMessageBatch\nimport com.freedom.features.aireply.domain.message.ChatMessageRowClassification\nimport com.freedom.features.aireply.domain.message.ChatMessageRowKind\nimport com.freedom.features.aireply.domain.message.ChatMessageRowReason\n", "import com.freedom.features.aireply.domain.message.ChatMessageBatch\n"),
]

# M01-B: first restore the exact M01-A reader, then execute both original inverses.
M01_B_READER_INVERSE = [
    ("            rowClassifications = rowClassifications,\n            completeEffectiveTailRowBounds = ChatMessageBatch.resolveCompleteEffectiveTail(\n                rowClassifications, childCount - 1, completeChatRows, listBounds, coordinateSpaceReliable)\n        )", "            rowClassifications = rowClassifications\n        )"),
    ("            // Known auxiliary UI must not enter the message/OCR stream. Unknown rows\n            // retain existing diagnostic/read evidence and remain effective-sequence barriers.\n            if (!rowRead.classification.isConfirmedNonMessage) {\n                rowRead.structureEvidence?.let(messageStructureEvidence::add)\n                rowRead.ocrTarget?.let(ocrTargets::add)\n                rowRead.candidate?.let(candidates::add)\n            }", "            rowRead.structureEvidence?.let(messageStructureEvidence::add)\n            rowRead.ocrTarget?.let(ocrTargets::add)\n            rowRead.candidate?.let(candidates::add)"),
    ("            if (!rowRead.wasTruncated && coordinateSpaceReliable) {\n                val tailBounds = rowRead.candidate?.rowBounds ?: rowRead.ocrTarget?.rowBounds\n                if (tailBounds != null && !tailBounds.isEmpty &&\n                    tailBounds.top >= listBounds.top && tailBounds.bottom <= listBounds.bottom &&\n                    tailBounds.left >= listBounds.left && tailBounds.right <= listBounds.right &&\n                    (rowRead.candidate?.text?.length ?: 0) <= 4_000) {\n                    // Physical-tail send proof is unchanged. Effective-tail proof uses the\n                    // same full-row evidence, plus the classified raw suffix below.\n                    if (index == childCount - 1) completeTailRowBounds = tailBounds\n                    if (rowRead.classification.kind == ChatMessageRowKind.CHAT_MESSAGE) {\n                        completeChatRows[index] = tailBounds\n                    }\n                }\n            }", "            if (index == childCount - 1 && !rowRead.wasTruncated && coordinateSpaceReliable) {\n                val tailBounds = rowRead.candidate?.rowBounds ?: rowRead.ocrTarget?.rowBounds\n                if (tailBounds != null && !tailBounds.isEmpty &&\n                    tailBounds.top >= listBounds.top && tailBounds.bottom <= listBounds.bottom &&\n                    tailBounds.left >= listBounds.left && tailBounds.right <= listBounds.right &&\n                    (rowRead.candidate?.text?.length ?: 0) <= 4_000) {\n                    completeTailRowBounds = tailBounds\n                }\n            }"),
    ("        val rowClassifications = ArrayList<ChatMessageRowClassification>()\n        val completeChatRows = HashMap<Int, ScreenRect>()\n\n        // RecyclerView", "        val rowClassifications = ArrayList<ChatMessageRowClassification>()\n\n        // RecyclerView"),
    ("            rowClassifications = readResult.rowClassifications,\n            completeEffectiveTailRowBounds = readResult.completeEffectiveTailRowBounds,\n            observationBatchId", "            rowClassifications = readResult.rowClassifications,\n            observationBatchId"),
    ("        val rowClassifications: List<ChatMessageRowClassification> = emptyList(),\n        val completeEffectiveTailRowBounds: ScreenRect? = null\n    )", "        val rowClassifications: List<ChatMessageRowClassification> = emptyList()\n    )"),
]

def restore_sources(sources, shared):
    if git_blob(shared.encode("utf-8")) != SHARED_BLOB:
        raise AssertionError("R08-H shared read fallback changed")
    restored = {}
    for path, edits in INVERSE.items():
        current = sources[path]
        if path.endswith("MomoChatMessageReader.kt"):
            # M01-D2-A: reverse exactly the reviewed positive payload admission.
            new = "            // Positive ownership is the only admission to payload/OCR. Unresolved rows\n            // remain in rowClassifications for recovery; auxiliary subtype is irrelevant.\n            if (rowRead.classification.kind == ChatMessageRowKind.CHAT_MESSAGE) {\n                rowRead.structureEvidence?.let(messageStructureEvidence::add)\n                rowRead.ocrTarget?.let(ocrTargets::add)\n                rowRead.candidate?.let(candidates::add)\n            }"
            old = "            // Known auxiliary UI must not enter the message/OCR stream. Unknown rows\n            // retain existing diagnostic/read evidence and remain effective-sequence barriers.\n            if (!rowRead.classification.isConfirmedNonMessage) {\n                rowRead.structureEvidence?.let(messageStructureEvidence::add)\n                rowRead.ocrTarget?.let(ocrTargets::add)\n                rowRead.candidate?.let(candidates::add)\n            }"
            if current.count(new) != 1:
                raise AssertionError("M01-D2-A reader inverse anchor changed")
            current = current.replace(new, old, 1)
            if git_blob(current.encode("utf-8")) != "daa724cee3e3e64e8384f19b60bafa531df75cb5":
                raise AssertionError("M01-D2-A did not reconstruct exact previous reader")
            for new, old in M01_B_READER_INVERSE:
                if current.count(new) != 1:
                    raise AssertionError("M01-B inverse anchor changed: " + path)
                current = current.replace(new, old, 1)
            if git_blob(current.encode("utf-8")) != "5058c2c0e5e441b00b394b8706e60369c08b8ce4":
                raise AssertionError("M01-B reader baseline not reconstructed")
            for new, old in M01_A_READER_INVERSE:
                if current.count(new) != 1:
                    raise AssertionError("M01-A inverse anchor changed: " + path)
                current = current.replace(new, old, 1)
            if git_blob(current.encode("utf-8")) != "2eeddb722db9e09ccd8ff0b7a141ae6973b537f1":
                raise AssertionError("M01-A reader baseline not reconstructed")
        for new, old in edits:
            if current.count(new) != 1:
                raise AssertionError("R08-H inverse anchor changed: " + path)
            current = current.replace(new, old, 1)
        if git_blob(current.encode("utf-8")) != PREVIOUS[path]:
            raise AssertionError("R08-H original source not reconstructed: " + path)
        restored[path] = current
    return restored

class PpR08MomoReadFallbackConvergenceTest(unittest.TestCase):
    def setUp(self):
        self.sources = {p: (ROOT / p).read_text(encoding="utf-8") for p in PREVIOUS}
        self.shared = (ROOT / SHARED).read_text(encoding="utf-8")

    def historical_exact_inverse_and_one_implementation_per_fallback(self):
        restore_sources(self.sources, self.shared)
        for path, source in self.sources.items():
            for old, new in (("safeBoolean", "momoReadBooleanOrFalse"),
                             ("safeInt", "momoReadIntOrZero"),
                             ("safeNode", "momoReadNodeOrNull")):
                self.assertNotIn("private fun " + old + "(", source, path)
                self.assertEqual(1, source.count(new + " as " + old), path)
                self.assertEqual(1, self.shared.count("internal fun " + new + "("))
            if not path.endswith("MomoChatPageInspector.kt"):
                self.assertNotIn("private fun boundsOf(", source)
                self.assertIn("momoReadBounds as boundsOf", source)
            self.assertIn("private inline fun safeString", source)
        self.assertEqual(1, self.shared.count("internal fun momoReadBounds("))
        for token in ("dispatchGesture(", "performAction(", "TaskCoordinator", "recycle(",
                      "getChild(", "getRootInActiveWindow", "var ", "class "):
            self.assertNotIn(token, self.shared)

    def historical_mutations_reject_changed_fallback_or_read_budget(self):
        for old, new in (
            ("getOrDefault(false)", "getOrDefault(true)"),
            ("getOrDefault(0)", "getOrDefault(-1)"),
            ("runCatching(block).getOrNull()", "block()"),
            ("runCatching { node.getBoundsInScreen(rect) }", "node.getBoundsInScreen(rect)"),
        ):
            self.assertIn(old, self.shared)
            with self.subTest(old=old), self.assertRaises(AssertionError):
                restore_sources(self.sources, self.shared.replace(old, new, 1))
        for path, source in self.sources.items():
            old = "momoReadBooleanOrFalse as safeBoolean"
            changed = dict(self.sources)
            changed[path] = source.replace(old, "momoReadIntOrZero as safeBoolean", 1)
            with self.subTest(path=path), self.assertRaises(AssertionError):
                restore_sources(changed, self.shared)
