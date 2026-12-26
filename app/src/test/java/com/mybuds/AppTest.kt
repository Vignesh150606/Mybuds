package com.mybuds

import android.Manifest
import android.bluetooth.BluetoothManager
import android.os.Looper
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ActivityScenario
import com.mybuds.protocol.ANC_MODE
import com.mybuds.protocol.Command
import com.mybuds.protocol.TRANSPARENCY_MODE
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import com.mybuds.trip.Spot
import com.mybuds.trip.Stop
import androidx.compose.ui.test.assertIsNotEnabled
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Uses the whole app by its screen, with pretend buds at the other end. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xhdpi")
class AppTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app = RuntimeEnvironment.getApplication() as MybudsApp
    private val fake = FakeBuds("good")
    private lateinit var screen: ActivityScenario<MainActivity>

    @Before fun open() {
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        val adapter = app.getSystemService(BluetoothManager::class.java).adapter
        val buds = adapter.getRemoteDevice("00:11:22:33:44:55")
        shadowOf(adapter).setEnabled(true)
        shadowOf(buds).setName("OnePlus Nord Buds 3")
        shadowOf(adapter).setBondedDevices(setOf(buds))
        app.hub.linksFor = { listOf { fake } }
        app.hub.refreshDevices()
        app.hub.select(PairedDevice("00:11:22:33:44:55", "OnePlus Nord Buds 3"))
        screen = ActivityScenario.launch(MainActivity::class.java)
        tap("Connect now")
        compose.onNodeWithText("Connected").assertIsDisplayed()
    }

    @After fun close() {
        app.hub.disconnect()
        screen.close()
    }

    private fun tap(text: String) {
        compose.onAllNodes(hasText(text) and hasClickAction()).onFirst().performClick()
        compose.waitForIdle()
    }

    private fun scrollTo(text: String) {
        compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(text))
    }

    @Test fun `every tab opens and back returns to the buds`() {
        for ((tab, sign) in listOf("Automations" to "When media pauses", "Sound" to "Equaliser", "Touch" to "Tap twice")) {
            tap(tab)
            compose.onNodeWithText(sign).assertIsDisplayed()
        }
        screen.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Connected").assertIsDisplayed()
    }

    @Test fun `a page opened from automations goes back to automations`() {
        tap("Automations")
        scrollTo("When an app plays")
        tap("When an app plays")
        compose.onNodeWithText("Sound for each app").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("When an app plays").assertExists()
        compose.onAllNodesWithText("Sound for each app").assertCountEquals(0)
    }

    @Test fun `a saved stop is ready to start from the buds page`() {
        app.hub.trips.save(Stop(1, "Home", Spot(12.0, 80.0)))
        scrollTo("Wake me at my stop")
        tap("Wake me at my stop")
        compose.onNodeWithText("Tells you 1 km before").assertIsDisplayed()
        compose.onNodeWithContentDescription("Start trip to Home").assertIsDisplayed()
    }

    @Test fun `the noise mode moves once the buds accept it`() {
        compose.onNode(hasText("ANC") and hasClickAction()).assertIsSelected()
        tap("Transparency")
        // Still where it was, until the buds say otherwise.
        compose.onNode(hasText("ANC") and hasClickAction()).assertIsSelected()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        compose.waitForIdle()
        assertEquals(TRANSPARENCY_MODE, fake.mode)
        compose.onNode(hasText("Transparency") and hasClickAction()).assertIsSelected()
    }

    @Test fun `tapping a drawn bud opens that bud's controls`() {
        compose.onNode(hasText("Right") and hasClickAction()).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Right bud").assertIsSelected()
        compose.onNodeWithText("Left bud").assertIsNotSelected()
        tap("Tap twice")
        tap("Voice assistant")
        assertTrue("2 1 2 3" in fake.touch.map { it.joinToString(" ") })
        assertTrue("1 1 2 6" in fake.touch.map { it.joinToString(" ") })
        compose.onNodeWithText("Voice assistant").assertIsDisplayed()
    }

    @Test fun `an equaliser and a fader reach the buds`() {
        tap("Sound")
        tap("Serenade")
        assertEquals(4, fake.preset)
        tap("Custom1")
        assertEquals(7, fake.preset)
        tap("Edit levels")
        compose.onNodeWithContentDescription("62 Hz").performSemanticsAction(SemanticsActions.SetProgress) { it(6f) }
        compose.waitForIdle()
        assertEquals(6, app.hub.buds.value.settings.customEqs!!.single().bands.first().decibels)
    }

    @Test fun `dragging a fader up raises its band`() {
        tap("Sound")
        tap("Custom1")
        tap("Edit levels")
        val fader = compose.onNodeWithContentDescription("250 Hz").fetchSemanticsNode().boundsInRoot
        assertTrue("Stands upright", fader.height > fader.width)
        compose.onAllNodes(isRoot()).onFirst().performTouchInput {
            down(fader.center)
            repeat(10) { moveBy(Offset(0f, -fader.height / 20)) }
            up()
        }
        compose.waitForIdle()
        assertEquals(6, app.hub.buds.value.settings.customEqs!!.single().bands[1].decibels)
    }

    @Test fun `scrolling over the faders moves the page and not the levels`() {
        tap("Sound")
        tap("Custom1")
        val before = app.hub.buds.value.settings.customEqs
        val sent = fake.received.count { it == Command.CUSTOM_EQ_SET }
        val fader = compose.onNodeWithContentDescription("250 Hz").fetchSemanticsNode().boundsInRoot
        compose.onAllNodes(isRoot()).onFirst().performTouchInput {
            down(fader.center)
            repeat(10) { moveBy(Offset(0f, -fader.height / 10)) }
            up()
        }
        compose.waitForIdle()
        assertEquals(before, app.hub.buds.value.settings.customEqs)
        assertEquals(sent, fake.received.count { it == Command.CUSTOM_EQ_SET })
        val after = compose.onNodeWithContentDescription("250 Hz").fetchSemanticsNode().boundsInRoot
        assertTrue("The page scrolled", after.top < fader.top)
    }

    @Test fun `before buds are chosen the drawing opens nothing`() {
        app.hub.select(null)
        compose.waitForIdle()
        compose.onNodeWithText("Choose your buds").assertIsDisplayed()
        compose.onNodeWithContentDescription("Left bud").assertIsNotEnabled()
    }

    @Test fun `the find sound asks first and stops when the page is left`() {
        scrollTo("Find my buds")
        tap("Find my buds")
        tap("Play sound")
        assertFalse(fake.finding)
        tap("Both are out, play it")
        assertTrue(fake.finding)
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        assertFalse(fake.finding)
    }

    @Test fun `someone new gets three suggestions, until they are done`() {
        compose.onNodeWithText("Start with these").assertExists()
        scrollTo("Start at a safe volume")
        tap("Start at a safe volume")
        assertTrue(app.hub.rule.value.safeVolume)
        // Still there, so a second one can be turned on.
        scrollTo("Done")
        tap("Done")
        compose.onAllNodesWithText("Start with these").assertCountEquals(0)
        screen.recreate()
        compose.onAllNodesWithText("Start with these").assertCountEquals(0)
    }

    @Test fun `pause settings open from their row, and the switch works on its own`() {
        tap("Automations")
        compose.onNodeWithContentDescription("When media pauses").performClick()
        assertTrue(app.hub.rule.value.switchOnPause)
        tap("When media pauses")
        compose.onNodeWithText("Go back when it resumes").assertIsDisplayed()
        tap("Choose apps")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Go back when it resumes").assertIsDisplayed()
    }

    @Test fun `settings pages go back to settings`() {
        compose.onNodeWithContentDescription("Settings").performClick()
        tap("Dual connection")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Use different buds").assertIsDisplayed()
    }

    @Test fun `a tab keeps its place`() {
        tap("Automations")
        compose.onAllNodes(hasScrollToNodeAction()).onFirst().performTouchInput { swipeUp() }
        compose.onNodeWithText("Silence the phone's speaker").assertIsDisplayed()
        tap("Sound")
        tap("Automations")
        compose.onNodeWithText("Silence the phone's speaker").assertIsDisplayed()
        assertEquals(ANC_MODE, fake.mode)
    }
}
