package com.yurken.englishtales.ui

import androidx.compose.foundation.Image
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.yurken.englishtales.R
import kotlinx.coroutines.delay

/** What Tali is doing. [drawable] is the still picture for when animations are off. */
internal enum class MascotMood(val drawable: Int) {
    Idle(R.drawable.mascot_welcome),
    Welcome(R.drawable.mascot_welcome),
    Thinking(R.drawable.mascot_thinking),
    Celebrate(R.drawable.mascot_celebrate),
    Happy(R.drawable.mascot_celebrate),
    Support(R.drawable.mascot_support),
    /** A wrong answer: sad for a moment, then [Support]. */
    Sad(R.drawable.mascot_support),
    Reading(R.drawable.mascot_reading),
    Proud(R.drawable.mascot_proud),
    Sleepy(R.drawable.mascot_sleepy)
}

/**
 * Decorative companion: nearby text carries the meaning for screen readers. Tali breathes, blinks and acts out the
 * mood; [animate] makes the big moves start at once instead of now and then. With system animations off it is a still picture.
 */
@Composable
internal fun TalesMascot(mood: MascotMood, modifier: Modifier = Modifier, description: String? = null, animate: Boolean = false, cue: Int = 0) {
    if (reduceMotion()) Image(painterResource(mood.drawable), description, modifier, contentScale = ContentScale.Fit)
    else AnimatedTali(mood, modifier, description, lively = animate, cue = cue)
}

/**
 * Tali beside a game: at rest in [rest], jumping for joy at each right answer and cheering the learner up after a miss.
 * It follows [LocalCombo], so every game that records its answers there gets the reactions for free.
 */
@Composable
internal fun ReactiveTali(modifier: Modifier = Modifier, rest: MascotMood = MascotMood.Idle) {
    val combo = LocalCombo.current
    // A new card may bring a new Tali with it; an answer given a moment ago still counts.
    var reaction by remember { mutableStateOf(combo.freshAnswer()) }
    LaunchedEffect(combo, combo.answers) {
        val right = combo.freshAnswer() ?: return@LaunchedEffect
        reaction = right
        delay(if (right) 2_200 else 3_400)
        reaction = null
    }
    TalesMascot(when (reaction) { null -> rest; true -> MascotMood.Happy; false -> MascotMood.Sad }, modifier, animate = true, cue = combo.answers)
}
