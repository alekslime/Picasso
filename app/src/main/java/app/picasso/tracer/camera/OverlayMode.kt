package app.picasso.tracer.camera

/** Which overlay positioning strategy the trace screen uses. */
enum class OverlayMode {
    /** Fixed overlay positioned by touch gestures. */
    CLASSIC,

    /** Overlay anchored to the paper: it stays on it as the phone moves, see [ArEngine]. */
    AR,
}

/**
 * What keeps the overlay on the paper in AR mode: [VISION] follows the paper in the camera picture
 * ([PaperWatcher]) and works on every phone; [CORE] is ARCore, where the phone has it.
 */
enum class ArEngine { OFF, VISION, CORE }
