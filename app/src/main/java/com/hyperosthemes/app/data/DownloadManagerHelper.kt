package com.hyperosthemes.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

class DownloadManagerHelper(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun downloadThemeFile(
        theme: ThemeItem,
        onProgress: (Float) -> Unit
    ): Result<DownloadedEntry> = withContext(Dispatchers.IO) {
        runCatching {
            val url = theme.downloadUrl
            require(url.startsWith("https://")) { "Geçerli bir indirme bağlantısı bulunmuyor." }

            val targetDir = File(context.getExternalFilesDir(null), "themes").apply { mkdirs() }
            val ext = when {
                url.substringBefore('?').endsWith(".mtz", true) -> ".mtz"
                url.substringBefore('?').endsWith(".zip", true) -> ".zip"
                else -> ".mtz"
            }
            val safeName = theme.title.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "theme" }
            val fileName = "${safeName}_${theme.version.replace(Regex("[^a-zA-Z0-9._-]"), "_")}$ext"
            val destFile = File(targetDir, fileName)

            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "HyperOSThemes-Android/1.0")
                .build()

            client.newCall(request).execute().use { resp ->
                check(resp.isSuccessful) { "İndirme başarısız (HTTP ${resp.code})" }
                val body = resp.body ?: error("Sunucudan boş yanıt alındı.")
                val total = body.contentLength()
                var downloaded = 0L

                body.byteStream().use { input ->
                    FileOutputStream(destFile).use { output ->
                        val buffer = ByteArray(8 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (total > 0) {
                                onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
            }

            onProgress(1f)
            DownloadedEntry(
                themeId = theme.id,
                title = theme.title,
                fileName = destFile.name,
                filePath = destFile.absolutePath,
                fileSizeBytes = destFile.length(),
                downloadedAt = System.currentTimeMillis()
            )
        }
    }

    fun openThemeFile(filePath: String): Result<Unit> = runCatching {
        val file = File(filePath)
        require(file.exists()) { "Dosya bulunamadı." }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val mime = if (file.extension.equals("zip", true)) "application/zip"
        else MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase())
            ?: "application/octet-stream"

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Tema dosyasını aç"))
    }

    fun shareThemeFile(filePath: String, title: String): Result<Unit> = runCatching {
        val file = File(filePath)
        require(file.exists()) { "Dosya bulunamadı." }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "MTZ dosyasını paylaş"))
    }

    fun openExternalUrl(url: String): Result<Unit> = runCatching {
        require(url.isNotBlank()) { "Bağlantı bulunamadı." }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun openXiaomiThemeStore(): Result<Unit> = runCatching {
        val launchIntent = context.packageManager.getLaunchIntentForPackage("com.android.thememanager")
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
        } else {
            error("Bu cihazda Xiaomi Temalar uygulaması bulunamadı.")
        }
    }
}
