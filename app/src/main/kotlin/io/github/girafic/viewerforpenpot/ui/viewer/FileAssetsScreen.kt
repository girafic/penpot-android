package io.github.girafic.viewerforpenpot.ui.viewer

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.Board
import io.github.girafic.viewerforpenpot.model.FileAssets
import io.github.girafic.viewerforpenpot.model.FontVariant
import io.github.girafic.viewerforpenpot.model.LibraryAsset
import io.github.girafic.viewerforpenpot.model.LibraryColor
import io.github.girafic.viewerforpenpot.model.LibraryComponent
import io.github.girafic.viewerforpenpot.model.LibraryMedia
import io.github.girafic.viewerforpenpot.model.LibraryTypography
import io.github.girafic.viewerforpenpot.model.ParsedColor
import io.github.girafic.viewerforpenpot.model.TokenLibrary
import io.github.girafic.viewerforpenpot.model.grouped
import io.github.girafic.viewerforpenpot.model.matching
import io.github.girafic.viewerforpenpot.net.PenpotClient
import io.github.girafic.viewerforpenpot.net.fontVariants
import io.github.girafic.viewerforpenpot.render.RenderContext
import io.github.girafic.viewerforpenpot.svg.PenpotSVG
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.ButtonRole
import io.github.girafic.viewerforpenpot.ui.components.PencilLoader
import io.github.girafic.viewerforpenpot.ui.components.PenpotButton
import io.github.girafic.viewerforpenpot.ui.components.PenpotCard
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardDivider
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardRow
import io.github.girafic.viewerforpenpot.ui.components.PenpotField
import io.github.girafic.viewerforpenpot.ui.components.PenpotIcon
import io.github.girafic.viewerforpenpot.ui.components.PenpotMenuPicker
import io.github.girafic.viewerforpenpot.ui.components.PenpotScaffold
import io.github.girafic.viewerforpenpot.ui.components.PenpotSegmentedPicker
import io.github.girafic.viewerforpenpot.ui.components.mediaURL
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import kotlinx.coroutines.delay

private enum class AssetsTab { Assets, Tokens }

private enum class AssetKind { Components, Graphics, Colors, Typographies }

/**
 * A file's library, read only, as Penpot's workspace shows it (the iOS app's
 * `FileAssetsView`): the Assets tab (components, graphics, colors, typographies, in groups by
 * path) and the Tokens tab (one set's tokens by type, resolved against the active sets). A
 * tap copies what a developer needs: a color's hex, a typography's CSS, a token's value; a
 * component opens like a board, Inspect included.
 */
@Composable
fun FileAssetsScreen(model: FileViewerModel, onComponent: (Board) -> Unit, onBack: () -> Unit) {
    val assets = model.assets ?: FileAssets()
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var tab by rememberSaveable { mutableStateOf(AssetsTab.Assets) }
    var query by rememberSaveable { mutableStateOf("") }
    var collapsed by remember { mutableStateOf(emptySet<AssetKind>()) }
    var selectedSet by rememberSaveable { mutableStateOf<String?>(null) }
    var copiedCount by remember { mutableIntStateOf(0) }
    var showsCopied by remember { mutableStateOf(false) }
    LaunchedEffect(copiedCount) {
        if (copiedCount == 0) return@LaunchedEffect
        showsCopied = true
        delay(1_500)
        showsCopied = false
    }
    val copy: (String) -> Unit = { text ->
        if (text.isNotEmpty()) {
            context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(text, text))
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            // Android 13 and later confirm a copy themselves.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) copiedCount += 1
        }
    }
    val renderContext = model.renderContext
    // Penpot's component thumbnails, where its editor made them (`<file>/<page>/<id>/component`).
    val componentThumbnails by produceState(emptyMap<String, String>(), model.fileID) {
        val client = ViewerApp.instance.appState.client ?: return@produceState
        if (assets.components.isNotEmpty()) {
            value = runCatching { PenpotClient.componentThumbnails(client.objectThumbnailKeys(model.fileID)) }.getOrDefault(emptyMap())
        }
    }
    // Team fonts, once, for typographies in one.
    val customFonts by produceState<List<FontVariant>?>(null, model.teamID) {
        val teamID = model.teamID ?: return@produceState
        if (assets.typographies.any { it.fontId.startsWith("custom-") }) {
            value = runCatching { ViewerApp.instance.appState.client?.fontVariants(teamID) }.getOrNull().orEmpty()
        }
    }

    // Tiles of at least 104 dp, as many a row as fit between the 16 dp margins.
    val columns = maxOf(1, (LocalConfiguration.current.screenWidthDp - 32 + 12) / (104 + 12))
    PenpotScaffold(stringResource(R.string.assets), onBack = onBack) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { PenpotField(query, { query = it }, placeholder = stringResource(R.string.search_2)) }
                if (assets.tokens != null) item {
                    PenpotSegmentedPicker(tab, { tab = it }, listOf(AssetsTab.Assets to stringResource(R.string.assets), AssetsTab.Tokens to stringResource(R.string.tokens)),
                        Modifier.penpotReadableWidth(ReadableWidth.Form))
                }
                if (tab == AssetsTab.Assets) {
                    val components = assets.components.matching(query)
                    val media = assets.media.matching(query)
                    val colors = assets.colors.matching(query)
                    val typographies = assets.typographies.matching(query)
                    if (components.isEmpty() && media.isEmpty() && colors.isEmpty() && typographies.isEmpty()) item { NoResults(query.isEmpty()) }
                    fun toggle(kind: AssetKind) {
                        collapsed = if (kind in collapsed) collapsed - kind else collapsed + kind
                    }
                    // Row by row, so only the tiles on screen are drawn (a design system has hundreds).
                    tileSection(AssetKind.Components, R.string.components, AppIcon.Component, components, columns, collapsed, ::toggle) { component ->
                        ComponentTile(component, componentThumbnails, renderContext, onComponent)
                    }
                    tileSection(AssetKind.Graphics, R.string.graphics, AppIcon.Image, media, columns, collapsed, ::toggle) { item ->
                        MediaTile(item, renderContext)
                    }
                    if (colors.isNotEmpty()) item(key = "colors") {
                        AssetSection(stringResource(R.string.colors), AppIcon.Swatches, colors.size, AssetKind.Colors !in collapsed, { toggle(AssetKind.Colors) }) {
                            for (group in colors.grouped) {
                                GroupHeader(group.path)
                                PenpotCard {
                                    group.assets.forEachIndexed { index, color ->
                                        if (index > 0) PenpotCardDivider()
                                        ColorRow(color, renderContext?.server) { copy(it) }
                                    }
                                }
                            }
                        }
                    }
                    if (typographies.isNotEmpty()) item(key = "typographies") {
                        AssetSection(stringResource(R.string.typographies), AppIcon.Typography, typographies.size, AssetKind.Typographies !in collapsed, { toggle(AssetKind.Typographies) }) {
                            for (group in typographies.grouped) {
                                GroupHeader(group.path)
                                PenpotCard {
                                    group.assets.forEachIndexed { index, typography ->
                                        if (index > 0) PenpotCardDivider()
                                        TypographyRow(typography, renderContext, customFonts) { copy(typography.css) }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    val tokens = TokenThemeChoices.tokens(assets.tokens, model.fileID)
                    val set = tokens?.let { library ->
                        library.sets.firstOrNull { it.name == selectedSet } ?: library.sets.firstOrNull(library::isActive) ?: library.sets.firstOrNull()
                    }
                    if (tokens != null && set != null) {
                        item { TokenSetCard(tokens, set, model.fileID, assets.tokens?.activeThemes.orEmpty()) { selectedSet = it } }
                        val resolver = tokens.resolver(set)
                        val shown = set.tokens.filter {
                            query.isEmpty() || it.name.contains(query, ignoreCase = true) || it.value.contains(query, ignoreCase = true)
                        }
                        if (shown.isEmpty()) item { NoResults(query.isEmpty()) }
                        for (group in TokenLibrary.groups(shown)) {
                            item(key = "tokens-${group.type.key}") {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    // Penpot's type names, English in Penpot too.
                                    Row(Modifier.semantics(mergeDescendants = true) { heading() }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(group.type.title, style = workSans(TextRole.Headline))
                                        Text(group.tokens.size.toString(), style = workSans(TextRole.Subheadline),
                                            color = Penpot.colors.secondaryText)
                                    }
                                    PenpotCard {
                                        group.tokens.forEachIndexed { index, token ->
                                            if (index > 0) PenpotCardDivider()
                                            TokenRow(token, group.type.isColor, resolver.resolve(token), copy)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            AnimatedVisibility(showsCopied, Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp), enter = fadeIn(), exit = fadeOut()) {
                Text(stringResource(R.string.copied_to_clipboard),
                    Modifier.background(Penpot.colors.surface, RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 8.dp),
                    style = workSans(TextRole.Footnote, FontWeight.Medium))
            }
        }
    }
}

@Composable
private fun NoResults(noAssets: Boolean) {
    Text(stringResource(if (noAssets) R.string.no_assets else R.string.no_results), Modifier.fillMaxWidth().padding(vertical = 40.dp),
        style = workSans(TextRole.Callout), color = Penpot.colors.secondaryText, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
}

/** A collapsible section, as Penpot's: chevron, icon, title, count. */
@Composable
private fun AssetSection(title: String, icon: AppIcon, count: Int, open: Boolean, onToggle: () -> Unit, content: @Composable () -> Unit) {
    val expanded = stringResource(R.string.expanded)
    val collapsedText = stringResource(R.string.collapsed)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onToggle).semantics(mergeDescendants = true) {
                heading()
                stateDescription = if (open) expanded else collapsedText
            },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PenpotIcon(AppIcon.ChevronRight, null, Modifier.rotate(if (open) 90f else 0f), size = 12.dp, tint = Penpot.colors.secondaryText)
            PenpotIcon(icon, null, size = 16.dp, tint = Penpot.colors.foreground)
            Text(title, style = workSans(TextRole.Headline))
            Text(count.toString(), // Unformatted, as in Penpot (`num-assets`).
                style = workSans(TextRole.Subheadline), color = Penpot.colors.secondaryText)
        }
        if (open) content()
    }
}

@Composable
private fun GroupHeader(path: String) {
    if (path.isNotEmpty()) {
        Text(path, Modifier.padding(top = 4.dp), style = workSans(TextRole.Footnote, FontWeight.Medium), color = Penpot.colors.secondaryText)
    }
}

/**
 * A collapsible section of tiles as list items: its header, then each group's path and its
 * tiles [columns] a row.
 */
private fun <T : LibraryAsset> LazyListScope.tileSection(
    kind: AssetKind,
    title: Int,
    icon: AppIcon,
    assets: List<T>,
    columns: Int,
    collapsed: Set<AssetKind>,
    onToggle: (AssetKind) -> Unit,
    tile: @Composable (T) -> Unit,
) {
    if (assets.isEmpty()) return
    val open = kind !in collapsed
    item(key = "$kind") { AssetSection(stringResource(title), icon, assets.size, open, { onToggle(kind) }) {} }
    if (!open) return
    for (group in assets.grouped) {
        if (group.path.isNotEmpty()) item(key = "$kind/${group.path}") { GroupHeader(group.path) }
        items(group.assets.chunked(columns), key = { row -> "$kind/${row.first().id}" }) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (asset in row) Box(Modifier.weight(1f)) { tile(asset) }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** A component or graphic: its picture on Penpot's canvas color (the assets panel's), the name below. */
@Composable
private fun AssetTile(name: String, detail: String?, inset: Int = 10, modifier: Modifier = Modifier, picture: @Composable () -> Unit) {
    Column(modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp)).background(Color(0xFFE8E9EA)).padding(inset.dp),
            contentAlignment = Alignment.Center,
        ) { picture() }
        Text(name, style = workSans(TextRole.Footnote), maxLines = 1, overflow = TextOverflow.Ellipsis)
        detail?.let { Text(it, style = workSans(TextRole.Caption2), color = Penpot.colors.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/** A picture drawn on demand, the pencil while it comes; [tint] draws it in that color (a typography sample). */
@Composable
private fun RenderedPicture(key: String, tint: Color? = null, load: suspend () -> Bitmap?) {
    // Null while it loads; a null bitmap when it couldn't be drawn.
    val result by produceState<Result<Bitmap?>?>(null, key) { value = Result.success(load()) }
    val bitmap = result?.getOrNull()
    when {
        bitmap != null -> Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
            colorFilter = tint?.let { ColorFilter.tint(it) })
        result != null -> PenpotIcon(AppIcon.Image, null, size = 22.dp, tint = Penpot.colors.secondaryText)
        else -> PencilLoader(Modifier.width(28.dp))
    }
}

@Composable
private fun ComponentTile(component: LibraryComponent, thumbnails: Map<String, String>, context: RenderContext?, onOpen: (Board) -> Unit) {
    val board = component.mainInstance
    if (board == null) {
        // A component of a file from before components v2: its shapes are on no page.
        AssetTile(component.name, component.variantSummary) {
            PenpotIcon(AppIcon.Component, null, size = 28.dp, tint = Penpot.colors.secondaryText)
        }
        return
    }
    AssetTile(component.name, component.variantSummary, modifier = Modifier.clickable { onOpen(board) }) {
        BoardImage(board, thumbnails[board.id], context, Modifier.fillMaxSize())
    }
}

@Composable
private fun MediaTile(media: LibraryMedia, context: RenderContext?) {
    val dimensions = if (media.width != null && media.height != null) {
        "${LibraryTypography.format(media.width!!)} × ${LibraryTypography.format(media.height!!)}"
    } else null
    AssetTile(media.name, dimensions, inset = 24) {
        if (context == null) return@AssetTile
        val url = media.url(context.client.baseURL).toString()
        if (!media.isSVG) {
            AsyncImage(url, media.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        } else {
            // An SVG, which the renderer's web view draws.
            RenderedPicture("media-${media.id}") {
                ViewerApp.instance.boardRenderer.image(PenpotSVG.mediaDrawing(url, media.width, media.height), "media-${media.id}", context)
            }
        }
    }
}

@Composable
private fun ColorRow(color: LibraryColor, server: String?, onCopy: (String) -> Unit) {
    val value = color.valueText ?: stringResource(
        when (color.kind) {
            LibraryColor.Kind.LINEAR_GRADIENT -> R.string.linear_gradient
            LibraryColor.Kind.RADIAL_GRADIENT -> R.string.radial_gradient
            else -> R.string.image
        },
    )
    PenpotCardRow(
        onClick = { onCopy(color.color?.uppercase() ?: value) }, showsChevron = false,
        trailing = { Text(value, style = workSans(TextRole.Footnote), color = Penpot.colors.foreground) },
    ) {
        AssetSwatch(color, server)
        Text(color.name, Modifier.padding(start = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TypographyRow(typography: LibraryTypography, context: RenderContext?, customFonts: List<FontVariant>?, onCopy: () -> Unit) {
    PenpotCardRow(onClick = onCopy, showsChevron = false) {
        Box(Modifier.size(48.dp, 34.dp), contentAlignment = Alignment.Center) {
            // "Ag" in the typography's own font, drawn by the renderer, in the text color.
            if (context != null && (!typography.fontId.startsWith("custom-") || customFonts != null)) {
                val tint = Penpot.colors.foreground
                RenderedPicture("typography-${typography.id}", tint) {
                    ViewerApp.instance.boardRenderer.image(
                        PenpotSVG.typographySample(
                            typography.fontId, typography.fontFamily, typography.fontVariantId, typography.fontWeight, typography.fontStyle,
                            context.server, customFonts.orEmpty(),
                        ),
                        "typography-${typography.id}", context,
                    )
                }
            }
        }
        Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(typography.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(typography.fontDescription, style = workSans(TextRole.Footnote), color = Penpot.colors.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(typography.metricsDescription, style = workSans(TextRole.Footnote), color = Penpot.colors.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * The set shown (the picked one, else the first active, else the first) and a theme picker per
 * group, one theme each, as Penpot's theme switch picks them. A theme picked here is only for
 * looking ([TokenThemeChoices]); [ownThemes] are the file's own.
 */
@Composable
private fun TokenSetCard(
    tokens: TokenLibrary, set: TokenLibrary.TokenSet, fileID: String, ownThemes: List<String>, onSelect: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PenpotCard {
            PenpotCardRow(trailing = { PenpotMenuPicker(set.name, tokens.sets.map { it.name to it.name }, onSelect) }) {
                Text(stringResource(R.string.set))
            }
            val none = stringResource(R.string.none)
            for ((group, themes) in tokens.themeGroups) {
                PenpotCardDivider()
                PenpotCardRow(trailing = {
                    PenpotMenuPicker(
                        themes.firstOrNull { it.id in tokens.activeThemes }?.id.orEmpty(),
                        listOf("" to none) + themes.map { it.id to it.name },
                        { id ->
                            // `id` becomes its group's theme (none for ""), for looking only.
                            val others = themes.map { it.id }.toSet()
                            val active = tokens.activeThemes.filter { it !in others } + listOfNotNull(id.ifEmpty { null })
                            TokenThemeChoices.set(if (active.toSet() == ownThemes.toSet()) null else active, fileID)
                        },
                    )
                }) { Text(group.ifEmpty { stringResource(R.string.theme) }) }
            }
        }
        if (TokenThemeChoices.themes(fileID) != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.only_here_the_file_keeps_its_own_themes), Modifier.weight(1f),
                    style = workSans(TextRole.Footnote), color = Penpot.colors.secondaryText)
                PenpotButton(stringResource(R.string.file_s_themes), { TokenThemeChoices.set(null, fileID) }, role = ButtonRole.Link)
            }
        }
        // Penpot marks a set no active theme turns on: its tokens apply to nothing.
        if (!tokens.isActive(set)) Text(stringResource(R.string.inactive), style = workSans(TextRole.Footnote), color = Penpot.colors.secondaryText)
    }
}

@Composable
private fun TokenRow(token: TokenLibrary.Token, isColor: Boolean, resolved: String?, copy: (String) -> Unit) {
    val shown = resolved ?: token.value
    val danger = Penpot.colors.dangerText
    val secondary = Penpot.colors.secondaryText
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.copy_to_clipboard)) { copy(shown) }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (isColor) {
            val parsed = ParsedColor.of(shown)
            Box(
                Modifier.padding(top = 2.dp).size(24.dp)
                    .background(parsed?.let { Color(it.red.toFloat(), it.green.toFloat(), it.blue.toFloat(), it.alpha.toFloat()) } ?: Color.Transparent,
                        RoundedCornerShape(4.dp))
                    .border(0.5.dp, Penpot.colors.foreground.copy(alpha = 0.2f), RoundedCornerShape(4.dp)),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(token.name, style = workSans(TextRole.Callout, FontWeight.Medium), maxLines = 2)
            // The value, and what it is written as when that is a reference or a formula.
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = if (resolved == null) danger else Penpot.colors.foreground)) { append(shown) }
                    if (resolved != token.value) withStyle(SpanStyle(color = secondary)) { append("  ${token.value}") }
                },
                fontFamily = FontFamily.Monospace, fontSize = 13.sp,
            )
            token.description?.takeIf { it.isNotEmpty() }?.let { Text(it, style = workSans(TextRole.Caption), color = secondary) }
        }
    }
}

/** A library color as Penpot's swatch: solid, a gradient, or an image fill. */
@Composable
private fun AssetSwatch(color: LibraryColor, server: String?) {
    val shape = RoundedCornerShape(4.dp)
    val solid = color.color?.let(ParsedColor::of)
    val brush: Brush? = when {
        solid != null -> Brush.linearGradient(List(2) { Color(solid.red.toFloat(), solid.green.toFloat(), solid.blue.toFloat(), (solid.alpha * (color.opacity ?: 1.0)).toFloat()) })
        color.gradient?.stops?.isNotEmpty() == true -> {
            val gradient = color.gradient!!
            val stops = gradient.stops.mapNotNull { stop ->
                ParsedColor.of(stop.color)?.let {
                    stop.offset.toFloat() to Color(it.red.toFloat(), it.green.toFloat(), it.blue.toFloat(), (it.alpha * (stop.opacity ?: 1.0)).toFloat())
                }
            }.toTypedArray()
            if (stops.size < 2) null else if (gradient.type == "radial") Brush.radialGradient(*stops) else Brush.linearGradient(*stops)
        }
        else -> null
    }
    Box(Modifier.size(24.dp).clip(shape).then(if (brush != null) Modifier.background(brush) else Modifier)
        .border(0.5.dp, Penpot.colors.foreground.copy(alpha = 0.2f), shape)) {
        val image = color.image
        if (image != null && server != null) {
            AsyncImage(mediaURL(server, image.id), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}
