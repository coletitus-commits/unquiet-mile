package com.unquietmile.app.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * A looping whisper bed that can be panned and faded live. Plays a supplied file if there is one,
 * otherwise synthesises soft breathy "whispers" (shaped noise, no words).
 */
class WhisperSynth(private val file: File?) {
    @Volatile var pan = 0f
    @Volatile var level = 0f
    @Volatile private var running = false
    private var thread: Thread? = null
    private var player: MediaPlayer? = null

    fun start() {
        if (running) return
        running = true
        val f = file
        if (f != null && f.exists()) {
            runCatching {
                player = MediaPlayer().apply {
                    setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                    setDataSource(f.path); isLooping = true; prepare(); setVolume(0f, 0f); start()
                }
                thread = Thread {
                    while (running) {
                        val (l, r) = gains()
                        runCatching { player?.setVolume(l, r) }
                        Thread.sleep(50)
                    }
                }.apply { start() }
                return
            }
        }
        thread = Thread { synth() }.apply { start() }
    }

    private fun gains(): Pair<Float, Float> {
        val a = (pan.coerceIn(-1f, 1f) + 1f) * PI.toFloat() / 4f
        val v = level.coerceIn(0f, 1f)
        return v * cos(a) to v * sin(a)
    }

    private fun synth() {
        val rate = 44100
        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(maxOf(min, 4096 * 4))
            .build()
        track.play()
        val rnd = Random(System.nanoTime())
        val frames = 1024
        val buf = ShortArray(frames * 2)
        var lp = 0f; var lp2 = 0f; var hpPrev = 0f; var hpOut = 0f
        // "Breaths": envelopes that start at random, rise and fall.
        var env = 0f; var target = 0f; var hold = 0
        var syllable = 0.0
        var curL = 0f; var curR = 0f
        while (running) {
            val (gl, gr) = gains()
            for (i in 0 until frames) {
                if (hold <= 0) {
                    target = if (target > 0.1f || rnd.nextFloat() < 0.35f) 0f else 0.5f + rnd.nextFloat() * 0.5f
                    hold = (rate * (0.4f + rnd.nextFloat() * 1.4f)).toInt()
                }
                hold--
                env += (target - env) * 0.00012f
                syllable += 2 * PI * (4.5 + 2.0 * sin(syllable * 0.01)) / rate
                val mod = 0.55f + 0.45f * sin(syllable).toFloat()
                val n = rnd.nextFloat() * 2f - 1f
                lp += (n - lp) * 0.35f; lp2 += (lp - lp2) * 0.35f
                hpOut = 0.97f * (hpOut + lp2 - hpPrev); hpPrev = lp2
                val s = hpOut * env * mod * 0.9f
                curL += (gl - curL) * 0.001f; curR += (gr - curR) * 0.001f
                buf[i * 2] = (s * curL * 32767f).toInt().coerceIn(-32767, 32767).toShort()
                buf[i * 2 + 1] = (s * curR * 32767f).toInt().coerceIn(-32767, 32767).toShort()
            }
            track.write(buf, 0, buf.size)
        }
        runCatching { track.stop() }
        track.release()
    }

    fun stop() {
        running = false
        thread = null
        player?.runCatching { stop(); release() }
        player = null
    }
}
