package app.picasso.tracer.ui.settings

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.picasso.tracer.R
import app.picasso.tracer.domain.model.PicassoSettings
import app.picasso.tracer.domain.model.ThemeMode
import app.picasso.tracer.domain.repository.SettingsRepository
import app.picasso.tracer.monetization.Ads
import app.picasso.tracer.monetization.ProBilling
import app.picasso.tracer.monetization.ProEvent
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repository: SettingsRepository,
    private val proBilling: ProBilling,
    val ads: Ads,
) : ViewModel() {

    val adsReady: StateFlow<Boolean> = ads.ready

    val privacyOptionsRequired: StateFlow<Boolean> = ads.privacyOptionsRequired

    fun showPrivacyOptions(activity: Activity) {
        ads.showPrivacyOptions(activity) { _errorRes.value = R.string.ad_choices_failed }
    }

    fun privacyPolicyFailed() {
        _errorRes.value = R.string.privacy_policy_failed
    }

    fun ensureAdsConsent(activity: Activity) {
        ads.ensureConsent(activity)
    }

    init {
        proBilling.connect()
        viewModelScope.launch {
            proBilling.events.collect { event ->
                when (event) {
                    ProEvent.Purchased -> _errorRes.value = R.string.pro_welcome
                    ProEvent.Restored -> _errorRes.value = R.string.pro_restored
                    ProEvent.NothingToRestore -> _errorRes.value = R.string.pro_nothing_to_restore
                    ProEvent.Failed -> _errorRes.value = R.string.pro_failed
                    ProEvent.Unavailable -> _errorRes.value = R.string.pro_unavailable
                    ProEvent.Cancelled -> Unit
                }
            }
        }
    }

    private val _proPrice = MutableStateFlow<String?>(null)
    val proPrice: StateFlow<String?> = _proPrice.asStateFlow()

    fun loadProPrice() {
        if (_proPrice.value != null) return
        viewModelScope.launch { _proPrice.value = proBilling.proPrice() }
    }

    fun buyPro(activity: Activity) {
        proBilling.buyPro(activity)
    }

    fun restorePro() {
        proBilling.restore()
    }

    private val _errorRes = MutableStateFlow<Int?>(null)
    val errorRes: StateFlow<Int?> = _errorRes.asStateFlow()

    fun clearError() {
        _errorRes.value = null
    }

    val settings: StateFlow<PicassoSettings> = repository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PicassoSettings())

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { repository.setThemeMode(mode) }
    }

    fun setDefaultOpacity(opacity: Float) {
        viewModelScope.launch { repository.setDefaultOpacity(opacity) }
    }

    fun setDefaultGrid(rows: Int, cols: Int) {
        viewModelScope.launch { repository.setDefaultGrid(rows, cols) }
    }
}
