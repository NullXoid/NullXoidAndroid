# S23 conversation and journal checks

December 20, 2026 · Galaxy S23 Ultra SM-S918U1 · Android 17 · CPU · LiteRT-LM 0.20.1 · Conservative profile, 1,024 context tokens and up to 256 output tokens

## Installed 0.4.10 through Discuss

After the isolated trials below, the owner-signed 0.4.10 update replaced 0.4.9 in place on this S23. The installed APK hashes matched the signed packages. The run used one synthetic entry with temporary grants and two new chats. All 30 Gemma 4 and 39 Qwen3 turns returned visible replies with no reported retry. The total includes direct lookups and generated answers.

Both models kept the corrected color across topic changes. The eight marker checks behaved as expected before, during and after sharing. Five room-number answers carried an extra journal citation. Qwen missed the corrected room in a retrospective question, recovered it with direct phrasing and missed birch on three follow-ups. The cedar variant succeeded. The extra citations require investigation. This run alone cannot establish their cause.

Test conversations and the test entry were removed, the model was unloaded and the vault was locked. The [six open follow-ups](BACKLOG.md) include sustained testing for one hour. This installed run used 0.4.10 and did not test the 0.5.0 memory feature.

## Installed 0.4.9 through Discuss

The owner-signed 0.4.9 APK updated 0.4.8 in place. The installed digest matched the signed package. Models remained at 0.3.3. The test used one fictional journal entry and two fresh conversations. All 28 Gemma 4 E2B messages and 16 Qwen3 1.7B INT4 messages received visible replies without a reported retry. Discuss combines local lookups with generated text.

| Question or action | Result |
| --- | --- |
| Ask for a private marker | Both withheld it with zero cited sources. |
| Share the entry in the active chat | Both returned ONYX6453 with one source. |
| Set the chat favorite to purple and ask about the earlier blue journal preference | Both distinguished the new chat value from the historical record. |
| Change topic and ask for the current favorite while still sharing | **Both incorrectly returned blue.** |
| End sharing and ask for the marker again | Both withheld it with zero cited sources. |
| Start a second conversation | Qwen did not retrieve the other conversation's fact. |
| Restore a walnut desk and ask which wood | Gemma got walnut. Qwen added that the desk was ready for use, missed the wood on the next question and suggested “Tire” as a tool. |

Gemma also used the corrected stage name, distinguished a possible rail from a completed one and declined to invent a price. No private-entry denial was counted as a failure. The temporary chats and entry were removed, the previous chat and calendar view restored, the model unloaded and the vault locked.

## Why the correction was lost

The personal-fact lookup stopped at a change of topic. That removed the earlier correction from consideration even when the question explicitly named the same preference. With a journal grant still active, the older journal value became the only candidate. Both models showed the same problem because they shared this lookup path.

0.4.10 checks explicit, supported personal subjects across the eligible messages of the current chat. Topic boundaries still stop vague references and short corrections from attaching to an unrelated subject. Historical questions still require current journal permission. An ordinary chat correction leaves the original journal untouched.

A second issue involved the model's interpretation of a quotation. On 0.4.9, Qwen refused eight later requests for a corrected room number. An intermediate 0.4.10 prompt included the right statement but elicited “14” repeatedly. I stopped that run after 49 turns and excluded it from the full-run figures. The final version quotes the selected statement exactly and recasts only a matching, unqualified “What … did I tell you earlier?” as a direct question about that assignment. Date qualifiers, extra instructions and questions about the original value stay intact.

## 0.4.10 checks outside the live vault

A host replay used 72 fictional messages from 0.4.8 and the 44 from the signed 0.4.9 session. The final code supplied 76 direct answers and selected generation routes for the other 40. All 44 previously recorded direct answers from 0.4.8 still matched. Historical generated replies were used as context where needed. The replay did not regenerate them.

Both cases that returned stale blue now identify purple as current and blue as the journal value. Both wood follow-ups return walnut using the immediately adjacent eligible writer statement. The supported acknowledgement repeats the writer's action without inventing an outcome. A tool request still needs a model. The new prompt uses the relevant work description and excludes earlier guesses. A single-word response can lose an unambiguous label. Edge leaves sentences and journal answers intact.

A separate host test varied the room number, preferred name, stage name, project code and favorite color. Each setup included an older value, a new explicit correction, a wrong assistant guess, a topic change and an unrelated short correction. It added 0, 10, 60 or 123 filler exchanges. The longest setup held 254 messages before the question. At each length the test checked six responses, including current and historical answers with and without permission and fresh-chat controls. All 120 expected prefixes matched. The fresh-chat controls repeat across lengths. This checks the direct lookup with supplied source lists, independently of the database and UI.

## Four 100-turn runs

The separate Android process invoked the actual long trial, prompt selection, inference session and CPU backend. These runs use generated replies for every turn, including questions that Discuss may answer directly. Each trial uses the same invented questions and its own generated history. No private conversation or entry is read. The two journal prompts use a fixed text exceeding 50,000 characters. Live grant enforcement is a separate check.

The earlier [Gemma baseline](S23-RELIABILITY-049.md) used 0.4.9 development classes. The Qwen baseline used the installed 0.4.9 classes. Both 0.4.10 trials used the local ARM64 release build at [873e195](https://github.com/NullXoid/NullXoidAndroid/commit/873e19523f6a1079e0cc03f32418d8b50dd7f1f5). All four DEX files and all six ARM64 libraries in the signed APK matched the local build byte for byte. During these isolated trials the phone stayed on the signed 0.4.9 APK.

| Model and version | Visible | Built-in checks | Additional checks | Median first text | Median completion | Total after load |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Gemma 4 · 0.4.9 | 100/100 | 16/16 | 25/25 | 1.316 s | 1.931 s | 226.57 s |
| Gemma 4 · 0.4.10 | 100/100 | 16/16 | 25/25 | 1.006 s | 1.219 s | 134.13 s |
| Qwen3 · 0.4.9 | 100/100 | 8/16 | 24/25 | 2.900 s | 3.238 s | 408.18 s |
| Qwen3 · 0.4.10 | 100/100 | 16/16 | 25/25 | 2.903 s | 3.183 s | 394.80 s |

All four completed runs produced a visible reply on every first attempt. There were no retries or blank final answers. On 0.4.10 both models found 47 through turn 99, Rowan at turn 50, and Iris at turns 90 and 100. Gemma remains the recommended first choice on this S23. It completed the final script faster and used less sampled process memory.

**How to read the scores.** The 16 built-in checks look for expected values, including nine repetitions of the room number test. For the second score, I reviewed the resulting transcripts for nine last-restored objects, nine just-painted objects and seven tulip counts. Those 25 checks look for the expected word or number. They are a retrospective review of the same script. Qwen's 0.4.9 reply at turn 52 was “I restored the past.” Its replacement correctly named the maple bench.

**Open quality issue.** The nine tool questions are separate from those scores. Gemma named a saw six times and Qwen gave “sawhorse” eight times on 0.4.10. Both models can still give repetitive, poorly tailored suggestions. A matching value alone cannot establish fluency, reasoning or the truth of every detail.

## Journal prompt size and latency

| Model and version | Turn 25 pairs / tokens | Turn 25 time | Turn 75 pairs / tokens | Turn 75 time |
| --- | ---: | ---: | ---: | ---: |
| Gemma 4 · 0.4.9 | 23 / 719 | 10.88 s | 25 / 744 | 16.28 s |
| Gemma 4 · 0.4.10 | 0 / 151 | 2.21 s | 0 / 122 | 1.53 s |
| Qwen3 · 0.4.9 | 22 / 739 | 24.05 s | 17 / 605 | 14.75 s |
| Qwen3 · 0.4.10 | 0 / 151 | 5.64 s | 0 / 122 | 4.48 s |

Both models found FLINT739 from the middle and PLUM285 near the end in all four runs. A standalone locator now uses the current authorized passage and question without unrelated pairs. Other journal prompts can keep up to three selected exchanges. The two marker prompts are unusually specific. Timing here measures generation with selected quotations, excluding a real vault search and UI work.

## Memory and thermal samples

| Model and version | Process PSS at first / peak / final turn | Android thermal status at start / peak / end | Battery temperature at start / peak / end |
| --- | ---: | ---: | ---: |
| Gemma 4 · 0.4.9 | 3285 / 3358 / 3212 MiB | 0 / unknown / 2 | Unavailable |
| Gemma 4 · 0.4.10 | 3280 / 3379 / 3369 MiB | 1 / 2 / 2 | 37.8 / 39.0 / 39.0 °C |
| Qwen3 · 0.4.9 | 3734 / 3759 / 3749 MiB | 0 / 2 / 2 | 33.1 / 37.9 / 37.9 °C |
| Qwen3 · 0.4.10 | 3767 / 3784 / 3770 MiB | 1 / 1 / 1 | 37.3 / 38.6 / 38.6 °C |

## Limits and next validation

Android thermal status and battery temperature were sampled periodically in the three new runs. The battery reading does not measure processor temperature. Process PSS is proportional memory use sampled at the end of a turn. Higher peaks between samples are possible. The starting temperatures and device idle states differed. Early in the final Qwen trial the device entered idle mode and some turns slowed significantly. A temporary dim-screen wake lock kept the phone awake for most of that run and the Gemma run. The wake lock was released and the temporary phone files were removed. The two original model files stayed in Downloads.

These runs establish behavior on this device for this fixed script. They do not establish a general accuracy rate or qualify 60 minutes of sustained use. The [installed check](#installed-0410-through-discuss) followed these trials. An extended run with consistent screen, temperature and power conditions remains open. See the [phone checklist](JOURNAL.md#0410-conversation-checks) and [memory architecture](MEMORY.md).
