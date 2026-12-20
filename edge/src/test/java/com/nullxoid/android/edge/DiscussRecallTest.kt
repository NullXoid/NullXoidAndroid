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
        assertNull(answer("How much did I pay?"))
        assertNull(answer(query, source.copy(text = "The first marker is P1. The second marker is P2.")))
        assertNull(lookup(query, refs = listOf(source, source.copy(id = "different"))))
        assertNull(lookup(query, refs = emptyList()))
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
}
