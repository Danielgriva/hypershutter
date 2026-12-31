package com.hypershutter.camera.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.hardware.camera2.params.TonemapCurve
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Range
import android.util.Size
import android.view.Surface
import com.hypershutter.camera.model.CameraLensInfo
import com.hypershutter.camera.model.CaptureConfig
import com.hypershutter.camera.model.ExposureMode
import com.hypershutter.camera.model.SubShutterPolicy
import com.hypershutter.camera.model.WhiteBalancePreset
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Low-level Camera2 hardware controller engineered to unlock full manual sensor limits:
 * - Supports >1s chained TEMPLATE_STILL_CAPTURE requests to bypass repeating-request shutter caps
 * - Supports back-to-back zero-gap repeating YUV bursts for sub-second integration
 * - Supports native 10/12/14-bit RAW_SENSOR + JPEG single-shot limit push (RAW MAX mode)
 * - Disables OIS/EIS & HAL noise reduction during tripod astrophotography & long exposures
 */
class Camera2Controller(
    private val context: Context,
    private val callbacks: Callbacks
) {
    interface Callbacks {
        fun onCameraOpened(lens: CameraLensInfo, previewSize: Size, captureSize: Size)
        fun onTelemetryUpdate(exposureNs: Long, iso: Int, focusDiopters: Float, afState: Int)
        fun onYuvFrameAvailable(image: Image, exposureNs: Long, iso: Int, timestampNs: Long)
        fun onRawShotCaptured(
            rawImage: Image?,
            jpegBytes: ByteArray?,
            characteristics: CameraCharacteristics,
            result: TotalCaptureResult
        )
        fun onCameraError(message: String)
    }

    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val cameraOpenCloseLock = Semaphore(1)

    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null
    private var imageThread: HandlerThread? = null
    private var imageHandler: Handler? = null
    private val sessionExecutor = Executors.newSingleThreadExecutor()

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewSurface: Surface? = null
    private var surfaceTexture: SurfaceTexture? = null

    private var yuvReader: ImageReader? = null
    private var rawReader: ImageReader? = null
    private var jpegReader: ImageReader? = null

    private var currentLens: CameraLensInfo? = null
    private var currentCharacteristics: CameraCharacteristics? = null
    private var currentPreviewSize: Size = Size(1920, 1440)
    private var currentCaptureSize: Size = Size(4000, 3000)
    private var currentConfig: CaptureConfig = CaptureConfig()
    private var sessionSupportsRaw: Boolean = false

    private val isCapturingLongExposure = AtomicBoolean(false)
    private val isChainedStillMode = AtomicBoolean(false)
    private val isPaused = AtomicBoolean(false)

    private val lastAppliedExposureNs = AtomicLong(0L)
    private val lastAppliedIso = AtomicInteger(0)

    // Pending RAW single-shot pairing state
    @Volatile private var pendingRawImage: Image? = null
    @Volatile private var pendingJpegBytes: ByteArray? = null
    @Volatile private var pendingRawResult: TotalCaptureResult? = null
    @Volatile private var expectRawForSingleShot: Boolean = false
    @Volatile private var expectJpegForSingleShot: Boolean = false
    private val rawShotLock = Any()

    fun startThreads() {
        if (cameraThread == null) {
            cameraThread = HandlerThread("HyperShutter-Camera2").apply { start() }
            cameraHandler = Handler(cameraThread!!.looper)
        }
        if (imageThread == null) {
            imageThread = HandlerThread("HyperShutter-Frames").apply { start() }
            imageHandler = Handler(imageThread!!.looper)
        }
    }

    fun stopThreads() {
        cameraThread?.quitSafely()
        try {
            cameraThread?.join(500)
        } catch (_: InterruptedException) {
        }
        cameraThread = null
        cameraHandler = null

        imageThread?.quitSafely()
        try {
            imageThread?.join(500)
        } catch (_: InterruptedException) {
        }
        imageThread = null
        imageHandler = null
    }

    fun attachPreviewTexture(texture: SurfaceTexture) {
        surfaceTexture = texture
        currentLens?.let { lens ->
            if (cameraDevice != null && captureSession == null) {
                createCaptureSession(lens, currentConfig)
            }
        }
    }

    fun detachPreviewTexture() {
        surfaceTexture = null
        previewSurface?.release()
        previewSurface = null
    }

    @SuppressLint("MissingPermission")
    fun openCamera(lens: CameraLensInfo, config: CaptureConfig) {
        startThreads()
        isPaused.set(false)
        currentConfig = config
        val needsRaw = config.mode == ExposureMode.RAW_MAX && lens.supportsRawDng

        // If same camera & same resolution & same session type already open, just update preview request
        val desiredCapture = CameraInspector.chooseCaptureSize(
            lens, config.resolutionTier, Runtime.getRuntime().maxMemory()
        )
        if (cameraDevice != null &&
            currentLens?.cameraId == lens.cameraId &&
            currentCaptureSize == desiredCapture &&
            sessionSupportsRaw == needsRaw &&
            captureSession != null
        ) {
            updatePreviewRequest(config)
            return
        }

        closeCameraInternal()

        currentLens = lens
        currentCharacteristics = try {
            cameraManager.getCameraCharacteristics(lens.cameraId)
        } catch (e: Exception) {
            callbacks.onCameraError("Failed to read camera characteristics: ${e.message}")
            return
        }

        currentCaptureSize = desiredCapture
        currentPreviewSize = CameraInspector.choosePreviewSize(lens, desiredCapture)
        sessionSupportsRaw = needsRaw

        try {
            if (!cameraOpenCloseLock.tryAcquire(2500, TimeUnit.MILLISECONDS)) {
                callbacks.onCameraError("Timed out waiting to open camera.")
                return
            }
            cameraManager.openCamera(
                lens.cameraId,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        cameraOpenCloseLock.release()
                        if (isPaused.get()) {
                            camera.close()
                            return
                        }
                        cameraDevice = camera
                        callbacks.onCameraOpened(lens, currentPreviewSize, currentCaptureSize)
                        if (surfaceTexture != null) {
                            createCaptureSession(lens, currentConfig)
                        }
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        cameraOpenCloseLock.release()
                        camera.close()
                        cameraDevice = null
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        cameraOpenCloseLock.release()
                        camera.close()
                        cameraDevice = null
                        callbacks.onCameraError("Camera hardware error ($error). Tap to retry.")
                    }
                },
                cameraHandler
            )
        } catch (e: Exception) {
            cameraOpenCloseLock.release()
            callbacks.onCameraError("Could not open camera: ${e.message}")
        }
    }

    fun closeCamera() {
        isPaused.set(true)
        isCapturingLongExposure.set(false)
        isChainedStillMode.set(false)
        closeCameraInternal()
    }

    private fun closeCameraInternal() {
        try {
            cameraOpenCloseLock.acquire()
            try {
                captureSession?.stopRepeating()
            } catch (_: Exception) {
            }
            captureSession?.close()
            captureSession = null

            cameraDevice?.close()
            cameraDevice = null

            yuvReader?.close()
            yuvReader = null
            rawReader?.close()
            rawReader = null
            jpegReader?.close()
            jpegReader = null

            previewSurface?.release()
            previewSurface = null

            synchronized(rawShotLock) {
                pendingRawImage?.close()
                pendingRawImage = null
                pendingJpegBytes = null
                pendingRawResult = null
            }
        } catch (_: Exception) {
        } finally {
            cameraOpenCloseLock.release()
        }
    }

    private fun createCaptureSession(lens: CameraLensInfo, config: CaptureConfig) {
        val device = cameraDevice ?: return
        val texture = surfaceTexture ?: return

        try {
            captureSession?.close()
            captureSession = null
            yuvReader?.close()
            rawReader?.close()
            jpegReader?.close()
            previewSurface?.release()

            texture.setDefaultBufferSize(currentPreviewSize.width, currentPreviewSize.height)
            val preview = Surface(texture)
            previewSurface = preview

            val surfaces = mutableListOf(preview)

            if (sessionSupportsRaw && lens.supportsRawDng && lens.rawSizes.isNotEmpty()) {
                val rawSize = lens.rawSizes.first()
                rawReader = ImageReader.newInstance(rawSize.width, rawSize.height, ImageFormat.RAW_SENSOR, 2).apply {
                    setOnImageAvailableListener({ reader ->
                        val img = try { reader.acquireLatestImage() } catch (_: Exception) { null }
                        if (img != null) {
                            synchronized(rawShotLock) {
                                pendingRawImage?.close()
                                pendingRawImage = img
                                tryDeliverRawShotLocked()
                            }
                        }
                    }, imageHandler)
                }
                surfaces.add(rawReader!!.surface)

                // Also add JPEG stream for instant viewable copy alongside DNG
                val jpegSize = currentCaptureSize
                jpegReader = ImageReader.newInstance(jpegSize.width, jpegSize.height, ImageFormat.JPEG, 2).apply {
                    setOnImageAvailableListener({ reader ->
                        val img = try { reader.acquireLatestImage() } catch (_: Exception) { null }
                        if (img != null) {
                            val bytes = try {
                                val buf = img.planes[0].buffer
                                ByteArray(buf.remaining()).also { buf.get(it) }
                            } finally {
                                img.close()
                            }
                            synchronized(rawShotLock) {
                                pendingJpegBytes = bytes
                                tryDeliverRawShotLocked()
                            }
                        }
                    }, imageHandler)
                }
                surfaces.add(jpegReader!!.surface)
            } else {
                // High-throughput YUV_420_888 stream for multi-minute 32-bit float accumulation
                yuvReader = ImageReader.newInstance(
                    currentCaptureSize.width,
                    currentCaptureSize.height,
                    ImageFormat.YUV_420_888,
                    3
                ).apply {
                    setOnImageAvailableListener({ reader ->
                        val img = try { reader.acquireLatestImage() } catch (_: Exception) { null }
                        if (img != null) {
                            if (isCapturingLongExposure.get()) {
                                try {
                                    callbacks.onYuvFrameAvailable(
                                        image = img,
                                        exposureNs = lastAppliedExposureNs.get(),
                                        iso = lastAppliedIso.get(),
                                        timestampNs = img.timestamp
                                    )
                                } finally {
                                    img.close()
                                }
                            } else {
                                img.close()
                            }
                        }
                    }, imageHandler)
                }
                surfaces.add(yuvReader!!.surface)
            }

            val stateCallback = object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    if (cameraDevice == null || isPaused.get()) {
                        session.close()
                        return
                    }
                    captureSession = session
                    updatePreviewRequest(currentConfig)
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    // If 3-surface RAW+JPEG failed on a constrained HAL, fall back cleanly to RAW-only or YUV
                    if (sessionSupportsRaw && jpegReader != null) {
                        Log.w(TAG, "RAW+JPEG 3-surface config failed; retrying YUV session")
                        sessionSupportsRaw = false
                        createCaptureSession(lens, config)
                    } else {
                        callbacks.onCameraError("Camera session configuration failed on this lens.")
                    }
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val outputConfigs = surfaces.map { OutputConfiguration(it) }
                val sessionConfig = SessionConfiguration(
                    SessionConfiguration.SESSION_REGULAR,
                    outputConfigs,
                    sessionExecutor,
                    stateCallback
                )
                device.createCaptureSession(sessionConfig)
            } else {
                @Suppress("DEPRECATION")
                device.createCaptureSession(surfaces, stateCallback, cameraHandler)
            }
        } catch (e: Exception) {
            callbacks.onCameraError("Session creation error: ${e.message}")
        }
    }

    /**
     * Updates the live viewfinder framing request.
     * In [CaptureConfig.liveBoostViewfinder] mode, keeps preview smooth & visible in dark scenes
     * even when capture sub-shutter is pushed to 8s–32s!
     */
    fun updatePreviewRequest(config: CaptureConfig) {
        currentConfig = config
        if (isCapturingLongExposure.get()) return
        val device = cameraDevice ?: return
        val session = captureSession ?: return
        val preview = previewSurface ?: return
        val lens = currentLens ?: return

        try {
            val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
            builder.addTarget(preview)

            applyCommonControls(builder, lens, config, isForCapture = false)

            // Viewfinder exposure strategy
            if (lens.supportsManualSensor && !config.liveBoostViewfinder && !config.autoSubShutter && config.manualSubShutterNs <= 1_000_000_000L) {
                // True WYSIWYG manual preview when sub-shutter <= 1s
                builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
                val exp = config.manualSubShutterNs.coerceIn(lens.minExposureNs, minOf(lens.maxExposureNs, 1_000_000_000L))
                val iso = if (config.autoIso) lens.maxAnalogIso.coerceIn(lens.minIso, lens.maxIso)
                else config.manualIso.coerceIn(lens.minIso, lens.maxIso)
                builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, exp)
                builder.set(CaptureRequest.SENSOR_SENSITIVITY, iso)
            } else {
                // Responsive framing viewfinder (with bright auto-exposure so user can frame stars/night scenes)
                builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                if (config.liveBoostViewfinder && (config.mode == ExposureMode.ASTRO || config.mode == ExposureMode.TRAILS)) {
                    // Gently boost viewfinder brightness in dark astro/trail modes for easier framing
                    val boostSteps = (lens.aeCompensationMax / 2).coerceAtLeast(0)
                    builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, boostSteps)
                } else {
                    builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, 0)
                }
            }

            session.setRepeatingRequest(builder.build(), telemetryCallback, cameraHandler)
        } catch (e: Exception) {
            Log.w(TAG, "updatePreviewRequest error: ${e.message}")
        }
    }

    /**
     * Triggers hardware tap-to-focus at normalized viewfinder coordinates [0..1, 0..1].
     */
    fun triggerTapToFocus(normX: Float, normY: Float) {
        val device = cameraDevice ?: return
        val session = captureSession ?: return
        val preview = previewSurface ?: return
        val lens = currentLens ?: return
        val chars = currentCharacteristics ?: return
        if (isCapturingLongExposure.get()) return

        try {
            val activeArray: Rect = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return
            // Map portrait normalized view coords into sensor active array coords
            val sensorX: Float
            val sensorY: Float
            when (lens.sensorOrientation) {
                90 -> {
                    sensorX = normY
                    sensorY = 1f - normX
                }
                270 -> {
                    sensorX = 1f - normY
                    sensorY = normX
                }
                180 -> {
                    sensorX = 1f - normX
                    sensorY = 1f - normY
                }
                else -> {
                    sensorX = normX
                    sensorY = normY
                }
            }

            val cx = (sensorX * activeArray.width()).toInt().coerceIn(0, activeArray.width())
            val cy = (sensorY * activeArray.height()).toInt().coerceIn(0, activeArray.height())
            val halfW = (activeArray.width() * 0.08f).toInt().coerceAtLeast(60)
            val halfH = (activeArray.height() * 0.08f).toInt().coerceAtLeast(60)
            val rect = Rect(
                (cx - halfW).coerceAtLeast(0),
                (cy - halfH).coerceAtLeast(0),
                (cx + halfW).coerceAtMost(activeArray.width()),
                (cy + halfH).coerceAtMost(activeArray.height())
            )
            val metering = arrayOf(MeteringRectangle(rect, MeteringRectangle.METERING_WEIGHT_MAX - 100))

            val triggerBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
            triggerBuilder.addTarget(preview)
            applyCommonControls(triggerBuilder, lens, currentConfig.copy(autoFocus = true), isForCapture = false)
            triggerBuilder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
            triggerBuilder.set(CaptureRequest.CONTROL_AF_REGIONS, metering)
            triggerBuilder.set(CaptureRequest.CONTROL_AE_REGIONS, metering)
            triggerBuilder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)

            session.capture(triggerBuilder.build(), telemetryCallback, cameraHandler)
        } catch (e: Exception) {
            Log.w(TAG, "Tap-to-focus error: ${e.message}")
        }
    }

    /**
     * Computes the actual single-frame hardware shutter time (in nanoseconds) to push on this lens.
     */
    fun computeEffectiveSubShutterNs(lens: CameraLensInfo, config: CaptureConfig): Long {
        if (!config.autoSubShutter) {
            return config.manualSubShutterNs.coerceIn(lens.minExposureNs, lens.maxExposureNs)
        }

        val targetNs = if (config.targetDurationSeconds > 0) {
            config.targetDurationSeconds * 1_000_000_000L
        } else {
            60_000_000_000L // BULB default policy budget
        }

        val desiredNs = when (config.mode.defaultSubShutterPolicy) {
            SubShutterPolicy.PUSH_HARDWARE_MAX -> {
                if (config.mode == ExposureMode.RAW_MAX) {
                    lens.maxExposureNs
                } else {
                    // For ASTRO multi-frame stacking: push hardware up to 16s per sub-frame
                    // while guaranteeing at least 5 stacked frames inside the target duration for SNR gain!
                    val maxPerStack = (targetNs / 5L).coerceAtLeast(1_000_000_000L)
                    minOf(lens.maxExposureNs, minOf(16_000_000_000L, maxPerStack))
                }
            }
            SubShutterPolicy.MEDIUM_LONG -> {
                // TRAILS: 2s sub-frames (or hardware max if lower) for seamless gap-free trails
                minOf(lens.maxExposureNs, minOf(2_000_000_000L, (targetNs / 4L).coerceAtLeast(500_000_000L)))
            }
            SubShutterPolicy.BALANCED_FAST -> {
                // SILKY / MOTION: 0.5s sub-frames (or hardware max if lower) so bright scenes don't clip
                minOf(lens.maxExposureNs, 500_000_000L)
            }
        }
        return desiredNs.coerceIn(lens.minExposureNs, lens.maxExposureNs)
    }

    /**
     * Begins continuous extended long-exposure streaming into the YUV ImageReader.
     * Automatically chooses between pipelined repeating bursts (<= 1s) and chained
     * TEMPLATE_STILL_CAPTURE requests (> 1s) so hardware multi-second shutter ceilings are unlocked!
     */
    fun startContinuousCapture(config: CaptureConfig): Long {
        currentConfig = config
        val device = cameraDevice ?: return 0L
        val session = captureSession ?: return 0L
        val lens = currentLens ?: return 0L
        val reader = yuvReader ?: return 0L

        val effectiveSubNs = computeEffectiveSubShutterNs(lens, config)
        val effectiveIso = resolveEffectiveIso(lens, config)
        lastAppliedExposureNs.set(effectiveSubNs)
        lastAppliedIso.set(effectiveIso)

        isCapturingLongExposure.set(true)

        try {
            session.stopRepeating()
        } catch (_: Exception) {
        }

        // Use TEMPLATE_STILL_CAPTURE chaining for >1s exposures so vendor HALs honor full max shutter!
        val useChainedStill = lens.supportsManualSensor && effectiveSubNs > 1_000_000_000L
        isChainedStillMode.set(useChainedStill)

        if (useChainedStill) {
            fireNextChainedFrame(device, session, lens, reader, config, effectiveSubNs, effectiveIso)
        } else {
            try {
                val template = if (lens.supportsManualSensor) {
                    CameraDevice.TEMPLATE_MANUAL
                } else {
                    CameraDevice.TEMPLATE_PREVIEW
                }
                val builder = device.createCaptureRequest(template)
                builder.addTarget(reader.surface)
                // Keep preview surface fed too when sub-shutter is fast so viewfinder stays alive if user peeks
                previewSurface?.let { builder.addTarget(it) }
                applyCaptureExposureControls(builder, lens, config, effectiveSubNs, effectiveIso)
                session.setRepeatingRequest(builder.build(), longExposureCaptureCallback, cameraHandler)
            } catch (e: Exception) {
                isCapturingLongExposure.set(false)
                callbacks.onCameraError("Failed to start continuous capture: ${e.message}")
                return 0L
            }
        }
        return effectiveSubNs
    }

    private fun fireNextChainedFrame(
        device: CameraDevice,
        session: CameraCaptureSession,
        lens: CameraLensInfo,
        reader: ImageReader,
        config: CaptureConfig,
        exposureNs: Long,
        iso: Int
    ) {
        if (!isCapturingLongExposure.get() || !isChainedStillMode.get()) return
        try {
            val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
            builder.addTarget(reader.surface)
            applyCaptureExposureControls(builder, lens, config, exposureNs, iso)
            session.capture(builder.build(), chainedCaptureCallback, cameraHandler)
        } catch (e: Exception) {
            Log.w(TAG, "Chained still frame error: ${e.message}")
        }
    }

    /**
     * Fires a single hardware-limit RAW DNG + JPEG shot in RAW_MAX mode.
     */
    fun triggerSingleRawMaxShot(config: CaptureConfig): Long {
        currentConfig = config
        val device = cameraDevice ?: return 0L
        val session = captureSession ?: return 0L
        val lens = currentLens ?: return 0L

        val effectiveSubNs = computeEffectiveSubShutterNs(lens, config)
        val effectiveIso = resolveEffectiveIso(lens, config)
        lastAppliedExposureNs.set(effectiveSubNs)
        lastAppliedIso.set(effectiveIso)

        synchronized(rawShotLock) {
            pendingRawImage?.close()
            pendingRawImage = null
            pendingJpegBytes = null
            pendingRawResult = null
            expectRawForSingleShot = rawReader != null
            expectJpegForSingleShot = jpegReader != null
        }

        try {
            session.stopRepeating()
            val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
            rawReader?.surface?.let { builder.addTarget(it) }
            jpegReader?.surface?.let { builder.addTarget(it) }
            if (rawReader == null && jpegReader == null) {
                // Fallback if lens has no RAW support: capture a single YUV frame via continuous path
                return startContinuousCapture(config)
            }
            applyCaptureExposureControls(builder, lens, config, effectiveSubNs, effectiveIso)
            session.capture(builder.build(), singleRawShotCallback, cameraHandler)
            return effectiveSubNs
        } catch (e: Exception) {
            callbacks.onCameraError("RAW MAX capture failed: ${e.message}")
            return 0L
        }
    }

    fun stopContinuousCapture() {
        val wasActive = isCapturingLongExposure.getAndSet(false)
        isChainedStillMode.set(false)
        if (!wasActive) return

        try {
            captureSession?.stopRepeating()
            captureSession?.abortCaptures()
        } catch (_: Exception) {
        }
        cameraHandler?.postDelayed({
            if (!isPaused.get() && !isCapturingLongExposure.get()) {
                updatePreviewRequest(currentConfig)
            }
        }, 120L)
    }

    private fun resolveEffectiveIso(lens: CameraLensInfo, config: CaptureConfig): Int {
        return if (config.autoIso) {
            // Smart Auto ISO: push up to Max Analog ISO in Astro/Trails for cleanest high sensitivity
            when (config.mode) {
                ExposureMode.ASTRO -> lens.maxAnalogIso.coerceIn(lens.minIso, minOf(lens.maxIso, 3200))
                ExposureMode.TRAILS -> (lens.minIso * 2).coerceIn(lens.minIso, minOf(lens.maxIso, 400))
                ExposureMode.SILKY, ExposureMode.MOTION -> lens.minIso
                ExposureMode.RAW_MAX -> (lens.maxAnalogIso / 2).coerceIn(lens.minIso, minOf(lens.maxIso, 1600))
            }
        } else {
            config.manualIso.coerceIn(lens.minIso, lens.maxIso)
        }
    }

    private fun applyCaptureExposureControls(
        builder: CaptureRequest.Builder,
        lens: CameraLensInfo,
        config: CaptureConfig,
        exposureNs: Long,
        iso: Int
    ) {
        applyCommonControls(builder, lens, config, isForCapture = true)

        if (lens.supportsManualSensor) {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, exposureNs)
            builder.set(CaptureRequest.SENSOR_SENSITIVITY, iso)
            // Keep frame duration aligned with exposure time for minimal dead-time between frames
            builder.set(CaptureRequest.SENSOR_FRAME_DURATION, exposureNs + 2_000_000L)
        } else {
            // Restricted LEGACY/LIMITED device fallback: slow FPS range + max AE bias for maximum integration
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            builder.set(CaptureRequest.CONTROL_AE_LOCK, true)
            currentCharacteristics?.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                ?.minByOrNull { it.lower }
                ?.let { slowFps ->
                    builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(slowFps.lower, slowFps.lower))
                }
        }

        // Disable OIS/EIS during tripod long exposure so floating lens elements don't blur stars!
        if (config.disableStabilizationOnCapture) {
            if (lens.supportedOisModes.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF)) {
                builder.set(
                    CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                    CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF
                )
            }
            builder.set(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF
            )
        }

        // Noise reduction control: OFF preserves faint stars during Astro stacking
        val desiredNr = config.noiseReductionMode.camera2Value
        if (lens.supportedNoiseReductionModes.contains(desiredNr)) {
            builder.set(CaptureRequest.NOISE_REDUCTION_MODE, desiredNr)
        }

        // Hot pixel correction
        builder.set(
            CaptureRequest.HOT_PIXEL_MODE,
            if (config.hotPixelCorrection) CameraMetadata.HOT_PIXEL_MODE_HIGH_QUALITY
            else CameraMetadata.HOT_PIXEL_MODE_OFF
        )

        // Optional linear tonemap curve for true photometric light stacking
        if (config.linearToneCurve && lens.supportsManualPostProcessing && config.mode != ExposureMode.RAW_MAX) {
            try {
                val linearPoints = floatArrayOf(0.0f, 0.0f, 1.0f, 1.0f)
                builder.set(CaptureRequest.TONEMAP_MODE, CameraMetadata.TONEMAP_MODE_CONTRAST_CURVE)
                builder.set(
                    CaptureRequest.TONEMAP_CURVE,
                    TonemapCurve(linearPoints, linearPoints, linearPoints)
                )
            } catch (_: Exception) {
                // Ignore if device refuses custom contrast curve
            }
        }
    }

    private fun applyCommonControls(
        builder: CaptureRequest.Builder,
        lens: CameraLensInfo,
        config: CaptureConfig,
        isForCapture: Boolean
    ) {
        builder.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)

        // Focus control: manual diopter lock (0.0f = Infinity!) vs continuous AF
        if (!config.autoFocus && lens.supportsManualFocus) {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
            val clampedDiopters = config.manualFocusDiopters.coerceIn(0f, lens.minFocusDistanceDiopters)
            builder.set(CaptureRequest.LENS_FOCUS_DISTANCE, clampedDiopters)
        } else {
            builder.set(
                CaptureRequest.CONTROL_AF_MODE,
                if (isForCapture) CaptureRequest.CONTROL_AF_MODE_AUTO
                else CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
            )
        }

        // White balance control: lock AWB during multi-minute capture so color doesn't shift mid-exposure!
        if (config.wbPreset == WhiteBalancePreset.AUTO) {
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
            builder.set(CaptureRequest.CONTROL_AWB_LOCK, isForCapture)
        } else if (lens.supportsManualPostProcessing) {
            val kelvin = if (config.wbPreset == WhiteBalancePreset.CUSTOM) {
                config.customKelvin
            } else {
                config.wbPreset.kelvin ?: 5000
            }
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_OFF)
            builder.set(CaptureRequest.COLOR_CORRECTION_MODE, CaptureRequest.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX)
            builder.set(CaptureRequest.COLOR_CORRECTION_TRANSFORM, WhiteBalanceMath.identityTransform)
            builder.set(CaptureRequest.COLOR_CORRECTION_GAINS, WhiteBalanceMath.kelvinToRggbGains(kelvin))
        } else {
            // Map presets to standard Camera2 AWB scene modes on devices without manual transform matrix
            val awbMode = when (config.wbPreset) {
                WhiteBalancePreset.TUNGSTEN -> CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT
                WhiteBalancePreset.FLUORESCENT -> CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT
                WhiteBalancePreset.DAYLIGHT -> CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT
                WhiteBalancePreset.CLOUDY -> CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT
                WhiteBalancePreset.SHADE -> CaptureRequest.CONTROL_AWB_MODE_SHADE
                else -> CaptureRequest.CONTROL_AWB_MODE_AUTO
            }
            builder.set(CaptureRequest.CONTROL_AWB_MODE, awbMode)
            builder.set(CaptureRequest.CONTROL_AWB_LOCK, isForCapture)
        }
    }

    private fun tryDeliverRawShotLocked() {
        val result = pendingRawResult ?: return
        val chars = currentCharacteristics ?: return
        val rawReady = !expectRawForSingleShot || pendingRawImage != null
        val jpegReady = !expectJpegForSingleShot || pendingJpegBytes != null
        if (!rawReady || !jpegReady) return

        val rawImg = pendingRawImage
        val jpg = pendingJpegBytes
        pendingRawImage = null
        pendingJpegBytes = null
        pendingRawResult = null

        try {
            callbacks.onRawShotCaptured(rawImg, jpg, chars, result)
        } finally {
            rawImg?.close()
            cameraHandler?.post {
                if (!isPaused.get()) updatePreviewRequest(currentConfig)
            }
        }
    }

    private val telemetryCallback = object : CameraCaptureSession.CaptureCallback() {
        private var lastEmitMs = 0L

        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult
        ) {
            val now = System.currentTimeMillis()
            if (now - lastEmitMs < 150L) return
            lastEmitMs = now

            val exp = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 0L
            val iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: 0
            val focus = result.get(CaptureResult.LENS_FOCUS_DISTANCE) ?: 0f
            val afState = result.get(CaptureResult.CONTROL_AF_STATE) ?: 0
            if (exp > 0L) lastAppliedExposureNs.set(exp)
            if (iso > 0) lastAppliedIso.set(iso)
            callbacks.onTelemetryUpdate(exp, iso, focus, afState)
        }
    }

    private val longExposureCaptureCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult
        ) {
            val exp = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: lastAppliedExposureNs.get()
            val iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: lastAppliedIso.get()
            val focus = result.get(CaptureResult.LENS_FOCUS_DISTANCE) ?: 0f
            val afState = result.get(CaptureResult.CONTROL_AF_STATE) ?: 0
            if (exp > 0L) lastAppliedExposureNs.set(exp)
            if (iso > 0) lastAppliedIso.set(iso)
            callbacks.onTelemetryUpdate(exp, iso, focus, afState)
        }
    }

    private val chainedCaptureCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult
        ) {
            val exp = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: lastAppliedExposureNs.get()
            val iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: lastAppliedIso.get()
            val focus = result.get(CaptureResult.LENS_FOCUS_DISTANCE) ?: 0f
            val afState = result.get(CaptureResult.CONTROL_AF_STATE) ?: 0
            if (exp > 0L) lastAppliedExposureNs.set(exp)
            if (iso > 0) lastAppliedIso.set(iso)
            callbacks.onTelemetryUpdate(exp, iso, focus, afState)

            // Immediately fire the next long hardware sub-frame until capture stops!
            val device = cameraDevice
            val lens = currentLens
            val reader = yuvReader
            if (isCapturingLongExposure.get() && isChainedStillMode.get() && device != null && lens != null && reader != null) {
                val subNs = computeEffectiveSubShutterNs(lens, currentConfig)
                val nextIso = resolveEffectiveIso(lens, currentConfig)
                fireNextChainedFrame(device, session, lens, reader, currentConfig, subNs, nextIso)
            }
        }

        override fun onCaptureFailed(
            session: CameraCaptureSession,
            request: CaptureRequest,
            failure: CaptureFailure
        ) {
            // Continue chain on transient failure unless capture was intentionally stopped
            val device = cameraDevice
            val lens = currentLens
            val reader = yuvReader
            if (isCapturingLongExposure.get() && isChainedStillMode.get() && device != null && lens != null && reader != null) {
                val subNs = computeEffectiveSubShutterNs(lens, currentConfig)
                val nextIso = resolveEffectiveIso(lens, currentConfig)
                cameraHandler?.postDelayed({
                    fireNextChainedFrame(device, session, lens, reader, currentConfig, subNs, nextIso)
                }, 100L)
            }
        }
    }

    private val singleRawShotCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult
        ) {
            synchronized(rawShotLock) {
                pendingRawResult = result
                tryDeliverRawShotLocked()
            }
        }

        override fun onCaptureFailed(
            session: CameraCaptureSession,
            request: CaptureRequest,
            failure: CaptureFailure
        ) {
            callbacks.onCameraError("RAW MAX shot failed (reason ${failure.reason}).")
            cameraHandler?.post {
                if (!isPaused.get()) updatePreviewRequest(currentConfig)
            }
        }
    }

    companion object {
        private const val TAG = "HyperShutter-Camera2"
    }
}
