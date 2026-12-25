package com.yurken.englishtales.monetization

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.yurken.englishtales.R
import com.yurken.englishtales.data.*
import com.yurken.englishtales.ui.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Period

class PremiumExperienceTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val month = PremiumOffer(Plan.MONTHLY, StorePrice(5_000_000,"USD","USD 5.00"))
    private val year = PremiumOffer(Plan.YEARLY, StorePrice(40_000_000,"USD","USD 40.00"))
    private val now = System.currentTimeMillis()
    private val state = MonetizationUi(true, EnergyState(0,0,now+60_000), offersLoaded=true, offers=listOf(month,year))
    private val active = state.copy(energy=EnergyState(0,0,now+60_000,now+86_400_000L))
    private fun tag(name: String) = compose.onNodeWithTag(name)
    private fun text(id: Int) = compose.onNodeWithText(context.getString(id))
    @Before fun setup() { LearningContent.initialize(context) }

    @Test fun memoryBenefitsFollowBuildAndPolicyOnPlansAndCelebration() {
        var ui by mutableStateOf(state)
        compose.setContent { EnglishTalesTheme { EnergyScreenContent(ui,false,true,EnergyScreenActions()) } }
        fun benefits(enabled: Boolean) {
            listOf(R.string.memory_trail_benefit,R.string.memory_check_benefit).forEach {
                if (enabled && com.yurken.englishtales.BuildConfig.MONETIZATION_ENABLED) text(it).assertExists()
                else text(it).assertDoesNotExist()
            }
        }
        benefits(true)
        compose.runOnIdle { ui = active.copy(receipt=Receipt.Purchased(null)) }
        benefits(true)
        compose.runOnIdle { ui = ui.copy(policyEnabled=false) }
        benefits(false)
        compose.runOnIdle { ui = state.copy(energy=state.energy!!.copy(enabled=false)) }
        benefits(false)
    }

    @Test fun checkingAndConnectionFailureNeverPitchEvenWithCachedZero() {
        var checking by mutableStateOf(true)
        var retry = false
        compose.setContent { EnglishTalesTheme {
            AccessContent(false, checking, state, false, true, true, EnergyScreenActions(onRead={retry=true}))
        } }
        tag("reader_access_checking").assertExists()
        tag("plans").assertDoesNotExist()
        compose.runOnIdle { checking=false }
        text(R.string.energy_empty).assertDoesNotExist()
        tag("plans").assertDoesNotExist()
        tag("reward").assertDoesNotExist()
        tag("retry").performScrollTo().performClick()
        compose.runOnIdle { assertTrue(retry) }
    }

    @Test fun confirmedGuestAndAccountRefusalsOfferOnlyAvailableActions() {
        val story = LearningContent.stories.first()
        var ui by mutableStateOf(state.copy(energy=EnergyState(0,0,now+60_000,unlocked=setOf(story.id))))
        var guest by mutableStateOf(true)
        var opened = ""
        compose.setContent { EnglishTalesTheme {
            AccessContent(true,false,ui,guest,true,true,EnergyScreenActions(onOpened={opened=it}))
        } }
        text(R.string.energy_empty).assertExists()
        tag("plans").assertHasClickAction()
        tag("reward_login").assertHasClickAction()
        tag("reward").assertDoesNotExist()
        compose.runOnIdle { guest=false }
        tag("reward").assertHasClickAction()
        compose.runOnIdle { ui=ui.copy(energy=ui.energy!!.copy(adCredits=3)) }
        tag("reward").assertDoesNotExist()
        tag("opened").performScrollTo().performClick()
        compose.onNodeWithText(story.title).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(story.id,opened) }
    }

    @Test fun loadingUnavailableAndPendingHaveNoViewOrPurchase() {
        var ui by mutableStateOf(state.copy(offers=emptyList(),offersLoaded=false,loading=true))
        var views = 0
        compose.setContent { EnglishTalesTheme {
            EnergyScreenContent(ui,false,true,EnergyScreenActions(onPriced={views++}))
        } }
        tag("choose_MONTHLY").assertDoesNotExist()
        compose.runOnIdle { ui=ui.copy(loading=false,offersLoaded=true,error=true) }
        text(R.string.energy_offer_unavailable).assertExists()
        compose.runOnIdle { ui=state.copy(purchasePending=true) }
        tag("payment_pending").assertExists()
        tag("choose_YEARLY").assertDoesNotExist()
        tag("restore").assertDoesNotExist()
        text(R.string.p_ready).assertDoesNotExist()
        compose.runOnIdle { assertEquals(0,views) }
    }

    @Test fun guestReturnsToSamePlanWithFreshTermsAndMustTapAgain() {
        var guest by mutableStateOf(true)
        var preferred by mutableStateOf<Plan?>(null)
        val eligible = year.copy(free=Period.ofDays(7))
        var purchase: PremiumOffer? = null
        var views = 0
        compose.setContent { EnglishTalesTheme {
            key(guest) {
                EnergyScreenContent(if (guest) state else state.copy(offers=listOf(month, eligible)),guest,true,
                    EnergyScreenActions(onPriced={views++}, onBuy={
                        if (guest) { preferred=it.plan; guest=false } else purchase=it
                    }), preferred)
            }
        } }
        tag("free_YEARLY").assertDoesNotExist()
        tag("choose_YEARLY").performScrollTo().performClick()
        tag("selected_plan").assertExists()
        tag("free_YEARLY").assertExists()
        tag("free_MONTHLY").assertDoesNotExist()
        compose.runOnIdle { assertNull(purchase); assertEquals(Plan.YEARLY,preferred); assertEquals(2,views) }
        tag("choose_YEARLY").performScrollTo().performClick()
        compose.runOnIdle { assertSame(eligible,purchase); assertEquals(2,views) }
    }

    @Test fun oneButtonBuysTheSelectedPlanYearlyFirst() {
        var purchase: PremiumOffer? = null
        compose.setContent { EnglishTalesTheme {
            EnergyScreenContent(state,false,true,EnergyScreenActions(onBuy={ purchase=it }))
        } }
        tag("plan_YEARLY").assertIsSelected()
        tag("choose_MONTHLY").assertDoesNotExist()
        tag("plan_MONTHLY").performScrollTo().performClick()
        tag("plan_MONTHLY").assertIsSelected()
        tag("choose_YEARLY").assertDoesNotExist()
        tag("choose_MONTHLY").performScrollTo().performClick()
        compose.runOnIdle { assertSame(month,purchase) }
    }

    @Test fun onlyVerifiedPurchaseCelebratesAndCanResumeStory() {
        var ui by mutableStateOf(active.copy(receipt=Receipt.Purchased("wanted")))
        var resumed = 0
        compose.setContent { EnglishTalesTheme {
            EnergyScreenContent(ui,false,true,EnergyScreenActions(onRead={resumed++; ui=active}))
        } }
        tag("premium_friends").assertExists()
        text(R.string.p_ready).assertExists()
        tag("access_end").assertExists()
        tag("continue_story").performScrollTo().performClick()
        text(R.string.p_ready).assertDoesNotExist()
        compose.runOnIdle { assertEquals(1,resumed); ui=active.copy(receipt=Receipt.Restored) }
        tag("restored").assertExists()
        tag("premium_friends").assertDoesNotExist()
        compose.runOnIdle { ui=state.copy(receipt=Receipt.NoneFound) }
        text(R.string.p_missing).assertExists()
    }

    @Test fun accountShowsDatesAndOnlyKnownBillingProblems() {
        var ui by mutableStateOf(active)
        compose.setContent { EnglishTalesTheme(dark=true) {
            AccountScreen(AccountState(userId="learner"),{},{_,_->},{},premium={ PremiumDetails(ui) })
        } }
        tag("access_end").assertExists()
        tag("payment_issue").assertDoesNotExist()
        compose.runOnIdle { ui=active.copy(status=BillingStatus(issue=true)) }
        tag("payment_issue").performScrollTo().assertIsDisplayed()
        text(R.string.energy_manage).assertHasClickAction()
    }

    @Test fun firstFinishIsDismissibleInline() {
        var dismissed by mutableStateOf(false)
        compose.setContent { EnglishTalesTheme {
            ReadingResultScreen(LearningContent.stories.first(),LearningSnapshot(),{},{},invitation={
                if (!dismissed) FirstStoryCard({}, { dismissed=true })
            })
        } }
        tag("first_story_card").assertExists()
        compose.onNode(hasContentDescription(context.getString(R.string.kapat)) and
            hasAnyAncestor(hasTestTag("first_story_card"))).performScrollTo().performClick()
        tag("first_story_card").assertDoesNotExist()
        text(R.string.gunluk_planima_don).assertExists()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun closeRemainsReachableInLandscapeRtl() {
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(640.dp,320.dp)) then
                DeviceConfigurationOverride.FontScale(2f)) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    EnglishTalesTheme(dark=true) { EnergyScreenContent(state,false,true,EnergyScreenActions()) }
                }
            }
        }
        text(R.string.energy_terms).performScrollTo()
        compose.onNodeWithContentDescription(context.getString(R.string.energy_close))
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).assertIsDisplayed()
    }
}
