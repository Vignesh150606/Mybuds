package com.mybuds.room

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Takes the steady noise of a room, such as a fan, out of the sound.
 *
 * It splits the sound into narrow bands. A voice comes and goes in a band while a fan never stops, so the quietest a
 * band has been lately is its noise. Bands that hold little more than that are turned down.
 * Raising the voice happens here too, and only in the bands that hold it, or the noise left over would be raised with it.
 * Adds [DELAY] samples of delay, 40 ms at 16,000 a second.
 */
class NoiseReducer(rate: Int) {
    private val window = FloatArray(FRAME) { sin(PI * (it + 0.5) / FRAME).toFloat() }
    private val waiting = FloatArray(FRAME)
    private val out = FloatArray(FRAME)
    private val ready = FloatArray(HOP)
    private var at = 0
    private val re = FloatArray(SIZE)
    private val im = FloatArray(SIZE)
    private val fft = Fft(SIZE)

    private val smooth = FloatArray(BANDS)
    private val noise = FloatArray(BANDS)
    private val lowest = Array(PARTS) { FloatArray(BANDS) { Float.MAX_VALUE } }
    private val before = FloatArray(BANDS) { Float.MAX_VALUE }
    private val kept = FloatArray(BANDS)
    private val gain = FloatArray(BANDS) { 1f }
    private val evened = FloatArray(BANDS)
    private var frames = 0
    private val voice = (VOICE_FROM * SIZE / rate)..(VOICE_TO * SIZE / rate)
    private val lowCut = LOW_CUT * SIZE / rate

    /** How much bands with a voice are raised. */
    var boost = 1f

    /** How loud the cleaned sound is before it is raised. */
    var level = 0f
        private set
    private var open = LEAST_OPEN
    private var spoken = 0
    private var hold = 0

    /** How far the voice bands stand out from the noise now: about 0 for the room alone. */
    var speech = 0f
        private set

    fun next(sample: Float): Float {
        val cleaned = ready[at]
        waiting[FRAME - HOP + at] = sample
        if (++at == HOP) {
            at = 0
            frame()
        }
        return cleaned
    }

    private fun frame() {
        re.fill(0f)
        im.fill(0f)
        for (i in 0 until FRAME) re[i] = waiting[i] * window[i]
        waiting.copyInto(waiting, 0, HOP, FRAME)
        fft.run(re, im)
        learn()
        decide()
        for (k in 0 until BANDS) {
            re[k] *= evened[k]
            im[k] *= evened[k]
            if (k in 1 until SIZE / 2) {
                re[SIZE - k] = re[k]
                im[SIZE - k] = -im[k]
            }
        }
        // Forward again on the mirrored numbers is the way back.
        for (i in 0 until SIZE) im[i] = -im[i]
        fft.run(re, im)
        for (i in 0 until FRAME) out[i] += re[i] / SIZE * window[i]
        out.copyInto(ready, 0, 0, HOP)
        out.copyInto(out, 0, HOP, FRAME)
        out.fill(0f, FRAME - HOP, FRAME)
    }

    private fun learn() {
        val part = frames / PART_FRAMES % PARTS
        if (frames % PART_FRAMES == 0) {
            lowest[part].fill(Float.MAX_VALUE)
            // The other parts are finished, so they need comparing only once.
            for (k in 0 until BANDS) before[k] = lowest.minOf { it[k] }
        }
        for (k in 0 until BANDS) {
            val power = re[k] * re[k] + im[k] * im[k] + TINY
            smooth[k] = if (frames < 2) power else SMOOTH * smooth[k] + (1 - SMOOTH) * power
            // The microphone fades in, which must not be taken for a silent room.
            if (frames >= SETTLE) lowest[part][k] = minOf(lowest[part][k], smooth[k])
            val least = minOf(before[k], lowest[part][k])
            noise[k] = if (least == Float.MAX_VALUE) smooth[k] else least * BIAS
        }
        frames++
    }

    private fun decide() {
        var over = 0f
        for (k in 0 until BANDS) {
            val above = (re[k] * re[k] + im[k] * im[k]) / noise[k]
            // Mostly what it was a moment ago, or single bands would flicker and chirp.
            val voiced = STEADY * kept[k] + (1 - STEADY) * maxOf(above - 1, 0f)
            gain[k] = if (k < lowCut) LEAST else maxOf(voiced / (1 + voiced), LEAST)
            kept[k] = gain[k] * gain[k] * above
            if (k in voice) over += minOf(voiced, 20f)
        }
        speech = over / (voice.last - voice.first + 1)
        // A click is over in a frame or two. Only what lasts longer opens the way.
        spoken = if (speech > SPEECH) spoken + 1 else 0
        // Kept open from one syllable to the next.
        if (spoken >= LASTS) hold = HOLD else if (hold > 0) hold--
        open += if (hold > 0) (1 - open) * 0.5f else (LEAST_OPEN - open) * 0.08f
        var energy = 0f
        for (k in 0 until BANDS) {
            val a = gain[maxOf(k - 1, 0)]
            val b = gain[minOf(k + 1, BANDS - 1)]
            val even = (a + 2 * gain[k] + b) / 4
            energy += even * even * (re[k] * re[k] + im[k] * im[k])
            // From 0 where there is only noise, to 1 where a voice stands out.
            val sure = ((even - 0.25f) / 0.4f).coerceIn(0f, 1f)
            evened[k] = even * open * (1 + (boost - 1) * sure)
        }
        level = sqrt(4 * energy / SIZE / FRAME)
    }

    companion object {
        private const val HOP = 320
        private const val FRAME = 2 * HOP
        const val DELAY = FRAME
        private const val SIZE = 1024
        private const val BANDS = SIZE / 2 + 1
        private const val SMOOTH = 0.85f
        private const val STEADY = 0.96f
        /** The quietest moment of a noise is below its average by about this much. */
        private const val BIAS = 2.2f
        /** Bands of only noise are turned down to this, about 24 dB. Fully off sounds broken. */
        private const val LEAST = 0.06f
        /** The quietest is looked for in the last 2 seconds or so, longer than a voice goes without a breath. */
        private const val PARTS = 5
        private const val PART_FRAMES = 25
        private const val SETTLE = 5
        private const val TINY = 1e-9f
        /** Fans hum below this, and a voice is understood without it. */
        private const val LOW_CUT = 220
        private const val SPEECH = 0.12f
        private const val LASTS = 3
        private const val HOLD = 15
        /** With nobody speaking everything goes down by another 10 dB. */
        private const val LEAST_OPEN = 0.3f
        private const val VOICE_FROM = 250
        private const val VOICE_TO = 3_500
    }
}

/** A plain in-place Fourier transform. [size] is a power of two. */
internal class Fft(private val size: Int) {
    private val cosines = FloatArray(size / 2) { cos(2 * PI * it / size).toFloat() }
    private val sines = FloatArray(size / 2) { -sin(2 * PI * it / size).toFloat() }

    fun run(re: FloatArray, im: FloatArray) {
        var j = 0
        for (i in 1 until size) {
            var bit = size shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j or bit
            if (i < j) {
                re[i] = re[j].also { re[j] = re[i] }
                im[i] = im[j].also { im[j] = im[i] }
            }
        }
        var half = 1
        while (half < size) {
            val step = size / (2 * half)
            for (start in 0 until size step 2 * half) for (k in 0 until half) {
                val a = start + k
                val b = a + half
                val c = cosines[k * step]
                val s = sines[k * step]
                val x = re[b] * c - im[b] * s
                val y = re[b] * s + im[b] * c
                re[b] = re[a] - x
                im[b] = im[a] - y
                re[a] += x
                im[a] += y
            }
            half *= 2
        }
    }
}
