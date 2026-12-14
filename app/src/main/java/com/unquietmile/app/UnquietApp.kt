package com.unquietmile.app

import android.app.Application
import com.unquietmile.app.data.AppDatabase
import com.unquietmile.app.data.SurveyRepository
import org.osmdroid.config.Configuration
import java.io.File

class UnquietApp : Application() {
    lateinit var repository: SurveyRepository
        private set
    lateinit var database: AppDatabase
        private set
    lateinit var prefs: Prefs
        private set
    val cases: com.unquietmile.app.story.CaseManager by lazy { com.unquietmile.app.story.CaseManager(this) }

    override fun onCreate() {
        super.onCreate()
        database = AppDatabase.build(this)
        repository = SurveyRepository(this, database.surveyDao())
        prefs = Prefs(this)

        // OpenStreetMap tiles: free, no API key. Keep the tile cache inside the app.
        Configuration.getInstance().apply {
            load(this@UnquietApp, getSharedPreferences("osmdroid", MODE_PRIVATE))
            userAgentValue = packageName
            osmdroidBasePath = File(cacheDir, "osmdroid")
            osmdroidTileCache = File(cacheDir, "osmdroid/tiles")
        }
    }
}
