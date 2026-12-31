package com.hypershutter.camera.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hypershutter.camera.model.ActiveDial
import com.hypershutter.camera.model.CameraFormatters
import com.hypershutter.camera.model.CameraLensInfo
import com.hypershutter.camera.model.CaptureConfig
import com.hypershutter.camera.model.DurationPreset
import com.hypershutter.camera.model.ExposureMode
import com.hypershutter.camera.model.LiveTelemetry
import com.hypershutter.camera.model.WhiteBalancePreset
import com.hypershutter.camera.ui.theme.HyperColors
import com.hypershutter.camera.ui.theme.MonoStyle
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * Tactile Pro Camera manual control deck:
 * - Capture Mode rail (SILKY / ASTRO / TRAILS / MOTION / RAW MAX)
 * - Extended Exposure Duration rail (10s .. 1m .. 30m + BULB ∞ + Custom)
 * - Pro Manual Dials (Sub-Shutter, ISO, Focus + ∞ Lock, White Balance Kelvin, Trail Gate)
 */
@Composable
fun ProControlDeck(
    lens: CameraLensInfo?,
    config: CaptureConfig,
    telemetry: LiveTelemetry,
    activeDial: ActiveDial,
    isBusy: Boolean,
    onSelectMode: (ExposureMode) -> Unit,
    onSelectDuration: (Int) -> Unit,
    onOpenCustomDuration: () -> Unit,
    onToggleDial: (ActiveDial) -> Unit,
    onSetAutoSubShutter: (Boolean) -> Unit,
    onSetManualSubShutterNs: (Long) -> Unit,
    onPushMaxShutter: () -> Unit,
    onSetAutoIso: (Boolean) -> Unit,
    onSetManualIso: (Int) -> Unit,
    onSetAutoFocus: (Boolean) -> Unit,
    onSetManualFocus: (Float) -> Unit,
    onLockInfinity: () -> Unit,
    onSetWbPreset: (WhiteBalancePreset) -> Unit,
    onSetCustomKelvin: (Int) -> Unit,
    onSetTrailNoiseGate: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(HyperColors.Obsidian.copy(alpha = 0.90f))
            .padding(top = 8.dp, bottom = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Active Dial Slider Drawer
        if (activeDial != ActiveDial.NONE && !isBusy && lens != null) {
            ActiveDialDrawer(
                dial = activeDial,
                lens = lens,
                config = config,
                telemetry = telemetry,
                onSetAutoSubShutter = onSetAutoSubShutter,
                onSetManualSubShutterNs = onSetManualSubShutterNs,
                onPushMaxShutter = onPushMaxShutter,
                onSetAutoIso = onSetAutoIso,
                onSetManualIso = onSetManualIso,
                onSetAutoFocus = onSetAutoFocus,
                onSetManualFocus = onSetManualFocus,
                onLockInfinity = onLockInfinity,
                onSetWbPreset = onSetWbPreset,
                onSetCustomKelvin = onSetCustomKelvin,
                onSetTrailNoiseGate = onSetTrailNoiseGate
            )
            Spacer(Modifier.height(6.dp))
        }

        // Pro Manual Readout Pills Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val subText = if (config.autoSubShutter) {
                "A ${CameraFormatters.formatShutterNs(telemetry.effectiveSubShutterNs)}"
            } else {
                CameraFormatters.formatShutterNs(config.manualSubShutterNs)
            }
            DialPill(
                label = "SUB",
                value = subText,
                selected = activeDial == ActiveDial.SHUTTER,
                accent = if (!config.autoSubShutter) HyperColors.Amber else HyperColors.Cyan,
                enabled = !isBusy,
                onClick = { onToggleDial(ActiveDial.SHUTTER) },
                modifier = Modifier.weight(1f)
            )

            val isoText = if (config.autoIso) "AUTO" else "${config.manualIso}"
            DialPill(
                label = "ISO",
                value = isoText,
                selected = activeDial == ActiveDial.ISO,
                accent = if (!config.autoIso) HyperColors.Amber else HyperColors.Cyan,
                enabled = !isBusy,
                onClick = { onToggleDial(ActiveDial.ISO) },
                modifier = Modifier.weight(1f)
            )

            val focusText = if (config.autoFocus) {
                "AF"
            } else {
                CameraFormatters.formatFocusDiopters(
                    config.manualFocusDiopters,
                    lens?.minFocusDistanceDiopters ?: 10f
                )
            }
            DialPill(
                label = "FOCUS",
                value = focusText,
                selected = activeDial == ActiveDial.FOCUS,
                accent = if (!config.autoFocus) HyperColors.Amber else HyperColors.Cyan,
                enabled = !isBusy,
                onClick = { onToggleDial(ActiveDial.FOCUS) },
                modifier = Modifier.weight(1f)
            )

            val wbText = if (config.wbPreset == WhiteBalancePreset.CUSTOM) {
                "${config.customKelvin}K"
            } else {
                config.wbPreset.label
            }
            DialPill(
                label = "WB",
                value = wbText,
                selected = activeDial == ActiveDial.WHITE_BALANCE,
                accent = if (config.wbPreset != WhiteBalancePreset.AUTO) HyperColors.Amber else HyperColors.Cyan,
                enabled = !isBusy,
                onClick = { onToggleDial(ActiveDial.WHITE_BALANCE) },
                modifier = Modifier.weight(1f)
            )

            if (config.mode == ExposureMode.TRAILS) {
                DialPill(
                    label = "GATE",
                    value = "${(config.trailNoiseGate * 1000).roundToInt()}",
                    selected = activeDial == ActiveDial.GAIN,
                    accent = HyperColors.Amber,
                    enabled = !isBusy,
                    onClick = { onToggleDial(ActiveDial.GAIN) },
                    modifier = Modifier.weight(0.9f)
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // Extended Exposure Duration Rail (10s .. 1m .. 30m .. BULB)
        if (config.mode != ExposureMode.RAW_MAX) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "EXP",
                    style = MonoStyle.copy(fontSize = 10.sp, color = HyperColors.TextMuted, fontWeight = FontWeight.Bold),
                    modifier = Modifier.padding(end = 2.dp)
                )
                val isPresetMatched = DurationPreset.ALL.any { it.durationSeconds == config.targetDurationSeconds }
                DurationPreset.ALL.forEach { preset ->
                    val selected = config.targetDurationSeconds == preset.durationSeconds
                    val activeColor = if (preset.isBulb) HyperColors.Crimson else HyperColors.Amber
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) activeColor.copy(alpha = 0.22f) else HyperColors.SurfaceDark)
                            .border(
                                width = if (selected) 1.dp else 0.75.dp,
                                color = if (selected) activeColor else HyperColors.BorderHairline,
                                shape = RoundedCornerShape(8.dp)
                            )
                            .clickable(enabled = !isBusy) { onSelectDuration(preset.durationSeconds) }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = preset.label,
                            style = MonoStyle.copy(
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) activeColor else HyperColors.TextSecondary
                            )
                        )
                    }
                }
                // Custom duration chip
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (!isPresetMatched) HyperColors.AmberSoft else HyperColors.SurfaceDark)
                        .border(
                            width = if (!isPresetMatched) 1.dp else 0.75.dp,
                            color = if (!isPresetMatched) HyperColors.Amber else HyperColors.BorderHairline,
                            shape = RoundedCornerShape(8.dp)
                        )
                        .clickable(enabled = !isBusy, onClick = onOpenCustomDuration)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = if (!isPresetMatched) CameraFormatters.formatDurationShort(config.targetDurationSeconds) else "Custom",
                        style = MonoStyle.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (!isPresetMatched) HyperColors.Amber else HyperColors.TextSecondary
                        )
                    )
                }
            }
        } else {
            val rawInfo = if (lens?.supportsRawDng == true) {
                "HARDWARE SINGLE-SHOT · MAX ${CameraFormatters.formatShutterNs(lens.maxExposureNs)} · 16-BIT DNG + JPEG"
            } else {
                "HARDWARE SINGLE-SHOT · MAX ${CameraFormatters.formatShutterNs(lens?.maxExposureNs ?: 0L)} (RAW UNAVAILABLE ON THIS LENS)"
            }
            Text(
                text = rawInfo,
                style = MonoStyle.copy(fontSize = 10.sp, color = HyperColors.Cyan, fontWeight = FontWeight.SemiBold),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }

        Spacer(Modifier.height(8.dp))

        // Capture Mode Selector Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ExposureMode.entries.forEach { mode ->
                val selected = config.mode == mode
                val color = if (mode == ExposureMode.RAW_MAX) HyperColors.Cyan else HyperColors.Amber
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = !isBusy) { onSelectMode(mode) }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = mode.shortLabel,
                        style = MonoStyle.copy(
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            letterSpacing = 0.8.sp,
                            color = if (selected) color else HyperColors.TextMuted
                        )
                    )
                    Spacer(Modifier.height(3.dp))
                    Box(
                        modifier = Modifier
                            .width(if (selected) 22.dp else 0.dp)
                            .height(2.dp)
                            .background(color, RoundedCornerShape(1.dp))
                    )
                }
            }
        }
    }
}

@Composable
private fun DialPill(
    label: String,
    value: String,
    selected: Boolean,
    accent: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) accent.copy(alpha = 0.16f) else HyperColors.SurfaceDark)
            .border(
                width = if (selected) 1.2.dp else 0.75.dp,
                color = if (selected) accent else HyperColors.BorderHairline,
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 4.dp)
    ) {
        Text(
            text = label,
            style = MonoStyle.copy(fontSize = 9.sp, color = HyperColors.TextMuted, fontWeight = FontWeight.Bold)
        )
        Spacer(Modifier.height(1.dp))
        Text(
            text = value,
            maxLines = 1,
            style = MonoStyle.copy(
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = if (selected) accent else HyperColors.TextPrimary
            )
        )
    }
}

@Composable
private fun ActiveDialDrawer(
    dial: ActiveDial,
    lens: CameraLensInfo,
    config: CaptureConfig,
    telemetry: LiveTelemetry,
    onSetAutoSubShutter: (Boolean) -> Unit,
    onSetManualSubShutterNs: (Long) -> Unit,
    onPushMaxShutter: () -> Unit,
    onSetAutoIso: (Boolean) -> Unit,
    onSetManualIso: (Int) -> Unit,
    onSetAutoFocus: (Boolean) -> Unit,
    onSetManualFocus: (Float) -> Unit,
    onLockInfinity: () -> Unit,
    onSetWbPreset: (WhiteBalancePreset) -> Unit,
    onSetCustomKelvin: (Int) -> Unit,
    onSetTrailNoiseGate: (Float) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(HyperColors.SurfaceDark)
            .border(1.dp, HyperColors.BorderHairline, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        when (dial) {
            ActiveDial.SHUTTER -> {
                val minNs = lens.minExposureNs.coerceAtLeast(100_000L)
                val maxNs = lens.maxExposureNs.coerceAtLeast(minNs + 1_000_000L)
                val logMin = ln(minNs.toDouble())
                val logMax = ln(maxNs.toDouble())
                val currentNs = if (config.autoSubShutter) telemetry.effectiveSubShutterNs.coerceIn(minNs, maxNs)
                else config.manualSubShutterNs.coerceIn(minNs, maxNs)
                val norm = ((ln(currentNs.toDouble()) - logMin) / (logMax - logMin)).toFloat().coerceIn(0f, 1f)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "SUB-FRAME SHUTTER · ${CameraFormatters.formatShutterNs(currentNs)}",
                        style = MonoStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = HyperColors.Amber)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        QuickChip("AUTO", config.autoSubShutter, HyperColors.Cyan) { onSetAutoSubShutter(true) }
                        QuickChip(
                            "MAX ${CameraFormatters.formatShutterNs(lens.maxExposureNs)}",
                            !config.autoSubShutter && config.manualSubShutterNs >= lens.maxExposureNs - 10_000_000L,
                            HyperColors.Crimson
                        ) { onPushMaxShutter() }
                    }
                }
                if (!lens.supportsManualSensor) {
                    Text(
                        text = "Sensor HAL is ${lens.hardwareLevelLabel} — computational stacking extends exposure automatically.",
                        fontSize = 11.sp,
                        color = HyperColors.TextSecondary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                } else {
                    Slider(
                        value = norm,
                        onValueChange = { v ->
                            val ns = exp(logMin + v * (logMax - logMin)).toLong()
                            onSetManualSubShutterNs(ns)
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = HyperColors.Amber,
                            activeTrackColor = HyperColors.Amber,
                            inactiveTrackColor = HyperColors.BorderHairline
                        )
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(CameraFormatters.formatShutterNs(minNs), style = MonoStyle.copy(fontSize = 10.sp, color = HyperColors.TextMuted))
                        Text("Hardware Ceiling: ${CameraFormatters.formatShutterNs(maxNs)}", style = MonoStyle.copy(fontSize = 10.sp, color = HyperColors.TextSecondary))
                    }
                }
            }

            ActiveDial.ISO -> {
                val minIso = lens.minIso.coerceAtLeast(25)
                val maxIso = lens.maxIso.coerceAtLeast(minIso + 100)
                val logMin = ln(minIso.toDouble())
                val logMax = ln(maxIso.toDouble())
                val curIso = config.manualIso.coerceIn(minIso, maxIso)
                val norm = ((ln(curIso.toDouble()) - logMin) / (logMax - logMin)).toFloat().coerceIn(0f, 1f)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val isDigital = !config.autoIso && curIso > lens.maxAnalogIso
                    Text(
                        text = if (config.autoIso) "ISO · AUTO" else "ISO $curIso" + if (isDigital) " (DIGITAL BOOST)" else " (ANALOG)",
                        style = MonoStyle.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isDigital) HyperColors.Crimson else HyperColors.Amber
                        )
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        QuickChip("AUTO", config.autoIso, HyperColors.Cyan) { onSetAutoIso(true) }
                        QuickChip("ANALOG ${lens.maxAnalogIso}", !config.autoIso && curIso == lens.maxAnalogIso, HyperColors.Amber) {
                            onSetManualIso(lens.maxAnalogIso)
                        }
                    }
                }
                Slider(
                    value = norm,
                    onValueChange = { v ->
                        val iso = exp(logMin + v * (logMax - logMin)).roundToInt()
                        // Snap cleanly to multiples of 50 above 200
                        val snapped = if (iso >= 200) (iso / 50) * 50 else (iso / 10) * 10
                        onSetManualIso(snapped.coerceIn(minIso, maxIso))
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = HyperColors.Amber,
                        activeTrackColor = HyperColors.Amber,
                        inactiveTrackColor = HyperColors.BorderHairline
                    )
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("ISO $minIso", style = MonoStyle.copy(fontSize = 10.sp, color = HyperColors.TextMuted))
                    Text("Analog Cap: ${lens.maxAnalogIso} · Max: $maxIso", style = MonoStyle.copy(fontSize = 10.sp, color = HyperColors.TextSecondary))
                }
            }

            ActiveDial.FOCUS -> {
                val maxD = lens.minFocusDistanceDiopters.coerceAtLeast(1f)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val label = if (config.autoFocus) "FOCUS · AUTOFOCUS"
                    else "MANUAL FOCUS · ${CameraFormatters.formatFocusDiopters(config.manualFocusDiopters, maxD)}"
                    Text(
                        text = label,
                        style = MonoStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = HyperColors.Amber)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        QuickChip("AF", config.autoFocus, HyperColors.Cyan) { onSetAutoFocus(true) }
                        QuickChip("∞ INFINITY", !config.autoFocus && config.manualFocusDiopters <= 0.02f, HyperColors.Amber) {
                            onLockInfinity()
                        }
                    }
                }
                if (!lens.supportsManualFocus) {
                    Text(
                        text = "This lens uses fixed focus or auto-only HAL.",
                        fontSize = 11.sp,
                        color = HyperColors.TextSecondary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                } else {
                    // Slider left = Infinity (0.0 diopters), right = Macro (maxD)
                    Slider(
                        value = (config.manualFocusDiopters / maxD).coerceIn(0f, 1f),
                        onValueChange = { frac -> onSetManualFocus(frac * maxD) },
                        colors = SliderDefaults.colors(
                            thumbColor = HyperColors.Amber,
                            activeTrackColor = HyperColors.Amber,
                            inactiveTrackColor = HyperColors.BorderHairline
                        )
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("∞ Infinity (Stars/Landscape)", style = MonoStyle.copy(fontSize = 10.sp, color = HyperColors.TextSecondary))
                        Text("Macro", style = MonoStyle.copy(fontSize = 10.sp, color = HyperColors.TextMuted))
                    }
                }
            }

            ActiveDial.WHITE_BALANCE -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val wbLabel = when (config.wbPreset) {
                        WhiteBalancePreset.AUTO -> "WHITE BALANCE · AUTO (LOCKED ON SHOT)"
                        WhiteBalancePreset.CUSTOM -> "CUSTOM KELVIN · ${config.customKelvin}K"
                        else -> "${config.wbPreset.label} · ${config.wbPreset.kelvin}K"
                    }
                    Text(
                        text = wbLabel,
                        style = MonoStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = HyperColors.Amber)
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    WhiteBalancePreset.entries.forEach { preset ->
                        QuickChip(
                            label = preset.label,
                            selected = config.wbPreset == preset,
                            accent = if (preset == WhiteBalancePreset.AUTO) HyperColors.Cyan else HyperColors.Amber
                        ) { onSetWbPreset(preset) }
                    }
                }
                if (lens.supportsManualPostProcessing) {
                    val kVal = if (config.wbPreset == WhiteBalancePreset.CUSTOM) config.customKelvin
                    else config.wbPreset.kelvin ?: 5000
                    Slider(
                        value = ((kVal - 2200f) / (9500f - 2200f)).coerceIn(0f, 1f),
                        onValueChange = { f ->
                            val k = (2200 + f * (9500 - 2200)).roundToInt()
                            onSetCustomKelvin((k / 100) * 100)
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = HyperColors.Amber,
                            activeTrackColor = HyperColors.Amber,
                            inactiveTrackColor = HyperColors.BorderHairline
                        )
                    )
                }
            }

            ActiveDial.GAIN -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "LIVE COMPOSITE NOISE GATE · ${String.format("%.3f", config.trailNoiseGate)}",
                        style = MonoStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = HyperColors.Amber)
                    )
                }
                Slider(
                    value = ((config.trailNoiseGate - 0.01f) / 0.14f).coerceIn(0f, 1f),
                    onValueChange = { v -> onSetTrailNoiseGate(0.01f + v * 0.14f) },
                    colors = SliderDefaults.colors(
                        thumbColor = HyperColors.Amber,
                        activeTrackColor = HyperColors.Amber,
                        inactiveTrackColor = HyperColors.BorderHairline
                    )
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Sensitive (Faint Star Trails)", style = MonoStyle.copy(fontSize = 10.sp, color = HyperColors.TextMuted))
                    Text("Strict (Bright Car Lights)", style = MonoStyle.copy(fontSize = 10.sp, color = HyperColors.TextMuted))
                }
            }

            ActiveDial.NONE -> Unit
        }
    }
}

@Composable
private fun QuickChip(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) accent.copy(alpha = 0.22f) else HyperColors.SurfaceElevated)
            .border(0.75.dp, if (selected) accent else HyperColors.BorderHairline, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            style = MonoStyle.copy(
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = if (selected) accent else HyperColors.TextSecondary
            )
        )
    }
}
