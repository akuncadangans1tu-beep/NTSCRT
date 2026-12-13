package com.ntscrt.android.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Divider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.LocalConfiguration
import com.ntscrt.android.pipeline.AppSettings
import com.ntscrt.android.pipeline.CrtShader
import com.ntscrt.android.pipeline.CropRatio
import com.ntscrt.android.pipeline.DownscaleMethod
import com.ntscrt.android.pipeline.DigitalSettings
import com.ntscrt.android.pipeline.Panel
import com.ntscrt.android.pipeline.percent
import kotlinx.coroutines.launch

// The screen intentionally keeps the Windows port's names and order. On wide
// screens the same dark 330dp sidebar sits beside the preview; on a phone it
// becomes a navigation drawer without changing the panel content.
@Composable
fun NtscrtScreen(
    settings: AppSettings,
    onSettings: (AppSettings) -> Unit,
    source: Bitmap?,
    processed: Bitmap?,
    sourceName: String?,
    processing: Boolean,
    error: String?,
    presetNames: List<String>,
    onOpenImage: () -> Unit,
    onClear: () -> Unit,
    onPreset: (String) -> Unit,
    onExport: () -> Unit
) {
    val configuration = LocalConfiguration.current
    val compact = configuration.screenWidthDp < 700
    if (compact) {
        val drawerState = rememberDrawerState(DrawerValue.Closed)
        val scope = rememberCoroutineScope()
        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                ModalDrawerSheet(modifier = Modifier.width(330.dp), drawerContainerColor = Color(0xFF252525)) {
                    Sidebar(settings, onSettings, source, sourceName, error, presetNames, onOpenImage, onClear, onPreset)
                }
            }
        ) {
            Column(Modifier.fillMaxSize().background(Color(0xFF181818))) {
                TopBar(settings, presetNames, onPreset, onExport, menu = { scope.launch { drawerState.open() } })
                PreviewPane(settings, onSettings, source, processed, processing, Modifier.weight(1f))
            }
        }
    } else {
        Column(Modifier.fillMaxSize().background(Color(0xFF181818))) {
            TopBar(settings, presetNames, onPreset, onExport)
            Row(Modifier.fillMaxSize()) {
                Sidebar(settings, onSettings, source, sourceName, error, presetNames, onOpenImage, onClear, onPreset, Modifier.width(330.dp))
                PreviewPane(settings, onSettings, source, processed, processing, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun TopBar(
    settings: AppSettings,
    presetNames: List<String>,
    onPreset: (String) -> Unit,
    onExport: () -> Unit,
    menu: (() -> Unit)? = null
) {
    var presetsOpen by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().height(56.dp).background(Color(0xFF242424)).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (menu != null) {
            IconButton(onClick = menu) { Text("☰", fontSize = 21.sp, color = Color(0xFFE5E1DC)) }
        }
        Text("NTSCRT", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Color(0xFFE5E1DC))
        Text("  Android", color = Color(0xFF8F8A84), fontSize = 12.sp)
        Spacer(Modifier.width(14.dp))
        Box {
            TextButton(onClick = { presetsOpen = true }) { Text("Preset ▾") }
            DropdownMenu(expanded = presetsOpen, onDismissRequest = { presetsOpen = false }) {
                Column(Modifier.height(460.dp).verticalScroll(rememberScrollState())) {
                    presetNames.forEach { name ->
                        DropdownMenuItem(
                            text = { Text(name.removeSuffix(".json"), maxLines = 1) },
                            onClick = { presetsOpen = false; onPreset(name) }
                        )
                    }
                }
            }
        }
        settings.presetName?.let { Text(it, color = Color(0xFF9C958C), fontSize = 12.sp, maxLines = 1) }
        Spacer(Modifier.weight(1f))
        TextButton(onClick = onExport) { Text("Export…") }
        TextButton(onClick = {}) { Text("Screen Loop") }
    }
}

@Composable
private fun Sidebar(
    settings: AppSettings,
    onSettings: (AppSettings) -> Unit,
    source: Bitmap?,
    sourceName: String?,
    error: String?,
    presetNames: List<String>,
    onOpenImage: () -> Unit,
    onClear: () -> Unit,
    onPreset: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier.fillMaxHeight().background(Color(0xFF252525)).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        SectionHeader(Panel.SOURCE, settings, onSettings)
        if (Panel.SOURCE in settings.openPanels) {
            SourcePanel(source, sourceName, error, onOpenImage, onClear)
        }
        Divider(color = Color(0xFF3C3C3C))
        SectionHeader(Panel.CROP, settings, onSettings)
        if (Panel.CROP in settings.openPanels) CropPanel(settings, onSettings)
        Divider(color = Color(0xFF3C3C3C))
        SectionHeader(Panel.DOWNSCALE, settings, onSettings, enabled = settings.downscaleEnabled, onEnabled = { onSettings(settings.copy(downscaleEnabled = it)) })
        if (Panel.DOWNSCALE in settings.openPanels) DownscalePanel(settings, onSettings)
        Divider(color = Color(0xFF3C3C3C))
        SectionHeader(Panel.DIGITAL, settings, onSettings, enabled = settings.digital.enabled, onEnabled = { onSettings(settings.copy(digital = settings.digital.copy(enabled = it))) }, reset = { onSettings(settings.copy(digital = DigitalSettings())) })
        if (Panel.DIGITAL in settings.openPanels) DigitalPanel(settings, onSettings)
        Divider(color = Color(0xFF3C3C3C))
        SectionHeader(Panel.NTSC, settings, onSettings, enabled = settings.ntsc.enabled, onEnabled = { onSettings(settings.copy(ntsc = settings.ntsc.copy(enabled = it))) }, reset = { onSettings(settings.resetNtsc()) })
        if (Panel.NTSC in settings.openPanels) NtscPanel(settings, onSettings)
        Divider(color = Color(0xFF3C3C3C))
        SectionHeader(Panel.VCR, settings, onSettings, enabled = settings.glitch.vcr, onEnabled = { onSettings(settings.copy(glitch = settings.glitch.copy(vcr = it))) }, reset = { onSettings(settings.copy(glitch = settings.glitch.copy(vcr = false))) })
        if (Panel.VCR in settings.openPanels) VcrPanel(settings, onSettings)
        Divider(color = Color(0xFF3C3C3C))
        SectionHeader(Panel.GLITCH, settings, onSettings, enabled = settings.glitch.enabled, onEnabled = { onSettings(settings.copy(glitch = settings.glitch.copy(enabled = it))) }, reset = { onSettings(settings.resetGlitch()) })
        if (Panel.GLITCH in settings.openPanels) GlitchPanel(settings, onSettings)
        Divider(color = Color(0xFF3C3C3C))
        SectionHeader(Panel.CRT, settings, onSettings, enabled = settings.crt.enabled, onEnabled = { onSettings(settings.copy(crt = settings.crt.copy(enabled = it))) }, reset = { onSettings(settings.copy(crt = settings.crt.copy(enabled = false))) })
        if (Panel.CRT in settings.openPanels) CrtPanel(settings, onSettings)
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun SectionHeader(
    panel: Panel,
    settings: AppSettings,
    onSettings: (AppSettings) -> Unit,
    enabled: Boolean? = null,
    onEnabled: ((Boolean) -> Unit)? = null,
    reset: (() -> Unit)? = null
) {
    Row(
        Modifier.fillMaxWidth().height(43.dp).clickable { onSettings(settings.toggle(panel)) },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(if (panel in settings.openPanels) "⌄" else "›", color = Color(0xFFB8B0A6), fontSize = 20.sp,
            modifier = Modifier.width(23.dp).clip(RoundedCornerShape(4.dp)))
        if (enabled != null && onEnabled != null) {
            Checkbox(checked = enabled, onCheckedChange = onEnabled, modifier = Modifier.size(29.dp))
        }
        Text(panel.title, fontWeight = FontWeight.SemiBold, color = Color(0xFFE5E1DC), modifier = Modifier.weight(1f))
        if (reset != null) TextButton(onClick = reset, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
            Text("Reset", fontSize = 11.sp, color = Color(0xFFB9A071))
        }
    }
}

@Composable
private fun SourcePanel(source: Bitmap?, sourceName: String?, error: String?, onOpen: () -> Unit, onClear: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onOpen) { Text("Open…") }
        if (source != null) TextButton(onClick = onClear) { Text("Clear") }
    }
    if (sourceName != null && source != null) {
        Text(sourceName, color = Color(0xFFE0DBD4), maxLines = 1)
        Text("${source.width} × ${source.height} px", color = Color(0xFF9F9992), fontSize = 12.sp)
    } else Text("Open a picture (PNG, JPEG, HEIC), or use a preset.", color = Color(0xFF9F9992), fontSize = 12.sp)
    if (error != null) Text(error, color = Color(0xFFFF8070), fontSize = 12.sp)
}

@Composable
private fun CropPanel(settings: AppSettings, onSettings: (AppSettings) -> Unit) {
    val c = settings.crop
    Text("Aspect ratio", color = Color(0xFFB9B1A8), fontSize = 12.sp)
    ChipRow(CropRatio.values().toList(), c.ratio, { it.display }) { ratio -> onSettings(settings.copy(crop = c.copy(enabled = true, ratio = ratio))) }
    SliderRow("Left / right", c.x, 0f..1f, { onSettings(settings.copy(crop = c.copy(x = it))) }, "")
    SliderRow("Up / down", c.y, 0f..1f, { onSettings(settings.copy(crop = c.copy(y = it))) }, "")
    SliderRow("Zoom in", c.scale, 1f..8f, { onSettings(settings.copy(crop = c.copy(scale = it))) }, "×")
    TextButton(onClick = { onSettings(settings.copy(crop = c.copy(x = .5f, y = .5f))) }) { Text("Center") }
}

@Composable
private fun DownscalePanel(settings: AppSettings, onSettings: (AppSettings) -> Unit) {
    val d = settings.downscaleWidth.toFloat()
    SliderRow("Width", d, 64f..1920f, { onSettings(settings.copy(downscaleWidth = it.toInt())) }, " px")
    Text("Sampling", color = Color(0xFFB9B1A8), fontSize = 12.sp)
    ChipRow(DownscaleMethod.values().toList(), settings.downscaleMethod, { it.display }) { onSettings(settings.copy(downscaleMethod = it)) }
    Text("Output follows the source aspect ratio", color = Color(0xFF96918A), fontSize = 11.sp)
}

@Composable
private fun DigitalPanel(settings: AppSettings, onSettings: (AppSettings) -> Unit) {
    val d = settings.digital
    Subheading("Capture")
    SliderRow("Frame rate", d.frameRate, 1f..60f, { onSettings(settings.copy(digital = d.copy(frameRate = it))) }, " fps")
    ChoiceRow("Fields", listOf("Progressive", "One field", "Woven", "Blended"), d.fields) { onSettings(settings.copy(digital = d.copy(fields = it))) }
    ChoiceRow("Sensor", listOf("Three chips", "Webcam", "Camcorder"), d.sensor) { onSettings(settings.copy(digital = d.copy(sensor = it))) }
    SliderRow("Aliasing", d.aliasing, 0f..1f, { onSettings(settings.copy(digital = d.copy(aliasing = it))) }, "%", percent = true)
    SliderRow("Sensor noise", d.sensorNoise, 0f..1f, { onSettings(settings.copy(digital = d.copy(sensorNoise = it))) }, "%", percent = true)
    SliderRow("Low-light noise", d.lowLightNoise, 0f..1f, { onSettings(settings.copy(digital = d.copy(lowLightNoise = it))) }, "%", percent = true)
    Subheading("Picture")
    SliderRow("CCD response", d.ccdResponse, 0f..1f, { onSettings(settings.copy(digital = d.copy(ccdResponse = it))) }, "%", percent = true)
    SliderRow("White balance", d.whiteBalance, -1f..1f, { onSettings(settings.copy(digital = d.copy(whiteBalance = it))) }, "")
    SliderRow("Tint", d.tint, -1f..1f, { onSettings(settings.copy(digital = d.copy(tint = it))) }, "")
    SliderRow("Saturation", d.saturation, 0f..2f, { onSettings(settings.copy(digital = d.copy(saturation = it))) }, "×")
    SliderRow("Sharpening", d.sharpening, 0f..1f, { onSettings(settings.copy(digital = d.copy(sharpening = it))) }, "%", percent = true)
    Subheading("Compression")
    ChoiceRow("Codec", listOf("DCT (MPEG, DV)", "Block colors"), d.codec) { onSettings(settings.copy(digital = d.copy(codec = it))) }
    ChoiceRow("Color", listOf("4:4:4", "4:2:2", "4:2:0", "4:1:1 (DV)"), d.chroma) { onSettings(settings.copy(digital = d.copy(chroma = it))) }
    SliderRow("Quality", d.quality, 0f..1f, { onSettings(settings.copy(digital = d.copy(quality = it))) }, "%", percent = true)
    SliderRow("Data loss", d.dataLoss, 0f..1f, { onSettings(settings.copy(digital = d.copy(dataLoss = it))) }, "%", percent = true)
}

@Composable
private fun NtscPanel(settings: AppSettings, onSettings: (AppSettings) -> Unit) {
    val n = settings.ntsc
    SliderRow("Intensity", n.intensity, 0f..1f, { onSettings(settings.copy(ntsc = n.copy(intensity = it))) }, "%", true)
    SliderRow("Horizontal intensity", n.horizontalIntensity, .125f..3f, { onSettings(settings.copy(ntsc = n.copy(horizontalIntensity = it))) }, "×")
    SliderRow("Vertical intensity", n.verticalIntensity, .125f..3f, { onSettings(settings.copy(ntsc = n.copy(verticalIntensity = it))) }, "×")
    ChoiceRow("Signal quality", listOf("Softer", "Sharper"), n.filterType) { onSettings(settings.copy(ntsc = n.copy(filterType = it))) }
    Subheading("Chroma distortion")
    SliderRow("Phase error", n.phaseError, 0f..1f, { onSettings(settings.copy(ntsc = n.copy(phaseError = it))) }, "%", true)
    SliderRow("Phase noise", n.phaseNoise, 0f..1f, { onSettings(settings.copy(ntsc = n.copy(phaseNoise = it))) }, "%", true)
    Subheading("Luma noise")
    ToggleRow("Luma noise", n.lumaNoise) { onSettings(settings.copy(ntsc = n.copy(lumaNoise = it))) }
    SliderRow("Intensity", n.lumaNoiseIntensity, 0f..1f, { onSettings(settings.copy(ntsc = n.copy(lumaNoiseIntensity = it))) }, "%", true)
    SliderRow("Frequency", n.lumaNoiseFrequency, 0f..1f, { onSettings(settings.copy(ntsc = n.copy(lumaNoiseFrequency = it))) }, "%", true)
    Subheading("Chroma noise")
    ToggleRow("Chroma noise", n.chromaNoise) { onSettings(settings.copy(ntsc = n.copy(chromaNoise = it))) }
    SliderRow("Intensity", n.chromaNoiseIntensity, 0f..1f, { onSettings(settings.copy(ntsc = n.copy(chromaNoiseIntensity = it))) }, "%", true)
    SliderRow("Color loss", n.chromaLoss, 0f..1f, { onSettings(settings.copy(ntsc = n.copy(chromaLoss = it))) }, "%", true)
    Subheading("Composite signal")
    ToggleRow("Composite noise", n.compositeNoise) { onSettings(settings.copy(ntsc = n.copy(compositeNoise = it))) }
    SliderRow("Intensity", n.compositeNoiseIntensity, 0f..1f, { onSettings(settings.copy(ntsc = n.copy(compositeNoiseIntensity = it))) }, "%", true)
    SliderRow("Snow", n.snow, 0f..1f, { onSettings(settings.copy(ntsc = n.copy(snow = it))) }, "%", true)
}

@Composable
private fun VcrPanel(settings: AppSettings, onSettings: (AppSettings) -> Unit) {
    val g = settings.glitch
    Subheading("Tape")
    ChoiceRow("Recorded at", listOf("SP", "LP", "EP"), g.tapeSpeed) { onSettings(settings.copy(glitch = g.copy(tapeSpeed = it))) }
    ChoiceRow("Generation", listOf("Original", "Copy", "Copy of a copy", "Third copy"), g.tapeGeneration) { onSettings(settings.copy(glitch = g.copy(tapeGeneration = it))) }
    SliderRow("Wear", g.tapeWear, 0f..1f, { onSettings(settings.copy(glitch = g.copy(tapeWear = it))) }, "%", true)
    SliderRow("Oxide flaws", g.dropouts, 0f..1f, { onSettings(settings.copy(glitch = g.copy(dropouts = it))) }, "%", true)
    SliderRow("Scratches", g.scratches, 0f..1f, { onSettings(settings.copy(glitch = g.copy(scratches = it))) }, "%", true)
    SliderRow("Creases", g.creases, 0f..1f, { onSettings(settings.copy(glitch = g.copy(creases = it))) }, "%", true)
    Subheading("Deck")
    SliderRow("Head wear", g.headWear, 0f..1f, { onSettings(settings.copy(glitch = g.copy(headWear = it))) }, "%", true)
    SliderRow("Head dirt", g.headDirt, 0f..1f, { onSettings(settings.copy(glitch = g.copy(headDirt = it))) }, "%", true)
    SliderRow("Flutter", g.flutter, 0f..1f, { onSettings(settings.copy(glitch = g.copy(flutter = it))) }, "%", true)
    SliderRow("Tracking", g.tracking, -1f..1f, { onSettings(settings.copy(glitch = g.copy(tracking = it))) }, "")
}

@Composable
private fun GlitchPanel(settings: AppSettings, onSettings: (AppSettings) -> Unit) {
    val g = settings.glitch
    Subheading("Connection")
    SliderRow("Signal strength", g.signalStrength, 0f..1f, { onSettings(settings.copy(glitch = g.copy(signalStrength = it))) }, "%", true)
    SliderRow("Vertical hold", g.verticalHold, -1f..1f, { onSettings(settings.copy(glitch = g.copy(verticalHold = it))) }, "")
    SliderRow("Horizontal hold", g.horizontalHold, -1f..1f, { onSettings(settings.copy(glitch = g.copy(horizontalHold = it))) }, "")
    SliderRow("AFC response", g.afcSpeed, 0f..1f, { onSettings(settings.copy(glitch = g.copy(afcSpeed = it))) }, "%", true)
    SliderRow("Brightness", g.brightness, 0f..1f, { onSettings(settings.copy(glitch = g.copy(brightness = it))) }, "%", true)
    SliderRow("Ghost", g.ghost, -1f..1f, { onSettings(settings.copy(glitch = g.copy(ghost = it))) }, "")
    SliderRow("Ghost delay", g.ghostDelay, .2f..12f, { onSettings(settings.copy(glitch = g.copy(ghostDelay = it))) }, " µs")
    SliderRow("Hum", g.hum, 0f..1f, { onSettings(settings.copy(glitch = g.copy(hum = it))) }, "%", true)
}

@Composable
private fun CrtPanel(settings: AppSettings, onSettings: (AppSettings) -> Unit) {
    val c = settings.crt
    ChoiceRow("Shader", CrtShader.values().map { it.display }, c.shader.ordinal) { onSettings(settings.copy(crt = c.copy(shader = CrtShader.values()[it]))) }
    SliderRow("Bloom", c.bloom, 0f..1f, { onSettings(settings.copy(crt = c.copy(bloom = it))) }, "%", true)
    SliderRow("Boost", c.boost, .5f..2f, { onSettings(settings.copy(crt = c.copy(boost = it))) }, "×")
    SliderRow("Curvature", c.curvature, 0f..1f, { onSettings(settings.copy(crt = c.copy(curvature = it))) }, "%", true)
    SliderRow("Mask", c.mask, 0f..1f, { onSettings(settings.copy(crt = c.copy(mask = it))) }, "%", true)
    SliderRow("Warp", c.warp, 0f..1f, { onSettings(settings.copy(crt = c.copy(warp = it))) }, "%", true)
    SliderRow("Scanlines", c.scanlines, 0f..1f, { onSettings(settings.copy(crt = c.copy(scanlines = it))) }, "%", true)
}

@Composable
private fun PreviewPane(settings: AppSettings, onSettings: (AppSettings) -> Unit, source: Bitmap?, processed: Bitmap?, processing: Boolean, modifier: Modifier) {
    Column(modifier.background(Color(0xFF111111))) {
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).clipToBounds().background(Color(0xFF101010))) {
            if (processed != null) {
                PreviewCanvas(settings, source, processed, onSettings)
            } else {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text("NTSCRT", fontSize = 42.sp, fontWeight = FontWeight.Bold, color = Color(0xFF383838))
                    Text("Open a picture to preview the Windows pipeline", color = Color(0xFF77716A))
                }
            }
            if (processing) Surface(Modifier.align(Alignment.TopCenter).padding(12.dp), color = Color(0xCC292929), shape = RoundedCornerShape(5.dp)) { Text("Processing…", Modifier.padding(horizontal = 12.dp, vertical = 7.dp), color = Color(0xFFE6D3B3), fontSize = 12.sp) }
        }
        PreviewToolbar(settings, onSettings, processed != null)
    }
}

@Composable
private fun PreviewCanvas(settings: AppSettings, source: Bitmap?, processed: Bitmap, onSettings: (AppSettings) -> Unit) {
    Canvas(
        Modifier.fillMaxSize().graphicsLayerCompat(settings.zoom).pointerInput(settings.compare, processed) {
            detectDragGestures { change, _ ->
                change.consume()
                if (settings.compare) onSettings(settings.copy(split = (change.position.x / size.width).coerceIn(.02f, .98f)))
            }
        }
    ) {
        fun fit(bitmap: Bitmap): Triple<Float, Float, Offset> {
            val scale = minOf(size.width / bitmap.width, size.height / bitmap.height)
            val w = bitmap.width * scale; val h = bitmap.height * scale
            return Triple(w, h, Offset((size.width - w) / 2f, (size.height - h) / 2f))
        }
        val (w, h, topLeft) = fit(processed)
        val dst = IntSize(w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1)); val off = IntOffset(topLeft.x.toInt(), topLeft.y.toInt())
        drawImage(processed.asImageBitmap(), dstOffset = off, dstSize = dst)
        if (settings.compare && source != null) {
            clipRect(left = topLeft.x + w * settings.split) { drawImage(source.asImageBitmap(), dstOffset = off, dstSize = dst) }
            drawLine(Color(0xFFE5C37B), Offset(topLeft.x + w * settings.split, topLeft.y), Offset(topLeft.x + w * settings.split, topLeft.y + h), 2f)
        }
    }
}

@Composable
private fun PreviewToolbar(settings: AppSettings, onSettings: (AppSettings) -> Unit, hasImage: Boolean) {
    Surface(color = Color(0xFF252525)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                FilterChip(selected = settings.compare, onClick = { onSettings(settings.copy(compare = !settings.compare)) }, label = { Text("Compare") })
                FilterChip(selected = settings.integerScale, onClick = { onSettings(settings.copy(integerScale = !settings.integerScale)) }, label = { Text("Integer scale") })
                FilterChip(selected = settings.liveNoise, onClick = { onSettings(settings.copy(liveNoise = !settings.liveNoise)) }, label = { Text("Live noise") })
                Spacer(Modifier.weight(1f))
                Text("Zoom", color = Color(0xFFBEB8B0), fontSize = 12.sp)
                Slider(value = settings.zoom, onValueChange = { onSettings(settings.copy(zoom = it)) }, valueRange = 1f..4f, modifier = Modifier.width(120.dp), enabled = hasImage)
                Text("${(settings.zoom * 100).toInt()}%", color = Color(0xFFE0DBD4), fontSize = 12.sp)
                TextButton(onClick = { onSettings(settings.copy(zoom = 1f)) }) { Text("Fit") }
            }
            Text("Crop → Digital video → NTSC → Downscale → VCR / Glitch → CRT", color = Color(0xFF827D77), fontSize = 10.sp)
        }
    }
}

@Composable
private fun Subheading(text: String) { Text(text, Modifier.padding(top = 8.dp, bottom = 2.dp), color = Color(0xFFB9A071), fontWeight = FontWeight.SemiBold, fontSize = 12.sp) }

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Checkbox(checked, onChange, Modifier.size(30.dp)); Text(label, color = Color(0xFFD1CBC3), fontSize = 13.sp) }
}

@Composable
private fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit, suffix: String, percent: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color(0xFFD1CBC3), fontSize = 12.sp, modifier = Modifier.weight(1f))
        Text(if (percent) value.percent() else "${formatValue(value)}$suffix", color = Color(0xFFA9A39B), fontSize = 11.sp)
    }
    Slider(value = value.coerceIn(range.start, range.endInclusive), onValueChange = onChange, valueRange = range, modifier = Modifier.fillMaxWidth().height(28.dp))
}

@Composable
private fun <T> ChipRow(items: List<T>, selected: T, label: (T) -> String, onSelected: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEach { item -> FilterChip(selected = item == selected, onClick = { onSelected(item) }, label = { Text(label(item), fontSize = 11.sp) }) }
    }
}

@Composable
private fun ChoiceRow(label: String, options: List<String>, selected: Int, onSelected: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color(0xFFD1CBC3), fontSize = 12.sp, modifier = Modifier.weight(1f))
        var open by remember { mutableStateOf(false) }
        Box {
            TextButton(onClick = { open = true }) { Text(options.getOrElse(selected) { options.first() }, fontSize = 11.sp) }
            DropdownMenu(open, { open = false }) { options.forEachIndexed { i, option -> DropdownMenuItem({ Text(option) }, { open = false; onSelected(i) }) } }
        }
    }
}

private fun formatValue(value: Float): String = if (kotlin.math.abs(value - value.toInt()) < .001f) value.toInt().toString() else String.format(java.util.Locale.US, "%.2f", value)

// Kept local so the screen does not need another graphics utility dependency.
private fun Modifier.graphicsLayerCompat(zoom: Float): Modifier = this.then(Modifier.graphicsLayer(scaleX = zoom, scaleY = zoom))
