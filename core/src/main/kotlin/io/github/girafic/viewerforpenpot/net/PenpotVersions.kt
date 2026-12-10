package io.github.girafic.viewerforpenpot.net

import io.github.girafic.viewerforpenpot.model.FileSnapshot
import io.github.girafic.viewerforpenpot.model.FileVersion
import io.github.girafic.viewerforpenpot.model.PenpotShareLink
import io.github.girafic.viewerforpenpot.model.SharedFile
import io.github.girafic.viewerforpenpot.model.ViewOnlyBundle
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import java.io.File
import java.util.UUID

// File version history (Penpot ≥ 2.4). Mutation answers changed shape between server versions:
// they are treated as opaque, and callers fetch the list again after every change, as the web
// app does. Missing edit rights come as a 404 `object-not-found` (never 403); a 404 without a
// `code` means the server predates the command ([PenpotError.isUnknownCommand]).

/** Every snapshot of a file, newest first (`get-file-snapshots`; the server's SQL UNION guarantees no order). */
suspend fun PenpotClient.fileSnapshots(fileID: String): List<FileSnapshot> =
    query("get-file-snapshots", mapOf("file-id" to fileID), ListSerializer(FileSnapshot.serializer()))
        .sortedByDescending { it.sortKey }

/**
 * A version's content for a read-only preview (`get-file-snapshot`, Penpot ≥ 2.16): the file as
 * it was, its pointers materialized by the server, as Penpot's own "Preview version" loads it.
 * Older servers don't know the command ([PenpotError.isUnknownCommand]). A version of a big file
 * is as big as the file.
 */
suspend fun PenpotClient.fileVersion(fileID: String, snapshotID: String, folder: File): FileVersion {
    // Downloaded to a file and mapped from there ([FileVersion]): held in memory, a design
    // system's version alone outgrew the heap. One at a time: what an earlier preview left
    // (the app ended before it closed) goes first.
    withContext(Dispatchers.IO) {
        folder.deleteRecursively()
        folder.mkdirs()
    }
    val file = File(folder, "$snapshotID-${UUID.randomUUID()}.json")
    try {
        download("get-file-snapshot", mapOf("file-id" to fileID, "id" to snapshotID), file)
        return withContext(Dispatchers.Default) { FileVersion.open(snapshotID, file) }
    } catch (error: Throwable) {
        file.delete()
        throw error
    }
}

/**
 * Saves the file's current state as a named version (`create-file-snapshot`). 2.7 stamps a
 * new user snapshot with a future `deleted-at`; only a following `update-file-snapshot` makes
 * it permanent, so one goes out with the same label whenever the answer carried an id
 * (harmless on newer servers, which answer with the whole snapshot). Its id, when the answer had one.
 */
suspend fun PenpotClient.createFileSnapshot(fileID: String, label: String): String? {
    val answer = mutationJson("create-file-snapshot", mapOf("file-id" to fileID, "label" to label))
    val id = ((answer as? JsonObject)?.get("id") as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
    runCatching { updateFileSnapshot(fileID, id, label) }
    return id
}

/**
 * Renames a version (`update-file-snapshot`). It also pins an autosave: the server makes it
 * the user's and clears its expiry.
 */
suspend fun PenpotClient.updateFileSnapshot(fileID: String, id: String, label: String) =
    snapshotMutation("update-file-snapshot", fileID, mapOf("id" to id, "label" to label))

/**
 * Replaces the file's content with the snapshot (`restore-file-snapshot`). The server first
 * keeps a system backup of the current state, then bumps `revn` and drops the thumbnails.
 * Concurrent edits answer 500 `file-modified` / `file-locked`: worth a retry, not fatal.
 */
suspend fun PenpotClient.restoreFileSnapshot(fileID: String, id: String) =
    mutate("restore-file-snapshot", mapOf("file-id" to fileID, "id" to id))

/** Deletes a version (`delete-file-snapshot`); autosaves answer 400 `system-snapshots-cant-be-deleted`. */
suspend fun PenpotClient.deleteFileSnapshot(fileID: String, id: String) =
    snapshotMutation("delete-file-snapshot", fileID, mapOf("id" to id))

/**
 * Penpot 2.20 wants the snapshot's file with `update-file-snapshot` and `delete-file-snapshot`
 * (`file-id`, required). Older servers' schemas for both are open (2.19 closes only a few,
 * such as `create-file`'s), so they ignore it. Should a server refuse the field all the same,
 * the call goes once more without it.
 */
private suspend fun PenpotClient.snapshotMutation(command: String, fileID: String, params: Map<String, Any?>) {
    try {
        mutate(command, params + ("file-id" to fileID))
    } catch (failure: PenpotError.Server) {
        if (failure.status != 400 || !rejectsFileIDField(failure.body)) throw failure
        mutate(command, params)
    }
}

/** A server refusing `file-id`: a `params-validation` whose explanation names it. */
fun rejectsFileIDField(body: String?): Boolean =
    body != null && "params-validation" in body && "file-id" in body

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

// Opening a share link.

/**
 * A client for what a share link opens ([SharedFile]): its view-only bundle, and the pages that
 * came as pointers. Fetched without any account's session ([http] without cookies), so the
 * server answers for the link alone (its pages, libraries trimmed to them) even where a
 * signed-in account could see more, and the renders never carry that account's cookie.
 */
suspend fun PenpotClient.Companion.sharedFile(
    server: String,
    http: OkHttpClient,
    clientHeader: String,
    fileID: String,
    shareID: String,
): PenpotClient {
    val cookieless = http.newBuilder().cookieJar(CookieJar.NO_COOKIES).build()
    val loader = of(server, cookieless, clientHeader)
    val bundle = loader.rawQuery("get-view-only-bundle", mapOf("file-id" to fileID, "share-id" to shareID))
    val file = withContext(Dispatchers.Default) { SharedFile(bundle, shareID) }
    for ((pageID, fragmentID) in file.pointerPages) {
        // Penpot answers `get-file-fragment` without a session for the pages the link shares.
        // Current servers send the page as `data`, 2.0-era ones as `content`.
        val fragment = runCatching {
            loader.queryJson("get-file-fragment", mapOf("file-id" to fileID, "fragment-id" to fragmentID, "share-id" to shareID))
        }.getOrNull() as? JsonObject ?: continue
        ((fragment["data"] ?: fragment["content"]) as? JsonObject)?.let { file.resolve(pageID, it) }
    }
    return PenpotClient(loader.baseURL, cookieless, clientHeader, file)
}

/**
 * Whether the account whose session is [token] may open the file itself, not only what a share
 * link of it shows: `has-file-libraries`, the lightest call that checks read access. The token
 * goes in its own `Cookie` header, so it may be any account's, not only the active one's.
 */
suspend fun PenpotClient.Companion.canRead(server: String, http: OkHttpClient, clientHeader: String, fileID: String, token: String): Boolean {
    val client = runCatching { of(server, http.newBuilder().cookieJar(CookieJar.NO_COOKIES).build(), clientHeader) }.getOrNull() ?: return false
    val request = client.postRequest("has-file-libraries", mapOf("file-id" to fileID)).newBuilder()
        .header("Cookie", "${PenpotClient.COOKIE_NAME}=$token").build()
    val status = runCatching { client.send(request).status }.getOrNull() ?: return false
    return status in 200..299
}
