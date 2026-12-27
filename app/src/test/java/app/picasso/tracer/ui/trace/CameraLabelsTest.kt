package app.picasso.tracer.ui.trace

import org.junit.Assert.assertEquals
import org.junit.Test

class CameraLabelsTest {
    @Test
    fun `zoom reads like a camera`() {
        assertEquals("1x", zoomLabel(1f))
        assertEquals("2.5x", zoomLabel(2.46f))
        assertEquals("0.6x", zoomLabel(0.6f))
    }

    @Test
    fun `video seconds round and never reach zero`() {
        assertEquals(1L, shownSeconds(34))
        assertEquals(23L, shownSeconds(23_400))
        assertEquals(24L, shownSeconds(23_500))
    }
}
