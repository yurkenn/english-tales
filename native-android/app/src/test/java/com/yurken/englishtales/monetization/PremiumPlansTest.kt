package com.yurken.englishtales.monetization

import com.yurken.englishtales.analytics.*
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.Period
import java.util.Locale

class PremiumPlansTest {
    private val start = Instant.parse("2028-02-27T21:30:00Z").toEpochMilli()
    private fun price(amount: Long, currency: String = "USD") = StorePrice(amount, currency, "store")
    private val paid = Phase(price(39_990_000), "P1Y", true, 0)
    private val free = Phase(price(0), "P1W", false, 1)

    @Test fun comparisonRoundsCostUpAndSavingDown() {
        val result = comparePlans(price(5_000_000), paid.price, Locale.US)!!
        assertEquals("$3.34", result.equivalent)
        assertEquals(33, result.saving)
        assertEquals("¥84", comparePlans(price(100_000_000, "JPY"), price(1000_000_000, "JPY"), Locale.US)!!.equivalent)
        assertEquals(0, comparePlans(price(1_000_000), paid.price, Locale.US)!!.saving)
        assertEquals(91, comparePlans(price(Long.MAX_VALUE), price(Long.MAX_VALUE), Locale.US)!!.saving)
    }

    @Test fun incompleteOrIncomparablePricesGiveNoClaim() {
        assertNull(comparePlans(null, paid.price, Locale.US))
        assertNull(comparePlans(price(10), null, Locale.US))
        assertNull(comparePlans(price(10, "GBP"), paid.price, Locale.US))
        assertNull(comparePlans(price(0), paid.price, Locale.US))
        assertNull(comparePlans(price(10, "bad"), price(10, "bad"), Locale.US))
    }

    @Test fun eligibleOptionRetainsItsOwnTokenAndPrice() {
        fun offer(vararg phases: Phase) = quote(Plan.YEARLY, "yearly-base", phases.size == 1, phases.toList())
        val standard = offer(paid)!! to "base"
        val short = offer(free.copy(period = "P3D"), paid)!! to "short"
        val eligible = offer(free, paid.copy(price = price(38_000_000)))!! to "exact"
        assertEquals(eligible, chooseOffer(listOf(short, eligible, standard), start))
        assertNull(chooseOffer(listOf(standard), start)!!.first.free)
        assertNull(offer(free, free.copy(price=price(1)), paid))
        assertNull(offer(free.copy(price=price(1)), paid))
        assertNull(offer(free.copy(period="P0D"), paid))
        assertNull(offer(paid.copy(recurring=false)))
        assertNull(offer(paid.copy(period="P1M")))
        assertNull(quote(Plan.YEARLY, "wrong", true, listOf(paid)))
        assertNotNull(quote(Plan.MONTHLY, "monthly-base", false, listOf(free, paid.copy(period="P1M"))))
    }

    @Test fun calendarBoundariesAndReminder() {
        val week = timeline(start, Period.ofWeeks(1))
        assertEquals(7L, week.days)
        assertEquals(Instant.parse("2028-03-05T21:30:00Z").toEpochMilli(), week.charge)
        assertEquals(Instant.parse("2028-03-03T21:30:00Z").toEpochMilli(), week.reminder)
        assertNull(timeline(start, Period.ofDays(2)).reminder)
        assertEquals(29L, timeline(Instant.parse("2028-01-31T12:00:00Z").toEpochMilli(), Period.ofMonths(1)).days)
        val ui = MonetizationUi(true, EnergyState(0,0,0,week.charge), status=BillingStatus(false, week.charge))
        assertEquals(week.charge, ui.reminderEnd(start, true))
        assertNull(ui.reminderEnd(start, false))
        assertNull(ui.reminderEnd(week.reminder!!, true))
        assertNull(ui.copy(status=BillingStatus()).reminderEnd(start, true))
        assertNull(ui.copy(status=BillingStatus(true,week.charge)).reminderEnd(start, true))
        assertNull(ui.copy(purchasePending=true).reminderEnd(start, true))
        assertNull(ui.copy(energy=null).reminderEnd(start, true))
    }

    @Test fun invitationIsOnlyForCommittedFirstSessionAndStaysDismissed() {
        val state = MonetizationUi(true, EnergyState(2,0,0))
        assertTrue(showInvitation("a","a",false,state,start))
        assertFalse(showInvitation("b","a",false,state,start))
        assertFalse(showInvitation("a",null,false,state,start))
        assertFalse(showInvitation("a","a",true,state,start))
        assertFalse(showInvitation("a","a",false,state.copy(purchasePending=true),start))
        assertFalse(showInvitation("a","a",false,state.copy(energy=EnergyState(2,0,0,start+1)),start))
        assertFalse(showInvitation("a","a",false,state.copy(energy=null),start))
    }

    @Test fun onlyPricedSourcesAreReportedUnderConsent() {
        val sent = mutableListOf<Triple<ProductEvent, PaywallSource?, Plan?>>()
        val metrics = ProductMetrics(object : MetricsStorage {
            override fun read() = MetricsState()
            override fun write(state: MetricsState) = true
        }, object : MetricsTransport {
            override fun setEnabled(enabled: Boolean) = Unit
            override fun reset() = Unit
            override fun log(event: ProductEvent, mode: PracticeMode?, source: PaywallSource?, plan: Plan?) {
                sent += Triple(event, source, plan)
            }
        })
        metrics.monetization(MonetizationEvent.PAYWALL, PaywallSource.BAR)
        assertTrue(sent.isEmpty())
        metrics.setConsent(true)
        sent.clear()
        metrics.monetization(MonetizationEvent.PAYWALL)
        assertTrue(sent.isEmpty())
        PaywallSource.entries.forEach { metrics.monetization(MonetizationEvent.PAYWALL, it) }
        assertEquals(listOf("first_story","limit","account","bar","word_trail","memory_check"), sent.map { it.second!!.wireName })
        sent.clear()
        listOf(MonetizationEvent.SELECT, MonetizationEvent.START, MonetizationEvent.CANCEL,
            MonetizationEvent.FAIL, MonetizationEvent.PENDING, MonetizationEvent.PURCHASE).forEach {
            metrics.monetization(it, PaywallSource.LIMIT, Plan.YEARLY)
        }
        assertEquals(6, sent.map { it.first }.distinct().size)
        assertTrue(sent.all { it.second == PaywallSource.LIMIT && it.third == Plan.YEARLY })
        metrics.setConsent(false)
        metrics.monetization(MonetizationEvent.START, PaywallSource.ACCOUNT, Plan.MONTHLY)
        assertEquals(6, sent.size)
    }
}
