package com.nullxoid.android.edge

import com.nullxoid.android.edge.memory.*
import com.nullxoid.android.edge.vault.VaultMessage
import org.junit.Assert.*
import org.junit.Test

class MemoryTurnTest {
    private val topic = "favorite_color"
    private fun use(value: String) = MemoryUse(Revision("item",1,10,10,
        Proposal(topic,value,MemorySource.Manual,MemoryScope.AllChats)),1)
    private fun user(text: String) = VaultMessage("user",text)
    private fun turn(query: String, value: String = "purple", prior: List<VaultMessage> = emptyList()) =
        MemoryTurn.resolve(checkNotNull(MemoryTopics.match(query,listOf(topic))),use(value),prior+user(query),query)

    @Test fun topicNormalizationAndSuggestions() {
        assertEquals(topic,MemoryTopics.key("My Favourite Colour"))
        assertEquals(topic,MemoryTopics.key("favorite_color"))
        assertEquals(topic to "dark green",MemoryTopics.suggestion("Actually, my favourite colour is dark green now."))
        assertNull(MemoryTopics.suggestion("My favorite color is red?"))
        for(label in listOf("", "This", "a\nb", "a".repeat(65), "a!")) assertNull(MemoryTopics.key(label))
    }

    @Test fun namedLookupsUseOneApprovedTopic() {
        val topics=listOf("project","favorite_color","preferred_name","goal")
        for (q in listOf("What's my favourite colour?", "What is my favorite color?",
            "What do you remember about my favorite color?","Recall my favorite color.")) {
            assertEquals(topic,MemoryTopics.match(q,topics)?.topic)
        }
        assertEquals("preferred_name",MemoryTopics.match("What should you call me?",topics)?.topic)
        assertEquals("project",MemoryTopics.match("Help me plan my project.",topics)?.topic)
        assertNull(MemoryTopics.match("Use my goal and my project",topics))
    }

    @Test fun memoryDoesNotExpandScopeOfJournalQuestionsOrBulkRequests() {
        for(q in listOf("What is my favorite color in my journal?", "What was my favorite color?",
            "What did I tell you earlier?", "What do you remember about me?", "My favorite color is red.",
            "Show everything", "Use my favorite color without the journal", "Forget my favorite color",
            "Change topic. What is my favorite color?", "Write about my friend's favorite color.")) {
            assertNull(q,MemoryTopics.match(q,listOf(topic)))
        }
    }

    @Test fun linkedRepliesCannotBeQuotedAsOrdinaryHistory() {
        val q="What did you just say?"
        val page=listOf(user("What is my favorite color?"),VaultMessage("assistant","purple",memoryTopic=topic),user(q))
        val response=DiscussRecall.lookup(q,page,listOf(user(q)),emptyList())
        assertNotNull(response)
        assertFalse(response!!.text.contains("purple"))
    }

    @Test fun chatCorrectionSuppressesOldFactsEvenAfterChangingTopic() {
        val q="What is my favorite color?"
        val original=turn(q)
        assertEquals("purple",original.answer?.text)
        assertNotNull(original.use)
        val history=listOf(user("My favorite color is now green."),VaultMessage("assistant","red"),
            user("Actually, pink."),user("Change topic."),user("Actually, gold."))
        val current=turn(q,prior=history)
        assertEquals("pink",current.answer?.text)
        assertNull(current.use)
        val advice=turn("Suggest a scarf in my favorite color.",prior=history)
        assertNull(advice.use)
        assertTrue("pink" in advice.prompt!!.question)
        assertFalse("purple" in advice.prompt.question)
    }

    @Test fun personalizedPromptIsBoundedAndDoesNotLeakThroughRetry() {
        val result=turn("Plan a room in my favorite color.", "blue \"<test>\"")
        val p=checkNotNull(result.prompt)
        assertNotNull(result.use)
        assertEquals(PrivatePrompt.Mode.MEMORY,p.mode)
        assertFalse(p.instruction.contains("blue"))
        assertTrue(p.history.isEmpty() && p.question.contains("blue") && !p.question.contains("<test>"))
        val retry=p.retryEmpty()
        assertEquals(p.instruction,retry.instruction)
        assertTrue(retry.question.endsWith(p.question))
        assertNull(retry.retryEmpty())
    }
}
