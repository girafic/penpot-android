package io.github.girafic.viewerforpenpot.ui.dashboard

import io.github.girafic.viewerforpenpot.ui.viewer.ReadableWidth
import io.github.girafic.viewerforpenpot.ui.viewer.readableListPadding
import androidx.compose.foundation.layout.BoxWithConstraints
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.FontFileMetadata
import io.github.girafic.viewerforpenpot.model.FontVariant
import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.net.deleteFont
import io.github.girafic.viewerforpenpot.net.deleteFontVariant
import io.github.girafic.viewerforpenpot.net.downloadFontFamilyArchive
import io.github.girafic.viewerforpenpot.net.fontVariants
import io.github.girafic.viewerforpenpot.net.updateFont
import io.github.girafic.viewerforpenpot.net.uploadFontVariant
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.ConfirmDialog
import io.github.girafic.viewerforpenpot.ui.components.ContextMenuBox
import io.github.girafic.viewerforpenpot.ui.components.EmptyStateView
import io.github.girafic.viewerforpenpot.ui.components.ErrorDialog
import io.github.girafic.viewerforpenpot.ui.components.ErrorStateView
import io.github.girafic.viewerforpenpot.ui.components.LoadingView
import io.github.girafic.viewerforpenpot.ui.components.MenuItem
import io.github.girafic.viewerforpenpot.ui.components.PenpotCard
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardDivider
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardRow
import io.github.girafic.viewerforpenpot.ui.components.PenpotIcon
import io.github.girafic.viewerforpenpot.ui.components.PenpotIconButton
import io.github.girafic.viewerforpenpot.ui.components.PenpotLabel
import io.github.girafic.viewerforpenpot.ui.components.PenpotScaffold
import io.github.girafic.viewerforpenpot.ui.components.TextInputDialog
import io.github.girafic.viewerforpenpot.ui.errorMessage
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** A font picked for upload and how its upload goes. */
private class FontUpload(val filename: String, val metadata: FontFileMetadata?, val data: ByteArray?, failed: String? = null) {
    var progress by mutableStateOf(0.0)
    var status by mutableStateOf(if (failed != null) Status.Failed else Status.Waiting)
    var message by mutableStateOf(failed)

    enum class Status { Waiting, Uploading, Done, Skipped, Failed }
}

/**
 * A team's uploaded fonts (`get-font-variants`) by family (the iOS app's `FontsView`):
 * uploading TTF, OTF, WOFF and WOFF2 files (read on the device: the server never opens a
 * font), renaming or downloading a family, deleting a variant or a family (touch and hold).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FontsScreen(teamID: String, isDefault: Boolean, onBack: (() -> Unit)?) {
    val appState = ViewerApp.instance.appState
    val client = appState.client
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var variants by remember { mutableStateOf<List<FontVariant>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<Throwable?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var actionError by remember { mutableStateOf<String?>(null) }
    val uploads = remember { mutableStateListOf<FontUpload>() }
    var deletingVariant by remember { mutableStateOf<FontVariant?>(null) }
    var deletingFamily by remember { mutableStateOf<Pair<String, String>?>(null) }
    var renaming by remember { mutableStateOf<Pair<String, String>?>(null) }
    var archive by remember { mutableStateOf<ByteArray?>(null) }

    LaunchedEffect(attempt) {
        client ?: return@LaunchedEffect
        loading = true
        loadError = null
        try {
            variants = client.fontVariants(teamID)
        } catch (failure: PenpotError.Unauthorized) {
            appState.logout()
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            loadError = failure
        }
        loading = false
    }
    fun act(action: suspend () -> Unit) {
        scope.launch {
            try {
                action()
                attempt += 1
            } catch (failure: PenpotError.Unauthorized) {
                appState.logout()
            } catch (failure: Exception) {
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                actionError = context.errorMessage(failure)
            }
        }
    }

    val saveArchive = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val bytes = archive
        archive = null
        if (uri != null && bytes != null) scope.launch(Dispatchers.IO) {
            runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } }
        }
    }
    val pickFonts = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val picked = withContext(Dispatchers.IO) { uris.map { readFont(context, it) } }
            uploads.clear()
            uploads.addAll(picked)
            runUploads(teamID, variants, uploads, context) { attempt += 1 }
            // What went up shows in the list now; failures and skips stay.
            uploads.removeAll { it.status == FontUpload.Status.Done }
        }
    }

    // By family, A to Z; a family's variants by weight, then style.
    val families = variants.groupBy { it.fontFamily }.toSortedMap(String.CASE_INSENSITIVE_ORDER)
        .mapValues { (_, list) -> list.sortedWith(compareBy({ it.fontWeight ?: 400 }, { it.fontStyle.orEmpty() })) }

    PenpotScaffold(
        stringResource(R.string.fonts), subtitle = appState.accountSubtitle, onBack = onBack,
        actions = {
            PenpotIconButton(AppIcon.Add, stringResource(R.string.upload_fonts), {
                pickFonts.launch(arrayOf("font/*", "application/font-woff", "application/x-font-ttf", "application/x-font-otf", "application/octet-stream"))
            })
        },
    ) { padding ->
        when {
            loading && variants.isEmpty() && uploads.isEmpty() -> LoadingView(Modifier.padding(padding), stringResource(R.string.loading_fonts))
            loadError != null && variants.isEmpty() -> ErrorStateView(context.errorMessage(loadError!!), Modifier.padding(padding)) { attempt += 1 }
            variants.isEmpty() && uploads.isEmpty() -> EmptyStateView(
                stringResource(R.string.no_fonts), AppIcon.Text, Modifier.padding(padding),
                description = stringResource(if (isDefault) R.string.fonts_you_upload_will_appear_here else R.string.fonts_uploaded_to_this_team_will_appear_here),
            )
            else -> PullToRefreshBox(loading, { attempt += 1 }, Modifier.padding(padding)) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = readableListPadding(maxWidth, ReadableWidth.Table), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        if (uploads.isNotEmpty()) item { UploadsSection(uploads) }
                        items(families.entries.toList(), key = { it.key }) { (family, list) ->
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                PenpotLabel(family)
                                PenpotCard {
                                    list.forEachIndexed { index, variant ->
                                        if (index > 0) PenpotCardDivider()
                                        val fontID = variant.fontId
                                        ContextMenuBox(onClick = {}, menu = { dismiss ->
                                            if (fontID != null) {
                                                MenuItem(stringResource(R.string.rename_font_family), AppIcon.Edit, { dismiss(); renaming = fontID to family })
                                                MenuItem(stringResource(R.string.download_font_family), AppIcon.Download, {
                                                    dismiss()
                                                    scope.launch {
                                                        try {
                                                            val (bytes, name) = client?.downloadFontFamilyArchive(fontID) ?: return@launch
                                                            archive = bytes
                                                            saveArchive.launch(name)
                                                        } catch (failure: PenpotError.Unauthorized) {
                                                            appState.logout()
                                                        } catch (failure: Exception) {
                                                            if (failure is kotlinx.coroutines.CancellationException) throw failure
                                                            actionError = context.errorMessage(failure)
                                                        }
                                                    }
                                                })
                                            }
                                            MenuItem(stringResource(R.string.delete_variant), AppIcon.Delete, { dismiss(); deletingVariant = variant }, destructive = true)
                                            if (fontID != null) {
                                                MenuItem(stringResource(R.string.delete_font_family), AppIcon.Delete, { dismiss(); deletingFamily = fontID to family },
                                                    destructive = true)
                                            }
                                        }) {
                                            PenpotCardRow { Text(variantLabel(variant)) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    deletingVariant?.let { variant ->
        ConfirmDialog(stringResource(R.string.delete_variant), stringResource(R.string.x_will_be_removed, variantLabel(variant)),
            stringResource(R.string.delete), onConfirm = {
                deletingVariant = null
                act { client?.deleteFontVariant(teamID, variant.id) }
            }, onDismiss = { deletingVariant = null })
    }
    deletingFamily?.let { (fontID, family) ->
        ConfirmDialog(stringResource(R.string.delete_font_family), stringResource(R.string.x_and_all_its_variants_will_be_removed, family),
            stringResource(R.string.delete), onConfirm = {
                deletingFamily = null
                act { client?.deleteFont(teamID, fontID) }
            }, onDismiss = { deletingFamily = null })
    }
    renaming?.let { (fontID, family) ->
        TextInputDialog(stringResource(R.string.rename_font_family), stringResource(R.string.save), onConfirm = { text ->
            renaming = null
            val name = FontFileMetadata.sanitizedFamily(text)
            if (name.isNotEmpty() && name != family) act { client?.updateFont(teamID, fontID, name) }
        }, onDismiss = { renaming = null }, initial = family, placeholder = stringResource(R.string.name))
    }
    ErrorDialog(actionError) { actionError = null }
}

/** The variant's own name, else its weight and style. */
private fun variantLabel(variant: FontVariant): String = variant.variantName?.takeIf { it.isNotEmpty() }
    ?: FontFileMetadata.weightName(variant.fontWeight).let { if (variant.fontStyle == "italic") "$it Italic" else it }

@Composable
private fun UploadsSection(uploads: MutableList<FontUpload>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PenpotLabel(stringResource(R.string.uploading))
        PenpotCard {
            for (upload in uploads) {
                PenpotCardRow {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(upload.filename, style = workSans(TextRole.Subheadline), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        upload.metadata?.let { Text(it.summary, style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText) }
                        when (upload.status) {
                            FontUpload.Status.Waiting -> Unit
                            FontUpload.Status.Uploading -> LinearProgressIndicator(
                                { upload.progress.toFloat() }, Modifier.fillMaxWidth(), color = Penpot.colors.accent,
                            )
                            FontUpload.Status.Done -> PenpotIcon(AppIcon.Tick, null, size = 14.dp, tint = Penpot.colors.secondaryText)
                            FontUpload.Status.Skipped -> Text(stringResource(R.string.already_installed_skipped), style = workSans(TextRole.Caption),
                                color = Penpot.colors.secondaryText)
                            FontUpload.Status.Failed -> Text(upload.message.orEmpty(), style = workSans(TextRole.Caption), color = Penpot.colors.dangerText)
                        }
                    }
                }
                PenpotCardDivider()
            }
            PenpotCardRow(onClick = { uploads.clear() }, showsChevron = false) {
                Text(stringResource(R.string.clear), style = workSans(TextRole.Caption), color = Penpot.colors.accent)
            }
        }
    }
}

/** The picked file read and its font read, or why not. */
private fun readFont(context: Context, uri: Uri): FontUpload {
    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    } ?: uri.lastPathSegment.orEmpty()
    val data = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
    val metadata = data?.let { FontFileMetadata.parse(it, name) }
    return if (data == null || metadata == null) FontUpload(name, null, null, context.getString(R.string.not_a_supported_font_file))
    else FontUpload(name, metadata, data)
}

/**
 * The uploads one after another (the web runs two; one stays clear of the five sessions a
 * profile may have). A family's `fontId` is the client's: an installed family's is reused,
 * and ids made in this batch are remembered, so "Inter Regular" and "Inter Bold" picked
 * together become one family. A variant installed already is skipped (the server would add
 * it again).
 */
private suspend fun runUploads(teamID: String, installed: List<FontVariant>, uploads: List<FontUpload>, context: Context, onDone: () -> Unit) {
    val appState = ViewerApp.instance.appState
    val client = appState.client ?: return
    val families = HashMap<String, String>()
    for (variant in installed) variant.fontId?.let { families[variant.fontFamily.lowercase()] = it }
    for (upload in uploads) {
        val metadata = upload.metadata ?: continue
        val data = upload.data ?: continue
        if (installed.any {
                it.fontFamily.equals(metadata.family, ignoreCase = true) && it.fontWeight == metadata.weight && (it.fontStyle ?: "normal") == metadata.style
            }
        ) {
            upload.status = FontUpload.Status.Skipped
            continue
        }
        val key = metadata.family.lowercase()
        val fontID = families.getOrPut(key) { UUID.randomUUID().toString() }
        upload.status = FontUpload.Status.Uploading
        try {
            client.uploadFontVariant(teamID, fontID, metadata, data) { upload.progress = it }
            upload.status = FontUpload.Status.Done
        } catch (failure: PenpotError.Unauthorized) {
            appState.logout()
            return
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            upload.message = uploadError(context, failure, upload.filename)
            upload.status = FontUpload.Status.Failed
        }
    }
    onDone()
}

private fun uploadError(context: Context, failure: Exception, filename: String): String {
    if (failure is PenpotError.FontTooLarge) return context.getString(R.string.x_is_larger_than_30_mb, filename)
    if (failure is PenpotError) {
        if (failure.isUnknownCommand) return context.getString(R.string.uploading_fonts_requires_penpot_2_17_or_newer)
        when (failure.serverErrorCode) {
            "font-max-file-size-reached" -> return context.getString(R.string.x_is_larger_than_30_mb, filename)
            "media-type-not-allowed" -> return context.getString(R.string.x_is_not_a_supported_font_format, filename)
            "invalid-font-upload", "unexpected-data", "invalid-woff-file", "invalid-woff2-file" ->
                return context.getString(R.string.x_couldn_t_be_processed_by_the_server, filename)
            "missing-chunks" -> return context.getString(R.string.the_upload_was_interrupted_please_try_again)
            "max-quote-reached" -> return context.getString(R.string.the_team_s_font_limit_has_been_reached)
            "object-not-found" -> return context.getString(R.string.you_don_t_have_permission_to_upload_fonts_to_this_team)
        }
    }
    return context.errorMessage(failure)
}
