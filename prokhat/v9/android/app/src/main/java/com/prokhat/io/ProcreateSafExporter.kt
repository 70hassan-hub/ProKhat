package com.prokhat.io

import com.prokhat.ProKhatNativeLoader
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class ProcreateSafExporter(private val context: Context) {
    init { ProKhatNativeLoader.ensureLoaded() }


    fun buildCreateDocumentIntent(artworkName: String): Intent {
        val safeName = artworkName
            .replace(Regex("[^A-Za-z0-9._ -]"), "_")
            .trim()
            .ifEmpty { "Artwork" }
        return Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_TITLE, "$safeName.procreate")
        }
    }

    suspend fun exportToSafUri(
        artworkDir: String,
        targetUri: Uri,
        fileStem: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val staged = prepareStagingFile(fileStem)
        runCatching {
            val status = nativeExportProcreatePath(artworkDir, staged.absolutePath)
            if (status != "OK") error(status.removePrefix("ERR|"))

            context.contentResolver.openOutputStream(targetUri, "w")?.use { out ->
                staged.inputStream().use { input -> input.copyTo(out, bufferSize = 64 * 1024) }
                out.flush()
            } ?: error("Unable to open SAF output stream for $targetUri")
        }.also {
            staged.delete()
        }
    }

    suspend fun exportForShareSheet(
        artworkDir: String,
        fileStem: String
    ): Result<Intent> = withContext(Dispatchers.IO) {
        runCatching {
            val staged = prepareStagingFile(fileStem)
            val status = nativeExportProcreatePath(artworkDir, staged.absolutePath)
            if (status != "OK") {
                staged.delete()
                error(status.removePrefix("ERR|"))
            }

            val shareUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                staged
            )
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/octet-stream"
                putExtra(Intent.EXTRA_STREAM, shareUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            Intent.createChooser(sendIntent, "Share .procreate Artwork")
        }
    }

    private fun prepareStagingFile(fileStem: String): File {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val cutoff = System.currentTimeMillis() - 12L * 3_600_000L
        exportDir.listFiles()?.forEach { if (it.lastModified() < cutoff) it.delete() }
        val clean = fileStem.replace(Regex("[^A-Za-z0-9._-]"), "_").ifEmpty { "Artwork" }
        return File(exportDir, "$clean.procreate")
    }

    private external fun nativeExportProcreatePath(
        artworkDir: String,
        outputProcreatePath: String
    ): String
}
