package app.picasso.tracer.ui.common

import app.picasso.tracer.R
import app.picasso.tracer.domain.model.TraceFilter

/** Display name of a filter. */
fun TraceFilter.labelRes(): Int = when (this) {
    TraceFilter.ORIGINAL -> R.string.filter_original
    TraceFilter.GRAYSCALE -> R.string.filter_grayscale
    TraceFilter.HIGH_CONTRAST -> R.string.filter_contrast
    TraceFilter.EDGES -> R.string.filter_edges
    TraceFilter.POSTERIZE -> R.string.filter_posterize
}
