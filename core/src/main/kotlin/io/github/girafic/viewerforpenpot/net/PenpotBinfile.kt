package io.github.girafic.viewerforpenpot.net

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * What a `.penpot` download does with the file's linked libraries (`export-binfile`'s `type`,
 * Penpot ≥ 2.19), in the web dialog's order; [LinkLater] only where the server has the
 * `export-link-later` flag.
 */
enum class BinfileExportType(val raw: String) {
    IncludeLibraries("include-libraries"),
    MergeLibraries("merge-libraries"),
    DetachLibraries("detach-libraries"),
    LinkLater("link-later"),
}

/**
 * The file as a `.penpot` archive (`export-binfile`, a server-sent-events stream ending with
 * its address). The old `include-libraries` / `embed-assets` switches go along: servers before
 * 2.19 only read those.
 */
suspend fun PenpotClient.exportBinfile(fileID: String, type: BinfileExportType): ByteArray {
    val payload = sseResult(
        "export-binfile",
        mapOf(
            "file-id" to fileID, "type" to type.raw,
            "include-libraries" to (type == BinfileExportType.IncludeLibraries),
            "embed-assets" to (type == BinfileExportType.MergeLibraries),
        ),
    )
    val url = PenpotClient.assetURL(payload, baseURL) ?: throw PenpotError.InvalidResponse
    // On the server the app talks to: the address is built from the server's public one.
    return PenpotClient.checked(send(Request.Builder().url(PenpotExport.reachable(url, baseURL)).get().build()))
}

/**
 * `.penpot` imports (`import-binfile`, Penpot ≥ 1.15): multipart text fields `name`,
 * `project-id` (and `version` for a legacy archive) and the `file`, answered with a
 * server-sent-events stream ending in `end` (the new file ids) or `error` (under an HTTP 200).
 *
 * `version`: servers up to 2.17 read it as a number, default to 3 and don't detect the format;
 * 2.18+ detect it and validate the field as `[:enum 1 3]`, which a multipart field (text, "3")
 * never matches: a 400 `params-validation`. The web app sends none. So a ZIP goes without it,
 * and a legacy archive sends it and goes once more without it when the server refuses the
 * field. Missing edit rights come as a 404 `object-not-found`, never 403.
 */
object PenpotBinfile {
    /** The archive's format: 3 a ZIP (`PK\x03\x04`, current exports), 1 the legacy binary (`01 0B 1A 86`). */
    fun version(data: ByteArray): Int? {
        if (data.size < 4) return null
        val magic = data.take(4).map { it.toInt() and 0xFF }
        return when (magic) {
            listOf(0x50, 0x4B, 0x03, 0x04) -> 3
            listOf(0x01, 0x0B, 0x1A, 0x86) -> 1
            else -> null
        }
    }

    /** The text fields; only a legacy archive names its version, and only while [sendVersion]. */
    fun fields(name: String, projectID: String, version: Int, sendVersion: Boolean): List<Pair<String, String>> = buildList {
        add("name" to name)
        add("project-id" to projectID)
        if (version == 1 && sendVersion) add("version" to version.toString())
    }

    /** Whether a 400 is 2.18+'s schema refusing `version`: checked before importing, so a retry duplicates nothing. */
    fun rejectsVersionField(body: String?): Boolean = body != null && "params-validation" in body && ":version" in body

    /** A stream's ending: the `end` event's payload, or the `error` event's (both null: it never ended). */
    fun outcome(body: String): Pair<String?, String?> {
        var event: String? = null
        val data = mutableListOf<String>()
        var end: String? = null
        var error: String? = null
        fun commit() {
            val payload = data.joinToString("\n")
            if (event == "end") end = payload
            if (event == "error") error = payload
            event = null
            data.clear()
        }
        for (line in body.split("\n")) {
            when {
                line.isEmpty() -> commit()
                line.startsWith("event:") -> event = line.removePrefix("event:").trim()
                line.startsWith("data:") -> data += line.removePrefix("data:").trim()
            }
        }
        commit()
        return end to error
    }
}

private class VersionFieldRejected : Exception()

/** Imports a `.penpot` archive into a project as [name]; the caller loads the project's files again. */
suspend fun PenpotClient.importBinfile(projectID: String, name: String, data: ByteArray) {
    val version = PenpotBinfile.version(data) ?: throw PenpotError.InvalidPenpotFile
    try {
        postBinfile(projectID, name, data, version, sendVersion = true)
    } catch (_: VersionFieldRejected) {
        postBinfile(projectID, name, data, version, sendVersion = false)
    }
}

private suspend fun PenpotClient.postBinfile(projectID: String, name: String, data: ByteArray, version: Int, sendVersion: Boolean) {
    val body = MultipartBody.Builder().setType(MultipartBody.FORM).apply {
        for ((field, value) in PenpotBinfile.fields(name, projectID, version, sendVersion)) addFormDataPart(field, value)
        val type = if (version == 3) "application/zip" else "application/octet-stream"
        addFormDataPart("file", "$name.penpot", data.toRequestBody(type.toMediaType()))
    }.build()
    val request = Request.Builder().url(commandURL("import-binfile")).post(body).header("Accept", "text/event-stream").build()
    // No retry: a timeout after the server began importing would make the file twice. Large
    // archives take a while to go up and in.
    val response = sendNoRetry(request, seconds = 300)
    when (response.status) {
        in 200..299 -> Unit
        401 -> throw PenpotError.Unauthorized
        403 -> throw PenpotError.Forbidden
        else -> {
            // Failures before the stream (validation, 404, 413 too large) are plain HTTP errors.
            if (response.status == 400 && version == 1 && sendVersion && PenpotBinfile.rejectsVersionField(response.text)) {
                throw VersionFieldRejected()
            }
            throw PenpotError.Server(response.status, response.text)
        }
    }
    val (end, error) = PenpotBinfile.outcome(response.text)
    // A failure mid-stream is an `error` event under the 200: the usual transit error map.
    if (end == null) throw PenpotError.Server(400, error ?: response.text)
}
