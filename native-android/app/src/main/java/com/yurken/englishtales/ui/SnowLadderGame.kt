package com.yurken.englishtales.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yurken.englishtales.R
import com.yurken.englishtales.ads.LocalPremium
import com.yurken.englishtales.ads.LocalCompletionAds
import com.yurken.englishtales.data.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

private val runSaver = Saver<SnowRun, String>({ it.encode() }, { SnowRun.decode(it) })

/** The tile on the games page that opens the Snow Ladder, with the best stars so far. */
@Composable
internal fun SnowLadderCard(owner: String, open: () -> Unit) {
    val context = LocalContext.current
    val best = remember(owner) { SnowResults(context, owner).best() }
    GameTile(SnowColors.iceDeep.darker(), Color.White, stringResource(R.string.snow_badge), stringResource(R.string.snow_title),
        stringResource(R.string.snow_subtitle), best, open) {
        val clock = rememberSnowClock()
        SnowBackdrop(Modifier.fillMaxSize(), clock) { 0f }
        TalesMascot(MascotMood.Idle, Modifier.size(72.dp).align(Alignment.BottomCenter).padding(bottom = 10.dp))
        SnowFall(Modifier.fillMaxSize(), clock)
    }
}

private fun Color.darker() = Color(red * .55f, green * .55f, blue * .62f)

/** Climb a snowy hill word by word: each step changes, adds or drops one letter, and the clue says which word comes next. */
@Composable
internal fun SnowLadderGame(owner: String, learnerLevel: String, padding: PaddingValues, exit: () -> Unit) {
    val context = LocalContext.current
    val results = remember(owner) { SnowResults(context, owner) }
    val loaded = remember { SnowLadders.load(context) }
    var levelName by rememberSaveable { mutableStateOf(SnowLevel.of(learnerLevel).name) }
    val level = SnowLevel.valueOf(levelName)
    var stage by rememberSaveable { mutableIntStateOf(-1) }
    // A new key for each start, so playing the same climb again begins from the bottom.
    var start by rememberSaveable { mutableIntStateOf(0) }
    val stages = loaded.stages.getValue(level)
    if (stage < 0) {
        SnowStages(level, stages.size, results, padding, exit, { levelName = it.name }) { stage = it; start++ }
        return
    }
    BackHandler { stage = -1 }
    val combo = LocalCombo.current
    key(level, stage, start) {
        // The combo of another climb or game must not multiply the points here.
        var fresh by rememberSaveable { mutableStateOf(true) }
        LaunchedEffect(Unit) { if (fresh) { combo.reset(); fresh = false } }
        val before = rememberSaveable { results.record(level, stage) }
        var run by rememberSaveable(stateSaver = runSaver) { mutableStateOf(results.resume(level, stage, stages[stage]) ?: SnowRun(stages[stage])) }
        var won by rememberSaveable { mutableIntStateOf(0) }
        var summit by rememberSaveable { mutableStateOf(false) }
        if (summit) SnowSummit(run, won, before, loaded, padding, next = if (stage < stages.lastIndex) ({ stage++; start++ }) else null,
            again = { start++ }, map = { stage = -1 })
        else SnowClimb(run, level, stage, loaded, results, padding, { stage = -1 }, { run = it; results.keep(level, stage, it) }) {
            won = results.save(level, stage, run); summit = true
        }
    }
}

/** The level tabs and the twelve climbs of the chosen level. */
@Composable
internal fun SnowStages(level: SnowLevel, count: Int, results: SnowResults, padding: PaddingValues, exit: () -> Unit, pick: (SnowLevel) -> Unit, open: (Int) -> Unit) {
    val clock = rememberSnowClock()
    Box(Modifier.fillMaxSize().padding(padding).clipToBounds()) {
        SnowBackdrop(Modifier.fillMaxSize(), clock) { 0f }
        SnowFall(Modifier.fillMaxSize(), clock)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ReferenceIconButton("back", stringResource(R.string.alistirmadan_cik), exit, Color.White)
                Text(stringResource(R.string.snow_title), Modifier.weight(1f).semantics { heading() }, fontFamily = TaleDisplay, fontSize = 26.sp,
                    lineHeight = 30.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                FlakePill(results.flakes)
            }
            NewYearBanner()
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SnowLevel.entries.forEach { item ->
                        val chosen = item == level
                        val shape = RoundedCornerShape(16.dp)
                        Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(shape).background(if (chosen) SnowColors.glow else SnowColors.skyTop.copy(alpha = .7f))
                            .border(2.dp, if (chosen) SnowColors.glow else SnowColors.ice, shape)
                            .selectable(chosen, role = Role.Tab) { pick(item) }, contentAlignment = Alignment.Center) {
                            Text(item.name, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = if (chosen) SnowColors.ink else Color.White)
                        }
                    }
                }
            }
            Text(stringResource(R.string.snow_pick), color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            val columns = if (LocalDensity.current.fontScale >= 1.5f) 2 else 3
            for (row in (0 until count).chunked(columns)) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (i in row) StageTile(i, results.stars(level, i), results.record(level, i), results.open(level, i), Modifier.weight(1f).appearIn(i)) { open(i) }
            }
            // The licence of the word list asks for this line.
            Text(englishText("Word levels: The CEFR-J Wordlist Version 1.5, compiled by Yukio Tono, Tokyo University of Foreign Studies."),
                Modifier.fillMaxWidth().background(SnowColors.skyTop.copy(alpha = .7f), RoundedCornerShape(12.dp)).padding(10.dp), color = Color.White, fontSize = 12.sp, lineHeight = 16.sp)
        }
    }
}

@Composable
private fun StageTile(index: Int, stars: Int, record: Int, unlocked: Boolean, modifier: Modifier, open: () -> Unit) {
    val name = stringResource(R.string.snow_stage, index + 1)
    val state = if (unlocked) stringResource(R.string.quiz_best, stars, 3) + if (record > 0) ", " + stringResource(R.string.snow_points, record) else "" else stringResource(R.string.snow_locked)
    ChunkyBox(if (unlocked) SnowColors.snow else SnowColors.farHill, modifier.heightIn(min = 84.dp).testTag("snow_stage_${index + 1}")
        .semantics { contentDescription = name; stateDescription = state }, onClick = open, enabled = unlocked) {
        Column(Modifier.fillMaxWidth().padding(vertical = 10.dp).clearAndSetSemantics {}, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (unlocked) Text("${index + 1}", fontFamily = TaleDisplay, fontSize = 26.sp, lineHeight = 30.sp, fontWeight = FontWeight.ExtraBold, color = SnowColors.ink)
            else ReferenceIcon("lock", Color.White, Modifier.size(30.dp))
            Row { repeat(3) { i -> ReferenceIcon("star", if (i < stars) Color(0xFFF0A800) else SnowColors.iceEdge.copy(alpha = .55f), Modifier.size(18.dp)) } }
            if (record > 0) Text("$record", color = SnowColors.iceDeep, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, maxLines = 1)
        }
    }
}

@Composable
private fun FlakePill(count: Int) {
    val label = stringResource(R.string.snow_flakes, count)
    Row(Modifier.background(SnowColors.snow, RoundedCornerShape(20.dp)).padding(horizontal = 12.dp, vertical = 6.dp).testTag("snow_flakes")
        .clearAndSetSemantics { contentDescription = label }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        SnowflakeIcon(SnowColors.iceDeep, Modifier.size(20.dp))
        Text("$count", color = SnowColors.ink, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
    }
}

/** English on purpose: it is the greeting the learner will want to use. */
@Composable
private fun NewYearBanner() {
    val year = remember { SnowSeason.newYear() } ?: return
    Text(englishText("Happy New Year $year!"), Modifier.fillMaxWidth().background(SnowColors.glow, RoundedCornerShape(16.dp)).padding(12.dp),
        color = SnowColors.ink, fontFamily = TaleDisplay, fontSize = 22.sp, lineHeight = 26.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
}

private sealed interface SnowNote {
    data class Wrong(val slip: SnowSlip?, val lifeLost: Boolean) : SnowNote
    data class Solved(val word: String, val points: Int, val gift: Boolean, val camp: Boolean) : SnowNote
}

/** The meaning in the learner's language, or null when the menus are in English. */
@Composable
private fun meaning(word: String): String? =
    if (sceneLanguage() == "en") null else LocalContext.current.let { remember(word) { SnowMeanings.of(it, word) } }

@Composable
internal fun SnowClimb(run: SnowRun, level: SnowLevel, stage: Int, ladders: SnowLadders, results: SnowResults, padding: PaddingValues,
    exit: () -> Unit, update: (SnowRun) -> Unit, finish: () -> Unit) {
    val combo = LocalCombo.current
    val narrator = rememberNarrator()
    val haptics = LocalHapticFeedback.current
    val clock = rememberSnowClock()
    val still = reduceMotion()
    val premium = LocalPremium.current
    val done by rememberUpdatedState(finish)
    // The last word lands and Tali hops up before the summit opens.
    LaunchedEffect(run.finished) { if (run.finished) { delay(if (still) 300 else 1_700); done() } }
    val index = run.step.coerceAtMost(run.climbs - 1)
    val step = SnowStep(run.words[index], run.words[index + 1])
    val translation = meaning(step.to)
    val hints = level.hints(step, translation != null)
    val used = hints.take(run.stepHints)
    var place by rememberSaveable(run.step) { mutableIntStateOf(if (step.move == SnowMove.Add) step.from.length else -1) }
    var broken by remember(run.step) { mutableStateOf<Pair<Int, Char?>?>(null) }
    var shakes by remember { mutableIntStateOf(0) }
    var puffs by remember { mutableIntStateOf(0) }
    var note by remember { mutableStateOf<SnowNote?>(null) }
    var noFlakes by remember { mutableStateOf(false) }
    var flakes by remember { mutableIntStateOf(results.flakes) }
    // A letter that was already wrong here cannot cost a second life.
    var tried by rememberSaveable(run.step) { mutableStateOf("") }
    // A wrong answer still teaches: a right place stays marked, a wrong one is switched off, a right letter lights up.
    var placeFound by rememberSaveable(run.step) { mutableStateOf(false) }
    var letterFound by rememberSaveable(run.step) { mutableStateOf(false) }
    var triedPlaces by rememberSaveable(run.step) { mutableStateOf("") }
    var openedGifts by remember { mutableIntStateOf(results.opened(level, stage)) }
    val spots = remember { SnowSpots() }
    var flight by remember { mutableStateOf<SnowFlight?>(null) }
    var tumble by remember { mutableStateOf<SnowTumble?>(null) }
    var gained by remember { mutableIntStateOf(0) }
    var since by remember { mutableLongStateOf(0L) }
    LaunchedEffect(run.step) { since = System.nanoTime() }
    val knownPlace = level.guided && step.move != SnowMove.Drop || SnowHint.Place in used || placeFound
    val target = if (knownPlace) step.at else place
    // Mended ice: the wrong letter breaks off after a moment.
    LaunchedEffect(shakes) {
        val (at, letter) = broken ?: return@LaunchedEffect
        delay(750)
        if (letter != null) spots.center(BLANK)?.let { tumble = SnowTumble(letter, it, wrong = true) }
        else spots.center(at)?.let { puffs++ }
        broken = null
    }

    fun quick() = System.nanoTime() - since < SnowRun.QUICK_MILLIS * 1_000_000
    fun answer(at: Int, letter: Char?, quick: Boolean = quick()) {
        if (run.finished || run.out || broken != null || at < 0) return
        if (step.attempt(at, letter) == step.to) {
            val clean = run.stepMisses + run.stepHints == 0
            // Help keeps the combo where it is; only a word found alone makes it grow.
            if (clean) combo.record(true)
            if (letter == null) spots.center(at)?.let { tumble = SnowTumble(step.from[at], it, wrong = false) }
            val next = run.right(combo.current, quick)
            gained = next.score - run.score
            val gift = SnowRun.hasGift(next.step, next.climbs) && results.openGift(level, stage, next.step)
            if (gift) flakes = results.flakes
            note = SnowNote.Solved(step.to, next.score - run.score, gift, SnowRun.hasCamp(next.step, next.climbs))
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            puffs++
            narrator.speak(step.to)
            update(next)
        } else {
            combo.record(false)
            broken = at to letter
            shakes++
            val slip = step.slip(at, letter)
            when (slip) {
                SnowSlip.Letter -> { placeFound = true; tried += letter }
                SnowSlip.Place -> { letterFound = true; triedPlaces += at }
                SnowSlip.Both -> { tried += letter; triedPlaces += at }
                null -> triedPlaces += at
            }
            note = SnowNote.Wrong(slip.takeIf { !knownPlace }, lifeLost = !premium)
            haptics.performHapticFeedback(HapticFeedbackType.Reject)
            update(run.wrong(premium))
        }
    }

    /** The letter flies to its place first; without animations, or before the first layout, it is there at once. */
    fun send(letter: Char) {
        if (flight != null || run.out || broken != null || target < 0) return
        val from = spots.center(letter)
        val to = spots.center(BLANK)
        if (still || from == null || to == null) answer(target, letter) else flight = SnowFlight(letter, target, from, to, quick())
    }

    Box(Modifier.fillMaxSize().padding(padding).background(TaleSurface).onGloballyPositioned { spots.scene = it }) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val short = maxHeight < 600.dp || LocalDensity.current.fontScale >= 1.5f
            val sceneHeight = if (short) 250.dp else maxHeight * .58f
            // One scroll for both on a short screen, so the letters can always be reached.
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Box(Modifier.fillMaxWidth().height(sceneHeight).clipToBounds()) {
                    SnowMountain(run, level, step, target, knownPlace, triedPlaces, broken, shakes, puffs, gained, openedGifts, { openedGifts = it }, combo.current, spots, clock) { i ->
                        if (flight != null) Unit
                        else if (step.move == SnowMove.Drop) answer(i, null)
                        else if (!knownPlace && broken == null) place = if (step.move == SnowMove.Change || i < place) i else i + 1
                    }
                    SnowLights(run.climbs, run.step, clock, Modifier.contentLabel(stringResource(R.string.quest_progress, run.step, run.climbs)).fillMaxWidth().padding(top = 52.dp).height(34.dp))
                    Row(Modifier.fillMaxWidth().background(SnowColors.skyTop.copy(alpha = .55f)).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ReferenceIconButton("close", stringResource(R.string.snow_map), exit, Color.White)
                        Text("${level.name} · ${stage + 1}", Modifier.weight(1f), color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, maxLines = 1)
                        SnowLives(run.lives, premium)
                        ComboBadge()
                        AnimatedCounter(run.score, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold), color = SnowColors.glow)
                        Spacer(Modifier.width(8.dp))
                    }
                }
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SnowNoteLine(note)
                    if (run.out) SnowOut(run, revive = { note = null; update(run.revive()) }, restart = { note = null; gained = 0; update(run.retry()) })
                    else if (!run.finished) {
                        SnowClue(step, level, ladders, translation, SnowHint.Meaning in used, knownPlace)
                        if (step.move != SnowMove.Drop) SnowRack(SnowLadders.letters(step, level.letters), step.letter.takeIf { SnowHint.Letter in used || letterFound }, tried,
                            flight?.letter, target >= 0 && broken == null, spots) { send(it) }
                        if (noFlakes) Text(stringResource(R.string.snow_no_flakes), color = TaleMuted, style = MaterialTheme.typography.bodyMedium)
                        val left = used.size < hints.size
                        val cost = stringResource(R.string.snow_flakes, flakes)
                        ChunkyBox(TaleMint, Modifier.testTag("snow_hint").semantics { stateDescription = cost }, enabled = left, onClick = {
                            if (flakes > 0) { results.spendFlake(); flakes = results.flakes; update(run.hint()) } else noFlakes = true
                        }) {
                            Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SnowflakeIcon(if (left) TaleBlue else TaleMuted, Modifier.size(20.dp))
                                Text(stringResource(R.string.snow_hint) + " · $flakes", color = if (left) TaleInk else TaleMuted, fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }
                }
            }
        }
        // Over the scene and the letters, in the left-to-right space the spots were measured in.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            SnowTumbleLayer(tumble, 44.dp)
            SnowFlightLayer(flight, 44.dp) { flight = null; answer(it.at, it.letter, it.quick) }
        }
    }
}

private val LIFE = Color(0xFFFF6B7A)

/** The hearts left on this climb, or one endless heart with Premium; the row shakes when one is lost. */
@Composable
private fun SnowLives(lives: Int, unlimited: Boolean) {
    val label = if (unlimited) stringResource(R.string.snow_lives_free) else stringResource(R.string.snow_lives, lives)
    var losses by remember { mutableIntStateOf(0) }
    var before by remember { mutableIntStateOf(lives) }
    LaunchedEffect(lives) { if (lives < before) losses++; before = lives }
    Row(Modifier.shakeOn(losses).testTag("snow_lives").clearAndSetSemantics { contentDescription = label; liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        if (unlimited) {
            SnowHeart(true, LIFE, Modifier.size(20.dp))
            Text("∞", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
        } else repeat(SnowRun.LIVES) { i -> SnowHeart(i < lives, LIFE, Modifier.size(20.dp)) }
    }
}

/** No lives left: watch an ad to go on from this step, or go back to the last camp for free. A learner who has Premium by now goes on without an ad. */
@Composable
private fun SnowOut(run: SnowRun, revive: () -> Unit, restart: () -> Unit) {
    val ads = LocalCompletionAds.current
    val premium = LocalPremium.current
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val alive = remember { java.util.concurrent.atomic.AtomicBoolean(true) }
    DisposableEffect(Unit) { onDispose { alive.set(false) } }
    val goOn by rememberUpdatedState(revive)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.snow_out), Modifier.fillMaxWidth().testTag("snow_out").semantics { heading(); liveRegion = LiveRegionMode.Polite }, fontFamily = TaleDisplay,
            fontSize = 24.sp, lineHeight = 28.sp, fontWeight = FontWeight.ExtraBold, color = TaleInk, textAlign = TextAlign.Center)
        Text(stringResource(R.string.snow_left, run.climbs - run.step), Modifier.fillMaxWidth(), color = TaleMuted, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        // At a camp nothing would be lost by going back, so there is no ad to offer.
        val atCamp = run.camp > 0 && run.camp == run.step
        if (!atCamp) ChunkyButton(stringResource(if (loading) R.string.snow_ad_loading else if (premium) R.string.snow_go_on else R.string.snow_watch), {
            if (premium) goOn()
            else {
                loading = true; failed = false
                ads.rewardLocal(alive::get) { earned -> loading = false; if (earned) goOn() else failed = true }
            }
        }, Modifier.fillMaxWidth().testTag("snow_revive"), enabled = !loading)
        if (failed) Text(stringResource(R.string.snow_ad_failed), Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, color = TaleError, textAlign = TextAlign.Center)
        if (atCamp) ChunkyButton(stringResource(R.string.snow_go_on), restart, Modifier.fillMaxWidth().testTag("snow_restart"))
        else ChunkyButton(if (run.camp > 0) stringResource(R.string.snow_from_camp, run.camp) else stringResource(R.string.snow_restart), restart,
            Modifier.fillMaxWidth().testTag("snow_restart"), color = TaleSurface, onColor = TaleInk, border = TaleLine, enabled = !loading)
    }
}

/** The hill: solved words below, the word being made in the middle, and frozen ones still ahead. */
@Composable
private fun SnowMountain(run: SnowRun, level: SnowLevel, step: SnowStep, target: Int, knownPlace: Boolean, triedPlaces: String, broken: Pair<Int, Char?>?, shakes: Int, puffs: Int,
    gained: Int, openedGifts: Int, open: (Int) -> Unit, combo: Int, spots: SnowSpots, clock: FloatState, tap: (Int) -> Unit) {
    val still = reduceMotion()
    val climb by animateFloatAsState(run.step.toFloat(), if (still) snap() else tween(700, delayMillis = 220, easing = FastOutSlowInEasing), label = "climb")
    val heat by animateFloatAsState(if (still) 0f else (combo / 8f).coerceAtMost(1f), tween(900), label = "heat")
    // Tali jumps on their own time, so the hop reads as a jump and not as the hill moving.
    val hop = remember { Animatable(run.step.toFloat()) }
    val squash = remember { Animatable(1f) }
    val flip = remember { Animatable(0f) }
    var landings by remember { mutableIntStateOf(0) }
    var gifts by remember { mutableIntStateOf(0) }
    LaunchedEffect(run.step) {
        val up = run.step - hop.value
        if (up == 0f) return@LaunchedEffect
        if (still) { hop.snapTo(run.step.toFloat()); if (SnowRun.hasGift(run.step, run.climbs) && run.step > openedGifts) open(run.step); return@LaunchedEffect }
        if (up > 0f) {
            squash.animateTo(.78f, tween(110))
            launch { squash.animateTo(1.12f, tween(140)); squash.animateTo(1f, tween(200)) }
            // A hot combo earns a somersault.
            if (combo >= 3) launch { flip.snapTo(0f); flip.animateTo(1f, tween(560, easing = FastOutSlowInEasing)); flip.snapTo(0f) }
        }
        hop.animateTo(run.step.toFloat(), tween(if (up > 0f) 560 else 1_100, easing = FastOutSlowInEasing))
        if (up > 0f) {
            landings++
            if (SnowRun.hasGift(run.step, run.climbs) && run.step > openedGifts) { gifts++; open(run.step) }
            else if (SnowRun.hasCamp(run.step, run.climbs)) gifts++
            squash.snapTo(.72f)
            squash.animateTo(1f, spring(dampingRatio = .35f, stiffness = Spring.StiffnessMediumLow))
        }
    }
    val lowest by remember { derivedStateOf { kotlin.math.floor(minOf(climb, hop.value)).toInt() } }
    SnowBackdrop(Modifier.fillMaxSize(), clock, { heat }) { climb / run.climbs }
    // Behind the shelves: a flake over a letter could be read as part of it.
    SnowFall(Modifier.fillMaxSize(), clock)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val tali = 64.dp
            val longest = run.words.maxOf { it.length }
            val tile = ((maxWidth - tali - 40.dp) / longest - 4.dp).coerceIn(32.dp, 50.dp)
            val gap = tile + 40.dp
            val floor = maxHeight - 14.dp
            val density = LocalDensity.current
            // Word i stands on shelf i; the shelf Tali is on stays near the bottom of the picture.
            for (i in (minOf(run.step, lowest) - 1).coerceAtLeast(0)..(run.step + 3).coerceAtMost(run.climbs)) key(i) {
                Box(Modifier.fillMaxWidth().offset { IntOffset(0, with(density) { (floor - tile - 18.dp).toPx() - (i - climb) * gap.toPx() }.roundToInt()) }
                    // The shelf gives a little under Tali.
                    .graphicsLayer { translationY = if (i == run.step) (1f - squash.value).coerceAtLeast(0f) * 26f * this.density else 0f }
                    .padding(horizontal = 10.dp)) { Column {
                    // Shelves lean left and right in turn, like a path; Tali stands at the free end.
                    Row(Modifier.fillMaxWidth().padding(start = if (i % 2 == 0) tali else 0.dp, end = if (i % 2 == 0) 0.dp else tali),
                        horizontalArrangement = Arrangement.Center) {
                        when {
                            i <= run.step -> SolvedWord(run.words[i], tile, fresh = i == run.step && i > 0)
                            i == run.step + 1 -> Row(Modifier.shakeOn(shakes)) { WorkingWord(step, tile, target, knownPlace, triedPlaces, broken, spots, clock, tap) }
                            else -> FrozenWord(run.words[i].length, tile)
                        }
                    }
                    Canvas(Modifier.fillMaxWidth().height(18.dp)) { iceShelf(i <= run.step + 1, i) }
                    }
                    val camp = SnowRun.hasCamp(i, run.climbs)
                    if (i == run.climbs || camp || i > openedGifts && SnowRun.hasGift(i, run.climbs))
                        // As high as the shelf and its word, so something taller stands on the snow instead of pushing the shelf.
                        Box(Modifier.matchParentSize()) { Canvas(Modifier.align(if (i % 2 == 0) Alignment.BottomStart else Alignment.BottomEnd).padding(bottom = 14.dp).wrapContentHeight(Alignment.Bottom, unbounded = true).size(tali * if (i == run.climbs) 1.15f else if (camp) 1.3f else .8f)) {
                            if (i == run.climbs) summitFlag(clock.floatValue) else if (camp) campTent(clock.floatValue, lit = i <= run.step) else gift(clock.floatValue, i)
                        } }
                }
            }
            // Tali stays on the current shelf: the world moves down and Tali hops over to the other side.
            Box(Modifier.offset {
                val shelf = kotlin.math.floor(hop.value).toInt()
                val part = hop.value - shelf
                val left = with(density) { 10.dp.toPx() }
                val right = with(density) { (maxWidth - tali - 10.dp).toPx() }
                val (a, b) = if (shelf % 2 == 0) left to right else right to left
                IntOffset((a + (b - a) * part).roundToInt(), (with(density) { (floor - 18.dp - tali).toPx() - (hop.value - climb) * gap.toPx() - sin(part * PI.toFloat()) * 46.dp.toPx() }).roundToInt())
            }.size(tali)) {
                SnowPuff(landings, Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().graphicsLayer { rotationZ = 360f * flip.value * if (run.step % 2 == 0) -1f else 1f }) {
                    ReactiveTali(Modifier.fillMaxSize().graphicsLayer {
                        transformOrigin = TransformOrigin(.5f, 1f)
                        scaleY = squash.value; scaleX = 2f - squash.value
                    }, if (run.out) MascotMood.Sad else MascotMood.Idle)
                }
                SnowPlop(shakes, Modifier.fillMaxSize())
                SnowStarBurst(gifts, Modifier.fillMaxSize())
            }
            SnowPuff(puffs, Modifier.fillMaxWidth().height(tile + 40.dp).offset(y = floor - tile - 58.dp))
            SnowGain(gained, run.step.takeIf { gained > 0 } ?: 0, maxWidth / 2 - 40.dp, floor - tile - 40.dp, Modifier.align(Alignment.TopCenter).offset(y = floor - tile * 2 - 50.dp))
        }
    }
}

private const val BLANK = "blank"

@Composable
private fun SolvedWord(word: String, tile: Dp, fresh: Boolean) {
    Row(Modifier.clearAndSetSemantics { contentDescription = word }, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        word.forEachIndexed { i, letter ->
            val still = reduceMotion()
            // A wave runs through the finished word: each tile jumps and a glint passes over it.
            val wave = remember { Animatable(if (fresh && !still) 0f else 1f) }
            LaunchedEffect(Unit) { if (wave.value < 1f) { delay(i * 60L); wave.animateTo(1f, tween(520, easing = FastOutSlowInEasing)) } }
            IceTile(letter, tile, SnowColors.snow, SnowColors.glow, Modifier.graphicsLayer {
                val up = sin(wave.value * PI.toFloat())
                translationY = -16f * density * up; scaleX = 1f + .12f * up; scaleY = 1f + .12f * up
            }.clip(RoundedCornerShape(10.dp)).drawWithContent {
                drawContent()
                if (wave.value > 0f && wave.value < 1f) {
                    val x = size.width * (wave.value * 2.2f - .6f)
                    drawLine(SnowColors.glow.copy(alpha = .75f), Offset(x + size.width * .2f, 0f), Offset(x - size.width * .2f, size.height), size.width * .16f)
                }
            })
        }
    }
}

@Composable
private fun WorkingWord(step: SnowStep, tile: Dp, target: Int, knownPlace: Boolean, triedPlaces: String, broken: Pair<Int, Char?>?, spots: SnowSpots, clock: FloatState, tap: (Int) -> Unit) {
    val blank = stringResource(R.string.snow_blank)
    val dropping = step.move == SnowMove.Drop
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        @Composable fun hole() {
            val wrong = broken?.second
            IceTile(wrong, tile, if (wrong != null) TaleRed else SnowColors.skyTop, SnowColors.glow, Modifier.spot(spots, BLANK).graphicsLayer {
                // The empty place breathes while it waits for a letter.
                val s = if (wrong == null) 1f + .05f * sin(clock.floatValue * 4f) else 1f
                scaleX = s; scaleY = s
            }.contentLabel(wrong?.uppercase() ?: blank)
                .testTag("snow_blank"), ink = Color.White, cracked = wrong != null)
        }
        step.from.forEachIndexed { i, letter ->
            if (step.move == SnowMove.Add && target == i) hole()
            if (step.move == SnowMove.Change && target == i) hole()
            else {
                val glows = dropping && knownPlace && i == step.at
                val cracked = dropping && broken?.first == i
                // A gap is moved by tapping a letter beside it, so only a letter to change or drop can be ruled out.
                val ruledOut = step.move != SnowMove.Add && !knownPlace && triedPlaces.contains('0' + i)
                IceTile(letter, tile, if (cracked) TaleRed else if (glows) SnowColors.glow else if (ruledOut) SnowColors.farHill else SnowColors.ice, if (glows) TaleOrange else SnowColors.iceEdge,
                    Modifier.spot(spots, i).testTag("snow_tile_$i").clickable(enabled = broken == null && !ruledOut && (dropping || !knownPlace), role = Role.Button) { tap(i) },
                    ink = if (cracked) Color.White else SnowColors.ink, cracked = cracked)
            }
        }
        if (step.move == SnowMove.Add && target == step.from.length) hole()
    }
}

@Composable
private fun FrozenWord(length: Int, tile: Dp) {
    Row(Modifier.graphicsLayer { alpha = .55f }.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(length) { IceTile(null, tile, SnowColors.iceEdge, SnowColors.ice, Modifier) }
    }
}

/** One block of ice with a letter. The letter follows the block's size, not the system text size, so a long word always fits. */
@Composable
internal fun IceTile(letter: Char?, tile: Dp, face: Color, edge: Color, modifier: Modifier, ink: Color = SnowColors.ink, cracked: Boolean = false) {
    val shape = RoundedCornerShape(10.dp)
    Box(modifier.size(tile).clip(shape).background(face).border(2.dp, edge, shape)
        .drawWithContent {
            // A soft shine on the upper left corner of the ice.
            drawCircle(Color.White.copy(alpha = .28f), size.width * .5f, Offset(size.width * .15f, size.height * .05f))
            drawContent()
            if (cracked) iceCracks()
        }, contentAlignment = Alignment.Center) {
        if (letter != null) Text(letter.uppercase(), fontSize = with(LocalDensity.current) { (tile * .56f).toSp() }, lineHeight = with(LocalDensity.current) { (tile * .7f).toSp() },
            fontFamily = TaleDisplay, fontWeight = FontWeight.ExtraBold, color = ink, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun SnowNoteLine(note: SnowNote?) {
    val modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }
    when (note) {
        null -> Unit
        is SnowNote.Wrong -> {
            val what = stringResource(when (note.slip) {
                null -> R.string.snow_try_again
                SnowSlip.Letter -> R.string.snow_wrong_letter
                SnowSlip.Place -> R.string.snow_wrong_place
                SnowSlip.Both -> R.string.snow_wrong_both
            })
            Text(if (note.lifeLost) what + " " + stringResource(R.string.snow_life_lost) else what, modifier, color = TaleError, fontWeight = FontWeight.Bold)
        }
        is SnowNote.Solved -> {
            val gloss = meaning(note.word)
            Column(modifier.appearIn(), verticalArrangement = Arrangement.spacedBy(4.dp)) { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (gloss == null) englishText(note.word) else AnnotatedString(englishArgument(note.word) + " = " + gloss), Modifier.weight(1f),
                    color = TaleSuccess, fontWeight = FontWeight.Bold)
                Text("+${note.points}", color = TaleSuccess, fontWeight = FontWeight.ExtraBold)
            }
                if (note.gift) Text(stringResource(R.string.snow_flakes_won, 1), color = TaleBlue, fontWeight = FontWeight.ExtraBold)
                if (note.camp) Text(stringResource(R.string.snow_camp), color = TalePurple, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun SnowClue(step: SnowStep, level: SnowLevel, ladders: SnowLadders, translation: String?, showMeaning: Boolean, knownPlace: Boolean) {
    val english = ladders.clues.getValue(step.to)
    val inEnglish = level.english || translation == null
    Column(Modifier.fillMaxWidth().background(TalePanel, RoundedCornerShape(18.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(when (step.move) { SnowMove.Change -> R.string.snow_change; SnowMove.Add -> R.string.snow_add; SnowMove.Drop -> R.string.snow_drop }),
            color = TalePurple, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.ExtraBold)
        Text(if (inEnglish) englishText(english) else AnnotatedString(translation.orEmpty()), Modifier.testTag("snow_clue").semantics { heading() },
            color = TaleInk, fontFamily = TaleDisplay, fontSize = 22.sp, lineHeight = 27.sp, fontWeight = FontWeight.ExtraBold)
        if (showMeaning && translation != null) Text(translation, color = TaleInk, style = MaterialTheme.typography.bodyLarge)
        val help = when {
            step.move == SnowMove.Drop -> R.string.snow_tap_drop
            knownPlace -> null
            step.move == SnowMove.Add -> R.string.snow_tap_gap
            else -> R.string.snow_tap_change
        }
        if (help != null) Text(stringResource(help), color = TaleMuted, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Each new set of letters is dealt from below, one after another. */
@Composable
private fun Modifier.dealIn(index: Int, set: Any): Modifier {
    val still = reduceMotion()
    val dealt = remember(set) { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(set) { delay(index * 35L); dealt.animateTo(1f, spring(dampingRatio = .55f, stiffness = Spring.StiffnessMediumLow)) }
    return graphicsLayer {
        translationY = (1f - dealt.value) * 46f * density; rotationZ = (1f - dealt.value) * 25f
        val s = dealt.value.coerceAtLeast(0f); scaleX = s; scaleY = s
    }
}

/** The letters to choose from, in a fixed order. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SnowRack(letters: List<Char>, shown: Char?, tried: String, flying: Char?, enabled: Boolean, spots: SnowSpots, choose: (Char) -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp),
            maxItemsInEachRow = if (letters.size == 8) 4 else 6) {
            letters.forEachIndexed { i, letter -> ChunkyBox(if (letter == shown) SnowColors.glow else if (letter in tried) TaleLine else SnowColors.ice, Modifier.size(46.dp, 54.dp).spot(spots, letter).dealIn(i, letters).graphicsLayer { alpha = if (letter == flying) 0f else 1f }.testTag("snow_letter_$letter"),
                shape = RoundedCornerShape(12.dp), depth = 4.dp, edge = SnowColors.iceDeep, contentAlignment = Alignment.Center, onClick = { choose(letter) }, enabled = enabled && letter !in tried) {
                Text(letter.uppercase(), Modifier.fillMaxWidth(), fontFamily = TaleDisplay, fontSize = with(LocalDensity.current) { 24.dp.toSp() }, fontWeight = FontWeight.ExtraBold,
                    color = SnowColors.ink, textAlign = TextAlign.Center)
            } }
        }
    }
}

@Composable
internal fun SnowSummit(run: SnowRun, won: Int, record: Int, ladders: SnowLadders, padding: PaddingValues, next: (() -> Unit)?, again: () -> Unit, map: () -> Unit) {
    val clock = rememberSnowClock()
    val narrator = rememberNarrator()
    val party = remember { SnowSeason.newYear() != null }
    val still = reduceMotion()
    val count = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) { delay(500); count.animateTo(1f, tween(1_200, easing = FastOutSlowInEasing)) }
    val counted = (run.score * count.value).roundToInt()
    Box(Modifier.fillMaxSize().padding(padding).clipToBounds()) {
        SnowBackdrop(Modifier.fillMaxSize(), clock) { 1f }
        if (party || run.stars == 3) SnowFireworks(clock, Modifier.fillMaxSize())
        SnowFall(Modifier.fillMaxSize(), clock)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TalesMascot(if (run.stars == 3) MascotMood.Proud else MascotMood.Celebrate, Modifier.size(132.dp), animate = true)
            NewYearBanner()
            Column(Modifier.fillMaxWidth().background(TaleSurface, RoundedCornerShape(24.dp)).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ResultStars(run.stars, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                Text(stringResource(R.string.snow_summit), Modifier.fillMaxWidth().semantics { heading() }, fontFamily = TaleDisplay, fontSize = 26.sp, lineHeight = 30.sp,
                    fontWeight = FontWeight.ExtraBold, color = TaleInk, textAlign = TextAlign.Center)
                Text(stringResource(R.string.snow_points, counted), Modifier.fillMaxWidth(), color = TalePurple, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, textAlign = TextAlign.Center)
                if (record > 0) Text(if (run.score > record) stringResource(R.string.snow_new_record) else stringResource(R.string.snow_record, record), Modifier.fillMaxWidth(),
                    color = if (run.score > record) TaleSuccess else TaleMuted, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SnowflakeIcon(TaleBlue, Modifier.size(18.dp))
                    Text(stringResource(R.string.snow_flakes_won, won), color = TaleMuted, fontWeight = FontWeight.Bold)
                }
                Text(stringResource(R.string.snow_words), Modifier.fillMaxWidth(), color = TaleMuted, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.ExtraBold)
                for (word in run.words) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(englishText(word), color = TaleInk, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                        val gloss = meaning(word)
                        Text(if (gloss == null) englishText(ladders.clues.getValue(word)) else AnnotatedString(gloss), color = TaleMuted, style = MaterialTheme.typography.bodyMedium)
                    }
                    ReferenceIconButton("volume", word, { narrator.speak(word) })
                }
            }
            if (next != null) ChunkyButton(stringResource(R.string.snow_next), next, Modifier.fillMaxWidth())
            ChunkyButton(stringResource(R.string.snow_again), again, Modifier.fillMaxWidth(), color = TaleSurface, onColor = TaleInk, border = TaleLine)
            ChunkyButton(stringResource(R.string.snow_map), map, Modifier.fillMaxWidth(), color = TaleSurface, onColor = TaleInk, border = TaleLine)
        }
        ConfettiBurst(Modifier.fillMaxSize(), run)
    }
}
