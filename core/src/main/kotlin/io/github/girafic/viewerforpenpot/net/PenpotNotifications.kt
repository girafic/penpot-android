package io.github.girafic.viewerforpenpot.net

import io.github.girafic.viewerforpenpot.model.PenpotPageSummary
import io.github.girafic.viewerforpenpot.svg.JSON
import io.github.girafic.viewerforpenpot.svg.parsePlainJson
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.security.MessageDigest
import java.util.UUID

/**
 * Penpot's notification websocket (`/ws/notifications`, `app.http.websocket`), the one its
 * workspace keeps open (the iOS app's `PenpotNotifications`): subscribed to a file, it says
 * when someone saves a change (`file-change`, the changes included), who else has the file
 * open (`join-file`, `presence`, `leave-file`, `disconnect`), where their pointer is on which
 * page (`pointer-update`, what Penpot's workspace draws as their cursors) and when the file is
 * restored or deleted. Comments send nothing there.
 *
 * The server writes transit `json-verbose`: plain JSON objects whose keys and keyword values
 * carry `~:`, uuids `~u`, tagged values `{"~#tag": value}`. It reads either form, so the app
 * writes verbose too. A session never hears its own messages; the session id is the client's
 * own, one per connection. Authentication is the `auth-token` cookie, which the client's
 * cookie jar adds; the endpoint isn't behind Cloudflare's challenge on design.penpot.app.
 */
object PenpotNotifications {
    sealed interface Event {
        /**
         * Someone saved changes: the pages they touched, the shapes (and their parents) named
         * in them; [pagesChanged] when pages were added, renamed, moved or deleted. [profileID]
         * is who saved them.
         */
        data class FileChange(
            val revn: Int?, val pageIDs: Set<String>, val objectIDs: Set<String>, val pagesChanged: Boolean,
            val profileID: String? = null,
        ) : Event

        /** Another session has the file open. */
        data class Present(val sessionID: String, val profileID: String) : Event

        /** A session closed the file. */
        data class Left(val sessionID: String) : Event

        /** Where another session's pointer is: on a page, in canvas coordinates. */
        data class Pointer(val sessionID: String, val profileID: String, val pageID: String, val x: Double, val y: Double) : Event

        /** A version was restored: everything changed. */
        data object Restored : Event
        data object Deleted : Event
    }

    /** `ws(s)://<server>/ws/notifications?session-id=<uuid>`, the frontend's `prepare-uri`. */
    fun socketURL(server: HttpUrl, sessionID: String = UUID.randomUUID().toString()): String {
        val scheme = if (server.scheme == "http") "ws" else "wss"
        val port = if (server.port != HttpUrl.defaultPort(server.scheme)) ":${server.port}" else ""
        val path = server.encodedPath.trimEnd('/')
        return "$scheme://${server.host}$port$path/ws/notifications?session-id=$sessionID"
    }

    /** A verbose transit map of keywords (`~:`) and uuids (`~u`). */
    fun encode(keywords: Map<String, String> = emptyMap(), uuids: Map<String, String> = emptyMap()): String = buildJsonObject {
        for ((key, value) in keywords.toSortedMap()) put("~:$key", "~:$value")
        for ((key, value) in uuids.toSortedMap()) put("~:$key", "~u$value")
    }.toString()

    /**
     * Verbose transit as plain values: keywords and uuids lose their prefix, tagged values
     * (`~#shape`, `~#set`, …) their tag; a `~#cmap` (non-string keys) becomes a map.
     */
    fun decode(value: Any?): Any? = when (value) {
        is String -> decodeString(value)
        is List<*> -> value.map(::decode)
        is Map<*, *> -> {
            val entry = value.entries.singleOrNull()
            val tag = entry?.key as? String
            if (entry != null && tag != null && tag.startsWith("~#")) {
                val decoded = decode(entry.value)
                if (tag == "~#cmap" && decoded is List<*>) {
                    decoded.chunked(2).filter { it.size == 2 }.associate { it[0].toString() to it[1] }
                } else decoded
            } else {
                value.entries.associate { (key, inner) -> decodeString(key.toString()).toString() to decode(inner) }
            }
        }
        else -> value
    }

    private fun decodeString(text: String): Any? {
        if (!text.startsWith("~") || text.length < 2) return text
        val rest = text.substring(2)
        return when (text[1]) {
            ':', 'u', '$' -> rest
            '~', '^', '`' -> text.substring(1)
            'i', 'n' -> rest.toIntOrNull() ?: rest
            'd' -> rest.toDoubleOrNull() ?: rest
            '?' -> rest == "t"
            '_' -> null
            else -> rest
        }
    }

    /** The event a message stands for, if the app cares about it. */
    fun event(text: String, fileID: String): Event? {
        @Suppress("UNCHECKED_CAST")
        val message = runCatching { decode(parsePlainJson(text.toByteArray())) }.getOrNull() as? Map<String, Any?> ?: return null
        val type = message["type"] as? String ?: return null
        val file = message["file-id"] as? String
        if (file != null && file != fileID) return null
        return when (type) {
            "file-change" -> {
                val pages = LinkedHashSet<String>()
                val objects = LinkedHashSet<String>()
                var pagesChanged = false
                for (change in (message["changes"] as? List<*>).orEmpty()) {
                    val map = change as? Map<*, *> ?: continue
                    (map["page-id"] as? String)?.let(pages::add)
                    for (key in listOf("id", "parent-id", "frame-id")) (map[key] as? String)?.let(objects::add)
                    (map["shapes"] as? List<*>)?.filterIsInstance<String>()?.let(objects::addAll)
                    if (map["type"] in setOf("add-page", "mod-page", "del-page", "mov-page")) {
                        pagesChanged = true
                        (map["id"] as? String)?.let(pages::add)
                    }
                }
                Event.FileChange((message["revn"] as? Number)?.toInt(), pages, objects, pagesChanged, message["profile-id"] as? String)
            }
            "join-file", "presence" -> {
                val session = message["session-id"] as? String ?: return null
                val profile = message["profile-id"] as? String ?: return null
                Event.Present(session, profile)
            }
            "leave-file", "disconnect" -> (message["session-id"] as? String)?.let(Event::Left)
            "pointer-update" -> {
                val session = message["session-id"] as? String ?: return null
                val profile = message["profile-id"] as? String ?: return null
                val page = message["page-id"] as? String ?: return null
                val position = message["position"] as? Map<*, *> ?: return null
                val x = (position["x"] as? Number)?.toDouble() ?: return null
                val y = (position["y"] as? Number)?.toDouble() ?: return null
                Event.Pointer(session, profile, page, x, y)
            }
            "file-restored" -> Event.Restored
            "file-deleted" -> Event.Deleted
            else -> null
        }
    }
}

/**
 * The file's events, from a socket opened for them and subscribed to the file; the flow ends
 * (with an error) when the socket closes, and closing the flow closes the socket. A
 * `keepalive` every 30 seconds keeps proxies from closing a quiet socket.
 */
fun PenpotClient.notifications(fileID: String): Flow<PenpotNotifications.Event> = callbackFlow {
    val request = Request.Builder().url(PenpotNotifications.socketURL(baseURL)).build()
    val socket = webSocket(request, object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send(PenpotNotifications.encode(keywords = mapOf("type" to "subscribe-file"), uuids = mapOf("file-id" to fileID)))
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            PenpotNotifications.event(text, fileID)?.let { trySend(it) }
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            close(PenpotError.Server(code, reason))
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            close(t)
        }
    })
    val keepalive = launch {
        while (true) {
            delay(30_000)
            socket.send(PenpotNotifications.encode(keywords = mapOf("type" to "keepalive")))
        }
    }
    awaitClose {
        keepalive.cancel()
        socket.close(1001, null)
    }
}

/**
 * What a page fetched again says about a change (the iOS app's `LiveFile.read`): its summary,
 * the boards holding the shapes the change named, whether a named shape is gone, and each
 * board's content fingerprint, to tell which boards changed since the page was last read.
 */
class LivePage(val summary: PenpotPageSummary, val fingerprints: Map<String, String>, val touched: Set<String>, val lostShapes: Boolean) {
    companion object {
        fun read(summary: PenpotPageSummary, objects: Map<String, JSON>, pageID: String, named: Set<String>): LivePage {
            val boardIDs = summary.boards.map { it.id }.toSet()
            val touched = HashSet<String>()
            var lost = false
            for (id in named) {
                if (id !in objects) {
                    // A page id, or a shape that is gone.
                    if (id != pageID) lost = true
                    continue
                }
                var current = id
                var steps = 0
                while (steps < 200) {
                    if (current in boardIDs) {
                        touched += current
                        break
                    }
                    val parent = objects[current]?.get("parentId") as? String ?: break
                    if (parent == current) break
                    current = parent
                    steps += 1
                }
            }
            return LivePage(summary, fingerprints(boardIDs, objects), touched, lost)
        }

        /** A hash of each board's shapes, as their JSON with sorted keys. */
        fun fingerprints(boards: Collection<String>, objects: Map<String, JSON>): Map<String, String> = boards.associateWith { board ->
            val digest = MessageDigest.getInstance("SHA-256")
            val stack = ArrayDeque(listOf(board))
            val seen = HashSet<String>()
            while (stack.isNotEmpty()) {
                val id = stack.removeLast()
                if (!seen.add(id)) continue
                val shape = objects[id] ?: continue
                digest.update(canonical(shape).toByteArray())
                (shape["shapes"] as? List<*>)?.filterIsInstance<String>()?.let(stack::addAll)
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }

        private fun canonical(value: Any?): String = when (value) {
            is Map<*, *> -> value.entries.sortedBy { it.key.toString() }.joinToString(",", "{", "}") { "${it.key}:${canonical(it.value)}" }
            is List<*> -> value.joinToString(",", "[", "]") { canonical(it) }
            else -> value.toString()
        }
    }
}
