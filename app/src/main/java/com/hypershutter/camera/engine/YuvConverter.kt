package com.hypershutter.camera.engine

import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.Image

/**
 * Snapshot of YUV_420_888 plane bytes extracted cleanly from an Android Camera2 [Image]
 * so the hardware Image buffer can be closed immediately while multi-threaded math runs.
 */
class YuvPlaneSnapshot(
    val width: Int,
    val height: Int,
    val yBytes: ByteArray,
    val uBytes: ByteArray,
    val vBytes: ByteArray,
    val yRowStride: Int,
    val yPixelStride: Int,
    val uvRowStride: Int,
    val uvPixelStride: Int
)

/**
 * Zero-allocation YUV_420_888 plane copier & fixed-point BT.601 full-range YUV->sRGB helper.
 */
object YuvConverter {

    fun snapshotFromImage(
        image: Image,
        reuseY: ByteArray? = null,
        reuseU: ByteArray? = null,
        reuseV: ByteArray? = null
    ): YuvPlaneSnapshot {
        val width = image.width
        val height = image.height
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yBuf = yPlane.buffer.duplicate().apply { rewind() }
        val uBuf = uPlane.buffer.duplicate().apply { rewind() }
        val vBuf = vPlane.buffer.duplicate().apply { rewind() }

        val ySize = yBuf.remaining()
        val uSize = uBuf.remaining()
        val vSize = vBuf.remaining()

        val yBytes = if (reuseY != null && reuseY.size >= ySize) reuseY else ByteArray(ySize)
        val uBytes = if (reuseU != null && reuseU.size >= uSize) reuseU else ByteArray(uSize)
        val vBytes = if (reuseV != null && reuseV.size >= vSize) reuseV else ByteArray(vSize)

        yBuf.get(yBytes, 0, ySize)
        uBuf.get(uBytes, 0, uSize)
        vBuf.get(vBytes, 0, vSize)

        return YuvPlaneSnapshot(
            width = width,
            height = height,
            yBytes = yBytes,
            uBytes = uBytes,
            vBytes = vBytes,
            yRowStride = yPlane.rowStride,
            yPixelStride = yPlane.pixelStride,
            uvRowStride = uPlane.rowStride,
            uvPixelStride = uPlane.pixelStride
        )
    }

    /**
     * Computes accurate image orientation (degrees clockwise) from Camera2 sensor orientation
     * and quantized device rotation (0/90/180/270).
     */
    fun computeOutputRotation(
        sensorOrientation: Int,
        deviceOrientationDegrees: Int,
        isFrontCamera: Boolean
    ): Int {
        return if (isFrontCamera) {
            (sensorOrientation - deviceOrientationDegrees + 360) % 360
        } else {
            (sensorOrientation + deviceOrientationDegrees) % 360
        }
    }

    /**
     * Rotates (and optionally mirrors for front camera) a Bitmap cleanly.
     */
    fun orientBitmap(source: Bitmap, rotationDegrees: Int, mirrorHorizontal: Boolean): Bitmap {
        if (rotationDegrees == 0 && !mirrorHorizontal) return source
        val matrix = Matrix()
        if (rotationDegrees != 0) {
            matrix.postRotate(rotationDegrees.toFloat())
        }
        if (mirrorHorizontal) {
            matrix.postScale(-1f, 1f)
        }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }
}
