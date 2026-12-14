package com.unquietmile.app.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** One AR Laboratory trial: which experiment was tried where, and how well it held up. */
@Entity(tableName = "ar_tests", indices = [Index("locationId")])
data class ArTestResult(
    @PrimaryKey val id: String,
    /** Survey location it was tried at, or null for "wherever I was standing". */
    val locationId: String?,
    /** [ArExperiments] id. */
    val experiment: String,
    /** works, shaky or fails */
    val rating: String,
    val notes: String = "",
    val testedAt: Long,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val accuracyM: Float? = null,
    val headingDeg: Float? = null,
    val elevationDeg: Float? = null,
)

object ArRatings {
    const val WORKS = "works"
    const val SHAKY = "shaky"
    const val FAILS = "fails"
    val all = listOf(WORKS, SHAKY, FAILS)
    fun label(r: String) = when (r) { WORKS -> "Works"; SHAKY -> "Shaky"; FAILS -> "Fails"; else -> r }
}

/** An imported sound and the rule that plays it. */
@Entity(tableName = "audio_cues", indices = [Index("locationId")])
data class AudioCue(
    @PrimaryKey val id: String,
    val title: String,
    /** Path relative to the media folder. */
    val fileName: String,
    /** [AudioKinds] */
    val kind: String = AudioKinds.NARRATION,
    /** [AudioTriggers] */
    val trigger: String = AudioTriggers.MANUAL,
    val locationId: String? = null,
    /** Place trigger: play on arriving within this many metres. */
    val radiusM: Int = 30,
    /** Distance trigger: play every this many metres walked during an expedition. */
    val everyM: Int = 400,
    /** Don't repeat this cue more often than this. */
    val cooldownMin: Int = 10,
    /** AR trigger: the experiment that plays it. */
    val arExperiment: String? = null,
    val volume: Float = 1f,
    val loop: Boolean = false,
    val enabled: Boolean = true,
    val createdAt: Long,
    val lastPlayedAt: Long? = null,
    val durationMs: Long = 0,
)

object AudioKinds {
    const val NARRATION = "narration"
    const val DIALOGUE = "dialogue"
    const val AMBIENT = "ambient"
    const val MUSIC = "music"
    val all = listOf(NARRATION, DIALOGUE, AMBIENT, MUSIC)
    fun label(k: String) = k.replaceFirstChar { it.uppercase() }
    /** Spoken audio interrupts other spoken audio and ducks music; ambient and music loop underneath. */
    fun isVoice(k: String) = k == NARRATION || k == DIALOGUE
}

object AudioTriggers {
    const val MANUAL = "manual"
    const val DISTANCE = "distance"
    const val PLACE = "place"
    const val AR = "ar"
    val all = listOf(MANUAL, DISTANCE, PLACE, AR)
    fun label(t: String) = when (t) {
        MANUAL -> "By hand"
        DISTANCE -> "Distance walked"
        PLACE -> "Arriving at a place"
        AR -> "AR experiment"
        else -> t
    }
}

@Dao
interface LabDao {
    @Query("SELECT * FROM ar_tests ORDER BY testedAt DESC")
    fun observeArTests(): Flow<List<ArTestResult>>

    @Query("SELECT * FROM ar_tests WHERE locationId = :locationId ORDER BY testedAt DESC")
    fun observeArTestsFor(locationId: String): Flow<List<ArTestResult>>

    @Query("SELECT * FROM ar_tests WHERE locationId = :locationId ORDER BY testedAt")
    suspend fun arTestsFor(locationId: String): List<ArTestResult>

    @Upsert
    suspend fun upsertArTest(t: ArTestResult)

    @Query("DELETE FROM ar_tests WHERE id = :id")
    suspend fun deleteArTest(id: String)

    @Query("SELECT * FROM audio_cues ORDER BY createdAt DESC")
    fun observeCues(): Flow<List<AudioCue>>

    @Query("SELECT * FROM audio_cues ORDER BY createdAt DESC")
    suspend fun allCues(): List<AudioCue>

    @Query("SELECT * FROM audio_cues WHERE id = :id")
    suspend fun getCue(id: String): AudioCue?

    @Query("SELECT * FROM audio_cues WHERE locationId = :locationId ORDER BY createdAt")
    fun observeCuesFor(locationId: String): Flow<List<AudioCue>>

    @Upsert
    suspend fun upsertCue(c: AudioCue)

    @Query("UPDATE audio_cues SET lastPlayedAt = :at WHERE id = :id")
    suspend fun markPlayed(id: String, at: Long)

    @Query("DELETE FROM audio_cues WHERE id = :id")
    suspend fun deleteCue(id: String)
}
