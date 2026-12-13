package com.yurken.englishtales.analytics

import com.yurken.englishtales.monetization.Plan

/** Only fixed event names, sources and modes can reach the analytics adapter. */
internal enum class ProductEvent(val wireName: String) {
    VISIT("learning_visit"), NEXT_DAY_RETURN("next_day_return"), SEVENTH_DAY_RETURN("seventh_day_return"),
    ONBOARDING_COMPLETED("learning_onboarding_completed"), STORY_STARTED("story_started"),
    STORY_COMPLETED("story_completed"), FIRST_STORY_COMPLETED("first_story_completed"),
    PRACTICE_COMPLETED("practice_completed"), WORD_SAVED("word_saved"),
    TRAIL_STORY_COMPLETED("word_trail_story_completed"), MEMORY_COMPLETED("memory_check_completed"),
    ENERGY_LIMIT("energy_limit"), PAYWALL_VIEW("premium_view"),
    REWARD_STARTED("energy_ad_started"), REWARD_COMPLETED("energy_ad_completed"), REWARD_VERIFIED("energy_ad_verified"),
    PLAN_SELECTED("premium_plan_selected"), CHECKOUT_STARTED("premium_checkout_started"),
    CHECKOUT_CANCELLED("premium_checkout_cancelled"), CHECKOUT_FAILED("premium_checkout_failed"),
    CHECKOUT_PENDING("premium_checkout_pending"),
    PURCHASE_VERIFIED("premium_verified"), RESTORE_VERIFIED("premium_restored")
}

internal enum class PaywallSource(val wireName: String) {
    FIRST_STORY("first_story"), LIMIT("limit"), ACCOUNT("account"), BAR("bar"), TRAIL("word_trail"), MEMORY("memory_check")
}

internal enum class MonetizationEvent(val event: ProductEvent) {
    LIMIT(ProductEvent.ENERGY_LIMIT), PAYWALL(ProductEvent.PAYWALL_VIEW),
    REWARD_START(ProductEvent.REWARD_STARTED), REWARD_COMPLETE(ProductEvent.REWARD_COMPLETED), REWARD_VERIFY(ProductEvent.REWARD_VERIFIED),
    SELECT(ProductEvent.PLAN_SELECTED), START(ProductEvent.CHECKOUT_STARTED),
    CANCEL(ProductEvent.CHECKOUT_CANCELLED), FAIL(ProductEvent.CHECKOUT_FAILED), PENDING(ProductEvent.CHECKOUT_PENDING),
    PURCHASE(ProductEvent.PURCHASE_VERIFIED), RESTORE(ProductEvent.RESTORE_VERIFIED)
}

internal enum class PracticeMode(val wireName: String) {
    CHOICE("choice"), CARD("card"), MATCH("match"), SPELL("spell");
    companion object { fun fromStorage(value: String) = entries.first { it.wireName == value } }
}

internal sealed interface LearningSignal {
    data object OnboardingCompleted : LearningSignal
    data object StoryStarted : LearningSignal
    data object TrailStoryCompleted : LearningSignal
    data object MemoryCompleted : LearningSignal
    data object WordSaved : LearningSignal
    data class StoryCompleted(val firstForLearner: Boolean) : LearningSignal
    data class PracticeCompleted(val mode: PracticeMode) : LearningSignal
}

internal data class MetricsState(
    val enabled: Boolean = false,
    val firstDay: Long? = null,
    val lastVisitDay: Long? = null,
    val nextDayReported: Boolean = false,
    val firstStoryReported: Boolean = false,
    val seventhDayReported: Boolean = false
)

internal interface MetricsStorage {
    fun read(): MetricsState
    fun write(state: MetricsState): Boolean
}

internal interface MetricsTransport {
    fun setEnabled(enabled: Boolean)
    fun reset()
    fun log(event: ProductEvent, mode: PracticeMode? = null, source: PaywallSource? = null, plan: Plan? = null)
}

/** Device cohort starts at opt-in, not at installation. Days use UTC to avoid timezone shifts. */
internal class ProductMetrics(
    private val storage: MetricsStorage,
    private val transport: MetricsTransport,
    private val now: () -> Long = System::currentTimeMillis
) {
    private var state = runCatching { storage.read() }.getOrDefault(MetricsState())
    val enabled: Boolean @Synchronized get() = state.enabled

    init { runCatching { transport.setEnabled(state.enabled) } }

    @Synchronized fun setConsent(enabled: Boolean): Boolean {
        if (state.enabled && enabled) return true
        if (!enabled) {
            // Stop collection before clearing local cohort markers. Never replay them on re-enabling.
            runCatching { transport.setEnabled(false) }
            runCatching { transport.reset() }
            state = MetricsState()
            return runCatching { storage.write(state) }.getOrDefault(false)
        }
        val next = MetricsState(enabled = true)
        if (!save(next)) return false
        runCatching { transport.setEnabled(true) }
        onForeground()
        return true
    }

    @Synchronized fun onForeground() {
        if (!state.enabled) return
        val day = Math.floorDiv(now(), DAY_MS)
        if (state.lastVisitDay != null && day <= state.lastVisitDay!!) return
        val first = state.firstDay ?: day
        val nextDay = day == first + 1 && !state.nextDayReported
        val seventhDay = day == first + 7 && !state.seventhDayReported
        if (!save(state.copy(firstDay = first, lastVisitDay = day,
                nextDayReported = state.nextDayReported || nextDay,
                seventhDayReported = state.seventhDayReported || seventhDay))) return
        emit(ProductEvent.VISIT)
        if (nextDay) emit(ProductEvent.NEXT_DAY_RETURN)
        if (seventhDay) emit(ProductEvent.SEVENTH_DAY_RETURN)
    }

    @Synchronized fun record(signal: LearningSignal) {
        if (!state.enabled) return
        when (signal) {
            LearningSignal.OnboardingCompleted -> emit(ProductEvent.ONBOARDING_COMPLETED)
            LearningSignal.StoryStarted -> emit(ProductEvent.STORY_STARTED)
            LearningSignal.TrailStoryCompleted -> emit(ProductEvent.TRAIL_STORY_COMPLETED)
            LearningSignal.MemoryCompleted -> emit(ProductEvent.MEMORY_COMPLETED)
            LearningSignal.WordSaved -> emit(ProductEvent.WORD_SAVED)
            is LearningSignal.PracticeCompleted -> emit(ProductEvent.PRACTICE_COMPLETED, signal.mode)
            is LearningSignal.StoryCompleted -> {
                emit(ProductEvent.STORY_COMPLETED)
                if (signal.firstForLearner && !state.firstStoryReported && save(state.copy(firstStoryReported = true)))
                    emit(ProductEvent.FIRST_STORY_COMPLETED)
            }
        }
    }

    @Synchronized fun monetization(event: MonetizationEvent, source: PaywallSource? = null, plan: Plan? = null) {
        if (event == MonetizationEvent.PAYWALL && source == null) return
        if (state.enabled) emit(event.event, source = source, plan = plan)
    }

    private fun save(next: MetricsState): Boolean {
        if (!runCatching { storage.write(next) }.getOrDefault(false)) return false
        state = next
        return true
    }
    private fun emit(event: ProductEvent, mode: PracticeMode? = null, source: PaywallSource? = null, plan: Plan? = null) {
        runCatching { transport.log(event, mode, source, plan) } // Measurement never makes a committed learning write fail.
    }
    companion object { const val DAY_MS = 86_400_000L }
}
