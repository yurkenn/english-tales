package com.yurken.englishtales.data

import android.content.Context
import org.json.JSONObject
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf

data class WordInfo(val id: String, val word: String, val translation: String, val pronunciation: String, val example: String)
/** [translation] is in the reader's support language ([SupportLanguage]); the story text is always English. */
data class StorySentence(val id: String, val english: String, val translation: String)

/** Language of the translations shown next to the English content; English is always the lesson language. */
object SupportLanguage {
    const val DEFAULT = "tr"
    val enabled = listOf(DEFAULT, "es-419", "pt-BR", "id", "ar", "vi", "hi", "ru", "bn", "ur", "th", "fa")
    fun resolve(preferred: List<java.util.Locale>, available: List<String> = enabled): String =
        preferred.firstNotNullOfOrNull { locale ->
            (when (val language = com.yurken.englishtales.AppLanguage.languageCode(locale)) { "es" -> "es-419"; "pt" -> "pt-BR"; else -> language }).takeIf { it in available }
        } ?: DEFAULT

    @Volatile var code: String = DEFAULT
        private set

    internal fun configure(context: Context) {
        code = TranslationLanguage.effective(context)
    }

    /**
     * Reads [lang] from an optional per-language map (`{"tr": "…"}`), falling back to the legacy
     * Turkish field that older catalogs, caches and released servers still provide.
     */
    fun pick(item: JSONObject, mapKey: String, legacyKey: String, lang: String = code): String {
        item.optJSONObject(mapKey)?.optString(lang)?.takeIf { it.isNotBlank() }?.let { return it }
        ContentTranslations.pick(item, mapKey, legacyKey, lang)?.let { return it }
        // New/edited server text without a matching translation stays English, never an unrelated old translation.
        if (lang != DEFAULT) return when (legacyKey) {
            "turkish" -> item.getString("english")
            "translation" -> item.getString("word")
            else -> ContentTranslations.descriptionFallback
        }
        require(lang == DEFAULT) { "Missing $lang translation" }
        return item.getString(legacyKey)
    }
}
data class Story(
    val id: String,
    val title: String,
    val author: String,
    val level: String,
    val genre: String,
    val description: String,
    val coverKey: String,
    val sentences: List<StorySentence>,
    val revisionId: String = ContentRevisionIds.bundled(id),
    val coverFile: String? = null,
    val vocabulary: List<WordInfo>? = null,
    val sentenceWordIds: Map<String, List<String>>? = null,
    /** First publication of the story (not of this revision); null for bundled content. */
    val addedAt: java.time.Instant? = null,
    /** English comprehension questions shown after reading (Q5.3); empty when the story has none. */
    val questions: List<StoryQuestion> = emptyList(),
    /** Library categories (Q4.5) in vocabulary order; empty when the source predates tags. */
    val tags: List<StoryTag> = emptyList()
)

/** A library category such as a fairy tale or fable; [name] is in the support language. */
data class StoryTag(val id: String, val name: String) {
    companion object {
        private val genreTags = mapOf("Macera" to "macera", "Gizem" to "gizem", "Günlük yaşam" to "gunluk-yasam")
        /** Stories from servers or caches without tags fall back to their genre, which every story has. */
        fun of(story: Story): List<StoryTag> = story.tags.ifEmpty {
            val id = genreTags[story.genre] ?: story.genre
            listOf(StoryTag(id, ContentTranslations.tag(id, story.genre)))
        }
        /** Reads `[{id, name}]` (revision documents) or `["id"]` with [names] (the bundled catalog). */
        fun parse(array: org.json.JSONArray?, names: Map<String, String> = emptyMap()): List<StoryTag> = (0 until (array?.length() ?: 0)).mapNotNull { i ->
            array!!.optJSONObject(i)?.let {
                val id = it.optString("id")
                val name = it.optString("name").ifBlank { names[id] ?: id }
                StoryTag(id, if (it.optString("lang") == SupportLanguage.code) name else ContentTranslations.tag(id, name))
            }
                ?: array.optString(i).takeIf { it.isNotBlank() }?.let { StoryTag(it, names[it] ?: it) }
        }.filter { it.id.isNotBlank() }.distinctBy { it.id }
    }
}

/** A multiple-choice comprehension question; [answer] indexes [options]. */
data class StoryQuestion(val id: String, val kind: String, val prompt: String, val options: List<String>, val answer: Int) {
    companion object {
        /** Reads `questions` from a bundled story or a downloaded revision; invalid entries are dropped. */
        fun parse(array: org.json.JSONArray?): List<StoryQuestion> = (0 until (array?.length() ?: 0)).mapNotNull { i ->
            runCatching {
                val item = array!!.getJSONObject(i)
                val raw = item.getJSONArray("options")
                val options = (0 until raw.length()).map { raw.getString(it) }
                val question = StoryQuestion(item.getString("id"), item.getString("kind"), item.getString("prompt"), options, item.getInt("answer"))
                question.takeIf { it.isValid() }
            }.getOrNull()
        }
    }
    fun isValid() = kind in setOf("main", "detail", "inference") && prompt.isNotBlank() && options.size in 2..4 &&
        options.all { it.isNotBlank() } && options.map { it.trim().lowercase() }.distinct().size == options.size && answer in options.indices
}

private fun canonicalWordText(words: List<WordInfo>) = words.distinctBy {it.word.lowercase(java.util.Locale.ROOT)}
    .associateBy {it.word.lowercase(java.util.Locale.ROOT)}

private data class Catalog(
    val words: List<WordInfo>,
    val wordById: Map<String, WordInfo>,
    val wordByText: Map<String, WordInfo>,
    val stories: List<Story>,
    val storyById: Map<String, Story>
) {
    /** Thread that built [phrases]; lets tests check that the pre-warm ran off the installing thread. */
    @Volatile var phrasesBuiltOn: Thread? = null
        private set
    // Synchronized lazies: the pre-warm and a reader racing it build each value once and share it.
    val phrases by lazy { PhraseMatcher.Index(words).also { phrasesBuiltOn = Thread.currentThread() } }
    val glossary by lazy { LearningContent.glossarySource.let { (entries, forms) -> Glossary(entries, forms, words) } }
    /** Revision of the first story, in catalog order, that teaches each word; built once instead of per word event. */
    val wordRevisions: Map<String, String> by lazy {
        HashMap<String, String>().also { map -> stories.forEach { story -> storyWords(story, phrases).forEach { map.putIfAbsent(it.id, story.revisionId) } } }
    }
}

private fun sentenceWords(story: Story, sentence: StorySentence, phrases: PhraseMatcher.Index): List<WordInfo> =
    if (story.vocabulary != null) story.vocabulary.filter { it.id in story.sentenceWordIds.orEmpty()[sentence.id].orEmpty() }
    else PhraseMatcher.find(sentence.english, phrases).map { it.word }.distinctBy { it.id }

private fun storyWords(story: Story, phrases: PhraseMatcher.Index): List<WordInfo> =
    story.sentences.flatMap { sentenceWords(story, it, phrases) }.distinctBy { it.id }

/** A learning word or one of the learner's saved glossary words. */
fun LearningSnapshot.wordFor(id: String): WordInfo? = LearningContent.wordById[id] ?: personalWords[id]?.let { word ->
    val lemma = Glossary.lemmaOf(word)
    LearningContent.glossary.lookup(lemma)?.takeIf { it.lemma == lemma }
        ?.let {word.copy(translation = it.gloss)} ?: word
}
/** Saved words in dictionary order, then saved glossary words in the order they were added. */
fun LearningSnapshot.savedWordList(): List<WordInfo> = (LearningContent.words+personalWords.keys.mapNotNull(::wordFor)).filter {it.id in savedWordIds}

/** Sentence IDs are stable across revisions, so a position carries over while its sentence still exists. */
fun ReadingPosition.carriesTo(story: Story) = revisionId==story.revisionId || story.sentences.any {it.id==sentenceId}

/** The saved older revision to reopen, or null when the current revision continues the position. */
fun LearningSnapshot.resumeRevision(storyId: String): String? {
    val position=readingPositions[storyId] ?: return null
    if(LearningContent.storyById[storyId]?.let(position::carriesTo)==true) return null
    return position.revisionId.takeIf {LearningContent.revision(it)!=null}
}

fun LearningSnapshot.progressFor(story: Story): Int {
    val position=readingPositions[story.id]
    if(position!=null && !position.carriesTo(story)) return 0
    if(position==null && story.revisionId!=ContentRevisionIds.bundled(story.id) && !LearningContent.legacyProgressCarriesTo(story)) return 0
    return storyProgress[story.id]?:0
}

/** Versioned, bundled content. User progress refers to stable IDs rather than list positions. */
object LearningContent {
    private var catalog: Catalog? by mutableStateOf(null)
    private val pinned = java.util.concurrent.ConcurrentHashMap<String, Story>()
    private val historical = java.util.concurrent.ConcurrentHashMap<String, Story>()
    private val wordSources = java.util.concurrent.ConcurrentHashMap<String, String>()

    val words: List<WordInfo> get() = current().words
    val wordById: Map<String, WordInfo> get() = current().wordById
    val wordByText: Map<String, WordInfo> get() = current().wordByText
    /** Every dictionary word and phrase, for bundled stories that have no per-sentence links. */
    val phraseIndex: PhraseMatcher.Index get() = current().phrases
    /** Lookup for every other token (Q4.3a); learning words of the current catalog are part of it. */
    val glossary: Glossary get() = current().glossary
    val stories: List<Story> get() = current().stories
    val storyById: Map<String, Story> get() = current().storyById.let { if (pinned.isEmpty()) it else it + pinned }

    private val loadLock = Any()
    @Volatile private var loadedLanguage: String? = null

    /** Background work that builds the reader's lookups before the first reader composition needs them. */
    private val prewarmScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)

    /** The pre-warm of the latest installed catalog; tests join it. */
    @Volatile internal var prewarmJob: kotlinx.coroutines.Job? = null
        private set

    @Volatile private var prewarmTarget: Catalog? = null

    /**
     * Builds the phrase index and glossary of [target] on [kotlinx.coroutines.Dispatchers.Default], so the
     * first reader composition finds them ready. Idempotent: the values are per-catalog synchronized lazies,
     * so a newer install brings its own and a pre-warm of a replaced catalog is skipped.
     */
    private fun prewarm(target: Catalog) {
        prewarmTarget = target
        prewarmJob = prewarmScope.launch {
            if (prewarmTarget !== target) return@launch
            // A failure here must not crash the app; the reader builds (and reports) it on first use as before.
            runCatching { target.phrases; target.glossary }
        }
    }

    /** The packaged stories, unchanged after a remote catalog is installed. */
    @Volatile private var bundled: List<Story>? = null
    val bundledStories: List<Story> get() = checkNotNull(bundled) { "LearningContent.initialize must run before UI" }
    internal val bundledRevisions: List<Story> get() = bundledStories + legacyBundled
    internal fun legacyProgressCarriesTo(story: Story) = legacyBundled.firstOrNull {it.id == story.id}
        ?.sentences?.all {old -> story.sentences.any {it.id == old.id}} == true

    /** Legacy published rows omitted questions. Reuse shipped questions only for exactly the same English source. */
    internal fun questionsForUnchangedSource(id: String, sentences: List<StorySentence>): List<StoryQuestion> =
        bundled?.firstOrNull { it.id == id }
            ?.takeIf { story -> story.sentences.map { it.id to it.english } == sentences.map { it.id to it.english } }
            ?.questions.orEmpty()

    /** Bundled tag vocabulary order; tags only known from the server sort after these. */
    @Volatile var tagOrder: List<String> = emptyList()
        private set

    /** Bundled `glossary/<lang>.json`, kept across remote catalog installs; empty when the file is absent. */
    @Volatile internal var glossarySource: Pair<Map<String, String>, Map<String, String>> = emptyMap<String, String>() to emptyMap()
        private set

    /** The bundled words by level, in the support language. */
    @Volatile var levelWords: LevelWords = LevelWords.EMPTY
        private set

    /** True once the bundled catalog is installed; readable from composition. */
    val ready: Boolean get() = catalog != null

    /** Parses the bundled catalog off the main thread (~150 ms on an emulator); safe to call repeatedly. */
    suspend fun load(context: Context) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { initialize(context) }

    /** Blocking variant for callers that already run off the UI thread (stores, workers, tests). */
    fun initialize(context: Context) {
        synchronized(loadLock) {
            SupportLanguage.configure(context)
            if (catalog != null && loadedLanguage == SupportLanguage.code) return
            pinned.clear(); historical.clear(); wordSources.clear()
            parse(context).let { catalog = it; bundled = it.stories; loadedLanguage = SupportLanguage.code; prewarm(it); legacyBundled.forEach(::retain) }
        }
    }

    /** Installs a catalog without the bundled assets, for JVM tests that have no [Context]. */
    @androidx.annotation.VisibleForTesting
    internal fun initializeForTest(words: List<WordInfo>, stories: List<Story>) = synchronized(loadLock) {
        Catalog(words, words.associateBy { it.id }, canonicalWordText(words), stories, stories.associateBy { it.id })
            .let { catalog = it; bundled = it.stories; prewarm(it) }
    }

    /** Thread that built the current catalog's phrase index, or null while it is not built yet. */
    @androidx.annotation.VisibleForTesting
    internal fun phraseIndexBuiltOn(): Thread? = current().phrasesBuiltOn

    @androidx.annotation.VisibleForTesting
    internal fun resetForTest() = synchronized(loadLock) { catalog = null; bundled = null; loadedLanguage = null; legacyBundled = emptyList(); pinned.clear(); historical.clear(); wordSources.clear() }

    private var legacyBundled: List<Story> = emptyList()

    private fun parse(context: Context): Catalog {
        val json = context.assets.open("catalog/v2.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        val root = JSONObject(json)
        require(root.getInt("schemaVersion") in 1..2) { "Unsupported catalog schema" }
        ContentTranslations.install(root, SupportLanguage.code, com.yurken.englishtales.AppLanguage.wrap(context).getString(com.yurken.englishtales.R.string.content_untranslated_description))
        val levels = LevelWords.load(context.assets, SupportLanguage.code)
        levelWords = levels
        glossarySource = levels.extend(try {
            Glossary.parse(context.assets.open("glossary/${SupportLanguage.code}.json").bufferedReader(Charsets.UTF_8).use { it.readText() })
        } catch (missing: java.io.FileNotFoundException) { emptyMap<String, String>() to emptyMap() })

        val wordArray = root.getJSONArray("words")
        val parsedWords = (0 until wordArray.length()).map { index ->
            val item = wordArray.getJSONObject(index)
            WordInfo(item.getString("id"), item.getString("word"), SupportLanguage.pick(item, "translations", "translation"), item.getString("pronunciation"), item.getString("example"))
        }
        require(parsedWords.map { it.id }.distinct().size == parsedWords.size) { "Duplicate word ID" }

        val tagArray = root.optJSONArray("tags") ?: org.json.JSONArray()
        val tagNames = (0 until tagArray.length()).associate { i -> tagArray.getJSONObject(i).let { tag ->
            val names = tag.optJSONObject("names")
            tag.getString("id") to (names?.optString(SupportLanguage.code)?.takeIf { it.isNotBlank() } ?: names?.optString(SupportLanguage.DEFAULT)?.takeIf { it.isNotBlank() } ?: tag.getString("id"))
        } }
        tagOrder = tagNames.keys.toList()
        val storyArray = root.getJSONArray("stories")
        val parsedStories = (0 until storyArray.length()).map { index -> parseBundledStory(storyArray.getJSONObject(index), tagNames) }
        val legacyCatalog = root.optJSONObject("legacyCatalog")
        val legacy = legacyCatalog?.optJSONArray("stories")
        val legacyWordRows = legacyCatalog?.optJSONArray("words")
        val legacyWords = (0 until (legacyWordRows?.length() ?: 0)).map { i -> legacyWordRows!!.getJSONObject(i).let {
            WordInfo(it.getString("id"), it.getString("word"), SupportLanguage.pick(it, "translations", "translation"), it.getString("pronunciation"), it.getString("example"))
        } }
        val legacyPhrases = PhraseMatcher.Index(legacyWords)
        legacyBundled = (0 until (legacy?.length() ?: 0)).map { i ->
            val story = parseBundledStory(legacy!!.getJSONObject(i), tagNames)
            // Freeze revision-1 links against its original dictionary, not the expanded current dictionary.
            val matches = story.sentences.associate { sentence -> sentence.id to PhraseMatcher.find(sentence.english, legacyPhrases).map {it.word}.distinctBy {it.id} }
            story.copy(vocabulary=matches.values.flatten().distinctBy {it.id}, sentenceWordIds=matches.mapValues {(_, words) -> words.map {it.id}})
        }
        require(parsedStories.isNotEmpty()) { "Catalog has no stories" }
        require(parsedStories.map { it.id }.distinct().size == parsedStories.size) { "Duplicate story ID" }

        return Catalog(
            parsedWords, parsedWords.associateBy { it.id }, canonicalWordText(parsedWords),
            parsedStories, parsedStories.associateBy { it.id }
        )
    }

    /** Schema 1 keeps dictionary matching; schema 2 carries immutable editorial revisions and links. */
    internal fun parseBundledStory(item: JSONObject, tagNames: Map<String, String> = emptyMap()): Story {
        val sentenceArray = item.getJSONArray("sentences")
        val sentences = (0 until sentenceArray.length()).map { i -> sentenceArray.getJSONObject(i).let {
            StorySentence(it.getString("id"), it.getString("english"), SupportLanguage.pick(it, "translations", "turkish"))
        } }
        require(sentences.isNotEmpty() && sentences.map {it.id}.distinct().size == sentences.size)
        val vocabulary = item.optJSONArray("vocabulary")?.let { words -> (0 until words.length()).map { i -> words.getJSONObject(i).let {
            WordInfo(it.getString("id"), it.getString("word"), SupportLanguage.pick(it, "translations", "translation"), it.getString("pronunciation"), it.getString("example"))
        } } }
        val mapping = vocabulary?.let { words ->
            require(words.map {it.id}.distinct().size == words.size)
            val links = item.getJSONObject("sentenceWordIds")
            links.keys().asSequence().associateWith { sentence ->
                require(sentences.any {it.id == sentence})
                val ids = links.getJSONArray(sentence).let { rows -> (0 until rows.length()).map {rows.getString(it)} }
                require(ids.distinct().size == ids.size && ids.all {id -> words.any {it.id == id}})
                ids
            }
        }
        val id = item.getString("id")
        return Story(id, item.getString("title"), item.getString("author"), item.getString("level"), item.getString("genre"),
            SupportLanguage.pick(item, "descriptions", "description"), item.getString("coverKey"), sentences,
            revisionId = item.optString("revisionId").takeIf {it.isNotBlank()}?.let {java.util.UUID.fromString(it).toString()} ?: ContentRevisionIds.bundled(id),
            vocabulary = vocabulary, sentenceWordIds = mapping,
            addedAt = item.optString("addedAt").takeIf {it.isNotBlank()}?.let {java.time.OffsetDateTime.parse(it).toInstant()},
            questions = StoryQuestion.parse(item.optJSONArray("questions")), tags = StoryTag.parse(item.optJSONArray("tags"), tagNames))
    }

    /** Published stories use their editor links; bundled stories match the shared dictionary. */
    fun wordsForSentence(story: Story, sentence: StorySentence): List<WordInfo> =
        story.vocabulary?.filter {it.id in story.sentenceWordIds.orEmpty()[sentence.id].orEmpty()} ?: sentenceWords(story, sentence, phraseIndex)

    fun wordsForStory(story: Story): List<WordInfo> = if(story.vocabulary != null)
        story.sentences.flatMap {wordsForSentence(story,it)}.distinctBy {it.id} else storyWords(story, phraseIndex)

    /** Pinned revisions win, then the first catalog story that teaches the word, then a retained older revision. */
    fun revisionForWord(wordId: String): String? = pinned.values.firstOrNull { story -> wordsForStory(story).any {it.id==wordId} }?.revisionId
        ?: current().wordRevisions[wordId] ?: wordSources[wordId]

    /** The original linear scan, kept so tests can check [revisionForWord] against it. */
    @androidx.annotation.VisibleForTesting
    internal fun revisionForWordByScan(wordId: String): String? = (pinned.values + stories).firstOrNull { story -> wordsForStory(story).any {it.id==wordId} }?.revisionId ?: wordSources[wordId]

    fun retain(story: Story) {
        historical[story.revisionId] = story
        wordsForStory(story).forEach {wordSources[it.id]=story.revisionId}
    }

    fun pin(story: Story) { pinned[story.id] = story; retain(story) }
    fun unpin(story: Story) { if (pinned[story.id] === story) pinned.remove(story.id) }
    fun revision(id: String): Story? = pinned.values.firstOrNull {it.revisionId==id} ?: stories.firstOrNull {it.revisionId==id} ?: historical[id]

    /** Publish on the main thread; keep learned vocabulary from previous content revisions. */
    fun install(stories: List<Story>, historicalWords: List<WordInfo> = emptyList()) {
        val words = (current().words + historicalWords + stories.flatMap { it.vocabulary.orEmpty() }).associateBy { it.id }.values.toList()
        Catalog(words, words.associateBy { it.id }, canonicalWordText(words), stories, stories.associateBy { it.id })
            .let { catalog = it; prewarm(it) }
    }

    /** Most recently added first. Undated stories keep catalog order, later entries counting as newer. */
    fun newestStories(limit: Int): List<Story> = stories.withIndex()
        .sortedWith(compareByDescending<IndexedValue<Story>> { it.value.addedAt }.thenByDescending { it.index })
        .take(limit).map { it.value }

    fun recommendedStory(level: String, genre: String, progress: Map<String,Int> = emptyMap()): Story? =
        stories.sortedBy { (if(it.level==level) 0 else 4) + (if(it.genre==genre) 0 else 1) + (if(progress[it.id]==100) 2 else 0) }.firstOrNull()

    private fun current() = checkNotNull(catalog) { "LearningContent.initialize must run before UI" }
}
