package io.github.girafic.viewerforpenpot.ui.viewer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.Board
import io.github.girafic.viewerforpenpot.model.FileSearchCorpus
import io.github.girafic.viewerforpenpot.model.FileSearchIndex
import io.github.girafic.viewerforpenpot.model.FileSearchResults
import io.github.girafic.viewerforpenpot.model.LibraryComponent
import io.github.girafic.viewerforpenpot.model.PenpotPageSummary
import io.github.girafic.viewerforpenpot.model.SearchQuery
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.EmptyStateView
import io.github.girafic.viewerforpenpot.ui.components.PencilLoader
import io.github.girafic.viewerforpenpot.ui.components.PenpotCard
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardDivider
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardRow
import io.github.girafic.viewerforpenpot.ui.components.PenpotIcon
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.NumberFormat

/**
 * A file's search (the iOS app's `FileSearchModel`): what it found for the field's text, and
 * the index it reads ([FileSearchIndex]), which comes with a freshly loaded file, from the
 * cache, or page by page from the server for a file whose cached outline is older than the
 * search.
 */
class FileSearchModel {
    var results by mutableStateOf<FileSearchResults?>(null)
        private set
    var resultsQuery by mutableStateOf(SearchQuery(""))
        private set

    /** Pages still being read: the search doesn't cover them yet. */
    var pagesLeft by mutableIntStateOf(0)
        private set

    private var entries: Map<String, List<FileSearchIndex.Entry>> = emptyMap()
    private var revision: Int? = null
    private var corpus: Pair<Any, FileSearchCorpus>? = null

    /** Bumped whenever the index takes in more: the results are searched again. */
    var version by mutableIntStateOf(0)
        private set

    /**
     * The index for [pages]: [index] when the file came fresh, else page by page from the
     * server (`get-page`), cached once complete.
     */
    suspend fun prepare(model: FileViewerModel, index: FileSearchIndex?, pages: List<PenpotPageSummary>) {
        if (revision != model.revision) entries = emptyMap()
        if (index != null && index.revision == model.revision) {
            entries = index.pages
            revision = index.revision
            version += 1
        }
        val missing = pages.filter { it.id !in entries }
        if (missing.isEmpty()) return
        val client = ViewerApp.instance.appState.client ?: return
        revision = model.revision
        pagesLeft = missing.size
        var complete = true
        for (page in missing) {
            val found = runCatching { client.page(model.fileID, page.id) }.getOrNull()?.let { data ->
                withContext(Dispatchers.Default) { FileSearchIndex.entries(data) }
            }
            if (found == null) complete = false
            // Not searched this time where it failed; the next search asks again.
            entries = entries + (page.id to found.orEmpty())
            pagesLeft -= 1
            version += 1
        }
        if (complete) {
            ViewerApp.instance.outlines.storeSearch(FileSearchIndex(revision, entries), client.baseURL, model.fileID)
        }
    }

    /** Searches for [text], a moment after the last keystroke (the caller's effect restarts on each). */
    suspend fun run(text: String, pages: List<PenpotPageSummary>, components: List<LibraryComponent>, live: Map<String, List<FileSearchIndex.Entry>>) {
        val query = SearchQuery(text.trim())
        if (query.isEmpty) {
            results = null
            return
        }
        delay(120)
        val key = listOf(version, live, pages.map { page -> page.id to page.boards.map { it.id to it.name } })
        // Pages that changed live are searched as they are now.
        val corpus = this.corpus?.takeIf { it.first == key }?.second
            ?: withContext(Dispatchers.Default) { FileSearchCorpus(pages, entries + live) }.also { this.corpus = key to it }
        results = withContext(Dispatchers.Default) { corpus.search(query, pages, components) }
        resultsQuery = query
    }
}

/**
 * What a file's search found (the iOS app's `FileSearchResultsView`): its pages, boards and
 * components by name, then the texts and layer names inside the boards (Penpot's layers
 * panel searches those two). A text or a layer opens its board with Inspect on it; one
 * outside every board opens the page's canvas.
 */
@Composable
fun FileSearchResultsView(
    search: FileSearchModel,
    text: String,
    pages: List<PenpotPageSummary>,
    boardTile: @Composable (Board) -> Unit,
    onBoard: (Board, String?) -> Unit,
    onCanvas: (PenpotPageSummary) -> Unit,
) {
    val results = search.results
    if (results != null && results.isEmpty && search.pagesLeft == 0) {
        EmptyStateView(stringResource(R.string.no_matches_found_for_x, text.trim()), AppIcon.Search,
            description = stringResource(R.string.try_a_different_search_term))
        return
    }
    var expanded by remember { mutableStateOf(emptySet<String>()) }
    val query = search.resultsQuery
    fun <T> shown(items: List<T>, kind: String) = if (kind in expanded) items else items.take(LIMIT)
    val showAll: (String) -> Unit = { expanded = expanded + it }
    LazyVerticalGrid(GridCells.Adaptive(160.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        fun full(key: String, content: @Composable () -> Unit) = item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }
        if (search.pagesLeft > 0) full("searching") {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                PencilLoader(Modifier.width(44.dp))
                Text(stringResource(R.string.searching_for_x, text.trim()), style = workSans(TextRole.Footnote), color = Penpot.colors.secondaryText)
            }
        }
        if (results == null) return@LazyVerticalGrid
        if (results.pages.isNotEmpty()) full("pages") {
            ResultSection(stringResource(R.string.pages), results.pages.size) {
                PenpotCard {
                    Rows(shown(results.pages, "pages"), results.pages.size, { showAll("pages") }) { page ->
                        ResultRow(AppIcon.Document, highlighted(page.name, query), null) { onCanvas(page) }
                    }
                }
            }
        }
        if (results.boards.isNotEmpty()) {
            full("boards") { ResultHeader(stringResource(R.string.boards), results.boards.size) }
            items(shown(results.boards, "boards"), key = { "board-${it.id}" }) { board -> boardTile(board) }
            if ("boards" !in expanded && results.boards.size > LIMIT) full("boards-all") {
                TextButton({ showAll("boards") }) { Text(stringResource(R.string.show_all), color = Penpot.colors.accent) }
            }
        }
        if (results.components.isNotEmpty()) full("components") {
            ResultSection(stringResource(R.string.components), results.components.size) {
                PenpotCard {
                    Rows(shown(results.components, "components"), results.components.size, { showAll("components") }) { component ->
                        val board = component.mainInstance ?: return@Rows
                        val page = if (pages.size > 1) pages.firstOrNull { it.id == board.pageID }?.name else null
                        val detail = listOfNotNull(component.path?.takeIf { it.isNotEmpty() }, page).joinToString(" · ")
                        ResultRow(AppIcon.Component, highlighted(component.name, query), detail) { onBoard(board, null) }
                    }
                }
            }
        }
        for ((kind, title, hits) in listOf(
            Triple("texts", R.string.texts, results.texts),
            Triple("layers", R.string.layers, results.layers),
        )) {
            if (hits.isEmpty()) continue
            full(kind) {
                ResultSection(stringResource(title), hits.size) {
                    PenpotCard {
                        Rows(shown(hits, kind), hits.size, { showAll(kind) }) { hit -> Hit(hit, pages, query, onBoard, onCanvas) }
                    }
                }
            }
        }
    }
}

/** More than this many of a kind wait behind "Show All". */
private const val LIMIT = 50

/** A text or a layer: its board with Inspect on it, or the canvas where it lies outside every board. */
@Composable
private fun Hit(
    hit: FileSearchResults.Hit,
    pages: List<PenpotPageSummary>,
    query: SearchQuery,
    onBoard: (Board, String?) -> Unit,
    onCanvas: (PenpotPageSummary) -> Unit,
) {
    val page = pages.firstOrNull { it.id == hit.pageID } ?: return
    val board = hit.entry.boardID?.let { id -> page.boards.firstOrNull { it.id == id } }
    val icon = when (hit.entry.kind) {
        FileSearchIndex.Entry.Kind.TEXT -> AppIcon.Text
        FileSearchIndex.Entry.Kind.LAYER -> when (hit.entry.icon) {
            FileSearchIndex.Entry.Icon.BOARD -> AppIcon.Board
            FileSearchIndex.Entry.Icon.COMPONENT -> AppIcon.Component
            FileSearchIndex.Entry.Icon.IMAGE -> AppIcon.Image
            FileSearchIndex.Entry.Icon.TEXT -> AppIcon.Text
            null -> null
        }
    }
    val detail = listOfNotNull(board?.name, page.name).joinToString(" · ")
    ResultRow(icon, highlighted(snippet(hit.entry.text, query), query), detail) {
        if (board != null) onBoard(board, hit.entry.shapeID) else onCanvas(page)
    }
}

@Composable
private fun ResultHeader(title: String, count: Int) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(title, style = workSans(TextRole.Title3, FontWeight.Bold))
        Spacer(Modifier.weight(1f))
        Text(NumberFormat.getIntegerInstance().format(count), style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText)
    }
}

@Composable
private fun ResultSection(title: String, count: Int, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ResultHeader(title, count)
        content()
    }
}

/** A card's rows, a hairline between each two, and "Show All" under the first fifty. */
@Composable
private fun <T> Rows(visible: List<T>, total: Int, onShowAll: () -> Unit, row: @Composable (T) -> Unit) {
    visible.forEachIndexed { index, item ->
        if (index > 0) PenpotCardDivider()
        row(item)
    }
    if (visible.size < total) {
        PenpotCardDivider()
        PenpotCardRow(onClick = onShowAll, showsChevron = false) {
            Text(stringResource(R.string.show_all), style = workSans(TextRole.Subheadline), color = Penpot.colors.accent)
        }
    }
}

@Composable
private fun ResultRow(icon: AppIcon?, text: AnnotatedString, detail: String?, onClick: () -> Unit) {
    PenpotCardRow(onClick = onClick) {
        Box(Modifier.size(16.dp)) { icon?.let { PenpotIcon(it, null, size = 16.dp, tint = Penpot.colors.secondaryText) } }
        Column(Modifier.padding(start = 10.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text, style = workSans(TextRole.Subheadline), color = Penpot.colors.secondaryText, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!detail.isNullOrEmpty()) {
                Text(detail, style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** A long text from a little before its first match, so the match shows. */
private fun snippet(text: String, query: SearchQuery): String {
    val match = query.firstMatch(text)
    if (text.length <= 60 || match == null || match.first <= 30) return text
    val start = match.first - 20
    val space = text.indexOf(' ', start)
    val from = if (space in start until match.first) space + 1 else start
    return "…" + text.substring(from)
}

/** The text with what the search found in it in the semibold foreground. */
@Composable
private fun highlighted(text: String, query: SearchQuery): AnnotatedString {
    val strong = SpanStyle(fontWeight = FontWeight.SemiBold, color = Penpot.colors.foreground)
    return buildAnnotatedString {
        append(text)
        for (term in query.terms) {
            val single = SearchQuery(term)
            var offset = 0
            while (offset < text.length) {
                val range = single.firstMatch(text.substring(offset)) ?: break
                addStyle(strong, offset + range.first, offset + range.last + 1)
                offset += range.last + 1
            }
        }
    }
}
