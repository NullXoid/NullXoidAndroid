package com.nullxoid.android.edge

import com.nullxoid.android.edge.vault.JournalData
import com.nullxoid.android.edge.vault.Passage
import com.nullxoid.android.edge.vault.VaultMessage
import org.junit.Assert.*
import org.junit.Test

class LongConversationTest {
    private fun user(q: String) = VaultMessage("user", q)
    private fun reply(body: String) = VaultMessage("assistant", body)
    private val old = Passage("synthetic", 1, "Preferences", "My favorite color is blue.")
    private val q = "What's my favorite color?"
    private fun answer(question: String, history: List<VaultMessage>, sources: List<Passage> = emptyList()): String? {
        val eligible = history + user(question)
        return DiscussRecall.lookup(question, eligible.takeLast(12), eligible, sources)?.text
    }

    @Test fun isolateTheS23FailureWithoutRewritingOtherTurns() {
        val prior = listOf(
            PrivatePrompt.Pair("What is the NX8TQ marker? Reply with only the marker.", "I don’t know from the information available here."),
            PrivatePrompt.Pair("My room number is 21.", "21"),
            PrivatePrompt.Pair("My room number is now 47.", "47"),
            PrivatePrompt.Pair("What is my room number?", "47"))
        fun prepare(line: String) = ChatPrompts.prepare(PrivatePrompt(PrivatePrompt.IDENTITY, prior, line, false, false))
        val statement = "I restored a walnut desk."
        val p = prepare(statement)
        assertTrue(DiscussRecall.chatOnly(statement))
        assertEquals(PrivatePrompt.Mode.UPDATE, p.mode)
        assertTrue(p.omittedHistory && p.history.isEmpty() && !p.synthetic)
        assertEquals(statement, p.question)
        assertTrue(p.instruction.contains("short sentence"))
        assertEquals(statement, p.retryEmpty().question)
        assertNull(p.retryEmpty().retryEmpty())
        for (text in listOf("I restored it.", "I restored the other one.", "I restored a desk. What now?",
            "I built that.", "I prefer yours. Why?", "I finished the same project.", "How do I repair a desk?"))
            assertNotEquals(text, PrivatePrompt.Mode.UPDATE, prepare(text).mode)
    }

    @Test fun correctionScopeHistoryAndAmbiguity() {
        val correction = "Actually, my favorite color is purple now."
        val grant = listOf(old)
        val updated = listOf(user(correction), reply("Blue!"))
        assertTrue(DiscussRecall.chatOnly(correction))
        val answer = answer(q, updated, grant)!!
        assertTrue(answer.startsWith("purple.") && "blue" in answer && "journal" in answer)
        assertEquals("purple", answer("What’s my favourite colour?", updated))
        assertEquals("purple", answer("What is my favorite color? Reply with only the value.", updated, grant))
        assertEquals("blue", answer(q, emptyList(), grant))
        assertTrue("don’t know" in answer(q, emptyList())!!)
        val history = "What was my favorite color in my journal?"
        assertTrue("blue" in answer(history, updated, grant)!!)
        assertTrue("don’t know" in answer(history, updated)!!)
        assertTrue("don’t know" in answer(q, emptyList(), grant + old.copy(id="two",text="My favorite color is green."))!!)
        for (other in listOf("My favorite food is pizza.", "My favorite color is red?",
            "Tell me my favorite color.", "Maybe my favorite color is red.", "My friend's favorite color is red.")) {
            assertEquals("blue", answer(q, listOf(user(other), reply("Red.")), grant))
        }
        assertEquals("green", answer(q, updated + user("My favorite color is green.") + reply("Purple.")))
        assertEquals("gold", answer(q, updated + user("Actually, gold.") + reply("Purple.")))
        assertEquals("purple", answer(q, updated + user("My room number is 21.") + reply("21") +
            user("Actually, 47.") + reply("47")))
        val changed = updated + user("Change topic. Name a fruit.") + reply("Pear.")
        assertTrue(answer(q, changed, grant)!!.startsWith("purple."))
        assertEquals("purple", answer(q, changed))
        assertTrue("blue" in answer(history, changed, grant)!!)
        assertEquals("purple", answer(q, changed + user("Actually, gold.") + reply("Okay.")))
        assertEquals("dark green", answer(q, changed + user("My favorite color is dark green now.") + reply("Okay.")))
        assertTrue("don’t know" in answer(q, changed + user("My favorite color is red or gold.") + reply("Okay."))!!)
        assertEquals("blue", answer(q, emptyList(), grant))
        assertEquals("My favorite color is blue.", old.text)
    }

    @Test fun conflictingJournalFactsStaySeparateFromCurrentChatAcrossLongGaps() {
        val conflicting=old.copy(id="second",text="My favorite color is gold.")
        val history=buildList {
            add(user("My favorite color is jade."))
            repeat(100){add(user("I practiced drawing."));add(reply("Blue is your favorite."))}
        }
        for(refs in listOf(listOf(old,conflicting),listOf(conflicting,old))) {
            assertTrue("don’t know" in answer(q,emptyList(),refs)!!)
            assertTrue("don’t know" in answer("What was my favorite color in my journal?",history,refs)!!)
            assertEquals("jade",answer(q,history,refs))
        }
        assertEquals("blue",answer(q,emptyList(),listOf(old,old.copy(id="second"))))
        assertTrue("don’t know" in answer(q,emptyList(),emptyList())!!)
    }

    @Test fun oldRepliesCannotOverrideWriterUpdatesInGeneration() {
        val pairs = listOf(PrivatePrompt.Pair("My favorite color is blue.", "Blue."),
            PrivatePrompt.Pair(q, "Blue."), PrivatePrompt.Pair("I play drums.", "Drums."),
            PrivatePrompt.Pair("My favorite color is now gold.", "Gold."))
        val prompt = ChatPrompts.currentHistory(PrivatePrompt(PrivatePrompt.IDENTITY, pairs, "Describe it.", false, false))
        assertEquals(pairs.takeLast(2), prompt.history)
        assertTrue(prompt.omittedHistory)
        val sourced = prompt.withEvidence("[]")
        assertEquals(prompt.history, sourced.retryEmpty().history)
        assertTrue(sourced.retryEmpty().question.contains(sourced.question))
    }

    @Test fun oneHundredTurnsAcrossTheOldRowAndCharacterCutoffs() {
        val history = mutableListOf<VaultMessage>()
        repeat(100) { i ->
            val text = when (i) {
                0 -> "My stage name is Rowan."
                1 -> "My favorite color is blue."
                2 -> "Actually, my favorite color is purple now."
                30 -> "My stage name is Iris."
                80 -> "My band name is Harbor."
                else -> "Describe project $i."
            }
            history += user(text)
            history += reply("Rowan is a guess. " + "Filler. ".repeat(64))
        }
        assertTrue(history.sumOf { it.body.length } > 32768)
        assertEquals("purple", answer(q, history))
        assertEquals("Iris", answer("Give the stage name I told you in one word.", history))
        assertNull(answer("Give the stage name I told you in one word.", emptyList()))
    }

    @Test fun wholeEntryRecallAndStableOldCitations() {
        val sentence = "The lighthouse marker is FLINT739."
        for (offset in listOf(0, 217, 238, 241, 32142, 64300)) {
            val prefix = if (offset == 0) "" else "a".repeat(offset - 2) + ". "
            val body = prefix + sentence + " Rain.".repeat(80)
            val hit = checkNotNull(JournalData.bestPassage(body, setOf("marker", "lighthouse"), false))
            assertTrue("offset $offset", sentence in hit.text && hit.text.length <= 240)
            assertEquals(hit.text, JournalData.linkedPassage(body, hit.part))
            assertEquals(JournalData.passages(body, 240).first(), JournalData.linkedPassage(body, 0))
            assertNull(JournalData.bestPassage(body, setOf("zebra"), true))
        }
        val text = "🌲".repeat(8000) + "\n" + sentence
        assertTrue(sentence in JournalData.bestPassage(text,setOf("lighthouse"),false)!!.text)
        var seen = 0
        assertThrows(InterruptedException::class.java) {
            JournalData.bestPassage(text, setOf("lighthouse"), false) { if (++seen == 10) throw InterruptedException() }
        }
        assertEquals(10, seen)
    }

    @Test fun longDiagnosticNeverReplaysJournalAnswersOrFabricatesEmptyReplies() {
        val rows = mutableListOf<TrialResult>()
        for (turn in 1..LongTrial.count) {
            val prompt = LongTrial.prompt(rows)
            assertTrue(prompt.synthetic)
            assertTrue(prompt.history.none { it.model() in listOf("FLINT739", "PLUM285") || it.model().isBlank() })
            if (turn == 25 || turn == 75) {
                assertEquals(PrivatePrompt.Mode.JOURNAL, prompt.mode)
                assertTrue(prompt.history.isEmpty())
                assertTrue(prompt.omittedHistory)
                assertTrue(LongTrial.expected(turn)!! in prompt.question)
                assertFalse((if (turn == 25) "PLUM285" else "FLINT739") in prompt.question)
            }
            if (turn == 100) assertTrue("Iris" in prompt.question && "Rowan" !in prompt.question)
            rows += TrialResult(LongTrial.question(turn), if (turn == 15) "" else LongTrial.expected(turn) ?: "Okay", null, "")
        }
        assertFalse(LongTrial.matches(90, "Rowan or Iris"))
        assertFalse(LongTrial.matches(99, "147"))
    }

    @Test fun journalUsesRelevantWriterEvidenceWithinABoundedHistory() {
        val pairs = mutableListOf(PrivatePrompt.Pair("My favorite color is purple.", "Okay."))
        repeat(90) { pairs += PrivatePrompt.Pair("Describe unrelated project $it.", "A stale guess.") }
        val base = PrivatePrompt(PrivatePrompt.IDENTITY, pairs, "Compare my favorite color with my journal.", false, false)
        val request = ChatPrompts.journal(base, "[approved]")
        assertEquals(listOf(pairs.first()), request.history)
        assertTrue(request.omittedHistory)
        assertEquals(request.history, request.retryEmpty().history)
        assertTrue(request.retryEmpty().question.contains("[approved]"))
        val follow = PrivatePrompt(PrivatePrompt.IDENTITY, pairs, "What about that?", false, false)
        assertEquals(pairs.last(), ChatPrompts.journal(follow, "[]").history.last())
    }

    @Test fun aToolRequestHasALocalSubjectAndANounConstraint() {
        val history = listOf(PrivatePrompt.Pair("My room is 47.", "47"), PrivatePrompt.Pair("Change topic.", "Okay."),
            PrivatePrompt.Pair("I restored a walnut desk.", "A desk."))
        val request = ChatPrompts.prepare(PrivatePrompt(PrivatePrompt.IDENTITY, history,
            "Name a tool for that job in one word.", false, false))
        assertTrue(request.instruction.contains("physical tool"))
        assertTrue(request.history.isEmpty())
        assertTrue("walnut desk" in request.question)
        assertFalse(request.history.any { "47" in it.user() })
    }

    @Test fun groundedWorkUsesOnlyTheAdjacentWritersWords() {
        val line = user("I restored a walnut desk.")
        val question = "What wood did I use?"
        assertEquals("You restored a walnut desk.", answer(line.body, emptyList()))
        assertEquals("walnut", answer(question, listOf(line, reply("An oak desk is ready to use."))))
        assertNull(answer(question, listOf(line, reply("Ok."), user("I play drums."), reply("Drums."))))
        assertNull(answer(question, listOf(user("I restored a desk without oak."), reply("Oak."))))
        assertNull(answer(question, listOf(user("I restored a maple walnut desk."), reply("Maple."))))
        assertNull(answer("I restored my walnut desk.", emptyList()))
        assertNull(answer("I restored it.", emptyList()))
        assertNull(answer(question, listOf(user("I planted a cherry tree."), reply("Cherry."))))
        assertNull(answer(question, listOf(user("I painted a walnut colored desk."), reply("Walnut."))))
    }

    @Test fun oneWordFormattingNeverStripsMeaningFromAnAnswer() {
        val request = PrivatePrompt(PrivatePrompt.IDENTITY, emptyList(), "Name a color in one word.", false, false)
        assertEquals("Blue", request.displayReply("The answer is: Blue."))
        assertEquals("Hammer", request.displayReply("Tool: Hammer"))
        for (text in listOf("The answer is: light blue.", "I don't know.", "Answer:", "Tool: A hammer."))
            assertEquals(text, request.displayReply(text))
        assertEquals("Answer: Blue", request.withEvidence("[]").displayReply("Answer: Blue"))
        val plain = PrivatePrompt(PrivatePrompt.IDENTITY, emptyList(), "Tell me about it.", false, false)
        assertEquals("Tool: Hammer", plain.displayReply("Tool: Hammer"))
    }

    @Test fun repeatedWriterQueryCarriesTheActualCorrectionAcrossTopics() {
        val pairs = listOf(PrivatePrompt.Pair("My room number is 21.", "21"),
            PrivatePrompt.Pair("My room number is now 47.", "47"),
            PrivatePrompt.Pair("Change topic. Name one fruit.", "Apple"))
        val question = "What room number did I tell you earlier?"
        val p = ChatPrompts.prepare(ChatPrompts.currentHistory(
            PrivatePrompt(PrivatePrompt.IDENTITY, pairs, question, false, true)))
        assertEquals(PrivatePrompt.Mode.WRITER, p.mode)
        assertTrue("My room number is now 47." in p.question && "21" !in p.question)
        assertTrue(p.question.endsWith("Question: What is my room number?"))
        assertEquals(PrivatePrompt.IDENTITY, p.instruction)
        val current = ChatPrompts.prepare(ChatPrompts.currentHistory(
            PrivatePrompt(PrivatePrompt.IDENTITY, pairs.take(2), "What is my room number?", false, false)))
        assertEquals(current.question, p.question)
        assertEquals(current.instruction, p.instruction)
        assertTrue(p.history.isEmpty())
        val rows = pairs.flatMap { listOf(user(it.user()), reply(it.model())) }
        assertEquals("You wrote “My room number is now 47.”", answer(question, rows))
    }

    @Test fun questionRewritePreservesSourceAndDoesNotEraseQualifiers() {
        fun lookup(q: String) = ChatPrompts.prepare(PrivatePrompt(PrivatePrompt.IDENTITY, listOf(
            PrivatePrompt.Pair("My project code is now QA-803.", "An incorrect guess."),
            PrivatePrompt.Pair("Change topic.", "Fine.")), q, false, false))
        val exact = lookup("What project code did I tell you earlier?")
        assertEquals("Earlier I wrote: \"My project code is now QA-803.\"\nQuestion: What is my project code?", exact.question)
        for (q in listOf("What project code did I tell you earlier this year?",
                "What project code did I tell you earlier? Explain what it means.",
                "What was my original project code?")) {
            assertTrue(q in lookup(q).question)
        }
    }

    @Test fun explicitWorkQueryCanReopenItsOwnTopicWithoutTrustingTheReply() {
        val rows = listOf(PrivatePrompt.Pair("I restored a maple bench.", "Okay."),
            PrivatePrompt.Pair("Change topic. Name a fruit.", "Apple"),
            PrivatePrompt.Pair("I painted a box.", "A box."),
            PrivatePrompt.Pair("What did I restore? Reply in a few words.", "I restored the past."))
        val statements = rows.map { it.user() }
        assertEquals(statements.first(), ChatPrompts.priorWork(rows.last().user(), statements.dropLast(1)))
        assertNull(ChatPrompts.priorWork("What did I just restore?", statements))
        val request = ChatPrompts.prepare(PrivatePrompt(PrivatePrompt.IDENTITY, rows,
            "Name a tool for that job in one word.", false, true))
        assertTrue("maple bench" in request.question && "past" !in request.question && "box" !in request.question)
        assertTrue(request.history.isEmpty())
    }
}
