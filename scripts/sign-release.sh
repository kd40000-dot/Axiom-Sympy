#!/usr/bin/env bash
# Signs an already validated unsigned APK; the caller owns the signing key.
set -euo pipefail
umask 077
[[ $# == 2 ]] || { echo "Usage: bash scripts/sign-release.sh unsigned.apk signed.apk" >&2; exit 2; }
input="$1"; output="$2"
[[ -f "$input" && ! -e "$output" ]] || { echo "Missing input or output already exists" >&2; exit 2; }
for name in AXIOM_KEYSTORE AXIOM_KEYSTORE_PASSWORD AXIOM_KEY_ALIAS AXIOM_KEY_PASSWORD AXIOM_CERT_SHA256; do
  [[ -n "${!name:-}" ]] || { echo "Missing $name" >&2; exit 2; }
done
[[ -f "$AXIOM_KEYSTORE" ]] || { echo "Keystore not found" >&2; exit 2; }
expected="$(printf "%s" "$AXIOM_CERT_SHA256" | tr -d ":[:space:]" | tr "[:upper:]" "[:lower:]")"
[[ "$expected" =~ ^[0-9a-f]{64}$ ]] || { echo "Expected SHA-256 certificate fingerprint required" >&2; exit 2; }
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
signer="${APKSIGNER:-}"
if [[ -z "$signer" && -n "$sdk" ]]; then signer="$(find "$sdk/build-tools" -type f -name apksigner | sort -V | tail -1)"; fi
[[ -n "$signer" && -x "$signer" ]] || { echo "Set APKSIGNER or ANDROID_HOME" >&2; exit 2; }
aapt="$(dirname "$signer")/aapt"
[[ -x "$aapt" ]] || { echo "aapt not available alongside apksigner" >&2; exit 2; }
package="$("$aapt" dump badging "$input" | sed -n "s/^package: name=\x27\([^\x27]*\)\x27.*/\1/p")"
[[ "$package" == "io.github.kd40000_dot.axiom" ]] || { echo "Unexpected application ID: $package" >&2; exit 2; }
if "$signer" verify "$input" >/dev/null 2>&1; then echo "Input already signed; refusing to re-sign" >&2; exit 2; fi
parent="$(dirname "$output")"
mkdir -p "$parent"
work="$(mktemp -d "$parent/.sign.XXXXXXXX")"
trap 'rm -rf "$work"' EXIT
"$signer" sign --ks "$AXIOM_KEYSTORE" --ks-key-alias "$AXIOM_KEY_ALIAS" --ks-pass env:AXIOM_KEYSTORE_PASSWORD --key-pass env:AXIOM_KEY_PASSWORD --out "$work/signed.apk" "$input"
"$signer" verify --verbose --print-certs "$work/signed.apk" > "$work/signature.txt"
mapfile -t digests < <(sed -n "s/^Signer #[0-9][0-9]* certificate SHA-256 digest: //p" "$work/signature.txt" | tr "[:upper:]" "[:lower:]")
[[ "${#digests[@]}" == 1 && "${digests[0]}" == "$expected" ]] || { echo "Signing certificate fingerprint mismatch" >&2; exit 1; }
mv "$work/signed.apk" "$output"
mv "$work/signature.txt" "$output.signature.txt"
(cd "$parent" && sha256sum "$(basename "$output")" > "$(basename "$output").sha256")
echo "Verified production APK: $output"
