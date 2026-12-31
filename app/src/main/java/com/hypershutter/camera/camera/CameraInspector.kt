package com.hypershutter.camera.camera

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.os.Build
import android.util.Size
import com.hypershutter.camera.model.CameraFormatters
import com.hypershutter.camera.model.CameraLensInfo
import com.hypershutter.camera.model.ResolutionTier
import kotlin.math.abs

/**
 * Probes every logical and physical Camera2 lens on the device to uncover its exact
 * hardware shutter ceiling, ISO ceiling, analog ISO limit, RAW capability, and sensor specs.
 */
object CameraInspector {

    fun inspectAllLenses(context: Context): List<CameraLensInfo> {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val discovered = mutableListOf<CameraLensInfo>()
        val seenSignatures = mutableSetOf<String>()

        val logicalIds = try {
            manager.cameraIdList.toList()
        } catch (_: Exception) {
            emptyList()
        }

        val candidateIds = linkedSetOf<String>()
        candidateIds.addAll(logicalIds)

        // Also inspect physical camera IDs on API 28+ if individually openable
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            for (id in logicalIds) {
                try {
                    val chars = manager.getCameraCharacteristics(id)
                    chars.physicalCameraIds.forEach { physId ->
                        if (physId !in candidateIds) {
                            // Only include physical IDs that are directly present in cameraIdList
                            // or queryable via getCameraCharacteristics without crash
                            try {
                                val pChars = manager.getCameraCharacteristics(physId)
                                val map = pChars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                                if (map != null && (map.getOutputSizes(ImageFormat.YUV_420_888)?.isNotEmpty() == true)) {
                                    // Many HALs expose ultra-wide / telephoto as top-level camera IDs already;
                                    // avoid adding unopenable virtual-only physical IDs that throw IllegalArgumentException on openCamera.
                                    if (physId in logicalIds) {
                                        candidateIds.add(physId)
                                    }
                                }
                            } catch (_: Exception) {
                                // Ignore non-directly-openable physical sub-cameras
                            }
                        }
                    }
                } catch (_: Exception) {
                }
            }
        }

        val backLenses = mutableListOf<CameraLensInfo>()
        val frontLenses = mutableListOf<CameraLensInfo>()

        for (id in candidateIds) {
            val info = inspectSingleCamera(manager, id) ?: continue
            // Deduplicate identical logical clones (same facing + focal length + array size)
            val sig = "${info.lensFacing}_${String.format("%.1f", info.focalLengthMm)}_${info.pixelArrayWidth}x${info.pixelArrayHeight}"
            if (sig in seenSignatures && discovered.size >= 4) continue
            seenSignatures.add(sig)
            if (info.lensFacing == CameraCharacteristics.LENS_FACING_BACK) {
                backLenses.add(info)
            } else {
                frontLenses.add(info)
            }
        }

        // Label back lenses cleanly relative to primary wide lens (usually first back lens or median focal length)
        val labeledBack = labelBackLenses(backLenses)
        val labeledFront = frontLenses.mapIndexed { idx, info ->
            info.copy(displayLabel = if (idx == 0) "Front" else "Front ${idx + 1}")
        }

        discovered.addAll(labeledBack)
        discovered.addAll(labeledFront)
        return discovered
    }

    private fun labelBackLenses(backLenses: List<CameraLensInfo>): List<CameraLensInfo> {
        if (backLenses.isEmpty()) return emptyList()
        // The main camera is typically cameraId "0" or the back camera with highest megapixels / manual support
        val mainLens = backLenses.firstOrNull { it.cameraId == "0" }
            ?: backLenses.maxByOrNull { it.pixelArrayWidth.toLong() * it.pixelArrayHeight.toLong() }
            ?: backLenses.first()

        val mainFocal = mainLens.focalLengthMm.coerceAtLeast(1f)
        val mainSensorW = mainLens.sensorWidthMm.coerceAtLeast(1f)
        // Compute 35mm-equivalent focal length ratio so zoom badges (0.6x, 1x, 3x) are accurate
        val mainFovMetric = mainFocal / mainSensorW

        return backLenses.map { lens ->
            val fovMetric = lens.focalLengthMm.coerceAtLeast(0.5f) / lens.sensorWidthMm.coerceAtLeast(0.5f)
            val ratio = fovMetric / mainFovMetric
            val label = when {
                lens.cameraId == mainLens.cameraId -> "1×"
                ratio < 0.80f -> String.format("%.1f×", ratio.coerceAtLeast(0.4f))
                ratio > 1.35f -> {
                    val rounded = if (ratio >= 2.0f) "${ratio.toInt()}×" else String.format("%.1f×", ratio)
                    rounded
                }
                else -> "Cam ${lens.cameraId}"
            }
            lens.copy(displayLabel = label)
        }.sortedWith(
            compareBy<CameraLensInfo> { it.cameraId != mainLens.cameraId }
                .thenBy { it.focalLengthMm / it.sensorWidthMm.coerceAtLeast(0.5f) }
        )
    }

    private fun inspectSingleCamera(manager: CameraManager, cameraId: String): CameraLensInfo? {
        return try {
            val chars = manager.getCameraCharacteristics(cameraId)
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return null
            val yuvSizes = map.getOutputSizes(ImageFormat.YUV_420_888)
                ?.sortedByDescending { it.width.toLong() * it.height.toLong() }
                ?: emptyList()
            if (yuvSizes.isEmpty()) return null

            val rawSizes = map.getOutputSizes(ImageFormat.RAW_SENSOR)
                ?.sortedByDescending { it.width.toLong() * it.height.toLong() }
                ?: emptyList()

            val capabilities = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.toSet() ?: emptySet()
            val supportsManualSensor = capabilities.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
            val supportsManualPost = capabilities.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING)
            val supportsRaw = capabilities.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW) && rawSizes.isNotEmpty()

            val hwLevel = chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)
                ?: CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY

            val expRange = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
            val minExpNs = expRange?.lower ?: 100_000L // 1/10000s fallback
            val maxExpNs = expRange?.upper ?: 250_000_000L // 0.25s fallback

            val isoRange = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
            val minIso = isoRange?.lower ?: 100
            val maxIso = isoRange?.upper ?: 3200
            val maxAnalogIso = chars.get(CameraCharacteristics.SENSOR_MAX_ANALOG_SENSITIVITY)
                ?: (maxIso / 2).coerceAtLeast(minIso)

            val minFocusDiopters = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
            val hyperfocalDiopters = chars.get(CameraCharacteristics.LENS_INFO_HYPERFOCAL_DISTANCE) ?: 0f
            val afModes = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)?.toSet() ?: emptySet()
            val supportsManualFocus = minFocusDiopters > 0f && afModes.contains(CameraMetadata.CONTROL_AF_MODE_OFF)

            val focalLength = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: 4.5f
            val aperture = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.firstOrNull() ?: 1.8f
            val physSize = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
            val pixelArray = chars.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
            val sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            val lensFacing = chars.get(CameraCharacteristics.LENS_FACING) ?: CameraCharacteristics.LENS_FACING_BACK

            val oisModes = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)?.toList() ?: emptyList()
            val nrModes = chars.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES)?.toList() ?: emptyList()

            val aeCompRange = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
            val aeCompStep = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat() ?: 0.333f

            CameraLensInfo(
                cameraId = cameraId,
                displayLabel = "Cam $cameraId",
                lensFacing = lensFacing,
                hardwareLevel = hwLevel,
                hardwareLevelLabel = CameraFormatters.formatHardwareLevel(hwLevel),
                supportsManualSensor = supportsManualSensor,
                supportsManualPostProcessing = supportsManualPost,
                supportsRawDng = supportsRaw,
                minExposureNs = minExpNs,
                maxExposureNs = maxExpNs,
                minIso = minIso,
                maxIso = maxIso,
                maxAnalogIso = maxAnalogIso,
                minFocusDistanceDiopters = minFocusDiopters,
                hyperfocalDistanceDiopters = hyperfocalDiopters,
                supportsManualFocus = supportsManualFocus,
                focalLengthMm = focalLength,
                apertureF = aperture,
                sensorWidthMm = physSize?.width ?: 6.4f,
                sensorHeightMm = physSize?.height ?: 4.8f,
                pixelArrayWidth = pixelArray?.width ?: yuvSizes.first().width,
                pixelArrayHeight = pixelArray?.height ?: yuvSizes.first().height,
                sensorOrientation = sensorOrientation,
                supportedOisModes = oisModes,
                supportedNoiseReductionModes = nrModes,
                yuvSizes = yuvSizes,
                rawSizes = rawSizes,
                aeCompensationMin = aeCompRange?.lower ?: -6,
                aeCompensationMax = aeCompRange?.upper ?: 6,
                aeCompensationStep = aeCompStep
            )
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Picks the best YUV capture size respecting both the user's [ResolutionTier] and
     * available JVM heap so 32-bit float accumulation never hits OutOfMemoryError.
     */
    fun chooseCaptureSize(lens: CameraLensInfo, tier: ResolutionTier, maxHeapBytes: Long): Size {
        // Reserve ~55% of max heap as safe budget for 3x FloatArray (12 bytes/pixel) + output bitmap (4 bytes/pixel)
        // 16 bytes/pixel + overhead => safePixels = (maxHeapBytes * 0.42) / 16
        val heapSafeMaxPixels = ((maxHeapBytes * 0.42) / 16.0).toLong().coerceAtLeast(3_000_000L)
        val pixelLimit = minOf(tier.maxPixels, heapSafeMaxPixels)

        // Prefer 4:3 sensor native aspect ratio for maximum sensor photon area
        val targetAspect = lens.pixelArrayWidth.toFloat() / lens.pixelArrayHeight.coerceAtLeast(1).toFloat()

        val eligible = lens.yuvSizes.filter { size ->
            size.width.toLong() * size.height.toLong() <= pixelLimit
        }

        if (eligible.isEmpty()) {
            return lens.yuvSizes.minByOrNull { it.width.toLong() * it.height.toLong() }
                ?: Size(1920, 1080)
        }

        // Prefer sizes close to native sensor aspect ratio with highest pixel count under limit
        val aspectMatched = eligible.filter { size ->
            val aspect = size.width.toFloat() / size.height.coerceAtLeast(1).toFloat()
            abs(aspect - targetAspect) < 0.12f
        }

        return (if (aspectMatched.isNotEmpty()) aspectMatched else eligible)
            .maxByOrNull { it.width.toLong() * it.height.toLong() }
            ?: eligible.first()
    }

    /**
     * Picks an optimal preview size matching the capture aspect ratio for crisp, tear-free framing.
     */
    fun choosePreviewSize(lens: CameraLensInfo, captureSize: Size, maxWidth: Int = 1920): Size {
        val targetAspect = captureSize.width.toFloat() / captureSize.height.coerceAtLeast(1).toFloat()
        val candidates = lens.yuvSizes.filter { it.width <= maxWidth && it.height <= maxWidth }
        if (candidates.isEmpty()) return lens.yuvSizes.last()

        val aspectMatched = candidates.filter {
            abs((it.width.toFloat() / it.height.coerceAtLeast(1)) - targetAspect) < 0.08f
        }

        return (if (aspectMatched.isNotEmpty()) aspectMatched else candidates)
            .maxByOrNull { it.width.toLong() * it.height.toLong() }
            ?: candidates.first()
    }
}
