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

/** Read-only Play connection. No RevenueCat configuration, login or purchase listener for a guest. */
internal suspend fun guestPrices(context: Context): List<PremiumOffer> {
    val client = BillingClient.newBuilder(context.applicationContext)
        .setListener { _, _ -> }
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .build()
    try {
        val products = Plan.entries.map {
            QueryProductDetailsParams.Product.newBuilder().setProductId(it.product)
                .setProductType(BillingClient.ProductType.SUBS).build()
        }
        val params = QueryProductDetailsParams.newBuilder().setProductList(products).build()
        return withTimeout(15_000) {
            suspendCancellableCoroutine { next ->
                client.startConnection(object : BillingClientStateListener {
                    override fun onBillingServiceDisconnected() = Unit
                    override fun onBillingSetupFinished(result: BillingResult) {
                        if (!next.isActive) return
                        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                            next.resume(emptyList())
                            return
                        }
                        client.queryProductDetailsAsync(params) { response, details ->
                            if (next.isActive) next.resume(if (response.responseCode != BillingClient.BillingResponseCode.OK)
                                emptyList() else Plan.entries.mapNotNull { plan ->
                                val options = details.productDetailsList.singleOrNull { it.productId == plan.product }
                                    ?.subscriptionOfferDetails.orEmpty().mapNotNull { it.quoteFor(plan)?.let { q -> q to Unit } }
                                chooseOffer(options, System.currentTimeMillis())?.first
                            })
                        }
                    }
                })
            }
        }
    } finally {
        client.endConnection()
    }
}
