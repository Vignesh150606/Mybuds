package com.mybuds.room

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow

/** Makes far voices easier to hear: takes out the room's own noise, raises quiet speech and holds back sudden loud sounds. */
class SoundCleaner(rate: Int, boost: Int) {
    private val maxGain = 10f.pow(boost * DB_PER_STEP / 20f)
    private val reducer = NoiseReducer(rate)
    private var hold = 1f
    private val release = exp(-1f / (rate * RELEASE_S))
    /** How loud the voice has been lately. */
    private var voice = 0f

    /** Changes [sound] in place. True if it is only the quiet of the room. */
    fun process(sound: ShortArray, count: Int): Boolean {
        for (i in 0 until count) {
            val x = reducer.next(sound[i] / FULL)
            // Turned down at once by a peak, and let go slowly.
            hold = maxOf(abs(x), hold * release, CEILING)
            sound[i] = (x * CEILING / hold * FULL).toInt().toShort()
        }
        if (reducer.speech > SPEECH) {
            voice = if (reducer.level > voice) voice + (reducer.level - voice) * 0.3f else voice + (reducer.level - voice) * 0.03f
            reducer.boost = (TARGET / voice).coerceIn(1f, maxGain)
        }
        // Playing nothing cuts a voice off, so that needs far less doubt than not raising it.
        return reducer.speech < NOBODY
    }

    companion object {
        /** No sample is ever louder than this, out of 1. */
        const val CEILING = 0.5f
        private const val FULL = 32_768f
        private const val DB_PER_STEP = 3f
        private const val TARGET = 0.12f
        private const val RELEASE_S = 0.15f
        /** A fan alone stays under 0.05, and faint speech over it reaches 0.5. */
        private const val SPEECH = 0.12f
        private const val NOBODY = 0.06f
    }
}

/**
 * Decides what to do with each piece of sound, so that the delay stays short and silence costs little.
 *
 * Sound that waits to be played is heard late. It is caught up by leaving out pieces of silence,
 * and only if there is far too much waiting by leaving out speech.
 */
class RoomFlow(private val pieceMs: Int) {
    enum class Step { PLAY, SKIP, REST, WAKE }

    private var quietMs = 0
    var resting = false
        private set

    fun next(quiet: Boolean, waitingMs: Int): Step {
        quietMs = if (quiet) quietMs + pieceMs else 0
        if (resting) {
            if (quiet) return Step.REST
            resting = false
            return Step.WAKE
        }
        return when {
            quietMs >= REST_AFTER_MS -> {
                resting = true
                Step.REST
            }
            waitingMs > MOST_WAITING_MS || quiet && waitingMs > ENOUGH_WAITING_MS -> Step.SKIP
            else -> Step.PLAY
        }
    }

    companion object {
        /** Kept while resting, so the first word is heard whole. */
        const val MEMORY_MS = 500
        const val MOST_WAITING_MS = 700
        private const val ENOUGH_WAITING_MS = 120
        private const val REST_AFTER_MS = 15_000
    }
}

/** Remembers the last [size] samples. */
class Memory(private val size: Int) {
    private val samples = ShortArray(size)
    private var at = 0
    private var filled = 0

    fun add(sound: ShortArray, count: Int) {
        for (i in 0 until count) {
            samples[at] = sound[i]
            at = (at + 1) % size
        }
        filled = minOf(size, filled + count)
    }

    /** Oldest first, and empty afterwards. */
    fun take(): ShortArray {
        val start = (at - filled + size) % size
        return ShortArray(filled) { samples[(start + it) % size] }.also { filled = 0 }
    }
}
