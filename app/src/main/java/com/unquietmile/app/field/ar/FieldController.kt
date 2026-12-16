package com.unquietmile.app.field.ar

import android.app.Activity
import android.content.Context
import com.google.ar.core.Anchor
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Session
import com.google.ar.core.exceptions.UnavailableApkTooOldException
import com.google.ar.core.exceptions.UnavailableDeviceNotCompatibleException
import com.google.ar.core.exceptions.UnavailableSdkTooOldException
import com.google.ar.core.exceptions.UnavailableUserDeclinedInstallationException
import com.unquietmile.app.field.FieldWorld
import com.unquietmile.app.field.Kind
import com.unquietmile.app.field.MotionGuard
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.ConcurrentLinkedQueue

/** Where a thing is on screen this moment, for taps and hints. Pixels, top-left origin. */
data class EntityView(
    val id: Int,
    val kind: Kind,
    val x: Float,
    val y: Float,
    val radius: Float,
    val distance: Float,
    val lit: Float,
)

data class FieldSnapshot(
    val tracking: Boolean = false,
    val trackingHint: String? = "Starting the camera…",
    val surfaces: Int = 0,
    val speed: Float = 0f,
    val motion: MotionGuard.State = MotionGuard.State.UNKNOWN,
    val veil: Float = 0f,
    val veilOn: Boolean = false,
    val lantern: Boolean = false,
    val things: Int = 0,
    val visible: List<EntityView> = emptyList(),
    val width: Int = 0,
    val height: Int = 0,
    val noticeSerial: Int = 0,
    val interruptions: Int = 0,
    val queued: Int = 0,
)

sealed interface FieldCommand {
    data class SpawnAhead(val kind: Kind) : FieldCommand
    data object SpawnTestSet : FieldCommand
}

/**
 * Owns the ARCore session, the anchors and the game world for as long as the Field screen's
 * back-stack entry lives, so stepping out to the map and back doesn't throw everything away.
 * The renderer runs on the GL thread; UI calls lock [world] before touching it.
 */
class FieldController(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("field", Context.MODE_PRIVATE)
    val world = FieldWorld(prefs.getString("satchel", "")!!.split('\n').filter { it.isNotBlank() })
    val audio = FieldAudio()
    val commands = ConcurrentLinkedQueue<FieldCommand>()
    internal val anchors = HashMap<Int, Anchor>()
    private val _snapshot = MutableStateFlow(FieldSnapshot())
    val snapshot: StateFlow<FieldSnapshot> = _snapshot
    internal fun publish(s: FieldSnapshot) { _snapshot.value = s }

    /** Lantern beam centre as a fraction of the screen (top-left origin) and radius as a fraction of height. */
    @Volatile var beamX = 0.5f
    @Volatile var beamY = 0.45f
    @Volatile var beamR = 0.26f
    @Volatile var showDebug = false

    var session: Session? = null; private set
    private var installRequested = false

    sealed interface Start {
        data object Ready : Start
        data object Installing : Start
        data class Failed(val message: String) : Start
    }

    /** Create the AR session, asking Google Play Services for AR to install or update if needed. */
    fun ensureSession(activity: Activity): Start {
        if (session != null) return Start.Ready
        return try {
            when (ArCoreApk.getInstance().requestInstall(activity, !installRequested)) {
                ArCoreApk.InstallStatus.INSTALL_REQUESTED -> { installRequested = true; Start.Installing }
                ArCoreApk.InstallStatus.INSTALLED -> {
                    val s = Session(activity)
                    val cfg = Config(s).apply {
                        planeFindingMode = Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
                        focusMode = Config.FocusMode.AUTO
                        lightEstimationMode = Config.LightEstimationMode.DISABLED
                        updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                    }
                    s.configure(cfg)
                    session = s
                    Start.Ready
                }
                null -> Start.Failed("AR could not start.")
            }
        } catch (e: UnavailableUserDeclinedInstallationException) {
            Start.Failed("Google Play Services for AR is needed for the live camera. Install it from the Play Store, then come back.")
        } catch (e: UnavailableDeviceNotCompatibleException) {
            Start.Failed("This phone doesn't support ARCore.")
        } catch (e: UnavailableApkTooOldException) {
            Start.Failed("Please update Google Play Services for AR in the Play Store.")
        } catch (e: UnavailableSdkTooOldException) {
            Start.Failed("This build of Unquiet Mile is too old for the installed AR services.")
        } catch (e: Exception) {
            Start.Failed("AR could not start: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    fun saveSatchel() {
        val items = synchronized(world) { world.satchel.toList() }
        prefs.edit().putString("satchel", items.joinToString("\n")).apply()
    }

    fun clearSatchel() {
        synchronized(world) { world.satchel.clear() }
        saveSatchel()
    }

    fun close() {
        audio.stop()
        anchors.values.forEach { runCatching { it.detach() } }
        anchors.clear()
        session?.close()
        session = null
    }
}
