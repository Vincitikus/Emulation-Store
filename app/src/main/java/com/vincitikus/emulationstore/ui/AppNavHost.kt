package com.vincitikus.emulationstore.ui

import com.vincitikus.emulationstore.data.settings.ControllerStyle
import com.vincitikus.emulationstore.ui.components.LocalControllerStyle
import com.vincitikus.emulationstore.ui.components.FaceButton
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.focusable
import androidx.compose.foundation.background
import android.app.Activity
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.DialogProperties
import com.vincitikus.emulationstore.ui.components.PadDialog
import com.vincitikus.emulationstore.ui.components.ControllerHints
import com.vincitikus.emulationstore.ui.components.Hint
import com.vincitikus.emulationstore.ui.components.neonClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import com.vincitikus.emulationstore.ui.components.PadAlertDialog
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
                ExitOnBack()
                OnboardingScreen(
                    onAddSource = { type, scan -> nav.navigate(SourceEditRoute(type = type.name, scan = scan, firstRun = true)) },
                    onDone = ::finishSetup,
                )
            }
            composable<HomeRoute> {
                ExitOnBack()
                HomeScreen(
                    onOpenSystem = { nav.navigate(LibraryRoute(system = it)) },
                    onOpenLibrary = { nav.navigate(LibraryRoute()) },
                    onSearch = { nav.navigate(SearchRoute) },
                    onDownloads = { nav.navigate(DownloadsRoute) },
                    onSettings = { nav.navigate(SettingsRoute) },
                    onSources = { nav.navigate(SourcesRoute) },
                    onOpenShelf = { nav.navigate(LibraryRoute(tab = it)) },
                    onEditShelf = { nav.navigate(ShelfEditRoute(it)) },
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
                    onOpenShelf = { nav.navigate(LibraryRoute(tab = it)) },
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

/** Asks before Back closes the app. Put it before a root screen's content, so the screen's own back handling wins. */
@Composable
private fun ExitOnBack() {
    var asking by remember { mutableStateOf(false) }
    val context = LocalContext.current
    BackHandler { asking = true }
    if (asking) ExitDialog(
        onExit = {
            asking = false
            generateSequence(context) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()?.finish()
        },
        onDismiss = { asking = false },
    )
}

/**
 * "Exit the App?": one press of the confirm button exits, one press of back stays. Nothing in
 * it takes focus; the two choices sit in the bottom corners with the button that picks them.
 */
@Composable
internal fun ExitDialog(onExit: () -> Unit, onDismiss: () -> Unit) {
    val style = LocalControllerStyle.current
    val keys = remember { FocusRequester() }
    var confirmDown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { runCatching { keys.requestFocus() } }
    val shape = RoundedCornerShape(26.dp)
    PadDialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.widthIn(min = 380.dp, max = 460.dp)
                .focusRequester(keys)
                .onKeyEvent { event ->
                    when (event.key) {
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            // Only a press that started in this popup counts.
                            if (event.type == KeyEventType.KeyDown) confirmDown = true
                            else if (confirmDown) onExit()
                            true
                        }
                        else -> false
                    }
                }
                .focusable()
                .clip(shape)
                .background(Neon.Panel)
                .border(1.dp, Neon.Violet.copy(alpha = 0.45f), shape)
                .padding(horizontal = 26.dp, vertical = 22.dp),
        ) {
            Text(
                str(R.string.exit_title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 34.dp),
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ExitChoice(PadButton.B, style, str(R.string.action_back), onDismiss)
                Box(Modifier.weight(1f))
                ExitChoice(PadButton.A, style, str(R.string.action_exit), onExit)
            }
        }
    }
}

/** One choice of the exit popup: the button's picture and what it does. Tappable, never focused. */
@Composable
private fun ExitChoice(button: PadButton, style: ControllerStyle, label: String, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).pointerInput(onClick) { detectTapGestures { onClick() } }.padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        FaceButton(button, style, size = 34.dp)
        Text(label, style = MaterialTheme.typography.titleMedium)
    }
}

/** The Start-button menu: shortcuts that work from every screen. */
@Composable
private fun QuickMenu(onDismiss: () -> Unit, go: (Any) -> Unit) {
    PadDialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // Tapping outside the panel closes the menu.
        Box(
            Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) { QuickMenuPanel(onDismiss, go) }
    }
}

private class QuickAction(val icon: ImageVector, val label: String, val detail: String? = null, val onClick: () -> Unit)

/** The wide panel of the quick menu: every shortcut as a large tile, all on screen at once. */
@Composable
internal fun QuickMenuPanel(onDismiss: () -> Unit, go: (Any) -> Unit) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val settings by container.settings.settings.collectAsState()
    val sync by container.sync.state.collectAsState()
    val carousel = settings.prefs.homeLayout == HomeLayout.Carousel
    val actions = listOf(
        QuickAction(Icons.Filled.Home, str(R.string.home)) { go(HomeRoute) },
        QuickAction(Icons.Filled.Download, str(R.string.downloads_title)) { go(DownloadsRoute) },
        QuickAction(Icons.Filled.CloudSync, str(R.string.sync_now), if (sync.running) sync.current ?: str(R.string.syncing) else null) {
            container.sync.start()
        },
        QuickAction(
            if (carousel) Icons.Filled.ViewCarousel else Icons.Filled.GridView,
            str(R.string.home_layout), str(if (carousel) R.string.layout_carousel else R.string.layout_grid),
        ) {
            scope.launch { container.settings.updatePrefs { it.copy(homeLayout = if (carousel) HomeLayout.Grid else HomeLayout.Carousel) } }
        },
        QuickAction(Icons.Filled.Dns, str(R.string.sources)) { go(SourcesRoute) },
        QuickAction(Icons.Filled.Settings, str(R.string.settings)) { go(SettingsRoute) },
    )
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    val shape = RoundedCornerShape(26.dp)
    Column(
        Modifier.fillMaxWidth(0.78f)
            // Inside the menu's own window the activity does not see the buttons, so Start closes it here.
            .onPreviewKeyEvent { event ->
                if (event.key != Key.ButtonStart && event.key != Key.Menu) false
                else { if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) onDismiss(); true }
            }
            .clip(shape)
            .background(Neon.Panel)
            .border(1.dp, Neon.Violet.copy(alpha = 0.45f), shape)
            // Taps between the tiles must not fall through and close the menu.
            .clickable(remember { MutableInteractionSource() }, indication = null) {}
            .padding(horizontal = 22.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(str(R.string.quick_menu), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            ControllerHints(listOf(Hint(PadButton.A, str(R.string.hint_select)), Hint(PadButton.B, str(R.string.action_close))))
        }
        actions.chunked(3).forEachIndexed { row, chunk ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                chunk.forEachIndexed { column, action ->
                    QuickTile(action, Modifier.weight(1f).then(if (row == 0 && column == 0) Modifier.focusRequester(first) else Modifier))
                }
                repeat(3 - chunk.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun QuickTile(action: QuickAction, modifier: Modifier) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier.height(116.dp).neonClickable(shape, onClick = action.onClick).clip(shape).background(Neon.PanelHigh).padding(horizontal = 10.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(action.icon, null, tint = Neon.Cyan, modifier = Modifier.size(38.dp))
        Text(
            action.label, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp),
        )
        if (action.detail != null) Text(
            action.detail, color = Neon.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}
