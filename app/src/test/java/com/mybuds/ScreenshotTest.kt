package com.mybuds

import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.Image
import android.graphics.Bitmap
import androidx.compose.material3.Surface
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
import com.mybuds.protocol.Gesture
import com.mybuds.protocol.LinkedDevice
import com.mybuds.protocol.SettingsReplies
import com.mybuds.protocol.SwitchId
import com.mybuds.protocol.TouchAction
import com.mybuds.trip.Spot
import com.mybuds.trip.Stop
import com.mybuds.trip.Trip
import com.mybuds.ui.StopFields
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mybuds.automation.TimeLeft
import com.mybuds.room.RoomSettings
import com.mybuds.room.RoomState
import com.mybuds.ui.RoomActions
import com.mybuds.ui.RoomScreen
import com.mybuds.ui.StopActions
import com.mybuds.ui.StopsScreen
import com.mybuds.ui.AppFrame
import com.mybuds.ui.AppSoundsScreen
import com.mybuds.ui.AppsScreen
import com.mybuds.ui.AutomationActions
import com.mybuds.ui.AutomationsScreen
import com.mybuds.ui.BudsActions
import com.mybuds.ui.DualConnectionScreen
import com.mybuds.ui.FindScreen
import com.mybuds.ui.PauseScreen
import com.mybuds.ui.SettingsActions
import com.mybuds.ui.SettingsScreen
import com.mybuds.ui.GestureChoices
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
            reportedMode = 1,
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
    @Test fun logo() = shoot("logo") {
        Row {
            Box(Modifier.size(180.dp)) {
                Image(painterResource(R.drawable.ic_launcher_background), null, Modifier.fillMaxSize())
                Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.fillMaxSize())
            }
            Image(painterResource(R.drawable.ic_launcher_monochrome), null, Modifier.size(180.dp).background(Color.Black))
        }
    }
    @Test fun apps() = shoot("apps") {
        val apps = listOf(MediaApp("a", "Podcasts"), MediaApp("b", "Spotify"), MediaApp("c", "YouTube"))
        AppsScreen(ready.copy(apps = apps, rule = on.copy(ignoredApps = setOf("a"))), true, {}, {}, {}, {})
    }
    @Test fun appsNoAccess() = shoot("apps-no-access") { AppsScreen(ready, false, {}, {}, {}, {}) }
    @Test fun appSounds() = shoot("app-sounds") {
        val apps = listOf(MediaApp("a", "Podcasts"), MediaApp("b", "Spotify"), MediaApp("c", "YouTube"))
        AppSoundsScreen(ready.copy(apps = apps, rule = on.copy(appSounds = mapOf("b" to 5))), true, {}, {}, {}, {}, {})
    }
    @Composable private fun Home(state: ScreenState) = AppFrame(Tab.BUDS, { it }, state.selected != null, {}) { HomeScreen(state, HomeActions()) }

    private fun inMode(mode: Int?) = ready.copy(rule = on, buds = ready.buds.copy(reportedMode = mode))

    @Test @Config(qualifiers = "w411dp-h1100dp-xhdpi") fun homeWholePage() = shoot("home-whole-page") {
        Home(ready.copy(rule = on, buds = ready.buds.copy(refusedMode = 4)))
    }
    @Test fun homeAnc() = shoot("home-anc") { Home(inMode(1).copy(timeLeft = TimeLeft(290, false))) }
    @Test fun homeAncDark() = shoot("home-anc-dark", dark = true) { Home(inMode(1)) }
    @Test fun homeOff() = shoot("home-off") { Home(inMode(2)) }
    @Test fun homeTransparency() = shoot("home-transparency") { Home(inMode(4)) }
    @Test fun homeTransparencyDark() = shoot("home-transparency-dark", dark = true) { Home(inMode(4)) }
    @Test @Config(qualifiers = "w411dp-h1200dp-xhdpi") fun homeStarting() = shoot("home-starting") {
        AppFrame(Tab.BUDS, { it }, true, {}) { HomeScreen(ready.copy(timeLeft = TimeLeft(290, false)), HomeActions(), starting = true) }
    }
    @Test fun pause() = shoot("pause") { PauseScreen(on, {}, {}, {}) }
    @Test fun pauseOff() = shoot("pause-off", dark = true) { PauseScreen(RuleSettings(), {}, {}, {}) }
    @Test @Config(qualifiers = "w411dp-h1000dp-xhdpi") fun settings() = shoot("settings") { SettingsScreen(buds.name, true, SettingsActions()) }
    @Test @Config(fontScale = 1.5f, qualifiers = "w360dp-h1700dp-xhdpi") fun settingsLargeText() = shoot("settings-large-text", dark = true) { SettingsScreen(buds.name, false, SettingsActions()) }
    @Test fun homeIdle() = shoot("home-idle") { Home(ready.copy(buds = BudsState())) }
    @Test fun homeConnecting() = shoot("home-connecting", dark = true) { Home(ready.copy(buds = BudsState(Connection.Trying("Classic")))) }
    @Test @Config(qualifiers = "w360dp-h740dp-xhdpi") fun homeOneBudUnknown() = shoot("home-unknown-battery") {
        Home(ready.copy(buds = ready.buds.copy(battery = Battery(BatteryLevel(8, false), null, null))))
    }
    @Test fun homeLongName() = shoot("home-long-name", dark = true) {
        val named = PairedDevice("1", "Somebody's OnePlus Nord Buds 3")
        Home(ready.copy(selected = named, minutesLeft = 200, timeLeft = TimeLeft(200, true), buds = ready.buds.copy(battery = Battery(BatteryLevel(100, false), BatteryLevel(100, false), BatteryLevel(0, false)))))
    }
    @Test fun homePicker() = shoot("home-picker") {
        Home(ScreenState(devices = listOf(buds, PairedDevice("2", "Car audio"))))
    }

    @Test @Config(fontScale = 1.5f) fun homeLargeText() = shoot("home-large-text") { Home(inMode(1).copy(timeLeft = TimeLeft(290, false))) }
    @Test @Config(fontScale = 1.5f) fun homeFailedLargeText() = shoot("home-failed-large-text") {
        Home(ready.copy(rule = on, buds = BudsState(Connection.Failed(Failure.REFUSED))))
    }

    @Composable private fun Automations(rule: RuleSettings, unrestricted: Boolean = true, notifications: Boolean = true, minutesLeft: Int? = null) =
        AppFrame(Tab.AUTOMATIONS, { it }, true, {}) { AutomationsScreen(rule, minutesLeft, unrestricted, notifications, AutomationActions()) }

    @Test @Config(qualifiers = "w411dp-h1400dp-xhdpi") fun automations() = shoot("automations") { Automations(on, false, false) }
    @Test fun automationsOff() = shoot("automations-off") { Automations(RuleSettings()) }
    @Test @Config(qualifiers = "w411dp-h1900dp-xhdpi") fun automationsDark() = shoot("automations-dark", dark = true) {
        Automations(on.copy(pauseDelayMs = 10_000, restoreOnResume = false, modeOnConnect = 4, safeVolume = true, speakerGuard = true, warnTimeLeft = true), minutesLeft = 200)
    }
    @Test @Config(fontScale = 1.5f, qualifiers = "w360dp-h1700dp-xhdpi") fun automationsLargeText() = shoot("automations-large-text") { Automations(on.copy(safeVolume = true)) }
}

class StopsScreenshotTest : ScreenshotTest() {
    private val stops = listOf(
        Stop(1, "College", Spot(12.0, 80.0), 1_000), Stop(2, "Home", Spot(12.1, 80.1), 500), Stop(3, "Grandma's village", Spot(11.0, 79.0), 5_000),
    )

    @Composable private fun Stops(trip: Trip? = null, stops: List<Stop> = this.stops, unrestricted: Boolean = true) =
        StopsScreen(stops, trip, unrestricted, locationOn = true, trying = false, shared = null, StopActions())

    /** Text boxes blend two text styles, which once crashed. */
    @Test fun stopFields() = shoot("stop-fields") {
        Column(Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(24.dp)) {
            StopFields("Home", {}, "2.5", {})
            StopFields("", {}, "0", {})
        }
    }

    @Test fun stops() = shoot("stops") { Stops() }
    @Test fun stopsEmpty() = shoot("stops-empty", dark = true) { Stops(stops = emptyList()) }
    @Test @Config(qualifiers = "w411dp-h1100dp-xhdpi") fun stopsTrip() = shoot("stops-trip", dark = true) { Stops(Trip(stops[0], 6_230.0), unrestricted = false) }
    @Test fun stopsLost() = shoot("stops-lost") { Stops(Trip(stops[1], 2_100.0, lost = true)) }
    @Test @Config(fontScale = 1.5f, qualifiers = "w360dp-h1300dp-xhdpi") fun stopsLargeText() = shoot("stops-large-text") { Stops(Trip(stops[2], 940.0, arrived = true)) }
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

    @Composable private fun Sound(buds: BudsState) = AppFrame(Tab.SOUND, { it }, true, {}) { SoundScreen(buds, BudsActions(), {}) }
    @Composable private fun Touch(buds: BudsState, side: Side) =
        AppFrame(Tab.TOUCH, { it }, true, {}) { TouchScreen(buds, side, {}, BudsActions(), {}) }

    @Test @Config(qualifiers = "w411dp-h1150dp-xhdpi") fun sound() = shoot("sound") { Sound(set) }
    @Test @Config(qualifiers = "w411dp-h1150dp-xhdpi") fun soundDark() = shoot("sound-dark", dark = true) { Sound(set) }
    @Test fun soundPreset() = shoot("sound-preset") { Sound(set.copy(settings = settings.copy(preset = 5))) }
    @Test @Config(fontScale = 1.5f, qualifiers = "w360dp-h1300dp-xhdpi") fun soundLargeText() = shoot("sound-large-text") {
        Sound(set.copy(changeFailed = true))
    }
    @Test @Config(qualifiers = "w411dp-h1100dp-xhdpi") fun touch() = shoot("touch-left") { Touch(set, Side.LEFT) }
    private val tapped = set.copy(settings = settings.copy(touch = settings.touch!!.map { if (it.gesture == Gesture.TRIPLE_TAP) it.copy(action = TouchAction.ASSISTANT) else it }))
    @Test @Config(qualifiers = "w411dp-h1150dp-xhdpi") fun touchShortcut() = shoot("touch-shortcut") {
        AppFrame(Tab.TOUCH, { it }, true, {}) { TouchScreen(tapped, Side.LEFT, {}, BudsActions(), {}, room = RoomSettings(tapShortcut = true)) }
    }
    @Test @Config(qualifiers = "w411dp-h1000dp-xhdpi") fun room() = shoot("room") { RoomScreen(set, RoomSettings(), RoomState(), false, RoomActions()) }
    @Test @Config(qualifiers = "w411dp-h1100dp-xhdpi") fun roomOn() = shoot("room-on-dark", dark = true) {
        RoomScreen(tapped, RoomSettings(tapShortcut = true), RoomState(listening = true), false, RoomActions())
    }
    @Test @Config(fontScale = 1.5f, qualifiers = "w360dp-h1700dp-xhdpi") fun roomLargeText() = shoot("room-large-text") {
        RoomScreen(tapped, RoomSettings(tapShortcut = true, stopAfterMinutes = 120), RoomState(problem = "Your buds disconnected."), true, RoomActions())
    }
    @Test fun roomNoBuds() = shoot("room-no-buds") { RoomScreen(BudsState(), RoomSettings(), RoomState(problem = "Connect your buds first."), false, RoomActions()) }
    @Test fun touchRight() = shoot("touch-right-dark", dark = true) { Touch(set, Side.RIGHT) }
    @Test @Config(fontScale = 1.5f, qualifiers = "w360dp-h1300dp-xhdpi") fun touchLargeText() = shoot("touch-large-text") { Touch(set, Side.LEFT) }
    @Test fun gesture() = shoot("gesture-sheet") { Surface { GestureChoices(Side.RIGHT, Gesture.DOUBLE_TAP, TouchAction.NEXT) } }
    @Test fun finding() = shoot("finding") { FindScreen(set.copy(finding = true), BudsActions(), {}) }
    @Test fun dual() = shoot("dual-dark", dark = true) { DualConnectionScreen(set, BudsActions(), {}, {}) }
    @Test fun find() = shoot("find") { FindScreen(set, BudsActions(), {}) }
    @Test fun notConnected() = shoot("settings-not-connected") { Touch(BudsState(), Side.LEFT) }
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
