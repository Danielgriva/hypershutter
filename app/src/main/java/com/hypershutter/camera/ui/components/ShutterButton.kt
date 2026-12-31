package com.hypershutter.camera.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hypershutter.camera.model.CapturePhase
import com.hypershutter.camera.model.ExposureMode
import com.hypershutter.camera.ui.theme.HyperColors
import com.hypershutter.camera.ui.theme.MonoStyle

@Composable
fun ProShutterButton(
    phase: CapturePhase,
    mode: ExposureMode,
    isBulb: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "shutterPulse")
    val pulse by infinite.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )
    val spinAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "spin"
    )

    val interaction = remember { MutableInteractionSource() }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(82.dp)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
    ) {
        Canvas(modifier = Modifier.size(82.dp)) {
            val strokeW = 3.5.dp.toPx()
            val ringPad = strokeW / 2f + 2.dp.toPx()
            val arcSize = Size(size.width - ringPad * 2f, size.height - ringPad * 2f)
            val arcOffset = Offset(ringPad, ringPad)

            // Outer bezel track
            drawCircle(
                color = HyperColors.BorderHairline,
                radius = size.minDimension / 2f - strokeW / 2f - 2.dp.toPx(),
                style = Stroke(width = strokeW)
            )

            when (phase) {
                is CapturePhase.Idle -> {
                    val accent = when {
                        mode == ExposureMode.RAW_MAX -> HyperColors.Cyan
                        isBulb -> HyperColors.Crimson
                        else -> HyperColors.Amber
                    }
                    // Subtle metallic inner ring
                    drawCircle(
                        color = HyperColors.TextPrimary.copy(alpha = 0.85f),
                        radius = size.minDimension / 2f - strokeW / 2f - 2.dp.toPx(),
                        style = Stroke(width = 2.5.dp.toPx())
                    )
                    // Tactile shutter core
                    drawCircle(
                        color = accent,
                        radius = size.minDimension * 0.36f
                    )
                    // Tiny inner specular precision dot
                    drawCircle(
                        color = Color.White.copy(alpha = 0.25f),
                        radius = size.minDimension * 0.10f,
                        center = Offset(center.x - 6.dp.toPx(), center.y - 6.dp.toPx())
                    )
                }

                is CapturePhase.Countdown -> {
                    drawArc(
                        color = HyperColors.Amber,
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = arcOffset,
                        size = arcSize,
                        style = Stroke(width = strokeW, cap = StrokeCap.Round)
                    )
                    drawCircle(
                        color = HyperColors.SurfaceElevated,
                        radius = size.minDimension * 0.36f
                    )
                }

                is CapturePhase.Capturing -> {
                    if (phase.targetMs > 0L) {
                        val progress = (phase.elapsedMs.toFloat() / phase.targetMs.toFloat()).coerceIn(0f, 1f)
                        drawArc(
                            color = HyperColors.Amber,
                            startAngle = -90f,
                            sweepAngle = progress * 360f,
                            useCenter = false,
                            topLeft = arcOffset,
                            size = arcSize,
                            style = Stroke(width = 4.5.dp.toPx(), cap = StrokeCap.Round)
                        )
                    } else {
                        // BULB infinite rotating arc
                        drawArc(
                            color = HyperColors.Crimson,
                            startAngle = spinAngle,
                            sweepAngle = 150f,
                            useCenter = false,
                            topLeft = arcOffset,
                            size = arcSize,
                            style = Stroke(width = 4.5.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }

                    // Pulsing Crimson Stop square
                    val sq = size.minDimension * 0.32f * pulse
                    drawRoundRect(
                        color = HyperColors.Crimson,
                        topLeft = Offset(center.x - sq / 2f, center.y - sq / 2f),
                        size = Size(sq, sq),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                    )
                }

                is CapturePhase.CalibratingDarkFrame -> {
                    val progress = phase.capturedFrames.toFloat() / phase.targetFrames.coerceAtLeast(1).toFloat()
                    drawArc(
                        color = HyperColors.Cyan,
                        startAngle = -90f,
                        sweepAngle = (progress * 360f).coerceAtLeast(35f),
                        useCenter = false,
                        topLeft = arcOffset,
                        size = arcSize,
                        style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                    )
                    val sq = size.minDimension * 0.28f
                    drawRoundRect(
                        color = HyperColors.Cyan,
                        topLeft = Offset(center.x - sq / 2f, center.y - sq / 2f),
                        size = Size(sq, sq),
                        cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
                    )
                }

                is CapturePhase.Finalizing -> {
                    drawArc(
                        color = HyperColors.Emerald,
                        startAngle = spinAngle,
                        sweepAngle = 220f,
                        useCenter = false,
                        topLeft = arcOffset,
                        size = arcSize,
                        style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                    )
                    drawCircle(
                        color = HyperColors.SurfaceElevated,
                        radius = size.minDimension * 0.32f
                    )
                }
            }
        }

        if (phase is CapturePhase.Countdown) {
            Text(
                text = "${phase.remainingSeconds}",
                style = MonoStyle.copy(
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = HyperColors.Amber
                )
            )
        }
    }
}
