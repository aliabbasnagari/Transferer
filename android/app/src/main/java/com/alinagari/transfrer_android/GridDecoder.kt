package com.alinagari.transfrer_android

/**
 * Locates the bit grid inside a grayscale frame and samples its cells.
 *
 * Pure Kotlin (no Android imports) so the algorithm can be unit tested on the JVM.
 * Coordinates are expressed in the pixels of the supplied luminance array, which the
 * caller is expected to have already rotated into display orientation.
 *
 * The sender paints flat black (bit 1) and white (bit 0) cells inside a white frame on a
 * dark background, so detection looks for the largest bright structure with the right
 * aspect ratio that actually contains black/white cell boundaries.
 */
object GridDecoder {

    const val COLS = 2
    const val ROWS = 4
    const val BITS_PER_FRAME = COLS * ROWS

    /** Orientation of the sender's grid as seen by the camera. */
    enum class Orientation {
        NORMAL,
        ROT90,
        ROT180,
        ROT270;

        fun next(): Orientation = values()[(ordinal + 1) % values().size]

        /** True when the grid appears turned on its side, i.e. the region is transposed. */
        val isTransposed: Boolean
            get() = this == ROT90 || this == ROT270
    }

    data class Region(val left: Int, val top: Int, val width: Int, val height: Int) {
        val right: Int get() = left + width
        val bottom: Int get() = top + height
        val area: Int get() = width * height
        val aspect: Float get() = if (height == 0) 0f else width.toFloat() / height
    }

    data class DecodedFrame(
        val bits: IntArray,
        val region: Region,
        val cellMeans: IntArray,
        val contrast: Int
    ) {
        val byte: Int
            get() {
                var value = 0
                for (bit in bits) value = (value shl 1) or (bit and 1)
                return value and 0xFF
            }
    }

    private const val BLOCK_SIZE = 8

    /** A block with this much of both extremes sits on a cell boundary. */
    private const val BIMODAL_RATIO = 0.10f

    private const val BRIGHT_BLOCK_RATIO = 0.3f

    private const val MIN_AREA_RATIO = 0.012f
    private const val MAX_AREA_RATIO = 0.85f

    /** A grid whose cells are darker than this (relative to the frame) is noise. */
    private const val MIN_CELL_CONTRAST = 45

    /** A block that is almost entirely one colour. */
    private const val UNIFORM_RATIO = 0.85f

    /** Fractions used when checking that a candidate is mostly flat cells. */
    private const val UNIFORM_BLOCK_DIVISOR = 4

    /**
     * Finds the bounding box of the bit grid, or null when nothing grid-like is visible.
     */
    fun detect(luma: IntArray, width: Int, height: Int, blockSize: Int = BLOCK_SIZE): Region? {
        if (width < blockSize * 3 || height < blockSize * 3) return null

        val blocksX = width / blockSize
        val blocksY = height / blockSize
        if (blocksX < 3 || blocksY < 3) return null

        val (brightCut, darkCut) = adaptiveThresholds(luma)

        val blockCount = blocksX * blocksY
        val brightFrac = FloatArray(blockCount)
        val darkFrac = FloatArray(blockCount)
        val bimodal = BooleanArray(blockCount)
        val uniform = BooleanArray(blockCount)

        for (by in 0 until blocksY) {
            for (bx in 0 until blocksX) {
                val left = bx * blockSize
                val top = by * blockSize
                var bright = 0
                var dark = 0
                for (y in top until top + blockSize) {
                    val rowOffset = y * width
                    for (x in left until left + blockSize) {
                        val v = luma[rowOffset + x] and 0xFF
                        if (v >= brightCut) bright++ else if (v <= darkCut) dark++
                    }
                }
                val pixels = blockSize * blockSize
                val brightRatio = bright.toFloat() / pixels
                val darkRatio = dark.toFloat() / pixels
                brightFrac[by * blocksX + bx] = brightRatio
                darkFrac[by * blocksX + bx] = darkRatio
                bimodal[by * blocksX + bx] =
                    brightRatio >= BIMODAL_RATIO && darkRatio >= BIMODAL_RATIO
                uniform[by * blocksX + bx] =
                    brightRatio >= UNIFORM_RATIO || darkRatio >= UNIFORM_RATIO
            }
        }

        val best = bestCandidate(width, height, blockSize, blocksX, blocksY, brightFrac, uniform)
        if (best != null) return best
        return fallbackRegion(blocksX, blocksY, blockSize, bimodal, uniform, width, height)
    }

    private fun adaptiveThresholds(luma: IntArray): Pair<Int, Int> {
        val histogram = IntArray(256)
        for (v in luma) histogram[v and 0xFF]++
        val total = luma.size
        if (total == 0) return 185 to 70

        val lo = percentile(histogram, total, 0.05)
        val hi = percentile(histogram, total, 0.95)
        val span = (hi - lo).coerceAtLeast(1)
        // Relative to the frame, so a dim or bright scene still separates cells from background.
        val bright = maxOf((lo + 0.60f * span).toInt(), (hi * 0.55f).toInt()).coerceIn(0, 255)
        val dark = (lo + 0.28f * span).toInt().coerceIn(0, (bright - 1).coerceAtLeast(0))
        return bright to dark
    }

    private fun percentile(histogram: IntArray, total: Int, fraction: Double): Int {
        val target = (total * fraction).toInt()
        var cumulative = 0
        for (value in histogram.indices) {
            cumulative += histogram[value]
            if (cumulative >= target) return value
        }
        return 255
    }

    /** Largest bright structure that looks like a framed grid. */
    private fun bestCandidate(
        width: Int,
        height: Int,
        blockSize: Int,
        blocksX: Int,
        blocksY: Int,
        brightFrac: FloatArray,
        uniform: BooleanArray
    ): Region? {
        val visited = BooleanArray(blocksX * blocksY)
        val stack = IntArray(blocksX * blocksY)
        var best: Region? = null

        for (start in brightFrac.indices) {
            if (visited[start] || brightFrac[start] < BRIGHT_BLOCK_RATIO) continue

            var stackSize = 0
            stack[stackSize++] = start
            visited[start] = true

            var minBx = blocksX
            var minBy = blocksY
            var maxBx = -1
            var maxBy = -1

            while (stackSize > 0) {
                val index = stack[--stackSize]
                val bx = index % blocksX
                val by = index / blocksX
                if (bx < minBx) minBx = bx
                if (by < minBy) minBy = by
                if (bx > maxBx) maxBx = bx
                if (by > maxBy) maxBy = by

                for (offset in NEIGHBOURS) {
                    val nx = bx + offset[0]
                    val ny = by + offset[1]
                    if (nx < 0 || ny < 0 || nx >= blocksX || ny >= blocksY) continue
                    val neighbour = ny * blocksX + nx
                    if (visited[neighbour] || brightFrac[neighbour] < BRIGHT_BLOCK_RATIO) continue
                    visited[neighbour] = true
                    stack[stackSize++] = neighbour
                }
            }

            if (maxBx < minBx || maxBy < minBy) continue

            val region = Region(
                minBx * blockSize,
                minBy * blockSize,
                (maxBx - minBx + 1) * blockSize,
                (maxBy - minBy + 1) * blockSize
            ).clampTo(width, height)
            if (!isGridLike(region, blocksX, blocksY, blockSize, uniform)) continue
            if (best == null || region.area > best!!.area) best = region
        }

        return best
    }

    /**
     * Fallback for senders without a bright frame: build a correctly proportioned box
     * around the detected cell boundaries.
     */
    private fun fallbackRegion(
        blocksX: Int,
        blocksY: Int,
        blockSize: Int,
        bimodal: BooleanArray,
        uniform: BooleanArray,
        width: Int,
        height: Int
    ): Region? {
        var minBx = blocksX
        var minBy = blocksY
        var maxBx = -1
        var maxBy = -1
        for (by in 0 until blocksY) {
            for (bx in 0 until blocksX) {
                if (!bimodal[by * blocksX + bx]) continue
                if (bx < minBx) minBx = bx
                if (by < minBy) minBy = by
                if (bx > maxBx) maxBx = bx
                if (by > maxBy) maxBy = by
            }
        }
        if (maxBx < minBx || maxBy < minBy) return null

        val boundsWidth = (maxBx - minBx + 1) * blockSize
        val boundsHeight = (maxBy - minBy + 1) * blockSize
        val centerX = (minBx * blockSize + boundsWidth / 2).toFloat()
        val centerY = (minBy * blockSize + boundsHeight / 2).toFloat()

        // The grid is twice as tall as it is wide, so derive the short side from the long one.
        var gridHeight = maxOf(boundsHeight * 2, boundsWidth * 4).toFloat() * 1.25f
        var gridWidth = gridHeight / 2
        if (gridWidth > width) {
            gridWidth = width.toFloat()
            gridHeight = gridWidth * 2
        }
        if (gridHeight > height) {
            gridHeight = height.toFloat()
            gridWidth = gridHeight / 2
        }

        val region = Region(
            (centerX - gridWidth / 2).toInt(),
            (centerY - gridHeight / 2).toInt(),
            gridWidth.toInt(),
            gridHeight.toInt()
        ).clampTo(width, height)

        return if (isGridLike(region, blocksX, blocksY, blockSize, uniform)) region else null
    }

    /**
     * A grid candidate must have the right proportions and either visible black/white
     * boundaries or cells that are all one colour (a frame of uniform bytes).
     */
    private fun isGridLike(
        region: Region,
        blocksX: Int,
        blocksY: Int,
        blockSize: Int,
        uniform: BooleanArray
    ): Boolean {
        val frameArea = (blocksX * blockSize) * (blocksY * blockSize)
        if (frameArea <= 0) return false
        val ratio = region.area.toFloat() / frameArea
        if (ratio < MIN_AREA_RATIO || ratio > MAX_AREA_RATIO) return false
        if (!matchesExpectedAspect(region)) return false

        val startBx = (region.left / blockSize).coerceIn(0, blocksX - 1)
        val startBy = (region.top / blockSize).coerceIn(0, blocksY - 1)
        val endBx = ((region.right - 1) / blockSize).coerceIn(0, blocksX - 1)
        val endBy = ((region.bottom - 1) / blockSize).coerceIn(0, blocksY - 1)

        var blocks = 0
        var flat = 0
        for (by in startBy..endBy) {
            for (bx in startBx..endBx) {
                blocks++
                if (uniform[by * blocksX + bx]) flat++
            }
        }
        if (blocks == 0) return false

        return flat * UNIFORM_BLOCK_DIVISOR >= blocks
    }

    private fun matchesExpectedAspect(region: Region): Boolean {
        val expected = COLS.toFloat() / ROWS
        val inverted = 1f / expected
        val aspect = region.aspect
        return kotlin.math.abs(aspect - expected) <= 0.7f * expected ||
            kotlin.math.abs(aspect - inverted) <= 0.7f * inverted
    }

    private fun Region.clampTo(width: Int, height: Int): Region {
        val left = left.coerceIn(0, (width - 1).coerceAtLeast(0))
        val top = top.coerceIn(0, (height - 1).coerceAtLeast(0))
        val right = right.coerceIn(left + 1, width)
        val bottom = bottom.coerceIn(top + 1, height)
        return Region(left, top, right - left, bottom - top)
    }

    /**
     * Samples the [cols] x [rows] cells of [region] and returns the bits in sender order
     * (row major, most significant bit first), corrected for [orientation].
     */
    fun sample(
        luma: IntArray,
        width: Int,
        height: Int,
        region: Region,
        orientation: Orientation = Orientation.NORMAL,
        cols: Int = COLS,
        rows: Int = ROWS,
        invertPolarity: Boolean = false
    ): DecodedFrame? {
        if (region.width <= 0 || region.height <= 0) return null

        // In a transposed view the physical grid is turned on its side.
        val physCols = if (orientation.isTransposed) rows else cols
        val physRows = if (orientation.isTransposed) cols else rows

        val cellW = region.width / physCols
        val cellH = region.height / physRows
        if (cellW < 3 || cellH < 3) return null

        val total = physRows * physCols
        val means = IntArray(total)

        for (pr in 0 until physRows) {
            for (pc in 0 until physCols) {
                val left = region.left + pc * cellW
                val top = region.top + pr * cellH
                // Sample the middle of the cell to ignore borders and glare.
                val insetX = cellW / 4
                val insetY = cellH / 4
                val x0 = (left + insetX).coerceIn(0, width - 1)
                val x1 = (left + cellW - insetX).coerceIn(x0 + 1, width)
                val y0 = (top + insetY).coerceIn(0, height - 1)
                val y1 = (top + cellH - insetY).coerceIn(y0 + 1, height)

                var sum = 0
                var count = 0
                for (y in y0 until y1) {
                    val rowOffset = y * width
                    for (x in x0 until x1) {
                        sum += luma[rowOffset + x] and 0xFF
                        count++
                    }
                }
                means[pr * physCols + pc] = if (count == 0) 0 else sum / count
            }
        }

        var min = 255
        var max = 0
        for (m in means) {
            if (m < min) min = m
            if (m > max) max = m
        }
        val contrast = max - min
        // Cells of one colour only (a frame of 0x00 or 0xFF) carry no local contrast, so
        // fall back to the luminance split of the whole frame.
        val threshold = if (contrast >= MIN_CELL_CONTRAST) {
            min + contrast / 2
        } else {
            val (brightCut, darkCut) = adaptiveThresholds(luma)
            (brightCut + darkCut) / 2
        }
        val bits = IntArray(cols * rows)
        for (pr in 0 until physRows) {
            for (pc in 0 until physCols) {
                val bright = means[pr * physCols + pc] > threshold
                val bit = if (bright) 0 else 1
                val index = senderIndex(pr, pc, physCols, orientation)
                if (index in bits.indices) {
                    bits[index] = if (invertPolarity) 1 - bit else bit
                }
            }
        }

        return DecodedFrame(bits, region, means, contrast)
    }

    /** Maps a physical cell of the captured view back to the sender's cell order. */
    private fun senderIndex(
        physRow: Int,
        physCol: Int,
        physCols: Int,
        orientation: Orientation
    ): Int {
        return when (orientation) {
            Orientation.NORMAL -> physRow * physCols + physCol
            Orientation.ROT180 -> BITS_PER_FRAME - 1 - (physRow * physCols + physCol)
            Orientation.ROT90 -> (ROWS - 1 - physCol) * COLS + physRow
            Orientation.ROT270 -> physCol * COLS + (COLS - 1 - physRow)
        }
    }

    /** Convenience: detect then sample in one call. */
    fun decodeFrame(
        luma: IntArray,
        width: Int,
        height: Int,
        orientation: Orientation = Orientation.NORMAL,
        manualRegion: Region? = null
    ): DecodedFrame? {
        val region = manualRegion ?: detect(luma, width, height) ?: return null
        return sample(luma, width, height, region, orientation)
    }

    private val NEIGHBOURS = arrayOf(
        intArrayOf(1, 0),
        intArrayOf(-1, 0),
        intArrayOf(0, 1),
        intArrayOf(0, -1)
    )
}