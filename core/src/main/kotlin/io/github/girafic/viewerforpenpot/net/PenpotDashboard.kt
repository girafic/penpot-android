package io.github.girafic.viewerforpenpot.net

import io.github.girafic.viewerforpenpot.model.BuiltinTemplate
import io.github.girafic.viewerforpenpot.model.DeletedFile
import io.github.girafic.viewerforpenpot.model.FileListItem
import io.github.girafic.viewerforpenpot.model.FileStats
import io.github.girafic.viewerforpenpot.model.FontVariant
import io.github.girafic.viewerforpenpot.model.PenpotDate
import io.github.girafic.viewerforpenpot.model.Project
import io.github.girafic.viewerforpenpot.model.Team
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.builtins.serializer
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

// The team dashboard's commands. Params kebab-case, responses camelCase.

/** Every font variant of a team (`get-font-variants`). */
suspend fun PenpotClient.fontVariants(teamID: String): List<FontVariant> =
    // A share link's come with its bundle: Penpot lists them only to a session.
    shared?.fonts ?: query("get-font-variants", mapOf("team-id" to teamID), ListSerializer(FontVariant.serializer()))

/** The team's shared libraries (`get-team-shared-files`). */
suspend fun PenpotClient.sharedLibraries(teamID: String): List<FileListItem> =
    query("get-team-shared-files", mapOf("team-id" to teamID), ListSerializer(FileListItem.serializer()))

/**
 * Whether a file exists and isn't deleted, whoever may read it (`get-file-info`, no session
 * needed, Penpot ≥ 2.2): what tells a file one has no access to from one that is gone, as
 * Penpot's own "no permission" page asks.
 */
suspend fun PenpotClient.fileExists(id: String): Boolean {
    val info = queryJson("get-file-info", mapOf("id" to id)) as? JsonObject ?: return false
    return info["deletedAt"].let { it == null || it is JsonNull }
}

/**
 * Asks the owner of the file's team to invite the profile (`create-team-access-request`,
 * Penpot ≥ 2.2), as the view mode does (`is-viewer`). A second request within a day is a 400
 * `request-already-sent`.
 */
suspend fun PenpotClient.requestAccess(fileID: String) {
    mutationJson("create-team-access-request", mapOf("file-id" to fileID, "is-viewer" to true))
}

/** Whether a file links a shared library (`has-file-libraries`; a POST: no `get-` name). */
suspend fun PenpotClient.hasFileLibraries(fileID: String): Boolean =
    mutation("has-file-libraries", mapOf("file-id" to fileID), Boolean.serializer())

/** A file's counts (`get-file-stats`, Penpot ≥ 2.17); older servers: an unknown-command 404. */
suspend fun PenpotClient.fileStats(fileID: String): FileStats =
    query("get-file-stats", mapOf("id" to fileID), FileStats.serializer())

/** One project (`get-project`): the team of a file opened from a link without one. */
suspend fun PenpotClient.project(id: String): Project = query("get-project", mapOf("id" to id), Project.serializer())

/**
 * Up to 10 recently modified files of each project of the team (`get-team-recent-files`),
 * newest first (the server's order isn't guaranteed).
 */
suspend fun PenpotClient.recentFiles(teamID: String): List<FileListItem> =
    query("get-team-recent-files", mapOf("team-id" to teamID), ListSerializer(FileListItem.serializer()))
        .sortedByDescending { PenpotDate.sortKey(it.modifiedAt) }

/**
 * Sets the team's avatar (`update-team-photo`, multipart `team-id` + `file` with a real
 * image type). Admin or owner only; a violation is a 404, never a 403.
 */
suspend fun PenpotClient.updateTeamPhoto(teamID: String, data: ByteArray, mimeType: String, filename: String): Team {
    val body = MultipartBody.Builder().setType(MultipartBody.FORM)
        .addFormDataPart("team-id", teamID)
        .addFormDataPart("file", filename, data.toRequestBody(mimeType.toMediaType()))
        .build()
    val request = Request.Builder().url(commandURL("update-team-photo")).post(body).header("Accept", "application/json").build()
    return PenpotJson.decodeFromString(Team.serializer(), PenpotClient.checked(send(request)).toString(Charsets.UTF_8))
}

/**
 * Searches a team's files by name (`search-files`, a POST: a GET is a 405). The term is
 * capped at 250 characters; rows carry no `teamId` and come in creation order.
 */
suspend fun PenpotClient.searchFiles(teamID: String, term: String): List<FileListItem> =
    mutation("search-files", mapOf("team-id" to teamID, "search-term" to term.take(250)), ListSerializer(FileListItem.serializer()))

/** Publishes or unpublishes a file as a shared library (`set-file-shared`). */
suspend fun PenpotClient.setFileShared(id: String, isShared: Boolean) =
    mutate("set-file-shared", mapOf("id" to id, "is-shared" to isShared))

/** Penpot's starter templates (`get-builtin-templates`, ≥ 1.19): an id and a name each. */
suspend fun PenpotClient.builtinTemplates(): List<BuiltinTemplate> =
    query("get-builtin-templates", serializer = ListSerializer(BuiltinTemplate.serializer()))

/** Imports a template into a project (`clone-template`, an SSE stream). */
suspend fun PenpotClient.cloneTemplate(templateID: String, projectID: String) =
    sseMutation("clone-template", mapOf("template-id" to templateID, "project-id" to projectID))

/** Pins or unpins a project for the profile (`update-project-pin`). */
suspend fun PenpotClient.setProjectPinned(teamID: String, projectID: String, isPinned: Boolean) =
    mutate("update-project-pin", mapOf("team-id" to teamID, "id" to projectID, "is-pinned" to isPinned))

// Create and delete. 2.19 rejects a client `id` on create-file/-project/-team.

suspend fun PenpotClient.createTeam(name: String): Team = mutation("create-team", mapOf("name" to name), Team.serializer())

/** Owner only; the server refuses the default team. */
suspend fun PenpotClient.deleteTeam(id: String) = mutate("delete-team", mapOf("id" to id))

suspend fun PenpotClient.createProject(teamID: String, name: String): Project =
    mutation("create-project", mapOf("team-id" to teamID, "name" to name), Project.serializer())

/** Fails for the default "Drafts" project. */
suspend fun PenpotClient.deleteProject(id: String) = mutate("delete-project", mapOf("id" to id))

/** An empty file with a default page; the server builds the data. */
suspend fun PenpotClient.createFile(projectID: String, name: String): FileListItem =
    mutation("create-file", mapOf("project-id" to projectID, "name" to name), FileListItem.serializer())

suspend fun PenpotClient.deleteFile(id: String) = mutate("delete-file", mapOf("id" to id))

suspend fun PenpotClient.deleteFontVariant(teamID: String, id: String) =
    mutate("delete-font-variant", mapOf("team-id" to teamID, "id" to id))

/** A whole family and its variants; [fontID] is the `fontId`. */
suspend fun PenpotClient.deleteFont(teamID: String, fontID: String) =
    mutate("delete-font", mapOf("team-id" to teamID, "id" to fontID))

// Recently deleted.

/** Files still recoverable, those of deleted projects too (`get-team-deleted-files`, ≥ 2.12). */
suspend fun PenpotClient.deletedFiles(teamID: String): List<DeletedFile> =
    query("get-team-deleted-files", mapOf("team-id" to teamID), ListSerializer(DeletedFile.serializer()))

/** Undeletes files and their projects (`restore-deleted-team-files`, ≥ 2.13). */
suspend fun PenpotClient.restoreDeletedFiles(teamID: String, ids: List<String>) =
    sseMutation("restore-deleted-team-files", mapOf("team-id" to teamID, "ids" to ids))

/** Deletes files for good, at once (`permanently-delete-team-files`, ≥ 2.13). */
suspend fun PenpotClient.permanentlyDeleteFiles(teamID: String, ids: List<String>) =
    sseMutation("permanently-delete-team-files", mapOf("team-id" to teamID, "ids" to ids))

// Rename, duplicate, move.

/** The server refuses the default team. */
suspend fun PenpotClient.renameTeam(id: String, name: String) = mutate("update-team", mapOf("id" to id, "name" to name))

suspend fun PenpotClient.renameProject(id: String, name: String) = mutate("rename-project", mapOf("id" to id, "name" to name))

suspend fun PenpotClient.renameFile(id: String, name: String) = mutate("rename-file", mapOf("id" to id, "name" to name))

/** Into the same project; without [name] the server makes one up. */
suspend fun PenpotClient.duplicateFile(id: String, name: String? = null): FileListItem =
    mutation("duplicate-file", buildMap { put("file-id", id); if (name != null) put("name", name) }, FileListItem.serializer())

suspend fun PenpotClient.duplicateProject(id: String, name: String? = null): Project =
    mutation("duplicate-project", buildMap { put("project-id", id); if (name != null) put("name", name) }, Project.serializer())

/** Into another project, possibly of another team (`move-files`). */
suspend fun PenpotClient.moveFiles(ids: List<String>, toProjectID: String) =
    mutate("move-files", mapOf("ids" to ids, "project-id" to toProjectID))

suspend fun PenpotClient.moveProject(id: String, toTeamID: String) =
    mutate("move-project", mapOf("project-id" to id, "team-id" to toTeamID))
