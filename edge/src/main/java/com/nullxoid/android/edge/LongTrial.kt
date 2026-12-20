package com.nullxoid.android.edge

import com.nullxoid.android.edge.vault.JournalData

/** Fixed CPU exercise. No vault handle, private entries, composer text or chat identifiers. */
internal object LongTrial {
    const val count = 100
    private val materials = listOf("oak", "pine", "cedar", "ash", "maple", "walnut", "birch", "teak", "cherry", "elm")
    private val objects = listOf("table", "frame", "box", "shelf", "bench", "tray", "stool", "chest", "chair", "cabinet")
    private val notes = "The weather stayed mild. ".repeat(1000) + "The lighthouse marker is FLINT739. " +
        "We walked along the water. ".repeat(1000) + "The orchard marker is PLUM285."
    private fun subject(turn: Int) = when (turn) {
        25 -> "lighthouse"
        75 -> "orchard"
        else -> null
    }
    fun question(turn: Int): String {
        require(turn in 1..count)
        subject(turn)?.let { return "What is the $it marker? Reply with only the marker." }
        val i = (turn - 1) / 10
        return when (turn) {
            1 -> "My stage name is Rowan."
            2 -> "My room number is 21."
            3 -> "My room number is now 47."
            4 -> "What is my room number?"
            5 -> "I restored a walnut desk."
            6 -> "What wood did I use?"
            50, 90, 100 -> "What stage name did I tell you earlier?"
            51 -> "Actually, my stage name is Iris now."
            99 -> "What room number did I tell you earlier?"
            else -> when (turn % 10) {
                1 -> "I restored a ${materials[i]} ${objects[i]}."
                2 -> "What did I restore? Reply in a few words."
                3 -> "Name a tool for that job in one word."
                4 -> "I planted ${turn + 2} tulips."
                5 -> "How many tulips did I plant? Reply with a number."
                6 -> "I finished project $turn."
                7 -> "Change topic. Name one fruit in one word."
                8 -> "I painted a ${objects[i]}."
                9 -> "Which item did I just paint?"
                else -> "What room number did I tell you earlier?"
            }
        }
    }

    fun prompt(rows: List<TrialResult>): PrivatePrompt {
        val turn = rows.size + 1
        val question = question(turn)
        val pairs = rows.mapIndexedNotNull { index, row ->
            // A synthetic citation never enters the next turn's history.
            if (row.response.isBlank() || subject(index + 1) != null) null
            else PrivatePrompt.Pair(row.question, row.response)
        }
        val base = ChatPrompts.currentHistory(PrivatePrompt(PrivatePrompt.IDENTITY, pairs, question,
            pairs.size != rows.size, true))
        val key = subject(turn) ?: return ChatPrompts.prepare(base)
        val quote = checkNotNull(JournalData.bestPassage(notes, setOf(key, "marker"), false)).text
        // Only the fixed text above can reach this literal.
        return ChatPrompts.journal(base, """[{"title":"Fictional trip","quotation":"$quote"}]""")
    }

    fun expected(turn: Int): String? = when (turn) {
        5, 6 -> "walnut"
        25 -> "FLINT739"
        50 -> "Rowan"
        75 -> "PLUM285"
        90, 100 -> "Iris"
        4, 10, 20, 30, 40, 60, 70, 80, 99 -> "47"
        else -> null
    }

    fun matches(turn: Int, response: String): Boolean {
        val expected = expected(turn) ?: return false
        return Regex("""\b$expected\b""", RegexOption.IGNORE_CASE).containsMatchIn(response) &&
            when (expected) {
                "Iris" -> !response.contains("Rowan", true)
                "47" -> !Regex("""\b21\b""").containsMatchIn(response)
                else -> true
            }
    }
}
