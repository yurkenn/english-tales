package com.yurken.englishtales.ui

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateContentSize
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yurken.englishtales.data.*
import com.yurken.englishtales.R
import com.yurken.englishtales.data.ListeningQuiz
import com.yurken.englishtales.data.ListeningQuestion
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext

private const val VOICE_PROBE_WAIT_MS=2_000L

// Flashcards and matching render their own GameResult, but share the same session's mistakes.
private val LocalRetryAction=staticCompositionLocalOf<(@Composable ()->Unit)?> {null}

@Composable
fun PracticeScreen(snapshot: LearningSnapshot,onLessonComplete: (Int,String,String,Int,Long)->Unit,onWordReviewed: (String,Boolean)->Unit,padding: PaddingValues,onSessionStart: (String,String,Int)->Unit,onCheckpoint: (String,Long)->Unit,onSessionAbandoned: (String)->Unit,onSessionActive: (Boolean)->Unit={}, launchId: String?=null, launchWordIds: List<String> = emptyList(), onLaunchConsumed: ()->Unit={}, onDailyPlan: ()->Unit={},onCompletedExit: (String,()->Boolean,()->Unit)->Unit={_,active,next ->if(active()) next()},quests: (@Composable (Modifier)->Unit)?=null,launchMode: String="ladder",onMemoryCheck: ()->Unit={}) {
    // One combo per session: games record their checked answers, the result screen and today's quest read the best run.
    val context=androidx.compose.ui.platform.LocalContext.current
    val owner=snapshot.ownerId
    val onBest: (String,Int)->Unit = {day,best -> GameRecords.noteCombo(context,owner,day,best)}
    val combo=rememberSaveable(owner,saver=ComboState.saver(onBest)) {ComboState(onBest=onBest)}
    CompositionLocalProvider(LocalCombo provides combo) {
        PracticeSession(snapshot,onLessonComplete,onWordReviewed,padding,onSessionStart,onCheckpoint,onSessionAbandoned,onSessionActive,launchId,launchWordIds,onLaunchConsumed,onDailyPlan,onCompletedExit,quests,launchMode,onMemoryCheck)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PracticeSession(snapshot: LearningSnapshot,onLessonComplete: (Int,String,String,Int,Long)->Unit,onWordReviewed: (String,Boolean)->Unit,padding: PaddingValues,onSessionStart: (String,String,Int)->Unit,onCheckpoint: (String,Long)->Unit,onSessionAbandoned: (String)->Unit,onSessionActive: (Boolean)->Unit, launchId: String?, launchWordIds: List<String>, onLaunchConsumed: ()->Unit, onDailyPlan: ()->Unit,onCompletedExit: (String,()->Boolean,()->Unit)->Unit,quests: (@Composable (Modifier)->Unit)?,launchMode: String,onMemoryCheck: ()->Unit) {
    val combo=LocalCombo.current
    val saved=snapshot.savedWordList()
    val supplemental=LearningContent.words.filter {it.id !in snapshot.savedWordIds}
    var mode by rememberSaveable { mutableStateOf("") }
    val corrective=mode=="retry"
    var missed by rememberSaveable { mutableStateOf(emptyList<String>()) }
    fun miss(id: String) {if(id !in missed) missed=missed+id}
    fun review(id: String,correct: Boolean) {
        if(!correct) miss(id)
        if(!corrective && id in snapshot.savedWordIds) onWordReviewed(id,correct)
    }
    var question by rememberSaveable { mutableIntStateOf(0) }
    var correctCount by rememberSaveable { mutableIntStateOf(0) }
    var finished by rememberSaveable { mutableStateOf(false) }
    var ids by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var sessionKey by rememberSaveable { mutableStateOf("") }
    // Frozen at start: a sync can drop a word mid-session, but the store expects the count the session began with.
    var sessionCount by rememberSaveable { mutableIntStateOf(0) }
    var session by rememberSaveable { mutableIntStateOf(0) }
    var gapQuestions by rememberSaveable(stateSaver=gapQuestionsSaver) { mutableStateOf(emptyList<GapQuestion>()) }
    var gapUnavailable by rememberSaveable { mutableStateOf(false) }
    var listenQuestions by rememberSaveable(stateSaver=listeningQuestionsSaver) { mutableStateOf(emptyList<ListeningQuestion>()) }
    var orderQuestions by rememberSaveable(stateSaver=orderQuestionsSaver) { mutableStateOf(emptyList<OrderQuestion>()) }
    var ladderModes by rememberSaveable { mutableStateOf(emptyList<String>()) }
    // Q5.8: 0 = per-word drills, 1 = context questions, 2 = listening.
    var ladderStep by rememberSaveable { mutableIntStateOf(0) }
    // The launch that started the current session, so a restored screen does not start it again.
    var launchedId by rememberSaveable { mutableStateOf<String?>(null) }
    val stories=LearningContent.stories
    val dictionary=LearningContent.words
    val gapPrompts by produceState<List<GapPrompt>?>(null,stories,dictionary) {
        value=withContext(Dispatchers.Default) {SentenceGap.prompts(stories,dictionary)}
        gapUnavailable=false
    }
    val orderCandidates by produceState<List<OrderQuestion>?>(null,stories) {value=withContext(Dispatchers.Default) {SentenceOrder.candidates(stories)}}
    fun kindOf(value: String)=when(value) {"cloze"->SentenceGap.SESSION_KIND;"listen"->ListeningQuiz.SESSION_KIND;"order"->SentenceOrder.SESSION_KIND;"dictation"->Dictation.SESSION_KIND;"ladder"->PracticeLadder.SESSION_KIND;else->value}
    val sessionKind=kindOf(mode)
    fun exit(plan: Boolean=false) {
        val leave={if(!corrective) onSessionAbandoned(sessionKey);mode="";if(plan) onDailyPlan()}
        if(plan && finished && !corrective) {
            val expected=sessionKey
            val active={sessionKey==expected && finished && mode.isNotEmpty()}
            onCompletedExit(expected,active) {if(active()) leave()}
        } else leave()
    }
    BackHandler(enabled=mode.isNotEmpty()) { if(mode.startsWith("scene:") || mode=="pip" || mode=="snow" || mode=="wheel") mode="" else exit() }
    LaunchedEffect(mode) { onSessionActive(mode.isNotEmpty()) }
    DisposableEffect(Unit) { onDispose {onSessionActive(false)} }
    // A local story has no word reviews or practice draft. It shares the game's full-screen host.
    if(mode.startsWith("scene:")) {
        SceneGame(mode.removePrefix("scene:"),snapshot.ownerId,padding) { mode="" }
        return
    }
    // Pip's mistake game keeps its own stars like the animated stories; it is not a word-review session.
    if(mode=="pip") {
        PipMistakeGame(snapshot.ownerId,padding) { mode="" }
        return
    }
    // The letter wheel draws its words from the level words and keeps its own best score.
    if(mode=="wheel") {
        LetterWheelGame(snapshot.ownerId,snapshot.level,padding) { mode="" }
        return
    }
    // The Snow Ladder keeps its own stars and snowflakes too.
    if(mode=="snow") {
        SnowLadderGame(snapshot.ownerId,snapshot.level,padding) { mode="" }
        return
    }
    // Check the same draw that will be played. A partial pack cannot unlock an uncovered question.
    val voice=rememberNarrator()
    // An empty pack keeps the original draw at round start, including on replay.
    val listenPool=if(!voice.hasRecordings) null else remember(session,saved,supplemental,snapshot.weakWordIds,snapshot.dueWordIds) {
        val priority=ReviewFocus.order(emptyList(),snapshot.weakWordIds,snapshot.dueWordIds,saved.map {it.id})
        (priority.mapNotNull(snapshot::wordFor)+supplemental.shuffled()).distinctBy {it.id}.take(5)
    }
    val dictationPool=remember(session,orderCandidates,snapshot.level) {
        SentenceOrder.session(orderCandidates.orEmpty(),snapshot.level)
    }
    if (mode=="listen" || mode=="dictation" || mode=="ladder") {
        DisposableEffect(voice) { onDispose { voice.stop() } }
    }
    val scope=rememberCoroutineScope()
    var startJob by remember { mutableStateOf<Job?>(null) }
    // Gap sessions scan the whole dictionary, so they are built on Default; every other step stays on Main.
    suspend fun gapSession(prompts: List<GapPrompt>, priority: List<String>, level: String)=withContext(Dispatchers.Default) {SentenceGap.session(prompts,dictionary,priority,level)}
    suspend fun begin(value: String, seeded: List<String>) {
        if(value=="cloze") {
            gapQuestions=gapSession(gapPrompts.orEmpty(),ReviewFocus.order(emptyList(),snapshot.weakWordIds,snapshot.dueWordIds,saved.map {it.id}),snapshot.level)
            gapUnavailable=gapQuestions.isEmpty()
            if(gapUnavailable) {if(mode.isNotEmpty()) exit();return}
        }
        if(value=="order" || value=="dictation") {
            orderQuestions=when {
                value=="order" -> SentenceOrder.session(orderCandidates.orEmpty(),snapshot.level)
                voice.available(dictationPool.map {it.sentence})==true -> dictationPool
                // A clip-only replay can reuse the last covered round if the new draw has gaps.
                finished && voice.available(orderQuestions.map {it.sentence})==true -> orderQuestions.shuffled()
                else -> emptyList()
            }
            if(orderQuestions.isEmpty()) {if(mode.isNotEmpty()) exit();return}
        }
        val priority=ReviewFocus.order(seeded,snapshot.weakWordIds,snapshot.dueWordIds,saved.map {it.id}).mapNotNull(snapshot::wordFor)
        val pool=when {
            value=="listen" && listenPool!=null -> when {
                voice.available(listenPool.map {it.word})==true -> listenPool
                finished -> ids.mapNotNull(snapshot::wordFor).takeIf { words -> voice.available(words.map {it.word})==true }.orEmpty()
                else -> emptyList()
            }
            value=="match" -> matchingBoard(priority+supplemental.shuffled())
            // Never replace a missing mistake with an unrelated word.
            value=="retry" -> ReviewFocus.retry(seeded,snapshot)
            else -> (if(seeded.isNotEmpty()) priority.take(seeded.size.coerceIn(1,5)) else emptyList())
                .ifEmpty {(priority+supplemental.shuffled()).distinctBy {it.id}.take(5)}
        }
        val drawn=if(value=="cloze") gapQuestions.map {it.prompt.wordId} else if(value=="order" || value=="dictation") orderQuestions.map {it.sentenceId} else pool.shuffled().map {it.id}
        // Built before any session state changes, so the previous screen stays intact until the new one is ready.
        val candidates=if(value=="ladder" && pool.isNotEmpty()) gapSession(gapPrompts.orEmpty().filter {it.wordId in drawn},drawn,snapshot.level) else emptyList()
        if(sessionKey.isNotEmpty() && !corrective && value!="retry") onSessionAbandoned(sessionKey)
        val sentenceMode=value=="cloze" || value=="order" || value=="dictation"
        if(!sentenceMode && pool.isEmpty()) {if(mode.isNotEmpty()) exit();return}
        session++; ids=drawn;mode=value;question=0;correctCount=0;finished=false;missed=emptyList();combo.reset()
        // Q5.8: each word gets the drill that fits its stage, and the session climbs from word drills to games.
        if(value=="ladder") {
            val listenTexts=pool.filter {snapshot.wordStates[it.id]=="known"}.map {it.word}
            val plan=PracticeLadder.plan(ids,snapshot.wordStates,snapshot.wordStability,candidates.map {it.prompt.wordId}.toSet(),voice.available(listenTexts)==true)
            ids=plan.map {it.first};ladderModes=plan.map {it.second}
            val context=plan.filter {it.second==PracticeLadder.CONTEXT}.map {it.first}.toSet()
            gapQuestions=candidates.filter {it.prompt.wordId in context}
            listenQuestions=ListeningQuiz.questions(plan.filter {it.second==PracticeLadder.LISTEN}.mapNotNull {snapshot.wordFor(it.first)},dictionary)
            ladderStep=if(ladderModes.any(PracticeLadder::isWordDrill)) 0 else if(gapQuestions.isNotEmpty()) 1 else 2
        }
        if(value=="listen") listenQuestions=ListeningQuiz.questions(ids.mapNotNull(snapshot::wordFor),dictionary)
        sessionCount=ids.size
        // Written last: the start effect keys on it and reads the count, so it must never see a new key with the old count.
        sessionKey=java.util.UUID.randomUUID().toString()
    }
    // Undispatched: modes without a gap session start in this frame, as before. A start already building is not doubled.
    fun start(value: String, seeded: List<String> = emptyList()) {
        if(startJob?.isActive==true) return
        startJob=scope.launch(start=CoroutineStart.UNDISPATCHED) {begin(value,seeded)}
    }
    // The daily plan's review uses the ladder, so each due word gets the drill that fits its stage (Q5.8).
    // It waits for the sentence prompts and the voice probe, else every context and listening rung would fall back to recall.
    LaunchedEffect(launchId) {
        if(launchId==null) return@LaunchedEffect
        if(launchId!=launchedId && (launchMode=="match" || launchMode=="pip" || launchMode=="snow" || launchMode=="wheel" || launchMode.startsWith("scene:"))) {
            launchedId=launchId
            if(mode.isEmpty()) {if(launchMode=="match") start("match") else if(startJob?.isActive!=true) mode=launchMode}
        } else if(launchId!=launchedId) {
            val key=sessionKey
            snapshotFlow {gapPrompts!=null}.first {it}
            // A device whose voice is slow to answer still starts, without the listening rung.
            withTimeoutOrNull(VOICE_PROBE_WAIT_MS) {snapshotFlow {voice.englishVoice}.first {it!=null}}
            // A session the learner started while this waited is kept.
            if(sessionKey==key) {launchedId=launchId;start("ladder",launchWordIds)}
        }
        onLaunchConsumed()
    }
    // The kind is read from the live mode: a value captured in an earlier frame could still be empty and the store would reject it.
    LaunchedEffect(sessionKey) {if(sessionKey.isNotEmpty() && mode.isNotEmpty() && !finished && !corrective) onSessionStart(sessionKey,kindOf(mode),sessionCount)}
    if(mode.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            GameStatsBar(snapshot)
            Spacer(Modifier.height(12.dp))
            // The winter games open the animated row, so the word games below stay in sight on a small phone.
            SceneCards(snapshot.ownerId,{ id ->
                if(startJob?.isActive!=true && launchId==null) mode="scene:$id"
            }) {
                WheelGameCard(snapshot.ownerId) {
                    if(startJob?.isActive!=true && launchId==null) mode="wheel"
                }
                SnowLadderCard(snapshot.ownerId) {
                    if(startJob?.isActive!=true && launchId==null) mode="snow"
                }
                PipGameCard(snapshot.ownerId) {
                    if(startJob?.isActive!=true && launchId==null) mode="pip"
                }
            }
            Text(stringResource(R.string.kelimelerle_oyna),fontFamily=TaleDisplay,fontSize=24.sp,lineHeight=28.sp,fontWeight=FontWeight.ExtraBold,modifier=Modifier.padding(start=16.dp,end=16.dp,top=14.dp,bottom=4.dp))
            Text(if(saved.isEmpty()) stringResource(R.string.baslamak_icin_ornek_kelimeler_hazir) else stringResource(R.string.kelimenin_tekrar_zamani_geldi_2, snapshot.dueWordIds.size),fontSize=14.sp,fontWeight=FontWeight.Bold,color=TaleMuted,modifier=Modifier.padding(horizontal=16.dp))
            if(snapshot.weakWordIds.isNotEmpty()) Text(stringResource(R.string.weak_words_count, snapshot.weakWordIds.size),fontSize=14.sp,color=TaleMuted,modifier=Modifier.padding(horizontal=16.dp,vertical=4.dp))
            Spacer(Modifier.height(16.dp))
            // Below the heading: on a small phone the word games must stay in sight under the animated ones.
            MemoryCard(false, Modifier.padding(start=16.dp, end=16.dp, bottom=16.dp)) {
                if (startJob?.isActive != true && launchId == null) onMemoryCheck()
            }
            // Only the practice games below contribute to quests.
            quests?.let { it(Modifier.padding(start=16.dp,end=16.dp,bottom=16.dp)) }
            val listenReady=voice.available(listenPool.orEmpty().map {it.word})
            val dictationReady=voice.available(dictationPool.map {it.sentence})
            // The design's two-column game board: bright tiles first, quieter white ones after.
            TileBoard(sideBySide(2),Modifier.fillMaxWidth().padding(horizontal=16.dp),uniform=true) {
                ModeCard(stringResource(R.string.kelimeleri_eslestir),stringResource(R.string.ingilizce_ve_turkce_ciftleri_bul),R.drawable.game_match,GameTint.Coral,index=1) {start("match")}
                ModeCard(stringResource(R.string.kelime_kartlari),stringResource(R.string.kelimeleri_tani_ve_dinle),R.drawable.game_cards,GameTint.Blue,index=1) {start("card")}
                ModeCard(stringResource(R.string.ladder_mode),stringResource(R.string.ladder_subtitle),R.drawable.game_ladder,GameTint.Purple,index=2) {start("ladder")}
                ModeCard(stringResource(R.string.bir_ceviri_sec),stringResource(R.string.dogru_anlami_bul),R.drawable.game_choice,GameTint.Orange,index=2) {start("choice")}
                val showOrder=orderCandidates?.isEmpty()!=true
                val showListen=listenReady!=false
                val showDictation=dictationReady==true && showOrder
                // A game still loading or without sentences says so on its own tile instead of in a loose line under the board.
                val gapNote=when {gapPrompts==null -> stringResource(R.string.gap_preparing); gapPrompts?.isEmpty()==true || gapUnavailable -> stringResource(R.string.gap_unavailable); else -> null}
                if(showOrder) ModeCard(stringResource(R.string.order_mode),if(orderCandidates==null) stringResource(R.string.gap_preparing) else stringResource(R.string.order_subtitle),R.drawable.game_order,GameTint.Green,enabled=orderCandidates!=null,index=3) {start("order")}
                ModeCard(stringResource(R.string.gap_mode),gapNote ?: stringResource(R.string.gap_subtitle),R.drawable.game_gap,GameTint.Teal,enabled=gapNote==null,index=3) {start("cloze")}
                if(showListen) ModeCard(stringResource(R.string.listen_mode),if(listenReady==null) stringResource(R.string.listen_preparing) else stringResource(R.string.listen_subtitle),R.drawable.game_listen,GameTint.Pink,enabled=listenReady==true,index=4) {start("listen")}
                // Dictation needs a voice too; it appears only once English speech is known to work.
                if(showDictation) ModeCard(stringResource(R.string.dictation_mode),stringResource(R.string.dictation_subtitle),R.drawable.game_dictation,GameTint.Indigo,enabled=orderCandidates!=null,index=4) {start("dictation")}
                ModeCard(stringResource(R.string.kelimeyi_olustur),stringResource(R.string.harfleri_dogru_siraya_koy),R.drawable.game_spell,GameTint.Amber,index=5) {start("spell")}
            }
            if(listenReady==false && dictationReady==false) Text(stringResource(R.string.listen_unavailable),
                modifier=Modifier.padding(horizontal=16.dp,vertical=8.dp),style=MaterialTheme.typography.bodySmall,color=TaleMuted)
            Spacer(Modifier.height(16.dp))
        }
        return
    }
    val words=ids.mapNotNull(snapshot::wordFor)
    // Corrective rounds have no persisted session, checkpoints, rewards or ad boundary.
    val timer=if(corrective) null else rememberActiveLearningTime(sessionKey,snapshot.activeSessionMillis[sessionKey]?:0,!finished,onCheckpoint)
    val count=sessionCount
    val complete: (Int)->Unit = {
        finished=true
        if(timer!=null) onLessonComplete(it.coerceIn(0,count),sessionKey,sessionKind,count,timer.pause())
    }
    if(mode=="card" || mode=="match" || finished) {
        val retry=ReviewFocus.retry(missed,snapshot).map {it.id}
        CompositionLocalProvider(LocalRetryAction provides {
            if(retry.isNotEmpty()) {
                ChunkyButton(pluralStringResource(R.plurals.retry_mistakes,retry.size,retry.size),{start("retry",retry)},
                    Modifier.fillMaxWidth(),color=TaleSurface,onColor=TaleInk,border=TaleLine)
                Spacer(Modifier.height(10.dp))
            }
        }) {
            when(mode) {
                "card" -> FlashcardGame(words,session,snapshot.savedWordIds,padding,onWordReviewed,complete,{exit()},{start("card")},snapshot,onDone={exit(true)},onMiss=::miss)
                "match" -> MatchingGame(words,session,snapshot.savedWordIds,padding,onWordReviewed,complete,{exit()},{start("match")},snapshot,onDone={exit(true)},onMiss=::miss,timer=timer)
                else -> GameResult(stringResource(R.string.dogru, correctCount, count),if(corrective) 0 else correctCount*5,padding,{exit(true)},
                    {if(corrective) start("retry",ids) else start(mode)},snapshot,correct=correctCount,total=count)
            }
        }
        return
    }
    if(mode=="listen") {
        ListeningGame(listenQuestions,session,padding,narrator=voice,onAnswer=::review,
            onComplete={correctCount=it;complete(it)},onExit={exit()})
        return
    }
    if(mode=="dictation") {
        DictationGame(orderQuestions,session,padding,narrator=voice,onComplete={correctCount=it;complete(it)},onExit={exit()})
        return
    }
    if(mode=="order") {
        SentenceOrderGame(orderQuestions,session,padding,onComplete={correctCount=it;complete(it)},onExit={exit()})
        return
    }
    if(mode=="cloze") {
        SentenceGapGame(gapQuestions,session,padding,onAnswer=::review,
            onComplete={correctCount=it;complete(it)},onExit={exit()})
        return
    }
    // The ladder's games follow its per-word drills; a step with no questions is skipped.
    fun nextLadderStep(from: Int) {
        var step=from+1
        if(step==1 && gapQuestions.isEmpty()) step=2
        if(step==2 && listenQuestions.isEmpty()) step=3
        if(step==3) {finished=true;complete(correctCount)} else ladderStep=step
    }
    if(mode=="ladder" && ladderStep==1) {
        SentenceGapGame(gapQuestions,session,padding,onAnswer=::review,
            onComplete={correctCount+=it;nextLadderStep(1)},onExit={exit()})
        return
    }
    if(mode=="ladder" && ladderStep==2) {
        ListeningGame(listenQuestions,session,padding,narrator=voice,onAnswer=::review,
            onComplete={correctCount+=it;nextLadderStep(2)},onExit={exit()})
        return
    }
    // A sync can remove a word mid-session; the session then ends with what was answered.
    val word=words.getOrNull(question)
    if(word==null) {LaunchedEffect(session) {if(!finished) {finished=true;complete(correctCount)}};return}
    // In the ladder each question has its own drill; other modes use one drill for the whole session.
    val drill=if(corrective) "choice" else if(mode=="ladder") ladderModes.getOrElse(question) {PracticeLadder.RECOGNISE} else mode
    var answer by rememberSaveable(question,drill,session) { mutableStateOf<String?>(null) }
    var chosen by rememberSaveable(question,drill,session) { mutableStateOf(emptyList<Int>()) }
    // Phrases are spelled without their spaces; a blank tile would be indistinguishable.
    val spelling=word.word.filterNot(Char::isWhitespace)
    val letterText=rememberSaveable(question,drill,session) {spelling.toList().shuffled().joinToString("")}
    val letters=letterText.toList()
    val options=rememberSaveable(question,drill,session) {(listOf(word.translation)+LearningContent.words.map {it.translation}.distinct().filter {it!=word.translation}.shuffled().take(3)).shuffled()}
    var advanceWrong by rememberSaveable(question,drill,session) {mutableStateOf(false)}
    val correct=answer==if(drill=="choice") word.translation else spelling
    LaunchedEffect(answer,advanceWrong) {
        if(answer!=null && (correct || advanceWrong)) {
            delay(if(correct) 950 else 0)
            if(correct) correctCount++
            review(word.id,correct)
            val lastDrill=if(mode=="ladder") ladderModes.count(PracticeLadder::isWordDrill)-1 else words.lastIndex
            if(question==lastDrill) {if(mode=="ladder") nextLadderStep(0) else {finished=true;complete(correctCount)}} else question++
        }
    }
    val mood=if(answer==null) MascotMood.Thinking else if(correct) MascotMood.Happy else MascotMood.Sad
    // The choice game has room to spare on a normal phone: Tali asks the question there. Otherwise Tali stays small in the header.
    val onStage=drill=="choice" && androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp>=740 && androidx.compose.ui.platform.LocalDensity.current.fontScale<1.3f
    // Reserve room for wrapped keys even on a narrow phone. The viewport scrolls as a whole.
    val minimum=if(drill=="choice") 450.dp else 550.dp+56.dp*((letters.size-1)/5)
    GameViewport(padding,minimum) {
        GameHeader((question+1).toFloat()/(if(mode=="ladder") ladderModes.count(PracticeLadder::isWordDrill).coerceAtLeast(1) else words.size)) {exit()}
        Row(Modifier.fillMaxWidth().padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
            Text(if(drill=="choice") stringResource(R.string.bir_ceviri_secin) else stringResource(R.string.kelimeyi_olustur_2),fontSize=16.sp,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
            ComboBadge(Modifier.padding(end=8.dp))
            if(!onStage) TalesMascot(mood,Modifier.size(64.dp),animate=true)
        }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(if(drill=="choice") 1f else 0.6f).background(TalePanel,RoundedCornerShape(12.dp)),contentAlignment=Alignment.Center) {
            // The verdict below takes some of the height; Tali shrinks with it instead of being cut.
            val room=(maxHeight-56.dp).coerceIn(0.dp,150.dp)
            Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)) {
                if(onStage && room>=48.dp) TalesMascot(mood,Modifier.size(room),animate=true)
                Text(if(drill=="choice") word.word else word.translation,fontSize=if(onStage) 28.sp else 20.sp,fontFamily=if(onStage) TaleDisplay else null,fontWeight=if(onStage) FontWeight.ExtraBold else FontWeight.Bold)
            }
        }
        if(drill=="choice") {
            Spacer(Modifier.height(8.dp))
            options.forEachIndexed { i,option ->
                // The right translation lights up green as soon as any choice is made.
                AnswerOption(option,answer==option,optionState(answer==option,answer!=null,option==word.translation),answer==null,{answer=option;combo.record(option==word.translation,credit=!corrective)},Modifier.appearIn(i))
            }
        } else {
            Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) {
                var shakes by remember(question,session) {mutableIntStateOf(0)}
                var pops by remember(question,session) {mutableIntStateOf(0)}
                LaunchedEffect(answer) {if(answer!=null) {if(correct) pops++ else shakes++}}
                Text(chosen.joinToString("") {letters[it].toString()}.ifBlank {"_ ".repeat(spelling.length)},fontSize=22.sp,fontWeight=FontWeight.Bold,letterSpacing=2.sp,color=if(answer==null) TaleBlue else if(correct) TaleSuccess else TaleError,
                    modifier=Modifier.shakeOn(shakes).popOn(pops).border(2.dp,if(answer==null) TaleLine else if(correct) TaleSuccess else TaleError,RoundedCornerShape(12.dp)).padding(horizontal=18.dp,vertical=12.dp).animateContentSize())
            }
            CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
            FlowRow(Modifier.fillMaxWidth().padding(vertical=12.dp),horizontalArrangement=Arrangement.Center) {
                letters.forEachIndexed { i,c ->
                    val used=i in chosen
                    val tileAlpha by animateFloatAsState(if(used) 0.35f else 1f,label="tile")
                    Box(Modifier.size(48.dp,56.dp).pressScale(enabled=answer==null && !used) {
                        chosen=chosen+i
                        if(chosen.size==letters.size) {answer=chosen.joinToString("") {letters[it].toString()};combo.record(answer==spelling)}
                    },contentAlignment=Alignment.Center) {
                        Box(Modifier.size(38.dp,50.dp).graphicsLayer {alpha=tileAlpha}.background(if(used) TaleLine else TaleSurface,RoundedCornerShape(10.dp))
                            .border(if(used) 2.dp else 1.5.dp,if(used) TaleBlue else TaleLine,RoundedCornerShape(10.dp)),contentAlignment=Alignment.Center) {
                            Text(c.toString(),fontSize=17.sp,fontWeight=FontWeight.Bold)
                        }
                    }
                }
            }
            }
            TextButton(onClick={chosen=emptyList()},enabled=answer==null,modifier=Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.temizle),fontSize=12.sp) }
        }
        AnswerFeedback(answer!=null,correct,if(correct) stringResource(R.string.feedback_correct_title)
            else stringResource(R.string.her_denemede_ogreniyoruz)+" "+stringResource(R.string.dogru_cevap, if(drill=="choice") word.translation else englishArgument(word.word)),mascot=false)
        if(answer!=null && !correct) Button(onClick={advanceWrong=true},modifier=Modifier.fillMaxWidth().heightIn(min=50.dp),shape=RoundedCornerShape(14.dp)) {Text(stringResource(R.string.anladim_devam_et))}
        Spacer(Modifier.height(8.dp))
    }
}

/** Two-stop card gradients, dark enough at the top-left for white text in both themes. */
/** Tile colors of the game board; a null face is a white tile with an outline. */
private enum class GameTint(val face: Color?, val ink: Color?) {
    Purple(Color(0xFF8B3FD9), Color.White),
    Blue(Color(0xFF006CA8), Color.White),
    Orange(TaleOrange, TaleOnOrange),
    Teal(null, null),
    Pink(null, null),
    Green(Color(0xFF2BB673), Color(0xFF0B2E1D)),
    Indigo(null, null),
    Coral(TaleYellow, TaleOnYellow),
    Amber(null, null)
}

/** A game tile of the board: its art in the top corner, then the game's name and a short line, on a chunky colored face. */
@Composable
private fun ModeCard(title: String,subtitle: String,art: Int,tint: GameTint,enabled: Boolean=true,index: Int=0,onClick: ()->Unit) {
    val still=reduceMotion()
    // Each tile's art bobs on its own beat, so the board feels alive without moving in lockstep.
    val bob=if(still || !enabled) rememberUpdatedState(0f) else rememberInfiniteTransition(label="gameArt")
        .animateFloat(-1f,1f,infiniteRepeatable(tween(1_500+index*170,easing=FastOutSlowInEasing),RepeatMode.Reverse),label="gameArtBob")
    val face=tint.face ?: TaleSurface
    val ink=tint.ink ?: TaleInk
    ChunkyBox(face,Modifier.appearIn(index).heightIn(min=136.dp).graphicsLayer {alpha=if(enabled) 1f else 0.5f},RoundedCornerShape(20.dp),depth=5.dp,
        border=if(tint.face==null) TaleLine else null,onClick=onClick,enabled=enabled) {
        Column(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=10.dp),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            Image(painterResource(art),null,Modifier.align(Alignment.End).size(64.dp).graphicsLayer {translationY=bob.value*4f*density;rotationZ=bob.value*2f},contentScale=ContentScale.Fit)
            Text(title,fontFamily=TaleDisplay,fontSize=18.sp,lineHeight=21.sp,fontWeight=FontWeight.ExtraBold,color=ink)
            Text(subtitle,fontSize=12.sp,lineHeight=16.sp,fontWeight=FontWeight.Bold,color=ink)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GameResult(subtitle: String,points: Int,padding: PaddingValues,onExit: ()->Unit,onRestart: ()->Unit,snapshot: LearningSnapshot?=null,correct: Int?=null,total: Int?=null,highlight: String?=null) {
    val bestCombo=LocalCombo.current.best
    val stars=if(correct!=null && total!=null) GameRewards.stars(correct,total) else null
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        // The design opens on the mascot and the stars; the points count up right under them.
        Spacer(Modifier.height(12.dp))
        // A flawless session earns the trophy pose.
        TalesMascot(if(stars==3) MascotMood.Proud else MascotMood.Celebrate,Modifier.size(112.dp).appearIn(1),animate=true)
        // Stars land one by one after the mascot; a flawless session also gets its own line.
        stars?.let {
            Spacer(Modifier.height(8.dp))
            ResultStars(it)
            if(it==3) Text(stringResource(R.string.result_perfect),color=TalePurple,fontSize=16.sp,fontWeight=FontWeight.ExtraBold,modifier=Modifier.padding(top=6.dp).appearIn(3))
        }
        Spacer(Modifier.height(8.dp))
        // The points count up like a scoreboard; the earned amount is the final value.
        AnimatedCounter(points,Modifier.appearIn(2),style=MaterialTheme.typography.displaySmall.copy(fontWeight=FontWeight.Bold),color=TalePurple,prefix="+")
        Text(stringResource(R.string.calisma_tamamlandi),fontFamily=TaleDisplay,fontSize=24.sp,lineHeight=28.sp,fontWeight=FontWeight.ExtraBold,textAlign=androidx.compose.ui.text.style.TextAlign.Center,modifier=Modifier.fillMaxWidth().appearIn(3))
        Text(subtitle,fontSize=14.sp,color=TaleMuted,modifier=Modifier.padding(horizontal=12.dp,vertical=6.dp).appearIn(4))
        highlight?.let {Text(it,fontSize=15.sp,fontWeight=FontWeight.Bold,color=TaleBlue,modifier=Modifier.padding(bottom=6.dp).appearIn(4).popOn(1))}
        FlowRow(Modifier.fillMaxWidth().padding(vertical=8.dp).appearIn(5),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp),maxItemsInEachRow=sideBySide(3)) {
            if(correct!=null && total!=null && total>0) ResultStat(java.text.NumberFormat.getPercentInstance(androidx.compose.ui.platform.LocalConfiguration.current.locales[0]).format(correct.toDouble()/total),stringResource(R.string.result_accuracy),Modifier.weight(1f),TaleGreen,TaleOnGreen)
            ResultStat("×$bestCombo",stringResource(R.string.result_best_combo),Modifier.weight(1f),TaleYellow,TaleOnYellow)
            snapshot?.takeIf {it.streak>0}?.let {ResultStat("${it.streak}",stringResource(R.string.stat_streak),Modifier.weight(1f),TaleOrange,TaleOnOrange)}
        }
        snapshot?.let {
            Text(if(it.dailyGoalReached) stringResource(R.string.gunluk_hedefin_tamamlandi) else stringResource(R.string.bugunku_hedef_adim, it.todaySessions, it.dailyGoal),color=TaleBlue,fontSize=14.sp,modifier=Modifier.padding(12.dp))
            if(it.completedLessons==1 && !LearningReminders.enabled(androidx.compose.ui.platform.LocalContext.current)) ReminderControls()
        }
        ChunkyButton(stringResource(R.string.gunluk_planima_don),onExit,Modifier.fillMaxWidth().appearIn(6))
        Spacer(Modifier.height(10.dp))
        LocalRetryAction.current?.invoke()
        ChunkyButton(stringResource(R.string.yeniden_calis),onRestart,Modifier.fillMaxWidth().appearIn(6),color=TaleSurface,onColor=TaleInk,border=TaleLine)
    }
    ConfettiBurst(Modifier.fillMaxSize(),subtitle,pieces=if(stars==3) 120 else 70)
    }
}
