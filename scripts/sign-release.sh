#!/usr/bin/env bash
# Signs an already validated unsigned APK; the caller owns the signing key.
set -euo pipefail
umask 077
[[ $# == 3 ]] || { echo "Usage: bash scripts/sign-release.sh development|production unsigned.apk signed.apk" >&2; exit 2; }
channel="$1"; input="$2"; output="$3"
case "$channel" in
  development) expected_package=io.github.kd40000_dot.axiom.dev; expected_alias=axiom-dev ;;
  production) expected_package=io.github.kd40000_dot.axiom; expected_alias=axiom-production ;;
  *) echo "Invalid signing channel" >&2; exit 2 ;;
esac
[[ -f "$input" && ! -e "$output" ]] || { echo "Missing input or output already exists" >&2; exit 2; }
for name in KEYSTORE_PATH STORE_PASSWORD KEY_ALIAS KEY_PASSWORD CERT_SHA256; do
  [[ -n "${!name:-}" ]] || { echo "Missing $name" >&2; exit 2; }
done
[[ "$KEY_ALIAS" == "$expected_alias" ]] || { echo "Incorrect alias for channel" >&2; exit 2; }
[[ -f "$KEYSTORE_PATH" ]] || { echo "Keystore not found" >&2; exit 2; }
expected="$(printf "%s" "$CERT_SHA256" | tr -d ":[:space:]" | tr "[:upper:]" "[:lower:]")"
[[ "$expected" =~ ^[0-9a-f]{64}$ ]] || { echo "Expected SHA-256 certificate fingerprint required" >&2; exit 2; }
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
signer="${APKSIGNER:-}"
if [[ -z "$signer" && -n "$sdk" ]]; then signer="$(find "$sdk/build-tools" -type f -name apksigner | sort -V | tail -1)"; fi
[[ -n "$signer" && -x "$signer" ]] || { echo "Set APKSIGNER or ANDROID_HOME" >&2; exit 2; }
aapt="$(dirname "$signer")/aapt"
[[ -x "$aapt" ]] || { echo "aapt not available alongside apksigner" >&2; exit 2; }
package="$("$aapt" dump badging "$input" | sed -n "s/^package: name=\x27\([^\x27]*\)\x27.*/\1/p")"
[[ "$package" == "$expected_package" ]] || { echo "Unexpected application ID: $package" >&2; exit 2; }
if "$signer" verify "$input" >/dev/null 2>&1; then echo "Input already signed; refusing to re-sign" >&2; exit 2; fi
parent="$(dirname "$output")"
mkdir -p "$parent"
work="$(mktemp -d "$parent/.sign.XXXXXXXX")"
trap 'rm -rf "$work"' EXIT
"$signer" sign --ks "$KEYSTORE_PATH" --ks-key-alias "$KEY_ALIAS" --ks-pass env:STORE_PASSWORD --key-pass env:KEY_PASSWORD --out "$work/signed.apk" "$input"
"$signer" verify --verbose --print-certs "$work/signed.apk" > "$work/signature.txt"
mapfile -t digests < <(sed -n "s/^Signer #[0-9][0-9]* certificate SHA-256 digest: //p" "$work/signature.txt" | tr "[:upper:]" "[:lower:]")
[[ "${#digests[@]}" == 1 && "${digests[0]}" == "$expected" ]] || { echo "Signing certificate fingerprint mismatch" >&2; exit 1; }
mv "$work/signed.apk" "$output"
mv "$work/signature.txt" "$output.signature.txt"
(cd "$parent" && sha256sum "$(basename "$output")" > "$(basename "$output").sha256")
echo "Verified $channel APK: $output"
