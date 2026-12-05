package com.freedom.ocr

import com.freedom.adapters.social.momo.MomoChatMessageLayoutNodeEvidence
import com.freedom.adapters.social.momo.MomoChatRowCandidatePolicy
import com.freedom.adapters.social.momo.MomoChatTextContainerPolicy
import com.freedom.adapters.social.momo.MomoChatMessageTextEvidencePolicy
import com.freedom.adapters.social.momo.MomoChatOcrCandidateMapper
import com.freedom.adapters.social.momo.MomoOcrVisualSymbolGuard
import com.freedom.adapters.social.momo.MomoOcrTextProjector
import com.freedom.adapters.social.momo.OcrVisualRect
import com.freedom.adapters.social.momo.OcrVisualLine
import com.freedom.features.aireply.domain.message.ChatMessageType
import com.freedom.features.aireply.domain.message.ChatMessageRowKind
import com.freedom.features.aireply.domain.message.ChatMessageRowClassification
import com.freedom.features.aireply.domain.message.ChatMessageRowReason
import com.freedom.data.OcrReviewStore
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import com.freedom.core.accessibility.api.ScreenRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import com.freedom.adapters.social.momo.*
import com.freedom.features.aireply.domain.message.MessageContentQuality
import com.freedom.features.aireply.domain.message.OcrContentRect
import com.freedom.features.aireply.domain.message.OcrContentKind
import com.freedom.features.aireply.domain.message.OcrIsolatedTextEvidence
import com.freedom.features.aireply.domain.message.OcrTextProjection
import com.freedom.features.aireply.domain.message.OcrTextProjectionStatus
import org.junit.Assert.assertTrue
import com.freedom.features.aireply.application.message.ChatMessageParser
import com.freedom.features.aireply.domain.message.*
import org.junit.Assert.assertNotNull
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Assert.assertFalse
import org.autojs.plugin.common.api.PluginInfo
import org.autojs.plugin.paddle.ocr.api.OcrPluginContract
import org.autojs.plugin.paddle.ocr.api.OcrPerformanceDiagnostics
import org.autojs.plugin.paddle.ocr.api.OcrPluginDiagnosticWire
import org.autojs.plugin.paddle.ocr.api.OcrSlowCallObservation
import com.freedom.core.logging.RunLogLevel
import com.freedom.features.aireply.application.message.ChatMessageCandidate
import com.freedom.features.aireply.domain.message.ChatMessageDirection
import com.freedom.features.aireply.domain.message.ChatMessageBatch
import com.freedom.features.aireply.domain.message.MessageReadStatus
import com.freedom.features.aireply.domain.message.DirectionEvidence
import com.freedom.features.aireply.domain.message.ChatMessageOcrTarget
import com.freedom.features.aireply.domain.message.OcrTokenSource
import com.freedom.features.aireply.domain.message.OcrTokenStatus
import com.freedom.adapters.social.momo.MomoChatOcrDisposition
import com.freedom.adapters.social.momo.MomoChatOcrResult
import org.autojs.plugin.common.api.PluginCapabilityKeys
import org.autojs.plugin.paddle.ocr.api.PaddleOcrPluginCapabilityKeys

class OcrProtectionTest {

    @Test fun positiveMessageOwnershipDoesNotDependOnPresentationSubtype() {
        fun node(id: String, type: String, path: List<Int>, vararg ancestors: String) =
            MomoChatMessageLayoutNodeEvidence(id, type, path, ancestors.toList() + id)
        val root = node("message_root", "RelativeLayout", emptyList())
        val avatar = node("message_iv_avatar_container", "RelativeLayout", listOf(0), "message_root")
        val content = node("message_content_layout", "RelativeLayout", listOf(1), "message_root")
        val direction = node("message_layout_rightcontainer", "RelativeLayout", listOf(1, 0),
            "message_root", "message_content_layout")
        val container = node("message_layout_messagecontainer", "LinearLayout", listOf(1, 0, 0),
            "message_root", "message_content_layout", "message_layout_rightcontainer")
        val shell = listOf(root, avatar, content, direction, container)
        val ancestors = container.viewIdTrail.toTypedArray()
        val body = node("message_tv_layouttextview", "View", listOf(1, 0, 0, 0), *ancestors)
        val messageBounds = ScreenRect(0, 100, 720, 200)
        val extraBounds = ScreenRect(0, 200, 720, 400)
        val message = MomoChatRowCandidatePolicy.classifyCollectedRow(
            0, messageBounds, shell + body, listOf(body), true, rowFullyVisible = true)
        assertEquals(ChatMessageRowKind.CHAT_MESSAGE, message.kind)
        assertEquals(ChatMessageRowReason.FORMAL_MESSAGE_BODY, message.reason)
        assertEquals(ChatMessageDirection.INCOMING, message.direction)

        // Same message chrome, two unrelated payload shapes. Neither needs a renderer allowlist.
        val extra = node("content_layout", "LinearLayout", listOf(1, 0, 0, 0), *ancestors)
        val title = node("content_tv_title", "TextView", listOf(1, 0, 0, 0, 0),
            *extra.viewIdTrail.toTypedArray())
        val actions = node("content_action_list", "LinearLayout", listOf(1, 0, 0, 0, 1),
            *extra.viewIdTrail.toTypedArray())
        val button = node("actionlist_tv_action_0", "TextView", listOf(1, 0, 0, 0, 1, 0),
            *actions.viewIdTrail.toTypedArray())
        val card = shell + listOf(extra, title, actions, button)
        val novel = shell + node("new_platform_surface", "WebView", listOf(1, 0, 0, 0), *ancestors)
        fun classify(nodes: List<MomoChatMessageLayoutNodeEvidence>, complete: Boolean = true,
                     fullyVisible: Boolean = true) =
            MomoChatRowCandidatePolicy.classifyCollectedRow(1, extraBounds, nodes, emptyList(),
                complete, rowFullyVisible = fullyVisible)
        for (nodes in listOf(card, novel)) {
            val auxiliary = classify(nodes)
            assertEquals(ChatMessageRowKind.NON_MESSAGE, auxiliary.kind)
            assertEquals(ChatMessageRowReason.NO_CHAT_MESSAGE_OWNERSHIP, auxiliary.reason)
            assertNull(auxiliary.direction)
            assertEquals(messageBounds, ChatMessageBatch.resolveCompleteEffectiveTail(
                listOf(message, auxiliary), 1, mapOf(0 to messageBounds),
                ScreenRect(0, 0, 720, 600), true))
        }

        // A known body with missing visibility/ownership is not an auxiliary row.
        val media = node("message_image", "ImageView", listOf(1, 0, 0, 0), *ancestors)
        for (nodes in listOf(shell + body, shell + media)) {
            val unresolved = classify(nodes)
            assertEquals(ChatMessageRowKind.UNKNOWN, unresolved.kind)
            assertNull(ChatMessageBatch.resolveCompleteEffectiveTail(
                listOf(message, unresolved), 1, mapOf(0 to messageBounds),
                ScreenRect(0, 0, 720, 600), true))
        }
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(card, complete = false).kind)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(card, fullyVisible = false).kind)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(card - actions).kind)
        assertEquals(ChatMessageRowKind.UNKNOWN, classify(card + title).kind)

        // Missing body resource ID: a single non-interactive leaf in the exact
        // established payload branch and a same-root avatar are positive evidence.
        val fallback = node("", "TextView", listOf(1, 0, 0, 0), *ancestors)
        val fallbackShell = shell.dropLast(1) + container.copy(childCount = 1)
        val fallbackNodes = fallbackShell + fallback
        assertTrue(MomoChatTextContainerPolicy.isSupplementalBody(fallback, fallbackNodes))
        val supplemental = MomoChatRowCandidatePolicy.classifyCollectedRow(
            1, extraBounds, fallbackNodes, emptyList(), true, rowFullyVisible = true,
            ocrFallbackBodies = listOf(fallback))
        assertEquals(ChatMessageRowReason.OCR_SUPPLEMENTAL_TEXT_BODY, supplemental.reason)
        assertEquals(ChatMessageDirection.INCOMING, supplemental.direction)
        assertFalse(MomoChatTextContainerPolicy.isSupplementalBody(title, card))
        val control = fallback.copy(clickable = true)
        assertFalse(MomoChatTextContainerPolicy.isSupplementalBody(control, fallbackShell + control))
        assertFalse(MomoChatTextContainerPolicy.isSupplementalBody(fallback, fallbackNodes - avatar))
        assertFalse(MomoChatTextContainerPolicy.isSupplementalBody(fallback, fallbackNodes +
            node("another_surface", "View", listOf(1, 0, 0, 1), *ancestors)))
    }

    @Test fun confirmedBodyTextIsNotAUiLabelEvenWhenTheWordsMatch() {
        val list = ScreenRect(0, 0, 720, 600)
        val row = ScreenRect(0, 100, 720, 200)
        val body = ScreenRect(140, 120, 340, 170)
        val avatar = ScreenRect(20, 110, 95, 185)
        val target = ChatMessageOcrTarget(0, row, body, body, avatar,
            explicitDirectionHint = ChatMessageDirection.INCOMING,
            explicitDirectionEvidence = DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
            bodyOwnershipConfirmed = true)
        val parser = ChatMessageParser()
        for (text in listOf("图片", "发送", "你可以发语音吗", "我已经关注你了", "12:30", "你们已经成为好友")) {
            assertFalse(MomoChatMessageTextEvidencePolicy.isIgnoredStructuralText(
                text, "message_tv_layouttextview", formalBody = true))
            val direct = ChatMessageCandidate(0, row, body, list, text, typeHint = ChatMessageType.TEXT,
                explicitDirectionHint = ChatMessageDirection.INCOMING,
                explicitDirectionEvidence = DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
                bodyOwnershipConfirmed = true)
            assertEquals(text, parser.parse(listOf(direct)).single().content)
            val recognized = MomoChatOcrCandidateMapper.parse(
                listOf(target), mapOf(0 to text), list, parser, 10).single()
            assertEquals(text, recognized.content)
            assertEquals(ChatMessageType.TEXT, recognized.type)
            assertEquals(ChatMessageDirection.INCOMING, recognized.direction)
        }
        assertTrue(MomoChatOcrCandidateMapper.parse(
            listOf(target.copy(classificationOnly = true)), mapOf(0 to "图片"), list, parser, 10).isEmpty())
        assertTrue(MomoChatOcrCandidateMapper.parse(
            listOf(target.copy(bodyOwnershipConfirmed = false)), mapOf(0 to "发送"), list, parser, 10).isEmpty())
        val explicitSystem = ChatMessageCandidate(0, row, body, list, "你们已经成为好友",
            typeHint = ChatMessageType.SYSTEM, isSystemMessage = true, bodyOwnershipConfirmed = true)
        assertEquals(ChatMessageType.SYSTEM, parser.parse(listOf(explicitSystem)).single().type)
    }

    // Synthetic neutral strokes and their RGB antialiasing on an independently measured
    // surface. No real chat text, screenshots, identifiers or device-specific coordinates.
    private fun syntheticInkCrop(width: Int, height: Int, surface: Int): IntArray {
        val ink = 0xff3b3b3b.toInt()
        val pixels = IntArray(width * height) { surface }
        fun blend(surfacePart: Int): Int {
            fun channel(shift: Int): Int {
                val a = (surface ushr shift) and 0xff
                val b = (ink ushr shift) and 0xff
                return (a * surfacePart + b * (10 - surfacePart) + 5) / 10
            }
            return (0xff shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
        }
        // An enclosed surface-colored island and AA edge formerly look like a compact glyph.
        for (y in 14..33) for (x in 10..29) {
            val edge = minOf(x - 10, 29 - x, y - 14, 33 - y)
            pixels[y * width + x] = when (edge) {
                0 -> blend(5)
                1, 2 -> ink
                3 -> blend(9)
                else -> surface
            }
        }
        return pixels
    }

    @Test fun measuredSurfaceAndInkDoNotErasePositivelyRecognizedText() {
        val samples = listOf(Triple(96, 59, 0xffffe9be.toInt()),
            Triple(192, 59, 0xff9fe7ff.toInt()), Triple(425, 99, 0xffffcb78.toInt()))
        for ((width, height, surface) in samples) {
            val pixels = syntheticInkCrop(width, height, surface)
            val regions = MomoOcrVisualSymbolGuard.detectColorRegions(width, height) { x, y ->
                pixels[y * width + x]
            }
            assertTrue("measured surface and ink are not visual glyph evidence", regions.isEmpty())
            val text = "测试文字"
            val line = OcrVisualLine(text, OcrVisualRect(6, 10, width - 6, height - 10), emptyList())
            val reconciled = MomoOcrVisualSymbolGuard.reconcileWithTokens(listOf(line), regions)
            assertEquals(text, reconciled.text)
            val projection = requireNotNull(MomoOcrTextProjector.extract(reconciled.text, reconciled.tokens))
            assertEquals(text, projection.text)
            assertEquals(OcrTextProjectionStatus.COMPLETE, projection.status)
            assertEquals(ChatMessageType.TEXT,
                MomoChatMessageTextEvidencePolicy.classifyOcrBody(reconciled.text, reconciled.tokens))

            val list = ScreenRect(0, 0, 720, 600)
            val row = ScreenRect(0, 100, 720, 120 + height)
            val body = ScreenRect(140, 110, 140 + width, 110 + height)
            val avatar = ScreenRect(20, 110, 95, 185)
            val target = ChatMessageOcrTarget(0, row, body, body, avatar,
                explicitDirectionHint = ChatMessageDirection.INCOMING,
                explicitDirectionEvidence = DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
                bodyOwnershipConfirmed = true)
            val message = MomoChatOcrCandidateMapper.parse(listOf(target),
                mapOf(0 to reconciled.text), list, ChatMessageParser(), 10,
                mapOf(0 to reconciled.tokens)).single()
            assertEquals(ChatMessageType.TEXT, message.type)
            assertEquals(text, message.content)
            assertEquals(MessageContentQuality.VERIFIED, message.contentQuality)
            assertEquals(ChatMessageDirection.INCOMING, message.direction)
            // Consume the same result through the production row merge, not just its
            // isolated text classifier. The original formal row must retain its ownership.
            val structural = ChatMessageRowClassification(0, row, ChatMessageRowKind.CHAT_MESSAGE,
                ChatMessageRowReason.FORMAL_MESSAGE_BODY, ChatMessageType.UNKNOWN,
                ChatMessageDirection.INCOMING, DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
                MessageContentQuality.UNVERIFIED)
            val merged = MomoChatRowCandidatePolicy.mergeOcrClassifications(listOf(structural),
                listOf(message), listOf(target), mapOf(0 to message.contentQuality))
            assertEquals(structural.copy(contentType = ChatMessageType.TEXT,
                contentQuality = MessageContentQuality.VERIFIED), merged.single())
            val batch = ChatMessageBatch(MessageReadStatus.SUCCESS, "synthetic-window",
                listOf(message), 1, 1, false, 1L, coordinateListBounds = list,
                ocrTargets = listOf(target), ocrAttempted = true, ocrAttemptedTargetCount = 1,
                ocrRecognizedTargetCount = 1, ocrTokensByRowIndex = mapOf(0 to reconciled.tokens),
                ocrTextProjectionsByRowIndex = mapOf(0 to projection), rowClassifications = merged,
                completeEffectiveTailRowBounds = ChatMessageBatch.resolveCompleteEffectiveTail(
                    merged, 0, mapOf(0 to row), list, true))
            assertTrue(batch.hasCompleteEffectiveTail(message))
            assertTrue(batch.hasCompleteEffectiveMessageSequence())
            assertEquals(listOf(message), batch.aiInputMessages)
        }
    }

    @Test fun unexplainedChromaticForegroundStillBlocksHallucinatedOcrText() {
        val width = 96
        val height = 59
        for (surface in listOf(0xffffffff.toInt(), 0xffffe9be.toInt(), 0xff9fe7ff.toInt())) {
            val pixels = syntheticInkCrop(width, height, surface)
            for (y in 15..38) for (x in 44..67) pixels[y * width + x] = 0xffe02864.toInt()
            val regions = MomoOcrVisualSymbolGuard.detectColorRegions(width, height) { x, y ->
                pixels[y * width + x]
            }
            assertTrue(regions.contains(OcrVisualRect(44, 15, 68, 39)))
            for (falseText in listOf("86", "ββ")) {
                val line = OcrVisualLine(falseText, OcrVisualRect(42, 13, 70, 41), emptyList())
                val reconciled = MomoOcrVisualSymbolGuard.reconcileWithTokens(listOf(line), regions)
                assertNull(MomoOcrTextProjector.extract(reconciled.text, reconciled.tokens))
                assertEquals(ChatMessageType.UNKNOWN,
                    MomoChatMessageTextEvidencePolicy.classifyOcrBody(reconciled.text, reconciled.tokens))
                val list = ScreenRect(0, 0, 720, 600)
                val row = ScreenRect(0, 100, 720, 200)
                val body = ScreenRect(140, 110, 140 + width, 110 + height)
                val target = ChatMessageOcrTarget(0, row, body, body, ScreenRect(20, 110, 95, 185),
                    explicitDirectionHint = ChatMessageDirection.INCOMING,
                    explicitDirectionEvidence = DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
                    bodyOwnershipConfirmed = true)
                val message = MomoChatOcrCandidateMapper.parse(listOf(target),
                    mapOf(0 to reconciled.text), list, ChatMessageParser(), 10,
                    mapOf(0 to reconciled.tokens)).single()
                val structural = ChatMessageRowClassification(0, row, ChatMessageRowKind.CHAT_MESSAGE,
                    ChatMessageRowReason.FORMAL_MESSAGE_BODY, ChatMessageType.UNKNOWN,
                    ChatMessageDirection.INCOMING, DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
                    MessageContentQuality.UNVERIFIED)
                val merged = MomoChatRowCandidatePolicy.mergeOcrClassifications(listOf(structural),
                    listOf(message), listOf(target), mapOf(0 to message.contentQuality))
                assertEquals(ChatMessageType.UNKNOWN, merged.single().contentType)
                assertEquals(ChatMessageRowKind.CHAT_MESSAGE, merged.single().kind)
                assertEquals(MessageContentQuality.AMBIGUOUS, merged.single().contentQuality)
                assertNull(message.content)
                assertFalse(message.isAiInputEligible)
            }
            assertEquals(MomoOcrVisualSymbolGuard.UNKNOWN_VISUAL_SYMBOL,
                MomoOcrVisualSymbolGuard.reconcileWithTokens(emptyList(), regions).text)
        }
    }

    @Test fun independentTextLineSurvivesWhileVisualLineRemainsUnverified() {
        val width = 96
        val height = 99
        val pixels = syntheticInkCrop(width, height, 0xffffe9be.toInt())
        for (y in 60..80) for (x in 44..67) pixels[y * width + x] = 0xffe02864.toInt()
        val regions = MomoOcrVisualSymbolGuard.detectColorRegions(width, height) { x, y ->
            pixels[y * width + x]
        }
        val reconciled = MomoOcrVisualSymbolGuard.reconcileWithTokens(listOf(
            OcrVisualLine("测试文字", OcrVisualRect(6, 10, 90, 40), emptyList()),
            OcrVisualLine("86", OcrVisualRect(42, 55, 70, 85), emptyList())), regions)
        val projection = requireNotNull(MomoOcrTextProjector.extract(reconciled.text, reconciled.tokens))
        assertEquals("测试文字", projection.text)
        assertEquals(OcrTextProjectionStatus.PARTIAL, projection.status)
        assertEquals(listOf(0), projection.includedLineIndices)
        assertEquals(listOf(1), projection.excludedLineIndices)
        assertEquals(ChatMessageType.TEXT,
            MomoChatMessageTextEvidencePolicy.classifyOcrBody(reconciled.text, reconciled.tokens))
    }

    @Test fun ocrRegionalRecognitionPreservesTextBearingGlyphWithoutRequiringWholeLineEquality() {
        val line = OcrVisualRect(8, 10, 90, 60)
        val region = OcrVisualRect(10, 15, 46, 55)
        val reconciled = MomoOcrVisualSymbolGuard.reconcileWithTokens(
            listOf(OcrVisualLine("月嘛", line, emptyList())), listOf(region))
        assertNull(MomoOcrTextProjector.extract(reconciled.text, reconciled.tokens))
        val proof = com.freedom.features.aireply.domain.message.OcrRegionalTextEvidence(
            99, 75, 0.94f,
            com.freedom.features.aireply.domain.message.OcrIsolatedTextEvidence(
                com.freedom.features.aireply.domain.message.OcrContentRect(0, 0, 48, 75),
                com.freedom.features.aireply.domain.message.OcrContentRect(10, 15, 46, 55), "月", 0.95f),
            com.freedom.features.aireply.domain.message.OcrIsolatedTextEvidence(
                com.freedom.features.aireply.domain.message.OcrContentRect(48, 0, 99, 75),
                com.freedom.features.aireply.domain.message.OcrContentRect(52, 15, 88, 55), "吗", 0.96f))
        fun withProof(p: com.freedom.features.aireply.domain.message.OcrRegionalTextEvidence) =
            reconciled.tokens.map { token ->
                if (token.kind == com.freedom.features.aireply.domain.message.OcrContentKind.PLACEHOLDER)
                    token.copy(regionalTextEvidence = p) else token
            }
        val verified = withProof(proof)
        val projection = requireNotNull(MomoOcrTextProjector.extract(reconciled.text, verified))
        assertEquals("月吗", projection.text)
        assertEquals(OcrTextProjectionStatus.PARTIAL, projection.status)
        assertEquals(ChatMessageType.TEXT,
            MomoChatMessageTextEvidencePolicy.classifyOcrBody(reconciled.text, verified))
        assertEquals(MessageContentQuality.AMBIGUOUS,
            com.freedom.adapters.social.momo.MomoOcrQualityPolicy.classify(reconciled.text))
        for (bad in listOf(proof.copy(wholeLineConfidence = 0.79f),
            proof.copy(visualRead = proof.visualRead.copy(confidence = 0.79f)),
            proof.copy(plainRead = proof.plainRead.copy(confidence = 0.79f)),
            proof.copy(visualRead = proof.visualRead.copy(recognizedText = "日")),
            proof.copy(plainRead = proof.plainRead.copy(recognizedBounds =
                com.freedom.features.aireply.domain.message.OcrContentRect(42, 15, 88, 55))))) {
            assertNull(MomoOcrTextProjector.extract(reconciled.text, withProof(bad)))
        }
        val explicit = MomoOcrVisualSymbolGuard.reconcileWithTokens(
            listOf(OcrVisualLine("🏠🈷️吗", line, emptyList())), emptyList())
        assertEquals("🏠🈷️吗", explicit.text)
        assertEquals("月吗", MomoOcrTextProjector.extract(explicit.text, explicit.tokens)?.text)
        assertEquals("VS無", com.freedom.features.aireply.domain.message.OcrTextProjection
            .normalizeRecognizedTextSymbols("🆚🈚️"))
    }

    @Test fun absentSurfaceOrInkEvidenceNeverGrantsTheNormalization() {
        val width = 96
        val height = 59
        val surface = 0xffffe9be.toInt()
        val solid = IntArray(width * height) { surface }
        val brokenEdge = syntheticInkCrop(width, height, surface).also { it[0] = 0xffffffff.toInt() }
        for (pixels in listOf(solid, brokenEdge)) {
            val regions = MomoOcrVisualSymbolGuard.detectColorRegions(width, height) { x, y ->
                pixels[y * width + x]
            }
            assertTrue(regions.isNotEmpty())
            val line = OcrVisualLine("86", OcrVisualRect(6, 10, 90, 49), emptyList())
            val reconciled = MomoOcrVisualSymbolGuard.reconcileWithTokens(listOf(line), regions)
            assertNull(MomoOcrTextProjector.extract(reconciled.text, reconciled.tokens))
        }
    }

    // PP accepted component regressions, retained in the existing protection file.
    private val baselineCapabilities = mapOf<String, Any?>(
        PluginCapabilityKeys.REQUIRES_HOST_VERSION to 1L,
        PaddleOcrPluginCapabilityKeys.SUPPORTS_TEXT_DETECTION to true,
        PaddleOcrPluginCapabilityKeys.SUPPORTS_TEXT_RECOGNITION to true,
    )

    @Test fun globalDiagnosticOriginRetainsOnlyExactBoundedRequestIdentity() {
        val index = OcrDiagnosticOriginIndex(limit = 2)
        val old = com.freedom.core.logging.BusinessCycleOrigin("old-run", "AI_REPLY_PRIVATE_MESSAGES", 1L, "old-start")
        val newer = old.copy(runId = "new-run", runGeneration = 2L, startEventId = "new-start")
        assertNull(resolveOcrDiagnosticOrigin(null, null))
        assertEquals(old, resolveOcrDiagnosticOrigin(null, old))
        index.remember("ocr-1", old)
        index.remember("ocr-2", newer)
        assertEquals(old, index.find("ocr-1"))
        assertEquals(newer, index.find("ocr-2"))
        index.remember("ocr-1", newer)
        assertEquals(old, index.find("ocr-1"))
        index.remember("standalone", null)
        assertNull(index.find("standalone"))
        assertNull(index.find(null))
        assertNull(index.find("unknown"))
        index.remember("ocr-3", newer)
        assertNull(index.find("ocr-1"))
        assertEquals(newer, index.find("ocr-2"))
    }

    @Test fun ordinaryOcrRecoveryNeverLaunchesActivityEvenForStoppedPackage() {
        for (stopped in listOf<Boolean?>(null, false, true)) {
            assertEquals("WAKE_SKIPPED_SERVICE_ONLY", ocrActivityWakeRejection(false, true, true, stopped))
        }
    }

    @Test fun explicitActivationRequiresTrustedEnabledAndKnownPackageRegardlessOfStoppedFlag() {
        for (stopped in listOf(false, true)) {
            assertNull(ocrActivityWakeRejection(true, true, true, stopped))
            assertEquals("WAKE_REJECTED_UNTRUSTED_SIGNATURE", ocrActivityWakeRejection(true, false, true, stopped))
            assertEquals("WAKE_REJECTED_DISABLED", ocrActivityWakeRejection(true, true, false, stopped))
        }
        assertEquals("WAKE_SKIPPED_STOPPED_STATE_UNKNOWN", ocrActivityWakeRejection(true, true, true, null))
    }

    @Test fun foregroundStartPermitCanAuthorizeExistingProbeAndCannotLeakToLaterRun() {
        val probe = com.freedom.MainActivity.OcrForegroundProbe()
        val first = Any()
        val next = Any()
        assertFalse(probe.canActivate { true })
        probe.authorize(first)
        assertTrue(probe.canActivate { true })
        assertFalse(probe.canActivate { false })
        probe.authorize(next)
        probe.revoke(first)
        assertTrue(probe.canActivate { true })
        probe.revoke(next)
        assertFalse(probe.canActivate { true })
        probe.authorize(next)
        probe.cancelActivation()
        assertFalse(probe.canActivate { true })
    }

    @Test fun standaloneDiagnosticDrainPreservesNativeStageAndTerminalFrame() {
        val records = mutableListOf<Pair<com.freedom.core.logging.RunLogLevel, String>>()
        val drain = OcrPluginDiagnosticDrain { level, message -> records += level to message }
        val wire = org.autojs.plugin.paddle.ocr.api.OcrPluginDiagnosticWire
        fun frame(level: String, elapsed: Long, message: String) =
            requireNotNull(wire.encode(level, elapsed, message)).toString(Charsets.UTF_8).trimEnd('\n')
        drain.read(sequenceOf(
            frame("INFO", 10L, "OCR_NATIVE_RUN requestId=ocr-1;model=detection;phase=START"),
            frame("WARN", 5_010L, "OCR_INFERENCE_DEADLINE requestId=ocr-1;phase=TERMINATION_REQUESTED"),
            frame("INFO", 5_100L, "OCR_PLUGIN_DIAGNOSTIC_END dropped=0"),
            frame("INFO", 5_101L, "OCR_NATIVE_RUN requestId=other;phase=START")
        ))
        drain.finish(false)
        assertEquals(3, drain.received)
        assertEquals(4, records.size)
        assertTrue(records[0].second.contains("model=detection;phase=START"))
        assertEquals(com.freedom.core.logging.RunLogLevel.WARN, records[1].first)
        assertTrue(records.last().second.contains("status=PLUGIN_END"))
        assertFalse(records.any { it.second.contains("requestId=other") })
    }

    @Test fun globalExportIncludesStandaloneLogsWithoutRequiringARunAndOmitsAbsentLogs() {
        val root = temporary.newFolder("global-ocr-export")
        val runs = File(root, "runs")
        val records = listOf(
            "OCR 独立测试：testId=test-1;OCR_IMAGE_DECODED：720x1600",
            "OCR 独立测试：testId=test-1;OCR_PLUGIN_DIAGNOSTIC requestId=ocr-1;phase=TERMINATION_REQUESTED",
            "OCR 独立测试：testId=test-1;OCR_STANDALONE_TEST_FINISHED result=FAILED;state=OCR_TIMEOUT"
        )
        fun export(name: String, logs: List<String>): File {
            val destination = File(root, name)
            com.freedom.ui.logs.SessionSampleArchiveManager.createExportBundle(
                archives = emptyList(), diagnosticsRunsDirectory = runs, destination = destination,
                includeAllDiagnostics = true,
                recentLogText = com.freedom.ui.logs.LogTextFormatter.buildOptionalLogExportContent(logs)
            )
            return destination
        }
        java.util.zip.ZipFile(export("logs.zip", records)).use { zip ->
            val entry = requireNotNull(zip.getEntry("recent-display.txt"))
            val content = zip.getInputStream(entry).bufferedReader().use { it.readText() }
            assertTrue(content.contains("OCR_IMAGE_DECODED"))
            assertTrue(content.contains("TERMINATION_REQUESTED"))
            assertTrue(content.contains("state=OCR_TIMEOUT"))
            assertNotNull(zip.getEntry("EXPORT-MANIFEST.txt"))
        }
        java.util.zip.ZipFile(export("no-logs.zip", emptyList())).use { zip ->
            assertNull(zip.getEntry("recent-display.txt"))
            assertNotNull(zip.getEntry("EXPORT-MANIFEST.txt"))
        }
        val sealed = File(runs, "existing-run").apply { mkdirs() }
        File(sealed, "diagnostic_manifest.json").writeText("{}")
        File(sealed, "events.jsonl").writeText("existing evidence")
        java.util.zip.ZipFile(export("existing-data.zip", emptyList())).use { zip ->
            assertNull(zip.getEntry("recent-display.txt"))
            val evidence = requireNotNull(zip.getEntry("diagnostics/existing-run/events.jsonl"))
            assertEquals("existing evidence", zip.getInputStream(evidence).bufferedReader().use { it.readText() })
        }
    }

    @Test fun cachedInstallationMustMatchEvenForSameVersionReinstall() {
        val bound = OcrPackageRevision(42L, 1000L)
        assertTrue(ocrPackageRevisionMatches(bound, OcrPackageRevision(42L, 1000L)))
        assertFalse(ocrPackageRevisionMatches(bound, OcrPackageRevision(43L, 1000L)))
        assertFalse(ocrPackageRevisionMatches(bound, OcrPackageRevision(42L, 2000L)))
        assertFalse(ocrPackageRevisionMatches(bound, null))
    }

    @Test fun disabledSystemComponentStatesAreNotEligible() {
        // Android's integer constants are inlined; no Android runtime or mocked PackageManager is used.
        assertFalse(isOcrComponentDisabled(android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT))
        assertFalse(isOcrComponentDisabled(android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED))
        assertTrue(isOcrComponentDisabled(android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED))
        assertTrue(isOcrComponentDisabled(android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER))
        assertTrue(isOcrComponentDisabled(android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED))
    }

    @Test fun failedBindingRegistrationIsReleasedExactlyOnceBeforeNewAttempt() {
        var oldUnbinds = 0
        val old = OcrBindingRegistration { oldUnbinds++ }
        val failure = runCatching {
            old.initialize(old::close) { throw IllegalStateException("bind failed") }
        }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        old.close()
        assertEquals(1, oldUnbinds)
        var newUnbinds = 0
        val fresh = OcrBindingRegistration { newUnbinds++ }
        assertEquals("connected", fresh.initialize(fresh::close) { "connected" })
        assertEquals(0, newUnbinds)
        fresh.close()
        assertEquals(1, newUnbinds)
        assertEquals(1, oldUnbinds)
    }

    @Test fun existingUnmarkedAndDeclaredV1PluginsAcceptIndependentHostVersions() {
        val protocol = OcrPluginContract.CAPABILITY_PROTOCOL_VERSION
        for (hostVersion in listOf(1L, 2L, 1000L)) {
            assertNull(evaluateOcrCompatibility("paddle-ocr", hostVersion, baselineCapabilities))
            assertNull(evaluateOcrCompatibility("paddle-ocr", hostVersion, baselineCapabilities + (protocol to 1)))
            assertNull(evaluateOcrCompatibility("paddle-ocr", hostVersion, baselineCapabilities + (protocol to 1L)))
        }
        assertNull(evaluateOcrCompatibility("rapid-ocr", 2L, baselineCapabilities))
        // Optional diagnostic/raw/orientation features are not required.
        assertNull(evaluateOcrCompatibility("paddle-ocr", 2L, baselineCapabilities +
            (OcrPluginContract.CAPABILITY_DIAGNOSTIC_PIPE to false)))
    }

    @Test fun rejectsExplicitIncompatibleOrMalformedProtocolInsteadOfFallingBack() {
        val key = OcrPluginContract.CAPABILITY_PROTOCOL_VERSION
        assertEquals(OcrCompatibilityIssue.UNSUPPORTED_PROTOCOL_VERSION,
            evaluateOcrCompatibility("paddle-ocr", 1000, baselineCapabilities + (key to 2)))
        for (value in listOf(null, "1", 0, -1, 1.5, true)) {
            assertEquals(OcrCompatibilityIssue.INVALID_PROTOCOL_VERSION,
                evaluateOcrCompatibility("paddle-ocr", 1000, baselineCapabilities + (key to value)))
        }
    }

    @Test fun rejectsUnsatisfiedHostVersionAndMissingRequiredCapabilities() {
        val host = PluginCapabilityKeys.REQUIRES_HOST_VERSION
        val detection = PaddleOcrPluginCapabilityKeys.SUPPORTS_TEXT_DETECTION
        val recognition = PaddleOcrPluginCapabilityKeys.SUPPORTS_TEXT_RECOGNITION
        assertEquals(OcrCompatibilityIssue.HOST_VERSION,
            evaluateOcrCompatibility("paddle-ocr", 1, baselineCapabilities + (host to 2L)))
        for (value in listOf(null, "1", -1, 1.5)) {
            assertEquals(OcrCompatibilityIssue.INVALID_HOST_VERSION_REQUIREMENT,
                evaluateOcrCompatibility("paddle-ocr", 1, baselineCapabilities + (host to value)))
        }
        assertEquals(OcrCompatibilityIssue.UNSUPPORTED_ENGINE,
            evaluateOcrCompatibility("unknown", 1, baselineCapabilities))
        for (metadata in listOf(baselineCapabilities - detection, baselineCapabilities + (detection to false))) {
            assertEquals(OcrCompatibilityIssue.MISSING_TEXT_DETECTION,
                evaluateOcrCompatibility("paddle-ocr", 1, metadata))
        }
        for (metadata in listOf(baselineCapabilities - recognition, baselineCapabilities + (recognition to "true"))) {
            assertEquals(OcrCompatibilityIssue.MISSING_TEXT_RECOGNITION,
                evaluateOcrCompatibility("paddle-ocr", 1, metadata))
        }
    }

    @Test fun sealedStandaloneOcrTestsExportAsVerifiedTransactionsAndKeepActiveTestsOut() {
        val root = temporary.newFolder("standalone-ocr-transactions")
        val diagnosticsRuns = File(root, "runs").apply { mkdirs() }
        val sampleRoot = File(root, "samples").apply { mkdirs() }
        val ocrRoot = File(root, "ocr_tests").apply { mkdirs() }

        fun sha256(bytes: ByteArray): String =
            java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }

        val sealed = File(ocrRoot, "test-1").apply { mkdirs() }
        val artifactBytes = linkedMapOf(
            "input.png" to byteArrayOf(1, 2, 3, 4),
            "events.jsonl" to """{"testId":"test-1","requestId":"ocr-1","attempt":1}""".toByteArray(),
            "result.json" to """{"status":"FAILED","failureKind":"OCR_NO_PROGRESS"}""".toByteArray(),
            "performance.json" to """{"status":"PARTIAL","missingReason":"PLUGIN_TIMINGS_UNAVAILABLE"}""".toByteArray(),
            "recovery.json" to """{"status":"FAILURE_CAPTURED","nodeTreeStatus":"NOT_APPLICABLE"}""".toByteArray(),
        )
        val files = org.json.JSONArray()
        artifactBytes.forEach { (name, bytes) ->
            File(sealed, name).writeBytes(bytes)
            files.put(org.json.JSONObject()
                .put("path", name)
                .put("sizeBytes", bytes.size)
                .put("sha256", sha256(bytes)))
        }
        File(sealed, "manifest.json").writeText(
            org.json.JSONObject()
                .put("schemaVersion", 1)
                .put("testId", "test-1")
                .put("state", "SEALED")
                .put("outcome", "FAILED")
                .put("missingReasons", org.json.JSONArray().put("PLUGIN_TIMINGS_UNAVAILABLE"))
                .put("files", files)
                .toString()
        )
        File(File(ocrRoot, "test-active").apply { mkdirs() }, "manifest.json")
            .writeText("""{"schemaVersion":1,"testId":"test-active","state":"ACTIVE"}""")

        // A sealed transaction with a same-size corrupted payload must fail
        // verification, not be exported or destructively cleaned up.
        val inputFile = File(sealed, "input.png")
        val originalInput = inputFile.readBytes()
        val corruptDestination = File(root, "corrupt.zip")
        try {
            inputFile.writeBytes(byteArrayOf(4, 3, 2, 1))
            val failure = runCatching {
                com.freedom.ui.logs.SessionSampleArchiveManager.createExportBundle(
                    archives = emptyList(),
                    diagnosticsRunsDirectory = diagnosticsRuns,
                    destination = corruptDestination,
                    includeAllDiagnostics = true,
                )
            }.exceptionOrNull()
            assertTrue(failure is IllegalStateException)
            assertTrue(failure?.message.orEmpty().contains("文件哈希校验失败"))
            assertFalse(corruptDestination.exists())
            assertTrue("corrupted evidence remains available for investigation", sealed.isDirectory)
        } finally {
            inputFile.writeBytes(originalInput)
        }

        val destination = File(root, "combined.zip")
        val receipt = com.freedom.ui.logs.SessionSampleArchiveManager.createExportBundle(
            archives = emptyList(),
            diagnosticsRunsDirectory = diagnosticsRuns,
            destination = destination,
            includeAllDiagnostics = true,
        )
        assertTrue(receipt.sources.any {
            it.kind == com.freedom.ui.logs.SessionSampleArchiveManager.SourceKind.OCR_TEST &&
                it.runId == "test-1"
        })
        java.util.zip.ZipFile(destination).use { zip ->
            val input = requireNotNull(zip.getEntry("ocr_tests/test-1/input.png"))
            assertEquals(4L, input.size)
            val failure = requireNotNull(zip.getEntry("ocr_tests/test-1/result.json"))
            assertTrue(zip.getInputStream(failure).bufferedReader().use { it.readText() }.contains("OCR_NO_PROGRESS"))
            assertNull(zip.getEntry("ocr_tests/test-active/manifest.json"))
            val manifest = zip.getInputStream(requireNotNull(zip.getEntry("EXPORT-MANIFEST.txt")))
                .bufferedReader().use { it.readText() }
            assertTrue(manifest.contains("OCR 测试=test-1"))
            assertTrue(manifest.contains("活动或未封存事务未打包"))
        }

        var rejectedTamperedZip = false
        try {
            com.freedom.ui.logs.SessionSampleArchiveManager.cleanupAfterVerifiedExport(
                receipt = receipt,
                savedZip = java.io.ByteArrayInputStream("not the exported archive".toByteArray()),
                sampleRoot = sampleRoot,
                diagnosticsRunsDirectory = diagnosticsRuns,
                withSealedHistory = { copy -> copy(emptySet()) },
            )
        } catch (_: IllegalStateException) {
            rejectedTamperedZip = true
        }
        assertTrue(rejectedTamperedZip)
        assertTrue("tampered external copy must preserve original OCR evidence", sealed.isDirectory)

        val cleanup = com.freedom.ui.logs.SessionSampleArchiveManager.cleanupAfterVerifiedExport(
            receipt = receipt,
            savedZip = destination.inputStream(),
            sampleRoot = sampleRoot,
            diagnosticsRunsDirectory = diagnosticsRuns,
            withSealedHistory = { copy -> copy(emptySet()) },
        )
        assertEquals(1, cleanup.deleted)
        assertFalse(sealed.exists())
        assertTrue("unsealed OCR transaction remains untouched",
            File(ocrRoot, "test-active").isDirectory)
    }

    @Test fun diagnosticPipeLossNeverMasqueradesAsCompletePluginEvidence() {
        val records = mutableListOf<Pair<com.freedom.core.logging.RunLogLevel, String>>()
        val drain = OcrPluginDiagnosticDrain { level, message -> records += level to message }
        val start = requireNotNull(
            org.autojs.plugin.paddle.ocr.api.OcrPluginDiagnosticWire.encode(
                "INFO", 10L, "OCR_NATIVE_RUN requestId=ocr-78;model=recognition;phase=START"
            )
        ).toString(Charsets.UTF_8).trimEnd('\n')
        drain.read(sequenceOf(start, "truncated frame"))
        drain.finish(false)
        assertEquals(1, drain.received)
        assertTrue(records.first().second.contains("phase=START"))
        assertEquals(com.freedom.core.logging.RunLogLevel.WARN, records.last().first)
        assertTrue(records.last().second.contains("status=EOF_WITHOUT_PLUGIN_END"))
        assertTrue(records.last().second.contains("rejected=1"))
        assertTrue(records.last().second.contains("pluginEndSeen=false"))
        assertFalse(records.any { it.second.contains("status=PLUGIN_END") })
    }

    private data class RecommendedSelectionCandidate(val packageName: String, val info: PluginInfo)

    private fun assertRecommendedDefault(expectedPackage: String, candidates: List<RecommendedSelectionCandidate>) {
        assertEquals(
            expectedPackage,
            OcrPluginSelection.selectDefault(
                candidates,
                { it.info },
                { it.packageName },
                recommendedDefaultOf = { it?.id == "recommended" },
            )?.packageName,
        )
    }


    // Historical B07 cases: original independent assertions retained.
    @Test
    fun recordsTheCompleteSuccessfulOcrLifecycleInOrder() {
        var now = 100L
        val transitions = mutableListOf<OcrLifecycleTransition>()
        val machine = OcrLifecycleStateMachine({ now }) { transitions += it }

        assertTrue(machine.transition(OcrLifecycleState.DISCOVERING, "request-1", reason = "discover"))
        now += 10
        assertTrue(machine.transition(OcrLifecycleState.BINDING, "request-1", reason = "bind"))
        now += 10
        assertTrue(machine.transition(OcrLifecycleState.SERVICE_READY, "request-1", packageName = "com.freedom.ocr.plugin", reason = "ready"))
        now += 10
        assertTrue(machine.transition(OcrLifecycleState.OCR_RUNNING, "request-1", packageName = "com.freedom.ocr.plugin", reason = "detect"))
        now += 10
        assertTrue(machine.transition(OcrLifecycleState.OCR_SUCCESS, "request-1", packageName = "com.freedom.ocr.plugin", reason = "result"))

        assertEquals(
            listOf(
                OcrLifecycleState.DISCOVERING,
                OcrLifecycleState.BINDING,
                OcrLifecycleState.SERVICE_READY,
                OcrLifecycleState.OCR_RUNNING,
                OcrLifecycleState.OCR_SUCCESS,
            ),
            transitions.map { it.current },
        )
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), transitions.map { it.sequence })
        assertEquals(listOf(100L, 110L, 120L, 130L, 140L), transitions.map { it.atElapsedRealtimeMs })
        assertEquals("com.freedom.ocr.plugin", transitions.last().packageName)
        assertEquals(OcrLifecycleState.OCR_SUCCESS, machine.current())
    }

    @Test
    fun timeoutCanEndARequestThatIsStillBinding() {
        val machine = OcrLifecycleStateMachine()
        machine.transition(OcrLifecycleState.DISCOVERING, "request-bind-timeout", reason = "discover")
        machine.transition(OcrLifecycleState.BINDING, "request-bind-timeout", reason = "bind")
        assertTrue(machine.transition(OcrLifecycleState.OCR_TIMEOUT, "request-bind-timeout", reason = "batch timeout"))
        assertFalse(machine.transition(OcrLifecycleState.SERVICE_READY, "request-bind-timeout", reason = "late bind"))
        assertEquals(OcrLifecycleState.OCR_TIMEOUT, machine.current())
    }

    @Test
    fun imageTransferFailureHasItsOwnTerminalState() {
        val machine = OcrLifecycleStateMachine()
        machine.transition(OcrLifecycleState.DISCOVERING, "request-image", reason = "discover")
        machine.transition(OcrLifecycleState.BINDING, "request-image", reason = "bind")
        machine.transition(OcrLifecycleState.SERVICE_READY, "request-image", reason = "ready")
        machine.transition(OcrLifecycleState.OCR_RUNNING, "request-image", reason = "detect")
        assertTrue(machine.transition(OcrLifecycleState.OCR_IMAGE_TRANSFER_FAILED, "request-image", reason = "pipe failed"))
        assertEquals(OcrLifecycleState.OCR_IMAGE_TRANSFER_FAILED, machine.current())
        assertTrue(OcrPluginFailureKind.IMAGE_TRANSFER_FAILED.isRetryable())
        assertEquals(OcrRecoveryAction.REACQUIRE_FRESH_OBSERVATION,
            OcrPluginFailureKind.IMAGE_TRANSFER_FAILED.recoveryAction())
    }

    @Test
    fun retainedServiceCanServeMultipleSequentialOcrRequests() {
        val machine = OcrLifecycleStateMachine()
        machine.transition(OcrLifecycleState.DISCOVERING, "preflight", reason = "discover")
        machine.transition(OcrLifecycleState.BINDING, "preflight", reason = "bind")
        machine.transition(OcrLifecycleState.SERVICE_READY, "preflight", reason = "verified")
        machine.transition(OcrLifecycleState.OCR_RUNNING, "ocr-1", reason = "first detect")
        assertTrue(machine.transition(OcrLifecycleState.OCR_SUCCESS, "ocr-1", reason = "first result"))
        assertTrue(machine.transition(OcrLifecycleState.SERVICE_READY, "ocr-2", reason = "reuse retained binder"))
        assertTrue(machine.transition(OcrLifecycleState.OCR_RUNNING, "ocr-2", reason = "second detect"))
        assertTrue(machine.transition(OcrLifecycleState.OCR_SUCCESS, "ocr-2", reason = "second result"))
    }

    @Test
    fun imagePipelineFailureIsNotRetryableAsAPluginBindFailure() {
        assertEquals(
            OcrLifecycleState.OCR_IMAGE_TRANSFER_FAILED,
            OcrPluginFailureKind.IMAGE_TRANSFER_FAILED.toLifecycleState(),
        )
        assertTrue(OcrPluginFailureKind.IMAGE_TRANSFER_FAILED.isRetryable())
        assertEquals(OcrRecoveryAction.REACQUIRE_FRESH_OBSERVATION,
            OcrPluginFailureKind.IMAGE_TRANSFER_FAILED.recoveryAction())
    }

    @Test
    fun failureKindsMapToStableUiStatesAndRetryPolicy() {
        assertEquals(OcrLifecycleState.PLUGIN_NOT_INSTALLED, OcrPluginFailureKind.PLUGIN_NOT_INSTALLED.toLifecycleState())
        assertEquals(OcrLifecycleState.PERMISSION_DENIED, OcrPluginFailureKind.PERMISSION_DENIED.toLifecycleState())
        assertEquals(OcrLifecycleState.BIND_FAILED, OcrPluginFailureKind.BIND_REJECTED.toLifecycleState())
        assertEquals(OcrLifecycleState.OCR_TIMEOUT, OcrPluginFailureKind.OCR_TIMEOUT.toLifecycleState())
        assertTrue(OcrPluginFailureKind.BIND_REJECTED.isRetryable())
        assertTrue(OcrPluginFailureKind.BIND_TIMEOUT.isRetryable())
        assertFalse(OcrPluginFailureKind.PERMISSION_DENIED.isRetryable())
        assertFalse(OcrPluginFailureKind.PLUGIN_DISABLED.isRetryable())
        assertTrue(OcrPluginFailureKind.IMAGE_TRANSFER_FAILED.isRetryable())
        assertEquals(OcrRecoveryAction.REACQUIRE_FRESH_OBSERVATION,
            OcrPluginFailureKind.IMAGE_TRANSFER_FAILED.recoveryAction())
    }

    @Test
    fun rejectsNewBatchUntilTheOriginalWorkerActuallyReleasesItsLease() {
        val gate = OcrBatchAdmissionGate()
        val active = gate.tryAcquire()

        assertNotNull(active)
        assertNull(gate.tryAcquire())

        active!!.close()
        assertNotNull(gate.tryAcquire())
    }

    @org.junit.Test
    fun lostReadCannotResumeOldScreenshotEvenWhenPageReturns() {
        var current = true
        var calls = 0
        val admission = retainOcrReadValidity { calls++; current }
        org.junit.Assert.assertTrue(admission())
        current = false
        org.junit.Assert.assertFalse(admission())
        current = true
        org.junit.Assert.assertFalse(admission())
        org.junit.Assert.assertEquals(2, calls)
    }

    @org.junit.Test
    fun failedWindowCheckRetiresReadRatherThanAllowingFurtherRequests() {
        val admission = retainOcrReadValidity { error("window unavailable") }
        org.junit.Assert.assertFalse(admission())
        org.junit.Assert.assertFalse(admission())
    }

    @Test
    fun nonEmptyOcrTextIsAdmittedForModelInput() {
        assertEquals(MessageContentQuality.VERIFIED, MomoOcrQualityPolicy.classify("睡不着呀"))
    }

    @Test
    fun ordinarySingleEngineTextDoesNotRequireIndependentOcrProof() {
        assertEquals(MessageContentQuality.VERIFIED, MomoOcrQualityPolicy.classify("你好，晚上好"))
    }

    @Test
    fun recognizedTextWithVisualMarkerIsAmbiguous() {
        assertRecognizedTextIsAmbiguous(
            "在吗${MomoOcrVisualSymbolGuard.UNKNOWN_VISUAL_SYMBOL}"
        )
    }

    @Test
    fun recognizedTextWithPunctuationMarkerIsAmbiguous() {
        assertRecognizedTextIsAmbiguous(
            "你好${MomoOcrVisualSymbolGuard.UNCERTAIN_TEXT_SYMBOL}"
        )
    }

    @Test
    fun symbolOnlyRecognizedTextIsAmbiguous() {
        assertRecognizedTextIsAmbiguous(")(")
    }

    @Test
    fun recognizedTextWithUncertainLineMarkerIsAmbiguous() {
        assertRecognizedTextIsAmbiguous(
            "${MomoOcrVisualSymbolGuard.UNCERTAIN_SYMBOL_ONLY} 在吗a"
        )
    }

    private fun assertRecognizedTextIsAmbiguous(input: String) {
        assertEquals(MessageContentQuality.AMBIGUOUS, MomoOcrQualityPolicy.classify(input))
    }

    @Test
    fun visualMarkersInTheMiddleOfReadableTextRemainAmbiguous() {
        val markers = listOf(
            MomoOcrVisualSymbolGuard.UNKNOWN_VISUAL_SYMBOL,
            MomoOcrVisualSymbolGuard.UNCERTAIN_TEXT_SYMBOL,
            MomoOcrVisualSymbolGuard.UNCERTAIN_SYMBOL_ONLY
        )
        markers.forEach { marker ->
            assertRecognizedTextIsAmbiguous("你好${marker}还没睡吗")
        }
    }

    @Test
    fun defaultSelectionUsesUpstreamVariantBeforeRecommendedFlag() {
        val candidates = listOf(
            RecommendedSelectionCandidate("com.example.ocr.v5-recommended", PluginInfo().apply {
                id = "recommended"
                variant = "v5"
            }),
            RecommendedSelectionCandidate("com.example.ocr.v6", PluginInfo().apply { variant = "v6" }),
        )
        assertRecommendedDefault("com.example.ocr.v6", candidates)
    }

    @Test
    fun recommendedFlagBreaksEqualVariantTieBeforePackageName() {
        val candidates = listOf(
            RecommendedSelectionCandidate("com.example.ocr.a", PluginInfo().apply { variant = "v6" }),
            RecommendedSelectionCandidate("com.example.ocr.z", PluginInfo().apply {
                id = "recommended"
                variant = "v6"
            }),
        )
        assertRecommendedDefault("com.example.ocr.z", candidates)
    }

    @Test
    fun profileNormalizationMatchesAutoJs6Conventions() {
        assertEquals("pp-ocr-v6-mobile", OcrPluginSelection.normalizeProfile(" PP_OCR V6 Mobile "))
    }

    @Test
    fun screenCropBoundsMatchPaddedBubbleClampedOcrCrop() {
        val bounds = MomoOcrCropGeometry.screenCropBounds(
            rootBounds = ScreenRect(0, 0, 720, 1_600),
            screenBounds = ScreenRect(140, 1_277, 268, 1_320),
            paddingPx = 8,
            clampTo = ScreenRect(140, 1_239, 268, 1_358)
        )

        assertEquals(ScreenRect(140, 1_269, 268, 1_328), bounds)
    }

    @Test fun exactTypedSignalIsNonRetryableTimeout() {
        assertTrue(isNativeInferenceTimeoutSignal(IllegalStateException(OcrPluginContract.INFERENCE_TIMEOUT_SIGNAL)))
        assertTrue(OcrPluginFailureKind.OCR_TIMEOUT.isRetryable())
        assertEquals(OcrRecoveryAction.REACQUIRE_FRESH_OBSERVATION,
            OcrPluginFailureKind.OCR_TIMEOUT.recoveryAction())
        assertEquals(OcrLifecycleState.OCR_TIMEOUT, OcrPluginFailureKind.OCR_TIMEOUT.toLifecycleState())
    }

    @Test fun coldTimeoutIsExactAndUsesExistingFreshObservationPolicy() {
        val marker = OcrPluginContract.COLD_LOAD_TIMEOUT_SIGNAL
        assertTrue(isColdLoadTimeoutSignal(IllegalStateException(marker)))
        assertFalse(isNativeInferenceTimeoutSignal(IllegalStateException(marker)))
        assertFalse(isColdLoadTimeoutSignal(IllegalStateException("prefix $marker")))
        assertFalse(isColdLoadTimeoutSignal(IllegalArgumentException(marker)))
        assertFalse(isColdLoadTimeoutSignal(IllegalStateException(OcrPluginContract.INFERENCE_TIMEOUT_SIGNAL)))
        assertEquals(OcrPluginFailureKind.OCR_COLD_LOAD_TIMEOUT,
            ocrPluginFailureKindFromSignal(IllegalStateException(marker)))
        assertTrue(OcrPluginFailureKind.OCR_COLD_LOAD_TIMEOUT.requiresFreshOcrObservation())
        assertTrue(OcrPluginFailureKind.OCR_COLD_LOAD_TIMEOUT.isRetryable())
        assertEquals(OcrRecoveryAction.REACQUIRE_FRESH_OBSERVATION,
            OcrPluginFailureKind.OCR_COLD_LOAD_TIMEOUT.recoveryAction())
        assertTrue(OcrPluginFailureKind.OCR_TIMEOUT.isRetryable())
        assertEquals(OcrRecoveryAction.REACQUIRE_FRESH_OBSERVATION,
            OcrPluginFailureKind.OCR_TIMEOUT.recoveryAction())
    }

    @Test fun unrelatedErrorsCannotMasqueradeAsTimeout() {
        assertFalse(isNativeInferenceTimeoutSignal(IllegalStateException("other error")))
        assertFalse(isNativeInferenceTimeoutSignal(IllegalStateException("prefix " + OcrPluginContract.INFERENCE_TIMEOUT_SIGNAL)))
        assertFalse(isNativeInferenceTimeoutSignal(IllegalArgumentException(OcrPluginContract.INFERENCE_TIMEOUT_SIGNAL)))
    }
    @Test fun engineChannelFaultsRequireFreshFrameButOrdinaryFailuresKeepExistingPolicy() {
        assertTrue(OcrPluginFailureKind.OCR_TIMEOUT.requiresFreshOcrObservation())
        assertTrue(OcrPluginFailureKind.BINDER_DIED.requiresFreshOcrObservation())
        assertTrue(OcrPluginFailureKind.SERVICE_DISCONNECTED.requiresFreshOcrObservation())
        assertTrue(OcrPluginFailureKind.UNKNOWN.requiresFreshOcrObservation())
        assertEquals(OcrRecoveryAction.REACQUIRE_FRESH_OBSERVATION,
            OcrPluginFailureKind.UNKNOWN.recoveryAction())
        assertTrue(OcrPluginFailureKind.IMAGE_TRANSFER_FAILED.requiresFreshOcrObservation())
        assertEquals(OcrRecoveryAction.REACQUIRE_FRESH_OBSERVATION,
            OcrPluginFailureKind.IMAGE_TRANSFER_FAILED.recoveryAction())
        assertTrue(OcrPluginFailureKind.BIND_TIMEOUT.requiresFreshOcrObservation())
        assertEquals(OcrRecoveryAction.REACQUIRE_FRESH_OBSERVATION,
            OcrPluginFailureKind.BIND_TIMEOUT.recoveryAction())
        assertFalse(OcrPluginFailureKind.REMOTE_CALL_FAILED.requiresFreshOcrObservation())
        assertEquals(OcrRecoveryAction.RETRY_CURRENT_REQUEST,
            OcrPluginFailureKind.REMOTE_CALL_FAILED.recoveryAction())
    }

    @get:Rule val temporary = TemporaryFolder()

    @Test fun rejectsEmptyPartialOrUnrelatedSignerSets() {
        assertTrue(sameOcrSignerSet(setOf("a", "b"), setOf("b", "a")))
        assertFalse(sameOcrSignerSet(emptySet(), emptySet()))
        assertFalse(sameOcrSignerSet(setOf("a", "b"), setOf("a")))
        assertFalse(sameOcrSignerSet(setOf("a"), setOf("c")))
    }

    @Test fun byteBudgetRejectsNewEvidenceWithoutEvictingExistingReview() {
        val root = temporary.newFolder("review")
        val diagnostics = mutableListOf<String>()
        val store = OcrReviewStore(root, maxStoreBytes = 4_096L, onDiagnostic = { diagnostics += it })
        val batch = requireNotNull(store.beginBatch(ByteArray(256), "capture"))
        assertTrue(store.saveEntry(batch, 0, ByteArray(128), ByteArray(128), "row", 0.9f, 1))
        val before = store.listEntries().single()
        assertFalse(store.saveEntry(batch, 1, ByteArray(4_096), null, "overflow", null, 0))
        assertNull(store.beginBatch(ByteArray(4_096), "overflow"))
        assertEquals(before, store.listEntries().single())
        assertTrue(File(before.sourceImagePath).isFile)
        assertTrue(diagnostics.any { it.contains("OCR_REVIEW_CAPACITY_REJECTED") })
        assertTrue(store.deleteAll())
        assertNotNull(store.beginBatch(ByteArray(256), "after explicit delete"))
    }

    @Test fun nodeBudgetAndLegacyOverLimitRejectGrowthWithoutDeletion() {
        val root = temporary.newFolder("legacy")
        repeat(10) { File(root, "old-$it").writeText("preserve") }
        val store = OcrReviewStore(root, maxStoreNodes = 8)
        assertNull(store.beginBatch(ByteArray(1), "new"))
        assertEquals(10, root.listFiles()?.size)
        assertTrue(root.listFiles().orEmpty().all { it.readText() == "preserve" })
    }

    @Test fun metadataFailureAndReviewQuotaKeepOriginalRecord() {
        val root = temporary.newFolder("review-update")
        val store = OcrReviewStore(root, maxStoreBytes = 4_096L)
        val batch = requireNotNull(store.beginBatch(ByteArray(256), "capture"))
        assertFalse(store.saveEntry(batch, 1, null, null, "invalid", Float.NaN, 1))
        assertTrue(store.saveEntry(batch, 0, ByteArray(128), null, "first", null, 0))
        val before = store.listEntries().single()
        assertFalse(store.markReviewed(batch, before.entryId, "CORRECT", "x".repeat(4_000)))
        assertEquals(before, store.listEntries().single())
        assertTrue(store.markReviewed(batch, before.entryId, "CORRECT", "ok"))
        assertEquals("ok", store.listEntries().single().correctedText)
    }

    @Test fun duplicateRowCannotReplaceExistingEvidence() {
        val store = OcrReviewStore(temporary.newFolder("duplicate"))
        val batch = requireNotNull(store.beginBatch(ByteArray(16), "capture"))
        assertTrue(store.saveEntry(batch, 0, ByteArray(16), null, "first", null, 0))
        assertFalse(store.saveEntry(batch, 0, ByteArray(16), null, "second", null, 0))
        assertEquals("first", store.listEntries().single().recognizedText)
    }

    // Behavior cases run through the production OCR guards and policy components.
    @Test
    fun mapsScreenCoordinatesToScaledScreenshotAndClampsToBubble() = CropBoundsFixture().mapsScreenCoordinatesToScaledScreenshotAndClampsToBubble()

    @Test
    fun returnsNullWhenBodyIsOutsideVisibleRoot() = CropBoundsFixture().returnsNullWhenBodyIsOutsideVisibleRoot()

    private class CropBoundsFixture {
        fun mapsScreenCoordinatesToScaledScreenshotAndClampsToBubble() {
            val mapped = MomoOcrCropGeometry.mapToBitmapRect(
                rootBounds = ScreenRect(0, 0, 720, 1_600),
                screenBounds = ScreenRect(140, 472, 455, 595),
                bitmapWidth = 1_440,
                bitmapHeight = 3_200,
                paddingPx = 8,
                clampTo = ScreenRect(140, 434, 455, 633)
            )

            assertEquals(ScreenRect(280, 928, 910, 1_206), mapped)
        }

        fun returnsNullWhenBodyIsOutsideVisibleRoot() {
            val mapped = MomoOcrCropGeometry.mapToBitmapRect(
                rootBounds = ScreenRect(0, 0, 720, 1_600),
                screenBounds = ScreenRect(100, 1_700, 300, 1_800),
                bitmapWidth = 720,
                bitmapHeight = 1_600
            )

            assertNull(mapped)
        }
    }

    @Test
    fun emptyResultIsFailed() = RecognitionQualityFixture().emptyResultIsFailed()

    @Test
    fun standaloneEmojiKeycapsAndPunctuationDoNotBecomeVerifiedText() = RecognitionQualityFixture().standaloneEmojiKeycapsAndPunctuationDoNotBecomeVerifiedText()

    @Test
    fun normalTextWithPunctuationAndNumbersStaysVerified() = RecognitionQualityFixture().normalTextWithPunctuationAndNumbersStaysVerified()

    private class RecognitionQualityFixture {
        fun emptyResultIsFailed() {
            assertEquals(MessageContentQuality.FAILED, MomoOcrQualityPolicy.classify(" \n\t"))
        }

        fun standaloneEmojiKeycapsAndPunctuationDoNotBecomeVerifiedText() {
            listOf("😊", "❤️", "1️⃣", "?!", "....").forEach { symbol ->
                assertEquals(MessageContentQuality.AMBIGUOUS, MomoOcrQualityPolicy.classify(symbol))
            }
        }

        fun normalTextWithPunctuationAndNumbersStaysVerified() {
            listOf("晚上好😊", "Hi :)", "8点见？", "666").forEach { text ->
                assertEquals(MessageContentQuality.VERIFIED, MomoOcrQualityPolicy.classify(text))
            }
        }
    }

    @Test
    fun uncertaintyWithinSameLineIsNeverStrippedToAdmitNeighborText() = TextProjectionFixture().uncertaintyWithinSameLineIsNeverStrippedToAdmitNeighborText()

    @Test
    fun independentlyRecognizedLinesSurviveASeparateUncertainVisualLine() = TextProjectionFixture().independentlyRecognizedLinesSurviveASeparateUncertainVisualLine()

    @Test
    fun edgeVisualRegionNeedsSeparateMatchingOcrEvidence() = TextProjectionFixture().edgeVisualRegionNeedsSeparateMatchingOcrEvidence()

    @Test
    fun mismatchedOrReorderedTokensMustFailClosed() = TextProjectionFixture().mismatchedOrReorderedTokensMustFailClosed()

    private class TextProjectionFixture {
        private fun line(text: String, top: Int = 0): OcrVisualLine =
            OcrVisualLine(text, OcrVisualRect(0, top, 150, top + 24), emptyList())

        fun uncertaintyWithinSameLineIsNeverStrippedToAdmitNeighborText() {
            val region = OcrVisualRect(22, 2, 44, 23)
            val rendered = MomoOcrVisualSymbolGuard.reconcileWithTokens(
                listOf(line("在吗a")), listOf(region)
            )
            assertEquals("${MomoOcrVisualSymbolGuard.UNCERTAIN_SYMBOL_ONLY} 在吗a", rendered.text)
            assertNull(MomoOcrTextProjector.extract(rendered.text, rendered.tokens))
        }

        fun edgeVisualRegionNeedsSeparateMatchingOcrEvidence() {
            val line = OcrVisualLine("哈哈，我也是，牛马生活", OcrVisualRect(0, 0, 392, 59), emptyList())
            val region = OcrVisualRect(355, 14, 391, 48)
            val rendered = MomoOcrVisualSymbolGuard.reconcileWithTokens(listOf(line), listOf(region))
            assertNull(MomoOcrTextProjector.extract(rendered.text, rendered.tokens))
            val bounds = OcrTextProjection.isolatedCropBounds(OcrContentRect(0, 0, 392, 59),
                OcrContentRect(355, 14, 391, 48), 392, 59)!!
            assertEquals(OcrContentRect(0, 0, 353, 59), bounds)
            val proof = OcrIsolatedTextEvidence(bounds, OcrContentRect(1, 16, 350, 47), line.text, 0.95f)
            val tokens = rendered.tokens.map {
                if (it.kind == OcrContentKind.TEXT) it.copy(isolatedTextEvidence = proof) else it
            }
            val projection = MomoOcrTextProjector.extract(rendered.text, tokens)!!
            assertEquals(line.text, projection.text)
            assertEquals(OcrTextProjectionStatus.PARTIAL, projection.status)
            assertEquals(MessageContentQuality.AMBIGUOUS, MomoOcrQualityPolicy.classify(rendered.text))
            assertNull(OcrTextProjection.isolatedCropBounds(OcrContentRect(0, 0, 392, 59),
                OcrContentRect(180, 14, 214, 48), 392, 59))
            assertEquals(OcrContentRect(38, 0, 392, 59),
                OcrTextProjection.isolatedCropBounds(OcrContentRect(0, 0, 392, 59),
                    OcrContentRect(0, 14, 36, 48), 392, 59))
        }

        fun independentlyRecognizedLinesSurviveASeparateUncertainVisualLine() {
            val region = OcrVisualRect(20, 42, 46, 61)
            val rendered = MomoOcrVisualSymbolGuard.reconcileWithTokens(
                listOf(line("今晚有空吗"), line("在吗a", 40), line("明天也可以", 90)),
                listOf(region)
            )
            val projection = MomoOcrTextProjector.extract(rendered.text, rendered.tokens)!!
            assertEquals("今晚有空吗\n明天也可以", projection.text)
            assertEquals(OcrTextProjectionStatus.PARTIAL, projection.status)
            assertEquals(listOf(0, 2), projection.includedLineIndices)
            assertEquals(listOf(1), projection.excludedLineIndices)
            assertEquals(MessageContentQuality.AMBIGUOUS, MomoOcrQualityPolicy.classify(rendered.text))
        }

        fun mismatchedOrReorderedTokensMustFailClosed() {
            val rendered = MomoOcrVisualSymbolGuard.reconcileWithTokens(
                listOf(line("第一行"), line("第二行", 80)), emptyList()
            )
            assertNull(MomoOcrTextProjector.extract(rendered.text + "尾部", rendered.tokens))
            assertNull(MomoOcrTextProjector.extract(rendered.text, rendered.tokens.reversed()))
            assertNull(MomoOcrTextProjector.extract(rendered.text, rendered.tokens.dropLast(1)))
        }
    }

    @Test
    fun coloredEmojiMisreadAsAsciiLetterIsReplacedByExplicitUnknownMarker() = VisualEvidenceFixture().coloredEmojiMisreadAsAsciiLetterIsReplacedByExplicitUnknownMarker()

    @Test
    fun visualSymbolWithoutCharacterGeometryMakesWholeLineUncertain() = VisualEvidenceFixture().visualSymbolWithoutCharacterGeometryMakesWholeLineUncertain()

    @Test
    fun lowConfidencePunctuationIsMarkedForReviewInsteadOfPassedAsCertain() = VisualEvidenceFixture().lowConfidencePunctuationIsMarkedForReviewInsteadOfPassedAsCertain()

    private class VisualEvidenceFixture {
        fun coloredEmojiMisreadAsAsciiLetterIsReplacedByExplicitUnknownMarker() {
            val line = OcrVisualLine(
                text = "嗨打个招呼e你这么晚也没睡",
                bounds = OcrVisualRect(0, 0, 160, 24),
                symbols = listOf(
                    OcrVisualSymbol("e", OcrVisualRect(58, 3, 70, 19), 0.91f)
                )
            )

            val result = MomoOcrVisualSymbolGuard.reconcile(
                lines = listOf(line),
                colorRegions = listOf(OcrVisualRect(57, 2, 71, 20))
            )

            assertEquals("嗨打个招呼${MomoOcrVisualSymbolGuard.UNKNOWN_VISUAL_SYMBOL}你这么晚也没睡", result)
            assertTrue(result.contains(MomoOcrVisualSymbolGuard.UNKNOWN_VISUAL_SYMBOL))
            assertTrue(!result.contains("招呼e你"))
        }

        fun lowConfidencePunctuationIsMarkedForReviewInsteadOfPassedAsCertain() {
            val line = OcrVisualLine(
                text = "你好？真的！",
                bounds = OcrVisualRect(0, 0, 100, 24),
                symbols = listOf(OcrVisualSymbol("？", OcrVisualRect(32, 2, 44, 22), 0.21f))
            )
            assertEquals(
                "你好${MomoOcrVisualSymbolGuard.UNCERTAIN_TEXT_SYMBOL}真的！",
                MomoOcrVisualSymbolGuard.reconcile(listOf(line), emptyList())
            )
        }

        fun visualSymbolWithoutCharacterGeometryMakesWholeLineUncertain() {
            val line = OcrVisualLine(
                text = "在吗a",
                bounds = OcrVisualRect(0, 0, 80, 24),
                symbols = emptyList()
            )
            assertEquals(
                "${MomoOcrVisualSymbolGuard.UNCERTAIN_SYMBOL_ONLY} 在吗a",
                MomoOcrVisualSymbolGuard.reconcile(
                    listOf(line),
                    listOf(OcrVisualRect(30, 2, 50, 22))
                )
            )
        }
    }

    @Test
    fun recognitionReuseSlotRetiresPreviousBatchAndLatePublications() = RecognitionReuseFixture().recognitionReuseSlotRetiresPreviousBatchAndLatePublications()

    @Test
    fun previousRecognitionBatchRequiresCurrentCompleteSameWindowAndBoundedAge() = RecognitionReuseFixture().previousRecognitionBatchRequiresCurrentCompleteSameWindowAndBoundedAge()

    @Test
    fun outgoingBaselineReuseRequiresConfirmedBatchAndExactPixelsAndStructure() = RecognitionReuseFixture().outgoingBaselineReuseRequiresConfirmedBatchAndExactPixelsAndStructure()

    @Test
    fun mismatchedOrMissingOcrEvidenceCannotBeUsedForPartialAdmission() = RecognitionReuseFixture().mismatchedOrMissingOcrEvidenceCannotBeUsedForPartialAdmission()

    private class RecognitionReuseFixture {
        private val listBounds = ScreenRect(0, 0, 720, 900)

        private fun target(row: Int = 3) = ChatMessageOcrTarget(
            rowIndex = row,
            rowBounds = ScreenRect(0, 200, 720, 335),
            bodyBounds = ScreenRect(140, 215, 450, 300),
            bubbleBounds = ScreenRect(125, 202, 470, 318),
            avatarBounds = ScreenRect(12, 205, 85, 280)
        )

        private fun line(text: String, top: Int = 0, symbols: List<OcrVisualSymbol> = emptyList()) =
            OcrVisualLine(text, OcrVisualRect(0, top, 200, top + 28), symbols)

        fun recognitionReuseSlotRetiresPreviousBatchAndLatePublications() {
            val slot = MomoChatMessageOcrProcessor.RecognitionReuseSlot<String>()
            val first = slot.begin()
            assertNull(first.previous)
            assertTrue(slot.publish(first, "first"))
            val second = slot.begin()
            assertEquals("first", second.previous)
            assertFalse(slot.publish(first, "stale-first"))
            // A failed/timed-out batch never publishes, and its consumed predecessor stays retired.
            val third = slot.begin()
            assertNull(third.previous)
            assertFalse(slot.publish(second, "late-second"))
            assertTrue(slot.publish(third, "third"))
            slot.invalidate()
            assertFalse(slot.publish(third, "late-third"))
            val fourth = slot.begin()
            assertNull(fourth.previous)
            slot.close()
            assertFalse(slot.publish(fourth, "after-close"))
            val afterClose = slot.begin()
            assertNull(afterClose.previous)
            assertFalse(slot.publish(afterClose, "closed"))
        }

        fun previousRecognitionBatchRequiresCurrentCompleteSameWindowAndBoundedAge() {
            val session = "momo|1|13|conversation=42"
            val batch = ChatMessageBatch(MessageReadStatus.SUCCESS, session, emptyList(), 1, 1, false,
                61_000L, ocrTargets = listOf(target()))
            fun eligible(current: ChatMessageBatch, previousSession: String = session, previousAt: Long = 1_000L) =
                MomoChatMessageOcrProcessor.canReusePreviousRecognitionBatch(current, previousSession, previousAt)
            assertTrue(eligible(batch))
            assertFalse(eligible(batch.copy(capturedAtMillis = 61_001L)))
            assertFalse(eligible(batch.copy(capturedAtMillis = 999L)))
            assertFalse(eligible(batch, previousSession = "momo|1|14|conversation=42"))
            assertFalse(eligible(batch, previousSession = "momo|1|13|conversation=99"))
            assertFalse(eligible(batch.copy(windowSessionKey = null)))
            assertFalse(eligible(batch.copy(windowSessionKey = "momo|1|13|conversation=unknown"),
                previousSession = "momo|1|13|conversation=unknown"))
            assertFalse(eligible(batch.copy(truncated = true)))
            assertFalse(eligible(batch.copy(coordinateSpaceReliable = false)))
            assertFalse(eligible(batch.copy(ocrTargets = emptyList())))
            assertFalse(eligible(batch.copy(ocrTargets = List(21) { target(it) })))
            assertTrue(MomoChatMessageOcrProcessor.canRetainRecognitionBatch(batch))
        }

        fun outgoingBaselineReuseRequiresConfirmedBatchAndExactPixelsAndStructure() {
            val outgoing = target().copy(
                explicitDirectionHint = ChatMessageDirection.OUTGOING,
                identityDirectionHint = ChatMessageDirection.OUTGOING,
                structureSignature = "verified-row",
                neighborSignature = "previous-row"
            )
            val batch = ChatMessageBatch(
                MessageReadStatus.SUCCESS, "momo|1|13|conversation=42",
                emptyList(), 1, 1, false, 1L,
                windowSnapshotSignature = "structure-one"
            )
            val png = byteArrayOf(1, 2, 3)
            val key = MomoChatMessageOcrProcessor.outgoingBaselineCropReuseKey(batch, outgoing, png)
            assertNotNull(key)
            assertEquals(key, MomoChatMessageOcrProcessor.outgoingBaselineCropReuseKey(batch, outgoing, png.copyOf()))
            assertNotEquals(key, MomoChatMessageOcrProcessor.outgoingBaselineCropReuseKey(
                batch, outgoing.copy(rowIndex = outgoing.rowIndex + 1), png))
            assertNotEquals(key, MomoChatMessageOcrProcessor.outgoingBaselineCropReuseKey(batch, outgoing, byteArrayOf(1, 2, 4)))
            assertNotEquals(key, MomoChatMessageOcrProcessor.outgoingBaselineCropReuseKey(
                batch, outgoing.copy(neighborSignature = "changed-neighbor"), png))
            assertNotEquals(key, MomoChatMessageOcrProcessor.outgoingBaselineCropReuseKey(
                batch, outgoing.copy(bodyBounds = ScreenRect(140, 216, 450, 301)), png))
            assertNotEquals(key, MomoChatMessageOcrProcessor.outgoingBaselineCropReuseKey(
                batch.copy(windowSessionKey = "momo|1|14|conversation=42"), outgoing, png))
            assertNull(MomoChatMessageOcrProcessor.incomingCropReuseKey(batch, outgoing, png))
            assertNull(MomoChatMessageOcrProcessor.outgoingBaselineCropReuseKey(
                batch.copy(truncated = true), outgoing, png))
            assertNull(MomoChatMessageOcrProcessor.outgoingBaselineCropReuseKey(
                batch.copy(windowSnapshotSignature = ""), outgoing, png))
            assertNull(MomoChatMessageOcrProcessor.outgoingBaselineCropReuseKey(
                batch, outgoing.copy(identityDirectionHint = null), png))
            assertTrue(MomoChatMessageOcrProcessor.canReuseConfirmedOutgoingBaseline(
                "confirmed", "confirmed", "structure-one", "structure-one"))
            // Actual send proof always has a null authorization, even with identical pixels.
            assertFalse(MomoChatMessageOcrProcessor.canReuseConfirmedOutgoingBaseline(
                null, "confirmed", "structure-one", "structure-one"))
            assertFalse(MomoChatMessageOcrProcessor.canReuseConfirmedOutgoingBaseline(
                "confirmed", "another-batch", "structure-one", "structure-one"))
            assertFalse(MomoChatMessageOcrProcessor.canReuseConfirmedOutgoingBaseline(
                "confirmed", "confirmed", "structure-two", "structure-one"))
            assertFalse(MomoChatMessageOcrProcessor.canReuseConfirmedOutgoingBaseline(
                "confirmed", "confirmed", "", ""))
        }

        fun mismatchedOrMissingOcrEvidenceCannotBeUsedForPartialAdmission() {
            val result = MomoOcrVisualSymbolGuard.reconcileWithTokens(
                listOf(line("你好😊还没睡")), emptyList()
            )
            assertNull(MomoOcrTextProjector.extract(result.text + "篡改", result.tokens))
            assertNull(MomoOcrTextProjector.extract(result.text, result.tokens.dropLast(1)))
            assertNull(MomoOcrTextProjector.extract(result.text, result.tokens.reversed()))
            val onlyClassification = target().copy(classificationOnly = true)
            assertTrue(MomoChatOcrCandidateMapper.parse(
                listOf(onlyClassification), mapOf(3 to "个人资料"), listBounds,
                ChatMessageParser(), 10
            ).isEmpty())
        }
    }

    @Test
    fun timeoutDoesNotImplicitlyReleaseTheWorkerLease() = WorkerAdmissionFixture().timeoutDoesNotImplicitlyReleaseTheWorkerLease()

    @Test
    fun concurrentAttemptsAdmitOnlyOneBatch() = WorkerAdmissionFixture().concurrentAttemptsAdmitOnlyOneBatch()

    private class WorkerAdmissionFixture {
        fun timeoutDoesNotImplicitlyReleaseTheWorkerLease() {
            val gate = OcrBatchAdmissionGate()
            val lease = gate.tryAcquire()!!

            // The caller may have timed out, but only the worker's finally block releases the lease.
            assertNull(gate.tryAcquire())
            lease.close()
            assertNotNull(gate.tryAcquire())
        }

        fun concurrentAttemptsAdmitOnlyOneBatch() {
            val gate = OcrBatchAdmissionGate()
            val start = CountDownLatch(1)
            val completed = CountDownLatch(8)
            val admitted = AtomicInteger(0)
            val leases = java.util.Collections.synchronizedList(mutableListOf<OcrBatchAdmissionGate.Lease>())

            repeat(8) {
                Thread {
                    start.await()
                    gate.tryAcquire()?.let {
                        admitted.incrementAndGet()
                        leases += it
                    }
                    completed.countDown()
                }.start()
            }
            start.countDown()

            assertTrue(completed.await(2, TimeUnit.SECONDS))
            org.junit.Assert.assertEquals(1, admitted.get())
            leases.forEach { it.close() }
        }

    }

    @Test
    fun rejectedBindingReleasesBeforeNextAttempt() = BindingLifetimeFixture().rejectedBindingReleasesBeforeNextAttempt()

    @Test
    fun exceptionalBindingAndInterruptedWaitReleaseExactlyOnce() = BindingLifetimeFixture().exceptionalBindingAndInterruptedWaitReleaseExactlyOnce()

    @Test
    fun successfulBindingRemainsOwnedUntilExplicitClose() = BindingLifetimeFixture().successfulBindingRemainsOwnedUntilExplicitClose()

    private class BindingLifetimeFixture {
        fun rejectedBindingReleasesBeforeNextAttempt() {
            val events = mutableListOf<String>()
            repeat(2) {
                val registration = OcrBindingRegistration { events += "unbind" }
                val expected = IllegalStateException("bindService returned false")
                try {
                    registration.initialize(registration::close) {
                        events += "bind"
                        throw expected
                    }
                    fail("Rejected binding must not succeed")
                } catch (actual: IllegalStateException) {
                    assertSame(expected, actual)
                }
                registration.close()
            }
            assertEquals(listOf("bind", "unbind", "bind", "unbind"), events)
        }

        fun exceptionalBindingAndInterruptedWaitReleaseExactlyOnce() {
            listOf(SecurityException("denied"), InterruptedException("cancelled")).forEach { expected ->
                var releases = 0
                val registration = OcrBindingRegistration { releases++ }
                try {
                    registration.initialize(registration::close) { throw expected }
                    fail("Binding initialization must fail")
                } catch (actual: Exception) {
                    assertSame(expected, actual)
                }
                registration.close()
                assertEquals(1, releases)
            }
        }

        fun successfulBindingRemainsOwnedUntilExplicitClose() {
            var releases = 0
            val registration = OcrBindingRegistration { releases++ }
            assertEquals("verified", registration.initialize(registration::close) { "verified" })
            assertEquals(0, releases)
            registration.close()
            registration.close()
            assertEquals(1, releases)
        }
    }

    @Test
    fun emptyRecognitionIsDistinctFromPluginOrCallFailure() = HostLifecycleFixture().emptyRecognitionIsDistinctFromPluginOrCallFailure()

    @Test
    fun transientBindFailureCanRecoverThroughRediscovery() = HostLifecycleFixture().transientBindFailureCanRecoverThroughRediscovery()

    @Test
    fun runningRequestCanEndInAnExplicitTimeoutState() = HostLifecycleFixture().runningRequestCanEndInAnExplicitTimeoutState()

    @Test
    fun rejectsUnsafeTransitionAndDoesNotCorruptCurrentState() = HostLifecycleFixture().rejectsUnsafeTransitionAndDoesNotCorruptCurrentState()

    private class HostLifecycleFixture {
        fun emptyRecognitionIsDistinctFromPluginOrCallFailure() {
            val machine = OcrLifecycleStateMachine()
            machine.transition(OcrLifecycleState.DISCOVERING, "request-2", reason = "discover")
            machine.transition(OcrLifecycleState.BINDING, "request-2", reason = "bind")
            machine.transition(OcrLifecycleState.SERVICE_READY, "request-2", reason = "ready")
            machine.transition(OcrLifecycleState.OCR_RUNNING, "request-2", reason = "detect")
            assertTrue(machine.transition(OcrLifecycleState.OCR_EMPTY_RESULT, "request-2", reason = "no text lines"))
            assertEquals(OcrLifecycleState.OCR_EMPTY_RESULT, machine.current())
        }

        fun transientBindFailureCanRecoverThroughRediscovery() {
            val machine = OcrLifecycleStateMachine()
            machine.transition(OcrLifecycleState.DISCOVERING, "request-3", reason = "discover")
            machine.transition(OcrLifecycleState.BINDING, "request-3", reason = "bind")
            assertTrue(machine.transition(OcrLifecycleState.BIND_FAILED, "request-3", reason = "bindService false"))
            assertTrue(machine.transition(OcrLifecycleState.DISCOVERING, "request-3", attempt = 2, reason = "retry"))
            assertTrue(machine.transition(OcrLifecycleState.BINDING, "request-3", attempt = 2, reason = "bind"))
            assertTrue(machine.transition(OcrLifecycleState.SERVICE_READY, "request-3", attempt = 2, reason = "ready"))
        }

        fun runningRequestCanEndInAnExplicitTimeoutState() {
            val machine = OcrLifecycleStateMachine()
            machine.transition(OcrLifecycleState.DISCOVERING, "request-timeout", reason = "discover")
            machine.transition(OcrLifecycleState.BINDING, "request-timeout", reason = "bind")
            machine.transition(OcrLifecycleState.SERVICE_READY, "request-timeout", reason = "ready")
            machine.transition(OcrLifecycleState.OCR_RUNNING, "request-timeout", reason = "detect")
            assertTrue(machine.transition(OcrLifecycleState.OCR_TIMEOUT, "request-timeout", reason = "batch timeout"))
            assertEquals(OcrLifecycleState.OCR_TIMEOUT, machine.current())
            assertFalse(machine.transition(OcrLifecycleState.OCR_SUCCESS, "request-timeout", reason = "late result after timeout"))
        }

        fun rejectsUnsafeTransitionAndDoesNotCorruptCurrentState() {
            val machine = OcrLifecycleStateMachine()
            assertFalse(machine.transition(OcrLifecycleState.OCR_SUCCESS, "request-4", reason = "invalid without OCR"))
            assertEquals(OcrLifecycleState.IDLE, machine.current())
        }
    }

    @Test
    fun defaultSelectionPrefersNewerVariantThenStablePackageName() = PluginSelectionFixture().defaultSelectionPrefersNewerVariantThenStablePackageName()

    @Test
    fun matchesEngineIdEngineVariantAndProfile() = PluginSelectionFixture().matchesEngineIdEngineVariantAndProfile()

    private class PluginSelectionFixture {
        fun matchesEngineIdEngineVariantAndProfile() {
            val info = PluginInfo().apply {
                id = "freedom-paddle-ocr-pp-ocrv6-small"
                engine = "paddle-ocr"
                variant = "v6-small"
            }
            assertTrue(OcrPluginSelection.matches(info, info.id, "paddle-ocr", "v6-small", null))
            assertFalse(OcrPluginSelection.matches(info, null, "rapid-ocr", null, null))
            assertFalse(OcrPluginSelection.matches(info, null, null, "v5", null))
            assertFalse(OcrPluginSelection.matches(info, "another-plugin", null, null, null))
        }

        fun defaultSelectionPrefersNewerVariantThenStablePackageName() {
            data class Candidate(val packageName: String, val info: PluginInfo)
            val candidates = listOf(
                Candidate("com.example.ocr.v5", PluginInfo().apply { variant = "v5" }),
                Candidate("com.example.ocr.v6", PluginInfo().apply { variant = "v6-small" }),
                Candidate("com.example.ocr.v6-alt", PluginInfo().apply { variant = "v6" }),
            )
            assertEquals(
                "com.example.ocr.v6",
                OcrPluginSelection.selectDefault(candidates, { it.info }, { it.packageName })?.packageName,
            )
        }
    }
}


class OcrPerformanceDiagnosticsTest {
    @Test fun diagnosticPipeFramesAreBoundedAndDoNotExportExceptionMessages() {
        val bytes = OcrPluginDiagnosticWire.encode("ERROR", 42L,
            "OCR_STAGE stage=INFERENCE_FAILED;type=IllegalStateException;message=private text\nsecond line")!!
        val record = OcrPluginDiagnosticWire.decode(bytes.toString(Charsets.UTF_8).trimEnd())!!
        assertEquals("ERROR", record.level)
        assertEquals(42L, record.elapsedMs)
        assertEquals("OCR_STAGE stage=INFERENCE_FAILED;type=IllegalStateException", record.message)
        assertNull(OcrPluginDiagnosticWire.encode("INFO", 0, "OCR_STAGE " + "x".repeat(2048)))
        assertNull(OcrPluginDiagnosticWire.decode("INFO|0|unrelated text"))
        assertNull(OcrPluginDiagnosticWire.decode("INFO|0|OCR_STAGE;message=private"))
    }

    @Test fun terminalDiagnosticFrameEndsDrainWithoutWaitingForEof() {
        val records = mutableListOf<Pair<RunLogLevel, String>>()
        val drain = OcrPluginDiagnosticDrain { level, message -> records.add(level to message) }
        drain.read(sequence {
            yield("INFO|10|OCR_STAGE stage=REQUEST_SUCCESS")
            yield("INFO|11|OCR_PLUGIN_DIAGNOSTIC_END dropped=0")
            error("Reader must not wait for EOF after a terminal frame")
        })
        drain.finish(interrupted = false)
        assertEquals(2, drain.received)
        assertEquals(RunLogLevel.INFO to
            "OCR_PLUGIN_DIAGNOSTIC_CHANNEL_END status=PLUGIN_END;received=2;rejected=0;pluginEndSeen=true",
            records.last())
    }

    @Test fun diagnosticDrainStillReportsMissingEndInterruptionAndRejectedFrames() {
        fun result(lines: Sequence<String>, interrupted: Boolean = false): Pair<RunLogLevel, String> {
            val records = mutableListOf<Pair<RunLogLevel, String>>()
            val drain = OcrPluginDiagnosticDrain { level, message -> records.add(level to message) }
            try {
                drain.read(lines)
            } catch (_: IllegalStateException) {
                drain.finish(interrupted = true)
                return records.last()
            }
            drain.finish(interrupted)
            return records.last()
        }
        val missing = result(sequenceOf("INFO|10|OCR_STAGE stage=REQUEST_SUCCESS"))
        assertEquals(RunLogLevel.WARN, missing.first)
        assertTrue(missing.second.contains("status=EOF_WITHOUT_PLUGIN_END"))
        val invalidEnd = result(sequenceOf("INFO|10|OCR_PLUGIN_DIAGNOSTIC_END dropped=invalid"))
        assertEquals(RunLogLevel.WARN, invalidEnd.first)
        assertTrue(invalidEnd.second.contains("pluginEndSeen=false"))
        val interrupted = result(sequence {
            yield("INFO|10|OCR_STAGE stage=REQUEST_RECEIVED")
            error("pipe interrupted")
        })
        assertEquals(RunLogLevel.WARN, interrupted.first)
        assertTrue(interrupted.second.contains("status=READ_INTERRUPTED"))
        val rejected = result(sequenceOf("invalid frame", "INFO|11|OCR_PLUGIN_DIAGNOSTIC_END dropped=0"))
        assertEquals(RunLogLevel.WARN, rejected.first)
        assertTrue(rejected.second.contains("rejected=1;pluginEndSeen=true"))
    }

    @Test fun pluginDroppedEvidenceWarningIsPreservedEvenWithValidTerminalFrame() {
        val records = mutableListOf<Pair<RunLogLevel, String>>()
        val drain = OcrPluginDiagnosticDrain { level, message -> records.add(level to message) }
        drain.read(sequenceOf("WARN|11|OCR_PLUGIN_DIAGNOSTIC_END dropped=3"))
        drain.finish(interrupted = false)
        assertEquals(RunLogLevel.WARN to "pluginElapsedMs=11;OCR_PLUGIN_DIAGNOSTIC_END dropped=3", records.first())
        assertTrue(records.last().second.contains("status=PLUGIN_END"))
    }

    @Test fun missingMetricsAreNotZeroAndOldPluginStillWorks() {
        val text = OcrPerformanceDiagnostics.formatFields(
            { key -> if (key == OcrPluginContract.EXTRA_TOTAL_TIME_MS) 172L else null },
            { null }
        )
        assertTrue(text.contains("engineTotalMs=172"))
        assertTrue(text.contains("recInferenceMs=UNAVAILABLE"))
        assertTrue(text.contains("recInputShapes=UNAVAILABLE"))
    }

    @Test fun metricsPreserveZeroAndSeparateRecognitionStages() {
        val values = mapOf(
            OcrPluginContract.EXTRA_REC_PREPROCESS_MS to 0L,
            OcrPluginContract.EXTRA_REC_INFERENCE_MS to 17095L,
            OcrPluginContract.EXTRA_REC_POSTPROCESS_MS to 3L
        )
        val text = OcrPerformanceDiagnostics.formatFields(values::get) { "[1,3,48,320]" }
        assertTrue(text.contains("recPreprocessMs=0"))
        assertTrue(text.contains("recInferenceMs=17095"))
        assertTrue(text.contains("recPostprocessMs=3"))
        assertTrue(text.contains("recInputShapes=[1,3,48,320]"))
    }

    @Test fun seriesAreBoundedAndArbitraryPluginTextIsNotLogged() {
        assertEquals("[1,3,48,320]", OcrPerformanceDiagnostics.formatShape(listOf(1,3,48,320)))
        assertEquals("UNAVAILABLE", OcrPerformanceDiagnostics.formatLineTimes(emptyList()))
        assertTrue(OcrPerformanceDiagnostics.formatLineTimes(List(100) { 1L }).endsWith("(+84)"))
        val text = OcrPerformanceDiagnostics.formatFields({ null }, { "private message" })
        assertFalse(text.contains("private message"))
        assertTrue(text.contains("detInputShape=UNAVAILABLE"))
    }

    @Test fun slowWarningIsSingleShotAndNeverReopensAfterFinish() {
        val call = OcrSlowCallObservation(100L)
        assertNull(call.claimSlowWarning(1099L))
        assertEquals(1000L, call.claimSlowWarning(1100L))
        assertNull(call.claimSlowWarning(5000L))
        call.finish()
        assertNull(call.claimSlowWarning(6000L))
    }

    @Test fun fastCompletionAndOldAttemptCannotWarnForNextAttempt() {
        val old = OcrSlowCallObservation(0L)
        old.finish()
        val next = OcrSlowCallObservation(2000L)
        assertNull(old.claimSlowWarning(3000L))
        assertEquals(1000L, next.claimSlowWarning(3000L))
    }
}

class OcrPluginDiscoveryReportTest {
    @Test
    fun emptyServiceQueryDoesNotClaimThatPluginApkIsNotInstalled() {
        val report = OcrPluginDiscoveryReport(
            plugins = emptyList(),
            attempts = 3,
            serviceCandidateCount = 0,
            eligibleServiceCount = 0,
            queryCompleted = true,
            failures = emptyList(),
        )

        assertTrue(report.diagnosticMessage().contains("不等同于确认 APK 未安装"))
    }

    @Test
    fun failedBinderValidationIsReportedSeparatelyFromMissingService() {
        val report = OcrPluginDiscoveryReport(
            plugins = emptyList(),
            attempts = 2,
            serviceCandidateCount = 1,
            eligibleServiceCount = 1,
            queryCompleted = true,
            failures = listOf("com.example.ocr：等待 OCR 插件连接超时"),
        )

        assertTrue(report.diagnosticMessage().contains("连接或元数据验证未成功"))
        assertTrue(report.diagnosticMessage().contains("连接超时"))
    }
}


class MomoChatOcrCandidateMapperTest {
    private fun assertAmbiguousMessagePreservedButNotAiEligible(text: String, messages: List<ChatMessage>) {
        assertEquals(1, messages.size)
        assertEquals(text, messages.single().content)
        assertEquals(MessageContentQuality.AMBIGUOUS, messages.single().contentQuality)
        assertFalse(messages.single().isAiInputEligible)
    }

    private val listBounds = ScreenRect(0, 293, 720, 1_359)
    private val incomingTarget = ChatMessageOcrTarget(
        rowIndex = 1,
        rowBounds = ScreenRect(0, 434, 720, 602),
        bodyBounds = ScreenRect(140, 472, 455, 515),
        bubbleBounds = ScreenRect(140, 434, 455, 553),
        avatarBounds = ScreenRect(15, 434, 105, 524)
    )
    private val outgoingTarget = ChatMessageOcrTarget(
        rowIndex = 2,
        rowBounds = ScreenRect(0, 620, 720, 760),
        bodyBounds = ScreenRect(400, 650, 620, 710),
        bubbleBounds = ScreenRect(390, 635, 650, 730),
        avatarBounds = ScreenRect(655, 640, 705, 690)
    )

    @Test
    fun structuralAndOcrObservationsShareLogicalIdentity() {
        val target = incomingTarget.copy(
            timeHint = "21:03",
            structureSignature = "root=message_root;nodes=0:message_root,0.1:leftcontainer",
            neighborSignature = "prev|current|next",
            identityDirectionHint = ChatMessageDirection.INCOMING
        )
        val structural = ChatMessageCandidate(
            rowIndex = target.rowIndex,
            rowBounds = target.rowBounds,
            bubbleBounds = target.bubbleBounds,
            listBounds = listBounds,
            text = "旧识别",
            typeHint = com.freedom.features.aireply.domain.message.ChatMessageType.TEXT,
            explicitDirectionHint = ChatMessageDirection.INCOMING,
            explicitDirectionEvidence = DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
            timeHint = target.timeHint,
            avatarBounds = target.avatarBounds,
            neighborSignature = target.neighborSignature,
            structureSignature = target.structureSignature,
            identityDirectionHint = target.identityDirectionHint,
            identityBubbleBounds = target.bubbleBounds,
            identityAvatarBounds = target.avatarBounds
        )
        val structuralMessage = ChatMessageParser().parse(listOf(structural)).single()
        val ocrMessage = MomoChatOcrCandidateMapper.parse(
            listOf(target), mapOf(target.rowIndex to "新识别"), listBounds, ChatMessageParser(), 10
        ).single()

        assertEquals(structuralMessage.logicalMessageId, ocrMessage.logicalMessageId)
        assertEquals("旧识别", structuralMessage.content)
        assertEquals("新识别", ocrMessage.content)
    }

    @Test
    fun longIncomingBubbleUsesExistingAvatarGeometry() {
        val messages = MomoChatOcrCandidateMapper.parse(
            listOf(incomingTarget),
            mapOf(1 to "嗨，晚上好呀，还没休息😊"),
            listBounds,
            ChatMessageParser(),
            limit = 10
        )

        assertEquals(1, messages.size)
        assertEquals(ChatMessageDirection.INCOMING, messages.single().direction)
    }

    @Test
    fun outgoingBubbleUsesRightAvatarWithoutChangingDirectionRules() {
        val messages = MomoChatOcrCandidateMapper.parse(
            listOf(outgoingTarget),
            mapOf(2 to "hi"),
            listBounds,
            ChatMessageParser(),
            limit = 10
        )

        assertEquals(1, messages.size)
        assertEquals(ChatMessageDirection.OUTGOING, messages.single().direction)
    }


    @Test
    fun validatedLayoutDirectionIsPreservedThroughOcrFallback() {
        val structuralIncoming = incomingTarget.copy(
            // The geometry is deliberately placed on the right: validated layout evidence wins.
            bubbleBounds = ScreenRect(390, 434, 690, 553),
            explicitDirectionHint = ChatMessageDirection.INCOMING,
            explicitDirectionEvidence = DirectionEvidence.LAYOUT_ID_AND_HIERARCHY
        )
        val messages = MomoChatOcrCandidateMapper.parse(
            listOf(structuralIncoming),
            mapOf(1 to "来自无障碍树旁路识别的消息"),
            listBounds,
            ChatMessageParser(),
            limit = 10
        )

        assertEquals(ChatMessageDirection.INCOMING, messages.single().direction)
        assertEquals(
            DirectionEvidence.LAYOUT_ID_AND_HIERARCHY,
            messages.single().directionEvidence
        )
    }

    @Test
    fun uncertainEmojiMarkerIsPreservedButNotEligibleForAi() {
        val text = "嗨打个招呼${MomoOcrVisualSymbolGuard.UNKNOWN_VISUAL_SYMBOL}你这么晚也没睡"
        val messages = MomoChatOcrCandidateMapper.parse(
            listOf(incomingTarget),
            mapOf(1 to text),
            listBounds,
            ChatMessageParser(),
            limit = 10
        )

        assertAmbiguousMessagePreservedButNotAiEligible(text, messages)
    }

    @Test
    fun singleEngineOcrTextIsEligibleForAiInputAfterStructuralDirectionValidation() {
        val messages = MomoChatOcrCandidateMapper.parse(
            listOf(incomingTarget),
            mapOf(1 to "睡不着呀"),
            listBounds,
            ChatMessageParser(),
            limit = 10
        )

        assertEquals(1, messages.size)
        assertEquals(MessageContentQuality.VERIFIED, messages.single().contentQuality)
        assertTrue(messages.single().isAiInputEligible)
        val batch = ChatMessageBatch(
            status = MessageReadStatus.SUCCESS,
            windowSessionKey = "window",
            messages = messages,
            scannedRowCount = 1,
            candidateRowCount = 1,
            truncated = false,
            capturedAtMillis = 1L
        )
        assertEquals(1, batch.aiInputMessages.size)
        assertEquals("睡不着呀", batch.latestIncomingTextMessage?.content)
        assertEquals("睡不着呀", batch.latestIncomingMessage?.content)
    }

    @Test
    fun processorQualityDoesNotBlockStructurallyAdmittedOcrText() {
        val messages = MomoChatOcrCandidateMapper.parse(
            listOf(incomingTarget),
            mapOf(1 to "睡不着呀"),
            listBounds,
            ChatMessageParser(),
            limit = 10
        )

        assertEquals(MessageContentQuality.VERIFIED, messages.single().contentQuality)
        assertTrue(messages.single().isAiInputEligible)
    }

    @Test
    fun symbolOnlyOcrResultIsNotEligibleForAi() {
        val messages = MomoChatOcrCandidateMapper.parse(
            listOf(incomingTarget),
            mapOf(1 to ")("),
            listBounds,
            ChatMessageParser(),
            limit = 10
        )

        assertEquals(1, messages.size)
        assertEquals(MessageContentQuality.AMBIGUOUS, messages.single().contentQuality)
        assertFalse(messages.single().isAiInputEligible)
    }

    @Test
    fun l08aVisualRowKeepsItsSlotWithoutContaminatingNormalText() {
        val visual = MomoOcrVisualSymbolGuard.reconcileWithTokens(
            listOf(OcrVisualLine("安", OcrVisualRect(15, 20, 55, 68), emptyList())),
            listOf(OcrVisualRect(8, 14, 64, 72))
        )
        val messages = MomoChatOcrCandidateMapper.parse(
            listOf(incomingTarget, outgoingTarget),
            mapOf(1 to "今天有空吗", 2 to visual.text), listBounds, ChatMessageParser(), 10,
            tokensByRowIndex = mapOf(2 to visual.tokens)
        )
        assertEquals(2, messages.size)
        assertEquals("今天有空吗", messages.single { it.observationRowIndex == 1 }.content)
        val isolated = messages.single { it.observationRowIndex == 2 }
        assertEquals(com.freedom.features.aireply.domain.message.ChatMessageType.UNKNOWN, isolated.type)
        assertEquals(null, isolated.content)
        assertFalse(isolated.isAiInputEligible)
        assertEquals(1, messages.count { it.isAiInputEligible })
    }

    @Test
    fun l08aEmojiAndMixedTextUseExistingTokenEvidence() {
        val emoji = MomoOcrVisualSymbolGuard.reconcileWithTokens(
            listOf(OcrVisualLine("😊", OcrVisualRect(0, 0, 32, 32), emptyList())), emptyList()
        )
        val mixed = MomoOcrVisualSymbolGuard.reconcileWithTokens(
            listOf(OcrVisualLine("你好😊", OcrVisualRect(0, 0, 128, 40), emptyList())), emptyList()
        )
        val messages = MomoChatOcrCandidateMapper.parse(
            listOf(incomingTarget, outgoingTarget), mapOf(1 to emoji.text, 2 to mixed.text),
            listBounds, ChatMessageParser(), 10, mapOf(1 to emoji.tokens, 2 to mixed.tokens)
        )
        val isolated = messages.single { it.observationRowIndex == 1 }
        assertEquals(com.freedom.features.aireply.domain.message.ChatMessageType.EMOJI, isolated.type)
        assertEquals(null, isolated.content)
        assertFalse(isolated.isAiInputEligible)
        val text = messages.single { it.observationRowIndex == 2 }
        assertEquals(com.freedom.features.aireply.domain.message.ChatMessageType.TEXT, text.type)
        assertEquals(mixed.text, text.content)
        assertEquals("你好", MomoOcrTextProjector.extract(mixed.text, mixed.tokens)?.text)
    }

    @Test
    fun emptyOcrAndUiLabelsDoNotCreateMessages() {
        val messages = MomoChatOcrCandidateMapper.parse(
            listOf(incomingTarget, outgoingTarget),
            mapOf(1 to "", 2 to "关注"),
            listBounds,
            ChatMessageParser(),
            limit = 10
        )

        assertTrue(messages.isEmpty())
    }

    @Test
    fun temporaryOcrDebugPayloadIsExcludedFromBatchSummaryAndString() {
        val secret = "PRIVATE_OCR_DEBUG_SENTINEL"
        val batch = ChatMessageBatch(
            status = MessageReadStatus.SUCCESS,
            windowSessionKey = "com.immomo.momo|ChatActivity|1",
            messages = emptyList(),
            scannedRowCount = 1,
            candidateRowCount = 1,
            truncated = false,
            capturedAtMillis = 1L,
            ocrDebugTextByRowIndex = mapOf(1 to secret),
            ocrDebugChineseTextByRowIndex = mapOf(1 to secret),
            ocrDebugLatinTextByRowIndex = mapOf(1 to secret),
            ocrSampleTextByRowIndex = mapOf(1 to secret),
            ocrConfidenceByRowIndex = mapOf(1 to 0.98f),
            ocrLineCountByRowIndex = mapOf(1 to 1)
        )

        assertFalse(batch.summary().contains(secret))
        assertFalse(batch.toString().contains(secret))
    }

    @Test
    fun ocrTargetsAndResultStringNeverExposeRecognizedBody() {
        val result = MomoChatOcrResult(
            textByRowIndex = mapOf(1 to "PRIVATE_OCR_BODY_SENTINEL"),
            attemptedTargetCount = 1,
            failedTargetCount = 0
        )

        assertFalse(incomingTarget.toString().contains("PRIVATE_OCR_BODY_SENTINEL"))
        assertFalse(result.toString().contains("PRIVATE_OCR_BODY_SENTINEL"))
        assertTrue(result.toString().contains("REDACTED"))
    }

    @Test
    fun standaloneEmojiAndUncertainLineCannotEnterAiInputBatch() {
        val texts = listOf("😊", "${MomoOcrVisualSymbolGuard.UNCERTAIN_SYMBOL_ONLY} 在吗a")
        texts.forEach { text ->
            val messages = MomoChatOcrCandidateMapper.parse(
                listOf(incomingTarget), mapOf(1 to text),
                listBounds, ChatMessageParser(), limit = 10
            )
            assertAmbiguousMessagePreservedButNotAiEligible(text, messages)
            val batch = ChatMessageBatch(
                status = MessageReadStatus.SUCCESS,
                windowSessionKey = "window",
                messages = messages,
                scannedRowCount = 1,
                candidateRowCount = 1,
                truncated = false,
                capturedAtMillis = 1L
            )
            assertTrue(batch.aiInputMessages.isEmpty())
        }
    }
}

/** P4 contract tests from raw OCR line evidence to parsed message plus P2 projection. */
class MomoOcrP4PipelineRegressionTest {
    private val listBounds = ScreenRect(0, 0, 720, 900)

    private fun target(row: Int = 3) = ChatMessageOcrTarget(
        rowIndex = row,
        rowBounds = ScreenRect(0, 200, 720, 335),
        bodyBounds = ScreenRect(140, 215, 450, 300),
        bubbleBounds = ScreenRect(125, 202, 470, 318),
        avatarBounds = ScreenRect(12, 205, 85, 280)
    )

    private fun line(text: String, top: Int = 0, symbols: List<OcrVisualSymbol> = emptyList()) =
        OcrVisualLine(text, OcrVisualRect(0, top, 200, top + 28), symbols)

    private fun map(text: String, target: ChatMessageOcrTarget = target()) =
        MomoChatOcrCandidateMapper.parse(
            listOf(target), mapOf(target.rowIndex to text), listBounds, ChatMessageParser(), 10
        ).single()





    @Test fun sendProofReuseRequiresExactIncomingCropWindowAndStructure() {
        val incoming = target().copy(
            explicitDirectionHint = ChatMessageDirection.INCOMING,
            identityDirectionHint = ChatMessageDirection.INCOMING,
            structureSignature = "verified-row"
        )
        val batch = ChatMessageBatch(MessageReadStatus.SUCCESS, "momo|1|13|conversation=42",
            emptyList(), 1, 1, false, 1L)
        val png = byteArrayOf(1, 2, 3)
        val key = MomoChatMessageOcrProcessor.incomingCropReuseKey(batch, incoming, png)
        assertNotNull(key)
        assertEquals(key, MomoChatMessageOcrProcessor.incomingCropReuseKey(batch, incoming, png.copyOf()))
        assertNotEquals(key, MomoChatMessageOcrProcessor.incomingCropReuseKey(batch, incoming, byteArrayOf(1, 2, 4)))
        assertNotEquals(key, MomoChatMessageOcrProcessor.incomingCropReuseKey(
            batch.copy(windowSessionKey = "momo|1|14|conversation=42"), incoming, png))
        assertNotEquals(key, MomoChatMessageOcrProcessor.incomingCropReuseKey(batch,
            incoming.copy(structureSignature = "different-row"), png))
        assertNull(MomoChatMessageOcrProcessor.incomingCropReuseKey(batch,
            incoming.copy(explicitDirectionHint = ChatMessageDirection.OUTGOING,
                identityDirectionHint = ChatMessageDirection.OUTGOING), png))
        assertNull(MomoChatMessageOcrProcessor.incomingCropReuseKey(batch,
            incoming.copy(identityDirectionHint = null), png))
        assertNull(MomoChatMessageOcrProcessor.incomingCropReuseKey(batch.copy(truncated = true), incoming, png))
        assertNull(MomoChatMessageOcrProcessor.incomingCropReuseKey(
            batch.copy(windowSessionKey = "momo|1|13|conversation=unknown"), incoming, png))
    }

    @Test fun incomingCropReuseAcrossVisibleRowsKeepsCurrentMessageIdentity() {
        val original = target(4).copy(
            explicitDirectionHint = ChatMessageDirection.INCOMING,
            identityDirectionHint = ChatMessageDirection.INCOMING,
            structureSignature = "verified-row",
            timeHint = "same-time"
        )
        val moved = original.copy(
            rowIndex = 3,
            rowBounds = ScreenRect(0, 40, 720, 175),
            bodyBounds = ScreenRect(140, 55, 450, 140),
            bubbleBounds = ScreenRect(125, 42, 470, 158),
            avatarBounds = ScreenRect(12, 45, 85, 120)
        )
        val another = original.copy(rowIndex = 5)
        val batch = ChatMessageBatch(MessageReadStatus.SUCCESS, "momo|1|13|conversation=42",
            emptyList(), 1, 1, false, 1L)
        val png = byteArrayOf(1, 2, 3)
        val key = MomoChatMessageOcrProcessor.incomingCropReuseKey(batch, original, png)
        assertNotNull(key)
        assertEquals(key, MomoChatMessageOcrProcessor.incomingCropReuseKey(batch, moved, png))
        assertEquals(key, MomoChatMessageOcrProcessor.incomingCropReuseKey(batch, another, png))
        assertNotEquals(key, MomoChatMessageOcrProcessor.incomingCropReuseKey(batch,
            moved.copy(timeHint = "changed-time"), png))
        assertNull(MomoChatMessageOcrProcessor.incomingCropReuseKey(
            batch.copy(coordinateSpaceReliable = false), moved, png))

        // One recognition value can populate two current rows, never an old message object.
        val messages = MomoChatOcrCandidateMapper.parse(
            listOf(moved, another), mapOf(moved.rowIndex to "你好", another.rowIndex to "你好"),
            listBounds, ChatMessageParser(), 10
        )
        assertEquals(2, messages.size)
        assertEquals(listOf(3, 5), messages.map { it.observationRowIndex })
        assertEquals(listOf(moved.rowBounds, another.rowBounds), messages.map { it.bounds })
        assertNotEquals(messages[0].stableLogicalMessageId, messages[1].stableLogicalMessageId)
    }



    @Test fun incomingIsolatedTextReusePreservesAmbiguousQualityAndFullEvidence() {
        val rawLine = OcrVisualLine("哈哈，我也是，牛马生活", OcrVisualRect(0, 0, 392, 59), emptyList())
        val region = OcrVisualRect(355, 14, 391, 48)
        val rendered = MomoOcrVisualSymbolGuard.reconcileWithTokens(listOf(rawLine), listOf(region))
        val bounds = OcrTextProjection.isolatedCropBounds(
            OcrContentRect(0, 0, 392, 59), OcrContentRect(355, 14, 391, 48), 392, 59
        )!!
        val proof = OcrIsolatedTextEvidence(bounds, OcrContentRect(1, 16, 350, 47), rawLine.text, 0.95f)
        val tokens = rendered.tokens.map {
            if (it.kind == OcrContentKind.TEXT) it.copy(isolatedTextEvidence = proof) else it
        }
        val projection = MomoOcrTextProjector.extract(rendered.text, tokens)!!
        val incoming = target().copy(
            explicitDirectionHint = ChatMessageDirection.INCOMING,
            identityDirectionHint = ChatMessageDirection.INCOMING,
            structureSignature = "verified-row"
        )
        val batch = ChatMessageBatch(
            MessageReadStatus.SUCCESS, "momo|1|13|conversation=42", emptyList(), 1, 1, false, 1L,
            windowSnapshotSignature = "structure-one"
        )
        val png = byteArrayOf(1, 2, 3)
        val key = MomoChatMessageOcrProcessor.incomingCropReuseKey(batch, incoming, png)!!
        val moved = incoming.copy(rowIndex = 2)
        assertEquals(key, MomoChatMessageOcrProcessor.incomingCropReuseKey(batch, moved, png))
        assertTrue(MomoChatMessageOcrProcessor.canCacheCropRecognition(
            key, rendered.text, 1, tokens, projection))
        val message = map(rendered.text, moved)
        assertEquals(MessageContentQuality.AMBIGUOUS, message.contentQuality)
        assertEquals(rendered.text, message.content)
        assertFalse(message.isAiInputEligible)
        assertEquals(OcrTextProjectionStatus.PARTIAL, projection.status)
        assertEquals(rawLine.text, projection.text)

        assertFalse(MomoChatMessageOcrProcessor.canCacheCropRecognition(
            key, rendered.text, 1, rendered.tokens, projection))
        assertFalse(MomoChatMessageOcrProcessor.canCacheCropRecognition(
            key, rendered.text, 1, tokens, null))
        assertFalse(MomoChatMessageOcrProcessor.canCacheCropRecognition(
            key, rendered.text, 1, tokens, projection.copy(text = "different")))
        assertFalse(MomoChatMessageOcrProcessor.canCacheCropRecognition(
            key, rendered.text, 1, tokens.map {
                if (it.kind == OcrContentKind.TEXT) it.copy(isolatedTextEvidence = proof.copy(confidence = 0.2f))
                else it
            }, projection))
        assertFalse(MomoChatMessageOcrProcessor.canCacheCropRecognition(
            key, rendered.text, 1, tokens.map {
                if (it.kind == OcrContentKind.TEXT) it.copy(isolatedTextEvidence = proof.copy(
                    recognizedBounds = OcrContentRect(355, 16, 390, 47)))
                else it
            }, projection))
        assertFalse(MomoChatMessageOcrProcessor.canCacheCropRecognition(
            key, rendered.text, 2, tokens, projection))
        assertFalse(MomoChatMessageOcrProcessor.canCacheCropRecognition(
            key, "😊", 1, emptyList(), null))

        val outgoing = incoming.copy(
            explicitDirectionHint = ChatMessageDirection.OUTGOING,
            identityDirectionHint = ChatMessageDirection.OUTGOING
        )
        val outgoingKey = MomoChatMessageOcrProcessor.outgoingBaselineCropReuseKey(batch, outgoing, png)!!
        assertFalse(MomoChatMessageOcrProcessor.canCacheCropRecognition(
            outgoingKey, rendered.text, 1, tokens, projection))
        // Preserve the original pure-text admission on both directions.
        assertTrue(MomoChatMessageOcrProcessor.canCacheCropRecognition(
            key, "你好", 1, emptyList(), null))
        assertTrue(MomoChatMessageOcrProcessor.canCacheCropRecognition(
            outgoingKey, "你好", 1, emptyList(), null))
    }

    @Test fun ocrRenderedEmojiAtVisualEdgeStillRequiresIndependentTextForReuse() {
        val rawLine = OcrVisualLine("怎么说😌", OcrVisualRect(0, 0, 145, 59), emptyList())
        val region = OcrVisualRect(108, 15, 142, 47)
        val rendered = MomoOcrVisualSymbolGuard.reconcileWithTokens(listOf(rawLine), listOf(region))
        assertEquals(listOf(OcrContentKind.PLACEHOLDER, OcrContentKind.TEXT, OcrContentKind.EMOJI),
            rendered.tokens.map { it.kind })
        val text = OcrTextProjection.isolatedTextCandidate(rendered.tokens)!!
        assertEquals("怎么说", text.text.trim())
        assertNull(MomoOcrTextProjector.extract(rendered.text, rendered.tokens))
        val bounds = OcrTextProjection.isolatedCropBounds(
            text.lineBounds!!, OcrContentRect(108, 15, 142, 47), 145, 59
        )!!
        val proof = OcrIsolatedTextEvidence(bounds, OcrContentRect(1, 16, 94, 46), "怎么说", 0.95f)
        val tokens = rendered.tokens.map { if (it === text) it.copy(isolatedTextEvidence = proof) else it }
        val projection = MomoOcrTextProjector.extract(rendered.text, tokens)!!
        assertEquals("怎么说", projection.text)
        assertEquals(OcrTextProjectionStatus.PARTIAL, projection.status)
        assertEquals(MessageContentQuality.AMBIGUOUS, map(rendered.text).contentQuality)
        val incoming = target().copy(explicitDirectionHint = ChatMessageDirection.INCOMING,
            identityDirectionHint = ChatMessageDirection.INCOMING, structureSignature = "verified-row")
        val batch = ChatMessageBatch(MessageReadStatus.SUCCESS, "momo|1|13|conversation=42",
            emptyList(), 1, 1, false, 1L)
        val key = MomoChatMessageOcrProcessor.incomingCropReuseKey(batch, incoming, byteArrayOf(1, 2, 3))!!
        assertTrue(MomoChatMessageOcrProcessor.canCacheCropRecognition(
            key, rendered.text, 1, tokens, projection))
        assertFalse(MomoChatMessageOcrProcessor.canCacheCropRecognition(
            key, rendered.text, 1, rendered.tokens, projection))
        val middle = MomoOcrVisualSymbolGuard.reconcileWithTokens(
            listOf(rawLine), listOf(OcrVisualRect(55, 15, 89, 47)))
        assertNull(OcrTextProjection.isolatedTextCandidate(middle.tokens))
        val split = MomoOcrVisualSymbolGuard.reconcileWithTokens(
            listOf(rawLine.copy(text = "怎么😌说")), listOf(region))
        assertNull(OcrTextProjection.isolatedTextCandidate(split.tokens))
    }

    @Test fun groupedLeadingRegionsFromDeviceSampleRequireIndependentTextAndReuseProof() {
        val rawLine = OcrVisualLine("我请你", OcrVisualRect(0, 0, 176, 59), emptyList())
        val regions = listOf(OcrVisualRect(3, 14, 37, 49), OcrVisualRect(43, 14, 77, 49))
        val rendered = MomoOcrVisualSymbolGuard.reconcileWithTokens(listOf(rawLine), regions)
        assertEquals("${OcrUncertaintyMarkers.UNCERTAIN_SYMBOL_ONLY} 我请你", rendered.text)
        val marker = rendered.tokens.single { it.kind == OcrContentKind.PLACEHOLDER }
        assertEquals(OcrContentRect(3, 14, 77, 49), marker.symbolBounds)
        assertEquals(regions.map { OcrContentRect(it.left, it.top, it.right, it.bottom) }, marker.visualRegions)
        val text = OcrTextProjection.isolatedTextCandidate(rendered.tokens)!!
        assertNull(MomoOcrTextProjector.extract(rendered.text, rendered.tokens))
        val bounds = OcrTextProjection.isolatedCropBounds(text.lineBounds!!, marker.symbolBounds!!, 176, 59)!!
        assertEquals(OcrContentRect(79, 0, 176, 59), bounds)
        val proof = OcrIsolatedTextEvidence(bounds, OcrContentRect(81, 16, 173, 47), "我请你", 0.95f)
        val tokens = rendered.tokens.map { if (it === text) it.copy(isolatedTextEvidence = proof) else it }
        val projection = MomoOcrTextProjector.extract(rendered.text, tokens)!!
        assertEquals("我请你", projection.text)
        assertEquals(OcrTextProjectionStatus.PARTIAL, projection.status)
        assertEquals(MessageContentQuality.AMBIGUOUS, map(rendered.text).contentQuality)
        val incoming = target().copy(explicitDirectionHint = ChatMessageDirection.INCOMING,
            identityDirectionHint = ChatMessageDirection.INCOMING, structureSignature = "verified-row")
        val batch = ChatMessageBatch(MessageReadStatus.SUCCESS, "momo|1|13|conversation=42",
            emptyList(), 1, 1, false, 1L)
        val key = MomoChatMessageOcrProcessor.incomingCropReuseKey(batch, incoming, byteArrayOf(1, 2, 3))!!
        assertTrue(MomoChatMessageOcrProcessor.canCacheCropRecognition(key, rendered.text, 1, tokens, projection))
        assertFalse(MomoChatMessageOcrProcessor.canCacheCropRecognition(key, rendered.text, 1, rendered.tokens, projection))
        val outgoing = incoming.copy(explicitDirectionHint = ChatMessageDirection.OUTGOING,
            identityDirectionHint = ChatMessageDirection.OUTGOING)
        // Outgoing proof keys require a verified window structure signature. Test
        // both missing evidence rejection and the ambiguous-content cache gate.
        val png = byteArrayOf(1, 2, 3)
        assertNull(MomoChatMessageOcrProcessor.outgoingBaselineCropReuseKey(batch, outgoing, png))
        val signedBatch = batch.copy(windowSnapshotSignature = "structure-one")
        val outgoingKey = requireNotNull(
            MomoChatMessageOcrProcessor.outgoingBaselineCropReuseKey(signedBatch, outgoing, png))
        assertFalse(MomoChatMessageOcrProcessor.canCacheCropRecognition(outgoingKey, rendered.text, 1, tokens, projection))
        val unicode = MomoOcrVisualSymbolGuard.reconcileWithTokens(
            listOf(rawLine.copy(text = "🤔🤔我请你")), regions)
        val unicodeText = OcrTextProjection.isolatedTextCandidate(unicode.tokens)!!
        assertEquals("我请你", unicodeText.text)
        assertEquals("我请你", MomoOcrTextProjector.extract(unicode.text, unicode.tokens.map {
            if (it === unicodeText) it.copy(isolatedTextEvidence = proof) else it
        })!!.text)
    }

    @Test fun groupedRegionsRejectNonContiguousMiddleBothEdgesAndSeparateLineEvidence() {
        val rawLine = OcrVisualLine("我请你", OcrVisualRect(0, 0, 176, 59), emptyList())
        val leading = OcrVisualRect(3, 14, 37, 49)
        val second = OcrVisualRect(43, 14, 77, 49)
        val trailing = listOf(OcrVisualRect(99, 14, 133, 49), OcrVisualRect(139, 14, 173, 49))
        val accepted = MomoOcrVisualSymbolGuard.reconcileWithTokens(listOf(rawLine), trailing)
        assertEquals(OcrContentRect(99, 14, 173, 49), accepted.tokens.first().symbolBounds)
        assertNotNull(OcrTextProjection.isolatedTextCandidate(accepted.tokens))
        val rejected = listOf(
            listOf(leading, OcrVisualRect(90, 14, 124, 49)),
            listOf(leading, trailing.last()),
            listOf(OcrVisualRect(45, 14, 79, 49), OcrVisualRect(85, 14, 119, 49)),
            listOf(leading, OcrVisualRect(43, 44, 77, 58)),
            listOf(leading, second, OcrVisualRect(139, 14, 173, 49))
        )
        rejected.forEach { regions ->
            val rendered = MomoOcrVisualSymbolGuard.reconcileWithTokens(listOf(rawLine), regions)
            assertNull(OcrTextProjection.isolatedTextCandidate(rendered.tokens))
            assertNull(MomoOcrTextProjector.extract(rendered.text, rendered.tokens))
        }
        val split = MomoOcrVisualSymbolGuard.reconcileWithTokens(
            listOf(rawLine.copy(text = "我🤔请你")), listOf(leading, second))
        assertNull(OcrTextProjection.isolatedTextCandidate(split.tokens))
        val multiLine = MomoOcrVisualSymbolGuard.reconcileWithTokens(
            listOf(rawLine, line("你好", 60)), listOf(leading, second))
        assertTrue(multiLine.tokens.all { it.visualRegions.isEmpty() })
    }

    @Test fun pureTextKeepsOriginalContentTypeDirectionAndCompleteProjection() {
        val result = MomoOcrVisualSymbolGuard.reconcileWithTokens(
            listOf(line("今晚有空吗")), emptyList()
        )
        val projection = MomoOcrTextProjector.extract(result.text, result.tokens)!!
        val message = map(result.text)
        assertEquals("今晚有空吗", result.text)
        assertEquals(OcrContentKind.TEXT, result.tokens.single().kind)
        assertEquals(OcrTextProjectionStatus.COMPLETE, projection.status)
        assertEquals(result.text, projection.text)
        assertEquals(ChatMessageDirection.INCOMING, message.direction)
        assertEquals(MessageContentQuality.VERIFIED, message.contentQuality)
        assertTrue(message.isAiInputEligible)
    }

    @Test fun unicodeEmojiIsIndependentTokenAndProjectionDoesNotRewriteMessageIdentity() {
        val result = MomoOcrVisualSymbolGuard.reconcileWithTokens(
            listOf(line("你好😊还没睡吗")), emptyList()
        )
        val projection = MomoOcrTextProjector.extract(result.text, result.tokens)!!
        val message = map(result.text)
        val originalRevision = message.effectiveContentRevision
        val originalId = message.stableLogicalMessageId
        val batch = ChatMessageBatch(
            MessageReadStatus.SUCCESS, "session", listOf(message), 1, 1, false, 1L,
            ocrTokensByRowIndex = mapOf(3 to result.tokens),
            ocrTextProjectionsByRowIndex = mapOf(3 to projection)
        )
        assertEquals(listOf(OcrContentKind.TEXT, OcrContentKind.EMOJI, OcrContentKind.TEXT),
            result.tokens.map { it.kind })
        assertEquals("你好还没睡吗", projection.text)
        assertEquals(OcrTextProjectionStatus.PARTIAL, projection.status)
        assertEquals("你好😊还没睡吗", message.content)
        assertEquals(originalId, batch.messages.single().stableLogicalMessageId)
        assertEquals(originalRevision, batch.messages.single().effectiveContentRevision)
        assertFalse(message.toString().contains("你好😊"))
    }

    @Test fun unknownVisualLineIsExcludedWhileIndependentLinesStayOrdered() {
        val region = OcrVisualRect(20, 52, 45, 72)
        val result = MomoOcrVisualSymbolGuard.reconcileWithTokens(
            listOf(line("今晚有空吗"), line("在吗a", 48), line("明天也可以", 100)),
            listOf(region)
        )
        val projection = MomoOcrTextProjector.extract(result.text, result.tokens)!!
        val message = map(result.text)
        assertEquals("今晚有空吗\n明天也可以", projection.text)
        assertEquals(listOf(0, 2), projection.includedLineIndices)
        assertEquals(listOf(1), projection.excludedLineIndices)
        assertEquals(OcrTextProjectionStatus.PARTIAL, projection.status)
        assertTrue(result.tokens.any { it.kind == OcrContentKind.PLACEHOLDER })
        assertEquals(MessageContentQuality.AMBIGUOUS, message.contentQuality)
        assertFalse(message.isAiInputEligible)
        assertEquals(result.text, message.content)
    }

    @Test fun unknownVisualInsideOneLineNeverPromotesItsNeighborText() {
        val region = OcrVisualRect(20, 4, 45, 23)
        val result = MomoOcrVisualSymbolGuard.reconcileWithTokens(
            listOf(line("你还没睡吗a")), listOf(region)
        )
        assertTrue(result.text.contains(MomoOcrVisualSymbolGuard.UNCERTAIN_SYMBOL_ONLY))
        assertNull(MomoOcrTextProjector.extract(result.text, result.tokens))
        assertFalse(map(result.text).isAiInputEligible)
    }

    @Test fun pureEmojiAndNoisySymbolsCannotCreateModelTextProjection() {
        listOf("😊", "1️⃣", "👩‍💻", ")(", "?!").forEach { raw ->
            val result = MomoOcrVisualSymbolGuard.reconcileWithTokens(
                listOf(line(raw)), emptyList()
            )
            assertNull(raw, MomoOcrTextProjector.extract(result.text, result.tokens))
            assertFalse(raw, map(result.text).isAiInputEligible)
        }
        val visualOnly = MomoOcrVisualSymbolGuard.reconcileWithTokens(
            emptyList(), listOf(OcrVisualRect(4, 5, 35, 34))
        )
        assertNull(MomoOcrTextProjector.extract(visualOnly.text, visualOnly.tokens))
        assertFalse(map(visualOnly.text).isAiInputEligible)
    }

    @Test fun lowConfidencePunctuationCannotBecomeVerifiedNearbyText() {
        val glyph = OcrVisualSymbol("？", OcrVisualRect(25, 2, 36, 24), 0.2f)
        val result = MomoOcrVisualSymbolGuard.reconcileWithTokens(
            listOf(line("你好？", symbols = listOf(glyph))), emptyList()
        )
        assertTrue(result.text.contains(MomoOcrVisualSymbolGuard.UNCERTAIN_TEXT_SYMBOL))
        assertTrue(result.tokens.any { it.source == OcrTokenSource.OCR_SYMBOL })
        assertNull(MomoOcrTextProjector.extract(result.text, result.tokens))
        assertEquals(MessageContentQuality.AMBIGUOUS, map(result.text).contentQuality)
    }



    @Test fun fullOcrPayloadAndTokenDataAreNotPrintedByBatchDiagnostics() {
        val secret = "P4_SECRET_RAW_OCR_SENTINEL"
        val result = MomoOcrVisualSymbolGuard.reconcileWithTokens(
            listOf(line(secret)), emptyList()
        )
        val projection = MomoOcrTextProjector.extract(result.text, result.tokens)!!
        val message = map(result.text)
        val batch = ChatMessageBatch(
            MessageReadStatus.SUCCESS, "window", listOf(message), 1, 1, false, 1L,
            ocrTokensByRowIndex = mapOf(3 to result.tokens),
            ocrTextProjectionsByRowIndex = mapOf(3 to projection)
        )
        assertFalse(batch.toString().contains(secret))
        assertFalse(batch.summary().contains(secret))
        assertFalse(result.tokens.single().toString().contains(secret))
        assertFalse(projection.toString().contains(secret))
    }
}

class MomoOcrSampleMetricsTest {
    @Test fun reportsRecognitionYieldAndMeanConfidenceSeparatelyFromAccuracy() {
        val metrics = MomoOcrSampleMetrics.calculate(
            attemptedTargetCount = 4,
            textByRowIndex = mapOf(1 to "你好", 2 to "", 3 to "早上好"),
            failedTargetCount = 2,
            confidenceByRowIndex = mapOf(1 to 0.9f, 2 to 0.7f, 3 to Float.NaN, 4 to 1.2f)
        )
        assertEquals(2, metrics.recognizedTargetCount)
        assertEquals(2, metrics.failedTargetCount)
        assertEquals(50.0, metrics.recognitionYieldPercent!!, 0.0001)
        assertEquals(2, metrics.confidenceSampleCount)
        assertEquals(0.8, metrics.meanConfidence!!, 0.0001)
    }

    @Test fun zeroTargetsHasNoYieldOrConfidenceEstimate() {
        val metrics = MomoOcrSampleMetrics.calculate(0, emptyMap(), 0, emptyMap())
        assertNull(metrics.recognitionYieldPercent)
        assertNull(metrics.meanConfidence)
        assertEquals(0, metrics.confidenceSampleCount)
    }
}

class MomoOcrTextProjectorTest {
    private fun line(text: String, top: Int = 0): OcrVisualLine =
        OcrVisualLine(text, OcrVisualRect(0, top, 150, top + 24), emptyList())

    private fun project(lines: List<OcrVisualLine>, regions: List<OcrVisualRect> = emptyList()) =
        MomoOcrVisualSymbolGuard.reconcileWithTokens(lines, regions).let { result ->
            MomoOcrTextProjector.extract(result.text, result.tokens)
        }

    @Test
    fun independentOrdinaryTextLinesAreCompleteAndKeepLineBreaks() {
        val result = project(listOf(line("晚上好"), line("明天见", 80)))!!
        assertEquals("晚上好\n明天见", result.text)
        assertEquals(OcrTextProjectionStatus.COMPLETE, result.status)
        assertEquals(listOf(0, 1), result.includedLineIndices)
        assertTrue(result.excludedLineIndices.isEmpty())
    }

    @Test
    fun recognizedUnicodeEmojiSeparatesFromSameLineWithoutGuessingCharacterBoxes() {
        val rendered = MomoOcrVisualSymbolGuard.reconcileWithTokens(
            listOf(line("你好😊还没睡吗")), emptyList()
        )
        val projection = MomoOcrTextProjector.extract(rendered.text, rendered.tokens)!!
        assertEquals("你好😊还没睡吗", rendered.text)
        assertEquals("你好还没睡吗", projection.text)
        assertEquals(OcrTextProjectionStatus.PARTIAL, projection.status)
        assertEquals(listOf(0), projection.includedLineIndices)
        assertEquals(MessageContentQuality.VERIFIED, MomoOcrQualityPolicy.classify(rendered.text))
        assertNull(rendered.tokens.first().symbolBounds)
    }







    @Test
    fun independentTrailingTextSurvivesLeadingUnknownVisualLine() {
        val region = OcrVisualRect(20, 4, 45, 23)
        val projection = project(
            listOf(line("e"), line("你好呀", 75)),
            listOf(region)
        )!!
        assertEquals("你好呀", projection.text)
        assertEquals(listOf(1), projection.includedLineIndices)
        assertEquals(listOf(0), projection.excludedLineIndices)
        assertEquals(OcrTextProjectionStatus.PARTIAL, projection.status)
    }

    @Test
    fun pureEmojiOrSymbolOnlyCannotBecomeTextProjection() {
        for (text in listOf("😊", "❤️", "1️⃣", ")(", "?!")) {
            assertNull(MomoOcrTextProjector.extract(
                MomoOcrVisualSymbolGuard.reconcileWithTokens(listOf(line(text)), emptyList()).text,
                MomoOcrVisualSymbolGuard.reconcileWithTokens(listOf(line(text)), emptyList()).tokens
            ))
        }
    }

    @Test
    fun literalMarkerCannotBeWashedIntoUsableText() {
        val rendered = MomoOcrVisualSymbolGuard.reconcileWithTokens(
            listOf(line("正常正文"), line(MomoOcrVisualSymbolGuard.UNKNOWN_VISUAL_SYMBOL, 80)),
            emptyList()
        )
        val projection = MomoOcrTextProjector.extract(rendered.text, rendered.tokens)!!
        assertEquals("正常正文", projection.text)
        assertEquals(listOf(1), projection.excludedLineIndices)
        assertEquals(OcrTextProjectionStatus.PARTIAL, projection.status)
    }



    @Test
    fun unsupportedSymbolGeometryOrSourceCannotBePromoted() {
        val rendered = MomoOcrVisualSymbolGuard.reconcileWithTokens(
            listOf(line("你好")), emptyList()
        )
        val token = rendered.tokens.single()
        assertNull(MomoOcrTextProjector.extract(
            rendered.text, listOf(token.copy(symbolBounds = OcrContentRect(0, 0, 10, 10)))
        ))
        assertNull(MomoOcrTextProjector.extract(
            rendered.text, listOf(token.copy(source = OcrTokenSource.VISUAL_GUARD))
        ))
        assertNull(MomoOcrTextProjector.extract(
            rendered.text, listOf(token.copy(lineBounds = null))
        ))
    }

    @Test
    fun lowConfidencePunctuationAndNeighborTextRemainInadmissibleTogether() {
        val line = OcrVisualLine("你好？", OcrVisualRect(0, 0, 150, 24),
            listOf(OcrVisualSymbol("？", OcrVisualRect(22, 1, 38, 23), 0.2f))
        )
        val rendered = MomoOcrVisualSymbolGuard.reconcileWithTokens(listOf(line), emptyList())
        assertEquals("你好${MomoOcrVisualSymbolGuard.UNCERTAIN_TEXT_SYMBOL}", rendered.text)
        assertNull(MomoOcrTextProjector.extract(rendered.text, rendered.tokens))
    }

    @Test
    fun P2ProjectionRemainsSeparateFromP0MessageAdmissionAndIdentity() {
        val target = ChatMessageOcrTarget(
            rowIndex = 3,
            rowBounds = ScreenRect(0, 100, 720, 185),
            bodyBounds = ScreenRect(140, 114, 450, 166),
            bubbleBounds = ScreenRect(140, 100, 450, 176),
            avatarBounds = ScreenRect(15, 100, 85, 170)
        )
        val line = line("你好😊还没睡")
        val rendered = MomoOcrVisualSymbolGuard.reconcileWithTokens(listOf(line), emptyList())
        val projection = MomoOcrTextProjector.extract(rendered.text, rendered.tokens)!!
        val messages = MomoChatOcrCandidateMapper.parse(
            listOf(target), mapOf(3 to rendered.text),
            ScreenRect(0, 0, 720, 900), ChatMessageParser(), 10
        )
        assertEquals(1, messages.size)
        assertEquals(rendered.text, messages.single().content)
        assertEquals(MessageContentQuality.VERIFIED, messages.single().contentQuality)
        assertEquals("你好还没睡", projection.text)
        val batch = ChatMessageBatch(
            status = MessageReadStatus.SUCCESS,
            windowSessionKey = "current-window",
            messages = messages,
            scannedRowCount = 1,
            candidateRowCount = 1,
            truncated = false,
            capturedAtMillis = 1L,
            ocrTokensByRowIndex = mapOf(3 to rendered.tokens),
            ocrTextProjectionsByRowIndex = mapOf(3 to projection)
        )
        assertEquals(rendered.text, batch.messages.single().content)
        assertEquals(projection, batch.ocrTextProjectionsByRowIndex[3])
        assertTrue(batch.messages.single().isAiInputEligible)
    }

    @Test
    fun P2ProjectionNeverMakesP0AmbiguousMessageAiEligible() {
        val region = OcrVisualRect(20, 42, 46, 61)
        val rendered = MomoOcrVisualSymbolGuard.reconcileWithTokens(
            listOf(line("今晚有空吗"), line("在吗a", 40)), listOf(region)
        )
        val projection = MomoOcrTextProjector.extract(rendered.text, rendered.tokens)!!
        assertEquals("今晚有空吗", projection.text)
        val target = ChatMessageOcrTarget(
            rowIndex = 3,
            rowBounds = ScreenRect(0, 100, 720, 185),
            bodyBounds = ScreenRect(140, 114, 450, 166),
            bubbleBounds = ScreenRect(140, 100, 450, 176),
            avatarBounds = ScreenRect(15, 100, 85, 170)
        )
        val message = MomoChatOcrCandidateMapper.parse(
            listOf(target), mapOf(3 to rendered.text),
            ScreenRect(0, 0, 720, 900), ChatMessageParser(), 10
        ).single()
        assertEquals(MessageContentQuality.AMBIGUOUS, message.contentQuality)
        assertFalse(message.isAiInputEligible)
        assertEquals(rendered.text, message.content)
    }

    @Test
    fun projectedContentIsHiddenInDebugStrings() {
        val secret = "OCR_PROJECTION_PRIVATE_TEXT"
        val projection = project(listOf(line(secret)))!!
        val result = MomoChatOcrResult(
            textByRowIndex = mapOf(3 to secret),
            attemptedTargetCount = 1,
            failedTargetCount = 0,
            textProjectionsByRowIndex = mapOf(3 to projection)
        )
        val batch = ChatMessageBatch(
            status = MessageReadStatus.SUCCESS,
            windowSessionKey = "window",
            messages = emptyList(),
            scannedRowCount = 1,
            candidateRowCount = 0,
            truncated = false,
            capturedAtMillis = 1L,
            ocrTextProjectionsByRowIndex = mapOf(3 to projection)
        )
        assertFalse(projection.toString().contains(secret))
        assertFalse(result.toString().contains(secret))
        assertFalse(batch.toString().contains(secret))
        assertTrue(projection.toString().contains("[REDACTED]"))
    }
}

class MomoOcrTextSelectorTest {
    private fun assertPrimarySelection(expected: String, chinese: String, latin: String) {
        assertEquals(expected, MomoOcrTextSelector.selectPrimary(chinese, latin))
    }

    @Test
    fun chineseResultIsNeverPollutedByUnalignedLatinTokens() {
        assertPrimarySelection(expected = "在吗", chinese = "在吗", latin = "在吗a")
        assertPrimarySelection(expected = "怎么了？", chinese = "怎么了？", latin = "ELT")
    }

    @Test
    fun latinIsUsedOnlyWhenChineseRecognizerReturnsNoText() {
        assertPrimarySelection(expected = "hello 123", chinese = "", latin = "hello 123")
        assertPrimarySelection(expected = "在吗", chinese = "在吗", latin = "")
    }
}

class MomoOcrTokenStructureTest {
    private val bounds = OcrVisualRect(0, 0, 120, 28)

    @Test
    fun plainTextBecomesOneRecognizedTokenWithoutInventedCharacterBounds() {
        val result = MomoOcrVisualSymbolGuard.reconcileWithTokens(
            listOf(OcrVisualLine("你好呀", bounds, emptyList())), emptyList()
        )
        assertEquals("你好呀", result.text)
        assertEquals(listOf(OcrContentKind.TEXT), result.tokens.map { it.kind })
        val token = result.tokens.single()
        assertEquals(OcrTokenStatus.RECOGNIZED, token.status)
        assertEquals(OcrTokenSource.OCR_LINE, token.source)
        assertEquals(OcrContentRect(0, 0, 120, 28), token.lineBounds)
        assertNull(token.symbolBounds)
    }

    @Test
    fun unicodeEmojiInTextBecomesIndependentUnverifiedTokenWithoutChangingP0Text() {
        val line = OcrVisualLine("你😊还没睡", bounds, emptyList())
        val result = MomoOcrVisualSymbolGuard.reconcileWithTokens(listOf(line), emptyList())
        assertEquals("你😊还没睡", result.text)
        assertEquals(listOf("你", "😊", "还没睡"), result.tokens.map { it.text })
        assertEquals(
            listOf(OcrContentKind.TEXT, OcrContentKind.EMOJI, OcrContentKind.TEXT),
            result.tokens.map { it.kind }
        )
        assertEquals(OcrTokenSource.UNICODE_EMOJI, result.tokens[1].source)
        assertEquals(OcrTokenStatus.UNVERIFIED, result.tokens[1].status)
        assertNull(result.tokens[1].symbolBounds)
        assertEquals(MessageContentQuality.VERIFIED, MomoOcrQualityPolicy.classify(result.text))
    }

    @Test
    fun keycapAndJoinedEmojiAreNotSplitIntoStrayTextPieces() {
        val result = MomoOcrVisualSymbolGuard.reconcileWithTokens(
            listOf(OcrVisualLine("1️⃣👩‍💻", bounds, emptyList())), emptyList()
        )
        assertEquals("1️⃣👩‍💻", result.text)
        assertEquals(listOf(OcrContentKind.EMOJI, OcrContentKind.EMOJI), result.tokens.map { it.kind })
        assertEquals("1️⃣", result.tokens[0].text)
        assertEquals("👩‍💻", result.tokens[1].text)
    }

    @Test
    fun lineLevelVisualEvidenceMarksTextAmbiguousAndKeepsTrueRegionBounds() {
        val region = OcrVisualRect(25, 2, 44, 25)
        val line = OcrVisualLine("在吗a", bounds, emptyList())
        val result = MomoOcrVisualSymbolGuard.reconcileWithTokens(listOf(line), listOf(region))
        assertEquals("${MomoOcrVisualSymbolGuard.UNCERTAIN_SYMBOL_ONLY} 在吗a", result.text)
        assertEquals(result.text, MomoOcrVisualSymbolGuard.reconcile(listOf(line), listOf(region)))
        assertEquals(listOf(OcrContentKind.PLACEHOLDER, OcrContentKind.TEXT), result.tokens.map { it.kind })
        assertEquals(OcrTokenSource.VISUAL_GUARD, result.tokens[0].source)
        assertEquals(OcrContentRect(25, 2, 44, 25), result.tokens[0].symbolBounds)
        assertEquals(OcrTokenStatus.AMBIGUOUS, result.tokens[1].status)
        assertNull(result.tokens[1].symbolBounds)
        assertEquals(MessageContentQuality.AMBIGUOUS, MomoOcrQualityPolicy.classify(result.text))
    }

    @Test
    fun visualReplacementKeepsPlaceholderProvenanceInsteadOfClaimingOcrRecognizedIt() {
        val line = OcrVisualLine(
            "在吗e", bounds,
            listOf(OcrVisualSymbol("e", OcrVisualRect(43, 3, 57, 23), 0.9f))
        )
        val color = OcrVisualRect(42, 3, 58, 24)
        val result = MomoOcrVisualSymbolGuard.reconcileWithTokens(listOf(line), listOf(color))
        assertEquals("在吗${MomoOcrVisualSymbolGuard.UNKNOWN_VISUAL_SYMBOL}", result.text)
        assertEquals(listOf(OcrContentKind.TEXT, OcrContentKind.PLACEHOLDER), result.tokens.map { it.kind })
        assertEquals(OcrTokenSource.VISUAL_GUARD, result.tokens[1].source)
        assertEquals(OcrContentRect(42, 3, 58, 24), result.tokens[1].symbolBounds)
        assertEquals(OcrTokenStatus.AMBIGUOUS, result.tokens[0].status)
    }

    @Test
    fun literalOcrTextMatchingMarkerIsNotFalselyAttributedToVisualGuard() {
        val literal = MomoOcrVisualSymbolGuard.UNKNOWN_VISUAL_SYMBOL
        val result = MomoOcrVisualSymbolGuard.reconcileWithTokens(
            listOf(OcrVisualLine(literal, bounds, emptyList())), emptyList()
        )
        assertEquals(literal, result.text)
        assertEquals(OcrContentKind.TEXT, result.tokens.single().kind)
        assertEquals(OcrTokenSource.OCR_LINE, result.tokens.single().source)
        assertEquals(MessageContentQuality.AMBIGUOUS, MomoOcrQualityPolicy.classify(result.text))
    }

    @Test
    fun lowConfidencePunctuationCreatesSourceTaggedPlaceholderWithRealSymbolBounds() {
        val punct = OcrVisualRect(21, 2, 34, 24)
        val line = OcrVisualLine(
            "你好？", bounds, listOf(OcrVisualSymbol("？", punct, 0.21f))
        )
        val result = MomoOcrVisualSymbolGuard.reconcileWithTokens(listOf(line), emptyList())
        assertEquals("你好${MomoOcrVisualSymbolGuard.UNCERTAIN_TEXT_SYMBOL}", result.text)
        assertEquals(listOf(OcrContentKind.TEXT, OcrContentKind.PLACEHOLDER), result.tokens.map { it.kind })
        assertEquals(OcrTokenSource.OCR_SYMBOL, result.tokens.last().source)
        assertEquals(OcrContentRect(21, 2, 34, 24), result.tokens.last().symbolBounds)
        assertEquals(OcrTokenStatus.AMBIGUOUS, result.tokens.first().status)
    }

    @Test
    fun onlyVisualEvidenceCreatesPlaceholderWithoutInventingAnOcrTextLine() {
        val region = OcrVisualRect(4, 5, 30, 32)
        val result = MomoOcrVisualSymbolGuard.reconcileWithTokens(emptyList(), listOf(region))
        assertEquals(MomoOcrVisualSymbolGuard.UNKNOWN_VISUAL_SYMBOL, result.text)
        assertEquals(OcrContentKind.PLACEHOLDER, result.tokens.single().kind)
        assertNull(result.tokens.single().lineBounds)
        assertEquals(OcrContentRect(4, 5, 30, 32), result.tokens.single().symbolBounds)
    }

    @Test
    fun multiLineTokensKeepOrderingAndDoNotChangeJoinedText() {
        val lines = listOf(
            OcrVisualLine("😊", OcrVisualRect(0, 40, 60, 65), emptyList()),
            OcrVisualLine("睡了吗", OcrVisualRect(0, 0, 60, 25), emptyList())
        )
        val result = MomoOcrVisualSymbolGuard.reconcileWithTokens(lines, emptyList())
        assertEquals("睡了吗\n😊", result.text)
        assertEquals(listOf(0, 1), result.tokens.map { it.lineIndex })
        assertEquals(listOf(OcrContentKind.TEXT, OcrContentKind.EMOJI), result.tokens.map { it.kind })
    }

    @Test
    fun tokensTravelWithOcrResultAndBatchWithoutLeakingTextInDiagnostics() {
        val secret = "PRIVATE_OCR_TOKEN_SENTINEL"
        val token = MomoOcrVisualSymbolGuard.reconcileWithTokens(
            listOf(OcrVisualLine(secret, bounds, emptyList())), emptyList()
        ).tokens.single()
        val result = MomoChatOcrResult(
            textByRowIndex = mapOf(3 to secret),
            attemptedTargetCount = 1,
            failedTargetCount = 0,
            tokensByRowIndex = mapOf(3 to listOf(token))
        )
        val batch = ChatMessageBatch(
            status = MessageReadStatus.SUCCESS,
            windowSessionKey = "window",
            messages = emptyList(),
            scannedRowCount = 1,
            candidateRowCount = 1,
            truncated = false,
            capturedAtMillis = 1L,
            ocrTokensByRowIndex = result.tokensByRowIndex
        )
        assertEquals(secret, batch.ocrTokensByRowIndex[3]!!.single().text)
        assertFalse(result.toString().contains(secret))
        assertFalse(batch.toString().contains(secret))
        assertFalse(token.toString().contains(secret))
        assertTrue(token.toString().contains("[REDACTED]"))
    }
}

class MomoOcrVisualSymbolGuardTest {


    @Test
    fun everyOcrGlyphInsideEmojiRegionIsRemovedBeforePlaceholderInsertion() {
        val line = OcrVisualLine(
            text = ")e",
            bounds = OcrVisualRect(0, 0, 40, 24),
            symbols = listOf(
                OcrVisualSymbol(")", OcrVisualRect(8, 2, 17, 21), 0.95f),
                OcrVisualSymbol("e", OcrVisualRect(17, 2, 29, 21), 0.93f)
            )
        )

        assertEquals(
            MomoOcrVisualSymbolGuard.UNKNOWN_VISUAL_SYMBOL,
            MomoOcrVisualSymbolGuard.reconcile(
                listOf(line),
                listOf(OcrVisualRect(7, 1, 30, 22))
            )
        )
    }

    @Test
    fun multipleFalseHanSymbolsOverlappingOneEmojiRegionAreAllRemoved() {
        val line = OcrVisualLine(
            text = "在吗印丑a",
            bounds = OcrVisualRect(0, 0, 110, 24),
            symbols = listOf(
                OcrVisualSymbol("印", OcrVisualRect(38, 2, 50, 21), 0.89f),
                OcrVisualSymbol("丑", OcrVisualRect(50, 2, 62, 21), 0.91f),
                OcrVisualSymbol("a", OcrVisualRect(62, 2, 73, 21), 0.94f)
            )
        )
        assertEquals(
            "在吗${MomoOcrVisualSymbolGuard.UNKNOWN_VISUAL_SYMBOL}",
            MomoOcrVisualSymbolGuard.reconcile(
                listOf(line),
                listOf(OcrVisualRect(37, 1, 74, 22))
            )
        )
    }

    @Test
    fun recognizedUnicodeEmojiIsKeptWhenNoFalseTokensOverlap() {
        val line = OcrVisualLine(
            text = "你好😊",
            bounds = OcrVisualRect(0, 0, 60, 24),
            symbols = listOf(OcrVisualSymbol("😊", OcrVisualRect(34, 2, 56, 23), 0.8f))
        )
        assertEquals(
            "你好😊",
            MomoOcrVisualSymbolGuard.reconcile(listOf(line), listOf(OcrVisualRect(35, 3, 55, 22)))
        )
    }

    @Test
    fun ordinaryLatinLetterIsPreservedWithoutVisualColorEvidence() {
        val line = OcrVisualLine(
            text = "love you",
            bounds = OcrVisualRect(0, 0, 100, 24),
            symbols = listOf(OcrVisualSymbol("e", OcrVisualRect(25, 3, 34, 19), 0.95f))
        )

        assertEquals("love you", MomoOcrVisualSymbolGuard.reconcile(listOf(line), emptyList()))
    }

    @Test
    fun alreadyRecognizedUnicodeEmojiIsPreserved() {
        val line = OcrVisualLine(
            text = "嗨😊",
            bounds = OcrVisualRect(0, 0, 48, 24),
            symbols = listOf(OcrVisualSymbol("😊", OcrVisualRect(20, 2, 42, 23), 0.88f))
        )

        assertEquals(
            "嗨😊",
            MomoOcrVisualSymbolGuard.reconcile(
                listOf(line),
                listOf(OcrVisualRect(21, 3, 41, 22))
            )
        )
    }

    @Test
    fun coloredEmojiOmittedByOcrGetsAnExplicitMarkerAtItsApproximatePosition() {
        val line = OcrVisualLine(
            text = "你好世界",
            bounds = OcrVisualRect(0, 0, 100, 24),
            symbols = listOf(
                OcrVisualSymbol("你", OcrVisualRect(0, 2, 16, 22), 0.9f),
                OcrVisualSymbol("好", OcrVisualRect(18, 2, 34, 22), 0.9f),
                OcrVisualSymbol("世", OcrVisualRect(58, 2, 74, 22), 0.9f),
                OcrVisualSymbol("界", OcrVisualRect(76, 2, 92, 22), 0.9f)
            )
        )

        val result = MomoOcrVisualSymbolGuard.reconcile(
            listOf(line),
            listOf(OcrVisualRect(38, 3, 55, 21))
        )

        assertEquals("你好${MomoOcrVisualSymbolGuard.UNKNOWN_VISUAL_SYMBOL}世界", result)
    }

    @Test
    fun lowConfidenceUnicodeEmojiIsNotMistakenForUncertainPunctuation() {
        val line = OcrVisualLine(
            text = "你好😊",
            bounds = OcrVisualRect(0, 0, 60, 24),
            symbols = listOf(OcrVisualSymbol("😊", OcrVisualRect(34, 2, 56, 23), 0.21f))
        )
        assertEquals("你好😊", MomoOcrVisualSymbolGuard.reconcile(listOf(line), emptyList()))
    }

    @Test
    fun punctuationIsPreservedWhenThereIsNoColoredGlyphAtItsLocation() {
        val line = OcrVisualLine(
            text = "你好？真的！",
            bounds = OcrVisualRect(0, 0, 100, 24),
            symbols = listOf(OcrVisualSymbol("？", OcrVisualRect(32, 2, 44, 22), 0.9f))
        )
        assertEquals("你好？真的！", MomoOcrVisualSymbolGuard.reconcile(listOf(line), emptyList()))
    }



    @Test
    fun highConfidencePunctuationAndUnavailableConfidenceAreNotChanged() {
        val highConfidence = OcrVisualLine(
            text = "你好？",
            bounds = OcrVisualRect(0, 0, 60, 24),
            symbols = listOf(OcrVisualSymbol("？", OcrVisualRect(32, 2, 44, 22), 0.93f))
        )
        val unavailableConfidence = highConfidence.copy(
            symbols = listOf(OcrVisualSymbol("？", OcrVisualRect(32, 2, 44, 22), 0f))
        )
        for ((scenario, line) in listOf("high confidence" to highConfidence, "unavailable confidence" to unavailableConfidence)) {
            assertEquals(scenario, "你好？", MomoOcrVisualSymbolGuard.reconcile(listOf(line), emptyList()))
        }
    }

    @Test
    fun colorScannerFindsCompactSaturatedGlyphButIgnoresMonochromeTextPixels() {
        val width = 40
        val height = 30
        val pixels = IntArray(width * height) { 0xFFFFFFFF.toInt() }
        for (y in 8 until 20) {
            for (x in 12 until 24) pixels[y * width + x] = 0xFFFFD92F.toInt()
        }

        val detected = MomoOcrVisualSymbolGuard.detectColorRegions(width, height) { x, y ->
            pixels[y * width + x]
        }
        assertEquals(1, detected.size)
        assertEquals(OcrVisualRect(12, 8, 24, 20), detected.single())

        val monochrome = MomoOcrVisualSymbolGuard.detectColorRegions(12, 12) { x, y ->
            if (x in 4..7 && y in 3..8) 0xFF222222.toInt() else 0xFFFFFFFF.toInt()
        }
        assertTrue(monochrome.isEmpty())
    }




    @Test
    fun emojiOnlyBubbleProducesMarkerInsteadOfBeingReportedAsEmptyText() {
        assertEquals(
            MomoOcrVisualSymbolGuard.UNKNOWN_VISUAL_SYMBOL,
            MomoOcrVisualSymbolGuard.reconcile(
                lines = emptyList(),
                colorRegions = listOf(OcrVisualRect(4, 4, 28, 28))
            )
        )
    }

    @Test fun stablePluginSignalsMapToExactFailureKinds() {
        val signals = mapOf(
            OcrPluginContract.INFERENCE_TIMEOUT_SIGNAL to OcrPluginFailureKind.OCR_TIMEOUT,
            OcrPluginContract.INFERENCE_TOTAL_TIMEOUT_SIGNAL to OcrPluginFailureKind.OCR_TOTAL_BUDGET_EXHAUSTED,
            OcrPluginContract.INFERENCE_NO_PROGRESS_SIGNAL to OcrPluginFailureKind.OCR_NO_PROGRESS,
            OcrPluginContract.HOST_REQUEST_TIMEOUT_SIGNAL to OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT,
            OcrPluginContract.NATIVE_EXIT_TIMEOUT_SIGNAL to OcrPluginFailureKind.OCR_NATIVE_EXIT_TIMEOUT,
            OcrPluginContract.NATIVE_CLEANUP_FAILURE_SIGNAL to OcrPluginFailureKind.OCR_CLEANUP_FAILED,
            OcrPluginContract.COLD_LOAD_TIMEOUT_SIGNAL to OcrPluginFailureKind.OCR_COLD_LOAD_TIMEOUT,
            OcrPluginContract.WATCHDOG_FAILURE_SIGNAL to OcrPluginFailureKind.OCR_WATCHDOG_FAILED,
            OcrPluginContract.INPUT_INVALID_SIGNAL to OcrPluginFailureKind.OCR_INPUT_INVALID,
        )
        signals.forEach { (signal, kind) ->
            assertEquals(kind, ocrPluginFailureKindFromSignal(IllegalStateException(signal)))
        }
        assertNull(ocrPluginFailureKindFromSignal(IllegalStateException("unrecognized plugin signal")))
    }

    @Test fun recoveryDecisionDoesNotReplayUnknownFailuresAndSeparatesControlOutcomes() {
        assertEquals(OcrRecoveryAction.RETRY_CURRENT_REQUEST,
            OcrPluginFailureKind.REMOTE_CALL_FAILED.recoveryAction())
        assertEquals(OcrRecoveryAction.REACQUIRE_FRESH_OBSERVATION,
            OcrPluginFailureKind.UNKNOWN.recoveryAction())
        assertEquals(OcrRecoveryAction.CANCELLED,
            OcrPluginFailureKind.REQUEST_CANCELLED.recoveryAction())
        assertEquals(OcrRecoveryAction.INVALIDATED,
            OcrPluginFailureKind.REQUEST_INVALIDATED.recoveryAction())
        assertEquals(OcrRecoveryAction.DEFER_BUSY,
            OcrPluginFailureKind.BUSY_DEFERRED.recoveryAction())
        for (kind in listOf(
            OcrPluginFailureKind.BIND_REJECTED,
            OcrPluginFailureKind.BIND_TIMEOUT,
            OcrPluginFailureKind.BINDER_DIED,
            OcrPluginFailureKind.SERVICE_DISCONNECTED,
            OcrPluginFailureKind.OCR_TOTAL_BUDGET_EXHAUSTED,
            OcrPluginFailureKind.OCR_NO_PROGRESS,
            OcrPluginFailureKind.OCR_NATIVE_EXIT_TIMEOUT,
            OcrPluginFailureKind.OCR_CLEANUP_FAILED,
            OcrPluginFailureKind.OCR_COLD_LOAD_TIMEOUT,
            OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT,
            OcrPluginFailureKind.OCR_WATCHDOG_FAILED,
        )) {
            assertEquals(kind.name, OcrRecoveryAction.REACQUIRE_FRESH_OBSERVATION, kind.recoveryAction())
            assertTrue(kind.name, kind.requiresFreshOcrObservation())
        }
    }

    @Test fun batchDispositionDistinguishesEmptyFailureCancellationInvalidationAndDeferral() {
        assertEquals(MomoChatOcrDisposition.EMPTY_RESULT,
            MomoChatOcrResult(emptyMap(), 1, 1, emptyResult = true).disposition)
        assertEquals(MomoChatOcrDisposition.FAILED,
            MomoChatOcrResult(emptyMap(), 1, 1,
                failureKind = OcrPluginFailureKind.OCR_CLEANUP_FAILED).disposition)
        assertEquals(MomoChatOcrDisposition.CANCELLED,
            MomoChatOcrResult(emptyMap(), 0, 0,
                failureKind = OcrPluginFailureKind.REQUEST_CANCELLED).disposition)
        assertEquals(MomoChatOcrDisposition.INVALIDATED,
            MomoChatOcrResult(emptyMap(), 0, 0, invalidated = true,
                failureKind = OcrPluginFailureKind.REQUEST_INVALIDATED).disposition)
        assertEquals(MomoChatOcrDisposition.BUSY_DEFERRED,
            MomoChatOcrResult(emptyMap(), 0, 0, admissionDeferred = true,
                failureKind = OcrPluginFailureKind.BUSY_DEFERRED).disposition)
        val timeout = MomoChatOcrResult.hostBatchTimeout(3)
        assertEquals(MomoChatOcrDisposition.RETRYABLE_FAILURE, timeout.disposition)
        assertTrue(timeout.retryableFailure)
        assertEquals(OcrPluginFailureKind.OCR_HOST_BATCH_TIMEOUT, timeout.failureKind)
    }

}
