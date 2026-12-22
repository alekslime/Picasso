package app.picasso.tracer.domain.model

/** Colour of outline drawings, so lines stay visible on dark or coloured surfaces. */
enum class LineColor(val argb: Long) {
    DARK(0xFF000000),
    WHITE(0xFFFFFFFF),
    ORANGE(0xFFE99A52),
    BLUE(0xFF4FA3FF),
    ;

    companion object {
        fun fromName(name: String?): LineColor? =
            name?.let { runCatching { valueOf(it) }.getOrNull() }
    }
}
