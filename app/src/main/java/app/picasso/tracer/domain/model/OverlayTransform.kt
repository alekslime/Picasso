package app.picasso.tracer.domain.model

/**
 * Placement of the reference overlay: offset from the centre, scale/rotation/flips and the corner
 * warp that corrects perspective. Stored offsets are fractions of the view's shorter side, so a
 * placement survives rotation and other screen sizes; [inPixels] turns them into pixels for drawing.
 * Pure value type: all math lives here so it is unit-testable without Android.
 */
data class OverlayTransform(
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val scale: Float = 1f,
    val rotationDeg: Float = 0f,
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    /** Perspective correction, applied to the image before the placement above. */
    val warp: CornerWarp = CornerWarp.NONE,
) {
    companion object {
        const val MIN_SCALE = 0.1f
        const val MAX_SCALE = 10f

        fun initial() = OverlayTransform()
    }

    /** The same placement with offsets in pixels, for a view whose shorter side is [unitPx]. */
    fun inPixels(unitPx: Float): OverlayTransform = copy(offsetX = offsetX * unitPx, offsetY = offsetY * unitPx)

    /**
     * Applies one gesture frame; zoom multiplies, rotation adds, pan translates. Zoom and rotation
     * happen about ([pivotX], [pivotY]), the point between the fingers measured from the view's
     * centre, so what is under the fingers stays there. By default that is the image's own centre.
     * Pan and pivot use the same unit as the offsets.
     */
    fun applyGesture(
        panX: Float,
        panY: Float,
        zoom: Float,
        rotationDelta: Float,
        pivotX: Float = offsetX,
        pivotY: Float = offsetY,
    ): OverlayTransform {
        if (zoom <= 0f || zoom.isNaN()) return copy(offsetX = offsetX + panX, offsetY = offsetY + panY)
        val nextScale = (scale * zoom).coerceIn(MIN_SCALE, MAX_SCALE)
        // The zoom that really happened: at the scale limits the image must not keep sliding.
        val applied = nextScale / scale
        val rad = Math.toRadians(rotationDelta.toDouble())
        val cos = kotlin.math.cos(rad).toFloat()
        val sin = kotlin.math.sin(rad).toFloat()
        val dx = (offsetX - pivotX) * applied
        val dy = (offsetY - pivotY) * applied
        return copy(
            offsetX = pivotX + dx * cos - dy * sin + panX,
            offsetY = pivotY + dx * sin + dy * cos + panY,
            scale = nextScale,
            rotationDeg = normalizeDegrees(rotationDeg + rotationDelta),
        )
    }

    /** Composes a live anchor drift (AR mode) over the user-placed base. */
    fun withDrift(driftX: Float, driftY: Float, driftRotationDeg: Float): OverlayTransform = copy(
        offsetX = offsetX + driftX,
        offsetY = offsetY + driftY,
        rotationDeg = normalizeDegrees(rotationDeg + driftRotationDeg),
    )

    fun toggledFlipH() = copy(flipH = !flipH)

    fun toggledFlipV() = copy(flipV = !flipV)

    /** Effective X scale for graphicsLayer (flip mirrors the axis). */
    fun effectiveScaleX() = if (flipH) -scale else scale

    /** Effective Y scale for graphicsLayer (flip mirrors the axis). */
    fun effectiveScaleY() = if (flipV) -scale else scale

    /**
     * Where a point of the untransformed overlay lands on screen. Matches graphicsLayer: scale
     * (with flips), then rotate, about the overlay's centre ([centerX], [centerY]), then move.
     */
    fun localToScreen(x: Float, y: Float, centerX: Float, centerY: Float): Pair<Float, Float> {
        val sx = (x - centerX) * effectiveScaleX()
        val sy = (y - centerY) * effectiveScaleY()
        val rad = Math.toRadians(rotationDeg.toDouble())
        val cos = kotlin.math.cos(rad).toFloat()
        val sin = kotlin.math.sin(rad).toFloat()
        return centerX + offsetX + sx * cos - sy * sin to centerY + offsetY + sx * sin + sy * cos
    }

    /** Turns a finger movement on screen into the same movement on the untransformed overlay. */
    fun screenDeltaToLocal(dx: Float, dy: Float): Pair<Float, Float> {
        val rad = Math.toRadians(-rotationDeg.toDouble())
        val cos = kotlin.math.cos(rad).toFloat()
        val sin = kotlin.math.sin(rad).toFloat()
        val rx = dx * cos - dy * sin
        val ry = dx * sin + dy * cos
        return rx / effectiveScaleX() to ry / effectiveScaleY()
    }
}

/** Keeps rotation human-readable in (-180, 180]. */
fun normalizeDegrees(degrees: Float): Float {
    var d = degrees % 360f
    if (d <= -180f) d += 360f
    if (d > 180f) d -= 360f
    // Avoid -0.0 so equality checks stay stable.
    return if (d == 0f) 0f else d
}
