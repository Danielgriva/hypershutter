package com.hypershutter.camera.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hypershutter.camera.model.CameraFormatters
import com.hypershutter.camera.model.CapturePhase
import com.hypershutter.camera.model.GridOverlay
import com.hypershutter.camera.ui.theme.HyperColors
import com.hypershutter.camera.ui.theme.MonoStyle
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Renders framing guides (3x3, Golden Ratio, Astro Crosshair), live tripod spirit horizon level,
 * and tap-to-focus reticle on top of the viewfinder.
 */
@Composable
fun ViewfinderGuidesOverlay(
    gridOverlay: GridOverlay,
    showHorizonLevel: Boolean,
    rollDegrees: Float,
    focusPointNorm: Pair<Float, Float>?,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val gridColor = Color.White.copy(alpha = 0.22f)
        val gridStroke = 1.dp.toPx()

        when (gridOverlay) {
            GridOverlay.OFF -> Unit
            GridOverlay.THIRDS -> {
                drawLine(gridColor, Offset(w / 3f, 0f), Offset(w / 3f, h), gridStroke)
                drawLine(gridColor, Offset(w * 2f / 3f, 0f), Offset(w * 2f / 3f, h), gridStroke)
                drawLine(gridColor, Offset(0f, h / 3f), Offset(w, h / 3f), gridStroke)
                drawLine(gridColor, Offset(0f, h * 2f / 3f), Offset(w, h * 2f / 3f), gridStroke)
            }
            GridOverlay.GOLDEN -> {
                val p1 = 0.382f
                val p2 = 0.618f
                drawLine(gridColor, Offset(w * p1, 0f), Offset(w * p1, h), gridStroke)
                drawLine(gridColor, Offset(w * p2, 0f), Offset(w * p2, h), gridStroke)
                drawLine(gridColor, Offset(0f, h * p1), Offset(w, h * p1), gridStroke)
                drawLine(gridColor, Offset(0f, h * p2), Offset(w, h * p2), gridStroke)
            }
            GridOverlay.CROSSHAIR -> {
                val cx = w / 2f
                val cy = h / 2f
                val r = minOf(w, h) * 0.14f
                drawLine(gridColor, Offset(cx - r * 1.8f, cy), Offset(cx - r * 0.4f, cy), gridStroke)
                drawLine(gridColor, Offset(cx + r * 0.4f, cy), Offset(cx + r * 1.8f, cy), gridStroke)
                drawLine(gridColor, Offset(cx, cy - r * 1.8f), Offset(cx, cy - r * 0.4f), gridStroke)
                drawLine(gridColor, Offset(cx, cy + r * 0.4f), Offset(cx, cy + r * 1.8f), gridStroke)
                drawCircle(gridColor, radius = r, center = Offset(cx, cy), style = Stroke(gridStroke))
            }
        }

        // Tripod Spirit Horizon Level
        if (showHorizonLevel) {
            val cx = w / 2f
            val cy = h / 2f
            val isLevel = abs(rollDegrees) < 1.0f || abs(abs(rollDegrees) - 90f) < 1.0f
            val levelColor = if (isLevel) HyperColors.Emerald else HyperColors.Amber.copy(alpha = 0.85f)
            val rad = Math.toRadians((-rollDegrees).toDouble())
            val halfLen = 44.dp.toPx()
            val gap = 14.dp.toPx()
            val dx = cos(rad).toFloat()
            val dy = sin(rad).toFloat()

            // Fixed reference horizon ticks
            val refColor = Color.White.copy(alpha = 0.35f)
            drawLine(refColor, Offset(cx - halfLen - 10.dp.toPx(), cy), Offset(cx - halfLen - 2.dp.toPx(), cy), 1.5.dp.toPx())
            drawLine(refColor, Offset(cx + halfLen + 2.dp.toPx(), cy), Offset(cx + halfLen + 10.dp.toPx(), cy), 1.5.dp.toPx())

            // Tilting spirit bar
            drawLine(
                color = levelColor,
                start = Offset(cx - dx * halfLen, cy - dy * halfLen),
                end = Offset(cx - dx * gap, cy - dy * gap),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawLine(
                color = levelColor,
                start = Offset(cx + dx * gap, cy + dy * gap),
                end = Offset(cx + dx * halfLen, cy + dy * halfLen),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(
                color = levelColor,
                radius = 3.dp.toPx(),
                center = Offset(cx, cy)
            )
        }

        // Tap-to-Focus precision corner reticle
        if (focusPointNorm != null) {
            val fx = focusPointNorm.first * w
            val fy = focusPointNorm.second * h
            val box = 32.dp.toPx()
            val arm = 10.dp.toPx()
            val color = HyperColors.Amber
            val sw = 2.dp.toPx()

            // Top-left
            drawLine(color, Offset(fx - box, fy - box), Offset(fx - box + arm, fy - box), sw)
            drawLine(color, Offset(fx - box, fy - box), Offset(fx - box, fy - box + arm), sw)
            // Top-right
            drawLine(color, Offset(fx + box, fy - box), Offset(fx + box - arm, fy - box), sw)
            drawLine(color, Offset(fx + box, fy - box), Offset(fx + box, fy - box + arm), sw)
            // Bottom-left
            drawLine(color, Offset(fx - box, fy + box), Offset(fx - box + arm, fy + box), sw)
            drawLine(color, Offset(fx - box, fy + box), Offset(fx - box, fy + box - arm), sw)
            // Bottom-right
            drawLine(color, Offset(fx + box, fy + box), Offset(fx + box - arm, fy + box), sw)
            drawLine(color, Offset(fx + box, fy + box), Offset(fx + box, fy + box - arm), sw)
        }
    }
}

/**
 * Compact 64-bin live luminance histogram curve rendered directly on GPU Canvas.
 */
@Composable
fun MiniHistogramView(
    bins: FloatArray,
    accentColor: Color = HyperColors.Amber,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(HyperColors.GlassPanel)
            .border(0.75.dp, HyperColors.BorderHairline, RoundedCornerShape(8.dp))
            .padding(4.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (bins.isEmpty()) return@Canvas
            val w = size.width
            val h = size.height
            val step = w / (bins.size - 1).coerceAtLeast(1)

            val fillPath = Path().apply {
                moveTo(0f, h)
                for (i in bins.indices) {
                    val x = i * step
                    val y = h - (bins[i].coerceIn(0f, 1f) * h * 0.92f)
                    lineTo(x, y)
                }
                lineTo(w, h)
                close()
            }
            drawPath(fillPath, color = accentColor.copy(alpha = 0.28f))

            val strokePath = Path().apply {
                for (i in bins.indices) {
                    val x = i * step
                    val y = h - (bins[i].coerceIn(0f, 1f) * h * 0.92f)
                    if (i == 0) moveTo(x, y) else lineTo(x, y)
                }
            }
            drawPath(strokePath, color = accentColor.copy(alpha = 0.9f), style = Stroke(width = 1.4.dp.toPx()))
        }
    }
}

/**
 * Live long-exposure telemetry HUD shown while frames are accumulating over 1m..30m+ or BULB.
 */
@Composable
fun LiveCaptureHud(
    phase: CapturePhase.Capturing,
    histogram: FloatArray,
    showHistogram: Boolean,
    batteryTempC: Float,
    onToggleNightDim: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(HyperColors.GlassPanel)
                .border(1.dp, HyperColors.Amber.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(HyperColors.Crimson)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (phase.targetMs > 0L) {
                            "${phase.mode.shortLabel} · TARGET ${CameraFormatters.formatDurationShort((phase.targetMs / 1000L).toInt())}"
                        } else {
                            "${phase.mode.shortLabel} · BULB ∞"
                        },
                        style = MonoStyle.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = HyperColors.Amber
                        )
                    )
                }

                Spacer(Modifier.height(2.dp))

                Text(
                    text = if (phase.targetMs > 0L) {
                        "${CameraFormatters.formatDurationTimer(phase.elapsedMs)} / ${CameraFormatters.formatDurationTimer(phase.targetMs)}"
                    } else {
                        CameraFormatters.formatDurationTimer(phase.elapsedMs)
                    },
                    style = MonoStyle.copy(
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = HyperColors.TextPrimary
                    )
                )

                Text(
                    text = buildString {
                        append("${phase.frameCount} frames")
                        append(" · sub ${CameraFormatters.formatShutterSeconds(phase.lastSubShutterSec)}")
                        if (phase.noiseReductionGainDb > 0.2f) {
                            append(" · -${String.format("%.1f", phase.noiseReductionGainDb)} dB noise")
                        }
                        if (batteryTempC > 0f) {
                            append(" · ${String.format("%.0f", batteryTempC)}°C")
                        }
                    },
                    style = MonoStyle.copy(fontSize = 10.sp, color = HyperColors.TextSecondary)
                )
            }

            Column(horizontalAlignment = Alignment.End) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(HyperColors.SurfaceElevated)
                        .border(0.75.dp, HyperColors.BorderHairline, RoundedCornerShape(8.dp))
                        .clickable(onClick = onToggleNightDim)
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.DarkMode,
                            contentDescription = "Night Dim",
                            tint = HyperColors.Crimson,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "DIM",
                            style = MonoStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold, color = HyperColors.TextPrimary)
                        )
                    }
                }

                if (showHistogram && phase.frameCount > 0) {
                    Spacer(Modifier.height(6.dp))
                    MiniHistogramView(
                        bins = histogram,
                        modifier = Modifier.size(width = 96.dp, height = 34.dp)
                    )
                }
            }
        }

        if (phase.targetMs > 0L) {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { (phase.elapsedMs.toFloat() / phase.targetMs.toFloat()).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = HyperColors.Amber,
                trackColor = HyperColors.SurfaceElevated
            )
        }
    }
}

/**
 * Full-screen OLED Blackout + Astronomy Night-Vision Crimson overlay during extended captures.
 * Prevents light leak, protects dark-adapted eyes, and lowers phone heat during 5m–30m shoots.
 */
@Composable
fun NightVisionDimShield(
    phase: CapturePhase.Capturing,
    batteryTempC: Float,
    onWake: () -> Unit,
    onStopCapture: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(onClick = onWake),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(32.dp)
        ) {
            Text(
                text = "NIGHT-VISION OLED SHIELD",
                style = MonoStyle.copy(
                    fontSize = 11.sp,
                    letterSpacing = 2.sp,
                    color = HyperColors.NightVisionRed.copy(alpha = 0.7f)
                )
            )
            Text(
                text = CameraFormatters.formatDurationTimer(phase.elapsedMs),
                style = MonoStyle.copy(
                    fontSize = 44.sp,
                    fontWeight = FontWeight.Bold,
                    color = HyperColors.NightVisionRed
                )
            )
            if (phase.targetMs > 0L) {
                Text(
                    text = "TARGET ${CameraFormatters.formatDurationTimer(phase.targetMs)}",
                    style = MonoStyle.copy(
                        fontSize = 13.sp,
                        color = HyperColors.NightVisionRed.copy(alpha = 0.75f)
                    )
                )
            } else {
                Text(
                    text = "BULB EXPOSURE ACTIVE",
                    style = MonoStyle.copy(
                        fontSize = 13.sp,
                        color = HyperColors.NightVisionRed.copy(alpha = 0.8f)
                    )
                )
            }
            Text(
                text = "${phase.frameCount} frames stacked · ${String.format("%.1f", batteryTempC)}°C",
                style = MonoStyle.copy(
                    fontSize = 12.sp,
                    color = HyperColors.NightVisionRed.copy(alpha = 0.65f)
                )
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = "Tap anywhere to wake live preview",
                style = MonoStyle.copy(
                    fontSize = 11.sp,
                    color = HyperColors.NightVisionRed.copy(alpha = 0.5f)
                )
            )
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .border(1.dp, HyperColors.NightVisionRed.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                    .clickable(onClick = onStopCapture)
                    .padding(horizontal = 20.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "STOP & SAVE",
                    style = MonoStyle.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = HyperColors.NightVisionRed
                    )
                )
            }
        }
    }
}
