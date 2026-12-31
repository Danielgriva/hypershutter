package com.hypershutter.camera

import com.hypershutter.camera.camera.WhiteBalanceMath
import com.hypershutter.camera.engine.ColorMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorMathTest {

    @Test
    fun srgbLinearRoundTripExactAcrossAllBytes() {
        for (b in 0..255) {
            val lin = ColorMath.SRGB_TO_LINEAR[b]
            assertTrue("Linear value out of bounds for $b", lin in 0f..1f)
            val recovered = ColorMath.linearToSrgbByte(lin)
            assertEquals("Roundtrip mismatch for byte $b", b, recovered)
        }
    }

    @Test
    fun acesFilmicCompressesHdrSmoothly() {
        val low = ColorMath.acesFilmic(0.2f)
        val mid = ColorMath.acesFilmic(1.0f)
        val hdr = ColorMath.acesFilmic(4.0f)
        val extreme = ColorMath.acesFilmic(12.0f)

        assertTrue("Monotonicity failed: low=$low mid=$mid", mid > low)
        assertTrue("Monotonicity failed: mid=$mid hdr=$hdr", hdr > mid)
        assertTrue("Monotonicity failed: hdr=$hdr extreme=$extreme", extreme >= hdr)
        assertTrue("HDR should compress below hard 1.0 clipping", mid < 0.92f)
        assertTrue("Extreme HDR should stay bounded <= 1.0", extreme <= 1.0f)
    }

    @Test
    fun developPixelAppliesEvBoostAndBlackPoint() {
        val base = ColorMath.developPixelToArgb(
            rLin = 0.05f, gLin = 0.05f, bLin = 0.05f,
            exposureMultiplier = 1.0f,
            blackPoint = 0f,
            highlightRollOff = 0f,
            saturation = 1.0f,
            tempWarmth = 0f
        )
        val boosted = ColorMath.developPixelToArgb(
            rLin = 0.05f, gLin = 0.05f, bLin = 0.05f,
            exposureMultiplier = 4.0f, // +2 EV
            blackPoint = 0f,
            highlightRollOff = 0f,
            saturation = 1.0f,
            tempWarmth = 0f
        )
        val baseR = (base shr 16) and 0xFF
        val boostedR = (boosted shr 16) and 0xFF
        assertTrue("Expected +2 EV to brighten pixel ($baseR -> $boostedR)", boostedR > baseR + 40)

        val stretched = ColorMath.developPixelToArgb(
            rLin = 0.02f, gLin = 0.02f, bLin = 0.02f,
            exposureMultiplier = 1.0f,
            blackPoint = 0.05f,
            highlightRollOff = 0f,
            saturation = 1.0f,
            tempWarmth = 0f
        )
        assertEquals("Pixel below black point should crush cleanly to black", 0, (stretched shr 16) and 0xFF)
    }

    @Test
    fun kelvinWhiteBalanceGainsBehavePhysically() {
        val (r55, g55, b55) = WhiteBalanceMath.kelvinToGainsTriple(5500)
        assertEquals(1.0f, r55, 0.05f)
        assertEquals(1.0f, g55, 0.01f)
        assertEquals(1.0f, b55, 0.05f)

        // Shade / 7500K is cool ambient -> boosts Red relative to Blue
        val (r75, _, b75) = WhiteBalanceMath.kelvinToGainsTriple(7500)
        assertTrue("7500K should warm image (rGain > bGain): r=$r75 b=$b75", r75 > b75)

        // Tungsten / 3200K is warm ambient -> boosts Blue relative to Red
        val (r32, _, b32) = WhiteBalanceMath.kelvinToGainsTriple(3200)
        assertTrue("3200K should cool image (bGain > rGain): r=$r32 b=$b32", b32 > r32)
    }
}
