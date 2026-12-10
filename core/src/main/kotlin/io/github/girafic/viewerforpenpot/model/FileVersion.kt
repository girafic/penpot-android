package io.github.girafic.viewerforpenpot.model

import io.github.girafic.viewerforpenpot.net.LivePage
import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.svg.JSON
import io.github.girafic.viewerforpenpot.svg.parsePlainJson
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.ConcurrentHashMap

/**
 * A version of a file as Penpot keeps it (`get-file-snapshot`, Penpot ≥ 2.16; the iOS app's
 * `FileVersion`): the file with the version's pages, which the server hands out with their
 * pointers materialized for Penpot's own "Preview version". The app shows it read-only, drawn
 * on the device (`RenderContext.version`), and compares its boards with the file as it is now
 * ([VersionComparison]).
 *
 * A design system's version is hundreds of MB of JSON (Carbon: 217 MB), and parsed whole it
 * took several times that: far past the app's heap. So the snapshot is kept as it came, in a
 * file mapped into memory, walked once for where each page lies ([JSONScanner]), and a page is
 * parsed only when it is shown. [close] removes the file.
 */
class FileVersion private constructor(
    /** The version's (the snapshot's) id. */
    val id: String,
    val fileID: String,
    /** The version's pages in the file's order. */
    val pages: List<Page>,
    /** The snapshot as it came, mapped from [file] where it was downloaded to one. */
    private val bytes: ByteBuffer,
    /** Where each page lies in [bytes]. */
    private val ranges: Map<String, IntRange>,
    private val file: File?,
) : Closeable {
    /** A page of the version: what the page switcher needs before the page is read. */
    data class Page(val id: String, val name: String)

    private val summaries = ConcurrentHashMap<String, PenpotPageSummary>()
    private val prints = ConcurrentHashMap<String, Map<String, String>>()

    /** The page as `get-page` sends it, for the renderer. */
    fun pageJSON(pageID: String): ByteArray? = ranges[pageID]?.let { range ->
        ByteArray(range.last - range.first + 1).also { bytes.duplicate().apply { position(range.first) }.get(it) }
    }

    /** The page's boards and the rest the grid shows; read once. */
    fun summary(pageID: String): PenpotPageSummary? {
        summaries[pageID]?.let { return it }
        val json = pageJSON(pageID) ?: return null
        val summary = try {
            PenpotPageSummary.of(pageID, FileStream.page(json))
        } catch (error: IllegalArgumentException) {
            throw PenpotError.Decoding(error)
        }
        summaries[pageID] = summary
        return summary
    }

    /** The page's root boards, a hash of their shapes ([LivePage.fingerprints]). */
    fun fingerprints(pageID: String): Map<String, String> {
        prints[pageID]?.let { return it }
        val summary = summary(pageID) ?: return emptyMap()
        val json = pageJSON(pageID) ?: return emptyMap()
        val result = LivePage.fingerprints(summary.boards.map { it.id }, objects(json))
        prints[pageID] = result
        return result
    }

    override fun close() {
        file?.delete()
    }

    companion object {
        /** The version downloaded to [file]: mapped from there and removed by [close]. */
        fun open(snapshotID: String, file: File): FileVersion {
            val mapped = RandomAccessFile(file, "r").use { it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length()) }
            return read(snapshotID, mapped, file)
        }

        /**
         * The snapshot's file: `data.pages` (the order) and `data.pagesIndex` (the pages). A
         * page that still came as a pointer is left out; the server materializes them.
         */
        fun read(snapshotID: String, bytes: ByteArray): FileVersion = read(snapshotID, ByteBuffer.wrap(bytes), null)

        private fun read(snapshotID: String, bytes: ByteBuffer, file: File?): FileVersion {
            var fileID: String? = null
            val order = ArrayList<String>()
            val found = LinkedHashMap<String, Pair<String, IntRange>>()
            try {
                val scan = JSONScanner(bytes)
                scan.enterObject()
                while (true) {
                    when (scan.nextKey() ?: break) {
                        "id" -> fileID = scan.string()
                        "data" -> if (scan.peek() == '{'.code) {
                            scan.enterObject()
                            while (true) {
                                when (scan.nextKey() ?: break) {
                                    "pages" -> if (scan.peek() == '['.code) {
                                        scan.enterArray()
                                        while (scan.nextElement()) order += scan.string()
                                    } else {
                                        scan.skipValue()
                                    }
                                    "pagesIndex" -> if (scan.peek() == '{'.code) {
                                        scan.enterObject()
                                        while (true) {
                                            val pageID = scan.nextKey() ?: break
                                            // A pointer (`[fragment-id, …]`) is skipped.
                                            if (scan.peek() != '{'.code) {
                                                scan.skipValue()
                                                continue
                                            }
                                            val start = scan.offset
                                            var name: String? = null
                                            scan.enterObject()
                                            while (true) {
                                                val key = scan.nextKey() ?: break
                                                if (key == "name" && scan.peek() == '"'.code) name = scan.string() else scan.skipValue()
                                            }
                                            found[pageID] = (name ?: "Page") to (start until scan.offset)
                                        }
                                    } else {
                                        scan.skipValue()
                                    }
                                    else -> scan.skipValue()
                                }
                            }
                        } else {
                            scan.skipValue()
                        }
                        else -> scan.skipValue()
                    }
                }
            } catch (error: JSONScanner.Malformed) {
                throw PenpotError.InvalidResponse
            } catch (error: IndexOutOfBoundsException) {
                throw PenpotError.InvalidResponse
            }
            val id = fileID ?: throw PenpotError.InvalidResponse
            val ids = order.ifEmpty { found.keys.sorted() }
            val pages = ids.mapNotNull { pageID -> found[pageID]?.let { Page(pageID, it.first) } }
            return FileVersion(snapshotID, id, pages, bytes, found.mapValues { it.value.second }, file)
        }

        /** A page's shapes as plain values, as [LivePage] reads them. */
        @Suppress("UNCHECKED_CAST")
        internal fun objects(pageJSON: ByteArray): Map<String, JSON> =
            ((parsePlainJson(pageJSON) as? Map<String, Any?>)?.get("objects") as? Map<String, Any?>)
                ?.mapNotNull { (id, shape) -> (shape as? Map<String, Any?>)?.let { id to it } }?.toMap().orEmpty()
    }
}

/**
 * A page of a version against the same page now (the iOS app's `VersionComparison`): which of
 * the version's boards changed or were deleted since, and which boards were added since. A
 * board counts as changed when any shape in it differs (its fingerprint, as live changes tell).
 */
class VersionComparison(
    /** The version's boards: unchanged, changed or deleted. */
    val changes: Map<String, Change>,
    /** The page's boards now, by id, to draw "now" beside the version. */
    val current: Map<String, Board>,
    /** Boards the page has now that the version doesn't, in the page's order. */
    val added: List<Board>,
) {
    enum class Change { Unchanged, Changed, Deleted, Added }

    companion object {
        /** [currentJSON] is the page now as `get-page` sends it; null when the page is gone. */
        fun of(version: FileVersion, pageID: String, currentJSON: ByteArray?): VersionComparison {
            val boards = version.summary(pageID)?.boards.orEmpty()
            if (currentJSON == null) return VersionComparison(boards.associate { it.id to Change.Deleted }, emptyMap(), emptyList())
            val now = try {
                PenpotPageSummary.of(pageID, FileStream.page(currentJSON)).boards
            } catch (error: IllegalArgumentException) {
                throw PenpotError.Decoding(error)
            }
            val nowPrints = LivePage.fingerprints(now.map { it.id }, FileVersion.objects(currentJSON))
            val earlier = version.fingerprints(pageID)
            val changes = boards.associate { board ->
                board.id to when (val print = nowPrints[board.id]) {
                    null -> Change.Deleted
                    earlier[board.id] -> Change.Unchanged
                    else -> Change.Changed
                }
            }
            val versionIDs = boards.map { it.id }.toSet()
            return VersionComparison(changes, now.associateBy { it.id }, now.filter { it.id !in versionIDs })
        }
    }
}
