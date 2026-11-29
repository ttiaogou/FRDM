"""R09-F: verify paired APK upload and independent source acceptance checks."""
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
WORKFLOW = ROOT / ".github/workflows/android-build.yml"

def violations(source):
    issues = []
    main = source.split("  build-freedom-apk:\n", 1)[-1].split("  codeql:\n", 1)[0]
    ordered = [
        "      - name: Build Freedom debug APK",
        ":app:assembleDebug",
        "      - name: Build matching OCR delivery APK on this runner",
        ":ocr-plugin:assembleDebug",
        "      - name: Verify all delivery APK signatures before upload",
        'ordinary="$(signer_digest "app/build/outputs/apk/debug/app-debug.apk")"',
        'ocr="$(signer_digest "ocr-plugin/build/outputs/apk/debug/ocr-plugin-debug.apk")"',
        'if [[ "$ordinary" != "$ocr" ]]; then',
        "exit 1",
        "R09F_APK_SIGNING_PAIR_VERIFIED",
        "      - name: Upload Freedom debug APK",
        "      - name: Upload OCR plugin debug APK",
        "      - name: Run OCR plugin unit tests",
        ":ocr-plugin:testDebugUnitTest",
    ]
    cursor = 0
    for token in ordered:
        pos = main.find(token, cursor)
        if pos < 0:
            issues.append("missing or reordered paired delivery step: " + token)
        else:
            cursor = pos + len(token)
    for token in ('verify --verbose --print-certs "$apk")" || return 1',
                  'if [[ ! "$digest" =~ ^[0-9a-fA-F]{64}$ ]]; then',
                  'path: app/build/outputs/apk/debug/app-debug.apk',
                  'path: ocr-plugin/build/outputs/apk/debug/ocr-plugin-debug.apk'):
        if token not in main:
            issues.append("missing signature or artifact guard: " + token)
    if re.findall(r"^    needs: (.+)$", main, re.M) != ["arch-guard"]:
        issues.append("APK build and upload must run alongside the other checks")
    test = source.split("  test:\n", 1)[-1].split("  build-freedom-apk:\n", 1)[0]
    codeql = source.split("  codeql:\n", 1)[-1]
    for body in (test, codeql):
        if re.findall(r"^    needs: (.+)$", body, re.M) != ["arch-guard"]:
            issues.append("test and scan must remain independent required jobs")
    if re.search(r"^\s*continue-on-error:", source, re.M):
        issues.append("workflow must not mask a failed check")
    before_ocr_test, _, ocr_test = main.partition("      - name: Run OCR plugin unit tests")
    if re.search(r"^\s*if:", before_ocr_test, re.M):
        issues.append("build or upload must not bypass its own build/signature failure")
    if "if: ${{ !cancelled() }}" not in ocr_test:
        issues.append("OCR tests must still execute after an upload failure")
    if main.count("uses: actions/upload-artifact@v4") != 2 or main.count("if-no-files-found: error") != 2:
        issues.append("expected two direct fail-closed APK uploads")
    for name in ("Freedom-debug-apk", "Freedom-OCR-plugin-debug-apk"):
        if (len(re.findall(r"^\s+name: " + re.escape(name) + r"$", source, re.M)) != 1
                or not re.search(r"^\s+name: " + re.escape(name) + r"$", main, re.M)):
            issues.append("each APK must be uploaded once by its build runner: " + name)
    for obsolete in ("  publish-apks:", "actions/download-artifact", "freedom-apk-candidate",
                     "INTERNAL-NOT-FOR-DELIVERY"):
        if obsolete in source:
            issues.append("unnecessary APK publication or transfer: " + obsolete)
    for task in (":app:assembleDebug", ":ocr-plugin:assembleDebug", ":ocr-plugin:testDebugUnitTest"):
        if source.count(task) != 1 or main.count(task) != 1:
            issues.append("required task must execute exactly once on paired runner: " + task)
    for obsolete in ("freedomShrinkDebug", "freedom-slim-debug.apk", "Freedom-slim-debug-apk",
                     "  build-ocr-plugin-apk:"):
        if obsolete in source:
            issues.append("obsolete comparison or duplicate build: " + obsolete)
    return issues

class PpR09fApkDeliveryTest(unittest.TestCase):
    def test_same_runner_and_fail_closed_signing_gate(self):
        self.assertEqual([], violations(WORKFLOW.read_text(encoding="utf-8")))

    def test_rejects_removed_signer_check_or_duplicate_ocr_delivery(self):
        source = WORKFLOW.read_text(encoding="utf-8")
        for old, new in (
            ('"$ordinary" != "$ocr"', 'false'),
            ('verify --verbose --print-certs "$apk")" || return 1', 'verify "$apk")"'),
            (":ocr-plugin:testDebugUnitTest\n", ":ocr-plugin:assembleDebug\n"),
            ("  codeql:\n", "      - name: Upload duplicate\n        uses: actions/upload-artifact@v4\n        with:\n          name: Freedom-OCR-plugin-debug-apk\n\n  codeql:\n"),
        ):
            self.assertIn(old, source)
            with self.subTest(old=old):
                self.assertTrue(violations(source.replace(old, new, 1)))

    def test_rejects_serial_build_or_upload_and_failure_masking(self):
        source = WORKFLOW.read_text(encoding="utf-8")
        for old, new in (
            ("    # The overall workflow must still pass before source code is accepted.\n    needs: arch-guard",
             "    # The overall workflow must still pass before source code is accepted.\n    needs: [arch-guard, test]"),
            ("    name: Unit tests and reports", "    name: Unit tests and reports\n    continue-on-error: true"),
            ("      - name: Upload Freedom debug APK", "      - name: Upload Freedom debug APK\n        if: always()"),
            ("path: app/build/outputs/apk/debug/app-debug.apk", "path: arbitrary.apk"),
            ("if: ${{ !cancelled() }}", "if: success()"),
            ("  codeql:\n", "  publish-apks:\n    needs: [test, codeql]\n\n  codeql:\n"),
        ):
            self.assertIn(old, source)
            with self.subTest(old=old):
                self.assertTrue(violations(source.replace(old, new, 1)))

    def test_rejects_duplicate_assembly_or_comparison_build(self):
        source = WORKFLOW.read_text(encoding="utf-8")
        for extra in (":ocr-plugin:assembleDebug", ":app:assembleDebug", "-PfreedomShrinkDebug=true"):
            with self.subTest(extra=extra):
                self.assertTrue(violations(source + "\n" + extra + "\n"))
