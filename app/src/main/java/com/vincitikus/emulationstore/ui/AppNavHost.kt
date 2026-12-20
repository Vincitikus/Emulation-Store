package com.vincitikus.emulationstore.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.data.model.SourceType
import com.vincitikus.emulationstore.data.settings.HomeLayout
import com.vincitikus.emulationstore.ui.components.PadButton
import com.vincitikus.emulationstore.ui.components.PadHandler
import com.vincitikus.emulationstore.ui.components.SettingRow
import com.vincitikus.emulationstore.ui.detail.GameDetailScreen
import com.vincitikus.emulationstore.ui.downloads.DownloadsScreen
import com.vincitikus.emulationstore.ui.home.HomeScreen
import com.vincitikus.emulationstore.ui.library.LibraryScreen
import com.vincitikus.emulationstore.ui.onboarding.OnboardingScreen
import com.vincitikus.emulationstore.ui.search.SearchScreen
import com.vincitikus.emulationstore.ui.settings.ConsolesScreen
import com.vincitikus.emulationstore.ui.settings.SettingsScreen
import com.vincitikus.emulationstore.ui.shelves.ShelfEditScreen
import com.vincitikus.emulationstore.ui.sources.SourceEditScreen
import com.vincitikus.emulationstore.ui.sources.SourcesScreen
import com.vincitikus.emulationstore.ui.theme.Neon
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable object OnboardingRoute
@Serializable object HomeRoute
/** [system] null is the whole library; [tab] opens a tab other than All. */
@Serializable data class LibraryRoute(val system: String? = null, val tab: String? = null)
@Serializable data class DetailRoute(val gameKey: String)
@Serializable object DownloadsRoute
@Serializable object SearchRoute
@Serializable object SettingsRoute
@Serializable object ConsolesRoute
@Serializable object SourcesRoute
/** [id] null adds a new source of [type]; [scan] opens the QR scanner at once. */
@Serializable data class SourceEditRoute(val id: String? = null, val type: String = "RomM", val scan: Boolean = false, val firstRun: Boolean = false)
@Serializable data class ShelfEditRoute(val id: String)

@Composable
fun AppNavHost(nav: NavHostController = rememberNavController()) {
    val container = LocalContainer.current
    val onboarded = remember { container.settings.current.prefs.onboarded }
    var quickMenu by remember { mutableStateOf(false) }
    val downloads by container.downloads.all.collectAsState()

    fun finishSetup() {
        nav.navigate(HomeRoute) { popUpTo(0) { inclusive = true } }
    }

    PadHandler { if (it == PadButton.Start && container.settings.current.prefs.onboarded) quickMenu = !quickMenu }

    Column(Modifier.fillMaxSize()) {
        // A thin bar across the top of every screen while anything is downloading.
        val active = downloads.filter { it.status.isActive }
        if (active.isNotEmpty()) {
            val total = active.sumOf { it.bytesTotal }
            val done = active.sumOf { it.bytesDone }
            if (total > 0) LinearProgressIndicator(
                progress = { (done.toFloat() / total).coerceIn(0f, 1f) },
                color = Neon.Cyan, trackColor = Neon.PanelHigh,
                modifier = Modifier.fillMaxWidth().height(3.dp),
            ) else LinearProgressIndicator(color = Neon.Cyan, trackColor = Neon.PanelHigh, modifier = Modifier.fillMaxWidth().height(3.dp))
        }
        NavHost(nav, startDestination = if (onboarded) HomeRoute else OnboardingRoute, modifier = Modifier.weight(1f)) {
            composable<OnboardingRoute> {
                OnboardingScreen(
                    onAddSource = { type, scan -> nav.navigate(SourceEditRoute(type = type.name, scan = scan, firstRun = true)) },
                    onDone = ::finishSetup,
                )
            }
            composable<HomeRoute> {
                HomeScreen(
                    onOpenSystem = { nav.navigate(LibraryRoute(system = it)) },
                    onOpenLibrary = { nav.navigate(LibraryRoute()) },
                    onSearch = { nav.navigate(SearchRoute) },
                    onDownloads = { nav.navigate(DownloadsRoute) },
                    onSettings = { nav.navigate(SettingsRoute) },
                    onSources = { nav.navigate(SourcesRoute) },
                )
            }
            composable<LibraryRoute> { entry ->
                val route = entry.toRoute<LibraryRoute>()
                LibraryScreen(
                    system = route.system,
                    initialTab = route.tab,
                    onBack = { nav.popBackStack() },
                    onOpenGame = { nav.navigate(DetailRoute(it)) },
                    onSearch = { nav.navigate(SearchRoute) },
                    onEditShelf = { nav.navigate(ShelfEditRoute(it)) },
                )
            }
            composable<DetailRoute> { entry ->
                GameDetailScreen(
                    gameKey = entry.toRoute<DetailRoute>().gameKey,
                    onBack = { nav.popBackStack() },
                    onOpenGame = { nav.navigate(DetailRoute(it)) },
                    onDownloads = { nav.navigate(DownloadsRoute) },
                )
            }
            composable<DownloadsRoute> { DownloadsScreen(onBack = { nav.popBackStack() }, onOpenGame = { nav.navigate(DetailRoute(it)) }) }
            composable<SearchRoute> { SearchScreen(onBack = { nav.popBackStack() }, onOpenGame = { nav.navigate(DetailRoute(it)) }) }
            composable<SettingsRoute> {
                SettingsScreen(
                    onBack = { nav.popBackStack() },
                    onSources = { nav.navigate(SourcesRoute) },
                    onConsoles = { nav.navigate(ConsolesRoute) },
                    onReset = { nav.navigate(OnboardingRoute) { popUpTo(0) { inclusive = true } } },
                )
            }
            composable<ConsolesRoute> { ConsolesScreen(onBack = { nav.popBackStack() }) }
            composable<SourcesRoute> {
                SourcesScreen(
                    onBack = { nav.popBackStack() },
                    onAdd = { type, scan -> nav.navigate(SourceEditRoute(type = type.name, scan = scan)) },
                    onEdit = { nav.navigate(SourceEditRoute(id = it)) },
                )
            }
            composable<SourceEditRoute> { entry ->
                val route = entry.toRoute<SourceEditRoute>()
                SourceEditScreen(
                    sourceId = route.id,
                    type = runCatching { SourceType.valueOf(route.type) }.getOrDefault(SourceType.RomM),
                    startScanning = route.scan,
                    onBack = { nav.popBackStack() },
                    onSaved = { if (route.firstRun) finishSetup() else nav.popBackStack() },
                )
            }
            composable<ShelfEditRoute> { entry ->
                ShelfEditScreen(shelfId = entry.toRoute<ShelfEditRoute>().id, onBack = { nav.popBackStack() })
            }
        }
    }

    if (quickMenu) QuickMenu(
        onDismiss = { quickMenu = false },
        go = { route ->
            quickMenu = false
            if (route == HomeRoute) nav.popBackStack(HomeRoute, inclusive = false) else nav.navigate(route) { launchSingleTop = true }
        },
    )
}

/** The Start-button menu: shortcuts that work from every screen. */
@Composable
private fun QuickMenu(onDismiss: () -> Unit, go: (Any) -> Unit) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val settings by container.settings.settings.collectAsState()
    val sync by container.sync.state.collectAsState()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str(R.string.quick_menu)) },
        text = {
            Column(Modifier.widthIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SettingRow(Icons.Filled.Home, str(R.string.home)) { go(HomeRoute) }
                SettingRow(Icons.Filled.LibraryBooks, str(R.string.library)) { go(LibraryRoute()) }
                SettingRow(Icons.Filled.Search, str(R.string.search)) { go(SearchRoute) }
                SettingRow(Icons.Filled.Download, str(R.string.downloads_title)) { go(DownloadsRoute) }
                SettingRow(
                    Icons.Filled.CloudSync, str(R.string.sync_now),
                    if (sync.running) sync.current ?: str(R.string.syncing) else null,
                ) { container.sync.start() }
                val carousel = settings.prefs.homeLayout == HomeLayout.Carousel
                SettingRow(
                    if (carousel) Icons.Filled.GridView else Icons.Filled.ViewCarousel,
                    str(R.string.home_layout), str(if (carousel) R.string.layout_carousel else R.string.layout_grid),
                ) {
                    scope.launch {
                        container.settings.updatePrefs { it.copy(homeLayout = if (carousel) HomeLayout.Grid else HomeLayout.Carousel) }
                    }
                }
                SettingRow(Icons.Filled.Dns, str(R.string.sources)) { go(SourcesRoute) }
                SettingRow(Icons.Filled.Settings, str(R.string.settings)) { go(SettingsRoute) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(str(R.string.action_close)) } },
        containerColor = Neon.Panel,
    )
}
