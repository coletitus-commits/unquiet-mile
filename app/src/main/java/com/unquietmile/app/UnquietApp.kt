package com.unquietmile.app

import android.app.Application
import com.unquietmile.app.data.AppDatabase
import com.unquietmile.app.data.SurveyRepository
import org.osmdroid.config.Configuration
import java.io.File

class UnquietApp : Application() {
    lateinit var repository: SurveyRepository
        private set

    override fun onCreate() {
        super.onCreate()
        repository = SurveyRepository(this, AppDatabase.build(this).surveyDao())

        // OpenStreetMap tiles: free, no API key. Keep the tile cache inside the app.
        Configuration.getInstance().apply {
            load(this@UnquietApp, getSharedPreferences("osmdroid", MODE_PRIVATE))
            userAgentValue = packageName
            osmdroidBasePath = File(cacheDir, "osmdroid")
            osmdroidTileCache = File(cacheDir, "osmdroid/tiles")
        }
    }
}
