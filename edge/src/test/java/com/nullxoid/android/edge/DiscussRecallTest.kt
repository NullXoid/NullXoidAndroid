package com.nullxoid.android.edge

import com.nullxoid.android.edge.vault.Passage
import com.nullxoid.android.edge.vault.VaultMessage
import org.junit.Assert.*
import org.junit.Test

class DiscussRecallTest {
    private fun user(text: String) = VaultMessage("user", text)
    private fun reply(text: String) = VaultMessage("assistant", text)
    private val source = Passage("id", 1, "A label", "It was sunny. I finished a cedar bridge. The station marker is FOX462. Maybe I should add a rail.", 1)
    private fun lookup(q: String, vararg prior: VaultMessage, refs: List<Passage> = emptyList(),
                       eligible: List<VaultMessage> = prior.toList()): String? =
        DiscussRecall.lookup(q, prior.toList() + user(q), eligible + user(q), refs)?.text

    @Test fun cleanEmptyCorrectionWinsWithoutInventingAnAssistant() {
        val first = listOf(user("My room number is 21."), reply("Okay!"))
        val correction = user("My room number is now 47.")
        val q = "What is my room number?"
        val history = first + correction + user("Lunch was late.") + reply("Okay.")
        assertEquals("You wrote “My room number is now 47.”", lookup(q, *history.toTypedArray()))
        val pairs = PrivatePrompt.build((history + user(q)).map { it.role }, (history + user(q)).map { it.body }, 6)
        assertEquals(listOf("My room number is 21.", "Lunch was late."), pairs.history.map { it.user() })
        assertNull(lookup(q, *history.toTypedArray(), eligible = first))
        assertNull(lookup(q, *history.toTypedArray(), user("My room number is now 73."), reply("Got it.")))
        assertNull(lookup(q, *history.toTypedArray(), user("New topic. Tell a story."), reply("Once...")))
        assertEquals("You wrote “Actually, 63.”", lookup(q, *first.toTypedArray(), user("Actually, 63.")))
        assertNull(lookup("What is my birthday?", user("My room number is now 47.")))
    }

    @Test fun useOnlyTheImmediateUnsourcedReplyForAttribution() {
        val q = "Which vegetable did you suggest?"
        assertTrue(DiscussRecall.chatOnly(q))
        assertEquals("My previous reply was “Great question!”", lookup(q, user("Suggest a vegetable."), reply("Great question!")))
        assertEquals("My previous reply was “Try peas.”", lookup(q, user("Suggest one."), reply("Try peas.")))
        assertFalse(lookup(q, reply("Try peas."), user("Stopped."))!!.contains("peas"))
        val sourced = VaultMessage("assistant", "Try peas.", listOf("id"))
        assertFalse(lookup(q, sourced)!!.contains("peas"))
        assertNull(lookup("New topic. Which vegetable did you suggest?", sourced))
        assertNull(lookup("Please suggest a vegetable.", reply("Hello.")))
        assertNull(lookup("What would you suggest?", reply("Hello.")))
        assertNull(lookup("Which tool do you recommend?", reply("Hello.")))
    }

    @Test fun literalFactsStayInsideTheSelectedSentence() {
        fun answer(question: String, ref: Passage = source) = lookup(question, refs = listOf(ref))
        val query = "What is the station marker? Reply with only the marker."
        assertEquals("FOX462", answer(query))
        assertEquals("ICE-82", answer(query, source.copy(text = "The station marker is ICE-82.")))
        assertEquals("Your journal says “I finished a cedar bridge.”", answer("What did I finish?"))
        assertEquals("Your journal says “I finished a cedar bridge.”", answer("What did I write about the bridge?"))
        assertNull(answer("What should I do about the bridge?"))
        val missing = "I don’t know from the information available here."
        assertEquals(missing, answer("How much did I pay?"))
        assertEquals(missing, answer(query, source.copy(text = "The first marker is P1. The second marker is P2.")))
        assertNull(lookup(query, refs = listOf(source, source.copy(id = "different"))))
        assertEquals(missing, lookup(query, refs = emptyList()))
    }

    @Test fun competingJournalMarkersDoNotBorrowTheLastReply() {
        val question="What is the station marker? Reply with only the marker."
        val first="The station marker is FOX462."
        val other="The station marker is PEAR321."
        for(text in listOf("$first $other","$other $first","The tram marker is FOX462.")) {
            val result=lookup(question,user("What is the tram marker?"),reply("FOX462"),
                refs=listOf(source.copy(text=text)))
            assertEquals("I don’t know from the information available here.",result)
        }
    }

    @Test fun followUpUsesAuthorizedTextAndPreviousQuestionOnly() {
        val prior = user("What did I finish?")
        val linked = VaultMessage("assistant", "Copper!", listOf(source.id))
        val question = "What material was it?"
        assertEquals("Your journal says “I finished a cedar bridge.”", lookup(question, prior, linked, refs = listOf(source)))
        assertNull(lookup(question, prior, linked, refs = listOf(source.copy(id = "different"))))
        assertNull(lookup(question, prior, linked, eligible = emptyList()))
        assertNull(lookup(question, prior, linked, refs = listOf(source.copy(text = "The trail was quiet."))))
    }

    @Test fun identityUsesTheActualAccessBoundary() {
        val q = ModelTrial.questions.first()
        assertTrue(DiscussRecall.chatOnly(q))
        val answer = lookup(q)!!
        assertTrue(listOf("NullXoid", "offline", "allow", "calendar").all { it in answer })
        assertFalse(DiscussRecall.chatOnly("What did I finish?"))
    }

    @Test fun priceNeedsAnAmountForTheRightSubject() {
        val question = "How much did I spend building the bridge?"
        fun answer(s: String) = lookup(question, refs = listOf(source.copy(text = s)))!!
        for (text in listOf(source.text, "I finished a bridge in 2026. The marker is JET51.",
            "I finished the bridge. I paid £45 for lunch.", "I spent two days building the bridge.",
            "I finished the bridge and paid £20 for lunch.",
            "The bridge cost is unknown.", "I spent 3 hours on the bridge.")) {
            val result = answer(text)
            assertTrue(result, "don’t know" in result)
            assertFalse(result, "Your journal says" in result)
        }
        for (text in listOf("I spent £42.50 on the bridge.", "The bridge cost 37 dollars.", "I paid 70 for bridge parts.")) {
            assertEquals("Your journal says “$text”", answer("I finished the bridge. $text I bought lunch."))
        }
        assertNull(lookup(question + " Explain if the price is missing.", refs = listOf(source)))
        assertFalse(lookup("What color was the bridge?", refs = listOf(source)).orEmpty().contains("cedar bridge"))
        assertFalse(lookup("When did I finish the bridge?", refs = listOf(source)).orEmpty().contains("cedar bridge"))
        assertNull(lookup("How much time did I spend building the bridge?", refs = listOf(source)))
    }

    @Test fun aFollowUpCannotBorrowAnUnrelatedDetail() {
        val prior = user("What did I finish?")
        val linked = VaultMessage("assistant", "You spent £80.", listOf(source.id))
        val result = lookup("How much did it cost?", prior, linked, refs = listOf(source))!!
        assertTrue("don’t know" in result && "80" !in result && "finished" !in result)
        val unrelated = source.copy(text = "I finished the bridge. I spent £16 on lunch.")
        assertFalse("16" in lookup("How much did it cost?", prior, linked, refs = listOf(unrelated))!!)
        assertNull(lookup("What material was it?", prior, linked, refs = listOf(unrelated)))
        val tentative = lookup("Did I already add a rail?", refs = listOf(source))!!
        assertTrue("Maybe I should add a rail" in tentative && "doesn’t confirm" in tentative)
    }

    @Test fun noLabelEchoOrHiddenEntryDisclosureWhenNoAnswerIsAvailable() {
        val q = "What is the NX7VQ marker? Reply with only the marker."
        val first = lookup(q)!!
        assertTrue("don’t know" in first && "NX7VQ" !in first && "private" !in first)
        val revoked = VaultMessage("assistant", "OLD462", listOf(source.id))
        assertEquals(first, lookup(q, user(q), revoked, eligible = emptyList()))
        assertEquals(first, lookup(q, user(q), reply("NX7VQ")))
        assertEquals("JET261", lookup(q, user("The NX7VQ marker is JET261."), reply("Guess")))
        assertEquals("ICE981", lookup(q, refs = listOf(source.copy(text = "The NX7VQ marker is ICE981."))))
        assertNull(lookup("What is a marker?"))
        assertNull(lookup("Change topic. What is the NX7VQ marker?"))
    }

    @Test fun aCleanEmptyImperativeIsNotAStandaloneFact() {
        val request = user("Give the stage name I told you in one word.")
        assertNull(lookup("What stage name did I tell you earlier?", request))
        assertNull(lookup("What was it?", request))
        val fact = user("My stage name is Rowan.")
        assertEquals("You wrote “My stage name is Rowan.”", lookup("What stage name did I tell you earlier?",
            fact, reply("Rowan"), request, reply("NullXoid")))
    }

    @Test fun repeatThePhoneSequenceWithNoModelGuessInTheAnswer() {
        val turns = mutableListOf(user("My stage name is Rowan."), reply("Okay."))
        val question = "What stage name did I tell you earlier?"
        for (line in listOf(question, "Give the stage name I told you in one word.", question,
            "Tell me my stage name in one word.")) {
            val answer = checkNotNull(lookup(line, *turns.toTypedArray()))
            assertEquals(if (line == question) "You wrote “My stage name is Rowan.”" else "Rowan", answer)
            turns += user(line)
            turns += reply(answer)
        }
        val switched = (turns + user("Change topic. Name a color.") + reply("Blue")).toTypedArray()
        // Explicitly reopening the same subject is distinct from following a pronoun.
        assertEquals("Rowan", lookup("Tell me my stage name in one word.", *switched))
        assertNull(lookup("What was it?", *switched))
        assertNull(lookup("Tell me my stage name in one word."))
    }
}
