package com.nullxoid.android.edge

import com.nullxoid.android.edge.vault.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class CalendarConnectionsTest {
    private val sunday=LocalDate.of(2024,3,10)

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
