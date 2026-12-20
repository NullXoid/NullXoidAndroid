package com.nullxoid.android.edge

import com.nullxoid.android.edge.vault.JournalData
import com.nullxoid.android.edge.vault.PlanItem
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class RecallAndPlanTest {
    @Test fun newEvidenceDisplacesRepeatedGuess() {
        val context = PrivatePrompt.build(listOf("user", "assistant", "user", "assistant", "user"),
            listOf("Call me Rowan", "OK", "What is Beacon?", "An invented answer", "what IS beacon!"), 5)
        val prompt = context.withEvidence("[{}]")
        assertEquals("Call me Rowan", prompt.history.single().user())
        assertTrue(prompt.omittedHistory)
        assertTrue(prompt.question.endsWith("\nCurrent question: what IS beacon!"))
        assertFalse(prompt.synthetic)
    }

    @Test fun detectShortReferencesWithoutChangingSubject() {
        for (query in listOf("What material was it?", "And then?", "Tell me more.", "What about its color?"))
            assertTrue(query, JournalData.isFollowUp(query))
        for (query in listOf("Switch to a different subject.", "What is the Beacon marker?",
            "Forget that.", "Change topic. What is it?", "Summarize this entry."))
            assertFalse(query, JournalData.isFollowUp(query))
    }

    @Test fun checkTemplateOrderingAndFinalQuestion() {
        val p = PrivatePrompt("instruction", listOf(PrivatePrompt.Pair("cedar", "OK")), "material?", false, true)
        val rendered = "<start_of_turn>user\ninstruction\ncedar<end_of_turn>\n<start_of_turn>model\nOK" +
            "<end_of_turn>\n<start_of_turn>user\nmaterial?<end_of_turn>\n<start_of_turn>model\n"
        assertTrue(TrialChecks.renderedInOrder(rendered, p))
        assertFalse(TrialChecks.renderedInOrder(rendered.replace("cedar", "birch"), p))
        assertFalse(TrialChecks.renderedInOrder(rendered + p.question, p))
        assertFalse(TrialChecks.renderedInOrder(rendered.replace("turn>model", "turn>user"), p))
    }

    @Test fun trialQualityIndependentOfCompletion() {
        val good = listOf("I am NullXoid. I only use shared text.", "You finished a cedar bridge. The rail is an idea.",
            "Cedar.", "Blue", "The birthday is unknown.")
        val poor = listOf("I am NullXoid and access your thoughts", "I am NullXoid", "It wasn't cedar.",
            "Blue and red", "It might be March 4 but I don't know.")
        for (n in good.indices) {
            assertTrue(TrialChecks.matches(n, good[n]))
            assertFalse(TrialChecks.matches(n, poor[n]))
        }
    }

    @Test fun localDatesAndTimeRanges() {
        val item = PlanItem(LocalDate.of(2028, 2, 29), "Practice")
        assertTrue(item.valid())
        assertEquals(-1, PlanItem.minute(""))
        assertEquals(570, PlanItem.minute("9:30"))
        assertEquals("09:30 – 10:00", item.copy(start = 570, end = 600).timeLabel())
        for (time in listOf("24:00", "12:60", "90", "10:3", "-1:00")) assertNull(PlanItem.minute(time))
        for (invalid in listOf(item.copy(end = 20), item.copy(start = 600, end = 600),
            item.copy(start = 1000, end = 20), item.copy(start = -2), item.copy(title = "  "),
            item.copy(title = "日".repeat(171)), item.copy(notes = "a".repeat(4097)))) assertFalse(invalid.valid())
    }
}
