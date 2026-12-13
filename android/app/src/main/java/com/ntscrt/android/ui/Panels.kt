package com.ntscrt.android.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ntscrt.android.pipeline.AppSettings
import com.ntscrt.android.pipeline.CropRatio
import com.ntscrt.android.pipeline.CrtShader
import com.ntscrt.android.pipeline.DownscaleMethod

@Composable
fun SourcePanel(
    source: Bitmap?,
    sourceName: String?,
    error: String?,
    isVideo: Boolean = false,
    videoDurationMs: Long = 0L,
    videoPositionMs: Long = 0L,
    onSeekVideo: ((Long) -> Unit)? = null,
    onOpen: () -> Unit,
    onOpenVideo: (() -> Unit)? = null,
    onClear: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onOpen) { Text("Open image") }
        if (onOpenVideo != null) {
            TextButton(onClick = onOpenVideo) { Text("Open video") }
        }
        if (source != null || isVideo) TextButton(onClick = onClear) { Text("Clear") }
    }
    if (sourceName != null) {
        Text(sourceName, color = TextMain, maxLines = 1)
        if (source != null) Text("${source.width} × ${source.height} px" + if (isVideo) "  •  video frame" else "", color = TextMuted, fontSize = 12.sp)
        if (isVideo) {
            Text("${formatMs(videoPositionMs)} / ${formatMs(videoDurationMs)}", color = TextDim, fontSize = 12.sp)
            if (onSeekVideo != null && videoDurationMs > 0L) {
                SliderRow(
                    label = "Video time",
                    value = videoPositionMs.toFloat(),
                    range = 0f..videoDurationMs.toFloat(),
                    onChange = { onSeekVideo(it.toLong()) },
                    suffix = " ms",
                    step = 100f
                )
            }
            Note("Video processing: scrub to preview a frame, then Export video to render the full clip.")
        }
    } else {
        Note("Open a picture (PNG, JPEG, WebP) or a video, or load a preset.")
    }
    Note("Pipeline: crop → digital camera/codec → NTSC signal → downscale → VCR/glitch → CRT.")
    if (error != null) Text(error, color = Color(0xFFFF8070), fontSize = 12.sp)
}

private fun formatMs(ms: Long): String {
    val totalSec = (ms / 1000).toInt().coerceAtLeast(0)
    val m = totalSec / 60
    val s = totalSec % 60
    val tenth = ((ms % 1000) / 100).toInt()
    return "%d:%02d.%d".format(m, s, tenth)
}

@Composable
fun CropPanel(settings: AppSettings, onSettings: (AppSettings) -> Unit) {
    val c = settings.crop
    ToggleRow("Crop enabled", c.enabled) { onSettings(settings.copy(crop = c.copy(enabled = it))) }
    Text("Aspect ratio", color = TextDim, fontSize = 12.sp)
    ChipRow(CropRatio.entries.toList(), c.ratio, { it.display }) { ratio ->
        onSettings(settings.copy(crop = c.copy(enabled = true, ratio = ratio)))
    }
    SliderRow("Left / right", c.x, 0f..1f, { onSettings(settings.copy(crop = c.copy(x = it))) }, "")
    SliderRow("Up / down", c.y, 0f..1f, { onSettings(settings.copy(crop = c.copy(y = it))) }, "")
    SliderRow("Zoom in", c.scale, 1f..8f, { onSettings(settings.copy(crop = c.copy(scale = it))) }, "×")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { onSettings(settings.copy(crop = c.copy(x = .5f, y = .5f))) }) { Text("Center") }
        TextButton(onClick = { onSettings(settings.copy(crop = c.copy(scale = 1f))) }) { Text("Reset zoom") }
    }
    Note("Crop is applied before the signal chain, like the Windows port.")
}

@Composable
fun DownscalePanel(settings: AppSettings, onSettings: (AppSettings) -> Unit) {
    SliderRow("Width", settings.downscaleWidth.toFloat(), 16f..1920f, {
        onSettings(settings.copy(downscaleWidth = it.toInt().coerceIn(16, 1920)))
    }, " px")
    Text("Sampling", color = TextDim, fontSize = 12.sp)
    ChipRow(DownscaleMethod.entries.toList(), settings.downscaleMethod, { it.display }) {
        onSettings(settings.copy(downscaleMethod = it))
    }
    ToggleRow("One field (half lines)", settings.downscaleOneField) { onSettings(settings.copy(downscaleOneField = it)) }
    Note("The height follows the source aspect ratio. One field keeps the frame height but renders half the lines, like interlaced capture.")
}

@Composable
fun DigitalPanel(settings: AppSettings, onSettings: (AppSettings) -> Unit) {
    val d = settings.digital
    fun set(mut: (com.ntscrt.android.pipeline.DigitalSettings) -> com.ntscrt.android.pipeline.DigitalSettings) {
        onSettings(settings.copy(digital = mut(d)))
    }
    Subheading("Capture")
    SliderRow("Frame rate", d.frameRate, 1f..60f, { set { s -> s.copy(frameRate = it) } }, " fps", step = 1f)
    ChoiceRow("Fields", listOf("Progressive", "One field", "Woven", "Blended"), d.fields) { set { s -> s.copy(fields = it) } }
    ChoiceRow("Sensor", listOf("Three chips", "Webcam", "Camcorder"), d.sensor) { set { s -> s.copy(sensor = it) } }
    SliderRow("Smear", d.smear, 0f..1f, { set { s -> s.copy(smear = it) } }, percent = true, help = "Horizontal sensor smear / shutter drag.")
    SliderRow("Aliasing", d.aliasing, 0f..1f, { set { s -> s.copy(aliasing = it) } }, percent = true, help = "Fine stripes turn into rainbow moiré.")
    SliderRow("Sensor noise", d.sensorNoise, 0f..1f, { set { s -> s.copy(sensorNoise = it) } }, percent = true)
    SliderRow("Low-light noise", d.lowLightNoise, 0f..1f, { set { s -> s.copy(lowLightNoise = it) } }, percent = true, help = "Noise that grows in dark areas (gain).")
    SliderRow("Noise reduction", d.noiseReduction, 0f..1f, { set { s -> s.copy(noiseReduction = it) } }, percent = true)

    Subheading("Picture")
    SliderRow("CCD response", d.ccdResponse, 0f..1f, { set { s -> s.copy(ccdResponse = it) } }, percent = true)
    SliderRow("White balance", d.whiteBalance, -1f..1f, { set { s -> s.copy(whiteBalance = it) } }, "")
    SliderRow("Tint", d.tint, -1f..1f, { set { s -> s.copy(tint = it) } }, "")
    SliderRow("Saturation", d.saturation, 0f..2f, { set { s -> s.copy(saturation = it) } }, "×")
    SliderRow("Sharpening", d.sharpening, 0f..1f, { set { s -> s.copy(sharpening = it) } }, percent = true)
    SliderRow("Sharpen width", d.sharpeningWidth, 0.2f..4f, { set { s -> s.copy(sharpeningWidth = it) } }, "")

    Subheading("Compression")
    ChoiceRow("Codec", listOf("DCT (MPEG, DV)", "Block colors (Video 1)"), d.codec) { set { s -> s.copy(codec = it) } }
    ChoiceRow("Block size", listOf("8×8", "16×16"), d.blockSize.coerceIn(0, 1)) { set { s -> s.copy(blockSize = it) } }
    ChoiceRow("Color", listOf("4:4:4", "4:2:2", "4:2:0", "4:1:1 (DV)"), d.chroma.coerceIn(0, 3)) { set { s -> s.copy(chroma = it) } }
    ChoiceRow("Chroma upsampling", listOf("Nearest (blocky)", "Bilinear"), d.chromaUpsampling.coerceIn(0, 1)) { set { s -> s.copy(chromaUpsampling = it) } }
    SliderRow("Quality", d.quality, 0f..1f, { set { s -> s.copy(quality = it) } }, percent = true)
    SliderRow("Keyframe interval", d.keyframeInterval, 0f..120f, { set { s -> s.copy(keyframeInterval = it) } }, " frames", step = 1f, help = "0 = all keyframes (no inter-frame drift).")
    SliderRow("Fixed bitrate", d.fixedBitrate, 0f..1f, { set { s -> s.copy(fixedBitrate = it) } }, percent = true)
    SliderRow("Bitrate limit", d.bitrateLimit, 0f..1f, { set { s -> s.copy(bitrateLimit = it) } }, percent = true)
    SliderRow("Data loss", d.dataLoss, 0f..1f, { set { s -> s.copy(dataLoss = it) } }, percent = true)
    SliderRow("Datamosh", d.datamosh, 0f..1f, { set { s -> s.copy(datamosh = it) } }, percent = true, help = "Motion-vector-like block drift (simulated on stills).")
}

@Composable
fun NtscPanel(settings: AppSettings, onSettings: (AppSettings) -> Unit) {
    val n = settings.ntsc
    fun set(mut: (com.ntscrt.android.pipeline.NtscSettings) -> com.ntscrt.android.pipeline.NtscSettings) {
        onSettings(settings.copy(ntsc = mut(n)))
    }
    Subheading("Intensity / scale")
    SliderRow("Horizontal intensity", n.bandwidthScale, 0.125f..3f, { set { s -> s.copy(bandwidthScale = it) } }, "×")
    SliderRow("Vertical intensity", n.verticalScale, 0.125f..3f, { set { s -> s.copy(verticalScale = it) } }, "×")
    ToggleRow("Scale with video size", n.scaleWithVideoSize) { set { s -> s.copy(scaleWithVideoSize = it) } }

    Subheading("Signal")
    ChoiceRow("Signal quality", listOf("Softer", "Sharper"), n.filterType.coerceIn(0, 1)) { set { s -> s.copy(filterType = it) } }
    ChoiceRow("Input luma filter", listOf("None", "Notch", "Box"), n.inputLumaFilter.coerceIn(0, 2)) { set { s -> s.copy(inputLumaFilter = it) } }
    ChoiceRow("Chroma lowpass in", listOf("None", "Light", "Full"), n.chromaLowpassIn.coerceIn(0, 2)) { set { s -> s.copy(chromaLowpassIn = it) } }
    ChoiceRow("Chroma demodulation", listOf("Box", "Notch", "1-line comb", "2-line comb"), n.chromaDemodulation.coerceIn(0, 3)) { set { s -> s.copy(chromaDemodulation = it) } }
    SliderRow("Luma smear", n.lumaSmear, 0f..1f, { set { s -> s.copy(lumaSmear = it) } }, percent = true)
    SliderRow("Composite preemphasis", n.compositePreemphasis, 0f..2f, { set { s -> s.copy(compositePreemphasis = it) } }, "×")
    ChoiceRow("Chroma lowpass out", listOf("None", "Light", "Full"), n.chromaLowpassOut.coerceIn(0, 2)) { set { s -> s.copy(chromaLowpassOut = it) } }

    Subheading("Chroma distortion")
    SliderRow("Phase error", n.chromaPhaseError, 0f..1f, { set { s -> s.copy(chromaPhaseError = it) } }, percent = true)
    SliderRow("Phase noise", n.chromaPhaseNoiseIntensity, 0f..1f, { set { s -> s.copy(chromaPhaseNoiseIntensity = it) } }, percent = true)
    SliderRow("Horizontal delay", n.chromaDelayHorizontal, -40f..40f, { set { s -> s.copy(chromaDelayHorizontal = it) } }, "")
    SliderRow("Vertical delay", n.chromaDelayVertical, -20f..20f, { set { s -> s.copy(chromaDelayVertical = it) } }, "")

    Subheading("Luma noise")
    ToggleRow("Luma noise", n.lumaNoise) { set { s -> s.copy(lumaNoise = it) } }
    SliderRow("Intensity", n.lumaNoiseIntensity, 0f..1f, { set { s -> s.copy(lumaNoiseIntensity = it) } }, percent = true)
    SliderRow("Frequency", n.lumaNoiseFrequency, 0f..1f, { set { s -> s.copy(lumaNoiseFrequency = it) } }, percent = true)
    IntSliderRow("Detail", n.lumaNoiseDetail, 1..5, { set { s -> s.copy(lumaNoiseDetail = it) } })

    Subheading("Chroma noise")
    ToggleRow("Chroma noise", n.chromaNoise) { set { s -> s.copy(chromaNoise = it) } }
    SliderRow("Intensity", n.chromaNoiseIntensity, 0f..1f, { set { s -> s.copy(chromaNoiseIntensity = it) } }, percent = true)
    SliderRow("Frequency", n.chromaNoiseFrequency, 0f..1f, { set { s -> s.copy(chromaNoiseFrequency = it) } }, percent = true)
    IntSliderRow("Detail", n.chromaNoiseDetail, 1..5, { set { s -> s.copy(chromaNoiseDetail = it) } })

    Subheading("Composite / snow")
    ToggleRow("Composite noise", n.compositeNoise) { set { s -> s.copy(compositeNoise = it) } }
    SliderRow("Intensity", n.compositeNoiseIntensity, 0f..1f, { set { s -> s.copy(compositeNoiseIntensity = it) } }, percent = true)
    SliderRow("Frequency", n.compositeNoiseFrequency, 0f..1f, { set { s -> s.copy(compositeNoiseFrequency = it) } }, percent = true)
    IntSliderRow("Detail", n.compositeNoiseDetail, 1..5, { set { s -> s.copy(compositeNoiseDetail = it) } })
    SliderRow("Snow", n.snowIntensity, 0f..1f, { set { s -> s.copy(snowIntensity = it) } }, percent = true)
    SliderRow("Snow anisotropy", n.snowAnisotropy, 0f..1f, { set { s -> s.copy(snowAnisotropy = it) } }, percent = true)

    Subheading("Ringing")
    ToggleRow("Ringing", n.ringing) { set { s -> s.copy(ringing = it) } }
    SliderRow("Frequency", n.ringingFrequency, 0f..1f, { set { s -> s.copy(ringingFrequency = it) } }, percent = true)
    SliderRow("Power", n.ringingPower, 1f..10f, { set { s -> s.copy(ringingPower = it) } }, "")
    SliderRow("Scale", n.ringingScale, 0f..10f, { set { s -> s.copy(ringingScale = it) } }, "")

    Subheading("Scanline / field")
    ChoiceRow("Use field", listOf("Alternating", "Upper", "Lower", "Both", "Interleaved"), n.useField.coerceIn(0, 4)) { set { s -> s.copy(useField = it) } }
    IntSliderRow("Phase shift", n.videoScanlinePhaseShift, 0..4, { set { s -> s.copy(videoScanlinePhaseShift = it) } })
    IntSliderRow("Phase shift offset", n.videoScanlinePhaseShiftOffset, 0..4, { set { s -> s.copy(videoScanlinePhaseShiftOffset = it) } })

    Subheading("Legacy VHS (preset compat)")
    ToggleRow("VHS emulation", n.vhsSettings) { set { s -> s.copy(vhsSettings = it) } }
    if (n.vhsSettings) {
        ChoiceRow("Tape speed", listOf("SP", "LP", "EP", "None"), n.vhsTapeSpeed.coerceIn(0, 3)) { set { s -> s.copy(vhsTapeSpeed = it) } }
        SliderRow("Chroma loss", n.vhsChromaLoss, 0f..1f, { set { s -> s.copy(vhsChromaLoss = it) } }, percent = true)
        ToggleRow("VHS sharpen", n.vhsSharpenEnabled) { set { s -> s.copy(vhsSharpenEnabled = it) } }
        SliderRow("Sharpen", n.vhsSharpen, 0f..4f, { set { s -> s.copy(vhsSharpen = it) } }, "×")
        SliderRow("Sharpen freq", n.vhsSharpenFrequency, 0f..4f, { set { s -> s.copy(vhsSharpenFrequency = it) } }, "")
        ToggleRow("Edge wave", n.vhsEdgeWaveEnabled) { set { s -> s.copy(vhsEdgeWaveEnabled = it) } }
        SliderRow("Edge wave", n.vhsEdgeWave, 0f..20f, { set { s -> s.copy(vhsEdgeWave = it) } }, "")
        SliderRow("Wave speed", n.vhsEdgeWaveSpeed, 0f..20f, { set { s -> s.copy(vhsEdgeWaveSpeed = it) } }, "")
        SliderRow("Wave freq", n.vhsEdgeWaveFrequency, 0f..0.5f, { set { s -> s.copy(vhsEdgeWaveFrequency = it) } }, "")
        IntSliderRow("Wave detail", n.vhsEdgeWaveDetail, 1..5, { set { s -> s.copy(vhsEdgeWaveDetail = it) } })
        ToggleRow("Vertical chroma blend", n.vhsChromaVertBlend) { set { s -> s.copy(vhsChromaVertBlend = it) } }
    }
    ToggleRow("Head switching", n.headSwitching) { set { s -> s.copy(headSwitching = it) } }
    if (n.headSwitching) {
        SliderRow("Height", n.headSwitchingHeight, 0f..24f, { set { s -> s.copy(headSwitchingHeight = it) } }, "")
        SliderRow("Offset", n.headSwitchingOffset, 0f..24f, { set { s -> s.copy(headSwitchingOffset = it) } }, "")
        SliderRow("Horizontal shift", n.headSwitchingHorizontalShift, 0f..200f, { set { s -> s.copy(headSwitchingHorizontalShift = it) } }, "")
        ToggleRow("Start mid-line", n.headSwitchingStartMidLine) { set { s -> s.copy(headSwitchingStartMidLine = it) } }
        SliderRow("Mid-line position", n.headSwitchingMidLinePosition, 0f..1f, { set { s -> s.copy(headSwitchingMidLinePosition = it) } }, percent = true)
        SliderRow("Mid-line jitter", n.headSwitchingMidLineJitter, 0f..1f, { set { s -> s.copy(headSwitchingMidLineJitter = it) } }, percent = true)
    }
    ToggleRow("Tracking noise", n.trackingNoise) { set { s -> s.copy(trackingNoise = it) } }
    if (n.trackingNoise) {
        SliderRow("Height", n.trackingNoiseHeight, 0f..120f, { set { s -> s.copy(trackingNoiseHeight = it) } }, "")
        SliderRow("Wave intensity", n.trackingNoiseWaveIntensity, -50f..50f, { set { s -> s.copy(trackingNoiseWaveIntensity = it) } }, "")
        SliderRow("Snow intensity", n.trackingNoiseSnowIntensity, 0f..1f, { set { s -> s.copy(trackingNoiseSnowIntensity = it) } }, percent = true)
        SliderRow("Snow anisotropy", n.trackingNoiseSnowAnisotropy, 0f..1f, { set { s -> s.copy(trackingNoiseSnowAnisotropy = it) } }, percent = true)
        SliderRow("Noise intensity", n.trackingNoiseNoiseIntensity, 0f..1f, { set { s -> s.copy(trackingNoiseNoiseIntensity = it) } }, percent = true)
    }
}

private data class PresetChoice(val name: String, val help: String, val values: Map<String, Float>)

private val TAPE_PRESETS = listOf(
    PresetChoice("Brand new", "Fresh out of the shrink-wrap.", emptyMap()),
    PresetChoice("Used", "A rental: played a few dozen times.", mapOf("tape_wear" to 0.3f, "tape_dropouts" to 0.15f, "tape_scratches" to 0.1f)),
    PresetChoice("Worn out", "Played to death in a garage for twenty years.", mapOf("tape_wear" to 0.75f, "tape_dropouts" to 0.5f, "tape_scratches" to 0.45f, "tape_creases" to 0.15f, "tape_edge_damage" to 0.2f)),
    PresetChoice("Moldy", "Stored somewhere damp.", mapOf("tape_wear" to 0.5f, "tape_dropouts" to 0.35f, "tape_mold" to 0.7f, "tape_edge_damage" to 0.1f)),
    PresetChoice("Vaselined", "Smeared on purpose.", mapOf("tape_wear" to 0.2f, "tape_vaseline" to 0.6f)),
    PresetChoice("Chewed", "Eaten by a deck and wound back by hand.", mapOf("tape_wear" to 0.4f, "tape_dropouts" to 0.3f, "tape_scratches" to 0.4f, "tape_creases" to 0.7f, "tape_edge_damage" to 0.7f)),
    PresetChoice("Sticky", "Binder breaking down: squeals, stutters and sheds.", mapOf("tape_wear" to 0.45f, "tape_dropouts" to 0.2f, "tape_sticky" to 0.75f)),
    PresetChoice("Bootleg", "A copy of a copy, squeezed onto EP.", mapOf("tape_speed" to 2f, "tape_generation" to 2f, "tape_wear" to 0.35f, "tape_dropouts" to 0.15f, "tape_scratches" to 0.1f)),
)
private val DECK_PRESETS = listOf(
    PresetChoice("Clean heads", "Freshly cleaned with a head-cleaning tape.", emptyMap()),
    PresetChoice("Dirty heads", "Never cleaned: carries debris, and picks up more.", mapOf("head_wear" to 0.15f, "head_dirt" to 0.4f, "dirt_buildup" to 0.55f, "head_mismatch" to 0.3f)),
    PresetChoice("Worn heads", "Thousands of hours on the drum.", mapOf("head_wear" to 0.7f, "head_dirt" to 0.05f, "dirt_buildup" to 0.2f, "head_mismatch" to 0.35f, "head_switch" to 1.5f, "transport_flutter" to 0.2f)),
    PresetChoice("Worn transport", "Stretched belts and a slack back-tension band.", mapOf("head_wear" to 0.2f, "head_switch" to 2.0f, "back_tension" to -0.5f, "transport_flutter" to 0.6f)),
    PresetChoice("Neglected", "Worn, filthy, and still in use.", mapOf("head_wear" to 0.5f, "head_dirt" to 0.55f, "dirt_buildup" to 0.8f, "head_mismatch" to 0.5f, "head_switch" to 2.5f, "back_tension" to -0.35f, "transport_flutter" to 0.45f)),
)
private val CONNECTION_PRESETS = listOf(
    PresetChoice("Direct", "Brightness and color arrive apart: nothing in the way.", mapOf("rf" to 0f, "rf_crawl" to 0f, "rf_color" to 1f, "rf_smear" to 0f, "rf_soft" to 0f, "rf_offset" to 0f, "signal_strength" to 1f, "ghost_level" to 0f, "hum" to 0f)),
    PresetChoice("RF, clean", "Channel 3 through the antenna socket, tight.", mapOf("rf" to 1f, "signal_strength" to 0.9f, "ghost_level" to 0.08f, "ghost_delay" to 0.35f, "rf_crawl" to 0.1f, "rf_color" to 1.3f, "rf_smear" to 0.25f)),
    PresetChoice("RF, typical", "A console through a switch box.", mapOf("rf" to 1f, "signal_strength" to 0.82f, "ghost_level" to 0.14f, "ghost_delay" to 0.4f, "hum" to 0.04f, "rf_crawl" to 0.25f, "rf_color" to 1.75f, "rf_smear" to 0.5f, "rf_soft" to 0.2f)),
    PresetChoice("RF, rough", "Loose switch box on an old set.", mapOf("rf" to 1f, "signal_strength" to 0.72f, "ghost_level" to 0.24f, "ghost_delay" to 0.5f, "hum" to 0.1f, "rf_crawl" to 0.55f, "rf_color" to 2.65f, "rf_smear" to 0.75f, "rf_soft" to 0.35f, "rf_offset" to 0.3f)),
)

private fun applyPreset(settings: AppSettings, map: Map<String, Float>): AppSettings {
    var g = settings.glitch
    map.forEach { (k, v) ->
        g = when (k) {
            "rf" -> g.copy(rf = v >= 0.5f)
            "rf_crawl" -> g.copy(rfCrawl = v)
            "rf_color" -> g.copy(rfColor = v)
            "rf_smear" -> g.copy(rfSmear = v)
            "rf_soft" -> g.copy(rfSoft = v)
            "rf_offset" -> g.copy(rfOffset = v)
            "signal_strength" -> g.copy(signalStrength = v)
            "ghost_level" -> g.copy(ghostLevel = v)
            "ghost_delay" -> g.copy(ghostDelay = v)
            "hum" -> g.copy(hum = v)
            "tape_speed" -> g.copy(tapeSpeed = v.toInt())
            "tape_generation" -> g.copy(tapeGeneration = v.toInt())
            "tape_wear" -> g.copy(tapeWear = v)
            "tape_dropouts" -> g.copy(tapeDropouts = v)
            "tape_scratches" -> g.copy(tapeScratches = v)
            "tape_creases" -> g.copy(tapeCreases = v)
            "tape_edge_damage" -> g.copy(tapeEdgeDamage = v)
            "tape_mold" -> g.copy(tapeMold = v)
            "tape_sticky" -> g.copy(tapeSticky = v)
            "tape_vaseline" -> g.copy(tapeVaseline = v)
            "head_wear" -> g.copy(headWear = v)
            "head_dirt" -> g.copy(headDirt = v)
            "dirt_buildup" -> g.copy(dirtBuildup = v)
            "head_mismatch" -> g.copy(headMismatch = v)
            "head_switch" -> g.copy(headSwitch = v)
            "back_tension" -> g.copy(backTension = v)
            "transport_flutter" -> g.copy(transportFlutter = v)
            else -> g
        }
    }
    return settings.copy(glitch = g)
}

@Composable
private fun PresetPicker(label: String, presets: List<PresetChoice>, settings: AppSettings, onSettings: (AppSettings) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, color = AccentSoft, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
        // Simple chip row of conditions
        ChipRow(presets, presets.first(), { it.name }) { choice -> onSettings(applyPreset(settings, choice.values)) }
        Note(presets.first().help)
    }
}

@Composable
fun VcrPanel(settings: AppSettings, onSettings: (AppSettings) -> Unit) {
    val g = settings.glitch
    fun set(mut: (com.ntscrt.android.pipeline.GlitchSettings) -> com.ntscrt.android.pipeline.GlitchSettings) {
        onSettings(settings.copy(glitch = mut(g)))
    }

    Subheading("Tape")
    Text("Condition", color = TextDim, fontSize = 12.sp)
    ChipRow(TAPE_PRESETS, TAPE_PRESETS.first(), { it.name }) { onSettings(applyPreset(settings, it.values)) }
    ChoiceRow("Recorded at", listOf("SP", "LP", "EP"), g.tapeSpeed.coerceIn(0, 2)) { set { s -> s.copy(tapeSpeed = it) } }
    ChoiceRow("Generation", listOf("Original", "Copy", "Copy of a copy", "Third copy"), g.tapeGeneration.coerceIn(0, 3)) { set { s -> s.copy(tapeGeneration = it) } }
    IntSliderRow("Cassette # (seed)", g.tapeSeed, 0..999, { set { s -> s.copy(tapeSeed = it) } }, help = "Another cassette in the same condition, with different flaws.")
    SliderRow("Wear", g.tapeWear, 0f..1f, { set { s -> s.copy(tapeWear = it) } }, percent = true)
    SliderRow("Oxide flaws (dropouts)", g.tapeDropouts, 0f..1f, { set { s -> s.copy(tapeDropouts = it) } }, percent = true)
    SliderRow("Scratches", g.tapeScratches, 0f..1f, { set { s -> s.copy(tapeScratches = it) } }, percent = true)
    SliderRow("Creases", g.tapeCreases, 0f..1f, { set { s -> s.copy(tapeCreases = it) } }, percent = true)
    SliderRow("Edge damage", g.tapeEdgeDamage, 0f..1f, { set { s -> s.copy(tapeEdgeDamage = it) } }, percent = true)
    SliderRow("Mold", g.tapeMold, 0f..1f, { set { s -> s.copy(tapeMold = it) } }, percent = true)
    SliderRow("Sticky shed", g.tapeSticky, 0f..1f, { set { s -> s.copy(tapeSticky = it) } }, percent = true)
    SliderRow("Vaseline", g.tapeVaseline, 0f..1f, { set { s -> s.copy(tapeVaseline = it) } }, percent = true)

    HorizontalDivider(color = PanelBorder, modifier = Modifier.padding(vertical = 8.dp))
    Subheading("Deck")
    Text("Condition", color = TextDim, fontSize = 12.sp)
    ChipRow(DECK_PRESETS, DECK_PRESETS.first(), { it.name }) { onSettings(applyPreset(settings, it.values)) }
    SliderRow("Head wear", g.headWear, 0f..1f, { set { s -> s.copy(headWear = it) } }, percent = true)
    SliderRow("Head dirt", g.headDirt, 0f..1f, { set { s -> s.copy(headDirt = it) } }, percent = true)
    SliderRow("Dirt buildup", g.dirtBuildup, 0f..1f, { set { s -> s.copy(dirtBuildup = it) } }, percent = true)
    SliderRow("Head mismatch", g.headMismatch, 0f..1f, { set { s -> s.copy(headMismatch = it) } }, percent = true)
    SliderRow("Head switching noise", g.headSwitch, 0f..4f, { set { s -> s.copy(headSwitch = it) } }, "")
    SliderRow("Back tension", g.backTension, -1f..1f, { set { s -> s.copy(backTension = it) } }, "")
    SliderRow("Transport flutter", g.transportFlutter, 0f..1f, { set { s -> s.copy(transportFlutter = it) } }, percent = true)

    Subheading("Controls")
    SliderRow("Tracking", g.trackingOffset, -1f..1f, { set { s -> s.copy(trackingOffset = it) } }, "", help = "Shifts the head off the recorded track.")
    SliderRow("Search (pause/speed)", g.searchSpeed, 1f..9f, { set { s -> s.copy(searchSpeed = it) } }, "×", step = 1f)
    ToggleRow("Dropout compensation", g.dropoutCompensation) { set { s -> s.copy(dropoutCompensation = it) } }
}

@Composable
fun GlitchPanel(settings: AppSettings, onSettings: (AppSettings) -> Unit) {
    val g = settings.glitch
    fun set(mut: (com.ntscrt.android.pipeline.GlitchSettings) -> com.ntscrt.android.pipeline.GlitchSettings) {
        onSettings(settings.copy(glitch = mut(g)))
    }

    Subheading("Connection")
    Text("How the picture reaches the TV", color = TextDim, fontSize = 12.sp)
    ChipRow(CONNECTION_PRESETS, CONNECTION_PRESETS.first(), { it.name }) { onSettings(applyPreset(settings, it.values)) }

    Subheading("Antenna socket (RF)")
    ToggleRow("RF input", g.rf) { set { s -> s.copy(rf = it) } }
    SliderRow("Edge crawl", g.rfCrawl, 0f..1f, { set { s -> s.copy(rfCrawl = it) } }, percent = true)
    SliderRow("Color", g.rfColor, 0f..4f, { set { s -> s.copy(rfColor = it) } }, "×")
    SliderRow("Tuner smear", g.rfSmear, 0f..1f, { set { s -> s.copy(rfSmear = it) } }, percent = true)
    SliderRow("Softness", g.rfSoft, 0f..1f, { set { s -> s.copy(rfSoft = it) } }, percent = true)
    SliderRow("Tuner offset", g.rfOffset, 0f..1f, { set { s -> s.copy(rfOffset = it) } }, percent = true)

    Subheading("Reception")
    SliderRow("Signal strength", g.signalStrength, 0f..1f, { set { s -> s.copy(signalStrength = it) } }, percent = true)
    SliderRow("Vertical hold", g.verticalHold, -1f..1f, { set { s -> s.copy(verticalHold = it) } }, "")
    SliderRow("Horizontal hold", g.horizontalHold, -1f..1f, { set { s -> s.copy(horizontalHold = it) } }, "")
    SliderRow("AFC response", g.afcSpeed, 0f..1f, { set { s -> s.copy(afcSpeed = it) } }, percent = true)
    SliderRow("Brightness", g.brightness, 0f..1f, { set { s -> s.copy(brightness = it) } }, percent = true)
    SliderRow("Ghost", g.ghostLevel, -1f..1f, { set { s -> s.copy(ghostLevel = it) } }, "")
    SliderRow("Ghost delay", g.ghostDelay, 0.2f..12f, { set { s -> s.copy(ghostDelay = it) } }, " µs")
    SliderRow("Hum", g.hum, 0f..1f, { set { s -> s.copy(hum = it) } }, percent = true)
    ToggleRow("Caption data (line 21)", g.closedCaptions) { set { s -> s.copy(closedCaptions = it) } }
}

@Composable
fun CrtPanel(settings: AppSettings, onSettings: (AppSettings) -> Unit) {
    val c = settings.crt
    fun set(mut: (com.ntscrt.android.pipeline.CrtSettings) -> com.ntscrt.android.pipeline.CrtSettings) {
        onSettings(settings.copy(crt = mut(c)))
    }
    ChoiceRow("Shader", CrtShader.entries.map { it.display }, CrtShader.entries.indexOf(c.shader).coerceAtLeast(0)) {
        set { s -> s.copy(shader = CrtShader.entries[it]) }
    }
    Note("Android renders a software CRT approximation of the desktop shaders (scanlines, mask, curvature, bloom). Shader name is preserved for preset compatibility.")
    SliderRow("Scanlines", c.scanlines, 0f..1f, { set { s -> s.copy(scanlines = it) } }, percent = true)
    SliderRow("Mask", c.mask, 0f..1f, { set { s -> s.copy(mask = it) } }, percent = true)
    SliderRow("Curvature / warp", c.warp, 0f..1f, { set { s -> s.copy(warp = it) } }, percent = true)
    SliderRow("Corner curvature", c.curvature, 0f..1f, { set { s -> s.copy(curvature = it) } }, percent = true)
    SliderRow("Bloom / halation", c.bloom, 0f..1f, { set { s -> s.copy(bloom = it) } }, percent = true)
    SliderRow("Halation", c.halation, 0f..1f, { set { s -> s.copy(halation = it) } }, percent = true)
    SliderRow("Brightness boost", c.boost, 0.5f..2f, { set { s -> s.copy(boost = it) } }, "×")
    SliderRow("Vignette", c.vignette, 0f..1f, { set { s -> s.copy(vignette = it) } }, percent = true)
}

@Composable
fun ScreenLoopPanel(settings: AppSettings, onSettings: (AppSettings) -> Unit) {
    val s = settings.screenLoop
    fun set(mut: (com.ntscrt.android.pipeline.ScreenLoopSettings) -> com.ntscrt.android.pipeline.ScreenLoopSettings) {
        onSettings(settings.copy(screenLoop = mut(s)))
    }
    Note("Video feedback: the picture re-enters itself as a tunnel. This is the Android software version of the desktop Screen Loop.")
    ToggleRow("Enable Screen Loop", s.enabled) { set { v -> v.copy(enabled = it) } }
    IntSliderRow("Iterations (depth)", s.iterations, 1..16, { set { v -> v.copy(iterations = it) } })
    SliderRow("Zoom", s.zoom, 0.5f..0.99f, { set { v -> v.copy(zoom = it) } }, "×")
    SliderRow("Rotation", s.rotate, -15f..15f, { set { v -> v.copy(rotate = it) } }, "°")
    SliderRow("Drift X", s.driftX, -0.2f..0.2f, { set { v -> v.copy(driftX = it) } }, "")
    SliderRow("Drift Y", s.driftY, -0.2f..0.2f, { set { v -> v.copy(driftY = it) } }, "")
    SliderRow("Softness", s.softness, 0f..1f, { set { v -> v.copy(softness = it) } }, percent = true)
    SliderRow("Color decay", s.color, 0f..1.5f, { set { v -> v.copy(color = it) } }, "×")
    SliderRow("Ghost", s.ghost, 0f..0.5f, { set { v -> v.copy(ghost = it) } }, percent = true)
    SliderRow("Luma key", s.lumaKey, 0f..1f, { set { v -> v.copy(lumaKey = it) } }, percent = true)
}
