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
import androidx.compose.runtime.mutableIntStateOf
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
import com.ntscrt.android.ui.NtscrtScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

    val presets = remember { PresetLoader.names(context) }

    val openImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            processing = true
            val bitmap = withContext(Dispatchers.IO) { BitmapLoader.decode(context.contentResolver, uri) }
            if (bitmap == null) {
                error = "Couldn't open that picture"
            } else {
                source = bitmap
                sourceName = uri.lastPathSegment?.substringAfterLast('/') ?: "Picture"
                error = null
                frameTick = 0
            }
            processing = false
        }
    }
    val exportImage = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri: Uri? ->
        val bmp = processed
        if (uri == null || bmp == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                    } ?: false
                }.getOrDefault(false)
            }
            Toast.makeText(context, if (ok) "Exported PNG" else "Export failed", Toast.LENGTH_SHORT).show()
        }
    }

    // Live noise animation tick (desktop-style "Live noise")
    LaunchedEffect(source, settings.liveNoise, settings.screenLoop.enabled) {
        if (source == null) return@LaunchedEffect
        if (!settings.liveNoise && !settings.screenLoop.enabled) return@LaunchedEffect
        while (true) {
            delay(140L) // ~7 fps tick for animated noise/screen loop
            frameTick++
        }
    }

    // Render pipeline
    LaunchedEffect(source, settings, frameTick) {
        val input = source
        if (input == null) {
            processed = null
            return@LaunchedEffect
        }
        processing = true
        val frame = if (settings.liveNoise || settings.screenLoop.enabled) frameTick else 0
        processed = withContext(Dispatchers.Default) {
            runCatching { ImagePipeline.process(input, settings, frame) }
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
        onOpenImage = { openImage.launch("image/*") },
        onClear = {
            source = null
            sourceName = null
            processed = null
            error = null
            frameTick = 0
        },
        onPreset = { name ->
            scope.launch {
                runCatching { PresetLoader.load(context, name, settings) }
                    .onSuccess { settings = it; frameTick = 0 }
                    .onFailure { error = "Preset failed: ${it.message}" }
            }
        },
        onExport = {
            if (processed == null) Toast.makeText(context, "Open a picture first", Toast.LENGTH_SHORT).show()
            else exportImage.launch("ntscrt-${settings.presetName ?: "export"}.png")
        }
    )
}
