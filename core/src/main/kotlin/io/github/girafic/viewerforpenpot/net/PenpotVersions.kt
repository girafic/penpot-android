package io.github.girafic.viewerforpenpot.net

import io.github.girafic.viewerforpenpot.model.FileSnapshot
import io.github.girafic.viewerforpenpot.model.PenpotShareLink
import io.github.girafic.viewerforpenpot.model.ViewOnlyBundle
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// File version history (Penpot ≥ 2.4). Mutation answers changed shape between server versions:
// they are treated as opaque, and callers fetch the list again after every change, as the web
// app does. Missing edit rights come as a 404 `object-not-found` (never 403); a 404 without a
// `code` means the server predates the command ([PenpotError.isUnknownCommand]).

/** Every snapshot of a file, newest first (`get-file-snapshots`; the server's SQL UNION guarantees no order). */
suspend fun PenpotClient.fileSnapshots(fileID: String): List<FileSnapshot> =
    query("get-file-snapshots", mapOf("file-id" to fileID), ListSerializer(FileSnapshot.serializer()))
        .sortedByDescending { it.sortKey }

/**
 * Saves the file's current state as a named version (`create-file-snapshot`). 2.7 stamps a
 * new user snapshot with a future `deleted-at`; only a following `update-file-snapshot` makes
 * it permanent, so one goes out with the same label whenever the answer carried an id
 * (harmless on newer servers, which answer with the whole snapshot). Its id, when the answer had one.
 */
suspend fun PenpotClient.createFileSnapshot(fileID: String, label: String): String? {
    val answer = mutationJson("create-file-snapshot", mapOf("file-id" to fileID, "label" to label))
    val id = ((answer as? JsonObject)?.get("id") as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
    runCatching { updateFileSnapshot(id, label) }
    return id
}

/**
 * Renames a version (`update-file-snapshot`; the server finds the file from the id). It also
 * pins an autosave: the server makes it the user's and clears its expiry.
 */
suspend fun PenpotClient.updateFileSnapshot(id: String, label: String) =
    mutate("update-file-snapshot", mapOf("id" to id, "label" to label))

/**
 * Replaces the file's content with the snapshot (`restore-file-snapshot`). The server first
 * keeps a system backup of the current state, then bumps `revn` and drops the thumbnails.
 * Concurrent edits answer 500 `file-modified` / `file-locked`: worth a retry, not fatal.
 */
suspend fun PenpotClient.restoreFileSnapshot(fileID: String, id: String) =
    mutate("restore-file-snapshot", mapOf("file-id" to fileID, "id" to id))

/** Deletes a version (`delete-file-snapshot`); autosaves answer 400 `system-snapshots-cant-be-deleted`. */
suspend fun PenpotClient.deleteFileSnapshot(id: String) = mutate("delete-file-snapshot", mapOf("id" to id))

// Share links. Penpot has no query listing them: the web app reads them from the view-only
// bundle, and so does this.

/** The view-only bundle of a file, for its share links and its pages in order. */
suspend fun PenpotClient.viewOnlyBundle(fileID: String): ViewOnlyBundle =
    query("get-view-only-bundle", mapOf("file-id" to fileID), ViewOnlyBundle.serializer())

/**
 * A public share link (`create-share-link`). [whoComment] and [whoInspect] are `all` or `team`
 * (the web dialog's values); the backend wants all four params, every page id for a link to
 * the whole file.
 */
suspend fun PenpotClient.createShareLink(fileID: String, whoComment: String, whoInspect: String, pageIDs: List<String>): PenpotShareLink =
    mutation(
        "create-share-link",
        mapOf("file-id" to fileID, "who-comment" to whoComment, "who-inspect" to whoInspect, "pages" to pageIDs),
        PenpotShareLink.serializer(),
    )

/** Revokes a share link (`delete-share-link`): it stops working for everyone. */
suspend fun PenpotClient.deleteShareLink(id: String) = mutate("delete-share-link", mapOf("id" to id))

/**
 * The public viewer address of a share link, the one the web app's share dialog copies; without
 * a page, the viewer opens the file's first.
 */
fun PenpotClient.shareURL(fileID: String, pageID: String?, shareID: String): String {
    val page = pageID?.let { "&page-id=$it" }.orEmpty()
    return "${baseURL.toString().trimEnd('/')}/#/view?file-id=$fileID$page&section=interactions&index=0&share-id=$shareID"
}
