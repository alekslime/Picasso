package app.picasso.tracer.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Pretend camera pictures: a sheet with a pencil drawing on a wooden table, seen from different places. */
class PaperTrackerTest {
    private val w = 240
    private val h = 420
    private val random = java.util.Random(3)
    private val knots = FloatArray(64 * 64) { random.nextFloat() }
    private val lines = List(26) {
        val x = 60f + random.nextFloat() * 120
        val y = 110f + random.nextFloat() * 190
        floatArrayOf(x, y, x + random.nextFloat() * 60 - 30, y + random.nextFloat() * 60 - 30)
    }

    private fun wood(x: Float, y: Float): Float {
        fun soft(u: Float, v: Float): Float {
            val i = Math.floor(u.toDouble()).toInt(); val j = Math.floor(v.toDouble()).toInt()
            val fu = u - i; val fv = v - j
            fun k(a: Int, b: Int) = knots[(b and 63) * 64 + (a and 63)]
            return (k(i, j) * (1 - fu) + k(i + 1, j) * fu) * (1 - fv) + (k(i, j + 1) * (1 - fu) + k(i + 1, j + 1) * fu) * fv
        }
        return 90 + 45 * soft(x / 9, y / 26) + 20 * soft(x / 3.5f, y / 8)
    }

    private fun scene(x: Float, y: Float, table: Boolean, drawing: Boolean): Float {
        val onPaper = x > 35 && x < 205 && y > 70 && y < 350
        if (!onPaper) return if (table) wood(x, y) else 205f
        var v = 215f
        if (drawing) for ((ax, ay, bx, by) in lines) {
            val dx = bx - ax; val dy = by - ay
            val t = (((x - ax) * dx + (y - ay) * dy) / (dx * dx + dy * dy)).coerceIn(0f, 1f)
            val d = hypot(x - ax - t * dx, y - ay - t * dy)
            if (d < 2f) v = minOf(v, 80f + 67 * d)
        }
        return v
    }

    /** The scene as seen after [move], with sensor noise, [light] and maybe a hand at [hand]. */
    private fun photo(
        move: ScreenWarp = ScreenWarp.IDENTITY,
        light: Float = 1f,
        hand: Pair<Float, Float>? = null,
        table: Boolean = true,
        drawing: Boolean = true,
    ): GrayImage {
        val back = move.inverse()!!
        val out = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var sum = 0f
            for (s in 0 until 4) {
                val (u, v) = back.map(x + (s % 2) * 0.5f - 0.25f, y + (s / 2) * 0.5f - 0.25f)
                sum += scene(u, v, table, drawing)
            }
            var value = sum / 4 * light * (0.9f + 0.2f * x / w)
            if (hand != null && hypot((x - hand.first) / 45, (y - hand.second) / 75) < 1) {
                value = 150f + 25 * sin((x - hand.first) / 5) * cos((y - hand.second) / 6)
            }
            out[y * w + x] = value + random.nextGaussian().toFloat() * 2f
        }
        return GrayImage(w, h, out)
    }

    private fun move(x: Float = 0f, y: Float = 0f, degrees: Double = 0.0, size: Double = 1.0, tilt: Double = 0.0): ScreenWarp {
        val c = cos(Math.toRadians(degrees)) * size
        val s = sin(Math.toRadians(degrees)) * size
        val centre = ScreenWarp(doubleArrayOf(1.0, 0.0, -w / 2.0, 0.0, 1.0, -h / 2.0, 0.0, 0.0, 1.0))
        return centre.inverse()!! * ScreenWarp(doubleArrayOf(c, -s, x.toDouble(), s, c, y.toDouble(), tilt / 1000, tilt / 2000, 1.0)) * centre
    }

    /** Largest error over the middle of the paper, in small-picture pixels (one is about 4.5 on screen). */
    private fun error(want: ScreenWarp, got: ScreenWarp): Double =
        listOf(70f to 120f, 170f to 120f, 120f to 210f, 70f to 300f, 170f to 300f).maxOf { (x, y) ->
            val (ax, ay) = want.map(x, y)
            val (bx, by) = got.map(x, y)
            hypot((ax - bx).toDouble(), (ay - by).toDouble())
        }

    private fun tracker(image: GrayImage = photo()) = PaperTracker().apply { keep(image) }

    private fun follows(want: ScreenWarp, seen: GrayImage, allowed: Double, tracker: PaperTracker = tracker()) {
        val match = tracker.find(seen)
        assertNotNull("lost it", match)
        assertEquals("off by pixels", 0.0, error(want, match!!.warp), allowed)
    }

    @Test
    fun `follows a nudge`() = move(9f, -6f).let { follows(it, photo(it), 0.4) }

    @Test
    fun `follows a turn, a lift and a tilt together`() =
        move(5f, 4f, degrees = 4.0, size = 0.95, tilt = 0.25).let { follows(it, photo(it), 0.6) }

    @Test
    fun `follows a knock step by step`() {
        val tracker = tracker()
        for (i in 1..12) move(i * 3f, i * -2f, degrees = i * 1.2, size = 1 - i * 0.01).let { follows(it, photo(it), 0.7, tracker) }
    }

    @Test
    fun `finds the paper again after a jump`() = move(48f, -40f, degrees = 14.0).let { follows(it, photo(it), 0.8) }

    @Test
    fun `a hand that moves over the drawing doesn't drag the picture along`() {
        val tracker = tracker(photo(hand = 150f to 260f))
        move(6f, 3f, degrees = 2.0).let { follows(it, photo(it, hand = 120f to 230f), 0.6, tracker) }
    }

    @Test
    fun `a change of light doesn't matter`() = move(7f, 5f).let { follows(it, photo(it, light = 0.75f), 0.5) }

    @Test
    fun `the drawing alone is enough when no table shows`() =
        move(6f, -4f, degrees = 3.0).let { follows(it, photo(it, table = false), 0.8, tracker(photo(table = false))) }

    @Test
    fun `standing still stays still`() {
        val tracker = tracker()
        repeat(10) { follows(ScreenWarp.IDENTITY, photo(), 0.25, tracker) }
    }

    @Test
    fun `blank paper has nothing to follow, and says so`() {
        val blank = tracker(photo(table = false, drawing = false))
        assertTrue("found ${blank.spotCount} spots", blank.spotCount < 20)
        assertNull(blank.find(photo(move(20f, 10f), table = false, drawing = false)))
    }

    @Test
    fun `something else entirely isn't mistaken for the paper`() {
        val other = GrayImage(w, h, FloatArray(w * h) { 120 + 60 * sin(it % w / 7f) * cos(it / w / 5f) + random.nextFloat() * 20 })
        assertNull(tracker().find(other))
    }

    @Test
    fun `is quick enough for every camera frame`() {
        val tracker = tracker()
        val photos = List(6) { photo(move(it * 2f, it.toFloat())) }
        repeat(5) { photos.forEach(tracker::find) }
        val start = System.nanoTime()
        repeat(5) { photos.forEach(tracker::find) }
        val each = (System.nanoTime() - start) / 30 / 1e6
        println("find: %.1f ms".format(each))
        assertTrue("took $each ms", each < 40)
    }
}
