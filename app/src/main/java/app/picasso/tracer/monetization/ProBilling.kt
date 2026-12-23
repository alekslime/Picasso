package app.picasso.tracer.monetization

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.acknowledgePurchase
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

sealed interface ProEvent {
    data object Purchased : ProEvent
    data object Restored : ProEvent
    data object Cancelled : ProEvent
    data object Failed : ProEvent
    data object Unavailable : ProEvent
}

/**
 * One-time "Picasso Pro" purchase. The product ID lives in
 * res/values/monetization.xml and must exist in Play Console before it can
 * sell; every call degrades to [ProEvent.Unavailable] without Play Store.
 *
 * Public surface never exposes Billing types so Hilt's processors never read
 * their newer Kotlin metadata — everything Billing stays in method bodies.
 */
@Singleton
class ProBilling @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: app.picasso.tracer.domain.repository.SettingsRepository,
) : PurchasesUpdatedListener {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile
    private var client: BillingClient? = null

    private val _events = MutableSharedFlow<ProEvent>(extraBufferCapacity = 1)
    val events: SharedFlow<ProEvent> = _events.asSharedFlow()

    fun productId(): String =
        context.getString(app.picasso.tracer.R.string.pro_product_id)

    /** Connects (idempotent) and restores Pro from already-owned purchases. */
    fun connect() {
        val existing = client
        if (existing != null && existing.isReady) {
            scope.launch { restore() }
            return
        }
        // Already connecting: that connection restores when it's up.
        if (existing?.connectionState == BillingClient.ConnectionState.CONNECTING) return
        newClient().startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    scope.launch { restore() }
                } else {
                    _events.tryEmit(ProEvent.Unavailable)
                }
            }

            override fun onBillingServiceDisconnected() {
                // Next buyPro/restore reconnects; no retry loop by design.
            }
        })
    }

    /** Human price for the Pro row, or null when Play is unreachable. */
    suspend fun proPrice(): String? {
        val details = queryProDetails() ?: return null
        return details.oneTimePurchaseOfferDetails?.formattedPrice
    }

    fun buyPro(activity: Activity) {
        scope.launch {
            val details = queryProDetails()
            if (details == null) {
                _events.emit(ProEvent.Unavailable)
                return@launch
            }
            val params = BillingFlowParams.newBuilder()
                .setProductDetailsParamsList(
                    listOf(
                        BillingFlowParams.ProductDetailsParams.newBuilder()
                            .setProductDetails(details)
                            .build(),
                    ),
                )
                .build()
            val result = client?.launchBillingFlow(activity, params)
            if (result?.responseCode == BillingClient.BillingResponseCode.USER_CANCELED) {
                _events.emit(ProEvent.Cancelled)
            } else if (result?.responseCode != BillingClient.BillingResponseCode.OK) {
                _events.emit(ProEvent.Failed)
            }
        }
    }

    /**
     * Syncs Pro with what Play says is owned: unlocks it, finishes any acknowledgement that never
     * went through (Play refunds purchases left unacknowledged for three days), and locks it again
     * after a refund. When Play can't be asked, the current state stays.
     */
    fun restore() {
        scope.launch {
            val purchases = queryPurchases()
            val owned = ownsPro(purchases?.map { it.toOwned() }, productId()) ?: return@launch
            settings.setProUnlocked(owned)
            if (owned) {
                _events.emit(ProEvent.Restored)
                purchases.orEmpty().filter { it.isPaidPro() }.forEach { acknowledgeIfNeeded(it) }
            }
        }
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: List<Purchase>?) {
        scope.launch {
            when (result.responseCode) {
                BillingClient.BillingResponseCode.OK -> {
                    if (handlePurchases(purchases)) _events.emit(ProEvent.Purchased)
                }
                BillingClient.BillingResponseCode.USER_CANCELED -> _events.emit(ProEvent.Cancelled)
                else -> _events.emit(ProEvent.Failed)
            }
        }
    }

    private suspend fun handlePurchases(purchases: List<Purchase>?): Boolean {
        val purchase = purchases?.firstOrNull { it.isPaidPro() } ?: return false
        // Paid is paid: unlock first. A failed acknowledgement is retried on the next connect.
        settings.setProUnlocked(true)
        acknowledgeIfNeeded(purchase)
        return true
    }

    private fun Purchase.toOwned() =
        OwnedPurchase(products, paid = purchaseState == Purchase.PurchaseState.PURCHASED)

    private fun Purchase.isPaidPro(): Boolean = toOwned().isPaid(productId())

    private suspend fun acknowledgeIfNeeded(purchase: Purchase) {
        if (purchase.isAcknowledged) return
        repeat(ACK_ATTEMPTS) { attempt ->
            val result = acknowledge(purchase.purchaseToken)
            if (result.responseCode == BillingClient.BillingResponseCode.OK) return
            if (attempt < ACK_ATTEMPTS - 1) delay(ACK_RETRY_MS shl attempt)
        }
    }

    /** Everything Play says this user owns, or null when Play could not be asked. */
    private suspend fun queryPurchases(): List<Purchase>? {
        val c = client?.takeIf { it.isReady } ?: return null
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.INAPP)
            .build()
        val result = c.queryPurchasesAsync(params)
        if (result.billingResult.responseCode != BillingClient.BillingResponseCode.OK) return null
        return result.purchasesList
    }

    private suspend fun queryProDetails(): ProductDetails? {
        val c = client?.takeIf { it.isReady } ?: run {
            connectAndAwait()
            client?.takeIf { it.isReady }
        } ?: return null
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(productId())
                        .setProductType(BillingClient.ProductType.INAPP)
                        .build(),
                ),
            )
            .build()
        val result = c.queryProductDetails(params)
        if (result.billingResult.responseCode != BillingClient.BillingResponseCode.OK) return null
        return result.productDetailsList?.firstOrNull()
    }

    private suspend fun connectAndAwait() {
        suspendCancellableCoroutine { cont ->
            newClient().startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (cont.isActive) cont.resume(Unit)
                }

                override fun onBillingServiceDisconnected() {
                    if (cont.isActive) cont.resume(Unit)
                }
            })
        }
    }

    /**
     * Replaces the client with a fresh, unconnected one. The old one is closed first, so a
     * reconnect never leaves a second client (and a second purchase listener) behind.
     */
    @Synchronized
    private fun newClient(): BillingClient {
        client?.let { old -> runCatching { old.endConnection() } }
        return BillingClient.newBuilder(context)
            .setListener(this)
            .enablePendingPurchases(
                PendingPurchasesParams.newBuilder()
                    .enableOneTimeProducts()
                    .build(),
            )
            .build()
            .also { client = it }
    }

    private suspend fun acknowledge(token: String): BillingResult {
        val c = client
        if (c == null || !c.isReady) {
            return BillingResult.newBuilder()
                .setResponseCode(BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE)
                .build()
        }
        return c.acknowledgePurchase(
            AcknowledgePurchaseParams.newBuilder().setPurchaseToken(token).build(),
        )
    }

    private companion object {
        const val ACK_ATTEMPTS = 3
        const val ACK_RETRY_MS = 2_000L
    }
}

/** The parts of a Play purchase that decide whether Pro is owned, free of Billing types for tests. */
internal data class OwnedPurchase(val products: List<String>, val paid: Boolean) {
    /** Pending purchases (cash, slow cards) don't count until they are paid. */
    fun isPaid(productId: String): Boolean = paid && productId in products
}

/** Whether Pro is owned, or null when Play could not be asked ([purchases] is null). */
internal fun ownsPro(purchases: List<OwnedPurchase>?, productId: String): Boolean? =
    purchases?.any { it.isPaid(productId) }
