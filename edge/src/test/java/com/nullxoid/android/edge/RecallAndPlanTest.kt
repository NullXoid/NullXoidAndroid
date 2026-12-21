package com.nullxoid.android.edge

import com.nullxoid.android.edge.vault.JournalData
import com.nullxoid.android.edge.vault.Agenda
import com.nullxoid.android.edge.vault.ActivityTotals
import com.nullxoid.android.edge.vault.taskRef
import com.nullxoid.android.edge.vault.PlanItem
import com.nullxoid.android.edge.vault.PlanTime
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
        assertEquals(-1, requireNotNull(PlanTime.minute("")))
        assertEquals(570, requireNotNull(PlanTime.minute("9:30")))
        assertEquals("09:30 – 10:00 · 30 min", item.copy(start = 570, end = 600).timeLabel())
        for (time in listOf("24:00", "12:60", "90", "10:3", "-1:00")) assertNull(PlanTime.minute(time))
        assertTrue(item.copy(end = 0).valid())
        assertEquals("Ends 00:00", item.copy(end = 0).timeLabel())
        assertEquals("Starts 23:59", item.copy(start = 1439).timeLabel())
        for (invalid in listOf(item.copy(end = -2), item.copy(end = 1440), item.copy(start = 600, end = 600),
            item.copy(task = true, start = 1000, end = 20), item.copy(start = -2), item.copy(title = "  "),
            item.copy(title = "日".repeat(171)), item.copy(notes = "a".repeat(4097)))) assertFalse(invalid.valid())
    }

    @Test fun dueDatesAndActivitiesHaveDifferentJobs() {
        val day = LocalDate.of(2028, 2, 29)
        val task = PlanItem(day, "Return drawings", task = true)
        val deadline = task.copy(end = 900)
        val activity = PlanItem(day, "Sketching", "Private note", end = 900)
        assertTrue(task.valid() && deadline.valid() && activity.valid())
        assertEquals("Due by end of day", task.timeLabel())
        assertFalse(task.overdue(day.atTime(23, 59, 59)))
        assertTrue(task.overdue(day.plusDays(1).atStartOfDay()))
        assertEquals("Due 15:00", deadline.timeLabel())
        assertFalse(deadline.overdue(day.atTime(15, 0)))
        assertTrue(deadline.overdue(day.atTime(15, 1)))
        assertFalse(deadline.copy(done = true).overdue(day.plusDays(1).atStartOfDay()))
        assertEquals("Starts 10:00 · Due 15:00", deadline.copy(start = 600).timeLabel())
        assertFalse(activity.overdue(day.plusDays(1).atStartOfDay()))
        assertEquals("No set time", activity.copy(end = -1).timeLabel())
        val old = activity.copy(done = true, revision = 3)
        val another = old.repeatActivity()
        assertNotEquals(old.id, another.id)
        assertEquals(PlanItem(day, "Sketching", end = 900, id = another.id), another)
        val agenda = Agenda(mapOf(day to 3), listOf(task, old, another))
        assertEquals(listOf(old, another), agenda.activities)
        assertEquals(listOf(task), agenda.tasks)
        assertEquals("0 of 1 complete", agenda.taskProgress)
        assertEquals("1 of 1 complete", agenda.copy(items = listOf(task.copy(done = true), old)).taskProgress)
    }

    @Test fun onlyLoggedActivityTimeIsInvested() {
        val date = LocalDate.of(2020, 2, 29)
        val task = PlanItem(date, "Enclosure", task = true)
        val plan = PlanItem(date, "Design", start = 540, end = 600, linkedTask = task.taskRef())
        val log = plan.copy(done = true, minutes = 45, notes = "Measured twice")
        assertTrue(plan.valid() && log.valid() && log.copy(minutes = 0).valid())
        assertFalse(plan.copy(minutes = 45).valid())
        assertFalse(log.copy(minutes = 1441).valid())
        assertFalse(task.copy(linkedTask = task.taskRef()).valid())
        assertFalse(task.copy(done = true, minutes = 1).valid())
        assertEquals(0, PlanTime.loggedMinutes(""))
        assertEquals(45, PlanTime.loggedMinutes("45"))
        for (bad in listOf("0", "-2", "13.5", "1441", "1:20")) assertEquals(-1, PlanTime.loggedMinutes(bad))
        val repeat = log.repeatActivity()
        assertEquals(plan.copy(id = repeat.id), repeat)
        assertEquals("Logged · 45 min", log.activityStatus())
        assertEquals("Logged · Duration unknown", log.copy(minutes = 0).activityStatus())
        assertEquals("2 hr 15 min · 3 logged activities", ActivityTotals(3,135,1,2).summary)
        assertEquals("1 logged activity", ActivityTotals(1,0,1,0).summary)
    }
}
