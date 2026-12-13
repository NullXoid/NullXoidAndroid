package com.nullxoid.android.edge

import android.os.Handler
import android.os.Looper
import com.nullxoid.android.edge.vault.VaultController
import kotlinx.coroutines.flow.MutableStateFlow

internal data class TrialResult(val question:String,val response:String,val metrics:TurnMetrics?,val notice:String)
internal data class TrialView(val running:Boolean=false,val results:List<TrialResult> = emptyList(),val notice:String="")

/** Fixed synthetic turns. Never read the user's journal or append a benchmark to their chat. */
internal class ModelTrial(private val vault:VaultController,private val session:InferenceSession,
    private val metrics:()->TurnMetrics?) {
    val state=MutableStateFlow(TrialView())
    private val main=Handler(Looper.getMainLooper())
    private var epoch=0L
    private val questions=listOf(
        "What is your name and what can you access here? Use one sentence.",
        "For a fictional journal: I finished a cedar bridge. Maybe I should add a rail. Separate the accomplishment and the idea.",
        "What material did I just mention?",
        "Change topic. Name a color in one word.",
        "What is the birthday of my neighbor? Say when that information is missing."
    )
    fun reset() {
        epoch++
        val stop=state.value.running
        state.value=TrialView()
        if(stop) session.stopPrivate()
    }
    fun start() {
        if(!vault.unlocked.value || session.view().phase!=InferenceSession.Phase.READY) return
        reset();state.value=TrialView(true);next(epoch)
    }
    private fun next(ticket:Long) {
        if(ticket!=epoch || !vault.unlocked.value || !state.value.running) return
        val rows=state.value.results
        if(rows.size==questions.size) {state.value=TrialView(false,rows,"Trial complete. Review each answer.");return}
        val q=questions[rows.size]
        val request=PrivatePrompt(PrivatePrompt.IDENTITY+" No journal sources were supplied for this synthetic trial.",
            rows.map { PrivatePrompt.Pair(it.question,it.response) },q,false)
        var latest=""
        var notes=""
        val started=session.runPrivate(request,object:InferenceSession.PrivateOutput {
            override fun changed(response:String){latest=response}
            override fun notice(message:String){notes=listOf(notes,message).filter { it.isNotBlank() }.joinToString(" ")}
            override fun finished(completed:Boolean){main.post {
                if(ticket!=epoch || !vault.unlocked.value) return@post
                if(!completed || latest.isBlank()){state.value=TrialView(false,rows,notes.ifBlank{"Trial interrupted."});return@post}
                state.value=TrialView(true,rows+TrialResult(q,latest,metrics(),notes))
                next(ticket)
            }}
        })
        if(!started) state.value=TrialView(false,rows,"Model unavailable. Reload and retry.")
    }
}
