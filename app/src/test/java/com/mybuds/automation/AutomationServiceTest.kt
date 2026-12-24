package com.mybuds.automation

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Looper
import com.mybuds.BudsHub
import com.mybuds.Connection
import com.mybuds.Failure
import com.mybuds.FakeBuds
import com.mybuds.MainActivity
import com.mybuds.MybudsApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
import org.robolectric.shadows.ShadowPowerManager
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AutomationServiceTest {
    private val app = RuntimeEnvironment.getApplication() as MybudsApp
    private val adapter = app.getSystemService(BluetoothManager::class.java).adapter
    private val buds: BluetoothDevice = adapter.getRemoteDevice("00:11:22:33:44:55")

    private val opened = ArrayList<FakeBuds>()

    @Before fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        shadowOf(adapter).setEnabled(true)
        shadowOf(buds).setName("OnePlus Nord Buds 3")
        shadowOf(adapter).setBondedDevices(setOf(buds))
        app.hub.refreshDevices()
    }

    @Test fun `runs in the foreground while the rule is on and stops when it is turned off`() {
        app.hub.updateRule(RuleSettings(switchOnPause = true))
        val service = Robolectric.buildService(AutomationService::class.java).create().startCommand(0, 1)
        assertNotNull(shadowOf(service.get()).lastForegroundNotification)
        assertFalse(shadowOf(service.get()).isStoppedBySelf)

        app.hub.updateRule(RuleSettings(switchOnPause = false))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
        service.destroy()
    }

    @Test fun `pause switches the buds to transparency and resume switches them back`() {
        val fake = FakeBuds("good").apply { mode = 8 }
        withService(fake) {
            media(playing = true)
            media(playing = false)
            pass(seconds = 5)
            assertEquals(2, fake.mode)
            media(playing = true)
            pass(seconds = 5)
            assertEquals(8, fake.mode)
        }
    }

    @Test fun `keeps trying after the buds refuse`() {
        withService(FakeBuds("busy", opens = false), FakeBuds("good")) {
            assertEquals(Connection.Failed(Failure.REFUSED), app.hub.buds.value.connection)
            pass(seconds = 10)
            assertEquals(Connection.Ready("good"), app.hub.buds.value.connection)
        }
    }

    @Test fun `gives up after the last retry`() {
        withService(*Array(4) { FakeBuds("busy", opens = false) }) { service ->
            pass(seconds = 60)
            assertTrue(shadowOf(service).isStoppedBySelf)
        }
    }

    @Test fun `a retry leaves a connection made by hand alone`() {
        val byHand = FakeBuds("by hand")
        withService(FakeBuds("busy", opens = false), byHand, FakeBuds("retry")) {
            app.hub.connect()
            pass(seconds = 30)
            assertEquals(Connection.Ready("by hand"), app.hub.buds.value.connection)
            assertFalse(byHand.closed)
        }
    }

    @Test fun `a drop while paused still goes back after reconnecting`() {
        val first = FakeBuds("first").apply { mode = 8 }
        val second = FakeBuds("second").apply { mode = 2 }
        withService(first, second) {
            media(playing = true)
            media(playing = false)
            pass(seconds = 5)
            first.incoming.close()
            pass(seconds = 1)
            media(playing = true)
            pass(seconds = 20)
            assertEquals(Connection.Ready("second"), app.hub.buds.value.connection)
            assertEquals(8, second.mode)
        }
    }

    @Test fun `remembers the mode when the buds are put away while paused`() {
        withService(FakeBuds("before").apply { mode = 8 }) { service ->
            media(playing = true)
            media(playing = false)
            pass(seconds = 5)
            opened.last().incoming.close()
            pass(seconds = 90)
            assertTrue(shadowOf(service).isStoppedBySelf)
        }
        val after = FakeBuds("after").apply { mode = 2 }
        withService(after) {
            assertEquals(8, after.mode)
            assertNull(app.hub.modeToRestore)
        }
    }

    @Test fun `turning everything off while paused goes back first`() {
        val fake = FakeBuds("good").apply { mode = 8 }
        withService(fake) { service ->
            media(playing = true)
            media(playing = false)
            pass(seconds = 5)
            assertEquals(2, fake.mode)
            app.hub.updateRule(RuleSettings())
            pass(seconds = 10)
            assertEquals(8, fake.mode)
            assertTrue(shadowOf(service).isStoppedBySelf)
        }
    }

    @Test fun `the phone is kept awake only until the switch is done`() {
        withService(FakeBuds("good").apply { mode = 8 }) {
            media(playing = true)
            media(playing = false)
            pass(seconds = 1)
            assertTrue(ShadowPowerManager.getLatestWakeLock().isHeld)
            pass(seconds = 9)
            assertFalse(ShadowPowerManager.getLatestWakeLock().isHeld)
        }
    }

    @Test fun `warns about a low bud`() {
        app.hub.updateRule(RuleSettings(lowBatteryPercent = 20))
        withService(FakeBuds("good").apply { leftPercent = 15 }, rule = app.hub.rule.value) {
            val shown = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications
            assertTrue(shown.any { it.extras.getString(Notification.EXTRA_TITLE) == "Buds battery at 15%" })
        }
    }

    @Test fun `keeps running for calls alone`() {
        withService(FakeBuds("good"), rule = RuleSettings(duringCalls = true)) { service ->
            assertFalse(shadowOf(service).isStoppedBySelf)
        }
    }

    @Test fun `the tile turns the pause rule on and off`() {
        val tile = Robolectric.buildService(PauseTile::class.java).create().get()
        tile.onClick()
        assertTrue(app.hub.rule.value.switchOnPause)
        assertEquals(AutomationService::class.java.name, shadowOf(app).nextStartedService?.component?.className)
        tile.onClick()
        assertFalse(app.hub.rule.value.switchOnPause)
    }

    @Test fun `choices survive a restart`() {
        val rule = RuleSettings(true, false, 5_000, setOf("a.b"), true, 30)
        app.hub.updateRule(rule)
        assertEquals(rule, BudsHub(app).rule.value)
    }

    @Test fun `stops if no buds are chosen`() {
        shadowOf(adapter).setBondedDevices(emptySet())
        app.hub.select(null)
        app.hub.updateRule(RuleSettings(switchOnPause = true))
        val service = Robolectric.buildService(AutomationService::class.java).create().startCommand(0, 1)
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
        service.destroy()
    }

    @Test fun `starts when the chosen buds connect, but only with the rule on`() {
        app.hub.updateRule(RuleSettings(switchOnPause = false))
        connected(buds)
        assertNull(shadowOf(app).nextStartedService)

        app.hub.updateRule(RuleSettings(switchOnPause = true))
        connected(adapter.getRemoteDevice("66:77:88:99:AA:BB"))
        assertNull(shadowOf(app).nextStartedService)

        connected(buds)
        assertEquals(AutomationService::class.java.name, shadowOf(app).nextStartedService?.component?.className)
    }

    @Test fun `the app opens`() {
        Robolectric.buildActivity(MainActivity::class.java).setup().use { assertFalse(it.get().isFinishing) }
    }

    /** Runs the service with one of [buds] per connection attempt. */
    private fun withService(vararg fakes: FakeBuds, rule: RuleSettings = RuleSettings(switchOnPause = true), test: (AutomationService) -> Unit) {
        val queue = ArrayDeque(fakes.toList())
        app.hub.linksFor = { queue.removeFirstOrNull()?.also(opened::add)?.let { fake -> listOf({ fake }) } ?: emptyList() }
        app.hub.updateRule(rule)
        val service = Robolectric.buildService(AutomationService::class.java).create().startCommand(0, 1)
        pass(seconds = 2)
        test(service.get())
        service.destroy()
    }

    private fun media(playing: Boolean) {
        val music = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
        shadowOf(app.getSystemService(AudioManager::class.java))
            .setActivePlaybackConfigurationsFor(if (playing) listOf(music) else emptyList(), true)
        pass(seconds = 0)
    }

    private fun pass(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))

    private fun connected(device: BluetoothDevice) = BudsConnectedReceiver().onReceive(
        app, Intent(BluetoothDevice.ACTION_ACL_CONNECTED).putExtra(BluetoothDevice.EXTRA_DEVICE, device),
    )
}
