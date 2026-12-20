# Why Gemma returned an empty reply

**The first attempt finished without producing displayable text.** On this Galaxy S23 Ultra, Gemma 4 E2B used all 256 output tokens on the failing input. Every callback carried non-display channel data. The app received no text parts to show. A separate first attempt using the new update prompt produced a visible reply.

December 20, 2026 · Galaxy S23 Ultra SM-S918U1 · Android 17 · CPU · LiteRT-LM 0.20.1 · Conservative (1,024 context, 256 output)

## Controlled reproduction

Using the catalog-verified model in Downloads, I ran a temporary process under wireless ADB. I kept the vault closed and used invented messages. Each variant ran the same prompt-counting step and a fresh generation conversation. I counted channel events without copying their content into answers or logs.

The original four exchanges included an unavailable NX8TQ marker, a room number of 21, its correction to 47 and a question about the room. The next message was “I restored a walnut desk.” The original history came from the 0.4.8 test. The change in subject made this a useful case for testing prompt selection.

| Gemma configuration | Input | Decoded | Channel events | Visible text | Elapsed |
| --- | ---: | ---: | ---: | --- | ---: |
| Original, first run | 137 | 256 | 253 | None | 12.32 s |
| Same history, explicitly disable thinking | 137 | 256 | 253 | None | 11.38 s |
| Original instruction without the history | 43 | 21 | 0 | Yes | 1.75 s |
| Original history without the system instruction, matching the previous retry | 106 | 4 | 0 | “Walnut desk” | 1.01 s |
| Original, repeated | 137 | 256 | 253 | None | 11.50 s |
| New instruction with original history | 140 | 5 | 0 | “Walnut desk.” | 1.70 s |
| New instruction for a self-contained update | 46 | 13 | 0 | Acknowledged the restored walnut desk | 1.36 s |

The original generation prefilled 140 tokens, leaving room for the full 256-token output budget. That rules out a full 1,024-token input window in this reproduction. The configuration changes show that this failure is sensitive to the combination of prior messages and instructions. They do not identify a single offending token or explain every possible blank reply.

Qwen3 1.7B INT4 reproduced “6TQ” with the old prompt. The focused update produced a relevant sentence but added that the desk was ready for use. The writer never said that. The separate Qwen run covered six short variations only.

## What changed in Edge

- Short self-contained updates receive a brief acknowledgement instruction. Questions, references such as “I restored it,” multi-sentence writing and journal requests follow their own paths. The update stays in the chat so a subsequent question can use it.
- Edge distinguishes channel-only events, invisible characters and a completion with no text callbacks. It records a reason and the result of at most one clean retry. A first attempt at the token cap no longer marks a recovered answer as truncated. A genuinely capped final answer still shows the warning.
- A clean second empty completion shows an explicit failure notice. Edge never substitutes private channel text or saves a blank assistant reply. Native errors, cancellation, locking and model changes do not start a new retry. A fresh sequence rejects late callbacks.
- Discuss checks eligible writer facts across the existing 256-message chat capacity before trimming the model input. It still excludes sourced replies, gaps and other chats. For supported English assignments, a chat update can supersede an authorized journal value while preserving the entry. The app does not create permanent memory.
- New journal citations use sentence-aware chunks up to 240 characters. Prior saved passage numbers retain their original interpretation. Questions about an authorized entry can reach the middle or end without inserting the whole entry into the model prompt.

## 100 consecutive Gemma generations

I ran the 0.4.9 development build’s compiled long trial, prompt selection, inference session and CPU backend in an isolated Android process. The harness invoked these components directly without installing the APK, opening the production vault or running the Settings interface. The later short-correction and notice wording changes received separate automated checks. This run used generated replies throughout, including the two synthetic journal turns. The separate encrypted Android tests cover permission enforcement.

| Measurement | Observed |
| --- | ---: |
| Visible first replies | 100/100 |
| Retries and blank final replies | 0 and 0 |
| Expected values found by the 16 targeted checks | 16/16 |
| Median time to first visible text | 1.316 s |
| Median time to completion | 1.931 s |
| Elapsed for the full sequence after loading | 226.572 s |
| Highest sampled process PSS at turn completion | 3,358 MiB |
| PSS after first and last turns | 3,285 and 3,212 MiB |
| Android thermal status at start and end | 0 and 2 |

The sequence covered 41 self-contained updates, 28 ordinary chat prompts, 19 focused writer lookups, 10 topic changes and two journal prompts. The journal fixture had more than 50,000 characters. Turn 25 recovered FLINT739 from the middle, and turn 75 recovered PLUM285 from the end. Those two turns took 10.88 and 16.28 seconds, with 719 and 744 input tokens. The app retained 23 and 25 pairs respectively for these prompts. Turn 50 recalled Rowan, turn 51 changed the name to Iris, and turns 90 and 100 retrieved Iris. Turn 99 retrieved 47.

**Limits.** The 16 checks look for expected values. They do not grade every answer. For example, turn 43 answered “Sanding” when asked to name a tool. Several acknowledgements used repetitive language. The test uses a bounded selection of earlier messages. The model never received all 100 turns at once. The thermal readings are two snapshots. This run does not qualify the device for an hour of sustained use or establish a general failure rate.

I removed the temporary phone directory and verified that the two original model files remained in Downloads. The S23 stayed on Edge 0.4.8 and Models 0.3.3.
