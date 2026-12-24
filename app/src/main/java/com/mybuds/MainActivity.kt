package com.mybuds

import android.Manifest
import android.app.NotificationManager
import android.content.ActivityNotFoundException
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
import com.mybuds.ui.AppSoundsScreen
import com.mybuds.ui.AppsScreen
import com.mybuds.ui.BudsActions
import com.mybuds.ui.DualConnectionScreen
import com.mybuds.ui.FindScreen
import com.mybuds.ui.HomeActions
import com.mybuds.ui.HomeScreen
import com.mybuds.ui.MybudsTheme
import com.mybuds.ui.PermissionScreen
import com.mybuds.ui.SoundScreen
import com.mybuds.ui.TestScreen
import com.mybuds.ui.TestScreenActions
import com.mybuds.ui.TouchScreen

class MainActivity : ComponentActivity() {
    private val model get() = hub

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MybudsTheme {
                var allowed by remember { mutableStateOf(hasPermissions()) }
                var refused by rememberSaveable { mutableStateOf(false) }
                var unrestricted by remember { mutableStateOf(isUnrestricted()) }
                var page by rememberSaveable { mutableStateOf(Page.HOME) }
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
                BackHandler(enabled = allowed && page != Page.HOME) { page = Page.HOME }
                fun goHome() {
                    page = Page.HOME
                }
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
                if (allowed && page == Page.HOME) {
                    HomeScreen(
                        state,
                        unrestricted,
                        notificationsOn,
                        HomeActions(
                            select = model::select,
                            updateRule = { rule ->
                                val turnedOn = rule.anyOn && !state.rule.anyOn
                                val warningsOn = rule.lowBatteryPercent > 0 && state.rule.lowBatteryPercent == 0
                                model.updateRule(rule)
                                if ((turnedOn || warningsOn) && !notificationsOn) {
                                    askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                                if (turnedOn) {
                                    AutomationService.start(this@MainActivity)
                                }
                            },
                            retry = {
                                if (state.rule.anyOn) AutomationService.start(this@MainActivity) else model.connect()
                            },
                            setMode = buds::setMode,
                            openApps = { page = Page.APPS },
                            openAppSounds = { page = Page.APP_SOUNDS },
                            openSound = { page = Page.SOUND },
                            openTouch = { page = Page.TOUCH },
                            openDual = { page = Page.DUAL },
                            openFind = { page = Page.FIND },
                            openDiagnostics = { page = Page.DIAGNOSTICS },
                            openBluetoothSettings = { open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) },
                            openBatterySettings = ::openAppSettings,
                            openNotificationSettings = {
                                open(
                                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
                                )
                            },
                        ),
                    )
                } else if (allowed && page == Page.APPS) {
                    AppsScreen(
                        state,
                        mediaAccess,
                        updateRule = model::updateRule,
                        openAccess = ::openMediaAccess,
                        openAppSettings = ::openAppSettings,
                        back = { page = Page.HOME },
                    )
                } else if (allowed && page == Page.APP_SOUNDS) {
                    AppSoundsScreen(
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
                        back = ::goHome,
                    )
                } else if (allowed && page == Page.SOUND) {
                    SoundScreen(state.buds, budsActions, buds::readSound, ::goHome)
                } else if (allowed && page == Page.TOUCH) {
                    TouchScreen(state.buds, budsActions, buds::readTouch, ::goHome)
                } else if (allowed && page == Page.DUAL) {
                    DualConnectionScreen(state.buds, budsActions, buds::readConnections, ::goHome)
                } else if (allowed && page == Page.FIND) {
                    FindScreen(state.buds, budsActions, ::goHome)
                } else if (allowed) {
                    TestScreen(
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
                            back = { page = Page.HOME },
                        ),
                    )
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

    private enum class Page { HOME, APPS, APP_SOUNDS, SOUND, TOUCH, DUAL, FIND, DIAGNOSTICS }

    private companion object {
        val PERMISSIONS = arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
    }
}
