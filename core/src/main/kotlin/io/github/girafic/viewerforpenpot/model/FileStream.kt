package io.github.girafic.viewerforpenpot.model

import io.github.girafic.viewerforpenpot.net.PenpotJson
import io.github.girafic.viewerforpenpot.net.int
import io.github.girafic.viewerforpenpot.net.string
import io.github.girafic.viewerforpenpot.net.strings
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromStream
import java.io.InputStream

/**
 * `get-file` read as it streams in. A design system's file is hundreds of MB of JSON
 * (Carbon: 217 MB, 121,000 shapes): read as one string and one JSON tree it outgrew the
 * app's heap many times over, and opening Carbon ended in an `OutOfMemoryError`. Here one
 * shape is a JSON tree at a time and one page is shapes at a time; each page is kept as
 * what the outline, the search and the library need of it ([PageEntry.Digest]). The
 * library's parts stay JSON ([FileData.raw]) and the rest is skipped unread.
 *
 * A page that arrives as a pointer (`[fragment-id, {…}]`) fails the read: servers inline
 * pages for a client that declares no features, so the caller then reads the file whole
 * ([PenpotFile.decode]), which resolves pointers.
 */
object FileStream {
    @OptIn(ExperimentalSerializationApi::class)
    fun decode(stream: InputStream): PenpotFile = PenpotJson.decodeFromStream(FileReader, stream)

    /**
     * One page's JSON (`get-page`, a fragment's page, a page kept offline), its shapes read
     * one at a time: a design system's page runs to tens of MB (Carbon's largest: 45 MB).
     * Throws `IllegalArgumentException` for what is no page.
     */
    @OptIn(ExperimentalSerializationApi::class)
    fun page(json: ByteArray): PenpotPage =
        PenpotJson.decodeFromStream(PageOnlyReader, json.inputStream()) ?: throw IllegalArgumentException("Not a page")

    /** The parts of `data` the library is read from ([FileAssets.of]). */
    private val libraryKeys = listOf("components", "colors", "typographies", "media", "tokensLib")

    private val element = JsonElement.serializer()

    /**
     * Reads an object's fields as they come: [nested] reads the field it has a reader for,
     * every other known field is kept as JSON. Fields [descriptor] doesn't name are skipped.
     */
    private inline fun Decoder.readFields(
        descriptor: SerialDescriptor,
        nested: CompositeDecoder.(name: String, index: Int) -> Boolean,
    ): JsonObject {
        val fields = LinkedHashMap<String, JsonElement>()
        val composite = beginStructure(descriptor)
        while (true) {
            val index = composite.decodeElementIndex(descriptor)
            if (index == CompositeDecoder.DECODE_DONE) break
            val name = descriptor.getElementName(index)
            if (!composite.nested(name, index)) fields[name] = composite.decodeSerializableElement(descriptor, index, element)
        }
        composite.endStructure(descriptor)
        return JsonObject(fields)
    }

    /** A JSON object's entries in order: each value read by [reader], then handed to [entry]. */
    private inline fun <T> Decoder.readEntries(
        descriptor: SerialDescriptor,
        reader: (key: String) -> DeserializationStrategy<T>,
        entry: (key: String, value: T) -> Unit,
    ) {
        val composite = beginStructure(descriptor)
        while (true) {
            val keyIndex = composite.decodeElementIndex(descriptor)
            if (keyIndex == CompositeDecoder.DECODE_DONE) break
            val key = composite.decodeStringElement(descriptor, keyIndex)
            entry(key, composite.decodeSerializableElement(descriptor, composite.decodeElementIndex(descriptor), reader(key)))
        }
        composite.endStructure(descriptor)
    }

    private object FileReader : DeserializationStrategy<PenpotFile> {
        override val descriptor = buildClassSerialDescriptor("GetFile") {
            for (name in listOf("id", "name", "projectId", "revn")) element(name, element.descriptor)
            element("data", DataReader.descriptor)
        }

        override fun deserialize(decoder: Decoder): PenpotFile {
            var data: FileData? = null
            val json = decoder.readFields(descriptor) { name, index ->
                if (name == "data") data = decodeSerializableElement(descriptor, index, DataReader)
                name == "data"
            }
            return PenpotFile(
                id = json.string("id") ?: throw IllegalArgumentException("get-file without an id"),
                name = json.string("name") ?: "",
                projectId = json.string("projectId"),
                revn = json.int("revn"),
                data = data,
            )
        }
    }

    private object DataReader : DeserializationStrategy<FileData> {
        override val descriptor = buildClassSerialDescriptor("FileData") {
            element("pages", element.descriptor)
            element("pagesIndex", PagesIndexReader.descriptor)
            for (key in libraryKeys) element(key, element.descriptor)
        }

        override fun deserialize(decoder: Decoder): FileData {
            var pagesIndex: Map<String, PageEntry>? = null
            val json = decoder.readFields(descriptor) { name, index ->
                if (name == "pagesIndex") pagesIndex = decodeSerializableElement(descriptor, index, PagesIndexReader)
                name == "pagesIndex"
            }
            return FileData(
                pagesIndex = pagesIndex,
                pages = json.strings("pages"),
                raw = JsonObject(json.filterKeys { it in libraryKeys }),
            )
        }
    }

    private object PagesIndexReader : DeserializationStrategy<Map<String, PageEntry>> {
        override val descriptor = MapSerializer(String.serializer(), element).descriptor
        override fun deserialize(decoder: Decoder): Map<String, PageEntry> {
            val pages = LinkedHashMap<String, PageEntry>()
            decoder.readEntries(descriptor, { PageReader(it) }) { id, page -> pages[id] = page }
            return pages
        }
    }

    private val pageDescriptor = buildClassSerialDescriptor("Page") {
        for (name in listOf("id", "name", "options", "flows", "background", "type")) element(name, element.descriptor)
        element("objects", ShapesReader.descriptor)
    }

    /** A page's fields: its shapes, and the rest as JSON. */
    private fun Decoder.readPage(descriptor: SerialDescriptor): Pair<JsonObject, Map<String, Shape>?> {
        var objects: Map<String, Shape>? = null
        val json = readFields(descriptor) { name, index ->
            if (name == "objects") objects = decodeSerializableElement(descriptor, index, ShapesReader)
            name == "objects"
        }
        return json to objects
    }

    private object PageOnlyReader : DeserializationStrategy<PenpotPage?> {
        override val descriptor = pageDescriptor
        override fun deserialize(decoder: Decoder): PenpotPage? {
            val (json, shapes) = decoder.readPage(descriptor)
            return shapes?.let { PenpotPage.of(json, it) }
        }
    }

    /** One page of `pagesIndex`, digested as soon as its shapes are read. */
    private class PageReader(private val pageID: String) : DeserializationStrategy<PageEntry> {
        override val descriptor = pageDescriptor

        override fun deserialize(decoder: Decoder): PageEntry {
            val (json, shapes) = decoder.readPage(descriptor)
            if (shapes == null) {
                // No page: a pointer object, defensively, as PageEntry.decode reads it.
                val id = json.string("id")
                return if (json.string("type") == "pointer" && id != null) PageEntry.Pointer(id) else PageEntry.Unrecognized
            }
            return PageEntry.Digest.of(pageID, PenpotPage.of(json, shapes))
        }
    }

    /** A page's `objects`: each shape is a JSON tree only until it is decoded. */
    private object ShapesReader : DeserializationStrategy<Map<String, Shape>> {
        override val descriptor = MapSerializer(String.serializer(), element).descriptor

        override fun deserialize(decoder: Decoder): Map<String, Shape> {
            val shapes = LinkedHashMap<String, Shape>()
            decoder.readEntries(descriptor, { ShapeReader }) { id, shape -> if (shape != null) shapes[id] = shape }
            return shapes
        }
    }

    private object ShapeReader : DeserializationStrategy<Shape?> {
        override val descriptor = element.descriptor
        override fun deserialize(decoder: Decoder): Shape? = (element.deserialize(decoder) as? JsonObject)?.let(Shape::decode)
    }
}
