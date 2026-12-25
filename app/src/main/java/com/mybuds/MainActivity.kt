package com.mybuds

import android.Manifest
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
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
import com.mybuds.ui.Finish
import com.mybuds.ui.HomeActions
import com.mybuds.ui.HomeScreen
import com.mybuds.ui.MybudsTheme
import com.mybuds.ui.PermissionScreen
import com.mybuds.ui.Side
import com.mybuds.ui.SoundScreen
import com.mybuds.ui.Tab
import com.mybuds.ui.TestScreen
import com.mybuds.ui.TestScreenActions
import com.mybuds.ui.TouchScreen

class MainActivity : ComponentActivity() {
    private val model get() = hub

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            var finish by remember { mutableStateOf(look.savedFinish()) }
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
                    onPauseOrDispose { }
                }

                val state by model.state.collectAsStateWithLifecycle()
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
                                    look.edit().putString(KEY_FINISH, it.name).apply()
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
                                openAppSettings = ::openAppSettings,
                                openNotificationSettings = {
                                    open(
                                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
                                    )
                                },
                            ),
                        )
                        Page.SOUND -> SoundScreen(state.buds, budsActions, buds::readSound)
                        Page.TOUCH -> TouchScreen(state.buds, side, { side = it }, budsActions, buds::readTouch)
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

    private val look get() = getSharedPreferences("look", MODE_PRIVATE)

    private fun SharedPreferences.savedFinish() =
        Finish.entries.find { it.name == getString(KEY_FINISH, null) } ?: Finish.GRAY

    private fun hasPermissions() =
        PERMISSIONS.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun notificationsOn() = getSystemService(NotificationManager::class.java).areNotificationsEnabled()

    private fun isUnrestricted() =
        getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    private fun openAppSettings() =
        open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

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
        APPS, APP_SOUNDS, DUAL, FIND, DIAGNOSTICS;

        val from: Page get() = if (this == APPS || this == APP_SOUNDS) AUTOMATIONS else BUDS
    }

    private companion object {
        const val KEY_FINISH = "finish"
        val PERMISSIONS = arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
    }
}
