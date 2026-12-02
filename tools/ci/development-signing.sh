#!/usr/bin/env bash
# Restore the dedicated development key or verify APKs against its public certificate.
# The standard Android debug alias/password are not secrets; the keystore is.
set -euo pipefail

# Established by PP CI run 46784670343. Changing this public fingerprint
# requires an explicit signing migration; never silently rotate the key.
readonly EXPECTED_SIGNER_SHA256=5869d5e5eddae03db76c682f9a5b516f6e6180676d3f83b3615cc69b295620d9

verify_apk() {
  local apk="$1" apksigner result digest
  apksigner="${ANDROID_SDK_ROOT:-${ANDROID_HOME:?Android SDK unavailable}}/build-tools/35.0.0/apksigner"
  result="$("$apksigner" verify --verbose --print-certs "$apk")"
  printf '%s\n' "$result"
  digest="$(printf '%s\n' "$result" | sed -nE 's/^Signer #[0-9]+ certificate SHA-256 digest: ([0-9a-fA-F]{64})$/\1/p')"
  if [[ ! "$digest" =~ ^[0-9a-fA-F]{64}$ ]]; then
    echo "::error::Expected exactly one valid APK signer SHA-256 digest" >&2
    return 1
  fi
  if [[ "${digest,,}" != "$EXPECTED_SIGNER_SHA256" ]]; then
    echo "::error::APK signature differs from the pinned development certificate: $apk" >&2
    return 1
  fi
  echo "FREEDOM_DEV_APK_SIGNING_VERIFIED SHA256=$digest"
}

case "${1:-}" in
  restore)
    if [[ -z "${FREEDOM_DEV_KEYSTORE_BASE64:-}" ]]; then
      echo "::error::Fixed development signing is required for PP APK delivery" >&2
      exit 1
    fi
    umask 077
    key="$RUNNER_TEMP/freedom-dev.keystore"
    printf '%s' "$FREEDOM_DEV_KEYSTORE_BASE64" | base64 --decode > "$key"
    digest="$(keytool -exportcert -keystore "$key" -storepass android -alias androiddebugkey | sha256sum | cut -d' ' -f1)"
    if [[ "$digest" != "$EXPECTED_SIGNER_SHA256" ]]; then
      echo "::error::Development keystore certificate differs from the pinned certificate" >&2
      exit 1
    fi
    echo "ORG_GRADLE_PROJECT_freedomDevStoreFile=$key" >> "$GITHUB_ENV"
    echo "FREEDOM_DEV_SIGNER_SHA256=$digest" >> "$GITHUB_ENV"
    echo "FREEDOM_DEV_SIGNING_KEY_VERIFIED SHA256=$digest"
    ;;
  verify)
    [[ $# -eq 2 ]] || { echo "Usage: development-signing.sh verify APK" >&2; exit 2; }
    verify_apk "$2"
    ;;
  verify-pair)
    [[ $# -eq 3 ]] || { echo "Usage: development-signing.sh verify-pair FREEDOM_APK OCR_APK" >&2; exit 2; }
    verify_apk "$2"
    verify_apk "$3"
    echo "FREEDOM_DEV_APK_PAIR_SIGNING_VERIFIED SHA256=$EXPECTED_SIGNER_SHA256"
    ;;
  *)
    echo "Usage: development-signing.sh restore | verify APK | verify-pair FREEDOM_APK OCR_APK" >&2
    exit 2
    ;;
esac
