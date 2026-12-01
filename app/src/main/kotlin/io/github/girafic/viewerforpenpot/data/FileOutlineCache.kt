package io.github.girafic.viewerforpenpot.data

import android.content.Context
import io.github.girafic.viewerforpenpot.model.FileOutline
import io.github.girafic.viewerforpenpot.model.FileSearchIndex
import io.github.girafic.viewerforpenpot.net.PenpotJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import java.io.File

/**
 * Each opened file's board-grid outline with the `get-file` ETag it came with: a reopened
 * file shows its boards at once and only revalidates (a 304 instead of tens of MB). The
 * ETag includes the profile, so another account simply gets a fresh 200.
 */
class FileOutlineCache(context: Context) {
    @Serializable
    data class Entry(val etag: String, val outline: FileOutline)

    private val directory = File(context.cacheDir, "FileOutlines")

    private fun file(server: HttpUrl, fileID: String): File {
        val port = if (server.port != HttpUrl.defaultPort(server.scheme)) "_${server.port}" else ""
        return File(directory, "${server.host}${port}_$fileID.json")
    }

    suspend fun entry(server: HttpUrl, fileID: String): Entry? = withContext(Dispatchers.IO) {
        runCatching { PenpotJson.decodeFromString(Entry.serializer(), file(server, fileID).readText()) }.getOrNull()
    }

    suspend fun store(entry: Entry, server: HttpUrl, fileID: String) = withContext(Dispatchers.IO) {
        directory.mkdirs()
        val target = file(server, fileID)
        val temporary = File(directory, target.name + ".tmp")
        temporary.writeText(PenpotJson.encodeToString(Entry.serializer(), entry))
        temporary.renameTo(target)
    }

    private fun searchFile(server: HttpUrl, fileID: String) = File(file(server, fileID).path.removeSuffix(".json") + ".search.json")

    /**
     * The file's search index, kept beside its outline: larger than the outline, and the grid
     * opens from the outline alone.
     */
    suspend fun search(server: HttpUrl, fileID: String): FileSearchIndex? = withContext(Dispatchers.IO) {
        runCatching { PenpotJson.decodeFromString(FileSearchIndex.serializer(), searchFile(server, fileID).readText()) }.getOrNull()
    }

    suspend fun storeSearch(index: FileSearchIndex, server: HttpUrl, fileID: String) = withContext(Dispatchers.IO) {
        directory.mkdirs()
        val target = searchFile(server, fileID)
        val temporary = File(directory, target.name + ".tmp")
        temporary.writeText(PenpotJson.encodeToString(FileSearchIndex.serializer(), index))
        temporary.renameTo(target)
    }

    fun clear() {
        directory.deleteRecursively()
    }
}
