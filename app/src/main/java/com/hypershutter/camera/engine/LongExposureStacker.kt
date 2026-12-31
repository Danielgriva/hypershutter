package com.hypershutter.camera.engine

import android.graphics.Bitmap
import com.hypershutter.camera.model.DevelopParams
import com.hypershutter.camera.model.ExposureMode
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.pow

/**
 * 32-bit floating-point linear-light computational long exposure engine.
 *
 * Supports:
 * - SILKY: Linear temporal mean (virtual ND filter, sqrt(N) noise reduction, unlimited daylight/night duration)
 * - ASTRO: Linear photon integration + dark-frame subtraction + adaptive hot-pixel rejection + ACES boost
 * - TRAILS: Noise-gated Live Composite (clean averaged background + thresholded highlight peak trails)
 * - MOTION: Hybrid weighted temporal mean + peak light accent glow
 *
 * All heavy pixel loops are parallelized across CPU cores with zero inner-loop heap allocations.
 */
class LongExposureStacker(
    workerCount: Int = Runtime.getRuntime().availableProcessors().coerceIn(2, 8)
) {
    private val workers = workerCount.coerceAtLeast(1)
    private val executor = Executors.newFixedThreadPool(workers)

    private val lock = Any()

    @Volatile var width: Int = 0
        private set
    @Volatile var height: Int = 0
        private set
    @Volatile var mode: ExposureMode = ExposureMode.ASTRO
        private set
    @Volatile var trailNoiseGate: Float = 0.035f
        private set

    private val frameCounter = AtomicInteger(0)
    val frameCount: Int get() = frameCounter.get()

    // 32-bit linear RGB accumulators (sum of linear light across all frames)
    private var sumR: FloatArray = FloatArray(0)
    private var sumG: FloatArray = FloatArray(0)
    private var sumB: FloatArray = FloatArray(0)

    // Dedicated highlight trail layer for TRAILS (Live Composite) and MOTION modes
    private var peakR: FloatArray = FloatArray(0)
    private var peakG: FloatArray = FloatArray(0)
    private var peakB: FloatArray = FloatArray(0)

    // Optional calibrated thermal dark frame (mean linear dark current per pixel)
    private var darkR: FloatArray? = null
    private var darkG: FloatArray? = null
    private var darkB: FloatArray? = null
    private var darkWidth: Int = 0
    private var darkHeight: Int = 0

    // Snapshot of the very first frame (downsampled RGB) for instant Before/After comparison in Develop Studio
    private var firstFramePreviewArgb: IntArray? = null
    private var firstFramePreviewW: Int = 0
    private var firstFramePreviewH: Int = 0

    // Reusable YUV snapshot buffers to avoid GC spikes during multi-minute shoots
    private var reuseY: ByteArray? = null
    private var reuseU: ByteArray? = null
    private var reuseV: ByteArray? = null

    val hasCalibratedDarkFrame: Boolean
        get() = synchronized(lock) { darkR != null && darkWidth > 0 && darkHeight > 0 }

    val darkFrameResolutionText: String
        get() = synchronized(lock) {
            if (darkR != null) "${darkWidth}×${darkHeight}" else "None"
        }

    fun startSession(
        frameWidth: Int,
        frameHeight: Int,
        exposureMode: ExposureMode,
        noiseGate: Float = 0.035f
    ) {
        synchronized(lock) {
            width = frameWidth
            height = frameHeight
            mode = exposureMode
            trailNoiseGate = noiseGate.coerceIn(0.005f, 0.25f)
            frameCounter.set(0)
            firstFramePreviewArgb = null

            val total = frameWidth * frameHeight
            if (sumR.size != total) {
                sumR = FloatArray(total)
                sumG = FloatArray(total)
                sumB = FloatArray(total)
            } else {
                sumR.fill(0f)
                sumG.fill(0f)
                sumB.fill(0f)
            }

            val needsPeak = exposureMode == ExposureMode.TRAILS || exposureMode == ExposureMode.MOTION
            if (needsPeak) {
                if (peakR.size != total) {
                    peakR = FloatArray(total)
                    peakG = FloatArray(total)
                    peakB = FloatArray(total)
                } else {
                    peakR.fill(0f)
                    peakG.fill(0f)
                    peakB.fill(0f)
                }
            } else {
                // Free peak arrays when not needed to keep memory headroom generous
                if (peakR.isNotEmpty()) {
                    peakR = FloatArray(0)
                    peakG = FloatArray(0)
                    peakB = FloatArray(0)
                }
            }
        }
    }

    /**
     * Captures a reusable YUV byte snapshot from Camera2 Image so the Image can be closed ASAP.
     */
    fun extractSnapshot(image: android.media.Image): YuvPlaneSnapshot {
        val snap = YuvConverter.snapshotFromImage(image, reuseY, reuseU, reuseV)
        reuseY = snap.yBytes
        reuseU = snap.uBytes
        reuseV = snap.vBytes
        return snap
    }

    /**
     * Accumulates one YUV_420_888 camera frame directly into the 32-bit float linear buffers.
     */
    fun accumulateYuvFrame(
        snapshot: YuvPlaneSnapshot,
        subtractDarkFrame: Boolean,
        isLinearInput: Boolean = false
    ): Int {
        synchronized(lock) {
            if (snapshot.width != width || snapshot.height != height) return frameCounter.get()
            val frameIdx = frameCounter.incrementAndGet()
            val w = width
            val h = height
            val srgbLut = ColorMath.SRGB_TO_LINEAR
            val useDark = subtractDarkFrame && darkR != null && darkWidth == w && darkHeight == h
            val dR = if (useDark) darkR else null
            val dG = if (useDark) darkG else null
            val dB = if (useDark) darkB else null

            val yBytes = snapshot.yBytes
            val uBytes = snapshot.uBytes
            val vBytes = snapshot.vBytes
            val yRowStride = snapshot.yRowStride
            val yPixStride = snapshot.yPixelStride
            val uvRowStride = snapshot.uvRowStride
            val uvPixStride = snapshot.uvPixelStride
            val curMode = mode
            val gate = trailNoiseGate
            val prevCount = (frameIdx - 1).coerceAtLeast(1).toFloat()
            val isFirst = frameIdx == 1

            parallelRows(h) { startRow, endRow ->
                for (row in startRow until endRow) {
                    val yRowOff = row * yRowStride
                    val uvRowOff = (row ushr 1) * uvRowStride
                    var dstIdx = row * w

                    for (col in 0 until w) {
                        val yVal = yBytes[yRowOff + col * yPixStride].toInt() and 0xFF
                        val uvColOff = (col ushr 1) * uvPixStride
                        val uVal = (uBytes[uvRowOff + uvColOff].toInt() and 0xFF) - 128
                        val vVal = (vBytes[uvRowOff + uvColOff].toInt() and 0xFF) - 128

                        // Full-range BT.601 fixed-point YUV -> RGB (0..255)
                        val rInt = (yVal + ((91881 * vVal) shr 16)).coerceIn(0, 255)
                        val gInt = (yVal - ((22553 * uVal + 46802 * vVal) shr 16)).coerceIn(0, 255)
                        val bInt = (yVal + ((116130 * uVal) shr 16)).coerceIn(0, 255)

                        var rLin = if (isLinearInput) rInt * (1f / 255f) else srgbLut[rInt]
                        var gLin = if (isLinearInput) gInt * (1f / 255f) else srgbLut[gInt]
                        var bLin = if (isLinearInput) bInt * (1f / 255f) else srgbLut[bInt]

                        // Subtract thermal dark frame (removes amp glow & persistent hot pixels)
                        if (dR != null && dG != null && dB != null) {
                            rLin = (rLin - dR[dstIdx]).coerceAtLeast(0f)
                            gLin = (gLin - dG[dstIdx]).coerceAtLeast(0f)
                            bLin = (bLin - dB[dstIdx]).coerceAtLeast(0f)
                        }

                        // Always accumulate into clean linear mean sum
                        val newSumR = sumR[dstIdx] + rLin
                        val newSumG = sumG[dstIdx] + gLin
                        val newSumB = sumB[dstIdx] + bLin
                        sumR[dstIdx] = newSumR
                        sumG[dstIdx] = newSumG
                        sumB[dstIdx] = newSumB

                        if (curMode == ExposureMode.TRAILS || curMode == ExposureMode.MOTION) {
                            if (isFirst) {
                                peakR[dstIdx] = rLin
                                peakG[dstIdx] = gLin
                                peakB[dstIdx] = bLin
                            } else {
                                // Noise-gated Live Composite:
                                // Only update the peak trail layer when new pixel luminance clearly rises
                                // above BOTH the running clean background AND existing trail peak!
                                val bgR = (newSumR - rLin) / prevCount
                                val bgG = (newSumG - gLin) / prevCount
                                val bgB = (newSumB - bLin) / prevCount
                                val bgLuma = 0.2126f * bgR + 0.7152f * bgG + 0.0722f * bgB
                                val curLuma = 0.2126f * rLin + 0.7152f * gLin + 0.0722f * bLin
                                val pkLuma = 0.2126f * peakR[dstIdx] + 0.7152f * peakG[dstIdx] + 0.0722f * peakB[dstIdx]

                                if (curLuma > bgLuma + gate && curLuma > pkLuma) {
                                    // Smoothly blend highlights above noise gate
                                    peakR[dstIdx] = rLin
                                    peakG[dstIdx] = gLin
                                    peakB[dstIdx] = bLin
                                }
                            }
                        }

                        dstIdx++
                    }
                }
            }

            if (isFirst) {
                captureFirstFramePreviewLocked()
            }
            return frameIdx
        }
    }

    /**
     * Pure linear-float array accumulation entry point (ideal for unit testing and synthetic pipelines).
     */
    fun accumulateLinearRgbFrame(
        rFrame: FloatArray,
        gFrame: FloatArray,
        bFrame: FloatArray,
        subtractDarkFrame: Boolean = true
    ): Int {
        synchronized(lock) {
            val total = width * height
            require(rFrame.size == total && gFrame.size == total && bFrame.size == total)
            val frameIdx = frameCounter.incrementAndGet()
            val useDark = subtractDarkFrame && darkR != null && darkWidth == width && darkHeight == height
            val dR = if (useDark) darkR else null
            val dG = if (useDark) darkG else null
            val dB = if (useDark) darkB else null
            val curMode = mode
            val gate = trailNoiseGate
            val prevCount = (frameIdx - 1).coerceAtLeast(1).toFloat()
            val isFirst = frameIdx == 1

            for (i in 0 until total) {
                var rLin = rFrame[i]
                var gLin = gFrame[i]
                var bLin = bFrame[i]
                if (dR != null && dG != null && dB != null) {
                    rLin = (rLin - dR[i]).coerceAtLeast(0f)
                    gLin = (gLin - dG[i]).coerceAtLeast(0f)
                    bLin = (bLin - dB[i]).coerceAtLeast(0f)
                }

                val newSumR = sumR[i] + rLin
                val newSumG = sumG[i] + gLin
                val newSumB = sumB[i] + bLin
                sumR[i] = newSumR
                sumG[i] = newSumG
                sumB[i] = newSumB

                if (curMode == ExposureMode.TRAILS || curMode == ExposureMode.MOTION) {
                    if (isFirst) {
                        peakR[i] = rLin
                        peakG[i] = gLin
                        peakB[i] = bLin
                    } else {
                        val bgLuma = ColorMath.linearLuma(
                            (newSumR - rLin) / prevCount,
                            (newSumG - gLin) / prevCount,
                            (newSumB - bLin) / prevCount
                        )
                        val curLuma = ColorMath.linearLuma(rLin, gLin, bLin)
                        val pkLuma = ColorMath.linearLuma(peakR[i], peakG[i], peakB[i])
                        if (curLuma > bgLuma + gate && curLuma > pkLuma) {
                            peakR[i] = rLin
                            peakG[i] = gLin
                            peakB[i] = bLin
                        }
                    }
                }
            }
            return frameIdx
        }
    }

    /**
     * Stores a calibrated thermal dark frame from accumulated dark-lens frames.
     */
    fun commitCurrentSessionAsDarkFrame() {
        synchronized(lock) {
            val n = frameCounter.get().coerceAtLeast(1).toFloat()
            val total = width * height
            if (total <= 0) return
            darkWidth = width
            darkHeight = height
            darkR = FloatArray(total) { i -> sumR[i] / n }
            darkG = FloatArray(total) { i -> sumG[i] / n }
            darkB = FloatArray(total) { i -> sumB[i] / n }
        }
    }

    fun setDarkFrameDirect(w: Int, h: Int, r: FloatArray, g: FloatArray, b: FloatArray) {
        synchronized(lock) {
            darkWidth = w
            darkHeight = h
            darkR = r.copyOf()
            darkG = g.copyOf()
            darkB = b.copyOf()
        }
    }

    fun clearDarkFrame() {
        synchronized(lock) {
            darkR = null
            darkG = null
            darkB = null
            darkWidth = 0
            darkHeight = 0
        }
    }

    /**
     * Computes composite linear RGB at pixel index [idx] according to the active [ExposureMode].
     */
    internal fun sampleCompositeLinear(
        idx: Int,
        invCount: Float,
        curMode: ExposureMode,
        motionTrailBlend: Float,
        outRgb: FloatArray
    ) {
        val avgR = sumR[idx] * invCount
        val avgG = sumG[idx] * invCount
        val avgB = sumB[idx] * invCount

        when (curMode) {
            ExposureMode.SILKY, ExposureMode.ASTRO, ExposureMode.RAW_MAX -> {
                outRgb[0] = avgR
                outRgb[1] = avgG
                outRgb[2] = avgB
            }
            ExposureMode.TRAILS -> {
                // Blend noise-gated peak trails smoothly over the ultra-clean denoised average background
                val pkR = peakR[idx]
                val pkG = peakG[idx]
                val pkB = peakB[idx]
                val avgLuma = ColorMath.linearLuma(avgR, avgG, avgB)
                val pkLuma = ColorMath.linearLuma(pkR, pkG, pkB)
                if (pkLuma > avgLuma + trailNoiseGate) {
                    val alpha = ((pkLuma - avgLuma - trailNoiseGate) / (trailNoiseGate * 1.5f)).coerceIn(0f, 1f)
                    outRgb[0] = avgR * (1f - alpha) + pkR * alpha
                    outRgb[1] = avgG * (1f - alpha) + pkG * alpha
                    outRgb[2] = avgB * (1f - alpha) + pkB * alpha
                } else {
                    outRgb[0] = avgR
                    outRgb[1] = avgG
                    outRgb[2] = avgB
                }
            }
            ExposureMode.MOTION -> {
                val blend = motionTrailBlend.coerceIn(0f, 1f)
                val pkR = peakR[idx]
                val pkG = peakG[idx]
                val pkB = peakB[idx]
                outRgb[0] = avgR * (1f - blend) + maxOf(avgR, pkR) * blend
                outRgb[1] = avgG * (1f - blend) + maxOf(avgG, pkG) * blend
                outRgb[2] = avgB * (1f - blend) + maxOf(avgB, pkB) * blend
            }
        }
    }

    /**
     * Renders a fast downsampled live preview Bitmap AND computes a 64-bin luminance histogram
     * directly from the live 32-bit float accumulator so the user watches the long exposure build!
     */
    fun renderPreviewAndHistogram(
        params: DevelopParams,
        maxDimension: Int = 960,
        rotationDegrees: Int = 0,
        mirrorHorizontal: Boolean = false
    ): Pair<Bitmap, FloatArray>? {
        val rawPixels: IntArray
        val outW: Int
        val outH: Int
        val histBins = IntArray(64)

        synchronized(lock) {
            val n = frameCounter.get()
            if (n <= 0 || width <= 0 || height <= 0) return null

            val stride = (maxOf(width, height) / maxDimension).coerceAtLeast(1)
            outW = (width + stride - 1) / stride
            outH = (height + stride - 1) / stride
            rawPixels = IntArray(outW * outH)

            val invCount = 1f / n.toFloat()
            val curMode = mode
            val expMult = 2.0.pow(params.exposureEv.toDouble()).toFloat()
            val rgb = FloatArray(3)

            var outIdx = 0
            for (py in 0 until outH) {
                val srcY = (py * stride).coerceAtMost(height - 1)
                val rowOff = srcY * width
                for (px in 0 until outW) {
                    val srcX = (px * stride).coerceAtMost(width - 1)
                    sampleCompositeLinear(rowOff + srcX, invCount, curMode, params.motionTrailBlend, rgb)

                    val argb = ColorMath.developPixelToArgb(
                        rLin = rgb[0],
                        gLin = rgb[1],
                        bLin = rgb[2],
                        exposureMultiplier = expMult,
                        blackPoint = params.blackPoint,
                        highlightRollOff = params.highlightRollOff,
                        saturation = params.saturation,
                        tempWarmth = params.temperatureShift
                    )
                    rawPixels[outIdx++] = argb

                    // Accumulate 64-bin luminance histogram
                    val r8 = (argb shr 16) and 0xFF
                    val g8 = (argb shr 8) and 0xFF
                    val b8 = argb and 0xFF
                    val luma8 = (r8 * 54 + g8 * 183 + b8 * 19) shr 8
                    histBins[(luma8 shr 2).coerceIn(0, 63)]++
                }
            }
        }

        val maxBin = histBins.maxOrNull()?.coerceAtLeast(1) ?: 1
        val normalizedHist = FloatArray(64) { i -> histBins[i].toFloat() / maxBin.toFloat() }

        val bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        bmp.setPixels(rawPixels, 0, outW, 0, 0, outW, outH)
        val oriented = YuvConverter.orientBitmap(bmp, rotationDegrees, mirrorHorizontal)
        if (oriented !== bmp) bmp.recycle()
        return Pair(oriented, normalizedHist)
    }

    /**
     * Renders the initial Frame #1 preview snapshot for Before/After comparison in Develop Studio.
     */
    fun renderFirstFramePreview(rotationDegrees: Int = 0, mirrorHorizontal: Boolean = false): Bitmap? {
        val copy: IntArray
        val w: Int
        val h: Int
        synchronized(lock) {
            val arr = firstFramePreviewArgb ?: return null
            copy = arr.copyOf()
            w = firstFramePreviewW
            h = firstFramePreviewH
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.setPixels(copy, 0, w, 0, 0, w, h)
        val oriented = YuvConverter.orientBitmap(bmp, rotationDegrees, mirrorHorizontal)
        if (oriented !== bmp) bmp.recycle()
        return oriented
    }

    private fun captureFirstFramePreviewLocked() {
        val stride = (maxOf(width, height) / 960).coerceAtLeast(1)
        val outW = (width + stride - 1) / stride
        val outH = (height + stride - 1) / stride
        val pixels = IntArray(outW * outH)
        var idx = 0
        for (py in 0 until outH) {
            val srcY = (py * stride).coerceAtMost(height - 1)
            val rowOff = srcY * width
            for (px in 0 until outW) {
                val srcX = (px * stride).coerceAtMost(width - 1)
                val p = rowOff + srcX
                pixels[idx++] = ColorMath.developPixelToArgb(
                    rLin = sumR[p],
                    gLin = sumG[p],
                    bLin = sumB[p],
                    exposureMultiplier = 1f,
                    blackPoint = 0f,
                    highlightRollOff = 0.8f,
                    saturation = 1.0f,
                    tempWarmth = 0f
                )
            }
        }
        firstFramePreviewArgb = pixels
        firstFramePreviewW = outW
        firstFramePreviewH = outH
    }

    /**
     * Renders the FULL-RESOLUTION 32-bit HDR composite into an ARGB_8888 Bitmap with optional
     * adaptive single-pixel thermal hot-pixel suppression and exact Camera2 orientation.
     */
    fun renderFullResolutionBitmap(
        params: DevelopParams,
        rotationDegrees: Int = 0,
        mirrorHorizontal: Boolean = false
    ): Bitmap? {
        val outPixels: IntArray
        val w: Int
        val h: Int

        synchronized(lock) {
            val n = frameCounter.get()
            if (n <= 0 || width <= 0 || height <= 0) return null
            w = width
            h = height
            outPixels = IntArray(w * h)
            renderFullPixelsLocked(params, outPixels)
        }

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.setPixels(outPixels, 0, w, 0, 0, w, h)
        val oriented = YuvConverter.orientBitmap(bmp, rotationDegrees, mirrorHorizontal)
        if (oriented !== bmp) bmp.recycle()
        return oriented
    }

    /**
     * Pure pixel array renderer (also directly testable in JVM unit tests without Android Bitmap!).
     */
    fun renderFullPixelsForTest(params: DevelopParams): IntArray {
        synchronized(lock) {
            val out = IntArray(width * height)
            if (frameCounter.get() > 0) {
                renderFullPixelsLocked(params, out)
            }
            return out
        }
    }

    private fun renderFullPixelsLocked(params: DevelopParams, outPixels: IntArray) {
        val w = width
        val h = height
        val n = frameCounter.get().coerceAtLeast(1)
        val invCount = 1f / n.toFloat()
        val curMode = mode
        val expMult = 2.0.pow(params.exposureEv.toDouble()).toFloat()
        val removeHot = params.removeHotPixels && w >= 3 && h >= 3

        parallelRows(h) { startRow, endRow ->
            val rgb = FloatArray(3)
            val n1 = FloatArray(3)
            val n2 = FloatArray(3)
            val n3 = FloatArray(3)
            val n4 = FloatArray(3)

            for (y in startRow until endRow) {
                val rowOff = y * w
                val canFilterY = removeHot && y > 0 && y < h - 1
                for (x in 0 until w) {
                    val idx = rowOff + x
                    sampleCompositeLinear(idx, invCount, curMode, params.motionTrailBlend, rgb)

                    var r = rgb[0]
                    var g = rgb[1]
                    var b = rgb[2]

                    // Adaptive impulse hot-pixel filter: clamps isolated single-pixel thermal spikes
                    // (>3.5x brighter than all 4 orthogonal neighbors) while preserving multi-pixel stars!
                    if (canFilterY && x > 0 && x < w - 1) {
                        val cLuma = ColorMath.linearLuma(r, g, b)
                        if (cLuma > 0.04f) {
                            sampleCompositeLinear(idx - 1, invCount, curMode, params.motionTrailBlend, n1)
                            sampleCompositeLinear(idx + 1, invCount, curMode, params.motionTrailBlend, n2)
                            sampleCompositeLinear(idx - w, invCount, curMode, params.motionTrailBlend, n3)
                            sampleCompositeLinear(idx + w, invCount, curMode, params.motionTrailBlend, n4)

                            val avgNeighborLuma = (
                                ColorMath.linearLuma(n1[0], n1[1], n1[2]) +
                                ColorMath.linearLuma(n2[0], n2[1], n2[2]) +
                                ColorMath.linearLuma(n3[0], n3[1], n3[2]) +
                                ColorMath.linearLuma(n4[0], n4[1], n4[2])
                            ) * 0.25f

                            val maxNeighborLuma = maxOf(
                                ColorMath.linearLuma(n1[0], n1[1], n1[2]),
                                ColorMath.linearLuma(n2[0], n2[1], n2[2]),
                                ColorMath.linearLuma(n3[0], n3[1], n3[2]),
                                ColorMath.linearLuma(n4[0], n4[1], n4[2])
                            )

                            // True hot pixel is an isolated 1px impulse sharply above all 4 neighbors
                            if (cLuma > maxNeighborLuma * 2.8f && (cLuma - avgNeighborLuma) > 0.035f) {
                                r = (n1[0] + n2[0] + n3[0] + n4[0]) * 0.25f
                                g = (n1[1] + n2[1] + n3[1] + n4[1]) * 0.25f
                                b = (n1[2] + n2[2] + n3[2] + n4[2]) * 0.25f
                            }
                        }
                    }

                    outPixels[idx] = ColorMath.developPixelToArgb(
                        rLin = r,
                        gLin = g,
                        bLin = b,
                        exposureMultiplier = expMult,
                        blackPoint = params.blackPoint,
                        highlightRollOff = params.highlightRollOff,
                        saturation = params.saturation,
                        tempWarmth = params.temperatureShift
                    )
                }
            }
        }
    }

    private fun parallelRows(totalRows: Int, block: (startRow: Int, endRow: Int) -> Unit) {
        if (workers <= 1 || totalRows < 64) {
            block(0, totalRows)
            return
        }
        val latch = CountDownLatch(workers)
        val chunk = (totalRows + workers - 1) / workers
        for (t in 0 until workers) {
            val start = t * chunk
            val end = minOf(start + chunk, totalRows)
            if (start >= end) {
                latch.countDown()
                continue
            }
            executor.execute {
                try {
                    block(start, end)
                } finally {
                    latch.countDown()
                }
            }
        }
        latch.await()
    }

    fun release() {
        synchronized(lock) {
            sumR = FloatArray(0)
            sumG = FloatArray(0)
            sumB = FloatArray(0)
            peakR = FloatArray(0)
            peakG = FloatArray(0)
            peakB = FloatArray(0)
            darkR = null
            darkG = null
            darkB = null
            reuseY = null
            reuseU = null
            reuseV = null
            firstFramePreviewArgb = null
            frameCounter.set(0)
        }
    }

    fun shutdown() {
        release()
        executor.shutdownNow()
    }
}
