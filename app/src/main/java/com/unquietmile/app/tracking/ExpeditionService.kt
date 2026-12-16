package com.unquietmile.app.tracking

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.unquietmile.app.MainActivity
import com.unquietmile.app.R
import com.unquietmile.app.UnquietApp
import com.unquietmile.app.data.DailyTotal
import com.unquietmile.app.data.Expedition
import com.unquietmile.app.data.ExpeditionStatus
import com.unquietmile.app.data.TrackingDao
import com.unquietmile.app.sensors.LocationTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

data class LiveTracking(
    val expeditionId: String,
    val distanceM: Double,
    val steps: Long,
    val movingMs: Long,
    val accuracyM: Float?,
    val verdict: FixVerdict?,
    val stepSensor: Boolean,
)

/** Live numbers for the UI while the service runs. Null when nothing is being tracked. */
object TrackingHub {
    internal val _live = MutableStateFlow<LiveTracking?>(null)
    val live: StateFlow<LiveTracking?> = _live
}

/** Start, pause, resume and finish expeditions from the UI. */
object ExpeditionControl {
    fun start(context: Context) {
        ContextCompat.startForegroundService(context, Intent(context, ExpeditionService::class.java).setAction(ExpeditionService.ACTION_START))
    }

    fun pause(context: Context) {
        if (TrackingHub.live.value != null) {
            context.startService(Intent(context, ExpeditionService::class.java).setAction(ExpeditionService.ACTION_PAUSE))
        }
    }

    /** Finishes whatever expedition is open, running or paused. */
    suspend fun finish(context: Context) {
        if (TrackingHub.live.value != null) {
            context.startService(Intent(context, ExpeditionService::class.java).setAction(ExpeditionService.ACTION_FINISH))
        } else {
            val dao = (context.applicationContext as UnquietApp).database.trackingDao()
            dao.openExpedition()?.let {
                dao.upsertExpedition(it.copy(status = ExpeditionStatus.FINISHED, endedAt = System.currentTimeMillis()))
            }
        }
    }
}

/**
 * Foreground service that keeps measuring while the screen is off or another app (music, podcasts) is in front.
 * Android shows its notification for as long as an expedition is running.
 */
class ExpeditionService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutex = Mutex()
    private lateinit var dao: TrackingDao
    private val filter = DistanceFilter()

    private var expedition: Expedition? = null
    private var segmentStartedAt = 0L
    private var locationJob: Job? = null
    private var stepListener: SensorEventListener? = null
    private var lastStepTotal: Float? = null
    private var accuracy: Float? = null
    private var verdict: FixVerdict? = null
    private var lastNotified = 0L
    private var lastSaved = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        dao = (application as UnquietApp).database.trackingDao()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!goForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        val action = intent?.action ?: ACTION_RESTORE
        scope.launch { mutex.withLock { handle(action) } }
        return START_STICKY
    }

    private suspend fun handle(action: String) {
        when (action) {
            ACTION_START -> {
                if (expedition != null) return
                val open = dao.openExpedition()
                begin(open ?: Expedition(id = UUID.randomUUID().toString(), startedAt = System.currentTimeMillis()))
            }
            ACTION_RESTORE -> {
                if (expedition != null) return
                val open = dao.openExpedition()
                if (open != null && open.status == ExpeditionStatus.ACTIVE) begin(open) else shutDown()
            }
            ACTION_PAUSE -> end(ExpeditionStatus.PAUSED)
            ACTION_REPLAY -> (application as UnquietApp).audio.replayLast()
            ACTION_FINISH -> {
                if (expedition == null) {
                    dao.openExpedition()?.let { dao.upsertExpedition(it.copy(status = ExpeditionStatus.FINISHED, endedAt = System.currentTimeMillis())) }
                    shutDown()
                } else {
                    end(ExpeditionStatus.FINISHED)
                }
            }
        }
    }

    private suspend fun begin(e: Expedition) {
        val active = e.copy(status = ExpeditionStatus.ACTIVE)
        expedition = active
        dao.upsertExpedition(active)
        segmentStartedAt = System.currentTimeMillis()
        filter.reset()
        filter.hasStepSensor = startSteps()
        startLocation()
        publish(force = true)
    }

    private suspend fun end(status: String) {
        val e = expedition ?: return shutDown()
        val now = System.currentTimeMillis()
        val done = e.copy(
            status = status,
            movingMs = e.movingMs + (now - segmentStartedAt),
            endedAt = if (status == ExpeditionStatus.FINISHED) now else null,
        )
        dao.upsertExpedition(done)
        expedition = null
        shutDown()
    }

    private fun shutDown() {
        locationJob?.cancel(); locationJob = null
        stopSteps()
        TrackingHub._live.value = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startLocation() {
        locationJob?.cancel()
        locationJob = scope.launch {
            try {
                LocationTracker(this@ExpeditionService).fixes(2000).collect { onLocation(it) }
            } catch (e: SecurityException) {
                mutex.withLock { end(ExpeditionStatus.PAUSED) }
            }
        }
    }

    private var distanceAtLastStoryRefresh = 0.0

    private suspend fun onLocation(l: Location) {
        val cases = (application as UnquietApp).cases
        scope.launch { runCatching { cases.ensureLoaded(); cases.onPosition(l) } }
        val sandbox = (application as UnquietApp).sandbox
        if (sandbox.started) scope.launch { runCatching { sandbox.ensureReady(); sandbox.onPosition(l) } }
        val walked = expedition?.distanceM ?: 0.0
        if (walked - distanceAtLastStoryRefresh > 100) {
            distanceAtLastStoryRefresh = walked
            scope.launch { runCatching { cases.refresh() } }
            if (sandbox.started) scope.launch { runCatching { sandbox.refresh() } }
        }
        mutex.withLock {
            val e = expedition ?: return
            val result = filter.onFix(Fix(System.currentTimeMillis(), l.latitude, l.longitude, if (l.hasAccuracy()) l.accuracy else 99f))
            accuracy = if (l.hasAccuracy()) l.accuracy else null
            verdict = result.verdict
            if (result.addedM > 0 || result.rejectedM > 0) {
                expedition = e.copy(distanceM = e.distanceM + result.addedM, rejectedM = e.rejectedM + result.rejectedM)
            }
            if (result.addedM > 0) {
                addToToday(distanceM = result.addedM, steps = 0)
                dao.addPoint(e.id, System.currentTimeMillis(), l.latitude, l.longitude, accuracy ?: 0f)
            }
            if (result.verdict == FixVerdict.ANCHOR) {
                dao.addPoint(e.id, System.currentTimeMillis(), l.latitude, l.longitude, accuracy ?: 0f)
            }
            save()
            publish()
            if (result.addedM > 0 || result.verdict == FixVerdict.ANCHOR) {
                (application as UnquietApp).audio.onPosition(l, e.id, expedition?.distanceM ?: e.distanceM)
            }
        }
    }

    private fun startSteps(): Boolean {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
        if (!granted) return false
        val sm = getSystemService(SensorManager::class.java) ?: return false
        val sensor = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) ?: return false
        lastStepTotal = null
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val total = event.values[0]
                val prev = lastStepTotal
                lastStepTotal = total
                if (prev == null) return
                val delta = (total - prev).toLong().coerceAtLeast(0)
                if (delta == 0L) return
                scope.launch {
                    mutex.withLock {
                        val e = expedition ?: return@withLock
                        filter.onSteps(System.currentTimeMillis(), delta)
                        expedition = e.copy(steps = e.steps + delta)
                        addToToday(distanceM = 0.0, steps = delta)
                        save()
                        publish()
                    }
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        stepListener = listener
        return sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
    }

    private fun stopSteps() {
        stepListener?.let { getSystemService(SensorManager::class.java)?.unregisterListener(it) }
        stepListener = null
    }

    private suspend fun addToToday(distanceM: Double, steps: Long) {
        val day = LocalDate.now().toString()
        val cur = dao.getDay(day) ?: DailyTotal(day)
        dao.upsertDay(cur.copy(distanceM = cur.distanceM + distanceM, steps = cur.steps + steps))
    }

    private suspend fun save() {
        val e = expedition ?: return
        val now = System.currentTimeMillis()
        if (now - lastSaved < 5_000) return
        lastSaved = now
        dao.upsertExpedition(e.copy(movingMs = e.movingMs + (now - segmentStartedAt)))
    }

    private fun publish(force: Boolean = false) {
        val e = expedition ?: return
        val now = System.currentTimeMillis()
        val live = LiveTracking(
            expeditionId = e.id,
            distanceM = e.distanceM,
            steps = e.steps,
            movingMs = e.movingMs + (now - segmentStartedAt),
            accuracyM = accuracy,
            verdict = verdict,
            stepSensor = filter.hasStepSensor,
        )
        TrackingHub._live.value = live
        if (force || now - lastNotified > 5_000) {
            lastNotified = now
            getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, buildNotification(live))
        }
    }

    private fun goForeground(): Boolean = try {
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, buildNotification(TrackingHub.live.value),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
        )
        true
    } catch (e: Exception) {
        false
    }

    private fun buildNotification(live: LiveTracking?): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val pause = PendingIntent.getService(
            this, 1, Intent(this, ExpeditionService::class.java).setAction(ACTION_PAUSE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val replay = PendingIntent.getService(
            this, 2, Intent(this, ExpeditionService::class.java).setAction(ACTION_REPLAY),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = if (live == null) "Starting…" else
            "%.2f mi · %,d steps".format(Locale.US, live.distanceM / 1609.344, live.steps)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Expedition under way")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(open)
            .addAction(0, "Pause", pause)
            .addAction(0, "Replay narration", replay)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Expedition tracking", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while a walk is being measured"
            }
        )
    }

    override fun onDestroy() {
        expedition?.let { e ->
            // Killed mid-walk: keep what we have so it can resume.
            val now = System.currentTimeMillis()
            val snapshot = e.copy(movingMs = e.movingMs + (now - segmentStartedAt))
            (application as UnquietApp).repository.appScope.launch { dao.upsertExpedition(snapshot) }
        }
        locationJob?.cancel()
        stopSteps()
        TrackingHub._live.value = null
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "start"
        const val ACTION_PAUSE = "pause"
        const val ACTION_FINISH = "finish"
        const val ACTION_RESTORE = "restore"
        const val ACTION_REPLAY = "replay"
        private const val CHANNEL_ID = "expedition"
        private const val NOTIFICATION_ID = 42
    }
}
