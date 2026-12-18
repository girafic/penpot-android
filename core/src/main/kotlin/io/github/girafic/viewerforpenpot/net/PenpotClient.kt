package io.github.girafic.viewerforpenpot.net

import io.github.girafic.viewerforpenpot.model.Comment
import io.github.girafic.viewerforpenpot.model.CommentMention
import io.github.girafic.viewerforpenpot.model.CommentThread
import io.github.girafic.viewerforpenpot.model.DemoProfile
import io.github.girafic.viewerforpenpot.model.FileFragment
import io.github.girafic.viewerforpenpot.model.FileListItem
import io.github.girafic.viewerforpenpot.model.FileOutline
import io.github.girafic.viewerforpenpot.model.FileStream
import io.github.girafic.viewerforpenpot.model.PenpotDate
import io.github.girafic.viewerforpenpot.model.PenpotFile
import io.github.girafic.viewerforpenpot.model.PenpotPage
import io.github.girafic.viewerforpenpot.model.PenpotPageSummary
import io.github.girafic.viewerforpenpot.model.Point
import io.github.girafic.viewerforpenpot.model.Profile
import io.github.girafic.viewerforpenpot.model.ProfilesResponse
import io.github.girafic.viewerforpenpot.model.Project
import io.github.girafic.viewerforpenpot.model.SharedFile
import io.github.girafic.viewerforpenpot.offline.OfflineStore
import io.github.girafic.viewerforpenpot.model.Team
import io.github.girafic.viewerforpenpot.model.TeamMember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** A response read whole: status, headers that matter, body. */
class RawResponse(val status: Int, val body: ByteArray, val etag: String?) {
    val text: String get() = body.toString(Charsets.UTF_8)
}

/**
 * Thin client over Penpot's RPC HTTP API (`{server}/api/rpc/command/<command>`).
 *
 * Query commands (`get-*`) go as GET with their params in the query string; anything else
 * must be a POST with a JSON body, or the server answers 405. Params are **kebab-case**
 * (`file-id`), responses camelCase. The session is the `auth-token` cookie Penpot sets on
 * `login-with-password`, carried by the [OkHttpClient]'s cookie jar.
 */
class PenpotClient(
    val baseURL: HttpUrl,
    private val http: OkHttpClient,
    /** Identifies the app to the server (`x-client`): 2.17 can refuse RPCs without one. */
    private val clientHeader: String = "penpot-android/0",
    /**
     * What a share link opens ([sharedFile]): its pages and fonts come from here, since Penpot
     * serves a share link's `get-page` and `get-font-variants` only to a session.
     */
    val shared: SharedFile? = null,
    /** Files kept offline: their pages answer where the server can't ([pageJSON]). */
    private val offline: OfflineStore? = null,
    /** Whether the device has a network at all; without one, kept pages answer at once. */
    private val isOnline: () -> Boolean = { true },
) {
    fun commandURL(command: String): HttpUrl =
        baseURL.newBuilder().addPathSegments("api/rpc/command").addPathSegment(command).build()

    // MARK: Transport

    /** A GET query command. Param keys go verbatim (kebab-case). */
    suspend fun <T> query(command: String, params: Map<String, String> = emptyMap(), serializer: KSerializer<T>): T =
        decode(serializer, checked(send(queryRequest(command, params))))

    /** A query command's body as it came (2xx), for JSON the models don't decode. */
    suspend fun rawQuery(command: String, params: Map<String, String> = emptyMap()): ByteArray =
        checked(send(queryRequest(command, params)))

    suspend fun queryJson(command: String, params: Map<String, String> = emptyMap()): JsonElement =
        parse(rawQuery(command, params))

    /** A POST mutation command with a JSON body. Param keys are kebab-case. */
    suspend fun <T> mutation(command: String, params: Map<String, Any?> = emptyMap(), serializer: KSerializer<T>): T =
        decode(serializer, checked(send(postRequest(command, params))))

    /** A mutation whose answer doesn't matter (mark-as-read returns an empty body). */
    suspend fun mutate(command: String, params: Map<String, Any?> = emptyMap()) {
        checked(send(postRequest(command, params)))
    }

    suspend fun mutationJson(command: String, params: Map<String, Any?> = emptyMap()): JsonElement =
        parse(checked(send(postRequest(command, params))))

    fun queryRequest(command: String, params: Map<String, String>): Request {
        val url = commandURL(command).newBuilder().apply {
            params.forEach { (key, value) -> addQueryParameter(key, value) }
        }.build()
        return Request.Builder().url(url).get().header("Accept", "application/json").build()
    }

    fun postRequest(command: String, params: Map<String, Any?>, accept: String = "application/json"): Request {
        val body = jsonOf(params).toString().toRequestBody(JSON_MEDIA)
        return Request.Builder().url(commandURL(command)).post(body).header("Accept", accept).build()
    }

    /**
     * Sends [request], retrying once on a transient failure. Penpot sits behind Cloudflare
     * over HTTP/2: an idle pooled connection the edge closed can be reused before the client
     * notices, and in that race the request never reached the server. A brief timeout is
     * treated the same way.
     */
    suspend fun send(request: Request): RawResponse = send(request, http)

    /** As [send], waiting up to [seconds] for the answer: the exporter renders for minutes. */
    suspend fun sendSlow(request: Request, seconds: Long): RawResponse =
        send(request, http.newBuilder().readTimeout(seconds, java.util.concurrent.TimeUnit.SECONDS).build())

    private suspend fun send(request: Request, client: OkHttpClient): RawResponse {
        val identified = identified(request)
        return try {
            client.newCall(identified).awaitRaw()
        } catch (error: IOException) {
            if (!isRetriable(error)) throw error
            client.newCall(identified).awaitRaw()
        }
    }

    /**
     * Without the retry: non-idempotent uploads (binfile import), where a retry after a
     * timeout could duplicate the server's work.
     */
    suspend fun sendNoRetry(request: Request): RawResponse = execute(identified(request))

    /** As [sendNoRetry], waiting up to [seconds] for the answer (a large import). */
    suspend fun sendNoRetry(request: Request, seconds: Long): RawResponse =
        http.newBuilder().readTimeout(seconds, java.util.concurrent.TimeUnit.SECONDS).build().newCall(identified(request)).awaitRaw()

    private fun identified(request: Request) = request.newBuilder().header("x-client", clientHeader).build()

    /**
     * A resource a page links to (an image, a font) with its content type, the session's
     * cookie along: "Copy all code" puts it inside as a data URI. Null where it can't be loaded.
     */
    suspend fun resource(url: String): Pair<String, ByteArray>? {
        val httpUrl = url.toHttpUrlOrNull() ?: return null
        return runInterruptible(Dispatchers.IO) {
            http.newCall(identified(Request.Builder().url(httpUrl).get().build())).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val type = response.header("Content-Type")?.substringBefore(";")?.trim()?.ifEmpty { null }
                (type ?: "application/octet-stream") to response.body.bytes()
            }
        }
    }

    /** A websocket on the server, with the session's cookie ([notifications]). */
    fun webSocket(request: Request, listener: okhttp3.WebSocketListener): okhttp3.WebSocket = http.newWebSocket(identified(request), listener)

    private suspend fun execute(request: Request): RawResponse = http.newCall(request).awaitRaw()

    private fun isRetriable(error: IOException): Boolean =
        error is SocketTimeoutException || error.message?.let { message ->
            RETRIABLE_MESSAGES.any { message.contains(it, ignoreCase = true) }
        } == true

    // MARK: Server-sent events

    /**
     * A POST whose answer is a server-sent-events stream (commands declared
     * `::sse/stream? true`, `restore-deleted-team-files`). The payloads are transit and
     * aren't read: the call succeeds when the stream ends with `end`, fails on `error`.
     */
    suspend fun sseMutation(command: String, params: Map<String, Any?>) {
        val response = send(postRequest(command, params, accept = "text/event-stream"))
        checkedStream(response)
        val events = response.text.lines().filter { it.startsWith("event:") }.map { it.removePrefix("event:").trim() }
        if ("end" !in events || "error" in events) throw PenpotError.Server(response.status, response.text)
    }

    /**
     * An SSE command's `end` payload: `export-binfile` ends with the URL of the file it built.
     * Penpot transit-encodes payloads, so the raw `data:` string comes back.
     */
    suspend fun sseResult(command: String, params: Map<String, Any?>): String {
        val response = send(postRequest(command, params, accept = "text/event-stream"))
        checkedStream(response)
        return sseEndPayload(response.text) ?: throw PenpotError.Server(response.status, response.text)
    }

    private fun checkedStream(response: RawResponse) {
        when (response.status) {
            in 200..299 -> {}
            401 -> throw PenpotError.Unauthorized
            403 -> throw PenpotError.Forbidden
            else -> throw PenpotError.Server(response.status, response.text)
        }
    }

    // MARK: Auth

    suspend fun login(email: String, password: String): Profile =
        mutation("login-with-password", mapOf("email" to email, "password" to password), Profile.serializer())

    /** Cloudflare-challenged for apps on the SaaS (403): validate sessions with [teams]. */
    suspend fun profile(): Profile = query("get-profile", serializer = Profile.serializer())

    /** A throwaway demo account, only where the server has the `demo-users` flag. */
    suspend fun createDemoProfile(): DemoProfile = mutation("create-demo-profile", serializer = DemoProfile.serializer())

    suspend fun logout() {
        runCatching { mutate("logout") }
    }

    /**
     * Ends the session [token] belongs to. The cookie goes in by hand: the account may not be
     * the active one, whose cookie the jar holds.
     */
    suspend fun logout(token: String) {
        val request = postRequest("logout", emptyMap()).newBuilder()
            .header("Cookie", "$COOKIE_NAME=$token")
            .build()
        runCatching { sendNoRetry(request) }
    }

    // MARK: Teams, projects, files

    suspend fun teams(): List<Team> = query("get-teams", serializer = ListSerializer(Team.serializer()))

    suspend fun teamMembers(teamID: String): List<TeamMember> =
        query("get-team-members", mapOf("team-id" to teamID), ListSerializer(TeamMember.serializer()))

    suspend fun projects(teamID: String): List<Project> =
        query("get-projects", mapOf("team-id" to teamID), ListSerializer(Project.serializer()))

    suspend fun projectFiles(projectID: String): List<FileListItem> =
        query("get-project-files", mapOf("project-id" to projectID), ListSerializer(FileListItem.serializer()))

    sealed interface FileOutlineResult {
        /** The cached outline whose ETag was sent is still current. */
        data object NotModified : FileOutlineResult
        class Loaded(val file: PenpotFile, val etag: String?) : FileOutlineResult {
            val outline: FileOutline get() = file.outline
        }
    }

    /**
     * The file with every `pagesIndex` pointer resolved, from `get-file`.
     *
     * `get-file` sends the whole file: tens of MB and up to a minute for a design system, of
     * which the grid needs a few KB. With the ETag of a cached outline an unchanged file
     * (same revn, vern and permissions) answers 304 in milliseconds.
     *
     * Deliberately sends **no** `features`: the server then inlines pointer-map and
     * objects-map data. Declaring features makes pages arrive as pointers and the server
     * demand every team feature; the pointer handling is defense in depth.
     *
     * The answer is read as it streams in ([FileStream]), off the main thread: read whole,
     * a design system's file outgrew the app's heap. Should the stream hold something it
     * can't read (a pointer page), the file is fetched again and read whole.
     */
    suspend fun fileOutline(id: String, ifNoneMatch: String? = null): FileOutlineResult {
        val request = identified(queryRequest("get-file", mapOf("id" to id)).newBuilder()
            .apply { if (ifNoneMatch != null) header("If-None-Match", ifNoneMatch) }
            .build())
        val response = try {
            http.newCall(request).awaitResponse()
        } catch (error: IOException) {
            if (!isRetriable(error)) throw error
            http.newCall(request).awaitResponse()
        }
        var etag = response.header("ETag")
        val streamed = response.use {
            when (it.code) {
                304 -> return FileOutlineResult.NotModified
                in 200..299 -> runInterruptible(Dispatchers.IO) {
                    try {
                        FileStream.decode(it.body.byteStream())
                    } catch (error: IllegalArgumentException) {
                        null
                    }
                }
                else -> {
                    checked(RawResponse(it.code, it.body.bytes(), etag))
                    null
                }
            }
        }
        var file = streamed ?: run {
            val whole = send(request.newBuilder().removeHeader("If-None-Match").build())
            etag = whole.etag
            val body = checked(whole)
            withContext(Dispatchers.Default) {
                val json = parse(body) as? JsonObject ?: throw PenpotError.InvalidResponse
                try {
                    PenpotFile.decode(json)
                } catch (error: IllegalArgumentException) {
                    throw PenpotError.Decoding(error)
                }
            }
        }
        val pointers = file.unresolvedPointerPages
        if (pointers.isNotEmpty()) file = file.resolvingPointerPages(resolvePages(file.id, pointers))
        return FileOutlineResult.Loaded(file, etag)
    }

    /**
     * A query command's body written to [destination] as it streams in, not held in memory (a
     * design system's version runs to hundreds of MB). An answer outside 2xx is read and
     * mapped like [rawQuery]'s.
     */
    suspend fun download(command: String, params: Map<String, String>, destination: File) {
        val request = identified(queryRequest(command, params))
        val response = try {
            http.newCall(request).awaitResponse()
        } catch (error: IOException) {
            if (!isRetriable(error)) throw error
            http.newCall(request).awaitResponse()
        }
        response.use {
            if (it.code !in 200..299) {
                checked(RawResponse(it.code, it.body.bytes(), null))
                return
            }
            runInterruptible(Dispatchers.IO) {
                destination.outputStream().use { out -> it.body.byteStream().copyTo(out, 1 shl 16) }
            }
        }
    }

    /**
     * One page's raw `get-page` JSON (objects resolved), for the renderer. A share link's from
     * its bundle. A file kept offline ([OfflineStore]) answers from its copy when that is at
     * [revision], the file's revision the caller shows, or when the server can't be reached.
     */
    suspend fun pageJSON(fileID: String, pageID: String, revision: Int? = null): ByteArray {
        shared?.let { return it.pageJSON(pageID) ?: throw PenpotError.Server(404, null) }
        val server = baseURL.toString().trimEnd('/')
        if (offline != null) {
            if (revision != null) offline.page(server, fileID, pageID, revision)?.let { return it }
            if (!isOnline()) offline.page(server, fileID, pageID, null)?.let { return it }
        }
        return try {
            rawQuery("get-page", mapOf("file-id" to fileID, "page-id" to pageID))
        } catch (failure: IOException) {
            if (!OfflineStore.isConnectivityError(failure)) throw failure
            offline?.page(server, fileID, pageID, null) ?: throw failure
        }
    }

    /**
     * The file's first page alone (`get-page` without a page id): a fraction of a second
     * where `get-file` takes many, so the grid shows something while the file loads.
     */
    suspend fun firstPage(fileID: String): PenpotPageSummary {
        val page = decodePage(rawQuery("get-page", mapOf("file-id" to fileID)))
        val id = page.id ?: throw PenpotError.InvalidResponse
        return PenpotPageSummary.of(id, page)
    }

    /** One fragment (`get-file-fragment`; immutable: a modified pointer gets a new fragment). */
    suspend fun fileFragment(fileID: String, fragmentID: String): PenpotPage =
        FileFragment.page(queryJson("get-file-fragment", mapOf("file-id" to fileID, "fragment-id" to fragmentID)))
            ?: throw PenpotError.InvalidResponse

    /** A single resolved page (`get-page`): the server dereferences everything here. */
    suspend fun page(fileID: String, pageID: String, revision: Int? = null): PenpotPage = decodePage(pageJSON(fileID, pageID, revision))

    private fun decodePage(json: ByteArray): PenpotPage = try {
        FileStream.page(json)
    } catch (error: IllegalArgumentException) {
        throw PenpotError.Decoding(error)
    }

    /** Fragment → `get-page` → drop that page: one bad fragment must not blank the file. */
    private suspend fun resolvePages(fileID: String, pointers: Map<String, String>): Map<String, PenpotPage> =
        coroutineScope {
            pointers.map { (pageID, fragmentID) ->
                async {
                    val page = runCatching { fileFragment(fileID, fragmentID) }.getOrNull()
                        ?: runCatching { page(fileID, pageID) }.getOrNull()
                    page?.let { pageID to it }
                }
            }.awaitAll().filterNotNull().toMap()
        }

    /** Every object thumbnail of the file by Penpot's key, `<file>/<page>/<id>/<tag>`. */
    suspend fun objectThumbnailKeys(fileID: String): Map<String, String> =
        query("get-file-object-thumbnails", mapOf("file-id" to fileID), MapSerializer(String.serializer(), String.serializer()))

    /** Board id → thumbnail media id. */
    suspend fun objectThumbnails(fileID: String): Map<String, String> = frameThumbnails(objectThumbnailKeys(fileID))

    // MARK: Comments

    suspend fun commentThreads(fileID: String): List<CommentThread> =
        query("get-comment-threads", mapOf("file-id" to fileID), ListSerializer(CommentThread.serializer()))

    suspend fun comments(threadID: String): List<Comment> =
        query("get-comments", mapOf("thread-id" to threadID), ListSerializer(Comment.serializer()))

    /**
     * Threads of a team with comments the user hasn't read. The only team-wide query:
     * `get-comment-threads` documents a `team-id` but ignores it.
     */
    suspend fun unreadCommentThreads(teamID: String): List<CommentThread> =
        query("get-unread-comment-threads", mapOf("team-id" to teamID), ListSerializer(CommentThread.serializer()))

    /**
     * Unread threads of every team, newest first. One team failing is tolerated; all of them
     * failing rethrows, so an outage never reads as "nothing unread".
     */
    suspend fun unreadCommentThreads(teams: List<Team>): List<CommentThread> {
        if (teams.isEmpty()) return emptyList()
        val results = coroutineScope {
            teams.map { team -> async { runCatching { unreadCommentThreads(team.id) } } }.awaitAll()
        }
        val succeeded = results.mapNotNull { it.getOrNull() }
        if (succeeded.isEmpty()) throw results.first().exceptionOrNull()!!
        return succeeded.flatten().sortedByDescending { PenpotDate.sortKey(it.modifiedAt ?: it.createdAt) }
    }

    suspend fun markThreadsRead(ids: List<String>) {
        if (ids.isNotEmpty()) mutate("mark-all-threads-as-read", mapOf("threads" to ids))
    }

    suspend fun commentProfiles(fileID: String): Map<String, Profile> =
        ProfilesResponse.byID(queryJson("get-profiles-for-file-comments", mapOf("file-id" to fileID)))

    suspend fun createCommentThread(fileID: String, pageID: String, frameID: String, position: Point, content: String): CommentThread =
        commentMutation(
            "create-comment-thread",
            mapOf(
                "file-id" to fileID, "page-id" to pageID, "frame-id" to frameID,
                "position" to mapOf("x" to position.x, "y" to position.y), "content" to content,
            ),
            content, CommentThread.serializer(),
        )

    suspend fun createComment(threadID: String, content: String): Comment =
        commentMutation("create-comment", mapOf("thread-id" to threadID, "content" to content), content, Comment.serializer())

    /**
     * A comment mutation with the `mentions` param (profile ids from the content's
     * `@[Name](id)` markup, as the web client derives them) so the server notifies them.
     * Servers before 2.7 reject the unknown key: a 400 with mentions is retried once
     * without; the markup still round-trips, only the notification is lost.
     */
    private suspend fun <T> commentMutation(command: String, params: Map<String, Any?>, content: String, serializer: KSerializer<T>): T {
        val mentions = CommentMention.extractIDs(content)
        if (mentions.isEmpty()) return mutation(command, params, serializer)
        return try {
            mutation(command, params + ("mentions" to mentions), serializer)
        } catch (error: PenpotError.Server) {
            if (error.status != 400) throw error
            mutation(command, params, serializer)
        }
    }

    /** Moves a thread's pin. */
    suspend fun updateThreadPosition(id: String, frameID: String, position: Point) = mutate(
        "update-comment-thread-position",
        mapOf("id" to id, "frame-id" to frameID, "position" to mapOf("x" to position.x, "y" to position.y)),
    )

    suspend fun setThreadResolved(id: String, isResolved: Boolean) =
        mutate("update-comment-thread", mapOf("id" to id, "is-resolved" to isResolved))

    suspend fun markThreadRead(id: String) = mutate("update-comment-thread-status", mapOf("id" to id))

    /** Mentions are derived anew from the new content, as the web client does. */
    suspend fun updateComment(id: String, content: String) {
        commentMutation("update-comment", mapOf("id" to id, "content" to content), content, JsonElementOrNull)
    }

    /** Deleting a thread's first comment removes the whole thread. */
    suspend fun deleteComment(id: String) = mutate("delete-comment", mapOf("id" to id))

    suspend fun deleteCommentThread(id: String) = mutate("delete-comment-thread", mapOf("id" to id))

    // MARK: Decoding

    private fun <T> decode(serializer: KSerializer<T>, body: ByteArray): T = try {
        PenpotJson.decodeFromString(serializer, (if (body.isEmpty()) NULL_BODY else body).toString(Charsets.UTF_8))
    } catch (error: IllegalArgumentException) {
        throw PenpotError.Decoding(error)
    }

    private fun parse(body: ByteArray): JsonElement = try {
        if (body.isEmpty()) JsonNull else PenpotJson.parseToJsonElement(body.toString(Charsets.UTF_8))
    } catch (error: IllegalArgumentException) {
        throw PenpotError.Decoding(error)
    }

    companion object {
        const val COOKIE_NAME = "auth-token"
        private val JSON_MEDIA = "application/json".toMediaType()
        private val NULL_BODY = "null".toByteArray()
        private val RETRIABLE_MESSAGES = listOf("unexpected end of stream", "connection reset", "stream was reset", "broken pipe")

        fun of(
            server: String,
            http: OkHttpClient,
            clientHeader: String = "penpot-android/0",
            offline: OfflineStore? = null,
            isOnline: () -> Boolean = { true },
        ): PenpotClient =
            PenpotClient(server.toHttpUrlOrNull() ?: throw PenpotError.InvalidUrl, http, clientHeader, offline = offline, isOnline = isOnline)

        /**
         * The RPC status handling: a 2xx body, anything else a [PenpotError]. A 403 with a
         * JSON `code` is a real answer (`registration-disabled`); only body-less or HTML
         * 403s are Cloudflare's challenge, which must never log anyone out.
         */
        fun checked(response: RawResponse): ByteArray = when (response.status) {
            in 200..299 -> response.body
            401 -> throw PenpotError.Unauthorized
            403 -> if (PenpotError.errorCode(response.text) != null) {
                throw PenpotError.Server(403, response.text)
            } else {
                throw PenpotError.Forbidden
            }
            else -> throw PenpotError.Server(response.status, response.text)
        }

        /**
         * The `data:` payload of the stream's closing `end` event, or null when it carried an
         * `error` event or never ended.
         */
        fun sseEndPayload(body: String): String? {
            var event: String? = null
            val data = mutableListOf<String>()
            var payload: String? = null
            var sawError = false
            fun commit() {
                if (event == "error") sawError = true
                if (event == "end" && data.isNotEmpty()) payload = data.joinToString("\n")
                event = null
                data.clear()
            }
            for (line in body.split("\n")) {
                when {
                    line.isEmpty() -> commit()
                    line.startsWith("event:") -> event = line.removePrefix("event:").trim()
                    line.startsWith("data:") -> data += line.removePrefix("data:").trim()
                }
            }
            commit()
            return if (sawError) null else payload
        }

        /**
         * The download URL in an `export-binfile` payload: an absolute URL, transit-wrapped
         * (`["~#'","https://…"]`), so it is found rather than decoded; a relative
         * `/assets/by-id/…` path resolves against the server.
         */
        fun assetURL(payload: String, baseURL: HttpUrl): HttpUrl? {
            Regex("""https?://[^\s"'\]\\]+""").find(payload)?.let { return it.value.toHttpUrlOrNull() }
            Regex("""/assets/by-id/[^\s"'\]\\]+""").find(payload)?.let { return baseURL.resolve(it.value) }
            return null
        }

        /**
         * Object thumbnails are keyed `<file-id>/<page-id>/<frame-id>/frame`: re-keyed by the
         * bare frame id (unique within a file). An older bare-id key works too.
         */
        fun frameThumbnails(raw: Map<String, String>): Map<String, String> {
            val byFrame = HashMap<String, String>()
            for ((key, mediaID) in raw) {
                val parts = key.split('/').filter { it.isNotEmpty() }
                when {
                    parts.size == 1 -> byFrame[key] = mediaID
                    parts.size >= 2 && parts.last() == "frame" -> byFrame[parts[parts.size - 2]] = mediaID
                }
            }
            return byFrame
        }

        /** Component thumbnails (tag `component`) by the id of the component's main copy. */
        fun componentThumbnails(raw: Map<String, String>): Map<String, String> {
            val byShape = HashMap<String, String>()
            for ((key, mediaID) in raw) {
                val parts = key.split('/').filter { it.isNotEmpty() }
                if (parts.size >= 2 && parts.last() == "component") byShape[parts[parts.size - 2]] = mediaID
            }
            return byShape
        }
    }
}

/** Any JSON at all, or none: for mutations whose answer isn't read. */
internal val JsonElementOrNull: KSerializer<JsonElement?> = JsonElement.serializer().nullable

/**
 * OkHttp's callback as a suspending call, cancelled with its coroutine. The body is read
 * in the callback, on OkHttp's thread: read after resuming, it would be read on the
 * caller's (the main) thread, which Android refuses for a stream still arriving.
 */
/** The response as soon as its headers are in; its body is the caller's to read and close. */
suspend fun Call.awaitResponse(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { runCatching { cancel() } }
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) {
            continuation.resume(response) { _, value, _ -> value.close() }
        }

        override fun onFailure(call: Call, e: IOException) {
            continuation.resumeWithException(e)
        }
    })
}

suspend fun Call.awaitRaw(): RawResponse = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { runCatching { cancel() } }
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) {
            val raw = try {
                response.use { RawResponse(it.code, it.body.bytes(), it.header("ETag")) }
            } catch (error: IOException) {
                continuation.resumeWithException(error)
                return
            }
            continuation.resume(raw)
        }

        override fun onFailure(call: Call, e: IOException) {
            continuation.resumeWithException(e)
        }
    })
}
