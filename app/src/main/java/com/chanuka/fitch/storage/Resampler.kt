package com.chanuka.fitch.storage

/**
 * Changes the sample rate of 16-bit PCM sound (for example 44.1 kHz to 48 kHz, which the Opus
 * encoder needs) and keeps at most two channels. Linear interpolation, fine for phone listening.
 * It keeps its place between calls, so sound can be fed in pieces. No Android parts, so it can be tested.
 */
class Resampler(private val inRate: Int, private val outRate: Int, private val inChannels: Int) {
    val outChannels = inChannels.coerceIn(1, 2)
    private val step = inRate.toDouble() / outRate
    private var pos = 0.0               // position in input frames, counted from [prev]
    private val prev = ShortArray(outChannels) // the last frame of the previous piece
    private var havePrev = false

    /** Turns [input] (interleaved, [inChannels] per frame) into interleaved output with [outChannels]. */
    fun process(input: ShortArray): ShortArray {
        val frames = input.size / inChannels
        if (frames == 0) return ShortArray(0)
        // Frame i of the combined stream: -1 is [prev], 0 until frames are this piece.
        fun sample(i: Int, ch: Int): Int = if (i < 0) prev[ch].toInt() else input[i * inChannels + ch].toInt()
        val out = ArrayList<Short>(((frames + 1) / step).toInt() * outChannels + outChannels)
        val start = if (havePrev) -1 else 0
        var p = pos + start
        while (p <= frames - 1) {
            val i = kotlin.math.floor(p).toInt()
            val f = p - i
            for (ch in 0 until outChannels) {
                val a = sample(i, ch)
                val b = if (i + 1 <= frames - 1) sample(i + 1, ch) else a
                out.add((a + (b - a) * f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
            }
            p += step
        }
        // Next piece starts from this piece's last frame.
        pos = p - (frames - 1)
        for (ch in 0 until outChannels) prev[ch] = input[(frames - 1) * inChannels + ch]
        havePrev = true
        return out.toShortArray()
    }
}
