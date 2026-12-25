package com.mybuds.automation

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Looper
import com.mybuds.BudsHub
import com.mybuds.Connection
import com.mybuds.Failure
import com.mybuds.FakeBuds
import com.mybuds.MainActivity
import com.mybuds.MybudsApp
import com.mybuds.protocol.ANC_MODE
import com.mybuds.room.RoomState
import com.mybuds.protocol.Command
import com.mybuds.protocol.OFF_MODE
import com.mybuds.protocol.TRANSPARENCY_MODE
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager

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
        val fake = FakeBuds("good").apply { mode = ANC_MODE }
        withService(fake) {
            media(playing = true)
            media(playing = false)
            pass(seconds = 5)
            assertEquals(TRANSPARENCY_MODE, fake.mode)
            media(playing = true)
            pass(seconds = 5)
            assertEquals(ANC_MODE, fake.mode)
        }
    }

    @Test fun `music stopped by Room Listener doesn't let the room in`() {
        val fake = FakeBuds("good").apply { mode = ANC_MODE }
        withService(fake) {
            media(playing = true)
            app.hub.room.show(RoomState(listening = true))
            media(playing = false)
            pass(seconds = 5)
            assertEquals(ANC_MODE, fake.mode)
            app.hub.room.show(RoomState())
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
        val first = FakeBuds("first").apply { mode = ANC_MODE }
        val second = FakeBuds("second").apply { mode = TRANSPARENCY_MODE }
        withService(first, second) {
            media(playing = true)
            media(playing = false)
            pass(seconds = 5)
            first.incoming.close()
            pass(seconds = 1)
            media(playing = true)
            pass(seconds = 20)
            assertEquals(Connection.Ready("second"), app.hub.buds.value.connection)
            assertEquals(ANC_MODE, second.mode)
        }
    }

    @Test fun `remembers the mode when the buds are put away while paused`() {
        withService(FakeBuds("before").apply { mode = ANC_MODE }) { service ->
            media(playing = true)
            media(playing = false)
            pass(seconds = 5)
            opened.last().incoming.close()
            pass(seconds = 90)
            assertTrue(shadowOf(service).isStoppedBySelf)
        }
        val after = FakeBuds("after").apply { mode = TRANSPARENCY_MODE }
        withService(after) {
            assertEquals(ANC_MODE, after.mode)
            assertNull(app.hub.modeToRestore)
        }
    }

    @Test fun `turning everything off while paused goes back first`() {
        val fake = FakeBuds("good").apply { mode = ANC_MODE }
        withService(fake) { service ->
            media(playing = true)
            media(playing = false)
            pass(seconds = 5)
            assertEquals(TRANSPARENCY_MODE, fake.mode)
            app.hub.updateRule(RuleSettings())
            pass(seconds = 10)
            assertEquals(ANC_MODE, fake.mode)
            assertTrue(shadowOf(service).isStoppedBySelf)
        }
    }

    @Test fun `the phone is kept awake only until the switch is done`() {
        withService(FakeBuds("good").apply { mode = ANC_MODE }) {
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
    @Test fun `starts in the chosen mode when the buds connect`() {
        val fake = FakeBuds("good").apply { mode = OFF_MODE }
        app.hub.modeToRestore = OFF_MODE
        withService(fake, rule = RuleSettings(modeOnConnect = ANC_MODE), intent = justConnected()) {
            pass(seconds = 10)
            assertEquals(ANC_MODE, fake.mode)
            assertNull(app.hub.modeToRestore)
        }
    }

    @Test fun `still starts in the chosen mode when the buds drop the first connection`() {
        val dropping = FakeBuds("dropping").apply { dropsOn = Command.MODE_SET }
        val fake = FakeBuds("good").apply { mode = OFF_MODE }
        withService(dropping, fake, rule = RuleSettings(modeOnConnect = ANC_MODE), intent = justConnected()) {
            pass(seconds = 20)
            assertEquals(ANC_MODE, fake.mode)

            // Only once: a later change by hand stays.
            fake.mode = OFF_MODE
            pass(seconds = 60)
            assertEquals(OFF_MODE, fake.mode)
        }
    }

    @Test fun `connects once when the phone reports the same connection twice`() {
        withService(FakeBuds("good"), FakeBuds("spare"), rule = RuleSettings(modeOnConnect = ANC_MODE), intent = justConnected(), starts = 2) {
            pass(seconds = 20)
            assertEquals(1, opened.size)
            assertFalse(opened.single().closed)
        }
    }

    @Test fun `a late second report does not bring the start mode back after the link drops`() {
        val first = FakeBuds("first").apply { mode = OFF_MODE }
        val second = FakeBuds("second").apply { mode = OFF_MODE }
        withService(first, second, rule = RuleSettings(modeOnConnect = ANC_MODE), intent = justConnected()) { service ->
            pass(seconds = 10)
            assertEquals(ANC_MODE, first.mode)
            service.onStartCommand(justConnected(), 0, 2)
            pass(seconds = 10)
            first.close()
            pass(seconds = 20)
            assertEquals(2, opened.size)
            assertEquals(OFF_MODE, second.mode)
        }
    }

    @Test fun `leaves the mode alone when only the app was opened`() {
        val fake = FakeBuds("good").apply { mode = OFF_MODE }
        withService(fake, rule = RuleSettings(modeOnConnect = ANC_MODE)) {
            pass(seconds = 10)
            assertEquals(OFF_MODE, fake.mode)
        }
    }

    @Test fun `each app gets its own equaliser, and a change by hand lasts until another app plays`() {
        val fake = FakeBuds("good").apply { preset = 3 }
        val access = shadowOf(app.getSystemService(NotificationManager::class.java))
        access.setNotificationListenerAccessGranted(MediaApps.component(app), true)
        val rule = RuleSettings(appSounds = mapOf("music" to 7), otherAppsSound = 5)
        withService(fake, rule = rule) {
            media(playing = true)
            plays("music")
            assertEquals(7, fake.preset)

            fake.preset = 3
            plays("music")
            assertEquals(3, fake.preset)

            plays("game")
            assertEquals(5, fake.preset)
        }
    }

    @Test fun `automation settings are kept`() {
        val rule = RuleSettings(modeOnConnect = OFF_MODE, appSounds = mapOf("a.b" to 5, "c" to 7), otherAppsSound = 0, safeVolume = true, safeVolumePercent = 25, speakerGuard = true, warnTimeLeft = true)
        app.hub.updateRule(rule)
        assertEquals(rule, BudsHub(app).rule.value)
        assertTrue(rule.anyOn)
        app.hub.updateRule(RuleSettings())
        assertEquals(RuleSettings(), BudsHub(app).rule.value)
    }

    private val audio get() = app.getSystemService(AudioManager::class.java)
    private var volume
        get() = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        set(value) = audio.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0)
    private val safe = RuleSettings(safeVolume = true)

    @Test fun `turns the volume down once sound goes to the buds`() {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val limit = StartingVolume.limitFor(40, max)
        var onBuds = false
        app.hub.startingVolume.onBuds = { onBuds }
        volume = max
        withService(FakeBuds("good"), rule = safe, intent = justConnected()) { service ->
            // Until then this is the phone's own speaker.
            assertEquals(max, volume)
            onBuds = true
            pass(seconds = 1)
            assertEquals(limit, volume)

            // The phone brings the old one back while it settles.
            volume = max
            pass(seconds = 1)
            assertEquals(limit, volume)

            // A change by hand stays, also when the phone reports the same connection again.
            volume = max - 1
            pass(seconds = 10)
            service.onStartCommand(justConnected(), 0, 2)
            pass(seconds = 10)
            assertEquals(max - 1, volume)

            // A new connection starts low again.
            onBuds = false
            service.onStartCommand(justConnected(), 0, 3)
            pass(seconds = 1)
            onBuds = true
            pass(seconds = 1)
            assertEquals(limit, volume)
        }
    }

    @Test fun `never turns the volume up, and works when the buds don't answer`() {
        app.hub.startingVolume.onBuds = { true }
        volume = 1
        withService(rule = safe, intent = justConnected()) {
            pass(seconds = 10)
            assertEquals(1, volume)
        }
    }

    @Test fun `leaves the volume alone when it is off or only the app was opened`() {
        app.hub.startingVolume.onBuds = { true }
        volume = 10
        withService(FakeBuds("good"), intent = justConnected()) { pass(seconds = 10) }
        withService(FakeBuds("good"), rule = safe) { pass(seconds = 10) }
        assertEquals(10, volume)
    }

    @Test fun `the starting volume is rounded down but never silent`() {
        assertEquals(6, StartingVolume.limitFor(40, 16))
        assertEquals(64, StartingVolume.limitFor(40, 160))
        assertEquals(1, StartingVolume.limitFor(10, 5))
    }

    private fun output(type: Int) = AudioDeviceInfoBuilder.newBuilder().setType(type).build()
    private val budsSound = output(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
    private val guarded = RuleSettings(speakerGuard = true)

    /** Plays through the buds, then runs [test] with a way to make that sound move to another output. */
    private fun soundOnBuds(test: ((Int) -> Unit) -> Unit) {
        var now = AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
        app.hub.speakerGuard.outputs = { listOf(now) }
        shadowOf(audio).addOutputDevice(budsSound, true)
        volume = 9
        test { next ->
            shadowOf(audio).removeOutputDevice(budsSound, true)
            pass(seconds = 1)
            // Until the phone has moved the sound, this is still the volume of the buds.
            assertEquals(9, volume)
            now = next
            pass(seconds = 1)
        }
    }

    @Test fun `the speaker goes silent when the buds leave, and can be turned up again`() = soundOnBuds { moveTo ->
        withService(FakeBuds("good"), rule = guarded) {
            moveTo(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
            assertEquals(0, volume)
            volume = 5
            pass(seconds = 20)
            assertEquals(5, volume)
        }
    }

    @Test fun `other earphones keep their volume when the buds leave`() = soundOnBuds { moveTo ->
        withService(FakeBuds("good"), rule = guarded) {
            moveTo(AudioDeviceInfo.TYPE_WIRED_HEADSET)
            assertEquals(9, volume)
        }
    }

    @Test fun `the speaker is left alone when the guard is off`() = soundOnBuds { moveTo ->
        withService(FakeBuds("good")) {
            moveTo(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
            assertEquals(9, volume)
        }
    }

    @Test fun `the guard outlasts a failed control connection, then stops`() = soundOnBuds { moveTo ->
        withService(rule = guarded) { service ->
            pass(seconds = 120)
            assertFalse(shadowOf(service).isStoppedBySelf)
            moveTo(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
            assertEquals(0, volume)
            assertTrue(shadowOf(service).isStoppedBySelf)
        }
    }

    @Test fun `failed attempts that look like the buds connecting still run out`() {
        withService(rule = guarded, intent = justConnected()) { service ->
            var id = 2
            // Every few seconds, for longer than all the retries take.
            repeat(20) {
                pass(seconds = 4)
                if (!shadowOf(service).isStoppedBySelf) service.onStartCommand(justConnected(), 0, id++)
            }
            pass(seconds = 60)
            assertTrue(shadowOf(service).isStoppedBySelf)
            assertTrue("$id starts", id < 20)
        }
    }

    @Test fun `the buds coming back while only guarding are connected again`() = soundOnBuds { _ ->
        val fake = FakeBuds("back")
        withService(rule = guarded) { service ->
            pass(seconds = 120)
            app.hub.linksFor = { listOf({ fake.also(opened::add) }) }
            service.onStartCommand(justConnected(), 0, 2)
            pass(seconds = 10)
            assertEquals(1, opened.size)
        }
    }

    @Test fun `learns how long the buds last and warns once half an hour before the end`() {
        val fake = FakeBuds("good").apply { leftPercent = 50 }
        withService(fake, rule = RuleSettings(warnTimeLeft = true)) {
            val notes = shadowOf(app.getSystemService(NotificationManager::class.java))
            fun warning() = notes.allNotifications.map { it.extras.getString(Notification.EXTRA_TITLE) }.filter { "Your buds" in it.orEmpty() }
            // The service asks every 5 minutes.
            pass(seconds = 20 * 60)
            assertNull(app.hub.minutesLeft.value)
            fake.leftPercent = 40
            pass(seconds = 40 * 60)
            assertNull(app.hub.minutesLeft.value)
            fake.leftPercent = 30
            pass(seconds = 6 * 60)
            // 40 minutes for each 10%.
            assertEquals(120.0, app.hub.minutesLeft.value!!.toDouble(), 7.0)
            assertEquals(emptyList<String>(), warning())
            fake.leftPercent = 10
            pass(seconds = 30 * 60)
            assertEquals(listOf("Your buds have about 30 min left"), warning())
        }
    }

    private fun justConnected(): Intent {
        AutomationService.start(app, budsJustConnected = true)
        return shadowOf(app).nextStartedService
    }

    /** What the phone reports when an app starts playing. */
    private fun plays(packageName: String) {
        val controller = MediaController(app, MediaSession(app, packageName).sessionToken)
        shadowOf(controller).setPackageName(packageName)
        shadowOf(controller).setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0, 1f).build())
        shadowOf(app.getSystemService(MediaSessionManager::class.java)).apply {
            clearControllers()
            addController(controller)
        }
        pass(seconds = 5)
    }

    private fun withService(
        vararg fakes: FakeBuds,
        rule: RuleSettings = RuleSettings(switchOnPause = true),
        intent: Intent? = null,
        starts: Int = 1,
        test: (AutomationService) -> Unit,
    ) {
        val queue = ArrayDeque(fakes.toList())
        app.hub.linksFor = { queue.removeFirstOrNull()?.also(opened::add)?.let { fake -> listOf({ fake }) } ?: emptyList() }
        app.hub.updateRule(rule)
        val service = Robolectric.buildService(AutomationService::class.java, intent).create()
        repeat(starts) { service.startCommand(0, it + 1) }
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
