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

    /** Display text and the picks that serialize it again: seeds editing a comment. */
    fun displayRepresentation(content: String): Pair<String, List<Pick>> {
        val picks = mutableListOf<Pick>()
        for (match in matches(content)) {
            val pick = Pick(match.name, match.id)
            if (pick !in picks) picks += pick
        }
        return displayText(content) to picks
    }

    /**
     * Composer text back to wire markup: each pick's `@Name` becomes `@[Name](id)`, longest
     * names first so "@Ann Lee" isn't half-eaten by a pick named "@Ann". Two members with
     * the same name are ambiguous; the first pick wins, as on the web.
     */
    fun serialize(display: String, mentions: List<Pick>): String {
        var result = display
        for (pick in mentions.sortedByDescending { it.name.length }) {
            if (pick.name.isEmpty()) continue
            result = result.replace("@${pick.name}", "@[${pick.name}](${pick.id})")
        }
        return result
    }
}

/** Which threads to show: the web viewer's "All / Only yours / Mentions". */
enum class CommentFilterMode { All, Yours, Mentions }

/**
 * Client-side thread filtering with the web client's semantics: resolved threads hidden
 * unless shown; "yours" means the profile took part (the owner where `participants` is
 * missing); "mentions" means it was mentioned. Without a profile id those match nothing.
 */
data class CommentFilters(val mode: CommentFilterMode = CommentFilterMode.All, val showResolved: Boolean = false) {
    /** Narrower than the default: the filter icon is the filled one. */
    val isNarrowing: Boolean get() = mode != CommentFilterMode.All

    fun apply(threads: List<CommentThread>, profileID: String?): List<CommentThread> = threads.filter { thread ->
        if (!showResolved && thread.isResolved == true) return@filter false
        when (mode) {
            CommentFilterMode.All -> true
            CommentFilterMode.Yours -> profileID != null &&
                (thread.participants?.contains(profileID) ?: (thread.ownerId == profileID))
            CommentFilterMode.Mentions -> profileID != null && thread.mentions?.contains(profileID) == true
        }
    }
}
