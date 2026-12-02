package io.github.girafic.viewerforpenpot.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.StoredAccount
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans

/** Where Penpot serves a media id (avatars, thumbnails, uploaded images). */
fun mediaURL(server: String, mediaID: String): String = "${server.trimEnd('/')}/assets/by-id/$mediaID"

/**
 * A round Penpot avatar (profile or team, both media ids). Without an image: [fallbackAsset]
 * (the Penpot mark for the default team), else the initials on a near-black circle like
 * Penpot's web avatar, else [fallbackIcon].
 */
@Composable
fun PenpotAvatar(
    photoID: String?,
    server: String?,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    initials: String? = null,
    fallbackIcon: AppIcon = AppIcon.User,
    @DrawableRes fallbackAsset: Int? = null,
) {
    val fallback: @Composable () -> Unit = {
        AvatarFallback(size, initials, fallbackIcon, fallbackAsset)
    }
    if (photoID != null && server != null) {
        SubcomposeAsyncImage(
            model = mediaURL(server, photoID),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.size(size).clip(CircleShape),
            loading = { fallback() },
            error = { fallback() },
        )
    } else {
        Box(modifier.size(size)) { fallback() }
    }
}

@Composable
private fun AvatarFallback(size: Dp, initials: String?, icon: AppIcon, @DrawableRes asset: Int?) {
    val colors = Penpot.colors
    val letters = letters(initials)
    when {
        asset != null -> Image(
            painterResource(asset), null,
            Modifier.size(size).padding(size * 0.08f),
            colorFilter = ColorFilter.tint(colors.foreground),
        )
        letters != null -> Box(
            Modifier
                .size(size)
                .background(Color(0xFF1A1A1A), CircleShape)
                .border(0.5.dp, colors.foreground.copy(alpha = 0.15f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                letters,
                style = workSans((size.value * if (letters.length > 1) 0.38f else 0.45f).sp, FontWeight.SemiBold),
                color = Color.White,
            )
        }
        else -> Box(
            Modifier.size(size).background(colors.surfacePressed, CircleShape),
            contentAlignment = Alignment.Center,
        ) { PenpotIcon(icon, null, size = size * 0.45f, tint = colors.secondaryText) }
    }
}

/**
 * Up to two initials, as Penpot's web avatar has them: the first letters of the first and
 * last words ("Ada Lovelace" → "AL"), one for a single word or an email.
 */
internal fun letters(source: String?): String? {
    val words = source.orEmpty().split(Regex("\\s+"))
        .mapNotNull { word -> word.firstOrNull { it.isLetterOrDigit() } }
    val first = words.firstOrNull() ?: return null
    return if (words.size > 1) "$first${words.last()}".uppercase() else first.uppercase()
}

/** An account as the switch lists show it: avatar, name, email, server, signed out. */
@Composable
fun AccountLabel(account: StoredAccount, all: List<StoredAccount>, avatarSize: Dp = 36.dp) {
    val colors = Penpot.colors
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        PenpotAvatar(account.photoID, account.server, size = avatarSize, initials = account.fullname ?: account.email)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(account.fullname ?: account.email ?: account.serverLabel, style = workSans(TextRole.Body, FontWeight.Medium),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (account.fullname != null && account.email != null) {
                Text(account.email!!, style = workSans(TextRole.Footnote), color = colors.secondaryText,
                    maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            }
            Text(account.serverLabel, style = workSans(TextRole.Footnote), color = colors.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!ViewerApp.instance.appState.isSignedIn(account)) {
                Text(stringResource(R.string.signed_out), style = workSans(TextRole.Footnote), color = colors.dangerText)
            }
        }
    }
}
