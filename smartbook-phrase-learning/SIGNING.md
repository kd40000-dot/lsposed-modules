# Permanent signing

The module retains its existing application ID, io.github.smartbookphrase. Alpha 10 changes no runtime hooks relative to Alpha 9. Generate a unique PKCS12 keystore with alias smartbook-phrase. The same strong password is used for the store and key. Never commit or share the private key or password.

Repository Actions secrets:
- SMARTBOOK_SIGNING_KEYSTORE_B64: base64 of the PKCS12 file
- SMARTBOOK_SIGNING_PASSWORD: keystore password

Repository Actions variable:
- SMARTBOOK_SIGNING_CERT_SHA256: lowercase 64-digit SHA-256 of the DER certificate

CI assembles an unsigned release, aligns it and signs with Android apksigner, verifies APK signatures and compares the signer fingerprint against the pinned variable before uploading. Missing credentials fail closed. There is no debug-signed fallback. Keep a secure offline backup of the keystore and password; losing either prevents normal upgrades. Do not rotate or regenerate the key for routine builds. Keep this key separate from other modules.

After configuring both secrets and the fingerprint variable, manually dispatch the workflow on main. Push builds are skipped until the fingerprint variable exists; once configured, push builds also require successful signature verification. The public artifact contains only the signed APK and its public certificate. The private key is temporary in CI and removed at step exit.

Migration: uninstall only the old debug-signed LSPosed module, install the signed release, enable Smart Book scope and force-stop/reopen Smart Book. Corrections are in Smart Book private preferences, not module storage, and should remain intact; back up Smart Book before migration and verify preservation. Never uninstall or clear Smart Book itself. Future releases use increasing version codes and the same key.

Alpha 10: signing pipeline and certificate fingerprint verification succeeded; all seven device checks passed. Alpha 11: verify in-place upgrade without uninstalling the module.
