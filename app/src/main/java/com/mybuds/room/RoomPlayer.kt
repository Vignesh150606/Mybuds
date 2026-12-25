package com.mybuds.room

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Process
import com.mybuds.automation.isBluetooth

/** Carries sound from the phone's microphone to the buds, on a thread of its own. */
@SuppressLint("MissingPermission") // Checked before the service starts.
class RoomPlayer(
    private val audio: AudioManager,
    private val boost: Int,
    private val onResting: (Boolean) -> Unit,
    /** Called from the sound thread if it can't go on. */
    private val onFailed: (String) -> Unit,
) {
    @Volatile private var running = false
    /** While another app has to be heard, such as the alert for a stop. */
    @Volatile var muted = false
    private var thread: Thread? = null

    fun start() {
        running = true
        thread = Thread(::run, "room").apply { start() }
    }

    fun stop() {
        running = false
        thread?.join(STOP_WAIT_MS)
        thread = null
    }

    private fun run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        var mic: AudioRecord? = null
        var out: AudioTrack? = null
        try {
            val buds = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { isBluetooth(it.type) }
                ?: return onFailed("Connect your buds first.")
            mic = microphone()
            out = output().apply { preferredDevice = buds }
            if (mic.state != AudioRecord.STATE_INITIALIZED || out.state != AudioTrack.STATE_INITIALIZED) {
                return onFailed("The phone didn't let Mybuds use its microphone.")
            }
            carry(mic, out)
        } catch (e: RuntimeException) {
            if (running) onFailed("The phone stopped the sound.")
        } finally {
            mic?.release()
            out?.release()
        }
    }

    private fun carry(mic: AudioRecord, out: AudioTrack) {
        val cleaner = SoundCleaner(RATE, boost)
        val flow = RoomFlow(PIECE_MS)
        val memory = Memory(RATE * RoomFlow.MEMORY_MS / 1000)
        val piece = ShortArray(RATE * PIECE_MS / 1000)
        var written = 0L
        mic.startRecording()
        out.play()
        while (running) {
            val count = mic.read(piece, 0, piece.size)
            if (count < 0) return onFailed("Another app took the microphone.")
            // Through the phone's own speaker this would howl, so it must never get there.
            if (out.routedDevice?.let { !isBluetooth(it.type) } == true) return onFailed("Your buds disconnected.")
            val quiet = cleaner.process(piece, count)
            if (muted) continue
            val waitingMs = ((written - (out.playbackHeadPosition.toLong() and 0xFFFFFFFFL)).coerceAtLeast(0) * 1000 / RATE).toInt()
            val wasResting = flow.resting
            when (flow.next(quiet, waitingMs)) {
                RoomFlow.Step.PLAY -> written += out.write(piece, 0, count, AudioTrack.WRITE_NON_BLOCKING).coerceAtLeast(0)
                RoomFlow.Step.SKIP -> Unit
                RoomFlow.Step.REST -> {
                    if (!wasResting) {
                        // With nothing playing, Bluetooth can rest too.
                        out.pause()
                        out.flush()
                        written = 0
                        onResting(true)
                    }
                    memory.add(piece, count)
                }
                RoomFlow.Step.WAKE -> {
                    memory.add(piece, count)
                    out.play()
                    val kept = memory.take()
                    written += out.write(kept, 0, kept.size, AudioTrack.WRITE_NON_BLOCKING).coerceAtLeast(0)
                    onResting(false)
                }
            }
        }
    }

    private fun microphone(): AudioRecord {
        val format = AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
        val least = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        // The kinds made for calls would use the buds' microphone and drop everything to call quality.
        return AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION).setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(least, RATE * 2 / 5)).build().apply {
                preferredDevice = audio.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
            }
    }

    private fun output(): AudioTrack {
        val format = AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
        return AudioTrack.Builder().setAudioAttributes(SOUND).setAudioFormat(format)
            // Android would otherwise use its slower output, which adds about 40 ms.
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(RATE * 2).build().apply {
                // Otherwise it waits until the whole buffer is full, which it never is.
                setStartThresholdInFrames(RATE * PIECE_MS * 2 / 1000)
            }
    }

    companion object {
        /** Enough for speech, and a sixth of the data of stereo music. */
        private const val RATE = 16_000
        private const val PIECE_MS = 40
        private const val STOP_WAIT_MS = 500L

        /** Uses the media volume without counting as media for the pause automation. Other apps can't record it. */
        val SOUND: AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE).build()
    }
}
