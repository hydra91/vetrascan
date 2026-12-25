package com.vetrascan.app.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vetrascan.app.data.JpgQuality
import com.vetrascan.app.data.ScannedDoc
import com.vetrascan.app.theme.LocalVetraColors

@Composable
fun PdfToJpgDialog(
    doc: ScannedDoc,
    totalPagesOverride: Int? = null,
    onDismiss: () -> Unit,
    onExport: (selectedZeroBasedPages: List<Int>, quality: JpgQuality) -> Unit
) {
    val colors = LocalVetraColors.current
    val pageTotal = (totalPagesOverride ?: doc.pageCount).coerceAtLeast(1)

    var exportAll by remember { mutableStateOf(true) }
    var selectedPages by remember(doc.file.absolutePath) { mutableStateOf((0 until pageTotal).toSet()) }
    var selectedQuality by remember { mutableStateOf(JpgQuality.HIGH) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Ubah PDF ke Gambar JPG", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(
                    text = "${doc.name} • $pageTotal halaman",
                    fontSize = 12.sp,
                    color = colors.textSecondary,
                    maxLines = 1
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (pageTotal > 1) {
                    Text("Halaman yang diekspor", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = exportAll,
                            onClick = { exportAll = true },
                            label = { Text("Semua ($pageTotal)") }
                        )
                        FilterChip(
                            selected = !exportAll,
                            onClick = { exportAll = false },
                            label = { Text("Pilih Manual") }
                        )
                    }

                    if (!exportAll) {
                        LazyColumn(modifier = Modifier.heightIn(max = 150.dp)) {
                            items(pageTotal) { idx ->
                                val isChecked = selectedPages.contains(idx)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selectedPages = if (isChecked) selectedPages - idx else selectedPages + idx
                                        }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(checked = isChecked, onCheckedChange = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Halaman ${idx + 1}", fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }

                Text("Kualitas Gambar JPG", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                JpgQuality.entries.forEach { q ->
                    val isSelected = q == selectedQuality
                    VetraCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedQuality = q }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = q.label,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    color = if (isSelected) colors.accent else colors.textPrimary
                                )
                                Text(
                                    text = q.desc,
                                    fontSize = 11.sp,
                                    color = colors.textSecondary
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Dipilih",
                                    tint = colors.accent,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            val pagesToExport = if (exportAll) emptyList() else selectedPages.sorted()
            Button(
                onClick = { onExport(pagesToExport, selectedQuality) },
                enabled = exportAll || selectedPages.isNotEmpty()
            ) {
                Text("Simpan ke Galeri")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal") }
        }
    )
}
