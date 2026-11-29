"""R09-F: verify same-runner signing and gated official APK delivery."""
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
WORKFLOW = ROOT / ".github/workflows/android-build.yml"

def violations(source):
    issues = []
    main = source.split("  build-freedom-apk:\n", 1)[-1].split("  build-ocr-plugin-apk:\n", 1)[0]
    publish = main.split("  publish-apks:\n", 1)[-1]
    main = main.split("  publish-apks:\n", 1)[0]
    independent = source.split("  build-ocr-plugin-apk:\n", 1)[-1].split("  codeql:\n", 1)[0]
    ordered = [
        "      - name: Build Freedom debug APK",
        'cp app/build/outputs/apk/debug/app-debug.apk "$RUNNER_TEMP/app-debug.apk"',
        ":app:assembleDebug",
        "      - name: Build matching OCR delivery APK on this runner",
        ":ocr-plugin:assembleDebug",
        "      - name: Verify all delivery APK signatures before upload",
        'ordinary="$(signer_digest "$RUNNER_TEMP/app-debug.apk")"',
        'slim="$(signer_digest "$RUNNER_TEMP/freedom-slim-debug.apk")"',
        'ocr="$(signer_digest "ocr-plugin/build/outputs/apk/debug/ocr-plugin-debug.apk")"',
        'if [[ "$ordinary" != "$slim" || "$ordinary" != "$ocr" ]]; then',
        "exit 1",
        "R09F_APK_SIGNING_PAIR_VERIFIED",
        "      - name: Prepare verified APK build candidate (not for delivery)",
        "      - name: Stage verified APK candidate for delivery job",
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
                  'cp "$RUNNER_TEMP/app-debug.apk" "$staging/app-debug.apk"',
                  'cp "$RUNNER_TEMP/freedom-slim-debug.apk" "$staging/freedom-slim-debug.apk"',
                  'cp ocr-plugin/build/outputs/apk/debug/ocr-plugin-debug.apk "$staging/ocr-plugin-debug.apk"',
                  'sha256sum app-debug.apk freedom-slim-debug.apk ocr-plugin-debug.apk > SHA256SUMS',
                  'candidate-name: ${{ steps.prepare-candidate.outputs.name }}',
                  'name: ${{ steps.prepare-candidate.outputs.name }}',
                  'path: ${{ runner.temp }}/freedom-apk-candidate/',
                  'INTERNAL-NOT-FOR-DELIVERY-apk-candidate-',
                  'if-no-files-found: error'):
        if token not in main:
            issues.append("missing signature or artifact guard: " + token)
    if re.findall(r"^    needs: (.+)$", main, re.M) != ["arch-guard"]:
        issues.append("APK compilation must run alongside the other gates")
    required = {"arch-guard", "test", "build-ocr-plugin-apk", "codeql", "build-freedom-apk"}
    deps = re.findall(r"^    needs: \[([^\]]+)\]$", publish, re.M)
    if len(deps) != 1 or set(part.strip() for part in deps[0].split(",")) != required:
        issues.append("official delivery must require every successful job")
    if re.search(r"^\s*(if|continue-on-error):", main + publish, re.M):
        issues.append("APK construction or delivery must not bypass failure")
    ordered_delivery = (
        "      - name: Download verified APK candidate from this run",
        "uses: actions/download-artifact@v4",
        "name: ${{ needs.build-freedom-apk.outputs.candidate-name }}",
        "      - name: Verify staged APK bytes before official delivery",
        "sha256sum --strict --check SHA256SUMS",
        "      - name: Upload Freedom debug APK",
        "      - name: Upload shrink-only Freedom debug APK",
        "      - name: Upload OCR plugin debug APK",
    )
    cursor = 0
    for token in ordered_delivery:
        pos = publish.find(token, cursor)
        if pos < 0:
            issues.append("missing or reordered official delivery step: " + token)
        else:
            cursor = pos + len(token)
    for filename in ("app-debug.apk", "freedom-slim-debug.apk", "ocr-plugin-debug.apk"):
        if "path: ${{ runner.temp }}/freedom-apk-candidate/" + filename not in publish:
            issues.append("official delivery must use verified staged APK: " + filename)
        if "test -s " + filename not in publish:
            issues.append("missing required staged APK check: " + filename)
    if main.count("uses: actions/upload-artifact@v4") != 1 or publish.count("if-no-files-found: error") != 3:
        issues.append("expected one candidate upload and three fail-closed official uploads")
    for name in ("Freedom-debug-apk", "Freedom-slim-debug-apk", "Freedom-OCR-plugin-debug-apk"):
        if (len(re.findall(r"^\s+name: " + re.escape(name) + r"$", source, re.M)) != 1
                or not re.search(r"^\s+name: " + re.escape(name) + r"$", publish, re.M)):
            issues.append("official delivery artifact must be unique: " + name)
    if ":ocr-plugin:testDebugUnitTest :ocr-plugin:assembleDebug" not in independent:
        issues.append("independent OCR test/build removed")
    if "upload-artifact" in independent:
        issues.append("independent runner must not publish unpaired delivery APK")
    return issues

class PpR09fApkDeliveryTest(unittest.TestCase):
    def test_same_runner_and_fail_closed_signing_gate(self):
        self.assertEqual([], violations(WORKFLOW.read_text(encoding="utf-8")))

    def test_rejects_removed_signer_check_or_duplicate_ocr_delivery(self):
        source = WORKFLOW.read_text(encoding="utf-8")
        for old, new in (
            ('"$ordinary" != "$ocr"', 'false'),
            ('verify --verbose --print-certs "$apk")" || return 1', 'verify "$apk")"'),
            (":ocr-plugin:testDebugUnitTest :ocr-plugin:assembleDebug", ":ocr-plugin:assembleDebug"),
            ("  codeql:\n", "      - name: Upload duplicate\n        uses: actions/upload-artifact@v4\n        with:\n          name: Freedom-OCR-plugin-debug-apk\n\n  codeql:\n"),
        ):
            self.assertIn(old, source)
            with self.subTest(old=old):
                self.assertTrue(violations(source.replace(old, new, 1)))

    def test_rejects_serial_build_or_delivery_gate_bypass(self):
        source = WORKFLOW.read_text(encoding="utf-8")
        for old, new in (
            ("    # Compilation is independent of the other checks; only delivery waits for them.\n    needs: arch-guard",
             "    # Compilation is independent of the other checks; only delivery waits for them.\n    needs: [arch-guard, test]"),
            ("needs: [arch-guard, test, build-ocr-plugin-apk, codeql, build-freedom-apk]",
             "needs: [arch-guard, build-ocr-plugin-apk, codeql, build-freedom-apk]"),
            ("    name: Publish verified Freedom APKs", "    name: Publish verified Freedom APKs\n    if: always()"),
            ("sha256sum --strict --check SHA256SUMS", "echo unchecked"),
            ("name: ${{ needs.build-freedom-apk.outputs.candidate-name }}", "name: arbitrary-candidate"),
            ("path: ${{ runner.temp }}/freedom-apk-candidate/app-debug.apk", "path: arbitrary.apk"),
        ):
            self.assertIn(old, source)
            with self.subTest(old=old):
                self.assertTrue(violations(source.replace(old, new, 1)))
