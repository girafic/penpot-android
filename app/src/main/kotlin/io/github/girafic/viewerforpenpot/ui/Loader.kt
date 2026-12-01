package io.github.girafic.viewerforpenpot.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.ui.components.ErrorStateView
import io.github.girafic.viewerforpenpot.ui.components.LoadingView
import kotlinx.coroutines.launch

/**
 * What a screen loads, kept across rotation: the value, whether it is loading, the error.
 * A 401 signs the account out (the session ended), as everywhere in the iOS app.
 */
class Loader<T>(private val fetch: suspend () -> T) : ViewModel() {
    var value by mutableStateOf<T?>(null)
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set

    init {
        reload()
    }

    fun reload() {
        viewModelScope.launch { load() }
    }

    suspend fun load() {
        loading = true
        error = null
        try {
            value = fetch()
        } catch (failure: PenpotError.Unauthorized) {
            ViewerApp.instance.appState.logout()
        } catch (failure: Exception) {
            error = failure
        }
        loading = false
    }
}

/** A [Loader] for this screen, under [key] (a screen shown twice with other data needs two). */
@Composable
fun <T> rememberLoader(key: String, fetch: suspend () -> T): Loader<T> = viewModel(key = key) { Loader(fetch) }

/**
 * The loader's states: the pencil while nothing is in, the error with a retry, [empty] for
 * nothing to show, else [content] under pull-to-refresh.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> LoaderContent(
    loader: Loader<T>,
    padding: PaddingValues,
    loadingMessage: String? = null,
    isEmpty: (T) -> Boolean = { false },
    empty: @Composable () -> Unit = {},
    content: @Composable (T) -> Unit,
) {
    val value = loader.value
    val error = loader.error
    val modifier = Modifier.padding(padding)
    when {
        value == null && error == null ->
            if (loadingMessage != null) LoadingView(modifier, loadingMessage) else LoadingView(modifier)
        value == null -> ErrorStateView(errorMessage(error!!), modifier) { loader.reload() }
        else -> PullToRefreshBox(loader.loading, { loader.reload() }, modifier) {
            if (isEmpty(value)) Box { empty() } else content(value)
        }
    }
}
