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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hypershutter.camera.model.CameraFormatters
import com.hypershutter.camera.ui.theme.HyperColors
import com.hypershutter.camera.ui.theme.MonoStyle
import kotlin.math.roundToInt

@Composable
fun DarkFrameCalibrationDialog(
    hasDarkFrame: Boolean,
    darkFrameInfo: String,
    onStartCalibration: () -> Unit,
    onClearDarkFrame: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = HyperColors.SurfaceDark,
        titleContentColor = HyperColors.TextPrimary,
        textContentColor = HyperColors.TextSecondary,
        title = {
            Column {
                Text(
                    text = "THERMAL NOISE CALIBRATION",
                    style = MonoStyle.copy(fontSize = 10.sp, letterSpacing = 1.4.sp, color = HyperColors.Cyan, fontWeight = FontWeight.Bold)
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Dark Frame Subtraction",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = HyperColors.TextPrimary
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "During 1–30 minute exposures, phone camera sensors warm up and create fixed thermal glow and bright red/blue hot pixels.",
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(HyperColors.Obsidian)
                        .border(1.dp, HyperColors.BorderHairline, RoundedCornerShape(10.dp))
                        .padding(12.dp)
                ) {
                    Text(
                        text = "1. Cover the camera lens completely (or place phone camera-down on a dark flat surface).\n" +
                            "2. Tap Calibrate Now — HyperShutter captures 3 dark reference frames at your current ISO.\n" +
                            "3. Every future sub-frame automatically subtracts that thermal noise map in linear space!",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = HyperColors.TextPrimary
                    )
                }
                if (hasDarkFrame) {
                    Text(
                        text = "Current dark frame active: $darkFrameInfo",
                        style = MonoStyle.copy(fontSize = 11.sp, color = HyperColors.Emerald)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onStartCalibration) {
                Text("CALIBRATE NOW", style = MonoStyle.copy(fontWeight = FontWeight.Bold, color = HyperColors.Cyan))
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (hasDarkFrame) {
                    TextButton(onClick = onClearDarkFrame) {
                        Text("CLEAR", style = MonoStyle.copy(color = HyperColors.Crimson))
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("CLOSE", style = MonoStyle.copy(color = HyperColors.TextSecondary))
                }
            }
        }
    )
}

@Composable
fun CustomDurationDialog(
    initialSeconds: Int,
    onConfirmSeconds: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val safeInit = if (initialSeconds <= 0) 90 else initialSeconds.coerceIn(5, 3600)
    var minutes by remember { mutableIntStateOf(safeInit / 60) }
    var seconds by remember { mutableIntStateOf(safeInit % 60) }
    val total = (minutes * 60 + seconds).coerceAtLeast(5)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = HyperColors.SurfaceDark,
        title = {
            Column {
                Text(
                    text = "CUSTOM EXTENDED EXPOSURE",
                    style = MonoStyle.copy(fontSize = 10.sp, letterSpacing = 1.4.sp, color = HyperColors.Amber, fontWeight = FontWeight.Bold)
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = CameraFormatters.formatDurationShort(total),
                    style = MonoStyle.copy(fontSize = 26.sp, fontWeight = FontWeight.Bold, color = HyperColors.TextPrimary)
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Minutes", fontSize = 12.sp, color = HyperColors.TextSecondary)
                        Text("${minutes}m", style = MonoStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold, color = HyperColors.Amber))
                    }
                    Slider(
                        value = minutes.toFloat(),
                        onValueChange = { minutes = it.roundToInt() },
                        valueRange = 0f..60f,
                        colors = SliderDefaults.colors(
                            thumbColor = HyperColors.Amber,
                            activeTrackColor = HyperColors.Amber
                        )
                    )
                }
                Column {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Seconds", fontSize = 12.sp, color = HyperColors.TextSecondary)
                        Text("${seconds}s", style = MonoStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold, color = HyperColors.Amber))
                    }
                    Slider(
                        value = seconds.toFloat(),
                        onValueChange = { seconds = (it.roundToInt() / 5) * 5 },
                        valueRange = 0f..55f,
                        colors = SliderDefaults.colors(
                            thumbColor = HyperColors.Amber,
                            activeTrackColor = HyperColors.Amber
                        )
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(90 to "1m 30s", 180 to "3m", 420 to "7m", 1200 to "20m").forEach { (sec, lbl) ->
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(HyperColors.Obsidian)
                                .border(0.75.dp, HyperColors.BorderHairline, RoundedCornerShape(8.dp))
                                .clickable {
                                    minutes = sec / 60
                                    seconds = sec % 60
                                }
                                .padding(vertical = 6.dp)
                        ) {
                            Text(lbl, style = MonoStyle.copy(fontSize = 10.sp, color = HyperColors.TextPrimary))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirmSeconds(total)
                onDismiss()
            }) {
                Text("APPLY", style = MonoStyle.copy(fontWeight = FontWeight.Bold, color = HyperColors.Amber))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("CANCEL", style = MonoStyle.copy(color = HyperColors.TextSecondary))
            }
        }
    )
}
