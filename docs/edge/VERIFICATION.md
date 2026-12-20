# Edge vault and model checkpoint evidence

## Persistent memory

[Source](https://github.com/NullXoid/NullXoidAndroid/commit/84f35401f44ccc4d4172d931add60a3a2cb44cf0) · [GitHub Actions](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50675266938) · [Owner-signed archive](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50675266938/artifacts/17385698248) · [Memory guide](MEMORY.md) · [S23 checklist](JOURNAL.md#050-memory-checks)

| Signed APK | SHA-256 |
| --- | --- |
| Edge 0.5.0 (18) | `78875a55fc3940838c337aa1929792c52e3a89fd45b048d49e52e75e6e84a24e` |
| Models 0.3.3 (7), unchanged | `f6ee69ca4b466aadb7e2f03e2cf21ae55ed33c63181dd0130e796649b5d1e5a8` |

The GitHub archive digest, APK checksums, owner certificate, v3 signatures and package names were verified locally. Edge is a non-debuggable ARM64 release with no internet permission. The release DEX files and native libraries matched the local build. The earlier disposable memory implementation and fixture table were absent from the release bytecode.

All 92 JVM tests passed locally and on GitHub, including 67 Edge tests and 25 downloader tests. All 15 workflow jobs passed. The schema 7 recovery and older upgrade and recovery jobs needed a fresh emulator on the same commit. Separate offline checks against the release classes passed 240 memory cases covering six topics and four history lengths up to 123 intervening exchanges, plus 120 chat and journal cases. The 116-prompt replay matched the 0.4.10 routes and direct answers, including 76 direct results. These are model-independent tests.

Android accepted the owner-signed 0.4.10 to 0.5.0 update and kept the same UID on a disposable emulator. Separate instrumentation tests exercised upgrades from schemas 2, 3, 5, 7 and 10. They checked that memory starts off and empty. The encrypted memory tests covered writer provenance, chat scope, stale writes, expiry, deletion, removal of linked replies and paused recall after backup recovery. Discuss recalled a synthetic project code in another chat using a test session. The [standard](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50675266938/artifacts/17386596902) and [large-text](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50675266938/artifacts/17386750664) screen suites used fictional content.

The last S23 installation was [0.4.10](S23-RELIABILITY-0410.md#installed-0410-through-discuss). Live 0.5.0 checks with Gemma 4 E2B and Qwen3 1.7B remain pending. The [backlog](BACKLOG.md) lists existing open issues.

## Chat corrections and memory prototype

[Source](https://github.com/NullXoid/NullXoidAndroid/commit/873e19523f6a1079e0cc03f32418d8b50dd7f1f5) · [GitHub Actions](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50666734701) · [Owner-signed archive](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50666734701/artifacts/17382900882) · [Phone checklist](JOURNAL.md#0410-conversation-checks) · [S23 comparison](S23-RELIABILITY-0410.md) · [Memory design](MEMORY.md)

| Signed APK | SHA-256 |
| --- | --- |
| Edge 0.4.10 (17) | `a51835119c34e04fd1e7dd3c814c8d6b417f00171adf1457f91d589f018f69ac` |
| Models 0.3.3 (7), unchanged | `f6ee69ca4b466aadb7e2f03e2cf21ae55ed33c63181dd0130e796649b5d1e5a8` |

The archive digest matched GitHub. Both APKs matched the packaged checksums, expected owner certificate, v3 signatures and application IDs. Edge is a non-debuggable ARM64 build without internet permission. Its four DEX files and six native libraries match the local release build byte for byte. The disposable memory implementation and its test table are absent from release bytecode. Android accepted the owner-signed 0.4.9 to 0.4.10 update in place on a disposable emulator and retained the UID.

All 86 JVM tests passed locally and in GitHub Actions, including 61 Edge tests and 25 downloader tests. The 116-prompt host replay produced 76 direct answers and 40 generation routes. Both stale preference cases from the installed 0.4.9 session now identify the corrected chat preference. All 120 checks in a separate host test of five subjects and four conversation lengths matched the required answer prefixes.

The signed S23 installation and 44 live Discuss messages were on 0.4.9. The 0.4.10 S23 trials ran the local release code in a separate process. These different checks and the remaining limits are described in the [S23 comparison](S23-RELIABILITY-0410.md).

The disposable Android tests exercised an encrypted 200-message conversation, a 5,000-entry journal with recovery, and the consent-based memory prototype across a database reopen. The memory checks included cancellation, source restrictions, a stale revision, rollback on loss of the unlocked session, expiry, forgetting and source edits. The 0.4.10 release uses schema 10.

All 15 GitHub Actions jobs passed. Two emulator jobs initially timed out waiting for the Android lock screen to clear. The [upgrade and recovery checks](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50666734701/job/156346020956) and [schema 7 checks](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50666734701/job/156346021353) passed on fresh emulators with the same commit. The [signed update](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50666734701/job/156342560390) and [encrypted memory checks](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50666734701/job/156343369561) passed on the first run.

## Empty replies and longer recall

[Edge 0.4.9 (16)](https://github.com/NullXoid/NullXoidAndroid/commit/46fee6e00ac69da4b31aa5d73f111fca447bce38) · [Owner-signed packages](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50660885914/artifacts/17380651592) · [Build checks](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50660885914) · [Phone checklist](JOURNAL.md#049-conversation-checks) · [S23 investigation](S23-RELIABILITY-049.md)

| Signed APK | SHA-256 |
| --- | --- |
| Edge 0.4.9 (16) | `b7fd8d62fd14bb96d98103fd394466798fbb52ba9cfa4cc11b7fd65dbe991077` |
| Models 0.3.3 (7), unchanged | `f6ee69ca4b466aadb7e2f03e2cf21ae55ed33c63181dd0130e796649b5d1e5a8` |

All 75 JVM tests passed locally and on GitHub. The compiled lookup code matched the 44 prior direct answers and notices in a 72-case host replay, using the same synthetic history, source grants and prior generated replies. The host replay selects prompt routes for the other 28 questions. It does not generate model text.

The signed archive matched GitHub's digest. Both APKs matched their checksums, v3 signatures, expected owner certificate and package identities. Edge includes the ARM64 libraries and has no internet permission. Android accepted the signed 0.4.8 to 0.4.9 update on a disposable emulator and retained the UID. Subsequent [in-place installation and Discuss checks on the S23](S23-RELIABILITY-0410.md) confirmed the installed digest and identified a stale answer after a topic change.

The S23 run used 0.4.9 development classes in an isolated process. It produced 100 visible first replies with Gemma 4 and found the expected values in all 16 targeted checks. The journal prompts used synthetic passages. Separate automated checks exercise current-chat corrections, cross-chat isolation, edit and revocation through SQLCipher. The 100-turn encrypted transcript test uses invented assistant replies to test storage and recall independently of model inference.

The new encrypted long-chat test passed on a disposable Android emulator. It reopened 200 message rows, checked an early stage-name correction across the old row and character cutoffs, resolved a favorite color against a journal value, and checked middle and end markers, chat isolation, source editing, invalidation and revocation. A separate 5,000-entry journal passed browsing and recovery checks. The emulator recorded 6,075 microseconds for a sample lookup among 625 authorized entries. This is an emulator measurement. In the independent upgrade tests the same-signer fixture retained the wrapping key record and vault data.

All 15 GitHub jobs passed. The standard and large-text interface checks exercised lock redaction, drafts and navigation. The synthetic test markers were absent from the checked logs. Full accessibility and hour-long endurance qualification remain open.

## Conversation facts and journal evidence

[Edge 0.4.8 (15) and Models 0.3.3 (7)](https://github.com/NullXoid/NullXoidAndroid/commit/b29043a93226f4778ad2e09f03998a50fa3fb7b1) · [Owner-signed packages](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50646808452/artifacts/17374661464) · [Build checks](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50646808452) · [Phone checklist](JOURNAL.md#048-conversation-checks)

| Signed APK | SHA-256 |
| --- | --- |
| NullXoidEdge.apk | `26a91c3e054c687aeba8393d710db98fcd773060354e35fbc928cefbebfdffde` |
| NullXoidModels.apk | `f6ee69ca4b466aadb7e2f03e2cf21ae55ed33c63181dd0130e796649b5d1e5a8` |

The preceding 0.4.7 build 14 S23 Ultra tests exposed two reproducible problems. A request for a stage name in one word could displace the name itself. A price query could quote a sentence about a completed bridge with no price. Both appeared with Gemma 4 E2B and Qwen3 1.7B. The 0.4.8 tests include both sequences, corrections, clean empty turns, an amount tied to a different purchase, durations, tentative work, marker edits and missing information.

All 69 JVM tests passed locally and on GitHub. The two release APKs passed archive, checksum, package identity, v3 signature and owner certificate checks. Edge is ARM64 and has no internet permission. Only Models requests internet access.

All 15 GitHub jobs passed. The standard-size interface test initially timed out waiting for the emulator's Android credential field to gain focus. It passed on a fresh emulator with the same code. The large-text interface test passed on the first run.

Android accepted the owner-signed upgrade from 0.4.7 build 14 to 0.4.8 build 15 on a disposable emulator and kept the app's UID. A separate encrypted test vault exercised the repeated requests, private and shared marker, finished work, material, missing price, source edit, revocation and database reopen. The downloader test checked the Gemma 4 recommendation and manual selection of another model.

I also replayed 72 synthetic inputs from the earlier S23 session through the compiled 0.4.8 lookup code on the host. The replay reconstructed chat history with supplied passages and prior synthetic replies for generated turns. It checked 44 direct answers and 28 prompt routes. Both repeated stage-name cases recovered Rowan. The price queries acknowledged missing information, and the label stayed out of all ten unavailable-marker replies. This replay did not run the models or install 0.4.8 on the S23.

### Follow-up on the S23 Ultra

Both 0.4.8 and Models 0.3.3 were subsequently installed and verified over wireless ADB. The 72 comparable Discuss cases included 44 direct responses matching the host replay and 28 model-generated replies. All ten restricted marker checks produced zero citations and withheld the value. Two extra price checks identified the $42 bridge cost alongside a separate $16 lunch. Across 75 sends, 74 replies were captured. One missing-price status was visible during scrolling without a verifiable answer or source count. An identical recheck with the same entry and a fresh one-chat grant succeeded.

Gemma 4 required one retry after the walnut desk statement. Qwen3 returned an unrelated fragment. Both recovered walnut on the follow-up. The separate five-turn synthetic trials across three profiles produced 30 visible replies and 15 of 15 automatic matches for Gemma versus 9 of 15 for Qwen. See the [0.4.9 investigation](S23-RELIABILITY-049.md) for the controlled reproduction.

## Four model catalog

[Edge 0.4.7 (14) and Models 0.3.2 (6)](https://github.com/NullXoid/NullXoidAndroid/commit/543cfa8feda2b7d630a598648b61bb8616f7f948) · [Owner-signed packages](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50637053618/artifacts/17370278974) · [Build checks](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50637053618) · [S23 comparison](S23-MODELS-047.md)

| Signed APK | SHA-256 |
| --- | --- |
| NullXoidEdge.apk | `ab2a9aed2e19a019a629a85b2411795bcd64d9b1a1fe551d52a0daa5dd9e972a` |
| NullXoidModels.apk | `5a4f40f8f72fcfc2270e38afa0c622112ff2c47925e60026e37f6526c77da4ff` |

All 15 GitHub jobs passed, including 61 JVM tests. The large-text UI and recovery jobs passed on fresh emulators after the initial Android test lock screens failed to unlock. The source and signed packages stayed the same.

The build checked the four publisher records, exact revisions and digests. The signed update job verified Edge build 13 to 14 on a disposable emulator. Both release packages passed the owner certificate and v3 signature checks. Only the downloader requests internet access.

On December 20, 2026, Android on the S23 Ultra accepted the Edge updates from 12 to 13 to 14 and the Models update from 5 to 6. Each package retained its UID. Both installed APK digests matched. The Models chooser listed all four files. Edge imported each new file from Android's document picker, reported successful verification and loaded it on CPU. Switching from Qwen3 to Gemma 4 preserved the 1,024-token context and 256-token output cap. Both generated three colors and all seven weekdays in sequence. Switching to Gemma 3 270M and 1B restored the 512/128 profile, and each returned three colors. After unloading and a cold restart, all four entries offered **Load on CPU**.

These device checks used the built-in samples with the vault locked. The separate 18-prompt runs per new model used fictional text. Neither test verified the owner's encrypted records, migration at first unlock or Discuss behavior on this device.

## Conversation deletion and direct recall

[Edge 0.4.7 (13)](https://github.com/NullXoid/NullXoidAndroid/commit/b5169ba40924b57863a7ac0704fd46e5d63a51c1) · [Owner-signed package](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50633063439/artifacts/17369181415) · [Build checks](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50633063439) · [Retest guide](JOURNAL.md#047-conversation-checks) · [S23 model comparison](S23-MODELS-047.md)

The owner APK SHA-256 is `5f060ad8d2dec80e4296bc61d2ab4f0a2bf000dabcd5ab5c0e9a498cbd7e56ce`. I checked the signed archive digest, v3 signature, owner certificate, ARM64 package, permissions and version. Android accepted the previous owner-signed 0.4.6 release followed by 0.4.7 on a disposable emulator and preserved its application UID. Vault schema 10 adds a table of message references. It cannot distinguish the reason for old missing answers, so no old gaps are automatically marked for recall.

The [first run](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50631978789) passed 58 JVM tests and the encrypted deletion, empty turn, schema migration, recovery and model boundary checks. Both interface tests reached a fresh chat after cancellation and confirmation checks. They later expected a sample transcript that the test worker wrote directly to storage while the UI retained its empty page. The fixture now releases that page after seeding. The second build produced the same signed APK byte for byte.

All 15 jobs in the final workflow passed, including the 58 JVM tests, the encrypted schema 9 to 10 upgrade fixture, clean empty turns, individual chat deletion, cancellation, journal permissions, planning, recovery, model boundaries and both text sizes. Two jobs passed on a fresh emulator retry without code changes. The legacy M2 test initially timed out at Android's credential editor. The large-text test initially failed a Journal swipe assertion after the new chat checks. The separate signed update check verifies package installation and UID continuity. The encrypted fixture exercises the data migration.

The S23 comparison used a temporary program with synthetic text and the current LiteRT-LM runtime. It did not install 0.4.7, authenticate to the owner's vault or qualify a third catalog model. Retest on a backed-up device after upgrading.

## Conversation and empty reply checks

[Edge 0.4.6 (12)](https://github.com/NullXoid/NullXoidAndroid/commit/59906e308b184344af89aa06c9975cc198956230) · [Signed package](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50623488544/artifacts/17365391570) · [Workflow](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50623488544) · [Retest guide](JOURNAL.md#046-conversation-checks)

The SHA-256 of **NullXoidEdge.apk** is `f239a5413afbef48dc631822a685bc57889e6ebfff7f0316818a2f8e04ea98eb`. The package has version code 12, the existing owner certificate and ARM64 native libraries. Local verification covered the artifact digest, APK digest, v3 signature, package, version and permissions. The Edge manifest lists biometric use and an app-private receiver permission. Neither internet nor system calendar access is requested.

**0.4.5 baseline.** On the Galaxy S23 Ultra, 1B returned 20/20 primary replies. The 270M model returned 12/20. On each profile it stopped at the fourth turn and did not reach the fifth. The interruption also occurred on all six repeat trials. Each stopped attempt reported one decoded token without first text. The two earlier eligible exchanges were in the rendered prompt at the material question. None of eight primary runs returned cedar. Previously unshared entries staying out of retrieval passed the permission test. A new grant corrected a previous wrong marker answer in the same conversation.

**Controlled comparison.** The earlier system instruction plus the topic-change request alone reproduced an empty 270M completion. The same request without that instruction returned a color. Replaying earlier identity answers caused both models to repeat the identity even with the answer nearby. Presenting the writer’s original words with the question recovered the material. These experiments do not identify the decoded token or prove a general failure of the model runtime.

**Method.** A temporary ADB test process loaded the signed 0.4.6 APK, its matching LiteRT native libraries and the catalog-verified model files on the S23. It exercised the actual prompt builder, inference session, native engine and the trial’s questions, using synthetic messages. It did not install an update, open the owner's vault, or test UI rendering. Recheck real UI and lock behavior separately. Use the emulator suite for isolated storage and upgrade coverage.

| Signed S23 check | Measured result |
| --- | --- |
| Same five questions, two models and four profiles | 40/40 visible replies and 40/40 expected prompt order flags |
| Material from the previous user message | Cedar in 8/8 primary trials. The WRITER path places the writer's relevant words in the current request. |
| Topic change | 270M returned red. 1B returned blue. Both answered on all four profiles. |
| Absent birthday | Both models declined to give a date in all profiles. |
| Identity | Both named themselves. Neither fully described the difference between chat, private journal text and deliberately shared text. |
| Separate standalone color request | 270M returned no text on the first attempt and produced Azure on the one permitted retry. 1B returned blue directly. |
| Eight additional Prototype cases per model | Both models recovered the correct wood, park, group, suggested tool, backpack color and corrected room number. Both withheld an unknown family date and switched to naming a planet. |

The 66 measurements comprise 40 fixed questions, 10 development controls and 16 additional checks. The controls include a different material, an earlier name, an assistant suggestion, the standalone color request and a synthetic authorized passage. This is a small, English-only sample. The model catalog and context default are unchanged. Evaluate longer conversations, unsupported claims and memory use on equal terms before replacing a model.

All 15 GitHub Actions jobs passed, including 53 JVM tests. Android accepted the actual owner-signed 0.4.5 → 0.4.6 update in place and preserved the UID on a disposable emulator. The current build passed permission, private planner, recall, cancellation, model isolation, encrypted recovery, interface and large-text checks. The legacy M2 recovery job uses the older fixture APK. The first two attempts timed out at the emulator lock screen before different tests. The entire job passed on the third attempt without any code change.

## Private planner and conversation recall

[Edge 0.4.5 (11)](https://github.com/NullXoid/NullXoidAndroid/commit/53f042b85b3715ee065448fe519639deb9084236) · [Owner-signed APK archive](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50613955744/artifacts/17361476308) · [Workflow](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50613955744) · [Retest guide](JOURNAL.md#045-acceptance-additions)

Identify this build by the SHA-256 of **NullXoidEdge.apk** inside the archive, `202212be7221c6cbb1e4608f83c33060ba80f14ba14e271f6e53db54b3fa42b1`. The earlier layout also used code 11 and is superseded. The signed ARM64 app verified locally under APK signature scheme v3 with the existing [owner certificate](SIGNING.md). The package check found only biometric and app-specific receiver permissions. The separate Models APK stays at 0.3.1.

The initial [verification](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50611009230) exposed an old schema 8 expectation after the migration to schema 9 and a race between keyboard insets and accessibility window publication. The [test corrections](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50612431090) retained the wrapper check, required schema 9 and waited for a matching visible keyboard. All 15 jobs passed on that revision. At 145% text size the calendar still needed sideways scrolling on the test phone. The final change fits seven days in 336 dp or more and tests the first seven dates together.

All 15 jobs passed on the final revision. The 46 local JVM tests passed across Edge and Models. Android's package manager updated the original owner-signed 0.4.4 in place and retained the app UID. The emulator suite passed private planning and recall, permission changes, model isolation, draft preservation and recovery of a 5,000-entry encrypted journal. The [standard layout](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50613955744/artifacts/17361607687) and [145% text layout](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50613955744/artifacts/17361203267) both passed the seven-day visibility check in both themes.

The Android checks use disposable installations and synthetic entries. Model weights stay on the owner device. The S23 results on 0.4.4 remain baseline observations. Answer accuracy, multi-turn behavior with installed weights and the owner's vault update on 0.4.5 await the physical retest.

## Launcher icon

[Edge 0.4.4 (10)](https://github.com/NullXoid/NullXoidAndroid/commit/ab224e6f4392c62f56dac7a59eb8ef795f1b0d3d) · [Signed files](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50406708585/artifacts/17274239304) · [Workflow](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50406708585)

On December 18, 2026, the owner chose the mirrored design with the bright crescent on the right. The silver orbit crosses the violet rim at the lower left, forming the X without a separate stroke. The icon previews shared one test version during review. Identify the revised APK by source `ab224e6f4392c62f56dac7a59eb8ef795f1b0d3d` and SHA-256 `2b5125b2bb7fd12d70b55d9cb34a3e54e59b90a21ba12039f53a115c465cb68e`.

![Violet eclipse with a silver orbit](../../edge/src/main/res/drawable-xxxhdpi/ic_edge_mark.webp)

- [Android icon test](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50406708585/job/155525977978) resolved the launch activity, rendered its adaptive icon and checked for violet and silver pixels. On Android 15 the monochrome layer also rendered with opaque and transparent areas. Local mask previews covered circles and rounded squares. The launcher’s appearance on the owner’s phone remains unconfirmed.
- [Update check](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50406708585/job/155524119712) installed the delivered owner-signed 0.4.3 APK on a disposable Android image. Android accepted the new package in place and kept the same UID. The ARM64 APK retains the owner certificate, existing package, launcher label and offline permissions. The downloaded archive, both APK checksums, v3 signature, manifest and exact revised WebP were verified independently.
- The checks included 41 JVM tests, encrypted recovery, navigation and downloader isolation. Synthetic UI captures cover [100%](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50406708585/artifacts/17275621856) and [145%](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50406708585/artifacts/17276351283) font scaling. The installed Models app requires no update. The launcher update leaves the vault format, model path, permissions and runtime settings unchanged.
- All 15 jobs passed after two recovery checks ran again on the same commit. On the first attempt, the Android lock screen stayed up on both disposable emulators before the [M2 restore reopen](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50406708585/job/155525977842) and [M3 wrapper loss](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50406708585/job/155525977884) cases could begin. The [M2](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50406708585/job/155530897637) and [M3](https://github.com/NullXoid/NullXoidAndroid/actions/runs/50406708585/job/155530897525) checks passed on fresh emulators. The cause of the intermittent lock-screen failure remains open. Both UI runs passed the app credential prompt on the first attempt.
- Phone results carry their original build numbers. The owner previously confirmed 01–08 and 11 on 0.4.2 and the Test 09 retest on 0.4.3. No additional phone test, TalkBack or real-weight model result follows from this build.

## Test 09 navigation update

[Edge 0.4.3 (9)](https://github.com/NullXoid/NullXoidAndroid/commit/75cf25fb0110370b738612ec5ce0d8149d06d51c) · [Verification](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49939793523) · [Owner APK bundle](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49939793523/artifacts/17063887702) · [100% images](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49939793523/artifacts/17063504474) · [145% images](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49939793523/artifacts/17064548108)

On December 18, 2026, the owner confirmed that Test 09 passed after updating to 0.4.3. Tests 01–08 and 11 passed on 0.4.2. That brings the phone total to 10 of 32. Test 10 (TalkBack), Tests 12–32 and all eight real-model and context combinations remain unconfirmed. On 0.4.2, taps on Journal and Discuss in Settings animated without switching screens. The center menu worked. The owner confirmed the retest as a whole without listing individual configurations. [Retest steps](JOURNAL.md#test-09-retest).

The previous UI check left Settings through the chooser. The [test-only change](https://github.com/NullXoid/NullXoidAndroid/commit/501e42b4033a9b475337d87fd4e91e84cb39d661) injects one touch at the center of each rendered button, checks that the utility closes, verifies the selected destination and waits for its Journal rail or Discuss composer. On the unchanged 0.4.2 production source, both [standard](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49936133272/job/153914908729) and [145%](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49936133272/job/153914908700) emulators completed four side-button taps before lock and four after unlock. The reported phone symptom did not reproduce in those sequences. The large-text run later timed out opening the center menu after a separate unlock. A separate old-version upgrade check stopped during setup. The precise phone trigger remains unknown.

The [implementation](https://github.com/NullXoid/NullXoidAndroid/compare/f707c7d3ce0090aaffef96d8058d39577af2de1d...75cf25fb0110370b738612ec5ce0d8149d06d51c) gives each vault session its own navigation callback. The dock and chooser share the same destination action. The UI checks cover Settings and Search, same-page and cross-page returns, vault relock, and appearance changes. The lock timeout, encrypted schema 8, file formats, permission boundary, model paths and signing identity are unchanged.

In the [first 0.4.3 run](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49936623160), one worker could not fetch the Compose compiler. A retry with the verified dependency cache built the emulator packages. Both text sizes completed the four original and seven post-unlock taps. Later, the standard test sampled background redaction and the large-text test timed out opening the chooser after returning from Home. Another job stopped after confirming schema 7 update continuity, before reporting fresh restoration.

The test now waits for the focused, unlocked screen to show **Lock vault**. On Home, the controller publishes `HIDDEN` before synchronously revoking chat in the same main-thread callback. The test takes one snapshot on the main thread after that callback, with the pending store operation still blocked. It retains the late-completion, redaction and cancellation assertions. The two additional side-button taps after Home and unlock use a restored synthetic draft. These checks run separately from the Android credential prompt investigation below.

**Final run.** All 15 jobs passed on the first attempt on this revision. The signed Edge APK is byte-for-byte identical to the previous 0.4.3 run. The Models APK is byte-for-byte identical to the one delivered with 0.4.2.

| Check | Observation |
| --- | --- |
| [Standard text](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49939793523/job/153927446549) and [145% text](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49939793523/job/153927446653) | Each passed 4 taps before lock, 7 after unlock including Dark, Light and System, and 2 after Android Home and reauthentication. Both configurations passed the native credential, menu, draft restoration, compact chat and lock checks. The test app produced 20 synthetic PNGs per configuration. |
| [Owner update](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49939793523/job/153925624223) | Android installed the exact owner-signed 0.4.2 APK, accepted 0.4.3 and retained its UID. |
| [Encrypted continuity](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49939793523/job/153927446590) | A separate disposable installation kept the device wrapper, records and private model-directory fixture. Schema 5 and 7 archives restored on fresh installations and reopened after process death. The large recovery check validated and restored 5,000 records. |
| Build and isolation | 41 JVM tests and host checks passed. The downloader could neither open the private fixture nor retrieve the Edge key. Offline startup and synthetic import worked without the downloader. Real weights, TalkBack and phone recovery still require separate evidence. |
| Timing | On the same Android 15 emulator configuration described below, the first preview appeared in 227 / 215 ms at 100% / 145% text. Distant drags took 1,237 / 770 ms. These are individual samples and include input and observation overhead. |

The ARM64 APK has SHA-256 `e10df3ea2634cb2becf7be939f01ccd31fcc10efa82a6a52bb6d7448dbb4f9bf`. The public certificate SHA-256 is `67c1a0b4f47e9937a18e687d45b1fbc5d5936f3a50422deb6e7a3d820fcb53ab`. The downloaded bundle digest, APK checksums, v3 signature, content digest, package, version, ARM64 libraries and offline manifest were checked independently. Use Android **Update** over 0.4.2. Keep the existing vault, downloaded models, Models and Companion installed.

## Visual checkpoint verification

Edge 0.4.2 (8) was built from `5fc53f396289ae8cdf4067da55549969d984ea59` for the existing owner installation. **All 15 jobs passed after rerunning two prior-version checks on fresh emulators.** [Source](https://github.com/NullXoid/NullXoidAndroid/commit/5fc53f396289ae8cdf4067da55549969d984ea59) · [Workflow](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49570437766) · [Signed files](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49570437766/artifacts/16895642400)

The delivered ARM64 Edge APK has SHA-256 `d461c6d97af17e571e4266c01199df85bc21fbbf81f5241f742f4ae5cfe38aa0`. Android apksigner verified the owner certificate `67c1a0b4f47e9937a18e687d45b1fbc5d5936f3a50422deb6e7a3d820fcb53ab` on both the prior and candidate releases. The downloaded ZIP digest, APK checksums, APK v3 signature, signed content digest and compiled manifest were also checked against the delivered bytes. Both APKs are non-debuggable, have minimum API 31, use `com.nullxoid.android.edge` and omit INTERNET. The Models APK is byte-for-byte identical to the version shipped with 0.4.1. No model weights or synthetic screen capture classes were found in the Edge release. [Signing](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49570437766/job/152635761518) · [Signed update](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49570437766/job/152635974845)

| Check | Evidence from this source |
| --- | --- |
| Build and isolation | 41 JVM tests passed. Host checks exercised import, Stop, teardown and stale events. Packaging checked permitted components, backup restrictions, the ARM64 SQLCipher and LiteRT libraries, pinned publisher metadata and the separate downloader. During a 12,793 ms connected sample covering model handoff, local verification and locking, Edge's UID sent and received zero bytes. The downloader control received 34,692 bytes and sent 35,172. It could access neither the Edge fixture nor its key. The separate airplane-mode check removed the downloader. [Build](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49570437766/job/152634188315) · [Model and UID checks](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49570437766/job/152638137908) |
| In-place updates | The package manager installed the exact prior 0.4.1 APK, accepted version 8 and retained its UID. The independent disposable test with authenticated data retained its wrapper, journal, draft, chat and model-directory fixture. [0.4.1 data](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49570437766/job/152638137816) · [0.4.0 data](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49570437766/job/152638137890) · [0.3.1 data](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49570437766/job/152638137838) |
| Recovery | A genuine schema 7 archive restored on a fresh installation and reopened after process death. The large archive retained preferences including scroll feedback. Wrong-secret, corrupt and interrupted recovery paths, key loss and earlier schema upgrades were exercised separately. [Vault checks](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49570437766/job/152638137930) · [Earlier recovery](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49570437766/job/152643597761) |
| Navigation | The rendered 5,014-entry fixture exercised dock buttons, Journal and Discuss swipes, both hold-up areas, all four chooser destinations, input focus and return, outside dismissal, Back, position and pixel-offset restoration, source opening, dirty drafts and text selection. The letter picker reached B, Numbers and Untitled by stable ID. A filtered drag reached the first starred Cedar title. [Standard text](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49570437766/job/152638137832) · [145% text](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49570437766/job/152638137935) |
| Feedback and privacy | The tests used real encrypted star writes with Quiet and reduced-motion preferences, checked the locked state during acknowledgement, and exercised lock during selection, queries, the open chooser, a held date bubble and a controlled turn. A 320 × 360 dp test window used the production composer, navigation and turn controller with a scripted backend for loading, ready, Send, working, Stop, cancellation and late output. It had no real weights. |
| Synthetic screens | [100% images](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49570437766/artifacts/16894184296) · [145% images](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49570437766/artifacts/16896785941). Each archive contains both themes, including the editor and composer with the Android keyboard. The larger run requested disabled Android animations. Only the disposable test package draws its own windows for capture. The keyboard examples verify real keyboard visibility and bounds and include the intersecting Android input window during synthetic writing. The keys appear black in these secure captures. The test leaves secure window flags set. |

### Responsiveness

Android 15, API 35, Google APIs x86_64 Pixel 5 AVD, two virtual CPUs and 2,048 MiB configured RAM. The UI times include observation polling. Drag time includes the injected gesture. Each cell is one observation on a hosted runner. Storage measurements use a 5,000-entry synthetic journal. [Storage, cancellation, 20,000-entry limit and archive checks](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49570437766/job/152638138443)

| Operation | 0.4.1 | 0.4.2 |
| --- | ---: | ---: |
| Refresh to first visible preview, standard / 145% | 437 / 614 ms | 597 / 560 ms |
| Distant drag to target, standard / 145% | 1,331 / 1,984 ms | 1,183 / 1,568 ms |
| Open SQLCipher, count and load first 32 | 1,397.389 ms | 1,121.001 ms |
| Distant month rank and 32 previews | 29.672 ms | 21.882 ms |
| Validate and restore 5,000 records | 904.773 ms | 1,410.555 ms |
| Process PSS before open / after first page | 46,040 / 30,343 KiB | 58,893 / 57,057 KiB |

The two drag times, first page database load, distant lookup and large-text first preview were lower in this sample. Standard first preview took 160 ms longer. A [preceding build with the same browser](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49567620716/job/152627990753) measured 484 ms at 100%. The UI observer sleeps 100 ms between probes. These results show no consistent browsing slowdown, but leave the standard refresh difference unresolved. Large restore took about 506 ms longer and the second PSS sample was about 26 MiB higher. Recheck both on the phone with a synthetic vault before attributing either change to the visuals. Process PSS uses two Debug.getPss samples. Frame pacing, peak memory and sustained phone performance are unmeasured. The owner reported that the phone tests performed so far passed and authorized the new visuals. The report did not enumerate cases. [Visual acceptance](JOURNAL.md#visual-phone-checklist), TalkBack, manufacturer-specific behavior, unreported recovery paths and licensed-weight qualification remain open.

### Recovery and credential investigation

The [recovery snapshot](https://github.com/NullXoid/NullXoidAndroid/commit/feb12e7057ca44dcb2dda4a8172ffc8d4ff5cf77) was a direct descendant of the live development head. Its eleven source/test files matched the interrupted working copy. The [first compile](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49564236102) confirmed an unresolved Compose touch-exploration reference. The menu now observes the Android accessibility service, including changes while open.

The [original credential timeout](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49376746398/job/151969145801) preceded seeding, screenshot capture and model work. [Rerunning the same code](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49376746398/job/152611762708) passed. A [diagnostic run](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49564967063/job/152619482437) found a resumed activity, authentication pending and a native editor observed without focus. The instrumentation now refreshes its view of system accessibility windows, waits for stable geometry and focus, and verifies input delivery before submitting once. No Android authentication check was removed. The underlying reason for the focus loss remains uncertain. A zero instrumentation exit code alone cannot satisfy the assertions. Missing images still fail the suite.

The [intermediate emulator run](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49567620716) also exposed a separate Android lock-screen failure on disposable installations during upgrade and recovery testing. In that case the OS remained locked before the requested app check. The runner now waits for the awake lock screen, spaces synthetic key events and defers UI theme changes until after Android unlock. It still requires a genuine Android unlock. The browsing check also times the diagonal gesture on the device and compares the stable row ID and exact offset before and after navigation. No device credential, screen contents or raw system logs are included in diagnostics.

On this exact source, both current interface jobs passed on their first attempt. Two checks of the older M2 app initially stopped when Android remained locked. [M2 interface](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49570437766/job/152638137898) stopped before instrumentation. [M2 recovery](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49570437766/job/152638137820) passed fresh restore and reopen, then stopped before the old database migration case. The full jobs ran again on new emulators with the same source and packages. [M2 interface rerun](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49570437766/job/152643597428) · [M2 recovery rerun](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49570437766/job/152643597761). The emulator lock-screen issue remains intermittent.

### Source changes

[Changes since the recovery parent](https://github.com/NullXoid/NullXoidAndroid/compare/f97530e31f65070499d493388aca4733190dc02d...5fc53f396289ae8cdf4067da55549969d984ea59) include EdgeActivity, EdgeNavigation, NullXoidOrb, OrbState, InferenceSession, JournalBrowser, JournalPage, PrivateChatPanel, PrivateField and VaultController. The checks cover OrbStateTest, EdgeChecks, VaultScreenChecks, VaultDeviceChecks, OrbScreenChecks, SyntheticScreens, the vault runner and artifact collection. The version increment and encrypted schema 8 migration arrived in the [recovery parent](https://github.com/NullXoid/NullXoidAndroid/commit/f97530e31f65070499d493388aca4733190dc02d). [Full change from 0.4.1](https://github.com/NullXoid/NullXoidAndroid/compare/5d7382c029bd792943608e7782d3573a2cd583df...5fc53f396289ae8cdf4067da55549969d984ea59)

## Functional browsing verification

The owner-signed ARM64 Edge 0.4.1 (7) was built from `5d7382c029bd792943608e7782d3573a2cd583df`. The downloaded GitHub ZIP digest and both internal APK checksums matched. The Edge APK has SHA-256 `785e690d29f19f37d85a22bed81521004882c607c48beae7e6fa53b978cd2bc9`. Independent Android apksig verification of the delivered 0.4.0 and 0.4.1 release files found the same v3 certificate, `67c1a0b4f47e9937a18e687d45b1fbc5d5936f3a50422deb6e7a3d820fcb53ab`. Both declare `com.nullxoid.android.edge`, require API 31 or newer and omit INTERNET. Version code advanced from 6 to 7. Both release APKs have debugging disabled. [Source](https://github.com/NullXoid/NullXoidAndroid/commit/5d7382c029bd792943608e7782d3573a2cd583df) · [Workflow](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49311750090) · [Signed files](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49311750090/artifacts/16763861981)

All 14 workflow jobs passed.

| Check | Observed result |
| --- | --- |
| Build and JVM | 38 tests passed with zero failures or errors. Host model import, cancellation, native Stop, switching, teardown and stale callbacks passed. Release packaging, catalog digests and the separate downloader identity passed. [Build and test](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49311750090/job/151730881412) |
| Encrypted storage | Four Android tests exercised 5,000 records across 2018–2024, a 20,000-record capacity boundary, bounded previews, full-collection search, exact ordering and rank, all sort/filter combinations, international titles, DST, a time-zone change, cancellation and permission revocation. Capacity rejection preserved the encrypted draft. [Scale and recovery](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49311750090/job/151735458585) |
| In-place update | Android’s package manager installed the previously delivered owner APK, accepted the actual candidate with an in-place update and retained the application UID. A separate authenticated 0.4.0 fixture kept its UID, original key wrapper, journal, chat, draft and synthetic model-directory bytes through the update. Earlier M2 and 0.3.1 migrations passed. [Owner APK pair](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49311750090/job/151732652158) · [0.4.0 encrypted upgrade](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49311750090/job/151735458069) · [0.3.1 upgrade](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49311750090/job/151735458133) |
| Portable recovery | An archive written by 0.4.0 restored on a freshly installed 0.4.1 test app and reopened after process death. A 5,000-entry archive restored without the old Keystore wrapper, including off-page originals, draft, source references, permissions, confirmed milestone and preferences. Wrong key, corruption and interruption preserved the existing target. [Previous archive](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49311750090/job/151735458069) · [Large archive](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49311750090/job/151735458585) |
| Interface, accessibility and lock | The 5,014-entry UI fixture exercised dated milestone navigation, exact anchor and offset, filter combinations, keyboard search, off-page source, unfinished-draft protection, selection-handle dragging, swipes and screen chooser. Tests exercised lock during selection, search, a held fast scroll and a pending private read. Standard and 145% text passed. Android edge Back ran on the gesture-navigation AVD. Screen images contain synthetic test data. [Standard text](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49311750090/job/151735458149) · [Enlarged text](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49311750090/job/151735458297) · [Synthetic screens](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49311750090/artifacts/16766205518) |
| App privacy and compatibility | Synthetic canary scans, authenticated lock/recovery regressions, model handoff, wrong-digest rejection and local startup with the downloader removed passed. In a 7,561 ms sample, Edge recorded 0 received and 0 sent bytes. The downloader control recorded 34,692 received and 35,132 sent bytes. [App isolation](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49311750090/job/151735458181) · [Vault regression](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49311750090/job/151735458210) |

### Emulator measurements

Android 15 (API 35), Google APIs x86_64, Pixel 5 AVD profile, 2 virtual CPUs and 2,048 MiB configured RAM. These are individual observations with a synthetic corpus.

| Operation | Measured |
| --- | ---: |
| SQLCipher open, count and first 32 previews | 1,397.389 ms |
| Distant month rank and its 32 previews | 29.672 ms |
| Lexical recall across 625 authorized entries | 11.222 ms |
| Cancel an active recall and observe worker exit | 0.332 ms |
| Validate and restore the 5,000-entry snapshot | 904.773 ms |
| Process PSS before opening / after first page | 46,040 / 30,343 KiB |
| Seeded refresh to first observed UI preview, standard / 145% text | 437 / 614 ms |
| Injected distant drag to observed target, standard / 145% text | 1,331 / 1,984 ms |

PSS comes from two process samples using `Debug.getPss()`. UI timings include instrumentation polling, and the drag measurement includes the injected gesture. Cold launch, production phone frame times, peak PSS and sustained real-weight inference remain unmeasured. [Storage measurements](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49311750090/job/151735458585) · [Standard UI measurements](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49311750090/job/151735458149) · [Large-text measurements](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49311750090/job/151735458297)

Earlier candidate runs found a Kotlin bind-type compilation error and UI checks that raced initial paging, snapshot refresh or the date list. Reviewing captures also uncovered a Journal image saved under the editor label. The test now waits for the native editor and rejects an identical capture. Rapid pointer input could supersede a request before Compose cancelled its old effect. The browser now checks the request at delivery as well as after repositioning. The Android Back check waits for the keyboard to close and lets the system inject a single timed edge swipe. The results above are for the signed source linked here.

### Changed files

The encrypted database changes are in `JournalBrowse.kt`, `JournalIndex.kt`, `JournalData.kt` and `VaultStore.kt`. `VaultController.kt` manages the unlocked draft, original and query cancellation. The UI changes are in `JournalBrowser.kt`, `HistoryPicker.kt`, `EdgeActivity.kt`, `EdgeNavigation.kt`, `JournalPage.kt`, `PrivateChatPanel.kt`, `PrivateChat.kt`, `PrivateField.kt` and `VaultPanel.kt`.

`edge/build.gradle.kts` supplies the version. `JournalBrowsingChecks.kt`, `VaultScreenChecks.kt`, `VaultDeviceChecks.kt`, `ModelBoundaryChecks.kt`, `checks/vault-device-check.sh`, `checks/owner-apk-update.sh` and the Edge workflow exercise the storage, UI, migration and model boundaries. The repository guides and the owner's master plan and handoff track acceptance separately from this code. [Complete source diff](https://github.com/NullXoid/NullXoidAndroid/compare/c1b66042213260fe21e895026571f7c7d6acb776...5d7382c029bd792943608e7782d3573a2cd583df)


The owner confirmed earlier vault and journal operations, local generation and manual model import. There are no new owner measurements for functional browsing. The 5,000-entry corpus contains synthetic field notes, shared and private entries, long originals, organized drafts and confirmed milestones across more than six years. Tests that replace an installation, damage an archive, or remove a device key run only inside a disposable emulator.

The build changes browsing and data access. Phone latency and memory, TalkBack, OEM system gestures, device-specific Keystore behavior and real-weight model quality remain open. [Current release](PROGRESS.md#current-release-and-development-order) · [Phone checklist](JOURNAL.md#browsing-phone-checklist)


## Historical verification · Journal Edition 0.4.0 · December 13, 2026

All 10 workflow jobs completed successfully on source `a1c4c42a2a4a5ae074780f390c4cb4e03b6ffa2f`. The owner-signed ARM64 APK is package `com.nullxoid.android.edge`, version code 6, minimum API 31. Its SHA-256 is `488b1a6a5c845ef08ed9de2dc7d3f4fbf283dba0f0a1b55049ec5f1bd5ccc14c`. After downloading the ZIP, its GitHub artifact digest, individual APK hashes and the signing-job hashes were compared. Android apksig independently verified the APK v3 signature and the same public certificate as Edge 0.3.1 (5), `67c1a0b4f47e9937a18e687d45b1fbc5d5936f3a50422deb6e7a3d820fcb53ab`. [Code](https://github.com/NullXoid/NullXoidAndroid/commit/a1c4c42a2a4a5ae074780f390c4cb4e03b6ffa2f) · [Workflow](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49173239777) · [Signed files](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49173239777/artifacts/16701121685)

| Evidence | Result |
| --- | --- |
| Host and JVM | Production model store and controlled lifecycle checks passed. Three private-turn, eleven archive, seventeen transfer-store and seven transport-policy JVM tests passed. The packaged apps passed permission, identity and component checks. Both model revisions, sizes and digests matched the publisher metadata. [Build](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49173239777/job/151268703517) |
| Android interface and organization | An Android 15 x86_64 disposable emulator exercised the real credential prompt, Journal/Discuss swipes, screen overview, Search/Settings, draft retention, background, screen-off and stale work. The production organizer ran on synthetic passages with a controlled classifier, preserved original and uncertainty, and kept the previous draft when generation failed. Three screen captures contain test fixtures; the chat answer was seeded. [Interface](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49173239777/job/151269540539) · [Synthetic screens](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49173239777/artifacts/16701615527) |
| Storage, consent and recovery | SQLCipher tests covered default-private and explicit grants, cross-chat isolation, source links, corrections, revocation, stale writes, copied answers, milestone ID and undo, and long-original coverage. The fresh-install path restored journal data, accepted outline, star and preferences without the old install's key. Incorrect keys, corruption and interrupted import preserved the existing vault. Synthetic canary scans covered sampled files, archive and device logs. [Recovery](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49173239777/job/151269540493) |
| In-place updates | The previous 0.3.1 app created encrypted data before Android installed 0.4.0 over it under the same disposable debug signer. UID, original device-key wrapper, original entries, chat and draft survived. The M2-to-current path also passed. Distribution signer continuity was checked separately on both owner APK files. [0.3.1 update](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49173239777/job/151269540523) |
| App isolation and traffic | Over 11340 ms the connected emulator measured 0 received and 0 sent bytes for Edge during the sampled model-handoff/vault path. The downloader positive control measured 34692 received and 35132 sent bytes. The downloader could not access the Edge vault/key. Edge rejected a full-size wrong digest and opened locally with the downloader removed. [Isolation and measurement](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49173239777/job/151269540466) |

**Owner phone observations.** The original prototype was accepted. The owner subsequently confirmed vault creation/restore/lock/unlock, journal create/edit/delete, manual import and local generation. Both 270M and 1B conversational limitations were observed before this build. Those observations are recorded in [progress](PROGRESS.md).

**Open qualification.** No new physical-phone session or licensed-weight generation time, peak memory, output quality or sustained stability was measured here. Both exact publisher weight downloads returned HTTP 401 to this environment. The 512/128 starting profile is inherited. The three larger profiles are selectable experiments. APK signing, emulator success and controlled classifier output are independent of model quality. The browser-to-Edge transfer on the owner's phone and offline 1B inference remain pending. [Configuration, tests and eight-step owner checklist](JOURNAL.md)


**Issues corrected during development.** An early build rejected mixed SQL bind argument types. Earlier emulator runs reported a Compose layout exception and navigation timeouts. The changes added explicit bind types, constrained the search layout, adjusted the hold-up gesture and exercised Search in its correct vault state. Visual inspection also found clipped preview text and a clipped star. The final 1080 × 2340 fixtures show the revised full-width rows. [Earlier compile failure](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49170588884) · [Earlier interface failure](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49171560895) · [Final interface run](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49173239777/job/151269540539)

The emulator checked encrypted preference persistence and portable restoration. Real-hardware haptic feedback, TalkBack, large-text layouts, battery/thermal behavior and end-to-end licensed-weight organization still require hands-on testing. Coverage of a long original was checked by passage reconstruction; everyday semantic quality requires a real model and human review.

## Owner report

On December 13, 2026 Xase reported installing and using the prototype on a physical phone, with everything working as intended and no bugs observed. This accepts M1 at the functional level. The owner supplied no individual timings, per-model results or exhaustive security tests. The test report did not identify the physical phone model, OS, RAM or power settings. The verified prototype commit is `6af3a92a9484a228758e3eca9a74d90bc1a41ff3`. Development continued from the newer branch head `51817f90df0354c3a065f65ebd7e09dcdc8e492e`. A Git tree comparison with that head limited the changes to the Edge Gradle project, its documents and its feature-branch workflow. The later Companion integration and full Companion regression gate remain on the roadmap.

The signed vault checkpoint is [af6a056](https://github.com/NullXoid/NullXoidAndroid/commit/af6a056f5db41796244de27093ca0148ec8d9646). The signed vault-plus-downloader checkpoint is [5ebb116](https://github.com/NullXoid/NullXoidAndroid/commit/5ebb11623e473f847c8df4e21d027b71d4230db2). A separate check of the three downloaded APKs used the Android APK Signature Scheme verifier, confirmed v3 signatures against the owner certificate, and inspected the compiled application IDs, version codes and minimum Android API. The filenames, download links and individual file digests are in the [build table](PROGRESS.md#current-builds-and-evidence).

## Edge 0.3.1 swipeable screens

All nine jobs passed, including the vault upgrade and recovery regressions. [Complete workflow](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49167507130)

- On a disposable Android 15 emulator, injected touchscreen events swiped from Notes to Chat and back. An ordinary upward drag kept Notes open. Holding before the upward swipe opened the screen picker. All four destinations were available, and Android Back dismissed the picker. A longer synthetic journal scrolled vertically and kept its position on return from Chat. [Android interface checks](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49167507130/job/151252114350)
- The same test edited the journal and chat fields, switched screens, and found the drafts in their respective editors on return. Opening the picker removed the private page views. Locking the vault from the picker returned to the locked Chat page and cleared the private content. The existing native credential prompt, Home, screen-off and delayed private-work checks passed. Physical-phone gesture feel and accessibility-service testing are pending.
- All 38 JVM tests passed. Both packaged apps passed their permission and component checks. An independent verification of the signed distribution confirmed that Edge code 5 and the previous Edge code 4 share the same package and owner v3 signing certificate. The Models APK matched the prior 0.3.1 digest. [Build results](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49167507130/job/151250365447) · [Signing results](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49167507130/job/151251988973) · [APK hashes and update instructions](PROGRESS.md#current-builds-and-evidence)

## Models 0.3.1 browser download

All nine jobs passed on the browser-download source commit, including the M2 and M3 interface, recovery and upgrade regressions. [Complete workflow](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49162673776)

- Both APKs passed their packaged permission and component checks. The 24 downloader JVM tests passed, including four new picker-stream cases. They used synthetic bytes to verify a successful import, stale staging cleanup, rejection of wrong, short, long or modified staged content, cancellation, disk-space handling and preservation of an existing cache and resumable download. The 11 portable archive tests and three private-turn tests also passed. Both catalog entries matched publisher-controlled metadata. [Build and JVM results](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49162673776/job/151234988514)
- The Android 15 emulator tapped the actual 1B controls. It checked the pinned browser destination, the optional one-repository token link and the Android picker intent. The test supplied a one-byte Downloads document as the picker result. Models rejected it and kept the picker available for retry. The existing two-app checks also passed, including Edge’s independent rejection of full-size synthetic data with the wrong digest. The emulator intercepted the external browser intent. An authenticated transfer of the licensed 1B weights and CPU generation on the owner’s phone remain pending. [Android screen and handoff results](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49162673776/job/151236632283)
- The downloaded Models APK has package `com.nullxoid.android.models`, version code 5, minimum API 31 and a verified v3 signature with the same certificate as Models version code 4. The freshly built Edge APK has the same SHA-256 as the installed-version distribution. [Signing job](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49162673776/job/151236241431) · [Update and APK hashes](PROGRESS.md#current-builds-and-evidence)

## Historical automated checks · vault and model foundation

All nine jobs passed in the signed checkpoint workflow and in the final verification run. Each had five independent Android emulator jobs, with separate interface tests of the original M2 app code and current M3 app code. [Signed checkpoint](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49141634112) · [Final verification](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49143759384)

| Gate | Evidence |
| --- | --- |
| BUILD-01 and PRIV-01 | Built and inspected ARM64 debug and non-debuggable distribution APKs. Edge requests device biometric access and its generated signature permission for non-exported receivers. Its launcher is its only exported component. Its manifest contains no INTERNET permission, and its packaged dependency checks exclude the listed server, telemetry and Play delivery families. The separate downloader requests INTERNET only. Its model provider is private and restricts temporary grants to its handoff path. [Packaged validation and JVM tests](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49141634112/job/151167692157) |
| Model import and inference regressions | Host tests exercised bounded imports, independent digest verification, corrupt or partial sources, provider failure, orphan cleanup, cancellation, fresh turns, engine replacement, stale callbacks and process-stall quarantine. Deletion was rejected while the native model might remain mapped. The native lifecycle tests use a controllable backend. [Regression output](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49141634112/job/151167692157) |
| Portable format and downloader | All 34 JVM tests passed across the 11 archive tests, three private-turn tests and 20 transfer or transport-policy tests. They cover wrong codes, damaged and truncated ciphertext, bounded/cancelled operations, stale private output, Range/ETag mismatches, interruption, space budgeting, credential forwarding and offer expiry. Both model revisions, sizes, filenames, SHA-256 digests and license fields matched the publisher. [Test totals and publisher checks](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49141634112/job/151167692157) |
| Independent host recovery | A separate local check wrote an entry, binary attachment and index to a real SQLCipher 4.12.0 community database. The production Java archive code restored the same ciphertext and key into a different directory. Both records and SQLite integrity verified. A wrong secret and a damaged archive were rejected without changing the recovered database. Android uses SQLCipher 4.21.0. |
| Android VAULT-02, vault migration and persistence | A disposable Android 15/API 35 x86_64 emulator generated synthetic content, exported it, lost the original Keystore wrapper key, and removed the original test installation. A clean installation restored the records and created a new local wrapper. They survived another process restart. Wrong codes, altered/truncated archives and interrupted commit preserved later edits in the existing vault. The v1 schema migrated and a corrupted original database was retained. [M2 storage and recovery assertions](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49141634112/job/151168555829) |
| Android VAULT-01 and sampled PRIV-04 leakage checks | The guarded Keystore key refused use while Android was locked. The test sampled app-private filenames and bytes, including a live rollback journal, temporary export snapshot and restore staging. The final scan checked the synthetic canaries in retained system logs and the exported archive. All these checks passed. [M2 device results](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49141634112/job/151168555829) |
| Android vault interface and screen lock | On M2 and M3 the app opened the native Android PIN prompt through its rendered setup control. A synthetic journal entry appeared after saving. Returning from Home showed a locked screen with the entry and draft hidden, and a protected operation that completed late was rejected. Unlock restored the entry and draft. Screen-off revoked private access. M3 also saved and recovered the encrypted chat draft. Both runs checked the production secure-window flag and sampled logcat for synthetic canaries. [M2 interface](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49141634112/job/151168555800) · [M3 interface](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49141634112/job/151168555807) |
| Android UPDATE-01 and encrypted chat persistence | Two real debug APKs with a common disposable signer were installed using Android’s package manager. Updating the existing M2 app to M3 retained the UID, original device wrapper and records. The test removed the transfer archive before the upgrade. Separate checks migrated a v2 archive to v3, exercised selected conversations and drafts, and rejected stale or duplicate chat writes. The distribution APKs use the separately verified owner certificate. [M3 upgrade and recovery assertions](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49141634112/job/151168555788) |
| Android PRIV-03, model handoff and offline PRIV-02 checks | The actual downloader UID could neither read the Edge private fixture nor retrieve its Android Keystore key. Forged, ungranted, writable and replayed handoffs were rejected. One valid provider descriptor opened exactly once. Edge read the entire 304,005,120-byte synthetic file and rejected its wrong digest without installing it. With the downloader removed and airplane mode enabled, Edge started its vault and independently installed a matching synthetic model fixture. [Two-package and offline results](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49141634112/job/151168555798) |
| Android PRIV-02, connected UID sample | With the same Android-validated default network active before and after the check, Edge’s own UID recorded 0 received bytes and 0 sent bytes in 13,270 ms across the model handoff, full synthetic-model digest check, local Keystore read and locked-vault startup. During that window, a test-only transfer under the downloader UID exchanged 32,768 fixed bytes each way with the disposable host, and its TrafficStats counters grew by 34,692 received and 35,132 sent bytes. This sample excludes other UIDs and real-model inference. A second 11,443 ms sample again recorded zero Edge bytes and a positive downloader control. Both sets of APK checksums matched the signed checkpoint. [First measurement](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49142672650/job/151171874987) · [Second measurement](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49143759384/job/151175553770) |

The emulator apps use disposable `.testbuild` identities. Installation, synthetic credentials, protected fixtures and temporary backups stay inside the tests. The owner prototype, its imported weights and the owner-signed data app were never targeted.

A repeat with byte-identical distribution APKs reproduced the storage, migration, network and app-isolation results. Both interface drivers timed out waiting for Edge to reopen after entering the synthetic device credential. The old driver did not check that the credential editor had focus or had received all of the digits. [Repeated M2 interface](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49142672650/job/151171875002) · [Repeated M3 interface](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49142672650/job/151171875071)

The revised driver waits for a single focused Android credential editor, confirms delivery of the synthetic input by character count and submits it once. Both M2 and M3 then passed the native setup, unlock, background, screen-off and stale-work checks on independent clean emulators. The release APKs matched the previously distributed SHA-256 digests. [M2 interface rerun](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49143759384/job/151175553813) · [M3 interface rerun](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49143759384/job/151175553805) · [Signed APK verification](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49143759384/job/151175107729)

## Pending physical and external evidence

The owner's subsequent [M3 phone test](PROGRESS.md#m3-phone-testing) covers vault creation, restore, unlock, lock and journal entry creation, editing and deletion. The owner’s phone also showed replies with the 270M model selected, including repeated unrelated text. Airplane-mode generation and a successful 1B transfer on that phone await confirmation. New real-weight JNI generation through a lock or a model switch, SoC/RAM performance, first-token latency, throughput, thermal response, memory pressure, physical biometric changes, packet-level capture, recent-app thumbnail sampling and manufacturer backup/device-transfer behavior have separate pending gates. The published Gemma weights require licensed Hub access. Both exact artifact endpoints returned HTTP 401 without credentials. The new downloader's real, authenticated publisher transfer remains pending. Its protocol, full-length rejection and resumable byte transport have separate automated coverage.

## Reproduce

From the repository root, use JDK 17 and the Android SDK.

```sh
cd edge
sh checks/run-host.sh
python3 checks/generate-model-catalog.py --check
python3 checks/verify-publisher-catalog.py
./gradlew testDebugUnitTest assembleDebug assembleRelease
```

The feature-branch workflow runs the packaged manifest checks, signs vetted distribution APKs in a job that never checks out project code, and builds isolated x86_64 test APKs. The Android jobs provision disposable emulators, exercise the shipping storage code with synthetic data, and retain only APKs and test summaries. [Workflow](../../.github/workflows/edge-prototype.yml) · [Installation and signer](SIGNING.md) · [Backup and restore](VAULT.md)
