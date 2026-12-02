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
chmod +x "$temp/bin/"* "$ANDROID_SDK_ROOT/build-tools/35.0.0/apksigner"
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
echo "Development signing gate regression checks passed"
