package app.picasso.tracer.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CornerWarpTest {

    private fun assertPoint(expected: Pair<Float, Float>, actual: Pair<Float, Float>) {
        assertEquals(expected.first, actual.first, 1e-4f)
        assertEquals(expected.second, actual.second, 1e-4f)
    }

    @Test
    fun noneLeavesEveryCornerInPlace() {
        val warp = CornerWarp.NONE
        assertTrue(warp.isNone)
        assertPoint(0f to 0f, warp.corner(0))
        assertPoint(1f to 0f, warp.corner(1))
        assertPoint(1f to 1f, warp.corner(2))
        assertPoint(0f to 1f, warp.corner(3))
    }

    @Test
    fun movingACornerMovesOnlyThatCorner() {
        val warp = CornerWarp.NONE.moved(1, -0.1f, 0.2f)
        assertFalse(warp.isNone)
        assertPoint(0.9f to 0.2f, warp.corner(1))
        assertPoint(0f to 0f, warp.corner(0))
        assertPoint(1f to 1f, warp.corner(2))
    }

    @Test
    fun cornersStayInTheirOwnQuarter() {
        // Dragged across the centre: stops short of the centre lines.
        val pastCentre = CornerWarp.NONE.moved(0, 0.9f, 0.9f)
        val limit = 0.5f - CornerWarp.MIN_FROM_CENTER
        assertPoint(limit to limit, pastCentre.corner(0))
        // Dragged far outside: stops half an image past the edge.
        val farOut = CornerWarp.NONE.moved(2, 5f, 5f)
        assertPoint(1f + CornerWarp.MAX_OUTSIDE to 1f + CornerWarp.MAX_OUTSIDE, farOut.corner(2))
    }

    @Test
    fun notANumberIsIgnored() {
        assertEquals(CornerWarp.NONE, CornerWarp.NONE.moved(3, Float.NaN, 0.1f))
    }

    @Test
    fun encodeDecodeRoundTrips() {
        val warp = CornerWarp.NONE.moved(0, 0.05f, 0.1f).moved(2, -0.2f, 0.15f)
        assertEquals(warp, CornerWarp.decode(warp.encode()))
        assertEquals("", CornerWarp.NONE.encode())
        assertEquals(CornerWarp.NONE, CornerWarp.decode(""))
    }

    @Test
    fun unreadableStoredWarpMeansNone() {
        assertEquals(CornerWarp.NONE, CornerWarp.decode("1,2,3"))
        assertEquals(CornerWarp.NONE, CornerWarp.decode("a,b,c,d,e,f,g,h"))
        assertEquals(CornerWarp.NONE, CornerWarp.decode("0,0,0,0,0,0,0,NaN"))
    }

    @Test
    fun lerpBlendsOffsets() {
        val to = CornerWarp.NONE.moved(0, 0.2f, 0.4f)
        val half = CornerWarp.lerp(CornerWarp.NONE, to, 0.5f)
        assertPoint(0.1f to 0.2f, half.corner(0))
        assertEquals(to, CornerWarp.lerp(CornerWarp.NONE, to, 1f))
    }

    @Test
    fun resetClearsTheWarpWithEverythingElse() {
        val warped = OverlayTransform(warp = CornerWarp.NONE.moved(0, 0.1f, 0.1f))
        assertEquals(CornerWarp.NONE, OverlayTransform.initial().warp)
        assertFalse(warped == OverlayTransform.initial())
    }
}
