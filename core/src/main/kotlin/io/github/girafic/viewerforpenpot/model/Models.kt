package io.github.girafic.viewerforpenpot.model

import io.github.girafic.viewerforpenpot.net.LenientStringList
import io.github.girafic.viewerforpenpot.net.string
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// Penpot's API models. Every field the server may leave out is nullable, and responses
// decode with unknown keys ignored (`PenpotJson`).

@Serializable
data class Point(val x: Double, val y: Double)

@Serializable
data class Selrect(val x: Double, val y: Double, val width: Double, val height: Double)

/** Credentials of a throwaway demo account (`create-demo-profile`, the `demo-users` flag). */
@Serializable
data class DemoProfile(val email: String, val password: String)

/**
 * A profile. `lang` and `theme` are write-only in Penpot's API: accepted by
 * `update-profile`, never returned, so they usually stay null.
 */
@Serializable
data class Profile(
    val id: String,
    val fullname: String? = null,
    val email: String? = null,
    val photoId: String? = null,
    val theme: String? = null,
    val lang: String? = null,
    val props: JsonObject? = null,
) {
    /** The name to show; null when the profile has neither (the app says "Unknown"). */
    val displayName: String? get() = fullname ?: email
}

/**
 * A member's role. `get-team-members` rows carry `isOwner`/`isAdmin`/`canEdit` booleans the
 * role is derived from; invitations and role changes take these raw values.
 */
enum class TeamRole(val raw: String, val rank: Int) {
    OWNER("owner", 0), ADMIN("admin", 1), EDITOR("editor", 2), VIEWER("viewer", 3);

    companion object {
        /** What invitations and role changes may grant; owner only through a transfer. */
        val assignable = listOf(ADMIN, EDITOR, VIEWER)
        fun of(raw: String?): TeamRole? = entries.firstOrNull { it.raw == raw }
    }
}

/** A team member (`get-team-members`); also how the app recovers its own profile and avatar. */
@Serializable
data class TeamMember(
    val id: String,
    val profileId: String? = null,
    val email: String? = null,
    val fullname: String? = null,
    val photoId: String? = null,
    val isOwner: Boolean? = null,
    val isAdmin: Boolean? = null,
    val canEdit: Boolean? = null,
    val isActive: Boolean? = null,
) {
    val role: TeamRole
        get() = when {
            isOwner == true -> TeamRole.OWNER
            isAdmin == true -> TeamRole.ADMIN
            canEdit == true -> TeamRole.EDITOR
            else -> TeamRole.VIEWER
        }
    val displayName: String? get() = fullname ?: email
}

/** The profile's permissions on a team, inline in `get-teams`. */
@Serializable
data class TeamPermissions(val isOwner: Boolean? = null, val isAdmin: Boolean? = null, val canEdit: Boolean? = null) {
    val isAdminOrOwner: Boolean get() = isOwner == true || isAdmin == true
}

/**
 * A team. The default team is stored as "Default" and shown as the localized "Personal
 * Projects" (Penpot ≥ 2.18; formerly "Your Penpot"): the app decides by [isDefault].
 */
@Serializable
data class Team(
    val id: String,
    val name: String,
    val isDefault: Boolean? = null,
    val photoId: String? = null,
    val permissions: TeamPermissions? = null,
)

/** A pending invitation (`get-team-invitations`), keyed by (team, email). */
@Serializable
data class TeamInvitation(val email: String, val role: String? = null, val expired: Boolean? = null) {
    val teamRole: TeamRole get() = TeamRole.of(role) ?: TeamRole.EDITOR
}

/** `create-team-invitations`: only `total` (invitations created) is stable. */
@Serializable
data class InvitationResult(val total: Int? = null)

@Serializable
data class Project(
    val id: String,
    val name: String,
    val teamId: String? = null,
    /** The team's "Drafts" project (stored as "Drafts"). */
    val isDefault: Boolean? = null,
    /** Per-profile pin state (`get-projects`). */
    val isPinned: Boolean? = null,
    /** Non-deleted files; only in `get-projects`. */
    val count: Int? = null,
    /** Soft-deleted: `get-projects` may list recoverable projects, filter them out. */
    val deletedAt: String? = null,
) {
    val isDefaultProject: Boolean get() = isDefault == true
    val isPinnedFlag: Boolean get() = isPinned == true
    val fileCount: Int get() = count ?: 0
}

/** A starter template (`get-builtin-templates`): only an id and a name. */
@Serializable
data class BuiltinTemplate(val id: String, val name: String) {
    /** Derived as Penpot's dashboard does; not every template has one (`welcome` 404s). */
    fun thumbnailPath(): String = "images/thumbnails/template-$id.jpg"
}

/** A soft-deleted file (`get-team-deleted-files`), recoverable until [willBeDeletedAt]. */
@Serializable
data class DeletedFile(
    val id: String,
    val name: String,
    val projectId: String? = null,
    val modifiedAt: String? = null,
    val willBeDeletedAt: String? = null,
)

/** One installed font variant (`get-font-variants`). */
@Serializable
data class FontVariant(
    val id: String,
    val teamId: String? = null,
    val fontId: String? = null,
    val fontFamily: String,
    val fontWeight: Int? = null,
    val fontStyle: String? = null,
    val variantName: String? = null,
    val createdAt: String? = null,
    val modifiedAt: String? = null,
    /** The font files (media ids at `/assets/by-id/<id>`) the renderer loads. */
    val woff1FileId: String? = null,
    val woff2FileId: String? = null,
    val ttfFileId: String? = null,
    val otfFileId: String? = null,
)

@Serializable
data class FileListItem(
    val id: String,
    val name: String,
    val projectId: String? = null,
    val teamId: String? = null,
    val modifiedAt: String? = null,
    /** Published as a shared library (`get-project-files`, `get-team-shared-files`). */
    val isShared: Boolean? = null,
    /** The file's cover, as on the web dashboard; none when it never made one. */
    val thumbnailId: String? = null,
)

/** A root-level board (frame) of a page. */
@Serializable
data class Board(
    val id: String,
    val pageID: String,
    val name: String,
    val selrect: Selrect,
    /** The icon Penpot's canvas puts before the board's name, if any. */
    val titleIcon: TitleIcon? = null,
    /**
     * Whether Penpot's canvas names the board (`frame-titles*`): every root board but a copy
     * of a component (an instance head that isn't the main one) and a hidden one.
     */
    val showsCanvasTitle: Boolean = true,
) {
    /** Penpot's `frame-title`: only these boards get an icon before their name. */
    @Serializable
    enum class TitleIcon {
        /** The file's thumbnail board (`boards-thumbnail`). */
        thumbnail,
        /** A main component or a variant container (`component`). */
        component;

        companion object {
            fun of(shape: Shape): TitleIcon? = when {
                shape.useForThumbnail == true -> thumbnail
                shape.mainInstance == true || shape.isVariantContainer == true -> component
                else -> null
            }
        }
    }

    companion object {
        const val ROOT_FRAME_ID = "00000000-0000-0000-0000-000000000000"
    }
}

/** A page with its root boards in display order. */
@Serializable
data class PenpotPageSummary(
    val id: String,
    val name: String,
    val boards: List<Board>,
    /**
     * Direct children of the root frame that are no boards (shapes drawn straight on the
     * canvas): Penpot makes no thumbnails for them.
     */
    val canvasObjectCount: Int,
    /** The canvas color: the page's `background`, or Penpot's default (`clr/canvas`). */
    val background: String,
    /** Each root board's position in the view mode's frame list: the view route's `index`. */
    val viewerIndex: Map<String, Int>,
) {
    val hasContent: Boolean get() = boards.isNotEmpty() || canvasObjectCount > 0

    companion object {
        fun of(id: String, page: PenpotPage): PenpotPageSummary {
            val (boards, loose) = rootContent(page, id)
            val rootIDs = boards.map { it.id }.toSet()
            val viewerIndex = LinkedHashMap<String, Int>()
            page.viewerFrameIDs().forEachIndexed { index, frameID ->
                if (frameID in rootIDs) viewerIndex.putIfAbsent(frameID, index)
            }
            return PenpotPageSummary(
                id = id,
                name = page.name ?: "Page",
                boards = boards,
                canvasObjectCount = loose,
                background = page.background ?: page.options?.background ?: PenpotPage.DEFAULT_BACKGROUND,
                viewerIndex = viewerIndex,
            )
        }

        /**
         * A page's direct root-frame children, split into boards and loose canvas objects.
         * Every child is one of the two, so a page with content never looks empty. The root
         * frame is self-parented in real payloads, hence the id check.
         */
        internal fun rootContent(page: PenpotPage, pageID: String): Pair<List<Board>, Int> {
            val boards = mutableListOf<Board>()
            var loose = 0
            for ((objectID, shape) in page.objects) {
                if (objectID == Board.ROOT_FRAME_ID || shape.parentId != Board.ROOT_FRAME_ID) continue
                val selrect = shape.selrect
                if (shape.type == "frame" && selrect != null) {
                    boards += Board(
                        id = objectID, pageID = pageID, name = shape.name ?: "Board", selrect = selrect,
                        titleIcon = Board.TitleIcon.of(shape),
                        showsCanvasTitle = shape.hidden != true && (shape.componentId == null || shape.mainInstance == true),
                    )
                } else {
                    loose += 1
                }
            }
            // Top to bottom, then left to right.
            boards.sortWith(compareBy({ it.selrect.y }, { it.selrect.x }))
            return boards to loose
        }
    }
}

/**
 * A file's pages with their root boards: everything the board grid shows, a few KB even for
 * a design system whose `get-file` is tens of MB. Cached per file with the ETag.
 */
@Serializable
data class FileOutline(
    /** The file's `revn`, keying the board renders. */
    val revision: Int? = null,
    val pages: List<PenpotPageSummary>,
    /** The file's name and project, which a link to the file doesn't carry. */
    val name: String? = null,
    val projectID: String? = null,
    /**
     * The file's library, only in `get-file`. An outline cached before it was kept has none
     * and is loaded anew once.
     */
    val assets: FileAssets? = null,
    /** What of the library the outline keeps ([CURRENT_ASSETS_VERSION]); older ones are loaded anew once. */
    val assetsVersion: Int? = null,
) {
    /** Whether it keeps all the app shows of a file now; otherwise it is loaded anew once. */
    val isCurrent: Boolean get() = assets != null && name != null && assetsVersion == CURRENT_ASSETS_VERSION

    companion object {
        /** 2: components keep their annotation (Inspect shows it). */
        const val CURRENT_ASSETS_VERSION = 2
    }
}

// MARK: Comments

@Serializable
data class CommentThread(
    val id: String,
    val fileId: String? = null,
    val pageId: String? = null,
    val frameId: String? = null,
    val position: Point? = null,
    val content: String? = null,
    val isResolved: Boolean? = null,
    val countComments: Int? = null,
    val countUnreadComments: Int? = null,
    val ownerId: String? = null,
    val seqn: Int? = null,
    val createdAt: String? = null,
    val modifiedAt: String? = null,
    // Joined by the server, so a thread shows outside its file.
    val teamId: String? = null,
    val fileName: String? = null,
    val ownerFullname: String? = null,
    val ownerPhotoId: String? = null,
    /**
     * Everyone who commented: the "Only yours" filter. Stored as transit/pg arrays on the
     * server, less battle-tested in JSON: a surprise there must not sink the thread list.
     */
    @Serializable(with = LenientStringList::class)
    val participants: List<String>? = null,
    /** Everyone mentioned: the "Mentions" filter. */
    @Serializable(with = LenientStringList::class)
    val mentions: List<String>? = null,
) {
    val unreadCount: Int get() = countUnreadComments ?: 0
}

@Serializable
data class Comment(
    val id: String,
    val threadId: String? = null,
    val ownerId: String? = null,
    val content: String? = null,
    val createdAt: String? = null,
    /** Profiles mentioned (Penpot ≥ 2.7). */
    val mentions: List<String>? = null,
)

// MARK: Versions

/**
 * A row of `get-file-snapshots`. Newer servers send every field; 2.7.x only
 * id/label/revn/createdAt/createdBy/profileId.
 */
@Serializable
data class FileSnapshot(
    val id: String,
    val label: String? = null,
    val revn: Int? = null,
    val version: Int? = null,
    val createdAt: String? = null,
    val modifiedAt: String? = null,
    /** `user`, `system` or `admin`: system rows are autosaves and pre-restore backups. */
    val createdBy: String? = null,
    val profileId: String? = null,
    /** The profile holding a lock (Penpot ≥ 2.16). */
    val lockedBy: String? = null,
    /** On system rows: when they expire (listed until then). */
    val deletedAt: String? = null,
) {
    /** A named, permanent version; admin and null count as user. */
    val isUserVersion: Boolean get() = createdBy != "system"
    val sortKey: Instant get() = PenpotDate.sortKey(createdAt)
}

/**
 * The web History sidebar's grouping: user versions one by one, system autosaves bundled per
 * calendar day, newest first; a day's group sits where its newest member is.
 */
sealed interface SnapshotGroup {
    val id: String

    data class Version(val snapshot: FileSnapshot) : SnapshotGroup {
        override val id: String get() = "version-${snapshot.id}"
    }

    data class Autosaves(val day: LocalDate, val items: List<FileSnapshot>) : SnapshotGroup {
        override val id: String get() = "autosaves-$day"
    }

    companion object {
        /** The server's SQL UNION guarantees no order. */
        fun build(snapshots: List<FileSnapshot>, zone: ZoneId = ZoneId.systemDefault()): List<SnapshotGroup> {
            val groups = mutableListOf<SnapshotGroup>()
            val indexByDay = HashMap<LocalDate, Int>()
            for (snapshot in snapshots.sortedByDescending { it.sortKey }) {
                if (snapshot.isUserVersion) {
                    groups += Version(snapshot)
                    continue
                }
                val key = snapshot.sortKey
                val day = if (key == Instant.MIN) LocalDate.MIN else key.atZone(zone).toLocalDate()
                val index = indexByDay[day]
                if (index != null) {
                    val group = groups[index] as Autosaves
                    groups[index] = group.copy(items = group.items + snapshot)
                } else {
                    indexByDay[day] = groups.size
                    groups += Autosaves(day, listOf(snapshot))
                }
            }
            return groups
        }
    }
}

// MARK: Share links

/** A public share link (`create-share-link`, the view bundle's `shareLinks`). */
@Serializable
data class PenpotShareLink(
    val id: String,
    val fileId: String? = null,
    /** Who may comment through the link: `all` or `team`. */
    val whoComment: String? = null,
    /** Who may open Inspect through the link: `all` or `team`. */
    val whoInspect: String? = null,
    val pages: List<String>? = null,
    val ownerId: String? = null,
) {
    val allowsExternalComments: Boolean get() = whoComment == "all"
    val allowsExternalInspect: Boolean get() = whoInspect == "all"
}

/** The slice of `get-view-only-bundle` that lists links: never the whole file's data. */
@Serializable
data class ViewOnlyBundle(val shareLinks: List<PenpotShareLink>? = null, val file: BundleFile? = null) {
    @Serializable
    data class BundleFile(val id: String? = null, val data: BundleFileData? = null)

    @Serializable
    data class BundleFileData(val pages: List<String>? = null)

    val pageIDs: List<String> get() = file?.data?.pages.orEmpty()
}

// MARK: File stats

/** One file's counts (`get-file-stats`, Penpot ≥ 2.17): no page data. */
@Serializable
data class FileStats(
    val pageCount: Int? = null,
    val shapeCounts: ShapeCounts? = null,
    val componentCount: Int? = null,
    val colorCount: Int? = null,
    val typographyCount: Int? = null,
    /** Libraries this file uses. */
    val libraryCount: Int? = null,
    /** Files that use this one as a library. */
    val referencedByCount: Int? = null,
    val revn: Int? = null,
    val updatedAt: String? = null,
) {
    @Serializable
    data class ShapeCounts(val total: Int? = null, val byType: Map<String, Int>? = null)

    /** Types with a nonzero count, most frequent first (ties by type, so the order is stable). */
    val layerTypes: List<Pair<String, Int>>
        get() = shapeCounts?.byType.orEmpty().filter { it.value > 0 }.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .map { it.key to it.value }
}

/**
 * `get-profiles-for-file-comments` returns a list of profiles or a map keyed by profile id
 * (whose values may omit their own id): both become one map.
 */
object ProfilesResponse {
    fun byID(json: JsonElement): Map<String, Profile> {
        val result = LinkedHashMap<String, Profile>()
        fun add(key: String?, value: JsonObject) {
            val id = value.string("id") ?: key ?: return
            result[id] = Profile(id, value.string("fullname"), value.string("email"), value.string("photoId"))
        }
        when (json) {
            is JsonObject -> json.forEach { (key, value) -> (value as? JsonObject)?.let { add(key, it) } }
            is JsonArray -> json.forEach { (it as? JsonObject)?.let { value -> add(null, value) } }
            else -> {}
        }
        return result
    }
}
