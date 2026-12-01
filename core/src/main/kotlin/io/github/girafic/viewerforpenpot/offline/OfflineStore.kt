package io.github.girafic.viewerforpenpot.offline

import io.github.girafic.viewerforpenpot.model.FileListItem
import io.github.girafic.viewerforpenpot.model.FileOutline
import io.github.girafic.viewerforpenpot.model.FileSearchIndex
import io.github.girafic.viewerforpenpot.net.PenpotJson
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Files kept on the device to open without a connection ("Available Offline", the iOS app's
 * `OfflineStore`): one folder per server and file under [root] (the app's files, not its
 * caches, which Android may empty):
 * - `file.json`: what is kept, for whom, and how complete ([Manifest]);
 * - `outline.json`: the outline with its ETag ([KeptOutline]);
 * - `search.json`: the file's search index, where there is one;
 * - `pages/<page id>_<revision>.json`: each page's `get-page` JSON;
 * - `renders/<id>_<revision>_v<render version>_<kind>.png`: what the renderer caches for the
 *   boards, the canvas' islands, the player's boards and layers and the assets' pictures.
 *
 * Pages and renders carry their revision, so a file saved anew never passes an older page or
 * picture off as the newer one. Readers come here only where the caches have nothing or the
 * server can't be reached.
 */
class OfflineStore(val root: File) {
    @Serializable
    data class Manifest(
        val file: FileListItem,
        val server: String,
        /** The accounts that keep the file; the copy goes when the last one lets go of it. */
        val accounts: List<String>,
        /** The file's `revn` the outline and the pages are at. */
        val revision: Int? = null,
        /** Everything is in. False while it is saved, and after a save that stopped. */
        val complete: Boolean = false,
        /** The renderer's version of the renders: an app that draws differently saves the file again. */
        val renderVersion: Int = 0,
        /** When the last complete save ended (ISO 8601). */
        val savedAt: String? = null,
        /** The folder's size on disk. */
        val bytes: Long = 0,
    )

    /** The outline as the outline cache keeps it, with its ETag. */
    @Serializable
    data class KeptOutline(val etag: String, val outline: FileOutline)

    // Manifests

    fun manifest(server: String, fileID: String): Manifest? = read("file.json", server, fileID, Manifest.serializer())

    /** Every file kept, for every account. */
    fun manifests(): List<Manifest> = root.listFiles()?.mapNotNull { folder ->
        runCatching { PenpotJson.decodeFromString(Manifest.serializer(), File(folder, "file.json").readText()) }.getOrNull()
    }.orEmpty()

    fun write(manifest: Manifest) = write(manifest, "file.json", manifest.server, manifest.file.id, Manifest.serializer())

    /** The file's folder and everything in it. */
    fun remove(server: String, fileID: String) {
        directory(server, fileID)?.deleteRecursively()
    }

    /** The folder's size on disk. */
    fun size(server: String, fileID: String): Long =
        directory(server, fileID)?.walkTopDown()?.filter(File::isFile)?.sumOf(File::length) ?: 0

    /** Whether anything of the file is kept. */
    fun contains(server: String, fileID: String): Boolean = directory(server, fileID)?.exists() == true

    // Outline and search

    fun outline(server: String, fileID: String): KeptOutline? = read("outline.json", server, fileID, KeptOutline.serializer())

    fun store(outline: KeptOutline, server: String, fileID: String) = write(outline, "outline.json", server, fileID, KeptOutline.serializer())

    fun search(server: String, fileID: String): FileSearchIndex? = read("search.json", server, fileID, FileSearchIndex.serializer())

    fun store(search: FileSearchIndex, server: String, fileID: String) = write(search, "search.json", server, fileID, FileSearchIndex.serializer())

    // Pages

    /** A page's `get-page` JSON as kept at [revision]; with no revision, the newest kept. */
    fun page(server: String, fileID: String, pageID: String, revision: Int?): ByteArray? {
        val folder = directory(server, fileID)?.let { File(it, "pages") } ?: return null
        if (revision != null) return File(folder, "${pageID}_$revision.json").takeIf(File::exists)?.readBytes()
        return newest(folder, pageID) { it.endsWith(".json") }?.readBytes()
    }

    fun store(pageJSON: ByteArray, server: String, fileID: String, pageID: String, revision: Int) =
        writeBytes(pageJSON, "pages/${pageID}_$revision.json", server, fileID)

    // Renders

    /**
     * The render of [id] at [revision] drawn by renderer [version] as [kind]; with
     * [anyRevision], else the newest kept of that kind, however drawn (offline, an older
     * picture beats none).
     */
    fun render(server: String, fileID: String, id: String, revision: Int, version: Int, kind: String, anyRevision: Boolean = false): File? {
        val folder = directory(server, fileID)?.let { File(it, "renders") } ?: return null
        File(folder, renderName(id, revision, version, kind)).takeIf(File::exists)?.let { return it }
        return if (anyRevision) newest(folder, id) { it.endsWith("_$kind.png") } else null
    }

    /** Where the render goes ([writeRender] writes it there). */
    fun renderFile(server: String, fileID: String, id: String, revision: Int, version: Int, kind: String): File? =
        directory(server, fileID)?.let { File(File(it, "renders"), renderName(id, revision, version, kind)) }

    /** Copies a render from the cache into the copy. */
    fun storeRender(source: File, server: String, fileID: String, id: String, revision: Int, version: Int, kind: String) {
        val target = renderFile(server, fileID, id, revision, version, kind) ?: return
        target.parentFile?.mkdirs()
        val temporary = File(target.path + ".tmp")
        runCatching {
            source.copyTo(temporary, overwrite = true)
            temporary.renameTo(target)
        }
    }

    /**
     * Drops the pages and renders of any other revision than [revision], the pages not among
     * [pageIDs], and renders another renderer [version] drew.
     */
    fun keepOnly(revision: Int, pageIDs: Set<String>, version: Int, server: String, fileID: String) {
        val folder = directory(server, fileID) ?: return
        File(folder, "pages").listFiles()?.forEach { file ->
            val parts = parts(file.name)
            if (parts.revision != revision || parts.id !in pageIDs) file.delete()
        }
        File(folder, "renders").listFiles()?.forEach { file ->
            val parts = parts(file.name)
            if (parts.revision != revision || parts.version != version) file.delete()
        }
    }

    /** The file of [id] at the highest revision in [folder]. */
    private fun newest(folder: File, id: String, accept: (String) -> Boolean): File? =
        folder.listFiles()?.filter { accept(it.name) && parts(it.name).id == id }?.maxByOrNull { parts(it.name).revision ?: -1 }

    // Files

    private fun directory(server: String, fileID: String): File? {
        val url = server.toHttpUrlOrNull() ?: return null
        val port = if (url.port != HttpUrl.defaultPort(url.scheme)) "_${url.port}" else ""
        return File(root, "${url.host}${port}_$fileID")
    }

    private fun <T> read(name: String, server: String, fileID: String, serializer: KSerializer<T>): T? {
        val file = directory(server, fileID)?.let { File(it, name) }?.takeIf(File::exists) ?: return null
        return runCatching { PenpotJson.decodeFromString(serializer, file.readText()) }.getOrNull()
    }

    private fun <T> write(value: T, name: String, server: String, fileID: String, serializer: KSerializer<T>) =
        writeBytes(PenpotJson.encodeToString(serializer, value).toByteArray(), name, server, fileID)

    private fun writeBytes(data: ByteArray, name: String, server: String, fileID: String) {
        val target = directory(server, fileID)?.let { File(it, name) } ?: return
        target.parentFile?.mkdirs()
        val temporary = File(target.path + ".tmp")
        runCatching {
            temporary.writeBytes(data)
            if (!temporary.renameTo(target)) {
                target.delete()
                temporary.renameTo(target)
            }
        }
    }

    data class Parts(val id: String, val revision: Int?, val version: Int?)

    companion object {
        private fun renderName(id: String, revision: Int, version: Int, kind: String) = "${id}_${revision}_v${version}_$kind.png"

        /** `<id>_<revision>[_v<version>[_<kind>]].<ext>`; ids have no underscore (UUIDs, with prefixes such as `island-`). */
        fun parts(name: String): Parts {
            val fields = name.substringBeforeLast('.').split('_')
            if (fields.size < 2) return Parts(fields.firstOrNull() ?: name, null, null)
            val version = fields.getOrNull(2)?.takeIf { it.startsWith("v") }?.drop(1)?.toIntOrNull()
            return Parts(fields[0], fields[1].toIntOrNull(), version)
        }

        /**
         * The request failed for want of a connection, not because of the server. A timeout
         * counts unless [countingTimeouts] is off (the exporter times out on a heavy board with
         * the network fine).
         */
        fun isConnectivityError(error: Throwable, countingTimeouts: Boolean = true): Boolean = when (error) {
            is UnknownHostException, is ConnectException, is NoRouteToHostException, is SSLException -> true
            is SocketTimeoutException -> countingTimeouts
            is IOException -> error.message?.contains("Unable to resolve host", ignoreCase = true) == true ||
                error.cause?.let { isConnectivityError(it, countingTimeouts) } == true
            else -> false
        }
    }
}
