package com.shortdramamaker.ai.core.media

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.shortdramamaker.ai.core.model.Script
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

enum class ShareTarget(val label: String, val packageName: String?) {
    SYSTEM("More…", null),
    TIKTOK("TikTok", "com.zhiliaoapp.musically"),
    INSTAGRAM("Instagram", "com.instagram.android"),
    FACEBOOK("Facebook", "com.facebook.katana"),
    WHATSAPP("WhatsApp", "com.whatsapp"),
    YOUTUBE("YouTube", "com.google.android.youtube"),
}

object MediaExport {
    private val http by lazy { OkHttpClient() }

    /** Downloads a signed media URL into the app cache. */
    suspend fun download(context: Context, url: String, fileName: String): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val out = File(dir, fileName)
        http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            check(resp.isSuccessful) { "Download failed (${resp.code})" }
            resp.body!!.byteStream().use { input -> out.outputStream().use { input.copyTo(it) } }
        }
        out
    }

    /** Saves a video into the gallery (Movies/ShortDramaMaker). API 29+ needs no permission;
     * API 26-28 uses WRITE_EXTERNAL_STORAGE (declared with maxSdkVersion=28). */
    suspend fun saveToGallery(context: Context, file: File, mime: String = "video/mp4"): Uri? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/ShortDramaMaker")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val collection = if (Build.VERSION.SDK_INT >= 29) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val uri = resolver.insert(collection, values) ?: return@withContext null
        resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
        if (Build.VERSION.SDK_INT >= 29) {
            values.clear(); values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        uri
    }

    fun shareUri(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.files", file)

    fun isInstalled(context: Context, pkg: String): Boolean = try {
        context.packageManager.getPackageInfo(pkg, 0); true
    } catch (_: PackageManager.NameNotFoundException) { false }

    /** Opens the target app's share sheet with the video, falling back to Android's chooser. */
    fun share(context: Context, file: File, target: ShareTarget, mime: String = "video/mp4", caption: String? = null) {
        val uri = shareUri(context, file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            caption?.let { putExtra(Intent.EXTRA_TEXT, it) }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val pkg = target.packageName
        val intent = if (pkg != null && isInstalled(context, pkg)) send.setPackage(pkg)
        else Intent.createChooser(send, "Share your drama")
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun scriptAsText(script: Script): String = buildString {
        appendLine(script.title.uppercase()); appendLine()
        appendLine(script.summary); appendLine()
        script.scenes.forEach { s ->
            appendLine("SCENE ${s.number} — ${s.location} (${s.durationS}s)")
            appendLine("[${s.cameraAngle.replace('_', ' ')}] ${s.description}")
            s.dialogue.forEach { d -> appendLine("  ${d.character.uppercase()} (${d.emotion}): ${d.line}") }
            appendLine()
        }
        appendLine("ENDING: ${script.ending}")
        script.cliffhanger?.let { appendLine("CLIFFHANGER: $it") }
    }

    /** Simple A4 PDF of the script using the platform PdfDocument API. */
    suspend fun scriptAsPdf(context: Context, script: Script): File = withContext(Dispatchers.IO) {
        val doc = PdfDocument()
        val paint = Paint().apply { textSize = 11f; isAntiAlias = true }
        val lines = scriptAsText(script).lines().flatMap { wrap(it, 90) }
        val perPage = 60
        lines.chunked(perPage).forEachIndexed { i, chunk ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, i + 1).create())
            chunk.forEachIndexed { j, line -> page.canvas.drawText(line, 40f, 50f + j * 12.5f, paint) }
            doc.finishPage(page)
        }
        val out = File(File(context.cacheDir, "exports").apply { mkdirs() }, "script.pdf")
        out.outputStream().use { doc.writeTo(it) }
        doc.close()
        out
    }

    private fun wrap(s: String, width: Int): List<String> =
        if (s.length <= width) listOf(s) else s.chunked(width)
}
