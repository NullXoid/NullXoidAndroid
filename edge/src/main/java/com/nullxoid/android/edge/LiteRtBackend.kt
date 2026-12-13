package com.nullxoid.android.edge

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import java.io.File

internal class LiteRtBackend(private val store: ModelStore) : InferenceSession.Backend {
    override fun open(model: File): InferenceSession.Engine {
        val identity = ModelStore.CATALOG.single { store.file(it) == model }
        store.verifyInstalled(identity)
        val engine = Engine(
            EngineConfig(
                modelPath = model.absolutePath,
                backend = Backend.CPU(),
                maxNumTokens = 512,
                cacheDir = ":nocache",
            )
        )
        engine.initialize()
        return object : InferenceSession.Engine {
            override fun newTurn(): InferenceSession.Turn {
                val conversation = engine.createConversation(
                    ConversationConfig(automaticToolCalling = false, maxOutputToken = 128)
                )
                return object : InferenceSession.Turn {
                    override fun start(prompt: String, output: InferenceSession.Output) {
                        conversation.sendMessageAsync(prompt, object : MessageCallback {
                            override fun onMessage(message: Message) {
                                for (part in message.contents.contents) {
                                    if (part is Content.Text) output.text(part.text)
                                }
                            }

                            override fun onDone() = output.ended(false)
                            override fun onError(throwable: Throwable) = output.ended(true)
                        })
                    }

                    override fun cancel() = conversation.cancelProcess()
                    override fun close() = conversation.close()
                }
            }

            override fun close() = engine.close()
        }
    }
}
