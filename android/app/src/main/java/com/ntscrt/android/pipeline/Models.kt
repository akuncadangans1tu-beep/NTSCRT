package com.ntscrt.android.pipeline

import android.content.Context
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The Android settings mirror the Windows egui port's stage order and the
 * flat JSON look format shared by the Mac and Windows applications.
 */
enum class DownscaleMethod(val display: String) {
    CHUNKY("Chunky"),
    SMOOTH("Smooth"),
    BILINEAR("Bilinear"),
    BICUBIC("Bicubic"),
    LANCZOS("Lanczos")
}

enum class CropRatio(val display: String, val value: Float) {
    SQUARE("1:1", 1f),
    RATIO_3_4("3:4", 3f / 4f),
    RATIO_2_3("2:3", 2f / 3f),
    RATIO_9_16("9:16", 9f / 16f),
    RATIO_1_2("1:2", .5f),
    RATIO_4_3("4:3", 4f / 3f),
    RATIO_3_2("3:2", 1.5f),
    RATIO_16_9("16:9", 16f / 9f),
    RATIO_2_1("2:1", 2f)
}

enum class CrtShader(val display: String) {
    APERTURE("CRT Aperture"),
    EASYMODE("CRT Easymode"),
    GLOW_GAUSS("CRT Glow (Gaussian)"),
    GLOW_LANCZOS("CRT Glow (Lanczos)"),
    HYLLIAN("CRT Hyllian"),
    ROYALE("CRT Royale"),
    SIM("CRT Sim")
}

enum class Panel(val title: String) {
    SOURCE("Source"), CROP("Crop"), DOWNSCALE("Downscale"), DIGITAL("Digital video"),
    NTSC("NTSC (TV)"), VCR("VCR"), GLITCH("Glitch"), CRT("CRT")
}

data class CropSettings(
    val enabled: Boolean = false,
    val ratio: CropRatio = CropRatio.SQUARE,
    val x: Float = .5f,
    val y: Float = .5f,
    val scale: Float = 1f
)

data class DigitalSettings(
    val enabled: Boolean = false,
    val frameRate: Float = 24f,
    val fields: Int = 1,
    val sensor: Int = 2,
    val smear: Float = 0f,
    val aliasing: Float = .82f,
    val sensorNoise: Float = .37f,
    val lowLightNoise: Float = .14f,
    val noiseReduction: Float = 0f,
    val ccdResponse: Float = .16f,
    val whiteBalance: Float = 0f,
    val tint: Float = 0f,
    val saturation: Float = 1f,
    val sharpening: Float = .25f,
    val sharpeningWidth: Float = 1.3f,
    val codec: Int = 0,
    val blockSize: Int = 1,
    val chroma: Int = 3,
    val chromaUpsampling: Int = 1,
    val quality: Float = .749f,
    val keyframeInterval: Float = 0f,
    val fixedBitrate: Float = 0f,
    val bitrateLimit: Float = 0f,
    val dataLoss: Float = 0f,
    val datamosh: Float = 0f
)

data class NtscSettings(
    val enabled: Boolean = true,
    val randomSeed: Int = 0,
    val useField: Int = 4,
    val intensity: Float = 1f,
    val horizontalIntensity: Float = .3f,
    val verticalIntensity: Float = .3f,
    val filterType: Int = 1,
    val inputLumaFilter: Int = 2,
    val lumaSmear: Float = .669f,
    val lumaNoise: Boolean = true,
    val lumaNoiseIntensity: Float = .153f,
    val lumaNoiseFrequency: Float = .5f,
    val chromaNoise: Boolean = true,
    val chromaNoiseIntensity: Float = .131f,
    val chromaNoiseFrequency: Float = .078f,
    val chromaLoss: Float = .004f,
    val phaseError: Float = .016f,
    val phaseNoise: Float = .066f,
    val compositeNoise: Boolean = true,
    val compositeNoiseIntensity: Float = .159f,
    val compositeNoiseFrequency: Float = .282f,
    val snow: Float = 0f
)

data class GlitchSettings(
    val vcr: Boolean = false,
    val enabled: Boolean = false,
    val rfCrawl: Float = 0f,
    val signalStrength: Float = 1f,
    val verticalHold: Float = 0f,
    val horizontalHold: Float = 0f,
    val afcSpeed: Float = .5f,
    val brightness: Float = 0f,
    val ghost: Float = 0f,
    val ghostDelay: Float = 2f,
    val hum: Float = 0f,
    val tapeSeed: Int = 1,
    val tapeSpeed: Int = 0,
    val tapeGeneration: Int = 0,
    val tapeWear: Float = 0f,
    val dropouts: Float = 0f,
    val scratches: Float = 0f,
    val creases: Float = 0f,
    val edgeDamage: Float = 0f,
    val mold: Float = 0f,
    val stickyShed: Float = 0f,
    val headWear: Float = 0f,
    val headDirt: Float = 0f,
    val dirtBuildup: Float = 0f,
    val headMismatch: Float = 0f,
    val headSwitching: Float = 0f,
    val flutter: Float = 0f,
    val tracking: Float = 0f,
    val search: Float = 1f
)

data class CrtSettings(
    val enabled: Boolean = false,
    val shader: CrtShader = CrtShader.GLOW_GAUSS,
    val bloom: Float = .1f,
    val boost: Float = 1.1f,
    val curvature: Float = 0f,
    val mask: Float = 0f,
    val warp: Float = .04f,
    val scanlines: Float = .18f
)

data class AppSettings(
    val crop: CropSettings = CropSettings(),
    val downscaleEnabled: Boolean = true,
    val downscaleWidth: Int = 320,
    val downscaleMethod: DownscaleMethod = DownscaleMethod.SMOOTH,
    val digital: DigitalSettings = DigitalSettings(),
    val ntsc: NtscSettings = NtscSettings(),
    val glitch: GlitchSettings = GlitchSettings(),
    val crt: CrtSettings = CrtSettings(),
    val compare: Boolean = false,
    val integerScale: Boolean = true,
    val liveNoise: Boolean = true,
    val zoom: Float = 1f,
    val split: Float = .5f,
    val presetName: String? = null,
    val openPanels: Set<Panel> = setOf(Panel.SOURCE, Panel.DOWNSCALE, Panel.NTSC)
) {
    fun toggle(panel: Panel): AppSettings = copy(openPanels = if (panel in openPanels) openPanels - panel else openPanels + panel)
    fun resetNtsc() = copy(ntsc = NtscSettings())
    fun resetGlitch() = copy(glitch = glitch.copy(
        enabled = false, rfCrawl = 0f, signalStrength = 1f, verticalHold = 0f,
        horizontalHold = 0f, brightness = 0f, ghost = 0f, ghostDelay = 2f, hum = 0f
    ))
}

object PresetLoader {
    fun names(context: Context): List<String> = context.assets.list("presets")
        ?.filter { it.endsWith(".json", true) }
        ?.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it })
        ?: emptyList()

    fun load(context: Context, fileName: String, base: AppSettings): AppSettings {
        val json = context.assets.open("presets/$fileName").bufferedReader().use { JSONObject(it.readText()) }
        var result = base.copy(presetName = fileName.removeSuffix(".json"))
        json.optJSONObject("crop")?.let { c ->
            result = result.copy(crop = result.crop.copy(
                enabled = c.optBoolean("enabled", true),
                x = c.optDouble("x", .5).toFloat(), y = c.optDouble("y", .5).toFloat(),
                scale = c.optDouble("scale", 1.0).toFloat()
            ))
        }
        json.optJSONObject("downscale")?.let { d ->
            result = result.copy(
                downscaleEnabled = d.optBoolean("enabled", result.downscaleEnabled),
                downscaleWidth = d.optInt("width", result.downscaleWidth).coerceIn(64, 1920),
                downscaleMethod = when (d.optString("method", "area").lowercase(Locale.US)) {
                    "nearest" -> DownscaleMethod.CHUNKY
                    "bilinear" -> DownscaleMethod.BILINEAR
                    "bicubic" -> DownscaleMethod.BICUBIC
                    "lanczos" -> DownscaleMethod.LANCZOS
                    else -> DownscaleMethod.SMOOTH
                }
            )
        }
        json.optJSONObject("digital")?.let { d ->
            val v = d.optJSONObject("values") ?: d
            result = result.copy(digital = result.digital.copy(
                enabled = d.optBoolean("enabled", result.digital.enabled),
                frameRate = v.f("frame_rate", result.digital.frameRate),
                fields = v.i("fields", result.digital.fields), sensor = v.i("sensor", result.digital.sensor),
                aliasing = v.f("aliasing", result.digital.aliasing), sensorNoise = v.f("sensor_noise", result.digital.sensorNoise),
                lowLightNoise = v.f("low_light_noise", result.digital.lowLightNoise), noiseReduction = v.f("noise_reduction", result.digital.noiseReduction),
                ccdResponse = v.f("ccd_response", result.digital.ccdResponse), whiteBalance = v.f("white_balance", result.digital.whiteBalance),
                tint = v.f("tint", result.digital.tint), saturation = v.f("saturation", result.digital.saturation),
                sharpening = v.f("sharpening", result.digital.sharpening), quality = v.f("quality", result.digital.quality),
                codec = v.i("codec", result.digital.codec), chroma = v.i("chroma", result.digital.chroma),
                keyframeInterval = v.f("keyframe_interval", result.digital.keyframeInterval), datamosh = v.f("datamosh", result.digital.datamosh),
                dataLoss = v.f("data_loss", result.digital.dataLoss)
            ))
        }
        json.optJSONObject("ntsc")?.let { n ->
            val v = n.optJSONObject("settings") ?: n
            result = result.copy(ntsc = result.ntsc.copy(
                enabled = n.optBoolean("enabled", result.ntsc.enabled),
                randomSeed = v.i("random_seed", result.ntsc.randomSeed), useField = v.i("use_field", result.ntsc.useField),
                horizontalIntensity = v.f("bandwidth_scale", result.ntsc.horizontalIntensity),
                verticalIntensity = v.f("vertical_scale", result.ntsc.verticalIntensity),
                filterType = v.i("filter_type", result.ntsc.filterType), lumaSmear = v.f("luma_smear", result.ntsc.lumaSmear),
                lumaNoise = v.optBoolean("luma_noise", result.ntsc.lumaNoise), lumaNoiseIntensity = v.f("luma_noise_intensity", result.ntsc.lumaNoiseIntensity),
                lumaNoiseFrequency = v.f("luma_noise_frequency", result.ntsc.lumaNoiseFrequency), chromaNoise = v.optBoolean("chroma_noise", result.ntsc.chromaNoise),
                chromaNoiseIntensity = v.f("chroma_noise_intensity", result.ntsc.chromaNoiseIntensity), chromaNoiseFrequency = v.f("chroma_noise_frequency", result.ntsc.chromaNoiseFrequency),
                chromaLoss = v.f("vhs_chroma_loss", result.ntsc.chromaLoss), phaseError = v.f("chroma_phase_error", result.ntsc.phaseError),
                phaseNoise = v.f("chroma_phase_noise_intensity", result.ntsc.phaseNoise), compositeNoise = v.optBoolean("composite_noise", result.ntsc.compositeNoise),
                compositeNoiseIntensity = v.f("composite_noise_intensity", result.ntsc.compositeNoiseIntensity), compositeNoiseFrequency = v.f("composite_noise_frequency", result.ntsc.compositeNoiseFrequency),
                snow = v.f("snow_intensity", result.ntsc.snow)
            ))
        }
        json.optJSONObject("glitch")?.let { g ->
            val v = g.optJSONObject("values") ?: g
            result = result.copy(glitch = result.glitch.copy(
                enabled = g.optBoolean("enabled", result.glitch.enabled), vcr = v.f("vcr", if (result.glitch.vcr) 1f else 0f) >= .5f,
                signalStrength = v.f("signal_strength", result.glitch.signalStrength), verticalHold = v.f("vertical_hold", result.glitch.verticalHold),
                horizontalHold = v.f("horizontal_hold", result.glitch.horizontalHold), afcSpeed = v.f("afc_speed", result.glitch.afcSpeed),
                brightness = v.f("brightness", result.glitch.brightness), ghost = v.f("ghost_level", result.glitch.ghost), ghostDelay = v.f("ghost_delay", result.glitch.ghostDelay),
                hum = v.f("hum", result.glitch.hum), tapeSeed = v.i("tape_seed", result.glitch.tapeSeed), tapeSpeed = v.i("tape_speed", result.glitch.tapeSpeed),
                tapeGeneration = v.i("tape_generation", result.glitch.tapeGeneration), tapeWear = v.f("tape_wear", result.glitch.tapeWear), dropouts = v.f("tape_dropouts", result.glitch.dropouts),
                scratches = v.f("tape_scratches", result.glitch.scratches), creases = v.f("tape_creases", result.glitch.creases), edgeDamage = v.f("tape_edge_damage", result.glitch.edgeDamage),
                mold = v.f("tape_mold", result.glitch.mold), stickyShed = v.f("tape_sticky", result.glitch.stickyShed), headWear = v.f("head_wear", result.glitch.headWear),
                headDirt = v.f("head_dirt", result.glitch.headDirt), dirtBuildup = v.f("dirt_buildup", result.glitch.dirtBuildup), headMismatch = v.f("head_mismatch", result.glitch.headMismatch),
                headSwitching = v.f("head_switch", result.glitch.headSwitching), flutter = v.f("transport_flutter", result.glitch.flutter), tracking = v.f("tracking_offset", result.glitch.tracking), search = v.f("search_speed", result.glitch.search)
            ))
        }
        json.optJSONObject("shader")?.let { c ->
            result = result.copy(crt = result.crt.copy(
                enabled = c.optBoolean("enabled", result.crt.enabled),
                shader = when (c.optString("preset", "glow_gauss")) {
                    "aperture" -> CrtShader.APERTURE; "easymode" -> CrtShader.EASYMODE; "glow_lanczos" -> CrtShader.GLOW_LANCZOS
                    "hyllian" -> CrtShader.HYLLIAN; "royale" -> CrtShader.ROYALE; "sim" -> CrtShader.SIM; else -> CrtShader.GLOW_GAUSS
                }
            ))
        }
        return result
    }

    private fun JSONObject.f(key: String, default: Float): Float = if (has(key)) optDouble(key, default.toDouble()).toFloat() else default
    private fun JSONObject.i(key: String, default: Int): Int = if (has(key)) optInt(key, default) else default
}

private fun Float.clean(): Float = if (isFinite()) this else 0f
fun Float.percent(): String = "${(this.coerceIn(0f, 1f) * 100f).roundToInt()}%"
