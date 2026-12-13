package com.yurken.englishtales

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yurken.englishtales.ui.*

/**
 * Debug builds only: every move of the mascot. `--es mood Happy` shows one large, otherwise all of them; a tap replays.
 * `--es show chest` and `--es show streak` open those celebrations, `--ez night true` turns the lights off.
 */
class TaliShowcaseActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val only = intent.getStringExtra("mood")?.let { name -> MascotMood.entries.firstOrNull { it.name == name } }
        val show = intent.getStringExtra("show")
        setContent { EnglishTalesTheme(dark = intent.getBooleanExtra("night", false)) {
            if (show == "streak") StreakMilestoneDialog(7, emptyList(), emptySet(), onDismiss = ::finish)
            if (show == "chest") RewardSpotlight("Sandık açıldı!", "", "Tamam", glow = TaleYellow, onDismiss = ::finish, confettiKey = "chest", dark = true) { ChestRewardHero(20) }
            if (show == null) Column(Modifier.fillMaxSize().background(TaleBackground).systemBarsPadding().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = if (only != null) Arrangement.Center else Arrangement.Top) {
                if (only != null) Tali(only, 300)
                else MascotMood.entries.chunked(2).forEach { row ->
                    Row { row.forEach { mood -> Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Tali(mood, 130) } } }
                }
            }
        } }
    }
}

@Composable
private fun Tali(mood: MascotMood, size: Int) {
    var cue by remember { mutableIntStateOf(0) }
    Column(Modifier.padding(top = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        TalesMascot(mood, Modifier.size(size.dp).clickable { cue++ }, animate = true, cue = cue)
        Text(mood.name, color = TaleInk, fontWeight = FontWeight.Bold)
    }
}
