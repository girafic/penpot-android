package io.github.girafic.viewerforpenpot.model

import kotlinx.serialization.Serializable

/** A comment written without a connection, waiting to be sent (the iOS app's `PendingComment`). */
@Serializable
data class PendingComment(
    val id: String,
    val accountID: String,
    val fileID: String,
    /** A new thread: where it was placed. Null for a reply. */
    val thread: NewThread? = null,
    /** A reply: its thread. Null for a new thread. */
    val threadID: String? = null,
    /** The wire format, mentions as `@[Name](id)`. */
    val content: String,
    /** Milliseconds since 1970: the order they go in. */
    val createdAt: Long,
    /** Why the server refused it (a thread deleted meanwhile, …): it waits for the user then. */
    val failure: String? = null,
) {
    @Serializable
    data class NewThread(val pageID: String, val frameID: String, val position: Point)
}

/** What the outbox shows where: pure, so the app's store and the tests share it. */
object PendingComments {
    fun ofFile(items: List<PendingComment>, accountID: String?, fileID: String) =
        items.filter { it.accountID == accountID && it.fileID == fileID }

    /** New threads waiting on page [pageID], on board [frameID] if given. */
    fun threads(items: List<PendingComment>, accountID: String?, fileID: String, pageID: String, frameID: String? = null) =
        ofFile(items, accountID, fileID).filter { item ->
            val thread = item.thread ?: return@filter false
            thread.pageID == pageID && (frameID == null || thread.frameID == frameID)
        }

    fun replies(items: List<PendingComment>, accountID: String?, threadID: String) =
        items.filter { it.accountID == accountID && it.threadID == threadID }

    /** The account's comments to send now, the oldest first: all but the refused ones, or just [only]. */
    fun queue(items: List<PendingComment>, accountID: String, only: String? = null) =
        items.filter { it.accountID == accountID && if (only == null) it.failure == null else it.id == only }
            .sortedBy { it.createdAt }
}
