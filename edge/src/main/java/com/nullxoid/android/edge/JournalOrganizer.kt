package com.nullxoid.android.edge

import com.nullxoid.android.edge.organize.*
import com.nullxoid.android.edge.vault.VaultController
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class Organizing(val done: Int = 0, val total: Int = 0, val active: Boolean = false,
                               val notice: String = "")

/** One owner for an inference request and the final authorization decision. */
internal class JournalOrganizer(private val vault: VaultController, private val session: InferenceSession) {
    val state = MutableStateFlow(Organizing())
    private var work: Job? = null

    fun cancel() {
        val previous = synchronized(this) {
            val previous = work
            work = null
            state.value = Organizing()
            previous
        }
        previous?.cancel()
    }

    private fun live(owner: Job) = work===owner && owner.isActive && vault.unlocked.value

    fun start(view: Review, model: Boolean, done: () -> Unit = {}) = run(view,done) { owner ->
        withContext(Dispatchers.Default) {
            ThoughtEngine.organize(view.input,model,{ count,total ->
                synchronized(this@JournalOrganizer) {
                    if (!live(owner)) throw CancellationException()
                    state.value = Organizing(count,total,true)
                }
            }) { batch ->
                vault.readForScreen { db,signal -> db.checkOrganizationSource(view.input,signal) }
                ensureActive()
                ask(ThoughtRules.CLASSIFY,batch)
            }
        }
    }

    fun save(view: Review, change: Change, done: () -> Unit) = run(view,done) { change }

    private fun run(view: Review, done: () -> Unit, prepare: suspend (Job) -> Change) {
        if (!vault.unlocked.value || state.value.active) return
        val task = CoroutineScope(Dispatchers.Main.immediate).launch(start=CoroutineStart.LAZY) {
            val owner = coroutineContext.job
            try {
                val change = prepare(owner)
                ensureActive()
                val saved = suspendCancellableCoroutine { result ->
                    vault.changeOrganization(view,change,{ commit ->
                        synchronized(this@JournalOrganizer) {
                            check(live(owner))
                            commit()
                        }
                    }) { if (result.isActive) result.resume(it) }
                }
                synchronized(this@JournalOrganizer) {
                    if (!live(owner)) return@launch
                    work = null
                    state.value = Organizing(notice=if (saved) "" else
                        "Could not save this review. Reopen the source and check available vault space.")
                }
                if (saved) done()
            } catch (stop: CancellationException) {
                synchronized(this@JournalOrganizer) {
                    if (work === owner) {
                        work = null
                        state.value = Organizing()
                    }
                }
                throw stop
            } catch (_: Exception) {
                synchronized(this@JournalOrganizer) {
                    if (!live(owner)) return@launch
                    work = null
                    val p = state.value
                    state.value = Organizing(notice="Stopped after ${p.done} of ${p.total} passages. Previous work is unchanged. Try excerpts only.")
                }
            }
        }
        synchronized(this) {
            if (!vault.unlocked.value || work!=null) { task.cancel(); return }
            work = task
            state.value = Organizing(active=true)
        }
        task.start()
    }

    private suspend fun ask(instruction: String, batch: List<String>): Reply = suspendCancellableCoroutine { result ->
        val json = JSONArray(batch.mapIndexed { i,p -> "${i+1}. $p" }).toString()
        val prompt = PrivatePrompt(instruction,emptyList(),json,false,false,PrivatePrompt.Mode.ORGANIZE)
        val sink = object : InferenceSession.PrivateOutput {
            private var answer = ""
            private var limit = false
            private var truncated = false
            private var exhausted = false
            private var attempts = 1
            override fun changed(response: String) { answer = response }
            override fun contextLimit() { limit = true }
            override fun clipped() { truncated = true }
            override fun emptyReply(retrying: Boolean) {
                answer = ""
                if (retrying) attempts++ else exhausted = true
            }
            override fun finished(completed: Boolean) {
                if (!result.isActive) return
                if (completed || limit || exhausted) result.resume(Reply(answer,truncated,limit,attempts))
                else result.resumeWithException(IllegalStateException("Model stopped"))
                answer = ""
            }
        }
        if (!session.runPrivate(prompt,sink)) result.resumeWithException(IllegalStateException("Model unavailable"))
        else result.invokeOnCancellation { session.stopPrivate(sink) }
    }
}
