package io.github.girafic.viewerforpenpot.model

import java.util.UUID

/**
 * What others saved while a file is open (the iOS app's `LiveFile.changes`; Penpot's
 * history panel lists one's own undo steps only): who changed which boards of which page.
 */
data class LiveChange(
    val id: String,
    val kind: Kind,
    val profileIDs: List<String>,
    val pageID: String?,
    val pageName: String?,
    /** The changed boards as they were after the change, in the page's order. */
    val boards: List<Board>,
    /** Milliseconds since 1970. */
    val at: Long,
) {
    enum class Kind {
        /** Shapes on a page: the boards they changed (none for shapes outside every board). */
        Boards,
        /** Pages added, renamed, moved or deleted. */
        Pages,
        /** A version was restored: everything changed. */
        Restored,
    }
}

object LiveChanges {
    /** One entry takes one person's changes to one page for this long. */
    const val WINDOW = 5 * 60_000L
    private const val LIMIT = 200

    /**
     * [changes] (newest first) with a change noted: into the entry of the same people, page and
     * kind of the last five minutes, which moves to the top, or as a new one. Changes come in
     * bursts while someone works.
     */
    fun record(
        changes: List<LiveChange>, kind: LiveChange.Kind, profiles: Set<String>, pageID: String?, pageName: String?,
        boards: List<Board>, at: Long,
    ): List<LiveChange> {
        val index = if (kind == LiveChange.Kind.Restored) -1 else changes.indexOfFirst {
            it.kind == kind && it.pageID == pageID && it.profileIDs.toSet() == profiles && at - it.at < WINDOW
        }
        if (index >= 0) {
            val old = changes[index]
            val added = boards.filter { board -> old.boards.none { it.id == board.id } }
            val merged = old.copy(
                boards = old.boards.map { previous -> boards.firstOrNull { it.id == previous.id } ?: previous } + added,
                pageName = pageName ?: old.pageName,
                at = at,
            )
            return listOf(merged) + changes.filterIndexed { i, _ -> i != index }
        }
        val change = LiveChange(UUID.randomUUID().toString(), kind, profiles.sorted(), pageID, pageName, boards, at)
        return (listOf(change) + changes).take(LIMIT)
    }
}
