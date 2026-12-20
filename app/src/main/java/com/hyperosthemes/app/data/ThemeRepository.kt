package com.hyperosthemes.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.time.Instant
import java.util.concurrent.TimeUnit

class ThemeRepository(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val cacheFile = File(context.filesDir, "catalog_cache.json")
    private val localThemesFile = File(context.filesDir, "local_themes.json")
    private val downloadsMetaFile = File(context.filesDir, "downloads_meta.json")

    fun getRemoteCatalogUrl(): String =
        prefs.getString(KEY_REMOTE_URL, DEFAULT_REMOTE_CATALOG_URL) ?: DEFAULT_REMOTE_CATALOG_URL

    fun setRemoteCatalogUrl(url: String) {
        prefs.edit().putString(KEY_REMOTE_URL, url.trim()).apply()
    }

    fun isLiveGitHubScanEnabled(): Boolean =
        prefs.getBoolean(KEY_LIVE_GITHUB, false)

    fun setLiveGitHubScanEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LIVE_GITHUB, enabled).apply()
    }

    fun isDarkTheme(): Boolean =
        prefs.getBoolean(KEY_DARK_THEME, true)

    fun setDarkTheme(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DARK_THEME, enabled).apply()
    }

    fun getLastSyncTime(): String =
        prefs.getString(KEY_LAST_SYNC, "Henüz senkronize edilmedi") ?: "Henüz senkronize edilmedi"

    fun getFavorites(): Set<String> =
        prefs.getStringSet(KEY_FAVORITES, emptySet())?.toSet() ?: emptySet()

    fun toggleFavorite(themeId: String): Set<String> {
        val updated = getFavorites().toMutableSet()
        if (!updated.add(themeId)) {
            updated.remove(themeId)
        }
        prefs.edit().putStringSet(KEY_FAVORITES, updated).apply()
        return updated
    }

    suspend fun loadInitialCatalog(): ThemeCatalog = withContext(Dispatchers.IO) {
        val base = loadCachedCatalog() ?: loadBundledCatalog()
        val locals = loadLocalThemes()
        mergeCatalog(base, emptyList(), locals, base.sourceSummary)
    }

    suspend fun refreshCatalog(
        remoteUrl: String = getRemoteCatalogUrl(),
        scanGitHub: Boolean = isLiveGitHubScanEnabled()
    ): Result<ThemeCatalog> = withContext(Dispatchers.IO) {
        runCatching {
            val baseCatalog = if (remoteUrl.isNotBlank() && remoteUrl.startsWith("https://")) {
                fetchRemoteJsonCatalog(remoteUrl) ?: loadBundledCatalog()
            } else {
                loadCachedCatalog() ?: loadBundledCatalog()
            }

            val scannedItems = if (scanGitHub) {
                fetchLiveOpenSourceThemes()
            } else {
                emptyList()
            }

            val locals = loadLocalThemes()
            val summary = buildString {
                if (remoteUrl.isNotBlank()) append("Uzak JSON")
                else append("Yerleşik JSON")
                if (scanGitHub && scannedItems.isNotEmpty()) {
                    append(" + ${scannedItems.size} açık kaynak tema")
                }
            }

            val merged = mergeCatalog(baseCatalog, scannedItems, locals, summary)
            saveCache(merged)
            prefs.edit().putString(KEY_LAST_SYNC, formatNow()).apply()
            merged
        }
    }

    fun clearCache() {
        if (cacheFile.exists()) cacheFile.delete()
        prefs.edit().putString(KEY_LAST_SYNC, "Önbellek temizlendi").apply()
    }

    fun loadLocalThemes(): List<ThemeItem> {
        if (!localThemesFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(localThemesFile.readText(Charsets.UTF_8))
            (0 until arr.length()).map { ThemeItem.fromJson(arr.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    fun addLocalTheme(item: ThemeItem) {
        val existing = loadLocalThemes().filterNot { it.id == item.id }.toMutableList()
        existing.add(0, item)
        val arr = JSONArray()
        existing.forEach { arr.put(it.toJson()) }
        localThemesFile.writeText(arr.toString(2), Charsets.UTF_8)
    }

    fun removeLocalTheme(themeId: String) {
        val updated = loadLocalThemes().filterNot { it.id == themeId }
        val arr = JSONArray()
        updated.forEach { arr.put(it.toJson()) }
        localThemesFile.writeText(arr.toString(2), Charsets.UTF_8)
    }

    fun loadDownloads(): List<DownloadedEntry> {
        if (!downloadsMetaFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(downloadsMetaFile.readText(Charsets.UTF_8))
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.getJSONObject(i)
                val path = obj.optString("filePath")
                if (path.isNotBlank() && File(path).exists()) {
                    DownloadedEntry(
                        themeId = obj.optString("themeId"),
                        title = obj.optString("title"),
                        fileName = obj.optString("fileName"),
                        filePath = path,
                        fileSizeBytes = obj.optLong("fileSizeBytes", File(path).length()),
                        downloadedAt = obj.optLong("downloadedAt", System.currentTimeMillis())
                    )
                } else null
            }.sortedByDescending { it.downloadedAt }
        }.getOrDefault(emptyList())
    }

    fun saveDownload(entry: DownloadedEntry) {
        val list = loadDownloads().filterNot { it.filePath == entry.filePath }.toMutableList()
        list.add(0, entry)
        persistDownloads(list)
    }

    fun deleteDownload(entry: DownloadedEntry) {
        File(entry.filePath).delete()
        persistDownloads(loadDownloads().filterNot { it.filePath == entry.filePath })
    }

    private fun persistDownloads(list: List<DownloadedEntry>) {
        val arr = JSONArray()
        list.forEach { d ->
            arr.put(JSONObject().apply {
                put("themeId", d.themeId)
                put("title", d.title)
                put("fileName", d.fileName)
                put("filePath", d.filePath)
                put("fileSizeBytes", d.fileSizeBytes)
                put("downloadedAt", d.downloadedAt)
            })
        }
        downloadsMetaFile.writeText(arr.toString(2), Charsets.UTF_8)
    }

    private fun loadBundledCatalog(): ThemeCatalog {
        val jsonText = context.assets.open("themes.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        return parseCatalog(jsonText)
    }

    private fun loadCachedCatalog(): ThemeCatalog? {
        if (!cacheFile.exists()) return null
        return runCatching { parseCatalog(cacheFile.readText(Charsets.UTF_8)) }.getOrNull()
    }

    private fun saveCache(catalog: ThemeCatalog) {
        val arr = JSONArray()
        catalog.themes.filter { it.sourceType != SourceType.LOCAL }.forEach { arr.put(it.toJson()) }
        val root = JSONObject().apply {
            put("schemaVersion", 1)
            put("generatedAt", catalog.generatedAt)
            put("sourceSummary", catalog.sourceSummary)
            put("themes", arr)
        }
        cacheFile.writeText(root.toString(), Charsets.UTF_8)
    }

    private fun fetchRemoteJsonCatalog(url: String): ThemeCatalog? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "HyperOSThemes-Android/1.0")
            .build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val body = resp.body?.string() ?: return@use null
            parseCatalog(body)
        }
    }

    private fun fetchLiveOpenSourceThemes(): List<ThemeItem> {
        val excluded = listOf(
            "editor", "studio", "maker", "builder", "converter", "extractor",
            "xposed", "lsposed", "libxposed", "applier", "tester", "patcher",
            "bootanim", "crack", "unlock", "composer", "plugin", "extension",
            "magisk", "iconpack2mtz", "iconpack-to-mtz", "downloader", "generator",
            "directory", "module", "font-mtz", "perfect-icons"
        )
        val queries = listOf(
            "\"hyperos\" \"mtz\" theme in:name,description",
            "\"miui\" \"mtz\" theme in:name,description"
        )
        val found = linkedMapOf<String, ThemeItem>()
        for (query in queries) {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = "https://api.github.com/search/repositories?q=$encoded&sort=stars&order=desc&per_page=15"
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "HyperOSThemes-Android/2.0")
                .build()
            runCatching {
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val body = resp.body?.string() ?: return@use
                    val root = JSONObject(body)
                    val items = root.optJSONArray("items") ?: return@use
                    for (i in 0 until items.length()) {
                        val repo = items.getJSONObject(i)
                        if (repo.optBoolean("archived", false)) continue
                        val fullName = repo.optString("full_name")
                        val desc = repo.optString("description", "")
                        val checkText = "$fullName $desc".lowercase()
                        if (excluded.any { it in checkText }) continue
                        val theme = mapGitHubRepoWithPreviews(repo) ?: continue
                        found.putIfAbsent(theme.id, theme)
                    }
                }
            }
        }
        return found.values.toList()
    }

    private fun mapGitHubRepoWithPreviews(repo: JSONObject): ThemeItem? {
        val fullName = repo.optString("full_name").trim()
        if (fullName.isEmpty()) return null
        val branch = repo.optString("default_branch", "main").ifBlank { "main" }
        val treeUrl = "https://api.github.com/repos/$fullName/git/trees/$branch?recursive=1"
        val treeReq = Request.Builder()
            .url(treeUrl)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "HyperOSThemes-Android/2.0")
            .build()

        val previews = mutableListOf<String>()
        var mtzPath: String? = null
        var mtzSize = 0L

        runCatching {
            client.newCall(treeReq).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val body = resp.body?.string() ?: return@use
                val tree = JSONObject(body).optJSONArray("tree") ?: return@use
                for (i in 0 until tree.length()) {
                    val obj = tree.getJSONObject(i)
                    if (obj.optString("type") != "blob") continue
                    val path = obj.optString("path")
                    val low = path.lowercase()
                    if (mtzPath == null && low.endsWith(".mtz")) {
                        mtzPath = path
                        mtzSize = obj.optLong("size", 0L)
                    } else if (
                        previews.size < 6 &&
                        (low.contains("preview") || low.contains("screenshot")) &&
                        (low.endsWith(".png") || low.endsWith(".jpg") || low.endsWith(".jpeg") || low.endsWith(".webp"))
                    ) {
                        previews.add("https://raw.githubusercontent.com/$fullName/$branch/$path")
                    }
                }
            }
        }

        // Skip repos without real screenshots
        if (previews.isEmpty()) return null

        val name = repo.optString("name", fullName)
        val desc = repo.optString("description", "").takeIf { it != "null" }.orEmpty()
        val owner = repo.optJSONObject("owner")?.optString("login", "Topluluk") ?: "Topluluk"
        val licenseObj = repo.optJSONObject("license")
        val license = licenseObj?.optString("spdx_id", "Açık Kaynak")
            ?.takeIf { it.isNotBlank() && it != "NOASSERTION" && it != "null" }
            ?: "Açık Kaynak"
        val combined = "$name $desc".lowercase()
        val categories = inferCategories(combined)
        val id = "gh-${fullName.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')}"
        val cleanTitle = name.replace(Regex("[-_]+"), " ").trim()
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }

        return ThemeItem(
            id = id,
            title = cleanTitle,
            author = owner,
            description = desc.ifBlank { "$owner tarafından paylaşılan ekran görüntülü HyperOS/MIUI teması." },
            categories = categories,
            tags = (listOf("tema", "ekran-goruntulu") + categories.map { it.lowercase() }).distinct(),
            version = "GitHub",
            romSupport = inferRom(combined),
            sourceType = SourceType.OPEN_SOURCE,
            sourceName = "GitHub",
            license = license,
            stars = repo.optInt("stargazers_count", 0),
            fileSizeBytes = mtzSize,
            updatedAt = repo.optString("pushed_at", "").take(10),
            previewImages = previews,
            downloadUrl = mtzPath?.let { "https://raw.githubusercontent.com/$fullName/$branch/$it" } ?: "",
            storeUrl = "",
            repoUrl = repo.optString("html_url", "https://github.com/$fullName"),
            accentHex = pickAccentColor(id),
            secondaryHex = "#0F172A"
        )
    }

    private fun mergeCatalog(
        base: ThemeCatalog,
        liveGitHub: List<ThemeItem>,
        locals: List<ThemeItem>,
        summary: String
    ): ThemeCatalog {
        val byId = linkedMapOf<String, ThemeItem>()
        locals.forEach { byId[it.id] = it }
        base.themes.forEach { byId.putIfAbsent(it.id, it) }
        liveGitHub.forEach { byId.putIfAbsent(it.id, it) }
        return ThemeCatalog(
            generatedAt = Instant.now().toString(),
            sourceSummary = summary,
            themes = byId.values.toList()
        )
    }

    private fun parseCatalog(jsonText: String): ThemeCatalog {
        val root = JSONObject(jsonText)
        val arr = root.optJSONArray("themes") ?: JSONArray()
        val list = (0 until arr.length()).map { ThemeItem.fromJson(arr.getJSONObject(it)) }
        return ThemeCatalog(
            generatedAt = root.optString("generatedAt", ""),
            sourceSummary = root.optString("sourceSummary", "HyperOSThemes Katalog"),
            themes = list
        )
    }

    private fun inferCategories(text: String): List<String> {
        val rules = listOf(
            "AMOLED" to listOf("amoled", "oled", "pure black"),
            "Koyu Mod" to listOf("dark", "night", "black", "koyu"),
            "Minimal" to listOf("minimal", "clean", "simple", "lite", "sade"),
            "iOS Tarzı" to listOf("ios", "iphone", "apple", "glass"),
            "İkon Paketi" to listOf("icon", "ikon", "glyph"),
            "Kilit Ekranı" to listOf("lockscreen", "lock screen", "aod", "depth"),
            "Kontrol Merkezi" to listOf("control center", "status bar", "qs"),
            "Renkli" to listOf("neon", "gradient", "cyber", "color"),
            "Material" to listOf("material", "monet", "pixel", "aosp")
        )
        val result = rules.filter { (_, kws) -> kws.any { it in text } }.map { it.first }
        return result.ifEmpty { listOf("Genel") }.take(3)
    }

    private fun inferRom(text: String): String {
        val cn = "china" in text || "cn rom" in text
        val global = "global" in text || "eea" in text
        return when {
            cn && global -> "Global & Çin"
            global -> "Global"
            cn -> "Çin ROM"
            else -> "Belirtilmedi"
        }
    }

    private fun pickAccentColor(seed: String): String {
        val palette = listOf("#38BDF8", "#818CF8", "#A78BFA", "#34D399", "#F472B6", "#FB923C", "#2DD4BF")
        return palette[(seed.hashCode() and Int.MAX_VALUE) % palette.size]
    }

    private fun formatNow(): String {
        val cal = java.util.Calendar.getInstance()
        return String.format(
            "%02d:%02d • %02d.%02d.%04d",
            cal.get(java.util.Calendar.HOUR_OF_DAY),
            cal.get(java.util.Calendar.MINUTE),
            cal.get(java.util.Calendar.DAY_OF_MONTH),
            cal.get(java.util.Calendar.MONTH) + 1,
            cal.get(java.util.Calendar.YEAR)
        )
    }

    companion object {
        const val DEFAULT_REMOTE_CATALOG_URL =
            "https://raw.githubusercontent.com/kutaykut/HyperOSThemes/main/catalog/themes.json"
        private const val PREFS_NAME = "hyperosthemes_prefs_v2"
        private const val KEY_REMOTE_URL = "remote_catalog_url"
        private const val KEY_LIVE_GITHUB = "live_github_scan"
        private const val KEY_DARK_THEME = "dark_theme"
        private const val KEY_LAST_SYNC = "last_sync"
        private const val KEY_FAVORITES = "favorites"
    }
}
