"""PP R00: temporary pre-migration source gate plus durable S0 inventory.

Runs in the existing architecture unittest discovery; no Android runtime changes.
The snapshot is from the green PP Git tree, not generated from the checkout.
"""
import hashlib
import json
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
MANIFEST = Path(__file__).with_name("pp_r00_freeze.json")
BASELINE = "435406f593bc1dd512edac0af28f8f7c48feb0c2"
BASELINE_TREE = "f5e7d6b8a5bc334f66c4d4911975ffcab79a8ac4"
MANIFEST_BLOB = "4510f804078288427e8f8b61f2ec69e8a210bab7"
SOURCE_ROOTS = (
    "app/src/main", "business/src/main", "core/src/main",
    "gesture/gesture-api/src/main", "gesture/gesture-core/src/main",
    "gesture/gesture-runtime/src/main", "gesture/gesture-android/src/main",
    "ocr-plugin-api/src/main", "ocr-plugin/src/main",
)


def git_blob(data):
    # Git object identity, not a security signature. Hash actual checkout bytes.
    return hashlib.sha1(b"blob " + str(len(data)).encode("ascii") + b"\0" + data).hexdigest()


def inventory(root, source_roots, config_paths):
    paths = set(config_paths)
    for source_root in source_roots:
        directory = root / source_root
        if not directory.is_dir() or directory.is_symlink():
            raise AssertionError(f"Missing or redirected frozen source root: {source_root}")
        for path in directory.rglob("*"):
            if path.is_file() or path.is_symlink():
                paths.add(path.relative_to(root).as_posix())
    # Also reject newly introduced alternative build/config files in known modules.
    for directory in [root] + [(root / p).parent.parent for p in source_roots]:
        for name in ("build.gradle", "build.gradle.kts", "settings.gradle",
                     "settings.gradle.kts", "gradle.properties"):
            candidate = directory / name
            if candidate.exists() or candidate.is_symlink():
                paths.add(candidate.relative_to(root).as_posix())
        for candidate in directory.glob("*.pro"):
            paths.add(candidate.relative_to(root).as_posix())
    actual = {}
    for relative in sorted(paths):
        path = root / relative
        if path.is_symlink():
            actual[relative] = "SYMLINK"
        elif path.is_file():
            actual[relative] = git_blob(path.read_bytes())
    return actual


def freeze_violations(s0, s1, actual):
    if set(s0) & set(s1):
        raise ValueError("Overlapping S0/S1 ownership")
    expected = {**s0, **s1}
    issues = []
    for path, digest in sorted(expected.items()):
        tier = "S0" if path in s0 else "S1"
        if path not in actual:
            issues.append(f"{tier} missing: {path}")
        elif actual[path] != digest:
            issues.append(f"{tier} changed: {path}")
    for path in sorted(set(actual) - set(expected)):
        issues.append(f"Unapproved new frozen-scope file: {path}")
    return issues


class PpR00FreezeTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        raw = MANIFEST.read_bytes()
        if git_blob(raw) != MANIFEST_BLOB:
            raise AssertionError("R00 manifest changed; do not regenerate to make CI green")
        cls.manifest = json.loads(raw)

    def historical_pinned_green_baseline_and_inventory(self):
        m = self.manifest
        self.assertEqual(1, m["schema"])
        self.assertEqual("ttiaogou/FRDM", m["repository"])
        self.assertEqual("PP", m["branch"])
        self.assertEqual(BASELINE, m["baseline"])
        self.assertEqual(BASELINE_TREE, m["baseline_tree"])
        self.assertEqual(46048752283, m["baseline_ci"])
        self.assertEqual(SOURCE_ROOTS, tuple(m["source_roots"]))
        self.assertEqual(15, len(m["config_paths"]))
        self.assertEqual(76, len(m["permanent_s0"]))
        self.assertEqual(393, len(m["pre_migration_s1"]))
        self.assertFalse(set(m["permanent_s0"]) & set(m["pre_migration_s1"]))
        files = {**m["permanent_s0"], **m["pre_migration_s1"]}
        self.assertEqual(469, len(files))
        self.assertEqual(set(m["config_paths"]), {
            p for p in files if not any(p.startswith(r + "/") for r in SOURCE_ROOTS)
        })
        for digest in files.values():
            self.assertRegex(digest, re.compile(r"^[0-9a-f]{40}$"))

    def historical_checkout_matches_pre_migration_freeze(self):
        m = self.manifest
        actual = inventory(ROOT, SOURCE_ROOTS, m["config_paths"])
        # R03 authorized removal of exactly two unused private UI helpers.
        # Preserve the historical manifest and require the exact reviewed replacement,
        # not a path exemption or a regenerated baseline.
        reviewed_s1 = dict(m["pre_migration_s1"])
        activity = "app/src/main/java/com/freedom/MainActivity.kt"
        self.assertEqual("0ce061194a011399a493a189fbda49a841eb7771", reviewed_s1[activity])
        reviewed_s1[activity] = "7afbe0c4eb9f8f67f96f9833665093424948d9c2"
        # R04: exact reviewed relocation of stateless Momo functions, no blanket exemption.
        for path, (historical, replacement) in {
            "app/src/main/java/com/freedom/adapters/social/momo/MomoChatListSessionPolicy.kt": (
                "52f6de77fb025c65c1f93666cf4bfa940e85f93d", "491b4e888cc045b2c170b48b16b11924682a1663"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoWindowPageFingerprint.kt": (
                "842648b653524414c0559a3919c8c97e91d45e6c", "b812edf273cf0c45af16e80ae1a3e41bdb8085e8"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiIdentityFingerprintPolicy.kt": (
                "7d5fc671a44945b0b3e3dce6ff2d300e18d1046a", "4f709f87c43bfe9ec1e2d586e2413d44f90754c1"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoChatPageModels.kt": (
                "2fa1871c901fbe8cf30b1d47589b8ea9189d62e1", "3fb5dd10b74ba2d161759ebd33a20d5e24220a82"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt": (
                "69811799d3ed1048c3fc2105c4a2e09af7f50f17", "0d35707b612ac3926a75c1933650d3083a898571"),
        }.items():
            self.assertEqual(historical, reviewed_s1[path])
            reviewed_s1[path] = replacement
        # R04 batch 2: exact relocation of read-only node acquisition and counting.
        for path, (previous, replacement) in {
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt": (
                "0d35707b612ac3926a75c1933650d3083a898571", "2d6f690d5b3504fa13bb177a14737180c3bd8a73"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoChatListSessionExtractor.kt": (
                "200836fd2c0353efa39e4ecca29a05f880046922", "581a0a323522ed6e12b71fe2e1d85fb197adb18e"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoPageInspector.kt": (
                "9fbda0573ae4e8a10e36498aad605ea60c266bb4", "dfc2877d7bc269871759a5a62e04dfeb3d21b7dc"),
        }.items():
            self.assertEqual(previous, reviewed_s1[path])
            reviewed_s1[path] = replacement
        # R04 batch 3: exact greeting evidence and message read helper relocations.
        for path, (previous, replacement) in {
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt": (
                "2d6f690d5b3504fa13bb177a14737180c3bd8a73", "ed23fe9f78461734f1a484ac72287ad2d6a18ad8"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiAccessibilityInspector.kt": (
                "5bf48e5b2befd09562ccce5e98ccbd10fb4d5888", "c3560c93fc19bb5acec659a040a216ef491d3503"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiNavigationEvidenceInspector.kt": (
                "cc24b37e75f2e1dcaa584fff5af034cd68482e58", "ee6ab55f92bb78fccad1b29a7e3e439151c4963c"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiIdentityFingerprintPolicy.kt": (
                "4f709f87c43bfe9ec1e2d586e2413d44f90754c1", "4f9094a13631680ac5a37c631c0d28e1b37486af"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoChatPageModels.kt": (
                "3fb5dd10b74ba2d161759ebd33a20d5e24220a82", "830a1a38d32b76c75d07977890501c8bed662eb2"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoChatMessageReader.kt": (
                "5d951b290b6c8eed9d425765ce9fabd9ae786f55", "1cc8714d36bcf379ee108dccb108aa988dc33fa2"),
        }.items():
            self.assertEqual(previous, reviewed_s1[path])
            reviewed_s1[path] = replacement
        # R04 batch 4: exact consolidation of existing stateless helper implementations.
        for path, (previous, replacement) in {
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt": (
                "ed23fe9f78461734f1a484ac72287ad2d6a18ad8", "8bab51d20b1d24626041635fda0a767d33eb7ff8"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiAvatarTargetPolicy.kt": (
                "71aa0ca8a1bf27b9e3baa7a4d2e2c8784943b5f1", "2571b4c6719caab7fa956a8a32fcd3614cab0b1b"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiNavigationEvidenceInspector.kt": (
                "ee6ab55f92bb78fccad1b29a7e3e439151c4963c", "6f917cf6b61ce1b91dbda2237101972398180fbe"),
        }.items():
            self.assertEqual(previous, reviewed_s1[path])
            reviewed_s1[path] = replacement
        # R05-A: exact reviewed relocation of the existing inbox identity state.
        for path, (previous, replacement) in {
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt": (
                "8bab51d20b1d24626041635fda0a767d33eb7ff8", "0c9bf36aad8f4cba2d996be835ae14d731ecd17d"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapterComponents.kt": (
                "7c934cd16f354b46060ca6eb6fe77c7b4b211814", "2df5450adbc3d941d6df48a5b8a4bddba8700129"),
        }.items():
            self.assertEqual(previous, reviewed_s1[path])
            reviewed_s1[path] = replacement
        # R05-B: exact relocation into existing greeting navigation and traversal owners.
        for path, (previous, replacement) in {
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt": (
                "0c9bf36aad8f4cba2d996be835ae14d731ecd17d", "a1cb58a1eaecb734a48a58656e4bdd454b52466d"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiNavigationFlowController.kt": (
                "a2b8bb566c4e3a819e0ce332c11c130055a0366e", "a879a36bc84e4a7533a2ada6987c88494d023d21"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoReceivedGreetingsEntrySearchController.kt": (
                "7d344a81f7fd324d09dd41c6520515ab42d4d608", "45683b9237ef35a3ab7c767fb646f814f2ee3629"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiTraversalState.kt": (
                "8d5daa83fe133cc685494460d0c786b0d9dd9590", "b0120b7e9a07170fe5063a529a04867334bc92a9"),
        }.items():
            self.assertEqual(previous, reviewed_s1[path])
            reviewed_s1[path] = replacement
        # R05-C: exact relocation of existing avatar and identity transaction state operations.
        for path, (previous, replacement) in {
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt": (
                "a1cb58a1eaecb734a48a58656e4bdd454b52466d", "a7e2b9cb16f4764839f55d24f69e8bb7fb462f4d"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapterComponents.kt": (
                "2df5450adbc3d941d6df48a5b8a4bddba8700129", "808407dd637949c040408ba5101e0849d7075cf2"),
        }.items():
            self.assertEqual(previous, reviewed_s1[path])
            reviewed_s1[path] = replacement
        # R05-D: exact reviewed relocation; keep the historical manifest and every S0/S1 check.
        path = "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt"
        self.assertEqual("a7e2b9cb16f4764839f55d24f69e8bb7fb462f4d", reviewed_s1[path])
        reviewed_s1[path] = "3d7e95615422c89d98683fe0f53718a4d40c1848"
        path = "app/src/main/java/com/freedom/adapters/social/momo/MomoDraftTransactionController.kt"
        self.assertNotIn(path, reviewed_s1)
        self.assertNotIn(path, m["permanent_s0"])
        reviewed_s1[path] = "e56c3fc9787320aaade7b5b9ce7f731aef2794bb"
        # R05-E: pin image-only relocation without re-recording the historical baseline.
        path = "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt"
        self.assertEqual("3d7e95615422c89d98683fe0f53718a4d40c1848", reviewed_s1[path])
        reviewed_s1[path] = "d31b652c8d12b9507d7df6a5fc941a9faf919062"
        path = "app/src/main/java/com/freedom/adapters/social/momo/MomoImageSendTransactionController.kt"
        self.assertNotIn(path, reviewed_s1)
        self.assertNotIn(path, m["permanent_s0"])
        reviewed_s1[path] = "2517ee16b10ebbb08f31ab3e2b47ab07365c976f"
        # R05-F: exact interception relocation; preserve the historical source inventory.
        for path, (previous, replacement) in {
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt": (
                "d31b652c8d12b9507d7df6a5fc941a9faf919062", "353ffb311dece0e79f6309862fcc8f71df19f076"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoImageSendTransactionController.kt": (
                "2517ee16b10ebbb08f31ab3e2b47ab07365c976f", "f6583cfa341c69a1f2e56f3ea827215d16065b23"),
        }.items():
            self.assertEqual(previous, reviewed_s1[path])
            reviewed_s1[path] = replacement
        path = "app/src/main/java/com/freedom/adapters/social/momo/MomoInterceptionTransactionController.kt"
        self.assertNotIn(path, reviewed_s1)
        self.assertNotIn(path, m["permanent_s0"])
        reviewed_s1[path] = "cdf761e0f4a221fc289d0621bbd309900e84cc9e"
        # R05-G: consolidate platform child ownership/recovery without changing the original baseline.
        for path, (previous, replacement) in {
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt": (
                "353ffb311dece0e79f6309862fcc8f71df19f076", "d68d98d536a7b54e955c2b150f2fbe79fdbd50e0"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoImageSendTransactionController.kt": (
                "f6583cfa341c69a1f2e56f3ea827215d16065b23", "4f641191d25d4e1e47b2b9203f38e6a33caaea3c"),
        }.items():
            self.assertEqual(previous, reviewed_s1[path])
            reviewed_s1[path] = replacement
        path = "app/src/main/java/com/freedom/adapters/social/momo/MomoPrivateFollowUpController.kt"
        self.assertNotIn(path, reviewed_s1)
        self.assertNotIn(path, m["permanent_s0"])
        reviewed_s1[path] = "14c07c5bcfc97bbefd617ad68dc1d04a1d7f391d"
        # R05-H: remove only the reviewed redundant wrappers; retain the historical baseline.
        path = "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt"
        self.assertEqual("d68d98d536a7b54e955c2b150f2fbe79fdbd50e0", reviewed_s1[path])
        reviewed_s1[path] = "e92cb4a3348146fa055fd3aa2b6abda2dac80824"
        # R06-B: exact reviewed page evidence extraction; original inventory remains unchanged.
        path = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        self.assertEqual("1c0c3bc1669f0cdc56e3abbb36c2f8c0be064f8a", reviewed_s1[path])
        reviewed_s1[path] = "a20bf91b008cecd8146a0a7135f4ad46e5090757"
        path = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyPageEvidence.kt"
        self.assertNotIn(path, reviewed_s1)
        self.assertNotIn(path, m["permanent_s0"])
        reviewed_s1[path] = "687c609b7df393c86eab41a6916ef60764b4a74e"
        # R06-C: preserve exact reviewed private candidate evidence relocation.
        path = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        self.assertEqual("a20bf91b008cecd8146a0a7135f4ad46e5090757", reviewed_s1[path])
        reviewed_s1[path] = "9e231125225143534c708288b104876900e7d51a"
        path = "business/src/main/kotlin/com/freedom/features/aireply/ReceivedGreetingsChatEvidence.kt"
        self.assertNotIn(path, reviewed_s1)
        self.assertNotIn(path, m["permanent_s0"])
        reviewed_s1[path] = "6c8c124a55dac2dd99000bc67570f508138bbf96"
        path = "business/src/main/kotlin/com/freedom/features/aireply/PrivateMessageCandidateEvidence.kt"
        self.assertNotIn(path, reviewed_s1)
        self.assertNotIn(path, m["permanent_s0"])
        reviewed_s1[path] = "d02c68e6bd40a3ab88de3e518e126dc9af598d1f"
        # R06-E: reviewed stateless message/OCR evidence extraction.
        path = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        self.assertEqual("9e231125225143534c708288b104876900e7d51a", reviewed_s1[path])
        reviewed_s1[path] = "64727753394d6c5c3cf1e497a36ade3ffa7cc578"
        path = "business/src/main/kotlin/com/freedom/features/aireply/ChatMessageReadEvidence.kt"
        self.assertNotIn(path, reviewed_s1)
        self.assertNotIn(path, m["permanent_s0"])
        reviewed_s1[path] = "69586bffabff2436c67f844b81b66fede6477f6a"
        # R06-F: exact reviewed diagnostic formatting extraction; retain historical pins.
        path = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        self.assertEqual("64727753394d6c5c3cf1e497a36ade3ffa7cc578", reviewed_s1[path])
        reviewed_s1[path] = "ee67d98af55bdcba4270128132db9b5317f6c942"
        path = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyPageDiagnostics.kt"
        self.assertNotIn(path, reviewed_s1)
        self.assertNotIn(path, m["permanent_s0"])
        reviewed_s1[path] = "a7ae4eac8cc824af0984955e520e54f20f3ab10e"
        # R07-B exact state relocation; preserve original S1 inventory and historical pins.
        path = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        self.assertEqual("ee67d98af55bdcba4270128132db9b5317f6c942", reviewed_s1[path])
        reviewed_s1[path] = "046026a655768a091e5ce70e1b8cdc37f9291539"
        path = "business/src/main/kotlin/com/freedom/features/aireply/MomoPageObservationCoordinator.kt"
        self.assertEqual("564440b87ad96fd78d5e8a46cc5545e0fa8188be", reviewed_s1[path])
        reviewed_s1[path] = "26ee9be133eb554f0b08bd000dd055f0164a95b8"
        # R07-C exact private visit state relocation; preserve previous pins.
        path = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        self.assertEqual("046026a655768a091e5ce70e1b8cdc37f9291539", reviewed_s1[path])
        reviewed_s1[path] = "770092f451d8516b8aaac251135cf9ec7a65b1a6"
        path = "business/src/main/kotlin/com/freedom/features/aireply/PrivateMessagesTraversalTaskExecutor.kt"
        self.assertEqual("22a7a66feb6a52d53b84681dab7b6c70cd822e9c", reviewed_s1[path])
        reviewed_s1[path] = "a38408df5c2779a0efc632f238bfb8c18e44f8f2"
        # R07-C compile-only repair: one call and one internal visibility adjustment.
        path = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        self.assertEqual("770092f451d8516b8aaac251135cf9ec7a65b1a6", reviewed_s1[path])
        reviewed_s1[path] = "ec018569ae4dc4f7a446380cb1e2f651686b25b0"
        path = "business/src/main/kotlin/com/freedom/features/aireply/PrivateMessagesTraversalTaskExecutor.kt"
        self.assertEqual("a38408df5c2779a0efc632f238bfb8c18e44f8f2", reviewed_s1[path])
        reviewed_s1[path] = "04f11c0f5b1ac69891478a053d6b05f60bb38d6b"
        # R07-D exact greeting visit and send receipt relocation.
        path = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        self.assertEqual("ec018569ae4dc4f7a446380cb1e2f651686b25b0", reviewed_s1[path])
        reviewed_s1[path] = "f605c1eb88f1eb97929db49a87459e2bca9530f5"
        path = "business/src/main/kotlin/com/freedom/features/aireply/ReceivedGreetingsTaskFlowController.kt"
        self.assertEqual("8cad84feb4c91d096e28e105fe6c730fe92ab228", reviewed_s1[path])
        reviewed_s1[path] = "7557397096bf6063b447f39a62a17659bd81c168"
        # R07-E exact shared read and visit retry lifecycle relocation.
        path = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        self.assertEqual("f605c1eb88f1eb97929db49a87459e2bca9530f5", reviewed_s1[path])
        reviewed_s1[path] = "26846bb806159f33ddffad506fd9ecfc9de2a2cc"
        path = "business/src/main/kotlin/com/freedom/features/aireply/ChatMessageReadCoordinator.kt"
        self.assertEqual("ac219e52e7439bde82f7c38641736c001bf6e1ba", reviewed_s1[path])
        reviewed_s1[path] = "8d00203bdb93c2e7cfb046ab8ebabf9002373058"
        # R07-E compile-only explicit Kotlin type annotations.
        path = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        self.assertEqual("26846bb806159f33ddffad506fd9ecfc9de2a2cc", reviewed_s1[path])
        reviewed_s1[path] = "ef2c4f6218f4ccfde40a1ebcef26ee5860562b06"
        # R07-F exact private completion/child and send-proof observation state relocation.
        path = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        self.assertEqual("ef2c4f6218f4ccfde40a1ebcef26ee5860562b06", reviewed_s1[path])
        reviewed_s1[path] = "87fc911f604f2f8fbfdd7516b161ff715fb6f2d3"
        path = "business/src/main/kotlin/com/freedom/features/aireply/PrivateMessagesTraversalTaskExecutor.kt"
        self.assertEqual("04f11c0f5b1ac69891478a053d6b05f60bb38d6b", reviewed_s1[path])
        reviewed_s1[path] = "1d12a483673719255862b5c512c8db9fd9219fad"
        path = "business/src/main/kotlin/com/freedom/features/aireply/ChatMessageReadCoordinator.kt"
        self.assertEqual("8d00203bdb93c2e7cfb046ab8ebabf9002373058", reviewed_s1[path])
        reviewed_s1[path] = "0f8ba84a23f83d0f62c7a757d82183c5a8b88fa7"
        # R07-G: exact paired state relocation into existing AI task ownership.
        path = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        self.assertEqual("87fc911f604f2f8fbfdd7516b161ff715fb6f2d3", reviewed_s1[path])
        reviewed_s1[path] = "d6871d72fabe6af2af018fdeb709692851260335"
        path = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyTaskOwnership.kt"
        self.assertEqual("3f303752ae0a61e308fbf8182a9811ad932656fe", reviewed_s1[path])
        reviewed_s1[path] = "85ebbdd6eab50c3085bbc9b2388581c22a531302"
        # R07-H: exact recovery observation state relocation; S0 unchanged.
        path = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        self.assertEqual("d6871d72fabe6af2af018fdeb709692851260335", reviewed_s1[path])
        reviewed_s1[path] = "7f5d99bcfccf80e2404880fcdfd5341c73a19014"
        path = "business/src/main/kotlin/com/freedom/features/aireply/AiReplySessionTraversalCoordinator.kt"
        self.assertEqual("3a44370c00672af7332e0dd660141241bcf4a8d4", reviewed_s1[path])
        reviewed_s1[path] = "b40194531fa0231cf70a176027b6259cb8e4e2ce"
        path = "business/src/main/kotlin/com/freedom/features/aireply/PageRecoveryVerificationGate.kt"
        self.assertEqual("41136af09eb89e74cc7a8ba00add1676b8f27f60", reviewed_s1[path])
        reviewed_s1[path] = "7404738452eefe21aab1bdb34f3ae60be7d035b5"
        path = "business/src/main/kotlin/com/freedom/features/aireply/MessageListCheckpointVerification.kt"
        self.assertEqual("3a58c7dc9690004f184f5c6a7ba0b61cc72a90e5", reviewed_s1[path])
        reviewed_s1[path] = "fb0f8d7449f6e102c5d9ddc48b1d4a0d5f99a456"
        path = "business/src/main/kotlin/com/freedom/features/aireply/ReceivedGreetingsCheckpointVerification.kt"
        self.assertEqual("8834d6054710aa10c7dafbbb5b6fe756737b7def", reviewed_s1[path])
        reviewed_s1[path] = "e313a29018b7a10d25b21e78fb196c24a538fe19"
        # R08-A: exact relocation of diagnostic-only draft state; S0 unchanged.
        path = "business/src/main/kotlin/com/freedom/features/aireply/ai/AiReplyDraftCoordinator.kt"
        self.assertEqual("21d90c5e10b1f4edd858c0b9fc48a932e8dfe928", reviewed_s1[path])
        reviewed_s1[path] = "db6fc22c3d0e17178191a7e945c93e36c7a90ebe"
        path = "business/src/main/kotlin/com/freedom/features/aireply/ai/AiModelCallDiagnostics.kt"
        self.assertEqual("c5f87169bd3e1550109eacb0474aa98d6e026ff2", reviewed_s1[path])
        reviewed_s1[path] = "08280b83bb964694feb8b40244b318d836bc8244"
        # R08-B: exact relocation into the existing AccountBrowse Runtime; S0 unchanged.
        path = "app/src/main/java/com/freedom/adapters/accessibility/android/AndroidAccountBrowseWorkflow.kt"
        self.assertEqual("2c35e3d96bbb595e0bf08d3c1c1257f9ef7b0da6", reviewed_s1[path])
        reviewed_s1[path] = "329e0f9abe9827248d55ef24dd2541079ca5405a"
        path = "business/src/main/kotlin/com/freedom/features/accountbrowse/AccountBrowseRuntime.kt"
        self.assertEqual("d0fa5ac24dcd1d06981853c058b3b7bd3500d8de", reviewed_s1[path])
        reviewed_s1[path] = "ce9c2c2e4efd21b72e4c450a3cbaaa316b18cc99"
        # R08-C: pure viewport evidence moves to the existing session policy; S0 unchanged.
        path = "business/src/main/kotlin/com/freedom/features/aireply/PrivateMessagesTraversalTaskExecutor.kt"
        self.assertEqual("1d12a483673719255862b5c512c8db9fd9219fad", reviewed_s1[path])
        reviewed_s1[path] = "a1fd5cff7c8ea79204658ea942b2e8e2a5048cb4"
        path = "business/src/main/kotlin/com/freedom/features/aireply/ports/ChatSessionManagementPolicy.kt"
        self.assertEqual("fb8d97a3a33e6c576cc636f7eb95b00f838d6167", reviewed_s1[path])
        reviewed_s1[path] = "bd4a945fd3c7835704e7731f7f1c862f18ff4b7f"
        # R08-D: exact relocation of Activity export presentation; S0 unchanged.
        path = "app/src/main/java/com/freedom/MainActivity.kt"
        self.assertEqual("7afbe0c4eb9f8f67f96f9833665093424948d9c2", reviewed_s1[path])
        reviewed_s1[path] = "7e4148b1006924f66b11308f394b7752279f0984"
        path = "app/src/main/java/com/freedom/ui/logs/LogRecordsDialog.kt"
        self.assertEqual("468cbf7f53b5cd88fed715847b09392d25fbabae", reviewed_s1[path])
        reviewed_s1[path] = "cc26e51c6a2fb3788359b189ca23f979e1371f4f"
        path = "app/src/main/java/com/freedom/ui/logs/LogTextFormatter.kt"
        self.assertEqual("0e61d27a625a3b71bae1d29a3f78d5cc4c6660d0", reviewed_s1[path])
        reviewed_s1[path] = "de38ba4bb7b4c1219fcf1e7b988bb84036507c92"
        # R08-E: exact relocation of diagnostic serialization; S0 unchanged.
        path = "app/src/main/java/com/freedom/data/RunDiagnosticsManager.kt"
        self.assertEqual("d44a787d7f8b9195a8e226086167573b31129b3b", reviewed_s1[path])
        reviewed_s1[path] = "8964b04c99e4bc3f0b3fe5f80108448183b4fccc"
        path = "app/src/main/java/com/freedom/data/RunDiagnosticEventJsonCodec.kt"
        self.assertEqual("4e6a6e034886e073c33e9ade293138dc5c7d52ff", reviewed_s1[path])
        reviewed_s1[path] = "62c4d85a7afc2a4e818cd6477ba4405c76315d88"
        path = "app/src/main/java/com/freedom/data/RunDiagnosticReportFormatter.kt"
        self.assertEqual("1cc1720451ebb4523a8d6d3eae1cf76e8e4b5733", reviewed_s1[path])
        reviewed_s1[path] = "9c16ec9e6c76b8ec87a2d3a470887a416f9920c3"
        # R08-F: exact relocation of the runtime-local draft history preload; S0 unchanged.
        path = "app/src/main/java/com/freedom/app/AppCompositionRoot.kt"
        self.assertEqual("357ba685dcd4acde01ac7b41eebac43207a63c2f", reviewed_s1[path])
        reviewed_s1[path] = "0aed30d8527e25c3ac9d732b194a1f9aaf145b6f"
        path = "business/src/main/kotlin/com/freedom/features/conversation/domain/contact/ContactHistoryResolver.kt"
        self.assertEqual("ebab2e333685c707cf484b8eb911c66877b76712", reviewed_s1[path])
        reviewed_s1[path] = "235214217df96e84e291d5a58256365551881275"
        # R09-D: exact verified-contact cache isolation; no S0 change.
        self.assertEqual("235214217df96e84e291d5a58256365551881275", reviewed_s1[path])
        reviewed_s1[path] = "f0609031962c7c8639ef013c81987d86656d8d94"
        # R08-G: same-package evidence extraction; exact prior source reconstructed by migration test.
        path = "business/src/main/kotlin/com/freedom/features/aireply/ports/ChatPagePort.kt"
        self.assertEqual("5e7d75815304073b585412bbcbf01f1952c680d9", reviewed_s1[path])
        reviewed_s1[path] = "e7bbace419e928f0b850c4b8175cbd9acd901076"
        path = "business/src/main/kotlin/com/freedom/features/aireply/ports/ChatPageSnapshot.kt"
        self.assertNotIn(path, reviewed_s1)
        self.assertNotIn(path, m["permanent_s0"])
        reviewed_s1[path] = "a1a904f1435e94a1b60a0d5bc6240882c9a268eb"
        # R08-H exact shared node-read fallback convergence, existing adapter layer only.
        path = "app/src/main/java/com/freedom/adapters/social/momo/MomoChatListSessionExtractor.kt"
        self.assertEqual("581a0a323522ed6e12b71fe2e1d85fb197adb18e", reviewed_s1[path])
        reviewed_s1[path] = "38213acdb5353e60329e4c02d62ca500edc959bf"
        path = "app/src/main/java/com/freedom/adapters/social/momo/MomoChatMessageReader.kt"
        self.assertEqual("1cc8714d36bcf379ee108dccb108aa988dc33fa2", reviewed_s1[path])
        reviewed_s1[path] = "2eeddb722db9e09ccd8ff0b7a141ae6973b537f1"
        path = "app/src/main/java/com/freedom/adapters/social/momo/MomoChatPageInspector.kt"
        self.assertEqual("25af913c686272851a511bf33f667f01b4431f6e", reviewed_s1[path])
        reviewed_s1[path] = "31442fe88ecc22fbf47c3dd13bf648a1508ad464"
        path = "app/src/main/java/com/freedom/adapters/social/momo/MomoNodeReadFallbacks.kt"
        self.assertNotIn(path, reviewed_s1)
        self.assertNotIn(path, m["permanent_s0"])
        reviewed_s1[path] = "df39945103fb16e193cefcdac85a5bf84162b382"
        # R09-B exact removal of the always-null legacy region refresh handle and callers.
        path = "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt"
        self.assertEqual("7f5d99bcfccf80e2404880fcdfd5341c73a19014", reviewed_s1[path])
        reviewed_s1[path] = "6f48cd1414f94402bc5332ab81895ea565865eac"
        path = "business/src/main/kotlin/com/freedom/features/aireply/MomoPageObservationCoordinator.kt"
        self.assertEqual("26ee9be133eb554f0b08bd000dd055f0164a95b8", reviewed_s1[path])
        reviewed_s1[path] = "d6e9a30f6c4094172d271dc066cf158e0d201cb0"
        # R09-B1/B2/B3: exact approved dead declarations and shared HTTP primitives.
        path = "app/src/main/java/com/freedom/adapters/accessibility/android/MonitorOverlay.kt"
        self.assertEqual("9c88ed19eddca26138fad43d6a852f8df3a1de44", reviewed_s1[path])
        reviewed_s1[path] = "1e4ff5d38f5c2b0433b81352cf9f0c8d031d6c66"
        # R09-B1 CI: restore the complete original protected overlay; B2/B3 unchanged.
        self.assertEqual("1e4ff5d38f5c2b0433b81352cf9f0c8d031d6c66", reviewed_s1[path])
        reviewed_s1[path] = "9c88ed19eddca26138fad43d6a852f8df3a1de44"
        path = "app/src/main/java/com/freedom/application/ports/MonitorDataPorts.kt"
        self.assertEqual("509ea931ee65ee7994515aaff785d02ce7ff4102", reviewed_s1[path])
        reviewed_s1[path] = "93624f30c8026b53eefba63a3591fcf4e959c71a"
        path = "app/src/main/java/com/freedom/adapters/ai/DeepSeekAiModelTransport.kt"
        self.assertEqual("078a09b43ad3268983c140501f91b6cbeb727291", reviewed_s1[path])
        reviewed_s1[path] = "8af8c4772b2415924e64d63cdd47a5e37bb5dea8"
        path = "app/src/main/java/com/freedom/adapters/ai/OpenAiCompatibleAiModelTransport.kt"
        self.assertEqual("9007ab686f11b4717347706bed5675858e13a565", reviewed_s1[path])
        reviewed_s1[path] = "70e73359219880554132f75f193749ac9d81288b"
        path = "app/src/main/java/com/freedom/adapters/ai/AiHttpTransportSupport.kt"
        self.assertNotIn(path, reviewed_s1)
        self.assertNotIn(path, m["permanent_s0"])
        reviewed_s1[path] = "4f554b193371269082187a5fc2bf7744c86effeb"
        # D01-B: authorized exact retirement of the independent node ZIP; S0 unchanged.
        path = "app/src/main/java/com/freedom/MainActivity.kt"
        self.assertEqual("7e4148b1006924f66b11308f394b7752279f0984", reviewed_s1[path])
        reviewed_s1[path] = "94a8c122f60d52f24d59b4edb96d212a7d6a295d"
        path = "app/src/main/java/com/freedom/adapters/accessibility/diagnostics/LatestAccessibilityNodeDump.kt"
        self.assertEqual("0373e7e20e2d921aebb2559fe910a6c7aed22c67", reviewed_s1[path])
        reviewed_s1[path] = "2d636faa98ed11fdecae133692ab3b4ff720905e"
        # D01-C: exact approved export-range changes; original S0 and manifests unchanged.
        path = "app/src/main/java/com/freedom/MainActivity.kt"
        self.assertEqual("94a8c122f60d52f24d59b4edb96d212a7d6a295d", reviewed_s1[path])
        reviewed_s1[path] = "099ca52fb0d6dcf1ae9d394fa624725f5d233a3c"
        path = "app/src/main/java/com/freedom/ui/logs/SessionSampleArchiveManager.kt"
        self.assertEqual("7840a6f0f279bd4b6f33bc6814c6e053eed059ae", reviewed_s1[path])
        reviewed_s1[path] = "c1527cfb178dffd2b429924f0a245cb6327edde3"
        # D01-D1: retire only the unused old batch writer.
        self.assertEqual("c1527cfb178dffd2b429924f0a245cb6327edde3", reviewed_s1[path])
        reviewed_s1[path] = "f64aa840ffb36e8ae9a679af9bbcb2af7fc1efe5"
        # D01-D2: explicitly authorized retirement of four S1 legacy Activity inspector files.
        # Preserve the original manifest, verify the previous pins and require exact absence.
        for path, previous in {
            "app/src/main/java/com/freedom/application/ports/NodeCapturePresentationPort.kt": "dcea2c8aefabbd712435273a9262fcd51ec75f2d",
            "app/src/main/java/com/freedom/ui/logs/NodeInspectorBoundsMap.kt": "ab0dff47ab04ea956eede8d2ba9345177f577629",
            "app/src/main/java/com/freedom/ui/logs/NodeInspectorDialog.kt": "4ed1964e5f932df8ce3a02c72821e7e801f0d648",
            "app/src/main/java/com/freedom/ui/logs/NodeInspectorTextFormatter.kt": "a6c7dbb92e20257fc41ad774ea6a4519a8d7b631",
        }.items():
            self.assertNotIn(path, m["permanent_s0"])
            self.assertEqual(previous, reviewed_s1[path])
            self.assertNotIn(path, actual)
            del reviewed_s1[path]
        # D01-D3: user-authorized exact node-only S0 migration. Original manifest remains immutable.
        reviewed_s0 = dict(m["permanent_s0"])
        path = "app/src/main/java/com/freedom/accessibility/FreedomAccessibilityService.kt"
        self.assertEqual("2ee39d722c21947e1a73305ec8559e1f0226cdc8", reviewed_s0[path])
        reviewed_s0[path] = "22d1c7743405d93be4f89013c927bc6f74ba5c0f"
        for path, (previous, current) in {
            "app/src/main/java/com/freedom/adapters/android/MonitorActions.kt": ("7178c1ab450d2f907654ca99b18074380b85d4ce", "33ba225388dd5db5cfc82fcbec2cb8d056c27ce9"),
            "app/src/main/java/com/freedom/app/AppCompositionRoot.kt": ("0aed30d8527e25c3ac9d732b194a1f9aaf145b6f", "2611f7d457dbff02c2c4aef116714b86dfa8c7ef"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt": ("e92cb4a3348146fa055fd3aa2b6abda2dac80824", "8af64ca8d467e4d1eea9e8b2a7cdd411b2cee95f"),
            "app/src/main/java/com/freedom/application/monitor/AccessibilityTreePreviewUseCase.kt": ("0ae9544e71ac944c2090b643ea755ddfedfe6f27", "ea7326f8099a31a976ead6904155fe63f37fc3e7"),
        }.items():
            self.assertNotIn(path, reviewed_s0)
            self.assertEqual(previous, reviewed_s1[path])
            reviewed_s1[path] = current
        path = "app/src/main/java/com/freedom/adapters/accessibility/diagnostics/LatestAccessibilityNodeDump.kt"
        self.assertNotIn(path, reviewed_s0)
        self.assertEqual("2d636faa98ed11fdecae133692ab3b4ff720905e", reviewed_s1[path])
        self.assertNotIn(path, actual)
        del reviewed_s1[path]
        # R10-A: exact authorized component-driven child evidence migration.
        for path, (previous, current) in {
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt": ("8af64ca8d467e4d1eea9e8b2a7cdd411b2cee95f", "5341a89da104101fe1430c0f6ba5477d94c048c7"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoInterceptionTransactionController.kt": ("cdf761e0f4a221fc289d0621bbd309900e84cc9e", "5ff5a8e2e2dc52f9ed2d0572e6a9b01fdda152d4"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoInterceptionRecoveryPolicy.kt": ("1dea6b1c70463992922a6b76b3e9934bb12299e5", "90bbedf6e20a77756a9eb40518c35744aa27c137"),
        }.items():
            self.assertNotIn(path, reviewed_s0)
            self.assertEqual(previous, reviewed_s1[path])
            reviewed_s1[path] = current
        # R10-B: exact anomaly-only diagnostic evidence and observation wiring.
        for path, (previous, current) in {
            "app/src/main/java/com/freedom/application/ports/RunDiagnosticsPort.kt": ("54be6c66cd020f4ea3a6a18b9c75210d464ed98e", "6acced4f474ccdd656037baa1ca3dd7034ac8991"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoPrivateFollowUpController.kt": ("14c07c5bcfc97bbefd617ad68dc1d04a1d7f391d", "432ed69027cf36bfac1388bd780c1a348570a00a"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt": ("5341a89da104101fe1430c0f6ba5477d94c048c7", "9234f23e0b5b1409999fb1c3acc352a6464d40cf"),
            "app/src/main/java/com/freedom/app/AppCompositionRoot.kt": ("2611f7d457dbff02c2c4aef116714b86dfa8c7ef", "155a3dfd1446806f43cc0c549305e0f5a86108d8"),
            "app/src/main/java/com/freedom/data/RunDiagnosticsManager.kt": ("8964b04c99e4bc3f0b3fe5f80108448183b4fccc", "02fd54b52c18a9b0aae0cb0b4f31b6bdd6f65ba4"),
            "app/src/main/java/com/freedom/data/RunIncidentEvidenceStore.kt": ("720b768ae07581657b3fb55a8b0c0a1035a839d4", "ac00434a0e5c7aef4cad64ea35af2d41074248a1"),
            "app/src/main/java/com/freedom/data/RunIncidentHistoryStore.kt": ("5cba70974c3deb7d92d4890d11b66cc4c5cc3e44", "83a26b804230c880149734b509307ee7931d96e2"),
        }.items():
            self.assertNotIn(path, reviewed_s0)
            self.assertEqual(previous, reviewed_s1[path])
            reviewed_s1[path] = current
        # R10-B CI correction: reuse the route owner's observation result.
        for path, (previous, current) in {
            "app/src/main/java/com/freedom/app/AppCompositionRoot.kt": ("155a3dfd1446806f43cc0c549305e0f5a86108d8", "a840f96dd596bb45bdfa979bd4e155362de245d3"),
            "app/src/main/java/com/freedom/application/runtime/RunSessionCoordinator.kt": ("a01cf47c5301a113b058f032a8a62e7409a65cb9", "7c196f8482829d9355fd3bca90a1e32922705b04"),
        }.items():
            self.assertNotIn(path, reviewed_s0)
            self.assertEqual(previous, reviewed_s1[path])
            reviewed_s1[path] = current
        # R11-A: exact known system-entry label addition; no traversal changes.
        path = "app/src/main/java/com/freedom/adapters/social/momo/MomoChatListSessionPolicy.kt"
        self.assertNotIn(path, reviewed_s0)
        self.assertEqual("491b4e888cc045b2c170b48b16b11924682a1663", reviewed_s1[path])
        reviewed_s1[path] = "d680b3b6d3cd3f4e90cc76336ab35fef2e7d8b6b"
        source = (ROOT / path).read_text(encoding="utf-8")
        self.assertEqual(1, source.count("        \"超级抢车位\",\n        \"动态加热\"\n    )"))
        self.assertEqual("491b4e888cc045b2c170b48b16b11924682a1663", git_blob(source.replace("        \"超级抢车位\",\n        \"动态加热\"\n    )", "        \"超级抢车位\"\n    )", 1).encode("utf-8")))
        # R11-B: exact authorized diagnostic severity and incident-admission correction.
        for path, (previous, current) in {
            "core/src/main/kotlin/com/freedom/core/logging/RunLogBudgetPolicy.kt": ("5ccd71b3ba6d8c3001d14d4da4bfa6470b44be23", "3b603612443eed6f1c7a6dca237e937e056b7e45"),
            "core/src/main/kotlin/com/freedom/core/logging/RunIncidentEvidencePolicy.kt": ("d124ae9770150b83be3e72108e0c4c471dd2e690", "f7203d8adcce95d98e7755b03cfa1870f6b9df67"),
        }.items():
            self.assertNotIn(path, reviewed_s0)
            self.assertEqual(previous, reviewed_s1[path])
            reviewed_s1[path] = current
        # D01-F: exact user-authorized UI-only convergence; no change to S0 or original manifests.
        for path, (previous, current) in {
            "app/src/main/java/com/freedom/MainActivity.kt": ("099ca52fb0d6dcf1ae9d394fa624725f5d233a3c", "775008a3cc80927a913e569aa438c8e038dbad59"),
            "app/src/main/java/com/freedom/ui/logs/LogRecordsDialog.kt": ("cc26e51c6a2fb3788359b189ca23f979e1371f4f", "468cbf7f53b5cd88fed715847b09392d25fbabae"),
        }.items():
            self.assertNotIn(path, reviewed_s0)
            self.assertEqual(previous, reviewed_s1[path])
            reviewed_s1[path] = current
        # R11 CI: fix the normal-startup producer classification, not the original gate.
        path = "core/src/main/kotlin/com/freedom/core/logging/RunLogBudgetPolicy.kt"
        self.assertNotIn(path, reviewed_s0)
        self.assertEqual("3b603612443eed6f1c7a6dca237e937e056b7e45", reviewed_s1[path])
        reviewed_s1[path] = "20887848ccfe9a0741eedb8fdfa9648086e43ece"
        source = (ROOT / path).read_text(encoding="utf-8")
        # M01-F: verify the exact live source and reverse only the approved insertion.
        self.assertEqual("fad6c0787d96293c5792583766d03402fbcf4dd3", git_blob(source.encode("utf-8")))
        avatar_retry_observation = "        // M01-F: this exact adapter branch returns RETRY_LATER and releases the avatar\n        // transaction for a fresh observation. It is not a terminal capture fault.\n        // Do not suppress any appended exception, timeout, or explicit producer severity.\n        if (body == \"AI 联系人身份采集失败：LEFT_AVATAR_TARGET_INVALID；不可见或边界为空\") return true\n"
        self.assertEqual(1, source.count(avatar_retry_observation))
        source = source.replace(avatar_retry_observation, "", 1)
        self.assertEqual("cad41fa48a994af321b98bc4272d2beda5e6887a", git_blob(source.encode("utf-8")))
        # R11 second CI fix: exact relocation before the generic keyword scan.
        self.assertEqual("20887848ccfe9a0741eedb8fdfa9648086e43ece", reviewed_s1[path])
        reviewed_s1[path] = "44f8dbf3b1a36ad7db09fd0f043882947b22946e"
        # Prior approved diagnostic fix: replay its exact insertion before the historical R11 checks.
        diagnostic_progress = "        // An accepted legacy progress record carries the original UNKNOWN reason as\n        // checkpoint metadata. The structured recovery manager owns the actual incident.\n        // Match only the observed progress transitions, never rejected/unknown openings.\n        val recoveryProgress = Regex(\"\"\"^recoveryType=recovery_event; outcome=(CheckpointLoaded|VerificationStarted|VerificationSample|ResumeRequested|ResumeCompleted); taskId=[A-Za-z0-9_.:-]+; routeId=[A-Za-z0-9_.:-]+; runGeneration=\\d+; checkpointId=[A-Za-z0-9_.:-]+; observationGeneration=\\d+; unknownReason=(GESTURE_SCROLL_CANCELLED|EMPTY_SNAPSHOT); stateBefore=([A-Z]+); stateAfter=([A-Z]+); accepted=true$\"\"\").matchEntire(body)\n        if (recoveryProgress != null) {\n            val (outcome, _, before, after) = recoveryProgress.destructured\n            if (when (outcome) {\n                \"CheckpointLoaded\" -> before == \"ACTIVE\" && after == \"RECOVERING\"\n                \"VerificationStarted\" -> before == \"RECOVERING\" && after == \"VERIFYING\"\n                \"VerificationSample\" -> before == \"VERIFYING\" && after == \"VERIFYING\"\n                \"ResumeRequested\" -> before == \"VERIFYING\" && after == \"RESUMING\"\n                \"ResumeCompleted\" -> before == \"RESUMING\" && after == \"ACTIVE\"\n                else -> false\n            }) return true\n        }\n\n"
        self.assertEqual(1, source.count(diagnostic_progress))
        source = source.replace(diagnostic_progress, "", 1)
        self.assertEqual("44f8dbf3b1a36ad7db09fd0f043882947b22946e", git_blob(source.encode("utf-8")))
        current_startup = "        // Recognize the exact success producer before scanning free-form failure keywords.\n        // The directory is metadata, not an outcome; a suffix is not a directory.\n        val startupPrefix = \"AI Reply 完整模型链路已启动：普通聊天按底部至顶部扫描；进入会话读取消息、调用模型并自动发送；样本目录=\"\n        if (body.startsWith(startupPrefix)) {\n            val directory = body.substring(startupPrefix.length)\n            return directory.startsWith(\"/\") && directory.length > 1 &&\n                directory.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' ||\n                    it == '/' || it == '_' || it == '.' || it == '-' }\n        }\n\n"
        historical_startup = "        // This producer emits a fixed success sentence followed by a directory, not a\n        // free-form failure reason. Validate the directory separately; never allow suffixes.\n        val startupPrefix = \"AI Reply 完整模型链路已启动：普通聊天按底部至顶部扫描；进入会话读取消息、调用模型并自动发送；样本目录=\"\n        if (body.startsWith(startupPrefix)) {\n            val directory = body.substring(startupPrefix.length)\n            if (directory.startsWith(\"/\") && directory.length > 1 &&\n                directory.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' ||\n                    it == '/' || it == '_' || it == '.' || it == '-' }) return true\n        }\n\n"
        self.assertEqual(1, source.count(current_startup))
        self.assertEqual(1, source.count("        val readiness = Regex"))
        source = source.replace(current_startup, "", 1).replace("        val readiness = Regex", historical_startup + "        val readiness = Regex", 1)
        self.assertEqual("20887848ccfe9a0741eedb8fdfa9648086e43ece", git_blob(source.encode("utf-8")))
        self.assertEqual(1, source.count("        // This producer emits a fixed success sentence followed by a directory, not a\n        // free-form failure reason. Validate the directory separately; never allow suffixes.\n        val startupPrefix = \"AI Reply 完整模型链路已启动：普通聊天按底部至顶部扫描；进入会话读取消息、调用模型并自动发送；样本目录=\"\n        if (body.startsWith(startupPrefix)) {\n            val directory = body.substring(startupPrefix.length)\n            if (directory.startsWith(\"/\") && directory.length > 1 &&\n                directory.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' ||\n                    it == '/' || it == '_' || it == '.' || it == '-' }) return true\n        }"))
        self.assertEqual("3b603612443eed6f1c7a6dca237e937e056b7e45", git_blob(source.replace("        // This producer emits a fixed success sentence followed by a directory, not a\n        // free-form failure reason. Validate the directory separately; never allow suffixes.\n        val startupPrefix = \"AI Reply 完整模型链路已启动：普通聊天按底部至顶部扫描；进入会话读取消息、调用模型并自动发送；样本目录=\"\n        if (body.startsWith(startupPrefix)) {\n            val directory = body.substring(startupPrefix.length)\n            if (directory.startsWith(\"/\") && directory.length > 1 &&\n                directory.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' ||\n                    it == '/' || it == '_' || it == '.' || it == '-' }) return true\n        }", "        if (Regex(\"\"\"^AI Reply 完整模型链路已启动：普通聊天按底部至顶部扫描；进入会话读取消息、调用模型并自动发送；样本目录=[A-Za-z0-9/_.-]+$\"\"\").matches(body)) return true", 1).encode("utf-8")))
        # Register prior authorized diagnostic changes and M01-A exact production blobs.
        # No source paths exempted, no original manifest regenerated and no S0 changes.
        for path, (previous, current) in {
            "core/src/main/kotlin/com/freedom/core/logging/RunLogBudgetPolicy.kt": ("44f8dbf3b1a36ad7db09fd0f043882947b22946e", "cad41fa48a994af321b98bc4272d2beda5e6887a"),
            "app/src/main/java/com/freedom/ocr/OcrPluginDiagnosticChannel.kt": ("525e2f64793fd5ce0900bf73e56b1d6bdf0270c3", "d6be5c59a9329edfedc92dec288e58d9062a6a6a"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoChatMessageReader.kt": ("2eeddb722db9e09ccd8ff0b7a141ae6973b537f1", "5058c2c0e5e441b00b394b8706e60369c08b8ce4"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoChatRowCandidatePolicy.kt": ("552bcc01113087fec637240586a170609b24edda", "c4263dcc932c392b767e0d751c924bc706beda16"),
            "business/src/main/kotlin/com/freedom/features/aireply/domain/message/ChatMessage.kt": ("25cbf806985863a2b9b2771791d3fb80a5f96990", "887d70c4a1488c93506ff1c5380d2552a6a5e355"),
        }.items():
            self.assertNotIn(path, reviewed_s0)
            self.assertEqual(previous, reviewed_s1[path])
            reviewed_s1[path] = current
        # M01-B: exact effective-sequence migration, with physical send proof unchanged.
        for path, (previous, current) in {
            "app/src/main/java/com/freedom/adapters/social/momo/MomoChatMessageReader.kt": ("5058c2c0e5e441b00b394b8706e60369c08b8ce4", "daa724cee3e3e64e8384f19b60bafa531df75cb5"),
            "business/src/main/kotlin/com/freedom/features/aireply/domain/message/ChatMessage.kt": ("887d70c4a1488c93506ff1c5380d2552a6a5e355", "674e9feddcbe9d4d60778d83b0829f24ed3a6281"),
            "business/src/main/kotlin/com/freedom/features/aireply/ai/VisibleDraftContext.kt": ("efb12fcc23edb31ecf0d46125b343dc2e273b7ba", "7b54431dfd2991d72fe429b7f43e23eee20fa9db"),
            "business/src/main/kotlin/com/freedom/features/aireply/ai/AiSafeConversationText.kt": ("e6ec335e48b334fc529ccc1b9faaa6d6df1db836", "f47446bea85e655691bc17d4228aadc6bab3dcf1"),
        }.items():
            self.assertNotIn(path, reviewed_s0)
            self.assertEqual(previous, reviewed_s1[path])
            reviewed_s1[path] = current
        # M01-C: exact draft admission and recovery diagnostics, no physical send-proof change.
        for path, (previous, current) in {
            "business/src/main/kotlin/com/freedom/features/aireply/ai/VisibleDraftContext.kt": ("7b54431dfd2991d72fe429b7f43e23eee20fa9db", "5fb688bde2b959698ecf4a0d9eb02be09473fe3c"),
            "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt": ("6f48cd1414f94402bc5332ab81895ea565865eac", "d3c90ccc1b1acb248a6854428fda026102753a8b"),
        }.items():
            self.assertNotIn(path, reviewed_s0)
            self.assertEqual(previous, reviewed_s1[path])
            reviewed_s1[path] = current
        # M02: opt-in private inbox identity reuse, exact production blobs only.
        for path, (previous, current) in {
            "business/src/main/kotlin/com/freedom/features/conversation/domain/contact/ContactIdentity.kt": ("e7effc97e5c35fa90804b072bd492fc4c0609f70", "2c48d95e4654dfcb949c1e18e47a551970c36650"),
            "business/src/main/kotlin/com/freedom/features/conversation/domain/contact/ContactIdentityManager.kt": ("9b8dc5c465bf2c336c8b8d68f98e852d47834eb2", "7bc64ad3952220596bb27fe3a7a4e3d58baf1060"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt": ("9234f23e0b5b1409999fb1c3acc352a6464d40cf", "e74e5858460f4179a01a80a5c249708ca66c29d8"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapterComponents.kt": ("808407dd637949c040408ba5101e0849d7075cf2", "f38b3ac6d5fe5edf527f90a458723627127fa5a6"),
        }.items():
            self.assertNotIn(path, reviewed_s0)
            self.assertEqual(previous, reviewed_s1[path])
            reviewed_s1[path] = current
        # M01-D: exact reviewed native auxiliary feed classifier, no reader/send changes.
        path = "app/src/main/java/com/freedom/adapters/social/momo/MomoChatRowCandidatePolicy.kt"
        self.assertNotIn(path, reviewed_s0)
        self.assertEqual("c4263dcc932c392b767e0d751c924bc706beda16", reviewed_s1[path])
        reviewed_s1[path] = "d7bbecd44ae657714efd4e28cec1429290c47288"
        # M01-D2-A: exact positive ownership and payload admission; no send-proof migration.
        for path, (previous, current) in {
            "app/src/main/java/com/freedom/adapters/social/momo/MomoChatRowCandidatePolicy.kt": ("d7bbecd44ae657714efd4e28cec1429290c47288", "97e417a5aee70343ff327226708fe34dcbc974ec"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoChatMessageReader.kt": ("daa724cee3e3e64e8384f19b60bafa531df75cb5", "05c85f7a7ca264e442dfaa705a4e76408c3f8922"),
            "business/src/main/kotlin/com/freedom/features/aireply/domain/message/ChatMessage.kt": ("674e9feddcbe9d4d60778d83b0829f24ed3a6281", "91af953813f8cb79f15ba380ddb5cfd48e5b4f3a"),
        }.items():
            self.assertNotIn(path, reviewed_s0)
            self.assertEqual(previous, reviewed_s1[path])
            reviewed_s1[path] = current
        # M01-D2-B: exact independent real-message sequence, separate observation coverage.
        path = "business/src/main/kotlin/com/freedom/features/aireply/domain/message/ChatMessage.kt"
        self.assertNotIn(path, reviewed_s0)
        self.assertEqual("91af953813f8cb79f15ba380ddb5cfd48e5b4f3a", reviewed_s1[path])
        reviewed_s1[path] = "2cb5a35fa4d79a38ed687e4b2b40e28b80ff046a"
        # M01-D2-C: remove auxiliary subtype recognizers; reuse confirmed-row ownership at storage.
        for path, (previous, current) in {
            "app/src/main/java/com/freedom/adapters/social/momo/MomoChatRowCandidatePolicy.kt": ("97e417a5aee70343ff327226708fe34dcbc974ec", "96867c0facbeb7a4320a84e608d548489a522a2a"),
            "business/src/main/kotlin/com/freedom/features/aireply/domain/message/ChatMessage.kt": ("2cb5a35fa4d79a38ed687e4b2b40e28b80ff046a", "15e3b41b51ead85a82a3e7e6fd875b899f6c1ed4"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt": ("e74e5858460f4179a01a80a5c249708ca66c29d8", "92ab53265a42ee556c1e8715a1b91bb12b44d93a"),
            "business/src/main/kotlin/com/freedom/features/aireply/domain/message/ChatMessageObservationIndex.kt": ("51e035debbe11de7615168263ca7372e7218e809", "377d12300e31f9cd909a51484f0b6ac43da296c9"),
        }.items():
            self.assertNotIn(path, reviewed_s0)
            self.assertEqual(previous, reviewed_s1[path])
            reviewed_s1[path] = current
        # M01-E: one unread-detail search; keep the historical inventory intact.
        for path, (previous, current) in {
            "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt": ("d3c90ccc1b1acb248a6854428fda026102753a8b", "49d4fba701b5d90e04a6495d204f4a17eada7e86"),
            "business/src/main/kotlin/com/freedom/features/aireply/ChatMessageReadCoordinator.kt": ("0f8ba84a23f83d0f62c7a757d82183c5a8b88fa7", "372c87e65518eb01d8628a5b34651da0e5e33b4b"),
            "business/src/main/kotlin/com/freedom/features/aireply/ports/ChatSessionManagementPort.kt": ("b05ef89627f76af47992aa81059ea8e2b01cc897", "db78c60e258950f70689c9aa4ce0161dfb47993b"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt": ("92ab53265a42ee556c1e8715a1b91bb12b44d93a", "55f778d24ed6a4878416d4638c9e0496bc9e394c"),
        }.items():
            self.assertNotIn(path, reviewed_s0)
            self.assertEqual(previous, reviewed_s1[path])
            reviewed_s1[path] = current
        path = "business/src/main/kotlin/com/freedom/features/aireply/PrivateDetailMessageSearchPolicy.kt"
        self.assertNotIn(path, reviewed_s0)
        self.assertNotIn(path, reviewed_s1)
        reviewed_s1[path] = "a3f50c566b301499abf424d1dba9e09a4c09bdff"
        # M01-F: exact diagnostic-only classification; no source exemptions.
        path = "core/src/main/kotlin/com/freedom/core/logging/RunLogBudgetPolicy.kt"
        self.assertNotIn(path, reviewed_s0)
        self.assertEqual("cad41fa48a994af321b98bc4272d2beda5e6887a", reviewed_s1[path])
        reviewed_s1[path] = "fad6c0787d96293c5792583766d03402fbcf4dd3"
        # M01-E2: exact source pins for the authorized recovery search preparation.
        for path, (previous, current) in {
            "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt": ("49d4fba701b5d90e04a6495d204f4a17eada7e86", "44bf93021c4cfce698797d05376c8e47e9e4b341"),
            "business/src/main/kotlin/com/freedom/features/aireply/ChatMessageReadCoordinator.kt": ("372c87e65518eb01d8628a5b34651da0e5e33b4b", "51b6968f771a90e054803d3a9610d4523762a4ca"),
        }.items():
            self.assertNotIn(path, reviewed_s0)
            self.assertEqual(previous, reviewed_s1[path])
            reviewed_s1[path] = current
        # L09: exact approved entry-direction repair; all earlier source pins retained.
        for path, (previous, current) in {
            "app/src/main/java/com/freedom/adapters/social/momo/MomoReceivedGreetingsEntryPositionMemory.kt": ("356ae4d8defcb009c9c4c34f08ac10ac31477040", "239198300ed50d3bbe24aa1f5ff2dbe098fdecae"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoReceivedGreetingsEntrySearchController.kt": ("45683b9237ef35a3ab7c767fb646f814f2ee3629", "d41d70af4fd507dec8f82e4404699c5c10c9467f"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt": ("55f778d24ed6a4878416d4638c9e0496bc9e394c", "5440fe5cad77651ad69cd2c4165a08f4639b24d0"),
        }.items():
            self.assertNotIn(path, reviewed_s0)
            self.assertEqual(previous, reviewed_s1[path])
            reviewed_s1[path] = current
        # L09-B: reviewed entry transaction changes only; preserve exact earlier pins.
        for path, (previous, current) in {
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt": ("5440fe5cad77651ad69cd2c4165a08f4639b24d0", "570c7cbf49c880c5c603dc90d2bfa96ec08965af"),
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSayHiNavigationFlowController.kt": ("a879a36bc84e4a7533a2ada6987c88494d023d21", "9f8b980a6244c0066f9d0b7746fa89b50e48466a"),
            "business/src/main/kotlin/com/freedom/features/aireply/ports/ChatPagePort.kt": ("e7bbace419e928f0b850c4b8175cbd9acd901076", "a563ca21d434f897c7cdd9ac5ec5270f7338919e"),
            "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt": ("44bf93021c4cfce698797d05376c8e47e9e4b341", "5082f3e5dbecb49cf46abd01759869c11c7c0ae0"),
        }.items():
            self.assertNotIn(path, reviewed_s0)
            self.assertEqual(previous, reviewed_s1[path])
            reviewed_s1[path] = current
        # OCR binding lifecycle repair: pin the exact reviewed host implementation.
        # The original manifest, S0 and all other S1 pins remain unchanged.
        path = "app/src/main/java/com/freedom/ocr/OcrPluginHost.kt"
        self.assertNotIn(path, reviewed_s0)
        self.assertEqual("e5aa87f79d66080baba9956bc5ac2eed0f5e84b6", reviewed_s1[path])
        reviewed_s1[path] = "10b7e9aaf10245cbd58ddd2a79d9881c36ab84ac"
        # L10-A: exact private traversal evidence fix; original manifests and all prior pins remain.
        path = "business/src/main/kotlin/com/freedom/features/aireply/PrivateMessagesTraversalTaskExecutor.kt"
        self.assertNotIn(path, reviewed_s0)
        self.assertEqual("a1fd5cff7c8ea79204658ea942b2e8e2a5048cb4", reviewed_s1[path])
        reviewed_s1[path] = "a28a33cd55188a5bcd9eec719ca173c5ce57d9d2"
        # L10-B: exact card navigation continuation, no S0 or earlier pin removed.
        for path, (previous, current) in {
            "app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt": ("570c7cbf49c880c5c603dc90d2bfa96ec08965af", "4f03dfde2e09af2fb149cbaf988581605d519615"),
            "business/src/main/kotlin/com/freedom/features/aireply/ports/ChatPagePort.kt": ("a563ca21d434f897c7cdd9ac5ec5270f7338919e", "a3b2f92fa9037648e625c5d1e001a126603a4419"),
            "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt": ("5082f3e5dbecb49cf46abd01759869c11c7c0ae0", "09641c9b112fad4174f25db8a46bb0e703032cc0"),
        }.items():
            self.assertNotIn(path, reviewed_s0)
            self.assertEqual(previous, reviewed_s1[path])
            reviewed_s1[path] = current
        # L10-C: exact quota and runtime continuation, preserve all prior pins.
        for path, (previous, current) in {
            "business/src/main/kotlin/com/freedom/features/aireply/AiReplyTaskOwnership.kt": ("85ebbdd6eab50c3085bbc9b2388581c22a531302", "b0c48012c0d3020b1fac02931e6f0757a84cb6ca"),
            "business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt": ("09641c9b112fad4174f25db8a46bb0e703032cc0", "8ca4a7faca5f477558854f37aa9253ed9b32057f"),
        }.items():
            self.assertNotIn(path, reviewed_s0)
            self.assertEqual(previous, reviewed_s1[path])
            reviewed_s1[path] = current
        # AI-OBS D01-B1: retain every historical pin; advance only the two
        # reviewed schema files with exact expected predecessor blobs.
        path = "app/src/main/java/com/freedom/data/RunDiagnosticEventJsonCodec.kt"
        self.assertEqual("62c4d85a7afc2a4e818cd6477ba4405c76315d88", reviewed_s1[path])
        reviewed_s1[path] = "9e4d4c49d47295442956b206010327c3d5db234c"
        path = "core/src/main/kotlin/com/freedom/core/logging/RunDiagnosticsModels.kt"
        self.assertEqual("6834ad927bea816fdadcf8db684af2e25f463b85", reviewed_s1[path])
        reviewed_s1[path] = "9594561053c79f362fbb1911592ee0c084eb0b32"
        # AI-OBS D01-B2: typed ingestion converges inside the existing
        # diagnostics owner; pin the exact predecessor and reviewed successor.
        path = "app/src/main/java/com/freedom/data/RunDiagnosticsManager.kt"
        self.assertEqual("02fd54b52c18a9b0aae0cb0b4f31b6bdd6f65ba4", reviewed_s1[path])
        reviewed_s1[path] = "f9d77c248ba6b47a66c4d4214e333fe2108cf959"
        # AI-OBS D02: evidence-only additions; preserve original S0/S1,
        # owner, historical classifications, and explicit source predecessor pins.
        for path, previous, successor in (
            ("app/src/main/java/com/freedom/data/RunDiagnosticsManager.kt",
             "f9d77c248ba6b47a66c4d4214e333fe2108cf959",
             "f8376eef53603ac9e817ebdc4d4dd1b2ed23e323"),
            ("app/src/main/java/com/freedom/data/RunIncidentEvidenceStore.kt",
             "ac00434a0e5c7aef4cad64ea35af2d41074248a1",
             "e8eb9c3348e7d534e42c562d3c0edb7e9ea60941"),
        ):
            self.assertNotIn(path, reviewed_s0)
            self.assertEqual(previous, reviewed_s1[path])
            reviewed_s1[path] = successor
        for path, digest in {
            "core/src/main/kotlin/com/freedom/core/logging/RunIncidentClassificationPolicy.kt":
                "2f1c2a655119fb74e652f2e489db23651e2a3d79",
            "app/src/main/java/com/freedom/data/RunIncidentAiExport.kt":
                "e35674d9a5cc1fae0cdcf1c1799677c32c36b6b1",
        }.items():
            self.assertNotIn(path, reviewed_s0)
            self.assertNotIn(path, reviewed_s1)
            reviewed_s1[path] = digest
        # D02-R1..R6: all eight exact source predecessors and approved
        # successors; frozen S0 and every earlier migration pin remain required.
        for path, predecessor, successor in [["core/src/main/kotlin/com/freedom/core/logging/RunIncidentClassificationPolicy.kt","2f1c2a655119fb74e652f2e489db23651e2a3d79","e8dc0c23e61387129d95c63701ec01b393717104"],["app/src/main/java/com/freedom/data/RunIncidentEvidenceStore.kt","e8eb9c3348e7d534e42c562d3c0edb7e9ea60941","81982f3475af8d2514b0cd6a15769d105ddc1e7f"],["app/src/main/java/com/freedom/data/RunDiagnosticsManager.kt","f8376eef53603ac9e817ebdc4d4dd1b2ed23e323","a1ea06a265f43c8154ae36fbd94cc5f8763088d8"],["app/src/main/java/com/freedom/data/RunIncidentAiExport.kt","e35674d9a5cc1fae0cdcf1c1799677c32c36b6b1","ed37810bd3ea8ea6ad2ce92fe63a849f02f43d48"],["app/src/main/java/com/freedom/adapters/social/momo/MomoChatMessageOcrProcessor.kt","a2747a151cca6a3a4d432c996cefd1882a68d17b","852867b5089e81de3945848aeca7b50d7606b3b4"],["app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapterComponents.kt","f38b3ac6d5fe5edf527f90a458723627127fa5a6","d86c1d1e5508f4d7a11cbe61dbfd372365e53cd2"],["app/src/main/java/com/freedom/adapters/social/momo/MomoSocialAdapter.kt","4f03dfde2e09af2fb149cbaf988581605d519615","0ce1898286a8d4c3de566edcbfcb0c1eb9b52f6f"],["business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt","8ca4a7faca5f477558854f37aa9253ed9b32057f","506727fa7aa4f15d70b16bf9b126cb5fa9a173d7"]]:
            self.assertNotIn(path, reviewed_s0)
            self.assertEqual(predecessor, reviewed_s1[path])
            reviewed_s1[path] = successor
        # D02-R follow-up: exact successor for codec-budget-safe decision evidence.
        for path, predecessor, successor in (
            ("app/src/main/java/com/freedom/data/RunIncidentAiExport.kt",
             "ed37810bd3ea8ea6ad2ce92fe63a849f02f43d48",
             "a218d68b2203a5a4b3279dc8ecefe1dcf25444eb"),
            ("business/src/main/kotlin/com/freedom/features/aireply/AiReplyObservationRuntime.kt",
             "506727fa7aa4f15d70b16bf9b126cb5fa9a173d7",
             "c4fc2b356c466de4713e457dda66908983c74f15"),
        ):
            self.assertNotIn(path, reviewed_s0)
            self.assertEqual(predecessor, reviewed_s1[path])
            reviewed_s1[path] = successor
        # D02-R JVM regressions exercise the real JSON implementation instead of Android stubs.
        path = "app/build.gradle.kts"
        self.assertNotIn(path, reviewed_s0)
        self.assertEqual("f4429c6b4636875653fa0bc9abc00a5bfef6c451", reviewed_s1[path])
        reviewed_s1[path] = "df8f1e99c47c400da7075de293064b256bf40f1f"
        path = "app/src/main/java/com/freedom/data/RunIncidentAiExport.kt"
        self.assertNotIn(path, reviewed_s0)
        self.assertEqual("a218d68b2203a5a4b3279dc8ecefe1dcf25444eb", reviewed_s1[path])
        reviewed_s1[path] = "52e55b88be4e0ba2e3e9e691d28f3ee70ed4a097"
        self.assertEqual("52e55b88be4e0ba2e3e9e691d28f3ee70ed4a097", reviewed_s1[path])
        reviewed_s1[path] = "2ae3dfa0310f7be9ec9e3a3f4bb4a5e7fe86fa78"
        path = "app/src/main/java/com/freedom/data/RunIncidentEvidenceStore.kt"
        self.assertNotIn(path, reviewed_s0)
        self.assertEqual("81982f3475af8d2514b0cd6a15769d105ddc1e7f", reviewed_s1[path])
        reviewed_s1[path] = "5a56d042a8d969847590548abf63f5164e0afba2"
        self.assertEqual("5a56d042a8d969847590548abf63f5164e0afba2", reviewed_s1[path])
        reviewed_s1[path] = "6ca30510427539ac693e27a1ce07c8b92725e882"
        self.assertEqual([], freeze_violations(
            reviewed_s0, reviewed_s1, actual))

    def historical_detects_changed_deleted_added_and_moved_sources(self):
        s0 = {"core.kt": git_blob(b"core")}
        s1 = {"business.kt": git_blob(b"business")}
        original = {**s0, **s1}
        self.assertEqual([], freeze_violations(s0, s1, original))
        self.assertEqual(["S0 changed: core.kt"], freeze_violations(
            s0, s1, {**original, "core.kt": git_blob(b"changed")}))
        self.assertEqual(["S1 changed: business.kt"], freeze_violations(
            s0, s1, {**original, "business.kt": git_blob(b"changed")}))
        self.assertEqual(["S1 missing: business.kt"], freeze_violations(s0, s1, s0))
        self.assertEqual(["Unapproved new frozen-scope file: extra.kt"], freeze_violations(
            s0, s1, {**original, "extra.kt": git_blob(b"extra")}))
        self.assertEqual(["S1 missing: business.kt", "Unapproved new frozen-scope file: moved.kt"],
                         freeze_violations(s0, s1, {**s0, "moved.kt": s1["business.kt"]}))

    def historical_inventory_reads_worktree_and_detects_extra_files(self):
        import tempfile
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            source = root / "app/src/main"
            source.mkdir(parents=True)
            file = source / "Original.kt"
            file.write_bytes(b"original")
            config = root / "app/build.gradle.kts"
            config.write_bytes(b"config")
            expected = {
                "app/src/main/Original.kt": git_blob(b"original"),
                "app/build.gradle.kts": git_blob(b"config"),
            }
            self.assertEqual(expected, inventory(root, ("app/src/main",), ("app/build.gradle.kts",)))
            file.write_bytes(b"changed")
            (source / "Added.kt").write_bytes(b"added")
            (root / "app/build.gradle").write_bytes(b"alternative")
            config.unlink()
            actual = inventory(root, ("app/src/main",), ("app/build.gradle.kts",))
            self.assertEqual(git_blob(b"changed"), actual["app/src/main/Original.kt"])
            self.assertIn("app/src/main/Added.kt", actual)
            self.assertIn("app/build.gradle", actual)
            self.assertNotIn("app/build.gradle.kts", actual)
