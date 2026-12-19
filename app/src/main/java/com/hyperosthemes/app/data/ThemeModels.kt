package com.hyperosthemes.app.data

import org.json.JSONArray
import org.json.JSONObject

enum class SourceType(val label: String) {
    OPEN_SOURCE("Açık Kaynak"),
    CURATED("JSON Katalog"),
    LOCAL("Yerel MTZ");

    companion object {
        fun fromRaw(raw: String): SourceType = when (raw.uppercase()) {
            "OPEN_SOURCE" -> OPEN_SOURCE
            "LOCAL" -> LOCAL
            else -> CURATED
        }
    }
}

enum class SortOption(val label: String) {
    POPULAR("Popüler"),
    NEWEST("En Yeni"),
    SIZE_ASC("En Küçük Boyut"),
    TITLE("A → Z")
}

enum class QuickFilter(val label: String) {
    ALL("Tümü"),
    DOWNLOADABLE("İndirilebilir"),
    OPEN_SOURCE("Açık Kaynak"),
    CURATED("Katalog"),
    LOCAL("Yerel İçe Aktarılan"),
    GLOBAL("Global ROM")
}

data class ThemeItem(
    val id: String,
    val title: String,
    val author: String,
    val description: String,
    val categories: List<String>,
    val tags: List<String>,
    val version: String,
    val romSupport: String,
    val sourceType: SourceType,
    val sourceName: String,
    val license: String,
    val stars: Int,
    val fileSizeBytes: Long,
    val updatedAt: String,
    val previewImages: List<String>,
    val downloadUrl: String,
    val storeUrl: String,
    val repoUrl: String,
    val accentHex: String = "#38BDF8",
    val secondaryHex: String = "#0F172A",
    val localFilePath: String? = null
) {
    val hasDownload: Boolean
        get() = downloadUrl.isNotBlank() || !localFilePath.isNullOrBlank()

    val hasStoreLink: Boolean
        get() = storeUrl.isNotBlank()

    val formattedSize: String
        get() = when {
            fileSizeBytes <= 0L -> "Bilgi yok"
            fileSizeBytes < 1024L * 1024L -> "${fileSizeBytes / 1024L} KB"
            else -> String.format("%.1f MB", fileSizeBytes / (1024.0 * 1024.0))
        }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("author", author)
        put("description", description)
        put("categories", JSONArray(categories))
        put("tags", JSONArray(tags))
        put("version", version)
        put("romSupport", romSupport)
        put("sourceType", sourceType.name)
        put("sourceName", sourceName)
        put("license", license)
        put("stars", stars)
        put("fileSizeBytes", fileSizeBytes)
        put("updatedAt", updatedAt)
        put("previewImages", JSONArray(previewImages))
        put("downloadUrl", downloadUrl)
        put("storeUrl", storeUrl)
        put("repoUrl", repoUrl)
        put("accentHex", accentHex)
        put("secondaryHex", secondaryHex)
        if (!localFilePath.isNullOrBlank()) {
            put("localFilePath", localFilePath)
        }
    }

    companion object {
        fun fromJson(obj: JSONObject): ThemeItem {
            val id = obj.optString("id").ifBlank {
                "theme-${obj.optString("title", "item").lowercase().replace(Regex("[^a-z0-9]+"), "-")}"
            }
            return ThemeItem(
                id = id,
                title = obj.optString("title", "Adsız Tema").ifBlank { "Adsız Tema" },
                author = obj.optString("author", "Topluluk").ifBlank { "Topluluk" },
                description = obj.optString("description", "").ifBlank { "Açıklama bulunmuyor." },
                categories = obj.optJSONArray("categories").toStringList().ifEmpty { listOf("Genel") },
                tags = obj.optJSONArray("tags").toStringList(),
                version = obj.optString("version", "1.0"),
                romSupport = obj.optString("romSupport", "Belirtilmedi"),
                sourceType = SourceType.fromRaw(obj.optString("sourceType", "CURATED")),
                sourceName = obj.optString("sourceName", "HyperOSThemes"),
                license = obj.optString("license", "Ücretsiz"),
                stars = obj.optInt("stars", 0),
                fileSizeBytes = obj.optLong("fileSizeBytes", 0L),
                updatedAt = obj.optString("updatedAt", ""),
                previewImages = obj.optJSONArray("previewImages").toStringList(),
                downloadUrl = obj.optString("downloadUrl", ""),
                storeUrl = obj.optString("storeUrl", ""),
                repoUrl = obj.optString("repoUrl", ""),
                accentHex = obj.optString("accentHex", "#38BDF8").ifBlank { "#38BDF8" },
                secondaryHex = obj.optString("secondaryHex", "#0F172A").ifBlank { "#0F172A" },
                localFilePath = obj.optString("localFilePath", "").ifBlank { null }
            )
        }
    }
}

data class ThemeCatalog(
    val generatedAt: String,
    val sourceSummary: String,
    val themes: List<ThemeItem>
) {
    val autoCategories: List<Pair<String, Int>>
        get() {
            val counts = linkedMapOf<String, Int>()
            themes.forEach { item ->
                item.categories.forEach { cat ->
                    val normalized = cat.trim()
                    if (normalized.isNotEmpty()) {
                        counts[normalized] = (counts[normalized] ?: 0) + 1
                    }
                }
            }
            return counts.entries
                .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                .map { it.key to it.value }
        }
}

data class DownloadedEntry(
    val themeId: String,
    val title: String,
    val fileName: String,
    val filePath: String,
    val fileSizeBytes: Long,
    val downloadedAt: Long
)

private fun JSONArray?.toStringList(): List<String> {
    if (this == null) return emptyList()
    val result = mutableListOf<String>()
    for (i in 0 until length()) {
        val value = optString(i).trim()
        if (value.isNotEmpty()) result.add(value)
    }
    return result
}
