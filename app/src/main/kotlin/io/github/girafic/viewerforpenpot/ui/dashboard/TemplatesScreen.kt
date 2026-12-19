package io.github.girafic.viewerforpenpot.ui.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.BuiltinTemplate
import io.github.girafic.viewerforpenpot.net.builtinTemplates
import io.github.girafic.viewerforpenpot.net.cloneTemplate
import io.github.girafic.viewerforpenpot.ui.LoaderContent
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.EmptyStateView
import io.github.girafic.viewerforpenpot.ui.components.PenpotScaffold
import io.github.girafic.viewerforpenpot.ui.rememberLoader
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans

/**
 * Penpot's starter templates (`get-builtin-templates`): an id and a name each, so a grid of
 * names with the preview Penpot's dashboard derives from the id. A tap imports one into a
 * project (`clone-template`), the only thing a template id is for.
 */
@Composable
fun TemplatesScreen(teamID: String, onBack: (() -> Unit)?) {
    val appState = ViewerApp.instance.appState
    val loader = rememberLoader("templates") { (appState.client ?: error("signed out")).builtinTemplates() }
    var pending by remember { mutableStateOf<BuiltinTemplate?>(null) }
    var imported by remember { mutableStateOf<String?>(null) }
    PenpotScaffold(
        title = stringResource(R.string.templates),
        subtitle = appState.accountSubtitle,
        onBack = onBack,
    ) { padding ->
        LoaderContent(
            loader, padding, stringResource(R.string.loading_templates), isEmpty = { it.isEmpty() },
            empty = {
                EmptyStateView(stringResource(R.string.no_templates), AppIcon.Template,
                    description = stringResource(R.string.this_server_offers_no_built_in_templates))
            },
        ) { templates ->
            LazyVerticalGrid(
                GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(templates, key = { it.id }) { template ->
                    TemplateCard(template, Modifier.clickable { pending = template })
                }
            }
        }
    }
    pending?.let { template ->
        MoveSheet(
            title = stringResource(R.string.add_to_project),
            load = {
                (appState.client ?: error("signed out")).projects(teamID).filter { it.deletedAt == null }
                    .map { MoveTarget(it.id, it.name) }
            },
            onSelect = { target ->
                (appState.client ?: error("signed out")).cloneTemplate(template.id, target.id)
                imported = template.name
            },
            onDismiss = { pending = null },
        )
    }
    imported?.let { name ->
        AlertDialog(
            onDismissRequest = { imported = null },
            containerColor = Penpot.colors.page,
            title = { Text(stringResource(R.string.template_added), style = workSans(TextRole.Headline)) },
            text = { Text(stringResource(R.string.x_was_imported_open_the_project_to_view_it, name)) },
            confirmButton = { TextButton({ imported = null }) { Text(stringResource(R.string.ok), color = Penpot.colors.accent) } },
        )
    }
}

/**
 * A template's preview, fit (not filled: the banners name the template, a fill crops that),
 * and its name. Templates without a preview (`welcome`) leave the box empty.
 */
@Composable
private fun TemplateCard(template: BuiltinTemplate, modifier: Modifier = Modifier) {
    val colors = Penpot.colors
    val shape = RoundedCornerShape(8.dp)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier.fillMaxWidth().height(110.dp).clip(shape)
                .background(colors.foreground.copy(alpha = 0.05f))
                .border(0.5.dp, colors.foreground.copy(alpha = 0.15f), shape),
        ) {
            activeServer?.let { server ->
                AsyncImage("$server/${template.thumbnailPath()}", null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            }
        }
        Text(template.name, style = workSans(TextRole.Subheadline), maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
