package app.rocketjunkie.supporter

import android.app.Activity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The Supporter pack (#22, CONTEXT.md "Supporter"): a one-time, non-consumable purchase on Google Play that removes the ad for good.
 * "Supporter pack: remove ads (supports development)". The product id is created in Play Console by the owner (docs/supporter.md).
 */
const val SUPPORTER_PRODUCT_ID = "supporter_pack"

enum class PurchaseState { PURCHASED, PENDING }

/** A purchase Play reports the phone's Google account owns. */
data class OwnedPurchase(val productId: String, val token: String, val state: PurchaseState, val acknowledged: Boolean)

/** What Play said when asked what is owned. A failed ask is [Unreachable], and is never the same as owning nothing. */
sealed interface OwnedQuery {
    data class Reached(val purchases: List<OwnedPurchase>) : OwnedQuery

    data object Unreachable : OwnedQuery
}

sealed interface BuyResult {
    data class Purchased(val purchase: OwnedPurchase) : BuyResult

    /** The payment is still processing: nothing is removed until Play says it completed. */
    data object Pending : BuyResult

    /** Play says this account already owns it: the owned purchases are read again. */
    data object AlreadyOwned : BuyResult

    data object Cancelled : BuyResult

    data object Failed : BuyResult
}

/**
 * The Play Billing Library behind our own interface (#22), so the purchase, restore and refund flows run without Play: [PlayBilling]
 * is the real one, and the tests have a fake.
 */
interface BillingGateway {
    /** What the phone's own purchase query says is owned. */
    suspend fun owned(): OwnedQuery

    /** The price as Play reports it for this account (it varies by region), formatted, or null when the product cannot be had. */
    suspend fun price(): String?

    /** Opens Play's purchase sheet. */
    suspend fun buy(activity: Activity): BuyResult

    /** Acknowledges a purchase, which Play wants within 3 days or it refunds the purchase. True when done. */
    suspend fun acknowledge(token: String): Boolean
}

/** What the Supporter rows say. */
enum class SupporterNotice { THANKS, PENDING, FAILED, RESTORED, NOTHING_TO_RESTORE, UNAVAILABLE }

data class SupporterState(
    /** The ads are removed. */
    val supporter: Boolean,
    /** Play's formatted price, once known. Never hard-coded here: it varies by region. */
    val price: String? = null,
    val notice: SupporterNotice? = null,
    val busy: Boolean = false,
)

/**
 * The entitlement (#22). The result of the purchase is the `adsRemoved` flag on the phone. It is checked against Play each time the app starts
 * and resumes, so a reinstall restores it with no action, "Restore purchase" does the same on demand, and a refund drops it at the next check.
 * No server: purchases are not verified on our backend, and a rooted phone could fake the flag, which is accepted.
 */
class SupporterController(
    private val billing: BillingGateway,
    private val adsRemoved: () -> Boolean,
    private val setAdsRemoved: (Boolean) -> Unit,
    /** Called when the ads have just been removed, to take the ad off the screen at once. */
    private val onRemoved: () -> Unit,
) {
    private val mutex = Mutex()
    private val _state = MutableStateFlow(SupporterState(supporter = adsRemoved()))
    val state: StateFlow<SupporterState> = _state.asStateFlow()

    /**
     * Reads what Play says is owned and makes the flag agree: a completed purchase sets it (and is acknowledged now, which also settles one
     * that was never acknowledged), anything else clears it. A pending purchase does not remove ads. If Play cannot be reached the stored flag
     * stays as it is, so a failed check never turns ads on. Returns what Play said.
     */
    suspend fun refresh(): OwnedQuery = mutex.withLock { check() }

    private suspend fun check(): OwnedQuery {
        val query = billing.owned()
        if (query !is OwnedQuery.Reached) return query
        val completed = query.purchases.firstOrNull { it.productId == SUPPORTER_PRODUCT_ID && it.state == PurchaseState.PURCHASED }
        if (completed == null) {
            apply(false)
        } else {
            apply(true)
            if (!completed.acknowledged) billing.acknowledge(completed.token)
        }
        return query
    }

    private fun apply(removed: Boolean) {
        val was = adsRemoved()
        if (was != removed) setAdsRemoved(removed)
        _state.update { it.copy(supporter = removed) }
        if (removed && !was) onRemoved()
    }

    /** The price for the "Support Rocket Junkie" row, from Play. */
    suspend fun loadPrice() {
        val price = billing.price()
        _state.update { it.copy(price = price) }
    }

    /** "Support Rocket Junkie": opens the purchase. */
    suspend fun buy(activity: Activity) = mutex.withLock {
        _state.update { it.copy(busy = true, notice = null) }
        val notice = when (val result = billing.buy(activity)) {
            is BuyResult.Purchased -> {
                // Set at once, and acknowledged as soon as it is seen: Play refunds one that is not within 3 days.
                apply(true)
                if (!result.purchase.acknowledged) billing.acknowledge(result.purchase.token)
                SupporterNotice.THANKS
            }
            BuyResult.Pending -> SupporterNotice.PENDING
            BuyResult.AlreadyOwned -> if (check() is OwnedQuery.Reached && adsRemoved()) SupporterNotice.RESTORED else SupporterNotice.UNAVAILABLE
            BuyResult.Cancelled -> null
            BuyResult.Failed -> SupporterNotice.FAILED
        }
        _state.update { it.copy(busy = false, notice = notice) }
    }

    /** "Restore purchase": the same check, with an answer. */
    suspend fun restore() = mutex.withLock {
        _state.update { it.copy(busy = true, notice = null) }
        val had = adsRemoved()
        val notice = when (check()) {
            OwnedQuery.Unreachable -> SupporterNotice.UNAVAILABLE
            is OwnedQuery.Reached -> if (adsRemoved()) (if (had) SupporterNotice.THANKS else SupporterNotice.RESTORED) else SupporterNotice.NOTHING_TO_RESTORE
        }
        _state.update { it.copy(busy = false, notice = notice) }
    }

    fun dismissNotice() = _state.update { it.copy(notice = null) }
}
