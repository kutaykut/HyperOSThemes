package com.hyperosthemes.app.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipInputStream

object MtzParser {

    suspend fun importFromUri(context: Context, uri: Uri): Result<ThemeItem> = withContext(Dispatchers.IO) {
        runCatching {
            val displayName = queryFileName(context, uri) ?: "yerel_tema.mtz"
            val importDir = File(context.filesDir, "imported").apply { mkdirs() }
            val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val destFile = File(importDir, "${System.currentTimeMillis()}_$safeName")

            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output -> input.copyTo(output) }
            } ?: error("Dosya okunamadı.")

            var title = displayName.substringBeforeLast('.').replace('_', ' ')
            var author = "Yerel Dosya"
            var version = "1.0"
            var description = "Cihazdan içe aktarılan yerel MTZ/ZIP tema paketi."
            val previewPaths = mutableListOf<String>()
            val previewDir = File(context.cacheDir, "previews").apply { mkdirs() }

            runCatching {
                ZipInputStream(destFile.inputStream()).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null) {
                        val entryName = entry.name.lowercase()
                        if (!entry.isDirectory && entryName.endsWith("description.xml")) {
                            val xml = zip.bufferedReader(Charsets.UTF_8).readText()
                            extractTag(xml, "title")?.let { if (it.isNotBlank()) title = it }
                            extractTag(xml, "author")?.let { if (it.isNotBlank()) author = it }
                            extractTag(xml, "version")?.let { if (it.isNotBlank()) version = it }
                            extractTag(xml, "description")?.let { if (it.isNotBlank()) description = it }
                        } else if (
                            !entry.isDirectory &&
                            entryName.startsWith("preview/") &&
                            (entryName.endsWith(".jpg") || entryName.endsWith(".png") || entryName.endsWith(".jpeg")) &&
                            previewPaths.size < 4
                        ) {
                            val outPreview = File(previewDir, "${destFile.nameWithoutExtension}_${previewPaths.size}.jpg")
                            FileOutputStream(outPreview).use { out -> zip.copyTo(out) }
                            previewPaths.add(outPreview.absolutePath)
                        }
                        zip.closeEntry()
                        entry = zip.nextEntry
                    }
                }
            }

            ThemeItem(
                id = "local-${UUID.randomUUID().toString().take(8)}",
                title = title.ifBlank { "Yerel Tema" },
                author = author,
                description = description,
                categories = listOf("Yerel MTZ"),
                tags = listOf("mtz", "yerel"),
                version = version,
                romSupport = "Yerel Paket",
                sourceType = SourceType.LOCAL,
                sourceName = "Cihazdan İçe Aktarıldı",
                license = "Kullanıcı Dosyası",
                stars = 0,
                fileSizeBytes = destFile.length(),
                updatedAt = "Yerel",
                previewImages = previewPaths,
                downloadUrl = "",
                storeUrl = "",
                repoUrl = "",
                accentHex = "#34D399",
                secondaryHex = "#0B241E",
                localFilePath = destFile.absolutePath
            )
        }
    }

    private fun extractTag(xml: String, tag: String): String? {
        val regex = Regex("<$tag[^>]*>(.*?)</$tag>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        return regex.find(xml)?.groupValues?.getOrNull(1)
            ?.replace(Regex("<!\\[CDATA\\[(.*?)]]>", RegexOption.DOT_MATCHES_ALL), "$1")
            ?.trim()
    }

    private fun queryFileName(context: Context, uri: Uri): String? {
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }
}
