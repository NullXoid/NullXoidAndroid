# NullXoid Edge development

## Current release and development order

**Edge 0.5.0 (18) and Models 0.3.3 (7)** · [Signed packages](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50675266938/artifacts/17385698248) · [Verification](VERIFICATION.md#persistent-memory) · [Memory guide](MEMORY.md) · [Phone checklist](JOURNAL.md#050-memory-checks)

Edge can now save reviewed facts in the encrypted vault. Open **Screens → Memory** after unlocking. Memory starts off. You choose which facts belong to one conversation or to all chats. Only manual input and your own messages can become saved facts. Restoring a backup pauses recall for review.

The last installed S23 build is 0.4.10. Its [69-message follow-up](S23-RELIABILITY-0410.md#installed-0410-through-discuss) covered both models. The [backlog](BACKLOG.md) tracks the citation, history, material, suggestion, acknowledgement and endurance issues. The next device check is the 0.5.0 upgrade and memory lifecycle on the S23, including generated replies with both models.

## Historical delivery · 0.4.10

**Edge 0.4.10 (17) and Models 0.3.3 (7)** · [Signed packages](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50666734701/artifacts/17382900882) · [Verification](VERIFICATION.md#chat-corrections-and-memory-prototype) · [Phone checklist](JOURNAL.md#0410-conversation-checks)

The signed 0.4.9 update ran on the S23 Ultra. All 44 live Discuss prompts received a visible answer. Both models incorrectly used an older journal preference after an unrelated topic change. The 0.4.10 correction preserves an explicit update in that chat while allowing an authorized historical question to cite the original entry. This version also narrows the material, tool and journal prompts. [Phone results and limits](S23-RELIABILITY-0410.md)

The 0.4.10 build included approval rules and a disposable SQLCipher prototype. Live persistent memory arrived in 0.5.0.

## Historical delivery · 0.4.9

**Edge 0.4.9 (16) and Models 0.3.3 (7)** · [Signed packages](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50660885914/artifacts/17380651592) · [Verification](VERIFICATION.md#empty-replies-and-longer-recall) · [Phone checklist](JOURNAL.md#049-conversation-checks)

A controlled S23 replay reproduced Gemma 4 spending its entire output budget on non-display channel events. Edge now handles short standalone updates separately and distinguishes empty attempts from clipped replies. The new 100-turn diagnostic produced 100 visible first replies and found the expected value in all 16 targeted checks on the S23 in a separate test process. [Reproduction, timing and limits](S23-RELIABILITY-049.md)

The [follow-up S23 validation](S23-RELIABILITY-0410.md) covered the signed update through Discuss and the Qwen diagnostic. The proposed user-managed memory screen belongs to a later release. Chat corrections in 0.4.9 never write a durable preference or change a journal entry.

## Historical delivery · 0.4.8

**Edge 0.4.8 (15) and Models 0.3.3 (7)** · [Signed packages](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50646808452/artifacts/17374661464) · [Verification](VERIFICATION.md#conversation-facts-and-journal-evidence) · [Phone checklist](JOURNAL.md#048-conversation-checks)

Discuss distinguishes prior facts from ordinary commands and questions. Direct lookups check the requested subject and avoid returning a bridge description as a price. An unsupported marker request can acknowledge missing information without disclosing whether a private entry exists. Both apps recommend Gemma 4 E2B for text chat, with manual model selection. The existing four files, context limits, catalog handoff and vault schema remain unchanged.

## Historical delivery · Four models

**Edge 0.4.7 (14) and Models 0.3.2 (6)** · [Signed packages](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50637053618/artifacts/17370278974) · [Verification](VERIFICATION.md#four-model-catalog) · [Installation](MODELS.md) · [S23 model comparison](S23-MODELS-047.md)

Catalog 2 adds Gemma 4 E2B and Qwen3 1.7B INT4. Both use at least the Conservative profile and leave Gemma 3 preferences intact. The S23 Ultra loaded all four models and generated sample replies with the vault locked. Next, compare longer conversations, mixed languages and memory use before choosing any default.

## Historical delivery · Conversation deletion and recall

**0.4.7 (13) · Owner test candidate**. [Signed package](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50633063439/artifacts/17369181415) · [Verification](VERIFICATION.md#conversation-deletion-and-direct-recall) · [Conversation deletion and recall checks](JOURNAL.md#047-conversation-checks) · [S23 model comparison](S23-MODELS-047.md)

Discuss can remove one confirmed conversation and quote eligible writer statements after empty replies. It uses direct evidence for focused journal questions and verifies attribution against the preceding reply. Schema 10 preserves existing records. The two catalog models and default context are unchanged.

## Historical delivery · Conversation formatting 0.4.6

**0.4.6 (12) · Owner test candidate**. [Signed package](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50623488544/artifacts/17365391570) · [Conversation checks](VERIFICATION.md#conversation-and-empty-reply-checks) · [Retest guide](JOURNAL.md#046-conversation-checks)

The [0.4.5 S23 observations](VERIFICATION.md#conversation-and-empty-reply-checks) exposed a prompt-sensitive 270M empty reply and repeated off-topic answers in both models. In 0.4.6, Discuss selects eligible chat quotations for short recall questions and retries an empty generation once. The fixed trial records blank outcomes independently. No change to schema 9, sharing policy, model catalog or default context size. Only an explicit grant lets the model use a journal entry. Keep both models experimental. Next, assess broader unscripted dialogue, ambiguous references and access-limit answers before changing the default or introducing a model.

## Historical delivery · Calendar 0.4.5

The [verified 0.4.5 build](VERIFICATION.md#private-planner-and-conversation-recall) passed all 15 jobs including the in-place update from 0.4.4 on a disposable emulator. The [signed files](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50613955744/artifacts/17361476308) belong to that run. The final APK SHA-256 is `202212be7221c6cbb1e4608f83c33060ba80f14ba14e271f6e53db54b3fa42b1`.

**0.4.5 (11)**. The owner brought private scheduling forward. [Calendar and activities](JOURNAL.md#calendar-and-activities) live inside the offline vault. The same update restores eligible history across citations, rechecks passage links and separates model trial answer checks from native completion. Schema 9 migrates in place. Keep both models experimental and retain the Prototype default. External calendars, reminders and automated actions remain out of scope.

The 0.4.4 S23 run completed all 40 primary synthetic turns. Neither model recovered cedar across the four profiles. In the journal tests, sharing returned the intended source, but the same-chat answer missed the marker. Fresh chats with future recall returned the correct marker and the edited value. These observations predate the fix. Repeat the [0.4.5 checks](JOURNAL.md#045-acceptance-additions) before qualifying a model.

## Historical delivery · Launcher 0.4.4

| Checkpoint | State | Evidence or next decision |
| --- | --- | --- |
| Launcher icon | Edge 0.4.4 (10), owner test channel. Artwork approved December 18, 2026 | APK SHA-256 `2b5125b2bb7fd12d70b55d9cb34a3e54e59b90a21ba12039f53a115c465cb68e`. [Source](https://github.com/NullXoid/NullXoidAndroid/commit/ab224e6f4392c62f56dac7a59eb8ef795f1b0d3d) · [Signed files](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50406708585/artifacts/17274239304) |
| Automated verification | All 15 jobs passed | Android loaded the new icon, rendered its themed layer and accepted the signed update over 0.4.3. [Workflow](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50406708585) · [Results](VERIFICATION.md#launcher-icon) · [100% images](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50406708585/artifacts/17275621856) · [145% images](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50406708585/artifacts/17276351283) |
| Owner testing | [Phone checklist](JOURNAL.md#visual-phone-checklist) · [Test 09 retest](JOURNAL.md#test-09-retest) | On December 18, 2026, the owner confirmed that Test 09 passed after updating to 0.4.3. Tests 01–08 and 11 passed on 0.4.2. That brings the phone total to 10 of 32. Test 10 (TalkBack), Tests 12–32 and all eight real-model and context combinations remain unconfirmed. |
| Model acquisition | Models 0.3.1 (5) installed separately | Browser download and verified-file handoff remain available. Existing Edge model files stay in place. |
| Model qualification | Gemma 3 270M experimental. Gemma 3 1B experimental, everyday-use candidate | Real-weight phone quality, latency, PSS and profile qualification remain open. |
| Calendar and activity planning | After the first journal release is accepted and a model qualifies | Decide scope for tasks, reminders, schedules and optional calendar access then. |
| Later work | Backlog | Time Warp, expanded Personal Universe and replay, optional progression/cosmetics, voice, media, additional validated runtimes and broader automation. |

The floating dock, swipes and Screens chooser share one navigation state. Date and title browsing, full-collection search, bounded previews and stable entry links remain available. The keyboard moves navigation into the header. The model ring follows runtime state, and the locked view hides private feedback. The optional scroll setting lives in the encrypted vault. Keep Edge offline, keep model acquisition separate and leave calendar work deferred until the journal and model gates are met. [Journal guide](JOURNAL.md) · [Vault and recovery](VAULT.md) · [Installer and certificate](SIGNING.md)

## Historical delivery · Navigation 0.4.3

| Checkpoint | State | Evidence |
| --- | --- | --- |
| Test 09 navigation update | Edge 0.4.3 (9), owner test channel | APK SHA-256 `e10df3ea2634cb2becf7be939f01ccd31fcc10efa82a6a52bb6d7448dbb4f9bf`. [Source](https://github.com/NullXoid/NullXoidAndroid/commit/75cf25fb0110370b738612ec5ce0d8149d06d51c) · [Workflow](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49939793523) · [Signed files](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49939793523/artifacts/17063887702) |
| Automated verification | All 15 jobs passed, including 41 JVM tests and 26 direct dock taps | [Results](VERIFICATION.md#test-09-navigation-update) · [100% images](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49939793523/artifacts/17063504474) · [145% images](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49939793523/artifacts/17064548108) |

## Historical delivery · Functional browsing 0.4.1

Edge 0.4.1 (7), owner test channel · APK SHA-256 `785e690d29f19f37d85a22bed81521004882c607c48beae7e6fa53b978cd2bc9`. [Source](https://github.com/NullXoid/NullXoidAndroid/commit/5d7382c029bd792943608e7782d3573a2cd583df) · [Workflow](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49311750090) · [Signed files](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49311750090/artifacts/16763861981)

## Historical delivery · Journal Edition 0.4.0

The owner-signed Edge 0.4.0 (6) APK comes from `a1c4c42a2a4a5ae074780f390c4cb4e03b6ffa2f` with SHA-256 `488b1a6a5c845ef08ed9de2dc7d3f4fbf283dba0f0a1b55049ec5f1bd5ccc14c`. All 10 workflow jobs passed, including fresh-install recovery, the previous 0.3.1 in-place update and the synthetic Journal, editor and Discuss screens. The next gate is real-weight evaluation and owner acceptance on the phone before calendar/planning begins. [Verification](VERIFICATION.md) · [Physical-phone checklist](JOURNAL.md) · [Build](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49173239777)



## Owner observations · Journal Edition baseline

The owner confirmed vault creation, restoration, locking, unlocking, journal creation, editing, deletion, local generation and manual import on the phone. The previously accepted prototype remains a separate owner-reported result. On 270M the owner observed repeated answers, missed topic changes and role echoes. On 1B the owner saw better conversation as well as repeated questions, topic loss, unsupported app/storage claims, unclear identity, an apparently incomplete answer and raw Markdown. The prior app had no journal retrieval. The owner did not report numerical performance, a complete browser-to-Edge 1B transfer, or a new airplane-mode 1B acceptance result.

The private journal remains the main release focus. Calendar entered owner testing with 0.4.5. Earlier milestone entries below retain their original implementation and evidence dates.

## Owner acceptance · December 13, 2026

Xase installed the prototype on a physical phone and reported that everything worked as intended and that no bugs were observed during that testing. This is user-confirmed functional acceptance of M1. The report did not supply per-case results, timings, memory measurements, a security audit, or recovery/failure-path evidence. Those gates are tracked independently. M2 continues from branch head `51817f90df0354c3a065f65ebd7e09dcdc8e492e`, preserving the tested runtime at `6af3a92a9484a228758e3eca9a74d90bc1a41ff3`.

## M2 vault checkpoint

The owner-signed installation is **NullXoid Edge Vault**, package `com.nullxoid.android.edge`, version 0.2.0 (3). The prototype can stay installed with its model copies. The two identities and update instructions are in [SIGNING.md](SIGNING.md). The signing transition was built and verified before personal storage was enabled. [Signing continuity check](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49136069644)

The vault now has device-authenticated setup and unlock, manual lock, a protected entry editor with encrypted drafts, and portable export and restore. SQLCipher holds entry text, timestamps, draft bodies, messages, attachments, filenames and indexes. Models stay in their own private directory. The Android screen-lock policy, backup format, recovery steps and migration behavior are in [VAULT.md](VAULT.md).

The owner's phone report above covers the prototype. The M2 test suite uses synthetic records and a disposable installation with a separate application ID. Formal device-specific biometric changes, manufacturer transfer behavior, traffic attribution and physical-phone performance require separate measurements.

## M3 models and encrypted chat

Edge 0.3.0 (4) adds private chat, an optional model downloader and installed-model deletion. `com.nullxoid.android.models` is a separate owner-signed APK. Manual import and the original native samples remain available. Chat history and drafts use schema v3 inside SQLCipher and are included in portable backups. The publisher check matched both immutable model revisions, filenames, sizes, digests and license fields. [Model and chat instructions](MODELS.md)

### M3 phone testing

On December 13, 2026, the owner reported that creating, restoring, unlocking and locking the vault all appear to work on the phone. The restore target and the checks performed on the restored contents were unspecified. Previous fresh-install and failure-path results are tracked separately in the [verification report](VERIFICATION.md).

The phone showed **Load on CPU** for Gemma 3 270M, confirming that Edge recognized an installed copy. The 1B downloader displayed **Publisher access was denied**. The owner reported signing in and accepting the terms in the browser. A successful 1B transfer back to Edge and an offline private reply on this phone still await confirmation.

The owner subsequently confirmed that creating, editing and deleting journal entries work as intended. The phone showed the 270M model selected and replies displayed in private chat. Several different prompts produced the same unrelated reply, and one reply echoed role labels. Track reply quality separately from entry CRUD. Neither airplane-mode operation nor 1B model installation was confirmed in this report.

The Models 0.3.1 update puts the signed-in browser and a Downloads file picker on the main screen. It verifies the chosen public model and returns it to Edge for independent verification. The optional resumable downloader and its repository-scoped read-token form are under **Advanced download options**. This update targets the Models package alone and works with the installed Edge 0.3.0 vault. [Phone instructions](MODELS.md)

### Edge screen navigation

Edge 0.3.1 opens on Notes on a fresh launch. Swipe left to Chat, then Models and Vault. Swipe right to go back one screen. Each screen scrolls independently. Hold an empty area and swipe up, or tap **Screens**, to open the named screen picker. Android Back and **Close** dismiss it. The picker uses static labels. Journal and chat drafts stay with their encrypted controllers. The owner requested this change after testing the single scrolling page. Physical-phone feedback on the new gestures is pending.

## Historical builds and evidence · M1–M3

For the swipeable interface, open the Edge 0.3.1 APK and choose **Update** over the installed **NullXoid Edge Vault**. That update keeps the existing vault and model storage under the same Android identity. NullXoid Models has its own package and update path. The original prototype can coexist with both apps. The GitHub Actions artifacts contain individual APKs and their checksums.

| APK in the artifact | Version | SHA-256 | Source and download |
| --- | --- | --- | --- |
| `NullXoidEdge.apk` · swipeable screens | 0.3.1 (5) | `dee45c77ec06dfb028b16a5d6ecad1c13f109c74b60641009754d37a26475ef5` | [Source](https://github.com/NullXoid/NullXoidAndroid/commit/39f0782f348f2baf5ea1f617c446a0de6bec23ae) · [Signed APKs](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49167507130/artifacts/16698583514) |
| `NullXoidEdge.apk` · M3 | 0.3.0 (4) | `0b8802ef950cc9d1acfc28bf48f23483baeab159c6a21b0e5fd60345df891ffe` | [Source](https://github.com/NullXoid/NullXoidAndroid/commit/5ebb11623e473f847c8df4e21d027b71d4230db2) · [Signed M3 APKs](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49141634112/artifacts/16687034970) |
| `NullXoidModels.apk` · browser download update | 0.3.1 (5) | `3588a7be99314323a80024dac001027ca6701ddb9cf6faec7be5eb53fb518992` | [Source](https://github.com/NullXoid/NullXoidAndroid/commit/3fee743e8a62cd4f4e79b1fdac5f1e6245af5a79) · [Signed APKs](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49162673776/artifacts/16696797013) |
| `NullXoidModels.apk` · earlier M3 companion downloader | 0.3.0 (4) | `33ecda49482d6dd7739895c038a1f59c42c40fa28f8d52ed239ae663cc62344c` | [Source](https://github.com/NullXoid/NullXoidAndroid/commit/5ebb11623e473f847c8df4e21d027b71d4230db2) · [Signed M3 APKs](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49141634112/artifacts/16687034970) |
| `NullXoidEdge.apk` · M2 | 0.2.0 (3) | `afcd25161728e58995d7ee64c4462da469a75a7c09956867611c48c86d9bcc55` | [Source](https://github.com/NullXoid/NullXoidAndroid/commit/af6a056f5db41796244de27093ca0148ec8d9646) · [Signed M2 APK](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49138148019/artifacts/16686257859) |

Fresh-install recovery on Android 15 restored a synthetic vault after removal of its original app and Keystore key. Wrong recovery codes and corrupted or interrupted imports preserved the existing vault. An in-place M2 to M3 upgrade retained the original data, device wrapper and UID. The separate downloader could neither open the vault's private file nor retrieve its key. On an Android-validated connection, Edge recorded zero bytes received and sent during two local-use samples lasting 13.270 and 11.443 seconds. The downloader control registered traffic in both directions. Both vault versions also passed a repeat check of the system PIN prompt, locking, private rendering and stale-work rejection after correcting the emulator input driver. All nine jobs passed in the final workflow. The evidence report lists the exact checks and the physical-phone and publisher-account gates still open. [Verification report](VERIFICATION.md) · [Final workflow](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49143759384)

## Historical roadmap · before the Journal Edition supplement

| Milestone | Deliverable |
| --- | --- |
| M4 | Encrypted journal search, user-approved recall, editable persona and correction/deletion propagation. |
| M5 | Local transcription, protected capture and offline readback. |
| M6 | Private planning and reminders, scoped external calendars and validated actions. |
| M7 | Companion regression, real-device privacy and performance evidence, migrations and release-readiness review. |

## Historical M1 checkpoint

The build commands and package identity in this section apply at the M1 commit. Use the [current build table](#current-builds-and-evidence) for the vault and downloader.

The prototype imports a local Gemma bundle, verifies and installs it in app-private storage, and offers two built-in prompts for native CPU inference. Its screen has controls to stop, run a fresh turn, switch installed models and unload. Backgrounding clears the response and requests teardown. The only content a user can enter is a model selection. Journal entries and free-form chat belong to the vault milestone.

### M1 source and build

The base is the 0.1.92 Home/Ask nightly, commit `08cdbe67dd68f74c2b0d4ae7a70d574880b046c9`. The later May 12 Companion APK identifies Forgejo source `11805d7011c6`, which the connected GitHub repository could not resolve. Work took place in a new checkout of the nightly. Integration with the later Companion source and its regression suite is pending. [Nightly source](https://github.com/NullXoid/NullXoidAndroid/pull/1) · [May 12 release notes](https://github.com/NullXoid/NullXoidAndroid/releases/tag/nightly-debug)

`edge/` is a separately openable Gradle project. It compiles the existing Companion Compose theme as source. Gradle does not link the Companion application, embedded server, hosted engines or authentication code into Edge. The prototype uses application ID `com.nullxoid.android.edge.prototype`, version `0.1-prototype`, code `1`. Its target is ARM64, Android 12 (API 31) and later. Compile and target SDK are 36.

Build from the repository root with JDK 17 and a configured Android SDK.

```sh
cd edge
sh checks/run-host.sh
./gradlew assembleDebug assembleRelease
adb -d install -r build/outputs/apk/debug/*.apk
adb -d shell am start -n com.nullxoid.android.edge.prototype/com.nullxoid.android.edge.EdgeActivity
```

On Windows, open `edge` in Android Studio or use `.\gradlew.bat assembleDebug` inside that directory. The debug APK is under `edge/build/outputs/apk/debug/`. The release build is unsigned. The feature-branch workflow builds both variants, checks both packaged manifests and uploads a debug-signed APK and its SHA-256 for testing. CI debug signing uses the runner's debug keystore. A durable signing key is required for updates that must retain the same installation across builds.

The verified build is commit `6af3a92a9484a228758e3eca9a74d90bc1a41ff3`. The artifact ZIP contains `NullXoidEdge-prototype-debug.apk` and `SHA256SUMS`. The APK SHA-256 is `e6906cb226b118cb474ef77054e2ae8156eb875321b254835666f712cb07c622`. Android's `apksigner` verified the debug APK's v2 signature. [Download the debug artifact](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49056698287/artifacts/16651483263) · [Build and verification log](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49056698287)

### Trying a model in the prototype

1. Obtain one of the exact files below through the publisher's model page, following its access and Gemma license terms. The app ships without weights or model-host credentials. Save the file somewhere the Android document picker can read.
2. Open NullXoid Edge, tap **Import model file** on the matching row, and select it. The picker only needs a temporary read grant. Allow at least the listed byte count plus 64 MiB of free app storage in addition to the source file.
3. Tap **Load on CPU**, then tap a sample question. **Stop** requests native cancellation. Once the screen shows **Ready on CPU**, either sample starts a new conversation. A second installed model can be selected from its row.
4. Tap **Unload**, or leave the app, to release the engine. A native operation that fails to acknowledge Stop within five seconds enters a blocked state. **Close prototype** ends this app process so it can be reopened safely.

| Publisher artifact and revision | Bytes | SHA-256 |
| --- | ---: | --- |
| [gemma3-270m-it-q8.litertlm](https://huggingface.co/litert-community/gemma-3-270m-it/tree/9d2093270fb5aa49a986b49b5779d763dde7b630) | 304,005,120 | `757e9119fa5bd667a2774fb470ac4afcd3190a21c677f8e69a5d6bc908abdd63` |
| [gemma3-1b-it-int4.litertlm](https://huggingface.co/litert-community/Gemma3-1B-IT/tree/6d54daa71cfbffba6b2843c08eeb1a27e7430bf0) | 584,417,280 | `1325ae366d31950f137c9c357b9fa89448b176d76998180c08ceaca78bba98be` |

The publisher lists the filenames and gated access. Public artifact metadata reports the size, revision and digest used by these prototype pins. On import, Edge bounds the provider stream, checks the privately staged bytes, and atomically moves the verified file within the same directory. It rechecks the private file before each load. Candidate status applies to both models until measured on hardware. [270M registry metadata](https://flutteredge.ai/docs/registry) · [270M pointer size and digest](https://huggingface.co/Illusionist5302/gemma-270/blame/main/gemma3-270m-it-q8.litertlm) · [1B artifact metadata](https://huggingface.co/prathameshchougale/saley-gemma-3-1b-it-litertlm/blob/main/README.md)

### M1 runtime and privacy decisions

LiteRT-LM is pinned to `0.20.1`. The compiled Android artifact contains Kotlin 2.4 metadata. Edge uses Kotlin/Compose compiler 2.4.0, AGP 9.1.1 and checksum-pinned Gradle 9.3.1 in its own build. Inference runs directly through the Kotlin API with a 512-token context cap, a 128-token output cap and the runtime's `:nocache` setting. [Pinned engine](https://github.com/google-ai-edge/LiteRT-LM/blob/v0.20.1/kotlin/java/com/google/ai/edge/litertlm/Engine.kt) · [Configuration](https://github.com/google-ai-edge/LiteRT-LM/blob/v0.20.1/kotlin/java/com/google/ai/edge/litertlm/Config.kt)

Each sample owns a disposable conversation. Stop calls `cancelProcess()`. The session waits for a terminal callback before releasing the conversation or replacing the engine. Generation IDs suppress obsolete callbacks. A separate timer can block further inference if teardown stalls, even when the native worker is occupied. [Pinned conversation API](https://github.com/google-ai-edge/LiteRT-LM/blob/v0.20.1/kotlin/java/com/google/ai/edge/litertlm/Conversation.kt)

Inspecting an intermediate APK identified four unnecessary background permissions. Its resolved LiteRT dependency graph also included Google Play AI Delivery, which exposed an asset-pack receiver and extraction service. The current build excludes the AI Delivery dependency at the LiteRT-LM boundary, and checks the resulting APK export list and permissions. Manual file inference calls the in-process native engine. [Dependency and manifest findings](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49056326963)

The source requests secure windows, disables automatic backup, and excludes cloud and device-transfer data. Model files live in the app's no-backup directory. The prototype stores no application transcript. It has no journal, vault key, recovery archive, downloader package or external calendar integration. Manufacturer backup behavior, network traffic, native logs and caches require device testing before making broader privacy claims.

### M1 acceptance evidence

| Gate | Status at this prototype |
| --- | --- |
| BASE-01 | GitHub nightly base and tree verified. Reconciliation with the later Forgejo or owner checkout remains pending. |
| BUILD-01 | Passed for the Edge debug and unsigned release APKs at the verified commit. The full multi-app build gate remains pending. |
| PRIV-01 | Packaged checks passed for both Edge variants. Their only requested permission is the app-specific signature permission for non-exported dynamic receivers. The launcher is the sole exported component. The checks confirmed the ARM64 JNI library, backup/cleartext settings and the absence of the listed server, HTTP, telemetry and Play delivery dependency families. |
| MODEL-02 | JVM checks passed for a bounded stream, incorrect size/digest, changed staging bytes, provider failure, interrupted import, stale staging cleanup and preservation of a previous installation. Android provider behavior on a phone remains pending. |
| MODEL-03 / MODEL-04 | JVM checks passed with a controllable runtime for token delivery, native-cancel invocation and acknowledgement, fresh turns, switches, stale callbacks, load errors and a stalled backend. Actual JNI execution, memory pressure and performance on the target phone remain pending. |
| PRIV-02 / PRIV-03 / PRIV-04 | On-device traffic, inter-app exposure, and filesystem/log/backup canary checks remain pending. |
| VAULT-01 / VAULT-02 / DATA-01 / DATA-02 | Encrypted user data, lock/key changes and fresh-install recovery are future milestones. |
| MODEL-01 / MODEL-05 / VOICE-01 / PLAN-01–03 / REG-01 / UPDATE-01 | Downloader, model quality, voice, planning, authoritative Companion regression and signed updates remain pending. |

#### Unmeasured M1 device checks

The original automated build ran without a physical phone or model weights. The later owner acceptance is recorded above. Model suitability, throughput, thermal behavior and detailed on-device failure handling have no individual measured result from that report.

On an ARM64 phone, record Android version, SoC, RAM, free storage, chosen model digest and power mode. In airplane mode, run a sample, stop it, run the next sample, switch models, background, reopen and unload. Record cold load time, first-token latency, generation rate and peak memory. Repeat with connectivity enabled and attribute any traffic to the appropriate UID. The first personal-data milestone is the encrypted vault with fresh-install recovery.
