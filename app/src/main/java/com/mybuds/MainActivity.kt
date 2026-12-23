package com.mybuds

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mybuds.ui.MybudsTheme
import com.mybuds.ui.PermissionScreen
import com.mybuds.ui.TestScreen
import com.mybuds.ui.TestScreenActions

class MainActivity : ComponentActivity() {
    private val model: BudsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MybudsTheme {
                var allowed by remember { mutableStateOf(hasPermissions()) }
                var refused by rememberSaveable { mutableStateOf(false) }
                val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
                    allowed = hasPermissions()
                    refused = !allowed
                    if (allowed) model.refreshDevices()
                }
                // Covers returning from Android settings with something changed.
                LifecycleResumeEffect(Unit) {
                    allowed = hasPermissions()
                    if (allowed) model.refreshDevices()
                    onPauseOrDispose { }
                }

                if (allowed) {
                    val state by model.state.collectAsStateWithLifecycle()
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
                        ),
                    )
                } else {
                    PermissionScreen(
                        refused = refused,
                        onAllow = { ask.launch(PERMISSIONS) },
                        onOpenSettings = {
                            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
                        },
                    )
                }
            }
        }
    }

    private fun hasPermissions() =
        PERMISSIONS.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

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
