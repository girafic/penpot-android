package io.github.girafic.viewerforpenpot.net

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.nullable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * The shared JSON configuration for Penpot's responses.
 *
 * Responses are **camelCase** (`pagesIndex`, `parentId`), matching the property names, so
 * no naming strategy: responses also hold maps keyed by UUIDs that must stay verbatim.
 * Request params are kebab-case (`file-id`), see [PenpotClient].
 */
val PenpotJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
    isLenient = true
    encodeDefaults = true
}

// Lenient readers for the shapes Penpot's JSON takes: a field of an unexpected type reads as
// missing, never as a failure of the whole response (the iOS app's `try?` per field).

fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
fun JsonObject.array(key: String): JsonArray? = this[key] as? JsonArray
fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
fun JsonObject.double(key: String): Double? = (this[key] as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull
fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.takeUnless { it.isString }
    ?.let { it.intOrNull ?: it.doubleOrNull?.toInt() }
fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.takeUnless { it.isString }
    ?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }
fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull
fun JsonObject.strings(key: String): List<String>? = array(key)?.let { list ->
    if (list.all { (it as? JsonPrimitive)?.isString == true }) list.map { (it as JsonPrimitive).content } else null
}

/** A primitive's text whatever its kind (a number as written), null for null and containers. */
val JsonElement.text: String? get() = (this as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull

/** Request params → JSON: strings, numbers, booleans, lists and maps, nested. */
fun jsonOf(value: Any?): JsonElement = when (value) {
    null -> JsonNull
    is JsonElement -> value
    is String -> JsonPrimitive(value)
    is Number -> JsonPrimitive(value)
    is Boolean -> JsonPrimitive(value)
    is Map<*, *> -> JsonObject(value.entries.associate { (k, v) -> k.toString() to jsonOf(v) })
    is Iterable<*> -> JsonArray(value.map(::jsonOf))
    is Array<*> -> JsonArray(value.map(::jsonOf))
    else -> error("Not a JSON value: ${value::class}")
}

/** A list of strings that reads as null when the server sends anything else. */
@OptIn(ExperimentalSerializationApi::class)
object LenientStringList : KSerializer<List<String>?> {
    private val delegate = ListSerializer(String.serializer())
    override val descriptor: SerialDescriptor = delegate.descriptor.nullable

    override fun deserialize(decoder: Decoder): List<String>? {
        val element = (decoder as? JsonDecoder)?.decodeJsonElement()
            ?: return runCatching { delegate.deserialize(decoder) }.getOrNull()
        val array = element as? JsonArray ?: return null
        return if (array.all { (it as? JsonPrimitive)?.isString == true }) array.map { (it as JsonPrimitive).content } else null
    }

    override fun serialize(encoder: Encoder, value: List<String>?) {
        if (value == null) encoder.encodeNull() else delegate.serialize(encoder, value)
    }
}
