package com.yurken.englishtales.monetization

import android.content.Context
import com.android.billingclient.api.*
import com.revenuecat.purchases.models.GoogleSubscriptionOption
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume

// The same Play pricing phases feed the guest preview and the exact RevenueCat purchase token.
internal fun ProductDetails.SubscriptionOfferDetails.quoteFor(plan: Plan): PremiumOffer? {
    if (installmentPlanDetails != null || "rc-ignore-offer" in offerTags) return null
    return quote(plan, basePlanId, offerId == null, pricingPhases.pricingPhaseList.map {
        Phase(StorePrice(it.priceAmountMicros, it.priceCurrencyCode, it.formattedPrice), it.billingPeriod,
            it.recurrenceMode == ProductDetails.RecurrenceMode.INFINITE_RECURRING, it.billingCycleCount)
    })
}

internal fun GoogleSubscriptionOption.quoteFor(plan: Plan): PremiumOffer? =
    productDetails.takeIf { it.productId == plan.product }?.subscriptionOfferDetails
        ?.singleOrNull { it.offerToken == offerToken }?.quoteFor(plan)

/** Read-only Play connection. No RevenueCat configuration, login or purchase listener. */
private suspend fun <T> play(context: Context, query: BillingClient.((T?) -> Unit) -> Unit): T? {
    val client = BillingClient.newBuilder(context.applicationContext)
        .setListener { _, _ -> }
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .build()
    try {
        return withTimeout(15_000) {
            suspendCancellableCoroutine { next ->
                fun done(value: T?) { if (next.isActive) next.resume(value) }
                client.startConnection(object : BillingClientStateListener {
                    override fun onBillingServiceDisconnected() = Unit
                    override fun onBillingSetupFinished(result: BillingResult) {
                        if (result.responseCode != BillingClient.BillingResponseCode.OK) done(null)
                        else if (next.isActive) client.query(::done)
                    }
                })
            }
        }
    } finally {
        client.endConnection()
    }
}

internal suspend fun guestPrices(context: Context): List<PremiumOffer> = play<List<PremiumOffer>>(context) { done ->
    val products = Plan.entries.map {
        QueryProductDetailsParams.Product.newBuilder().setProductId(it.product)
            .setProductType(BillingClient.ProductType.SUBS).build()
    }
    queryProductDetailsAsync(QueryProductDetailsParams.newBuilder().setProductList(products).build()) { response, details ->
        done(if (response.responseCode != BillingClient.BillingResponseCode.OK) null else Plan.entries.mapNotNull { plan ->
            val options = details.productDetailsList.singleOrNull { it.productId == plan.product }
                ?.subscriptionOfferDetails.orEmpty().mapNotNull { it.quoteFor(plan)?.let { q -> q to Unit } }
            chooseOffer(options, System.currentTimeMillis())?.first
        })
    }
}.orEmpty()

/** Play lists completed and still-pending orders. False means it answered and has neither; null means it did not answer. */
internal suspend fun playHasOrder(context: Context): Boolean? = play(context) { done ->
    queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()) { response, orders ->
        done(if (response.responseCode != BillingClient.BillingResponseCode.OK) null
            else orders.any { order -> order.products.any { id -> Plan.entries.any { it.product == id } } })
    }
}
