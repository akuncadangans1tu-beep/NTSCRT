package com.ntscrt.android

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.platform.LocalContext
import com.ntscrt.android.pipeline.AppSettings
import com.ntscrt.android.pipeline.BitmapLoader
import com.ntscrt.android.pipeline.ImagePipeline
import com.ntscrt.android.pipeline.PresetLoader
import com.ntscrt.android.pipeline.VideoInfo
import com.ntscrt.android.pipeline.VideoProcessor
import com.ntscrt.android.ui.NtscrtScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(29, 29, 29)
        window.navigationBarColor = Color.rgb(18, 18, 18)
        setContent { NtscrtTheme { NtscrtApp() } }
    }
}

@Composable
private fun NtscrtTheme(content: @Composable () -> Unit) {
    val colors = darkColorScheme(
        primary = ComposeColor(0xFFD7A15A),
        onPrimary = ComposeColor(0xFF22170A),
        secondary = ComposeColor(0xFFB3C7D8),
        background = ComposeColor(0xFF181818),
        surface = ComposeColor(0xFF242424),
        surfaceVariant = ComposeColor(0xFF303030),
        onSurface = ComposeColor(0xFFE5E1DC),
        onSurfaceVariant = ComposeColor(0xFFBEB8B0)
    )
    MaterialTheme(colorScheme = colors, content = content)
}

@Composable
private fun NtscrtApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf(AppSettings()) }
    var source by remember { mutableStateOf<Bitmap?>(null) }
    var sourceName by remember { mutableStateOf<String?>(null) }
    var processed by remember { mutableStateOf<Bitmap?>(null) }
    var processing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var frameTick by remember { mutableIntStateOf(0) }

    // Video state
    var videoUri by remember { mutableStateOf<Uri?>(null) }
    var videoInfo by remember { mutableStateOf<VideoInfo?>(null) }
    var videoPositionMs by remember { mutableLongStateOf(0L) }
    var pendingSeekMs by remember { mutableLongStateOf(-1L) }
    var exportingVideo by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableFloatStateOf(0f) }

    val presets = remember { PresetLoader.names(context) }

    fun clearAll() {
        source = null
        sourceName = null
        processed = null
        error = null
        frameTick = 0
        videoUri = null
        videoInfo = null
        videoPositionMs = 0L
        pendingSeekMs = -1L
    }

    val openImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            processing = true
            error = null
            val bitmap = withContext(Dispatchers.IO) { BitmapLoader.decode(context.contentResolver, uri) }
            if (bitmap == null) {
                error = "Couldn't open that picture"
            } else {
                clearAll()
                source = bitmap
                sourceName = uri.lastPathSegment?.substringAfterLast('/') ?: "Picture"
            }
            processing = false
        }
    }

    val openVideo = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            processing = true
            error = null
            val info = withContext(Dispatchers.IO) { VideoProcessor.readInfo(context.contentResolver, uri) }
            val frame = withContext(Dispatchers.IO) {
                val raw = VideoProcessor.readFrame(context.contentResolver, uri, 0L)
                if (raw != null && info != null) VideoProcessor.rotateIfNeeded(raw, info.rotation) else raw
            }
            if (info == null || frame == null) {
                error = "Couldn't open that video"
            } else {
                clearAll()
                videoUri = uri
                videoInfo = info
                videoPositionMs = 0L
                source = frame
                sourceName = uri.lastPathSegment?.substringAfterLast('/') ?: "Video"
            }
            processing = false
        }
    }

    val exportImage = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri: Uri? ->
        val src = source
        if (uri == null || src == null) return@rememberLauncherForActivityResult
        scope.launch {
            processing = true
            val bmp = withContext(Dispatchers.Default) {
                val frame = if (settings.liveNoise || settings.screenLoop.enabled) frameTick else 0
                ImagePipeline.process(src, settings, frame, 1600)
            }
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                    } ?: false
                }.getOrDefault(false)
            }
            processing = false
            Toast.makeText(context, if (ok) "Exported PNG" else "Export failed", Toast.LENGTH_SHORT).show()
        }
    }

    val exportVideoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) { uri: Uri? ->
        val vUri = videoUri
        val vInfo = videoInfo
        if (uri == null || vUri == null || vInfo == null) return@rememberLauncherForActivityResult
        scope.launch {
            exportingVideo = true
            exportProgress = 0f
            error = null
            val tmp = File(context.cacheDir, "ntscrt-export-${System.currentTimeMillis()}.mp4")
            val result = withContext(Dispatchers.Default) {
                VideoProcessor.exportVideo(
                    resolver = context.contentResolver,
                    inputUri = vUri,
                    outputFile = tmp,
                    settings = settings,
                    fps = vInfo.frameRate.coerceIn(12f, 30f),
                    maxSide = 960,
                    onProgress = { exportProgress = it }
                )
            }
            if (result != null) {
                error = "Video export failed: $result"
                tmp.delete()
            } else {
                val copied = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            tmp.inputStream().use { inp -> inp.copyTo(out) }
                        }
                        true
                    }.getOrDefault(false)
                }
                tmp.delete()
                Toast.makeText(context, if (copied) "Exported video" else "Export failed", Toast.LENGTH_SHORT).show()
            }
            exportingVideo = false
            exportProgress = 0f
        }
    }

    // Debounced video seek: wait a bit after the last seek before decoding.
    LaunchedEffect(pendingSeekMs, videoUri) {
        val vUri = videoUri ?: return@LaunchedEffect
        val seek = pendingSeekMs
        if (seek < 0L) return@LaunchedEffect
        delay(180L)
        if (pendingSeekMs != seek) return@LaunchedEffect
        processing = true
        val frame = withContext(Dispatchers.IO) {
            val raw = VideoProcessor.readFrame(context.contentResolver, vUri, seek * 1000L)
            val info = videoInfo
            if (raw != null && info != null) VideoProcessor.rotateIfNeeded(raw, info.rotation) else raw
        }
        if (frame != null) {
            source = frame
            videoPositionMs = seek
        }
        processing = false
    }

    // Live noise animation tick (only for still images).
    LaunchedEffect(source, settings.liveNoise, settings.screenLoop.enabled, videoUri) {
        if (source == null) return@LaunchedEffect
        if (videoUri != null) return@LaunchedEffect
        if (!settings.liveNoise && !settings.screenLoop.enabled) return@LaunchedEffect
        while (true) {
            delay(160L) // ~6 fps tick for animated noise/screen loop (lighter on old phones)
            frameTick++
        }
    }

    // Render pipeline (preview). For video, re-render when source frame changes.
    LaunchedEffect(source, settings, frameTick) {
        val input = source
        if (input == null) {
            processed = null
            return@LaunchedEffect
        }
        processing = true
        val frame = if (settings.liveNoise || settings.screenLoop.enabled) frameTick else 0
        val maxSide = if (videoUri != null) 960 else 1280
        processed = withContext(Dispatchers.Default) {
            runCatching { ImagePipeline.process(input, settings, frame, maxSide) }
                .getOrElse {
                    error = "Render error: ${it.message}"
                    null
                }
        }
        processing = false
    }

    NtscrtScreen(
        settings = settings,
        onSettings = { settings = it },
        source = source,
        processed = processed,
        sourceName = sourceName,
        processing = processing,
        error = error,
        presetNames = presets,
        isVideo = videoUri != null,
        videoDurationMs = videoInfo?.durationMs ?: 0L,
        videoPositionMs = videoPositionMs,
        exportingVideo = exportingVideo,
        exportProgress = exportProgress,
        onOpenImage = { openImage.launch("image/*") },
        onOpenVideo = { openVideo.launch("video/*") },
        onSeekVideo = { ms -> pendingSeekMs = ms.coerceAtLeast(0L) },
        onClear = { clearAll() },
        onPreset = { name ->
            scope.launch {
                runCatching { PresetLoader.load(context, name, settings) }
                    .onSuccess { settings = it; frameTick = 0 }
                    .onFailure { error = "Preset failed: ${it.message}" }
            }
        },
        onExport = {
            if (processed == null) Toast.makeText(context, "Open a picture or video frame first", Toast.LENGTH_SHORT).show()
            else exportImage.launch("ntscrt-${settings.presetName ?: "export"}.png")
        },
        onExportVideo = {
            if (videoUri == null) {
                Toast.makeText(context, "Open a video first", Toast.LENGTH_SHORT).show()
            } else if (exportingVideo) {
                Toast.makeText(context, "Export already in progress", Toast.LENGTH_SHORT).show()
            } else {
                exportVideoLauncher.launch("ntscrt-${settings.presetName ?: "video"}.mp4")
            }
        }
    )
}
