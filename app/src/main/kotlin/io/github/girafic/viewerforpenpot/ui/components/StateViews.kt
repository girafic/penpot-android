package io.github.girafic.viewerforpenpot.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import io.github.girafic.viewerforpenpot.ui.viewer.ReadableWidth

private const val VIEW_BOX_WIDTH = 677.348f
private const val VIEW_BOX_HEIGHT = 182.154f

/**
 * Penpot's animated pencil loader, rebuilt from the web app's SVG (`icon-loader`) and its CSS
 * animation: the bar moves up by 150 units in a 0.8 s linear loop, starting and ending
 * inside the pencil's solid bands, so the loop's jump back is invisible.
 */
@Composable
fun PencilLoader(modifier: Modifier = Modifier, color: Color = Penpot.colors.iconGray) {
    val description = stringResource(R.string.loading)
    val phase by rememberInfiniteTransition(label = "pencil").animateFloat(
        0f, 1f, infiniteRepeatable(tween(800, easing = LinearEasing), RepeatMode.Restart), label = "sweep",
    )
    Canvas(
        modifier
            .aspectRatio(VIEW_BOX_WIDTH / VIEW_BOX_HEIGHT)
            .semantics { contentDescription = description },
    ) {
        val s = minOf(size.width / VIEW_BOX_WIDTH, size.height / VIEW_BOX_HEIGHT)
        fun p(x: Float, y: Float) = Offset(x * s, y * s)
        val pencil = Path().apply {
            fillType = PathFillType.EvenOdd
            // The outer frame with the tip.
            moveTo(p(128.273f, 0f)); lineTo(p(124.373f, 2.77f)); lineTo(p(0f, 91.078f))
            lineTo(p(128.273f, 182.154f)); lineTo(p(677.348f, 182.148f)); lineTo(p(677.348f, 0.008f)); close()
            // The hollow body.
            moveTo(p(149.125f, 30f)); lineTo(p(647.348f, 30.006f)); lineTo(p(647.348f, 152.15f))
            lineTo(p(149.125f, 152.157f)); close()
            // The tip's cutout.
            moveTo(p(124.125f, 39.74f)); lineTo(p(124.125f, 142.418f)); lineTo(p(75.092f, 107.605f))
            lineTo(p(74.514f, 74.965f)); close()
        }
        drawPath(pencil, color)
        drawRect(color, p(134.482f, 157.147f - 150f * phase), Size((653.052f - 134.482f) * s, 25f * s))
    }
}

private fun Path.moveTo(point: Offset) = moveTo(point.x, point.y)
private fun Path.lineTo(point: Offset) = lineTo(point.x, point.y)

/** The pencil in a floating badge, for busy overlays ("Loading page…"). */
@Composable
fun PencilLoadingBadge(message: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .background(Penpot.colors.surface.copy(alpha = 0.96f), RoundedCornerShape(8.dp))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PencilLoader(Modifier.width(90.dp))
        Text(message, style = workSans(TextRole.Callout), color = Penpot.colors.secondaryText)
    }
}

@Composable
fun LoadingView(modifier: Modifier = Modifier, message: String = stringResource(R.string.loading)) {
    Column(
        modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PencilLoader(Modifier.width(100.dp))
        Text(message, style = workSans(TextRole.Callout), color = Penpot.colors.secondaryText)
    }
}

/** A large icon, a title, a description and actions: an empty or failed page. */
@Composable
fun EmptyStateView(
    title: String,
    icon: AppIcon,
    modifier: Modifier = Modifier,
    description: String? = null,
    actions: (@Composable () -> Unit)? = null,
) {
    val colors = Penpot.colors
    Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(
            // Short texts: on a wide screen they keep the sign-in form's width instead of one
            // line across the page.
            Modifier.widthIn(max = ReadableWidth.Auth.width),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PenpotIcon(icon, null, size = 48.dp, tint = colors.secondaryText)
            Text(title, style = workSans(TextRole.Title3, FontWeight.Bold), color = colors.foreground, textAlign = TextAlign.Center)
            if (description != null) {
                Text(description, style = workSans(TextRole.Subheadline), color = colors.secondaryText, textAlign = TextAlign.Center)
            }
            if (actions != null) {
                Box(Modifier.padding(top = 8.dp)) { actions() }
            }
        }
    }
}

@Composable
fun ErrorStateView(
    message: String,
    modifier: Modifier = Modifier,
    alternative: ErrorAlternative? = null,
    retry: (() -> Unit)? = null,
) {
    val prefersAlternative = alternative?.isPreferred == true
    EmptyStateView(
        title = stringResource(R.string.something_went_wrong),
        icon = AppIcon.Warning,
        modifier = modifier,
        description = message,
        actions = if (retry == null && alternative == null) null else {
            {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (alternative != null && prefersAlternative) {
                        PenpotButton(alternative.title, alternative.action, size = ButtonSize.Compact)
                    }
                    if (retry != null) {
                        PenpotButton(stringResource(R.string.try_again), retry, size = ButtonSize.Compact,
                            role = if (prefersAlternative) ButtonRole.Secondary else ButtonRole.Primary, besidePrimary = prefersAlternative)
                    }
                    if (alternative != null && !prefersAlternative) {
                        PenpotButton(alternative.title, alternative.action, size = ButtonSize.Compact,
                            role = ButtonRole.Secondary, besidePrimary = retry != null)
                    }
                }
            }
        },
    )
}

/** Another way to what failed, beside trying again (the iOS app's `ErrorStateView.Alternative`). */
class ErrorAlternative(
    val title: String,
    /** Trying again would most likely fail the same way, so this is the button to take. */
    val isPreferred: Boolean = false,
    val action: () -> Unit,
)
