package com.nullxoid.android.edge

import com.nullxoid.android.edge.vault.*
import java.time.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class FieldTest {
    val date=LocalDate.of(2026,6,21)
    private val ny=SolarPlace(40.7128,-74.006,"America/New_York")
    @Test fun midnightAndNoon() {
        assertEquals("12:00 AM",displayMinute(0,false))
        assertEquals("12:00 PM",displayMinute(720,false))
        assertEquals("11:59 PM",displayMinute(1439,false))
        for(i in 0..1439) assertEquals(i,PlanTime.minute(displayMinute(i,true)))
    }
    @Test fun rebootAndClockChangePreserveVerifiedWork() {
        val timer=SessionTimer("id","Workshop",date,null,null,null,0,100,1000,boot=4)
        val paused=timer.pause(60100,61000)
        val running=paused.resume(100100,101000)
        assertEquals(60000L,paused.elapsed(100100,101000))
        assertEquals(120000L,running.checkedBoot(4).elapsed(160100,161000))
        assertEquals(60000L,running.checkedBoot(5).elapsed(160100,161000))
        assertTrue(running.checkedBoot(-1).uncertain)
        assertTrue(running.pause(160100,9000000).uncertain)
        assertEquals(60000L,running.pause(160100,9000000).accumulated)
    }
    @Test fun rankedOpenWork() {
        val base=PlanItem(date,"Sample")
        val items=listOf(base.copy(id="free"),base.copy(id="priority"),base.copy(task=true,end=580,id="late"),
            base.copy(id="timed",start=610),base.copy(done=true,id="finished"))
        assertEquals(listOf("priority","late","timed","free"),
            upNext(items,setOf("priority","finished"),date.atTime(10,0)).map {it.id})
    }
    // US Naval Observatory one-day Sun API, civil twilight, queried 2026-12-26.
    private fun reference(place: SolarPlace,day: String,expected: String) {
        val actual=Solar.times(LocalDate.parse(day),place)
        for((key,token) in SunEvent.entries.zip(expected.split(" "))) {
            val z=actual[key]
            if(token=="-") assertNull(z) else {
                requireNotNull(z)
                val difference=Duration.between(LocalTime.parse(token),z.toLocalTime()).toMinutes()
                assertTrue("Sun event $day $key error $difference min",abs(difference)<=3)
            }
        }
    }
    @Test fun usnoReference() {
        reference(ny,"2026-06-21","04:52 05:25 20:31 21:04")
        reference(ny,"2026-12-21","06:46 07:17 16:32 17:03")
        reference(ny,"2026-03-08","06:52 07:19 18:55 19:23")
        reference(SolarPlace(-33.86,151.2,"Australia/Sydney"),"2026-06-21","06:32 07:00 16:54 17:22")
        reference(SolarPlace(69.65,18.96,"Europe/Oslo"),"2026-12-21","09:31 - - 13:53")
    }
    @Test fun noSubstituteEventsAndRollovers() {
        assertTrue(Solar.times(date,SolarPlace(69.65,18.96,"Europe/Oslo")).isEmpty())
        assertNull(SunRule(SunEvent.SET,30).resolve(date,null))
        assertEquals(date.plusDays(1),SunRule(SunEvent.SET,300).resolve(date,ny)!!.toLocalDate())
        assertEquals(date.minusDays(1),SunRule(SunEvent.RISE,-360).resolve(date,ny)!!.toLocalDate())
        assertTrue(Solar.times(date,ny.copy(twilight=12)).getValue(SunEvent.DAWN) < Solar.times(date,ny).getValue(SunEvent.DAWN))
    }
}
