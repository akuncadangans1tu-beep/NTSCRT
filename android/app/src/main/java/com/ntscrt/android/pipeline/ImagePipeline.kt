package com.ntscrt.android.pipeline

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Software pipeline for the Android port.
 *
 * Stage order matches the desktop engine:
 *   crop -> digital video -> NTSC -> downscale -> VCR/glitch -> CRT -> screen loop
 *
 * This is a faithful CPU implementation of the major processes (no native Rust
 * engine on-device in this build). It is intentionally deterministic for a
 * given (settings, frame, seed) so previews are stable.
 */
object ImagePipeline {

    fun process(input: Bitmap, settings: AppSettings, frame: Int = 0): Bitmap {
        var bmp = limitTo(input, 1600)
        if (settings.crop.enabled) bmp = crop(bmp, settings.crop)
        if (settings.digital.enabled) bmp = digital(bmp, settings.digital, frame)
        if (settings.ntsc.enabled) bmp = ntsc(bmp, settings.ntsc, frame)
        if (settings.downscaleEnabled) bmp = downscale(bmp, settings, frame)
        if (settings.glitch.vcr || settings.glitch.enabled) bmp = vcrGlitch(bmp, settings.glitch, frame)
        if (settings.crt.enabled) bmp = crt(bmp, settings.crt)
        if (settings.screenLoop.enabled) bmp = screenLoop(bmp, settings.screenLoop)
        return bmp
    }

    /* --------------------------- utilities --------------------------- */

    private fun limitTo(source: Bitmap, maxSide: Int): Bitmap {
        val w = source.width; val h = source.height
        if (w <= maxSide && h <= maxSide) return source.copy(Bitmap.Config.ARGB_8888, false)
        val scale = min(maxSide.toFloat() / w, maxSide.toFloat() / h)
        return Bitmap.createScaledBitmap(source, max(2, (w * scale).roundToInt()), max(2, (h * scale).roundToInt()), true)
    }

    private fun crop(source: Bitmap, c: CropSettings): Bitmap {
        val target = c.ratio.value
        val srcRatio = source.width.toFloat() / source.height.toFloat()
        var cw = source.width.toFloat(); var ch = source.height.toFloat()
        if (srcRatio > target) cw = source.height * target else ch = source.width / target
        val s = c.scale.coerceIn(1f, 8f)
        cw = (cw / s).coerceAtLeast(2f); ch = (ch / s).coerceAtLeast(2f)
        val left = ((source.width - cw) * c.x.coerceIn(0f, 1f)).roundToInt().coerceIn(0, (source.width - cw.roundToInt()).coerceAtLeast(0))
        val top = ((source.height - ch) * c.y.coerceIn(0f, 1f)).roundToInt().coerceIn(0, (source.height - ch.roundToInt()).coerceAtLeast(0))
        val ww = cw.roundToInt().coerceIn(2, source.width - left)
        val hh = ch.roundToInt().coerceIn(2, source.height - top)
        return Bitmap.createBitmap(source, left, top, ww, hh)
    }

    private fun clamp255(v: Int): Int = v.coerceIn(0, 255)
    private fun clamp255(v: Float): Int = v.roundToInt().coerceIn(0, 255)
    private fun clamp01(v: Float): Float = v.coerceIn(0f, 1f)
    private fun luma(r: Int, g: Int, b: Int): Float = 0.299f * r + 0.587f * g + 0.114f * b
    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun Bitmap.toPixels(): IntArray {
        val p = IntArray(width * height)
        getPixels(p, 0, width, 0, 0, width, height)
        return p
    }
    private fun pixelsToBitmap(p: IntArray, w: Int, h: Int): Bitmap = Bitmap.createBitmap(p, w, h, Bitmap.Config.ARGB_8888)

    /* ------------------------- DIGITAL VIDEO ------------------------- */

    private fun digital(src: Bitmap, d: DigitalSettings, frame: Int): Bitmap {
        val w = src.width; val h = src.height
        val p = src.toPixels()
        val out = IntArray(p.size)
        val rnd = Random(frame * 131 + d.sensorNoise.hashCode())

        // 1) Capture: field selection + smear
        val fieldMode = d.fields.coerceIn(0, 3)
        val smearPx = (d.smear * 8f).roundToInt()
        val work = IntArray(p.size)
        for (y in 0 until h) {
            val fieldKeep = when (fieldMode) {
                1 -> (y % 2 == 0) // one field: keep even lines
                else -> true
            }
            for (x in 0 until w) {
                val srcY = if (!fieldKeep) (y - 1).coerceAtLeast(0) else y
                var r = 0f; var g = 0f; var b = 0f; var n = 0
                val radius = smearPx
                val x0 = (x - radius).coerceAtLeast(0)
                val x1 = (x + radius).coerceAtMost(w - 1)
                for (sx in x0..x1) {
                    val c = p[srcY * w + sx]
                    r += Color.red(c); g += Color.green(c); b += Color.blue(c); n++
                }
                val i = y * w + x
                work[i] = Color.rgb(clamp255(r / n), clamp255(g / n), clamp255(b / n))
            }
        }

        // 2) Sensor noise + low-light + CCD response + WB/tint/saturation
        val wb = d.whiteBalance.coerceIn(-1f, 1f)
        val tint = d.tint.coerceIn(-1f, 1f)
        val sat = d.saturation.coerceIn(0f, 2f)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val i = y * w + x
                val c = work[i]
                var r = Color.red(c).toFloat()
                var g = Color.green(c).toFloat()
                var b = Color.blue(c).toFloat()
                val lum = luma(r.toInt(), g.toInt(), b.toInt()) / 255f
                // CCD response: simple gamma-ish curve
                val response = 1f - d.ccdResponse * 0.6f
                r = 255f * (r / 255f).pow(1f / max(0.25f, response))
                g = 255f * (g / 255f).pow(1f / max(0.25f, response))
                b = 255f * (b / 255f).pow(1f / max(0.25f, response))

                val noiseAmp = (d.sensorNoise * 42f) + (d.lowLightNoise * 90f * (1f - lum))
                if (noiseAmp > 0.01f) {
                    val n1 = (rnd.nextFloat() - 0.5f) * noiseAmp
                    val n2 = (rnd.nextFloat() - 0.5f) * noiseAmp * 0.7f
                    r += n1; g += n2; b += n1 * 0.8f
                }
                // white balance / tint
                r += wb * 28f + tint * 10f
                g -= tint * 8f
                b -= wb * 28f - tint * 10f
                // saturation
                val gray = luma(clamp255(r), clamp255(g), clamp255(b))
                r = gray + (r - gray) * sat
                g = gray + (g - gray) * sat
                b = gray + (b - gray) * sat
                out[i] = Color.rgb(clamp255(r), clamp255(g), clamp255(b))
            }
        }

        // 3) Aliasing / moiré (simple resample ripple on high-frequency edges)
        if (d.aliasing > 0.001f) {
            val amp = d.aliasing
            for (y in 0 until h) {
                for (x in 1 until w - 1) {
                    val i = y * w + x
                    val l = out[i - 1]; val r = out[i + 1]
                    val edge = ((Color.red(r) - Color.red(l)) + (Color.green(r) - Color.green(l)) + (Color.blue(r) - Color.blue(l))) / (3f * 255f)
                    val moire = sin((x * 0.65 + y * 0.17 + frame * 0.03) * PI).toFloat() * edge * 48f * amp
                    if (abs(moire) > 0.1f) {
                        out[i] = Color.rgb(
                            clamp255(Color.red(out[i]) + moire),
                            clamp255(Color.green(out[i]) - moire * 0.6f),
                            clamp255(Color.blue(out[i]) + moire * 0.4f)
                        )
                    }
                }
            }
        }

        // 4) Sharpening (unsharp mask)
        val sharpened = if (d.sharpening > 0.001f) {
            val rad = d.sharpeningWidth.coerceIn(0.2f, 4f)
            val amt = d.sharpening * 1.2f
            unsharp(out, w, h, rad, amt)
        } else out

        // 5) Codec / compression simulation
        val compressed = codecSim(sharpened, w, h, d, frame)

        // 6) Noise reduction (simple blur mixed in)
        val nr = d.noiseReduction.coerceIn(0f, 1f)
        val finalPixels = if (nr > 0.001f) {
            val blurred = boxBlur(compressed, w, h, 1)
            blendArrays(compressed, blurred, nr * 0.6f)
        } else compressed

        return pixelsToBitmap(finalPixels, w, h)
    }

    private fun unsharp(src: IntArray, w: Int, h: Int, radius: Float, amount: Float): IntArray {
        val blurred = boxBlur(src, w, h, max(1, radius.roundToInt()))
        val out = IntArray(src.size)
        for (i in src.indices) {
            val r = Color.red(src[i]) + ((Color.red(src[i]) - Color.red(blurred[i])) * amount)
            val g = Color.green(src[i]) + ((Color.green(src[i]) - Color.green(blurred[i])) * amount)
            val b = Color.blue(src[i]) + ((Color.blue(src[i]) - Color.blue(blurred[i])) * amount)
            out[i] = Color.rgb(clamp255(r), clamp255(g), clamp255(b))
        }
        return out
    }

    private fun boxBlur(src: IntArray, w: Int, h: Int, radius: Int): IntArray {
        val rad = radius.coerceIn(1, 8)
        val tmp = IntArray(src.size)
        val out = IntArray(src.size)
        // horizontal
        for (y in 0 until h) {
            var rs = 0; var gs = 0; var bs = 0; var count = 0
            for (x in -rad..rad) {
                val sx = x.coerceIn(0, w - 1); val c = src[y * w + sx]; rs += Color.red(c); gs += Color.green(c); bs += Color.blue(c); count++
            }
            for (x in 0 until w) {
                tmp[y * w + x] = Color.rgb(rs / count, gs / count, bs / count)
                val removeX = (x - rad).coerceIn(0, w - 1)
                val addX = (x + rad + 1).coerceIn(0, w - 1)
                val rc = src[y * w + removeX]; val ac = src[y * w + addX]
                rs += Color.red(ac) - Color.red(rc)
                gs += Color.green(ac) - Color.green(rc)
                bs += Color.blue(ac) - Color.blue(rc)
            }
        }
        // vertical
        for (x in 0 until w) {
            var rs = 0; var gs = 0; var bs = 0; var count = 0
            for (y in -rad..rad) {
                val sy = y.coerceIn(0, h - 1); val c = tmp[sy * w + x]; rs += Color.red(c); gs += Color.green(c); bs += Color.blue(c); count++
            }
            for (y in 0 until h) {
                out[y * w + x] = Color.rgb(rs / count, gs / count, bs / count)
                val removeY = (y - rad).coerceIn(0, h - 1)
                val addY = (y + rad + 1).coerceIn(0, h - 1)
                val rc = tmp[removeY * w + x]; val ac = tmp[addY * w + x]
                rs += Color.red(ac) - Color.red(rc)
                gs += Color.green(ac) - Color.green(rc)
                bs += Color.blue(ac) - Color.blue(rc)
            }
        }
        return out
    }

    private fun blendArrays(a: IntArray, b: IntArray, t: Float): IntArray {
        val out = IntArray(a.size)
        val it = 1f - t
        for (i in a.indices) {
            out[i] = Color.rgb(
                clamp255(Color.red(a[i]) * it + Color.red(b[i]) * t),
                clamp255(Color.green(a[i]) * it + Color.green(b[i]) * t),
                clamp255(Color.blue(a[i]) * it + Color.blue(b[i]) * t)
            )
        }
        return out
    }

    private fun codecSim(src: IntArray, w: Int, h: Int, d: DigitalSettings, frame: Int): IntArray {
        val q = d.quality.coerceIn(0f, 1f)
        val block = if (d.blockSize == 0) 8 else 16
        val chromaMode = d.chroma.coerceIn(0, 3) // 0 444,1 422,2 420,3 411
        val out = src.copyOf()
        val rnd = Random(frame * 991 + 77)
        val quant = (1f + (1f - q) * 28f)

        // Chroma subsampling
        val chromaW = when (chromaMode) { 0 -> 1; 1 -> 2; 2 -> 2; else -> 4 }
        val chromaH = when (chromaMode) { 2 -> 2; else -> 1 }

        // Block-based processing
        var by = 0
        while (by < h) {
            var bx = 0
            while (bx < w) {
                val bw = min(block, w - bx)
                val bh = min(block, h - by)

                // datamosh / motion-like offset (simulated): shift some blocks
                var srcBx = bx
                var srcBy = by
                if (d.datamosh > 0.001f) {
                    val chance = d.datamosh * (0.08f + (1f - q) * 0.18f)
                    if (rnd.nextFloat() < chance) {
                        val maxShift = (d.datamosh * 24f).roundToInt().coerceAtLeast(2)
                        srcBx = (bx + rnd.nextInt(-maxShift, maxShift + 1)).coerceIn(0, (w - bw).coerceAtLeast(0))
                        srcBy = (by + rnd.nextInt(-maxShift / 2, maxShift / 2 + 1)).coerceIn(0, (h - bh).coerceAtLeast(0))
                    }
                }

                // data loss: drop/corrupt some blocks
                val lost = d.dataLoss > 0.001f && rnd.nextFloat() < d.dataLoss * 0.35f

                // compute average chroma for subsampling
                var sumCb = 0f; var sumCr = 0f; var count = 0
                for (yy in 0 until bh step chromaH) {
                    for (xx in 0 until bw step chromaW) {
                        var cR = 0f; var cG = 0f; var cB = 0f; var n = 0
                        for (dy in 0 until chromaH) for (dx in 0 until chromaW) {
                            val sx = (srcBx + (xx + dx).coerceAtMost(bw - 1)).coerceIn(0, w - 1)
                            val sy = (srcBy + (yy + dy).coerceAtMost(bh - 1)).coerceIn(0, h - 1)
                            val c = src[sy * w + sx]; cR += Color.red(c); cG += Color.green(c); cB += Color.blue(c); n++
                        }
                        val rr = cR / n; val gg = cG / n; val bb = cB / n
                        val cb = (bb - (0.299f * rr + 0.587f * gg + 0.114f * bb))
                        val cr = (rr - (0.299f * rr + 0.587f * gg + 0.114f * bb))
                        sumCb += cb; sumCr += cr; count++
                    }
                }
                val avgCb = if (count > 0) sumCb / count else 0f
                val avgCr = if (count > 0) sumCr / count else 0f

                for (yy in 0 until bh) {
                    for (xx in 0 until bw) {
                        val dx = bx + xx
                        val dy = by + yy
                        val si = (srcBy + yy).coerceIn(0, h - 1) * w + (srcBx + xx).coerceIn(0, w - 1)
                        val di = dy * w + dx
                        if (lost) {
                            // hold previous block / smear
                            val prev = out[((dy - 1).coerceAtLeast(0)) * w + dx]
                            out[di] = Color.rgb(
                                clamp255(Color.red(prev) * 0.85f + rnd.nextInt(-20, 21)),
                                clamp255(Color.green(prev) * 0.85f + rnd.nextInt(-20, 21)),
                                clamp255(Color.blue(prev) * 0.85f + rnd.nextInt(-20, 21))
                            )
                            continue
                        }
                        val c = src[si]
                        var r = Color.red(c).toFloat()
                        var g = Color.green(c).toFloat()
                        var b = Color.blue(c).toFloat()
                        val yv = 0.299f * r + 0.587f * g + 0.114f * b

                        // Chroma subsample: pull chroma toward block average depending on mode
                        val cb = b - yv
                        val cr = r - yv
                        val chromaBlend = when (chromaMode) { 0 -> 0f; 1 -> 0.65f; 2 -> 0.8f; else -> 0.9f }
                        val useCb = lerp(cb, avgCb, chromaBlend)
                        val useCr = lerp(cr, avgCr, chromaBlend)

                        var nr = yv + useCr
                        var nb = yv + useCb
                        var ng = (yv - 0.299f * nr - 0.114f * nb) / 0.587f

                        if (d.codec == 1) {
                            // Block colors (Video 1 style): quantize to a few levels per block
                            val levels = max(2, (18 - (1f - q) * 14f).roundToInt())
                            nr = quantize(nr, levels)
                            ng = quantize(ng, levels)
                            nb = quantize(nb, levels)
                            // two-tone-ish bias per block
                            val bias = ((bx / block + by / block + frame) % 2) * (1f - q) * 8f
                            nr += bias; ng += bias; nb += bias
                        } else {
                            // DCT-ish: quantize luma/chroma coarsely
                            val yLevels = max(8, (96 - (1f - q) * 72f).roundToInt())
                            val cLevels = max(4, (48 - (1f - q) * 38f).roundToInt())
                            val yq = quantize(yv, yLevels)
                            val cbq = quantize(useCb + 128f, cLevels) - 128f
                            val crq = quantize(useCr + 128f, cLevels) - 128f
                            // block edge artifact: slightly bias by position in block
                            val edge = ((xx == 0 || yy == 0) && (1f - q) > 0.2f)
                            val edgeBias = if (edge) (1f - q) * 6f else 0f
                            nr = yq + crq + edgeBias
                            nb = yq + cbq - edgeBias
                            ng = (yq - 0.299f * nr - 0.114f * nb) / 0.587f
                        }

                        // bitrate limit roughness
                        if (d.bitrateLimit > 0.001f && d.fixedBitrate > 0.001f) {
                            val crush = d.bitrateLimit * d.fixedBitrate
                            nr = quantize(nr, max(4, (64 - crush * 48).roundToInt()))
                            ng = quantize(ng, max(4, (64 - crush * 48).roundToInt()))
                            nb = quantize(nb, max(4, (64 - crush * 48).roundToInt()))
                        }

                        out[di] = Color.rgb(clamp255(nr), clamp255(ng), clamp255(nb))
                    }
                }
                bx += block
            }
            by += block
        }
        return out
    }

    private fun quantize(v: Float, levels: Int): Float {
        val l = levels.coerceAtLeast(2)
        val step = 255f / (l - 1)
        return (v / step).roundToInt() * step
    }

    /* ----------------------------- NTSC ------------------------------ */

    private fun ntsc(src: Bitmap, n: NtscSettings, frame: Int): Bitmap {
        val w = src.width; val h = src.height
        val inp = src.toPixels()
        val out = IntArray(inp.size)
        val rnd = Random(n.randomSeed + frame * 1009 + 41)
        val bwScale = (if (n.scaleWithVideoSize) n.bandwidthScale else n.bandwidthScale).coerceIn(0.125f, 3f)
        val vScale = n.verticalScale.coerceIn(0.125f, 3f)
        val smearPx = (n.lumaSmear * 10f * bwScale).roundToInt()
        val chromaDelayPx = (n.chromaDelayHorizontal * 0.6f).roundToInt()

        // precompute per-line phase noise
        val linePhase = FloatArray(h) { y ->
            val base = n.chromaPhaseError * 1.8f
            val noise = if (n.chromaNoise) (rnd.nextFloat() - 0.5f) * n.chromaPhaseNoiseIntensity * 2.2f else 0f
            base + noise + y * 0.0005f * n.chromaDelayVertical
        }

        // ringing kernel influence
        val ringOn = n.ringing && n.ringingScale > 0.01f
        val ringFreq = (n.ringingFrequency * 18f + 2f)
        val ringPower = n.ringingPower.coerceIn(1f, 10f)
        val ringScale = n.ringingScale.coerceIn(0f, 10f) * 0.03f

        // head switching
        val hsOn = n.headSwitching
        val hsLine = if (hsOn) (h - n.headSwitchingHeight.coerceAtLeast(0f) - n.headSwitchingOffset).roundToInt() else h + 1
        val hsShift = if (hsOn) (n.headSwitchingHorizontalShift * (0.5f + rnd.nextFloat() * 0.2f)).roundToInt() else 0
        val hsJitter = if (hsOn && n.headSwitchingStartMidLine) ((rnd.nextFloat() - 0.5f) * n.headSwitchingMidLineJitter * w * 0.2f).roundToInt() else 0

        // tracking noise bars
        val tnOn = n.trackingNoise
        val tnBandY = if (tnOn) ((frame * 2 + (n.trackingNoiseHeight * 1.3f).roundToInt()) % max(1, h + 60)) - 30 else -999
        val tnHeight = if (tnOn) n.trackingNoiseHeight.roundToInt().coerceAtLeast(1) else 0

        for (y in 0 until h) {
            val phase = linePhase[y]
            val rowOff = y * w
            val yNorm = y.toFloat() / h.coerceAtLeast(1)

            // VHS edge wave
            val edgeWave = if (n.vhsSettings && n.vhsEdgeWaveEnabled) {
                val freq = n.vhsEdgeWaveFrequency.coerceAtLeast(0.0001f)
                (sin((yNorm * freq * 120.0 + frame * n.vhsEdgeWaveSpeed * 0.08)) * n.vhsEdgeWave * 0.6f).roundToInt()
            } else 0

            val rowShift = edgeWave + when {
                hsOn && y >= hsLine -> hsShift + hsJitter
                else -> 0
            }

            val inTrackingBand = tnOn && y >= tnBandY && y < tnBandY + tnHeight
            val trackingWave = if (inTrackingBand) (sin((y * 0.35 + frame * 0.4)) * n.trackingNoiseWaveIntensity).roundToInt() else 0

            for (x in 0 until w) {
                var sx = (x + rowShift + trackingWave).mod(w)
                if (sx < 0) sx += w

                // luma smear (horizontal blur)
                var rAcc = 0f; var gAcc = 0f; var bAcc = 0f; var wAcc = 0f
                val radius = max(0, smearPx)
                if (radius <= 0) {
                    val c = inp[rowOff + sx]; rAcc = Color.red(c).toFloat(); gAcc = Color.green(c).toFloat(); bAcc = Color.blue(c).toFloat(); wAcc = 1f
                } else {
                    for (k in -radius..radius) {
                        val xx = (sx + k).coerceIn(0, w - 1)
                        val c = inp[rowOff + xx]
                        val wt = 1f - (abs(k).toFloat() / (radius + 1f)) * 0.6f
                        rAcc += Color.red(c) * wt; gAcc += Color.green(c) * wt; bAcc += Color.blue(c) * wt; wAcc += wt
                    }
                }
                var r = rAcc / wAcc
                var g = gAcc / wAcc
                var b = bAcc / wAcc

                // chroma delay / shift (sample chroma from shifted source)
                val chromaShift = (chromaDelayPx + (phase * 2.5f).roundToInt())
                val cx = (sx - chromaShift).coerceIn(0, w - 1)
                val cc = inp[rowOff + cx]
                val yMain = 0.299f * r + 0.587f * g + 0.114f * b
                val chromaR = Color.red(cc) - (0.299f * Color.red(cc) + 0.587f * Color.green(cc) + 0.114f * Color.blue(cc))
                val chromaB = Color.blue(cc) - (0.299f * Color.red(cc) + 0.587f * Color.green(cc) + 0.114f * Color.blue(cc))
                val chromaG = -(0.299f * chromaR + 0.114f * chromaB) / 0.587f
                val chromaLoss = if (n.vhsSettings) n.vhsChromaLoss.coerceIn(0f, 1f) else 0f
                val chromaKeep = (1f - chromaLoss).coerceIn(0f, 1f)
                r = yMain + chromaR * chromaKeep
                g = yMain + chromaG * chromaKeep
                b = yMain + chromaB * chromaKeep

                // phase error hue rotation-ish (simple R/B cross)
                if (abs(phase) > 0.0001f) {
                    val rot = phase
                    val nr = r + (r - yMain) * (cos(rot).toFloat() - 1f) - (b - yMain) * sin(rot).toFloat() * 0.6f
                    val nb = b + (r - yMain) * sin(rot).toFloat() * 0.6f + (b - yMain) * (cos(rot).toFloat() - 1f)
                    r = nr; b = nb
                }

                // ringing
                if (ringOn && x > 2 && x < w - 2) {
                    val left = inp[rowOff + (x - 1)]
                    val right = inp[rowOff + (x + 1)]
                    val edge = ((Color.red(right) - Color.red(left)) + (Color.green(right) - Color.green(left)) + (Color.blue(right) - Color.blue(left))) / 3f
                    val osc = sin(x * ringFreq * 0.12).toFloat() * exp(-abs(edge) * 0.01f)
                    val ring = osc * edge * ringScale * (ringPower / 5f)
                    r += ring; g += ring * 0.9f; b += ring * 0.8f
                }

                // luma noise
                if (n.lumaNoise && n.lumaNoiseIntensity > 0.0001f) {
                    val grain = (rnd.nextFloat() - 0.5f) * 255f * n.lumaNoiseIntensity * (0.5f + n.lumaNoiseFrequency)
                    r += grain; g += grain; b += grain
                }
                // chroma noise
                if (n.chromaNoise && n.chromaNoiseIntensity > 0.0001f) {
                    val cn = (rnd.nextFloat() - 0.5f) * 255f * n.chromaNoiseIntensity * (0.4f + n.chromaNoiseFrequency)
                    r += cn; b -= cn * 0.8f
                }
                // composite noise
                if (n.compositeNoise && n.compositeNoiseIntensity > 0.0001f) {
                    val cnoise = (rnd.nextFloat() - 0.5f) * 255f * n.compositeNoiseIntensity * (0.4f + n.compositeNoiseFrequency * 0.8f)
                    r += cnoise; g += cnoise; b += cnoise
                }
                // snow
                val snow = n.snowIntensity.coerceIn(0f, 1f)
                if (snow > 0.0001f) {
                    val sroll = (rnd.nextFloat())
                    if (sroll < snow * 0.12f) {
                        val flake = 160f + rnd.nextFloat() * 95f
                        val mix = (snow * 0.85f).coerceIn(0f, 1f)
                        r = lerp(r, flake, mix); g = lerp(g, flake, mix); b = lerp(b, flake, mix)
                    }
                }

                // tracking noise corruption
                if (inTrackingBand) {
                    val t = ((y - tnBandY).toFloat() / tnHeight.coerceAtLeast(1))
                    val edgeFade = 1f - abs(t - 0.5f) * 1.6f
                    if (rnd.nextFloat() < n.trackingNoiseSnowIntensity * edgeFade) {
                        val nv = rnd.nextInt(0, 256).toFloat()
                        r = lerp(r, nv, 0.8f); g = lerp(g, nv, 0.8f); b = lerp(b, nv, 0.8f)
                    }
                    val j = (rnd.nextFloat() - 0.5f) * n.trackingNoiseNoiseIntensity * 160f * edgeFade
                    r += j; g += j; b += j
                }

                // head switching noise line
                if (hsOn && y >= h - (n.headSwitchingHeight / 2f).roundToInt().coerceAtLeast(1) && y < h) {
                    val t = (y - (h - n.headSwitchingHeight.coerceAtLeast(1f))).toFloat() / max(1f, n.headSwitchingHeight)
                    val amt = (1f - t).coerceIn(0f, 1f) * 0.35f
                    val nv = (rnd.nextFloat() - 0.5f) * 120f * amt
                    r += nv; g += nv; b += nv
                    val shift2 = (hsShift * amt * 0.2f).roundToInt()
                    val sx2 = (x + shift2).coerceIn(0, w - 1)
                    val c2 = inp[rowOff + sx2]
                    r = lerp(r, Color.red(c2).toFloat(), amt * 0.4f)
                    g = lerp(g, Color.green(c2).toFloat(), amt * 0.4f)
                    b = lerp(b, Color.blue(c2).toFloat(), amt * 0.4f)
                }

                // VHS sharpen
                if (n.vhsSettings && n.vhsSharpenEnabled && n.vhsSharpen > 0.001f) {
                    val left = inp[rowOff + (x - 1).coerceAtLeast(0)]
                    val right = inp[rowOff + (x + 1).coerceAtMost(w - 1)]
                    val lap = Color.red(inp[rowOff + x]) * 2 - Color.red(left) - Color.red(right)
                    val sAmt = n.vhsSharpen * 0.12f
                    r += lap * sAmt; g += lap * sAmt; b += lap * sAmt
                }

                // vertical scale/chroma vertical blend approximation
                if (n.vhsSettings && n.vhsChromaVertBlend && y > 0) {
                    val up = out[(y - 1) * w + x]
                    r = lerp(r, Color.red(up).toFloat(), 0.08f)
                    b = lerp(b, Color.blue(up).toFloat(), 0.12f)
                }

                // slight preemphasis-like contrast for composite preemphasis
                if (n.compositePreemphasis > 0.001f) {
                    val p = n.compositePreemphasis * 0.15f
                    r = (r - 128f) * (1f + p) + 128f
                    g = (g - 128f) * (1f + p) + 128f
                    b = (b - 128f) * (1f + p) + 128f
                }

                out[rowOff + x] = Color.rgb(clamp255(r), clamp255(g), clamp255(b))
            }
        }

        // vertical softening (simulates vertical bandwidth limit)
        val vBlend = ((1f - min(1f, vScale / 1.5f)) * 0.35f).coerceIn(0f, 0.45f)
        if (vBlend > 0.01f) {
            val blended = out.copyOf()
            for (y in 1 until h - 1) {
                for (x in 0 until w) {
                    val i = y * w + x
                    val up = out[(y - 1) * w + x]
                    val dn = out[(y + 1) * w + x]
                    blended[i] = Color.rgb(
                        clamp255(Color.red(iVal(out, i)) * (1f - vBlend) + (Color.red(up) + Color.red(dn)) * 0.5f * vBlend),
                        clamp255(Color.green(iVal(out, i)) * (1f - vBlend) + (Color.green(up) + Color.green(dn)) * 0.5f * vBlend),
                        clamp255(Color.blue(iVal(out, i)) * (1f - vBlend) + (Color.blue(up) + Color.blue(dn)) * 0.5f * vBlend),
                    )
                }
            }
            return pixelsToBitmap(blended, w, h)
        }

        return pixelsToBitmap(out, w, h)
    }

    private fun iVal(arr: IntArray, i: Int): Int = arr[i]

    /* --------------------------- DOWNSCALE --------------------------- */

    private fun downscale(src: Bitmap, settings: AppSettings, frame: Int): Bitmap {
        val method = settings.downscaleMethod
        val targetW = settings.downscaleWidth.coerceIn(16, 1920).coerceAtMost(1600)
        val aspect = src.width.toFloat() / src.height.toFloat().coerceAtLeast(1f)
        val lineHeight = if (settings.downscaleOneField) 2 else 1
        val targetH = max(8, ((targetW / aspect) / lineHeight).roundToInt()) * lineHeight
        val effectiveH = targetH / lineHeight
        if (src.width == targetW && src.height == effectiveH) return src

        val scaled = when (method) {
            DownscaleMethod.CHUNKY -> scaleNearest(src, targetW, effectiveH)
            DownscaleMethod.NEAREST_AA -> scaleNearestAA(src, targetW, effectiveH)
            DownscaleMethod.SMOOTH -> scaleArea(src, targetW, effectiveH)
            DownscaleMethod.BILINEAR -> Bitmap.createScaledBitmap(src, targetW, effectiveH, true)
            DownscaleMethod.BICUBIC -> scaleBicubic(src, targetW, effectiveH)
            DownscaleMethod.LANCZOS -> scaleLanczos(src, targetW, effectiveH)
        }

        return if (lineHeight == 2) {
            // expand each line to 2 rows (one field look)
            val out = Bitmap.createBitmap(targetW, effectiveH * 2, Bitmap.Config.ARGB_8888)
            val pixels = scaled.toPixels()
            val expanded = IntArray(targetW * effectiveH * 2)
            for (y in 0 until effectiveH) {
                for (x in 0 until targetW) {
                    val c = pixels[y * targetW + x]
                    expanded[(y * 2) * targetW + x] = c
                    // second line slightly darker to hint scan gap between fields
                    val dark = 0.86f
                    expanded[(y * 2 + 1) * targetW + x] = Color.rgb(
                        clamp255(Color.red(c) * dark),
                        clamp255(Color.green(c) * dark),
                        clamp255(Color.blue(c) * dark)
                    )
                }
            }
            pixelsToBitmap(expanded, targetW, effectiveH * 2)
        } else scaled
    }

    private fun scaleNearest(src: Bitmap, tw: Int, th: Int): Bitmap {
        val sw = src.width; val sh = src.height
        val sp = src.toPixels(); val out = IntArray(tw * th)
        for (y in 0 until th) {
            val sy = ((y + 0.5f) * sh / th).toInt().coerceIn(0, sh - 1)
            for (x in 0 until tw) {
                val sx = ((x + 0.5f) * sw / tw).toInt().coerceIn(0, sw - 1)
                out[y * tw + x] = sp[sy * sw + sx]
            }
        }
        return pixelsToBitmap(out, tw, th)
    }

    private fun scaleNearestAA(src: Bitmap, tw: Int, th: Int): Bitmap {
        // nearest sampling with a tiny prefilter when downscaling hard
        val sw = src.width; val sh = src.height
        val ratio = sw.toFloat() / tw
        return if (ratio > 1.5f) {
            val softened = boxBlur(src.toPixels(), sw, sh, 1)
            val blurred = pixelsToBitmap(softened, sw, sh)
            scaleNearest(blurred, tw, th)
        } else scaleNearest(src, tw, th)
    }

    private fun scaleArea(src: Bitmap, tw: Int, th: Int): Bitmap {
        val sw = src.width; val sh = src.height
        val sp = src.toPixels(); val out = IntArray(tw * th)
        for (y in 0 until th) {
            val y0 = (y * sh.toFloat() / th)
            val y1 = ((y + 1) * sh.toFloat() / th)
            val sy0 = floor(y0).toInt().coerceIn(0, sh - 1)
            val sy1 = min(sh - 1, ceilToInt(y1) - 1)
            for (x in 0 until tw) {
                val x0 = (x * sw.toFloat() / tw)
                val x1 = ((x + 1) * sw.toFloat() / tw)
                val sx0 = floor(x0).toInt().coerceIn(0, sw - 1)
                val sx1 = min(sw - 1, ceilToInt(x1) - 1)
                var r = 0f; var g = 0f; var b = 0f; var a = 0f; var wsum = 0f
                for (sy in sy0..sy1) {
                    val wy = (min(y1, sy + 1f) - max(y0, sy.toFloat())).coerceAtLeast(0f)
                    for (sx in sx0..sx1) {
                        val wx = (min(x1, sx + 1f) - max(x0, sx.toFloat())).coerceAtLeast(0f)
                        val wgt = wx * wy
                        val c = sp[sy * sw + sx]
                        r += Color.red(c) * wgt; g += Color.green(c) * wgt; b += Color.blue(c) * wgt; a += Color.alpha(c) * wgt
                        wsum += wgt
                    }
                }
                if (wsum <= 0f) { out[y * tw + x] = sp[sy0.coerceIn(0, sh - 1) * sw + sx0.coerceIn(0, sw - 1)] }
                else out[y * tw + x] = Color.argb(clamp255(a / wsum), clamp255(r / wsum), clamp255(g / wsum), clamp255(b / wsum))
            }
        }
        return pixelsToBitmap(out, tw, th)
    }

    private fun ceilToInt(v: Float): Int {
        val i = v.toInt()
        return if (v > i.toFloat()) i + 1 else i
    }

    private fun scaleBicubic(src: Bitmap, tw: Int, th: Int): Bitmap {
        val sw = src.width; val sh = src.height; val sp = src.toPixels(); val out = IntArray(tw * th)
        fun mitchell(t: Float): Float {
            val x = abs(t)
            return when {
                x < 1f -> (7f * x * x * x - 12f * x * x + 16f / 3f) / 6f
                x < 2f -> (-7f / 3f * x * x * x + 12f * x * x - 20f * x + 32f / 3f) / 6f
                else -> 0f
            }
        }
        for (y in 0 until th) {
            val fy = (y + 0.5f) * sh / th - 0.5f
            val iy = floor(fy).toInt()
            for (x in 0 until tw) {
                val fx = (x + 0.5f) * sw / tw - 0.5f
                val ix = floor(fx).toInt()
                var r = 0f; var g = 0f; var b = 0f; var ws = 0f
                for (ky in -1..2) {
                    val sy = (iy + ky).coerceIn(0, sh - 1)
                    val wy = mitchell(fy - (iy + ky))
                    for (kx in -1..2) {
                        val sx = (ix + kx).coerceIn(0, sw - 1)
                        val wgt = wy * mitchell(fx - (ix + kx))
                        val c = sp[sy * sw + sx]
                        r += Color.red(c) * wgt; g += Color.green(c) * wgt; b += Color.blue(c) * wgt; ws += wgt
                    }
                }
                if (ws == 0f) ws = 1f
                out[y * tw + x] = Color.rgb(clamp255(r / ws), clamp255(g / ws), clamp255(b / ws))
            }
        }
        return pixelsToBitmap(out, tw, th)
    }

    private fun scaleLanczos(src: Bitmap, tw: Int, th: Int): Bitmap {
        val sw = src.width; val sh = src.height; val sp = src.toPixels(); val out = IntArray(tw * th)
        fun sinc(x: Float): Float = if (abs(x) < 1e-5f) 1f else (sin(PI.toFloat() * x) / (PI.toFloat() * x))
        fun lanczos(x: Float, a: Float): Float {
            val ax = abs(x)
            return if (ax < a) sinc(ax) * sinc(ax / a) else 0f
        }
        val a = 3f
        for (y in 0 until th) {
            val fy = (y + 0.5f) * sh / th - 0.5f
            val iy = floor(fy).toInt()
            for (x in 0 until tw) {
                val fx = (x + 0.5f) * sw / tw - 0.5f
                val ix = floor(fx).toInt()
                var r = 0f; var g = 0f; var b = 0f; var ws = 0f
                for (ky in -2..3) {
                    val sy = (iy + ky).coerceIn(0, sh - 1)
                    val wy = lanczos(fy - (iy + ky), a)
                    for (kx in -2..3) {
                        val sx = (ix + kx).coerceIn(0, sw - 1)
                        val wgt = wy * lanczos(fx - (ix + kx), a)
                        val c = sp[sy * sw + sx]
                        r += Color.red(c) * wgt; g += Color.green(c) * wgt; b += Color.blue(c) * wgt; ws += wgt
                    }
                }
                if (ws == 0f) ws = 1f
                out[y * tw + x] = Color.rgb(clamp255(r / ws), clamp255(g / ws), clamp255(b / ws))
            }
        }
        return pixelsToBitmap(out, tw, th)
    }

    /* -------------------------- VCR / GLITCH ------------------------- */

    private fun vcrGlitch(src: Bitmap, g: GlitchSettings, frame: Int): Bitmap {
        val w = src.width; val h = src.height
        val inp = src.toPixels()
        val out = IntArray(inp.size)
        val seedBase = g.tapeSeed * 1000003 + frame * 9176
        val rnd = Random(seedBase)
        val dropRnd = Random(seedBase xor 0x55AA)

        // tape/deck derived
        val tapeWear = g.tapeWear.coerceIn(0f, 1f)
        val dropouts = g.tapeDropouts.coerceIn(0f, 1f)
        val scratches = g.tapeScratches.coerceIn(0f, 1f)
        val creases = g.tapeCreases.coerceIn(0f, 1f)
        val mold = g.tapeMold.coerceIn(0f, 1f)
        val sticky = g.tapeSticky.coerceIn(0f, 1f)
        val edgeDamage = g.tapeEdgeDamage.coerceIn(0f, 1f)
        val vaseline = g.tapeVaseline.coerceIn(0f, 1f)
        val headWear = g.headWear.coerceIn(0f, 1f)
        val headDirt = g.headDirt.coerceIn(0f, 1f)
        val dirtBuildup = g.dirtBuildup.coerceIn(0f, 1f)
        val headMismatch = g.headMismatch.coerceIn(0f, 1f)
        val headSwitch = g.headSwitch.coerceIn(0f, 4f)
        val backTension = g.backTension.coerceIn(-1f, 1f)
        val flutter = g.transportFlutter.coerceIn(0f, 1f)
        val tracking = g.trackingOffset.coerceIn(-1f, 1f)
        val searchSpeed = g.searchSpeed.coerceIn(1f, 9f)
        val signal = g.signalStrength.coerceIn(0f, 1f)
        val brightness = g.brightness.coerceIn(0f, 1f)
        val hum = g.hum.coerceIn(0f, 1f)
        val ghost = g.ghostLevel.coerceIn(-1f, 1f)
        val ghostDelay = g.ghostDelay.coerceIn(0.2f, 12f)
        val rf = g.rf
        val rfCrawl = g.rfCrawl.coerceIn(0f, 1f)
        val rfColor = g.rfColor.coerceIn(0f, 4f)
        val rfSmear = g.rfSmear.coerceIn(0f, 1f)
        val rfSoft = g.rfSoft.coerceIn(0f, 1f)
        val rfOffset = g.rfOffset.coerceIn(0f, 1f)

        val isVcr = g.vcr
        val isGlitch = g.enabled

        // Tape-speed-dependent severity
        val speedFactor = when (g.tapeSpeed) { 1 -> 1.2f; 2 -> 1.5f; else -> 1.0f }
        val genFactor = 1f + g.tapeGeneration * 0.18f

        // Precompute scratch positions (stable per seed)
        val scratchCount = (scratches * 18f).roundToInt()
        val scratchXs = IntArray(scratchCount) { (dropRnd.nextFloat() * w).toInt().coerceIn(0, w - 1) }
        val scratchStrength = FloatArray(scratchCount) { 0.3f + dropRnd.nextFloat() * 0.7f }

        // Mold bands (horizontal bands)
        val moldBands = (mold * 6f).roundToInt()
        val moldY = IntArray(moldBands) { (dropRnd.nextFloat() * h).toInt() }
        val moldH = IntArray(moldBands) { 6 + (dropRnd.nextFloat() * (h * 0.18f)).roundToInt() }

        // Crease locations
        val creaseCount = (creases * 5f).roundToInt()
        val creaseY = IntArray(creaseCount) { (dropRnd.nextFloat() * h).toInt() }

        // Vertical hold: roll picture
        val vHold = g.verticalHold.coerceIn(-1f, 1f)
        val vRoll = if (abs(vHold) > 0.02f) {
            // when beyond lock range it rolls; simulate partial roll
            val magnitude = ((abs(vHold) - 0.15f).coerceAtLeast(0f) / 0.85f)
            ((magnitude * magnitude * h * (if (vHold < 0) -1 else 1) * (0.2f + frame * 0.03f)) .roundToInt()) % h
        } else 0

        // Horizontal hold tear
        val hHold = g.horizontalHold.coerceIn(-1f, 1f)
        val tearAmount = ((abs(hHold) - 0.2f).coerceAtLeast(0f) / 0.8f)

        val flutterPhase = frame * 0.35f

        for (y in 0 until h) {
            val syBase = ((y + vRoll) % h + h) % h
            val row = y * w
            val srcRow = syBase * w

            // Flutter / transport wobble
            val flutterShift = if (isVcr) {
                val f1 = sin((syBase * 0.08 + flutterPhase) * 1.0) * flutter * 10f
                val f2 = sin((syBase * 0.015 + flutterPhase * 0.2) * 1.0) * backTension * 18f
                val stickyGrab = if (sticky > 0.001f) {
                    val grab = sin((frame * 0.7 + syBase * 0.01)) 
                    if (grab > (1.0 - sticky * 0.25)) ((grab - (1.0 - sticky * 0.25)) * 120.0).toFloat() else 0f
                } else 0f
                (f1 + f2 + stickyGrab).roundToInt()
            } else 0

            // tracking offset bend (skew increases toward top)
            val trackingBend = if (isVcr) {
                val topSkew = backTension * 28f * (1f - syBase.toFloat() / h)
                val track = tracking * w * 0.18f
                (topSkew + track).roundToInt()
            } else 0

            // Horizontal hold tearing (diagonal)
            val hTear = if (isGlitch && tearAmount > 0.001f) {
                val tear = (syBase * tearAmount * 1.8f + frame * tearAmount * 40f).roundToInt()
                if (rnd.nextFloat() < tearAmount * 0.08f) (rnd.nextFloat() * w * tearAmount).roundToInt() else tear
            } else 0

            // RF crawl / line offset
            val rfLineShift = if (rf && isGlitch) {
                (sin((syBase * 0.45 + frame * 1.7)) * rfCrawl * 6f).roundToInt()
            } else 0

            // Head switching noise at bottom
            val headSwitchLine = if (isVcr && headSwitch > 0.001f) {
                val band = (h * 0.04f * headSwitch).roundToInt().coerceAtLeast(2)
                syBase >= h - band
            } else false

            val totalShift = flutterShift + trackingBend + hTear + rfLineShift

            // line-level hum brightness modulation
            val humMod = if (hum > 0.001f) {
                (sin((syBase.toDouble() / h.coerceAtLeast(1)) * Math.PI * 2.0 * 2.0 + frame * 0.09) * hum * 28.0).toFloat()
            } else 0f

            // edge damage / top-bottom wobble
            val edgeMask = if (isVcr && edgeDamage > 0.001f) {
                val edgeBand = (h * 0.08f * edgeDamage).roundToInt()
                if (syBase < edgeBand || syBase > h - edgeBand) edgeDamage else 0f
            } else 0f

            // mold effect on this row?
            val moldHere = if (isVcr && moldBands > 0) {
                var m = 0f
                for (mi in 0 until moldBands) {
                    val dy = abs(syBase - moldY[mi])
                    val rad = moldH[mi]
                    if (dy < rad) m = max(m, (1f - dy.toFloat() / rad) * mold)
                }
                m
            } else 0f

            // crease here?
            val creaseHere = if (isVcr && creaseCount > 0) {
                creaseY.any { abs(syBase - it) < (2 + (creases * 6f).roundToInt()) }
            } else false

            for (x in 0 until w) {
                var sx = (x + totalShift).mod(w)
                if (sx < 0) sx += w

                // search mode: show noisy bars / offset bands
                if (isVcr && searchSpeed > 1.01f) {
                    val band = (h / max(1f, searchSpeed - 0.5f)).roundToInt().coerceAtLeast(8)
                    val offsetBand = ((syBase / band) % 2 == 0)
                    if (offsetBand) {
                        sx = (sx + (w * 0.08f * (searchSpeed - 1f)).roundToInt()).mod(w)
                        if (sx < 0) sx += w
                    }
                }

                val c = inp[srcRow + sx]
                var r = Color.red(c).toFloat()
                var gC = Color.green(c).toFloat()
                var b = Color.blue(c).toFloat()

                // RF softening (horizontal blur approx on the fly)
                if (rf && isGlitch && (rfSoft > 0.001f || rfSmear > 0.001f)) {
                    val rad = 1 + (rfSoft * 3f).roundToInt()
                    var rr = 0f; var gg = 0f; var bb = 0f; var n = 0
                    for (k in -rad..rad) {
                        val xx = (sx + k).coerceIn(0, w - 1)
                        val cc = inp[srcRow + xx]; rr += Color.red(cc); gg += Color.green(cc); bb += Color.blue(cc); n++
                    }
                    val blurR = rr / n; val blurG = gg / n; val blurB = bb / n
                    val softMix = (rfSoft * 0.65f).coerceIn(0f, 1f)
                    r = lerp(r, blurR, softMix); gC = lerp(gC, blurG, softMix); b = lerp(b, blurB, softMix)
                    // smear: pull chroma to the right
                    if (rfSmear > 0.001f) {
                        val lag = (1 + (rfSmear * 8f).roundToInt())
                        val lc = inp[srcRow + (sx - lag).coerceIn(0, w - 1)]
                        val yMain = luma(r.roundToInt(), gC.roundToInt(), b.roundToInt())
                        val lumaLag = luma(Color.red(lc), Color.green(lc), Color.blue(lc))
                        val cr = Color.red(lc) - lumaLag
                        val cb = Color.blue(lc) - lumaLag
                        r = lerp(r, yMain + cr, rfSmear * 0.5f)
                        b = lerp(b, yMain + cb, rfSmear * 0.5f)
                    }
                }

                // RF crawl / color fringing
                if (rf && isGlitch) {
                    val crawl = sin((x * 0.35 + syBase * 0.21 + frame * 2.1)) * rfCrawl
                    r += (crawl * 26f * rfColor).toFloat()
                    b -= (crawl * 20f * rfColor).toFloat()
                    val offsetDesat = rfOffset.coerceIn(0f, 1f)
                    if (offsetDesat > 0.001f) {
                        val yy = luma(clamp255(r), clamp255(gC), clamp255(b))
                        val desat = (offsetDesat * 0.8f).coerceIn(0f, 1f)
                        r = lerp(r, yy, desat); gC = lerp(gC, yy, desat); b = lerp(b, yy, desat)
                        // noisy hue wander
                        val wander = (rnd.nextFloat() - 0.5f) * offsetDesat * 40f
                        r += wander; b -= wander
                    }
                    // RF color gain (saturation of chroma)
                    val yy = luma(clamp255(r), clamp255(gC), clamp255(b))
                    r = yy + (r - yy) * rfColor
                    gC = yy + (gC - yy) * rfColor
                    b = yy + (b - yy) * rfColor
                }

                // ghost
                if (abs(ghost) > 0.001f) {
                    val delayPx = (ghostDelay * 2.2f).roundToInt().coerceAtLeast(1)
                    val gx = (sx - delayPx).coerceIn(0, w - 1)
                    val gc = inp[srcRow + gx]
                    val gAmt = abs(ghost) * 0.35f
                    val sign = if (ghost < 0) -1f else 1f
                    r = r + (Color.red(gc) - 128f) * gAmt * sign
                    gC = gC + (Color.green(gc) - 128f) * gAmt * sign
                    b = b + (Color.blue(gc) - 128f) * gAmt * sign
                }

                // VCR tape wear / noise
                if (isVcr) {
                    val wearNoise = (rnd.nextFloat() - 0.5f) * tapeWear * 70f * genFactor
                    r += wearNoise; gC += wearNoise; b += wearNoise

                    // dropouts
                    val dropoutChance = (dropouts * 0.015f + headDirt * 0.01f + dirtBuildup * 0.012f) * speedFactor
                    if (dropRnd.nextFloat() < dropoutChance) {
                        val dropLen = (8 + rnd.nextInt(0, 120) * (0.2f + dropouts)).roundToInt()
                        val spanPos = (x % dropLen)
                        if (spanPos < dropLen * 0.7f) {
                            if (g.dropoutCompensation) {
                                // repeat previous line (DOC)
                                val prev = inp[((syBase - 1).coerceAtLeast(0)) * w + sx]
                                r = lerp(r, Color.red(prev).toFloat(), 0.85f)
                                gC = lerp(gC, Color.green(prev).toFloat(), 0.85f)
                                b = lerp(b, Color.blue(prev).toFloat(), 0.85f)
                            } else {
                                val white = rnd.nextFloat() > 0.5f
                                val nv = if (white) 245f else 18f
                                r = nv; gC = nv; b = nv
                            }
                        }
                    }

                    // scratches
                    for (si in scratchXs.indices) {
                        val sxp = scratchXs[si]
                        val dist = abs(x - sxp)
                        if (dist == 0) {
                            val sAmt = scratchStrength[si] * (0.4f + tapeWear * 0.6f)
                            val bright = if ((syBase + frame) % 7 < 2) 230f else 30f
                            r = lerp(r, bright, sAmt * 0.55f)
                            gC = lerp(gC, bright, sAmt * 0.55f)
                            b = lerp(b, bright, sAmt * 0.55f)
                        } else if (dist == 1) {
                            r = lerp(r, 140f, 0.15f * scratchStrength[si]); gC = lerp(gC, 140f, 0.15f * scratchStrength[si]); b = lerp(b, 140f, 0.15f * scratchStrength[si])
                        }
                    }

                    // creases (horizontal displacement / noise bands)
                    if (creaseHere) {
                        val cShift = ((rnd.nextFloat() - 0.5f) * w * 0.12f * creases).roundToInt()
                        val csx = (sx + cShift).mod(w).let { if (it < 0) it + w else it }
                        val cc = inp[srcRow + csx]
                        r = lerp(r, Color.red(cc).toFloat(), 0.7f)
                        gC = lerp(gC, Color.green(cc).toFloat(), 0.7f)
                        b = lerp(b, Color.blue(cc).toFloat(), 0.7f)
                        r += (rnd.nextFloat() - 0.5f) * 60f * creases
                    }

                    // mold bands
                    if (moldHere > 0.01f) {
                        val speck = rnd.nextFloat()
                        if (speck < moldHere * 0.18f) {
                            val nv = rnd.nextFloat() * 255f
                            r = lerp(r, nv, moldHere * 0.7f); gC = lerp(gC, nv, moldHere * 0.7f); b = lerp(b, nv, moldHere * 0.7f)
                        }
                        val darken = 1f - moldHere * 0.25f
                        r *= darken; gC *= darken; b *= darken
                    }

                    // sticky shed / tension jitter
                    if (sticky > 0.001f && rnd.nextFloat() < sticky * 0.005f) {
                        r = lerp(r, 200f, 0.4f); gC = lerp(gC, 200f, 0.4f); b = lerp(b, 200f, 0.4f)
                    }

                    // head mismatch: slight chroma/luma offset between "heads" (even/odd lines)
                    if (headMismatch > 0.001f) {
                        val head = syBase % 2
                        val mismatch = headMismatch * 10f
                        if (head == 0) { r += mismatch; b -= mismatch * 0.5f } else { r -= mismatch * 0.5f; b += mismatch }
                    }

                    // head switching noise at bottom
                    if (headSwitchLine) {
                        val nv = (rnd.nextFloat() - 0.5f) * 120f
                        r += nv; gC += nv; b += nv
                        val hs = (headSwitch * 16f).roundToInt()
                        val hsx = (sx + hs).coerceIn(0, w - 1)
                        val hc = inp[srcRow + hsx]
                        r = lerp(r, Color.red(hc).toFloat(), 0.5f)
                        gC = lerp(gC, Color.green(hc).toFloat(), 0.5f)
                        b = lerp(b, Color.blue(hc).toFloat(), 0.5f)
                    }

                    // vaseline smear: vertical blur-ish streaks
                    if (vaseline > 0.001f && x % 3 == 0) {
                        val up = inp[((syBase - 2).coerceAtLeast(0)) * w + sx]
                        val dn = inp[((syBase + 2).coerceAtMost(h - 1)) * w + sx]
                        val mix = vaseline * 0.25f
                        r = lerp(r, (Color.red(up) + Color.red(dn)) / 2f, mix)
                        gC = lerp(gC, (Color.green(up) + Color.green(dn)) / 2f, mix)
                        b = lerp(b, (Color.blue(up) + Color.blue(dn)) / 2f, mix)
                    }

                    // edge damage darkening / tearing
                    if (edgeMask > 0.01f) {
                        if (rnd.nextFloat() < edgeMask * 0.4f) {
                            r *= 0.2f; gC *= 0.2f; b *= 0.2f
                        }
                    }

                    // generation loss (soften/blur and noise a bit)
                    if (g.tapeGeneration > 0) {
                        val gen = g.tapeGeneration
                        val soften = gen * 0.08f
                        val left = inp[srcRow + (sx - 1).coerceAtLeast(0)]
                        val right = inp[srcRow + (sx + 1).coerceAtMost(w - 1)]
                        r = lerp(r, (Color.red(left) + Color.red(right)) / 2f, soften)
                        gC = lerp(gC, (Color.green(left) + Color.green(right)) / 2f, soften)
                        b = lerp(b, (Color.blue(left) + Color.blue(right)) / 2f, soften)
                    }
                }

                // Glitch (TV/reception): snow, signal loss
                if (isGlitch) {
                    val weak = (1f - signal).coerceIn(0f, 1f)
                    if (weak > 0.001f) {
                        val snowChance = weak * 0.35f
                        if (rnd.nextFloat() < snowChance) {
                            val nv = rnd.nextFloat() * 255f
                            val mix = weak * 0.9f
                            r = lerp(r, nv, mix); gC = lerp(gC, nv, mix); b = lerp(b, nv, mix)
                        }
                        val dropLine = rnd.nextFloat() < weak * 0.02f
                        if (dropLine) { r *= 0.2f; gC *= 0.2f; b *= 0.2f }
                    }
                }

                // brightness
                if (brightness > 0.001f) {
                    val lift = brightness * 95f
                    r += lift; gC += lift; b += lift
                }
                // hum
                if (humMod != 0f) { r += humMod; gC += humMod; b += humMod }

                out[row + x] = Color.rgb(clamp255(r), clamp255(gC), clamp255(b))
            }
        }

        return pixelsToBitmap(out, w, h)
    }

    /* ------------------------------ CRT ------------------------------ */

    private fun crt(src: Bitmap, c: CrtSettings): Bitmap {
        val w = src.width; val h = src.height
        val inp = src.toPixels()
        val out = IntArray(inp.size)
        val scan = c.scanlines.coerceIn(0f, 1f)
        val mask = c.mask.coerceIn(0f, 1f)
        val warp = c.warp.coerceIn(0f, 1f)
        val curve = c.curvature.coerceIn(0f, 1f)
        val bloom = c.bloom.coerceIn(0f, 1f)
        val halation = c.halation.coerceIn(0f, 1f)
        val boost = c.boost.coerceIn(0.5f, 2f)
        val vignette = c.vignette.coerceIn(0f, 1f)

        // Shader-specific flavor
        val (maskStyle, scanStrengthMul, bloomMul) = when (c.shader) {
            CrtShader.APERTURE -> Triple(1, 1.0f, 0.8f)    // aperture grille
            CrtShader.EASYMODE -> Triple(0, 0.8f, 0.6f)
            CrtShader.GLOW_GAUSS -> Triple(2, 0.7f, 1.2f)
            CrtShader.GLOW_LANCZOS -> Triple(2, 0.75f, 1.3f)
            CrtShader.HYLLIAN -> Triple(0, 1.1f, 0.7f)
            CrtShader.ROYALE -> Triple(1, 1.2f, 0.9f)
            CrtShader.SIM -> Triple(0, 0.9f, 0.7f)
        }
        val effectiveScan = (scan * scanStrengthMul).coerceIn(0f, 1f)

        // Bloom/halation prepass (cheap box blur of bright areas)
        val bloomSource = if (bloom > 0.001f || halation > 0.001f) boxBlur(inp, w, h, 2) else null

        val cx = w / 2f
        val cy = h / 2f
        val invW = 1f / max(1, w)
        val invH = 1f / max(1, h)

        for (y in 0 until h) {
            for (x in 0 until w) {
                // barrel warp
                val nx = (x - cx) * invW * 2f
                val ny = (y - cy) * invH * 2f
                val r2 = nx * nx + ny * ny
                val k = 1f + warp * 0.35f * r2 + curve * 0.15f * r2 * r2
                val sx = ((nx * k) * 0.5f + 0.5f) * (w - 1)
                val sy = ((ny * k) * 0.5f + 0.5f) * (h - 1)

                val sample = sampleBilinear(inp, w, h, sx, sy)
                var r = Color.red(sample).toFloat()
                var g = Color.green(sample).toFloat()
                var b = Color.blue(sample).toFloat()

                // scanlines
                if (effectiveScan > 0.001f) {
                    val scanPhase = (y % 2)
                    val scanMul = if (scanPhase == 0) 1f else (1f - effectiveScan * 0.55f)
                    // slight vertical subpixel shaping
                    val tri = 1f - effectiveScan * 0.15f * (if (scanPhase == 0) 0f else 1f)
                    r *= scanMul; g *= scanMul * (0.98f + 0.02f * tri); b *= scanMul
                }

                // phosphor mask
                if (mask > 0.001f) {
                    val m = when (maskStyle) {
                        1 -> { // aperture grille (RGB vertical stripes)
                            when (x % 3) { 0 -> floatArrayOf(1f, 1f - mask * 0.35f, 1f - mask * 0.35f)
                                1 -> floatArrayOf(1f - mask * 0.35f, 1f, 1f - mask * 0.35f)
                                else -> floatArrayOf(1f - mask * 0.35f, 1f - mask * 0.35f, 1f) }
                        }
                        2 -> { // shadow mask-ish stagger
                            val offset = if ((y / 2) % 2 == 0) 0 else 1
                            when ((x + offset) % 3) { 0 -> floatArrayOf(1f, 1f - mask * 0.28f, 1f - mask * 0.28f)
                                1 -> floatArrayOf(1f - mask * 0.28f, 1f, 1f - mask * 0.28f)
                                else -> floatArrayOf(1f - mask * 0.28f, 1f - mask * 0.28f, 1f) }
                        }
                        else -> { // slot mask / simple
                            val slot = ((x % 3) + (y % 2)) % 3
                            when (slot) { 0 -> floatArrayOf(1f, 1f - mask * 0.22f, 1f - mask * 0.18f)
                                1 -> floatArrayOf(1f - mask * 0.18f, 1f, 1f - mask * 0.22f)
                                else -> floatArrayOf(1f - mask * 0.22f, 1f - mask * 0.18f, 1f) }
                        }
                    }
                    r *= m[0]; g *= m[1]; b *= m[2]
                }

                // bloom / halation
                if (bloomSource != null) {
                    val bc = bloomSource[y * w + x]
                    val br = Color.red(bc).toFloat(); val bg = Color.green(bc).toFloat(); val bb = Color.blue(bc).toFloat()
                    val l = luma(br.toInt(), bg.toInt(), bb.toInt()) / 255f
                    if (bloom > 0.001f) {
                        val bAmt = bloom * bloomMul * 0.45f * l
                        r += br * bAmt; g += bg * bAmt; b += bb * bAmt
                    }
                    if (halation > 0.001f) {
                        val hAmt = halation * 0.25f * l
                        // halation tends reddish
                        r += br * hAmt * 1.2f; g += bg * hAmt * 0.4f; b += bb * hAmt * 0.2f
                    }
                }

                // vignette
                if (vignette > 0.001f) {
                    val vig = 1f - vignette * (r2 * 0.65f)
                    r *= vig; g *= vig; b *= vig
                }

                // out-of-bounds warp darkening
                if (sx < 0f || sx >= w - 1 || sy < 0f || sy >= h - 1) {
                    val edgeDist = min(min(sx, (w - 1) - sx), min(sy, (h - 1) - sy))
                    val fade = (edgeDist / 8f).coerceIn(0f, 1f)
                    r *= fade; g *= fade; b *= fade
                }

                // boost
                r *= boost; g *= boost; b *= boost

                out[y * w + x] = Color.rgb(clamp255(r), clamp255(g), clamp255(b))
            }
        }
        return pixelsToBitmap(out, w, h)
    }

    private fun sampleBilinear(p: IntArray, w: Int, h: Int, x: Float, y: Float): Int {
        val x0 = floor(x).toInt().coerceIn(0, w - 1)
        val y0 = floor(y).toInt().coerceIn(0, h - 1)
        val x1 = (x0 + 1).coerceIn(0, w - 1)
        val y1 = (y0 + 1).coerceIn(0, h - 1)
        val tx = (x - floor(x)).coerceIn(0f, 1f)
        val ty = (y - floor(y)).coerceIn(0f, 1f)
        val c00 = p[y0 * w + x0]; val c10 = p[y0 * w + x1]
        val c01 = p[y1 * w + x0]; val c11 = p[y1 * w + x1]
        fun ch(get: (Int) -> Int): Int {
            val top = get(c00) * (1f - tx) + get(c10) * tx
            val bot = get(c01) * (1f - tx) + get(c11) * tx
            return clamp255(top * (1f - ty) + bot * ty)
        }
        return Color.argb(255, ch { Color.red(it) }, ch { Color.green(it) }, ch { Color.blue(it) })
    }

    /* --------------------------- SCREEN LOOP ------------------------- */

    private fun screenLoop(src: Bitmap, s: ScreenLoopSettings): Bitmap {
        val w = src.width; val h = src.height
        val base = src.toPixels()
        var canvas = base.copyOf()
        val iterations = s.iterations.coerceIn(1, 16)
        val zoom = s.zoom.coerceIn(0.5f, 0.99f)
        val rot = Math.toRadians(s.rotate.toDouble()).toFloat()
        val driftX = s.driftX.coerceIn(-0.2f, 0.2f)
        val driftY = s.driftY.coerceIn(-0.2f, 0.2f)
        val softness = s.softness.coerceIn(0f, 1f)
        val colorDecay = s.color.coerceIn(0f, 1.5f)
        val ghost = s.ghost.coerceIn(0f, 0.5f)
        val lumaKey = s.lumaKey.coerceIn(0f, 1f)

        for (i in 0 until iterations) {
            val scale = zoom.pow(i + 1)
            val angle = rot * (i + 1)
            val dx = driftX * w * (i + 1)
            val dy = driftY * h * (i + 1)
            val next = IntArray(canvas.size)
            val cosA = cos(angle)
            val sinA = sin(angle)
            val cx = w / 2f
            val cy = h / 2f
            // feedback source: blur a bit more as iterations go
            val feedback = if (softness > 0.01f && i % 2 == 1) boxBlur(canvas, w, h, 1) else canvas

            for (y in 0 until h) {
                for (x in 0 until w) {
                    // inverse map from destination to source in feedback buffer
                    val fx = x - cx - dx
                    val fy = y - cy - dy
                    val sx = (fx * cosA + fy * sinA) / scale + cx
                    val sy = (-fx * sinA + fy * cosA) / scale + cy
                    val baseC = base[y * w + x]
                    val fbC = if (sx >= 0f && sx < w - 1 && sy >= 0f && sy < h - 1) {
                        sampleBilinear(feedback, w, h, sx, sy)
                    } else {
                        Color.rgb(0, 0, 0)
                    }
                    var fr = Color.red(fbC).toFloat() * colorDecay
                    var fg = Color.green(fbC).toFloat() * colorDecay
                    var fb = Color.blue(fbC).toFloat() * colorDecay
                    val luma = luma(fr.roundToInt().coerceIn(0, 255), fg.roundToInt().coerceIn(0, 255), fb.roundToInt().coerceIn(0, 255)) / 255f
                    val keyMix = if (luma < lumaKey) 0f else 1f
                    val mix = ((0.35f + ghost) * keyMix).coerceIn(0f, 1f)
                    val br = Color.red(baseC).toFloat()
                    val bg = Color.green(baseC).toFloat()
                    val bb = Color.blue(baseC).toFloat()
                    next[y * w + x] = Color.rgb(
                        clamp255(br * (1f - mix) + fr * mix),
                        clamp255(bg * (1f - mix) + fg * mix),
                        clamp255(bb * (1f - mix) + fb * mix)
                    )
                }
            }
            canvas = next
        }
        return pixelsToBitmap(canvas, w, h)
    }
}
