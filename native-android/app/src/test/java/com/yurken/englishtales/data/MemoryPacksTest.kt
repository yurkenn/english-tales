package com.yurken.englishtales.data

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import kotlin.random.Random
import kotlin.system.measureNanoTime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MemoryPacksTest {
    // Android's org.json is a stub on the JVM. Use the existing classpath, outside the timed block.
    private fun pack(path: String) = File("src/main/assets/$path.json").reader().use { JsonParser.parseReader(it).asJsonObject }
    private fun JsonObject.rows(key: String) = getAsJsonArray(key).map { it.asJsonObject }
    private fun JsonObject.text(key: String) = get(key).asString
    private fun JsonObject.word() = WordInfo(text("id"), text("word"), text("translation"), "", "")

    @Test fun bundledIndexIsReusableAndHasRealQuestions() {
        val root = pack("catalog/v2")
        val words = root.rows("words").map { it.word() }
        val stories = root.rows("stories").map { s ->
            Story(s.text("id"),s.text("title"),s.text("author"),s.text("level"),s.text("genre"),"",s.text("coverKey"),
                s.rows("sentences").map { StorySentence(it.text("id"),it.text("english"),it.text("turkish")) },
                revisionId=s.text("revisionId"), vocabulary=s.rows("vocabulary").map { it.word() },
                sentenceWordIds=s.getAsJsonObject("sentenceWordIds").entrySet().associate { (line, ids) ->
                    line to ids.asJsonArray.map { it.asString }
                })
        }
        val source = pack("glossary/tr")
        val glossary = Glossary(source.rows("entries").associate { it.text("lemma") to it.text("gloss") },
            source.getAsJsonObject("forms").entrySet().associate { it.key to it.value.asString }, words)
        assertTrue(stories.size >= 67)
        lateinit var index: MemoryCatalog
        val elapsed = measureNanoTime { index = MemoryCatalog(stories, words, glossary) }
        println("MemoryCatalog: ${stories.size} stories, ${words.size} words, ${elapsed / 1_000_000.0} ms (index only)")
        val now = 2 * WEEK_MS
        val view = MemorySelection(index, LearningSnapshot(savedWordIds=words.map { it.id }.toSet()),
            Encounters(finishedRevision=mapOf(stories.first().revisionId to WEEK_MS)))
        assertEquals(5, view.suggested.size)
        val draw = view.questions(now, MemoryBook("guest"), Random(3))
        assertTrue(draw.size in 6..10)
        assertEquals(draw.size, draw.distinctBy { it.word.lowercase() }.size)
        draw.forEach { q ->
            assertTrue(stories.single { it.id == q.story }.sentences.any { it.id == q.prompt.sentenceId && it.english == q.prompt.sentence })
            assertEquals(q.prompt.answer, q.options(false)[q.correct(false)])
        }
        // Exercise the real data used by the fixed device and gallery scenes, also without a device.
        val sampleStories = stories.filter { it.level == "A1" }.take(4)
        val sampleWords = sampleStories.flatMap { it.vocabulary.orEmpty() }.distinctBy { it.id }
        val ids = sampleStories.flatMap { it.vocabulary.orEmpty().take(3) }.map { it.id }.distinct()
        val sample = MemorySelection(MemoryCatalog(sampleStories, sampleWords, glossary),
            LearningSnapshot(savedWordIds = ids.toSet(), weakWordIds = ids),
            Encounters(saved = ids.associateWith { now - WEEK_MS }))
        assertEquals(3, sample.build(listOf(ids[0], ids[3], ids[6]), null, true)?.stories?.size)
        val round = sample.questions(now, MemoryBook("guest"), Random(7))
        assertTrue(round.size >= 6)
        assertNotNull(round[1].listen)
        val started = MemoryBook("guest").start(now, "tr", true, round)
        assertEquals(started, MemoryCodec.decode("guest", MemoryCodec.encode(started)))
        runBlocking {
            val cache = MemoryCatalogCache()
            val subset = stories.take(2)
            val entry = cache.get("guest", subset, words, glossary)
            assertSame(entry, cache.get("guest", subset, words, glossary))
            val other = cache.get("user", subset, words, glossary)
            assertNotSame(entry, other)
            assertNotSame(other, cache.get("user", stories.take(1), words, glossary))
        }
    }
}
