# Axiom release engineering

The tested alpha.10 source is preserved at `checkpoint/alpha.10` (commit `9c4396b6a708d5aa0d60219a2df3afc3cd0d53a0`). It is a debug-signed development checkpoint, not a production-signed release.

## Application identities

- Production: `io.github.kd40000_dot.axiom` (permanent key).
- Development: `io.github.kd40000_dot.axiom.dev` (debug key; install alongside production).

The old alpha used the production package ID with a debug certificate. Android normally rejects updating it using the new production certificate. **Do not uninstall the old build until you have exported and independently checked your notebooks.** Existing export/backup support does not yet preserve the complete CAS notebook state, including engine metadata and outputs. Preserve important results separately. The development build can be installed alongside the old alpha for testing. A root-assisted full data migration is not part of this release workflow.

## Generate the permanent key on your own machine

Use a strong unique password stored in a password manager. The private key is never needed in chat or source control. PKCS12 uses the same store and key password.

```bash
install -d -m 700 "$HOME/.local/share/axiom-signing"
umask 077
keytool -genkeypair -v \
  -keystore "$HOME/.local/share/axiom-signing/axiom-release.p12" \
  -storetype PKCS12 -alias axiom -keyalg RSA -keysize 3072 \
  -validity 15000 -dname "CN=Axiom Release"
keytool -list -v -keystore "$HOME/.local/share/axiom-signing/axiom-release.p12" -alias axiom
```

Record the public SHA256 certificate fingerprint. Back up the encrypted keystore to two independent offline locations, and verify that each can be opened with `keytool -list`. Keep the password separately. Never overwrite an existing key.

## CI validation and signing

Normal CI validates the host kernel and debug Android tests; the validated-debug job promotes an artifact only after both pass. Main also builds an unsigned optimized release and runs the same Android CAS regression suite on it with a disposable test certificate. No permanent key is available to these jobs. The exact unsigned artifact and SHA256SUMS are retained after successful validation.

Preferred maximum-security option: download `axiom-release-unsigned`, verify SHA256SUMS, and sign locally with `scripts/sign-release.sh`. Supply `AXIOM_KEYSTORE`, `AXIOM_KEY_ALIAS`, `AXIOM_CERT_SHA256` and the two passwords as environment variables (read passwords silently; do not put them on command lines). Set ANDROID_HOME or APKSIGNER. The script refuses already-signed APKs, verifies package ID and expected signer fingerprint and emits an APK checksum.

Optional automated signing: create the GitHub environment `production-signing` in Settings → Environments. Restrict deployments to main, require reviewer approval where available, and review the exact workflow commit before authorizing. Add environment secrets:

- `AXIOM_KEYSTORE_B64`: base64-encoded keystore bytes (not a password).
- `AXIOM_KEYSTORE_PASSWORD`: keystore password.
- `AXIOM_KEY_ALIAS`: `axiom`.
- `AXIOM_KEY_PASSWORD`: same as keystore password for PKCS12.

Add environment **variable** `AXIOM_CERT_SHA256`: public SHA-256 certificate fingerprint from keytool (colons accepted). Never use repository variables for passwords or the key.

On Linux, obtain the encoded keystore without creating a plaintext file using `base64 -w0 "$HOME/.local/share/axiom-signing/axiom-release.p12"` in a private terminal, or pipe directly to `gh secret set AXIOM_KEYSTORE_B64 --env production-signing -R kd40000-dot/Axiom-Sympy` if GitHub CLI is configured. Do not send this value to the chat. The environment is not configured by the connector.

In Actions → Axiom CI → Run workflow, choose main and check `sign_release`. Signing is an explicit manual operation gated on all validation jobs. Only the signing step receives secrets. It uses apksigner on the tested unsigned bytes, verifies the expected certificate fingerprint, and uploads `axiom-production-signed` with checksum and certificate report. It does not publish an automatic public release. Download and validate on a physical device before publishing. Release tags should point to the exact tested source revision. Do not change the production application ID or signing key between releases.

## Remaining gates

The first production signature, release-mode regression, ARM64 physical-device validation, notebook migration, dependency locks, supported Python runtime, 16 KB page compatibility and release license inventory still need verification. A successful debug build is not sufficient for a production claim.
