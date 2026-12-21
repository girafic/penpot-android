package io.github.girafic.viewerforpenpot.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import io.github.girafic.viewerforpenpot.offline.OfflineStore
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** What a board render is of, and at which revision of its file. */
data class RenderKey(
    val server: String,
    val fileID: String,
    /** A board, an island (`island-…`), a prototype layer (`scroll-…`, `fixed-…`) or an asset sample. */
    val boardID: String,
    /** The file's `revn`: a new revision renders again. */
    val revision: Int,
    val kind: Kind = Kind.Preview,
) {
    enum class Kind(val longSide: Int) {
        /** For cards and the grid. */
        Preview(1200),

        /** For the board detail, sharp when zoomed in. */
        Detail(3200),

        /**
         * For the prototype player: by the board's width, as a phone screen fills it, so a
         * long scrolling board stays sharp across the screen.
         */
        Prototype(1440);

        /** The kind in file names, the offline copy's too. */
        val offlineName: String get() = name.lowercase()
    }

    val fileName: String get() = "${fileID}_${boardID}_${revision}_v${RENDER_VERSION}_${kind.offlineName}.png"

    /** Files of this board's older revisions and kinds start with this. */
    val boardPrefix: String get() = "${fileID}_${boardID}_"

    companion object {
        /**
         * Raised when the renderer draws differently, so images cached by an older version
         * are drawn again (the iOS app's `renderVersion`).
         */
        // 2: text at 100 % whatever the system font size
        // 3: a board drawn without one of its images is no longer cached
        // 4: layouts measured right in newer WebViews too
        const val RENDER_VERSION = 5
    }
}

/**
 * Board renders on disk (per server, in the cache directory) and the recent ones in memory.
 * A new revision of a board replaces its older files.
 */
class BoardImageCache(
    context: Context,
    /** Files kept offline: their renders answer where the cache has none. */
    private val offline: OfflineStore? = null,
    private val isOnline: () -> Boolean = { true },
) {
    private val root = File(context.cacheDir, "BoardRenders")
    private val memory = object : LruCache<RenderKey, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: RenderKey, value: Bitmap) = value.allocationByteCount
    }

    private fun directory(server: String) = File(root, server.substringAfter("://").replace(Regex("[^A-Za-z0-9.]"), "_"))

    fun memoryImage(key: RenderKey): Bitmap? = memory.get(key)

    /**
     * The render from memory, the disk cache, else a file kept offline: its render at the
     * key's revision, or, without a network, its newest of that kind.
     */
    suspend fun image(key: RenderKey): Bitmap? {
        memory.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            val bitmap = file(key).takeIf(File::exists)?.let { file -> decode(file) ?: run { file.delete(); null } }
                ?: offline?.render(key.server, key.fileID, key.boardID, key.revision, RenderKey.RENDER_VERSION, key.kind.offlineName, anyRevision = !isOnline())
                    ?.let(::decode)
                ?: return@withContext null
            bitmap.also { memory.put(key, it) }
        }
    }

    /**
     * The PNG as a bitmap, or null where it doesn't decode whole. `BitmapFactory` hands back
     * a file cut short as its top rows over nothing: the board drawn down to the middle of
     * an image, blank below, for good. `ImageDecoder` throws instead (no partial-image
     * listener: its `true` would mean "take the partial image").
     */
    private fun decode(file: File): Bitmap? = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, _, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } catch (_: IOException) {
        null
    }

    /** The newest preview drawn of a board, of any revision: what a list of favorites shows. */
    fun newestPreview(server: String, fileID: String, boardID: String): File? {
        val prefix = "${fileID}_${boardID}_"
        val suffix = "_v${RenderKey.RENDER_VERSION}_${RenderKey.Kind.Preview.offlineName}.png"
        return directory(server).listFiles { file -> file.name.startsWith(prefix) && file.name.endsWith(suffix) }
            ?.maxByOrNull { it.name.removePrefix(prefix).removeSuffix(suffix).toIntOrNull() ?: -1 }
    }

    /** Where the render of [key] is cached on disk, if it is. */
    fun file(key: RenderKey): File = File(directory(key.server), key.fileName)

    suspend fun store(bitmap: Bitmap, key: RenderKey) {
        memory.put(key, bitmap)
        withContext(Dispatchers.IO) {
            val directory = directory(key.server)
            val temporary = File(directory, key.fileName + ".tmp")
            // Only a whole file takes the name: a full disk, or the cache cleared meanwhile,
            // leaves no file rather than part of one.
            val written = runCatching {
                directory.mkdirs()
                directory.listFiles { file -> file.name.startsWith(key.boardPrefix) && file.name.endsWith("_${key.kind.name.lowercase()}.png") }
                    ?.forEach { it.delete() }
                FileOutputStream(temporary).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) && run { out.fd.sync(); true }
                }
            }.getOrDefault(false)
            if (!written || !temporary.renameTo(File(directory, key.fileName))) temporary.delete()
        }
    }

    fun clear() {
        memory.evictAll()
        root.deleteRecursively()
    }
}
