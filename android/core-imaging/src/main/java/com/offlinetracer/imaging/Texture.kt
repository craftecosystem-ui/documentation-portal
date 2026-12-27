package com.offlinetracer.imaging

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

object Texture {

    private val FILTERED_KINDS = setOf("TEXTURED", "SMOOTH_OBJECT", "PHOTOGRAPH")

    private const val OCTAVE = 1 shl 23

    private const val VALLEY_REACH = 3

    class Outcome(@JvmField val mask: Mask, @JvmField val dropped: Int)

    private class Split(val bin: Int, val gap: Double)

    fun filters(kind: String?): Boolean = kind != null && kind in FILTERED_KINDS

    fun separate(skeleton: Mask, ink: Mask, gray: GrayF): Outcome {
        val strengths = edgeStrengths(skeleton, ink, gray)
        val pixels = measuredPixels(strengths)
        val kept = Outcome(skeleton, 0)
        if (pixels.size < NoiseSpec.TEXTURE_MIN_PIXELS) return kept
        val levels = lineLevels(strengths, pixels, skeleton.width, skeleton.height)
        val cut = textureCut(levels) ?: return kept
        val weak = shortRuns(weakPixels(skeleton, pixels, levels, cut)) ?: return kept
        val mask = trimCuts(skeleton, weak)
        return Outcome(mask, Components.label(skeleton.subtract(mask), 8).count)
    }

    fun describe(dropped: Int): String {
        val lines = if (dropped == 1) "1 line" else "$dropped lines"
        return "Left out $lines as faint as the surface texture. " +
            "Set \"Ignore surface texture\" to Off to trace every line."
    }

    private fun measuredPixels(strengths: FloatArray): IntArray {
        val out = IntArray(strengths.count { it > 0f })
        var n = 0
        for (i in strengths.indices) if (strengths[i] > 0f) out[n++] = i
        return out
    }

    private fun edgeReach(ink: Mask, x: Int, y: Int): Int {
        var reach = NoiseSpec.TEXTURE_REACH
        while (reach <= NoiseSpec.TEXTURE_REACH_MAX) {
            if (!isSolid(ink, x, y, reach)) return reach
            reach *= 2
        }
        return 0
    }

    private fun isSolid(ink: Mask, x: Int, y: Int, reach: Int): Boolean {
        for (ny in max(0, y - reach)..min(ink.height - 1, y + reach)) {
            for (nx in max(0, x - reach)..min(ink.width - 1, x + reach)) {
                val dx = nx - x
                val dy = ny - y
                if (dx * dx + dy * dy <= reach * reach && !ink[nx, ny]) return false
            }
        }
        return true
    }

    private fun edgeStrengths(skeleton: Mask, ink: Mask, gray: GrayF): FloatArray {
        val w = gray.width
        val h = gray.height
        val g = Convolve.gradients(Convolve.gaussianBlur(gray, NoiseSpec.TEXTURE_BLUR_SIGMA.toFloat()), GradientOp.SCHARR)
        val gx = g.gx.data
        val gy = g.gy.data
        val out = FloatArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                if (!skeleton[x, y]) continue
                val reach = edgeReach(ink, x, y)
                if (reach == 0) continue
                var strongest = NoiseSpec.TEXTURE_FLOOR
                for (ny in max(0, y - reach)..min(h - 1, y + reach)) {
                    for (nx in max(0, x - reach)..min(w - 1, x + reach)) {
                        val dx = nx - x
                        val dy = ny - y
                        if (dx * dx + dy * dy > reach * reach) continue
                        val j = ny * w + nx
                        val v = gx[j].toDouble() * gx[j].toDouble() + gy[j].toDouble() * gy[j].toDouble()
                        if (v > strongest) strongest = v
                    }
                }
                out[y * w + x] = strongest.toFloat()
            }
        }
        return out
    }

    private fun lineLevels(strengths: FloatArray, pixels: IntArray, w: Int, h: Int): IntArray {
        val span = 2 * NoiseSpec.TEXTURE_WINDOW + 1
        val near = IntArray(span * span)
        val values = FloatArray(span * span)
        val seen = IntArray(w * h)
        val levels = IntArray(pixels.size)
        for (k in pixels.indices) {
            near[0] = pixels[k]
            seen[pixels[k]] = k + 1
            var from = 0
            var n = 1
            var step = 0
            while (step < NoiseSpec.TEXTURE_WINDOW && from < n) {
                val until = n
                while (from < until) {
                    val y = near[from] / w
                    val x = near[from] - y * w
                    for (ny in max(0, y - 1)..min(h - 1, y + 1)) {
                        for (nx in max(0, x - 1)..min(w - 1, x + 1)) {
                            val j = ny * w + nx
                            if (strengths[j] == 0f || seen[j] == k + 1) continue
                            seen[j] = k + 1
                            near[n++] = j
                        }
                    }
                    from++
                }
                step++
            }
            for (i in 0 until n) values[i] = strengths[near[i]]
            values.sort(0, n)
            levels[k] = values[n shr 1].toRawBits()
        }
        return levels
    }

    private fun textureCut(levels: IntArray): Int? {
        val bins = NoiseSpec.TEXTURE_BINS
        var lo = levels[0]
        var hi = levels[0]
        for (level in levels) {
            if (level < lo) lo = level
            if (level > hi) hi = level
        }
        val span = (hi - lo).toLong()
        if (span < bins) return null
        val counts = DoubleArray(bins)
        for (level in levels) counts[min(bins - 1L, (level - lo) * bins.toLong() / span).toInt()] += 1.0
        val split = otsuSplit(counts, levels.size)
        if (split.gap * span < NoiseSpec.TEXTURE_MIN_OCTAVES * OCTAVE * bins) return null
        if (!hasValley(counts, split.bin)) return null
        return lo + (((split.bin + 1) * span + bins - 1) / bins).toInt()
    }

    private fun otsuSplit(counts: DoubleArray, total: Int): Split {
        var sum = 0.0
        for (b in counts.indices) sum += b * counts[b]
        var below = 0.0
        var belowSum = 0.0
        var best = 0.0
        var bin = 0
        var gap = 0.0
        for (b in 0 until counts.size - 1) {
            below += counts[b]
            belowSum += b * counts[b]
            val above = total - below
            if (below == 0.0 || above == 0.0) continue
            val distance = (sum - belowSum) / above - belowSum / below
            val spread = below * above * distance * distance
            if (spread > best) {
                best = spread
                bin = b
                gap = distance
            }
        }
        return Split(bin, gap)
    }

    private fun hasValley(counts: DoubleArray, split: Int): Boolean {
        val smooth = DoubleArray(counts.size)
        for (b in counts.indices) {
            for (k in -VALLEY_REACH..VALLEY_REACH) {
                if (b + k < 0 || b + k >= counts.size) continue
                smooth[b] += (VALLEY_REACH + 1 - abs(k)) * counts[b + k]
            }
        }
        var low = 0
        for (b in 1..split) if (smooth[b] > smooth[low]) low = b
        var high = split + 1
        for (b in split + 2 until smooth.size) if (smooth[b] >= smooth[high]) high = b
        var floor = smooth[low]
        for (b in low..high) if (smooth[b] < floor) floor = smooth[b]
        return floor <= (1 - NoiseSpec.TEXTURE_MIN_VALLEY) * min(smooth[low], smooth[high])
    }

    private fun weakPixels(skeleton: Mask, pixels: IntArray, levels: IntArray, cut: Int): Mask {
        val weak = skeleton.blank()
        for (k in pixels.indices) if (levels[k] < cut) weak.data[pixels[k]] = true
        return weak
    }

    private fun shortRuns(weak: Mask): Mask? {
        val w = weak.width
        val h = weak.height
        val pieces = Components.label(weak, 8)
        val breaks = IntArray(pieces.count + 1)
        var total = 0
        var totalBreaks = 0
        for (i in weak.data.indices) {
            if (!weak.data[i]) continue
            total++
            if (Thinning.crossing(weak.data, w, h, i) == 2) continue
            breaks[pieces.labels[i]]++
            totalBreaks++
        }
        if (total > NoiseSpec.TEXTURE_MAX_RUN * max(1, totalBreaks)) return null
        val out = weak.copy()
        for (i in out.data.indices) {
            if (!out.data[i]) continue
            val piece = pieces.labels[i]
            if (pieces.area[piece] >= NoiseSpec.TEXTURE_LONG_RUN * max(1, breaks[piece])) out.data[i] = false
        }
        return out
    }

    private fun trimCuts(skeleton: Mask, weak: Mask): Mask {
        val w = skeleton.width
        val h = skeleton.height
        val strong = skeleton.subtract(weak)
        val cuts = skeleton.blank()
        for (y in 0 until h) {
            for (x in 0 until w) {
                if (!weak[x, y]) continue
                for (ny in max(0, y - 1)..min(h - 1, y + 1)) {
                    for (nx in max(0, x - 1)..min(w - 1, x + 1)) {
                        cuts[nx, ny] = strong[nx, ny]
                    }
                }
            }
        }
        return Thinning.pruneSpurs(strong, NoiseSpec.TEXTURE_STUB, starts = cuts)
    }
}
