"""M02: exact private-list-only identity reuse and unchanged historical safety evidence."""
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ADAPTER = "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt"
COMPONENTS = "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapterComponents.kt"
MANAGER = "business/src/main/kotlin/com/freedom/features/conversation/domain/contact/ContactIdentityManager.kt"
IDENTITY = "business/src/main/kotlin/com/freedom/features/conversation/domain/contact/ContactIdentity.kt"
BEFORE = "9234f23e0b5b1409999fb1c3acc352a6464d40cf"
AFTER = "e74e5858460f4179a01a80a5c249708ca66c29d8"
PREVIOUS_ADAPTER = "            val identities = sessionComponents.contactIdentityManager.resolveSnapshot(\n                snapshotId = snapshotId,\n                observations = chatListExtraction.candidates.mapIndexed { index, candidate ->\n                    ContactIdentityObservation(\n                        displayName = candidate.nameText,\n                        isPrivateChat = candidate.selectionClass == \"PRIVATE_CHAT\",\n                        platformUserId = cachedPlatformIds[index]\n                    )\n                },\n                observedAtMillis = observedAt\n            )"
CURRENT_ADAPTER = "            // M02: resolve private-list rows before navigation; verified profile capture stays the fallback.\n            val observations = chatListExtraction.candidates.mapIndexed { index, candidate ->\n                ContactIdentityObservation(\n                    displayName = candidate.nameText,\n                    isPrivateChat = candidate.selectionClass == \"PRIVATE_CHAT\",\n                    platformUserId = cachedPlatformIds[index]\n                )\n            }\n            val nicknameReuseBlockedIndices = chatListExtraction.candidates.indices.filter { index ->\n                val candidate = chatListExtraction.candidates[index]\n                isSessionIdentityBlocked(ChatSessionManagementPolicy.stableSessionKeyForTitle(candidate.nameText)) ||\n                    createInboxIdentityAnchor(candidate)?.opaqueKey()?.let {\n                        sessionComponents.inboxIdentity.isNicknameReuseBlocked(it)\n                    } == true\n            }.toSet()\n            val identities = sessionComponents.contactIdentityManager.resolvePrivateInboxSnapshot(\n                snapshotId = snapshotId,\n                observations = observations,\n                observedAtMillis = observedAt,\n                nicknameReuseBlockedIndices = nicknameReuseBlockedIndices\n            )\n            // One redacted aggregate per list observation, not a new ID cache or capture transaction.\n            val reusedCount = identities.count { it.reusedFromNickname }\n            if (reusedCount > 0) {\n                onLog(\"IDENTITY_REUSED_BY_NICKNAME source=LOCAL_PLATFORM_CONTACT;count=$reusedCount;freshProfileRead=false;nextAction=LOAD_HISTORY\")\n            }"

D2C_ADAPTER_AFTER = "92ab53265a42ee556c1e8715a1b91bb12b44d93a"
D2C_PERSIST_BEFORE = "        if (batch.windowSessionKey.isNullOrBlank() || batch.messages.isEmpty()) return\n\n        val inputs = batch.messages.map { message ->"
D2C_PERSIST_AFTER = "        if (batch.windowSessionKey.isNullOrBlank()) return\n        // Persist only payloads admitted by the collection owner's exact row evidence.\n        val confirmedMessages = batch.messages.filter(batch::hasConfirmedChatRow)\n        if (confirmedMessages.isEmpty()) return\n\n        val inputs = confirmedMessages.map { message ->"

def restore_m02_adapter(source):
    """Reverse exactly the D2-C history admission hunk before the existing M02 proof."""
    from tools.architecture.test_pp_r00_freeze import git_blob
    from tools.architecture.test_pp_d02r_full_contract_migration import SOURCE as D02R_SOURCE, restore_d02r_source
    if git_blob(source.encode("utf-8")) == D02R_SOURCE[ADAPTER][1]:
        source = restore_d02r_source(ADAPTER, source)
    from tools.architecture.test_pp_m01e_private_detail_message_search import restore_m01d2c_adapter
    if "    override fun resolveChatDetailSearchSwipeViewport(" in source:
        source = restore_m01d2c_adapter(source)
    if source.count(D2C_PERSIST_AFTER) != 1:
        raise AssertionError("D2-C history admission hunk changed")
    if git_blob(source.encode("utf-8")) != D2C_ADAPTER_AFTER:
        raise AssertionError("D2-C live adapter changed")
    restored = source.replace(D2C_PERSIST_AFTER, D2C_PERSIST_BEFORE, 1)
    if git_blob(restored.encode("utf-8")) != AFTER:
        raise AssertionError("D2-C did not reconstruct exact M02 adapter")
    return restored

def restore_m01c_adapter(path, source):
    """Reverse only the reviewed M02 hunk; historical inverses remain exact."""
    from tools.architecture.test_pp_r00_freeze import git_blob
    from tools.architecture.test_pp_d02r_full_contract_migration import SOURCE as D02R_SOURCE, restore_d02r_source
    if path == ADAPTER and git_blob(source.encode("utf-8")) == D02R_SOURCE[ADAPTER][1]:
        source = restore_d02r_source(ADAPTER, source)
    if path != ADAPTER:
        return source
    if D2C_PERSIST_AFTER in source:
        source = restore_m02_adapter(source)
    if CURRENT_ADAPTER not in source:
        # Older historical sources are passed through; their own exact gates still check them.
        return source
    if source.count(CURRENT_ADAPTER) != 1:
        raise AssertionError("M02 private inbox adapter hunk changed")
    restored = source.replace(CURRENT_ADAPTER, PREVIOUS_ADAPTER, 1)
    if git_blob(restored.encode("utf-8")) != BEFORE:
        raise AssertionError("M02 did not reconstruct exact M01-C adapter")
    return restored

COMPONENT_BEFORE = "808407dd637949c040408ba5101e0849d7075cf2"
COMPONENT_AFTER = "f38b3ac6d5fe5edf527f90a458723627127fa5a6"
COMPONENT_INSERTION = "    /** Do not use a name lookup to bypass an already blocked or active profile capture. */\n    fun isNicknameReuseBlocked(key: String): Boolean =\n        synchronized(inboxIdentityCaptureLock) {\n            key in failedInboxIdentityCaptureKeys ||\n                pendingInboxIdentityCapture?.anchor?.opaqueKey() == key\n        }\n\n"

def restore_m01c_components(source):
    """Reverse only the M02 read-only query, checking both exact owner versions."""
    from tools.architecture.test_pp_r00_freeze import git_blob
    from tools.architecture.test_pp_d02r_full_contract_migration import SOURCE as D02R_SOURCE, restore_d02r_source
    if git_blob(source.encode("utf-8")) == D02R_SOURCE[COMPONENTS][1]:
        source = restore_d02r_source(COMPONENTS, source)
    if git_blob(source.encode("utf-8")) != COMPONENT_AFTER:
        raise AssertionError("M02 live identity owner changed")
    if source.count(COMPONENT_INSERTION) != 1:
        raise AssertionError("M02 identity owner insertion changed")
    restored = source.replace(COMPONENT_INSERTION, "", 1)
    if git_blob(restored.encode("utf-8")) != COMPONENT_BEFORE:
        raise AssertionError("M02 did not reconstruct exact M01-C identity owner")
    return restored


class M02PrivateIdentityReuseBoundaryTest(unittest.TestCase):
    def historical_exact_component_inverse_rejects_guard_and_other_owner_mutations(self):
        from tools.architecture.test_pp_r00_freeze import git_blob
        source = (ROOT / COMPONENTS).read_text(encoding="utf-8")
        self.assertEqual(COMPONENT_BEFORE, git_blob(restore_m01c_components(source).encode("utf-8")))
        for old, new in (
            ("key in failedInboxIdentityCaptureKeys ||", "false ||"),
            ("pendingInboxIdentityCapture?.anchor?.opaqueKey() == key", "false"),
            ("fun transitionAvatarClickState(", "fun changedAvatarClickState("),
        ):
            self.assertIn(old, source)
            with self.subTest(token=old), self.assertRaises(AssertionError):
                restore_m01c_components(source.replace(old, new, 1))

    def historical_exact_adapter_and_unchanged_capture_paths(self):
        from tools.architecture.test_pp_r00_freeze import git_blob
        source = (ROOT / ADAPTER).read_text(encoding="utf-8")
        from tools.architecture.test_pp_m01e_private_detail_message_search import ADAPTER_AFTER, restore_m01d2c_adapter
        # L09 verifies the exact live adapter and restores only the approved entry-position hunks.
        from tools.architecture.test_pp_l09_entry_position_repair import restore_entry_position_source
        m01e_source = restore_entry_position_source(ADAPTER, source)
        self.assertEqual(ADAPTER_AFTER, git_blob(m01e_source.encode("utf-8")))
        self.assertEqual(D2C_ADAPTER_AFTER, git_blob(restore_m01d2c_adapter(source).encode("utf-8")))
        self.assertEqual(AFTER, git_blob(restore_m02_adapter(source).encode("utf-8")))
        self.assertEqual(BEFORE, git_blob(restore_m01c_adapter(ADAPTER, source).encode("utf-8")))
        self.assertEqual(1, source.count("contactIdentityManager.resolvePrivateInboxSnapshot("))
        self.assertIn('isSessionIdentityBlocked(ChatSessionManagementPolicy.stableSessionKeyForTitle(candidate.nameText))', source)
        self.assertIn("sessionComponents.inboxIdentity.isNicknameReuseBlocked(it)", source)
        self.assertIn("contactIdentityManager.resolveSnapshot(", source)
        self.assertIn("return observeContactIdentityCapture(anchor) { requestContactIdentityCapture(candidate) }", source)
        self.assertIn("freshProfileRead=false", source)
        self.assertIn('conversationId = "momo-direct-$contactId"', source)
        with self.assertRaises(AssertionError):
            restore_m01c_adapter(ADAPTER, source.replace("private fun requestContactIdentityCapture(anchor:", "private fun changed(anchor:", 1))

    def test_reuse_is_not_new_identity_or_capture_authority(self):
        source = (ROOT / MANAGER).read_text(encoding="utf-8")
        start = source.index("    fun resolvePrivateInboxSnapshot(")
        end = source.index("    private companion object", start)
        body = source[start:end]
        for token in ("resolveSnapshot(snapshotId, observations, observedAtMillis)",
                      "counts[name] != 1 || matches.size > 1", "index !in nicknameReuseBlockedIndices",
                      "ContactIdentityConfidence.PLATFORM_ID_VERIFIED", "reusedFromNickname = true",
                      "repository.contactsSnapshot()"):
            self.assertIn(token, body)
        for token in ("upsertContact", "idFactory(", "dispatchGesture", "AccessibilityNodeInfo"):
            self.assertNotIn(token, body)
        components = (ROOT / COMPONENTS).read_text(encoding="utf-8")
        self.assertIn("key in failedInboxIdentityCaptureKeys ||", components)
        self.assertIn("pendingInboxIdentityCapture?.anchor?.opaqueKey() == key", components)
        runtime = (ROOT / "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt").read_text(encoding="utf-8")
        self.assertIn("if (!identityVerified && privateMessagesTraversalTaskExecutor.identityCaptureTerminalSessionKey != identitySessionKey)", runtime)
        self.assertIn("matchesRestoredChatSurface(snapshot)", runtime)
