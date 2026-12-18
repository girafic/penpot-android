package io.github.girafic.viewerforpenpot.net

import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import kotlin.math.max

/** A board export's format, the exporter's `~:type` (png, jpeg, webp, svg, pdf). */
enum class BoardExportFormat(val raw: String, val displayName: String) {
    Png("png", "PNG"), Jpeg("jpeg", "JPG"), Webp("webp", "WebP"), Svg("svg", "SVG"), Pdf("pdf", "PDF");

    val transitType: String get() = "~:$raw"

    /** As the exporter names its files (JPEG as `.jpg`). */
    val fileExtension: String get() = if (this == Jpeg) "jpg" else raw

    val mimeType: String
        get() = when (this) {
            Png -> "image/png"
            Jpeg -> "image/jpeg"
            Webp -> "image/webp"
            Svg -> "image/svg+xml"
            Pdf -> "application/pdf"
        }

    /** Bitmaps have a pixel density to pick; vectors don't. */
    val supportsScale: Boolean get() = this == Png || this == Jpeg || this == Webp
}

/**
 * Board exports through Penpot's exporter. Not an RPC command: `POST {server}/api/export` goes
 * to the separate exporter service, with the same `auth-token` cookie. Body and answer are
 * transit+json (verbose): keywords as `"~:kw"`, uuids as `"~u<lowercase>"`. The answer is
 * never the file but a small resource map whose `~:uri` points at a temporary asset (about
 * 10 minutes), fetched at once with the same cookie.
 */
object PenpotExport {
    class Resource(val filename: String?, val mtype: String?, val uri: HttpUrl?)

    /** One board of an export: where it is and what its file is called. */
    data class Item(val pageID: String, val boardID: String, val name: String)

    /**
     * One of a shape's exports, as Penpot keeps them on the shape (`:exports`) and its Inspect
     * lists them: a format, a scale (bitmaps only) and a suffix for the file name.
     */
    data class ShapeExport(val format: BoardExportFormat, val scale: Double, val suffix: String) {
        /** Penpot's scale choices (`de/scale-options`), with the export's own in its place. */
        val scaleOptions: List<Double>
            get() = if (scale in PRESET_SCALES) PRESET_SCALES else (PRESET_SCALES + scale).sorted()

        companion object {
            /** The row Penpot's "Add export" adds. */
            val DEFAULT = ShapeExport(BoardExportFormat.Png, 1.0, "")
            val PRESET_SCALES = listOf(0.5, 0.75, 1.0, 1.5, 2.0, 3.0, 4.0, 6.0)

            /** The shape's own exports (set in Penpot's workspace), the formats the exporter knows only. */
            fun of(shape: Map<String, Any?>): List<ShapeExport> =
                (shape["exports"] as? List<*>).orEmpty().mapNotNull { export ->
                    val map = export as? Map<*, *> ?: return@mapNotNull null
                    val format = BoardExportFormat.entries.firstOrNull { it.raw == map["type"] } ?: return@mapNotNull null
                    val scale = (map["scale"] as? Number)?.toDouble()?.takeIf { it > 0 } ?: 1.0
                    ShapeExport(format, scale, map["suffix"] as? String ?: "")
                }
        }
    }

    /**
     * The transit body of Penpot's Inspect export (`inspect/exports.cljs`): one entry per
     * export of the shape, each with its own format, scale and suffix (`export-shapes`). The
     * exporter names one file after its entry's `name` alone, so a single export carries its
     * suffix in the name too, as Penpot does; several come as a ZIP of "name + suffix" files.
     */
    fun shapeExportBody(fileID: String, pageID: String, objectID: String, name: String,
                        exports: List<ShapeExport>, profileID: String): String {
        val filename = if (exports.size == 1) name + exports[0].suffix else name
        return buildJsonObject {
            put("~:wait", true)
            put("~:cmd", "~:export-shapes")
            put("~:profile-id", transitUUID(profileID))
            put("~:exports", buildJsonArray {
                for (export in exports) add(buildJsonObject {
                    put("~:file-id", transitUUID(fileID))
                    put("~:page-id", transitUUID(pageID))
                    put("~:object-id", transitUUID(objectID))
                    put("~:name", transitString(filename))
                    put("~:type", export.format.transitType)
                    put("~:scale", export.scale)
                    put("~:suffix", transitString(export.suffix))
                })
            })
            put("~:is-wasm", false)
        }.toString()
    }

    /** Transit's uuid tag, lowercased. */
    fun transitUUID(uuid: String) = "~u" + uuid.lowercase()

    /** A leading `~` or `^` escaped, as transit wants for user strings (a board's name). */
    fun transitString(string: String) = if (string.startsWith("~") || string.startsWith("^")) "~$string" else string

    /**
     * The transit body of an exporter job over [items], `wait=true`. Images go through
     * `export-shapes`: a file per board, several in a ZIP named [name]. A PDF of several boards
     * goes through `export-frames`, Penpot's "Export boards as PDF": one document, a page per
     * board, joined on the server; its entries carry only what its spec asks for. `profile-id`
     * is only the exporter's progress topic, never checked: any uuid does.
     */
    fun transitBody(
        fileID: String,
        items: List<Item>,
        profileID: String,
        type: BoardExportFormat,
        scale: Double,
        suffix: String,
        name: String? = null,
    ): String {
        val frames = type == BoardExportFormat.Pdf && items.size > 1
        return buildJsonObject {
            put("~:wait", true)
            put("~:cmd", if (frames) "~:export-frames" else "~:export-shapes")
            put("~:profile-id", transitUUID(profileID))
            put("~:exports", buildJsonArray {
                for (item in items) add(buildJsonObject {
                    put("~:file-id", transitUUID(fileID))
                    put("~:page-id", transitUUID(item.pageID))
                    put("~:object-id", transitUUID(item.boardID))
                    put("~:name", transitString(item.name))
                    if (!frames) {
                        put("~:type", type.transitType)
                        put("~:scale", scale)
                        put("~:suffix", transitString(suffix))
                    }
                })
            })
            // The classic renderer, as the web sends it: current exporters reject an
            // `export-frames` job without it (a spec error on `is-wasm nil`).
            put("~:is-wasm", false)
            if (name != null) put("~:name", transitString(name))
        }.toString()
    }

    /**
     * The exporter's resource map (`{~:id ~:name ~:filename ~:mtype ~:uri}`), in transit's
     * verbose object form or its compact array form (`["^ ", k1, v1, …]`); values may be
     * tagged (`~r` a URI, `~u` a uuid, or Penpot's own `uri` tag as `{"~#uri": …}` or
     * `["~#uri", …]`). Null when the body is neither (an HTML page from a proxy). A relative
     * uri resolves against [baseURL].
     */
    fun resource(body: String, baseURL: HttpUrl): Resource? {
        val root = runCatching { PenpotJson.parseToJsonElement(body) }.getOrNull() ?: return null
        val pairs: Map<String, JsonElement> = when {
            root is JsonObject -> root
            root is JsonArray && (root.firstOrNull() as? JsonPrimitive)?.content == "^ " -> buildMap {
                var index = 1
                while (index + 1 < root.size) {
                    (root[index] as? JsonPrimitive)?.takeIf { it.isString }?.let { put(it.content, root[index + 1]) }
                    index += 2
                }
            }
            else -> return null
        }
        fun string(value: JsonElement): String? = when {
            value is JsonPrimitive && value.isString -> value.content
            value is JsonObject && value.size == 1 && value.keys.first().startsWith("~#") ->
                (value.values.first() as? JsonPrimitive)?.content
            value is JsonArray && value.size == 2 && (value[0] as? JsonPrimitive)?.content?.startsWith("~#") == true ->
                (value[1] as? JsonPrimitive)?.content
            else -> null
        }
        val map = pairs.mapNotNull { (key, value) -> string(value)?.let { key.removePrefix("~:") to it } }.toMap()
        fun untagged(value: String?) = if (value != null && (value.startsWith("~r") || value.startsWith("~u"))) value.drop(2) else value
        val filename = untagged(map["filename"])?.takeIf { it.isNotEmpty() }
        val uri = untagged(map["uri"])?.let { raw -> raw.toHttpUrlOrNull() ?: baseURL.resolve(raw) }
        // A resource has at least one of the two.
        if (filename == null && uri == null) return null
        return Resource(filename, untagged(map["mtype"]), uri)
    }

    /**
     * The resource on the server the app talks to. The exporter builds its address from the
     * server's public URI (`PENPOT_PUBLIC_URI`), which needn't be how the app reaches it (a
     * devenv's https port with its own certificate, a LAN address); the path is the server's.
     */
    fun reachable(uri: HttpUrl, baseURL: HttpUrl): HttpUrl {
        if (uri.host == baseURL.host && uri.port == baseURL.port && uri.scheme == baseURL.scheme) return uri
        return uri.newBuilder().scheme(baseURL.scheme).host(baseURL.host).port(baseURL.port).build()
    }
}

/**
 * Exports boards in one exporter job ([PenpotExport.transitBody]): a PDF with a page each, or
 * the images in a ZIP named [name]; one board alone comes as its own file. The bytes and the
 * file name (the server's, sanitized and deduplicated, else one made here).
 *
 * `export-frames` only waits for its PDF since Penpot 2.19; older servers answer at once,
 * without the file: [PenpotError.ExporterUnavailable].
 */
suspend fun PenpotClient.exportBoards(
    fileID: String,
    items: List<PenpotExport.Item>,
    name: String,
    profileID: String,
    format: BoardExportFormat,
    scale: Int,
): Pair<ByteArray, String> {
    val effective = if (format.supportsScale) max(1, scale) else 1
    val suffix = if (effective > 1) "@${effective}x" else ""
    // One board keeps its own name: the job's would replace it.
    val body = PenpotExport.transitBody(fileID, items, profileID, format, effective.toDouble(), suffix, if (items.size > 1) name else null)
    // One job renders every board in turn: far longer than a single board.
    val (data, filename) = runExport(body, if (items.size > 1) 600 else 180)
    val single = items.size == 1 || format == BoardExportFormat.Pdf
    val fallback = if (items.size == 1) "${items[0].name}$suffix" else name
    return data to (filename ?: "$fallback.${if (single) format.fileExtension else "zip"}")
}

/**
 * Exports a shape as Inspect's export section says ([PenpotExport.shapeExportBody]): one file,
 * or a ZIP of several. The bytes and the file name.
 */
suspend fun PenpotClient.exportShape(
    fileID: String,
    pageID: String,
    objectID: String,
    name: String,
    exports: List<PenpotExport.ShapeExport>,
    profileID: String,
): Pair<ByteArray, String> {
    val body = PenpotExport.shapeExportBody(fileID, pageID, objectID, name, exports, profileID)
    val (data, filename) = runExport(body, if (exports.size > 1) 600 else 180)
    val fallback = if (exports.size == 1) "$name${exports[0].suffix}.${exports[0].format.fileExtension}" else "$name.zip"
    return data to (filename ?: fallback)
}

/** Sends an exporter job and downloads what it made, with the server's file name if it gave one. */
private suspend fun PenpotClient.runExport(body: String, seconds: Long): Pair<ByteArray, String?> {
    val request = Request.Builder()
        .url(baseURL.newBuilder().addPathSegments("api/export").build())
        // The exporter only transit-decodes bodies declared exactly so: as bytes, since a
        // string body gets "; charset=utf-8" added, and the job then fails as plain JSON.
        .post(body.toByteArray().toRequestBody("application/transit+json".toMediaType()))
        .header("Accept", "application/transit+json")
        .build()
    val resource = exportRequest(request, seconds, retryOnWarmup = true)
    // A wait=true answer without a uri comes from servers before 2.12.
    val uri = resource.uri ?: throw PenpotError.ExporterUnavailable
    // At once: the temporary asset goes after about ten minutes.
    val download = send(Request.Builder().url(PenpotExport.reachable(uri, baseURL)).get().build())
    return PenpotClient.checked(download) to resource.filename
}

private suspend fun PenpotClient.exportRequest(request: Request, seconds: Long, retryOnWarmup: Boolean): PenpotExport.Resource {
    val response = sendSlow(request, seconds)
    return when (response.status) {
        in 200..299 -> PenpotExport.resource(response.text, baseURL) ?: throw PenpotError.InvalidResponse
        401 -> throw PenpotError.Unauthorized
        // Not necessarily the session: Cloudflare's challenge. Never a logout.
        403 -> throw PenpotError.Forbidden
        // nginx with no exporter behind /api/export (self-hosted servers).
        502 -> throw PenpotError.ExporterUnavailable
        503 -> if (retryOnWarmup) {
            // The headless browser is still starting: once more, a moment later.
            delay(2_000)
            exportRequest(request, seconds, retryOnWarmup = false)
        } else throw PenpotError.Server(503, response.text)
        else -> throw PenpotError.Server(response.status, response.text)
    }
}
