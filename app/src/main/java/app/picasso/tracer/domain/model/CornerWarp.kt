package app.picasso.tracer.domain.model

/**
 * Perspective correction for paper seen at an angle: where each corner of the reference image is
 * dragged to, as an offset from its natural place. Offsets are fractions of the image's on-screen
 * box (0.1 = a tenth of its width or height), so the warp survives filters, step layers and
 * different screen sizes. Corners are in order top-left, top-right, bottom-right, bottom-left.
 *
 * Each corner stays in its own quarter of the image, a little away from the centre lines, so the
 * shape can never fold over itself.
 */
data class CornerWarp(val offsets: List<Float> = List(8) { 0f }) {
    init {
        require(offsets.size == 8) { "CornerWarp needs 8 values (x, y for 4 corners), got ${offsets.size}" }
    }

    val isNone: Boolean get() = offsets.all { it == 0f }

    /** Where corner [index] sits, as a fraction of the image box: (0, 0) is top-left. */
    fun corner(index: Int): Pair<Float, Float> =
        BASE_X[index] + offsets[index * 2] to BASE_Y[index] + offsets[index * 2 + 1]

    /** Moves corner [index] by ([dx], [dy]) fractions of the image box, kept in its own quarter. */
    fun moved(index: Int, dx: Float, dy: Float): CornerWarp {
        if (dx.isNaN() || dy.isNaN()) return this
        val (x, y) = corner(index)
        val nx = clampToQuarter(x + dx, left = BASE_X[index] == 0f)
        val ny = clampToQuarter(y + dy, left = BASE_Y[index] == 0f)
        return CornerWarp(
            offsets.toMutableList().apply {
                set(index * 2, nx - BASE_X[index])
                set(index * 2 + 1, ny - BASE_Y[index])
            },
        )
    }

    /** Stored form: the 8 offsets, comma-separated; the empty string when there is no warp. */
    fun encode(): String = if (isNone) "" else offsets.joinToString(",")

    companion object {
        val NONE = CornerWarp()

        /** How far past the image's own edge a corner may be dragged. */
        const val MAX_OUTSIDE = 0.5f

        /** How close to the image's centre lines a corner may come. */
        const val MIN_FROM_CENTER = 0.05f

        private val BASE_X = floatArrayOf(0f, 1f, 1f, 0f)
        private val BASE_Y = floatArrayOf(0f, 0f, 1f, 1f)

        /** Reads [encode]'s output; anything unreadable means no warp rather than a crash. */
        fun decode(text: String): CornerWarp {
            if (text.isBlank()) return NONE
            val values = text.split(",").map { it.trim().toFloatOrNull() }
            if (values.size != 8 || values.any { it == null || it.isNaN() || it.isInfinite() }) return NONE
            return CornerWarp(values.map { it!! })
        }

        /** Blends [from] into [to]; used while a reset springs the overlay back. */
        fun lerp(from: CornerWarp, to: CornerWarp, t: Float): CornerWarp =
            if (from == to) to else CornerWarp(from.offsets.zip(to.offsets) { a, b -> a + (b - a) * t })

        private fun clampToQuarter(value: Float, left: Boolean): Float =
            if (left) value.coerceIn(-MAX_OUTSIDE, 0.5f - MIN_FROM_CENTER)
            else value.coerceIn(0.5f + MIN_FROM_CENTER, 1f + MAX_OUTSIDE)
    }
}
