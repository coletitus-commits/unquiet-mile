package com.unquietmile.app.audio

import android.content.Context
import android.location.Location
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.unquietmile.app.data.AudioCue
import com.unquietmile.app.data.AudioKinds
import com.unquietmile.app.data.AudioTriggers
import com.unquietmile.app.data.LabDao
import com.unquietmile.app.data.SurveyRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class NowPlaying(
    val voice: String? = null,
    val ambient: String? = null,
    val music: String? = null,
    val lastVoiceCueId: String? = null,
    val lastVoiceTitle: String? = null,
)

/**
 * Plays imported audio cues. Spoken lines (narration, dialogue) play one at a time and duck the
 * app's own ambience and music, and ask other apps (Spotify etc.) to duck too. Ambience and music
 * loop underneath. Output follows the phone's normal route, so Bluetooth headphones just work.
 * Triggers are checked by the expedition service, which keeps running with the screen locked.
 */
class AudioDirector(private val context: Context, private val repo: SurveyRepository, private val lab: LabDao) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val am = context.getSystemService(AudioManager::class.java)
    private val sp = context.getSharedPreferences("audio", Context.MODE_PRIVATE)

    private var voice: MediaPlayer? = null
    private var ambient: MediaPlayer? = null
    private var music: MediaPlayer? = null
    private var ambientVol = 1f
    private var musicVol = 1f
    private var focus: AudioFocusRequest? = null

    private val _now = MutableStateFlow(NowPlaying())
    val now: StateFlow<NowPlaying> = _now

    private val _log = MutableStateFlow<List<String>>(emptyList())
    /** Most recent first: what played and why. */
    val log: StateFlow<List<String>> = _log

    val cues: StateFlow<List<AudioCue>> = lab.observeCues().stateIn(scope, SharingStarted.Eagerly, emptyList())

    // Settings
    private val _triggersOn = MutableStateFlow(sp.getBoolean("triggersOn", true))
    val triggersOn: StateFlow<Boolean> = _triggersOn
    fun setTriggersOn(v: Boolean) { sp.edit().putBoolean("triggersOn", v).apply(); _triggersOn.value = v }

    /** Narration frequency: minimum minutes between automatically triggered spoken lines. */
    private val _minGapMin = MutableStateFlow(sp.getInt("minGapMin", 2))
    val minGapMin: StateFlow<Int> = _minGapMin
    fun setMinGapMin(v: Int) { sp.edit().putInt("minGapMin", v).apply(); _minGapMin.value = v }

    private var lastAutoVoiceAt = 0L

    // ---------- Playback ----------

    fun play(cue: AudioCue, reason: String = "played by hand") {
        val file = repo.mediaFile(cue.fileName)
        if (!file.exists()) { note("${cue.title}: file missing"); return }
        val voiceKind = AudioKinds.isVoice(cue.kind)
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(if (voiceKind) AudioAttributes.CONTENT_TYPE_SPEECH else AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val p = MediaPlayer()
        try {
            p.setAudioAttributes(attrs)
            p.setDataSource(file.path)
            p.prepare()
        } catch (e: Exception) {
            p.release(); note("${cue.title}: couldn't play (${e.message})"); return
        }
        val vol = cue.volume.coerceIn(0f, 1f)
        when {
            voiceKind -> {
                voice?.runCatching { stop(); release() }
                voice = p
                p.setVolume(vol, vol)
                requestFocus(transient = true)
                duck(true)
                p.setOnCompletionListener {
                    it.release(); if (voice === it) { voice = null; duck(false); abandonFocusIfIdle(); _now.value = _now.value.copy(voice = null) }
                }
                _now.value = _now.value.copy(voice = cue.title, lastVoiceCueId = cue.id, lastVoiceTitle = cue.title)
            }
            cue.kind == AudioKinds.AMBIENT -> {
                ambient?.runCatching { stop(); release() }
                ambient = p; ambientVol = vol
                p.isLooping = cue.loop
                p.setVolume(vol, vol)
                requestFocus(transient = false)
                p.setOnCompletionListener { it.release(); if (ambient === it) { ambient = null; _now.value = _now.value.copy(ambient = null); abandonFocusIfIdle() } }
                _now.value = _now.value.copy(ambient = cue.title)
            }
            else -> {
                music?.runCatching { stop(); release() }
                music = p; musicVol = vol
                p.isLooping = cue.loop
                p.setVolume(vol, vol)
                requestFocus(transient = false)
                p.setOnCompletionListener { it.release(); if (music === it) { music = null; _now.value = _now.value.copy(music = null); abandonFocusIfIdle() } }
                _now.value = _now.value.copy(music = cue.title)
            }
        }
        p.start()
        if (voiceKind) duck(true)
        note("${cue.title}: $reason")
        scope.launch(Dispatchers.IO) { lab.markPlayed(cue.id, System.currentTimeMillis()) }
    }

    fun replayLast() {
        val id = _now.value.lastVoiceCueId ?: return
        scope.launch {
            val cue = withContext(Dispatchers.IO) { lab.getCue(id) } ?: return@launch
            play(cue, "replayed")
        }
    }

    fun stopVoice() { voice?.runCatching { stop(); release() }; voice = null; duck(false); _now.value = _now.value.copy(voice = null); abandonFocusIfIdle() }
    fun stopAmbient() { ambient?.runCatching { stop(); release() }; ambient = null; _now.value = _now.value.copy(ambient = null); abandonFocusIfIdle() }
    fun stopMusic() { music?.runCatching { stop(); release() }; music = null; _now.value = _now.value.copy(music = null); abandonFocusIfIdle() }
    fun stopAll() { stopVoice(); stopAmbient(); stopMusic() }

    private fun duck(on: Boolean) {
        val f = if (on) 0.3f else 1f
        ambient?.runCatching { setVolume(ambientVol * f, ambientVol * f) }
        music?.runCatching { setVolume(musicVol * f, musicVol * f) }
    }

    private fun requestFocus(transient: Boolean) {
        val req = AudioFocusRequest.Builder(if (transient) AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK else AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .setOnAudioFocusChangeListener { }
            .build()
        focus?.let { am?.abandonAudioFocusRequest(it) }
        focus = req
        am?.requestAudioFocus(req)
    }

    private fun abandonFocusIfIdle() {
        if (voice == null && ambient == null && music == null) focus?.let { am?.abandonAudioFocusRequest(it); focus = null }
        else if (voice == null && focus != null) requestFocus(transient = false)
    }

    private fun note(text: String) {
        val stamp = SimpleDateFormat("h:mm a", Locale.US).format(Date())
        _log.value = (listOf("$stamp  $text") + _log.value).take(30)
    }

    // ---------- Triggers ----------

    private var expeditionId: String? = null
    private val distanceBucket = mutableMapOf<String, Long>()
    private val insidePlace = mutableMapOf<String, Boolean>()

    /** Called by the expedition service on every accepted GPS fix. */
    fun onPosition(l: Location, expeditionId: String, walkedM: Double) {
        if (!_triggersOn.value) return
        if (this.expeditionId != expeditionId) {
            this.expeditionId = expeditionId
            distanceBucket.clear()
            insidePlace.clear()
        }
        scope.launch {
            for (cue in cues.value) {
                if (!cue.enabled) continue
                when (cue.trigger) {
                    AudioTriggers.DISTANCE -> {
                        val every = cue.everyM.coerceAtLeast(20)
                        val bucket = (walkedM / every).toLong()
                        val prev = distanceBucket[cue.id]
                        distanceBucket[cue.id] = bucket
                        if (prev != null && bucket > prev && bucket > 0) auto(cue, "after ${(bucket * every)} m walked")
                    }
                    AudioTriggers.PLACE -> {
                        val locId = cue.locationId ?: continue
                        val loc = withContext(Dispatchers.IO) { repo.dao.getLocation(locId) } ?: continue
                        val lat = loc.latitude ?: continue; val lon = loc.longitude ?: continue
                        val d = FloatArray(1)
                        Location.distanceBetween(l.latitude, l.longitude, lat, lon, d)
                        val inside = d[0] <= cue.radiusM
                        val was = insidePlace[cue.id] ?: false
                        insidePlace[cue.id] = inside
                        if (inside && !was) auto(cue, "arrived at ${loc.realName.ifBlank { "a place" }}")
                    }
                }
            }
        }
    }

    /** Called when an AR Laboratory experiment reaches its moment (envelope opened, figure appears…). */
    fun onArEvent(experiment: String, locationId: String?) {
        for (cue in cues.value) {
            if (!cue.enabled || cue.trigger != AudioTriggers.AR || cue.arExperiment != experiment) continue
            if (cue.locationId != null && cue.locationId != locationId) continue
            play(cue, "AR: $experiment")
        }
    }

    private fun auto(cue: AudioCue, reason: String) {
        val now = System.currentTimeMillis()
        val cooldown = cue.cooldownMin * 60_000L
        if (cue.lastPlayedAt != null && now - cue.lastPlayedAt < cooldown) return
        if (AudioKinds.isVoice(cue.kind)) {
            if (now - lastAutoVoiceAt < _minGapMin.value * 60_000L) { note("${cue.title}: skipped (too soon after the last line)"); return }
            if (voice != null) { note("${cue.title}: skipped (another line was playing)"); return }
            lastAutoVoiceAt = now
        }
        play(cue, reason)
    }

    // ---------- Import ----------

    suspend fun import(uri: Uri): AudioCue = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val display = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: "Audio"
        val ext = display.substringAfterLast('.', "").lowercase().takeIf { it.matches(Regex("[a-z0-9]{1,5}")) }
            ?: resolver.getType(uri)?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) } ?: "mp3"
        val id = UUID.randomUUID().toString()
        val rel = "cues/$id.$ext"
        resolver.openInputStream(uri)?.use { input -> repo.prepareMediaFile(rel).outputStream().use { input.copyTo(it) } }
            ?: error("Couldn't open that file.")
        val duration = runCatching {
            MediaMetadataRetriever().use { r -> r.setDataSource(repo.mediaFile(rel).path); r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0L }
        }.getOrDefault(0L)
        val title = display.substringBeforeLast('.').replace('_', ' ').replace('-', ' ').trim().ifEmpty { "Audio" }
        val lower = title.lowercase()
        val kind = when {
            "ambien" in lower || "ambience" in lower || "rain" in lower || "wind" in lower -> AudioKinds.AMBIENT
            "music" in lower || "theme" in lower -> AudioKinds.MUSIC
            "dialog" in lower -> AudioKinds.DIALOGUE
            else -> AudioKinds.NARRATION
        }
        val cue = AudioCue(
            id = id, title = title, fileName = rel, kind = kind,
            loop = kind == AudioKinds.AMBIENT || kind == AudioKinds.MUSIC,
            createdAt = System.currentTimeMillis(), durationMs = duration,
        )
        lab.upsertCue(cue)
        cue
    }

    suspend fun delete(cue: AudioCue) = withContext(Dispatchers.IO) {
        repo.mediaFile(cue.fileName).delete()
        lab.deleteCue(cue.id)
    }
}
