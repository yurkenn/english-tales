package com.yurken.englishtales.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.expandVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yurken.englishtales.R
import com.yurken.englishtales.data.GameRewards
import com.yurken.englishtales.data.PipMistake
import com.yurken.englishtales.data.PipMistakes
import com.yurken.englishtales.data.PipResults

private val PipPurple = Color(0xFF7B3FD0)
private val PipRed = Color(0xFFD93A40)
private val PipGreen = Color(0xFF1E9E5A)

/**
 * Pip, Tali's purple book friend. A still picture for now (cropped from the friends art);
 * the animated Compose Pip can replace this one function.
 */
@Composable
internal fun PipFigure(modifier: Modifier = Modifier, shakes: Int = 0) {
    val still = reduceMotion()
    val bob = if (still) rememberUpdatedState(0f) else rememberInfiniteTransition(label = "pip")
        .animateFloat(-1f, 1f, infiniteRepeatable(tween(1_300, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "pipBob")
    Box(modifier.aspectRatio(0.62f).shakeOn(shakes).graphicsLayer { translationY = bob.value * 3f * density; rotationZ = bob.value * 2f }.clip(RoundedCornerShape(8.dp))) {
        Image(painterResource(R.drawable.mascot_wave_friends), null, Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop, alignment = BiasAlignment(0.92f, 0.1f))
    }
}

/** The tile on the games page that opens the Pip game, with the best stars so far. */
@Composable
internal fun PipGameCard(owner: String, modifier: Modifier = Modifier, open: () -> Unit) {
    val context = LocalContext.current
    val best = remember(owner) { PipResults(context, owner).best() }
    val score = stringResource(R.string.quiz_best, best ?: 0, 3)
    ChunkyBox(PipPurple, modifier.fillMaxWidth().semantics { stateDescription = score }, onClick = open) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(stringResource(R.string.pip_game_badge), color = Color.White.copy(alpha = .85f), style = MaterialTheme.typography.labelMedium)
                Text(stringResource(R.string.pip_game_title), fontFamily = TaleDisplay, fontSize = 22.sp, lineHeight = 26.sp,
                    fontWeight = FontWeight.ExtraBold, color = Color.White)
                Text(stringResource(R.string.pip_game_subtitle), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 18.sp)
                Row { repeat(3) { i -> ReferenceIcon("star", if (i < (best ?: 0)) TaleYellow else Color.White.copy(alpha = .5f), Modifier.size(20.dp)) } }
            }
            Image(painterResource(R.drawable.mascot_wave_friends), null, Modifier.size(112.dp).padding(end = 6.dp), contentScale = ContentScale.Fit)
        }
    }
}

private enum class PipStep { Find, Fix }

/** Pip says a sentence with a typical learner mistake; the player finds the wrong word, picks the fix, and reads Tali's rule. */
@Composable
internal fun PipMistakeGame(owner: String, padding: PaddingValues, exit: () -> Unit) {
    val context = LocalContext.current
    val results = remember(owner) { PipResults(context, owner) }
    val combo = LocalCombo.current
    val narrator = rememberNarrator()
    var round by rememberSaveable { mutableIntStateOf(0) }
    val order by rememberSaveable(round) { mutableStateOf(PipMistakes.round().joinToString(",") { it.id }) }
    val lines = remember(order) { order.split(',').mapNotNull { id -> PipMistakes.all.firstOrNull { it.id == id } } }
    var index by rememberSaveable(round) { mutableIntStateOf(0) }
    var score by rememberSaveable(round) { mutableIntStateOf(0) }
    var finished by rememberSaveable(round) { mutableStateOf(false) }
    if (finished) {
        val stars = GameRewards.stars(score, lines.size)
        LaunchedEffect(round) { results.save(stars) }
        PipResult(score, lines.size, stars, padding, exit) { round++ }
        return
    }
    val line = lines[index]
    var step by rememberSaveable(round, index) { mutableStateOf(PipStep.Find) }
    var misses by rememberSaveable(round, index) { mutableIntStateOf(0) }
    var missed by rememberSaveable(round, index) { mutableStateOf<String?>(null) }
    var selected by rememberSaveable(round, index) { mutableStateOf<String?>(null) }
    var checked by rememberSaveable(round, index) { mutableStateOf(false) }
    val options = remember(round, index) { line.options.shuffled() }
    val correct = selected == line.right
    var pipShakes by remember { mutableIntStateOf(0) }
    LaunchedEffect(round, index) { narrator.speakScene(line.sentence, "pip", 1.35f) }
    DisposableEffect(Unit) { onDispose { narrator.stop() } }
    val scroll = rememberScrollState()
    QuizScroll(scroll, index, checked)
    Column(Modifier.fillMaxSize().padding(padding).background(TaleBackground).verticalScroll(scroll).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        QuizHeader(index, lines.size, stringResource(R.string.alistirmadan_cik), exit)
        Row(Modifier.fillMaxWidth().height(120.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
            ReactiveTali(Modifier.size(110.dp), rest = if (step == PipStep.Fix && !checked) MascotMood.Thinking else MascotMood.Idle)
            PipFigure(Modifier.height(116.dp), pipShakes)
        }
        // Pip's speech bubble: the words are the buttons while the player looks for the mistake.
        Column(Modifier.fillMaxWidth().background(TaleSurface, RoundedCornerShape(20.dp)).border(2.dp, PipPurple, RoundedCornerShape(20.dp)).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.pip_says), Modifier.weight(1f), color = PipPurple, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.labelLarge)
                ReferenceIconButton("volume", stringResource(R.string.pip_listen), { narrator.speakScene(line.sentence, "pip", 1.35f) }, PipPurple)
            }
            if (checked) CorrectedSentence(line)
            else PipChips(line, step == PipStep.Find, if (step == PipStep.Fix) line.wrong else null, missed) { chip ->
                if (chip == line.wrong) { step = PipStep.Fix; missed = null }
                else {
                    missed = chip; misses++; pipShakes++
                    // After two misses the mistake shows itself, so nobody gets stuck.
                    if (misses >= 2) step = PipStep.Fix
                }
            }
        }
        Text(stringResource(if (step == PipStep.Find) R.string.pip_find else R.string.pip_fix), style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
        if (step == PipStep.Find && misses > 0) Text(stringResource(R.string.pip_try_again), color = TaleMuted, style = MaterialTheme.typography.bodyMedium)
        if (step == PipStep.Fix) {
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEachIndexed { i, option ->
                    AnswerOption(option, selected == option, optionState(selected == option, checked, option == line.right), !checked,
                        { selected = option }, Modifier.appearIn(i), english = true)
                }
            }
            AnimatedVisibility(checked, enter = fadeIn() + expandVertically()) { RuleCard(line, correct) }
            QuizCheckButton(selected != null, checked, correct, index == lines.lastIndex, onClick = {
                if (!checked) {
                    checked = true
                    combo.record(correct)
                    if (correct) score++
                    narrator.speak(line.corrected)
                } else if (index == lines.lastIndex) finished = true else index++
            })
        }
    }
}

/** Pip's words as chips; the found mistake turns red, a wrong guess flashes red outline. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PipChips(line: PipMistake, active: Boolean, found: String?, missed: String?, tap: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        PipMistakes.chips(line).forEach { chip ->
            if (!chip.tappable) {
                Text(chip.text, Modifier.align(Alignment.CenterVertically), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TaleInk)
                return@forEach
            }
            val isFound = chip.mistake && found != null
            val isMissed = !chip.mistake && chip.text == missed
            val shape = RoundedCornerShape(12.dp)
            val face = if (isFound) PipRed else TaleSurface
            val edge = if (isFound || isMissed) PipRed else TaleLine
            var shakes by remember { mutableIntStateOf(0) }
            LaunchedEffect(isMissed) { if (isMissed) shakes++ }
            Text(englishText(chip.text), Modifier.shakeOn(shakes).clip(shape).background(face, shape).border(2.dp, edge, shape)
                .clickable(enabled = active, role = Role.Button) { tap(chip.text) }.padding(horizontal = 10.dp, vertical = 6.dp),
                fontSize = 20.sp, fontWeight = FontWeight.Bold, color = if (isFound) Color.White else TaleInk,
                textDecoration = if (isFound) TextDecoration.LineThrough else null)
        }
    }
}

/** The sentence after the check: Pip's word struck through in red, Tali's word in green. */
@Composable
private fun CorrectedSentence(line: PipMistake) {
    Text(buildAnnotatedString {
        withStyle(SpanStyle(localeList = androidx.compose.ui.text.intl.LocaleList("en-US"))) {
            append(line.before)
            withStyle(SpanStyle(color = PipRed, textDecoration = TextDecoration.LineThrough)) { append(line.wrong) }
            append(" ")
            withStyle(SpanStyle(color = PipGreen, fontWeight = FontWeight.ExtraBold)) { append(line.right) }
            append(line.after)
        }
    }, fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, color = TaleInk)
}

/** Tali's short rule card under the answer. */
@Composable
private fun RuleCard(line: PipMistake, correct: Boolean) {
    Column(Modifier.fillMaxWidth().background(if (correct) LocalTaleColors.current.tileGreen else TaleSurface, RoundedCornerShape(16.dp))
        .border(2.dp, if (correct) PipGreen else TaleLine, RoundedCornerShape(16.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(if (correct) R.string.pip_correct else R.string.pip_wrong), color = if (correct) PipGreen else PipRed,
            fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleMedium)
        Text(englishText("✗ " + line.sentence), color = PipRed, style = MaterialTheme.typography.bodyLarge)
        Text(englishText("✓ " + line.corrected), color = PipGreen, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.pip_rule_title), color = TaleMuted, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.ExtraBold)
        Text(stringResource(line.rule), color = TaleInk, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun PipResult(score: Int, total: Int, stars: Int, padding: PaddingValues, exit: () -> Unit, again: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(padding).background(TaleBackground).verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TalesMascot(if (stars == 3) MascotMood.Proud else MascotMood.Celebrate, Modifier.size(112.dp).appearIn(1), animate = true)
            PipFigure(Modifier.height(104.dp))
        }
        ResultStars(stars)
        Text(stringResource(R.string.pip_result_title), fontFamily = TaleDisplay, fontSize = 24.sp, lineHeight = 28.sp, fontWeight = FontWeight.ExtraBold)
        Text(stringResource(R.string.dogru, score, total), color = TaleMuted, fontSize = 16.sp)
        Spacer(Modifier.height(8.dp))
        ChunkyButton(stringResource(R.string.pip_play_again), again, Modifier.fillMaxWidth())
        ChunkyButton(stringResource(R.string.pip_back), exit, Modifier.fillMaxWidth(), color = TaleSurface, onColor = TaleInk, border = TaleLine)
    }
}
