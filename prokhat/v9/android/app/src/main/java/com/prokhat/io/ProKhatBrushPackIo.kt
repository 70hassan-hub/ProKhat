package com.prokhat.io

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Zero-GMS Android Storage Access Framework (SAF) helper to back up and share
 * custom `.prokhat-brushes.json` calligraphy packs via HarmonyOS Files or Huawei Share.
 */
object ProKhatBrushPackIo {

    fun buildExportSetIntent(setName: String): Intent {
        val safe = setName
            .replace(Regex("[^A-Za-z0-9._ -]"), "_")
            .trim()
            .ifEmpty { "CalligraphySet" }
        return Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "$safe.prokhat-brushes.json")
        }
    }

    fun buildImportSetIntent(): Intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = "*/*"
        putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/json", "application/octet-stream"))
    }

    suspend fun writeBrushPackJson(context: Context, uri: Uri, json: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                    out.flush()
                } ?: error("Could not open SAF output stream for $uri")
            }
        }

    suspend fun readBrushPackJson(context: Context, uri: Uri): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    input.bufferedReader(Charsets.UTF_8).readText()
                } ?: error("Could not open SAF input stream for $uri")
            }
        }
}
