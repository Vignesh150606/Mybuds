package com.mybuds

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.mybuds.automation.RuleSettings
import com.mybuds.protocol.Battery
import com.mybuds.protocol.BatteryLevel
import com.mybuds.ui.AppsScreen
import com.mybuds.ui.HomeActions
import com.mybuds.ui.HomeScreen
import com.mybuds.ui.MybudsTheme
import com.mybuds.ui.PermissionScreen
import com.mybuds.ui.TestScreen
import com.mybuds.ui.TestScreenActions
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Renders each screen state to build/screens for looking at. It fails only if a state can't be drawn. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xhdpi")
abstract class ScreenshotTest {
    @get:Rule val compose = createComposeRule()

    protected val buds = PairedDevice("1", "OnePlus Nord Buds 3")
    protected val log = listOf(
        "10:15:02.114  Trying Classic, control channel",
        "10:15:03.020  > AA 07 00 00 06 01 00 00 00  battery",
        "10:15:03.082  < AA 0F 00 00 06 81 00 08 00 00 03 01 64 02 64 03 46",
    )
    protected val ready = ScreenState(
        devices = listOf(buds), selected = buds, log = log, lastSent = 1,
        heard = mapOf(2 to Heard.TRANSPARENCY),
        buds = BudsState(
            Connection.Ready("Classic"),
            Battery(BatteryLevel(100, false), BatteryLevel(95, false), BatteryLevel(70, true)),
            reportedMode = 1, refusedMode = 8,
        ),
    )

    protected val on = RuleSettings(switchOnPause = true, duringCalls = true, lowBatteryPercent = 20)

    protected fun shoot(name: String, dark: Boolean = false, content: @Composable () -> Unit) {
        compose.setContent { MybudsTheme(dark, content) }
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        val file = File("build/screens/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}

class HomeScreenshotTest : ScreenshotTest() {
    @Test fun apps() = shoot("apps") {
        val apps = listOf(MediaApp("a", "Podcasts"), MediaApp("b", "Spotify"), MediaApp("c", "YouTube"))
        AppsScreen(ready.copy(apps = apps, rule = on.copy(ignoredApps = setOf("a"))), true, {}, {}, {}, {})
    }
    @Test fun appsNoAccess() = shoot("apps-no-access") { AppsScreen(ready, false, {}, {}, {}, {}) }
    @Test @Config(qualifiers = "w411dp-h1300dp-xhdpi") fun homeWholePage() = shoot("home-whole-page") {
        HomeScreen(ready.copy(rule = on), false, false, HomeActions())
    }
    @Test fun homeOff() = shoot("home-off") { HomeScreen(ready.copy(buds = BudsState()), true, true, HomeActions()) }
    @Test fun homeOn() = shoot("home-on") { HomeScreen(ready.copy(rule = on), false, true, HomeActions()) }
    @Test fun homeOnDark() = shoot("home-on-dark", dark = true) { HomeScreen(ready.copy(rule = on), false, true, HomeActions()) }

    @Test @Config(fontScale = 1.5f) fun homeLargeText() = shoot("home-large-text") {
        HomeScreen(ready.copy(rule = on, buds = BudsState(Connection.Failed(Failure.REFUSED))), false, true, HomeActions())
    }
}

class DiagnosticsScreenshotTest : ScreenshotTest() {
    @Test fun permission() = shoot("permission") { PermissionScreen(true, {}, {}) }
    @Test fun picker() = shoot("picker") {
        TestScreen(ScreenState(devices = listOf(buds, PairedDevice("2", "Car audio"))), TestScreenActions())
    }
    @Test fun idle() = shoot("idle") { TestScreen(ScreenState(devices = listOf(buds), selected = buds), TestScreenActions()) }
    @Test fun failed() = shoot("failed") {
        TestScreen(ready.copy(buds = BudsState(Connection.Failed(Failure.SILENT))), TestScreenActions())
    }
    @Test fun readyLight() = shoot("ready") { TestScreen(ready, TestScreenActions()) }
    @Test fun readyDark() = shoot("ready-dark", dark = true) { TestScreen(ready, TestScreenActions()) }

    @Test @Config(fontScale = 1.5f) fun readyLargeText() = shoot("ready-large-text") { TestScreen(ready, TestScreenActions()) }
}
