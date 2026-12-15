package com.prokhat.io

import com.prokhat.ProKhatNativeLoader
import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface ImportProgressListener {
    fun onProgress(completedLayers: Int, totalLayers: Int, currentLayerName: String)
}

data class ProcreateImportResult(
    val artworkId: String,
    val layerCount: Int,
    val warningSummary: String?
)

class ProcreateSafImporter(private val context: Context) {
    init { ProKhatNativeLoader.ensureLoaded() }


    suspend fun extractThumbnailPng(uri: Uri): ByteArray? = withContext(Dispatchers.IO) {
        val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return@withContext null
        val rawFd = pfd.detachFd()
        nativeReadProcreateThumbnail(rawFd)
    }

    suspend fun importArtwork(
        uri: Uri,
        galleryDir: String,
        listener: ImportProgressListener
    ): Result<ProcreateImportResult> = withContext(Dispatchers.IO) {
        runCatching {
            val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                ?: error("Unable to open document URI: $uri")
            val rawFd = pfd.detachFd()
            val payload = nativeImportProcreateFd(rawFd, galleryDir, listener)
            val parts = payload.split("|", limit = 4)
            if (parts.firstOrNull() != "OK" || parts.size < 4) {
                error(parts.getOrNull(1) ?: "Unknown native import failure")
            }
            ProcreateImportResult(
                artworkId = parts[1],
                layerCount = parts[2].toInt(),
                warningSummary = parts[3].takeIf { it.isNotBlank() }
            )
        }
    }

    private external fun nativeReadProcreateThumbnail(rawFd: Int): ByteArray?
    private external fun nativeImportProcreateFd(
        rawFd: Int,
        galleryDir: String,
        listener: ImportProgressListener
    ): String
}
