package com.unquietmile.app.media

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import java.io.File

class VoiceRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var startedAt = 0L

    val isRecording get() = recorder != null

    fun start(target: File) {
        stopQuietly()
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
        r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        r.setAudioEncodingBitRate(96_000)
        r.setAudioSamplingRate(44_100)
        r.setOutputFile(target.absolutePath)
        r.prepare()
        r.start()
        recorder = r
        startedAt = System.currentTimeMillis()
    }

    /** Returns the recording length in milliseconds, or null if it failed. */
    fun stop(): Long? {
        val r = recorder ?: return null
        recorder = null
        return try {
            r.stop()
            System.currentTimeMillis() - startedAt
        } catch (e: RuntimeException) {
            null
        } finally {
            r.release()
        }
    }

    fun stopQuietly() {
        stop()
    }
}

class VoicePlayer {
    private var player: MediaPlayer? = null
    var playingPath: String? = null
        private set

    fun toggle(file: File, onFinished: () -> Unit) {
        if (playingPath == file.path) {
            stop(); onFinished(); return
        }
        stop()
        val p = MediaPlayer()
        try {
            p.setDataSource(file.path)
            p.prepare()
        } catch (e: Exception) {
            p.release(); onFinished(); return
        }
        p.setOnCompletionListener { stop(); onFinished() }
        p.start()
        player = p
        playingPath = file.path
    }

    fun stop() {
        player?.runCatching { stop() }
        player?.release()
        player = null
        playingPath = null
    }
}
