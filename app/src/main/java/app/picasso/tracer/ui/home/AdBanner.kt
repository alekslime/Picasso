package app.picasso.tracer.ui.home

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.picasso.tracer.R
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView

/**
 * Minimal AdMob banner (Home/Library and Settings only — never the camera).
 * Shown only after UMP consent and only for non-Pro users; the caller gates
 * both via [visible].
 */
@Composable
fun AdBanner(
    visible: Boolean,
    adRequest: () -> com.google.android.gms.ads.AdRequest,
    modifier: Modifier = Modifier,
) {
    if (!visible) return
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = LocalContext.current
    val bannerId = stringResource(R.string.admob_banner_id)
    // One view, one request: AdMob refreshes the banner itself, so recomposing must not load again.
    val adView = remember(context) {
        AdView(context).apply {
            setAdSize(AdSize.BANNER)
            adUnitId = bannerId
            loadAd(adRequest())
        }
    }
    DisposableEffect(adView, lifecycleOwner) {
        val observer = object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) = adView.resume()
            override fun onPause(owner: LifecycleOwner) = adView.pause()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(adView) { onDispose { adView.destroy() } }
    AndroidView(
        factory = { adView },
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
    )
}
