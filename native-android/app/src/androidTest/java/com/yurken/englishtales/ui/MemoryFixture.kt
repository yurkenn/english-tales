package com.yurken.englishtales.ui

import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.Composable
import com.yurken.englishtales.data.*
import kotlin.random.Random

/** Shared by the device assertions and gallery. Use the shipped text, no saved progress or network. */
internal class MemoryFixture {
    val now = 1_800_000_000_000L
    val actions = MemoryActions()
    val empty = MemoryBook("guest")
    private val stories = LearningContent.bundledStories.filter { it.level == "A1" }.take(4)
    private val words = stories.flatMap { it.vocabulary.orEmpty() }.distinctBy { it.id }
    val catalog = MemoryCatalog(stories, words, LearningContent.glossary)
    private val ids = stories.flatMap { it.vocabulary.orEmpty().take(3) }.map { it.id }.distinct()
    val snapshot = LearningSnapshot(savedWordIds = ids.toSet(), weakWordIds = ids, readerHintSeen = true)
    val selection = MemorySelection(catalog, snapshot, Encounters(saved = ids.associateWith { now - WEEK_MS }))
    val noWords = MemorySelection(catalog, LearningSnapshot(), Encounters())
    val list = selection.build(listOf(ids[0], ids[3], ids[6]), null, true)!!
    val listed = empty.list(list).mark(mapOf(list.stories.first().revision to 1))
    val questions = selection.questions(now, empty, Random(7))
    val started = empty.start(now, SupportLanguage.code, true, questions)
    val run = checkNotNull(started.run)
    val wrong = (run.question.correct(false) + 1) % 4
    val feedback = started.answer(0, Attempt(wrong, false))
    val listening = feedback.next(0, now).run!!
    val last = questions.lastIndex
    val complete = questions.indices.fold(started) { book, index ->
        val q = questions[index]
        val audio = q.listen != null
        book.answer(index, Attempt(if (index == 0) wrong else q.correct(audio), audio)).next(index, now)
    }
    val result = complete.history.single()
    val compared = complete.copy(history = listOf(result, result.copy(at = now - WEEK_MS,
        answers = result.answers.map { it.copy(right = false) })))
}

@Composable
internal fun fixedMemoryVoice(enabled: Boolean = true) = rememberNarrator { context ->
    object : Narrator(context, pack = VoicePack.EMPTY, speech = object : Speech {
        override fun initialize(listener: UtteranceProgressListener, ready: (Int?) -> Unit) {
            ready(if (enabled) null else com.yurken.englishtales.R.string.cihazin_ingilizce_ses_verisi_hazir)
        }
        override fun speak(text: String, id: String, flush: Boolean, pitch: Float?) = true
        override fun stop() = Unit
        override fun close() = Unit
    }) {
        override fun speakAll(texts: List<String>) = Unit
    }
}
