package com.mybuds.automation

import android.content.Context
import android.media.AudioManager

/** Reports phone and internet calls from the phone's audio mode. Needs no permission. */
class CallWatcher(private val context: Context, private val onChange: (inCall: Boolean) -> Unit) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val listener = AudioManager.OnModeChangedListener { onChange(isCall(it)) }

    fun start() {
        audio.addOnModeChangedListener(context.mainExecutor, listener)
        onChange(isCall(audio.mode))
    }

    fun stop() = audio.removeOnModeChangedListener(listener)

    companion object {
        /** Ringing isn't a call yet. */
        fun isCall(mode: Int) = mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION
    }
}
