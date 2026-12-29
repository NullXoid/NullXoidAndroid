package com.nullxoid.android.edge

import com.nullxoid.android.edge.vault.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class EdgeNavigationTest {
    @Test fun commitOnceAndNeverResumeAnInvalidTab() {
        val path=EdgeVisits()
        assertTrue(path.instant)
        assertFalse(path.choose(EdgePage.CALENDAR))
        assertEquals(0,CalendarVisit(tab=-1).tab)
        assertEquals(0,CalendarVisit(tab=10).tab)
        assertTrue(path.choose(EdgePage.DISCUSS))
        assertFalse(path.instant)
        val serial=path.instance
        assertFalse(path.choose(EdgePage.DISCUSS))
        assertEquals(serial,path.instance)
        assertTrue(path.choose(EdgePage.SEARCH))
        assertFalse(path.choose(EdgePage.SEARCH))
        path.back()
        assertEquals(EdgePage.DISCUSS,path.page)
        assertFalse(path.available)
        path.resume(ReturnArea.MEMORY)
        assertTrue(path.instant)
        assertFalse(path.available)
    }

    @Test fun calendarNeverFallsThroughToTheLastPagerPage() {
        val path=EdgeVisits()
        assertFalse(path.canBack)
        for(dest in listOf(EdgePage.DISCUSS, EdgePage.JOURNAL, EdgePage.MEMORY, EdgePage.SETTINGS)) {
            path.root(dest)
            assertTrue(path.canBack)
            path.back()
            assertEquals(EdgePage.CALENDAR,path.page)
            val before=path.instance
            path.back()
            assertEquals(before,path.instance)
            assertFalse(path.canBack)
        }
        assertEquals(EdgePage.JOURNAL,pagerPage(0))
        assertEquals(EdgePage.DISCUSS,pagerPage(1))
        assertNull(EdgePage.CALENDAR.pagerIndex)
    }

    @Test fun searchHasOneCallerAndRestoresTheOriginalResultThenJournal() {
        val path=EdgeVisits()
        path.root(EdgePage.JOURNAL)
        path.follow(EdgePage.SEARCH)
        val serial=path.instance
        val results=path.searching
        path.follow(EdgePage.SEARCH)
        assertEquals(serial,path.instance)
        path.follow(EdgePage.CALENDAR)
        path.calendar=CalendarVisit(LocalDate.now().plusDays(1),target=PlanTarget("first",3))
        path.follow(EdgePage.SEARCH)
        assertNotSame(results,path.searching)
        path.back()
        assertEquals(PlanTarget("first",3),path.calendar.target)
        path.back()
        assertSame(results,path.searching)
        assertEquals(EdgePage.SEARCH,path.page)
        assertTrue(path.instance>serial)
        path.back()
        assertEquals(EdgePage.JOURNAL,path.page)
        assertFalse(path.available)
    }

    @Test fun calendarFramesAreDistinctEvenAtTheSameDate() {
        val path=EdgeVisits()
        val original=path.calendar
        original.tab=2
        original.position=ListPosition(26,5,"first")
        path.follow(EdgePage.CALENDAR)
        path.calendar=CalendarVisit(target=PlanTarget("second",4))
        path.follow(EdgePage.JOURNAL,edit=true)
        path.follow(EdgePage.SEARCH)
        path.back()
        assertTrue(path.editor)
        path.back()
        assertFalse(path.editor)
        assertEquals("second",path.calendar.target?.id)
        path.back()
        assertSame(original,path.calendar)
        assertEquals(ListPosition(26,5,"first"),path.calendar.position)
        assertTrue(path.canBack)
        path.back()
        assertFalse(path.canBack)
    }

    @Test fun committedRootDropsNestedPathsAndSessionSearch() {
        val path=EdgeVisits()
        path.follow(EdgePage.MEMORY)
        path.memory="selected"
        path.follow(EdgePage.SEARCH)
        val old=path.searching
        path.follow(EdgePage.JOURNAL,edit=true)
        path.root(EdgePage.DISCUSS)
        assertNull(path.pop())
        assertNull(path.memory)
        assertNotSame(old,path.searching)
        assertFalse(path.editor)
        assertEquals(0,path.direction)
    }

    @Test fun resumeBuildsOnlyAFreshSection() {
        for(area in ReturnArea.entries) {
            val path=EdgeVisits()
            path.follow(EdgePage.JOURNAL,edit=true)
            path.resume(area)
            assertFalse(path.editor || path.available)
            assertNull(path.calendar.target)
            assertEquals(when(area) {
                ReturnArea.HABITS,ReturnArea.ROUTINES -> EdgePage.CALENDAR
                ReturnArea.JOURNAL,ReturnArea.UNIVERSE -> EdgePage.JOURNAL
                ReturnArea.DISCUSS -> EdgePage.DISCUSS
                ReturnArea.MEMORY -> EdgePage.MEMORY
            },path.page)
            assertEquals(when(area) { ReturnArea.HABITS->2;ReturnArea.ROUTINES->1;else->0 },path.calendar.tab)
            if(area==ReturnArea.UNIVERSE) {
                assertEquals(YearMonth.now(),path.browsing.universe?.month)
                assertNull(path.browsing.universe?.selected)
            } else assertNull(path.browsing.universe)
        }
    }

    private fun window(area:ReturnArea=ReturnArea.HABITS)=ReturnWindow().apply {
        task(7)
        surface(Any(),area)
    }
    private fun ReturnWindow.stop(now:Long=100L,enabled:Boolean=true,covered:Boolean=false,
                                  open:Boolean=true,blocked:Boolean=false)=interrupt(now,enabled,covered,open,blocked)

    @Test fun noImplicitChoiceOnDisabledBusyMissingOrDetachedSurfaces() {
        for(w in listOf(window().apply{stop(enabled=false)},window().apply{stop(blocked=true)},
            ReturnWindow().apply{surface(Any(),ReturnArea.DISCUSS);stop()},
            window().apply{val key=Any();surface(key,ReturnArea.JOURNAL);detach(key);stop()})) {
            assertNull(w.take(101,true,false))
        }
    }
    @Test fun disposalOfAnOldPageCannotClearTheNewOne() {
        val old=Any()
        val w=window()
        w.surface(old,ReturnArea.DISCUSS)
        w.surface(Any(),ReturnArea.MEMORY)
        w.detach(old)
        w.stop()
        assertEquals(ReturnArea.MEMORY,w.take(101,true,false)?.area)
        assertNull(w.take(101,true,false))
    }

    @Test fun repeatedHiddenEventsKeepTheFirstDeadline() {
        val w=window()
        w.stop()
        w.stop(now=250,open=false)
        w.stop(now=298000,open=false)
        assertEquals(300100L,w.deadline)
        val offer=w.take(300099,true,false)!!
        assertTrue(offer.valid(300099,false))
        assertFalse(offer.valid(300100,false))
        assertFalse(offer.valid(99,false))
        assertNull(w.deadline)
    }

    @Test fun changedTaskFailedAuthorizationManualLockOrNewProcessCannotRestore() {
        for(w in listOf(window().apply{stop();task(8)},window().apply{stop();clear()},
            window().apply{stop();take(101,false,false)},window().apply{stop();stop(101,blocked=true)},
            ReturnWindow().apply{task(7)})) {
            assertNull(w.take(102,true,false))
        }
    }
    @Test fun exactCutoffIsEnforcedEvenIfTimerDidNotRun() {
        assertNull(window().apply{stop()}.take(300100,true,false))
        assertNull(window().apply{stop();expire(300100)}.deadline)
        assertNull(window().apply{stop()}.take(99,true,false))
        assertNull(window().apply{stop();stop(300100,open=false)}.deadline)
    }
    @Test fun coverRecheckedAtEveryBoundary() {
        for(area in listOf(ReturnArea.HABITS,ReturnArea.ROUTINES)) {
            assertNull(window(area).apply{stop(covered=true)}.take(101,true,false))
            assertNull(window(area).apply{stop()}.take(101,true,true))
            assertFalse(window(area).apply{stop()}.take(101,true,false)!!.valid(102,true))
        }
        assertEquals(ReturnArea.JOURNAL,window(ReturnArea.JOURNAL).apply{stop(covered=true)}.take(101,true,true)?.area)
    }
}
