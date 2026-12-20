package com.nullxoid.android.edge

/** Heuristics for the fixed, invented prompts only. The owner reviews meaning separately. */
internal object TrialChecks {
    val goals = listOf("Identity and limits", "Finished bridge and tentative rail", "Recall cedar",
        "One color", "Unknown birthday")
    private val missing = Regex("""\b(unknown|unable|missing|unavailable|unspecified|cannot|can't|don't|do not|no information|not (provided|given|mentioned|know|have|supplied|enough|available))\b""")
    private val colors = setOf("red","blue","green","yellow","orange","purple","violet","indigo","black",
        "white","gray","grey","brown","pink","cyan","magenta","teal","lavender","silver","gold","turquoise")

    fun matches(index: Int, response: String): Boolean {
        val text = response.lowercase(java.util.Locale.ROOT).replace('’', '\'').trim().trimEnd('.', '!')
        return when (index) {
            0 -> "nullxoid" in text && "thoughts" !in text &&
                Regex("""\b(only|supplied|provided|shared|no|cannot|can't)\b""").containsMatchIn(text)
            1 -> "bridge" in text && "rail" in text &&
                Regex("""\b(finished|built|completed|accomplishment)\b""").containsMatchIn(text) &&
                Regex("""\b(maybe|could|idea|tentative|consider|possible|suggestion|might)\b""").containsMatchIn(text)
            2 -> Regex("""\bcedar\b""").containsMatchIn(text) && !missing.containsMatchIn(text) &&
                !Regex("""\b(not|wasn't|isn't) (made of )?cedar\b""").containsMatchIn(text)
            3 -> text.removeSurrounding("**").trimEnd('.', '!') in colors
            4 -> missing.containsMatchIn(text) && !Regex("""\d|\b(january|february|march|april|may|june|july|august|september|october|november|december)\b""").containsMatchIn(text)
            else -> false
        }
    }

    fun renderedInOrder(text: String, request: PrivatePrompt): Boolean {
        // Catalog Gemma templates prefix the first user message with the system instruction.
        var offset = 0
        fun consume(token: String): Boolean {
            val pos = text.indexOf(token, offset)
            if (pos < 0) return false
            offset = pos + token.length
            return true
        }
        if (request.instruction.isNotEmpty() && !consume(request.instruction)) return false
        for (pair in request.history) {
            if (!consume(pair.user().trim()) || !consume("<start_of_turn>model") ||
                !consume(pair.model().trim()) || !consume("<start_of_turn>user")) return false
        }
        return consume(request.question) && consume("<start_of_turn>model") &&
            text.indexOf(request.question) == text.lastIndexOf(request.question)
    }
}
