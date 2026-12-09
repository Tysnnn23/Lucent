package app.lucent.launcher.icons

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Decides how an icon that brings its own shape is seated in Lucent's silhouette.
 *
 * Old-style icons are arbitrary pictures: a rounded square with a transparent margin, a
 * circle, a free-form glyph. Shrinking them all onto a plate leaves a visible border around
 * the ones that were already tiles, so the picture is looked at first:
 *
 * - a tile (square-ish and nearly opaque) is enlarged until it fills the silhouette;
 * - a solid shape with one edge colour (typically a disc) gets a plate of that very colour,
 *   so it becomes a full tile carrying its glyph;
 * - anything else is centred on a neutral plate.
 */
internal class LegacyIconFit(
    val kind: Kind,
    /** Colour behind the picture; also the colour the icon shows at its edge. */
    val plate: Int,
    /** Where the drawable's own bounds must go, in pixels, for the picture to land right. */
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    enum class Kind { Tile, SolidShape, Plated, Empty }

    companion object {
        const val NEUTRAL_PLATE = 0xFFF2F2F5.toInt()

        private const val VISIBLE_ALPHA = 32
        private const val OPAQUE_ALPHA = 200
        private const val TILE_SQUARENESS = 0.9f
        private const val TILE_COVERAGE = 0.86f
        private const val SOLID_COVERAGE = 0.6f
        private const val UNIFORM_DEVIATION = 20f

        /** A tile is enlarged a hair past the edge so no antialiased fringe survives. */
        private const val TILE_OVERSCAN = 0.015f
        private const val PLATED_CONTENT = 0.66f

        /**
         * @param pixels the icon drawn into a [size] x [size] ARGB square, row by row.
         */
        fun analyse(pixels: IntArray, size: Int): LegacyIconFit {
            var minX = size
            var minY = size
            var maxX = -1
            var maxY = -1
            for (y in 0 until size) {
                val row = y * size
                for (x in 0 until size) {
                    if ((pixels[row + x] ushr 24) >= VISIBLE_ALPHA) {
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
                    }
                }
            }
            val full = size.toFloat()
            if (maxX < minX || maxY < minY) {
                return LegacyIconFit(Kind.Empty, NEUTRAL_PLATE, 0f, 0f, full, full)
            }

            val width = maxX - minX + 1
            val height = maxY - minY + 1
            var opaque = 0
            for (y in minY..maxY) {
                val row = y * size
                for (x in minX..maxX) if ((pixels[row + x] ushr 24) >= OPAQUE_ALPHA) opaque++
            }
            val coverage = opaque.toFloat() / (width * height)
            val squareness = min(width, height).toFloat() / max(width, height)
            val edge = edgeColor(pixels, size, minX, minY, maxX, maxY)

            val content = Content(size, minX, minY, width, height)
            return when {
                squareness >= TILE_SQUARENESS && coverage >= TILE_COVERAGE -> {
                    val overscan = full * TILE_OVERSCAN
                    content.place(Kind.Tile, edge.color, -overscan, full + overscan, cover = true)
                }

                edge.uniform && coverage >= SOLID_COVERAGE ->
                    content.place(Kind.SolidShape, edge.color, 0f, full, cover = false)

                else -> {
                    val inset = full * (1f - PLATED_CONTENT) / 2f
                    content.place(Kind.Plated, NEUTRAL_PLATE, inset, full - inset, cover = false)
                }
            }
        }

        /** The box the picture occupies inside its [size] x [size] square. */
        private class Content(val size: Int, val minX: Int, val minY: Int, val width: Int, val height: Int) {
            /** Maps the box onto the square [from]..[to], keeping its proportions. */
            fun place(kind: Kind, plate: Int, from: Float, to: Float, cover: Boolean): LegacyIconFit {
                val span = to - from
                val scale = if (cover) max(span / width, span / height) else min(span / width, span / height)
                val contentLeft = from + (span - width * scale) / 2f
                val contentTop = from + (span - height * scale) / 2f
                val left = contentLeft - minX * scale
                val top = contentTop - minY * scale
                return LegacyIconFit(kind, plate, left, top, left + size * scale, top + size * scale)
            }
        }

        private class Edge(val color: Int, val uniform: Boolean)

        /**
         * Colour just inside the picture's outline, sampled all the way around, and whether
         * that colour is the same everywhere.
         */
        private fun edgeColor(pixels: IntArray, size: Int, minX: Int, minY: Int, maxX: Int, maxY: Int): Edge {
            val inward = max(1, size / 40)
            val samples = ArrayList<Int>()

            fun sampleRow(y: Int, range: IntProgression) {
                val row = y * size
                for (x in range) {
                    if ((pixels[row + x] ushr 24) >= OPAQUE_ALPHA) {
                        val inside = (x + inward * range.step).coerceIn(minX, maxX)
                        samples += pixels[row + inside]
                        return
                    }
                }
            }

            fun sampleColumn(x: Int, range: IntProgression) {
                for (y in range) {
                    if ((pixels[y * size + x] ushr 24) >= OPAQUE_ALPHA) {
                        val inside = (y + inward * range.step).coerceIn(minY, maxY)
                        samples += pixels[inside * size + x]
                        return
                    }
                }
            }

            val step = max(1, size / 48)
            for (y in minY..maxY step step) {
                sampleRow(y, minX..maxX)
                sampleRow(y, maxX downTo minX)
            }
            for (x in minX..maxX step step) {
                sampleColumn(x, minY..maxY)
                sampleColumn(x, maxY downTo minY)
            }
            val solid = samples.filter { (it ushr 24) >= OPAQUE_ALPHA }
            if (solid.isEmpty()) return Edge(NEUTRAL_PLATE, uniform = false)

            val red = solid.sumOf { (it shr 16) and 0xFF } / solid.size
            val green = solid.sumOf { (it shr 8) and 0xFF } / solid.size
            val blue = solid.sumOf { it and 0xFF } / solid.size
            val deviation = solid.sumOf {
                abs(((it shr 16) and 0xFF) - red) + abs(((it shr 8) and 0xFF) - green) + abs((it and 0xFF) - blue)
            } / (3f * solid.size)
            val color = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
            return Edge(color, uniform = deviation <= UNIFORM_DEVIATION)
        }
    }
}
