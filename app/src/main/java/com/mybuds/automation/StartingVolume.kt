package com.mybuds.automation

import android.media.AudioManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Turns media down once each time the buds connect, and never up.
 * Android keeps a volume for each output, so this waits until sound really goes to the buds.
 * Before that it would change the phone's own speaker.
 */
class StartingVolume(private val audio: AudioManager, private val log: (String) -> Unit) {
    /** Replaced in tests, which have no Bluetooth. */
    internal var onBuds: () -> Boolean = { audio.mediaOutputs().any(::isBluetooth) }

    /** The phone can report one connection several times, so this lasts until sound leaves the buds. */
    private var done = false

    fun onLinkLost() {
        if (!onBuds()) done = false
    }

    suspend fun apply(percent: Int) {
        onLinkLost()
        if (done) return
        withTimeoutOrNull(ROUTE_WAIT_MS) { while (!onBuds()) delay(CHECK_MS) } ?: return log("Starting volume: no sound on the buds yet")
        done = true
        if (audio.isVolumeFixed) return
        val limit = limitFor(percent, audio.getStreamMaxVolume(STREAM))
        val before = audio.getStreamVolume(STREAM)
        if (before <= limit) return log("Starting volume: already at $before, limit $limit")
        log("Starting volume: $before to $limit")
        set(limit)
        // The phone and the buds agree on a volume just after connecting, which can bring the old one back.
        // Only that exact jump is undone, so a change made by hand stays.
        repeat(WATCH_CHECKS) {
            delay(CHECK_MS)
            if (audio.getStreamVolume(STREAM) == before) {
                log("Starting volume: the old one came back, set again")
                return set(limit)
            }
        }
    }

    private fun set(volume: Int) = audio.setMediaVolume(volume) { log("Starting volume refused: $it") }

    companion object {
        /** In steps of 5. */
        val PERCENTS = 10..60
        const val AWAKE_MS = 25_000L
        private const val STREAM = AudioManager.STREAM_MUSIC
        private const val ROUTE_WAIT_MS = 20_000L
        private const val CHECK_MS = 100L
        private const val WATCH_CHECKS = 30

        /** Rounded down so it is never louder than chosen, but never silent. */
        fun limitFor(percent: Int, max: Int) = (max * percent / 100).coerceAtLeast(1)
    }
}
