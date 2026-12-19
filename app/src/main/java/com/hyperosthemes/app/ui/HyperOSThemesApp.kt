package com.hyperosthemes.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hyperosthemes.app.ui.components.CategoriesScreen
import com.hyperosthemes.app.ui.components.DownloadsScreen
import com.hyperosthemes.app.ui.components.ExploreScreen
import com.hyperosthemes.app.ui.components.FavoritesScreen
import com.hyperosthemes.app.ui.components.SettingsScreen
import com.hyperosthemes.app.ui.components.ThemeDetailSheet
import com.hyperosthemes.app.ui.theme.HyperOSThemesTheme

private enum class StoreTab(val label: String, val icon: ImageVector) {
    EXPLORE("Keşfet", Icons.Rounded.Explore),
    CATEGORIES("Kategoriler", Icons.Rounded.Category),
    FAVORITES("Favoriler", Icons.Rounded.Favorite),
    DOWNLOADS("İndirilenler", Icons.Rounded.Download),
    SETTINGS("Ayarlar", Icons.Rounded.Settings)
}

@Composable
fun HyperOSThemesApp(viewModel: ThemeStoreViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var currentTab by rememberSaveable { mutableStateOf(StoreTab.EXPLORE) }
    val snackbarHostState = remember { SnackbarHostState() }

    val mtzPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importLocalMtz(uri)
        }
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    HyperOSThemesTheme(darkTheme = state.darkTheme) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    StoreTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = currentTab == tab,
                            onClick = { currentTab = tab },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) }
                        )
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (state.isLoading) {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                } else {
                    when (currentTab) {
                        StoreTab.EXPLORE -> ExploreScreen(
                            state = state,
                            onSearchChange = viewModel::updateSearch,
                            onCategorySelect = viewModel::selectCategory,
                            onFilterSelect = viewModel::selectFilter,
                            onSortSelect = viewModel::selectSort,
                            onRefresh = { viewModel.refreshCatalog(silent = false) },
                            onImportMtz = { mtzPicker.launch(arrayOf("*/*")) },
                            onThemeClick = viewModel::openThemeDetail,
                            onToggleFavorite = viewModel::toggleFavorite
                        )

                        StoreTab.CATEGORIES -> CategoriesScreen(
                            categories = state.autoCategories,
                            onCategoryPicked = { cat ->
                                viewModel.selectCategory(cat)
                                currentTab = StoreTab.EXPLORE
                            }
                        )

                        StoreTab.FAVORITES -> FavoritesScreen(
                            favorites = state.favoriteThemes,
                            onThemeClick = viewModel::openThemeDetail,
                            onToggleFavorite = viewModel::toggleFavorite
                        )

                        StoreTab.DOWNLOADS -> DownloadsScreen(
                            downloads = state.downloads,
                            onImportMtz = { mtzPicker.launch(arrayOf("*/*")) },
                            onOpenFile = viewModel::openLocalFile,
                            onShareFile = viewModel::shareLocalFile,
                            onDeleteDownload = viewModel::deleteDownload
                        )

                        StoreTab.SETTINGS -> SettingsScreen(
                            state = state,
                            onSaveRemoteUrl = viewModel::updateRemoteCatalogUrl,
                            onToggleLiveGitHub = viewModel::setLiveGitHubScan,
                            onToggleDarkTheme = viewModel::setDarkTheme,
                            onRefreshNow = { viewModel.refreshCatalog(silent = false) },
                            onClearCache = viewModel::clearCache
                        )
                    }
                }
            }

            state.selectedTheme?.let { theme ->
                ThemeDetailSheet(
                    theme = theme,
                    isFavorite = theme.id in state.favorites,
                    isDownloading = state.activeDownloadId == theme.id,
                    downloadProgress = state.downloadProgress,
                    onDismiss = viewModel::closeThemeDetail,
                    onToggleFavorite = { viewModel.toggleFavorite(theme.id) },
                    onDownload = { viewModel.downloadTheme(theme) },
                    onOpenStore = viewModel::openXiaomiThemes,
                    onOpenUrl = viewModel::openUrl,
                    onShareLocal = {
                        theme.localFilePath?.let { path ->
                            viewModel.shareLocalFile(path, theme.title)
                        }
                    },
                    onDeleteLocal = { viewModel.deleteLocalTheme(theme) }
                )
            }
        }
    }
}
