package com.hypershutter.camera.ui

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.hypershutter.camera.model.CameraFormatters
import com.hypershutter.camera.model.CapturePhase
import com.hypershutter.camera.ui.components.CustomDurationDialog
import com.hypershutter.camera.ui.components.DarkFrameCalibrationDialog
import com.hypershutter.camera.ui.components.DevelopStudioScreen
import com.hypershutter.camera.ui.components.GalleryScreen
import com.hypershutter.camera.ui.components.LiveCaptureHud
import com.hypershutter.camera.ui.components.NightVisionDimShield
import com.hypershutter.camera.ui.components.ProControlDeck
import com.hypershutter.camera.ui.components.ProShutterButton
import com.hypershutter.camera.ui.components.SensorLimitsSheet
import com.hypershutter.camera.ui.components.SettingsSheet
import com.hypershutter.camera.ui.components.ViewfinderGuidesOverlay
import com.hypershutter.camera.ui.components.decodeSampledBitmapFromUri
import com.hypershutter.camera.ui.theme.HyperColors
import com.hypershutter.camera.ui.theme.MonoStyle
import com.hypershutter.camera.viewmodel.CameraUiState
import com.hypershutter.camera.viewmodel.CameraViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun CameraPermissionScreen(onRequestPermissions: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(HyperColors.Obsidian)
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(HyperColors.AmberSoft)
                    .border(1.5.dp, HyperColors.Amber, CircleShape)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CameraAlt,
                    contentDescription = null,
                    tint = HyperColors.Amber,
                    modifier = Modifier.size(34.dp)
                )
            }
            Text(
                text = "HYPERSHUTTER",
                style = MonoStyle.copy(fontSize = 20.sp, letterSpacing = 3.sp, fontWeight = FontWeight.Bold, color = HyperColors.TextPrimary)
            )
            Text(
                text = "Extended Long Exposure Camera · 1m – 30m+ & BULB",
                style = MonoStyle.copy(fontSize = 11.sp, color = HyperColors.Amber),
                textAlign = TextAlign.Center
            )
            Text(
                text = "HyperShutter needs Camera access to inspect your sensor's Camera2 hardware shutter/ISO limits and capture multi-minute 32-bit long exposures.",
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = HyperColors.TextSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = onRequestPermissions,
                colors = ButtonDefaults.buttonColors(
                    containerColor = HyperColors.Amber,
                    contentColor = HyperColors.Obsidian
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(
                    text = "UNLOCK CAMERA HARDWARE",
                    style = MonoStyle.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
fun CameraMainScreen(
    state: CameraUiState,
    viewModel: CameraViewModel
) {
    // Full-screen Develop Studio overlay
    if (state.developSession.visible) {
        DevelopStudioScreen(
            session = state.developSession,
            onUpdateParams = viewModel::updateDevelopParams,
            onSaveFullRes = viewModel::saveDevelopedPhoto,
            onClose = viewModel::closeDevelopStudio
        )
        return
    }

    // Full-screen Gallery overlay
    if (state.showGallery) {
        GalleryScreen(
            photos = state.galleryPhotos,
            onReadExif = viewModel::readPhotoExif,
            onDelete = viewModel::deleteGalleryPhoto,
            onClose = viewModel::closeGallery
        )
        return
    }

    // Night-vision OLED blackout shield during long multi-minute shoots
    val activeCapturing = state.phase as? CapturePhase.Capturing
    if (activeCapturing != null && activeCapturing.nightDimActive) {
        NightVisionDimShield(
            phase = activeCapturing,
            batteryTempC = state.telemetry.batteryTempC,
            onWake = viewModel::wakeFromNightDim,
            onStopCapture = { viewModel.stopOrCancelCapture(saveIfFramesExist = true) }
        )
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(HyperColors.Obsidian)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Pro Telemetry & Quick Tools Bar
            TopTelemetryBar(
                state = state,
                onCycleTimer = viewModel::cycleSelfTimer,
                onCycleGrid = viewModel::cycleGridOverlay,
                onOpenDarkFrame = viewModel::openDarkFrameDialog,
                onOpenLimits = { viewModel.setShowLimitsSheet(true) },
                onOpenSettings = { viewModel.setShowSettingsSheet(true) }
            )

            // Center Full-Sensor Viewfinder
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                val sensorOrient = state.activeLens?.sensorOrientation ?: 90
                val pw = state.previewSize.width.coerceAtLeast(1)
                val ph = state.previewSize.height.coerceAtLeast(1)
                val visualAspect = if (sensorOrient == 90 || sensorOrient == 270) {
                    ph.toFloat() / pw.toFloat()
                } else {
                    pw.toFloat() / ph.toFloat()
                }.coerceIn(0.5f, 1.8f)

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(visualAspect)
                        .clip(RoundedCornerShape(4.dp))
                        .pointerInput(state.isCapturingOrCountdown) {
                            detectTapGestures { offset ->
                                if (size.width > 0 && size.height > 0) {
                                    viewModel.onViewfinderTap(
                                        normX = (offset.x / size.width.toFloat()).coerceIn(0f, 1f),
                                        normY = (offset.y / size.height.toFloat()).coerceIn(0f, 1f)
                                    )
                                }
                            }
                        }
                ) {
                    // Live Camera2 TextureView
                    AndroidView(
                        factory = { ctx ->
                            TextureView(ctx).apply {
                                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                                        viewModel.onPreviewSurfaceAvailable(surface)
                                    }

                                    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit

                                    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                                        viewModel.onPreviewSurfaceDestroyed()
                                        return true
                                    }

                                    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    // Progressive Live Long-Exposure Composite Preview (watch stars/trails/water build live!)
                    if (state.liveCompositeBitmap != null && state.phase is CapturePhase.Capturing) {
                        Image(
                            bitmap = state.liveCompositeBitmap.asImageBitmap(),
                            contentDescription = "Live Stacked Exposure Preview",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // Framing Grids, Live Spirit Level & Tap-to-Focus Reticle
                    if (state.phase is CapturePhase.Idle) {
                        ViewfinderGuidesOverlay(
                            gridOverlay = state.config.gridOverlay,
                            showHorizonLevel = state.config.showHorizonLevel,
                            rollDegrees = state.telemetry.rollDegrees,
                            focusPointNorm = state.focusPointNorm
                        )
                    }
                }

                // Multi-Lens Selector Floating Pill (Bottom-Center of Viewfinder when Idle)
                if (state.phase is CapturePhase.Idle && state.lenses.size > 1) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 10.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(HyperColors.GlassPanel)
                            .border(0.75.dp, HyperColors.BorderHairline, RoundedCornerShape(20.dp))
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        state.lenses.forEach { lens ->
                            val selected = lens.cameraId == state.activeLens?.cameraId
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (selected) HyperColors.Amber else Color.Transparent)
                                    .clickable { viewModel.selectLens(lens) }
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = lens.displayLabel,
                                    style = MonoStyle.copy(
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (selected) HyperColors.Obsidian else HyperColors.TextSecondary
                                    )
                                )
                            }
                        }
                    }
                }

                // Active Capture Telemetry HUD Overlay
                if (activeCapturing != null) {
                    LiveCaptureHud(
                        phase = activeCapturing,
                        histogram = state.liveHistogram,
                        showHistogram = state.config.showHistogram,
                        batteryTempC = state.telemetry.batteryTempC,
                        onToggleNightDim = viewModel::toggleNightDimNow,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 10.dp)
                    )
                }

                // Dark Frame Calibration Status Banner
                val darkPhase = state.phase as? CapturePhase.CalibratingDarkFrame
                if (darkPhase != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 14.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(HyperColors.GlassPanel)
                            .border(1.dp, HyperColors.Cyan, RoundedCornerShape(12.dp))
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = "KEEP LENS COVERED · DARK FRAME ${darkPhase.capturedFrames}/${darkPhase.targetFrames}",
                            style = MonoStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold, color = HyperColors.Cyan)
                        )
                    }
                }

                // Finalizing Indicator
                if (state.phase is CapturePhase.Finalizing) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .clip(RoundedCornerShape(14.dp))
                            .background(HyperColors.GlassPanel)
                            .border(1.dp, HyperColors.Amber, RoundedCornerShape(14.dp))
                            .padding(horizontal = 20.dp, vertical = 14.dp)
                    ) {
                        Text(
                            text = "DEVELOPING 32-BIT LINEAR STACK...",
                            style = MonoStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold, color = HyperColors.Amber)
                        )
                    }
                }

                // Transient Status Toast Banner
                state.statusBanner?.let { msg ->
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = if (activeCapturing != null) 104.dp else 10.dp, start = 16.dp, end = 16.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(HyperColors.GlassPanel)
                            .border(0.75.dp, HyperColors.Amber.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = msg,
                            style = MonoStyle.copy(fontSize = 11.sp, color = HyperColors.TextPrimary),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            // Bottom Pro Manual Control Deck
            ProControlDeck(
                lens = state.activeLens,
                config = state.config,
                telemetry = state.telemetry,
                activeDial = state.activeDial,
                isBusy = state.isCapturingOrCountdown,
                onSelectMode = viewModel::selectMode,
                onSelectDuration = viewModel::selectDurationSeconds,
                onOpenCustomDuration = { viewModel.setShowCustomDurationDialog(true) },
                onToggleDial = viewModel::toggleDial,
                onSetAutoSubShutter = viewModel::setAutoSubShutter,
                onSetManualSubShutterNs = viewModel::setManualSubShutterNs,
                onPushMaxShutter = viewModel::pushHardwareMaxShutter,
                onSetAutoIso = viewModel::setAutoIso,
                onSetManualIso = viewModel::setManualIso,
                onSetAutoFocus = viewModel::setAutoFocus,
                onSetManualFocus = viewModel::setManualFocusDiopters,
                onLockInfinity = viewModel::lockInfinityFocus,
                onSetWbPreset = viewModel::setWhiteBalancePreset,
                onSetCustomKelvin = viewModel::setCustomKelvin,
                onSetTrailNoiseGate = viewModel::setTrailNoiseGate
            )

            // Bottom Shutter Action Dock
            BottomShutterDock(
                state = state,
                onOpenGallery = viewModel::openGallery,
                onShutterClick = viewModel::onShutterPressed,
                onOpenLimits = { viewModel.setShowLimitsSheet(true) }
            )
        }
    }

    // Bottom Sheets & Dialogs
    if (state.showLimitsSheet) {
        SensorLimitsSheet(
            lens = state.activeLens,
            allLenses = state.lenses,
            telemetry = state.telemetry,
            onSelectLens = viewModel::selectLens,
            onPushHardwareMax = viewModel::pushHardwareMaxShutter,
            onDismiss = { viewModel.setShowLimitsSheet(false) }
        )
    }

    if (state.showSettingsSheet) {
        SettingsSheet(
            config = state.config,
            hasDarkFrame = state.hasDarkFrame,
            darkFrameInfo = state.darkFrameInfo,
            onUpdate = viewModel::updateSettings,
            onOpenDarkFrameCal = viewModel::openDarkFrameDialog,
            onDismiss = { viewModel.setShowSettingsSheet(false) }
        )
    }

    if (state.showDarkFrameDialog) {
        DarkFrameCalibrationDialog(
            hasDarkFrame = state.hasDarkFrame,
            darkFrameInfo = state.darkFrameInfo,
            onStartCalibration = viewModel::startDarkFrameCalibration,
            onClearDarkFrame = viewModel::clearDarkFrame,
            onDismiss = viewModel::dismissDarkFrameDialog
        )
    }

    if (state.showCustomDurationDialog) {
        CustomDurationDialog(
            initialSeconds = state.config.targetDurationSeconds,
            onConfirmSeconds = viewModel::selectDurationSeconds,
            onDismiss = { viewModel.setShowCustomDurationDialog(false) }
        )
    }
}

@Composable
private fun TopTelemetryBar(
    state: CameraUiState,
    onCycleTimer: () -> Unit,
    onCycleGrid: () -> Unit,
    onOpenDarkFrame: () -> Unit,
    onOpenLimits: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(HyperColors.Obsidian)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left: Live Sensor Readout Pill (tapping opens Sensor Limits Inspector!)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(HyperColors.SurfaceDark)
                .border(0.75.dp, HyperColors.BorderHairline, RoundedCornerShape(10.dp))
                .clickable(onClick = onOpenLimits)
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Bolt,
                contentDescription = "Sensor Limits",
                tint = HyperColors.Amber,
                modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(4.dp))
            val hwMaxText = state.activeLens?.let { CameraFormatters.formatShutterNs(it.maxExposureNs) } ?: "--"
            val tempText = if (state.telemetry.batteryTempC > 0f) {
                " · ${String.format("%.0f", state.telemetry.batteryTempC)}°C"
            } else ""
            Text(
                text = "MAX $hwMaxText$tempText",
                style = MonoStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold, color = HyperColors.TextPrimary)
            )
        }

        // Right: Quick Field Utility Chips
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Self-Timer
            TopToolChip(
                active = state.config.selfTimerSeconds > 0,
                activeColor = HyperColors.Amber,
                onClick = onCycleTimer
            ) {
                Icon(
                    Icons.Rounded.Timer,
                    contentDescription = "Self Timer",
                    tint = if (state.config.selfTimerSeconds > 0) HyperColors.Amber else HyperColors.TextSecondary,
                    modifier = Modifier.size(14.dp)
                )
                if (state.config.selfTimerSeconds > 0) {
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = "${state.config.selfTimerSeconds}s",
                        style = MonoStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold, color = HyperColors.Amber)
                    )
                }
            }

            // Grid overlay
            TopToolChip(
                active = state.config.gridOverlay.ordinal > 0,
                activeColor = HyperColors.Cyan,
                onClick = onCycleGrid
            ) {
                Icon(
                    Icons.Rounded.GridOn,
                    contentDescription = "Grid",
                    tint = if (state.config.gridOverlay.ordinal > 0) HyperColors.Cyan else HyperColors.TextSecondary,
                    modifier = Modifier.size(14.dp)
                )
            }

            // Thermal Dark Frame Calibration
            TopToolChip(
                active = state.hasDarkFrame,
                activeColor = HyperColors.Emerald,
                onClick = onOpenDarkFrame
            ) {
                Icon(
                    Icons.Rounded.Contrast,
                    contentDescription = "Dark Frame Calibration",
                    tint = if (state.hasDarkFrame) HyperColors.Emerald else HyperColors.TextSecondary,
                    modifier = Modifier.size(14.dp)
                )
                if (state.hasDarkFrame) {
                    Spacer(Modifier.width(3.dp))
                    Text("DF", style = MonoStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold, color = HyperColors.Emerald))
                }
            }

            // Settings
            TopToolChip(active = false, activeColor = HyperColors.Amber, onClick = onOpenSettings) {
                Icon(
                    Icons.Rounded.Settings,
                    contentDescription = "Settings",
                    tint = HyperColors.TextPrimary,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

@Composable
private fun TopToolChip(
    active: Boolean,
    activeColor: Color,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (active) activeColor.copy(alpha = 0.16f) else HyperColors.SurfaceDark)
            .border(0.75.dp, if (active) activeColor else HyperColors.BorderHairline, RoundedCornerShape(9.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        content()
    }
}

@Composable
private fun BottomShutterDock(
    state: CameraUiState,
    onOpenGallery: () -> Unit,
    onShutterClick: () -> Unit,
    onOpenLimits: () -> Unit
) {
    val context = LocalContext.current
    val latestPhoto = state.galleryPhotos.firstOrNull()
    var thumbBitmap by remember(latestPhoto?.uri) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(latestPhoto?.uri) {
        thumbBitmap = if (latestPhoto != null) {
            withContext(Dispatchers.IO) { decodeSampledBitmapFromUri(context, latestPhoto.uri, 160) }
        } else null
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(HyperColors.Obsidian)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left: Latest Capture Thumbnail -> Opens In-App Gallery
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(HyperColors.SurfaceDark)
                .border(1.dp, HyperColors.BorderHairline, RoundedCornerShape(12.dp))
                .clickable(enabled = !state.isCapturingOrCountdown, onClick = onOpenGallery)
        ) {
            if (thumbBitmap != null) {
                Image(
                    bitmap = thumbBitmap!!.asImageBitmap(),
                    contentDescription = "Gallery",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.PhotoLibrary,
                    contentDescription = "Gallery",
                    tint = HyperColors.TextSecondary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        // Center: Precision Dual-Ring Mechanical Shutter Button
        ProShutterButton(
            phase = state.phase,
            mode = state.config.mode,
            isBulb = state.config.isBulb,
            onClick = onShutterClick
        )

        // Right: Active Exposure Mode / Limits Summary Pill
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(HyperColors.SurfaceDark)
                .border(1.dp, HyperColors.BorderHairline, RoundedCornerShape(12.dp))
                .clickable(enabled = !state.isCapturingOrCountdown, onClick = onOpenLimits)
                .padding(4.dp)
        ) {
            Text(
                text = if (state.config.mode == com.hypershutter.camera.model.ExposureMode.RAW_MAX) {
                    "RAW"
                } else {
                    CameraFormatters.formatDurationShort(state.config.targetDurationSeconds)
                },
                maxLines = 1,
                style = MonoStyle.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (state.config.isBulb) HyperColors.Crimson else HyperColors.Amber
                )
            )
            Text(
                text = state.activeLens?.displayLabel ?: "1×",
                style = MonoStyle.copy(fontSize = 9.sp, color = HyperColors.TextSecondary)
            )
        }
    }
}
