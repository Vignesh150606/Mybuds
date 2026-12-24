package com.mybuds.automation

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.Looper

/**
 * Reports when any app starts or stops playing media.
 *
 * Android only lists players that are currently running, so a paused one simply disappears.
 * This needs no permission and doesn't reveal which app is playing, or what.
 */
class PlaybackWatcher(context: Context, private val onChange: (playing: Boolean) -> Unit) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val callback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: List<AudioPlaybackConfiguration>) = report(configs)
    }

    fun start() {
        audio.registerAudioPlaybackCallback(callback, Handler(Looper.getMainLooper()))
        report(audio.activePlaybackConfigurations)
    }

    fun stop() = audio.unregisterAudioPlaybackCallback(callback)

    private fun report(configs: List<AudioPlaybackConfiguration>) =
        onChange(configs.any { isMedia(it.audioAttributes.usage) })

    companion object {
        /** Some players never say what they are for. Alerts, calls and navigation always do. */
        fun isMedia(usage: Int) = usage == AudioAttributes.USAGE_MEDIA || usage == AudioAttributes.USAGE_UNKNOWN
    }
}
