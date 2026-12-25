package com.mybuds.trip

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import com.mybuds.MainActivity
import com.mybuds.R
import com.mybuds.hub
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Follows one trip and wakes the user near its stop.
 * It is started from the open app, so location is only needed while a trip runs.
 */
@SuppressLint("MissingPermission") // Without it, startForeground fails first.
class TripService : Service() {
    private val scope = MainScope()
    private val trips get() = hub.trips
    private val locations by lazy { getSystemService(LocationManager::class.java) }
    private val listener = LocationListener(::onPosition)
    private var alert: StopAlert? = null
    private var lock: PowerManager.WakeLock? = null
    private var plan: TripPlan? = null
    private var next: TripPlan.Next? = null
    private var asked: TripPlan.Next? = null
    private var startedAt = 0L
    private var waiting: Job? = null
    private var ringing: Job? = null
    private var warning: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            END, AWAKE -> {
                end()
                return START_NOT_STICKY
            }
        }
        // Without an intent, the phone closed this and has started it again.
        val stop = trips.stops.value.find { it.id == trips.activeId }
        if (stop == null) {
            end()
            return START_NOT_STICKY
        }
        if (trips.trip.value?.stop == stop && plan != null) return START_STICKY
        try {
            startForeground(ONGOING_ID, ongoing(Trip(stop)), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } catch (e: RuntimeException) {
            hub.log("Trip could not go on: ${e.javaClass.simpleName}")
            // Android only allows location again once the app is open, and opening it picks the trip up.
            notify(ALERT_ID, urgent("Your trip has stopped", "Tap to go on, or you won't be told about your stop.").build())
            stopSelf()
            return START_NOT_STICKY
        }
        begin(stop)
        return START_STICKY
    }

    private fun begin(stop: Stop) {
        ringing?.cancel()
        manager().cancel(ALERT_ID)
        startedAt = SystemClock.elapsedRealtime()
        if (alert == null) alert = StopAlert(this)
        if (lock == null) {
            lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mybuds:trip")
                .apply { acquire(LONGEST_TRIP_MS) }
        }
        trips.show(Trip(stop))
        hub.log("Trip: started")
        asked = null
        plan = TripPlan(stop.alertMetres).also { ask(it.first) }
    }

    /** Asks for positions as often as [wanted] needs, and notices if they stop coming. */
    private fun ask(wanted: TripPlan.Next) {
        next = wanted
        val now = asked
        // Asking again makes the phone start over, so small changes are skipped.
        if (now == null || now.precise != wanted.precise || wanted.checkInMs < now.checkInMs * 0.8 || wanted.checkInMs > now.checkInMs * 1.5) {
            asked = wanted
            val quality = if (wanted.precise) LocationRequest.QUALITY_HIGH_ACCURACY else LocationRequest.QUALITY_BALANCED_POWER_ACCURACY
            val request = LocationRequest.Builder(wanted.checkInMs).setQuality(quality)
                .setMinUpdateIntervalMillis(wanted.checkInMs / 2).build()
            locations.requestLocationUpdates(locations.bestProvider(), request, mainExecutor, listener)
            hub.log("Trip: looking every ${wanted.checkInMs / 1000} s" + if (wanted.precise) ", precisely" else "")
        }
        waiting?.cancel()
        waiting = scope.launch {
            delay(wanted.lostAfterMs)
            onLost()
        }
    }

    private fun onPosition(location: Location) {
        val trip = trips.trip.value ?: return
        if (trip.arrived) return
        val now = SystemClock.elapsedRealtime()
        // The phone may first repeat an old position.
        if (now - location.elapsedRealtimeNanos / 1_000_000 > TOO_OLD_MS) return
        val metres = Spot(location.latitude, location.longitude).metresTo(trip.stop.spot)
        val step = plan!!.onPosition(metres, location.accuracy.toDouble())
        val going = trip.copy(metresLeft = metres, lost = false)
        if (step.arrived) {
            if (trip.metresLeft == null && now - startedAt < STARTED_INSIDE_MS) return alreadyThere(going)
            return ring(going.copy(arrived = true))
        }
        if (trip.lost) manager().cancel(ALERT_ID)
        trips.show(going)
        manager().notify(ONGOING_ID, ongoing(going))
        ask(step)
    }

    private fun onLost() {
        val trip = trips.trip.value ?: return
        hub.log("Trip: no position")
        // The next one may be near the stop, so look as closely as possible.
        next = plan!!.first
        asked = null
        if (!trip.lost) {
            trips.show(trip.copy(lost = true))
            val why = if (locations.isLocationEnabled) "It carries on when there's a signal." else "Location is turned off on your phone."
            notify(ALERT_ID, urgent("Can't tell where you are", "Please watch for your stop yourself. $why").build())
            warning = scope.launch {
                alert?.say("I can't tell where you are. Please watch for your stop.")
                alert?.finish()
            }
        }
        ask(plan!!.first)
    }

    private fun alreadyThere(trip: Trip) {
        hub.log("Trip: started inside the distance")
        notify(
            ALERT_ID,
            urgent("You're already close", "${trip.stop.name} is ${distanceText(trip.metresLeft!!)} away, so there's no trip to follow.").build(),
        )
        end(keepNote = true)
    }

    private fun ring(trip: Trip) {
        hub.log("Trip: close to the stop")
        trips.show(trip)
        // Done, whatever happens next, so the phone never rings twice for one trip.
        trips.activeId = null
        locations.removeUpdates(listener)
        waiting?.cancel()
        warning?.cancel()
        val awake = action(AWAKE)
        val note = urgent("Your stop is close", "${trip.stop.name} is ${distanceText(trip.metresLeft!!)} away.")
            .setCategory(Notification.CATEGORY_ALARM).setOngoing(true)
            .addAction(Notification.Action.Builder(null, "I'm awake", awake).build()).setDeleteIntent(awake)
        notify(ALERT_ID, note.build())
        val alert = alert!!
        ringing = scope.launch {
            alert.pauseMedia()
            launch { alert.openUpBuds() }
            repeat(ROUNDS) {
                alert.say("Your stop is close. ${trip.stop.name}, ${spokenDistance(trip.metresLeft)} away.")
                delay(BETWEEN_ROUNDS_MS)
            }
            // Nobody answered. The notification stays.
            notify(ALERT_ID, note.setOngoing(false).build())
            end(keepNote = true)
        }
    }

    private fun end(keepNote: Boolean = false) {
        trips.activeId = null
        trips.show(null)
        if (!keepNote) manager().cancel(ALERT_ID)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        locations.removeUpdates(listener)
        alert?.close()
        lock?.let { if (it.isHeld) it.release() }
        trips.show(null)
    }

    private fun manager() = getSystemService(NotificationManager::class.java)

    private fun notify(id: Int, note: Notification) = manager().notify(id, note)

    private fun ongoing(trip: Trip): Notification {
        val left = trip.metresLeft
        val text = when {
            trip.lost -> "Can't tell where you are"
            left == null -> "Finding where you are"
            else -> "${distanceText(left)} left. You'll be told ${distanceText(trip.stop.alertMetres.toDouble())} before."
        }
        return builder(NotificationChannel(ONGOING_CHANNEL, "Trip", NotificationManager.IMPORTANCE_LOW))
            .setContentTitle("On the way to ${trip.stop.name}").setContentText(text).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, "End trip", action(END)).build())
            .build()
    }

    private fun urgent(title: String, text: String): Notification.Builder =
        builder(NotificationChannel(ALERT_CHANNEL, "Your stop", NotificationManager.IMPORTANCE_HIGH))
            .setContentTitle(title).setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(true)

    private fun builder(channel: NotificationChannel): Notification.Builder {
        manager().createNotificationChannel(channel)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, channel.id).setSmallIcon(R.drawable.ic_place).setContentIntent(open)
    }

    private fun action(name: String): PendingIntent =
        PendingIntent.getService(this, 0, Intent(this, TripService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE)

    companion object {
        const val END = "com.mybuds.END_TRIP"
        const val AWAKE = "com.mybuds.AWAKE"
        private const val ONGOING_CHANNEL = "trip"
        private const val ALERT_CHANNEL = "stop"
        private const val ONGOING_ID = 3
        private const val ALERT_ID = 4
        private const val LONGEST_TRIP_MS = 12 * 60 * 60_000L
        private const val TOO_OLD_MS = 60_000L
        private const val STARTED_INSIDE_MS = 60_000L
        private const val ROUNDS = 20
        private const val BETWEEN_ROUNDS_MS = 8_000L

        /** Call only while the app is open. */
        fun start(context: Context, stop: Stop) {
            context.hub.trips.activeId = stop.id
            context.startForegroundService(Intent(context, TripService::class.java))
        }

        /** Picks up a trip that the phone closed. */
        fun resume(context: Context) {
            val trips = context.hub.trips
            val stop = trips.stops.value.find { it.id == trips.activeId } ?: return
            if (trips.trip.value == null && Places(context).mayLocate()) start(context, stop)
        }

        fun end(context: Context) {
            context.startService(Intent(context, TripService::class.java).setAction(END))
        }
    }
}

internal fun spokenDistance(metres: Double) = distanceText(metres).replace("km", "kilometres").replace(Regex(" m$"), " metres")
