package io.github.girafic.viewerforpenpot.ui.dashboard

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.EmptyStateView
import io.github.girafic.viewerforpenpot.ui.components.ErrorDialog
import io.github.girafic.viewerforpenpot.ui.components.ErrorStateView
import io.github.girafic.viewerforpenpot.ui.components.LoadingView
import io.github.girafic.viewerforpenpot.ui.components.PenpotCard
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardDivider
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardRow
import io.github.girafic.viewerforpenpot.ui.components.PenpotSheet
import io.github.girafic.viewerforpenpot.ui.errorMessage
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import kotlinx.coroutines.launch

/** A destination of a move: a project or a team. */
data class MoveTarget(val id: String, val name: String)

/**
 * A picker of destinations, for moving files (into projects) and projects (into teams), and
 * for importing a template. It loads its list, does the move on a pick, then closes.
 */
@Composable
fun MoveSheet(
    title: String,
    load: suspend () -> List<MoveTarget>,
    onSelect: suspend (MoveTarget) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var targets by remember { mutableStateOf<List<MoveTarget>?>(null) }
    var loadError by remember { mutableStateOf<Throwable?>(null) }
    var moving by remember { mutableStateOf<String?>(null) }
    var moveError by remember { mutableStateOf<String?>(null) }
    suspend fun reload() {
        loadError = null
        targets = null
        try {
            targets = load()
        } catch (failure: Exception) {
            loadError = failure
        }
    }
    LaunchedEffect(Unit) { reload() }

    PenpotSheet(title, onDismiss, dismissible = moving == null) { padding ->
        val list = targets
        val error = loadError
        when {
            error != null -> ErrorStateView(errorMessage(error), Modifier.padding(padding)) { scope.launch { reload() } }
            list == null -> LoadingView(Modifier.padding(padding))
            list.isEmpty() -> EmptyStateView(stringResource(R.string.no_destinations_available), AppIcon.Folder, Modifier.padding(padding))
            else -> PenpotCard(
                Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                list.forEachIndexed { index, target ->
                    if (index > 0) PenpotCardDivider()
                    PenpotCardRow(
                        onClick = if (moving == null) {
                            {
                                moving = target.id
                                scope.launch {
                                    try {
                                        onSelect(target)
                                        onDismiss()
                                    } catch (failure: Exception) {
                                        moveError = context.errorMessage(failure)
                                    }
                                    moving = null
                                }
                            }
                        } else null,
                        showsChevron = false,
                        trailing = if (moving == target.id) {
                            { CircularProgressIndicator(Modifier.size(18.dp), color = Penpot.colors.iconGray, strokeWidth = 2.dp) }
                        } else null,
                    ) { Text(target.name) }
                }
            }
        }
    }
    ErrorDialog(moveError) { moveError = null }
}
