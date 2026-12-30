package com.alinagari.transfrer_android

/**
 * Finds the bit grid in a grayscale image and reads it.
 *
 * The grid is a square with a solid black border on a white background. Every large
 * dark shape with four corners is a candidate; it is perspective corrected and sampled,
 * and only a frame whose CRC matches is accepted. That makes rotation, tilt and
 * mirroring irrelevant and keeps background clutter from producing data.
 *
 * Pure Kotlin (no Android imports) so it can be unit tested on the JVM. An instance
 * reuses its buffers between camera frames and must stay on one thread.
 */
class GridDecoder {

    /** [corners] are x0,y0 .. x3,y3 in image pixels; [frame] is null when unreadable. */
    class Detection(val corners: FloatArray, val frame: ByteArray?)

    private class Candidate(val corners: FloatArray, val boxArea: Int)

    private var integral = IntArray(0)
    private var dark = BooleanArray(0)
    private var queue = IntArray(0)

    /** Best detection in the image, or null when no grid is visible. */
    fun decode(luma: IntArray, width: Int, height: Int): Detection? {
        if (width < MIN_SIDE || height < MIN_SIDE) return null
        if (dark.size < width * height) {
            integral = IntArray((width + 1) * (height + 1))
            dark = BooleanArray(width * height)
            queue = IntArray(width * height)
        }

        var unreadable: Detection? = null
        // Local contrast first; a single global split catches what that misses.
        for (pass in 0..1) {
            if (pass == 0) markLocallyDark(luma, width, height) else markGloballyDark(luma, width, height)
            for (candidate in findCandidates(width, height)) {
                for (grid in FrameCodec.GRIDS) {
                    val values = sampleCells(luma, width, height, candidate.corners, grid + 2) ?: continue
                    val level = otsu(values)
                    if (!hasBorder(values, level, grid + 2)) continue
                    val frame = read(values, level, grid)
                    if (frame != null) return Detection(candidate.corners, frame)
                    if (unreadable == null) unreadable = Detection(candidate.corners, null)
                }
            }
        }
        return unreadable
    }

    private fun markLocallyDark(luma: IntArray, width: Int, height: Int) {
        val stride = width + 1
        integral.fill(0, 0, stride)
        for (y in 0 until height) {
            var row = 0
            integral[(y + 1) * stride] = 0
            for (x in 0 until width) {
                row += luma[y * width + x]
                integral[(y + 1) * stride + x + 1] = integral[y * stride + x + 1] + row
            }
        }

        val radius = minOf(width, height) / 8
        for (y in 0 until height) {
            val top = maxOf(0, y - radius)
            val bottom = minOf(height, y + radius + 1)
            for (x in 0 until width) {
                val left = maxOf(0, x - radius)
                val right = minOf(width, x + radius + 1)
                val area = (right - left) * (bottom - top)
                val sum = integral[bottom * stride + right] - integral[top * stride + right] -
                    integral[bottom * stride + left] + integral[top * stride + left]
                dark[y * width + x] = (luma[y * width + x] + LOCAL_OFFSET) * area < sum
            }
        }
    }

    private fun markGloballyDark(luma: IntArray, width: Int, height: Int) {
        val histogram = IntArray(256)
        for (i in 0 until width * height) histogram[luma[i]]++
        val level = otsu(histogram, width * height)
        for (i in 0 until width * height) dark[i] = luma[i] <= level
    }

    /** Connected dark shapes that have four usable corners, biggest first. */
    private fun findCandidates(width: Int, height: Int): List<Candidate> {
        val found = ArrayList<Candidate>()
        val size = width * height
        var tail = 0

        // `dark` doubles as the visited marker: pixels are cleared as they are queued.
        for (start in 0 until size) {
            if (!dark[start]) continue
            val first = tail
            var head = tail
            dark[start] = false
            queue[tail++] = start
            var minX = width
            var maxX = 0
            var minY = height
            var maxY = 0

            while (head < tail) {
                val index = queue[head++]
                val x = index % width
                val y = index / width
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                if (x > 0 && dark[index - 1]) { dark[index - 1] = false; queue[tail++] = index - 1 }
                if (x < width - 1 && dark[index + 1]) { dark[index + 1] = false; queue[tail++] = index + 1 }
                if (y > 0 && dark[index - width]) { dark[index - width] = false; queue[tail++] = index - width }
                if (y < height - 1 && dark[index + width]) { dark[index + width] = false; queue[tail++] = index + width }
            }

            val boxWidth = maxX - minX + 1
            val boxHeight = maxY - minY + 1
            if (boxWidth < MIN_SIDE || boxHeight < MIN_SIDE) continue
            val corners = corners(width, first, tail, (minX + maxX) / 2f, (minY + maxY) / 2f) ?: continue
            found.add(Candidate(corners, boxWidth * boxHeight))
        }

        found.sortByDescending { it.boxArea }
        return found.take(MAX_CANDIDATES)
    }

    /**
     * Extreme points of the shape in `queue[from until to]`: the farthest from the
     * centre, the farthest from that one, then the farthest on each side of the diagonal.
     */
    private fun corners(width: Int, from: Int, to: Int, cx: Float, cy: Float): FloatArray? {
        fun farthest(px: Float, py: Float): Int {
            var best = queue[from]
            var bestDistance = -1f
            for (i in from until to) {
                val dx = queue[i] % width - px
                val dy = queue[i] / width - py
                val distance = dx * dx + dy * dy
                if (distance > bestDistance) {
                    bestDistance = distance
                    best = queue[i]
                }
            }
            return best
        }

        val a = farthest(cx, cy)
        val ax = (a % width).toFloat()
        val ay = (a / width).toFloat()
        val c = farthest(ax, ay)
        val cX = (c % width).toFloat()
        val cY = (c / width).toFloat()

        var b = a
        var d = a
        var most = 0f
        var least = 0f
        for (i in from until to) {
            val cross = (cX - ax) * (queue[i] / width - ay) - (cY - ay) * (queue[i] % width - ax)
            if (cross > most) {
                most = cross
                b = queue[i]
            }
            if (cross < least) {
                least = cross
                d = queue[i]
            }
        }

        // Cross products are twice the triangle areas on either side of the diagonal.
        val minHalf = (MIN_SIDE * MIN_SIDE) * 0.5f
        if (most < minHalf || -least < minHalf) return null

        return floatArrayOf(
            ax, ay,
            (b % width).toFloat(), (b / width).toFloat(),
            cX, cY,
            (d % width).toFloat(), (d / width).toFloat()
        )
    }

    /** Mean brightness of every cell after mapping the unit square onto [q]. */
    private fun sampleCells(
        luma: IntArray, width: Int, height: Int, q: FloatArray, total: Int
    ): IntArray? {
        val h = homography(q) ?: return null
        val values = IntArray(total * total)
        for (row in 0 until total) {
            for (col in 0 until total) {
                var sum = 0
                for (offset in SAMPLE_OFFSETS) {
                    val u = (col + offset[0]) / total
                    val v = (row + offset[1]) / total
                    val w = h[6] * u + h[7] * v + 1f
                    val x = ((h[0] * u + h[1] * v + h[2]) / w).toInt().coerceIn(0, width - 1)
                    val y = ((h[3] * u + h[4] * v + h[5]) / w).toInt().coerceIn(0, height - 1)
                    sum += luma[y * width + x]
                }
                values[row * total + col] = sum / SAMPLE_OFFSETS.size
            }
        }
        return values
    }

    /** Projective transform taking (0,0),(1,0),(1,1),(0,1) to the four corners. */
    private fun homography(q: FloatArray): FloatArray? {
        val dx1 = q[2] - q[4]
        val dy1 = q[3] - q[5]
        val dx2 = q[6] - q[4]
        val dy2 = q[7] - q[5]
        val sx = q[0] - q[2] + q[4] - q[6]
        val sy = q[1] - q[3] + q[5] - q[7]
        val det = dx1 * dy2 - dx2 * dy1
        if (det == 0f) return null
        val g = (sx * dy2 - dx2 * sy) / det
        val k = (dx1 * sy - sx * dy1) / det
        return floatArrayOf(
            q[2] - q[0] + g * q[2], q[6] - q[0] + k * q[6], q[0],
            q[3] - q[1] + g * q[3], q[7] - q[1] + k * q[7], q[1],
            g, k
        )
    }

    private fun isRing(index: Int, total: Int): Boolean {
        val row = index / total
        val col = index % total
        return row == 0 || col == 0 || row == total - 1 || col == total - 1
    }

    private fun hasBorder(values: IntArray, level: Int, total: Int): Boolean {
        var ring = 0
        var black = 0
        for (i in values.indices) {
            if (!isRing(i, total)) continue
            ring++
            if (values[i] <= level) black++
        }
        return black >= ring * 0.85f
    }

    /** Tries both thresholds in all eight orientations; the CRC picks the right one. */
    private fun read(values: IntArray, level: Int, grid: Int): ByteArray? {
        val total = grid + 2
        val data = IntArray(grid * grid) { values[(it / grid + 1) * total + it % grid + 1] }
        val ring = values.filterIndexed { i, _ -> isRing(i, total) }.sorted()
        val white = data.sortedArray()[data.size * 9 / 10]
        val cells = BooleanArray(grid * grid)

        for (threshold in intArrayOf(level, (ring[ring.size / 2] + white) / 2)) {
            for (orientation in 0 until 8) {
                for (row in 0 until grid) {
                    for (col in 0 until grid) {
                        var r = if (orientation and 1 != 0) grid - 1 - row else row
                        var c = if (orientation and 2 != 0) grid - 1 - col else col
                        if (orientation and 4 != 0) r = c.also { c = r }
                        cells[row * grid + col] = data[r * grid + c] <= threshold
                    }
                }
                val frame = FrameCodec.cellsToFrame(cells, grid)
                if (FrameCodec.isValidFrame(frame)) return frame
            }
        }
        return null
    }

    private fun otsu(values: IntArray): Int {
        val histogram = IntArray(256)
        for (v in values) histogram[v]++
        return otsu(histogram, values.size)
    }

    /** The level that best separates the histogram into dark and bright. */
    private fun otsu(histogram: IntArray, count: Int): Int {
        var totalSum = 0L
        for (v in 0..255) totalSum += v.toLong() * histogram[v]

        var below = 0
        var belowSum = 0L
        var best = 0.0
        var first = 127
        var last = 127
        for (v in 0..255) {
            below += histogram[v]
            belowSum += v.toLong() * histogram[v]
            val above = count - below
            if (below == 0 || above == 0) continue
            val gap = belowSum.toDouble() / below - (totalSum - belowSum).toDouble() / above
            val score = gap * gap * below * above
            if (score > best) {
                best = score
                first = v
                last = v
            } else if (score == best) {
                last = v
            }
        }
        return (first + last) / 2
    }

    private companion object {
        /** A grid needs at least three pixels per cell. */
        const val MIN_SIDE = (FrameCodec.STANDARD + 2) * 3
        const val MAX_CANDIDATES = 8
        const val LOCAL_OFFSET = 10

        val SAMPLE_OFFSETS = arrayOf(
            floatArrayOf(0.5f, 0.5f),
            floatArrayOf(0.35f, 0.35f),
            floatArrayOf(0.65f, 0.35f),
            floatArrayOf(0.35f, 0.65f),
            floatArrayOf(0.65f, 0.65f)
        )
    }
}
