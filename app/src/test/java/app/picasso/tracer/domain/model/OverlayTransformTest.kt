package app.picasso.tracer.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayTransformTest {

    @Test
    fun `gesture pans the overlay`() {
        val result = OverlayTransform.initial().applyGesture(panX = 10f, panY = -5f, zoom = 1f, rotationDelta = 0f)

        assertEquals(10f, result.offsetX, 0.001f)
        assertEquals(-5f, result.offsetY, 0.001f)
        assertEquals(1f, result.scale, 0.001f)
    }

    @Test
    fun `gesture zooms multiplicatively`() {
        val result = OverlayTransform(scale = 2f).applyGesture(panX = 0f, panY = 0f, zoom = 1.5f, rotationDelta = 0f)

        assertEquals(3f, result.scale, 0.001f)
    }

    @Test
    fun `scale clamps to min and max`() {
        val tiny = OverlayTransform(scale = 0.2f).applyGesture(0f, 0f, 0.1f, 0f)
        assertEquals(OverlayTransform.MIN_SCALE, tiny.scale, 0.001f)

        val huge = OverlayTransform(scale = 8f).applyGesture(0f, 0f, 5f, 0f)
        assertEquals(OverlayTransform.MAX_SCALE, huge.scale, 0.001f)
    }

    @Test
    fun `invalid zoom keeps scale but still pans`() {
        val result = OverlayTransform(scale = 2f).applyGesture(panX = 3f, panY = 4f, zoom = 0f, rotationDelta = 0f)

        assertEquals(2f, result.scale, 0.001f)
        assertEquals(3f, result.offsetX, 0.001f)
        assertEquals(4f, result.offsetY, 0.001f)
    }

    @Test
    fun `rotation accumulates and normalizes`() {
        val result = OverlayTransform(rotationDeg = 170f).applyGesture(0f, 0f, 1f, 30f)

        assertEquals(-160f, result.rotationDeg, 0.001f)
    }

    @Test
    fun `normalizeDegrees keeps values in range`() {
        assertEquals(0f, normalizeDegrees(360f), 0.001f)
        assertEquals(0f, normalizeDegrees(0f), 0.001f)
        assertEquals(90f, normalizeDegrees(450f), 0.001f)
        assertEquals(-90f, normalizeDegrees(-90f), 0.001f)
        assertEquals(180f, normalizeDegrees(180f), 0.001f)
        assertEquals(180f, normalizeDegrees(-180f), 0.001f)
    }

    @Test
    fun `flips toggle and mirror effective scale`() {
        val base = OverlayTransform(scale = 2f)
        assertEquals(2f, base.effectiveScaleX(), 0.001f)
        assertEquals(2f, base.effectiveScaleY(), 0.001f)

        val flipped = base.toggledFlipH().toggledFlipV()
        assertTrue(flipped.flipH)
        assertTrue(flipped.flipV)
        assertEquals(-2f, flipped.effectiveScaleX(), 0.001f)
        assertEquals(-2f, flipped.effectiveScaleY(), 0.001f)

        val back = flipped.toggledFlipH().toggledFlipV()
        assertFalse(back.flipH)
        assertFalse(back.flipV)
    }

    @Test
    fun `chained gestures compose like a real pinch session`() {
        val result = OverlayTransform.initial()
            .applyGesture(100f, 50f, 2f, 45f)
            .applyGesture(-20f, 10f, 0.5f, -15f)

        assertEquals(80f, result.offsetX, 0.001f)
        assertEquals(60f, result.offsetY, 0.001f)
        assertEquals(1f, result.scale, 0.001f)
        assertEquals(30f, result.rotationDeg, 0.001f)
    }

    @Test
    fun `the point between the fingers stays under them`() {
        // Whatever part of the image is at the pivot must still be there after zooming and turning.
        val before = OverlayTransform(offsetX = 40f, offsetY = -25f, scale = 1.5f, rotationDeg = 20f)
        val pivotX = 120f
        val pivotY = 60f
        val after = before.applyGesture(0f, 0f, 1.4f, 35f, pivotX, pivotY)

        val (lx, ly) = before.screenDeltaToLocal(pivotX - before.offsetX, pivotY - before.offsetY)
        val (x, y) = after.localToScreen(lx, ly, 0f, 0f)
        assertEquals(pivotX, x, 0.01f)
        assertEquals(pivotY, y, 0.01f)
    }

    @Test
    fun `pinching past the limit does not slide the overlay`() {
        val max = OverlayTransform(offsetX = 10f, scale = OverlayTransform.MAX_SCALE)
        assertEquals(max, max.applyGesture(0f, 0f, 1.2f, 0f, pivotX = 90f, pivotY = 30f))
    }

    @Test
    fun `offsets scale with the view, the rest does not`() {
        val t = OverlayTransform(offsetX = 0.5f, offsetY = -0.25f, scale = 2f, rotationDeg = 30f)
        assertEquals(t.copy(offsetX = 500f, offsetY = -250f), t.inPixels(1000f))
    }

    @Test
    fun `local points map to screen like graphicsLayer`() {
        val center = 50f
        // Untransformed: a point stays put.
        val (x0, y0) = OverlayTransform.initial().localToScreen(10f, 20f, center, center)
        assertEquals(10f, x0, 0.001f)
        assertEquals(20f, y0, 0.001f)
        // Scale about the centre, then move.
        val (x1, y1) = OverlayTransform(offsetX = 5f, scale = 2f).localToScreen(60f, 50f, center, center)
        assertEquals(75f, x1, 0.001f)
        assertEquals(50f, y1, 0.001f)
        // A quarter turn clockwise takes a point right of the centre to below it.
        val (x2, y2) = OverlayTransform(rotationDeg = 90f).localToScreen(60f, 50f, center, center)
        assertEquals(50f, x2, 0.001f)
        assertEquals(60f, y2, 0.001f)
    }

    @Test
    fun `screen drags map back onto the untransformed overlay`() {
        val t = OverlayTransform(offsetX = 12f, offsetY = -7f, scale = 1.5f, rotationDeg = 37f, flipH = true)
        val (ax, ay) = t.localToScreen(30f, 40f, 50f, 50f)
        val (bx, by) = t.localToScreen(34f, 37f, 50f, 50f)
        val (dx, dy) = t.screenDeltaToLocal(bx - ax, by - ay)
        assertEquals(4f, dx, 0.001f)
        assertEquals(-3f, dy, 0.001f)
    }
}
