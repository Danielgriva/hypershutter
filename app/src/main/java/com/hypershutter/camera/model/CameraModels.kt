package com.hypershutter.camera.model

import android.graphics.Bitmap
import android.hardware.camera2.CameraMetadata
import android.net.Uri
import android.util.Size
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Five specialized long-exposure capture engines designed to push smartphone sensors
 * far beyond native single-frame exposure ceilings.
 */
enum class ExposureMode(
    val shortLabel: String,
    val title: String,
    val subtitle: String,
    val defaultBoostEv: Float,
    val defaultSubShutterPolicy: SubShutterPolicy
) {
    SILKY(
        shortLabel = "SILKY",
        title = "Virtual ND / Silky Motion",
        subtitle = "Linear temporal average — smooth water, drifting clouds & zero highlight blowout for 1m–30m+",
        defaultBoostEv = 0.0f,
        defaultSubShutterPolicy = SubShutterPolicy.BALANCED_FAST
    ),
    ASTRO(
        shortLabel = "ASTRO",
        title = "Deep Astro Integration",
        subtitle = "Pushes hardware max shutter + 32-bit photon accumulation, dark-frame & hot-pixel suppression",
        defaultBoostEv = 1.6f,
        defaultSubShutterPolicy = SubShutterPolicy.PUSH_HARDWARE_MAX
    ),
    TRAILS(
        shortLabel = "TRAILS",
        title = "Noise-Gated Light Trails",
        subtitle = "Olympus-style Live Composite — silky denoised night background + crisp car, firework & star trails",
        defaultBoostEv = 0.3f,
        defaultSubShutterPolicy = SubShutterPolicy.MEDIUM_LONG
    ),
    MOTION(
        shortLabel = "MOTION",
        title = "Dreamy Ghost / Glow",
        subtitle = "Hybrid 70% smooth average + 30% peak highlight trails for kinetic urban & waterfall accents",
        defaultBoostEv = 0.4f,
        defaultSubShutterPolicy = SubShutterPolicy.BALANCED_FAST
    ),
    RAW_MAX(
        shortLabel = "RAW MAX",
        title = "Hardware Single-Shot Max",
        subtitle = "Direct single-frame Camera2 sensor limit push with native 16-bit DNG RAW + JPEG output",
        defaultBoostEv = 0.0f,
        defaultSubShutterPolicy = SubShutterPolicy.PUSH_HARDWARE_MAX
    )
}

enum class SubShutterPolicy {
    BALANCED_FAST,
    MEDIUM_LONG,
    PUSH_HARDWARE_MAX
}

enum class ResolutionTier(
    val label: String,
    val maxPixels: Long,
    val description: String
) {
    FAST_4K("4K Fast (~8 MP)", 8_500_000L, "Blazing accumulation speed for 10m–30m+ sessions"),
    FULL_12MP("Full 12 MP", 13_000_000L, "Native flagship detail with full 32-bit float precision"),
    ULTRA_20MP("Ultra (~20 MP)", 20_500_000L, "Maximum detail on high-RAM devices (auto-capped safely)")
}

enum class OutputFormat(val label: String, val extension: String, val mimeType: String) {
    JPEG_PRO("JPEG 98% + EXIF", "jpg", "image/jpeg"),
    PNG_LOSSLESS("Lossless PNG", "png", "image/png")
}

enum class WhiteBalancePreset(val label: String, val kelvin: Int?) {
    AUTO("AWB", null),
    ASTRO_NEUTRAL("Astro", 4300),
    TUNGSTEN("3200K", 3200),
    FLUORESCENT("4000K", 4000),
    DAYLIGHT("5500K", 5500),
    CLOUDY("6500K", 6500),
    SHADE("7500K", 7500),
    CUSTOM("Kelvin", 5000)
}

enum class GridOverlay(val label: String) {
    OFF("Off"),
    THIRDS("3×3"),
    GOLDEN("Phi"),
    CROSSHAIR("Astro +")
}

enum class HardwareNoiseReductionMode(val label: String, val camera2Value: Int) {
    OFF("Off (Preserve Stars)", CameraMetadata.NOISE_REDUCTION_MODE_OFF),
    MINIMAL("Minimal", CameraMetadata.NOISE_REDUCTION_MODE_MINIMAL),
    HIGH_QUALITY("High Quality", CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY)
}

enum class ActiveDial {
    NONE, SHUTTER, ISO, FOCUS, WHITE_BALANCE, GAIN
}

/**
 * Duration presets spanning seconds to extended multi-minute captures plus unlimited BULB.
 * [durationSeconds] == 0 means unlimited BULB (tap to start, tap to stop).
 */
data class DurationPreset(
    val label: String,
    val durationSeconds: Int
) {
    val isBulb: Boolean get() = durationSeconds <= 0

    companion object {
        val ALL = listOf(
            DurationPreset("10s", 10),
            DurationPreset("30s", 30),
            DurationPreset("1m", 60),
            DurationPreset("2m", 120),
            DurationPreset("5m", 300),
            DurationPreset("10m", 600),
            DurationPreset("15m", 900),
            DurationPreset("30m", 1800),
            DurationPreset("BULB ∞", 0)
        )
    }
}

/**
 * Comprehensive hardware capability report extracted directly from Camera2 CameraCharacteristics.
 */
data class CameraLensInfo(
    val cameraId: String,
    val displayLabel: String,
    val lensFacing: Int,
    val hardwareLevel: Int,
    val hardwareLevelLabel: String,
    val supportsManualSensor: Boolean,
    val supportsManualPostProcessing: Boolean,
    val supportsRawDng: Boolean,
    val minExposureNs: Long,
    val maxExposureNs: Long,
    val minIso: Int,
    val maxIso: Int,
    val maxAnalogIso: Int,
    val minFocusDistanceDiopters: Float,
    val hyperfocalDistanceDiopters: Float,
    val supportsManualFocus: Boolean,
    val focalLengthMm: Float,
    val apertureF: Float,
    val sensorWidthMm: Float,
    val sensorHeightMm: Float,
    val pixelArrayWidth: Int,
    val pixelArrayHeight: Int,
    val sensorOrientation: Int,
    val supportedOisModes: List<Int>,
    val supportedNoiseReductionModes: List<Int>,
    val yuvSizes: List<Size>,
    val rawSizes: List<Size>,
    val aeCompensationMin: Int,
    val aeCompensationMax: Int,
    val aeCompensationStep: Float
) {
    val megapixels: Float
        get() = (pixelArrayWidth.toFloat() * pixelArrayHeight.toFloat()) / 1_000_000f

    val maxExposureSeconds: Double
        get() = maxExposureNs / 1_000_000_000.0

    val supportsOis: Boolean
        get() = supportedOisModes.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)
}

/**
 * User-configurable pro settings applied to both hardware Camera2 requests and the stacking engine.
 */
data class CaptureConfig(
    val mode: ExposureMode = ExposureMode.ASTRO,
    val targetDurationSeconds: Int = 60, // Default 1 minute!
    val autoSubShutter: Boolean = true,
    val manualSubShutterNs: Long = 2_000_000_000L, // 2.0s default manual sub-frame
    val autoIso: Boolean = false,
    val manualIso: Int = 800,
    val autoFocus: Boolean = true,
    val manualFocusDiopters: Float = 0f, // 0.0f = Infinity
    val wbPreset: WhiteBalancePreset = WhiteBalancePreset.AUTO,
    val customKelvin: Int = 4800,
    val selfTimerSeconds: Int = 0, // 0, 3, 5, 10
    val resolutionTier: ResolutionTier = ResolutionTier.FULL_12MP,
    val outputFormat: OutputFormat = OutputFormat.JPEG_PRO,
    val disableStabilizationOnCapture: Boolean = true,
    val noiseReductionMode: HardwareNoiseReductionMode = HardwareNoiseReductionMode.OFF,
    val hotPixelCorrection: Boolean = true,
    val linearToneCurve: Boolean = false,
    val autoSaveOnComplete: Boolean = true,
    val nightVisionDimEnabled: Boolean = true,
    val gridOverlay: GridOverlay = GridOverlay.THIRDS,
    val showHorizonLevel: Boolean = true,
    val showHistogram: Boolean = true,
    val trailNoiseGate: Float = 0.035f,
    val useDarkFrameSubtraction: Boolean = true,
    val liveBoostViewfinder: Boolean = true
) {
    val isBulb: Boolean get() = targetDurationSeconds <= 0
}

/**
 * Non-destructive 32-bit float HDR post-capture darkroom adjustments.
 */
data class DevelopParams(
    val exposureEv: Float = 0f,          // -2.5 .. +4.5 EV
    val blackPoint: Float = 0.0f,        // 0.0 .. 0.20
    val highlightRollOff: Float = 1.0f,  // 0.0 (linear) .. 1.5 (strong filmic roll-off)
    val saturation: Float = 1.08f,       // 0.0 .. 1.8
    val temperatureShift: Float = 0.0f,  // -0.35 (cooler) .. +0.35 (warmer)
    val removeHotPixels: Boolean = true,
    val motionTrailBlend: Float = 0.35f  // Used in MOTION mode
)

/**
 * Real-time sensor and environmental telemetry streamed from Camera2 TotalCaptureResult + Android sensors.
 */
data class LiveTelemetry(
    val appliedExposureNs: Long = 0L,
    val appliedIso: Int = 0,
    val appliedFocusDiopters: Float = 0f,
    val afState: Int = 0,
    val batteryTempC: Float = 0f,
    val batteryPercent: Int = 100,
    val pitchDegrees: Float = 0f,
    val rollDegrees: Float = 0f,
    val deviceRotationDegrees: Int = 0,
    val captureResolutionText: String = "",
    val effectiveSubShutterNs: Long = 0L
)

/**
 * Live state of an active or recently finished extended long exposure session.
 */
sealed class CapturePhase {
    data object Idle : CapturePhase()
    data class Countdown(val remainingSeconds: Int) : CapturePhase()
    data class CalibratingDarkFrame(
        val capturedFrames: Int,
        val targetFrames: Int
    ) : CapturePhase()
    data class Capturing(
        val mode: ExposureMode,
        val elapsedMs: Long,
        val targetMs: Long, // 0 = BULB
        val frameCount: Int,
        val totalIntegratedExposureSec: Double,
        val lastSubShutterSec: Double,
        val lastIso: Int,
        val noiseReductionGainDb: Float,
        val nightDimActive: Boolean
    ) : CapturePhase()
    data object Finalizing : CapturePhase()
}

data class SavedPhoto(
    val id: Long,
    val uri: Uri,
    val displayName: String,
    val dateTakenMs: Long,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val mimeType: String,
    val exposureSummary: String = ""
)

object CameraFormatters {
    fun formatShutterNs(ns: Long): String {
        if (ns <= 0L) return "AUTO"
        val sec = ns / 1_000_000_000.0
        return formatShutterSeconds(sec)
    }

    fun formatShutterSeconds(sec: Double): String {
        return when {
            sec <= 0.0 -> "AUTO"
            sec >= 60.0 -> {
                val mins = (sec / 60.0).toInt()
                val rem = sec - mins * 60.0
                if (rem < 0.5) "${mins}m" else "${mins}m ${rem.roundToInt()}s"
            }
            sec >= 10.0 -> String.format("%.0fs", sec)
            sec >= 0.995 -> String.format("%.1fs", sec)
            sec >= 0.295 -> String.format("%.2fs", sec)
            else -> {
                val denom = (1.0 / sec).roundToInt().coerceAtLeast(1)
                "1/${denom}s"
            }
        }
    }

    fun formatDurationTimer(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val tenths = ((ms % 1000L) / 100L).coerceAtLeast(0L)
        val mins = totalSec / 60L
        val secs = totalSec % 60L
        return String.format("%02d:%02d.%d", mins, secs, tenths)
    }

    fun formatDurationShort(seconds: Int): String {
        if (seconds <= 0) return "BULB ∞"
        return when {
            seconds < 60 -> "${seconds}s"
            seconds % 60 == 0 -> "${seconds / 60}m"
            else -> "${seconds / 60}m ${seconds % 60}s"
        }
    }

    fun formatFocusDiopters(diopters: Float, minFocusDiopters: Float): String {
        if (diopters <= 0.02f) return "∞"
        val meters = 1.0f / diopters
        return when {
            meters >= 10f -> "∞"
            meters >= 1.0f -> String.format("%.1fm", meters)
            else -> String.format("%dcm", (meters * 100f).roundToInt())
        }
    }

    fun formatHardwareLevel(level: Int): String = when (level) {
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL 3 (Pro RAW+YUV)"
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL (Manual Control)"
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED (Partial Manual)"
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
        CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY (Auto HAL)"
        else -> "UNKNOWN ($level)"
    }

    fun formatFileSize(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1.0) String.format("%.1f MB", mb)
        else String.format("%d KB", (bytes / 1024L).coerceAtLeast(1L))
    }

    fun computeNoiseReductionDb(frameCount: Int): Float {
        if (frameCount <= 1) return 0f
        // Random noise drops by sqrt(N): 20 * log10(sqrt(N)) = 10 * log10(N)
        return (10.0 * kotlin.math.log10(frameCount.toDouble())).toFloat()
    }

    fun formatAngle(deg: Float): String {
        val clean = if (abs(deg) < 0.25f) 0f else deg
        return String.format("%+.1f°", clean)
    }
}
