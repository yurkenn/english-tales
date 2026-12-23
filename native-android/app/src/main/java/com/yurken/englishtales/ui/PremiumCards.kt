package com.yurken.englishtales.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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
    Column(Modifier.fillMaxWidth(), verticalArrangement=Arrangement.spacedBy(10.dp)) {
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
                Box(Modifier.size(38.dp).background(TalePurple, RoundedCornerShape(12.dp)), contentAlignment=Alignment.Center) {
                    ReferenceIcon(icon, TaleOnPurple, Modifier.size(22.dp))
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

@Composable
internal fun PlanCards(offers: List<PremiumOffer>, preferred: Plan?, guest: Boolean,
    enabled: Boolean, onChoose: (PremiumOffer)->Unit) {
    val context = LocalContext.current
    val locale = AppLanguage.locale(context)
    val prices = offers.associate { it.plan to it.price }
    val comparison = comparePlans(prices[Plan.MONTHLY], prices[Plan.YEARLY], locale)
    val start = remember(offers) { System.currentTimeMillis() }
    if (preferred != null && preferred !in prices) Text(stringResource(R.string.energy_offer_unavailable))
    offers.sortedByDescending { it.plan == preferred }.forEach { offer ->
        val month = offer.plan == Plan.MONTHLY
        val price = stringResource(if (month) R.string.energy_monthly else R.string.energy_annual,
            isolate(offer.price.formatted))
        val trial = offer.free?.let { timeline(start, it) }
        ChunkyBox(TaleSurface, Modifier.fillMaxWidth().testTag("plan_${offer.plan}"), border=TaleLine) {
            Column(Modifier.padding(16.dp), verticalArrangement=Arrangement.spacedBy(10.dp)) {
                if (offer.plan == preferred) Text(stringResource(R.string.p_selected), Modifier.testTag("selected_plan"))
                Text(price, Modifier.semantics { heading() }, style=MaterialTheme.typography.headlineSmall,
                    fontFamily=TaleDisplay, fontWeight=FontWeight.ExtraBold, color=TaleInk)
                if (!month && comparison != null) {
                    if (comparison.saving > 0) Text(stringResource(R.string.p_save,
                        isolate(NumberFormat.getPercentInstance(locale).format(comparison.saving / 100.0))),
                        Modifier.background(LocalTaleColors.current.tileGreen, RoundedCornerShape(10.dp)).padding(horizontal=10.dp, vertical=4.dp),
                        color=TaleSuccess, fontWeight=FontWeight.ExtraBold)
                    Text(stringResource(R.string.p_equivalent, isolate(comparison.equivalent)), color=TaleMuted)
                }
                if (trial != null) Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Moment("star", stringResource(R.string.p_free, trial.days), Modifier.testTag("free_${offer.plan}"))
                    if (trial.reminder != null && LearningReminders.allowed(context))
                        Moment("bell", stringResource(R.string.p_optional, localDate(trial.reminder)))
                    Moment("clock", stringResource(R.string.p_charge, localDate(trial.charge), isolate(offer.price.formatted)))
                } else Text(stringResource(R.string.p_today, isolate(offer.price.formatted)), color=TaleInk, fontWeight=FontWeight.Bold)
                Text(stringResource(R.string.energy_renewal, isolate(price)), color=TaleMuted, style=MaterialTheme.typography.bodyMedium)
                val label = when {
                    guest -> R.string.p_login
                    trial != null -> R.string.p_start
                    month -> R.string.p_month
                    else -> R.string.p_year
                }
                ChunkyButton(stringResource(label), { onChoose(offer) }, Modifier.fillMaxWidth().testTag("choose_${offer.plan}"),
                    if (enabled) TaleBlue else TaleLine, if (enabled) TaleOnBlue else TaleMuted, enabled)
            }
        }
    }
}

@Composable
private fun Moment(icon: String, text: String, modifier: Modifier = Modifier) {
    Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        ReferenceIcon(icon, TalePurple, Modifier.size(22.dp))
        Text(text, modifier.weight(1f), color=TaleInk)
    }
}

private fun isolate(value: String) = "\u2068$value\u2069"
