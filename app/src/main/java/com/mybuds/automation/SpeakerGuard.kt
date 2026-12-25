package com.mybuds.automation

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Turns media on the phone's own speaker to zero once after the buds disconnect.
 * Android keeps a volume for each output, so this waits until sound has moved to the speaker.
 * Before that it would change the volume of the buds.
 */
class SpeakerGuard(private val audio: AudioManager, private val log: (String) -> Unit) {
    /** Replaced in tests, which have no speaker. */
    internal var outputs: () -> List<Int> = audio::mediaOutputs

    suspend fun silence() {
        val moved = withTimeoutOrNull(MOVE_WAIT_MS) {
            while (outputs().let { it.isEmpty() || it.any(::isBluetooth) }) delay(CHECK_MS)
        }
        if (moved == null) return log("Speaker guard: sound is still on Bluetooth")
        if (SPEAKERS.none { it in outputs() }) return log("Speaker guard: sound went to other earphones")
        val before = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        log("Speaker guard: speaker $before to 0")
        audio.setMediaVolume(0) { log("Speaker guard refused: $it") }
    }

    private companion object {
        const val MOVE_WAIT_MS = 5_000L
        const val CHECK_MS = 50L
        val SPEAKERS = listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE)
    }
}

/** The kinds of output that music and videos play on right now. */
internal fun AudioManager.mediaOutputs(): List<Int> =
    getAudioDevicesForAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()).map { it.type }

internal fun isBluetooth(type: Int) = type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || type == AudioDeviceInfo.TYPE_BLE_HEADSET

/** Do Not Disturb can block a volume change. */
internal fun AudioManager.setMediaVolume(volume: Int, onRefused: (String?) -> Unit) {
    try {
        setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0)
    } catch (e: SecurityException) {
        onRefused(e.message)
    }
}

/** Whether this is the sound output of the buds at [address]. Newer Androids hide the first part of an address. */
internal fun AudioDeviceInfo.isBuds(address: String?): Boolean {
    if (!isBluetooth(type)) return false
    val own = this.address.orEmpty()
    return own.isEmpty() || address == null || own.takeLast(5).equals(address.takeLast(5), ignoreCase = true)
}
