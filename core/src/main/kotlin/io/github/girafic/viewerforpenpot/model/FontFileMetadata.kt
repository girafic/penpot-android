package io.github.girafic.viewerforpenpot.model

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * What a font file says about itself, read before it goes up (the iOS app's
 * `FontFileMetadata`). Penpot's backend never opens a font: it stores `font-family`, weight and
 * style as sent, so the client reads them, as the web app does in the browser. TrueType and
 * OpenType files are read from their `name` and `OS/2` tables (iOS asks CoreText for the
 * same); WOFF and WOFF2, compressed, fall back to the file name, as the web does for WOFF2.
 */
data class FontFileMetadata(
    val family: String,
    /** Penpot's weight: 100…900. */
    val weight: Int,
    /** `normal` or `italic`. */
    val style: String,
    /** The uploads map's key: `font/ttf`, `font/otf`, `font/woff`, `font/woff2`. */
    val mimeType: String,
) {
    /** The variant in words, e.g. "Inter — Bold Italic". */
    val summary: String
        get() = "$family — ${weightName(weight)}${if (style == "italic") " Italic" else ""}"

    companion object {
        fun weightName(weight: Int?): String = when (weight) {
            100 -> "Thin"
            200 -> "Extra Light"
            300 -> "Light"
            null, 400 -> "Regular"
            500 -> "Medium"
            600 -> "Semibold"
            700 -> "Bold"
            800 -> "Extra Bold"
            900 -> "Black"
            else -> weight.toString()
        }

        /**
         * The container by its magic bytes: `00 01 00 00` or "true" a TrueType file, "OTTO"
         * OpenType, "wOFF" WOFF, "wOF2" WOFF2; nothing else is a font here.
         */
        fun sniffMimeType(data: ByteArray): String? {
            if (data.size < 4) return null
            return when (String(data, 0, 4, Charsets.ISO_8859_1)) {
                "\u0000\u0001\u0000\u0000", "true" -> "font/ttf"
                "OTTO" -> "font/otf"
                "wOFF" -> "font/woff"
                "wOF2" -> "font/woff2"
                else -> null
            }
        }

        /** Null when the data is no font this reads. */
        fun parse(data: ByteArray, filename: String): FontFileMetadata? {
            val mimeType = sniffMimeType(data) ?: return null
            if (mimeType == "font/ttf" || mimeType == "font/otf") {
                runCatching { parseTables(data, mimeType) }.getOrNull()?.let { return it }
            }
            // WOFF and WOFF2, or tables that didn't read: the file name.
            return parseFromFilename(filename, mimeType)
        }

        /**
         * The family from the `name` table (the typographic family where there is one), the
         * weight and style from the style name first (its words are the author's intent, as
         * on the web), then from `OS/2`.
         */
        private fun parseTables(data: ByteArray, mimeType: String): FontFileMetadata? {
            val buffer = ByteBuffer.wrap(data).order(ByteOrder.BIG_ENDIAN)
            val tables = HashMap<String, Pair<Int, Int>>()
            val count = buffer.getShort(4).toInt() and 0xFFFF
            for (index in 0 until count) {
                val record = 12 + index * 16
                if (record + 16 > data.size) return null
                val tag = String(data, record, 4, Charsets.ISO_8859_1)
                tables[tag] = buffer.getInt(record + 8) to buffer.getInt(record + 12)
            }
            val names = tables["name"]?.let { (offset, _) -> names(buffer, offset) } ?: return null
            val family = (names[16] ?: names[1])?.takeIf { it.isNotBlank() } ?: return null
            val styleName = names[17] ?: names[2] ?: ""
            var weight = weight(styleName)
            var italic = isItalic(styleName)
            tables["OS/2"]?.let { (offset, length) ->
                if (weight == null && length >= 6) {
                    val weightClass = buffer.getShort(offset + 4).toInt() and 0xFFFF
                    if (weightClass in 1..1000) weight = ((weightClass + 50) / 100 * 100).coerceIn(100, 900)
                }
                if (!italic && length >= 64) {
                    val selection = buffer.getShort(offset + 62).toInt() and 0xFFFF
                    italic = selection and 0x1 != 0 || selection and 0x200 != 0
                }
            }
            return FontFileMetadata(sanitizedFamily(family), weight ?: 400, if (italic) "italic" else "normal", mimeType)
        }

        /** The `name` table's strings by name id: Windows English first, then any Windows, Unicode or Mac record. */
        private fun names(buffer: ByteBuffer, offset: Int): Map<Int, String> {
            val count = buffer.getShort(offset + 2).toInt() and 0xFFFF
            val strings = offset + (buffer.getShort(offset + 4).toInt() and 0xFFFF)
            val found = HashMap<Int, Pair<Int, String>>()
            for (index in 0 until count) {
                val record = offset + 6 + index * 12
                val platform = buffer.getShort(record).toInt() and 0xFFFF
                val language = buffer.getShort(record + 4).toInt() and 0xFFFF
                val nameID = buffer.getShort(record + 6).toInt() and 0xFFFF
                val length = buffer.getShort(record + 8).toInt() and 0xFFFF
                val start = strings + (buffer.getShort(record + 10).toInt() and 0xFFFF)
                if (start + length > buffer.capacity()) continue
                val rank = when {
                    platform == 3 && language == 0x409 -> 0
                    platform == 3 -> 1
                    platform == 0 -> 2
                    platform == 1 -> 3
                    else -> continue
                }
                if ((found[nameID]?.first ?: Int.MAX_VALUE) <= rank) continue
                val bytes = ByteArray(length).also { buffer.get(start, it) }
                val text = if (platform == 1) String(bytes, Charsets.ISO_8859_1) else String(bytes, Charsets.UTF_16BE)
                found[nameID] = rank to text.trim()
            }
            return found.mapValues { it.value.second }
        }

        private fun parseFromFilename(filename: String, mimeType: String): FontFileMetadata? {
            val stem = filename.substringBeforeLast('.', filename)
            val family = sanitizedFamily(strippedFamilyName(stem))
            if (family.isEmpty()) return null
            return FontFileMetadata(family, weight(stem) ?: 400, if (isItalic(stem)) "italic" else "normal", mimeType)
        }

        private val NOISE = listOf(
            "extra light", "ultra light", "extralight", "ultralight", "extra bold", "ultra bold", "extrabold", "ultrabold",
            "semi bold", "demi bold", "semibold", "demibold", "thin", "hairline", "light", "regular", "normal", "book",
            "medium", "bold", "black", "heavy", "italic", "oblique", "variable",
        )

        /** A file name without its weight and style words and separators: the family ("Inter-ExtraLight" → "Inter"). */
        fun strippedFamilyName(stem: String): String {
            var name = stem
            for (word in NOISE) name = name.replace(word, "", ignoreCase = true)
            return name.replace(Regex("[-_]+"), " ").trim()
        }

        /** The web's word table (`common/media.cljc` parse-font-weight), the most specific word first. */
        private val WEIGHTS = listOf(
            "thin" to 100, "hairline" to 100,
            "extra light" to 200, "extralight" to 200, "ultra light" to 200, "ultralight" to 200,
            "semi bold" to 600, "semibold" to 600, "demi bold" to 600, "demibold" to 600,
            "extra bold" to 800, "extrabold" to 800, "ultra bold" to 800, "ultrabold" to 800,
            "light" to 300, "regular" to 400, "normal" to 400, "book" to 400, "medium" to 500,
            "bold" to 700, "black" to 900, "heavy" to 900,
        )

        fun weight(name: String): Int? {
            val lowered = name.lowercase()
            return WEIGHTS.firstOrNull { (word, _) -> word in lowered }?.second
        }

        fun isItalic(name: String): Boolean = name.lowercase().let { "italic" in it || "oblique" in it }

        /**
         * What the backend takes as a family: letters, digits, space and `_.-`, at most 250
         * characters; anything else is a 400 `params-validation`.
         */
        fun sanitizedFamily(raw: String): String =
            raw.filter { it.isLetterOrDigit() || it == ' ' || it == '_' || it == '.' || it == '-' }.trim().take(250).trim()
    }
}
