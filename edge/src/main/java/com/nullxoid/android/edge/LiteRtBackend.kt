package com.nullxoid.android.edge

import android.os.Debug
import android.os.SystemClock
import com.google.ai.edge.litertlm.*
import java.io.File
import java.util.function.BooleanSupplier
import java.util.function.Consumer

internal enum class ContextProfile(val title: String, val context: Int, val output: Int) {
    BASELINE("Prototype", 512, 128), CONSERVATIVE("Conservative", 1024, 256),
    BALANCED("Balanced", 2048, 512), EXTENDED("Extended", 4096, 1024)
}

// Settings retain the user's preference. Apply the tested floor only to this load.
internal const val GEMMA_4_E2B = "gemma-4-e2b-it"
internal const val QWEN_3_INT4 = "qwen3-1-7b-int4"
internal fun ModelStore.Model.effectiveProfile(requested: ContextProfile) = when (id) {
    GEMMA_4_E2B, QWEN_3_INT4 -> maxOf(requested, ContextProfile.CONSERVATIVE)
    else -> requested
}

/** Only numeric diagnostics are retained and only while the vault is visible. */
internal data class TurnMetrics(val profile: ContextProfile, val input: Int, val output: Int, val actualContext: Int,
    val firstMs: Long?, val elapsedMs: Long, val endPssKiB: Int,
    val prefill: Int, val pairs: Int, val rendered: Boolean?, val mode: PrivatePrompt.Mode,
    val channelEvents: Int = 0)

@OptIn(ExperimentalApi::class)
internal class LiteRtBackend(private val store: ModelStore, private val profile: () -> ContextProfile,
    private val metrics: (TurnMetrics) -> Unit) : InferenceSession.Backend {
    override fun open(model: File): InferenceSession.Engine {
        val identity = ModelStore.CATALOG.single { store.file(it) == model }
        store.verifyInstalled(identity)
        val chosen = identity.effectiveProfile(profile())
        val qwen = identity.id == QWEN_3_INT4
        Engine.setNativeMinLogSeverity(LogSeverity.FATAL)
        ExperimentalFlags.enableBenchmark = true
        val native = Engine(EngineConfig(modelPath = model.absolutePath, backend = Backend.CPU(),
            maxNumTokens = chosen.context, cacheDir = ":nocache"))
        native.initialize()
        return object : InferenceSession.Engine {
            override fun newTurn(): InferenceSession.Turn = make(null, Consumer {}, BooleanSupplier { false })
            override fun newTurn(prompt: PrivatePrompt, status: Consumer<String>,cancelled:BooleanSupplier) = make(prompt,status,cancelled)
            private fun make(request: PrivatePrompt?, status: Consumer<String>,cancelled:BooleanSupplier): InferenceSession.Turn {
                val start = SystemClock.elapsedRealtime()
                var inputCount = 0
                var actual = chosen.context
                val question = request?.question.orEmpty()
                val history = request?.history.orEmpty().toMutableList()
                fun messages() = history.flatMap { listOf(Message.user(it.user()), Message.model(it.model())) }
                fun config(rows: List<Message>, prefill: Boolean) = ConversationConfig(
                    systemInstruction = request?.instruction?.takeIf { it.isNotEmpty() }?.let { Contents.of(it) },
                    initialMessages = rows, prefillPrefaceOnInit = prefill,
                    // Use the same non-thinking template for counting and decoding.
                    extraContext = if (qwen) mapOf("enable_thinking" to false) else emptyMap(),
                    thinkingConfig = if (qwen) ThinkingConfig(enableThinking = false) else null,
                    maxOutputToken = chosen.output, automaticToolCalling = false)
                if (request != null) {
                    val before = history.size
                    // Bound preflight work for old long messages. The final decision always uses the
                    // model's actual token count, including non-Latin text and its native template.
                    var historyChars=history.sumOf { it.user().length+it.model().length }
                    while(history.isNotEmpty() && historyChars > chosen.context*6) {
                        val oldest=history.removeAt(0)
                        historyChars-=oldest.user().length+oldest.model().length
                    }
                    // Measure the complete, templated input with the artifact's own tokenizer.
                    // This transient session is closed before the generation session allocates its KV cache.
                    while (true) {
                        if(cancelled.asBoolean) throw InferenceSession.ContextLimit("Turn stopped.")
                        var measured = false
                        try {
                            native.createConversation(config(messages() + Message.user(question), true)).use { probe ->
                                inputCount = probe.getTokenCount()
                                // Some executors expose benchmark counters only after decoding.
                                actual = try { probe.getBenchmarkInfo().maxNumTokens.takeIf { it > 0 } ?: chosen.context }
                                    catch (_: RuntimeException) { chosen.context }
                            }
                            measured = inputCount > 0
                            if (measured && inputCount <= PrivatePrompt.inputAllowance(chosen.context,actual,chosen.output)) break
                        } catch (failure: RuntimeException) {
                            // Never log native exception text or send a partial user message.
                            if (history.isEmpty()) throw InferenceSession.ContextLimit(
                                "The model could not fit or prepare this turn. Your writing is saved. Shorten the question or try another context size.")
                        }
                        if (history.isEmpty()) throw InferenceSession.ContextLimit(
                            "The full question does not fit this context. Your writing is saved. Shorten it or choose a larger context in Settings.", measured)
                        val usable=PrivatePrompt.inputAllowance(chosen.context,actual,chosen.output)
                        val drop=PrivatePrompt.dropCount(history.size,if(measured) inputCount else 0,usable)
                        history.subList(0,drop).clear()
                    }
                    if (history.size < before || request.omittedHistory) status.accept("Earlier messages were omitted from this turn.")
                }
                val conversation = native.createConversation(config(messages(), false))
                var first: Long? = null
                var channels = 0
                var rendered: Boolean? = null
                return object : InferenceSession.Turn {
                    override fun start(prompt: String, output: InferenceSession.Output) {
                        // Only the fixed synthetic trial may inspect rendered text. Retain a flag, never the string.
                        if (request?.synthetic == true) {
                            rendered = try {
                                val text = conversation.renderMessageIntoString(Message.user(prompt))
                                history.size == request.history.size &&
                                    TrialChecks.renderedInOrder(text, request)
                            } catch (_: RuntimeException) { null }
                        }
                        conversation.sendMessageAsync(prompt, object : MessageCallback {
                            override fun onMessage(message: Message) {
                                // Count events only. Never display, store or log channel content.
                                if (message.channels.isNotEmpty()) channels++
                                for (part in message.contents.contents) if (part is Content.Text && part.text.isNotEmpty()) {
                                    if (first == null && InferenceSession.visible(part.text))
                                        first = SystemClock.elapsedRealtime() - start
                                    output.text(part.text)
                                }
                            }
                            override fun onDone() = output.ended(false)
                            override fun onError(throwable: Throwable) = output.ended(true)
                        })
                    }
                    override fun channelEvents() = channels
                    override fun completionNotice(): String {
                        val stats = conversation.getBenchmarkInfo()
                        val decoded = stats.lastDecodeTokenCount
                        metrics(TurnMetrics(chosen, inputCount.takeIf { it > 0 } ?: stats.lastPrefillTokenCount,
                            decoded, stats.maxNumTokens.takeIf { it > 0 } ?: actual, first,
                            SystemClock.elapsedRealtime() - start, Debug.getPss().toInt(),
                            stats.lastPrefillTokenCount, history.size, rendered, request?.mode ?: PrivatePrompt.Mode.RAW,
                            channels))
                        return if (decoded >= chosen.output || conversation.getTokenCount() >= actual - 1)
                            "Reply reached the generation limit." else ""
                    }
                    override fun cancel() = conversation.cancelProcess()
                    override fun close() = conversation.close()
                }
            }
            override fun close() = native.close()
        }
    }
}
