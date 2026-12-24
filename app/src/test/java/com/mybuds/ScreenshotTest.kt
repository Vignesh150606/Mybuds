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
import com.mybuds.protocol.BassLevel
import com.mybuds.protocol.Command
import com.mybuds.protocol.Frame
import com.mybuds.protocol.LinkedDevice
import com.mybuds.protocol.SettingsReplies
import com.mybuds.protocol.SwitchId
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
        heard = mapOf(4 to Heard.TRANSPARENCY),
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
    @Test fun appSounds() = shoot("app-sounds") {
        val apps = listOf(MediaApp("a", "Podcasts"), MediaApp("b", "Spotify"), MediaApp("c", "YouTube"))
        AppSoundsScreen(ready.copy(apps = apps, rule = on.copy(appSounds = mapOf("b" to 5))), true, {}, {}, {}, {}, {})
    }
    @Test @Config(qualifiers = "w411dp-h1700dp-xhdpi") fun homeWholePage() = shoot("home-whole-page") {
        HomeScreen(ready.copy(rule = on), false, false, HomeActions())
    }
    @Test fun homeOff() = shoot("home-off") { HomeScreen(ready.copy(buds = BudsState()), true, true, HomeActions()) }
    @Test fun homeOn() = shoot("home-on") { HomeScreen(ready.copy(rule = on), false, true, HomeActions()) }
    @Test fun homeOnDark() = shoot("home-on-dark", dark = true) { HomeScreen(ready.copy(rule = on), false, true, HomeActions()) }

    @Test @Config(fontScale = 1.5f) fun homeLargeText() = shoot("home-large-text") {
        HomeScreen(ready.copy(rule = on, buds = BudsState(Connection.Failed(Failure.REFUSED))), false, true, HomeActions())
    }
}

class SettingsScreenshotTest : ScreenshotTest() {
    private val settings = BudsSettings(
        switches = mapOf(SwitchId.GAME_MODE to false, SwitchId.TAP_FOR_PHOTO to true, SwitchId.DUAL_CONNECTION to true, SwitchId.BASS_WAVE to true),
        preset = 7,
        customEqs = SettingsReplies.customEqs(Frame(Command.CUSTOM_EQ or Command.REPLY, 0, ("00 01 00 " + FakeBuds.CUSTOM_EQ).hexToBytes())),
        bass = BassLevel(-10, 10, 4),
        touch = SettingsReplies.touchControls(Frame(Command.BUTTONS or Command.REPLY, 0, ("00 0A " + FakeBuds.TOUCH).hexToBytes())),
        holdModes = 7,
        linkedDevices = listOf(LinkedDevice("OnePlus Nord CE4", true, true), LinkedDevice("Laptop", false, false)),
    )
    private val set = ready.buds.copy(settings = settings)

    @Test @Config(qualifiers = "w411dp-h1300dp-xhdpi") fun sound() = shoot("sound") { SoundScreen(set, BudsActions(), {}, {}) }
    @Test @Config(fontScale = 1.5f) fun soundLargeText() = shoot("sound-large-text") {
        SoundScreen(set.copy(changeFailed = true, settings = settings.copy(preset = 5)), BudsActions(), {}, {})
    }
    @Test fun touch() = shoot("touch") { TouchScreen(set, BudsActions(), {}, {}) }
    @Test fun dual() = shoot("dual-dark", dark = true) { DualConnectionScreen(set, BudsActions(), {}, {}) }
    @Test fun find() = shoot("find") { FindScreen(set, BudsActions(), {}) }
    @Test fun notConnected() = shoot("settings-not-connected") { TouchScreen(BudsState(), BudsActions(), {}, {}) }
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
