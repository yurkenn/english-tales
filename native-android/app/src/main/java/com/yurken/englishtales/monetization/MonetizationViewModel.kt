package com.yurken.englishtales.monetization

import android.app.Activity
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.revenuecat.purchases.models.GoogleSubscriptionOption
import com.yurken.englishtales.BuildConfig
import com.yurken.englishtales.ads.CompletionAds
import com.yurken.englishtales.ads.EnergyAdOutcome
import com.yurken.englishtales.analytics.*
import com.yurken.englishtales.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** All IO is serialized. A generation also isolates sign-out/sign-in to the same UUID. */
class MonetizationViewModel(application: Application): AndroidViewModel(application) {
    private val repository = EnergyRepository(application, LearningSyncRuntime.accounts(application),
        if(LearningSyncRuntime.configured()) LearningSyncHttp(BuildConfig.SUPABASE_URL,BuildConfig.SUPABASE_PUBLISHABLE_KEY) else null)
    private val serial=Mutex()
    private var owner="guest"
    private var scope=Long.MIN_VALUE
    private var legacy=emptySet<String>()
    @Volatile private var generation=0L
    @Volatile private var lastPremiumCheck=0L
    private val mutable=MutableStateFlow(MonetizationUi())
    internal val state: StateFlow<MonetizationUi> = mutable
    private var options = emptyMap<PremiumOffer, GoogleSubscriptionOption>()
    private var checkout: Checkout? = null

    private fun signal(event: MonetizationEvent, source: PaywallSource? = null, plan: Plan? = null) {
        viewModelScope.launch(Dispatchers.IO) { ProductAnalytics.get(getApplication()).monetization(event, source, plan) }
    }
    internal fun paywallViewed(source: PaywallSource) {
        if (mutable.value.priced) signal(MonetizationEvent.PAYWALL, source)
    }
    internal fun select(source: PaywallSource, plan: Plan) = signal(MonetizationEvent.SELECT, source, plan)
    internal fun dismissReceipt() { mutable.value = mutable.value.copy(receipt = null) }

    internal fun accessFor(owner: String, scope: Long, used: Boolean): MemoryAccess {
        val ui = mutable.value
        return memoryAccess(BuildConfig.MONETIZATION_ENABLED, ui.ready && this.owner == owner && this.scope == scope,
            ui.policyEnabled && ui.energy?.enabled != false, ui.premium, used)
    }

    fun bind(owner: String,scope: Long,legacy: Set<String>) {
        if(this.owner==owner && this.scope==scope) return
        this.owner=owner;this.scope=scope;this.legacy=legacy;generation++;lastPremiumCheck=0
        checkout = null
        options = emptyMap()
        mutable.value=MonetizationUi()
        if(owner=="guest") viewModelScope.launch {PremiumBilling.signOut()}
        refresh()
    }

    // Called under serial only for a fresh response. A cached entitlement cannot consume a payment.
    private suspend fun accept(value: EnergyState, enabled: Boolean = mutable.value.policyEnabled, restore: Boolean = false) {
        val pending = checkout
        val active = value.premium(System.currentTimeMillis())
        var receipt = mutable.value.receipt
        if (active && pending != null) {
            val request = generation
            val user = owner
            withContext(Dispatchers.IO) { runCatching { repository.savePending(user, null) } }
            if (request != generation) return
            checkout = null
            signal(MonetizationEvent.PURCHASE, pending.source, pending.plan)
            receipt = Receipt.Purchased(pending.story)
        }
        if (restore) {
            if (active) signal(MonetizationEvent.RESTORE)
            receipt = if (active) Receipt.Restored else Receipt.NoneFound
        }
        mutable.value = mutable.value.copy(energy = value, policyEnabled = enabled && value.enabled,
            adPending = value.pendingAdRewards > 0, purchasePending = checkout != null, receipt = receipt, ready = true)
    }

    /** A payment cancelled in Google Play never reports back. Only when Play itself has no order may the learner buy again. */
    private suspend fun settlePending(request: Long, user: String) {
        val order = checkout ?: return
        val listed = runCatching { playHasOrder(getApplication()) }.getOrNull()
        if (listed != false || request != generation || checkout !== order || mutable.value.premium) return
        val saved = withContext(Dispatchers.IO) { runCatching { repository.savePending(user, null) } }
        if (saved.isFailure || request != generation) return
        checkout = null
        mutable.value = mutable.value.copy(purchasePending = false)
    }

    private fun updateStatus() {
        val request = generation
        val user = owner
        if (user == "guest" || !PremiumBilling.configured) return
        viewModelScope.launch {
            val status = runCatching { PremiumBilling.status(getApplication(), user) { request == generation } }
            if (request == generation) mutable.value = mutable.value.copy(status = status.getOrDefault(BillingStatus()))
        }
    }

    fun refresh() {
        if(!BuildConfig.MONETIZATION_ENABLED) return
        val request=generation;val user=owner;val old=legacy
        updateStatus()
        viewModelScope.launch {serial.withLock {
            if (request != generation) return@withLock
            val local=withContext(Dispatchers.IO) {runCatching {
                Triple(repository.cached(user,old),repository.cachedPolicy(),repository.pending(user))
            }.getOrNull()}
            if(request!=generation) return@withLock
            checkout = checkout ?: local?.third
            mutable.value=mutable.value.copy(energy=local?.first ?: mutable.value.energy,
                policyEnabled=local?.second ?: mutable.value.policyEnabled,purchasePending=checkout != null,
                ready = local != null || mutable.value.ready)
            val needsVerification = checkout != null
            val result=withContext(Dispatchers.IO) {runCatching {
                val enabled=repository.policy()
                val shouldVerify=user!="guest" && PremiumBilling.configured && needsVerification &&
                    System.currentTimeMillis()-lastPremiumCheck>30_000
                val value=if(shouldVerify) {
                    lastPremiumCheck=System.currentTimeMillis();repository.syncPremium(user,old)
                } else repository.refresh(user,old)
                value to enabled
            }}
            if(request==generation) result.onSuccess {(value,enabled) ->
                accept(value,enabled)
                if (request == generation) settlePending(request,user)
            }
        }}
    }

    fun authorize(story: String,onDenied: (confirmed: Boolean)->Unit,onAllowed: ()->Unit) {
        if(!BuildConfig.MONETIZATION_ENABLED) {onAllowed();return}
        val request=generation;val user=owner;val old=legacy
        viewModelScope.launch {serial.withLock {
            if(request!=generation) {authorize(story,onDenied,onAllowed);return@withLock}
            mutable.value=mutable.value.copy(busy=true,error=false)
            val result=withContext(Dispatchers.IO) {runCatching {
                if(!repository.cachedPolicy()) null to true else repository.open(user,old,story)
            }}
            if(request!=generation) {authorize(story,onDenied,onAllowed);return@withLock}
            val energy = result.getOrNull()?.first
            mutable.value=mutable.value.copy(busy=false,error=result.isFailure,energy=energy ?: mutable.value.energy)
            if(result.getOrNull()?.second==true) onAllowed()
            else {
                val confirmed = result.isSuccess && energy?.balance == 0 && energy.enabled
                if(confirmed) signal(MonetizationEvent.LIMIT)
                onDenied(confirmed)
            }
        }}
    }

    internal fun offers(force: Boolean=false) {
        val ui = mutable.value
        if (!PremiumBilling.configured || ui.busy || ui.loading || !ui.canOffer || (ui.offersLoaded && !force)) return
        val request=generation;val user=owner
        viewModelScope.launch {
            mutable.value = mutable.value.copy(loading = true, error = false, offers = emptyList())
            val result = runCatching {
                if (user == "guest") guestPrices(getApplication())
                else {
                    val fetched = PremiumBilling.prices(getApplication(), user) { request == generation }
                    if (request == generation) options = fetched
                    fetched.keys.toList()
                }
            }
            if (request == generation) mutable.value = mutable.value.copy(offers = result.getOrDefault(emptyList()),
                offersLoaded = true, loading = false, error = result.isFailure)
        }
    }

    internal fun buy(activity: Activity, selected: PremiumOffer, source: PaywallSource, story: String?) {
        if (!mutable.value.priced || mutable.value.offers.none { it === selected }) return
        val option = options[selected] ?: return
        billing(activity, option, Checkout(source, selected.plan, story))
    }
    internal fun restore(activity: Activity) = billing(activity, null, null)

    private fun billing(activity: Activity, option: GoogleSubscriptionOption?, order: Checkout?) {
        if(owner=="guest" || !PremiumBilling.configured || mutable.value.busy || mutable.value.purchasePending) return
        val request=generation;val user=owner;val old=legacy
        viewModelScope.launch {
            mutable.value=mutable.value.copy(busy=true,error=false,receipt=null)
            if (order != null) signal(MonetizationEvent.START, order.source, order.plan)
            val result = runCatching {
                val outcome = if (option == null) {
                    PremiumBilling.restore(activity, user) { request == generation }
                    PurchaseOutcome.Completed
                } else PremiumBilling.purchase(activity, user, option) { request == generation }
                if (outcome == PurchaseOutcome.Cancelled) {
                    signal(MonetizationEvent.CANCEL, order?.source, order?.plan)
                    return@runCatching
                }
                serial.withLock {
                    if (order != null) {
                        if (request == generation) {
                            checkout = order
                            mutable.value = mutable.value.copy(purchasePending = true)
                        }
                        withContext(Dispatchers.IO) { repository.savePending(user, order) }
                    }
                    if (request != generation || outcome == PurchaseOutcome.Pending) return@withLock
                    val value = withContext(Dispatchers.IO) { repository.syncPremium(user,old) }
                    if (request == generation) accept(value, restore = option == null)
                }
            }
            if (request != generation) return@launch
            if (order != null) {
                if (checkout != null) signal(MonetizationEvent.PENDING, order.source, order.plan)
                else if (result.isFailure) signal(MonetizationEvent.FAIL, order.source, order.plan)
            }
            mutable.value=mutable.value.copy(busy=false,error=result.isFailure)
            updateStatus()
        }
    }
    fun verifyPremium() {
        if(owner=="guest" || !PremiumBilling.configured || mutable.value.busy) {refresh();return}
        val request=generation;val user=owner;val old=legacy
        viewModelScope.launch {
            mutable.value=mutable.value.copy(busy=true,error=false)
            serial.withLock {
                val result=withContext(Dispatchers.IO) {runCatching {
                    lastPremiumCheck=System.currentTimeMillis()
                    repository.syncPremium(user,old)
                }}
                if(request==generation) {
                    result.onSuccess {accept(it); if (request == generation) settlePending(request,user)}
                    if (request == generation) mutable.value=mutable.value.copy(busy=false,error=result.isFailure)
                }
            }
            if (request == generation) updateStatus()
        }
    }
    fun reward(ads: CompletionAds) {
        val energy=mutable.value.energy
        if(owner=="guest" || mutable.value.busy || mutable.value.adPending || mutable.value.premium || energy==null ||
            energy.adCredits+energy.pendingAdRewards>=3) return
        if(!ads.canRewardEnergy()) {mutable.value=mutable.value.copy(error=true);return}
        val request=generation;val user=owner;val old=legacy
        viewModelScope.launch {
            mutable.value=mutable.value.copy(busy=true,error=false)
            val nonce=serial.withLock {withContext(Dispatchers.IO) {runCatching {repository.beginReward(user)}}}
            if(request!=generation) return@launch
            if(nonce.isFailure) {
                val code=(nonce.exceptionOrNull() as? LearningSyncFailure)?.code
                mutable.value=mutable.value.copy(busy=false,error=code !in setOf("pending_reward","ad_limit_reached","energy_disabled","premium_active"),
                    adPending=code=="pending_reward")
                refresh();return@launch
            }
            signal(MonetizationEvent.REWARD_START)
            ads.rewardEnergy(user,nonce.getOrThrow(),{request==generation}) {outcome ->
                if(request==generation) viewModelScope.launch {
                    if(outcome==EnergyAdOutcome.NoReward) {
                        serial.withLock {withContext(Dispatchers.IO) {runCatching {repository.cancelReward(user,nonce.getOrThrow())}}}
                        if(request==generation) {mutable.value=mutable.value.copy(busy=false,error=true);refresh()}
                    } else {
                        mutable.value=mutable.value.copy(busy=false,adPending=true)
                        if(outcome==EnergyAdOutcome.Completed) signal(MonetizationEvent.REWARD_COMPLETE)
                        pollReward(request,user,old)
                    }
                }
            }
        }
    }
    private fun pollReward(request: Long,user: String,old: Set<String>) {
        val before=mutable.value.energy
        viewModelScope.launch {
            for(wait in listOf(1500L,2000L,3000L,5000L,8000L,13000L,21000L,30000L,30000L)) {
                delay(wait)
                if(request!=generation) return@launch
                val result = serial.withLock {
                    val refreshed = withContext(Dispatchers.IO) { runCatching { repository.refresh(user, old) } }
                    if (request == generation) refreshed.onSuccess { accept(it) }
                    refreshed
                }
                if(request!=generation) return@launch
                val value=result.getOrNull() ?: continue
                if(value.hasNewAdCreditSince(before)) {
                    signal(MonetizationEvent.REWARD_VERIFY);return@launch
                }
                if(value.pendingAdRewards==0) return@launch
            }
        }
    }
}

internal data class Checkout(val source: PaywallSource?, val plan: Plan?, val story: String?)

internal sealed interface Receipt {
    data class Purchased(val story: String?) : Receipt
    data object Restored : Receipt
    data object NoneFound : Receipt
}

internal data class MonetizationUi(
    val policyEnabled: Boolean = BuildConfig.DEBUG, val energy: EnergyState? = null,
    val busy: Boolean = false, val error: Boolean = false, val adPending: Boolean = false,
    val purchasePending: Boolean = false, val offersLoaded: Boolean = false,
    val offers: List<PremiumOffer> = emptyList(), val loading: Boolean = false,
    val ready: Boolean = energy != null, val receipt: Receipt? = null, val status: BillingStatus = BillingStatus()
) {
    val premium get() = energy?.premium(System.currentTimeMillis()) == true
    val canOffer get() = ready && policyEnabled && !premium && !purchasePending && !status.issue
    val priced get() = canOffer && offers.isNotEmpty()
}
