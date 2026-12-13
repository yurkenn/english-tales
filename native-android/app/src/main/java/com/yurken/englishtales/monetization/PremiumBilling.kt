package com.yurken.englishtales.monetization

import android.app.Activity
import android.content.Context
import com.revenuecat.purchases.*
import com.revenuecat.purchases.models.GoogleSubscriptionOption
import com.revenuecat.purchases.interfaces.ReceiveCustomerInfoCallback
import com.yurken.englishtales.BuildConfig
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Serial identity changes; a delayed login can never purchase for the next learner. */
internal enum class PurchaseOutcome { Completed, Cancelled, Pending }

internal object PremiumBilling {
    private val mutex = Mutex()
    private var owner: String? = null
    val configured get() = BuildConfig.REVENUECAT_PUBLIC_KEY.isNotBlank()
    private suspend fun identify(context: Context, user: String) {
        check(configured && user != "guest")
        if (!Purchases.isConfigured) {
            Purchases.configure(PurchasesConfiguration.Builder(context.applicationContext, BuildConfig.REVENUECAT_PUBLIC_KEY)
                .appUserID(user).build())
            owner = user
        } else if (owner != user) {
            suspendCancellableCoroutine<Unit> { next ->
                Purchases.sharedInstance.logInWith(user, onError = { if(next.isActive) next.resumeWithException(IllegalStateException("billing_identity")) },
                    onSuccess = { _, _ -> if(next.isActive) next.resume(Unit) })
            }
            owner = user
        }
    }
    private suspend fun packages(context: Context, user: String, current: () -> Boolean): List<Package> = mutex.withLock {
        check(current()); identify(context, user); check(current())
        suspendCancellableCoroutine { next ->
            Purchases.sharedInstance.getOfferingsWith(onError = { if(next.isActive) next.resumeWithException(IllegalStateException("billing_offerings")) },
                onSuccess = { if(next.isActive) next.resume(it.all["energy_premium_v1"]?.availablePackages.orEmpty().filter { p -> p.packageType in setOf(PackageType.MONTHLY, PackageType.ANNUAL) }) })
        }
    }
    suspend fun prices(context: Context, user: String, current: () -> Boolean): Map<PremiumOffer, GoogleSubscriptionOption> {
        val packages = packages(context, user, current)
        return Plan.entries.mapNotNull { plan ->
            val type = if (plan == Plan.MONTHLY) PackageType.MONTHLY else PackageType.ANNUAL
            val options = packages.singleOrNull { it.packageType == type }?.product?.subscriptionOptions.orEmpty()
                .filterIsInstance<GoogleSubscriptionOption>().mapNotNull { option ->
                    option.quoteFor(plan)?.let { it to option }
                }
            chooseOffer(options, System.currentTimeMillis())
        }.toMap()
    }

    // Advisory only. Only EnergyRepository grants access, including during grace.
    suspend fun status(context: Context, user: String, current: () -> Boolean): BillingStatus = mutex.withLock {
        check(current())
        identify(context, user)
        check(current())
        suspendCancellableCoroutine { next ->
            Purchases.sharedInstance.getCustomerInfo(CacheFetchPolicy.FETCH_CURRENT, object : ReceiveCustomerInfoCallback {
                override fun onReceived(customerInfo: CustomerInfo) {
                    val info = customerInfo.entitlements.all["premium"]
                    val issue = info?.billingIssueDetectedAt != null
                    val end = info?.takeIf { !issue && it.isActive && it.willRenew && it.periodType == PeriodType.TRIAL }
                        ?.expirationDate?.time
                    if (next.isActive) next.resume(BillingStatus(issue, end))
                }
                override fun onError(error: PurchasesError) {
                    if (next.isActive) next.resumeWithException(IllegalStateException("billing_status"))
                }
            })
        }
    }

    suspend fun purchase(activity: Activity, user: String, selected: GoogleSubscriptionOption, current: () -> Boolean): PurchaseOutcome = mutex.withLock {
        check(current()); identify(activity, user); check(current())
        suspendCancellableCoroutine { next ->
            Purchases.sharedInstance.purchaseWith(PurchaseParams.Builder(activity, selected).build(),
                onError = { error, cancelled -> if(next.isActive) {
                    when {
                        error.code==PurchasesErrorCode.PaymentPendingError -> next.resume(PurchaseOutcome.Pending)
                        cancelled -> next.resume(PurchaseOutcome.Cancelled)
                        else -> next.resumeWithException(IllegalStateException("billing_purchase"))
                    }
                } },
                onSuccess = { _, _ -> if(next.isActive) next.resume(PurchaseOutcome.Completed) })
        }
    }
    suspend fun restore(context: Context, user: String, current: () -> Boolean): Unit = mutex.withLock {
        check(current()); identify(context, user); check(current())
        suspendCancellableCoroutine { next ->
            Purchases.sharedInstance.restorePurchasesWith(onError = { if(next.isActive) next.resumeWithException(IllegalStateException("billing_restore")) },
                onSuccess = { if(next.isActive) next.resume(Unit) })
        }
    }
    suspend fun signOut() = mutex.withLock {
        if (!Purchases.isConfigured || owner == null) return@withLock
        suspendCancellableCoroutine<Unit> { next ->
            Purchases.sharedInstance.logOutWith(onError = { if(next.isActive) next.resume(Unit) },
                onSuccess = { if(next.isActive) next.resume(Unit) })
        }
        owner = null
    }
}
