package com.mybuds.quick

import android.Manifest
import android.appwidget.AppWidgetManager
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import com.mybuds.BudsState
import com.mybuds.Connection
import com.mybuds.FakeBuds
import com.mybuds.MybudsApp
import com.mybuds.R
import com.mybuds.ScreenState
import com.mybuds.automation.AutomationService
import com.mybuds.automation.RuleSettings
import com.mybuds.automation.TimeLeft
import com.mybuds.protocol.ANC_MODE
import com.mybuds.protocol.Battery
import com.mybuds.protocol.BatteryLevel
import com.mybuds.protocol.OFF_MODE
import com.mybuds.protocol.TRANSPARENCY_MODE
import com.mybuds.room.RoomListenerService
import com.mybuds.room.RoomState
import com.mybuds.room.RoomSwitchActivity
import com.mybuds.ui.Finish
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.AudioDeviceInfoBuilder
import java.io.File
import java.time.Duration

/** The widget and the quick settings tiles. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xhdpi")
class QuickTest {
    private val app = RuntimeEnvironment.getApplication() as MybudsApp
    private val hub = app.hub
    private val adapter = app.getSystemService(BluetoothManager::class.java).adapter
    private val fake = FakeBuds("good").apply { mode = ANC_MODE }
    private var links = 0

    @Before fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        val buds: BluetoothDevice = adapter.getRemoteDevice("00:11:22:33:44:55")
        shadowOf(adapter).setEnabled(true)
        shadowOf(buds).setName("OnePlus Nord Buds 3")
        shadowOf(adapter).setBondedDevices(setOf(buds))
        hub.refreshDevices()
        hub.linksFor = { links++; listOf({ fake }) }
        playThroughBuds(true)
    }

    private val headphones = AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP).build()

    private fun playThroughBuds(on: Boolean) = shadowOf(app.getSystemService(AudioManager::class.java)).run {
        if (on) addOutputDevice(headphones, true) else removeOutputDevice(headphones, true)
    }

    private fun pass(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))

    @Test fun `a tap changes the mode when the buds are connected`() {
        hub.connect()
        pass(2)
        hub.quickMode.to(TRANSPARENCY_MODE)
        assertEquals(TRANSPARENCY_MODE, hub.quickMode.state.value.to)
        pass(2)
        assertEquals(TRANSPARENCY_MODE, fake.mode)
        assertEquals(Switching(), hub.quickMode.state.value)
        assertEquals(1, links)
    }

    @Test fun `with nothing connected and no automation on, a tap connects first`() {
        hub.quickMode.to(TRANSPARENCY_MODE)
        pass(5)
        assertEquals(TRANSPARENCY_MODE, fake.mode)
        assertNull(shadowOf(app).nextStartedService)
    }

    @Test fun `with an automation on, a tap leaves the connection to it`() {
        hub.updateRule(RuleSettings(switchOnPause = true))
        hub.quickMode.to(TRANSPARENCY_MODE)
        pass(1)
        assertEquals(AutomationService::class.java.name, shadowOf(app).nextStartedService.component!!.className)
        assertEquals(0, links)
        hub.connect()
        pass(4)
        assertEquals(TRANSPARENCY_MODE, fake.mode)
    }

    /** The real service, which has its own ideas about the mode when it connects. */
    private fun withAutomation(rule: RuleSettings, justConnected: Boolean = false, test: () -> Unit) {
        hub.updateRule(rule)
        val intent = Intent().putExtra("buds_just_connected", justConnected)
        val service = Robolectric.buildService(AutomationService::class.java, intent).create()
        hub.quickMode.to(TRANSPARENCY_MODE)
        service.startCommand(0, 1)
        pass(15)
        test()
        service.destroy()
    }

    @Test fun `a mode still to be restored doesn't undo a tap`() {
        hub.modeToRestore = ANC_MODE
        withAutomation(RuleSettings(switchOnPause = true)) {
            assertEquals(TRANSPARENCY_MODE, fake.mode)
            assertNull(hub.modeToRestore)
        }
    }

    @Test fun `the mode on connect doesn't undo a tap`() {
        withAutomation(RuleSettings(modeOnConnect = OFF_MODE), justConnected = true) { assertEquals(TRANSPARENCY_MODE, fake.mode) }
    }

    @Test fun `the widget on the home screen follows the buds`() {
        val widgets = shadowOf(AppWidgetManager.getInstance(app))
        val id = widgets.createWidget(BudsWidget::class.java, R.layout.widget_buds)
        fun line() = widgets.getViewFor(id).findViewById<TextView>(R.id.line).text.toString()
        playThroughBuds(false)
        pass(1)
        assertEquals("Not connected", line())
        playThroughBuds(true)
        pass(1)
        assertEquals("Tap a mode to connect", line())
        hub.connect()
        pass(2)
        assertTrue(line(), line().startsWith("About"))
        widgets.getViewFor(id).findViewById<View>(R.id.transparency).performClick()
        pass(3)
        assertEquals(TRANSPARENCY_MODE, fake.mode)
        assertEquals("Transparency, on", widgets.getViewFor(id).findViewById<View>(R.id.transparency).contentDescription)
    }

    @Test fun `a tap while connecting waits and doesn't connect twice`() {
        hub.connect()
        hub.quickMode.to(OFF_MODE)
        pass(5)
        assertEquals(OFF_MODE, fake.mode)
    }

    @Test fun `says why when the buds are away, then forgets it`() {
        playThroughBuds(false)
        hub.quickMode.to(ANC_MODE)
        pass(1)
        assertEquals("Connect your buds first", BudsStatus.of(hub).line)
        assertEquals(0, links)
        pass(10)
        assertEquals("Not connected", BudsStatus.of(hub).line)
    }

    @Test fun `says so when the buds don't answer`() {
        hub.linksFor = { listOf({ FakeBuds("busy", opens = false) }) }
        hub.quickMode.to(ANC_MODE)
        pass(3)
        assertEquals("Couldn't reach your buds", BudsStatus.of(hub).line)
    }

    @Test fun `quick taps on the tile move on instead of repeating`() {
        hub.connect()
        pass(2)
        val tile = Robolectric.buildService(NoiseModeTile::class.java).create().get()
        tile.onClick()
        assertEquals(OFF_MODE, hub.quickMode.state.value.to)
        tile.onClick()
        assertEquals(TRANSPARENCY_MODE, hub.quickMode.state.value.to)
        pass(3)
        assertEquals(TRANSPARENCY_MODE, fake.mode)
        tile.onClick()
        pass(3)
        assertEquals(ANC_MODE, fake.mode)
    }

    @Test fun `each widget button asks for its own mode`() {
        hub.connect()
        pass(2)
        val widget = inflate(BudsStatus.of(hub))
        for (button in BudsWidget.BUTTONS.reversed()) {
            widget.findViewById<View>(button.id).performClick()
            pass(3)
            assertEquals(button.mode, fake.mode)
        }
    }

    @Test fun `the widget ignores a mode it doesn't offer`() {
        BudsWidget().onReceive(app, Intent(BudsWidget.ACTION_MODE).putExtra(BudsWidget.EXTRA_MODE, 8))
        assertNull(hub.quickMode.state.value.to)
    }

    @Test fun `the room tile works without the tap shortcut`() {
        assertTrue(app.packageManager.resolveActivity(Intent(app, RoomSwitchActivity::class.java), 0) != null)
        val tile = Robolectric.buildService(RoomTile::class.java).create().get()
        hub.room.show(RoomState(listening = true))
        tile.onClick()
        assertEquals(RoomListenerService::class.java.name, shadowOf(app).nextStoppedService.component!!.className)
        hub.room.show(RoomState())
    }

    private val battery = Battery(BatteryLevel(80, false), BatteryLevel(90, false), null)
    private fun status(mode: Int?, battery: Battery? = this.battery, connection: Connection = Connection.Ready("Classic")) = BudsStatus.of(
        ScreenState(buds = BudsState(connection, battery, reportedMode = mode), timeLeft = TimeLeft(610, false)), Switching(), true,
    )

    @Test fun `draws the widget`() {
        shoot("widget-anc", status(ANC_MODE))
        shoot("widget-off", status(OFF_MODE), finish = Finish.BLUE)
        shoot("widget-transparency", status(TRANSPARENCY_MODE), finish = Finish.WHITE)
        shoot("widget-dark", status(ANC_MODE), dark = true)
        shoot("widget-transparency-dark", status(TRANSPARENCY_MODE), dark = true)
        shoot("widget-away", status(null, null, Connection.Idle))
        shoot("widget-one-bud", status(ANC_MODE, Battery(BatteryLevel(100, false), BatteryLevel(30, true), null)))
        shoot("widget-narrow-large-text", status(TRANSPARENCY_MODE), width = 230, height = 110, fontScale = 1.5f, small = true)
        shoot("widget-large-text", status(TRANSPARENCY_MODE), fontScale = 1.5f)
        shoot("widget-small", status(ANC_MODE), width = 250, height = 110, small = true)
        shoot("widget-tall", status(TRANSPARENCY_MODE), width = 380, height = 220)
    }

    private fun inflate(status: BudsStatus, finish: Finish = Finish.GRAY, context: Context = app, small: Boolean = false) =
        BudsWidget.draw(context, status, finish, small).apply(context, FrameLayout(context))

    private fun shoot(name: String, status: BudsStatus, dark: Boolean = false, finish: Finish = Finish.GRAY, width: Int = 340, height: Int = 160, fontScale: Float = 1f, small: Boolean = false) {
        val look = Configuration(app.resources.configuration).apply {
            this.fontScale = fontScale
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        }
        val view = inflate(status, finish, ContextThemeWrapper(app.createConfigurationContext(look), android.R.style.Theme_DeviceDefault_DayNight), small)
        assertEquals(status.line, view.findViewById<TextView>(R.id.line).text.toString())
        val density = app.resources.displayMetrics.density
        fun exactly(dp: Int) = View.MeasureSpec.makeMeasureSpec((dp * density).toInt(), View.MeasureSpec.EXACTLY)
        repeat(2) {
            view.measure(exactly(width), exactly(height))
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
            pass(0)
        }
        val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        File("build/screens/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
