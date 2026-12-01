package io.github.girafic.viewerforpenpot.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans

/**
 * Penpot's switch (`ds/controls/switch.scss`), not Material's larger one: a 30×18 pill with
 * a 14dp thumb and 2dp padding, scaled by 1.2 for touch. As in Penpot, the whole row (label
 * and track) toggles.
 */
@Composable
fun PenpotSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    label: @Composable RowScope.() -> Unit,
) {
    val colors = Penpot.colors
    val position by animateFloatAsState(if (checked) 1f else 0f, tween(150), label = "thumb")
    val track = when {
        enabled && checked -> colors.accentTertiary
        enabled -> colors.foregroundSecondary
        checked -> colors.backgroundDisabled
        else -> colors.page
    }
    val thumb = when {
        enabled -> colors.accentOff
        checked -> colors.page
        else -> colors.backgroundDisabled
    }
    Row(
        modifier
            .fillMaxWidth()
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides if (enabled) colors.foreground else colors.secondaryText,
        ) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, content = label)
        }
        Box(
            Modifier
                .size(width = 36.dp, height = 22.dp)
                .background(track, CircleShape)
                .then(if (!enabled && !checked) Modifier.border(1.dp, colors.backgroundDisabled, CircleShape) else Modifier),
        ) {
            Box(
                Modifier
                    .padding(2.5.dp)
                    .offset(x = (14.dp * position))
                    .size(17.dp)
                    .shadow(if (enabled) 1.dp else 0.dp, CircleShape)
                    .background(thumb, CircleShape),
            )
        }
    }
}

/**
 * Penpot's segmented control (the web's Design / Prototype / Inspect tabs): a tonal track
 * with uppercase labels, the selected one lifted onto the page color in the accent.
 */
@Composable
fun <T> PenpotSegmentedPicker(
    selection: T,
    onSelect: (T) -> Unit,
    segments: List<Pair<T, String>>,
    modifier: Modifier = Modifier,
) {
    val colors = Penpot.colors
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier
            .fillMaxWidth()
            .background(colors.surface, shape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for ((value, label) in segments) {
            val selected = value == selection
            Box(
                Modifier
                    .weight(1f)
                    .background(if (selected) colors.page else androidx.compose.ui.graphics.Color.Transparent, shape)
                    .selectable(selected, role = Role.Tab) { onSelect(value) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label.uppercase(androidx.compose.ui.text.intl.Locale.current.platformLocale),
                    style = workSans(TextRole.Caption, FontWeight.SemiBold).copy(letterSpacing = 0.4.sp),
                    color = if (selected) colors.accent else colors.iconGray,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** A plain tappable icon in Penpot's resting gray (toolbar buttons). */
@Composable
fun PenpotIconButton(
    icon: AppIcon,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: androidx.compose.ui.graphics.Color = Penpot.colors.iconGray,
    iconSize: androidx.compose.ui.unit.Dp = 20.dp,
) {
    Box(
        modifier
            .size(48.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        PenpotIcon(icon, contentDescription, size = iconSize, tint = if (enabled) tint else Penpot.colors.tertiaryText)
    }
}
