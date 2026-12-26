package app.rocketjunkie.supporter

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.acknowledgePurchase
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The Play Billing Library, behind [BillingGateway]. One connection, opened on first use and again when Play drops it. If Play cannot be reached
 * (no Play Store, no network, or a slow answer) the calls say so, and the caller keeps what it had.
 */
class PlayBilling(context: Context) : BillingGateway {
    private var purchase: CompletableDeferred<BuyResult>? = null

    private val client: BillingClient = BillingClient.newBuilder(context.applicationContext)
        .setListener(PurchasesUpdatedListener { result, purchases -> purchase?.complete(resultOf(result, purchases)) })
        // A one-time product can be pending (cash, a slow payment): it is not complete until Play says so.
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    private var details: ProductDetails? = null

    private suspend fun connected(): Boolean {
        if (client.isReady) return true
        return withTimeoutOrNull(CONNECT_TIMEOUT_MS) {
            suspendCancellableCoroutine { done ->
                client.startConnection(object : BillingClientStateListener {
                    override fun onBillingSetupFinished(result: BillingResult) {
                        if (done.isActive) done.resume(result.responseCode == BillingClient.BillingResponseCode.OK)
                    }

                    override fun onBillingServiceDisconnected() = Unit
                })
            }
        } ?: false
    }

    private fun Purchase.owned() = productIds.map {
        OwnedPurchase(
            productId = it,
            token = purchaseToken,
            state = if (purchaseState == Purchase.PurchaseState.PURCHASED) PurchaseState.PURCHASED else PurchaseState.PENDING,
            acknowledged = isAcknowledged,
        )
    }

    override suspend fun owned(): OwnedQuery {
        if (!connected()) return OwnedQuery.Unreachable
        val result = client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build())
        if (result.billingResult.responseCode != BillingClient.BillingResponseCode.OK) return OwnedQuery.Unreachable
        // A purchase in the UNSPECIFIED state is nothing yet.
        return OwnedQuery.Reached(result.purchasesList.filter { it.purchaseState != Purchase.PurchaseState.UNSPECIFIED_STATE }.flatMap { it.owned() })
    }

    private suspend fun productDetails(): ProductDetails? {
        details?.let { return it }
        if (!connected()) return null
        val product = QueryProductDetailsParams.Product.newBuilder().setProductId(SUPPORTER_PRODUCT_ID).setProductType(BillingClient.ProductType.INAPP).build()
        val result = client.queryProductDetails(QueryProductDetailsParams.newBuilder().setProductList(listOf(product)).build())
        if (result.billingResult.responseCode != BillingClient.BillingResponseCode.OK) return null
        return result.productDetailsList?.firstOrNull()?.also { details = it }
    }

    override suspend fun price(): String? = productDetails()?.oneTimePurchaseOfferDetails?.formattedPrice

    override suspend fun buy(activity: Activity): BuyResult {
        val product = productDetails() ?: return BuyResult.Failed
        val waiting = CompletableDeferred<BuyResult>().also { purchase = it }
        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(product).build()))
            .build()
        val launched = client.launchBillingFlow(activity, params)
        if (launched.responseCode != BillingClient.BillingResponseCode.OK) {
            purchase = null
            return resultOf(launched, null)
        }
        return try {
            waiting.await()
        } finally {
            purchase = null
        }
    }

    override suspend fun acknowledge(token: String): Boolean {
        if (!connected()) return false
        val result = client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(token).build())
        return result.responseCode == BillingClient.BillingResponseCode.OK
    }

    private fun resultOf(result: BillingResult, purchases: List<Purchase>?): BuyResult = when (result.responseCode) {
        BillingClient.BillingResponseCode.OK -> {
            val mine = purchases.orEmpty().flatMap { p -> p.owned().filter { it.productId == SUPPORTER_PRODUCT_ID } }.firstOrNull()
            when (mine?.state) {
                PurchaseState.PURCHASED -> BuyResult.Purchased(mine)
                PurchaseState.PENDING -> BuyResult.Pending
                null -> BuyResult.Failed
            }
        }
        BillingClient.BillingResponseCode.USER_CANCELED -> BuyResult.Cancelled
        BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> BuyResult.AlreadyOwned
        else -> BuyResult.Failed
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 8_000L
    }
}
