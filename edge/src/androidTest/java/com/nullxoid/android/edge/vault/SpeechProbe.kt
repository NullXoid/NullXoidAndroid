package com.nullxoid.android.edge.vault

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.*
import androidx.test.platform.app.InstrumentationRegistry
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Test

/** Diagnostic only. Never opens a microphone, supplies a journal entry or downloads a language. */
class SpeechProbe {
    @Test fun onDeviceCapabilities() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        val status=Bundle()
        val ready=CountDownLatch(1)
        var service: SpeechRecognizer?=null
        instrumentation.runOnMainSync {
            if(!SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
                status.putString("EDGE_SPEECH","NO_ON_DEVICE_PROVIDER")
                ready.countDown()
            } else try {
                val recognizer=SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                service=recognizer
                if(Build.VERSION.SDK_INT>=33) {
                    val locale=Locale.getDefault().toLanguageTag()
                    val request=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE,locale)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    recognizer.checkRecognitionSupport(request,context.mainExecutor,object: RecognitionSupportCallback {
                        override fun onSupportResult(result: RecognitionSupport) {
                            status.putString("EDGE_SPEECH",if(result.installedOnDeviceLanguages.any { it.equals(locale,true) })
                                "LOCALE_INSTALLED" else "LOCALE_NOT_CONFIRMED")
                            ready.countDown()
                        }
                        override fun onError(error: Int) { status.putString("EDGE_SPEECH","SUPPORT_ERROR_"+error);ready.countDown() }
                    })
                } else {status.putString("EDGE_SPEECH","LOCALE_QUERY_UNAVAILABLE");ready.countDown()}
            } catch(_:Exception) {status.putString("EDGE_SPEECH","SERVICE_BLOCKED");ready.countDown()}
        }
        try {
            check(ready.await(15,TimeUnit.SECONDS))
            instrumentation.sendStatus(2,status)
        } finally { instrumentation.runOnMainSync { service?.destroy() } }
    }
}
