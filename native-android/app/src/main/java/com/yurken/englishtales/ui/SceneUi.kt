package com.yurken.englishtales.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.*
import com.yurken.englishtales.AppLanguage
import com.yurken.englishtales.R
import com.yurken.englishtales.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun sceneLanguage() = AppLanguage.languageCode(LocalConfiguration.current.locales[0])

private val english = SpanStyle(localeList = LocaleList("en-US"))
internal fun englishText(text: String, highlights: List<String> = emptyList(), color: Color = Color.Unspecified) =
    buildAnnotatedString {
        withStyle(english) { append(text) }
        for (word in highlights) {
            Regex("\\b${Regex.escape(word)}\\b").findAll(text).forEach {
                addStyle(SpanStyle(color = color, textDecoration = TextDecoration.Underline,
                    fontWeight = FontWeight.ExtraBold), it.range.first, it.range.last + 1)
            }
        }
    }

@Composable
internal fun SceneCards(owner: String, open: (String) -> Unit, first: (@Composable () -> Unit)? = null) {
    val context = LocalContext.current
    val results = remember(owner) { SceneResults(context, owner) }
    val language = sceneLanguage()
    val cards by produceState<List<Pair<SceneContent, SceneArt>>>(emptyList()) {
        value = withContext(Dispatchers.IO) {
            with(context.assets) {
                val episodes = list("scenes").orEmpty().sorted().filter { "episode.json" in list("scenes/$it").orEmpty() }
                    .map { sceneEpisode(it) }.sortedBy { it.order }.map { episode ->
                        episode to sceneArt(episode, thumbnail = true)
                    }
                episodes + list("boards").orEmpty().map { boardRound(it) }.sortedBy { it.level }.map {
                    it to boardArt(it, thumbnail = true)
                }
            }
        }
    }
    Text(stringResource(R.string.board_group), Modifier.padding(horizontal = 16.dp).semantics { heading() },
        fontFamily = TaleDisplay, color = TaleInk, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
    // Hold the row's height while the cards load, so the page below does not jump.
    // Every card takes the height of the tallest one, so the row reads as one set.
    Row(Modifier.fillMaxWidth().heightIn(min = 152.dp).horizontalScroll(rememberScrollState()).padding(16.dp, 10.dp)
        .height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        first?.invoke()
        for ((game, art) in cards) {
            val board = game is BoardRound
            val best = remember(game, owner) { results.best(game) }
            val resume = remember(game, owner) {
                when (game) {
                    is SceneEpisode -> results.resume(game) != null
                    is BoardRound -> results.resume(game) != null
                }
            }
            GameTile(TalePurple, TaleOnPurple, if (board) stringResource(R.string.board_badge) else stringResource(R.string.scene_story),
                game.title[language], if (resume) game.level + " · " + stringResource(R.string.scene_continue) else game.level, best,
                { open(if (board) BOARD_PREFIX + game.id else game.id) }) {
                if (game is SceneEpisode) {
                    if (game.video != null) VideoStill(art.getValue(game.video.cover), Modifier.fillMaxSize())
                    else SceneStage(game.nodes.getValue(game.start), art, Modifier.fillMaxSize())
                }
                if (game is BoardRound) {
                    val preview = BoardRun(game).edit(game.steps.first().accepted.first())
                    BoardStage(preview, art, Modifier.fillMaxWidth().aspectRatio(4f / 3), true)
                }
            }
        }
    }
    Spacer(Modifier.height(6.dp))
}

/** The home page's scene of the day: an unfinished animated story first, the same one all day. */
@Composable
internal fun TodaysScene(owner: String, open: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val results = remember(owner) { SceneResults(context, owner) }
    val language = sceneLanguage()
    val today = remember { System.currentTimeMillis().let { (it + java.util.TimeZone.getDefault().getOffset(it)) / 86_400_000L } }
    val pick by produceState<Pair<SceneEpisode, SceneArt>?>(null, owner) {
        value = withContext(Dispatchers.IO) {
            with(context.assets) {
                val episodes = list("scenes").orEmpty().sorted().filter { "episode.json" in list("scenes/$it").orEmpty() }
                    .map { sceneEpisode(it) }.sortedBy { it.order }
                val fresh = episodes.filter { (results.best(it) ?: 0) < 3 }.ifEmpty { episodes }
                fresh.getOrNull(Math.floorMod(today, fresh.size.coerceAtLeast(1).toLong()).toInt())?.let { it to sceneArt(it, thumbnail = true) }
            }
        }
    }
    val (episode, art) = pick ?: return
    val best = remember(episode, owner) { results.best(episode) }
    val resume = remember(episode, owner) { results.resume(episode) != null }
    GameTile(TalePurple, TaleOnPurple, stringResource(R.string.today_scene), episode.title[language],
        if (resume) episode.level + " · " + stringResource(R.string.scene_continue) else episode.level + " · " + stringResource(R.string.scene_story),
        best, { open(episode.id) }, modifier.fillMaxWidth().height(IntrinsicSize.Max)) {
        if (episode.video != null) VideoStill(art.getValue(episode.video.cover), Modifier.fillMaxSize())
        else SceneStage(episode.nodes.getValue(episode.start), art, Modifier.fillMaxSize())
    }
}

/** One card of the animated games row: the same width, picture box and text order for every game. Put it in a row of [IntrinsicSize.Max] height. */
@Composable
internal fun GameTile(color: Color, onColor: Color, badge: String, title: String, line: String, best: Int?, open: () -> Unit,
    modifier: Modifier = Modifier.width(268.dp).fillMaxHeight(), picture: @Composable BoxScope.() -> Unit) {
    val score = stringResource(R.string.quiz_best, best ?: 0, 3)
    ChunkyBox(color, modifier.testTag("game_tile").semantics { stateDescription = score }, onClick = open) {
        Row(Modifier.fillMaxSize().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(badge, color = onColor.copy(alpha = .85f), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(title, fontFamily = TaleDisplay, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.ExtraBold, color = onColor)
                Text(line, color = onColor, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 18.sp)
                Spacer(Modifier.weight(1f))
                Row { repeat(3) { i -> ReferenceIcon("star", if (i < (best ?: 0)) TaleYellow else onColor.copy(alpha = .5f), Modifier.size(20.dp)) } }
            }
            // Every picture sits in the same rounded frame, whatever its own shape.
            if (LocalDensity.current.fontScale < 1.5f) Box(Modifier.size(100.dp, 124.dp).clip(RoundedCornerShape(16.dp))
                .background(onColor.copy(alpha = .16f)), contentAlignment = Alignment.Center, content = picture)
        }
    }
}

@Composable
internal fun SceneHeader(answered: Int, total: Int, sound: Boolean, close: () -> Unit,
    toggleSound: () -> Unit, actionLabel: String, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(TaleSurface).padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ReferenceIconButton("close", stringResource(R.string.alistirmadan_cik), close, TaleMuted)
        Box(Modifier.weight(1f)) { QuizProgress(answered.toFloat() / total) }
        Text(stringResource(R.string.quest_progress, answered, total),
            color = TaleMuted, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.ExtraBold)
        SceneSound(sound, toggleSound)
        ReferenceIconButton("refresh", actionLabel, action)
    }
}

@Composable
private fun SceneSound(sound: Boolean, toggle: () -> Unit) {
    Box {
        ReferenceIconButton("volume", stringResource(if (sound) R.string.scene_mute else R.string.scene_unmute),
            toggle, if (sound) TaleBlue else TaleMuted)
        if (!sound) ReferenceIcon("close", TaleError, Modifier.align(Alignment.BottomEnd).padding(6.dp).size(14.dp))
    }
}

@Composable
internal fun ScenePresentation(run: SceneRun, node: SceneNode, art: SceneArt, padding: PaddingValues,
    still: Boolean = true, running: Boolean = false, elapsed: Long = 0L, speaking: Boolean = false,
    video: SceneVideoPlayer? = null, paused: Boolean = false, sound: Boolean = false, close: () -> Unit = {}, toggleSound: () -> Unit = {},
    replay: () -> Unit = {}, pause: () -> Unit = {}, advance: () -> Unit = {}, choose: (String) -> Unit = {}) {
    val choice = node.choices.isNotEmpty()
    val language = sceneLanguage()
    val large = LocalDensity.current.fontScale >= 1.5f
    Column(Modifier.fillMaxSize().padding(padding).background(TaleSurface)) {
        SceneHeader(run.answered, run.episode.questions.size, sound, close, toggleSound,
            stringResource(R.string.scene_replay), replay)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val landscape = maxWidth > maxHeight && maxWidth >= 520.dp
            // Show as much of the 4:5 video as the three answers leave room for.
            val height = if (video != null) minOf(maxWidth * 1.25f, maxOf(maxHeight * .38f, maxHeight - (if (large) 520.dp else 380.dp)))
            else minOf(maxWidth * (if (choice) 0.75f else 1.05f),
                maxHeight * (if (large) 0.29f else if (choice) 0.44f else 0.58f))
            val stage: @Composable (Modifier) -> Unit = { modifier ->
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    if (video != null) VideoStage(video, node, art, modifier)
                    else SceneStage(node, art, modifier, still || choice, running && !choice, elapsed, speaking)
                }
            }
            val panel: @Composable (Modifier) -> Unit = { modifier ->
                val scroll = key(run.seed, node.id) { rememberScrollState() }
                Column(modifier.background(if (choice) TaleBackground else TaleSurface)
                    .verticalScroll(scroll).padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)) {
                    key(run.seed, node.id) {
                        if (choice) SceneQuestion(run, node, language, choose)
                        else SceneCaption(node, language, paused, pause, advance)
                    }
                }
            }
            if (landscape) {
                Row(Modifier.fillMaxSize()) {
                    stage(Modifier.weight(0.9f).fillMaxHeight())
                    panel(Modifier.weight(1.1f).fillMaxHeight())
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    stage(Modifier.fillMaxWidth().height(height))
                    panel(Modifier.fillMaxWidth().weight(1f))
                }
            }
        }
    }
}

@Composable
private fun SceneQuestion(run: SceneRun, node: SceneNode, language: String, choose: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    val retry = run.tried.isNotEmpty()
    val you = stringResource(R.string.scene_you)
    val prompt = node.line.text[language]
    Box {
        Spacer(Modifier.size(1.dp).contentLabel(you).semantics { traversalIndex = -1f })
        Text(if (language == "en") englishText(prompt) else AnnotatedString(prompt),
            Modifier.fillMaxWidth(), fontFamily = TaleDisplay, fontSize = 23.sp, lineHeight = 28.sp,
            color = TaleInk, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
    }
    SceneDescription(node, language)
    Text(requireNotNull(node.goal)[language], Modifier.fillMaxWidth().focusRequester(focus).focusable().semantics {
        traversalIndex = 2f
        if (retry) liveRegion = LiveRegionMode.Polite
    }, style = MaterialTheme.typography.bodyLarge, color = TaleMuted, textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
    LaunchedEffect(retry) { if (retry) focus.requestFocus() }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        run.options.forEachIndexed { i, option ->
            val tried = option.id in run.tried
            AnswerOption(option.line.text["en"], tried, if (tried) OptionState.Wrong else OptionState.Idle,
                !tried, { choose(option.id) }, Modifier.semantics { traversalIndex = 3f + i },
                role = Role.Button, english = true)
        }
    }
}

@Composable
private fun SceneDescription(node: SceneNode, language: String) {
    // The picture is physically above the speaker. Announce it after the spoken line.
    Spacer(Modifier.size(1.dp).contentLabel(node.description[language]).semantics { traversalIndex = 1f })
}

@Composable
private fun SceneCaption(node: SceneNode, language: String, paused: Boolean, pause: () -> Unit, advance: () -> Unit) {
    val correct = node.feedback == "correct"
    val retry = node.feedback == "retry"
    val accent = when {
        retry || node.mistake -> TaleError
        correct || node.video != null -> TaleSuccess
        else -> TaleBlue
    }
    val colors = LocalTaleColors.current
    val verdict = stringResource(if (correct) R.string.feedback_correct_title else R.string.feedback_wrong_title)
    if (node.speaker.isNotEmpty()) Row(Modifier.background(if (retry) colors.wrongAnswerFill() else TaleMint, RoundedCornerShape(18.dp))
        .padding(horizontal = 14.dp, vertical = 5.dp).semantics(mergeDescendants = true) {
            traversalIndex = -1f
            if (correct || retry) stateDescription = verdict
        },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (correct || retry) ReferenceIcon(if (correct) "check" else "close", accent,
            Modifier.size(18.dp))
        Text(node.actor?.name ?: stringResource(R.string.scene_you), fontWeight = FontWeight.ExtraBold, color = TaleBlue)
    }
    EnglishLine(node.line, accent, 27.sp)
    SceneDescription(node, language)
    if (language != "en") Text(node.line.text[language], style = MaterialTheme.typography.titleMedium,
        color = TaleMuted, textAlign = TextAlign.Center, modifier = Modifier.semantics { traversalIndex = 2f })
    node.hint?.let {
        Text(it[language], color = TaleInk, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    }
    Row(Modifier.fillMaxWidth().semantics { traversalIndex = 3f; isTraversalGroup = true },
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        ChunkyBox(TaleMint, Modifier.size(52.dp, 56.dp).contentLabel(
            stringResource(if (paused) R.string.scene_resume else R.string.scene_pause)),
            shape = RoundedCornerShape(16.dp), contentAlignment = Alignment.Center, onClick = pause) {
            ReferenceIcon(if (paused) "play_arrow" else "pause")
        }
        ChunkyButton(stringResource(if (paused) R.string.scene_resume else if (retry) R.string.tekrar_dene else R.string.scene_continue),
            if (paused) pause else advance, Modifier.weight(1f), TaleBlue, TaleOnBlue)
    }
}

@Composable
internal fun EnglishLine(line: SceneLine, accent: Color, size: TextUnit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Text(englishText(line.text["en"], line.highlight, accent), Modifier.fillMaxWidth(),
            fontFamily = TaleDisplay, fontWeight = FontWeight.ExtraBold, fontSize = size, lineHeight = size * 1.2f,
            color = TaleInk, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun SceneResult(run: SceneRun, art: SceneArt, padding: PaddingValues, done: () -> Unit, again: () -> Unit) {
    val language = sceneLanguage()
    Box(Modifier.fillMaxSize().padding(padding).background(TaleBackground)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)) {
            TalesMascot(if (run.stars == 3) MascotMood.Proud else MascotMood.Celebrate, Modifier.size(112.dp), animate = true)
            ResultStars(run.stars, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            Text(run.episode.title[language], fontFamily = TaleDisplay, fontSize = 26.sp, lineHeight = 30.sp,
                fontWeight = FontWeight.ExtraBold, color = TaleInk, textAlign = TextAlign.Center)
            for (question in run.episode.questions) {
                val command = question.choices.single { it.correct }
                val picture = run.episode.nodes.getValue(command.next)
                ChunkyBox(TaleSurface, Modifier.fillMaxWidth(), border = TaleLine) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        val still = question.video as? VideoFrame.Still
                        if (still != null) VideoStill(art.getValue(still.file), Modifier.size(64.dp, 80.dp).clip(RoundedCornerShape(12.dp)), question.description[language])
                        else Canvas(Modifier.size(64.dp, 80.dp).contentLabel(picture.description[language])) {
                            drawProps(picture, art, size.width * 0.74f, size.height * 0.96f, Int.MAX_VALUE)
                        }
                        Column(Modifier.weight(1f).padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            EnglishLine(command.line, TaleSuccess, 19.sp)
                            if (language != "en") Text(command.line.text[language], color = TaleMuted, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
            ChunkyButton(stringResource(R.string.scene_again), again, Modifier.fillMaxWidth(), TaleBlue, TaleOnBlue)
            ChunkyButton(stringResource(R.string.scene_done), done, Modifier.fillMaxWidth(), TaleSurface, TaleInk, border = TaleLine)
        }
        ConfettiBurst(Modifier.fillMaxSize(), run.seed)
    }
}
