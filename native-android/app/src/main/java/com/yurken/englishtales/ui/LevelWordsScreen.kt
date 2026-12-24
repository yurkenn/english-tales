package com.yurken.englishtales.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yurken.englishtales.R
import com.yurken.englishtales.data.*
import java.text.NumberFormat

private val WordTheme.title: Int get() = when (this) {
    WordTheme.people -> R.string.word_theme_people
    WordTheme.home -> R.string.word_theme_home
    WordTheme.food -> R.string.word_theme_food
    WordTheme.clothes -> R.string.word_theme_clothes
    WordTheme.body -> R.string.word_theme_body
    WordTheme.school -> R.string.word_theme_school
    WordTheme.work -> R.string.word_theme_work
    WordTheme.town -> R.string.word_theme_town
    WordTheme.travel -> R.string.word_theme_travel
    WordTheme.nature -> R.string.word_theme_nature
    WordTheme.leisure -> R.string.word_theme_leisure
    WordTheme.actions -> R.string.word_theme_actions
    WordTheme.describing -> R.string.word_theme_describing
    WordTheme.things -> R.string.word_theme_things
    WordTheme.small -> R.string.word_theme_small
}

private val WordTheme.picture: String get() = when (this) {
    WordTheme.people -> "👋"; WordTheme.home -> "🏠"; WordTheme.food -> "🍎"; WordTheme.clothes -> "🧣"; WordTheme.body -> "👂"
    WordTheme.school -> "🎒"; WordTheme.work -> "🧰"; WordTheme.town -> "🏙️"; WordTheme.travel -> "🚆"; WordTheme.nature -> "🌳"
    WordTheme.leisure -> "🎲"; WordTheme.actions -> "🏃"; WordTheme.describing -> "🎨"; WordTheme.things -> "📦"; WordTheme.small -> "🔗"
}

@Composable
private fun WordSet.title() = stringResource(theme.title) + if (number > 0) " " + number.shown() else ""

@Composable
private fun Int.shown(): String = NumberFormat.getIntegerInstance(LocalConfiguration.current.locales[0]).format(this)

/** Saved to My Words, or already known from reading and practice. */
private fun LearningSnapshot.has(lemma: String) = "${Glossary.ID_PREFIX}$lemma" in savedWordIds ||
    LearningContent.wordByText[lemma]?.id?.let { it in savedWordIds } == true || wordStages[lemma] == WordStage.KNOWN

/** Opens the level words from My Words. */
@Composable
internal fun LevelWordsCard(snapshot: LearningSnapshot, open: () -> Unit) {
    val total = LearningContent.levelWords.sets.values.sumOf { sets -> sets.sumOf { it.words.size } }
    if (total == 0) return
    ChunkyBox(TaleSurface, Modifier.fillMaxWidth().testTag("level_words_card"), border = TaleLine, depth = 3.dp, onClick = open) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val large = LocalDensity.current.fontScale > 1.4f
            if (!large) Box(Modifier.size(40.dp).background(LocalTaleColors.current.tileGreen, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                ReferenceIcon("cards", TaleSuccess, Modifier.size(24.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.level_words), color = TaleInk, fontFamily = TaleDisplay, fontWeight = FontWeight.ExtraBold)
                Text(stringResource(R.string.level_words_benefit, total.shown()), style = MaterialTheme.typography.bodyMedium, color = TaleMuted)
            }
            if (!large) ReferenceIcon("next", TaleBlue, Modifier.size(18.dp))
        }
    }
}

/** The bundled words from A1 to B2 in small themed sets; a set goes to My Words, where the usual practice takes over. */
@Composable
internal fun LevelWordsScreen(snapshot: LearningSnapshot, onBack: () -> Unit, onAdd: (List<WordInfo>) -> Unit, onPractice: (List<String>) -> Unit) {
    val source = LearningContent.levelWords
    var level by rememberSaveable { mutableStateOf(snapshot.level.takeIf { it in source.sets } ?: "A1") }
    var opened by rememberSaveable { mutableIntStateOf(-1) }
    val sets = source.sets[level].orEmpty()
    val set = sets.getOrNull(opened)
    // Kept while a set is open, so coming back lands on the same place in the list.
    val list = rememberLazyListState()
    BackHandler(set != null) { opened = -1 }
    Column(Modifier.fillMaxSize().background(TaleBackground).statusBarsPadding().navigationBarsPadding().centeredWidth(ContentWidth)) {
        SimpleTopBar(if (set == null) stringResource(R.string.level_words) else "$level · ${set.title()}") { if (set == null) onBack() else opened = -1 }
        if (set != null) WordSetPage(set, snapshot, onAdd, onPractice)
        else {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp).fillMaxWidth().background(TaleLine.copy(alpha = .7f), RoundedCornerShape(16.dp))
                .padding(4.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                source.sets.keys.sorted().forEach { item ->
                    val chosen = item == level
                    Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(if (chosen) TaleSurface else Color.Transparent)
                        .selectable(chosen, role = Role.Tab) { if (!chosen) { level = item; list.requestScrollToItem(0) } }, contentAlignment = Alignment.Center) {
                        Text(item, fontFamily = TaleDisplay, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = if (chosen) TaleBlue else TaleMuted)
                    }
                }
            }
            LazyColumn(Modifier.weight(1f), list, PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    val words = sets.flatMap { it.words }
                    val done = words.count(snapshot::has)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.level_words_progress, done.shown(), words.size.shown()), fontWeight = FontWeight.Bold, color = TaleMuted)
                        ReferenceProgress(done / words.size.coerceAtLeast(1).toFloat(), Modifier.fillMaxWidth(), TaleGreen, height = 10.dp)
                    }
                }
                items(sets.size, key = { "$level-$it" }) { i -> WordSetRow(sets[i], snapshot) { opened = i } }
                item {
                    Text(englishText("Word levels: The CEFR-J Wordlist Version 1.5, compiled by Yukio Tono, Tokyo University of Foreign Studies."),
                        fontSize = 11.sp, lineHeight = 15.sp, color = TaleMuted)
                }
            }
        }
    }
}

@Composable
private fun WordSetRow(set: WordSet, snapshot: LearningSnapshot, open: () -> Unit) {
    val done = set.words.count(snapshot::has)
    ChunkyBox(TaleSurface, Modifier.fillMaxWidth().testTag("word_set"), RoundedCornerShape(18.dp), depth = 4.dp, border = TaleLine, onClick = open) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (LocalDensity.current.fontScale <= 1.4f) Box(Modifier.size(46.dp).background(LocalTaleColors.current.tileBlue, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                Text(set.theme.picture, Modifier.clearAndSetSemantics {}, fontSize = 24.sp)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(set.title(), fontFamily = TaleDisplay, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.ExtraBold)
                Text(englishText(set.words.take(3).joinToString(", ") + "…"), fontSize = 13.sp, color = TaleMuted)
                ReferenceProgress(done / set.words.size.toFloat(), Modifier.fillMaxWidth(), TaleGreen)
            }
            if (done == set.words.size) ReferenceIcon("check", TaleSuccess, Modifier.size(24.dp))
            else Text("${done.shown()}/${set.words.size.shown()}", fontWeight = FontWeight.ExtraBold, color = TaleMuted)
        }
    }
}

@Composable
private fun ColumnScope.WordSetPage(set: WordSet, snapshot: LearningSnapshot, onAdd: (List<WordInfo>) -> Unit, onPractice: (List<String>) -> Unit) {
    val words = remember(set) { set.words.mapNotNull(LearningContent.levelWords::word) }
    val narrator = rememberNarrator()
    val alerts = LocalTaleAlerts.current
    val context = LocalContext.current
    fun add(list: List<WordInfo>) {
        onAdd(list)
        list.singleOrNull()?.let { alerts.success(context.getString(R.string.alert_word_saved, it.word)) }
    }
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        narrator.error?.let { item { Text(it, color = TaleMuted, fontSize = 12.sp) } }
        items(words, key = { it.id }) { word ->
            val saved = word.id in snapshot.savedWordIds
            ChunkyBox(TaleSurface, Modifier.fillMaxWidth(), RoundedCornerShape(18.dp), depth = 4.dp, border = TaleLine) {
                Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ChunkyBox(TaleBlue, Modifier.size(48.dp).contentLabel(stringResource(R.string.kelimesini_dinle, word.word)), RoundedCornerShape(14.dp), depth = 3.dp,
                        contentAlignment = Alignment.Center, onClick = { narrator.speak(word.word) }) { ReferenceIcon("volume", TaleOnBlue, Modifier.size(22.dp)) }
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(englishText(word.word), fontFamily = TaleDisplay, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
                        Text(word.translation, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TaleMuted)
                        Text(englishText(word.example), fontSize = 14.sp, lineHeight = 19.sp, color = TaleInk)
                        if (saved) MasteryBar(snapshot, word)
                    }
                    if (saved) Box(Modifier.size(48.dp).contentLabel(stringResource(R.string.level_words_added, word.word)), contentAlignment = Alignment.Center) {
                        ReferenceIcon("check", TaleSuccess, Modifier.size(26.dp))
                    } else ChunkyBox(TaleSurface, Modifier.size(48.dp).contentLabel(stringResource(R.string.level_words_add, word.word)), RoundedCornerShape(14.dp), depth = 3.dp,
                        border = TaleLine, contentAlignment = Alignment.Center, onClick = { add(listOf(word)) }) { ReferenceIcon("bookmark", TaleBlue, Modifier.size(22.dp)) }
                }
            }
        }
    }
    val missing = words.filter { it.id !in snapshot.savedWordIds }
    // Practice runs five words at a time; the least settled ones come first.
    val batch = words.filter { snapshot.wordStates[it.id] != "known" }.ifEmpty { words }.sortedBy { snapshot.wordStability[it.id] ?: 0.0 }.take(5).map { it.id }
    if (missing.isNotEmpty()) ChunkyButton(stringResource(R.string.level_words_add_all), { add(missing) }, Modifier.fillMaxWidth().padding(14.dp))
    else if (batch.isNotEmpty()) ChunkyButton(stringResource(R.string.level_words_practice, batch.size), { onPractice(batch) }, Modifier.fillMaxWidth().padding(14.dp),
        color = TalePurple, onColor = TaleOnPurple)
}
