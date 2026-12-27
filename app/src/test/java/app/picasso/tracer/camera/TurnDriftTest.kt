package app.picasso.tracer.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** Device axes: x right, y up, z out of the screen; the camera looks along -z. */
class TurnDriftTest {
    private val still = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
    private val a = Math.toRadians(10.0)
    private val c = cos(a).toFloat()
    private val s = sin(a).toFloat()
    private val shift = (1000 * tan(a)).toFloat()

    /** Right-handed turns by 10 degrees. */
    private val aboutX = floatArrayOf(1f, 0f, 0f, 0f, c, -s, 0f, s, c)
    private val aboutY = floatArrayOf(c, 0f, s, 0f, 1f, 0f, -s, 0f, c)
    private val aboutZ = floatArrayOf(c, -s, 0f, s, c, 0f, 0f, 0f, 1f)

    private fun check(cur: FloatArray, x: Float, y: Float, deg: Float, turns: Int = 0) {
        val drift = ArProjection.turnDrift(still, cur, 1000f, turns)!!
        assertEquals(x, drift.x, 0.05f)
        assertEquals(y, drift.y, 0.05f)
        assertEquals(deg, drift.rotationDeg, 0.01f)
    }

    @Test
    fun `twisting the phone only rotates the overlay, the other way`() = check(aboutZ, 0f, 0f, 10f)

    @Test
    fun `looking left slides the overlay right`() = check(aboutY, shift, 0f, 0f)

    @Test
    fun `looking up slides the overlay down`() = check(aboutX, 0f, shift, 0f)

    @Test
    fun `in landscape the device axes are turned onto the screen`() {
        // Top edge pointing left: turning about the device's y axis is now looking up or down.
        check(aboutY, 0f, -shift, 0f, turns = 1)
        check(aboutX, shift, 0f, 0f, turns = 1)
        check(aboutY, 0f, shift, 0f, turns = 3)
    }

    @Test
    fun `facing away gives nothing`() {
        assertNull(ArProjection.turnDrift(still, floatArrayOf(-1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, -1f), 1000f, 0))
    }
}
