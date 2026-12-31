package com.hypershutter.camera.camera

import android.hardware.camera2.params.ColorSpaceTransform
import android.hardware.camera2.params.RggbChannelVector
import kotlin.math.ln
import kotlin.math.pow

/**
 * Converts Kelvin color temperature (2000K..10000K) into Camera2 RGGB channel gains
 * for deterministic, drift-free manual white balance during multi-minute exposures.
 */
object WhiteBalanceMath {

    fun kelvinToRggbGains(kelvin: Int): RggbChannelVector {
        val (r, g, b) = kelvinToGainsTriple(kelvin)
        return RggbChannelVector(r, g, g, b)
    }

    fun kelvinToGainsTriple(kelvin: Int): Triple<Float, Float, Float> {
        val clampedK = kelvin.coerceIn(2000, 10000)
        val temp = clampedK / 100.0

        val redRaw = if (temp <= 66.0) {
            255.0
        } else {
            (329.698727446 * (temp - 60.0).pow(-0.1332047592)).coerceIn(0.0, 255.0)
        }

        val greenRaw = if (temp <= 66.0) {
            (99.4708025861 * ln(temp) - 161.1195681661).coerceIn(0.0, 255.0)
        } else {
            (288.1221695283 * (temp - 60.0).pow(-0.0755148492)).coerceIn(0.0, 255.0)
        }

        val blueRaw = when {
            temp >= 66.0 -> 255.0
            temp <= 19.0 -> 0.0
            else -> (138.5177312231 * ln(temp - 10.0) - 305.0447927307).coerceIn(0.0, 255.0)
        }

        // Normalize against green relative to 5500K neutral daylight reference.
        val gNorm = (greenRaw / 255.0).coerceAtLeast(0.1)
        val rSource = (redRaw / 255.0).coerceAtLeast(0.1)
        val bSource = (blueRaw / 255.0).coerceAtLeast(0.1)

        val refTemp = 55.0
        val refG = (99.4708025861 * ln(refTemp) - 161.1195681661) / 255.0
        val refB = (138.5177312231 * ln(refTemp - 10.0) - 305.0447927307) / 255.0
        val refR = 1.0

        val compR = ((gNorm / rSource) / (refG / refR)).toFloat().coerceIn(0.65f, 3.0f)
        val compB = ((gNorm / bSource) / (refG / refB)).toFloat().coerceIn(0.65f, 3.0f)
        return Triple(compR, 1.0f, compB)
    }

    val identityTransform: ColorSpaceTransform = ColorSpaceTransform(
        intArrayOf(
            1, 1, 0, 1, 0, 1,
            0, 1, 1, 1, 0, 1,
            0, 1, 0, 1, 1, 1
        )
    )
}
