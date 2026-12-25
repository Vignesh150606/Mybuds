package com.mybuds.room

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.IBinder
import android.os.PowerManager
import com.mybuds.Connection
import com.mybuds.MainActivity
import com.mybuds.R
import com.mybuds.automation.CallWatcher
import com.mybuds.hub
import com.mybuds.protocol.ANC_MODE
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Plays what the phone's microphone hears into the buds, also with the screen off.
 * Android only allows the microphone if this is started while the app, or [TapActivity], is on screen.
 */
class RoomListenerService : Service() {
    private val scope = MainScope()
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private var player: RoomPlayer? = null
    private var focus: AudioFocusRequest? = null
    private var lock: PowerManager.WakeLock? = null
    private var calls: CallWatcher? = null
    private var modeBefore: Int? = null
    private var problem: String? = null

    /** Android's warning that sound is about to move to the speaker. */
    private val leaving = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = end("Your buds disconnected.")
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            end()
            return START_NOT_STICKY
        }
        try {
            startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (e: RuntimeException) {
            hub.log("Room Listener could not start: ${e.javaClass.simpleName}")
            end("Your phone didn't allow the microphone. Open Mybuds and start it there.")
            return START_NOT_STICKY
        }
        if (player == null) begin()
        // Not started again by the phone, as it may not use the microphone then.
        return START_NOT_STICKY
    }

    private fun begin() {
        if (CallWatcher.isCall(audio.mode)) return end("End your call first.")
        if (!hub.headphonesInUse) return end("Connect your buds first.")
        val settings = hub.room.settings.value
        // Before the music stops, so the pause automation knows why it did.
        hub.room.show(RoomState(listening = true))
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(RoomPlayer.SOUND).setOnAudioFocusChangeListener(::onFocus).build()
        focus = request
        if (audio.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return end("Another app is using the sound.")
        registerReceiver(leaving, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), RECEIVER_NOT_EXPORTED)
        calls = CallWatcher(this) { inCall -> if (inCall) end() }.also { it.start() }
        val lasts = settings.stopAfterMinutes * 60_000L
        lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mybuds:room").apply { acquire(lasts) }
        hub.log("Room Listener on for up to ${settings.stopAfterMinutes} min")
        signal(ToneGenerator.TONE_PROP_ACK)
        player = RoomPlayer(
            audio, settings.boost,
            onResting = { resting -> scope.launch { if (player != null) hub.room.show(RoomState(listening = true, resting = resting)) } },
            onFailed = { why -> scope.launch { end(why) } },
        ).also { it.start() }
        if (settings.useAnc) scope.launch { blockRoom() }
        scope.launch {
            delay(lasts)
            end()
        }
    }

    private fun onFocus(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> end("Another app started playing.")
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> player?.muted = true
            AudioManager.AUDIOFOCUS_GAIN -> player?.muted = false
        }
    }

    private suspend fun blockRoom() {
        val mode = hub.buds.value.takeIf { it.connection is Connection.Ready }?.reportedMode ?: return
        if (mode == ANC_MODE) return
        modeBefore = mode
        hub.setMode(ANC_MODE)
    }

    private fun end(why: String? = null) {
        problem = why
        stopSelf()
        hub.room.show(RoomState(problem = why))
    }

    override fun onDestroy() {
        scope.cancel()
        val wasOn = player != null
        player?.stop()
        player = null
        if (wasOn) {
            unregisterReceiver(leaving)
            hub.log("Room Listener off" + problem?.let { ". $it" }.orEmpty())
            if (hub.headphonesInUse) signal(ToneGenerator.TONE_PROP_NACK)
            // Unless the mode was changed by hand meanwhile.
            modeBefore?.let { old -> if (hub.buds.value.reportedMode == ANC_MODE) hub.session.setMode(old) }
        }
        calls?.stop()
        focus?.let(audio::abandonAudioFocusRequest)
        lock?.let { if (it.isHeld) it.release() }
        hub.room.show(RoomState(problem = problem))
    }

    /** A short sound in the buds, so a tap by accident is noticed. */
    private fun signal(tone: Int) {
        val sound = try {
            ToneGenerator(AudioManager.STREAM_MUSIC, 40)
        } catch (_: RuntimeException) {
            return
        }
        sound.startTone(tone, SIGNAL_MS)
        android.os.Handler(mainLooper).postDelayed(sound::release, SIGNAL_MS * 3L)
    }

    private fun notification(): Notification {
        val channel = NotificationChannel(CHANNEL, "Room Listener", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 0, Intent(this, RoomListenerService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_room).setContentIntent(open)
            .setContentTitle("Room Listener is on").setContentText("You hear what your phone hears. Nothing is recorded.")
            .setOngoing(true).setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build()).build()
    }

    companion object {
        const val STOP = "com.mybuds.STOP_ROOM"
        private const val CHANNEL = "room"
        private const val NOTIFICATION_ID = 5
        private const val SIGNAL_MS = 200

        fun mayListen(context: Context) = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

        /** Call only from something on screen, with [mayListen]. */
        fun start(context: Context) {
            // Being on screen allows this, and unlike a promised foreground start it may be refused without a crash.
            context.startService(Intent(context, RoomListenerService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, RoomListenerService::class.java))
        }
    }
}
