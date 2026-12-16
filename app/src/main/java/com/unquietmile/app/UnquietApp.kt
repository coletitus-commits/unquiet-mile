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
    val sandbox: com.unquietmile.app.sandbox.Sandbox by lazy { com.unquietmile.app.sandbox.Sandbox(this) }
    val lens: com.unquietmile.app.lens.LensStore by lazy { com.unquietmile.app.lens.LensStore(this) }
    val audio: com.unquietmile.app.audio.AudioDirector by lazy {
        com.unquietmile.app.audio.AudioDirector(this, repository, database.labDao())
    }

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
