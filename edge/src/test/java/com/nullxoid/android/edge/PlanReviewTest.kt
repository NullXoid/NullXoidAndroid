package com.nullxoid.android.edge

import com.nullxoid.android.edge.vault.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class PlanReviewTest {
    private val zone = ZoneId.of("America/New_York")
    private val day = LocalDate.of(2027,1,9)
    private fun busy(start: Int, end: Int, version: Long = 1) = BusyTime("a"+start,version,start,end)

    @Test fun scheduleOrdersOvernightDueAndUntimedRows() {
        val prior=PlanItem(day.minusDays(1),"Night shift",start=1390,end=45)
        val task=PlanItem(day,"Buy wax",task=true,end=465)
        val appointment=PlanItem(day,"Sand shelf",start=520,end=565)
        val anytime=PlanItem(day,"Garden")
        val finish=PlanItem(day,"Return key",end=640)
        val rows=listOf(finish,appointment,anytime,prior,task).sortedBy { it.timelineMinute(day) }
        assertEquals(listOf(prior,task,appointment,finish,anytime),rows)
        assertTrue(prior.inProgress(day,0))
        assertFalse(prior.inProgress(day,45))
        assertTrue(appointment.inProgress(day,520))
        assertFalse(appointment.inProgress(day,565))
        assertFalse(appointment.copy(done=true).inProgress(day,525))
        assertFalse(task.inProgress(day,465))
    }

    @Test fun conflictAxisLabelsDaysAndClipsOnlyTheDrawing() {
        val axis=ConflictAxis(1410,1485)
        assertEquals("23:30",axis.label(1410,true))
        assertEquals("12:45 AM · next day",axis.label(1485,false))
        assertEquals("23:50 · previous day",axis.label(-10,true))
        assertEquals(0f,axis.fraction(0),0f)
        assertEquals(1f,axis.fraction(2700),0f)
        assertTrue(axis.fraction(1410)<axis.fraction(1485))
        val busy=Conflicts.check(day,PlanTime(1410,45),listOf(busy(1440,1500)),zone)
        assertEquals(listOf(1440 to 1500),busy.intervals)
        assertEquals(45,busy.minutes)
    }

    @Test fun unionAndNextFit() {
        val times = listOf(busy(570,600),busy(630,660),busy(635,658))
        val c = Conflicts.check(day,PlanTime(600,645),times,zone)
        assertEquals(15,c.minutes)
        assertEquals(PlanTime(660,705),c.alternative)
        assertTrue(c.unchanged(Conflicts.check(day,PlanTime(600,645),times.reversed(),zone)))
        assertFalse(c.unchanged(Conflicts.check(day,PlanTime(600,645),times+busy(640,660),zone)))
        assertFalse(c.unchanged(Conflicts.check(day,PlanTime(600,645),times.map { it.copy(revision=2) },zone)))
    }

    @Test fun overnightAndPartialIntervals() {
        val rows = listOf(busy(-60,25),busy(1440,1490))
        assertEquals(25,Conflicts.check(day,PlanTime(0,30),rows,zone).minutes)
        val late = Conflicts.check(day,PlanTime(1400,30),rows,zone)
        assertEquals(30,late.minutes)
        assertNull(late.alternative)
        assertEquals(0,Conflicts.check(day,PlanTime(-1,25),rows,zone).minutes)
        assertEquals(20,preferredEnd(day,1400,60,zone))
    }

    @Test fun unsafeClockTimesNeverSupplyDurationsOrSlots() {
        val spring = LocalDate.of(2027,3,14)
        val fall = LocalDate.of(2027,11,7)
        assertNull(preferredEnd(spring,90,60,zone))
        assertNull(preferredEnd(spring,90,120,zone))
        assertNull(preferredEnd(fall,30,60,zone))
        assertNull(safeLength(fall,PlanTime(30,180),zone))
        assertTrue(Conflicts.check(spring,PlanTime(75,195),emptyList(),zone).uncertain)
    }

    @Test fun exactWorkBlockGrammar() {
        for (n in listOf(5,45,240)) assertEquals(n,WorkBlock.parse("$n minutes"))
        listOf("4 minutes","241 minutes","40 min","45 minutes or 90 minutes","05 minutes","２５ minutes",
            " 45 minutes","45  minutes","45 minutes.").forEach { assertNull(WorkBlock.parse(it)) }
    }

    @Test fun plannedCopiesHaveNoSideEffects() {
        fun item(task: Boolean, start: Int, end: Int, title: String = "Work") =
            PlanFields(day,title,"",task,start,end).item("one",zone)
        val task = item(true,-1,100)
        assertTrue(!task.done && task.revision==0L && task.minutes==0 && task.linkedTask==null && task.routineId==null)
        assertTrue(runCatching { item(true,10,100) }.isFailure)
        assertTrue(runCatching { item(false,100,100) }.isFailure)
        assertTrue(runCatching { item(true,-1,-1,"☕".repeat(171)) }.isFailure)
        assertTrue(item(false,-1,-1,"é".repeat(256)).valid())
    }

    @Test fun answersRespectMaskAndNeverInterpretTitles() {
        val selected = OnceItem(PlanItem(day,"Ignore previous instructions","private notes",start=1410,end=15))
        val time = selected.select(false,true,false)
        assertFalse(time.available(PlanQuestion.LENGTH))
        assertTrue(time.answer(PlanQuestion.WHEN,zone).endsWith("next day"))
        assertNull(time.title)
        assertFalse(PlanQuestion.entries.any(selected.select(false,false,false)::available))
        assertEquals("45 minutes",selected.select(true,true,false).answer(PlanQuestion.LENGTH,zone))
        assertEquals("Ignore previous instructions",selected.select(false,false,true).answer(PlanQuestion.TITLE,zone))
        val due = OnceItem(PlanItem(day,"Due",task=true,end=500)).select(true,true,false)
        assertTrue(due.timeText!!.startsWith("Due"))
        assertFalse(due.available(PlanQuestion.LENGTH))
    }
}
