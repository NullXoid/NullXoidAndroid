package com.nullxoid.android.edge

import com.nullxoid.android.edge.vault.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class CalendarConnectionsTest {
    private val sunday=LocalDate.of(2024,3,10)

    @Test fun overnightChoiceIncludesNextWeekWithoutChangingWeeklyCounts() {
        val saturday = sunday.plusDays(6)
        val session = PlanItem(saturday, "Night shift", start=1200, end=480, done=true)
        val tap = HabitTap("tap", "habit", "action", "I practiced", "BUILD", saturday.plusDays(1), 0, null, false)
        val week = CalendarWeek(sunday, listOf(session), emptyList(), emptyList(), emptyList(),
            emptySet(), emptyMap(), null, nextDayEvents=listOf(tap, tap.copy(id="used",activity="other")))
        val choices = week.availableTaps(session)
        assertEquals(listOf(tap), choices)
        assertEquals(SessionChoice(existingTap=tap.id), suggestedTap(choices,tap.action,null,false))
        assertTrue(week.events.isEmpty())
        assertTrue(week.availableTaps(session.copy(end=1380)).isEmpty())
        assertTrue(week.availableTaps(session.copy(end=-1)).isEmpty())
        assertTrue(week.availableTaps(session.copy(done=false)).isEmpty())
        assertTrue(week.availableTaps(session.copy(day=saturday.minusDays(1))).isEmpty())
        val monday = tap.copy(day=sunday.plusDays(1))
        val sameWeek = week.copy(events=listOf(monday),nextDayEvents=emptyList())
        assertEquals(listOf(monday),sameWeek.availableTaps(session.copy(day=sunday)))
    }

    @Test fun ambiguousOvernightActionsNeedAChoiceAndEditingNeverAutoAdds() {
        val session = PlanItem(sunday,"Night shift",start=1200,end=480,done=true)
        val first = HabitTap("one","habit","action","Practice","BUILD",sunday,0,null,false)
        val second = first.copy(id="two",day=sunday.plusDays(1))
        val week = CalendarWeek(sunday,listOf(session),emptyList(),emptyList(),listOf(first,second),
            emptySet(),emptyMap(),null)
        val choices = week.availableTaps(session)
        assertEquals(listOf(first,second), choices)
        assertEquals(SessionChoice(), suggestedTap(choices,first.action,null,false))
        assertEquals(SessionChoice(existingTap="two"),suggestedTap(choices,first.action,second.id,false))
        assertEquals(SessionChoice(),suggestedTap(emptyList(),first.action,null,true))
        assertEquals(SessionChoice(newAction="action"),suggestedTap(emptyList(),first.action,null,false))
    }

    @Test fun skipsOnlyApplyToEffectiveScheduledDays() {
        val rule=Routine("Workshop",sunday,mask=1)
        val week=CalendarWeek(sunday,emptyList(),listOf(rule),emptyList(),emptyList(),
            setOf(rule.id to sunday),emptyMap(),null)
        assertTrue(week.skipped(rule,sunday))
        for(mask in listOf(0,2)) {
            val edited=week.copy(schedules=mapOf(rule.id to (3 to mask)))
            assertFalse(edited.skipped(rule,sunday))
            assertEquals(0,edited.score(rule).skips)
        }
        assertEquals(1,week.score(rule).skips)
    }

    @Test fun onlyDirtyReflectionsRequireConfirmationIncludingTitleOnlyChanges() {
        assertFalse(reflectionChanged("Week","Week","Summary","Summary",""))
        assertTrue(reflectionChanged("New title","Week","Summary","Summary",""))
        assertTrue(reflectionChanged("Week","Week","","Summary",""))
        assertTrue(reflectionChanged("Week","Week","Summary","Summary","New thought"))
    }

    @Test fun durationSummariesDistinguishMissingFromPartialTime() {
        val noTime=PlanItem(sunday,"Untimed",done=true)
        val timed=noTime.copy(minutes=45)
        assertEquals("No time logged",emptyList<PlanItem>().loggedDuration())
        assertEquals("Duration unknown · 1 untimed",listOf(noTime).loggedDuration())
        assertEquals("45 min recorded · 1 untimed",listOf(noTime,timed).loggedDuration())
        assertEquals("1 hr 30 min",listOf(timed,timed).loggedDuration())
    }

    @Test fun localTimesCanSpanTwoDates() {
        val eastern=ZoneId.of("America/New_York")
        assertEquals(720,PlanTime(1200,480).elapsed(sunday,eastern))
        assertEquals(660,PlanTime(1200,480).elapsed(sunday.minusDays(1),eastern))
        assertEquals(780,PlanTime(1200,480).elapsed(LocalDate.of(2024,11,2),eastern))
        assertEquals(0,PlanTime(150,210).elapsed(sunday,eastern))
        assertEquals(0,PlanTime(90,210).elapsed(LocalDate.of(2024,11,3),eastern))
        assertEquals(0,PlanTime(-1,210).elapsed(sunday,eastern))
    }

    @Test fun weeklyCountsIgnorePlansAndAvoidDoubleDayCredit() {
        val r=Routine("Study",sunday,mask=7,steps="Read\nReflect")
        val one=r.session(sunday).copy(minutes=15,cue="Go on",checked=3)
        val two=r.session(sunday)
        val later=one.repeatActivity().copy(day=sunday.plusDays(2))
        assertTrue(one.valid() && two.valid() && later.valid())
        assertTrue(later.cue.isEmpty() && later.checked==0 && later.minutes==0 && !later.done)
        assertFalse(one.copy(checked=4).valid())
        val w=CalendarWeek(sunday,listOf(one,two,later),listOf(r),emptyList(),emptyList(),
            setOf(r.id to sunday.plusDays(1)),emptyMap(),null)
        assertEquals(RoutineScore(1,2,15,2,1,1),w.score(r))
        assertEquals(RoutineScore(2,3,15,2,1,0),w.score(r.copy(mask=0)))
        assertTrue((0L..2L).all{ w.suggestions(sunday.plusDays(it)).isEmpty() })
        assertEquals(sunday,sunday.plusDays(6).weekStart())
    }

    @Test fun quickActionsCanChangeIndependently() {
        for(goal in HabitGoal.entries) {
            val h=Habit("Trial",goal)
            assertTrue(h.valid())
            assertEquals(3,h.actions.size)
            assertTrue(h.copy(actions=h.actions.reversed()).valid())
            assertFalse(h.copy(actions=h.actions.map{it.copy(visible=false)}).valid())
            assertFalse(h.copy(actions=h.actions.map{it.copy(label="Duplicate")}).valid())
        }
    }

    @Test fun timerSurvivesPauseAndRefusesClockJumps() {
        val t=SessionTimer("timer","Practice",sunday,null,null,null,0,1000,5000)
        val paused=t.pause(61000,65000)
        assertEquals(60000L,paused.elapsed(90000,94000))
        val running=paused.resume(90000,94000)
        assertEquals(75000L,running.elapsed(105000,109000))
        assertTrue(running.interrupted(100,120000))
        assertEquals(60000L,running.elapsed(100,120000))
        assertTrue(running.interrupted(91000,1000000))
    }
}
