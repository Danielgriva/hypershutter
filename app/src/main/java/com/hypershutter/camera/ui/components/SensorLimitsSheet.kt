package com.hypershutter.camera.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hypershutter.camera.model.CameraFormatters
import com.hypershutter.camera.model.CameraLensInfo
import com.hypershutter.camera.model.LiveTelemetry
import com.hypershutter.camera.ui.theme.HyperColors
import com.hypershutter.camera.ui.theme.MonoStyle
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SensorLimitsSheet(
    lens: CameraLensInfo?,
    allLenses: List<CameraLensInfo>,
    telemetry: LiveTelemetry,
    onSelectLens: (CameraLensInfo) -> Unit,
    onPushHardwareMax: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = HyperColors.SurfaceDark,
        contentColor = HyperColors.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "SENSOR LIMITS INSPECTOR",
                        style = MonoStyle.copy(fontSize = 11.sp, letterSpacing = 1.5.sp, color = HyperColors.Amber, fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "Camera2 Hardware Diagnostics",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = HyperColors.TextPrimary
                    )
                }
                if (lens != null && lens.supportsManualSensor) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(HyperColors.Crimson.copy(alpha = 0.2f))
                            .border(1.dp, HyperColors.Crimson, RoundedCornerShape(10.dp))
                            .clickable {
                                onPushHardwareMax()
                                onDismiss()
                            }
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = "PUSH MAX ${CameraFormatters.formatShutterNs(lens.maxExposureNs)}",
                            style = MonoStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold, color = HyperColors.Crimson)
                        )
                    }
                }
            }

            // Lens tabs
            if (allLenses.size > 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    allLenses.forEach { item ->
                        val selected = item.cameraId == lens?.cameraId
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) HyperColors.AmberSoft else HyperColors.SurfaceElevated)
                                .border(
                                    1.dp,
                                    if (selected) HyperColors.Amber else HyperColors.BorderHairline,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable { onSelectLens(item) }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "${item.displayLabel} (ID ${item.cameraId})",
                                style = MonoStyle.copy(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) HyperColors.Amber else HyperColors.TextSecondary
                                )
                            )
                        }
                    }
                }
            }

            if (lens == null) {
                Text("No active camera sensor detected.", color = HyperColors.TextSecondary)
                return@Column
            }

            // Capability badges
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CapabilityBadge(
                    title = "MANUAL HAL",
                    supported = lens.supportsManualSensor,
                    modifier = Modifier.weight(1f)
                )
                CapabilityBadge(
                    title = "16-BIT RAW DNG",
                    supported = lens.supportsRawDng,
                    modifier = Modifier.weight(1f)
                )
                CapabilityBadge(
                    title = "MANUAL FOCUS",
                    supported = lens.supportsManualFocus,
                    modifier = Modifier.weight(1f)
                )
            }

            // Detailed spec card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(HyperColors.Obsidian)
                    .border(1.dp, HyperColors.BorderHairline, RoundedCornerShape(12.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SpecRow("Hardware Level", lens.hardwareLevelLabel, HyperColors.Cyan)
                SpecRow(
                    "Native Single-Frame Shutter",
                    "${CameraFormatters.formatShutterNs(lens.minExposureNs)} → ${CameraFormatters.formatShutterNs(lens.maxExposureNs)}",
                    HyperColors.Amber
                )
                SpecRow(
                    "Extended Computational Range",
                    "10s → 30m+ / BULB ∞ (32-bit Linear Stack)",
                    HyperColors.Emerald
                )
                SpecRow(
                    "ISO Sensitivity Range",
                    "ISO ${lens.minIso} → ${lens.maxIso} (Analog Cap: ${lens.maxAnalogIso})",
                    HyperColors.TextPrimary
                )
                SpecRow(
                    "Optics",
                    String.format(Locale.US, "f/%.2f · %.2f mm focal length", lens.apertureF, lens.focalLengthMm),
                    HyperColors.TextPrimary
                )
                SpecRow(
                    "Sensor Physical Die",
                    String.format(
                        Locale.US,
                        "%.2f × %.2f mm · %d×%d (%.1f MP)",
                        lens.sensorWidthMm,
                        lens.sensorHeightMm,
                        lens.pixelArrayWidth,
                        lens.pixelArrayHeight,
                        lens.megapixels
                    ),
                    HyperColors.TextPrimary
                )
                SpecRow(
                    "Active Stacking Resolution",
                    telemetry.captureResolutionText.ifBlank { "Auto" },
                    HyperColors.Cyan
                )
                SpecRow(
                    "OIS Hardware",
                    if (lens.supportsOis) "Present (Auto-Disabled on Tripod Capture)" else "Electronic / Fixed",
                    HyperColors.TextSecondary
                )
                SpecRow(
                    "Live Battery & Thermal",
                    String.format(Locale.US, "%.1f°C · %d%% Battery", telemetry.batteryTempC, telemetry.batteryPercent),
                    if (telemetry.batteryTempC >= 42f) HyperColors.Crimson else HyperColors.Emerald
                )
            }

            Text(
                text = "How HyperShutter pushes past your phone's ${CameraFormatters.formatShutterNs(lens.maxExposureNs)} hardware ceiling: " +
                    "it drives your sensor via Camera2 TEMPLATE_STILL_CAPTURE up to its native shutter maximum, disables HAL noise-smearing and tripod-drifting OIS, " +
                    "and continuously integrates full-resolution linear photons in 32-bit floating-point buffers for 1 minute, 5 minutes, 30 minutes, or unlimited BULB.",
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = HyperColors.TextSecondary
            )
        }
    }
}

@Composable
private fun CapabilityBadge(
    title: String,
    supported: Boolean,
    modifier: Modifier = Modifier
) {
    val color = if (supported) HyperColors.Emerald else HyperColors.TextMuted
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = 0.12f))
            .border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
            .padding(vertical = 8.dp, horizontal = 6.dp)
    ) {
        Text(
            text = title,
            style = MonoStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold, color = color)
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = if (supported) "UNLOCKED" else "FALLBACK",
            style = MonoStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold, color = color)
        )
    }
}

@Composable
private fun SpecRow(label: String, value: String, valueColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = HyperColors.TextSecondary,
            modifier = Modifier.weight(0.46f)
        )
        Text(
            text = value,
            style = MonoStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = valueColor),
            modifier = Modifier.weight(0.54f)
        )
    }
}
