package io.github.girafic.viewerforpenpot.model

import io.github.girafic.viewerforpenpot.net.PenpotJson
import io.github.girafic.viewerforpenpot.net.double
import io.github.girafic.viewerforpenpot.net.obj
import io.github.girafic.viewerforpenpot.net.string
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A file's library, as Penpot's workspace shows it in its Assets tab (components,
 * graphics, colors, typographies) and its Tokens tab. Only `get-file` carries it, so it is
 * kept with the file's cached outline ([FileOutline]).
 */
@Serializable
data class FileAssets(
    val components: List<LibraryComponent> = emptyList(),
    val colors: List<LibraryColor> = emptyList(),
    val typographies: List<LibraryTypography> = emptyList(),
    val media: List<LibraryMedia> = emptyList(),
    val tokens: TokenLibrary? = null,
) {
    val isEmpty: Boolean
        get() = components.isEmpty() && colors.isEmpty() && typographies.isEmpty() && media.isEmpty() &&
            (tokens?.isEmpty ?: true)

    companion object {
        /**
         * From `get-file`'s `data`: the deleted components left out (Penpot keeps them for
         * undo), and each main instance's rect looked up on its page, to draw it from there.
         */
        fun of(data: FileData, pages: Map<String, PenpotPage>): FileAssets =
            of(data) { pageID, shapeID -> pages[pageID]?.objects?.get(shapeID)?.selrect }

        /** The library, each main copy placed by [mainInstance] (page id, shape id → its rect). */
        fun of(data: FileData, mainInstance: (String, String) -> Selrect?): FileAssets {
            val raw = data.raw
            return FileAssets(
                components = lenient(raw, "components", LibraryComponent.serializer())
                    .filter { it.deleted != true }
                    .map { component ->
                        val pageID = component.mainInstancePage
                        val id = component.mainInstanceId
                        val rect = if (pageID != null && id != null) mainInstance(pageID, id) else null
                        if (rect != null) component.copy(mainInstanceRect = rect) else component
                    }
                    .sortedWith(order),
                colors = lenient(raw, "colors", LibraryColor.serializer()).sortedWith(order),
                typographies = lenient(raw, "typographies", LibraryTypography.serializer()).sortedWith(order),
                media = lenient(raw, "media", LibraryMedia.serializer()).sortedWith(order),
                tokens = raw?.get("tokensLib")?.let { TokenLibrary.of(dtcg = it) },
            )
        }

        /** The entries that decode; one odd asset doesn't hide the others. */
        private fun <T> lenient(raw: JsonObject?, key: String, serializer: KSerializer<T>): List<T> =
            raw?.obj(key)?.values.orEmpty().mapNotNull { runCatching { PenpotJson.decodeFromJsonElement(serializer, it) }.getOrNull() }

        /** Penpot's order in the assets panel: by group, then by name, as people read numbers. */
        private val order: Comparator<LibraryAsset> =
            compareBy<LibraryAsset, String>(NaturalOrder) { it.groupPath }.thenBy(NaturalOrder) { it.name }
    }
}

/** The file's library, its main copies looked up on the pages that came resolved. */
val PenpotFile.assets: FileAssets?
    get() {
        val data = data ?: return null
        val index = data.pagesIndex.orEmpty()
        return FileAssets.of(data) { pageID, shapeID ->
            when (val entry = index[pageID]) {
                is PageEntry.Page -> entry.page.objects[shapeID]?.selrect
                is PageEntry.Digest -> entry.mainInstances[shapeID]
                else -> null
            }
        }
    }

/** What every asset has: a name, and a group path like "Buttons / Primary". */
interface LibraryAsset {
    val id: String
    val name: String
    val path: String?

    /** The group, its parts trimmed and joined the way Penpot shows them (" / "). */
    val groupPath: String
        get() = path.orEmpty().split("/").map { it.trimmingSpaces() }.filter { it.isNotEmpty() }.joinToString(" / ")
}

/** Assets of one group, in order. */
data class LibraryAssetGroup<T : LibraryAsset>(val path: String, val assets: List<T>)

/** The assets by group, in order; the ungrouped ones first, under "". */
val <T : LibraryAsset> List<T>.grouped: List<LibraryAssetGroup<T>>
    get() = groupBy { it.groupPath }.map { (path, assets) -> LibraryAssetGroup(path, assets) }

/** The assets whose name or group contains [query], all of them for an empty one. */
fun <T : LibraryAsset> List<T>.matching(query: String): List<T> {
    val trimmed = query.trimmingSpaces()
    if (trimmed.isEmpty()) return this
    return filter { it.name.contains(trimmed, ignoreCase = true) || it.groupPath.contains(trimmed, ignoreCase = true) }
}

@Serializable
data class LibraryComponent(
    override val id: String,
    override val name: String,
    override val path: String? = null,
    /** Components v2: the main copy, a shape on one of the file's pages. */
    val mainInstanceId: String? = null,
    val mainInstancePage: String? = null,
    /** A variant: the board holding its siblings, and what tells it apart from them. */
    val variantId: String? = null,
    val variantProperties: List<VariantProperty>? = null,
    val deleted: Boolean? = null,
    /** The main copy's rect on its page, looked up when the file loads. */
    val mainInstanceRect: Selrect? = null,
    /** The designer's note for developers (the workspace's "Annotation"), shown by Inspect. */
    val annotation: String? = null,
) : LibraryAsset {
    @Serializable
    data class VariantProperty(val name: String, val value: String)

    /** The board the asset is drawn from: the main copy, on its page. */
    val mainInstance: Board?
        get() {
            val id = mainInstanceId ?: return null
            val page = mainInstancePage ?: return null
            val rect = mainInstanceRect ?: return null
            if (rect.width <= 0 || rect.height <= 0) return null
            return Board(id = id, pageID = page, name = name, selrect = rect)
        }

    /** "Size: Large, State: Hover", for a variant. */
    val variantSummary: String?
        get() {
            val properties = variantProperties
            if (properties.isNullOrEmpty()) return null
            return properties.joinToString(", ") { "${it.name}: ${it.value}" }
        }
}

@Serializable
data class LibraryColor(
    override val id: String,
    override val name: String,
    override val path: String? = null,
    /** `#RRGGBB`, for a solid color. */
    val color: String? = null,
    val opacity: Double? = null,
    val gradient: Gradient? = null,
    val image: ImageFill? = null,
) : LibraryAsset {
    @Serializable
    data class Gradient(
        /** `linear` or `radial`. */
        val type: String? = null,
        val startX: Double? = null,
        val startY: Double? = null,
        val endX: Double? = null,
        val endY: Double? = null,
        val stops: List<Stop>,
    ) {
        @Serializable
        data class Stop(val color: String, val opacity: Double? = null, val offset: Double)
    }

    @Serializable
    data class ImageFill(val id: String, val width: Double? = null, val height: Double? = null)

    /** What the color is: one color, a gradient, an image, or nothing Penpot draws. */
    enum class Kind { SOLID, LINEAR_GRADIENT, RADIAL_GRADIENT, IMAGE, NONE }

    val kind: Kind
        get() = when {
            color != null -> Kind.SOLID
            gradient != null -> if (gradient.type == "radial") Kind.RADIAL_GRADIENT else Kind.LINEAR_GRADIENT
            image != null -> Kind.IMAGE
            else -> Kind.NONE
        }

    /**
     * What Penpot's color row shows after the name for a solid color: the hex code (with the
     * opacity when it isn't 100 %). Null for any other [kind], which the app puts in words.
     */
    val valueText: String?
        get() {
            val color = color ?: return null
            val alpha = opacity ?: 1.0
            return if (alpha < 1) "${color.uppercase()} ${(alpha * 100).roundToInt()} %" else color.uppercase()
        }
}

/** Penpot stores the numbers as strings, older files as numbers: either reads. */
@Serializable(with = LibraryTypographySerializer::class)
data class LibraryTypography(
    override val id: String,
    override val name: String,
    override val path: String?,
    val fontId: String,
    val fontFamily: String,
    val fontVariantId: String,
    val fontSize: String,
    val fontWeight: String,
    val fontStyle: String,
    val lineHeight: String,
    val letterSpacing: String,
    val textTransform: String?,
) : LibraryAsset {
    /** The font as Penpot's typography row names it: family and variant. */
    val fontDescription: String
        get() {
            val style = if (fontStyle == "italic") " Italic" else ""
            return "$fontFamily · $fontWeight$style"
        }

    /** Size, line height and letter spacing, as the row's second line. */
    val metricsDescription: String get() = "$fontSize px · $lineHeight · $letterSpacing px"

    /** The CSS the typography stands for, as Penpot's code export writes it. */
    val css: String
        get() {
            val lines = mutableListOf(
                "font-family: \"$fontFamily\";",
                "font-size: ${fontSize}px;",
                "font-weight: $fontWeight;",
            )
            if (fontStyle != "normal") lines += "font-style: $fontStyle;"
            lines += "line-height: $lineHeight;"
            lines += "letter-spacing: ${letterSpacing}px;"
            if (textTransform != null && textTransform != "none") lines += "text-transform: $textTransform;"
            return lines.joinToString("\n")
        }

    companion object {
        fun decode(json: JsonObject): LibraryTypography {
            fun text(key: String, fallback: String): String =
                json.string(key) ?: json.double(key)?.let(::format) ?: fallback
            return LibraryTypography(
                id = json.string("id") ?: throw SerializationException("A typography without an id"),
                name = json.string("name") ?: "",
                path = json.string("path"),
                fontId = text("fontId", "sourcesanspro"),
                fontFamily = text("fontFamily", "sourcesanspro"),
                fontVariantId = text("fontVariantId", "regular"),
                fontSize = text("fontSize", "14"),
                fontWeight = text("fontWeight", "400"),
                fontStyle = text("fontStyle", "normal"),
                lineHeight = text("lineHeight", "1.2"),
                letterSpacing = text("letterSpacing", "0"),
                textTransform = json.string("textTransform"),
            )
        }

        /** A whole number without a fraction, any other as C's `%g` writes it. */
        fun format(number: Double): String {
            if (!number.isFinite()) return if (number.isNaN()) "nan" else if (number > 0) "inf" else "-inf"
            if (Math.rint(number) == number) return BigDecimal(number).toBigInteger().toString()
            // `%g`: six significant digits, no trailing zeros, an exponent below 1e-4 and from 1e6.
            val rounded = BigDecimal(number).round(MathContext(6, RoundingMode.HALF_EVEN))
            val exponent = rounded.precision() - rounded.scale() - 1
            if (exponent < -4 || exponent >= 6) {
                val mantissa = rounded.movePointLeft(exponent).stripTrailingZeros().toPlainString()
                return mantissa + "e" + (if (exponent < 0) "-" else "+") + abs(exponent).toString().padStart(2, '0')
            }
            return rounded.stripTrailingZeros().toPlainString()
        }
    }
}

/** Reads a typography with [LibraryTypography.decode], writes it with its numbers as strings. */
internal object LibraryTypographySerializer : KSerializer<LibraryTypography> {
    override val descriptor: SerialDescriptor =
        buildClassSerialDescriptor("io.github.girafic.viewerforpenpot.model.LibraryTypography")

    override fun deserialize(decoder: Decoder): LibraryTypography {
        val json = (decoder as? JsonDecoder)?.decodeJsonElement() as? JsonObject
            ?: throw SerializationException("A typography reads from a JSON object")
        return LibraryTypography.decode(json)
    }

    override fun serialize(encoder: Encoder, value: LibraryTypography) {
        val json = encoder as? JsonEncoder ?: throw SerializationException("A typography writes to JSON")
        json.encodeJsonElement(buildJsonObject {
            put("id", value.id)
            put("name", value.name)
            value.path?.let { put("path", it) }
            put("fontId", value.fontId)
            put("fontFamily", value.fontFamily)
            put("fontVariantId", value.fontVariantId)
            put("fontSize", value.fontSize)
            put("fontWeight", value.fontWeight)
            put("fontStyle", value.fontStyle)
            put("lineHeight", value.lineHeight)
            put("letterSpacing", value.letterSpacing)
            value.textTransform?.let { put("textTransform", it) }
        })
    }
}

/**
 * An image or SVG of the file's library (Penpot's "Graphics"; files migrated to
 * components v2 have turned theirs into components).
 */
@Serializable
data class LibraryMedia(
    override val id: String,
    override val name: String,
    override val path: String? = null,
    val width: Double? = null,
    val height: Double? = null,
    val mtype: String? = null,
) : LibraryAsset {
    val isSVG: Boolean get() = mtype == "image/svg+xml"

    /** Penpot serves a file's media by its own id. */
    fun url(server: HttpUrl): HttpUrl =
        server.newBuilder().addPathSegments("assets/by-file-media-id").addPathSegment(id).build()
}

// Tokens

/**
 * The file's design tokens (Penpot ≥ 2.4), as `get-file` sends them: the DTCG format of
 * Penpot's token export. Sets by name (their tokens nested in groups), `$themes`, and
 * `$metadata` with the order of the sets and the active themes and sets.
 */
@Serializable
data class TokenLibrary(
    /** In Penpot's order (`tokenSetOrder`). */
    val sets: List<TokenSet>,
    val themes: List<Theme> = emptyList(),
    val activeThemes: List<String> = emptyList(),
    val activeSets: List<String>,
) {
    @Serializable
    data class Token(
        /** The dotted path, e.g. `color.accent.700`. */
        val name: String,
        /** The DTCG type, e.g. `color`, `borderRadius`, `fontSizes`. */
        val type: String,
        /**
         * The value as written: a reference like `{accent.700}`, a number, an expression,
         * or for a composite token (typography, shadow) its parts.
         */
        val value: String,
        val description: String? = null,
    ) {
        val id: String get() = name
    }

    @Serializable
    data class TokenSet(val name: String, val tokens: List<Token>) {
        val id: String get() = name
    }

    @Serializable
    data class Theme(
        val name: String,
        val group: String? = null,
        /** The sets it turns on. */
        val sets: List<String>,
    ) {
        /** `group/name`, as `$metadata.activeThemes` names it. */
        val id: String get() = listOf(group, name).filter { !it.isNullOrEmpty() }.joinToString("/")
    }

    /** Tokens of one type, as the tokens panel groups them. */
    data class TypeGroup(val type: TokenType, val tokens: List<Token>)

    val isEmpty: Boolean get() = sets.all { it.tokens.isEmpty() }

    fun isActive(set: TokenSet): Boolean = set.name in activeSets

    /**
     * The themes one picks from, by group (Penpot allows one active theme per group), in the
     * file's order; a theme without a group in a group of its own named "".
     */
    val themeGroups: List<Pair<String, List<Theme>>>
        get() = themes.filter { it.id != HIDDEN_THEME_ID }.groupBy { it.group ?: "" }.toList()

    /**
     * The library with the themes [ids] (`group/name`) active instead of the file's: the sets
     * they turn on, as Penpot's theme switch turns them on, plus those turned on by hand. Only
     * for looking; the file keeps its own.
     */
    fun activating(ids: List<String>): TokenLibrary {
        val chosen = (ids + HIDDEN_THEME_ID).toSet()
        return copy(activeThemes = ids, activeSets = themes.filter { it.id in chosen }.flatMap { it.sets }.distinct())
    }

    /**
     * The tokens values resolve against: the active sets in order, later ones winning,
     * then [selecting] itself (Penpot's tokens panel merges the selected set over them).
     */
    fun resolver(selecting: TokenSet?): TokenResolver {
        val values = HashMap<String, Token>()
        for (active in sets) {
            if (!isActive(active)) continue
            for (token in active.tokens) values[token.name] = token
        }
        for (token in selecting?.tokens.orEmpty()) values[token.name] = token
        return TokenResolver(values)
    }

    companion object {
        const val HIDDEN_THEME_ID = "__PENPOT__HIDDEN__TOKEN__THEME__/__PENPOT__HIDDEN__TOKEN__THEME__"

        /** Reads the DTCG JSON; null without a single set. */
        fun of(dtcg: JsonElement): TokenLibrary? {
            val root = dtcg as? JsonObject ?: return null
            val metadata = root["\$metadata"] as? JsonObject ?: JsonObject(emptyMap())
            val order = (metadata["tokenSetOrder"] as? JsonArray)?.mapNotNull { it.stringValue }.orEmpty()
            val parsed = LinkedHashMap<String, List<Token>>()
            for ((key, node) in root) {
                if (key.startsWith("$")) continue
                val tokens = mutableListOf<Token>()
                collect(node, emptyList(), null, tokens)
                parsed[key] = tokens.sortedWith(compareBy(NaturalOrder) { it.name })
            }
            if (parsed.isEmpty()) return null
            val ordered = order.filter { it in parsed } + parsed.keys.filter { it !in order }.sorted()
            val themes = (root["\$themes"] as? JsonArray).orEmpty().mapNotNull { theme ->
                val obj = theme as? JsonObject ?: return@mapNotNull null
                val name = obj["name"]?.stringValue ?: return@mapNotNull null
                val selected = obj["selectedTokenSets"] as? JsonObject ?: JsonObject(emptyMap())
                val sets = selected.filter { it.value.stringValue == "enabled" }.keys
                Theme(name = name, group = obj["group"]?.stringValue, sets = sets.sorted())
            }
            val activeThemes = (metadata["activeThemes"] as? JsonArray)?.mapNotNull { it.stringValue }
                ?.filter { it != HIDDEN_THEME_ID }.orEmpty()
            val explicit = (metadata["activeSets"] as? JsonArray)?.mapNotNull { it.stringValue }
            val activeSets = explicit ?: run {
                val active = activeThemes.toSet()
                themes.filter { it.id in active }.flatMap { it.sets }.distinct()
            }
            return TokenLibrary(
                sets = ordered.map { TokenSet(it, parsed[it].orEmpty()) },
                themes = themes,
                activeThemes = activeThemes,
                activeSets = activeSets,
            )
        }

        private fun collect(node: JsonElement, path: List<String>, inheritedType: String?, tokens: MutableList<Token>) {
            val obj = node as? JsonObject ?: return
            val type = obj["\$type"]?.stringValue ?: inheritedType
            val value = obj["\$value"]
            if (value != null) {
                tokens += Token(
                    name = path.joinToString("."), type = type ?: "other",
                    value = tokenText(value, type), description = obj["\$description"]?.stringValue,
                )
                return
            }
            for ((key, child) in obj) {
                if (!key.startsWith("$")) collect(child, path + key, type, tokens)
            }
        }

        /** The set's tokens by type, the types in Penpot's order (by their key). */
        fun groups(tokens: List<Token>): List<TypeGroup> =
            tokens.groupBy { TokenType.of(it.type) }
                .entries.sortedBy { it.key.key }
                .map { TypeGroup(it.key, it.value) }

        /**
         * A token's value as text: composite values (a typography, shadows) as Penpot's
         * `format-token-value` lists them, one part per line.
         */
        private fun tokenText(value: JsonElement, type: String?): String = when (value) {
            is JsonNull -> ""
            is JsonPrimitive -> when {
                value.isString -> value.content
                value.booleanOrNull != null -> value.content
                else -> value.doubleOrNull?.let(TokenResolver::format) ?: value.content
            }
            is JsonArray ->
                if (value.all { it is JsonObject }) value.joinToString("\n") { tokenText(it, type) }
                else value.joinToString(", ") { tokenText(it, type) }
            is JsonObject -> value.entries.sortedBy { it.key }
                .joinToString("\n") { "${partTitle(it.key)}: ${tokenText(it.value, null)}" }
        }

        /** Penpot's names for the parts of a composite token (`category-dictionary`). */
        private fun partTitle(key: String): String = partTitles[key] ?: key

        private val partTitles = mapOf(
            "fontSize" to "Font Size", "fontFamily" to "Font Family", "fontFamilies" to "Font Family",
            "fontWeight" to "Font Weight", "fontWeights" to "Font Weight", "lineHeight" to "Line Height",
            "lineHeights" to "Line Height", "letterSpacing" to "Letter Spacing", "textCase" to "Text Case",
            "textDecoration" to "Text Decoration", "offsetX" to "X", "offsetY" to "Y", "x" to "X", "y" to "Y",
            "blur" to "Blur", "spread" to "Spread", "color" to "Color", "inset" to "Inner Shadow",
        )
    }
}

/** A token type with Penpot's title for it (`token-properties`, English in Penpot too). */
data class TokenType(
    /** Penpot's keyword, which orders the groups. */
    val key: String,
    val title: String,
) {
    val isColor: Boolean get() = key == "color"

    companion object {
        fun of(dtcg: String): TokenType {
            val entry = known[dtcg] ?: (dtcg to dtcg.replaceFirstChar { it.uppercase() })
            return TokenType(entry.first, entry.second)
        }

        private val known = mapOf(
            "borderRadius" to ("border-radius" to "Border Radius"),
            "color" to ("color" to "Color"),
            "dimension" to ("dimensions" to "Dimensions"),
            "fontFamilies" to ("font-family" to "Font Family"), "fontFamily" to ("font-family" to "Font Family"),
            "fontSizes" to ("font-size" to "Font Size"), "fontSize" to ("font-size" to "Font Size"),
            "fontWeights" to ("font-weight" to "Font Weight"), "fontWeight" to ("font-weight" to "Font Weight"),
            "letterSpacing" to ("letter-spacing" to "Letter Spacing"),
            "number" to ("number" to "Number"),
            "opacity" to ("opacity" to "Opacity"),
            "rotation" to ("rotation" to "Rotation"),
            "shadow" to ("shadow" to "Shadow"), "boxShadow" to ("shadow" to "Shadow"),
            "sizing" to ("sizing" to "Sizing"),
            "spacing" to ("spacing" to "Spacing"),
            "borderWidth" to ("stroke-width" to "Stroke Width"),
            "textCase" to ("text-case" to "Text Case"),
            "textDecoration" to ("text-decoration" to "Text Decoration"),
            "typography" to ("typography" to "Typography"),
            "duration" to ("duration" to "Duration"),
            "cubicBezier" to ("cubic-bezier" to "Cubic Bezier"),
            "spring" to ("spring" to "Spring"),
        )
    }
}

/**
 * Resolves token values the way Penpot shows them: references (`{accent.700}`) replaced
 * by what they resolve to, and arithmetic (`{base} * 3`) worked out, units kept.
 */
class TokenResolver(val tokens: Map<String, TokenLibrary.Token>) {
    /**
     * The value with every reference resolved, or null when one can't be (missing,
     * circular).
     */
    fun resolve(token: TokenLibrary.Token): String? = resolve(token.value, 0)

    private fun resolve(value: String, depth: Int): String? {
        if (depth >= 32) return null
        val result = StringBuilder()
        var rest = value
        while (true) {
            val open = rest.indexOf('{')
            if (open < 0) break
            val close = rest.indexOf('}', open)
            if (close < 0) break
            result.append(rest, 0, open)
            val name = rest.substring(open + 1, close).trimmingSpaces()
            val token = tokens[name] ?: return null
            result.append(resolve(token.value, depth + 1) ?: return null)
            rest = rest.substring(close + 1)
        }
        result.append(rest)
        val text = result.toString()
        return evaluate(text) ?: text
    }

    companion object {
        /**
         * Works out [text] when it is arithmetic on numbers that share one unit (or none),
         * e.g. `4px * 3` → `12px`; null when it isn't.
         */
        fun evaluate(text: String): String? {
            if (text.none { it in "+*/()" } && '-' !in text.drop(1)) return null
            val value = Arithmetic(text).parse() ?: return null
            return format(value.number) + (value.unit ?: "")
        }

        /** At most three decimals, none for a whole number. */
        fun format(number: Double): String {
            if (!(number * 1000).isFinite()) return if (number.isNaN()) "nan" else if (number > 0) "inf" else "-inf"
            // Halves away from zero, as Swift's `rounded()`.
            val rounded = BigDecimal(number * 1000).setScale(0, RoundingMode.HALF_UP).toDouble() / 1000
            if (Math.rint(rounded) == rounded) return BigDecimal(rounded).toBigInteger().toString()
            return BigDecimal(rounded.toString()).toPlainString()
        }
    }

    /** A tiny recursive-descent parser for `+ - * /` and parentheses. */
    private class Arithmetic(text: String) {
        class Value(val number: Double, val unit: String?)

        private val characters = text
        private var index = 0
        private var unit: String? = null
        private var failed = false

        fun parse(): Value? {
            val value = expression()
            skipSpaces()
            if (failed || index != characters.length || value == null) return null
            return Value(value, unit)
        }

        private fun skipSpaces() {
            while (index < characters.length && characters[index].isWhitespace()) index += 1
        }

        private fun expression(): Double? {
            var value = term() ?: return null
            while (true) {
                skipSpaces()
                if (index >= characters.length || (characters[index] != '+' && characters[index] != '-')) return value
                val op = characters[index]
                index += 1
                val rhs = term() ?: return null
                value = if (op == '+') value + rhs else value - rhs
            }
        }

        private fun term(): Double? {
            var value = factor() ?: return null
            while (true) {
                skipSpaces()
                if (index >= characters.length || (characters[index] != '*' && characters[index] != '/')) return value
                val op = characters[index]
                index += 1
                val rhs = factor() ?: return null
                if (op == '/') {
                    if (rhs == 0.0) {
                        failed = true
                        return null
                    }
                    value /= rhs
                } else {
                    value *= rhs
                }
            }
        }

        private fun factor(): Double? {
            skipSpaces()
            if (index >= characters.length) return null
            if (characters[index] == '(') {
                index += 1
                val value = expression()
                skipSpaces()
                if (index >= characters.length || characters[index] != ')') {
                    failed = true
                    return null
                }
                index += 1
                return value
            }
            if (characters[index] == '-') {
                index += 1
                return factor()?.let { -it }
            }
            val start = index
            while (index < characters.length && (characters[index].isDigit() || characters[index] == '.')) index += 1
            val number = if (index > start) characters.substring(start, index).toDoubleOrNull() else null
            if (number == null) {
                failed = true
                return null
            }
            val unitStart = index
            while (index < characters.length && (characters[index].isLetter() || characters[index] == '%')) index += 1
            if (index > unitStart) {
                val found = characters.substring(unitStart, index)
                val unit = unit
                if (unit != null && unit != found) {
                    failed = true
                    return null
                }
                this.unit = found
            }
            return number
        }
    }
}

/** A color as a token or a fill writes it: `#RGB`, `#RRGGBB`, `#RRGGBBAA`, `rgb()`/`rgba()`. */
data class ParsedColor(val red: Double, val green: Double, val blue: Double, val alpha: Double) {
    companion object {
        fun of(text: String): ParsedColor? {
            val color = text.trimmingSpaces().lowercase()
            if (color == "transparent") return ParsedColor(0.0, 0.0, 0.0, 0.0)
            if (color.startsWith("#")) {
                var hex = color.drop(1)
                if (hex.length == 3 || hex.length == 4) hex = hex.map { "$it$it" }.joinToString("")
                if (hex.length != 6 && hex.length != 8) return null
                val value = hex.toULongOrNull(16)?.toLong() ?: return null
                val hasAlpha = hex.length == 8
                val shift = if (hasAlpha) 8 else 0
                return ParsedColor(
                    red = ((value shr (16 + shift)) and 0xFF) / 255.0,
                    green = ((value shr (8 + shift)) and 0xFF) / 255.0,
                    blue = ((value shr shift) and 0xFF) / 255.0,
                    alpha = if (hasAlpha) (value and 0xFF) / 255.0 else 1.0,
                )
            }
            if (!color.startsWith("rgb")) return null
            val open = color.indexOf('(')
            val close = color.lastIndexOf(')')
            if (open < 0 || close <= open) return null
            val parts = color.substring(open + 1, close)
                .split(',', ' ', '/')
                .filter { it.isNotEmpty() }
                .mapNotNull { it.trimmingSpaces().replace("%", "").toDoubleOrNull() }
            if (parts.size < 3) return null
            return ParsedColor(
                red = parts[0] / 255,
                green = parts[1] / 255,
                blue = parts[2] / 255,
                alpha = if (parts.size > 3) (if (parts[3] > 1) parts[3] / 100 else parts[3]) else 1.0,
            )
        }
    }
}

/**
 * Swift's `localizedStandardCompare`, the order people read names in: runs of digits by
 * their value ("Item 2" before "Item 10"), everything else without regard to case. Names
 * equal that way keep a fixed order (by their characters).
 */
object NaturalOrder : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            if (a[i].isAsciiDigit() && b[j].isAsciiDigit()) {
                val endA = digitsEnd(a, i)
                val endB = digitsEnd(b, j)
                val numbers = compareNumbers(a, i, endA, b, j, endB)
                if (numbers != 0) return numbers
                i = endA
                j = endB
            } else {
                val lhs = fold(a[i])
                val rhs = fold(b[j])
                if (lhs != rhs) return lhs.compareTo(rhs)
                i += 1
                j += 1
            }
        }
        return when {
            i < a.length -> 1
            j < b.length -> -1
            else -> a.compareTo(b)
        }
    }

    private fun Char.isAsciiDigit() = this in '0'..'9'

    private fun digitsEnd(text: String, start: Int): Int {
        var end = start
        while (end < text.length && text[end].isAsciiDigit()) end += 1
        return end
    }

    /** Two runs of digits by value: leading zeros skipped, then the longer is larger. */
    private fun compareNumbers(a: String, startA: Int, endA: Int, b: String, startB: Int, endB: Int): Int {
        var i = startA
        while (i < endA - 1 && a[i] == '0') i += 1
        var j = startB
        while (j < endB - 1 && b[j] == '0') j += 1
        if (endA - i != endB - j) return (endA - i).compareTo(endB - j)
        while (i < endA) {
            if (a[i] != b[j]) return a[i].compareTo(b[j])
            i += 1
            j += 1
        }
        return 0
    }

    private fun fold(char: Char): Char = Character.toLowerCase(Character.toUpperCase(char))
}

/** A JSON string's text; null for anything else. */
private val JsonElement.stringValue: String?
    get() = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

/** Trimmed of spaces and tabs, as Swift's `trimmingCharacters(in: .whitespaces)`. */
private fun String.trimmingSpaces(): String =
    trim { it == '\t' || Character.getType(it) == Character.SPACE_SEPARATOR.toInt() }

/**
 * The libraries Inspect reads beside the page: the file's own and those its shapes come from,
 * from the outlines the app keeps ([assetsOf]: the outline cache, else a copy kept offline).
 * The file is open, so its own is there; a library only once it was opened here too, since
 * `get-file` of a design system can be hundreds of MB. Each file's are read once. They give
 * the component's annotation (Penpot's `get-component-annotation`) and what the Styles tab
 * names: the file's tokens, a library color's or typography's name. The iOS app's
 * `InspectLibraries`.
 */
class InspectLibraries(val fileID: String, private val assetsOf: suspend (String) -> FileAssets?) {
    private val byFile = HashMap<String, FileAssets?>()

    /** The assets of the file [id] (the file's own for null), if the app keeps its outline. */
    suspend fun assets(id: String? = null): FileAssets? {
        val file = id ?: fileID
        if (byFile.containsKey(file)) return byFile[file]
        return assetsOf(file).also { byFile[file] = it }
    }

    /** The annotation of the component [shape] is a copy or the main of, if it has one. */
    suspend fun annotation(shape: Map<String, Any?>): String? {
        val componentID = shape["componentId"] as? String ?: return null
        return annotations(assets(shape["componentFile"] as? String))[componentID]
    }

    /**
     * The Styles tab's context: the file's tokens (under [themes], where some were picked in
     * the token view) and components, the libraries' color and typography names.
     */
    suspend fun stylesContext(
        themes: List<String>? = null, files: Collection<String> = emptyList(),
    ): io.github.girafic.viewerforpenpot.inspect.InspectStyles.Context {
        val own = assets()
        // The libraries [files] (those the shape's colors and typographies come from), read
        // now: the context's lookups don't suspend.
        val libraries = files.associateWith { assets(it) }
        fun library(file: String?): FileAssets? = if (file == null || file == fileID) own else libraries[file]
        return io.github.girafic.viewerforpenpot.inspect.InspectStyles.Context.of(
            own, themes,
            colorName = { id, file -> library(file)?.colors?.firstOrNull { it.id == id }?.name },
            typographyName = { id, file -> library(file)?.typographies?.firstOrNull { it.id == id }?.name },
        )
    }

    companion object {
        /** Component id → annotation, the empty ones left out. */
        fun annotations(assets: FileAssets?): Map<String, String> =
            assets?.components.orEmpty().mapNotNull { component ->
                component.annotation?.trim()?.takeIf { it.isNotEmpty() }?.let { component.id to it }
            }.toMap()
    }
}
