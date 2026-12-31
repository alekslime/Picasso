package app.picasso.tracer.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.tan

/** A pretend phone over a table: y is up, the paper lies at y = 0, metres and pixels. */
class PaperFollowerTest {
    private val width = 1080
    private val height = 1900
    private val paper = floatArrayOf(0f, 0f, 0f)

    /** Looks straight down from ([x], [y], [z]), then turns about the vertical and leans, in degrees. */
    private class Camera(val x: Float = 0f, val y: Float = 0.22f, val z: Float = 0f, turn: Double = 0.0, lean: Double = 0.0) {
        private val t = Math.toRadians(turn)
        private val l = Math.toRadians(lean - 90)

        // Rows of world-to-camera: right, up, backward.
        val right = doubleArrayOf(cos(t), 0.0, -sin(t))
        val up = doubleArrayOf(sin(t) * sin(l), cos(l), cos(t) * sin(l))
        val back = doubleArrayOf(sin(t) * cos(l), -sin(l), cos(t) * cos(l))

        fun view() = FloatArray(16).also { m ->
            listOf(right, up, back).forEachIndexed { row, axis ->
                for (col in 0 until 3) m[col * 4 + row] = axis[col].toFloat()
                m[12 + row] = -(axis[0] * x + axis[1] * y + axis[2] * z).toFloat()
            }
            m[15] = 1f
        }
    }

    private val focal = 1f / tan(Math.toRadians(32.5)).toFloat()
    private val proj = FloatArray(16).also {
        it[0] = focal * height / width
        it[5] = focal
        it[10] = -1f
        it[11] = -1f
        it[14] = -0.2f
    }

    private fun see(camera: Camera, point: FloatArray = paper) =
        ScreenWarp.ofLevelSurface(point, camera.view(), proj, width, height)

    /** Where a spot on the paper shows up, worked out without [ScreenWarp]. */
    private fun pixel(c: Camera, wx: Double, wz: Double): Pair<Double, Double> {
        val d = doubleArrayOf(wx - c.x, -c.y.toDouble(), wz - c.z)
        fun dot(a: DoubleArray) = a[0] * d[0] + a[1] * d[1] + a[2] * d[2]
        val depth = -dot(c.back)
        val scale = focal * height / 2
        return width / 2 + dot(c.right) / depth * scale to height / 2 - dot(c.up) / depth * scale
    }

    /** Biggest distance, in pixels, between the overlay and the paper spots it was drawn on. */
    private fun error(placed: Camera, now: Camera, shown: ScreenWarp): Double =
        listOf(0.0 to 0.0, 0.05 to 0.0, -0.05 to 0.07, 0.03 to -0.08).maxOf { (wx, wz) ->
            val from = pixel(placed, wx, wz)
            val want = pixel(now, wx, wz)
            val (gx, gy) = shown.map(from.first.toFloat(), from.second.toFloat())
            hypot(gx - want.first, gy - want.second)
        }

    private fun ms(n: Int) = n * 1_000_000L

    @Test
    fun `the overlay stays on the paper when the phone slides, turns, rises and tips`() {
        val start = Camera()
        listOf(
            Camera(x = 0.03f, z = -0.02f),
            Camera(turn = 12.0),
            Camera(y = 0.30f),
            Camera(lean = 15.0),
            Camera(x = -0.02f, y = 0.18f, z = 0.03f, turn = -20.0, lean = 10.0),
        ).forEach { now ->
            val follower = PaperFollower()
            follower.onFrame(0, see(start)!!, resting = false)
            assertEquals(0.0, error(start, now, follower.onFrame(ms(33), see(now)!!, resting = false)), 0.1)
        }
    }

    @Test
    fun `which point of the paper is tracked makes no difference`() {
        val start = Camera()
        val now = Camera(x = 0.02f, y = 0.25f, turn = 15.0, lean = 8.0)
        val corner = floatArrayOf(0.09f, 0f, -0.06f)
        val follower = PaperFollower()
        follower.onFrame(0, see(start, corner)!!, resting = false)
        assertEquals(0.0, error(start, now, follower.onFrame(ms(33), see(now, corner)!!, resting = false)), 0.1)
    }

    @Test
    fun `a wandering estimate moves nothing while the phone rests`() {
        val follower = PaperFollower()
        for (i in 0..600) {
            follower.onFrame(ms(i * 33), see(Camera(x = i * 0.0001f, turn = i * 0.01))!!, resting = true)
        }
        assertTrue(follower.shown.isIdentity)
    }

    @Test
    fun `after a rest only the bump counts, from its very start`() {
        val follower = PaperFollower()
        // The estimate wandered 3 cm while the phone stood still.
        for (i in 0..30) follower.onFrame(ms(i * 33), see(Camera(x = i * 0.001f))!!, resting = true)
        // It starts to move, and the sensors notice two frames later.
        follower.onFrame(ms(31 * 33), see(Camera(x = 0.035f))!!, resting = true)
        follower.onFrame(ms(32 * 33), see(Camera(x = 0.040f))!!, resting = true)
        val shown = follower.onFrame(ms(33 * 33), see(Camera(x = 0.050f))!!, resting = false)
        // The baseline is a few frames back, so a little of the wandering may come along: 4 mm here.
        val truth = pixel(Camera(x = 0.02f), 0.0, 0.0).first - pixel(Camera(), 0.0, 0.0).first
        val perMm = -truth / 20
        assertEquals(truth, shown.map(width / 2f, height / 2f).first - width / 2.0, 5 * perMm)
    }

    @Test
    fun `a better surface or a dropout doesn't make the overlay jump`() {
        val follower = PaperFollower()
        val start = Camera()
        val now = Camera(x = 0.02f, turn = 10.0)
        follower.onFrame(0, see(start)!!, resting = false)
        follower.onFrame(ms(33), see(now)!!, resting = false)
        follower.pause()
        assertEquals(0.0, error(start, now, follower.onFrame(ms(900), see(now)!!, resting = false)), 0.1)
        follower.changeSurface()
        val lower = floatArrayOf(0f, -0.1f, 0f)
        assertEquals(0.0, error(start, now, follower.onFrame(ms(933), see(now, lower)!!, resting = false)), 0.1)
    }

    @Test
    fun `there is no picture of a surface behind the camera or seen from its edge`() {
        assertNull(see(Camera(), floatArrayOf(0f, 1f, 0f)))
        assertNull(see(Camera(lean = 88.0), floatArrayOf(0f, 0f, -1f)))
    }

    @Test
    fun `mapping there and back again changes nothing`() {
        val warp = see(Camera(lean = 20.0, turn = 30.0))!!
        val (x, y) = (warp.inverse()!! * warp).map(0.04f, -0.03f)
        assertEquals(0.04f, x, 1e-5f)
        assertEquals(-0.03f, y, 1e-5f)
    }

    @Test
    fun `the phone rests half a second after it last moved`() {
        val rest = RestDetector()
        assertTrue(!rest.isResting(ms(5000)))
        rest.onTurnRate(0, 0.001f)
        assertTrue(!rest.isResting(ms(400)))
        rest.onAcceleration(ms(400), 0.02f)
        assertTrue(rest.isResting(ms(600)))
        rest.onTurnRate(ms(700), 0.2f)
        assertTrue(!rest.isResting(ms(1100)))
        assertTrue(rest.isResting(ms(1300)))
        rest.onAcceleration(ms(1400), 1f)
        assertTrue(!rest.isResting(ms(1500)))
    }
}
