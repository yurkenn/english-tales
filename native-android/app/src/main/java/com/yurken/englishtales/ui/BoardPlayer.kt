package com.yurken.englishtales.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.yurken.englishtales.R
import com.yurken.englishtales.data.*

@Composable
internal fun BoardPlayer(initial: BoardRun, art: SceneArt, padding: PaddingValues, results: SceneResults,
    still: Boolean = sceneReducedMotion(), exit: () -> Unit) {
    val game = initial.game
    val saver = remember(game) { Saver<BoardRun, String>({ it.encode() }, { BoardRun.restore(game, it) }) }
    var current by rememberSaveable(stateSaver = saver) { mutableStateOf(initial) }
    var sound by rememberSaveable { mutableStateOf(results.sound) }
    var restart by rememberSaveable { mutableStateOf(false) }
    val narrator = rememberNarrator()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var leaving by remember { mutableStateOf(false) }
    fun close() {
        if (leaving) return
        leaving = true
        narrator.stop()
        exit()
    }
    BackHandler { close() }
    fun move(next: BoardRun) {
        if (leaving || next === current || lifecycle.currentState != Lifecycle.State.RESUMED) return
        if (!next.editing || next.index != current.index) narrator.stop()
        current = next
        results.save(next)
    }
    val run = current
    val lang = sceneLanguage()
    if (run.finished) {
        BoardRecap(run, padding, lang, results.best(game) ?: run.stars, ::close) { move(BoardRun(game)) }
        return
    }
    val step = run.step
    fun speak() {
        if (!leaving && lifecycle.currentState == Lifecycle.State.RESUMED)
            narrator.speakScene(step.cue.text["en"], step.speaker, game.actors.getValue(step.speaker).pitch)
    }
    LaunchedEffect(run.index, sound) {
        if (sound && run.editing && !restart) speak()
    }
    if (restart) TaleDialog(stringResource(R.string.board_restart), stringResource(R.string.board_warning),
        stringResource(R.string.board_restart), { restart = false; move(BoardRun(game)) },
        { restart = false }, stringResource(R.string.vazgec))
    // A single drag can cross multiple islands before Compose draws another frame.
    fun add(id: String) = move(current.edit(current.answer + id))
    val scrub = remember(run.index) { mutableFloatStateOf(0f) }
    fun seek(frame: Int) = move(current.edit(listOf(frame.toString())))
    Column(Modifier.fillMaxSize().padding(padding).background(TaleBackground)) {
        SceneHeader(run.answered, game.steps.size, sound, ::close, {
            if (sound) narrator.stop()
            sound = !sound
            results.sound = sound
        }, stringResource(R.string.board_restart)) {
            narrator.stop()
            restart = true
        }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val wide = maxWidth >= 520.dp && maxWidth > maxHeight
            val stageWidth = if (wide) minOf(maxWidth * .46f, maxHeight * 1.33f)
                else minOf(maxWidth, maxOf(176.dp, maxHeight * .57f))
            val stage: @Composable () -> Unit = {
                BoardStage(run, art, Modifier.testTag("board-stage").width(stageWidth).aspectRatio(4f / 3), still, ::add, ::seek, scrub)
            }
            val panel: @Composable (Modifier) -> Unit = { modifier ->
                key(run.index, run.feedback) {
                    Column(modifier.verticalScroll(rememberScrollState()).padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)) {
                        BoardCue(run, art, lang, narrator, ::speak)
                        if (run.editing) {
                            if (!run.hint) Caption(game.ui.getValue("how")[lang])
                            Caption(game.summary(run.answer, lang), announce = game.board != Board.FILM)
                            if (game.board == Board.FILM) FilmControls(run, art, lang, scrub, ::seek)
                            else ItemControls(run, art, lang, ::add)
                            BoardActions(run, lang, { move(current.edit(current.answer.dropLast(1))) },
                                { if (current === run) move(run.submit()) })
                        } else {
                            BoardReaction(run, lang) { if (current === run) move(run.advance()) }
                        }
                    }
                }
            }
            if (wide) Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                stage()
                panel(Modifier.weight(1f).fillMaxHeight())
            } else Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                stage()
                panel(Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}

@Composable
private fun BoardCue(run: BoardRun, art: SceneArt, lang: String, narrator: Narrator, speak: () -> Unit) {
    val game = run.game
    val step = run.step
    val actor = game.actors.getValue(step.speaker)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.background(TaleMint, CircleShape).padding(end = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Image(art.getValue(actor.image(run.pose)), null,
                Modifier.size(40.dp).clip(CircleShape).background(TaleYellow),
                contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
            Text(actor.name, Modifier.padding(start = 6.dp), color = TaleInk, fontWeight = FontWeight.ExtraBold)
        }
        Spacer(Modifier.weight(1f))
        val playing = narrator.speaking || narrator.preparing
        ReferenceIconButton(if (playing) "pause" else "headphones",
            stringResource(if (playing) R.string.listen_stop else R.string.listen_replay),
            { if (playing) narrator.stop() else speak() })
    }
    EnglishLine(step.cue, TaleBlue, 22.sp)
    narrator.error?.let { Caption(it) }
    if ((run.hit || run.hint) && lang != "en") Caption(step.cue.text[lang])
    if (run.hint) Caption(stringResource(R.string.gap_hint, step.hint[lang]))
}

@Composable
private fun BoardReaction(run: BoardRun, lang: String, advance: () -> Unit) {
    val colors = LocalTaleColors.current
    val game = run.game
    val result = requireNotNull(run.feedback)
    Column(Modifier.fillMaxWidth().background(if (run.hit) colors.tileGreen else colors.tileYellow,
        RoundedCornerShape(18.dp)).padding(14.dp).semantics(mergeDescendants = true) {
        liveRegion = LiveRegionMode.Polite
    }, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(result.message(lang), color = if (run.hit) TaleSuccess else TaleGold,
            fontFamily = TaleDisplay, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp,
            lineHeight = 25.sp, textAlign = TextAlign.Center)
        Caption(game.summary(run.answer, lang))
    }
    val button = if (!run.hit) R.string.board_edit else if (run.answered == 3) R.string.listen_finish else R.string.scene_continue
    ChunkyButton(stringResource(button), advance,
        Modifier.fillMaxWidth(), TaleBlue, TaleOnBlue)
}

internal val BoardRun.pose get() = if (editing) "neutral" else if (hit) "happy" else "surprised"

internal fun BoardRound.summary(answer: List<String>, lang: String): String {
    if (board == Board.FILM) {
        val n = answer.single().toInt()
        return "${ui.getValue("frame")[lang]} $n/${frames.size} · ${frames[n - 1].caption[lang]}"
    }
    if (answer.isEmpty()) return ui.getValue("empty")[lang]
    val arrow = if (lang == "ar" || lang == "ur" || lang == "fa") " ← " else " → "
    return ui.getValue("order")[lang] + " · " + answer.joinToString(arrow) { items.getValue(it).name[lang] }
}

@Composable
private fun Caption(text: String, announce: Boolean = false) {
    Text(text, Modifier.semantics { if (announce) liveRegion = LiveRegionMode.Polite },
        color = TaleMuted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
}

@Composable
private fun ItemControls(run: BoardRun, art: SceneArt, lang: String, add: (String) -> Unit) {
    val game = run.game
    val scale = LocalDensity.current.fontScale
    val columns = if (scale >= 1.8f) 1 else if (scale > 1.2f) 2 else game.items.size.coerceAtMost(4)
    TileBoard(columns, Modifier.fillMaxWidth(), 6.dp) {
        for ((id, item) in game.items) {
            val picked = game.board == Board.ROUTE && id in run.answer
            val enabled = !picked && run.answer.size < game.limit
            ChunkyBox(if (picked) TaleMint else TaleSurface, Modifier.heightIn(min = 56.dp)
                .semantics { if (picked) stateDescription = (run.answer.indexOf(id) + 1).toString() },
                shape = RoundedCornerShape(14.dp), border = if (picked) TaleBlue else TaleLine,
                onClick = { add(id) }, enabled = enabled) {
                Column(Modifier.fillMaxWidth().padding(3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(art.getValue(id), null, Modifier.size(46.dp))
                    Text(item.name[lang], color = TaleInk, fontSize = 14.sp, lineHeight = 18.sp,
                        fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun BoardActions(run: BoardRun, lang: String, undo: () -> Unit, submit: () -> Unit) {
    val enabled = run.answer.isNotEmpty()
    val film = run.game.board == Board.FILM
    TileBoard(if (film || LocalDensity.current.fontScale > 1.25f) 1 else 2, Modifier.fillMaxWidth(), 8.dp) {
        if (!film) ChunkyButton(stringResource(R.string.board_undo), undo, Modifier.fillMaxWidth(),
            TaleSurface, if (enabled) TaleInk else TaleMuted, enabled, TaleLine)
        ChunkyButton(run.game.ui.getValue("submit")[lang], submit, Modifier.fillMaxWidth(),
            if (enabled) TaleBlue else TaleLine, if (enabled) TaleOnBlue else TaleMuted, enabled)
    }
}

@Composable
private fun BoardRecap(run: BoardRun, padding: PaddingValues, lang: String, best: Int, close: () -> Unit, again: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(padding).background(TaleBackground).verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TalesMascot(if (run.stars == 3) MascotMood.Proud else MascotMood.Celebrate, Modifier.size(112.dp), animate = true)
        ResultStars(run.stars, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        Text(run.game.title[lang], fontFamily = TaleDisplay, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = TaleInk)
        Caption(stringResource(R.string.quiz_best, best, 3))
        Caption(stringResource(R.string.board_explain))
        run.history.forEachIndexed { i, attempt ->
            val cue = run.game.steps[i].cue
            ChunkyBox(TaleSurface, Modifier.fillMaxWidth(), border = TaleLine) {
                Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Caption(stringResource(if (attempt.misses == 0) R.string.board_first else R.string.board_fixed))
                    EnglishLine(cue, TaleSuccess, 19.sp)
                    if (lang != "en") Caption(cue.text[lang])
                    Caption(run.game.summary(attempt.answer, lang))
                }
            }
        }
        ChunkyButton(stringResource(R.string.scene_again), again, Modifier.fillMaxWidth(), TaleBlue, TaleOnBlue)
        ChunkyButton(stringResource(R.string.scene_done), close, Modifier.fillMaxWidth(), TaleSurface, TaleInk, border = TaleLine)
    }
}
