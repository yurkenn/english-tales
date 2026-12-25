package com.yurken.englishtales.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.yurken.englishtales.AppLanguage
import com.yurken.englishtales.R
import com.yurken.englishtales.monetization.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.NumberFormat

@Composable
internal fun PremiumFriends(height: Dp = 148.dp) {
    val assets = LocalContext.current.assets
    val friends by produceState(initialValue = emptyList<androidx.compose.ui.graphics.ImageBitmap>(), assets) {
        value = withContext(Dispatchers.IO) {
            listOf("ece_happy", "mimo", "can_happy").map { name ->
                assets.open("scenes/the_magic_box/art/webp/$name.webp").use { BitmapFactory.decodeStream(it).asImageBitmap() }
            }
        }
    }
    ChunkyBox(LocalTaleColors.current.tileYellow, Modifier.fillMaxWidth().height(height).testTag("premium_friends"),
        RoundedCornerShape(28.dp), depth=6.dp, contentAlignment=Alignment.BottomCenter) {
        Row(horizontalArrangement=Arrangement.Center, verticalAlignment=Alignment.Bottom) {
            friends.forEachIndexed { index, image ->
                Image(image, null, Modifier.weight(1f, fill=false).height(height * (if (index == 1) .58f else .88f)))
            }
        }
    }
}

/** Only what Premium gives today. */
@Composable
internal fun PremiumBenefits(ui: MonetizationUi) {
    Column(Modifier.fillMaxWidth(), verticalArrangement=Arrangement.spacedBy(8.dp)) {
        val benefits = buildList {
            add("read" to R.string.p_benefit_stories)
            if (com.yurken.englishtales.BuildConfig.MONETIZATION_ENABLED && ui.ready &&
                ui.policyEnabled && ui.energy?.enabled != false) {
                add("read" to R.string.memory_trail_benefit)
                add("clock" to R.string.memory_check_benefit)
            }
            add("check" to R.string.p_benefit_ads)
            add("bolt" to R.string.p_benefit_offline)
            add("heart" to R.string.snow_premium)
        }
        for ((icon, text) in benefits)
            Row(verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(30.dp).background(TaleGreen, CircleShape), contentAlignment=Alignment.Center) {
                    ReferenceIcon(icon, TaleOnGreen, Modifier.size(18.dp))
                }
                Text(stringResource(text), Modifier.weight(1f), color=TaleInk, fontWeight=FontWeight.ExtraBold)
            }
    }
}

@Composable
internal fun FreeVersion(ui: MonetizationUi) {
    Column(Modifier.fillMaxWidth().background(LocalTaleColors.current.tileGreen, RoundedCornerShape(18.dp)).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.p_free_title), Modifier.semantics { heading() }, color=TaleInk, fontFamily=TaleDisplay,
            fontWeight=FontWeight.ExtraBold, style=MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.energy_description), color=TaleInk)
        ui.energy?.let { Text(stringResource(R.string.energy_reset, localDate(it.resetsAt)), color=TaleMuted) }
    }
}

@Composable
internal fun FirstStoryCard(open: ()->Unit, dismiss: ()->Unit) {
    ChunkyBox(TaleSurface, Modifier.fillMaxWidth().testTag("first_story_card"), border=TaleLine) {
        Column(Modifier.padding(12.dp), verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                TalesMascot(MascotMood.Proud, Modifier.size(64.dp))
                Text(stringResource(R.string.p_first_story), Modifier.weight(1f), color=TaleInk, fontWeight=FontWeight.ExtraBold)
                ReferenceIconButton("close", stringResource(R.string.kapat), dismiss)
            }
            EnergyButton(R.string.p_plans, "first_story_plans", open)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlanCards(offers: List<PremiumOffer>, preferred: Plan?, guest: Boolean,
    enabled: Boolean, onChoose: (PremiumOffer)->Unit) {
    val context = LocalContext.current
    val locale = AppLanguage.locale(context)
    val prices = offers.associate { it.plan to it.price }
    val comparison = comparePlans(prices[Plan.MONTHLY], prices[Plan.YEARLY], locale)
    val start = remember(offers) { System.currentTimeMillis() }
    if (preferred != null && preferred !in prices) Text(stringResource(R.string.energy_offer_unavailable))
    if (offers.isEmpty()) return
    // One choice, one button: the plan picked before sign-in, otherwise the yearly plan.
    var selected by rememberSaveable(preferred) { mutableStateOf(preferred) }
    val chosen = offers.firstOrNull { it.plan == selected } ?: offers.firstOrNull { it.plan == Plan.YEARLY } ?: offers.first()
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement=Arrangement.spacedBy(12.dp)) {
        offers.sortedBy { it.plan != Plan.YEARLY }.forEach { offer ->
            PlanRow(offer, offer == chosen, offer.plan == preferred,
                comparison.takeIf { offer.plan == Plan.YEARLY && offers.size > 1 }, locale) { selected = offer.plan }
        }
    }
    val trial = chosen.free?.let { timeline(start, it) }
    val price = isolate(chosen.price.formatted)
    if (trial != null) Column(Modifier.fillMaxWidth().background(LocalTaleColors.current.tilePurple, RoundedCornerShape(18.dp))
        .padding(14.dp)) {
        // Today, the optional reminder and the first charge, as one honest timeline.
        val steps = buildList {
            add(Triple("lock", R.string.p_tl_today, stringResource(R.string.p_free, trial.days) + " " + stringResource(R.string.p_tl_today_body)))
            if (trial.reminder != null && LearningReminders.allowed(context))
                add(Triple("bell", R.string.p_tl_remind, stringResource(R.string.p_optional, localDate(trial.reminder))))
            add(Triple("star", R.string.p_tl_charge, stringResource(R.string.p_charge, localDate(trial.charge), price)))
        }
        steps.forEachIndexed { index, (icon, title, body) ->
            TimelineStep(icon, stringResource(title), body, last = index == steps.lastIndex,
                modifier = if (index == 0) Modifier.testTag("free_${chosen.plan}") else Modifier)
        }
    } else Text(stringResource(R.string.p_today, price), Modifier.fillMaxWidth(), color=TaleInk,
        fontWeight=FontWeight.Bold, textAlign=TextAlign.Center)
    val label = when {
        guest -> R.string.p_login
        trial != null -> R.string.p_start
        chosen.plan == Plan.MONTHLY -> R.string.p_month
        else -> R.string.p_year
    }
    ChunkyButton(stringResource(label), { onChoose(chosen) }, Modifier.fillMaxWidth().testTag("choose_${chosen.plan}"),
        if (enabled) TaleGreen else TaleLine, if (enabled) TaleOnGreen else TaleMuted, enabled)
    Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment=Alignment.CenterVertically) {
        ReferenceIcon("check", TaleSuccess, Modifier.size(18.dp))
        Text(stringResource(R.string.p_cancel), color=TaleSuccess, fontWeight=FontWeight.ExtraBold)
    }
    val period = stringResource(if (chosen.plan == Plan.MONTHLY) R.string.energy_monthly else R.string.energy_annual, price)
    Text(stringResource(R.string.energy_renewal, isolate(period)), Modifier.fillMaxWidth(), color=TaleMuted,
        style=MaterialTheme.typography.bodySmall, textAlign=TextAlign.Center)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlanRow(offer: PremiumOffer, selected: Boolean, picked: Boolean, comparison: Comparison?,
    locale: java.util.Locale, onSelect: ()->Unit) {
    val month = offer.plan == Plan.MONTHLY
    val saving = comparison?.saving?.takeIf { it > 0 }
    // Outside the card: the card's click merges its children, which would hide this tag.
    Column(Modifier.fillMaxWidth(), verticalArrangement=Arrangement.spacedBy(4.dp)) {
    Box(Modifier.fillMaxWidth().padding(top=if (saving != null) 12.dp else 0.dp)) {
        ChunkyBox(if (selected) LocalTaleColors.current.tilePurple else TaleSurface,
            Modifier.fillMaxWidth().heightIn(min=64.dp).testTag("plan_${offer.plan}")
                .semantics { this.selected = selected; role = Role.RadioButton },
            RoundedCornerShape(20.dp), depth=if (selected) 5.dp else 3.dp, border=if (selected) TalePurple else TaleLine,
            onClick=onSelect) {
            Row(Modifier.fillMaxWidth().padding(horizontal=14.dp, vertical=16.dp),
                horizontalArrangement=Arrangement.spacedBy(12.dp), verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.size(26.dp).background(if (selected) TalePurple else TaleSurface, CircleShape)
                    .border(2.dp, if (selected) TalePurple else TaleMuted, CircleShape), contentAlignment=Alignment.Center) {
                    if (selected) ReferenceIcon("check", TaleOnPurple, Modifier.size(16.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp), verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(if (month) R.string.p_monthly_title else R.string.p_yearly_title),
                            Modifier.semantics { heading() }, color=TaleInk, fontFamily=TaleDisplay,
                            fontWeight=FontWeight.ExtraBold, style=MaterialTheme.typography.titleLarge)
                        offer.free?.let { free ->
                            val days = remember(free) { timeline(System.currentTimeMillis(), free).days.toInt() }
                            Text(stringResource(R.string.p_trial_short, days), Modifier.align(Alignment.CenterVertically)
                                .background(LocalTaleColors.current.tileGreen, RoundedCornerShape(10.dp))
                                .padding(horizontal=8.dp, vertical=2.dp), color=TaleSuccess, fontWeight=FontWeight.ExtraBold,
                                style=MaterialTheme.typography.labelLarge)
                        }
                    }
                    Text(stringResource(if (month) R.string.energy_monthly else R.string.energy_annual, isolate(offer.price.formatted)),
                        color=TaleInk, fontWeight=FontWeight.Bold)
                    comparison?.let { Text(stringResource(R.string.p_equivalent, isolate(it.equivalent)), color=TaleMuted,
                        style=MaterialTheme.typography.bodyMedium) }
                }
            }
        }
        if (saving != null) Text(stringResource(R.string.p_best, isolate(NumberFormat.getPercentInstance(locale).format(saving / 100.0))),
            Modifier.align(Alignment.TopEnd).padding(end=16.dp).offset(y=(-12).dp)
                .background(TaleYellow, RoundedCornerShape(10.dp)).padding(horizontal=10.dp, vertical=3.dp),
            color=TaleOnYellow, fontWeight=FontWeight.ExtraBold, style=MaterialTheme.typography.labelLarge)
    }
    if (picked) Text(stringResource(R.string.p_selected), Modifier.fillMaxWidth().padding(horizontal=14.dp)
        .testTag("selected_plan"), color=TaleMuted, style=MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun TimelineStep(icon: String, title: String, body: String, last: Boolean, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Column(Modifier.fillMaxHeight(), horizontalAlignment=Alignment.CenterHorizontally) {
            Box(Modifier.size(32.dp).background(TalePurple, CircleShape), contentAlignment=Alignment.Center) {
                ReferenceIcon(icon, TaleOnPurple, Modifier.size(18.dp))
            }
            if (!last) Box(Modifier.width(3.dp).weight(1f).background(TalePurple.copy(alpha=.35f)))
        }
        Column(Modifier.weight(1f).padding(bottom=if (last) 0.dp else 14.dp)) {
            Text(title, color=TaleInk, fontWeight=FontWeight.ExtraBold)
            Text(body, color=TaleMuted, style=MaterialTheme.typography.bodyMedium)
        }
    }
}

private fun isolate(value: String) = "\u2068$value\u2069"
