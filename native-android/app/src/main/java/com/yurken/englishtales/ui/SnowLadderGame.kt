package com.yurken.englishtales.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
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
import com.yurken.englishtales.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

private val runSaver = listSaver<SnowRun, Any>(
    { listOf(it.words.joinToString(","), it.step, it.misses, it.hints, it.score, it.stepMisses, it.stepHints) },
    { SnowRun((it[0] as String).split(','), it[1] as Int, it[2] as Int, it[3] as Int, it[4] as Int, it[5] as Int, it[6] as Int) })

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
    val ladders by produceState<SnowLadders?>(null) {
        value = withContext(Dispatchers.IO) { SnowLadders.parse(context.assets.open("ladders/snow.json").bufferedReader().use { it.readText() }) }
    }
    var levelName by rememberSaveable { mutableStateOf(SnowLevel.of(learnerLevel).name) }
    val level = SnowLevel.valueOf(levelName)
    var stage by rememberSaveable { mutableIntStateOf(-1) }
    // A new key for each start, so playing the same climb again begins from the bottom.
    var start by rememberSaveable { mutableIntStateOf(0) }
    val loaded = ladders
    if (loaded == null) {
        Box(Modifier.fillMaxSize().padding(padding).background(SnowColors.skyTop))
        return
    }
    val stages = loaded.stages.getValue(level)
    if (stage < 0) {
        SnowStages(level, stages.size, results, padding, exit, { levelName = it.name }) { stage = it; start++ }
        return
    }
    BackHandler { stage = -1 }
    key(level, stage, start) {
        var run by rememberSaveable(stateSaver = runSaver) { mutableStateOf(SnowRun(stages[stage])) }
        var won by rememberSaveable { mutableIntStateOf(0) }
        var summit by rememberSaveable { mutableStateOf(false) }
        if (summit) SnowSummit(run, won, loaded, padding, next = if (stage < stages.lastIndex) ({ stage++; start++ }) else null,
            again = { start++ }, map = { stage = -1 })
        else SnowClimb(run, level, stage, loaded, results, padding, { stage = -1 }, { run = it }) {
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
                for (i in row) StageTile(i, results.stars(level, i), results.open(level, i), Modifier.weight(1f)) { open(i) }
            }
        }
    }
}

@Composable
private fun StageTile(index: Int, stars: Int, unlocked: Boolean, modifier: Modifier, open: () -> Unit) {
    val name = stringResource(R.string.snow_stage, index + 1)
    val state = if (unlocked) stringResource(R.string.quiz_best, stars, 3) else stringResource(R.string.snow_locked)
    ChunkyBox(if (unlocked) SnowColors.snow else SnowColors.farHill, modifier.heightIn(min = 84.dp).testTag("snow_stage_${index + 1}")
        .semantics { contentDescription = name; stateDescription = state }, onClick = open, enabled = unlocked) {
        Column(Modifier.fillMaxWidth().padding(vertical = 10.dp).clearAndSetSemantics {}, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (unlocked) Text("${index + 1}", fontFamily = TaleDisplay, fontSize = 26.sp, lineHeight = 30.sp, fontWeight = FontWeight.ExtraBold, color = SnowColors.ink)
            else ReferenceIcon("lock", Color.White, Modifier.size(30.dp))
            Row { repeat(3) { i -> ReferenceIcon("star", if (i < stars) Color(0xFFF0A800) else SnowColors.iceEdge.copy(alpha = .55f), Modifier.size(18.dp)) } }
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
    data object Wrong : SnowNote
    data class Solved(val word: String, val points: Int) : SnowNote
    data class Opened(val word: String) : SnowNote
}

/** The meaning in the learner's language, or null when the menus are in English. */
@Composable
private fun meaning(word: String): String? =
    if (sceneLanguage() == "en") null else remember(word) { LearningContent.glossary.lookup(word)?.takeIf { it.lemma == word }?.gloss }

@Composable
internal fun SnowClimb(run: SnowRun, level: SnowLevel, stage: Int, ladders: SnowLadders, results: SnowResults, padding: PaddingValues,
    exit: () -> Unit, update: (SnowRun) -> Unit, finish: () -> Unit) {
    val combo = LocalCombo.current
    val narrator = rememberNarrator()
    val clock = rememberSnowClock()
    val still = reduceMotion()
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
    var since by remember { mutableLongStateOf(0L) }
    LaunchedEffect(run.step) { since = System.nanoTime() }
    val knownPlace = level.guided && step.move != SnowMove.Drop || SnowHint.Place in used
    val target = if (knownPlace) step.at else place
    // Mended ice: the wrong letter breaks off after a moment.
    LaunchedEffect(shakes) { if (broken != null) { delay(750); broken = null } }

    fun answer(at: Int, letter: Char?) {
        if (run.finished || broken != null || at < 0) return
        if (step.attempt(at, letter) == step.to) {
            val clean = run.stepMisses + run.stepHints == 0
            // Help keeps the combo where it is; only a word found alone makes it grow.
            if (clean) combo.record(true)
            val next = run.right(combo.current, System.nanoTime() - since < SnowRun.QUICK_MILLIS * 1_000_000)
            note = SnowNote.Solved(step.to, next.score - run.score)
            puffs++
            narrator.speak(step.to)
            update(next)
        } else {
            combo.record(false)
            broken = at to letter
            shakes++
            val next = run.wrong()
            note = if (next.step > run.step) SnowNote.Opened(step.to).also { narrator.speak(step.to) } else SnowNote.Wrong
            update(next)
        }
    }

    Column(Modifier.fillMaxSize().padding(padding).background(TaleSurface)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val short = maxHeight < 600.dp || LocalDensity.current.fontScale >= 1.5f
            val sceneHeight = if (short) 250.dp else maxHeight * .58f
            // One scroll for both on a short screen, so the letters can always be reached.
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Box(Modifier.fillMaxWidth().height(sceneHeight).clipToBounds()) {
                    SnowMountain(run, level, step, target, knownPlace, broken, shakes, puffs, clock) { i ->
                        if (step.move == SnowMove.Drop) answer(i, null)
                        else if (!knownPlace && broken == null) place = if (step.move == SnowMove.Change || i < place) i else i + 1
                    }
                    SnowLights(run.climbs, run.step, clock, Modifier.fillMaxWidth().padding(top = 52.dp).height(34.dp))
                    Row(Modifier.fillMaxWidth().background(SnowColors.skyTop.copy(alpha = .55f)).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ReferenceIconButton("close", stringResource(R.string.snow_map), exit, Color.White)
                        Text("${level.name} · ${stage + 1}", Modifier.weight(1f), color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                        ComboBadge()
                        AnimatedCounter(run.score, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold), color = SnowColors.glow)
                        Spacer(Modifier.width(8.dp))
                    }
                }
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SnowNoteLine(note)
                    if (!run.finished) {
                        SnowClue(step, level, ladders, translation, SnowHint.Meaning in used, knownPlace)
                        if (step.move != SnowMove.Drop) SnowRack(SnowLadders.letters(step, level.letters), step.letter.takeIf { SnowHint.Letter in used },
                            target >= 0 && broken == null) { answer(target, it) }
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
    }
}

/** The hill: solved words below, the word being made in the middle, and frozen ones still ahead. */
@Composable
private fun SnowMountain(run: SnowRun, level: SnowLevel, step: SnowStep, target: Int, knownPlace: Boolean, broken: Pair<Int, Char?>?, shakes: Int, puffs: Int,
    clock: FloatState, tap: (Int) -> Unit) {
    val still = reduceMotion()
    val climb by animateFloatAsState(run.step.toFloat(), if (still) snap() else spring(dampingRatio = .8f, stiffness = Spring.StiffnessLow), label = "climb")
    SnowBackdrop(Modifier.fillMaxSize(), clock) { climb / run.climbs }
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
            for (i in (run.step - 1).coerceAtLeast(0)..(run.step + 3).coerceAtMost(run.climbs)) key(i) {
                Column(Modifier.fillMaxWidth().offset { IntOffset(0, with(density) { (floor - tile - 18.dp).toPx() - (i - climb) * gap.toPx() }.roundToInt()) }
                    .padding(horizontal = 10.dp)) {
                    // Shelves lean left and right in turn, like a path; Tali stands at the free end.
                    Row(Modifier.fillMaxWidth().padding(start = if (i % 2 == 0) tali else 0.dp, end = if (i % 2 == 0) 0.dp else tali),
                        horizontalArrangement = Arrangement.Center) {
                        when {
                            i <= run.step -> SolvedWord(run.words[i], tile, fresh = i == run.step && i > 0)
                            i == run.step + 1 -> Row(Modifier.shakeOn(shakes)) { WorkingWord(step, tile, target, knownPlace, broken, tap) }
                            else -> FrozenWord(run.words[i].length, tile)
                        }
                    }
                    Canvas(Modifier.fillMaxWidth().height(18.dp)) { iceShelf(i <= run.step + 1, i) }
                }
            }
            // Tali stays on the current shelf: the world moves down and Tali hops over to the other side.
            Box(Modifier.offset {
                val part = climb - kotlin.math.floor(climb)
                val shelf = kotlin.math.floor(climb).toInt()
                val left = with(density) { 10.dp.toPx() }
                val right = with(density) { (maxWidth - tali - 10.dp).toPx() }
                val (a, b) = if (shelf % 2 == 0) left to right else right to left
                IntOffset((a + (b - a) * part).roundToInt(), (with(density) { (floor - 18.dp - tali).toPx() } - sin(part * PI.toFloat()) * with(density) { 34.dp.toPx() }).roundToInt())
            }.size(tali)) { ReactiveTali(Modifier.fillMaxSize()) }
            SnowPuff(puffs, Modifier.fillMaxWidth().height(tile + 40.dp).offset(y = floor - tile - 58.dp))
        }
    }
}

@Composable
private fun SolvedWord(word: String, tile: Dp, fresh: Boolean) {
    Row(Modifier.clearAndSetSemantics { contentDescription = word }, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        word.forEachIndexed { i, letter ->
            val still = reduceMotion()
            val turn = remember { Animatable(if (fresh && !still) 90f else 0f) }
            LaunchedEffect(Unit) { delay(i * 70L); turn.animateTo(0f, spring(dampingRatio = .5f, stiffness = Spring.StiffnessMediumLow)) }
            IceTile(letter, tile, SnowColors.snow, SnowColors.glow, Modifier.graphicsLayer { rotationX = turn.value; cameraDistance = 12f * density })
        }
    }
}

@Composable
private fun WorkingWord(step: SnowStep, tile: Dp, target: Int, knownPlace: Boolean, broken: Pair<Int, Char?>?, tap: (Int) -> Unit) {
    val blank = stringResource(R.string.snow_blank)
    val dropping = step.move == SnowMove.Drop
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        @Composable fun hole() {
            val wrong = broken?.second
            IceTile(wrong, tile, if (wrong != null) TaleRed else SnowColors.skyTop, SnowColors.glow, Modifier.contentLabel(wrong?.uppercase() ?: blank)
                .testTag("snow_blank"), ink = Color.White, cracked = wrong != null)
        }
        step.from.forEachIndexed { i, letter ->
            if (step.move == SnowMove.Add && target == i) hole()
            if (step.move == SnowMove.Change && target == i) hole()
            else {
                val glows = dropping && knownPlace && i == step.at
                val cracked = dropping && broken?.first == i
                IceTile(letter, tile, if (cracked) TaleRed else if (glows) SnowColors.glow else SnowColors.ice, if (glows) TaleOrange else SnowColors.iceEdge,
                    Modifier.testTag("snow_tile_$i").clickable(enabled = broken == null && (dropping || !knownPlace), role = Role.Button) { tap(i) },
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
private fun IceTile(letter: Char?, tile: Dp, face: Color, edge: Color, modifier: Modifier, ink: Color = SnowColors.ink, cracked: Boolean = false) {
    val shape = RoundedCornerShape(10.dp)
    Box(modifier.size(tile).clip(shape).background(face).border(2.dp, edge, shape)
        .drawWithContent {
            // A soft shine on the upper left corner of the ice.
            drawCircle(Color.White.copy(alpha = .28f), size.width * .5f, androidx.compose.ui.geometry.Offset(size.width * .15f, size.height * .05f))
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
        SnowNote.Wrong -> Text(stringResource(R.string.snow_try_again), modifier, color = TaleError, fontWeight = FontWeight.Bold)
        is SnowNote.Opened -> Text(stringResource(R.string.snow_opened, englishArgument(note.word)), modifier, color = TaleError, fontWeight = FontWeight.Bold)
        is SnowNote.Solved -> {
            val gloss = meaning(note.word)
            Row(modifier.appearIn(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (gloss == null) englishText(note.word) else AnnotatedString(englishArgument(note.word) + " = " + gloss), Modifier.weight(1f),
                    color = TaleSuccess, fontWeight = FontWeight.Bold)
                Text("+${note.points}", color = TaleSuccess, fontWeight = FontWeight.ExtraBold)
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

/** The letters to choose from, in a fixed order. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SnowRack(letters: List<Char>, shown: Char?, enabled: Boolean, choose: (Char) -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp),
            maxItemsInEachRow = if (letters.size == 8) 4 else 6) {
            for (letter in letters) ChunkyBox(if (letter == shown) SnowColors.glow else SnowColors.ice, Modifier.size(46.dp, 54.dp).testTag("snow_letter_$letter"),
                shape = RoundedCornerShape(12.dp), depth = 4.dp, edge = SnowColors.iceDeep, contentAlignment = Alignment.Center, onClick = { choose(letter) }, enabled = enabled) {
                Text(letter.uppercase(), Modifier.fillMaxWidth(), fontFamily = TaleDisplay, fontSize = with(LocalDensity.current) { 24.dp.toSp() }, fontWeight = FontWeight.ExtraBold,
                    color = SnowColors.ink, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
internal fun SnowSummit(run: SnowRun, won: Int, ladders: SnowLadders, padding: PaddingValues, next: (() -> Unit)?, again: () -> Unit, map: () -> Unit) {
    val clock = rememberSnowClock()
    val narrator = rememberNarrator()
    val party = remember { SnowSeason.newYear() != null }
    Box(Modifier.fillMaxSize().padding(padding).clipToBounds()) {
        SnowBackdrop(Modifier.fillMaxSize(), clock) { 1f }
        if (party) SnowFireworks(clock, Modifier.fillMaxSize())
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
                Text(stringResource(R.string.snow_points, run.score), Modifier.fillMaxWidth(), color = TalePurple, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, textAlign = TextAlign.Center)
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
