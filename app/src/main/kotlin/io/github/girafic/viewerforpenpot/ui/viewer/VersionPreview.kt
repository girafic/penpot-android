package io.github.girafic.viewerforpenpot.ui.viewer

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.produceState
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Slider
import io.github.girafic.viewerforpenpot.ui.components.PenpotSegmentedPicker
import io.github.girafic.viewerforpenpot.model.VersionDifferences
import io.github.girafic.viewerforpenpot.model.VersionCompareLayout
import io.github.girafic.viewerforpenpot.model.VersionCompareMode
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.Board
import io.github.girafic.viewerforpenpot.model.FileSnapshot
import io.github.girafic.viewerforpenpot.model.FileVersion
import io.github.girafic.viewerforpenpot.model.PenpotPageSummary
import io.github.girafic.viewerforpenpot.model.VersionComparison
import io.github.girafic.viewerforpenpot.model.VersionComparison.Change
import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.net.fileVersion
import io.github.girafic.viewerforpenpot.render.RenderContext
import io.github.girafic.viewerforpenpot.render.RenderKey
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.ButtonRole
import io.github.girafic.viewerforpenpot.ui.components.ButtonSize
import io.github.girafic.viewerforpenpot.ui.components.ConfirmDialog
import io.github.girafic.viewerforpenpot.ui.components.EmptyStateView
import io.github.girafic.viewerforpenpot.ui.components.ErrorStateView
import io.github.girafic.viewerforpenpot.ui.components.FullScreenDialog
import io.github.girafic.viewerforpenpot.ui.components.LoadingView
import io.github.girafic.viewerforpenpot.ui.components.PencilLoader
import io.github.girafic.viewerforpenpot.ui.components.PenpotButton
import io.github.girafic.viewerforpenpot.ui.components.PenpotIcon
import io.github.girafic.viewerforpenpot.ui.components.PenpotIconButton
import io.github.girafic.viewerforpenpot.ui.errorMessage
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt
import java.io.File

/**
 * Penpot's "Preview version" (`enter-preview`, `data/workspace/versions.cljs`; the iOS app's
 * `VersionPreviewView`): a version of the file, read-only. Its pages' boards are drawn from the
 * version (`get-file-snapshot`, Penpot ≥ 2.16), the ones changed or deleted since are marked,
 * the ones added since follow, and a board opens the comparison with the file now
 * ([VersionCompare]). Penpot's banner, "Previewing version: …" with Exit and Restore, sits at
 * the bottom.
 */
@Composable
fun VersionPreview(
    fileID: String,
    teamID: String?,
    snapshot: FileSnapshot,
    /** What the banner calls the version: its name, or "Autosaved" and the date. */
    title: String,
    /** What a board of the file now is drawn with (its live revision, else the file's). */
    currentContext: (Board) -> RenderContext?,
    canRestore: Boolean,
    onRestore: () -> Unit,
    onDismiss: () -> Unit,
) {
    val appState = ViewerApp.instance.appState
    val client = appState.client
    val context = LocalContext.current
    var version by remember { mutableStateOf<FileVersion?>(null) }
    var failure by remember { mutableStateOf<Throwable?>(null) }
    var unsupported by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var pageID by remember { mutableStateOf("") }
    /** The version's pages read so far ([FileVersion.summary]): a page is read when it is shown. */
    val summaries = remember { mutableStateMapOf<String, PenpotPageSummary>() }
    /** Pages that couldn't be read. */
    val pageErrors = remember { mutableStateMapOf<String, Throwable>() }
    /** Each page compared with the page now; none where that failed. */
    val comparisons = remember { mutableStateMapOf<String, VersionComparison>() }
    var comparing by remember { mutableStateOf<String?>(null) }
    var confirmsRestore by remember { mutableStateOf(false) }

    LaunchedEffect(attempt) {
        client ?: return@LaunchedEffect
        failure = null
        try {
            val loaded = client.fileVersion(fileID, snapshot.id, File(context.cacheDir, "versions"))
            version?.close()
            summaries.clear()
            pageErrors.clear()
            comparisons.clear()
            version = loaded
            if (loaded.pages.none { it.id == pageID }) pageID = loaded.pages.firstOrNull()?.id.orEmpty()
        } catch (error: PenpotError.Unauthorized) {
            appState.logout()
        } catch (error: PenpotError) {
            if (error.isUnknownCommand) unsupported = true else failure = error
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Exception) {
            failure = error
        }
    }
    // The version's file goes with the preview.
    DisposableEffect(Unit) { onDispose { version?.close() } }
    // The version's page is read when it is shown, then compared with the page now
    // (`get-page`). A page deleted since has every board deleted; where the page can't be had,
    // the boards go unmarked.
    LaunchedEffect(version, pageID, pageErrors[pageID]) {
        val loaded = version ?: return@LaunchedEffect
        if (pageID.isEmpty() || pageID in pageErrors) return@LaunchedEffect
        if (pageID !in summaries) {
            val page = pageID
            try {
                withContext(Dispatchers.Default) { loaded.summary(page) }?.let { summaries[page] = it } ?: return@LaunchedEffect
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                pageErrors[page] = error
                return@LaunchedEffect
            }
        }
        if (pageID in comparisons || client == null) return@LaunchedEffect
        val json = try {
            client.pageJSON(fileID, pageID)
        } catch (error: PenpotError) {
            if (error.serverErrorCode == "object-not-found") null else return@LaunchedEffect
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Exception) {
            return@LaunchedEffect
        }
        runCatching { withContext(Dispatchers.Default) { VersionComparison.of(loaded, pageID, json) } }
            .onSuccess { comparisons[pageID] = it }
    }

    val loaded = version
    val versionContext = remember(loaded, client) {
        if (loaded == null || client == null) null else RenderContext(client, fileID, null, teamID, version = loaded)
    }
    val page = summaries[pageID]
    val pageError = pageErrors[pageID]
    val comparison = comparisons[pageID]

    FullScreenDialog(onDismiss) {
        val boardID = comparing
        if (boardID != null && loaded != null && versionContext != null) {
            BackHandler { comparing = null }
            val before = page?.boards?.firstOrNull { it.id == boardID }
            val after = comparison?.current?.get(boardID)
            VersionCompare(
                name = before?.name ?: after?.name.orEmpty(),
                before = before, after = after,
                change = if (before == null) Change.Added else comparison?.changes?.get(boardID),
                versionContext = versionContext, currentContext = after?.let(currentContext),
                onBack = { comparing = null },
            )
            return@FullScreenDialog
        }
        Column(Modifier.fillMaxSize().background(Penpot.colors.page)) {
            Box(Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(horizontal = 4.dp)) {
                PenpotIconButton(AppIcon.Close, stringResource(R.string.exit), onDismiss, Modifier.align(Alignment.CenterStart))
                if (loaded != null) {
                    PageSwitcherNamed(loaded.pages.map { it.id to it.name }, pageID, { pageID = it }, fallbackTitle = "",
                        modifier = Modifier.align(Alignment.Center).padding(horizontal = 56.dp))
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    unsupported -> EmptyStateView(
                        stringResource(R.string.preview_unavailable), AppIcon.History, Modifier.fillMaxSize(),
                        description = stringResource(R.string.this_penpot_server_can_t_show_earlier_versions_requires),
                    )
                    failure != null -> ErrorStateView(context.errorMessage(failure!!), Modifier.fillMaxSize()) { attempt += 1 }
                    loaded == null -> LoadingView(Modifier.fillMaxSize())
                    pageError != null -> ErrorStateView(context.errorMessage(pageError), Modifier.fillMaxSize()) {
                        pageErrors.remove(pageID)
                    }
                    page == null && loaded.pages.isNotEmpty() -> LoadingView(Modifier.fillMaxSize())
                    page == null || (page.boards.isEmpty() && comparison?.added.isNullOrEmpty()) ->
                        EmptyStateView(stringResource(R.string.no_boards_on_this_page), AppIcon.Board, Modifier.fillMaxSize())
                    else -> LazyVerticalGrid(
                        GridCells.Adaptive(160.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        items(page.boards, key = { it.id }) { board ->
                            VersionBoardCard(board, versionContext, comparison?.changes?.get(board.id)) { comparing = board.id }
                        }
                        val added = comparison?.added.orEmpty()
                        if (added.isNotEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Text(stringResource(R.string.boards_added_since_this_version), Modifier.padding(top = 8.dp),
                                    style = workSans(TextRole.Headline), color = Penpot.colors.foreground)
                            }
                            items(added, key = { "added-${it.id}" }) { board ->
                                VersionBoardCard(board, currentContext(board), Change.Added) { comparing = board.id }
                            }
                        }
                    }
                }
            }
            // Penpot's banner, on the page color: on the surface color, Exit's tonal fill would vanish.
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(Penpot.colors.foreground.copy(alpha = 0.15f)))
            Column(
                Modifier.fillMaxWidth().background(Penpot.colors.page).navigationBarsPadding().padding(16.dp).penpotReadableWidth(ReadableWidth.Form),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(R.string.previewing_version_x, title), style = workSans(TextRole.Subheadline),
                    color = Penpot.colors.foreground, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PenpotButton(stringResource(R.string.exit), onDismiss, Modifier.weight(1f), ButtonRole.Secondary, ButtonSize.Compact,
                        fullWidth = true, besidePrimary = canRestore)
                    if (canRestore) {
                        PenpotButton(stringResource(R.string.restore), { confirmsRestore = true }, Modifier.weight(1f),
                            ButtonRole.Primary, ButtonSize.Compact, fullWidth = true)
                    }
                }
            }
        }
        if (confirmsRestore) {
            ConfirmDialog(
                stringResource(R.string.restore_this_version), stringResource(R.string.the_file_s_current_content_will_be_replaced_by_this_version),
                stringResource(R.string.restore),
                onConfirm = {
                    confirmsRestore = false
                    onRestore()
                    onDismiss()
                },
                onDismiss = { confirmsRestore = false },
            )
        }
    }
}

/** A board in the version's grid: the version's picture (or, added since, the one of now), marked where it changed or was deleted since. */
@Composable
private fun VersionBoardCard(board: Board, context: RenderContext?, change: Change?, onOpen: () -> Unit) {
    val colors = Penpot.colors
    val shape = RoundedCornerShape(8.dp)
    Column(Modifier.clickable(onClick = onOpen), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box {
            BoardImage(
                board, null, context,
                Modifier.fillMaxWidth().height(140.dp).clip(shape).background(colors.page)
                    .border(if (change == Change.Changed) 2.dp else 0.5.dp,
                        if (change == Change.Changed) colors.accent else colors.foreground.copy(alpha = 0.15f), shape)
                    .padding(8.dp),
            )
            when (change) {
                Change.Changed -> Badge(stringResource(R.string.changed), colors.accent, Modifier.align(Alignment.TopEnd))
                Change.Deleted -> Badge(stringResource(R.string.deleted), colors.danger, Modifier.align(Alignment.TopEnd))
                else -> Unit
            }
        }
        Text(board.name, style = workSans(TextRole.Subheadline), color = colors.foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Badge(text: String, color: Color, modifier: Modifier) {
    Text(
        text, modifier.padding(6.dp).background(color, RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
        style = workSans(TextRole.Caption), color = Color.White,
    )
}

/**
 * A board of a version beside the board now (the iOS app's `VersionCompareView`): both drawn
 * to one scale from their top-left corner, the version left of a divider and the board now right
 * of it. Drag the handle (or tap the board) to move it. A board deleted or added since shows alone.
 */
@Composable
private fun VersionCompare(
    name: String,
    before: Board?,
    after: Board?,
    change: Change?,
    versionContext: RenderContext,
    currentContext: RenderContext?,
    onBack: () -> Unit,
) {
    val colors = Penpot.colors
    val beforeImage = before?.let { rememberBoardRender(it, versionContext, RenderKey.Kind.Detail) }
    val afterImage = after?.let { rememberBoardRender(it, currentContext, RenderKey.Kind.Detail) }
    val comparesBoth = before != null && after != null
    var split by remember { mutableFloatStateOf(0.5f) }
    var mode by remember { mutableStateOf(VersionCompareMode.Divider) }
    // How much of the board now shows over the version (Overlay).
    var overlayOpacity by remember { mutableFloatStateOf(0.5f) }
    // The changed pixels marked (Differences), drawn once asked for.
    val differences by produceState<android.graphics.Bitmap?>(null, mode, beforeImage, afterImage) {
        if (mode != VersionCompareMode.Differences || before == null || after == null || beforeImage == null || afterImage == null) return@produceState
        value = withContext(Dispatchers.Default) { differenceImage(beforeImage, before, afterImage, after) }
    }
    val caption = when (change) {
        Change.Changed -> R.string.changed_since_this_version
        Change.Unchanged -> R.string.no_changes_since_this_version
        Change.Deleted -> R.string.deleted_since_this_version
        Change.Added -> R.string.added_since_this_version
        null -> null
    }

    Column(Modifier.fillMaxSize().background(colors.page)) {
        Box(Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(horizontal = 4.dp)) {
            PenpotIconButton(AppIcon.ChevronLeft, stringResource(R.string.back), onBack, Modifier.align(Alignment.CenterStart))
            Text(name, Modifier.align(Alignment.Center).padding(horizontal = 56.dp), style = workSans(TextRole.Headline),
                color = colors.foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val density = LocalDensity.current
            val unitsWidth = max(before?.selrect?.width ?: 0.0, after?.selrect?.width ?: 0.0).toFloat()
            val unitsHeight = max(before?.selrect?.height ?: 0.0, after?.selrect?.height ?: 0.0).toFloat()
            val layout = VersionCompareLayout.of(unitsWidth, unitsHeight, maxWidth.value, maxHeight.value, WideLayout.isWide(maxWidth))
            val scale = layout.scale
            val width = layout.width.dp
            val widthPx = with(density) { width.toPx() }
            val divider = when {
                comparesBoth -> split
                before != null -> 1f
                else -> 0f
            }
            val slides = comparesBoth && mode == VersionCompareMode.Divider
            if ((before != null && beforeImage == null) || (after != null && afterImage == null)) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { PencilLoader(Modifier.width(44.dp)) }
            } else {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                        .padding(top = layout.top.dp, bottom = VersionCompareLayout.INSET.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.size(width, layout.height.dp)
                            .border(1.dp, colors.foreground.copy(alpha = 0.15f))
                            .pointerInput(slides, widthPx) {
                                if (slides) detectTapGestures { split = (it.x / widthPx).coerceIn(0f, 1f) }
                            },
                    ) {
                        val marked = differences
                        if (comparesBoth && mode == VersionCompareMode.Differences) {
                            if (marked != null) {
                                Image(marked.asImageBitmap(), name, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                            } else {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { PencilLoader(Modifier.width(44.dp)) }
                            }
                        } else if (comparesBoth && mode == VersionCompareMode.Overlay && beforeImage != null && afterImage != null) {
                            Image(beforeImage.asImageBitmap(), before.name,
                                Modifier.size((before.selrect.width.toFloat() * scale).dp, (before.selrect.height.toFloat() * scale).dp),
                                contentScale = ContentScale.FillBounds)
                            Image(afterImage.asImageBitmap(), after.name,
                                Modifier.size((after.selrect.width.toFloat() * scale).dp, (after.selrect.height.toFloat() * scale).dp)
                                    .graphicsLayer { alpha = overlayOpacity },
                                contentScale = ContentScale.FillBounds)
                        } else {
                            if (before != null && beforeImage != null) {
                                Image(beforeImage.asImageBitmap(), before.name,
                                    Modifier.size((before.selrect.width.toFloat() * scale).dp, (before.selrect.height.toFloat() * scale).dp)
                                        .drawWithContent { clipRect(right = divider * widthPx) { this@drawWithContent.drawContent() } },
                                    contentScale = ContentScale.FillBounds)
                            }
                            if (after != null && afterImage != null) {
                                Image(afterImage.asImageBitmap(), after.name,
                                    Modifier.size((after.selrect.width.toFloat() * scale).dp, (after.selrect.height.toFloat() * scale).dp)
                                        .drawWithContent { clipRect(left = divider * widthPx) { this@drawWithContent.drawContent() } },
                                    contentScale = ContentScale.FillBounds)
                            }
                        }
                        if (slides) {
                            Box(Modifier.offset { IntOffset((divider * widthPx).roundToInt() - 1.dp.roundToPx(), 0) }
                                .width(2.dp).fillMaxHeight().background(colors.accent))
                        }
                    }
                }
                if (comparesBoth && mode != VersionCompareMode.Differences) {
                    // Over a narrow board they reach past its edges rather than wrap.
                    Row(Modifier.align(Alignment.TopCenter).padding(top = (layout.top - 8).dp).width(maxOf(width, 280.dp)).padding(horizontal = 8.dp)) {
                        Pill(stringResource(R.string.this_version))
                        Spacer(Modifier.weight(1f))
                        Pill(stringResource(R.string.current_version))
                    }
                }
                if (slides) {
                    val compare = stringResource(R.string.compare)
                    Box(
                        Modifier.offset { IntOffset((layout.left.dp.toPx() + divider * widthPx - 24.dp.toPx()).roundToInt(), (layout.handleY - 24).dp.roundToPx()) }
                            .size(48.dp)
                            .pointerInput(widthPx) {
                                detectHorizontalDragGestures { change, amount ->
                                    change.consume()
                                    split = (split + amount / widthPx).coerceIn(0f, 1f)
                                }
                            }
                            .semantics {
                                contentDescription = compare
                                progressBarRangeInfo = ProgressBarRangeInfo(split, 0f..1f)
                                setProgress { value ->
                                    split = value.coerceIn(0f, 1f)
                                    true
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            Modifier.size(36.dp).shadow(4.dp, CircleShape).background(colors.accent, CircleShape),
                            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PenpotIcon(AppIcon.ChevronRight, null, Modifier.rotate(180f), size = 12.dp, tint = Color.White)
                            PenpotIcon(AppIcon.ChevronRight, null, size = 12.dp, tint = Color.White)
                        }
                    }
                }
            }
        }
        // On the page color, as the preview's banner: on the surface color the tabs' own fill would vanish.
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.foreground.copy(alpha = 0.15f)))
        Column(Modifier.fillMaxWidth().background(colors.page).navigationBarsPadding().padding(12.dp).penpotReadableWidth(ReadableWidth.Form),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (comparesBoth && beforeImage != null && afterImage != null) {
                PenpotSegmentedPicker(mode, { mode = it }, listOf(
                    VersionCompareMode.Divider to stringResource(R.string.divider),
                    VersionCompareMode.Overlay to stringResource(R.string.overlay),
                    VersionCompareMode.Differences to stringResource(R.string.differences),
                ))
                if (mode == VersionCompareMode.Overlay) {
                    val label = stringResource(R.string.opacity_of_the_current_version)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(stringResource(R.string.this_version), style = workSans(TextRole.Caption), color = colors.secondaryText)
                        Slider(overlayOpacity, { overlayOpacity = it }, Modifier.weight(1f).semantics { contentDescription = label },
                            colors = SliderDefaults.colors(thumbColor = colors.accent, activeTrackColor = colors.accent,
                                inactiveTrackColor = colors.foreground.copy(alpha = 0.15f)))
                        Text(stringResource(R.string.current_version), style = workSans(TextRole.Caption), color = colors.secondaryText)
                    }
                }
            }
            val text = if (comparesBoth && mode == VersionCompareMode.Differences) R.string.changed_pixels_are_marked_in_pink else caption
            if (text != null) {
                Text(stringResource(text), Modifier.fillMaxWidth(),
                    style = workSans(TextRole.Subheadline), color = colors.secondaryText, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

@Composable
private fun Pill(text: String) {
    Text(text, Modifier.background(Penpot.colors.surface.copy(alpha = 0.9f), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
        style = workSans(TextRole.Caption), color = Penpot.colors.foreground)
}

/**
 * The version and the board now drawn over white at one scale from their top-left corner, every
 * pixel that changed marked ([VersionDifferences]).
 */
private fun differenceImage(old: android.graphics.Bitmap, before: Board, new: android.graphics.Bitmap, after: Board): android.graphics.Bitmap? {
    val unitsWidth = max(before.selrect.width, after.selrect.width)
    val unitsHeight = max(before.selrect.height, after.selrect.height)
    if (unitsWidth <= 0 || unitsHeight <= 0) return null
    val k = minOf(VersionDifferences.MAX_PIXELS / max(unitsWidth, unitsHeight), 3.0)
    val width = (unitsWidth * k).roundToInt().coerceAtLeast(1)
    val height = (unitsHeight * k).roundToInt().coerceAtLeast(1)
    fun pixels(image: android.graphics.Bitmap, board: Board): IntArray {
        val canvasBitmap = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(canvasBitmap)
        canvas.drawColor(android.graphics.Color.WHITE)
        val target = android.graphics.RectF(0f, 0f, (board.selrect.width * k).toFloat(), (board.selrect.height * k).toFloat())
        canvas.drawBitmap(image, null, target, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        return IntArray(width * height).also { canvasBitmap.getPixels(it, 0, width, 0, 0, width, height); canvasBitmap.recycle() }
    }
    val result = VersionDifferences.compare(pixels(old, before), pixels(new, after))
    return android.graphics.Bitmap.createBitmap(result, width, height, android.graphics.Bitmap.Config.ARGB_8888)
}
