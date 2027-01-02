package com.yurken.englishtales.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.yurken.englishtales.R
import com.yurken.englishtales.data.LearningContent
import com.yurken.englishtales.data.LetterWheel
import com.yurken.englishtales.data.WheelClue
import com.yurken.englishtales.data.WheelMark
import com.yurken.englishtales.data.WheelResults
import com.yurken.englishtales.data.WordSet
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal val WheelBlue = Color(0xFF2456C9)
private val WheelPass = Color(0xFFFFB300)
/** Below this height the ring cannot share the page with the clue, the tiles, the buttons and the keys. */
private val WHEEL_ROOMY = 560.dp
private val WHEEL_SHORT_RING = 300.dp

/** A small wheel with Tali in the middle, for the game's cards. */
@Composable
internal fun WheelArt(modifier: Modifier = Modifier, mascot: Dp = 48.dp) {
    val right = Color(0xFF2FBF71)
    val wrong = TaleRed
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(8.dp)) {
            val count = 16
            val across = minOf(size.width, size.height)
            val dot = (across * PI / (1.2 * count + PI)).toFloat()
            val reach = (across - dot) / 2
            repeat(count) { i ->
                val angle = -PI / 2 + 2 * PI * i / count
                val color = when (i) { in 0..4, 6, 7 -> right; 5 -> wrong; 8 -> WheelPass; else -> Color.White.copy(alpha = if (i == 9) 1f else .45f) }
                drawCircle(color, dot / 2, center + Offset((reach * cos(angle)).toFloat(), (reach * sin(angle)).toFloat()))
            }
        }
        TalesMascot(MascotMood.Thinking, Modifier.size(mascot))
    }
}

/** The tile on the games page that opens the letter wheel, with the best stars so far. */
@Composable
internal fun WheelGameCard(owner: String, open: () -> Unit) {
    val context = LocalContext.current
    val best = remember(owner) { WheelResults(context, owner).best() }
    GameTile(WheelBlue, Color.White, stringResource(R.string.wheel_badge), stringResource(R.string.wheel_title),
        stringResource(R.string.wheel_subtitle), best, open) { WheelArt(Modifier.fillMaxSize()) }
}

private fun marksOf(saved: String) = saved.map { WheelMark.entries[it - '0'] }
private fun String.mark(at: Int, mark: WheelMark) = replaceRange(at, at + 1, mark.ordinal.toString())

/**
 * The A to Z word wheel. Every letter shows the meaning of an English word that starts with it; the learner types the
 * word on the game's own English keys, or passes and meets the letter again on the next lap, until the clock runs out.
 */
@Composable
internal fun LetterWheelGame(owner: String, learnerLevel: String, padding: PaddingValues, exit: () -> Unit) {
    val context = LocalContext.current
    val results = remember(owner) { WheelResults(context, owner) }
    val words = LearningContent.levelWords
    val meaning = remember(words) { { word: String -> words.word(word)?.let { it.translation to it.example.takeIf(String::isNotBlank) } } }
    var level by rememberSaveable { mutableStateOf(results.level() ?: learnerLevel.takeIf { it in LetterWheel.LEVELS } ?: LetterWheel.LEVELS[0]) }
    var round by rememberSaveable { mutableIntStateOf(0) }
    var saved by rememberSaveable { mutableStateOf("") }
    val clues = remember(saved, meaning) { LetterWheel.decode(saved, meaning) }
    if (clues.isEmpty()) {
        WheelStart(level, results.record(), padding, { level = it; results.pick(it) }, exit) {
            val pool = words.sets.mapValues { (_, sets) -> sets.flatMap(WordSet::words) }
            saved = LetterWheel.encode(LetterWheel.round(pool, level, meaning = meaning))
            round++
        }
        return
    }
    var marked by rememberSaveable(round) { mutableStateOf("0".repeat(clues.size)) }
    var at by rememberSaveable(round) { mutableIntStateOf(0) }
    var left by rememberSaveable(round) { mutableIntStateOf(LetterWheel.SECONDS) }
    var typed by rememberSaveable(round) { mutableStateOf("") }
    // The verdict of the letter just answered, while its word is on show.
    var verdict by rememberSaveable(round) { mutableStateOf<Boolean?>(null) }
    var finished by rememberSaveable(round) { mutableStateOf(false) }
    val marks = marksOf(marked)
    val right = marks.count { it == WheelMark.Right }
    if (finished) {
        val stars = LetterWheel.stars(right, clues.size)
        LaunchedEffect(round) { results.save(right, stars) }
        WheelResult(clues, marks, stars, left, padding, exit) { saved = "" }
        return
    }
    val clue = clues[at]
    val combo = LocalCombo.current
    val haptics = LocalHapticFeedback.current
    val narrator = rememberNarrator()
    DisposableEffect(Unit) { onDispose { narrator.stop() } }
    // The clock stops while an answer is on show and while the app is in the background.
    val lifecycle = LocalLifecycleOwner.current
    val waiting = verdict == null
    LaunchedEffect(round, waiting) {
        if (waiting) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (left > 0) { delay(1_000); left-- }
            finished = true
        }
    }
    LaunchedEffect(round, at, verdict) {
        val correct = verdict ?: return@LaunchedEffect
        delay(if (correct) 900 else 2_200)
        val next = LetterWheel.next(marks, at)
        typed = ""
        verdict = null
        if (next == null) finished = true else at = next
    }
    val room = clue.word.length - clue.given
    fun answer() {
        if (verdict != null || typed.length < room) return
        val correct = LetterWheel.correct(clue, clue.word.take(clue.given) + typed)
        marked = marked.mark(at, if (correct) WheelMark.Right else WheelMark.Wrong)
        verdict = correct
        combo.record(correct)
        haptics.performHapticFeedback(if (correct) HapticFeedbackType.Confirm else HapticFeedbackType.Reject)
        narrator.speak(clue.word)
    }
    fun pass() {
        if (verdict != null) return
        marked = marked.mark(at, WheelMark.Passed)
        typed = ""
        LetterWheel.next(marksOf(marked), at)?.let { at = it }
    }
    // A phone on its side or a split screen leaves the ring no height of its own: there it keeps a fixed height and the page scrolls.
    BoxWithConstraints(Modifier.fillMaxSize().padding(padding).background(TaleBackground)) {
    val roomy = maxHeight >= WHEEL_ROOMY
    Column((if (roomy) Modifier.fillMaxSize() else Modifier.fillMaxWidth().verticalScroll(rememberScrollState()))
        .padding(horizontal = 12.dp, vertical = 6.dp).testTag("wheel_game"),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        WheelHeader(left, right, clues.size, exit)
        WheelRing(clues, marks, at, if (roomy) Modifier.fillMaxWidth().weight(1f) else Modifier.fillMaxWidth().height(WHEEL_SHORT_RING)) { across ->
            val density = LocalDensity.current
            Text(stringResource(if (clue.starts) R.string.wheel_starts else R.string.wheel_contains, clue.letter.uppercaseChar().toString()),
                Modifier.background(WheelBlue, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
                color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = with(density) { (across * .085f).coerceIn(11.dp, 16.dp).toSp() }, maxLines = 1)
            val size = with(density) { (across * if (clue.meaning.length > 24) .1f else .13f).coerceIn(13.dp, 26.dp).toSp() }
            Text(clue.meaning, color = TaleInk, fontFamily = TaleDisplay, fontWeight = FontWeight.ExtraBold, fontSize = size, lineHeight = size * 1.15f,
                textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
        // The example is English, so it reads left to right in Arabic and Urdu menus too.
        Text(englishText(clue.example.orEmpty()), Modifier.fillMaxWidth(), color = TaleMuted, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr))
        WheelSlots(clue, typed, verdict)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ChunkyButton(stringResource(R.string.wheel_pass), ::pass, Modifier.weight(1f).testTag("wheel_pass"), color = WheelPass, onColor = TaleOnYellow, enabled = verdict == null)
            ChunkyButton(stringResource(R.string.wheel_answer), ::answer, Modifier.weight(1.5f).testTag("wheel_answer"),
                color = if (typed.length == room) TaleGreen else TaleLine, onColor = if (typed.length == room) TaleOnGreen else TaleMuted,
                enabled = verdict == null && typed.length == room)
        }
        WheelKeys(verdict == null, { if (typed.length < room) typed += it }) { typed = typed.dropLast(1) }
    }
    }
}

@Composable
private fun WheelHeader(left: Int, right: Int, total: Int, exit: () -> Unit) {
    val clock = "%d:%02d".format(left / 60, left % 60)
    val label = stringResource(R.string.wheel_time_left, clock)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ReferenceIconButton("close", stringResource(R.string.alistirmadan_cik), exit, TaleMuted)
        ReferenceProgress(left.toFloat() / LetterWheel.SECONDS, Modifier.weight(1f), color = if (left <= 30) TaleRed else TaleGreen, height = 12.dp)
        Row(Modifier.clearAndSetSemantics { contentDescription = label }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            ReferenceIcon("clock", if (left <= 30) TaleRed else TaleMuted, Modifier.size(18.dp))
            Text(clock, color = if (left <= 30) TaleRed else TaleInk, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleMedium)
        }
        Text(stringResource(R.string.quest_progress, right, total), Modifier.background(TaleSuccess, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
            color = Color.White, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun markColor(mark: WheelMark) = when (mark) {
    WheelMark.Right -> TaleSuccess
    WheelMark.Wrong -> TaleError
    WheelMark.Passed -> WheelPass
    WheelMark.Open -> TaleSurface
}

/** The letters in a circle, each in the colour of its verdict; [center] gets the width of the space inside. */
@Composable
private fun WheelRing(clues: List<WheelClue>, marks: List<WheelMark>, at: Int, modifier: Modifier, center: @Composable ColumnScope.(Dp) -> Unit) {
    val still = reduceMotion()
    val pulse = if (still) rememberUpdatedState(1.25f) else rememberInfiniteTransition(label = "wheel")
        .animateFloat(1.15f, 1.38f, infiniteRepeatable(tween(650, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "wheelPulse")
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val across = minOf(maxWidth, maxHeight, 420.dp)
        val count = clues.size
        val bubble = across * (PI / (1.12 * count + PI)).toFloat()
        val reach = (across - bubble) / 2
        // The alphabet runs clockwise from the top in every language.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(Modifier.size(across)) {
                clues.forEachIndexed { i, clue ->
                    val angle = -PI / 2 + 2 * PI * i / count
                    val current = i == at
                    val face by animateColorAsState(if (current && marks[i] == WheelMark.Open) WheelBlue else markColor(marks[i]), label = "wheelFace")
                    val plain = marks[i] == WheelMark.Open && !current
                    Box(Modifier.align(Alignment.Center).offset(reach * cos(angle).toFloat(), reach * sin(angle).toFloat()).zIndex(if (current) 1f else 0f)
                        .size(bubble).graphicsLayer { val scale = if (current) pulse.value else 1f; scaleX = scale; scaleY = scale }
                        .background(face, CircleShape).border(if (current) 2.dp else 1.5.dp, if (current) Color.White else if (plain) TaleLine else face, CircleShape)
                        .clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
                        Text(clue.letter.uppercaseChar().toString(), color = if (plain) TaleInk else if (marks[i] == WheelMark.Passed && !current) TaleOnYellow else Color.White,
                            fontWeight = FontWeight.ExtraBold, fontSize = with(LocalDensity.current) { (bubble * .5f).toSp() }, lineHeight = with(LocalDensity.current) { (bubble * .6f).toSp() })
                    }
                }
            }
        }
        // Crash in the 61 scan: with almost no height this went below zero, and a negative padding throws.
        val inside = (across - bubble * 2 - 16.dp).coerceAtLeast(0.dp)
        Column(Modifier.size(inside).padding(horizontal = inside * .06f), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) { center(inside) }
    }
}

/** The answer as letter tiles: the given first letter, what is typed so far, then the right word in the colour of the verdict. */
@Composable
private fun WheelSlots(clue: WheelClue, typed: String, verdict: Boolean?) {
    val word = clue.word
    val shown = if (verdict != null) word else word.take(clue.given) + typed
    val spoken = englishText(shown).text
    BoxWithConstraints(Modifier.fillMaxWidth().semantics { contentDescription = spoken }, contentAlignment = Alignment.Center) {
        val gap = 4.dp
        val tile = ((maxWidth - gap * (word.length - 1)) / word.length).coerceIn(0.dp, 40.dp)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                word.indices.forEach { i ->
                    val letter = shown.getOrNull(i)
                    val edge = when {
                        verdict == true -> TaleSuccess
                        verdict == false -> TaleError
                        i == shown.length -> WheelBlue
                        else -> TaleLine
                    }
                    val face = when {
                        verdict == true -> LocalTaleColors.current.tileGreen
                        i < clue.given && verdict == null -> TalePanel
                        else -> TaleSurface
                    }
                    Box(Modifier.size(tile, tile * 1.1f).background(face, RoundedCornerShape(10.dp)).border(2.dp, edge, RoundedCornerShape(10.dp))
                        .clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
                        if (letter != null) Text(letter.uppercaseChar().toString(), color = if (verdict == false) TaleError else TaleInk,
                            fontWeight = FontWeight.ExtraBold, fontSize = with(LocalDensity.current) { (tile * .55f).toSp() })
                    }
                }
            }
        }
    }
}

private val KEY_ROWS = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")

/** English letter keys of the game's own, so a phone with an Arabic, Russian or Thai keyboard needs no switching. */
@Composable
private fun WheelKeys(enabled: Boolean, type: (Char) -> Unit, erase: () -> Unit) {
    val eraseLabel = stringResource(R.string.wheel_erase)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(Modifier.fillMaxWidth().centeredWidth(520.dp)) {
            val gap = 4.dp
            val key = ((maxWidth - gap * 9) / 10).coerceAtLeast(0.dp)
            val shape = RoundedCornerShape(8.dp)
            @Composable fun Key(label: String, width: Dp, description: String? = null, press: () -> Unit) {
                Box(Modifier.size(width, 46.dp).clip(shape).background(TaleSurface, shape).border(1.5.dp, TaleLine, shape)
                    .clickable(enabled = enabled, role = Role.Button, onClick = press)
                    .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier).testTag("wheel_key_$label"),
                    contentAlignment = Alignment.Center) {
                    Text(label, color = if (enabled) TaleInk else TaleMuted, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                }
            }
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(gap)) {
                KEY_ROWS.forEachIndexed { row, letters ->
                    Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                        for (letter in letters) Key(letter.uppercaseChar().toString(), key) { type(letter) }
                        if (row == KEY_ROWS.lastIndex) Key("⌫", key * 1.5f + gap / 2, eraseLabel, erase)
                    }
                }
            }
        }
    }
}

@Composable
private fun WheelStart(level: String, record: Int, padding: PaddingValues, pick: (String) -> Unit, exit: () -> Unit, start: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(padding).background(TaleBackground).verticalScroll(rememberScrollState()).centeredWidth(ContentWidth).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(168.dp).background(WheelBlue, CircleShape)) { WheelArt(Modifier.fillMaxSize(), 76.dp) }
        Text(stringResource(R.string.wheel_title), Modifier.semantics { heading() }, fontFamily = TaleDisplay, fontSize = 30.sp, lineHeight = 34.sp,
            fontWeight = FontWeight.ExtraBold, color = TaleInk)
        Column(Modifier.fillMaxWidth().background(TaleSurface, RoundedCornerShape(20.dp)).border(2.dp, TaleLine, RoundedCornerShape(20.dp)).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val rules = listOf(TaleSuccess to stringResource(R.string.wheel_rule_clue), WheelPass to stringResource(R.string.wheel_rule_pass),
                TaleError to stringResource(R.string.wheel_rule_time, LetterWheel.SECONDS / 60))
            for ((color, rule) in rules) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(16.dp).background(color, CircleShape))
                Text(rule, Modifier.weight(1f), color = TaleInk, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
            }
        }
        Text(stringResource(R.string.wheel_level), color = TaleMuted, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.labelLarge)
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (option in LetterWheel.LEVELS) {
                val chosen = option == level
                val shape = RoundedCornerShape(14.dp)
                Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(shape).background(if (chosen) WheelBlue else TaleSurface, shape)
                    .border(2.dp, if (chosen) WheelBlue else TaleLine, shape).selectable(chosen, role = Role.RadioButton) { pick(option) }.testTag("wheel_level_$option"),
                    contentAlignment = Alignment.Center) {
                    Text(option, color = if (chosen) Color.White else TaleInk, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        if (record > 0) Text(stringResource(R.string.wheel_record, record), color = TaleMuted, fontWeight = FontWeight.Bold)
        ChunkyButton(stringResource(R.string.wheel_start), start, Modifier.fillMaxWidth().testTag("wheel_start"))
        ChunkyButton(stringResource(R.string.wheel_back), exit, Modifier.fillMaxWidth(), color = TaleSurface, onColor = TaleInk, border = TaleLine)
    }
}

@Composable
private fun WheelResult(clues: List<WheelClue>, marks: List<WheelMark>, stars: Int, left: Int, padding: PaddingValues, exit: () -> Unit, again: () -> Unit) {
    val narrator = rememberNarrator()
    DisposableEffect(Unit) { onDispose { narrator.stop() } }
    val right = marks.count { it == WheelMark.Right }
    val missed = clues.indices.filter { marks[it] != WheelMark.Right }
    Column(Modifier.fillMaxSize().padding(padding).background(TaleBackground).verticalScroll(rememberScrollState()).centeredWidth(ContentWidth).padding(16.dp)
        .testTag("wheel_result"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TalesMascot(if (stars == 3) MascotMood.Proud else if (stars > 0) MascotMood.Celebrate else MascotMood.Support, Modifier.size(112.dp).appearIn(1), animate = true)
        ResultStars(stars)
        Text(stringResource(if (missed.isEmpty()) R.string.wheel_result_full else if (left <= 0) R.string.wheel_result_time else R.string.wheel_result_done),
            Modifier.semantics { heading() }, fontFamily = TaleDisplay, fontSize = 26.sp, lineHeight = 30.sp, fontWeight = FontWeight.ExtraBold, color = TaleInk, textAlign = TextAlign.Center)
        Text(stringResource(R.string.dogru, right, clues.size), color = TaleMuted, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        ChunkyButton(stringResource(R.string.wheel_play_again), again, Modifier.fillMaxWidth().testTag("wheel_again"))
        ChunkyButton(stringResource(R.string.wheel_back), exit, Modifier.fillMaxWidth(), color = TaleSurface, onColor = TaleInk, border = TaleLine)
        if (missed.isNotEmpty()) {
            Text(stringResource(R.string.wheel_missed), Modifier.fillMaxWidth().padding(top = 8.dp).semantics { heading() }, color = TaleInk,
                fontFamily = TaleDisplay, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            val listen = stringResource(R.string.wheel_listen)
            for (i in missed) {
                val clue = clues[i]
                Row(Modifier.fillMaxWidth().background(TaleSurface, RoundedCornerShape(16.dp)).border(2.dp, TaleLine, RoundedCornerShape(16.dp))
                    .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(34.dp).background(markColor(marks[i]).let { if (marks[i] == WheelMark.Open) TaleLine else it }, CircleShape).clearAndSetSemantics {},
                        contentAlignment = Alignment.Center) {
                        Text(clue.letter.uppercaseChar().toString(), color = if (marks[i] == WheelMark.Wrong) Color.White else TaleOnYellow.takeIf { marks[i] == WheelMark.Passed } ?: TaleInk,
                            fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(englishText(clue.word), color = TaleInk, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleMedium)
                        Text(clue.meaning, color = TaleMuted, style = MaterialTheme.typography.bodyMedium)
                    }
                    ReferenceIconButton("volume", "$listen: ${clue.word}", { narrator.speak(clue.word) })
                }
            }
        }
    }
}
