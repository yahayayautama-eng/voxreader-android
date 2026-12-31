package com.voxleaf.reader.billing

import android.app.Activity
import android.content.Context
import android.util.Log
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClient.ProductType
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.voxleaf.reader.data.local.datastore.AppSettingsManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The Pro unlock through Google Play Billing: one one-time product, [PRODUCT_ID], created in Play
 * Console. The last known state is cached in settings so Pro works offline; [refresh] reconciles it
 * whenever Google Play can answer, and leaves it alone when it can't.
 *
 * Purchase signatures are not verified on the device, the same as in the huawei build. That only
 * stops casual tampering; add it if piracy shows up.
 */
@Singleton
class ProStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: AppSettingsManager
) {
    val isPro: Flow<Boolean> = settings.proUnlockedFlow

    private val _price = MutableStateFlow<String?>(null)

    /** Localized price from the store, null until it answers. */
    val price: StateFlow<String?> = _price.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val connecting = Mutex()
    private var product: ProductDetails? = null

    private val client: BillingClient by lazy {
        BillingClient.newBuilder(context)
            .setListener { result, purchases ->
                when (result.responseCode) {
                    BillingResponseCode.OK -> scope.launch { purchases.orEmpty().forEach { accept(it) } }
                    BillingResponseCode.ITEM_ALREADY_OWNED -> scope.launch { refresh() }
                }
            }
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
            .build()
    }

    suspend fun refresh() {
        if (!connect()) return
        val owned = queryOwned()
        if (owned != null) {
            val pro = owned.filter(::isPaidPro)
            settings.setProUnlocked(pro.isNotEmpty())
            pro.forEach { acknowledge(it) }
        }
        queryProduct()
    }

    /** True once Google Play's payment sheet is open, or Pro turned out to be owned already. */
    suspend fun launchPurchase(activity: Activity): Boolean {
        if (!connect()) return false
        val details = product ?: queryProduct() ?: return false
        val item = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(details)
        details.oneTimePurchaseOfferDetails?.offerToken?.let(item::setOfferToken)
        val result = client.launchBillingFlow(
            activity,
            BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(item.build())).build()
        )
        if (result.responseCode == BillingResponseCode.ITEM_ALREADY_OWNED) refresh()
        return result.responseCode == BillingResponseCode.OK ||
            result.responseCode == BillingResponseCode.ITEM_ALREADY_OWNED
    }

    private suspend fun accept(purchase: Purchase) {
        if (!isPaidPro(purchase)) return
        settings.setProUnlocked(true)
        acknowledge(purchase)
    }

    /** A pending purchase (cash, a bank transfer) unlocks nothing until Google Play has the money. */
    private fun isPaidPro(purchase: Purchase): Boolean =
        PRODUCT_ID in purchase.products && purchase.purchaseState == Purchase.PurchaseState.PURCHASED

    /** Google refunds a purchase that the app hasn't acknowledged within three days. */
    private suspend fun acknowledge(purchase: Purchase) {
        if (purchase.isAcknowledged) return
        val params = AcknowledgePurchaseParams.newBuilder().setPurchaseToken(purchase.purchaseToken).build()
        val code = suspendCancellableCoroutine { continuation ->
            client.acknowledgePurchase(params) { if (continuation.isActive) continuation.resume(it.responseCode) }
        }
        if (code != BillingResponseCode.OK) Log.w(TAG, "Acknowledge failed ($code); the next refresh retries it")
    }

    private suspend fun connect(): Boolean = connecting.withLock {
        if (client.isReady) return@withLock true
        suspendCancellableCoroutine { continuation ->
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (continuation.isActive) continuation.resume(result.responseCode == BillingResponseCode.OK)
                }

                override fun onBillingServiceDisconnected() {
                    if (continuation.isActive) continuation.resume(false)
                }
            })
        }
    }

    private suspend fun queryOwned(): List<Purchase>? = suspendCancellableCoroutine { continuation ->
        client.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder().setProductType(ProductType.INAPP).build()
        ) { result, purchases ->
            if (continuation.isActive) {
                continuation.resume(purchases.takeIf { result.responseCode == BillingResponseCode.OK })
            }
        }
    }

    private suspend fun queryProduct(): ProductDetails? {
        val wanted = QueryProductDetailsParams.Product.newBuilder()
            .setProductId(PRODUCT_ID)
            .setProductType(ProductType.INAPP)
            .build()
        val found = suspendCancellableCoroutine<ProductDetails?> { continuation ->
            client.queryProductDetailsAsync(
                QueryProductDetailsParams.newBuilder().setProductList(listOf(wanted)).build()
            ) { _, result ->
                if (continuation.isActive) continuation.resume(result.productDetailsList.firstOrNull())
            }
        }
        if (found != null) {
            product = found
            _price.value = found.oneTimePurchaseOfferDetails?.formattedPrice
        }
        return found
    }

    companion object {
        /** Must match the one-time product ID in Play Console. */
        const val PRODUCT_ID = "vox_pro_unlock"
        private const val TAG = "ProStore"
    }
}
