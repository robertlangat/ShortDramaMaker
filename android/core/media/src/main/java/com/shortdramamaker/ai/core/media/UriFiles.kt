package com.shortdramamaker.ai.core.media

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object UriFiles {
    /** Copies picked content (photo picker / document picker) into the cache for upload. */
    suspend fun copyToCache(context: Context, uri: Uri): Pair<File, String> = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: "upload"
        val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val out = File(File(context.cacheDir, "uploads").apply { mkdirs() }, "${System.currentTimeMillis()}_$safe")
        resolver.openInputStream(uri)?.use { input -> out.outputStream().use { input.copyTo(it) } }
            ?: error("Could not read the selected file")
        out to mime
    }
}
