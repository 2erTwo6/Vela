package com.vela.browser

import android.app.Activity
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/** Minimal read-aloud controller backed by Android TextToSpeech. */
class TtsController(private val activity: Activity, private val onState: (Boolean) -> Unit) : TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    var ready: Boolean = false
        private set
    private var pending: String? = null
    private val chunks: MutableList<String> = mutableListOf()

    init { tts = TextToSpeech(activity, this) }

    override fun onInit(status: Int) {
        ready = status == TextToSpeech.SUCCESS
        if (!ready) { onState(false); return }
        val engine = tts ?: return
        try {
            val lang = Locale.getDefault()
            val r = engine.setLanguage(lang)
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) engine.setLanguage(Locale.US)
            engine.setSpeechRate(1.0f)
        } catch (_: Exception) { }
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { }
            override fun onDone(utteranceId: String?) {
                activity.runOnUiThread {
                    if (utteranceId == "vela-" + (chunks.size - 1)) onState(false)
                }
            }
            @Deprecated("deprecated")
            override fun onError(utteranceId: String?) { activity.runOnUiThread { onState(false) } }
            override fun onError(utteranceId: String?, errorCode: Int) { activity.runOnUiThread { onState(false) } }
        })
        pending?.let { pending = null; speak(it) }
    }

    fun speak(text: String) {
        val clean = text.replace(Regex("[\\t ]+"), " ").replace(Regex("\\n{2,}"), "\n\n").trim()
        if (clean.isEmpty()) { onState(false); return }
        if (!ready) { pending = clean; return }
        val engine = tts ?: return
        chunks.clear()
        var rest = clean
        while (rest.length > 2800) {
            var cut = rest.lastIndexOfAny(charArrayOf('。', '.', '!', '?', '\n', '；', ';'), 2800)
            if (cut < 1000) cut = 2800
            chunks.add(rest.substring(0, cut + 1))
            rest = rest.substring(cut + 1)
        }
        if (rest.isNotBlank()) chunks.add(rest)
        engine.stop()
        for ((i, c) in chunks.withIndex()) {
            engine.speak(c, TextToSpeech.QUEUE_ADD, null, "vela-$i")
        }
        onState(true)
    }

    fun stop() {
        try { tts?.stop() } catch (_: Exception) { }
        chunks.clear()
        pending = null
        onState(false)
    }

    fun shutdown() {
        try { tts?.stop(); tts?.shutdown() } catch (_: Exception) { }
        tts = null
        ready = false
    }
}
