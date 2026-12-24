package com.mybuds.automation

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Looper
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
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AutomationServiceTest {
    private val app = RuntimeEnvironment.getApplication() as MybudsApp
    private val adapter = app.getSystemService(BluetoothManager::class.java).adapter
    private val buds: BluetoothDevice = adapter.getRemoteDevice("00:11:22:33:44:55")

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
    private fun withService(vararg fakes: FakeBuds, test: (AutomationService) -> Unit) {
        val queue = ArrayDeque(fakes.toList())
        app.hub.linksFor = { queue.removeFirstOrNull()?.let { fake -> listOf({ fake }) } ?: emptyList() }
        app.hub.updateRule(RuleSettings(switchOnPause = true))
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
