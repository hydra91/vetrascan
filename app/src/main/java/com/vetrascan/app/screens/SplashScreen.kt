package com.vetrascan.app.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vetrascan.app.components.VetraMeshBackground
import com.vetrascan.app.theme.LocalVetraColors
import kotlinx.coroutines.delay

@Composable
fun SplashScreen(
    wallpaperBitmap: ImageBitmap?,
    onFinished: () -> Unit
) {
    val colors = LocalVetraColors.current
    val logoScale = remember { Animatable(0.78f) }
    val contentAlpha = remember { Animatable(0f) }

    val infiniteTransition = rememberInfiniteTransition(label = "laser_scan")
    val laserProgress by infiniteTransition.animateFloat(
        initialValue = 0.16f,
        targetValue = 0.84f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 720, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "laser_y"
    )

    LaunchedEffect(Unit) {
        contentAlpha.animateTo(1f, animationSpec = tween(280))
        logoScale.animateTo(1f, animationSpec = tween(420, easing = FastOutSlowInEasing))
        delay(680)
        contentAlpha.animateTo(0f, animationSpec = tween(220))
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .alpha(contentAlpha.value),
        contentAlignment = Alignment.Center
    ) {
        VetraMeshBackground(wallpaperBitmap = wallpaperBitmap)

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .padding(32.dp)
                .scale(logoScale.value)
        ) {
            // Emblem Kaca + Animasi Laser Scan
            Box(
                modifier = Modifier
                    .size(116.dp)
                    .clip(RoundedCornerShape(30.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(
                                colors.surfaceCard,
                                colors.accent.copy(alpha = 0.18f)
                            )
                        )
                    )
                    .border(
                        width = 1.5.dp,
                        brush = Brush.linearGradient(
                            listOf(colors.accent.copy(alpha = 0.85f), colors.accentSecondary.copy(alpha = 0.65f))
                        ),
                        shape = RoundedCornerShape(30.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.size(76.dp)) {
                    val w = size.width
                    val h = size.height

                    // Dokumen mini di tengah
                    val docLeft = w * 0.24f
                    val docTop = h * 0.16f
                    val docW = w * 0.52f
                    val docH = h * 0.68f
                    drawRoundRect(
                        color = colors.textPrimary.copy(alpha = 0.12f),
                        topLeft = Offset(docLeft, docTop),
                        size = Size(docW, docH),
                        cornerRadius = CornerRadius(10f, 10f)
                    )
                    drawRoundRect(
                        color = colors.textPrimary.copy(alpha = 0.65f),
                        topLeft = Offset(docLeft, docTop),
                        size = Size(docW, docH),
                        cornerRadius = CornerRadius(10f, 10f),
                        style = Stroke(width = 3f)
                    )

                    // Garis teks abstrak
                    val lineCol = colors.textSecondary.copy(alpha = 0.55f)
                    drawLine(lineCol, Offset(docLeft + docW * 0.20f, docTop + docH * 0.30f), Offset(docLeft + docW * 0.78f, docTop + docH * 0.30f), strokeWidth = 4f, cap = StrokeCap.Round)
                    drawLine(lineCol, Offset(docLeft + docW * 0.20f, docTop + docH * 0.48f), Offset(docLeft + docW * 0.80f, docTop + docH * 0.48f), strokeWidth = 4f, cap = StrokeCap.Round)
                    drawLine(lineCol, Offset(docLeft + docW * 0.20f, docTop + docH * 0.66f), Offset(docLeft + docW * 0.62f, docTop + docH * 0.66f), strokeWidth = 4f, cap = StrokeCap.Round)

                    // Bracket 4 sudut scanner
                    val b = w * 0.20f
                    val pad = w * 0.08f
                    val sw = 6f
                    val bc = colors.textPrimary
                    // Kiri atas
                    drawLine(bc, Offset(pad, pad + b), Offset(pad, pad), sw, StrokeCap.Round)
                    drawLine(bc, Offset(pad, pad), Offset(pad + b, pad), sw, StrokeCap.Round)
                    // Kanan atas
                    drawLine(bc, Offset(w - pad - b, pad), Offset(w - pad, pad), sw, StrokeCap.Round)
                    drawLine(bc, Offset(w - pad, pad), Offset(w - pad, pad + b), sw, StrokeCap.Round)
                    // Kanan bawah
                    drawLine(bc, Offset(w - pad, h - pad - b), Offset(w - pad, h - pad), sw, StrokeCap.Round)
                    drawLine(bc, Offset(w - pad, h - pad), Offset(w - pad - b, h - pad), sw, StrokeCap.Round)
                    // Kiri bawah
                    drawLine(bc, Offset(pad + b, h - pad), Offset(pad, h - pad), sw, StrokeCap.Round)
                    drawLine(bc, Offset(pad, h - pad), Offset(pad, h - pad - b), sw, StrokeCap.Round)

                    // Garis Laser Scan Naik-Turun
                    val ly = h * laserProgress
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                colors.accent.copy(alpha = 0.35f),
                                Color.Transparent
                            ),
                            startY = ly,
                            endY = (ly + h * 0.14f).coerceAtMost(h)
                        ),
                        topLeft = Offset(pad * 0.6f, ly),
                        size = Size(w - pad * 1.2f, h * 0.12f)
                    )
                    drawLine(
                        brush = Brush.horizontalGradient(
                            listOf(colors.accent, Color.White, colors.accentSecondary)
                        ),
                        start = Offset(pad * 0.5f, ly),
                        end = Offset(w - pad * 0.5f, ly),
                        strokeWidth = 6.5f,
                        cap = StrokeCap.Round
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            Text(
                text = "VetraScan Pro",
                color = colors.textPrimary,
                fontSize = 28.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.5.sp
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = "Scan • Live OCR • PDF Studio Offline",
                color = colors.textSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}
