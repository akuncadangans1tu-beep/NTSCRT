package com.ntscrt.android.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ntscrt.android.pipeline.AppSettings
import com.ntscrt.android.pipeline.Panel
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Windows-port style UI, rearranged for phone & tablet.
 * - Tablet / wide screen (>= 840dp): persistent sidebar + preview, like the desktop app.
 * - Phone: preview full-screen with a drawer for the full settings stack.
 * The panel names, order and control grouping follow the Windows port.
 */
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
    isVideo: Boolean = false,
    videoDurationMs: Long = 0L,
    videoPositionMs: Long = 0L,
    exportingVideo: Boolean = false,
    exportProgress: Float = 0f,
    onOpenImage: () -> Unit,
    onOpenVideo: () -> Unit = {},
    onSeekVideo: (Long) -> Unit = {},
    onClear: () -> Unit,
    onPreset: (String) -> Unit,
    onExport: () -> Unit,
    onExportVideo: () -> Unit = {},
) {
    val configuration = LocalConfiguration.current
    val widthDp = configuration.screenWidthDp
    val compact = widthDp < 840
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    val sidebar: @Composable (Modifier) -> Unit = { mod ->
        Sidebar(
            settings = settings,
            onSettings = onSettings,
            source = source,
            sourceName = sourceName,
            error = error,
            presetNames = presetNames,
            isVideo = isVideo,
            videoDurationMs = videoDurationMs,
            videoPositionMs = videoPositionMs,
            onSeekVideo = onSeekVideo,
            onOpenImage = onOpenImage,
            onOpenVideo = onOpenVideo,
            onClear = onClear,
            onPreset = onPreset,
            modifier = mod,
        )
    }

    if (compact) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                ModalDrawerSheet(modifier = Modifier.width(min(360, widthDp - 24).dp), drawerContainerColor = PanelBg) {
                    sidebar(Modifier.fillMaxSize())
                }
            }
        ) {
            Column(Modifier.fillMaxSize().background(Color(0xFF181818))) {
                TopBar(
                    settings = settings,
                    presetNames = presetNames,
                    onPreset = onPreset,
                    onExport = onExport,
                    onExportVideo = onExportVideo,
                    isVideo = isVideo,
                    menu = { scope.launch { drawerState.open() } },
                    compact = true,
                )
                PreviewPane(settings, onSettings, source, processed, processing, exportingVideo, exportProgress, Modifier.weight(1f).fillMaxWidth())
            }
        }
    } else {
        // Tablet / desktop-like layout
        Column(Modifier.fillMaxSize().background(Color(0xFF181818))) {
            TopBar(
                settings = settings,
                presetNames = presetNames,
                onPreset = onPreset,
                onExport = onExport,
                onExportVideo = onExportVideo,
                isVideo = isVideo,
                menu = null,
                compact = false,
            )
            Row(Modifier.fillMaxSize()) {
                sidebar(Modifier.width(340.dp).fillMaxHeight())
                PreviewPane(settings, onSettings, source, processed, processing, exportingVideo, exportProgress, Modifier.weight(1f).fillMaxHeight())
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
    onExportVideo: () -> Unit,
    isVideo: Boolean,
    menu: (() -> Unit)?,
    compact: Boolean,
) {
    var presetsOpen by remember { mutableStateOf(false) }
    Surface(color = Color(0xFF242424), tonalElevation = 2.dp) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (menu != null) {
                IconButton(onClick = menu) { Text("☰", fontSize = 22.sp, color = TextMain) }
                Spacer(Modifier.width(2.dp))
            }
            Text("NTSCRT", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = TextMain)
            if (!compact) {
                Text("  Android", color = Color(0xFF8F8A84), fontSize = 12.sp)
            }
            Spacer(Modifier.width(8.dp))
            Box {
                TextButton(onClick = { presetsOpen = true }) { Text("Preset ▾") }
                DropdownMenu(expanded = presetsOpen, onDismissRequest = { presetsOpen = false }) {
                    Column(Modifier.height(460.dp).verticalScroll(rememberScrollState())) {
                        presetNames.forEach { name ->
                            DropdownMenuItem(
                                text = { Text(name.removeSuffix(".json"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                onClick = { presetsOpen = false; onPreset(name) }
                            )
                        }
                    }
                }
            }
            if (!compact) {
                settings.presetName?.let {
                    Text(it, color = Color(0xFF9C958C), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                }
            }
            Spacer(Modifier.weight(1f))
            if (isVideo) {
                TextButton(onClick = onExportVideo) { Text("Export video") }
            }
            TextButton(onClick = onExport) { Text("Export PNG") }
        }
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
    isVideo: Boolean,
    videoDurationMs: Long,
    videoPositionMs: Long,
    onSeekVideo: (Long) -> Unit,
    onOpenImage: () -> Unit,
    onOpenVideo: () -> Unit,
    onClear: () -> Unit,
    onPreset: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxHeight()
            .background(PanelBg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        // ---- Source ----
        SectionHeader(Panel.SOURCE, settings, onSettings)
        if (Panel.SOURCE in settings.openPanels) {
            SourcePanel(
                source = source,
                sourceName = sourceName,
                error = error,
                isVideo = isVideo,
                videoDurationMs = videoDurationMs,
                videoPositionMs = videoPositionMs,
                onSeekVideo = onSeekVideo,
                onOpen = onOpenImage,
                onOpenVideo = onOpenVideo,
                onClear = onClear,
            )
        }
        sectionDivider()

        // ---- Crop ----
        SectionHeader(Panel.CROP, settings, onSettings, enabled = settings.crop.enabled, onEnabled = {
            onSettings(settings.copy(crop = settings.crop.copy(enabled = it)))
        })
        if (Panel.CROP in settings.openPanels) CropPanel(settings, onSettings)
        sectionDivider()

        // ---- Downscale ----
        SectionHeader(Panel.DOWNSCALE, settings, onSettings, enabled = settings.downscaleEnabled, onEnabled = {
            onSettings(settings.copy(downscaleEnabled = it))
        })
        if (Panel.DOWNSCALE in settings.openPanels) DownscalePanel(settings, onSettings)
        sectionDivider()

        // ---- Digital video ----
        SectionHeader(Panel.DIGITAL, settings, onSettings, enabled = settings.digital.enabled, onEnabled = {
            onSettings(settings.copy(digital = settings.digital.copy(enabled = it)))
        }, reset = { onSettings(settings.resetDigital()) })
        if (Panel.DIGITAL in settings.openPanels) DigitalPanel(settings, onSettings)
        sectionDivider()

        // ---- NTSC ----
        SectionHeader(Panel.NTSC, settings, onSettings, enabled = settings.ntsc.enabled, onEnabled = {
            onSettings(settings.copy(ntsc = settings.ntsc.copy(enabled = it)))
        }, reset = { onSettings(settings.resetNtsc()) })
        if (Panel.NTSC in settings.openPanels) NtscPanel(settings, onSettings)
        sectionDivider()

        // ---- VCR ----
        SectionHeader(Panel.VCR, settings, onSettings, enabled = settings.glitch.vcr, onEnabled = {
            onSettings(settings.copy(glitch = settings.glitch.copy(vcr = it)))
        }, reset = { onSettings(settings.resetVcr()) })
        if (Panel.VCR in settings.openPanels) VcrPanel(settings, onSettings)
        sectionDivider()

        // ---- Glitch ----
        SectionHeader(Panel.GLITCH, settings, onSettings, enabled = settings.glitch.enabled, onEnabled = {
            onSettings(settings.copy(glitch = settings.glitch.copy(enabled = it)))
        }, reset = { onSettings(settings.resetGlitch()) })
        if (Panel.GLITCH in settings.openPanels) GlitchPanel(settings, onSettings)
        sectionDivider()

        // ---- CRT ----
        SectionHeader(Panel.CRT, settings, onSettings, enabled = settings.crt.enabled, onEnabled = {
            onSettings(settings.copy(crt = settings.crt.copy(enabled = it)))
        }, reset = { onSettings(settings.resetCrt()) })
        if (Panel.CRT in settings.openPanels) CrtPanel(settings, onSettings)
        sectionDivider()

        // ---- Screen Loop (extra mode, mirrors desktop feature) ----
        var screenLoopOpen by remember { mutableStateOf(settings.screenLoop.enabled) }
        val showLoop = settings.screenLoop.enabled || screenLoopOpen
        Row(
            Modifier.fillMaxWidth().height(43.dp).clickable { screenLoopOpen = !screenLoopOpen },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(if (showLoop) "⌄" else "›", color = Color(0xFFB8B0A6), fontSize = 20.sp, modifier = Modifier.width(23.dp))
            Checkbox(
                checked = settings.screenLoop.enabled,
                onCheckedChange = { onSettings(settings.copy(screenLoop = settings.screenLoop.copy(enabled = it))); screenLoopOpen = true },
                modifier = Modifier.size(29.dp)
            )
            Text("Screen Loop", fontWeight = FontWeight.SemiBold, color = TextMain, modifier = Modifier.weight(1f))
            TextButton(onClick = { onSettings(settings.copy(screenLoop = com.ntscrt.android.pipeline.ScreenLoopSettings())) }) {
                Text("Reset", fontSize = 11.sp, color = AccentSoft)
            }
        }
        if (showLoop) {
            ScreenLoopPanel(settings, onSettings)
        }

        Spacer(Modifier.height(24.dp))
        Note("NTSCRT Android — full pipeline port. Desktop-class effects in a mobile layout.", color = Color(0xFF77726C))
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun sectionDivider() {
    HorizontalDivider(color = PanelBorder, modifier = Modifier.padding(top = 2.dp))
}

@Composable
private fun SectionHeader(
    panel: Panel,
    settings: AppSettings,
    onSettings: (AppSettings) -> Unit,
    enabled: Boolean? = null,
    onEnabled: ((Boolean) -> Unit)? = null,
    reset: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().height(43.dp).clickable { onSettings(settings.toggle(panel)) },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            if (panel in settings.openPanels) "⌄" else "›",
            color = Color(0xFFB8B0A6),
            fontSize = 20.sp,
            modifier = Modifier.width(23.dp)
        )
        if (enabled != null && onEnabled != null) {
            Checkbox(checked = enabled, onCheckedChange = onEnabled, modifier = Modifier.size(29.dp))
        }
        Text(panel.title, fontWeight = FontWeight.SemiBold, color = TextMain, modifier = Modifier.weight(1f))
        if (reset != null) {
            TextButton(onClick = reset) { Text("Reset", fontSize = 11.sp, color = AccentSoft) }
        }
    }
}

@Composable
private fun PreviewPane(
    settings: AppSettings,
    onSettings: (AppSettings) -> Unit,
    source: Bitmap?,
    processed: Bitmap?,
    processing: Boolean,
    exportingVideo: Boolean = false,
    exportProgress: Float = 0f,
    modifier: Modifier = Modifier,
) {
    Column(modifier.background(Color(0xFF111111))) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .clipToBounds()
                .background(Color(0xFF101010))
        ) {
            if (processed != null) {
                PreviewCanvas(settings, onSettings, source, processed)
            } else {
                Column(
                    Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text("NTSCRT", fontSize = 42.sp, fontWeight = FontWeight.Bold, color = Color(0xFF383838))
                    Spacer(Modifier.height(8.dp))
                    Text("Open a picture to preview the full Windows pipeline", color = Color(0xFF77716A))
                    Spacer(Modifier.height(4.dp))
                    Text("Crop · Digital · NTSC · Downscale · VCR · Glitch · CRT", color = Color(0xFF5E5A56), fontSize = 11.sp)
                }
            }
            if (processing || exportingVideo) {
                Surface(
                    Modifier.align(Alignment.TopCenter).padding(12.dp),
                    color = Color(0xCC292929),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    val label = if (exportingVideo) "Exporting video… ${(exportProgress * 100).toInt()}%" else "Processing…"
                    Text(label, Modifier.padding(horizontal = 14.dp, vertical = 8.dp), color = Color(0xFFE6D3B3), fontSize = 12.sp)
                }
            }
        }
        PreviewToolbar(settings, onSettings, processed != null)
    }
}

@Composable
private fun PreviewCanvas(
    settings: AppSettings,
    onSettings: (AppSettings) -> Unit,
    source: Bitmap?,
    processed: Bitmap,
) {
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    var viewW by remember { mutableFloatStateOf(1f) }
    var viewH by remember { mutableFloatStateOf(1f) }

    // Clamp pan when zoom changes down.
    val zoom = settings.zoom.coerceIn(1f, 6f)

    Canvas(
        Modifier
            .fillMaxSize()
            .onSizeChanged { viewW = it.width.toFloat(); viewH = it.height.toFloat() }
            .pointerInput(settings.compare, zoom) {
                detectTransformGestures { centroid, pan, gestureZoom, _ ->
                    if (settings.compare) {
                        // In compare mode, horizontal movement controls the split.
                        val newSplit = ((centroid.x - panX) / (viewW * zoom).coerceAtLeast(1f)).coerceIn(0.02f, 0.98f)
                        onSettings(settings.copy(split = ((centroid.x) / viewW).coerceIn(0.02f, 0.98f)))
                    } else {
                        val newZoom = (zoom * gestureZoom).coerceIn(1f, 6f)
                        panX += pan.x
                        panY += pan.y
                        if (newZoom != zoom) onSettings(settings.copy(zoom = newZoom))
                    }
                }
            }
            .pointerInput(settings.compare) {
                detectTapGestures(onDoubleTap = {
                    panX = 0f; panY = 0f; onSettings(settings.copy(zoom = 1f))
                })
            }
    ) {
        val bmpW = processed.width.toFloat()
        val bmpH = processed.height.toFloat()
        val fitScale = min(size.width / bmpW, size.height / bmpH)
        val drawW = bmpW * fitScale * zoom
        val drawH = bmpH * fitScale * zoom
        val left = (size.width - drawW) / 2f + panX
        val top = (size.height - drawH) / 2f + panY
        val dstSize = IntSize(drawW.roundToInt().coerceAtLeast(1), drawH.roundToInt().coerceAtLeast(1))
        val dstOffset = IntOffset(left.roundToInt(), top.roundToInt())

        drawImage(processed.asImageBitmap(), dstOffset = dstOffset, dstSize = dstSize)

        if (settings.compare && source != null) {
            val splitX = left + drawW * settings.split.coerceIn(0.02f, 0.98f)
            // Draw the original on the right side of split.
            clipRect(left = splitX, top = top, right = left + drawW, bottom = top + drawH) {
                drawImage(source.asImageBitmap(), dstOffset = dstOffset, dstSize = dstSize)
            }
            drawLine(
                Color(0xFFE5C37B),
                Offset(splitX, top),
                Offset(splitX, top + drawH),
                strokeWidth = 3f
            )
            // small handle
            drawCircle(Color(0xFFE5C37B), radius = 7f, center = Offset(splitX, top + drawH / 2f))
        }
    }
}

@Composable
private fun PreviewToolbar(
    settings: AppSettings,
    onSettings: (AppSettings) -> Unit,
    hasImage: Boolean,
) {
    Surface(color = Color(0xFF252525), tonalElevation = 1.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                FilterChip(selected = settings.compare, onClick = { onSettings(settings.copy(compare = !settings.compare)) }, label = { Text("Compare") })
                FilterChip(selected = settings.integerScale, onClick = { onSettings(settings.copy(integerScale = !settings.integerScale)) }, label = { Text("Integer") })
                FilterChip(selected = settings.liveNoise, onClick = { onSettings(settings.copy(liveNoise = !settings.liveNoise)) }, label = { Text("Live noise") })
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { onSettings(settings.copy(zoom = 1f)) }) { Text("Fit") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Zoom", color = Color(0xFFBEB8B0), fontSize = 12.sp)
                Slider(
                    value = settings.zoom.coerceIn(1f, 6f),
                    onValueChange = { onSettings(settings.copy(zoom = it)) },
                    valueRange = 1f..6f,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    enabled = hasImage
                )
                Text("${(settings.zoom * 100).roundToInt()}%", color = Color(0xFFE0DBD4), fontSize = 12.sp)
            }
            if (settings.compare) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Split", color = Color(0xFFBEB8B0), fontSize = 12.sp)
                    Slider(
                        value = settings.split,
                        onValueChange = { onSettings(settings.copy(split = it)) },
                        valueRange = 0.02f..0.98f,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                        enabled = hasImage
                    )
                    Text("${(settings.split * 100).roundToInt()}%", color = Color(0xFFE0DBD4), fontSize = 12.sp)
                }
            }
            Text(
                "Crop → Digital video → NTSC → Downscale → VCR / Glitch → CRT  •  Double-tap preview to fit",
                color = Color(0xFF827D77),
                fontSize = 10.sp
            )
        }
    }
}
