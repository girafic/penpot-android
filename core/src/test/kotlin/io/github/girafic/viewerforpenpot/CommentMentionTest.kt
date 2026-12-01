package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.model.CommentFilterMode
import io.github.girafic.viewerforpenpot.model.CommentFilters
import io.github.girafic.viewerforpenpot.model.CommentMention
import io.github.girafic.viewerforpenpot.model.CommentThread
import io.github.girafic.viewerforpenpot.net.PenpotJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ported from the iOS app's `CommentMentionTests`: `@[Fullname](profile-uuid)` and the filters. */
class CommentMentionTest {
    private val uuid1 = "11111111-1111-1111-1111-111111111111"
    private val uuid2 = "22222222-2222-2222-2222-222222222222"

    @Test
    fun extractIDsDedupesInOrder() {
        assertEquals(listOf(uuid1, uuid2), CommentMention.extractIDs("Hi @[Ann Lee]($uuid1), ping @[Bo]($uuid2) and again @[Ann Lee]($uuid1)"))
    }

    // A token whose id is no UUID is literal text, not a mention.
    @Test
    fun nonUUIDTokenStaysLiteral() {
        val content = "see @[docs](https://example.com) please"
        assertEquals(emptyList(), CommentMention.extractIDs(content))
        assertEquals(content, CommentMention.displayText(content))
    }

    @Test
    fun serializeRoundTripsThroughDisplayRepresentation() {
        val original = "Hi @[Ann Lee]($uuid1), ping @[Bo]($uuid2)!"
        val (text, mentions) = CommentMention.displayRepresentation(original)
        assertEquals("Hi @Ann Lee, ping @Bo!", text)
        assertEquals(listOf(CommentMention.Pick("Ann Lee", uuid1), CommentMention.Pick("Bo", uuid2)), mentions)
        assertEquals(original, CommentMention.serialize(text, mentions))
    }

    // Longest names first, so "@Ann Lee" isn't half-eaten by a pick named "@Ann".
    @Test
    fun serializePrefersLongestName() {
        val picks = listOf(CommentMention.Pick("Ann", uuid1), CommentMention.Pick("Ann Lee", uuid2))
        assertEquals("cc @[Ann Lee]($uuid2) and @[Ann]($uuid1)", CommentMention.serialize("cc @Ann Lee and @Ann", picks))
    }

    // Picks whose @Name was deleted from the text don't come back on send.
    @Test
    fun serializeDropsRemovedMentions() {
        assertEquals("no mentions left", CommentMention.serialize("no mentions left", listOf(CommentMention.Pick("Ann", uuid1))))
    }

    private fun thread(json: String) = PenpotJson.decodeFromString(CommentThread.serializer(), json)

    @Test
    fun filtersMatchWebSemantics() {
        val all = listOf(
            thread("""{"id": "t1", "participants": ["$uuid1"], "isResolved": false}"""),
            thread("""{"id": "t2", "mentions": ["$uuid1"], "isResolved": false}"""),
            thread("""{"id": "t3", "participants": ["$uuid2"], "isResolved": false}"""),
            thread("""{"id": "t4", "isResolved": true}"""),
        )
        assertEquals(listOf("t1", "t2", "t3"), CommentFilters().apply(all, uuid1).map { it.id })
        assertEquals(4, CommentFilters(showResolved = true).apply(all, uuid1).size)
        val yours = CommentFilters(CommentFilterMode.Yours)
        assertEquals(listOf("t1"), yours.apply(all, uuid1).map { it.id })
        // Without a profile id, "yours" matches nothing rather than everything.
        assertTrue(yours.apply(all, null).isEmpty())
        assertEquals(listOf("t2"), CommentFilters(CommentFilterMode.Mentions).apply(all, uuid1).map { it.id })
    }

    // Payloads without `participants` fall back to the owner for "yours".
    @Test
    fun yoursFallsBackToOwner() {
        val owned = thread("""{"id": "t1", "ownerId": "$uuid1"}""")
        val filters = CommentFilters(CommentFilterMode.Yours, showResolved = true)
        assertEquals(1, filters.apply(listOf(owned), uuid1).size)
        assertTrue(filters.apply(listOf(owned), uuid2).isEmpty())
    }

    @Test
    fun malformedParticipantsDecodeDefensively() {
        val decoded = thread("""{"id": "t1", "participants": {"weird": true}, "mentions": 7}""")
        assertEquals("t1", decoded.id)
        assertNull(decoded.participants)
        assertNull(decoded.mentions)
    }
}
