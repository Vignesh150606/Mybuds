package com.mybuds

import android.Manifest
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mybuds.automation.AutomationService
import com.mybuds.ui.HomeActions
import com.mybuds.ui.HomeScreen
import com.mybuds.ui.MybudsTheme
import com.mybuds.ui.PermissionScreen
import com.mybuds.ui.TestScreen
import com.mybuds.ui.TestScreenActions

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
                var diagnostics by rememberSaveable { mutableStateOf(false) }
                // The automation works either way; this only decides if its notification shows.
                val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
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
                        if (model.rule.value.switchOnPause && model.hasDevice && model.headphonesInUse) {
                            AutomationService.start(this@MainActivity)
                        }
                    }
                    unrestricted = isUnrestricted()
                    onPauseOrDispose { }
                }

                val state by model.state.collectAsStateWithLifecycle()
                BackHandler(enabled = allowed && diagnostics) { diagnostics = false }
                if (allowed && !diagnostics) {
                    HomeScreen(
                        state,
                        unrestricted,
                        HomeActions(
                            select = model::select,
                            updateRule = { rule ->
                                val turnedOn = rule.switchOnPause && !state.rule.switchOnPause
                                model.updateRule(rule)
                                if (turnedOn) {
                                    askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    AutomationService.start(this@MainActivity)
                                }
                            },
                            retry = {
                                if (state.rule.switchOnPause) AutomationService.start(this@MainActivity) else model.connect()
                            },
                            openDiagnostics = { diagnostics = true },
                            openBluetoothSettings = { open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) },
                            openBatterySettings = ::openAppSettings,
                        ),
                    )
                } else if (allowed) {
                    TestScreen(
                        state,
                        TestScreenActions(
                            select = model::select,
                            connect = model::connect,
                            disconnect = model::disconnect,
                            sendMode = model::sendMode,
                            recordHeard = model::recordHeard,
                            shareLog = { shareLog(state.log) },
                            openBluetoothSettings = { open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) },
                            back = { diagnostics = false },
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

    private companion object {
        val PERMISSIONS = arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
    }
}
