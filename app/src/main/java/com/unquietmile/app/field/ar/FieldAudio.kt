package com.unquietmile.app.field.ar

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.unquietmile.app.audio.WhisperSynth
import com.unquietmile.app.field.Sfx
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Synthesised sound for the Field, so the prototype needs no audio files: a low Veil drone,
 * the lantern's hiss and crackle, and short cues for things that happen. Levels are set
 * from the render thread every frame; the mixing runs on its own thread.
 */
class FieldAudio {
    @Volatile var drone = 0f
    @Volatile var lantern = 0f
    @Volatile var flicker = 1f
    @Volatile var whispers = 0f
    @Volatile private var running = false
    private var thread: Thread? = null
    private val pending = java.util.concurrent.ConcurrentLinkedQueue<Sfx>()
    private var whisper: WhisperSynth? = null

    private class Voice(val sfx: Sfx) { var t = 0.0 }

    fun play(s: Sfx) { if (s != Sfx.NONE) pending.add(s) }

    fun start() {
        if (running) return
        running = true
        thread = Thread({ loop() }, "field-audio").apply { start() }
    }

    fun stop() {
        running = false
        thread = null
        whisper?.stop(); whisper = null
    }

    private fun loop() {
        val rate = 44100
        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(maxOf(min, 4096 * 4))
                .build()
        }.getOrNull() ?: return
        track.play()
        val rnd = Random(System.nanoTime())
        val frames = 512
        val buf = ShortArray(frames * 2)
        val voices = mutableListOf<Voice>()
        val dt = 1.0 / rate
        var ph1 = 0.0; var ph2 = 0.0; var ph3 = 0.0; var lfo = 0.0
        var wind = 0f; var wind2 = 0f
        var hiss = 0f
        var crackEnv = 0f
        var dL = 0f; var lL = 0f
        while (running) {
            while (true) { val s = pending.poll() ?: break; if (voices.size < 12) voices += Voice(s) }
            val w = whispers
            if (w > 0.01f && whisper == null) whisper = WhisperSynth(null).also { it.start() }
            whisper?.level = w * 0.8f
            if (w <= 0.01f && whisper != null) { whisper?.stop(); whisper = null }
            val tDrone = drone * 0.22f
            val tLantern = lantern
            for (i in 0 until frames) {
                dL += (tDrone - dL) * 0.0004f
                lL += (tLantern - lL) * 0.0008f
                lfo += dt * 0.11
                ph1 += dt * 55.0; ph2 += dt * 55.0 * 1.4983; ph3 += dt * 110.6
                val beat = 0.6 + 0.4 * sin(2 * PI * lfo)
                var drn = (sin(2 * PI * ph1) * 0.55 + sin(2 * PI * ph2) * 0.3 * beat + sin(2 * PI * ph3) * 0.12).toFloat()
                val n = rnd.nextFloat() * 2f - 1f
                wind += (n - wind) * 0.02f; wind2 += (wind - wind2) * 0.02f
                drn += wind2 * 6f * beat.toFloat()
                var s = drn * dL
                // Lantern: soft hiss and random crackles; more of both when it gutters.
                hiss += (n - hiss) * 0.5f
                if (rnd.nextFloat() < (0.00018f + (1f - flicker).coerceAtLeast(0f) * 0.002f)) crackEnv = 0.6f + rnd.nextFloat() * 0.4f
                crackEnv *= 0.9965f
                s += (hiss * 0.025f + n * crackEnv * 0.35f) * lL
                var l = s; var r = s
                val it = voices.iterator()
                while (it.hasNext()) {
                    val v = it.next()
                    val (o, done) = voice(v, rnd, n)
                    v.t += dt
                    l += o; r += o
                    if (done) it.remove()
                }
                buf[i * 2] = (l * 26000f).toInt().coerceIn(-32767, 32767).toShort()
                buf[i * 2 + 1] = (r * 26000f).toInt().coerceIn(-32767, 32767).toShort()
            }
            track.write(buf, 0, buf.size)
        }
        runCatching { track.stop() }
        track.release()
    }

    private fun voice(v: Voice, rnd: Random, n: Float): Pair<Float, Boolean> {
        val t = v.t
        fun tone(f: Double) = sin(2 * PI * f * t)
        return when (v.sfx) {
            Sfx.BELL -> {
                val e = exp(-t * 1.4)
                ((tone(660.0) * 0.5 + tone(1325.0) * 0.3 + tone(1987.0) * 0.15 + tone(2640.0) * 0.08) * e * 0.35).toFloat() to (t > 3.0)
            }
            Sfx.CHIME -> {
                val e1 = exp(-t * 3.0); val e2 = if (t > 0.12) exp(-(t - 0.12) * 3.0) else 0.0
                ((tone(1046.5) * e1 + tone(1568.0) * e2) * 0.18).toFloat() to (t > 1.6)
            }
            Sfx.WHOOSH -> {
                val e = sin(PI * (t / 0.9).coerceIn(0.0, 1.0))
                (n * e.toFloat() * 0.16f) to (t > 0.9)
            }
            Sfx.TICK -> {
                val beat = (t * 5.0) % 1.0
                val click = if (beat < 0.01) (1.0 - beat / 0.01) else 0.0
                ((tone(3200.0) * click * 0.25) + n * click * 0.1).toFloat() to (t > 1.6)
            }
            Sfx.THUD -> ((tone(58.0) * exp(-t * 9.0) * 0.6) + n * exp(-t * 30.0) * 0.15).toFloat() to (t > 0.6)
            Sfx.PAGE -> (n * exp(-t * 18.0).toFloat() * 0.12f) to (t > 0.3)
            Sfx.HUM -> {
                val e = sin(PI * (t / 2.4).coerceIn(0.0, 1.0))
                ((tone(196.0) + tone(197.3) * 0.8 + tone(392.5) * 0.3) * e * 0.12).toFloat() to (t > 2.4)
            }
            Sfx.NONE -> 0f to true
        }
    }
}
