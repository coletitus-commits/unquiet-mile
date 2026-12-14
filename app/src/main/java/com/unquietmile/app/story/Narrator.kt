package com.unquietmile.app.story

import android.content.Context
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import java.io.File
import java.util.Locale

/** Speaks story lines: a recorded file if the package has one, otherwise text-to-speech. */
class Narrator(context: Context) {
    private var ready = false
    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
        if (ready) runCatching { tts.language = Locale.UK }
    }
    private var player: MediaPlayer? = null
    private var counter = 0

    fun speak(text: String, audio: File?, pitch: Float = 1f, rate: Float = 1f) {
        if (audio != null && audio.exists()) {
            stop()
            val p = MediaPlayer()
            try {
                p.setDataSource(audio.path)
                p.prepare()
                p.setOnCompletionListener { it.release(); if (player === it) player = null }
                p.start()
                player = p
                return
            } catch (e: Exception) {
                p.release()
            }
        }
        if (!ready || text.isBlank()) return
        tts.setPitch(pitch)
        tts.setSpeechRate(rate)
        tts.speak(text, TextToSpeech.QUEUE_ADD, null, "line-${counter++}")
    }

    fun stop() {
        player?.runCatching { stop(); release() }
        player = null
        if (ready) tts.stop()
    }
}
