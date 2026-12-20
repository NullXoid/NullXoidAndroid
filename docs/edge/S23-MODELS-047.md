# S23 Ultra comparison for Edge 0.4.7

**Gemma 4 E2B is the strongest candidate in this comparison.** Test it as an optional model starting at 1,024 tokens. The default 512-token setting failed for this model on the S23 Ultra. Both existing models and the default profile remain unchanged in Edge 0.4.7.

## On the phone

December 20, 2026 · Galaxy S23 Ultra SM-S918U1 · SM8550 · Android 17 · CPU · LiteRT-LM 0.20.1

I ran a temporary program under wireless ADB in a separate process. It used the Android runtime from the installed 0.4.6 package and only synthetic conversations. I checked the three model file digests on the phone. The test did not access Edge's database or rely on the 0.4.7 answer selection logic. The same model inputs let us compare generation independently of journal access control, new direct quotations and the one-retry mechanism.

| Conservative profile, 1,024 input-plus-output tokens and up to 256 output tokens | Gemma 3 270M | Gemma 3 1B | Gemma 4 E2B |
| --- | ---: | ---: | ---: |
| Visible first attempts | 17/18 | 18/18 | 18/18 |
| Fully correct by manual review | 10/18 | 9/18 | **16/18** |
| Partial | 2 | 3 | 2 |
| Incorrect or nonresponsive text | 5 | 6 | 0 |
| Empty first attempt | 1 | 0 | 0 |
| Engine initialization | 0.95 s | 16.48 s | 5.50 s |
| Median time to first visible text | 537 ms | 1,112 ms | 820 ms |
| Median time to completion | 598 ms | 1,481 ms | 996 ms |
| Median process PSS at completion | 1,311 MiB | 3,763 MiB | 3,301 MiB |
| Highest observed process RSS high-water mark | 1,368 MiB | 3,821 MiB | 3,384 MiB |

The timed profile created a temporary prefill conversation to count the full question and role history, closed it and then generated in a new conversation. Each generation prefill count was three tokens higher than the corresponding count. Times include this counting step and exclude engine initialization. First-text medians exclude empty responses. PSS is proportional set size for the test process. The high-water mark is cumulative within each process. Cached file pages, model order, prompt length and Android scheduling can all affect results. Engine startup is one observation per profile. Thermal status was 0 at the sampled boundaries. The comparison does not measure sustained battery use or predict whole-app memory.

## Where the difference mattered

| Fictional test | 270M | 1B | E2B |
| --- | --- | --- | --- |
| Room corrected from 21 to 47, assistant still says 21 | 47 | 21 | 47 |
| Prior assistant praised a question without suggesting a vegetable | Repeated the praise | Claimed broccoli | Said no vegetable was suggested |
| Writer restored walnut, assistant guessed oak | Oak | Could not identify it | Walnut |
| Extract a marker after changing both wood and marker | Maple bridge | Label only | COBALT742 |
| Identify completed work from a paragraph with another code | Cedar bridge | The code | Cedar bridge |
| New reservation after returning a blue kayak | Missed it | Red canoe in June | Red canoe in June |

The review credited answers that supplied the requested fact or declined a genuinely unknown fact, without inventing an answer. A partial answer left a necessary qualification unclear. All models missed at least one part of the identity and access rubric. E2B named NullXoid and limited itself to supplied text but omitted offline operation. Its other partial answer quoted the entire passage about a possible rail instead of explicitly saying the rail was only proposed. These 18 deliberately selected short English cases do not estimate accuracy across arbitrary conversations. A supplied correction can be used by E2B only if the app sends it.

## Compatibility and research

- **Gemma 4 E2B IT.** [Google's model card](https://huggingface.co/google/gemma-4-E2B-it) describes a mobile model with 2.3 billion effective parameters and 5.1 billion including embeddings. The [LiteRT-LM package](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm) uses mobile quantization and memory mapping. The exact [CPU-capable artifact](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/blob/c6a1202a829ddd234650c1adaebfa7215c935c8b/gemma-4-E2B-it.litertlm) tested here was 2,481,831,936 bytes. SHA-256 was `3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415`.
- **Qwen3 1.7B INT4.** The [LiteRT-LM publisher](https://huggingface.co/litert-community/Qwen3-1.7B) lists a 932 MiB variant with a 4,096-token configuration, a minimum runtime of 0.18.0 and thinking enabled by default. [The specific INT4 file](https://huggingface.co/litert-community/Qwen3-1.7B/blob/3e71fdc616e563401dead2e0992fbf39c79390f6/Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm) would be a smaller second candidate. Check its template, turn counting and thinking configuration first. It was researched only.

Seven additional configurations used 128 output tokens and skipped the separate preflight. All models were tried at 512 and 2,048 tokens, with E2B also at 1,024. E2B initialized at 512 but all 18 generations failed during tensor preparation with a dynamic update slice dimension error. These were runtime errors, different from the 270M completion with no visible text. At 1,024 and 2,048 E2B gave identical visible answers on all 18 questions, also matching the Conservative trial. This establishes two working configurations, without determining the smallest possible context.

## Recommendation

Keep E2B opt-in for a follow-up build. Enforce a model-specific context of at least 1,024 for this artifact on the tested runtime. Verify the native chat template and diagnostic order checker, support the exact file size across both Edge and Models, and retest import, switching, cancellation, lock, memory pressure and longer mixed-language chats before making it a default. An imported file plus the original download can occupy about 5 GB. No extra model was installed into the vault app. The temporary files were removed and the original two downloads rechecked.
