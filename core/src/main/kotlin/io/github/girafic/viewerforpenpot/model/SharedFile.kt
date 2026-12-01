package io.github.girafic.viewerforpenpot.model

import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.net.PenpotJson
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * What a share link opens (the iOS app's `SharedFile`): Penpot's view-only bundle
 * (`get-view-only-bundle` with the link's `share-id`), the one call Penpot answers for a share
 * link without a session. `get-page`, `get-font-variants` and the comment commands take a
 * `share-id` too, but only signed in. So the pages and the team's fonts come from here, and a
 * client made with it ([io.github.girafic.viewerforpenpot.net.PenpotClient.shared]) hands them
 * to the player and the renderer.
 *
 * The server leaves out every page the link doesn't share (`permissions.pages`) and trims the
 * linked libraries to what those pages use.
 */
class SharedFile(bundle: ByteArray, val shareID: String) {
    val fileID: String
    val name: String
    val teamID: String?

    /** The file's `revn`, keying the renders as for an account's file. */
    val revision: Int?

    /** The team's own fonts, as `get-font-variants` lists them. */
    val fonts: List<FontVariant>

    /** Page id → fragment id of the pages that came as pointers (`get-file-fragment`). */
    val pointerPages: Map<String, String>

    /** The shared pages in the file's order, also the pointer pages not fetched yet. */
    private val pageOrder: List<String>
    private val json = HashMap<String, ByteArray>()
    private val names = HashMap<String, String>()

    init {
        val root = runCatching { PenpotJson.parseToJsonElement(bundle.toString(Charsets.UTF_8)) }.getOrNull() as? JsonObject
        val file = root?.get("file") as? JsonObject
        val id = (file?.get("id") as? JsonPrimitive)?.contentOrNull
        if (file == null || id == null) throw PenpotError.InvalidResponse
        val data = file["data"] as? JsonObject
        val index = data?.get("pagesIndex") as? JsonObject ?: JsonObject(emptyMap())
        // `data.pages` is the authored order; the index alone has none.
        val order = (data?.get("pages") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: index.keys.sorted()

        val pointers = LinkedHashMap<String, String>()
        for (pageID in order) {
            when (val entry = index[pageID]) {
                is JsonObject -> if (entry["objects"] != null) {
                    json[pageID] = entry.toString().toByteArray()
                    names[pageID] = entry.string("name").orEmpty()
                } else if (entry.string("type") == "pointer") {
                    // Defensively, a pointer as `{"type": "pointer", "id": …}`.
                    entry.string("id")?.let { pointers[pageID] = it }
                }
                // A pointer: `[fragment-id, {meta}]`.
                is JsonArray -> (entry.firstOrNull() as? JsonPrimitive)?.contentOrNull?.let { pointers[pageID] = it }
                else -> Unit
            }
        }

        fileID = id
        name = file.string("name").orEmpty()
        teamID = file.string("teamId") ?: (root["project"] as? JsonObject)?.string("teamId")
        revision = (file["revn"] as? JsonPrimitive)?.intOrNull
        fonts = (root["fonts"] as? JsonArray)?.let { list ->
            runCatching { PenpotJson.decodeFromJsonElement(ListSerializer(FontVariant.serializer()), list) }.getOrNull()
        }.orEmpty()
        pointerPages = pointers
        pageOrder = order.filter { it in json || it in pointers }
    }

    /** The pages there is something of to show, in the file's order: id and name. */
    val pages: List<Pair<String, String>>
        get() = pageOrder.filter { it in json }.map { it to names[it].orEmpty() }

    /** A page as `get-page` sends it, if the link shares it and it is here. */
    fun pageJSON(pageID: String): ByteArray? = json[pageID]

    /** A pointer page, fetched: its JSON as `get-page` sends it. Pages the bundle had no pointer for stay out. */
    fun resolve(pageID: String, page: JsonObject) {
        if (pageID !in pointerPages) return
        json[pageID] = page.toString().toByteArray()
        names[pageID] = page.string("name").orEmpty()
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
}
