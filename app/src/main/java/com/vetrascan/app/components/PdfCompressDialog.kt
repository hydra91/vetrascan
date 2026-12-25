package com.vetrascan.app.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vetrascan.app.data.PdfToolsEngine
import com.vetrascan.app.data.ScanRepository
import com.vetrascan.app.data.ScannedDoc
import com.vetrascan.app.theme.LocalVetraColors
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun PdfCompressDialog(
    doc: ScannedDoc,
    initialQualityPercent: Int = 60,
    onDismiss: () -> Unit,
    onConfirmCompress: (qualityPercent: Int) -> Unit
) {
    val colors = LocalVetraColors.current
    // Persentase kualitas (10% = paling kecil/ekstrem, 95% = paling tajam/ringan)
    var qualityPercent by remember(doc.file.absolutePath, initialQualityPercent) {
        mutableIntStateOf(initialQualityPercent.coerceIn(10, 95))
    }
    var estimatedBytes by remember(doc.file.absolutePath) { mutableStateOf<Long?>(null) }
    var isEstimating by remember(doc.file.absolutePath) { mutableStateOf(true) }

    LaunchedEffect(doc.file.absolutePath, qualityPercent) {
        isEstimating = true
        delay(260)
        estimatedBytes = PdfToolsEngine.estimateCompressedPdfSize(doc.file, qualityPercent)
        isEstimating = false
    }

    val origBytes = doc.sizeBytes.coerceAtLeast(1L)
    val estBytes = estimatedBytes
    val savedPct = if (estBytes != null && estBytes > 0L) {
        (((origBytes - estBytes).toDouble() / origBytes.toDouble()) * 100.0).roundToInt()
    } else {
        null
    }

    val qualityLabel = when {
        qualityPercent >= 80 -> "Ringan (Sangat Tajam)"
        qualityPercent >= 55 -> "Seimbang (Rekomendasi)"
        qualityPercent >= 32 -> "Kecil (Hemat Ruang)"
        else -> "Ekstrem (Super Kecil)"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Compress,
                    contentDescription = null,
                    tint = colors.accent
                )
                Text("Kompres PDF", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "${doc.name} (${doc.pageCount} hal)",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                // Kartu perbandingan Ukuran Asli vs Perkiraan Hasil
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.accent.copy(alpha = 0.10f))
                        .border(1.dp, colors.accent.copy(alpha = 0.30f), RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Ukuran Asli", fontSize = 11.sp, color = colors.textSecondary)
                            Text(
                                text = ScanRepository.formatSize(origBytes),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary
                            )
                        }
                        Text(
                            text = "→",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.accent
                        )
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Perkiraan Hasil", fontSize = 11.sp, color = colors.textSecondary)
                            if (isEstimating) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(13.dp),
                                        strokeWidth = 2.dp,
                                        color = colors.accent
                                    )
                                    Text(
                                        text = "Menghitung...",
                                        fontSize = 13.sp,
                                        color = colors.textSecondary
                                    )
                                }
                            } else {
                                Text(
                                    text = if (estBytes != null) "~${ScanRepository.formatSize(estBytes)}" else "-",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = colors.accent
                                )
                            }
                        }
                    }

                    if (!isEstimating && savedPct != null) {
                        val badgeColor = if (savedPct > 0) Color(0xFF10B981) else Color(0xFFF59E0B)
                        val badgeText = if (savedPct > 0) {
                            "Hemat sekitar $savedPct% lebih kecil"
                        } else {
                            "Ukuran sudah optimal (coba turunkan % kualitas)"
                        }
                        Text(
                            text = badgeText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = badgeColor
                        )
                    }
                }

                // Slider Persentase Kualitas (10% - 95%)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Kualitas: $qualityPercent%",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary
                        )
                        Text(
                            text = qualityLabel,
                            fontSize = 11.sp,
                            color = colors.accent,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Slider(
                        value = qualityPercent.toFloat(),
                        onValueChange = { qualityPercent = (it / 5f).roundToInt() * 5 },
                        valueRange = 10f..95f,
                        steps = 16
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("10% (Kecil)", fontSize = 10.sp, color = colors.textSecondary)
                        Text("95% (Tajam)", fontSize = 10.sp, color = colors.textSecondary)
                    }
                }

                // Tombol Preset Cepat
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(25 to "25%", 50 to "50%", 70 to "70%", 85 to "85%").forEach { (pct, lbl) ->
                        val active = qualityPercent == pct
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (active) colors.accent else colors.surfaceCard
                                )
                                .border(
                                    1.dp,
                                    if (active) colors.accent else colors.borderBottom,
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable { qualityPercent = pct }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = lbl,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (active) Color.White else colors.textPrimary
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmCompress(qualityPercent) }
            ) {
                Text("Kompres ($qualityPercent%)")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}
