package com.yurken.englishtales.data

import kotlin.random.Random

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
            word.translation.isBlank() || word.translation.equals(word.word, true)) return null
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

    private fun resolve(key: String): List<WordInfo> {
        single[key]?.let { return it }
        glossary.form(key)?.let { return single[it].orEmpty() }
        if (glossary.defined(key)) return emptyList()
        // Do not turn an adverb into an adjective or guess past an explicit different stem.
        if (key.endsWith("ly")) return emptyList()
        val lemmas = Lemmatizer.candidates(key).drop(1).filter { glossary.defined(it) || it in single }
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
                    (story.sentenceWordIds != null || forms[PhraseMatcher.tokens(word.word)]?.size == 1)
            }.toMutableList()
            token.findAll(line.english).forEach { span ->
                if (explicit.any { span.range.first in it.start until it.end }) return@forEach
                val key = span.value.lowercase()
                val candidates = resolve(key)
                val linked = candidates.filter { w -> links.any { it.id == w.id && it.translation == w.translation } }
                val word = (linked.ifEmpty { candidates }).singleOrNull() ?: return@forEach
                // Do not borrow an exact dictionary link the editor omitted, or a competing local meaning.
                if (story.sentenceWordIds != null && !Glossary.isLookupOnly(word) && key == word.word.lowercase()) return@forEach
                if (links.any { it.id != word.id && it.word.equals(word.word, true) }) return@forEach
                if (vocabulary[word.id]?.translation?.let { it != word.translation } == true) return@forEach
                hits += PhraseMatcher.Match(word, span.range.first, span.range.last + 1)
            }
            hits.groupBy { it.word.id }.values.map { matches ->
                Scene(story, line, matches.first(), matches.size == 1 &&
                    PhraseMatcher.find(line.english, listOf(matches.first().word)).size <= 1)
            }
        }
    }
}

/** Built on Default from one catalog and one owner. Contains no network, clock or UI calls. */
internal class MemoryCatalog(
    stories: List<Story>, dictionary: List<WordInfo>, glossary: Glossary,
    private val snapshot: LearningSnapshot, private val met: Encounters,
) {
    private val dictionary = dictionary.distinctBy { it.id }
    private val words = (this.dictionary + snapshot.personalWords.values.filter { it.id in snapshot.savedWordIds } +
        met.lookedUp.keys.mapNotNull { key ->
            glossary.lookup(key)?.takeIf { it.lemma == key }?.let { glossary.asWord(key, it) }
        }.filterNot { w -> this.dictionary.any { it.word.equals(w.word, true) } }).distinctBy { it.id }
    private val matcher = SceneMatcher(words, glossary)
    private val scenes = stories.distinctBy { it.id }.filter(StoryFilters::readableOffline).flatMap(matcher::scenes)
    private val readable = scenes.filter {
        StoryFilters.levels.indexOf(it.story.level) in 0..StoryFilters.levels.indexOf(snapshot.level)
    }.groupBy { it.word.id }
    private val weak = snapshot.weakWordIds.withIndex().associate { it.value to it.index }
    val choices = words.filter { it.id in snapshot.savedWordIds && it.id in readable }
        .sortedWith(compareBy<WordInfo> { weak[it.id] ?: Int.MAX_VALUE }
            .thenBy { snapshot.wordStates[it.id] == "known" }
            .thenBy { it.id !in snapshot.dueWordIds }
            .thenBy { snapshot.wordStability[it.id] ?: 0.0 }
            .thenBy { it.word.lowercase() }.thenBy { it.id })
    val suggested = choices.take(5).map { it.id }

    fun trail(picks: List<String>, previous: Trail? = null): List<TrailRow> {
        val ids = picks.ifEmpty { suggested }.distinct().filter { it in snapshot.savedWordIds }.take(5)
        return ids.flatMap { readable[it].orEmpty() }.groupBy { it.story.id }.values.map { found ->
            val line = found.groupBy { it.line.id }.values.maxBy { group -> group.distinctBy { it.word.id }.size }
            TrailRow(line.first(), found.distinctBy { it.word.id }.size)
        }.sortedWith(compareByDescending<TrailRow> { it.matches }
            .thenBy { (snapshot.storyProgress[it.scene.story.id] ?: 0) >= 100 }
            .thenBy { previous?.stories?.any { row -> row.id == it.scene.story.id } == true }
            .thenBy { it.scene.story.id })
    }

    fun build(picks: List<String>, previous: Trail?, sample: Boolean): Trail? {
        val ids = picks.ifEmpty { suggested }.distinct().filter { it in suggested || it in readable && it in snapshot.savedWordIds }.take(5)
        if (ids.isEmpty()) return null
        val rows = trail(ids, previous).take(3).map {
            val story = it.scene.story
            TrailStory(story.id, story.revisionId, met.finishes[story.revisionId] ?: 0)
        }
        return if (rows.isEmpty()) null else Trail(ids, rows, sample)
    }

    fun current(trail: Trail): List<TrailRow> {
        val live = trail(trail.words).associateBy { it.scene.story.id }
        return trail.stories.mapNotNull { live[it.id] }
    }

    fun source(answer: Recall): Scene? = scenes.firstOrNull {
        it.story.id == answer.story && it.story.revisionId == answer.revision &&
            it.line.id == answer.line && it.line.english == answer.text && it.word.id == answer.id
    }

    fun questions(now: Long, book: MemoryBook, random: Random = Random.Default): List<MemoryQuestion> {
        val previous = book.history.firstOrNull()?.answers.orEmpty().associateBy { it.id }
        val recent = book.lookups.associateBy { it.id }
        val groups = scenes.groupBy { it.word.id }
        val keys = words.groupBy { PhraseMatcher.tokens(it.word) }
        val available = groups.filter { (id, occurrences) ->
            val word = occurrences.first().word
            val key = PhraseMatcher.tokens(word.word)
            (id in snapshot.savedWordIds && weekPassed(met.saved[id], now)) ||
                weekPassed(recent[id]?.at, now) ||
                (key.size == 1 && keys[key]?.size == 1 && weekPassed(met.lookedUp[key.first()], now)) ||
                occurrences.any { weekPassed(met.finishedRevision[it.story.revisionId], now) }
        }
        val order = ReviewFocus.order(previous.keys.toList(), snapshot.weakWordIds,
            snapshot.dueWordIds, available.keys.shuffled(random))
        val result = mutableListOf<MemoryQuestion>()
        val used = mutableSetOf<List<String>>()
        val lines = mutableSetOf<String>()
        for (id in order) {
            val occurrences = available[id] ?: continue
            val word = occurrences.first().word
            val key = PhraseMatcher.tokens(word.word)
            if (key in used) continue
            val old = previous[id]
            val scene = occurrences.shuffled(random).filter { it.prompt() != null }
                .minWithOrNull(compareBy<Scene> { it.line.english == old?.text }
                    .thenBy { it.line.english in lines }
                    .thenBy { it.line.id == recent[id]?.line || it.story.revisionId in met.finishedRevision }
                    .thenBy { it.story.level != snapshot.level }) ?: continue
            val prompt = checkNotNull(scene.prompt())
            val pool = dictionary.filter { !it.word.equals(word.word, true) && !it.word.equals(prompt.answer, true) }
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
