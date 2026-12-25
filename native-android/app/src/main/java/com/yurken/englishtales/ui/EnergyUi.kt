package com.yurken.englishtales.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.*
import com.yurken.englishtales.AppLanguage
import com.yurken.englishtales.analytics.PaywallSource
import com.yurken.englishtales.data.LearningContent
import com.yurken.englishtales.BuildConfig
import com.yurken.englishtales.R
import com.yurken.englishtales.ads.LocalCompletionAds
import com.yurken.englishtales.monetization.*
import java.text.DateFormat
import java.util.Date

internal fun Context.activity(): Activity? = when(this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

private enum class ReaderAccess { Checking, Denied, Error }

/** Whether a story already on the device opens without a connection. Everything does while passes are off. */
internal val LocalOpensOffline=compositionLocalOf<(String)->Boolean> {{true}}

internal fun MonetizationUi.opensOffline(story: String,guest: Boolean,now: Long=System.currentTimeMillis()) =
    !BuildConfig.MONETIZATION_ENABLED || !policyEnabled || energy?.opensOffline(story,guest,now)==true

/** Wraps a story that is ready to read: a pass is spent only here, never before a download that can still fail. */
@Composable
internal fun ReaderEnergyAccess(model: MonetizationViewModel, storyId: String, guest: Boolean,
    onAccount: ()->Unit, onBack: ()->Unit, onPlans: ()->Unit = {}, onOpened: (String)->Unit = {},
    content: @Composable ()->Unit) {
    if (!BuildConfig.MONETIZATION_ENABLED) { content(); return }
    var access by rememberSaveable(storyId) { mutableStateOf(ReaderAccess.Checking) }
    // Allowed is deliberately rechecked when a reader is recreated (expiry or account change).
    var allowed by remember(model, storyId) { mutableStateOf(false) }
    fun check() {
        access = ReaderAccess.Checking
        model.authorize(storyId, { access = if (it) ReaderAccess.Denied else ReaderAccess.Error }) {
            allowed = true
        }
    }
    LaunchedEffect(model, storyId) { if (access == ReaderAccess.Checking) check() }
    if (allowed) { content(); return }
    val ui by model.state.collectAsState()
    val ads = LocalCompletionAds.current
    val actions = EnergyScreenActions(onBack = onBack, onRead = ::check, onAccount = onAccount,
        onPlans = onPlans, onOpened = onOpened, onReward = { model.reward(ads) },
        onRefresh = { if (ui.purchasePending) model.verifyPremium() else model.refresh() })
    AccessContent(access == ReaderAccess.Denied, access == ReaderAccess.Checking, ui, guest,
        ads.canRewardEnergy(), PremiumBilling.configured, actions)
}

@Composable
internal fun AccessContent(confirmed: Boolean, checking: Boolean, ui: MonetizationUi, guest: Boolean,
    adAvailable: Boolean, store: Boolean, actions: EnergyScreenActions) {
    var opened by rememberSaveable { mutableStateOf(false) }
    val energy = ui.energy
    val stories = LearningContent.stories.filter { it.id in energy?.unlocked.orEmpty() }
    androidx.activity.compose.BackHandler(opened) { opened = false }
    EnergyPage(if (opened) ({ opened = false }) else actions.onBack) {
        when {
            checking -> {
                TaleLoading(Modifier.fillMaxWidth().padding(top=72.dp).testTag("reader_access_checking"), 96)
                Centered(stringResource(R.string.energy_checking))
            }
            !confirmed || energy == null -> {
                Friend(MascotMood.Support)
                Centered(stringResource(R.string.energy_unavailable))
                EnergyButton(R.string.energy_retry_read, "retry", actions.onRead)
            }
            opened -> {
                Heading(R.string.p_opened)
                stories.forEach { story ->
                    ChunkyButton(story.title, { actions.onOpened(story.id) }, Modifier.fillMaxWidth(), TaleSurface, TaleInk, border=TaleLine)
                }
            }
            ui.premium || energy.balance > 0 || !ui.policyEnabled -> {
                Text(if (ui.premium) stringResource(R.string.p_name) else stringResource(R.string.energy_balance, energy.balance))
                EnergyButton(R.string.hikayeyi_oku, "resume", actions.onRead)
            }
            else -> {
                Friend(MascotMood.Sleepy)
                Heading(R.string.energy_empty)
                Centered(stringResource(R.string.energy_reset, localDate(energy.resetsAt)))
                if (stories.isNotEmpty()) EnergyButton(R.string.p_opened, "opened", { opened = true })
                RewardButton(ui, guest, adAvailable, actions)
                if (store && !ui.purchasePending && !ui.status.issue) EnergyButton(R.string.p_plans, "plans", actions.onPlans)
                if (ui.status.issue || ui.purchasePending) ManageLink(ui.status.issue)
                if (ui.adPending || ui.purchasePending) Text(stringResource(if (ui.purchasePending) R.string.p_pending else R.string.energy_pending))
                if (ui.error) Text(stringResource(R.string.energy_unavailable))
                TextButton(if (ui.purchasePending || ui.adPending) actions.onRefresh else actions.onRead,
                    Modifier.fillMaxWidth().heightIn(min=48.dp), enabled = !ui.busy) { Text(stringResource(R.string.energy_refresh)) }
            }
        }
    }
}

@Composable
private fun RewardButton(ui: MonetizationUi, guest: Boolean, available: Boolean, actions: EnergyScreenActions) {
    val state = ui.energy ?: return
    if (available && !ui.busy && !ui.adPending && !ui.premium && ui.policyEnabled &&
        state.adCredits + state.pendingAdRewards < 3) {
        if (guest) EnergyButton(R.string.p_ad_login, "reward_login", actions.onAccount)
        else EnergyButton(R.string.energy_watch, "reward", actions.onReward)
    }
}

@Composable
internal fun EnergyStatusButton(model: MonetizationViewModel, onOpen: ()->Unit) {
    val ui by model.state.collectAsState()
    EnergyStatusContent(ui,onOpen)
}

@Composable
internal fun EnergyStatusContent(ui: MonetizationUi,onOpen: ()->Unit) {
    if(!ui.policyEnabled && ui.energy?.premium(System.currentTimeMillis())!=true) return
    ChunkyBox(TaleSurface,Modifier.padding(horizontal=16.dp,vertical=6.dp).fillMaxWidth().testTag("energy_status"),
        RoundedCornerShape(16.dp),depth=3.dp,border=TaleLine,onClick=onOpen) {
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp).padding(horizontal=14.dp,vertical=8.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            ReferenceIcon(if (ui.premium) "star" else "bolt",TalePurple,Modifier.size(22.dp))
            Text(if(ui.energy?.premium(System.currentTimeMillis())==true) stringResource(R.string.p_name)
                else ui.energy?.let {stringResource(R.string.energy_balance,it.balance)} ?: stringResource(R.string.energy_title),
                Modifier.weight(1f),fontWeight=FontWeight.ExtraBold,color=TaleInk)
            ReferenceIcon("next",TaleBlue,Modifier.size(20.dp))
        }
    }
}

internal data class EnergyScreenActions(
    val onBack: ()->Unit = {}, val onAccount: ()->Unit = {}, val onReward: ()->Unit = {},
    val onBuy: (PremiumOffer)->Unit = {}, val onRestore: ()->Unit = {},
    val onRefresh: ()->Unit = {}, val onRead: ()->Unit = {}, val onPlans: ()->Unit = {},
    val onOpened: (String)->Unit = {}, val onPriced: ()->Unit = {}
)

@Composable
internal fun EnergyScreen(model: MonetizationViewModel, guest: Boolean, source: PaywallSource,
    preferred: Plan?, story: String?, onAccount: (Plan?)->Unit, onBack: ()->Unit, onRead: (String)->Unit) {
    val ui by model.state.collectAsState()
    val ads = LocalCompletionAds.current
    val context = LocalContext.current
    fun close() { model.dismissReceipt(); onBack() }
    androidx.activity.compose.BackHandler { close() }
    LaunchedEffect(ui.canOffer, ui.busy) { if (ui.canOffer) model.offers() }
    EnergyScreenContent(ui, guest, PremiumBilling.configured, EnergyScreenActions(
        onBack = ::close, onAccount = { onAccount(null) },
        onPriced = { model.paywallViewed(source) },
        onReward = { model.reward(ads) },
        onBuy = { offer ->
            model.select(source, offer.plan)
            if (guest) onAccount(offer.plan)
            else context.activity()?.let { model.buy(it, offer, source, story) }
        },
        onRestore = { if (guest) onAccount(null) else context.activity()?.let { model.restore(it) } },
        onRefresh = {
            when {
                ui.purchasePending || ui.status.issue || ui.premium -> model.verifyPremium()
                ui.adPending -> model.refresh()
                else -> { model.refresh(); model.offers(force = true) }
            }
        },
        onRead = {
            val wanted = (ui.receipt as? Receipt.Purchased)?.story ?: story
            model.dismissReceipt()
            if (wanted != null) onRead(wanted) else onBack()
        }
    ), preferred, story != null, ads.canRewardEnergy())
}

@Composable
internal fun EnergyPage(onBack: ()->Unit, body: @Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxSize().background(TaleBackground).safeDrawingPadding()) {
        Box(Modifier.fillMaxWidth().padding(horizontal=8.dp), contentAlignment=Alignment.CenterEnd) {
            ReferenceIconButton("close", stringResource(R.string.energy_close), onBack)
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal=20.dp, vertical=12.dp), verticalArrangement=Arrangement.spacedBy(14.dp)) {
            CompositionLocalProvider(LocalContentColor provides TaleInk) { body() }
        }
    }
}

@Composable
private fun Heading(id: Int) {
    Text(stringResource(id), Modifier.fillMaxWidth().semantics { heading() }, style=MaterialTheme.typography.headlineSmall,
        fontFamily=TaleDisplay, fontWeight=FontWeight.ExtraBold, color=TaleInk, textAlign=TextAlign.Center)
}

@Composable
private fun Centered(text: String) {
    Text(text, Modifier.fillMaxWidth(), color=TaleMuted, fontWeight=FontWeight.Bold, textAlign=TextAlign.Center)
}

@Composable
private fun ColumnScope.Friend(mood: MascotMood) {
    TalesMascot(mood, Modifier.size(150.dp).align(Alignment.CenterHorizontally), animate = true)
}

@Composable
internal fun EnergyButton(id: Int, tag: String, action: ()->Unit, enabled: Boolean = true) {
    ChunkyButton(stringResource(id), action, Modifier.fillMaxWidth().testTag(tag), TaleSurface,
        if (enabled) TaleInk else TaleMuted, enabled, TaleLine)
}

@Composable
internal fun localDate(time: Long): String = DateFormat.getDateTimeInstance(
    DateFormat.MEDIUM, DateFormat.SHORT, AppLanguage.locale(LocalContext.current)).format(Date(time))

@Composable
private fun Link(id: Int, url: String, modifier: Modifier = Modifier) {
    val links = LocalUriHandler.current
    var failed by remember { mutableStateOf(false) }
    Column(modifier, horizontalAlignment=Alignment.CenterHorizontally) {
        FooterLink(id) { failed = runCatching { links.openUri(url) }.isFailure }
        if (failed) Text(stringResource(R.string.energy_unavailable))
    }
}

@Composable
private fun FooterLink(id: Int, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: ()->Unit) {
    TextButton(onClick, modifier.heightIn(min=48.dp), enabled=enabled) {
        // Start-aligned: a centered wrap-content label can draw a pixel past its box at large text.
        Text(stringResource(id), style=MaterialTheme.typography.labelLarge)
    }
}

internal const val MANAGE_SUBSCRIPTION = "https://play.google.com/store/account/subscriptions?package=com.yurken.englishtales"

@Composable
internal fun ManageLink(issue: Boolean) {
    if (issue) Text(stringResource(R.string.p_issue), Modifier.testTag("payment_issue"))
    Link(R.string.energy_manage, MANAGE_SUBSCRIPTION, Modifier.fillMaxWidth())
}

@Composable
internal fun PremiumDetails(ui: MonetizationUi) {
    if (ui.premium) {
        Text(stringResource(R.string.energy_premium_end, localDate(checkNotNull(ui.energy).premiumUntil)),
            Modifier.testTag("access_end"), fontWeight=FontWeight.Bold)
        TrialReminderControl(ui)
    }
    if (ui.purchasePending) Text(stringResource(R.string.p_pending), Modifier.testTag("payment_pending"))
    ManageLink(ui.status.issue)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EnergyScreenContent(ui: MonetizationUi, guest: Boolean, restoreAvailable: Boolean,
    actions: EnergyScreenActions, preferred: Plan? = null, hasStory: Boolean = false, adAvailable: Boolean = false) {
    var counted by rememberSaveable { mutableStateOf(false) }
    val purchased = ui.receipt as? Receipt.Purchased
    val celebrate = purchased != null && ui.premium && !ui.purchasePending
    Box {
    key(ui.receipt, ui.purchasePending) {
        EnergyPage(actions.onBack) {
            when {
                ui.purchasePending -> {
                    Friend(MascotMood.Thinking)
                    Heading(R.string.p_name)
                }
                ui.premium -> {
                    if (celebrate) PremiumFriends(200.dp)
                    Heading(if (celebrate) R.string.p_ready else R.string.p_name)
                    if (ui.receipt == Receipt.Restored) Text(stringResource(R.string.p_restored), Modifier.testTag("restored"))
                    PremiumBenefits(ui)
                }
                ui.status.issue -> {
                    Friend(MascotMood.Support)
                    Heading(R.string.p_name)
                }
                else -> {
                    PremiumFriends()
                    Heading(R.string.energy_premium)
                    PremiumBenefits(ui)
                    if (ui.adPending) Text(stringResource(R.string.energy_pending))
                    if (ui.receipt == Receipt.NoneFound) Text(stringResource(R.string.p_missing))
                    if (ui.priced) {
                        LaunchedEffect(Unit) { if (!counted) { counted = true; actions.onPriced() } }
                        PlanCards(ui.offers, preferred, guest, !ui.busy, actions.onBuy)
                    } else if (ui.offersLoaded || !restoreAvailable || !ui.policyEnabled)
                        Text(stringResource(R.string.energy_offer_unavailable))
                    FreeVersion(ui)
                    RewardButton(ui, guest, adAvailable, actions)
                }
            }
            if (ui.busy || ui.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (ui.error) Text(stringResource(R.string.energy_unavailable), color=MaterialTheme.colorScheme.error)
            if (ui.premium && !ui.purchasePending && (hasStory || celebrate))
                ChunkyButton(stringResource(if (hasStory || purchased?.story != null) R.string.hikayeyi_oku else R.string.okumaya_devam_et),
                    actions.onRead, Modifier.fillMaxWidth().testTag("continue_story"), TaleBlue, TaleOnBlue)
            PremiumDetails(ui)
            val restore = restoreAvailable && ui.ready && !ui.purchasePending
            if (restore && guest) Text(stringResource(R.string.p_login_restore), Modifier.fillMaxWidth(), color=TaleMuted,
                style=MaterialTheme.typography.bodySmall, textAlign=TextAlign.Center)
            // Small footer links, as store paywalls do; each stays a 48 dp touch target.
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.Center) {
                if (restore) FooterLink(R.string.energy_restore, Modifier.testTag("restore"), !ui.busy, actions.onRestore)
                FooterLink(R.string.energy_refresh, enabled=!ui.busy && !ui.loading, onClick=actions.onRefresh)
                Link(R.string.energy_terms, "https://englishtales-app.web.app/subscription-terms.html")
                Link(R.string.energy_privacy, "https://englishtales-app.web.app/privacy")
            }
        }
    }
    if (celebrate) ConfettiBurst(Modifier.matchParentSize(), purchased, 110)
    }
}
