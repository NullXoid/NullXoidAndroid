# Android installation identities

Edge **0.5.0 (18)** keeps the Android package and owner certificate. Keep a current encrypted backup and its separate recovery code before updating. Choose **Update** with NullXoidEdge.apk from the [signed archive for commit 84f3540](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50675266938/artifacts/17385698248) to update 0.4.10 (17) in place. The first unlock migrates the database to schema 11. Models 0.3.3 (7) is unchanged. No model download is needed. [Checksums and build results](VERIFICATION.md#persistent-memory)

## Earlier 0.4.10 update

Edge **0.4.10 (17)** uses the same Android package and owner certificate. Use the [signed archive for commit 873e195](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50666734701/artifacts/17382900882) to update Edge in place over 0.4.9 (16). Keep your encrypted backup. Models 0.3.3 (7) is byte-identical and no model download is needed. Schema 10 and catalog 2 remain unchanged. The SQLCipher memory prototype is confined to instrumentation tests. [Checksums and build results](VERIFICATION.md#chat-corrections-and-memory-prototype)

## Earlier 0.4.9 update

Edge **0.4.9 (16)** uses the original Android package and owner certificate. Install only the [signed Edge update](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50660885914/artifacts/17380651592) over 0.4.8. Keep the encrypted backup and use **Update**. The companion Models package is byte-identical to 0.3.3 (7). No new weights are needed. Schema 10 and catalog 2 remain unchanged. [Checksums and build results](VERIFICATION.md#empty-replies-and-longer-recall)

## Earlier 0.4.8 update

Edge **0.4.8 (15)** and Models **0.3.3 (7)** use the existing package IDs and owner certificate. Install the [signed updates](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50646808452/artifacts/17374661464) in place. Edge keeps schema 10 and catalog 2. Existing 0.4.7 build 14 model files stay valid. Models 0.3.3 adds the same recommendation to its chooser. [Checksums and build results](VERIFICATION.md#conversation-facts-and-journal-evidence)

## Earlier 0.4.7 update

Edge **0.4.7 (14)** and Models **0.3.2 (6)** use the existing owner certificate and package IDs. Install both [signed updates](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50637053618/artifacts/17370278974) in place for catalog 2. Confirm the version codes if Edge already reports 0.4.7. Build 13 has the earlier two-model catalog. Build 14 keeps schema 10 and adds two model options. Keep an encrypted backup before the first vault unlock on 0.4.7, which upgrades older schema 9 vaults. [Installation results](VERIFICATION.md#four-model-catalog)

## Earlier 0.4.6 update

Edge 0.4.6 (12) updates the owner-signed 0.4.5 (11) app in place and keeps schema 9. The existing model files, journal grants and private calendar stay in the same vault. Back up first. Choose **Update** and cancel any signing conflict. Never uninstall to resolve an update failure. The workflow checks the exact 0.4.5 package before the upgrade.

## Earlier schema change

For 0.4.5 (11), keep the existing vault and install only the verified owner-signed ARM64 package over 0.4.4 (10). Make a backup before the first unlock upgrades schema 8 to 9. Check the certificate below and choose **Update**. Avoid downgrading or clearing storage. Leave Models and Companion in place.

## Prior launcher build

For the launcher icon, install Edge 0.4.4 (10) as an update to the existing owner-signed Edge. Keep the prototype, Models and Companion installed. Android should offer **Update**. If it reports a signing conflict, cancel the installer and check the package and signer using the process below. Keep the current vault and model files in place. Do not uninstall or clear storage. Edge 0.4.2 through 0.4.4 use schema 8. Keep a known-good encrypted backup and its matching recovery code separate. Avoid downgrading after migration.

The distribution check compares the public certificate on both release APKs. When the previous owner artifact is available, the workflow also uses a fresh emulator to exercise Android's package installer with the actual release pair. A separate authenticated update fixture checks encrypted records, drafts, the device-key wrapper and private model-directory bytes. [Build-specific results](VERIFICATION.md#launcher-icon)

The M1 prototype installs as `com.nullxoid.android.edge.prototype`. Its runner-generated Android debug certificate has SHA-256 `04dcb1c413b99c0a90adbf56dd820270f32bca691550a044436f53096bd18d8e`. The original ephemeral runner's private key was not retained by the build. Android requires signing continuity for an in-place update.

The personal-data build has a separate ID, `com.nullxoid.android.edge`. Install its owner-signed APK alongside the prototype. Its launcher label is **NullXoid Edge Vault**. Android allocates it a separate private directory and UID. Your existing installation and imported weights stay available in the prototype. Select the original licensed model file from Downloads to import it into the new installation. A source file that has already been removed from Downloads can be obtained again from its publisher. No app-data copying or automatic uninstall is part of this transition.

The repository owner's existing Android signing credentials supply the durable certificate, SHA-256 `67c1a0b4f47e9937a18e687d45b1fbc5d5936f3a50422deb6e7a3d820fcb53ab`. The feature workflow checks that public fingerprint and signs only the validated non-debuggable APK in a separate job without a project checkout. Future versions retain the owner certificate and package ID and increment the version code. The owner should retain the original keystore and its passwords in their existing secure backup. Debug/instrumentation builds use the distinct `.testbuild` ID.

Install the owner APK using the Android package installer or `adb -d install -r NullXoidEdge.apk`. Subsequent owner builds update the same package. If Android reports a signer conflict, stop and compare the APK's signing certificate with `apksigner verify --print-certs NullXoidEdge.apk`. Keep the existing data installation until a verified backup is available.

Version 0.3.0 (4) of **NullXoid Edge Vault** updates the owner-signed 0.2.0 (3) vault in place. **NullXoid Models** installs separately as `com.nullxoid.android.models` under the same owner certificate. Each app has a separate Android UID. Install the Edge APK to use a vault or to import files manually. Install the Models APK to acquire models from the catalog. The CI artifact includes both APKs and their SHA-256 checksums.

Edge 0.3.1 (5) updates the owner-signed 0.3.0 (4) vault in place. Select the Edge APK and tap **Update** for the swipeable screens. Keep the existing Models installation for downloads.
