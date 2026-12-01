package io.github.girafic.viewerforpenpot.net

import io.github.girafic.viewerforpenpot.model.FontFileMetadata
import io.github.girafic.viewerforpenpot.model.FontVariant
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import kotlin.math.max
import kotlin.math.min

// Uploading fonts needs the chunked uploads of Penpot ≥ 2.17 (the old inline `data` can't go
// in JSON and is gone in 2.18). The backend never reads a font: family, weight and style come
// from the client ([FontFileMetadata]), and a family's `font-id` is the client's to choose,
// with no uniqueness on the server.

object PenpotFonts {
    /** The web app's chunk size. */
    const val CHUNK_SIZE = 10 * 1024 * 1024

    /** The server's default `font-max-file-size`. */
    const val MAX_FILE_SIZE = 30 * 1024 * 1024

    /** How many chunks a payload takes (10 MiB each, at least one). */
    fun chunkCount(size: Int): Int = max(1, (size + CHUNK_SIZE - 1) / CHUNK_SIZE)

    /**
     * A chunk sent again whose first attempt was stored: `duplicate-chunk-index` on 2.18,
     * `chunk-already-exists` on `develop`.
     */
    fun isDuplicateChunk(body: String?): Boolean =
        PenpotError.errorCode(body).let { it == "duplicate-chunk-index" || it == "chunk-already-exists" }
}

/** Opens a chunked upload (`create-upload-session`): at most 20 chunks, 5 sessions a profile (400 `max-quote-reached`). */
suspend fun PenpotClient.createUploadSession(totalChunks: Int): String {
    val answer = mutationJson("create-upload-session", mapOf("total-chunks" to totalChunks)) as? JsonObject
    return (answer?.get("sessionId") as? JsonPrimitive)?.content ?: throw PenpotError.InvalidResponse
}

/**
 * One chunk (`upload-chunk`, multipart `session-id`, `index`, `content`), sent again once on a
 * dropped connection. When the first attempt had arrived, 2.18 refuses the second as a
 * duplicate and keeps the session: the chunk is stored, which counts as done.
 */
suspend fun PenpotClient.uploadChunk(sessionID: String, index: Int, data: ByteArray) {
    val body = MultipartBody.Builder().setType(MultipartBody.FORM)
        .addFormDataPart("session-id", sessionID)
        .addFormDataPart("index", index.toString())
        .addFormDataPart("content", "chunk-$index", data.toRequestBody("application/octet-stream".toMediaType()))
        .build()
    val request = Request.Builder().url(commandURL("upload-chunk")).post(body).header("Accept", "application/json").build()
    val response = send(request)
    if (response.status !in 200..299 && PenpotFonts.isDuplicateChunk(response.text)) return
    PenpotClient.checked(response)
}

/**
 * Makes an uploaded session a font variant (`create-font-variant`). [fontID] is the client's:
 * a family's existing `fontId` groups the variants; the uploads key is the file's type.
 */
suspend fun PenpotClient.createFontVariant(teamID: String, fontID: String, metadata: FontFileMetadata, sessionID: String): FontVariant =
    mutation(
        "create-font-variant",
        mapOf(
            "team-id" to teamID, "font-id" to fontID, "font-family" to metadata.family, "font-weight" to metadata.weight,
            "font-style" to metadata.style, "uploads" to mapOf(metadata.mimeType to sessionID),
        ),
        FontVariant.serializer(),
    )

/**
 * The whole upload: the size checked, a session, the chunks one after another, the variant.
 * [onProgress] goes from 0 to 1 (a file under 10 MiB is one chunk).
 */
suspend fun PenpotClient.uploadFontVariant(
    teamID: String,
    fontID: String,
    metadata: FontFileMetadata,
    data: ByteArray,
    onProgress: (Double) -> Unit = {},
): FontVariant {
    if (data.size > PenpotFonts.MAX_FILE_SIZE) throw PenpotError.FontTooLarge
    val chunks = PenpotFonts.chunkCount(data.size)
    val sessionID = createUploadSession(chunks)
    for (index in 0 until chunks) {
        val start = index * PenpotFonts.CHUNK_SIZE
        uploadChunk(sessionID, index, data.copyOfRange(start, min(start + PenpotFonts.CHUNK_SIZE, data.size)))
        onProgress((index + 1).toDouble() / (chunks + 1))
    }
    return createFontVariant(teamID, fontID, metadata, sessionID).also { onProgress(1.0) }
}

/** Renames a family (`update-font`, [fontID] the family's `fontId`). */
suspend fun PenpotClient.updateFont(teamID: String, fontID: String, name: String) =
    mutate("update-font", mapOf("team-id" to teamID, "id" to fontID, "name" to name))

/**
 * A family as a ZIP (`download-font-family`, a POST: no `get-` name), with its file name. The
 * archive is a temporary object (about 30 minutes), so it is fetched at once.
 */
suspend fun PenpotClient.downloadFontFamilyArchive(fontID: String): Pair<ByteArray, String> {
    val answer = mutationJson("download-font-family", mapOf("font-id" to fontID)) as? JsonObject
    val uri = (answer?.get("uri") as? JsonPrimitive)?.content
    val url = uri?.let { PenpotClient.assetURL(it, baseURL) } ?: throw PenpotError.InvalidResponse
    val name = (answer["name"] as? JsonPrimitive)?.content ?: "fonts.zip"
    return PenpotClient.checked(send(Request.Builder().url(PenpotExport.reachable(url, baseURL)).get().build())) to name
}
