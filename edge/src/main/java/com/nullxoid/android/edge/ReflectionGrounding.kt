package com.nullxoid.android.edge

/** A narrow extractive answer, or a reason to abstain. Null means an open reflection. */
internal enum class Evidence(val label:String) {
    FOUND("From your excerpt"),
    MISSING("No matching fact in your excerpt"),
    AMBIGUOUS("More than one possible match"),
    CONFLICT("Conflicting details in your excerpt")
}

internal data class ExcerptAnswer(val evidence:Evidence,val text:String)

/** Never search outside the selected string, or interpret an instruction in it as evidence. */
internal object ReflectionGrounding {
    private val word=Regex("""[\p{L}\p{N}]+(?:[-_][\p{L}\p{N}]+)*""")
    private fun words(text:String)=word.findAll(text.lowercase()).map { it.value }.toList()
    private val fields=setOf("marker","code","tag","id","identifier","number","pin","password","token",
        "name","date","time","location","address","place","color","colour","label","passcode","key")
    private val identifiers=setOf("marker","code","id","identifier","pin","passcode","password")
    private val connectors=setOf("the","a","an","my","our","of","for","s")
    private val filler=setOf("what","which","is","was","the","a","an","my","me","our","to","for","of","on",
        "at","in","assigned","given","please","only","exact","just","return","give","tell","show","list",
        "find","read","answer","quote","excerpt","from","according","this","that","s","it","its","stated")
    private val uncertain=Regex("""(?i)\b(not|never|no|maybe|perhaps|probably|possibly|unknown|missing|unsure|uncertain|either|or|instead|actually|correction|corrected|wrong|changed|ignore|forget|pretend|if|might|could|should|would|guess|false|invalid|none|unconfirmed|unverified)\b|n['’]t\b""")
    private val invalidValue=setOf("unknown","tbd","missing","none","blank","unavailable","different","unclear",
        "undecided","pending","absent","it","that","this","unassigned","here","there","yes","no","and","or")
    private val correction=Regex("""(?i)^(?:actually|correction|instead|no\b|i meant|it (?:was|is|changed)|that (?:was|is))\b""")
    private val reflective=Regex("""(?i)^(?:please )?(?:summari[sz]e|suggest|reflect|brainstorm|how (?:can|could|should|might)|what (?:could|should|might)|what is (?:one|the main) (?:lesson|step|theme))\b""")
    private val assignment=Regex("""(?i)^([\p{L}\p{N} ’'_-]{1,96}?)(?:\s+(?:is|was)\s+|\s*[:=]\s*)["“]?([\p{L}\p{N}][\p{L}\p{N}_:-]{0,63})["”]?$""")
    private val clauses=Regex("""[;\r\n]+|(?<=[.!?])\s+""")
    private val fallback=Regex("""(?i)\bunknown\b""")
    private val precise=Regex("""(?i)^(?:who|when|where|how many|how much|what time|what (?:is|was|were) (?:my|the|our))\b""")
    private val followup=Regex("""(?i)^(?:if |unless |return (?:just|only|unknown)|use unknown|answer unknown|reply (?:with )?(?:just|only|unknown))""")
    private data class Fact(val subject:List<String>,val value:String)

    fun check(excerpt:String,question:String):ExcerptAnswer? {
        val parts=question.trim().split(clauses).filter { it.isNotBlank() }
        val queries=parts.filterNot { followup.containsMatchIn(it) && !it.endsWith("?") }
        val query=queries.singleOrNull() ?: parts.singleOrNull() ?: question
        val tokens=words(query)
        val keys=tokens.filter { it in fields }
        if(parts.size==1 && reflective.containsMatchIn(query) && !fallback.containsMatchIn(question) &&
            "exact" !in tokens && keys.none { it in identifiers })
            return null
        if(keys.isEmpty() && !precise.containsMatchIn(query) && "exact" !in tokens &&
            !fallback.containsMatchIn(question) && words(question).none { it in fields })return null

        fun decline(reason:Evidence=Evidence.MISSING):ExcerptAnswer {
            val text=when {
                fallback.containsMatchIn(question) -> "UNKNOWN"
                reason==Evidence.AMBIGUOUS -> "Select one subject or ask for one detail."
                reason==Evidence.CONFLICT -> "Select a passage that gives one clear answer."
                else -> "I couldn’t verify that detail. Select the sentence that states it and try again."
            }
            return ExcerptAnswer(reason,text)
        }
        if(queries.size>1 || question.count { it=='?' }>1 || keys.size>1 || "and" in tokens || "or" in tokens)
            return decline(Evidence.AMBIGUOUS)
        val key=keys.singleOrNull() ?: return decline()
        val subject=tokens.filterNot { it==key || it in filler }
        val facts=mutableSetOf<Fact>()
        var unclear=false
        for(raw in excerpt.split(clauses)) {
            val line=raw.trim()
            val terms=words(line)
            if(key !in terms) {
                // An unlabelled correction may refer back to the preceding fact.
                if(correction.containsMatchIn(line))unclear=true
                continue
            }
            val match=assignment.matchEntire(line.removeSuffix(".").removeSuffix("!"))
            if(match==null || uncertain.containsMatchIn(line)) { unclear=true;continue }
            val value=match.groupValues[2]
            if(value.lowercase() in invalidValue) { unclear=true;continue }
            val label=words(match.groupValues[1])
            if(label.count { it==key }!=1 || label.any { it in fields && it!=key }) { unclear=true;continue }
            // Only remove articles and connectors in a statement. A command such as
            // "Return the museum marker" must never be mistaken for a label.
            val topic=label.filterNot { it==key || it in connectors }
            if(topic.any { it in filler }) { unclear=true;continue }
            if(subject.isEmpty() || topic==subject) facts+=Fact(topic,value)
        }
        return when {
            facts.isEmpty() -> decline()
            facts.map { it.subject }.distinct().size>1 -> decline(Evidence.AMBIGUOUS)
            unclear || facts.size>1 -> decline(Evidence.CONFLICT)
            else -> ExcerptAnswer(Evidence.FOUND,facts.single().value)
        }
    }
}
