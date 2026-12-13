# Vault setup and recovery

Install the owner-signed Edge APK using [the installation instructions](SIGNING.md). Set a secure screen-lock PIN, pattern, password or strong biometric on Android. Open **NullXoid Edge Vault**, set up the vault and complete the Android authentication prompt. Create a test entry. Save it, lock the vault, unlock and reopen it. The editor stores its draft inside the vault between edits.

## Back up

1. Open the vault and choose the encrypted backup action. Select a new document in the Android file picker. Choose a location that will survive losing the phone.
2. Edge generates a new random recovery code for each export. Record all eight groups of eight hexadecimal digits in a safe place separate from the archive. Retype the code to confirm that you have it before Edge writes the archive.
3. Wait for confirmation that the export finished. Keep the archive and its matching recovery code. A later export has its own code. An interrupted export can leave a partial file at the selected provider. Keep the earlier known-good backup and export to a fresh destination.
4. To check the pair, restore into a second installation or device with a secure screen lock, using a synthetic entry first. A matching code and archive are required if the original device key is lost. Continuing setup without a backup leaves no portable recovery copy.

## Restore

On a fresh install, or from the vault screen of an existing install, choose the encrypted restore action. Select the archive, enter its recovery code and complete Android device authentication. A successful import replaces the selected vault with the verified snapshot, including its drafts and attachments. Back up newer edits in the destination first if they matter. If the code or file fails validation, the current vault remains selected. Downloadable model weights are separate and can be re-imported from their original files.

## Storage and key decisions

* SQLCipher for Android encrypts the complete database with a random 256-bit vault key. Related tables and indexes live inside it. Rollback journal mode, memory-only SQLite temporary storage and encrypted snapshot staging avoid a plaintext database export. Local wrapper files contain a random identifier and authenticated ciphertext. The app stores the selected lock timeout outside the vault. Directory sizes and filesystem timestamps can still reveal approximate usage.
* Android Keystore wraps the database key using AES-256-GCM with strong biometrics or device credentials and an unlocked device. The UI requests explicit authentication on unlock. The wrapping-key authorization window is 60 seconds. Private content disappears when the app backgrounds. Screen-off and manual lock immediately revoke access. The default background grace is one minute. The policy also offers immediate background lock or five minutes.
* A backup contains a versioned compact JWE (direct AES-256-GCM) under the generated user recovery key. Its authenticated manifest contains the database key, exact ciphertext length and SHA-256 hashes of the ordered 1 MiB database blocks. The SQLCipher snapshot remains encrypted in transit, on disk and in staging. Edge verifies the envelope, each block and the SQLCipher integrity/schema before switching to a complete new database and device-key wrapper.
* Setup and recovery use only app-private storage and the user-selected document provider. No recovery service holds a copy of the user's code. Vault size is capped at 256 MiB and attachments at 8 MiB each. This milestone exposes journal entry editing. Attachment storage is exercised with synthetic fixtures.
* Schema version 2 reads the version 1 encrypted entries schema and upgrades it transactionally. Recovery commits by atomically replacing a pointer to a complete generation. A damaged, unsupported or unrecognized database is retained for recovery. Source snapshots, previous generations and private temporary files contain SQLCipher ciphertext or wrapped key material.

M3 upgrades schema v2 to v3 in a transaction. The selected chat and per-chat drafts persist alongside the encrypted message records. A supported earlier archive can be restored and upgraded in staging.

The Android instrumentation sequence is documented in the [test runner](../../edge/checks/vault-device-check.sh); it requires a fresh disposable emulator and the separate debug test ID. It never targets the installed prototype or the owner-signed data app.
