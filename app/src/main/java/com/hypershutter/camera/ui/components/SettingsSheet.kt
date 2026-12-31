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
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hypershutter.camera.model.CaptureConfig
import com.hypershutter.camera.model.HardwareNoiseReductionMode
import com.hypershutter.camera.model.OutputFormat
import com.hypershutter.camera.model.ResolutionTier
import com.hypershutter.camera.ui.theme.HyperColors
import com.hypershutter.camera.ui.theme.MonoStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    config: CaptureConfig,
    hasDarkFrame: Boolean,
    darkFrameInfo: String,
    onUpdate: ((CaptureConfig) -> CaptureConfig) -> Unit,
    onOpenDarkFrameCal: () -> Unit,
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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column {
                Text(
                    text = "PRO HARDWARE OVERRIDES",
                    style = MonoStyle.copy(fontSize = 11.sp, letterSpacing = 1.5.sp, color = HyperColors.Amber, fontWeight = FontWeight.Bold)
                )
                Text(
                    text = "Sensor & Pipeline Settings",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = HyperColors.TextPrimary
                )
            }

            // Resolution Tier selector
            SectionLabel("STACKING RESOLUTION TIER")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ResolutionTier.entries.forEach { tier ->
                    val selected = config.resolutionTier == tier
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) HyperColors.AmberSoft else HyperColors.Obsidian)
                            .border(
                                1.dp,
                                if (selected) HyperColors.Amber else HyperColors.BorderHairline,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable { onUpdate { it.copy(resolutionTier = tier) } }
                            .padding(10.dp)
                    ) {
                        Text(
                            text = tier.label,
                            style = MonoStyle.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) HyperColors.Amber else HyperColors.TextPrimary
                            )
                        )
                    }
                }
            }

            // Output Format
            SectionLabel("OUTPUT FILE FORMAT")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutputFormat.entries.forEach { fmt ->
                    val selected = config.outputFormat == fmt
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) HyperColors.CyanSoft else HyperColors.Obsidian)
                            .border(
                                1.dp,
                                if (selected) HyperColors.Cyan else HyperColors.BorderHairline,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable { onUpdate { it.copy(outputFormat = fmt) } }
                            .padding(vertical = 10.dp)
                    ) {
                        Text(
                            text = fmt.label,
                            style = MonoStyle.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) HyperColors.Cyan else HyperColors.TextSecondary
                            )
                        )
                    }
                }
            }

            // Hardware Noise Reduction Mode
            SectionLabel("ISP NOISE REDUCTION (OFF KEEPS PINPOINT STARS)")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HardwareNoiseReductionMode.entries.forEach { nr ->
                    val selected = config.noiseReductionMode == nr
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) HyperColors.AmberSoft else HyperColors.Obsidian)
                            .border(
                                1.dp,
                                if (selected) HyperColors.Amber else HyperColors.BorderHairline,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable { onUpdate { it.copy(noiseReductionMode = nr) } }
                            .padding(vertical = 8.dp, horizontal = 6.dp)
                    ) {
                        Text(
                            text = nr.label,
                            style = MonoStyle.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) HyperColors.Amber else HyperColors.TextSecondary
                            )
                        )
                    }
                }
            }

            // Hardware & workflow switches
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(HyperColors.Obsidian)
                    .border(1.dp, HyperColors.BorderHairline, RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                SettingToggleRow(
                    title = "Lock OIS / EIS Off During Capture",
                    subtitle = "Essential on a tripod — stops floating lens drift during 1m+ shots",
                    checked = config.disableStabilizationOnCapture,
                    onCheckedChange = { v -> onUpdate { it.copy(disableStabilizationOnCapture = v) } }
                )
                SettingToggleRow(
                    title = "Hardware Hot-Pixel Correction",
                    subtitle = "Enables Camera2 HIGH_QUALITY thermal pixel suppression",
                    checked = config.hotPixelCorrection,
                    onCheckedChange = { v -> onUpdate { it.copy(hotPixelCorrection = v) } }
                )
                SettingToggleRow(
                    title = "Subtract Calibrated Dark Frame",
                    subtitle = if (hasDarkFrame) "Active ($darkFrameInfo) — tap below to recalibrate" else "No dark frame yet — removes sensor amp glow",
                    checked = config.useDarkFrameSubtraction,
                    onCheckedChange = { v -> onUpdate { it.copy(useDarkFrameSubtraction = v) } }
                )
                SettingToggleRow(
                    title = "Bypass ISP Tone Curve (Raw Linear)",
                    subtitle = "Experimental: requests linear 1:1 Camera2 tonemap during stacking",
                    checked = config.linearToneCurve,
                    onCheckedChange = { v -> onUpdate { it.copy(linearToneCurve = v) } }
                )
                SettingToggleRow(
                    title = "Night-Boost Framing Viewfinder",
                    subtitle = "Keeps viewfinder bright & fluid even with 8s–32s sub-exposures",
                    checked = config.liveBoostViewfinder,
                    onCheckedChange = { v -> onUpdate { it.copy(liveBoostViewfinder = v) } }
                )
                SettingToggleRow(
                    title = "Auto Night-Vision OLED Dim Shield",
                    subtitle = "Dims screen to astronomy red after 15s to curb battery & sensor heat",
                    checked = config.nightVisionDimEnabled,
                    onCheckedChange = { v -> onUpdate { it.copy(nightVisionDimEnabled = v) } }
                )
                SettingToggleRow(
                    title = "Auto-Save Full-Res on Complete",
                    subtitle = "Immediately writes to Pictures/HyperShutter before Darkroom opens",
                    checked = config.autoSaveOnComplete,
                    onCheckedChange = { v -> onUpdate { it.copy(autoSaveOnComplete = v) } }
                )
                SettingToggleRow(
                    title = "Tripod Spirit Horizon Level",
                    subtitle = "Live roll indicator in the center of the viewfinder",
                    checked = config.showHorizonLevel,
                    onCheckedChange = { v -> onUpdate { it.copy(showHorizonLevel = v) } }
                )
                SettingToggleRow(
                    title = "Live Exposure Histogram",
                    subtitle = "64-bin luminance curve during capture & Darkroom",
                    checked = config.showHistogram,
                    onCheckedChange = { v -> onUpdate { it.copy(showHistogram = v) } }
                )
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(HyperColors.CyanSoft)
                    .border(1.dp, HyperColors.Cyan, RoundedCornerShape(12.dp))
                    .clickable {
                        onDismiss()
                        onOpenDarkFrameCal()
                    }
                    .padding(vertical = 12.dp)
            ) {
                Text(
                    text = if (hasDarkFrame) "RECALIBRATE THERMAL DARK FRAME ($darkFrameInfo)" else "CALIBRATE THERMAL DARK FRAME",
                    style = MonoStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold, color = HyperColors.Cyan)
                )
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MonoStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, color = HyperColors.TextMuted)
    )
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = HyperColors.TextPrimary)
            Spacer(Modifier.height(2.dp))
            Text(text = subtitle, fontSize = 11.sp, lineHeight = 14.sp, color = HyperColors.TextSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = HyperColors.Obsidian,
                checkedTrackColor = HyperColors.Amber,
                uncheckedThumbColor = HyperColors.TextSecondary,
                uncheckedTrackColor = HyperColors.SurfaceElevated
            )
        )
    }
}
