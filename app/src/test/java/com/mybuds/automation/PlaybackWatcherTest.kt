package com.mybuds.automation

import android.media.AudioAttributes
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackWatcherTest {
    @Test fun `media and unlabelled players count`() {
        assertTrue(PlaybackWatcher.isMedia(AudioAttributes.USAGE_MEDIA))
        assertTrue(PlaybackWatcher.isMedia(AudioAttributes.USAGE_UNKNOWN))
    }

    @Test fun `alerts, calls, navigation and games do not`() {
        listOf(
            AudioAttributes.USAGE_NOTIFICATION, AudioAttributes.USAGE_ALARM, AudioAttributes.USAGE_VOICE_COMMUNICATION,
            AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE, AudioAttributes.USAGE_GAME,
        ).forEach { assertFalse("usage $it", PlaybackWatcher.isMedia(it)) }
    }
}
