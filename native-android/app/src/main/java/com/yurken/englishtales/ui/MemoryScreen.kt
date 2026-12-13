package com.yurken.englishtales.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.yurken.englishtales.R
import com.yurken.englishtales.data.*
import com.yurken.englishtales.monetization.MonetizationUi
import com.yurken.englishtales.monetization.MonetizationViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal data class MemoryActions(
    val back: () -> Unit = {},
    val browse: () -> Unit = {},
    val plans: () -> Unit = {},
    val read: (Story, String?) -> Unit = { _, _ -> },
    val edit: ((MemoryBook) -> MemoryBook) -> Unit = {},
)

@Composable
internal fun MemoryCard(trail: Boolean, modifier: Modifier, open: () -> Unit) {
    ChunkyBox(TaleSurface, modifier.fillMaxWidth().testTag(if (trail) "trail_card" else "check_card"),
        border = TaleLine, depth = 3.dp, onClick = open) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val large = LocalDensity.current.fontScale > 1.4f
            if (!large) Box(Modifier.size(40.dp).background(LocalTaleColors.current.tilePurple, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center) {
                ReferenceIcon(if (trail) "read" else "clock", TalePurple, Modifier.size(24.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(if (trail) R.string.memory_trail else R.string.memory_check),
                    color = TaleInk, fontFamily = TaleDisplay, fontWeight = FontWeight.ExtraBold)
                Text(stringResource(if (trail) R.string.memory_trail_benefit else R.string.memory_check_benefit),
                    style = MaterialTheme.typography.bodyMedium, color = TaleMuted)
            }
            if (!large) ReferenceIcon("next", TaleBlue, Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun MemoryScreen(trail: Boolean, snapshot: LearningSnapshot, scope: Long, model: LearningViewModel,
    billing: MonetizationViewModel, ui: MonetizationUi, onBack: () -> Unit, onBrowse: () -> Unit,
    onPlans: () -> Unit, onRead: (Story, String?) -> Unit) {
    val owner = snapshot.ownerId
    val visit = remember(owner, scope, trail) { Any() }
    val state by model.memory.collectAsState()
    LaunchedEffect(visit) { model.loadMemory(owner, visit, trail) }
    val data = state?.takeIf { it.visit === visit && it.book.owner == owner }
    if (data == null) { MemoryLoading(); return }
    val book = data.book
    if (data.failed) {
        EnergyPage(onBack) {
            Text(stringResource(R.string.account_message_action_failed))
            ChunkyButton(stringResource(R.string.yeniden_dene), { model.loadMemory(owner, visit, trail) })
        }
        return
    }
    val used = if (trail) book.sampledTrail else book.sampledCheck
    // Re-evaluate expiry while this page is open, and again on the tap that creates a list/run.
    val now = produceState(System.currentTimeMillis(), ui) {
        while (true) { value = System.currentTimeMillis(); delay(30_000) }
    }.value
    fun currentAccess(): MemoryAccess {
        val value = billing.accessFor(owner, scope, used)
        return if (trail) value else book.checkAccess(value)
    }
    val access = currentAccess()
    val actions = MemoryActions(onBack, onBrowse, onPlans, onRead) { edit ->
        if ((access == MemoryAccess.Sample || access == MemoryAccess.Open) && currentAccess() == access)
            model.editMemory(book, scope, edit)
    }
    if (!trail && book.run != null) {
        MemoryRound(book.run, actions)
        return
    }
    val stories = LearningContent.stories
    val words = LearningContent.words
    val glossary = LearningContent.glossary
    key(glossary) {
        val catalog by produceState<MemoryCatalog?>(null, visit) {
            value = model.memoryCatalog.get(owner, stories, words, glossary)
        }
        val index = catalog
        if (index == null) MemoryLoading()
        else {
            val selection = remember(index, snapshot, data.met) { MemorySelection(index, snapshot, data.met) }
            if (trail) TrailScreen(book, selection, access, actions)
            else {
                val ready = book.due(now) && access in listOf(MemoryAccess.Sample, MemoryAccess.Open)
                key(selection, book, ready) {
                    val questions by produceState<List<MemoryQuestion>?>(null, now / 60_000) {
                        value = if (ready) withContext(Dispatchers.Default) { selection.questions(now, book) } else emptyList()
                    }
                    CheckScreen(book, index, questions, now, access, actions)
                }
            }
        }
    }
}

@Composable
internal fun MemoryLoading() {
    Box(Modifier.fillMaxSize().background(TaleBackground), contentAlignment = Alignment.Center) { TaleLoading() }
}

@Composable
internal fun MemoryHeading(trail: Boolean, sample: Boolean, back: () -> Unit) {
    val large = LocalDensity.current.fontScale > 1.4f
    @Composable fun title(modifier: Modifier) {
        Text(stringResource(if (trail) R.string.memory_trail else R.string.memory_check),
            modifier.semantics { heading() }, fontFamily = TaleDisplay,
            style = if (large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
            color = TaleInk, fontWeight = FontWeight.ExtraBold)
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        ReferenceIconButton("back", stringResource(R.string.geri), back)
        if (!large) title(Modifier.weight(1f))
    }
    if (large) title(Modifier.fillMaxWidth())
    if (sample) Text(stringResource(if (trail) R.string.memory_trail_sample else R.string.memory_check_sample),
        Modifier.background(LocalTaleColors.current.tilePurple, RoundedCornerShape(14.dp)).padding(12.dp),
        color = TaleInk, fontWeight = FontWeight.Bold)
}

@Composable
internal fun MemoryNote(message: Int, plans: Boolean, actions: MemoryActions) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        TalesMascot(if (plans) MascotMood.Proud else MascotMood.Support, Modifier.size(112.dp))
        Text(stringResource(message), color = TaleInk, textAlign = TextAlign.Center)
        ChunkyButton(stringResource(if (plans) R.string.p_plans else R.string.empty_browse_stories),
            if (plans) actions.plans else actions.browse, Modifier.fillMaxWidth().testTag(if (plans) "memory_plans" else "memory_browse"),
            TaleBlue, TaleOnBlue)
    }
}

@Composable
internal fun TrailScreen(book: MemoryBook, selection: MemorySelection, access: MemoryAccess, actions: MemoryActions) {
    val trail = book.trail
    var picking by rememberSaveable(trail) { mutableStateOf(false) }
    val rows = remember(selection, trail) { trail?.let(selection::current).orEmpty() }
    val plans = access == MemoryAccess.Plans
    val picker = !plans && (rows.isEmpty() || picking)
    val back = { if (picking) picking = false else actions.back() }
    BackHandler(picking) { picking = false }
    var picked by rememberSaveable(trail) { mutableStateOf(emptyList<String>()) }
    val choices = selection.choices
    val live = picked.filter { id -> choices.any { it.id == id } }
    val suggestions = live.isEmpty()
    key(picker, trail) {
        LazyColumn(Modifier.fillMaxSize().background(TaleBackground).safeDrawingPadding().centeredWidth(ContentWidth),
            contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                MemoryHeading(true, if (picker) access == MemoryAccess.Sample else trail?.sample == true, back)
            }
            when {
                access == MemoryAccess.Waiting && rows.isEmpty() -> item { TaleLoading() }
                picker && choices.isEmpty() -> item { MemoryNote(R.string.memory_none, false, actions) }
                picker -> {
                    item {
                        Text(stringResource(R.string.memory_pick), color = TaleInk)
                        if (suggestions) Text(stringResource(R.string.memory_suggested),
                            Modifier.padding(top = 12.dp), color = TalePurple, fontWeight = FontWeight.Bold)
                        Text(englishText(choices.filter { it.id in live.ifEmpty { selection.suggested } }
                            .joinToString(" · ") { it.word }), Modifier.padding(vertical = 10.dp).semantics {
                            liveRegion = LiveRegionMode.Polite
                        }, color = TaleInk, style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Ltr))
                        ChunkyButton(stringResource(R.string.memory_make), {
                            selection.build(live, trail, access == MemoryAccess.Sample)?.let { list ->
                                actions.edit { it.list(list) }
                                picking = false
                            }
                        }, Modifier.fillMaxWidth().testTag("trail_make"))
                    }
                    items(choices, key = { it.id }) { word ->
                        val selected = word.id in live
                        val enabled = selected || live.size < 5
                        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
                            .background(if (selected) LocalTaleColors.current.tileGreen else TaleSurface, RoundedCornerShape(16.dp))
                            .toggleable(selected, enabled, Role.Checkbox) { picked = if (it) live + word.id else live - word.id }
                            .padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Checkbox(selected, null, enabled = enabled)
                            Column(Modifier.weight(1f)) {
                                Text(englishText(word.word), fontWeight = FontWeight.ExtraBold, color = if (enabled) TaleInk else TaleMuted)
                                Text(word.translation, color = TaleMuted)
                            }
                        }
                    }
                }
                else -> {
                    items(rows, key = { it.scene.story.id }) { row ->
                        val done = trail?.stories?.any { it.id == row.scene.story.id && it.done } == true
                        TrailStoryCard(row.scene, done) { actions.read(row.scene.story, null) }
                    }
                    if (plans) item { MemoryNote(R.string.memory_trail_benefit, true, actions) }
                    else if (access != MemoryAccess.Waiting) item {
                        ChunkyButton(stringResource(R.string.memory_next), { picking = true },
                            Modifier.fillMaxWidth().testTag("trail_next"), TaleBlue, TaleOnBlue)
                    }
                }
            }
        }
    }
}

@Composable
private fun TrailStoryCard(scene: Scene, done: Boolean, read: () -> Unit) {
    val story = scene.story
    ChunkyBox(TaleSurface, Modifier.fillMaxWidth().testTag("trail_story"), border = TaleLine, onClick = read) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                val large = LocalDensity.current.fontScale > 1.4f
                if (!large) BookCover(story, Modifier.size(48.dp, 70.dp))
                Column(Modifier.weight(1f)) {
                    Text(englishText(story.title), fontFamily = TaleDisplay, color = TaleInk,
                        fontWeight = FontWeight.ExtraBold, style = (if (large) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge)
                            .copy(textDirection = TextDirection.Ltr))
                    Text(story.level, color = TaleMuted)
                    if (done) Text(stringResource(R.string.okuma_tamamlandi), color = TaleSuccess, fontWeight = FontWeight.Bold)
                }
                if (!large) ReferenceIcon(if (done) "check" else "next", if (done) TaleSuccess else TaleBlue, Modifier.size(22.dp))
            }
            val ink = TalePurple
            Text(buildAnnotatedString {
                append(englishText(scene.line.english))
                addStyle(SpanStyle(color = ink, fontWeight = FontWeight.ExtraBold,
                    textDecoration = TextDecoration.Underline), scene.hit.start, scene.hit.end)
            }, color = TaleInk, style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr))
        }
    }
}
