package com.hypershutter.camera.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.TotalCaptureResult
import android.media.Image
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Size
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hypershutter.camera.camera.Camera2Controller
import com.hypershutter.camera.camera.CameraInspector
import com.hypershutter.camera.engine.CaptureExifMetadata
import com.hypershutter.camera.engine.ExposureStorage
import com.hypershutter.camera.engine.LongExposureStacker
import com.hypershutter.camera.engine.YuvConverter
import com.hypershutter.camera.model.ActiveDial
import com.hypershutter.camera.model.CameraFormatters
import com.hypershutter.camera.model.CameraLensInfo
import com.hypershutter.camera.model.CaptureConfig
import com.hypershutter.camera.model.CapturePhase
import com.hypershutter.camera.model.DevelopParams
import com.hypershutter.camera.model.ExposureMode
import com.hypershutter.camera.model.GridOverlay
import com.hypershutter.camera.model.HardwareNoiseReductionMode
import com.hypershutter.camera.model.LiveTelemetry
import com.hypershutter.camera.model.OutputFormat
import com.hypershutter.camera.model.ResolutionTier
import com.hypershutter.camera.model.SavedPhoto
import com.hypershutter.camera.model.WhiteBalancePreset
import com.hypershutter.camera.sensor.OrientationAndThermalMonitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class DevelopSessionState(
    val visible: Boolean = false,
    val previewBitmap: Bitmap? = null,
    val firstFrameBitmap: Bitmap? = null,
    val histogram: FloatArray = FloatArray(64),
    val params: DevelopParams = DevelopParams(),
    val metadata: CaptureExifMetadata? = null,
    val lastSavedUri: Uri? = null,
    val isSaving: Boolean = false
)

data class CameraUiState(
    val lenses: List<CameraLensInfo> = emptyList(),
    val activeLens: CameraLensInfo? = null,
    val previewSize: Size = Size(1920, 1440),
    val captureSize: Size = Size(4000, 3000),
    val config: CaptureConfig = CaptureConfig(),
    val activeDial: ActiveDial = ActiveDial.NONE,
    val phase: CapturePhase = CapturePhase.Idle,
    val telemetry: LiveTelemetry = LiveTelemetry(),
    val liveCompositeBitmap: Bitmap? = null,
    val liveHistogram: FloatArray = FloatArray(64),
    val hasDarkFrame: Boolean = false,
    val darkFrameInfo: String = "None",
    val showLimitsSheet: Boolean = false,
    val showSettingsSheet: Boolean = false,
    val showDarkFrameDialog: Boolean = false,
    val showCustomDurationDialog: Boolean = false,
    val showGallery: Boolean = false,
    val galleryPhotos: List<SavedPhoto> = emptyList(),
    val developSession: DevelopSessionState = DevelopSessionState(),
    val statusBanner: String? = null,
    val focusPointNorm: Pair<Float, Float>? = null
) {
    val isCapturingOrCountdown: Boolean
        get() = phase !is CapturePhase.Idle

    val isNightDimActive: Boolean
        get() = (phase as? CapturePhase.Capturing)?.nightDimActive == true
}

class CameraViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val stacker = LongExposureStacker()
    private val sensorMonitor = OrientationAndThermalMonitor(appContext)

    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    private var timerJob: Job? = null
    private var bannerJob: Job? = null
    private var developRenderJob: Job? = null
    private var focusReticleJob: Job? = null

    private var captureStartMs = 0L
    private var captureRotationDegrees = 90
    private var captureMirrorHorizontal = false
    private val integratedExposureNs = AtomicLong(0L)
    private val lastPreviewRenderMs = AtomicLong(0L)
    private val isFrameProcessing = AtomicBoolean(false)
    private val isCalibratingDark = AtomicBoolean(false)
    private val darkFramesTarget = 3
    private val darkFramesCaptured = AtomicInteger(0)
    private val userWokeScreenMs = AtomicLong(0L)

    private var pendingCaptureMetadata: CaptureExifMetadata? = null

    private val controller: Camera2Controller = Camera2Controller(
        context = appContext,
        callbacks = object : Camera2Controller.Callbacks {
            override fun onCameraOpened(lens: CameraLensInfo, previewSize: Size, captureSize: Size) {
                val effectiveSub = controller.computeEffectiveSubShutterNs(lens, _uiState.value.config)
                _uiState.update { state ->
                    state.copy(
                        activeLens = lens,
                        previewSize = previewSize,
                        captureSize = captureSize,
                        telemetry = state.telemetry.copy(
                            captureResolutionText = "${captureSize.width}×${captureSize.height}",
                            effectiveSubShutterNs = effectiveSub
                        )
                    )
                }
            }

            override fun onTelemetryUpdate(exposureNs: Long, iso: Int, focusDiopters: Float, afState: Int) {
                _uiState.update { state ->
                    state.copy(
                        telemetry = state.telemetry.copy(
                            appliedExposureNs = if (exposureNs > 0L) exposureNs else state.telemetry.appliedExposureNs,
                            appliedIso = if (iso > 0) iso else state.telemetry.appliedIso,
                            appliedFocusDiopters = focusDiopters,
                            afState = afState
                        )
                    )
                }
            }

            override fun onYuvFrameAvailable(image: Image, exposureNs: Long, iso: Int, timestampNs: Long) {
                // Skip if previous frame is still finishing so camera pipeline never backs up
                if (!isFrameProcessing.compareAndSet(false, true)) return
                val snapshot = try {
                    stacker.extractSnapshot(image)
                } catch (_: Exception) {
                    isFrameProcessing.set(false)
                    return
                }

                viewModelScope.launch(Dispatchers.Default) {
                    try {
                        handleIncomingYuvSnapshot(snapshot, exposureNs, iso)
                    } finally {
                        isFrameProcessing.set(false)
                    }
                }
            }

            override fun onRawShotCaptured(
                rawImage: Image?,
                jpegBytes: ByteArray?,
                characteristics: CameraCharacteristics,
                result: TotalCaptureResult
            ) {
                // Save DNG + companion JPEG immediately while rawImage is still open on callback thread!
                val lens = _uiState.value.activeLens
                val rot = YuvConverter.computeOutputRotation(
                    sensorOrientation = lens?.sensorOrientation ?: 90,
                    deviceOrientationDegrees = sensorMonitor.snapshot.value.deviceOrientationDegrees,
                    isFrontCamera = lens?.lensFacing == CameraCharacteristics.LENS_FACING_FRONT
                )
                val exifOrientation = ExposureStorage.rotationToExifOrientation(rot)
                val expNs = result.get(android.hardware.camera2.CaptureResult.SENSOR_EXPOSURE_TIME)
                    ?: _uiState.value.telemetry.effectiveSubShutterNs
                val expSec = expNs / 1_000_000_000.0

                val dngUri = if (rawImage != null) {
                    ExposureStorage.saveRawDng(appContext, rawImage, characteristics, result, exifOrientation)
                } else null

                val jpgUri = if (jpegBytes != null) {
                    ExposureStorage.saveJpegBytes(appContext, jpegBytes, expSec)
                } else null

                viewModelScope.launch(Dispatchers.Main) {
                    timerJob?.cancel()
                    vibrateCompletion()
                    _uiState.update { it.copy(phase = CapturePhase.Idle) }
                    val msg = when {
                        dngUri != null && jpgUri != null ->
                            "Saved 16-bit RAW DNG + JPEG (${CameraFormatters.formatShutterSeconds(expSec)})"
                        dngUri != null ->
                            "Saved 16-bit RAW DNG (${CameraFormatters.formatShutterSeconds(expSec)})"
                        jpgUri != null ->
                            "Saved RAW MAX JPEG (${CameraFormatters.formatShutterSeconds(expSec)})"
                        else -> "Failed to save RAW MAX capture."
                    }
                    showBanner(msg)
                    refreshGallery()
                }
            }

            override fun onCameraError(message: String) {
                viewModelScope.launch(Dispatchers.Main) {
                    if (_uiState.value.phase !is CapturePhase.Idle) {
                        stopOrCancelCapture(saveIfFramesExist = true)
                    }
                    showBanner(message)
                }
            }
        }
    )

    init {
        sensorMonitor.start()
        viewModelScope.launch {
            sensorMonitor.snapshot.collect { snap ->
                _uiState.update { state ->
                    state.copy(
                        telemetry = state.telemetry.copy(
                            pitchDegrees = snap.pitchDegrees,
                            rollDegrees = snap.rollDegrees,
                            deviceRotationDegrees = snap.deviceOrientationDegrees,
                            batteryTempC = snap.batteryTempC,
                            batteryPercent = snap.batteryPercent
                        )
                    )
                }
            }
        }
    }

    fun initializeCameras() {
        viewModelScope.launch(Dispatchers.IO) {
            val lenses = CameraInspector.inspectAllLenses(appContext)
            val gallery = ExposureStorage.loadGalleryPhotos(appContext)
            withContext(Dispatchers.Main) {
                val first = lenses.firstOrNull()
                _uiState.update { state ->
                    val clampedConfig = if (first != null) clampConfigToLens(state.config, first) else state.config
                    state.copy(
                        lenses = lenses,
                        activeLens = first,
                        config = clampedConfig,
                        galleryPhotos = gallery
                    )
                }
                if (first != null) {
                    controller.openCamera(first, _uiState.value.config)
                } else {
                    showBanner("No compatible Camera2 sensors detected.")
                }
            }
        }
    }

    fun onPreviewSurfaceAvailable(texture: SurfaceTexture) {
        controller.attachPreviewTexture(texture)
        val lens = _uiState.value.activeLens
        if (lens != null) {
            controller.openCamera(lens, _uiState.value.config)
        }
    }

    fun onPreviewSurfaceDestroyed() {
        controller.detachPreviewTexture()
    }

    fun onHostResume(hasCameraPermission: Boolean) {
        sensorMonitor.start()
        if (hasCameraPermission) {
            if (_uiState.value.lenses.isEmpty()) {
                initializeCameras()
            } else {
                _uiState.value.activeLens?.let { lens ->
                    controller.openCamera(lens, _uiState.value.config)
                }
                refreshGallery()
            }
        }
    }

    fun onHostPause() {
        sensorMonitor.stop()
        if (_uiState.value.phase is CapturePhase.Capturing) {
            stopOrCancelCapture(saveIfFramesExist = true)
        } else {
            timerJob?.cancel()
            _uiState.update { it.copy(phase = CapturePhase.Idle) }
        }
        controller.closeCamera()
    }

    override fun onCleared() {
        super.onCleared()
        timerJob?.cancel()
        sensorMonitor.stop()
        controller.closeCamera()
        controller.stopThreads()
        stacker.shutdown()
    }

    // --- Lens & Parameter Controls ---

    fun selectLens(lens: CameraLensInfo) {
        if (_uiState.value.isCapturingOrCountdown) return
        val newConfig = clampConfigToLens(_uiState.value.config, lens)
        stacker.clearDarkFrame()
        _uiState.update {
            it.copy(
                activeLens = lens,
                config = newConfig,
                hasDarkFrame = false,
                darkFrameInfo = "None"
            )
        }
        controller.openCamera(lens, newConfig)
    }

    fun selectMode(mode: ExposureMode) {
        if (_uiState.value.isCapturingOrCountdown) return
        val prevMode = _uiState.value.config.mode
        val lens = _uiState.value.activeLens
        val updated = _uiState.value.config.copy(mode = mode)
        _uiState.update { state ->
            val subNs = lens?.let { controller.computeEffectiveSubShutterNs(it, updated) } ?: 0L
            state.copy(
                config = updated,
                telemetry = state.telemetry.copy(effectiveSubShutterNs = subNs)
            )
        }
        if (lens != null) {
            // Reconfigure session cleanly when switching into or out of RAW_MAX (which uses RAW_SENSOR surface)
            if (prevMode == ExposureMode.RAW_MAX || mode == ExposureMode.RAW_MAX) {
                controller.openCamera(lens, updated)
            } else {
                controller.updatePreviewRequest(updated)
            }
        }
    }

    fun selectDurationSeconds(seconds: Int) {
        if (_uiState.value.isCapturingOrCountdown) return
        updateConfig { it.copy(targetDurationSeconds = seconds) }
    }

    fun toggleDial(dial: ActiveDial) {
        _uiState.update { state ->
            state.copy(activeDial = if (state.activeDial == dial) ActiveDial.NONE else dial)
        }
    }

    fun setAutoSubShutter(auto: Boolean) {
        updateConfig { it.copy(autoSubShutter = auto) }
    }

    fun setManualSubShutterNs(ns: Long) {
        val lens = _uiState.value.activeLens
        val clamped = if (lens != null) ns.coerceIn(lens.minExposureNs, lens.maxExposureNs) else ns
        updateConfig { it.copy(autoSubShutter = false, manualSubShutterNs = clamped) }
    }

    fun pushHardwareMaxShutter() {
        val lens = _uiState.value.activeLens ?: return
        updateConfig { it.copy(autoSubShutter = false, manualSubShutterNs = lens.maxExposureNs) }
        showBanner("Hardware shutter pushed to max: ${CameraFormatters.formatShutterNs(lens.maxExposureNs)}")
    }

    fun setAutoIso(auto: Boolean) {
        updateConfig { it.copy(autoIso = auto) }
    }

    fun setManualIso(iso: Int) {
        val lens = _uiState.value.activeLens
        val clamped = if (lens != null) iso.coerceIn(lens.minIso, lens.maxIso) else iso
        updateConfig { it.copy(autoIso = false, manualIso = clamped) }
    }

    fun setAutoFocus(auto: Boolean) {
        updateConfig { it.copy(autoFocus = auto) }
    }

    fun setManualFocusDiopters(diopters: Float) {
        val lens = _uiState.value.activeLens
        val maxD = lens?.minFocusDistanceDiopters ?: 10f
        updateConfig { it.copy(autoFocus = false, manualFocusDiopters = diopters.coerceIn(0f, maxD)) }
    }

    fun lockInfinityFocus() {
        updateConfig { it.copy(autoFocus = false, manualFocusDiopters = 0f) }
        showBanner("Focus locked to Infinity (∞)")
    }

    fun setWhiteBalancePreset(preset: WhiteBalancePreset) {
        updateConfig { it.copy(wbPreset = preset) }
    }

    fun setCustomKelvin(kelvin: Int) {
        updateConfig { it.copy(wbPreset = WhiteBalancePreset.CUSTOM, customKelvin = kelvin.coerceIn(2200, 9500)) }
    }

    fun setTrailNoiseGate(gate: Float) {
        updateConfig { it.copy(trailNoiseGate = gate.coerceIn(0.01f, 0.15f)) }
    }

    fun cycleSelfTimer() {
        val next = when (_uiState.value.config.selfTimerSeconds) {
            0 -> 3
            3 -> 5
            5 -> 10
            else -> 0
        }
        updateConfig { it.copy(selfTimerSeconds = next) }
        showBanner(if (next == 0) "Self-timer Off" else "Self-timer: ${next}s")
    }

    fun cycleGridOverlay() {
        val values = GridOverlay.entries
        val curIdx = values.indexOf(_uiState.value.config.gridOverlay)
        val next = values[(curIdx + 1) % values.size]
        updateConfig { it.copy(gridOverlay = next) }
    }

    fun updateSettings(transform: (CaptureConfig) -> CaptureConfig) {
        val prevTier = _uiState.value.config.resolutionTier
        updateConfig(transform)
        val newConfig = _uiState.value.config
        if (prevTier != newConfig.resolutionTier) {
            stacker.clearDarkFrame()
            _uiState.update { it.copy(hasDarkFrame = false, darkFrameInfo = "None") }
            _uiState.value.activeLens?.let { controller.openCamera(it, newConfig) }
        }
    }

    private fun updateConfig(transform: (CaptureConfig) -> CaptureConfig) {
        val lens = _uiState.value.activeLens
        val updated = transform(_uiState.value.config)
        val effectiveSub = lens?.let { controller.computeEffectiveSubShutterNs(it, updated) } ?: 0L
        _uiState.update { state ->
            state.copy(
                config = updated,
                telemetry = state.telemetry.copy(effectiveSubShutterNs = effectiveSub)
            )
        }
        controller.updatePreviewRequest(updated)
    }

    fun onViewfinderTap(normX: Float, normY: Float) {
        if (_uiState.value.isNightDimActive) {
            wakeFromNightDim()
            return
        }
        if (_uiState.value.isCapturingOrCountdown) return
        if (!_uiState.value.config.autoFocus) {
            // Switch back to AF if user taps to focus
            updateConfig { it.copy(autoFocus = true) }
        }
        controller.triggerTapToFocus(normX, normY)
        _uiState.update { it.copy(focusPointNorm = Pair(normX, normY)) }
        focusReticleJob?.cancel()
        focusReticleJob = viewModelScope.launch {
            delay(1300L)
            _uiState.update { it.copy(focusPointNorm = null) }
        }
    }

    fun wakeFromNightDim() {
        userWokeScreenMs.set(System.currentTimeMillis())
        _uiState.update { state ->
            val p = state.phase
            if (p is CapturePhase.Capturing && p.nightDimActive) {
                state.copy(phase = p.copy(nightDimActive = false))
            } else state
        }
    }

    fun toggleNightDimNow() {
        val p = _uiState.value.phase as? CapturePhase.Capturing ?: return
        if (p.nightDimActive) {
            wakeFromNightDim()
        } else {
            _uiState.update { it.copy(phase = p.copy(nightDimActive = true)) }
        }
    }

    // --- Shutter & Capture Execution ---

    fun onShutterPressed() {
        when (_uiState.value.phase) {
            is CapturePhase.Idle -> beginCaptureFlow()
            is CapturePhase.Countdown -> {
                timerJob?.cancel()
                _uiState.update { it.copy(phase = CapturePhase.Idle) }
                showBanner("Timer cancelled")
            }
            is CapturePhase.Capturing -> stopOrCancelCapture(saveIfFramesExist = true)
            is CapturePhase.CalibratingDarkFrame -> cancelDarkFrameCalibration()
            is CapturePhase.Finalizing -> Unit
        }
    }

    private fun beginCaptureFlow() {
        val lens = _uiState.value.activeLens
        if (lens == null) {
            showBanner("Camera not ready yet.")
            return
        }

        _uiState.update { it.copy(activeDial = ActiveDial.NONE) }
        val delaySec = _uiState.value.config.selfTimerSeconds
        if (delaySec > 0) {
            timerJob?.cancel()
            timerJob = viewModelScope.launch {
                for (rem in delaySec downTo 1) {
                    _uiState.update { it.copy(phase = CapturePhase.Countdown(rem)) }
                    vibrateTick()
                    delay(1000L)
                }
                executeActualCapture()
            }
        } else {
            executeActualCapture()
        }
    }

    private fun executeActualCapture() {
        val state = _uiState.value
        val lens = state.activeLens ?: return
        val config = state.config

        captureRotationDegrees = YuvConverter.computeOutputRotation(
            sensorOrientation = lens.sensorOrientation,
            deviceOrientationDegrees = sensorMonitor.snapshot.value.deviceOrientationDegrees,
            isFrontCamera = lens.lensFacing == CameraCharacteristics.LENS_FACING_FRONT
        )
        captureMirrorHorizontal = lens.lensFacing == CameraCharacteristics.LENS_FACING_FRONT

        vibrateStart()

        if (config.mode == ExposureMode.RAW_MAX && lens.supportsRawDng) {
            val subNs = controller.triggerSingleRawMaxShot(config)
            if (subNs <= 0L) return
            val targetMs = (subNs / 1_000_000L).coerceAtLeast(300L)
            captureStartMs = System.currentTimeMillis()
            timerJob?.cancel()
            timerJob = viewModelScope.launch {
                while (isActive) {
                    val elapsed = System.currentTimeMillis() - captureStartMs
                    _uiState.update {
                        it.copy(
                            phase = CapturePhase.Capturing(
                                mode = ExposureMode.RAW_MAX,
                                elapsedMs = elapsed,
                                targetMs = targetMs,
                                frameCount = 0,
                                totalIntegratedExposureSec = subNs / 1_000_000_000.0,
                                lastSubShutterSec = subNs / 1_000_000_000.0,
                                lastIso = config.manualIso,
                                noiseReductionGainDb = 0f,
                                nightDimActive = false
                            )
                        )
                    }
                    delay(100L)
                }
            }
            return
        }

        // Computational Multi-Minute Long Exposure Capture
        val capSize = state.captureSize
        stacker.startSession(
            frameWidth = capSize.width,
            frameHeight = capSize.height,
            exposureMode = config.mode,
            noiseGate = config.trailNoiseGate
        )
        integratedExposureNs.set(0L)
        lastPreviewRenderMs.set(0L)
        userWokeScreenMs.set(System.currentTimeMillis())
        isCalibratingDark.set(false)

        val effectiveSubNs = controller.startContinuousCapture(config)
        if (effectiveSubNs <= 0L) return

        captureStartMs = System.currentTimeMillis()
        val targetMs = if (config.targetDurationSeconds > 0) config.targetDurationSeconds * 1000L else 0L

        _uiState.update {
            it.copy(
                liveCompositeBitmap = null,
                phase = CapturePhase.Capturing(
                    mode = config.mode,
                    elapsedMs = 0L,
                    targetMs = targetMs,
                    frameCount = 0,
                    totalIntegratedExposureSec = 0.0,
                    lastSubShutterSec = effectiveSubNs / 1_000_000_000.0,
                    lastIso = it.telemetry.appliedIso.takeIf { v -> v > 0 } ?: config.manualIso,
                    noiseReductionGainDb = 0f,
                    nightDimActive = false
                )
            )
        }

        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (isActive) {
                delay(100L)
                val now = System.currentTimeMillis()
                val elapsed = now - captureStartMs
                val currentPhase = _uiState.value.phase as? CapturePhase.Capturing ?: break

                // Auto night-vision dim shield after 15s during >=30s or BULB shoots to protect OLED & reduce sensor heat
                val shouldAutoDim = config.nightVisionDimEnabled &&
                    (targetMs == 0L || targetMs >= 30_000L) &&
                    (now - userWokeScreenMs.get() >= 15_000L)

                _uiState.update { s ->
                    val cp = s.phase as? CapturePhase.Capturing ?: return@update s
                    s.copy(
                        phase = cp.copy(
                            elapsedMs = elapsed,
                            nightDimActive = cp.nightDimActive || shouldAutoDim
                        )
                    )
                }

                // Auto-stop once timed exposure target is reached (waiting for at least 1 frame if sub-shutter is long!)
                if (targetMs > 0L && elapsed >= targetMs && stacker.frameCount >= 1) {
                    stopOrCancelCapture(saveIfFramesExist = true)
                    break
                }
            }
        }
    }

    private suspend fun handleIncomingYuvSnapshot(
        snapshot: com.hypershutter.camera.engine.YuvPlaneSnapshot,
        exposureNs: Long,
        iso: Int
    ) {
        val state = _uiState.value
        val lens = state.activeLens
        val config = state.config
        val isLinearInput = config.linearToneCurve &&
            (lens?.supportsManualPostProcessing == true) &&
            config.mode != ExposureMode.RAW_MAX

        if (isCalibratingDark.get()) {
            val count = stacker.accumulateYuvFrame(
                snapshot = snapshot,
                subtractDarkFrame = false,
                isLinearInput = isLinearInput
            )
            val done = darkFramesCaptured.incrementAndGet()
            withContext(Dispatchers.Main) {
                _uiState.update {
                    it.copy(phase = CapturePhase.CalibratingDarkFrame(done, darkFramesTarget))
                }
            }
            if (done >= darkFramesTarget) {
                isCalibratingDark.set(false)
                controller.stopContinuousCapture()
                stacker.commitCurrentSessionAsDarkFrame()
                withContext(Dispatchers.Main) {
                    vibrateCompletion()
                    _uiState.update {
                        it.copy(
                            phase = CapturePhase.Idle,
                            hasDarkFrame = stacker.hasCalibratedDarkFrame,
                            darkFrameInfo = stacker.darkFrameResolutionText
                        )
                    }
                    showBanner("Thermal Dark Frame calibrated (${count} frames) — hot pixels will be subtracted!")
                }
            }
            return
        }

        if (_uiState.value.phase !is CapturePhase.Capturing) return

        val count = stacker.accumulateYuvFrame(
            snapshot = snapshot,
            subtractDarkFrame = config.useDarkFrameSubtraction && stacker.hasCalibratedDarkFrame,
            isLinearInput = isLinearInput
        )

        val actualExpNs = if (exposureNs > 0L) exposureNs else state.telemetry.effectiveSubShutterNs.coerceAtLeast(33_000_000L)
        val totalIntNs = integratedExposureNs.addAndGet(actualExpNs)
        val gainDb = CameraFormatters.computeNoiseReductionDb(count)

        val now = System.currentTimeMillis()
        val shouldRenderPreview = count == 1 || (now - lastPreviewRenderMs.get() >= 380L)
        var previewPair: Pair<Bitmap, FloatArray>? = null
        if (shouldRenderPreview) {
            lastPreviewRenderMs.set(now)
            val liveParams = DevelopParams(exposureEv = config.mode.defaultBoostEv)
            previewPair = stacker.renderPreviewAndHistogram(
                params = liveParams,
                maxDimension = 840,
                rotationDegrees = captureRotationDegrees,
                mirrorHorizontal = captureMirrorHorizontal
            )
        }

        withContext(Dispatchers.Main) {
            _uiState.update { s ->
                val cp = s.phase as? CapturePhase.Capturing ?: return@update s
                s.copy(
                    liveCompositeBitmap = previewPair?.first ?: s.liveCompositeBitmap,
                    liveHistogram = previewPair?.second ?: s.liveHistogram,
                    phase = cp.copy(
                        frameCount = count,
                        totalIntegratedExposureSec = totalIntNs / 1_000_000_000.0,
                        lastSubShutterSec = actualExpNs / 1_000_000_000.0,
                        lastIso = if (iso > 0) iso else cp.lastIso,
                        noiseReductionGainDb = gainDb
                    )
                )
            }
        }
    }

    fun stopOrCancelCapture(saveIfFramesExist: Boolean) {
        timerJob?.cancel()
        controller.stopContinuousCapture()

        val currentPhase = _uiState.value.phase
        val frames = stacker.frameCount
        if (!saveIfFramesExist || frames <= 0 || currentPhase !is CapturePhase.Capturing) {
            _uiState.update { it.copy(phase = CapturePhase.Idle, liveCompositeBitmap = null) }
            if (saveIfFramesExist && frames <= 0) {
                showBanner("Stopped before first frame completed.")
            }
            return
        }

        val state = _uiState.value
        val config = state.config
        val elapsedSec = ((System.currentTimeMillis() - captureStartMs) / 1000.0).coerceAtLeast(currentPhase.totalIntegratedExposureSec)
        val metadata = CaptureExifMetadata(
            mode = config.mode,
            totalExposureSec = elapsedSec,
            subShutterSec = currentPhase.lastSubShutterSec,
            frameCount = frames,
            iso = currentPhase.lastIso,
            lens = state.activeLens,
            usedDarkFrame = config.useDarkFrameSubtraction && stacker.hasCalibratedDarkFrame
        )
        pendingCaptureMetadata = metadata

        _uiState.update { it.copy(phase = CapturePhase.Finalizing) }

        viewModelScope.launch(Dispatchers.Default) {
            val initialParams = DevelopParams(
                exposureEv = config.mode.defaultBoostEv,
                blackPoint = if (config.mode == ExposureMode.ASTRO) 0.015f else 0.0f,
                highlightRollOff = 1.0f,
                saturation = 1.08f,
                removeHotPixels = true
            )

            // Render fast preview & before/after frame #1 for Develop Studio
            val previewPair = stacker.renderPreviewAndHistogram(
                params = initialParams,
                maxDimension = 1280,
                rotationDegrees = captureRotationDegrees,
                mirrorHorizontal = captureMirrorHorizontal
            )
            val firstFrameBmp = stacker.renderFirstFramePreview(
                rotationDegrees = captureRotationDegrees,
                mirrorHorizontal = captureMirrorHorizontal
            )

            var autoSavedUri: Uri? = null
            if (config.autoSaveOnComplete) {
                val fullBmp = stacker.renderFullResolutionBitmap(
                    params = initialParams,
                    rotationDegrees = captureRotationDegrees,
                    mirrorHorizontal = captureMirrorHorizontal
                )
                if (fullBmp != null) {
                    autoSavedUri = ExposureStorage.saveProcessedBitmap(
                        context = appContext,
                        bitmap = fullBmp,
                        format = config.outputFormat,
                        metadata = metadata
                    )
                    fullBmp.recycle()
                }
            }

            withContext(Dispatchers.Main) {
                vibrateCompletion()
                _uiState.update { s ->
                    s.copy(
                        phase = CapturePhase.Idle,
                        liveCompositeBitmap = null,
                        developSession = DevelopSessionState(
                            visible = true,
                            previewBitmap = previewPair?.first,
                            firstFrameBitmap = firstFrameBmp,
                            histogram = previewPair?.second ?: FloatArray(64),
                            params = initialParams,
                            metadata = metadata,
                            lastSavedUri = autoSavedUri,
                            isSaving = false
                        )
                    )
                }
                if (autoSavedUri != null) {
                    showBanner(
                        "Saved ${CameraFormatters.formatShutterSeconds(elapsedSec)} " +
                            "(${frames} frames) — tune in 32-bit Darkroom anytime!"
                    )
                    refreshGallery()
                }
            }
        }
    }

    // --- 32-Bit HDR Post-Capture Develop Studio ---

    fun updateDevelopParams(transform: (DevelopParams) -> DevelopParams) {
        val updated = transform(_uiState.value.developSession.params)
        _uiState.update { it.copy(developSession = it.developSession.copy(params = updated)) }

        developRenderJob?.cancel()
        developRenderJob = viewModelScope.launch(Dispatchers.Default) {
            delay(35L) // Smooth slider debounce
            val pair = stacker.renderPreviewAndHistogram(
                params = updated,
                maxDimension = 1280,
                rotationDegrees = captureRotationDegrees,
                mirrorHorizontal = captureMirrorHorizontal
            ) ?: return@launch
            withContext(Dispatchers.Main) {
                _uiState.update { s ->
                    s.copy(
                        developSession = s.developSession.copy(
                            previewBitmap = pair.first,
                            histogram = pair.second
                        )
                    )
                }
            }
        }
    }

    fun saveDevelopedPhoto() {
        val dev = _uiState.value.developSession
        val meta = dev.metadata ?: pendingCaptureMetadata ?: return
        if (dev.isSaving) return

        _uiState.update { it.copy(developSession = it.developSession.copy(isSaving = true)) }
        viewModelScope.launch(Dispatchers.Default) {
            val fullBmp = stacker.renderFullResolutionBitmap(
                params = dev.params,
                rotationDegrees = captureRotationDegrees,
                mirrorHorizontal = captureMirrorHorizontal
            )
            val savedUri = if (fullBmp != null) {
                val u = ExposureStorage.saveProcessedBitmap(
                    context = appContext,
                    bitmap = fullBmp,
                    format = _uiState.value.config.outputFormat,
                    metadata = meta
                )
                fullBmp.recycle()
                u
            } else null

            withContext(Dispatchers.Main) {
                _uiState.update { s ->
                    s.copy(
                        developSession = s.developSession.copy(
                            isSaving = false,
                            lastSavedUri = savedUri ?: s.developSession.lastSavedUri
                        )
                    )
                }
                if (savedUri != null) {
                    vibrateTick()
                    showBanner("Saved full-res developed exposure to Pictures/HyperShutter")
                    refreshGallery()
                } else {
                    showBanner("Could not save image. Check storage permission.")
                }
            }
        }
    }

    fun closeDevelopStudio() {
        _uiState.update { it.copy(developSession = DevelopSessionState(visible = false)) }
    }

    // --- Dark Frame Thermal Calibration ---

    fun openDarkFrameDialog() {
        if (_uiState.value.isCapturingOrCountdown) return
        _uiState.update { it.copy(showDarkFrameDialog = true) }
    }

    fun dismissDarkFrameDialog() {
        _uiState.update { it.copy(showDarkFrameDialog = false) }
    }

    fun startDarkFrameCalibration() {
        val state = _uiState.value
        val lens = state.activeLens ?: return
        _uiState.update { it.copy(showDarkFrameDialog = false) }

        val capSize = state.captureSize
        stacker.startSession(capSize.width, capSize.height, ExposureMode.SILKY)
        darkFramesCaptured.set(0)
        isCalibratingDark.set(true)

        // Cap calibration sub-shutter at 4s max so 3 frames finish in <= 12s while capturing thermal pattern
        val calConfig = state.config.copy(
            mode = ExposureMode.ASTRO,
            autoSubShutter = false,
            manualSubShutterNs = minOf(
                controller.computeEffectiveSubShutterNs(lens, state.config),
                4_000_000_000L
            )
        )

        _uiState.update {
            it.copy(phase = CapturePhase.CalibratingDarkFrame(0, darkFramesTarget))
        }
        controller.startContinuousCapture(calConfig)
    }

    fun cancelDarkFrameCalibration() {
        isCalibratingDark.set(false)
        controller.stopContinuousCapture()
        _uiState.update { it.copy(phase = CapturePhase.Idle) }
        showBanner("Dark frame calibration cancelled")
    }

    fun clearDarkFrame() {
        stacker.clearDarkFrame()
        _uiState.update { it.copy(hasDarkFrame = false, darkFrameInfo = "None", showDarkFrameDialog = false) }
        showBanner("Cleared thermal dark frame")
    }

    // --- Sheets & Gallery ---

    fun setShowLimitsSheet(show: Boolean) = _uiState.update { it.copy(showLimitsSheet = show) }
    fun setShowSettingsSheet(show: Boolean) = _uiState.update { it.copy(showSettingsSheet = show) }
    fun setShowCustomDurationDialog(show: Boolean) = _uiState.update { it.copy(showCustomDurationDialog = show) }

    fun openGallery() {
        refreshGallery()
        _uiState.update { it.copy(showGallery = true) }
    }

    fun closeGallery() {
        _uiState.update { it.copy(showGallery = false) }
    }

    fun refreshGallery() {
        viewModelScope.launch(Dispatchers.IO) {
            val photos = ExposureStorage.loadGalleryPhotos(appContext)
            withContext(Dispatchers.Main) {
                _uiState.update { it.copy(galleryPhotos = photos) }
            }
        }
    }

    fun deleteGalleryPhoto(photo: SavedPhoto) {
        viewModelScope.launch(Dispatchers.IO) {
            val ok = ExposureStorage.deletePhoto(appContext, photo.uri)
            if (ok) {
                val updated = ExposureStorage.loadGalleryPhotos(appContext)
                withContext(Dispatchers.Main) {
                    _uiState.update { it.copy(galleryPhotos = updated) }
                    showBanner("Deleted ${photo.displayName}")
                }
            }
        }
    }

    fun readPhotoExif(uri: Uri): Map<String, String> = ExposureStorage.readExifSummary(appContext, uri)

    fun showBanner(message: String) {
        _uiState.update { it.copy(statusBanner = message) }
        bannerJob?.cancel()
        bannerJob = viewModelScope.launch {
            delay(3600L)
            _uiState.update { it.copy(statusBanner = null) }
        }
    }

    private fun clampConfigToLens(config: CaptureConfig, lens: CameraLensInfo): CaptureConfig {
        return config.copy(
            manualSubShutterNs = config.manualSubShutterNs.coerceIn(lens.minExposureNs, lens.maxExposureNs),
            manualIso = config.manualIso.coerceIn(lens.minIso, lens.maxIso),
            manualFocusDiopters = config.manualFocusDiopters.coerceIn(0f, lens.minFocusDistanceDiopters)
        )
    }

    private fun vibrateTick() = vibrate(22L, 90)
    private fun vibrateStart() = vibrate(45L, 160)
    private fun vibrateCompletion() = vibrate(110L, 220)

    private fun vibrate(durationMs: Long, amplitude: Int) {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = appContext.getSystemService(android.content.Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(android.content.Context.VIBRATOR_SERVICE) as Vibrator
            }
            vibrator.vibrate(VibrationEffect.createOneShot(durationMs, amplitude.coerceIn(1, 255)))
        } catch (_: Exception) {
        }
    }
}
