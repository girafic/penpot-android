package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.model.CommentMention
import io.github.girafic.viewerforpenpot.model.FileSnapshot
import io.github.girafic.viewerforpenpot.model.PenpotDate
import io.github.girafic.viewerforpenpot.model.SnapshotGroup
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class SmallModelsTest {
    private val ann = "5f1c6c1e-3d1b-4a59-9a1e-2b1f8f0c8a11"
    private val bob = "6a2d7d2f-4e2c-4b6a-8b2f-3c2a9a1d9b22"

    @Test
    fun mentionsAreExtractedOnceInOrderAndOnlyWithUUIDs() {
        val content = "Hi @[Bob]($bob) and @[Ann]($ann), @[Bob]($bob)! @[Nobody](not-a-uuid)"
        assertEquals(listOf(bob, ann), CommentMention.extractIDs(content))
        assertEquals("Hi @Bob and @Ann, @Bob! @[Nobody](not-a-uuid)", CommentMention.displayText(content))
    }

    // Penpot's ladder skips weeks: 26 days ago is "26 days", never "3 weeks".
    @Test
    fun relativeDatesFollowPenpotsLadder() {
        val now = Instant.parse("2026-12-01T12:00:00Z")
        assertEquals(PenpotDate.Relative(-26, PenpotDate.Unit.DAY), PenpotDate.relative(now.minusSeconds(26 * 86_400), now))
        assertEquals(PenpotDate.Relative(-2, PenpotDate.Unit.MONTH), PenpotDate.relative(now.minusSeconds(61 * 86_400), now))
        // A few seconds ahead is the server's clock, not the future.
        assertEquals(PenpotDate.Relative(-5, PenpotDate.Unit.SECOND), PenpotDate.relative(now.plusSeconds(5), now))
        assertEquals(PenpotDate.Relative(3, PenpotDate.Unit.DAY), PenpotDate.relative(now.plusSeconds(3 * 86_400), now))
    }

    @Test
    fun datesParseWithAndWithoutFractions() {
        assertEquals(Instant.parse("2026-06-26T11:46:32.296501Z"), PenpotDate.parse("2026-06-26T11:46:32.296501Z"))
        assertEquals(Instant.parse("2026-06-26T11:46:32Z"), PenpotDate.parse("2026-06-26T11:46:32Z"))
        assertEquals(Instant.MIN, PenpotDate.sortKey("yesterday"))
    }

    // Versions one by one, autosaves bundled per day, newest first.
    @Test
    fun snapshotsGroupLikeTheWebHistory() {
        val snapshots = listOf(
            FileSnapshot("a1", createdAt = "2026-11-30T08:00:00Z", createdBy = "system"),
            FileSnapshot("v1", label = "Release", createdAt = "2026-11-30T10:00:00Z", createdBy = "user"),
            FileSnapshot("a2", createdAt = "2026-11-30T09:00:00Z", createdBy = "system"),
            FileSnapshot("a3", createdAt = "2026-11-29T09:00:00Z", createdBy = "system"),
        )
        val groups = SnapshotGroup.build(snapshots, ZoneOffset.UTC)
        assertEquals(3, groups.size)
        assertIs<SnapshotGroup.Version>(groups[0])
        assertEquals(listOf("a2", "a1"), assertIs<SnapshotGroup.Autosaves>(groups[1]).items.map { it.id })
        assertEquals(listOf("a3"), assertIs<SnapshotGroup.Autosaves>(groups[2]).items.map { it.id })
    }
}
