package app.picasso.tracer.camera

/**
 * Decides where the overlay goes from how the paper looks in each AR frame.
 *
 * The paper and a resting phone don't move, so while the phone rests the overlay is held perfectly
 * still, and whatever the tracker's estimate wanders meanwhile (a drawing hand over blank paper
 * confuses it) is dropped. When the phone moves, only that movement is added.
 */
class PaperFollower {
    /** From where the user placed things to where they belong on screen now. */
    var shown: ScreenWarp = ScreenWarp.IDENTITY
        private set

    /** Turns a surface-to-screen view into the overlay's mapping; null until the first frame. */
    private var fromSurface: ScreenWarp? = null
    private var holding = false
    private val recent = ArrayDeque<Pair<Long, ScreenWarp>>()

    /** [surface] is the paper's [ScreenWarp.ofLevelSurface] at [timeNs]; [resting] is the phone's state. */
    fun onFrame(timeNs: Long, surface: ScreenWarp, resting: Boolean): ScreenWarp {
        val before = recent.lastOrNull { timeNs - it.first >= NOTICE_NS } ?: recent.firstOrNull()
        recent.addLast(timeNs to surface)
        while (timeNs - recent.first().first > 2 * NOTICE_NS) recent.removeFirst()
        if (resting) {
            holding = true
            if (fromSurface == null) fromSurface = continueFrom(surface)
            return shown
        }
        if (holding || fromSurface == null) {
            // Start from just before the movement was noticed, so its beginning isn't lost.
            fromSurface = (if (holding) before?.second else null).let { continueFrom(it ?: surface) }
            holding = false
        }
        val back = fromSurface ?: return shown
        shown = (surface * back).normalized() ?: shown
        return shown
    }

    /** A different surface estimate follows; the overlay carries on from where it is. */
    fun changeSurface() {
        fromSurface = null
        recent.clear()
    }

    /** Tracking dropped out: old views say nothing about the moment it comes back. */
    fun pause() = recent.clear()

    /** Back to where the user placed things. */
    fun reset() {
        shown = ScreenWarp.IDENTITY
        holding = false
        changeSurface()
    }

    private fun continueFrom(surface: ScreenWarp): ScreenWarp? = surface.inverse()?.let { it * shown }

    private companion object {
        /** Movement is noticed by the motion sensors well within this time. */
        const val NOTICE_NS = 150_000_000L
    }
}

/** Tells from the motion sensors whether the phone rests on something. */
class RestDetector {
    private var lastMoveNs: Long? = null

    fun onTurnRate(timeNs: Long, radPerSec: Float) = onReading(timeNs, radPerSec > MAX_TURN)

    /** Acceleration without gravity. */
    fun onAcceleration(timeNs: Long, metresPerSec2: Float) = onReading(timeNs, metresPerSec2 > MAX_ACCELERATION)

    private fun onReading(timeNs: Long, moving: Boolean) {
        if (moving || lastMoveNs == null) lastMoveNs = timeNs
    }

    fun isResting(timeNs: Long): Boolean = lastMoveNs?.let { timeNs - it > SETTLE_NS } ?: false

    fun reset() {
        lastMoveNs = null
    }

    private companion object {
        const val MAX_TURN = 0.03f
        const val MAX_ACCELERATION = 0.15f

        /** Time for the phone to stop rocking, and for the tracker to catch up with it. */
        const val SETTLE_NS = 500_000_000L
    }
}
