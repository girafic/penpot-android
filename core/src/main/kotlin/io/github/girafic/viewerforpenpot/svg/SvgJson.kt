package io.github.girafic.viewerforpenpot.svg

import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.doubleOrNull
import java.math.BigDecimal
import java.util.Locale

/**
 * Penpot's page JSON as plain Kotlin values, the way the iOS renderer reads
 * `JSONSerialization`'s output: maps, lists, strings, doubles, booleans and null. The
 * renderer reads far more of each shape than the app's models decode.
 */
typealias JSON = Map<String, Any?>

private val parser = Json { isLenient = true }

/**
 * A JSON document (bytes) as plain values. An object is read as it streams in, its
 * `objects` (a page's shapes) one shape at a time, each a JSON tree only until it is plain:
 * a design system's page runs to tens of MB (Carbon's largest: 45 MB), and the whole page
 * as a string and a tree on top of the plain values outgrew the app's heap. Anything else
 * (an array at the top) is read whole.
 */
@OptIn(ExperimentalSerializationApi::class)
fun parsePlainJson(bytes: ByteArray): Any? = try {
    parser.decodeFromStream(PlainObjectReader(streamed = setOf("objects")), bytes.inputStream())
} catch (error: IllegalArgumentException) {
    parser.parseToJsonElement(bytes.toString(Charsets.UTF_8)).toPlain()
}

/** An object's entries as plain values; those under [streamed] keys read entry by entry too. */
private class PlainObjectReader(private val streamed: Set<String>) : DeserializationStrategy<Map<String, Any?>> {
    override val descriptor = MapSerializer(String.serializer(), JsonElement.serializer()).descriptor

    override fun deserialize(decoder: Decoder): Map<String, Any?> {
        val map = LinkedHashMap<String, Any?>()
        val composite = decoder.beginStructure(descriptor)
        while (true) {
            val keyIndex = composite.decodeElementIndex(descriptor)
            if (keyIndex == CompositeDecoder.DECODE_DONE) break
            val key = composite.decodeStringElement(descriptor, keyIndex)
            val valueIndex = composite.decodeElementIndex(descriptor)
            map[key] = if (key in streamed) {
                composite.decodeSerializableElement(descriptor, valueIndex, PlainObjectReader(emptySet()))
            } else {
                composite.decodeSerializableElement(descriptor, valueIndex, JsonElement.serializer()).toPlain()
            }
        }
        composite.endStructure(descriptor)
        return map
    }
}

fun JsonElement.toPlain(): Any? = when (this) {
    JsonNull -> null
    is JsonObject -> LinkedHashMap<String, Any?>(size).also { map -> forEach { (key, value) -> map[key] = value.toPlain() } }
    is JsonArray -> map { it.toPlain() }
    is JsonPrimitive -> when {
        isString -> content
        booleanOrNull != null -> booleanOrNull
        else -> doubleOrNull
    }
}

fun JSON.string(key: String): String? = this[key] as? String

/** A number, or a numeric string (Penpot stores some numbers as text). */
fun JSON.number(key: String): Double? = when (val value = this[key]) {
    is Double -> value
    is Number -> value.toDouble()
    is String -> value.toDoubleOrNull()
    else -> null
}

@Suppress("UNCHECKED_CAST")
fun JSON.obj(key: String): JSON? = this[key] as? JSON

fun JSON.array(key: String): List<Any?>? = this[key] as? List<Any?>

@Suppress("UNCHECKED_CAST")
fun JSON.objects(key: String): List<JSON> = array(key)?.mapNotNull { it as? JSON }.orEmpty()

fun JSON.strings(key: String): List<String> = array(key)?.mapNotNull { it as? String }.orEmpty()

fun JSON.flag(key: String): Boolean = this[key] as? Boolean ?: false

// Formatting, exactly as the iOS writer formats.

/** A number as SVG wants it: at most 4 decimals, no trailing zeros, never NaN. */
fun num(value: Double): String {
    if (!value.isFinite()) return "0"
    if (value == Math.rint(value) && kotlin.math.abs(value) < 1e15) return value.toLong().toString()
    var text = String.format(Locale.ROOT, "%.4f", value)
    text = text.trimEnd('0').trimEnd('.')
    return if (text == "-0") "0" else text
}

/** XML escaping for text and attribute values. */
fun escape(text: String): String {
    val out = StringBuilder(text.length)
    for (character in text) {
        when (character) {
            '&' -> out.append("&amp;")
            '<' -> out.append("&lt;")
            '>' -> out.append("&gt;")
            '"' -> out.append("&quot;")
            '\'' -> out.append("&#39;")
            else -> out.append(character)
        }
    }
    return out.toString()
}

/** `"#rrggbb"` + opacity → `rgba(r,g,b,a)`. */
fun rgba(hex: String, opacity: Double): String {
    val digits = hex.trim('#')
    val value = if (digits.length >= 6) digits.take(6).toIntOrNull(16) else null
    value ?: return "rgba(0,0,0,${num(opacity)})"
    return "rgba(${value shr 16 and 0xff},${value shr 8 and 0xff},${value and 0xff},${num(opacity)})"
}

/** A JSON value as text, as Foundation describes it: numbers without `.0`, booleans 1 and 0. */
fun describe(value: Any?): String = when (value) {
    is Double -> if (value == Math.rint(value) && kotlin.math.abs(value) < 1e15) value.toLong().toString()
    else BigDecimal(value.toString()).stripTrailingZeros().toPlainString()
    is Boolean -> if (value) "1" else "0"
    else -> value.toString()
}

/** camelCase → kebab-case (`strokeWidth` → `stroke-width`); SVG's own camelCase names stay. */
fun svgName(name: String): String {
    when (name) {
        "className" -> return "class"
        "xlinkHref" -> return "href"
    }
    if (name in nativeCamelAttributes) return name
    val out = StringBuilder()
    for (character in name) {
        if (character.isUpperCase()) out.append('-').append(character.lowercaseChar()) else out.append(character)
    }
    return out.toString()
}

private val nativeCamelAttributes = setOf(
    "viewBox", "preserveAspectRatio", "gradientTransform", "gradientUnits", "patternUnits",
    "patternContentUnits", "patternTransform", "clipPathUnits", "maskUnits", "maskContentUnits",
    "filterUnits", "primitiveUnits", "stdDeviation", "textLength", "lengthAdjust", "spreadMethod",
    "markerWidth", "markerHeight", "markerUnits", "refX", "refY", "numOctaves", "baseFrequency",
    "kernelMatrix", "kernelUnitLength", "tableValues", "surfaceScale", "specularExponent",
    "specularConstant", "diffuseConstant", "pointsAtX", "pointsAtY", "pointsAtZ",
    "limitingConeAngle", "startOffset", "xChannelSelector", "yChannelSelector", "edgeMode",
    "targetX", "targetY", "preserveAlpha", "pathLength", "attributeName", "repeatCount",
)

internal val svgTags = setOf(
    "svg", "g", "path", "rect", "circle", "ellipse", "line", "polyline", "polygon", "text",
    "tspan", "textPath", "defs", "linearGradient", "radialGradient", "stop", "clipPath", "mask",
    "pattern", "use", "symbol", "image", "filter", "marker", "style", "title", "desc", "switch",
    "feBlend", "feColorMatrix", "feComponentTransfer", "feComposite", "feConvolveMatrix",
    "feDiffuseLighting", "feDisplacementMap", "feDistantLight", "feDropShadow", "feFlood",
    "feFuncA", "feFuncB", "feFuncG", "feFuncR", "feGaussianBlur", "feImage", "feMerge",
    "feMergeNode", "feMorphology", "feOffset", "fePointLight", "feSpecularLighting",
    "feSpotLight", "feTile", "feTurbulence",
)

internal val graphicTags = setOf(
    "svg", "circle", "ellipse", "image", "line", "path", "polygon", "polyline", "rect", "symbol",
    "text", "textPath", "use",
)

private const val QUERY_ALLOWED = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-._~!\$&'()*+,;=:@/?"

/** Percent-encodes everything Foundation's `urlQueryAllowed` set doesn't allow. */
fun percentEncodeQuery(text: String): String {
    val out = StringBuilder()
    for (byte in text.toByteArray(Charsets.UTF_8)) {
        val char = (byte.toInt() and 0xff).toChar()
        if (byte >= 0 && char in QUERY_ALLOWED) out.append(char) else out.append("%%%02X".format(byte.toInt() and 0xff))
    }
    return out.toString()
}
