package com.ntscrt.android

import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.ntscrt.android.pipeline.AppSettings
import com.ntscrt.android.pipeline.BitmapLoader
import com.ntscrt.android.pipeline.ImagePipeline
import com.ntscrt.android.pipeline.PresetLoader
import com.ntscrt.android.ui.NtscrtView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private lateinit var ntscrtView: NtscrtView
    private val workScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var renderJob: Job? = null
    private var renderToken = 0

    private var settings = AppSettings()
    private var source: Bitmap? = null
    private var processed: Bitmap? = null
    private var sourceName: String? = null

    private val presetNames by lazy { PresetLoader.names(this) }

    private val openImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        workScope.launch {
            ntscrtView.showProcessing(true)
            val result = withContext(Dispatchers.IO) { BitmapLoader.decode(contentResolver, uri) }
            if (result == null) {
                ntscrtView.setError("Couldn't open that picture")
                ntscrtView.showProcessing(false)
            } else {
                source = result
                sourceName = uri.lastPathSegment?.substringAfterLast('/') ?: "Picture"
                ntscrtView.setError(null)
                render()
            }
        }
    }

    private val exportImage = registerForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri: Uri? ->
        if (uri == null || processed == null) return@registerForActivityResult
        workScope.launch {
            val success = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openOutputStream(uri)?.use { output ->
                        processed!!.compress(Bitmap.CompressFormat.PNG, 100, output)
                    } ?: false
                }.getOrDefault(false)
            }
            Toast.makeText(this@MainActivity, if (success) "Exported PNG" else "Export failed", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        window.statusBarColor = Color.rgb(17, 20, 22)
        window.navigationBarColor = Color.rgb(17, 20, 22)

        ntscrtView = NtscrtView(
            context = this,
            presetNames = presetNames,
            onSettingsChanged = { next ->
                settings = next
                render()
            },
            onOpenImage = { openImage.launch("image/*") },
            onClear = {
                source = null
                processed = null
                sourceName = null
                updateView()
            },
            onPresetMenu = { showPresetMenu() },
            onExport = {
                if (processed == null) Toast.makeText(this, "Open a picture first", Toast.LENGTH_SHORT).show()
                else exportImage.launch("ntscrt.png")
            }
        )
        setContentView(ntscrtView)

        // The reference Windows window opens with a visible frame. This is a
        // bundled sample only; Open… replaces it with the user's picture.
        source = BitmapFactory.decodeResource(resources, R.drawable.game_frame)
        sourceName = "game-frame.png"
        updateView()
        render()
    }

    private fun showPresetMenu() {
        if (presetNames.isEmpty()) return
        android.app.AlertDialog.Builder(this)
            .setTitle("Preset")
            .setItems(presetNames.map { it.removeSuffix(".json") }.toTypedArray()) { _, which ->
                workScope.launch {
                    runCatching { PresetLoader.load(this@MainActivity, presetNames[which], settings) }
                        .onSuccess {
                            settings = it
                            updateView()
                            render()
                        }
                        .onFailure { ntscrtView.setError("Preset failed: ${it.message}") }
                }
            }
            .show()
    }

    private fun render() {
        val input = source
        if (input == null) {
            renderToken++
            renderJob?.cancel()
            processed = null
            updateView()
            return
        }
        val token = ++renderToken
        val currentSettings = settings
        ntscrtView.showProcessing(true)
        renderJob?.cancel()
        renderJob = workScope.launch(Dispatchers.Default) {
            val result = ImagePipeline.process(input, currentSettings)
            withContext(Dispatchers.Main) {
                if (token == renderToken) {
                    processed = result
                    updateView()
                    ntscrtView.showProcessing(false)
                }
            }
        }
    }

    private fun updateView() {
        if (!::ntscrtView.isInitialized) return
        ntscrtView.setState(settings, source, processed, sourceName)
    }

    override fun onDestroy() {
        renderJob?.cancel()
        workScope.cancel()
        super.onDestroy()
    }
}
