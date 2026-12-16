package com.unquietmile.app.lab

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Speaks sculpture lines: a recorded file if there is one, else the phone's voice, panned toward the figure. */
class SculptureVoices(context: Context) {
    private val waiting = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    @Volatile private var ready = false
    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
        if (ready) runCatching { tts.language = Locale.UK }
    }
    private var player: MediaPlayer? = null
    private var counter = 0

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) {}
            override fun onDone(id: String) { waiting.remove(id)?.complete(Unit) }
            @Deprecated("Deprecated in Java") override fun onError(id: String) { waiting.remove(id)?.complete(Unit) }
            override fun onError(id: String, code: Int) { waiting.remove(id)?.complete(Unit) }
            override fun onStop(id: String, interrupted: Boolean) { waiting.remove(id)?.complete(Unit) }
        })
    }

    /** Speaks and suspends until finished (or a generous timeout). [pan] is -1 left .. +1 right. */
    suspend fun say(text: String, audio: File?, style: VoiceStyle, pan: Float) {
        val p = pan.coerceIn(-1f, 1f)
        if (audio != null && audio.exists()) {
            val done = CompletableDeferred<Unit>()
            val mp = MediaPlayer()
            try {
                mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                mp.setDataSource(audio.path); mp.prepare()
                mp.setVolume((1f - p).coerceAtMost(1f), (1f + p).coerceAtMost(1f))
                mp.setOnCompletionListener { done.complete(Unit) }
                player = mp
                mp.start()
                withTimeoutOrNull(mp.duration.toLong() + 2000) { done.await() }
            } catch (e: Exception) {
                // fall through to text-to-speech
            } finally {
                mp.release(); if (player === mp) player = null
            }
            return
        }
        if (!ready || text.isBlank()) { kotlinx.coroutines.delay(1500); return }
        val id = "sc-${counter++}"
        val done = CompletableDeferred<Unit>()
        waiting[id] = done
        tts.setPitch(style.pitch.coerceIn(0.3f, 2.5f))
        tts.setSpeechRate(style.rate.coerceIn(0.4f, 2.5f))
        val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_PAN, p) }
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, params, id)
        withTimeoutOrNull(2000L + text.length * 120L) { done.await() }
        waiting.remove(id)
    }

    fun stop() {
        player?.runCatching { stop() }
        if (ready) tts.stop()
    }

    fun shutdown() {
        stop()
        tts.shutdown()
    }
}
