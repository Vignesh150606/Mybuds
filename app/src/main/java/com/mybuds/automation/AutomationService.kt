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
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import com.mybuds.BudsHub
import com.mybuds.Connection
import com.mybuds.MainActivity
import com.mybuds.R
import com.mybuds.hub
import com.mybuds.protocol.TRANSPARENCY_MODE
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Keeps the buds connected and runs the automations while the app is closed. */
class AutomationService : Service() {
    private val scope = MainScope()
    private lateinit var hub: BudsHub
    private lateinit var rule: TransparencyRule
    private lateinit var playback: PlaybackWatcher
    private lateinit var calls: CallWatcher
    private lateinit var mediaApps: MediaApps
    private val batteryAlert = BatteryAlert(::warnLowBattery)
    private val timeAlert = TimeAlert(::warnTimeLeft)
    private var lastApp: String? = null
    private var playing = false

    /** The app the sound was last chosen for, so a change made by hand lasts until another app plays. */
    private var soundSetFor: String? = null
    private var startingModeDue = false
    private var settling: Job? = null
    private var turningDown: Job? = null
    private lateinit var audio: AudioManager

    /** The control connection failed for good, but the buds still play sound and the speaker guard waits for them to leave. */
    private var onlyGuarding = false
    private val outputs = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
            if (removed.any { it.isBuds(hub.savedAddress) }) onSoundLeftBuds()
        }
    }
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
        // Access may have been granted since the last start.
        mediaApps.start()
        if (intent?.getBooleanExtra(BUDS_JUST_CONNECTED, false) == true) {
            startingModeDue = true
            // Only then: our own failed attempts can look like the buds connecting, and would never run out.
            if (onlyGuarding) {
                onlyGuarding = false
                retries = 0
            }
            // Doesn't need the control connection, so it can act before the music starts.
            if (hub.rule.value.safeVolume && turningDown?.isActive != true) {
                turningDown = scope.launch {
                    awake(StartingVolume.AWAKE_MS) { hub.startingVolume.apply(hub.rule.value.safeVolumePercent) }
                }
            }
            // The phone is still setting up sound at this point and often refuses a second connection.
            // It can also report the same connection twice, and two attempts at once break each other.
            settling?.cancel()
            settling = scope.launch {
                awake(SETTLE_MS * 2) {
                    delay(SETTLE_MS)
                    // A late second report. The mode is already set, and must not be set again if the link drops later.
                    if (hub.buds.value.connection is Connection.Ready) startingModeDue = false else connect()
                }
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
        rule = TransparencyRule(
            scope,
            transparency = TRANSPARENCY_MODE,
            readMode = {
                hub.readMode().also { if (it == null) hub.log("Automation: the buds didn't say which mode they're in") }
            },
            setMode = { code ->
                hub.log("Automation: mode %02X".format(code))
                hub.setMode(code)
            },
            ignorePause = {
                // Room Listener stopped the music, and wants the room kept out.
                hub.room.state.value.listening ||
                (lastApp in hub.rule.value.ignoredApps).also { if (it) hub.log("Automation: ignored a pause from an app you excluded") }
            },
            savedMode = hub.modeToRestore,
            saveMode = { hub.modeToRestore = it },
            awake = { work -> awake(SWITCH_AWAKE_MS, work) },
        )
        calls = CallWatcher(this) { inCall ->
            if (inCall) hub.log("In a call")
            rule.onCallChanged(inCall)
        }
        mediaApps = MediaApps(this) { app ->
            lastApp = app
            hub.sawApp(app)
            matchSound()
        }
        playback = PlaybackWatcher(this) { playing ->
            hub.log(if (playing) "Media playing" else "Media stopped")
            this.playing = playing
            rule.onPlaybackChanged(playing)
            matchSound()
        }
        scope.launch {
            hub.rule.collect {
                rule.update(it)
                if (!it.anyOn) {
                    // Go back to the previous mode before letting go of the buds.
                    withTimeoutOrNull(FINISH_MS) { rule.finish() }
                    if (!hub.rule.value.anyOn) {
                        rule.forget()
                        stopSelf()
                    }
                }
            }
        }
        scope.launch {
            hub.rule.map { it.appSounds to it.otherAppsSound }.distinctUntilChanged().collect {
                soundSetFor = null
                matchSound()
            }
        }
        scope.launch {
            combine(hub.buds.map { it.battery }, hub.rule) { battery, rule -> battery to rule.lowBatteryPercent }
                .distinctUntilChanged()
                .collect { (battery, threshold) -> batteryAlert.check(battery, threshold) }
        }
        scope.launch {
            combine(hub.minutesLeft, hub.rule) { left, rule -> left to rule.warnTimeLeft }
                .distinctUntilChanged()
                .collect { (left, on) -> timeAlert.check(left, on) }
        }
        scope.launch {
            hub.buds.map { it.connection }.distinctUntilChanged().collectLatest(::onConnection)
        }
        audio = getSystemService(AudioManager::class.java)
        audio.registerAudioDeviceCallback(outputs, null)
        playback.start()
        calls.start()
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
                if (hub.quickMode.state.value.to != null) {
                    // A mode tapped on the widget or tile is on its way, and counts for more than ours.
                    startingModeDue = false
                    rule.forget()
                }
                if (startingModeDue) awake(SWITCH_AWAKE_MS, ::setStartingMode)
                rule.onConnected()
                soundSetFor = null
                matchSound()
                // In case this model doesn't announce battery changes itself.
                while (true) {
                    delay(BATTERY_POLL_MS)
                    hub.refreshBattery()
                }
            }
            is Connection.Failed -> {
                rule.onDisconnected()
                hub.startingVolume.onLinkLost()
                val wait = RETRY_DELAYS_MS.getOrNull(retries)
                if (wait != null) {
                    retries++
                    awake(wait + SETTLE_MS) {
                        delay(wait)
                        connect()
                    }
                } else {
                    // The receiver starts this again the next time the buds connect.
                    hub.gaveUpAt = SystemClock.elapsedRealtime()
                    onlyGuarding = hub.rule.value.speakerGuard &&
                        audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.isBuds(hub.savedAddress) }
                    if (!onlyGuarding) stopSelf()
                }
            }
            is Connection.Trying -> {
                rule.onDisconnected()
                awake(CONNECT_AWAKE_MS) { awaitCancellation() }
            }
            Connection.Idle -> rule.onDisconnected()
        }
    }

    private fun onSoundLeftBuds() {
        hub.startingVolume.onLinkLost()
        scope.launch {
            if (hub.rule.value.speakerGuard) awake(GUARD_AWAKE_MS) { hub.speakerGuard.silence() }
            if (onlyGuarding) stopSelf()
        }
    }

    private suspend fun setStartingMode() {
        val mode = hub.rule.value.modeOnConnect
        if (mode == null) {
            startingModeDue = false
            return
        }
        hub.log("Automation: starting in mode %02X".format(mode))
        // This replaces whatever mode was still to be restored from last time.
        rule.forget()
        val changed = hub.setMode(mode)
        // Right after connecting the buds may drop the link again. Then this is still to be done on the next one.
        if (changed || hub.buds.value.connection is Connection.Ready) startingModeDue = false
    }

    private fun matchSound() {
        val app = lastApp ?: return
        if (!playing || app == soundSetFor || hub.buds.value.connection !is Connection.Ready) return
        soundSetFor = app
        val sound = hub.rule.value.soundFor(app) ?: return
        hub.log("Automation: equaliser %02X for this app".format(sound))
        hub.session.useSound(sound)
    }

    /**
     * Keeps the processor on while [work] runs. Without this, waits stop when the phone sleeps,
     * which is just what happens after pausing with the screen off. [limitMs] caps battery use.
     */
    private suspend fun awake(limitMs: Long, work: suspend () -> Unit) {
        val lock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mybuds:automation")
        lock.acquire(limitMs)
        try {
            work()
        } finally {
            if (lock.isHeld) lock.release()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        if (started) {
            audio.unregisterAudioDeviceCallback(outputs)
            playback.stop()
            calls.stop()
            mediaApps.stop()
            // A failure stays on screen, so only an open connection is closed.
            if (isLive()) hub.disconnect()
        }
    }

    private fun hub(): BudsHub = (this as Context).hub

    private fun notification(): Notification {
        val channel = NotificationChannel(CHANNEL, "Automation", NotificationManager.IMPORTANCE_LOW)
        return builder(channel)
            .setContentTitle("Mybuds automation is on")
            .setContentText("Tap to change what it does")
            .setOngoing(true)
            .build()
    }

    private fun warnLowBattery(percent: Int) {
        hub.log("Low battery: $percent%")
        val left = hub.minutesLeft.value?.let { timeLeftText(it).replaceFirstChar(Char::uppercase) + ". " }.orEmpty()
        warn("Buds battery at $percent%", left + "Put them in the case to charge")
    }

    private fun warnTimeLeft(minutes: Int) {
        hub.log("Low battery: ${timeLeftText(minutes)}")
        warn("Your buds have ${timeLeftText(minutes)}", "Put them in the case to charge")
    }

    private fun warn(title: String, text: String) {
        val channel = NotificationChannel(BATTERY_CHANNEL, "Low battery", NotificationManager.IMPORTANCE_DEFAULT)
        val warning = builder(channel)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .build()
        // Android drops this silently if notifications are off.
        getSystemService(NotificationManager::class.java).notify(BATTERY_NOTIFICATION_ID, warning)
    }

    private fun builder(channel: NotificationChannel): Notification.Builder {
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, channel.id).setSmallIcon(R.drawable.ic_buds).setContentIntent(open)
    }

    companion object {
        private const val CHANNEL = "automation"
        private const val BATTERY_CHANNEL = "battery"
        private const val NOTIFICATION_ID = 1
        private const val BATTERY_NOTIFICATION_ID = 2
        /** The longest pause delay plus time for the buds to answer. */
        private const val SWITCH_AWAKE_MS = 20_000L
        private const val CONNECT_AWAKE_MS = 60_000L
        private const val GUARD_AWAKE_MS = 10_000L
        private const val FINISH_MS = 8_000L
        private const val BATTERY_POLL_MS = 5 * 60_000L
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
