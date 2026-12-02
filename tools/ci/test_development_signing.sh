#!/usr/bin/env bash
# Exercise the production gate with simulated tool results; never use a real private key.
set -euo pipefail
script="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/development-signing.sh"
temp="$(mktemp -d)"
trap 'rm -rf "$temp"' EXIT
export RUNNER_TEMP="$temp"
export GITHUB_ENV="$temp/github-env"
export ANDROID_SDK_ROOT="$temp/sdk"
export PATH="$temp/bin:$PATH"
mkdir -p "$temp/bin" "$ANDROID_SDK_ROOT/build-tools/35.0.0"
touch "$GITHUB_ENV" "$temp/host.apk" "$temp/plugin.apk"
export GOOD=5869d5e5eddae03db76c682f9a5b516f6e6180676d3f83b3615cc69b295620d9
export BAD=0000000000000000000000000000000000000000000000000000000000000000
cat > "$temp/bin/keytool" <<'MOCK'
#!/usr/bin/env bash
[[ "${KEYTOOL_FAIL:-0}" == 0 ]] || exit 1
printf 'simulated certificate'
MOCK
cat > "$temp/bin/sha256sum" <<'MOCK'
#!/usr/bin/env bash
cat >/dev/null
printf '%s  -\n' "${RESTORE_DIGEST:-$GOOD}"
MOCK
cat > "$ANDROID_SDK_ROOT/build-tools/35.0.0/apksigner" <<'MOCK'
#!/usr/bin/env bash
[[ -f "${@: -1}" ]] || exit 1
case "${APK_CASE:-good}" in
  invalid) exit 1 ;;
  wrong) digest="$BAD" ;;
  mixed) if [[ "${@: -1}" == */plugin.apk ]]; then digest="$BAD"; else digest="$GOOD"; fi ;;
  multiple)
    printf 'Signer #1 certificate SHA-256 digest: %s\nSigner #2 certificate SHA-256 digest: %s\n' "$GOOD" "$BAD"
    exit 0 ;;
  *) digest="$GOOD" ;;
esac
printf 'Signer #1 certificate SHA-256 digest: %s\n' "$digest"
MOCK
cat > "$ANDROID_SDK_ROOT/build-tools/35.0.0/aapt" <<'MOCK'
#!/usr/bin/env bash
[[ "$1" == dump && "$2" == badging && -f "$3" ]] || exit 1
case "$3" in
  */app-debug.apk) package=com.freedom ;;
  */ocr-plugin-debug.apk) package=com.freedom.ocr.plugin ;;
  *) exit 1 ;;
esac
printf "package: name='%s' versionCode='%s' versionName='%s' compileSdkVersion='35'\n" "${MOCK_PACKAGE:-$package}" "${MOCK_CODE:-1312}" "${MOCK_NAME:-1.0.0-dev.1312}"
MOCK
chmod +x "$temp/bin/"* "$ANDROID_SDK_ROOT/build-tools/35.0.0/"*
expect_fail() {
  if "$@" >"$temp/output" 2>&1; then
    echo "Unexpected signing gate success: $*" >&2
    exit 1
  fi
}
# Missing/malformed/replaced key must not authorize Gradle signing.
expect_fail env -u FREEDOM_DEV_KEYSTORE_BASE64 bash "$script" restore
expect_fail env FREEDOM_DEV_KEYSTORE_BASE64='!' bash "$script" restore
expect_fail env FREEDOM_DEV_KEYSTORE_BASE64=Zml4dHVyZQ== KEYTOOL_FAIL=1 bash "$script" restore
expect_fail env FREEDOM_DEV_KEYSTORE_BASE64=Zml4dHVyZQ== RESTORE_DIGEST="$BAD" bash "$script" restore
[[ ! -s "$GITHUB_ENV" ]]
env FREEDOM_DEV_KEYSTORE_BASE64=Zml4dHVyZQ== bash "$script" restore
grep -Fx "FREEDOM_DEV_SIGNER_SHA256=$GOOD" "$GITHUB_ENV"
# Publication must work without the private key but never without its pinned identity.
env -u FREEDOM_DEV_SIGNER_SHA256 -u FREEDOM_DEV_KEYSTORE_BASE64 bash "$script" verify "$temp/host.apk"
env -u FREEDOM_DEV_SIGNER_SHA256 -u FREEDOM_DEV_KEYSTORE_BASE64 bash "$script" verify-pair "$temp/host.apk" "$temp/plugin.apk"
expect_fail env APK_CASE=wrong bash "$script" verify "$temp/host.apk"
expect_fail env APK_CASE=mixed bash "$script" verify-pair "$temp/host.apk" "$temp/plugin.apk"
expect_fail env APK_CASE=multiple bash "$script" verify "$temp/host.apk"
expect_fail env APK_CASE=invalid bash "$script" verify "$temp/host.apk"
expect_fail bash "$script" verify "$temp/missing.apk"
expect_fail bash "$script" verify-pair "$temp/host.apk"
# All three delivery modes exercise the same production signature and metadata gate.
mkdir -p "$temp/host" "$temp/ocr" "$temp/both"
touch "$temp/host/app-debug.apk" "$temp/ocr/ocr-plugin-debug.apk" \
      "$temp/both/app-debug.apk" "$temp/both/ocr-plugin-debug.apk"
bash "$script" verify-delivery freedom "$temp/host" 1312
bash "$script" verify-delivery ocr "$temp/ocr" 1312
bash "$script" verify-delivery both "$temp/both" 1312
expect_fail bash "$script" verify-delivery both "$temp/host" 1312
expect_fail bash "$script" verify-delivery freedom "$temp/both" 1312
expect_fail bash "$script" verify-delivery ocr "$temp/host" 1312
expect_fail bash "$script" verify-delivery unknown "$temp/both" 1312
expect_fail bash "$script" verify-delivery freedom "$temp/host" 0
expect_fail bash "$script" verify-delivery freedom "$temp/host" 2100000001
expect_fail env APK_CASE=wrong bash "$script" verify-delivery freedom "$temp/host" 1312
expect_fail env APK_CASE=wrong bash "$script" verify-delivery ocr "$temp/ocr" 1312
expect_fail env MOCK_PACKAGE=com.example bash "$script" verify-delivery both "$temp/both" 1312
expect_fail env MOCK_CODE=1 bash "$script" verify-delivery freedom "$temp/host" 1312
expect_fail env MOCK_NAME=1.0.0 bash "$script" verify-delivery ocr "$temp/ocr" 1312
echo "Development signing gate regression checks passed"
