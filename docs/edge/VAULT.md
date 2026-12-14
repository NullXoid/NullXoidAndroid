# Vault setup and recovery

Journal Edition adds encrypted entry titles, dates and revisions, organized drafts, explicit conversation grants, future-recall permissions, stable milestone IDs, response provenance and preferences. The 0.4.0 database used schema 5. Functional browsing uses schema 7 with encrypted ordering and search metadata. Portable backup includes those records in the existing authenticated archive and still requires the separate recovery key. See [Journal Edition](JOURNAL.md) for the current interface, migration and rehearsal instructions. Earlier sections describe the original vault format.


Install the owner-signed Edge APK using [the installation instructions](SIGNING.md). Set a secure screen-lock PIN, pattern or password on Android. The app also accepts a strong biometric when the device supports it. Open **NullXoid Edge Vault**, tap **Set up vault** and complete the Android authentication prompt. Create a test entry. Save it, lock the vault, unlock and reopen it. The editor stores its draft inside the vault between edits. In Edge 0.4.1, tap **New entry** on Journal to write. Swipe left for **Discuss**, or open **Settings → Vault and recovery** for backup, restore and the auto-lock timeout. **Lock vault** is in the header on unlocked screens.

## Journal browsing and capacity

The vault accepts up to 20,000 entries, subject to a 64 KiB limit per original and a 256 MiB database limit. Outlines, indexes, chat and attachments also consume database space. Normal writing, saving a discussion answer and staged recovery apply the same entry-count limit. A failed save leaves the draft available. The portable archive retains its separate bounded header and envelope.

Ordering, dates, optional Unicode search keys and grant relationships stay in SQLCipher. The migration from 0.4.0 validates the previous schema and builds the encrypted indexes in a transaction. An encrypted format stamp identifies the Unicode and platform rules used to build the keys. A changed format rebuilds them from the originals. An unchanged current-format vault opens without reading all originals. Recovery additionally checks authenticated bytes, canonical schema, foreign keys, record limits and derived index consistency before promotion. The local time zone affects browsing labels and lookup ranges. Canonical entry and milestone timestamps stay intact.

## Back up

1. Open the vault and tap **Create encrypted backup**. Save a new `.nxvault` document in the Android file picker. Choose a location that will survive losing the phone.
2. Edge generates a new random recovery code for each export. Record all eight groups of eight hexadecimal digits in a safe place separate from the archive. Retype the code to confirm that you have it before Edge writes the archive.
3. Wait for confirmation that the export finished. Keep the archive and its matching recovery code. A later export has its own code. An interrupted export can leave a partial file at the selected provider. Keep the earlier known-good backup and export to a fresh destination.
4. To check the pair, restore into a second installation or device with a secure screen lock, using a synthetic entry first. A matching code and archive are required if the original device key is lost. Continuing setup without a backup leaves no portable recovery copy.

## Restore

On a fresh install, or from the vault screen of an existing install, tap **Restore encrypted backup**. Select the archive, enter its recovery code and complete Android device authentication. A successful import replaces the selected vault with the verified snapshot, including its drafts and attachments. Back up newer edits in the destination first if they matter. If the code or file fails validation, the current vault remains selected. Downloadable model weights are separate and can be re-imported from their original files.

## Storage and key decisions

* SQLCipher for Android 4.21.0, with AndroidX SQLite 2.7.0, encrypts the complete database with a random 256-bit vault key. Related tables and indexes live inside it. Rollback journal mode, memory-only SQLite temporary storage and encrypted snapshot staging avoid a plaintext database export. Local wrapper files contain a random identifier and authenticated ciphertext. The app stores the selected lock timeout outside the vault. Directory sizes and filesystem timestamps can still reveal approximate usage.
* Android Keystore wraps the database key using AES-256-GCM with strong biometrics or device credentials and an unlocked device. The UI requests explicit authentication on unlock. The wrapping-key authorization window is 60 seconds. Private content disappears when the app backgrounds. Screen-off and manual lock immediately revoke access. The default inactivity timeout and background grace are one minute. The policy also offers immediate background lock or five minutes. The key and plaintext records exist in app memory during use. Lock revokes access, clears visible state and releases the database and mutable key buffers.
* Nimbus JOSE+JWT 10.11.1 creates a versioned compact JWE in each backup (direct AES-256-GCM) under the generated user recovery key. Its authenticated manifest contains the database key, exact ciphertext length and SHA-256 hashes of the ordered 1 MiB database blocks. The SQLCipher snapshot remains encrypted in transit, on disk and in staging. Edge verifies the envelope, each block and the SQLCipher integrity/schema before switching to a complete new database and device-key wrapper.
* Setup and recovery use only app-private storage and the user-selected document provider. No recovery service holds a copy of the user's code. Vault size is capped at 256 MiB and attachments at 8 MiB each. This milestone exposes journal entry editing. Attachment storage is exercised with synthetic fixtures.
* Schema version 2 reads the version 1 encrypted entries schema and upgrades it transactionally. Recovery commits by atomically replacing a pointer to a complete generation. A damaged, unsupported or unrecognized database is retained for recovery. Source snapshots, previous generations and private temporary files contain SQLCipher ciphertext or wrapped key material.

M3 upgrades schema v2 to v3 in a transaction. The selected chat and per-chat drafts persist alongside the encrypted message records. A supported earlier archive can be restored and upgraded in staging. Use the same or a newer compatible Edge version to restore a backup.

The [Android test runner](../../edge/checks/vault-device-check.sh) exercises this sequence on a fresh disposable emulator using the separate debug test ID. Its recovery and lock results are in the [verification report](VERIFICATION.md).
