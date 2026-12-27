package com.nullxoid.android.edge

import com.nullxoid.android.edge.vault.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.YearMonth

class EdgeContinuityTest {
    private val day=LocalDate.of(2026,12,27)
    private val zone=ZoneId.of("America/New_York")
    private val proof=PlanItem(day,"Print the proof","Private",start=600,end=645,revision=4,steps="Trim")
    private val next=day.plusDays(1)
    private fun move(p:PlanItem=proof,d:LocalDate=next,start:Int=p.start)=MoveChoice(d,start).applyTo(p,zone)
    private fun blocked(f:()->Unit)=assertThrows(MoveBlocked::class.java) { f() }

    @Test fun boundedReturnPathKeepsCallerAndDropsOldFrames() {
        val nav=EdgeVisits()
        repeat(12) { i ->
            nav.push(Caller(EdgePage.SEARCH,CalendarVisit(day.plusDays(i.toLong())),false,null,null))
            assertEquals(1,nav.direction)
        }
        for(i in 11 downTo 4) {
            assertEquals(EdgePage.SEARCH,nav.pop()?.page)
            assertEquals(day.plusDays(i.toLong()),nav.calendar.day)
            assertEquals(-1,nav.direction)
        }
        assertFalse(nav.available)
        assertNull(nav.pop())
    }

    @Test fun rootSwitchDropsDetails() {
        val nav=EdgeVisits()
        val prior=CalendarVisit(day).apply { expanded=proof.id; collapsed=false; position=ListPosition(4,12,proof.id) }
        nav.push(Caller(EdgePage.CALENDAR,prior,false,null,null))
        nav.pop()
        assertSame(prior,nav.calendar)
        nav.push(Caller(EdgePage.CALENDAR,prior,false,null,null))
        nav.root()
        assertEquals(0,nav.direction)
        assertNull(nav.pop())
    }

    @Test fun timelineCountsHeadersOvernightsAndNow() {
        val later=proof.copy(id="later",start=800,end=845)
        val carry=proof.copy(day=day.minusDays(1),id="prior",start=1380,end=30)
        val task=PlanItem(day,"Any",task=true)
        val agenda=Agenda(emptyMap(),listOf(proof,later,task),overnight=listOf(carry))
        val order=TimelineOrder(agenda,day,day.atTime(12,0))
        assertEquals(1,order.index(carry.id))
        assertEquals(2,order.index(proof.id))
        assertEquals(4,order.index(later.id))
        assertEquals(6,order.index(task.id))
        assertNull(order.index("deleted"))
        assertEquals(5,TimelineOrder(agenda,day,next.atTime(12,0)).index(task.id))
    }

    @Test fun priorityBeforeOverdueThenOpenOnly() {
        val task=PlanItem(day,"Task",task=true,end=400)
        assertEquals(listOf(proof,task),upNext(listOf(task,proof,proof.copy(done=true)),setOf(proof.id),day.atTime(11,0)))
    }

    @Test fun movePreservesIdStepsLinkAndDuration() {
        val item=proof.copy(linkedTask=TaskRef("t","Task",day,false))
        assertEquals(item.copy(day=next,start=660,end=705),move(item,start=660))
        assertEquals(proof.copy(start=1430,end=35),move(d=day,start=1430))
        assertEquals(proof.copy(day=next,start=0,end=45),move(proof.copy(start=1430,end=35),start=0))
    }

    @Test fun dateOnlyDoesNotInventTimes() {
        for(p in listOf(proof.copy(start=-1,end=-1),proof.copy(start=-1),proof.copy(end=-1),
            PlanItem(day,"Task",task=true,end=540,revision=1))) {
            assertEquals(p.copy(day=next),move(p))
            blocked { move(p,start=800) }
        }
    }

    @Test fun invalidMovesStayBlocked() {
        blocked { move(d=day) }
        blocked { move(proof.copy(revision=Int.MAX_VALUE.toLong())) }
        blocked { move(proof.copy(routineId="routine")) }
        blocked { move(proof.copy(done=true)) }
        blocked { move(d=LocalDate.of(2100,12,31),start=1430) }
        blocked { move(start=-1) }
    }

    @Test fun dstGapsFoldsAndClockCrossings() {
        val spring=LocalDate.of(2026,3,8)
        val fall=LocalDate.of(2026,11,1)
        blocked { move(d=spring,start=130) }
        blocked { move(d=fall,start=65) }
        blocked { move(proof.copy(start=-1,end=130),spring) }
        blocked { move(proof.copy(start=60,end=240),spring) }
        assertEquals(600,move(d=spring).start)
    }

    @Test fun pausedAndRunningTimerProtectBothLinks() {
        val parent=TaskRef("task","Task",day,false)
        val timer=SessionTimer("clock","Proof",day,null,parent,proof.id,0,-1,0)
        for(t in listOf(timer,timer.copy(since=1),timer.copy(uncertain=true))) {
            assertNotNull(proof.moveLimit(t))
            assertNotNull(proof.copy(id=parent.id,task=true).moveLimit(t))
            assertNull(proof.copy(id="other").moveLimit(t))
        }
    }

    @Test fun suggestionSkipsOriginalTimeAndTableBoundary() {
        val conflicts=Conflicts.check(day,PlanTime(570,615),listOf(BusyTime("other",1,570,600)),zone,600)
        assertEquals(615,conflicts.alternative?.start())
        val last=Conflicts.check(LocalDate.of(2100,12,31),PlanTime(1380,1425),
            listOf(BusyTime("busy",1,1380,1395)),zone)
        assertNull(last.alternative)
    }

    @Test fun changingMonthClearsSelectionAndPage() {
        val visit=UniverseVisit(YearMonth.from(day),zone)
        visit.pages.add(StarCursor(1,"e"))
        visit.selected="s"
        visit.detail=true
        visit.jump(visit.month.plusMonths(1))
        assertEquals(YearMonth.of(2027,1),visit.month)
        assertNull(visit.pages.single())
        assertNull(visit.selected)
        assertFalse(visit.detail)
    }
}
