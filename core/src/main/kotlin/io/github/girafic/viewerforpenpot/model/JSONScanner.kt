package io.github.girafic.viewerforpenpot.model

import io.github.girafic.viewerforpenpot.net.PenpotJson
import kotlinx.serialization.builtins.serializer
import java.nio.ByteBuffer

/**
 * Reads JSON bytes forward and finds where values lie without building them (the iOS app's
 * `JSONScanner`). A design system's version (`get-file-snapshot`) is hundreds of MB of JSON:
 * parsed whole it took many times that, far past the app's heap. [FileVersion] walks it once
 * with this and parses a page only when it is shown.
 *
 * Only for well-formed JSON from the server: it checks what it reads, not everything it skips.
 */
class JSONScanner(private val bytes: ByteBuffer, offset: Int = 0) {
    /** The offset of the next byte to read. */
    var offset: Int = offset
        private set

    class Malformed : IllegalArgumentException("malformed JSON")

    private val count = bytes.limit()

    /** The next byte that isn't white space, without reading it; -1 at the end. */
    fun peek(): Int {
        while (offset < count) {
            when (val byte = bytes.get(offset).toInt()) {
                0x20, 0x09, 0x0A, 0x0D -> offset += 1
                else -> return byte
            }
        }
        return -1
    }

    private fun expect(byte: Int) {
        if (peek() != byte) throw Malformed()
        offset += 1
    }

    /** Enters the object at the scanner; read its entries with [nextKey]. */
    fun enterObject() = expect(OPEN_BRACE)

    /**
     * The next key of the object entered, the scanner then on its value, which the caller
     * reads or skips; null after the object's last entry (the scanner then past it).
     */
    fun nextKey(): String? {
        when (peek()) {
            CLOSE_BRACE -> {
                offset += 1
                return null
            }
            COMMA -> offset += 1
        }
        val key = string()
        expect(COLON)
        return key
    }

    /** Enters the array at the scanner; step through it with [nextElement]. */
    fun enterArray() = expect(OPEN_BRACKET)

    /**
     * Whether the array entered has another element, the scanner then on it; false after the
     * last one (the scanner then past the array).
     */
    fun nextElement(): Boolean = when (peek()) {
        CLOSE_BRACKET -> {
            offset += 1
            false
        }
        COMMA -> {
            offset += 1
            true
        }
        -1 -> throw Malformed()
        else -> true
    }

    /** The string at the scanner. */
    fun string(): String {
        expect(QUOTE)
        val start = offset
        var escaped = false
        while (offset < count) {
            when (bytes.get(offset).toInt()) {
                BACKSLASH -> {
                    escaped = true
                    offset += 2
                }
                QUOTE -> {
                    val end = offset
                    offset += 1
                    if (!escaped) return text(start, end)
                    // Escapes are rare in keys and names: the JSON parser decodes them.
                    return runCatching { PenpotJson.decodeFromString(String.serializer(), text(start - 1, end + 1)) }
                        .getOrElse { throw Malformed() }
                }
                else -> offset += 1
            }
        }
        throw Malformed()
    }

    /** Steps over the value at the scanner, whatever it is; returns where it lay. */
    fun skipValue(): IntRange {
        val first = peek()
        val start = offset
        when (first) {
            -1 -> throw Malformed()
            QUOTE -> skipString()
            OPEN_BRACE, OPEN_BRACKET -> {
                var depth = 0
                while (offset < count) {
                    when (bytes.get(offset).toInt()) {
                        QUOTE -> {
                            skipString()
                            continue
                        }
                        OPEN_BRACE, OPEN_BRACKET -> depth += 1
                        CLOSE_BRACE, CLOSE_BRACKET -> {
                            depth -= 1
                            if (depth == 0) {
                                offset += 1
                                return start until offset
                            }
                        }
                    }
                    offset += 1
                }
                throw Malformed()
            }
            // A number, true, false or null: up to the next delimiter.
            else -> while (offset < count) {
                when (bytes.get(offset).toInt()) {
                    COMMA, CLOSE_BRACE, CLOSE_BRACKET, 0x20, 0x09, 0x0A, 0x0D -> return start until offset
                    else -> offset += 1
                }
            }
        }
        return start until offset
    }

    private fun skipString() {
        offset += 1
        while (offset < count) {
            when (bytes.get(offset).toInt()) {
                BACKSLASH -> offset += 2
                QUOTE -> {
                    offset += 1
                    return
                }
                else -> offset += 1
            }
        }
        throw Malformed()
    }

    private fun text(start: Int, end: Int): String {
        val chunk = ByteArray(end - start)
        bytes.duplicate().apply { position(start) }.get(chunk)
        return chunk.toString(Charsets.UTF_8)
    }

    private companion object {
        const val QUOTE = '"'.code
        const val BACKSLASH = '\\'.code
        const val OPEN_BRACE = '{'.code
        const val CLOSE_BRACE = '}'.code
        const val OPEN_BRACKET = '['.code
        const val CLOSE_BRACKET = ']'.code
        const val COMMA = ','.code
        const val COLON = ':'.code
    }
}
