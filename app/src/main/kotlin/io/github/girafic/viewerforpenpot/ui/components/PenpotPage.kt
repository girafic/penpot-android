package io.github.girafic.viewerforpenpot.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans

/**
 * A screen in Penpot's page color with a top bar: the title (large, collapsing, for the
 * dashboard's screens; small for the rest), an optional subtitle (the active account's
 * server when there are several), a back button and actions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PenpotScaffold(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    largeTitle: Boolean = false,
    onBack: (() -> Unit)? = null,
    /** What sits at the leading edge instead of a back button (the dashboard's avatar). */
    leading: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val colors = Penpot.colors
    val barColors = TopAppBarDefaults.topAppBarColors(
        containerColor = colors.page, scrolledContainerColor = colors.page,
        titleContentColor = colors.foreground, navigationIconContentColor = colors.iconGray,
        actionIconContentColor = colors.iconGray,
    )
    val scrollBehavior = if (largeTitle) TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    else TopAppBarDefaults.pinnedScrollBehavior()
    val navigation: @Composable () -> Unit = {
        if (onBack != null) {
            PenpotIconButton(AppIcon.ChevronLeft, androidx.compose.ui.res.stringResource(io.github.girafic.viewerforpenpot.R.string.back), onBack)
        } else {
            leading?.invoke()
        }
    }
    val titleContent: @Composable () -> Unit = {
        // A small title is centred, as iOS centres its inline titles; a large one leads.
        Column(horizontalAlignment = if (largeTitle) Alignment.Start else Alignment.CenterHorizontally) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, style = workSans(TextRole.Caption), color = colors.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = colors.page,
        contentColor = colors.foreground,
        topBar = {
            if (largeTitle) {
                LargeTopAppBar(titleContent, navigationIcon = navigation, actions = actions,
                    colors = barColors, scrollBehavior = scrollBehavior)
            } else {
                CenterAlignedTopAppBar(
                    { CompositionLocalProvider(LocalTextStyle provides workSans(TextRole.Headline)) { titleContent() } },
                    navigationIcon = navigation, actions = actions, colors = barColors, scrollBehavior = scrollBehavior,
                )
            }
        },
        bottomBar = bottomBar,
    ) { padding ->
        CompositionLocalProvider(
            LocalContentColor provides colors.foreground,
            LocalTextStyle provides workSans(TextRole.Body),
        ) { content(padding) }
    }
}

/** An uppercase section label in Penpot's gray, above a card or control. */
@Composable
fun PenpotLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(androidx.compose.ui.text.intl.Locale.current.platformLocale),
        modifier,
        style = workSans(TextRole.Caption, FontWeight.SemiBold).copy(letterSpacing = androidx.compose.ui.unit.TextUnit(0.5f, androidx.compose.ui.unit.TextUnitType.Sp)),
        color = Penpot.colors.iconGray,
    )
}

/**
 * A dropdown for a card row's trailing slot: the chosen value with Penpot's select arrow,
 * opening a menu whose chosen row carries Penpot's tick.
 */
@Composable
fun <T> PenpotMenuPicker(
    selection: T,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    /** The value in the text color, where the picker is the row's control itself (Inspect's exports). */
    prominent: Boolean = false,
) {
    var open by remember { mutableStateOf(false) }
    val colors = Penpot.colors
    val tint = if (prominent) colors.foreground else colors.secondaryText
    Box(modifier) {
        Row(
            Modifier
                .clickable(remember { MutableInteractionSource() }, indication = null) { open = true }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(options.firstOrNull { it.first == selection }?.second.orEmpty(), color = tint,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            PenpotIcon(AppIcon.ChevronDown, null, size = 12.dp, tint = tint)
        }
        DropdownMenu(open, { open = false }, containerColor = colors.surface) {
            for ((value, label) in options) {
                DropdownMenuItem(
                    text = { Text(label, style = workSans(TextRole.Body)) },
                    onClick = { open = false; onSelect(value) },
                    trailingIcon = if (value == selection) {
                        { PenpotIcon(AppIcon.Tick, null, tint = colors.foreground) }
                    } else null,
                )
            }
        }
    }
}

/** A page that fills the screen with Penpot's page color behind [content]. */
@Composable
fun PenpotPageBox(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalContentColor provides Penpot.colors.foreground) { content() }
    }
}
