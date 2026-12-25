package com.mybuds.room

import android.Manifest
import android.app.Notification
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Looper
import com.mybuds.BudsSession
import com.mybuds.Connection
import com.mybuds.FakeBuds
import com.mybuds.MybudsApp
import com.mybuds.protocol.Gesture
import com.mybuds.protocol.TouchAction
import kotlinx.coroutines.MainScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import org.robolectric.shadows.AudioDeviceInfoBuilder
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RoomTest {
    private val app = RuntimeEnvironment.getApplication() as MybudsApp
    private val room get() = app.hub.room
    private val audio = app.getSystemService(AudioManager::class.java)
    private val buds = AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP).build()

    @Before fun allow() = shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)

    private fun pass(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))

    private fun listening(test: (RoomListenerService) -> Unit) {
        shadowOf(audio).addOutputDevice(buds, true)
        val service = Robolectric.buildService(RoomListenerService::class.java, Intent()).create().startCommand(0, 1)
        try {
            assertTrue(room.state.value.listening)
            test(service.get())
        } finally {
            service.destroy()
        }
        assertFalse(room.state.value.listening)
    }

    @Test fun `shows a notification that can stop it`() = listening {
        val shown = shadowOf(it).lastForegroundNotification
        assertEquals("Room Listener is on", shown.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("Stop", shown.actions.single().title)
        it.onStartCommand(Intent(RoomListenerService.STOP), 0, 2)
        assertTrue(shadowOf(it).isStoppedBySelf)
    }

    @Test fun `never starts without buds`() {
        val service = Robolectric.buildService(RoomListenerService::class.java, Intent()).create().startCommand(0, 1)
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
        service.destroy()
        assertEquals("Connect your buds first.", room.state.value.problem)
    }

    @Test fun `stops when the sound is about to leave the buds`() {
        listening {
            app.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
            pass(0)
            assertTrue(shadowOf(it).isStoppedBySelf)
        }
        assertEquals("Your buds disconnected.", room.state.value.problem)
    }

    @Test fun `stops by itself after the chosen time`() {
        room.update(RoomSettings(stopAfterMinutes = 30))
        listening {
            // Robolectric has no real microphone, so only the clock is under test here.
            pass(30 * 60 + 1)
            assertTrue(shadowOf(it).isStoppedBySelf)
        }
    }

    @Test fun `settings are kept`() {
        val changed = RoomSettings(boost = 9, stopAfterMinutes = 120, useAnc = false, tapShortcut = true)
        room.update(changed)
        assertEquals(changed, Room(app.getSharedPreferences("mybuds", Context.MODE_PRIVATE)).settings.value)
    }

    @Test fun `the shortcut sets both buds and puts back what each did before`() {
        val fake = FakeBuds("good").apply { set(2, TouchAction.NEXT) }
        val session = connect(fake)
        assertFalse(Room.tapsSet(session.state.value.settings.touch))

        assertTrue(room.setTapShortcut(true, session))
        pass(5)
        assertTrue(Room.tapsSet(session.state.value.settings.touch))
        // Asking twice must not forget what was there.
        room.setTapShortcut(true, session)
        pass(5)

        room.setTapShortcut(false, session)
        pass(5)
        assertEquals(listOf(TouchAction.PREVIOUS, TouchAction.NEXT), triple(fake))
        assertFalse(room.settings.value.tapShortcut)
    }

    @Test fun `a tap changed by hand meanwhile is left alone`() {
        val fake = FakeBuds("good")
        val session = connect(fake)
        room.setTapShortcut(true, session)
        pass(5)
        session.setTouch(session.state.value.settings.touch!!.first { it.bud == 1 && it.gesture == Gesture.TRIPLE_TAP }.copy(action = TouchAction.NEXT))
        pass(5)
        assertFalse(Room.tapsSet(session.state.value.settings.touch))
        room.setTapShortcut(false, session)
        pass(5)
        assertEquals(listOf(TouchAction.NEXT, TouchAction.PREVIOUS), triple(fake))
    }

    @Test fun `the shortcut can't be set without the buds`() {
        assertFalse(room.setTapShortcut(true, app.hub.session))
        assertFalse(room.settings.value.tapShortcut)
    }

    @Test fun `the assistant's place is only taken while the shortcut is on`() {
        fun answers() = app.packageManager.queryIntentActivities(TapActivity.request(), PackageManager.MATCH_DEFAULT_ONLY)
            .any { it.activityInfo.name == TapActivity::class.java.name }
        assertFalse(answers())
        TapActivity.setEnabled(app, true)
        assertTrue(answers())
        TapActivity.setEnabled(app, false)
        assertFalse(answers())
    }

    @Test fun `three taps start it, and three more stop it`() {
        Robolectric.buildActivity(TapActivity::class.java).setup()
        assertEquals(RoomListenerService::class.java.name, shadowOf(app).nextStartedService.component!!.className)
        room.show(RoomState(listening = true))
        Robolectric.buildActivity(TapActivity::class.java).setup().get().also { assertTrue(it.isFinishing) }
        assertNull(shadowOf(app).nextStartedService)
        assertEquals(RoomListenerService::class.java.name, shadowOf(app).nextStoppedService.component!!.className)
    }

    private fun FakeBuds.set(bud: Int, action: Int) {
        val at = touch.indexOfFirst { it[0].toInt() == bud && it[2].toInt() == Gesture.TRIPLE_TAP }
        touch[at] = touch[at].dropLast(1) + action.toByte()
    }

    private fun triple(fake: FakeBuds) = fake.touch.filter { it[2].toInt() == Gesture.TRIPLE_TAP }.map { it[3].toInt() }

    private fun connect(fake: FakeBuds): BudsSession {
        val session = BudsSession(MainScope()) {}
        session.connect(listOf({ fake }))
        pass(5)
        assertTrue(session.state.value.connection is Connection.Ready)
        session.readTouch()
        pass(5)
        return session
    }
}
