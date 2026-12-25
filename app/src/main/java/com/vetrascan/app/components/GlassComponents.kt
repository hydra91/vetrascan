package com.vetrascan.app.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vetrascan.app.theme.LocalVetraColors
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeChild

@Composable
fun VetraMeshBackground(
    wallpaperBitmap: ImageBitmap? = null,
    modifier: Modifier = Modifier
) {
    val colors = LocalVetraColors.current

    if (wallpaperBitmap != null) {
        Box(modifier = modifier.fillMaxSize()) {
            Image(
                bitmap = wallpaperBitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        if (colors.isDark) Color.Black.copy(alpha = 0.48f)
                        else Color.White.copy(alpha = 0.22f)
                    )
            )
        }
        return
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgPrimary)
    ) {
        if (colors.useRealGlassBlur) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(colors.bgMeshOne, colors.bgPrimary.copy(alpha = 0f)),
                    center = Offset(size.width * 0.15f, size.height * 0.12f),
                    radius = size.width * 0.85f
                ),
                radius = size.width * 0.85f,
                center = Offset(size.width * 0.15f, size.height * 0.12f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(colors.bgMeshTwo, colors.bgPrimary.copy(alpha = 0f)),
                    center = Offset(size.width * 0.90f, size.height * 0.35f),
                    radius = size.width * 0.75f
                ),
                radius = size.width * 0.75f,
                center = Offset(size.width * 0.90f, size.height * 0.35f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(colors.bgMeshThree, colors.bgPrimary.copy(alpha = 0f)),
                    center = Offset(size.width * 0.30f, size.height * 0.85f),
                    radius = size.width * 0.90f
                ),
                radius = size.width * 0.90f,
                center = Offset(size.width * 0.30f, size.height * 0.85f)
            )
        }
    }
}

@Composable
fun FloatingGlassBar(
    hazeState: HazeState,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(LocalVetraColors.current.cornerRadius),
    blurRadius: Dp = 22.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = LocalVetraColors.current
    val specularBorder = Brush.verticalGradient(
        colors = listOf(colors.borderTop, colors.borderBottom)
    )

    val glassModifier = if (colors.useRealGlassBlur) {
        Modifier
            .clip(shape)
            .hazeChild(
                state = hazeState,
                style = HazeStyle(
                    backgroundColor = colors.bgPrimary,
                    tint = HazeTint(colors.glassTint),
                    blurRadius = blurRadius,
                    noiseFactor = 0.04f
                )
            )
            .border(width = 1.dp, brush = specularBorder, shape = shape)
    } else {
        Modifier
            .clip(shape)
            .background(colors.glassTint)
            .border(width = 1.dp, brush = specularBorder, shape = shape)
    }

    Box(modifier = modifier.then(glassModifier), content = content)
}

@Composable
fun VetraCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(LocalVetraColors.current.cornerRadius),
    content: @Composable BoxScope.() -> Unit
) {
    val colors = LocalVetraColors.current
    val borderBrush = Brush.verticalGradient(
        colors = listOf(colors.borderTop, colors.borderBottom)
    )

    Box(
        modifier = modifier
            .clip(shape)
            .background(colors.surfaceCard)
            .border(width = 1.dp, brush = borderBrush, shape = shape),
        content = content
    )
}
