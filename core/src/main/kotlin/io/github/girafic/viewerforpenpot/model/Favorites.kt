package io.github.girafic.viewerforpenpot.model

import io.github.girafic.viewerforpenpot.net.PenpotJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

/** A file or one of its boards kept at hand ([FavoritesStore]). */
@Serializable
data class Favorite(
    val file: FileListItem,
    val board: Board? = null,
    /** When it was added (ISO 8601). */
    val addedAt: String,
) {
    val id: String get() = id(file.id, board?.id)

    companion object {
        fun id(fileID: String, boardID: String?) = if (boardID != null) "$fileID/$boardID" else fileID

        /** A link to [board] in its file, as Penpot's "Copy link" makes one: the file opens at it. */
        fun boardLink(server: String, file: FileListItem, board: Board): String {
            val query = listOfNotNull(file.teamId?.let { "team-id=$it" }, "file-id=${file.id}", "page-id=${board.pageID}", "board-id=${board.id}")
            return "${server.trimEnd('/')}/#/workspace?${query.joinToString("&")}"
        }
    }
}

/**
 * The files and boards someone marked to find again (the iOS app's `Favorites`), the app's
 * own: Penpot has pinned projects only. One JSON per account under [root], newest first.
 */
class FavoritesStore(private val root: File) {
    private val lists = HashMap<String, List<Favorite>>()

    @Synchronized
    fun list(accountID: String): List<Favorite> = lists.getOrPut(accountID) {
        runCatching { PenpotJson.decodeFromString(serializer, file(accountID).readText()) }.getOrDefault(emptyList())
    }

    fun contains(accountID: String, fileID: String, boardID: String? = null): Boolean {
        val id = Favorite.id(fileID, boardID)
        return list(accountID).any { it.id == id }
    }

    /** Adds the file or board, or takes it out again. */
    @Synchronized
    fun toggle(accountID: String, file: FileListItem, board: Board? = null, now: String) {
        val id = Favorite.id(file.id, board?.id)
        val list = list(accountID)
        save(accountID, if (list.any { it.id == id }) list.filter { it.id != id } else listOf(Favorite(file, board, now)) + list)
    }

    @Synchronized
    fun remove(accountID: String, id: String) = save(accountID, list(accountID).filter { it.id != id })

    /** The file as it is now: its name, and its boards' names and places. Whether anything changed. */
    @Synchronized
    fun refresh(accountID: String, fileID: String, name: String, boards: List<Board>): Boolean {
        if (name.isEmpty()) return false
        val list = list(accountID)
        val updated = list.map { favorite ->
            if (favorite.file.id != fileID) return@map favorite
            favorite.copy(
                file = favorite.file.copy(name = name),
                board = favorite.board?.let { board -> boards.firstOrNull { it.id == board.id } ?: board },
            )
        }
        if (updated == list) return false
        save(accountID, updated)
        return true
    }

    @Synchronized
    fun forget(accountID: String) {
        lists.remove(accountID)
        file(accountID).delete()
    }

    private fun file(accountID: String) = File(root, "$accountID.json")

    private fun save(accountID: String, list: List<Favorite>) {
        lists[accountID] = list
        root.mkdirs()
        val target = file(accountID)
        val temporary = File(root, "$accountID.json.tmp")
        temporary.writeText(PenpotJson.encodeToString(serializer, list))
        if (!temporary.renameTo(target)) { target.delete(); temporary.renameTo(target) }
    }

    private val serializer = ListSerializer(Favorite.serializer())
}
