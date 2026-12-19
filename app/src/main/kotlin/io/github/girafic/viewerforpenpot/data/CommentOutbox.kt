package io.github.girafic.viewerforpenpot.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.girafic.viewerforpenpot.model.PendingComment
import io.github.girafic.viewerforpenpot.model.PendingComments
import io.github.girafic.viewerforpenpot.net.PenpotClient
import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.offline.OfflineStore
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * The comments written without a connection (Penpot's web app loses them), the iOS app's
 * `CommentOutbox`: kept on the device, per account, and sent in the order they were written
 * once the server can be reached ([send]: at launch, when the network comes back, when the app
 * comes to the front and every half minute while some wait). New threads show as pins on their
 * board, replies under their thread, all of a file in its thread list; each can be sent at once
 * or deleted. The user's own Log Out deletes the account's. Observable by Compose.
 *
 * Kept in the app's files (`CommentOutbox.json`), which go into no backup.
 */
class CommentOutbox(private val file: File, private val describe: (Throwable) -> String = { it.message ?: it.toString() }) {
    var items by mutableStateOf(load())
        private set

    /** Raised whenever comments went to the server, so open boards fetch their threads. */
    var sentRevision by mutableIntStateOf(0)
        private set

    private var isSending = false

    fun add(accountID: String, fileID: String, content: String, thread: PendingComment.NewThread? = null, threadID: String? = null) {
        items = items + PendingComment(
            UUID.randomUUID().toString(), accountID, fileID, thread, threadID, content, System.currentTimeMillis(),
        )
        save()
    }

    fun remove(id: String) {
        items = items.filterNot { it.id == id }
        save()
    }

    fun forget(accountID: String) {
        items = items.filterNot { it.accountID == accountID }
        save()
    }

    fun hasWaiting(accountID: String?): Boolean = items.any { it.accountID == accountID && it.failure == null }

    /**
     * Sends the account's comments, the oldest first. A missing connection stops it (the rest
     * wait for the next try); a refusal keeps that comment with its reason and goes on. [only]
     * sends that one comment, refused before or not.
     */
    suspend fun send(client: PenpotClient, accountID: String, only: String? = null) {
        if (isSending) return
        isSending = true
        var sent = false
        try {
            for (item in PendingComments.queue(items, accountID, only)) {
                try {
                    val thread = item.thread
                    val threadID = item.threadID
                    if (thread != null) {
                        client.createCommentThread(item.fileID, thread.pageID, thread.frameID, thread.position, item.content)
                    } else if (threadID != null) {
                        client.createComment(threadID, item.content)
                    }
                    items = items.filterNot { it.id == item.id }
                    sent = true
                } catch (error: Throwable) {
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    if (OfflineStore.isConnectivityError(error) || error is PenpotError.Unauthorized) break
                    items = items.map { if (it.id == item.id) it.copy(failure = describe(error)) else it }
                }
            }
        } finally {
            isSending = false
            save()
            if (sent) sentRevision++
        }
    }

    private fun load(): List<PendingComment> =
        runCatching { json.decodeFromString(serializer, file.readText()) }.getOrDefault(emptyList())

    private fun save() {
        if (items.isEmpty()) {
            file.delete()
            return
        }
        runCatching {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, file.name + ".tmp")
            temp.writeText(json.encodeToString(serializer, items))
            temp.renameTo(file)
        }
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
        val serializer = ListSerializer(PendingComment.serializer())
    }
}
