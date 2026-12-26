package com.mybuds

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.util.Log
import android.os.SystemClock
import com.mybuds.automation.BatteryClock
import com.mybuds.automation.TimeLeft
import com.mybuds.automation.RuleSettings
import com.mybuds.automation.SpeakerGuard
import com.mybuds.automation.StartingVolume
import com.mybuds.link.BudsLink
import com.mybuds.link.BudsUuids
import com.mybuds.link.GattLink
import com.mybuds.link.RfcommLink
import com.mybuds.protocol.Battery
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt
import com.mybuds.quick.ModeSwitch
import com.mybuds.room.Room
import com.mybuds.trip.Trips
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.time.LocalTime
import java.time.format.DateTimeFormatter

enum class Heard(val label: String) {
    ANC("ANC"), TRANSPARENCY("Transparency"), OFF("Off"), NO_CHANGE("No change")
}

data class MediaApp(val packageName: String, val name: String)

data class PairedDevice(val address: String, val name: String)

data class ScreenState(
    val bluetoothOn: Boolean = true,
    val devices: List<PairedDevice> = emptyList(),
    val selected: PairedDevice? = null,
    val buds: BudsState = BudsState(),
    val lastSent: Int? = null,
    val heard: Map<Int, Heard> = emptyMap(),
    val log: List<String> = emptyList(),
    val rule: RuleSettings = RuleSettings(),
    /** Apps seen playing media. Filled only if the user allows it. */
    val apps: List<MediaApp> = emptyList(),
    /** Null while it is still being learned, or the buds are away. */
    /** Known only once these buds have been timed. */
    val minutesLeft: Int? = null,
    val timeLeft: TimeLeft? = null,
) {
    val battery: Battery? get() = buds.battery
}

/** Shared by the screens and the background service, so both see one connection. Main thread only. */
@SuppressLint("MissingPermission") // Callers check for permission first.
class BudsHub(private val app: Context) {
    private val scope = MainScope()
    private val prefs = app.getSharedPreferences("mybuds", Context.MODE_PRIVATE)
    private val local = MutableStateFlow(ScreenState(apps = loadApps()))
    private val _rule = MutableStateFlow(loadRule())
    val session = BudsSession(scope, ::log)
    val trips = Trips(prefs)
    val room = Room(prefs)
    val quickMode = ModeSwitch(app, this, scope)
    val startingVolume = StartingVolume(app.getSystemService(AudioManager::class.java), ::log)
    val speakerGuard = SpeakerGuard(app.getSystemService(AudioManager::class.java), ::log)
    private val clock = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")
    private var paired: List<BluetoothDevice> = emptyList()

    // Updated at once. [state] joins these for the screens and can lag by a moment.
    val buds: StateFlow<BudsState> = session.state
    val rule: StateFlow<RuleSettings> = _rule

    private val _minutesLeft = MutableStateFlow<Int?>(null)
    val minutesLeft: StateFlow<Int?> = _minutesLeft
    private val timeLeft = MutableStateFlow<TimeLeft?>(null)

    val state: StateFlow<ScreenState> =
        combine(local, buds, rule, minutesLeft, timeLeft) { screen, buds, rule, left, shown ->
            screen.copy(buds = buds, rule = rule, minutesLeft = left, timeLeft = shown)
        }
        .stateIn(scope, SharingStarted.Eagerly, ScreenState(rule = rule.value))

    /** Whether the phone is using Bluetooth headphones right now. */
    val headphonesInUse: Boolean
        get() = app.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET }

    /** [headphonesInUse] now, and each time it changes. */
    val headphones: Flow<Boolean> = callbackFlow {
        val audio = app.getSystemService(AudioManager::class.java)
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<AudioDeviceInfo>) { trySend(headphonesInUse) }
            override fun onAudioDevicesRemoved(removed: Array<AudioDeviceInfo>) { trySend(headphonesInUse) }
        }
        trySend(headphonesInUse)
        audio.registerAudioDeviceCallback(callback, null)
        awaitClose { audio.unregisterAudioDeviceCallback(callback) }
    }.distinctUntilChanged()

    /** Replaced in tests, which have no Bluetooth. */
    internal var linksFor: (BluetoothDevice) -> List<() -> BudsLink> = ::bluetoothLinks

    /** When the automation last stopped trying, in time since boot. */
    var gaveUpAt: Long? = null

    private val batteryClock = BatteryClock(prefs.getFloat(KEY_DRAIN, 0f).toDouble().takeIf { it > 0 }) {
        log("Battery: 10% lasts about ${(it * 10 / MINUTE_MS).roundToInt()} min")
        prefs.edit { putFloat(KEY_DRAIN, it.toFloat()) }
    }

    init {
        scope.launch {
            buds.map { BatteryClock.lowest(it.battery) to it.reportedMode }.distinctUntilChanged().collectLatest { (reading, mode) ->
                batteryClock.onReading(reading, SystemClock.elapsedRealtime())
                while (true) {
                    _minutesLeft.value = batteryClock.minutesLeft(SystemClock.elapsedRealtime())
                    timeLeft.value = batteryClock.timeLeft(SystemClock.elapsedRealtime(), mode)
                    // Nothing to count down until the next reading.
                    if (timeLeft.value == null) break
                    delay(MINUTE_MS)
                }
            }
        }
    }

    val hasDevice: Boolean get() = local.value.selected != null

    val savedAddress: String? get() = prefs.getString(KEY_DEVICE, null)

    fun refreshDevices() {
        val adapter = app.getSystemService(BluetoothManager::class.java)?.adapter
        val on = adapter?.isEnabled == true
        paired = if (on) adapter.bondedDevices.toList() else emptyList()
        val devices = paired.map { PairedDevice(it.address, it.alias ?: it.name ?: "Unnamed device") }
            .sortedWith(compareByDescending<PairedDevice> { it.looksLikeBuds() }.thenBy { it.name })
        local.update { old ->
            val kept = devices.find { it.address == (old.selected?.address ?: savedAddress) }
            old.copy(
                bluetoothOn = on,
                devices = devices,
                selected = kept ?: devices.singleOrNull { it.looksLikeBuds() },
            )
        }
        // Not cleared when Bluetooth is off, or the choice would be lost.
        local.value.selected?.let { prefs.edit { putString(KEY_DEVICE, it.address) } }
    }

    fun select(device: PairedDevice?) {
        session.disconnect()
        prefs.edit { putString(KEY_DEVICE, device?.address) }
        local.update { it.copy(selected = device, lastSent = null, heard = emptyMap()) }
    }

    fun connect() {
        val device = paired.find { it.address == local.value.selected?.address } ?: return
        log("Mybuds ${BuildConfig.VERSION_NAME}, ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}")
        log("Buds model: ${device.name}")
        session.connect(linksFor(device))
    }

    private fun bluetoothLinks(device: BluetoothDevice): List<() -> BudsLink> {
        val offered = device.uuids.orEmpty().map { it.uuid }
        log("Services offered: ${offered.joinToString().ifEmpty { "none listed" }}")

        // The phone's own earbuds service often holds this channel. Being refused also closes its
        // connection for a while, so trying again soon after gets through.
        if (BudsUuids.CONTROL in offered) {
            return CONTROL_WAITS_MS.map { wait ->
                { RfcommLink(device, BudsUuids.CONTROL, "Classic, control channel", scope, wait) as BudsLink }
            }
        }

        // Services the buds list come first; the rest are still worth a try.
        val serial = listOf(
            BudsUuids.CONTROL to "Classic, control channel",
            BudsUuids.SERIAL to "Classic, serial port",
            BudsUuids.VENDOR_SERIAL to "Classic, vendor port",
        ).sortedByDescending { it.first in offered }
        return serial.map { (uuid, label) ->
            { RfcommLink(device, uuid, label, scope) as BudsLink }
        } + { GattLink(app, device, ::log) }
    }

    fun disconnect() = session.disconnect()

    fun sendMode(code: Int) {
        local.update { it.copy(lastSent = code) }
        session.setMode(code)
    }

    fun recordHeard(code: Int, heard: Heard) {
        local.update { it.copy(heard = it.heard + (code to heard)) }
        log("HEARD code %02X = %s".format(code, heard.label))
    }

    /** Changes the mode without marking it as a test, unlike [sendMode]. */
    suspend fun setMode(code: Int): Boolean = session.setModeAndWait(code)

    /** The mode to go back to, kept because the buds may be put away while in transparency. */
    var modeToRestore: Int?
        get() = getOptional(KEY_RESTORE)
        set(value) = prefs.edit { putInt(KEY_RESTORE, value ?: NONE) }

    private fun getOptional(key: String) = prefs.getInt(key, NONE).takeIf { it != NONE }

    suspend fun readMode(): Int? = session.readMode()

    fun refreshBattery() = session.refreshBattery()

    fun checkFeatures() = session.checkFeatures()

    /** Remembers an app that has played media, so it can be offered in the app list. */
    fun sawApp(packageName: String) {
        if (local.value.apps.any { it.packageName == packageName }) return
        val known = prefs.getStringSet(KEY_APPS, emptySet()).orEmpty() + packageName
        prefs.edit { putStringSet(KEY_APPS, known) }
        local.update { it.copy(apps = loadApps()) }
    }

    private fun loadApps(): List<MediaApp> = prefs.getStringSet(KEY_APPS, emptySet()).orEmpty().mapNotNull {
        try {
            val info = app.packageManager.getApplicationInfo(it, 0)
            MediaApp(it, app.packageManager.getApplicationLabel(info).toString())
        } catch (_: PackageManager.NameNotFoundException) {
            null // Uninstalled since.
        }
    }.sortedBy { it.name.lowercase() }

    fun updateRule(rule: RuleSettings) {
        prefs.edit {
            putBoolean(KEY_PAUSE, rule.switchOnPause)
            putBoolean(KEY_RESUME, rule.restoreOnResume)
            putLong(KEY_DELAY, rule.pauseDelayMs)
            putStringSet(KEY_IGNORED, rule.ignoredApps)
            putBoolean(KEY_CALLS, rule.duringCalls)
            putInt(KEY_LOW_BATTERY, rule.lowBatteryPercent)
            putInt(KEY_CONNECT_MODE, rule.modeOnConnect ?: NONE)
            putStringSet(KEY_APP_SOUNDS, rule.appSounds.mapTo(HashSet()) { "${it.key}=${it.value}" })
            putInt(KEY_OTHER_SOUND, rule.otherAppsSound ?: NONE)
            putBoolean(KEY_SAFE_VOLUME, rule.safeVolume)
            putInt(KEY_SAFE_PERCENT, rule.safeVolumePercent)
            putBoolean(KEY_SPEAKER_GUARD, rule.speakerGuard)
            putBoolean(KEY_WARN_TIME, rule.warnTimeLeft)
        }
        _rule.value = rule
    }

    private fun loadRule(): RuleSettings {
        val defaults = RuleSettings()
        return RuleSettings(
            prefs.getBoolean(KEY_PAUSE, defaults.switchOnPause),
            prefs.getBoolean(KEY_RESUME, defaults.restoreOnResume),
            prefs.getLong(KEY_DELAY, defaults.pauseDelayMs),
            prefs.getStringSet(KEY_IGNORED, defaults.ignoredApps).orEmpty().toSet(),
            prefs.getBoolean(KEY_CALLS, defaults.duringCalls),
            prefs.getInt(KEY_LOW_BATTERY, defaults.lowBatteryPercent),
            getOptional(KEY_CONNECT_MODE),
            prefs.getStringSet(KEY_APP_SOUNDS, emptySet()).orEmpty()
                .associate { it.substringBefore('=') to it.substringAfter('=').toInt() },
            getOptional(KEY_OTHER_SOUND),
            prefs.getBoolean(KEY_SAFE_VOLUME, defaults.safeVolume),
            prefs.getInt(KEY_SAFE_PERCENT, defaults.safeVolumePercent),
            prefs.getBoolean(KEY_SPEAKER_GUARD, defaults.speakerGuard),
            prefs.getBoolean(KEY_WARN_TIME, defaults.warnTimeLeft),
        )
    }

    private fun SharedPreferences.edit(change: SharedPreferences.Editor.() -> Unit) = edit().apply(change).apply()

    fun log(line: String) {
        val stamped = "${LocalTime.now().format(clock)}  $line"
        local.update { it.copy(log = (it.log + stamped).takeLast(MAX_LOG)) }
        if (BuildConfig.DEBUG) Log.d("Mybuds", line)
    }

    private fun PairedDevice.looksLikeBuds() = name.contains("buds", ignoreCase = true)

    private companion object {
        const val MAX_LOG = 1_000
        const val NONE = -1
        val CONTROL_WAITS_MS = listOf(0L, 500L, 1_500L, 3_000L)
        const val KEY_DEVICE = "device"
        const val KEY_PAUSE = "switch_on_pause"
        const val KEY_RESUME = "restore_on_resume"
        const val KEY_DELAY = "pause_delay_ms"
        const val KEY_IGNORED = "ignored_apps"
        const val KEY_CALLS = "during_calls"
        const val KEY_LOW_BATTERY = "low_battery_percent"
        const val KEY_CONNECT_MODE = "mode_on_connect"
        const val KEY_APP_SOUNDS = "app_sounds"
        const val KEY_OTHER_SOUND = "other_apps_sound"
        const val KEY_SAFE_VOLUME = "safe_volume"
        const val KEY_SAFE_PERCENT = "safe_volume_percent"
        const val KEY_SPEAKER_GUARD = "speaker_guard"
        const val KEY_WARN_TIME = "warn_time_left"
        const val KEY_DRAIN = "ms_per_percent"
        const val MINUTE_MS = 60_000L
        const val KEY_RESTORE = "mode_to_restore"
        const val KEY_APPS = "media_apps"
    }
}
