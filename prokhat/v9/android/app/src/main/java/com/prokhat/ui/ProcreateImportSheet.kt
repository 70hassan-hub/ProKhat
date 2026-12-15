package com.prokhat.ui

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.prokhat.io.ImportProgressListener
import com.prokhat.io.ProcreateImportResult
import com.prokhat.io.ProcreateSafImporter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

sealed interface ImportUiState {
    data object ReadingPreview : ImportUiState
    data class Ready(val thumbnailBytes: ByteArray?) : ImportUiState
    data class Importing(
        val thumbnailBytes: ByteArray?,
        val completedLayers: Int,
        val totalLayers: Int,
        val currentLayerName: String
    ) : ImportUiState
    data class Completed(val result: ProcreateImportResult) : ImportUiState
    data class Failed(val message: String) : ImportUiState
}

@Composable
fun ProcreateImportDialog(
    uri: Uri,
    galleryDir: String,
    importer: ProcreateSafImporter,
    onOpenArtwork: (artworkId: String) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val stateFlow = remember(uri) { MutableStateFlow<ImportUiState>(ImportUiState.ReadingPreview) }
    val state by stateFlow.collectAsState()

    LaunchedEffect(uri) {
        val thumb = importer.extractThumbnailPng(uri)
        stateFlow.value = ImportUiState.Ready(thumb)
    }

    Dialog(onDismissRequest = {
        if (state !is ImportUiState.Importing) onDismiss()
    }) {
        Surface(
            modifier = Modifier.widthIn(min = 380.dp, max = 560.dp),
            shape = RoundedCornerShape(20.dp),
            color = Color(0xFF1A1C22),
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "Import Procreate Artwork",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold
                )

                val thumbBytes = when (val s = state) {
                    is ImportUiState.Ready -> s.thumbnailBytes
                    is ImportUiState.Importing -> s.thumbnailBytes
                    else -> null
                }

                ThumbnailPreviewBox(thumbBytes, loading = state is ImportUiState.ReadingPreview)

                when (val s = state) {
                    ImportUiState.ReadingPreview -> {
                        Text("Inspecting .procreate archive...", color = Color(0xFFA0A6B4))
                    }

                    is ImportUiState.Ready -> {
                        Text(
                            text = "Streams layers directly into ProKhat storage without duplicating the file.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFA0A6B4)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(onClick = onDismiss) { Text("Cancel") }
                            Spacer(Modifier.width(8.dp))
                            Button(onClick = {
                                stateFlow.value = ImportUiState.Importing(s.thumbnailBytes, 0, 1, "Reading metadata...")
                                scope.launch {
                                    val listener = object : ImportProgressListener {
                                        override fun onProgress(
                                            completedLayers: Int,
                                            totalLayers: Int,
                                            currentLayerName: String
                                        ) {
                                            stateFlow.value = ImportUiState.Importing(
                                                thumbnailBytes = s.thumbnailBytes,
                                                completedLayers = completedLayers,
                                                totalLayers = totalLayers.coerceAtLeast(1),
                                                currentLayerName = currentLayerName
                                            )
                                        }
                                    }
                                    importer.importArtwork(uri, galleryDir, listener)
                                        .onSuccess { res -> stateFlow.value = ImportUiState.Completed(res) }
                                        .onFailure { err ->
                                            stateFlow.value = ImportUiState.Failed(err.message ?: "Import failed")
                                        }
                                }
                            }) {
                                Text("Import Artwork")
                            }
                        }
                    }

                    is ImportUiState.Importing -> {
                        val fraction = (s.completedLayers.toFloat() / s.totalLayers.toFloat()).coerceIn(0f, 1f)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            LinearProgressIndicator(
                                progress = { fraction },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = s.currentLayerName,
                                    color = Color(0xFFD0D5E0),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "${s.completedLayers} / ${s.totalLayers} layers",
                                    color = Color(0xFFA0A6B4)
                                )
                            }
                        }
                    }

                    is ImportUiState.Completed -> {
                        Text(
                            text = "Imported ${s.result.layerCount} layers successfully.",
                            color = Color(0xFF8BE2A8),
                            fontWeight = FontWeight.Medium
                        )
                        s.result.warningSummary?.let { warnings ->
                            CompatibilityWarningCard(warnings)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(onClick = onDismiss) { Text("Close") }
                            Spacer(Modifier.width(8.dp))
                            Button(onClick = { onOpenArtwork(s.result.artworkId) }) {
                                Text("Open Canvas")
                            }
                        }
                    }

                    is ImportUiState.Failed -> {
                        Text(
                            text = s.message,
                            color = Color(0xFFFF7A7A),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            Button(onClick = onDismiss) { Text("Dismiss") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThumbnailPreviewBox(pngBytes: ByteArray?, loading: Boolean) {
    val bitmap = remember(pngBytes) {
        pngBytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(3f / 2f)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF101217)),
        contentAlignment = Alignment.Center
    ) {
        when {
            loading -> CircularProgressIndicator()
            bitmap != null -> Image(
                bitmap = bitmap,
                contentDescription = "Procreate artwork thumbnail",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
            else -> Text("No embedded preview", color = Color(0xFF6B7280))
        }
    }
}

@Composable
private fun CompatibilityWarningCard(summary: String) {
    Surface(
        color = Color(0xFF2D2418),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Compatibility Notes",
                color = Color(0xFFF6C26B),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = summary,
                color = Color(0xFFE6D5B8),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
