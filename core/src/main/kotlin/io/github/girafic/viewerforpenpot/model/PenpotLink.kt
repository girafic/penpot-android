package io.github.girafic.viewerforpenpot.model

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URI

/**
 * A link into Penpot, as the web app, its "Copy link" and its emails make them (the iOS
 * app's `PenpotLink`): which server, and there which team, file, page, boards, comment or
 * view.
 *
 * Penpot routed by hash until 2.19 (`/#/workspace?team-id=…`, emails still do) and by query
 * string since (`/?screen=workspace&team-id=…`); Penpot 1 put ids in the path
 * (`/#/workspace/<project-id>/<file-id>?page-id=…`, `/#/view/<file-id>?…`). All of them read
 * the same here. Routes: `app.main.ui.routes` (`legacy-routes` for the hash ones); `board-id`
 * comes from "Copy link" with boards selected (`copy-link-to-clipboard`, one per board),
 * `comment-id` from the comment emails (`format-comment-url`).
 */
data class PenpotLink(
    /** The Penpot instance: scheme, host, port and any path it is served under, without a trailing slash. */
    val server: String,
    val destination: Destination,
    val teamID: String? = null,
    val projectID: String? = null,
    val fileID: String? = null,
    val pageID: String? = null,
    /** Boards "Copy link" selected; root boards or nested ones. */
    val boardIDs: List<String> = emptyList(),
    val commentID: String? = null,
    /**
     * The view mode's board: its frame id (≥ 1.19.2), or its index in the view mode's frame
     * list ([PenpotPage.viewerFrameIDs]).
     */
    val frameID: String? = null,
    val index: Int? = null,
    /** A share link's id: the view mode a share link opens, for people outside the team too. */
    val shareID: String? = null,
    /** The link as it came, to hand to a browser. */
    val url: String,
) {
    sealed interface Destination {
        /** The editor: a file, maybe a page, boards or a comment in it. */
        data object Workspace : Destination

        /** The view mode, with the section it opens in. */
        data class Viewer(val section: Section) : Destination

        /** The dashboard: a team, maybe a project. */
        data object Dashboard : Destination
    }

    enum class Section(val raw: String) {
        Interactions("interactions"), Comments("comments"), Inspect("inspect");

        companion object {
            fun of(raw: String?) = entries.firstOrNull { it.raw == raw }
        }
    }

    /** The server as people write it, for messages. */
    val serverLabel: String
        get() {
            val url = server.toHttpUrlOrNull() ?: return server
            return if (url.port != HttpUrl.defaultPort(url.scheme)) "${url.host}:${url.port}" else url.host
        }

    /**
     * The link as the app takes it ([ofAppURL]), for other apps and shortcuts: the Penpot link
     * goes in whole, its own `&`, `=` and `#` encoded so the query keeps them.
     */
    val appURL: String get() = "$APP_SCHEME://open?url=${encodeAll(url)}"

    companion object {
        const val APP_SCHEME = "viewerforpenpot"

        /** A Penpot link, or null when [url] leads nowhere the app can go. */
        fun of(url: String): PenpotLink? {
            val parsed = url.toHttpUrlOrNull() ?: return null
            if (parsed.host.isEmpty()) return null

            // The route and its parameters: in the fragment (`#/workspace?…`), or in the query
            // with `screen` naming the route.
            val path: List<String>
            val items: List<Pair<String, String?>>
            val fragment = parsed.encodedFragment
            val screen = parsed.queryParameter("screen")
            if (fragment != null && fragment.startsWith("/")) {
                val routePath = fragment.substringBefore('?')
                path = routePath.split('/').filter { it.isNotEmpty() }.map(::percentDecode)
                items = if ('?' in fragment) queryItems(fragment.substringAfter('?')) else emptyList()
            } else if (screen != null) {
                path = screen.split("-", limit = 2)
                items = (0 until parsed.querySize).map { parsed.queryParameterName(it) to parsed.queryParameterValue(it) }
            } else {
                return null
            }

            fun value(name: String): String? = items.lastOrNull { it.first == name }?.second?.takeIf { it.isNotEmpty() }

            var team: String? = null
            var project: String? = null
            var file: String? = null
            var page: String? = null
            var index: Int? = null
            val destination: Destination
            when (path.firstOrNull()) {
                "workspace" -> {
                    destination = Destination.Workspace
                    // Penpot 1: /workspace/<project-id>/<file-id>
                    if (path.size >= 3) {
                        project = path[1]
                        file = path[2]
                    }
                }
                "view", "viewer" -> {
                    destination = Destination.Viewer(Section.of(value("section")) ?: Section.Interactions)
                    // Penpot 1: /view/<file-id>[/<page-id>/<index>]
                    if (path.size >= 2) file = path[1]
                    if (path.size >= 4) {
                        page = path[2]
                        index = path[3].toIntOrNull()
                    }
                }
                "dashboard" -> {
                    destination = Destination.Dashboard
                    // Penpot 1: /dashboard/team/<team-id>/projects/<project-id>
                    if (path.size >= 3 && path[1] == "team") team = path[2]
                    if (path.size >= 5 && path[3] == "projects") project = path[4]
                }
                else -> return null
            }
            file = value("file-id") ?: file
            // The editor and the view mode show a file: without one the link leads nowhere.
            if (destination != Destination.Dashboard && file == null) return null

            return PenpotLink(
                server = server(parsed),
                destination = destination,
                teamID = value("team-id") ?: team,
                projectID = value("project-id") ?: project,
                fileID = file,
                pageID = value("page-id") ?: page,
                boardIDs = items.filter { it.first == "board-id" }.mapNotNull { it.second?.takeIf(String::isNotEmpty) },
                commentID = value("comment-id"),
                frameID = value("frame-id"),
                index = value("index")?.toIntOrNull() ?: index,
                shareID = value("share-id"),
                url = url,
            )
        }

        /**
         * The link to a file in Penpot's workspace (the hash route every server takes), what
         * a recent file's launcher shortcut opens.
         */
        fun file(server: String, fileID: String, teamID: String?): PenpotLink? {
            val team = teamID?.let { "team-id=$it&" } ?: ""
            return of("${server.trimEnd('/')}/#/workspace?${team}file-id=$fileID")
        }

        /**
         * A link handed to the app itself: `viewerforpenpot://open?url=<Penpot link>`, as
         * shortcuts and other apps can send it.
         */
        fun ofAppURL(appURL: String): PenpotLink? {
            val uri = runCatching { URI(appURL) }.getOrNull() ?: return null
            if (!uri.scheme.equals(APP_SCHEME, ignoreCase = true)) return null
            val value = queryItems(uri.rawQuery ?: return null).firstOrNull { it.first == "url" }?.second ?: return null
            return of(value)
        }

        /** The first Penpot link in some text: a message, a mail, a pasted line. */
        fun ofText(text: String): PenpotLink? {
            for (match in URL_PATTERN.findAll(text)) {
                of(match.value.trimEnd(*TRAILING_PUNCTUATION))?.let { return it }
            }
            // A bare `design.penpot.app/#/…` has no scheme.
            val trimmed = text.trim()
            if (trimmed.isEmpty() || trimmed.any(Char::isWhitespace)) return null
            return of(if ("://" in trimmed) trimmed else "https://$trimmed")
        }

        /** Everything before the route, without a trailing slash. */
        private fun server(url: HttpUrl): String {
            val host = if (':' in url.host) "[${url.host}]" else url.host
            val port = if (url.port != HttpUrl.defaultPort(url.scheme)) ":${url.port}" else ""
            return "${url.scheme}://$host$port${url.encodedPath.trimEnd('/')}"
        }

        private fun queryItems(query: String): List<Pair<String, String?>> = query.split('&').filter { it.isNotEmpty() }.map { item ->
            val name = percentDecode(item.substringBefore('='))
            name to if ('=' in item) percentDecode(item.substringAfter('=')) else null
        }

        /** `%XX` sequences as UTF-8; a `+` stays a `+`, as in a URL (not a form). */
        private fun percentDecode(text: String): String {
            if ('%' !in text) return text
            val bytes = java.io.ByteArrayOutputStream()
            var i = 0
            while (i < text.length) {
                val char = text[i]
                if (char == '%' && i + 2 < text.length) {
                    val byte = text.substring(i + 1, i + 3).toIntOrNull(16)
                    if (byte != null) {
                        bytes.write(byte)
                        i += 3
                        continue
                    }
                }
                bytes.write(char.toString().toByteArray())
                i += 1
            }
            return bytes.toString(Charsets.UTF_8)
        }

        /** Every byte but ASCII letters and digits as `%XX`. */
        private fun encodeAll(text: String): String = buildString {
            for (byte in text.toByteArray()) {
                val char = (byte.toInt() and 0xFF).toChar()
                if (char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9') append(char) else append("%%%02X".format(byte.toInt() and 0xFF))
            }
        }

        private val URL_PATTERN = Regex("""(?i)\bhttps?://[^\s<>"'`]+""")
        private val TRAILING_PUNCTUATION = charArrayOf('.', ',', ';', ':', '!', '?', ')', ']', '}', '>')
    }
}
