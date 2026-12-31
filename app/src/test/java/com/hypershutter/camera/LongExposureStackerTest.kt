package com.hypershutter.camera

import com.hypershutter.camera.engine.ColorMath
import com.hypershutter.camera.engine.LongExposureStacker
import com.hypershutter.camera.engine.YuvPlaneSnapshot
import com.hypershutter.camera.model.DevelopParams
import com.hypershutter.camera.model.ExposureMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random

class LongExposureStackerTest {

    @Test
    fun silkyModeReducesRandomNoiseBySqrtN() {
        val w = 32
        val h = 32
        val n = w * h
        val stacker = LongExposureStacker(workerCount = 2)
        stacker.startSession(w, h, ExposureMode.SILKY)

        val rng = Random(42)
        val trueSignal = 0.25f
        val noiseAmp = 0.08f
        val frameCount = 64

        val firstFrameErrors = FloatArray(n)
        for (f in 0 until frameCount) {
            val r = FloatArray(n) { (trueSignal + (rng.nextFloat() * 2f - 1f) * noiseAmp).coerceIn(0f, 1f) }
            val g = r.copyOf()
            val b = r.copyOf()
            if (f == 0) {
                for (i in 0 until n) firstFrameErrors[i] = r[i] - trueSignal
            }
            stacker.accumulateLinearRgbFrame(r, g, b, subtractDarkFrame = false)
        }

        val pixels = stacker.renderFullPixelsForTest(
            DevelopParams(exposureEv = 0f, blackPoint = 0f, highlightRollOff = 0f, saturation = 1f, removeHotPixels = false)
        )
        val stackedRms = sqrt(pixels.map { argb ->
            val lin = ColorMath.SRGB_TO_LINEAR[(argb shr 16) and 0xFF]
            val err = lin - trueSignal
            err * err
        }.average())

        val singleRms = sqrt(firstFrameErrors.map { it * it }.average())
        assertTrue(
            "Expected dramatic noise reduction from 64 frames: singleRms=$singleRms stackedRms=$stackedRms",
            stackedRms < singleRms * 0.25
        )
        stacker.shutdown()
    }

    @Test
    fun darkFrameSubtractionRemovesThermalHotPixelAndGlow() {
        val w = 8
        val h = 8
        val n = w * h
        val stacker = LongExposureStacker(workerCount = 1)

        // Calibrate a dark frame with amp glow (0.08) + screaming hot pixel at (4,4) = 0.90
        val darkR = FloatArray(n) { 0.08f }.apply { this[4 * w + 4] = 0.90f }
        val darkG = FloatArray(n) { 0.05f }
        val darkB = FloatArray(n) { 0.05f }
        stacker.setDarkFrameDirect(w, h, darkR, darkG, darkB)

        stacker.startSession(w, h, ExposureMode.ASTRO)
        val sceneR = FloatArray(n) { 0.18f }.apply { this[4 * w + 4] = 1.0f } // true scene 0.10 + dark 0.08 (and hot pixel!)
        val sceneG = FloatArray(n) { 0.15f }
        val sceneB = FloatArray(n) { 0.15f }
        stacker.accumulateLinearRgbFrame(sceneR, sceneG, sceneB, subtractDarkFrame = true)

        val pixels = stacker.renderFullPixelsForTest(
            DevelopParams(exposureEv = 0f, blackPoint = 0f, highlightRollOff = 0f, saturation = 1f, removeHotPixels = false)
        )
        val hotPixelR = (pixels[4 * w + 4] shr 16) and 0xFF
        val normalPixelR = (pixels[1 * w + 1] shr 16) and 0xFF
        assertTrue(
            "Dark frame subtraction should normalize hot pixel to match background: hot=$hotPixelR normal=$normalPixelR",
            abs(hotPixelR - normalPixelR) <= 2
        )
        stacker.shutdown()
    }

    @Test
    fun adaptiveHotPixelFilterSuppressesImpulseButPreservesMultiPixelStar() {
        val w = 16
        val h = 16
        val n = w * h
        val stacker = LongExposureStacker(workerCount = 1)
        stacker.startSession(w, h, ExposureMode.ASTRO)

        val r = FloatArray(n) { 0.01f }
        val g = FloatArray(n) { 0.01f }
        val b = FloatArray(n) { 0.01f }

        // 1px isolated thermal hot pixel at (3, 3)
        r[3 * w + 3] = 0.95f

        // Real multi-pixel star PSF centered at (10, 10) with bright neighbors
        val starCoords = listOf(10 to 10, 9 to 10, 11 to 10, 10 to 9, 10 to 11)
        starCoords.forEach { (x, y) ->
            val intensity = if (x == 10 && y == 10) 0.90f else 0.55f
            r[y * w + x] = intensity
            g[y * w + x] = intensity
            b[y * w + x] = intensity
        }

        stacker.accumulateLinearRgbFrame(r, g, b, subtractDarkFrame = false)

        val pixels = stacker.renderFullPixelsForTest(
            DevelopParams(exposureEv = 0f, blackPoint = 0f, highlightRollOff = 0f, saturation = 1f, removeHotPixels = true)
        )
        val hotOutR = (pixels[3 * w + 3] shr 16) and 0xFF
        val starCenterR = (pixels[10 * w + 10] shr 16) and 0xFF

        assertTrue("Isolated 1px hot pixel should be suppressed (was $hotOutR)", hotOutR < 40)
        assertTrue("Real multi-pixel star should be preserved (was $starCenterR)", starCenterR > 220)
        stacker.shutdown()
    }

    @Test
    fun trailsModeCapturesMovingLightTrailOverCleanDarkBackground() {
        val w = 12
        val h = 4
        val n = w * h
        val stacker = LongExposureStacker(workerCount = 1)
        stacker.startSession(w, h, ExposureMode.TRAILS, noiseGate = 0.05f)

        // Simulate a bright car headlight moving horizontally across row 2 over 8 frames
        for (step in 0 until 8) {
            val r = FloatArray(n) { 0.02f }
            val g = FloatArray(n) { 0.02f }
            val b = FloatArray(n) { 0.02f }
            val x = 2 + step
            r[2 * w + x] = 0.92f
            g[2 * w + x] = 0.15f
            b[2 * w + x] = 0.05f
            stacker.accumulateLinearRgbFrame(r, g, b, subtractDarkFrame = false)
        }

        val pixels = stacker.renderFullPixelsForTest(
            DevelopParams(exposureEv = 0f, blackPoint = 0f, highlightRollOff = 0f, saturation = 1f, removeHotPixels = false)
        )

        // Every pixel along the car trail (x=2..9, y=2) should glow bright red!
        for (x in 2..9) {
            val trailR = (pixels[2 * w + x] shr 16) and 0xFF
            assertTrue("Expected continuous glowing trail at x=$x, got R=$trailR", trailR > 200)
        }
        // Background sky pixel at (0, 0) should stay clean dark!
        val bgR = (pixels[0] shr 16) and 0xFF
        assertTrue("Background should remain clean and dark, got R=$bgR", bgR < 50)
        stacker.shutdown()
    }

    @Test
    fun yuvSnapshotAccumulatesNeutralGrayAccurately() {
        val w = 8
        val h = 8
        val stacker = LongExposureStacker(workerCount = 1)
        stacker.startSession(w, h, ExposureMode.SILKY)

        // Full-range Y=128, U=128, V=128 -> pure neutral mid-gray (128, 128, 128)
        val yBytes = ByteArray(w * h) { 128.toByte() }
        val uBytes = ByteArray((w / 2) * (h / 2)) { 128.toByte() }
        val vBytes = ByteArray((w / 2) * (h / 2)) { 128.toByte() }

        val snap = YuvPlaneSnapshot(
            width = w, height = h,
            yBytes = yBytes, uBytes = uBytes, vBytes = vBytes,
            yRowStride = w, yPixelStride = 1,
            uvRowStride = w / 2, uvPixelStride = 1
        )
        assertEquals(1, stacker.accumulateYuvFrame(snap, subtractDarkFrame = false))

        val pixels = stacker.renderFullPixelsForTest(
            DevelopParams(exposureEv = 0f, blackPoint = 0f, highlightRollOff = 0f, saturation = 1f, removeHotPixels = false)
        )
        val r = (pixels[0] shr 16) and 0xFF
        val g = (pixels[0] shr 8) and 0xFF
        val b = pixels[0] and 0xFF
        assertEquals(128, r)
        assertEquals(128, g)
        assertEquals(128, b)
        stacker.shutdown()
    }
}
