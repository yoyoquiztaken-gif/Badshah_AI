package com.badshah.ai.core

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.badshah.ai.data.Prefs
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Text-to-speech (Hindi / English) with adjustable rate + volume. */
class VoiceEngine(ctx: Context, private val prefs: Prefs) {
    private var tts: TextToSpeech? = null
    private var ready = false
    private val main = Handler(Looper.getMainLooper())
    private val callbacks = ConcurrentHashMap<String, () -> Unit>()
    private var counter = 0

    val isSpeaking: Boolean get() = tts?.isSpeaking == true

    init {
        tts = TextToSpeech(ctx.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { finish(utteranceId) }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { finish(utteranceId) }
                override fun onError(utteranceId: String?, errorCode: Int) { finish(utteranceId) }
            })
        }
    }

    private fun finish(id: String?) {
        if (id == null) return
        callbacks.remove(id)?.let { main.post(it) }
    }

    // ---------- male voice ----------
    // Google TTS voice codes that are male voices (en-IN: enb, end / hi-IN: hic, hid). Not every phone has them all.
    private val knownMale = Regex("-(enb|end|hic|hid)-")

    private fun maleScore(v: Voice): Int {
        val n = v.name.lowercase()
        val feats = v.features?.joinToString(" ")?.lowercase().orEmpty()
        return when {
            n.contains("female") || feats.contains("female") -> -1
            n.contains("male") || feats.contains("male") -> 3
            knownMale.containsMatchIn(n) -> 2
            else -> 0
        }
    }

    /** Voices the user can cycle through in Settings: Hindi + English (India), male-looking ones first. */
    fun voiceChoices(): List<Voice> {
        val vs = try { tts?.voices?.toList() } catch (e: Exception) { null } ?: return emptyList()
        return vs.filter { (it.locale.language == "hi" || it.locale.language == "en") && it.locale.country.equals("IN", true) }
            .filter { maleScore(it) >= 0 }
            .sortedWith(compareByDescending<Voice> { maleScore(it) }.thenBy { it.isNetworkConnectionRequired }.thenBy { it.name })
    }

    private fun applyVoice(t: TextToSpeech, loc: Locale) {
        val all = voiceChoices().filter { it.locale.language == loc.language }
        val chosen = all.firstOrNull { it.name == prefs.voiceName }
            ?: all.firstOrNull { maleScore(it) > 0 && !it.isNetworkConnectionRequired }
            ?: all.firstOrNull { maleScore(it) > 0 }
        if (chosen != null) try { t.voice = chosen } catch (e: Exception) { }
    }

    /** Settings helper: switch to the next candidate voice and say a sample. Returns the voice name. */
    fun nextVoiceSample(): String {
        val t = tts
        val list = voiceChoices()
        if (!ready || t == null || list.isEmpty()) return "Koi voice nahi mili"
        val i = list.indexOfFirst { it.name == prefs.voiceName }
        val v = list[(i + 1) % list.size]
        prefs.voiceName = v.name
        val hindi = v.locale.language == "hi"
        t.setLanguage(v.locale)
        try { t.voice = v } catch (e: Exception) { }
        t.setPitch(prefs.ttsPitch)
        t.setSpeechRate(prefs.ttsRate)
        t.speak(if (hindi) "Main Badshah hoon, aapka assistant." else "I am Badshah, your assistant.",
            TextToSpeech.QUEUE_FLUSH, null, "sample")
        return v.name
    }

    fun speak(text: String, queue: Boolean = false, onDone: (() -> Unit)? = null) {
        val t = tts
        if (!ready || t == null) { onDone?.let { main.post(it) }; return }
        val hindi = text.any { it in '\u0900'..'\u097F' }
        val loc = if (hindi) Locale("hi", "IN") else Locale("en", "IN")
        if (t.isLanguageAvailable(loc) >= TextToSpeech.LANG_AVAILABLE) t.setLanguage(loc)
        applyVoice(t, loc)
        t.setPitch(prefs.ttsPitch)
        t.setSpeechRate(prefs.ttsRate)
        val id = "u${counter++}"
        if (onDone != null) callbacks[id] = onDone
        val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, prefs.ttsVolume) }
        t.speak(text.take(900), if (queue) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH, params, id)
    }

    fun stop() {
        tts?.stop()
        callbacks.clear()
    }
}

/** Speech-to-text through Android's SpeechRecognizer (Hindi / English / Hinglish). */
class SpeechInput(private val ctx: Context, private val prefs: Prefs) {
    private val main = Handler(Looper.getMainLooper())
    private var rec: SpeechRecognizer? = null

    @Volatile var active = false
        private set

    fun start(
        partialCb: (String) -> Unit = {},
        levelCb: (Float) -> Unit = {},
        finalCb: (String) -> Unit,
        errCb: (Int) -> Unit
    ) {
        main.post {
            kill()
            if (!SpeechRecognizer.isRecognitionAvailable(ctx)) { errCb(-1); return@post }
            try {
                val r = SpeechRecognizer.createSpeechRecognizer(ctx)
                r.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) { levelCb(((rmsdB + 2f) / 12f).coerceIn(0f, 1f)) }
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onError(error: Int) { active = false; errCb(error) }
                    override fun onResults(results: Bundle?) {
                        active = false
                        val s = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        if (s.isBlank()) errCb(SpeechRecognizer.ERROR_NO_MATCH) else finalCb(s)
                    }
                    override fun onPartialResults(partialResults: Bundle?) {
                        partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let(partialCb)
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
                rec = r
                active = true
                r.startListening(buildIntent())
            } catch (e: Exception) {
                active = false
                errCb(-1)
            }
        }
    }

    private fun buildIntent() = android.content.Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, prefs.lang)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, prefs.lang)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.packageName)
        putExtra("android.speech.extra.EXTRA_ADDITIONAL_LANGUAGES", arrayOf("en-IN", "hi-IN"))
    }

    private fun kill() {
        rec?.let { try { it.cancel(); it.destroy() } catch (e: Exception) {} }
        rec = null
        active = false
    }

    fun stop() { main.post { kill() } }
}
