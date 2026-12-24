package com.yurken.englishtales.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.yurken.englishtales.R
import com.yurken.englishtales.data.*
import com.yurken.englishtales.monetization.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File

/**
 * Renders every main screen on a 390 x 844 dp phone and saves it as a picture, so the app can be
 * compared screen by screen with the design canvas. It checks nothing; CI keeps the pictures.
 */
class DesignGalleryTest {
    @get:Rule val compose=createComposeRule()
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var story: Story
    private lateinit var words: List<WordInfo>
    private lateinit var snapshot: LearningSnapshot

    @Before fun content() {
        LearningContent.initialize(context)
        story=LearningContent.stories.first {it.sentences.size>8}
        words=LearningContent.words.take(10)
        val ids=words.map {it.id}
        val week=listOf("Pt","Sa","Ça","Pe","Cu","Ct","Pz").mapIndexed {i,day -> DailyActivity("2026-10-${20+i}",day,if(i in 3..5) 1 else 0)}
        snapshot=LearningSnapshot(lastStoryId=story.id,storyProgress=mapOf(story.id to 42),points=125,streak=3,
            savedWordIds=ids.toSet(),dueWordIds=ids.take(7),readerHintSeen=true,weeklyActivity=week,displayName="Oğuz")
    }

    @Test fun g01_language() = shot("01-dil") {LanguageWelcomeScreen(initialTag="tr") {}}
    @Test fun g02_welcome() = shot("02-karsilama") {WelcomeScreen(AccountState(),{},{},{})}
    @Test fun g03_level() = shot("03-seviye",tap=listOf(R.string.baslayalim)) {OnboardingScreen(analyticsControls={}) {_,_,_->}}
    @Test fun g04_placement() = shot("04-seviye-testi",tap=listOf(R.string.placement_start)) {PlacementScreen({},{})}
    @Test fun g05_study() = shot("05-calis") {Scaffold(bottomBar={TalesBottomBar(0) {}}) {StudyScreen(snapshot,{},{},it,{},{},onPlay={})}}
    @Test fun g06_library() = shot("06-oku") {Scaffold(bottomBar={TalesBottomBar(1) {}}) {CatalogScreen(snapshot,{},it)}}
    @Test fun g07_detail() = shot("07-hikaye") {StoryDetailScreen(story,42,{},{},{},{})}
    @Test fun g08_reader() = shot("08-okuyucu") {ReaderScreen(story,snapshot,onBack={},onSaveWord={},onProgress={_,_->},
        onComplete={},onHintDismiss={},sessionId="gallery",onCheckpoint={_,_->})}
    @Test fun g09_readingResult() = shot("09-okuma-sonucu") {ReadingResultScreen(story,snapshot,{},{})}
    @Test fun g10_words() = shot("10-kelimelerim") {SavedWordsScreen(snapshot,{},{},onReview={})}
    @Test fun g11_play() = shot("11-oyna") {Scaffold(bottomBar={TalesBottomBar(2) {}}) {PracticeScreen(snapshot,{_,_,_,_,_->},{_,_->},it,{_,_,_->},{_,_->},{},quests={m -> DailyQuestsCard(snapshot,ChestUi.Idle,{},{},m)})}}
    @Test fun g12_match() = shot("12-eslestir") {MatchingGame(words.take(5),1,snapshot.savedWordIds,PaddingValues(),{_,_->},{},{},{},snapshot)}
    @Test fun g13_cards() = shot("13-kartlar") {FlashcardGame(words,1,snapshot.savedWordIds,PaddingValues(),{_,_->},{},{},{},snapshot)}
    @Test fun g14_gameResult() = shot("14-oyun-sonucu") {GameResult("Eşleştirme",45,PaddingValues(),{},{},snapshot,9,10)}
    @Test fun g15_profile() = shot("15-profil") {Scaffold(bottomBar={TalesBottomBar(3) {}}) {ProfileScreen(snapshot,{},it,{},league={m -> LeagueCard(LeagueUi.Ready(LeagueStanding(2,"2026-10-26",System.currentTimeMillis()+3*86_400_000L,true,false,5,2,
        listOf(LeagueMember(1,"Ayşe",620,false,"a"),LeagueMember(4,"Sen",480,true,"me")),null)),{},{},m)})}}
    @Test fun g16_league() = shot("16-lig") {
        val names=listOf("Ayşe" to 620,"Mert" to 540,"Deniz" to 515,"Sen" to 480,"Elif" to 470,"Can" to 120,"Zeynep" to 90)
        val members=names.mapIndexed {i,(name,xp) -> LeagueMember(i+1,name,xp,name=="Sen","m$i")}
        LeagueScreen(LeagueUi.Ready(LeagueStanding(2,"2026-10-26",System.currentTimeMillis()+3*86_400_000L,true,false,5,2,members,null)),"Oğuz",{},{},{},{})
    }
    @Test fun g17_chest() = shot("17-sandik") {RewardSpotlightPage(context.getString(R.string.quests_reward_title),
        context.getString(R.string.quests_reward_bonus,30)+"\n"+context.getString(R.string.quests_reward_league),context.getString(R.string.anladim),TaleYellow,{},dark=true) {ChestRewardHero(30)}}
    @Test fun g18_streak() = shot("18-seri-kutlama") {StreakMilestoneDialog(7,snapshot.weeklyActivity,emptySet(),inWindow=false) {}}
    @Test fun g19_settings() = shot("19-ayarlar") {LearningSettingsScreen(snapshot,{},{_,_,_,_->})}
    @Test fun g20_account() = shot("20-hesap") {AccountScreen(AccountState(),{},{_,_->},{})}
    @Test fun g21_empty() = shot("21-bos-durum") {SavedWordsScreen(LearningSnapshot(),{},{},onBrowse={})}
    @Test fun g22_sceneLine() = scene("22-scene-line", "show")
    @Test fun g23_sceneChoice() = scene("23-scene-choice", "hat")
    @Test fun g24_sceneResult() = scene("24-scene-result", null)

    private val passes = EnergyState(0, 0, System.currentTimeMillis() + 3_600_000)
    private val monthly = PremiumOffer(Plan.MONTHLY, StorePrice(39_990_000, "TRY", "₺39,99"))
    private val yearly = PremiumOffer(Plan.YEARLY, StorePrice(309_990_000, "TRY", "₺309,99"))
    private val plans = MonetizationUi(true, passes, offersLoaded = true, offers = listOf(monthly, yearly))
    private val member = plans.copy(energy = passes.copy(premiumUntil = System.currentTimeMillis() + 30 * 86_400_000L))
    private fun premium(name: String, ui: MonetizationUi, guest: Boolean = false, height: Int = 1500) =
        shot(name, height = height) { EnergyScreenContent(ui, guest, true, EnergyScreenActions(), adAvailable = true) }

    @Test fun g40_premiumPlans() = premium("40-premium-plans", plans)
    @Test fun g41_premiumTrialGuest() = premium("41-premium-trial-guest",
        plans.copy(offers = listOf(monthly, yearly.copy(free = java.time.Period.ofDays(7)))), guest = true, height = 1700)
    @Test fun g42_premiumWelcome() = premium("42-premium-welcome", member.copy(receipt = Receipt.Purchased(null)), height = 844)
    @Test fun g43_premiumPending() = premium("43-premium-pending", plans.copy(purchasePending = true), height = 844)
    @Test fun g44_passLimit() = shot("44-pass-limit") {
        AccessContent(true, false, plans.copy(energy = passes.copy(unlocked = setOf(LearningContent.stories.first().id))),
            false, true, true, EnergyScreenActions())
    }
    @Test fun g45_firstStoryCard() = shot("45-first-story-card", height = 260) { FirstStoryCard({}, {}) }

    private fun memory(name: String, height: Int = 844, screen: @Composable MemoryFixture.() -> Unit) {
        val fixture = MemoryFixture()
        shot(name, height = height) { fixture.screen() }
    }

    @Test fun g50_pick() = memory("50-trail-words") { TrailScreen(empty, selection, MemoryAccess.Sample, actions) }
    @Test fun g51_list() = memory("51-trail-list", 1300) { TrailScreen(listed, selection, MemoryAccess.Plans, actions) }
    @Test fun g52_empty() = memory("52-trail-empty") { TrailScreen(empty, noWords, MemoryAccess.Open, actions) }
    @Test fun g53_start() = memory("53-memory-ready") { CheckScreen(empty, catalog, questions, now, MemoryAccess.Sample, actions) }
    @Test fun g54_wait() = memory("54-memory-early") { CheckScreen(empty, catalog, emptyList(), now, MemoryAccess.Open, actions) }
    @Test fun g55_gap() = memory("55-memory-gap") { MemoryRound(run, actions, fixedMemoryVoice()) }
    @Test fun g56_audio() = memory("56-memory-listen") { MemoryRound(listening, actions, fixedMemoryVoice()) }
    @Test fun g57_feedback() = memory("57-memory-feedback", 1080) { MemoryRound(feedback.run!!, actions, fixedMemoryVoice()) }
    @Test fun g58_result() = memory("58-memory-result", 1720) { CheckScreen(complete, catalog, null, now, MemoryAccess.Plans, actions) }
    @Test fun g59_compare() = memory("59-memory-compare", 1720) { CheckScreen(compared, catalog, questions, now, MemoryAccess.Open, actions) }

    @Test fun g25_scoopsStart() = board("25", "scoops", "start")
    @Test fun g26_scoopsMistake() = board("26", "scoops", "mistake", "choc", "berry")
    @Test fun g27_scoopsSuccess() = board("27", "scoops", "success", "lemon", "berry")
    @Test fun g28_shutterStart() = board("28", "shutter", "start")
    @Test fun g29_shutterMistake() = board("29", "shutter", "mistake", "7")
    @Test fun g30_shutterSuccess() = board("30", "shutter", "success", "3")
    @Test fun g31_airmailStart() = board("31", "airmail", "start")
    @Test fun g32_airmailMistake() = board("32", "airmail", "mistake", "castle", "light")
    @Test fun g33_airmailSuccess() = board("33", "airmail", "success", "castle", "tent")

    private fun snow(name: String, step: Int, level: SnowLevel = SnowLevel.A1, height: Int = 844, lives: Int = 2) {
        val ladders = SnowLadders.parse(context.assets.open("ladders/snow.json").bufferedReader().use { it.readText() })
        val run = SnowRun(ladders.stages.getValue(level).last(), step = step, score = step * 125, lives = lives)
        val results = SnowResults(context, "gallery")
        shot(name, height = height) {
            if (run.finished) SnowSummit(run, 4, 900, ladders, PaddingValues(), {}, {}, {})
            else SnowClimb(run, level, 11, ladders, results, PaddingValues(), {}, {}, {})
        }
    }
    @Test fun g60_snowStages() = shot("60-snow-stages") { SnowStages(SnowLevel.A1, 12, SnowResults(context, "gallery"), PaddingValues(), {}, {}, {}) }
    @Test fun g61_snowStart() = snow("61-snow-start", 0, lives = 3)
    @Test fun g62_snowMiddle() = snow("62-snow-middle", 3)
    @Test fun g63_snowFree() = snow("63-snow-b2", 4, SnowLevel.B2)
    @Test fun g64_snowSummit() = snow("64-snow-summit", 10, height = 1100)
    @Test fun g65_snowOut() = snow("65-snow-out", 7, lives = 0)
    @Test fun g66_snowCamp() = snow("66-snow-camp", 5, SnowLevel.B1)

    @Test fun g67_levelWords() = shot("67-level-words") { LevelWordsScreen(snapshot, {}, {}, {}) }
    @Test fun g68_levelWordSet() {
        shot("68-level-word-set") { LevelWordsScreen(snapshot, {}, {}, {}) }
        compose.onAllNodesWithTag("word_set")[1].performClick()
        compose.waitForIdle()
        save("68-level-word-set")
    }

    private fun board(number: String, id: String, state: String, vararg answer: String) {
        val game = context.assets.boardRound(id)
        val art = context.assets.boardArt(game)
        val start = BoardRun(game)
        val run = if (answer.isEmpty()) start else start.edit(answer.toList()).submit()
        val results = SceneResults(context, "gallery", "gallery_boards").apply { sound = false }
        shot("$number-$id-$state") { BoardPlayer(run, art, PaddingValues(), results, still = true) {} }
    }

    private fun scene(name: String, target: String?) {
        val episode = context.assets.sceneEpisode("the_magic_box")
        val art = context.assets.sceneArt(episode)
        var run = SceneRun(episode, 17)
        while (run.node?.id != target) {
            check(!run.finished)
            run = if (run.options.isEmpty()) run.advance() else run.choose(run.options.single { it.correct }.id)
        }
        shot(name) {
            if (run.finished) SceneResult(run, art, PaddingValues(), {}, {})
            else ScenePresentation(run, requireNotNull(run.node), art, PaddingValues(), sound = true)
        }
    }

    // Tall twins of the screens that scroll, so what sits below the fold is compared too.
    @Test fun g05_studyFull() = shot("05-calis-tam",height=2400) {Scaffold(bottomBar={TalesBottomBar(0) {}}) {StudyScreen(snapshot,{},{},it,{},{},onPlay={})}}
    @Test fun g06_libraryFull() = shot("06-oku-tam",height=2400) {Scaffold(bottomBar={TalesBottomBar(1) {}}) {CatalogScreen(snapshot,{},it)}}
    @Test fun g07_detailFull() = shot("07-hikaye-tam",height=2400) {StoryDetailScreen(story,42,{},{},{},{})}
    @Test fun g09_readingResultFull() = shot("09-okuma-sonucu-tam",height=2400) {ReadingResultScreen(story,snapshot,{},{})}
    @Test fun g10_wordsFull() = shot("10-kelimelerim-tam",height=2400) {SavedWordsScreen(snapshot,{},{},onReview={})}
    @Test fun g11_playFull() = shot("11-oyna-tam",height=2400) {Scaffold(bottomBar={TalesBottomBar(2) {}}) {PracticeScreen(snapshot,{_,_,_,_,_->},{_,_->},it,{_,_,_->},{_,_->},{},quests={m -> DailyQuestsCard(snapshot,ChestUi.Idle,{},{},m)})}}
    @Test fun g15_profileFull() = shot("15-profil-tam",height=2400) {Scaffold(bottomBar={TalesBottomBar(3) {}}) {ProfileScreen(snapshot,{},it,{},league={m -> LeagueCard(LeagueUi.Ready(LeagueStanding(2,"2026-10-26",System.currentTimeMillis()+3*86_400_000L,true,false,5,2,
        listOf(LeagueMember(1,"Ayşe",620,false,"a"),LeagueMember(4,"Sen",480,true,"me")),null)),{},{},m)})}}
    @Test fun g16_leagueFull() = shot("16-lig-tam",height=2400) {
        val names=listOf("Ayşe" to 620,"Mert" to 540,"Deniz" to 515,"Sen" to 480,"Elif" to 470,"Can" to 120,"Zeynep" to 90)
        val members=names.mapIndexed {i,(name,xp) -> LeagueMember(i+1,name,xp,name=="Sen","m$i")}
        LeagueScreen(LeagueUi.Ready(LeagueStanding(2,"2026-10-26",System.currentTimeMillis()+3*86_400_000L,true,false,5,2,members,null)),"Oğuz",{},{},{},{})
    }
    @Test fun g19_settingsFull() = shot("19-ayarlar-tam",height=2400) {LearningSettingsScreen(snapshot,{},{_,_,_,_->})}
    @Test fun g20_accountFull() = shot("20-hesap-tam",height=2400) {AccountScreen(AccountState(),{},{_,_->},{})}

    private fun shot(name: String, tap: List<Int> = emptyList(), height: Int = 844, screen: @Composable () -> Unit) {
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(390.dp,height.dp))) {EnglishTalesTheme(dark=false) {screen()}}
        }
        compose.waitForIdle()
        tap.forEach {compose.onNodeWithText(context.getString(it)).performScrollTo().performClick();compose.waitForIdle()}
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        save(name)
    }

    private fun save(name: String) {
        val image=compose.onAllNodes(isRoot()).onLast().captureToImage().asAndroidBitmap()
        // Phone-width pictures keep the CI log that carries them small.
        val small=Bitmap.createScaledBitmap(image,390,image.height*390/image.width,true)
        val dir=InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")?.let {File(it)}
            ?: File(context.getExternalFilesDir(null),"gallery")
        File(dir,"gallery").apply {mkdirs()}.resolve("$name.jpg").outputStream().use {small.compress(Bitmap.CompressFormat.JPEG,82,it)}
    }
}
