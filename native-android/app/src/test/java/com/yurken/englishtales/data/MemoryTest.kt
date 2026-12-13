package com.yurken.englishtales.data

import java.util.Base64
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class MemoryTest {
    private val now = 20 * LearningPolicy.DAY_MS - 1
    private val old = now - WEEK_MS
    private val empty = MemoryBook("guest")
    private fun word(id: String, text: String = id) = WordInfo(id, text, "meaning $id", "", "")
    private val words = listOf("cat","dog","bird","boat","train","river","cloud","book","tree").map { word(it) }
    private val saved = words.map { it.id }.toSet()
    private val snapshot = LearningSnapshot(savedWordIds = saved, weakWordIds = listOf("river","dog"))
    private fun story(id: String, text: String, level: String = "A1") =
        Story(id, id, "", level, "", "", "", listOf(StorySentence("sentence-$id", text, "")), revisionId = "rev-$id")
    private val stories = words.map { story(it.id, "I see a ${it.word} near my house.") }
    private val catalog = MemoryCatalog(stories, words, Glossary(emptyMap(), emptyMap(), words))
    private val met = Encounters(saved = saved.associateWith { old })
    private val questions = MemorySelection(catalog, snapshot, met).questions(now, empty, Random(1))
    private fun restart(book: MemoryBook) = MemoryCodec.decode(book.owner, MemoryCodec.encode(book))

    @Test fun savedWeakestReadableWordsRankUniqueCoverageAndThenUnfinishedStories() {
        val sources = listOf(story("a", "The dog and the river."), story("b", "Many dogs crossed the river."),
            story("c", "A dog saw another dog."), story("d", "There is one river."),
            story("e", "A dog and a cat near the river.", "A2"), story("f", "A category of something."))
        val index = MemoryCatalog(sources + sources, words, Glossary(emptyMap(), emptyMap(), words))
        val view = MemorySelection(index, snapshot.copy(storyProgress = mapOf("a" to 100)), Encounters(finishes = mapOf("rev-a" to 2)))
        assertEquals(listOf("river","dog"), view.suggested)
        val trail = view.build(emptyList(), null, true)!!
        assertEquals(listOf("b","a","c"), trail.stories.map { it.id })
        assertEquals("dogs", view.trail(listOf("dog")).first().scene.prompt()!!.answer)
        assertEquals(1, view.trail(listOf("dog","dog")).first().matches)
        val started = restart(empty.list(trail))
        assertEquals(started, started.mark(mapOf("rev-a" to 2)))
        val marked = started.mark(mapOf("rev-a" to 3))
        assertTrue(marked.trail!!.stories[1].done)
        assertEquals(marked, marked.list(trail))
        assertFalse(marked.sampledCheck)
        assertTrue(MemorySelection(index, LearningSnapshot(), met).current(trail).isEmpty())
        assertNull(view.build(listOf("deleted"), trail, false))
        assertEquals(5, MemorySelection(catalog, snapshot, met).suggested.size)
        assertEquals(5, MemorySelection(catalog, snapshot, met).build(saved.toList(), null, false)!!.words.size)
    }

    @Test fun glossaryInflectionsRespectExplicitFormsAndEditorialSenses() {
        val dict = listOf(word("leave"), word("leaf"), word("carry"), word("run"),
            word("noun","smile"), word("verb","smile"), word("quick"), word("go"))
        val glossary = Glossary(mapOf("cloud" to "bulut"), mapOf("leaves" to "leaf", "went" to "go"), dict)
        val line = story("one", "Leaves fell as smiling runners went running quickly and carried clouds.")
        val ambiguous = story("two", "They smile at the door.")
        val linked = story("three", "They smile at the door.").copy(vocabulary = dict,
            sentenceWordIds = mapOf("sentence-three" to listOf("verb")))
        val index = MemoryCatalog(listOf(line, ambiguous, linked), dict, glossary)
        assertEquals(setOf("leaf","run","go","carry","glossary:cloud","verb"), index.groups.keys.filterNot { it.startsWith("glossary:") && it != "glossary:cloud" }.toSet())
        assertEquals("running", index.groups.getValue("glossary:run").single().prompt()!!.answer)
        assertEquals("three", index.groups.getValue("verb").single().story.id)
        val onlyVerb = MemoryCatalog(listOf(line), listOf(word("leave")), glossary)
        assertNull(onlyVerb.groups["leave"])
        val changed = linked.copy(vocabulary = listOf(word("verb","smile").copy(translation = "different")))
        assertTrue(MemoryCatalog(listOf(changed), dict, glossary).groups.isEmpty())
    }

    @Test fun explicitLinkToCompetingStemDoesNotOfferWrongSense() {
        val dict = listOf(word("leaf"),word("leave"))
        val line = story("bus","The bus leaves at noon.").copy(vocabulary=dict,
            sentenceWordIds=mapOf("sentence-bus" to listOf("leave")))
        val index = MemoryCatalog(listOf(line),dict,Glossary(emptyMap(),mapOf("leaves" to "leaf"),dict))
        assertNull(index.groups["leaf"])
    }

    @Test fun glossaryFallbackCannotGuessPastConflictingOrMissingLemmas() {
        val dict = listOf(word("leave"))
        val source = story("one", "The leaves are here.")
        val glossary = Glossary(emptyMap(), mapOf("leaves" to "leaf"), dict)
        assertTrue(MemoryCatalog(listOf(source), dict, glossary).groups.isEmpty())
        val stems = Glossary(mapOf("hop" to "zıplamak", "hope" to "ummak"), emptyMap(), emptyList())
        val ambiguous = story("two", "They were hoping for rain.")
        assertTrue(MemoryCatalog(listOf(ambiguous), emptyList(), stems).groups.isEmpty())
    }

    @Test fun ageIsAnInstantAcrossMidnightAndAllThreeSourcesMustBeReal() {
        val six = saved.take(6)
        val mixed = Encounters(saved = six.take(2).associateWith { old }, lookedUp = six.drop(2).take(2).associateWith { old },
            finishedRevision = six.takeLast(2).associate { "rev-$it" to old })
        val view = MemorySelection(catalog, snapshot, mixed)
        assertTrue(view.questions(now - 1, empty).isEmpty())
        assertEquals(six.toSet(), view.questions(now, empty).map { it.prompt.wordId }.toSet())
        assertTrue(MemorySelection(catalog, snapshot.copy(savedWordIds = saved - six.first()), mixed).questions(now, empty).isEmpty())
        assertTrue(view.questions(old - 1, empty).isEmpty())
        assertFalse(weekPassed(null, now))
        assertFalse(weekPassed(0, now))
        assertFalse(weekPassed(Long.MAX_VALUE, now))
        assertFalse(weekPassed(now, now + 1))
        val book = empty.lookup("tree", "line", old).lookup("tree", "other", now)
        assertEquals(old, book.lookups.single().at)
        assertEquals(7, view.questions(now, book).size)
    }

    @Test fun newContextPreferredAndNoStaleLinksAfterRevisionOrRemoval() {
        val other = story("other", "Another dog came in the afternoon.")
        val expanded = MemoryCatalog(stories + other, words, Glossary(emptyMap(), emptyMap(), words))
        val view = MemorySelection(expanded, snapshot, met)
        val book = empty.lookup("dog", "sentence-dog", old)
        val draw = view.questions(now, book, Random(4))
        val q = draw.single { it.prompt.wordId == "dog" }
        assertEquals("other", q.story)
        val run = book.start(now, "tr", false, draw).run!!
        val answer = run.copy(attempts = draw.map { Attempt(0,false) }).result(now).answers.single { it.id == "dog" }
        assertNotNull(expanded.source(answer))
        assertNull(catalog.source(answer))
        assertNull(expanded.source(answer.copy(revision = "new")))
        assertNull(expanded.source(answer.copy(text = "replacement")))
        val trail = Trail(listOf("dog"), listOf(TrailStory("other","new",0)), false)
        assertTrue(view.current(trail).isEmpty())
    }

    @Test fun consumeOnlyOnValidStartThenResumeAndFinishRegardlessOfPolicyAndClock() {
        assertEquals(8, questions.size)
        assertTrue(questions.any { it.listen != null })
        assertEquals(empty, empty.start(now, "tr", true, questions.take(5)))
        assertEquals(empty, empty.start(now, "tr", true, questions + questions.first()))
        var book = restart(empty.start(now, "tr", true, questions))
        assertTrue(book.sampledCheck)
        assertFalse(book.sampledTrail)
        assertFalse(book.accepts("account", book))
        assertFalse(book.accepts("guest", empty))
        assertEquals(book, book.next(0, now))
        for ((index,q) in questions.withIndex()) {
            val audio = q.listen != null
            val first = Attempt(q.correct(audio), audio)
            val before = book
            book = restart(book.answer(index, first))
            assertFalse(book.accepts("guest", before))
            assertEquals(book, book.answer(index, Attempt((first.index + 1) % 4, audio)))
            MemoryAccess.entries.forEach { assertEquals(MemoryAccess.Open, book.checkAccess(it)) }
            book = restart(book.next(index, old))
        }
        assertNull(book.run)
        assertEquals(MemoryAccess.Plans, book.checkAccess(MemoryAccess.Plans))
        assertTrue(book.history.single().answers.all { it.right })
        assertFalse(book.due(now + WEEK_MS - 1))
        assertTrue(book.due(now + WEEK_MS))
        assertNull(book.start(now + WEEK_MS, "tr", true, questions).run)
        assertNotNull(book.start(now + WEEK_MS, "tr", false, questions).run)
        assertEquals(MemoryAccess.Open, memoryAccess(false,false,true,false,true))
        assertEquals(MemoryAccess.Open, memoryAccess(true,true,false,false,true))
        assertEquals(MemoryAccess.Open, memoryAccess(true,true,true,true,true))
        assertEquals(MemoryAccess.Waiting, memoryAccess(true,false,true,true,false))
        assertEquals(MemoryAccess.Sample, memoryAccess(true,true,true,false,false))
        assertEquals(MemoryAccess.Plans, memoryAccess(true,true,true,false,true))
    }

    @Test fun onlyTwelveResultsSurviveAndOnlyOneCompletionPerRound() {
        var book = empty
        repeat(14) { round ->
            val start = now + round * WEEK_MS
            book = book.start(start, "tr", false, questions)
            for (i in questions.indices) {
                book = book.answer(i, Attempt(0,false)).next(i,start)
                assertEquals(book,book.next(i,start))
            }
        }
        assertEquals(12,restart(book).history.size)
        assertEquals(now + 2 * WEEK_MS,book.history.last().at)
    }

    @Test fun sameSpellingCannotRevealTheGapOrCountAsTwoQuestions() {
        val repeated = story("repeat","A dog watched the dogs on the hill.")
        val index = MemoryCatalog(listOf(repeated),words,Glossary(emptyMap(),emptyMap(),words))
        assertNull(index.groups.getValue("dog").single().prompt())
        assertNull(index.groups.getValue("glossary:dog").single().prompt())
        val aliases = listOf(word("first","smile"),word("second","smile"))
        val linked = aliases.map { w ->
            story(w.id,"A smile can make a difference.").copy(vocabulary=aliases,
                sentenceWordIds=mapOf("sentence-${w.id}" to listOf(w.id)))
        }
        val all = words.take(5) + aliases
        val less = MemoryCatalog(stories.take(5) + linked,all,Glossary(emptyMap(),emptyMap(),all))
        val selected = all.map { it.id }.toSet()
        val draw = MemorySelection(less,LearningSnapshot(savedWordIds=selected),
            Encounters(saved=selected.associateWith { old })).questions(now,empty)
        assertEquals(6,draw.size)
        assertEquals(1,draw.count { it.word=="smile" })
    }

    @Test fun comparisonsExcludeDifferentWordsMeaningsModesLanguagesAndDuplicateRows() {
        val a = Recall("a","cat","kedi","a","r","s","A cat slept.",false,true)
        val b = a.copy(id="b",word="dog",meaning="köpek")
        val last = MemoryResult(old,"tr",listOf(a,b))
        val current = MemoryResult(now,"tr",listOf(a.copy(right=false),a,b.copy(listened=true)))
        assertEquals(Comparison(1,1,0), current.compare(last))
        assertNull(current.compare(null))
        assertNull(current.compare(last.copy(language="es")))
        assertNull(current.compare(last.copy(answers=listOf(a.copy(meaning="different"), b.copy(id="c")))))
    }

    @Test fun corruptOversizedAndUnknownVersionResetPayloadButRetainReadableOwnerFlags() {
        fun encoded(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)
        fun read(raw: String) = MemoryCodec.recover("guest", raw) { Base64.getDecoder().decode(it) }
        for (trail in listOf(true,false)) for (check in listOf(true,false)) {
            val fresh = empty.copy(sampledTrail=trail, sampledCheck=check)
            val bytes = MemoryCodec.encode(fresh.lookup("id", "line", old))
            assertEquals(fresh, read(encoded(bytes.copyOf(14))))
            assertEquals(fresh, read(encoded(bytes) + "a".repeat(MemoryCodec.MAX_BYTES * 2)))
            assertEquals(fresh, read(encoded(bytes.apply { this[3] = 9 })))
            assertEquals(fresh, read(encoded(bytes).take(24) + "!!!"))
        }
        assertEquals(empty, read("not usable"))
        assertEquals(empty, read(encoded(MemoryCodec.encode(MemoryBook("other", true,true)))))
        val full = (1..300).fold(empty) { b, i -> b.lookup("w$i","s",old) }
        assertEquals(256, restart(full).lookups.size)
    }
}
