package io.github.girafic.viewerforpenpot.ui.viewer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.model.PenpotPageSummary
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.MenuItem
import io.github.girafic.viewerforpenpot.ui.components.PenpotIcon
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans

/** A page's name as a screen's title; with several pages, a menu of them to switch. */
@Composable
fun PageSwitcher(pages: List<PenpotPageSummary>, selection: String, onSelect: (String) -> Unit, fallbackTitle: String, modifier: Modifier = Modifier) =
    PageSwitcherNamed(pages.map { it.id to it.name }, selection, onSelect, fallbackTitle, modifier)

/** The page switcher over pages known by id and name alone: a version's, before they are read. */
@Composable
fun PageSwitcherNamed(pages: List<Pair<String, String>>, selection: String, onSelect: (String) -> Unit, fallbackTitle: String, modifier: Modifier = Modifier) {
    val current = pages.firstOrNull { it.first == selection }?.second ?: fallbackTitle
    if (pages.size <= 1) {
        Text(current, modifier, style = workSans(TextRole.Headline), color = Penpot.colors.foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
        return
    }
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier.clickable { open = true }.padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(current, Modifier.weight(1f, fill = false), style = workSans(TextRole.Headline), color = Penpot.colors.foreground,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            PenpotIcon(AppIcon.ChevronDown, null, size = 12.dp, tint = Penpot.colors.foreground)
        }
        DropdownMenu(open, { open = false }, containerColor = Penpot.colors.page) {
            for ((id, name) in pages) {
                MenuItem(name, null, {
                    open = false
                    onSelect(id)
                }, checked = id == selection)
            }
        }
    }
}
