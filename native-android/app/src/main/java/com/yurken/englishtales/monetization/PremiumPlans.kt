package com.yurken.englishtales.monetization

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.Instant
import java.time.Period
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.Currency
import java.util.Locale

internal enum class Plan(val product: String, val base: String, val period: String) {
    MONTHLY("monthly", "monthly-base", "P1M"),
    YEARLY("yearly", "yearly-base", "P1Y")
}

internal data class StorePrice(val micros: Long, val currency: String, val formatted: String)
internal data class Phase(val price: StorePrice, val period: String, val recurring: Boolean, val cycles: Int)
internal data class PremiumOffer(val plan: Plan, val price: StorePrice, val free: Period? = null)
internal data class Timeline(val days: Long, val charge: Long, val reminder: Long?)

internal fun timeline(start: Long, free: Period): Timeline {
    val from = Instant.ofEpochMilli(start).atZone(ZoneOffset.UTC)
    val end = from.plus(free)
    val days = ChronoUnit.DAYS.between(from, end)
    require(days > 0)
    return Timeline(days, end.toInstant().toEpochMilli(),
        if (days > 2) end.minusDays(2).toInstant().toEpochMilli() else null)
}

// Only quote a complete payment schedule we can explain. Never silently skip a paid intro phase.
internal fun quote(plan: Plan, base: String, isBase: Boolean, phases: List<Phase>): PremiumOffer? {
    if (base != plan.base || phases.size != (if (isBase) 1 else 2)) return null
    val paid = phases.last()
    if (!paid.recurring || paid.period != plan.period || paid.price.micros <= 0 ||
        paid.price.formatted.isBlank() || paid.price.currency.isBlank()) return null
    if (isBase) return PremiumOffer(plan, paid.price)
    val intro = phases.first()
    if (intro.recurring || intro.price.micros != 0L || intro.cycles <= 0) return null
    val free = runCatching { Period.parse(intro.period).multipliedBy(intro.cycles) }.getOrNull() ?: return null
    if (free.isZero || free.isNegative) return null
    return PremiumOffer(plan, paid.price, free)
}

internal fun <T> chooseOffer(options: List<Pair<PremiumOffer,T>>, now: Long) =
    options.maxByOrNull { (offer, _) -> offer.free?.let { timeline(now, it).days } ?: 0 }

internal data class Comparison(val equivalent: String, val saving: Int)

internal fun comparePlans(month: StorePrice?, year: StorePrice?, locale: Locale): Comparison? {
    if (month == null || year == null || month.currency != year.currency || month.micros <= 0 || year.micros <= 0) return null
    val currency = runCatching { Currency.getInstance(year.currency) }.getOrNull() ?: return null
    val digits = currency.defaultFractionDigits.takeIf { it >= 0 } ?: return null
    val annual = BigDecimal.valueOf(year.micros, 6)
    val twelve = BigDecimal.valueOf(12)
    val baseline = BigDecimal.valueOf(month.micros, 6) * twelve
    val equivalent = annual.divide(twelve, digits, RoundingMode.CEILING)
    val format = NumberFormat.getCurrencyInstance(locale).apply {
        this.currency = currency
        maximumFractionDigits = digits
        minimumFractionDigits = digits
    }
    val saving = (baseline - annual).max(BigDecimal.ZERO).movePointRight(2)
        .divide(baseline, 0, RoundingMode.FLOOR).toInt()
    return Comparison(format.format(equivalent), saving)
}

internal data class BillingStatus(val issue: Boolean = false, val renewingTrialEnd: Long? = null)

internal fun showInvitation(session: String, firstSession: String?, dismissed: Boolean, ui: MonetizationUi, now: Long) =
    session.isNotEmpty() && firstSession == session && !dismissed && ui.policyEnabled &&
        ui.energy?.premium(now) == false && !ui.purchasePending && !ui.status.issue

internal const val TWO_DAYS = 2 * 86_400_000L
internal fun MonetizationUi.reminderEnd(now: Long, allowed: Boolean): Long? =
    status.renewingTrialEnd?.takeIf { end ->
        allowed && !purchasePending && !status.issue && energy?.premium(now) == true &&
            end == energy.premiumUntil && end - TWO_DAYS > now
    }
