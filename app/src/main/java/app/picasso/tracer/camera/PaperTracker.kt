package app.picasso.tracer.camera

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** A small black-and-white picture, brightness 0..255. */
class GrayImage(val width: Int, val height: Int, val pixels: FloatArray) {
    init {
        require(pixels.size == width * height)
    }

    /** Half the size, each pixel the average of four. */
    fun halved(): GrayImage {
        val w = width / 2
        val h = height / 2
        val out = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val i = 2 * y * width + 2 * x
            out[y * w + x] = (pixels[i] + pixels[i + 1] + pixels[i + width] + pixels[i + width + 1]) / 4
        }
        return GrayImage(w, h, out)
    }

    /** Brightness between pixels, or NaN outside. */
    fun at(x: Float, y: Float): Float {
        if (!(x >= 0f && y >= 0f && x < width - 1 && y < height - 1)) return Float.NaN
        val ix = x.toInt()
        val iy = y.toInt()
        val fx = x - ix
        val fy = y - iy
        val i = iy * width + ix
        val top = pixels[i] + (pixels[i + 1] - pixels[i]) * fx
        val bottom = pixels[i + width] + (pixels[i + width + 1] - pixels[i + width]) * fx
        return top + (bottom - top) * fy
    }
}

/**
 * Follows a flat scene through the camera picture alone, for phones without ARCore: the drawing, the
 * paper's edges and the table around it. Every picture is compared with one kept picture, never with
 * the one just before it, so small errors can't add up.
 *
 * Pure math on small pictures; [PaperWatcher] feeds it.
 */
class PaperTracker {
    /** Where the kept picture's content is in the latest one, and how sure that is. */
    class Match(val warp: ScreenWarp, val points: Int, val share: Float)

    private var kept: List<GrayImage> = emptyList()
    private var spots: FloatArray = FloatArray(0)
    private var last = ScreenWarp.IDENTITY

    /** How many recognisable spots the kept picture has. Blank paper has none. */
    val spotCount: Int get() = spots.size / 2

    fun keep(image: GrayImage) {
        kept = pyramid(image)
        spots = findSpots(image)
        last = ScreenWarp.IDENTITY
    }

    /** Finds the kept picture in [image]; null when it can't be recognised. */
    fun find(image: GrayImage): Match? {
        if (spotCount < MIN_POINTS || kept[0].width != image.width || kept[0].height != image.height) return null
        val now = pyramid(image)
        val match = refine(now, last)
            ?: (if (last.isIdentity) null else refine(now, ScreenWarp.IDENTITY))
            ?: search(now).firstNotNullOfOrNull { refine(now, it) }
        if (match != null) last = match.warp
        return match
    }

    private fun pyramid(image: GrayImage) = generateSequence(image) { it.halved() }.take(LEVELS).toList()

    /** The best corner in each patch of the picture, as x, y pairs. */
    private fun findSpots(image: GrayImage): FloatArray {
        val w = image.width
        val h = image.height
        val px = image.pixels
        val xx = FloatArray(w * h)
        val xy = FloatArray(w * h)
        val yy = FloatArray(w * h)
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val gx = (px[i + 1] - px[i - 1]) / 2
            val gy = (px[i + w] - px[i - w]) / 2
            xx[i] = gx * gx; xy[i] = gx * gy; yy[i] = gy * gy
        }
        val found = ArrayList<Triple<Float, Int, Int>>()
        for (cy in BORDER until h - BORDER step CELL) for (cx in BORDER until w - BORDER step CELL) {
            var best = 0f
            var bx = 0
            var by = 0
            for (y in cy until min(cy + CELL, h - BORDER)) for (x in cx until min(cx + CELL, w - BORDER)) {
                var a = 0f; var b = 0f; var c = 0f
                for (dy in -2..2) for (dx in -2..2) {
                    val i = (y + dy) * w + x + dx
                    a += xx[i]; b += xy[i]; c += yy[i]
                }
                // The weaker of the two directions: high only where a spot can't slide along a line.
                val score = (a + c) / 2 - sqrt((a - c) * (a - c) / 4 + b * b)
                if (score > best) {
                    best = score; bx = x; by = y
                }
            }
            if (best > MIN_CORNER) found += Triple(best, bx, by)
        }
        val top = found.sortedByDescending { it.first }.take(MAX_SPOTS)
        return FloatArray(top.size * 2) { (if (it % 2 == 0) top[it / 2].second else top[it / 2].third).toFloat() }
    }

    /** From a rough idea of the movement to an exact one, coarse to fine. */
    private fun refine(now: List<GrayImage>, start: ScreenWarp): Match? {
        var warp = start
        val to = FloatArray(spots.size)
        val ok = BooleanArray(spotCount)
        for (level in LEVELS - 1 downTo 0) {
            val size = 1 shl level
            var seen = 0
            var good = 0
            for (n in 0 until spotCount) {
                val inView = warp.map(spots[2 * n], spots[2 * n + 1]).let { (x, y) ->
                    x > 0 && y > 0 && x < now[0].width && y < now[0].height
                }
                if (inView) seen++
                ok[n] = inView && alignSpot(kept[level], now[level], size.toFloat(), warp, n, to)
                if (ok[n]) good++
            }
            if (good < MIN_POINTS) {
                // Too little to see at this size; a finer one may still do.
                if (level == 0) return null else continue
            }
            val simple = moveTurnResize(to, ok, SLACK * size + 2f) ?: if (level == 0) return null else continue
            if (level > 0) {
                warp = simple
                continue
            }
            val fitted = perspective(to, ok, simple)
            val inliers = (0 until spotCount).count { ok[it] && miss(fitted, to, it) < SLACK }
            val share = inliers / max(1, seen).toFloat()
            if (inliers < MIN_POINTS || share < MIN_SHARE || !plausible(fitted)) return null
            return Match(fitted, inliers, share)
        }
        return null
    }

    /** Slides one patch until it lies on the same thing in the new picture (Lucas-Kanade). */
    private fun alignSpot(from: GrayImage, now: GrayImage, size: Float, warp: ScreenWarp, n: Int, to: FloatArray): Boolean {
        val sx = spots[2 * n]
        val sy = spots[2 * n + 1]
        val (cx, cy) = warp.map(sx, sy)
        // How the patch is turned and resized there.
        val (rx, ry) = warp.map(sx + 1, sy)
        val (dx, dy) = warp.map(sx, sy + 1)
        val ax = rx - cx; val ay = ry - cy; val bx = dx - cx; val by = dy - cy
        val half = (size - 1) / 2
        val fx = (sx - half) / size
        val fy = (sy - half) / size
        val patch = FloatArray(SIDE * SIDE)
        var mean = 0f
        for (j in 0 until SIDE) for (i in 0 until SIDE) {
            val v = from.at(fx + i - REACH, fy + j - REACH)
            if (v.isNaN()) return false
            patch[j * SIDE + i] = v
            mean += v
        }
        mean /= patch.size
        var x = (cx - half) / size
        var y = (cy - half) / size
        val seen = FloatArray(patch.size)
        val limit = REACH * 1.6f
        val x0 = x; val y0 = y
        for (step in 0 until MAX_STEPS) {
            var nowMean = 0f
            for (j in 0 until SIDE) for (i in 0 until SIDE) {
                val u = i - REACH; val v = j - REACH
                val value = now.at(x + ax * u + bx * v, y + ay * u + by * v)
                if (value.isNaN()) return false
                seen[j * SIDE + i] = value
                nowMean += value
            }
            nowMean /= seen.size
            var hxx = 0f; var hxy = 0f; var hyy = 0f; var ex = 0f; var ey = 0f
            for (j in 1 until SIDE - 1) for (i in 1 until SIDE - 1) {
                val k = j * SIDE + i
                val gx = (seen[k + 1] - seen[k - 1]) / 2
                val gy = (seen[k + SIDE] - seen[k - SIDE]) / 2
                val e = (patch[k] - mean) - (seen[k] - nowMean)
                hxx += gx * gx; hxy += gx * gy; hyy += gy * gy
                ex += gx * e; ey += gy * e
            }
            val det = hxx * hyy - hxy * hxy
            if (det < 1f) return false
            val u = (hyy * ex - hxy * ey) / det
            val v = (hxx * ey - hxy * ex) / det
            val mx = ax * u + bx * v
            val my = ay * u + by * v
            x += mx; y += my
            if (abs(x - x0) > limit || abs(y - y0) > limit) return false
            if (abs(mx) + abs(my) < 0.02f) break
        }
        // Does it look the same there? Brightness and contrast may differ, the pattern may not.
        var a = 0f; var b = 0f; var ab = 0f; var nowMean = 0f
        for (value in seen) nowMean += value
        nowMean /= seen.size
        for (k in patch.indices) {
            val p = patch[k] - mean
            val q = seen[k] - nowMean
            a += p * p; b += q * q; ab += p * q
        }
        if (ab < MIN_LIKENESS * sqrt(a * b) || b < 1f) return false
        to[2 * n] = x * size + half
        to[2 * n + 1] = y * size + half
        return true
    }

    private fun miss(warp: ScreenWarp, to: FloatArray, n: Int): Float {
        val (x, y) = warp.map(spots[2 * n], spots[2 * n + 1])
        val dx = x - to[2 * n]
        val dy = y - to[2 * n + 1]
        return sqrt(dx * dx + dy * dy)
    }

    /** The move, turn and resize most spots agree on; a hand moving across the paper is outvoted. */
    private fun moveTurnResize(to: FloatArray, ok: BooleanArray, slack: Float): ScreenWarp? {
        val use = ok.indices.filter { ok[it] }
        val random = java.util.Random(7)
        var best: ScreenWarp? = null
        var bestScore = 0f
        repeat(TRIES) {
            val i = use[random.nextInt(use.size)]
            val j = use[random.nextInt(use.size)]
            val px = spots[2 * j] - spots[2 * i]
            val py = spots[2 * j + 1] - spots[2 * i + 1]
            val d = px * px + py * py
            if (d < 400f) return@repeat
            val qx = to[2 * j] - to[2 * i]
            val qy = to[2 * j + 1] - to[2 * i + 1]
            val a = (px * qx + py * qy) / d
            val b = (px * qy - py * qx) / d
            val warp = similarity(a, b, to[2 * i] - a * spots[2 * i] + b * spots[2 * i + 1], to[2 * i + 1] - b * spots[2 * i] - a * spots[2 * i + 1])
            var score = 0f
            for (n in use) score += max(0f, 1 - miss(warp, to, n) / slack)
            if (score > bestScore) {
                bestScore = score
                best = warp
            }
        }
        val rough = best ?: return null
        val inliers = use.filter { miss(rough, to, it) < slack }
        if (inliers.size < MIN_POINTS) return null
        // Least squares over everyone who agrees.
        val mx = inliers.map { spots[2 * it] }.average(); val my = inliers.map { spots[2 * it + 1] }.average()
        val nx = inliers.map { to[2 * it] }.average(); val ny = inliers.map { to[2 * it + 1] }.average()
        var s = 0.0; var c = 0.0; var d = 0.0
        for (n in inliers) {
            val px = spots[2 * n] - mx; val py = spots[2 * n + 1] - my
            val qx = to[2 * n] - nx; val qy = to[2 * n + 1] - ny
            c += px * qx + py * qy; s += px * qy - py * qx; d += px * px + py * py
        }
        if (d < 1.0) return rough
        val a = c / d; val b = s / d
        return similarity(a.toFloat(), b.toFloat(), (nx - a * mx + b * my).toFloat(), (ny - b * mx - a * my).toFloat())
    }

    private fun similarity(a: Float, b: Float, x: Float, y: Float) = ScreenWarp(
        doubleArrayOf(a.toDouble(), -b.toDouble(), x.toDouble(), b.toDouble(), a.toDouble(), y.toDouble(), 0.0, 0.0, 1.0),
    )

    /**
     * Adds the tilt, on top of [simple]. Few spots, or spots all in one corner, say little about tilt,
     * so it is held back in proportion rather than guessed.
     */
    private fun perspective(to: FloatArray, ok: BooleanArray, simple: ScreenWarp): ScreenWarp {
        val w = kept[0].width.toDouble()
        val h = kept[0].height.toDouble()
        val unit = max(w, h) / 2
        var warp = simple
        var slack = 6f
        repeat(8) {
            // Gauss-Newton on a small correction, in coordinates about -1..1 around the centre.
            val n = Array(8) { DoubleArray(9) }
            for (i in ok.indices) {
                if (!ok[i]) continue
                val (px, py) = warp.map(spots[2 * i], spots[2 * i + 1])
                val x = (px - w / 2) / unit
                val y = (py - h / 2) / unit
                val ex = (to[2 * i] - px) / unit
                val ey = (to[2 * i + 1] - py) / unit
                val r = sqrt(ex * ex + ey * ey) * unit / slack
                if (r >= 1) continue
                val weight = (1 - r * r) * (1 - r * r)
                val jx = doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -x * x, -x * y)
                val jy = doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -x * y, -y * y)
                for (a in 0 until 8) {
                    for (b in 0 until 8) n[a][b] += weight * (jx[a] * jx[b] + jy[a] * jy[b])
                    n[a][8] += weight * (jx[a] * ex + jy[a] * ey)
                }
            }
            for (a in 0 until 8) n[a][a] += if (a >= 6) 0.02 else 1e-4
            val d = solve(n) ?: return warp
            val toUnit = ScreenWarp(doubleArrayOf(1 / unit, 0.0, -w / 2 / unit, 0.0, 1 / unit, -h / 2 / unit, 0.0, 0.0, 1.0))
            val fromUnit = ScreenWarp(doubleArrayOf(unit, 0.0, w / 2, 0.0, unit, h / 2, 0.0, 0.0, 1.0))
            val fix = ScreenWarp(doubleArrayOf(1 + d[0], d[1], d[2], d[3], 1 + d[4], d[5], d[6], d[7], 1.0))
            warp = (fromUnit * fix * toUnit * warp).normalized() ?: return warp
            slack = max(SLACK, slack * 0.7f)
        }
        return warp
    }

    private fun solve(m: Array<DoubleArray>): DoubleArray? {
        for (c in 0 until 8) {
            val p = (c until 8).maxByOrNull { abs(m[it][c]) }!!
            if (abs(m[p][c]) < 1e-12) return null
            val row = m[p]; m[p] = m[c]; m[c] = row
            for (r in 0 until 8) if (r != c) {
                val f = m[r][c] / m[c][c]
                for (k in c..8) m[r][k] -= f * m[c][k]
            }
        }
        return DoubleArray(8) { m[it][8] / m[it][it] }
    }

    /** A phone nudged over paper never mirrors, folds or blows the picture up. */
    private fun plausible(warp: ScreenWarp): Boolean {
        val w = kept[0].width.toFloat()
        val h = kept[0].height.toFloat()
        val corners = listOf(warp.map(0f, 0f), warp.map(w, 0f), warp.map(w, h), warp.map(0f, h))
        for (i in 0 until 4) {
            val (ax, ay) = corners[i]
            val (bx, by) = corners[(i + 1) % 4]
            val (cx, cy) = corners[(i + 2) % 4]
            val turn = (bx - ax) * (cy - by) - (by - ay) * (cx - bx)
            if (!(turn > w * h * 0.15f && turn < w * h * 6f)) return false
        }
        return true
    }

    /** After losing the paper: tries moves and turns on tiny pictures and returns the likeliest few. */
    private fun search(now: List<GrayImage>): List<ScreenWarp> {
        val a = kept[LEVELS - 1]
        val b = now[LEVELS - 1]
        val size = (1 shl (LEVELS - 1)).toDouble()
        val found = ArrayList<Pair<Float, ScreenWarp>>()
        val cx = a.width / 2.0
        val cy = a.height / 2.0
        for (degrees in SEARCH_TURNS) for (scale in SEARCH_SIZES) {
            val c = cos(Math.toRadians(degrees)) * scale
            val s = sin(Math.toRadians(degrees)) * scale
            var best = 0f
            var bx = 0
            var by = 0
            for (dy in -b.height / 2..b.height / 2 step 2) for (dx in -b.width / 2..b.width / 2 step 2) {
                val like = likeness(a, b, c, s, cx, cy, dx, dy)
                if (like > best) {
                    best = like; bx = dx; by = dy
                }
            }
            if (best > 0f) {
                // Small-picture pixels to full-size ones.
                val tx = (cx + bx - c * cx + s * cy) * size
                val ty = (cy + by - s * cx - c * cy) * size
                found += best to ScreenWarp(doubleArrayOf(c, -s, tx, s, c, ty, 0.0, 0.0, 1.0))
            }
        }
        return found.sortedByDescending { it.first }.take(3).map { it.second }
    }

    private fun likeness(a: GrayImage, b: GrayImage, c: Double, s: Double, cx: Double, cy: Double, dx: Int, dy: Int): Float {
        var n = 0
        var sa = 0f; var sb = 0f; var saa = 0f; var sbb = 0f; var sab = 0f
        for (y in 0 until a.height step 2) for (x in 0 until a.width step 2) {
            val qx = (c * (x - cx) - s * (y - cy) + cx + dx + 0.5).toInt()
            val qy = (s * (x - cx) + c * (y - cy) + cy + dy + 0.5).toInt()
            if (qx < 0 || qy < 0 || qx >= b.width || qy >= b.height) continue
            val p = a.pixels[y * a.width + x]
            val q = b.pixels[qy * b.width + qx]
            n++; sa += p; sb += q; saa += p * p; sbb += q * q; sab += p * q
        }
        val all = ceil(a.width / 2f) * ceil(a.height / 2f)
        if (n < all * 0.35f) return 0f
        val spread = (saa - sa * sa / n) * (sbb - sb * sb / n)
        if (spread <= 0f) return 0f
        return (sab - sa * sb / n) / sqrt(spread) * sqrt(n / all)
    }

    private companion object {
        const val LEVELS = 4
        const val REACH = 4
        const val SIDE = 2 * REACH + 1
        const val CELL = 14
        const val BORDER = 6
        const val MAX_SPOTS = 140
        const val MIN_CORNER = 60f
        const val MIN_POINTS = 8
        const val MIN_SHARE = 0.3f
        const val MIN_LIKENESS = 0.75f
        const val MAX_STEPS = 10
        const val TRIES = 150

        /** How far off, in small-picture pixels, a spot may be and still agree. */
        const val SLACK = 1.5f
        val SEARCH_TURNS = doubleArrayOf(0.0, -8.0, 8.0, -16.0, 16.0, -25.0, 25.0)
        val SEARCH_SIZES = doubleArrayOf(1.0, 0.87, 1.15)
    }
}
