package com.vincitikus.emulationstore.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.vincitikus.emulationstore.AppContainer

/** The app's shared objects, provided once at the root of the UI. */
val LocalContainer = staticCompositionLocalOf<AppContainer> { error("No AppContainer provided") }

/** Creates a screen's ViewModel with access to the app's shared objects. */
@Composable
inline fun <reified VM : ViewModel> appViewModel(key: String? = null, crossinline create: (AppContainer) -> VM): VM {
    val container = LocalContainer.current
    return viewModel(key = key, factory = viewModelFactory { initializer { create(container) } })
}

/** Short alias for [stringResource]. */
@Composable
@ReadOnlyComposable
fun str(id: Int, vararg args: Any): String = stringResource(id, *args)
