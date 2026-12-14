package com.unquietmile.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        SurveyLocation::class, SurveyPhoto::class, VoiceNote::class,
        Expedition::class, DailyTotal::class, TrackPoint::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun surveyDao(): SurveyDao
    abstract fun trackingDao(): TrackingDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "unquiet-mile.db").build()
    }
}
