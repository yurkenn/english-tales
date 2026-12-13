package com.yurken.englishtales.data

import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** All dates are instants. Never infer a first encounter from a due date or a catalog publication. */
internal data class Encounters(
    val saved: Map<String, Long> = emptyMap(),
    val lookedUp: Map<String, Long> = emptyMap(),
    val finishedRevision: Map<String, Long> = emptyMap(),
    val finishes: Map<String, Int> = emptyMap(),
)

internal data class Scene(val story: Story, val line: StorySentence, val hit: PhraseMatcher.Match, val unique: Boolean) {
    val word get() = hit.word
    fun prompt(): GapPrompt? {
        if (!unique || !SentenceGap.usable(line.english) || word.word.count(Char::isLetter) < 2 ||
            word.translation.isBlank() || word.translation.equals(word.word, true) ||
            PhraseMatcher.find(line.english, listOf(word)).size > 1) return null
        // The option must fit the gap as written, including irregular verbs.
        return GapPrompt(word.id, line.english.substring(hit.start, hit.end), word.translation, line.english,
            hit.start, hit.end, story.title, story.revisionId, line.id, story.level)
    }
}

internal data class TrailRow(val scene: Scene, val matches: Int)

/** Index full tokens, keeping source offsets. Editorial links take precedence over inferred forms.
 * An unlinked homograph without a unique dictionary sense is deliberately left out. */
private class SceneMatcher(words: List<WordInfo>, private val glossary: Glossary) {
    private val token = Regex("[\\p{L}\\p{N}]+")
    private val byId = words.associateBy { it.id }
    private val phrases = PhraseMatcher.Index(words.filter { PhraseMatcher.tokens(it.word).size > 1 })
    private val forms = words.groupBy { PhraseMatcher.tokens(it.word) }
    private val single = forms.filterKeys { it.size == 1 }.mapKeys { it.key.first() }

    // null means conflicting evidence. An empty list can still be a glossary-only word.
    private fun resolve(key: String): List<WordInfo>? {
        glossary.form(key)?.let { return single[it].orEmpty() }
        single[key]?.let { return it }
        if (glossary.defined(key)) return emptyList()
        // Do not turn an adverb into an adjective or guess past an explicit different stem.
        if (key.endsWith("ly")) return emptyList()
        val lemmas = Lemmatizer.candidates(key).drop(1).filter { glossary.defined(it) || it in single }
        if (lemmas.size > 1) return null
        return single[lemmas.singleOrNull()].orEmpty()
    }

    fun scenes(story: Story): List<Scene> {
        val vocabulary = story.vocabulary?.associateBy { it.id } ?: byId
        return story.sentences.flatMap { line ->
            val links = story.sentenceWordIds?.get(line.id).orEmpty().mapNotNull(vocabulary::get)
            val index = if (story.sentenceWordIds == null) phrases else PhraseMatcher.Index(links)
            val explicit = PhraseMatcher.find(line.english, index)
            val hits = explicit.filter { match ->
                val word = byId[match.word.id]
                word != null && word.word.equals(match.word.word, true) && word.translation == match.word.translation &&
                    (if (story.sentenceWordIds == null) forms[PhraseMatcher.tokens(word.word)]?.size == 1
                    else links.count { it.word.equals(word.word, true) } == 1)
            }.toMutableList()
            token.findAll(line.english).forEach { span ->
                if (explicit.any { span.range.first in it.start until it.end }) return@forEach
                val key = span.value.lowercase()
                val candidates = resolve(key) ?: return@forEach
                // An irregular mapping and an editor pointing at a competing regular
                // stem (e.g. leave vs leaf) are conflicting evidence. Skip the token.
                val irregular = glossary.form(key)
                if (irregular != null && links.any { it.word.lowercase() != irregular &&
                        it.word.lowercase() in Lemmatizer.candidates(key) }) return@forEach
                val linked = candidates.filter { w -> links.any { it.id == w.id && it.translation == w.translation } }
                val word = (linked.ifEmpty { candidates }).singleOrNull()
                if (word == null || (story.sentenceWordIds != null && key == word.word.lowercase())) {
                    // An unlinked token opens the glossary in ReaderScreen. Keep that separate
                    // identity even when there is a study word with the same spelling.
                    val entry = glossary.lookup(key) ?: return@forEach
                    if (irregular != null && entry.lemma != irregular) return@forEach
                    if (candidates.size > 1 || key.endsWith("ly") && key != entry.lemma) return@forEach
                    if (links.any { it.word.equals(entry.lemma, true) }) return@forEach
                    hits += PhraseMatcher.Match(glossary.asWord(entry.lemma, entry), span.range.first, span.range.last + 1)
                    return@forEach
                }
                // Do not borrow an exact dictionary link the editor omitted, or a competing local meaning.
                if (links.any { it.id != word.id && it.word.equals(word.word, true) }) return@forEach
                if (vocabulary[word.id]?.translation?.let { it != word.translation } == true) return@forEach
                hits += PhraseMatcher.Match(word, span.range.first, span.range.last + 1)
                // Reader saves an unlinked inflection under glossary:<lemma>. Index that
                // identity too, but only for a unique, identical meaning.
                if (key != word.word.lowercase() && candidates.size == 1) {
                    val entry = glossary.lookup(key)
                    if (entry != null && entry.lemma.equals(word.word, true) && entry.gloss == word.translation)
                        hits += PhraseMatcher.Match(glossary.asWord(entry.lemma, entry), span.range.first, span.range.last + 1)
                }
            }
            hits.distinctBy { it.word.id }.map { hit ->
                // Two IDs can share a single inflection. A second offset reveals the gap.
                val repeated = hits.any { it.start != hit.start && it.word.word.equals(hit.word.word, true) }
                Scene(story, line, hit, !repeated)
            }
        }
    }
}

/** One immutable, lazily requested index. No learner state is captured in the index.
 * Content installation replaces the lists, including when the language changes. */
internal class MemoryCatalogCache {
    private val lock = Mutex()
    private class Entry(val owner: String, val stories: List<Story>, val words: List<WordInfo>,
        val glossary: Glossary, val catalog: MemoryCatalog)
    @Volatile private var entry: Entry? = null
    fun clear() { entry = null }

    suspend fun get(owner: String, stories: List<Story>, words: List<WordInfo>, glossary: Glossary) =
        withContext(Dispatchers.Default) {
            lock.withLock {
                val old = entry
                if (old != null && old.owner == owner && old.stories === stories && old.words === words &&
                    old.glossary === glossary) old.catalog
                else MemoryCatalog(stories, words, glossary).also { entry = Entry(owner, stories, words, glossary, it) }
            }
        }
}

internal class MemoryCatalog(stories: List<Story>, dictionary: List<WordInfo>, glossary: Glossary) {
    val dictionary = dictionary.distinctBy { it.id }
    val groups = SceneMatcher(this.dictionary, glossary).let { matcher ->
        stories.distinctBy { it.id }.filter(StoryFilters::readableOffline).flatMap(matcher::scenes)
            .groupBy { it.word.id }
    }
    val meanings = this.dictionary.groupBy { PhraseMatcher.tokens(it.word) }
    fun source(answer: Recall): Scene? = groups[answer.id]?.firstOrNull {
        it.story.id == answer.story && it.story.revisionId == answer.revision &&
            it.line.id == answer.line && it.line.english == answer.text && it.word.word == answer.word
    }
}

/** Cheap view of the shared index, refreshed for each visit and changed reading level or saved set. */
internal class MemorySelection(
    private val catalog: MemoryCatalog, private val snapshot: LearningSnapshot, private val met: Encounters,
) {
    private val readable = snapshot.savedWordIds.associateWith { id ->
        catalog.groups[id].orEmpty().filter {
            StoryFilters.levels.indexOf(it.story.level) in 0..StoryFilters.levels.indexOf(snapshot.level)
        }
    }.filterValues { it.isNotEmpty() }
    private val weak = snapshot.weakWordIds.withIndex().associate { it.value to it.index }
    val choices = readable.values.map { it.first().word }
        .sortedWith(compareBy<WordInfo> { weak[it.id] ?: Int.MAX_VALUE }
            .thenBy { snapshot.wordStates[it.id] == "known" }
            .thenBy { it.id !in snapshot.dueWordIds }
            .thenBy { snapshot.wordStability[it.id] ?: 0.0 }
            .thenBy { it.word.lowercase() }.thenBy { it.id })
    val suggested = choices.distinctBy { PhraseMatcher.tokens(it.word) }.take(5).map { it.id }

    fun trail(picks: List<String>, previous: Trail? = null): List<TrailRow> {
        val ids = picks.ifEmpty { suggested }.distinct().filter { it in snapshot.savedWordIds }.take(5)
        return ids.flatMap { readable[it].orEmpty() }.groupBy { it.story.id }.values.map { found ->
            val line = found.groupBy { it.line.id }.values.maxBy { group -> group.distinctBy { it.word.id }.size }
            TrailRow(line.first(), found.distinctBy { PhraseMatcher.tokens(it.word.word) }.size)
        }.sortedWith(compareByDescending<TrailRow> { it.matches }
            .thenBy {
                val story = it.scene.story
                (snapshot.storyProgress[story.id] ?: 0) >= 100 && snapshot.readingPositions[story.id]?.carriesTo(story) != false
            }
            .thenBy { previous?.stories?.any { row -> row.id == it.scene.story.id } == true }
            .thenBy { it.scene.story.id })
    }

    fun build(picks: List<String>, previous: Trail?, sample: Boolean): Trail? {
        val ids = picks.ifEmpty { suggested }.distinct().filter { it in readable }.take(5)
        if (ids.isEmpty()) return null
        val rows = trail(ids, previous).take(3).map {
            val story = it.scene.story
            TrailStory(story.id, story.revisionId, met.finishes[story.revisionId] ?: 0)
        }
        return if (rows.isEmpty()) null else Trail(ids, rows, sample)
    }

    fun current(trail: Trail): List<TrailRow> {
        val live = trail(trail.words).associateBy { it.scene.story.id }
        return trail.stories.mapNotNull { row -> live[row.id]?.takeIf { it.scene.story.revisionId == row.revision } }
    }

    fun questions(now: Long, book: MemoryBook, random: Random = Random.Default): List<MemoryQuestion> {
        val previous = book.history.firstOrNull()?.answers.orEmpty().associateBy { it.id }
        val recent = book.lookups.associateBy { it.id }
        val available = catalog.groups.filter { (id, occurrences) ->
            val word = occurrences.first().word
            val key = PhraseMatcher.tokens(word.word)
            (id in snapshot.savedWordIds && weekPassed(met.saved[id], now)) ||
                weekPassed(recent[id]?.at, now) ||
                (key.size == 1 && (catalog.meanings[key]?.size ?: 0) <= 1 && weekPassed(met.lookedUp[key.first()], now)) ||
                occurrences.any { weekPassed(met.finishedRevision[it.story.revisionId], now) }
        }
        val order = ReviewFocus.order(previous.keys.shuffled(random).take(4), snapshot.weakWordIds,
            snapshot.dueWordIds, available.keys.shuffled(random).sortedBy { Glossary.isLookupOnly(it) })
        val result = mutableListOf<MemoryQuestion>()
        val used = mutableSetOf<List<String>>()
        val lines = mutableSetOf<String>()
        for (id in order) {
            val occurrences = available[id] ?: continue
            val word = occurrences.first().word
            val key = PhraseMatcher.tokens(word.word)
            if (key in used) continue
            val old = previous[id]
            val lookup = recent[id] ?: recent[Glossary.ID_PREFIX + word.word.lowercase()]
            val scene = occurrences.shuffled(random).filter { it.prompt() != null }
                .minWithOrNull(compareBy<Scene> { it.line.english == old?.text }
                    .thenBy { it.line.id == lookup?.line || it.story.revisionId in met.finishedRevision }
                    .thenBy { it.line.english in lines }
                    .thenBy { it.story.level != snapshot.level }) ?: continue
            val prompt = checkNotNull(scene.prompt())
            val pool = catalog.dictionary.filter { !it.word.equals(word.word, true) && !it.word.equals(prompt.answer, true) }
            val gap = SentenceGap.session(listOf(prompt), pool, emptyList(), snapshot.level, random).singleOrNull() ?: continue
            val listening = if (old?.listened ?: (result.size % 2 == 1))
                ListeningQuiz.questions(listOf(word), pool, random).singleOrNull()?.takeIf { it.options.size == 4 }
            else null
            result += MemoryQuestion(scene.story.id, word.word, gap, listening)
            lines += scene.line.english
            used += key
            if (result.size == 8) break
        }
        return result.takeIf { it.size >= 6 }.orEmpty()
    }
}
