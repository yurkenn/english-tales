package com.yurken.englishtales.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import com.yurken.englishtales.data.*
import com.yurken.englishtales.monetization.*
import com.yurken.englishtales.analytics.PaywallSource
import com.yurken.englishtales.BuildConfig
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import com.yurken.englishtales.R

/** Q6: a shared story link to open; [at] tells two taps on the same link apart. */
data class StoryLinkRequest(val storyId: String,val at: Long) {
    /** A link waiting for onboarding must survive rotation and process death, or the shared story is lost. */
    fun save(state: android.os.Bundle) {state.putString(KEY_ID,storyId);state.putLong(KEY_AT,at)}
    companion object {
        private const val KEY_ID="story_link_id"
        private const val KEY_AT="story_link_at"
        fun restore(state: android.os.Bundle?): StoryLinkRequest?=
            state?.getString(KEY_ID)?.takeIf {com.yurken.englishtales.data.StoryLinks.storyId(com.yurken.englishtales.data.StoryLinks.url(it))==it}
                ?.let {StoryLinkRequest(it,state.getLong(KEY_AT))}
    }
}

@Composable
fun TalesApp(viewModel: LearningViewModel = viewModel(),dailyPlanRequest: Long=0L,storyLinkRequest: StoryLinkRequest?=null,onStoryLinkHandled: (StoryLinkRequest)->Unit={}) {
    // The account switch replaces the entire NavHost. Carry only a destination across it.
    val returnRoute = rememberSaveable { mutableStateOf<String?>(null) }
    val account by viewModel.account.collectAsState()
    // Saved quiz options contain translated text; never restore a previous language's unfinished quiz.
    // The account ViewModel and its pending learning writes remain outside this UI key.
    val snapshot by viewModel.state.collectAsState()
    val ready by viewModel.ready.collectAsState()
    if (!ready || snapshot.ownerId != (account.userId ?: "guest")) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { TaleLoading() }; return }
    FirstLanguageGate(snapshot.onboardingDone) {
        key(account.scope, SupportLanguage.code) {TalesAccountApp(viewModel,returnRoute,dailyPlanRequest,storyLinkRequest,onStoryLinkHandled)}
    }
}

@Composable
private fun TalesAccountApp(viewModel: LearningViewModel, returnRoute: MutableState<String?>,dailyPlanRequest: Long,storyLinkRequest: StoryLinkRequest?,onStoryLinkHandled: (StoryLinkRequest)->Unit) {
    val account by viewModel.account.collectAsState()
    val content: ContentViewModel = viewModel(key = "content-${SupportLanguage.code}")
    LaunchedEffect(content) { if (content.ready.value) content.restoreLanguage() }
    val contentReady by content.ready.collectAsState()
    val snapshot by viewModel.state.collectAsState()
    val ready by viewModel.ready.collectAsState()
    val writeError by viewModel.writeError.collectAsState()
    val completions by viewModel.completedSessions.collectAsState()
    val ads=com.yurken.englishtales.ads.LocalCompletionAds.current
    val play=com.yurken.englishtales.play.LocalPlayStoreFeatures.current
    LaunchedEffect(completions) {completions.forEach(ads::recordCompletion)}
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var launchId by rememberSaveable {mutableStateOf<String?>(null)}
    var launchWords by rememberSaveable {mutableStateOf(emptyList<String>())}
    val monetization: MonetizationViewModel = viewModel()
    val monetizationUi by monetization.state.collectAsState()
    LaunchedEffect(account.scope, snapshot.ownerId) {
        monetization.bind(snapshot.ownerId, account.scope, com.yurken.englishtales.monetization.EnergyPolicy.legacy(snapshot.storyUpdatedAt,BuildConfig.MONETIZATION_LEGACY_CUTOFF_MS))
    }
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val context=androidx.compose.ui.platform.LocalContext.current
    val uiScope=rememberCoroutineScope()
    fun google() {uiScope.launch {viewModel.signInGoogle {GoogleSignIn.acquire(context,BuildConfig.GOOGLE_WEB_CLIENT_ID)}}}
    // Weekly league: refreshed on account change, on return to the app and when an upload finishes, since XP is counted on the server.
    val leagues: LeagueViewModel=viewModel()
    val leagueUser=account.userId.takeUnless {account.busy || account.needsSignIn}
    val leagueState by leagues.state.collectAsState()
    val friendState by leagues.friends.collectAsState()
    LaunchedEffect(account.userId,account.sync.running,account.busy,account.needsSignIn,account.syncCompleted) {leagues.accountChanged(leagueUser);if(!account.sync.running && !account.busy) {leagues.refresh(leagueUser);leagues.refreshChests(leagueUser)}}
    LaunchedEffect(account.userId,account.busy,account.syncCompleted) {
        val current=viewModel.account.value
        if(!current.busy) leagues.retryChest(viewModel.state.value.ownerId,current.userId,current.syncCompleted)
    }
    // Chest points are added to the snapshot's points, so a newly opened or mirrored chest re-reads it.
    val chestState by leagues.chest.collectAsState()
    val chestVersion by leagues.chestVersion.collectAsState()
    LaunchedEffect(chestVersion) {if(chestVersion>0) viewModel.refresh()}
    DisposableEffect(lifecycle) {
        val observer=androidx.lifecycle.LifecycleEventObserver {_,event -> when(event) {
            androidx.lifecycle.Lifecycle.Event.ON_START -> viewModel.setForeground(true)
            androidx.lifecycle.Lifecycle.Event.ON_STOP -> viewModel.setForeground(false)
            androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {monetization.refresh();viewModel.refresh();if(!viewModel.account.value.busy && !viewModel.account.value.needsSignIn) leagues.refresh(viewModel.account.value.userId);viewModel.verifyAccount(5*60_000);LearningReminders.schedule(context);if(content.ready.value) content.refreshIfStale()}
            else -> {}
        }}
        lifecycle.addObserver(observer)
        onDispose {lifecycle.removeObserver(observer)}
    }
    if(!ready || !contentReady || snapshot.ownerId!=(account.userId?:"guest")) { Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) { TaleLoading() }; return }
    val startDestination=rememberSaveable {if(snapshot.onboardingDone) "main" else if(account.userId==null) "welcome" else "onboarding"}
    val nav=rememberNavController()
    fun plans(source: PaywallSource, story: String = "", preferred: Plan? = null) =
        "energy/${source.name}?story=$story&plan=${preferred?.name.orEmpty()}"
    LaunchedEffect(account.userId, account.needsSignIn, snapshot.onboardingDone, returnRoute.value) {
        if (account.userId != null && !account.needsSignIn && snapshot.onboardingDone) {
            returnRoute.value?.let { route ->
                if (nav.currentDestination?.route == "onboarding") nav.navigate("main") { popUpTo("onboarding") { inclusive = true } }
                returnRoute.value = null
                nav.navigate(route)
            }
        }
    }
    // An approval can arrive after leaving Play or after restarting the app. Never interrupt a reader.
    val currentEntry by nav.currentBackStackEntryAsState()
    LaunchedEffect(monetizationUi.receipt, currentEntry, snapshot.onboardingDone) {
        val receipt = monetizationUi.receipt as? Receipt.Purchased ?: return@LaunchedEffect
        if (snapshot.onboardingDone && currentEntry?.destination?.route in setOf("main", "account") &&
            monetizationUi.premium && !account.needsSignIn && account.userId != null && returnRoute.value == null) {
            nav.navigate(plans(PaywallSource.ACCOUNT, receipt.story.orEmpty()))
        }
    }
    fun completedExit(id: String, active: ()->Boolean, next: ()->Unit) {
        val expected=account.scope
        val entry=nav.currentBackStackEntry?.id
        if(!active() || viewModel.account.value.scope!=expected) return
        if(id !in viewModel.completedSessions.value || viewModel.writeError.value!=null) next()
        else if(BuildConfig.MONETIZATION_ENABLED) next()
        else ads.afterCompletion(id,{active() && viewModel.account.value.scope==expected && viewModel.writeError.value==null && nav.currentBackStackEntry?.id==entry},next)
    }
    fun dailyPlan() {selectedTab=0;nav.popBackStack("main",false)}
    // Asked only back on the home tab, never over a new round, the plans or an ad.
    fun practiceExit(id: String, active: ()->Boolean, next: ()->Unit) = completedExit(id,active) {
        val leaving=active()
        next()
        if(leaving) play?.onPracticeFinished(snapshot.storyProgress.values.count {it>=100}) {selectedTab==0 && nav.currentDestination?.route=="main"}
    }
    fun practice(ids: List<String>) {launchWords=ids;launchId=java.util.UUID.randomUUID().toString();selectedTab=2;nav.popBackStack("main",false)}
    var handledRequest by rememberSaveable {mutableLongStateOf(0L)}
    LaunchedEffect(dailyPlanRequest) {
        if(dailyPlanRequest>0 && dailyPlanRequest!=handledRequest && snapshot.onboardingDone) {dailyPlan();handledRequest=dailyPlanRequest}
    }
    // A returning account opens on onboarding before its first cloud pull; once the pulled profile marks it onboarded, leave without rewriting its preferences.
    LaunchedEffect(snapshot.onboardingDone) {
        if(snapshot.onboardingDone && nav.currentDestination?.route=="onboarding") nav.navigate("main") {popUpTo("onboarding") {inclusive=true}}
    }
    // Q6: a shared link opens its story page; a story this catalog does not have opens the library instead.
    // An unknown story waits for one catalog refresh first, since a cached catalog may predate a newly published story.
    // A learner still in onboarding sees the link once onboarding is done.
    // The request is cleared once handled, so switching accounts does not open it again.
    LaunchedEffect(storyLinkRequest,snapshot.onboardingDone) {
        val request=storyLinkRequest?:return@LaunchedEffect
        if(!snapshot.onboardingDone) return@LaunchedEffect
        val found=StoryLinks.resolve(request.storyId,{it in LearningContent.storyById}) {content.awaitRefresh()}
        onStoryLinkHandled(request)
        nav.popBackStack("main",false)
        if(found) nav.navigate("story/${request.storyId}") else selectedTab=1
    }
    val alerts=remember {TaleAlerts()}
    val writeRecovered=stringResource(R.string.alert_write_recovered)
    // A failed write stays in the error bar with its retry; recovering from it is confirmed, so the learner knows nothing was lost.
    var hadWriteError by remember {mutableStateOf(false)}
    LaunchedEffect(writeError) {
        if(writeError!=null) hadWriteError=true
        else if(hadWriteError) {alerts.success(writeRecovered);hadWriteError=false}
    }
    LaunchedEffect(content) {content.events.collect {event -> if(event.success) alerts.success(event.message) else alerts.error(event.message)}}
    // Celebrate the moments that keep a learner coming back: the daily goal and a growing streak.
    val goalText=stringResource(R.string.alert_daily_goal)
    val streakText=stringResource(R.string.alert_streak,snapshot.streak)
    var seenGoal by rememberSaveable {mutableStateOf(snapshot.dailyGoalReached)}
    var seenStreak by rememberSaveable {mutableIntStateOf(snapshot.streak)}
    // Milestone streaks (3, 7, 14, 30 …) get a full celebration, shown once per owner; other growth keeps the toast.
    val rewardContext=androidx.compose.ui.platform.LocalContext.current
    var milestone by rememberSaveable {mutableStateOf<Int?>(null)}
    LaunchedEffect(snapshot.dailyGoalReached,snapshot.streak) {
        // A learner who already had a long streak before this screen existed is not congratulated for an old milestone.
        GameRecords.seedStreak(rewardContext,snapshot.ownerId,seenStreak)
        val reached=GameRewards.milestoneReached(seenStreak,snapshot.streak,GameRecords.celebratedStreak(rewardContext,snapshot.ownerId))
        if(reached!=null) {GameRecords.celebrateStreak(rewardContext,snapshot.ownerId,reached);milestone=snapshot.streak}
        else if(snapshot.dailyGoalReached && !seenGoal) alerts.reward(goalText)
        else if(snapshot.streak>seenStreak && snapshot.streak>=2) alerts.reward(streakText)
        seenGoal=snapshot.dailyGoalReached;seenStreak=snapshot.streak
    }
    milestone?.let {StreakMilestoneDialog(it,snapshot.weeklyActivity,snapshot.frozenDays) {milestone=null}}
    // A freeze earned on the streak is handed over as a gift once, after any milestone celebration it came with.
    var freezeGift by rememberSaveable {mutableStateOf(false)}
    LaunchedEffect(snapshot.streakFreezes,snapshot.ownerId,snapshot.weeklyActivity.isEmpty()) {
        // The empty first snapshot is not the learner's, so it must not reset the count the gift compares against.
        if(snapshot.weeklyActivity.isEmpty()) return@LaunchedEffect
        if(GameRecords.freezeGained(rewardContext,snapshot.ownerId,snapshot.streakFreezes)) freezeGift=true
    }
    if(freezeGift && milestone==null) FreezeGiftDialog {freezeGift=false}
    // League changes since the last read: a climb or new XP gets a toast, and a finished week gets its result once.
    var leagueResult by rememberSaveable {mutableStateOf<Pair<Int,Int>?>(null)}
    var leagueOutcome by rememberSaveable {mutableStateOf("")}
    LaunchedEffect(leagueState,leagueUser) {
        val ready=leagueState as? LeagueUi.Ready ?: return@LaunchedEffect
        val user=leagueUser ?: return@LaunchedEffect
        if(ready.busy) return@LaunchedEffect
        val standing=ready.standing
        val previous=LeagueMemory.remember(rewardContext,user,standing)
        val me=standing.me
        if(me!=null && previous!=null && previous.weekStart==standing.weekStart) {
            if(me.rank<previous.rank) alerts.reward(rewardContext.getString(R.string.league_rank_up,me.rank))
            else if(me.xp>previous.xp) alerts.success(rewardContext.getString(R.string.league_xp_gain,me.xp-previous.xp,me.rank))
        }
        standing.lastWeek?.let {last -> if(LeagueMemory.firstResultView(rewardContext,user,standing.weekStart)) {leagueResult=last.rank to standing.tier;leagueOutcome=last.outcome}}
    }
    leagueResult?.let {(rank,tier) -> LeagueResultDialog(leagueOutcome,rank,tier) {leagueResult=null}}
    // A freeze spent on yesterday is said once, so a kept streak is not a mystery.
    val freezeUsed=stringResource(R.string.streak_freeze_used)
    LaunchedEffect(snapshot.frozenDays,snapshot.ownerId) {
        val yesterday=LearningPolicy.previousDay(System.currentTimeMillis())
        if(yesterday in snapshot.frozenDays && GameRecords.noteFreezeShown(rewardContext,snapshot.ownerId,yesterday)) alerts.show(freezeUsed,TaleAlertKind.Info)
    }
    TaleAlertHost(alerts) {
    LearningWriteHost(writeError,viewModel::retryLearningWrites) {
        val opensOffline=remember(monetizationUi.energy,monetizationUi.policyEnabled,account.userId) {
            {story: String -> monetizationUi.opensOffline(story,account.userId==null)}
        }
        androidx.compose.runtime.CompositionLocalProvider(LocalOpensOffline provides opensOffline, com.yurken.englishtales.ads.LocalPremium provides monetizationUi.premium) {
        NavHost(navController=nav,startDestination=startDestination,enterTransition={taleEnter},exitTransition={taleExit},popEnterTransition={talepopEnter},popExitTransition={talePopExit}) {
            composable("welcome") {WelcomeScreen(account,onGuest={nav.navigate("onboarding") {popUpTo("welcome") {inclusive=true}}},onEmail={nav.navigate("account")},onGoogle=::google)}
            composable("onboarding") { OnboardingScreen { level,genre,goal -> viewModel.completeOnboarding(level,genre,goal); nav.navigate("main") { popUpTo("onboarding") { inclusive=true } };if (returnRoute.value == null) LearningContent.recommendedStory(level,genre)?.let {nav.navigate("reader/${it.id}")} } }
            composable("main") {
                // The column takes the status bar inset, so the tabs' Scaffold does not pad it a second time under the connection bar.
                val contentStatus by content.status.collectAsState()
                val library=LibraryActions(refreshing=contentStatus.busy && contentStatus.downloading==null,onRefresh={content.refresh(userInitiated=true)},onDownloads={nav.navigate("downloads")})
                Column(Modifier.fillMaxSize().statusBarsPadding()) {
                    if(BuildConfig.MONETIZATION_ENABLED && selectedTab!=2) EnergyStatusButton(monetization) {nav.navigate(plans(PaywallSource.BAR))}
                    if(selectedTab==1) ContentConnectionBar(content)
                    Box(Modifier.weight(1f)) {
                        MainTabs(snapshot,selectedTab,{selectedTab=it},onOpenStory={nav.navigate("story/$it")},onOpenWords={nav.navigate("words")},onLessonComplete=viewModel::completeLesson,onWordReviewed={id,correct -> viewModel.reviewWord(id,correct)},onRead={id -> val revision=snapshot.resumeRevision(id); nav.navigate("reader/$id"+(revision?.let {"?revision=$it"}?:""))},onPractice=::practice,onSettings={nav.navigate("settings")},onAccount={nav.navigate("account")},launchId=launchId,launchWords=launchWords,onLaunchConsumed={launchId=null},onDailyPlan=::dailyPlan,onSessionStart={id,kind,count ->viewModel.beginSession(id,kind,count,null)},onCheckpoint=viewModel::checkpointSession,onSessionAbandoned=viewModel::abandonSession,onCompletedExit=::practiceExit,library=library,onMemoryCheck={nav.navigate("memory-check")},
                            league={modifier -> LeagueCard(leagueState,onOpen={nav.navigate("league")},onAccount={nav.navigate("account")},modifier=modifier)},
                            quests={modifier -> DailyQuestsCard(snapshot,chestState,onOpenChest={leagues.openChest(snapshot.ownerId,leagueUser,LearningPolicy.dayKey(System.currentTimeMillis())) {
                                    // A queued rerun completes before retrying; a sync that cannot be requested gives a timely failure.
                                    val ticket=viewModel.syncForChest()
                                    if(ticket==null) leagues.failChestSync() else {
                                        leagues.waitForChestSync(ticket-1)
                                        leagues.retryChest(snapshot.ownerId,leagueUser,viewModel.account.value.syncCompleted)
                                    }}},
                                onDismissChest=leagues::dismissChest,modifier=modifier)})
                    }
                }
            }
            composable("story/{storyId}",arguments=listOf(navArgument("storyId") { type=NavType.StringType })) { entry ->
                LearningContent.storyById[entry.arguments?.getString("storyId")]?.let { story ->
                    StoryDetailScreen(story,snapshot.progressFor(story),onBack={nav.popBackStack()},onRead={nav.navigate("reader/${story.id}")},onListen={nav.navigate("reader/${story.id}?listen=true")},onTabSelected={selectedTab=it; nav.popBackStack("main",false)},content=content,
                        favorite=story.id in snapshot.favoriteStoryIds,onToggleFavorite={viewModel.toggleFavorite(story.id)},
                        newWords=if(snapshot.knownWordCount>0) remember(story.revisionId,snapshot.wordStages) {StoryDifficulty.estimate(story,snapshot.wordStages)}?.newWords else null)
                }
            }
            composable("reader/{storyId}?listen={listen}&revision={revision}&line={line}",arguments=listOf(navArgument("line") {defaultValue=""},navArgument("storyId") {type=NavType.StringType},navArgument("listen") {type=NavType.BoolType;defaultValue=false},navArgument("revision") {type=NavType.StringType;defaultValue=""})) { entry ->
                val storyId = entry.arguments?.getString("storyId")
                val requestedLine = entry.arguments?.getString("line")?.takeIf { it.isNotEmpty() }
                val retainedRevision = entry.savedStateHandle.get<String>("reader_revision") ?: entry.arguments?.getString("revision")?.takeIf {it.isNotBlank()}
                val initial = retainedRevision?.let(LearningContent::revision) ?: LearningContent.storyById[storyId]
                var selectedStory by remember(entry) { mutableStateOf(initial?.takeIf { it.sentences.isNotEmpty() }) }
                LaunchedEffect(entry) { if (initial != null && (selectedStory == null || content.repository.needsLanguageRepair(initial))) content.download(initial) { selectedStory = it } }
                if (selectedStory == null) {
                    ContentDownloadScreen(content,initial,onBack={nav.popBackStack()},onReady={selectedStory=it})
                }
                selectedStory?.let { story ->
                    ReaderEnergyAccess(monetization,story.id,account.userId==null || account.needsSignIn,
                        onAccount={returnRoute.value="reader/${story.id}?revision=${story.revisionId}&line=${android.net.Uri.encode(requestedLine.orEmpty())}"; nav.navigate("account")},
                        onPlans={nav.navigate(plans(PaywallSource.LIMIT, story.id))},
                        onOpened={id -> nav.navigate("reader/$id") { popUpTo(entry.destination.id) { inclusive=true } }},
                        onBack={nav.popBackStack()}) {
                    LaunchedEffect(story.revisionId) {entry.savedStateHandle["reader_revision"]=story.revisionId}
                    DisposableEffect(story) { LearningContent.pin(story); onDispose { LearningContent.unpin(story) } }
                    val sessionId=rememberSaveable(story.revisionId) {java.util.UUID.randomUUID().toString()}
                    LaunchedEffect(sessionId) {viewModel.startReading(story.id);viewModel.beginSession(sessionId,"reading",0,story.id)}
                    fun exit() {viewModel.abandonSession(sessionId);nav.popBackStack()}
                    androidx.activity.compose.BackHandler {exit()}
                    ReaderScreen(story,snapshot,onBack={exit()},onSaveWord=viewModel::toggleWord,onProgress={percent,sentence ->viewModel.updateProgress(story.id,percent,sentence)},autoListen=entry.arguments?.getBoolean("listen")==true && entry.savedStateHandle.get<Boolean>("reader_listen_handled")!=true,onComplete={millis ->viewModel.completeReading(story.id,sessionId,millis);nav.navigate("reading-result/${story.id}?revision=${story.revisionId}&session=$sessionId") {popUpTo(entry.destination.id) {inclusive=true}}},onHintDismiss={viewModel.dismissReaderHint()},sessionId=sessionId,onCheckpoint=viewModel::checkpointSession,onOpenWords={entry.savedStateHandle["reader_listen_handled"]=true;nav.navigate("words")},onSaveGlossaryWord=viewModel::toggleGlossaryWord,focusLine=requestedLine, onStoryLookup=viewModel::lookupInStory)
                }
            }
            }
            composable("energy/{source}?story={story}&plan={plan}", arguments=listOf(
                navArgument("story") { defaultValue = "" }, navArgument("plan") { defaultValue = "" }
            )) { entry ->
                val source = PaywallSource.valueOf(checkNotNull(entry.arguments?.getString("source")))
                val story = entry.arguments?.getString("story").orEmpty()
                val preferred = Plan.entries.find { it.name == entry.arguments?.getString("plan") }
                EnergyScreen(monetization, account.userId == null || account.needsSignIn, source, preferred,
                    story.ifBlank { null }, onAccount = { plan ->
                        returnRoute.value = plans(source, story, plan)
                        nav.navigate("account")
                    }, onBack = { nav.popBackStack() }, onRead = { id ->
                        // Replace the refused reader too, so its saved denial cannot swallow the first tap.
                        val previous = nav.previousBackStackEntry?.takeIf {
                            it.destination.route?.startsWith("reader/") == true && it.arguments?.getString("storyId") == id
                        }
                        val listen = previous?.arguments?.getBoolean("listen") == true
                        val revision = previous?.arguments?.getString("revision").orEmpty()
                        val line = android.net.Uri.encode(previous?.arguments?.getString("line").orEmpty())
                        if (id in LearningContent.storyById) nav.navigate("reader/$id?listen=$listen&revision=$revision&line=$line") {
                            popUpTo(previous?.destination?.id ?: entry.destination.id) { inclusive = true }
                        } else dailyPlan()
                    })
            }
            composable("reading-result/{storyId}?revision={revision}&session={session}",arguments=listOf(navArgument("session") {type=NavType.StringType;defaultValue=""},navArgument("storyId") {type=NavType.StringType},navArgument("revision") {type=NavType.StringType;defaultValue=""})) {entry ->
                androidx.activity.compose.BackHandler {dailyPlan()}
                val session = entry.arguments?.getString("session").orEmpty()
                val first by viewModel.firstReadingSession.collectAsState()
                var dismissed by rememberSaveable(session) { mutableStateOf(false) }
                val finished=snapshot.storyProgress.values.count {it>=100}
                LaunchedEffect(finished) {play?.onStoryFinished(finished) {nav.currentBackStackEntry?.id==entry.id}}
                (entry.arguments?.getString("revision")?.let(LearningContent::revision) ?: LearningContent.storyById[entry.arguments?.getString("storyId")])?.let {story -> ReadingResultScreen(story,snapshot,onPractice={ids ->
                    val newWords=ids.filterNot {it in snapshot.savedWordIds}
                    if(newWords.isNotEmpty()) viewModel.saveWords(newWords)
                    practice(ids)
                },onDailyPlan={completedExit(entry.arguments?.getString("session").orEmpty(),{true},::dailyPlan)},onBack=::dailyPlan, invitation = {
                    val trailSession by viewModel.trailCompletion.collectAsState()
                    if (trailSession == session) ChunkyButton(stringResource(R.string.memory_trail), {
                        if (!nav.popBackStack("word-trail", false)) nav.navigate("word-trail") {
                            popUpTo(entry.destination.id) { inclusive = true }
                        }
                    }, Modifier.fillMaxWidth())
                    if (BuildConfig.MONETIZATION_ENABLED && PremiumBilling.configured && finished <= 1 &&
                        showInvitation(session, first, dismissed, monetizationUi, System.currentTimeMillis())) {
                        FirstStoryCard(open = { dismissed = true; nav.navigate(plans(PaywallSource.FIRST_STORY)) },
                            dismiss = { dismissed = true })
                    }
                }) }
            }
            composable("settings") {LearningSettingsScreen(snapshot,onBack={nav.popBackStack()},onSave={level,genre,goal,name ->viewModel.updatePreferences(level,genre,goal,name);nav.popBackStack()})}
            composable("downloads") {ContentDownloadsScreen(content,onBack={nav.popBackStack()})}
            composable("account") {
                fun leaveAccount() { returnRoute.value = null; nav.popBackStack() }
                androidx.activity.compose.BackHandler { leaveAccount() }
                AccountScreen(account,onBack=::leaveAccount, premium = {
                    if (BuildConfig.MONETIZATION_ENABLED && returnRoute.value == null) {
                        PremiumDetails(monetizationUi)
                        if (monetizationUi.purchasePending)
                            EnergyButton(R.string.energy_refresh, "check_pending", monetization::verifyPremium, !monetizationUi.busy)
                        else if (monetizationUi.canOffer && PremiumBilling.configured)
                            EnergyButton(R.string.p_plans, "account_plans", { nav.navigate(plans(PaywallSource.ACCOUNT)) })
                    }
                },onSignIn=viewModel::signIn,onSignOut=viewModel::signOut,onGoogle=::google,onTransfer=viewModel::transferGuestProgress,onSync=viewModel::syncNow,onResolvePreferences=viewModel::resolvePreferences,onSignUp=viewModel::signUp,onRecovery=viewModel::requestRecovery,onCompleteCode=viewModel::completeEmailCode,onResendCode=viewModel::resendEmailCode,onCancelCode=viewModel::cancelEmailCode,onDeleteAccount={if(!account.busy && !account.needsSignIn && account.userId!=null) {leagues.accountChanged(null);viewModel.deleteAccount()}},onGuest={
                returnRoute.value = null
                if(snapshot.onboardingDone) nav.popBackStack() else nav.navigate("onboarding") {popUpTo("welcome") {inclusive=true}}
            })}
            composable("league") {LeagueScreen(leagueState,snapshot.displayName,onBack={nav.popBackStack()},onRefresh={leagues.refresh(leagueUser)},
                onOptOut={leagues.setOptedOut(leagueUser,it)},onSettings={nav.navigate("settings")},
                onSaveName={name -> viewModel.updatePreferences(snapshot.level,snapshot.preferredGenre,snapshot.dailyGoal,name)},
                friends=friendState,friendActions=FriendActions({leagues.refreshFriends(leagueUser)},{leagues.createCode(leagueUser)},
                    {leagues.addFriend(leagueUser,it)},{leagues.removeFriend(leagueUser,it)},{leagues.reportName(leagueUser,it)}))}
            for (trail in listOf(true, false)) {
                composable(if (trail) "word-trail" else "memory-check") {
                    MemoryScreen(trail, snapshot, account.scope, viewModel, monetization, monetizationUi,
                        onBack = { nav.popBackStack() },
                        onBrowse = { selectedTab = 1; nav.popBackStack("main", false) },
                        onPlans = { nav.navigate(plans(if (trail) PaywallSource.TRAIL else PaywallSource.MEMORY)) },
                        onRead = { story, line ->
                            nav.navigate("reader/${story.id}?revision=${story.revisionId}&line=${android.net.Uri.encode(line.orEmpty())}")
                        })
                }
            }
            composable("words") { SavedWordsScreen(snapshot,onBack={nav.popBackStack()},onRemoveWord=viewModel::removeWord,onBrowse={selectedTab=1;nav.popBackStack("main",false)},onReview=::practice,onTrail={nav.navigate("word-trail")},onLevels={nav.navigate("level-words")}) }
            composable("level-words") { LevelWordsScreen(snapshot,onBack={nav.popBackStack()},onAdd=viewModel::addWords,onPractice=::practice) }
        }
        }
    }
    }
}

@Composable
internal fun MainTabs(snapshot: LearningSnapshot, selectedTab: Int, onTabSelected: (Int)->Unit, onOpenStory: (String)->Unit,onOpenWords: ()->Unit,onLessonComplete: (Int,String,String,Int,Long)->Unit,onWordReviewed: (String,Boolean)->Unit,onRead: (String)->Unit,onPractice: (List<String>)->Unit,onSettings: ()->Unit,onAccount: ()->Unit,launchId: String?,launchWords: List<String>,onLaunchConsumed: ()->Unit,onDailyPlan: ()->Unit,onSessionStart: (String,String,Int)->Unit,onCheckpoint: (String,Long)->Unit,onSessionAbandoned: (String)->Unit,onCompletedExit: (String,()->Boolean,()->Unit)->Unit,library: LibraryActions?=null,league: (@Composable (Modifier)->Unit)?=null,quests: (@Composable (Modifier)->Unit)?=null,onMemoryCheck: ()->Unit={}) {
    var matchLaunch by rememberSaveable {mutableStateOf<String?>(null)}
    // What the home page asked Play to open: the quick match, "wheel", "snow", "pip", or "scene:<id>" for an animated story.
    var launchGame by rememberSaveable {mutableStateOf("match")}
    var practicing by remember { mutableStateOf(false) }
    // Each tab keeps its saved state while another tab is shown: a reminder or widget tap mid-practice must not drop the session.
    val tabs=rememberSaveableStateHolder()
    Scaffold(containerColor=TaleBackground,bottomBar={ if(!practicing) TalesBottomBar(selectedTab,onTabSelected) }) { padding ->
        // Tabs cross-fade instead of cutting; the practice tab keeps its running session state.
        TaleSwitch(selectedTab) { tab -> tabs.SaveableStateProvider(tab) { when(tab) {
            0 -> StudyScreen(snapshot,onOpenStory,onOpenWords,padding,onRead,onPractice,league,quests,onPlay={launchGame="match";matchLaunch=java.util.UUID.randomUUID().toString();onTabSelected(2)},
                onScene={id -> launchGame="scene:$id";matchLaunch=java.util.UUID.randomUUID().toString();onTabSelected(2)},
                onGame={game -> launchGame=game;matchLaunch=java.util.UUID.randomUUID().toString();onTabSelected(2)})
            1 -> CatalogScreen(snapshot,onOpenStory,padding,library)
            2 -> PracticeScreen(snapshot,onLessonComplete,onWordReviewed,padding,onSessionStart,onCheckpoint,onSessionAbandoned,onSessionActive={practicing=it},launchId=matchLaunch?:launchId,launchMode=if(matchLaunch!=null) launchGame else "ladder",launchWordIds=launchWords,onLaunchConsumed={matchLaunch=null;onLaunchConsumed()},onDailyPlan=onDailyPlan,onCompletedExit=onCompletedExit,quests=quests,onMemoryCheck=onMemoryCheck)
            else -> ProfileScreen(snapshot,onOpenWords,padding,onSettings,onAccount,league)
        } } }
    }
}
