package com.nullxoid.android.edge.organize

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ThoughtEngineTest {
    private fun entry(text: String) = Reading(Source.Entry("fixture",1),listOf(text))
    private fun sheet(cards: List<Card>, n: Int=cards.size) = Sheet(Stamp("test",1),n,0,cards)
    private fun verify(input: Reading, cards: List<Card>) {
        Ranges.validate(input,sheet(cards),Slot.DRAFT)
        input.bodies.forEachIndexed { i,text ->
            assertEquals(text,cards.filter { it.span.body==i }.joinToString("") { input.quote(it.span) })
        }
    }

    @Test fun unicodeAndRepeatedPositions() {
        val text = "Repeat. Repeat. \r\n"+"x".repeat(319)+"👩🏽‍🚀e\u0301\r\n🇨🇦\t終。  \r\n"
        val reading = entry(text)
        val cards = ReviewPlan.excerpts(reading)
        verify(reading,cards)
        assertEquals(0,cards.first().span.start)
        assertEquals(8,cards[1].span.start)
        assertTrue(cards.any { reading.quote(it.span).contains("👩🏽‍🚀e\u0301\r\n") })
        assertThrows(IllegalArgumentException::class.java) {
            Ranges.validate(entry("e\u0301"),sheet(listOf(Card(1,Span(0,0,1),unclassified),
                Card(2,Span(0,1,2),unclassified))),Slot.DRAFT)
        }
    }

    @Test fun boundedDenseAndLongInputs() {
        listOf("a\n".repeat(32768),"x".repeat(65536),"   \n".repeat(16000)+"END",
            "e"+"\u0301".repeat(700)+"!","界".repeat(21845)).forEach {
            val reading = entry(it)
            val cards = ReviewPlan.excerpts(reading)
            assertTrue(cards.size<=1024)
            verify(reading,cards)
        }
        assertThrows(IllegalArgumentException::class.java) { entry("界".repeat(21846)) }
    }

    @Test fun multipleMessagesAreSeparateSources() {
        val reading = Reading(Source.Chat("a",listOf(2L,8L)),listOf("Repeated.","Repeated."))
        val cards = ReviewPlan.excerpts(reading)
        verify(reading,cards)
        assertEquals(listOf(0,1),cards.map { it.span.body })
        assertThrows(IllegalArgumentException::class.java) { Source.Chat("a",listOf(3,3)) }
        assertThrows(IllegalArgumentException::class.java) { Source.Chat("a",listOf(3,1)) }
        assertThrows(IllegalArgumentException::class.java) { Source.Chat("a",(1L..13L).toList()) }
        assertThrows(IllegalArgumentException::class.java) { Reading(Source.Chat("a",listOf(1)),listOf("a".repeat(16385))) }
    }

    @Test fun rejectGapsOverlapsFalseCertaintyAndOversizeEdits() {
        val reading = entry("Maybe build this.")
        fun invalid(c: Card) = assertThrows(IllegalArgumentException::class.java) {
            Ranges.validate(reading,sheet(listOf(c)),Slot.DRAFT)
        }
        val first = ReviewPlan.excerpts(reading).single()
        invalid(Card(1,first.span.copy(start=2),unclassified))
        invalid(Card(1,first.span.copy(end=4),unclassified))
        invalid(Card(1,first.span,Tag(Label.REPORTED,Stance.STATED)))
        invalid(Card(1,first.span,unclassified,origin=Origin.EDIT,wording="界".repeat(1366)))
        invalid(Card(1,first.span,unclassified,origin=Origin.SUGGESTION,wording="Built it Monday."))
        assertThrows(IllegalArgumentException::class.java) {
            Ranges.validate(reading,sheet(listOf(first,Card(2,first.span,unclassified))),Slot.DRAFT)
        }
        assertThrows(IllegalArgumentException::class.java) { Ranges.validate(reading,sheet(listOf(first)),Slot.SAVED) }
    }

    @Test fun keptItemsSurviveReopenWithoutSkippedNotes() {
        val input = Reading(Source.Chat("a",listOf(1,3)),listOf("A. B. C.","D."))
        val kept = Card(2,Span(0,3,6),unclassified,Choice.KEEP,Origin.EDIT,"My edit")
        val saved = sheet(listOf(kept),4)
        Ranges.validate(input,saved,Slot.SAVED)
        val draft = ReviewPlan.reopen(input,saved)
        verify(input,draft)
        assertEquals("My edit",draft.single { it.choice==Choice.KEEP }.wording)
        assertTrue(draft.filter { it.choice!=Choice.KEEP }.all { it.wording==null && it.choice==Choice.REVIEW })
        assertFalse(sheet(draft).ready)
        assertFalse(sheet(draft.map { it.decide(Choice.SKIP) }).ready)
        assertTrue(sheet(draft.map { it.decide(Choice.KEEP) }).ready)
    }

    @Test fun malformedOrClippedOutputCannotPromoteFacts() {
        val quotes=listOf("I chose pine.","How much?")
        for (reply in listOf("1 DECISION STATED\n2 CREATE_TASK STATED","Here:\n1 DECISION STATED",
            "01 DECISION STATED","1 DECISION STATED\n1 REMINDER STATED","1 DECISION STATED extra",
            "1 DECISION STATED\n2 DELETE STATED")) {
            assertEquals(listOf(unclassified,unclassified),ThoughtRules.parse(quotes,reply))
        }
        assertEquals(listOf(unclassified,unclassified),ThoughtRules.parse(quotes,"1 DECISION STATED",true))
        listOf("I finished nothing.","We finished if that counts.","I finished the book?",
            "He said I finished.","I finished it but that's false.","I hope I finished.").forEach {
            assertFalse(ThoughtRules.allowed(it,Tag(Label.REPORTED,Stance.STATED)))
        }
    }

    @Test fun fragmentCannotInventFirmDecisionOrAccomplishment() {
        val tag=Tag(Label.REPORTED,Stance.STATED)
        for (source in listOf("If I finished the shelf.","They wrote “Yesterday. I finished the shelf. Good.”",
            "I finished the shelf. Maybe.")) {
            val start=source.indexOf("I finished")
            val end=source.indexOf('.',start)+1
            val span=Span(0,start,if (start==0) end-1 else end)
            assertTrue(ThoughtRules.allowed(source.substring(start,span.end),tag))
            assertFalse(ThoughtRules.allowed(entry(source),span,tag))
        }
        assertFalse(ThoughtRules.allowed("Peut-être un établi.",Tag(Label.IDEA,Stance.TENTATIVE)))
    }

    @Test fun possibleStepDoesNotBecomeACommitment() {
        val quote="Maybe I should add a handrail next spring."
        assertEquals(listOf(Tag(Label.STEP,Stance.TENTATIVE)),ThoughtRules.parse(listOf(quote),"1 STEP TENTATIVE"))
        assertEquals(listOf(unclassified),ThoughtRules.parse(listOf(quote),"1 STEP STATED"))
        assertEquals(listOf(unclassified),ThoughtRules.parse(listOf("I’d like to rebuild the workshop."),"1 GOAL STATED"))
    }

    @Test fun excerptOnlyNeverCallsModel() = runBlocking {
        val input=entry("A. B. C.")
        val result=ThoughtEngine.organize(input,false,{_,_ ->}) { error("unexpected model call") }
        verify(input,result.cards)
        assertEquals(3,result.fallback)
    }

    @Test fun contextOverflowSplitsBatchThenRangeWithoutLosingText() = runBlocking {
        val input=entry("a".repeat(270)+". Words. "+"b".repeat(170))
        var splits=0
        val result=ThoughtEngine.organize(input,true,{_,_ ->}) {
            assertTrue(it.size<=6 && it.sumOf(String::length)<=400)
            if (it.size>1 || it.single().length>100) {
                splits++
                Reply("",tooLarge=true)
            } else Reply("1 STATEMENT STATED")
        }
        assertTrue(splits>3)
        verify(input,result.cards)
        assertEquals(0,result.fallback)
    }

    @Test fun repeatedOverflowHasHardAttemptCapAndFullRemainder() = runBlocking {
        val input=entry("a".repeat(65536))
        var calls=0
        val result=ThoughtEngine.organize(input,true,{_,_ ->}) {
            calls+=2
            Reply("",tooLarge=true,attempts=2)
        }
        assertEquals(256,calls)
        assertEquals(result.cards.size,result.fallback)
        verify(input,result.cards)
    }

    @Test fun failedOrCancelledRunDoesNotReturnPartialDraft() {
        for (failure in listOf(CancellationException(),IllegalStateException())) {
            var calls=0
            assertThrows(failure.javaClass) {
                runBlocking {
                    ThoughtEngine.organize(entry("word. ".repeat(50)),true,{_,_->}) {
                        if (++calls==2) throw failure
                        Reply("1 STATEMENT STATED")
                    }
                }
            }
            assertEquals(2,calls)
        }
    }

    @Test fun modesKeepAllSourceLinks() {
        val input = entry("A. B. Try again. Try later. C.")
        val cards=ReviewPlan.excerpts(input).map { c ->
            if (c.number in 3..4) Card(c.number,c.span,Tag(Label.STEP,Stance.STATED)) else c
        }
        for (mode in OutputMode.entries) assertEquals(cards.toSet(),ReviewPlan.display(cards,mode).toSet())
        assertEquals(listOf(3,4,1,2,5),ReviewPlan.display(cards,OutputMode.PLAN).map { it.number })
        assertEquals(listOf(1,3,2,4,5),ReviewPlan.display(cards,OutputMode.SUMMARY).map { it.number })
    }
}
