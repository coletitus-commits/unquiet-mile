package com.unquietmile.app.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        SurveyLocation::class, SurveyPhoto::class, VoiceNote::class,
        Expedition::class, DailyTotal::class, TrackPoint::class,
        ArTestResult::class, AudioCue::class,
    ],
    // Every version bump needs a migration so updates never wipe saved locations.
    version = 2,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun surveyDao(): SurveyDao
    abstract fun trackingDao(): TrackingDao
    abstract fun labDao(): LabDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, DB_NAME).build()

        const val DB_NAME = "unquiet-mile.db"
    }
}
