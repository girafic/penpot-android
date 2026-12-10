package io.github.girafic.viewerforpenpot.model

import io.github.girafic.viewerforpenpot.net.LivePage
import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.net.PenpotJson
import io.github.girafic.viewerforpenpot.net.string
import io.github.girafic.viewerforpenpot.svg.JSON
import io.github.girafic.viewerforpenpot.svg.parsePlainJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * A version of a file as Penpot keeps it (`get-file-snapshot`, Penpot ≥ 2.16; the iOS app's
 * `FileVersion`): the file with the version's pages, which the server hands out with their
 * pointers materialized for Penpot's own "Preview version". The app shows it read-only, drawn
 * on the device (`RenderContext.version`), and compares its boards with the file as it is now
 * ([VersionComparison]).
 */
class FileVersion(
    /** The version's (the snapshot's) id. */
    val id: String,
    val fileID: String,
    /** The version's pages in the file's order. */
    val pages: List<PenpotPageSummary>,
    /** Each page as `get-page` sends it, for the renderer. */
    val pageJSON: Map<String, ByteArray>,
    /** Each page's root boards, a hash of their shapes ([LivePage.fingerprints]). */
    val fingerprints: Map<String, Map<String, String>>,
) {
    companion object {
        /**
         * The snapshot's file: `data.pages` (the order) and `data.pagesIndex` (the pages). A
         * page that still came as a pointer is left out; the server materializes them.
         */
        fun read(snapshotID: String, bytes: ByteArray): FileVersion {
            val root = runCatching { PenpotJson.parseToJsonElement(bytes.toString(Charsets.UTF_8)) }.getOrNull() as? JsonObject
            val fileID = root?.string("id") ?: throw PenpotError.InvalidResponse
            val data = root["data"] as? JsonObject
            val index = data?.get("pagesIndex") as? JsonObject ?: JsonObject(emptyMap())
            val order = (data?.get("pages") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: index.keys.sorted()

            val pages = ArrayList<PenpotPageSummary>()
            val json = LinkedHashMap<String, ByteArray>()
            val prints = HashMap<String, Map<String, String>>()
            for (pageID in order) {
                val page = index[pageID] as? JsonObject ?: continue
                if (page["objects"] == null) continue
                val pageBytes = page.toString().toByteArray()
                val summary = try {
                    PenpotPageSummary.of(pageID, FileStream.page(pageBytes))
                } catch (error: IllegalArgumentException) {
                    throw PenpotError.Decoding(error)
                }
                pages += summary
                json[pageID] = pageBytes
                prints[pageID] = LivePage.fingerprints(summary.boards.map { it.id }, objects(pageBytes))
            }
            return FileVersion(snapshotID, fileID, pages, json, prints)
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
            val boards = version.pages.firstOrNull { it.id == pageID }?.boards.orEmpty()
            if (currentJSON == null) return VersionComparison(boards.associate { it.id to Change.Deleted }, emptyMap(), emptyList())
            val now = try {
                PenpotPageSummary.of(pageID, FileStream.page(currentJSON)).boards
            } catch (error: IllegalArgumentException) {
                throw PenpotError.Decoding(error)
            }
            val nowPrints = LivePage.fingerprints(now.map { it.id }, FileVersion.objects(currentJSON))
            val earlier = version.fingerprints[pageID].orEmpty()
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
