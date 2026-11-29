#!/usr/bin/env bash
# Restore a dedicated development key, or check one APK against its certificate.
# The standard Android debug alias/password are not secrets; the keystore is.
set -euo pipefail

case "${1:-}" in
  restore)
    if [[ -z "${FREEDOM_DEV_KEYSTORE_BASE64:-}" ]]; then
      echo "::warning::Fixed development signing is not configured; using ordinary Debug signing. Independent APKs are not guaranteed to be compatible."
      exit 0
    fi
    umask 077
    key="$RUNNER_TEMP/freedom-dev.keystore"
    printf '%s' "$FREEDOM_DEV_KEYSTORE_BASE64" | base64 --decode > "$key"
    digest="$(keytool -exportcert -keystore "$key" -storepass android -alias androiddebugkey | sha256sum | cut -d' ' -f1)"
    [[ "$digest" =~ ^[0-9a-f]{64}$ ]]
    echo "ORG_GRADLE_PROJECT_freedomDevStoreFile=$key" >> "$GITHUB_ENV"
    echo "FREEDOM_DEV_SIGNER_SHA256=$digest" >> "$GITHUB_ENV"
    ;;
  verify)
    apksigner="${ANDROID_SDK_ROOT:-${ANDROID_HOME:?Android SDK unavailable}}/build-tools/35.0.0/apksigner"
    result="$("$apksigner" verify --verbose --print-certs "$2")"
    printf '%s\n' "$result"
    digest="$(printf '%s\n' "$result" | sed -nE 's/^Signer #[0-9]+ certificate SHA-256 digest: ([0-9a-fA-F]{64})$/\1/p')"
    if [[ ! "$digest" =~ ^[0-9a-fA-F]{64}$ ]]; then
      echo "Expected exactly one valid APK signer SHA-256 digest" >&2
      exit 1
    fi
    if [[ -n "${FREEDOM_DEV_SIGNER_SHA256:-}" ]]; then
      if [[ "${digest,,}" != "$FREEDOM_DEV_SIGNER_SHA256" ]]; then
        echo "APK signature differs from the configured development certificate" >&2
        exit 1
      fi
      echo "FREEDOM_DEV_APK_SIGNING_VERIFIED SHA256=$digest"
    else
      echo "::warning::Default Debug signature verified; cross-runner and cross-run compatibility is not guaranteed."
      echo "FREEDOM_DEFAULT_DEBUG_APK_VERIFIED SHA256=$digest"
    fi
    ;;
  *)
    echo "Usage: development-signing.sh restore | verify APK" >&2
    exit 2
    ;;
esac
