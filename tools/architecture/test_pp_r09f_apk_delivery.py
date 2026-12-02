"""R09-F: parallel candidate APK builds with a final verified publication gate."""
import os
import re
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
WORKFLOW = ROOT / ".github/workflows/android-build.yml"
SIGNING = ROOT / "tools/ci/development-signing.sh"
TRUSTED = "${{ github.event_name != 'pull_request' && github.ref == 'refs/heads/PP' }}"


def violations(source):
    issues = []
    parts = re.split(r"(?m)^  ([a-zA-Z0-9_-]+):[ \t]*$", source.split("jobs:\n", 1)[-1])
    jobs = dict(zip(parts[1::2], parts[2::2]))
    expected_needs = {
        "test": [],
        "build-freedom-apk": ["arch-guard"],
        "build-ocr-plugin-apk": ["arch-guard"],
        "codeql": ["arch-guard"],
    }
    for job, expected in expected_needs.items():
        if re.findall(r"^    needs: (.+)$", jobs.get(job, ""), re.M) != expected:
            issues.append("job must converge on required checks: " + job)
    if re.search(r"^\s*continue-on-error:", source, re.M):
        issues.append("workflow must not mask failed checks")
    for job, task, artifact, apk in (
        ("build-freedom-apk", ":app:assembleDebug", "Freedom-debug-apk-candidate",
         "app/build/outputs/apk/debug/app-debug.apk"),
        ("build-ocr-plugin-apk", ":ocr-plugin:assembleDebug", "Freedom-OCR-plugin-debug-apk-candidate",
         "ocr-plugin/build/outputs/apk/debug/ocr-plugin-debug.apk"),
    ):
        body = jobs.get(job, "")
        ordered = (
            "- name: Restore required development signing key",
            TRUSTED,
            "FREEDOM_DEV_KEYSTORE_BASE64: ${{ secrets.FREEDOM_DEV_KEYSTORE_BASE64 }}",
            "run: bash tools/ci/development-signing.sh restore",
            task,
            "- name: Verify APK signature against pinned development certificate",
            TRUSTED,
            "run: bash tools/ci/development-signing.sh verify " + apk,
            "- name: Upload ",
            TRUSTED,
            "uses: actions/upload-artifact@v4",
            "name: " + artifact,
            "path: " + apk,
            "if-no-files-found: error",
            "- name: Remove temporary development keystore",
            'rm -f "$RUNNER_TEMP/freedom-dev.keystore"',
        )
        cursor = 0
        for token in ordered:
            pos = body.find(token, cursor)
            if pos < 0:
                issues.append("missing/reordered build, signing or upload: " + job + ": " + token)
            else:
                cursor = pos + len(token)
        if body.count("uses: actions/upload-artifact@v4") != 1:
            issues.append("only the job's own APK may be uploaded: " + job)
        if len(re.findall(r"^\s+name: " + re.escape(artifact) + r"$", body, re.M)) != 1:
            issues.append("APK artifact must be unique: " + artifact)
        if body.count(task) != 1 or source.count(task) != 1:
            issues.append("APK must be built exactly once: " + task)
        conditions = re.findall(r"^\s*if: (.+)$", body, re.M)
        expected = [TRUSTED] * 3 + ["${{ always() }}"]
        if conditions != expected:
            issues.append("unexpected condition could skip checks or bypass signing: " + job)
    test_job = jobs.get("test", "")
    required_tests = (
        ":business:test", ":core:test", ":gesture-core:test", ":gesture-runtime:test",
        ":app:testDebugUnitTest", ":ocr-plugin:testDebugUnitTest",
    )
    for task in required_tests:
        exact_task = re.escape(task) + r"(?![A-Za-z])"
        if len(re.findall(exact_task, test_job)) != 1 or len(re.findall(exact_task, source)) != 1:
            issues.append("required module test must run exactly once in the shared Gradle invocation: " + task)
    if test_job.count("gradle --no-daemon --build-cache --stacktrace --info --continue") != 1:
        issues.append("all module tests must share one failure-reporting Gradle invocation")
    if test_job.count("verify_gesture_behavior_results.py") != 1:
        issues.append("Group 2 must block when Gesture Core behavior tests are absent or skipped")
    if test_job.count("verify_business_results.py") != 1:
        issues.append("Group 3 must require all three executed business closures")

    group_labels = (
        "Group 1 — Architecture boundaries",
        "Groups 1–2 — Enforce architecture and action-safety boundaries",
        "Groups 2–3 — Action safety and business closures",
        "Group 2 — Require executed Gesture Core behavior tests",
        "Group 3 — Require executed business capability regressions",
        "Group 4 — Publish verified APKs",
    )
    for label in group_labels:
        if label not in source:
            issues.append("CI entry is missing its four-group responsibility label: " + label)
    publish = jobs.get("publish-apks", "")
    if re.findall(r"^    needs: (.+)$", publish, re.M) != ["[test, build-freedom-apk, build-ocr-plugin-apk, codeql]"]:
        issues.append("final APK publication must wait for tests, both builds and CodeQL")
    for required in ("actions/download-artifact@v4", "Freedom-debug-apk-candidate",
                     "Freedom-OCR-plugin-debug-apk-candidate", "Freedom-verified-apks"):
        if required not in publish and required != "actions/download-artifact@v4":
            issues.append("final APK publication missing: " + required)
    if publish.count("uses: actions/download-artifact@v4") != 2:
        issues.append("final APK publication must download both candidate APKs")
    if re.findall(r"^\s*if: (.+)$", publish, re.M) != [TRUSTED]:
        issues.append("publication must retain trusted PP condition without bypasses")
    ordered_publish = (
        "uses: actions/checkout@v4",
        "uses: android-actions/setup-android@v4",
        'sdkmanager "build-tools;35.0.0"',
        "name: Freedom-debug-apk-candidate",
        "name: Freedom-OCR-plugin-debug-apk-candidate",
        "bash tools/ci/development-signing.sh verify-pair",
        "release/app-debug.apk release/ocr-plugin-debug.apk",
        "uses: actions/upload-artifact@v4",
        "name: Freedom-verified-apks",
        "path: release/*.apk",
        "if-no-files-found: error",
    )
    cursor = 0
    for token in ordered_publish:
        pos = publish.find(token, cursor)
        if pos < 0:
            issues.append("missing/reordered publication signing gate: " + token)
        else:
            cursor = pos + len(token)
    if publish.count("bash tools/ci/development-signing.sh verify-pair") != 1:
        issues.append("publication must verify the exact APK pair once")
    if publish.count("uses: actions/upload-artifact@v4") != 1:
        issues.append("publication must upload only the verified APK pair")
    if "FREEDOM_DEV_KEYSTORE_BASE64" in publish:
        issues.append("publication must not receive the private signing key")
    arch = jobs.get("arch-guard", "")
    if arch.count("run: bash tools/ci/test_development_signing.sh") != 1:
        issues.append("architecture checks must execute signing gate regression")
    for obsolete in ("freedomShrinkDebug", "Freedom-slim-debug-apk", "freedom-slim-debug.apk",
                     "freedom-apk-candidate"):
        if obsolete in source:
            issues.append("unnecessary APK build or transfer: " + obsolete)
    return issues


class PpR09fApkDeliveryTest(unittest.TestCase):
    def test_independent_runners_and_apk_signature_verification(self):
        self.assertEqual([], violations(WORKFLOW.read_text(encoding="utf-8")))

    def test_rejects_removed_signer_check_or_duplicate_ocr_delivery(self):
        source = WORKFLOW.read_text(encoding="utf-8")
        for old, new in (
            ("run: bash tools/ci/development-signing.sh verify", "run: echo"),
            (":ocr-plugin:testDebugUnitTest", ":ocr-plugin:assembleDebug"),
            ("    name: Freedom-verified-apks\n", "    name: Freedom-debug-apk-candidate\n"),
            (TRUSTED, "${{ always() }}"),
            ("FREEDOM_DEV_KEYSTORE_BASE64: ${{ secrets.FREEDOM_DEV_KEYSTORE_BASE64 }}", "FREEDOM_DEV_KEYSTORE_BASE64: invalid"),
        ):
            self.assertIn(old, source)
            with self.subTest(old=old):
                self.assertTrue(violations(source.replace(old, new, 1)))

    def test_rejects_serial_build_or_upload_and_failure_masking(self):
        source = WORKFLOW.read_text(encoding="utf-8")
        for old, new in (
            ("  build-freedom-apk:\n    name: \"Group 4 — Build Freedom debug APK\"\n    needs: arch-guard",
             "  build-freedom-apk:\n    name: \"Group 4 — Build Freedom debug APK\"\n    needs: [arch-guard, test]"),
            ("    name: \"Groups 2–3 — Action safety and business closures\"",
             "    name: \"Groups 2–3 — Action safety and business closures\"\n    continue-on-error: true"),
            ("path: app/build/outputs/apk/debug/app-debug.apk", "path: arbitrary.apk"),
            ("${{ always() }}", "success()"),
            ("    needs: [test, build-freedom-apk, build-ocr-plugin-apk, codeql]",
             "    needs: [test]"),
        ):
            self.assertIn(old, source)
            with self.subTest(old=old):
                self.assertTrue(violations(source.replace(old, new, 1)))

    def test_rejects_duplicate_assembly_or_comparison_build(self):
        source = WORKFLOW.read_text(encoding="utf-8")
        for extra in (":ocr-plugin:assembleDebug", ":app:assembleDebug", "-PfreedomShrinkDebug=true"):
            with self.subTest(extra=extra):
                self.assertTrue(violations(source + "\n" + extra + "\n"))

    def test_development_signing_does_not_replace_release_or_signature_permission(self):
        for module in ("app", "ocr-plugin"):
            gradle = (ROOT / module / "build.gradle.kts").read_text(encoding="utf-8")
            self.assertIn('providers.gradleProperty("freedomDevStoreFile")', gradle)
            self.assertIn('getByName("debug")', gradle)
            self.assertIn('keyAlias = "androiddebugkey"', gradle)
            self.assertIn('signingConfig = signingConfigs.getByName("freedomRelease")', gradle)
        manifest = (ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
        self.assertIn('android:protectionLevel="signature"', manifest)
        plugin = (ROOT / "ocr-plugin/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
        self.assertIn('android:permission="com.freedom.permission.BIND_OCR_PLUGIN"', plugin)

    def test_rejects_removed_or_bypassed_final_signing_gate(self):
        source = WORKFLOW.read_text(encoding="utf-8")
        for old, new in (
            ("bash tools/ci/development-signing.sh verify-pair", "echo verify-pair"),
            ("release/app-debug.apk release/ocr-plugin-debug.apk", "release/app-debug.apk release/app-debug.apk"),
            ("      - name: Verify both candidate APKs against pinned development certificate\n",
             "      - name: Verify both candidate APKs against pinned development certificate\n        if: false\n"),
            ("run: bash tools/ci/test_development_signing.sh", "run: echo skipped"),
        ):
            self.assertIn(old, source)
            with self.subTest(old=old):
                self.assertTrue(violations(source.replace(old, new, 1)))

    def test_required_development_signer_rejects_default_debug_apk(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            env = dict(os.environ)
            for key in ("FREEDOM_DEV_KEYSTORE_BASE64", "FREEDOM_DEV_SIGNER_SHA256",
                        "ORG_GRADLE_PROJECT_freedomDevStoreFile"):
                env.pop(key, None)
            env.update(RUNNER_TEMP=str(root), GITHUB_ENV=str(root / "github-env"),
                       ANDROID_SDK_ROOT=str(root / "sdk"))
            # Mock apksigner isolates the script policy from the Android SDK.
            signer = root / "sdk/build-tools/35.0.0/apksigner"
            signer.parent.mkdir(parents=True)
            signer.write_text(
                '#!/bin/bash\n'
                '[[ "$1" == verify && "$2" == --verbose && "$3" == --print-certs ]] || exit 2\n'
                '[[ "$MOCK_INVALID_APK" != 1 ]] || exit 1\n'
                'printf "Signer #1 certificate SHA-256 digest: %s\\n" "$MOCK_SIGNER"\n',
                encoding="utf-8")
            signer.chmod(0o700)
            # Public fingerprint verified by CI run 46784670343; independent of script implementation.
            digest = "5869d5e5eddae03db76c682f9a5b516f6e6180676d3f83b3615cc69b295620d9"
            env.update(MOCK_SIGNER=digest, MOCK_INVALID_APK="0")

            def run(*args, **extra):
                return subprocess.run(["bash", str(SIGNING), *args],
                                      env={**env, **extra}, capture_output=True, text=True)

            restored = run("restore")
            self.assertNotEqual(0, restored.returncode, restored.stdout)
            self.assertIn("Fixed development signing is required", restored.stderr)
            self.assertFalse((root / "freedom-dev.keystore").exists())
            self.assertFalse((root / "github-env").exists())
            default = run("verify", "debug.apk", MOCK_SIGNER="a" * 64)
            self.assertNotEqual(0, default.returncode, default.stdout)
            self.assertNotIn("FREEDOM_DEV_APK_SIGNING_VERIFIED", default.stdout)
            fixed = run("verify", "debug.apk")
            self.assertEqual(0, fixed.returncode, fixed.stderr)
            self.assertIn("FREEDOM_DEV_APK_SIGNING_VERIFIED", fixed.stdout)
            # A caller-controlled digest cannot authorize a different APK signer.
            self.assertNotEqual(0, run("verify", "debug.apk", MOCK_SIGNER="b" * 64,
                                      FREEDOM_DEV_SIGNER_SHA256="b" * 64).returncode)
            pair = run("verify-pair", "debug.apk", "ocr.apk")
            self.assertEqual(0, pair.returncode, pair.stderr)
            self.assertIn("FREEDOM_DEV_APK_PAIR_SIGNING_VERIFIED", pair.stdout)
            self.assertNotEqual(0, run("verify", "debug.apk", MOCK_INVALID_APK="1").returncode)
            self.assertNotEqual(0, run("verify", "debug.apk", MOCK_SIGNER="invalid").returncode)
            self.assertNotEqual(0, run("restore", FREEDOM_DEV_KEYSTORE_BASE64="%%%").returncode)
