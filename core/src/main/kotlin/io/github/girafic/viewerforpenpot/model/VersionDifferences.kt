package io.github.girafic.viewerforpenpot.model

import kotlin.math.abs
import kotlin.math.max

/** How a board in a version is compared with the board now. */
enum class VersionCompareMode {
    /** The version left of a divider, the board now right of it. */
    Divider,

    /** The board now over the version, as transparent as the slider says. */
    Overlay,

    /** The board now faded, every pixel that changed marked. */
    Differences,
}

/**
 * The differences between two renders of a board, ported from the iOS app's
 * `VersionDifferences`: both drawn at one scale from their top-left corner over white; a pixel
 * that differs is marked in `$pink-400` (the color Inspect measures in), the rest is the board
 * now, faded to a light gray so the marks stand out.
 */
object VersionDifferences {
    /** Long side of the image in pixels; enough for a phone's width. */
    const val MAX_PIXELS = 2400

    /** A channel must differ by more than this (of 255): two renders differ a little along edges. */
    const val THRESHOLD = 40
    const val MARK = 0xFFFF6FE0.toInt()

    /** ARGB pixels of the two renders → ARGB pixels of the result. */
    fun compare(old: IntArray, new: IntArray): IntArray = IntArray(new.size) { i ->
        val a = old.getOrElse(i) { -1 }
        val b = new[i]
        val dr = abs(((a shr 16) and 0xFF) - ((b shr 16) and 0xFF))
        val dg = abs(((a shr 8) and 0xFF) - ((b shr 8) and 0xFF))
        val db = abs((a and 0xFF) - (b and 0xFF))
        if (max(dr, max(dg, db)) > THRESHOLD) {
            MARK
        } else {
            // Rec. 601 luma, faded towards white to a quarter of its depth.
            val luma = (299 * ((b shr 16) and 0xFF) + 587 * ((b shr 8) and 0xFF) + 114 * (b and 0xFF)) / 1000
            val faded = 255 - (255 - luma) / 4
            (0xFF shl 24) or (faded shl 16) or (faded shl 8) or faded
        }
    }
}
