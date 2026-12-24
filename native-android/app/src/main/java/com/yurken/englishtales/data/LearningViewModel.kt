package com.yurken.englishtales.data

import com.yurken.englishtales.R
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.Channel
import com.yurken.englishtales.BuildConfig

class LearningViewModel(application: Application,private val auth: AccountService,private val storeFactory: (LearningOwner)->LearningStore,private val cloudSync: LearningAccountSync?=null,private val background: Boolean=false,
    private val onOwnerChanged: (LearningOwner)->Unit={}, private val readSnapshot: (LearningStore)->LearningSnapshot={it.snapshot()},
    // Cancels a departed account's WorkManager jobs; its worker only uploads while that account is signed in, and signing back in reschedules them.
    private val retireSync: (String)->Unit={if(background) LearningSyncRuntime.cancel(application,it)},
    // (user, upload now): the periodic job is always kept as the backstop; the one-time job only runs while the in-app timer cannot.
    private val scheduleWork: (String,Boolean)->Unit={user,now -> if(background) LearningSyncRuntime.schedule(application,user,now)},
    // The email-code step outlives process death (the user leaves for the mail app); in memory unless the app passes durable storage.
    private val pendingCode: PendingEmailCode=PendingEmailCode.memory(),
    // The account a launch without a session reopens (asking to sign in again) instead of falling back to Guest.
    private val rememberedAccount: ()->LearningOwner.Account?={null}) : AndroidViewModel(application) {
    constructor(application: Application):this(application,LearningSyncRuntime.accounts(application),{LearningStore(application,it)},defaultLearningSync(),true,
        {LearningReminderOwner.select(application,it)},pendingCode=PendingEmailCode.prefs(application),rememberedAccount={LearningReminderOwner.account(application)})
    private fun text(@androidx.annotation.StringRes id: Int) = com.yurken.englishtales.AppLanguage.wrap(getApplication<Application>()).getString(id)
    private var store = storeFactory(LearningOwner.Guest)
    private data class Mutation(val scope: Long?,val refresh: Boolean=true,val action: ()->Unit)
    private val mutations = Channel<Mutation>(Channel.UNLIMITED)
    // scope is the owner generation: it changes only with the store. Learning writes are stamped under this lock so an owner switch can drain them first.
    @Volatile private var scope=0L
    private val stamping=Any()
    private var switching=false
    @Volatile private var syncEpoch=0L
    @Volatile private var disposed=false
    private val syncing=java.util.concurrent.atomic.AtomicBoolean(false)
    private val syncRun=java.util.concurrent.atomic.AtomicLong(0)
    // A sync requested while one is running may land after that run read the outbox; it reruns shortly instead of waiting a minute.
    private val syncAgain=java.util.concurrent.atomic.AtomicBoolean(false)
    private var syncTimer: kotlinx.coroutines.Job?=null
    private var syncDue=0L to -1L
    // The minute-cadence timer runs only while the app is started; once stopped, the one-time WorkManager job takes over pending uploads.
    // While started only the 15-minute periodic job stays enqueued, so a process killed right after a write still uploads it.
    // Starts true so a ViewModel used without an activity lifecycle (tests) keeps syncing.
    @Volatile private var foreground=true
    private val mutableAccount=MutableStateFlow(AccountState())
    val account: StateFlow<AccountState> = mutableAccount
    private val verifying=java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var verifiedAt=-1L to 0L
    private val mutableState = MutableStateFlow(LearningSnapshot())
    val state: StateFlow<LearningSnapshot> = mutableState
    private val mutableReady = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = mutableReady
    // A rejected write is dropped (retrying cannot fix it) and reported like any other failed action.
    private val writes = LearningWriteRecovery({mutableAccount.value=mutableAccount.value.copy(message=text(R.string.account_message_action_failed),messageTone=MessageTone.Error)}) { mutableState.value=readSnapshot(store) }
    val writeError: StateFlow<LearningWriteError?> = writes.error
    private val mutableCompletions=MutableStateFlow<Set<String>>(emptySet())
    private val firstReading = MutableStateFlow<String?>(null)
    val firstReadingSession: StateFlow<String?> = firstReading
    val completedSessions: StateFlow<Set<String>> = mutableCompletions

    init {
        if(background) viewModelScope.launch {
            LearningSyncRuntime.updates.collect { (user,status) ->
                if(mutableAccount.value.userId==user) mutations.trySend(Mutation(scope) {
                    if(mutableAccount.value.userId==user && !mutableAccount.value.busy)
                        mutableAccount.value=mutableAccount.value.copy(sync=checkNotNull(cloudSync).status(store).copy(running=status.running,message=status.message,tone=status.tone),needsSignIn=auth.current==null)
                })
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                // Restore (with its deleted-account check) before cleanup consumes the pending receipts.
                if(background) LearningSyncRuntime.ensureRestored(getApplication())
                if(background) runCatching {DeletedAccountCleanup.clean(getApplication())}
                val pending=runCatching {pendingCode.restore()}.getOrNull()
                try {
                    // A failed read keeps the stored session (keystore or I/O errors can pass; storage removes corrupt files itself).
                    val session=try {auth.restore()} catch (_: Exception) {
                        mutableAccount.value=mutableAccount.value.copy(message=text(R.string.account_message_restore_failed),messageTone=MessageTone.Error);auth.current
                    }
                    if(session!=null) {
                        // Only a session naming no valid account is discarded; a database or disk error keeps it for the next launch.
                        val owner=try {LearningOwner.Account(session.userId)} catch (failure: IllegalArgumentException) {auth.clearLocal();throw failure}
                        changeOwner(owner,session.email)
                    // An expired or revoked session keeps its learner's data and scope, as it does in-process; only sign-out or deletion returns to Guest.
                    } else rememberedAccount()?.let {changeOwner(it,needsSignIn=true)}
                } catch (_: Exception) {
                    mutableAccount.value=mutableAccount.value.copy(message=text(R.string.account_message_restore_failed),messageTone=MessageTone.Error)
                }
                pending?.let {(action,email) -> mutableAccount.value=mutableAccount.value.copy(emailAction=action,verificationEmail=email)}
                onOwnerChanged(store.owner)
                // A failing database must not crash every launch: the write bar offers a retry instead.
                writes.submit {store.recordVisit()};writes.refresh();mutableReady.value=true
                verifyAccount()
                for(action in mutations) if(action.scope==null || action.scope==scope) execute(action)
            } finally {store.close()}
        }
    }
    private fun execute(action: Mutation) {
        try {action.action()} catch (failure: Exception) {
            if(failure is kotlinx.coroutines.CancellationException) throw failure
            mutableAccount.value=mutableAccount.value.copy(busy=false,message=text(R.string.account_message_action_failed),messageTone=MessageTone.Error)
        }
        if(action.refresh) writes.refresh()
    }

    // A visit only writes local events and badges (no outbox row), so resuming the app does not start a sync.
    fun refresh() = mutate(sync=false) {store.recordVisit()}

    fun completeOnboarding(level: String, genre: String, goal: Int) = mutate {
        store.completeOnboarding(level, genre, goal)
    }

    fun toggleWord(wordId: String) {
        var saved: Boolean?=null
        mutate {
            if(saved==null) saved=!store.isWordSaved(wordId)
            store.setWordSaved(wordId,checkNotNull(saved))
        }
    }

    // My Words only removes: a repeated tap must not re-save the word with fresh review progress (a glossary word's second remove would also fail its lookup).
    fun removeWord(wordId: String) = mutate {if(store.isWordSaved(wordId)) store.setWordSaved(wordId,false)}

    /** Saves or removes a glossary word from the reader (Q4.3a). */
    fun toggleGlossaryWord(word: WordInfo) {
        var saved: Boolean?=null
        mutate {
            if(saved==null) saved=!store.isWordSaved(word.id)
            if(checkNotNull(saved)) store.savePersonalWord(word) else store.setWordSaved(word.id,false)
        }
    }

    /** Adds level words to My Words; one that is already there keeps its progress. */
    fun addWords(words: List<WordInfo>) = mutate {
        val (glossary, learning)=words.partition(Glossary::isLookupOnly)
        store.saveWords(learning.map {it.id})
        glossary.filterNot {store.isWordSaved(it.id)}.forEach(store::savePersonalWord)
    }

    fun recordLookup(word: WordInfo) = mutate {store.recordLookup(word)}

    // A follow-up runs outside LearningWriteRecovery. Its failure can neither queue a
    // committed learning write for retry nor suppress the learning snapshot or sync.
    private fun noteMemory(change: (MemoryBook) -> MemoryBook) {
        if (switching) return
        enqueue(refresh = false) {
            if (!switching) runCatching {
                val before = store.memory.read()
                val after = change(before)
                store.saveMemory(before, after)
                localMemory.value = localMemory.value?.copy(book = after)
            }
        }
    }

    internal fun lookupInStory(word: WordInfo, sentence: String) = mutate {
        store.recordLookup(word)
        val at = System.currentTimeMillis()
        noteMemory { it.lookup(word.id, sentence, at) }
    }

    private val localMemory = MutableStateFlow<MemoryData?>(null)
    internal val memory: StateFlow<MemoryData?> = localMemory
    private val trailSession = MutableStateFlow<String?>(null)
    internal val trailCompletion: StateFlow<String?> = trailSession
    internal val memoryCatalog = MemoryCatalogCache()

    internal fun loadMemory(owner: String, visit: Any, trail: Boolean) = enqueue(refresh = false) {
        if (!switching && store.owner.id == owner) {
            val book = store.memory.read()
            // A frozen run needs neither the cloud snapshot nor the current catalog.
            val met = when {
                trail -> runCatching { Encounters(finishes = store.readableDatabase.finishCounts()) }
                book.run != null -> null
                else -> runCatching { store.encounters() }
            }
            val encounters = met?.getOrNull() ?: Encounters()
            val current = book.mark(encounters.finishes)
            runCatching { store.saveMemory(book, current) }
            localMemory.value = MemoryData(current, encounters, visit, met?.isFailure == true)
        }
    }

    internal fun editMemory(expected: MemoryBook, generation: Long, edit: (MemoryBook) -> MemoryBook) = enqueue(refresh = false) {
        val data = localMemory.value
        if (!switching && data != null && generation == account.value.scope && expected.owner == store.owner.id) {
            localMemory.value = try {
                val book = store.memory.read()
                val next = if (book.accepts(store.owner.id, expected)) edit(book) else book
                store.saveMemory(book, next)
                data.copy(book = next)
            } catch (_: Exception) {
                data.copy(failed = true)
            }
        }
    }

    fun toggleFavorite(storyId: String) {
        var favorite: Boolean?=null
        mutate {
            if(favorite==null) favorite=!store.isFavorite(storyId)
            store.setFavorite(storyId,checkNotNull(favorite))
        }
    }

    fun reviewWord(wordId: String, correct: Boolean) = mutate {
        store.reviewWord(wordId, correct)
    }

    fun updateProgress(storyId: String, percent: Int,sentenceId: String) {
        val source=LearningContent.storyById[storyId]
        mutate {store.updateProgress(storyId, percent,sentenceId,source)}
    }

    fun completeLesson(correctAnswers: Int, sessionId: String,kind: String,questionCount: Int,activeMillis: Long) = mutate {
        val completed=store.sessionCompleted(sessionId)
        store.completeLesson(correctAnswers, sessionId,kind,questionCount,activeMillis)
        if(!completed && store.sessionCompleted(sessionId)) mutableCompletions.value=(mutableCompletions.value+sessionId).toList().takeLast(256).toSet()
    }

    fun completeReading(storyId: String,sessionId: String,activeMillis: Long) {
        val source=LearningContent.storyById[storyId]
        mutate {
            val completed=store.sessionCompleted(sessionId)
            if (store.completeReading(storyId,sessionId,activeMillis,source)) firstReading.value = sessionId
            if (!completed && store.sessionCompleted(sessionId)) {
                mutableCompletions.value = (mutableCompletions.value + sessionId).toList().takeLast(256).toSet()
                noteMemory { book ->
                    if (book.trail?.stories?.any { it.id == storyId && !it.done } == true)
                        book.mark(store.readableDatabase.finishCounts()).also { if (it != book) trailSession.value = sessionId }
                    else book
                }
            }
        }
    }
    fun beginSession(id: String,kind: String,questionCount: Int,storyId: String?) {
        val source=LearningContent.storyById[storyId]
        val startedAt=System.currentTimeMillis()
        mutate {store.beginSession(id,kind,questionCount,storyId,source,startedAt)}
    }
    // Checkpoints only touch session_drafts (no outbox row), so they must not wake cloud sync or re-read the whole snapshot every few seconds:
    // only activeSessionMillis changes. A held-back or rejected checkpoint still refreshes, as every other write does.
    fun checkpointSession(id: String,millis: Long) = enqueue(refresh=false) {
        var active: Pair<String,Long>?=null
        if(writes.submit {active=store.checkpointSession(id,millis)}) active?.let {(key,value) ->
            mutableState.value=mutableState.value.let {it.copy(activeSessionMillis=it.activeSessionMillis+(key to value))}}
        else writes.refresh()
    }
    fun abandonSession(id: String) = mutate {store.abandonSession(id)}
    fun startReading(storyId: String) = mutate { store.startReading(storyId) }
    fun dismissReaderHint() = mutate { store.dismissReaderHint() }
    fun saveWords(ids: List<String>) = mutate { store.saveWords(ids) }
    fun updatePreferences(level: String, genre: String, goal: Int, name: String) = mutate { store.updatePreferences(level,genre,goal,name) }

    fun retryLearningWrites() = enqueue {writes.retry();scheduleSync()}

    private fun mutate(sync: Boolean=true,action: () -> Unit) = enqueue {
        if(writes.submit(action) && sync) scheduleSync()
    }
    private fun enqueue(refresh: Boolean=true,action: ()->Unit) {synchronized(stamping) {mutations.trySend(Mutation(scope,refresh,action))}}
    private fun interruptSync() {
        syncEpoch++
        if(background) LearningSyncRuntime.pause()
        mutableAccount.value=mutableAccount.value.copy(sync=mutableAccount.value.sync.copy(running=false))
    }
    // Only the actor accesses a store. Timers enqueue work without touching Room.
    private fun canScheduleSync() = cloudSync!=null && mutableAccount.value.userId!=null && !mutableAccount.value.needsSignIn && !disposed && !switching
    private fun scheduleSync(waitMillis: Long=2_000) {
        if(!canScheduleSync()) return
        val expected=scope
        scheduleWork(checkNotNull(mutableAccount.value.userId),!foreground)
        if(!foreground) return
        // A finished sync's minute-later reschedule must not push back a sooner run a write asked for just before it ended.
        val due=System.nanoTime()/1_000_000+waitMillis
        if(syncTimer?.isActive==true && syncDue.second==expected && syncDue.first<=due) return
        syncTimer?.cancel()
        syncDue=due to expected
        syncTimer=viewModelScope.launch {
            kotlinx.coroutines.delay(waitMillis)
            if(scope==expected && foreground) syncNow()
        }
    }
    /** Activity ON_START/ON_STOP: stopping cancels the pending foreground sync timer and hands unsent writes to WorkManager, starting syncs shortly. */
    fun setForeground(started: Boolean) {
        foreground=started
        enqueue(refresh=false) {
            if(started) scheduleSync() else {
                syncTimer?.cancel();syncTimer=null
                // An unreadable outbox is handed over too: a spare worker run costs less than a lost write.
                val sync=cloudSync
                if(sync!=null && mutableAccount.value.userId!=null && runCatching {sync.status(store).let {it.pending>0 || it.preferencesPending}}.getOrDefault(true)) scheduleSync()
            }
        }
    }
    fun syncNow() { requestSync() }
    /** The run that will include work queued before this request; an active older run is insufficient. */
    fun syncForChest(): Long? = requestSync()
    @Synchronized private fun requestSync(): Long? {
        val user=mutableAccount.value.userId?:return null
        val sync=cloudSync?:return null
        if(disposed || mutableAccount.value.busy || mutableAccount.value.needsSignIn) return null
        if(!syncing.compareAndSet(false,true)) {syncAgain.set(true);return syncRun.get()+1}
        val request=syncRun.incrementAndGet()
        syncAgain.set(false)
        val expectedScope=scope
        val expectedEpoch=syncEpoch
        val current={ !disposed && scope==expectedScope && syncEpoch==expectedEpoch && syncRun.get()==request }
        mutableAccount.value=mutableAccount.value.copy(sync=mutableAccount.value.sync.copy(running=true,message=text(R.string.account_message_syncing),tone=MessageTone.Info))
        viewModelScope.launch(Dispatchers.IO) {
            try {LearningSyncLocks.withOwner(user) {
                if(!current()) return@withOwner
                try {
                    storeFactory(LearningOwner.Account(user)).use {syncStore ->
                    var more=true
                    while(more && current()) {
                        val result=sync.step(syncStore,auth,user,current)
                        if(!current()) break
                        more=result.continueUpload
                        mutations.trySend(Mutation(expectedScope) {
                            if(current()) {
                                val latest=sync.status(store)
                                mutableAccount.value=mutableAccount.value.copy(sync=latest.copy(running=result.state.running,message=result.state.message,tone=result.state.tone),needsSignIn=auth.current==null)
                            }
                        })
                        if(result.verifySession) verifyAccount()
                        kotlinx.coroutines.yield()
                    }
                    }
                } catch (failure: Exception) {
                    if(failure is kotlinx.coroutines.CancellationException) throw failure
                    if(current()) mutations.trySend(Mutation(expectedScope) {
                        mutableAccount.value=mutableAccount.value.copy(needsSignIn=auth.current==null,
                            sync=sync.status(store).copy(message=if(auth.current==null) text(R.string.account_message_session_expired) else text(R.string.account_message_sync_failed),tone=MessageTone.Error))
                        if(failure is LearningSyncFailure && failure.status==401) verifyAccount()
                    })
                }
            }} finally {
                val again=synchronized(this@LearningViewModel) {
                    syncing.set(false)
                    syncAgain.getAndSet(false)
                }
                if(current()) mutations.trySend(Mutation(expectedScope) {
                    if(current()) {
                        // Publish the completed run's identity, not a conflated running flag or a count of observed frames.
                        mutableAccount.value=mutableAccount.value.copy(syncCompleted=maxOf(mutableAccount.value.syncCompleted,request),
                            sync=if(syncing.get()) mutableAccount.value.sync else mutableAccount.value.sync.copy(running=false))
                        scheduleSync(if(again) 2_000 else 60_000)
                    }
                }) else if(again && !disposed) {
                    // The queued request may belong to a newly selected account. Stamp
                    // the retry with that current scope; never reuse the old owner's store.
                    val retryScope=scope
                    mutations.trySend(Mutation(retryScope) {scheduleSync(0)})
                }
            }
        }
        return request
    }
    fun resolvePreferences(useLocal: Boolean) {
        if(mutableAccount.value.busy || mutableAccount.value.userId==null) return
        interruptSync()
        // Background sync resumes even when the resolve is held behind a failed write or fails itself; otherwise every worker run retries forever.
        enqueue {
            val resolved=try {writes.submit {LearningPreferencesSync.resolve(store,useLocal)}} finally {if(background) LearningSyncRuntime.resume()}
            try {mutableAccount.value=mutableAccount.value.copy(sync=checkNotNull(cloudSync).status(store))} catch (_: Exception) {}
            if(resolved) scheduleSync()
        }
    }
    private fun holdsWrites() = (writes.error.value?.pendingCount?:0)>0
    // Held writes target the current store; retry them there, since after a switch they would land in the other owner.
    private fun releaseHeldWrites(): Boolean {if(holdsWrites()) writes.retry();return !holdsWrites()}
    private fun requireSavedWrites() {if(!releaseHeldWrites()) throw AuthFailure("pending_local_writes")}
    private fun changeOwner(owner: LearningOwner,email: String="",discardHeld: Boolean=false,needsSignIn: Boolean=false) {
        if(!discardHeld) requireSavedWrites()
        val previous=(store.owner as? LearningOwner.Account)?.id
        val next=storeFactory(owner)
        try {next.snapshot()} catch (failure: Exception) {next.close();throw failure}
        // Writes queued under the old owner belong to it: apply them before switching instead of dropping them.
        val unscoped=mutableListOf<Mutation>()
        switching=true
        try {
            while(true) {
                val queued=synchronized(stamping) {mutations.tryReceive().getOrNull().also {if(it==null && (discardHeld || !holdsWrites())) {store.close();store=next;scope++}}}
                if(queued==null) {if(store===next) break;requireSavedWrites();continue}
                if(queued.scope==null) unscoped+=queued else if(queued.scope==scope) execute(queued)
            }
        } catch (failure: Exception) {if(store!==next) next.close();throw failure}
        finally {switching=false;unscoped.forEach {mutations.trySend(it)}}
        syncEpoch++
        writes.reset()
        localMemory.value = null
        memoryCatalog.clear()
        trailSession.value = null
        firstReading.value = null
        mutableCompletions.value=emptySet()
        onOwnerChanged(owner)
        if(previous!=null && previous!=owner.id) retireSync(previous)
        if(background) LearningSyncRuntime.resume()
        // An owner change ends any open email-code step (verified sign-up, sign-in, sign-out, deletion).
        if(mutableAccount.value.emailAction.isNotEmpty()) pendingCode.clear()
        mutableAccount.value=AccountState(if(owner is LearningOwner.Account) owner.id else null,email,needsSignIn=needsSignIn,scope=mutableAccount.value.scope+1)
        if(owner is LearningOwner.Account && cloudSync!=null) {
            val saved=cloudSync.status(store)
            mutableAccount.value=mutableAccount.value.copy(sync=saved.copy(message=if(saved.lastSuccessAt==null) text(R.string.account_message_not_synced) else text(R.string.account_message_history_kept),tone=MessageTone.Info))
        }
        refreshGuestTransfer()
        scheduleSync()
    }
    private fun refreshGuestTransfer() {
        val user=mutableAccount.value.userId?:return
        try {
            val preview=storeFactory(LearningOwner.Guest).use {GuestTransfer.preview(it,user)}
            mutableAccount.value=mutableAccount.value.copy(guestTransfer=preview)
        } catch (_: Exception) {
            mutableAccount.value=mutableAccount.value.copy(guestTransfer=null,message=text(R.string.account_message_guest_history_unavailable),messageTone=MessageTone.Warning)
        }
    }
    fun transferGuestProgress() {
        val user=mutableAccount.value.userId?:return
        if(mutableAccount.value.busy || mutableAccount.value.needsSignIn || mutableAccount.value.guestTransfer?.blocked==true) return
        interruptSync()
        mutableAccount.value=mutableAccount.value.copy(busy=true,message=text(R.string.account_message_guest_transferring),messageTone=MessageTone.Progress)
        mutations.trySend(Mutation(scope) {
            try {
                check(store.owner.id==user)
                storeFactory(LearningOwner.Guest).use {GuestTransfer.transfer(it,store)}
                // Same owner: remount the UI, but keep the owner generation so writes queued during the transfer still land.
                mutableAccount.value=mutableAccount.value.copy(busy=false,scope=mutableAccount.value.scope+1,message=text(R.string.account_message_guest_transferred),messageTone=MessageTone.Success)
            } catch (failure: Exception) {
                mutableAccount.value=mutableAccount.value.copy(busy=false,messageTone=MessageTone.Error,message=when((failure as? GuestTransferFailure)?.code) {
                    "different_target" -> text(R.string.account_message_transfer_other_account)
                    "operation_conflict","payload_conflict" -> text(R.string.account_message_transfer_conflict)
                    "snapshot_too_large" -> text(R.string.account_message_transfer_too_large)
                    else -> text(R.string.account_message_transfer_failed)
                })
            }
            refreshGuestTransfer()
            if(background) LearningSyncRuntime.resume()
            scheduleSync()
        })
    }
    fun signIn(email: String,password: String) {
        if(mutableAccount.value.busy) return
        interruptSync()
        mutableAccount.value=mutableAccount.value.copy(busy=true,message=text(R.string.account_message_signing_in),messageTone=MessageTone.Progress)
        mutations.trySend(Mutation(null) {
            try {
                requireSavedWrites()
                val session=auth.signIn(email,password)
                changeOwner(LearningOwner.Account(session.userId),session.email)
                mutableAccount.value=mutableAccount.value.copy(message=text(R.string.account_message_signed_in),messageTone=MessageTone.Success)
            } catch (failure: Exception) {
                if(auth.current!=null && auth.current?.userId!=store.owner.id) auth.clearLocal()
                val message=when((failure as? AuthFailure)?.code) {
                    "invalid_input" -> text(R.string.account_message_invalid_credentials_input)
                    "invalid_credentials" -> text(R.string.account_message_invalid_credentials)
                    "email_not_confirmed" -> text(R.string.account_message_email_unconfirmed)
                    "not_configured" -> text(R.string.account_message_not_configured)
                    "pending_local_writes" -> text(R.string.write_error_pending_changes)
                    else -> text(R.string.account_message_sign_in_failed)
                }
                mutableAccount.value=mutableAccount.value.copy(busy=false,message=message,messageTone=MessageTone.Error)
                if(background) LearningSyncRuntime.resume()
                scheduleSync()
            }
        })
    }
    private fun emailOperation(action: ()->Unit) {
        if(mutableAccount.value.busy) return
        interruptSync()
        mutableAccount.value=mutableAccount.value.copy(busy=true,message=text(R.string.account_message_working),messageTone=MessageTone.Progress)
        mutations.trySend(Mutation(scope) {
            try {action()} catch(failure: Exception) {
                if(auth.current!=null && auth.current?.userId!=store.owner.id) auth.clearLocal()
                mutableAccount.value=mutableAccount.value.copy(messageTone=MessageTone.Error,message=when((failure as? AuthFailure)?.code) {
                    "invalid_input" -> text(R.string.account_message_invalid_email)
                    "weak_password" -> text(R.string.account_message_weak_password)
                    "invalid_code","otp_expired" -> if(mutableAccount.value.emailAction=="signup") text(R.string.account_message_verification_code_invalid) else text(R.string.account_message_recovery_code_invalid)
                    "over_email_send_rate_limit","over_request_rate_limit" -> text(R.string.account_message_rate_limited)
                    "same_password" -> text(R.string.account_message_password_unchanged)
                    "pending_local_writes" -> text(R.string.write_error_pending_changes)
                    else -> text(R.string.account_message_request_failed)
                })
            } finally {
                mutableAccount.value=mutableAccount.value.copy(busy=false)
                if(background) LearningSyncRuntime.resume()
                scheduleSync()
            }
        })
    }
    fun signUp(email: String,password: String)=emailOperation {
        val ready=auth.signUp(email,password)
        if(ready) pendingCode.clear() else pendingCode.save("signup",email.trim())
        mutableAccount.value=mutableAccount.value.copy(emailAction=if(ready) "" else "signup",verificationEmail=email.trim(),
            message=if(ready) text(R.string.account_message_signup_complete) else text(R.string.account_message_signup_requested),messageTone=if(ready) MessageTone.Success else MessageTone.Info)
    }
    fun requestRecovery(email: String)=emailOperation {
        auth.requestRecovery(email)
        pendingCode.save("recovery",email.trim())
        mutableAccount.value=mutableAccount.value.copy(emailAction="recovery",verificationEmail=email.trim(),message=text(R.string.account_message_recovery_requested),messageTone=MessageTone.Info)
    }
    fun resendEmailCode()=emailOperation {
        val state=mutableAccount.value
        when(state.emailAction) {
            "signup" -> auth.resendConfirmation(state.verificationEmail)
            "recovery" -> auth.requestRecovery(state.verificationEmail)
            else -> throw AuthFailure("invalid_input")
        }
        pendingCode.save(state.emailAction,state.verificationEmail)
        mutableAccount.value=mutableAccount.value.copy(message=if(state.emailAction=="signup") text(R.string.account_message_verification_resent) else text(R.string.account_message_recovery_resent),messageTone=MessageTone.Info)
    }
    fun completeEmailCode(code: String,password: String)=emailOperation {
        val state=mutableAccount.value
        when(state.emailAction) {
            "signup" -> {
                requireSavedWrites()
                val session=auth.confirmEmail(state.verificationEmail,code)
                changeOwner(LearningOwner.Account(session.userId),session.email)
                mutableAccount.value=mutableAccount.value.copy(message=text(R.string.account_message_email_verified),messageTone=MessageTone.Success)
            }
            "recovery" -> {
                auth.resetPassword(state.verificationEmail,code,password)
                pendingCode.clear()
                mutableAccount.value=mutableAccount.value.copy(emailAction="",verificationEmail="",message=text(R.string.account_message_password_updated),messageTone=MessageTone.Success)
            }
            else -> throw AuthFailure("invalid_input")
        }
    }
    fun cancelEmailCode() {
        if(mutableAccount.value.busy) return
        pendingCode.clear()
        mutableAccount.value=mutableAccount.value.copy(emailAction="",verificationEmail="",message="",messageTone=MessageTone.Info)
    }
    fun signOut() {
        if(mutableAccount.value.busy) return
        interruptSync()
        if(background) mutableAccount.value.userId?.let {LearningSyncRuntime.cancel(getApplication(),it)}
        mutableAccount.value=mutableAccount.value.copy(busy=true,message=text(R.string.account_message_signing_out),messageTone=MessageTone.Progress)
        mutations.trySend(Mutation(null) signOut@{
            // Unsaved writes block the switch before the session is revoked, so the account keeps them.
            if(!releaseHeldWrites()) {
                mutableAccount.value=mutableAccount.value.copy(busy=false,message=text(R.string.write_error_pending_changes),messageTone=MessageTone.Error)
                if(background) LearningSyncRuntime.resume()
                scheduleSync();return@signOut
            }
            val revoked=auth.signOut();changeOwner(LearningOwner.Guest)
            viewModelScope.launch {runCatching {GoogleSignIn.clear(getApplication())}}
            mutableAccount.value=mutableAccount.value.copy(message=if(revoked) text(R.string.account_message_signed_out) else text(R.string.account_message_signed_out_offline),messageTone=if(revoked) MessageTone.Success else MessageTone.Warning)
        })
    }
    fun deleteAccount() {
        val user=mutableAccount.value.userId?:return
        if(mutableAccount.value.busy || mutableAccount.value.needsSignIn) return
        val expectedScope=scope
        interruptSync()
        mutableAccount.value=mutableAccount.value.copy(busy=true,message=text(R.string.account_message_deleting),messageTone=MessageTone.Progress)
        viewModelScope.launch(Dispatchers.IO) {
            try {
                LearningSyncLocks.withOwner(user) {
                    if(disposed || scope!=expectedScope) return@withOwner
                    auth.deleteAccount(user) {if(background) DeletedAccountCleanup.record(getApplication(),user)}
                    if(background) runCatching {com.yurken.englishtales.analytics.ProductAnalytics.get(getApplication()).setConsent(false)}
                    if(background) LearningSyncRuntime.cancel(getApplication(),user)
                    mutations.trySend(Mutation(expectedScope) {
                        check(store.owner.id==user)
                        val cleaned=runCatching {
                            storeFactory(LearningOwner.Guest).use {it.forgetTransferTarget(user)}
                            store.eraseDeletedAccount()
                            if(background) DeletedAccountCleanup.complete(getApplication(),user)
                        }.isSuccess
                        // The account is gone; writes still held for it have nowhere to land.
                        changeOwner(LearningOwner.Guest,discardHeld=true)
                        viewModelScope.launch {runCatching {GoogleSignIn.clear(getApplication())}}
                        mutableAccount.value=mutableAccount.value.copy(message=if(cleaned) text(R.string.account_message_deleted) else text(R.string.account_message_cleanup_pending),messageTone=if(cleaned) MessageTone.Success else MessageTone.Warning)
                    })
                }
            } catch(failure: Exception) {
                if(failure is kotlinx.coroutines.CancellationException) throw failure
                mutations.trySend(Mutation(expectedScope) {
                    val again=(failure as? AuthFailure)?.code=="reauthentication_required"
                    mutableAccount.value=mutableAccount.value.copy(busy=false,needsSignIn=again || auth.current==null,
                        message=if(again) text(R.string.account_message_delete_reauth) else text(R.string.account_message_delete_failed),messageTone=if(again) MessageTone.Warning else MessageTone.Error)
                    if(background) LearningSyncRuntime.resume()
                })
            }
        }
    }
    suspend fun signInGoogle(acquire: suspend ()->GoogleIdentity) {
        if(mutableAccount.value.busy) return
        val expectedScope=scope
        interruptSync()
        mutableAccount.value=mutableAccount.value.copy(busy=true,message=text(R.string.account_message_google_select),messageTone=MessageTone.Progress)
        try {
            val identity=acquire()
            mutations.trySend(Mutation(expectedScope) {
                try {
                    requireSavedWrites()
                    val session=auth.signInGoogle(identity)
                    changeOwner(LearningOwner.Account(session.userId),session.email)
                    mutableAccount.value=mutableAccount.value.copy(message=text(R.string.account_message_google_signed_in),messageTone=MessageTone.Success)
                } catch (failure: Exception) {
                    if(auth.current!=null && auth.current?.userId!=store.owner.id) auth.clearLocal()
                    mutableAccount.value=mutableAccount.value.copy(busy=false,messageTone=MessageTone.Error,
                        message=if((failure as? AuthFailure)?.code=="pending_local_writes") text(R.string.write_error_pending_changes) else text(R.string.account_message_google_failed))
                    if(background) LearningSyncRuntime.resume()
                    scheduleSync()
                }
            })
        } catch (failure: Exception) {
            if(scope==expectedScope) mutableAccount.value=mutableAccount.value.copy(busy=false,messageTone=if((failure as? AuthFailure)?.code=="google_cancelled") MessageTone.Info else MessageTone.Error,message=when((failure as? AuthFailure)?.code) {
                "google_cancelled" -> text(R.string.account_message_google_cancelled)
                "google_not_configured" -> text(R.string.account_message_google_unavailable)
                "google_no_account" -> text(R.string.account_message_google_no_account)
                else -> text(R.string.account_message_google_selection_failed)
            })
            if(background) LearningSyncRuntime.resume()
            if(failure is kotlinx.coroutines.CancellationException) throw failure
            mutations.trySend(Mutation(expectedScope) {scheduleSync()})
        }
    }
    /** [fresherThanMillis] skips the request when this owner was verified that recently (app resumes after dialogs, pickers and ads). */
    fun verifyAccount(fresherThanMillis: Long=0) {
        val expectedScope=scope
        val now=System.nanoTime()/1_000_000
        if(fresherThanMillis>0 && verifiedAt.first==expectedScope && now-verifiedAt.second<fresherThanMillis) return
        if(mutableAccount.value.userId==null || !verifying.compareAndSet(false,true)) return
        viewModelScope.launch(Dispatchers.IO) {
            var verifiedEmail: String?=null
            var requiresSignIn=false
            var resultMessage: String
            try {
                val session=auth.verifyCurrent() ?: throw AuthFailure("sign_in_required")
                verifiedEmail=session.email
                verifiedAt=expectedScope to System.nanoTime()/1_000_000
                resultMessage=text(R.string.account_message_session_verified)
            } catch (failure: Exception) {
                requiresSignIn=auth.current==null
                resultMessage=if(requiresSignIn) text(R.string.account_message_session_expired_local) else text(R.string.account_message_offline_history_available)
            } finally {verifying.set(false)}
            mutations.trySend(Mutation(expectedScope) {
                if(!mutableAccount.value.busy) {
                    mutableAccount.value=mutableAccount.value.copy(email=verifiedEmail?:mutableAccount.value.email,needsSignIn=requiresSignIn,message=resultMessage,messageTone=if(requiresSignIn) MessageTone.Warning else MessageTone.Info)
                    scheduleSync()
                }
            })
        }
    }

    override fun onCleared() {
        disposed=true;syncEpoch++;syncTimer?.cancel()
        mutations.close()
        super.onCleared()
    }
}

private fun defaultLearningSync(): LearningAccountSync? =
    if(BuildConfig.SUPABASE_URL.isNotBlank() && BuildConfig.SUPABASE_PUBLISHABLE_KEY.startsWith("sb_publishable_"))
        LearningAccountSync(LearningSyncHttp(BuildConfig.SUPABASE_URL,BuildConfig.SUPABASE_PUBLISHABLE_KEY),BuildConfig.SUPABASE_URL)
    else null
