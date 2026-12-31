package com.hypershutter.camera.engine

import kotlin.math.pow

/**
 * High-performance photometric color math operating in linear light space with
 * precomputed sRGB<->Linear lookup tables and ACES filmic highlight protection.
 */
object ColorMath {

    private const val LINEAR_LUT_SIZE = 16384

    /**
     * Exact IEC 61966-2-1 sRGB [0..255] -> Linear float [0.0..1.0] LUT.
     */
    val SRGB_TO_LINEAR: FloatArray = FloatArray(256) { i ->
        val s = i / 255.0
        val linear = if (s <= 0.04045) {
            s / 12.92
        } else {
            ((s + 0.055) / 1.055).pow(2.4)
        }
        linear.toFloat()
    }

    /**
     * Exact Linear float [0.0..1.0] -> sRGB byte [0..255] LUT (16384 steps for bit-exact shadows & zero banding).
     */
    private val LINEAR_TO_SRGB: IntArray = IntArray(LINEAR_LUT_SIZE + 1) { i ->
        val lin = i.toDouble() / LINEAR_LUT_SIZE.toDouble()
        val srgb = if (lin <= 0.0031308) {
            lin * 12.92
        } else {
            1.055 * lin.pow(1.0 / 2.4) - 0.055
        }
        (srgb * 255.0 + 0.5).toInt().coerceIn(0, 255)
    }

    /**
     * Instant LUT lookup for linear [0..1] -> sRGB [0..255].
     */
    fun linearToSrgbByte(linear: Float): Int {
        if (linear <= 0f) return 0
        if (linear >= 1f) return 255
        return LINEAR_TO_SRGB[(linear * LINEAR_LUT_SIZE + 0.5f).toInt()]
    }

    /**
     * Narkowicz ACES Filmic tone mapping approximation: compresses bright HDR light
     * sources (headlights, moon, city skyline) smoothly instead of harsh digital clipping.
     */
    fun acesFilmic(x: Float): Float {
        if (x <= 0f) return 0f
        val a = 2.51f
        val b = 0.03f
        val c = 2.43f
        val d = 0.59f
        val e = 0.14f
        return ((x * (a * x + b)) / (x * (c * x + d) + e)).coerceIn(0f, 1f)
    }

    /**
     * Blend between pure linear clip (rollOff = 0) and ACES filmic shoulder (rollOff = 1.0..1.5).
     */
    fun applyHighlightRollOff(value: Float, rollOff: Float): Float {
        if (value <= 0f) return 0f
        if (rollOff <= 0.01f) return value.coerceIn(0f, 1f)
        val filmic = if (rollOff <= 1.0f) {
            acesFilmic(value)
        } else {
            // Extra-soft shoulder for high-gain astrophotography (+3 EV..+4 EV)
            val knee = acesFilmic(value * 0.85f)
            val reinhard = value / (1.0f + value * 0.85f)
            val t = (rollOff - 1.0f).coerceIn(0f, 0.5f) * 2f
            knee * (1f - t) + reinhard * t
        }
        val blend = rollOff.coerceIn(0f, 1f)
        val clipped = value.coerceIn(0f, 1f)
        return clipped * (1f - blend) + filmic * blend
    }

    /**
     * Processes a single linear RGB triplet through black-point stretch, EV exposure gain,
     * color temperature shift, ACES highlight roll-off, vibrance/saturation, and packs to ARGB_8888.
     */
    fun developPixelToArgb(
        rLin: Float,
        gLin: Float,
        bLin: Float,
        exposureMultiplier: Float,
        blackPoint: Float,
        highlightRollOff: Float,
        saturation: Float,
        tempWarmth: Float
    ): Int {
        // 1. Exposure gain in linear light
        var r = rLin * exposureMultiplier
        var g = gLin * exposureMultiplier
        var b = bLin * exposureMultiplier

        // 2. Subtle white-balance post shift
        if (tempWarmth != 0f) {
            r *= (1f + tempWarmth * 0.45f)
            b *= (1f - tempWarmth * 0.45f)
        }

        // 3. Black-point stretch (eliminates milky night sky haze / dark current floor)
        if (blackPoint > 0.0005f) {
            val invScale = 1f / (1f - blackPoint).coerceAtLeast(0.2f)
            r = ((r - blackPoint) * invScale).coerceAtLeast(0f)
            g = ((g - blackPoint) * invScale).coerceAtLeast(0f)
            b = ((b - blackPoint) * invScale).coerceAtLeast(0f)
        }

        // 4. Filmic highlight roll-off
        r = applyHighlightRollOff(r, highlightRollOff)
        g = applyHighlightRollOff(g, highlightRollOff)
        b = applyHighlightRollOff(b, highlightRollOff)

        // 5. Saturation in linear Rec.709 luminance space
        if (saturation != 1.0f) {
            val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
            r = (luma + (r - luma) * saturation).coerceIn(0f, 1f)
            g = (luma + (g - luma) * saturation).coerceIn(0f, 1f)
            b = (luma + (b - luma) * saturation).coerceIn(0f, 1f)
        }

        val sr = linearToSrgbByte(r)
        val sg = linearToSrgbByte(g)
        val sb = linearToSrgbByte(b)
        return (0xFF shl 24) or (sr shl 16) or (sg shl 8) or sb
    }

    /**
     * Exact Rec.709 linear luminance helper.
     */
    fun linearLuma(r: Float, g: Float, b: Float): Float =
        0.2126f * r + 0.7152f * g + 0.0722f * b
}
