# Edge backlog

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
