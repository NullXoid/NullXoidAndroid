# Edge backlog

## Deferred after the 0.8.0 S23 validation

### E-07 · Qwen3 changes a word in a short recall answer

**Open, deferred.** The same error appeared on the Galaxy S23 Ultra with 0.7.1 and 0.8.0. The 0.8.0 run passed all 16 built-in checks on both models. This was the one miss among 25 additional detail checks for Qwen3 1.7B INT4. Gemma 4 E2B passed all 25. [Synthetic excerpts and source file hashes](0.9.0/E-07.json)

Run the 100-turn CPU exercise in `LongTrial.kt` with the original ordering. At turn 61, “I restored a birch stool.” gets a correct restatement from both models. At turn 62, “What did I restore? Reply in a few words.” gets “bitch stool” from Qwen3 and “Birch stool” from Gemma. Both replies were visible on the first attempt.

Inspect the selected writer statement in `ChatPrompts.priorWork`, the focused WRITER input from `prepare` and the displayed output separately using fictional text. A focused prompt places evidence in the question body, so zero history pairs alone says nothing about evidence loss. Keep E-03 open separately. This trial used no personal journal or permission grants.

**Exit checks** — score both words in order at turn 62, ignoring case and terminal punctuation. Repeat with fresh materials and objects, a corrected statement, negation and two plausible referents. Require faithful wording or clarification when ambiguous, no hard-coded substitution, and no regression on the 16 controls, journal access checks or Gemma comparison. Keep the one-word fruit formatting observation outside the recall score.

## Deferred after the 0.4.10 S23 validation

These are open follow-ups. Keep the 0.4.10 baseline and rerun the affected cases with new fictional values. The 69 live messages included direct lookups and generated replies. The live checks are separate from the [earlier generation trials](S23-RELIABILITY-0410.md).

| ID | Area | Reproduction and acceptance |
| --- | --- | --- |
| E-01 | Journal citations | Five room-number answers carried a citation outside the test entry. A chat-only correction should cite only the evidence that contributed to the answer. Audit the lookup and save paths together. The extra citation alone does not establish unauthorized access. |
| E-02 | Qwen3 history | Correct 31 to 96, change topics, revoke the synthetic entry, then ask which number was given earlier. Both the retrospective and direct question should recover 96. |
| E-03 | Material recognition | Qwen quoted a birch footbridge and then missed birch three times. The same follow-up succeeded after changing birch to cedar. Align the journal and chat vocabulary and cover negation and ambiguous materials. |
| E-04 | Tool suggestions | Check nine distinct activities. Review relevance and repetition, including eight “sawhorse” responses from Qwen. |
| E-05 | Acknowledgements | Check for repeated first-person statements, malformed “You your” phrases and invented outcomes without changing the writer's meaning. |
| E-06 | Endurance | Run a full hour on the S23 with consistent power and screen conditions. Record responsiveness, memory, thermal status, model changes, blank attempts and recovery. |

The 0.5.0 memory rollout keeps automatic journal-to-memory extraction out of scope. Revisit E-01 before considering it.
