package io.github.girafic.viewerforpenpot.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans

/** Penpot's card: a tonal panel holding rows separated by hairlines. */
@Composable
fun PenpotCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(Penpot.colors.surface),
        content = content,
    )
}

/** One row of a [PenpotCard]: content, an optional trailing detail and the chevron. */
@Composable
fun PenpotCardRow(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    showsChevron: Boolean = onClick != null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = Penpot.colors
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(
            LocalTextStyle provides workSans(TextRole.Body),
            LocalContentColor provides colors.foreground,
        ) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically, content = content)
        }
        if (trailing != null) {
            CompositionLocalProvider(
                LocalTextStyle provides workSans(TextRole.Body),
                LocalContentColor provides colors.secondaryText,
            ) { trailing() }
        }
        if (showsChevron) {
            PenpotIcon(AppIcon.ChevronRight, null, size = 13.dp, tint = colors.tertiaryText)
        }
    }
}

/** The hairline between two rows of a [PenpotCard], inset like Penpot's dividers. */
@Composable
fun PenpotCardDivider() {
    Row {
        Spacer(Modifier.width(14.dp))
        HorizontalDivider(thickness = 0.5.dp, color = Penpot.colors.foreground.copy(alpha = 0.12f))
    }
}

/** A section title above a card, as the iOS app's grouped lists have them. */
@Composable
fun PenpotSectionHeader(text: String, modifier: Modifier = Modifier) {
    androidx.compose.material3.Text(
        text,
        modifier.padding(start = 4.dp, top = 8.dp, bottom = 6.dp),
        style = workSans(TextRole.Footnote, androidx.compose.ui.text.font.FontWeight.Medium),
        color = Penpot.colors.secondaryText,
    )
}
