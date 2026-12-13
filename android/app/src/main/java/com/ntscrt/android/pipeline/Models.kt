package com.ntscrt.android.pipeline

import android.content.Context
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Android port model layer.
 *
 * The names, groupings, and JSON shape follow the Windows port / Mac app look
 * format so presets round-trip and the UI reads like the desktop app. The
 * Android renderer implements the same stage order:
 * crop -> digital video -> NTSC -> downscale -> VCR/glitch -> CRT.
 */

enum class Panel(val title: String) {
    SOURCE("Source"),
    CROP("Crop"),
    DOWNSCALE("Downscale"),
    DIGITAL("Digital video"),
    NTSC("NTSC (TV)"),
    VCR("VCR"),
    GLITCH("Glitch"),
    CRT("CRT"),
}

enum class DownscaleMethod(val raw: String, val display: String) {
    CHUNKY("nearest", "Chunky"),
    NEAREST_AA("nearest+", "Nearest+"),
    SMOOTH("area", "Smooth"),
    BILINEAR("bilinear", "Bilinear"),
    BICUBIC("bicubic", "Bicubic"),
    LANCZOS("lanczos", "Lanczos");
    companion object {
        fun fromRaw(raw: String): DownscaleMethod = entries.firstOrNull { it.raw == raw.lowercase(Locale.US) }
            ?: when (raw.lowercase(Locale.US)) {
                "smooth" -> SMOOTH
                "nearest" -> CHUNKY
                else -> SMOOTH
            }
    }
}

enum class CropRatio(val display: String, val value: Float) {
    SQUARE("1:1", 1f),
    RATIO_3_4("3:4", 3f / 4f),
    RATIO_2_3("2:3", 2f / 3f),
    RATIO_9_16("9:16", 9f / 16f),
    RATIO_1_2("1:2", 0.5f),
    RATIO_4_3("4:3", 4f / 3f),
    RATIO_3_2("3:2", 1.5f),
    RATIO_16_9("16:9", 16f / 9f),
    RATIO_2_1("2:1", 2f);
}

enum class CrtShader(val raw: String, val display: String) {
    APERTURE("aperture", "CRT Aperture"),
    EASYMODE("easymode", "CRT Easymode"),
    GLOW_GAUSS("glow_gauss", "CRT Glow (Gaussian)"),
    GLOW_LANCZOS("glow_lanczos", "CRT Glow (Lanczos)"),
    HYLLIAN("hyllian", "CRT Hyllian"),
    ROYALE("royale", "CRT Royale"),
    SIM("sim", "CRT Sim");
    companion object { fun fromRaw(raw: String) = entries.firstOrNull { it.raw == raw } ?: GLOW_GAUSS }
}

data class CropSettings(
    val enabled: Boolean = false,
    val ratio: CropRatio = CropRatio.SQUARE,
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val scale: Float = 1f,
)

/** Digital video: mirrors port/engine codec DigitalParam ids. */
data class DigitalSettings(
    val enabled: Boolean = false,
    // Capture
    val frameRate: Float = 24f,
    val fields: Int = 1,            // 0 progressive,1 one field,2 woven,3 blended
    val sensor: Int = 2,            // 0 three chips,1 webcam,2 camcorder
    val smear: Float = 0f,
    val aliasing: Float = 0.82f,
    val sensorNoise: Float = 0.37f,
    val lowLightNoise: Float = 0.14f,
    val noiseReduction: Float = 0f,
    // Picture
    val ccdResponse: Float = 0.16f,
    val whiteBalance: Float = 0f,
    val tint: Float = 0f,
    val saturation: Float = 1f,
    val sharpening: Float = 0.25f,
    val sharpeningWidth: Float = 1.3f,
    // Compression
    val codec: Int = 0,             // 0 DCT, 1 Block colors
    val blockSize: Int = 1,
    val chroma: Int = 3,            // 0 4:4:4,1 4:2:2,2 4:2:0,3 4:1:1
    val chromaUpsampling: Int = 1,  // 0 nearest,1 bilinear
    val quality: Float = 0.749f,
    val keyframeInterval: Float = 0f,
    val fixedBitrate: Float = 0f,
    val bitrateLimit: Float = 0f,
    val dataLoss: Float = 0f,
    val datamosh: Float = 0f,
)

/** NTSC settings: flat ntsc-rs-compatible values used by presets and the UI. */
data class NtscSettings(
    val enabled: Boolean = true,
    val randomSeed: Int = 0,
    val useField: Int = 4,
    val filterType: Int = 1,         // 0 constant-k (softer), 1 butterworth (sharper)
    val inputLumaFilter: Int = 2,
    val chromaLowpassIn: Int = 1,
    val chromaDemodulation: Int = 1,
    val lumaSmear: Float = 0.6692f,
    val compositePreemphasis: Float = 0f,
    val videoScanlinePhaseShift: Int = 0,
    val videoScanlinePhaseShiftOffset: Int = 3,
    val scaleWithVideoSize: Boolean = true,
    val bandwidthScale: Float = 0.3f,       // Horizontal intensity
    val verticalScale: Float = 0.3f,         // Vertical intensity
    val compositeNoise: Boolean = true,
    val compositeNoiseIntensity: Float = 0.15917027f,
    val compositeNoiseFrequency: Float = 0.28247526f,
    val compositeNoiseDetail: Int = 1,
    val snowIntensity: Float = 0f,
    val snowAnisotropy: Float = 0.5f,
    val ringing: Boolean = true,
    val ringingFrequency: Float = 0.45f,
    val ringingPower: Float = 5.674f,
    val ringingScale: Float = 4.935f,
    val lumaNoise: Boolean = true,
    val lumaNoiseIntensity: Float = 0.153f,
    val lumaNoiseFrequency: Float = 0.5f,
    val lumaNoiseDetail: Int = 1,
    val chromaNoise: Boolean = true,
    val chromaNoiseIntensity: Float = 0.13054194f,
    val chromaNoiseFrequency: Float = 0.0777f,
    val chromaNoiseDetail: Int = 1,
    val chromaPhaseError: Float = 0.016f,
    val chromaPhaseNoiseIntensity: Float = 0.06609468f,
    val chromaDelayHorizontal: Float = 1.727964f,
    val chromaDelayVertical: Float = 2f,
    val chromaLowpassOut: Int = 1,
    // VHS / head switching / tracking noise (retired in desktop UI but kept for preset compat)
    val vhsSettings: Boolean = false,
    val vhsTapeSpeed: Int = 3,
    val vhsChromaLoss: Float = 0.003639156f,
    val vhsSharpenEnabled: Boolean = false,
    val vhsSharpen: Float = 0.5f,
    val vhsSharpenFrequency: Float = 1f,
    val vhsEdgeWaveEnabled: Boolean = false,
    val vhsEdgeWave: Float = 0.3422619f,
    val vhsEdgeWaveSpeed: Float = 4f,
    val vhsEdgeWaveFrequency: Float = 0.05f,
    val vhsEdgeWaveDetail: Int = 1,
    val vhsChromaVertBlend: Boolean = true,
    val headSwitching: Boolean = false,
    val headSwitchingHeight: Float = 8f,
    val headSwitchingOffset: Float = 3f,
    val headSwitchingHorizontalShift: Float = 41.57f,
    val headSwitchingStartMidLine: Boolean = true,
    val headSwitchingMidLinePosition: Float = 0.5f,
    val headSwitchingMidLineJitter: Float = 0.181f,
    val trackingNoise: Boolean = false,
    val trackingNoiseHeight: Float = 63f,
    val trackingNoiseWaveIntensity: Float = 15f,
    val trackingNoiseSnowIntensity: Float = 0.025f,
    val trackingNoiseSnowAnisotropy: Float = 0.5f,
    val trackingNoiseNoiseIntensity: Float = 0.25f,
)

/**
 * VCR / Glitch settings mirror port/engine glitch::params ids (flat map).
 * We keep typed fields for the common controls and a backing map for full fidelity.
 */
data class GlitchSettings(
    // Reception / TV
    val enabled: Boolean = false,
    val rf: Boolean = false,
    val rfCrawl: Float = 0f,
    val rfColor: Float = 1f,
    val rfSmear: Float = 0f,
    val rfSoft: Float = 0f,
    val rfOffset: Float = 0f,
    val signalStrength: Float = 1f,
    val verticalHold: Float = 0f,
    val horizontalHold: Float = 0f,
    val afcSpeed: Float = 0.5f,
    val brightness: Float = 0f,
    val ghostLevel: Float = 0f,
    val ghostDelay: Float = 2f,
    val hum: Float = 0f,
    val closedCaptions: Boolean = true,
    // VCR
    val vcr: Boolean = false,
    val tapeSeed: Int = 1,
    val tapeSpeed: Int = 0,         // 0 SP,1 LP,2 EP
    val tapeGeneration: Int = 0,    // 0 original..3 third copy
    val tapeWear: Float = 0f,
    val tapeDropouts: Float = 0f,
    val tapeScratches: Float = 0f,
    val tapeCreases: Float = 0f,
    val tapeEdgeDamage: Float = 0f,
    val tapeMold: Float = 0f,
    val tapeSticky: Float = 0f,
    val tapeVaseline: Float = 0f,
    val headWear: Float = 0f,
    val headDirt: Float = 0f,
    val dirtBuildup: Float = 0f,
    val headMismatch: Float = 0f,
    val headSwitch: Float = 0f,
    val backTension: Float = 0f,
    val transportFlutter: Float = 0f,
    val trackingOffset: Float = 0f,
    val searchSpeed: Float = 1f,
    val dropoutCompensation: Boolean = true,
)

data class CrtSettings(
    val enabled: Boolean = false,
    val shader: CrtShader = CrtShader.GLOW_GAUSS,
    // shared Android CRT controls (software renderer)
    val scanlines: Float = 0.18f,
    val mask: Float = 0f,
    val curvature: Float = 0f,
    val warp: Float = 0.04f,
    val bloom: Float = 0.10f,
    val boost: Float = 1.10f,
    val halation: Float = 0.0f,
    val vignette: Float = 0.12f,
)

data class ScreenLoopSettings(
    val enabled: Boolean = false,
    val zoom: Float = 0.92f,
    val rotate: Float = 0f,
    val driftX: Float = 0f,
    val driftY: Float = 0f,
    val softness: Float = 0.08f,
    val color: Float = 1f,
    val push: Float = 0f,
    val spin: Float = 0f,
    val wobble: Float = 0f,
    val iterations: Int = 6,
    val lumaKey: Float = 0f,
    val ghost: Float = 0.08f,
)

data class AppSettings(
    val crop: CropSettings = CropSettings(),
    val downscaleEnabled: Boolean = true,
    val downscaleWidth: Int = 320,
    val downscaleMethod: DownscaleMethod = DownscaleMethod.SMOOTH,
    val downscaleOneField: Boolean = false,
    val digital: DigitalSettings = DigitalSettings(),
    val ntsc: NtscSettings = NtscSettings(),
    val glitch: GlitchSettings = GlitchSettings(),
    val crt: CrtSettings = CrtSettings(),
    val screenLoop: ScreenLoopSettings = ScreenLoopSettings(),
    // Preview / UI state
    val compare: Boolean = false,
    val integerScale: Boolean = true,
    val liveNoise: Boolean = true,
    val zoom: Float = 1f,
    val split: Float = 0.5f,
    val presetName: String? = null,
    val openPanels: Set<Panel> = setOf(Panel.SOURCE, Panel.DOWNSCALE, Panel.NTSC),
) {
    fun toggle(panel: Panel): AppSettings = copy(openPanels = if (panel in openPanels) openPanels - panel else openPanels + panel)
    fun resetNtsc() = copy(ntsc = NtscSettings())
    fun resetDigital() = copy(digital = DigitalSettings())
    fun resetGlitch() = copy(glitch = GlitchSettings())
    fun resetVcr() = copy(glitch = glitch.copy(
        vcr = false, tapeSeed = glitch.tapeSeed, tapeSpeed = 0, tapeGeneration = 0,
        tapeWear = 0f, tapeDropouts = 0f, tapeScratches = 0f, tapeCreases = 0f,
        tapeEdgeDamage = 0f, tapeMold = 0f, tapeSticky = 0f, tapeVaseline = 0f,
        headWear = 0f, headDirt = 0f, dirtBuildup = 0f, headMismatch = 0f,
        headSwitch = 0f, backTension = 0f, transportFlutter = 0f, trackingOffset = 0f,
        searchSpeed = 1f, dropoutCompensation = true,
    ))
    fun resetCrt() = copy(crt = CrtSettings())
}

/* ----------------------------- Presets --------------------------------- */

object PresetLoader {
    fun names(context: Context): List<String> = context.assets.list("presets")
        ?.filter { it.endsWith(".json", ignoreCase = true) }
        ?.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it })
        ?: emptyList()

    fun load(context: Context, fileName: String, base: AppSettings): AppSettings {
        val json = context.assets.open("presets/$fileName").bufferedReader().use { JSONObject(it.readText()) }
        return fromJson(json, base).copy(presetName = fileName.removeSuffix(".json"))
    }

    fun fromJson(json: JSONObject, base: AppSettings = AppSettings()): AppSettings {
        var r = base
        json.optJSONObject("crop")?.let { c ->
            val ratioRaw = c.optString("ratio", "")
            val ratio = CropRatio.entries.firstOrNull { it.display == ratioRaw } ?: base.crop.ratio
            r = r.copy(crop = r.crop.copy(
                enabled = c.optBoolean("enabled", true),
                ratio = ratio,
                x = c.f("x", r.crop.x), y = c.f("y", r.crop.y), scale = c.f("scale", r.crop.scale),
            ))
        }
        json.optJSONObject("downscale")?.let { d ->
            r = r.copy(
                downscaleEnabled = d.optBoolean("enabled", r.downscaleEnabled),
                downscaleWidth = d.optInt("width", r.downscaleWidth).coerceIn(16, 4096),
                downscaleMethod = DownscaleMethod.fromRaw(d.optString("method", r.downscaleMethod.raw)),
                downscaleOneField = d.optBoolean("one_field", r.downscaleOneField),
            )
        }
        json.optJSONObject("digital")?.let { d ->
            val v = d.optJSONObject("values") ?: d
            r = r.copy(digital = r.digital.copy(
                enabled = d.optBoolean("enabled", r.digital.enabled),
                frameRate = v.f("frame_rate", r.digital.frameRate),
                fields = v.i("fields", r.digital.fields),
                sensor = v.i("sensor", r.digital.sensor),
                smear = v.f("smear", r.digital.smear),
                aliasing = v.f("aliasing", r.digital.aliasing),
                sensorNoise = v.f("sensor_noise", r.digital.sensorNoise),
                lowLightNoise = v.f("low_light_noise", r.digital.lowLightNoise),
                noiseReduction = v.f("noise_reduction", r.digital.noiseReduction),
                ccdResponse = v.f("ccd_response", r.digital.ccdResponse),
                whiteBalance = v.f("white_balance", r.digital.whiteBalance),
                tint = v.f("tint", r.digital.tint),
                saturation = v.f("saturation", r.digital.saturation),
                sharpening = v.f("sharpening", r.digital.sharpening),
                sharpeningWidth = v.f("sharpening_width", r.digital.sharpeningWidth),
                codec = v.i("codec", r.digital.codec),
                blockSize = v.i("block_size", r.digital.blockSize),
                chroma = v.i("chroma", r.digital.chroma),
                chromaUpsampling = v.i("chroma_upsampling", r.digital.chromaUpsampling),
                quality = v.f("quality", r.digital.quality),
                keyframeInterval = v.f("keyframe_interval", r.digital.keyframeInterval),
                fixedBitrate = v.f("fixed_bitrate", r.digital.fixedBitrate),
                bitrateLimit = v.f("bitrate_limit", r.digital.bitrateLimit),
                dataLoss = v.f("data_loss", r.digital.dataLoss),
                datamosh = v.f("datamosh", r.digital.datamosh),
            ))
        }
        json.optJSONObject("ntsc")?.let { n ->
            val v = n.optJSONObject("settings") ?: n
            r = r.copy(ntsc = r.ntsc.copy(
                enabled = n.optBoolean("enabled", r.ntsc.enabled),
                randomSeed = v.i("random_seed", r.ntsc.randomSeed),
                useField = v.i("use_field", r.ntsc.useField),
                filterType = v.i("filter_type", r.ntsc.filterType),
                inputLumaFilter = v.i("input_luma_filter", r.ntsc.inputLumaFilter),
                chromaLowpassIn = v.i("chroma_lowpass_in", r.ntsc.chromaLowpassIn),
                chromaDemodulation = v.i("chroma_demodulation", r.ntsc.chromaDemodulation),
                lumaSmear = v.f("luma_smear", r.ntsc.lumaSmear),
                compositePreemphasis = v.f("composite_preemphasis", r.ntsc.compositePreemphasis),
                videoScanlinePhaseShift = v.i("video_scanline_phase_shift", r.ntsc.videoScanlinePhaseShift),
                videoScanlinePhaseShiftOffset = v.i("video_scanline_phase_shift_offset", r.ntsc.videoScanlinePhaseShiftOffset),
                scaleWithVideoSize = v.b("scale_with_video_size", r.ntsc.scaleWithVideoSize),
                bandwidthScale = v.f("bandwidth_scale", r.ntsc.bandwidthScale),
                verticalScale = v.f("vertical_scale", r.ntsc.verticalScale),
                compositeNoise = v.b("composite_noise", r.ntsc.compositeNoise),
                compositeNoiseIntensity = v.f("composite_noise_intensity", r.ntsc.compositeNoiseIntensity),
                compositeNoiseFrequency = v.f("composite_noise_frequency", r.ntsc.compositeNoiseFrequency),
                compositeNoiseDetail = v.i("composite_noise_detail", r.ntsc.compositeNoiseDetail),
                snowIntensity = v.f("snow_intensity", r.ntsc.snowIntensity),
                snowAnisotropy = v.f("snow_anisotropy", r.ntsc.snowAnisotropy),
                ringing = v.b("ringing", r.ntsc.ringing),
                ringingFrequency = v.f("ringing_frequency", r.ntsc.ringingFrequency),
                ringingPower = v.f("ringing_power", r.ntsc.ringingPower),
                ringingScale = v.f("ringing_scale", r.ntsc.ringingScale),
                lumaNoise = v.b("luma_noise", r.ntsc.lumaNoise),
                lumaNoiseIntensity = v.f("luma_noise_intensity", r.ntsc.lumaNoiseIntensity),
                lumaNoiseFrequency = v.f("luma_noise_frequency", r.ntsc.lumaNoiseFrequency),
                lumaNoiseDetail = v.i("luma_noise_detail", r.ntsc.lumaNoiseDetail),
                chromaNoise = v.b("chroma_noise", r.ntsc.chromaNoise),
                chromaNoiseIntensity = v.f("chroma_noise_intensity", r.ntsc.chromaNoiseIntensity),
                chromaNoiseFrequency = v.f("chroma_noise_frequency", r.ntsc.chromaNoiseFrequency),
                chromaNoiseDetail = v.i("chroma_noise_detail", r.ntsc.chromaNoiseDetail),
                chromaPhaseError = v.f("chroma_phase_error", r.ntsc.chromaPhaseError),
                chromaPhaseNoiseIntensity = v.f("chroma_phase_noise_intensity", r.ntsc.chromaPhaseNoiseIntensity),
                chromaDelayHorizontal = v.f("chroma_delay_horizontal", r.ntsc.chromaDelayHorizontal),
                chromaDelayVertical = v.f("chroma_delay_vertical", r.ntsc.chromaDelayVertical),
                chromaLowpassOut = v.i("chroma_lowpass_out", r.ntsc.chromaLowpassOut),
                vhsSettings = v.b("vhs_settings", r.ntsc.vhsSettings),
                vhsTapeSpeed = v.i("vhs_tape_speed", r.ntsc.vhsTapeSpeed),
                vhsChromaLoss = v.f("vhs_chroma_loss", r.ntsc.vhsChromaLoss),
                vhsSharpenEnabled = v.b("vhs_sharpen_enabled", r.ntsc.vhsSharpenEnabled),
                vhsSharpen = v.f("vhs_sharpen", r.ntsc.vhsSharpen),
                vhsSharpenFrequency = v.f("vhs_sharpen_frequency", r.ntsc.vhsSharpenFrequency),
                vhsEdgeWaveEnabled = v.b("vhs_edge_wave_enabled", r.ntsc.vhsEdgeWaveEnabled),
                vhsEdgeWave = v.f("vhs_edge_wave", r.ntsc.vhsEdgeWave),
                vhsEdgeWaveSpeed = v.f("vhs_edge_wave_speed", r.ntsc.vhsEdgeWaveSpeed),
                vhsEdgeWaveFrequency = v.f("vhs_edge_wave_frequency", r.ntsc.vhsEdgeWaveFrequency),
                vhsEdgeWaveDetail = v.i("vhs_edge_wave_detail", r.ntsc.vhsEdgeWaveDetail),
                vhsChromaVertBlend = v.b("vhs_chroma_vert_blend", r.ntsc.vhsChromaVertBlend),
                headSwitching = v.b("head_switching", r.ntsc.headSwitching),
                headSwitchingHeight = v.f("head_switching_height", r.ntsc.headSwitchingHeight),
                headSwitchingOffset = v.f("head_switching_offset", r.ntsc.headSwitchingOffset),
                headSwitchingHorizontalShift = v.f("head_switching_horizontal_shift", r.ntsc.headSwitchingHorizontalShift),
                headSwitchingStartMidLine = v.b("head_switching_start_mid_line", r.ntsc.headSwitchingStartMidLine),
                headSwitchingMidLinePosition = v.f("head_switching_mid_line_position", r.ntsc.headSwitchingMidLinePosition),
                headSwitchingMidLineJitter = v.f("head_switching_mid_line_jitter", r.ntsc.headSwitchingMidLineJitter),
                trackingNoise = v.b("tracking_noise", r.ntsc.trackingNoise),
                trackingNoiseHeight = v.f("tracking_noise_height", r.ntsc.trackingNoiseHeight),
                trackingNoiseWaveIntensity = v.f("tracking_noise_wave_intensity", r.ntsc.trackingNoiseWaveIntensity),
                trackingNoiseSnowIntensity = v.f("tracking_noise_snow_intensity", r.ntsc.trackingNoiseSnowIntensity),
                trackingNoiseSnowAnisotropy = v.f("tracking_noise_snow_anisotropy", r.ntsc.trackingNoiseSnowAnisotropy),
                trackingNoiseNoiseIntensity = v.f("tracking_noise_noise_intensity", r.ntsc.trackingNoiseNoiseIntensity),
            ))
        }
        json.optJSONObject("glitch")?.let { g ->
            val v = g.optJSONObject("values") ?: g
            r = r.copy(glitch = r.glitch.copy(
                enabled = g.optBoolean("enabled", r.glitch.enabled),
                vcr = v.b("vcr", r.glitch.vcr) || v.f("vcr", if (r.glitch.vcr) 1f else 0f) >= .5f,
                rf = v.b("rf", r.glitch.rf),
                rfCrawl = v.f("rf_crawl", r.glitch.rfCrawl),
                rfColor = v.f("rf_color", r.glitch.rfColor),
                rfSmear = v.f("rf_smear", r.glitch.rfSmear),
                rfSoft = v.f("rf_soft", r.glitch.rfSoft),
                rfOffset = v.f("rf_offset", r.glitch.rfOffset),
                signalStrength = v.f("signal_strength", r.glitch.signalStrength),
                verticalHold = v.f("vertical_hold", r.glitch.verticalHold),
                horizontalHold = v.f("horizontal_hold", r.glitch.horizontalHold),
                afcSpeed = v.f("afc_speed", r.glitch.afcSpeed),
                brightness = v.f("brightness", r.glitch.brightness),
                ghostLevel = v.f("ghost_level", r.glitch.ghostLevel),
                ghostDelay = v.f("ghost_delay", r.glitch.ghostDelay),
                hum = v.f("hum", r.glitch.hum),
                closedCaptions = v.b("closed_captions", r.glitch.closedCaptions),
                tapeSeed = v.i("tape_seed", r.glitch.tapeSeed),
                tapeSpeed = v.i("tape_speed", r.glitch.tapeSpeed),
                tapeGeneration = v.i("tape_generation", r.glitch.tapeGeneration),
                tapeWear = v.f("tape_wear", r.glitch.tapeWear),
                tapeDropouts = v.f("tape_dropouts", r.glitch.tapeDropouts),
                tapeScratches = v.f("tape_scratches", r.glitch.tapeScratches),
                tapeCreases = v.f("tape_creases", r.glitch.tapeCreases),
                tapeEdgeDamage = v.f("tape_edge_damage", r.glitch.tapeEdgeDamage),
                tapeMold = v.f("tape_mold", r.glitch.tapeMold),
                tapeSticky = v.f("tape_sticky", r.glitch.tapeSticky),
                tapeVaseline = v.f("tape_vaseline", r.glitch.tapeVaseline),
                headWear = v.f("head_wear", r.glitch.headWear),
                headDirt = v.f("head_dirt", r.glitch.headDirt),
                dirtBuildup = v.f("dirt_buildup", r.glitch.dirtBuildup),
                headMismatch = v.f("head_mismatch", r.glitch.headMismatch),
                headSwitch = v.f("head_switch", r.glitch.headSwitch),
                backTension = v.f("back_tension", r.glitch.backTension),
                transportFlutter = v.f("transport_flutter", r.glitch.transportFlutter),
                trackingOffset = v.f("tracking_offset", r.glitch.trackingOffset),
                searchSpeed = v.f("search_speed", r.glitch.searchSpeed),
                dropoutCompensation = v.b("dropout_compensation", r.glitch.dropoutCompensation),
            ))
        }
        json.optJSONObject("shader")?.let { c ->
            r = r.copy(crt = r.crt.copy(
                enabled = c.optBoolean("enabled", r.crt.enabled),
                shader = CrtShader.fromRaw(c.optString("preset", r.crt.shader.raw)),
            ))
            val values = c.optJSONObject("values")
            if (values != null) {
                r = r.copy(crt = r.crt.copy(
                    scanlines = values.f("scanlines", values.f("SCANLINE_STRENGTH", r.crt.scanlines)),
                    mask = values.f("mask", values.f("MASK_STRENGTH", r.crt.mask)),
                    curvature = values.f("curvature", r.crt.curvature),
                    warp = values.f("warp", values.f("CRT_CURVATURE", r.crt.warp)),
                    bloom = values.f("bloom", values.f("BLOOM", r.crt.bloom)),
                    boost = values.f("boost", values.f("BRIGHTNESS", r.crt.boost)),
                    halation = values.f("halation", r.crt.halation),
                    vignette = values.f("vignette", r.crt.vignette),
                ))
            }
        }
        // "shader" key in some presets is named "shader", "crt" in others
        json.optJSONObject("crt")?.let { c ->
            r = r.copy(crt = r.crt.copy(enabled = c.optBoolean("enabled", r.crt.enabled)))
        }
        return r
    }

    private fun JSONObject.f(key: String, default: Float): Float =
        if (has(key)) optDouble(key, default.toDouble()).toFloat() else default
    private fun JSONObject.i(key: String, default: Int): Int =
        if (has(key)) optInt(key, default) else default
    private fun JSONObject.b(key: String, default: Boolean): Boolean = when {
        !has(key) -> default
        opt(key) is Boolean -> optBoolean(key, default)
        else -> optDouble(key, if (default) 1.0 else 0.0) != 0.0
    }
}

fun Float.percent(): String = "${(this.coerceIn(0f, 1f) * 100f).roundToInt()}%"
fun Float.fmt(digits: Int = 2): String = if (abs(this - this.roundToInt()) < 0.001f) this.roundToInt().toString()
    else "%.${digits}f".format(Locale.US, this)
