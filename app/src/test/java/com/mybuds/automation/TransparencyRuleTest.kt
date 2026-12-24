package com.mybuds.automation

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TransparencyRuleTest {
    private var mode: Int? = ANC
    private var ignored = false
    private val sent = ArrayList<Int>()

    @Test fun `pause switches to transparency after the delay, resume restores`() = runTest {
        val rule = playingRule()
        rule.onPlaybackChanged(false)
        advanceTimeBy(1_999)
        assertEquals(emptyList<Int>(), sent)
        advanceUntilIdle()
        assertEquals(listOf(TRANSPARENCY), sent)
        rule.onPlaybackChanged(true)
        advanceUntilIdle()
        assertEquals(listOf(TRANSPARENCY, ANC), sent)
    }

    @Test fun `a short gap between tracks does nothing`() = runTest {
        val rule = playingRule()
        rule.onPlaybackChanged(false)
        advanceTimeBy(1_000)
        rule.onPlaybackChanged(true)
        advanceUntilIdle()
        assertEquals(emptyList<Int>(), sent)
    }

    @Test fun `a mode picked by hand while paused is kept`() = runTest {
        val rule = playingRule()
        rule.onPlaybackChanged(false)
        advanceUntilIdle()
        mode = OFF
        rule.onPlaybackChanged(true)
        advanceUntilIdle()
        assertEquals(listOf(TRANSPARENCY), sent)
    }

    @Test fun `a quick resume and pause doesn't lose the mode to go back to`() = runTest {
        val rule = playingRule()
        rule.onPlaybackChanged(false)
        advanceUntilIdle()
        rule.onPlaybackChanged(true)
        rule.onPlaybackChanged(false)
        advanceUntilIdle()
        rule.onPlaybackChanged(true)
        advanceUntilIdle()
        assertEquals(listOf(TRANSPARENCY, ANC, TRANSPARENCY, ANC), sent)
    }

    @Test fun `already in transparency means nothing to do or undo`() = runTest {
        mode = TRANSPARENCY
        val rule = playingRule()
        rule.onPlaybackChanged(false)
        advanceUntilIdle()
        rule.onPlaybackChanged(true)
        advanceUntilIdle()
        assertEquals(emptyList<Int>(), sent)
    }

    @Test fun `with the mode unknown it still switches, but can't go back`() = runTest {
        mode = null
        val rule = playingRule()
        rule.onPlaybackChanged(false)
        advanceUntilIdle()
        rule.onPlaybackChanged(true)
        advanceUntilIdle()
        assertEquals(listOf(TRANSPARENCY), sent)
    }

    @Test fun `each half can be turned off`() = runTest {
        val rule = playingRule()
        rule.update(RuleSettings(switchOnPause = true, restoreOnResume = false))
        rule.onPlaybackChanged(false)
        advanceUntilIdle()
        rule.onPlaybackChanged(true)
        advanceUntilIdle()
        assertEquals(listOf(TRANSPARENCY), sent)

        mode = ANC
        rule.update(RuleSettings(switchOnPause = false))
        rule.onPlaybackChanged(false)
        advanceUntilIdle()
        assertEquals(listOf(TRANSPARENCY), sent)
    }

    @Test fun `disconnecting cancels a pending switch`() = runTest {
        val rule = playingRule()
        rule.onPlaybackChanged(false)
        rule.onDisconnected()
        advanceUntilIdle()
        assertEquals(emptyList<Int>(), sent)
    }

    @Test fun `resuming while disconnected restores on reconnect`() = runTest {
        val rule = playingRule()
        rule.onPlaybackChanged(false)
        advanceUntilIdle()
        rule.onDisconnected()
        rule.onPlaybackChanged(true)
        advanceUntilIdle()
        assertEquals(listOf(TRANSPARENCY), sent)
        rule.onConnected()
        advanceUntilIdle()
        assertEquals(listOf(TRANSPARENCY, ANC), sent)
    }

    @Test fun `a mode picked by hand while paused survives a reconnect`() = runTest {
        val rule = playingRule()
        rule.onPlaybackChanged(false)
        advanceUntilIdle()
        mode = OFF
        rule.onDisconnected()
        rule.onConnected()
        advanceUntilIdle()
        assertEquals(listOf(TRANSPARENCY), sent)
        assertEquals(OFF, mode)
    }

    @Test fun `a mode owed from last time respects the setting`() = runTest {
        mode = TRANSPARENCY
        var saved: Int? = ANC
        val rule = TransparencyRule(this, TRANSPARENCY, { mode }, { sent += it; true }, savedMode = saved, saveMode = { saved = it })
        rule.update(RuleSettings(switchOnPause = true, restoreOnResume = false))
        rule.onConnected()
        advanceUntilIdle()
        assertEquals(emptyList<Int>(), sent)
        assertEquals(null, saved)
    }

    @Test fun `a call switches at once and goes back after`() = runTest {
        val rule = playingRule()
        rule.onCallChanged(true)
        runCurrent()
        assertEquals(listOf(TRANSPARENCY), sent)
        rule.onCallChanged(false)
        runCurrent()
        assertEquals(listOf(TRANSPARENCY, ANC), sent)
    }

    @Test fun `ending a call while media is still paused stays in transparency`() = runTest {
        val rule = playingRule()
        rule.onPlaybackChanged(false)
        rule.onCallChanged(true)
        advanceUntilIdle()
        rule.onCallChanged(false)
        advanceUntilIdle()
        assertEquals(listOf(TRANSPARENCY), sent)
        rule.onPlaybackChanged(true)
        advanceUntilIdle()
        assertEquals(listOf(TRANSPARENCY, ANC), sent)
    }

    @Test fun `calls are left alone when that is off`() = runTest {
        val rule = playingRule()
        rule.update(RuleSettings(switchOnPause = true))
        rule.onCallChanged(true)
        advanceUntilIdle()
        assertEquals(emptyList<Int>(), sent)
    }

    @Test fun `pauses from ignored apps do nothing`() = runTest {
        ignored = true
        playingRule().onPlaybackChanged(false)
        advanceUntilIdle()
        assertEquals(emptyList<Int>(), sent)
    }

    private fun TestScope.playingRule() =
        TransparencyRule(this, TRANSPARENCY, { mode }, { sent += it; mode = it; true }, { ignored }).also {
            it.update(RuleSettings(switchOnPause = true, duringCalls = true))
            it.onConnected()
            it.onPlaybackChanged(true)
        }

    private companion object {
        const val OFF = 1
        const val TRANSPARENCY = 2
        const val ANC = 8
    }
}
