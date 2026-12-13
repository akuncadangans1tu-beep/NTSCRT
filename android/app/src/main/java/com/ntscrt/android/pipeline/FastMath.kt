package com.ntscrt.android.pipeline

/** Tiny fast PRNG (xorshift32) to avoid java.util.Random overhead in per-pixel loops. */
class XorShift32(seed: Int) {
    private var s: Int = if (seed == 0) 1 else seed

    fun nextInt(): Int {
        var x = s
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        s = x
        return x
    }

    fun nextFloat(): Float {
        // 0..1
        return (nextInt() ushr 1).toFloat() / 1073741824f
    }

    fun nextFloatSigned(): Float = nextFloat() * 2f - 1f

    fun nextInt(bound: Int): Int {
        if (bound <= 0) return 0
        val v = (nextInt() ushr 1) % bound
        return if (v < 0) v + bound else v
    }

    fun nextInt(from: Int, until: Int): Int {
        val bound = until - from
        if (bound <= 0) return from
        return from + nextInt(bound)
    }
}

@Suppress("NOTHING_TO_INLINE")
internal inline fun pr(c: Int): Int = (c ushr 16) and 0xFF
@Suppress("NOTHING_TO_INLINE")
internal inline fun pg(c: Int): Int = (c ushr 8) and 0xFF
@Suppress("NOTHING_TO_INLINE")
internal inline fun pb(c: Int): Int = c and 0xFF
@Suppress("NOTHING_TO_INLINE")
internal inline fun packRgb(r: Int, g: Int, b: Int): Int =
    (0xFF shl 24) or ((r.coerceIn(0, 255)) shl 16) or ((g.coerceIn(0, 255)) shl 8) or (b.coerceIn(0, 255))

@Suppress("NOTHING_TO_INLINE")
internal inline fun clamp255i(v: Int): Int = when {
    v < 0 -> 0
    v > 255 -> 255
    else -> v
}
@Suppress("NOTHING_TO_INLINE")
internal inline fun clamp255f(v: Float): Int {
    val i = (v + 0.5f).toInt()
    return when {
        i < 0 -> 0
        i > 255 -> 255
        else -> i
    }
}
@Suppress("NOTHING_TO_INLINE")
internal inline fun lumf(r: Int, g: Int, b: Int): Float = 0.299f * r + 0.587f * g + 0.114f * b
