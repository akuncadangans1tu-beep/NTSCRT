package com.ntscrt.android.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import com.ntscrt.android.pipeline.AppSettings
import com.ntscrt.android.pipeline.CrtShader
import com.ntscrt.android.pipeline.CropRatio
import com.ntscrt.android.pipeline.DownscaleMethod
import com.ntscrt.android.pipeline.Panel
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A direct Canvas port of the Windows egui window.
 *
 * The old Android attempt used stock Compose/Material widgets. That made a
 * different application even though the labels were similar. This view uses
 * the Windows geometry, colors, spacing, tiny controls, blue sliders, fixed
 * sidebar and compare preview directly, so the first frame is recognizably
 * NTSCRT instead of a generic Android form.
 */
class NtscrtView(
    context: Context,
    private val presetNames: List<String>,
    private val onSettingsChanged: (AppSettings) -> Unit,
    private val onOpenImage: () -> Unit,
    private val onClear: () -> Unit,
    private val onPresetMenu: () -> Unit,
    private val onExport: () -> Unit
) : View(context) {
    private data class Hit(
        val rect: RectF,
        val tap: () -> Unit,
        val drag: ((Float) -> Unit)? = null
    )

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hits = mutableListOf<Hit>()
    private val textTypeface = Typeface.create("sans", Typeface.NORMAL)
    private val boldTypeface = Typeface.create("sans", Typeface.BOLD)

    private var settings = AppSettings()
    private var source: Bitmap? = null
    private var processed: Bitmap? = null
    private var sourceName: String? = null
    private var error: String? = null
    private var processing = false

    private var sidebarWidth = 0f
    private var unit = 1f
    private var scrollY = 0f
    private var contentBottom = 0f
    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var moved = false
    private var activeHit: Hit? = null

    private val background = Color.rgb(17, 20, 22)
    private val titleBar = Color.rgb(27, 32, 34)
    private val sidebar = Color.rgb(37, 41, 43)
    private val sidebarRule = Color.rgb(58, 62, 64)
    private val text = Color.rgb(226, 229, 229)
    private val muted = Color.rgb(165, 170, 171)
    private val faint = Color.rgb(119, 125, 127)
    private val control = Color.rgb(58, 62, 64)
    private val controlDark = Color.rgb(48, 52, 54)
    private val blue = Color.rgb(22, 133, 229)
    private val blueBright = Color.rgb(49, 158, 255)
    private val imageBlack = Color.rgb(5, 6, 7)
    private val warm = Color.rgb(224, 179, 109)

    fun setState(nextSettings: AppSettings, nextSource: Bitmap?, nextProcessed: Bitmap?, nextName: String?) {
        settings = nextSettings
        source = nextSource
        processed = nextProcessed
        sourceName = nextName
        invalidate()
    }

    fun showProcessing(value: Boolean) {
        processing = value
        invalidate()
    }

    fun setError(value: String?) {
        error = value
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        sidebarWidth = min(width * 0.29f, dp(360f)).coerceAtLeast(dp(220f)).coerceAtMost(width * 0.48f)
        unit = sidebarWidth / 294f
        hits.clear()
        canvas.drawColor(background)
        drawSidebar(canvas)
        drawWorkspace(canvas)
    }

    private fun drawSidebar(canvas: Canvas) {
        paint.color = sidebar
        paint.style = Paint.Style.FILL
        canvas.drawRect(0f, 0f, sidebarWidth, height.toFloat(), paint)

        canvas.save()
        canvas.clipRect(0f, 0f, sidebarWidth, height.toFloat())
        canvas.translate(0f, -scrollY)
        var y = 12f * unit
        val pad = 14f * unit

        drawText(canvas, "Source", pad, y + 11f * unit, 12f, text, true)
        y += 24f * unit
        drawButton(canvas, "Open…", pad, y, 54f * unit, 23f * unit, false, onOpenImage)
        if (source != null) drawSidebarTextButton(canvas, "Clear", pad + 59f * unit, y, onClear)
        y += 31f * unit
        if (source != null && sourceName != null) {
            drawText(canvas, sourceName!!, pad, y, 10f, text)
            y += 14f * unit
            drawText(canvas, "${source!!.width} × ${source!!.height} px", pad, y, 9f, muted)
            y += 16f * unit
        } else {
            drawText(canvas, "Open a picture (PNG, JPEG, HEIC)", pad, y, 9f, muted)
            y += 17f * unit
        }
        error?.let {
            drawText(canvas, it, pad, y, 9f, Color.rgb(255, 128, 112))
            y += 16f * unit
        }
        y = rule(canvas, y)

        y = drawHeader(canvas, Panel.CROP, "Crop", settings.crop.enabled, { onSettingsChanged(settings.copy(crop = settings.crop.copy(enabled = it))) }, null, y)
        if (Panel.CROP in settings.openPanels) y = drawCrop(canvas, y)
        y = rule(canvas, y)

        y = drawHeader(canvas, Panel.DOWNSCALE, "Downscale before shader", settings.downscaleEnabled, { onSettingsChanged(settings.copy(downscaleEnabled = it)) }, null, y)
        if (Panel.DOWNSCALE in settings.openPanels) y = drawDownscale(canvas, y)
        y = rule(canvas, y)

        y = drawHeader(canvas, Panel.DIGITAL, "Digital video", settings.digital.enabled, { onSettingsChanged(settings.copy(digital = settings.digital.copy(enabled = it))) }, { onSettingsChanged(settings.copy(digital = settings.digital.copy(enabled = false))) }, y)
        if (Panel.DIGITAL in settings.openPanels) y = drawDigital(canvas, y)
        y = rule(canvas, y)

        y = drawHeader(canvas, Panel.NTSC, "VHS (ntsc-rs)", settings.ntsc.enabled, { onSettingsChanged(settings.copy(ntsc = settings.ntsc.copy(enabled = it))) }, { onSettingsChanged(settings.resetNtsc()) }, y)
        if (Panel.NTSC in settings.openPanels) y = drawNtsc(canvas, y)
        y = rule(canvas, y)

        y = drawHeader(canvas, Panel.VCR, "VCR", settings.glitch.vcr, { onSettingsChanged(settings.copy(glitch = settings.glitch.copy(vcr = it))) }, { onSettingsChanged(settings.copy(glitch = settings.glitch.copy(vcr = false))) }, y)
        if (Panel.VCR in settings.openPanels) y = drawVcr(canvas, y)
        y = rule(canvas, y)

        y = drawHeader(canvas, Panel.GLITCH, "Glitch", settings.glitch.enabled, { onSettingsChanged(settings.copy(glitch = settings.glitch.copy(enabled = it))) }, { onSettingsChanged(settings.resetGlitch()) }, y)
        if (Panel.GLITCH in settings.openPanels) y = drawGlitch(canvas, y)
        y = rule(canvas, y)

        y = drawHeader(canvas, Panel.CRT, "CRT", settings.crt.enabled, { onSettingsChanged(settings.copy(crt = settings.crt.copy(enabled = it))) }, { onSettingsChanged(settings.copy(crt = settings.crt.copy(enabled = false))) }, y)
        if (Panel.CRT in settings.openPanels) y = drawCrt(canvas, y)
        y += 22f * unit
        contentBottom = y
        canvas.restore()

        val maxScroll = max(0f, contentBottom - height + 8f * unit)
        scrollY = scrollY.coerceIn(0f, maxScroll)
        if (maxScroll > 0f) {
            val trackX = sidebarWidth - 5f * unit
            val trackH = height.toFloat()
            val thumbH = max(28f * unit, trackH * height / contentBottom)
            val thumbY = (trackH - thumbH) * (scrollY / maxScroll)
            paint.color = Color.rgb(116, 121, 123)
            canvas.drawRoundRect(RectF(trackX - 3f * unit, thumbY, trackX + 1f * unit, thumbY + thumbH), 2f * unit, 2f * unit, paint)
        }
    }

    private fun drawWorkspace(canvas: Canvas) {
        val titleH = 35f * unit
        val toolbarH = 55f * unit
        paint.color = titleBar
        paint.style = Paint.Style.FILL
        canvas.drawRect(sidebarWidth, 0f, width.toFloat(), titleH, paint)
        drawText(canvas, "NTSCRT", sidebarWidth + 14f * unit, 22f * unit, 12f, text, true)

        val exportW = 58f * unit
        val presetW = 62f * unit
        drawTextButton(canvas, "Export…", width - exportW - 10f * unit, 7f * unit, onExport)
        drawTextButton(canvas, "Preset ▾", width - exportW - presetW, 7f * unit, onPresetMenu)

        val preview = RectF(sidebarWidth, titleH, width.toFloat(), height - toolbarH)
        paint.color = imageBlack
        canvas.drawRect(preview, paint)
        drawPreview(canvas, preview)
        drawToolbar(canvas, toolbarH)
    }

    private fun drawPreview(canvas: Canvas, area: RectF) {
        val image = processed
        if (image == null) {
            drawText(canvas, "NTSCRT", area.centerX() - 45f * unit, area.centerY(), 42f, Color.rgb(51, 56, 58), true)
            drawText(canvas, "Open a picture", area.centerX() - 42f * unit, area.centerY() + 23f * unit, 12f, faint)
            return
        }
        val imageRatio = image.width.toFloat() / image.height.coerceAtLeast(1)
        val boxRatio = area.width() / area.height().coerceAtLeast(1f)
        val imageW: Float
        val imageH: Float
        if (imageRatio > boxRatio) {
            imageW = area.width()
            imageH = imageW / imageRatio
        } else {
            imageH = area.height()
            imageW = imageH * imageRatio
        }
        val left = area.left + (area.width() - imageW) / 2f
        val top = area.top + (area.height() - imageH) / 2f
        val dst = RectF(left, top, left + imageW, top + imageH)
        paint.isFilterBitmap = false
        canvas.drawBitmap(image, null, dst, paint)
        val original = source
        if (settings.compare && original != null) {
            val splitX = dst.left + dst.width() * settings.split
            canvas.save()
            canvas.clipRect(splitX, dst.top, dst.right, dst.bottom)
            canvas.drawBitmap(original, null, dst, paint)
            canvas.restore()
            paint.color = blueBright
            paint.strokeWidth = max(1f, unit * 1.2f)
            canvas.drawLine(splitX, dst.top, splitX, dst.bottom, paint)
        }
        if (processing) {
            paint.color = Color.argb(215, 36, 40, 42)
            canvas.drawRoundRect(RectF(area.centerX() - 53f * unit, area.top + 10f * unit, area.centerX() + 53f * unit, area.top + 34f * unit), 3f * unit, 3f * unit, paint)
            drawText(canvas, "Processing…", area.centerX() - 36f * unit, area.top + 26f * unit, 10f, warm)
        }
    }

    private fun drawToolbar(canvas: Canvas, toolbarH: Float) {
        val y0 = height - toolbarH
        paint.color = titleBar
        canvas.drawRect(sidebarWidth, y0, width.toFloat(), height.toFloat(), paint)
        var x = sidebarWidth + 12f * unit
        x = drawToolbarButton(canvas, "Compare", x, y0 + 8f * unit, settings.compare) { onSettingsChanged(settings.copy(compare = !settings.compare)) }
        x += 5f * unit
        x = drawToolbarButton(canvas, "Integer scale", x, y0 + 8f * unit, settings.integerScale) { onSettingsChanged(settings.copy(integerScale = !settings.integerScale)) }
        x += 5f * unit
        drawToolbarButton(canvas, "Live noise", x, y0 + 8f * unit, settings.liveNoise) { onSettingsChanged(settings.copy(liveNoise = !settings.liveNoise)) }

        val fitX = width - 35f * unit
        drawTextButton(canvas, "Fit", fitX, y0 + 8f * unit) { onSettingsChanged(settings.copy(zoom = 1f)) }
        drawText(canvas, "${(settings.zoom * 100f).roundToInt()}%", fitX - 39f * unit, y0 + 22f * unit, 9f, text)
        drawText(canvas, "Zoom", fitX - 89f * unit, y0 + 22f * unit, 9f, muted)
        val lineL = fitX - 83f * unit
        val lineR = fitX - 44f * unit
        drawToolbarSlider(canvas, lineL, lineR, y0 + 18f * unit, settings.zoom, 1f, 4f) { value -> onSettingsChanged(settings.copy(zoom = value)) }
        drawText(canvas, "Crop → Digital video → NTSC → Downscale → VCR / Glitch → CRT", sidebarWidth + 12f * unit, height - 8f * unit, 8f, faint)
    }

    private fun drawHeader(
        canvas: Canvas,
        panel: Panel,
        label: String,
        enabled: Boolean?,
        onEnabled: ((Boolean) -> Unit)?,
        reset: (() -> Unit)?,
        y: Float
    ): Float {
        val pad = 14f * unit
        sidebarHit(RectF(0f, y, sidebarWidth, y + 31f * unit)) { onSettingsChanged(settings.toggle(panel)) }
        drawText(canvas, if (panel in settings.openPanels) "⌄" else "›", pad, y + 20f * unit, 16f, muted)
        drawText(canvas, label, pad + 16f * unit, y + 19f * unit, 12f, text, true)
        if (reset != null) drawSidebarTextButton(canvas, "Reset", sidebarWidth - 80f * unit, y + 5f * unit, reset)
        if (enabled != null && onEnabled != null) {
            val r = RectF(sidebarWidth - 50f * unit, y + 6f * unit, sidebarWidth - 10f * unit, y + 26f * unit)
            drawSwitch(canvas, r.left, r.top, enabled)
            sidebarHit(r) { onEnabled(!enabled) }
        }
        return y + 31f * unit
    }

    private fun drawCrop(canvas: Canvas, startY: Float): Float {
        var y = startY
        val pad = 14f * unit
        drawText(canvas, "Aspect ratio", pad, y + 10f * unit, 9f, muted)
        y += 15f * unit
        for (ratio in CropRatio.values()) {
            val w = 43f * unit
            drawButton(canvas, ratio.display, pad, y, w, 22f * unit, settings.crop.ratio == ratio && settings.crop.enabled) {
                onSettingsChanged(settings.copy(crop = settings.crop.copy(enabled = true, ratio = ratio)))
            }
            y += 25f * unit
        }
        y = slider(canvas, "Left / right", settings.crop.x, 0f, 1f, "", y) { onSettingsChanged(settings.copy(crop = settings.crop.copy(x = it))) }
        y = slider(canvas, "Up / down", settings.crop.y, 0f, 1f, "", y) { onSettingsChanged(settings.copy(crop = settings.crop.copy(y = it))) }
        y = slider(canvas, "Zoom in", settings.crop.scale, 1f, 8f, "×", y) { onSettingsChanged(settings.copy(crop = settings.crop.copy(scale = it))) }
        drawSidebarTextButton(canvas, "Center", pad, y, { onSettingsChanged(settings.copy(crop = settings.crop.copy(x = .5f, y = .5f))) })
        return y + 28f * unit
    }

    private fun drawDownscale(canvas: Canvas, startY: Float): Float {
        var y = startY
        val pad = 14f * unit
        drawText(canvas, "Target resolution", pad, y + 10f * unit, 9f, muted)
        y += 14f * unit
        drawCombo(canvas, "VGA (320 × 240)", y) {}
        y += 29f * unit
        drawText(canvas, "W", pad, y + 14f * unit, 9f, muted)
        drawValue(canvas, settings.downscaleWidth.toString(), pad + 15f * unit, y, 49f * unit)
        drawText(canvas, "H", pad + 71f * unit, y + 14f * unit, 9f, muted)
        val h = (240f * settings.downscaleWidth / 320f).toInt().coerceAtLeast(2)
        drawValue(canvas, h.toString(), pad + 86f * unit, y, 49f * unit)
        y += 29f * unit
        drawText(canvas, "Sampling", pad, y + 10f * unit, 9f, muted)
        y += 15f * unit
        for (method in DownscaleMethod.values()) {
            val label = when (method) {
                DownscaleMethod.CHUNKY -> "Nearest"
                DownscaleMethod.SMOOTH -> "Smooth"
                DownscaleMethod.BILINEAR -> "Bilinear"
                DownscaleMethod.BICUBIC -> "Bicubic"
                DownscaleMethod.LANCZOS -> "Lanczos"
            }
            val w = when (method) {
                DownscaleMethod.CHUNKY -> 56f
                DownscaleMethod.SMOOTH -> 49f
                DownscaleMethod.BILINEAR -> 57f
                DownscaleMethod.BICUBIC -> 50f
                DownscaleMethod.LANCZOS -> 48f
            } * unit
            drawButton(canvas, label, pad, y, w, 22f * unit, method == settings.downscaleMethod) { onSettingsChanged(settings.copy(downscaleMethod = method)) }
            y += 25f * unit
        }
        return y + 3f * unit
    }

    private fun drawDigital(canvas: Canvas, startY: Float): Float {
        var y = startY
        val d = settings.digital
        y = subheading(canvas, "Capture", y)
        y = slider(canvas, "Frame rate", d.frameRate, 1f, 60f, " fps", y) { onSettingsChanged(settings.copy(digital = d.copy(frameRate = it))) }
        y = comboRow(canvas, "Fields", listOf("Progressive", "One field", "Woven fields", "Blended fields"), d.fields, y) { onSettingsChanged(settings.copy(digital = d.copy(fields = (d.fields + 1) % 4))) }
        y = comboRow(canvas, "Sensor", listOf("Three chips", "One chip (webcam)", "One chip (camcorder)"), d.sensor, y) { onSettingsChanged(settings.copy(digital = d.copy(sensor = (d.sensor + 1) % 3))) }
        y = slider(canvas, "Aliasing", d.aliasing, 0f, 1f, "", y, true) { onSettingsChanged(settings.copy(digital = d.copy(aliasing = it))) }
        y = slider(canvas, "Sensor noise", d.sensorNoise, 0f, 1f, "", y, true) { onSettingsChanged(settings.copy(digital = d.copy(sensorNoise = it))) }
        y = slider(canvas, "Low-light noise", d.lowLightNoise, 0f, 1f, "", y, true) { onSettingsChanged(settings.copy(digital = d.copy(lowLightNoise = it))) }
        y = subheading(canvas, "Picture", y)
        y = slider(canvas, "CCD response", d.ccdResponse, 0f, 1f, "", y, true) { onSettingsChanged(settings.copy(digital = d.copy(ccdResponse = it))) }
        y = slider(canvas, "White balance", d.whiteBalance, -1f, 1f, "", y) { onSettingsChanged(settings.copy(digital = d.copy(whiteBalance = it))) }
        y = slider(canvas, "Tint", d.tint, -1f, 1f, "", y) { onSettingsChanged(settings.copy(digital = d.copy(tint = it))) }
        y = slider(canvas, "Saturation", d.saturation, 0f, 2f, "×", y) { onSettingsChanged(settings.copy(digital = d.copy(saturation = it))) }
        y = slider(canvas, "Sharpening", d.sharpening, 0f, 1f, "", y, true) { onSettingsChanged(settings.copy(digital = d.copy(sharpening = it))) }
        y = subheading(canvas, "Compression", y)
        y = comboRow(canvas, "Codec", listOf("DCT (MPEG, DV)", "Block colors (Video 1)"), d.codec, y) { onSettingsChanged(settings.copy(digital = d.copy(codec = (d.codec + 1) % 2))) }
        y = slider(canvas, "Quality", d.quality, 0f, 1f, "", y, true) { onSettingsChanged(settings.copy(digital = d.copy(quality = it))) }
        return slider(canvas, "Data loss", d.dataLoss, 0f, 1f, "", y, true) { onSettingsChanged(settings.copy(digital = d.copy(dataLoss = it))) }
    }

    private fun drawNtsc(canvas: Canvas, startY: Float): Float {
        var y = startY
        val n = settings.ntsc
        val pad = 14f * unit
        drawText(canvas, "Settings (26 top-level)", pad, y + 10f * unit, 9f, muted)
        y += 17f * unit
        y = valueRow(canvas, "Random seed", n.randomSeed.toString(), y)
        y = comboLabel(canvas, "Use field", "Interleaved (upper first)", y)
        y = comboLabel(canvas, "Lowpass filter type", if (n.filterType == 1) "Butterworth (sharper)" else "Constant K (blurry)", y)
        y = comboLabel(canvas, "Input luma filter", "Notch", y)
        y = comboLabel(canvas, "Chroma low-pass in", "Full", y)
        y = slider(canvas, "Composite signal sharpening", n.horizontalIntensity, .125f, 3f, "×", y) { onSettingsChanged(settings.copy(ntsc = n.copy(horizontalIntensity = it))) }
        y = toggleRow(canvas, "Composite signal noise", n.compositeNoise, y) { onSettingsChanged(settings.copy(ntsc = n.copy(compositeNoise = it))) }
        y = slider(canvas, "Intensity", n.compositeNoiseIntensity, 0f, 1f, "", y, true) { onSettingsChanged(settings.copy(ntsc = n.copy(compositeNoiseIntensity = it))) }
        y = slider(canvas, "Frequency", n.compositeNoiseFrequency, 0f, 1f, "", y, true) { onSettingsChanged(settings.copy(ntsc = n.copy(compositeNoiseFrequency = it))) }
        y = slider(canvas, "Detail", n.snow, 0f, 4f, "", y) { onSettingsChanged(settings.copy(ntsc = n.copy(snow = it))) }
        y = slider(canvas, "Snow", n.snow, 0f, 1f, "", y, true) { onSettingsChanged(settings.copy(ntsc = n.copy(snow = it))) }
        y = subheading(canvas, "Luma", y)
        y = toggleRow(canvas, "Luma noise", n.lumaNoise, y) { onSettingsChanged(settings.copy(ntsc = n.copy(lumaNoise = it))) }
        y = slider(canvas, "Luma intensity", n.lumaNoiseIntensity, 0f, 1f, "", y, true) { onSettingsChanged(settings.copy(ntsc = n.copy(lumaNoiseIntensity = it))) }
        y = slider(canvas, "Luma smear", n.lumaSmear, 0f, 1f, "", y, true) { onSettingsChanged(settings.copy(ntsc = n.copy(lumaSmear = it))) }
        y = subheading(canvas, "Chroma", y)
        y = toggleRow(canvas, "Chroma noise", n.chromaNoise, y) { onSettingsChanged(settings.copy(ntsc = n.copy(chromaNoise = it))) }
        y = slider(canvas, "Chroma intensity", n.chromaNoiseIntensity, 0f, 1f, "", y, true) { onSettingsChanged(settings.copy(ntsc = n.copy(chromaNoiseIntensity = it))) }
        return slider(canvas, "Chroma loss", n.chromaLoss, 0f, 1f, "", y, true) { onSettingsChanged(settings.copy(ntsc = n.copy(chromaLoss = it))) }
    }

    private fun drawVcr(canvas: Canvas, startY: Float): Float {
        var y = startY
        val g = settings.glitch
        y = subheading(canvas, "Tape", y)
        y = comboLabel(canvas, "Recorded at", listOf("SP", "LP", "EP").getOrElse(g.tapeSpeed) { "SP" }, y)
        y = slider(canvas, "Wear", g.tapeWear, 0f, 1f, "", y, true) { onSettingsChanged(settings.copy(glitch = g.copy(tapeWear = it))) }
        y = slider(canvas, "Oxide flaws", g.dropouts, 0f, 1f, "", y, true) { onSettingsChanged(settings.copy(glitch = g.copy(dropouts = it))) }
        y = slider(canvas, "Scratches", g.scratches, 0f, 1f, "", y, true) { onSettingsChanged(settings.copy(glitch = g.copy(scratches = it))) }
        y = slider(canvas, "Creases", g.creases, 0f, 1f, "", y, true) { onSettingsChanged(settings.copy(glitch = g.copy(creases = it))) }
        y = subheading(canvas, "Deck", y)
        y = slider(canvas, "Head wear", g.headWear, 0f, 1f, "", y, true) { onSettingsChanged(settings.copy(glitch = g.copy(headWear = it))) }
        y = slider(canvas, "Head dirt", g.headDirt, 0f, 1f, "", y, true) { onSettingsChanged(settings.copy(glitch = g.copy(headDirt = it))) }
        y = slider(canvas, "Flutter", g.flutter, 0f, 1f, "", y, true) { onSettingsChanged(settings.copy(glitch = g.copy(flutter = it))) }
        return slider(canvas, "Tracking", g.tracking, -1f, 1f, "", y) { onSettingsChanged(settings.copy(glitch = g.copy(tracking = it))) }
    }

    private fun drawGlitch(canvas: Canvas, startY: Float): Float {
        var y = startY
        val g = settings.glitch
        y = subheading(canvas, "Connection", y)
        y = slider(canvas, "Signal strength", g.signalStrength, 0f, 1f, "", y, true) { onSettingsChanged(settings.copy(glitch = g.copy(signalStrength = it))) }
        y = slider(canvas, "Vertical hold", g.verticalHold, -1f, 1f, "", y) { onSettingsChanged(settings.copy(glitch = g.copy(verticalHold = it))) }
        y = slider(canvas, "Horizontal hold", g.horizontalHold, -1f, 1f, "", y) { onSettingsChanged(settings.copy(glitch = g.copy(horizontalHold = it))) }
        y = slider(canvas, "Brightness", g.brightness, 0f, 1f, "", y, true) { onSettingsChanged(settings.copy(glitch = g.copy(brightness = it))) }
        y = slider(canvas, "Ghost", g.ghost, -1f, 1f, "", y) { onSettingsChanged(settings.copy(glitch = g.copy(ghost = it))) }
        y = slider(canvas, "Ghost delay", g.ghostDelay, .2f, 12f, " µs", y) { onSettingsChanged(settings.copy(glitch = g.copy(ghostDelay = it))) }
        return slider(canvas, "Hum", g.hum, 0f, 1f, "", y, true) { onSettingsChanged(settings.copy(glitch = g.copy(hum = it))) }
    }

    private fun drawCrt(canvas: Canvas, startY: Float): Float {
        var y = startY
        val c = settings.crt
        y = comboLabel(canvas, "Shader", c.shader.display, y)
        y = slider(canvas, "Bloom", c.bloom, 0f, 1f, "", y, true) { onSettingsChanged(settings.copy(crt = c.copy(bloom = it))) }
        y = slider(canvas, "Boost", c.boost, .5f, 2f, "×", y) { onSettingsChanged(settings.copy(crt = c.copy(boost = it))) }
        y = slider(canvas, "Curvature", c.curvature, 0f, 1f, "", y, true) { onSettingsChanged(settings.copy(crt = c.copy(curvature = it))) }
        y = slider(canvas, "Mask", c.mask, 0f, 1f, "", y, true) { onSettingsChanged(settings.copy(crt = c.copy(mask = it))) }
        return slider(canvas, "Warp", c.warp, 0f, 1f, "", y, true) { onSettingsChanged(settings.copy(crt = c.copy(warp = it))) }
    }

    private fun rule(canvas: Canvas, y: Float): Float {
        val pad = 14f * unit
        paint.color = sidebarRule
        paint.strokeWidth = unit
        canvas.drawLine(pad, y + 5f * unit, sidebarWidth - pad, y + 5f * unit, paint)
        return y + 15f * unit
    }

    private fun subheading(canvas: Canvas, label: String, y: Float): Float {
        drawText(canvas, label, 14f * unit, y + 12f * unit, 10f, muted, true)
        return y + 19f * unit
    }

    private fun valueRow(canvas: Canvas, label: String, value: String, y: Float): Float {
        drawText(canvas, label, 14f * unit, y + 12f * unit, 9f, text)
        drawValue(canvas, value, sidebarWidth - 62f * unit, y, 48f * unit)
        return y + 28f * unit
    }

    private fun comboLabel(canvas: Canvas, label: String, value: String, y: Float): Float {
        drawText(canvas, label, 14f * unit, y + 10f * unit, 9f, muted)
        drawCombo(canvas, value, y + 14f * unit) {}
        return y + 43f * unit
    }

    private fun comboRow(canvas: Canvas, label: String, options: List<String>, index: Int, y: Float, next: () -> Unit): Float {
        drawText(canvas, label, 14f * unit, y + 10f * unit, 9f, muted)
        drawCombo(canvas, options.getOrElse(index) { options.first() }, y + 14f * unit, next)
        return y + 43f * unit
    }

    private fun toggleRow(canvas: Canvas, label: String, checked: Boolean, y: Float, onChange: (Boolean) -> Unit): Float {
        val r = RectF(14f * unit, y + 3f * unit, 54f * unit, y + 23f * unit)
        drawSwitch(canvas, r.left, r.top, checked)
        sidebarHit(r) { onChange(!checked) }
        drawText(canvas, label, 61f * unit, y + 17f * unit, 10f, text)
        return y + 28f * unit
    }

    private fun slider(
        canvas: Canvas,
        label: String,
        value: Float,
        minValue: Float,
        maxValue: Float,
        suffix: String,
        y: Float,
        percent: Boolean = false,
        showSlider: Boolean = true,
        onValue: (Float) -> Unit
    ): Float {
        val pad = 14f * unit
        drawText(canvas, label, pad, y + 10f * unit, 9f, text)
        val shown = if (percent) "${(value.coerceIn(0f, 1f) * 100f).roundToInt()}%" else formatValue(value) + suffix
        drawValue(canvas, shown, sidebarWidth - 62f * unit, y, 48f * unit)
        if (!showSlider) return y + 25f * unit
        val left = pad
        val right = sidebarWidth - pad
        val trackY = y + 20f * unit
        paint.strokeWidth = max(2f, 2f * unit)
        paint.color = controlDark
        canvas.drawLine(left, trackY, right, trackY, paint)
        val fraction = ((value - minValue) / (maxValue - minValue)).coerceIn(0f, 1f)
        val knobX = left + fraction * (right - left)
        paint.color = blue
        canvas.drawLine(left, trackY, knobX, trackY, paint)
        paint.color = Color.rgb(229, 233, 233)
        canvas.drawCircle(knobX, trackY, 5f * unit, paint)
        sidebarHit(RectF(left, trackY - 11f * unit, right, trackY + 11f * unit), {}, { x ->
            val f = ((x - left) / (right - left)).coerceIn(0f, 1f)
            onValue(minValue + (maxValue - minValue) * f)
        })
        return y + 35f * unit
    }

    private fun drawButton(canvas: Canvas, label: String, x: Float, y: Float, w: Float, h: Float, selected: Boolean, onClick: () -> Unit) {
        paint.color = if (selected) blue else control
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(RectF(x, y, x + w, y + h), 3f * unit, 3f * unit, paint)
        drawText(canvas, label, x + 7f * unit, y + h / 2f + 3f * unit, 9f, Color.WHITE)
        sidebarHit(RectF(x, y, x + w, y + h), onClick)
    }

    private fun drawToolbarButton(canvas: Canvas, label: String, x: Float, y: Float, selected: Boolean, onClick: () -> Unit): Float {
        val w = (label.length * 5.7f + 17f) * unit
        paint.color = if (selected) blue else control
        canvas.drawRoundRect(RectF(x, y, x + w, y + 23f * unit), 3f * unit, 3f * unit, paint)
        drawText(canvas, label, x + 7f * unit, y + 15f * unit, 9f, Color.WHITE)
        workspaceHit(RectF(x, y, x + w, y + 23f * unit), onClick)
        return x + w
    }

    private fun drawTextButton(canvas: Canvas, label: String, x: Float, y: Float, onClick: () -> Unit) {
        drawText(canvas, label, x + 3f * unit, y + 15f * unit, 9f, muted)
        workspaceHit(RectF(x, y, x + (label.length * 6f + 12f) * unit, y + 23f * unit), onClick)
    }

    private fun drawSidebarTextButton(canvas: Canvas, label: String, x: Float, y: Float, onClick: () -> Unit) {
        drawText(canvas, label, x + 3f * unit, y + 15f * unit, 9f, muted)
        sidebarHit(RectF(x, y, x + (label.length * 6f + 12f) * unit, y + 23f * unit), onClick)
    }

    private fun drawCombo(canvas: Canvas, value: String, y: Float, onClick: () -> Unit = {}) {
        val pad = 14f * unit
        val r = RectF(pad, y, sidebarWidth - pad, y + 23f * unit)
        paint.color = control
        canvas.drawRoundRect(r, 3f * unit, 3f * unit, paint)
        drawText(canvas, value, r.left + 7f * unit, r.top + 15f * unit, 9f, text)
        drawText(canvas, "⌄", r.right - 14f * unit, r.top + 15f * unit, 11f, muted)
        sidebarHit(r, onClick)
    }

    private fun drawValue(canvas: Canvas, value: String, x: Float, y: Float, w: Float) {
        val r = RectF(x, y, x + w, y + 20f * unit)
        paint.color = controlDark
        canvas.drawRoundRect(r, 3f * unit, 3f * unit, paint)
        drawText(canvas, value, r.right - 6f * unit, r.top + 14f * unit, 9f, text, alignRight = true)
    }

    private fun drawSwitch(canvas: Canvas, x: Float, y: Float, checked: Boolean) {
        paint.color = if (checked) blue else controlDark
        canvas.drawRoundRect(RectF(x, y, x + 40f * unit, y + 20f * unit), 10f * unit, 10f * unit, paint)
        paint.color = Color.rgb(231, 234, 234)
        val cx = if (checked) x + 31f * unit else x + 9f * unit
        canvas.drawCircle(cx, y + 10f * unit, 7.5f * unit, paint)
    }

    private fun drawToolbarSlider(canvas: Canvas, left: Float, right: Float, y: Float, value: Float, minValue: Float, maxValue: Float, onValue: (Float) -> Unit) {
        paint.strokeWidth = max(2f, unit * 2f)
        paint.color = controlDark
        canvas.drawLine(left, y, right, y, paint)
        val f = ((value - minValue) / (maxValue - minValue)).coerceIn(0f, 1f)
        val x = left + (right - left) * f
        paint.color = blue
        canvas.drawLine(left, y, x, y, paint)
        paint.color = Color.WHITE
        canvas.drawCircle(x, y, 4f * unit, paint)
        workspaceHit(RectF(left, y - 10f * unit, right, y + 10f * unit), {}, { dragX ->
            onValue(minValue + (maxValue - minValue) * ((dragX - left) / (right - left)).coerceIn(0f, 1f))
        })
    }

    private fun drawText(canvas: Canvas, value: String, x: Float, baseline: Float, size: Float, color: Int, bold: Boolean = false, alignRight: Boolean = false) {
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.textSize = size * unit
        paint.typeface = if (bold) boldTypeface else textTypeface
        paint.textAlign = if (alignRight) Paint.Align.RIGHT else Paint.Align.LEFT
        canvas.drawText(value, x, baseline, paint)
        paint.textAlign = Paint.Align.LEFT
    }

    private fun sidebarHit(rect: RectF, tap: () -> Unit = {}, drag: ((Float) -> Unit)? = null) {
        hits.add(Hit(RectF(rect.left, rect.top - scrollY, rect.right, rect.bottom - scrollY), tap, drag))
    }

    private fun workspaceHit(rect: RectF, tap: () -> Unit = {}, drag: ((Float) -> Unit)? = null) {
        hits.add(Hit(rect, tap, drag))
    }

    private fun workspaceOrSidebarHit(rect: RectF, tap: () -> Unit) {
        // These buttons are only used by the title bar when called outside the
        // sidebar drawing translation, so they belong to the workspace.
        workspaceHit(rect, tap)
    }

    private fun findHit(x: Float, y: Float): Hit? = hits.asReversed().firstOrNull { it.rect.contains(x, y) }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                lastY = event.y
                moved = false
                activeHit = findHit(event.x, event.y)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - downX
                val dy = event.y - lastY
                if (abs(event.x - downX) > 5f || abs(event.y - downY) > 5f) moved = true
                val hit = activeHit
                if (hit?.drag != null && (abs(dx) > 1f || abs(event.y - downY) < 8f)) {
                    hit.drag.invoke(event.x)
                    invalidate()
                } else if (downX < sidebarWidth && abs(dy) > 0f) {
                    val maxScroll = max(0f, contentBottom - height + 8f * unit)
                    scrollY = (scrollY - dy).coerceIn(0f, maxScroll)
                    invalidate()
                }
                lastY = event.y
                return true
            }
            MotionEvent.ACTION_UP -> {
                val hit = activeHit
                if (!moved && hit != null) hit.tap.invoke()
                activeHit = null
                invalidate()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                activeHit = null
                return true
            }
        }
        return true
    }

    private fun dp(value: Float): Float = value * density

    private fun formatValue(value: Float): String = if (abs(value - value.toInt()) < .001f) value.toInt().toString() else String.format(Locale.US, "%.2f", value)
}
