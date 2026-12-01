package io.github.girafic.viewerforpenpot.model

import java.util.UUID

/**
 * Penpot's comment-mention wire format: mentions live *inside* the comment `content` as
 * `@[Fullname](profile-uuid)`, the markup the web client writes and the backend parses. The
 * RPC also takes a `mentions` param with the profile ids, derived from the content.
 */
object CommentMention {
    data class Pick(val name: String, val id: String)

    /** Hard server limit on the *serialized* content length. */
    const val MAX_CONTENT_LENGTH = 750

    // `@[name](id)`: group 1 = display name, group 2 = profile id.
    private val regex = Regex("""@\[([^\]]*)\]\(([^)]*)\)""")

    data class Match(val range: IntRange, val name: String, val id: String)

    private fun isUUID(candidate: String) = runCatching { UUID.fromString(candidate) }.isSuccess &&
        candidate.length == 36

    /** Every well-formed mention in order. Tokens whose id is no UUID stay literal, as on the web. */
    fun matches(content: String): List<Match> = regex.findAll(content).mapNotNull { result ->
        val id = result.groupValues[2]
        if (!isUUID(id)) null else Match(result.range, result.groupValues[1], id)
    }.toList()

    /** The mentioned profile ids, deduped, in order of first appearance: the RPC's `mentions`. */
    fun extractIDs(content: String): List<String> = matches(content).map { it.id }.distinct()

    /** `content` with mention markup reduced to plain `@Name` text. */
    fun displayText(content: String): String {
        val result = StringBuilder()
        var cursor = 0
        for (match in matches(content)) {
            result.append(content, cursor, match.range.first)
            result.append('@').append(match.name)
            cursor = match.range.last + 1
        }
        result.append(content, cursor, content.length)
        return result.toString()
    }
}
