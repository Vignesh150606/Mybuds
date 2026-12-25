package com.mybuds.trip

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.KeyEvent
import com.mybuds.Connection
import com.mybuds.automation.mediaOutputs
import com.mybuds.automation.setMediaVolume
import com.mybuds.hub
import com.mybuds.protocol.TRANSPARENCY_MODE
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Gets someone's attention through the buds, and through the phone if the buds are away. */
class StopAlert(private val context: Context) {
    private val hub = context.hub
    private val audio = context.getSystemService(AudioManager::class.java)
    private val voiceReady = CompletableDeferred<Boolean>()
    // Made early, because it can take seconds to start.
    private val voice = TextToSpeech(context) { voiceReady.complete(it == TextToSpeech.SUCCESS) }
    private var spoken = CompletableDeferred<Unit>()
    private var focus: AudioFocusRequest? = null
    private var quietVolume: Int? = null

    init {
        voice.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) = Unit
            override fun onDone(id: String?) { spoken.complete(Unit) }
            @Deprecated("Needed by the base class") override fun onError(id: String?) { spoken.complete(Unit) }
        })
    }

    /** Stops the music for good, so it doesn't start again when the voice ends. */
    fun pauseMedia() {
        if (!audio.isMusicActive) return
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            audio.dispatchMediaKeyEvent(KeyEvent(action, KeyEvent.KEYCODE_MEDIA_PAUSE))
        }
    }

    /** Never waited for by the voice, because the buds can take long to answer or not answer at all. */
    suspend fun openUpBuds() {
        if (!hub.headphonesInUse || !hub.hasDevice) return
        // Lets the pause automation go first, so it remembers the mode to go back to.
        if (hub.rule.value.switchOnPause) delay(hub.rule.value.pauseDelayMs + PAUSE_RULE_MS)
        val connected = hub.buds.value.connection is Connection.Ready
        if (!connected) {
            hub.connect()
            withTimeoutOrNull(CONNECT_MS) { hub.buds.first { it.connection is Connection.Ready } } ?: return
        }
        if (hub.buds.value.reportedMode != TRANSPARENCY_MODE) hub.setMode(TRANSPARENCY_MODE)
        if (!connected && !hub.rule.value.anyOn) hub.disconnect()
    }

    suspend fun say(text: String) {
        vibrate()
        val inEars = audio.mediaOutputs().any { it !in SPEAKERS }
        // Guidance isn't media, so the pause automation doesn't take it for music starting again.
        // On the phone's own speaker the alarm volume is used, because media may be silent there.
        val sound = AudioAttributes.Builder()
            .setUsage(if (inEars) AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE else AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        if (focus == null) {
            focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(sound).build()
                .also(audio::requestAudioFocus)
        }
        if (inEars) loudEnough()
        val ready = withTimeoutOrNull(VOICE_START_MS) { voiceReady.await() } == true
        spoken = CompletableDeferred()
        voice.setAudioAttributes(sound)
        if (ready && voice.speak(text, TextToSpeech.QUEUE_FLUSH, null, "stop") == TextToSpeech.SUCCESS) {
            withTimeoutOrNull(SPEAK_MS) { spoken.await() }
        } else {
            hub.log("Trip: no voice on this phone, so it beeped")
            beep(if (inEars) AudioManager.STREAM_MUSIC else AudioManager.STREAM_ALARM)
        }
    }

    private suspend fun beep(stream: Int) {
        val tone = ToneGenerator(stream, 80)
        try {
            tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 1_000)
            delay(1_000)
        } finally {
            tone.release()
        }
    }

    private fun vibrate() {
        val attributes = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM)
        val buzz = VibrationEffect.createWaveform(longArrayOf(0, 500, 200, 500, 200, 800), -1)
        context.getSystemService(VibratorManager::class.java).defaultVibrator.vibrate(buzz, attributes)
    }

    /** Someone asleep with quiet music wouldn't hear a quiet voice. */
    private fun loudEnough() {
        if (quietVolume != null || audio.isVolumeFixed) return
        val now = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val enough = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) * ENOUGH_PERCENT / 100
        if (now >= enough) return
        quietVolume = now
        audio.setMediaVolume(enough) { hub.log("Trip: volume refused") }
    }

    /** Gives the sound back to other apps, at the volume it had. */
    fun finish() {
        voice.stop()
        context.getSystemService(VibratorManager::class.java).cancel()
        focus?.let(audio::abandonAudioFocusRequest)
        focus = null
        quietVolume?.let { old -> audio.setMediaVolume(old) { hub.log("Trip: volume refused") } }
        quietVolume = null
    }

    fun close() {
        finish()
        voice.shutdown()
    }

    private companion object {
        val SPEAKERS = listOf(
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
        )
        const val ENOUGH_PERCENT = 40
        const val PAUSE_RULE_MS = 2_000L
        const val CONNECT_MS = 15_000L
        const val VOICE_START_MS = 4_000L
        const val SPEAK_MS = 15_000L
    }
}
