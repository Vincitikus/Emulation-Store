package com.vincitikus.emulationstore.ui

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.vincitikus.emulationstore.ui.detail.GameDetailScreen
import com.vincitikus.emulationstore.ui.downloads.DownloadsScreen
import com.vincitikus.emulationstore.ui.games.GamesScreen
import com.vincitikus.emulationstore.ui.home.HomeScreen
import com.vincitikus.emulationstore.ui.search.SearchScreen
import com.vincitikus.emulationstore.ui.settings.SettingsScreen
import com.vincitikus.emulationstore.ui.setup.SetupScreen
import kotlinx.serialization.Serializable

@Serializable data object SetupRoute
@Serializable data object ServerRoute
@Serializable data object HomeRoute
@Serializable data object LibraryRoute
@Serializable data class PlatformRoute(val id: Int)
@Serializable data class GameRoute(val id: Int)
@Serializable data object SearchRoute
@Serializable data object DownloadsRoute
@Serializable data object SettingsRoute

@Composable
fun AppNavHost(connected: Boolean, nav: NavHostController = rememberNavController()) {
    val openGame: (Int) -> Unit = { nav.navigate(GameRoute(it)) { launchSingleTop = true } }
    val back: () -> Unit = { nav.popBackStack() }

    NavHost(nav, startDestination = if (connected) HomeRoute else SetupRoute) {
        composable<SetupRoute> {
            SetupScreen(
                onConnected = { nav.navigate(HomeRoute) { popUpTo(0) { inclusive = true } } },
                onBack = null,
            )
        }
        composable<ServerRoute> {
            SetupScreen(
                onConnected = { nav.navigate(HomeRoute) { popUpTo(0) { inclusive = true } } },
                onBack = back,
            )
        }
        composable<HomeRoute> {
            HomeScreen(
                onOpenPlatform = { nav.navigate(PlatformRoute(it)) },
                onOpenLibrary = { nav.navigate(LibraryRoute) },
                onSearch = { nav.navigate(SearchRoute) },
                onDownloads = { nav.navigate(DownloadsRoute) },
                onSettings = { nav.navigate(SettingsRoute) },
            )
        }
        composable<LibraryRoute> { GamesScreen(platformId = null, onOpenGame = openGame, onBack = back) }
        composable<PlatformRoute> { GamesScreen(platformId = it.toRoute<PlatformRoute>().id, onOpenGame = openGame, onBack = back) }
        composable<GameRoute> { GameDetailScreen(romId = it.toRoute<GameRoute>().id, onOpenGame = openGame, onBack = back) }
        composable<SearchRoute> { SearchScreen(onOpenGame = openGame, onBack = back) }
        composable<DownloadsRoute> { DownloadsScreen(onOpenGame = openGame, onBack = back) }
        composable<SettingsRoute> {
            SettingsScreen(
                onChangeServer = { nav.navigate(ServerRoute) },
                onSignedOut = { nav.navigate(SetupRoute) { popUpTo(0) { inclusive = true } } },
                onBack = back,
            )
        }
    }
}
