package com.yurken.englishtales.data

import com.yurken.englishtales.AppLanguage
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import org.json.JSONObject
import java.util.UUID
import java.text.SimpleDateFormat
import java.util.Calendar
import com.yurken.englishtales.analytics.*

data class LearningSnapshot(
    val savedWordIds: Set<String> = emptySet(),
    val wordStates: Map<String,String> = emptyMap(),
    val storyProgress: Map<String,Int> = emptyMap(),
    val points: Int = 0, val streak: Int = 0, val completedLessons: Int = 0,
    val onboardingDone: Boolean = false, val level: String = "A1", val preferredGenre: String = "Günlük yaşam",
    val dailyGoal: Int = 1, val todaySessions: Int = 0, val todayReadings: Int = 0,
    val dueWordIds: List<String> = emptyList(), val nextReviewAt: Long? = null,
    val weeklyActivity: List<DailyActivity> = emptyList(), val badges: Set<String> = emptySet(),
    val lastStoryId: String? = null, val readerHintSeen: Boolean = false, val displayName: String = "Okuyucu",
    val readingPositions: Map<String,ReadingPosition> = emptyMap(), val activeSessionMillis: Map<String,Long> = emptyMap(),
    val ownerId: String = "guest",
    /** F01: saved, not yet known words missed recently, most troublesome first ([ReviewFocus]). */
    val weakWordIds: List<String> = emptyList(),
    /** F09: favorite story IDs, most recently added first. Archived stories may stay listed here. */
    val favoriteStoryIds: List<String> = emptyList(),
    /** Saved glossary words (Q4.3a); learning words come from [LearningContent]. */
    val personalWords: Map<String, WordInfo> = emptyMap(),
    /** Q5.5: stage per dictionary form the learner has met. */
    val wordStages: Map<String, WordStage> = emptyMap(),
    /** Q5.10: running words of the stories finished in the last seven days (a re-read on another day counts again). */
    val weeklyWordsRead: Int = 0,
    /** Q5.8: FSRS stability in days per saved word; words not yet reviewed under FSRS are absent. */
    val wordStability: Map<String, Double> = emptyMap(),
    /** Streak freezes banked for a missed day ([StreakFreeze]). */
    val streakFreezes: Int = 0,
    /** Recent missed days that a freeze covered, as day keys. */
    val frozenDays: Set<String> = emptySet(),
    val storyUpdatedAt: Map<String,Long> = emptyMap()
) {
    val dailyGoalReached get() = todaySessions>=dailyGoal
    val knownWordCount get() = wordStages.count {it.value==WordStage.KNOWN}
}

/** Calls are serialized on the ViewModel's IO dispatcher. IDs survive content updates. */
class LearningStore(private val context: Context,val owner: LearningOwner=LearningOwner.Guest,private val clock: () -> Long = System::currentTimeMillis) : AutoCloseable {
    internal fun text(@androidx.annotation.StringRes id: Int) = com.yurken.englishtales.AppLanguage.wrap(context).getString(id)
    internal var onProductSignal: (LearningSignal) -> Unit = { ProductAnalytics.get(context).record(it) }
    private fun productSignal(signal: LearningSignal) { runCatching { onProductSignal(signal) } }
    internal val memory by lazy { MemoryStore(context, owner.id) }
    internal fun saveMemory(before: MemoryBook, after: MemoryBook) = memory.save(before, after, ::productSignal)
    private val database=LearningDatabase.acquire(context,owner)
    private val closed=java.util.concurrent.atomic.AtomicBoolean()
    private val dao=database.offline()
    private val operations=LearningOperations(InstallationIdentity.get(context))
    val readableDatabase: SupportSQLiteDatabase get() = database.openHelper.readableDatabase
    val writableDatabase: SupportSQLiteDatabase get() = database.openHelper.writableDatabase
    init { LearningContent.initialize(context) }
    private fun profile() = checkNotNull(dao.profile())
    fun recordVisit() {
        val now=clock(); val today=LearningPolicy.dayKey(now)
        recordEvent(writableDatabase,"visit:$today","app_open",now)
        if(!profile().onboarding) recordEvent(writableDatabase,"onboarding_started","onboarding_started",now)
        unlockBadges(writableDatabase,now)
    }
    fun snapshot(): LearningSnapshot {
        val now=clock();val today=LearningPolicy.dayKey(now);val db=readableDatabase
        val saved=linkedSetOf<String>();val states=mutableMapOf<String,String>();val due=mutableListOf<String>();var nextDue: Long?=null
        val stability=mutableMapOf<String,Double>()
        db.rawQuery("SELECT word_id,learning_state,next_review_at,stability FROM saved_words ORDER BY next_review_at,word_id",null).use { c ->
            while(c.moveToNext()) {
                val id=c.getString(0); val at=c.getLong(2);saved+=id;states[id]=c.getString(1)
                if(!c.isNull(3)) stability[id]=c.getDouble(3)
                if(at<=now) due+=id else if(nextDue==null || at<nextDue!!) nextDue=at
            }
        }
        val misses=mutableListOf<Pair<String,Long>>()
        db.rawQuery("SELECT event_id,created_at FROM engagement_events WHERE name='word_missed'",null).use {c -> while(c.moveToNext()) misses+=c.getString(0) to c.getLong(1)}
        val weak=ReviewFocus.weak(misses,states,now)
        val favorites=mutableListOf<String>()
        db.rawQuery("SELECT story_id FROM favorite_stories ORDER BY added_at DESC,story_id",null).use {c -> while(c.moveToNext()) favorites+=c.getString(0)}
        val personal=linkedMapOf<String,WordInfo>()
        db.rawQuery("SELECT word_id,word,gloss FROM personal_words ORDER BY added_at,word_id",null).use {c -> while(c.moveToNext()) personal[c.getString(0)]=WordInfo(c.getString(0),c.getString(1),c.getString(2),"","")}
        val reads=mutableMapOf<String,Int>();val lookups=mutableSetOf<String>()
        db.rawQuery("SELECT lemma,COUNT(*) FROM lemma_reads GROUP BY lemma",null).use {c -> while(c.moveToNext()) reads[c.getString(0)]=c.getInt(1)}
        db.rawQuery("SELECT lemma FROM lemma_lookups",null).use {c -> while(c.moveToNext()) lookups+=c.getString(0)}
        val savedLemmas=saved.mapNotNull {id -> (LearningContent.wordById[id]?:personal[id])?.let(WordKnowledge::lemmaOf)?.let {it to (states[id]?:"learning")}}
            .groupBy({it.first},{it.second}).mapValues {(_,s) -> listOf("known","reviewing","learning").first {it in s}}
        val stages=WordKnowledge.stages(reads,lookups,savedLemmas)
        var weeklyWords=0
        db.rawQuery("SELECT event_id FROM engagement_events WHERE name='reading_completed' AND created_at>CAST(? AS INTEGER)",arrayOf((now-7*LearningPolicy.DAY_MS).toString())).use {c ->
            while(c.moveToNext()) LearningContent.storyById[c.getString(0).removePrefix("read:").substringBeforeLast(':')]?.let {story ->
                weeklyWords+=storyWordCounts.getOrPut(story.revisionId) {story.sentences.sumOf {s -> PhraseMatcher.tokens(s.english).count {t -> t.any(Char::isLetter)}}}
            }
        }
        val progress=mutableMapOf<String,Int>();val progressTimes=mutableMapOf<String,Long>();val positions=mutableMapOf<String,ReadingPosition>()
        db.rawQuery("SELECT story_id,percent,revision_id,sentence_id,updated_at FROM story_progress",null).use { c -> while(c.moveToNext()) {
            progress[c.getString(0)]=c.getInt(1);progressTimes[c.getString(0)]=c.getLong(4)
            if(!c.isNull(2) && !c.isNull(3)) positions[c.getString(0)]=ReadingPosition(c.getString(2),c.getString(3))
        } }
        var points=0;var streak=0;var lessons=0
        db.rawQuery("SELECT points,streak,completed_lessons,last_study_day FROM learning_stats WHERE id=1",null).use { c ->
            if(c.moveToFirst()) {points=c.getInt(0);lessons=c.getInt(2);streak=LearningPolicy.visibleStreak(c.getInt(1),c.getString(3),today,LearningPolicy.previousDay(now))}
        }
        // Quest chest bonuses live outside the session totals, which the account sync rebuilds from sessions alone.
        points+=QuestChests.total(context,owner.id)
        // Freezes are derived from the full day history, which the account sync also rebuilds; a legacy store that only kept the counter keeps its streak.
        val studied=mutableSetOf<String>()
        db.rawQuery("SELECT day FROM learning_days WHERE sessions>0",null).use {c -> while(c.moveToNext()) studied+=c.getString(0)}
        val freeze=StreakFreeze.compute(studied,today)
        streak=maxOf(streak,freeze.streak)
        val days=mutableMapOf<String,Pair<Int,Int>>()
        db.rawQuery("SELECT day,sessions,readings FROM learning_days ORDER BY day DESC LIMIT 8",null).use {c -> while(c.moveToNext()) days[c.getString(0)]=c.getInt(1) to c.getInt(2)}
        val week=(6 downTo 0).map { offset ->
            val calendar=Calendar.getInstance().apply {timeInMillis=now;add(Calendar.DAY_OF_YEAR,-offset)}
            val key=LearningPolicy.dayKey(calendar.timeInMillis)
            DailyActivity(key,SimpleDateFormat("EE",AppLanguage.locale(context)).format(calendar.time).take(2),days[key]?.first?:0)
        }
        val badges=mutableSetOf<String>()
        db.rawQuery("SELECT badge_id FROM earned_badges",null).use {c -> while(c.moveToNext()) badges+=c.getString(0)}
        val p=profile()
        return LearningSnapshot(saved,states,progress,points,streak,lessons,p.onboarding,p.level,p.genre,
            p.goal,days[today]?.first?:0,days[today]?.second?:0,due,nextDue,week,badges,p.lastStory,p.hintSeen,p.name,
            positions,dao.activeSessions().associate {it.id to it.activeMillis},owner.id,weak,favorites,personal,stages,weeklyWords,stability,freeze.freezes,freeze.frozenDays,progressTimes)
    }
    fun completeOnboarding(level: String, genre: String, goal: Int) {
        var newlyCompleted=false
        transaction {db ->
            // Re-confirming an already onboarded profile (e.g. a cloud profile pulled mid-onboarding) is not an edit, so it cannot overwrite or conflict with the account's.
            val p=profile()
            if(!p.onboarding || p.level!=level || p.genre!=genre || p.goal!=goal.coerceIn(1,3)) updatePreferences(level,genre,goal,p.name)
            dao.profile(profile().copy(onboarding=true))
            newlyCompleted=recordEvent(db,"onboarding_completed","onboarding_completed",clock())
        }
        if(newlyCompleted) productSignal(LearningSignal.OnboardingCompleted)
    }
    fun updatePreferences(level: String, genre: String, goal: Int, name: String) {
        require(level in listOf("A1","A2","B1") && genre in listOf("Günlük yaşam","Macera","Gizem"))
        transferTransaction {db ->db.execSQL("UPDATE local_profile SET level=?,genre=?,goal=?,name=?,preferences_dirty=1 WHERE id=1",
            arrayOf<Any?>(level,genre,goal.coerceIn(1,3),name.trim().take(30).ifBlank {"Okuyucu"}))}
    }
    fun startReading(storyId: String) {
        var newlyStarted=false
        transaction {db ->
            dao.profile(profile().copy(lastStory=storyId))
            newlyStarted=recordEvent(db,"reader:$storyId:${LearningPolicy.dayKey(clock())}","reader_started",clock())
        }
        if(newlyStarted) productSignal(LearningSignal.StoryStarted)
    }
    fun dismissReaderHint() { writableDatabase.execSQL("UPDATE local_profile SET reader_hint_seen=1 WHERE id=1") }
    fun saveWords(ids: List<String>) {
        var added = 0
        transaction {db ->
            ids.forEach {id ->
                require(id in LearningContent.wordById)
                if(db.insertWithOnConflict("saved_words",null,ContentValues().apply {put("word_id",id)},SQLiteDatabase.CONFLICT_IGNORE)!=-1L) {
                    recordEvent(db,"save:$id:${LearningPolicy.dayKey(clock())}","word_saved",clock())
                    enqueueWord(id,"save",null,clock())
                    added++
                }
            }
            unlockBadges(db,clock())
        }
        repeat(added) { productSignal(LearningSignal.WordSaved) }
    }
    fun toggleWord(wordId: String) {
        var added = false
        transaction {db -> added = setWordSaved(db,wordId,scalar(db,"SELECT COUNT(*) FROM saved_words WHERE word_id=?",arrayOf(wordId))==0)}
        if (added) productSignal(LearningSignal.WordSaved)
    }
    fun isWordSaved(wordId: String) = scalar(readableDatabase,"SELECT EXISTS(SELECT 1 FROM saved_words WHERE word_id=?)",arrayOf(wordId))==1
    fun isFavorite(storyId: String) = scalar(readableDatabase,"SELECT EXISTS(SELECT 1 FROM favorite_stories WHERE story_id=?)",arrayOf(storyId))==1
    fun setWordSaved(wordId: String,saved: Boolean) {
        var added = false
        transaction {db -> added = setWordSaved(db,wordId,saved)}
        if (added) productSignal(LearningSignal.WordSaved)
    }
    /** Saves a glossary word with its meaning, so it can be practised like a learning word (Q4.3a). */
    fun savePersonalWord(word: WordInfo) {
        var added = false
        transaction {db ->
            require(Glossary.isLookupOnly(word) && word.word.isNotBlank() && word.translation.isNotBlank())
            db.insert("personal_words",SQLiteDatabase.CONFLICT_IGNORE,ContentValues().apply {
                put("word_id",word.id);put("word",word.word.take(100));put("gloss",word.translation.take(1000));put("added_at",clock())
            })
            added = setWordSaved(db,word.id,true)
        }
        if (added) productSignal(LearningSignal.WordSaved)
    }
    private fun setWordSaved(db: SupportSQLiteDatabase,wordId: String,saved: Boolean): Boolean {
        val personal=Glossary.isLookupOnly(wordId)
        require(if(personal) scalar(db,"SELECT COUNT(*) FROM personal_words WHERE word_id=?",arrayOf(wordId))>0 else wordId in LearningContent.wordById)
        if(saved) {
            if(scalar(db,"SELECT COUNT(*) FROM saved_words WHERE word_id=?",arrayOf(wordId))>0) return false
            db.insert("saved_words",SQLiteDatabase.CONFLICT_ABORT,ContentValues().apply {put("word_id",wordId)})
            recordEvent(db,"save:$wordId:${LearningPolicy.dayKey(clock())}","word_saved",clock())
            enqueueWord(wordId,"save",null,clock())
        } else {
            if(personal) db.delete("personal_words","word_id=?",arrayOf(wordId))
            if(db.delete("saved_words","word_id=?",arrayOf(wordId))==0) return false
            enqueueWord(wordId,"remove",null,clock())
        }
        unlockBadges(db,clock())
        return saved
    }
    /** Q5.5: the learner opened a word while reading; a single-word lookup keeps it out of "known" for now. */
    fun recordLookup(word: WordInfo) {
        val lemma=WordKnowledge.lemmaOf(word)?:return
        transaction {db ->
            if(db.insert("lemma_lookups",SQLiteDatabase.CONFLICT_IGNORE,ContentValues().apply {put("lemma",lemma);put("looked_up_at",clock())})!=-1L && WordKnowledge.syncable(lemma))
                UUID.randomUUID().toString().let {op -> enqueue(op,"apply_lemma_event",operations.lemmas(op,null,listOf(lemma),clock()))}
        }
    }
    fun setFavorite(storyId: String,favorite: Boolean) = transaction {db ->
        require(storyId.matches(Regex("[a-z0-9][a-z0-9_-]{0,79}")))
        val changed=if(favorite) db.insert("favorite_stories",SQLiteDatabase.CONFLICT_IGNORE,ContentValues().apply {put("story_id",storyId);put("added_at",clock())})!=-1L
            else db.delete("favorite_stories","story_id=?",arrayOf(storyId))>0
        // F09b: only real changes travel to the account, so repeated taps do not queue duplicates.
        if(changed) {val id=UUID.randomUUID().toString();enqueue(id,"apply_favorite_event",operations.favorite(id,storyId,favorite,clock()))}
    }
    fun reviewWord(wordId: String, correct: Boolean) {
        transaction {db ->
            db.rawQuery("SELECT correct_count,last_review_day,next_review_at,stability,difficulty,last_reviewed_at FROM saved_words WHERE word_id=?",arrayOf(wordId)).use {c ->
                if(c.moveToFirst()) {
                    enqueueWord(wordId,"review",correct,clock())
                    if(!correct) recordEvent(db,ReviewFocus.missEventId(wordId,LearningPolicy.dayKey(clock())),"word_missed",clock())
                    val memory=if(c.isNull(3) || c.isNull(4)) null else Fsrs.Memory(c.getDouble(3),c.getDouble(4))
                    val plan=LearningPolicy.review(c.getInt(0),correct,c.getString(1),c.getLong(2),clock(),memory,if(c.isNull(5)) null else c.getLong(5))
                    if(plan!=null) db.update("saved_words",ContentValues().apply {
                        put("correct_count",plan.correctCount);put("learning_state",plan.state);put("interval_days",plan.intervalDays);put("next_review_at",plan.dueAt);put("last_review_day",plan.successfulDay)
                        put("stability",plan.memory?.stability);put("difficulty",plan.memory?.difficulty);put("last_reviewed_at",plan.reviewedAt)
                    },"word_id=?",arrayOf(wordId))
                }
            }
            unlockBadges(db,clock())
        }
    }
    fun updateProgress(storyId: String, percent: Int, sentenceId: String?=null,source: Story?=null) { transaction {db -> updateProgress(db,storyId,percent,sentenceId,source)} }
    private fun updateProgress(db: SupportSQLiteDatabase, storyId: String, percent: Int,sentenceId: String?=null,source: Story?=null) {
        val story=source?:checkNotNull(LearningContent.storyById[storyId])
        require(sentenceId==null || story.sentences.any {it.id==sentenceId})
        var previous=scalar(db,"SELECT percent FROM story_progress WHERE story_id=?",arrayOf(storyId))
        db.rawQuery("SELECT revision_id,sentence_id FROM story_progress WHERE story_id=?",arrayOf(storyId)).use { c ->
            if(c.moveToFirst() && !c.isNull(0) && c.getString(0)!=story.revisionId &&
                (c.isNull(1) || !ReadingPosition(c.getString(0),c.getString(1)).carriesTo(story))) previous=0
        }
        if(sentenceId!=null) {
            db.rawQuery("SELECT revision_id,sentence_id,percent FROM story_progress WHERE story_id=?",arrayOf(storyId)).use {c ->
                if(c.moveToFirst() && c.getString(0)==story.revisionId && c.getString(1)==sentenceId && c.getInt(2)>=percent.coerceIn(0,100)) return
            }
        }
        db.execSQL("INSERT OR IGNORE INTO story_progress(story_id,percent) VALUES(?,0)",arrayOf(storyId))
        db.update("story_progress",ContentValues().apply {
            put("percent",maxOf(previous,percent.coerceIn(0,100)))
            if(sentenceId!=null) {put("revision_id",story.revisionId);put("sentence_id",sentenceId);put("updated_at",clock())}
        },"story_id=?",arrayOf(storyId))
        if(sentenceId!=null) {val id=UUID.randomUUID().toString();enqueue(id,"apply_progress_event",operations.progress(id,story,sentenceId,maxOf(previous,percent.coerceIn(0,100)),clock()))}
    }
    fun completeReading(storyId: String,sessionId: String=UUID.randomUUID().toString(),activeMillis: Long=0,source: Story?=null): Boolean {
        val now=clock();val today=LearningPolicy.dayKey(now)
        var newlyCompleted=false
        var firstForLearner=false
        transaction {db ->
            val id=canonicalSessionId(sessionId)
            val draft=prepareCompletion(id,"reading",0,storyId,activeMillis,now,source)?:return@transaction
            val story=source?:LearningContent.storyById.getValue(storyId)
            updateProgress(db,storyId,100,story.sentences.last().id,story)
            // Q5.5: every word form of the finished story counts as read once per story.
            val lemmas=story.sentences.flatMap {WordKnowledge.lemmas(it.english)}.toSet()
            val added=lemmas.count {lemma -> db.insert("lemma_reads",SQLiteDatabase.CONFLICT_IGNORE,ContentValues().apply {put("lemma",lemma);put("story_id",storyId)})!=-1L}
            // Only a story's first finish travels; a re-read adds nothing to the account's history.
            val syncable=lemmas.filter(WordKnowledge::syncable)
            if(added>0 && syncable.isNotEmpty() && syncable.size<=3000) {val op=UUID.randomUUID().toString();enqueue(op,"apply_lemma_event",operations.lemmas(op,storyId,syncable,now))}
            firstForLearner=scalar(db,"SELECT COUNT(*) FROM engagement_events WHERE name='reading_completed'")==0
            newlyCompleted=recordEvent(db,"read:$storyId:$today","reading_completed",now)
            if(newlyCompleted) recordSession(db,now,0,true)
            enqueueSession(draft,0,now);dao.end(id,"completed")
            unlockBadges(db,now)
        }
        if(newlyCompleted) productSignal(LearningSignal.StoryCompleted(firstForLearner))
        return newlyCompleted && firstForLearner
    }
    fun completeLesson(answered: Int, sessionId: String,kind: String="choice",questionCount: Int=5,activeMillis: Long=0) {
        require(kind in listOf("choice","card","match","spell") && questionCount in 1..5 && answered>=0)
        // An over-count must not wedge the write queue; the server only accepts 0..questionCount.
        val correctAnswers=answered.coerceAtMost(questionCount)
        val now=clock()
        var newlyCompleted=false
        transaction {db ->
            val id=canonicalSessionId(sessionId)
            // A legacy completion has no recoverable timing/answers; do not invent a cloud session.
            if(dao.session(id)==null && scalar(db,"SELECT COUNT(*) FROM engagement_events WHERE event_id=?",arrayOf("lesson:$sessionId"))>0) return@transaction
            val draft=prepareCompletion(id,kind,questionCount,null,activeMillis,now)?:return@transaction
            newlyCompleted=recordEvent(db,"lesson:$sessionId","practice_completed",now)
            if(newlyCompleted) {
                db.execSQL("UPDATE learning_stats SET completed_lessons=completed_lessons+1 WHERE id=1")
                recordSession(db,now,correctAnswers.coerceIn(0,5)*5,false)
            }
            enqueueSession(draft,correctAnswers,now);dao.end(id,"completed")
            unlockBadges(db,now)
        }
        if(newlyCompleted) productSignal(LearningSignal.PracticeCompleted(PracticeMode.fromStorage(kind)))
    }
    private fun recordSession(db: SupportSQLiteDatabase, now: Long, points: Int, reading: Boolean) {
        val today=LearningPolicy.dayKey(now)
        db.execSQL("INSERT OR IGNORE INTO learning_days(day) VALUES(?)",arrayOf(today))
        db.execSQL("UPDATE learning_days SET sessions=sessions+1,readings=readings+? WHERE day=?",arrayOf(if(reading) 1 else 0,today))
        db.rawQuery("SELECT streak,last_study_day FROM learning_stats WHERE id=1",null).use {c ->
            if(c.moveToFirst()) {
                val streak=LearningPolicy.nextStreak(c.getInt(0),c.getString(1),today,LearningPolicy.previousDay(now))
                db.execSQL("UPDATE learning_stats SET points=points+?,streak=?,last_study_day=? WHERE id=1",arrayOf(points,streak,today))
            }
        }
        if(scalar(db,"SELECT sessions FROM learning_days WHERE day=?",arrayOf(today))>=profile().goal) recordEvent(db,"goal:$today","daily_goal_reached",now)
    }
    private fun unlockBadges(db: SupportSQLiteDatabase, now: Long) {
        val conditions=mapOf(
            "first_story" to (scalar(db,"SELECT COUNT(*) FROM story_progress WHERE percent=100")>=1),
            "first_practice" to (scalar(db,"SELECT completed_lessons FROM learning_stats WHERE id=1")>=1),
            "five_words" to (scalar(db,"SELECT COUNT(*) FROM saved_words")>=5),
            "three_day_streak" to (scalar(db,"SELECT streak FROM learning_stats WHERE id=1")>=3),
            "seven_day_streak" to (scalar(db,"SELECT streak FROM learning_stats WHERE id=1")>=7))
        conditions.filterValues {it}.keys.forEach {id ->db.insertWithOnConflict("earned_badges",null,ContentValues().apply {put("badge_id",id);put("earned_at",now)},SQLiteDatabase.CONFLICT_IGNORE)}
    }
    fun beginSession(id: String,kind: String,questionCount: Int=0,storyId: String?=null,source: Story?=null,startedAt: Long=clock()) {
        require((kind=="reading" && questionCount==0 && (source?.id==storyId || storyId in LearningContent.storyById)) || (kind in listOf("choice","card","match","spell") && questionCount in 1..5 && storyId==null))
        require(startedAt>=0)
        dao.begin(SessionDraftRow(canonicalSessionId(id),kind,storyId,storyId?.let {source?.revisionId ?: LearningContent.storyById.getValue(it).revisionId},startedAt,0,questionCount,"active"))
    }
    /** Returns the stored active time while the session is active, keyed like [LearningSnapshot.activeSessionMillis]. */
    fun checkpointSession(id: String,millis: Long): Pair<String,Long>? {
        require(millis>=0);val key=canonicalSessionId(id);dao.activeTime(key,millis.coerceAtMost(86_400_000))
        return dao.session(key)?.takeIf {it.state=="active"}?.let {key to it.activeMillis}
    }
    fun sessionCompleted(id: String) = dao.session(canonicalSessionId(id))?.state=="completed"
    fun abandonSession(id: String) {dao.end(canonicalSessionId(id),"abandoned")}
    private fun prepareCompletion(id: String,kind: String,questions: Int,storyId: String?,activeMillis: Long,now: Long,source: Story?=null): SessionDraftRow? {
        beginSession(id,kind,questions,storyId,source)
        val draft=checkNotNull(dao.session(id))
        if(draft.state!="active") return null
        require(draft.kind==kind && draft.questionCount==questions && draft.storyId==storyId)
        val elapsed=(now-draft.startedAt).coerceAtLeast(0)
        val active=maxOf(draft.activeMillis,activeMillis).coerceIn(0,minOf(elapsed,86_400_000))
        dao.activeTime(id,active)
        return draft.copy(activeMillis=active)
    }
    private fun canonicalSessionId(id: String) = runCatching {UUID.fromString(id).toString()}.getOrElse {ContentRevisionIds.stable("local-session:$id")}
    private fun enqueueWord(wordId: String,action: String,correct: Boolean?,now: Long) {
        val id=UUID.randomUUID().toString()
        // Saved glossary words have no story revision; their save carries the word and meaning (Q4.3a).
        if(Glossary.isLookupOnly(wordId)) {
            val text=if(action!="save") null else writableDatabase.query("SELECT word,gloss FROM personal_words WHERE word_id=?",arrayOf(wordId)).use {c -> if(c.moveToFirst()) c.getString(0) to c.getString(1) else null}
            enqueue(id,"apply_word_event",operations.word(id,null,wordId,action,correct,now,text))
            return
        }
        val revision=LearningContent.revisionForWord(wordId)
        enqueue(id,"apply_word_event",operations.word(id,revision,wordId,action,correct,now),if(revision==null) "content_revision_unavailable" else null)
    }
    private fun enqueueSession(draft: SessionDraftRow,correct: Int,now: Long) {
        val error=when {
            now<draft.startedAt -> "session_clock_changed"
            now-draft.startedAt>7*LearningPolicy.DAY_MS -> "session_duration_exceeded"
            else -> null
        }
        enqueue(draft.id,"submit_learning_session",operations.session(draft,correct,now),error)
    }
    private fun enqueue(id: String,rpc: String,payload: JSONObject,blockedReason: String?=null) {
        dao.insert(QueuedLearningOperation(id,owner.id,rpc,payload.toString(),clock(),state=if(blockedReason==null) "pending" else "blocked",errorCode=blockedReason))
    }
    fun queuedOperations() = dao.operations()
    internal fun pendingOperationCount() = dao.pendingCount()
    /** Blocked rows the learner can act on; account word precedence is resolved by the account, not shown. */
    internal fun blockedOperationCount() = dao.blockedCount()
    internal fun reconcileCloud(snapshot: LearningCloudSnapshot, source: String, isCurrentScope: ()->Boolean): Boolean =
        transferTransaction { db -> LearningReconciliation.apply(db,owner,snapshot,source,clock(),isCurrentScope) }
    internal fun cloudState() = dao.cloud()
    fun pendingUploads(expectedAccount: String,limit: Int=50): List<QueuedLearningOperation> {
        if(owner !is LearningOwner.Account || owner.id!=expectedAccount) return emptyList()
        return dao.pending(clock(),limit.coerceIn(1,100))
    }
    fun markDelivered(id: String,expectedAccount: String): Boolean = owner is LearningOwner.Account && owner.id==expectedAccount && dao.delivered(id,expectedAccount,clock())==1
    fun markUploadFailed(id: String,expectedAccount: String,code: String,retryable: Boolean): Boolean {
        if(owner !is LearningOwner.Account || owner.id!=expectedAccount) return false
        require(code.matches(Regex("[a-zA-Z0-9_]{1,80}")))
        return database.runInTransaction<Boolean> {
            val event=dao.operation(id)?:return@runInTransaction false
            val delay=(30_000L*(1L shl event.attempts.coerceAtMost(11))).coerceAtMost(86_400_000L)
            dao.failed(id,owner.id,clock()+delay,code,if(retryable) "pending" else "blocked")==1
        }
    }
    /** The request never reached the service, so the row stays due shortly after connectivity returns. */
    fun markUploadOffline(id: String,expectedAccount: String): Boolean =
        owner is LearningOwner.Account && owner.id==expectedAccount && dao.deferred(id,owner.id,clock()+30_000L,"network_unavailable")==1
    private fun scalar(db: SupportSQLiteDatabase,sql: String,args: Array<String>?=null) = db.rawQuery(sql,args).use {if(it.moveToFirst()) it.getInt(0) else 0}
    private fun recordEvent(db: SupportSQLiteDatabase,id: String,name: String,now: Long): Boolean = db.insertWithOnConflict("engagement_events",null,ContentValues().apply {put("event_id",id);put("name",name);put("created_at",now)},SQLiteDatabase.CONFLICT_IGNORE)!=-1L
    private fun transaction(action: (SupportSQLiteDatabase)->Unit) {database.runInTransaction {action(writableDatabase)}}
    internal fun <T> transferTransaction(action: (SupportSQLiteDatabase)->T): T=database.runInTransaction<T> {action(writableDatabase)}
    /** Call only after the service has confirmed deletion for this exact owner. */
    fun eraseDeletedAccount() {
        check(owner is LearningOwner.Account)
        DeletedAccountPreferences.erase(context,owner)
        database.clearAllTables()
        LearningDatabase.detach(context,owner);close()
        check(context.deleteDatabase(owner.databaseName) || !context.getDatabasePath(owner.databaseName).exists()) {
            "Deleted account database cleanup is pending"
        }
    }
    fun forgetTransferTarget(user: String) {
        check(owner is LearningOwner.Guest)
        writableDatabase.execSQL("DELETE FROM guest_transfers WHERE target_user_id=?",arrayOf(LearningOwner.Account(user).id))
    }
    /** Idempotent: releases this store's hold on the shared database once. */
    override fun close() {if(closed.compareAndSet(false,true)) LearningDatabase.release(database)}
}

/** Q5.10: running words per story revision; a revision's sentences never change, so the weekly count need not re-tokenize them. */
private val storyWordCounts=java.util.concurrent.ConcurrentHashMap<String,Int>()

internal fun SupportSQLiteDatabase.rawQuery(sql: String,args: Array<String>?) = query(sql,args?:emptyArray())
internal fun SupportSQLiteDatabase.insertWithOnConflict(table: String,@Suppress("UNUSED_PARAMETER") nullColumnHack: String?,values: ContentValues,conflict: Int) = insert(table,conflict,values)
internal fun SupportSQLiteDatabase.update(table: String,values: ContentValues,where: String,args: Array<String>) = update(table,SQLiteDatabase.CONFLICT_ABORT,values,where,args)
