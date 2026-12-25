package com.vetrascan.app.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vetrascan.app.data.ScannedDoc
import com.vetrascan.app.data.WatermarkConfig
import com.vetrascan.app.data.WatermarkStyle
import com.vetrascan.app.theme.LocalVetraColors
import kotlin.math.roundToInt

private val watermarkPresets = listOf(
    "RAHASIA",
    "HANYA UNTUK VERIFIKASI",
    "DOKUMEN ASLI",
    "SALINAN",
    "LUNAS"
)

private val watermarkColors = listOf(
    Color(0xFF64748B), // Abu-abu
    Color(0xFFDC2626), // Merah Stempel
    Color(0xFF1D4ED8), // Biru Resmi
    Color(0xFF0F172A)  // Hitam
)

@Composable
fun WatermarkConfigDialog(
    doc: ScannedDoc,
    onDismiss: () -> Unit,
    onApply: (WatermarkConfig) -> Unit
) {
    val colors = LocalVetraColors.current

    var text by remember { mutableStateOf("RAHASIA") }
    var style by remember { mutableStateOf(WatermarkStyle.DIAGONAL_CENTER) }
    var selectedColor by remember { mutableStateOf(watermarkColors[1]) }
    var opacity by remember { mutableFloatStateOf(0.30f) }
    var sizeScale by remember { mutableFloatStateOf(1.0f) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Pasang Watermark PDF", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(doc.name, fontSize = 12.sp, color = colors.textSecondary, maxLines = 1)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Mini Live Preview
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(106.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White)
                        .border(1.dp, colors.accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    val previewColor = selectedColor.copy(alpha = opacity)
                    val display = text.trim().ifBlank { "WATERMARK" }

                    when (style) {
                        WatermarkStyle.DIAGONAL_CENTER -> {
                            Text(
                                text = display,
                                color = previewColor,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = (18f * sizeScale).sp,
                                maxLines = 1,
                                modifier = Modifier.rotate(-24f)
                            )
                        }

                        WatermarkStyle.TILED -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .rotate(-22f),
                                verticalArrangement = Arrangement.SpaceEvenly,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                repeat(3) {
                                    Text(
                                        text = "$display   •   $display",
                                        color = previewColor,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = (10f * sizeScale).sp,
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        WatermarkStyle.BOTTOM_STAMP -> {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(10.dp)
                                    .border(1.5.dp, previewColor, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = display,
                                    color = previewColor,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = (11f * sizeScale).sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                // Input Teks Watermark
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Teks Watermark") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // Preset Cepat
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    watermarkPresets.forEach { preset ->
                        AssistChip(
                            onClick = { text = preset },
                            label = { Text(preset, fontSize = 11.sp) }
                        )
                    }
                }

                // Gaya Posisi
                Text("Gaya Watermark", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    WatermarkStyle.entries.forEach { s ->
                        FilterChip(
                            selected = style == s,
                            onClick = { style = s },
                            label = { Text(s.label, fontSize = 11.sp) }
                        )
                    }
                }

                // Warna Teks
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Warna", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        watermarkColors.forEach { c ->
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(c)
                                    .border(
                                        width = if (selectedColor == c) 3.dp else 1.dp,
                                        color = if (selectedColor == c) colors.accent else Color.White,
                                        shape = CircleShape
                                    )
                                    .clickable { selectedColor = c }
                            )
                        }
                    }
                }

                // Slider Transparansi
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Transparansi", fontSize = 12.sp)
                        Text("${(opacity * 100).roundToInt()}%", fontSize = 12.sp, color = colors.accent)
                    }
                    Slider(
                        value = opacity,
                        onValueChange = { opacity = it },
                        valueRange = 0.10f..0.70f
                    )
                }

                // Slider Ukuran
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Ukuran Teks", fontSize = 12.sp)
                        Text("${(sizeScale * 100).roundToInt()}%", fontSize = 12.sp, color = colors.accent)
                    }
                    Slider(
                        value = sizeScale,
                        onValueChange = { sizeScale = it },
                        valueRange = 0.70f..1.40f
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onApply(
                        WatermarkConfig(
                            text = text.trim(),
                            style = style,
                            colorArgb = selectedColor.toArgb(),
                            opacity = opacity,
                            sizeScale = sizeScale
                        )
                    )
                },
                enabled = text.isNotBlank()
            ) {
                Text("Terapkan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}
