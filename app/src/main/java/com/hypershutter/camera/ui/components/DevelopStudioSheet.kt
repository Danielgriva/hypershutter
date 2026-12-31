package com.hypershutter.camera.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hypershutter.camera.model.CameraFormatters
import com.hypershutter.camera.model.DevelopParams
import com.hypershutter.camera.model.ExposureMode
import com.hypershutter.camera.ui.theme.HyperColors
import com.hypershutter.camera.ui.theme.MonoStyle
import com.hypershutter.camera.viewmodel.DevelopSessionState
import java.util.Locale

/**
 * Full-screen 32-bit Floating-Point HDR Post-Capture Darkroom.
 * Lets the photographer push/pull exposure EV, stretch black point, shape ACES highlight roll-off,
 * clean hot pixels, and compare Frame #1 vs Full Long Exposure — all non-destructively!
 */
@Composable
fun DevelopStudioScreen(
    session: DevelopSessionState,
    onUpdateParams: ((DevelopParams) -> DevelopParams) -> Unit,
    onSaveFullRes: () -> Unit,
    onClose: () -> Unit
) {
    var showingOriginal by remember { mutableStateOf(false) }
    val activeBitmap = if (showingOriginal && session.firstFrameBitmap != null) {
        session.firstFrameBitmap
    } else {
        session.previewBitmap
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(HyperColors.Obsidian)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, contentDescription = "Close", tint = HyperColors.TextPrimary)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "32-BIT LINEAR DARKROOM",
                    style = MonoStyle.copy(fontSize = 10.sp, letterSpacing = 1.4.sp, color = HyperColors.Amber, fontWeight = FontWeight.Bold)
                )
                session.metadata?.let { m ->
                    Text(
                        text = "${m.mode.shortLabel} · ${CameraFormatters.formatShutterSeconds(m.totalExposureSec)} · ${m.frameCount}f · ISO ${m.iso}",
                        style = MonoStyle.copy(fontSize = 11.sp, color = HyperColors.TextSecondary)
                    )
                }
            }
            IconButton(onClick = {
                val defaultEv = session.metadata?.mode?.defaultBoostEv ?: 0f
                onUpdateParams { DevelopParams(exposureEv = defaultEv) }
            }) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Reset", tint = HyperColors.TextSecondary)
            }
        }

        // Preview Canvas with Hold-to-Compare Before/After
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(HyperColors.Obsidian)
                .pointerInput(session.firstFrameBitmap) {
                    detectTapGestures(
                        onPress = {
                            if (session.firstFrameBitmap != null) {
                                showingOriginal = true
                                tryAwaitRelease()
                                showingOriginal = false
                            }
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            if (activeBitmap != null) {
                Image(
                    bitmap = activeBitmap.asImageBitmap(),
                    contentDescription = "Developed Long Exposure",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Before/After badge
            if (session.firstFrameBitmap != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(HyperColors.GlassPanel)
                        .border(
                            0.75.dp,
                            if (showingOriginal) HyperColors.Cyan else HyperColors.BorderHairline,
                            RoundedCornerShape(8.dp)
                        )
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.Compare,
                            contentDescription = null,
                            tint = if (showingOriginal) HyperColors.Cyan else HyperColors.Amber,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (showingOriginal) "BEFORE · SINGLE FRAME #1" else "HOLD PHOTO TO COMPARE",
                            style = MonoStyle.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (showingOriginal) HyperColors.Cyan else HyperColors.TextPrimary
                            )
                        )
                    }
                }
            }

            // Live 32-bit Histogram
            MiniHistogramView(
                bins = session.histogram,
                accentColor = HyperColors.Amber,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp)
                    .size(width = 106.dp, height = 42.dp)
            )
        }

        // Sliders Deck
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(HyperColors.SurfaceDark)
                .border(1.dp, HyperColors.BorderHairline)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            DevelopSlider(
                label = "EXPOSURE BOOST (32-BIT EV)",
                valueText = String.format(Locale.US, "%+.2f EV", session.params.exposureEv),
                value = session.params.exposureEv,
                range = -2.5f..4.5f,
                onChange = { v -> onUpdateParams { it.copy(exposureEv = v) } }
            )
            DevelopSlider(
                label = "BLACK POINT / SKY STRETCH",
                valueText = String.format(Locale.US, "%.1f%%", session.params.blackPoint * 100f),
                value = session.params.blackPoint,
                range = 0f..0.18f,
                onChange = { v -> onUpdateParams { it.copy(blackPoint = v) } }
            )
            DevelopSlider(
                label = "ACES HIGHLIGHT ROLL-OFF",
                valueText = String.format(Locale.US, "%.0f%%", session.params.highlightRollOff * 100f),
                value = session.params.highlightRollOff,
                range = 0f..1.5f,
                onChange = { v -> onUpdateParams { it.copy(highlightRollOff = v) } }
            )
            DevelopSlider(
                label = "SATURATION / VIBRANCE",
                valueText = String.format(Locale.US, "%.0f%%", session.params.saturation * 100f),
                value = session.params.saturation,
                range = 0f..1.8f,
                onChange = { v -> onUpdateParams { it.copy(saturation = v) } }
            )
            DevelopSlider(
                label = "TEMPERATURE SHIFT",
                valueText = when {
                    session.params.temperatureShift > 0.02f -> String.format(Locale.US, "+%.0f Warm", session.params.temperatureShift * 100f)
                    session.params.temperatureShift < -0.02f -> String.format(Locale.US, "%.0f Cool", session.params.temperatureShift * 100f)
                    else -> "Neutral"
                },
                value = session.params.temperatureShift,
                range = -0.35f..0.35f,
                onChange = { v -> onUpdateParams { it.copy(temperatureShift = v) } }
            )

            if (session.metadata?.mode == ExposureMode.MOTION) {
                DevelopSlider(
                    label = "MOTION GLOW BLEND",
                    valueText = String.format(Locale.US, "%.0f%%", session.params.motionTrailBlend * 100f),
                    value = session.params.motionTrailBlend,
                    range = 0f..1f,
                    onChange = { v -> onUpdateParams { it.copy(motionTrailBlend = v) } }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Adaptive Thermal Hot-Pixel Cleanup (Full-Res Export)",
                    fontSize = 12.sp,
                    color = HyperColors.TextSecondary
                )
                Switch(
                    checked = session.params.removeHotPixels,
                    onCheckedChange = { v -> onUpdateParams { it.copy(removeHotPixels = v) } },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = HyperColors.Obsidian,
                        checkedTrackColor = HyperColors.Amber
                    )
                )
            }

            Spacer(Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(0.38f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(HyperColors.SurfaceElevated)
                        .border(1.dp, HyperColors.BorderHairline, RoundedCornerShape(12.dp))
                        .clickable(onClick = onClose)
                        .padding(vertical = 13.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Check, contentDescription = null, tint = HyperColors.TextPrimary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("DONE", style = MonoStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold, color = HyperColors.TextPrimary))
                    }
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(0.62f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(HyperColors.Amber)
                        .clickable(enabled = !session.isSaving, onClick = onSaveFullRes)
                        .padding(vertical = 13.dp)
                ) {
                    if (session.isSaving) {
                        CircularProgressIndicator(
                            color = HyperColors.Obsidian,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Save, contentDescription = null, tint = HyperColors.Obsidian, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (session.lastSavedUri != null) "SAVE DEVELOPED COPY" else "SAVE FULL-RES",
                                style = MonoStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold, color = HyperColors.Obsidian)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DevelopSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MonoStyle.copy(fontSize = 10.sp, color = HyperColors.TextSecondary, fontWeight = FontWeight.Bold))
            Text(valueText, style = MonoStyle.copy(fontSize = 11.sp, color = HyperColors.Amber, fontWeight = FontWeight.Bold))
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = HyperColors.Amber,
                activeTrackColor = HyperColors.Amber,
                inactiveTrackColor = HyperColors.BorderHairline
            )
        )
    }
}
