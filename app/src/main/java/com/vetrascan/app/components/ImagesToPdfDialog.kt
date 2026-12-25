package com.vetrascan.app.components

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vetrascan.app.data.ImagesToPdfConfig
import com.vetrascan.app.data.PdfImageMargin
import com.vetrascan.app.data.PdfPageSize
import com.vetrascan.app.data.PdfToolsEngine
import com.vetrascan.app.data.ScanRepository
import com.vetrascan.app.theme.LocalVetraColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ImagesToPdfDialog(
    imageUris: List<Uri>,
    onUpdateUris: (List<Uri>) -> Unit,
    onAddMoreImages: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (List<Uri>, ImagesToPdfConfig) -> Unit
) {
    val colors = LocalVetraColors.current
    val context = LocalContext.current

    val defaultName = remember {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
        "GambarPDF_$stamp"
    }
    var fileName by remember { mutableStateOf(defaultName) }
    var pageSize by remember { mutableStateOf(PdfPageSize.A4) }
    var margin by remember { mutableStateOf(PdfImageMargin.SMALL) }

    val thumbCache = remember { mutableStateMapOf<String, Bitmap?>() }

    LaunchedEffect(imageUris) {
        imageUris.forEach { uri ->
            val key = uri.toString()
            if (!thumbCache.containsKey(key)) {
                thumbCache[key] = PdfToolsEngine.loadSmallImageThumb(context, uri, maxDim = 130)
            }
        }
    }

    fun moveUri(from: Int, to: Int) {
        if (from !in imageUris.indices || to !in imageUris.indices) return
        val copy = imageUris.toMutableList()
        val item = copy.removeAt(from)
        copy.add(to, item)
        onUpdateUris(copy)
    }

    fun removeUri(idx: Int) {
        if (idx !in imageUris.indices) return
        val copy = imageUris.toMutableList()
        copy.removeAt(idx)
        onUpdateUris(copy)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Gambar ke PDF", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(
                        text = "${imageUris.size} foto dipilih",
                        fontSize = 12.sp,
                        color = colors.textSecondary
                    )
                }
                TextButton(onClick = onAddMoreImages) {
                    Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Tambah", fontSize = 12.sp)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Daftar Foto yang dipilih (bisa atur urutan & hapus)
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 185.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(imageUris, key = { i, u -> "${u}_$i" }) { index, uri ->
                        val bmp = thumbCache[uri.toString()]
                        val name = remember(uri) { ScanRepository.getDisplayName(context, uri, "Foto ${index + 1}") }

                        VetraCard(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.White),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (bmp != null && !bmp.isRecycled) {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Icon(
                                            Icons.Rounded.Image,
                                            contentDescription = null,
                                            tint = colors.accent,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.width(8.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Hal ${index + 1}",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                        color = colors.textPrimary
                                    )
                                    Text(
                                        text = name,
                                        fontSize = 11.sp,
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                IconButton(
                                    onClick = { moveUri(index, index - 1) },
                                    enabled = index > 0,
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Naik", modifier = Modifier.size(18.dp))
                                }
                                IconButton(
                                    onClick = { moveUri(index, index + 1) },
                                    enabled = index < imageUris.lastIndex,
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Turun", modifier = Modifier.size(18.dp))
                                }
                                IconButton(
                                    onClick = { removeUri(index) },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = "Hapus",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Nama File PDF
                OutlinedTextField(
                    value = fileName,
                    onValueChange = { fileName = it },
                    label = { Text("Nama file PDF") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // Ukuran Halaman
                Text("Ukuran Halaman", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PdfPageSize.entries.forEach { sz ->
                        FilterChip(
                            selected = pageSize == sz,
                            onClick = { pageSize = sz },
                            label = { Text(sz.label, fontSize = 11.sp) }
                        )
                    }
                }

                // Margin (khusus A4 / Letter)
                if (pageSize != PdfPageSize.AUTO) {
                    Text("Margin Kertas", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PdfImageMargin.entries.forEach { m ->
                            FilterChip(
                                selected = margin == m,
                                onClick = { margin = m },
                                label = { Text(m.label, fontSize = 11.sp) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        imageUris,
                        ImagesToPdfConfig(
                            outputBaseName = fileName,
                            pageSize = pageSize,
                            margin = margin
                        )
                    )
                },
                enabled = imageUris.isNotEmpty()
            ) {
                Text("Buat PDF")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal") }
        }
    )
}
