package com.hyperosthemes.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hyperosthemes.app.data.DownloadManagerHelper
import com.hyperosthemes.app.data.DownloadedEntry
import com.hyperosthemes.app.data.MtzParser
import com.hyperosthemes.app.data.QuickFilter
import com.hyperosthemes.app.data.SortOption
import com.hyperosthemes.app.data.SourceType
import com.hyperosthemes.app.data.ThemeCatalog
import com.hyperosthemes.app.data.ThemeItem
import com.hyperosthemes.app.data.ThemeRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class StoreUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val catalog: ThemeCatalog = ThemeCatalog("", "Yükleniyor...", emptyList()),
    val searchQuery: String = "",
    val selectedCategory: String? = null,
    val selectedFilter: QuickFilter = QuickFilter.ALL,
    val sortOption: SortOption = SortOption.POPULAR,
    val favorites: Set<String> = emptySet(),
    val downloads: List<DownloadedEntry> = emptyList(),
    val activeDownloadId: String? = null,
    val downloadProgress: Float = 0f,
    val selectedTheme: ThemeItem? = null,
    val remoteCatalogUrl: String = "",
    val liveGitHubScanEnabled: Boolean = true,
    val darkTheme: Boolean = true,
    val lastSyncTime: String = "",
    val statusMessage: String? = null
) {
    val autoCategories: List<Pair<String, Int>>
        get() = catalog.autoCategories

    val filteredThemes: List<ThemeItem>
        get() {
            val q = searchQuery.trim().lowercase()
            return catalog.themes
                .filter { item ->
                    val matchesCategory = selectedCategory == null || item.categories.any {
                        it.equals(selectedCategory, ignoreCase = true)
                    }
                    val matchesFilter = when (selectedFilter) {
                        QuickFilter.ALL -> true
                        QuickFilter.DOWNLOADABLE -> item.hasDownload
                        QuickFilter.OPEN_SOURCE -> item.sourceType == SourceType.OPEN_SOURCE
                        QuickFilter.CURATED -> item.sourceType == SourceType.CURATED
                        QuickFilter.LOCAL -> item.sourceType == SourceType.LOCAL
                        QuickFilter.GLOBAL -> item.romSupport.contains("Global", ignoreCase = true)
                    }
                    val matchesSearch = q.isEmpty() ||
                        item.title.lowercase().contains(q) ||
                        item.author.lowercase().contains(q) ||
                        item.description.lowercase().contains(q) ||
                        item.tags.any { it.lowercase().contains(q) } ||
                        item.categories.any { it.lowercase().contains(q) }
                    matchesCategory && matchesFilter && matchesSearch
                }
                .let { list ->
                    when (sortOption) {
                        SortOption.POPULAR -> list.sortedWith(
                            compareByDescending<ThemeItem> { it.stars }.thenByDescending { it.updatedAt }
                        )
                        SortOption.NEWEST -> list.sortedWith(
                            compareByDescending<ThemeItem> { it.updatedAt }.thenByDescending { it.stars }
                        )
                        SortOption.SIZE_ASC -> list.sortedWith(
                            compareBy<ThemeItem> { if (it.fileSizeBytes <= 0L) Long.MAX_VALUE else it.fileSizeBytes }
                        )
                        SortOption.TITLE -> list.sortedBy { it.title.lowercase() }
                    }
                }
        }

    val favoriteThemes: List<ThemeItem>
        get() = catalog.themes.filter { it.id in favorites }
}

class ThemeStoreViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = ThemeRepository(application.applicationContext)
    private val downloader = DownloadManagerHelper(application.applicationContext)

    private val _uiState = MutableStateFlow(
        StoreUiState(
            favorites = repo.getFavorites(),
            downloads = repo.loadDownloads(),
            remoteCatalogUrl = repo.getRemoteCatalogUrl(),
            liveGitHubScanEnabled = repo.isLiveGitHubScanEnabled(),
            darkTheme = repo.isDarkTheme(),
            lastSyncTime = repo.getLastSyncTime()
        )
    )
    val uiState: StateFlow<StoreUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val initial = repo.loadInitialCatalog()
            _uiState.update { it.copy(isLoading = false, catalog = initial) }
            // Silently check for updates if live GitHub scan or remote JSON is enabled
            if (repo.isLiveGitHubScanEnabled() || repo.getRemoteCatalogUrl().isNotBlank()) {
                refreshCatalog(silent = true)
            }
        }
    }

    fun refreshCatalog(silent: Boolean = false) {
        if (_uiState.value.isRefreshing) return
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true) }
            val result = repo.refreshCatalog(
                remoteUrl = _uiState.value.remoteCatalogUrl,
                scanGitHub = _uiState.value.liveGitHubScanEnabled
            )
            result.onSuccess { catalog ->
                _uiState.update {
                    it.copy(
                        isRefreshing = false,
                        catalog = catalog,
                        lastSyncTime = repo.getLastSyncTime(),
                        statusMessage = if (silent) null else "Katalog güncellendi (${catalog.themes.size} tema)"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isRefreshing = false,
                        statusMessage = if (silent) null else "Güncelleme hatası: ${err.message}"
                    )
                }
            }
        }
    }

    fun updateSearch(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun selectCategory(category: String?) {
        _uiState.update { it.copy(selectedCategory = category) }
    }

    fun selectFilter(filter: QuickFilter) {
        _uiState.update { it.copy(selectedFilter = filter) }
    }

    fun selectSort(sort: SortOption) {
        _uiState.update { it.copy(sortOption = sort) }
    }

    fun openThemeDetail(theme: ThemeItem) {
        _uiState.update { it.copy(selectedTheme = theme) }
    }

    fun closeThemeDetail() {
        _uiState.update { it.copy(selectedTheme = null) }
    }

    fun toggleFavorite(themeId: String) {
        val updated = repo.toggleFavorite(themeId)
        _uiState.update { it.copy(favorites = updated) }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun updateRemoteCatalogUrl(url: String) {
        repo.setRemoteCatalogUrl(url)
        _uiState.update { it.copy(remoteCatalogUrl = url.trim(), statusMessage = "Katalog adresi kaydedildi.") }
    }

    fun setLiveGitHubScan(enabled: Boolean) {
        repo.setLiveGitHubScanEnabled(enabled)
        _uiState.update { it.copy(liveGitHubScanEnabled = enabled) }
    }

    fun setDarkTheme(enabled: Boolean) {
        repo.setDarkTheme(enabled)
        _uiState.update { it.copy(darkTheme = enabled) }
    }

    fun clearCache() {
        repo.clearCache()
        _uiState.update {
            it.copy(
                lastSyncTime = repo.getLastSyncTime(),
                statusMessage = "Önbellek temizlendi. Yenileyerek tekrar çekebilirsin."
            )
        }
    }

    fun downloadTheme(theme: ThemeItem) {
        if (!theme.localFilePath.isNullOrBlank()) {
            openLocalFile(theme.localFilePath)
            return
        }
        if (theme.downloadUrl.isBlank()) {
            _uiState.update { it.copy(statusMessage = "Bu tema için doğrudan MTZ indirme linki yok.") }
            return
        }
        if (_uiState.value.activeDownloadId != null) return

        viewModelScope.launch {
            _uiState.update { it.copy(activeDownloadId = theme.id, downloadProgress = 0f) }
            val result = downloader.downloadThemeFile(theme) { p ->
                _uiState.update { it.copy(downloadProgress = p) }
            }
            result.onSuccess { entry ->
                repo.saveDownload(entry)
                _uiState.update {
                    it.copy(
                        activeDownloadId = null,
                        downloadProgress = 0f,
                        downloads = repo.loadDownloads(),
                        statusMessage = "İndirildi: ${entry.fileName}"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        activeDownloadId = null,
                        downloadProgress = 0f,
                        statusMessage = "İndirme hatası: ${err.message}"
                    )
                }
            }
        }
    }

    fun importLocalMtz(uri: Uri) {
        viewModelScope.launch {
            val res = MtzParser.importFromUri(getApplication(), uri)
            res.onSuccess { item ->
                repo.addLocalTheme(item)
                val reloaded = repo.loadInitialCatalog()
                _uiState.update {
                    it.copy(
                        catalog = reloaded,
                        selectedTheme = item,
                        statusMessage = "Yerel tema eklendi: ${item.title}"
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(statusMessage = "İçe aktarma hatası: ${err.message}") }
            }
        }
    }

    fun deleteDownload(entry: DownloadedEntry) {
        repo.deleteDownload(entry)
        _uiState.update { it.copy(downloads = repo.loadDownloads(), statusMessage = "Dosya silindi.") }
    }

    fun deleteLocalTheme(theme: ThemeItem) {
        theme.localFilePath?.let { java.io.File(it).delete() }
        repo.removeLocalTheme(theme.id)
        viewModelScope.launch {
            val reloaded = repo.loadInitialCatalog()
            _uiState.update {
                it.copy(
                    catalog = reloaded,
                    selectedTheme = if (it.selectedTheme?.id == theme.id) null else it.selectedTheme,
                    statusMessage = "Yerel tema kaldırıldı."
                )
            }
        }
    }

    fun openLocalFile(filePath: String) {
        downloader.openThemeFile(filePath).onFailure { err ->
            _uiState.update { it.copy(statusMessage = "Açılamadı: ${err.message}") }
        }
    }

    fun shareLocalFile(filePath: String, title: String) {
        downloader.shareThemeFile(filePath, title).onFailure { err ->
            _uiState.update { it.copy(statusMessage = "Paylaşılamadı: ${err.message}") }
        }
    }

    fun openUrl(url: String) {
        downloader.openExternalUrl(url).onFailure { err ->
            _uiState.update { it.copy(statusMessage = "Bağlantı açılamadı: ${err.message}") }
        }
    }

    fun openXiaomiThemes() {
        downloader.openXiaomiThemeStore().onFailure { err ->
            _uiState.update { it.copy(statusMessage = err.message ?: "Xiaomi Temalar açılamadı.") }
        }
    }
}
