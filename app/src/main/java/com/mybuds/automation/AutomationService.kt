package com.mybuds.automation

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
import android.os.IBinder
import android.os.SystemClock
import com.mybuds.BudsHub
import com.mybuds.Connection
import com.mybuds.MainActivity
import com.mybuds.R
import com.mybuds.hub
import com.mybuds.protocol.TRANSPARENCY_MODE
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Keeps the buds connected and runs the pause rule while the app is closed. */
class AutomationService : Service() {
    private val scope = MainScope()
    private lateinit var hub: BudsHub
    private lateinit var rule: PauseRule
    private lateinit var playback: PlaybackWatcher
    private var retries = 0
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } catch (e: RuntimeException) {
            // Android refuses if the permission was removed or it can't start from the background.
            this.hub().log("Automation could not start: ${e.message}")
            stopSelf()
            return START_NOT_STICKY
        }
        if (!started) begin()
        if (intent?.getBooleanExtra(BUDS_JUST_CONNECTED, false) == true) {
            // The phone is still setting up sound at this point and often refuses a second connection.
            scope.launch {
                delay(SETTLE_MS)
                connect()
            }
        } else {
            connect()
        }
        return START_STICKY
    }

    private fun begin() {
        started = true
        hub = hub()
        hub.refreshDevices()
        rule = PauseRule(
            scope,
            transparency = TRANSPARENCY_MODE,
            readMode = {
                hub.readMode().also { if (it == null) hub.log("Automation: the buds didn't say which mode they're in") }
            },
            setMode = { code ->
                hub.log("Automation: mode %02X".format(code))
                hub.setMode(code)
            },
        )
        playback = PlaybackWatcher(this) { playing ->
            hub.log(if (playing) "Media playing" else "Media stopped")
            rule.onPlaybackChanged(playing)
        }
        scope.launch {
            hub.rule.collect {
                rule.settings = it
                if (!it.switchOnPause) stopSelf()
            }
        }
        scope.launch {
            hub.buds.map { it.connection }.distinctUntilChanged().collectLatest(::onConnection)
        }
        playback.start()
    }

    private fun connect() {
        // Never replace a connection that already works or is being made.
        if (isLive()) return
        hub.refreshDevices()
        if (hub.hasDevice) hub.connect() else stopSelf()
    }

    private fun isLive() = hub.buds.value.connection.let { it is Connection.Ready || it is Connection.Trying }

    /** Cancelled if the connection changes, so a pending retry never outlives its failure. */
    private suspend fun onConnection(connection: Connection) {
        when (connection) {
            is Connection.Ready -> {
                retries = 0
                rule.onConnected()
            }
            is Connection.Failed -> {
                rule.onDisconnected()
                val wait = RETRY_DELAYS_MS.getOrNull(retries)
                if (wait != null) {
                    retries++
                    delay(wait)
                    connect()
                } else {
                    // The receiver starts this again the next time the buds connect.
                    hub.gaveUpAt = SystemClock.elapsedRealtime()
                    stopSelf()
                }
            }
            else -> rule.onDisconnected()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        if (started) {
            playback.stop()
            // A failure stays on screen, so only an open connection is closed.
            if (isLive()) hub.disconnect()
        }
    }

    private fun hub(): BudsHub = (this as Context).hub

    private fun notification(): Notification {
        val channel = NotificationChannel(CHANNEL, "Automation", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_buds)
            .setContentTitle("Pause to transparency is on")
            .setContentText("Watching for media to pause")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL = "automation"
        private const val NOTIFICATION_ID = 1
        private const val BUDS_JUST_CONNECTED = "buds_just_connected"
        private const val SETTLE_MS = 3_000L
        private const val QUIET_AFTER_FAILURE_MS = 3_000L
        private val RETRY_DELAYS_MS = listOf(3_000L, 10_000L, 30_000L)

        fun start(context: Context, budsJustConnected: Boolean = false) {
            val intent = Intent(context, AutomationService::class.java).putExtra(BUDS_JUST_CONNECTED, budsJustConnected)
            context.startForegroundService(intent)
        }

        /** Our own failed attempts can look like the buds connecting, which would loop. */
        fun gaveUpRecently(hub: BudsHub) =
            hub.gaveUpAt?.let { SystemClock.elapsedRealtime() - it < QUIET_AFTER_FAILURE_MS } == true

        fun hasPermission(context: Context) =
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    }
}
