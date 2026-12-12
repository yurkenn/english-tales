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
import androidx.compose.ui.unit.dp
import com.yurken.englishtales.AppLanguage
import com.yurken.englishtales.R
import com.yurken.englishtales.monetization.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.NumberFormat

@Composable
internal fun PremiumFriends() {
    val assets = LocalContext.current.assets
    val friends by produceState(initialValue = emptyList<androidx.compose.ui.graphics.ImageBitmap>(), assets) {
        value = withContext(Dispatchers.IO) {
            listOf("ece_happy", "mimo", "can_happy").map { name ->
                assets.open("scenes/the_magic_box/art/webp/$name.webp").use { BitmapFactory.decodeStream(it).asImageBitmap() }
            }
        }
    }
    Row(Modifier.fillMaxWidth().height(128.dp).background(TaleYellow, RoundedCornerShape(24.dp))
        .testTag("premium_friends"), horizontalArrangement=Arrangement.Center, verticalAlignment=Alignment.Bottom) {
        friends.forEachIndexed { index, image ->
            Image(image, null, Modifier.weight(1f, fill=false).height(if (index == 1) 88.dp else 120.dp))
        }
    }
}

@Composable
internal fun FirstStoryCard(open: ()->Unit, dismiss: ()->Unit) {
    ChunkyBox(TaleSurface, Modifier.fillMaxWidth().testTag("first_story_card"), border=TaleLine) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(stringResource(R.string.energy_premium), Modifier.weight(1f), fontWeight=FontWeight.Bold)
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
                Text(price, Modifier.semantics { heading() }, style=MaterialTheme.typography.titleLarge,
                    fontWeight=FontWeight.ExtraBold)
                if (!month && comparison != null) {
                    Text(stringResource(R.string.p_equivalent, isolate(comparison.equivalent)))
                    if (comparison.saving > 0) Text(stringResource(R.string.p_save,
                        isolate(NumberFormat.getPercentInstance(locale).format(comparison.saving / 100.0))))
                }
                if (trial != null) {
                    Text(stringResource(R.string.p_free, trial.days), Modifier.testTag("free_${offer.plan}"))
                    if (trial.reminder != null && LearningReminders.allowed(context))
                        Text(stringResource(R.string.p_optional, localDate(trial.reminder)))
                    Text(stringResource(R.string.p_charge, localDate(trial.charge), isolate(offer.price.formatted)))
                } else Text(stringResource(R.string.p_today, isolate(offer.price.formatted)))
                Text(stringResource(R.string.energy_renewal, isolate(price)))
                val label = when {
                    guest -> R.string.p_login
                    trial != null -> R.string.p_start
                    month -> R.string.p_month
                    else -> R.string.p_year
                }
                Button({ onChoose(offer) }, Modifier.fillMaxWidth().heightIn(min=48.dp).testTag("choose_${offer.plan}"),
                    enabled=enabled, shape=RoundedCornerShape(16.dp),
                    colors=ButtonDefaults.buttonColors(containerColor=TaleBlue, contentColor=TaleOnBlue)) {
                    Text(stringResource(label))
                }
            }
        }
    }
}

private fun isolate(value: String) = "\u2068$value\u2069"
