package com.hypershutter.camera

import com.hypershutter.camera.engine.YuvConverter
import com.hypershutter.camera.model.CameraFormatters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraFormattingTest {

    @Test
    fun shutterFormattingHandlesFractionsSecondsAndMinutes() {
        assertEquals("1/4000s", CameraFormatters.formatShutterNs(250_000L))
        assertEquals("0.50s", CameraFormatters.formatShutterNs(500_000_000L))
        assertEquals("4.0s", CameraFormatters.formatShutterNs(4_000_000_000L))
        assertEquals("32s", CameraFormatters.formatShutterNs(32_000_000_000L))
        assertEquals("1m", CameraFormatters.formatShutterSeconds(60.0))
        assertEquals("2m 30s", CameraFormatters.formatShutterSeconds(150.0))
    }

    @Test
    fun durationAndTimerFormattingMatchExpected() {
        assertEquals("BULB ∞", CameraFormatters.formatDurationShort(0))
        assertEquals("1m", CameraFormatters.formatDurationShort(60))
        assertEquals("5m", CameraFormatters.formatDurationShort(300))
        assertEquals("01:05.4", CameraFormatters.formatDurationTimer(65_400L))
    }

    @Test
    fun noiseReductionDbMatchesTenLogN() {
        assertEquals(0f, CameraFormatters.computeNoiseReductionDb(1), 0.001f)
        assertEquals(10.0f, CameraFormatters.computeNoiseReductionDb(10), 0.05f)
        assertEquals(20.0f, CameraFormatters.computeNoiseReductionDb(100), 0.05f)
        assertTrue(CameraFormatters.computeNoiseReductionDb(60) > 17.5f)
    }

    @Test
    fun camera2OutputOrientationMathMatchesAndroidSpec() {
        // Back camera (sensorOrientation = 90)
        assertEquals(90, YuvConverter.computeOutputRotation(90, 0, isFrontCamera = false))
        assertEquals(0, YuvConverter.computeOutputRotation(90, 270, isFrontCamera = false))
        assertEquals(180, YuvConverter.computeOutputRotation(90, 90, isFrontCamera = false))
        assertEquals(270, YuvConverter.computeOutputRotation(90, 180, isFrontCamera = false))

        // Front camera (sensorOrientation = 270)
        assertEquals(270, YuvConverter.computeOutputRotation(270, 0, isFrontCamera = true))
        assertEquals(0, YuvConverter.computeOutputRotation(270, 270, isFrontCamera = true))
        assertEquals(180, YuvConverter.computeOutputRotation(270, 90, isFrontCamera = true))
    }
}
