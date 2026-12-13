package com.yurken.englishtales.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.yurken.englishtales.R
import com.yurken.englishtales.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

@Composable
private fun MemoryPage(scroll: ScrollState = rememberScrollState(), content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(TaleBackground).safeDrawingPadding().centeredWidth(ContentWidth)
        .verticalScroll(scroll).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        CompositionLocalProvider(LocalContentColor provides TaleInk) { content() }
    }
}

@Composable
internal fun CheckScreen(book: MemoryBook, catalog: MemoryCatalog, questions: List<MemoryQuestion>?,
    now: Long, access: MemoryAccess, actions: MemoryActions) {
    val latest = book.history.firstOrNull()
    MemoryPage {
        MemoryHeading(false, access == MemoryAccess.Sample, actions.back)
        when {
            access == MemoryAccess.Plans -> Unit
            access == MemoryAccess.Waiting || questions == null -> TaleLoading()
            !book.due(now) -> Unit
            questions.isEmpty() -> MemoryNote(R.string.memory_need, false, actions)
            else -> {
                TalesMascot(MascotMood.Thinking, Modifier.align(Alignment.CenterHorizontally).size(96.dp))
                Text(stringResource(R.string.memory_check_benefit))
                ChunkyButton(stringResource(R.string.memory_start), {
                    val start = System.currentTimeMillis()
                    val language = SupportLanguage.code
                    actions.edit { it.start(start, language, access == MemoryAccess.Sample, questions) }
                }, Modifier.fillMaxWidth().testTag("check_start"))
            }
        }
        if (latest != null) {
            TalesMascot(MascotMood.Proud, Modifier.size(72.dp))
            ResultDetails(latest, book.history.getOrNull(1), catalog, actions)
        }
        if (latest != null && !book.due(now)) {
            Text(stringResource(R.string.memory_due, localDate(latest.at + WEEK_MS)), color = TaleMuted,
                modifier = Modifier.testTag("check_due"))
        }
        if (access == MemoryAccess.Plans) MemoryNote(R.string.memory_check_benefit, true, actions)
        book.history.drop(1).forEachIndexed { i, result ->
            var expanded by rememberSaveable(result.at) { mutableStateOf(false) }
            ChunkyButton(localDate(result.at), { expanded = !expanded },
                Modifier.fillMaxWidth().testTag("check_history_$i"), TaleSurface, TaleInk, border = TaleLine)
            if (expanded) ResultDetails(result, book.history.getOrNull(i + 2), catalog, actions)
        }
    }
}

@Composable
private fun ResultDetails(result: MemoryResult, previous: MemoryResult?, catalog: MemoryCatalog, actions: MemoryActions) {
    Text(stringResource(R.string.memory_remembered, result.answers.count { it.right }, result.answers.size),
        Modifier.semantics { heading() }.testTag("check_result"), fontFamily = TaleDisplay,
        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
    Text(localDate(result.at), color = TaleMuted)
    result.compare(previous)?.let {
        Text(stringResource(R.string.memory_compare, it.common, it.before, it.now),
            Modifier.testTag("check_compare").background(LocalTaleColors.current.tileGreen, RoundedCornerShape(16.dp)).padding(14.dp))
    }
    result.answers.sortedBy { it.right }.forEach { answer ->
        ChunkyBox(TaleSurface, Modifier.fillMaxWidth(), border = TaleLine, depth = 3.dp) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ReferenceIcon(if (answer.right) "check" else "read", if (answer.right) TaleSuccess else TalePurple,
                        Modifier.size(24.dp).contentLabel(stringResource(if (answer.right) R.string.feedback_correct_title else R.string.tekrar_et)))
                    Column(Modifier.weight(1f)) {
                        Text(englishText(answer.word), fontFamily = TaleDisplay, fontWeight = FontWeight.ExtraBold)
                        Text(answer.meaning, color = TaleMuted)
                    }
                }
                if (!answer.right) catalog.source(answer)?.let { scene ->
                    ChunkyButton(stringResource(R.string.memory_see), { actions.read(scene.story, scene.line.id) },
                        Modifier.fillMaxWidth().testTag("check_see"), TaleBlue, TaleOnBlue)
                }
            }
        }
    }
}

@Composable
internal fun MemoryRound(run: CheckRun, actions: MemoryActions, narrator: Narrator = rememberNarrator()) {
    key(run.start, run.index) {
        val q = run.question
        val checked = run.checked
        // The frozen gap is always playable, even if a recording disappeared after a restart.
        var listening by remember { mutableStateOf(checked?.audio ?: if (q.listen == null) false else null) }
        LaunchedEffect(Unit) {
            if (listening == null) {
                listening = withTimeoutOrNull(2000) {
                    snapshotFlow { narrator.available(listOf(q.word)) }.first { it != null }
                } == true
                if (listening == true) narrator.speak(q.word)
            }
        }
        DisposableEffect(narrator) { onDispose { narrator.stop() } }
        if (listening == null) MemoryLoading()
        else MemoryQuestionPage(run, actions, narrator, listening == true)
    }
}

@Composable
private fun MemoryQuestionPage(run: CheckRun, actions: MemoryActions, narrator: Narrator, listening: Boolean) {
    val q = run.question
    val checked = run.checked
    val prompt = q.prompt
    val audio = checked?.audio ?: (listening && narrator.error == null)
    var pick by rememberSaveable(audio) { mutableStateOf<Int?>(null) }
    val selected = checked?.index ?: pick
    val answer = q.correct(audio)
    val correct = selected == answer
    val scroll = rememberScrollState()
    QuizScroll(scroll, run.index, checked != null)
    MemoryPage(scroll) {
        MemoryHeading(false, run.sample, actions.back)
        Text(stringResource(R.string.listen_progress, run.index + 1, run.questions.size),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = TaleMuted)
        QuizProgress(run.index.toFloat() / run.questions.size)
        Text(stringResource(if (audio) R.string.listen_instruction else R.string.gap_instruction),
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if (audio) {
            val playing = narrator.speaking || narrator.preparing
            NarrationPlayButton(narrator, stringResource(if (playing) R.string.listen_stop else R.string.listen_replay)) {
                if (playing) narrator.stop() else narrator.speak(q.word)
            }
        }
        if (!audio || checked != null) {
            Text(englishText(if (checked == null) prompt.masked else prompt.sentence),
                Modifier.fillMaxWidth().background(TalePanel, RoundedCornerShape(16.dp)).padding(16.dp),
                style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr))
            if (!audio) Text(stringResource(R.string.gap_hint, prompt.translation), color = TaleBlue)
        }
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            q.options(audio).forEachIndexed { i, option ->
                AnswerOption(option, selected == i, optionState(selected == i, checked != null, answer == i),
                    checked == null, { pick = i }, Modifier.testTag("check_option_$i"), english = !audio)
            }
        }
        AnswerFeedback(checked != null, correct, when {
            audio && correct -> stringResource(R.string.listen_correct, englishArgument(q.word))
            audio -> stringResource(R.string.listen_incorrect, englishArgument(q.word), prompt.translation)
            correct -> stringResource(R.string.gap_correct)
            else -> stringResource(R.string.gap_incorrect, englishArgument(prompt.answer))
        })
        QuizCheckButton(selected != null, checked != null, correct, run.index == run.questions.lastIndex, {
            narrator.stop()
            if (checked != null) actions.edit { it.next(run.index, System.currentTimeMillis()) }
            else if (selected != null) actions.edit { it.answer(run.index, Attempt(selected, audio)) }
        }, QuizButtonLabels(R.string.listen_check, R.string.listen_next, R.string.listen_finish))
    }
}
