package app.picasso.tracer.camera

import kotlin.math.abs

/**
 * A perspective mapping between two flat pictures, in pixels: how a sheet of paper as seen from one
 * place turns into the same sheet seen from another. Moves, turns, resizes and tilts at once.
 * [m] is a 3x3 matrix, row by row (the same order as android.graphics.Matrix).
 */
class ScreenWarp(val m: DoubleArray) {
    init {
        require(m.size == 9)
    }

    val isIdentity: Boolean get() = this === IDENTITY

    /** Where a point ends up. */
    fun map(x: Float, y: Float): Pair<Float, Float> {
        val w = m[6] * x + m[7] * y + m[8]
        return ((m[0] * x + m[1] * y + m[2]) / w).toFloat() to ((m[3] * x + m[4] * y + m[5]) / w).toFloat()
    }

    /** This mapping applied after [first]. */
    operator fun times(first: ScreenWarp) = ScreenWarp(
        DoubleArray(9) { i -> (0 until 3).sumOf { k -> m[i / 3 * 3 + k] * first.m[k * 3 + i % 3] } },
    )

    /** The way back, or null when the sheet is seen exactly from its edge. */
    fun inverse(): ScreenWarp? {
        val (a, b, c) = m
        val d = m[3]; val e = m[4]; val f = m[5]
        val g = m[6]; val h = m[7]; val i = m[8]
        val det = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g)
        if (det == 0.0 || det.isNaN() || det.isInfinite()) return null
        return ScreenWarp(
            doubleArrayOf(
                (e * i - f * h) / det, (c * h - b * i) / det, (b * f - c * e) / det,
                (f * g - d * i) / det, (a * i - c * g) / det, (c * d - a * f) / det,
                (d * h - e * g) / det, (b * g - a * h) / det, (a * e - b * d) / det,
            ),
        )
    }

    /** The same mapping with its last number at 1, which keeps repeated products in range. */
    fun normalized(): ScreenWarp? =
        if (abs(m[8]) < 1e-12) null else ScreenWarp(DoubleArray(9) { m[it] / m[8] })

    fun toFloats() = FloatArray(9) { m[it].toFloat() }

    companion object {
        val IDENTITY = ScreenWarp(doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0))

        /**
         * From a level surface through [point] (world, metres) to the screen. Paper being traced lies
         * flat, so one point on it is enough to know the whole sheet. The matrices are column-major
         * 4x4, as ARCore gives them. Null when the point is behind the camera or the surface is seen
         * from its edge, where it has no usable picture.
         */
        fun ofLevelSurface(
            point: FloatArray,
            viewMatrix: FloatArray,
            projMatrix: FloatArray,
            widthPx: Int,
            heightPx: Int,
        ): ScreenWarp? {
            require(point.size == 3 && viewMatrix.size == 16 && projMatrix.size == 16)
            // Clip-space x, y and w of a world direction (last = 0) or position (last = 1).
            fun clip(x: Double, y: Double, z: Double, last: Double): DoubleArray {
                val eye = DoubleArray(4) {
                    viewMatrix[it] * x + viewMatrix[4 + it] * y + viewMatrix[8 + it] * z + viewMatrix[12 + it] * last
                }
                fun row(r: Int) = (0 until 4).sumOf { projMatrix[it * 4 + r] * eye[it] }
                return doubleArrayOf(row(0), row(1), row(3))
            }
            val origin = clip(point[0].toDouble(), point[1].toDouble(), point[2].toDouble(), 1.0)
            if (origin[2] <= 0.0) return null
            if (abs(viewMatrix[6]) < MIN_FACING) return null
            val columns = arrayOf(clip(1.0, 0.0, 0.0, 0.0), clip(0.0, 0.0, 1.0, 0.0), origin)
            return ScreenWarp(
                DoubleArray(9) { i ->
                    val c = columns[i % 3]
                    when (i / 3) {
                        0 -> (c[0] + c[2]) / 2 * widthPx
                        1 -> (c[2] - c[1]) / 2 * heightPx
                        else -> c[2]
                    }
                },
            )
        }

        /** How squarely the camera must face the surface: about 10 degrees off its edge. */
        private const val MIN_FACING = 0.17f
    }
}
