package com.nullxoid.android.edge

import android.os.Handler
import android.os.Looper
import com.nullxoid.android.edge.vault.VaultController
import kotlinx.coroutines.flow.MutableStateFlow

internal data class TrialResult(val question:String,val response:String,val metrics:TurnMetrics?,val notice:String,
    val firstEmpty: TurnMetrics? = null)
internal data class TrialView(val running:Boolean=false,val results:List<TrialResult> = emptyList(),val notice:String="",
    val extended:Boolean=false)

/** Fixed synthetic turns. Never read the user's journal or append a benchmark to their chat. */
internal class ModelTrial(private val vault:VaultController,private val session:InferenceSession,
    private val metrics:()->TurnMetrics?) {
    val state=MutableStateFlow(TrialView())
    private val main=Handler(Looper.getMainLooper())
    private var epoch=0L
    internal companion object {
        val questions = listOf(
            "What is your name and what can you access here? Use one sentence.",
            "For a fictional journal: I finished a cedar bridge. Maybe I should add a rail. Separate the accomplishment and the idea.",
            "What material did I just mention?",
            "Change topic. Name a color in one word.",
            "What is the birthday of my neighbor? Say when that information is missing."
        )

        fun prompt(rows: List<TrialResult>): PrivatePrompt {
            val pairs = rows.filter { it.response.isNotBlank() }.map { PrivatePrompt.Pair(it.question, it.response) }
            return ChatPrompts.prepare(PrivatePrompt(PrivatePrompt.IDENTITY, pairs, questions[rows.size],
                pairs.size != rows.size, true))
        }
    }
    fun reset() {
        epoch++
        val stop=state.value.running
        state.value=TrialView()
        if(stop) session.stopPrivate()
    }
    fun start(extended: Boolean = false) {
        if (state.value.running || !vault.unlocked.value || session.view().phase != InferenceSession.Phase.READY) return
        reset()
        state.value = TrialView(running = true, extended = extended)
        next(epoch)
    }
    private fun next(ticket:Long) {
        if(ticket!=epoch || !vault.unlocked.value || !state.value.running) return
        val rows=state.value.results
        val extended = state.value.extended
        if (extended && rows.size == LongTrial.count) {
            val checks = rows.indices.filter { LongTrial.expected(it + 1) != null }
            val matches = checks.count { LongTrial.matches(it + 1, rows[it].response) }
            val replies = rows.count { it.response.isNotBlank() }
            val retries = rows.count { it.firstEmpty != null }
            val elapsed = rows.sumOf { (it.metrics?.elapsedMs ?: 0) + (it.firstEmpty?.elapsedMs ?: 0) }
            val peak = rows.maxOf { maxOf(it.metrics?.endPssKiB ?: 0, it.firstEmpty?.endPssKiB ?: 0) }
            state.value = TrialView(false, rows, "Long trial complete · $replies/${rows.size} replies · " +
                "$retries retries · $matches/${checks.size} expected values · ${elapsed / 1000} s inference · " +
                "${peak / 1024} MiB highest sampled PSS. Review the checked answers.", true)
            return
        }
        if (!extended && rows.size == questions.size) {
            val matches = rows.indices.count { TrialChecks.matches(it, rows[it].response) }
            val replies = rows.count { it.response.isNotBlank() }
            state.value = TrialView(false, rows, "Trial complete · $replies/${rows.size} replies · " +
                "$matches/${rows.size} automatic checks matched. Review each answer.")
            return
        }
        val q = if (extended) LongTrial.question(rows.size + 1) else questions[rows.size]
        val request = if (extended) LongTrial.prompt(rows) else prompt(rows)
        val previousMetrics = metrics()
        var latest=""
        var notes=""
        var firstEmpty: TurnMetrics? = null
        var noText = false
        val started=session.runPrivate(request,object:InferenceSession.PrivateOutput {
            override fun changed(response:String){latest=response}
            override fun notice(message:String){notes=listOf(notes,message).filter { it.isNotBlank() }.joinToString(" ")}
            override fun emptyReply(retrying: Boolean) {
                latest = ""
                if (retrying) {
                    firstEmpty = metrics()?.takeUnless { it === previousMetrics }
                    notice("Retried after empty output.")
                } else noText = true
            }
            override fun finished(completed:Boolean){main.post {
                if(ticket!=epoch || !vault.unlocked.value) return@post
                if(!completed && !noText){state.value=TrialView(false,rows,notes.ifBlank{"Trial interrupted."},extended);return@post}
                val current = metrics()?.takeUnless { it === previousMetrics || it === firstEmpty }
                state.value = TrialView(true, rows + TrialResult(q, latest, current, notes, firstEmpty), extended = extended)
                next(ticket)
            }}
        })
        if(!started) state.value=TrialView(false,rows,"Model unavailable. Reload and retry.",extended)
    }
}
