package com.yurken.englishtales.data

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class SceneEpisodeTest {
    private val folder = File("src/main/assets/scenes/the_magic_box")
    private val json = folder.resolve("episode.json").readText()
    private val episode = SceneParser.parse(json)
    private val languages = setOf("en", "tr", "es", "pt", "id", "ar", "vi", "hi", "ru", "bn", "ur", "th")

    @Test fun allBundledEpisodesHaveArtAndCompleteTranslations() {
        folder.parentFile!!.listFiles()!!.forEach { base ->
            val game = SceneParser.parse(base.resolve("episode.json").readText())
            assertEquals(base.name, game.id)
            for (file in game.files) assertTrue(file, base.resolve(file).length() > 0)
            fun checkText(text: SceneText) {
                assertEquals(languages, text.values.keys)
                assertTrue(text.values.values.none(String::isBlank))
            }
            checkText(game.title)
            game.nodes.values.forEach { node ->
                checkText(node.description)
                checkText(node.line.text)
                node.goal?.let(::checkText)
                node.choices.forEach { checkText(it.line.text) }
            }
        }
    }

    @Test fun rejectsBrokenGraphs() {
        fun reject(index: Int, edit: JsonObject.() -> Unit) {
            val root = JsonParser.parseString(json).asJsonObject
            root["nodes"].asJsonArray[index].asJsonObject.edit()
            assertThrows(IllegalArgumentException::class.java) { SceneParser.parse(root.toString()) }
        }
        reject(0) { remove("next") }
        reject(0) { addProperty("next", "missing") }
        reject(0) { addProperty("next", "wish_hide") } // unreachable rules
        reject(1) { addProperty("next", "curtain") }
        reject(4) { addProperty("next", "wave") }
        reject(4) { addProperty("next", "dance") }
        reject(0) { addProperty("action", "fly") }
        reject(0) { getAsJsonArray("characters")[0].asJsonObject.addProperty("pose", "flying") }
        reject(0) { getAsJsonArray("characters")[2].asJsonObject.addProperty("position", "sky") }
        reject(3) { getAsJsonArray("choices")[0].asJsonObject.addProperty("correct", true) }
        reject(3) { getAsJsonArray("choices")[2].asJsonObject.addProperty("correct", false) }
        reject(3) { getAsJsonArray("choices")[0].asJsonObject.addProperty("next", "missing") }
        reject(3) { getAsJsonArray("choices").remove(0) }
    }

    @Test fun everyLegalPlayThroughIncludingBothOrdersOfTwoMisses() {
        val visited = mutableSetOf<String>()
        val totals = IntArray(4)
        fun walk(run: SceneRun, solved: Int, stars: Int) {
            assertEquals(solved, run.answered)
            assertEquals(stars, run.stars)
            val restored = requireNotNull(SceneRun.restore(episode, run.encode()))
            assertEquals(run.options, restored.options)
            assertEquals(run.tried, restored.tried)
            assertEquals(run.stars, restored.stars)
            assertEquals(run.answered, restored.answered)
            assertEquals(run.node, restored.node)
            if (run.finished) {
                assertEquals(3, solved)
                totals[stars]++
                return
            }
            visited.add(run.node!!.id)
            if (run.options.isEmpty()) return walk(run.advance(), solved, stars)
            assertSame(run, run.advance())
            for (option in run.options) {
                val next = run.choose(option.id)
                if (option.id in run.tried) {
                    assertSame(run, next)
                } else if (option.correct) {
                    walk(next, solved + 1, stars + if (run.tried.isEmpty()) 1 else 0)
                } else {
                    assertEquals("retry", next.node!!.feedback)
                    val retry = next.advance()
                    assertEquals(run.node, retry.node)
                    assertEquals(run.options, retry.options)
                    assertEquals(run.tried + option.id, retry.tried)
                    assertEquals(run.cue, retry.cue)
                    walk(next, solved, stars)
                }
            }
        }
        walk(SceneRun(episode, 5), 0, 0)
        assertArrayEquals(intArrayOf(64, 48, 12, 1), totals)
        assertEquals(episode.nodes.keys, visited)
    }

    @Test fun allSlotsArePossibleAndBadCheckpointsAreIgnored() {
        val slots = (0..50).map { SceneRun(episode, it).advance().advance().advance().options.indexOfFirst { o -> o.correct } }
        assertEquals(setOf(0, 1, 2), slots.toSet())
        assertNull(SceneRun.restore(episode, "0||hide_in"))
        assertNull(SceneRun.restore(episode, "7|hide|hide_on|hide_on"))
    }

    @Test fun scopesAreIsolatedAndOwnerPrefixedForDeletion() {
        val guest = episode.scope("guest").key
        assertTrue(guest.startsWith("guest:"))
        assertNotEquals(guest, episode.scope("account").key)
        assertNotEquals(guest, episode.copy(revision = "2").scope("guest").key)
        assertNotEquals(guest, episode.copy(id = "another").scope("guest").key)
    }

    @Test fun interpolationAndPlaybackGates() {
        val enter = episode.nodes.getValue("curtain").tracks.single()
        assertEquals(-0.75f, enter.at(0).x, 0.001f)
        assertEquals(-0.375f, enter.at(260).x, 0.001f)
        assertEquals(0f, enter.at(4000).x, 0.001f)
        val bounce = episode.nodes.getValue("wave").tracks.single()
        assertEquals(-0.06f, bounce.at(130).y, 0.001f)
        assertTrue(sceneCanAdvance(true, false, false, false))
        assertFalse(sceneCanAdvance(false, false, false, false))
        assertFalse(sceneCanAdvance(true, true, false, false))
        assertFalse(sceneCanAdvance(true, false, true, false))
        assertFalse(sceneCanAdvance(true, false, false, true))
    }
}
