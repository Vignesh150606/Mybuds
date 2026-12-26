package com.mybuds

import android.Manifest
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mybuds.automation.AutomationService
import com.mybuds.automation.MediaApps
import com.mybuds.ui.AppFrame
import com.mybuds.ui.AppSoundsScreen
import com.mybuds.ui.AppsScreen
import com.mybuds.ui.AutomationActions
import com.mybuds.ui.AutomationsScreen
import com.mybuds.ui.BudsActions
import com.mybuds.ui.DualConnectionScreen
import com.mybuds.ui.FindScreen
import com.mybuds.ui.HomeActions
import com.mybuds.ui.HomeScreen
import com.mybuds.ui.MybudsTheme
import com.mybuds.ui.PermissionScreen
import com.mybuds.ui.RoomActions
import com.mybuds.ui.RoomScreen
import com.mybuds.ui.Side
import com.mybuds.ui.SoundScreen
import com.mybuds.ui.StopActions
import com.mybuds.ui.StopsScreen
import com.mybuds.quick.AddToPhone
import com.mybuds.quick.BudsWidget
import com.mybuds.room.RoomListenerService
import com.mybuds.room.TapActivity
import com.mybuds.trip.Places
import com.mybuds.trip.Stop
import com.mybuds.trip.StopAlert
import com.mybuds.trip.TripService
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.mybuds.ui.Tab
import com.mybuds.ui.TestScreen
import com.mybuds.ui.TestScreenActions
import com.mybuds.ui.TouchScreen
import com.mybuds.ui.saveFinish
import com.mybuds.ui.savedFinish

class MainActivity : ComponentActivity() {
    private val model get() = hub
    private val places by lazy { Places(this) }

    /** Text another app has shared here, until the stops page takes it. */
    private var shared by mutableStateOf<String?>(null)

    /** Room Listener was asked for from outside the app. */
    private var toRoom by mutableStateOf(false)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        toRoom = intent.hasExtra(EXTRA_ROOM)
        shared = sharedText(intent)
    }

    private fun sharedText(intent: Intent) = intent.takeIf { it.action == Intent.ACTION_SEND }?.getStringExtra(Intent.EXTRA_TEXT)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            shared = sharedText(intent)
            toRoom = intent.hasExtra(EXTRA_ROOM)
        }
        setContent {
            var finish by remember { mutableStateOf(savedFinish()) }
            MybudsTheme(finish = finish) {
                var allowed by remember { mutableStateOf(hasPermissions()) }
                var refused by rememberSaveable { mutableStateOf(false) }
                var unrestricted by remember { mutableStateOf(isUnrestricted()) }
                var page by rememberSaveable { mutableStateOf(Page.BUDS) }
                var side by rememberSaveable { mutableStateOf(Side.LEFT) }
                var mediaAccess by remember { mutableStateOf(MediaApps.hasAccess(this@MainActivity)) }
                var notificationsOn by remember { mutableStateOf(notificationsOn()) }
                // The mode switching works either way, but low battery warnings need this.
                val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                    notificationsOn = notificationsOn()
                }
                var locationOn by remember { mutableStateOf(places.locationOn()) }
                var trying by remember { mutableStateOf(false) }
                var needsPrecise by remember { mutableStateOf(false) }
                var micRefused by remember { mutableStateOf(false) }
                var afterLocation by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
                val scope = rememberCoroutineScope()
                val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
                    val may = places.mayLocate()
                    needsPrecise = !may
                    afterLocation?.invoke(may)
                    afterLocation = null
                }
                /** Runs [then] with whether the precise position may be used, asking first if needed. */
                fun withLocation(then: (Boolean) -> Unit) {
                    if (places.mayLocate()) return then(true)
                    afterLocation = then
                    askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                }
                val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
                    allowed = hasPermissions()
                    refused = !allowed
                    if (allowed) model.refreshDevices()
                }
                // Covers returning from Android settings with something changed.
                LifecycleResumeEffect(Unit) {
                    allowed = hasPermissions()
                    if (allowed) {
                        model.refreshDevices()
                        // Covers buds that were already connected before the rule could see them.
                        if (model.rule.value.anyOn && model.hasDevice && model.headphonesInUse) {
                            AutomationService.start(this@MainActivity)
                        }
                    }
                    unrestricted = isUnrestricted()
                    mediaAccess = MediaApps.hasAccess(this@MainActivity)
                    notificationsOn = notificationsOn()
                    locationOn = places.locationOn()
                    if (places.mayLocate()) needsPrecise = false
                    if (RoomListenerService.mayListen(this@MainActivity)) micRefused = false
                    TripService.resume(this@MainActivity)
                    onPauseOrDispose { }
                }

                val state by model.state.collectAsStateWithLifecycle()
                val stops by model.trips.stops.collectAsStateWithLifecycle()
                val trip by model.trips.trip.collectAsStateWithLifecycle()
                val roomSettings by model.room.settings.collectAsStateWithLifecycle()
                val roomState by model.room.state.collectAsStateWithLifecycle()
                var afterMic by remember { mutableStateOf<(() -> Unit)?>(null) }
                val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { may ->
                    micRefused = !may
                    if (may) afterMic?.invoke()
                    afterMic = null
                }
                /** Runs [then] once the microphone may be used. */
                fun withMic(then: () -> Unit) {
                    if (RoomListenerService.mayListen(this@MainActivity)) return then()
                    afterMic = then
                    askMic.launch(Manifest.permission.RECORD_AUDIO)
                }
                // The taps can't ask for the microphone themselves, so that is settled when they are set up.
                fun setRoomTap(on: Boolean) {
                    fun set() {
                        if (model.room.setTapShortcut(on, model.session)) TapActivity.setEnabled(this@MainActivity, on)
                    }
                    if (on) withMic(::set) else set()
                }
                LaunchedEffect(toRoom) {
                    if (toRoom) page = Page.ROOM
                    toRoom = false
                }
                LaunchedEffect(shared) { if (shared != null) page = Page.STOPS }
                val buds = model.session
                LaunchedEffect(page) { buds.forgetFailure() }
                val budsActions = remember {
                    BudsActions(
                        setSwitch = buds::setSwitch,
                        setPreset = buds::setPreset,
                        useCustomEq = buds::useCustomEq,
                        addCustomEq = buds::addCustomEq,
                        deleteCustomEq = buds::deleteCustomEq,
                        setBass = buds::setBass,
                        setTouch = buds::setTouch,
                        setHoldModes = buds::setHoldModes,
                        startFinding = buds::startFinding,
                        stopFinding = buds::stopFinding,
                    )
                }

                @Composable
                fun Show(at: Page) {
                    val back = { page = at.from }
                    when (at) {
                        Page.BUDS -> HomeScreen(
                            state,
                            HomeActions(
                                select = model::select,
                                retry = {
                                    if (state.rule.anyOn) AutomationService.start(this@MainActivity) else model.connect()
                                },
                                setMode = buds::setMode,
                                setFinish = {
                                    finish = it
                                    saveFinish(it)
                                    BudsWidget.show(this@MainActivity)
                                },
                                openAutomations = { page = Page.AUTOMATIONS },
                                openTouch = {
                                    side = it
                                    page = Page.TOUCH
                                },
                                openDual = { page = Page.DUAL },
                                openFind = { page = Page.FIND },
                                openDiagnostics = { page = Page.DIAGNOSTICS },
                                openBluetoothSettings = { open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) },
                            ),
                        )
                        Page.AUTOMATIONS -> AutomationsScreen(
                            state.rule,
                            state.minutesLeft,
                            unrestricted,
                            notificationsOn,
                            AutomationActions(
                                updateRule = { rule ->
                                    val turnedOn = rule.anyOn && !state.rule.anyOn
                                    val warningsOn = rule.sendsWarnings && !state.rule.sendsWarnings
                                    model.updateRule(rule)
                                    if ((turnedOn || warningsOn) && !notificationsOn) {
                                        askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                    if (turnedOn) {
                                        AutomationService.start(this@MainActivity)
                                    }
                                },
                                openApps = { page = Page.APPS },
                                openAppSounds = { page = Page.APP_SOUNDS },
                                openStops = { page = Page.STOPS },
                                openRoom = { page = Page.ROOM },
                                addWidget = { AddToPhone.widget(this@MainActivity) },
                                addNoiseTile = { AddToPhone.noiseTile(this@MainActivity) },
                                addRoomTile = { AddToPhone.roomTile(this@MainActivity) },
                                openAppSettings = ::openAppSettings,
                                openNotificationSettings = {
                                    open(
                                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
                                    )
                                },
                            ),
                            onTheWayTo = trip?.stop?.name,
                            listening = roomState.listening,
                        )
                        Page.SOUND -> SoundScreen(state.buds, budsActions, buds::readSound)
                        Page.TOUCH -> TouchScreen(state.buds, side, { side = it }, budsActions, buds::readTouch, room = roomSettings, setRoomTap = ::setRoomTap)
                        Page.APPS -> AppsScreen(
                            state,
                            mediaAccess,
                            updateRule = model::updateRule,
                            openAccess = ::openMediaAccess,
                            openAppSettings = ::openAppSettings,
                            back = back,
                        )
                        Page.APP_SOUNDS -> AppSoundsScreen(
                            state,
                            mediaAccess,
                            updateRule = { rule ->
                                val turnedOn = rule.anyOn && !state.rule.anyOn
                                model.updateRule(rule)
                                if (turnedOn) AutomationService.start(this@MainActivity)
                            },
                            openAccess = ::openMediaAccess,
                            openAppSettings = ::openAppSettings,
                            readSound = buds::readSound,
                            back = back,
                        )
                        Page.STOPS -> StopsScreen(
                            stops, trip, unrestricted, locationOn, trying, shared,
                            StopActions(
                                back = back,
                                start = { stop ->
                                    withLocation { may ->
                                        if (may) TripService.start(this@MainActivity, stop)
                                        if (may && !notificationsOn) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                },
                                end = { TripService.end(this@MainActivity) },
                                save = {
                                    model.trips.save(it)
                                    // A new distance counts at once.
                                    if (trip?.stop?.id == it.id) TripService.start(this@MainActivity, it)
                                },
                                delete = {
                                    if (trip?.stop?.id == it.id) TripService.end(this@MainActivity)
                                    model.trips.delete(it)
                                },
                                here = { onResult ->
                                    withLocation { may -> if (may) scope.launch { onResult(places.here()) } else onResult(null) }
                                },
                                find = places::find,
                                showOnMap = ::showOnMap,
                                tryAlert = {
                                    trying = true
                                    scope.launch {
                                        val alert = StopAlert(this@MainActivity)
                                        try {
                                            alert.pauseMedia()
                                            val opening = launch { alert.openUpBuds() }
                                            alert.say("Your stop is close. This is a test.")
                                            alert.finish()
                                            opening.join()
                                        } finally {
                                            alert.close()
                                            trying = false
                                        }
                                    }
                                },
                                openAppSettings = ::openAppSettings,
                                openLocationSettings = { open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) },
                                sharedDone = { shared = null },
                            ),
                            needsPrecise,
                        )
                        Page.ROOM -> RoomScreen(
                            state.buds, roomSettings, roomState, micRefused,
                            RoomActions(
                                back = back,
                                start = { withMic { RoomListenerService.start(this@MainActivity) } },
                                stop = { RoomListenerService.stop(this@MainActivity) },
                                update = model.room::update,
                                setTapShortcut = ::setRoomTap,
                                tryShortcut = { open(TapActivity.request()) },
                                readTouch = buds::readTouch,
                                openAppSettings = ::openAppSettings,
                            ),
                        )
                        Page.DUAL -> DualConnectionScreen(state.buds, budsActions, buds::readConnections, back)
                        Page.FIND -> FindScreen(state.buds, budsActions, back)
                        Page.DIAGNOSTICS -> TestScreen(
                            state,
                            TestScreenActions(
                                select = model::select,
                                connect = model::connect,
                                disconnect = model::disconnect,
                                sendMode = model::sendMode,
                                recordHeard = model::recordHeard,
                                checkFeatures = model::checkFeatures,
                                shareLog = { shareLog(state.log) },
                                openBluetoothSettings = { open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) },
                                back = back,
                            ),
                        )
                    }
                }

                if (allowed) {
                    // Nothing else is of use until there are buds to use it with.
                    val shown = if (state.selected == null && page.tab != null) Page.BUDS else page
                    BackHandler(enabled = shown != Page.BUDS) { page = shown.from }
                    AppFrame(
                        shown,
                        tabOf = { it.tab },
                        showTabs = state.selected != null,
                        openTab = { tab -> page = Page.entries.first { it.tab == tab } },
                    ) { Show(it) }
                } else {
                    PermissionScreen(
                        refused = refused,
                        onAllow = { ask.launch(PERMISSIONS) },
                        onOpenSettings = ::openAppSettings,
                    )
                }
            }
        }
    }

    private fun hasPermissions() =
        PERMISSIONS.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun notificationsOn() = getSystemService(NotificationManager::class.java).areNotificationsEnabled()

    private fun isUnrestricted() =
        getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    private fun openAppSettings() =
        open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

    private fun showOnMap(stop: Stop) {
        val at = "${stop.spot.latitude},${stop.spot.longitude}"
        open(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$at?q=$at(${Uri.encode(stop.name.ifBlank { "Your stop" })})")))
    }

    private fun shareLog(lines: List<String>) {
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "Mybuds log")
            .putExtra(Intent.EXTRA_TEXT, lines.joinToString("\n"))
        open(Intent.createChooser(send, "Share log"))
    }

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
        }
    }

    private fun openMediaAccess() = open(
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
            Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
            MediaApps.component(this).flattenToString(),
        ),
    )

    /** Every page. One without a [tab] is opened from another page, and Back returns there. */
    private enum class Page(val tab: Tab? = null) {
        BUDS(Tab.BUDS), AUTOMATIONS(Tab.AUTOMATIONS), SOUND(Tab.SOUND), TOUCH(Tab.TOUCH),
        APPS, APP_SOUNDS, STOPS, ROOM, DUAL, FIND, DIAGNOSTICS;

        val from: Page get() = if (this == APPS || this == APP_SOUNDS || this == STOPS || this == ROOM) AUTOMATIONS else BUDS
    }

    companion object {
        private const val EXTRA_ROOM = "room"
        private val PERMISSIONS = arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)

        fun openRoom(context: Context) =
            Intent(context, MainActivity::class.java).putExtra(EXTRA_ROOM, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
