package com.yurken.englishtales.data

import android.content.res.AssetManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.FileNotFoundException

/** What the words of a set have in common; the last four hold the words without a topic. */
enum class WordTheme { people, home, food, clothes, body, school, work, town, travel, nature, leisure, actions, describing, things, small }

/** About ten words of one level and theme; [number] counts the sets of that theme from 1, or is 0 when there is only one. */
data class WordSet(val level: String, val theme: WordTheme, val number: Int, val words: List<String>)

/**
 * The bundled level words (tooling/build_level_words.py): CEFR-levelled words in themed sets, beyond the ones the stories
 * teach. [meanings] holds only words the glossary does not explain, or explains in another sense.
 */
class LevelWords(val sets: Map<String, List<WordSet>>, private val examples: Map<String, String>,
    private val meanings: Map<String, String>, reader: List<String>, private val forms: Map<String, String>) {

    /** The words that also explain a tapped word in a story. */
    private val readerMeanings = reader.mapNotNull { word -> meanings[word]?.let { word to it } }.toMap()

    /** The glossary keeps its own entry and form for a word it already has. */
    fun extend(glossary: Pair<Map<String, String>, Map<String, String>>) = (readerMeanings + glossary.first) to (forms + glossary.second)

    /** A learning word keeps its id; any other word is saved like a glossary word. Null when no meaning is known. */
    fun word(lemma: String): WordInfo? {
        val own = LearningContent.wordByText[lemma] ?: (meanings[lemma] ?: LearningContent.glossary.lookup(lemma)?.takeIf { it.lemma == lemma }?.gloss)
            ?.let { LearningContent.glossary.asWord(lemma, Glossary.Entry(lemma, it)) }
        return own?.copy(example = examples[lemma] ?: own.example)
    }

    companion object {
        val EMPTY = LevelWords(emptyMap(), emptyMap(), emptyMap(), emptyList(), emptyMap())

        fun load(assets: AssetManager, language: String): LevelWords = try {
            fun read(name: String) = assets.open("levels/$name.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            parse(read("words"), read(language))
        } catch (missing: FileNotFoundException) { EMPTY }

        fun parse(words: String, meanings: String): LevelWords {
            val root = JSONObject(words)
            require(root.getInt("schemaVersion") == 1) { "Unsupported level words" }
            val sets = root.getJSONObject("sets").let { levels ->
                levels.keys().asSequence().associateWith { level ->
                    val rows = levels.getJSONArray(level).let { array -> (0 until array.length()).map(array::getJSONObject) }
                    val themes = rows.map { WordTheme.valueOf(it.getString("theme")) }
                    rows.mapIndexed { i, row ->
                        val alone = themes.count { it == themes[i] } == 1
                        WordSet(level, themes[i], if (alone) 0 else themes.take(i + 1).count { it == themes[i] }, row.getJSONArray("words").strings())
                    }
                }
            }
            return LevelWords(sets, root.getJSONObject("examples").texts(), JSONObject(meanings).texts(), root.getJSONArray("reader").strings(), root.getJSONObject("forms").texts())
        }

        private fun JSONArray.strings() = (0 until length()).map(::getString)
        private fun JSONObject.texts() = keys().asSequence().associateWith(::getString)
    }
}
