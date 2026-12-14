package com.unquietmile.app.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** One walk or run, from Start to Finish. */
@Entity(tableName = "expeditions")
data class Expedition(
    @PrimaryKey val id: String,
    val startedAt: Long,
    val endedAt: Long? = null,
    /** active, paused or finished */
    val status: String = ExpeditionStatus.ACTIVE,
    val distanceM: Double = 0.0,
    val steps: Long = 0,
    /** Time spent not paused, in milliseconds. */
    val movingMs: Long = 0,
    /** Distance thrown away as GPS noise, vehicle travel or bad fixes (for diagnostics). */
    val rejectedM: Double = 0.0,
)

object ExpeditionStatus {
    const val ACTIVE = "active"
    const val PAUSED = "paused"
    const val FINISHED = "finished"
}

/** Per-day totals. Real walking and developer simulation are kept apart. */
@Entity(tableName = "daily_totals")
data class DailyTotal(
    /** Local date, yyyy-MM-dd */
    @PrimaryKey val day: String,
    val distanceM: Double = 0.0,
    val steps: Long = 0,
    val simulatedM: Double = 0.0,
)

@Entity(tableName = "track_points", indices = [Index("expeditionId")])
data class TrackPoint(
    @PrimaryKey(autoGenerate = true) val pk: Long = 0,
    val expeditionId: String,
    val time: Long,
    val latitude: Double,
    val longitude: Double,
    val accuracyM: Float,
)

@Dao
interface TrackingDao {
    @Query("SELECT * FROM expeditions ORDER BY startedAt DESC")
    fun observeExpeditions(): Flow<List<Expedition>>

    @Query("SELECT * FROM expeditions WHERE status != 'finished' ORDER BY startedAt DESC LIMIT 1")
    suspend fun openExpedition(): Expedition?

    @Query("SELECT * FROM expeditions WHERE status != 'finished' ORDER BY startedAt DESC LIMIT 1")
    fun observeOpenExpedition(): Flow<Expedition?>

    @Query("SELECT * FROM expeditions WHERE id = :id")
    suspend fun getExpedition(id: String): Expedition?

    @Upsert
    suspend fun upsertExpedition(e: Expedition)

    @Query("SELECT * FROM daily_totals WHERE day = :day")
    suspend fun getDay(day: String): DailyTotal?

    @Upsert
    suspend fun upsertDay(d: DailyTotal)

    @Query("SELECT * FROM daily_totals ORDER BY day DESC")
    fun observeDays(): Flow<List<DailyTotal>>

    @Query("SELECT * FROM daily_totals")
    suspend fun allDays(): List<DailyTotal>

    @Query("INSERT INTO track_points (expeditionId, time, latitude, longitude, accuracyM) VALUES (:expeditionId, :time, :lat, :lon, :acc)")
    suspend fun addPoint(expeditionId: String, time: Long, lat: Double, lon: Double, acc: Float)

    @Query("SELECT * FROM track_points WHERE expeditionId = :id ORDER BY time")
    suspend fun points(id: String): List<TrackPoint>
}
