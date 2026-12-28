package com.nullxoid.android.edge

import com.nullxoid.android.edge.vault.*
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.*
import java.time.LocalDate

class ClimbTest {
    private val day=LocalDate.of(2026,12,28)
    private fun ClimbProgress.event(i:Int,kind:Outcome=Outcome.WIN,chosen:Boolean=false)=add(day.plusDays(i.toLong()),"t"+i+kind,kind,chosen)

    @Test fun recovery(){
        val f=ClimbProgress(HabitGoal.STOP)
        for(i in 1..48) f.event(i,if(i==18) Outcome.RESET else Outcome.WIN)
        val a=f.result()
        assertEquals(30,a.current)
        assertEquals(47,a.total)
        f.event(49,Outcome.RESET)
        val b=f.result()
        assertEquals(0,b.current)
        assertEquals(47,b.total)
        f.event(50)
        val c=f.result()
        assertEquals(1,c.current)
        assertEquals(48,c.total)
        assertEquals(30,c.best)
        assertEquals(listOf(1,7,30),c.points.map{it.step})
        assertEquals(a.points,c.points)
    }
    @Test fun conflictingDates(){
        for(pick in listOf(null,Outcome.WIN,Outcome.RESET)){
            val f=ClimbProgress(HabitGoal.REDUCE)
            f.event(1)
            f.event(2,Outcome.HOLD)
            f.event(9,Outcome.RESET,pick==Outcome.RESET)
            f.event(9,Outcome.WIN,pick==Outcome.WIN)
            f.event(10)
            val p=f.result()
            assertEquals(if(pick==null)day.plusDays(9) else null,p.pending)
            assertEquals(when(pick){null->1;Outcome.WIN->3;else->2},p.total)
            assertEquals(if(pick==Outcome.WIN)3 else 1,p.current)
        }
    }
    @Test fun observe(){
        val f=ClimbProgress(HabitGoal.MONITOR)
        repeat(9){f.event(it/2,Outcome.OBSERVE)}
        val p=f.result()
        assertNull(p.current)
        assertNull(p.best)
        assertEquals(5,p.total)
        assertEquals(9,p.events)
        assertThrows(IllegalArgumentException::class.java){ f.event(10) }
    }
    @Test fun duplicateAndPartial(){
        val f=ClimbProgress(HabitGoal.BUILD)
        f.event(1);f.event(1);f.event(1,Outcome.HOLD)
        f.event(40,Outcome.HOLD)
        assertEquals(1,f.result().current)
        f.event(90)
        assertEquals(2,f.result().total)
    }
    @Test fun dailyCheckpointsMatchEventByEvent() {
        val random=kotlin.random.Random(27)
        for(goal in HabitGoal.entries) {
            val all=ClimbProgress(goal)
            var daily=ClimbProgress(goal)
            repeat(420) { i ->
                val d=day.plusDays(i.toLong())
                val kinds=List(random.nextInt(1,10)) {
                    if(goal==HabitGoal.MONITOR)Outcome.OBSERVE else listOf(Outcome.WIN,Outcome.RESET,Outcome.HOLD).random(random)
                }
                val mixed=Outcome.WIN in kinds && Outcome.RESET in kinds
                val pick=if(mixed)kinds.indices.filter { kinds[it]!=Outcome.HOLD }.random(random) else -1
                kinds.forEachIndexed { j,kind->all.add(d,"id$j",kind,j==pick) }
                val first=kinds.indexOfFirst { it==Outcome.WIN || it==Outcome.OBSERVE }
                assertTrue(daily.addDay(d,kinds.size,if(first<0)null else "id$first",Outcome.RESET in kinds,
                    if(mixed)"id$pick" to kinds[pick] else null))
                assertEquals(all.result(),daily.result())
                if(i%16==0)daily=ClimbProgress(goal,daily.result())
            }
        }
    }

    @Test fun invalidationPreservesOnlyEarlierDatesOfTheChangedSeries() {
        val cache=ClimbCheckpoints()
        val p=ClimbProgress(HabitGoal.BUILD).result()
        for(goal in HabitGoal.entries)for(i in 1L..3L)cache.save("a",goal,i,p)
        cache.save("b",HabitGoal.STOP,2,p)
        cache.invalidate(ClimbMove("a","STOP",2))
        assertEquals(1L,cache.nearest("a",HabitGoal.STOP,3)?.key)
        assertEquals(3L,cache.nearest("a",HabitGoal.BUILD,3)?.key)
        assertEquals(2L,cache.nearest("b",HabitGoal.STOP,3)?.key)
        cache.clear()
        assertNull(cache.nearest("a",HabitGoal.BUILD,3))
    }

    @Test fun fullLedger(){
        val f=ClimbProgress(HabitGoal.STOP)
        repeat(100000){f.event(it/200)}
        assertEquals(500,f.result().best)
        assertEquals(5,f.result().points.size)
        assertEquals(1f,climbFraction(500))
        assertTrue((1..365).all{climbFraction(it)>climbFraction(it-1)})
    }
    @Test fun isolatedBackend() = runBlocking {
        val request=climbQuestion("private prefix. Quiet walk. private suffix.","Quiet walk.","What helped?")
        PrivateTurnChecks.Runtime().use { r ->
            val prior=PrivateTurnChecks.Sink()
            assertTrue(r.session.runPrivate("unrelated prior conversation",prior))
            r.drain()
            r.nativeApi.output.text("earlier response")
            r.nativeApi.output.ended(false)
            r.drain()
            val result=async(start=CoroutineStart.UNDISPATCHED){askClimb(r.session,request)}
            r.drain()
            assertEquals(request.prompt.question,r.nativeApi.prompts.last())
            val native=r.nativeApi.output
            native.text("One small step")
            native.ended(false)
            r.drain()
            assertEquals("One small step",result.await())
            val later=PrivateTurnChecks.Sink()
            assertTrue(r.session.runPrivate("fresh request",later))
            r.drain()
            native.text("late private data")
            r.nativeApi.output.text("fresh answer")
            r.nativeApi.output.ended(false)
            r.drain()
            assertEquals("fresh request",r.nativeApi.prompts.last())
            assertEquals(listOf("fresh answer"),later.privateUpdates)
            val stopped=async(start=CoroutineStart.UNDISPATCHED){askClimb(r.session,request)}
            stopped.cancelAndJoin()
            r.drain()
            assertEquals(3,r.nativeApi.prompts.size)
            assertTrue(r.publicUpdates.all{it.isEmpty()})
        }
    }

    @Test fun generatedSequences(){
        val random=kotlin.random.Random(411)
        repeat(100){
            val f=ClimbProgress(HabitGoal.REDUCE)
            var run=0
            var best=0
            var days=0
            repeat(100){i->
                val kind=listOf(Outcome.WIN,Outcome.RESET,Outcome.HOLD).random(random)
                repeat(random.nextInt(1,5)){f.event(i,kind)}
                if(kind==Outcome.WIN){days++;run++}
                if(kind==Outcome.RESET)run=0
                best=maxOf(best,run)
                val state=f.result()
                assertEquals(run,state.current)
                assertEquals(days,state.total)
                assertEquals(best,state.best)
            }
        }
    }
    @Test fun isolatedQuestion(){
        val prompt=climbQuestion("hidden. Two cups. private.","Two cups.","What helped?").prompt
        assertEquals("Reflection (quoted)\nTwo cups.\nQuestion\nWhat helped?",prompt.question)
        assertTrue(prompt.history.isEmpty())
        assertNull(prompt.retryEmpty())
        assertThrows(IllegalArgumentException::class.java){climbQuestion("hidden","invented","test")}
        assertThrows(IllegalArgumentException::class.java){climbQuestion("茶".repeat(500),"茶".repeat(400),"test")}
    }
}
