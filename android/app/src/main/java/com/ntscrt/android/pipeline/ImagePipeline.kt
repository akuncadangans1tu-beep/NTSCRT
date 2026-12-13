package com.ntscrt.android.pipeline

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** A small, dependency-free CPU renderer for Android. It follows the same
 * visible stage order as port/engine: crop, digital camera, NTSC, downscale,
 * VCR/glitch, CRT. The Windows renderer remains the high-fidelity reference;
 * this implementation makes the shared UI and looks useful on devices which
 * do not have the desktop wgpu/librashader stack. */
object ImagePipeline {
    fun process(input: Bitmap, settings: AppSettings, frame: Int = 0): Bitmap {
        var image = limit(input)
        if (settings.crop.enabled) image = crop(image, settings.crop)
        if (settings.digital.enabled) image = digital(image, settings.digital, frame)
        if (settings.ntsc.enabled) image = ntsc(image, settings.ntsc, frame)
        if (settings.downscaleEnabled) image = downscale(image, settings.downscaleWidth, settings.downscaleMethod)
        if (settings.glitch.vcr || settings.glitch.enabled) image = glitch(image, settings.glitch, frame)
        if (settings.crt.enabled) image = crt(image, settings.crt)
        return image
    }

    private fun limit(bitmap: Bitmap): Bitmap {
        val maxSide = 1280
        if (bitmap.width <= maxSide && bitmap.height <= maxSide) return bitmap
        val scale = min(maxSide.toFloat() / bitmap.width, maxSide.toFloat() / bitmap.height)
        return Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).round(), (bitmap.height * scale).round(), true)
    }

    private fun crop(source: Bitmap, c: CropSettings): Bitmap {
        val target = c.ratio.value
        val sourceRatio = source.width.toFloat() / source.height
        var w = source.width.toFloat(); var h = source.height.toFloat()
        if (sourceRatio > target) w = source.height * target else h = source.width / target
        val scale = c.scale.coerceIn(1f, 8f)
        w = (w / scale).coerceAtLeast(2f); h = (h / scale).coerceAtLeast(2f)
        val left = ((source.width - w) * c.x.coerceIn(0f, 1f)).round().coerceIn(0, source.width - w.round())
        val top = ((source.height - h) * c.y.coerceIn(0f, 1f)).round().coerceIn(0, source.height - h.round())
        return Bitmap.createBitmap(source, left, top, w.round(), h.round())
    }

    private fun digital(source: Bitmap, d: DigitalSettings, frame: Int): Bitmap {
        val w = source.width; val h = source.height; val input = IntArray(w * h); source.getPixels(input, 0, w, 0, 0, w, h)
        val out = IntArray(input.size); val random = Random(811 + frame)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x; val p = input[i]
            var r = Color.red(p).toFloat(); var g = Color.green(p).toFloat(); var b = Color.blue(p).toFloat()
            val lum = (r * .299f + g * .587f + b * .114f)
            val n = (random.nextFloat() - .5f) * 255f * (d.sensorNoise + d.lowLightNoise * (1f - lum / 255f))
            r += n; g += n; b += n
            val gray = (r * .299f + g * .587f + b * .114f)
            r = gray + (r - gray) * d.saturation
            g = gray + (g - gray) * d.saturation
            b = gray + (b - gray) * d.saturation
            r += d.whiteBalance * 22f + d.tint * 12f
            b -= d.whiteBalance * 22f - d.tint * 12f
            if (d.aliasing > .5f && x > 0 && x < w - 1) {
                val q = input[i - 1]; val q2 = input[i + 1]
                val edge = (Color.red(q2) - Color.red(q)).toFloat() * .08f * d.aliasing
                r += edge; g += edge; b += edge
            }
            out[i] = Color.argb(255, clamp(r), clamp(g), clamp(b))
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun ntsc(source: Bitmap, n: NtscSettings, frame: Int): Bitmap {
        val w = source.width; val h = source.height; val input = IntArray(w * h); source.getPixels(input, 0, w, 0, 0, w, h)
        val out = IntArray(input.size); val random = Random(n.randomSeed + frame * 17 + 41)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x; val p = input[i]
            val left = input[y * w + max(0, x - 1)]; val right = input[y * w + min(w - 1, x + 1)]
            var r = Color.red(p).toFloat(); var g = Color.green(p).toFloat(); var b = Color.blue(p).toFloat()
            val smear = n.lumaSmear.coerceIn(0f, 1f)
            r = r * (1f - smear * .22f) + Color.red(left) * smear * .11f + Color.red(right) * smear * .11f
            g = g * (1f - smear * .22f) + Color.green(left) * smear * .11f + Color.green(right) * smear * .11f
            b = b * (1f - smear * .22f) + Color.blue(left) * smear * .11f + Color.blue(right) * smear * .11f
            val phase = sin((x * .10 + y * .17 + frame * .08) * n.chromaNoiseFrequency * 8.0).toFloat()
            val chroma = (n.chromaLoss * 170f) + if (n.chromaNoise) phase * n.chromaNoiseIntensity * 110f else 0f
            r += chroma; b -= chroma * .7f
            val lumaNoise = if (n.lumaNoise) (random.nextFloat() - .5f) * n.lumaNoiseIntensity * 180f else 0f
            val composite = if (n.compositeNoise) (random.nextFloat() - .5f) * n.compositeNoiseIntensity * 100f else 0f
            r += lumaNoise + composite; g += lumaNoise + composite; b += lumaNoise + composite
            if (n.snow > 0f && random.nextFloat() < n.snow * .08f) { r = 255f; g = 255f; b = 255f }
            out[i] = Color.rgb(clamp(r), clamp(g), clamp(b))
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun downscale(source: Bitmap, width: Int, method: DownscaleMethod): Bitmap {
        val targetW = width.coerceIn(64, 1920).coerceAtMost(1280)
        if (source.width == targetW) return source
        val targetH = max(2, (source.height.toFloat() * targetW / source.width).round())
        return Bitmap.createScaledBitmap(source, targetW, targetH, method != DownscaleMethod.CHUNKY)
    }

    private fun glitch(source: Bitmap, g: GlitchSettings, frame: Int): Bitmap {
        val w = source.width; val h = source.height; val input = IntArray(w * h); source.getPixels(input, 0, w, 0, 0, w, h)
        val out = IntArray(input.size); val random = Random(g.tapeSeed + frame * 101)
        val damage = (g.dropouts + g.scratches + g.creases + g.tapeWear + g.headDirt + g.dirtBuildup).coerceIn(0f, 1.5f)
        for (y in 0 until h) {
            val wave = sin(y * .08 + frame * .12).toFloat()
            val shift = ((g.horizontalHold * w * .08f) + (g.tracking * w * .12f * wave) + g.flutter * w * .018f * sin((y * .45 + frame).toDouble()).toFloat()).round()
            for (x in 0 until w) {
                val sx = (x + shift).coerceIn(0, w - 1); val src = input[y * w + sx]
                var r = Color.red(src).toFloat(); var gg = Color.green(src).toFloat(); var b = Color.blue(src).toFloat()
                if (g.enabled && random.nextFloat() < damage * .012f) { r *= .15f; gg *= .15f; b *= .15f }
                if (g.enabled && g.signalStrength < 1f) {
                    val snow = (random.nextFloat() - .5f) * (1f - g.signalStrength) * 230f
                    r += snow; gg += snow; b += snow
                }
                if (g.vcr && g.ghost > 0f && sx > 2) {
                    val ghost = input[y * w + sx - min(w - 1, (g.ghostDelay * .7f).round())]
                    r = r * (1f - g.ghost * .25f) + Color.red(ghost) * g.ghost * .25f
                    gg = gg * (1f - g.ghost * .25f) + Color.green(ghost) * g.ghost * .25f
                    b = b * (1f - g.ghost * .25f) + Color.blue(ghost) * g.ghost * .25f
                }
                val hum = sin((y.toDouble() / h) * Math.PI * 2.0 * 8.0 + frame * .05).toFloat() * g.hum * 15f
                out[y * w + x] = Color.rgb(clamp(r + g.brightness * 80f + hum), clamp(gg + g.brightness * 80f + hum), clamp(b + g.brightness * 80f + hum))
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun crt(source: Bitmap, c: CrtSettings): Bitmap {
        val w = source.width; val h = source.height; val input = IntArray(w * h); source.getPixels(input, 0, w, 0, 0, w, h)
        val out = IntArray(input.size)
        for (y in 0 until h) for (x in 0 until w) {
            val nx = (x.toFloat() / w - .5f) * 2f; val ny = (y.toFloat() / h - .5f) * 2f
            val curve = c.warp * (nx * nx + ny * ny); val sx = ((nx * (1f + curve) / 2f + .5f) * (w - 1)).round().coerceIn(0, w - 1)
            val sy = ((ny * (1f + curve) / 2f + .5f) * (h - 1)).round().coerceIn(0, h - 1); val p = input[sy * w + sx]
            val line = if (y % 2 == 0) 1f - c.scanlines else 1f
            val edge = 1f - min(1f, (nx * nx + ny * ny) * .18f)
            val mask = if (c.mask > 0f) (1f - c.mask * .08f * ((x % 3) / 2f)) else 1f
            out[y * w + x] = Color.rgb(clamp(Color.red(p) * line * edge * mask * c.boost), clamp(Color.green(p) * line * edge * mask * c.boost), clamp(Color.blue(p) * line * edge * mask * c.boost))
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun clamp(v: Float): Int = v.round().coerceIn(0, 255)
    private fun Float.round(): Int = roundToInt()
}
