package io.github.girafic.viewerforpenpot.ui.viewer.inspect

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.inspect.InspectBoard
import io.github.girafic.viewerforpenpot.inspect.InspectCSS
import io.github.girafic.viewerforpenpot.inspect.InspectMarkup
import io.github.girafic.viewerforpenpot.inspect.InspectStyles
import io.github.girafic.viewerforpenpot.model.InspectLibraries
import io.github.girafic.viewerforpenpot.net.BoardExportFormat
import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.net.PenpotExport.ShapeExport
import io.github.girafic.viewerforpenpot.net.exportShape
import io.github.girafic.viewerforpenpot.svg.JSON
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.ButtonRole
import io.github.girafic.viewerforpenpot.ui.components.ErrorDialog
import io.github.girafic.viewerforpenpot.ui.components.MenuItem
import io.github.girafic.viewerforpenpot.ui.components.PencilLoader
import io.github.girafic.viewerforpenpot.ui.components.PenpotButton
import io.github.girafic.viewerforpenpot.ui.components.PenpotCard
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardDivider
import io.github.girafic.viewerforpenpot.ui.components.PenpotIcon
import io.github.girafic.viewerforpenpot.ui.components.PenpotIconButton
import io.github.girafic.viewerforpenpot.ui.components.PenpotLabel
import io.github.girafic.viewerforpenpot.ui.components.PenpotMenuPicker
import io.github.girafic.viewerforpenpot.ui.components.PenpotSegmentedPicker
import io.github.girafic.viewerforpenpot.ui.errorMessage
import io.github.girafic.viewerforpenpot.ui.offline.server
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.parseHexColor
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import io.github.girafic.viewerforpenpot.ui.viewer.ExportedFile
import io.github.girafic.viewerforpenpot.ui.viewer.ExportingOverlay
import io.github.girafic.viewerforpenpot.ui.viewer.TokenThemeChoices
import io.github.girafic.viewerforpenpot.ui.viewer.shareFiles
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Penpot's layer sidebar, then its "Styles", "Computed" (the older "Info") and "Code". */
private enum class InspectTab { Layers, Styles, Computed, Code }

/** The Code tab's sections, which Penpot's arrows fold away. */
private enum class CodeSection { Css, Markup }

/**
 * Penpot's inspect sidebar (`ui/inspect/right_sidebar.cljs`) for one shape, after the iOS
 * app's `InspectPanel`: its "Styles" tab (`styles.cljs`, Penpot's default since 2.12), the
 * panels of [InspectStyles] with the design tokens applied to the shape; its "Computed" tab
 * (the older "Info"), the attribute panels in Penpot's order for its type
 * (`attributes.cljs` `type->options`); and its "Code" tab (`code.cljs`): the CSS of the shape
 * and everything in it ([InspectCSS]), its HTML or SVG ([InspectMarkup]) and "Copy all code",
 * a page of both with the fonts and images inside.
 *
 * Every row copies what Penpot's copy button beside it copies (`property: value;`), a
 * section's title copies the whole section. Penpot leaves CSS property names and a few titles
 * ("Visibility", "Layout", "Font Family", …) untranslated; so does this panel.
 *
 * Penpot's layers sidebar is the first tab here ([InspectLayerList]); the path above the
 * tabs selects a shape's parents too. Either is the way to a group, which is never under a
 * finger by itself.
 *
 * Below the panels, as in Penpot: the component's annotation, and the shape's exports
 * (`inspect/exports.cljs`), run by Penpot's exporter ([exportTarget]; none, no exports).
 */
@Composable
fun InspectPanel(
    board: InspectBoard,
    selectedID: String,
    onSelect: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    exportTarget: InspectExportTarget? = null,
    /** The layer list is a tab here; off where it is a sidebar beside the board. */
    showsLayersTab: Boolean = true,
) {
    // Penpot opens Inspect on Styles (`inspect-styles`, on since 2.12).
    var chosenTab by rememberSaveable { mutableStateOf(InspectTab.Styles) }
    // Styles while the layer list is a sidebar of its own.
    val tab = if (!showsLayersTab && chosenTab == InspectTab.Layers) InspectTab.Styles else chosenTab
    /** The Styles tab's panels folded away, as Penpot's arrows fold them. */
    var collapsedStyles by remember { mutableStateOf(emptySet<InspectStyles.PanelKind>()) }
    /** The layer list's collapsed shapes, kept while another tab is open. */
    var collapsed by remember(board.boardID) { mutableStateOf(emptySet<String>()) }
    var format by rememberSaveable { mutableStateOf(InspectCSS.ColorFormat.Hex) }
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var copiedCount by remember { mutableIntStateOf(0) }
    var showsCopied by remember { mutableStateOf(false) }
    LaunchedEffect(copiedCount) {
        if (copiedCount == 0) return@LaunchedEffect
        showsCopied = true
        delay(1_500)
        showsCopied = false
    }
    val copy: (String) -> Unit = { text ->
        // A clip travels through a binder transaction, which fails past about a megabyte.
        if (text.isNotEmpty() && runCatching {
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("CSS", text))
            }.isSuccess
        ) {
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            // Android 13 and later confirm a copy themselves.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) copiedCount += 1
        }
    }

    // The file's library and those its shapes come from, read once per file from the outlines
    // the app keeps: annotations, tokens, color and typography names.
    val app = ViewerApp.instance
    val libraries = remember(exportTarget?.fileID) {
        exportTarget?.let { target ->
            InspectLibraries(target.fileID) { file ->
                val client = app.appState.client ?: return@InspectLibraries null
                app.outlines.entry(client.baseURL, file)?.outline?.assets
                    ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        app.offlineStore.outline(client.server, file)?.outline?.assets
                    }
            }
        }
    }
    var annotation by remember(selectedID) { mutableStateOf<String?>(null) }
    LaunchedEffect(selectedID, libraries) { annotation = libraries?.annotation(board.shape(selectedID).orEmpty()) }
    // The Styles tab's tokens, under the themes picked in the token view.
    val themes = exportTarget?.let { TokenThemeChoices.themes(it.fileID) }
    val words = InspectStyles.Words(
        stringResource(R.string.linear_gradient), stringResource(R.string.radial_gradient), stringResource(R.string.image),
        stringResource(R.string.active_themes), stringResource(R.string.active_sets),
        stringResource(R.string.background), stringResource(R.string.an_image_lies_behind_the_text_its_contrast_can_t_be_measured),
        stringResource(R.string.contrast_ratio), stringResource(R.string.large_text),
        stringResource(R.string.passes), stringResource(R.string.fails), stringResource(R.string.at_least_x),
    )
    val referenced = remember(board, selectedID) { InspectStyles.referencedFiles(board.shape(selectedID).orEmpty()) }
    val stylesContext by produceState(InspectStyles.Context(words = words), libraries, themes, referenced, words) {
        value = (libraries?.stylesContext(themes, referenced) ?: InspectStyles.Context()).with(words)
    }
    // The exports edited here, by shape, as Penpot keeps them while the view mode is open;
    // a shape not edited shows its own.
    var exportsByShape by remember(board.boardID) { mutableStateOf(emptyMap<String, List<ShapeExport>>()) }
    val exportRows = exportsByShape[selectedID] ?: ShapeExport.of(board.shape(selectedID).orEmpty())
    var exporting by remember { mutableStateOf(false) }
    var exportError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val exportSection: (@Composable () -> Unit)? = exportTarget?.let { target ->
        {
            ExportSection(exportRows, { exportsByShape = exportsByShape + (selectedID to it) }, exporting) {
                val client = app.appState.client ?: return@ExportSection
                exporting = true
                scope.launch {
                    try {
                        target.teamID?.let { app.appState.resolveProfileIfNeeded(it) }
                        // Only the exporter's progress topic, not checked: any uuid will do.
                        val profileID = app.appState.profile?.id ?: UUID.randomUUID().toString()
                        val (data, filename) = client.exportShape(target.fileID, target.pageID, selectedID,
                            board.name(selectedID), exportRows, profileID)
                        val mime = if (exportRows.size == 1) exportRows[0].format.mimeType else "application/zip"
                        context.shareFiles(listOf(ExportedFile(data, filename, mime)))
                    } catch (failure: PenpotError.Unauthorized) {
                        app.appState.logout()
                    } catch (failure: Exception) {
                        if (failure is kotlinx.coroutines.CancellationException) throw failure
                        exportError = context.errorMessage(failure)
                    } finally {
                        exporting = false
                    }
                }
            }
        }
    }

    // The Code tab: Penpot's HTML / SVG switch and folded sections, kept across shapes.
    var markupKind by rememberSaveable { mutableStateOf(InspectMarkup.Kind.Html) }
    var collapsedCode by remember { mutableStateOf(emptySet<CodeSection>()) }
    var copyingAll by remember { mutableStateOf(false) }
    val copyAllCode: () -> Unit = {
        copyingAll = true
        scope.launch {
            try {
                copy(allCode(board, selectedID, markupKind, app.appState.client))
            } finally {
                copyingAll = false
            }
        }
    }

    Box(modifier.background(Penpot.colors.page)) {
        Column(Modifier.fillMaxSize()) {
            // The color space sits beside the X, as in the iOS app: the four tabs keep the row.
            Header(board, selectedID, onSelect, onClose) {
                if (tab == InspectTab.Styles || tab == InspectTab.Computed) ColorFormatMenu(format) { format = it }
            }
            Row(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PenpotSegmentedPicker(
                    tab, { chosenTab = it },
                    listOfNotNull(
                        (InspectTab.Layers to stringResource(R.string.layers)).takeIf { showsLayersTab },
                        InspectTab.Styles to stringResource(R.string.styles),
                        InspectTab.Computed to stringResource(R.string.computed),
                        InspectTab.Code to stringResource(R.string.code),
                    ),
                    Modifier.weight(1f),
                )
            }
            when (tab) {
                InspectTab.Layers -> InspectLayerList(board, selectedID, onSelect, collapsed, { collapsed = it }, onShowInfo = { chosenTab = InspectTab.Styles })
                // Another tab or shape starts at its top.
                InspectTab.Styles -> key(selectedID) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                        Styles(
                            InspectStyles.panels(selectedID, board.objects, stylesContext, format, board.page.server),
                            copy, collapsedStyles,
                            { kind -> collapsedStyles = if (kind in collapsedStyles) collapsedStyles - kind else collapsedStyles + kind },
                            exportSection,
                        )
                    }
                }
                InspectTab.Computed -> key(selectedID) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                        Info(board, selectedID, format, copy, annotation, exportSection)
                    }
                }
                InspectTab.Code -> key(selectedID) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                        Code(
                            board, selectedID, copy, markupKind, { markupKind = it }, collapsedCode,
                            { section -> collapsedCode = if (section in collapsedCode) collapsedCode - section else collapsedCode + section },
                            copyingAll, copyAllCode,
                        )
                    }
                }
            }
        }
        if (exporting) ExportingOverlay()
        AnimatedVisibility(showsCopied, Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp), enter = fadeIn(), exit = fadeOut()) {
            Text(stringResource(R.string.copied_to_clipboard),
                Modifier.background(Penpot.colors.surface, RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 8.dp),
                style = workSans(TextRole.Footnote, FontWeight.Medium))
        }
    }
    ErrorDialog(exportError) { exportError = null }
}

/** Where the inspected shape is, for its exports. */
data class InspectExportTarget(val fileID: String, val pageID: String, val teamID: String?)

/**
 * `exports`: the shape's exports, each a format, a scale (bitmaps) and a suffix; "+" adds
 * one, the button runs them all, one file or a ZIP.
 */
@Composable
private fun ExportSection(rows: List<ShapeExport>, onChange: (List<ShapeExport>) -> Unit, exporting: Boolean, onExport: () -> Unit) {
    val colors = Penpot.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PenpotLabel(stringResource(R.string.export), Modifier.weight(1f))
            PenpotIconButton(AppIcon.Add, stringResource(R.string.add_export), { onChange(rows + ShapeExport.DEFAULT) }, Modifier.size(32.dp))
        }
        if (rows.isEmpty()) return@Column
        PenpotCard {
            rows.forEachIndexed { index, export ->
                if (index > 0) PenpotCardDivider()
                fun replace(changed: ShapeExport) = onChange(rows.mapIndexed { i, row -> if (i == index) changed else row })
                // The pickers in the field's size: they take the surrounding text style.
                ProvideTextStyle(workSans(TextRole.Footnote)) { Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PenpotMenuPicker(export.format, BoardExportFormat.entries.map { it to it.displayName },
                        { replace(export.copy(format = it)) }, prominent = true)
                    if (export.format.supportsScale) {
                        PenpotMenuPicker(export.scale, export.scaleOptions.map { it to "${InspectBoard.trim(it)}x" },
                            { replace(export.copy(scale = it)) }, prominent = true)
                    }
                    val style = workSans(TextRole.Footnote).copy(color = colors.foreground)
                    BasicTextField(
                        export.suffix, { replace(export.copy(suffix = it)) }, Modifier.weight(1f),
                        singleLine = true, textStyle = style, cursorBrush = SolidColor(colors.accent),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                        decorationBox = { field ->
                            Box {
                                if (export.suffix.isEmpty()) Text(stringResource(R.string.suffix), style = style, color = colors.secondaryText)
                                field()
                            }
                        },
                    )
                    PenpotIconButton(AppIcon.Remove, stringResource(R.string.remove_export),
                        { onChange(rows.filterIndexed { i, _ -> i != index }) }, Modifier.size(40.dp))
                } }
            }
        }
        PenpotButton(onExport, role = ButtonRole.Secondary, enabled = !exporting, fullWidth = true) {
            Text(stringResource(if (exporting) R.string.exporting else R.string.export_1_element))
        }
    }
}

/** The shape's name and kind, a close button, and the board down to it, each a tap away. */
@Composable
private fun Header(board: InspectBoard, selectedID: String, onSelect: (String) -> Unit, onClose: () -> Unit, trailing: @Composable () -> Unit) {
    // The X ends where the content below ends: its 20 dp icon 16 dp from the edge, in its 48 dp box.
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 2.dp, top = 6.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // The name and its kind take what is left: a weight beside a spacer's would leave
            // the X halfway across.
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(board.name(selectedID), Modifier.weight(1f, fill = false), style = workSans(TextRole.Headline),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(typeName(board, selectedID), style = workSans(TextRole.Caption, FontWeight.Medium), color = Penpot.colors.iconGray, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            trailing()
            PenpotIconButton(AppIcon.Close, stringResource(R.string.close), onClose)
        }
        val path = board.path(selectedID)
        if (path.size > 1) {
            val scroll = rememberScrollState()
            LaunchedEffect(selectedID) { scroll.animateScrollTo(scroll.maxValue) }
            Row(Modifier.padding(end = 14.dp).horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                path.forEachIndexed { index, id ->
                    if (index > 0) PenpotIcon(AppIcon.ChevronRight, null, size = 10.dp, tint = Penpot.colors.tertiaryText)
                    val selected = id == selectedID
                    Text(
                        board.name(id),
                        if (selected) Modifier else Modifier.clickable { onSelect(id) },
                        style = workSans(TextRole.Caption, if (selected) FontWeight.SemiBold else FontWeight.Normal),
                        color = if (selected) Penpot.colors.foreground else Penpot.colors.accent, maxLines = 1,
                    )
                }
            }
        }
    }
}

/** Penpot's names for what is selected (`inspect.tabs.code.selected.*`). */
@Composable
private fun typeName(board: InspectBoard, id: String): String {
    val shape = board.shape(id).orEmpty()
    return when (board.type(id)) {
        "frame" -> stringResource(if (shape["mainInstance"] == true) R.string.component else R.string.board)
        "group" -> stringResource(if (shape["maskedGroup"] == true) R.string.mask else R.string.group)
        "rect" -> stringResource(R.string.rectangle)
        "circle" -> stringResource(R.string.circle)
        "text" -> stringResource(R.string.text)
        "image" -> stringResource(R.string.image)
        "svg-raw", "svgRaw" -> "SVG"
        else -> stringResource(R.string.path)
    }
}

/** Penpot's "Select color space": HEX, RGBA, HSLA. */
@Composable
private fun ColorFormatMenu(format: InspectCSS.ColorFormat, onSelect: (InspectCSS.ColorFormat) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = stringResource(R.string.select_color_space)
    Box {
        Row(
            Modifier.clickable(onClickLabel = label) { open = true }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(format.name.uppercase(), style = workSans(TextRole.Caption, FontWeight.SemiBold), color = Penpot.colors.iconGray)
            PenpotIcon(AppIcon.ChevronDown, null, size = 12.dp, tint = Penpot.colors.iconGray)
        }
        DropdownMenu(open, { open = false }, containerColor = Penpot.colors.page) {
            for (option in InspectCSS.ColorFormat.entries) {
                MenuItem(option.name.uppercase(), null, { open = false; onSelect(option) }, checked = option == format)
            }
        }
    }
}

// Styles

/** The Styles tab: [panels], each with Penpot's arrow, title and shorthand copy button, then the [exports]. */
@Composable
private fun Styles(
    panels: List<InspectStyles.Panel>,
    copy: (String) -> Unit,
    collapsed: Set<InspectStyles.PanelKind>,
    onToggle: (InspectStyles.PanelKind) -> Unit,
    exports: (@Composable () -> Unit)?,
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        for (panel in panels) {
            val folded = panel.kind in collapsed
            val title = styleTitle(panel.kind)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CollapseArrow(folded, title) { onToggle(panel.kind) }
                    PenpotLabel(title, Modifier.weight(1f).clickable { onToggle(panel.kind) })
                    val shorthand = panel.shorthand?.takeIf { it.isNotBlank() }
                    if (shorthand != null) {
                        PenpotIconButton(AppIcon.Copy, stringResource(R.string.copy_css_shorthand_to_clipboard), { copy(shorthand) },
                            Modifier.size(32.dp))
                    }
                }
                if (!folded) {
                    for (rows in panel.groups) {
                        PenpotCard {
                            rows.forEachIndexed { index, row ->
                                if (index > 0) PenpotCardDivider()
                                StyleRow(row, copy)
                            }
                        }
                    }
                }
            }
        }
        exports?.invoke()
    }
}

/** `style-box*`'s titles (`panel->title`). */
@Composable
private fun styleTitle(kind: InspectStyles.PanelKind): String = when (kind) {
    InspectStyles.PanelKind.Token -> stringResource(R.string.token_sets_themes)
    InspectStyles.PanelKind.Variant -> stringResource(R.string.variant_properties)
    InspectStyles.PanelKind.Geometry -> stringResource(R.string.size_and_position)
    InspectStyles.PanelKind.Fill -> stringResource(R.string.fill)
    InspectStyles.PanelKind.Stroke -> stringResource(R.string.stroke)
    InspectStyles.PanelKind.Text -> stringResource(R.string.text)
    InspectStyles.PanelKind.Contrast -> stringResource(R.string.contrast)
    InspectStyles.PanelKind.Blur -> stringResource(R.string.blur)
    InspectStyles.PanelKind.Shadow -> stringResource(R.string.shadow)
    InspectStyles.PanelKind.Layout -> stringResource(R.string.layout)
    InspectStyles.PanelKind.Visibility -> stringResource(R.string.visibility)
    // English in Penpot too.
    InspectStyles.PanelKind.FlexElement -> "Flex Element"
    InspectStyles.PanelKind.GridElement -> "Grid Element"
    InspectStyles.PanelKind.LayoutElement -> "Layout Element"
    InspectStyles.PanelKind.Svg -> "SVG"
}

/**
 * `properties-row*` / `color-properties-row*`: a token's name in the accent color with what it
 * resolves to beneath (Penpot's tooltip), a color's swatch; a text block's text in its own box.
 */
@Composable
private fun StyleRow(row: InspectStyles.Row, copy: (String) -> Unit) {
    val hint = stringResource(R.string.copy_to_clipboard)
    val modifier = row.copy?.let { text -> Modifier.clickable(onClickLabel = hint) { copy(text) } } ?: Modifier
    if (row.isText) {
        Text(row.detail, modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            style = workSans(TextRole.Footnote), color = Penpot.colors.foreground)
        return
    }
    Row(
        modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(row.term, style = workSans(TextRole.Footnote), color = Penpot.colors.secondaryText)
        Spacer(Modifier.weight(1f))
        row.swatch?.let { Swatch(it) }
        row.verdict?.let { passes ->
            PenpotIcon(if (passes) AppIcon.Tick else AppIcon.Close, null, size = 14.dp,
                tint = if (passes) Penpot.colors.accent else Penpot.colors.dangerText)
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val token = row.token
            Text(row.detail, style = workSans(TextRole.Footnote, if (token == null) FontWeight.Normal else FontWeight.Medium),
                color = if (token == null) Penpot.colors.foreground else Penpot.colors.accent, textAlign = TextAlign.End)
            if (token != null) {
                val resolved = stringResource(R.string.resolved_value_x, token.resolved)
                Text(token.resolved, Modifier.semantics { contentDescription = resolved },
                    style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText, textAlign = TextAlign.End)
            }
            row.note?.let {
                Text(it, style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText, textAlign = TextAlign.End)
            }
        }
    }
}

// Computed

/**
 * Penpot's panels for the shape's type, in its order ([InspectCSS.panels]), then the
 * component's [annotation] and the [exports]. Penpot shows no panel for images, boolean
 * groups and imported SVG, only their exports; they get their size and position here too.
 */
@Composable
private fun Info(
    board: InspectBoard,
    id: String,
    format: InspectCSS.ColorFormat,
    copy: (String) -> Unit,
    annotation: String?,
    exports: (@Composable () -> Unit)?,
) {
    val shape = board.shape(id).orEmpty()
    val objects = board.objects
    val panels = InspectCSS.panels(board.type(id)).ifEmpty { listOf("geometry") }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // Penpot's empty state, while the board itself is selected.
        if (id == board.boardID) {
            Text(stringResource(R.string.select_a_shape_board_or_group_to_inspect_their_properties),
                style = workSans(TextRole.Footnote), color = Penpot.colors.secondaryText)
        }
        val rows = Rows(format, copy)
        for (panel in panels) {
            when (panel) {
                "visibility" -> rows.CssSection("Visibility", InspectCSS.visibilityProperties, shape, objects)
                "geometry" -> rows.CssSection(stringResource(R.string.size_and_position), InspectCSS.geometryProperties, shape, objects)
                "fill" -> Fills(board, id, rows)
                "stroke" -> Strokes(board, id, rows)
                "shadow" -> Shadows(board, id, rows)
                "blur" -> Blurs(board, id, rows)
                "layout" -> rows.CssSection("Layout", InspectCSS.layoutProperties, shape, objects)
                "layout-element" -> parentLayout(board, id)?.let { layout ->
                    rows.CssSection(if (layout == "grid") "Grid element" else "Flex element", InspectCSS.layoutElementProperties, shape, objects)
                }
                "text" -> Typography(board, id, rows)
            }
        }
        // `annotation*`: the designer's note on the component, its title copying it.
        if (annotation != null) {
            rows.Section(stringResource(R.string.annotation), annotation) {
                SelectionContainer {
                    Text(annotation, Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                        style = workSans(TextRole.Footnote), color = Penpot.colors.foreground)
                }
            }
        }
        exports?.invoke()
    }
}

/** The layout of the shape's parent board, if it has one: the shape is its element. */
private fun parentLayout(board: InspectBoard, id: String): String? {
    val shape = board.shape(id) ?: return null
    val parent = shape["parentId"] as? String ?: return null
    if (parent == id || shape["layoutItemAbsolute"] == true) return null
    return (board.objects[parent]?.get("layout") as? String)?.takeIf { it.isNotEmpty() }
}

/** The rows of the Info tab, in the chosen color space, each copying its CSS. */
private class Rows(val format: InspectCSS.ColorFormat, val copy: (String) -> Unit) {
    /** A panel of CSS rows, left out when the shape has none of its properties. */
    @Composable
    fun CssSection(title: String, properties: List<String>, shape: JSON, objects: Map<String, JSON>) {
        val rows = properties.mapNotNull { property -> InspectCSS.value(property, shape, objects, format)?.let { property to it } }
        if (rows.isEmpty()) return
        Section(title, InspectCSS.declarations(properties, shape, objects, format)) {
            rows.forEachIndexed { index, (property, value) ->
                if (index > 0) PenpotCardDivider()
                ValueRow(InspectCSS.humanized(property), value, InspectCSS.declaration(property, shape, objects, format) ?: value)
            }
        }
    }

    @Composable
    fun Section(title: String, declarations: String, rows: @Composable () -> Unit) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PenpotLabel(title, Modifier.weight(1f))
                if (declarations.isNotEmpty()) {
                    PenpotIconButton(AppIcon.Copy, stringResource(R.string.copy_to_clipboard), { copy(declarations) }, Modifier.size(32.dp))
                }
            }
            PenpotCard { rows() }
        }
    }

    @Composable
    fun ValueRow(label: String, value: String, copyText: String, swatch: InspectBoard.Paint? = null) {
        val hint = stringResource(R.string.copy_to_clipboard)
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = hint) { copy(copyText) }.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(label, style = workSans(TextRole.Footnote), color = Penpot.colors.secondaryText)
            Spacer(Modifier.weight(1f))
            if (swatch != null) Swatch(swatch)
            Text(value, style = workSans(TextRole.Footnote), color = Penpot.colors.foreground, textAlign = TextAlign.End)
        }
    }

    /**
     * Penpot's `color-row`: a swatch and the color in the chosen color space (the hex with
     * the opacity beside it), a gradient's stops. [copy] is what its copy button copies.
     */
    @Composable
    fun PaintRows(paint: InspectBoard.Paint, copy: String? = null) {
        when (val kind = paint.kind) {
            is InspectBoard.Paint.Kind.Color ->
                ValueRow(stringResource(R.string.color), colorText(kind.hex, paint.opacity),
                    copy ?: InspectCSS.color(kind.hex, paint.opacity, format), paint)
            is InspectBoard.Paint.Kind.LinearGradient, is InspectBoard.Paint.Kind.RadialGradient -> {
                val linear = kind is InspectBoard.Paint.Kind.LinearGradient
                val stops = (kind as? InspectBoard.Paint.Kind.LinearGradient)?.stops ?: (kind as InspectBoard.Paint.Kind.RadialGradient).stops
                ValueRow(stringResource(if (linear) R.string.linear_gradient else R.string.radial_gradient), "", copy.orEmpty(), paint)
                for (stop in stops) {
                    PenpotCardDivider()
                    ValueRow("${InspectBoard.trim(stop.offset * 100)}%", colorText(stop.color, stop.opacity),
                        InspectCSS.color(stop.color, stop.opacity, format),
                        InspectBoard.Paint(InspectBoard.Paint.Kind.Color(stop.color), stop.opacity))
                }
            }
            is InspectBoard.Paint.Kind.Image ->
                ValueRow(stringResource(R.string.image), "${kind.name} ${InspectBoard.trim(kind.width)} x ${InspectBoard.trim(kind.height)}",
                    copy ?: kind.name)
        }
    }

    /** HEX: the color and its opacity apart, as Penpot shows them; RGBA, HSLA: the CSS value. */
    fun colorText(hex: String, opacity: Double): String =
        if (format == InspectCSS.ColorFormat.Hex) "${hex.uppercase()}  ${InspectBoard.trim(opacity * 100)}%"
        else InspectCSS.color(hex, opacity, format)
}

@Composable
private fun Fills(board: InspectBoard, id: String, rows: Rows) {
    val fills = board.fills(id)
    if (fills.isEmpty()) return
    val objects = board.objects
    rows.Section(stringResource(R.string.fill), InspectCSS.declarations(listOf("background"), board.shape(id).orEmpty(), objects, rows.format)) {
        fills.forEachIndexed { index, fill ->
            if (index > 0) PenpotCardDivider()
            // `fill-block`: a "Background" row copying the fill as CSS.
            rows.PaintRows(fill.paint, InspectCSS.declarations(
                listOf("background", "background-color", "background-image"), mapOf("fills" to listOf(fill.raw)), objects, rows.format,
            ))
        }
    }
}

@Composable
private fun Strokes(board: InspectBoard, id: String, rows: Rows) {
    val strokes = board.strokes(id)
    if (strokes.isEmpty()) return
    val objects = board.objects
    rows.Section(stringResource(R.string.stroke), InspectCSS.declarations(listOf("border"), board.shape(id).orEmpty(), objects, rows.format)) {
        strokes.forEachIndexed { index, stroke ->
            if (index > 0) PenpotCardDivider()
            rows.PaintRows(stroke.paint, InspectCSS.declaration("border-color", stroke.raw, objects, rows.format))
            // `stroke-block`: style and width, or each side's width where they differ.
            for (property in InspectCSS.strokeProperties(stroke.raw)) {
                val value = InspectCSS.value(property, stroke.raw, objects) ?: continue
                PenpotCardDivider()
                rows.ValueRow(InspectCSS.humanized(property), value, InspectCSS.declaration(property, stroke.raw, objects) ?: value)
            }
        }
    }
}

@Composable
private fun Shadows(board: InspectBoard, id: String, rows: Rows) {
    val shadows = board.shadows(id)
    if (shadows.isEmpty()) return
    val css = InspectCSS.declarations(listOf("box-shadow"), board.shape(id).orEmpty(), board.objects, rows.format)
    rows.Section(stringResource(R.string.shadow), css) {
        shadows.forEachIndexed { index, shadow ->
            if (index > 0) PenpotCardDivider()
            val values = listOf(shadow.offsetX, shadow.offsetY, shadow.blur, shadow.spread).joinToString(" ") { "${InspectBoard.trim(it)}px" }
            rows.ValueRow(stringResource(if (shadow.inner) R.string.inner_shadow else R.string.drop_shadow), values, css)
            PenpotCardDivider()
            rows.PaintRows(shadow.paint)
        }
    }
}

@Composable
private fun Blurs(board: InspectBoard, id: String, rows: Rows) {
    val (layer, background) = board.blurs(id)
    if (layer == null && background == null) return
    rows.Section(stringResource(R.string.blur), InspectCSS.declarations(listOf("filter", "backdrop-filter"), board.shape(id).orEmpty(), board.objects)) {
        if (layer != null) {
            val value = "${InspectBoard.trim(layer)}px"
            rows.ValueRow(stringResource(R.string.layer_blur), value, "filter: blur($value);")
        }
        if (background != null) {
            if (layer != null) PenpotCardDivider()
            val value = "${InspectBoard.trim(background)}px"
            rows.ValueRow(stringResource(R.string.background_blur), value, "backdrop-filter: blur($value);")
        }
    }
}

/** `text-block`: one card per stretch of the text in one style, then its text. */
@Composable
private fun Typography(board: InspectBoard, id: String, rows: Rows) {
    val runs = board.textRuns(id)
    if (runs.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PenpotLabel(stringResource(R.string.typography))
        for (run in runs) {
            PenpotCard {
                val size = "${InspectBoard.trim(run.fontSize)}px"
                val spacing = "${InspectBoard.trim(run.letterSpacing)}px"
                rows.ValueRow("Font Family", run.fontName, "font-family: \"${run.fontFamily}\";")
                PenpotCardDivider()
                rows.ValueRow("Font Style", run.fontStyle, "font-style: ${run.fontStyle};")
                PenpotCardDivider()
                rows.ValueRow("Font Size", size, "font-size: $size;")
                PenpotCardDivider()
                rows.ValueRow("Font Weight", run.fontWeight, "font-weight: ${run.fontWeight};")
                PenpotCardDivider()
                rows.ValueRow("Line Height", InspectBoard.trim(run.lineHeight), "line-height: ${InspectBoard.trim(run.lineHeight)};")
                PenpotCardDivider()
                rows.ValueRow("Letter Spacing", spacing, "letter-spacing: $spacing;")
                if (run.textDecoration != "none") {
                    PenpotCardDivider()
                    val name = stringResource(when (run.textDecoration) {
                        "underline" -> R.string.underline
                        "line-through" -> R.string.strikethrough
                        else -> R.string.none
                    })
                    rows.ValueRow("Text Decoration", name, "text-decoration: ${run.textDecoration};")
                }
                if (run.textTransform != "none") {
                    PenpotCardDivider()
                    val name = stringResource(when (run.textTransform) {
                        "uppercase" -> R.string.upper_case
                        "lowercase" -> R.string.lower_case
                        "capitalize" -> R.string.capitalize
                        else -> R.string.none
                    })
                    rows.ValueRow("Text Transform", name, "text-transform: ${run.textTransform};")
                }
                if (run.listStyleType == "disc") {
                    PenpotCardDivider()
                    rows.ValueRow("List Style", stringResource(R.string.disc), "list-style-type: disc;")
                }
                for (paint in run.fills) {
                    PenpotCardDivider()
                    rows.PaintRows(paint)
                }
                PenpotCardDivider()
                Text(run.text, Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.copy_to_clipboard)) { rows.copy(run.text) }
                    .padding(horizontal = 14.dp, vertical = 10.dp), style = workSans(TextRole.Footnote))
            }
        }
    }
}

// Code

/** The Code tab's code for one shape and markup kind, made off the main thread. */
private class GeneratedCode(val css: String, val markup: String) {
    val cssPreview = InspectMarkup.preview(css)
    val markupPreview = InspectMarkup.preview(markup)
}

private fun markup(board: InspectBoard, id: String, kind: InspectMarkup.Kind): String =
    if (kind == InspectMarkup.Kind.Svg) InspectMarkup.svg(id, board) else InspectMarkup.html(id, board, board.page.server)

/**
 * Penpot's "Copy all code": a page with the fonts, Penpot's base styles and the shape's CSS in
 * its head, the markup in its body, images and fonts inside as data URIs (their URLs need a
 * session or a CORS header a page elsewhere doesn't get). A page too big for the clipboard
 * keeps the URLs.
 */
private suspend fun allCode(
    board: InspectBoard, id: String, kind: InspectMarkup.Kind, client: io.github.girafic.viewerforpenpot.net.PenpotClient?,
): String {
    val server = board.page.server
    val (faces, stylesheets) = withContext(Dispatchers.Default) { board.page.fonts(listOf(id)) }
    var fonts = faces
    for (url in stylesheets) {
        val css = runCatching { client?.resource(url) }.getOrNull()?.second?.toString(Charsets.UTF_8) ?: continue
        fonts += (if (fonts.isEmpty()) "" else "\n") + css
    }
    val page = withContext(Dispatchers.Default) {
        InspectMarkup.page(fonts + "\n" + InspectCSS.stylesheet(listOf(id), board.objects, server = server), markup(board, id, kind))
    }
    client ?: return page
    val embedded = InspectMarkup.embeddingResources(page) { url -> client.resource(url) }
    return if (embedded.length <= 700_000) embedded else page
}

@Composable
private fun Code(
    board: InspectBoard, id: String, copy: (String) -> Unit,
    markupKind: InspectMarkup.Kind, onMarkupKind: (InspectMarkup.Kind) -> Unit,
    collapsed: Set<CodeSection>, onToggle: (CodeSection) -> Unit,
    copyingAll: Boolean, onCopyAll: () -> Unit,
) {
    val generated by produceState<GeneratedCode?>(null, board, id, markupKind) {
        value = withContext(Dispatchers.Default) {
            GeneratedCode(
                InspectCSS.stylesheet(listOf(id), board.objects, prelude = false, server = board.page.server),
                markup(board, id, markupKind),
            )
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // Penpot doesn't translate it either.
        PenpotButton("Copy all code", onCopyAll, role = ButtonRole.Secondary, enabled = !copyingAll, fullWidth = true)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CollapseArrow(CodeSection.Css in collapsed, "CSS") { onToggle(CodeSection.Css) }
                PenpotLabel("CSS", Modifier.weight(1f).clickable { onToggle(CodeSection.Css) })
                PenpotIconButton(AppIcon.Copy, stringResource(R.string.copy_to_clipboard), { generated?.let { copy(it.css) } })
            }
            if (CodeSection.Css !in collapsed) CodeBlock(generated?.cssPreview)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CollapseArrow(CodeSection.Markup in collapsed, if (markupKind == InspectMarkup.Kind.Svg) "SVG" else "HTML") {
                    onToggle(CodeSection.Markup)
                }
                PenpotSegmentedPicker(
                    markupKind, onMarkupKind,
                    listOf(InspectMarkup.Kind.Html to "HTML", InspectMarkup.Kind.Svg to "SVG"),
                    Modifier.width(150.dp),
                )
                Spacer(Modifier.weight(1f))
                PenpotIconButton(AppIcon.Copy, stringResource(R.string.copy_to_clipboard), { generated?.let { copy(it.markup) } })
            }
            if (CodeSection.Markup !in collapsed) CodeBlock(generated?.markupPreview)
        }
    }
}

/** Penpot's arrow before a code section: right when folded, down when open. */
@Composable
private fun CollapseArrow(collapsed: Boolean, title: String, onToggle: () -> Unit) {
    val state = stringResource(if (collapsed) R.string.collapsed else R.string.expanded)
    Box(
        Modifier.size(32.dp).clickable(onClick = onToggle).semantics {
            contentDescription = title
            stateDescription = state
        },
        contentAlignment = Alignment.Center,
    ) {
        PenpotIcon(if (collapsed) AppIcon.ChevronRight else AppIcon.ChevronDown, null, size = 12.dp, tint = Penpot.colors.iconGray)
    }
}

/** Code in its box; lines keep their indentation, so the box scrolls sideways instead of wrapping. */
@Composable
private fun CodeBlock(code: String?) {
    val shape = RoundedCornerShape(8.dp)
    if (code == null) {
        Box(Modifier.fillMaxWidth().background(Penpot.colors.surface, shape).padding(14.dp), contentAlignment = Alignment.Center) {
            PencilLoader(Modifier.size(width = 72.dp, height = 20.dp))
        }
        return
    }
    SelectionContainer {
        Text(
            code,
            Modifier.fillMaxWidth().background(Penpot.colors.surface, shape).horizontalScroll(rememberScrollState()).padding(14.dp),
            fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = Penpot.colors.foreground, softWrap = false,
        )
    }
}

/** A fill's color as a small rounded square; a gradient as itself. */
@Composable
private fun Swatch(paint: InspectBoard.Paint) {
    val shape = RoundedCornerShape(3.dp)
    val modifier = Modifier.size(16.dp)
    val brush: Brush = when (val kind = paint.kind) {
        is InspectBoard.Paint.Kind.Color -> Brush.linearGradient(List(2) { color(kind.hex, paint.opacity) })
        is InspectBoard.Paint.Kind.LinearGradient -> gradient(kind.stops)
        is InspectBoard.Paint.Kind.RadialGradient -> gradient(kind.stops)
        is InspectBoard.Paint.Kind.Image -> Brush.linearGradient(List(2) { Penpot.colors.iconGray })
    }
    Box(modifier.background(brush, shape).border(0.5.dp, Penpot.colors.foreground.copy(alpha = 0.2f), shape))
}

private fun color(hex: String, opacity: Double): Color = (parseHexColor(hex) ?: Color.Transparent).copy(alpha = opacity.toFloat().coerceIn(0f, 1f))

private fun gradient(stops: List<InspectBoard.Paint.Stop>): Brush = when {
    stops.isEmpty() -> Brush.linearGradient(List(2) { Color.Transparent })
    stops.size == 1 -> Brush.linearGradient(List(2) { color(stops[0].color, stops[0].opacity) })
    else -> Brush.horizontalGradient(*stops.map { it.offset.toFloat().coerceIn(0f, 1f) to color(it.color, it.opacity) }.toTypedArray())
}
